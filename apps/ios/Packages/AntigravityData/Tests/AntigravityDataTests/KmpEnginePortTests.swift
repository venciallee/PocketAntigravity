import XCTest
@testable import AntigravityData

private final class LockedCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Int = 0
    func increment() {
        lock.lock()
        value += 1
        lock.unlock()
    }
    func read() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return value
    }
}

private actor RecordingKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "RecordingKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=RecordingKmpEngineDouble trace=mock" }

    var directLanCalls: [(endpoint: String, csrf: String, hostName: String)] = []
    var cloudRelayCalls: [(relayURL: String, cookie: String)] = []
    var refreshCalls: Int = 0
    var syncStepsCalls: [String] = []
    var syncStepsInstanceOverrides: [String?] = []
    var sentMessages: [(cascadeId: String, message: String)] = []
    var sentInstanceOverrides: [String?] = []
    var resolvedInteractions: [(cascadeId: String, stepIndex: Int)] = []
    var cancelledCascadeIds: [String] = []
    var disconnectCount: Int = 0
    var foregroundCount: Int = 0
    private let backgroundCounter = LockedCounter()

    var backgroundCount: Int {
        backgroundCounter.read()
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        directLanCalls.append((endpointURLString, csrfToken, hostName))
        return BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/code/ledger-svc",
                    displayName: "ledger-svc",
                    activeBranch: "main"
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: "kmp-live-session-1",
                    title: "KMP Powered Session",
                    projectSlug: "ledger-svc",
                    workspaceUri: "file:///Users/dev/code/ledger-svc",
                    status: .waiting,
                    stepCount: 2,
                    isUnread: true
                )
            ],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        cloudRelayCalls.append((relayURLString, sessionCookie))
        return BackendHandshakeResult(
            latencyMs: 34,
            workspaces: [],
            summaries: [],
            resolvedHostname: "golden-star",
            resolvedInstanceUuid: "uuid-golden-star-v2",
            resolvedAuthUser: "2",
            availableRelayInstances: [
                RelayInstanceInfo(uuid: "uuid-golden-star-v2", name: "golden-star", status: .connected)
            ],
            isSelectedHostOnline: true
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 15, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        refreshCalls += 1
        return KmpFederatedSyncResult(
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/code/ledger-svc",
                    displayName: "ledger-svc"
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: "kmp-live-session-1",
                    title: "KMP Refreshed Session",
                    projectSlug: "ledger-svc",
                    workspaceUri: "file:///Users/dev/code/ledger-svc",
                    status: .done,
                    stepCount: 4
                )
            ],
            succeededInstanceUuids: ["direct-127.0.0.1"],
            latencyMs: 14
        )
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        syncStepsInstanceOverrides.append(instanceUuidOverride)
        return [
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 0,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Loaded via KMP")
            ),
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 1,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(commandId: "cmd-1", commandLine: "go test ./...", cwd: "/workspace"),
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(proposedCommandLine: "go test ./...", cwd: "/workspace"),
                    rawMemberKey: "runCommand"
                )
            )
        ]
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "real-kmp-cascade-01"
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
        sentMessages.append((cascadeId, message))
        sentInstanceOverrides.append(instanceUuidOverride)
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        resolvedInteractions.append((step.cascadeId, step.stepIndex))
        guard let payload = InteractionBuilder.buildPayload(step: step, decision: decision, workspaceUri: workspaceUri) else {
            throw AntigravityRPCError.interactionRejected
        }
        return payload
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {
        cancelledCascadeIds.append(cascadeId)
    }

    func replayPendingOutbox(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> Int {
        0
    }

    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}

    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
        AsyncStream { continuation in
            continuation.finish()
        }
    }

    nonisolated func onBackground() {
        backgroundCounter.increment()
    }

    func onForeground() async {
        foregroundCount += 1
    }

    func disconnectAndClearCredentials() async {
        disconnectCount += 1
    }

    private(set) var resolveEmbedCalls: [(uri: String, cascadeId: String?)] = []
    var stubbedEmbedResource: ResolvedEmbedResource?

    func setStubbedEmbedResource(_ resource: ResolvedEmbedResource?) {
        stubbedEmbedResource = resource
    }

    func resolveEmbedResource(uri: String, cascadeId: String?) async -> ResolvedEmbedResource? {
        resolveEmbedCalls.append((uri: uri, cascadeId: cascadeId))
        return stubbedEmbedResource
    }
}

final class KmpEnginePortTests: XCTestCase {

