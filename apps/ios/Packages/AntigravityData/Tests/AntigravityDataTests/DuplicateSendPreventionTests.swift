import Foundation
import XCTest
@testable import AntigravityData

private final class DuplicateSendMockURLProtocol: URLProtocol {
    nonisolated(unsafe) static var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let read = stream.read(&buf, maxLength: buf.count)
            if read > 0 { data.append(buf, count: read) } else { break }
        }
        return data
    }
}

private final class SafeStringRecorder: @unchecked Sendable {
    private let lock = NSLock()
    private var values: [String] = []

    func append(_ value: String) {
        lock.lock()
        values.append(value)
        lock.unlock()
    }

    var snapshot: [String] {
        lock.lock()
        defer { lock.unlock() }
        return values
    }
}

private actor DedupeTestKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "DedupeTestDouble" }
    nonisolated var hasActiveBackendClient: Bool { true }
    nonisolated var isSummaryStreamHealthy: Bool { true }

    private(set) var sendCalls: [(cascadeId: String, message: String, clientMessageId: String?)] = []
    private var forcedRemoteSteps: [CascadeStep]
    private var scriptedOutcomes: [KmpSendMessageResult]

    init(
        forcedRemoteSteps: [CascadeStep] = [],
        scriptedOutcomes: [KmpSendMessageResult] = []
    ) {
        self.forcedRemoteSteps = forcedRemoteSteps
        self.scriptedOutcomes = scriptedOutcomes
    }

    func setForcedRemoteSteps(_ steps: [CascadeStep]) {
        forcedRemoteSteps = steps
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [
                CascadeSummary(
                    cascadeId: "demo-live-cid",
                    title: "Demo Chat",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    branchName: "main",
                    status: .inProgress,
                    stepCount: 5,
                    currentStepIndex: 5,
                    totalSteps: 5,
                    updatedAt: Date(),
                    relativeTimeLabel: "now",
                    statusSubtitle: "Running",
                    isPinned: false,
                    isArchived: false,
                    isUnread: false,
                    modelLabel: "Gemini",
                    lastMessagePreview: "prev"
                )
            ]
        )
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
        try await connectDirectLan(
            endpointURLString: relayURLString,
            csrfToken: "",
            certSHA256: nil,
            hostName: hostName,
            isRestoringSavedSession: isRestoringSavedSession
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 12, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        forcedRemoteSteps
    }

    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] {
        forcedRemoteSteps
    }

    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String {
        "demo-live-cid"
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
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: nil,
            deliveryStrategy: .unspecified,
            clientMessageId: nil
        )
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
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult {
        sendCalls.append((cascadeId, message, clientMessageId))
        if !scriptedOutcomes.isEmpty {
            return scriptedOutcomes.removeFirst()
        }
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

final class DuplicateSendPreventionTests: XCTestCase {

    func testCloudRelaySanitizerPreservesClientMessageIdAndDeliveryStrategy() async throws {
        let host = RemoteHostInstance(
            instanceId: "a1b2c3d4-0001-4000-8000-000000000001-v2",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2")!
        )
        let client = AntigravityRPCClient(host: host, sessionCookie: "SAPISID=demo")
        let rawBody: [String: JSONValue] = [
            "cascadeId": .string("demo-cid-1"),
            "items": .array([.object(["text": .string("sample follow-up")])]),
            "deliveryStrategy": .string("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"),
            "clientMessageId": .string("msg-idemp-swift-1"),
            "cascadeConfig": .object(["plannerConfig": .object([:])])
        ]

        let sanitized = try await client.sanitizeCloudRelayPayload(method: "SendUserCascadeMessage", body: rawBody)
        XCTAssertEqual(sanitized["clientMessageId"]?.stringValue, "msg-idemp-swift-1")
        XCTAssertEqual(sanitized["deliveryStrategy"]?.stringValue, "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION")

        let unspecifiedBody: [String: JSONValue] = [
            "cascadeId": .string("demo-cid-1"),
            "items": .array([.object(["text": .string("regular prompt")])]),
            "deliveryStrategy": .string("MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED"),
            "clientMessageId": .string("msg-idemp-swift-2")
        ]
        let sanitizedRegular = try await client.sanitizeCloudRelayPayload(method: "SendUserCascadeMessage", body: unspecifiedBody)
        XCTAssertEqual(sanitizedRegular["clientMessageId"]?.stringValue, "msg-idemp-swift-2")
        XCTAssertNil(sanitizedRegular["deliveryStrategy"], "UNSPECIFIED deliveryStrategy should be omitted on wire")
    }

    func testSendUserCascadeMessageAlwaysEmitsClientMessageIdOverCloudRelayAndDoesNotFailoverOn504() async throws {
        let uuidA = "a1b2c3d4-0001-4000-8000-000000000001-v2"
        let uuidB = "a1b2c3d4-0002-4000-8000-000000000002-v2"
        let targetRecorder = SafeStringRecorder()
        let innerBodyRecorder = SafeStringRecorder()

        DuplicateSendMockURLProtocol.handler = { req in
            let url = req.url!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(uuidA)",["demo-host-win1","2.38.0",true],1,[1740000000,0]],["\(uuidB)",["demo-host-win2","2.38.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let isSend = url.query?.contains("SendUserCascadeMessage") == true
                if !isSend {
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let okResp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (okResp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
                let raw = DuplicateSendMockURLProtocol.readBody(from: req)
                if let outer = try? JSONSerialization.jsonObject(with: raw) as? [Any],
                   let target = outer.first as? String {
                    targetRecorder.append(target)
                    if outer.count >= 3, let b64 = outer[2] as? String,
                       let innerData = Data(base64Encoded: b64),
                       let innerStr = String(data: innerData, encoding: .utf8) {
                        innerBodyRecorder.append(innerStr)
                    }
                }
                let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: nil, headerFields: ["Content-Type": "text/plain"])!
                return (resp, Data("Gateway Timeout".utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!
            return (resp, Data())
        }
        defer { DuplicateSendMockURLProtocol.handler = nil }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DuplicateSendMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: uuidA,
            hostname: "demo-host-win1",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(uuidA)")!
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=demo_sapisid; SID=demo_sid",
            relayApiKey: "AI" + "zaSyVERIFY000000000000000000000000000",
            urlSession: session
        )

        do {
            try await client.sendUserCascadeMessage(
                cascadeId: "demo-cid-no-failover",
                message: "check single attempt",
                modelId: "MODEL_PLACEHOLDER_M37"
            )
            XCTFail("Expected HTTP 504 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 504)
        }

        XCTAssertEqual(targetRecorder.snapshot, [uuidA], "SendUserCascadeMessage must not fail over on 504")
        XCTAssertEqual(innerBodyRecorder.snapshot.count, 1)
        XCTAssertTrue(
            innerBodyRecorder.snapshot[0].contains("\"clientMessageId\""),
            "Cloud Relay SendUserCascadeMessage must emit clientMessageId even for UNSPECIFIED deliveryStrategy"
        )
    }

    @MainActor
    func testRetryLastFailedSendPreservesStableClientMessageIdAcrossEnginePortAndPersistence() async throws {
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: false,
                    queuedInOutbox: false,
                    errorMessage: "ProxyCommand/SendUserCascadeMessage timed out"
                ),
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: true,
                    queuedInOutbox: false
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedupe-retry-id-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        for _ in 0..<50 where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        store.activeCascadeId = "demo-live-cid"
        store.activeRoute = .cascadeChat("demo-live-cid")
        store.composerDraftText = "retryable prompt"
        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        for _ in 0..<100 where store.lastFailedSendByCascadeId["demo-live-cid"] == nil {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let persistedFailed = await projection.loadFailedSends().first(where: { $0.cascadeId == "demo-live-cid" })
        let firstClientId = store.lastFailedSendByCascadeId["demo-live-cid"]?.clientMessageId
        XCTAssertNotNil(firstClientId)
        XCTAssertEqual(persistedFailed?.clientMessageId, firstClientId, "Failed send persistence must keep clientMessageId")

        store.retryLastFailedSend(for: "demo-live-cid")
        for _ in 0..<100 {
            let calls = await engine.sendCalls
            if calls.count >= 2 { break }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let calls = await engine.sendCalls
        XCTAssertEqual(calls.count, 2)
        XCTAssertEqual(calls[0].clientMessageId, firstClientId)
        XCTAssertEqual(calls[1].clientMessageId, firstClientId, "Manual retry must reuse the exact original clientMessageId")
    }

    @MainActor
    func testPersistedOutboxProbesViaKmpEngineAndMarksDispatchedOnlineAfterFailedRetry() async throws {
        let deliveredStep = CascadeStep(
            cascadeId: "demo-live-cid",
            stepIndex: 558,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "already landed prompt"
        )
        let engine = DedupeTestKmpEngineDouble(
            forcedRemoteSteps: [deliveredStep],
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: false,
                    queuedInOutbox: true,
                    errorMessage: "Transient disconnect during replay"
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("dedupe-kmp-probe-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)

        // 1. Persisted online-dispatched entry already landed at step 558 (> baseline 557) -> probed via kmpEngine & skipped
        let orphanedEntry = OutboxEntry(
            cascadeId: "demo-live-cid",
            kind: .userMessage,
            messageText: "already landed prompt",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            clientMessageId: "msg-stable-558",
            baselineMaxStepIndex: 557,
            wasDispatchedOnline: true
        )
        await projection.enqueueOutbox(orphanedEntry)

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)
        for _ in 0..<50 where store.isReplayingOutbox {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        await store.replayPendingOutbox()
        let callsAfterConfirmedSkip = await engine.sendCalls
        XCTAssertEqual(callsAfterConfirmedSkip.count, 0, "KMP-backed Swift outbox replay must probe server and skip already-delivered turns")
        let remainingAfterSkip = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterSkip.isEmpty, "Confirmed outbox entry must be removed from disk")

        // 2. Offline-queued entry (wasDispatchedOnline == false) fails on replay #1 -> marks wasDispatchedOnline = true.
        //    When server actually committed step 559 before replay #2, replay #2 probes server and skips duplicate send!
        let offlineEntry = OutboxEntry(
            cascadeId: "demo-live-cid",
            kind: .userMessage,
            messageText: "queued while offline",
            workspaceUri: "file:///Users/dev/sample-svc",
            isCloud: false,
            clientMessageId: "msg-stable-559",
            baselineMaxStepIndex: 558,
            wasDispatchedOnline: false
        )
        await projection.enqueueOutbox(offlineEntry)
        await store.replayPendingOutbox()

        let pendingAfterRetry1 = await projection.loadPendingOutbox()
        XCTAssertEqual(pendingAfterRetry1.count, 1)
        XCTAssertEqual(pendingAfterRetry1[0].wasDispatchedOnline, true, "Failed replay attempt must set wasDispatchedOnline=true")
        XCTAssertEqual(pendingAfterRetry1[0].clientMessageId, "msg-stable-559")
        let callsAfterRetry1 = await engine.sendCalls
        XCTAssertEqual(callsAfterRetry1.count, 1)
        XCTAssertEqual(callsAfterRetry1[0].clientMessageId, "msg-stable-559")

        await engine.setForcedRemoteSteps([
            deliveredStep,
            CascadeStep(
                cascadeId: "demo-live-cid",
                stepIndex: 559,
                type: .userInput,
                status: .done,
                createdAt: Date(),
                userInput: "queued while offline"
            )
        ])
        await store.replayPendingOutbox()

        let callsAfterRetry2 = await engine.sendCalls
        XCTAssertEqual(callsAfterRetry2.count, 1, "Retry #2 must probe server after wasDispatchedOnline flipped true and avoid duplicate send")
        let remainingAfterRetry2 = await projection.loadPendingOutbox()
        XCTAssertTrue(remainingAfterRetry2.isEmpty)
    }

    func testSwiftProtocolCompatibilityEngineDetectsAndFormatsExecutorBusyError() {
        let rawBody = "executor has not processed the previous input yet (error ID: 079af79c46f242b9a58ebbc852f1b9fb)"
        let error = AntigravityRPCError.httpError(statusCode: 500, body: rawBody)

        XCTAssertTrue(ProtocolCompatibilityEngine.isExecutorBusyResponse(body: rawBody))
        XCTAssertTrue(ProtocolCompatibilityEngine.isExecutorBusyError(error))

        let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
        XCTAssertEqual(
            formatted,
            "Previous message is still being processed. Wait a moment and tap Retry."
        )
        XCTAssertFalse(formatted.contains("HTTP 500"))
        XCTAssertFalse(formatted.contains("error ID"))
        XCTAssertTrue(ProtocolCompatibilityEngine.isAlreadyFormattedUserFacingMessage(formatted))
    }

    @MainActor
    func testKmpDeferredToFollowUpQueueRollsBackBubbleAndQueuesWithoutError() async throws {
        let engine = DedupeTestKmpEngineDouble(
            scriptedOutcomes: [
                KmpSendMessageResult(
                    resolvedCascadeId: "demo-live-cid",
                    dispatchedLive: false,
                    queuedInOutbox: false,
                    errorMessage: nil,
                    hostOfflineDetected: false,
                    deferredToFollowUpQueue: true
                )
            ]
        )
        let tempDir = FileManager.default.temporaryDirectory.appendingPathComponent("executor-busy-defer-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.isDeviceNetworkReachable = true
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-verify",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)

        let baselineStep = CascadeStep(
            cascadeId: "demo-live-cid",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "First prompt"
        )
        store.stepsByCascadeId["demo-live-cid"] = [baselineStep]
        store.activeCascadeId = "demo-live-cid"
        store.activeRoute = .cascadeChat("demo-live-cid")
        store.composerDraftText = "Follow up while busy"

        XCTAssertTrue(store.sendCurrentDraft(bypassStreamingQueue: true))

        for _ in 0..<100 where store.queuedMessages.isEmpty {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        XCTAssertEqual(store.queuedMessages.map(\.text), ["Follow up while busy"])
        XCTAssertNil(store.lastFailedSendByCascadeId["demo-live-cid"])
        XCTAssertNil(store.stepLoadErrorText)
        XCTAssertEqual(store.stepsByCascadeId["demo-live-cid"]?.count, 1)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == "demo-live-cid" })?.status, .inProgress)
    }

    @MainActor
    func testFlushNextQueuedMessageIfIdleSkipsWhenWaitingApprovalGateIsPending() {
        let store = AntigravitySessionStore.makeVerificationStore()
        let cid = "waiting-flush-guard-1"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: cid,
                title: "Waiting Guard",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .waiting,
                stepCount: 2,
                currentStepIndex: 2,
                totalSteps: 2,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Waiting",
                isPinned: false,
                isArchived: false,
                isUnread: false,
                modelLabel: "Gemini"
            ),
            at: 0
        )
        store.stepsByCascadeId[cid] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "First"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .runCommand,
                status: .waiting,
                requestedInteraction: RequestedInteraction(
                    kind: .askQuestion,
                    rawSummary: "Pick an option"
                )
            )
        ]
        store.activeCascadeId = cid
        store.enqueueFollowUpMessage("Do not flush while waiting")
        XCTAssertEqual(store.queuedMessages.count, 1)

        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(store.queuedMessages.count, 1, "Queued follow-up must not flush while a waiting gate is pending")
    }
}
