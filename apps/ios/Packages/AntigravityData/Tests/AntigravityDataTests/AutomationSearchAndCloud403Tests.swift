import XCTest
@testable import AntigravityData

final class AutomationSearchAndCloud403Tests: XCTestCase {

    // MARK: - Protobuf Helpers

    private func pbVarint(_ field: Int, _ value: UInt64) -> Data {
        var out = Data()
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
        return out
    }

    private func pbLen(_ field: Int, _ payload: Data) -> Data {
        var out = Data()
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
        out.append(payload)
        return out
    }

    private func pbStr(_ field: Int, _ text: String) -> Data {
        pbLen(field, Data(text.utf8))
    }

    private func makeCloudConversationEntry(
        id: String,
        title: String,
        updatedEpochSec: UInt64,
        workspaceUri: String = ""
    ) -> Data {
        var ts = Data()
        ts.append(pbVarint(1, updatedEpochSec))
        var conv = Data()
        conv.append(pbStr(1, title))
        conv.append(pbVarint(2, 5))
        conv.append(pbLen(3, ts))
        conv.append(pbStr(4, id))
        conv.append(pbVarint(5, 1))
        if !workspaceUri.isEmpty {
            var ws = Data()
            ws.append(pbStr(1, workspaceUri))
            conv.append(pbLen(9, ws))
        }
        return conv
    }

    private func makeMockSession(
        handler: @escaping @Sendable (URLRequest) throws -> (HTTPURLResponse, Data)
    ) -> URLSession {
        Auto403MockURLProtocol.storage.setHandler(handler)
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [Auto403MockURLProtocol.self]
        return URLSession(configuration: config)
    }