    @MainActor
    func testResolveEmbedResourceDelegatesToInjectedKmpEngineAndCachesResult() async throws {
        let engine = RecordingKmpEngineDouble()
        let expectedBytes = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])
        let targetUri = "file:///Users/dev/.gemini/brain/cas-kmp-img/.user_uploaded/photo-1.png"
        await engine.setStubbedEmbedResource(
            ResolvedEmbedResource(
                uri: targetUri,
                normalizedPath: "/Users/dev/.gemini/brain/cas-kmp-img/.user_uploaded/photo-1.png",
                mimeType: "image/png",
                textContent: nil,
                binaryData: expectedBytes,
                source: .remoteHost
            )
        )
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-kmp-embed",
            hostName: "KMP-MacBook"
        )
        XCTAssertTrue(connected)
        store.activeCascadeId = "cas-kmp-img"

        let first = await store.resolveEmbedResource(uri: targetUri)
        XCTAssertEqual(first?.binaryData, expectedBytes)
        XCTAssertEqual(first?.mimeType, "image/png")
        let callsAfterFirst = await engine.resolveEmbedCalls
        XCTAssertEqual(callsAfterFirst.count, 1)
        XCTAssertEqual(callsAfterFirst.first?.cascadeId, "cas-kmp-img")

        // Second lookup hits in-memory cache without re-invoking KMP engine
        let second = await store.resolveEmbedResource(uri: targetUri)
        XCTAssertEqual(second?.binaryData, expectedBytes)
        let callsAfterSecond = await engine.resolveEmbedCalls
        XCTAssertEqual(callsAfterSecond.count, 1)
    }

    @MainActor
    func testSessionStoreDelegatesCoreFlowsToInjectedKmpEngine() async throws {
        let engine = RecordingKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        XCTAssertTrue(store.isUsingKmpEngine)

        // 1. Direct LAN connect delegates to KMP engine
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-kmp-test",
            hostName: "KMP-MacBook"
        )
        XCTAssertTrue(connected)
        XCTAssertTrue(store.isLiveBackendConnected)
        let directCalls = await engine.directLanCalls
        XCTAssertEqual(directCalls.count, 1)
        XCTAssertEqual(directCalls.first?.csrf, "csrf-kmp-test")
        XCTAssertEqual(store.summaries.first?.cascadeId, "kmp-live-session-1")

        // 2. Refresh workspaces & summaries delegates to KMP engine
        await store.refreshWorkspacesAndSummaries(forceFullSync: true)
        let refreshes = await engine.refreshCalls
        XCTAssertEqual(refreshes, 1)
        XCTAssertEqual(store.summaries.first?.title, "KMP Refreshed Session")

        // 3. Step sync delegates directly through store.syncStepsForCascade to KMP engine
        store.activeCascadeId = "kmp-live-session-1"
        store.syncStepsForCascade("kmp-live-session-1", pollUntilIdle: false)
        for _ in 0..<20 where (store.stepsByCascadeId["kmp-live-session-1"]?.count ?? 0) < 2 {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let stepSyncCalls = await engine.syncStepsCalls
        XCTAssertTrue(stepSyncCalls.contains("kmp-live-session-1"))
        XCTAssertEqual(store.stepsByCascadeId["kmp-live-session-1"]?.count, 2)

        // 4. Send message & Face ID approval & cancel delegate to KMP engine
        store.composerDraftText = "Verify KMP bridge turn"
        store.sendCurrentDraft()
        store.resolveWaitingStep(stepIndex: 1, decision: .allowWithFaceID)
        store.stopActiveCascadeStreaming()

        for _ in 0..<20 {
            let sent = await engine.sentMessages
            let interactions = await engine.resolvedInteractions
            let cancels = await engine.cancelledCascadeIds
            if !sent.isEmpty && !interactions.isEmpty && !cancels.isEmpty {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        let sent = await engine.sentMessages
        XCTAssertTrue(sent.contains(where: { $0.message == "Verify KMP bridge turn" }))
        let interactions = await engine.resolvedInteractions
        XCTAssertTrue(interactions.contains(where: { $0.stepIndex == 1 }))
        let cancels = await engine.cancelledCascadeIds
        XCTAssertTrue(cancels.contains("kmp-live-session-1"))

        // 5. Lifecycle & disconnect delegate to KMP engine
        store.suspendNetworkingForBackground()
        let bgCount = await engine.backgroundCount
        XCTAssertEqual(bgCount, 1)

        await store.disconnectBackendAndClearKeychain()
        let disconnects = await engine.disconnectCount
        XCTAssertEqual(disconnects, 1)
    }

    @MainActor
    func testCloudRelayHandshakeWithEmptyInitialSummariesTriggersDeferredBackgroundRefresh() async throws {
        let engine = RecordingKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)

        let connected = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google/r/uuid-golden-star-v2",
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyTESTKMPDEFER000000000000000000000",
            hostName: "golden-star"
        )
        XCTAssertTrue(connected)
        XCTAssertTrue(store.isLiveBackendConnected)

        for _ in 0..<25 where (await engine.refreshCalls) == 0 {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let refreshes = await engine.refreshCalls
        XCTAssertGreaterThanOrEqual(refreshes, 1, "Empty initial handshake must trigger deferred background refresh")
    }

    @MainActor
    func testKmpSummaryStreamPreservesMarkAllReadAndTriggersActiveChatSync() async throws {
        let engine = StreamingKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)

        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-stream-test",
            hostName: "Stream-MacBook"
        )
        XCTAssertTrue(connected)
        XCTAssertEqual(store.unreadCount, 1)

        // Mark all as read -> unread count drops to 0
        store.markAllConversationsAsRead()
        XCTAssertEqual(store.unreadCount, 0)

        // Emit stale snapshot from KMP summary stream -> must NOT re-mark unread
        let baseDate = store.summaries.first?.updatedAt ?? Date()
        engine.emit([
            CascadeSummary(
                cascadeId: "kmp-live-session-1",
                title: "KMP Powered Session",
                projectSlug: "ledger-svc",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .done,
                stepCount: 2,
                updatedAt: baseDate,
                isUnread: true
            )
        ])
        try? await Task.sleep(nanoseconds: 80_000_000)
        XCTAssertEqual(store.unreadCount, 0, "Stale KMP stream snapshot must not revert markAllConversationsAsRead")

        // Open active chat, then emit PC stepCount update -> must trigger immediate syncSteps without waiting for fallback timer
        store.activeCascadeId = "kmp-live-session-1"
        store.activeRoute = .cascadeChat("kmp-live-session-1")
        let initialSyncCount = await engine.syncStepsCalls.count

        engine.emit([
            CascadeSummary(
                cascadeId: "kmp-live-session-1",
                title: "KMP Powered Session",
                projectSlug: "ledger-svc",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .done,
                stepCount: 4,
                updatedAt: baseDate.addingTimeInterval(15),
                isUnread: true
            )
        ])
        for _ in 0..<25 {
            let count = await engine.syncStepsCalls.count
            if count > initialSyncCount { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let finalSyncCount = await engine.syncStepsCalls.count
        XCTAssertGreaterThan(finalSyncCount, initialSyncCount, "KMP stream update advancing active chat stepCount must immediately trigger syncSteps")
        XCTAssertEqual(store.unreadCount, 0, "Activity on the currently viewed active chat must stay marked read")

        // Verify CascadeDisplayItem.id includes step type so index collisions never reuse stale views
        let userStep = CascadeStep(cascadeId: "cid-1", stepIndex: 1, type: .userInput, status: .done, userInput: "hi")
        let plannerStep = CascadeStep(cascadeId: "cid-1", stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "hello"))
        XCTAssertNotEqual(CascadeDisplayItem.single(userStep).id, CascadeDisplayItem.single(plannerStep).id)
    }

    @MainActor
    func testHostScopeSwitchRoutesRefreshThroughKmpEngineAndIsolatesScopedProjects() async throws {
        let engine = MultiHostKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)

        let connected = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google/r/uuid-mbp",
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyTESTMULTIHOST0000000000000000000",
            hostName: "MacBook Pro"
        )
        XCTAssertTrue(connected)
        XCTAssertEqual(store.pairedLocalHosts.count, 2)

        // Initially scoped to MacBook Pro: MacBook Pro repo should match, Cloud and Mac mini repos must not
        let mbpScope = AgentsHostFilterScope.localHost(id: "uuid-mbp", name: "MacBook Pro")
        let miniScope = AgentsHostFilterScope.localHost(id: "uuid-macmini", name: "devstation-mac-mini-local-swift-vapor")

        // Legacy/untagged project with hostName == "MacBook Pro" must NOT leak into Mac mini scope
        let untaggedMbpProject = ProjectWorkspace(
            id: "legacy-mbp-only",
            name: "legacy-mbp-only",
            pathDisplay: "~/legacy-mbp-only",
            workspaceUri: "file:///Users/mbp/legacy-mbp-only",
            runtime: .macBookPro,
            hostName: "MacBook Pro",
            originInstanceUuid: nil
        )
        XCTAssertTrue(store.projectMatchesHostScope(untaggedMbpProject, scope: mbpScope))
        XCTAssertFalse(
            store.projectMatchesHostScope(untaggedMbpProject, scope: miniScope),
            "Project with hostName='MacBook Pro' must not leak into a different local host when multiple Macs are paired"
        )

        // Switch device to Mac mini -> must route scoped refresh through kmpEngine and update selectedProjectId
        store.selectHostScope(miniScope)
        for _ in 0..<40 {
            let scoped = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
            if scoped.contains(where: { $0.name == "vapor-backend" }) &&
                scoped.contains(where: { $0.id == store.selectedProjectId }) {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        let refreshedScopes = await engine.refreshedScopes
        XCTAssertTrue(
            refreshedScopes.contains(miniScope),
            "Switching local host must trigger KMP-backed scoped refresh for the target device"
        )
        let miniScopedProjects = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
        XCTAssertEqual(Set(miniScopedProjects.map(\.name)), Set(["vapor-backend", "PocketAntigravity"]))
        XCTAssertTrue(
            miniScopedProjects.contains(where: { $0.id == store.selectedProjectId }),
            "selectedProjectId must update to a repo belonging to the newly selected device"
        )

        // Switch to Antigravity Cloud -> must surface preserved Cloud project and update selectedProjectId
        store.selectHostScope(.antigravityCloud)
        for _ in 0..<40 {
            let cloudScoped = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
            if cloudScoped.contains(where: { $0.name == "venciallee/PocketAntigravity" }) &&
                cloudScoped.contains(where: { $0.id == store.selectedProjectId }) {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let cloudScopedProjects = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
        XCTAssertTrue(cloudScopedProjects.contains(where: { $0.name == "venciallee/PocketAntigravity" }))
        XCTAssertTrue(cloudScopedProjects.contains(where: { $0.id == store.selectedProjectId }))
    }

    @MainActor
    func testConversationPreloadLoadingTitleDiskCacheWarmupAndReconnectPreservation() async throws {
        // 1. Verify decoder distinguishes unresolved/placeholder titles from resolved titles & nested prompts
        let missingSummaryEntry: JSONValue = .object([
            "stepCount": .int(4),
            "status": .string("CASCADE_RUN_STATUS_IDLE")
        ])
        let decodedUnresolved = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000001",
                value: missingSummaryEntry
            )
        )
        XCTAssertFalse(decodedUnresolved.hasResolvedTitle)
        XCTAssertTrue(decodedUnresolved.needsTitleHydration)

        let nestedSummaryEntry: JSONValue = .object([
            "stepCount": .int(3),
            "firstUserInputStep": .object([
                "step": .object([
                    "userInput": .object([
                        "userResponse": .string("Investigate SampleApp cold start\nperformance")
                    ])
                ])
            ])
        ])
        let decodedNested = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000002",
                value: nestedSummaryEntry
            )
        )
        XCTAssertTrue(decodedNested.hasResolvedTitle)
        XCTAssertEqual(decodedNested.title, "Investigate SampleApp cold start performance")

        // Verify hidden/internal trajectories are filtered identically to Antigravity Web (`Fo`)
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000010",
                value: .object(["stepCount": .int(10), "parentConversationId": .string("parent-001")])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000011",
                value: .object(["stepCount": .int(8), "isBattleModeFork": .bool(true)])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000012",
                value: .object([
                    "stepCount": .int(4),
                    "sourceMetadata": .object(["hideFromConversationList": .bool(true)])
                ])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000013",
                value: .object(["stepCount": .int(2), "source": .string("CASCADE_SOURCE_SIDE_QUESTION")])
            )
        )
        XCTAssertNil(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000014",
                value: .object(["stepCount": .int(2), "sourceMetadata": .object(["conversationSource": .string("COMMIT_MESSAGE_GENERATION")])])
            )
        )
        let decodedCoordinator = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "8b52c910-1111-4000-8000-000000000015",
                value: .object(["stepCount": .int(3), "annotations": .object(["coordinator": .bool(true)])])
            )
        )
        XCTAssertEqual(decodedCoordinator.title, "Coordinator")
        XCTAssertTrue(decodedCoordinator.hasResolvedTitle)

        // 2. Verify live store displays static "Untitled conversation" (never "New Conversation" or stuck "Loading...")
        //    for unhydrated remote conversations, preloads & caches steps to disk, and survives reconnect + cold start
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityPreloadTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let unhydratedId = "8b52c910-1111-4000-8000-000000000001"
        let engine = PreloadTestingKmpEngineDouble(unhydratedCascadeId: unhydratedId)
        let prefs = InMemoryPreferencesStore()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: prefs,
            kmpEngine: engine
        )

        // Aligned 1:1 with Antigravity Web: an unhydrated server summary always falls back to
        // "Untitled conversation" (never "New Conversation" and never a stuck "Loading..." row),
        // even while connecting or hydrating in the background.
        let previewUnresolved = CascadeSummary(
            cascadeId: unhydratedId,
            title: "New Conversation",
            projectSlug: "sample_app_ai",
            workspaceUri: "file:///Users/dev/sample_app_ai",
            status: .done,
            stepCount: 2,
            hasResolvedTitle: false
        )
        XCTAssertFalse(store.isSummaryTitleLoading(previewUnresolved))
        XCTAssertEqual(store.displayTitle(for: previewUnresolved), "Untitled conversation")
        store.isConnectingToBackend = true
        XCTAssertFalse(store.isSummaryTitleLoading(previewUnresolved))
        XCTAssertEqual(store.displayTitle(for: previewUnresolved), "Untitled conversation")
        store.isConnectingToBackend = false

        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-preload-test",
            hostName: "MacBook-Pro"
        )
        XCTAssertTrue(connected)

        // Wait for background preloader to hydrate title and persist debounced projection shard
        for _ in 0..<40 {
            let summary = store.summaries.first(where: { $0.cascadeId == unhydratedId })
            if summary?.hasResolvedTitle == true && !(store.stepsByCascadeId[unhydratedId] ?? []).isEmpty {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        let hydratedSummary = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == unhydratedId }))
        XCTAssertTrue(hydratedSummary.hasResolvedTitle)
        XCTAssertEqual(hydratedSummary.title, "Fix SampleApp startup tracing")
        XCTAssertFalse(store.isSummaryTitleLoading(hydratedSummary))
        XCTAssertEqual(store.stepsByCascadeId[unhydratedId]?.count, 2)
        let preloadCalls = await engine.preloadCalls
        XCTAssertTrue(preloadCalls.contains(unhydratedId))

        // Wait briefly for debounced shard persistence to flush to disk
        try? await Task.sleep(nanoseconds: 450_000_000)
        let diskCachedSteps = await projectionStore.loadProjectedSteps(cascadeId: unhydratedId)
        XCTAssertEqual(diskCachedSteps.count, 2)

        // 3. Reconnecting with raw unhydrated server payload must NEVER revert hydrated title back to "New Conversation"
        let reconnected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18787",
            csrfToken: "csrf-preload-test",
            hostName: "MacBook-Pro"
        )
        XCTAssertTrue(reconnected)
        let afterReconnect = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == unhydratedId }))
        XCTAssertTrue(afterReconnect.hasResolvedTitle)
        XCTAssertEqual(afterReconnect.title, "Fix SampleApp startup tracing")

        // 4. Persist project collapse state & verify cold-start store restores both cached steps/title and collapsed project
        XCTAssertFalse(store.isProjectCollapsed("sample_app_ai"))
        store.toggleProjectCollapsedPersisted("sample_app_ai")
        XCTAssertTrue(store.isProjectCollapsed("sample_app_ai"))
        try? await Task.sleep(nanoseconds: 100_000_000)

        let coldStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: prefs
        )
        await coldStore.hydratePersistedHostProjectionsIfNeeded()
        await coldStore.loadPersistedV233Preferences()

        let restoredSummary = try XCTUnwrap(coldStore.summaries.first(where: { $0.cascadeId == unhydratedId }))
        XCTAssertEqual(restoredSummary.title, "Fix SampleApp startup tracing")
        XCTAssertTrue(restoredSummary.hasResolvedTitle)
        XCTAssertEqual(coldStore.stepsByCascadeId[unhydratedId]?.count, 2)
        XCTAssertTrue(coldStore.isProjectCollapsed("sample_app_ai"))

        // Selecting a cached conversation renders immediately without blocking loading state
        coldStore.selectCascade(unhydratedId)
        XCTAssertFalse(coldStore.isLoadingSteps)
        XCTAssertEqual(coldStore.activeSteps.count, 2)

        // Locally created new draft still displays without loading spinner
        let draftId = coldStore.createConversationInProject("sample_app_ai")
        let draftSummary = try XCTUnwrap(coldStore.summaries.first(where: { $0.cascadeId == draftId }))
        XCTAssertFalse(coldStore.isSummaryTitleLoading(draftSummary))
    }

    @MainActor
    func testUnregisteredRelayErrorClassificationPreservesCachedProjectsAndQueuesCleanlyOnSend() async throws {
        let boqBody = """
        [9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]
        """
        XCTAssertTrue(ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: 400, body: boqBody))
        XCTAssertFalse(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: boqBody))
        let err400 = AntigravityRPCError.httpError(statusCode: 400, body: boqBody)
        XCTAssertTrue(AntigravitySessionStore.isBackendOfflineError(err400))
        let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(err400)
        XCTAssertTrue(formatted.lowercased().contains("offline"))
        XCTAssertFalse(formatted.contains("type.googleapis.com"))
        XCTAssertFalse(formatted.contains("[9,"))

        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-unregistered-relay-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }
        let projectionStore = LocalProjectionStore(storageDirectory: tempRoot)

        let hostUuid = "devstation-mac-mini-local-swift-vapor"
        await projectionStore.saveHostProjections([
            HostProjectionSnapshot(
                hostKey: "host:\(hostUuid)",
                instanceId: hostUuid,
                hostname: hostUuid,
                isCloud: false,
                summaries: [
                    CascadeSummary(
                        cascadeId: "cas-cached-mini",
                        title: "Cached Mini Thread",
                        projectSlug: "PocketAntigravity",
                        workspaceUri: "file:///Users/mini/PocketAntigravity",
                        status: .done,
                        stepCount: 2,
                        originInstanceUuid: hostUuid,
                        originHostName: hostUuid
                    )
                ],
                projects: [
                    ProjectWorkspace(
                        id: "PocketAntigravity",
                        name: "PocketAntigravity",
                        pathDisplay: "Local · \(hostUuid)",
                        workspaceUri: "file:///Users/mini/PocketAntigravity",
                        runtime: .macBookPro,
                        hostName: hostUuid,
                        activeBranch: "main",
                        originInstanceUuid: hostUuid
                    )
                ]
            )
        ])

        let engine = UnregisteredRelayKmpEngineDouble(hostUuid: hostUuid)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        await store.hydratePersistedHostProjectionsIfNeeded()

        // 1. Handshake with initialSyncCompleted=false & offline host MUST NOT wipe cached projects/summaries
        let connected = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/\(hostUuid)",
            sessionCookie: "SAPISID=test; SID=test",
            hostName: hostUuid,
            strictTargetMatch: true
        )
        XCTAssertTrue(connected)
        XCTAssertFalse(store.activeHost.isOnline)
        XCTAssertTrue(store.projects.contains(where: { $0.name == "PocketAntigravity" }))
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "cas-cached-mini" }))

        // 2. Sending prompt + photo from Home must materialize user bubble synchronously, never call
        //    startConversation twice, queue into outbox without raw HTTP 400 toast, and stop streaming.
        let photoChip = ComposerAttachmentChip(
            id: "photo-chip-offline",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/photo-chip-offline/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 16,
            inlineBase64Data: "iVBORw0KGgo="
        )
        let newId = store.createConversationInProject(
            AntigravityCloudDetector.noProjectDisplayName,
            title: "没拉到任何 project 啊",
            initialPrompt: "没拉到任何 project 啊",
            initialAttachments: [photoChip]
        )
        let immediateSteps = store.stepsByCascadeId[newId] ?? []
        XCTAssertEqual(immediateSteps.count, 1, "User bubble must appear immediately without flashing an empty card")
        XCTAssertEqual(immediateSteps.first?.type, .userInput)
        XCTAssertTrue(immediateSteps.first?.attachedMentions.contains("photo-1.jpg") == true)

        for _ in 0..<40 {
            if store.summaries.first(where: { $0.cascadeId == newId })?.status == .pending {
                break
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        let startCalls = await engine.startConversationCalls
        let sendCalls = await engine.sendMessageCalls
        XCTAssertEqual(startCalls, 0, "Home send must route solely through sendMessage without duplicate startConversation")
        XCTAssertEqual(sendCalls, 1)
        XCTAssertFalse(store.activeHost.isOnline)
        XCTAssertFalse(store.isCascadeStreaming, "Offline queued turn must never show Stop button or thinking bar")
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == newId })?.status, .pending)
        for text in [store.compatibilityNoticeText, store.stepLoadErrorText, store.connectionErrorText].compactMap({ $0 }) {
            XCTAssertFalse(text.contains("type.googleapis.com"), "Raw protobuf @type leaked into UI error: \(text)")
            XCTAssertFalse(text.contains("HTTP 400"), "Raw HTTP 400 leaked into UI error: \(text)")
        }
    }

    @MainActor
    func testSyncStepsCoalescesDuplicateCallsSkipsFreshIdleCacheAndSupportsForceRefresh() async throws {
        let engine = SlowStepKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18789",
            csrfToken: "csrf-coalesce-test",
            hostName: "Coalesce-MacBook"
        )
        XCTAssertTrue(connected)

        // 1. Trigger selectCascade + immediate duplicate syncStepsForCascade (as SwiftUI .task would) -> must coalesce to 1 RPC!
        store.selectCascade("kmp-coalesce-1")
        XCTAssertTrue(store.hasActiveStepSync(for: "kmp-coalesce-1"))
        store.syncStepsForCascade("kmp-coalesce-1", pollUntilIdle: true)

        for _ in 0..<40 where (store.stepsByCascadeId["kmp-coalesce-1"]?.count ?? 0) < 2 {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let callsAfterFirstOpen = await engine.syncStepsCalls.count
        XCTAssertEqual(callsAfterFirstOpen, 1, "Duplicate syncStepsForCascade while already in-flight must coalesce into 1 RPC")
        XCTAssertEqual(store.stepsByCascadeId["kmp-coalesce-1"]?.count, 2)

        // 2. Display items memoize and stay accurate on step mutation
        let itemsBefore = store.displayItems
        XCTAssertEqual(itemsBefore.count, 2)
        let itemsCached = store.displayItems
        XCTAssertEqual(itemsCached.count, 2)

        // 3. Re-entering settled idle conversation with matching stepCount uses 0-RTT idle cache fast-path
        store.syncStepsForCascade("kmp-coalesce-1", pollUntilIdle: false)
        try? await Task.sleep(nanoseconds: 80_000_000)
        let callsAfterIdleReentry = await engine.syncStepsCalls.count
        XCTAssertEqual(callsAfterIdleReentry, 1, "Idle terminal cached conversation must skip redundant RPC on re-entry")

        // 4. Explicit forceRefresh bypasses 0-RTT cache and routes through forceSyncSteps
        store.syncStepsForCascade("kmp-coalesce-1", pollUntilIdle: false, forceRefresh: true)
        for _ in 0..<40 where (await engine.forceSyncStepsCalls.count) < 1 {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let forcedCalls = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(forcedCalls, 1, "forceRefresh: true must bypass idle cache and invoke forceSyncSteps")

        // 5. Mutating stepsByCascadeId invalidates cached displayItems immediately
        var updated = store.stepsByCascadeId["kmp-coalesce-1"] ?? []
        updated.append(
            CascadeStep(
                cascadeId: "kmp-coalesce-1",
                stepIndex: 2,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Follow-up")
            )
        )
        store.stepsByCascadeId["kmp-coalesce-1"] = updated
        XCTAssertEqual(store.displayItems.count, 3)
    }

    @MainActor
    func testRefreshAvailableRelayHostsUsesKmpEngineAndReconcilesOfflineRecovery() async throws {
        let hostUuid = "probe-kmp-macbook-v2"
        let engine = ProbeStateToggleKmpEngineDouble(hostUuid: hostUuid)
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        defer { store.suspendNetworkingForBackground() }
        store.isVerificationMode = false
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "MacBook Pro",
            version: "2.34.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        store.hosts = [store.activeHost]
        store.selectedHostScope = .localHost(id: hostUuid, name: "MacBook Pro")

        // 1. Host goes offline -> refreshAvailableRelayHosts routes through kmpEngine with verifyEndToEnd=true
        //    and flips BOTH activeHost.isOnline AND isLiveBackendConnected to false.
        await engine.setOnline(false)
        await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
        let verifyFlag1 = await engine.lastVerifyEndToEnd
        XCTAssertEqual(verifyFlag1, true)
        XCTAssertFalse(store.activeHost.isOnline)
        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertEqual(store.connectionStatusText, "Offline · MacBook Pro")

        // 2. Host comes back online -> refreshAvailableRelayHosts flips BOTH activeHost.isOnline AND
        //    isLiveBackendConnected back to true so Settings Hero Card and Available Hosts stay in sync.
        await engine.setOnline(true)
        await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
        let probeCalls = await engine.probeCallCount
        XCTAssertEqual(probeCalls, 2)
        XCTAssertTrue(store.activeHost.isOnline)
        XCTAssertTrue(store.isLiveBackendConnected)
        XCTAssertTrue(store.connectionStatusText.hasPrefix("Connected · MacBook Pro"))
    }

    @MainActor
    func testKmpSendFailureAvoidsDoubleFormattingMigratesRecoveredIdAndRetriesCleanly() async throws {
        let tempRoot = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-send-retry-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempRoot) }
        let projectionStore = LocalProjectionStore(storageDirectory: tempRoot)

        let engine = SendRecoveryKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        _ = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/host-recovery",
            sessionCookie: "SAPISID=test; SID=test",
            hostName: "MacBook Pro"
        )

        let originalId = "v1/evicted-cloud-session"
        store.summaries = [
            CascadeSummary(
                cascadeId: originalId,
                title: "介绍下这个仓库",
                projectSlug: "sample_app_ai",
                workspaceUri: "cloud://sample_app_ai",
                branchName: "feat/support_desktop_sync",
                status: .done,
                stepCount: 1,
                isCloud: true,
                cloudProjectId: "cp-sample-app",
                originHostName: "Antigravity"
            )
        ]
        store.stepsByCascadeId[originalId] = [
            CascadeStep(cascadeId: originalId, stepIndex: 0, type: .userInput, status: .done, userInput: "介绍下这个仓库")
        ]
        store.activeCascadeId = originalId
        store.activeRoute = .cascadeChat(originalId)

        // 1. First send fails via KMP outcome with formatted user-facing message -> MUST NOT get wrapped in "HTTP 500:"
        await engine.setNextResult(
            KmpSendMessageResult(
                resolvedCascadeId: originalId,
                dispatchedLive: false,
                queuedInOutbox: false,
                errorMessage: "This conversation was not found on this host (session not found). Tap Retry or start a new chat."
            )
        )
        store.composerDraftText = "Who is the most violent"
        store.sendCurrentDraft()

        for _ in 0..<40 {
            if store.stepLoadErrorText != nil { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let errText = try XCTUnwrap(store.stepLoadErrorText)
        XCTAssertTrue(errText.contains("This conversation was not found on this host (session not found)"))
        XCTAssertFalse(errText.contains("HTTP 500"), "Pre-formatted KMP send error must never be double-wrapped with HTTP 500: \(errText)")
        XCTAssertNotNil(store.activeFailedSend)

        // 2. User starts typing a new draft, then taps Retry; KMP recovers with a fresh server cascadeId
        let recoveredId = "v1/recovered-cloud-session-2"
        await engine.setNextResult(
            KmpSendMessageResult(
                resolvedCascadeId: recoveredId,
                dispatchedLive: true,
                queuedInOutbox: false
            )
        )
        store.composerDraftText = "Keep my draft!"
        store.retryLastFailedSend()

        // Preserves user's unrelated composer draft immediately
        XCTAssertEqual(store.composerDraftText, "Keep my draft!")

        for _ in 0..<40 {
            if store.activeCascadeId == recoveredId { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, recoveredId, "Non-optimistic recovered cascadeId must migrate activeCascadeId")
        XCTAssertEqual(store.activeRoute, .cascadeChat(recoveredId))
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == recoveredId }))
        XCTAssertNil(store.stepLoadErrorText)
        XCTAssertNil(store.activeFailedSend)
        let migratedSteps = store.stepsByCascadeId[recoveredId] ?? []
        XCTAssertEqual(
            migratedSteps.filter { $0.userInput == "Who is the most violent" }.count,
            1,
            "Retrying a failed send must not duplicate the user bubble"
        )
    }

    @MainActor
    func testMidFlightKmpSummaryStreamEchoDoesNotCancelActiveStepSyncOrStickSpinner() async throws {
        let engine = EchoingSlowStepKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18793",
            csrfToken: "csrf-echo-test",
            hostName: "Echo-MacBook"
        )
        XCTAssertTrue(connected)

        // 1. Even if background preload runs on Home and emits a summary echo, it must NOT fire forceSyncSteps
        try? await Task.sleep(nanoseconds: 120_000_000)
        let homeForceCalls = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(homeForceCalls, 0, "Background preload echo while on Home must NOT trigger redundant forceSyncSteps")

        // 2. Open a fresh uncached chat in foreground: during engine.syncSteps, KMP emits a hydrated summary
        // echo (stepCount 1 -> 2) right before returning 2 steps. Store MUST NOT cancel stepPollingTask or drop steps.
        let fgCid = "kmp-echo-fg-2"
        store.summaries.append(
            CascadeSummary(
                cascadeId: fgCid,
                title: "Foreground Historical Chat",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/code/app",
                status: .unspecified,
                stepCount: 1,
                updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
                isUnread: false
            )
        )
        store.selectCascade(fgCid)

        for _ in 0..<60 where (store.stepsByCascadeId[fgCid]?.count ?? 0) < 2 || store.isLoadingSteps {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertEqual(store.stepsByCascadeId[fgCid]?.count, 2, "Mid-flight KMP summary echo must not cancel and drop downloaded steps")
        XCTAssertFalse(store.isLoadingSteps, "Loading spinner must clear promptly once syncSteps returns")
        let fgSyncCalls = await engine.syncStepsCalls.filter { $0 == fgCid }.count
        let totalForceCalls = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(fgSyncCalls, 1, "Expected exactly 1 syncSteps call for foreground chat without self-cancellation")
        XCTAssertEqual(totalForceCalls, 0, "Summary echo matching downloaded step count must NOT trigger redundant forceSyncSteps")
    }

    @MainActor
    func testIdleUnspecifiedCachedConversationUsesZeroRttAndOfflineHandshakeClearsLoadingSpinner() async throws {
        let engine = SlowStepKmpEngineDouble()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-idle-zero-rtt-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18794",
            csrfToken: "csrf-idle-test",
            hostName: "Idle-MacBook"
        )
        XCTAssertTrue(connected)

        // Seed an IDLE (`.unspecified`) summary with cached steps and NO syncedStepsMarker (cold restart)
        let cid = "kmp-idle-unspecified-1"
        store.summaries.append(
            CascadeSummary(
                cascadeId: cid,
                title: "Historical idle chat",
                projectSlug: "ledger-svc",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .unspecified,
                stepCount: 2,
                hasResolvedTitle: true
            )
        )
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Hi"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Hello"))
        ]
        store.syncedStepsMarkerByCascadeId.removeValue(forKey: cid)

        let beforeCalls = await engine.syncStepsCalls.filter { $0 == cid }.count
        store.syncStepsForCascade(cid, pollUntilIdle: false)
        try? await Task.sleep(nanoseconds: 80_000_000)
        let afterCalls = await engine.syncStepsCalls.filter { $0 == cid }.count
        XCTAssertEqual(afterCalls, beforeCalls, "Settled IDLE (.unspecified) cached conversation must render in 0 RTT after cold restart")
        XCTAssertFalse(store.isLoadingSteps)

        // Simulate cold-start loading spinner active while connecting, then handshake resolves host offline
        store.activeCascadeId = "kmp-offline-chat"
        store.activeRoute = .cascadeChat("kmp-offline-chat")
        store.isLoadingSteps = true
        store.applyVerifiedLiveConnection(
            host: store.activeHost,
            client: AntigravityRPCClient(host: store.activeHost, csrfToken: "csrf-idle-test"),
            handshake: BackendHandshakeResult(
                latencyMs: 25,
                workspaces: [],
                summaries: [],
                isSelectedHostOnline: false
            )
        )
        XCTAssertFalse(store.isLoadingSteps, "Offline handshake resolution must clear cold-start isLoadingSteps spinner")
    }

    @MainActor
    func testColdStartWithAttachedKmpEngineDoesNotReturnFakeEmptyStepsBeforeHandshake() async throws {
        let engine = RecordingKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        defer { store.suspendNetworkingForBackground() }

        let cloudId = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing"
        store.summaries = [
            CascadeSummary(
                cascadeId: cloudId,
                title: "Xcode签名丢失原因分析",
                projectSlug: "venciallee/PocketAntigravity",
                workspaceUri: "cloud://venciallee/PocketAntigravity",
                branchName: "main",
                status: .done,
                stepCount: 5,
                currentStepIndex: 5,
                totalSteps: 5,
                updatedAt: Date(),
                relativeTimeLabel: "5m",
                statusSubtitle: "Done · 5 steps",
                isCloud: true,
                originHostName: "Antigravity",
                hasResolvedTitle: true
            )
        ]

        // 1. Pre-handshake connecting state with kmpEngine attached (just like AntigravityApp cold launch):
        // must keep `isLoadingSteps == true` and NOT invoke `kmpEngine.syncSteps` before handshake finishes.
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = true
        store.connectionLifecyclePhase = .connecting
        store.selectCascade(cloudId)
        try? await Task.sleep(nanoseconds: 80_000_000)

        let callsDuringConnect = await engine.syncStepsCalls.count
        XCTAssertEqual(callsDuringConnect, 0, "Pre-handshake cold start must not call kmpEngine.syncSteps while activeClient is nil")
        XCTAssertTrue(store.isLoadingSteps, "Uncached Cloud conversation must remain in loading state while connecting")
        XCTAssertNil(store.stepLoadErrorText)

        // 2. Once handshake settles with all Desktop Relay hosts offline (.offlineBackoff), Cloud conversations
        // hydrate directly via KMP Direct OnePlatform (`aicode.clients6.google.com`) without needing a live Mac!
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 1, nextRetrySeconds: 5)
        store.syncStepsForCascade(cloudId, pollUntilIdle: true, forceRefresh: true)
        for _ in 0..<40 where (store.stepsByCascadeId[cloudId] ?? []).isEmpty {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.stepsByCascadeId[cloudId]?.count, 2, "Cloud conversation must hydrate via KMP Direct OnePlatform even when all Desktop Macs are offline")
        XCTAssertFalse(store.isLoadingSteps)
        XCTAssertNil(store.stepLoadErrorText)

        // 3. Conversely, an uncached Local Desktop conversation while all Desktop Macs are offline
        // must surface explicit offline guidance instead of a silent blank screen.
        let localOfflineId = "local-mac-uncached-1"
        store.summaries.append(
            CascadeSummary(
                cascadeId: localOfflineId,
                title: "Local Mac Work",
                projectSlug: "mac-repo",
                workspaceUri: "file:///Users/dev/mac-repo",
                status: .done,
                stepCount: 4,
                isCloud: false,
                originInstanceUuid: "offline-mac-1",
                originHostName: "MacBook Pro"
            )
        )
        store.selectCascade(localOfflineId)
        for _ in 0..<40 where store.stepLoadErrorText == nil {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertFalse(store.isLoadingSteps)
        XCTAssertTrue(
            store.stepLoadErrorText?.lowercased().contains("offline") == true,
            "Uncached Local Mac conversation while Mac is offline must show offline guidance, got: \(String(describing: store.stepLoadErrorText))"
        )
    }

    @MainActor
    func testKmpIncrementalDeltaSyncAndLiveChatUpdateStatusReconciliation() async throws {
        let cid = "kmp-ios-delta-live-1"
        let baseDate = Date(timeIntervalSince1970: 1_740_000_000)
        let cachedSteps: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                createdAt: baseDate,
                userInput: "Question 0"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                createdAt: baseDate.addingTimeInterval(2),
                plannerResponse: PlannerResponsePayload(response: "Answer 1")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .userInput,
                status: .done,
                createdAt: baseDate.addingTimeInterval(4),
                userInput: "Follow up 2"
            )
        ]
        let deltaTail: [CascadeStep] = [
            cachedSteps[2],
            CascadeStep(
                cascadeId: cid,
                stepIndex: 3,
                type: .plannerResponse,
                status: .done,
                createdAt: baseDate.addingTimeInterval(6),
                plannerResponse: PlannerResponsePayload(response: "Delta Answer 3")
            )
        ]

        let engine = DeltaAndLiveStreamKmpEngineDouble(deltaToReturn: deltaTail)
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        let host = RemoteHostInstance(
            instanceId: "mac-delta-1",
            hostname: "MacBook Pro",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42421")!,
            isOnline: true
        )
        store.activeHost = host
        store.hosts = [host]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Question 0",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/app",
                status: .inProgress,
                stepCount: 4,
                updatedAt: baseDate.addingTimeInterval(6),
                originInstanceUuid: "mac-delta-1",
                originHostName: "MacBook Pro"
            )
        ]
        store.stepsByCascadeId[cid] = cachedSteps
        store.activeCascadeId = cid

        // 1. Syncing with cached 3 steps must use fetchBinaryStepDelta(startIndex: 2) and skip full syncSteps!
        store.syncStepsForCascade(cid, pollUntilIdle: false)
        for _ in 0..<40 {
            if (store.stepsByCascadeId[cid]?.count ?? 0) == 4 { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let deltaOffsets = await engine.deltaStartIndices
        let fullCalls = await engine.fullSyncCalls
        XCTAssertEqual(deltaOffsets, [2], "Cold-start incremental sync must request delta starting at anchor stepIndex 2")
        XCTAssertEqual(fullCalls, 0, "Successful incremental delta must avoid full syncSteps reload")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 4)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Delta Answer 3")

        // 2. Real-time KmpLiveChatUpdate preserves cached prefix on tail slice and updates live runStatus immediately
        let tailSliceUpdate = KmpLiveChatUpdate(
            cascadeId: cid,
            steps: [
                CascadeStep(
                    cascadeId: cid,
                    stepIndex: 4,
                    type: .plannerResponse,
                    status: .inProgress,
                    createdAt: baseDate.addingTimeInterval(8),
                    plannerResponse: PlannerResponsePayload(response: "Streaming token...")
                )
            ],
            totalLength: 5,
            runStatus: "CASCADE_RUN_STATUS_RUNNING",
            isSnapshotComplete: false
        )
        store.applyKmpLiveChatUpdate(tailSliceUpdate)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 5, "Tail slice must merge onto cached prefix without dropping steps 0..3")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.first?.userInput, "Question 0")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Streaming token...")
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == cid })?.status, .inProgress)
        XCTAssertFalse(store.isLoadingSteps)
    }

    @MainActor
    func testNewCloudConversationSurvivesSyncLagAndPreservesSendErrorAndPhotoOutbox() async throws {
        let realCloudCid = "v1/default/jetski_remote_agents_3p_devbox/new-cloud-photo-chat"
        let engine = SendRecoveryKmpEngineDouble()
        await engine.setNextResult(
            KmpSendMessageResult(
                resolvedCascadeId: realCloudCid,
                dispatchedLive: false,
                queuedInOutbox: false,
                errorMessage: "HTTP 413: payload too large"
            )
        )

        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-cloud-send-guard-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        let cloudProj = ProjectWorkspace(
            id: "proj-pocket-cloud",
            name: "venciallee/PocketAntigravity",
            pathDisplay: "cloud://venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: "main",
            isExpandedInHome: true,
            cloudProjectId: "proj-pocket-cloud"
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "relay-cloud-guard",
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/relay-cloud-guard")!,
            isOnline: true
        )
        store.hosts = [store.activeHost]
        store.projects = [cloudProj]

        let photoChip = ComposerAttachmentChip(
            id: "photo-guard-1",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/1/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 16,
            inlineBase64Data: "iVBORw0KGgo="
        )
        _ = store.createConversationInProject(
            cloudProj.id,
            title: "顶部的刘海是53/53是什么",
            initialPrompt: "顶部的刘海是53/53是什么",
            initialAttachments: [photoChip],
            isCloudOverride: true
        )

        // Wait for failed send migration (`cas-*` -> `realCloudCid`) & error banner
        for _ in 0..<40 {
            if store.activeCascadeId == realCloudCid && store.stepLoadErrorText != nil { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, realCloudCid)
        XCTAssertNotNil(store.stepLoadErrorText, "Failed send must display an actionable error banner")
        XCTAssertNotNil(store.activeFailedSend)
        XCTAssertEqual(store.activeFailedSend?.attachments.first?.label, "photo-1.jpg")

        // 1. Triggering syncStepsForCascade (as SwiftUI `.task(id: store.activeCascadeId)` does) MUST NOT wipe the send error!
        store.syncStepsForCascade(realCloudCid, pollUntilIdle: false)
        try? await Task.sleep(nanoseconds: 80_000_000)
        XCTAssertNotNil(store.stepLoadErrorText, "syncStepsForCascade must not wipe an active failed-send banner")

        // 2. A Cloud summary refresh that does not yet list `realCloudCid` MUST preserve `activeSummary` (never falling back to "Conversation")!
        store.hostRefreshExecutorOverrideForTesting = { _ in
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [cloudProj],
                refreshedCloud: true
            )
        }
        _ = await store.refreshConversationsForHostScope(.antigravityCloud, forceFullSync: true)
        let activeSummary = try XCTUnwrap(store.activeSummary, "Newly created Cloud conversation must not be dropped by summary sync lag")
        XCTAssertEqual(activeSummary.cascadeId, realCloudCid)
        XCTAssertEqual(activeSummary.title, "顶部的刘海是53/53是什么")
        XCTAssertTrue(activeSummary.isCloud)

        // 3. OutboxEntry Codable round-trip preserves attachments & Cloud routing metadata
        let outboxEntry = OutboxEntry(
            cascadeId: "cas-offline-1",
            kind: .userMessage,
            messageText: "Queued photo turn",
            attachments: [photoChip],
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            isCloud: true,
            cloudProjectId: "proj-pocket-cloud",
            permissionPresetRaw: AgentPermissionPreset.turbo.rawValue,
            isOptimisticDraft: true
        )
        let encoded = try JSONEncoder().encode(outboxEntry)
        let decoded = try JSONDecoder().decode(OutboxEntry.self, from: encoded)
        XCTAssertEqual(decoded.attachments.first?.inlineBase64Data, "iVBORw0KGgo=")
        XCTAssertEqual(decoded.isCloud, true)
        XCTAssertEqual(decoded.cloudProjectId, "proj-pocket-cloud")
        XCTAssertTrue(decoded.isOptimisticDraft)
    }

    @MainActor
    func testConcurrentSummaryStreamAndDuplicateCascadeIdsNeverCrashWithSIGTRAP() async throws {
        let engine = EchoingSlowStepKmpEngineDouble()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-dup-sigtrap-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )

        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:42100",
            csrfToken: "test-csrf",
            hostName: "MacBook Pro"
        )
        XCTAssertTrue(connected)

        // Deliberately inject a duplicate `cascadeId` entry (mirroring concurrent StartCascade + summary stream race)
        let dupOld = CascadeSummary(
            cascadeId: "kmp-echo-1",
            title: "Stale duplicate",
            projectSlug: "app",
            workspaceUri: "file:///Users/dev/code/app",
            status: .unspecified,
            stepCount: 1,
            updatedAt: Date(timeIntervalSince1970: 1_699_999_000)
        )
        store.summaries.append(dupOld)
        XCTAssertEqual(store.summaries.filter { $0.cascadeId == "kmp-echo-1" }.count, 2)

        // Trigger summary stream emission (`AntigravitySessionStore.swift:795` -> `startKmpSummarySubscriptionIfNeeded`)
        store.syncStepsForCascade("kmp-echo-1", pollUntilIdle: false)
        for _ in 0..<40 {
            let matching = store.summaries.filter { $0.cascadeId == "kmp-echo-1" }
            if matching.count == 1 && matching[0].stepCount == 2 { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let afterStream = store.summaries.filter { $0.cascadeId == "kmp-echo-1" }
        XCTAssertEqual(afterStream.count, 1, "Summary stream merge must deduplicate duplicate cascadeIds without SIGTRAP")
        XCTAssertEqual(afterStream.first?.stepCount, 2)

        // Also inject duplicates again and run scoped host refresh (`NavigationAndHome.swift:959`)
        store.summaries.append(dupOld)
        store.hostRefreshExecutorOverrideForTesting = { _ in
            ScopedWorkspaceSyncResult(
                workspaces: [WorkspaceInfo(workspaceUri: "file:///Users/dev/code/app", displayName: "app", activeBranch: "main")],
                summaries: [
                    CascadeSummary(
                        cascadeId: "kmp-echo-1",
                        title: "Historical Chat",
                        projectSlug: "app",
                        workspaceUri: "file:///Users/dev/code/app",
                        status: .done,
                        stepCount: 3,
                        updatedAt: Date(timeIntervalSince1970: 1_700_000_500)
                    )
                ],
                cloudProjects: [],
                refreshedCloud: false
            )
        }
        _ = await store.refreshConversationsForHostScope(.allHosts, forceFullSync: true)
        let afterRefresh = store.summaries.filter { $0.cascadeId == "kmp-echo-1" }
        XCTAssertEqual(afterRefresh.count, 1, "Scoped refresh merge must never crash on duplicate cascadeIds")
        XCTAssertEqual(afterRefresh.first?.stepCount, 3)
    }

    @MainActor
    func testLiveChatUpdatePreservesValidTimestampsAndDurationGuardsEpochZero() async throws {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("ag-live-ts-\(UUID().uuidString)", isDirectory: true)
            ),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        let cid = "cas-ts-stable"
        let knownDate = Date(timeIntervalSince1970: 1_740_000_000)
        let original = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .plannerResponse,
            status: .done,
            createdAt: knownDate,
            plannerResponse: PlannerResponsePayload(response: "Completed response")
        )
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = [original]

        // Incoming stream echo omits timestamp (`Date(timeIntervalSince1970: 0)`): must preserve valid timestamp
        // so `existing == normalizedMergedSteps` and avoids redundant UI re-renders.
        let echoWithEpochZero = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .plannerResponse,
            status: .done,
            createdAt: Date(timeIntervalSince1970: 0),
            plannerResponse: PlannerResponsePayload(response: "Completed response")
        )
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [echoWithEpochZero],
                totalLength: 1,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        XCTAssertEqual(store.stepsByCascadeId[cid]?.first?.createdAt, knownDate)

        // Mixed epoch-0 and real timestamps in an evidence group must not yield multi-year durations.
        let mixedSteps = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .viewFile,
                status: .done,
                createdAt: Date(timeIntervalSince1970: 0),
                viewFile: ViewFilePayload(fileUri: "file:///a.swift")
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .viewFile,
                status: .done,
                createdAt: knownDate,
                viewFile: ViewFilePayload(fileUri: "file:///b.swift")
            )
        ]
        XCTAssertEqual(mixedSteps.resolveWorkedDurationSeconds(), 1)
    }

    @MainActor
    func testPartialTailSlicePreservesCachedPrefixAndZeroStepCountCloudCacheHitsZeroRtt() async throws {
        let cid = "v1/default/jetski_remote_agents_3p_devbox/cloud-cache-ios"
        let cachedPrefix: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Initial prompt"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Initial reply")),
            CascadeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, userInput: "Follow-up")
        ]
        let tailSlice: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, userInput: "Follow-up"),
            CascadeStep(cascadeId: cid, stepIndex: 3, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Follow-up reply"))
        ]

        let merged = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: cachedPrefix,
            incoming: tailSlice
        )
        XCTAssertEqual(merged.map(\.stepIndex), [0, 1, 2, 3], "Partial tail slice must never drop cached earlier history steps")
        XCTAssertEqual(merged[0].userInput, "Initial prompt")
        XCTAssertEqual(merged[3].plannerResponse?.response, "Follow-up reply")

        // Authoritative full snapshot starting at stepIndex 0 (e.g. revert) replaces cleanly
        let reverted = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: merged,
            incoming: Array(merged.prefix(2))
        )
        XCTAssertEqual(reverted.map(\.stepIndex), [0, 1])

        // Cloud summary with stepCount == 0 reuses 0-RTT cache when updatedAt matches synced marker
        let store = AntigravitySessionStore.makeLiveStore()
        let syncedAt = Date(timeIntervalSince1970: 1_740_000_500)
        let cloudSummary = CascadeSummary(
            cascadeId: cid,
            title: "Image And Message Send Failure",
            projectSlug: "venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            status: .done,
            stepCount: 0,
            updatedAt: syncedAt,
            isCloud: true,
            hasResolvedTitle: true
        )
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: merged, summary: cloudSummary),
            "Without a synced marker, stepCount == 0 should still verify freshness"
        )
        store.syncedStepsMarkerByCascadeId[cid] = (stepCount: merged.count, updatedAt: syncedAt)
        XCTAssertTrue(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: merged, summary: cloudSummary),
            "With matching synced updatedAt marker, settled Cloud summary with stepCount == 0 must hit 0-RTT cache"
        )
        let newerSummary = CascadeSummary(
            cascadeId: cid,
            title: "Image And Message Send Failure",
            projectSlug: "venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            status: .done,
            stepCount: 0,
            updatedAt: syncedAt.addingTimeInterval(60),
            isCloud: true,
            hasResolvedTitle: true
        )
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: merged, summary: newerSummary),
            "When Cloud summary updatedAt advances, cache must refresh"
        )
    }

    @MainActor
    func testKmpStepSyncNeverPoisonsRelayOnlineStateFromStaleSwiftRpcClient() async throws {
        let hostUuid = "uuid-mbp01a2b3c-v2"
        let hostName = "mbp01a2b3c-dark-ray"
        let cid = "cid-voice-retry-bug"
        let remoteSteps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Turn 1"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Turn 1 reply")),
            CascadeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, userInput: "好的，一起修")
        ]
        let engine = ConnectionRecoveryKmpEngineDouble(stepsToReturn: remoteSteps)
        let relayHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = relayHost
        store.hosts = [relayHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: hostName, status: .connected)
        ]

        // Seed the unused Swift rpcClient with a frozen STALE `.disconnected` snapshot
        // (matching what applyOfflinePairedSession writes on cold start).
        let staleSwiftClient = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test; SID=test",
            resolvedInstanceUuid: hostUuid
        )
        await staleSwiftClient.seedRelayState(
            resolvedInstanceUuid: hostUuid,
            authUser: "0",
            relayApiKey: nil,
            relayInstances: [
                RelayInstanceInfo(uuid: hostUuid, name: hostName, status: .disconnected)
            ],
            cloudConversationIds: []
        )
        store.rpcClient = staleSwiftClient

        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "语音输入删除后重试 Bug",
                projectSlug: "PocketAntigravity",
                workspaceUri: "file:///Users/dev/PocketAntigravity",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)

        store.syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
        for _ in 0..<40 {
            if await engine.startedLiveChatStreamIds.contains(cid) && (store.stepsByCascadeId[cid]?.count ?? 0) == 3 {
                break
            }
            try await Task.sleep(nanoseconds: 20_000_000)
        }

        XCTAssertTrue(
            store.isLocalHostOnline(instanceId: hostUuid, hostname: hostName),
            "KMP step sync MUST NOT poison availableRelayInstances to .disconnected from stale unused Swift rpcClient"
        )
        XCTAssertEqual(store.availableRelayInstances.first?.status, .connected)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 3)
        let startedStreams = await engine.startedLiveChatStreamIds
        XCTAssertTrue(
            startedStreams.contains(cid),
            "Live chat stream must start instead of aborting on false isTargetHostOffline"
        )
    }

    @MainActor
    func testKmpConnectionStateStreamHealsOfflineHostReflectsStreamHealthAndFlushesQueue() async throws {
        let hostUuid = "uuid-mbp01a2b3c-v2"
        let hostName = "mbp01a2b3c-dark-ray"
        let cid = "cid-voice-retry-recovery"
        let pcUpdatedSteps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Turn 1"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Turn 1 reply")),
            CascadeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, userInput: "好的，一起修"),
            CascadeStep(cascadeId: cid, stepIndex: 3, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "已修复完成"))
        ]
        let engine = ConnectionRecoveryKmpEngineDouble(stepsToReturn: pcUpdatedSteps)
        let offlineHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: false
        )
        let store = AntigravitySessionStore.makeLiveStore()
        store.kmpEngine = engine
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isDeviceNetworkReachable = true
        store.activeHost = offlineHost
        store.hosts = [offlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: hostName, status: .disconnected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "语音输入删除后重试 Bug",
                projectSlug: "PocketAntigravity",
                workspaceUri: "file:///Users/dev/PocketAntigravity",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: hostName,
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId[cid] = Array(pcUpdatedSteps.prefix(2))
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.enqueueFollowUpMessage("预期")
        store.composerDraftText = "正在输入的新草稿"

        // Start KMP streams while engine reports underlying Jetbox stream unhealthy
        engine.setSummaryStreamHealthy(false)
        store.startKmpSummarySubscriptionIfNeeded()
        engine.yieldSummary(store.summaries)
        try await Task.sleep(nanoseconds: 40_000_000)

        XCTAssertFalse(
            store.isSummaryStreamHealthy,
            "isSummaryStreamHealthy must reflect real KMP stream health instead of staying true after initial StateFlow replay"
        )
        engine.setSummaryStreamHealthy(true)
        XCTAssertTrue(store.isSummaryStreamHealthy)

        // While host is offline, flushNextQueuedMessageIfIdle MUST keep the queued follow-up safe
        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(store.queuedMessages.map(\.text), ["预期"])

        // Now KMP's ConnectionDomainStore recovers the host back online -> Swift must heal,
        // force-sync the cached conversation, flush `"预期"`, AND preserve the user's draft!
        engine.yieldConnectionState(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: true,
                isConnecting: false,
                activeHostInstanceId: hostUuid,
                activeHostName: hostName,
                activeHostIsOnline: true,
                isCloudRelay: true,
                availableRelayInstances: [
                    RelayInstanceInfo(uuid: hostUuid, name: hostName, status: .connected)
                ],
                lastPingLatencyMs: 85
            )
        )

        for _ in 0..<60 {
            let sent = await engine.sentMessages
            let forceCount = await engine.forceSyncCalls
            if store.isLiveBackendConnected && forceCount >= 1 && sent.contains("预期") {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertTrue(store.isLiveBackendConnected)
        XCTAssertTrue(store.isLocalHostOnline(instanceId: hostUuid, hostname: hostName))
        let forceCalls = await engine.forceSyncCalls
        XCTAssertGreaterThanOrEqual(forceCalls, 1, "Reconnect must forceSyncSteps even when Turn 1 is already cached")
        let sent = await engine.sentMessages
        XCTAssertTrue(sent.contains("预期"), "Queued follow-up must auto-flush once host recovers online and idle")
        XCTAssertTrue(store.queuedMessages.isEmpty)
        XCTAssertEqual(
            store.composerDraftText,
            "正在输入的新草稿",
            "Auto-flushing a queued follow-up must never overwrite the user's in-progress composer draft"
        )
    }

    @MainActor
    func testSameHostFamilyUuidRotationKeepsHostOnlineAndMigratesSummaryOrigin() {
        let oldUuid = "uuid-old-mbp01a2b3c-v2"
        let newUuid = "uuid-new-mbp01a2b3c-v2"
        let otherUuid = "uuid-office-imac-v2"
        let store = AntigravitySessionStore.makeLiveStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = RemoteHostInstance(
            instanceId: oldUuid,
            hostname: "mbp01a2b3c-dark-ray",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(oldUuid)")!,
            isOnline: true
        )
        store.summaries = [
            CascadeSummary(
                cascadeId: "cid-rotated",
                title: "语音输入删除后重试 Bug",
                projectSlug: "PocketAntigravity",
                workspaceUri: "file:///Users/dev/PocketAntigravity",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: oldUuid,
                originHostName: "mbp01a2b3c-dark-ray",
                hasResolvedTitle: true
            )
        ]

        // ListInstances retains the old DISCONNECTED UUID alongside the new CONNECTED instance on the same Mac.
        let rotatedInstances = [
            RelayInstanceInfo(uuid: oldUuid, name: "mbp01a2b3c-dark-ray", status: .disconnected),
            RelayInstanceInfo(uuid: newUuid, name: "mbp01a2b3c-bright-sky", status: .connected),
            RelayInstanceInfo(uuid: otherUuid, name: "Office iMac", status: .disconnected)
        ]
        store.availableRelayInstances = rotatedInstances

        XCTAssertTrue(
            store.isLocalHostOnline(instanceId: oldUuid, hostname: "mbp01a2b3c-dark-ray"),
            "Same physical Mac with rotated Relay UUID must remain Online when its host family is CONNECTED"
        )
        XCTAssertFalse(
            store.isLocalHostOnline(instanceId: otherUuid, hostname: "Office iMac"),
            "Unrelated disconnected Mac must remain Offline"
        )

        store.syncRelayInstancesToHosts(
            rotatedInstances,
            preferredActiveInstance: rotatedInstances[1],
            persistKeychainIfChanged: false
        )
        XCTAssertEqual(store.summaries.first?.originInstanceUuid, newUuid)
        XCTAssertEqual(store.summaries.first?.originHostName, "mbp01a2b3c-bright-sky")
    }

    @MainActor
    func testSyncStepsWithKmpEngineNeverRevertsLiveRelayStatusesToStaleSwiftRpcClientSnapshot() async throws {
        XCTAssertEqual(ConnectionPowerPolicy.relayTopologyHeartbeatInterval(isLowPowerMode: false, isExpensiveNetwork: false), 15.0)
        XCTAssertEqual(ConnectionPowerPolicy.relayTopologyHeartbeatInterval(isLowPowerMode: false, isExpensiveNetwork: true), 25.0)
        XCTAssertEqual(ConnectionPowerPolicy.relayTopologyHeartbeatInterval(isLowPowerMode: true, isExpensiveNetwork: false), 30.0)
        XCTAssertEqual(ConnectionPowerPolicy.relayTopologyHeartbeatInterval(isLowPowerMode: true, isExpensiveNetwork: true), 50.0)

        let darkRayUuid = "dark-ray-uuid-v2"
        let macMiniUuid = "mac-mini-uuid-v2"
        let vencialUuid = "venciallee-uuid-v2"
        let cascadeId = "relay-live-status-check-1"

        let initialInstances = [
            RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .connected),
            RelayInstanceInfo(uuid: macMiniUuid, name: "devstation-mac-mini", version: "2.36.0", status: .disconnected),
            RelayInstanceInfo(uuid: vencialUuid, name: "Venciallee", version: "2.36.0", status: .connected)
        ]
        let updatedInstances = [
            RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .connected),
            RelayInstanceInfo(uuid: macMiniUuid, name: "devstation-mac-mini", version: "2.36.0", status: .connected),
            RelayInstanceInfo(uuid: vencialUuid, name: "Venciallee", version: "2.36.0", status: .disconnected)
        ]

        let double = RelayStatusSyncKmpEngineDouble(
            initialInstances: initialInstances,
            probeInstances: updatedInstances,
            cascadeId: cascadeId
        )
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: double)

        let ok = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/\(darkRayUuid)",
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: darkRayUuid,
            hostName: "mbp01a2b3c-dark-ray"
        )
        XCTAssertTrue(ok)
        XCTAssertFalse(store.isLocalHostOnline(instanceId: macMiniUuid, hostname: "devstation-mac-mini"))
        XCTAssertTrue(store.isLocalHostOnline(instanceId: vencialUuid, hostname: "Venciallee"))

        // 1. Live KMP probe updates relay roster (macMini -> Online, Venciallee -> Offline),
        //    while the unused Swift rpcClient still holds the launch-time seeded snapshot.
        await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
        XCTAssertTrue(store.isLocalHostOnline(instanceId: macMiniUuid, hostname: "devstation-mac-mini"))
        XCTAssertFalse(store.isLocalHostOnline(instanceId: vencialUuid, hostname: "Venciallee"))

        // 2. Syncing steps for a conversation via KMP MUST NOT overwrite availableRelayInstances
        //    with the stale launch-time Swift rpcClient snapshot!
        store.selectCascade(cascadeId)
        store.syncStepsForCascade(cascadeId, pollUntilIdle: false, forceRefresh: true)
        for _ in 0..<40 {
            if !(store.stepsByCascadeId[cascadeId] ?? []).isEmpty { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertFalse((store.stepsByCascadeId[cascadeId] ?? []).isEmpty)
        XCTAssertTrue(
            store.isLocalHostOnline(instanceId: macMiniUuid, hostname: "devstation-mac-mini"),
            "syncStepsForCascade must not revert live KMP Online status back to stale launch-time rpcClient cache"
        )
        XCTAssertFalse(
            store.isLocalHostOnline(instanceId: vencialUuid, hostname: "Venciallee"),
            "syncStepsForCascade must not resurrect offline peer from stale launch-time rpcClient cache"
        )

        // 3. Throttled refreshAvailableRelayHostsIfStale skips duplicate probes within minIntervalSeconds
        let countBeforeThrottle = await double.probeCount
        await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: 60.0, verifyEndToEnd: false)
        let countAfterThrottle = await double.probeCount
        XCTAssertEqual(countAfterThrottle, countBeforeThrottle)
        await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: 0.0, verifyEndToEnd: false)
        let countAfterStale = await double.probeCount
        XCTAssertEqual(countAfterStale, countBeforeThrottle + 1)

        // 4. Active Cloud Relay host stream offline snapshot marks activeHost offline immediately
        double.emitConnectionSnapshot(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isConnecting: false,
                activeHostInstanceId: darkRayUuid,
                activeHostName: "mbp01a2b3c-dark-ray",
                activeHostIsOnline: false,
                isCloudRelay: true,
                availableRelayInstances: updatedInstances,
                lastPingLatencyMs: 28
            )
        )
        for _ in 0..<30 {
            if !store.isLiveBackendConnected { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertFalse(store.activeHost.isOnline)
        XCTAssertEqual(store.lastPingLatencyMs, 28)
    }

    @MainActor
    func testLocalProjectionStoreLegacyMigrationAndBoundedStepLruEviction() async throws {
        let fm = FileManager.default
        let legacyBase = fm.temporaryDirectory.appendingPathComponent("AgLegacyCaches-\(UUID().uuidString)", isDirectory: true)
        let durableBase = fm.temporaryDirectory.appendingPathComponent("AgAppSupport-\(UUID().uuidString)", isDirectory: true)
        defer {
            try? fm.removeItem(at: legacyBase)
            try? fm.removeItem(at: durableBase)
        }

        // 1. Seed steps + host shard in legacy directory, then initialize durable store pointing at legacy migration source
        let legacyStore = LocalProjectionStore(storageDirectory: legacyBase)
        let migratedStep = CascadeStep(
            cascadeId: "cid-migrated",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Persisted before upgrade"
        )
        await legacyStore.saveProjectedSteps([migratedStep], for: "cid-migrated")
        await legacyStore.saveHostProjection(
            HostProjectionSnapshot(
                hostKey: "host:dark-ray",
                instanceId: "dark-ray",
                hostname: "mbp01a2b3c-dark-ray",
                isCloud: false,
                summaries: [],
                projects: []
            )
        )

        let durableStore = LocalProjectionStore(
            storageDirectory: durableBase,
            legacyMigrationSourceDirectory: legacyBase,
            maxInMemoryStepCascades: 4,
            maxPersistedStepFiles: 4,
            maxPersistedStepsBytes: 1024 * 1024
        )
        let migratedLoaded = await durableStore.loadProjectedSteps(cascadeId: "cid-migrated")
        XCTAssertEqual(migratedLoaded.count, 1, "Legacy Caches step file must migrate seamlessly to durable storage")
        XCTAssertEqual(migratedLoaded.first?.userInput, "Persisted before upgrade")
        let migratedHosts = await durableStore.loadAllHostProjections()
        XCTAssertEqual(migratedHosts.map(\.hostKey), ["host:dark-ray"])

        // 2. Write 5 more step files (exceeding maxPersistedStepFiles = 4) with distinct modification times
        //    and confirm oldest unaccessed file is evicted while the most recently saved files survive.
        for idx in 1...5 {
            let cid = "cid-lru-\(idx)"
            let step = CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Turn \(idx)"
            )
            try await Task.sleep(nanoseconds: 25_000_000)
            await durableStore.saveProjectedSteps([step], for: cid)
        }

        let freshReader = LocalProjectionStore(
            storageDirectory: durableBase,
            maxInMemoryStepCascades: 4,
            maxPersistedStepFiles: 4,
            maxPersistedStepsBytes: 1024 * 1024
        )
        let projDir = durableBase.appendingPathComponent("AntigravityProjections", isDirectory: true)
        let remainingStepFiles = (try? fm.contentsOfDirectory(atPath: projDir.path))?
            .filter { $0.hasPrefix("steps_") && $0.hasSuffix(".json") } ?? []
        XCTAssertLessThanOrEqual(remainingStepFiles.count, 4, "Bounded disk LRU must keep persisted step files within cap")
        let latestLoaded = await freshReader.loadProjectedSteps(cascadeId: "cid-lru-5")
        XCTAssertEqual(latestLoaded.count, 1, "Most recently cached conversation must be retained on disk")
    }

    @MainActor
    func testCloudRelayBackgroundPreloadWarmsLocalMacStepsAndSkipsCloudAndConstrainedNetworks() async throws {
        let darkRayUuid = "dark-ray-preload-ios"
        let localCid = "local-ios-preload-1"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-ios-no-preload"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AgRelayPreload-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let double = RelayStatusSyncKmpEngineDouble(
            initialInstances: [
                RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .connected)
            ],
            probeInstances: [
                RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .disconnected)
            ],
            cascadeId: localCid
        )
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            kmpEngine: double
        )
        // 1. Start on cellular/constrained network: handshake + preload must NOT speculatively fetch titled local steps
        store.isNetworkExpensiveOrConstrained = true
        let ok = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/\(darkRayUuid)",
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: darkRayUuid,
            hostName: "mbp01a2b3c-dark-ray"
        )
        XCTAssertTrue(ok)

        // Add a Cloud conversation AND an oversized 674-step local conversation alongside the lightweight local Mac conversation
        let giantLocalCid = "giant-local-674-steps"
        store.summaries.append(
            CascadeSummary(
                cascadeId: giantLocalCid,
                title: "Giant Local History",
                projectSlug: "sample_app_ai",
                workspaceUri: "file:///Users/dev/sample_app_ai",
                status: .done,
                stepCount: 674,
                isCloud: false,
                originInstanceUuid: darkRayUuid,
                originHostName: "mbp01a2b3c-dark-ray",
                hasResolvedTitle: true
            )
        )
        store.summaries.append(
            CascadeSummary(
                cascadeId: cloudCid,
                title: "Cloud Task",
                projectSlug: "cloud-repo",
                workspaceUri: "cloud://cloud-repo",
                status: .done,
                stepCount: 3,
                isCloud: true,
                originHostName: "Antigravity",
                hasResolvedTitle: true
            )
        )

        store.scheduleConversationPreload()
        try await Task.sleep(nanoseconds: 80_000_000)
        let preloadsOnCellular = await double.preloadCalls
        XCTAssertTrue(preloadsOnCellular.isEmpty, "Constrained/cellular network must skip speculative Cloud Relay step preload")

        // 2. On Wi-Fi + normal power, Cloud Relay preloads recent lightweight local Mac steps to disk and skips Cloud & oversized 674-step chats
        store.isNetworkExpensiveOrConstrained = false
        store.scheduleConversationPreload()
        for _ in 0..<60 {
            let calls = await double.preloadCalls
            if calls.contains(localCid) && !(store.stepsByCascadeId[localCid] ?? []).isEmpty {
                break
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        let preloadsOnWifi = await double.preloadCalls
        XCTAssertTrue(preloadsOnWifi.contains(localCid), "Wi-Fi Cloud Relay preload must warm recent local Mac conversation")
        XCTAssertFalse(preloadsOnWifi.contains(cloudCid), "Cloud Relay preload must never speculatively fetch Cloud conversations")
        XCTAssertFalse(preloadsOnWifi.contains(giantLocalCid), "Cloud Relay preload must skip oversized >120-step trajectories to avoid head-of-line blocking")

        // Wait briefly for disk write, then take Mac offline and verify offline opening serves cached steps with zero error
        let diskCached = await projectionStore.loadProjectedSteps(cascadeId: localCid)
        XCTAssertEqual(diskCached.count, 2)
        await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
        XCTAssertFalse(store.isLocalHostOnline(instanceId: darkRayUuid, hostname: "mbp01a2b3c-dark-ray"))
        store.stepsByCascadeId.removeValue(forKey: localCid)
        store.selectCascade(localCid)
        for _ in 0..<60 where (store.stepsByCascadeId[localCid] ?? []).isEmpty {
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertEqual(store.stepsByCascadeId[localCid]?.count, 2)
        XCTAssertNil(store.stepLoadErrorText)
    }

    @MainActor
    func testOfflinePeerReconnectDuringRelayProbeAutoSyncsActiveConversation() async throws {
        let onlineMacUuid = "online-mac-peer-ios"
        let darkRayUuid = "dark-ray-peer-ios"
        let darkRayCid = "dark-ray-uncached-ios-1"

        let double = RelayStatusSyncKmpEngineDouble(
            initialInstances: [
                RelayInstanceInfo(uuid: onlineMacUuid, name: "mac-online", version: "2.36.0", status: .connected),
                RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .disconnected)
            ],
            probeInstances: [
                RelayInstanceInfo(uuid: onlineMacUuid, name: "mac-online", version: "2.36.0", status: .connected),
                RelayInstanceInfo(uuid: darkRayUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .connected)
            ],
            cascadeId: "other-chat"
        )
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: double)
        let ok = await store.connectCloudRelay(
            relayURLString: "https://antigravity.google.com/r/\(onlineMacUuid)",
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid: onlineMacUuid,
            hostName: "mac-online"
        )
        XCTAssertTrue(ok)

        store.summaries.append(
            CascadeSummary(
                cascadeId: darkRayCid,
                title: "Resolving Git Merge Conflicts",
                projectSlug: "sample_app_ai",
                workspaceUri: "file:///Users/dev/sample_app_ai",
                status: .done,
                stepCount: 2,
                isCloud: false,
                originInstanceUuid: darkRayUuid,
                originHostName: "mbp01a2b3c-dark-ray",
                hasResolvedTitle: true
            )
        )
        store.activeRoute = .cascadeChat(darkRayCid)
        store.activeCascadeId = darkRayCid
        store.stepLoadErrorText = "mbp01a2b3c-dark-ray is currently offline and this conversation has not been cached on this device yet."
        XCTAssertFalse(store.isLocalHostOnline(instanceId: darkRayUuid, hostname: "mbp01a2b3c-dark-ray"))

        // Peer Mac comes back online during ListInstances probe -> active chat auto-syncs & clears offline error!
        await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
        for _ in 0..<60 where (store.stepsByCascadeId[darkRayCid] ?? []).isEmpty {
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertTrue(store.isLocalHostOnline(instanceId: darkRayUuid, hostname: "mbp01a2b3c-dark-ray"))
        XCTAssertEqual(store.stepsByCascadeId[darkRayCid]?.count, 2, "Peer reconnect probe must auto-load viewed uncached conversation")
        XCTAssertNil(store.stepLoadErrorText, "Auto-load on peer reconnect must clear offline error text")
    }

    @MainActor
    func testKmpConnectionStateSnapshotBridgesDecoupledCloudOnlyOnlineState() async throws {
        let macUuid = "uuid-cloud-only-mac-1"
        let offlineInst = RelayInstanceInfo(uuid: macUuid, name: "Mac Mini", version: "2.36.0", status: .disconnected)
        let double = RelayStatusSyncKmpEngineDouble(
            initialInstances: [offlineInst],
            probeInstances: [offlineInst],
            cascadeId: "cas-cloud-only-1"
        )
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: double)
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.activeHost = RemoteHostInstance(
            instanceId: macUuid,
            hostname: "Mac Mini",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(macUuid)")!,
            isOnline: true
        )
        store.hosts = [store.activeHost]
        store.selectedHostScope = AgentsHostFilterScope.allHosts
        store.startKmpConnectionStateSubscriptionIfNeeded()

        double.emitConnectionSnapshot(
            KmpConnectionStateSnapshot(
                hasPairedBackend: true,
                isConnected: false,
                isCloudOnline: true,
                isConnecting: false,
                activeHostInstanceId: macUuid,
                activeHostName: "Mac Mini",
                activeHostIsOnline: false,
                isCloudRelay: true,
                availableRelayInstances: [
                    RelayInstanceInfo(uuid: macUuid, name: "Mac Mini", version: "2.36.0", status: .disconnected)
                ],
                lastPingLatencyMs: 36
            )
        )

        for _ in 0..<40 {
            if !store.isLiveBackendConnected && store.isCloudOnlyConnected { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }

        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertFalse(store.activeHost.isOnline)
        XCTAssertTrue(store.isCloudOnline)
        XCTAssertTrue(store.isCloudOnlyConnected)
        XCTAssertEqual(store.connectionStatusText, "Cloud Online · Local hosts offline")
        XCTAssertNil(store.connectionErrorText)

        let cloudSummary = CascadeSummary(
            cascadeId: "cas-cloud-only-1",
            title: "Cloud Task",
            projectSlug: "PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            status: .pending,
            stepCount: 1,
            isCloud: true,
            originInstanceUuid: "cloud:aicode",
            originHostName: "Antigravity"
        )
        let localSummary = CascadeSummary(
            cascadeId: "cas-local-offline-1",
            title: "Local Mac Task",
            projectSlug: "PocketAntigravity",
            workspaceUri: "file:///Users/dev/PocketAntigravity",
            status: .pending,
            stepCount: 1,
            isCloud: false,
            originInstanceUuid: macUuid,
            originHostName: "Mac Mini"
        )
        XCTAssertTrue(store.isSummaryHostOnline(cloudSummary))
        XCTAssertFalse(store.isSummaryHostOnline(localSummary))
        XCTAssertTrue(store.canReplayQueuedMessageNow(for: cloudSummary))
        XCTAssertFalse(store.canReplayQueuedMessageNow(for: localSummary))
    }

    /// Regression: when KMP's underlying `activeClient()` is nil after an earlier cold-start timeout,
    /// `performOfflineRecoveryProbe()` and `reconnectNow()` must re-establish via `restoreSavedBackendSession()`
    /// instead of spinning forever on `503 No active backend client`, while preserving exponential backoff on failure.
    @MainActor
    func testOfflineRecoveryAndManualReconnectSelfHealWhenKmpClientIsNil() async throws {
        let secretStore = InMemorySecretStore()
        let hostUuid = "uuid-ios-nilclient-v2"
        await secretStore.saveCredentials(
            SavedBackendCredentials(
                endpointURLString: "https://antigravity.google.com/r/\(hostUuid)",
                channel: .cloudRelay,
                hostname: "mbp01a2b3c-dark-ray",
                sessionCookie: "SAPISID=sap_live; SID=sid_live",
                authUser: "0",
                resolvedInstanceUuid: hostUuid,
                relayApiKey: "AI" + "zaSyIOSNILCLIENT000000000000000000000"
            )
        )
        let kmpDouble = NilClientRecoveryKmpEngineDouble(hostUuid: hostUuid, hostName: "mbp01a2b3c-dark-ray")
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-nilclient-test-\(UUID().uuidString)", isDirectory: true)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: kmpDouble
        )
        store.isDeviceNetworkReachable = true

        // 1. Cold-start restore hits HTTP 404 (not just 502/503/504) -> must still enter OfflineBackoff, NOT .disconnected!
        await kmpDouble.setNextConnectOutcome(.fail404)
        let initialOk = await store.restoreSavedBackendSession()
        XCTAssertFalse(initialOk)
        XCTAssertTrue(store.hasPairedBackend, "HTTP 404 on cold-start restore must keep hasPairedBackend = true")
        XCTAssertTrue(store.connectionLifecyclePhase.isOfflineBackoff, "HTTP 404 on restore must enter OfflineBackoff")
        XCTAssertNotNil(store.rpcClient, "Offline paired session must retain fallback client and start backoff scheduler")

        // 2. Backoff probe runs while KMP activeClient is nil & restore still fails -> preserves backoff increment
        store.reconnectAttemptCount = 1
        let recoveredWhileDown = await store.performOfflineRecoveryProbe()
        XCTAssertFalse(recoveredWhileDown)
        XCTAssertGreaterThanOrEqual(store.reconnectAttemptCount, 2, "Failed restore probe must advance exponential backoff")

        // 3. Host comes back online -> next backoff probe self-heals via restoreSavedBackendSession()!
        await kmpDouble.setNextConnectOutcome(.succeedOnline)
        let recovered = await store.performOfflineRecoveryProbe()
        XCTAssertTrue(recovered, "performOfflineRecoveryProbe must self-heal when KMP client was nil")
        XCTAssertTrue(store.isLiveBackendConnected)
        XCTAssertTrue(store.activeHost.isOnline)
        XCTAssertEqual(store.reconnectAttemptCount, 0)
        store.suspendNetworkingForBackground()
    }

    /// Regression: `reconcileSelectedHostScopeWithHosts` migrates an offline old UUID in `hosts` to a
    /// rotated online same-host-family Relay instance, and `switchActiveHost` preserves Keychain sessionCookie.
    @MainActor
    func testSameHostFamilyRotationMigrationAndSwitchHostPreservesKeychainCookie() async throws {
        let secretStore = InMemorySecretStore()
        let oldUuid = "uuid-ios-rot-old"
        let newUuid = "uuid-ios-rot-new"
        let cookieHeader = "SAPISID=sap_saved; SID=sid_saved"
        await secretStore.saveCredentials(
            SavedBackendCredentials(
                endpointURLString: "https://antigravity.google.com/r/\(oldUuid)",
                channel: .cloudRelay,
                hostname: "mbp01a2b3c-dark-ray",
                sessionCookie: cookieHeader,
                authUser: "0",
                resolvedInstanceUuid: oldUuid
            )
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-rot-test-\(UUID().uuidString)", isDirectory: true)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: secretStore,
            preferencesStore: InMemoryPreferencesStore()
        )
        store.liveCookieReader = { _ in cookieHeader }
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        let oldHost = RemoteHostInstance(
            instanceId: oldUuid,
            hostname: "mbp01a2b3c-dark-ray",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(oldUuid)")!,
            isOnline: false
        )
        store.activeHost = oldHost
        store.hosts = [oldHost]
        store.selectedHostScope = .localHost(id: oldUuid, name: "mbp01a2b3c-dark-ray")
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: oldUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .disconnected),
            RelayInstanceInfo(uuid: newUuid, name: "mbp01a2b3c-bright-sky", version: "2.36.0", status: .connected)
        ]

        store.reconcileSelectedHostScopeWithHosts()
        XCTAssertEqual(
            store.selectedHostScope,
            .localHost(id: newUuid, name: "mbp01a2b3c-bright-sky"),
            "Offline old UUID in hosts must migrate LocalHost scope to reachable same-host-family replacement"
        )

        // Verify switchActiveHost does NOT strip sessionCookie from Keychain even when liveCookieReader != nil
        store.rpcClient = AntigravityRPCClient(
            host: oldHost,
            sessionCookie: cookieHeader
        )
        store.hostRefreshExecutorOverrideForTesting = { _ in
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [],
                cloudWarmingUp: false,
                relayInstances: store.availableRelayInstances,
                refreshedLocalHostUuids: [newUuid],
                refreshedLocalHostNames: ["mbp01a2b3c-bright-sky"],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 25
            )
        }
        let targetHost = RemoteHostInstance(
            instanceId: newUuid,
            hostname: "mbp01a2b3c-bright-sky",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(newUuid)")!,
            isOnline: true
        )
        _ = await store.switchActiveHost(targetHost)
        let savedAfterSwitch = await secretStore.loadCredentials()
        XCTAssertEqual(
            savedAfterSwitch?.sessionCookie,
            cookieHeader,
            "switchActiveHost must preserve Keychain fallback sessionCookie (stripSessionCookie: false)"
        )
        store.suspendNetworkingForBackground()

        // Concise offline reason & countdown formatting parity
        XCTAssertEqual(
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable: true,
                requiresCloudSignIn: false,
                errorText: "HTTP 400: instance not registered",
                isChinese: false
            ),
            "Desktop offline or tunnel disconnected"
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.formatRetryCountdownLabel(remainingSeconds: 12, isChinese: true),
            "12 秒后自动重连"
        )
    }

    @MainActor
    func testRefreshModelCatalogDelegatesToKmpEnginePersistsAcrossColdStartAndBlocksDisabledSelection() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityKmpModelCatalog-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let engine = ModelCatalogKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18799",
            csrfToken: "csrf-models-test",
            hostName: "Models-Mac"
        )
        XCTAssertTrue(connected)

        await store.refreshModelCatalog(forceRefresh: true)
        let fetchCalls = await engine.fetchModelCatalogCalls
        XCTAssertGreaterThanOrEqual(fetchCalls, 1, "iOS store must delegate live model catalog refresh through KMP engine")
        XCTAssertTrue(store.hasLiveModelCatalog)
        XCTAssertEqual(store.accountPlanDisplayName, "Antigravity Starter")
        XCTAssertTrue(store.isStarterOrFreeTier)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_HYDROGEN_HIGH")
        XCTAssertEqual(CascadeModelConfig.disabledModels(store.availableModels).count, 2)

        // Disabled Paid Pro model cannot be selected
        if let disabledCarbon = store.availableModels.first(where: { $0.modelId == "MODEL_CARBON_PRO" }) {
            store.selectModel(disabledCarbon)
        } else {
            XCTFail("Expected disabled MODEL_CARBON_PRO in availableModels")
        }
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_HYDROGEN_HIGH")

        // Offline fallback response must NOT clobber synced live Starter catalog
        await engine.setReturnOfflineFallback(true)
        await store.refreshModelCatalog(forceRefresh: true)
        XCTAssertTrue(store.hasLiveModelCatalog)
        XCTAssertEqual(
            store.availableModels.map(\.displayName),
            ["Gemini 4 Hydrogen", "Gemini 4 Carbon", "Gemini 4 Neon"]
        )

        // Cold-start store immediately hydrates persisted Starter catalog
        let coldStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        await coldStore.loadPersistedV233Preferences()
        XCTAssertTrue(coldStore.hasLiveModelCatalog)
        XCTAssertEqual(coldStore.accountPlanDisplayName, "Antigravity Starter")
        XCTAssertEqual(coldStore.selectedModelConfig.modelId, "MODEL_HYDROGEN_HIGH")
        XCTAssertEqual(CascadeModelConfig.disabledModels(coldStore.availableModels).count, 2)

        // Sign-out resets catalog & clears persisted cache
        await store.disconnectBackendAndClearKeychain()
        XCTAssertFalse(store.hasLiveModelCatalog)
        let cachedAfterSignOut = await projection.loadModelCatalog()
        XCTAssertNil(cachedAfterSignOut)
    }

    /// Regression:
    /// 1. Non-critical `GetUserStatus` `-1001` timeout must never poison an online Cloud Relay host into `.disconnected` / cooldown.
    /// 2. Offline Cloud Relay local host must skip `refreshUserProfile()` without firing `GetUserStatus`.
    /// 3. `resumeNetworkingFromForeground()` and `reconnectNow()` must reset stale HTTP/2 connection pools.
    @MainActor
    func testMetadataRpcTimeoutDoesNotPoisonOnlineHostAndReconnectResetsTransportPool() async throws {
        let hostUuid = "uuid-ios-meta-timeout-v2"
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "mbp01a2b3c-dark-ray",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MetadataTimeoutMockRelayURLProtocol.self]
        MetadataTimeoutMockRelayURLProtocol.reset(hostUuid: hostUuid)
        let mockSession = URLSession(configuration: config)

        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=sap_live; SID=sid_live",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyIOSMETATIMEOUT000000000000000000",
            urlSession: mockSession
        )
        await client.setAllowCloudDesktopRelayFallback(false)

        // 1. Seed online host via ListInstances
        let resolved = try await client.resolveCloudRelayInstance(
            preferredIdentifier: hostUuid,
            allowCrossHostFallback: false
        )
        XCTAssertEqual(resolved.selected.status, .connected)

        // 2. Repeated GetUserStatus -1001 timeouts must NOT mark host dead/timed-out
        for _ in 0..<3 {
            let profile = await client.fetchUserProfile(instanceUuidOverride: hostUuid, timeoutInterval: 1.0)
            XCTAssertNil(profile)
        }
        XCTAssertEqual(MetadataTimeoutMockRelayURLProtocol.userStatusCallCount(), 3)
        let cachedAfterTimeouts = await client.currentCachedRelayInstances()
        XCTAssertEqual(
            cachedAfterTimeouts.first?.status,
            .connected,
            "GetUserStatus -1001 timeout must never poison online host to .disconnected"
        )
        let synced = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: false,
            targetInstanceUuid: nil,
            includeLocal: true,
            includeCloud: false
        )
        XCTAssertTrue(
            synced.succeededInstanceUuids.contains(hostUuid),
            "Online host must stay reachable for core sync after GetUserStatus timeouts"
        )

        // 3. Offline local Mac on store must skip refreshUserProfile() completely
        let kmpDouble = NilClientRecoveryKmpEngineDouble(hostUuid: hostUuid, hostName: "mbp01a2b3c-dark-ray")
        await kmpDouble.setNextConnectOutcome(.succeedOnline)
        await kmpDouble.setHasActiveClient(true)
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-meta-guard-test-\(UUID().uuidString)", isDirectory: true)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: kmpDouble
        )
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = false
        store.activeHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "mbp01a2b3c-dark-ray",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: false
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .disconnected)
        ]
        store.rpcClient = client
        let callsBeforeOfflineRefresh = MetadataTimeoutMockRelayURLProtocol.userStatusCallCount()
        await store.refreshUserProfile()
        XCTAssertEqual(
            MetadataTimeoutMockRelayURLProtocol.userStatusCallCount(),
            callsBeforeOfflineRefresh,
            "refreshUserProfile must not fire GetUserStatus when local Mac is offline"
        )

        // 4. Foreground resume & manual reconnectNow must reset transport connection pools
        store.hostRefreshExecutorOverrideForTesting = { _ in
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [],
                cloudWarmingUp: false,
                relayInstances: store.availableRelayInstances,
                refreshedLocalHostUuids: [],
                refreshedLocalHostNames: [],
                refreshedCloud: false,
                targetReachable: false,
                latencyMs: 10
            )
        }
        let resetsBeforeFg = await client.transportPoolResetCount
        store.suspendNetworkingForBackground()
        await store.resumeNetworkingFromForeground()
        let resetsAfterFg = await client.transportPoolResetCount
        XCTAssertGreaterThan(resetsAfterFg, resetsBeforeFg, "Foreground resume must reset stale URLSession pool")

        let kmpResetsBeforeReconnect = await kmpDouble.poolResetCount
        await store.reconnectNow(userInitiated: true)
        let resetsAfterReconnect = await client.transportPoolResetCount
        let kmpResetsAfterReconnect = await kmpDouble.poolResetCount
        XCTAssertGreaterThan(resetsAfterReconnect, resetsAfterFg, "User reconnectNow must force-reset URLSession pool")
        XCTAssertGreaterThan(kmpResetsAfterReconnect, kmpResetsBeforeReconnect, "User reconnectNow must force-reset KMP transport pool")
        store.suspendNetworkingForBackground()
    }

    /// Regression:
    /// 1. A 1-shot transient `INSTANCE_NOT_REGISTERED` (Desktop WebChannel ~1.2s reconnect) on a
    ///    recently-verified Cloud Relay host must be absorbed by the same-host grace retry in both
    ///    `getWorkspaceInfos()` and `probeHostReachability(verifyEndToEnd: true)` without marking the host dead.
    /// 2. Healthy Cloud Relay summary streams (<= 2 reachable local hosts) must not trigger 10s local full
    ///    `GetAllCascadeTrajectories` polling, while unhealthy streams, >2 hosts, and Direct LAN still do.
    /// 3. Brief foreground resume (< 25s) while already online keeps the warm `URLSession` pool intact.
    @MainActor
    func testTransientWebChannelReconnectAbsorbedAndHealthyStreamAvoidsLocalFullSyncAndBriefResumeKeepsPool() async throws {
        let hostUuid = "uuid-ios-transient-reconnect-v1"
        let host = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "dev-workstation",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [TransientReconnectMockRelayURLProtocol.self]
        TransientReconnectMockRelayURLProtocol.reset(hostUuid: hostUuid)
        let mockSession = URLSession(configuration: config)

        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=sap_live; SID=sid_live",
            authUser: "0",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "AI" + "zaSyIOSTRANSIENTRECONNECT00000000000",
            urlSession: mockSession
        )
        await client.setAllowCloudDesktopRelayFallback(false)

        // 1. Verify the host once so it is recorded as recently verified.
        let resolved = try await client.resolveCloudRelayInstance(
            preferredIdentifier: hostUuid,
            allowCrossHostFallback: false
        )
        XCTAssertEqual(resolved.selected.status, .connected)
        _ = try await client.getWorkspaceInfos()

        // 2. Inject a 1-shot INSTANCE_NOT_REGISTERED on GetWorkspaceInfos -> absorbed via same-host grace retry.
        TransientReconnectMockRelayURLProtocol.injectTransientUnregistered(count: 1)
        let workspaces = try await client.getWorkspaceInfos()
        XCTAssertEqual(workspaces.count, 1)
        XCTAssertEqual(
            TransientReconnectMockRelayURLProtocol.proxyCallCount(),
            3,
            "Initial warm call (1) + failed 1-shot (1) + absorbed grace retry (1)"
        )
        let cachedAfterProxyRetry = await client.currentCachedRelayInstances()
        XCTAssertEqual(
            cachedAfterProxyRetry.first?.status,
            .connected,
            "Absorbed 1-shot transient tunnel drop must not mark recently-verified host disconnected"
        )

        // 3. Inject a 1-shot INSTANCE_NOT_REGISTERED on probeHostReachability(verifyEndToEnd: true) -> absorbed.
        TransientReconnectMockRelayURLProtocol.injectTransientUnregistered(count: 1)
        let probe = try await client.probeHostReachability(allowCrossHostFallback: false, verifyEndToEnd: true)
        XCTAssertTrue(
            probe.isSelectedHostOnline,
            "probeHostReachability(verifyEndToEnd: true) must retry once for recently-verified host before reporting offline"
        )

        // 4. Healthy Cloud Relay push stream (<= 2 local hosts) skips 10s local full-sync polling.
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-transient-resilience-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        defer { store.suspendNetworkingForBackground() }
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = true
        store.activeHost = host
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: hostUuid, name: "dev-workstation", version: "2.36.0", status: .connected)
        ]
        store.rpcClient = client
        store.summaries = [
            CascadeSummary(
                cascadeId: "cid-active-local",
                title: "Running local task",
                projectSlug: "demo-repo",
                workspaceUri: "file:///Users/dev/demo-repo",
                branchName: "main",
                status: .inProgress,
                stepCount: 4,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: hostUuid,
                originHostName: "dev-workstation"
            )
        ]
        XCTAssertFalse(
            store.needsActiveLocalFullSyncPolling(isRelay: true, streamHealthy: true, reachableLocalCount: 1),
            "Healthy Cloud Relay push stream with 1 local host must not fire 10s full local GetAllCascadeTrajectories"
        )
        XCTAssertTrue(
            store.needsActiveLocalFullSyncPolling(isRelay: true, streamHealthy: false, reachableLocalCount: 1),
            "Unhealthy Cloud Relay stream must fall back to 10s active local polling"
        )
        XCTAssertTrue(
            store.needsActiveLocalFullSyncPolling(isRelay: true, streamHealthy: true, reachableLocalCount: 3),
            "Multi-host Cloud Relay exceeding the 2-stream cap must keep 10s active local polling"
        )
        XCTAssertTrue(
            store.needsActiveLocalFullSyncPolling(isRelay: false, streamHealthy: true, reachableLocalCount: 1),
            "Direct LAN active tasks keep 10s local polling"
        )

        // 5. Brief foreground resume (< 25s) while already online keeps the warm URLSession pool intact.
        store.hostRefreshExecutorOverrideForTesting = { _ in
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [],
                cloudWarmingUp: false,
                relayInstances: store.availableRelayInstances,
                refreshedLocalHostUuids: [hostUuid],
                refreshedLocalHostNames: ["dev-workstation"],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 12
            )
        }
        let resetsBeforeBriefBg = await client.transportPoolResetCount
        store.suspendNetworkingForBackground()
        await store.resumeNetworkingFromForeground()
        let resetsAfterBriefBg = await client.transportPoolResetCount
        XCTAssertEqual(
            resetsAfterBriefBg,
            resetsBeforeBriefBg,
            "Brief (< 25s) foreground resume while already online must preserve warm URLSession pool"
        )
    }

    /// Regression: Automations "Create with Prompt" (`openAutomationPromptDraft` -> `sendCurrentDraft`)
    /// and `createConversationInProject("Recents")` must stay bound to the active online host even when
    /// an offline peer host owns the first `Recents` (or same-name) project in `store.projects`.
    @MainActor
    func testAutomationPromptDraftAndRecentsKeepActiveHostAcrossMultiHostRelay() async throws {
        let engine = RecordingKmpEngineDouble()
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine

        let onlineHost = RemoteHostInstance(
            instanceId: "inst-online-a",
            hostname: "online-mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-online-a")!,
            isOnline: true
        )
        let offlineHost = RemoteHostInstance(
            instanceId: "inst-offline-b",
            hostname: "offline-mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-offline-b")!,
            isOnline: false
        )
        store.activeHost = onlineHost
        store.hosts = [onlineHost, offlineHost]
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-online-a", name: "online-mac", version: "2.36.0", status: .connected),
            RelayInstanceInfo(uuid: "inst-offline-b", name: "offline-mac", version: "2.36.0", status: .disconnected)
        ]
        store.selectedHostScope = .allHosts

        let offlineRecents = ProjectWorkspace(
            id: "Recents",
            name: "Recents",
            pathDisplay: "Unassigned · offline-mac",
            workspaceUri: "",
            runtime: .macBookPro,
            hostName: "offline-mac",
            activeBranch: "",
            originInstanceUuid: "inst-offline-b"
        )
        let cloudRecents = ProjectWorkspace(
            id: "cloud:Recents",
            name: "Recents",
            pathDisplay: "Antigravity Cloud · Unassigned",
            workspaceUri: "",
            runtime: .cloud,
            hostName: "Cloud",
            activeBranch: ""
        )
        let offlineSampleSvc = ProjectWorkspace(
            id: "host:inst-offline-b:sample-svc",
            name: "sample-svc",
            pathDisplay: "/Users/dev/sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            runtime: .macBookPro,
            hostName: "offline-mac",
            activeBranch: "main",
            originInstanceUuid: "inst-offline-b"
        )
        let onlineSampleSvc = ProjectWorkspace(
            id: "host:inst-online-a:sample-svc",
            name: "sample-svc",
            pathDisplay: "/Users/dev/sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            runtime: .macBookPro,
            hostName: "online-mac",
            activeBranch: "main",
            originInstanceUuid: "inst-online-a"
        )
        store.projects = [offlineRecents, cloudRecents, offlineSampleSvc, onlineSampleSvc]
        store.summaries = [
            CascadeSummary(
                cascadeId: "cid-offline-recent",
                title: "Older offline host recent",
                projectSlug: "Recents",
                workspaceUri: "",
                branchName: "",
                status: .done,
                stepCount: 2,
                updatedAt: Date().addingTimeInterval(-300),
                isCloud: false,
                originInstanceUuid: "inst-offline-b",
                originHostName: "offline-mac"
            )
        ]

        // 1. Open Automation prompt draft -> must bind explicitly to `online-mac` (`inst-online-a`)
        store.openAutomationPromptDraft()
        let draft = try XCTUnwrap(store.pendingDraftConversation)
        XCTAssertEqual(draft.originInstanceUuid, "inst-online-a")
        XCTAssertEqual(draft.originHostName, "online-mac")
        XCTAssertFalse(draft.isCloud)

        // 2. Tap Send -> materialized summary and live send RPC must target `inst-online-a`, NEVER `inst-offline-b`
        store.sendCurrentDraft()
        let materialized = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == store.activeCascadeId }))
        XCTAssertEqual(materialized.originInstanceUuid, "inst-online-a")
        XCTAssertEqual(materialized.originHostName, "online-mac")
        XCTAssertFalse(materialized.isCloud)

        for _ in 0..<40 {
            let overrides = await engine.sentInstanceOverrides
            if !overrides.isEmpty { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let firstOverrides = await engine.sentInstanceOverrides
        XCTAssertEqual(firstOverrides.first ?? nil, "inst-online-a")

        // 3. Switching draft project to same-name `sample-svc` picks `online-mac`, and switching back to `Recents` keeps `online-mac`
        store.projects = [offlineRecents, cloudRecents, offlineSampleSvc, onlineSampleSvc]
        store.openAutomationPromptDraft()
        store.updatePendingDraftProject("sample-svc")
        XCTAssertEqual(store.pendingDraftConversation?.projectSlug, "host:inst-online-a:sample-svc")
        XCTAssertEqual(store.pendingDraftConversation?.originInstanceUuid, "inst-online-a")
        store.updatePendingDraftProject("Recents")
        XCTAssertEqual(store.pendingDraftConversation?.projectSlug, "Recents")
        XCTAssertEqual(store.pendingDraftConversation?.originInstanceUuid, "inst-online-a")
        XCTAssertEqual(store.pendingDraftConversation?.originHostName, "online-mac")

        // 4. Even when `selectedHostScope == .antigravityCloud`, Automations "Create with Prompt" stays on local `online-mac`
        store.selectedHostScope = .antigravityCloud
        store.openAutomationPromptDraft()
        store.sendCurrentDraft()
        let cloudScopeAutomation = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == store.activeCascadeId }))
        XCTAssertFalse(cloudScopeAutomation.isCloud)
        XCTAssertEqual(cloudScopeAutomation.originInstanceUuid, "inst-online-a")
        XCTAssertEqual(cloudScopeAutomation.originHostName, "online-mac")

        // 5. Creating a new `Recents` conversation under `.allHosts` never borrows `offline-mac`'s `Recents` bucket
        store.selectedHostScope = .allHosts
        store.projects = [offlineRecents, cloudRecents, offlineSampleSvc, onlineSampleSvc]
        let recentsCid = store.createConversationInProject("Recents")
        let recentsSummary = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == recentsCid }))
        XCTAssertFalse(recentsSummary.isCloud)
        XCTAssertEqual(recentsSummary.originInstanceUuid, "inst-online-a")
        XCTAssertEqual(recentsSummary.originHostName, "online-mac")
    }

    /// Regression: Sending a prompt from iPhone migrates `cas-<8hex>` -> real server UUID;
    /// `migrateCascadeSession` MUST persist steps under the real UUID, clean up the orphan draft file,
    /// deduplicate any early summary push, and survive cold restart so re-entering never shows blank.
    @MainActor
    func testMigrateCascadeSessionPersistsMigratedStepsCleansOrphanAndSurvivesColdRestart() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-migrate-cache-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-mac-demo",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-mac-demo")!,
            isOnline: true
        )

        let oldDraftId = "cas-deadbeef"
        let serverId = "11111111-2222-3333-4444-555555555555"
        let userStep = CascadeStep(
            cascadeId: oldDraftId,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "Explain step type caching"
        )
        store.summaries = [
            CascadeSummary(
                cascadeId: oldDraftId,
                title: "Explain step type caching",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .inProgress,
                stepCount: 1,
                updatedAt: Date(),
                lastMessagePreview: "Explain step type caching",
                originInstanceUuid: "inst-mac-demo",
                originHostName: "dev-mac"
            ),
            // Simulate JetboxSubscribeToSummaries pushing the real server summary BEFORE send returns
            CascadeSummary(
                cascadeId: serverId,
                title: "Step Type Caching Consultation",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .inProgress,
                stepCount: 2,
                updatedAt: Date(),
                originInstanceUuid: "inst-mac-demo",
                originHostName: "dev-mac",
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId[oldDraftId] = [userStep]
        store.activeCascadeId = oldDraftId
        store.activeRoute = .cascadeChat(oldDraftId)
        await projectionStore.saveProjectedSteps([userStep], for: oldDraftId)

        // Perform migration
        store.migrateCascadeSession(from: oldDraftId, to: serverId, fallbackSteps: [userStep])

        // Allow async disk write & orphan cleanup task to finish
        try await Task.sleep(nanoseconds: 150_000_000)

        // 1. No duplicate summaries for `serverId`, and server title is preserved with preview carried over
        let matchingSummaries = store.summaries.filter { $0.cascadeId == serverId }
        XCTAssertEqual(matchingSummaries.count, 1, "migrateCascadeSession must deduplicate early pushed summary")
        XCTAssertEqual(matchingSummaries.first?.title, "Step Type Caching Consultation")
        XCTAssertEqual(matchingSummaries.first?.lastMessagePreview, "Explain step type caching")

        // 2. Synchronous Frame-0 peek hits immediately under `serverId`
        let peeked = projectionStore.peekCachedSteps(cascadeId: serverId)
        XCTAssertEqual(peeked?.count, 1)
        XCTAssertEqual(peeked?.first?.userInput, "Explain step type caching")
        XCTAssertNil(projectionStore.peekCachedSteps(cascadeId: oldDraftId))

        // 3. Cold restart with a fresh LocalProjectionStore recovers `serverId` steps from disk and orphan is deleted
        let coldReader = LocalProjectionStore(storageDirectory: tempDir)
        let persistedForServer = await coldReader.loadProjectedSteps(cascadeId: serverId)
        XCTAssertEqual(persistedForServer.count, 1)
        XCTAssertEqual(persistedForServer.first?.cascadeId, serverId)
        XCTAssertEqual(persistedForServer.first?.userInput, "Explain step type caching")

        let orphanSteps = await coldReader.loadProjectedSteps(cascadeId: oldDraftId)
        XCTAssertTrue(orphanSteps.isEmpty, "Orphan draft step cache file must be removed after migration")
    }

    /// Regression: Rapid streaming updates must persist checkpoints without starvation,
    /// `suspendNetworkingForBackground` must flush pending steps instead of cancelling them,
    /// and `selectCascade` must synchronously hydrate from `LocalProjectionStore.peekCachedSteps`.
    @MainActor
    func testStreamingStepPersistFlushesOnBackgroundAndSelectCascadeHydratesSynchronously() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-stream-flush-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projectionStore = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true

        let cid = "22222222-3333-4444-5555-666666666666"
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Active Streaming Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .inProgress,
                stepCount: 2,
                updatedAt: Date(),
                originInstanceUuid: "inst-mac-demo",
                originHostName: "dev-mac"
            )
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)

        let step0 = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            createdAt: Date(),
            userInput: "Check streaming persistence"
        )
        let step1Partial = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .inProgress,
            createdAt: Date(),
            plannerResponse: PlannerResponsePayload(response: "Initial streaming tokens...")
        )
        let step1More = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .inProgress,
            createdAt: Date(),
            plannerResponse: PlannerResponsePayload(response: "Initial streaming tokens... plus latest delta before background!")
        )

        // First live frame persists immediately (no starvation)
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [step0, step1Partial],
                totalLength: 2,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false
            )
        )
        // Second live frame arrives within debounce window (same step count, growing text)
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [step0, step1More],
                totalLength: 2,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: false
            )
        )
        // Immediately suspend for background (previously cancelled & dropped `step1More`, or allowed the
        // earlier `.utility` immediate-persist task to overtake and overwrite the flushed delta on disk!)
        store.suspendNetworkingForBackground()

        await store.waitForPendingStepsPersistenceForTesting(for: cid)

        let coldReader = LocalProjectionStore(storageDirectory: tempDir)
        let savedOnDisk = await coldReader.loadProjectedSteps(cascadeId: cid)
        XCTAssertEqual(savedOnDisk.count, 2)
        XCTAssertEqual(
            savedOnDisk.last?.plannerResponse?.response,
            "Initial streaming tokens... plus latest delta before background!",
            "suspendNetworkingForBackground must flush pending debounced streaming steps to disk"
        )

        // Rapid burst regression: repeated immediate frame + debounced delta + background flush must never
        // regress disk state to an older frame regardless of scheduler ordering.
        for iteration in 1...10 {
            let step1BurstOld = CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: Date(),
                plannerResponse: PlannerResponsePayload(response: "Burst \(iteration) partial")
            )
            let step1BurstLatest = CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: Date(),
                plannerResponse: PlannerResponsePayload(response: "Burst \(iteration) final delta")
            )
            store.isNetworkingSuspended = false
            store.lastStepsPersistedAtByCascadeId[cid] = .distantPast
            store.applyKmpLiveChatUpdate(
                KmpLiveChatUpdate(
                    cascadeId: cid,
                    steps: [step0, step1BurstOld],
                    totalLength: 2,
                    runStatus: "CASCADE_RUN_STATUS_RUNNING",
                    isSnapshotComplete: false
                )
            )
            store.applyKmpLiveChatUpdate(
                KmpLiveChatUpdate(
                    cascadeId: cid,
                    steps: [step0, step1BurstLatest],
                    totalLength: 2,
                    runStatus: "CASCADE_RUN_STATUS_RUNNING",
                    isSnapshotComplete: false
                )
            )
            store.suspendNetworkingForBackground()
            await store.waitForPendingStepsPersistenceForTesting(for: cid)
            let burstReader = LocalProjectionStore(storageDirectory: tempDir)
            let burstDisk = await burstReader.loadProjectedSteps(cascadeId: cid)
            XCTAssertEqual(
                burstDisk.last?.plannerResponse?.response,
                "Burst \(iteration) final delta",
                "Older utility persist task must never overwrite newer background flush (iteration \(iteration))"
            )
        }

        // Clear in-memory `stepsByCascadeId` and verify `selectCascade` hydrates synchronously from read mirror
        store.stepsByCascadeId.removeAll()
        store.activeCascadeId = ""
        store.selectCascade(cid)
        XCTAssertEqual(
            store.stepsByCascadeId[cid]?.count,
            2,
            "selectCascade must hydrate immediately on Frame 0 from LocalProjectionStore.peekCachedSteps"
        )
        XCTAssertEqual(store.stepsByCascadeId[cid]?.first?.userInput, "Check streaming persistence")
    }

    /// Regression: Cold-start projection hydration warms up to 24 conversations prioritizing active/running
    /// and pinned chats instead of cutting off at 8.
    @MainActor
    func testColdStartHydrationWarmsUpTo24ConversationsPrioritizingActiveAndPinned() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-warm24-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let writer = LocalProjectionStore(storageDirectory: tempDir)
        let now = Date()
        var summaries: [CascadeSummary] = []
        for idx in 0..<14 {
            let cid = "cid-warm-\(idx)"
            summaries.append(
                CascadeSummary(
                    cascadeId: cid,
                    title: "Chat \(idx)",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    status: .done,
                    stepCount: 1,
                    updatedAt: now.addingTimeInterval(Double(-idx * 60)),
                    isPinned: idx == 12,
                    originInstanceUuid: "inst-mac-demo",
                    originHostName: "dev-mac"
                )
            )
            let step = CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                createdAt: now,
                userInput: "Prompt \(idx)"
            )
            await writer.saveProjectedSteps([step], for: cid)
        }
        await writer.saveHostProjection(
            HostProjectionSnapshot(
                hostKey: "host:inst-mac-demo",
                instanceId: "inst-mac-demo",
                hostname: "dev-mac",
                isCloud: false,
                summaries: summaries,
                projects: []
            )
        )

        let coldProjection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: coldProjection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isVerificationMode = false
        await store.hydratePersistedHostProjectionsIfNeeded(deferStepWarmup: false)

        // All 14 cached conversations (well beyond the legacy 8 cap) must be warmed immediately
        XCTAssertEqual(store.stepsByCascadeId["cid-warm-12"]?.first?.userInput, "Prompt 12")
        XCTAssertEqual(store.stepsByCascadeId["cid-warm-13"]?.first?.userInput, "Prompt 13")
        XCTAssertEqual(store.stepsByCascadeId.count, 14)
    }

    @MainActor
    func testSyncStepsLoadsOnlinePeerMacWhenActiveHostIsOfflineAndResolvesRotatedUuid() async throws {
        let engine = RecordingKmpEngineDouble()
        let offlinePrimary = RemoteHostInstance(
            instanceId: "inst-primary-offline",
            hostname: "offline-mac-a",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-primary-offline")!,
            isOnline: false
        )
        let onlinePeer = RemoteHostInstance(
            instanceId: "inst-peer-live",
            hostname: "mbp01a2b3c-dark-ray",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-peer-live")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [offlinePrimary, onlinePeer],
            activeHost: offlinePrimary,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.rpcClient = nil
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false // Active Mac is offline
        store.isDeviceNetworkReachable = true
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 1, nextRetrySeconds: 6)
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-primary-offline", name: "offline-mac-a", version: "2.36.0", status: .disconnected),
            RelayInstanceInfo(uuid: "inst-peer-live", name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .connected)
        ]

        let peerCid = "cid-online-peer-rotated"
        store.summaries = [
            CascadeSummary(
                cascadeId: peerCid,
                title: "Peer Mac chat with rotated UUID",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: "inst-peer-stale-rotated",
                originHostName: "mbp01a2b3c-dark-ray",
                hasResolvedTitle: true
            )
        ]
        store.activeCascadeId = peerCid
        store.activeRoute = .cascadeChat(peerCid)

        store.syncStepsForCascade(peerCid, pollUntilIdle: false, forceRefresh: false)
        for _ in 0..<50 {
            if !(store.stepsByCascadeId[peerCid] ?? []).isEmpty { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertEqual(store.stepsByCascadeId[peerCid]?.count, 2, "Must load steps from online peer Mac even when activeHost is offline and rpcClient is nil")
        XCTAssertNil(store.stepLoadErrorText)
        let recordedOverrides = await engine.syncStepsInstanceOverrides
        XCTAssertEqual(recordedOverrides.first ?? nil, "inst-peer-live", "Must resolve stale rotated UUID to live same-family UUID")
    }

    @MainActor
    func testUnansweredCachedUserTurnBypassesZeroRttShowsLoadingAndSurvivesPartialSlice() async throws {
        let cid = "kmp-unanswered-cache-ios"
        let userOnly: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Investigate layout adaptation"
            )
        ]
        let userWithCheckpoint = userOnly + [
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .checkpoint, status: .done)
        ]
        let answeredSteps = userOnly + [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Here is the adaptation plan.")
            )
        ]

        XCTAssertTrue(CascadeStep.hasUnansweredLatestUserTurn(in: userOnly))
        XCTAssertTrue(CascadeStep.hasUnansweredLatestUserTurn(in: userWithCheckpoint))
        XCTAssertFalse(CascadeStep.hasUnansweredLatestUserTurn(in: answeredSteps))
        XCTAssertFalse(
            CascadeStep.hasUnansweredLatestUserTurn(
                in: [CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .pending, userInput: "Offline queued", isQueuedInOutbox: true)]
            )
        )

        let engine = SlowStepKmpEngineDouble()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-unanswered-cache-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        await projection.saveProjectedSteps(userOnly, for: cid)

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18794",
            csrfToken: "csrf-unanswered-test",
            hostName: "demo-mac"
        )
        XCTAssertTrue(connected)

        let staleIdleSummary = CascadeSummary(
            cascadeId: cid,
            title: "Investigate layout adaptation",
            projectSlug: "demo-svc",
            workspaceUri: "file:///Users/dev/demo-svc",
            status: .unspecified,
            stepCount: 1,
            hasResolvedTitle: true
        )
        store.summaries.append(staleIdleSummary)

        // 1. 0-RTT freshness check must reject unanswered cached user turn even when stepCount == 1
        XCTAssertFalse(
            store.isIdleCachedTrajectoryFresh(cascadeId: cid, cachedSteps: userOnly, summary: staleIdleSummary),
            "Cached trajectory ending on unanswered userInput must never hit 0-RTT skip"
        )

        // 2. Entering the conversation with only 1-step disk cache must show loading immediately and fetch remote steps
        store.selectCascade(cid)
        XCTAssertTrue(
            store.isLoadingSteps,
            "Entering unanswered 1-step cached conversation must show loading indicator while fetching reply"
        )
        // Even right after disk cache hydrates step 0, isLoadingSteps must remain true while RPC is in flight
        try? await Task.sleep(nanoseconds: 25_000_000)
        XCTAssertTrue(
            store.isLoadingSteps,
            "Disk hydration of unanswered userInput must not prematurely clear isLoadingSteps"
        )

        // 3. Partial live update with isSnapshotComplete == false and only userInput must not clear isLoadingSteps
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: userOnly,
                totalLength: 2,
                runStatus: nil,
                isSnapshotComplete: false
            )
        )
        XCTAssertTrue(
            store.isLoadingSteps,
            "Incomplete partial slice containing only userInput must keep isLoadingSteps alive"
        )

        // 4. Wait for SlowStepKmpEngineDouble (~90ms) to finish returning remote steps
        try? await Task.sleep(nanoseconds: 140_000_000)
        let calls = await engine.syncStepsCalls.filter { $0 == cid }.count
        XCTAssertGreaterThanOrEqual(calls, 1, "Unanswered 1-step cache must invoke remote syncSteps instead of skipping")
        XCTAssertFalse(store.isLoadingSteps, "isLoadingSteps must clear once remote sync finishes")
        XCTAssertGreaterThanOrEqual(store.stepsByCascadeId[cid]?.count ?? 0, 2)
    }

    @MainActor
    func testSendUsesSingleIncrementalSyncPersistsMigratedUuidAndDebouncesStreamingDiskSaves() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-send-perf-test-\(UUID().uuidString)", isDirectory: true)
        let projectionStore = LocalProjectionStore(storageDirectory: tempDir, maxPersistedStepFiles: 4)
        let engine = SendPerfKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projectionStore,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer {
            store.suspendNetworkingForBackground()
            try? FileManager.default.removeItem(at: tempDir)
        }
        store.isVerificationMode = false
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-perf-mac",
            hostname: "demo-mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-perf-mac")!,
            isOnline: true
        )
        store.hosts = [store.activeHost]

        // 1. Existing conversation send triggers incremental syncSteps (NEVER duplicate forceSyncSteps)
        let existingCid = "srv-perf-existing-1"
        store.summaries = [
            CascadeSummary(
                cascadeId: existingCid,
                title: "Existing Perf Session",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .done,
                stepCount: 2,
                isCloud: false,
                originInstanceUuid: "inst-perf-mac",
                originHostName: "demo-mac"
            )
        ]
        store.stepsByCascadeId[existingCid] = [
            CascadeStep(cascadeId: existingCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Hi"),
            CascadeStep(cascadeId: existingCid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Ready"))
        ]
        store.activeCascadeId = existingCid
        store.composerDraftText = "Check send latency"
        store.sendCurrentDraft()

        for _ in 0..<40 {
            let syncCount = await engine.syncStepsCalls.count
            if syncCount >= 1 { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        let existingSyncCalls = await engine.syncStepsCalls
        let existingForceSyncCalls = await engine.forceSyncStepsCalls
        XCTAssertEqual(existingSyncCalls, [existingCid], "Post-send KMP sync must use incremental syncSteps once")
        XCTAssertTrue(existingForceSyncCalls.isEmpty, "Post-send KMP sync must not discard history via forceSyncSteps")

        // 2. Draft migration persists migrated steps to disk under the newly resolved server UUID
        let resolvedServerUuid = "srv-perf-migrated-2"
        await engine.setNextResolvedCascadeId(resolvedServerUuid)
        let localDraftId = "cas-draft-perf-2"
        store.summaries.append(
            CascadeSummary(
                cascadeId: localDraftId,
                title: "New Chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .pending,
                stepCount: 0,
                isCloud: false,
                originInstanceUuid: "inst-perf-mac",
                originHostName: "demo-mac"
            )
        )
        store.activeCascadeId = localDraftId
        store.composerDraftText = "First message in new session"
        store.sendCurrentDraft()

        for _ in 0..<40 {
            if store.activeCascadeId == resolvedServerUuid {
                let freshDisk = LocalProjectionStore(storageDirectory: tempDir)
                let savedSteps = await freshDisk.loadProjectedSteps(cascadeId: resolvedServerUuid)
                if !savedSteps.isEmpty { break }
            }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, resolvedServerUuid)
        let migratedFromDisk = await LocalProjectionStore(storageDirectory: tempDir)
            .loadProjectedSteps(cascadeId: resolvedServerUuid)
        XCTAssertFalse(
            migratedFromDisk.isEmpty,
            "Migrated draft steps must be persisted under the resolved server UUID so reopen never blanks out"
        )

        // 3. The first live frame is checkpointed immediately (no streaming starvation), later same-count
        //    streaming snapshots with isSnapshotComplete=true debounce disk writes, and terminal idle flushes immediately
        let streamCid = "srv-perf-stream-3"
        store.activeCascadeId = streamCid
        store.startKmpLiveChatSubscriptionIfNeeded()
        await engine.emitLiveUpdate(
            KmpLiveChatUpdate(
                cascadeId: streamCid,
                steps: [
                    CascadeStep(cascadeId: streamCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Stream test"),
                    CascadeStep(cascadeId: streamCid, stepIndex: 1, type: .plannerResponse, status: .inProgress, plannerResponse: PlannerResponsePayload(response: "Token chunk 1"))
                ],
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: true
            )
        )
        for _ in 0..<25 {
            if store.stepsByCascadeId[streamCid]?.count == 2 { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertEqual(store.stepsByCascadeId[streamCid]?.count, 2)
        for _ in 0..<40 {
            let checkpoint = await LocalProjectionStore(storageDirectory: tempDir)
                .loadProjectedSteps(cascadeId: streamCid)
            if checkpoint.last?.plannerResponse?.response == "Token chunk 1" { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        await engine.emitLiveUpdate(
            KmpLiveChatUpdate(
                cascadeId: streamCid,
                steps: [
                    CascadeStep(cascadeId: streamCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Stream test"),
                    CascadeStep(cascadeId: streamCid, stepIndex: 1, type: .plannerResponse, status: .inProgress, plannerResponse: PlannerResponsePayload(response: "Token chunk 1 2"))
                ],
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: true
            )
        )
        for _ in 0..<25 {
            if store.stepsByCascadeId[streamCid]?.last?.plannerResponse?.response == "Token chunk 1 2" { break }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertEqual(store.stepsByCascadeId[streamCid]?.last?.plannerResponse?.response, "Token chunk 1 2")
        // Before the debounce fires, disk must still hold the first-frame checkpoint, not every streaming token
        let diskDuringStream = await LocalProjectionStore(storageDirectory: tempDir)
            .loadProjectedSteps(cascadeId: streamCid)
        XCTAssertEqual(
            diskDuringStream.last?.plannerResponse?.response,
            "Token chunk 1",
            "Actively streaming frames with isSnapshotComplete=true must debounce disk persistence"
        )

        // Terminal IDLE frame flushes immediately
        await engine.emitLiveUpdate(
            KmpLiveChatUpdate(
                cascadeId: streamCid,
                steps: [
                    CascadeStep(cascadeId: streamCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Stream test"),
                    CascadeStep(cascadeId: streamCid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Final answer"))
                ],
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        for _ in 0..<40 {
            let flushed = await LocalProjectionStore(storageDirectory: tempDir)
                .loadProjectedSteps(cascadeId: streamCid)
            if flushed.last?.plannerResponse?.response == "Final answer" { break }
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        let diskAfterIdle = await LocalProjectionStore(storageDirectory: tempDir)
            .loadProjectedSteps(cascadeId: streamCid)
        XCTAssertEqual(diskAfterIdle.last?.plannerResponse?.response, "Final answer")

        // 4. LocalProjectionStore index clears cleanly and enforces bounded LRU file count
        await projectionStore.clearCachedProjections()
        for idx in 1...6 {
            let lruCid = "cas-index-lru-\(idx)"
            await projectionStore.saveProjectedSteps(
                [CascadeStep(cascadeId: lruCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Entry \(idx)")],
                for: lruCid
            )
            try await Task.sleep(nanoseconds: 15_000_000)
        }
        let stepFiles = (try? FileManager.default.contentsOfDirectory(atPath: tempDir.path))?
            .filter { $0.hasPrefix("steps_") && $0.hasSuffix(".json") } ?? []
        XCTAssertLessThanOrEqual(stepFiles.count, 4, "Indexed LocalProjectionStore must still enforce LRU file cap")
    }

    @MainActor
    func testOfflineAutomationDraftSendReturnsFalsePreservesDraftAndKmpAutomationsAndOutboxMigrate() async throws {
        let engine = AutomationAndOutboxMigrationKmpEngineDouble()
        let offlineHost = RemoteHostInstance(
            instanceId: "inst-offline-1",
            hostname: "workstation-alpha",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-offline-1")!,
            isOnline: false
        )
        let onlinePeer = RemoteHostInstance(
            instanceId: "inst-online-2",
            hostname: "laptop-beta",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-online-2")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [offlineHost, onlinePeer],
            activeHost: offlineHost,
            kmpEngine: engine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = false
        store.isCloudOnline = true
        store.isDeviceNetworkReachable = true
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-offline-1", name: "workstation-alpha", status: .disconnected),
            RelayInstanceInfo(uuid: "inst-online-2", name: "laptop-beta", status: .connected)
        ]

        // 1. Offline Automation draft send must return false, preserve draft text + workflow chip, and surface error
        store.selectedHostScope = .localHost(id: "inst-offline-1", name: "workstation-alpha")
        store.openAutomationPromptDraft(prompt: "Summarize daily PRs at 9am")
        let dispatchedOffline = store.sendCurrentDraft()
        XCTAssertFalse(dispatchedOffline)
        XCTAssertEqual(store.composerDraftText, "Summarize daily PRs at 9am")
        XCTAssertEqual(store.composerWorkflowCommand, "/automation")
        XCTAssertNotNil(store.pendingDraftConversation)
        XCTAssertTrue(store.stepLoadErrorText?.contains("offline") == true)

        // 2. Background reconnect (`applyVerifiedLiveConnection`) must preserve an active unsent draft
        let reconnectClient = AntigravityRPCClient(
            host: offlineHost,
            sessionCookie: "SAPISID=test; SID=test",
            resolvedInstanceUuid: "inst-offline-1"
        )
        let handshake = BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [
                CascadeSummary(
                    cascadeId: "existing-hist-1",
                    title: "Old chat",
                    projectSlug: "Recents",
                    workspaceUri: "",
                    branchName: "",
                    status: .done,
                    stepCount: 2,
                    updatedAt: Date()
                )
            ],
            availableRelayInstances: store.availableRelayInstances,
            isSelectedHostOnline: false,
            isCloudReachable: true
        )
        store.applyVerifiedLiveConnection(host: offlineHost, client: reconnectClient, handshake: handshake)
        XCTAssertNotNil(store.pendingDraftConversation, "Reconnect must not wipe active Create with Prompt draft")
        XCTAssertEqual(store.composerWorkflowCommand, "/automation")
        XCTAssertEqual(store.composerDraftText, "Summarize daily PRs at 9am")
        XCTAssertEqual(store.activeCascadeId, "")

        // 3. `refreshAutomations()` uses KMP `listAutomations(includeAllOnlineLocalHosts:)` matching scope
        store.selectedHostScope = .allHosts
        await store.refreshAutomations()
        let recordedAllHostsFlags = await engine.listAutomationsIncludeAllFlags
        XCTAssertTrue(recordedAllHostsFlags.contains(true))
        XCTAssertEqual(recordedAllHostsFlags.last, true)
        XCTAssertEqual(store.automations.map(\.id), ["auto-peer-1"])

        store.selectedHostScope = .localHost(id: "inst-offline-1", name: "workstation-alpha")
        await store.refreshAutomations()
        let recordedAfterLocal = await engine.listAutomationsIncludeAllFlags
        XCTAssertEqual(recordedAfterLocal.last, false)
        XCTAssertEqual(recordedAfterLocal.count, recordedAllHostsFlags.count + 1)

        // 4. `replayPendingOutbox()` migrates an active optimistic `cas-*` session using KMP's migration map
        let optimisticId = "cas-draft77"
        let serverId = "srv-migrated-77"
        store.discardPendingDraftConversation()
        store.summaries.insert(
            CascadeSummary(
                cascadeId: optimisticId,
                title: "New Automation",
                projectSlug: "Recents",
                workspaceUri: "",
                branchName: "",
                status: .pending,
                stepCount: 1,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: "inst-online-2",
                originHostName: "laptop-beta"
            ),
            at: 0
        )
        store.stepsByCascadeId[optimisticId] = [
            CascadeStep(
                cascadeId: optimisticId,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "/automation Summarize daily PRs",
                isQueuedInOutbox: true
            )
        ]
        store.activeCascadeId = optimisticId
        store.activeRoute = .cascadeChat(optimisticId)
        await engine.setReplayResult(
            KmpOutboxReplayResult(replayedCount: 1, migratedCascadeIds: [optimisticId: serverId])
        )

        await store.replayPendingOutbox()
        XCTAssertEqual(store.activeCascadeId, serverId)
        XCTAssertEqual(store.activeRoute, .cascadeChat(serverId))
        XCTAssertNil(store.stepsByCascadeId[optimisticId])
        XCTAssertEqual(store.stepsByCascadeId[serverId]?.first?.isQueuedInOutbox, false)
    }

    @MainActor
    func testKmpChatDeliveryStateStreamPropagatesRetryingFailureMigrationAndDismissal() async throws {
        let engine = DeliveryStateKmpEngineDouble()
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-kmp-delivery-state-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        let connected = await store.connectDirectLAN(
            endpointURLString: "http://127.0.0.1:18799",
            csrfToken: "csrf-delivery-state",
            hostName: "dev-mac"
        )
        XCTAssertTrue(connected)

        let failedCid = "cas-a1b2c3d4"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: failedCid,
                title: "Check offline retry",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .pending,
                stepCount: 1,
                updatedAt: Date()
            ),
            at: 0
        )
        store.stepsByCascadeId[failedCid] = [
            CascadeStep(
                cascadeId: failedCid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Check offline retry",
                isQueuedInOutbox: true
            )
        ]

        // 1. Retrying progress snapshot surfaces retrying badge in drawer & chat
        engine.emitDeliveryState(
            KmpChatDeliveryStateSnapshot(
                pendingOutboxCount: 1,
                retryingByCascadeId: [
                    failedCid: KmpOutboxRetryInfo(
                        cascadeId: failedCid,
                        stepIndex: 0,
                        attemptCount: 2,
                        maxAttempts: 4,
                        nextRetryAt: Date().addingTimeInterval(12),
                        isRetryingNow: true,
                        lastErrorMessage: "Host offline"
                    )
                ]
            )
        )
        for _ in 0..<40 where !store.isRetryingSend(for: failedCid) {
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertTrue(store.isRetryingSend(for: failedCid))
        XCTAssertFalse(store.hasFailedSend(for: failedCid))
        XCTAssertEqual(store.retryingOutboxByCascadeId[failedCid]?.attemptCount, 2)

        // 2. Retry exhaustion promotes to persisted Send Failed (drawer red dot + summary ERROR)
        engine.emitDeliveryState(
            KmpChatDeliveryStateSnapshot(
                pendingOutboxCount: 0,
                failedSendsByCascadeId: [
                    failedCid: PersistedFailedSendRecord(
                        cascadeId: failedCid,
                        stepIndex: 0,
                        message: "Check offline retry",
                        errorMessage: "dev-mac is offline",
                        attemptCount: 4
                    )
                ]
            )
        )
        for _ in 0..<40 where !store.hasFailedSend(for: failedCid) {
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertTrue(store.hasFailedSend(for: failedCid))
        XCTAssertFalse(store.isRetryingSend(for: failedCid))
        XCTAssertEqual(store.lastFailedSendByCascadeId[failedCid]?.attemptCount, 4)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == failedCid })?.status, .error)
        XCTAssertFalse(store.isUnsentLocalNewConversation(failedCid))

        // Opening the failed chat preserves red-dot state & restores error text
        store.selectCascade(failedCid)
        XCTAssertTrue(store.hasFailedSend(for: failedCid))
        XCTAssertNotNil(store.stepLoadErrorText)

        // 3. Dismissing/deleting failed send clears red dot, orphan draft, and calls KMP engine
        store.dismissFailedSend(for: failedCid)
        for _ in 0..<40 {
            let dismissed = await engine.dismissedCascadeIds
            if dismissed.contains(failedCid) { break }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertFalse(store.hasFailedSend(for: failedCid))
        XCTAssertNil(store.summaries.first(where: { $0.cascadeId == failedCid }))

        // 4. Background migration event migrates active cas-* draft to real server UUID
        let draftCid = "cas-kmp-migrate-1"
        let serverCid = "srv-kmp-migrated-99"
        store.summaries.insert(
            CascadeSummary(
                cascadeId: draftCid,
                title: "Migrating chat",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .pending,
                stepCount: 1,
                updatedAt: Date()
            ),
            at: 0
        )
        store.stepsByCascadeId[draftCid] = [
            CascadeStep(cascadeId: draftCid, stepIndex: 0, type: .userInput, status: .done, userInput: "Migrating chat", isQueuedInOutbox: true)
        ]
        store.activeCascadeId = draftCid
        store.activeRoute = .cascadeChat(draftCid)

        engine.emitDeliveryState(
            KmpChatDeliveryStateSnapshot(
                pendingOutboxCount: 0,
                migratedCascadeIds: [draftCid: serverCid]
            )
        )
        for _ in 0..<40 where store.activeCascadeId != serverCid {
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, serverCid)
        XCTAssertEqual(store.activeRoute, .cascadeChat(serverCid))
    }

    @MainActor
    func testSwiftFallbackOutboxExhaustionPersistsFailedSendAndHydratesDiskStepsForLocalDraft() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-swift-fallback-fail-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projection1 = LocalProjectionStore(storageDirectory: tempDir)
        let store1 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection1,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        defer { store1.suspendNetworkingForBackground() }

        store1.outboxBackoffDelaysSecondsForTesting = [0.015, 0.015, 0.015, 0.015]
        let offlineHost = RemoteHostInstance(
            instanceId: "inst-offline-swift-1",
            hostname: "dev-mac",
            version: "1.0.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:19991")!,
            isOnline: false,
            latencyMs: 0
        )
        store1.activeHost = offlineHost
        store1.hasPairedBackend = true
        store1.isLiveBackendConnected = false

        let draftCid = "cas-deadbeef"
        let userStep = CascadeStep(
            cascadeId: draftCid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Verify offline retry exhaustion",
            isQueuedInOutbox: true
        )
        store1.summaries = [
            CascadeSummary(
                cascadeId: draftCid,
                title: "Verify offline retry exhaustion",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .pending,
                stepCount: 1,
                updatedAt: Date(),
                originInstanceUuid: offlineHost.instanceId,
                originHostName: offlineHost.hostname
            )
        ]
        store1.stepsByCascadeId[draftCid] = [userStep]
        store1.activeCascadeId = draftCid
        store1.activeRoute = .cascadeChat(draftCid)

        await projection1.saveProjectedSteps([userStep], for: draftCid)
        await projection1.enqueueOutbox(
            OutboxEntry(
                cascadeId: draftCid,
                kind: .userMessage,
                messageText: "Verify offline retry exhaustion",
                workspaceUri: "file:///Users/dev/sample-svc",
                isOptimisticDraft: true,
                stepIndex: 0
            )
        )
        store1.pendingOutboxCount = 1
        store1.schedulePendingOutboxAutoReplay()

        for _ in 0..<80 where store1.lastFailedSendByCascadeId[draftCid] == nil {
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let failed = try XCTUnwrap(store1.lastFailedSendByCascadeId[draftCid])
        XCTAssertEqual(failed.attemptCount, 4)
        XCTAssertEqual(failed.message, "Verify offline retry exhaustion")
        XCTAssertEqual(store1.pendingOutboxCount, 0)
        XCTAssertTrue(store1.hasFailedSend(for: draftCid))

        let persistedFailed = await projection1.loadFailedSends()
        XCTAssertEqual(persistedFailed.first(where: { $0.cascadeId == draftCid })?.attemptCount, 4)

        // Cold restart with fresh store & same projection directory
        let projection2 = LocalProjectionStore(storageDirectory: tempDir)
        let store2 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection2,
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        defer { store2.suspendNetworkingForBackground() }

        store2.summaries = [
            CascadeSummary(
                cascadeId: draftCid,
                title: "Verify offline retry exhaustion",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                status: .error,
                stepCount: 1,
                updatedAt: Date(),
                originInstanceUuid: offlineHost.instanceId,
                originHostName: offlineHost.hostname
            )
        ]
        await store2.hydratePersistedDeliveryState()
        store2.selectCascade(draftCid)

        XCTAssertTrue(store2.hasFailedSend(for: draftCid))
        XCTAssertFalse(
            (store2.stepsByCascadeId[draftCid] ?? []).isEmpty,
            "Opening a persisted failed local cas-* draft must load disk steps instead of showing blank screen"
        )
        XCTAssertEqual(store2.stepsByCascadeId[draftCid]?.first?.userInput, "Verify offline retry exhaustion")
        XCTAssertNotNil(store2.stepLoadErrorText)
    }

    @MainActor
    func testKmpSummaryStreamEmitsApprovalNotificationsForAllWaitingTransitions() async throws {
        let engine = ConnectionRecoveryKmpEngineDouble(stepsToReturn: [])
        let store = AntigravitySessionStore.makeLiveStore(kmpEngine: engine)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isAppInForeground = false

        let run1 = CascadeSummary(
            cascadeId: "cas-kmp-notif-1",
            title: "Build Release",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 2,
            updatedAt: Date()
        )
        let run2 = CascadeSummary(
            cascadeId: "cas-kmp-notif-2",
            title: "Merge PR",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 4,
            updatedAt: Date()
        )
        store.summaries = [run1, run2]

        var delivered: [LocalNotificationEvent] = []
        store.onLocalNotificationEvent = { event in
            delivered.append(event)
        }

        store.startKmpSummarySubscriptionIfNeeded()
        try await Task.sleep(nanoseconds: 50_000_000)

        var wait1 = run1
        wait1.status = .waiting
        wait1.stepCount = 3
        wait1.pendingInteractionTitle = "xcodebuild archive"
        var wait2 = run2
        wait2.status = .waiting
        wait2.stepCount = 5
        wait2.pendingInteractionTitle = "gh pr merge 42"

        engine.yieldSummary([wait1, wait2])
        for _ in 0..<20 where delivered.count < 2 {
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertEqual(delivered.count, 2, "KMP summary stream must emit local approval notifications for every waiting transition")
        XCTAssertEqual(Set(delivered.map(\.cascadeId)), Set(["cas-kmp-notif-1", "cas-kmp-notif-2"]))
        XCTAssertTrue(delivered.allSatisfy(\.isApproval))
        XCTAssertEqual(delivered.first(where: { $0.cascadeId == "cas-kmp-notif-2" })?.pendingActionPreview, "gh pr merge 42")

        // Re-emitting the identical waiting snapshot must be deduplicated
        engine.yieldSummary([wait1, wait2])
        try await Task.sleep(nanoseconds: 80_000_000)
        XCTAssertEqual(delivered.count, 2)

        store.suspendNetworkingForBackground()
    }

    /// Regression: Tapping Dynamic Island (`selectCascade(..., prioritizeLatestRefresh: true)`) or
    /// resuming from background suspension onto a cached `.inProgress` ("Working") conversation must:
    /// 1. Immediately expose `isSyncingLatestSteps = true` even when cached steps exist & `isCascadeStreaming == true`.
    /// 2. Reset any stale post-background transport connection pool BEFORE issuing the first `forceSyncSteps`.
    /// 3. Clear `isSyncingLatestSteps = false` immediately once the fresh server steps arrive.
    @MainActor
    func testDynamicIslandSelectAndForegroundResumeShowSyncingLatestAndResetPoolFirst() async throws {
        let cid = "dyn-island-resume-1"
        let engine = GatedResumeSyncKmpEngineDouble(cascadeId: cid)
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.kmpEngine = engine
        store.activeHost = RemoteHostInstance(
            instanceId: "inst-resume-mac",
            hostname: "Dev Mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-resume-mac")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: "inst-resume-mac", name: "Dev Mac", version: "2.36.0", status: .connected)
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Fix Antigravity Step Design Divider",
                projectSlug: "PocketAntigravity",
                workspaceUri: "file:///Users/dev/PocketAntigravity",
                status: .inProgress,
                stepCount: 2,
                originInstanceUuid: "inst-resume-mac",
                originHostName: "Dev Mac",
                hasResolvedTitle: true
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Fix divider"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .inProgress,
                plannerResponse: PlannerResponsePayload(response: "", thinking: "Checking...")
            )
        ]

        // 1. Active-connection Dynamic Island tap (`prioritizeLatestRefresh: true`)
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(store.isCascadeStreaming, "Cached stale steps still report streaming")
        XCTAssertTrue(
            store.isSyncingLatestSteps,
            "Dynamic Island deep link must immediately surface isSyncingLatestSteps=true even while cached steps look streaming"
        )
        XCTAssertFalse(store.isLoadingSteps)

        for _ in 0..<40 where await engine.forceSyncCalls == 0 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let callsAfterTap = await engine.forceSyncCalls
        XCTAssertEqual(callsAfterTap, 1, "Dynamic Island deep link must immediately dispatch forceSyncSteps")
        XCTAssertTrue(store.isSyncingLatestSteps, "Indicator must remain active until fresh steps arrive")

        await engine.releaseGate()
        for _ in 0..<80 where store.isSyncingLatestSteps {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertFalse(store.isSyncingLatestSteps, "Indicator must clear promptly once fresh steps land")
        XCTAssertEqual(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response, "Divider fixed!")

        // 2. Background suspension -> Dynamic Island tap -> foreground resume resets transport pool BEFORE forceSyncSteps
        await engine.resetGateForNextFetch()
        store.suspendNetworkingForBackground()
        XCTAssertTrue(store.isNetworkingSuspended)
        XCTAssertFalse(store.isSyncingLatestSteps)

        // Simulate handleOpenURL firing right before scenePhase == .active
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        XCTAssertTrue(
            store.isSyncingLatestSteps,
            "Tapping Dynamic Island while suspended must preserve isSyncingLatestSteps=true until foreground resume finishes"
        )

        let resumeTask = Task { @MainActor in
            await store.resumeNetworkingFromForeground()
        }
        for _ in 0..<80 where await engine.forceSyncCalls < 2 {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        let eventOrder = await engine.recordedEvents
        let resetIdx = eventOrder.firstIndex(of: "resetPool:force=true")
        let secondForceIdx = eventOrder.lastIndex(of: "forceSyncSteps")
        XCTAssertNotNil(resetIdx, "Foreground resume after suspension must force-reset KMP transport pool: \(eventOrder)")
        XCTAssertNotNil(secondForceIdx, "Foreground resume must dispatch forceSyncSteps: \(eventOrder)")
        if let resetIdx, let secondForceIdx {
            XCTAssertLessThan(
                resetIdx,
                secondForceIdx,
                "Transport pool reset must precede forceSyncSteps so first RPC does not hang on a zombie socket: \(eventOrder)"
            )
        }

        await engine.releaseGate()
        await resumeTask.value
        for _ in 0..<80 where store.isSyncingLatestSteps {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        XCTAssertFalse(store.isSyncingLatestSteps)
    }

    @MainActor
    func testSendCurrentDraftWithKmpEngineDoesNotDoubleDispatchOnConcurrentOutboxReplay() async throws {
        let host = RemoteHostInstance(
            instanceId: "inst-kmp-single-outbox",
            hostname: "demo-mac",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-kmp-single-outbox")!,
            isOnline: true
        )
        let cid = "srv-conv-single-dispatch"
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocket-agy-single-outbox-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let slowEngine = SlowInFlightSendKmpEngineDouble()
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            kmpEngine: slowEngine,
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeCascadeId = cid
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Test Session",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: Date(),
                isCloud: false,
                originInstanceUuid: host.instanceId,
                originHostName: host.hostname
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Initial"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Reply"))
        ]

        // 1. Trigger a live send that suspends mid-flight inside KMP `sendMessage`
        store.composerDraftText = "How to verify this fix"
        XCTAssertTrue(store.sendCurrentDraft())

        // Wait until KMP `sendMessage` has actually entered its in-flight network suspension
        for _ in 0..<60 {
            if await slowEngine.inFlightCount == 1 { break }
            try await Task.sleep(nanoseconds: 10_000_000)
        }
        let enteredInFlight = await slowEngine.inFlightCount
        XCTAssertEqual(enteredInFlight, 1, "Expected KMP sendMessage to be actively in flight")

        // 2. While the KMP send is still in flight, Swift outbox must stay empty AND concurrent
        //    `replayPendingOutbox()` must NOT dispatch a second duplicate `sendMessage`!
        let swiftOutboxDuringInFlight = await store.projectionStore.loadPendingOutbox()
        XCTAssertTrue(
            swiftOutboxDuringInFlight.isEmpty,
            "Swift outbox_queue.json must not shadow an active online KMP sendMessage"
        )
        await store.replayPendingOutbox()

        // 3. Complete the original in-flight KMP send and verify exactly 1 dispatch ever occurred
        await slowEngine.releasePendingSends()
        for _ in 0..<60 {
            if await slowEngine.inFlightCount == 0 { break }
            try await Task.sleep(nanoseconds: 10_000_000)
        }
        let recorded = await slowEngine.recordedMessages
        XCTAssertEqual(
            recorded,
            ["How to verify this fix"],
            "Concurrent replayPendingOutbox during in-flight KMP send must never double-dispatch"
        )
    }
}

private actor SlowInFlightSendKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "SlowInFlightSendKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=SlowInFlightSendKmpEngineDouble" }
    var recordedMessages: [String] = []
    var inFlightCount: Int = 0
    private var continuations: [CheckedContinuation<Void, Never>] = []

    func releasePendingSends() {
        let pending = continuations
        continuations.removeAll()
        for cont in pending {
            cont.resume()
        }
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult { HostReachabilityProbeResult(latencyMs: 10) }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { KmpFederatedSyncResult(workspaces: [], summaries: []) }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        recordedMessages.append(message)
        inFlightCount += 1
        defer { inFlightCount -= 1 }
        await withCheckedContinuation { cont in
            continuations.append(cont)
        }
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
    func resolveGitHubPullRequests(_ pullRequests: [GitHubPullRequestInfo], forceRefresh: Bool) async -> [GitHubPullRequestInfo] { [] }
    nonisolated func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo) {}

    @MainActor
    func testOptimisticDraftAsyncSendNotHijackedBySwitchingActiveCascadeWhileMigratedDraftUpgrades() async throws {
        let engine = DraftSendCaptureKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        let host = RemoteHostInstance(
            instanceId: "inst-draft-race-1",
            hostname: "MacBook-A",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-draft-race-1")!,
            isOnline: true
        )
        let alphaProj = ProjectWorkspace(
            id: "alpha-repo",
            name: "alpha-repo",
            pathDisplay: "~/code/alpha-repo",
            workspaceUri: "file:///Users/dev/code/alpha-repo",
            runtime: .macBookPro,
            hostName: host.hostname,
            activeBranch: "main",
            localProjectId: "lp-alpha",
            originInstanceUuid: host.instanceId
        )
        let betaProj = ProjectWorkspace(
            id: "beta-repo",
            name: "beta-repo",
            pathDisplay: "~/code/beta-repo",
            workspaceUri: "file:///Users/dev/code/beta-repo",
            runtime: .macBookPro,
            hostName: host.hostname,
            activeBranch: "main",
            localProjectId: "lp-beta",
            originInstanceUuid: host.instanceId
        )
        let existingAlphaConv = CascadeSummary(
            cascadeId: "srv-alpha-existing-99",
            title: "Existing Alpha Thread",
            projectSlug: alphaProj.id,
            workspaceUri: alphaProj.workspaceUri,
            branchName: "main",
            status: .done,
            stepCount: 2,
            updatedAt: Date(),
            isCloud: false,
            localProjectId: "lp-alpha",
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.hosts = [host]
        store.activeHost = host
        store.projects = [alphaProj, betaProj]
        store.summaries = [existingAlphaConv]

        // 1. Create a lazy local draft in beta-repo, start sending, then IMMEDIATELY switch activeCascadeId
        //    to an existing real conversation in alpha-repo BEFORE the async Task executes.
        let draftId = store.createConversationInProject(betaProj.id)
        XCTAssertTrue(draftId.hasPrefix("cas-"))
        store.composerDraftText = "Fix routing inside beta-repo"
        await engine.setNextResolvedCascadeId("srv-beta-created-42")
        XCTAssertTrue(store.sendCurrentDraft())

        // Simulate user switching away to an existing conversation in alpha-repo on the very same tick
        store.selectCascade(existingAlphaConv.cascadeId)
        XCTAssertEqual(store.activeCascadeId, existingAlphaConv.cascadeId)

        let deadline = Date().addingTimeInterval(3.0)
        while await engine.recordedCount() < 1 && Date() < deadline {
            try? await Task.sleep(for: .milliseconds(25))
        }

        let firstCall = await engine.recordedCalls().first
        XCTAssertNotNil(firstCall)
        XCTAssertEqual(
            firstCall?.cascadeId,
            draftId,
            "Switching activeCascadeId to another real conversation must never hijack an in-flight cas-* draft send"
        )
        XCTAssertEqual(firstCall?.isOptimisticDraft, true)
        XCTAssertEqual(firstCall?.workspaceUri, betaProj.workspaceUri)
        XCTAssertEqual(firstCall?.localProjectId, "lp-beta")
    }

    @MainActor
    func testPartialSyncWorkspaceOkWithoutAuthoritativeSummariesPreservesCacheAndDrawerRefreshes() async throws {
        let hostUuid = "inst-partial-ios-1"
        let hostName = "dev-mac"
        let activeHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: hostName,
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [activeHost],
            activeHost: activeHost,
            projects: [
                ProjectWorkspace(
                    id: "sample-svc",
                    name: "sample-svc",
                    pathDisplay: "/Users/dev/sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    runtime: .macBookPro,
                    hostName: hostName,
                    originInstanceUuid: hostUuid
                ),
                ProjectWorkspace(
                    id: "other-repo",
                    name: "other-repo",
                    pathDisplay: "/Users/dev/other-repo",
                    workspaceUri: "file:///Users/dev/other-repo",
                    runtime: .macBookPro,
                    hostName: hostName,
                    originInstanceUuid: hostUuid
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: "conv-ios-hist-1",
                    title: "Historical Architecture",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    branchName: "main",
                    status: .done,
                    stepCount: 10,
                    updatedAt: Date().addingTimeInterval(-300),
                    originInstanceUuid: hostUuid,
                    originHostName: hostName
                ),
                CascadeSummary(
                    cascadeId: "conv-ios-hist-2",
                    title: "Other Repo Fix",
                    projectSlug: "other-repo",
                    workspaceUri: "file:///Users/dev/other-repo",
                    branchName: "main",
                    status: .done,
                    stepCount: 6,
                    updatedAt: Date().addingTimeInterval(-600),
                    originInstanceUuid: hostUuid,
                    originHostName: hostName
                )
            ],
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("pa-partial-sync-test-\(UUID().uuidString)", isDirectory: true)
            ),
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.selectedHostScope = .localHost(id: hostUuid, name: hostName)

        // 1. Partial sync: GetWorkspaceInfos succeeded (targetReachable=true, refreshedLocalHostUuids=[hostUuid]),
        //    but GetAllCascadeTrajectories timed out (authoritativeSummaryLocalHostUuids=[]).
        let partialResult = ScopedWorkspaceSyncResult(
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/sample-svc",
                    displayName: "sample-svc",
                    activeBranch: "main",
                    isCloud: false,
                    originInstanceUuid: hostUuid,
                    originHostName: hostName
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: "conv-ios-active-3",
                    title: "Step Type Design",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/sample-svc",
                    branchName: "main",
                    status: .inProgress,
                    stepCount: 3,
                    updatedAt: Date(),
                    originInstanceUuid: hostUuid,
                    originHostName: hostName
                )
            ],
            relayInstances: [
                RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.36.0", status: .connected)
            ],
            refreshedLocalHostUuids: [hostUuid],
            refreshedLocalHostNames: [hostName],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 120,
            authoritativeSummaryLocalHostUuids: [],
            authoritativeSummaryLocalHostNames: []
        )

        var drawerRefreshCalls = 0
        store.hostRefreshExecutorOverrideForTesting = { _ in
            drawerRefreshCalls += 1
            if drawerRefreshCalls == 1 {
                return partialResult
            }
            return ScopedWorkspaceSyncResult(
                workspaces: partialResult.workspaces,
                summaries: [
                    CascadeSummary(
                        cascadeId: "conv-ios-hist-1",
                        title: "Historical Architecture",
                        projectSlug: "sample-svc",
                        workspaceUri: "file:///Users/dev/sample-svc",
                        branchName: "main",
                        status: .done,
                        stepCount: 10,
                        updatedAt: Date().addingTimeInterval(-300),
                        originInstanceUuid: hostUuid,
                        originHostName: hostName
                    ),
                    CascadeSummary(
                        cascadeId: "conv-ios-active-3",
                        title: "Step Type Design",
                        projectSlug: "sample-svc",
                        workspaceUri: "file:///Users/dev/sample-svc",
                        branchName: "main",
                        status: .inProgress,
                        stepCount: 4,
                        updatedAt: Date(),
                        originInstanceUuid: hostUuid,
                        originHostName: hostName
                    )
                ],
                relayInstances: partialResult.relayInstances,
                refreshedLocalHostUuids: [hostUuid],
                refreshedLocalHostNames: [hostName],
                refreshedCloud: false,
                targetReachable: true,
                latencyMs: 90,
                authoritativeSummaryLocalHostUuids: [hostUuid],
                authoritativeSummaryLocalHostNames: [hostName]
            )
        }

        let firstOk = await store.refreshConversationsForHostScope(.localHost(id: hostUuid, name: hostName), forceFullSync: true)
        XCTAssertTrue(firstOk)
        let idsAfterPartial = Set(store.summaries.map(\.cascadeId))
        XCTAssertEqual(
            idsAfterPartial,
            Set(["conv-ios-hist-1", "conv-ios-hist-2", "conv-ios-active-3"]),
            "Partial sync without authoritative GetAllCascadeTrajectories must preserve cached conversations while merging Jetbox updates"
        )
        XCTAssertTrue(store.hasIncompleteSummarySync)

        // 2. Opening drawer immediately refreshes despite a 60s minInterval because sync was incomplete
        let drawerRefreshed = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: 60.0)
        XCTAssertTrue(drawerRefreshed)
        XCTAssertEqual(drawerRefreshCalls, 2)
        XCTAssertFalse(store.hasIncompleteSummarySync)
        // Authoritative sync now reconciles removed history cleanly
        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), Set(["conv-ios-hist-1", "conv-ios-active-3"]))

        // 3. Re-opening drawer immediately after complete sync is throttled
        let throttled = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: 60.0)
        XCTAssertFalse(throttled)
        XCTAssertEqual(drawerRefreshCalls, 2)

        // 4. Unified isDrawerSyncing reflects refresh/connecting state in live mode only
        XCTAssertFalse(store.isDrawerSyncing)
        store.isRefreshingSummaries = true
        XCTAssertTrue(store.isDrawerSyncing)
        store.isVerificationMode = true
        XCTAssertFalse(store.isDrawerSyncing)
    }
}

private actor DraftSendCaptureKmpEngineDouble: AntigravityKmpEnginePort {
    struct RecordedSend: Sendable {
        let cascadeId: String
        let workspaceUri: String
        let localProjectId: String?
        let isOptimisticDraft: Bool
    }

    nonisolated var engineName: String { "DraftSendCaptureKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=DraftSendCaptureKmpEngineDouble" }

    private var nextResolvedId: String = "srv-default"
    private var calls: [RecordedSend] = []

    func setNextResolvedCascadeId(_ id: String) {
        nextResolvedId = id
    }

    func recordedCount() -> Int { calls.count }
    func recordedCalls() -> [RecordedSend] { calls }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [], isSelectedHostOnline: true)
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
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 5, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 5)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] { [] }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { nextResolvedId }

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
            deliveryStrategy: .unspecified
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
        deliveryStrategy: MessageDeliveryStrategy
    ) async throws -> KmpSendMessageResult {
        calls.append(
            RecordedSend(
                cascadeId: cascadeId,
                workspaceUri: workspaceUri,
                localProjectId: localProjectId,
                isOptimisticDraft: isOptimisticDraft
            )
        )
        return KmpSendMessageResult(resolvedCascadeId: nextResolvedId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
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

private actor AutomationAndOutboxMigrationKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "AutomationAndOutboxMigrationKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=AutomationAndOutboxMigrationKmpEngineDouble" }
    var listAutomationsIncludeAllFlags: [Bool] = []
    var replayResult = KmpOutboxReplayResult(replayedCount: 0)

    func setReplayResult(_ result: KmpOutboxReplayResult) {
        replayResult = result
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult { HostReachabilityProbeResult(latencyMs: 10) }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { KmpFederatedSyncResult(workspaces: [], summaries: []) }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { replayResult.replayedCount }
    func replayPendingOutboxWithMigrations(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> KmpOutboxReplayResult { replayResult }
    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? {
        listAutomationsIncludeAllFlags.append(includeAllOnlineLocalHosts)
        guard includeAllOnlineLocalHosts else { return [] }
        return [
            AutomationItem(
                id: "auto-peer-1",
                title: "Morning PR Summary",
                projectSlug: "sample-svc",
                scheduleSummary: "sample-svc · Weekdays 09:00 · Flash",
                section: .scheduled,
                nextRunText: "Tomorrow, 09:00",
                lastRunText: "Succeeded · 1h ago",
                originInstanceUuid: "inst-online-2"
            )
        ]
    }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
    func resolveGitHubPullRequests(_ pullRequests: [GitHubPullRequestInfo], forceRefresh: Bool) async -> [GitHubPullRequestInfo] { [] }
    nonisolated func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo) {}
}

private final class SendPerfLiveHub: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: AsyncStream<KmpLiveChatUpdate>.Continuation?

    func makeLiveStream() -> AsyncStream<KmpLiveChatUpdate> {
        AsyncStream { continuation in
            self.lock.lock()
            self.continuation = continuation
            self.lock.unlock()
        }
    }

    func emit(_ update: KmpLiveChatUpdate) {
        lock.lock()
        let cont = continuation
        lock.unlock()
        cont?.yield(update)
    }
}

