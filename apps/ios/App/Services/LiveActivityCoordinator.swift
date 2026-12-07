import Foundation
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(UIKit)
import UIKit
#endif

/// Synchronizes active `AntigravitySessionStore` agent runs into real iOS Dynamic Island
/// and Lock Screen Live Activities (`Activity<AntigravityActivityAttributes>`).
///
/// Design invariants:
/// - Counts ONLY non-archived conversations whose backing host/runtime is currently reachable
///   (`store.isHostOnline(for:)`), preventing offline cached host shards from showing phantom runs.
/// - Requests a bounded `UIApplication.beginBackgroundTask` grace window when entering background
///   with active runs so status transitions (running -> waiting / completed) push to Dynamic Island
///   in real time, then cleanly suspends networking and marks any still-active Live Activity stale
///   immediately once OS background execution ends (eliminating the 5-minute frozen snapshot gap).
@MainActor
public final class LiveActivityCoordinator {
    public static let shared = LiveActivityCoordinator()

    /// Freshness horizon while live background updates are actively running (refreshed every 6-10s).
    /// Also bounds staleness if iOS terminates the process before `expirationHandler` runs.
    private static let activeLiveStaleInterval: TimeInterval = 45
    private static let completedStaleInterval: TimeInterval = 1200

    private struct StaleActivityTarget: Sendable {
        let id: String
        let state: AntigravityActivityAttributes.ContentState
    }

    private var activeCascadeId: String? = nil
    private var isAppInForeground: Bool = true
    private var trackedActiveCascadeIds: Set<String> = []
    private var completedWhileAwayIds: Set<String> = []
    private var runStartTimes: [String: Date] = [:]
    private var lastAlertedWaitingKey: String? = nil

    private var lastActivityOpTask: Task<Void, Never>? = nil
    private var backgroundSyncTask: Task<Void, Never>? = nil
    private var coalescedSyncTask: Task<Void, Never>? = nil
    private var isBackgroundLiveSyncActive: Bool = false
    private var backgroundSuspendCallback: (@MainActor () -> Void)? = nil
    #if canImport(UIKit) && os(iOS)
    private var backgroundTaskId: UIBackgroundTaskIdentifier = .invalid
    #endif

    private init() {}

    /// True when at least one reachable non-archived task is currently running or awaiting confirmation.
    public func hasActiveLiveTasks(in store: AntigravitySessionStore) -> Bool {
        store.hasActiveLiveTasks
    }

    /// Updates whether the app is actively visible in the foreground.
    /// - Entering foreground (`true`): cancels any background grace loop, immediately dismisses the
    ///   Dynamic Island Live Activity so it never redundantly duplicates in-app status, and
    ///   acknowledges completed counts.
    /// - Leaving foreground (`false`): publishes or updates the Dynamic Island if any reachable tasks
    ///   are waiting for confirmation, running, or completed while away.
    public func setAppForeground(_ isForeground: Bool, store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        isAppInForeground = isForeground
        if isForeground {
            stopBackgroundLiveSync(markPaused: false, invokeSuspend: false)
            completedWhileAwayIds.removeAll()
            lastAlertedWaitingKey = nil
            endAllActivities(preserveRunStartTimes: true)
            refreshTrackedActiveTasks(from: store, recordCompletions: false)
        } else {
            sync(with: store)
        }
    }

