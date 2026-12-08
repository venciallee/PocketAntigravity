import XCTest
@testable import AntigravityData

/// Swift parity for KMP `DiffHunkGapTest` / `TurnDiffLoadFailureTest`.
final class DiffHunkGapAndLoadFailureTests: XCTestCase {

    func testFirstHunkHidesLinesAboveIt() {
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -18,9 +18,27 @@ Allow", previousHeader: nil), 17)
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -1,4 +1,6 @@", previousHeader: nil), 0)
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -0,0 +1,5 @@", previousHeader: nil), 0, "New file")
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -1,5 +0,0 @@", previousHeader: nil), 0, "Deleted file")
    }

    func testGapBetweenHunksUsesTheNewFileRanges() {
        XCTAssertEqual(
            FilePatchDiff.hiddenLineCountBeforeHunk("@@ -58,6 +76,9 @@ bucketFor", previousHeader: "@@ -18,9 +18,27 @@ Allow"),
            31
        )
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -10 +12 @@", previousHeader: "@@ -5,0 +6,2 @@"), 4)
        XCTAssertEqual(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -10,1 +8,1 @@", previousHeader: "@@ -5,2 +4,0 @@"), 3)
    }

    func testUnparseableOrOutOfOrderHunksFallBackToRawHeader() {
        XCTAssertNil(FilePatchDiff.hiddenLineCountBeforeHunk("@@ Allow", previousHeader: nil))
        XCTAssertNil(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -5,2 +5,2 @@", previousHeader: "not a header"))
        XCTAssertNil(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -5,2 +5,2 @@", previousHeader: "@@ -40,3 +40,3 @@"), "Out of order")
    }

    func testCountsAreKeyedByHunkLineId() {
        let lines = FilePatchDiff.parseUnifiedDiffLines([
            "@@ -18,3 +18,4 @@ Allow",
            " type bucket struct {",
            "+    mu sync.Mutex",
            " }",
            " ",
            "@@ -30,2 +31,2 @@",
            "-const ttl = 5",
            "+const ttl = cfg.TTL",
            "@@ broken",
        ])
        XCTAssertEqual(FilePatchDiff.hiddenLineCountsByHunkLineId(lines), [0: 17, 5: 9])
    }

    func testLoadFailureClassification() {
        let unsupported = "This host does not support Turn Diff"
        XCTAssertEqual(DiffLoadFailure.from(AntigravityRPCError.unauthorized("expired"), unsupportedMessage: unsupported).kind, .auth)
        XCTAssertEqual(
            DiffLoadFailure.from(AntigravityRPCError.httpError(statusCode: 403, body: "forbidden"), unsupportedMessage: unsupported).kind,
            .auth
        )
        let unimplemented = DiffLoadFailure.from(
            AntigravityRPCError.httpError(statusCode: 501, body: "not implemented"),
            unsupportedMessage: unsupported
        )
        XCTAssertEqual(unimplemented.kind, .unsupported)
        XCTAssertEqual(unimplemented.detail, unsupported)
        let timeout = DiffLoadFailure.from(URLError(.timedOut), unsupportedMessage: unsupported)
        XCTAssertEqual(timeout.kind, .other)
        XCTAssertFalse(timeout.detail.isEmpty)
    }

    func testBuildDiffLinesFromContentsProducesHunksAndCounts() {
        let original = (1...12).map { "line \($0)" }.joined(separator: "\n")
        let modified = (1...12).map { i -> String in
            if i == 2 { return "line 2 updated" }
            if i == 11 { return "line 11\nline 11.5 added" }
            return "line \(i)"
        }.joined(separator: "\n")

        let built = FilePatchDiff.buildDiffLinesFromContents(
            original: original,
            modified: modified,
            contextLines: 2
        )
        XCTAssertEqual(built.additions, 2)
        XCTAssertEqual(built.deletions, 1)
        XCTAssertEqual(built.statusLetter, .modified)
        XCTAssertTrue(built.firstHunkHeader.hasPrefix("@@ "))
        let hunks = built.lines.filter { $0.kind == .hunkHeader }
        XCTAssertEqual(hunks.count, 2)
        XCTAssertTrue(built.lines.contains { $0.kind == .deletion && $0.text == "line 2" })
        XCTAssertTrue(built.lines.contains { $0.kind == .addition && $0.text == "line 2 updated" })
        XCTAssertTrue(built.lines.contains { $0.kind == .addition && $0.text == "line 11.5 added" })

        let added = FilePatchDiff.buildDiffLinesFromContents(original: "", modified: "a\nb\n")
        XCTAssertEqual(added.statusLetter, .added)
        XCTAssertEqual(added.additions, 2)
        XCTAssertEqual(added.deletions, 0)

        let deleted = FilePatchDiff.buildDiffLinesFromContents(original: "x\ny\n", modified: "")
        XCTAssertEqual(deleted.statusLetter, .deleted)
        XCTAssertEqual(deleted.additions, 0)
        XCTAssertEqual(deleted.deletions, 2)
    }

    func testGetTurnDiffUsesGetTrajectoryFileDiffsAndFallsBackToUpstreamGetTurnDiffWithConversationId() async throws {
        defer { TurnDiffMockURLProtocol.storage.setHandler(nil) }

        let capturedMethods = LockedBox<[String]>([])
        let capturedBodies = LockedBox<[[String: Any]]>([])

        TurnDiffMockURLProtocol.storage.setHandler { request in
            let method = request.url?.lastPathComponent ?? ""
            capturedMethods.withLock { $0.append(method) }
            let rawBody = TurnDiffMockURLProtocol.readBody(from: request)
            let obj = (try? JSONSerialization.jsonObject(with: rawBody) as? [String: Any]) ?? [:]
            capturedBodies.withLock { $0.append(obj) }

            let url = request.url ?? URL(string: "http://127.0.0.1:9")!
            if method == "GetTrajectoryFileDiffs" {
                let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
                return (resp, Data(#"{"code":"unimplemented","message":"unknown method GetTrajectoryFileDiffs"}"#.utf8))
            }
            let payload = """
            {
              "fileDiffs": {
                "file:///Users/dev/workspace/sample-svc/Sources/Feature.swift": {
                  "additions": 2,
                  "deletions": 1,
                  "originalContents": "let a = 1\\n",
                  "modifiedContents": "let a = 2\\nlet b = 3\\n",
                  "isArtifactFile": false
                },
                "file:///Users/dev/brain/plan.md": {
                  "additions": 1,
                  "deletions": 0,
                  "originalContents": "",
                  "modifiedContents": "note\\n",
                  "isArtifactFile": true
                }
              },
              "totalAdditions": 2,
              "totalDeletions": 1
            }
            """
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
            return (resp, Data(payload.utf8))
        }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [TurnDiffMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "lan-dev",
            hostname: "dev-mac",
            version: "v2.38.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:9")!,
            certificateFingerprintSHA256: ""
        )
        let client = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: session
        )

        let diffs = try await client.getTurnDiff(cascadeId: "cas-ios-99", turnNumber: nil, compareMode: .turn)
        let methods = capturedMethods.withLock { $0 }
        let bodies = capturedBodies.withLock { $0 }
        XCTAssertEqual(methods, ["GetTrajectoryFileDiffs", "GetTurnDiff"])
        XCTAssertEqual(bodies[0]["conversationId"] as? String, "cas-ios-99")
        XCTAssertNil(bodies[0]["cascadeId"])
        XCTAssertEqual(bodies[1]["conversationId"] as? String, "cas-ios-99")
        XCTAssertNil(bodies[1]["cascadeId"])
        XCTAssertNil(bodies[1]["compareMode"])

        XCTAssertEqual(diffs.count, 1, "Artifact file should be excluded")
        XCTAssertEqual(diffs.first?.filePath, "file:///Users/dev/workspace/sample-svc/Sources/Feature.swift")
        XCTAssertEqual(diffs.first?.additions, 2)
        XCTAssertEqual(diffs.first?.deletions, 1)
        XCTAssertTrue(diffs.first?.lines.contains { $0.kind == .addition && $0.text == "let b = 3" } == true)
    }

    func testGetTurnDiffParsesUpstreamGetTrajectoryFileDiffsDirectly() async throws {
        defer { TurnDiffMockURLProtocol.storage.setHandler(nil) }

        let capturedMethods = LockedBox<[String]>([])
        TurnDiffMockURLProtocol.storage.setHandler { request in
            let method = request.url?.lastPathComponent ?? ""
            capturedMethods.withLock { $0.append(method) }
            let url = request.url ?? URL(string: "http://127.0.0.1:9")!
            let payload = """
            {
              "diffs": [
                {
                  "uri": "file:///Users/dev/workspace/sample-svc/Sources/View.swift",
                  "originalContent": "struct View {\\n    let a = 1\\n}\\n",
                  "modifiedContent": "struct View {\\n    let a = 2\\n}\\n",
                  "isArtifactFile": false,
                  "isKnowledgeFile": false,
                  "isNoop": false
                },
                {
                  "uri": "file:///Users/dev/workspace/sample-svc/Sources/Noop.swift",
                  "originalContent": "same",
                  "modifiedContent": "same",
                  "isNoop": true
                }
              ]
            }
            """
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
            return (resp, Data(payload.utf8))
        }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [TurnDiffMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "lan-dev",
            hostname: "dev-mac",
            version: "v2.38.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:9")!,
            certificateFingerprintSHA256: ""
        )
        let client = AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: session
        )

        let diffs = try await client.getTurnDiff(cascadeId: "cas-ios-100", turnNumber: nil, compareMode: .turn)
        XCTAssertEqual(capturedMethods.withLock { $0 }, ["GetTrajectoryFileDiffs"])
        XCTAssertEqual(diffs.count, 1)
        XCTAssertEqual(diffs.first?.additions, 1)
        XCTAssertEqual(diffs.first?.deletions, 1)
        XCTAssertTrue(diffs.first?.lines.contains { $0.kind == .addition && $0.text == "    let a = 2" } == true)
    }

    func testDirectOnePlatformGetTurnDiffProtobufRoundTrip() {
        let reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
            conversationId: "conv-cloud-ios-7",
            stepIndex: 5,
            statsOnly: false
        )
        XCTAssertTrue(String(decoding: reqBytes, as: UTF8.self).contains("conv-cloud-ios-7"))

        func encodeTag(_ fn: Int, _ wt: Int) -> Data {
            Data(ProtobufStepCodec.encodeVarint(UInt64((fn << 3) | wt)))
        }
        func encodeString(_ fn: Int, _ s: String) -> Data {
            let b = Data(s.utf8)
            var d = encodeTag(fn, 2)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(b.count)))
            d.append(b)
            return d
        }
        func encodeBytes(_ fn: Int, _ b: Data) -> Data {
            var d = encodeTag(fn, 2)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(b.count)))
            d.append(b)
            return d
        }
        func encodeInt(_ fn: Int, _ v: Int) -> Data {
            var d = encodeTag(fn, 0)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(v)))
            return d
        }

        var fileDiffData = Data()
        fileDiffData.append(encodeInt(1, 1))
        fileDiffData.append(encodeInt(2, 1))
        fileDiffData.append(encodeString(3, "before\n"))
        fileDiffData.append(encodeString(4, "after\n"))
        fileDiffData.append(encodeInt(5, 0))

        var entry = Data()
        entry.append(encodeString(1, "file:///Users/dev/workspace/sample-svc/main.swift"))
        entry.append(encodeBytes(2, fileDiffData))

        var resp = Data()
        resp.append(encodeBytes(1, entry))
        resp.append(encodeInt(2, 1))
        resp.append(encodeInt(3, 1))
        resp.append(encodeInt(5, 2))
        resp.append(encodeInt(6, 8))

        let decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(resp)
        XCTAssertEqual(decoded.totalAdditions, 1)
        XCTAssertEqual(decoded.totalDeletions, 1)
        XCTAssertEqual(decoded.turnStartIndex, 2)
        XCTAssertEqual(decoded.turnEndIndexExclusive, 8)
        XCTAssertEqual(decoded.fileDiffs.count, 1)
        XCTAssertEqual(decoded.fileDiffs.first?.uri, "file:///Users/dev/workspace/sample-svc/main.swift")
        XCTAssertEqual(decoded.fileDiffs.first?.originalContents, "before\n")
        XCTAssertEqual(decoded.fileDiffs.first?.modifiedContents, "after\n")
        XCTAssertEqual(decoded.fileDiffs.first?.isArtifactFile, false)
    }
}

private final class LockedBox<T>: @unchecked Sendable {
    private let lock = NSLock()
    private var value: T
    init(_ value: T) { self.value = value }
    func withLock<R>(_ body: (inout T) -> R) -> R {
        lock.lock()
        defer { lock.unlock() }
        return body(&value)
    }
}

private final class TurnDiffMockHandlerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
    func setHandler(_ handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        self.handler = handler
        lock.unlock()
    }
    func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class TurnDiffMockURLProtocol: URLProtocol {
    static let storage = TurnDiffMockHandlerBox()

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let read = stream.read(&buffer, maxLength: buffer.count)
            if read > 0 { data.append(buffer, count: read) } else { break }
        }
        return data
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.getHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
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