    override func tearDown() {
        Auto403MockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    // MARK: - 1. Local Summary UUID Classification & Soft-Delete Filtering

    @MainActor
    func testLocalSummaryWithEmptyWorkspacesAndUuidProjectIdStaysLocalAndNeverLeaksUuid() {
        let localProjUuid = "11111111-2222-3333-4444-555555555555"
        let payload: JSONValue = .object([
            "summary": .string("Evening Hydration Reminder"),
            "stepCount": .int(4),
            "status": .string("CASCADE_RUN_STATUS_IDLE"),
            "projectId": .string(localProjUuid),
            "workspaces": .array([]),
        ])

        let decoded = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "local-auto-run-01",
            value: payload,
            forceCloud: false
        )

        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.isCloud, false, "Local Desktop summary without workspace URI must stay local")
        XCTAssertNil(decoded?.cloudProjectId, "Local Desktop project UUID must never leak into cloudProjectId")
        XCTAssertEqual(decoded?.localProjectId, localProjUuid)
        XCTAssertEqual(decoded?.workspaceUri, "", "Must not fabricate synthetic cloud://<uuid> URI for local summary")
        XCTAssertEqual(decoded?.projectSlug, "Recents", "Raw project UUID must not leak into projectSlug")
        XCTAssertEqual(decoded?.branchName, "")

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: relayHost, createInitialRPCClient: false)
        XCTAssertFalse(store.isSummaryCloudRuntime(decoded!))

        // Soft-deleted summaries (`deleted`, `isDeleted`, `is_deleted`) must be filtered out
        for key in ["deleted", "isDeleted", "is_deleted"] {
            let deletedPayload: JSONValue = .object([
                "summary": .string("Deleted Reminder"),
                "stepCount": .int(3),
                "status": .string("CASCADE_RUN_STATUS_IDLE"),
                key: .bool(true),
            ])
            XCTAssertNil(
                AntigravityRPCClient.decodeTrajectorySummaryEntry(
                    cascadeId: "deleted-\(key)",
                    value: deletedPayload,
                    forceCloud: false
                ),
                "Summary with \(key)=true must be hidden from search and lists"
            )
        }

        // Unmatched Direct OnePlatform ephemeral UUID workspace URI must fall back cleanly to Recents
        let listResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: "projects/demo-proj/locations/global/conversations/cid-ephemeral-1",
                title: "Cloud Reminder",
                updatedEpochSec: 1_740_000_500,
                workspaceUri: "file:///workspace/\(localProjUuid)"
            )
        )
        let page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        XCTAssertEqual(page.summaries.count, 1)
        XCTAssertEqual(page.summaries[0].projectSlug, "Recents")
        XCTAssertEqual(page.summaries[0].workspaceUri, "")
    }

    // MARK: - 2. Poisoned Local Cache Self-Healing & Local Project Resolution

    @MainActor
    func testPoisonedLocalShardSummarySelfHealsAndResolvesLocalProject() {
        let localProjUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        let poisoned = CascadeSummary(
            cascadeId: "local-poisoned-01",
            title: "Evening Hydration Reminder",
            projectSlug: localProjUuid,
            workspaceUri: "cloud://\(localProjUuid)",
            branchName: "",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            isCloud: true,
            cloudProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01",
            originHostName: "dev-mac"
        )

        let healed = AntigravitySessionStore.healCachedLocalShardSummary(
            poisoned,
            knownCloudProjectIds: ["real-cloud-proj-01"]
        )
        XCTAssertFalse(healed.isCloud)
        XCTAssertNil(healed.cloudProjectId)
        XCTAssertEqual(healed.localProjectId, localProjUuid)
        XCTAssertEqual(healed.workspaceUri, "")
        XCTAssertEqual(healed.projectSlug, "Recents")

        let freshLocal = CascadeSummary(
            cascadeId: "local-poisoned-01",
            title: "Evening Hydration Reminder",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            isCloud: false,
            localProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01",
            originHostName: "dev-mac"
        )
        XCTAssertTrue(
            AntigravitySessionStore.isMisclassifiedLocalSummary(poisoned, comparedTo: freshLocal),
            "Poisoned cached summary must not re-poison fresh local summary on merge"
        )

        // When a local project matches `localProjectId`, reconcileLiveProjects resolves its display name & URI
        var summariesToReconcile = [healed]
        let existingLocalProj = ProjectWorkspace(
            id: "sample-svc",
            name: "sample-svc",
            pathDisplay: "/Users/dev/sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            runtime: .macBookPro,
            hostName: "dev-mac",
            activeBranch: "main",
            localProjectId: localProjUuid,
            originInstanceUuid: "mac-dev-01"
        )
        let reconciledProjects = AntigravitySessionStore.reconcileLiveProjects(
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/sample-svc",
                    displayName: "sample-svc",
                    activeBranch: "main",
                    isCloud: false,
                    localProjectId: localProjUuid,
                    originInstanceUuid: "mac-dev-01",
                    originHostName: "dev-mac"
                )
            ],
            summaries: &summariesToReconcile,
            existingProjects: [existingLocalProj],
            hostName: "dev-mac",
            cloudProjects: []
        )
        XCTAssertEqual(summariesToReconcile[0].projectSlug, "sample-svc")
        XCTAssertEqual(summariesToReconcile[0].workspaceUri, "file:///Users/dev/sample-svc")
        XCTAssertFalse(reconciledProjects.contains(where: { $0.name == localProjUuid }))
    }

    // MARK: - 3. Resource-Level Cloud 403 Never Triggers Global Sign-Out (While 401 Still Does)

    @MainActor
    func testCloudGetConversation403DoesNotKickOutSessionWhile401StillTriggersReauth() async throws {
        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var statusCode: Int = 403
            func set(_ code: Int) { lock.lock(); statusCode = code; lock.unlock() }
            func get() -> Int { lock.lock(); defer { lock.unlock() }; return statusCode }
        }
        let modeBox = ModeBox()
        let cloudCid = "projects/demo-proj/locations/global/conversations/cid-deleted-403"
        let validListResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: "projects/demo-proj/locations/global/conversations/cid-healthy-1",
                title: "Healthy Cloud Chat",
                updatedEpochSec: 1_740_000_500
            )
        )
        let pb403Status = pbVarint(1, 7) + pbStr(2, "The caller does not have permission")
        let pb401Status = pbVarint(1, 16) + pbStr(2, "Request had invalid authentication credentials.")

        let session = makeMockSession { req in
            let url = req.url!
            let path = url.path
            let okHeaders = ["Content-Type": "application/x-protobuf"]
            if url.host == "aicode.clients6.google.com" {
                let method = path.split(separator: "/").last.map(String.init) ?? ""
                switch method {
                case "ListConversations":
                    let ok = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (ok, validListResp)
                case "GetConversation", "SendUserCascadeMessage":
                    let code = modeBox.get()
                    let resp = HTTPURLResponse(url: url, statusCode: code, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (resp, code == 401 ? pb401Status : pb403Status)
                default:
                    let ok = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: okHeaders)!
                    return (ok, Data())
                }
            }
            let offline = HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (offline, Data())
        }

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setDirectCloudRetryBaseDelayMs(0)

        // Part A: Even BEFORE session verification (cold launch cache tap), GetConversation 403 throws HttpError(403), NOT Unauthorized
        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, isCloud: true)
            XCTFail("Expected HTTP 403 error on GetConversation")
        } catch let AntigravityRPCError.httpError(statusCode, body) {
            XCTAssertEqual(statusCode, 403)
            let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
                AntigravityRPCError.httpError(statusCode: statusCode, body: body)
            )
            XCTAssertTrue(formatted.contains("no longer accessible"), "Expected user-friendly 403 message, got: \(formatted)")
            XCTAssertFalse(formatted.hasPrefix("HTTP 403:"), "Should not double-prefix already formatted 403 message")
            XCTAssertFalse(formatted.contains("Unauthorized"), "Must not label resource 403 as Unauthorized")
        }

        // Part B: Verify AntigravitySessionStore does NOT trigger global reauth / cookie wipe / sign-in sheet on 403
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: [
                CascadeSummary(
                    cascadeId: cloudCid,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Recents",
                    workspaceUri: "",
                    branchName: "",
                    status: .done,
                    stepCount: 4,
                    updatedAt: Date(),
                    isCloud: true,
                    originHostName: "Antigravity"
                )
            ],
            activeCascadeId: cloudCid,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.shouldClearCookiesOnNextCloudReauth = false
        store.isPresentingCloudReauthSheet = false
        store.rpcClient = client

        store.syncStepsForCascade(cloudCid, forceRefresh: true)
        for _ in 0..<80 {
            if store.stepLoadErrorText != nil { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertNotNil(store.stepLoadErrorText, "Error card should explain the inaccessible conversation")
        XCTAssertFalse(store.isCloudReauthRequired, "Resource-level 403 must NEVER set isCloudReauthRequired")
        XCTAssertFalse(store.shouldClearCookiesOnNextCloudReauth, "Resource-level 403 must NEVER clear cookies")
        XCTAssertFalse(store.isPresentingCloudReauthSheet, "Resource-level 403 must NEVER present re-login sheet")

        // Part C: Once Direct Cloud session is verified via ListConversations, SendUserCascadeMessage 403 also throws HttpError(403)
        let fed = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(fed.cloudSucceeded)
        do {
            try await client.sendUserCascadeMessage(
                cascadeId: cloudCid,
                message: "Ping deleted chat",
                modelId: "MODEL_PLACEHOLDER_M37",
                isCloud: true
            )
            XCTFail("Expected HTTP 403 on verified-session SendUserCascadeMessage")
        } catch let AntigravityRPCError.httpError(statusCode, _) {
            XCTAssertEqual(statusCode, 403)
        }

        // Part D: Genuine HTTP 401 UNAUTHENTICATED still throws .unauthorized and sets isCloudReauthRequired
        modeBox.set(401)
        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, isCloud: true)
            XCTFail("Expected Unauthorized on HTTP 401")
        } catch AntigravityRPCError.unauthorized {
            // Expected
        }
        store.stepLoadErrorText = nil
        store.syncStepsForCascade(cloudCid, forceRefresh: true)
        for _ in 0..<80 {
            if store.isCloudReauthRequired { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertTrue(store.isCloudReauthRequired, "Genuine HTTP 401 MUST still trigger reauth")
        XCTAssertFalse(
            store.shouldClearCookiesOnNextCloudReauth,
            "Reauth must preserve accounts.google.com SSO cookies for headless renewal / 1-tap sign-in"
        )
    }

    // MARK: - 4. iOS Cloud Eviction Respects `hasMoreCloudPages` (Not Hardcoded >= 20)

    @MainActor
    func testCloudEvictionDeletesStaleEntryWhenHasMoreCloudPagesIsFalseEvenAbove20Summaries() async throws {
        let baseTs: TimeInterval = 1_740_000_000
        let deletedOldId = "cloud-deleted-old-00"
        let pageTwoOldId = "cloud-page2-old-00"
        let active24: [CascadeSummary] = (1...24).map { idx in
            CascadeSummary(
                cascadeId: "cloud-active-\(idx)",
                title: "Cloud Chat \(idx)",
                projectSlug: "Recents",
                workspaceUri: "",
                branchName: "",
                status: .done,
                stepCount: 3,
                updatedAt: Date(timeIntervalSince1970: baseTs + Double(idx * 60)),
                isCloud: true,
                originHostName: "Antigravity"
            )
        }
        let deletedOld = CascadeSummary(
            cascadeId: deletedOldId,
            title: "Deleted Reminder",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: baseTs - 600),
            isCloud: true,
            originHostName: "Antigravity"
        )

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: active24 + [deletedOld],
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true

        // 1. Handshake returns 24 Cloud summaries with hasMoreCloudPages = false -> deletedOldId MUST be evicted!
        let dummyClient = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid"
        )
        store.applyVerifiedLiveConnection(
            host: relayHost,
            client: dummyClient,
            handshake: BackendHandshakeResult(
                latencyMs: 12,
                workspaces: [],
                summaries: active24,
                isSelectedHostOnline: true,
                isCloudReachable: true,
                initialSyncCompleted: true,
                hasMoreCloudPages: false
            )
        )
        XCTAssertFalse(
            store.summaries.contains(where: { $0.cascadeId == deletedOldId }),
            "Deleted Cloud summary must be evicted when hasMoreCloudPages=false even with >=20 returned summaries"
        )

        // 2. When hasMoreCloudPages = true, an older page-2 cached Cloud summary MUST be preserved until backfill finishes
        let pageTwoOld = CascadeSummary(
            cascadeId: pageTwoOldId,
            title: "Older Page 2 Chat",
            projectSlug: "Recents",
            workspaceUri: "",
            branchName: "",
            status: .done,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: baseTs - 900),
            isCloud: true,
            originHostName: "Antigravity"
        )
        store.summaries = active24 + [pageTwoOld]
        store.applyVerifiedLiveConnection(
            host: relayHost,
            client: dummyClient,
            handshake: BackendHandshakeResult(
                latencyMs: 12,
                workspaces: [],
                summaries: active24,
                isSelectedHostOnline: true,
                isCloudReachable: true,
                initialSyncCompleted: true,
                hasMoreCloudPages: true
            )
        )
        XCTAssertTrue(
            store.summaries.contains(where: { $0.cascadeId == pageTwoOldId }),
            "Older cached Cloud summary must be preserved when hasMoreCloudPages=true"
        )
    }

    // MARK: - 5. Delete Cloud Trigger Automation Evicts Linked Conversation & Refreshes

    @MainActor
    func testDeleteCloudTriggerAutomationEvictsStaleLinkedConversationAndRefreshes() async throws {
        final class Tracker: @unchecked Sendable {
            private let lock = NSLock()
            private var deleted = false
            private var listConvsAfterDelete = 0
            func markDeleted() { lock.lock(); deleted = true; lock.unlock() }
            func isDeleted() -> Bool { lock.lock(); defer { lock.unlock() }; return deleted }
            func recordListConvs() { lock.lock(); if deleted { listConvsAfterDelete += 1 }; lock.unlock() }
            func listConvsCountAfterDelete() -> Int { lock.lock(); defer { lock.unlock() }; return listConvsAfterDelete }
        }
        let tracker = Tracker()
        let triggerId = "projects/demo-proj/locations/global/triggers/trig-water"
        let qualifiedCid = "projects/demo-proj/locations/global/conversations/cid-water-01"
        let bareCid = "cid-water-01"
        let survivorCid = "projects/demo-proj/locations/global/conversations/cid-keep-02"
        let survivorListResp = pbLen(
            1,
            makeCloudConversationEntry(
                id: survivorCid,
                title: "Active Project Chat",
                updatedEpochSec: 1_740_000_800
            )
        )

        let session = makeMockSession { req in
            let url = req.url!
            let method = url.path.split(separator: "/").last.map(String.init) ?? ""
            let ok = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/x-protobuf"]
            )!
            if url.host == "aicode.clients6.google.com" {
                switch method {
                case "DeleteTrigger":
                    tracker.markDeleted()
                    return (ok, Data())
                case "ListTriggers":
                    return (ok, Data())
                case "ListConversations":
                    tracker.recordListConvs()
                    return (ok, survivorListResp)
                default:
                    return (ok, Data())
                }
            }
            let offline = HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (offline, Data())
        }

        let relayHost = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        let store = AntigravitySessionStore(
            activeHost: relayHost,
            summaries: [
                CascadeSummary(
                    cascadeId: bareCid,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Recents",
                    workspaceUri: "",
                    branchName: "",
                    status: .done,
                    stepCount: 3,
                    updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
                    isCloud: true,
                    originHostName: "Antigravity"
                )
            ],
            automations: [
                AutomationItem(
                    id: triggerId,
                    title: "Evening Hydration Reminder",
                    projectSlug: "Antigravity Cloud",
                    scheduleSummary: "Every day at 20:00",
                    section: .scheduled,
                    nextRunText: "Today 20:00",
                    lastRunText: "Yesterday",
                    lastRunCascadeId: qualifiedCid,
                    originInstanceUuid: "cloud:aicode"
                )
            ],
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.rpcClient = client

        store.deleteAutomation(triggerId)
        for _ in 0..<80 {
            if tracker.listConvsCountAfterDelete() > 0 && store.summaries.contains(where: { $0.cascadeId == survivorCid }) {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertTrue(tracker.isDeleted(), "DeleteTrigger RPC must be invoked")
        XCTAssertGreaterThan(tracker.listConvsCountAfterDelete(), 0, "Conversation summaries must refresh after deleteAutomation")
        XCTAssertFalse(store.automations.contains(where: { $0.id == triggerId }))
        XCTAssertFalse(
            store.summaries.contains(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, qualifiedCid) }),
            "Deleted Cloud Trigger's stale linked conversation must be evicted from summaries/search"
        )
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == survivorCid }))
    }

    // MARK: - 6. Local GetSidecars Failure Must Never Wipe Automations When Cloud Triggers Are Empty

    @MainActor
    func testListAutomationsPropagatesLocalGetSidecarsFailureWhenCloudTriggersEmptyAndPreservesCache() async throws {
        final class Tracker: @unchecked Sendable {
            private let lock = NSLock()
            private var manageCalls = 0
            private var getSidecarsCalls = 0
            private var listTriggersCalls = 0
            func recordManage() { lock.lock(); manageCalls += 1; lock.unlock() }
            func recordGetSidecars() { lock.lock(); getSidecarsCalls += 1; lock.unlock() }
            func recordListTriggers() { lock.lock(); listTriggersCalls += 1; lock.unlock() }
            func snapshot() -> (manage: Int, getSidecars: Int, listTriggers: Int) {
                lock.lock(); defer { lock.unlock() }
                return (manageCalls, getSidecarsCalls, listTriggersCalls)
            }
        }
        let tracker = Tracker()
        let instanceUuid = "11111111-2222-4333-8444-555555555555"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData: Data = {
                if let body = req.httpBody, !body.isEmpty { return body }
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let read = stream.read(&buf, maxLength: buf.count)
                    if read <= 0 { break }
                    out.append(buf, count: read)
                }
                return out
            }()
            let bodyText = String(data: bodyData, encoding: .utf8) ?? ""
            if path.hasSuffix("/ListTriggers") {
                tracker.recordListTriggers()
                return (
                    HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                    Data()
                )
            }
            if path.hasSuffix("/ProxyCommand") {
                if bodyText.contains("ManageSidecar") {
                    tracker.recordManage()
                    let okPayload = Data("{}".utf8).base64EncodedString()
                    let jspb = "[\"\(okPayload)\",[[\"content-type\",\"application/json\"]]]"
                    return (
                        HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!,
                        Data(jspb.utf8)
                    )
                }
                if bodyText.contains("GetSidecars") {
                    tracker.recordGetSidecars()
                    return (
                        HTTPURLResponse(url: req.url!, statusCode: 500, httpVersion: nil, headerFields: ["Content-Type": "text/plain"])!,
                        Data("internal server error".utf8)
                    )
                }
                let okPayload = Data("{}".utf8).base64EncodedString()
                let jspb = "[\"\(okPayload)\",[[\"content-type\",\"application/json\"]]]"
                return (
                    HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!,
                    Data(jspb.utf8)
                )
            }
            return (
                HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!,
                Data("{}".utf8)
            )
        }

        let relayHost = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.seedRelayState(
            resolvedInstanceUuid: instanceUuid,
            authUser: "0",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            relayInstances: [
                RelayInstanceInfo(uuid: instanceUuid, name: "demo-mac", version: "2.36.0", status: .connected)
            ]
        )

        // 1. Direct listAutomations() must throw local GetSidecars error even when ListTriggers returns 200 empty.
        do {
            _ = try await client.listAutomations(includeAllOnlineLocalHosts: true)
            XCTFail("Expected listAutomations to propagate local GetSidecars 500 instead of returning empty []")
        } catch {
            // Expected
        }

        // 2. Resuming a paused automation when follow-up GetSidecars fails must preserve all 3 automations.
        let initialItems = [
            AutomationItem(
                id: "auto-morning-1",
                title: "Morning Brief",
                projectSlug: "sample-svc",
                scheduleSummary: "sample-svc · Daily at 09:00 · Flash",
                section: .scheduled,
                nextRunText: "Tomorrow, 09:00",
                lastRunText: "Succeeded · 12h ago",
                cronExpression: "0 9 * * *",
                isEnabled: true,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            ),
            AutomationItem(
                id: "auto-review-2",
                title: "Evening Bug Review",
                projectSlug: "sample-svc",
                scheduleSummary: "sample-svc · Daily at 21:00 · Flash",
                section: .scheduled,
                nextRunText: "Tomorrow, 21:00",
                lastRunText: "Succeeded · 1d ago",
                cronExpression: "0 21 * * *",
                isEnabled: true,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            ),
            AutomationItem(
                id: "auto-hydration-3",
                title: "Evening Hydration Reminder",
                projectSlug: "This Computer",
                scheduleSummary: "This Computer · Daily at 21:00 · Flash",
                section: .paused,
                nextRunText: "Paused",
                lastRunText: "Paused",
                cronExpression: "0 21 * * *",
                isEnabled: false,
                isScheduleBuiltin: true,
                originInstanceUuid: instanceUuid
            )
        ]

        let store = AntigravitySessionStore(
            activeHost: relayHost,
            automations: initialItems,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.rpcClient = client

        store.resumeAutomation("auto-hydration-3")
        for _ in 0..<80 {
            let snap = tracker.snapshot()
            if snap.manage >= 1 && snap.getSidecars >= 2 {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        let snap = tracker.snapshot()
        XCTAssertEqual(snap.manage, 1, "ManageSidecar ENABLE must be invoked")
        XCTAssertGreaterThanOrEqual(snap.listTriggers, 2, "ListTriggers succeeded with empty cloud list")
        XCTAssertEqual(store.automations.count, 3, "Failed follow-up GetSidecars must never wipe existing automations")
        XCTAssertEqual(
            store.automations.first(where: { $0.id == "auto-hydration-3" })?.section,
            .scheduled,
            "Resumed automation must remain scheduled when silent follow-up refresh fails"
        )
    }

    func testMalformedSlashCronFieldDoesNotCrashNextFireDescription() {
        XCTAssertNil(AutomationScheduleCodec.nextFireDate(from: "/ 21 * * *"))
        XCTAssertFalse(AutomationScheduleCodec.nextFireDescription(from: "/ 21 * * *").isEmpty)
    }
}

private final class Auto403MockURLProtocol: URLProtocol {
    final class Box: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
        func setHandler(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock(); handler = h; lock.unlock()
        }
        func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock(); defer { lock.unlock() }; return handler
        }
    }

    static let storage = Box()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.getHandler() else {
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
}
