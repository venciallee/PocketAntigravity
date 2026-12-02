import Foundation
#if canImport(ActivityKit)
import ActivityKit
#endif

/// Shared ActivityKit payload for Dynamic Island (`Compact`, `Minimal`, `Expanded`),
/// Lock Screen Multi-Agent Banner, and Apple Watch Smart Stack (`UE13_LIVE_ACTIVITY_SPEC`).
public struct AntigravityActivityAttributes: Codable, Sendable, Hashable {
    public enum Phase: String, Codable, Sendable, Hashable {
        case running
        case waitingApproval
        case completed
    }

    public struct AgentSummaryItem: Codable, Sendable, Hashable, Identifiable {
        public var id: String
        public var title: String
        public var subtitle: String
        public var phase: Phase
        public var trailingLabel: String

        public init(
            id: String,
            title: String,
            subtitle: String,
            phase: Phase,
            trailingLabel: String
        ) {
            self.id = id
            self.title = title
            self.subtitle = subtitle
            self.phase = phase
            self.trailingLabel = trailingLabel
        }
    }

    public struct ContentState: Codable, Sendable, Hashable {
        public var statusRaw: String
        public var currentStepIndex: Int
        public var totalSteps: Int
        public var activeToolAction: String
        public var pendingApprovalCommand: String?
        public var elapsedSeconds: Int
        public var additions: Int
        public var deletions: Int
        public var runningTaskCount: Int?
        public var waitingTaskCount: Int?
        public var completedTaskCount: Int?
        public var startedAt: Date?
        public var focusTitle: String?
        public var focusCascadeId: String?

        public init(
            statusRaw: String,
            currentStepIndex: Int,
            totalSteps: Int,
            activeToolAction: String,
            pendingApprovalCommand: String? = nil,
            elapsedSeconds: Int = 161,
            additions: Int = 128,
            deletions: Int = 14,
            runningTaskCount: Int? = nil,
            waitingTaskCount: Int? = nil,
            completedTaskCount: Int? = nil,
            startedAt: Date? = nil,
            focusTitle: String? = nil,
            focusCascadeId: String? = nil
        ) {
            self.statusRaw = statusRaw
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
            self.activeToolAction = activeToolAction
            self.pendingApprovalCommand = pendingApprovalCommand
            self.elapsedSeconds = elapsedSeconds
            self.additions = additions
            self.deletions = deletions
            self.runningTaskCount = runningTaskCount
            self.waitingTaskCount = waitingTaskCount
            self.completedTaskCount = completedTaskCount
            self.startedAt = startedAt
            self.focusTitle = focusTitle
            self.focusCascadeId = focusCascadeId
        }

        public var phase: Phase {
            let lower = statusRaw.lowercased()
            if pendingApprovalCommand != nil || lower.contains("wait") || lower.contains("block") {
                return .waitingApproval
            }
            if lower.contains("done")
                || lower.contains("complete")
                || lower.contains("idle")
                || lower.contains("unspecified")
                || lower.contains("cancel")
                || lower.contains("error") {
                return .completed
            }
            return .running
        }

        public var effectiveRunningCount: Int {
            max(0, runningTaskCount ?? (phase == .running ? 1 : 0))
        }

        public var effectiveWaitingCount: Int {
            max(0, waitingTaskCount ?? (phase == .waitingApproval ? 1 : 0))
        }

        public var effectiveCompletedCount: Int {
            max(0, completedTaskCount ?? (phase == .completed ? 1 : 0))
        }

        /// True when we have a mixed batch of completed + active tasks (e.g. 1 done, 2 running)
        /// whose completion ratio represents real task progress.
        public var hasCompletedAndActiveBatch: Bool {
            effectiveCompletedCount > 0 && (effectiveRunningCount > 0 || effectiveWaitingCount > 0)
        }

        /// True when multiple tasks are represented in the summary breakdown.
        public var hasTaskPortfolioBreakdown: Bool {
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveCompletedCount
            return hasCompletedAndActiveBatch || total > 1
        }

