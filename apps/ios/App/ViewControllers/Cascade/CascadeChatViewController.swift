import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE07_CHAT_AND_COMPOSER`: Official Message List, 7-Segment Task Card, Face ID Command Gate & Composer (`iOS · 消息列表与输入框`).
/// Dynamically renders live `store.displayItems` (`CascadeStepCellView` / `CascadeEvidenceGroupCardView`)
/// for newly created sessions, sent messages, and live Connect-RPC streaming turns while preserving
/// exact 1:1 `UE07` showcase rendering on the `cas-rate-limiter` ESDD fixture.
public struct CascadeChatViewController: View {
    @Bindable public var store: AntigravitySessionStore
    public var onBack: (() -> Void)?
    private struct ChatScrollLayoutSnapshot: Equatable, Sendable {
        let contentHeight: Int
        let containerHeight: Int
        let isOccluded: Bool

        static let empty = ChatScrollLayoutSnapshot(
            contentHeight: 0,
            containerHeight: 0,
            isOccluded: false
        )
    }

    /// Non-`@Observable` reference box for scroll geometry, task handles, and settle counters so
    /// high-frequency `.onScrollGeometryChange` / keyboard-animation updates never invalidate
    /// `CascadeChatViewController.body` or re-diff `ForEach(renderedItems)`.
    @MainActor
    private final class ChatScrollBookkeeping {
        var olderMessagesLoadTask: Task<Void, Never>?
        var autoScrollSettleTask: Task<Void, Never>?
        var latestScrollLayoutSnapshot: ChatScrollLayoutSnapshot = .empty
        var initialSettleSnapCount: Int = 0
        var settlingSnapCount: Int = 0
        var isSettlingAutoScroll: Bool = false
        var isForceSettlingAutoScroll: Bool = false
        #if canImport(UIKit)
        weak var attachedScrollView: UIScrollView?
        weak var timelineController: ChatTimelineViewController?
        #endif
        var isUserScrolling: Bool = false
        var isScrollPhaseIdle: Bool = true
        var isTopPaginationSentinelVisible: Bool = false
        var isAutoScrollPinnedSnapshot: Bool = true
        var hasSettledInitialScrollSnapshot: Bool = false
        var lastExplicitScrollToBottomUptime: TimeInterval = 0
        var deferredOlderLoadAction: (@MainActor () -> Void)? = nil

        func cancelAutoScrollSettle() {
            autoScrollSettleTask?.cancel()
            autoScrollSettleTask = nil
            isSettlingAutoScroll = false
            isForceSettlingAutoScroll = false
            settlingSnapCount = 0
        }

        func cancelAllTasks() {
            olderMessagesLoadTask?.cancel()
            olderMessagesLoadTask = nil
            isTopPaginationSentinelVisible = false
            deferredOlderLoadAction = nil
            cancelAutoScrollSettle()
        }

        #if canImport(UIKit)
        func haltScrollDeceleration() {
            if let timelineController {
                timelineController.haltScrollDeceleration()
                return
            }
            guard let scrollView = attachedScrollView else { return }
            if scrollView.isDecelerating || scrollView.isDragging {
                scrollView.setContentOffset(scrollView.contentOffset, animated: false)
            }
        }
        #endif
    }

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var isTurnStopped: Bool = false
    @State private var anchoredTopItemId: String? = nil
    @State private var anchoredHiddenPrefixCount: Int = 0
    @State private var lastTotalDisplayItemCount: Int = 0
    @State private var windowStateCascadeId: String = ""
    @State private var isLoadingOlderMessages: Bool = false
    @State private var isPullRefreshing: Bool = false
    @State private var hasSettledInitialScroll: Bool = false
    @State private var anchoredCascadeId: String? = nil
    @State private var scrollOverlayState = ChatScrollOverlayState()
    @State private var scrollBookkeeping = ChatScrollBookkeeping()
    @State private var pendingRevertStep: CascadeStep? = nil
    @State private var inspectedArtifactURI: String? = nil
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var desktopOnlyLinkNotice: MarkdownDesktopOnlyLinkKind? = nil
    @State private var isRenameAlertPresented: Bool = false
    @State private var renameDraftTitle: String = ""
    @State private var draftState: ChatDraftUIState

    public init(
        store: AntigravitySessionStore,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.onBack = onBack
        let initialDraft: String
        if !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            initialDraft = store.composerDraftText
        } else {
            initialDraft = store.composerDraftText.isEmpty ? "Use 1000/s instead — staging is smaller than prod." : store.composerDraftText
        }
        self._draftState = State(initialValue: ChatDraftUIState(draftText: initialDraft))
    }

    private var activeChatMentionWorkspaceUri: String {
        if let ws = activeProjectWorkspace?.workspaceUri, !ws.isEmpty {
            return ws
        }
        if let ws = store.activeSummary?.workspaceUri, !ws.isEmpty {
            return ws
        }
        return store.selectedWorkspaceUri
    }

    private var isStaticESDDFixtureView: Bool {
        store.isVerificationMode
            && !store.hasPairedBackend
            && !store.isLiveBackendConnected
            && store.activeCascadeId == "cas-rate-limiter"
            && store.activeSteps.count == 6
    }

    private var activePendingDraft: PendingDraftConversation? {
        store.activeCascadeId.isEmpty ? store.pendingDraftConversation : nil
    }

    private var activeProjectWorkspace: ProjectWorkspace? {
        if let draft = activePendingDraft {
            if AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug) {
                return nil
            }
            return store.projects.first(where: { $0.id == draft.projectSlug })
                ?? store.projects.first(where: {
                    $0.name == draft.projectSlug
                        && ($0.runtime == .cloud) == draft.isCloud
                        && (draft.isCloud
                            || draft.originInstanceUuid == nil
                            || $0.originInstanceUuid == draft.originInstanceUuid)
                })
                ?? store.projects.first(where: { $0.name == draft.projectSlug && ($0.runtime == .cloud) == draft.isCloud })
                ?? store.projects.first(where: { $0.name == draft.projectSlug })
        }
        if let summary = store.activeSummary {
            let summaryIsCloud = store.isSummaryCloudRuntime(summary)
            if AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug)
                && !summary.projectSlug.lowercased().hasPrefix("host:") {
                return nil
            }
            return store.projects.first(where: { $0.id == summary.projectSlug })
                ?? store.projects.first(where: { $0.name == summary.projectSlug && ($0.runtime == .cloud) == summaryIsCloud })
                ?? store.projects.first(where: { $0.name == summary.projectSlug })
        }
        return store.selectedProject
    }

    private var isActiveSessionCloud: Bool {
        if let draft = activePendingDraft {
            return draft.isCloud
        }
        if let summary = store.activeSummary {
            return store.isSummaryCloudRuntime(summary)
        }
        return store.isActiveSessionCloud
    }

    private var isActiveSessionHostOnline: Bool {
        if isActiveSessionCloud {
            guard store.hasPairedBackend else { return true }
            guard store.isDeviceNetworkReachable else { return false }
            if store.activeHost.channel == .cloudRelay {
                return store.isCloudOnline && !store.isCloudReauthRequired
            }
            return store.isLiveBackendConnected && store.activeHost.isOnline
        }
        if !store.hasPairedBackend { return true }
        let targetUuid = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        let hostTitle = activePendingDraft?.originHostName
            ?? store.activeSummary?.originHostName
            ?? activeProjectWorkspace?.hostName
            ?? store.activeHost.hostname
        return store.isLocalHostOnline(
            instanceId: targetUuid,
            hostname: hostTitle
        )
    }

    private var isPendingDraftSendBlocked: Bool {
        guard activePendingDraft != nil else { return false }
        guard !store.isVerificationMode, (store.hasPairedBackend || store.isLiveBackendConnected) else { return false }
        return !store.isDeviceNetworkReachable || !isActiveSessionHostOnline
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var activeHostDisplayName: String {
        if isActiveSessionCloud {
            let base = (store.hasPairedBackend || store.isLiveBackendConnected) ? "Antigravity" : lang.t("Cloud", "云端")
            if store.hasPairedBackend && !isActiveSessionHostOnline {
                if store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting {
                    return lang.t("Connecting · \(base)", "连接中 · \(base)")
                }
                return lang.t("Offline · \(base)", "离线 · \(base)")
            }
            return base
        }
        let originUuid = activePendingDraft?.originInstanceUuid
            ?? store.activeSummary?.originInstanceUuid
            ?? activeProjectWorkspace?.originInstanceUuid
        return store.resolvedHostName(
            forInstanceUuid: originUuid,
            fallback: activePendingDraft?.originHostName
                ?? store.activeSummary?.originHostName
                ?? activeProjectWorkspace?.hostName
        )
    }

    private var effectiveHeaderHostLabel: String {
        let hostTitle = activeHostDisplayName
        if isActiveSessionCloud {
            return hostTitle
        }
        if store.hasPairedBackend && !isActiveSessionHostOnline {
            if !store.isLiveBackendConnected && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting) {
                return lang.t("Connecting · \(hostTitle)", "连接中 · \(hostTitle)")
            }
            return lang.t("Offline · \(hostTitle)", "离线 · \(hostTitle)")
        }
        return hostTitle
    }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    /// Tracks only the tail of the conversation (last step index, streaming lengths, status, waiting gate,
    /// active streaming flag, and final display item ID) so backfilling older pages at the top
    /// never triggers bogus scroll jumps.
    private var streamingFollowSignature: Int {
        let lastStep = store.activeSteps.last
        let lastStepIdx = lastStep?.stepIndex ?? -1
        let proseLen = lastStep?.plannerResponse?.response.count ?? 0
        let thoughtLen = lastStep?.plannerResponse?.thinking?.count ?? 0
        let userLen = lastStep?.userInput?.count ?? 0
        let cmdLen = lastStep?.runCommand?.outputPreview?.count ?? 0
        let statusRaw = lastStep?.status.rawValue ?? 0
        let waitingIdx = store.pendingWaitingStep?.stepIndex ?? -1
        let subagentWaitingHash = store.activeSubagentWaitingSteps.map(\.waitingInteractionKey).joined(separator: ",").hashValue
        let lastDisplayHash = store.displayItems.last?.id.hashValue ?? 0
        let streamingFlag = store.isCascadeStreaming ? 1 : 0
        return (store.activeSteps.count &* 1_000_003)
            &+ (store.displayItems.count &* 131_071)
            &+ (lastStepIdx &* 8_191)
            &+ (proseLen &* 31)
            &+ (thoughtLen &* 7)
            &+ (userLen &* 13)
            &+ (cmdLen &* 17)
            &+ statusRaw
            &+ (waitingIdx &* 97)
            &+ (subagentWaitingHash &* 37)
            &+ (lastDisplayHash &* 29)
            &+ (streamingFlag &* 53)
    }

    /// True when the active conversation is known to have earlier server steps that have not
    /// been hydrated into memory yet (for example, when the user sends a message while history
    /// is still loading, leaving only the optimistic user step at `stepIndex > 0` in memory).
    private var isAwaitingHistoricalPrefix: Bool {
        guard !isStaticESDDFixtureView, activePendingDraft == nil else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        let steps = store.activeSteps
        let knownCount = store.activeSummary?.stepCount ?? 0
        guard knownCount > CascadeStep.coveredStepExtent(in: steps) || (steps.first?.stepIndex ?? 0) > 0 else {
            return false
        }
        if steps.isEmpty { return true }
        if CascadeStep.isHydratedTailSlice(in: steps) {
            return false
        }
        return (steps.first?.stepIndex ?? 0) > 0
            || steps.allSatisfy { $0.type == .userInput }
    }

    private var hasUnloadedServerHistoryPrefix: Bool {
        guard !isStaticESDDFixtureView, activePendingDraft == nil else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        guard !store.isUnsentLocalNewConversation(store.activeCascadeId) else { return false }
        return CascadeStep.isHydratedTailSlice(in: store.activeSteps)
    }

    private var isActivelyConnectingForChat: Bool {
        guard activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        guard !store.isUnsentLocalNewConversation(store.activeCascadeId) else { return false }
        return !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
    }

    private var isShowingHistoryLoadPill: Bool {
        guard !isPullRefreshing else { return false }
        guard activePendingDraft == nil, !isStaticESDDFixtureView else { return false }
        guard store.hasPairedBackend || store.isLiveBackendConnected else { return false }
        if store.isUnsentLocalNewConversation(store.activeCascadeId) {
            return false
        }
        if isActivelyConnectingForChat || store.isSyncingLatestSteps {
            return true
        }
        if store.displayItems.isEmpty {
            return store.isLoadingSteps
                || store.isCascadeStreaming
        }
        return store.isLoadingSteps && (!store.isCascadeStreaming || isAwaitingHistoricalPrefix)
    }

    private var floatingHistoryLoadingPillState: (title: String, accessibilityId: String)? {
        if isPullRefreshing {
            return nil
        }
        if isLoadingOlderMessages {
            return (
                lang.t("Loading older messages...", "正在加载更早消息..."),
                "chat-loading-older-pill"
            )
        }
        guard isShowingHistoryLoadPill else { return nil }
        if isActivelyConnectingForChat {
            let cleanHost = effectiveHeaderHostLabel
                .replacingOccurrences(of: "Connecting · ", with: "")
                .replacingOccurrences(of: "连接中 · ", with: "")
            return (
                lang.t("Connecting to \(cleanHost)...", "正在连接 \(cleanHost)..."),
                "chat-loading-steps"
            )
        }
        if store.isSyncingLatestSteps {
            return (
                lang.t("Syncing latest messages...", "正在同步最新消息..."),
                "chat-syncing-latest-pill"
            )
        }
        if store.displayItems.isEmpty || CascadeStep.hasUnansweredLatestUserTurn(in: store.activeSteps) {
            return (
                lang.t("Loading conversation...", "正在加载对话..."),
                "chat-loading-steps"
            )
        }
        return (
            lang.t("Loading older messages...", "正在加载历史消息..."),
            "chat-loading-steps"
        )
    }

    @MainActor
    private func primaryBottomScrollTargetId(
        alwaysTargetBottomAnchor: Bool
    ) -> String {
        if !alwaysTargetBottomAnchor, let waiting = store.pendingWaitingStep {
            return scrollTargetId(forWaitingStep: waiting)
        }
        guard !isStaticESDDFixtureView else {
            return "chat-bottom-anchor"
        }
        if let lastItem = store.displayItems.last {
            let lastItemShowsActiveProgress = lastItem.isActivelyShowingInlineProgress(
                isTrailingItem: true,
                isSessionStreaming: store.isCascadeStreaming
            )
            if store.isCascadeStreaming && !lastItemShowsActiveProgress {
                return "chat-inline-working-indicator"
            }
            if case .evidenceGroup(let groupId, let steps, _) = lastItem,
               store.expandedEvidenceGroupIds.contains(groupId),
               let lastVisibleStep = steps.last(where: \.hasVisibleEvidenceRowContent) {
                return "\(groupId)-step-\(lastVisibleStep.id)"
            }
            return lastItem.id
        }
        if store.isCascadeStreaming {
            return "chat-inline-working-indicator"
        }
        return "chat-bottom-anchor"
    }

    @MainActor
    private func performBottomScrollTarget(
        scrollProxy: ScrollViewProxy,
        alwaysTargetBottomAnchor: Bool,
        useTrailingAnchor: Bool = false,
        animated: Bool = false
    ) {
        #if canImport(UIKit)
        if !isStaticESDDFixtureView, let timelineController = scrollBookkeeping.timelineController {
            let targetId: String? = (useTrailingAnchor || alwaysTargetBottomAnchor || store.pendingWaitingStep == nil)
                ? nil
                : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: false)
            timelineController.scrollToBottom(targetId: targetId, animated: animated)
            return
        }
        #endif
        let targetId = useTrailingAnchor
            ? "chat-bottom-anchor"
            : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: alwaysTargetBottomAnchor)
        scrollProxy.scrollTo(targetId, anchor: .bottom)
    }

    @MainActor
    private func snapToBottomEdge(
        scrollProxy: ScrollViewProxy,
        alwaysTargetBottomAnchor: Bool = false,
        useTrailingAnchor: Bool = false
    ) {
        #if canImport(UIKit)
        if !isStaticESDDFixtureView, let timelineController = scrollBookkeeping.timelineController {
            let targetId: String? = (useTrailingAnchor || alwaysTargetBottomAnchor || store.pendingWaitingStep == nil)
                ? nil
                : primaryBottomScrollTargetId(alwaysTargetBottomAnchor: false)
            timelineController.scrollToBottom(targetId: targetId, animated: false)
            return
        }
        #endif
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) {
            performBottomScrollTarget(
                scrollProxy: scrollProxy,
                alwaysTargetBottomAnchor: alwaysTargetBottomAnchor,
                useTrailingAnchor: useTrailingAnchor
            )
        }
    }

    @MainActor
    private func settleInitialScrollToBottom(
        scrollProxy: ScrollViewProxy,
        cascadeId: String
    ) async {
        hasSettledInitialScroll = false
        scrollBookkeeping.hasSettledInitialScrollSnapshot = false
        scrollBookkeeping.initialSettleSnapCount = 0

        // IMPORTANT: Do NOT clobber `isContentOccludedBelowComposer = false` here while the
        // ScrollView is mounted — `onScrollGeometryChange(for: Bool.self)` only fires on value
        // transitions, so overwriting an already-`true` binding desynchronizes occlusion tracking.
        // `.defaultScrollAnchor(.bottom, for: .initialOffset)` already positions normal opens at
        // the bottom on Frame 0; only snap immediately when targeting a specific waiting gate,
        // otherwise yield once so SwiftUI measures before checking whether occlusion exists.
        await Task.yield()
        if !Task.isCancelled,
           store.activeCascadeId == cascadeId,
           !scrollBookkeeping.isUserScrolling,
           store.isAutoScrollPinnedToBottom,
           (scrollOverlayState.isContentOccludedBelowComposer || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded) {
            snapToBottomEdge(scrollProxy: scrollProxy)
        }

        if shouldAnimateLive {
            // Variable-height LazyVStack Markdown / TextKit / image rows can expand contentSize.height
            // across layout passes during the push transition or initial step hydration. Re-snap
            // without animation ONLY when actually occluded, exiting early once 2 consecutive
            // checks confirm flush bottom alignment, and yielding immediately if the user scrolls.
            let settleDelaysMs = [40, 100, 180, 260, 340]
            var consecutiveSettledChecks = 0
            for (idx, delayMs) in settleDelaysMs.enumerated() {
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled,
                      store.activeCascadeId == cascadeId,
                      !scrollBookkeeping.isUserScrolling,
                      store.isAutoScrollPinnedToBottom else {
                    break
                }
                let currentlyOccluded = scrollOverlayState.isContentOccludedBelowComposer
                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded
                if currentlyOccluded && store.pendingWaitingStep == nil {
                    consecutiveSettledChecks = 0
                    snapToBottomEdge(scrollProxy: scrollProxy)
                } else if scrollBookkeeping.latestScrollLayoutSnapshot.containerHeight > 0 {
                    consecutiveSettledChecks += 1
                    if consecutiveSettledChecks >= 2
                        && idx >= 1
                        && !store.isLoadingSteps
                        && !isAwaitingHistoricalPrefix {
                        break
                    }
                }
            }
        } else {
            // Deterministic non-animated verification / test path: yield so LazyVStack
            // tail cells measure and snap once more if occluded.
            await Task.yield()
            if !Task.isCancelled,
               store.activeCascadeId == cascadeId,
               !scrollBookkeeping.isUserScrolling,
               store.isAutoScrollPinnedToBottom,
               scrollOverlayState.isContentOccludedBelowComposer || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                snapToBottomEdge(scrollProxy: scrollProxy)
            }
        }

        if !Task.isCancelled && store.activeCascadeId == cascadeId {
            if !isAwaitingHistoricalPrefix {
                anchoredCascadeId = cascadeId
            }
            if !store.displayItems.isEmpty || !store.isLoadingSteps {
                hasSettledInitialScroll = true
                scrollBookkeeping.hasSettledInitialScrollSnapshot = true
            }
        }
    }

    @MainActor
    private func loadOlderMessages(
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        currentHiddenPrefixCount: Int,
        anchorItemId: String?
    ) {
        guard !isLoadingOlderMessages, !isPullRefreshing else { return }
        guard currentHiddenPrefixCount > 0 else { return }

        isLoadingOlderMessages = true
        scrollBookkeeping.autoScrollSettleTask?.cancel()
        scrollBookkeeping.autoScrollSettleTask = nil
        scrollBookkeeping.isSettlingAutoScroll = false
        scrollBookkeeping.isForceSettlingAutoScroll = false
        scrollBookkeeping.settlingSnapCount = 0
        scrollBookkeeping.isAutoScrollPinnedSnapshot = false
        store.isAutoScrollPinnedToBottom = false
        scrollBookkeeping.olderMessagesLoadTask?.cancel()

        // Expand immediately without an artificial sleep so `anchorItemId` cannot go stale
        // while the user is still flinging upward or live updates mutate the list.
        let expanded = ChatTailWindowPolicy.expandOlderPage(
            itemIds: allItemIds,
            currentHiddenPrefixCount: currentHiddenPrefixCount,
            pageSize: ChatTailWindowPolicy.defaultPageSize
        )
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) {
            anchoredTopItemId = expanded.anchoredTopItemId
            anchoredHiddenPrefixCount = expanded.hiddenPrefixCount
            lastTotalDisplayItemCount = allItemIds.count
        }
        scrollBookkeeping.olderMessagesLoadTask = Task { @MainActor in
            await Task.yield()
            guard !Task.isCancelled else {
                isLoadingOlderMessages = false
                return
            }
            #if canImport(UIKit)
            let usesCollectionView = !isStaticESDDFixtureView && scrollBookkeeping.timelineController != nil
            #else
            let usesCollectionView = false
            #endif
            if !usesCollectionView, let anchorItemId {
                var snapTx = Transaction()
                snapTx.disablesAnimations = true
                withTransaction(snapTx) {
                    scrollProxy.scrollTo(anchorItemId, anchor: .top)
                }
            }
            isLoadingOlderMessages = false
        }
    }

    @MainActor
    private func scrollToBottom(
        scrollProxy: ScrollViewProxy,
        forceSettle: Bool,
        preferTrailingAnchor: Bool = false
    ) {
        if forceSettle && preferTrailingAnchor {
            let nowUptime = ProcessInfo.processInfo.systemUptime
            if scrollBookkeeping.isForceSettlingAutoScroll
                && nowUptime - scrollBookkeeping.lastExplicitScrollToBottomUptime < 0.12 {
                return
            }
            scrollBookkeeping.lastExplicitScrollToBottomUptime = nowUptime
        }
        #if canImport(UIKit)
        if forceSettle {
            scrollBookkeeping.haltScrollDeceleration()
        }
        #endif
        if forceSettle {
            scrollBookkeeping.olderMessagesLoadTask?.cancel()
            scrollBookkeeping.olderMessagesLoadTask = nil
            isLoadingOlderMessages = false
            scrollBookkeeping.isAutoScrollPinnedSnapshot = true
            store.isAutoScrollPinnedToBottom = true
        } else if scrollBookkeeping.isForceSettlingAutoScroll {
            // An explicit user-send / backfill / tap-to-bottom force-settle is already running;
            // let it converge instead of stacking redundant LazyVStack scrollTo passes.
            return
        }

        let targetCascadeId = store.activeCascadeId
        scrollBookkeeping.isSettlingAutoScroll = true
        scrollBookkeeping.isForceSettlingAutoScroll = forceSettle
        scrollBookkeeping.settlingSnapCount = 0
        // Always materialize the concrete tail row inside LazyVStack first (never jump straight
        // to the external 1pt `chat-bottom-anchor` or mutate UIKit `contentOffset` directly, which
        // desyncs LazyVStack virtualization and flashes a blank viewport during history hydration).
        snapToBottomEdge(
            scrollProxy: scrollProxy,
            alwaysTargetBottomAnchor: true,
            useTrailingAnchor: false
        )

        scrollBookkeeping.autoScrollSettleTask?.cancel()
        scrollBookkeeping.autoScrollSettleTask = Task { @MainActor in
            defer {
                scrollBookkeeping.isSettlingAutoScroll = false
                scrollBookkeeping.isForceSettlingAutoScroll = false
                scrollBookkeeping.settlingSnapCount = 0
            }
            let settleDelaysMs = shouldAnimateLive ? [60, 180] : [20, 60]
            for (idx, delayMs) in settleDelaysMs.enumerated() {
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled,
                      store.activeCascadeId == targetCascadeId,
                      !scrollBookkeeping.isUserScrolling else { return }
                if forceSettle {
                    #if canImport(UIKit)
                    scrollBookkeeping.haltScrollDeceleration()
                    #endif
                    store.isAutoScrollPinnedToBottom = true
                } else {
                    guard store.isAutoScrollPinnedToBottom else { return }
                }
                let currentlyOccluded = scrollOverlayState.isContentOccludedBelowComposer
                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded
                if currentlyOccluded {
                    snapToBottomEdge(
                        scrollProxy: scrollProxy,
                        alwaysTargetBottomAnchor: true,
                        useTrailingAnchor: preferTrailingAnchor && idx > 0
                    )
                } else {
                    return
                }
            }
        }
    }

    #if canImport(UIKit)
    @ViewBuilder
    private func timelineCellView(
        for entry: ChatTimelineEntry,
        scrollProxy: ScrollViewProxy,
        allItemIds: [String],
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?
    ) -> some View {
        switch entry {
        case .loadEarlier:
            Button {
                loadOlderMessages(
                    scrollProxy: scrollProxy,
                    allItemIds: allItemIds,
                    currentHiddenPrefixCount: hiddenPrefixCount,
                    anchorItemId: firstRenderedItemId
                )
            } label: {
                Color.clear
                    .frame(maxWidth: .infinity)
                    .frame(height: 12)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Load earlier messages", "加载更早消息"))
            .accessibilityIdentifier("btn-load-earlier-messages")
        case .loadEarlierServerHistory(_, let isLoading):
            HStack {
                Spacer(minLength: 0)
                Button {
                    guard !isLoading else { return }
                    scrollBookkeeping.isAutoScrollPinnedSnapshot = false
                    store.isAutoScrollPinnedToBottom = false
                    store.loadFullHistoryForCascade(store.activeCascadeId)
                } label: {
                    HStack(spacing: 6) {
                        if isLoading {
                            ProgressView()
                                .controlSize(.mini)
                                .tint(AntigravityTheme.textSecondary)
                        } else {
                            Image(systemName: "clock.arrow.circlepath")
                                .font(.system(size: 12, weight: .medium))
                        }
                        Text(
                            isLoading
                                ? lang.t("Loading earlier messages...", "正在加载更早消息...")
                                : lang.t("Load earlier messages", "加载更早消息")
                        )
                        .font(.system(size: 12.5, weight: .medium))
                    }
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(AntigravityTheme.surfaceElevated.opacity(0.9), in: Capsule())
                    .overlay(
                        Capsule()
                            .stroke(AntigravityTheme.glassHairline.opacity(0.65), lineWidth: 0.75)
                    )
                }
                .buttonStyle(.plain)
                .disabled(isLoading)
                .accessibilityLabel(lang.t("Load earlier messages", "加载更早消息"))
                .accessibilityIdentifier("btn-load-earlier-server-history")
                Spacer(minLength: 0)
            }
            .padding(.top, 4)
            .padding(.bottom, 8)
        case .singleStep(
            let step,
            let isTrailingItem,
            let isFirstRow,
            let currentFeedback,
            let isTargetHostOnline,
            let isCloudConversation,
            let hasWorkspace,
            let latestConversationalStepIndex,
            let lastUserStepIndex,
            let isForkingConversation
        ):
            CascadeStepCellView(
                store: store,
                step: step,
                isTargetHostOnline: isTargetHostOnline,
                isCloudConversation: isCloudConversation,
                isTrailingItem: isTrailingItem,
                precomputedHasWorkspace: hasWorkspace,
                precomputedLatestConversationalStepIndex: latestConversationalStepIndex,
                precomputedLastUserStepIndex: lastUserStepIndex,
                onRequestRevert: {
                    pendingRevertStep = step
                }
            )
            .contextMenu {
                if let text = step.plannerResponse?.response ?? step.userInput, !text.isEmpty {
                    Button {
                        store.composerDraftText += (store.composerDraftText.isEmpty ? "" : "\n") + "> \(String(text.prefix(240)))\n"
                    } label: {
                        Label(lang.t("Quote in Reply", "引用回复"), systemImage: "text.quote")
                    }
                }
                if (step.type == .plannerResponse || step.type == .notifyUser),
                   let responseText = step.plannerResponse?.response,
                   !responseText.isEmpty,
                   step.status != .inProgress,
                   step.status != .pending,
                   step.status != .error {
                    Button {
                        store.toggleStepFeedback(for: step, kind: .positive)
                    } label: {
                        Label(
                            lang.t("Good Response", "赞"),
                            systemImage: currentFeedback == .positive ? "hand.thumbsup.fill" : "hand.thumbsup"
                        )
                    }
                    Button {
                        store.toggleStepFeedback(for: step, kind: .negative)
                    } label: {
                        Label(
                            lang.t("Bad Response", "踩"),
                            systemImage: currentFeedback == .negative ? "hand.thumbsdown.fill" : "hand.thumbsdown"
                        )
                    }
                    if store.canForkStep(
                        step,
                        isCloudConversation: isCloudConversation,
                        isStepActivelyStreaming: false
                    ) {
                        Menu {
                            ForEach(ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace), id: \.self) { target in
                                Button {
                                    store.forkConversation(fromStep: step, target: target)
                                } label: {
                                    Label(
                                        target == .newWorktree
                                            ? lang.t("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
                                            : lang.t("Fork in Current Folder", "在当前文件夹中分叉"),
                                        systemImage: target == .newWorktree ? "arrow.triangle.branch" : "folder"
                                    )
                                }
                                .disabled(isForkingConversation)
                            }
                        } label: {
                            Label(
                                lang.t("Fork Conversation", "分叉对话"),
                                systemImage: "arrow.triangle.branch"
                            )
                        }
                    }
                }
                if store.isStepRevertible(
                    step,
                    isCloudConversation: isCloudConversation
                ) {
                    Button(role: .destructive) {
                        pendingRevertStep = step
                    } label: {
                        Label(lang.t("Undo to Here", "回退到此消息"), systemImage: "arrow.uturn.backward")
                    }
                }
            }
            .padding(.top, isFirstRow ? 0 : 9)
        case .evidenceGroupHeader(
            let groupId,
            let stepCount,
            let hasActiveStep,
            let metadata,
            let isExpanded,
            let isTrailingItem,
            let isFirstRow,
            let isPlanExpanded,
            let isActivelyStreamingTrailing
        ):
            CascadeEvidenceGroupHeaderView(
                groupId: groupId,
                stepCount: stepCount,
                hasActiveStep: hasActiveStep,
                metadata: metadata,
                isExpanded: isExpanded,
                isPlanExpanded: isPlanExpanded,
                isTrailingItem: isTrailingItem,
                isCascadeStreaming: isActivelyStreamingTrailing,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                onToggleExpanded: {
                    store.toggleEvidenceGroupExpanded(groupId: groupId)
                },
                onTogglePlanExpanded: {
                    store.toggleStepPlanExpanded(groupId: groupId)
                }
            )
            .equatable()
            .padding(.top, isFirstRow ? 0 : 9)
        case .evidenceStepRow(_, let step, let position, let isTerminalExpanded):
            CascadeEvidenceStepRowView(
                step: step,
                position: position,
                isTerminalExpanded: isTerminalExpanded,
                lang: lang,
                onOpenCodeAction: { ca, stepIdx in
                    if ca.isArtifactFile {
                        let lower = ca.targetFileUri.lowercased()
                        if lower.contains("plan") && lower.hasSuffix(".md") {
                            store.currentRoute = .planReview
                        } else if store.activeArtifacts.contains(where: { $0.artifactPath == ca.targetFileUri }) {
                            store.presentedSheet = .richArtifactViewer(artifactPath: ca.targetFileUri)
                        } else {
                            store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                        }
                    } else {
                        store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                    }
                },
                onOpenViewFile: { vf, stepIdx in
                    store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: stepIdx)
                },
                onToggleTerminalOutput: { stepId in
                    store.toggleTerminalOutputExpanded(stepId: stepId)
                }
            )
            .equatable()
            .padding(.top, (position == .first || position == .only) ? 8 : 0)
        case .workingIndicator(let isFirstRow, let isAnimated):
            AntigravityWorkingIndicatorView(
                title: lang.t("Working…", "处理中…"),
                isAnimated: isAnimated
            )
            .frame(maxWidth: .infinity, minHeight: 28, alignment: .leading)
            .padding(.vertical, 2)
            .padding(.top, isFirstRow ? 0 : 9)
            .accessibilityIdentifier("chat-inline-working-indicator")
        case .subagentBlockedHeader(let count):
            HStack(spacing: 6) {
                Circle()
                    .fill(AntigravityTheme.statusWaiting)
                    .frame(width: 7, height: 7)
                Text(
                    count == 1
                        ? lang.t("1 subagent blocked", "1 个子代理等待审批")
                        : lang.t("\(count) subagents blocked", "\(count) 个子代理等待审批")
                )
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 4)
            .padding(.top, 13)
            .accessibilityIdentifier("chat-subagent-blocked-header")
        case .subagentWaiting(let subStep):
            if subStep.effectiveRequestedInteraction != nil {
                let roleTitle = subStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines)
                let summaryText = subStep.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
                VStack(alignment: .leading, spacing: 3) {
                    Text(
                        (roleTitle?.isEmpty == false ? roleTitle! : nil)
                            ?? (summaryText?.isEmpty == false ? summaryText! : nil)
                            ?? lang.t("Subagent action pending approval", "子代理操作等待审批")
                    )
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
                    Text(lang.t("Waiting for user input.", "等待你的确认。"))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 4)
                .accessibilityIdentifier("row-subagent-waiting-status-\(subStep.stepIndex)")
            }
        }
    }
    #endif

    public var body: some View {
        let allDisplayItems = store.displayItems
        let allItemIds = allDisplayItems.map(\.id)
        let isSameWindowCascade = windowStateCascadeId == store.activeCascadeId
        let tailWindow = ChatTailWindowPolicy.resolve(
            itemIds: allItemIds,
            anchoredTopItemId: isSameWindowCascade ? anchoredTopItemId : nil,
            anchoredHiddenPrefixCount: isSameWindowCascade ? anchoredHiddenPrefixCount : 0,
            previousTotalCount: isSameWindowCascade ? lastTotalDisplayItemCount : 0,
            pageSize: ChatTailWindowPolicy.defaultPageSize,
            disableWindowing: store.isVerificationMode && !store.isLiveBackendConnected
        )
        let hiddenPrefixCount = tailWindow.hiddenPrefixCount
        let renderedItems = hiddenPrefixCount > 0
            ? Array(allDisplayItems.dropFirst(hiddenPrefixCount))
            : allDisplayItems
        let trailingDisplayItemId = allDisplayItems.last?.id
        let renderedRows = CascadeTimelineRow.flatten(
            items: renderedItems,
            expandedEvidenceGroupIds: store.expandedEvidenceGroupIds,
            trailingDisplayItemId: trailingDisplayItemId
        )
        let firstRenderedRowId = renderedRows.first?.id
        let activeWorkspaceHasUri: Bool = {
            if let ws = activeProjectWorkspace?.workspaceUri,
               !ws.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return true
            }
            if let ws = store.activeSummary?.workspaceUri,
               !ws.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return true
            }
            return false
        }()
        let latestConversationalStepIndex: Int = store.activeSteps.reversed().first(where: {
            $0.type == .userInput || $0.type == .plannerResponse || $0.type == .notifyUser
        })?.stepIndex ?? -1
        let lastUserStepIndex: Int? = store.activeSteps.reversed().first(where: {
            $0.type == .userInput
        })?.stepIndex
        let isCurrentTargetHostOnline = store.isDeviceNetworkReachable
            && isActiveSessionHostOnline
            && (isActiveSessionCloud || store.isLiveBackendConnected)
        let pullToRefreshPolicy = currentPullToRefreshPolicy(hiddenPrefixCount: hiddenPrefixCount)
        let floatingPill = floatingHistoryLoadingPillState

        VStack(spacing: 0) {
            chatTopNavigationBar
                .antigravityDismissKeyboardOnTap()

            if isActiveSessionCloud {
                Rectangle()
                    .fill(AntigravityTheme.accentPeriwinkle.opacity(0.25))
                    .frame(height: 1)
                    .accessibilityElement(children: .ignore)
                    .accessibilityIdentifier("chat-header-cloud-divider")
            } else {
                Divider()
                    .overlay(AntigravityTheme.subtleDivider)
            }

            // Avoid wrapping the chat scroll view + docked composer in a `GeometryReader`
            // with an explicit fixed frame so SwiftUI's native keyboard safe-area layout
            // tracks `.scrollDismissesKeyboard(.interactively)` smoothly frame-by-frame.
            ZStack(alignment: .bottom) {
                AntigravityDuoFoldedOverlayContainer {
                    ScrollViewReader { scrollProxy in
                ZStack(alignment: .top) {
                    if !isStaticESDDFixtureView && allDisplayItems.isEmpty {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 9) {
                                emptyOrLoadingSessionCard
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .antigravityReadableContentWidth()
                            .background(
                                ChatScrollViewPullToRefreshBridge(
                                    isEnabled: pullToRefreshPolicy.isRefreshControlEnabled
                                ) {
                                    await performPullToRefresh(hiddenPrefixCount: hiddenPrefixCount)
                                }
                            )
                        }
                        .scrollBounceBehavior(.always, axes: .vertical)
                        .scrollDismissesKeyboard(.interactively)
                    } else {
                        Group {
                            #if canImport(UIKit)
                            if !isStaticESDDFixtureView {
                                let lastItemShowsActiveProgress = renderedItems.last?.isActivelyShowingInlineProgress(
                                    isTrailingItem: renderedItems.last?.id == trailingDisplayItemId,
                                    isSessionStreaming: store.isCascadeStreaming
                                ) ?? false
                                let subagentWaitings = store.activeSubagentWaitingSteps
                                let dockedWaitingKey: String? = {
                                    guard !isTurnStopped,
                                          let docked = store.pendingWaitingStep,
                                          docked.effectiveRequestedInteraction != nil else { return nil }
                                    return docked.waitingInteractionKey
                                }()
                                let inlineSubagentWaitings = subagentWaitings.filter {
                                    $0.waitingInteractionKey != dockedWaitingKey && $0.effectiveRequestedInteraction != nil
                                }
                                let timelineEntries: [ChatTimelineEntry] = {
                                    var entries: [ChatTimelineEntry] = []
                                    entries.reserveCapacity(renderedRows.count + inlineSubagentWaitings.count + 3)
                                    if hiddenPrefixCount > 0 {
                                        entries.append(.loadEarlier(hiddenCount: hiddenPrefixCount))
                                    } else if hasUnloadedServerHistoryPrefix,
                                              let firstStepIdx = store.activeSteps.first?.stepIndex,
                                              firstStepIdx > 0 {
                                        entries.append(
                                            .loadEarlierServerHistory(
                                                earlierCount: firstStepIdx,
                                                isLoading: store.isLoadingSteps
                                            )
                                        )
                                    }
                                    for row in renderedRows {
                                        let isFirstRow = (row.id == firstRenderedRowId)
                                        switch row {
                                        case .singleStep(let step, let isTrailingItem):
                                            entries.append(
                                                .singleStep(
                                                    step: step,
                                                    isTrailingItem: isTrailingItem,
                                                    isFirstRow: isFirstRow,
                                                    feedback: store.feedbackKind(for: step),
                                                    isTargetHostOnline: isCurrentTargetHostOnline,
                                                    isCloudConversation: isActiveSessionCloud,
                                                    hasWorkspace: activeWorkspaceHasUri,
                                                    latestConversationalStepIndex: latestConversationalStepIndex,
                                                    lastUserStepIndex: lastUserStepIndex,
                                                    isForkingConversation: store.isForkingConversation
                                                )
                                            )
                                        case .evidenceGroupHeader(
                                            let groupId,
                                            let stepCount,
                                            let hasActiveStep,
                                            let metadata,
                                            let isExpanded,
                                            let isTrailingItem
                                        ):
                                            entries.append(
                                                .evidenceGroupHeader(
                                                    groupId: groupId,
                                                    stepCount: stepCount,
                                                    hasActiveStep: hasActiveStep,
                                                    metadata: metadata,
                                                    isExpanded: isExpanded,
                                                    isTrailingItem: isTrailingItem,
                                                    isFirstRow: isFirstRow,
                                                    isPlanExpanded: store.expandedStepPlanGroupIds.contains(groupId),
                                                    isActivelyStreamingTrailing: isTrailingItem && store.isCascadeStreaming
                                                )
                                            )
                                        case .evidenceStepRow(let groupId, let step, let position):
                                            entries.append(
                                                .evidenceStepRow(
                                                    groupId: groupId,
                                                    step: step,
                                                    position: position,
                                                    isTerminalExpanded: store.expandedTerminalStepIds.contains(step.id)
                                                )
                                            )
                                        }
                                    }
                                    if store.isCascadeStreaming && !lastItemShowsActiveProgress {
                                        entries.append(.workingIndicator(isFirstRow: renderedRows.isEmpty, isAnimated: shouldAnimateLive))
                                    }
                                    if !subagentWaitings.isEmpty {
                                        entries.append(.subagentBlockedHeader(count: subagentWaitings.count))
                                        for subStep in inlineSubagentWaitings {
                                            entries.append(.subagentWaiting(subStep))
                                        }
                                    }
                                    return entries
                                }()
                                let timelineRenderFingerprint: Int = {
                                    var hasher = Hasher()
                                    hasher.combine(store.displayItemsRevisionByCascadeId[store.activeCascadeId] ?? 0)
                                    hasher.combine(store.timelineInteractionRevision)
                                    hasher.combine(allDisplayItems.count)
                                    hasher.combine(hiddenPrefixCount)
                                    hasher.combine(hasUnloadedServerHistoryPrefix)
                                    hasher.combine(hasUnloadedServerHistoryPrefix && store.isLoadingSteps)
                                    hasher.combine(renderedRows.count)
                                    hasher.combine(store.isCascadeStreaming)
                                    hasher.combine(isCurrentTargetHostOnline)
                                    hasher.combine(isActiveSessionCloud)
                                    hasher.combine(activeWorkspaceHasUri)
                                    hasher.combine(latestConversationalStepIndex)
                                    hasher.combine(lastUserStepIndex)
                                    hasher.combine(store.isForkingConversation)
                                    hasher.combine(store.expandedEvidenceGroupIds.count)
                                    hasher.combine(store.expandedStepPlanGroupIds.count)
                                    hasher.combine(store.expandedTerminalStepIds.count)
                                    hasher.combine(store.stepFeedbackByStepId.count)
                                    hasher.combine(inlineSubagentWaitings.count)
                                    return hasher.finalize()
                                }()
                                ChatTimelineCollectionView(
                                    cascadeId: store.activeCascadeId,
                                    entries: timelineEntries,
                                    renderFingerprint: timelineRenderFingerprint,
                                    expandedEvidenceGroupCount: store.expandedEvidenceGroupIds.count,
                                    isPullToRefreshEnabled: pullToRefreshPolicy.isRefreshControlEnabled,
                                    hiddenPrefixCount: hiddenPrefixCount,
                                    firstRenderedItemId: renderedItems.first?.id,
                                    isAutoScrollPinnedToBottom: store.isAutoScrollPinnedToBottom,
                                    scrollToBottomNonce: store.userScrollToBottomNonce,
                                    onAttachController: { controller in
                                        scrollBookkeeping.timelineController = controller
                                    },
                                    onPullToRefresh: {
                                        await performPullToRefresh(hiddenPrefixCount: hiddenPrefixCount)
                                    },
                                    onOcclusionChanged: { occluded in
                                        scrollBookkeeping.latestScrollLayoutSnapshot = ChatScrollLayoutSnapshot(
                                            contentHeight: scrollBookkeeping.latestScrollLayoutSnapshot.contentHeight,
                                            containerHeight: max(1, scrollBookkeeping.latestScrollLayoutSnapshot.containerHeight),
                                            isOccluded: occluded
                                        )
                                        if scrollOverlayState.isContentOccludedBelowComposer != occluded {
                                            scrollOverlayState.isContentOccludedBelowComposer = occluded
                                        }
                                    },
                                    onUserScrollingChanged: { userDriving in
                                        scrollBookkeeping.isUserScrolling = userDriving
                                        if userDriving {
                                            scrollBookkeeping.cancelAutoScrollSettle()
                                        }
                                    },
                                    onAutoScrollPinnedChanged: { isPinned in
                                        scrollBookkeeping.isAutoScrollPinnedSnapshot = isPinned
                                        if store.isAutoScrollPinnedToBottom != isPinned {
                                            store.isAutoScrollPinnedToBottom = isPinned
                                        }
                                    },
                                    onTriggerLoadOlder: { anchorId in
                                        if hasSettledInitialScroll
                                            && !isLoadingOlderMessages
                                            && !isPullRefreshing
                                            && !scrollBookkeeping.isSettlingAutoScroll
                                            && !store.isLoadingSteps
                                            && !isAwaitingHistoricalPrefix
                                            && !store.isAutoScrollPinnedToBottom {
                                            loadOlderMessages(
                                                scrollProxy: scrollProxy,
                                                allItemIds: allItemIds,
                                                currentHiddenPrefixCount: hiddenPrefixCount,
                                                anchorItemId: anchorId
                                            )
                                        }
                                    },
                                    cellContent: { entry in
                                        timelineCellView(
                                            for: entry,
                                            scrollProxy: scrollProxy,
                                            allItemIds: allItemIds,
                                            hiddenPrefixCount: hiddenPrefixCount,
                                            firstRenderedItemId: renderedItems.first?.id
                                        )
                                        .environment(\.antigravityInspectArtifact) { uri in
                                            inspectedArtifactURI = uri
                                        }
                                        .environment(\.antigravityOpenImagePreview) { presentation in
                                            imagePreviewPresentation = presentation
                                        }
                                        .environment(\.antigravityShowDesktopOnlyLinkNotice) { kind in
                                            desktopOnlyLinkNotice = kind
                                        }
                                        // `UIHostingConfiguration` cells don't inherit custom SwiftUI
                                        // environment, so forward the Duo profile for the 720pt readable measure.
                                        .antigravityReadableContentWidth()
                                        .environment(\.antigravityDuoLayoutProfile, duoLayout)
                                    }
                                )
                            } else {
                                ScrollView {
                                    VStack(alignment: .leading, spacing: 9) {
                                        staticRateLimiterShowcaseBody
                                        Color.clear
                                            .frame(height: 1)
                                            .id("chat-bottom-anchor")
                                    }
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 8)
                                    .antigravityReadableContentWidth()
                                }
                                .id("chat-scroll-esdd")
                                .scrollBounceBehavior(.always, axes: .vertical)
                                .scrollDismissesKeyboard(.interactively)
                                .antigravityTrackBottomOcclusion(
                                    isOccluded: Binding(
                                        get: { scrollOverlayState.isContentOccludedBelowComposer },
                                        set: { scrollOverlayState.isContentOccludedBelowComposer = $0 }
                                    ),
                                    isUserScrolling: Binding(
                                        get: { scrollBookkeeping.isUserScrolling },
                                        set: { scrollBookkeeping.isUserScrolling = $0 }
                                    )
                                ) { isPinned in
                                    scrollBookkeeping.isAutoScrollPinnedSnapshot = isPinned
                                    if store.isAutoScrollPinnedToBottom != isPinned {
                                        store.isAutoScrollPinnedToBottom = isPinned
                                    }
                                }
                            }
                            #else
                            ScrollView {
                                VStack(alignment: .leading, spacing: 9) {
                                    staticRateLimiterShowcaseBody
                                    Color.clear
                                        .frame(height: 1)
                                        .id("chat-bottom-anchor")
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 8)
                                .antigravityReadableContentWidth()
                            }
                            .id(isStaticESDDFixtureView ? "chat-scroll-esdd" : "chat-scroll-\(store.activeCascadeId)")
                            #endif
                        }
                        .onAppear {
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count
                            if isStaticESDDFixtureView {
                                scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                                DispatchQueue.main.async {
                                    scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                                }
                            }
                        }
                        .task(id: store.activeCascadeId) {
                            guard !isStaticESDDFixtureView else { return }
                            let targetCascadeId = store.activeCascadeId
                            guard anchoredCascadeId != targetCascadeId else {
                                if !hasSettledInitialScroll {
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }
                            await settleInitialScrollToBottom(
                                scrollProxy: scrollProxy,
                                cascadeId: targetCascadeId
                            )
                        }
                        .onChange(of: store.userScrollToBottomNonce) { _, _ in
                            guard !isStaticESDDFixtureView else { return }
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: true
                            )
                        }
                        .onChange(of: streamingFollowSignature) { _, _ in
                            let didBackfillHistoryPrepend = tailWindow.didBackfillHistoryPrepend
                            let didGrowTotalCount = allDisplayItems.count > lastTotalDisplayItemCount
                            windowStateCascadeId = store.activeCascadeId
                            anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                            anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                            lastTotalDisplayItemCount = allDisplayItems.count

                            guard !isStaticESDDFixtureView,
                                  !scrollBookkeeping.isUserScrolling,
                                  store.isAutoScrollPinnedToBottom else { return }

                            if didBackfillHistoryPrepend {
                                // Historical messages arrived above a freshly sent optimistic message
                                // (e.g. 1 -> 60+ items). Cancel any spurious top pagination and snap
                                // directly to the bottom without animation so LazyVStack materializes
                                // the tail cleanly instead of overshooting into a blank viewport.
                                scrollBookkeeping.olderMessagesLoadTask?.cancel()
                                scrollBookkeeping.olderMessagesLoadTask = nil
                                isLoadingOlderMessages = false
                                scrollToBottom(
                                    scrollProxy: scrollProxy,
                                    forceSettle: true
                                )
                                if !isAwaitingHistoricalPrefix {
                                    anchoredCascadeId = store.activeCascadeId
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }

                            guard !isLoadingOlderMessages else { return }
                            if !hasSettledInitialScroll {
                                // Steps arrived/updated while initial entry scroll is still settling
                                // (e.g. fresh server sync replacing cached steps). Only snap when
                                // occluded or new items were added so unchanged idle syncs never flash.
                                if didGrowTotalCount
                                    || store.isCascadeStreaming
                                    || scrollOverlayState.isContentOccludedBelowComposer
                                    || scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                                    snapToBottomEdge(scrollProxy: scrollProxy)
                                }
                                if !isAwaitingHistoricalPrefix && !store.isLoadingSteps {
                                    anchoredCascadeId = store.activeCascadeId
                                    hasSettledInitialScroll = true
                                    scrollBookkeeping.hasSettledInitialScrollSnapshot = true
                                }
                                return
                            }
                            if !store.isCascadeStreaming
                                && !didGrowTotalCount
                                && !scrollOverlayState.isContentOccludedBelowComposer
                                && !scrollBookkeeping.latestScrollLayoutSnapshot.isOccluded {
                                // Already flush at the bottom on an idle sync update; skip redundant scroll.
                                return
                            }
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: false
                            )
                        }
                        .onDisappear {
                            scrollBookkeeping.cancelAutoScrollSettle()
                        }
                        .onChange(of: store.isCascadeStreaming) { wasStreaming, nowStreaming in
                            if wasStreaming && !nowStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .onChange(of: store.isLiveBackendConnected) { _, connected in
                            if connected && !store.isCascadeStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .onAppear {
                            if !store.isCascadeStreaming {
                                store.flushNextQueuedMessageIfIdle()
                            }
                        }
                        .task(id: offlineReconnectWatchKey) {
                            guard !store.isVerificationMode,
                                  !isActiveSessionCloud,
                                  store.hasPairedBackend,
                                  store.isDeviceNetworkReachable,
                                  !isActiveSessionHostOnline,
                                  store.activeSteps.isEmpty,
                                  activePendingDraft == nil,
                                  !store.isBrandNewEmptyCascade(store.activeCascadeId) else {
                                return
                            }
                            let intervalNs: UInt64 = store.isLowPowerModeEnabled
                                ? 25_000_000_000
                                : 10_000_000_000
                            while !Task.isCancelled
                                && store.isDeviceNetworkReachable
                                && !isActiveSessionHostOnline
                                && store.activeSteps.isEmpty {
                                if store.activeHost.channel == .cloudRelay {
                                    await store.refreshAvailableRelayHostsIfStale(
                                        minIntervalSeconds: 8.0,
                                        verifyEndToEnd: false
                                    )
                                }
                                if Task.isCancelled || isActiveSessionHostOnline || !store.activeSteps.isEmpty {
                                    break
                                }
                                try? await Task.sleep(nanoseconds: intervalNs)
                            }
                        }
                    }

                }
                .overlay(alignment: .top) {
                    ZStack(alignment: .top) {
                        if let floatingPill {
                            AntigravityFloatingLoadingPill(
                                title: floatingPill.title,
                                isAnimated: shouldAnimateLive
                            )
                            .padding(.top, 10)
                            .allowsHitTesting(false)
                            .transition(.move(edge: .top).combined(with: .opacity))
                            .accessibilityIdentifier(floatingPill.accessibilityId)
                        }
                    }
                    .animation(.easeOut(duration: 0.2), value: floatingPill?.title)
                }
                .antigravityDismissKeyboardOnTap(
                    isEnabled: !draftState.isAutocompletePopupVisible
                )
                .modifier(
                    CascadeScrollToBottomOverlayHost(
                        overlayState: scrollOverlayState,
                        isEligible: (isStaticESDDFixtureView
                            || hasSettledInitialScroll
                            || !store.isAutoScrollPinnedToBottom)
                            && (isStaticESDDFixtureView || !allDisplayItems.isEmpty),
                        accessibilityLabel: lang.t("Scroll to bottom", "滚动到底部"),
                        isAnimated: shouldAnimateLive
                    ) {
                        scrollBookkeeping.deferredOlderLoadAction = nil
                        if isStaticESDDFixtureView {
                            scrollProxy.scrollTo("chat-bottom-anchor", anchor: .bottom)
                        } else {
                            scrollToBottom(
                                scrollProxy: scrollProxy,
                                forceSettle: true,
                                preferTrailingAnchor: true
                            )
                        }
                    }
                )
                .environment(\.antigravityInspectArtifact) { uri in
                    inspectedArtifactURI = uri
                }
                .environment(\.antigravityOpenImagePreview) { presentation in
                    imagePreviewPresentation = presentation
                }
                .environment(\.antigravityShowDesktopOnlyLinkNotice) { kind in
                    desktopOnlyLinkNotice = kind
                }

                let hasInlineFailedBubble: Bool = {
                    guard let failed = store.activeFailedSend else { return false }
                    let trimmedFailed = failed.message.trimmingCharacters(in: .whitespacesAndNewlines)
                    return store.activeSteps.contains { step in
                        step.type == .userInput && (
                            step.stepIndex == failed.stepIndex
                                || (!trimmedFailed.isEmpty
                                    && step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) == trimmedFailed)
                        )
                    }
                }()
                if store.isForkingConversation {
                    let progressText: String = {
                        switch store.forkProgressTarget {
                        case .newWorktree:
                            return lang.t(
                                "Creating git worktree for the forked conversation...",
                                "正在为分叉对话创建 Git Worktree…"
                            )
                        case .newWorkspace:
                            return lang.t(
                                "Creating workspace for the forked conversation...",
                                "正在为分叉对话创建工作区…"
                            )
                        default:
                            return lang.t(
                                "Creating the forked conversation...",
                                "正在创建分叉对话…"
                            )
                        }
                    }()
                    HStack(alignment: .center, spacing: 8) {
                        ProgressView()
                            .controlSize(.small)
                            .tint(AntigravityTheme.accentPeriwinkle)
                        Text(progressText)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer(minLength: 4)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, 14)
                    .padding(.bottom, 6)
                    .accessibilityIdentifier("chat-fork-progress-banner")
                }

                if let forkWarning = store.forkWarningBannerText, !forkWarning.isEmpty {
                    HStack(alignment: .center, spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(forkWarning)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 4)
                        Button(lang.t("Dismiss", "关闭")) {
                            store.dismissForkWarning()
                        }
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("chat-fork-warning-dismiss")
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.statusWaiting.opacity(0.4), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, 14)
                    .padding(.bottom, 6)
                    .accessibilityIdentifier("chat-fork-warning-banner")
                }

                let hasInlineDockedApprovalFailure = !isStaticESDDFixtureView
                    && store.pendingWaitingStep.flatMap { store.approvalFailureMessage(for: $0) } != nil
                let shouldHideDuplicateApprovalBanner = hasInlineDockedApprovalFailure
                    && (store.stepLoadErrorText?.hasPrefix("Approval failed:") == true)
                if !allDisplayItems.isEmpty, !hasInlineFailedBubble, !shouldHideDuplicateApprovalBanner, let errText = store.stepLoadErrorText {
                    HStack(alignment: .center, spacing: 8) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 7, height: 7)
                        Text(errText)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 4)
                        HStack(spacing: 10) {
                            Button(lang.t("Retry", "重试")) {
                                if store.activeFailedSend != nil {
                                    store.retryLastFailedSend()
                                } else {
                                    store.stepLoadErrorText = nil
                                    store.syncStepsForCascade(
                                        store.activeCascadeId,
                                        pollUntilIdle: true,
                                        forceRefresh: true,
                                        showLatestSyncIndicator: true
                                    )
                                }
                            }
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("chat-inline-error-retry")

                            Button(lang.t("Dismiss", "关闭")) {
                                store.stepLoadErrorText = nil
                            }
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("chat-inline-error-dismiss")
                        }
                        .fixedSize()
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .padding(.horizontal, 14)
                    .padding(.top, 4)
                }

                // Above-Composer Approval Dock / Status Strip:
                // - In static ESDD verification mode: keep legacy status strip for pixel-locked fixtures.
                // - In live mode: non-question approvals take over the bottom composer dock directly
                //   (matching Antigravity Browser 2.38.0 `interaction-takeover-card`), reclaiming vertical
                //   transcript space instead of double-stacking card + full composer.
                let activeLiveApprovalTakeover: (step: CascadeStep, req: RequestedInteraction)? = {
                    guard !isStaticESDDFixtureView,
                          activePendingDraft == nil,
                          !isTurnStopped,
                          let waitingStep = store.pendingWaitingStep,
                          let waitingReq = waitingStep.effectiveRequestedInteraction,
                          waitingReq.kind != .askQuestion,
                          waitingReq.kind != .elicitation else { return nil }
                    return (waitingStep, waitingReq)
                }()

                if isStaticESDDFixtureView {
                    waitingStatusStrip(scrollProxy: scrollProxy)
                        .padding(.horizontal, 14)
                        .padding(.top, 4)
                } else if activePendingDraft == nil,
                          !isTurnStopped,
                          activeLiveApprovalTakeover == nil,
                          let waitingStep = store.pendingWaitingStep,
                          let waitingReq = waitingStep.effectiveRequestedInteraction,
                          (waitingReq.kind == .askQuestion || waitingReq.kind == .elicitation) {
                    dockedQuestionPromptCard(for: waitingStep, requested: waitingReq)
                        .padding(.horizontal, 14)
                        .padding(.top, 6)
                        .padding(.bottom, 2)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
                } overlay: {
                        // Docked Bottom Area: live approval takeover card (Option A) OR normal Chat Composer.
                        let bottomTakeover: (step: CascadeStep, req: RequestedInteraction)? = {
                            guard !isStaticESDDFixtureView,
                                  activePendingDraft == nil,
                                  !isTurnStopped,
                                  let waitingStep = store.pendingWaitingStep,
                                  let waitingReq = waitingStep.effectiveRequestedInteraction,
                                  waitingReq.kind != .askQuestion,
                                  waitingReq.kind != .elicitation else { return nil }
                            return (waitingStep, waitingReq)
                        }()

                        if let takeover = bottomTakeover {
                            StepInlineApprovalCardView(
                                store: store,
                                step: takeover.step,
                                requested: takeover.req
                            )
                            .padding(.horizontal, 12)
                            .padding(.top, 6)
                            .padding(.bottom, 8)
                            .antigravityReadableContentWidth()
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                        } else {
                            // Docked Bottom Composer (isolated in child view so typing never invalidates the message list)
                            CascadeComposerDockSection(
                                store: store,
                                draftState: draftState,
                                isActiveSessionCloud: isActiveSessionCloud,
                                isSendBlocked: isPendingDraftSendBlocked,
                                persistsDraftToStore: !isStaticESDDFixtureView
                            ) {
                                if let draft = activePendingDraft {
                                    CascadeDraftTargetSelectorBarView(
                                        store: store,
                                        draft: draft,
                                        activeProjectWorkspaceName: activeProjectWorkspace?.name,
                                        activeHostDisplayName: activeHostDisplayName,
                                        isPendingDraftSendBlocked: isPendingDraftSendBlocked
                                    )
                                    .padding(.horizontal, 14)
                                    .padding(.top, 6)
                                    .padding(.bottom, 2)
                                }
                            }
                            .antigravityReadableContentWidth()
                        }
                    }

                    CascadeAutocompleteOverlay(
                        store: store,
                        draftState: draftState,
                        isActiveSessionCloud: isActiveSessionCloud,
                        isNewConversation: activePendingDraft != nil,
                        workspaceUri: activeChatMentionWorkspaceUri,
                        instanceUuidOverride: activePendingDraft?.originInstanceUuid ?? store.activeSummary?.originInstanceUuid,
                        lang: lang
                    )
                    .antigravityReadableContentWidth()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(draftState.chatBodyHeight - newHeight) > 1 {
                    draftState.chatBodyHeight = newHeight
                }
            }
        }
        .background(AntigravityTheme.canvasObsidian)
        .onChange(of: store.isCascadeStreaming) { _, streaming in
            if streaming {
                isTurnStopped = false
            }
        }
        .onChange(of: store.isLiveBackendConnected) { _, nowConnected in
            if nowConnected && !store.activeCascadeId.isEmpty
                && !store.isUnsentLocalNewConversation(store.activeCascadeId)
                && !store.isBrandNewEmptyCascade(store.activeCascadeId) {
                store.syncStepsForCascade(
                    store.activeCascadeId,
                    pollUntilIdle: true,
                    forceRefresh: false,
                    bypassIdleCache: true,
                    showLatestSyncIndicator: store.isSyncingLatestSteps
                )
                store.flushNextQueuedMessageIfIdle()
            }
        }
        .onChange(of: isActiveSessionHostOnline) { wasOnline, nowOnline in
            if !wasOnline && nowOnline && !store.activeCascadeId.isEmpty {
                if !store.isUnsentLocalNewConversation(store.activeCascadeId)
                    && !store.isBrandNewEmptyCascade(store.activeCascadeId) {
                    store.syncStepsForCascade(
                        store.activeCascadeId,
                        pollUntilIdle: true,
                        forceRefresh: false,
                        bypassIdleCache: true
                    )
                }
                store.flushNextQueuedMessageIfIdle()
            }
        }
        .onChange(of: store.activeCascadeId) { _, newCid in
            if (store.hasPairedBackend || store.isLiveBackendConnected)
                && !newCid.isEmpty
                && (store.stepsByCascadeId[newCid] ?? []).isEmpty
                && !store.isUnsentLocalNewConversation(newCid)
                && !store.isBrandNewEmptyCascade(newCid)
                && !store.hasActiveStepSync(for: newCid) {
                store.syncStepsForCascade(newCid, pollUntilIdle: true, forceRefresh: false)
            }
        }
        .task(id: store.activeCascadeId) {
            if !isStaticESDDFixtureView && draftState.draftText != store.composerDraftText {
                draftState.draftText = store.composerDraftText
            }
            isTurnStopped = false
            draftState.isMentionPopupDismissed = false
            pendingRevertStep = nil
            scrollBookkeeping.cancelAllTasks()
            isLoadingOlderMessages = false
            isPullRefreshing = false
            scrollBookkeeping.isUserScrolling = false
            scrollBookkeeping.isScrollPhaseIdle = true
            scrollBookkeeping.isAutoScrollPinnedSnapshot = true
            store.isAutoScrollPinnedToBottom = true
            if windowStateCascadeId != store.activeCascadeId {
                windowStateCascadeId = store.activeCascadeId
                anchoredTopItemId = nil
                anchoredHiddenPrefixCount = 0
                lastTotalDisplayItemCount = 0
            }
            if anchoredCascadeId != store.activeCascadeId {
                hasSettledInitialScroll = false
                scrollBookkeeping.hasSettledInitialScrollSnapshot = false
                scrollBookkeeping.initialSettleSnapCount = 0
                if store.displayItems.isEmpty {
                    scrollOverlayState.isContentOccludedBelowComposer = false
                    scrollBookkeeping.latestScrollLayoutSnapshot = .empty
                }
            }
            if (store.hasPairedBackend || store.isLiveBackendConnected)
                && !store.activeCascadeId.isEmpty
                && store.lastFailedSendByCascadeId[store.activeCascadeId] == nil
                && !store.hasActiveStepSync(for: store.activeCascadeId) {
                if store.isUnsentLocalNewConversation(store.activeCascadeId) {
                    store.isLoadingSteps = false
                } else {
                    store.syncStepsForCascade(
                        store.activeCascadeId,
                        pollUntilIdle: true,
                        forceRefresh: false
                    )
                }
            }
            if !store.isCascadeStreaming && isActiveSessionHostOnline {
                store.flushNextQueuedMessageIfIdle()
            }
            if activePendingDraft != nil,
               !store.isVerificationMode,
               store.hasPairedBackend,
               store.isDeviceNetworkReachable,
               store.activeHost.channel == .cloudRelay {
                await store.refreshAvailableRelayHostsIfStale(
                    minIntervalSeconds: 3.0,
                    verifyEndToEnd: false
                )
            }
        }
        .onDisappear {
            pendingRevertStep = nil
            isRenameAlertPresented = false
            scrollBookkeeping.cancelAllTasks()
            isLoadingOlderMessages = false
            isPullRefreshing = false
            if case .cascadeChat = store.activeRoute {
                return
            }
            dismissChatKeyboard()
            anchoredCascadeId = nil
            windowStateCascadeId = ""
            anchoredTopItemId = nil
            anchoredHiddenPrefixCount = 0
            lastTotalDisplayItemCount = 0
            hasSettledInitialScroll = false
            scrollBookkeeping.hasSettledInitialScrollSnapshot = false
            scrollBookkeeping.initialSettleSnapCount = 0
            scrollBookkeeping.latestScrollLayoutSnapshot = .empty
            scrollBookkeeping.isUserScrolling = false
            scrollBookkeeping.isScrollPhaseIdle = true
            Task { @MainActor in
                if case .cascadeChat = store.activeRoute {
                    return
                }
                store.stopLiveChatStream()
            }
        }
        .sheet(item: $pendingRevertStep) { target in
            RevertConfirmationSheetView(
                store: store,
                targetStep: target,
                onCancel: {
                    pendingRevertStep = nil
                },
                onConfirm: { conversationOnly in
                    store.revertUserMessage(target, conversationOnly: conversationOnly)
                    pendingRevertStep = nil
                }
            )
            .antigravityAdaptiveSheet(detents: [.height(320), .medium])
        }
        .background {
            // Dedicated sibling anchors for hoisted artifact & full-screen image preview modals
            // (eliminates per-cell `.sheet` / `.fullScreenCover` hosts inside `LazyVStack`, CLI-IOS-008).
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(
                    isPresented: Binding(
                        get: { inspectedArtifactURI != nil },
                        set: { if !$0 { inspectedArtifactURI = nil } }
                    )
                ) {
                    if let uri = inspectedArtifactURI {
                        RemoteArtifactPreviewSheet(uri: uri, store: store)
                    }
                }
        }
        .background {
            #if os(iOS)
            Color.clear
                .frame(width: 0, height: 0)
                .fullScreenCover(item: $imagePreviewPresentation) { presentation in
                    FullScreenImagePreviewSheet(
                        items: presentation.items,
                        initialIndex: presentation.initialIndex,
                        store: store
                    )
                }
            #else
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(item: $imagePreviewPresentation) { presentation in
                    FullScreenImagePreviewSheet(
                        items: presentation.items,
                        initialIndex: presentation.initialIndex,
                        store: store
                    )
                }
            #endif
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar {
                if activePendingDraft == nil && (!(store.hasPairedBackend || store.isLiveBackendConnected) || store.totalDiffAdditions > 0 || store.totalDiffDeletions > 0) {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            store.currentRoute = .turnDiffReview
                        } label: {
                            Label(
                                "+\(store.totalDiffAdditions) -\(store.totalDiffDeletions)",
                                systemImage: "plus.forwardslash.minus"
                            )
                        }
                        .accessibilityIdentifier("toolbar-chat-diff")
                    }
                    .antigravityDuoToolbarVisibilityPriority(.high)
                }

                ToolbarItem(placement: .primaryAction) {
                    Button {
                        store.presentedSheet = .conversationOverview
                    } label: {
                        Label(
                            lang.t("Conversation Overview", "对话概览"),
                            systemImage: "sidebar.right"
                        )
                    }
                    .accessibilityIdentifier("toolbar-chat-overview")
                }
                .antigravityDuoToolbarVisibilityPriority(.automatic)

                if activePendingDraft == nil && !store.activeCascadeId.isEmpty {
                    #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                    if #available(iOS 27.0, *) {
                        ToolbarOverflowMenu {
                            chatOverflowMenuActions
                        }
                    } else {
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                chatOverflowMenuActions
                            } label: {
                                Label(lang.t("More options", "更多操作"), systemImage: "ellipsis")
                            }
                        }
                    }
                    #else
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            chatOverflowMenuActions
                        } label: {
                            Label(lang.t("More options", "更多操作"), systemImage: "ellipsis")
                        }
                    }
                    #endif
                }
            }
        }
        .background {
            Color.clear
                .frame(width: 0, height: 0)
                .alert(
                    desktopOnlyLinkNotice?.alertTitle(language: lang) ?? "",
                    isPresented: Binding(
                        get: { desktopOnlyLinkNotice != nil },
                        set: { if !$0 { desktopOnlyLinkNotice = nil } }
                    ),
                    presenting: desktopOnlyLinkNotice
                ) { _ in
                    Button(lang.t("OK", "知道了"), role: .cancel) {
                        desktopOnlyLinkNotice = nil
                    }
                } message: { kind in
                    Text(kind.alertMessage(language: lang))
                }
        }
        .alert(lang.t("Rename Conversation", "重命名会话"), isPresented: $isRenameAlertPresented) {
            TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
            Button(lang.t("Save", "保存")) {
                let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty && !store.activeCascadeId.isEmpty {
                    store.renameCascade(store.activeCascadeId, newTitle: trimmed)
                }
            }
            .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
    }

    @ViewBuilder
    private var staticRateLimiterShowcaseBody: some View {
        UserPromptContextBubbleView(
            promptText: nil,
            contextChips: ["@transfers.go", "Skill · go-testing"]
        )

        CollapsibleThoughtRowView(durationSeconds: 14)

        Text("Plan approved with your 2 comments. Tests pass — next is a load test, which needs your OK.")
            .font(.system(size: 15))
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineSpacing(2.5)
            .fixedSize(horizontal: false, vertical: true)

        EmbeddedImplementationPlanCardView(
            title: "Implementation Plan",
            statusSubtitle: "Approved · 2 comments addressed"
        ) {
            store.currentRoute = .planReview
        }

        SevenSegmentTaskProgressCardView(
            completedCount: 4,
            totalCount: 7,
            elapsedLabel: "2m 41s"
        )

        InlineCommandApprovalCardView(store: store)
    }

    @ViewBuilder
    private var emptyOrLoadingSessionCard: some View {
        if let draft = activePendingDraft {
            let isAutomationDraft = (draft.workflowCommand?.lowercased() == "/automation")
            let isNoInternet = store.hasPairedBackend && !store.isDeviceNetworkReachable
            let hasAnotherOnlineLocalHost = store.pairedLocalHosts.contains { host in
                let isCurrent = (draft.originInstanceUuid == host.instanceId)
                    || (draft.originInstanceUuid == nil && host.instanceId == store.activeHost.instanceId)
                return !isCurrent && store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
            }
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    Image(
                        systemName: isPendingDraftSendBlocked
                            ? (isNoInternet ? "wifi.slash" : "desktopcomputer")
                            : (isAutomationDraft ? "sparkles" : "bubble.left.and.bubble.right")
                    )
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(isPendingDraftSendBlocked ? AntigravityTheme.statusWaiting : AntigravityTheme.accentPeriwinkle)
                    Text(
                        isPendingDraftSendBlocked
                            ? (isNoInternet
                                ? lang.t("No internet connection", "无网络连接")
                                : lang.t("\(activeHostDisplayName) is offline", "\(activeHostDisplayName) 已离线"))
                            : (isAutomationDraft
                                ? lang.t("Create Automation with Prompt", "用提示词创建自动化")
                                : lang.t("New Conversation", "新建对话"))
                    )
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                Text(
                    isPendingDraftSendBlocked
                        ? (isNoInternet
                            ? lang.t(
                                "Connect to the internet before sending to create this automation.",
                                "当前无网络连接，无法发送。联网后再试。"
                            )
                            : (hasAnotherOnlineLocalHost
                                ? lang.t(
                                    "\(activeHostDisplayName) is offline and cannot send. Switch to an online device below to continue.",
                                    "\(activeHostDisplayName) 已离线，无法发送。请在下方切换到在线设备后发送。"
                                )
                                : lang.t(
                                    "\(activeHostDisplayName) is offline and cannot send. Bring it online, then tap Send.",
                                    "\(activeHostDisplayName) 已离线，无法发送。请等待设备上线后再发送。"
                                )))
                        : (isAutomationDraft
                            ? lang.t(
                                "Review or edit the prompt below, then tap Send. Antigravity on \(activeHostDisplayName) will guide you through setting up the schedule and instructions.",
                                "检查或编辑下方提示词后点击发送。\(activeHostDisplayName) 上的 Antigravity 将引导你完成计划与指令配置。"
                            )
                            : lang.t(
                                "Draft ready on \(activeHostDisplayName). Edit your message below and tap Send to start.",
                                "草稿已在 \(activeHostDisplayName) 就绪。编辑下方消息并点击发送即可开始。"
                            ))
                )
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineSpacing(2)

                if isPendingDraftSendBlocked {
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        HStack(spacing: 6) {
                            if store.isRefreshingRelayHosts {
                                ProgressView()
                                    .controlSize(.mini)
                                    .tint(AntigravityTheme.accentPeriwinkle)
                            }
                            Text(lang.t("Check Again", "重新检测"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 34)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .disabled(store.isRefreshingRelayHosts)
                    .accessibilityIdentifier("btn-draft-recheck-host")
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(
                        isPendingDraftSendBlocked ? AntigravityTheme.statusWaiting.opacity(0.32) : AntigravityTheme.cardBorder,
                        lineWidth: 1
                    )
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.top, 12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("chat-pending-draft-card")
        } else if isShowingHistoryLoadPill {
            if store.isCascadeStreaming {
                AntigravityWorkingIndicatorView(
                    title: lang.t("Working…", "处理中…"),
                    isAnimated: shouldAnimateLive
                )
                .frame(maxWidth: .infinity, minHeight: 28, alignment: .leading)
                .padding(.top, 52)
                .accessibilityIdentifier("chat-inline-working-indicator")
            } else {
                EmptyView()
            }
        } else if let failed = store.activeFailedSend {
            let trimmedReason = failed.errorMessage.trimmingCharacters(in: .whitespacesAndNewlines)
            let retrySuffix = failed.attemptCount > 0
                ? lang.t(" (retried \(failed.attemptCount)×)", "（已重试 \(failed.attemptCount) 次）")
                : ""
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 20, height: 20)
                        Image(systemName: "exclamationmark")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(.white)
                    }
                    Text(lang.t("Message failed to send\(retrySuffix)", "消息发送失败\(retrySuffix)"))
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                if !failed.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(failed.message)
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(4)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                if !trimmedReason.isEmpty {
                    Text(trimmedReason)
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.statusError)
                }
                HStack(spacing: 10) {
                    Button {
                        store.retryLastFailedSend(for: failed.cascadeId)
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11.5, weight: .semibold))
                            Text(lang.t("Retry Send", "重试发送"))
                                .font(.system(size: 13.5, weight: .semibold))
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 36)
                        .background(Capsule().fill(AntigravityTheme.statusError))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-empty-failed-retry")

                    Button {
                        store.dismissFailedSend(for: failed.cascadeId)
                    } label: {
                        Text(lang.t("Delete", "删除"))
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 12)
                            .frame(minHeight: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-empty-failed-dismiss")
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(AntigravityTheme.surfaceErrorCardTint)
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(AntigravityTheme.borderErrorCard, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.top, 12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("chat-empty-failed-send-card")
        } else {
            let isNoInternet = store.hasPairedBackend && !store.isDeviceNetworkReachable
            let isOfflinePaired = (!isActiveSessionCloud && store.hasPairedBackend && !isActiveSessionHostOnline)
            let isBrandNewEmpty = activePendingDraft != nil || store.isBrandNewEmptyCascade(store.activeCascadeId)
            let hasFailedSend = store.activeFailedSend != nil
            if (isNoInternet || isOfflinePaired) && !isBrandNewEmpty && store.activeSteps.isEmpty && !hasFailedSend {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Image(systemName: isNoInternet ? "wifi.slash" : "desktopcomputer")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(
                            isNoInternet
                                ? lang.t("No internet connection", "无网络连接")
                                : lang.t("\(activeHostDisplayName) is offline", "\(activeHostDisplayName) 已离线")
                        )
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(
                        isNoInternet
                            ? lang.t(
                                "This conversation isn't cached on this device yet. History will load automatically when you're back online.",
                                "此对话尚未缓存在当前设备，网络恢复后将自动加载历史记录。"
                            )
                            : lang.t(
                                "This conversation isn't cached on this device yet. History will load automatically when \(activeHostDisplayName) reconnects.",
                                "此对话尚未缓存在当前设备，\(activeHostDisplayName) 重新上线后将自动加载历史记录。"
                            )
                    )
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineSpacing(2)
                    HStack(spacing: 12) {
                        Button {
                            triggerRetryOrReconnect()
                        } label: {
                            HStack(spacing: 6) {
                                if store.isRefreshingRelayHosts {
                                    ProgressView()
                                        .controlSize(.mini)
                                        .tint(AntigravityTheme.accentPeriwinkle)
                                }
                                Text(lang.t("Check Again", "重新检测"))
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            }
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .disabled(store.isRefreshingRelayHosts)
                        .accessibilityIdentifier("btn-chat-reload-empty")

                        if !isNoInternet && store.activeHost.channel == .cloudRelay {
                            Text(lang.t("Waiting for reconnect…", "等待重连…"))
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("chat-empty-history-card")
            } else if (store.hasPairedBackend || store.isLiveBackendConnected), let err = store.stepLoadErrorText {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(AntigravityTheme.statusError)
                            .frame(width: 8, height: 8)
                        Text(lang.t("Could not load trajectory steps", "无法加载对话轨迹步骤"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(err)
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        Text(lang.t("Retry", "重试"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
            } else if isNoInternet || isOfflinePaired {
                HStack(spacing: 7) {
                    Circle()
                        .fill(AntigravityTheme.statusWaiting)
                        .frame(width: 7, height: 7)
                    Text(
                        isNoInternet
                            ? lang.t("No internet · Messages will queue", "无网络 · 消息将排队等待发送")
                            : (store.pendingOutboxCount > 0
                                ? lang.t("Host offline · \(store.pendingOutboxCount) queued", "主机离线 · \(store.pendingOutboxCount) 条排队中")
                                : lang.t("Host offline · Messages will send on reconnect", "主机离线 · 重连后自动发送"))
                    )
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(Capsule())
                .frame(maxWidth: .infinity, alignment: .center)
                .padding(.top, 16)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("chat-offline-status-pill")
            } else if (store.hasPairedBackend || store.isLiveBackendConnected) && !isBrandNewEmpty {
                let rawStepCount = store.activeSteps.count
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Image(systemName: "arrow.clockwise.circle")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(
                            rawStepCount > 0
                                ? lang.t("No visible messages in this conversation", "该对话暂无可显示的消息")
                                : lang.t("No conversation history loaded", "未加载到对话记录")
                        )
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(
                        rawStepCount > 0
                            ? lang.t(
                                "\(rawStepCount) internal steps were synced from \(effectiveHeaderHostLabel). Tap Reload to refresh.",
                                "已从 \(effectiveHeaderHostLabel) 同步 \(rawStepCount) 条内部步骤，可点击重新加载刷新。"
                            )
                            : lang.t(
                                "\(effectiveHeaderHostLabel) returned no trajectory steps for this conversation yet. Tap Reload to try again.",
                                "\(effectiveHeaderHostLabel) 暂未返回此对话的执行轨迹，可点击重新加载重试。"
                            )
                    )
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Button {
                        triggerRetryOrReconnect()
                    } label: {
                        Text(lang.t("Reload", "重新加载"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-chat-reload-empty")
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("chat-empty-history-card")
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        Text(lang.t("Conversation Ready", "会话已就绪"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    Text(lang.t(
                        "Type a message below to start collaborating with Antigravity on \(effectiveHeaderHostLabel).",
                        "在下方输入消息，即可开始与 \(effectiveHeaderHostLabel) 上的 Antigravity 协作。"
                    ))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineSpacing(2)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.top, 12)
                .accessibilityIdentifier("chat-empty-ready-card")
            }
        }
    }

    private var offlineReconnectWatchKey: String {
        let shouldWatch = !store.isVerificationMode
            && !isActiveSessionCloud
            && store.hasPairedBackend
            && store.isDeviceNetworkReachable
            && !isActiveSessionHostOnline
            && store.activeSteps.isEmpty
            && activePendingDraft == nil
            && !store.isBrandNewEmptyCascade(store.activeCascadeId)
        return shouldWatch ? "\(store.activeCascadeId)|\(store.activeHost.channel.rawValue)" : ""
    }

    private func currentPullToRefreshPolicy(hiddenPrefixCount: Int) -> ChatPullToRefreshPolicy {
        let isConnectingNow = !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
        let hasInFlightSync = !store.activeCascadeId.isEmpty
            && store.inFlightStepSyncCascadeId == store.activeCascadeId
        return ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: isStaticESDDFixtureView
                || (store.isVerificationMode && !store.hasPairedBackend && !store.isLiveBackendConnected),
            hasPendingDraft: activePendingDraft != nil,
            activeCascadeId: store.activeCascadeId,
            isUnsentLocalNewConversation: store.isUnsentLocalNewConversation(store.activeCascadeId),
            hasPairedOrConnectedBackend: store.hasPairedBackend || store.isLiveBackendConnected,
            isLoadingSteps: store.isLoadingSteps,
            hasInFlightStepSync: hasInFlightSync,
            isLoadingOlderMessages: isLoadingOlderMessages,
            hiddenPrefixCount: hiddenPrefixCount,
            isCascadeStreaming: store.isCascadeStreaming,
            isConnectingToBackend: isConnectingNow,
            isRefreshingRelayHosts: store.isRefreshingRelayHosts,
            isPullRefreshing: isPullRefreshing
        )
    }

    @MainActor
    private func performPullToRefresh(hiddenPrefixCount: Int) async {
        let policy = currentPullToRefreshPolicy(hiddenPrefixCount: hiddenPrefixCount)
        guard policy.canStartRefresh else { return }
        let targetCascadeId = store.activeCascadeId
        isPullRefreshing = true
        defer { isPullRefreshing = false }

        if store.lastFailedSendByCascadeId[targetCascadeId] == nil {
            store.stepLoadErrorText = nil
        }

        if !store.isDeviceNetworkReachable || !isActiveSessionHostOnline {
            if !isActiveSessionCloud && store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if store.isSummaryHostOnline(store.activeSummary) {
                    await store.refreshStepsForCascade(targetCascadeId)
                    return
                }
            }
            if !isActiveSessionCloud,
               let originId = store.activeSummary?.originInstanceUuid ?? activeProjectWorkspace?.originInstanceUuid,
               !originId.isEmpty {
                let hostLabel = store.resolvedHostName(
                    forInstanceUuid: originId,
                    fallback: store.activeSummary?.originHostName ?? activeProjectWorkspace?.hostName
                )
                let hostReachable = await store.refreshConversationsForHostScope(
                    .localHost(id: originId, name: hostLabel),
                    forceFullSync: true
                )
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if hostReachable {
                    await store.refreshStepsForCascade(targetCascadeId)
                }
            } else {
                await store.reconnectNow(userInitiated: true)
                guard !Task.isCancelled, store.activeCascadeId == targetCascadeId else { return }
                if isActiveSessionHostOnline {
                    await store.refreshStepsForCascade(targetCascadeId)
                }
            }
        } else {
            await store.refreshStepsForCascade(targetCascadeId)
        }
    }

    private func triggerRetryOrReconnect() {
        if activePendingDraft != nil {
            Task {
                if store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
            return
        }
        if !store.isDeviceNetworkReachable || !isActiveSessionHostOnline {
            Task {
                if !isActiveSessionCloud && store.activeHost.channel == .cloudRelay && store.isDeviceNetworkReachable {
                    // Run a fast `ListInstances` check first so woken/rotated Macs heal without stale roster lockouts.
                    await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
                    if store.isSummaryHostOnline(store.activeSummary) {
                        store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
                        return
                    }
                }
                if !isActiveSessionCloud,
                   let originId = store.activeSummary?.originInstanceUuid ?? activeProjectWorkspace?.originInstanceUuid,
                   !originId.isEmpty {
                    let hostLabel = store.resolvedHostName(
                        forInstanceUuid: originId,
                        fallback: store.activeSummary?.originHostName ?? activeProjectWorkspace?.hostName
                    )
                    let hostReachable = await store.refreshConversationsForHostScope(
                        .localHost(id: originId, name: hostLabel),
                        forceFullSync: true
                    )
                    if hostReachable {
                        store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
                    }
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
        } else {
            store.syncStepsForCascade(store.activeCascadeId, pollUntilIdle: true, forceRefresh: true)
        }
    }

    // MARK: - Top Navigation Bar

    private func chatEnvironmentBadgeLabel(isOfflineOrConnecting: Bool) -> some View {
        let accentColor: Color = {
            if isOfflineOrConnecting {
                return AntigravityTheme.statusWaiting
            }
            return isActiveSessionCloud ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.statusDone
        }()
        let symbolName = isActiveSessionCloud ? "cloud.fill" : "laptopcomputer"
        let fillOpacity: Double = (isActiveSessionCloud || isOfflineOrConnecting) ? 0.16 : 0.14
        let borderOpacity: Double = (isActiveSessionCloud || isOfflineOrConnecting) ? 0.32 : 0.28

        return Image(systemName: symbolName)
            .font(.system(size: 9.5, weight: .semibold))
            .foregroundStyle(accentColor)
            .padding(.horizontal, 5)
            .frame(minWidth: 23, minHeight: 16, maxHeight: 16)
            .background(
                Capsule()
                    .fill(accentColor.opacity(fillOpacity))
            )
            .overlay(
                Capsule()
                    .strokeBorder(accentColor.opacity(borderOpacity), lineWidth: 0.75)
            )
            .fixedSize()
    }

    private var chatTopNavigationBar: some View {
        let isLiveOrPaired = store.hasPairedBackend || store.isLiveBackendConnected
        let navTitle = activePendingDraft?.title
            ?? store.activeSummary.map { store.displayTitle(for: $0) }
            ?? (isLiveOrPaired ? lang.t("Conversation", "对话") : "Add rate limiter to /transfers")
        let rawProjectLabel = activeProjectWorkspace?.name
            ?? activePendingDraft?.projectSlug
            ?? store.activeSummary?.projectSlug
            ?? (isLiveOrPaired ? AntigravityCloudDetector.noProjectDisplayName : "ledger-svc")
        let strippedProjectLabel = AntigravityCloudDetector.stripProjectScopePrefix(rawProjectLabel)
        let isNoProjChat = (activePendingDraft != nil || isLiveOrPaired)
            && ((activeProjectWorkspace?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(strippedProjectLabel))
        let projectLabel = isNoProjChat ? lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近") : strippedProjectLabel
        let branchLabel: String = {
            if isNoProjChat { return "" }
            return store.activeSummary?.branchName ?? activeProjectWorkspace?.activeBranch ?? "main"
        }()
        let subtitleLine = branchLabel.isEmpty
            ? "\(projectLabel) · \(effectiveHeaderHostLabel)"
            : "\(projectLabel) · \(branchLabel) · \(effectiveHeaderHostLabel)"
        let showDiffPill = activePendingDraft == nil && (!isLiveOrPaired || store.totalDiffAdditions > 0 || store.totalDiffDeletions > 0)
        let targetCascadeId = activePendingDraft == nil ? store.activeCascadeId : ""
        let hasPersistedConversation = !targetCascadeId.isEmpty
        let isPinned = store.activeSummary?.isPinned ?? false
        let isArchived = store.activeSummary?.isArchived ?? false
        let isHeaderOffline = store.hasPairedBackend && !isActiveSessionHostOnline
        let envBadgeAccessibilityLabel = isActiveSessionCloud
            ? lang.t("Cloud environment", "云端环境")
            : lang.t("Local environment", "本地环境")
        let envBadgeAccessibilityValue = isActiveSessionCloud ? "cloud" : "local"

        return HStack(spacing: 8) {
            if !duoLayout.usesVerticalSystemBar {
                AntigravityBackButton(
                    diameter: 38,
                    iconSize: 15.5,
                    accessibilityLabel: lang.t("Back", "返回"),
                    accessibilityIdentifier: "btn-back-sessions"
                ) {
                    dismissChatKeyboard()
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    if let onBack {
                        onBack()
                    } else {
                        store.activeRoute = .tabRoot
                    }
                }
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(navTitle)
                    .font(.system(size: 15.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .accessibilityIdentifier("chat-nav-title")

                HStack(alignment: .center, spacing: 5) {
                    if isHeaderOffline {
                        Button {
                            triggerRetryOrReconnect()
                        } label: {
                            chatEnvironmentBadgeLabel(isOfflineOrConnecting: true)
                        }
                        .buttonStyle(.plain)
                        .layoutPriority(1)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(envBadgeAccessibilityLabel)
                        .accessibilityValue(envBadgeAccessibilityValue)
                        .accessibilityIdentifier("chat-env-badge")
                    } else {
                        chatEnvironmentBadgeLabel(isOfflineOrConnecting: false)
                            .layoutPriority(1)
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(envBadgeAccessibilityLabel)
                            .accessibilityValue(envBadgeAccessibilityValue)
                            .accessibilityIdentifier("chat-env-badge")
                    }

                    if isHeaderOffline {
                        Button {
                            triggerRetryOrReconnect()
                        } label: {
                            Text(subtitleLine)
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.statusWaiting)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Reconnect to host", "重新连接主机"))
                        .accessibilityIdentifier("btn-chat-header-reconnect")
                    } else {
                        Text(subtitleLine)
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                }
            }

            Spacer(minLength: 4)

            if !duoLayout.usesVerticalSystemBar {
                if showDiffPill {
                    Button {
                        store.currentRoute = .turnDiffReview
                    } label: {
                        HStack(spacing: 5) {
                            Text("+\(store.totalDiffAdditions)")
                                .foregroundStyle(AntigravityTheme.statusDone)
                            Text("-\(store.totalDiffDeletions)")
                                .foregroundStyle(AntigravityTheme.statusError)
                        }
                        .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                        .padding(.horizontal, 11)
                        .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: 34)
                        .background(AntigravityTheme.surfacePill)
                        .overlay(
                            Capsule()
                                .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                        .clipShape(Capsule())
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    }
                    .buttonStyle(.plain)
                    .fixedSize()
                    .accessibilityIdentifier("chat-diff-pill")
                }

                // `•••` Overflow Menu (aligned with Antigravity Browser titlebar-more-actions + Overview)
                Menu {
                    Button {
                        // Defer sheet presentation past UIKit's UIMenu collapse animation on iOS 26
                        // so presenting the modal never races with menu dismissal.
                        Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(140))
                            store.presentedSheet = .conversationOverview
                        }
                    } label: {
                        Label(lang.t("Conversation Overview", "对话概览"), systemImage: "sidebar.right")
                    }
                    .accessibilityIdentifier("chat-menu-overview")

                    if hasPersistedConversation {
                        Divider()
                        chatOverflowMenuActions
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                }
                .accessibilityLabel(lang.t("More options", "更多操作"))
                .accessibilityIdentifier("btn-chat-more")
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, 8)
        .padding(.vertical, 4)
    }

    @ViewBuilder
    private var chatOverflowMenuActions: some View {
        let isLiveOrPaired = store.hasPairedBackend || store.isLiveBackendConnected
        let navTitle = activePendingDraft?.title
            ?? store.activeSummary.map { store.displayTitle(for: $0) }
            ?? (isLiveOrPaired ? lang.t("Conversation", "对话") : "Add rate limiter to /transfers")
        let targetCascadeId = activePendingDraft == nil ? store.activeCascadeId : ""
        let isPinned = store.activeSummary?.isPinned ?? false
        let isArchived = store.activeSummary?.isArchived ?? false

        Button {
            renameDraftTitle = navTitle
            isRenameAlertPresented = true
        } label: {
            Label(lang.t("Rename", "重命名"), systemImage: "pencil")
        }
        .accessibilityIdentifier("chat-menu-rename")

        Button {
            AntigravityHaptics.selection()
            store.togglePinCascade(targetCascadeId)
        } label: {
            Label(
                isPinned ? lang.t("Unpin", "取消置顶") : lang.t("Pin", "置顶"),
                systemImage: isPinned ? "pin.slash" : "pin"
            )
        }
        .accessibilityIdentifier("chat-menu-pin")

        Button {
            AntigravityHaptics.selection()
            store.setCascadeArchived(targetCascadeId, isArchived: !isArchived)
        } label: {
            Label(
                isArchived ? lang.t("Unarchive", "取消归档") : lang.t("Archive", "归档"),
                systemImage: isArchived ? "tray.and.arrow.up" : "archivebox"
            )
        }
        .accessibilityIdentifier("chat-menu-archive")

        Button {
            #if canImport(UIKit)
            UIPasteboard.general.string = targetCascadeId
            #endif
            AntigravityHaptics.selection()
        } label: {
            Label(lang.t("Copy Conversation ID", "复制会话 ID"), systemImage: "doc.on.doc")
        }
        .accessibilityIdentifier("chat-menu-copy-id")
    }

    // MARK: - Above-Composer Status Strip

    private func scrollTargetId(forStepIndex stepIndex: Int) -> String {
        for item in store.displayItems {
            switch item {
            case .single(let step) where step.stepIndex == stepIndex:
                return item.id
            case .evidenceGroup(let groupId, let grouped, _):
                if let matched = grouped.first(where: { $0.stepIndex == stepIndex }) {
                    if store.expandedEvidenceGroupIds.contains(groupId) && matched.hasVisibleEvidenceRowContent {
                        return "\(groupId)-step-\(matched.id)"
                    }
                    return groupId
                }
            default:
                continue
            }
        }
        return "chat-bottom-anchor"
    }

    private func scrollTargetId(forWaitingStep waiting: CascadeStep) -> String {
        if waiting.isSubagentWaitingStep {
            return "chat-subagent-blocked-header"
        }
        return scrollTargetId(forStepIndex: waiting.stepIndex)
    }

    private func openPendingApproval(for waiting: CascadeStep, scrollProxy: ScrollViewProxy) {
        withAnimation(.easeOut(duration: 0.2)) {
            scrollProxy.scrollTo(scrollTargetId(forWaitingStep: waiting), anchor: .bottom)
        }
        let effective = waiting.effectiveRequestedInteraction
        let kind = effective?.kind
        if kind == .askQuestion || kind == .elicitation {
            store.syncActiveLiveQuestionFromSteps(stepIndex: waiting.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: waiting.stepIndex)
        } else if effective?.isUnrecognizedWireMember == true && (effective?.rawMemberKey?.isEmpty != false) {
            // Newer desktop-only schema: keep scrolled to the inline notice without opening a modal sheet.
            return
        } else {
            // Match Antigravity Browser: 1-tap inline approval directly without wrapping in a second modal sheet.
            store.resolveWaitingStep(stepIndex: waiting.stepIndex, decision: .allowOnce, stepOverride: waiting)
        }
    }

    private func dockedQuestionPromptCard(
        for waitingStep: CascadeStep,
        requested: RequestedInteraction
    ) -> some View {
        let previewText: String = {
            if let q = requested.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
                return q
            }
            if let summary = requested.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !summary.isEmpty {
                return summary
            }
            return lang.t("Tap to answer agent question", "点击回答 Agent 的问题")
        }()
        let subtitleText: String = {
            if let role = waitingStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !role.isEmpty {
                return lang.t("\(role) · Question pending", "\(role) · 待回答问题")
            }
            if waitingStep.isSubagentWaitingStep {
                return lang.t("Subagent question · Step \(waitingStep.stepIndex + 1)", "子代理提问 · 第 \(waitingStep.stepIndex + 1) 步")
            }
            return lang.t("Question pending · Step \(waitingStep.stepIndex + 1)", "待回答问题 · 第 \(waitingStep.stepIndex + 1) 步")
        }()

        return Button {
            AntigravityHaptics.lightImpact()
            store.syncActiveLiveQuestionFromSteps(stepIndex: waitingStep.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: waitingStep.stepIndex)
        } label: {
            HStack(spacing: 12) {
                Circle()
                    .fill(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 8, height: 8)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 3) {
                    Text(previewText)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(subtitleText)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 6)

                Text(lang.t("Answer", "回答"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 34)
                    .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985))
        .accessibilityIdentifier("card-docked-question-\(waitingStep.stepIndex)")
    }

    private func waitingStatusStrip(scrollProxy: ScrollViewProxy) -> some View {
        let waitingStep = isTurnStopped ? nil : store.pendingWaitingStep
        let statusLabel: String = {
            if isTurnStopped {
                return lang.t("Turn stopped", "已停止本轮执行")
            }
            if isStaticESDDFixtureView {
                return lang.t("Waiting for your approval · Step 5 of 7", "等待你的审批 · 第 5/7 步")
            }
            if let waitingStep {
                if let role = waitingStep.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !role.isEmpty {
                    return lang.t("\(role) · Needs approval", "\(role) · 需要审批")
                }
                if waitingStep.isSubagentWaitingStep {
                    return lang.t("Subagent needs approval", "子代理需要审批")
                }
                return lang.t("Approval needed · Step \(waitingStep.stepIndex + 1)", "需要审批 · 第 \(waitingStep.stepIndex + 1) 步")
            }
            if store.isCascadeStreaming {
                let sourceTitle = isActiveSessionCloud
                    ? lang.t("Antigravity Cloud", "Antigravity 云端")
                    : store.resolvedHostName(
                        forInstanceUuid: store.activeSummary?.originInstanceUuid,
                        fallback: store.activeSummary?.originHostName
                    )
                return lang.t("Streaming from \(sourceTitle) · \(store.activeSteps.count) steps", "正从 \(sourceTitle) 接收 · \(store.activeSteps.count) 步")
            }
            return lang.t("Waiting for your approval · Step 5 of 7", "等待你的审批 · 第 5/7 步")
        }()

        let isQuestionGate = (waitingStep?.effectiveRequestedInteraction?.kind == .askQuestion
            || waitingStep?.effectiveRequestedInteraction?.kind == .elicitation)

        return HStack(spacing: 8) {
            if let waiting = waitingStep, !isStaticESDDFixtureView {
                Button {
                    withAnimation(.easeOut(duration: 0.2)) {
                        scrollProxy.scrollTo(scrollTargetId(forWaitingStep: waiting), anchor: .bottom)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(AntigravityTheme.statusWaiting)
                            .frame(width: 8, height: 8)
                        Text(statusLabel)
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } else {
                if !isStaticESDDFixtureView && !isTurnStopped && waitingStep == nil && store.isCascadeStreaming {
                    AntigravityRunningArcIndicatorView(isAnimated: shouldAnimateLive)
                } else {
                    Circle()
                        .fill(isTurnStopped ? AntigravityTheme.inkSecondary : (waitingStep != nil ? AntigravityTheme.statusWaiting : AntigravityTheme.accentPeriwinkle))
                        .frame(width: 8, height: 8)
                }

                Text(statusLabel)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(isTurnStopped ? AntigravityTheme.inkSecondary : (waitingStep != nil ? AntigravityTheme.statusWaiting : AntigravityTheme.accentPeriwinkle))
                    .lineLimit(1)
            }

            Spacer(minLength: 4)

            if let waiting = waitingStep, !isStaticESDDFixtureView {
                Button {
                    openPendingApproval(for: waiting, scrollProxy: scrollProxy)
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: isQuestionGate ? "list.bullet.rectangle.portrait.fill" : "checkmark.shield.fill")
                            .font(.system(size: 12, weight: .bold))
                        Text(isQuestionGate ? lang.t("Answer", "回答") : lang.t("Approve", "批准"))
                            .font(.system(size: 13, weight: .bold))
                    }
                    .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                    .padding(.horizontal, 13)
                    .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(AntigravityTheme.statusWaiting)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-status-review-approval")
            }

            Button {
                isTurnStopped = true
                store.stopActiveCascadeStreaming()
            } label: {
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                        .fill(AntigravityTheme.composerStopIcon)
                        .frame(width: 9, height: 9)
                    Text(lang.t("Stop", "停止"))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .padding(.horizontal, 14)
                .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt)
                .background(AntigravityTheme.surfacePill)
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-stop-turn")
        }
    }
}

/// Native adaptive Revert confirmation sheet aligned with Antigravity Browser's `Confirm Undo` modal:
/// displays affected workspace files (`GetRevertPreview` on Desktop, local step derivation on Cloud),
/// offers a persistent "Revert file changes" (`!conversationOnly`) toggle, and clarifies that the
/// message returns to the composer for edit-and-resend.
private struct RevertConfirmationSheetView: View {
    @Bindable var store: AntigravitySessionStore
    let targetStep: CascadeStep
    let onCancel: () -> Void
    let onConfirm: (Bool) -> Void

    @Environment(\.appLanguage) private var lang
    @AppStorage("antigravity.revertConversationOnly.v1") private var savedConversationOnly: Bool = false
    @State private var preview: RevertPreviewResult? = nil
    @State private var isLoadingPreview: Bool = true

    private var supportsConversationOnly: Bool {
        preview?.supportsConversationOnly ?? true
    }

    private var effectiveConversationOnly: Bool {
        supportsConversationOnly ? savedConversationOnly : false
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 10) {
                Image(systemName: "arrow.uturn.backward.circle.fill")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusError)
                Text(lang.t("Confirm Undo", "确认回退"))
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer(minLength: 0)
            }

            Text(
                effectiveConversationOnly
                    ? lang.t(
                        "Rewinds conversation only and keeps workspace files as-is.",
                        "仅回退对话记录，保留当前工作区文件。"
                    )
                    : lang.t(
                        "Removes this message and later steps, and restores it to the input box.",
                        "移除此消息及后续步骤，并将原消息回填到输入框。"
                    )
            )
            .font(.system(size: 13.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)

            VStack(alignment: .leading, spacing: 6) {
                Toggle(
                    isOn: Binding(
                        get: { !effectiveConversationOnly },
                        set: { revertFiles in
                            guard supportsConversationOnly else { return }
                            AntigravityHaptics.selection()
                            savedConversationOnly = !revertFiles
                        }
                    )
                ) {
                    Text(lang.t("Revert file changes", "同时还原文件改动"))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .disabled(!supportsConversationOnly)
                .tint(AntigravityTheme.accentPeriwinkle)
                .accessibilityIdentifier("toggle-revert-files")

                if !supportsConversationOnly {
                    Text(
                        lang.t(
                            "Conversation-only undo requires Antigravity Desktop 2.15+.",
                            "仅回退对话需要 Antigravity Desktop 2.15 及以上版本。"
                        )
                    )
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
            )

            previewSection
                .opacity(effectiveConversationOnly ? 0.45 : 1.0)

            Spacer(minLength: 0)

            HStack(spacing: 12) {
                Button {
                    onCancel()
                } label: {
                    Text(lang.t("Cancel", "取消"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.surfaceCard)
                                .overlay(
                                    Capsule()
                                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                                )
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityIdentifier("btn-cancel-user-revert")

                Button {
                    AntigravityHaptics.lightImpact()
                    onConfirm(effectiveConversationOnly)
                } label: {
                    Text(lang.t("Revert", "回退"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(Capsule().fill(AntigravityTheme.statusError))
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityIdentifier("btn-confirm-user-revert")
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 18)
        .padding(.bottom, 14)
        .antigravitySheetContentBackground(isPresentedAsNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("dialog-confirm-user-revert")
        .task(id: targetStep.id) {
            isLoadingPreview = true
            let result = await store.fetchRevertPreview(forUserStepIndex: targetStep.stepIndex)
            guard !Task.isCancelled else { return }
            preview = result
            isLoadingPreview = false
        }
    }

    @ViewBuilder
    private var previewSection: some View {
        if isLoadingPreview {
            HStack(spacing: 8) {
                ProgressView()
                    .controlSize(.small)
                Text(lang.t("Checking affected files…", "正在检查受影响的文件…"))
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            .padding(.horizontal, 4)
        } else if let preview {
            let hasPreviewError = !(preview.errorMessage?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            VStack(alignment: .leading, spacing: 8) {
                if let errMsg = preview.errorMessage?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !errMsg.isEmpty {
                    Text(errMsg)
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if preview.files.isEmpty {
                    if !hasPreviewError {
                        Text(
                            lang.t(
                                "No workspace file changes to revert.",
                                "本次回退不涉及工作区文件改动。"
                            )
                        )
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                } else {
                    Text(
                        lang.t(
                            "Affected files (\(preview.files.count))",
                            "受影响的文件（\(preview.files.count)）"
                        )
                    )
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                    ScrollView {
                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(preview.files) { file in
                                HStack(spacing: 8) {
                                    AntigravityFileIconView(path: file.displayPath, size: 18)
                                    Text(file.displayPath)
                                        .font(.system(size: 13, weight: .medium, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    Spacer(minLength: 4)
                                    if file.additions > 0 || file.deletions > 0 {
                                        HStack(spacing: 4) {
                                            if file.additions > 0 {
                                                Text("+\(file.additions)")
                                                    .foregroundStyle(AntigravityTheme.statusDone)
                                            }
                                            if file.deletions > 0 {
                                                Text("-\(file.deletions)")
                                                    .foregroundStyle(AntigravityTheme.statusError)
                                            }
                                        }
                                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                                    }
                                    Text(file.actionType.localizedBadge(language: lang))
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(badgeColor(for: file.actionType))
                                        .padding(.horizontal, 7)
                                        .padding(.vertical, 2)
                                        .background(
                                            Capsule().fill(badgeColor(for: file.actionType).opacity(0.14))
                                        )
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(
                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                        .fill(AntigravityTheme.surfaceCard)
                                )
                            }
                        }
                    }
                    .frame(maxHeight: 110)
                }
            }
        }
    }

    private func badgeColor(for action: RevertCodeActionType) -> Color {
        switch action {
        case .create: return AntigravityTheme.statusDone
        case .delete: return AntigravityTheme.statusError
        case .modify, .unspecified: return AntigravityTheme.accentPeriwinkle
        }
    }
}

/// Shared by the chat screen and its isolated autocomplete overlay so every dismissal path
/// (back, route exit, client-action slash commands) fully ends editing across scenes.
@MainActor
private func dismissChatKeyboard() {
    #if canImport(UIKit)
    dismissActiveKeyboard()
    #endif
}

/// Isolated draft/composer UI state so typing and composer-height adjustments never invalidate
/// `CascadeChatViewController.body` or trigger full message-list diffing.
@MainActor
@Observable
private final class ChatDraftUIState {
    var draftText: String
    var composerHeight: CGFloat = 116
    /// Isolated from `CascadeChatViewController.body` so keyboard show/hide and interactive
    /// keyboard-dismiss animations never trigger message-list re-flattening or diffing.
    var chatBodyHeight: CGFloat = 520
    var isMentionPopupDismissed: Bool = false
    /// Set by the composer "Actions" button when the draft cannot take a `/` trigger.
    var isSlashPopupForced: Bool = false
    /// Published by `CascadeAutocompleteOverlay`; only flips when a popup opens or closes, so the
    /// parent's tap-to-dismiss gate does not re-render the message list on every keystroke.
    var isAutocompletePopupVisible: Bool = false

    init(draftText: String) {
        self.draftText = draftText
    }
}

/// Isolated occlusion state so toggling the floating scroll-to-bottom button while scrolling
/// up and down never invalidates `CascadeChatViewController.body` or `ChatTimelineCollectionView`.
@MainActor
@Observable
private final class ChatScrollOverlayState {
    var isContentOccludedBelowComposer: Bool = false
}

private struct CascadeScrollToBottomOverlayHost: ViewModifier {
    let overlayState: ChatScrollOverlayState
    let isEligible: Bool
    let accessibilityLabel: String
    let isAnimated: Bool
    let action: () -> Void

    func body(content: Content) -> some View {
        content.antigravityScrollToBottomOverlay(
            isVisible: isEligible && overlayState.isContentOccludedBelowComposer,
            accessibilityLabel: accessibilityLabel,
            isAnimated: isAnimated,
            onScrollToBottom: action
        )
    }
}

/// Isolated draft target (project + host) `Menu` bar so unrelated chat/composer updates
/// never diff UIKit's `UIMenu` mid-animation, and live selections run after the collapse morph.
private struct CascadeDraftTargetSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    let draft: PendingDraftConversation
    let activeProjectWorkspaceName: String?
    let activeHostDisplayName: String
    let isPendingDraftSendBlocked: Bool

    @State private var deferredSelectionTask: Task<Void, Never>?

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var localSelectableProjects: [ProjectWorkspace] {
        let draftHostId = draft.originInstanceUuid ?? store.activeHost.instanceId
        let draftHostName = draft.originHostName ?? store.activeHost.hostname
        let activeHostScope = AgentsHostFilterScope.localHost(
            id: draftHostId,
            name: draftHostName
        )
        return store.projects.filter { proj in
            guard proj.runtime != .cloud && !proj.isNoProject else { return false }
            if store.pairedLocalHosts.count > 1 {
                return store.projectMatchesHostScope(proj, scope: activeHostScope)
            }
            return true
        }
    }

    private func performAfterMenuCollapse(_ action: @escaping @MainActor () -> Void) {
        deferredSelectionTask?.cancel()
        if store.isVerificationMode {
            action()
            return
        }
        deferredSelectionTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            action()
        }
    }

    var body: some View {
        let isNoProj = AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug)
        let localizedNoProject = lang.t("No Project", "无项目")
        let currentLabel = isNoProj
            ? localizedNoProject
            : (activeProjectWorkspaceName ?? AntigravityCloudDetector.stripProjectScopePrefix(draft.projectSlug))
        let projects = localSelectableProjects

        HStack(spacing: 8) {
            Menu {
                Button {
                    performAfterMenuCollapse {
                        store.updatePendingDraftProject(AntigravityCloudDetector.noProjectDisplayName)
                    }
                } label: {
                    if isNoProj {
                        Label(localizedNoProject, systemImage: "checkmark")
                    } else {
                        Text(localizedNoProject)
                    }
                }
                if !projects.isEmpty {
                    Divider()
                    ForEach(projects) { proj in
                        Button {
                            performAfterMenuCollapse {
                                store.updatePendingDraftProject(proj.id)
                            }
                        } label: {
                            if !isNoProj && (draft.projectSlug == proj.id || draft.projectSlug == proj.name) {
                                Label(proj.name, systemImage: "checkmark")
                            } else {
                                Text(proj.name)
                            }
                        }
                    }
                }
            } label: {
                HStack(spacing: 5) {
                    Text(currentLabel)
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.horizontal, 11)
                .frame(minHeight: 32)
                .background(AntigravityTheme.surfacePill)
                .overlay(
                    Capsule()
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .clipShape(Capsule())
            }
            .accessibilityIdentifier("draft-project-selector")

            Spacer(minLength: 8)

            let localHosts = store.pairedLocalHosts
            let selectedHostId = draft.originInstanceUuid ?? store.activeHost.instanceId
            let selectedHostOnline = !isPendingDraftSendBlocked
            let hostDotColor = selectedHostOnline ? AntigravityTheme.statusDone : AntigravityTheme.statusWaiting
            let hostPillLabel = HStack(spacing: 6) {
                Circle()
                    .fill(hostDotColor)
                    .frame(width: 7, height: 7)
                Image(systemName: "desktopcomputer")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(selectedHostOnline ? AntigravityTheme.inkSecondary : AntigravityTheme.statusWaiting)
                Text(activeHostDisplayName)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(selectedHostOnline ? AntigravityTheme.inkReading : AntigravityTheme.statusWaiting)
                    .lineLimit(1)
                    .truncationMode(.tail)
                if localHosts.count > 1 {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
            .padding(.horizontal, 11)
            .frame(minHeight: 32)
            .background(AntigravityTheme.surfacePill)
            .overlay(
                Capsule()
                    .stroke(
                        selectedHostOnline ? AntigravityTheme.cardBorder : AntigravityTheme.statusWaiting.opacity(0.36),
                        lineWidth: 1
                    )
            )
            .clipShape(Capsule())

            if localHosts.count > 1 {
                Menu {
                    Section(lang.t("Target Device", "目标设备")) {
                        ForEach(localHosts, id: \.instanceId) { host in
                            let isSelected = (host.instanceId == selectedHostId)
                                || (draft.originInstanceUuid == nil && host.hostname == activeHostDisplayName)
                            let hostOnline = store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
                            Button {
                                performAfterMenuCollapse {
                                    store.updatePendingDraftHost(instanceId: host.instanceId, hostname: host.hostname)
                                }
                            } label: {
                                Label {
                                    Text(host.hostname)
                                    Text(hostOnline ? lang.t("Online", "在线") : lang.t("Offline", "离线"))
                                } icon: {
                                    Image(systemName: isSelected ? "checkmark" : (hostOnline ? "laptopcomputer" : "laptopcomputer.slash"))
                                }
                            }
                            .accessibilityIdentifier("draft-host-option-\(host.instanceId)")
                        }
                    }
                } label: {
                    hostPillLabel
                }
                .accessibilityLabel(lang.t("Switch target device, \(activeHostDisplayName)", "切换目标设备，当前 \(activeHostDisplayName)"))
                .accessibilityIdentifier("draft-host-selector")
            } else {
                hostPillLabel
                    .accessibilityIdentifier("draft-host-selector")
            }
        }
        .onDisappear {
            deferredSelectionTask?.cancel()
            deferredSelectionTask = nil
        }
    }
}

private struct CascadeComposerDockSection<Header: View>: View {
    @Bindable var store: AntigravitySessionStore
    @Bindable var draftState: ChatDraftUIState
    let isActiveSessionCloud: Bool
    let isSendBlocked: Bool
    /// False for the static ESDD fixture view, whose sample draft must not overwrite the store draft.
    let persistsDraftToStore: Bool
    @ViewBuilder let header: () -> Header
    @State private var draftSyncTask: Task<Void, Never>? = nil

    var body: some View {
        VStack(spacing: 0) {
            header()

            ChatComposerView(
                store: store,
                isRemoteSessionOverride: isActiveSessionCloud,
                externalDraftText: $draftState.draftText,
                presentsInlineSlashPopup: false,
                presentsInlineMentionPopup: false,
                isSendBlocked: isSendBlocked,
                onRequestOpenMentions: { token in
                    draftState.isSlashPopupForced = false
                    let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: draftState.draftText, token: token)
                    draftState.draftText = updated
                    store.composerDraftText = updated
                    draftState.isMentionPopupDismissed = false
                },
                onRequestOpenActions: {
                    draftState.isMentionPopupDismissed = true
                    store.isSlashPopupDismissedManually = false
                    if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: draftState.draftText) {
                        draftState.draftText = prepared
                        store.composerDraftText = prepared
                        draftState.isSlashPopupForced = false
                    } else {
                        draftState.isSlashPopupForced = true
                    }
                }
            )
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .padding(.bottom, 8)
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
            if newHeight > 1, abs(draftState.composerHeight - newHeight) > 1 {
                draftState.composerHeight = newHeight
            }
        }
        .onChange(of: draftState.draftText) { _, newValue in
            // Debounce per-keystroke writes to global `@Observable store.composerDraftText` (180ms)
            // so rapid typing during pull-to-refresh or history loading never triggers global store churn.
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if persistsDraftToStore {
                if newValue.isEmpty || store.isVerificationMode {
                    if store.composerDraftText != newValue {
                        store.composerDraftText = newValue
                    }
                } else {
                    let pendingText = newValue
                    draftSyncTask = Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(180))
                        guard !Task.isCancelled else { return }
                        draftSyncTask = nil
                        if store.composerDraftText != pendingText {
                            store.composerDraftText = pendingText
                        }
                    }
                }
            }
            if store.isSlashPopupDismissedManually {
                store.isSlashPopupDismissedManually = false
            }
            if draftState.isMentionPopupDismissed {
                draftState.isMentionPopupDismissed = false
            }
            if draftState.isSlashPopupForced {
                draftState.isSlashPopupForced = false
            }
        }
        .onChange(of: store.composerDraftText) { _, newValue in
            if draftSyncTask == nil && draftState.draftText != newValue {
                draftState.draftText = newValue
            }
        }
        .onDisappear {
            draftSyncTask?.cancel()
            draftSyncTask = nil
            if persistsDraftToStore && store.composerDraftText != draftState.draftText {
                store.composerDraftText = draftState.draftText
            }
            store.flushPendingComposerDraftPersistence()
        }
    }
}

private struct CascadeAutocompleteOverlay: View {
    @Bindable var store: AntigravitySessionStore
    let draftState: ChatDraftUIState
    let isActiveSessionCloud: Bool
    let isNewConversation: Bool
    let workspaceUri: String
    let instanceUuidOverride: String?
    let lang: AppLanguage

    private var activeChatSlashCommands: [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if draftState.isSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: isActiveSessionCloud,
                isNewConversation: isNewConversation
            )
        }
        return store.filteredSlashCommands(
            for: draftState.draftText,
            isRemoteOverride: isActiveSessionCloud,
            isNewConversation: isNewConversation
        )
    }

    private func handleChatSlashSelection(_ cmd: SlashCommandItem) {
        draftState.isSlashPopupForced = false
        if cmd.executionKind == .clientAction {
            draftState.draftText = ""
            store.composerDraftText = ""
            dismissChatKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        let updated = SlashCommandItem.applySelection(cmd, toDraft: draftState.draftText)
        draftState.draftText = updated
        store.composerDraftText = updated
    }

    private func activeChatMentionContext(slashMatchesEmpty: Bool) -> MentionMatchContext? {
        guard !draftState.isMentionPopupDismissed, slashMatchesEmpty else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: draftState.draftText)
    }

    private func handleChatMentionSelection(_ candidate: ContextCandidateItem) {
        let chip = MentionAutocompleteEngine.toAttachmentChip(
            candidate: candidate,
            workspaceUri: workspaceUri
        )
        if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
            store.composerAttachments.append(chip)
        }
        let updated = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
        draftState.draftText = updated
        store.composerDraftText = updated
    }

    var body: some View {
        let chatSlashMatches = activeChatSlashCommands
        let chatMentionContext = activeChatMentionContext(slashMatchesEmpty: chatSlashMatches.isEmpty)
        let chatPopupAnimationKey = "\(chatSlashMatches.map(\.id).joined(separator: ","))|\(chatMentionContext?.query ?? "")"
        let isPopupVisible = !chatSlashMatches.isEmpty || chatMentionContext != nil
        let popupMaxHeight = min(
            340,
            max(120, draftState.chatBodyHeight - max(draftState.composerHeight, 104) - 24)
        )

        ZStack(alignment: .bottom) {
            if !chatSlashMatches.isEmpty {
                SlashCommandAutocompletePopupView(
                    commands: chatSlashMatches,
                    language: lang,
                    maxHeight: popupMaxHeight,
                    onSelect: { cmd in
                        handleChatSlashSelection(cmd)
                    },
                    onDismiss: {
                        store.isSlashPopupDismissedManually = true
                        draftState.isSlashPopupForced = false
                    }
                )
                .padding(.horizontal, 14)
                .padding(.bottom, max(draftState.composerHeight, 96) + 6)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            } else if let mentionContext = chatMentionContext {
                ComposerMentionAutocompleteHostView(
                    store: store,
                    mentionContext: mentionContext,
                    isCloudSession: isActiveSessionCloud,
                    workspaceUri: workspaceUri,
                    instanceUuidOverride: instanceUuidOverride,
                    language: lang,
                    maxHeight: popupMaxHeight,
                    onSelectCandidate: { candidate in
                        handleChatMentionSelection(candidate)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            let base = MentionAutocompleteEngine.applySelection(toDraft: draftState.draftText)
                            let updated = MentionAutocompleteEngine.appendMentionTrigger(toDraft: base, token: "@drive:")
                            draftState.draftText = updated
                            store.composerDraftText = updated
                            draftState.isMentionPopupDismissed = false
                        } else {
                            draftState.isMentionPopupDismissed = true
                            dismissChatKeyboard()
                            store.openGlobalCustomizations()
                        }
                    },
                    onDismiss: {
                        draftState.isMentionPopupDismissed = true
                    }
                )
                .padding(.horizontal, 14)
                .padding(.bottom, max(draftState.composerHeight, 96) + 6)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.16), value: chatPopupAnimationKey)
        .onChange(of: isPopupVisible, initial: true) { _, visible in
            if draftState.isAutocompletePopupVisible != visible {
                draftState.isAutocompletePopupVisible = visible
            }
        }
    }
}

#if canImport(UIKit)
/// Bridges a native `UIRefreshControl` directly onto the enclosing `UIScrollView` so pull-to-refresh
/// can be dynamically enabled/disabled without changing SwiftUI `ScrollView` structural identity
/// (never resetting scroll position) and without showing a phantom spinner while loading.
private struct ChatScrollViewPullToRefreshBridge: UIViewRepresentable {
    let isEnabled: Bool
    var onAttachScrollView: ((UIScrollView?) -> Void)? = nil
    let action: @MainActor () async -> Void

    final class ProbeView: UIView {
        var onHierarchyChanged: (() -> Void)?

        override func didMoveToSuperview() {
            super.didMoveToSuperview()
            onHierarchyChanged?()
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            onHierarchyChanged?()
        }
    }

    @MainActor
    final class Coordinator: NSObject {
        var isEnabled: Bool
        var onAttachScrollView: ((UIScrollView?) -> Void)?
        var action: @MainActor () async -> Void
        let refreshControl = AntigravityRefreshControl()
        weak var attachedScrollView: UIScrollView?
        private var refreshTask: Task<Void, Never>?

        init(
            isEnabled: Bool,
            onAttachScrollView: ((UIScrollView?) -> Void)?,
            action: @escaping @MainActor () async -> Void
        ) {
            self.isEnabled = isEnabled
            self.onAttachScrollView = onAttachScrollView
            self.action = action
            super.init()
            refreshControl.addTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
        }

        func sync(from probeView: UIView) {
            if attachedScrollView == nil {
                attachedScrollView = findEnclosingScrollView(from: probeView)
                if let scrollView = attachedScrollView {
                    onAttachScrollView?(scrollView)
                }
            }
            guard let scrollView = attachedScrollView else { return }
            if isEnabled {
                if scrollView.refreshControl !== refreshControl {
                    scrollView.refreshControl = refreshControl
                }
            } else if !refreshControl.isRefreshing {
                if scrollView.refreshControl === refreshControl {
                    scrollView.refreshControl = nil
                }
            }
        }

        func detach() {
            refreshTask?.cancel()
            refreshTask = nil
            if refreshControl.isRefreshing {
                refreshControl.endRefreshing()
            }
            if attachedScrollView?.refreshControl === refreshControl {
                attachedScrollView?.refreshControl = nil
            }
            attachedScrollView = nil
            onAttachScrollView?(nil)
        }

        @objc private func handleValueChanged() {
            guard isEnabled, refreshTask == nil else {
                refreshControl.endRefreshing()
                return
            }
            let runAction = action
            refreshTask = Task { @MainActor [weak self] in
                defer {
                    self?.refreshTask = nil
                    self?.refreshControl.endRefreshing()
                    if let self, !self.isEnabled, self.attachedScrollView?.refreshControl === self.refreshControl {
                        self.attachedScrollView?.refreshControl = nil
                    }
                }
                await runAction()
            }
        }

        private func findEnclosingScrollView(from view: UIView) -> UIScrollView? {
            var current: UIView? = view.superview
            while let candidate = current {
                if let scrollView = candidate as? UIScrollView {
                    return scrollView
                }
                current = candidate.superview
            }
            return nil
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(isEnabled: isEnabled, onAttachScrollView: onAttachScrollView, action: action)
    }

    func makeUIView(context: Context) -> ProbeView {
        let view = ProbeView(frame: .zero)
        view.isHidden = true
        view.isUserInteractionEnabled = false
        let coordinator = context.coordinator
        view.onHierarchyChanged = { [weak view] in
            guard let view else { return }
            coordinator.sync(from: view)
        }
        return view
    }

    func updateUIView(_ uiView: ProbeView, context: Context) {
        context.coordinator.isEnabled = isEnabled
        context.coordinator.onAttachScrollView = onAttachScrollView
        context.coordinator.action = action
        context.coordinator.sync(from: uiView)
    }

    static func dismantleUIView(_ uiView: ProbeView, coordinator: Coordinator) {
        uiView.onHierarchyChanged = nil
        coordinator.detach()
    }
}
// MARK: - UICollectionView-Backed Live Chat Timeline (Long-Term Root-Cause Fix)

/// Lightweight equatable row descriptor for `UICollectionViewDiffableDataSource` so only rows
/// whose own rendered fields actually changed are reconfigured in place.
/// Keeping `.evidenceGroupHeader` and `.evidenceStepRow` isolated from unrelated streaming/host
/// fields prevents expanded historical tool-call cards from reconfiguring on every streaming tick.
private enum ChatTimelineEntry: Identifiable, Equatable {
    case loadEarlier(hiddenCount: Int)
    case loadEarlierServerHistory(earlierCount: Int, isLoading: Bool)
    case singleStep(
        step: CascadeStep,
        isTrailingItem: Bool,
        isFirstRow: Bool,
        feedback: MessageFeedbackKind?,
        isTargetHostOnline: Bool,
        isCloudConversation: Bool,
        hasWorkspace: Bool,
        latestConversationalStepIndex: Int?,
        lastUserStepIndex: Int?,
        isForkingConversation: Bool
    )
    case evidenceGroupHeader(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        isExpanded: Bool,
        isTrailingItem: Bool,
        isFirstRow: Bool,
        isPlanExpanded: Bool,
        isActivelyStreamingTrailing: Bool
    )
    case evidenceStepRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition,
        isTerminalExpanded: Bool
    )
    case workingIndicator(isFirstRow: Bool, isAnimated: Bool)
    case subagentBlockedHeader(count: Int)
    case subagentWaiting(CascadeStep)

    var id: String {
        switch self {
        case .loadEarlier:
            return "btn-load-earlier-messages"
        case .loadEarlierServerHistory:
            return "btn-load-earlier-server-history"
        case .singleStep(let step, _, _, _, _, _, _, _, _, _):
            return "\(step.id)-\(step.type.rawValue)"
        case .evidenceGroupHeader(let groupId, _, _, _, _, _, _, _, _):
            return groupId
        case .evidenceStepRow(let groupId, let step, _, _):
            return "\(groupId)-step-\(step.id)"
        case .workingIndicator:
            return "chat-inline-working-indicator"
        case .subagentBlockedHeader:
            return "chat-subagent-blocked-header"
        case .subagentWaiting(let step):
            return "subagent-waiting-\(step.waitingInteractionKey)"
        }
    }

    var isContentRow: Bool {
        if case .loadEarlier = self { return false }
        if case .loadEarlierServerHistory = self { return false }
        return true
    }
}

/// Minimal `UICollectionView` subclass that notifies `ChatTimelineViewController` whenever
/// `contentSize` or `bounds.size` changes (for example, `UIHostingConfiguration` self-sizing
/// or composer height changes) so bottom-pinned timelines stay flush and occlusion never goes stale.
private final class TimelineCollectionView: UICollectionView {
    private var lastReportedContentSize: CGSize = .zero
    private var lastReportedBoundsSize: CGSize = .zero
    var onLayoutMetricsChanged: (@MainActor (_ contentSizeChanged: Bool, _ boundsSizeChanged: Bool) -> Void)?

    override func layoutSubviews() {
        super.layoutSubviews()
        let contentSizeChanged = abs(contentSize.width - lastReportedContentSize.width) > 0.5
            || abs(contentSize.height - lastReportedContentSize.height) > 0.5
        let boundsSizeChanged = abs(bounds.size.width - lastReportedBoundsSize.width) > 0.5
            || abs(bounds.size.height - lastReportedBoundsSize.height) > 0.5
        if contentSizeChanged || boundsSizeChanged {
            lastReportedContentSize = contentSize
            lastReportedBoundsSize = bounds.size
            onLayoutMetricsChanged?(contentSizeChanged, boundsSizeChanged)
        }
    }
}

/// UIKit `UICollectionView` timeline controller using `UICollectionViewCompositionalLayout`,
/// `UICollectionViewDiffableDataSource`, and iOS 16+ `UIHostingConfiguration` for true cell
/// recycling, atomic top-prepend `contentOffset` compensation, native `UIRefreshControl`,
/// and interactive keyboard dismissal — permanently eliminating SwiftUI `LazyVStack`
/// virtualization blank-screen flashes and scroll-to-bottom overshoot.
@MainActor
private final class ChatTimelineViewController: UIViewController, UICollectionViewDelegate {
    private var collectionView: TimelineCollectionView!
    private var dataSource: UICollectionViewDiffableDataSource<Int, String>!
    private var refreshControlInstance: AntigravityRefreshControl?

    private var entriesById: [String: ChatTimelineEntry] = [:]
    private var currentItemIds: [String] = []
    private var lastCascadeId: String = ""
    private var lastRenderFingerprint: Int = 0
    private var lastScrollToBottomNonce: Int = 0
    private var lastExpandedEvidenceGroupCount: Int = 0
    private var isPullToRefreshEnabled: Bool = false
    private var hiddenPrefixCount: Int = 0
    private var firstRenderedItemId: String?
    private var isAutoScrollPinnedToBottom: Bool = true
    private var shouldPinToBottomOnLayout: Bool = false
    private var isAdjustingContentOffset: Bool = false
    private var isUserDragging: Bool = false
    private var lastReportedOccluded: Bool?
    private var lastBoundsHeight: CGFloat = 0
    private var isPerformingRefresh: Bool = false
    private var pendingTopLoadAfterDeceleration: Bool = false
    private var isUpdatingFromSwiftUI: Bool = false
    private var activeApplyConfiguredIds: ((String) -> Void)?

    var onPullToRefresh: (@MainActor () async -> Void)?
    var onOcclusionChanged: (@MainActor (Bool) -> Void)?
    var onUserScrollingChanged: (@MainActor (Bool) -> Void)?
    var onAutoScrollPinnedChanged: (@MainActor (Bool) -> Void)?
    var onTriggerLoadOlder: (@MainActor (String?) -> Void)?
    var configureCell: (@MainActor (UICollectionViewCell, ChatTimelineEntry) -> Void)?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear

        let layout = Self.makeLayout()
        collectionView = TimelineCollectionView(frame: view.bounds, collectionViewLayout: layout)
        collectionView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        collectionView.backgroundColor = .clear
        collectionView.alwaysBounceVertical = true
        collectionView.keyboardDismissMode = .interactive
        collectionView.selfSizingInvalidation = .enabledIncludingConstraints
        collectionView.contentInsetAdjustmentBehavior = .automatic
        collectionView.delegate = self
        collectionView.accessibilityIdentifier = "chat-steps-list"
        collectionView.onLayoutMetricsChanged = { [weak self] contentSizeChanged, boundsSizeChanged in
            self?.handleLayoutMetricsChanged(
                contentSizeChanged: contentSizeChanged,
                boundsSizeChanged: boundsSizeChanged
            )
        }
        view.addSubview(collectionView)

        let cellRegistration = UICollectionView.CellRegistration<UICollectionViewCell, String> { [weak self] cell, _, itemId in
            guard let self else {
                cell.contentConfiguration = nil
                return
            }
            self.activeApplyConfiguredIds?(itemId)
            self.applyContentConfiguration(to: cell, itemId: itemId)
        }

        dataSource = UICollectionViewDiffableDataSource<Int, String>(collectionView: collectionView) { collectionView, indexPath, itemId in
            collectionView.dequeueConfiguredReusableCell(using: cellRegistration, for: indexPath, item: itemId)
        }
    }

    private func applyContentConfiguration(to cell: UICollectionViewCell, itemId: String) {
        guard let entry = entriesById[itemId], let configureCell else {
            cell.contentConfiguration = nil
            return
        }
        configureCell(cell, entry)
    }

    private static func makeLayout() -> UICollectionViewCompositionalLayout {
        UICollectionViewCompositionalLayout { _, _ in
            let itemSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(44)
            )
            let item = NSCollectionLayoutItem(layoutSize: itemSize)
            let groupSize = NSCollectionLayoutSize(
                widthDimension: .fractionalWidth(1.0),
                heightDimension: .estimated(44)
            )
            let group = NSCollectionLayoutGroup.vertical(layoutSize: groupSize, subitems: [item])
            let section = NSCollectionLayoutSection(group: group)
            section.contentInsets = NSDirectionalEdgeInsets(top: 8, leading: 14, bottom: 8, trailing: 14)
            return section
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let currentHeight = collectionView.bounds.height
        let boundsHeightChanged = abs(currentHeight - lastBoundsHeight) > 0.5
        if currentHeight > 0
            && !isUserDragging
            && !isAdjustingContentOffset
            && !currentItemIds.isEmpty
            && (shouldPinToBottomOnLayout || (isAutoScrollPinnedToBottom && boundsHeightChanged)) {
            if lastBoundsHeight == 0 {
                scrollToBottom(targetId: nil, animated: false)
            } else {
                snapContentOffsetFlushToBottomIfNeeded()
            }
        }
        if currentHeight > 0 {
            lastBoundsHeight = currentHeight
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    private func handleLayoutMetricsChanged(contentSizeChanged: Bool, boundsSizeChanged: Bool) {
        guard let collectionView else { return }
        if !isAdjustingContentOffset
            && !isUserDragging
            && !currentItemIds.isEmpty
            && collectionView.bounds.height > 0
            && (shouldPinToBottomOnLayout || (isAutoScrollPinnedToBottom && (contentSizeChanged || boundsSizeChanged))) {
            snapContentOffsetFlushToBottomIfNeeded()
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    private func snapContentOffsetFlushToBottomIfNeeded() {
        guard let collectionView,
              !isAdjustingContentOffset,
              !isUserDragging,
              !currentItemIds.isEmpty,
              collectionView.bounds.height > 0 else {
            return
        }
        let minY = -collectionView.adjustedContentInset.top
        let maxY = max(
            minY,
            collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
        )
        guard abs(collectionView.contentOffset.y - maxY) > 0.5 else { return }
        isAdjustingContentOffset = true
        defer { isAdjustingContentOffset = false }
        collectionView.setContentOffset(CGPoint(x: 0, y: maxY), animated: false)
    }

    func update(
        cascadeId: String,
        entries: [ChatTimelineEntry],
        renderFingerprint: Int,
        expandedEvidenceGroupCount: Int,
        isPullToRefreshEnabled: Bool,
        hiddenPrefixCount: Int,
        firstRenderedItemId: String?,
        isAutoScrollPinnedToBottom: Bool,
        scrollToBottomNonce: Int
    ) {
        isUpdatingFromSwiftUI = true
        defer { isUpdatingFromSwiftUI = false }
        self.hiddenPrefixCount = hiddenPrefixCount
        self.firstRenderedItemId = firstRenderedItemId
        self.isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom
        syncRefreshControl(isEnabled: isPullToRefreshEnabled)

        let isFirstUpdate = lastCascadeId.isEmpty
        let didSwitchCascade = (cascadeId != lastCascadeId)
        let didRequestExplicitScroll = !isFirstUpdate && (scrollToBottomNonce != lastScrollToBottomNonce)
        self.lastScrollToBottomNonce = scrollToBottomNonce

        if !isAutoScrollPinnedToBottom && !didRequestExplicitScroll {
            shouldPinToBottomOnLayout = false
        }

        let didExpandEvidenceGroup = !didSwitchCascade && expandedEvidenceGroupCount > lastExpandedEvidenceGroupCount
        self.lastExpandedEvidenceGroupCount = expandedEvidenceGroupCount

        // O(1) fast-path: skip dictionary building and O(N) deep `ChatTimelineEntry` equality
        // when unrelated store updates (e.g. summaries reconnect, keyboard frames, loading pills)
        // re-invoke `updateUIViewController` without altering the active timeline.
        if !didSwitchCascade
            && !didRequestExplicitScroll
            && !currentItemIds.isEmpty
            && renderFingerprint == lastRenderFingerprint
            && entries.count == currentItemIds.count {
            reportOcclusionIfNeeded(deferCallback: true)
            return
        }

        let newIds = entries.map(\.id)
        var newEntriesById: [String: ChatTimelineEntry] = Dictionary(minimumCapacity: entries.count)
        for entry in entries {
            newEntriesById[entry.id] = entry
        }

        let previousEntriesById = self.entriesById
        let previousIds = self.currentItemIds

        self.entriesById = newEntriesById
        self.currentItemIds = newIds
        self.lastCascadeId = cascadeId
        self.lastRenderFingerprint = renderFingerprint

        var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
        snapshot.appendSections([0])
        snapshot.appendItems(newIds, toSection: 0)

        if didSwitchCascade || previousIds.isEmpty {
            if didRequestExplicitScroll {
                haltScrollDeceleration()
                shouldPinToBottomOnLayout = true
            } else {
                shouldPinToBottomOnLayout = isAutoScrollPinnedToBottom
            }
            UIView.performWithoutAnimation {
                dataSource.applySnapshotUsingReloadData(snapshot)
                collectionView.layoutIfNeeded()
                if !newIds.isEmpty && (didRequestExplicitScroll || isAutoScrollPinnedToBottom) {
                    scrollToBottom(targetId: nil, animated: false)
                }
            }
            reportOcclusionIfNeeded(deferCallback: true)
            return
        }

        // Detect true top prepend (loading older messages or server history backfill ABOVE the
        // viewport): inspect ONLY the topmost visible content row so mid-list insertions such as
        // expanding a `Worked for` evidence group never yank the scroll offset downward.
        let topPrependAnchor: (id: String, topOffset: CGFloat)? = {
            guard !isAutoScrollPinnedToBottom && !didRequestExplicitScroll else { return nil }
            let visibleIndexPaths = collectionView.indexPathsForVisibleItems.sorted()
            guard !visibleIndexPaths.isEmpty else { return nil }
            var visibleOrderedContentIds: [String] = []
            visibleOrderedContentIds.reserveCapacity(visibleIndexPaths.count)
            var indexPathByVisibleId: [String: IndexPath] = Dictionary(minimumCapacity: visibleIndexPaths.count)
            for indexPath in visibleIndexPaths {
                guard let visibleId = dataSource.itemIdentifier(for: indexPath),
                      let entry = previousEntriesById[visibleId],
                      entry.isContentRow else {
                    continue
                }
                visibleOrderedContentIds.append(visibleId)
                indexPathByVisibleId[visibleId] = indexPath
            }
            guard !visibleOrderedContentIds.isEmpty else { return nil }
            let previousContentIds = previousIds.filter { previousEntriesById[$0]?.isContentRow == true }
            let newContentIds = newIds.filter { newEntriesById[$0]?.isContentRow == true }
            guard let anchorId = ChatTailWindowPolicy.resolveTopPrependAnchorId(
                previousContentIds: previousContentIds,
                newContentIds: newContentIds,
                visibleOrderedContentIds: visibleOrderedContentIds,
                isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom
            ),
                  let anchorIndexPath = indexPathByVisibleId[anchorId],
                  let attrs = collectionView.layoutAttributesForItem(at: anchorIndexPath) else {
                return nil
            }
            return (anchorId, attrs.frame.minY - collectionView.contentOffset.y)
        }()

        // Reconfigure only items whose equatable payload actually changed.
        var changedExistingIds: [String] = []
        for entry in entries {
            if let oldEntry = previousEntriesById[entry.id], oldEntry != entry {
                changedExistingIds.append(entry.id)
            }
        }
        // Short-circuit completely when neither item order/IDs nor any item payload changed:
        // prevents redundant `dataSource.apply` + UIKit layout passes during typing, pull-to-refresh, or occlusion toggles.
        if newIds == previousIds && changedExistingIds.isEmpty {
            if didRequestExplicitScroll {
                haltScrollDeceleration()
                shouldPinToBottomOnLayout = true
                scrollToBottom(targetId: nil, animated: false)
            } else {
                reportOcclusionIfNeeded(deferCallback: true)
            }
            return
        }
        if !changedExistingIds.isEmpty {
            snapshot.reconfigureItems(changedExistingIds)
        }

        let didTailChange: Bool = {
            guard topPrependAnchor == nil, !newIds.isEmpty else { return false }
            if newIds.last != previousIds.last {
                return true
            }
            let tailWindowCount = min(4, newIds.count)
            for id in newIds.suffix(tailWindowCount) {
                if previousEntriesById[id] == nil || previousEntriesById[id] != newEntriesById[id] {
                    return true
                }
            }
            return false
        }()

        let shouldSnapToBottomAfterApply = didRequestExplicitScroll
            || (isAutoScrollPinnedToBottom && !isUserDragging && didTailChange)
        if didRequestExplicitScroll {
            haltScrollDeceleration()
        }
        if topPrependAnchor != nil {
            shouldPinToBottomOnLayout = false
        } else if shouldSnapToBottomAfterApply {
            shouldPinToBottomOnLayout = true
        }

        var configuredIdsInApply: Set<String> = []
        configuredIdsInApply.reserveCapacity(changedExistingIds.count)
        activeApplyConfiguredIds = { id in configuredIdsInApply.insert(id) }
        defer { activeApplyConfiguredIds = nil }

        UIView.performWithoutAnimation {
            dataSource.apply(snapshot, animatingDifferences: false)
            // Guard against UIKit coalescing `reconfigureItems` on visible cells during a
            // simultaneous structural insert/delete with `animatingDifferences: false` (e.g.
            // leaving an expanded `Worked for` header chevron stuck on `>`).
            for itemId in changedExistingIds where !configuredIdsInApply.contains(itemId) {
                if let indexPath = dataSource.indexPath(for: itemId),
                   let cell = collectionView.cellForItem(at: indexPath) {
                    applyContentConfiguration(to: cell, itemId: itemId)
                }
            }
            // Perform self-sizing layout synchronously inside `performWithoutAnimation` so newly
            // inserted evidence rows never flash from estimated height to intrinsic height across frames.
            collectionView.layoutIfNeeded()
            if let anchor = topPrependAnchor {
                if let newIndexPath = dataSource.indexPath(for: anchor.id),
                   let newAttrs = collectionView.layoutAttributesForItem(at: newIndexPath) {
                    let minOffsetY = -collectionView.adjustedContentInset.top
                    let maxOffsetY = max(
                        minOffsetY,
                        collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
                    )
                    let targetY = min(maxOffsetY, max(minOffsetY, newAttrs.frame.minY - anchor.topOffset))
                    collectionView.setContentOffset(CGPoint(x: 0, y: targetY), animated: false)
                }
            } else if shouldSnapToBottomAfterApply {
                collectionView.layoutIfNeeded()
                scrollToBottom(targetId: nil, animated: false)
            }
        }
        let occludedAfterUpdate = AntigravityScrollOcclusionMetrics.isContentOccludedBelow(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            topInset: collectionView.adjustedContentInset.top,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
        if didExpandEvidenceGroup && occludedAfterUpdate && self.isAutoScrollPinnedToBottom {
            // User explicitly expanded an evidence group and it now extends below the fold;
            // unpin bottom-follow so incoming streaming ticks do not yank them away from it.
            self.isAutoScrollPinnedToBottom = false
            Task { @MainActor [weak self] in
                guard let self, !self.isAutoScrollPinnedToBottom else { return }
                self.onAutoScrollPinnedChanged?(false)
            }
        }
        reportOcclusionIfNeeded(deferCallback: true)
    }

    func haltScrollDeceleration() {
        guard let collectionView else { return }
        if collectionView.isDecelerating || collectionView.isDragging {
            collectionView.setContentOffset(collectionView.contentOffset, animated: false)
        }
        if !collectionView.isDragging && isUserDragging {
            isUserDragging = false
            if isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, !self.isUserDragging else { return }
                    self.onUserScrollingChanged?(false)
                }
            } else {
                onUserScrollingChanged?(false)
            }
        }
    }

    func scrollToBottom(targetId: String?, animated: Bool) {
        guard let collectionView, !currentItemIds.isEmpty else { return }
        if targetId == nil && !isUserDragging {
            shouldPinToBottomOnLayout = true
        }
        let resolvedId: String? = {
            if let targetId, entriesById[targetId] != nil {
                return targetId
            }
            return currentItemIds.last
        }()
        guard let resolvedId, let indexPath = dataSource.indexPath(for: resolvedId) else { return }
        if animated {
            collectionView.scrollToItem(at: indexPath, at: .bottom, animated: true)
        } else {
            let wasAdjusting = isAdjustingContentOffset
            isAdjustingContentOffset = true
            defer { isAdjustingContentOffset = wasAdjusting }
            UIView.performWithoutAnimation {
                collectionView.scrollToItem(at: indexPath, at: .bottom, animated: false)
                collectionView.layoutIfNeeded()
                if resolvedId == currentItemIds.last, collectionView.bounds.height > 0 {
                    let minY = -collectionView.adjustedContentInset.top
                    let maxY = max(
                        minY,
                        collectionView.contentSize.height + collectionView.adjustedContentInset.bottom - collectionView.bounds.height
                    )
                    if maxY > collectionView.contentOffset.y + 0.5
                        || (abs(maxY - collectionView.contentOffset.y) > 0.5 && shouldPinToBottomOnLayout) {
                        collectionView.setContentOffset(CGPoint(x: 0, y: maxY), animated: false)
                    }
                }
            }
        }
        reportOcclusionIfNeeded(deferCallback: isUpdatingFromSwiftUI)
    }

    private func syncRefreshControl(isEnabled: Bool) {
        guard let collectionView else { return }
        self.isPullToRefreshEnabled = isEnabled
        if isEnabled {
            if refreshControlInstance == nil {
                let rc = AntigravityRefreshControl()
                rc.addTarget(self, action: #selector(handlePullToRefresh), for: .valueChanged)
                refreshControlInstance = rc
            }
            if collectionView.refreshControl !== refreshControlInstance {
                collectionView.refreshControl = refreshControlInstance
            }
        } else {
            if let rc = refreshControlInstance {
                if rc.isRefreshing { rc.endRefreshing() }
                if collectionView.refreshControl === rc {
                    collectionView.refreshControl = nil
                }
            }
        }
    }

    @objc private func handlePullToRefresh() {
        guard !isPerformingRefresh, let action = onPullToRefresh else {
            refreshControlInstance?.endRefreshing()
            return
        }
        isPerformingRefresh = true
        Task { @MainActor [weak self] in
            defer {
                self?.isPerformingRefresh = false
                self?.refreshControlInstance?.endRefreshing()
            }
            await action()
        }
    }

    private func reportOcclusionIfNeeded(deferCallback: Bool = false) {
        guard let collectionView else { return }
        let occluded = AntigravityScrollOcclusionMetrics.isContentOccludedBelow(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            topInset: collectionView.adjustedContentInset.top,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
        if lastReportedOccluded != occluded {
            lastReportedOccluded = occluded
            if deferCallback || isUpdatingFromSwiftUI {
                Task { @MainActor [weak self] in
                    guard let self, let latest = self.lastReportedOccluded else { return }
                    self.onOcclusionChanged?(latest)
                }
            } else {
                onOcclusionChanged?(occluded)
            }
        }
    }

    private func updatePinnedFromCurrentOffset() {
        guard let collectionView else { return }
        let remaining = AntigravityScrollOcclusionMetrics.distanceFromBottom(
            contentOffsetY: collectionView.contentOffset.y,
            contentHeight: collectionView.contentSize.height,
            containerHeight: collectionView.bounds.height,
            bottomInset: collectionView.adjustedContentInset.bottom
        )
        let isPinned = remaining <= 48
        if !isPinned {
            shouldPinToBottomOnLayout = false
        }
        if isAutoScrollPinnedToBottom != isPinned {
            isAutoScrollPinnedToBottom = isPinned
            onAutoScrollPinnedChanged?(isPinned)
        }
    }

    // MARK: - UIScrollViewDelegate

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        isUserDragging = true
        shouldPinToBottomOnLayout = false
        pendingTopLoadAfterDeceleration = false
        onUserScrollingChanged?(true)
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        if !isAdjustingContentOffset {
            reportOcclusionIfNeeded()
        }
        if scrollView.isDragging || scrollView.isDecelerating {
            updatePinnedFromCurrentOffset()
        }
        if hiddenPrefixCount > 0
            && !isAutoScrollPinnedToBottom
            && scrollView.contentOffset.y <= -scrollView.adjustedContentInset.top + 60 {
            if scrollView.isDecelerating || scrollView.isDragging {
                pendingTopLoadAfterDeceleration = true
            } else {
                onTriggerLoadOlder?(firstRenderedItemId)
            }
        }
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        if !decelerate {
            isUserDragging = false
            onUserScrollingChanged?(false)
            updatePinnedFromCurrentOffset()
            if pendingTopLoadAfterDeceleration {
                pendingTopLoadAfterDeceleration = false
                if hiddenPrefixCount > 0 && !isAutoScrollPinnedToBottom {
                    onTriggerLoadOlder?(firstRenderedItemId)
                }
            }
        }
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        isUserDragging = false
        onUserScrollingChanged?(false)
        updatePinnedFromCurrentOffset()
        if pendingTopLoadAfterDeceleration {
            pendingTopLoadAfterDeceleration = false
            if hiddenPrefixCount > 0 && !isAutoScrollPinnedToBottom {
                onTriggerLoadOlder?(firstRenderedItemId)
            }
        }
    }

    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        reportOcclusionIfNeeded()
    }
}

private struct ChatTimelineCollectionView<CellContent: View>: UIViewControllerRepresentable {
    let cascadeId: String
    let entries: [ChatTimelineEntry]
    let renderFingerprint: Int
    let expandedEvidenceGroupCount: Int
    let isPullToRefreshEnabled: Bool
    let hiddenPrefixCount: Int
    let firstRenderedItemId: String?
    let isAutoScrollPinnedToBottom: Bool
    let scrollToBottomNonce: Int
    let onAttachController: @MainActor (ChatTimelineViewController?) -> Void
    let onPullToRefresh: @MainActor () async -> Void
    let onOcclusionChanged: @MainActor (Bool) -> Void
    let onUserScrollingChanged: @MainActor (Bool) -> Void
    let onAutoScrollPinnedChanged: @MainActor (Bool) -> Void
    let onTriggerLoadOlder: @MainActor (String?) -> Void
    @ViewBuilder let cellContent: @MainActor (ChatTimelineEntry) -> CellContent

    private func makeCellConfigurator() -> @MainActor (UICollectionViewCell, ChatTimelineEntry) -> Void {
        let builder = cellContent
        return { cell, entry in
            cell.backgroundConfiguration = UIBackgroundConfiguration.clear()
            cell.contentConfiguration = UIHostingConfiguration {
                builder(entry)
                    .id(entry.id)
            }
            .margins(.all, 0)
            .background(Color.clear)
        }
    }

    func makeUIViewController(context: Context) -> ChatTimelineViewController {
        let controller = ChatTimelineViewController()
        controller.onPullToRefresh = onPullToRefresh
        controller.onOcclusionChanged = onOcclusionChanged
        controller.onUserScrollingChanged = onUserScrollingChanged
        controller.onAutoScrollPinnedChanged = onAutoScrollPinnedChanged
        controller.onTriggerLoadOlder = onTriggerLoadOlder
        controller.configureCell = makeCellConfigurator()
        onAttachController(controller)
        return controller
    }

    func updateUIViewController(_ uiViewController: ChatTimelineViewController, context: Context) {
        uiViewController.onPullToRefresh = onPullToRefresh
        uiViewController.onOcclusionChanged = onOcclusionChanged
        uiViewController.onUserScrollingChanged = onUserScrollingChanged
        uiViewController.onAutoScrollPinnedChanged = onAutoScrollPinnedChanged
        uiViewController.onTriggerLoadOlder = onTriggerLoadOlder
        uiViewController.configureCell = makeCellConfigurator()
        onAttachController(uiViewController)
        uiViewController.update(
            cascadeId: cascadeId,
            entries: entries,
            renderFingerprint: renderFingerprint,
            expandedEvidenceGroupCount: expandedEvidenceGroupCount,
            isPullToRefreshEnabled: isPullToRefreshEnabled,
            hiddenPrefixCount: hiddenPrefixCount,
            firstRenderedItemId: firstRenderedItemId,
            isAutoScrollPinnedToBottom: isAutoScrollPinnedToBottom,
            scrollToBottomNonce: scrollToBottomNonce
        )
    }

    static func dismantleUIViewController(_ uiViewController: ChatTimelineViewController, coordinator: ()) {
        uiViewController.onPullToRefresh = nil
        uiViewController.onOcclusionChanged = nil
        uiViewController.onUserScrollingChanged = nil
        uiViewController.onAutoScrollPinnedChanged = nil
        uiViewController.onTriggerLoadOlder = nil
        uiViewController.configureCell = nil
    }
}
#else
private struct ChatScrollViewPullToRefreshBridge: View {
    let isEnabled: Bool
    var onAttachScrollView: ((AnyObject?) -> Void)? = nil
    let action: @MainActor () async -> Void

    var body: some View {
        Color.clear
    }
}
#endif
