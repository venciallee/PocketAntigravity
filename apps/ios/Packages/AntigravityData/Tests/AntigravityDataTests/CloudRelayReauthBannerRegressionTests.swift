import Foundation
import XCTest
@testable import AntigravityData

private final class ReauthRelayMockURLProtocol: URLProtocol {
    final class HandlerBox: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

        func set(_ next: ((URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock()
            handler = next
            lock.unlock()
        }

        func get() -> ((URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock()
            defer { lock.unlock() }
            return handler
        }
    }

    static let box = HandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.box.get() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private actor RelayResolvedThenTimeoutKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "RelayResolvedThenTimeoutKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=RelayResolvedThenTimeoutKmpEngineDouble trace=proxy:504" }

    private let streamPair: (
        stream: AsyncStream<KmpConnectionStateSnapshot>,
        continuation: AsyncStream<KmpConnectionStateSnapshot>.Continuation
    ) = AsyncStream.makeStream(of: KmpConnectionStateSnapshot.self)

    let resolvedUuid = "inst-demo-mac-1"
    let resolvedHostName = "demo-mac-studio"

    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> {
        streamPair.stream
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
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
        streamPair.continuation.yield(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: false,
                isConnecting: true,
                requiresCloudSignIn: false,
                statusText: "Syncing · \(resolvedHostName)...",
                errorText: nil,
                activeHostInstanceId: resolvedUuid,
                activeHostName: resolvedHostName,
                activeHostIsOnline: true,
                isCloudRelay: true,
                availableRelayInstances: [
                    RelayInstanceInfo(uuid: resolvedUuid, name: resolvedHostName, version: "2.38.0", status: .connected)
                ]
            )
        )
        try? await Task.sleep(nanoseconds: 40_000_000)
        throw AntigravityRPCError.httpError(
            statusCode: 504,
            body: "Cloud Relay handshake timed out waiting on workspace sync"
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 18, isSelectedHostOnline: false)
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
    ) async throws -> [CascadeStep] { [] }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cas-1" }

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
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Unused in test")
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

final class CloudRelayReauthBannerRegressionTests: XCTestCase {

