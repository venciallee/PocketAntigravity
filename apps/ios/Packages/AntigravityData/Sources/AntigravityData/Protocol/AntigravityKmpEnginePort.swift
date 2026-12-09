import Foundation

/// Outcome returned by `AntigravityKmpEnginePort.sendMessage(...)` after KMP Durable Outbox + Ktor RPC dispatch.
public struct KmpSendMessageResult: Sendable, Equatable {
    public let resolvedCascadeId: String
    public let dispatchedLive: Bool
    public let queuedInOutbox: Bool
    public let errorMessage: String?
    public let hostOfflineDetected: Bool

    public init(
        resolvedCascadeId: String,
        dispatchedLive: Bool,
        queuedInOutbox: Bool,
        errorMessage: String? = nil,
        hostOfflineDetected: Bool = false
    ) {
        self.resolvedCascadeId = resolvedCascadeId
        self.dispatchedLive = dispatchedLive
        self.queuedInOutbox = queuedInOutbox
        self.errorMessage = errorMessage
        self.hostOfflineDetected = hostOfflineDetected
    }
}

/// Outcome returned by `AntigravityKmpEnginePort.replayPendingOutboxWithMigrations(...)`, including any
/// optimistic draft ID (`cas-*`) -> server `cascadeId` migrations so iOS can migrate active chats in place.
public struct KmpOutboxReplayResult: Sendable, Equatable {
    public let replayedCount: Int
    public let migratedCascadeIds: [String: String]

    public init(replayedCount: Int, migratedCascadeIds: [String: String] = [:]) {
        self.replayedCount = replayedCount
        self.migratedCascadeIds = migratedCascadeIds
    }
}

/// Snapshot of a single in-flight/queued outbox entry undergoing exponential backoff retries in KMP.
public struct KmpOutboxRetryInfo: Sendable, Equatable {
    public let cascadeId: String
    public let stepIndex: Int
    public let attemptCount: Int
    public let maxAttempts: Int
    public let nextRetryAt: Date?
    public let isRetryingNow: Bool
    public let lastErrorMessage: String?

    public init(
        cascadeId: String,
        stepIndex: Int,
        attemptCount: Int,
        maxAttempts: Int = 4,
        nextRetryAt: Date? = nil,
        isRetryingNow: Bool = false,
        lastErrorMessage: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.attemptCount = attemptCount
        self.maxAttempts = maxAttempts
        self.nextRetryAt = nextRetryAt
        self.isRetryingNow = isRetryingNow
        self.lastErrorMessage = lastErrorMessage
    }
}

/// Real-time snapshot of KMP `CascadeChatDomainStore` delivery state (outbox retry progress,
/// persisted failed sends, and background optimistic-ID migrations) bridged to Swift.
public struct KmpChatDeliveryStateSnapshot: Sendable, Equatable {
    public let pendingOutboxCount: Int
    public let failedSendsByCascadeId: [String: PersistedFailedSendRecord]
    public let retryingByCascadeId: [String: KmpOutboxRetryInfo]
    public let migratedCascadeIds: [String: String]

    public init(
        pendingOutboxCount: Int = 0,
        failedSendsByCascadeId: [String: PersistedFailedSendRecord] = [:],
        retryingByCascadeId: [String: KmpOutboxRetryInfo] = [:],
        migratedCascadeIds: [String: String] = [:]
    ) {
        self.pendingOutboxCount = pendingOutboxCount
        self.failedSendsByCascadeId = failedSendsByCascadeId
        self.retryingByCascadeId = retryingByCascadeId
        self.migratedCascadeIds = migratedCascadeIds
    }
}