private actor SendPerfKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "SendPerfKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=SendPerfKmpEngineDouble" }

    private let hub = SendPerfLiveHub()
    var syncStepsCalls: [String] = []
    var forceSyncStepsCalls: [String] = []
    var nextResolvedCascadeId: String?

    func setNextResolvedCascadeId(_ cid: String?) {
        nextResolvedCascadeId = cid
    }

    func emitLiveUpdate(_ update: KmpLiveChatUpdate) {
        hub.emit(update)
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Synced")
        ]
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncStepsCalls.append(cascadeId)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "ForceSynced")
        ]
    }

    nonisolated func startLiveChatStream(cascadeId: String, isCloud: Bool, instanceUuidOverride: String?) {}
    nonisolated func stopLiveChatStream() {}
    nonisolated func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> { hub.makeLiveStream() }
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> { AsyncStream { $0.finish() } }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        nextResolvedCascadeId ?? "srv-perf-new"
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
        let resolved = nextResolvedCascadeId ?? cascadeId
        nextResolvedCascadeId = nil
        return KmpSendMessageResult(resolvedCascadeId: resolved, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor GatedResumeSyncKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "GatedResumeSyncKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=GatedResumeSyncKmpEngineDouble" }
    private let cascadeId: String
    private var gateOpen: Bool = false
    private var waiters: [CheckedContinuation<Void, Never>] = []
    var forceSyncCalls: Int = 0
    var recordedEvents: [String] = []

    init(cascadeId: String) {
        self.cascadeId = cascadeId
    }

    func releaseGate() {
        gateOpen = true
        let pending = waiters
        waiters.removeAll()
        for cont in pending {
            cont.resume()
        }
    }

    func resetGateForNextFetch() {
        gateOpen = false
    }

    private func waitForGate() async {
        if gateOpen { return }
        await withCheckedContinuation { cont in
            waiters.append(cont)
        }
    }

    func resetTransportConnectionPool(reason: String, force: Bool) async {
        recordedEvents.append("resetPool:force=\(force)")
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [])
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [])
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, availableRelayInstances: [], activeRelayInstance: nil, isSelectedHostOnline: true, isCloudReachable: true)
    }

    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], availableRelayInstances: [], succeededInstanceUuids: [], cloudSucceeded: true, latencyMs: 10)
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        try await forceSyncSteps(cascadeId: cascadeId, knownStepCount: knownStepCount, isCloud: isCloud, instanceUuidOverride: instanceUuidOverride)
    }

    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        forceSyncCalls += 1
        recordedEvents.append("forceSyncSteps")
        await waitForGate()
        return [
            CascadeStep(
                cascadeId: self.cascadeId,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Fix divider"
            ),
            CascadeStep(
                cascadeId: self.cascadeId,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Divider fixed!", thinking: "Checked.")
            )
        ]
    }

    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { cascadeId }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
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
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
    func resolveGitHubPullRequests(_ pullRequests: [GitHubPullRequestInfo], forceRefresh: Bool) async -> [GitHubPullRequestInfo] { [] }
    nonisolated func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo) {}
}

