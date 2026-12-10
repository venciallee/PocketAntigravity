import Foundation
import XCTest
@testable import AntigravityData

final class ChatTailFirstSyncPerformanceTests: XCTestCase {

    private actor DeltaRecordingKmpEngine: AntigravityKmpEnginePort {
        nonisolated let engineName: String = "DeltaRecordingKmpEngine"
        var deltaRequests: [(cascadeId: String, startIndex: Int, knownStepCount: Int)] = []
        var forceSyncRequests: [String] = []
        var syncRequests: [String] = []
        var deltaStepsToReturn: [CascadeStep] = []
        var fullStepsToReturn: [CascadeStep] = []

        func configure(delta: [CascadeStep], full: [CascadeStep]) {
            deltaStepsToReturn = delta
            fullStepsToReturn = full
        }

        func connectDirectLan(
            endpointURLString: String,
            csrfToken: String,
            certSHA256: String?,
            hostName: String,
            isRestoringSavedSession: Bool
        ) async throws -> BackendHandshakeResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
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
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func refreshWorkspacesAndSummaries(
            hostScope: AgentsHostFilterScope,
            skipRelayListRefresh: Bool
        ) async throws -> KmpFederatedSyncResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func resolveWaitingInteraction(
            step: CascadeStep,
            decision: InteractionDecision,
            workspaceUri: String?,
            instanceUuidOverride: String?
        ) async throws -> CascadeUserInteractionPayload {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}

        func startConversation(
            workspaceUri: String,
            initialPrompt: String,
            modelId: String,
            cloudProjectId: String?,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> String {
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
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
            throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
        }

        func replayPendingOutbox(
            modelId: String,
            effort: ThinkingEffortLevel,
            mode: CascadeExecutionMode
        ) async -> Int { 0 }

        func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}

        nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
            AsyncStream { $0.finish() }
        }

        nonisolated func onBackground() {}
        func onForeground() async {}
        func disconnectAndClearCredentials() async {}

        func fetchBinaryStepDelta(
            cascadeId: String,
            startIndex: Int,
            knownStepCount: Int,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            deltaRequests.append((cascadeId, startIndex, knownStepCount))
            return deltaStepsToReturn
        }