        /// True when the agent has a finite planned step total (e.g. from `TaskBoundary`
        /// or explicit `stepIndex < stepTotal`); false during open-ended runs where only
        /// historical cumulative `stepCount` is known.
        public var hasDeterminateTotal: Bool {
            guard totalSteps > 0 else { return false }
            if phase == .running && currentStepIndex >= totalSteps && totalSteps > 12 {
                return false
            }
            return true
        }

        /// True only when progress represents a real known completion ratio (completed,
        /// mixed multi-task batch, or finite planned step count). False for open-ended runs
        /// so the UI never fabricates a static progress arc or bar.
        public var hasDeterminateProgress: Bool {
            phase == .completed || hasCompletedAndActiveBatch || hasDeterminateTotal
        }

        public var progressFraction: Double {
            guard totalSteps > 0 else { return 0 }
            return min(1.0, max(0.0, Double(currentStepIndex) / Double(totalSteps)))
        }

        /// Visual segment count for the expanded progress bar:
        /// prefers real multi-task batch count or determinate `TaskBoundary` count (capped at 12).
        public var displaySegmentCount: Int {
            if hasCompletedAndActiveBatch {
                let batchTotal = effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount
                return min(max(2, batchTotal), 12)
            }
            if hasDeterminateTotal {
                return min(max(1, totalSteps), 12)
            }
            return 7
        }

        /// Number of lit segments in the expanded progress bar.
        public var displayFilledSegments: Int {
            let count = displaySegmentCount
            if phase == .completed {
                return count
            }
            if hasCompletedAndActiveBatch {
                let batchTotal = max(1, effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount)
                if batchTotal <= 12 {
                    return min(count, effectiveCompletedCount)
                }
                let ratio = Double(effectiveCompletedCount) / Double(batchTotal)
                return min(count, max(1, Int((ratio * Double(count)).rounded())))
            }
            if hasDeterminateTotal {
                if totalSteps <= 12 {
                    return min(count, max(0, currentStepIndex))
                }
                return min(count, max(1, Int((progressFraction * Double(count)).rounded())))
            }
            return 2
        }

        /// Visual progress arc fraction for `AntigravityProgressRingGlyph`.
        /// Uses real `TaskBoundary` progress or real multi-task completion ratio when known;
        /// otherwise returns a non-zero fallback value (callers gate arc rendering on `hasDeterminateProgress`).
        public var ringProgressFraction: Double {
            if phase == .completed {
                return 1.0
            }
            if hasCompletedAndActiveBatch {
                let batchTotal = max(1, effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount)
                return max(0.14, min(0.95, Double(effectiveCompletedCount) / Double(batchTotal)))
            }
            if hasDeterminateTotal {
                return max(0.08, progressFraction)
            }
            return 0.68
        }

        /// Self-explanatory compact Dynamic Island trailing text (e.g. `"运行 13"` / `"13 running"`,
        /// `"完成 1/3"` / `"1/3 done"`, `"待确认"` / `"Approve"`, `"已完成"` / `"Done"`).
        /// Returns `nil` when the widget should render a live `.timer` (single open-ended run)
        /// or colored `+add -del` diff counters (single completed task with code changes).
        public func compactTrailingText(isChinese: Bool) -> String? {
            switch phase {
            case .waitingApproval:
                if effectiveWaitingCount > 1 {
                    return isChinese
                        ? "待确认 \(effectiveWaitingCount)"
                        : "\(effectiveWaitingCount) Approve"
                }
                return isChinese ? "待确认" : "Approve"
            case .running:
                if hasCompletedAndActiveBatch {
                    let batchTotal = effectiveCompletedCount + effectiveRunningCount
                    return isChinese
                        ? "完成 \(effectiveCompletedCount)/\(batchTotal)"
                        : "\(effectiveCompletedCount)/\(batchTotal) done"
                }
                if hasDeterminateTotal {
                    return "\(currentStepIndex)/\(totalSteps)"
                }
                if effectiveRunningCount > 1 {
                    return isChinese
                        ? "运行 \(effectiveRunningCount)"
                        : "\(effectiveRunningCount) running"
                }
                if startedAt != nil {
                    return nil
                }
                return isChinese ? "运行中" : "Running"
            case .completed:
                if effectiveCompletedCount > 1 {
                    return isChinese
                        ? "完成 \(effectiveCompletedCount)"
                        : "\(effectiveCompletedCount) done"
                }
                if additions == 0 && deletions == 0 {
                    return isChinese ? "已完成" : "Done"
                }
                return nil
            }
        }