private actor ModelCatalogKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "ModelCatalogKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=ModelCatalogKmpEngineDouble" }
    var fetchModelCatalogCalls: Int = 0
    var returnOfflineFallback: Bool = false

    func setReturnOfflineFallback(_ value: Bool) {
        returnOfflineFallback = value
    }

    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? {
        fetchModelCatalogCalls += 1
        if returnOfflineFallback {
            return AntigravityRPCClient.LiveModelCatalogResult(
                models: CascadeModelConfig.liveDefaultCatalog,
                isFromLiveServer: false
            )
        }
        return AntigravityRPCClient.LiveModelCatalogResult(
            models: [
                CascadeModelConfig(
                    modelId: "MODEL_HYDROGEN_HIGH",
                    displayName: "Gemini 4 Hydrogen",
                    subtitle: "Fast execution",
                    effort: .high,
                    supportedEfforts: [.medium, .high],
                    isNewBadge: true,
                    effortVariantModelIds: [
                        "medium": "MODEL_HYDROGEN_MED",
                        "high": "MODEL_HYDROGEN_HIGH"
                    ]
                ),
                CascadeModelConfig(
                    modelId: "MODEL_CARBON_PRO",
                    displayName: "Gemini 4 Carbon",
                    subtitle: "Balanced SWE reasoning",
                    badgeTitle: "Paid Pro",
                    supportedEfforts: [],
                    isDisabled: true,
                    disabledReason: "Paid Pro",
                    requiresPaidPlan: true
                ),
                CascadeModelConfig(
                    modelId: "MODEL_NEON_PRO",
                    displayName: "Gemini 4 Neon",
                    subtitle: "Frontier reasoning",
                    badgeTitle: "Paid Pro",
                    supportedEfforts: [],
                    isDisabled: true,
                    disabledReason: "Paid Pro",
                    requiresPaidPlan: true
                )
            ],
            defaultModelId: "MODEL_NEON_PRO",
            usageQuota: ModelUsageQuota(
                geminiFiveHourRemaining: 0.82,
                planDisplayName: "Antigravity Starter"
            ),
            isFromLiveServer: true,
            accountPlanDisplayName: "Antigravity Starter",
            isStarterOrFreeTier: true
        )
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 8,
            workspaces: [],
            summaries: [],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        BackendHandshakeResult(latencyMs: 8, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 8, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], succeededInstanceUuids: [], latencyMs: 8)
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cid" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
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

