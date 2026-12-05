import Foundation
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif

/// Synchronizes active `AntigravitySessionStore` agent runs into real iOS Dynamic Island
/// and Lock Screen Live Activities (`Activity<AntigravityActivityAttributes>`).
@MainActor
public final class LiveActivityCoordinator {
    public static let shared = LiveActivityCoordinator()

    private var activeCascadeId: String? = nil
    private var isAppInForeground: Bool = true
    private var trackedActiveCascadeIds: Set<String> = []
    private var completedWhileAwayIds: Set<String> = []
    private var runStartTimes: [String: Date] = [:]
    private var lastAlertedWaitingKey: String? = nil

    private init() {}

    /// Updates whether the app is actively visible in the foreground.
    /// - Entering foreground (`true`): immediately dismisses the Dynamic Island Live Activity
    ///   so it never redundantly duplicates the in-app status, and acknowledges completed counts.
    /// - Leaving foreground (`false`): publishes or updates the Dynamic Island if any tasks
    ///   are waiting for confirmation, running, or completed while away.
    public func setAppForeground(_ isForeground: Bool, store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        isAppInForeground = isForeground
        if isForeground {
            completedWhileAwayIds.removeAll()
            lastAlertedWaitingKey = nil
            endAllActivities(preserveRunStartTimes: true)
            refreshTrackedActiveTasks(from: store, recordCompletions: false)
        } else {
            sync(with: store)
        }
    }

    public func sync(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        refreshTrackedActiveTasks(from: store, recordCompletions: !isAppInForeground)

        #if canImport(ActivityKit) && os(iOS)
        // Do not redundantly display the Dynamic Island while the user is already inside the app.
        guard !isAppInForeground else {
            endAllActivities(preserveRunStartTimes: true)
            return
        }
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }

        let nonArchived = store.summaries.filter { !$0.isArchived }
        let waitingSummaries = nonArchived.filter { $0.status == .waiting || $0.status == .blocked }
        let runningSummaries = nonArchived.filter { $0.status == .inProgress || $0.status == .pending }

        let summaryById = Dictionary(nonArchived.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        let completedSummaries = completedWhileAwayIds.compactMap { summaryById[$0] }
        let completedCount = completedSummaries.count

        // Priority: 1. Needs user confirmation -> 2. Running -> 3. Completed while away.
        guard let summary = waitingSummaries.first
            ?? runningSummaries.first
            ?? completedSummaries.first else {
            endAllActivities(preserveRunStartTimes: true)
            return
        }

        let cascadeId = summary.cascadeId
        let startTime = runStartTimes[cascadeId] ?? Date()
        if waitingSummaries.contains(where: { $0.cascadeId == cascadeId })
            || runningSummaries.contains(where: { $0.cascadeId == cascadeId }) {
            runStartTimes[cascadeId] = startTime
        }

        let isWaiting = (summary.status == .waiting || summary.status == .blocked)
        let isRunning = (summary.status == .inProgress || summary.status == .pending)

        let pendingWaiting: CascadeStep? = {
            if store.activeCascadeId == cascadeId, let pending = store.pendingWaitingStep {
                return pending
            }
            return store.stepsByCascadeId[cascadeId]?.last(where: { $0.status == .waiting || $0.status == .blocked })
        }()
        let pendingReq = pendingWaiting?.effectiveRequestedInteraction
        let permLabel: String? = pendingReq?.permission.map { "\($0.action)(\($0.target))" }
        let pendingCmdCandidates: [String?] = [
            pendingWaiting?.runCommand?.proposedCommandLine,
            pendingWaiting?.runCommand?.commandLine,
            permLabel,
            pendingReq?.filePermission?.absolutePathUri,
            pendingReq?.mcpToolName,
            pendingReq?.askQuestion?.question,
            pendingReq?.rawSummary,
            summary.pendingInteractionTitle
        ]
        let pendingCmd: String? = pendingCmdCandidates.compactMap { $0 }.first(where: { !$0.isEmpty })

        let progress = resolveStepProgress(for: summary, in: store)
        let statusRawForState: String = {
            if isWaiting || isRunning {
                return summary.status.jsonName
            }
            return CortexStepStatus.done.jsonName
        }()
        let contentState = AntigravityActivityAttributes.ContentState(
            statusRaw: statusRawForState,
            currentStepIndex: progress.current,
            totalSteps: progress.total,
            activeToolAction: summary.statusSubtitle.isEmpty
                ? (isWaiting ? "Needs your confirmation" : (isRunning ? "Working..." : "Completed"))
                : summary.statusSubtitle,
            pendingApprovalCommand: isWaiting ? pendingCmd : nil,
            elapsedSeconds: max(1, Int(Date().timeIntervalSince(startTime))),
            additions: summary.totalAdditions,
            deletions: summary.totalDeletions,
            runningTaskCount: runningSummaries.count,
            waitingTaskCount: waitingSummaries.count,
            completedTaskCount: completedCount,
            startedAt: isRunning ? startTime : nil,
            focusTitle: summary.title,
            focusCascadeId: cascadeId
        )

        var alertTitle: String? = nil
        var alertBody: String? = nil
        if isWaiting {
            let alertKey = "\(cascadeId):\(progress.current):\(pendingCmd ?? "")"
            if alertKey != lastAlertedWaitingKey {
                lastAlertedWaitingKey = alertKey
                let isZh = Locale.preferredLanguages.first?.lowercased().hasPrefix("zh") == true
                alertTitle = isZh ? "需要你确认" : "Confirmation Required"
                alertBody = pendingCmd ?? summary.title
            }
        }

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }

        // Reuse the single active Live Activity in place so background transitions
        // (e.g. another task entering waitingApproval or all tasks completing) never
        // fail on iOS background `Activity.request` visibility restrictions.
        if let existing = activeActivities.first {
            let existingId = existing.id
            let duplicateIds = activeActivities.dropFirst().map(\.id)
            if !duplicateIds.isEmpty {
                Task.detached(priority: .utility) {
                    await Self.endActivities(ids: duplicateIds)
                }
            }
            let titleForAlert = alertTitle
            let bodyForAlert = alertBody
            Task.detached(priority: .utility) {
                await Self.updateActivity(
                    activityId: existingId,
                    contentState: contentState,
                    alertTitle: titleForAlert,
                    alertBody: bodyForAlert
                )
            }
            activeCascadeId = cascadeId
            return
        }

        let attributes = AntigravityActivityAttributes(
            cascadeId: cascadeId,
            cascadeTitle: summary.title,
            hostName: store.activeHost.hostname,
            workspaceName: AntigravityCloudDetector.displayProjectLabel(summary.projectSlug),
            branchName: summary.branchName.isEmpty ? "main" : summary.branchName
        )
        let staleInterval: TimeInterval = (isRunning || isWaiting) ? 300 : 1200
        do {
            _ = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: Date().addingTimeInterval(staleInterval)
                ),
                pushType: nil
            )
            activeCascadeId = cascadeId
        } catch {
            // Live Activity request may be denied when already fully backgrounded or unsupported on simulator
        }
        #else
        _ = store
        #endif
    }

    public func endAllActivities(preserveRunStartTimes: Bool = false) {
        #if canImport(ActivityKit) && os(iOS)
        let activityIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !activityIds.isEmpty {
            Task.detached(priority: .utility) {
                await Self.endActivities(ids: activityIds)
            }
        }
        #endif
        if !preserveRunStartTimes {
            runStartTimes.removeAll()
        }
        activeCascadeId = nil
    }

    /// Publishes a deterministic real `ActivityKit` Live Activity for simulator Dynamic Island capture.
    public func startShowcaseDemoActivity() {
        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        let existingIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !existingIds.isEmpty {
            Task.detached(priority: .utility) {
                await Self.endActivities(ids: existingIds)
            }
        }
        let attributes = AntigravityActivityAttributes(
            cascadeId: "cas-rate-limiter",
            cascadeTitle: "Add rate limiter to /transfers",
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main"
        )
        let contentState = AntigravityActivityAttributes.ContentState(
            statusRaw: CortexStepStatus.inProgress.jsonName,
            currentStepIndex: 4,
            totalSteps: 7,
            activeToolAction: "go test ./internal/...",
            pendingApprovalCommand: nil,
            elapsedSeconds: 161,
            additions: 128,
            deletions: 14,
            runningTaskCount: 2,
            waitingTaskCount: 0,
            completedTaskCount: 0,
            startedAt: Date().addingTimeInterval(-161),
            focusTitle: "Add rate limiter to /transfers",
            focusCascadeId: "cas-rate-limiter"
        )
        do {
            _ = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: Date().addingTimeInterval(300)
                ),
                pushType: nil
            )
            activeCascadeId = "cas-rate-limiter"
        } catch {
            // Simulator environment without Live Activity support falls back cleanly.
        }
        #endif
    }

    private func refreshTrackedActiveTasks(from store: AntigravitySessionStore, recordCompletions: Bool) {
        let nonArchived = store.summaries.filter { !$0.isArchived }
        let activeNow = nonArchived.filter {
            $0.status == .waiting || $0.status == .blocked || $0.status == .inProgress || $0.status == .pending
        }
        let activeNowIds = Set(activeNow.map(\.cascadeId))
        let now = Date()

        for id in activeNowIds {
            trackedActiveCascadeIds.insert(id)
            completedWhileAwayIds.remove(id)
            if runStartTimes[id] == nil {
                runStartTimes[id] = now
            }
        }

        let summaryById = Dictionary(nonArchived.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
        let finishedIds = trackedActiveCascadeIds.subtracting(activeNowIds)
        for finishedId in finishedIds {
            trackedActiveCascadeIds.remove(finishedId)
            runStartTimes.removeValue(forKey: finishedId)
            if recordCompletions,
               let finishedSummary = summaryById[finishedId],
               finishedSummary.status != .cancelled {
                completedWhileAwayIds.insert(finishedId)
            }
        }
    }

    private func resolveStepProgress(
        for summary: CascadeSummary,
        in store: AntigravitySessionStore
    ) -> (current: Int, total: Int) {
        if let tb = store.stepsByCascadeId[summary.cascadeId]?.last(where: { ($0.taskBoundary?.totalCount ?? 0) > 0 })?.taskBoundary {
            let total = max(1, tb.totalCount)
            let current = min(max(0, tb.completedCount), total)
            return (current: current, total: total)
        }
        if summary.totalSteps > summary.currentStepIndex && summary.totalSteps > 0 {
            return (current: max(1, summary.currentStepIndex), total: summary.totalSteps)
        }
        // Open-ended execution: no finite step total exists; emit `totalSteps = 0`.
        let executedSteps = max(1, summary.stepCount > 0 ? summary.stepCount : summary.currentStepIndex)
        return (current: executedSteps, total: 0)
    }

    #if canImport(ActivityKit) && os(iOS)
    private nonisolated static func updateActivity(
        activityId: String,
        contentState: AntigravityActivityAttributes.ContentState,
        alertTitle: String?,
        alertBody: String?
    ) async {
        guard let existing = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.id == activityId && $0.activityState == .active
        }) else {
            return
        }
        let content = ActivityContent(
            state: contentState,
            staleDate: Date().addingTimeInterval(contentState.phase == .completed ? 1200 : 300)
        )
        if let alertTitle, let alertBody {
            let alert = AlertConfiguration(
                title: LocalizedStringResource(stringLiteral: alertTitle),
                body: LocalizedStringResource(stringLiteral: alertBody),
                sound: .default
            )
            await existing.update(content, alertConfiguration: alert)
        } else {
            await existing.update(content)
        }
    }

    private nonisolated static func endActivities(ids: [String]) async {
        for activityId in ids {
            guard let activity = Activity<AntigravityActivityAttributes>.activities.first(where: { $0.id == activityId }) else {
                continue
            }
            await activity.end(nil, dismissalPolicy: .immediate)
        }
    }
    #endif
}