        /// Localizes generic fallback status subtitles (e.g. `"Running"`, `"Working..."`) while
        /// preserving real command lines and tool descriptions verbatim.
        public func localizedToolAction(isChinese: Bool) -> String {
            let trimmed = activeToolAction.trimmingCharacters(in: .whitespacesAndNewlines)
            let lower = trimmed.lowercased()
            if trimmed.isEmpty || lower == "running" || lower == "working..." || lower == "in progress" {
                switch phase {
                case .waitingApproval:
                    return isChinese ? "等待你的确认" : "Waiting for your confirmation"
                case .completed:
                    return isChinese ? "任务已完成" : "Completed"
                case .running:
                    return isChinese ? "任务执行中..." : "Working..."
                }
            }
            if isChinese {
                switch lower {
                case "needs your confirmation", "waiting for approval", "waiting for your confirmation":
                    return "等待你的确认"
                case "completed", "done":
                    return "任务已完成"
                case "idle":
                    return "空闲"
                default:
                    return trimmed
                }
            }
            return trimmed
        }

        /// Scannable portfolio breakdown for Expanded Dynamic Island and Lock Screen cards,
        /// e.g. `"已完成 1 · 进行中 2"` / `"1 done · 2 running"`.
        public func portfolioSummaryLabel(isChinese: Bool) -> String? {
            var parts: [String] = []
            if effectiveWaitingCount > 0 {
                parts.append(isChinese ? "待确认 \(effectiveWaitingCount)" : "\(effectiveWaitingCount) waiting")
            }
            if effectiveRunningCount > 0 {
                parts.append(isChinese ? "进行中 \(effectiveRunningCount)" : "\(effectiveRunningCount) running")
            }
            if effectiveCompletedCount > 0 {
                parts.append(isChinese ? "已完成 \(effectiveCompletedCount)" : "\(effectiveCompletedCount) done")
            }
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveCompletedCount
            if total <= 1 && effectiveCompletedCount == 0 {
                return nil
            }
            return parts.isEmpty ? nil : parts.joined(separator: " · ")
        }

        /// Step/progress subtitle for expanded Dynamic Island and Lock Screen card.
        /// Never displays meaningless historical cumulative counts like `step 53`.
        public func expandedProgressSubtitle(isChinese: Bool) -> String {
            if let portfolio = portfolioSummaryLabel(isChinese: isChinese) {
                return portfolio
            }
            if hasDeterminateTotal {
                return isChinese
                    ? "第 \(currentStepIndex)/\(totalSteps) 步"
                    : "step \(currentStepIndex) of \(totalSteps)"
            }
            switch phase {
            case .waitingApproval:
                return isChinese ? "需要你确认" : "needs confirmation"
            case .completed:
                return isChinese ? "已完成" : "completed"
            case .running:
                return isChinese ? "任务进行中" : "in progress"
            }
        }

        public var formattedElapsed: String {
            let mins = elapsedSeconds / 60
            let secs = elapsedSeconds % 60
            return String(format: "%d:%02d", mins, secs)
        }
    }

    public var cascadeId: String
    public var cascadeTitle: String
    public var hostName: String
    public var workspaceName: String
    public var branchName: String

    public init(
        cascadeId: String,
        cascadeTitle: String,
        hostName: String,
        workspaceName: String,
        branchName: String
    ) {
        self.cascadeId = cascadeId
        self.cascadeTitle = cascadeTitle
        self.hostName = hostName
        self.workspaceName = workspaceName
        self.branchName = branchName
    }
}

#if canImport(ActivityKit)
extension AntigravityActivityAttributes: ActivityAttributes {}
#endif