private actor NilClientRecoveryKmpEngineDouble: AntigravityKmpEnginePort {
    enum ConnectOutcome: Sendable {
        case fail404
        case succeedOnline
    }

    private let hostUuid: String
    private let hostName: String
    private var nextOutcome: ConnectOutcome = .fail404
    private let activeClientBox = LockedBoolBox(false)
    private(set) var poolResetCount: Int = 0

    init(hostUuid: String, hostName: String) {
        self.hostUuid = hostUuid
        self.hostName = hostName
    }

    func setNextConnectOutcome(_ outcome: ConnectOutcome) {
        nextOutcome = outcome
    }

    func setHasActiveClient(_ active: Bool) {
        activeClientBox.set(active)
    }

    func resetTransportConnectionPool(reason: String, force: Bool) async {
        poolResetCount += 1
    }

    nonisolated var engineName: String { "NilClientRecoveryKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=NilClientRecoveryKmpEngineDouble" }
    nonisolated var hasActiveBackendClient: Bool { activeClientBox.get() }
}

private final class MetadataTimeoutMockState: @unchecked Sendable {
    private let lock = NSLock()
    var hostUuid: String = "uuid-ios-meta-timeout-v2"
    var userStatusCalls: Int = 0

    func reset(hostUuid: String) {
        lock.lock()
        self.hostUuid = hostUuid
        self.userStatusCalls = 0
        lock.unlock()
    }

