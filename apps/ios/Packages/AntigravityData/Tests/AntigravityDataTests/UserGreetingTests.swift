import XCTest
@testable import AntigravityData

final class UserGreetingTests: XCTestCase {

    func testUserGreetingFormatterNormalizationAndFallbacks() {
        // Full names collapse to given name; single-word / CJK / short initials stay clean
        XCTAssertEqual(UserGreetingFormatter.formatGreetingName("Vencial Lee"), "Vencial")
        XCTAssertEqual(UserGreetingFormatter.formatGreetingName("Venciallee"), "Venciallee")
        XCTAssertEqual(UserGreetingFormatter.formatGreetingName("李明"), "李明")
        XCTAssertEqual(UserGreetingFormatter.formatGreetingName("J. Smith"), "J. Smith")

        // Email fallback extracts readable handle and rejects numeric-only addresses
        XCTAssertEqual(
            UserGreetingFormatter.formatGreetingName(nil, fallbackEmail: "venciallee@gmail.com"),
            "Venciallee"
        )
        XCTAssertEqual(
            UserGreetingFormatter.formatGreetingName("", fallbackEmail: "alex.chen+work@company.com"),
            "Alex"
        )
        XCTAssertNil(UserGreetingFormatter.formatGreetingName(nil, fallbackEmail: "12345678@qq.com"))

        // Rejects generic placeholders and raw UUIDs
        XCTAssertNil(UserGreetingFormatter.formatGreetingName("unknown"))
        XCTAssertNil(UserGreetingFormatter.formatGreetingName("Anonymous"))
        XCTAssertNil(UserGreetingFormatter.formatGreetingName("a1b2c3d4-0001-4000-8000-000000000001"))

        // Greeting copy renders real name when present, or clean nameless fallback
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroGreeting(displayName: "Vencial Lee"),
            "Welcome back, Vencial."
        )
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroGreeting(displayName: nil),
            "Welcome back."
        )
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroSubtitle(),
            "Your personal dev agent"
        )
        XCTAssertEqual(
            UserGreetingFormatter.compactBackdropGreeting(displayName: "Vencial Lee"),
            "Welcome back, Vencial."
        )
        XCTAssertEqual(
            UserGreetingFormatter.compactBackdropGreeting(displayName: nil),
            "Welcome back."
        )
        XCTAssertEqual(
            UserGreetingFormatter.addContextBackdropGreeting(displayName: nil),
            "Welcome back."
        )
        // Chinese greeting copy renders real name when present, or clean nameless fallback
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroGreeting(displayName: "Vencial Lee", language: .zhHans),
            "欢迎回来，Vencial。"
        )
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroGreeting(displayName: nil, language: .zhHans),
            "欢迎回来。"
        )
        XCTAssertEqual(
            UserGreetingFormatter.homeHeroSubtitle(language: .zhHans),
            "你的个人开发智能体"
        )
        XCTAssertEqual(
            UserGreetingFormatter.compactBackdropGreeting(displayName: "Vencial Lee", language: .zhHans),
            "欢迎回来，Vencial。"
        )
        XCTAssertEqual(
            UserGreetingFormatter.compactBackdropGreeting(displayName: nil, language: .zhHans),
            "欢迎回来。"
        )
        XCTAssertEqual(
            UserGreetingFormatter.addContextBackdropGreeting(displayName: nil, language: .zhHans),
            "欢迎回来。"
        )
    }

    func testParseUserProfileResponseSupportsMultipleSchemas() {
        let camelPayload: [String: JSONValue] = [
            "userStatus": .object([
                "name": .string("Vencial Lee"),
                "email": .string("venciallee@gmail.com"),
                "userTier": .object(["name": .string("Google AI Ultra")])
            ])
        ]
        let parsed = AntigravityRPCClient.parseUserProfileResponse(camelPayload)
        XCTAssertEqual(parsed?.displayName, "Vencial")
        XCTAssertEqual(parsed?.email, "venciallee@gmail.com")
        XCTAssertEqual(parsed?.planDisplayName, "Google AI Ultra")

        let emailOnlyPayload: [String: JSONValue] = [
            "user_status": .object([
                "email": .string("jane.doe@example.com")
            ])
        ]
        let emailParsed = AntigravityRPCClient.parseUserProfileResponse(emailOnlyPayload)
        XCTAssertEqual(emailParsed?.displayName, "Jane")

        let emptyPayload: [String: JSONValue] = [:]
        XCTAssertNil(AntigravityRPCClient.parseUserProfileResponse(emptyPayload))
    }

    @MainActor
    func testLiveStoreNeverShowsMockAlexAndHydratesPersistedName() async {
        let prefs = InMemoryPreferencesStore()
        let liveStore = AntigravitySessionStore.makeLiveStore(
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefs
        )

        // Fresh live store must NEVER display mock "Alex"
        XCTAssertNil(liveStore.userDisplayName)
        XCTAssertFalse(liveStore.homeHeroGreetingText.contains("Alex"))
        XCTAssertEqual(liveStore.homeHeroGreetingText, "Welcome back.")
        XCTAssertEqual(liveStore.homeHeroSubtitleText, "Your personal dev agent")

        // Refreshing via KMP engine populates real name and persists it
        let mockEngine = StubUserProfileKmpEngine(returnedName: "Vencial Lee")
        liveStore.kmpEngine = mockEngine
        liveStore.hasPairedBackend = true
        await liveStore.refreshUserProfile()

        XCTAssertEqual(liveStore.userDisplayName, "Vencial")
        XCTAssertEqual(liveStore.homeHeroGreetingText, "Welcome back, Vencial.")
        XCTAssertFalse(liveStore.homeHeroGreetingText.contains("Alex"))

        // Switching app language updates hero greeting and subtitle immediately
        liveStore.setAppLanguage(.zhHans)
        XCTAssertEqual(liveStore.homeHeroGreetingText, "欢迎回来，Vencial。")
        XCTAssertEqual(liveStore.homeHeroSubtitleText, "你的个人开发智能体")
        liveStore.setAppLanguage(.english)
        XCTAssertEqual(liveStore.homeHeroGreetingText, "Welcome back, Vencial.")
        XCTAssertEqual(liveStore.homeHeroSubtitleText, "Your personal dev agent")

        // Cold-starting a new live store immediately restores the cached real name
        let restarted = AntigravitySessionStore.makeLiveStore(
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefs
        )
        XCTAssertEqual(restarted.userDisplayName, "Vencial")
        XCTAssertEqual(restarted.homeHeroGreetingText, "Welcome back, Vencial.")

        // Disconnect clears cached name cleanly
        await liveStore.disconnectBackendAndClearKeychain()
        XCTAssertNil(liveStore.userDisplayName)
        XCTAssertEqual(liveStore.homeHeroGreetingText, "Welcome back.")

        // ESDD verification store keeps deterministic "Alex" fixture
        let verifyStore = AntigravitySessionStore.makeESDDVerificationStore()
        XCTAssertEqual(verifyStore.homeHeroGreetingText, "Welcome back, Alex.")
        XCTAssertEqual(verifyStore.homeHeroSubtitleText, "Your personal dev agent")
        XCTAssertFalse(verifyStore.isInteractiveDemoMode)
    }

    @MainActor
    func testInteractiveDemoModeEntersAndExitsCleanlyOnLiveStore() async {
        let store = AntigravitySessionStore.makeLiveStore(
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        XCTAssertFalse(store.isInteractiveDemoMode)
        XCTAssertFalse(store.isVerificationMode)
        XCTAssertFalse(store.hasPairedBackend)

        store.setAppLanguage(.zhHans)
        store.enterInteractiveDemoMode()

        XCTAssertTrue(store.isInteractiveDemoMode)
        XCTAssertTrue(store.isVerificationMode)
        XCTAssertTrue(store.hasPairedBackend)
        XCTAssertTrue(store.isLiveBackendConnected)
        XCTAssertEqual(store.appearancePreferences.language, .zhHans)
        XCTAssertFalse(store.summaries.isEmpty)
        XCTAssertFalse(store.projects.isEmpty)
        XCTAssertEqual(store.composerDraftText, "")

        await store.exitInteractiveDemoMode()

        XCTAssertFalse(store.isInteractiveDemoMode)
        XCTAssertFalse(store.isVerificationMode)
        XCTAssertFalse(store.hasPairedBackend)
        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertTrue(store.summaries.isEmpty)
        XCTAssertTrue(store.projects.isEmpty)
        XCTAssertNil(store.userDisplayName)
    }

    func testHostVersionBadgeNormalizationAndLocalization() {
        XCTAssertEqual(RemoteHostInstance.normalizeHostVersionNumber("2.38.0-2"), "2.38.0-2")
        XCTAssertEqual(RemoteHostInstance.normalizeHostVersionNumber("v2.38.0"), "2.38.0")
        XCTAssertEqual(RemoteHostInstance.normalizeHostVersionNumber("  V2.38.0-dev  "), "2.38.0-dev")
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber(nil))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber(""))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber("   "))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber("unknown"))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber("N/A"))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber("none"))
        XCTAssertNil(RemoteHostInstance.normalizeHostVersionNumber("v"))

        XCTAssertEqual(
            RemoteHostInstance.formatHostVersionBadge("2.38.0-2", language: .english),
            "Ver 2.38.0-2"
        )
        XCTAssertEqual(
            RemoteHostInstance.formatHostVersionBadge("v2.38.0-2", language: .zhHans),
            "版本 2.38.0-2"
        )
        XCTAssertEqual(
            RemoteHostInstance.formatHostVersionBadge("v2.38.0-dev", language: .english),
            "Ver 2.38.0-dev"
        )
        XCTAssertNil(RemoteHostInstance.formatHostVersionBadge("", language: .english))
        XCTAssertEqual(
            RemoteHostInstance.formatHostVersionAccessibilityLabel("2.38.0-2", language: .english),
            "Antigravity Desktop version 2.38.0-2"
        )
        XCTAssertEqual(
            RemoteHostInstance.formatHostVersionAccessibilityLabel("v2.38.0-2", language: .zhHans),
            "Antigravity 桌面端版本 2.38.0-2"
        )
    }
}

private final class StubUserProfileKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
    let returnedName: String?
    init(returnedName: String?) { self.returnedName = returnedName }

    var engineName: String { "StubKmp" }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult { KmpFederatedSyncResult(workspaces: [], summaries: []) }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult { KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false) }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
    func fetchUserDisplayName() async -> String? { returnedName }
}
