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

    @MainActor
    private func makeLiveTestStore() -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "test-host-1",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/test-host-1")!,
            isOnline: true
        )
        return AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
    }

    @MainActor
    func testLargeHistoryLiveSendKeepsDisplayItemsNonEmptyAndMonotonicRevision() async {
        let store = makeLiveTestStore()
        let cid = "cas-large-live-send"
        let steps: [CascadeStep] = (0..<50).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx.isMultiple(of: 2) ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx.isMultiple(of: 2) ? "Prompt \(idx)" : nil,
                plannerResponse: idx.isMultiple(of: 2) ? nil : PlannerResponsePayload(response: "Reply \(idx)")
            )
        }
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isNetworkingSuspended = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Large History Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .done,
                stepCount: steps.count,
                updatedAt: Date(),
                statusSubtitle: "Done"
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = steps
        store.displayItemsCacheByCascadeId[cid] = CascadeDisplayItem.buildDisplayItems(from: steps)
        // Start with a high revision (> SessionProjectionEngine's initial counter) to verify monotonicity.
        store.displayItemsRevisionByCascadeId[cid] = 10
        store.isAutoScrollPinnedToBottom = false

        let initialNonce = store.userScrollToBottomNonce
        let initialRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        store.composerDraftText = "Follow-up prompt on large history"

        let sent = store.sendCurrentDraft()
        XCTAssertTrue(sent)

        // Frame 0 invariant: displayItems never flashes empty and already ends with the optimistic user step.
        let immediateItems = store.displayItems
        XCTAssertFalse(immediateItems.isEmpty)
        if case .single(let lastStep) = immediateItems.last {
            XCTAssertEqual(lastStep.type, .userInput)
            XCTAssertEqual(lastStep.userInput, "Follow-up prompt on large history")
        } else {
            XCTFail("Expected trailing optimistic .single(userStep), got \(String(describing: immediateItems.last))")
        }
        XCTAssertTrue(store.isAutoScrollPinnedToBottom)
        XCTAssertEqual(store.userScrollToBottomNonce, initialNonce + 1)

        let syncRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        XCTAssertGreaterThan(syncRevision, initialRevision)

        // Wait for the off-main projection scheduled by stepsByCascadeId.didSet to publish.
        await store.activeDisplayProjectionTasks[cid]?.value

        let postProjectionItems = store.displayItems
        XCTAssertFalse(postProjectionItems.isEmpty)
        if case .single(let lastStep) = postProjectionItems.last {
            XCTAssertEqual(lastStep.type, .userInput)
            XCTAssertEqual(lastStep.userInput, "Follow-up prompt on large history")
        } else {
            XCTFail("Expected trailing user step after off-main projection")
        }
        let postProjectionRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        XCTAssertGreaterThan(postProjectionRevision, syncRevision)
    }

    @MainActor
    func testLargeHistoryApplyKmpLiveChatUpdateKeepsDisplayItemsNonEmptyWhileReprojecting() async {
        let store = makeLiveTestStore()
        let cid = "cas-large-live-stream"
        let baseSteps: [CascadeStep] = (0..<50).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx.isMultiple(of: 2) ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx.isMultiple(of: 2) ? "Prompt \(idx)" : nil,
                plannerResponse: idx.isMultiple(of: 2) ? nil : PlannerResponsePayload(response: "Reply \(idx)")
            )
        }
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isNetworkingSuspended = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Large Stream Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .inProgress,
                stepCount: baseSteps.count,
                updatedAt: Date(),
                statusSubtitle: "Running"
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = baseSteps
        store.displayItemsCacheByCascadeId[cid] = CascadeDisplayItem.buildDisplayItems(from: baseSteps)
        store.displayItemsRevisionByCascadeId[cid] = 5

        let initialRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        let streamingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 50,
            type: .plannerResponse,
            status: .inProgress,
            plannerResponse: PlannerResponsePayload(response: "Streaming chunk...")
        )
        let updatedSteps = baseSteps + [streamingStep]

        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: updatedSteps,
                totalLength: updatedSteps.count,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false
            )
        )

        // Synchronously while off-main projection is running, displayItems must remain non-empty.
        XCTAssertFalse(store.displayItems.isEmpty)
        let syncRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        XCTAssertGreaterThan(syncRevision, initialRevision)

        await store.activeDisplayProjectionTasks[cid]?.value

        let finalItems = store.displayItems
        XCTAssertFalse(finalItems.isEmpty)
        if case .single(let lastStep) = finalItems.last {
            XCTAssertEqual(lastStep.stepIndex, 50)
            XCTAssertEqual(lastStep.plannerResponse?.response, "Streaming chunk...")
        } else {
            XCTFail("Expected trailing streaming plannerResponse after reprojection")
        }
        let finalRevision = store.displayItemsRevisionByCascadeId[cid] ?? 0
        XCTAssertGreaterThan(finalRevision, syncRevision)
    }

    @MainActor
    func testLiveMidTurnWhenIdleQueueSendRepinsAutoScrollAndBumpsNonce() {
        let store = makeLiveTestStore()
        let cid = "cas-mid-turn-when-idle"
        let steps = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Start task"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .inProgress,
                plannerResponse: PlannerResponsePayload(response: "Working...")
            ),
        ]
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isNetworkingSuspended = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Mid-turn Queue Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .inProgress,
                stepCount: steps.count,
                updatedAt: Date(),
                statusSubtitle: "Running"
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = steps
        store.appearancePreferences.queuedMessageDeliveryStrategy = .whenIdle
        store.isAutoScrollPinnedToBottom = false

        let initialNonce = store.userScrollToBottomNonce
        store.composerDraftText = "Queue this while scrolled up"

        let sent = store.sendCurrentDraft()
        XCTAssertTrue(sent)
        XCTAssertTrue(store.isAutoScrollPinnedToBottom)
        XCTAssertEqual(store.userScrollToBottomNonce, initialNonce + 1)
        XCTAssertTrue(store.composerDraftText.isEmpty)
    }
}