    func recordUserStatus() {
        lock.lock()
        self.userStatusCalls += 1
        lock.unlock()
    }

    func snapshot() -> (String, Int) {
        lock.lock()
        defer { lock.unlock() }
        return (hostUuid, userStatusCalls)
    }
}

private final class MetadataTimeoutMockRelayURLProtocol: URLProtocol {
    static let state = MetadataTimeoutMockState()

    static func reset(hostUuid: String) {
        state.reset(hostUuid: hostUuid)
    }

    static func userStatusCallCount() -> Int {
        state.snapshot().1
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let path = url.path
        let query = url.query ?? ""
        let hostUuid = Self.state.snapshot().0

        if path.hasSuffix("/ListInstances") {
            let body = "[[[\"\(hostUuid)\",[\"mbp01a2b3c-dark-ray\",\"2.36.0\",true],1,[1740000000,0]]],5]"
            let response = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json+protobuf"]
            )!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(body.utf8))
            client?.urlProtocolDidFinishLoading(self)
            return
        }

        if path.hasSuffix("/ProxyCommand") && query.contains("GetUserStatus") {
            Self.state.recordUserStatus()
            client?.urlProtocol(self, didFailWithError: URLError(.timedOut))
            return
        }

        if path.hasSuffix("/ProxyCommand") {
            let inner = query.contains("GetAllCascadeTrajectories")
                ? #"{"trajectorySummaries":{}}"#
                : #"{"workspaceInfos":[]}"#
            let b64 = Data(inner.utf8).base64EncodedString()
            let body = "[\"\(b64)\",[[\"content-type\",\"application/json\"]]]"
            let response = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json+protobuf"]
            )!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(body.utf8))
            client?.urlProtocolDidFinishLoading(self)
            return
        }

        let response = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

