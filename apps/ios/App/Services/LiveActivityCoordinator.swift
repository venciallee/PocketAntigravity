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
    private var runStartTimes: [String: Date] = [:]

    private init() {}

    public func sync(with store: AntigravitySessionStore) {
        guard !store.isVerificationMode else { return }
        #if canImport(ActivityKit) && os(iOS)
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }

        let activeSummary = store.summaries.first(where: { $0.status == .waiting || $0.status == .blocked })
            ?? store.summaries.first(where: { $0.status == .inProgress || $0.status == .pending })

        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }

        // End any active Live Activities whose session is no longer running/waiting
        // (including sessions that transitioned to IDLE/UNSPECIFIED, DONE, ERROR, or CANCELLED).
        for existing in activeActivities where existing.attributes.cascadeId != activeSummary?.cascadeId {
            let existingId = existing.id
            let existingCascadeId = existing.attributes.cascadeId
            let finishedSummary = store.summaries.first(where: { $0.cascadeId == existingCascadeId })
            let elapsed = runStartTimes[existingCascadeId].map { max(1, Int(Date().timeIntervalSince($0))) } ?? 1
            runStartTimes.removeValue(forKey: existingCascadeId)

            if let finishedSummary, finishedSummary.status != .cancelled {
                let progress = resolveStepProgress(for: finishedSummary, in: store)
                let completedState = AntigravityActivityAttributes.ContentState(
                    statusRaw: CortexStepStatus.done.jsonName,
                    currentStepIndex: progress.current,
                    totalSteps: progress.total,
                    activeToolAction: finishedSummary.statusSubtitle.isEmpty ? "Completed" : finishedSummary.statusSubtitle,
                    pendingApprovalCommand: nil,
                    elapsedSeconds: elapsed,
                    additions: finishedSummary.totalAdditions,
                    deletions: finishedSummary.totalDeletions
                )
                Task.detached(priority: .utility) {
                    await Self.endActivity(
                        activityId: existingId,
                        finalState: completedState,
                        dismissAfterSeconds: 8
                    )
                }
            } else {
                Task.detached(priority: .utility) {
                    await Self.endActivity(
                        activityId: existingId,
                        finalState: nil,
                        dismissAfterSeconds: 0
                    )
                }
            }
        }

        guard let summary = activeSummary else {
            activeCascadeId = nil
            return
        }

        let cascadeId = summary.cascadeId
        let startTime = runStartTimes[cascadeId] ?? Date()
        runStartTimes[cascadeId] = startTime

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
        let isWaiting = (summary.status == .waiting || summary.status == .blocked)
        let contentState = AntigravityActivityAttributes.ContentState(
            statusRaw: summary.status.jsonName,
            currentStepIndex: progress.current,
            totalSteps: progress.total,
            activeToolAction: summary.statusSubtitle.isEmpty ? "Working..." : summary.statusSubtitle,
            pendingApprovalCommand: isWaiting ? pendingCmd : nil,
            elapsedSeconds: max(1, Int(Date().timeIntervalSince(startTime))),
            additions: summary.totalAdditions,
            deletions: summary.totalDeletions
        )

        if let existingActivityId = activeActivities.first(where: { $0.attributes.cascadeId == cascadeId })?.id {
            Task.detached(priority: .utility) {
                await Self.updateActivity(
                    activityId: existingActivityId,
                    contentState: contentState
                )
            }
            activeCascadeId = cascadeId
            return
        }

        let attributes = AntigravityActivityAttributes(
            cascadeId: cascadeId,
            cascadeTitle: summary.title,
            hostName: store.activeHost.hostname,
            workspaceName: summary.projectSlug,
            branchName: summary.branchName.isEmpty ? "main" : summary.branchName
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
            activeCascadeId = cascadeId
        } catch {
            // Live Activity request may be denied when backgrounded or unsupported on simulator without entitlement
        }
        #else
        _ = store
        #endif
    }

    public func endAllActivities() {
        #if canImport(ActivityKit) && os(iOS)
        let activityIds = Activity<AntigravityActivityAttributes>.activities.map(\.id)
        if !activityIds.isEmpty {
            Task.detached(priority: .utility) {
                await Self.endActivities(ids: activityIds)
            }
        }
        #endif
        runStartTimes.removeAll()
        activeCascadeId = nil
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
        // Open-ended execution: backend reports cumulative `stepCount` without a fixed step total.
        // Pass `totalSteps = 0` so Dynamic Island displays `Step N` instead of a misleading `N/N`.
        let executedSteps = max(1, summary.stepCount > 0 ? summary.stepCount : summary.currentStepIndex)
        return (current: executedSteps, total: 0)
    }

    #if canImport(ActivityKit) && os(iOS)
    private nonisolated static func updateActivity(
        activityId: String,
        contentState: AntigravityActivityAttributes.ContentState
    ) async {
        guard let existing = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.id == activityId && $0.activityState == .active
        }) else {
            return
        }
        await existing.update(
            ActivityContent(
                state: contentState,
                staleDate: Date().addingTimeInterval(300)
            )
        )
    }

    private nonisolated static func endActivity(
        activityId: String,
        finalState: AntigravityActivityAttributes.ContentState?,
        dismissAfterSeconds: TimeInterval
    ) async {
        guard let existing = Activity<AntigravityActivityAttributes>.activities.first(where: {
            $0.id == activityId && $0.activityState == .active
        }) else {
            return
        }
        if let finalState, dismissAfterSeconds > 0 {
            await existing.end(
                ActivityContent(state: finalState, staleDate: nil),
                dismissalPolicy: .after(Date().addingTimeInterval(dismissAfterSeconds))
            )
        } else {
            let content = finalState.map { ActivityContent(state: $0, staleDate: nil) }
            await existing.end(content, dismissalPolicy: .immediate)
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
