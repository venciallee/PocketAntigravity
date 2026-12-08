import XCTest
@testable import AntigravityData

private actor Failing503OfflineKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "Failing503OfflineKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=Failing503OfflineKmpEngineDouble" }

    var syncStepsCalls: [String] = []
    var forceSyncStepsCalls: [String] = []
    var nextError: Error = AntigravityRPCError.httpError(
        statusCode: 503,
        body: "Selected Antigravity Desktop host is offline"
    )

    func setNextError(_ error: Error) {
        nextError = error
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw nextError
    }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult {
        throw nextError
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 12, isSelectedHostOnline: false)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        throw nextError
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncStepsCalls.append(cascadeId)
        throw nextError
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        throw nextError
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult {
        throw nextError
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw nextError
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

final class OfflineCachedChatBannerRegressionTests: XCTestCase {

    /// Opening a cached local conversation while ALL local hosts are offline (`isLiveBackendConnected == false`,
    /// `rpcClient != nil`, `availableRelayInstances` all `.disconnected`) must serve cached steps silently without
    /// firing a live step RPC, without showing `isSyncingLatestSteps`, and without displaying an HTTP 503 banner.
    @MainActor
    func testOpeningCachedLocalChatWhenAllLocalHostsOfflineSkipsRpcAndShowsNo503Banner() async throws {
        let hostUuid = "inst-offline-demo-1"
        let hostName = "demo-mac"
        let cid = "11111111-2222-4333-8444-555555555501"
        let offlineHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: false
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-offline-503-skip-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let engine = Failing503OfflineKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = false
        store.isDeviceNetworkReachable = true
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 2, nextRetrySeconds: 12)
        store.activeHost = offlineHost
        store.hosts = [offlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.38.0", status: .disconnected)
        ]
        // Retain a non-nil rpcClient (as applyOfflinePairedSession does after disconnect)
        store.rpcClient = AntigravityRPCClient(
            host: offlineHost,
            sessionCookie: "SAPISID=test; SID=test",
            resolvedInstanceUuid: hostUuid
        )
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "UI Rendering Optimization",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Check rendering"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Cached reply ready.")
            )
        ]

        // 1. Standard open from drawer / home
        store.selectCascade(cid)
        try await Task.sleep(nanoseconds: 80_000_000)

        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 2)
        XCTAssertNil(store.stepLoadErrorText, "Cached conversation on known-offline host must never show HTTP 503 banner")
        XCTAssertFalse(store.isLoadingSteps)
        XCTAssertFalse(store.isSyncingLatestSteps)
        let syncCallsAfterNormalOpen = await engine.syncStepsCalls.count
        let forceCallsAfterNormalOpen = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(syncCallsAfterNormalOpen, 0, "Known-offline local host must short-circuit before calling syncSteps")
        XCTAssertEqual(forceCallsAfterNormalOpen, 0, "Known-offline local host must short-circuit before calling forceSyncSteps")

        // 2. Deep-link / prioritizeLatestRefresh open while host is offline
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        try await Task.sleep(nanoseconds: 80_000_000)

        XCTAssertNil(store.stepLoadErrorText, "prioritizeLatestRefresh on known-offline cached chat must not surface 503 banner")
        XCTAssertFalse(store.isSyncingLatestSteps, "Known-offline local host must not flash Syncing latest indicator")
        let forceCallsAfterPriorityOpen = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(forceCallsAfterPriorityOpen, 0)
    }

    /// Defense-in-depth: if a local host was thought online when `forceRefresh` started and the RPC
    /// fails with HTTP 503 `Selected Antigravity Desktop host is offline`, cached server steps must
    /// stay clean with `stepLoadErrorText == nil` and the host must flip offline.
    @MainActor
    func testForceRefresh503OfflineErrorOnCachedLocalChatSuppressesBannerAndMarksHostOffline() async throws {
        let hostUuid = "inst-stale-online-1"
        let hostName = "demo-mac"
        let cid = "11111111-2222-4333-8444-555555555502"
        let staleOnlineHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-offline-503-catch-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let engine = Failing503OfflineKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = staleOnlineHost
        store.hosts = [staleOnlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.38.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Stale Online Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Cached assistant reply")
            )
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)

        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: true)
        for _ in 0..<40 {
            if await engine.forceSyncStepsCalls.count >= 1 && !store.isLoadingSteps {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        let forceCalls = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(forceCalls, 1)
        XCTAssertNil(
            store.stepLoadErrorText,
            "HTTP 503 offline-host error over cached server steps must not show an inline red banner"
        )
        XCTAssertFalse(
            store.isLocalHostOnline(instanceId: hostUuid, hostname: hostName),
            "HTTP 503 Desktop host is offline must mark the local host offline for the header status"
        )
    }

    /// Uncached local conversation on an offline host must still surface the friendly offline guidance.
    @MainActor
    func testUncachedLocalChatWhenOfflineStillShowsFriendlyOfflineGuidance() async throws {
        let hostUuid = "inst-offline-uncached-1"
        let hostName = "demo-mac"
        let cid = "11111111-2222-4333-8444-555555555503"
        let offlineHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: false
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-offline-uncached-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let engine = Failing503OfflineKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = false
        store.isDeviceNetworkReachable = true
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 1, nextRetrySeconds: 6)
        store.activeHost = offlineHost
        store.hosts = [offlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.38.0", status: .disconnected)
        ]
        store.rpcClient = AntigravityRPCClient(
            host: offlineHost,
            sessionCookie: "SAPISID=test; SID=test",
            resolvedInstanceUuid: hostUuid
        )
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Uncached Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 4,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]

        store.selectCascade(cid)
        for _ in 0..<40 where store.stepLoadErrorText == nil {
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertTrue(
            store.stepLoadErrorText?.contains("currently offline and this conversation has not been cached") == true,
            "Uncached offline local chat must still show friendly offline guidance, got: \(String(describing: store.stepLoadErrorText))"
        )
        let calls = await engine.syncStepsCalls.count
        XCTAssertEqual(calls, 0)
    }
}
