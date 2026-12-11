import Foundation
import XCTest
@testable import AntigravityData

private final class JetboxSnapshotMockURLProtocol: URLProtocol {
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

final class DrawerSyncAndCacheProtectionTests: XCTestCase {

    @MainActor
    func testPartialScopedRefreshWithoutAuthoritativeWorkspacesPreservesCachedProjectsAndPinnedSummaries() async {
        let hostId = "mac-drawer-cache-01"
        let hostName = "MacBook-Dev"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )
        let alphaWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            displayName: "AlphaApp",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let zeroConvWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
            displayName: "ZeroConvRepo",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let pinnedSummary = CascadeSummary(
            cascadeId: "cas-pinned-1",
            title: "Pinned release checklist",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
            relativeTimeLabel: "2h",
            statusSubtitle: "Done",
            isPinned: true,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true,
            hasAuthoritativeAnnotations: true
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-drawer-cache-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projects: [
                ProjectWorkspace(
                    id: "AlphaApp",
                    name: "AlphaApp",
                    pathDisplay: "/Users/dev/workspace/AlphaApp",
                    workspaceUri: "file:///Users/dev/workspace/AlphaApp",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                ),
                ProjectWorkspace(
                    id: "ZeroConvRepo",
                    name: "ZeroConvRepo",
                    pathDisplay: "/Users/dev/workspace/ZeroConvRepo",
                    workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                )
            ],
            workspaces: [alphaWs, zeroConvWs],
            selectedWorkspaceUri: "file:///Users/dev/workspace/AlphaApp",
            summaries: [pinnedSummary],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .allHosts

        let initialRevision = store.sidebarSnapshotRevision

        // Simulate a partial scoped refresh where GetWorkspaceInfos and GetAllCascadeTrajectories
        // both failed (empty authoritative sets), while Jetbox push snapshot delivered only 1 active chat.
        let partialLiveSummary = CascadeSummary(
            cascadeId: "cas-live-2",
            title: "Active chat",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .inProgress,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            relativeTimeLabel: "now",
            statusSubtitle: "Working",
            isPinned: false,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true
        )
        let partialResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [partialLiveSummary],
            relayInstances: [
                RelayInstanceInfo(uuid: hostId, name: hostName, version: "2.38.0", status: .connected)
            ],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: [hostName],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 42,
            authoritativeSummaryLocalHostUuids: [],
            authoritativeSummaryLocalHostNames: [],
            authoritativeWorkspaceLocalHostUuids: [],
            authoritativeWorkspaceLocalHostNames: []
        )

        await store.applyScopedHostRefreshResult(partialResult, for: .allHosts)