        func syncSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            syncRequests.append(cascadeId)
            return fullStepsToReturn
        }

        func forceSyncSteps(
            cascadeId: String,
            knownStepCount: Int,
            isCloud: Bool,
            instanceUuidOverride: String?
        ) async throws -> [CascadeStep] {
            forceSyncRequests.append(cascadeId)
            return fullStepsToReturn
        }
    }

    func testContiguousTailSliceHelpersDistinguishHydratedTailFromSparseOptimisticStub() {
        let cid = "cas-tail-helper-1"
        let hydratedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(CascadeStep.hasContiguousStepRange(in: hydratedTail))
        XCTAssertEqual(CascadeStep.coveredStepExtent(in: hydratedTail), 100)
        XCTAssertTrue(CascadeStep.isHydratedTailSlice(in: hydratedTail))

        // Full 0..N history is contiguous, NOT a tail slice (first.stepIndex == 0).
        let fullHistory = (0..<10).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: idx == 0 ? .userInput : .plannerResponse,
                status: .done,
                userInput: idx == 0 ? "Hello" : nil,
                plannerResponse: idx == 0 ? nil : PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(CascadeStep.hasContiguousStepRange(in: fullHistory))
        XCTAssertEqual(CascadeStep.coveredStepExtent(in: fullHistory), 10)
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: fullHistory))

        // Sparse optimistic user-only stub at stepIndex > 0 is NOT a hydrated tail slice.
        let optimisticStub = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .userInput,
                status: .done,
                userInput: "Follow up"
            )
        ]
        XCTAssertFalse(CascadeStep.hasContiguousStepRange(in: optimisticStub))
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: optimisticStub))

        // Non-contiguous gap must fail contiguity check.
        let gapped = [hydratedTail[0], hydratedTail[2]]
        XCTAssertFalse(CascadeStep.hasContiguousStepRange(in: gapped))
        XCTAssertFalse(CascadeStep.isHydratedTailSlice(in: gapped))
    }

    @MainActor
    func testIdleCachedFastPathAcceptsHydratedTailSliceAndRejectsOptimisticStub() {
        let cid = "cas-idle-tail-cache"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Long Cached Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 100,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
            hasResolvedTitle: true
        )
        let tailSlice = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: tailSlice, summary: summary),
            "Contiguous hydrated tail slice covering summary.stepCount must hit 0-RTT idle cache"
        )

        let staleSummary = CascadeSummary(
            cascadeId: cid,
            title: "Long Cached Chat",
            projectSlug: "demo",
            workspaceUri: "file:///Users/dev/demo",
            status: .done,
            stepCount: 103,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_100),
            hasResolvedTitle: true
        )
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: tailSlice, summary: staleSummary),
            "Tail slice behind new summary.stepCount must miss 0-RTT cache so delta sync runs"
        )

        let optimisticStub = [
            CascadeStep(cascadeId: cid, stepIndex: 100, type: .userInput, status: .done, userInput: "Hi")
        ]
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: optimisticStub, summary: summary),
            "Optimistic user-only stub must never hit 0-RTT idle cache"
        )
    }

    @MainActor
    func testPrioritizeLatestRefreshUsesIncrementalBinaryDeltaOnTailCachedConversation() async throws {
        let cid = "approve-notif-tail-delta-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Approve Notification Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .waiting,
                stepCount: 102,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]

        // Seed contiguous tail slice 52..99 (48 steps)
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail

        // Server returns delta starting at anchor 99 -> 99, 100, 101 (new waiting approval step)
        let deltaResponse = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Ready to run command")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 101,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(commandId: "cmd-1", commandLine: "swift test", cwd: "/Users/dev/demo")
            )
        ]
        await engine.configure(delta: deltaResponse, full: [])

        // Simulate tapping an Approve notification (`prioritizeLatestRefresh: true`)
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(store.isSyncingLatestSteps)

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 101 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }

        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "Approve notification tap must use fast incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99, "Delta must anchor at last contiguous tail index 99")
        XCTAssertTrue(fullForces.isEmpty, "Approve notification tap must NOT trigger full 0..N forceSyncSteps when delta succeeds")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.first?.stepIndex, 52)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.stepIndex, 101)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.status, .waiting)
    }

    @MainActor
    func testPartialTailSliceWithoutUserInputClearsLoadingSpinnerImmediately() {
        let cid = "cas-tail-no-user-input"
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.activeCascadeId = cid
        store.isLoadingSteps = true

        // 32 planner/tool steps at offset 350..381 with ZERO userInput steps (matches real long agent turn)
        let tailSteps = (350..<382).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Step #\(idx)")
            )
        }
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: tailSteps,
                totalLength: 382,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: false
            )
        )
        XCTAssertFalse(
            store.isLoadingSteps,
            "Renderable tail slice must clear isLoadingSteps immediately even when the tail contains no USER_INPUT"
        )
    }

    func testHardDiskStepCacheTtlPurgesExpiredFilesWhilePreservingFreshOnes() async throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-ttl-test-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: tempRoot, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }

        let cidExpired = "ttl-expired-chat"
        let cidFresh = "ttl-fresh-chat"
        let writer = LocalProjectionStore(
            storageDirectory: tempRoot,
            maxStepCacheAgeSeconds: 60.0
        )
        let sampleSteps = [
            CascadeStep(cascadeId: cidExpired, stepIndex: 0, type: .userInput, status: .done, userInput: "Old prompt"),
            CascadeStep(cascadeId: cidExpired, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Old reply"))
        ]
        await writer.saveProjectedSteps(sampleSteps, for: cidExpired)
        await writer.saveProjectedSteps(sampleSteps, for: cidFresh)

        // Backdate the expired step file past the 60s TTL.
        let expiredFile = tempRoot
            .appendingPathComponent("AntigravityProjections", isDirectory: true)
            .appendingPathComponent("steps_\(cidExpired).json")
        try FileManager.default.setAttributes(
            [.modificationDate: Date().addingTimeInterval(-120.0)],
            ofItemAtPath: expiredFile.path
        )

        let reader = LocalProjectionStore(
            storageDirectory: tempRoot,
            maxStepCacheAgeSeconds: 60.0
        )
        let loadedExpired = await reader.loadProjectedSteps(cascadeId: cidExpired)
        let loadedFresh = await reader.loadProjectedSteps(cascadeId: cidFresh)
        XCTAssertTrue(loadedExpired.isEmpty, "Expired disk step cache file must be purged on load")
        XCTAssertFalse(FileManager.default.fileExists(atPath: expiredFile.path), "Expired step cache file must be removed from disk")
        XCTAssertEqual(loadedFresh.count, 2, "Fresh disk step cache file must still load intact")
    }

    @MainActor
    func testSoftTtlSwrRevalidatesViaIncrementalDeltaWithoutBlockingSpinner() async throws {
        let cid = "swr-revalidate-tail-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.stepCacheSoftTtlSeconds = 120.0
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        let summaryUpdated = Date(timeIntervalSince1970: 1_750_000_000)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "SWR Revalidate Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 100,
                updatedAt: summaryUpdated,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail
        store.syncedStepsMarkerByCascadeId[cid] = (stepCount: 100, updatedAt: summaryUpdated)
        store.stepCacheValidatedAtByCascadeId[cid] = Date()

        // 1. Fresh within 120s soft TTL -> 0-RTT fast-path
        XCTAssertTrue(store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedTail, summary: store.summaries.first))

        // 2. Mark stale (simulates foreground resume or >120s elapsed) -> SWR triggers incremental delta with isLoadingSteps=false
        store.markAllStepCachesStaleForRevalidation()
        XCTAssertFalse(store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: cachedTail, summary: store.summaries.first))

        let updatedDelta = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Server-verified fresh reply #100")
            )
        ]
        await engine.configure(delta: updatedDelta, full: [])

        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false)
        XCTAssertFalse(store.isLoadingSteps, "SWR revalidation on cached chat must not show blocking spinner")

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 100 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "SWR must revalidate via lightweight incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99)
        XCTAssertTrue(fullForces.isEmpty, "SWR must not fall back to full 0..N forceSyncSteps")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Server-verified fresh reply #100")
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: store.stepsByCascadeId[cid] ?? [], summary: store.summaries.first),
            "Validation timestamp must refresh after SWR completes"
        )
    }

    @MainActor
    func testBypassIdleCachePushWakeUsesIncrementalBinaryDeltaWithoutFullReload() async throws {
        let cid = "push-wake-delta-1"
        let engine = DeltaRecordingKmpEngine()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-demo-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-demo-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-demo-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        let summaryUpdated = Date(timeIntervalSince1970: 1_750_000_000)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Push Wake Session",
                projectSlug: "demo",
                workspaceUri: "file:///Users/dev/demo",
                status: .done,
                stepCount: 100,
                updatedAt: summaryUpdated,
                originInstanceUuid: "inst-demo-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        let cachedTail = (52..<100).map { idx in
            CascadeStep(
                cascadeId: cid,
                stepIndex: idx,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx)")
            )
        }
        store.stepsByCascadeId[cid] = cachedTail
        store.confirmedServerStepsByCascadeId[cid] = cachedTail
        store.syncedStepsMarkerByCascadeId[cid] = (stepCount: 100, updatedAt: summaryUpdated)
        store.stepCacheValidatedAtByCascadeId[cid] = Date()

        let pushedDelta = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 99,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #99")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 100,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Live pushed reply #100")
            )
        ]
        await engine.configure(delta: pushedDelta, full: [])

        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        // Simulate summary push / host online reconnect wake (bypasses 0-RTT cache without wiping local steps)
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false, bypassIdleCache: true)

        for _ in 0..<80 where (store.stepsByCascadeId[cid]?.last?.stepIndex ?? 0) < 100 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let deltas = await engine.deltaRequests
        let fullForces = await engine.forceSyncRequests
        XCTAssertEqual(deltas.count, 1, "Push wake with bypassIdleCache must use fast incremental binary delta")
        XCTAssertEqual(deltas.first?.startIndex, 99)
        XCTAssertTrue(fullForces.isEmpty, "Push wake must not fall back to full 0..N forceSyncSteps when delta succeeds")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Live pushed reply #100")
    }
}