    /// Keeps live summary sync briefly alive in the background (via `UIApplication.beginBackgroundTask`)
    /// ONLY while reachable tasks are actively running or awaiting approval, updating the Dynamic Island
    /// in real time as tasks finish. As soon as all tasks settle—or when iOS ends the background grant—
    /// immediately invokes `onSuspendNetworking` and marks any remaining non-completed Live Activity
    /// stale (`1 任务` / `1 task` muted brand badge) so it never freezes on an outdated timer.
    public func beginBackgroundLiveSyncIfNeeded(
        store: AntigravitySessionStore,
        onSuspendNetworking: @escaping @MainActor () -> Void
    ) {
        guard !store.isVerificationMode else { return }
        sync(with: store)

        guard !isAppInForeground,
              hasActiveLiveTasks(in: store),
              store.isDeviceNetworkReachable else {
            stopBackgroundLiveSync(markPaused: false, invokeSuspend: false)
            onSuspendNetworking()
            if !isAppInForeground && !store.isDeviceNetworkReachable {
                markActiveActivitiesStaleNow()
            }
            return
        }

        if isBackgroundLiveSyncActive {
            backgroundSuspendCallback = onSuspendNetworking
            return
        }

        #if canImport(UIKit) && os(iOS)
        backgroundSuspendCallback = onSuspendNetworking
        let taskId = UIApplication.shared.beginBackgroundTask(withName: "PocketAGYLiveActivitySync") {
            Task { @MainActor in
                LiveActivityCoordinator.shared.stopBackgroundLiveSync(
                    markPaused: true,
                    invokeSuspend: true,
                    isExpiration: true
                )
            }
        }
        guard taskId != .invalid else {
            backgroundSuspendCallback = nil
            onSuspendNetworking()
            markActiveActivitiesStaleNow()
            return
        }
        backgroundTaskId = taskId
        isBackgroundLiveSyncActive = true
        sync(with: store)

        backgroundSyncTask?.cancel()
        backgroundSyncTask = Task { @MainActor [weak self, weak store] in
            while !Task.isCancelled {
                guard let self, let store, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                let pollSeconds: TimeInterval = store.isLowPowerModeEnabled ? 10.0 : 6.0
                try? await Task.sleep(nanoseconds: UInt64(pollSeconds * 1_000_000_000))
                guard !Task.isCancelled, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                if !self.hasActiveLiveTasks(in: store) {
                    break
                }
                await store.refreshActiveLiveProgressOnce()
                guard !Task.isCancelled, !self.isAppInForeground, self.isBackgroundLiveSyncActive else {
                    break
                }
                self.sync(with: store)
                if !self.hasActiveLiveTasks(in: store) {
                    break
                }
            }
            if let self, self.isBackgroundLiveSyncActive && !self.isAppInForeground {
                let stillHasActive = store.map { self.hasActiveLiveTasks(in: $0) } ?? false
                self.stopBackgroundLiveSync(markPaused: stillHasActive, invokeSuspend: true)
            }
        }
        #else
        onSuspendNetworking()
        #endif
    }

    /// Cancels the background live-sync grace loop, optionally suspending networking and marking
    /// any remaining non-completed Dynamic Island Live Activity stale immediately.
    public func stopBackgroundLiveSync(
        markPaused: Bool,
        invokeSuspend: Bool,
        isExpiration: Bool = false,
        fallbackSuspend: (@MainActor () -> Void)? = nil
    ) {
        backgroundSyncTask?.cancel()
        backgroundSyncTask = nil
        isBackgroundLiveSyncActive = false
        let suspendCallback = backgroundSuspendCallback
        backgroundSuspendCallback = nil

        if invokeSuspend {
            if let suspendCallback {
                suspendCallback()
            } else {
                fallbackSuspend?()
            }
        }
        if markPaused && !isAppInForeground {
            markActiveActivitiesStaleNow()
        }

        #if canImport(UIKit) && os(iOS)
        if backgroundTaskId != .invalid {
            let idToEnd = backgroundTaskId
            backgroundTaskId = .invalid
            if isExpiration || !invokeSuspend {
                UIApplication.shared.endBackgroundTask(idToEnd)
            } else {
                let pendingOp = lastActivityOpTask
                Task { @MainActor in
                    await pendingOp?.value
                    UIApplication.shared.endBackgroundTask(idToEnd)
                }
            }
        }
        #endif
    }

    public func sync(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }

        // Fast-path when app is actively in the foreground: skip scanning 100+ summaries and
        // skip ActivityKit IPCs on every `@Observable` state change during startup/scrolling.
        if isAppInForeground {
            coalescedSyncTask?.cancel()
            coalescedSyncTask = nil
            #if canImport(ActivityKit) && os(iOS)
            if !Activity<AntigravityActivityAttributes>.activities.isEmpty {
                endAllActivities(preserveRunStartTimes: true)
            }
            #endif
            return
        }