/// Federated workspace + summary sync result returned by `AntigravityKmpEnginePort.refreshWorkspacesAndSummaries(...)`.
public struct KmpFederatedSyncResult: Sendable, Equatable {
    public let workspaces: [WorkspaceInfo]
    public let summaries: [CascadeSummary]
    public let cloudProjects: [ProjectWorkspace]
    public let cloudWarmingUp: Bool
    public let availableRelayInstances: [RelayInstanceInfo]
    public let succeededInstanceUuids: [String]
    public let cloudSucceeded: Bool
    public let latencyMs: Int
    public let hasMoreCloudPages: Bool
    public let authoritativeSummaryInstanceUuids: [String]?
    public let authoritativeWorkspaceInstanceUuids: [String]?

    public var effectiveAuthoritativeSummaryInstanceUuids: [String] {
        authoritativeSummaryInstanceUuids ?? succeededInstanceUuids
    }

    public var effectiveAuthoritativeWorkspaceInstanceUuids: [String] {
        authoritativeWorkspaceInstanceUuids ?? succeededInstanceUuids
    }

    public init(
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        cloudProjects: [ProjectWorkspace] = [],
        cloudWarmingUp: Bool = false,
        availableRelayInstances: [RelayInstanceInfo] = [],
        succeededInstanceUuids: [String] = [],
        cloudSucceeded: Bool = false,
        latencyMs: Int = 0,
        hasMoreCloudPages: Bool = false,
        authoritativeSummaryInstanceUuids: [String]? = nil,
        authoritativeWorkspaceInstanceUuids: [String]? = nil
    ) {
        self.workspaces = workspaces
        self.summaries = summaries
        self.cloudProjects = cloudProjects
        self.cloudWarmingUp = cloudWarmingUp
        self.availableRelayInstances = availableRelayInstances
        self.succeededInstanceUuids = succeededInstanceUuids
        self.cloudSucceeded = cloudSucceeded
        self.latencyMs = latencyMs
        self.hasMoreCloudPages = hasMoreCloudPages
        self.authoritativeSummaryInstanceUuids = authoritativeSummaryInstanceUuids
        self.authoritativeWorkspaceInstanceUuids = authoritativeWorkspaceInstanceUuids
    }
}

/// Snapshot of KMP `ConnectionDomainStore.state` bridged to Swift so iOS UI & recovery loops
/// stay in lockstep with KMP's live online/offline reachability and `availableRelayInstances`.
public struct KmpConnectionStateSnapshot: Sendable, Equatable {
    public let hasPairedBackend: Bool
    public let isConnected: Bool
    public let isCloudOnline: Bool
    public let isConnecting: Bool
    public let requiresCloudSignIn: Bool
    public let statusText: String?
    public let errorText: String?
    public let activeHostInstanceId: String?
    public let activeHostName: String?
    public let activeHostIsOnline: Bool
    public let isCloudRelay: Bool
    public let availableRelayInstances: [RelayInstanceInfo]
    public let lastPingLatencyMs: Int?

    public init(
        hasPairedBackend: Bool,
        isConnected: Bool,
        isCloudOnline: Bool = false,
        isConnecting: Bool,
        requiresCloudSignIn: Bool = false,
        statusText: String? = nil,
        errorText: String? = nil,
        activeHostInstanceId: String? = nil,
        activeHostName: String? = nil,
        activeHostIsOnline: Bool = false,
        isCloudRelay: Bool = false,
        availableRelayInstances: [RelayInstanceInfo] = [],
        lastPingLatencyMs: Int? = nil
    ) {
        self.hasPairedBackend = hasPairedBackend
        self.isConnected = isConnected
        self.isCloudOnline = isCloudOnline
        self.isConnecting = isConnecting
        self.requiresCloudSignIn = requiresCloudSignIn
        self.statusText = statusText
        self.errorText = errorText
        self.activeHostInstanceId = activeHostInstanceId
        self.activeHostName = activeHostName
        self.activeHostIsOnline = activeHostIsOnline
        self.isCloudRelay = isCloudRelay
        self.availableRelayInstances = availableRelayInstances
        self.lastPingLatencyMs = lastPingLatencyMs
    }
}

