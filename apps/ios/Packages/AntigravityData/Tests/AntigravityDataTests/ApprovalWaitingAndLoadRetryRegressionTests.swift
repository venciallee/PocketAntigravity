import XCTest
@testable import AntigravityData

private actor ApprovalRetryTestKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "ApprovalRetryTestKmpEngineDouble" }
    nonisolated var lastHandshakeDiagnostic: String { "engine=ApprovalRetryTestKmpEngineDouble" }

    var syncStepsCalls: [String] = []
    var forceSyncStepsCalls: [String] = []
    var nextError: Error? = AntigravityRPCError.httpError(
        statusCode: 504,
        body: "Gateway timeout"
    )
    var nextSteps: [CascadeStep] = []

    func setNextResult(steps: [CascadeStep], error: Error? = nil) {
        self.nextSteps = steps
        self.nextError = error
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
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
        throw AntigravityRPCError.httpError(statusCode: 503, body: "Not connected")
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 12, isSelectedHostOnline: true)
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
        syncStepsCalls.append(cascadeId)
        if let err = nextError { throw err }
        return nextSteps
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        forceSyncStepsCalls.append(cascadeId)
        if let err = nextError { throw err }
        return nextSteps
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "cas-created"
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
        throw AntigravityRPCError.httpError(statusCode: 500, body: "Unused in test")
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}

@MainActor
final class ApprovalWaitingAndLoadRetryRegressionTests: XCTestCase {
    private func makeTempDir() -> URL {
        FileManager.default.temporaryDirectory
            .appendingPathComponent("PocketIonApprovalRetryTests-\(UUID().uuidString)", isDirectory: true)
    }

