import XCTest
@testable import AntigravityData

@MainActor
final class HomeApprovalResolutionTests: XCTestCase {

    func testResolvesSingleApprovalAndDenialWithoutSwitchingActiveCascade() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = "cas-rate-limiter"

        guard let flakySummary = store.summaries.first(where: { $0.cascadeId == "cas-flaky-settlement" }) else {
            XCTFail("Expected cas-flaky-settlement in ESDD verification fixtures")
            return
        }
        XCTAssertFalse(store.isWaitingConversationQuestionOnly(flakySummary))
        XCTAssertNotNil(store.waitingApprovalPreview(for: flakySummary))

        let denied = await store.resolveWaitingApprovalForConversation("cas-flaky-settlement", allow: false)
        XCTAssertTrue(denied)
        XCTAssertEqual(store.activeCascadeId, "cas-rate-limiter")

        let updatedFlaky = store.summaries.first(where: { $0.cascadeId == "cas-flaky-settlement" })
        XCTAssertEqual(updatedFlaky?.status, .cancelled)
        XCTAssertNil(updatedFlaky?.pendingInteractionTitle)

        let approved = await store.resolveWaitingApprovalForConversation("cas-rate-limiter", allow: true)
        XCTAssertTrue(approved)

        let updatedRate = store.summaries.first(where: { $0.cascadeId == "cas-rate-limiter" })
        XCTAssertEqual(updatedRate?.status, .done)
        XCTAssertNil(updatedRate?.pendingInteractionTitle)
    }

    func testSkipsAskQuestionOnlyConversationOnDirectApprove() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        guard let auditSummary = store.summaries.first(where: { $0.cascadeId == "cas-audit-log-admin" }) else {
            XCTFail("Expected cas-audit-log-admin in ESDD verification fixtures")
            return
        }
        XCTAssertTrue(store.isWaitingConversationQuestionOnly(auditSummary))
        let resolved = await store.resolveWaitingApprovalForConversation("cas-audit-log-admin", allow: true)
        XCTAssertFalse(resolved)
    }
}
