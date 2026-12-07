import XCTest
@testable import AntigravityData

final class SessionProjectionEngineTests: XCTestCase {
    func testBuildChatProjectionFencesStaleEpochsAndIncrementsRevision() async {
        let engine = SessionProjectionEngine()
        let cascadeId = "cas-proj-1"
        let steps: [CascadeStep] = (0..<12).map { idx in
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: idx,
                type: idx.isMultiple(of: 2) ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx.isMultiple(of: 2) ? "Prompt \(idx)" : nil,
                plannerResponse: idx.isMultiple(of: 2) ? nil : PlannerResponsePayload(response: "Reply \(idx)")
            )
        }

        let epoch1 = await engine.advanceEpoch(for: cascadeId)
        let epoch2 = await engine.advanceEpoch(for: cascadeId)
        XCTAssertGreaterThan(epoch2, epoch1)

        // A stale epoch must be rejected before publishing.
        let stale = await engine.buildChatProjection(cascadeId: cascadeId, steps: steps, epoch: epoch1)
        XCTAssertNil(stale)

        // Current epoch succeeds with canonicalized steps and display items.
        let first = await engine.buildChatProjection(cascadeId: cascadeId, steps: steps, epoch: epoch2)
        XCTAssertNotNil(first)
        XCTAssertEqual(first?.cascadeId, cascadeId)
        XCTAssertEqual(first?.epoch, epoch2)
        XCTAssertEqual(first?.displayItems.isEmpty, false)

        // Subsequent projection strictly increments revision.
        let second = await engine.buildChatProjection(cascadeId: cascadeId, steps: steps)
        XCTAssertNotNil(second)
        if let rev1 = first?.revision, let rev2 = second?.revision {
            XCTAssertGreaterThan(rev2, rev1)
        }
    }

    func testExtractEmbedResourcesDeduplicatesByNormalizedPath() {
        let cascadeId = "cas-embed-1"
        let steps = [
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 0,
                type: .codeAction,
                status: .done,
                codeAction: CodeActionPayload(
                    targetFileUri: "file:///workspace/demo.svg",
                    description: "create",
                    additions: 1,
                    deletions: 0,
                    fileContent: "<svg>v1</svg>"
                )
            ),
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 1,
                type: .viewFile,
                status: .done,
                viewFile: ViewFilePayload(
                    fileUri: "file:///workspace/demo.svg",
                    startLine: 1,
                    endLine: 1,
                    fileContent: "<svg>v2</svg>"
                )
            ),
        ]

        let embeds = SessionProjectionEngine.extractEmbedResources(from: steps)
        XCTAssertEqual(embeds.count, 1)
        XCTAssertEqual(embeds.first?.textContent, "<svg>v2</svg>")
    }

    func testFilterConversationsRespectsQueryAndLimit() async {
        let engine = SessionProjectionEngine()
        let summaries: [CascadeSummary] = (0..<25).map { idx in
            let title = idx == 17 ? "Fix Scroll Jank Pipeline" : "Routine Task \(idx)"
            let projectSlug = idx == 17 ? "PocketAntigravity" : "other-repo"
            return CascadeSummary(
                cascadeId: "cas-\(idx)",
                title: title,
                projectSlug: projectSlug,
                workspaceUri: "file:///workspace/\(projectSlug)",
                status: .done,
                stepCount: 4,
                updatedAt: Date(timeIntervalSince1970: Double(1_700_000_000 + idx)),
                statusSubtitle: "Done"
            )
        }

        let emptyProj = await engine.filterConversations(
            summaries: summaries,
            displayTitlesById: [:],
            query: "   "
        )
        XCTAssertEqual(emptyProj.matches.count, 12)

        let matchProj = await engine.filterConversations(
            summaries: summaries,
            displayTitlesById: [:],
            query: "jank"
        )
        XCTAssertGreaterThan(matchProj.epoch, emptyProj.epoch)
        XCTAssertEqual(matchProj.matches.map(\.cascadeId), ["cas-17"])
    }
}