        coalescedSyncTask?.cancel()
        coalescedSyncTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(250))
            guard let self, let store, !Task.isCancelled, !self.isAppInForeground else { return }
            self.performBackgroundSyncNow(with: store)
        }
    }

    private func performBackgroundSyncNow(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode, !isAppInForeground else { return }
        refreshTrackedActiveTasks(from: store, recordCompletions: true)

        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }

        let eligible = eligibleSummaries(in: store)
        let waitingSummaries = eligible.filter { $0.status == .waiting || $0.status == .blocked }
        let runningSummaries = eligible.filter { $0.status == .inProgress || $0.status == .pending }

        let summaryById = Dictionary(eligible.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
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
            return store.pendingWaitingSteps(for: cascadeId).last
                ?? summary.pendingWaitingSteps.last(where: \.isWaitingForUser)
        }()
        let pendingCmdCandidates: [String?] = [
            pendingWaiting.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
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
        let appLanguage = store.appearancePreferences.language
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
            focusCascadeId: cascadeId,
            preferredLanguageCode: appLanguage.rawValue
        )

        var alertTitle: String? = nil
        var alertBody: String? = nil
        if isWaiting {
            let alertKey = "\(cascadeId):\(progress.current):\(pendingCmd ?? "")"
            if alertKey != lastAlertedWaitingKey {
                lastAlertedWaitingKey = alertKey
                let isZh = appLanguage.isChinese
                alertTitle = isZh ? "需要你确认" : "Confirmation Required"
                alertBody = pendingCmd ?? summary.title
            }
        }

        let staleDate: Date = {
            if !(isRunning || isWaiting) {
                return Date().addingTimeInterval(Self.completedStaleInterval)
            }
            if store.isNetworkingSuspended && !isBackgroundLiveSyncActive {
                return Date()
            }
            return Date().addingTimeInterval(Self.activeLiveStaleInterval)
        }()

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
                enqueueActivityOperation {
                    await Self.endActivities(ids: duplicateIds)
                }
            }
            let titleForAlert = alertTitle
            let bodyForAlert = alertBody
            enqueueActivityOperation {
                await Self.updateActivity(
                    activityId: existingId,
                    contentState: contentState,
                    staleDate: staleDate,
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
            hostName: summary.isCloud
                ? "Antigravity"
                : store.resolvedHostName(forInstanceUuid: summary.originInstanceUuid, fallback: summary.originHostName),
            workspaceName: AntigravityCloudDetector.displayProjectLabel(summary.projectSlug),
            branchName: summary.branchName.isEmpty ? "main" : summary.branchName
        )
        do {
            _ = try Activity.request(
                attributes: attributes,
                content: ActivityContent(
                    state: contentState,
                    staleDate: staleDate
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
            enqueueActivityOperation {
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
            enqueueActivityOperation {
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

    private func eligibleSummaries(in store: AntigravitySessionStore) -> [CascadeSummary] {
        store.summaries.filter {
            !$0.isArchived
                && !store.isUnsentLocalNewConversation($0.cascadeId)
                && store.isHostOnline(for: $0)
        }
    }

    private func markActiveActivitiesStaleNow() {
        #if canImport(ActivityKit) && os(iOS)
        let targets: [StaleActivityTarget] = Activity<AntigravityActivityAttributes>.activities.compactMap { activity in
            guard activity.activityState == .active, activity.content.state.phase != .completed else {
                return nil
            }
            return StaleActivityTarget(id: activity.id, state: activity.content.state)
        }
        guard !targets.isEmpty else { return }
        let now = Date()
        enqueueActivityOperation {
            for target in targets {
                await Self.updateActivity(
                    activityId: target.id,
                    contentState: target.state,
                    staleDate: now,
                    alertTitle: nil,
                    alertBody: nil
                )
            }
        }
        #endif
    }

    private func enqueueActivityOperation(_ operation: @escaping @Sendable () async -> Void) {
        let previous = lastActivityOpTask
        let next = Task.detached(priority: .utility) {
            await previous?.value
            await operation()
        }
        lastActivityOpTask = next
    }

    private func refreshTrackedActiveTasks(from store: AntigravitySessionStore, recordCompletions: Bool) {
        let eligible = eligibleSummaries(in: store)
        let activeNow = eligible.filter {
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

        let summaryById = Dictionary(eligible.map { ($0.cascadeId, $0) }, uniquingKeysWith: { first, _ in first })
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
        staleDate: Date,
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
            staleDate: staleDate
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