        let projectNames = Set(store.projects.filter { !$0.isNoProject }.map(\.name))
        XCTAssertEqual(projectNames, Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.workspaces.map(\.displayName)), Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), Set(["cas-pinned-1", "cas-live-2"]))
        XCTAssertTrue(store.summaries.first(where: { $0.cascadeId == "cas-pinned-1" })?.isPinned == true)
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, initialRevision)

        // In-place mutation (e.g. toggling pin on a non-first summary) must bump sidebarSnapshotRevision
        // so persistent drawer snapshot caches never stay stale.
        let beforePinRevision = store.sidebarSnapshotRevision
        store.summaries[1].isPinned.toggle()
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, beforePinRevision)
    }

    func testMultiFrameJetboxSnapshotRecoversAllPinnedConversationsAcrossRelayAndDirectHost() async throws {
        func makeUpdatesJSON(startIdx: Int, count: Int, pinnedCount: Int) -> Data {
            let entries = (0..<count).map { offset -> String in
                let idx = startIdx + offset
                let pinned = offset < pinnedCount
                return "\"conv-\(idx)\":{\"summary\":\"Task \(idx)\",\"status\":\"CASCADE_RUN_STATUS_IDLE\",\"stepCount\":4,\"lastModifiedTime\":\"2026-04-01T10:00:00Z\",\"annotations\":{\"pinned\":\(pinned),\"title\":\"Task \(idx)\"},\"workspaces\":[{\"workspaceFolderAbsoluteUri\":\"file:///Users/dev/sample-svc\"}]}"
            }.joined(separator: ",")
            return Data("{\"updates\":{\(entries)}}".utf8)
        }

        let partialGactJSON = Data(
            """
            {"trajectorySummaries":{"conv-0":{"summary":"Task 0","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":true,"title":"Task 0"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},"conv-1":{"summary":"Task 1","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":false,"title":"Task 1"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}
            """.utf8
        )
        let frame0 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 0, count: 100, pinnedCount: 10)).encode()
        let frame1 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 100, count: 100, pinnedCount: 8)).encode()
        let frame2 = ConnectEnvelopeFrame(payload: makeUpdatesJSON(startIdx: 200, count: 25, pinnedCount: 6)).encode()
        let endFrame = ConnectEnvelopeFrame(flags: .endStream, payload: Data("{}".utf8)).encode()
        let relayBoq = Data(
            """
            [["\(frame0.base64EncodedString())",[["content-type","application/connect+json"]]],["\(frame1.base64EncodedString())"],["\(frame2.base64EncodedString())"],["\(endFrame.base64EncodedString())"]]
            """.utf8
        )

        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var value = "ok"
            func get() -> String { lock.lock(); defer { lock.unlock() }; return value }
            func set(_ v: String) { lock.lock(); value = v; lock.unlock() }
        }
        let modeBox = ModeBox()
        let hostUuid = "inst-swift-pinned-multi"
        let validKey = "AI" + "zaSySWIFTPINNEDMULTI00000000000000000"

        JetboxSnapshotMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: "https://antigravity.google.com")!
            let path = url.path
            if path.hasSuffix("/ListInstances") {
                let body = Data("[[[\"\(hostUuid)\",[\"dev-workstation-alpha\",\"2.38.0\",true],1,[1740000000,0]]],5]".utf8)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, body)
            }
            if path.hasSuffix("/ProxyCommand") {
                let isTraj = (url.query?.contains("GetAllCascadeTrajectories") == true)
                    || (req.httpBody.flatMap { String(data: $0, encoding: .utf8) }?.contains("GetAllCascadeTrajectories") == true)
                let inner = isTraj ? partialGactJSON : Data("{\"workspaceInfos\":[{\"workspaceUri\":\"file:///Users/dev/sample-svc\"}]}".utf8)
                let body = Data("[\"\(inner.base64EncodedString())\",[[\"content-type\",\"application/json\"]]]".utf8)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, body)
            }
            if path.hasSuffix("/StreamProxyCommand") {
                switch modeBox.get() {
                case "ok":
                    return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json+protobuf"])!, relayBoq)
                case "transient503":
                    return (HTTPURLResponse(url: url, statusCode: 503, httpVersion: nil, headerFields: nil)!, Data("unavailable".utf8))
                default:
                    return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data("not_found".utf8))
                }
            }
            if path.hasSuffix("/GetWorkspaceInfos") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!, Data("{\"workspaceInfos\":[{\"workspaceUri\":\"file:///Users/dev/sample-svc\"}]}".utf8))
            }
            if path.hasSuffix("/GetAllCascadeTrajectories") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!, partialGactJSON)
            }
            if path.hasSuffix("/JetboxSubscribeToSummaries") {
                var combined = Data()
                combined.append(frame0)
                combined.append(frame1)
                combined.append(frame2)
                combined.append(endFrame)
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/connect+json"])!, combined)
            }
            return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { JetboxSnapshotMockURLProtocol.box.set(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [JetboxSnapshotMockURLProtocol.self]
        let session = URLSession(configuration: config)

        let relayClient = AntigravityRPCClient(
            baseURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            csrfToken: nil,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: validKey,
            urlSession: session
        )

        // 1. Full Cloud Relay sync collects ALL 3 frames (225 summaries, 24 pinned) & marks authoritative.
        let fullRelay = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(fullRelay.summaries.count, 225)
        XCTAssertEqual(fullRelay.summaries.filter(\.isPinned).count, 24)
        XCTAssertEqual(fullRelay.authoritativeSummaryInstanceUuids, Set([hostUuid]))

        // 2. Skipped Jetbox snapshot returns partial GACT without authorizing pruning.
        let skipped = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: false
        )
        XCTAssertEqual(skipped.summaries.count, 2)
        XCTAssertTrue(skipped.authoritativeSummaryInstanceUuids.isEmpty)

        // 3. Transient 503 on Jetbox does NOT authorize pruning.
        modeBox.set("transient503")
        let transientFail = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(transientFail.summaries.count, 2)
        XCTAssertTrue(transientFail.authoritativeSummaryInstanceUuids.isEmpty)

        // 4. Legacy 404 on Jetbox falls back to authoritative GACT.
        modeBox.set("unsupported404")
        let legacy = try await relayClient.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(legacy.summaries.count, 2)
        XCTAssertEqual(legacy.authoritativeSummaryInstanceUuids, Set([hostUuid]))

        // 5. Direct host also merges multi-frame Jetbox snapshot (225 summaries, 24 pinned).
        let directClient = AntigravityRPCClient(
            baseURL: URL(string: "http://127.0.0.1:41999")!,
            csrfToken: "test-csrf",
            resolvedInstanceUuid: "direct-mac-01",
            urlSession: session
        )
        let directSync = try await directClient.fetchFederatedWorkspacesAndSummaries(
            includeLocal: true,
            includeCloud: false,
            includeJetboxSnapshot: true
        )
        XCTAssertEqual(directSync.summaries.count, 225)
        XCTAssertEqual(directSync.summaries.filter(\.isPinned).count, 24)
        XCTAssertEqual(directSync.authoritativeSummaryInstanceUuids, Set(["direct-mac-01"]))
    }

    func testLightweightCloudPollWithNextPageTokenSetsHasMoreCloudPagesInLatestSync() async throws {
        func pbVarint(_ value: Int) -> Data {
            var out = Data()
            var n = value
            while n >= 0x80 {
                out.append(UInt8((n & 0x7F) | 0x80))
                n >>= 7
            }
            out.append(UInt8(n))
            return out
        }
        func pbBytes(field: Int, data: Data) -> Data {
            var out = pbVarint((field << 3) | 2)
            out.append(pbVarint(data.count))
            out.append(data)
            return out
        }
        func pbStr(field: Int, _ s: String) -> Data {
            pbBytes(field: field, data: Data(s.utf8))
        }

        var convMsg = Data()
        convMsg.append(pbStr(field: 1, "Recent cloud chat"))
        convMsg.append(pbStr(field: 4, "v1/default/jetski_remote_agents_3p_devbox/cloud-1"))
        var listResp = Data()
        listResp.append(pbBytes(field: 1, data: convMsg))
        listResp.append(pbStr(field: 2, "next-page-token-2"))

        JetboxSnapshotMockURLProtocol.box.set { req in
            let url = req.url ?? URL(string: "https://aicode.clients6.google.com")!
            if url.path.hasSuffix("/ListConversations") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!, listResp)
            }
            if url.path.hasSuffix("/ListProjects") {
                return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
            }
            return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data())
        }
        defer { JetboxSnapshotMockURLProtocol.box.set(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [JetboxSnapshotMockURLProtocol.self]
        let client = AntigravityRPCClient(
            baseURL: URL(string: "https://antigravity.google.com/r/offline-mac")!,
            csrfToken: nil,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            authUser: "0",
            relayApiKey: "AI" + "zaSySWIFTLIGHTWEIGHT00000000000000000",
            urlSession: URLSession(configuration: config)
        )

        let res = try await client.fetchFederatedWorkspacesAndSummaries(
            lightweightPoll: true,
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(res.cloudSucceeded)
        XCTAssertEqual(res.summaries.count, 1)
        let hasMore = await client.hasMoreCloudPagesInLatestSync()
        let hasPendingToken = await client.hasPendingCloudConversationsPage()
        XCTAssertTrue(hasMore, "lightweightPoll with nextPageToken must report hasMoreCloudPagesInLatestSync=true")
        XCTAssertFalse(hasPendingToken, "lightweightPoll must not clobber backfill pendingCloudNextPageToken")
    }
}