    private func makeWaitingCommandStep(cascadeId: String, stepIndex: Int = 6) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: .runCommand,
            status: .waiting,
            runCommand: RunCommandPayload(
                commandId: "cmd-sample-\(stepIndex)",
                commandLine: "git merge --squash feature/sample",
                proposedCommandLine: "git merge --squash feature/sample",
                cwd: "/Users/dev/sample-repo"
            ),
            requestedInteraction: RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "git merge --squash feature/sample",
                    cwd: "/Users/dev/sample-repo"
                ),
                rawMemberKey: "runCommand"
            )
        )
    }

    func testSteeredAndUnconfirmedOptimisticUserTurnsNeverSupersedeWaitingApproval() {
        let cid = "cas-waiting-cmd-ios"
        let waitingCmd = makeWaitingCommandStep(cascadeId: cid, stepIndex: 6)
        let steeredUser = CascadeStep(
            cascadeId: cid,
            stepIndex: 7,
            type: .userInput,
            status: .done,
            userInput: "What is this error?",
            deliveryStrategy: .nextInvocation
        )
        let optimisticUser = CascadeStep(
            cascadeId: cid,
            stepIndex: 8,
            type: .userInput,
            status: .done,
            userInput: "Check build logs",
            deliveryStrategy: .unspecified
        )

        XCTAssertFalse(
            CascadeStep.isSupersededWaitingStep(waitingCmd, in: [waitingCmd, steeredUser]),
            "Steered mid-turn user message must not supersede an active WAITING approval step"
        )
        XCTAssertEqual(
            CascadeStep.activeMainWaitingSteps(in: [waitingCmd, steeredUser]).map(\.stepIndex),
            [6]
        )
        XCTAssertFalse(
            CascadeStep.isSupersededWaitingStep(
                waitingCmd,
                in: [waitingCmd, optimisticUser],
                ignoringStepIndices: [8]
            ),
            "Unconfirmed local optimistic user message must not supersede an active WAITING approval step"
        )

        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .waiting,
            remoteSteps: [waitingCmd, optimisticUser],
            withinOptimisticSendWindow: false,
            ignoringOptimisticStepIndices: [8]
        )
        XCTAssertEqual(reconciled.status, .waiting)
        XCTAssertFalse(reconciled.stillActive)
    }

    func testFlushNextQueuedMessageDoesNotAutoFlushWhileWaitingForApproval() {
        let cid = "cas-flush-guard-waiting"
        let tempDir = makeTempDir()
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let waitingCmd = makeWaitingCommandStep(cascadeId: cid, stepIndex: 4)
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Sample Approval",
                projectSlug: "sample-repo",
                workspaceUri: "file:///Users/dev/sample-repo",
                branchName: "main",
                status: .waiting,
                stepCount: 5,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Waiting for approval"
            )
        ]
        store.stepsByCascadeId[cid] = [waitingCmd]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.enqueueFollowUpMessage("Run checks after approval")
        XCTAssertEqual(store.queuedMessages.count, 1)

        store.flushNextQueuedMessageIfIdle()

        XCTAssertEqual(
            store.queuedMessages.count,
            1,
            "Queued follow-up message must remain queued while a WAITING approval gate is active"
        )
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 1)
        XCTAssertEqual(store.pendingWaitingStep?.stepIndex, 4)
    }

    func testFailedSyncOnUnfinishedCachedConversationSurfacesRetryBannerWithoutForceRefresh() async throws {
        let cid = "11111111-2222-4333-8444-555555555511"
        let tempDir = makeTempDir()
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let engine = ApprovalRetryTestKmpEngineDouble()
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = RemoteHostInstance(
            instanceId: "host-retry",
            hostname: "demo-host",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.example.com/r/host-retry")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(
                uuid: "host-retry",
                name: "demo-host",
                status: .connected
            )
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Waiting Approval Session",
                projectSlug: "sample-repo",
                workspaceUri: "file:///Users/dev/sample-repo",
                branchName: "main",
                status: .waiting,
                stepCount: 6,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Waiting for approval",
                isCloud: false,
                originInstanceUuid: "host-retry",
                originHostName: "demo-host"
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Merge PR"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Preparing merge...")
            ),
        ]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)

        store.syncStepsForCascade(
            cid,
            pollUntilIdle: false,
            forceRefresh: false,
            showLatestSyncIndicator: true
        )

        for _ in 0..<40 where store.stepLoadErrorText == nil {
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertFalse(store.isLoadingSteps)
        XCTAssertFalse(store.isSyncingLatestSteps)
        let errText = try XCTUnwrap(
            store.stepLoadErrorText,
            "Transient 504 sync failure over cached unfinished/waiting chat must surface Retry banner"
        )
        XCTAssertTrue(errText.contains("504"), "Expected 504 error details, got: \(errText)")
    }

    func testPrioritizedNotificationRefreshSurvivesSuspendedNetworkingUntilForegroundResume() async throws {
        let cid = "11111111-2222-4333-8444-555555555512"
        let tempDir = makeTempDir()
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let engine = ApprovalRetryTestKmpEngineDouble()
        let waitingStep = makeWaitingCommandStep(cascadeId: cid, stepIndex: 2)
        await engine.setNextResult(
            steps: [
                CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Ship it"),
                CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Ready.")),
                waitingStep,
            ],
            error: nil
        )
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        defer { store.suspendNetworkingForBackground() }

        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.activeHost = RemoteHostInstance(
            instanceId: "host-notif",
            hostname: "demo-host",
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.example.com/r/host-notif")!,
            isOnline: true
        )
        store.availableRelayInstances = [
            RelayInstanceInfo(
                uuid: "host-notif",
                name: "demo-host",
                status: .connected
            )
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Notification Approval",
                projectSlug: "sample-repo",
                workspaceUri: "file:///Users/dev/sample-repo",
                branchName: "main",
                status: .waiting,
                stepCount: 3,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Waiting for approval",
                isCloud: false,
                originInstanceUuid: "host-notif",
                originHostName: "demo-host"
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Ship it"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Ready.")),
        ]

        // Simulate tapping an Approve notification while networking is still suspended from background.
        store.isNetworkingSuspended = true
        store.selectCascade(cid, prioritizeLatestRefresh: true)
        let forceCallsWhileSuspended = await engine.forceSyncStepsCalls.count
        XCTAssertEqual(forceCallsWhileSuspended, 0)

        // Foreground resume subsequently triggers sync with forceRefresh: false (non-empty cached chat).
        store.isNetworkingSuspended = false
        store.syncStepsForCascade(cid, pollUntilIdle: false, forceRefresh: false, showLatestSyncIndicator: true)

        for _ in 0..<40 where store.pendingWaitingStep == nil {
            try await Task.sleep(nanoseconds: 25_000_000)
        }

        XCTAssertEqual(store.pendingWaitingStep?.stepIndex, 2)
        let forceCallsAfterResume = await engine.forceSyncStepsCalls
        XCTAssertEqual(
            forceCallsAfterResume,
            [cid],
            "Prioritized notification refresh must be preserved across suspended networking and execute forceSyncSteps"
        )
    }
}
