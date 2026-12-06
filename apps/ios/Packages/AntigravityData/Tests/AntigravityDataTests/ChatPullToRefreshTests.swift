import Foundation
import Testing
@testable import AntigravityData

struct ChatPullToRefreshTests {
    @Test
    func policyAllowsPullToRefreshOnIdlePairedConversation() {
        let policy = ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: false,
            hasPendingDraft: false,
            activeCascadeId: "cascade-live-1",
            isUnsentLocalNewConversation: false,
            hasPairedOrConnectedBackend: true,
            isLoadingSteps: false,
            hasInFlightStepSync: false,
            isLoadingOlderMessages: false,
            hiddenPrefixCount: 0,
            isCascadeStreaming: false,
            isConnectingToBackend: false,
            isRefreshingRelayHosts: false,
            isPullRefreshing: false
        )
        #expect(policy.canSupportPullToRefresh)
        #expect(!policy.isBusy)
        #expect(policy.canStartRefresh)
        #expect(policy.isRefreshControlEnabled)
    }

    @Test
    func policyDisablesPullToRefreshDuringLoadingPaginationStreamingAndConnecting() {
        let busyCases: [(String, ChatPullToRefreshPolicy)] = [
            (
                "isLoadingSteps",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: true,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: false,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "hasInFlightStepSync",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: true,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: false,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "isLoadingOlderMessages",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: true,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: false,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "hiddenPrefixCount > 0",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 25,
                    isCascadeStreaming: false,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "isCascadeStreaming",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: true,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "isConnectingToBackend",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: false,
                    isConnectingToBackend: true,
                    isRefreshingRelayHosts: false,
                    isPullRefreshing: false
                )
            ),
            (
                "isRefreshingRelayHosts",
                ChatPullToRefreshPolicy.evaluate(
                    isVerificationOrFixture: false,
                    hasPendingDraft: false,
                    activeCascadeId: "cascade-live-1",
                    isUnsentLocalNewConversation: false,
                    hasPairedOrConnectedBackend: true,
                    isLoadingSteps: false,
                    hasInFlightStepSync: false,
                    isLoadingOlderMessages: false,
                    hiddenPrefixCount: 0,
                    isCascadeStreaming: false,
                    isConnectingToBackend: false,
                    isRefreshingRelayHosts: true,
                    isPullRefreshing: false
                )
            ),
        ]

        for (label, policy) in busyCases {
            #expect(policy.isBusy, "Expected busy for \(label)")
            #expect(!policy.canStartRefresh, "Expected canStartRefresh == false for \(label)")
            #expect(!policy.isRefreshControlEnabled, "Expected refresh control disabled for \(label)")
        }
    }

    @Test
    func policyKeepsControlAttachedWhileActivePullRefreshRunsAndPreventsReentry() {
        let activePull = ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: false,
            hasPendingDraft: false,
            activeCascadeId: "cascade-live-1",
            isUnsentLocalNewConversation: false,
            hasPairedOrConnectedBackend: true,
            isLoadingSteps: true,
            hasInFlightStepSync: true,
            isLoadingOlderMessages: false,
            hiddenPrefixCount: 0,
            isCascadeStreaming: false,
            isConnectingToBackend: false,
            isRefreshingRelayHosts: false,
            isPullRefreshing: true
        )
        #expect(activePull.isRefreshControlEnabled)
        #expect(!activePull.canStartRefresh)
    }

    @Test
    func policyDisablesPullToRefreshOnDraftsUnsentAndFixtures() {
        let draftPolicy = ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: false,
            hasPendingDraft: true,
            activeCascadeId: "",
            isUnsentLocalNewConversation: true,
            hasPairedOrConnectedBackend: true,
            isLoadingSteps: false,
            hasInFlightStepSync: false,
            isLoadingOlderMessages: false,
            hiddenPrefixCount: 0,
            isCascadeStreaming: false,
            isConnectingToBackend: false,
            isRefreshingRelayHosts: false,
            isPullRefreshing: false
        )
        #expect(!draftPolicy.canSupportPullToRefresh)
        #expect(!draftPolicy.isRefreshControlEnabled)

        let fixturePolicy = ChatPullToRefreshPolicy.evaluate(
            isVerificationOrFixture: true,
            hasPendingDraft: false,
            activeCascadeId: "cas-rate-limiter",
            isUnsentLocalNewConversation: false,
            hasPairedOrConnectedBackend: false,
            isLoadingSteps: false,
            hasInFlightStepSync: false,
            isLoadingOlderMessages: false,
            hiddenPrefixCount: 0,
            isCascadeStreaming: false,
            isConnectingToBackend: false,
            isRefreshingRelayHosts: false,
            isPullRefreshing: false
        )
        #expect(!fixturePolicy.canSupportPullToRefresh)
        #expect(!fixturePolicy.isRefreshControlEnabled)
    }

    @Test
    @MainActor
    func refreshStepsForCascadeCompletesCleanlyAndClearsInFlightMarker() async {
        let host = RemoteHostInstance(
            instanceId: "test-host-1",
            hostname: "Mac Studio",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/test-host-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.activeCascadeId = "cascade-live-1"
        await store.refreshStepsForCascade("cascade-live-1")
        #expect(store.inFlightStepSyncCascadeId == nil)
        #expect(!store.isLoadingSteps)
    }
}
