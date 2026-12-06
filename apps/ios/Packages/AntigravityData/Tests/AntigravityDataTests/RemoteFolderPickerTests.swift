import XCTest
@testable import AntigravityData

final class RemoteFolderPickerTests: XCTestCase {

    private func makeMockSession(
        handler: @escaping @Sendable (URLRequest) throws -> (HTTPURLResponse, Data)
    ) -> URLSession {
        FolderPickerMockURLProtocol.storage.setHandler(handler)
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [FolderPickerMockURLProtocol.self]
        return URLSession(configuration: config)
    }

    override func tearDown() {
        FolderPickerMockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    func testPathUtilsNormalizesPosixWindowsAndEncodedUris() {
        XCTAssertEqual(RemoteFolderPathUtils.pathToFileUri("/Users/dev/my app"), "file:///Users/dev/my%20app")
        XCTAssertEqual(RemoteFolderPathUtils.fileUriToPath("file:///Users/dev/my%20app"), "/Users/dev/my app")

        XCTAssertEqual(RemoteFolderPathUtils.pathToFileUri("C:\\Users\\dev\\repo"), "file:///C:/Users/dev/repo")
        XCTAssertEqual(RemoteFolderPathUtils.fileUriToPath("file:///C:/Users/dev/repo"), "C:\\Users\\dev\\repo")

        XCTAssertEqual(RemoteFolderPathUtils.parentPath(of: "/Users/dev"), "/Users")
        XCTAssertEqual(RemoteFolderPathUtils.parentPath(of: "/Users"), "/")
        XCTAssertNil(RemoteFolderPathUtils.parentPath(of: "/"))
        XCTAssertEqual(RemoteFolderPathUtils.parentPath(of: "C:\\Users\\dev"), "C:\\Users")
        XCTAssertEqual(RemoteFolderPathUtils.parentPath(of: "C:\\Users"), "C:\\")
        XCTAssertNil(RemoteFolderPathUtils.parentPath(of: "C:\\"))

        XCTAssertEqual(RemoteFolderPathUtils.joinChildPath(parent: "/Users/dev", childName: "new-proj"), "/Users/dev/new-proj")
        XCTAssertEqual(RemoteFolderPathUtils.joinChildPath(parent: "/", childName: "new-proj"), "/new-proj")
        XCTAssertEqual(RemoteFolderPathUtils.joinChildPath(parent: "C:\\Users", childName: "new-proj"), "C:\\Users\\new-proj")

        XCTAssertNil(RemoteFolderPathUtils.validateFolderName("sample-svc"))
        XCTAssertNotNil(RemoteFolderPathUtils.validateFolderName(""))
        XCTAssertNotNil(RemoteFolderPathUtils.validateFolderName(".."))
        XCTAssertNotNil(RemoteFolderPathUtils.validateFolderName("a/b"))
        XCTAssertNotNil(RemoteFolderPathUtils.validateFolderName("a\\b"))

        let crumbs = RemoteFolderPathUtils.breadcrumbs(for: "/Users/dev/workspace")
        XCTAssertEqual(crumbs.map(\.label), ["/", "Users", "dev", "workspace"])
        XCTAssertEqual(crumbs.map(\.path), ["/", "/Users", "/Users/dev", "/Users/dev/workspace"])
    }

    func testHostCapabilityRegistryMapsDirectoryBrowserMethods() {
        XCTAssertEqual(HostCapability.capability(forMethod: "GetLocalUserInfo"), .remoteDirectoryBrowser)
        XCTAssertEqual(HostCapability.capability(forMethod: "ReadDir"), .remoteDirectoryBrowser)
        XCTAssertEqual(HostCapability.capability(forMethod: "StatUri"), .remoteDirectoryBrowser)
        XCTAssertEqual(HostCapability.capability(forMethod: "CreateDirectory"), .remoteDirectoryBrowser)
    }

    func testRemoteDirectoryBrowserRPCsAndUpstreamDesktopCreateProject() async throws {
        let session = makeMockSession { req in
            let method = req.url?.lastPathComponent ?? ""
            let bodyData = req.httpBody ?? Data()
            let json = (try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any]) ?? [:]
            let url = req.url ?? URL(string: "http://127.0.0.1:42100")!
            let okResponse = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!

            switch method {
            case "GetLocalUserInfo":
                return (okResponse, Data(#"{"username":"dev","homeDirUri":"file:///Users/dev","machineType":"darwin"}"#.utf8))
            case "ReadDir":
                let payload = #"""
                {
                  "entries": [
                    {"uri":"file:///Users/dev/.config","fileType":"FILE_TYPE_DIRECTORY"},
                    {"uri":"file:///Users/dev/README.md","fileType":"FILE_TYPE_FILE"},
                    {"uri":"file:///Users/dev/workspace","fileType":2},
                    {"uri":"file:///Users/dev/Desktop","fileType":"FILE_TYPE_DIRECTORY"}
                  ]
                }
                """#
                return (okResponse, Data(payload.utf8))
            case "StatUri":
                let uri = (json["uri"] as? String) ?? ""
                if uri.hasSuffix("/missing") {
                    let nf = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
                    return (nf, Data(#"{"code":"not_found","message":"no such file or directory"}"#.utf8))
                }
                return (okResponse, Data(#"{"fileType":"FILE_TYPE_DIRECTORY","normalizedUri":"\#(uri)"}"#.utf8))
            case "CreateDirectory":
                return (okResponse, Data("{}".utf8))
            case "CreateProject":
                XCTAssertEqual(json["backend"] as? String, "BACKEND_TYPE_LOCAL")
                return (okResponse, Data(#"{"project":{"id":"proj-local-99","name":"sample-svc"}}"#.utf8))
            default:
                let unimpl = HTTPURLResponse(url: url, statusCode: 501, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
                return (unimpl, Data(#"{"code":"unimplemented"}"#.utf8))
            }
        }

        let client = AntigravityRPCClient(
            baseURL: URL(string: "http://127.0.0.1:42100")!,
            urlSession: session
        )

        let home = try await client.fetchRemoteHomeDirectory()
        XCTAssertEqual(home, "/Users/dev")

        let entries = try await client.readRemoteDirectory(pathOrUri: "/Users/dev")
        XCTAssertEqual(entries.map(\.name), ["Desktop", "workspace", ".config"])
        XCTAssertFalse(entries[0].isHidden)
        XCTAssertTrue(entries[2].isHidden)

        let existing = try await client.resolveRemotePathStat(pathOrUri: "/Users/dev/workspace")
        XCTAssertTrue(existing.exists)
        XCTAssertTrue(existing.isDirectory)

        let missing = try await client.resolveRemotePathStat(pathOrUri: "/Users/dev/missing")
        XCTAssertFalse(missing.exists)
        XCTAssertFalse(missing.isDirectory)

        // Missing path 404 (`not_found`) must NOT negative-cache StatUri as unimplemented
        let existingAgain = try await client.resolveRemotePathStat(pathOrUri: "/Users/dev/workspace")
        XCTAssertTrue(existingAgain.exists)

        let createdDir = try await client.createRemoteDirectory(pathOrUri: "/Users/dev/workspace/new-app")
        XCTAssertEqual(createdDir, "/Users/dev/workspace/new-app")

        let createdProj = try await client.createProjectWorkspace(
            draft: NewProjectDraft(
                runsOn: .macBookPro,
                projectName: "sample-svc",
                targetHostId: "host-demo-1",
                targetHostName: "dev-workstation",
                localFolderPath: "/Users/dev/workspace/sample-svc"
            )
        )
        XCTAssertEqual(createdProj.id, "proj-local-99")
        XCTAssertEqual(createdProj.localProjectId, "proj-local-99")
        XCTAssertEqual(createdProj.workspaceUri, "file:///Users/dev/workspace/sample-svc")
    }

    @MainActor
    func testSessionStoreVerificationFolderBrowserCreatesAndListsDirectories() async throws {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let home = try await store.fetchRemoteHomeDirectory()
        XCTAssertEqual(home, "/Users/dev")

        let children = try await store.readRemoteDirectory(path: home)
        XCTAssertTrue(children.contains(where: { $0.name == "workspace" }))

        let created = try await store.createRemoteDirectory(path: "/Users/dev/workspace/mobile-app")
        XCTAssertEqual(created, "/Users/dev/workspace/mobile-app")

        let wsChildren = try await store.readRemoteDirectory(path: "/Users/dev/workspace")
        XCTAssertTrue(wsChildren.contains(where: { $0.name == "mobile-app" }))
    }
}

private final class FolderPickerMockHandlerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

    func setHandler(_ newHandler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        handler = newHandler
        lock.unlock()
    }

    func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class FolderPickerMockURLProtocol: URLProtocol {
    static let storage = FolderPickerMockHandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.getHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        var capturedRequest = request
        if capturedRequest.httpBody == nil, let stream = capturedRequest.httpBodyStream {
            stream.open()
            defer { stream.close() }
            var data = Data()
            var buffer = [UInt8](repeating: 0, count: 4096)
            while stream.hasBytesAvailable {
                let read = stream.read(&buffer, maxLength: buffer.count)
                if read > 0 { data.append(buffer, count: read) } else { break }
            }
            capturedRequest.httpBody = data
        }
        do {
            let (response, data) = try handler(capturedRequest)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}
