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
}