/// Incremental real-time step and status update delivered by KMP `StreamAgentStateUpdates` or progressive sync.
public struct KmpLiveChatUpdate: Sendable, Equatable {
    public let cascadeId: String
    public let steps: [CascadeStep]
    public let totalLength: Int?
    public let runStatus: String?
    public let isSnapshotComplete: Bool
    public let pendingWaitingSteps: [CascadeStep]
    public let hasWaitingStepsUpdate: Bool

    public init(
        cascadeId: String,
        steps: [CascadeStep],
        totalLength: Int? = nil,
        runStatus: String? = nil,
        isSnapshotComplete: Bool = false,
        pendingWaitingSteps: [CascadeStep] = [],
        hasWaitingStepsUpdate: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.steps = steps
        self.totalLength = totalLength
        self.runStatus = runStatus
        self.isSnapshotComplete = isSnapshotComplete
        self.pendingWaitingSteps = pendingWaitingSteps
        self.hasWaitingStepsUpdate = hasWaitingStepsUpdate
    }
}

/// Dependency-inverted pure-Swift port for delegating core connection, conversation sync,
/// adaptive binary-first trajectory step loading (Binary Protobuf default + runtime JSON ceiling learning), and PC-side core interactions
/// (`StartCascade`, `SendUserCascadeMessage`, `HandleCascadeUserInteraction`, `CancelCascadeInvocation`)
/// to the Kotlin Multiplatform `AntigravityShared.xcframework` (`Ktor Darwin` + `SKIE` + `AntigravityCoreCoordinator`).
///
/// Keeping this protocol in `AntigravityData` ensures `PocketIonLiveActivity` (WidgetKit 30MB limit)
/// and `PocketIonShare` extensions never link the Kotlin/Native binary, while the main `PocketIon.app`
/// injects `KmpCoreEngineAdapter` at launch.
public protocol AntigravityKmpEnginePort: Sendable {
    var engineName: String { get }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult
    func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> HostReachabilityProbeResult
    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> HostReachabilityProbeResult

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep]

    var supportsNativeLiveChatStream: Bool { get }
    func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    )
    func stopLiveChatStream()
    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate>

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String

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
    ) async throws -> KmpSendMessageResult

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
    ) async throws -> KmpSendMessageResult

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
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload

    func cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws

    func replayPendingOutbox(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> Int

    func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult

    func replayPendingOutboxNow(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult

    func dismissFailedSend(cascadeId: String) async -> Bool

    func hydratePersistedDeliveryState() async -> Bool

    func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot>

    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]?

    func listCloudTriggerOptions() async throws -> CloudTriggerAuthState?

    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult?

    func switchToRelayInstance(_ instance: RelayInstanceInfo) async

    func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]>

    /// Real-time stream of KMP `ConnectionState` changes (`isConnected`, `activeHost`, `availableRelayInstances`).
    func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot>

    /// Authoritative liveness of KMP's underlying `JetboxSubscribeToSummaries` push stream.
    var isSummaryStreamHealthy: Bool { get }

    /// `true` when KMP's summary push stream degraded after repeated weak-network failures
    /// and unary HTTP short-polling fallback is actively keeping conversations synced.
    var isUsingShortPollingFallback: Bool { get }

    /// Secret-redacted connection stability diagnostic report from KMP.
    var connectionDiagnosticsReport: String { get }

    /// Indicates whether the KMP `ConnectionDomainStore` currently holds an initialized transport client.
    /// When `false` after an interrupted/timed-out handshake, iOS recovery paths must re-establish via
    /// `restoreSavedBackendSession()` instead of probing a nil KMP client.
    var hasActiveBackendClient: Bool { get }

    func onBackground()
    func onForeground() async
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool
    func stopSummaryStream()
    func resetTransportConnectionPool(reason: String, force: Bool) async
    func renewCloudSessionIfStale(force: Bool) async -> Bool
    func disconnectAndClearCredentials() async

    /// Fetches the real signed-in user's greeting display name via KMP `GetUserStatus` (`refreshUserProfile`).
    func fetchUserDisplayName() async -> String?

    /// Fetches the live account model catalog, disabled/tier-locked models, and quota via KMP
    /// (`GetUserStatus` / `GetCascadeModelConfigData` / `GetCascadeModelConfigs` / `GetAvailableModels` / Cloud `ListAvailableModels`).
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult?
    func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult?

    /// Resolves live GitHub Pull Request states (`OPEN` / `DRAFT` / `MERGED` / `CLOSED`) via KMP.
    func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [GitHubPullRequestInfo]

    /// Resolves a host-local `file://` image/artifact URI, `data:` URI, or remote resource via KMP
    /// (`ReadFile` / `ReadArtifactFile` / `GetArtifactSnapshots` / `GetRevisionArtifact`).
    func resolveEmbedResource(
        uri: String,
        cascadeId: String?
    ) async -> ResolvedEmbedResource?

    /// Fetches the next 2 MB byte chunk of a truncated remote file starting at `offset` via KMP `ReadFile`.
    func fetchEmbedResourceChunk(
        uri: String,
        offset: Int64,
        cascadeId: String?
    ) async -> ResolvedEmbedResource?

    /// Marks a Pull Request as opened externally so foreground return forces a fresh status check.
    func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo)

    /// Indicates whether the KMP engine natively synchronizes conversation pin state to Cloud/Desktop.
    var supportsNativePinSync: Bool { get }

    /// Synchronizes `autoPinOnMessage` preference into the shared KMP coordinator.
    func setAutoPinOnMessage(_ enabled: Bool)

    /// Updates and synchronizes conversation pin state via the shared KMP coordinator.
    func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Renames a conversation via the shared KMP coordinator.
    func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws

    /// Synchronizes conversation read/unread state via the shared KMP coordinator.
    func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Archives or unarchives a conversation via the shared KMP coordinator.
    func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Permanently deletes a conversation via the shared KMP coordinator.
    func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws

    /// Indicates whether the KMP engine natively fetches and toggles remote Customizations/Plugins.
    var supportsNativeCustomizations: Bool { get }

    /// Fetches real remote installed plugins and custom agents via KMP (`GetAllPlugins` + `GetAllCustomAgentConfigs`).
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> CustomizationsCatalog

    /// Fetches live Desktop slash commands via KMP (`GetSlashCommands` + `GetAllWorkflows` + `ListMcpPrompts`).
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [SlashCommandItem]?

    /// Toggles an installed plugin's enabled state on hosts supporting `TogglePlugin`.
    func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Dispatches assistant response thumbs-up / thumbs-down feedback via the shared KMP coordinator.
    func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws

    /// Forks a conversation at `forkAtStepIndex` via the shared KMP coordinator.
    func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> ForkConversationResult?

    /// Searches workspace files on the paired Desktop host (`SearchWorkspaceFiles`).
    func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> WorkspaceFileSearchResult

    /// Indicates whether the KMP engine natively synchronizes global and per-conversation permission settings.
    var supportsNativePermissionSync: Bool { get }

    /// Fetches synced `This Computer` (`JetboxReadUserConfig`/`JetboxSubscribeToState`) and
    /// `Remote` (`GetPermissionSettings`) permission presets from the paired Desktop host.
    func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> SyncedPermissionSettingsSnapshot?

    /// Writes the synced global permission preset (`JetboxWriteState` / `UpdatePermissionSettings`).
    func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult

    /// Updates a conversation's `annotations.permissionPreset` via `UpdateConversationAnnotations`.
    func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult

    /// Zero-secret stage-by-stage diagnostic breadcrumb from the active or latest KMP handshake attempt.
    var lastHandshakeDiagnostic: String { get }
}

