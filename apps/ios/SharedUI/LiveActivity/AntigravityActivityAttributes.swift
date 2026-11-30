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

        public init(
            statusRaw: String,
            currentStepIndex: Int,
            totalSteps: Int,
            activeToolAction: String,
            pendingApprovalCommand: String? = nil,
            elapsedSeconds: Int = 161,
            additions: Int = 128,
            deletions: Int = 14
        ) {
            self.statusRaw = statusRaw
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
            self.activeToolAction = activeToolAction
            self.pendingApprovalCommand = pendingApprovalCommand
            self.elapsedSeconds = elapsedSeconds
            self.additions = additions
            self.deletions = deletions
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

        /// True when the agent has a finite planned step total (e.g. from `TaskBoundary`
        /// or explicit `stepIndex < stepTotal`); false during open-ended runs where only
        /// the cumulative executed `stepCount` is known (`totalSteps == 0`, or legacy
        /// `53/53` payloads where both fields were populated from the same counter).
        public var hasDeterminateTotal: Bool {
            guard totalSteps > 0 else { return false }
            if phase == .running && currentStepIndex >= totalSteps && totalSteps > 12 {
                return false
            }
            return true
        }

        public var progressFraction: Double {
            guard totalSteps > 0 else { return 0 }
            return min(1.0, max(0.0, Double(currentStepIndex) / Double(totalSteps)))
        }

        /// Visual segment count for the expanded progress bar (capped so high step counts
        /// like 53 never collapse into illegible slivers).
        public var displaySegmentCount: Int {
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
            if hasDeterminateTotal {
                if totalSteps <= 12 {
                    return min(count, max(0, currentStepIndex))
                }
                return min(count, max(1, Int((progressFraction * Double(count)).rounded())))
            }
            // Open-ended run: advance visibly across 1...(count-1) so the bar feels alive
            // without misleadingly appearing 100% finished while still running.
            let cycle = max(1, count - 1)
            return ((max(1, currentStepIndex) - 1) % cycle) + 1
        }

        /// Visual progress arc fraction for `AntigravityProgressRingGlyph`.
        /// Uses exact `progressFraction` for determinate plans and a smoothly advancing
        /// non-full arc for open-ended runs so a running agent never looks falsely 100% done.
        public var ringProgressFraction: Double {
            if phase == .completed {
                return 1.0
            }
            if hasDeterminateTotal {
                return max(0.08, progressFraction)
            }
            return 0.25 + 0.65 * (Double(displayFilledSegments) / Double(displaySegmentCount))
        }

        /// Concise trailing label for compact Dynamic Island while running:
        /// `"4/7"` when a finite plan is known, or `"Step 53"` during open-ended runs.
        public var compactRunningLabel: String {
            if hasDeterminateTotal {
                return "\(currentStepIndex)/\(totalSteps)"
            }
            return "Step \(max(1, currentStepIndex))"
        }

        /// Step subtitle for expanded Dynamic Island and Lock Screen card.
        public var expandedStepSubtitle: String {
            if hasDeterminateTotal {
                return "step \(currentStepIndex) of \(totalSteps)"
            }
            return "step \(max(1, currentStepIndex))"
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