    @MainActor
    func testHomeCloudReauthBannerHiddenWhileConnectingAndClearedBySignInCallback() async {
        let hostUuid = "inst-demo-mac-1"
        let relayEndpoint = "\(SAPISIDHashGenerator.defaultOrigin)/r/\(hostUuid)"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-banner-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }

        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "demo-mac-studio",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: false
        )
        store.hasPairedBackend = true
        store.activeHost = host
        store.hosts = [host]
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: 4)
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized: please sign in again."

        XCTAssertTrue(store.shouldShowHomeCloudReauthBanner)

        store.beginOptimisticConnectingSession(
            hostName: "demo-mac-studio",
            channel: .cloudRelay,
            endpointURLString: relayEndpoint,
            instanceId: hostUuid,
            isRestoringSaved: true
        )
        XCTAssertTrue(store.isConnectingToBackend)
        XCTAssertFalse(
            store.shouldShowHomeCloudReauthBanner,
            "Expired banner must never render concurrently with the top connecting spinner"
        )

        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .disconnected
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.isPresentingCloudReauthSheet = true
        store.shouldClearCookiesOnNextCloudReauth = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"
        XCTAssertTrue(store.shouldShowHomeCloudReauthBanner)

        store.beginCloudRelayReauthReconnect(targetRelayURLString: relayEndpoint)
        XCTAssertFalse(store.isCloudReauthRequired)
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertFalse(store.isPresentingCloudReauthSheet)
        XCTAssertFalse(store.shouldClearCookiesOnNextCloudReauth)
        XCTAssertNil(store.connectionErrorText)
        XCTAssertTrue(store.isConnectingToBackend)
        XCTAssertEqual(store.connectionLifecyclePhase, .connecting)
        XCTAssertEqual(store.connectionStatusText, "Connecting · demo-mac-studio...")
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    @MainActor
    func testKmpOnRelayResolvedSnapshotClearsExpiredStateAndSurvivesHandshakeTimeout() async {
        let hostUuid = "inst-demo-mac-1"
        let relayEndpoint = "\(SAPISIDHashGenerator.defaultOrigin)/r/\(hostUuid)"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-kmp-resolved-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let secretStore = InMemorySecretStore()
        let saved = SavedBackendCredentials(
            endpointURLString: relayEndpoint,
            channel: .cloudRelay,
            hostname: "Antigravity Desktop",
            sessionCookie: nil,
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyIOSREAUTHTEST0000000000000000000"
        )
        await secretStore.saveCredentials(saved)

        let engine = RelayResolvedThenTimeoutKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.liveCookieReader = { _ in "SAPISID=test; SID=test" }
        store.hasPairedBackend = true
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"

        let connected = await store.restoreSavedBackendSession()
        XCTAssertFalse(connected)
        XCTAssertFalse(store.isConnectingToBackend)
        XCTAssertFalse(
            store.isCloudReauthRequired,
            "Once ListInstances (onRelayResolved) succeeds with 200 OK, a downstream 504 timeout must not leave isCloudReauthRequired = true"
        )
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertEqual(store.activeHost.hostname, "demo-mac-studio")
        XCTAssertEqual(store.connectionStatusText, "Offline · demo-mac-studio")
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    @MainActor
    func testSwiftVerifyConnectionOnRelayResolvedCallbackClearsExpiredStateImmediately() async {
        let hostUuid = "inst-demo-mac-1"
        let hostName = "demo-mac-studio"
        let origin = SAPISIDHashGenerator.defaultOrigin
        let relayEndpoint = "\(origin)/r/\(hostUuid)"
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        ReauthRelayMockURLProtocol.box.set { request in
            let url = request.url ?? URL(string: origin)!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = Data(#"[[["\#(hostUuid)",["\#(hostName)","2.38.0",true],1,[1740000000,0]]],5]"#.utf8)
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, body)
            } else {
                let resp = HTTPURLResponse(
                    url: url,
                    statusCode: 504,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "text/plain"]
                )!
                return (resp, Data("gateway timeout".utf8))
            }
        }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: config)

        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-reauth-swift-resolved-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }

        let initialHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "Antigravity Desktop",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: false
        )
        store.hasPairedBackend = true
        store.activeHost = initialHost
        store.hosts = [initialHost]
        store.isConnectingToBackend = true
        store.connectionLifecyclePhase = .connecting
        store.isCloudReauthRequired = true
        store.isAutomationsAuthExpired = true
        store.connectionStatusText = "Google Sign-In Expired"
        store.connectionErrorText = "Google session unauthorized"

        let client = AntigravityRPCClient(
            host: initialHost,
            sessionCookie: "SAPISID=test; SID=test",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSySWIFTONRELAY00000000000000000000",
            urlSession: mockSession
        )

        var callbackFired = false
        _ = try? await client.verifyConnection(
            allowCrossHostFallback: true,
            onRelayResolved: { selected, allInstances, matchedAuthUser in
                await MainActor.run {
                    callbackFired = true
                    store.applySwiftRelayResolvedProgress(
                        selected: selected,
                        allInstances: allInstances,
                        matchedAuthUser: matchedAuthUser,
                        originPrefix: origin
                    )
                }
            }
        )

        XCTAssertTrue(callbackFired, "verifyConnection must invoke onRelayResolved as soon as ListInstances returns 200 OK")
        XCTAssertFalse(store.isCloudReauthRequired)
        XCTAssertFalse(store.isAutomationsAuthExpired)
        XCTAssertNil(store.connectionErrorText)
        XCTAssertEqual(store.activeHost.hostname, hostName)
        XCTAssertEqual(store.connectionStatusText, "Syncing · \(hostName)...")
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: 4)
        XCTAssertFalse(store.shouldShowHomeCloudReauthBanner)
    }

    func testFreshInteractiveSignInSkipsRedundantSilentRenewalAndRespectsHandshakeBudget() async throws {
        let hostUuid = "11111111-2222-3333-4444-555555555555-v2"
        let origin = "https://127.0.0.1:49398"
        let relayEndpoint = "\(origin)/r/\(hostUuid)"

        let mockConfig = URLSessionConfiguration.ephemeral
        mockConfig.protocolClasses = [ReauthRelayMockURLProtocol.self]
        let mockSession = URLSession(configuration: mockConfig)

        // 1. Fresh interactive sign-in hitting 403 on ListInstances must skip headless silent renewal
        //    (preventing a 12s+ stall into 504), record `skipRenewFresh`, and clear suppression afterward.
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            let http = HTTPURLResponse(
                url: url,
                statusCode: 403,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "text/plain"]
            )!
            return (http, Data("PERMISSION_DENIED".utf8))
        }
        defer { ReauthRelayMockURLProtocol.box.set(nil) }

        let renewCounter = RenewalCallCounter()
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "Antigravity Desktop",
            channel: .cloudRelay,
            endpointURL: URL(string: relayEndpoint)!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=fresh_sap; __Secure-1PAPISID=fresh_1p; SID=fresh_sid; __Secure-1PSID=fresh_1psid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyFRESHINTERACTIVE00000000000000000",
            urlSession: mockSession,
            onSilentSessionRenew: { _, _ in
                await renewCounter.increment()
                return CloudRelaySilentRenewalOutcome(
                    cookieHeader: "SAPISID=renewed_sap; SID=renewed_sid",
                    requiresInteractiveSignIn: false
                )
            }
        )
        await client.setSuppressSilentRenewalDuringHandshake(true)

        do {
            _ = try await client.verifyConnection(allowCrossHostFallback: true)
            XCTFail("Expected unauthorized error on 403 ListInstances")
        } catch AntigravityRPCError.unauthorized {
            // Expected fast failure without headless silent renewal
        }
        let callsDuringFreshHandshake = await renewCounter.value()
        XCTAssertEqual(callsDuringFreshHandshake, 0, "Fresh interactive handshake must not trigger headless silent renewal on 403")
        XCTAssertTrue(
            client.currentHandshakeDiagnostic().contains("skipRenewFresh"),
            "Diagnostic must record skipRenewFresh, got: \(client.currentHandshakeDiagnostic())"
        )

        // After verifyConnection exits, suppression is cleared so later mid-session calls still renew normally.
        _ = try? await client.listRelayInstances(authUserOverride: "0")
        let callsAfterHandshake = await renewCounter.value()
        XCTAssertEqual(callsAfterHandshake, 1, "Mid-session ListInstances 403 after handshake must still trigger silent renewal")

        // 2. Tight handshake budget skips initial federated sync cleanly instead of blowing past the watchdog.
        ReauthRelayMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: relayEndpoint)!
            if url.path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(hostUuid)",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]
                """
                let http = HTTPURLResponse(
                    url: url,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (http, Data(body.utf8))
            }
            let http = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json"]
            )!
            return (http, Data("{}".utf8))
        }
        let budgetClient = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=fresh_sap; SID=fresh_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyBUDGETBOUNDED00000000000000000000",
            urlSession: mockSession
        )
        await budgetClient.setHandshakeBudgetSeconds(1.0)
        let handshake = try await budgetClient.verifyConnection(allowCrossHostFallback: true)
        XCTAssertEqual(handshake.resolvedHostname, "dev-workstation-alpha")
        XCTAssertFalse(handshake.initialSyncCompleted, "Tight handshake budget must defer initial sync instead of stalling")
        XCTAssertTrue(
            budgetClient.currentHandshakeDiagnostic().contains("sync:skipBudget"),
            "Diagnostic must record sync:skipBudget, got: \(budgetClient.currentHandshakeDiagnostic())"
        )
    }
}

private actor RenewalCallCounter {
    private var count: Int = 0
    func increment() { count += 1 }
    func value() -> Int { count }
}