public extension AntigravityKmpEnginePort {
    var lastHandshakeDiagnostic: String { "" }
    var supportsNativePinSync: Bool { false }
    var supportsNativeCustomizations: Bool { false }
    var supportsNativePermissionSync: Bool { false }
    func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> SyncedPermissionSettingsSnapshot? { nil }
    func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult {
        PermissionPresetWriteResult(succeeded: false)
    }
    func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> PermissionPresetWriteResult {
        PermissionPresetWriteResult(succeeded: false)
    }
    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> CustomizationsCatalog {
        CustomizationsCatalog.empty
    }
    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [SlashCommandItem]? {
        nil
    }
    func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> WorkspaceFileSearchResult {
        .empty
    }
    func setAutoPinOnMessage(_ enabled: Bool) {}
    func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws {}
    func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {}
    func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws {}
    func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> ForkConversationResult? { nil }
    func fetchUserDisplayName() async -> String? { nil }
    func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? { nil }
    func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh)
    }
    func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [GitHubPullRequestInfo] { [] }
    func markPullRequestOpenedExternally(_ pullRequest: GitHubPullRequestInfo) {}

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
        _ = localProjectId
        _ = deliveryStrategy
        return try await sendMessage(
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
            isOptimisticDraft: isOptimisticDraft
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
        deliveryStrategy: MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> KmpSendMessageResult {
        _ = clientMessageId
        return try await sendMessage(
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
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy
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
        deliveryStrategy: MessageDeliveryStrategy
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
            deliveryStrategy: deliveryStrategy
        )
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(allowCrossHostFallback: allowCrossHostFallback)
    }

    func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: verifyEndToEnd
        )
    }

    func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        []
    }

    var supportsNativeLiveChatStream: Bool { false }

    func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {}

    func stopLiveChatStream() {}

    func liveChatUpdatesStream() -> AsyncStream<KmpLiveChatUpdate> {
        AsyncStream { $0.finish() }
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String {
        try await startConversation(
            workspaceUri: workspaceUri,
            initialPrompt: initialPrompt,
            modelId: modelId,
            cloudProjectId: cloudProjectId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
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
        localProjectId: String?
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
            localProjectId: localProjectId,
            deliveryStrategy: .unspecified
        )
    }

    func connectionStateUpdatesStream() -> AsyncStream<KmpConnectionStateSnapshot> {
        AsyncStream { $0.finish() }
    }

    var isSummaryStreamHealthy: Bool { false }
    var isUsingShortPollingFallback: Bool { false }
    var connectionDiagnosticsReport: String { "" }
    var hasActiveBackendClient: Bool { true }
    func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    func stopSummaryStream() {}
    func resetTransportConnectionPool(reason: String, force: Bool) async {}
    func renewCloudSessionIfStale(force: Bool) async -> Bool { false }

    func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [CascadeStep] {
        try await syncSteps(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult {
        let count = await replayPendingOutbox(modelId: modelId, effort: effort, mode: mode)
        return KmpOutboxReplayResult(replayedCount: count, migratedCascadeIds: [:])
    }

    func replayPendingOutboxNow(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> KmpOutboxReplayResult {
        await replayPendingOutboxWithMigrations(modelId: modelId, effort: effort, mode: mode)
    }

    func dismissFailedSend(cascadeId: String) async -> Bool {
        false
    }

    func hydratePersistedDeliveryState() async -> Bool {
        false
    }

    func chatDeliveryStateUpdatesStream() -> AsyncStream<KmpChatDeliveryStateSnapshot> {
        AsyncStream { $0.finish() }
    }

    func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AutomationItem]? {
        nil
    }

    func resolveEmbedResource(uri: String, cascadeId: String?) async -> ResolvedEmbedResource? {
        nil
    }

    func fetchEmbedResourceChunk(uri: String, offset: Int64, cascadeId: String?) async -> ResolvedEmbedResource? {
        nil
    }

    func listCloudTriggerOptions() async throws -> CloudTriggerAuthState? {
        nil
    }

    func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> CloudTriggerRenewCredentialsResult? {
        nil
    }
}