private final class TransientReconnectMockState: @unchecked Sendable {
    private let lock = NSLock()
    var hostUuid: String = "uuid-ios-transient-reconnect-v1"
    var remainingUnregisteredFailures: Int = 0
    var proxyCalls: Int = 0

    func reset(hostUuid: String) {
        lock.lock()
        self.hostUuid = hostUuid
        self.remainingUnregisteredFailures = 0
        self.proxyCalls = 0
        lock.unlock()
    }

    func injectUnregistered(count: Int) {
        lock.lock()
        self.remainingUnregisteredFailures = count
        lock.unlock()
    }

    func nextProxyAction() -> (hostUuid: String, shouldFailUnregistered: Bool) {
        lock.lock()
        defer { lock.unlock() }
        proxyCalls += 1
        if remainingUnregisteredFailures > 0 {
            remainingUnregisteredFailures -= 1
            return (hostUuid, true)
        }
        return (hostUuid, false)
    }

    func snapshot() -> (hostUuid: String, proxyCalls: Int) {
        lock.lock()
        defer { lock.unlock() }
        return (hostUuid, proxyCalls)
    }
}

private final class TransientReconnectMockRelayURLProtocol: URLProtocol {
    static let state = TransientReconnectMockState()

    static func reset(hostUuid: String) {
        state.reset(hostUuid: hostUuid)
    }

    static func injectTransientUnregistered(count: Int) {
        state.injectUnregistered(count: count)
    }

    static func proxyCallCount() -> Int {
        state.snapshot().proxyCalls
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let path = url.path
        let hostUuid = Self.state.snapshot().hostUuid

        if path.hasSuffix("/ListInstances") {
            let body = "[[[\"\(hostUuid)\",[\"dev-workstation\",\"2.36.0\",true],1,[1740000000,0]]],5]"
            let response = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json+protobuf"]
            )!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(body.utf8))
            client?.urlProtocolDidFinishLoading(self)
            return
        }

        if path.hasSuffix("/ProxyCommand") {
            let action = Self.state.nextProxyAction()
            if action.shouldFailUnregistered {
                let errBody = #"{"error":{"code":400,"message":"INSTANCE_NOT_REGISTERED"}}"#
                let response = HTTPURLResponse(
                    url: url,
                    statusCode: 400,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json"]
                )!
                client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
                client?.urlProtocol(self, didLoad: Data(errBody.utf8))
                client?.urlProtocolDidFinishLoading(self)
                return
            }
            let inner = #"{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/demo-repo","gitRootUri":"file:///Users/dev/demo-repo"}]}"#
            let b64 = Data(inner.utf8).base64EncodedString()
            let body = "[\"\(b64)\",[[\"content-type\",\"application/json\"]]]"
            let response = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json+protobuf"]
            )!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(body.utf8))
            client?.urlProtocolDidFinishLoading(self)
            return
        }

        let response = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

private extension NilClientRecoveryKmpEngineDouble {

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "offline")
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
        switch nextOutcome {
        case .fail404:
            activeClientBox.set(false)
            throw AntigravityRPCError.httpError(
                statusCode: 404,
                body: "Signed in to Google, but no online Antigravity Desktop instances were found"
            )
        case .succeedOnline:
            activeClientBox.set(true)
            let inst = RelayInstanceInfo(uuid: hostUuid, name: self.hostName, version: "2.36.0", status: .connected)
            return BackendHandshakeResult(
                latencyMs: 28,
                workspaces: [],
                summaries: [],
                serverVersion: "2.36.0",
                resolvedHostname: self.hostName,
                resolvedInstanceUuid: hostUuid,
                resolvedAuthUser: "0",
                availableRelayInstances: [inst],
                isSelectedHostOnline: true,
                isCloudReachable: true,
                succeededInstanceUuids: [hostUuid],
                initialSyncCompleted: true
            )
        }
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback, verifyEndToEnd: false)
    }

    func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> HostReachabilityProbeResult {
        guard activeClientBox.get() else {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "No active backend client")
        }
        let inst = RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.36.0", status: .connected)
        return HostReachabilityProbeResult(
            latencyMs: 22,
            availableRelayInstances: [inst],
            activeRelayInstance: inst,
            isSelectedHostOnline: true,
            isCloudReachable: true
        )
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        let inst = RelayInstanceInfo(uuid: hostUuid, name: hostName, version: "2.36.0", status: .connected)
        return KmpFederatedSyncResult(
            workspaces: [],
            summaries: [],
            availableRelayInstances: [inst],
            succeededInstanceUuids: [hostUuid],
            cloudSucceeded: true,
            latencyMs: 22
        )
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cas-1" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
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

private final class LockedBoolBox: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Bool
    init(_ initial: Bool) { self.value = initial }
    func get() -> Bool { lock.lock(); defer { lock.unlock() }; return value }
    func set(_ next: Bool) { lock.lock(); defer { lock.unlock() }; value = next }
}

private actor RelayStatusSyncKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "RelayStatusSyncKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=RelayStatusSyncKmpEngineDouble" }
    nonisolated var isSummaryStreamHealthy: Bool { hub.isSummaryStreamHealthy() }

    private let initialInstances: [RelayInstanceInfo]
    private var probeInstances: [RelayInstanceInfo]
    private let cascadeId: String
    private let hub = ConnectionRecoveryStreamHub()
    var probeCount: Int = 0
    var preloadCalls: [String] = []

    init(
        initialInstances: [RelayInstanceInfo],
        probeInstances: [RelayInstanceInfo],
        cascadeId: String
    ) {
        self.initialInstances = initialInstances
        self.probeInstances = probeInstances
        self.cascadeId = cascadeId
        self.hub.setSummaryStreamHealthy(true)
    }

    nonisolated func emitConnectionSnapshot(_ snapshot: KmpConnectionStateSnapshot) {
        hub.yieldConnection(snapshot)
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [])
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
        let primary = initialInstances.first(where: { $0.uuid == resolvedInstanceUuid })
            ?? initialInstances.first
            ?? RelayInstanceInfo(uuid: "host-default", name: hostName, status: .connected)
        let summary = CascadeSummary(
            cascadeId: cascadeId,
            title: "Live status check",
            projectSlug: "PocketAntigravity",
            workspaceUri: "file:///Users/dev/PocketAntigravity",
            status: .done,
            stepCount: 2,
            originInstanceUuid: primary.uuid,
            originHostName: primary.name,
            hasResolvedTitle: true
        )
        return BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [summary],
            serverVersion: "2.36.0",
            resolvedHostname: primary.name,
            resolvedInstanceUuid: primary.uuid,
            resolvedAuthUser: authUser ?? "0",
            availableRelayInstances: initialInstances,
            isSelectedHostOnline: primary.status.isReachable,
            succeededInstanceUuids: initialInstances.filter(\.status.isReachable).map(\.uuid),
            initialSyncCompleted: true
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback, verifyEndToEnd: false)
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> HostReachabilityProbeResult {
        probeCount += 1
        let active = probeInstances.first(where: \.status.isReachable) ?? probeInstances.first
        return HostReachabilityProbeResult(
            latencyMs: 14,
            availableRelayInstances: probeInstances,
            activeRelayInstance: active,
            relayTopologyChanged: true,
            relayMetadataChanged: false,
            isSelectedHostOnline: active?.status.isReachable ?? false
        )
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(
            workspaces: [],
            summaries: [],
            availableRelayInstances: probeInstances,
            succeededInstanceUuids: probeInstances.filter(\.status.isReachable).map(\.uuid),
            cloudSucceeded: true,
            latencyMs: 14
        )
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        [
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Check host status"
            ),
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Hosts synced")
            )
        ]
    }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        preloadCalls.append(cascadeId)
        return try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        cascadeId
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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { hub.makeSummaryStream() }
    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> { hub.makeConnectionStream() }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor DeltaAndLiveStreamKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "DeltaAndLiveStreamKmpEngineDouble" }
    let deltaToReturn: [CascadeStep]
    var deltaStartIndices: [Int] = []
    var fullSyncCalls: Int = 0

    init(deltaToReturn: [CascadeStep]) {
        self.deltaToReturn = deltaToReturn
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 5, availableRelayInstances: [], activeRelayInstance: nil, isSelectedHostOnline: true)
    }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        fullSyncCalls += 1
        return []
    }
    func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        deltaStartIndices.append(startIndex)
        return deltaToReturn
    }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor UnregisteredRelayKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "UnregisteredRelayKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=UnregisteredRelayKmpEngineDouble" }

    let hostUuid: String
    var startConversationCalls = 0
    var sendMessageCalls = 0

    init(hostUuid: String) {
        self.hostUuid = hostUuid
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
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
        BackendHandshakeResult(
            latencyMs: 120,
            workspaces: [],
            summaries: [],
            resolvedHostname: hostUuid,
            resolvedInstanceUuid: hostUuid,
            availableRelayInstances: [
                RelayInstanceInfo(uuid: hostUuid, name: hostUuid, status: .disconnected)
            ],
            isSelectedHostOnline: false,
            succeededInstanceUuids: [],
            initialSyncCompleted: false
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback, verifyEndToEnd: false)
    }

    func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> HostReachabilityProbeResult {
        let offlineInst = RelayInstanceInfo(uuid: hostUuid, name: hostUuid, status: .disconnected)
        return HostReachabilityProbeResult(
            latencyMs: 90,
            availableRelayInstances: [offlineInst],
            activeRelayInstance: offlineInst,
            isSelectedHostOnline: false
        )
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        throw AntigravityRPCError.httpError(
            statusCode: 400,
            body: """
            [9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED"]]]
            """
        )
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        []
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        startConversationCalls += 1
        throw AntigravityRPCError.httpError(statusCode: 400, body: """
        [9,"instance not registered"]
        """)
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
        sendMessageCalls += 1
        return KmpSendMessageResult(
            resolvedCascadeId: cascadeId,
            dispatchedLive: false,
            queuedInOutbox: true,
            errorMessage: "Desktop instance is offline or no longer registered with Cloud Relay.",
            hostOfflineDetected: true
        )
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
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

private actor MultiHostKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "MultiHostKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=MultiHostKmpEngineDouble" }

    private let mbpUuid = "uuid-mbp"
    private let miniUuid = "uuid-macmini"
    private let miniName = "devstation-mac-mini-local-swift-vapor"

    var refreshedScopes: [AgentsHostFilterScope] = []
    var switchedInstances: [String] = []

    private var relayList: [RelayInstanceInfo] {
        [
            RelayInstanceInfo(uuid: mbpUuid, name: "MacBook Pro", status: .connected),
            RelayInstanceInfo(uuid: miniUuid, name: miniName, status: .connected)
        ]
    }

    private var cloudProject: ProjectWorkspace {
        ProjectWorkspace(
            id: "cloud:venciallee/PocketAntigravity",
            name: "venciallee/PocketAntigravity",
            pathDisplay: "Cloud · venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            runtime: .cloud,
            hostName: "Cloud",
            cloudProjectId: "cloud-pocket-1"
        )
    }

    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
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
        BackendHandshakeResult(
            latencyMs: 20,
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/mbp/ios-app",
                    displayName: "ios-app",
                    isCloud: false,
                    originInstanceUuid: mbpUuid,
                    originHostName: "MacBook Pro"
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: "cas-mbp-1",
                    title: "MBP Build",
                    projectSlug: "ios-app",
                    workspaceUri: "file:///Users/mbp/ios-app",
                    status: .done,
                    stepCount: 2,
                    originInstanceUuid: mbpUuid,
                    originHostName: "MacBook Pro"
                )
            ],
            cloudProjects: [cloudProject],
            resolvedHostname: "MacBook Pro",
            resolvedInstanceUuid: mbpUuid,
            availableRelayInstances: relayList,
            isSelectedHostOnline: true
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 12, availableRelayInstances: relayList, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        refreshedScopes.append(hostScope)
        switch hostScope {
        case .localHost(let id, _) where id == miniUuid:
            return KmpFederatedSyncResult(
                workspaces: [
                    WorkspaceInfo(
                        workspaceUri: "file:///Users/mini/vapor-backend",
                        displayName: "vapor-backend",
                        isCloud: false,
                        originInstanceUuid: miniUuid,
                        originHostName: miniName
                    ),
                    WorkspaceInfo(
                        workspaceUri: "file:///Users/mini/PocketAntigravity",
                        displayName: "PocketAntigravity",
                        isCloud: false,
                        originInstanceUuid: miniUuid,
                        originHostName: miniName
                    )
                ],
                summaries: [
                    CascadeSummary(
                        cascadeId: "cas-mini-1",
                        title: "Vapor Migration",
                        projectSlug: "vapor-backend",
                        workspaceUri: "file:///Users/mini/vapor-backend",
                        status: .done,
                        stepCount: 3,
                        originInstanceUuid: miniUuid,
                        originHostName: miniName
                    )
                ],
                cloudProjects: [],
                availableRelayInstances: relayList,
                succeededInstanceUuids: [miniUuid],
                cloudSucceeded: false,
                latencyMs: 18
            )
        case .antigravityCloud:
            return KmpFederatedSyncResult(
                workspaces: [],
                summaries: [],
                cloudProjects: [cloudProject],
                availableRelayInstances: relayList,
                succeededInstanceUuids: [],
                cloudSucceeded: true,
                latencyMs: 15
            )
        default:
            return KmpFederatedSyncResult(
                workspaces: [
                    WorkspaceInfo(
                        workspaceUri: "file:///Users/mbp/ios-app",
                        displayName: "ios-app",
                        isCloud: false,
                        originInstanceUuid: mbpUuid,
                        originHostName: "MacBook Pro"
                    )
                ],
                summaries: [],
                cloudProjects: [cloudProject],
                availableRelayInstances: relayList,
                succeededInstanceUuids: [mbpUuid],
                cloudSucceeded: true,
                latencyMs: 15
            )
        }
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cid-new" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async { switchedInstances.append(instance.uuid) }
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor PreloadTestingKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "PreloadTestingKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=PreloadTestingKmpEngineDouble" }

    let unhydratedCascadeId: String
    var preloadCalls: [String] = []

    init(unhydratedCascadeId: String) {
        self.unhydratedCascadeId = unhydratedCascadeId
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
            workspaces: [
                WorkspaceInfo(
                    workspaceUri: "file:///Users/dev/sample_app_ai",
                    displayName: "sample_app_ai",
                    activeBranch: "main"
                )
            ],
            summaries: [
                CascadeSummary(
                    cascadeId: unhydratedCascadeId,
                    title: "New Conversation",
                    projectSlug: "sample_app_ai",
                    workspaceUri: "file:///Users/dev/sample_app_ai",
                    status: .done,
                    stepCount: 2,
                    hasResolvedTitle: false
                )
            ],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        [
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Fix SampleApp startup tracing"
            ),
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Tracing optimized and cached.")
            )
        ]
    }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        preloadCalls.append(cascadeId)
        return try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cid-preload-created" }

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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
        AsyncStream { $0.finish() }
    }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private final class StreamHub: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: AsyncStream<[CascadeSummary]>.Continuation?

    func makeStream() -> AsyncStream<[CascadeSummary]> {
        AsyncStream { cont in
            self.lock.lock()
            self.continuation = cont
            self.lock.unlock()
        }
    }

    func yield(_ summaries: [CascadeSummary]) {
        lock.lock()
        let cont = continuation
        lock.unlock()
        cont?.yield(summaries)
    }
}

private actor StreamingKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "StreamingKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=StreamingKmpEngineDouble trace=mock" }
    private let hub = StreamHub()
    var syncStepsCalls: [String] = []
    var syncStepsInstanceOverrides: [String?] = []

    nonisolated func emit(_ summaries: [CascadeSummary]) {
        hub.yield(summaries)
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 10,
            workspaces: [WorkspaceInfo(workspaceUri: "file:///Users/dev/code/ledger-svc", displayName: "ledger-svc", activeBranch: "main")],
            summaries: [
                CascadeSummary(
                    cascadeId: "kmp-live-session-1",
                    title: "KMP Powered Session",
                    projectSlug: "ledger-svc",
                    workspaceUri: "file:///Users/dev/code/ledger-svc",
                    status: .done,
                    stepCount: 2,
                    updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
                    isUnread: true
                )
            ],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        syncStepsInstanceOverrides.append(instanceUuidOverride)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "World"))
        ]
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cid-stream-created" }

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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { hub.makeStream() }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor SlowStepKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "SlowStepKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=SlowStepKmpEngineDouble" }

    var syncStepsCalls: [String] = []
    var syncStepsInstanceOverrides: [String?] = []
    var forceSyncStepsCalls: [String] = []

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 10,
            workspaces: [WorkspaceInfo(workspaceUri: "file:///Users/dev/code/app", displayName: "app", activeBranch: "main")],
            summaries: [
                CascadeSummary(
                    cascadeId: "kmp-coalesce-1",
                    title: "Settled Idle Chat",
                    projectSlug: "app",
                    workspaceUri: "file:///Users/dev/code/app",
                    status: .done,
                    stepCount: 2,
                    updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
                    isUnread: false
                )
            ],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        syncStepsInstanceOverrides.append(instanceUuidOverride)
        try? await Task.sleep(nanoseconds: 90_000_000)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "World"))
        ]
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncStepsCalls.append(cascadeId)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Hello"),
            CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Force Refreshed"))
        ]
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String { "cid-coalesce-created" }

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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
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

private actor ProbeStateToggleKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "ProbeStateToggleKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=ProbeStateToggleKmpEngineDouble" }

    let hostUuid: String
    private var online: Bool = true
    var probeCallCount: Int = 0
    var lastVerifyEndToEnd: Bool? = nil

    init(hostUuid: String) {
        self.hostUuid = hostUuid
    }

    func setOnline(_ value: Bool) {
        online = value
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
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
        throw AntigravityRPCError.invalidEndpoint
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback, verifyEndToEnd: false)
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> HostReachabilityProbeResult {
        probeCallCount += 1
        lastVerifyEndToEnd = verifyEndToEnd
        let inst = RelayInstanceInfo(
            uuid: hostUuid,
            name: "MacBook Pro",
            version: "2.34.0",
            status: online ? .connected : .disconnected
        )
        return HostReachabilityProbeResult(
            latencyMs: 28,
            availableRelayInstances: [inst],
            activeRelayInstance: inst,
            relayTopologyChanged: false,
            relayMetadataChanged: false,
            isSelectedHostOnline: online
        )
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        []
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "cid-probe-test"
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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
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

private actor SendRecoveryKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "SendRecoveryKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=SendRecoveryKmpEngineDouble" }

    private var nextResult: KmpSendMessageResult?

    func setNextResult(_ result: KmpSendMessageResult) {
        self.nextResult = result
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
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
        BackendHandshakeResult(
            latencyMs: 10,
            workspaces: [],
            summaries: [],
            resolvedHostname: hostName,
            resolvedInstanceUuid: "host-recovery",
            availableRelayInstances: [
                RelayInstanceInfo(uuid: "host-recovery", name: hostName, status: .connected)
            ],
            isSelectedHostOnline: true,
            succeededInstanceUuids: ["host-recovery"],
            initialSyncCompleted: true
        )
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        []
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "v1/start-created"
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
        if let configured = nextResult {
            return configured
        }
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private actor EchoingSlowStepKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "EchoingSlowStepKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=EchoingSlowStepKmpEngineDouble" }
    private let hub = StreamHub()

    var syncStepsCalls: [String] = []
    var syncStepsInstanceOverrides: [String?] = []
    var forceSyncStepsCalls: [String] = []

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(
            latencyMs: 10,
            workspaces: [WorkspaceInfo(workspaceUri: "file:///Users/dev/code/app", displayName: "app", activeBranch: "main")],
            summaries: [
                CascadeSummary(
                    cascadeId: "kmp-echo-1",
                    title: "Historical Chat",
                    projectSlug: "app",
                    workspaceUri: "file:///Users/dev/code/app",
                    status: .unspecified,
                    stepCount: 1,
                    updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
                    isUnread: false
                )
            ],
            resolvedHostname: hostName,
            isSelectedHostOnline: true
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        syncStepsCalls.append(cascadeId)
        syncStepsInstanceOverrides.append(instanceUuidOverride)
        // Mimic KMP `applyHydratedStepsMetadata` emitting updated summary (stepCount 1 -> 2)
        // right before returning the fetched steps across SKIE!
        hub.yield([
            CascadeSummary(
                cascadeId: cascadeId,
                title: "Historical Chat",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/code/app",
                status: .done,
                stepCount: 2,
                updatedAt: Date(timeIntervalSince1970: 1_700_000_000),
                isUnread: false
            )
        ])
        try? await Task.sleep(nanoseconds: 60_000_000)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Open history"),
            CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Loaded cleanly"))
        ]
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncStepsCalls.append(cascadeId)
        return [
            CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Open history"),
            CascadeStep(cascadeId: cascadeId, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Loaded cleanly"))
        ]
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "kmp-echo-new"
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
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { hub.makeStream() }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private final class ConnectionRecoveryStreamHub: @unchecked Sendable {
    private let lock = NSLock()
    private var summaryContinuations: [UUID: AsyncStream<[CascadeSummary]>.Continuation] = [:]
    private var connectionContinuations: [UUID: AsyncStream<KmpConnectionStateSnapshot>.Continuation] = [:]
    private var streamHealthy: Bool = false

    func setSummaryStreamHealthy(_ healthy: Bool) {
        lock.lock()
        streamHealthy = healthy
        lock.unlock()
    }

    func isSummaryStreamHealthy() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return streamHealthy
    }

    func makeSummaryStream() -> AsyncStream<[CascadeSummary]> {
        let id = UUID()
        return AsyncStream { continuation in
            lock.lock()
            summaryContinuations[id] = continuation
            lock.unlock()
            continuation.onTermination = { _ in
                self.lock.lock()
                self.summaryContinuations.removeValue(forKey: id)
                self.lock.unlock()
            }
        }
    }

    func makeConnectionStream() -> AsyncStream<KmpConnectionStateSnapshot> {
        let id = UUID()
        return AsyncStream { continuation in
            lock.lock()
            connectionContinuations[id] = continuation
            lock.unlock()
            continuation.onTermination = { _ in
                self.lock.lock()
                self.connectionContinuations.removeValue(forKey: id)
                self.lock.unlock()
            }
        }
    }

    func yieldSummary(_ summaries: [CascadeSummary]) {
        lock.lock()
        let targets = Array(summaryContinuations.values)
        lock.unlock()
        for c in targets { c.yield(summaries) }
    }

    func yieldConnection(_ snapshot: KmpConnectionStateSnapshot) {
        lock.lock()
        let targets = Array(connectionContinuations.values)
        lock.unlock()
        for c in targets { c.yield(snapshot) }
    }
}

private actor ConnectionRecoveryKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "ConnectionRecoveryKmpEngineDouble" }
    nonisolated var supportsNativeLiveChatStream: Bool { true }
    private let hub = ConnectionRecoveryStreamHub()
    private let stepsToReturn: [CascadeStep]

    var startedLiveChatStreamIds: [String] = []
    var forceSyncCalls: Int = 0
    var sentMessages: [String] = []

    init(stepsToReturn: [CascadeStep]) {
        self.stepsToReturn = stepsToReturn
    }

    nonisolated var isSummaryStreamHealthy: Bool {
        hub.isSummaryStreamHealthy()
    }

    nonisolated func setSummaryStreamHealthy(_ healthy: Bool) {
        hub.setSummaryStreamHealthy(healthy)
    }

    nonisolated func yieldSummary(_ summaries: [CascadeSummary]) {
        hub.yieldSummary(summaries)
    }

    nonisolated func yieldConnectionState(_ snapshot: KmpConnectionStateSnapshot) {
        hub.yieldConnection(snapshot)
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], latencyMs: 10)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        stepsToReturn
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncCalls += 1
        return stepsToReturn
    }

    nonisolated func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {
        Task {
            await self.recordLiveChatStreamStart(cascadeId)
        }
    }

    private func recordLiveChatStreamStart(_ cascadeId: String) {
        startedLiveChatStreamIds.append(cascadeId)
    }

    nonisolated func stopLiveChatStream() {}
    nonisolated func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> { AsyncStream { _ in } }
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { hub.makeSummaryStream() }
    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> { hub.makeConnectionStream() }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "cid-new"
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
        sentMessages.append(message)
        return KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

private final class DeliveryStateStreamBox: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: AsyncStream<KmpChatDeliveryStateSnapshot>.Continuation?
    private var buffered: [KmpChatDeliveryStateSnapshot] = []

    func makeStream() -> AsyncStream<KmpChatDeliveryStateSnapshot> {
        AsyncStream { cont in
            self.lock.lock()
            self.continuation = cont
            let pending = self.buffered
            self.buffered.removeAll()
            self.lock.unlock()
            for item in pending {
                cont.yield(item)
            }
        }
    }

    func emit(_ snapshot: KmpChatDeliveryStateSnapshot) {
        lock.lock()
        let cont = continuation
        if cont == nil {
            buffered.append(snapshot)
        }
        lock.unlock()
        cont?.yield(snapshot)
    }
}

private actor DeliveryStateKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "DeliveryStateKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=DeliveryStateKmpEngineDouble" }
    nonisolated let streamBox = DeliveryStateStreamBox()
    var dismissedCascadeIds: [String] = []

    nonisolated func emitDeliveryState(_ snapshot: KmpChatDeliveryStateSnapshot) {
        streamBox.emit(snapshot)
    }

    nonisolated func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot> {
        streamBox.makeStream()
    }

    func dismissFailedSend(cascadeId: String) async -> Bool {
        dismissedCascadeIds.append(cascadeId)
        return true
    }

    func hydratePersistedDeliveryState() async -> Bool {
        false
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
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
        BackendHandshakeResult(latencyMs: 10, workspaces: [], summaries: [], resolvedHostname: hostName, isSelectedHostOnline: true)
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 10, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], succeededInstanceUuids: [], latencyMs: 10)
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    nonisolated func startLiveChatStream(cascadeId: String, isCloud: Bool, instanceUuidOverride: String?) {}
    nonisolated func stopLiveChatStream() {}
    nonisolated func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> { AsyncStream { _ in } }
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
    nonisolated func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> { AsyncStream { _ in } }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "srv-new" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
