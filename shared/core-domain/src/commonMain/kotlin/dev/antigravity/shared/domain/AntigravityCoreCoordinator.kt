package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveModelCatalogResult
import dev.antigravity.shared.model.LiveProgressAgentSummary
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.NotificationTransitionPolicy
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.PermissionPresetWriteResult
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.SyncedPermissionSettingsSnapshot
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AgentStateLiveUpdate
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import dev.antigravity.shared.protocol.GitHubPullRequestStatusClient
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.HostReachabilityProbeResult
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.SapisidHashGenerator
import dev.antigravity.shared.protocol.TlsEngineConfig
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.Throws

public data class CapabilityNoticeEvent(
    public val revision: Long,
    public val message: String,
)

/**
 * Unified KMP Core Coordinator exported to both iOS (via SKIE `AsyncSequence` + `async throws`)
 * and Android (via Jetpack Compose `collectAsStateWithLifecycle`).
 *
 * Composes 7 cohesive `StateFlow`-backed stores:
 * - [ConnectionDomainStore]: Direct LAN / Cloud Relay / Pairing URI / Keychain / Reachability
 * - [ConversationSyncStore]: Federated sync + per-host sharded offline cache + Jetbox stream
 * - [CascadeChatDomainStore]: Binary-first Protobuf + adaptive JSON ceiling trajectory sync + Durable Outbox + PC interactions
 * - [WorkspaceAndAutomationStore]: Projects, Display Options, Sidecar Automations, Add Context chips
 * - [ReviewAndVcsStore]: Artifacts, Plan Review comments, Turn Diffs, Git VCS stage/commit/push
 * - [OrchestrationAndSideChannelStore]: Overview, `/btw` Side Questions, Swarm Board, Queued Messages, Voice Mode
 * - [SettingsAndCustomizationStore]: Model/Mode/Effort/Agent catalog, Quota, Permissions, Customizations, Appearance
 */
public class AntigravityCoreCoordinator(
    private val secretStore: SecretStore = InMemorySecretStore(),
    networkMonitor: NetworkReachabilityMonitoring = NoopNetworkReachabilityMonitor(),
    private val powerStateProvider: PowerStateProviding = StaticPowerStateProvider(),
    preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val projectionStorage: ProjectionStoragePort = InMemoryProjectionStorage(),
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ ->
            // Prevent uncaught background coroutine exceptions from aborting Kotlin/Native via propagateExceptionFinalResort.
        }
    ),
    private val autoPreloadConversations: Boolean = true,
    private val enableForegroundHeartbeatLoop: Boolean = true,
    private val enablePostConnectHydration: Boolean = true,
    private val liveCookieProvider: LiveCookieProvider? = null,
    clientFactory: (
        host: RemoteHostInstance,
        csrfToken: String?,
        sessionCookie: String?,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        tlsConfig: TlsEngineConfig,
    ) -> AntigravityKmpRpcClient = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
        AntigravityKmpRpcClient(
            host = host,
            csrfToken = csrf,
            sessionCookie = cookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedUuid,
            relayApiKey = relayApiKey,
            tlsConfig = tlsConfig,
            onSetCookieReceived = { originUrl, setCookies ->
                liveCookieProvider?.applySetCookieHeaders(originUrl, setCookies)
            },
            onSilentSessionRenew = { originUrl, reason ->
                liveCookieProvider?.renewSessionSilently(originUrl, reason)
            },
        )
    },
) {
    private var nextCapabilityNoticeRevision: Long = 0L
    private val _capabilityNotice = MutableStateFlow<CapabilityNoticeEvent?>(null)
    public val capabilityNotice: StateFlow<CapabilityNoticeEvent?> = _capabilityNotice.asStateFlow()
    private val _capabilityErrorBanner = MutableStateFlow<String?>(null)
    public val capabilityErrorBanner: StateFlow<String?> = _capabilityErrorBanner.asStateFlow()
    private var hostSwitchJob: Job? = null
    private var hostSwitchGeneration: Long = 0L
    private var postConnectSyncJob: Job? = null
    private var cloudBackfillJob: Job? = null
    private var connectivityHeartbeatJob: Job? = null
    private var proactiveCookieRenewalJob: Job? = null
    private val proactiveCookieRenewalMutex = Mutex()
    private var lastProactiveCookieRenewalAttemptAtMs: Long = 0L
    internal var proactiveCookieRenewalIntervalMs: Long = DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS
    internal var cookieExpiryLeadTimeMs: Long = DEFAULT_COOKIE_EXPIRY_LEAD_TIME_MS
    internal var proactiveExpiryRetryCooldownMs: Long = DEFAULT_EXPIRY_RETRY_COOLDOWN_MS
    private var streamErrorProbeJob: Job? = null
    private var outboxAutoReplayJob: Job? = null
    internal var outboxBackoffDelaysMs: List<Long> = OutboxRetryPolicy.BACKOFF_DELAYS_MS
    private var cloudTriggerOAuthPollJob: Job? = null
    private var summaryStreamEnabled: Boolean = true
    private var lastBackendActivityAtMs: Long = 0L
    private var lastRelayTopologyProbeAtMs: Long = 0L
    private val relayTopologyEpoch = MutableStateFlow(0L)
    private var lastFullSyncAtMs: Long = 0L
    private var lastCloudActiveSyncAtMs: Long = 0L
    private var consecutiveSyncFailures: Int = 0
    private var lastStreamErrorProbeAtMs: Long = 0L
    internal var streamErrorDebounceMs: Long = 2_000L
    private var lastBackgroundedAtMs: Long? = null
    internal var briefBackgroundResumeWindowMs: Long = 25_000L
    internal var briefResumeSkipFullSyncMs: Long = 30_000L
    internal var softOfflineConfirmDelayMs: Long = ConnectionPowerPolicy.SOFT_OFFLINE_RECHECK_DELAY_MS
    internal var networkHandoffSettleMs: Long = ConnectionPowerPolicy.NETWORK_HANDOFF_SETTLE_MS
    private val relayOfflineEpoch = MutableStateFlow(0L)

    private val _liveChatUpdates = MutableSharedFlow<AgentStateLiveUpdate>(
        replay = 1,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val liveChatUpdates: SharedFlow<AgentStateLiveUpdate> = _liveChatUpdates.asSharedFlow()

    private val _notificationEvents = MutableSharedFlow<ConversationNotificationEvent>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val notificationEvents: SharedFlow<ConversationNotificationEvent> = _notificationEvents.asSharedFlow()

    private val _userTaskDispatchEvents = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    public val userTaskDispatchEvents: SharedFlow<Unit> = _userTaskDispatchEvents.asSharedFlow()

    public fun notifyUserTaskDispatched() {
        _userTaskDispatchEvents.tryEmit(Unit)
    }
    private val isAppInForegroundState = MutableStateFlow(true)
    private val manuallyCancelledCascadeIds = MutableStateFlow<Set<String>>(emptySet())
    private val lastNotifiedSignatureByCascadeId = MutableStateFlow<Map<String, String>>(emptyMap())
    private val notificationEventSeq = MutableStateFlow(0L)
    private var liveChatStreamJob: Job? = null
    private var liveChatStreamCascadeId: String? = null
    private var liveChatStreamIsCloud: Boolean = false
    private var liveChatStreamInstanceUuidOverride: String? = null
    private var suspendedLiveChatTarget: Triple<String, Boolean, String?>? = null
    internal var liveStreamActiveStallPollMsOverride: Long? = null
    internal var liveStreamIdleCatchUpPollMsOverride: Long? = null
    internal var liveStreamInitialFrameTimeoutMsOverride: Long? = null
    private val optimisticSendActiveUntilMsByCascadeId = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val knownCloudCascadeIds = MutableStateFlow<Set<String>>(emptySet())

    private val preloadMutex = Mutex()
    private val preloadQueue = ArrayDeque<String>()
    private val preloadAttemptedAtMs = mutableMapOf<String, Long>()
    private val activePreloadJobsByCascadeId = linkedMapOf<String, Job>()
    private var preloadWorkerJob: Job? = null
    private val activeForegroundSyncCount = MutableStateFlow(0)
    private var lastBackgroundAutomationsSyncMs: Long = 0L
    private val backgroundAutomationsSyncIntervalMs: Long = 120_000L
    private var lastSlashCommandsSyncMs: Long = 0L
    private var lastSlashCommandsScopeKey: String? = null

    private fun scheduleQuietBackgroundAutomationsRefresh(force: Boolean = false) {
        if (!enablePostConnectHydration || isVerificationMode) return
        val nowMs = currentTimeMillis()
        if (!force &&
            lastBackgroundAutomationsSyncMs > 0L &&
            (nowMs - lastBackgroundAutomationsSyncMs) < backgroundAutomationsSyncIntervalMs
        ) {
            return
        }
        lastBackgroundAutomationsSyncMs = nowMs
        scope.launch {
            try {
                refreshAutomations(silent = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort background Automations pre-sync; explicit open/pull-to-refresh surfaces errors.
            }
        }
    }
    private val githubPrStatusClient = GitHubPullRequestStatusClient()
    internal var githubPrStatusClientOverride: GitHubPullRequestStatusClient? = null
    private val externallyOpenedPrKeys = MutableStateFlow<Set<String>>(emptySet())

    private val workDispatcher: CoroutineDispatcher =
        (scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher) ?: Dispatchers.Default

    private val effectiveGithubPrStatusClient: GitHubPullRequestStatusClient
        get() = githubPrStatusClientOverride ?: githubPrStatusClient

    public val connectionStore: ConnectionDomainStore = ConnectionDomainStore(
        secretStore = secretStore,
        networkMonitor = networkMonitor,
        powerStateProvider = powerStateProvider,
        preferencesStore = preferencesStore,
        projectionStorage = projectionStorage,
        liveCookieProvider = liveCookieProvider,
        clientFactory = clientFactory,
    ).also { store ->
        store.onNetworkRecovered = { handleNetworkRecovered() }
    }

    public val conversationSyncStore: ConversationSyncStore = ConversationSyncStore(
        scope = scope,
        projectionStorage = projectionStorage,
        onSummaryTransitions = ::handleSummaryTransitions,
    )

    public val chatStore: CascadeChatDomainStore = CascadeChatDomainStore(
        projectionStorage = projectionStorage,
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
        onActiveCascadeChanged = { cid ->
            conversationSyncStore.setActiveViewedCascadeId(cid)
        },
        workDispatcher = workDispatcher,
    )

    public val workspaceStore: WorkspaceAndAutomationStore = WorkspaceAndAutomationStore(
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
    )

    public val reviewStore: ReviewAndVcsStore = ReviewAndVcsStore(
        onCapabilityError = ::reportCapabilityError,
    )

    public val orchestrationStore: OrchestrationAndSideChannelStore = OrchestrationAndSideChannelStore(
        onCapabilityError = ::reportCapabilityError,
    )

    public val settingsStore: SettingsAndCustomizationStore = SettingsAndCustomizationStore(
        preferencesStore = preferencesStore,
        onCapabilityError = ::reportCapabilityError,
    )

    public var isVerificationMode: Boolean = false
        set(value) {
            field = value
            chatStore.isVerificationMode = value
            settingsStore.persistPreferences = !value
        }

    public val isInteractiveDemoMode: Boolean
        get() = connectionStore.state.value.isDemoMode

    /**
     * Enters Offline Interactive Demo Mode seeded with rich sample projects, conversations,
     * structured questions, implementation plan, and turn diffs — zero network activity required.
     * Ideal for first-time exploration and App Store / Google Play review without a paired PC.
     */
    public fun enterInteractiveDemoMode() {
        chatStore.flushPendingDraftPersistence()
        EsddVerificationFixtures.seedCoordinator(this, isDemoMode = true)
        chatStore.setHomeDraftInputText("")
        chatStore.setDraftInputText("")
        workspaceStore.clearComposerChips()
    }

    /**
     * Cleanly exits Offline Interactive Demo Mode, clearing sample fixtures and restoring
     * live networking readiness so the user can pair a real Desktop or Cloud Relay host.
     */
    @Throws(Throwable::class)
    public suspend fun exitInteractiveDemoMode() {
        isVerificationMode = false
        disconnectAndClearCredentials()
    }

    private fun clearInteractiveDemoStateBeforeLiveConnect() {
        if (!isVerificationMode && !connectionStore.state.value.isDemoMode) return
        isVerificationMode = false
        conversationSyncStore.clear()
        chatStore.clear()
        workspaceStore.exitFixtureMode()
        settingsStore.resetLiveCustomizationsCatalog()
        connectionStore.clearDemoState()
    }

    public val connectionState: StateFlow<ConnectionState>
        get() = connectionStore.state

    public val syncState: StateFlow<ConversationSyncState>
        get() = conversationSyncStore.state

    public fun isSummaryStreamHealthy(): Boolean =
        conversationSyncStore.state.value.isStreamHealthy

    public fun isUsingShortPollingFallback(): Boolean =
        conversationSyncStore.state.value.isUsingShortPollingFallback

    public fun hasActiveSummaryStream(): Boolean =
        conversationSyncStore.hasActiveSummaryStream()

    /**
     * Ensures the managed `JetboxSubscribeToSummaries` push stream is active whenever a paired host
     * is online and networking is foregrounded. Safe to call repeatedly from iOS or Android recovery
     * paths: does NOT tear down an already-running stream unless [forceRestart] is `true`.
     */
    @Throws(Throwable::class)
    public suspend fun ensureSummaryStreamRunning(forceRestart: Boolean = false): Boolean {
        if (isVerificationMode) return false
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable || !conn.hasPairedBackend) return false
        val host = conn.activeHost ?: return false
        if (!conn.isConnected || !host.isOnline) return false
        val client = connectionStore.activeClient() ?: return false
        if (!forceRestart && conversationSyncStore.hasActiveSummaryStream()) {
            return true
        }
        summaryStreamEnabled = true
        startManagedSummaryStream(client, host)
        return true
    }

    /**
     * Stops any active summary push stream (e.g. when the host platform detects device network loss
     * so KMP never retries sockets in airplane mode).
     */
    public fun stopSummaryStream() {
        conversationSyncStore.stopSummarySubscriptionStream()
    }

    public fun connectionDiagnosticsReport(): String =
        connectionStore.formatDiagnosticsReport(
            isStreamHealthy = conversationSyncStore.state.value.isStreamHealthy,
            isUsingShortPollingFallback = conversationSyncStore.state.value.isUsingShortPollingFallback,
        )

    public fun hasActiveBackendClient(): Boolean =
        connectionStore.hasActiveBackendClient()

    @Throws(Throwable::class)
    public suspend fun resetTransportConnectionPool(
        reason: String = "reconnect",
        force: Boolean = false,
    ) {
        withContext(workDispatcher) {
            connectionStore.activeClient()?.resetTransportConnectionPool(reason = reason, force = force)
        }
    }

    public val chatState: StateFlow<CascadeChatState>
        get() = chatStore.state

    /**
     * Custom workspace/global/plugin skills eligible for the `/` slash command picker.
     * Suppresses offline ESDD fixture skills on live paired hosts until real host customizations hydrate.
     */
    public fun effectiveCustomSkillsForSlashMenu(): List<SkillSummary> {
        val conn = connectionStore.state.value
        val settings = settingsStore.state.value
        val isLive = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        if (isLive && !settings.hasLiveCustomizationsCatalog) {
            return emptyList()
        }
        return settings.customizations.skills
    }

    public fun filteredSlashCommands(
        draft: String,
        isRemoteAgent: Boolean,
        isNewConversation: Boolean = false,
    ): List<SlashCommandItem> = SlashCommandItem.filterForDraft(
        draft = draft,
        isRemoteAgent = isRemoteAgent,
        customSkills = effectiveCustomSkillsForSlashMenu(),
        isNewConversation = isNewConversation,
        liveCommands = if (isRemoteAgent || isVerificationMode) null else settingsStore.state.value.liveSlashCommands,
    )

    /**
     * Refreshes live Desktop slash commands from upstream `GetSlashCommands`, `GetAllWorkflows`,
     * and `ListMcpPrompts` (throttled per host/workspace unless [force] is `true`).
     */
    @Throws(Throwable::class)
    public suspend fun refreshSlashCommands(
        workspaceUris: List<String> = emptyList(),
        cascadeId: String? = null,
        instanceUuidOverride: String? = null,
        force: Boolean = false,
    ): List<SlashCommandItem>? {
        if (isVerificationMode) return null
        val client = connectionStore.activeClient() ?: return settingsStore.state.value.liveSlashCommands
        val cleanedUris = workspaceUris
            .map { it.trim() }
            .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
            .ifEmpty {
                conversationSyncStore.state.value.workspaces
                    .map { it.workspaceUri.trim() }
                    .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
                    .take(4)
            }
        val scopeKey = "${instanceUuidOverride ?: connectionStore.state.value.activeHost?.instanceId.orEmpty()}|${cleanedUris.joinToString(",")}"
        val nowMs = currentTimeMillis()
        if (!force &&
            lastSlashCommandsScopeKey == scopeKey &&
            lastSlashCommandsSyncMs > 0L &&
            (nowMs - lastSlashCommandsSyncMs) < 60_000L
        ) {
            return settingsStore.state.value.liveSlashCommands
        }
        return withContext(workDispatcher) {
            val fetched = client.fetchSlashCommands(
                workspaceUris = cleanedUris,
                cascadeId = cascadeId,
                instanceUuidOverride = instanceUuidOverride,
            )
            lastSlashCommandsScopeKey = scopeKey
            lastSlashCommandsSyncMs = currentTimeMillis()
            if (fetched != null) {
                settingsStore.setLiveSlashCommands(fetched)
            }
            fetched
        }
    }

    public fun filteredMentionCandidates(
        query: String,
        isCloudSession: Boolean,
        workspaceUri: String = "",
        hostSearchFiles: List<dev.antigravity.shared.model.WorkspaceFileSearchItem> = emptyList(),
        activeCascadeId: String = chatStore.state.value.activeCascadeId,
        browseFilter: dev.antigravity.shared.model.MentionBrowseCategory? = null,
    ): List<dev.antigravity.shared.model.ContextCandidateItem> {
        val conn = connectionStore.state.value
        val settings = settingsStore.state.value
        val isLive = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val liveRules = if (isLive && !settings.hasLiveCustomizationsCatalog) {
            emptyList()
        } else {
            settings.customizations.rules
        }
        val livePlugins = if (isLive && !settings.hasLiveCustomizationsCatalog) {
            emptyList()
        } else {
            settings.customizations.plugins
        }
        val indexedFiles = if (isCloudSession) {
            emptyList()
        } else {
            val allWorkspaces = conversationSyncStore.state.value.workspaces
            val targetWs = workspaceUri.trim()
            val matching = if (targetWs.isNotEmpty()) {
                allWorkspaces.filter { it.workspaceUri.equals(targetWs, ignoreCase = true) }
            } else {
                allWorkspaces
            }
            (matching.ifEmpty { allWorkspaces }).flatMap { it.indexedFiles }
        }
        val fixtures = if (isVerificationMode) {
            workspaceStore.state.value.contextCandidates
        } else {
            emptyList()
        }
        return dev.antigravity.shared.model.MentionContextEngine.buildCandidates(
            query = query,
            isCloudSession = isCloudSession,
            hostSearchFiles = hostSearchFiles,
            workspaceIndexedFiles = indexedFiles,
            workspaceUri = workspaceUri,
            rules = liveRules,
            conversations = conversationSyncStore.state.value.summaries.filterNot {
                isUnsentLocalNewConversation(it.cascadeId)
            },
            plugins = livePlugins,
            fixtureCandidates = fixtures,
            activeCascadeId = activeCascadeId,
            browseFilter = browseFilter,
        )
    }

    @Throws(Throwable::class)
    public suspend fun searchWorkspaceFilesForMention(
        query: String,
        workspaceUri: String? = null,
        isCloudSession: Boolean = false,
        instanceUuidOverride: String? = null,
        limit: Int = 20,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult {
        if (isVerificationMode || isCloudSession) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val cleanedWs = workspaceUri?.trim().orEmpty()
        if (cleanedWs.startsWith("cloud://")) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val client = connectionStore.activeClient()
            ?: return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        return withContext(Dispatchers.Default) {
            client.searchWorkspaceFiles(
                query = query,
                workspaceUri = cleanedWs.takeIf { it.isNotEmpty() },
                limit = limit,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshCustomizations(): CustomizationsCatalog {
        val client = connectionStore.activeClient() ?: return settingsStore.state.value.customizations
        if (client.capabilityProfile().isMethodKnownUnsupported("GetCustomizationsCatalog")) {
            return settingsStore.state.value.customizations
        }
        return refreshCustomizations(
            workspaceUri = null,
            instanceUuidOverride = null,
            isCloudProject = false,
            probeIfOffline = false,
        )
    }

    public fun dismissCapabilityError() {
        _capabilityNotice.value = null
        _capabilityErrorBanner.value = null
        workspaceStore.clearCapabilityError()
        reviewStore.clearCapabilityError()
        orchestrationStore.clearCapabilityError()
        settingsStore.clearCapabilityError()
    }

    public fun dismissCapabilityErrorIfRevision(revision: Long) {
        if (_capabilityNotice.value?.revision != revision) return
        dismissCapabilityError()
    }

    public fun presentCapabilityNotice(message: String) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return
        val revision = ++nextCapabilityNoticeRevision
        _capabilityNotice.value = CapabilityNoticeEvent(
            revision = revision,
            message = trimmed,
        )
        _capabilityErrorBanner.value = trimmed
    }

    private fun reportCapabilityError(message: String) {
        presentCapabilityNotice(message)
    }

    @Throws(Throwable::class)
    public suspend fun hydratePersistedDeliveryState(): Boolean = withContext(workDispatcher) {
        hydratePersistedDeliveryState(nowMs = currentTimeMillis())
    }

    internal suspend fun hydratePersistedDeliveryState(nowMs: Long): Boolean {
        val hasFreshOutbox = chatStore.hydratePersistedDeliveryState(nowMs = nowMs)
        val failedMap = chatStore.state.value.lastFailedSendByCascadeId
        if (failedMap.isNotEmpty()) {
            for ((cid, failed) in failedMap) {
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                if (existing != null && existing.status != CortexStepStatus.ERROR) {
                    conversationSyncStore.upsertSummary(
                        existing.copy(
                            status = CortexStepStatus.ERROR,
                            statusSubtitle = "Send failed · Tap to retry",
                            updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, failed.failedAtEpochMs),
                        )
                    )
                }
            }
        }
        if (hasFreshOutbox && !isVerificationMode) {
            scheduleOutboxAutoReplay()
        }
        return hasFreshOutbox
    }

    @Throws(Throwable::class)
    public suspend fun hydrateOfflineCache() {
        withContext(workDispatcher) {
            hydrateOfflineCacheInternal()
        }
    }

    private suspend fun hydrateOfflineCacheInternal() {
        conversationSyncStore.hydrateFromCache()
        hydratePersistedDeliveryState()
        val summaries = conversationSyncStore.state.value.summaries
        if (summaries.isEmpty()) return
        val idsToWarm = buildList {
            val maxWarmCount = 24
            val activeCid = chatStore.state.value.activeCascadeId
            if (activeCid.isNotBlank() && summaries.any { it.cascadeId == activeCid }) {
                add(activeCid)
            }
            for (s in summaries) {
                if (!s.isArchived &&
                    (s.status == CortexStepStatus.IN_PROGRESS ||
                        s.status == CortexStepStatus.PENDING ||
                        s.status == CortexStepStatus.WAITING ||
                        s.status == CortexStepStatus.BLOCKED) &&
                    s.cascadeId !in this
                ) {
                    add(s.cascadeId)
                }
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (!s.isArchived && s.isPinned && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (s.needsTitleHydration && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
            for (s in summaries) {
                if (!s.isArchived && s.cascadeId !in this) add(s.cascadeId)
                if (size >= maxWarmCount) break
            }
        }
        val warmed = chatStore.warmCachedSteps(idsToWarm)
        if (warmed.isNotEmpty()) {
            conversationSyncStore.markStepsCached(warmed.keys)
            val host = connectionStore.state.value.activeHost
            for ((cid, steps) in warmed) {
                val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                if (summary != null && summary.needsTitleHydration) {
                    conversationSyncStore.applyHydratedStepsMetadata(
                        host = host,
                        cascadeId = cid,
                        steps = steps,
                        persist = host != null,
                    )
                }
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectDirectLan(
        endpointUrlString: String,
        csrfToken: String,
        certSha256: String? = null,
        hostName: String = "Desktop",
        isRestoringSavedSession: Boolean = false,
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectDirectLan(
            endpointUrlString = endpointUrlString,
            csrfToken = csrfToken,
            certSha256 = certSha256,
            hostName = hostName,
            isRestoringSavedSession = isRestoringSavedSession,
        )
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    @Throws(Throwable::class)
    public suspend fun connectCloudRelay(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectCloudRelay(
            relayUrlString = relayUrlString,
            sessionCookie = sessionCookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedInstanceUuid,
            relayApiKey = relayApiKey,
            hostName = hostName,
            isRestoringSavedSession = isRestoringSavedSession,
            strictTargetMatch = strictTargetMatch,
        )
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    @Throws(Throwable::class)
    public suspend fun connectWithPairingUri(
        rawUri: String,
        fallbackCookie: String = "",
        startSummaryStream: Boolean = true,
    ): BackendHandshakeResult = withContext(workDispatcher) {
        clearInteractiveDemoStateBeforeLiveConnect()
        val handshake = connectionStore.connectWithPairingUri(rawUri, fallbackCookie)
        onHandshakeSucceeded(handshake, startSummaryStream)
        handshake
    }

    @Throws(Throwable::class)
    public suspend fun restoreSavedSession(startSummaryStream: Boolean = true): BackendHandshakeResult? =
        withContext(workDispatcher) {
            restoreSavedSessionInternal(startSummaryStream = startSummaryStream)
        }

    private suspend fun restoreSavedSessionInternal(startSummaryStream: Boolean = true): BackendHandshakeResult? {
        conversationSyncStore.hydrateFromCache()
        hydratePersistedDeliveryState()
        val handshake = try {
            connectionStore.restoreSavedSession() ?: return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (startSummaryStream && connectionStore.state.value.hasPairedBackend) {
                summaryStreamEnabled = true
                startForegroundConnectivityLoopIfNeeded()
            }
            throw e
        }
        onHandshakeSucceeded(handshake, startSummaryStream)
        return handshake
    }

    public fun beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointUrlString: String,
        instanceId: String? = null,
        isRestoringSaved: Boolean = false,
    ) {
        if (isVerificationMode) return
        connectionStore.beginOptimisticConnectingSession(
            hostName = hostName,
            channel = channel,
            endpointUrlString = endpointUrlString,
            instanceId = instanceId,
            isRestoringSaved = isRestoringSaved,
        )
    }

    public fun cancelPendingConnectionAttempt() {
        connectionStore.cancelPendingConnectionAttempt()
    }

    public fun lastHandshakeDiagnostic(): String =
        connectionStore.currentHandshakeDiagnostic()

    private fun activeLocalOriginInstanceUuid(): String? {
        val raw = connectionStore.state.value.activeHost?.instanceId?.trim().orEmpty()
        return raw.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
    }

    private fun localProjectMatchesHost(
        project: ProjectWorkspace,
        targetInstanceUuid: String?,
        targetHostName: String?,
    ): Boolean {
        if (project.runtime == ProjectRuntimeTarget.CLOUD) return false
        val projUuid = project.originInstanceUuid?.trim().orEmpty()
        val reqUuid = targetInstanceUuid?.trim().orEmpty()
        if (projUuid.isNotEmpty() && reqUuid.isNotEmpty()) {
            return projUuid == reqUuid
        }
        val projHost = project.hostName.trim()
        val reqHost = targetHostName?.trim().orEmpty()
        if (projHost.isNotEmpty() && reqHost.isNotEmpty() && projHost != "Cloud") {
            return projHost == reqHost
        }
        return projUuid.isEmpty()
    }

    /**
     * Resolves a target [ProjectWorkspace] for a new/draft conversation without allowing an unscoped
     * `"Recents"` / `"No Project"` slug (or same-name repo) to borrow another host's or runtime's bucket.
     */
    public fun resolveTargetProjectForDraft(
        projectSlug: String,
        workspaceUri: String = "",
        isCloud: Boolean? = null,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
    ): ProjectWorkspace? {
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost
        val hostScope = conn.selectedHostScope
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val trimmedSlug = projectSlug.trim()
        val trimmedWorkspace = workspaceUri.trim()

        val targetLocalUuid = originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: activeLocalOriginInstanceUuid()
        val targetLocalHostName = originHostName?.trim()?.takeIf { it.isNotEmpty() && it != "Cloud" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeHost?.hostname?.trim().orEmpty()

        val lowerSlug = trimmedSlug.lowercase()
        val isExplicitHostScoped = lowerSlug.startsWith("host:")
        val isExplicitCloudScoped = lowerSlug.startsWith("cloud:")
        val isNoProjSlug = trimmedSlug.isNotEmpty() && AntigravityCloudDetector.isNoProjectSlug(trimmedSlug)

        if (isExplicitHostScoped || isExplicitCloudScoped) {
            return allProjects.firstOrNull { it.id == trimmedSlug }
        }

        if (isNoProjSlug) {
            val wantCloud = isCloud ?: (hostScope is AgentsHostFilterScope.AntigravityCloud)
            return if (wantCloud) {
                allProjects.firstOrNull { it.isNoProject && it.runtime == ProjectRuntimeTarget.CLOUD }
            } else {
                allProjects.firstOrNull {
                    it.isNoProject && localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
                }
            }
        }

        val namedCandidates = allProjects.filterNot { it.isNoProject }
        val runtimeFiltered = if (isCloud != null) {
            namedCandidates.filter { (it.runtime == ProjectRuntimeTarget.CLOUD) == isCloud }
        } else {
            namedCandidates
        }

        if (trimmedWorkspace.isNotEmpty()) {
            runtimeFiltered.firstOrNull {
                it.workspaceUri == trimmedWorkspace &&
                    (it.runtime == ProjectRuntimeTarget.CLOUD || localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName))
            }?.let { return it }
            runtimeFiltered.firstOrNull { it.workspaceUri == trimmedWorkspace }?.let { return it }
        }

        if (trimmedSlug.isEmpty()) return null

        val preferScopedLocal = isCloud == false ||
            (isCloud == null && (hostScope is AgentsHostFilterScope.LocalHost || !originInstanceUuid.isNullOrBlank()))
        if (preferScopedLocal) {
            runtimeFiltered.firstOrNull {
                (it.id == trimmedSlug || it.name.equals(trimmedSlug, ignoreCase = true)) &&
                    localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
            }?.let { return it }
        }

        if (isCloud == true || (isCloud == null && hostScope is AgentsHostFilterScope.AntigravityCloud)) {
            runtimeFiltered.firstOrNull {
                it.runtime == ProjectRuntimeTarget.CLOUD &&
                    (it.id == trimmedSlug || it.name.equals(trimmedSlug, ignoreCase = true))
            }?.let { return it }
        }

        runtimeFiltered.firstOrNull { it.id == trimmedSlug }?.let { return it }
        runtimeFiltered.firstOrNull {
            it.name.equals(trimmedSlug, ignoreCase = true) &&
                localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
        }?.let { return it }
        return runtimeFiltered.firstOrNull { it.name.equals(trimmedSlug, ignoreCase = true) }
    }

    /**
     * Creates an optimistic local conversation draft without prematurely firing `startConversation`
     * while the initial backend handshake is still connecting. The first `sendMessage(..., isOptimisticDraft = true)`
     * call lazily promotes the draft to a real backend cascade ID once connected.
     */
    public fun createLocalDraftConversation(
        workspaceUri: String = "",
        projectSlug: String = "",
        title: String = "New Conversation",
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        originInstanceUuid: String? = null,
        originHostName: String? = null,
        branchName: String? = null,
        localProjectId: String? = null,
    ): String {
        val draftId = "cascade-new-${dev.antigravity.shared.protocol.currentTimeMillis()}"
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost
        val hostScope = conn.selectedHostScope
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val trimmedSlug = projectSlug.trim()
        val trimmedWorkspace = workspaceUri.trim()

        val targetLocalUuid = originInstanceUuid?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" && it != "auto" }
            ?: activeLocalOriginInstanceUuid()
        val targetLocalHostName = originHostName?.trim()?.takeIf { it.isNotEmpty() && it != "Cloud" }
            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeHost?.hostname?.trim().orEmpty()

        val directMatched = resolveTargetProjectForDraft(
            projectSlug = trimmedSlug,
            workspaceUri = trimmedWorkspace,
            isCloud = isCloud,
            originInstanceUuid = originInstanceUuid,
            originHostName = originHostName,
        )
        val selectedProjectIdInStore = workspaceStore.state.value.selectedProjectId.trim()
        val isBlankExplicitNoProject = trimmedSlug.isBlank() &&
            directMatched == null &&
            AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectIdInStore)
        val scopedBlankFallback = if (trimmedSlug.isBlank() && directMatched == null && !isBlankExplicitNoProject) {
            val scopedNamed = allProjects.filter { proj ->
                !proj.isNoProject &&
                    (isCloud == null || (proj.runtime == ProjectRuntimeTarget.CLOUD) == isCloud) &&
                    projectMatchesHostScope(proj, hostScope)
            }
            val matchedSelected = selectedProjectIdInStore.takeIf { it.isNotEmpty() }?.let { selId ->
                scopedNamed.firstOrNull { it.id == selId }
                    ?: scopedNamed.firstOrNull {
                        val strippedSel = AntigravityCloudDetector.stripProjectScopePrefix(selId)
                        it.name.equals(strippedSel, ignoreCase = true)
                    }
            }
            matchedSelected
                ?: scopedNamed.firstOrNull {
                    it.runtime == ProjectRuntimeTarget.CLOUD || localProjectMatchesHost(it, targetLocalUuid, targetLocalHostName)
                }
                ?: scopedNamed.firstOrNull()
        } else {
            null
        }
        val matchedProject = directMatched ?: scopedBlankFallback
        val rawResolvedProject = trimmedSlug.ifBlank {
            matchedProject?.id ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val isUnassigned = (matchedProject?.isNoProject == true) ||
            (matchedProject == null && AntigravityCloudDetector.isNoProjectSlug(rawResolvedProject))
        val resolvedIsCloud = isCloud
            ?: ((matchedProject?.runtime == ProjectRuntimeTarget.CLOUD)
                || AntigravityCloudDetector.isCloudWorkspaceUri(trimmedWorkspace)
                || rawResolvedProject.lowercase().startsWith("cloud:")
                || (matchedProject == null && hostScope is AgentsHostFilterScope.AntigravityCloud))
        val canonicalProject = when {
            isUnassigned && (rawResolvedProject.lowercase().startsWith("cloud:") || resolvedIsCloud) ->
                "cloud:${AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
            isUnassigned && matchedProject != null -> matchedProject.id
            isUnassigned -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            matchedProject != null -> matchedProject.id
            else -> rawResolvedProject
        }
        val resolvedWorkspace = if (isUnassigned) {
            ""
        } else {
            trimmedWorkspace.ifBlank {
                matchedProject?.workspaceUri
                    ?: allProjects.firstOrNull { it.id == canonicalProject }?.workspaceUri.orEmpty()
            }
        }
        val resolvedCloudProjectId = if (isUnassigned) {
            null
        } else {
            AntigravityCloudDetector.nonSentinelCloudProjectId(cloudProjectId)
                ?: AntigravityCloudDetector.nonSentinelCloudProjectId(matchedProject?.cloudProjectId)
        }
        val resolvedLocalProjectId = if (isUnassigned || resolvedIsCloud) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(it) }
                ?: matchedProject?.localProjectId
        }
        val resolvedOriginUuid = originInstanceUuid?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
            ?: if (resolvedIsCloud) {
                matchedProject?.takeIf { it.runtime == ProjectRuntimeTarget.CLOUD }?.originInstanceUuid
            } else {
                matchedProject?.originInstanceUuid?.takeIf { it.isNotBlank() } ?: targetLocalUuid
            }
        val resolvedOriginHostName = originHostName?.takeIf { it.isNotBlank() }
            ?: if (resolvedIsCloud) {
                "Antigravity"
            } else {
                matchedProject?.hostName?.takeIf { it.isNotBlank() && it != "Cloud" }
                    ?: targetLocalHostName.takeIf { it.isNotBlank() }
                    ?: activeHost?.hostname
            }
        val resolvedBranch = if (isUnassigned) {
            ""
        } else {
            branchName?.takeIf { it.isNotBlank() }
                ?: matchedProject?.activeBranch?.takeIf { it.isNotBlank() }
                ?: "main"
        }
        val autoPin = workspaceStore.state.value.displayOptions.autoPinOnMessage
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = draftId,
                title = title,
                projectSlug = canonicalProject,
                workspaceUri = resolvedWorkspace,
                branchName = resolvedBranch,
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 0,
                currentStepIndex = 0,
                totalSteps = 0,
                statusSubtitle = "New conversation",
                isPinned = autoPin,
                isCloud = resolvedIsCloud,
                cloudProjectId = resolvedCloudProjectId,
                localProjectId = resolvedLocalProjectId,
                originInstanceUuid = resolvedOriginUuid,
                originHostName = resolvedOriginHostName,
                updatedAtEpochMs = dev.antigravity.shared.protocol.currentTimeMillis(),
                hasResolvedTitle = true,
                hasAuthoritativeAnnotations = autoPin,
            ),
        )
        if (autoPin) {
            conversationSyncStore.recordPendingPinOverride(draftId, isPinned = true)
        }
        if (resolvedIsCloud) {
            knownCloudCascadeIds.update { it + draftId }
        }
        chatStore.setActiveCascade(draftId)
        return draftId
    }

    public data class MaterializedPendingDraft(
        public val cascadeId: String,
        public val messageBody: String,
        public val workspaceUri: String,
        public val isCloud: Boolean,
        public val cloudProjectId: String?,
        public val localProjectId: String?,
        public val originInstanceUuid: String?,
    )

    public fun pairedLocalHosts(): List<RemoteHostInstance> {
        val conn = connectionStore.state.value
        val filtered = conn.knownHosts
            .filter {
                it.instanceId != "unpaired" &&
                    it.instanceId != "antigravity-cloud" &&
                    !it.hostname.equals("cloud", ignoreCase = true)
            }
            .distinctBy { it.instanceId }
        if (filtered.isNotEmpty()) return filtered
        val active = conn.activeHost
        if (active != null &&
            active.instanceId != "unpaired" &&
            active.instanceId != "antigravity-cloud" &&
            !active.hostname.equals("cloud", ignoreCase = true)
        ) {
            return listOf(active)
        }
        return emptyList()
    }

    /**
     * Instantly opens an unsent `/automation` draft conversation without triggering any RPCs,
     * `StartCascade`, or `summaries` mutation until the user taps Send on an online target device.
     */
    public fun openAutomationPromptDraft(
        prompt: String = "",
        projectSlug: String? = null,
    ): PendingDraftConversation {
        val trimmedRaw = prompt.trim()
        val strippedBody = when {
            trimmedRaw.equals("/automation", ignoreCase = true) -> ""
            trimmedRaw.lowercase().startsWith("/automation ") -> trimmedRaw.drop("/automation ".length).trim()
            else -> trimmedRaw
        }
        val initialBody = strippedBody.ifEmpty { DEFAULT_AUTOMATION_GUIDED_PROMPT }

        val conn = connectionStore.state.value
        val localHosts = pairedLocalHosts()
        val selectedHost: Pair<String?, String> = when (val scope = conn.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val matched = localHosts.firstOrNull {
                    it.instanceId == scope.id || it.hostname.equals(scope.name, ignoreCase = true)
                }
                if (matched != null) {
                    matched.instanceId to matched.hostname
                } else {
                    scope.id.takeIf { it.isNotBlank() } to scope.name.ifBlank { conn.activeHost?.hostname ?: "Desktop" }
                }
            }
            AgentsHostFilterScope.AllHosts,
            AgentsHostFilterScope.AntigravityCloud,
            -> {
                val activeLocal = conn.activeHost?.takeIf {
                    it.instanceId != "unpaired" &&
                        it.instanceId != "antigravity-cloud" &&
                        !it.hostname.equals("cloud", ignoreCase = true)
                }
                val fallback = activeLocal?.takeIf { conn.isLocalHostOnline(it.instanceId, it.hostname) }
                    ?: localHosts.firstOrNull { conn.isLocalHostOnline(it.instanceId, it.hostname) }
                    ?: activeLocal
                    ?: localHosts.firstOrNull()
                fallback?.instanceId to (fallback?.hostname ?: "Desktop")
            }
        }
        val targetInstanceUuid = selectedHost.first?.takeIf { it.isNotBlank() }
        val targetHostName = selectedHost.second.ifBlank { "Desktop" }
        val hostScopeForProjects = if (targetInstanceUuid != null) {
            AgentsHostFilterScope.LocalHost(targetInstanceUuid, targetHostName)
        } else {
            AgentsHostFilterScope.AllHosts
        }

        val allLocalProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
            .filter { proj ->
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    !proj.isNoProject &&
                    (localHosts.size <= 1 || projectMatchesHostScope(proj, hostScopeForProjects))
            }
        val explicitSlug = projectSlug?.trim().orEmpty()
        val matchedProject = if (explicitSlug.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(explicitSlug)) {
            allLocalProjects.firstOrNull { it.id == explicitSlug || it.name.equals(explicitSlug, ignoreCase = true) }
        } else {
            null
        }

        val draft = PendingDraftConversation(
            projectId = matchedProject?.id ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            projectName = matchedProject?.name ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            workspaceUri = matchedProject?.workspaceUri.orEmpty(),
            isCloud = false,
            cloudProjectId = null,
            originInstanceUuid = targetInstanceUuid ?: matchedProject?.originInstanceUuid,
            originHostName = targetHostName,
            localProjectId = matchedProject?.localProjectId,
            title = "New Automation",
            workflowCommand = "/automation",
            defaultGuidedPrompt = DEFAULT_AUTOMATION_GUIDED_PROMPT,
        )
        workspaceStore.clearComposerChips()
        stopLiveChatStream()
        chatStore.setPendingDraftConversation(
            draft = draft,
            workflowCommand = "/automation",
            draftText = initialBody,
        )
        return draft
    }

    public fun updatePendingDraftProject(projectSlug: String) {
        val current = chatStore.state.value.pendingDraftConversation ?: return
        val trimmed = projectSlug.trim()
        if (trimmed.isEmpty() || AntigravityCloudDetector.isNoProjectSlug(trimmed)) {
            chatStore.updatePendingDraftConversation { prev ->
                prev.copy(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    projectName = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    workspaceUri = "",
                    isCloud = false,
                    cloudProjectId = null,
                    localProjectId = null,
                )
            }
            return
        }
        val isCloudSlug = trimmed.lowercase().startsWith("cloud:")
        val match = resolveTargetProjectForDraft(
            projectSlug = trimmed,
            isCloud = if (isCloudSlug) true else null,
            originInstanceUuid = current.originInstanceUuid,
            originHostName = current.originHostName,
        )
        chatStore.updatePendingDraftConversation { prev ->
            if (match != null && !match.isNoProject) {
                val isCloudProj = match.runtime == ProjectRuntimeTarget.CLOUD
                prev.copy(
                    projectId = match.id,
                    projectName = match.name,
                    workspaceUri = match.workspaceUri,
                    isCloud = isCloudProj,
                    cloudProjectId = if (isCloudProj) match.cloudProjectId else null,
                    localProjectId = if (isCloudProj) null else match.localProjectId,
                )
            } else {
                prev.copy(
                    projectId = trimmed,
                    projectName = trimmed,
                    workspaceUri = "",
                    isCloud = isCloudSlug,
                    cloudProjectId = null,
                    localProjectId = null,
                )
            }
        }
    }

    /**
     * Switches the target device on an unsent pending draft synchronously (zero network calls)
     * and resets the draft's selected project to `No Project` if it does not belong to the new host.
     */
    public fun updatePendingDraftHost(instanceId: String, hostname: String) {
        val current = chatStore.state.value.pendingDraftConversation ?: return
        val trimmedId = instanceId.trim()
        val trimmedName = hostname.trim().ifEmpty { current.originHostName ?: "Desktop" }
        val localHosts = pairedLocalHosts()
        val newHostScope = AgentsHostFilterScope.LocalHost(trimmedId, trimmedName)

        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val existingProject = if (!AntigravityCloudDetector.isNoProjectSlug(current.projectId)) {
            allProjects.firstOrNull { it.id == current.projectId || it.name == current.projectName }
        } else {
            null
        }
        val keepExistingProject = existingProject != null &&
            existingProject.runtime != ProjectRuntimeTarget.CLOUD &&
            (localHosts.size <= 1 || projectMatchesHostScope(existingProject, newHostScope))

        chatStore.updatePendingDraftConversation { prev ->
            prev.copy(
                originInstanceUuid = trimmedId.takeIf { it.isNotEmpty() },
                originHostName = trimmedName,
                isCloud = false,
                projectId = if (keepExistingProject) prev.projectId else AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                projectName = if (keepExistingProject) prev.projectName else AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                workspaceUri = if (keepExistingProject) prev.workspaceUri else "",
                cloudProjectId = null,
                localProjectId = if (keepExistingProject) prev.localProjectId else null,
            )
        }
    }

    public fun discardPendingDraftConversation() {
        val chat = chatStore.state.value
        if (chat.pendingDraftConversation == null && chat.composerWorkflowCommand == null) return
        chatStore.discardPendingDraftConversation()
        workspaceStore.clearComposerChips()
    }

    /**
     * Removes unsent local draft conversations (`cascade-new-*` / `cas-<8hex>`) that have no sent
     * messages so abandoned blank drafts never linger in memory, drawers, or cached projections.
     */
    public fun discardUnsentEmptyLocalDrafts(excludingCascadeId: String? = null) {
        val candidates = buildSet {
            conversationSyncStore.state.value.summaries
                .filter { it.cascadeId != excludingCascadeId && isUnsentLocalNewConversation(it.cascadeId) }
                .forEach { add(it.cascadeId) }
            val activeCid = chatStore.state.value.activeCascadeId
            if (activeCid.isNotBlank() &&
                activeCid != excludingCascadeId &&
                isUnsentLocalNewConversation(activeCid)
            ) {
                add(activeCid)
            }
        }
        if (candidates.isEmpty()) return
        for (draftId in candidates) {
            conversationSyncStore.removeSummary(draftId)
            chatStore.removeLocalDraftState(draftId)
        }
        knownCloudCascadeIds.update { it - candidates }
        optimisticSendActiveUntilMsByCascadeId.update { it - candidates }
    }

    public fun isPendingDraftTargetHostOnline(
        draft: PendingDraftConversation? = chatStore.state.value.pendingDraftConversation,
    ): Boolean {
        val target = draft ?: return true
        if (isVerificationMode) return true
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend && !conn.isConnected) return true
        if (!conn.isDeviceNetworkReachable) return false
        if (target.isCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return conn.isLocalHostOnline(
            instanceId = target.originInstanceUuid,
            hostname = target.originHostName ?: conn.activeHost?.hostname,
        )
    }

    public fun materializePendingDraftForSend(
        rawText: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
    ): MaterializedPendingDraft? {
        val chatSnapshot = chatStore.state.value
        val draft = chatSnapshot.pendingDraftConversation ?: return null
        if (!isPendingDraftTargetHostOnline(draft)) {
            return null
        }
        val trimmed = rawText.trim()
        val workflowPrefix = chatSnapshot.composerWorkflowCommand?.trim().orEmpty()
        if (trimmed.isEmpty() && attachments.isEmpty() && workflowPrefix.isEmpty()) {
            return null
        }
        val combinedText = when {
            workflowPrefix.isEmpty() -> trimmed
            trimmed.isEmpty() -> workflowPrefix
            trimmed.lowercase().startsWith(workflowPrefix.lowercase()) -> trimmed
            else -> "$workflowPrefix $trimmed"
        }
        val messageBody = combinedText.ifEmpty {
            "Inspect attached context: ${attachments.joinToString(", ") { it.label }}"
        }
        val isDefaultGuided = trimmed == draft.defaultGuidedPrompt
        val effectiveTitle = if (trimmed.isNotEmpty() && !isDefaultGuided && draft.title == "New Automation") {
            trimmed.take(48)
        } else {
            draft.title
        }
        val cascadeId = createLocalDraftConversation(
            workspaceUri = draft.workspaceUri,
            projectSlug = draft.projectId,
            title = effectiveTitle,
            isCloud = draft.isCloud,
            cloudProjectId = draft.cloudProjectId,
            originInstanceUuid = draft.originInstanceUuid,
            originHostName = if (draft.isCloud) "Antigravity" else draft.originHostName,
            localProjectId = if (draft.isCloud) null else draft.localProjectId,
        )
        return MaterializedPendingDraft(
            cascadeId = cascadeId,
            messageBody = messageBody,
            workspaceUri = draft.workspaceUri,
            isCloud = draft.isCloud,
            cloudProjectId = draft.cloudProjectId,
            localProjectId = if (draft.isCloud) null else draft.localProjectId,
            originInstanceUuid = draft.originInstanceUuid,
        )
    }

    /**
     * Determines accurately whether a conversation targets Antigravity Cloud vs a paired local Mac/PC,
     * preventing same-name Cloud projects from hijacking concrete local `file://` workspaces.
     */
    public fun isSummaryCloudRuntime(cascadeId: String, summary: CascadeSummary?): Boolean {
        val effectiveSummary = summary ?: if (cascadeId.isNotBlank()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
        } else {
            null
        }
        if (effectiveSummary?.isCloud == true) return true
        if (cascadeId.isNotBlank()) {
            val bareId = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            val knownIds = knownCloudCascadeIds.value
            if (cascadeId in knownIds || bareId in knownIds || conversationSyncStore.isKnownCloudCascadeId(cascadeId)) {
                return true
            }
        }
        val uri = effectiveSummary?.workspaceUri.orEmpty()
        if (AntigravityCloudDetector.isCloudWorkspaceUri(uri, cascadeId = cascadeId)) {
            return true
        }
        if (uri.startsWith("file://") && !AntigravityCloudDetector.isPlaygroundScratchUri(uri)) {
            return false
        }
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        if (effectiveSummary == null) {
            if (connectionStore.state.value.selectedHostScope is AgentsHostFilterScope.AntigravityCloud) {
                return true
            }
            val selectedProjId = workspaceStore.state.value.selectedProjectId
            if (selectedProjId.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(selectedProjId)) {
                allProjects.firstOrNull { !it.isNoProject && (it.id == selectedProjId || it.name == selectedProjId) }?.let {
                    if (it.runtime == ProjectRuntimeTarget.CLOUD) return true
                }
            }
            return false
        }
        val cpid = effectiveSummary.cloudProjectId
        if (!cpid.isNullOrBlank()) {
            allProjects.firstOrNull { it.cloudProjectId == cpid || it.id == cpid }?.let {
                return it.runtime == ProjectRuntimeTarget.CLOUD
            }
        }
        if (uri.isNotBlank()) {
            allProjects.firstOrNull { it.workspaceUri.equals(uri, ignoreCase = true) }?.let {
                return it.runtime == ProjectRuntimeTarget.CLOUD
            }
        }
        if (effectiveSummary.projectSlug.isNotBlank()) {
            val slugMatches = allProjects.filter {
                it.id == effectiveSummary.projectSlug || it.name.equals(effectiveSummary.projectSlug, ignoreCase = true)
            }
            if (slugMatches.size == 1) {
                return slugMatches[0].runtime == ProjectRuntimeTarget.CLOUD
            }
            return false
        }
        return false
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult = withContext(workDispatcher) {
        probeHostReachabilityInternal(
            allowCrossHostFallback = allowCrossHostFallback,
            verifyEndToEnd = verifyEndToEnd,
            deferOfflineTransition = false,
        )
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean,
        verifyEndToEnd: Boolean,
        deferOfflineTransition: Boolean,
    ): HostReachabilityProbeResult = probeHostReachabilityInternal(
        allowCrossHostFallback = allowCrossHostFallback,
        verifyEndToEnd = verifyEndToEnd,
        deferOfflineTransition = deferOfflineTransition,
    )

    internal suspend fun probeHostReachabilityInternal(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
        deferOfflineTransition: Boolean = false,
    ): HostReachabilityProbeResult {
        val hadClientBefore = connectionStore.hasActiveBackendClient()
        val previousHostId = connectionStore.state.value.activeHost?.instanceId
        relayTopologyEpoch.update { it + 1L }
        val result = connectionStore.probeHostReachabilityInternal(
            allowCrossHostFallback = allowCrossHostFallback,
            verifyEndToEnd = verifyEndToEnd,
            deferOfflineTransition = deferOfflineTransition,
        )
        val nowMs = currentTimeMillis()
        if (result.availableRelayInstances.isNotEmpty()) {
            lastRelayTopologyProbeAtMs = nowMs
            relayTopologyEpoch.update { it + 1L }
        }
        if (result.isSelectedHostOnline) {
            consecutiveSyncFailures = 0
            lastBackendActivityAtMs = nowMs
            val client = connectionStore.activeClient()
            val host = connectionStore.state.value.activeHost
            val selectedHostChanged = previousHostId != null &&
                host?.instanceId != null &&
                previousHostId != host.instanceId
            val streamNeedsStart = !hadClientBefore ||
                !conversationSyncStore.hasActiveSummaryStream() ||
                selectedHostChanged
            if (summaryStreamEnabled && streamNeedsStart && client != null && host != null && host.isOnline) {
                startManagedSummaryStream(client, host)
            }
        }
        return result
    }

    /**
     * Lightweight, throttled Cloud Relay `ListInstances` refresh for UI entry points
     * (host switcher menu, sidebar drawer, passive Settings entry) so peer statuses stay fresh
     * without duplicating probes during rapid navigation.
     */
    @Throws(Throwable::class)
    public suspend fun refreshAvailableRelayHostsIfStale(
        minIntervalMs: Long = 5_000L,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult? {
        if (isVerificationMode) return null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        if (conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return null
        if (conn.isConnecting || conn.isRefreshingRelayHosts) return null
        val nowMs = currentTimeMillis()
        if (lastRelayTopologyProbeAtMs > 0L && (nowMs - lastRelayTopologyProbeAtMs) < minIntervalMs) {
            return null
        }
        return refreshAvailableRelayHosts(verifyEndToEnd = verifyEndToEnd)
    }

    /**
     * Triggers a throttled, coalesced conversation refresh when the sidebar drawer opens if
     * the previous sync was incomplete (e.g. `GetAllCascadeTrajectories` timed out), no summaries
     * are loaded yet, or the last complete sync is older than [minIntervalMs].
     */
    @Throws(Throwable::class)
    public suspend fun refreshConversationsForDrawerIfNeeded(
        minIntervalMs: Long = 8_000L,
    ): Boolean {
        if (isVerificationMode) return false
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.hasPairedBackend || !conn.isDeviceNetworkReachable) return false
        if (conn.isConnecting || conversationSyncStore.state.value.isRefreshing) return false
        if (connectionStore.activeClient() == null) return false
        val syncSnapshot = conversationSyncStore.state.value
        val nowMs = currentTimeMillis()
        val isStale = lastFullSyncAtMs == 0L || (nowMs - lastFullSyncAtMs) >= minIntervalMs
        if (!syncSnapshot.hasIncompleteSummarySync && syncSnapshot.summaries.isNotEmpty() && !isStale) {
            return false
        }
        refreshWorkspacesAndSummaries(skipRelayListRefresh = false)
        return true
    }

    /**
     * Probes Cloud Relay hosts end-to-end (mirroring iOS `refreshAvailableRelayHosts`) so Settings
     * and Home always display live ground-truth online/offline status instead of stale metadata.
     */
    @Throws(Throwable::class)
    public suspend fun refreshAvailableRelayHosts(verifyEndToEnd: Boolean = true): HostReachabilityProbeResult? {
        if (isVerificationMode) return null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        if (connectionStore.activeClient() == null) return null
        if (conn.isRefreshingRelayHosts) return null
        connectionStore.setRefreshingRelayHosts(true)
        return try {
            val previousHostId = conn.activeHost?.instanceId
            val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
            val shouldDeferOffline = !verifyEndToEnd &&
                conn.isConnected &&
                conn.activeHost?.isOnline == true &&
                conn.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY
            var probe = probeHostReachabilityInternal(
                allowCrossHostFallback = allowCrossHost,
                verifyEndToEnd = verifyEndToEnd,
                deferOfflineTransition = shouldDeferOffline,
            )
            if (!probe.isSelectedHostOnline && shouldDeferOffline) {
                if (softOfflineConfirmDelayMs > 0L) {
                    delay(softOfflineConfirmDelayMs)
                }
                val confirmConn = connectionStore.state.value
                if (!confirmConn.isNetworkingSuspended && confirmConn.isDeviceNetworkReachable) {
                    probe = probeHostReachabilityInternal(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = false,
                        deferOfflineTransition = false,
                    )
                    if (probe.isSelectedHostOnline) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Transient passive refresh DISCONNECTED blip absorbed on recheck",
                        )
                    }
                }
            }
            val updatedConn = connectionStore.state.value
            val client = connectionStore.activeClient()
            val host = updatedConn.activeHost
            val selectedHostChanged = previousHostId != null &&
                host?.instanceId != null &&
                previousHostId != host.instanceId
            if (summaryStreamEnabled && probe.isSelectedHostOnline && client != null && host != null && host.isOnline) {
                if (!conversationSyncStore.hasActiveSummaryStream() || selectedHostChanged) {
                    startManagedSummaryStream(client, host)
                }
            } else if (!probe.isSelectedHostOnline) {
                conversationSyncStore.stopSummarySubscriptionStream()
            }
            probe
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } finally {
            connectionStore.setRefreshingRelayHosts(false)
        }
    }

    /**
     * Immediately resets exponential backoff, probes end-to-end reachability, refreshes workspaces &
     * summaries, and restarts push streams (Android/KMP parity with iOS `reconnectNow`).
     */
    @Throws(Throwable::class)
    public suspend fun reconnectNow(): Boolean {
        if (isVerificationMode) return true
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend) return false
        if (!conn.isDeviceNetworkReachable) return false

        connectionStore.resetReconnectAttempt()
        consecutiveSyncFailures = 0

        if (connectionStore.activeClient() == null) {
            return try {
                val restored = restoreSavedSession(startSummaryStream = true)
                restored?.isSelectedHostOnline == true ||
                    (restored?.isCloudReachable == true &&
                        connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                startForegroundConnectivityLoopIfNeeded()
                false
            }
        }

        connectionStore.activeClient()?.resetTransportConnectionPool(reason = "reconnectNow", force = true)
        val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
        val probe = try {
            probeHostReachability(
                allowCrossHostFallback = allowCrossHost,
                verifyEndToEnd = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            startForegroundConnectivityLoopIfNeeded()
            return false
        }

        if (!probe.isSelectedHostOnline) {
            conversationSyncStore.stopSummarySubscriptionStream()
            if (probe.isCloudReachable) {
                try {
                    refreshWorkspacesAndSummaries(
                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                        skipRelayListRefresh = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort Cloud summary refresh when local Macs are offline.
                }
                try {
                    replayPendingOutbox()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort Cloud outbox replay.
                }
                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                startForegroundConnectivityLoopIfNeeded()
                return connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
            }
            startForegroundConnectivityLoopIfNeeded()
            return false
        }

        val client = connectionStore.activeClient()
        val host = connectionStore.state.value.activeHost
        if (client != null && host != null) {
            startManagedSummaryStream(client, host)
        }
        try {
            refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-reconnect sync; reachability already verified.
        }
        try {
            replayPendingOutbox()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort outbox replay.
        }
        resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
        startForegroundConnectivityLoopIfNeeded()
        return connectionStore.state.value.isConnected
    }

    @Throws(Throwable::class)
    public suspend fun refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope? = null,
        skipRelayListRefresh: Boolean = false,
    ): FederatedWorkspaceSyncResult = withContext(workDispatcher) {
        refreshWorkspacesAndSummariesInternal(
            hostScope = hostScope,
            skipRelayListRefresh = skipRelayListRefresh,
        )
    }

    private suspend fun refreshWorkspacesAndSummariesInternal(
        hostScope: AgentsHostFilterScope? = null,
        skipRelayListRefresh: Boolean = false,
    ): FederatedWorkspaceSyncResult {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No active backend connection")
        val connState = connectionStore.state.value
        val activeHost = connState.activeHost
            ?: throw AntigravityRpcError.HttpError(503, "No active paired host")
        val effectiveScope = hostScope ?: connState.selectedHostScope
        val effectiveHost = when (effectiveScope) {
            is AgentsHostFilterScope.LocalHost -> {
                connState.knownHosts.firstOrNull {
                    it.instanceId == effectiveScope.id || it.hostname == effectiveScope.name
                } ?: activeHost.copy(
                    instanceId = effectiveScope.id,
                    hostname = effectiveScope.name.ifBlank { activeHost.hostname },
                )
            }
            else -> activeHost
        }
        val topologyEpochAtStart = relayTopologyEpoch.value
        if (!skipRelayListRefresh && effectiveScope is AgentsHostFilterScope.AntigravityCloud) {
            connectionStore.clearDirectCloudNegativeCacheAndResetClient()
        }
        val result = try {
            conversationSyncStore.refreshWorkspacesAndSummaries(
                client = client,
                host = effectiveHost,
                hostScope = effectiveScope,
                skipRelayListRefresh = skipRelayListRefresh,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                if (effectiveHost.instanceId.isNotBlank()) {
                    client.markRelayInstancesDisconnected(setOf(effectiveHost.instanceId))
                }
                connectionStore.markInstanceOffline(
                    instanceUuid = effectiveHost.instanceId,
                    errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                )
            } else if (ConnectionDomainStore.isBackendOfflineError(e)) {
                consecutiveSyncFailures += 1
                val threshold = ConnectionPowerPolicy.offlineFailureThreshold(effectiveHost.channel, e)
                if (consecutiveSyncFailures >= threshold) {
                    connectionStore.markAllChannelHostsOffline(
                        error = e,
                        preserveCloudOnline = effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                            effectiveScope is AgentsHostFilterScope.LocalHost,
                    )
                }
            }
            throw e
        }

        if (effectiveHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            connectionStore.recordDirectCloudNegativeCacheIfObserved(client)
            if (result.availableRelayInstances.isNotEmpty() || result.cloudSucceeded) {
                val shouldSyncRelayList = !skipRelayListRefresh || relayTopologyEpoch.value == topologyEpochAtStart
                if (!skipRelayListRefresh && result.availableRelayInstances.isNotEmpty()) {
                    lastRelayTopologyProbeAtMs = currentTimeMillis()
                    relayTopologyEpoch.update { it + 1L }
                }
                if (shouldSyncRelayList) {
                    connectionStore.syncRelayInstances(
                        instances = result.availableRelayInstances,
                        latencyMs = result.latencyMs,
                        succeededInstanceUuids = result.succeededInstanceUuids,
                        allowCrossHostPromotion = effectiveScope !is AgentsHostFilterScope.LocalHost,
                        cloudSucceeded = result.cloudSucceeded,
                    )
                } else if (result.cloudSucceeded) {
                    connectionStore.syncRelayInstances(
                        instances = emptyList(),
                        latencyMs = result.latencyMs,
                        succeededInstanceUuids = result.succeededInstanceUuids,
                        allowCrossHostPromotion = effectiveScope !is AgentsHostFilterScope.LocalHost,
                        cloudSucceeded = true,
                    )
                }
            }
            if (effectiveScope is AgentsHostFilterScope.LocalHost && result.succeededInstanceUuids.isEmpty()) {
                val relayStillReachable = result.availableRelayInstances.any {
                    (it.uuid == effectiveHost.instanceId || it.name == effectiveHost.hostname) && it.status.isReachable
                }
                if (!relayStillReachable) {
                    connectionStore.markInstanceOffline(
                        instanceUuid = effectiveHost.instanceId,
                        errorMessage = "${effectiveHost.hostname} is currently offline.",
                    )
                } else {
                    consecutiveSyncFailures += 1
                    val threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        effectiveHost.channel,
                        AntigravityRpcError.HttpError(504, "Sync timed out"),
                    )
                    if (consecutiveSyncFailures >= threshold) {
                        connectionStore.markInstanceOffline(
                            instanceUuid = effectiveHost.instanceId,
                            errorMessage = "${effectiveHost.hostname} is currently offline.",
                        )
                    }
                }
            } else if (result.succeededInstanceUuids.isEmpty() &&
                !result.cloudSucceeded &&
                result.availableRelayInstances.isNotEmpty() &&
                result.availableRelayInstances.all { !it.status.isReachable }
            ) {
                connectionStore.markAllChannelHostsOffline(
                    errorMessage = "No reachable Antigravity Desktop instances online",
                )
            } else {
                consecutiveSyncFailures = 0
                val now = currentTimeMillis()
                lastBackendActivityAtMs = now
                if (!conversationSyncStore.state.value.hasIncompleteSummarySync) {
                    if (effectiveScope is AgentsHostFilterScope.AntigravityCloud) {
                        lastCloudActiveSyncAtMs = now
                    } else {
                        lastFullSyncAtMs = now
                    }
                }
            }
        } else {
            consecutiveSyncFailures = 0
            val now = currentTimeMillis()
            lastBackendActivityAtMs = now
            lastFullSyncAtMs = now
            connectionStore.markBackendConnected(latencyMs = result.latencyMs)
        }

        reconcileSelectedProjectForScope(effectiveScope)
        settingsStore.syncConversationPermissionPresetsFromSummaries(conversationSyncStore.state.value.summaries)
        conversationSyncStore.resetSettledEmptyTitles()
        scheduleConversationPreload()
        val connAfterSync = connectionStore.state.value
        val canQueryLocalMetadataAfterSync =
            connAfterSync.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                connAfterSync.isConnected ||
                connAfterSync.hasAnyOnlineLocalHost
        if (!isVerificationMode && connAfterSync.userDisplayName == null && canQueryLocalMetadataAfterSync) {
            scope.launch {
                try {
                    refreshUserProfile()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort profile refresh; greeting falls back cleanly without failing sync.
                }
            }
        }
        if (!isVerificationMode && !settingsStore.state.value.localPermissionSyncedFromHost && canQueryLocalMetadataAfterSync) {
            scope.launch {
                try {
                    refreshPermissionSettings()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort permissions sync; Settings refreshes again on open.
                }
            }
        }
        return result
    }

    // syncSteps / forceSyncSteps / refreshLatestSteps intentionally do NOT hop to workDispatcher up front:
    // CascadeChatDomainStore.syncSteps must mark the cascade in-flight synchronously on the caller (UI
    // de-dupe guards read it right after launching), then it offloads fetch/decode to workDispatcher itself.
    @Throws(Throwable::class)
    public suspend fun syncSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = false,
    )

    @Throws(Throwable::class)
    public suspend fun forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = true,
        showLatestSyncIndicator = false,
    )

    @Throws(Throwable::class)
    public suspend fun refreshLatestSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = syncStepsInternal(
        cascadeId = cascadeId,
        knownStepCount = knownStepCount,
        isCloud = isCloud,
        instanceUuidOverride = instanceUuidOverride,
        forceRefresh = true,
        showLatestSyncIndicator = true,
    )

    public fun hasCachedSteps(cascadeId: String): Boolean =
        chatStore.hasCachedSteps(cascadeId)

    /**
     * Seeds cached trajectory steps into KMP memory (used by iOS on cold start so
     * `tryFetchIncrementalBinaryDelta` runs on the very first sync instead of re-fetching 0..N).
     */
    public fun seedCachedSteps(cascadeId: String, steps: List<CascadeStep>) {
        chatStore.seedCachedSteps(cascadeId, steps)
    }

    /**
     * Fetches a binary Protobuf step slice starting at [startIndex] without requiring full-history
     * cross-bridge serialization. Used by iOS cold-start and incremental delta sync to fetch only
     * newly added tail steps (`existingSteps.size - 1 .. N`).
     */
    @Throws(Throwable::class)
    public suspend fun fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int = 0,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> = withContext(workDispatcher) {
        if (cascadeId.isBlank() || startIndex < 0) return@withContext emptyList()
        val client = connectionStore.activeClient() ?: return@withContext emptyList()
        val conn = connectionStore.state.value
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedTargetUuid = resolveLiveRelayTargetUuid(
            rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
            hintHostName = summary?.originHostName,
            conn = conn,
        )
        if (client.isBinaryProtobufStepsUnsupported(resolvedTargetUuid)) return@withContext emptyList()
        activeForegroundSyncCount.update { it + 1 }
        try {
            preemptNonTargetPreloads(keepCascadeId = cascadeId)
            val steps = client.fetchTrajectoryStepsProtobuf(
                cascadeId = cascadeId,
                startIndex = startIndex,
                endIndex = knownStepCount,
                instanceUuidOverride = resolvedTargetUuid,
                allowCrossHostFailover = false,
            )
            lastBackendActivityAtMs = currentTimeMillis()
            steps
        } finally {
            activeForegroundSyncCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private class StaleStreamReconnectCancel : CancellationException("Stale StreamAgentStateUpdates reconnect")

    private class LiveStreamAttemptMonitor(
        val attemptStartedMs: Long,
    ) {
        @kotlin.concurrent.Volatile
        var receivedAnyFrame: Boolean = false

        @kotlin.concurrent.Volatile
        var lastMeaningfulUpdateMs: Long = attemptStartedMs

        @kotlin.concurrent.Volatile
        var lastGapCatchUpMs: Long = 0L

        @kotlin.concurrent.Volatile
        var watchdogTriggeredReconnect: Boolean = false

        @kotlin.concurrent.Volatile
        var watchdogRecoveredSteps: Boolean = false

        @kotlin.concurrent.Volatile
        var unauthorizedError: AntigravityRpcError.Unauthorized? = null
    }

    /**
     * Starts real-time frame-by-frame synchronization for the active conversation [cascadeId].
     *
     * Uses `StreamAgentStateUpdates` server-streaming when supported by the host to deliver
     * instant token/step/status updates with zero polling delay, pairs it with an active-turn
     * stall watchdog + fast binary tail-delta catch-up so Desktop errors / server restarts are
     * never masked by a silent or half-open stream, and automatically falls back to incremental
     * delta polling while a turn is active on legacy hosts.
     */
    public fun startLiveChatStream(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        startLiveChatStreamInternal(
            cascadeId = cascadeId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            forceRestart = false,
        )
    }

    internal fun startLiveChatStreamInternal(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        forceRestart: Boolean = false,
    ) {
        if (isVerificationMode ||
            cascadeId.isBlank() ||
            isOptimisticLocalDraftId(cascadeId)
        ) return
        val effectiveCloudHint = isCloud || cascadeId in knownCloudCascadeIds.value
        if (effectiveCloudHint) {
            knownCloudCascadeIds.update { it + cascadeId }
        }
        if (!forceRestart &&
            liveChatStreamCascadeId == cascadeId &&
            liveChatStreamJob?.isActive == true &&
            (liveChatStreamIsCloud || !effectiveCloudHint)
        ) return
        stopLiveChatStream()

        liveChatStreamCascadeId = cascadeId
        liveChatStreamIsCloud = effectiveCloudHint
        liveChatStreamInstanceUuidOverride = instanceUuidOverride
        suspendedLiveChatTarget = null
        liveChatStreamJob = scope.launch {
            var lastPersistedSteps: List<CascadeStep>? = null
            try {
                preemptNonTargetPreloads(keepCascadeId = cascadeId)
                var consecutiveStreamFailures = 0
                var lastPersistedCount = chatStore.state.value.stepsByCascadeId[cascadeId]?.size ?: 0
                var lastPersistMs = currentTimeMillis()

                while (isActive) {
                    val conn = connectionStore.state.value
                    val client = connectionStore.activeClient()
                    val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                    val resolvedIsCloud = effectiveCloudHint ||
                        cascadeId in knownCloudCascadeIds.value ||
                        (summary != null && isSummaryCloud(summary))
                    val canRunDirectCloudStream = resolvedIsCloud &&
                        client?.canUseDirectOnePlatformCloud() == true
                    val rawTargetUuid = instanceUuidOverride ?: summary?.originInstanceUuid
                    val targetUuid = resolveLiveRelayTargetUuid(
                        rawUuid = rawTargetUuid,
                        hintHostName = summary?.originHostName,
                        conn = conn,
                    )
                    val canRunPeerRelayStream = !resolvedIsCloud &&
                        conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                        targetUuid != null &&
                        conn.availableRelayInstances.any { it.uuid == targetUuid && it.status.isReachable }
                    if (client == null ||
                        (!conn.isConnected && !canRunDirectCloudStream && !canRunPeerRelayStream) ||
                        conn.isNetworkingSuspended ||
                        !conn.isDeviceNetworkReachable
                    ) {
                        delay(1_000L)
                        continue
                    }

                    if (!resolvedIsCloud && summary != null && !isSummaryHostReachable(summary, conn)) {
                        delay(2_000L)
                        continue
                    }

                    val channel = conn.activeHost?.channel ?: RemoteConnectionChannel.DIRECT_HOST
                    val isRelay = channel == RemoteConnectionChannel.CLOUD_RELAY
                    val isLowPower = powerStateProvider.isLowPowerModeEnabled
                    val profile = client.capabilityProfile(targetUuid)
                    val canUseAgentStateStream = !profile.isMethodKnownUnsupported("StreamAgentStateUpdates") &&
                        consecutiveStreamFailures < 3

                    if (canUseAgentStateStream) {
                        var streamUnsupported = false
                        val monitor = LiveStreamAttemptMonitor(attemptStartedMs = currentTimeMillis())
                        val activeStallPollMs = liveStreamActiveStallPollMsOverride ?: run {
                            val base = if (isRelay) 3_500L else 2_500L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        val idleCatchUpPollMs = liveStreamIdleCatchUpPollMsOverride ?: run {
                            val base = if (isRelay) 20_000L else 12_000L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        val initialFrameTimeoutMs = liveStreamInitialFrameTimeoutMsOverride ?: run {
                            val base = if (isRelay) 12_000L else 8_000L
                            if (isLowPower) (base * 3L) / 2L else base
                        }
                        try {
                            val seedSteps = chatStore.confirmedServerSteps(cascadeId)
                            coroutineScope {
                                val streamCollectorJob = launch {
                                    client.streamAgentStateUpdates(
                                        cascadeId = cascadeId,
                                        isCloud = resolvedIsCloud,
                                        instanceUuidOverride = targetUuid,
                                        initialSteps = seedSteps,
                                    ).collect { update ->
                                        val nowMs = currentTimeMillis()
                                        monitor.receivedAnyFrame = true
                                        consecutiveStreamFailures = 0
                                        lastBackendActivityAtMs = nowMs
                                        val prevSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                        val prevSubagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
                                        val prevSummary = conversationSyncStore.state.value.summaries
                                            .firstOrNull { it.cascadeId == cascadeId }
                                        val prevSummaryStatus = prevSummary?.status
                                        val prevSummaryStepCount = prevSummary?.stepCount ?: 0
                                        if (update.steps.isNotEmpty()) {
                                            chatStore.applyLiveSteps(
                                                cascadeId = cascadeId,
                                                steps = update.steps,
                                                totalLengthHint = update.totalLength,
                                                isSnapshotComplete = update.isSnapshotComplete,
                                            )
                                        }
                                        if (update.hasWaitingStepsUpdate) {
                                            chatStore.applySubagentWaitingSteps(
                                                cascadeId = cascadeId,
                                                waitingSteps = update.pendingWaitingSteps,
                                            )
                                        }
                                        val effectiveSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                            .ifEmpty { update.steps }
                                        val currentSubagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
                                        val waitingChanged = currentSubagentWaitings != prevSubagentWaitings
                                        val stepsChanged = effectiveSteps.isNotEmpty() && effectiveSteps != prevSteps
                                        val stillRunningAfterFrame = reconcileLiveRunStatusAndOptimisticWindow(
                                            cascadeId = cascadeId,
                                            steps = effectiveSteps,
                                            runStatus = update.runStatus,
                                            pendingWaitingSteps = currentSubagentWaitings,
                                            hasWaitingStepsUpdate = update.hasWaitingStepsUpdate,
                                        )
                                        if (stepsChanged || waitingChanged || !stillRunningAfterFrame) {
                                            monitor.lastMeaningfulUpdateMs = nowMs
                                        }
                                        val emittedUpdate = if (effectiveSteps.isNotEmpty() && effectiveSteps != update.steps) {
                                            update.copy(
                                                steps = effectiveSteps,
                                                totalLength = maxOf(update.totalLength ?: 0, effectiveSteps.size),
                                                isSnapshotComplete = update.isSnapshotComplete && !chatStore.hasPendingOptimisticUserTurn(cascadeId),
                                                pendingWaitingSteps = currentSubagentWaitings,
                                            )
                                        } else if (update.pendingWaitingSteps != currentSubagentWaitings) {
                                            update.copy(pendingWaitingSteps = currentSubagentWaitings)
                                        } else {
                                            update
                                        }
                                        val nextSummary = conversationSyncStore.state.value.summaries
                                            .firstOrNull { it.cascadeId == cascadeId }
                                        val statusChanged = nextSummary?.status != prevSummaryStatus
                                        val totalAdvanced = (emittedUpdate.totalLength ?: 0) > maxOf(prevSteps.size, prevSummaryStepCount)
                                        if (stepsChanged || waitingChanged || statusChanged || totalAdvanced || update.isSnapshotComplete) {
                                            _liveChatUpdates.tryEmit(emittedUpdate)
                                        }

                                        if (effectiveSteps.isNotEmpty() &&
                                            ((emittedUpdate.isSnapshotComplete && !stillRunningAfterFrame) ||
                                                lastPersistedSteps == null ||
                                                effectiveSteps.size != lastPersistedCount ||
                                                (nowMs - lastPersistMs) >= 2_500L)
                                        ) {
                                            lastPersistedSteps = effectiveSteps
                                            lastPersistedCount = effectiveSteps.size
                                            lastPersistMs = nowMs
                                            val updatedSummary = conversationSyncStore.state.value.summaries
                                                .firstOrNull { it.cascadeId == cascadeId }
                                            runCatching {
                                                chatStore.persistLiveStepsSnapshot(
                                                    cascadeId = cascadeId,
                                                    steps = effectiveSteps,
                                                    summaryUpdatedAtEpochMs = updatedSummary?.updatedAtEpochMs ?: nowMs,
                                                )
                                            }
                                        }

                                        // Reactive gap catch-up: if the stream reports a higher totalLength than delivered
                                        // OR flips runStatus to terminal (IDLE/ERROR/CANCELLED) while the latest turn still
                                        // has no reply or error step, immediately pull the missing tail steps.
                                        val reportedTotalLength = update.totalLength
                                        val hasStepGap = reportedTotalLength != null && reportedTotalLength > effectiveSteps.size
                                        val terminalRunWithoutOutcome = isTerminalRunStatusString(update.runStatus) &&
                                            !CascadeStep.hasTerminalTurnOutcome(effectiveSteps) &&
                                            effectiveSteps.any { it.type == CortexStepType.USER_INPUT }
                                        if ((hasStepGap || terminalRunWithoutOutcome) &&
                                            (nowMs - monitor.lastGapCatchUpMs) >= 1_000L
                                        ) {
                                            monitor.lastGapCatchUpMs = nowMs
                                            val caughtUp = runCatching {
                                                performLiveTailCatchUp(
                                                    client = client,
                                                    cascadeId = cascadeId,
                                                    isCloud = resolvedIsCloud,
                                                    targetUuid = targetUuid,
                                                    knownStepCount = maxOf(
                                                        reportedTotalLength ?: 0,
                                                        conversationSyncStore.state.value.summaries
                                                            .firstOrNull { it.cascadeId == cascadeId }?.stepCount ?: 0,
                                                    ),
                                                )
                                            }.getOrElse { err ->
                                                if (err is CancellationException) throw err
                                                if (err is AntigravityRpcError.Unauthorized) throw err
                                                null
                                            }
                                            if (!caughtUp.isNullOrEmpty() && caughtUp != effectiveSteps) {
                                                chatStore.applyLiveSteps(cascadeId, caughtUp)
                                                reconcileLiveRunStatusAndOptimisticWindow(
                                                    cascadeId = cascadeId,
                                                    steps = caughtUp,
                                                    runStatus = derivedTerminalRunStatus(caughtUp) ?: update.runStatus,
                                                )
                                                monitor.lastMeaningfulUpdateMs = currentTimeMillis()
                                                lastPersistedSteps = caughtUp
                                                lastPersistedCount = caughtUp.size
                                                lastPersistMs = monitor.lastMeaningfulUpdateMs
                                                _liveChatUpdates.tryEmit(
                                                    AgentStateLiveUpdate(
                                                        cascadeId = cascadeId,
                                                        steps = caughtUp,
                                                        totalLength = caughtUp.size,
                                                        runStatus = derivedTerminalRunStatus(caughtUp) ?: update.runStatus,
                                                        isSnapshotComplete = true,
                                                    )
                                                )
                                                runCatching { chatStore.persistLiveStepsSnapshot(cascadeId, caughtUp) }
                                            }
                                        }
                                    }
                                }

                                val watchdogJob = launch {
                                    while (isActive && streamCollectorJob.isActive) {
                                        delay(activeStallPollMs)
                                        if (!isActive || !streamCollectorJob.isActive) break
                                        val activelyRunning = isConversationActivelyRunning(cascadeId)
                                        val stallThresholdMs = if (activelyRunning) activeStallPollMs else idleCatchUpPollMs
                                        val nowMs = currentTimeMillis()
                                        if ((nowMs - monitor.lastMeaningfulUpdateMs) >= stallThresholdMs) {
                                            val beforeSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                                            val latestKnownCount = conversationSyncStore.state.value.summaries
                                                .firstOrNull { it.cascadeId == cascadeId }?.stepCount ?: 0
                                            val caughtUp = try {
                                                performLiveTailCatchUp(
                                                    client = client,
                                                    cascadeId = cascadeId,
                                                    isCloud = resolvedIsCloud,
                                                    targetUuid = targetUuid,
                                                    knownStepCount = latestKnownCount,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: AntigravityRpcError.Unauthorized) {
                                                monitor.unauthorizedError = e
                                                streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                                break
                                            } catch (_: Throwable) {
                                                null
                                            }
                                            val changed = !caughtUp.isNullOrEmpty() && caughtUp != beforeSteps
                                            val reachedTerminal = !caughtUp.isNullOrEmpty() &&
                                                CascadeStep.hasTerminalTurnOutcome(caughtUp)
                                            if (changed || (activelyRunning && reachedTerminal)) {
                                                val resolvedSteps = caughtUp!!
                                                val derivedRun = derivedTerminalRunStatus(resolvedSteps)
                                                chatStore.applyLiveSteps(cascadeId, resolvedSteps)
                                                reconcileLiveRunStatusAndOptimisticWindow(
                                                    cascadeId = cascadeId,
                                                    steps = resolvedSteps,
                                                    runStatus = derivedRun,
                                                )
                                                lastPersistedSteps = resolvedSteps
                                                lastPersistedCount = resolvedSteps.size
                                                lastPersistMs = currentTimeMillis()
                                                _liveChatUpdates.tryEmit(
                                                    AgentStateLiveUpdate(
                                                        cascadeId = cascadeId,
                                                        steps = resolvedSteps,
                                                        totalLength = resolvedSteps.size,
                                                        runStatus = derivedRun,
                                                        isSnapshotComplete = true,
                                                    )
                                                )
                                                runCatching { chatStore.persistLiveStepsSnapshot(cascadeId, resolvedSteps) }
                                                monitor.watchdogTriggeredReconnect = true
                                                monitor.watchdogRecoveredSteps = true
                                                streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                                break
                                            }
                                            monitor.lastMeaningfulUpdateMs = currentTimeMillis()
                                        }
                                        if (activelyRunning &&
                                            !monitor.receivedAnyFrame &&
                                            (currentTimeMillis() - monitor.attemptStartedMs) >= initialFrameTimeoutMs
                                        ) {
                                            monitor.watchdogTriggeredReconnect = true
                                            monitor.watchdogRecoveredSteps = false
                                            streamCollectorJob.cancel(StaleStreamReconnectCancel())
                                            break
                                        }
                                    }
                                }

                                streamCollectorJob.join()
                                watchdogJob.cancel()
                            }

                            monitor.unauthorizedError?.let { throw it }

                            // Clean EOF or watchdog reconnect: persist latest snapshot and wait briefly before reconnect if still active
                            val latestSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                            if (latestSteps.isNotEmpty() && latestSteps != lastPersistedSteps) {
                                lastPersistedSteps = latestSteps
                                lastPersistedCount = latestSteps.size
                                runCatching { chatStore.persistLiveStepsSnapshot(cascadeId, latestSteps) }
                            }
                            if (!isActive) break
                            val isStillRunning = isConversationActivelyRunning(cascadeId)
                            if (monitor.watchdogTriggeredReconnect) {
                                if (monitor.watchdogRecoveredSteps) {
                                    consecutiveStreamFailures = 0
                                    delay(if (isStillRunning) 300L else 2_000L)
                                } else {
                                    consecutiveStreamFailures += 1
                                    delay(if (isStillRunning) 500L else 2_500L)
                                }
                            } else if (monitor.receivedAnyFrame) {
                                delay(if (isStillRunning) 400L else 2_500L)
                            } else {
                                consecutiveStreamFailures += 1
                                delay(if (isStillRunning) 600L else 3_000L)
                            }
                            continue
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            break
                        } catch (e: Throwable) {
                            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                                streamUnsupported = true
                            } else if (isRelay && resolvedIsCloud && !client.shouldFallbackCloudToDesktopRelay()) {
                                // `streamAgentStateUpdates` already exhausted its 3x exponential-backoff retries.
                                consecutiveStreamFailures = 3
                            } else {
                                consecutiveStreamFailures += 1
                            }
                        }
                        if (!streamUnsupported && consecutiveStreamFailures < 3) {
                            delay(minOf(4_000L, 600L * consecutiveStreamFailures))
                            continue
                        }
                    }

                    // Legacy host or fallback path: fast incremental delta polling ONLY while actively running
                    // (or periodic fallback when summary stream is unhealthy).
                    val currentSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                    val isRunning = isConversationActivelyRunning(cascadeId)
                    val pollIntervalMs: Long? = if (isRunning) {
                        (ConnectionPowerPolicy.activeStreamingStepPollIntervalSeconds(
                            channel = channel,
                            isLowPowerMode = isLowPower,
                        ) * 1000.0).toLong()
                    } else {
                        ConnectionPowerPolicy.idleChatFallbackStepPollIntervalSeconds(
                            isStreamHealthy = conversationSyncStore.state.value.isStreamHealthy,
                            isLowPowerMode = isLowPower,
                        )?.let { (it * 1000.0).toLong() }
                    }

                    if (pollIntervalMs == null) {
                        // Idle chat with healthy summary push stream: stay quiescent until summary wakes or stream restarts
                        delay(3_000L)
                        continue
                    }

                    delay(pollIntervalMs)
                    if (!isActive) break
                    try {
                        val synced = syncStepsInternal(
                            cascadeId = cascadeId,
                            knownStepCount = currentSummary?.stepCount ?: 0,
                            isCloud = resolvedIsCloud,
                            instanceUuidOverride = targetUuid,
                            forceRefresh = isRunning,
                        )
                        if (synced.isNotEmpty()) {
                            _liveChatUpdates.tryEmit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = synced,
                                    totalLength = synced.size,
                                    runStatus = derivedTerminalRunStatus(synced),
                                    isSnapshotComplete = true,
                                )
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        break
                    } catch (_: Throwable) {
                        if (isRelay && resolvedIsCloud && !client.shouldFallbackCloudToDesktopRelay()) {
                            // `syncStepsInternal` already exhausted 3x backoff retries and surfaced `stepLoadErrorText`.
                            break
                        }
                        // Back off cleanly on transient poll errors
                        delay(1_500L)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Never propagate background live-stream exceptions across Kotlin/Native boundaries.
            } finally {
                withContext(NonCancellable) {
                    val finalSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                    if (finalSteps.isNotEmpty() && finalSteps != lastPersistedSteps) {
                        val updatedSummary = conversationSyncStore.state.value.summaries
                            .firstOrNull { it.cascadeId == cascadeId }
                        runCatching {
                            chatStore.persistLiveStepsSnapshot(
                                cascadeId = cascadeId,
                                steps = finalSteps,
                                summaryUpdatedAtEpochMs = updatedSummary?.updatedAtEpochMs ?: currentTimeMillis(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun performLiveTailCatchUp(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        isCloud: Boolean,
        targetUuid: String?,
        knownStepCount: Int,
    ): List<CascadeStep> {
        val existing = chatStore.confirmedServerSteps(cascadeId)
        val hasContiguousExisting = !isCloud &&
            existing.size >= 2 &&
            existing.first().stepIndex == 0 &&
            existing.last().stepIndex == existing.size - 1
        if (hasContiguousExisting && !client.isBinaryProtobufStepsUnsupported(targetUuid)) {
            // Anchor 2 steps back (or back to the earliest non-terminal step) so both an optimistic
            // local USER_INPUT at the tail AND any earlier async/background IN_PROGRESS step are refreshed.
            val defaultAnchor = maxOf(0, existing.size - 2)
            val earliestNonTerminal = CascadeStep.earliestNonTerminalStepIndex(existing)
            val anchorIndex = if (earliestNonTerminal in 0 until defaultAnchor) {
                earliestNonTerminal
            } else {
                defaultAnchor
            }
            val delta = try {
                client.fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = anchorIndex,
                    endIndex = maxOf(knownStepCount, existing.size + 16),
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            if (delta.isNotEmpty()) {
                val firstDelta = delta.first()
                val looksLikeFullUnfiltered = anchorIndex > 0 &&
                    delta.size >= existing.size &&
                    isWatchdogStepAnchorMatch(existing[0], firstDelta) &&
                    (!isWatchdogStepAnchorMatch(existing[anchorIndex], firstDelta) || delta.size > existing.size)
                if (looksLikeFullUnfiltered) {
                    return delta.mapIndexed { idx, step ->
                        if (step.stepIndex == idx) step else step.copy(stepIndex = idx)
                    }
                }
                val chronologyRegressed = delta.size >= 2 &&
                    anchorIndex > 0 &&
                    existing[anchorIndex - 1].createdAtEpochMs > 1_000_000_000_000L &&
                    delta[1].createdAtEpochMs > 1_000_000_000_000L &&
                    delta[1].createdAtEpochMs + 60_000L < existing[anchorIndex - 1].createdAtEpochMs
                if (!chronologyRegressed && isWatchdogStepAnchorMatch(existing[anchorIndex], firstDelta)) {
                    return CascadeStep.canonicalizeSteps(
                        ArrayList<CascadeStep>(anchorIndex + delta.size).apply {
                            addAll(existing.subList(0, anchorIndex))
                            addAll(delta)
                        }
                    )
                }
            }
        }
        return syncStepsInternal(
            cascadeId = cascadeId,
            knownStepCount = knownStepCount,
            isCloud = isCloud,
            instanceUuidOverride = targetUuid,
            forceRefresh = true,
        )
    }

    private fun isWatchdogStepAnchorMatch(cached: CascadeStep, remote: CascadeStep): Boolean {
        val typeMatches = cached.type == remote.type ||
            (cached.isGenericToolStep && remote.isGenericToolStep) ||
            (cached.type == CortexStepType.UNSPECIFIED && cached.rawTypeName != null && cached.rawTypeName == remote.rawTypeName)
        if (!typeMatches) return false
        if (cached.createdAtEpochMs > 1_000L && remote.createdAtEpochMs > 1_000L) {
            return kotlin.math.abs(cached.createdAtEpochMs - remote.createdAtEpochMs) <= 2_000L
        }
        return when (cached.type) {
            CortexStepType.USER_INPUT -> !cached.userInput.isNullOrBlank() && cached.userInput == remote.userInput
            CortexStepType.VIEW_FILE, CortexStepType.LIST_DIRECTORY, CortexStepType.VIEW_CONTENT_CHUNK ->
                !cached.viewFile?.fileUri.isNullOrBlank() && cached.viewFile?.fileUri == remote.viewFile?.fileUri
            CortexStepType.CODE_ACTION ->
                !cached.codeAction?.targetFileUri.isNullOrBlank() && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
            CortexStepType.RUN_COMMAND ->
                !cached.runCommand?.commandLine.isNullOrBlank() && cached.runCommand?.commandLine == remote.runCommand?.commandLine
            CortexStepType.SEARCH ->
                !cached.search?.query.isNullOrBlank() && cached.search?.query == remote.search?.query
            CortexStepType.TASK_BOUNDARY ->
                !cached.taskBoundary?.taskName.isNullOrBlank() && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
            CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER -> {
                val cachedResp = cached.plannerResponse?.response.orEmpty()
                val remoteResp = remote.plannerResponse?.response.orEmpty()
                if (cachedResp.isNotEmpty()) {
                    remoteResp.startsWith(cachedResp.take(24))
                } else {
                    val cachedThinking = cached.plannerResponse?.thinking.orEmpty()
                    val remoteThinking = remote.plannerResponse?.thinking.orEmpty()
                    cachedThinking.isNotEmpty() && remoteThinking.startsWith(cachedThinking.take(24))
                }
            }
            else -> {
                val cachedSummary = cached.fallbackSummary?.trim().orEmpty()
                val remoteSummary = remote.fallbackSummary?.trim().orEmpty()
                cachedSummary.isNotEmpty() && cachedSummary == remoteSummary
            }
        }
    }

    private fun isTerminalRunStatusString(runStatus: String?): Boolean {
        val upper = runStatus?.uppercase().orEmpty()
        if (upper.isEmpty()) return false
        return upper.contains("IDLE") ||
            upper.contains("DONE") ||
            upper.contains("COMPLETED") ||
            upper.contains("ERROR") ||
            upper.contains("FAIL") ||
            upper.contains("CANCEL")
    }

    private fun derivedTerminalRunStatus(steps: List<CascadeStep>): String? =
        when (CascadeStep.latestTurnTerminalStatus(steps)) {
            CortexStepStatus.ERROR -> "CASCADE_RUN_STATUS_ERROR"
            CortexStepStatus.CANCELLED -> "CASCADE_RUN_STATUS_CANCELLED"
            CortexStepStatus.DONE -> "CASCADE_RUN_STATUS_IDLE"
            else -> null
        }

    private fun reconcileLiveRunStatusAndOptimisticWindow(
        cascadeId: String,
        steps: List<CascadeStep>,
        runStatus: String? = null,
        totalLengthHint: Int? = null,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
        pendingWaitingSteps: List<CascadeStep> = emptyList(),
        hasWaitingStepsUpdate: Boolean = false,
    ): Boolean {
        val withinOptimistic = (optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L) > currentTimeMillis()
        val isRunning = conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cascadeId,
            steps = steps,
            runStatus = runStatus,
            totalLengthHint = totalLengthHint,
            isCloudHint = isCloudHint,
            defaultProjectSlug = defaultProjectSlug,
            defaultWorkspaceUri = defaultWorkspaceUri,
            withinOptimisticSendWindow = withinOptimistic,
            pendingWaitingSteps = pendingWaitingSteps,
            hasWaitingStepsUpdate = hasWaitingStepsUpdate,
        )
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
        val hasWaiting = turnTail.any { it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED } ||
            pendingWaitingSteps.any { it.isWaitingForUser }
        if (!isRunning || hasWaiting || CascadeStep.hasTerminalTurnOutcome(steps)) {
            optimisticSendActiveUntilMsByCascadeId.update { it - cascadeId }
        }
        return isRunning
    }

    public val activeLiveChatStreamCascadeId: String?
        get() = if (liveChatStreamJob?.isActive == true) liveChatStreamCascadeId else null

    public fun stopLiveChatStream() {
        liveChatStreamJob?.cancel()
        liveChatStreamJob = null
        liveChatStreamCascadeId = null
        liveChatStreamIsCloud = false
        liveChatStreamInstanceUuidOverride = null
        suspendedLiveChatTarget = null
    }

    internal suspend fun stopAndJoinLiveChatStream() {
        val activeJob = liveChatStreamJob
        stopLiveChatStream()
        activeJob?.cancelAndJoin()
    }

    private fun hasTerminalTurnOutcomeAfterLastUser(steps: List<CascadeStep>): Boolean =
        CascadeStep.hasTerminalTurnOutcome(steps)

    private fun isConversationActivelyRunning(cascadeId: String): Boolean {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            return false
        }
        if (summary?.status == CortexStepStatus.ERROR ||
            summary?.status == CortexStepStatus.CANCELLED ||
            summary?.status == CortexStepStatus.WAITING ||
            summary?.status == CortexStepStatus.BLOCKED
        ) {
            return false
        }
        val nowMs = currentTimeMillis()
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        val withinOptimistic = optimisticUntil > nowMs &&
            steps.none { it.isQueuedInOutbox } &&
            !chatStore.state.value.lastFailedSendByCascadeId.containsKey(cascadeId)
        val summarySettledIdle = summary?.status == CortexStepStatus.DONE ||
            summary?.status == CortexStepStatus.UNSPECIFIED
        val hasActiveTrailing = if (summarySettledIdle && !withinOptimistic) {
            CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = nowMs)
        } else {
            CascadeStep.hasActiveTrailingStep(steps)
        }
        if (hasActiveTrailing) {
            return true
        }
        if (hasTerminalTurnOutcomeAfterLastUser(steps)) {
            return false
        }
        if (summary?.status == CortexStepStatus.IN_PROGRESS) {
            return true
        }
        if (summary?.status == CortexStepStatus.PENDING && steps.none { it.isQueuedInOutbox }) {
            return true
        }
        return withinOptimistic
    }

    public fun isUnsentLocalNewConversation(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return true
        if (!chatStore.isUnsentLocalNewConversation(cascadeId)) return false
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        if (optimisticUntil > currentTimeMillis()) return false
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        if (summary != null && (
                summary.stepCount > 0 ||
                    summary.status == CortexStepStatus.IN_PROGRESS ||
                    summary.status == CortexStepStatus.PENDING ||
                    summary.status == CortexStepStatus.ERROR
                )
        ) {
            return false
        }
        return true
    }

    private suspend fun syncStepsInternal(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        forceRefresh: Boolean,
        showLatestSyncIndicator: Boolean = false,
    ): List<CascadeStep> {
        chatStore.setActiveCascade(cascadeId, markSyncingLatest = showLatestSyncIndicator)
        if (cascadeId.isBlank() || isOptimisticLocalDraftId(cascadeId)) {
            chatStore.clearLoadingState(cascadeId)
            return chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        }
        val client = connectionStore.activeClient()
        if (client == null) {
            val conn = connectionStore.state.value
            val cached = chatStore.loadCachedSteps(cascadeId)
            if (cached.isNotEmpty()) {
                conversationSyncStore.applyHydratedStepsMetadata(
                    host = conn.activeHost,
                    cascadeId = cascadeId,
                    steps = cached,
                    persist = false,
                )
                val stillConnectingForUnanswered = conn.isConnecting &&
                    CascadeStep.hasUnansweredLatestUserTurn(cached)
                chatStore.setLoadingSteps(cascadeId, stillConnectingForUnanswered)
                if (!conn.isConnecting) {
                    chatStore.setSyncingLatestSteps(cascadeId, false)
                }
                return cached
            }
            if (conn.isConnecting) {
                chatStore.setLoadingSteps(cascadeId, true)
                return emptyList()
            }
            if (conn.hasPairedBackend) {
                val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
                val isBrandNewEmpty = cascadeId.startsWith("cascade-new-") ||
                    (summary != null && summary.stepCount == 0 && summary.needsTitleHydration)
                if (!isBrandNewEmpty) {
                    val offlineMsg = when {
                        !conn.isDeviceNetworkReachable ->
                            "No internet connection and this conversation has not been cached on this device yet."
                        isCloud ->
                            "All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."
                        else -> {
                            val hostLabel = summary?.originHostName ?: conn.activeHost?.hostname ?: "Antigravity Desktop"
                            "$hostLabel is currently offline and this conversation has not been cached on this device yet."
                        }
                    }
                    chatStore.clearLoadingState(cascadeId)
                    chatStore.setStepLoadError(offlineMsg)
                    throw AntigravityRpcError.HttpError(503, offlineMsg)
                }
            }
            chatStore.clearLoadingState(cascadeId)
            return emptyList()
        }
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedCloud = isCloud || isSummaryCloudRuntime(cascadeId, summary)
        if (!resolvedCloud && summary != null) {
            var connNow = connectionStore.state.value
            if (connNow.hasPairedBackend && !isSummaryHostReachable(summary, connNow)) {
                val cached = chatStore.loadCachedSteps(cascadeId)
                if (cached.isNotEmpty() && !forceRefresh) {
                    conversationSyncStore.applyHydratedStepsMetadata(
                        host = connNow.activeHost,
                        cascadeId = cascadeId,
                        steps = cached,
                        persist = false,
                    )
                    chatStore.clearLoadingState(cascadeId)
                    chatStore.clearStepLoadError()
                    return cached
                }
                // Before short-circuiting a locally cached "offline" peer Mac on Cloud Relay,
                // run a lightweight `ListInstances` probe (throttled when automatic, immediate on explicit retry)
                // so a recently woken/reconnected Mac heals seamlessly instead of staying trapped offline.
                if (client.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    connNow.isDeviceNetworkReachable &&
                    !isVerificationMode
                ) {
                    runCatching {
                        refreshAvailableRelayHostsIfStale(
                            minIntervalMs = if (forceRefresh) 0L else OFFLINE_HOST_RECHECK_MIN_INTERVAL_MS,
                            verifyEndToEnd = false,
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                    }
                    connNow = connectionStore.state.value
                }
                if (!isSummaryHostReachable(summary, connNow)) {
                    if (cached.isNotEmpty()) {
                        conversationSyncStore.applyHydratedStepsMetadata(
                            host = connNow.activeHost,
                            cascadeId = cascadeId,
                            steps = cached,
                            persist = false,
                        )
                        chatStore.clearLoadingState(cascadeId)
                        chatStore.clearStepLoadError()
                        return cached
                    }
                    val isBrandNewEmpty = cascadeId.startsWith("cascade-new-") ||
                        (summary.stepCount == 0 && summary.needsTitleHydration)
                    if (!isBrandNewEmpty) {
                        val offlineMsg = if (!connNow.isDeviceNetworkReachable) {
                            "No internet connection and this conversation has not been cached on this device yet."
                        } else {
                            val hostLabel = summary.originHostName?.takeIf { it.isNotBlank() }
                                ?: connNow.activeHost?.hostname
                                ?: "Antigravity Desktop"
                            "$hostLabel is currently offline and this conversation has not been cached on this device yet."
                        }
                        chatStore.clearLoadingState(cascadeId)
                        chatStore.setStepLoadError(offlineMsg)
                        throw AntigravityRpcError.HttpError(503, offlineMsg)
                    }
                    chatStore.clearLoadingState(cascadeId)
                    return emptyList()
                }
            }
        }
        if (resolvedCloud) {
            knownCloudCascadeIds.update {
                it + cascadeId + AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            }
            if (client.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                client.seedRelayState(cloudConversationIds = listOf(cascadeId))
            }
        }
        val allProjects = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val selectedProjId = workspaceStore.state.value.selectedProjectId
        val fallbackProj = if (AntigravityCloudDetector.isNoProjectSlug(selectedProjId)) {
            null
        } else {
            allProjects.firstOrNull { !it.isNoProject && (it.id == selectedProjId || it.name == selectedProjId) }
                ?: allProjects.firstOrNull { !it.isNoProject && (it.runtime == ProjectRuntimeTarget.CLOUD) == resolvedCloud }
        }
        val fallbackProjectSlug = summary?.projectSlug ?: fallbackProj?.id.orEmpty()
        val fallbackWorkspaceUri = summary?.workspaceUri ?: fallbackProj?.workspaceUri.orEmpty()

        val resolvedTargetUuid = if (resolvedCloud) {
            instanceUuidOverride
        } else {
            resolveLiveRelayTargetUuid(
                rawUuid = instanceUuidOverride ?: summary?.originInstanceUuid,
                hintHostName = summary?.originHostName,
                conn = connectionStore.state.value,
            )
        }
        val effectiveKnownCount = maxOf(knownStepCount, summary?.stepCount ?: 0)
        val shouldPreemptTargetPreload = resolvedCloud || effectiveKnownCount >= 50
        activeForegroundSyncCount.update { it + 1 }
        return try {
            val preemptedTarget = preemptNonTargetPreloads(
                keepCascadeId = if (shouldPreemptTargetPreload) null else cascadeId,
                targetCascadeId = cascadeId,
            )
            var latestPageRunStatus: String? = null
            var latestPageTotalLength: Int? = null
            var lastEmittedPartialSteps: List<CascadeStep>? = null
            val steps = chatStore.syncSteps(
                client = client,
                cascadeId = cascadeId,
                knownStepCount = effectiveKnownCount,
                isCloud = resolvedCloud,
                instanceUuidOverride = resolvedTargetUuid,
                summaryStatus = summary?.status,
                summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
                forceRefresh = forceRefresh || preemptedTarget,
                showLatestSyncIndicator = showLatestSyncIndicator,
                onPartialSteps = { partial ->
                    if (partial.isNotEmpty() && partial != lastEmittedPartialSteps) {
                        lastEmittedPartialSteps = partial
                        val effectiveRun = derivedTerminalRunStatus(partial) ?: latestPageRunStatus
                        val effectiveTotal = maxOf(effectiveKnownCount, maxOf(partial.size, latestPageTotalLength ?: 0))
                        reconcileLiveRunStatusAndOptimisticWindow(
                            cascadeId = cascadeId,
                            steps = partial,
                            runStatus = effectiveRun,
                            totalLengthHint = effectiveTotal,
                            isCloudHint = resolvedCloud,
                            defaultProjectSlug = fallbackProjectSlug,
                            defaultWorkspaceUri = fallbackWorkspaceUri,
                        )
                        _liveChatUpdates.tryEmit(
                            AgentStateLiveUpdate(
                                cascadeId = cascadeId,
                                steps = partial,
                                totalLength = effectiveTotal,
                                runStatus = effectiveRun,
                                isSnapshotComplete = false,
                            )
                        )
                    }
                },
                onPartialStatus = { pageStatus, pageTotal ->
                    latestPageTotalLength = pageTotal ?: latestPageTotalLength
                    val mappedRun = when (pageStatus) {
                        CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> "CASCADE_RUN_STATUS_RUNNING"
                        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> "CASCADE_RUN_STATUS_WAITING"
                        CortexStepStatus.CANCELLED -> "CASCADE_RUN_STATUS_CANCELLED"
                        CortexStepStatus.ERROR -> "CASCADE_RUN_STATUS_ERROR"
                        CortexStepStatus.DONE -> "CASCADE_RUN_STATUS_IDLE"
                        else -> null
                    }
                    if (mappedRun != null) {
                        latestPageRunStatus = mappedRun
                    }
                    if (mappedRun != null || pageTotal != null) {
                        val existingPartial = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
                        reconcileLiveRunStatusAndOptimisticWindow(
                            cascadeId = cascadeId,
                            steps = existingPartial,
                            runStatus = mappedRun,
                            totalLengthHint = pageTotal,
                            isCloudHint = resolvedCloud,
                            defaultProjectSlug = fallbackProjectSlug,
                            defaultWorkspaceUri = fallbackWorkspaceUri,
                        )
                        if (mappedRun != null) {
                            _liveChatUpdates.tryEmit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = existingPartial,
                                    totalLength = maxOf(effectiveKnownCount, maxOf(existingPartial.size, pageTotal ?: 0)),
                                    runStatus = mappedRun,
                                    isSnapshotComplete = false,
                                )
                            )
                        }
                    }
                },
            )
            lastBackendActivityAtMs = currentTimeMillis()
            if (steps.isNotEmpty() || latestPageRunStatus != null) {
                reconcileLiveRunStatusAndOptimisticWindow(
                    cascadeId = cascadeId,
                    steps = steps,
                    runStatus = derivedTerminalRunStatus(steps) ?: latestPageRunStatus,
                    totalLengthHint = latestPageTotalLength,
                    isCloudHint = resolvedCloud,
                    defaultProjectSlug = fallbackProjectSlug,
                    defaultWorkspaceUri = fallbackWorkspaceUri,
                )
            }
            conversationSyncStore.applyHydratedStepsMetadata(
                host = connectionStore.state.value.activeHost,
                cascadeId = cascadeId,
                steps = steps,
                persist = true,
                isCloudHint = resolvedCloud,
                defaultProjectSlug = fallbackProjectSlug,
                defaultWorkspaceUri = fallbackWorkspaceUri,
            )
            steps
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is AntigravityRpcError.Unauthorized &&
                connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
            ) {
                connectionStore.markAllChannelHostsOffline(error = e)
            } else if (!isCloud) {
                val targetUuid = instanceUuidOverride ?: summary?.originInstanceUuid
                if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                    if (!targetUuid.isNullOrBlank()) {
                        client.markRelayInstancesDisconnected(setOf(targetUuid))
                    }
                    connectionStore.markInstanceOffline(
                        instanceUuid = targetUuid,
                        errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                    )
                } else if (connectionStore.state.value.activeHost?.channel == RemoteConnectionChannel.DIRECT_HOST &&
                    ConnectionDomainStore.isBackendOfflineError(e)
                ) {
                    connectionStore.markAllChannelHostsOffline(error = e)
                }
            }
            throw e
        } finally {
            activeForegroundSyncCount.update { (it - 1).coerceAtLeast(0) }
        }
    }

    /**
     * Background-safe step preloader exported to both Android and iOS (SKIE).
     * Never mutates `activeCascadeId`, `isLoadingSteps`, or `stepLoadErrorText`.
     */
    @Throws(Throwable::class)
    public suspend fun preloadSteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        requireRemoteRefresh: Boolean = false,
    ): List<CascadeStep> = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: return@withContext chatStore.loadCachedSteps(cascadeId)
        val steps = chatStore.preloadSteps(
            client = client,
            cascadeId = cascadeId,
            knownStepCount = knownStepCount,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            requireRemoteRefresh = requireRemoteRefresh,
        )
        conversationSyncStore.applyHydratedStepsMetadata(
            host = connectionStore.state.value.activeHost,
            cascadeId = cascadeId,
            steps = steps,
            persist = autoPreloadConversations,
        )
        steps
    }

    /**
     * Aligned 1:1 with Antigravity Web Remote Control: sidebar, search, and chat header titles
     * never render a per-row `"Loading..."` spinner when a summary lacks a server title.
     * Untitled server conversations immediately display `"Untitled conversation"` and upgrade
     * silently whenever a summary push, foreground open, or background preload resolves a title.
     */
    public fun isSummaryTitleLoading(summary: CascadeSummary): Boolean = false

    /**
     * Returns the user-facing display title for [summary], replacing placeholder `"New Conversation"`
     * on unloaded server conversations immediately with `"Untitled conversation"` (matching
     * Antigravity Web) while preserving `"New Conversation"` for unsent local drafts.
     */
    public fun displayTitleForSummary(summary: CascadeSummary): String {
        if (summary.cascadeId.startsWith("cascade-new-")) {
            return summary.title.ifBlank { CascadeSummaryTitleResolver.PLACEHOLDER_TITLE }
        }
        if (summary.needsTitleHydration) {
            return CascadeSummaryTitleResolver.UNTITLED_FALLBACK
        }
        return summary.title
    }

    /**
     * Enqueues a visible conversation at the front of the background preload queue so scrolling
     * through long project lists silently hydrates titles and caches lightweight steps.
     */
    public fun prioritizeConversationPreload(cascadeId: String) {
        if (!autoPreloadConversations || isVerificationMode || cascadeId.isBlank()) return
        if (cascadeId.startsWith("cascade-new-")) return
        val conn = connectionStore.state.value
        val sync = conversationSyncStore.state.value
        val summary = sync.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return
        if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            if (isSummaryCloud(summary) || !isSummaryHostReachable(summary, conn)) return
            if (summary.stepCount > MAX_CLOUD_RELAY_PRELOAD_STEP_COUNT) return
            val canWarmRelayLocalSteps = !powerStateProvider.isLowPowerModeEnabled &&
                !conn.isNetworkExpensiveOrConstrained
            val activeUuid = conn.activeHost?.instanceId
            val isActiveHostLocal = summary.originInstanceUuid == null || summary.originInstanceUuid == activeUuid
            if (!canWarmRelayLocalSteps && (!summary.needsTitleHydration || !isActiveHostLocal)) return
        }
        val hasCachedSteps = !chatStore.state.value.stepsByCascadeId[cascadeId].isNullOrEmpty()
        if ((!summary.needsTitleHydration || cascadeId in sync.settledEmptyTitleCascadeIds) && hasCachedSteps) return
        scheduleConversationPreload(priorityCascadeIds = listOf(cascadeId))
    }

    /**
     * Schedules bounded-concurrency background preloading of unhydrated conversation titles and
     * top recent lightweight conversations' steps so both sidebar titles and offline history
     * browsing work cleanly without head-of-line blocking Cloud Relay on giant trajectories.
     */
    public fun scheduleConversationPreload(priorityCascadeIds: List<String> = emptyList()) {
        if (!autoPreloadConversations || isVerificationMode) return
        val conn = connectionStore.state.value
        if (!conn.isConnected || conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return

        val isCloudRelay = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        val activeHostUuid = conn.activeHost?.instanceId
        val canWarmRelayLocalSteps = !powerStateProvider.isLowPowerModeEnabled &&
            !conn.isNetworkExpensiveOrConstrained
        val maxHydrateCount = if (isCloudRelay) 4 else MAX_BACKGROUND_HYDRATE_COUNT
        val maxRecentCount = when {
            !isCloudRelay -> MAX_RECENT_STEP_PRELOAD_COUNT
            canWarmRelayLocalSteps -> MAX_CLOUD_RELAY_RECENT_STEP_PRELOAD_COUNT
            else -> 0
        }
        val collapsedIds = workspaceStore.state.value.collapsedProjectIds
        val sync = conversationSyncStore.state.value
        val existingStepsById = chatStore.state.value.stepsByCascadeId
        fun isRelayPreloadEligible(s: CascadeSummary): Boolean {
            if (!isCloudRelay) return true
            // Never open speculative background Cloud streams (`StreamAgentStateUpdates`): Cloud
            // conversations hydrate directly via 1-hop `aicode.clients6.google.com/GetConversation`
            // even when all paired Desktop Macs are offline.
            if (isSummaryCloud(s) || !isSummaryHostReachable(s, conn)) return false
            // Never block the single-concurrency Cloud Relay worker with oversized trajectories
            // (e.g. 500+ steps); oversized histories load via tail-first fast-paint when opened.
            if (s.stepCount > MAX_CLOUD_RELAY_PRELOAD_STEP_COUNT) return false
            if (canWarmRelayLocalSteps) return true
            if (!s.needsTitleHydration) return false
            return s.originInstanceUuid == null || s.originInstanceUuid == activeHostUuid
        }

        val candidates = buildList {
            val seen = mutableSetOf<String>()
            fun addIfEligible(id: String) {
                if (id.isNotBlank() && !id.startsWith("cascade-new-") && seen.add(id)) {
                    if (isCloudRelay) {
                        val summary = sync.summaries.firstOrNull { it.cascadeId == id } ?: return
                        if (!isRelayPreloadEligible(summary)) return
                    }
                    add(id)
                }
            }
            for (cid in priorityCascadeIds) addIfEligible(cid)
            // 1. Prioritize lightweight unresolved-title conversations in expanded projects BEFORE
            //    bulk offline step warming so small untitled chats never wait behind large histories.
            val unresolvedExpanded = sync.summaries.filter { s ->
                !s.isArchived && s.needsTitleHydration &&
                    s.cascadeId !in sync.settledEmptyTitleCascadeIds &&
                    s.projectSlug !in collapsedIds &&
                    isSummaryHostReachable(s, conn) &&
                    isRelayPreloadEligible(s)
            }
            for (s in unresolvedExpanded.take(maxHydrateCount)) {
                addIfEligible(s.cascadeId)
            }
            // 2. Warm recent local Desktop conversations on Direct LAN and on Cloud Relay (Wi-Fi + normal power)
            //    so recent histories remain readable offline if the paired Mac sleeps or disconnects later.
            if (maxRecentCount > 0) {
                val recentExpanded = sync.summaries.filter { s ->
                    !s.isArchived &&
                        s.projectSlug !in collapsedIds &&
                        existingStepsById[s.cascadeId].isNullOrEmpty() &&
                        isSummaryHostReachable(s, conn) &&
                        isRelayPreloadEligible(s)
                }.sortedByDescending { it.updatedAtEpochMs }
                for (s in recentExpanded.take(maxRecentCount)) {
                    addIfEligible(s.cascadeId)
                }
                if (isCloudRelay && recentExpanded.size < maxRecentCount) {
                    val remaining = maxRecentCount - recentExpanded.size
                    val recentCollapsed = sync.summaries.filter { s ->
                        !s.isArchived &&
                            s.projectSlug in collapsedIds &&
                            existingStepsById[s.cascadeId].isNullOrEmpty() &&
                            isSummaryHostReachable(s, conn) &&
                            isRelayPreloadEligible(s)
                    }.sortedByDescending { it.updatedAtEpochMs }
                    for (s in recentCollapsed.take(remaining)) {
                        addIfEligible(s.cascadeId)
                    }
                }
            }
            // 3. Lastly hydrate unresolved-title conversations in collapsed projects (Direct LAN only)
            if (!isCloudRelay) {
                val unresolvedCollapsed = sync.summaries.filter { s ->
                    !s.isArchived && s.needsTitleHydration &&
                        s.cascadeId !in sync.settledEmptyTitleCascadeIds &&
                        s.projectSlug in collapsedIds &&
                        isSummaryHostReachable(s, conn)
                }
                for (s in unresolvedCollapsed.take(maxHydrateCount)) {
                    addIfEligible(s.cascadeId)
                }
            }
        }
        if (candidates.isEmpty()) return

        scope.launch {
            try {
                preloadMutex.withLock {
                    // Re-insert explicit priorities at the front of the queue
                    for (cid in priorityCascadeIds.asReversed()) {
                        if (cid in candidates) {
                            preloadQueue.remove(cid)
                            preloadQueue.addFirst(cid)
                        }
                    }
                    for (cid in candidates) {
                        if (cid !in preloadQueue) {
                            preloadQueue.addLast(cid)
                        }
                    }
                    if (preloadWorkerJob?.isActive == true) return@withLock
                    preloadWorkerJob = scope.launch {
                        try {
                            runPreloadWorkers()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Never allow background preloader failures to crash the app.
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort scheduling
            }
        }
    }

    private fun stopConversationPreload() {
        preloadWorkerJob?.cancel()
        preloadWorkerJob = null
        scope.launch {
            try {
                val activeJobs = preloadMutex.withLock {
                    val snapshot = activePreloadJobsByCascadeId.values.toList()
                    activePreloadJobsByCascadeId.clear()
                    snapshot
                }
                for (job in activeJobs) {
                    job.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort cleanup
            }
        }
    }

    /**
     * Immediately cancels in-flight background preload HTTP transfers for conversations other than
     * [keepCascadeId] so foreground chat opening gets 100% of relay/LAN bandwidth and Desktop CPU.
     */
    private suspend fun preemptNonTargetPreloads(
        keepCascadeId: String?,
        targetCascadeId: String? = null,
    ): Boolean {
        val jobsToCancel = preloadMutex.withLock {
            val active = activePreloadJobsByCascadeId.entries
                .filter { (cid, job) -> cid != keepCascadeId && job.isActive }
                .map { it.key to it.value }
            for ((cid, _) in active) {
                activePreloadJobsByCascadeId.remove(cid)
                preloadAttemptedAtMs.remove(cid)
                if (cid != targetCascadeId) {
                    preloadQueue.remove(cid)
                    preloadQueue.addFirst(cid)
                }
            }
            active
        }
        var cancelledTarget = false
        for ((cid, job) in jobsToCancel) {
            if (cid == targetCascadeId) cancelledTarget = true
            job.cancel()
        }
        return cancelledTarget
    }

    private suspend fun runPreloadWorkers() {
        val conn = connectionStore.state.value
        val maxConcurrency = if (
            powerStateProvider.isLowPowerModeEnabled ||
            conn.isNetworkExpensiveOrConstrained ||
            conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        ) 1 else 2
        coroutineScope {
            repeat(maxConcurrency) {
                launch {
                    while (isActive) {
                        if (activeForegroundSyncCount.value > 0) {
                            activeForegroundSyncCount.first { it == 0 }
                        }
                        val nextId = preloadMutex.withLock {
                            if (preloadQueue.isEmpty()) null else preloadQueue.removeFirst()
                        } ?: break
                        val liveConn = connectionStore.state.value
                        if (!liveConn.isConnected || liveConn.isNetworkingSuspended || !liveConn.isDeviceNetworkReachable) {
                            break
                        }
                        val childJob = launch(start = CoroutineStart.LAZY) {
                            preloadSingleConversation(nextId)
                        }
                        val preemptedBeforeStart = preloadMutex.withLock {
                            if (activeForegroundSyncCount.value > 0 && chatStore.state.value.activeCascadeId != nextId) {
                                preloadQueue.remove(nextId)
                                preloadQueue.addFirst(nextId)
                                true
                            } else {
                                activePreloadJobsByCascadeId[nextId] = childJob
                                false
                            }
                        }
                        if (preemptedBeforeStart) {
                            childJob.cancel()
                            continue
                        }
                        childJob.start()
                        try {
                            childJob.join()
                        } finally {
                            withContext(NonCancellable) {
                                preloadMutex.withLock {
                                    if (activePreloadJobsByCascadeId[nextId] === childJob) {
                                        activePreloadJobsByCascadeId.remove(nextId)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun preloadSingleConversation(cascadeId: String) {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return
        val conn = connectionStore.state.value
        if (!isSummaryHostReachable(summary, conn)) return
        val nowMs = currentTimeMillis()
        val recentlyAttempted = preloadMutex.withLock {
            val prev = preloadAttemptedAtMs[cascadeId]
            if (prev != null && (nowMs - prev) < PRELOAD_RETRY_COOLDOWN_MS) {
                true
            } else {
                preloadAttemptedAtMs[cascadeId] = nowMs
                false
            }
        }
        if (recentlyAttempted) return

        val client = connectionStore.activeClient() ?: return
        val isCloud = isSummaryCloud(summary)
        val shouldMarkHydrating = summary.needsTitleHydration
        if (shouldMarkHydrating) {
            conversationSyncStore.markHydrating(cascadeId)
        }
        try {
            val resolvedTargetUuid = if (isCloud) {
                summary.originInstanceUuid
            } else {
                resolveLiveRelayTargetUuid(
                    rawUuid = summary.originInstanceUuid,
                    hintHostName = summary.originHostName,
                    conn = conn,
                )
            }
            var steps = chatStore.preloadSteps(
                client = client,
                cascadeId = cascadeId,
                knownStepCount = summary.stepCount,
                isCloud = isCloud,
                instanceUuidOverride = resolvedTargetUuid,
                requireRemoteRefresh = false,
            )
            if (steps.isNotEmpty() && shouldMarkHydrating &&
                CascadeSummaryTitleResolver.deriveTitleFromSteps(steps) == null
            ) {
                steps = chatStore.preloadSteps(
                    client = client,
                    cascadeId = cascadeId,
                    knownStepCount = summary.stepCount,
                    isCloud = isCloud,
                    instanceUuidOverride = resolvedTargetUuid,
                    requireRemoteRefresh = true,
                )
            }
            if (steps.isNotEmpty()) {
                conversationSyncStore.applyHydratedStepsMetadata(
                    host = conn.activeHost,
                    cascadeId = cascadeId,
                    steps = steps,
                    persist = true,
                )
            } else if (shouldMarkHydrating) {
                conversationSyncStore.markSettledEmptyTitle(cascadeId)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                preloadMutex.withLock {
                    preloadAttemptedAtMs.remove(cascadeId)
                }
            }
            throw e
        } catch (_: Throwable) {
            // Settle cleanly so the row does not spin indefinitely; refresh/reconnect or tapping retries.
            if (shouldMarkHydrating) {
                conversationSyncStore.markSettledEmptyTitle(cascadeId)
            }
        } finally {
            if (shouldMarkHydrating) {
                conversationSyncStore.clearHydrating(cascadeId)
            }
        }
    }

    private fun isSummaryCloud(summary: CascadeSummary): Boolean {
        if (summary.isCloud) return true
        if (AntigravityCloudDetector.isCloudWorkspaceUri(summary.workspaceUri, cascadeId = summary.cascadeId)) return true
        val proj = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects).firstOrNull {
            (!summary.cloudProjectId.isNullOrBlank() && (it.cloudProjectId == summary.cloudProjectId || it.id == summary.cloudProjectId)) ||
                (summary.workspaceUri.isNotBlank() && it.workspaceUri == summary.workspaceUri) ||
                it.id == summary.projectSlug ||
                it.name.equals(summary.projectSlug, ignoreCase = true)
        }
        return proj?.runtime == ProjectRuntimeTarget.CLOUD
    }

    private fun resolveLiveRelayTargetUuid(
        rawUuid: String?,
        hintHostName: String?,
        conn: ConnectionState,
    ): String? {
        if (conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY) return rawUuid
        val instances = conn.availableRelayInstances
        if (instances.isEmpty()) return rawUuid
        val trimmedUuid = rawUuid?.trim().orEmpty()
        val trimmedHint = hintHostName?.trim().orEmpty()
        if (trimmedUuid.isNotEmpty()) {
            val exact = instances.firstOrNull { it.uuid == trimmedUuid }
            if (exact != null) {
                if (exact.status.isReachable) return exact.uuid
                val exactName = exact.name.trim()
                val rotatedByExactName = if (exactName.isNotEmpty()) {
                    instances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            !it.name.trim().equals(exactName, ignoreCase = true) &&
                            it.sameHostFamily(exactName)
                    }
                } else {
                    null
                }
                if (rotatedByExactName != null) return rotatedByExactName.uuid
                if (trimmedHint.isNotEmpty() && !trimmedHint.equals(exactName, ignoreCase = true)) {
                    val rotatedByHint = instances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            !it.name.trim().equals(trimmedHint, ignoreCase = true) &&
                            it.sameHostFamily(trimmedHint)
                    }
                    if (rotatedByHint != null) return rotatedByHint.uuid
                }
                return exact.uuid
            }
        }
        if (trimmedHint.isNotEmpty()) {
            val byName = instances.firstOrNull {
                it.status.isReachable && (it.name == trimmedHint || it.sameHostFamily(trimmedHint))
            }
            if (byName != null) return byName.uuid
        }
        return rawUuid
    }

    private fun isSummaryHostReachable(summary: CascadeSummary, conn: ConnectionState): Boolean {
        if (!conn.isDeviceNetworkReachable) return false
        if (summary.isCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return conn.isLocalHostOnline(
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
        )
    }

    public fun isLocalHostOnline(instanceId: String?, hostname: String?): Boolean =
        connectionStore.state.value.isLocalHostOnline(instanceId, hostname)

    public fun isHostScopeOnline(scope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope): Boolean =
        connectionStore.state.value.isHostScopeOnline(scope)

    @Throws(Throwable::class)
    public suspend fun startConversation(
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        localProjectId: String? = null,
    ): String = withContext(workDispatcher) {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No active backend connection")
        val resolvedLocalProjectId = if (isCloud || !cloudProjectId.isNullOrBlank()) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() }
                ?: resolveLocalProjectIdFromStores(workspaceUri = workspaceUri, instanceUuid = instanceUuidOverride)
        }
        val createdId = chatStore.startConversation(
            client = client,
            workspaceUri = workspaceUri,
            initialPrompt = initialPrompt,
            modelId = modelId,
            cloudProjectId = cloudProjectId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            localProjectId = resolvedLocalProjectId,
        )
        if (initialPrompt.isNotBlank()) {
            notifyUserTaskDispatched()
        }
        if (createdId.isNotBlank() && workspaceStore.state.value.displayOptions.autoPinOnMessage) {
            conversationSyncStore.setPinned(createdId, isPinned = true, recordOverride = true)
            if (!isVerificationMode && !createdId.startsWith("cas-") && !createdId.startsWith("cascade-new-")) {
                dispatchAutoPinWriteToBackend(
                    cascadeId = createdId,
                    instanceUuidOverride = instanceUuidOverride,
                    previousPinned = false,
                )
            }
        }
        createdId
    }

    private fun resolveLocalProjectIdFromStores(
        cascadeId: String = "",
        workspaceUri: String = "",
        instanceUuid: String? = null,
    ): String? {
        if (cascadeId.isNotBlank()) {
            val sumMatch = conversationSyncStore.state.value.summaries.firstOrNull {
                !it.isCloud &&
                    (it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId))
            }?.localProjectId?.takeIf { it.isNotBlank() }
            if (sumMatch != null) return sumMatch
        }
        val cleanUri = workspaceUri.trim().trimEnd('/').lowercase()
        if (cleanUri.isEmpty()) return null
        val allProjects = workspaceStore.state.value.projects + conversationSyncStore.state.value.projects
        return allProjects.firstOrNull { proj ->
            proj.runtime != ProjectRuntimeTarget.CLOUD &&
                !proj.localProjectId.isNullOrBlank() &&
                proj.workspaceUri.trim().trimEnd('/').equals(cleanUri, ignoreCase = true) &&
                (instanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid == instanceUuid)
        }?.localProjectId
            ?: conversationSyncStore.state.value.summaries.firstOrNull { s ->
                !s.isCloud &&
                    !s.localProjectId.isNullOrBlank() &&
                    s.workspaceUri.trim().trimEnd('/').equals(cleanUri, ignoreCase = true) &&
                    (instanceUuid.isNullOrBlank() || s.originInstanceUuid.isNullOrBlank() || s.originInstanceUuid == instanceUuid)
            }?.localProjectId
    }

    public fun isHostOnlineForSummary(summary: CascadeSummary?): Boolean {
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend) return true
        if (!conn.isDeviceNetworkReachable) return false
        if (summary == null) return conn.isConnected && (conn.activeHost?.isOnline == true)
        return isSummaryHostReachable(summary, conn)
    }

    /**
     * Whether queued Outbox user messages in the given conversation can be replayed right now
     * (controlling the inline "Queued · Retrying…" + "Send now" affordance vs offline waiting state).
     *
     * Resolves the conversation's specific target host (Cloud vs local Desktop instance) rather than
     * checking only the global `activeHost.isOnline`, so an offline local PC behind an online Cloud
     * Relay never falsely displays "Retrying…" / "Send now".
     */
    public fun canReplayQueuedMessageNow(
        cascadeId: String = chatStore.state.value.activeCascadeId,
        summary: CascadeSummary? = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId },
        isCloudOverride: Boolean? = null,
    ): Boolean {
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable) {
            return false
        }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(cascadeId, summary)
        if (resolvedIsCloud) {
            return conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        if (!conn.isConnected) {
            return false
        }
        return isHostOnlineForSummary(summary)
    }

    public fun isCascadeActivelyStreaming(cascadeId: String): Boolean {
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val conn = connectionStore.state.value
        val hasQueuedOutbox = steps.any { it.isQueuedInOutbox }
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            return false
        }
        if (summary != null) {
            if (summary.status == CortexStepStatus.ERROR ||
                summary.status == CortexStepStatus.CANCELLED ||
                summary.status == CortexStepStatus.WAITING ||
                summary.status == CortexStepStatus.BLOCKED
            ) {
                return false
            }
        }
        val nowMs = currentTimeMillis()
        val optimisticUntil = optimisticSendActiveUntilMsByCascadeId.value[cascadeId] ?: 0L
        val withinOptimistic = optimisticUntil > nowMs &&
            steps.isNotEmpty() &&
            !hasQueuedOutbox &&
            !chatStore.state.value.lastFailedSendByCascadeId.containsKey(cascadeId) &&
            !hasTerminalTurnOutcomeAfterLastUser(steps)
        val summarySettledIdle = summary?.status == CortexStepStatus.DONE ||
            summary?.status == CortexStepStatus.UNSPECIFIED
        val hasActiveTrailing = if (summarySettledIdle && !withinOptimistic) {
            CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = nowMs)
        } else {
            CascadeStep.hasActiveTrailingStep(steps)
        }
        if (hasActiveTrailing) {
            return true
        }
        if (summary != null) {
            if (summary.status == CortexStepStatus.PENDING) {
                if (!isHostOnlineForSummary(summary) || steps.isEmpty() || hasQueuedOutbox) {
                    return false
                }
                return true
            }
            if (summary.status == CortexStepStatus.IN_PROGRESS) {
                if (conn.hasPairedBackend && !isHostOnlineForSummary(summary)) {
                    return false
                }
                return steps.isNotEmpty() && !hasQueuedOutbox
            }
        }
        return withinOptimistic
    }

    private suspend fun awaitActiveClientIfConnecting(maxWaitMs: Long = 8_000L): AntigravityKmpRpcClient? {
        connectionStore.activeClient()?.let { return it }
        if (isVerificationMode || !connectionStore.state.value.isConnecting) return null
        withTimeoutOrNull(maxWaitMs) {
            connectionStore.state.first { state ->
                !state.isConnecting || state.isConnected
            }
        }
        return connectionStore.activeClient()
    }

    /**
     * `true` when [cascadeId] is actively streaming model/tool execution (and NOT paused at a waiting
     * approval/question gate), so mid-turn Steer vs Queue composer controls should be shown.
     */
    public fun isMidTurnStreamingForComposer(cascadeId: String): Boolean {
        if (!isCascadeActivelyStreaming(cascadeId)) return false
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        return steps.none { it.isWaitingForUser }
    }

    public fun enqueueFollowUpMessage(
        cascadeId: String,
        text: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
    ): QueuedMessageItem? {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val enqueued = orchestrationStore.enqueueFollowUp(
            text = text,
            attachments = attachments,
            cascadeId = effectiveCid,
        )
        if (enqueued != null) {
            notifyUserTaskDispatched()
        }
        return enqueued
    }

    public fun updateQueuedMessage(id: String, newText: String) {
        orchestrationStore.updateQueuedMessage(id = id, newText = newText)
    }

    public fun removeQueuedMessage(id: String) {
        orchestrationStore.removeQueuedMessage(id = id)
    }

    @Throws(Throwable::class)
    public suspend fun sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        agentPersona: String = "Default",
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isOptimisticDraft: Boolean = false,
        localProjectId: String? = null,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        clientMessageId: String? = null,
    ): SendMessageOutcome {
        if (cascadeId.isNotBlank()) {
            clearNotificationStateForCascade(cascadeId)
        }
        if (message.isNotBlank() || attachments.isNotEmpty()) {
            notifyUserTaskDispatched()
        }
        val effectiveIsCloud = isCloud || !cloudProjectId.isNullOrBlank()
        val optimisticWindowMs = if (effectiveIsCloud) 150_000L else 60_000L
        val autoPinEnabled = workspaceStore.state.value.displayOptions.autoPinOnMessage
        val preSendSummary = if (cascadeId.isNotBlank()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
        } else {
            null
        }
        val wasAlreadyPinnedOnServer = !isOptimisticDraft &&
            !cascadeId.startsWith("cas-") &&
            !cascadeId.startsWith("cascade-new-") &&
            (preSendSummary?.isPinned == true)
        val effectiveLocalProjectId = if (effectiveIsCloud) {
            null
        } else {
            localProjectId?.takeIf { it.isNotBlank() }
                ?: resolveLocalProjectIdFromStores(
                    cascadeId = cascadeId,
                    workspaceUri = workspaceUri,
                    instanceUuid = instanceUuidOverride,
                )
        }
        val isBrandNewConversation = isOptimisticDraft ||
            cascadeId.isBlank() ||
            cascadeId.startsWith("cas-") ||
            cascadeId.startsWith("cascade-new-")
        val pendingDraftPermissionOverride: AgentPermissionPreset? = if (isBrandNewConversation) {
            val s = settingsStore.state.value
            val explicitDraft = if (effectiveIsCloud) s.draftRemotePermissionOverride else s.draftLocalPermissionOverride
            val fromDraftKey = cascadeId.takeIf { it.isNotBlank() }?.let { s.conversationPermissionPresets[it] }
            val candidate = explicitDraft ?: fromDraftKey
            val globalPreset = s.permissionPresetFor(isRemote = effectiveIsCloud)
            candidate?.resolveForRuntime(isRemote = effectiveIsCloud)?.takeIf { it != globalPreset }
        } else {
            null
        }
        val resolvedPermissionPreset = permissionPreset
            ?: effectivePermissionPresetFor(cascadeId = cascadeId.ifBlank { null }, isRemote = effectiveIsCloud)
        if (cascadeId.isNotBlank()) {
            if (effectiveIsCloud) {
                knownCloudCascadeIds.update { it + cascadeId }
            }
            if (autoPinEnabled) {
                conversationSyncStore.setPinned(cascadeId, isPinned = true, recordOverride = true)
            }
            optimisticSendActiveUntilMsByCascadeId.update { it + (cascadeId to (currentTimeMillis() + optimisticWindowMs)) }
            conversationSyncStore.protectSummaryTemporarily(cascadeId, ttlMs = optimisticWindowMs)
        }
        val immediateClient = connectionStore.activeClient()
        val shouldAwaitClient = immediateClient == null &&
            !isVerificationMode &&
            connectionStore.state.value.isConnecting
        val isReachable = connectionStore.state.value.isDeviceNetworkReachable
        val matchedModel = settingsStore.state.value.models.firstOrNull { it.containsModelId(modelId) }
        val resolvedModelId = matchedModel?.resolvedModelId(effort) ?: modelId
        val resolvedIsAlias = matchedModel?.resolvedIsModelAlias(effort) ?: !resolvedModelId.startsWith("MODEL_")
        val existingSummary = if (cascadeId.isNotBlank()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
        } else {
            null
        }
        val outcome = chatStore.sendMessageWithDeferredClient(
            client = immediateClient,
            cascadeId = cascadeId,
            message = message,
            workspaceUri = workspaceUri,
            attachments = attachments,
            modelId = resolvedModelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = effectiveIsCloud,
            cloudProjectId = cloudProjectId,
            localProjectId = effectiveLocalProjectId,
            permissionPreset = resolvedPermissionPreset,
            instanceUuidOverride = instanceUuidOverride,
            isDeviceNetworkReachable = isReachable,
            isOptimisticDraft = isOptimisticDraft,
            isVerificationMode = isVerificationMode,
            isModelAlias = resolvedIsAlias,
            knownStepCount = existingSummary?.stepCount ?: 0,
            deliveryStrategy = deliveryStrategy,
            preserveDraftInput = preserveDraftInput,
            onCascadeIdAllocated = { oldId, newId ->
                if (newId.isNotBlank() && newId != oldId) {
                    conversationSyncStore.replaceCascadeId(oldId, newId)
                    optimisticSendActiveUntilMsByCascadeId.update { prev ->
                        val carried = prev[oldId] ?: (currentTimeMillis() + optimisticWindowMs)
                        (prev - oldId) + (newId to carried)
                    }
                    if (effectiveIsCloud || oldId in knownCloudCascadeIds.value) {
                        knownCloudCascadeIds.update { (it - oldId) + newId }
                    }
                    val migratedSummary = conversationSyncStore.state.value.summaries
                        .firstOrNull { it.cascadeId == newId }
                    if (migratedSummary != null && !isVerificationMode) {
                        scope.launch {
                            try {
                                conversationSyncStore.persistHostShardForSummary(
                                    host = connectionStore.state.value.activeHost,
                                    summary = migratedSummary,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Best-effort host shard persistence after cascade ID allocation.
                            }
                        }
                    }
                }
            },
            onInFlightSendReadyForStream = { readyCid ->
                optimisticSendActiveUntilMsByCascadeId.update { it + (readyCid to (currentTimeMillis() + 60_000L)) }
                conversationSyncStore.protectSummaryTemporarily(readyCid)
                startLiveChatStream(readyCid)
            },
            clientMessageId = clientMessageId,
            resolveClient = if (shouldAwaitClient) ({ awaitActiveClientIfConnecting() }) else null,
            isDeviceNetworkReachableProvider = { connectionStore.state.value.isDeviceNetworkReachable },
        )
        withContext(workDispatcher) {
            applySendMessageOutcome(
                originalCascadeId = cascadeId,
                outcome = outcome,
                isCloud = effectiveIsCloud,
                instanceUuidOverride = instanceUuidOverride,
                autoPinEnabled = autoPinEnabled,
                shouldSyncAutoPin = autoPinEnabled && !wasAlreadyPinnedOnServer,
                previousPinned = wasAlreadyPinnedOnServer,
                draftPermissionOverrideToSync = pendingDraftPermissionOverride,
                sentMessage = message,
                sentAttachments = attachments,
            )
        }
        return outcome
    }

    /**
     * Mid-turn Steer (`MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION`): dispatches the user's message
     * immediately so the backend injects it before the next model invocation without hard-killing
     * the currently running tool call.
     */
    @Throws(Throwable::class)
    public suspend fun steerMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String = "",
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        preserveDraftInput: Boolean = false,
    ): SendMessageOutcome = sendMessage(
        cascadeId = cascadeId,
        message = message,
        workspaceUri = workspaceUri,
        attachments = attachments,
        modelId = modelId,
        effort = effort,
        mode = mode,
        agentPersona = agentPersona,
        isCloud = isCloud,
        cloudProjectId = cloudProjectId,
        permissionPreset = permissionPreset,
        instanceUuidOverride = instanceUuidOverride,
        isOptimisticDraft = false,
        deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
        preserveDraftInput = preserveDraftInput,
    )

    /**
     * Promotes a queued follow-up item out of the local queue and immediately dispatches it:
     * uses `MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION` (Steer) if the conversation is currently
     * streaming, or standard immediate delivery if the conversation is already idle.
     * Always preserves any in-progress text in the composer draft.
     */
    @Throws(Throwable::class)
    public suspend fun steerQueuedMessage(
        queuedId: String,
        cascadeId: String = chatStore.state.value.activeCascadeId,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome? {
        val queued = orchestrationStore.takeQueuedMessage(queuedId) ?: return null
        val targetCid = queued.cascadeId.ifBlank { cascadeId.ifBlank { chatStore.state.value.activeCascadeId } }
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        val strategy = if (isCascadeActivelyStreaming(targetCid)) {
            MessageDeliveryStrategy.NEXT_INVOCATION
        } else {
            MessageDeliveryStrategy.UNSPECIFIED
        }
        return try {
            sendMessage(
                cascadeId = targetCid,
                message = queued.text,
                workspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() },
                attachments = queued.attachments,
                modelId = modelId,
                effort = effort,
                mode = mode,
                agentPersona = agentPersona,
                isCloud = resolvedCloud,
                cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
                permissionPreset = permissionPreset ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud),
                instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
                isOptimisticDraft = false,
                deliveryStrategy = strategy,
                preserveDraftInput = true,
            )
        } catch (c: CancellationException) {
            orchestrationStore.enqueueFollowUp(
                cascadeId = targetCid,
                text = queued.text,
                attachments = queued.attachments,
            )
            throw c
        } catch (e: Throwable) {
            orchestrationStore.enqueueFollowUp(
                cascadeId = targetCid,
                text = queued.text,
                attachments = queued.attachments,
            )
            throw e
        }
    }

    /**
     * Automatically flushes the next queued follow-up for [cascadeId] once the turn becomes idle
     * and the target host is online, without disturbing any in-progress draft in the composer.
     */
    @Throws(Throwable::class)
    public suspend fun flushNextQueuedMessageIfIdle(
        cascadeId: String = chatStore.state.value.activeCascadeId,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean? = null,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome? {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (targetCid.isBlank() || isCascadeActivelyStreaming(targetCid)) return null
        val connState = connectionStore.state.value
        if (!connState.isDeviceNetworkReachable) return null
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        if (waitingStepForConversation(targetCid) != null ||
            summary?.status == CortexStepStatus.WAITING ||
            summary?.status == CortexStepStatus.BLOCKED
        ) {
            return null
        }
        val resolvedCloud = isCloud ?: isSummaryCloudRuntime(targetCid, summary)
        if (!isVerificationMode && connState.hasPairedBackend) {
            val hostOnline = if (resolvedCloud) {
                connState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            } else {
                isHostOnlineForSummary(summary)
            }
            if (!hostOnline) return null
        }
        val next = orchestrationStore.dequeueNextFollowUp(targetCid) ?: return null
        return sendMessage(
            cascadeId = targetCid,
            message = next.text,
            workspaceUri = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() },
            attachments = next.attachments,
            modelId = modelId,
            effort = effort,
            mode = mode,
            agentPersona = agentPersona,
            isCloud = resolvedCloud,
            cloudProjectId = cloudProjectId ?: summary?.cloudProjectId,
            permissionPreset = permissionPreset ?: effectivePermissionPresetFor(cascadeId = targetCid, isRemote = resolvedCloud),
            instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
            isOptimisticDraft = false,
            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            preserveDraftInput = true,
        )
    }

    @Throws(Throwable::class)
    public suspend fun retryLastFailedMessage(cascadeId: String): SendMessageOutcome? {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val failed = chatStore.state.value.lastFailedSendByCascadeId[effectiveCid] ?: return null
        val retryWindowMs = if (failed.isCloud) 150_000L else 60_000L
        if (effectiveCid.isNotBlank()) {
            optimisticSendActiveUntilMsByCascadeId.update { it + (effectiveCid to (currentTimeMillis() + retryWindowMs)) }
            conversationSyncStore.protectSummaryTemporarily(effectiveCid, ttlMs = retryWindowMs)
        }
        val client = awaitActiveClientIfConnecting()
        val isReachable = connectionStore.state.value.isDeviceNetworkReachable
        val outcome = chatStore.retryLastFailedSend(
            client = client,
            cascadeId = effectiveCid,
            isDeviceNetworkReachable = isReachable,
            isVerificationMode = isVerificationMode,
            onInFlightSendReadyForStream = { readyCid ->
                optimisticSendActiveUntilMsByCascadeId.update { it + (readyCid to (currentTimeMillis() + 60_000L)) }
                conversationSyncStore.protectSummaryTemporarily(readyCid)
                startLiveChatStream(readyCid)
            },
        ) ?: return null
        applySendMessageOutcome(
            originalCascadeId = effectiveCid,
            outcome = outcome,
            isCloud = failed.isCloud,
            instanceUuidOverride = failed.instanceUuidOverride,
            sentMessage = failed.message,
            sentAttachments = failed.attachments,
        )
        return outcome
    }

    /**
     * Dismisses/deletes a persisted failed-send record and its unsent user bubble for [cascadeId].
     * Removes orphan unmaterialized local draft summaries when no messages remain.
     */
    @Throws(Throwable::class)
    public suspend fun dismissFailedSend(cascadeId: String): Boolean = withContext(workDispatcher) {
        dismissFailedSendInternal(cascadeId)
    }

    private suspend fun dismissFailedSendInternal(cascadeId: String): Boolean {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (effectiveCid.isBlank()) return false
        val existingSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        val shouldRemoveDraft = chatStore.dismissFailedSend(effectiveCid)
        if (shouldRemoveDraft) {
            conversationSyncStore.removeSummary(effectiveCid)
            chatStore.removeLocalDraftState(effectiveCid)
            knownCloudCascadeIds.update { it - effectiveCid }
            optimisticSendActiveUntilMsByCascadeId.update { it - effectiveCid }
            if (existingSummary != null) {
                conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, existingSummary)
            }
            return true
        }
        if (existingSummary != null && existingSummary.status == CortexStepStatus.ERROR) {
            val restored = existingSummary.copy(
                status = CortexStepStatus.DONE,
                statusSubtitle = "Idle",
            )
            conversationSyncStore.upsertSummary(restored)
            conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, restored)
        }
        return false
    }

    /**
     * Retries a turn that terminated with a Desktop `CORTEX_STEP_TYPE_ERROR_MESSAGE` step,
     * preserving the user's current composer draft and matching Antigravity Desktop's Retry CTA.
     */
    @Throws(Throwable::class)
    public suspend fun retryErrorTurn(
        cascadeId: String,
        errorStepIndex: Int = -1,
        workspaceUri: String = "",
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
        agentPersona: String = settingsStore.state.value.selectedAgentPersona,
        isCloud: Boolean = false,
        cloudProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
    ): SendMessageOutcome {
        val effectiveCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val steps = chatStore.state.value.stepsByCascadeId[effectiveCid].orEmpty()
        val resolvedErrorIdx = if (errorStepIndex >= 0) {
            errorStepIndex
        } else {
            steps.lastOrNull { it.isErrorMessageStep || it.status == CortexStepStatus.ERROR }?.stepIndex
                ?: (steps.lastOrNull()?.stepIndex ?: 0)
        }
        val retryPrompt = CascadeStep.resolveErrorTurnRetryPrompt(steps, resolvedErrorIdx)
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        val resolvedCloud = isCloud || (summary != null && isSummaryCloud(summary)) || effectiveCid in knownCloudCascadeIds.value
        val resolvedWorkspace = workspaceUri.ifBlank { summary?.workspaceUri.orEmpty() }
        val resolvedCloudProjectId = cloudProjectId ?: summary?.cloudProjectId
        val resolvedLocalProjectId = if (resolvedCloud) null else summary?.localProjectId
        val resolvedInstanceUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val preservedDraft = chatStore.state.value.draftInputText
        return try {
            sendMessage(
                cascadeId = effectiveCid,
                message = retryPrompt,
                workspaceUri = resolvedWorkspace,
                attachments = emptyList(),
                modelId = modelId,
                effort = effort,
                mode = mode,
                agentPersona = agentPersona,
                isCloud = resolvedCloud,
                cloudProjectId = resolvedCloudProjectId,
                permissionPreset = permissionPreset,
                instanceUuidOverride = resolvedInstanceUuid,
                isOptimisticDraft = false,
                localProjectId = resolvedLocalProjectId,
                preserveDraftInput = true,
            )
        } finally {
            if (preservedDraft.isNotEmpty() && chatStore.state.value.draftInputText.isEmpty()) {
                chatStore.setDraftInputText(preservedDraft)
            }
        }
    }

    private fun applySendMessageOutcome(
        originalCascadeId: String,
        outcome: SendMessageOutcome,
        isCloud: Boolean,
        instanceUuidOverride: String?,
        autoPinEnabled: Boolean = false,
        shouldSyncAutoPin: Boolean = false,
        previousPinned: Boolean = false,
        draftPermissionOverrideToSync: AgentPermissionPreset? = null,
        sentMessage: String = "",
        sentAttachments: List<ComposerAttachmentChip> = emptyList(),
    ) {
        if (outcome.resolvedCascadeId.isNotBlank() && outcome.resolvedCascadeId != originalCascadeId) {
            conversationSyncStore.replaceCascadeId(originalCascadeId, outcome.resolvedCascadeId)
            optimisticSendActiveUntilMsByCascadeId.update { prev ->
                val carried = prev[originalCascadeId]
                val next = prev - originalCascadeId
                if (carried != null) next + (outcome.resolvedCascadeId to carried) else next
            }
            if (isCloud || originalCascadeId in knownCloudCascadeIds.value) {
                knownCloudCascadeIds.update { (it - originalCascadeId) + outcome.resolvedCascadeId }
            }
        }
        val effectiveCid = outcome.resolvedCascadeId.ifBlank { originalCascadeId }
        if (draftPermissionOverrideToSync != null && effectiveCid.isNotBlank()) {
            settingsStore.recordConversationPermissionOverride(effectiveCid, draftPermissionOverrideToSync)
            if (originalCascadeId.isNotBlank() && originalCascadeId != effectiveCid) {
                settingsStore.recordConversationPermissionOverride(originalCascadeId, null)
            }
            conversationSyncStore.setPermissionPreset(effectiveCid, draftPermissionOverrideToSync)
            settingsStore.clearDraftPermissionOverride(isRemote = isCloud)
        }
        if (effectiveCid.isNotBlank()) {
            if (isCloud) {
                knownCloudCascadeIds.update { it + effectiveCid }
            }
            if (autoPinEnabled) {
                conversationSyncStore.recordPendingPinOverride(effectiveCid, isPinned = true)
            }
            conversationSyncStore.protectSummaryTemporarily(effectiveCid)
            if (outcome.dispatchedLive) {
                optimisticSendActiveUntilMsByCascadeId.update { it + (effectiveCid to (currentTimeMillis() + 60_000L)) }
            } else if (outcome.deferredToFollowUpQueue) {
                optimisticSendActiveUntilMsByCascadeId.update { it + (effectiveCid to (currentTimeMillis() + 15_000L)) }
            } else {
                optimisticSendActiveUntilMsByCascadeId.update { it - effectiveCid - originalCascadeId }
            }
        }
        val existingSummary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == effectiveCid }
        if (existingSummary != null) {
            val basePinned = existingSummary.isPinned || autoPinEnabled
            val baseAuth = existingSummary.hasAuthoritativeAnnotations || autoPinEnabled || draftPermissionOverrideToSync != null
            val basePerm = draftPermissionOverrideToSync ?: existingSummary.permissionPreset
            val updatedSummary = when {
                outcome.dispatchedLive -> existingSummary.copy(
                    status = CortexStepStatus.IN_PROGRESS,
                    statusSubtitle = "Running...",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                outcome.deferredToFollowUpQueue -> existingSummary.copy(
                    status = CortexStepStatus.IN_PROGRESS,
                    statusSubtitle = "Running...",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                outcome.queuedInOutbox -> existingSummary.copy(
                    status = CortexStepStatus.PENDING,
                    statusSubtitle = "Queued · Will send when back online",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                !isVerificationMode && !outcome.errorMessage.isNullOrBlank() -> existingSummary.copy(
                    status = CortexStepStatus.ERROR,
                    statusSubtitle = "Send failed · Tap to retry",
                    updatedAtEpochMs = currentTimeMillis(),
                    isPinned = basePinned,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = baseAuth,
                )
                autoPinEnabled && !existingSummary.isPinned -> existingSummary.copy(
                    isPinned = true,
                    permissionPreset = basePerm,
                    hasAuthoritativeAnnotations = true,
                )
                else -> existingSummary
            }
            if (updatedSummary != existingSummary) {
                conversationSyncStore.upsertSummary(updatedSummary)
                if (!isVerificationMode && (outcome.queuedInOutbox || (!outcome.dispatchedLive && !outcome.errorMessage.isNullOrBlank()))) {
                    val hostSnapshot = connectionStore.state.value.activeHost
                    scope.launch {
                        try {
                            conversationSyncStore.persistSummaryShard(hostSnapshot, updatedSummary)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort offline shard persistence.
                        }
                    }
                }
            }
            if (!isVerificationMode && (outcome.dispatchedLive || outcome.queuedInOutbox)) {
                scope.launch {
                    try {
                        conversationSyncStore.persistHostShardForSummary(
                            host = connectionStore.state.value.activeHost,
                            summary = updatedSummary,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort host shard persistence after send dispatch.
                    }
                }
            }
        }
        if (outcome.deferredToFollowUpQueue && effectiveCid.isNotBlank()) {
            val trimmedMessage = sentMessage.trim()
            if (trimmedMessage.isNotEmpty() || sentAttachments.isNotEmpty()) {
                val existingQueue = orchestrationStore.state.value.queuedMessages
                    .filter { it.cascadeId.isEmpty() || it.cascadeId == effectiveCid }
                val alreadyQueuedAtTail = existingQueue.lastOrNull()?.let { tail ->
                    tail.text.trim() == trimmedMessage && tail.attachments == sentAttachments
                } == true
                if (!alreadyQueuedAtTail) {
                    orchestrationStore.enqueueFollowUp(
                        text = trimmedMessage,
                        attachments = sentAttachments,
                        cascadeId = effectiveCid,
                    )
                }
            }
            if (!isVerificationMode) {
                val resolvedCloudForSync = isCloud ||
                    effectiveCid in knownCloudCascadeIds.value ||
                    (existingSummary != null && isSummaryCloud(existingSummary))
                val resolvedOriginUuid = instanceUuidOverride ?: existingSummary?.originInstanceUuid
                startLiveChatStreamInternal(
                    cascadeId = effectiveCid,
                    isCloud = resolvedCloudForSync,
                    instanceUuidOverride = resolvedOriginUuid ?: liveChatStreamInstanceUuidOverride,
                    forceRestart = true,
                )
                scope.launch {
                    try {
                        forceSyncSteps(
                            cascadeId = effectiveCid,
                            knownStepCount = existingSummary?.stepCount ?: 0,
                            isCloud = resolvedCloudForSync,
                            instanceUuidOverride = resolvedOriginUuid,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort refresh to pull authoritative server running/waiting state.
                    }
                }
            }
        }
        if (draftPermissionOverrideToSync != null &&
            outcome.dispatchedLive &&
            !isVerificationMode &&
            effectiveCid.isNotBlank() &&
            !effectiveCid.startsWith("cas-") &&
            !effectiveCid.startsWith("cascade-new-")
        ) {
            dispatchConversationPermissionAnnotationWrite(
                cascadeId = effectiveCid,
                preset = draftPermissionOverrideToSync,
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
            )
        }
        if (shouldSyncAutoPin &&
            outcome.dispatchedLive &&
            !isVerificationMode &&
            effectiveCid.isNotBlank() &&
            !effectiveCid.startsWith("cas-") &&
            !effectiveCid.startsWith("cascade-new-")
        ) {
            dispatchAutoPinWriteToBackend(
                cascadeId = effectiveCid,
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
                previousPinned = previousPinned,
            )
        }
        if (outcome.dispatchedLive &&
            effectiveCid.isNotBlank() &&
            !isVerificationMode &&
            (liveChatStreamCascadeId == effectiveCid || liveChatStreamCascadeId == originalCascadeId) &&
            liveChatStreamJob?.isActive == true
        ) {
            // Reset any pre-send / pre-server-restart StreamAgentStateUpdates socket immediately
            // so the active-turn stream & watchdog listen on a fresh post-send connection.
            startLiveChatStreamInternal(
                cascadeId = effectiveCid,
                isCloud = isCloud || effectiveCid in knownCloudCascadeIds.value || (existingSummary != null && isSummaryCloud(existingSummary)),
                instanceUuidOverride = instanceUuidOverride ?: existingSummary?.originInstanceUuid ?: liveChatStreamInstanceUuidOverride,
                forceRestart = true,
            )
        }
        if (!isCloud && outcome.hostOfflineDetected) {
            connectionStore.markInstanceOffline(
                instanceUuid = instanceUuidOverride ?: existingSummary?.originInstanceUuid,
                errorMessage = outcome.errorMessage,
            )
        }
        if (outcome.queuedInOutbox && !isVerificationMode) {
            scheduleOutboxAutoReplay()
        }
    }

    private fun scheduleOutboxAutoReplay() {
        if (isVerificationMode || outboxAutoReplayJob?.isActive == true) return
        outboxAutoReplayJob = scope.launch {
            try {
                val backoffDelays = outboxBackoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS }
                val maxRetries = backoffDelays.size.coerceAtLeast(1)
                val maxTicks = maxRetries * 4 + 4
                for (tick in 0 until maxTicks) {
                    val pendingBefore = projectionStorage.loadPendingOutbox()
                        .filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
                    if (pendingBefore.isEmpty()) break

                    val earliestAttempt = pendingBefore.minOf { it.retryCount }
                    val delayMs = backoffDelays.getOrElse(earliestAttempt) { backoffDelays.last() }
                    delay(delayMs)

                    val pendingNow = projectionStorage.loadPendingOutbox()
                        .filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
                    if (pendingNow.isEmpty()) break

                    val conn = connectionStore.state.value
                    val needsLocalRecoveryProbe = conn.isDeviceNetworkReachable &&
                        connectionStore.activeClient() != null &&
                        pendingNow.any { entry ->
                            !entry.isCloud && (
                                !conn.isConnected ||
                                    if (!entry.instanceUuidOverride.isNullOrBlank()) {
                                        !conn.isLocalHostOnline(instanceId = entry.instanceUuidOverride, hostname = null)
                                    } else {
                                        conn.activeHost?.isOnline == false
                                    }
                                )
                        }
                    if (needsLocalRecoveryProbe) {
                        try {
                            connectionStore.probeHostReachability(
                                allowCrossHostFallback = false,
                                verifyEndToEnd = false,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Host still offline; replayPendingOutboxInternal will advance retryCount cleanly.
                        }
                    }

                    val cfg = settingsStore.state.value
                    replayPendingOutboxInternal(
                        modelId = cfg.selectedModelId,
                        effort = cfg.selectedEffort,
                        mode = cfg.selectedMode,
                        promotePersistentFailureToRetry = false,
                        incrementRetryOnSkippedUnreachable = true,
                    )
                    if (projectionStorage.loadPendingOutbox().isEmpty()) {
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun resolveWaitingInteraction(
        cascadeId: String,
        stepIndex: Int,
        decision: InteractionDecision,
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        stepOverride: CascadeStep? = null,
    ): CascadeUserInteractionPayload {
        val targetCid = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        if (targetCid.isNotBlank()) {
            clearNotificationStateForCascade(targetCid)
            conversationSyncStore.clearStepConfirmedWaiting(targetCid)
        }
        var resolvedStepIndex = stepIndex
        var resolvedStepOverride = stepOverride
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCloud = isSummaryCloudRuntime(targetCid, summary)
        val resolvedOrigin = instanceUuidOverride ?: summary?.originInstanceUuid
        if (resolvedStepOverride == null && targetCid.isNotBlank()) {
            val subagentWaitings = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[targetCid].orEmpty()
            val summaryWaitings = summary?.pendingWaitingSteps.orEmpty()
            val cached = chatStore.state.value.stepsByCascadeId[targetCid].orEmpty()
            val exactCached = cached.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.requestedInteraction != null
            } ?: subagentWaitings.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.effectiveRequestedInteraction != null
            } ?: summaryWaitings.firstOrNull {
                it.stepIndex == resolvedStepIndex && it.effectiveRequestedInteraction != null
            } ?: subagentWaitings.lastOrNull {
                it.isWaitingForUser && it.effectiveRequestedInteraction != null
            } ?: summaryWaitings.lastOrNull {
                it.isWaitingForUser && it.effectiveRequestedInteraction != null
            }
            if (exactCached != null && exactCached.isSubagentWaitingStep) {
                resolvedStepIndex = exactCached.stepIndex
                resolvedStepOverride = exactCached
            } else if (exactCached == null) {
                val refreshed = try {
                    forceSyncSteps(
                        cascadeId = targetCid,
                        knownStepCount = summary?.stepCount ?: 0,
                        isCloud = resolvedCloud,
                        instanceUuidOverride = resolvedOrigin,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    cached
                }
                val matched = refreshed.firstOrNull {
                    it.stepIndex == resolvedStepIndex && it.requestedInteraction != null
                } ?: refreshed.lastOrNull {
                    (it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED) &&
                        it.requestedInteraction != null
                } ?: refreshed.lastOrNull { it.requestedInteraction != null }
                if (matched != null) {
                    resolvedStepIndex = matched.stepIndex
                    resolvedStepOverride = matched
                }
            }
        }
        val client = connectionStore.activeClient()
        val summaryTrajectoryId = summary?.trajectoryId
        val dispatched = chatStore.resolveWaitingInteraction(
            client = client,
            cascadeId = cascadeId,
            stepIndex = resolvedStepIndex,
            decision = decision,
            workspaceUri = workspaceUri,
            instanceUuidOverride = resolvedOrigin,
            stepOverride = resolvedStepOverride,
            summaryTrajectoryId = summaryTrajectoryId,
            isCloud = resolvedCloud,
        )
        if (targetCid.isNotBlank()) {
            val resolvedKey = resolvedStepOverride?.waitingInteractionKey
                ?: "${dispatched.cascadeId}|${dispatched.effectiveTrajectoryId}|${dispatched.stepIndex}"
            conversationSyncStore.clearResolvedWaitingStep(
                cascadeId = targetCid,
                waitingInteractionKey = resolvedKey,
                targetCascadeId = dispatched.cascadeId,
            )
        }
        return dispatched
    }

    public fun waitingStepForConversation(cascadeId: String): CascadeStep? {
        if (cascadeId.isBlank()) return null
        val subagent = chatStore.state.value.pendingSubagentWaitingStepsByCascadeId[cascadeId]
            ?.lastOrNull { it.isWaitingForUser }
        if (subagent != null) return subagent
        val steps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        steps.lastOrNull { it.isWaitingForUser && it.effectiveRequestedInteraction != null }?.let { return it }
        steps.lastOrNull { it.isWaitingForUser }?.let { return it }
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        return summary?.pendingWaitingSteps?.lastOrNull { it.isWaitingForUser }
    }

    public fun isWaitingConversationQuestionOnly(summary: CascadeSummary): Boolean {
        val kind = waitingStepForConversation(summary.cascadeId)?.effectiveRequestedInteraction?.kind
            ?: return false
        return kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION ||
            kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ELICITATION
    }

    public fun waitingApprovalPreview(summary: CascadeSummary): String? {
        waitingStepForConversation(summary.cascadeId)?.let { step ->
            WaitingInteractionPreviewFormatter.formatPreview(step)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return summary.pendingInteractionTitle?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Resolves a pending approval for [cascadeId] directly from the Home screen without navigating
     * into the conversation. Returns `true` when approved/denied, or `false` when the pending
     * interaction requires manual reply (e.g. `ASK_QUESTION`) or could not be resolved.
     */
    @Throws(Throwable::class)
    public suspend fun resolveHomeApproval(
        cascadeId: String,
        allow: Boolean,
    ): Boolean {
        val targetCid = cascadeId.trim()
        if (targetCid.isEmpty()) return false
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCid)
        }
        val resolvedCid = summary?.cascadeId ?: targetCid
        val existingStep = waitingStepForConversation(resolvedCid)
        val existingKind = existingStep?.effectiveRequestedInteraction?.kind
        if (existingKind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION ||
            existingKind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ELICITATION
        ) {
            return false
        }
        if (isVerificationMode || connectionStore.activeClient() == null) {
            val stepIdx = existingStep?.stepIndex ?: (summary?.currentStepIndex ?: 0)
            chatStore.resolveWaitingInteractionLocally(resolvedCid, stepIndex = stepIdx, approved = allow)
            if (summary != null) {
                conversationSyncStore.upsertSummary(
                    summary.copy(
                        status = if (allow) CortexStepStatus.DONE else CortexStepStatus.CANCELLED,
                        statusSubtitle = if (allow) "Approved" else "Denied · Awaiting instructions",
                        pendingInteractionTitle = null,
                        pendingWaitingSteps = emptyList(),
                        blockedSubagentCount = 0,
                        updatedAtEpochMs = currentTimeMillis(),
                    ),
                )
            }
            return true
        }
        val resolvedStep = existingStep ?: run {
            val isCloud = isSummaryCloudRuntime(resolvedCid, summary)
            val refreshed = try {
                forceSyncSteps(
                    cascadeId = resolvedCid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = isCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
            refreshed.lastOrNull { it.isWaitingForUser && it.effectiveRequestedInteraction != null }
                ?: refreshed.lastOrNull { it.isWaitingForUser }
        } ?: return false
        val kind = resolvedStep.effectiveRequestedInteraction?.kind
        if (kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION ||
            kind == dev.antigravity.shared.model.RequestedInteraction.MemberKind.ELICITATION
        ) {
            return false
        }
        resolveWaitingInteraction(
            cascadeId = resolvedCid,
            stepIndex = resolvedStep.stepIndex,
            decision = if (allow) InteractionDecision.AllowOnce else InteractionDecision.Reject,
            workspaceUri = summary?.workspaceUri,
            instanceUuidOverride = summary?.originInstanceUuid,
            stepOverride = resolvedStep,
        )
        return true
    }

    @Throws(Throwable::class)
    public suspend fun cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isNotBlank()) {
            manuallyCancelledCascadeIds.update { it + cascadeId }
            lastNotifiedSignatureByCascadeId.update { prev ->
                prev.filterKeys { k -> k != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId) }
            }
        }
        optimisticSendActiveUntilMsByCascadeId.update { it - cascadeId }
        chatStore.cancelActiveTurn(
            client = connectionStore.activeClient(),
            cascadeId = cascadeId,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public fun setAppForeground(isForeground: Boolean) {
        isAppInForegroundState.value = isForeground
    }

    public fun clearNotificationStateForCascade(cascadeId: String) {
        if (cascadeId.isBlank()) return
        manuallyCancelledCascadeIds.update { prev ->
            prev.filterNot { it == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it, cascadeId) }.toSet()
        }
        lastNotifiedSignatureByCascadeId.update { prev ->
            prev.filterKeys { k -> k != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId) }
        }
    }

    private fun handleSummaryTransitions(
        transitions: List<SummaryStatusTransition>,
        isInitialSync: Boolean,
    ) {
        if (transitions.isNotEmpty()) {
            chatStore.syncSubagentWaitingStepsFromSummaries(transitions.map { it.updated })
        }
        if (isVerificationMode || isInitialSync || transitions.isEmpty()) return
        val appearance = settingsStore.state.value.appearance
        if (!appearance.notificationsEnabled) return
        val inForeground = isAppInForegroundState.value
        val activeCid = chatStore.state.value.activeCascadeId

        for ((previous, updated) in transitions) {
            if (updated.isArchived) continue
            val cid = updated.cascadeId
            if (cid.isBlank()) continue
            val effectivePrevStatus = previous?.status ?: if (
                updated.status == CortexStepStatus.WAITING || updated.status == CortexStepStatus.BLOCKED
            ) {
                CortexStepStatus.IN_PROGRESS
            } else {
                continue
            }

            val wasManual = manuallyCancelledCascadeIds.value.any {
                it == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it, cid)
            }
            if (wasManual && (
                updated.status == CortexStepStatus.CANCELLED ||
                    updated.status == CortexStepStatus.DONE ||
                    updated.status == CortexStepStatus.UNSPECIFIED
                )
            ) {
                manuallyCancelledCascadeIds.update { prev ->
                    prev.filterNot { it == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it, cid) }.toSet()
                }
            }

            val prevWaitingKeys = previous?.pendingWaitingSteps?.map { it.waitingInteractionKey }.orEmpty()
            val updatedWaitingKeys = updated.pendingWaitingSteps.map { it.waitingInteractionKey }
            val hasNewWaitingInteraction = updatedWaitingKeys.isNotEmpty() && updatedWaitingKeys != prevWaitingKeys

            val shouldNotify = NotificationTransitionPolicy.shouldNotify(
                previousStatus = effectivePrevStatus,
                newStatus = updated.status,
                wasManuallyCancelled = wasManual,
                notificationsEnabled = appearance.notificationsEnabled,
                suppressManualStopNotification = appearance.suppressManualStopNotification,
                hasNewWaitingInteraction = hasNewWaitingInteraction,
            )
            if (!shouldNotify) {
                if (updated.status != CortexStepStatus.WAITING && updated.status != CortexStepStatus.BLOCKED) {
                    lastNotifiedSignatureByCascadeId.update { prev ->
                        prev.filterKeys { k -> k != cid && !AntigravityCloudDetector.matchesCascadeIdentifier(k, cid) }
                    }
                }
                continue
            }

            val isViewingThisChat = inForeground &&
                activeCid.isNotBlank() &&
                (activeCid == cid || AntigravityCloudDetector.matchesCascadeIdentifier(activeCid, cid))
            if (isViewingThisChat) continue

            val waitingStep = chatStore.state.value.pendingWaitingStepsFor(cid).lastOrNull()
                ?: updated.pendingWaitingSteps.lastOrNull { it.isWaitingForUser }
            val pendingPreview = waitingStep?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                ?: updated.pendingInteractionTitle?.takeIf { it.isNotBlank() }

            val waitingKeySig = waitingStep?.waitingInteractionKey.orEmpty()
            val signature = "${updated.status.name}|${updated.stepCount}|$waitingKeySig|${pendingPreview.orEmpty()}"
            if (lastNotifiedSignatureByCascadeId.value[cid] == signature) {
                continue
            }
            lastNotifiedSignatureByCascadeId.update { it + (cid to signature) }

            val resolvedStepIndex = waitingStep?.stepIndex ?: maxOf(1, updated.currentStepIndex)
            val resolvedTotalSteps = maxOf(updated.totalSteps, resolvedStepIndex)
            val seq = notificationEventSeq.updateAndGet { it + 1L }
            val event = ConversationNotificationEvent(
                id = "notif-$cid-$seq",
                cascadeId = cid,
                title = updated.title.ifBlank { "Agent task" },
                previousStatus = effectivePrevStatus,
                newStatus = updated.status,
                stepIndex = resolvedStepIndex,
                totalSteps = resolvedTotalSteps,
                pendingActionPreview = pendingPreview,
                isApproval = updated.status == CortexStepStatus.WAITING || updated.status == CortexStepStatus.BLOCKED,
            )
            _notificationEvents.tryEmit(event)
        }
    }

    /**
     * Fetches the affected-file preview for undoing a user message at [userStepIndex]
     * (rewinding the trajectory to `userStepIndex - 1`, matching Antigravity Browser).
     */
    @Throws(Throwable::class)
    public suspend fun fetchRevertPreviewForUserMessage(
        cascadeId: String,
        userStepIndex: Int,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): RevertPreviewResult {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        return chatStore.fetchRevertPreview(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = userStepIndex - 1,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
    }

    /**
     * Undoes a user message at [userStepIndex] (sending `stepIndex = userStepIndex - 1` to
     * `LanguageServerService/RevertToCascadeStep` on Desktop or
     * `JetskiRemoteAgentProxyService/RevertCascadeToStep` on Cloud), restores the message text
     * into the composer draft for immediate edit-and-resend, and optimistically marks any running
     * summary idle with full rollback on failure.
     */
    @Throws(Throwable::class)
    public suspend fun revertToUserMessage(
        cascadeId: String,
        userStepIndex: Int,
        conversationOnly: Boolean = false,
        restoredDraftText: String? = null,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): Boolean {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val targetStep = chatStore.state.value.stepsByCascadeId[targetCascadeId]
            ?.firstOrNull { it.stepIndex == userStepIndex }
        val promptToRestore = restoredDraftText ?: targetStep?.userInput
        val previousSummaryStatus = summary?.status
        val shouldMarkIdle = previousSummaryStatus == CortexStepStatus.IN_PROGRESS ||
            previousSummaryStatus == CortexStepStatus.PENDING
        optimisticSendActiveUntilMsByCascadeId.update { it - targetCascadeId }
        if (shouldMarkIdle) {
            conversationSyncStore.updateSummaries { list ->
                list.map { item ->
                    if (item.cascadeId == targetCascadeId) item.copy(status = CortexStepStatus.DONE) else item
                }
            }
        }
        val succeeded = chatStore.revertToStep(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = userStepIndex - 1,
            conversationOnly = conversationOnly,
            restoredDraftText = promptToRestore,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
        if (!succeeded && shouldMarkIdle) {
            val statusToRestore = previousSummaryStatus ?: CortexStepStatus.IN_PROGRESS
            conversationSyncStore.updateSummaries { list ->
                list.map { item ->
                    if (item.cascadeId == targetCascadeId) item.copy(status = statusToRestore) else item
                }
            }
        }
        return succeeded
    }

    public fun dismissForkWarning() {
        chatStore.dismissForkWarning()
    }

    /**
     * Forks [cascadeId] from assistant step [forkAtStepIndex] into a new independent conversation
     * using `LanguageServerService/ForkConversation` (Desktop/Relay) or
     * `JetskiRemoteAgentProxyService/ForkConversation` (Cloud Direct), matching Antigravity Browser 2.38.0.
     *
     * On success, inserts an immediate summary stub for `result.newCascadeId`, pre-seeds forked steps,
     * and launches a background refresh so authoritative server metadata syncs cleanly.
     */
    @Throws(Throwable::class)
    public suspend fun forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): ForkConversationResult? {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }.trim()
        if (targetCascadeId.isEmpty()) return null
        val summary = syncState.value.summaries.firstOrNull {
            it.cascadeId == targetCascadeId ||
                AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCascadeId)
        }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val sourceWorkspaceUris = listOfNotNull(
            summary?.workspaceUri?.trim()?.takeIf { it.isNotEmpty() },
        )
        val result = chatStore.forkConversation(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            forkAtStepIndex = forkAtStepIndex,
            target = target,
            sourceWorkspaceUris = sourceWorkspaceUris,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        ) ?: return null

        val newId = result.newCascadeId.trim()
        if (newId.isEmpty()) return null

        val nowMs = currentTimeMillis()
        val resolvedWorkspaceUri = result.newWorkspaceUri.ifBlank { summary?.workspaceUri.orEmpty() }
        val resolvedProjectSlug = result.newWorkspaceName.ifBlank {
            summary?.projectSlug?.takeIf { it.isNotBlank() }
                ?: resolvedWorkspaceUri.substringAfterLast('/').ifBlank { "Workspace" }
        }
        val baseTitle = summary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Forked Conversation"
        val stubSummary = CascadeSummary(
            cascadeId = newId,
            title = baseTitle,
            projectSlug = resolvedProjectSlug,
            workspaceUri = resolvedWorkspaceUri,
            branchName = summary?.branchName.orEmpty().ifBlank { "main" },
            status = CortexStepStatus.DONE,
            stepCount = (if (result.forkedAtStepIndex >= 0) result.forkedAtStepIndex + 1 else (forkAtStepIndex + 1)).coerceAtLeast(1),
            updatedAtEpochMs = nowMs,
            relativeTimeLabel = "now",
            statusSubtitle = "Forked conversation",
            isUnread = false,
            modelLabel = summary?.modelLabel
                ?: settingsStore.state.value.selectedModel?.displayName
                ?: settingsStore.state.value.selectedModelId,
            isCloud = resolvedIsCloud,
            cloudProjectId = if (resolvedIsCloud) {
                result.newProjectId.ifBlank { summary?.cloudProjectId.orEmpty() }.takeIf { it.isNotBlank() }
            } else {
                summary?.cloudProjectId
            },
            localProjectId = if (!resolvedIsCloud) {
                result.newProjectId.ifBlank { summary?.localProjectId.orEmpty() }.takeIf { it.isNotBlank() }
            } else {
                summary?.localProjectId
            },
            originInstanceUuid = resolvedOriginUuid,
            originHostName = summary?.originHostName,
            lastUserViewTimeEpochMs = nowMs,
            permissionPreset = summary?.permissionPreset,
        )
        conversationSyncStore.updateSummaries { existing ->
            if (existing.any { it.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, newId) }) {
                existing
            } else {
                listOf(stubSummary) + existing
            }
        }
        if (resolvedIsCloud) {
            knownCloudCascadeIds.update { it + newId }
        }
        if (!isVerificationMode) {
            scope.launch {
                try {
                    refreshWorkspacesAndSummaries()
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    // Best-effort refresh; optimistic stub is already visible.
                }
            }
        }
        return result
    }

    public fun feedbackForStep(cascadeId: String, stepIndex: Int): MessageFeedbackKind? =
        chatStore.state.value.feedbackForStep("$cascadeId-$stepIndex")

    /**
     * Toggles thumbs-up / thumbs-down feedback for an assistant response step and dispatches
     * best-effort `RecordAnalyticsEvent` (`agent_response_feedback_submitted`) on live Desktop hosts.
     */
    @Throws(Throwable::class)
    public suspend fun submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String? = null,
        executionId: String = "",
        isCloudOverride: Boolean? = null,
        instanceUuidOverride: String? = null,
    ): MessageFeedbackKind? {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val summary = syncState.value.summaries.firstOrNull { it.cascadeId == targetCascadeId }
        val resolvedIsCloud = isCloudOverride ?: isSummaryCloudRuntime(targetCascadeId, summary)
        val resolvedOriginUuid = instanceUuidOverride ?: summary?.originInstanceUuid
        val step = chatStore.state.value.stepsByCascadeId[targetCascadeId]
            ?.firstOrNull { it.stepIndex == stepIndex }
        val resolvedModelName = modelName?.takeIf { it.isNotBlank() }
            ?: step?.recordedModelId?.takeIf { it.isNotBlank() }
            ?: settingsStore.state.value.selectedModelId
        return chatStore.submitStepFeedback(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            feedback = feedback,
            modelName = resolvedModelName,
            executionId = executionId,
            isCloud = resolvedIsCloud,
            instanceUuidOverride = resolvedOriginUuid,
        )
    }

    /**
     * Sets or clears explicit assistant step feedback (used by Swift bridge to stay 1:1 synchronized).
     */
    @Throws(Throwable::class)
    public suspend fun setStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { chatStore.state.value.activeCascadeId }
        val resolvedModelName = modelName.ifBlank {
            chatStore.state.value.stepsByCascadeId[targetCascadeId]
                ?.firstOrNull { it.stepIndex == stepIndex }
                ?.recordedModelId
                ?.takeIf { it.isNotBlank() }
                ?: settingsStore.state.value.selectedModelId
        }
        chatStore.setStepFeedback(
            client = connectionStore.activeClient(),
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            feedback = feedback,
            modelName = resolvedModelName,
            executionId = executionId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun replayPendingOutbox(
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    ): OutboxReplayResult = withContext(workDispatcher) {
        replayPendingOutboxInternal(
            modelId = modelId,
            effort = effort,
            mode = mode,
            promotePersistentFailureToRetry = false,
        )
    }

    @Throws(Throwable::class)
    public suspend fun replayPendingOutboxNow(
        modelId: String = settingsStore.state.value.selectedModelId,
        effort: ThinkingEffortLevel = settingsStore.state.value.selectedEffort,
        mode: CascadeExecutionMode = settingsStore.state.value.selectedMode,
    ): OutboxReplayResult = withContext(workDispatcher) {
        replayPendingOutboxInternal(
            modelId = modelId,
            effort = effort,
            mode = mode,
            promotePersistentFailureToRetry = true,
        )
    }

    internal suspend fun replayPendingOutboxInternal(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        promotePersistentFailureToRetry: Boolean,
        incrementRetryOnSkippedUnreachable: Boolean = false,
    ): OutboxReplayResult {
        val client = connectionStore.activeClient()
        if (client == null && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry) {
            return OutboxReplayResult(0)
        }
        val matchedModel = settingsStore.state.value.models.firstOrNull { it.containsModelId(modelId) }
        val resolvedModelId = matchedModel?.resolvedModelId(effort) ?: modelId
        val resolvedIsAlias = matchedModel?.resolvedIsModelAlias(effort) ?: !resolvedModelId.startsWith("MODEL_")
        val autoPinEnabled = workspaceStore.state.value.displayOptions.autoPinOnMessage
        val effectiveDelays = outboxBackoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS }
        val maxRetries = effectiveDelays.size.coerceAtLeast(1)
        var migratedWasOfflineDraft = false
        val migratedCascadeIds = LinkedHashMap<String, String>()
        val replayed = chatStore.replayPendingOutbox(
            client = client,
            modelId = resolvedModelId,
            effort = effort,
            mode = mode,
            isModelAlias = resolvedIsAlias,
            promotePersistentFailureToRetry = promotePersistentFailureToRetry,
            incrementRetryOnSkippedUnreachable = incrementRetryOnSkippedUnreachable,
            maxAutoRetries = maxRetries,
            backoffDelaysMs = effectiveDelays,
            shouldReplayEntry = { entry ->
                val liveConn = connectionStore.state.value
                if (!liveConn.isDeviceNetworkReachable) {
                    false
                } else if (entry.isCloud) {
                    !liveConn.hasPairedBackend || liveConn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
                } else {
                    if (!liveConn.hasPairedBackend) {
                        true
                    } else if (!entry.instanceUuidOverride.isNullOrBlank()) {
                        liveConn.isLocalHostOnline(instanceId = entry.instanceUuidOverride, hostname = null)
                    } else {
                        liveConn.isConnected && liveConn.activeHost?.isOnline != false
                    }
                }
            },
            unreachableReasonForEntry = { entry ->
                val liveConn = connectionStore.state.value
                when {
                    !liveConn.isDeviceNetworkReachable -> "No internet connection"
                    entry.isCloud -> "Antigravity Cloud is unreachable"
                    else -> {
                        val hostLabel = liveConn.availableRelayInstances
                            .firstOrNull { it.uuid == entry.instanceUuidOverride }?.name
                            ?: liveConn.activeHost?.hostname
                            ?: "Desktop host"
                        "$hostLabel is offline"
                    }
                }
            },
            onCascadeMigrated = { oldId, newId, isCloud ->
                if (oldId.isNotBlank() && newId.isNotBlank() && oldId != newId) {
                    migratedCascadeIds[oldId] = newId
                }
                if (oldId.startsWith("cas-") || oldId.startsWith("cascade-new-")) {
                    migratedWasOfflineDraft = true
                }
                conversationSyncStore.replaceCascadeId(oldId, newId)
                if (isCloud || oldId in knownCloudCascadeIds.value) {
                    knownCloudCascadeIds.update { (it - oldId) + newId }
                }
            },
            onEntryReplayed = { cid, isCloud ->
                if (isCloud) {
                    knownCloudCascadeIds.update { it + cid }
                }
                conversationSyncStore.protectSummaryTemporarily(cid)
                optimisticSendActiveUntilMsByCascadeId.update { it + (cid to (currentTimeMillis() + 60_000L)) }
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cid }
                val shouldPinReplayed = autoPinEnabled || (migratedWasOfflineDraft && existing?.isPinned == true)
                if (existing != null) {
                    conversationSyncStore.upsertSummary(
                        existing.copy(
                            status = CortexStepStatus.IN_PROGRESS,
                            statusSubtitle = "Running...",
                            updatedAtEpochMs = currentTimeMillis(),
                            isPinned = existing.isPinned || shouldPinReplayed,
                            hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || shouldPinReplayed,
                        )
                    )
                }
                if (shouldPinReplayed &&
                    !isVerificationMode &&
                    cid.isNotBlank() &&
                    !cid.startsWith("cas-") &&
                    !cid.startsWith("cascade-new-")
                ) {
                    conversationSyncStore.recordPendingPinOverride(cid, isPinned = true)
                    dispatchAutoPinWriteToBackend(
                        cascadeId = cid,
                        instanceUuidOverride = existing?.originInstanceUuid,
                        previousPinned = false,
                    )
                }
                if (!isVerificationMode && chatStore.state.value.activeCascadeId == cid) {
                    startLiveChatStream(cid)
                }
            },
            onEntryFailedPermanently = { failed ->
                val existing = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == failed.cascadeId }
                if (existing != null) {
                    val failedSummary = existing.copy(
                        status = CortexStepStatus.ERROR,
                        statusSubtitle = "Send failed · Tap to retry",
                        updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, failed.failedAtEpochMs),
                    )
                    conversationSyncStore.upsertSummary(failedSummary)
                    if (!isVerificationMode) {
                        conversationSyncStore.persistSummaryShard(connectionStore.state.value.activeHost, failedSummary)
                    }
                }
            },
        )
        return OutboxReplayResult(
            replayedCount = replayed,
            migratedCascadeIds = migratedCascadeIds.toMap(),
        )
    }

    @Throws(Throwable::class)
    public suspend fun listAutomations(includeAllOnlineLocalHosts: Boolean = true): List<AutomationItem>? =
        withContext(workDispatcher) {
            val client = awaitActiveClientIfConnecting() ?: return@withContext null
            client.listAutomations(includeAllOnlineLocalHosts = includeAllOnlineLocalHosts)
        }

    @Throws(Throwable::class)
    public suspend fun refreshAutomations(
        silent: Boolean = false,
        includeAllOnlineLocalHosts: Boolean? = null,
    ): List<AutomationItem> = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting() ?: return@withContext workspaceStore.state.value.automations
        val effectiveAllHosts = includeAllOnlineLocalHosts
            ?: (connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost)
        workspaceStore.refreshAutomations(
            client = client,
            silent = silent,
            includeAllOnlineLocalHosts = effectiveAllHosts,
        )
    }

    @Throws(Throwable::class)
    public suspend fun listCloudTriggerOptions(): CloudTriggerAuthState? = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting() ?: return@withContext null
        client.listCloudTriggerOptions()
    }

    @Throws(Throwable::class)
    public suspend fun renewCloudTriggerCredentials(
        triggerIds: List<String> = emptyList(),
    ): CloudTriggerRenewCredentialsResult? = withContext(workDispatcher) {
        val client = awaitActiveClientIfConnecting() ?: return@withContext null
        client.renewCloudTriggerCredentials(triggerIds = triggerIds)
    }

    @Throws(Throwable::class)
    public suspend fun beginCloudTriggerOAuthAuthorization(optionId: String? = null): String? {
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        val client = awaitActiveClientIfConnecting()
        return workspaceStore.beginCloudTriggerOAuthAuthorization(
            client = client,
            optionId = optionId,
        )
    }

    public fun resumeCloudTriggerOAuthPollingIfAwaiting() {
        if (!workspaceStore.state.value.isAwaitingCloudTriggerOAuthReturn) return
        if (cloudTriggerOAuthPollJob?.isActive == true) return
        cloudTriggerOAuthPollJob = scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                val effectiveAllHosts = connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
                workspaceStore.pollCloudTriggerOAuthCompletion(
                    client = client,
                    includeAllOnlineLocalHosts = effectiveAllHosts,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // OAuth polling errors are surfaced via workspaceStore state.
            }
        }
    }

    public fun cancelCloudTriggerOAuthPolling() {
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
    }

    @Throws(Throwable::class)
    public suspend fun renewAllCloudTriggerCredentials(): CloudTriggerRenewCredentialsResult? {
        val client = awaitActiveClientIfConnecting() ?: return null
        val effectiveAllHosts = connectionStore.state.value.selectedHostScope !is AgentsHostFilterScope.LocalHost
        return workspaceStore.renewCloudTriggerCredentials(
            client = client,
            triggerIds = emptyList(),
            includeAllOnlineLocalHosts = effectiveAllHosts,
        )
    }

    public fun clearCloudTriggerAuthNotice() {
        workspaceStore.clearCloudTriggerAuthNotice()
    }

    @Throws(Throwable::class)
    public suspend fun switchToRelayInstance(instance: RelayInstanceInfo) {
        hostSwitchGeneration += 1L
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null
        connectionStore.switchToRelayInstance(instance)
        reconcileSelectedProjectForScope(
            AgentsHostFilterScope.LocalHost(instance.uuid, instance.name),
        )
        val client = connectionStore.activeClient()
        val host = connectionStore.state.value.activeHost
        if (summaryStreamEnabled && client != null && host != null && host.isOnline) {
            startManagedSummaryStream(client, host)
            settingsStore.markPermissionsHostDisconnected()
            settingsStore.setLiveSlashCommands(null)
            lastSlashCommandsScopeKey = null
            scope.launch {
                try {
                    refreshModelCatalog(forceRefresh = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort model catalog refresh on host switch.
                }
            }
            scope.launch {
                try {
                    refreshSlashCommands(instanceUuidOverride = instance.uuid, force = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort live slash commands sync on host switch.
                }
            }
            scope.launch {
                try {
                    refreshPermissionSettings(instanceUuidOverride = instance.uuid)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort permission settings sync on host switch.
                }
            }
        } else {
            settingsStore.markPermissionsHostDisconnected()
            conversationSyncStore.stopSummarySubscriptionStream()
        }
        if (summaryStreamEnabled) {
            startForegroundConnectivityLoopIfNeeded()
        }
    }

    public fun selectHostScope(targetScope: AgentsHostFilterScope) {
        val previousScope = connectionStore.state.value.selectedHostScope
        connectionStore.selectHostScope(targetScope)
        reconcileSelectedProjectForScope(targetScope, isHostScopeSwitch = (previousScope != targetScope))
        if (isVerificationMode) return

        val connState = connectionStore.state.value
        if (!connState.hasPairedBackend && !connState.isConnected) return

        val generation = ++hostSwitchGeneration
        val stalePostConnect = postConnectSyncJob
        postConnectSyncJob = null
        stalePostConnect?.cancel()
        val staleHostSwitch = hostSwitchJob
        staleHostSwitch?.cancel()
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null
        hostSwitchJob = scope.launch {
            try {
                stalePostConnect?.join()
                staleHostSwitch?.join()
                if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                    return@launch
                }
                val client = connectionStore.activeClient() ?: return@launch
                if (targetScope is AgentsHostFilterScope.AntigravityCloud &&
                    connState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    connectionStore.clearDirectCloudNegativeCacheAndResetClient()
                }
                if (targetScope is AgentsHostFilterScope.LocalHost &&
                    connState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                ) {
                    val matchedRelay = connState.availableRelayInstances.firstOrNull {
                        it.uuid == targetScope.id || it.name == targetScope.name
                    }
                    val matchedHost = connState.knownHosts.firstOrNull {
                        it.instanceId == targetScope.id || it.hostname == targetScope.name
                    }
                    val initiallyOnline = connState.availableRelayInstances.isEmpty() && (matchedHost?.isOnline == true)
                    val targetInstance = matchedRelay ?: RelayInstanceInfo(
                        uuid = matchedHost?.instanceId ?: targetScope.id,
                        name = matchedHost?.hostname ?: targetScope.name,
                        version = matchedHost?.version.orEmpty(),
                        status = if (initiallyOnline) {
                            RelayInstanceStatus.CONNECTED
                        } else {
                            RelayInstanceStatus.DISCONNECTED
                        },
                    )
                    connectionStore.switchToRelayInstance(targetInstance)
                    if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                        return@launch
                    }
                    val nextHost = connectionStore.state.value.activeHost
                    if (summaryStreamEnabled && nextHost != null && nextHost.isOnline) {
                        startManagedSummaryStream(client, nextHost)
                    } else {
                        conversationSyncStore.stopSummarySubscriptionStream()
                    }
                }
                if (!isActive || hostSwitchGeneration != generation || !connectionStore.state.value.hasPairedBackend) {
                    return@launch
                }
                refreshWorkspacesAndSummaries(
                    hostScope = targetScope,
                    skipRelayListRefresh = false,
                )
                if (isActive && hostSwitchGeneration == generation) {
                    val latestConn = connectionStore.state.value
                    val shouldRefreshModels = (targetScope is AgentsHostFilterScope.AntigravityCloud &&
                        latestConn.isCloudOnline && !latestConn.requiresCloudSignIn) ||
                        (targetScope !is AgentsHostFilterScope.AntigravityCloud &&
                            (latestConn.isConnected || latestConn.hasAnyOnlineLocalHost || latestConn.isCloudOnlyOnline))
                    if (shouldRefreshModels) {
                        try {
                            refreshModelCatalog(forceRefresh = false)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort model catalog alignment on host scope switch.
                        }
                    }
                }
                if (summaryStreamEnabled) {
                    startForegroundConnectivityLoopIfNeeded()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort scoped refresh; offline hosts preserve their cached shards and status.
            }
        }
    }

    internal suspend fun awaitPendingHostScopeJobs() {
        awaitBackgroundSyncJobsForTesting()
    }

    /**
     * Records an explicit user project selection for the active host scope and persists it across
     * cold launches, offline restores, and Cloud Relay reconnects.
     */
    public fun selectProjectForCurrentScope(projectId: String) {
        val trimmed = projectId.trim()
        val normalized = if (AntigravityCloudDetector.isExplicitNoProjectSelection(trimmed)) {
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        } else {
            trimmed
        }
        workspaceStore.selectProject(
            projectId = normalized,
            hostScope = connectionStore.state.value.selectedHostScope,
            persist = true,
            isFallback = false,
        )
    }

    public fun reconcileSelectedProjectForScope(
        targetScope: AgentsHostFilterScope,
        isHostScopeSwitch: Boolean = false,
    ) {
        val currentId = workspaceStore.state.value.selectedProjectId
        if (AntigravityCloudDetector.isExplicitNoProjectSelection(currentId)) {
            if (currentId != AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME) {
                workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return
        }
        val connState = connectionStore.state.value
        val isCloudOnlyAllHosts = targetScope is AgentsHostFilterScope.AllHosts && connState.isCloudOnlyOnline
        val combined = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        val scopedNonEmpty = combined.filter { project ->
            !project.isNoProject && conversationSyncStore.projectMatchesHostScope(
                project = project,
                hostScope = targetScope,
                knownLocalHosts = connState.knownHosts,
                activeHost = connState.activeHost,
            )
        }

        fun findMatchingProject(rawId: String): ProjectWorkspace? {
            val trimmed = rawId.trim()
            if (trimmed.isEmpty() || AntigravityCloudDetector.isNoProjectSlug(trimmed)) return null
            scopedNonEmpty.firstOrNull { it.id == trimmed }?.let { return it }
            val wantCloud = trimmed.lowercase().startsWith("cloud:")
            val stripped = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
            if (stripped.isEmpty()) return null
            val runtimeMatches = scopedNonEmpty.filter {
                (it.runtime == ProjectRuntimeTarget.CLOUD) == wantCloud &&
                    it.name.equals(stripped, ignoreCase = true)
            }
            if (runtimeMatches.size == 1) return runtimeMatches[0]
            if (!trimmed.lowercase().startsWith("host:") && !wantCloud) {
                val nameMatches = scopedNonEmpty.filter { it.name.equals(stripped, ignoreCase = true) }
                if (nameMatches.size == 1) return nameMatches[0]
            }
            return null
        }

        val currentMatched = findMatchingProject(currentId)
        val isFallback = workspaceStore.isUsingFallbackProjectSelection()
        val currentUsableInScope = currentMatched != null &&
            (!isCloudOnlyAllHosts || currentMatched.runtime == ProjectRuntimeTarget.CLOUD || (!isFallback && !isHostScopeSwitch))
        if (!isHostScopeSwitch && !isFallback && currentUsableInScope && currentMatched != null) {
            if (currentMatched.id != currentId) {
                workspaceStore.selectProject(
                    projectId = currentMatched.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return
        }

        val persistedId = workspaceStore.persistedProjectIdForScope(targetScope)
        if (!persistedId.isNullOrBlank()) {
            if (AntigravityCloudDetector.isExplicitNoProjectSelection(persistedId)) {
                workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
                return
            }
            val persistedMatch = findMatchingProject(persistedId)
            if (persistedMatch != null &&
                (!isCloudOnlyAllHosts || persistedMatch.runtime == ProjectRuntimeTarget.CLOUD)
            ) {
                workspaceStore.selectProject(
                    projectId = persistedMatch.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = false,
                )
                return
            }
        }

        if (currentUsableInScope && currentMatched != null) {
            if (currentMatched.id != currentId) {
                workspaceStore.selectProject(
                    projectId = currentMatched.id,
                    hostScope = targetScope,
                    persist = false,
                    isFallback = isFallback,
                )
            }
            return
        }

        val preferred = if (isCloudOnlyAllHosts) {
            scopedNonEmpty.firstOrNull { it.runtime == ProjectRuntimeTarget.CLOUD }
        } else {
            scopedNonEmpty.firstOrNull()
        }
        workspaceStore.selectProject(
            projectId = preferred?.id.orEmpty(),
            hostScope = targetScope,
            persist = false,
            isFallback = true,
        )
    }

    public fun markAllConversationsRead() {
        conversationSyncStore.markAllRead()
    }

    public fun setAutoPinOnMessage(enabled: Boolean) {
        workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = enabled) }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationPinned(
        cascadeId: String,
        isPinned: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val previousPinned = existing?.isPinned ?: !isPinned
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setPinned(cascadeId, isPinned = isPinned, recordOverride = true)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.pinCascade(
                cascadeId = cascadeId,
                isPinned = isPinned,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            conversationSyncStore.clearPendingPinOverride(cascadeId)
            conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
            throw e
        }
    }

    private fun dispatchAutoPinWriteToBackend(
        cascadeId: String,
        instanceUuidOverride: String?,
        previousPinned: Boolean,
    ) {
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.CONVERSATION_ANNOTATIONS,
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        conversationSyncStore.clearPendingPinOverride(cascadeId)
                        conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
                    },
                ) { rpc ->
                    rpc.pinCascade(
                        cascadeId = cascadeId,
                        isPinned = true,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportCapabilityError(e.message ?: "Failed to update pin state")
            }
        }
    }

    private fun dispatchConversationPermissionAnnotationWrite(
        cascadeId: String,
        preset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
    ) {
        scope.launch {
            try {
                val client = awaitActiveClientIfConnecting() ?: return@launch
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.CONVERSATION_ANNOTATIONS,
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        settingsStore.recordConversationPermissionOverride(cascadeId, null)
                        conversationSyncStore.setPermissionPreset(cascadeId, null)
                    },
                ) { rpc ->
                    rpc.setConversationPermissionPresetAnnotation(
                        cascadeId = cascadeId,
                        preset = preset,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportCapabilityError(e.message ?: "Failed to sync conversation permission preset")
            }
        }
    }

    public fun toggleConversationPinned(cascadeId: String) {
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val previousPinned = existing?.isPinned ?: false
        val nextPinned = !previousPinned
        conversationSyncStore.setPinned(cascadeId, isPinned = nextPinned, recordOverride = true)
        if (!isVerificationMode && (connectionStore.state.value.isConnected || connectionStore.state.value.hasPairedBackend)) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        onUnsupported = ::reportCapabilityError,
                        rollback = {
                            conversationSyncStore.clearPendingPinOverride(cascadeId)
                            conversationSyncStore.setPinned(cascadeId, isPinned = previousPinned, recordOverride = false)
                        },
                    ) { rpc ->
                        rpc.pinCascade(
                            cascadeId = cascadeId,
                            isPinned = nextPinned,
                            instanceUuidOverride = existing?.originInstanceUuid,
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportCapabilityError(e.message ?: "Failed to update pin state")
                }
            }
        }
    }

    public fun isProjectPinned(projectId: String): Boolean =
        workspaceStore.isProjectPinned(projectId)

    public fun toggleProjectPinned(projectId: String) {
        workspaceStore.toggleProjectPinned(projectId = projectId, persist = !isVerificationMode)
    }

    @Throws(Throwable::class)
    public suspend fun renameConversationRemote(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String? = null,
    ) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.renameConversation(cascadeId, trimmed)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.renameCascade(
                cascadeId = cascadeId,
                newTitle = trimmed,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun renameConversation(cascadeId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.renameConversation(cascadeId, trimmed)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        onUnsupported = ::reportCapabilityError,
                        rollback = { conversationSyncStore.upsertSummary(existing) },
                    ) { rpc ->
                        rpc.renameCascade(
                            cascadeId = cascadeId,
                            newTitle = trimmed,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportCapabilityError(e.message ?: "Failed to rename conversation")
                }
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationUnread(
        cascadeId: String,
        isUnread: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val previousUnread = existing?.isUnread ?: !isUnread
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = isUnread, recordOverride = true)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.setCascadeUnread(
                cascadeId = cascadeId,
                isUnread = isUnread,
                updatedAtEpochMs = existing?.updatedAtEpochMs,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            conversationSyncStore.clearPendingUnreadOverride(cascadeId)
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            } else {
                conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = previousUnread, recordOverride = false)
            }
            throw e
        }
    }

    public fun toggleConversationUnread(cascadeId: String) {
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val nextUnread = !(existing?.isUnread ?: false)
        conversationSyncStore.setUnread(cascadeId = cascadeId, isUnread = nextUnread, recordOverride = true)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        onUnsupported = ::reportCapabilityError,
                        rollback = {
                            conversationSyncStore.clearPendingUnreadOverride(cascadeId)
                            conversationSyncStore.upsertSummary(existing)
                        },
                    ) { rpc ->
                        rpc.setCascadeUnread(
                            cascadeId = cascadeId,
                            isUnread = nextUnread,
                            updatedAtEpochMs = existing.updatedAtEpochMs,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportCapabilityError(e.message ?: "Failed to update unread state")
                }
            }
        }
    }

    public fun stopConversation(cascadeId: String) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.markConversationCancelled(cascadeId)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        scope.launch {
            try {
                if (isVerificationMode || !canDispatch) {
                    chatStore.cancelActiveTurn(client = null, cascadeId = cascadeId)
                    return@launch
                }
                val client = awaitActiveClientIfConnecting()
                if (client == null) {
                    chatStore.cancelActiveTurn(client = null, cascadeId = cascadeId)
                    return@launch
                }
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.BACKGROUND_TASK_CONTROL,
                    onUnsupported = ::reportCapabilityError,
                    rollback = {
                        if (existing != null) {
                            conversationSyncStore.upsertSummary(existing)
                        }
                    },
                ) { rpc ->
                    chatStore.cancelActiveTurn(
                        client = rpc,
                        cascadeId = cascadeId,
                        instanceUuidOverride = existing?.originInstanceUuid,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportCapabilityError(e.message ?: "Failed to stop conversation")
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationArchivedRemote(
        cascadeId: String,
        isArchived: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.setArchived(cascadeId = cascadeId, isArchived = isArchived)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.archiveCascade(
                cascadeId = cascadeId,
                isArchived = isArchived,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun setConversationArchived(cascadeId: String, isArchived: Boolean) {
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.setArchived(cascadeId = cascadeId, isArchived = isArchived)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        onUnsupported = ::reportCapabilityError,
                        rollback = { conversationSyncStore.upsertSummary(existing) },
                    ) { rpc ->
                        rpc.archiveCascade(
                            cascadeId = cascadeId,
                            isArchived = isArchived,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportCapabilityError(e.message ?: if (isArchived) "Failed to archive conversation" else "Failed to unarchive conversation")
                }
            }
        }
    }

    public fun archiveConversation(cascadeId: String) {
        setConversationArchived(cascadeId = cascadeId, isArchived = true)
    }

    @Throws(Throwable::class)
    public suspend fun deleteConversationRemote(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        val resolvedUuid = instanceUuidOverride ?: existing?.originInstanceUuid
        conversationSyncStore.deleteConversation(cascadeId)
        chatStore.removeDraftForCascade(cascadeId)
        if (isVerificationMode) return
        val client = awaitActiveClientIfConnecting() ?: return
        try {
            client.deleteCascade(
                cascadeId = cascadeId,
                instanceUuidOverride = resolvedUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (existing != null) {
                conversationSyncStore.upsertSummary(existing)
            }
            throw e
        }
    }

    public fun deleteConversation(cascadeId: String) {
        val existing = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        }
        conversationSyncStore.deleteConversation(cascadeId)
        chatStore.removeDraftForCascade(cascadeId)
        val conn = connectionStore.state.value
        val canDispatch = conn.isConnected || conn.hasPairedBackend || (existing?.isCloud == true && conn.isCloudOnline)
        if (!isVerificationMode && existing != null && canDispatch) {
            scope.launch {
                try {
                    val client = awaitActiveClientIfConnecting() ?: return@launch
                    performLiveCapabilityWrite(
                        client = client,
                        capability = HostCapability.CONVERSATION_ANNOTATIONS,
                        onUnsupported = ::reportCapabilityError,
                        rollback = { conversationSyncStore.upsertSummary(existing) },
                    ) { rpc ->
                        rpc.deleteCascade(
                            cascadeId = cascadeId,
                            instanceUuidOverride = existing.originInstanceUuid,
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    reportCapabilityError(e.message ?: "Failed to delete conversation")
                }
            }
        }
    }

    /**
     * Deletes an automation (local Desktop sidecar or Cloud trigger) and immediately refreshes
     * both automations and conversation summaries so deleted Cloud Trigger conversations are
     * evicted from search/home instead of lingering in cache.
     */
    @Throws(Throwable::class)
    public suspend fun deleteAutomation(automationId: String) {
        val target = workspaceStore.state.value.automations.firstOrNull { it.id == automationId }
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        workspaceStore.deleteAutomation(client = rpc, automationId = automationId)
        if (isVerificationMode || rpc == null) return
        // If `workspaceStore.deleteAutomation` rolled back on RPC failure, skip post-delete sync.
        if (workspaceStore.state.value.automations.any { it.id == automationId }) return
        val isCloudTrigger = target != null && DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId = target.id,
            originInstanceUuid = target.originInstanceUuid,
        )
        if (isCloudTrigger) {
            val linkedCid = target.lastRunCascadeId?.trim().orEmpty()
            if (linkedCid.isNotEmpty()) {
                conversationSyncStore.removeSummary(linkedCid)
            }
        }
        try {
            refreshAutomations(silent = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-delete automation list refresh
        }
        try {
            refreshWorkspacesAndSummaries(
                hostScope = if (isCloudTrigger) AgentsHostFilterScope.AntigravityCloud else null,
                skipRelayListRefresh = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort post-delete conversation list refresh
        }
    }

    private val trackedActiveLiveIds: MutableSet<String> = mutableSetOf()
    private val completedWhileAwayLiveIds: MutableSet<String> = mutableSetOf()
    private val liveRunStartEpochByCascadeId: MutableMap<String, Long> = mutableMapOf()

    /**
     * Returns true when at least one non-archived conversation on a currently reachable host
     * (or any conversation in offline ESDD verification mode) is actively running or awaiting approval.
     */
    public fun hasActiveLiveTasks(): Boolean {
        val summaries = conversationSyncStore.state.value.summaries
        return summaries.any { summary ->
            !summary.isArchived &&
                (isVerificationMode || isHostOnlineForSummary(summary)) &&
                (
                    summary.status == CortexStepStatus.WAITING ||
                        summary.status == CortexStepStatus.BLOCKED ||
                        summary.status == CortexStepStatus.IN_PROGRESS ||
                        summary.status == CortexStepStatus.PENDING
                    )
        }
    }

    internal fun hasActiveCloudLiveTasks(): Boolean {
        val summaries = conversationSyncStore.state.value.summaries
        return summaries.any { summary ->
            !summary.isArchived &&
                summary.isCloud &&
                (isVerificationMode || isHostOnlineForSummary(summary)) &&
                (
                    summary.status == CortexStepStatus.WAITING ||
                        summary.status == CortexStepStatus.BLOCKED ||
                        summary.status == CortexStepStatus.IN_PROGRESS ||
                        summary.status == CortexStepStatus.PENDING
                    )
        }
    }

    /**
     * Returns true when active live tasks require full local+cloud polling at [ConnectionPowerPolicy.activeLiveSyncIntervalSeconds]
     * (Direct LAN, unhealthy summary push stream, or multi-host Cloud Relay exceeding the 2-stream cap).
     * When Cloud Relay has a healthy `JetboxSubscribeToSummaries` push stream covering all reachable local hosts,
     * active local runs receive real-time push deltas without firing heavy 10s `GetAllCascadeTrajectories` snapshots.
     */
    internal fun needsActiveLocalFullSyncPolling(
        isRelay: Boolean,
        streamHealthy: Boolean,
        reachableLocalCount: Int,
    ): Boolean {
        if (!hasActiveLiveTasks()) return false
        if (!isRelay) return true
        return !streamHealthy || reachableLocalCount > 2
    }

    /**
     * Performs a lightweight summary reconciliation for active live progress surfaces
     * (Android `AgentProgressForegroundService` and iOS Dynamic Island background grace window)
     * and returns the refreshed [LiveProgressSnapshot].
     */
    @Throws(Throwable::class)
    public suspend fun refreshActiveLiveProgressIfNeeded(): LiveProgressSnapshot? {
        if (isVerificationMode) return liveProgressSnapshot()
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend || !conn.isDeviceNetworkReachable || connectionStore.activeClient() == null) {
            return liveProgressSnapshot()
        }
        val activeHost = conn.activeHost
        try {
            if (conn.isConnected && activeHost?.isOnline == true) {
                refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
            } else if (conn.isCloudOnline && !conn.requiresCloudSignIn) {
                refreshWorkspacesAndSummaries(
                    hostScope = AgentsHostFilterScope.AntigravityCloud,
                    skipRelayListRefresh = true,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort live progress reconciliation; preserve last known snapshot on transient hiccup.
        }
        return liveProgressSnapshot()
    }

    /**
     * Clears the "completed while away" counter once the user returns to the foreground app,
     * keeping currently active runs on reachable hosts tracked so future background transitions stay accurate.
     */
    public fun markLiveTasksAcknowledged() {
        completedWhileAwayLiveIds.clear()
        val summaries = conversationSyncStore.state.value.summaries
        val activeNow = summaries.filter {
            !it.isArchived &&
                (isVerificationMode || isHostOnlineForSummary(it)) &&
                (
                    it.status == CortexStepStatus.WAITING ||
                        it.status == CortexStepStatus.BLOCKED ||
                        it.status == CortexStepStatus.IN_PROGRESS ||
                        it.status == CortexStepStatus.PENDING
                    )
        }.map { it.cascadeId }.toSet()
        trackedActiveLiveIds.clear()
        trackedActiveLiveIds.addAll(activeNow)
        val now = currentTimeMillis()
        activeNow.forEach { id -> liveRunStartEpochByCascadeId.getOrPut(id) { now } }
        liveRunStartEpochByCascadeId.keys.retainAll(activeNow)
    }

    public fun liveProgressSnapshot(): LiveProgressSnapshot? {
        val summaries = conversationSyncStore.state.value.summaries
        if (summaries.isEmpty()) return null

        val nonArchived = summaries.filter { !it.isArchived }
        val eligible = if (isVerificationMode) {
            nonArchived
        } else {
            nonArchived.filter { isHostOnlineForSummary(it) }
        }
        val waitingSummaries = eligible.filter {
            it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
        }
        val runningSummaries = eligible.filter {
            it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING
        }

        val nowMs = currentTimeMillis()
        val activeNowIds = (waitingSummaries + runningSummaries).map { it.cascadeId }.toSet()
        for (id in activeNowIds) {
            trackedActiveLiveIds.add(id)
            completedWhileAwayLiveIds.remove(id)
            liveRunStartEpochByCascadeId.getOrPut(id) { nowMs }
        }
        val summaryById = eligible.associateBy { it.cascadeId }
        val newlyFinishedIds = trackedActiveLiveIds.filter { it !in activeNowIds }
        for (finishedId in newlyFinishedIds) {
            trackedActiveLiveIds.remove(finishedId)
            liveRunStartEpochByCascadeId.remove(finishedId)
            val finishedSummary = summaryById[finishedId]
            if (finishedSummary != null && finishedSummary.status != CortexStepStatus.CANCELLED) {
                completedWhileAwayLiveIds.add(finishedId)
            }
        }

        if (!isVerificationMode && eligible.isEmpty()) {
            return null
        }

        val completedCount = completedWhileAwayLiveIds.count { summaryById.containsKey(it) }
            .let { trackedDone ->
                if (trackedDone > 0) {
                    trackedDone
                } else if (isVerificationMode) {
                    eligible.count {
                        it.isUnread && (it.status == CortexStepStatus.DONE || it.status == CortexStepStatus.UNSPECIFIED)
                    }
                } else {
                    0
                }
            }

        val activeId = chatStore.state.value.activeCascadeId
        val target = if (isVerificationMode) {
            eligible.firstOrNull { it.cascadeId == activeId }
                ?: waitingSummaries.firstOrNull()
                ?: runningSummaries.firstOrNull()
                ?: eligible.firstOrNull()
                ?: summaries.first()
        } else {
            waitingSummaries.firstOrNull { it.cascadeId == activeId }
                ?: waitingSummaries.firstOrNull()
                ?: runningSummaries.firstOrNull { it.cascadeId == activeId }
                ?: runningSummaries.firstOrNull()
                ?: eligible.firstOrNull { it.cascadeId in completedWhileAwayLiveIds }
                ?: eligible.firstOrNull { it.cascadeId == activeId }
                ?: eligible.firstOrNull()
                ?: summaries.first()
        }

        val steps = chatStore.state.value.stepsByCascadeId[target.cascadeId].orEmpty()
        val waitingStep = steps.lastOrNull { it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED }
        val taskBoundary = steps.lastOrNull { (it.taskBoundary?.totalCount ?: 0) > 0 }?.taskBoundary
            ?: steps.lastOrNull { it.taskBoundary != null }?.taskBoundary

        val phase = when {
            waitingStep != null || target.status == CortexStepStatus.WAITING || target.status == CortexStepStatus.BLOCKED ->
                LiveProgressPhase.WAITING_APPROVAL
            target.status == CortexStepStatus.IN_PROGRESS || target.status == CortexStepStatus.PENDING ->
                LiveProgressPhase.RUNNING
            else ->
                LiveProgressPhase.COMPLETED
        }

        val pendingCommand = waitingStep?.runCommand?.proposedCommandLine
            ?: waitingStep?.runCommand?.commandLine
            ?: waitingStep?.requestedInteraction?.runCommand?.proposedCommandLine
            ?: target.pendingInteractionTitle

        val hasTaskBoundaryTotal = (taskBoundary?.totalCount ?: 0) > 0
        val hasSummaryDeterminateTotal = target.totalSteps > target.currentStepIndex && target.totalSteps > 0
        val (currentStep, totalSteps) = when {
            hasTaskBoundaryTotal -> {
                val total = taskBoundary!!.totalCount.coerceAtLeast(1)
                val current = taskBoundary.completedCount.coerceIn(0, total)
                current to total
            }
            hasSummaryDeterminateTotal -> {
                target.currentStepIndex.coerceAtLeast(1) to target.totalSteps
            }
            else -> {
                // Open-ended execution: no fixed step total exists; emit `totalSteps = 0`.
                val executed = (if (target.stepCount > 0) target.stepCount else target.currentStepIndex).coerceAtLeast(1)
                executed to 0
            }
        }
        val startedAtMs = liveRunStartEpochByCascadeId[target.cascadeId] ?: 0L
        val elapsedSeconds = parseElapsedSeconds(taskBoundary?.elapsedLabel).let { parsed ->
            if (parsed > 0) parsed else if (startedAtMs > 0L) ((nowMs - startedAtMs) / 1000L).toInt().coerceAtLeast(1) else 0
        }

        val multiAgentItems = eligible
            .sortedWith(
                compareBy<CascadeSummary> {
                    when (it.status) {
                        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> 0
                        CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> 1
                        else -> 2
                    }
                }
            )
            .take(4)
            .map { summary ->
                val itemPhase = when (summary.status) {
                    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> LiveProgressPhase.WAITING_APPROVAL
                    CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> LiveProgressPhase.RUNNING
                    else -> LiveProgressPhase.COMPLETED
                }
                val trailing = when (itemPhase) {
                    LiveProgressPhase.WAITING_APPROVAL -> "Approve"
                    LiveProgressPhase.COMPLETED ->
                        if (summary.totalAdditions == 0 && summary.totalDeletions == 0) {
                            "Done"
                        } else {
                            "+${summary.totalAdditions} -${summary.totalDeletions}"
                        }
                    LiveProgressPhase.RUNNING ->
                        if (summary.totalSteps > summary.currentStepIndex && summary.totalSteps > 0) {
                            "${summary.currentStepIndex}/${summary.totalSteps}"
                        } else {
                            "Running"
                        }
                }
                LiveProgressAgentSummary(
                    id = summary.cascadeId,
                    title = summary.title,
                    subtitle = "${summary.projectSlug} · ${summary.originHostName ?: "Desktop"}",
                    phase = itemPhase,
                    trailingLabel = trailing,
                )
            }

        return LiveProgressSnapshot(
            cascadeId = target.cascadeId,
            cascadeTitle = target.title,
            hostName = target.originHostName ?: connectionStore.state.value.activeHost?.hostname ?: "Desktop",
            workspaceName = target.projectSlug.ifBlank { "workspace" },
            branchName = target.branchName.ifBlank { "main" },
            phase = phase,
            currentStepIndex = currentStep,
            totalSteps = totalSteps,
            activeToolAction = target.statusSubtitle.ifBlank { taskBoundary?.taskStatus ?: target.status.displayBadgeText },
            pendingApprovalCommand = pendingCommand,
            elapsedSeconds = elapsedSeconds,
            additions = target.totalAdditions,
            deletions = target.totalDeletions,
            multiAgentItems = multiAgentItems,
            runningTaskCount = runningSummaries.size,
            waitingTaskCount = waitingSummaries.size,
            completedTaskCount = completedCount,
            startedAtEpochMs = startedAtMs,
            lastUpdatedAtEpochMs = nowMs,
        )
    }

    public fun projectMatchesHostScope(
        project: ProjectWorkspace,
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
    ): Boolean {
        val connState = connectionStore.state.value
        return conversationSyncStore.projectMatchesHostScope(
            project = project,
            hostScope = hostScope,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun summaryMatchesHostScope(
        summary: CascadeSummary,
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
    ): Boolean {
        val connState = connectionStore.state.value
        return conversationSyncStore.summaryMatchesHostScope(
            summary = summary,
            hostScope = hostScope,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun filteredProjects(
        hostScope: AgentsHostFilterScope = connectionStore.state.value.selectedHostScope,
        excludeNoProject: Boolean = true,
    ): List<ProjectWorkspace> {
        val connState = connectionStore.state.value
        val combined = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .distinctBy { it.id }
        return combined.filter { project ->
            if (excludeNoProject && project.isNoProject) return@filter false
            conversationSyncStore.projectMatchesHostScope(
                project = project,
                hostScope = hostScope,
                knownLocalHosts = connState.knownHosts,
                activeHost = connState.activeHost,
            )
        }
    }

    public fun filteredSummaries(
        quickFilter: AgentsQuickFilter = AgentsQuickFilter.ALL,
        searchQuery: String = "",
        includeArchived: Boolean = false,
    ): List<CascadeSummary> {
        val connState = connectionStore.state.value
        return conversationSyncStore.filteredSummaries(
            hostScope = connState.selectedHostScope,
            quickFilter = quickFilter,
            searchQuery = searchQuery,
            includeArchived = includeArchived,
            knownLocalHosts = connState.knownHosts,
            activeHost = connState.activeHost,
        )
    }

    public fun parseMarkdown(markdown: String): List<MarkdownBlock> =
        chatStore.parseMarkdown(markdown)

    public fun markPullRequestOpenedExternally(pr: GitHubPullRequestInfo) {
        externallyOpenedPrKeys.update { it + pr.canonicalKey }
    }

    @Throws(Throwable::class)
    public suspend fun resolveGitHubPullRequests(
        pullRequests: List<GitHubPullRequestInfo>,
        forceRefresh: Boolean = false,
    ): List<GitHubPullRequestInfo> = withContext(workDispatcher) {
        if (pullRequests.isEmpty()) return@withContext emptyList()
        if (isVerificationMode) {
            return@withContext pullRequests.map { orchestrationStore.state.value.resolvedPullRequest(it) }
        }
        val resolved = effectiveGithubPrStatusClient.resolveAll(
            pullRequests = pullRequests,
            forceRefresh = forceRefresh,
        )
        orchestrationStore.recordResolvedPullRequests(resolved)
        resolved.map { orchestrationStore.state.value.resolvedPullRequest(it) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshConversationOverview(
        cascadeId: String,
        forceRefreshPullRequests: Boolean = true,
    ): ConversationOverviewSnapshot {
        val activeSteps = chatStore.state.value.stepsByCascadeId[cascadeId].orEmpty()
        val extractedFromSteps = extractPullRequestsFromSteps(activeSteps)
        if (!isVerificationMode) {
            val client = connectionStore.activeClient()
            reviewStore.hydrateFromStepsIfEmpty(activeSteps)
            val artifacts = reviewStore.refreshArtifacts(
                client = client,
                cascadeId = cascadeId,
                fallbackSteps = activeSteps,
            )
            val matchedSummary = conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            val diffs = reviewStore.refreshTurnDiff(
                client = client,
                cascadeId = cascadeId,
                fallbackSteps = activeSteps,
                instanceUuidOverride = matchedSummary?.originInstanceUuid,
                isCloudHint = matchedSummary?.isCloud == true,
            ).ifEmpty {
                FilePatchDiff.synthesizeFromSteps(activeSteps)
            }
            val snapshot = ConversationOverviewSnapshot(
                goals = emptyList(),
                activeSubagents = emptyList(),
                backgroundTasks = emptyList(),
                linkedPullRequests = extractedFromSteps,
                changedFilesCount = diffs.size,
                totalAdditions = diffs.sumOf { it.additions.coerceAtLeast(0) },
                totalDeletions = diffs.sumOf { it.deletions.coerceAtLeast(0) },
                modifiedFiles = diffs.map { it.filePath },
                artifacts = artifacts,
                documentLinks = emptyList(),
            )
            orchestrationStore.updateLiveOverview(snapshot)
            val allPrs = collectUniquePullRequests(
                orchestrationStore.state.value.overview.linkedPullRequests,
                extractedFromSteps,
            )
            if (allPrs.isNotEmpty()) {
                resolveGitHubPullRequests(allPrs, forceRefresh = forceRefreshPullRequests)
            }
        }
        return orchestrationStore.state.value.overview
    }

    @Throws(Throwable::class)
    public suspend fun refreshTrackedPullRequestStatuses(forceRefresh: Boolean = false) {
        if (isVerificationMode) return
        val opened = externallyOpenedPrKeys.value
        if (opened.isNotEmpty()) {
            externallyOpenedPrKeys.value = emptySet()
        }
        effectiveGithubPrStatusClient.invalidateMutableEntries(extraKeys = opened)

        val activeCid = chatStore.state.value.activeCascadeId
        val activeSteps = if (activeCid.isNotEmpty()) {
            chatStore.state.value.stepsByCascadeId[activeCid].orEmpty()
        } else {
            emptyList()
        }
        val tracked = collectUniquePullRequests(
            orchestrationStore.state.value.resolvedPullRequests.values.toList(),
            orchestrationStore.state.value.overview.linkedPullRequests,
            extractPullRequestsFromSteps(activeSteps),
        )
        if (tracked.isEmpty()) return
        val candidates = if (forceRefresh) {
            tracked
        } else {
            tracked.filter { pr ->
                val state = pr.normalizedState
                state == "OPEN" || state == "DRAFT" || state == "UNKNOWN" || pr.canonicalKey in opened
            }
        }
        if (candidates.isEmpty()) return
        resolveGitHubPullRequests(candidates, forceRefresh = forceRefresh)
    }

    private fun extractPullRequestsFromSteps(steps: List<CascadeStep>): List<GitHubPullRequestInfo> {
        if (steps.isEmpty()) return emptyList()
        val seen = linkedSetOf<String>()
        val results = mutableListOf<GitHubPullRequestInfo>()
        for (step in steps) {
            val prose = step.plannerResponse?.response.orEmpty()
            if (prose.isBlank()) continue
            for (pr in AntigravityMarkdownParser.extractGitHubPRLinks(prose)) {
                if (seen.add(pr.canonicalKey)) {
                    results.add(pr)
                }
            }
        }
        return results
    }

    private fun collectUniquePullRequests(vararg lists: List<GitHubPullRequestInfo>): List<GitHubPullRequestInfo> {
        val seen = linkedSetOf<String>()
        val out = mutableListOf<GitHubPullRequestInfo>()
        for (list in lists) {
            for (pr in list) {
                if (seen.add(pr.canonicalKey)) {
                    out.add(pr)
                }
            }
        }
        return out
    }

    public fun onBackground() {
        chatStore.flushPendingDraftPersistence()
        isAppInForegroundState.value = false
        lastBackgroundedAtMs = currentTimeMillis()
        val activeStreamTarget = liveChatStreamCascadeId
            ?.takeIf { it.isNotBlank() && liveChatStreamJob?.isActive == true }
            ?.let { Triple(it, liveChatStreamIsCloud, liveChatStreamInstanceUuidOverride) }
        val activeChatIdToFlush = chatStore.state.value.activeCascadeId
            .takeIf { it.isNotBlank() && !isOptimisticLocalDraftId(it) }
        val activeStepsToFlush = activeChatIdToFlush?.let {
            chatStore.state.value.stepsByCascadeId[it]?.takeIf { s -> s.isNotEmpty() }
        }
        if (activeChatIdToFlush != null && activeStepsToFlush != null && !isVerificationMode) {
            val summaryTs = conversationSyncStore.state.value.summaries
                .firstOrNull { it.cascadeId == activeChatIdToFlush }?.updatedAtEpochMs ?: currentTimeMillis()
            scope.launch {
                try {
                    chatStore.persistLiveStepsSnapshot(
                        cascadeId = activeChatIdToFlush,
                        steps = activeStepsToFlush,
                        summaryUpdatedAtEpochMs = summaryTs,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background step cache flush.
                }
            }
        }
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        stopLiveChatStream()
        suspendedLiveChatTarget = activeStreamTarget
        conversationSyncStore.stopSummarySubscriptionStream()
        connectionStore.onBackground()
        chatStore.clearLoadingState()
    }

    @Throws(Throwable::class)
    public suspend fun onForeground() {
        withContext(workDispatcher) {
            onForegroundInternal()
        }
    }

    private suspend fun onForegroundInternal() {
        isAppInForegroundState.value = true
        val backgroundedAt = lastBackgroundedAtMs
        lastBackgroundedAtMs = null
        val backgroundElapsedMs = backgroundedAt?.let { (currentTimeMillis() - it).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        markLiveTasksAcknowledged()
        connectionStore.onForeground()
        if (isVerificationMode) return
        try {
            hydratePersistedDeliveryState()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            // Non-fatal delivery state hydration on foreground resume.
        }

        val openedPrs = externallyOpenedPrKeys.value
        if (openedPrs.isNotEmpty()) {
            externallyOpenedPrKeys.value = emptySet()
        }
        effectiveGithubPrStatusClient.invalidateMutableEntries(extraKeys = openedPrs)
        scope.launch {
            try {
                refreshTrackedPullRequestStatuses(forceRefresh = openedPrs.isNotEmpty())
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Non-fatal background refresh of GitHub PR pills.
            }
        }

        val conn = connectionStore.state.value
        val client = connectionStore.activeClient()
        val host = conn.activeHost
        val isBriefOnlineResume = backgroundElapsedMs < briefBackgroundResumeWindowMs &&
            conn.isConnected &&
            host?.isOnline == true &&
            conn.isDeviceNetworkReachable
        val foregroundCascadeId = chatStore.state.value.activeCascadeId
            .ifBlank { suspendedLiveChatTarget?.first.orEmpty() }
        val shouldShowForegroundSync = foregroundCascadeId.isNotBlank() &&
            !isOptimisticLocalDraftId(foregroundCascadeId) &&
            conn.hasPairedBackend &&
            conn.isDeviceNetworkReachable
        if (shouldShowForegroundSync) {
            chatStore.setSyncingLatestSteps(foregroundCascadeId, true)
        }

        try {
            if (client != null && conn.hasPairedBackend && conn.isDeviceNetworkReachable) {
                if (!isBriefOnlineResume) {
                    client.resetTransportConnectionPool(reason = "foreground", force = false)
                }
                scheduleProactiveCloudRenewalIfStale()
            }

            if (!enableForegroundHeartbeatLoop) {
                if (client != null && host != null && conn.isConnected) {
                    if (!conversationSyncStore.hasActiveSummaryStream()) {
                        startManagedSummaryStream(client, host)
                    }
                    replayPendingOutbox()
                    scheduleConversationPreload()
                    resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                } else if (client != null && host != null && conn.isCloudOnline) {
                    replayPendingOutbox()
                    resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                }
                return
            }

            if (!conn.hasPairedBackend || conn.isConnecting) {
                return
            }

            if (client == null) {
                if (conn.isDeviceNetworkReachable) {
                    try {
                        restoreSavedSession(startSummaryStream = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        startForegroundConnectivityLoopIfNeeded()
                    }
                }
                return
            }

            if (!conn.isDeviceNetworkReachable) {
                return
            }

            val allowCrossHost = conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
            val isRelayHost = host?.channel == RemoteConnectionChannel.CLOUD_RELAY
            val shouldDeferForegroundOffline = isRelayHost && conn.isConnected && host?.isOnline == true
            var probe = try {
                probeHostReachabilityInternal(
                    allowCrossHostFallback = allowCrossHost,
                    verifyEndToEnd = !isBriefOnlineResume && !isRelayHost,
                    deferOfflineTransition = shouldDeferForegroundOffline,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (probe != null && !probe.isSelectedHostOnline && shouldDeferForegroundOffline) {
                if (softOfflineConfirmDelayMs > 0L) {
                    delay(softOfflineConfirmDelayMs)
                }
                val confirmConn = connectionStore.state.value
                if (!confirmConn.isNetworkingSuspended && confirmConn.isDeviceNetworkReachable) {
                    probe = try {
                        probeHostReachabilityInternal(
                            allowCrossHostFallback = allowCrossHost,
                            verifyEndToEnd = false,
                            deferOfflineTransition = false,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        probe
                    }
                    if (probe?.isSelectedHostOnline == true) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Transient foreground-resume DISCONNECTED blip absorbed on recheck",
                        )
                    }
                }
            }

            val updatedConn = connectionStore.state.value
            val activeHost = updatedConn.activeHost
            if (probe?.isSelectedHostOnline == true && activeHost != null && activeHost.isOnline) {
                startManagedSummaryStream(client, activeHost)
                val shouldSkipRedundantFullSync = isBriefOnlineResume &&
                    lastFullSyncAtMs > 0L &&
                    (currentTimeMillis() - lastFullSyncAtMs) < briefResumeSkipFullSyncMs &&
                    !probe.relayTopologyChanged
                if (!shouldSkipRedundantFullSync) {
                    try {
                        refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep live connection state; periodic loop will reconcile.
                    }
                }
                try {
                    replayPendingOutbox()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort outbox replay on foreground resume.
                }
                scheduleConversationPreload()
                scheduleQuietBackgroundAutomationsRefresh()
                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
            } else if (probe?.isCloudReachable == true) {
                conversationSyncStore.stopSummarySubscriptionStream()
                try {
                    refreshWorkspacesAndSummaries(
                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                        skipRelayListRefresh = true,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Keep Cloud online state; periodic loop will reconcile.
                }
                try {
                    replayPendingOutbox()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort Cloud outbox replay on foreground resume.
                }
                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
            } else {
                conversationSyncStore.stopSummarySubscriptionStream()
            }
            startForegroundConnectivityLoopIfNeeded()
        } finally {
            if (shouldShowForegroundSync && !connectionStore.state.value.isConnecting) {
                chatStore.setSyncingLatestSteps(foregroundCascadeId, false)
            }
        }
    }

    private suspend fun resyncActiveConversationAfterRecovery(forceLiveStreamRestart: Boolean) {
        val suspended = suspendedLiveChatTarget
        val activeCid = chatStore.state.value.activeCascadeId.ifBlank { suspended?.first.orEmpty() }
        if (activeCid.isBlank()) {
            suspendedLiveChatTarget = null
            return
        }
        if (isOptimisticLocalDraftId(activeCid)) {
            chatStore.clearLoadingState(activeCid)
            suspendedLiveChatTarget = null
            return
        }
        val summary = conversationSyncStore.state.value.summaries.firstOrNull {
            it.cascadeId == activeCid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCid)
        }
        val resolvedIsCloud = (suspended?.takeIf { it.first == activeCid }?.second == true) ||
            isSummaryCloudRuntime(activeCid, summary)
        val rawTargetUuid = summary?.originInstanceUuid ?: suspended?.takeIf { it.first == activeCid }?.third
        val targetUuid = resolveLiveRelayTargetUuid(
            rawUuid = rawTargetUuid,
            hintHostName = summary?.originHostName,
            conn = connectionStore.state.value,
        )
        try {
            val synced = refreshLatestSteps(
                cascadeId = activeCid,
                knownStepCount = summary?.stepCount ?: 0,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = targetUuid,
            )
            if (synced.isNotEmpty()) {
                val derivedRun = derivedTerminalRunStatus(synced)
                _liveChatUpdates.tryEmit(
                    AgentStateLiveUpdate(
                        cascadeId = activeCid,
                        steps = synced,
                        totalLength = synced.size,
                        runStatus = derivedRun,
                        isSnapshotComplete = true,
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Handled within chatStore state
        }
        val shouldRestartLiveStream = forceLiveStreamRestart &&
            (suspended?.first == activeCid || liveChatStreamCascadeId == activeCid)
        if (shouldRestartLiveStream) {
            startLiveChatStreamInternal(
                cascadeId = activeCid,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = targetUuid,
                forceRestart = true,
            )
        } else {
            suspendedLiveChatTarget = null
        }
    }

    @Throws(Throwable::class)
    public suspend fun disconnectAndClearCredentials() {
        withContext(workDispatcher) {
            disconnectAndClearCredentialsInternal()
        }
    }

    private suspend fun disconnectAndClearCredentialsInternal() {
        isVerificationMode = false
        hostSwitchGeneration += 1L
        lastRelayTopologyProbeAtMs = 0L
        relayTopologyEpoch.update { it + 1L }
        outboxAutoReplayJob?.cancel()
        outboxAutoReplayJob = null
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        val activePostConnect = postConnectSyncJob
        postConnectSyncJob = null
        activePostConnect?.cancelAndJoin()
        val activeBackfill = cloudBackfillJob
        cloudBackfillJob = null
        activeBackfill?.cancelAndJoin()
        val activeHostSwitch = hostSwitchJob
        hostSwitchJob = null
        activeHostSwitch?.cancelAndJoin()
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        stopLiveChatStream()
        val activePreloads = preloadMutex.withLock {
            preloadQueue.clear()
            preloadAttemptedAtMs.clear()
            val snapshot = activePreloadJobsByCascadeId.values.toList()
            activePreloadJobsByCascadeId.clear()
            snapshot
        }
        for (job in activePreloads) {
            job.cancel()
        }
        optimisticSendActiveUntilMsByCascadeId.value = emptyMap()
        knownCloudCascadeIds.value = emptySet()
        conversationSyncStore.clear()
        chatStore.clear(clearPersistedDrafts = true)
        workspaceStore.clearPersistedSelectedProjects()
        dismissCapabilityError()
        settingsStore.resetModelCatalogForSignOut()
        settingsStore.resetCustomizations()
        workspaceStore.resetCloudTriggerAuthState()
        connectionStore.disconnectAndClearCredentials()
    }

    @Throws(Throwable::class)
    public suspend fun close() {
        hostSwitchGeneration += 1L
        outboxAutoReplayJob?.cancel()
        outboxAutoReplayJob = null
        cloudTriggerOAuthPollJob?.cancel()
        cloudTriggerOAuthPollJob = null
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        cloudBackfillJob?.cancel()
        cloudBackfillJob = null
        hostSwitchJob?.cancel()
        hostSwitchJob = null
        chatStore.closeDraftPersistence()
        stopForegroundConnectivityLoop()
        stopConversationPreload()
        stopLiveChatStream()
        conversationSyncStore.stopSummarySubscriptionStream()
        connectionStore.close()
        scope.cancel()
    }

    internal suspend fun awaitBackgroundSyncJobsForTesting() {
        while (
            cloudBackfillJob?.isActive == true ||
            postConnectSyncJob?.isActive == true ||
            hostSwitchJob?.isActive == true
        ) {
            cloudBackfillJob?.join()
            postConnectSyncJob?.join()
            hostSwitchJob?.join()
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshModelCatalog(
        forceRefresh: Boolean = false,
        preferCloudOverride: Boolean? = null,
    ): LiveModelCatalogResult? =
        withContext(workDispatcher) {
            val conn = connectionStore.state.value
            if (isVerificationMode && !conn.hasPairedBackend) {
                return@withContext null
            }
            val canQueryCloudDirect = conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                conn.isDeviceNetworkReachable &&
                conn.isCloudOnline &&
                !conn.requiresCloudSignIn
            if (!forceRefresh &&
                conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                !conn.isConnected &&
                !conn.hasAnyOnlineLocalHost &&
                !canQueryCloudDirect
            ) {
                return@withContext null
            }
            val preferCloud = preferCloudOverride
                ?: (conn.selectedHostScope is AgentsHostFilterScope.AntigravityCloud || conn.isCloudOnlyOnline)
            val client = connectionStore.activeClient() ?: return@withContext null
            settingsStore.refreshModelCatalog(
                client = client,
                forceRefresh = forceRefresh,
                preferCloud = preferCloud,
            )
        }

    /**
     * Resolves the effective permission preset for a conversation (or new-conversation draft),
     * combining per-conversation overrides (`annotations.permissionPreset` / in-memory draft) with
     * the synced global `This Computer` / `Remote` preset.
     */
    public fun effectivePermissionPresetFor(
        cascadeId: String?,
        isRemote: Boolean,
    ): AgentPermissionPreset {
        val cid = cascadeId?.trim().orEmpty()
        val summaryOverride = if (cid.isNotEmpty()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
            }?.permissionPreset
        } else {
            null
        }
        return settingsStore.state.value.effectivePermissionPresetFor(
            cascadeId = cid.ifEmpty { null },
            isRemote = isRemote,
            summaryOverride = summaryOverride,
        )
    }

    private fun resolveTargetOnlineDesktopForPermissions(
        instanceUuidOverride: String? = null,
    ): Pair<String?, String?>? {
        val conn = connectionStore.state.value
        val activeHost = conn.activeHost ?: return null
        if (activeHost.channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return if (conn.isConnected || activeHost.isOnline) {
                (instanceUuidOverride ?: activeHost.instanceId.takeIf { it.isNotBlank() && it != "unpaired" }) to activeHost.hostname
            } else {
                null
            }
        }
        val reachable = conn.availableRelayInstances.filter { it.status.isReachable }
        if (!instanceUuidOverride.isNullOrBlank()) {
            val matched = reachable.firstOrNull { it.uuid == instanceUuidOverride }
            if (matched != null) return matched.uuid to matched.name
        }
        val scopedLocal = conn.selectedHostScope as? AgentsHostFilterScope.LocalHost
        if (scopedLocal != null) {
            val matched = reachable.firstOrNull {
                it.uuid == scopedLocal.id || it.name == scopedLocal.name || it.sameHostFamily(scopedLocal.name)
            }
            if (matched != null) return matched.uuid to matched.name
            if (activeHost.isOnline && activeHost.instanceId == scopedLocal.id) {
                return activeHost.instanceId to activeHost.hostname
            }
            return null
        }
        val activeMatch = reachable.firstOrNull { it.uuid == activeHost.instanceId }
            ?: reachable.firstOrNull()
        if (activeMatch != null) return activeMatch.uuid to activeMatch.name
        if (conn.isConnected && activeHost.isOnline && activeHost.instanceId.isNotBlank() && activeHost.instanceId != "unpaired") {
            return activeHost.instanceId to activeHost.hostname
        }
        return null
    }

    /**
     * Fetches synced global `This Computer` (`JetboxReadUserConfig` / `JetboxSubscribeToState`) and
     * `Remote` (`GetPermissionSettings`) permission presets from the paired Desktop host.
     */
    @Throws(Throwable::class)
    public suspend fun refreshPermissionSettings(
        instanceUuidOverride: String? = null,
    ): SyncedPermissionSettingsSnapshot? = withContext(workDispatcher) {
        refreshPermissionSettingsInternal(instanceUuidOverride = instanceUuidOverride)
    }

    private suspend fun refreshPermissionSettingsInternal(
        instanceUuidOverride: String? = null,
    ): SyncedPermissionSettingsSnapshot? {
        val conn = connectionStore.state.value
        if (isVerificationMode && !conn.hasPairedBackend) {
            return null
        }
        val target = resolveTargetOnlineDesktopForPermissions(instanceUuidOverride)
        if (target == null) {
            settingsStore.markPermissionsHostDisconnected()
            return null
        }
        val client = connectionStore.activeClient() ?: run {
            settingsStore.markPermissionsHostDisconnected()
            return null
        }
        return settingsStore.refreshPermissionSettingsFromHost(
            client = client,
            instanceUuidOverride = target.first,
            originHostName = target.second,
        )
    }

    /**
     * Updates the global `This Computer` (`isRemote = false`) or `Remote` (`isRemote = true`)
     * permission preset and syncs it to the paired Desktop host (`JetboxWriteState` / `UpdatePermissionSettings`).
     */
    @Throws(Throwable::class)
    public suspend fun updateGlobalPermissionPreset(
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
    ): PermissionPresetWriteResult = withContext(workDispatcher) {
        val conn = connectionStore.state.value
        val isLiveMode = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val target = if (isLiveMode) resolveTargetOnlineDesktopForPermissions(instanceUuidOverride) else null
        val client = if (isLiveMode) connectionStore.activeClient() else null
        settingsStore.updateGlobalPermissionPreset(
            client = client,
            preset = preset,
            isRemote = isRemote,
            instanceUuidOverride = target?.first ?: instanceUuidOverride,
            isHostOnline = target != null,
            isLiveMode = isLiveMode,
        )
    }

    /**
     * Updates the per-conversation (or draft) permission preset without mutating global Settings.
     * Existing conversations write `UpdateConversationAnnotations(annotations.permissionPreset)` with rollback on error.
     */
    @Throws(Throwable::class)
    public suspend fun updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AgentPermissionPreset,
        isRemote: Boolean,
        instanceUuidOverride: String? = null,
    ): PermissionPresetWriteResult = withContext(workDispatcher) {
        val conn = connectionStore.state.value
        val isLiveMode = !isVerificationMode && (conn.hasPairedBackend || conn.isConnected)
        val cid = cascadeId?.trim().orEmpty()
        val summary = if (cid.isNotEmpty()) {
            conversationSyncStore.state.value.summaries.firstOrNull {
                it.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cid)
            }
        } else {
            null
        }
        val client = if (isLiveMode) connectionStore.activeClient() else null
        settingsStore.updateConversationPermissionPreset(
            client = client,
            cascadeId = cid.ifEmpty { null },
            preset = preset,
            isRemote = isRemote,
            instanceUuidOverride = instanceUuidOverride ?: summary?.originInstanceUuid,
            isLiveMode = isLiveMode,
            onOptimisticApply = { targetCid, overridePreset ->
                conversationSyncStore.setPermissionPreset(targetCid, overridePreset)
            },
        )
    }

    /**
     * Fetches remote customizations/plugins directly via KMP RPC (used by iOS `KmpCoreEngineAdapter`
     * and Android `refreshCustomizations`).
     */
    @Throws(Throwable::class)
    public suspend fun fetchCustomizationsCatalog(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): CustomizationsCatalog = withContext(workDispatcher) {
        fetchCustomizationsCatalogInternal(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    private suspend fun fetchCustomizationsCatalogInternal(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): CustomizationsCatalog {
        val client = connectionStore.activeClient()
            ?: throw AntigravityRpcError.HttpError(503, "No connected Antigravity Desktop host.")
        return client.fetchCustomizationsCatalog(
            workspaceUris = workspaceUris,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    private sealed interface CustomizationsDesktopTarget {
        data class Online(
            val instanceUuid: String?,
            val hostName: String,
        ) : CustomizationsDesktopTarget

        data class Connecting(
            val hostName: String?,
        ) : CustomizationsDesktopTarget

        data class Offline(
            val hostName: String?,
            val message: String,
            val canProbe: Boolean = true,
        ) : CustomizationsDesktopTarget
    }

    private fun resolveCustomizationsDesktopTarget(
        conn: ConnectionState,
        client: AntigravityKmpRpcClient?,
        explicitInstanceUuid: String?,
    ): CustomizationsDesktopTarget {
        if (!conn.hasPairedBackend) {
            return CustomizationsDesktopTarget.Offline(
                hostName = null,
                message = "Connect to Antigravity Desktop to view installed plugins.",
                canProbe = false,
            )
        }
        if (!conn.isDeviceNetworkReachable) {
            return CustomizationsDesktopTarget.Offline(
                hostName = null,
                message = "No internet connection. Reconnect to view installed plugins.",
                canProbe = false,
            )
        }
        val activeChannel = client?.channel ?: conn.activeHost?.channel
        if (activeChannel == RemoteConnectionChannel.CLOUD_RELAY && conn.requiresCloudSignIn) {
            return CustomizationsDesktopTarget.Offline(
                hostName = null,
                message = "Google sign-in expired. Sign in again to view installed plugins.",
                canProbe = false,
            )
        }
        if (client == null) {
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(
                    hostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() },
                )
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() },
                message = "Connect to Antigravity Desktop to view installed plugins.",
                canProbe = true,
            )
        }

        val fallbackHostName = conn.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: client.host.hostname
        if (activeChannel != RemoteConnectionChannel.CLOUD_RELAY) {
            if (conn.isConnected && (conn.activeHost?.isOnline != false)) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = explicitInstanceUuid,
                    hostName = fallbackHostName,
                )
            }
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(hostName = fallbackHostName)
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = fallbackHostName,
                message = "$fallbackHostName is currently offline. Bring Antigravity Desktop online to view installed plugins.",
                canProbe = true,
            )
        }

        val allInstances = conn.availableRelayInstances
        val activeIsSyntheticCloud = conn.activeHost?.instanceId?.startsWith("cloud-") == true

        if (explicitInstanceUuid != null) {
            val matchedById = allInstances.firstOrNull { it.uuid == explicitInstanceUuid }
            val knownHostName = matchedById?.name?.takeIf { it.isNotBlank() }
                ?: conn.knownHosts.firstOrNull { it.instanceId == explicitInstanceUuid }?.hostname?.takeIf { it.isNotBlank() }
                ?: fallbackHostName
            val reachable = conn.resolveReachableRelayInstance(explicitInstanceUuid, knownHostName)
            if (reachable != null) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = reachable.uuid,
                    hostName = reachable.name.ifBlank { knownHostName },
                )
            }
            if (allInstances.isEmpty() && conn.isLocalHostOnline(explicitInstanceUuid, knownHostName)) {
                return CustomizationsDesktopTarget.Online(
                    instanceUuid = explicitInstanceUuid,
                    hostName = knownHostName,
                )
            }
            if (conn.isConnecting) {
                return CustomizationsDesktopTarget.Connecting(hostName = knownHostName)
            }
            return CustomizationsDesktopTarget.Offline(
                hostName = knownHostName,
                message = "$knownHostName is currently offline. Bring Antigravity Desktop online to inspect installed plugins.",
                canProbe = true,
            )
        }

        return when (val scope = conn.selectedHostScope) {
            is AgentsHostFilterScope.LocalHost -> {
                val matchedById = allInstances.firstOrNull { it.uuid == scope.id }
                val displayName = matchedById?.name?.takeIf { it.isNotBlank() } ?: scope.name
                val reachable = conn.resolveReachableRelayInstance(scope.id, displayName)
                if (reachable != null) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = reachable.uuid,
                        hostName = reachable.name.ifBlank { displayName },
                    )
                } else if (allInstances.isEmpty() && conn.isLocalHostOnline(scope.id, displayName) && !activeIsSyntheticCloud) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = scope.id,
                        hostName = displayName,
                    )
                } else if (conn.isConnecting) {
                    CustomizationsDesktopTarget.Connecting(hostName = displayName)
                } else {
                    CustomizationsDesktopTarget.Offline(
                        hostName = displayName,
                        message = "$displayName is currently offline. Bring Antigravity Desktop online to inspect installed plugins.",
                        canProbe = true,
                    )
                }
            }
            else -> {
                val preferredReachable = conn.resolveReachableRelayInstance(
                    instanceId = conn.activeHost?.instanceId?.takeIf { !activeIsSyntheticCloud },
                    hostname = conn.activeHost?.hostname?.takeIf { !activeIsSyntheticCloud },
                ) ?: allInstances.firstOrNull { it.status.isReachable }
                if (preferredReachable != null) {
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = preferredReachable.uuid,
                        hostName = preferredReachable.name.ifBlank { fallbackHostName },
                    )
                } else if (conn.hasAnyOnlineLocalHost && !activeIsSyntheticCloud) {
                    val onlineHost = conn.activeHost?.takeIf {
                        it.isOnline && it.instanceId != "unpaired" && !it.instanceId.startsWith("cloud-")
                    } ?: conn.knownHosts.firstOrNull {
                        it.isOnline && it.instanceId != "unpaired" &&
                            it.instanceId != "antigravity-cloud" && !it.instanceId.startsWith("cloud-")
                    }
                    CustomizationsDesktopTarget.Online(
                        instanceUuid = onlineHost?.instanceId?.takeIf { it.isNotBlank() },
                        hostName = onlineHost?.hostname?.takeIf { it.isNotBlank() } ?: fallbackHostName,
                    )
                } else if (conn.isConnecting) {
                    CustomizationsDesktopTarget.Connecting(
                        hostName = if (activeIsSyntheticCloud) null else fallbackHostName,
                    )
                } else {
                    CustomizationsDesktopTarget.Offline(
                        hostName = null,
                        message = "No reachable Antigravity Desktop host is online. Bring Antigravity Desktop online to view installed plugins.",
                        canProbe = true,
                    )
                }
            }
        }
    }

    /**
     * Resolves the target Desktop host and loads real remote installed plugins / custom agents
     * for either global Customizations (`workspaceUri == null`) or a single project (`workspaceUri != null`).
     *
     * When `probeIfOffline` is `true` (e.g. user tapped Retry / Refresh), probes live host reachability
     * before giving up with a disconnected card so stale cached host status cannot block plugin loading.
     */
    @Throws(Throwable::class)
    public suspend fun refreshCustomizations(
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        isCloudProject: Boolean = false,
        probeIfOffline: Boolean = false,
    ): CustomizationsCatalog {
        val cleanedUri = workspaceUri?.trim()?.takeIf { it.isNotEmpty() }
        val scopeKey = if (cleanedUri == null) "global" else "project:$cleanedUri"

        if (isVerificationMode && !connectionStore.state.value.hasPairedBackend) {
            return settingsStore.state.value.customizations
        }

        if (isCloudProject || (cleanedUri != null && AntigravityCloudDetector.isCloudWorkspaceUri(cleanedUri))) {
            settingsStore.setCustomizationsDisconnected(
                scopeKey = scopeKey,
                hostName = "Cloud",
                message = "Cloud workspaces do not expose local Desktop plugin inventory. Manage plugins in Antigravity Desktop → Plugins.",
            )
            return CustomizationsCatalog.empty
        }

        val explicitInstanceUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        var conn = connectionStore.state.value
        var client = connectionStore.activeClient()
        var target = resolveCustomizationsDesktopTarget(conn, client, explicitInstanceUuid)

        if (target is CustomizationsDesktopTarget.Offline && target.canProbe && probeIfOffline) {
            settingsStore.setCustomizationsLoading(
                scopeKey = scopeKey,
                hostName = target.hostName,
            )
            try {
                if (client == null) {
                    reconnectNow()
                } else {
                    val allowCrossHost = explicitInstanceUuid == null &&
                        conn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                    probeHostReachability(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = true,
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Fall through to re-evaluate live state after probe failure.
            }
            conn = connectionStore.state.value
            client = connectionStore.activeClient()
            target = resolveCustomizationsDesktopTarget(conn, client, explicitInstanceUuid)
        }

        when (val resolved = target) {
            is CustomizationsDesktopTarget.Connecting -> {
                settingsStore.setCustomizationsLoading(
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                )
                return settingsStore.state.value.customizations
            }
            is CustomizationsDesktopTarget.Offline -> {
                settingsStore.setCustomizationsDisconnected(
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                    message = resolved.message,
                )
                return CustomizationsCatalog.empty
            }
            is CustomizationsDesktopTarget.Online -> {
                val activeClient = client ?: run {
                    settingsStore.setCustomizationsDisconnected(
                        scopeKey = scopeKey,
                        hostName = resolved.hostName,
                        message = "Connect to Antigravity Desktop to view installed plugins.",
                    )
                    return CustomizationsCatalog.empty
                }
                val workspaceUris = cleanedUri?.let { listOf(it) } ?: emptyList()
                return settingsStore.refreshCustomizations(
                    client = activeClient,
                    workspaceUris = workspaceUris,
                    scopeKey = scopeKey,
                    hostName = resolved.hostName,
                    instanceUuidOverride = resolved.instanceUuid,
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun togglePlugin(
        pluginId: String,
        isEnabled: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val rpc = if (isVerificationMode) null else connectionStore.activeClient()
        settingsStore.togglePlugin(
            client = rpc,
            pluginId = pluginId,
            isEnabled = isEnabled,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun refreshUserProfile(): String? {
        val conn = connectionStore.state.value
        if (isVerificationMode && !conn.hasPairedBackend) {
            return conn.userDisplayName
        }
        if (conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !conn.isConnected &&
            !conn.hasAnyOnlineLocalHost
        ) {
            return conn.userDisplayName
        }
        val client = connectionStore.activeClient() ?: return conn.userDisplayName
        val profile = client.fetchUserProfile()
        if (profile?.displayName != null) {
            connectionStore.setUserDisplayName(profile.displayName, persist = !isVerificationMode)
        }
        return connectionStore.state.value.userDisplayName
    }

    @Throws(Throwable::class)
    public suspend fun revealProjectInFinder(projectId: String): Boolean {
        val project = (workspaceStore.state.value.projects + conversationSyncStore.state.value.projects)
            .firstOrNull { it.id == projectId || it.name == projectId }
            ?: return false
        if (project.runtime == ProjectRuntimeTarget.CLOUD ||
            project.isNoProject ||
            project.workspaceUri.isBlank()
        ) {
            return false
        }
        val client = connectionStore.activeClient() ?: return false
        client.openWorkspaceInFinder(project.workspaceUri)
        return true
    }

    private fun startManagedSummaryStream(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
    ) {
        val relayTargets: List<Pair<String, String>> = if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val conn = connectionStore.state.value
            val reachable = conn.availableRelayInstances.filter { it.status.isReachable }
            when (val scope = conn.selectedHostScope) {
                is AgentsHostFilterScope.LocalHost -> {
                    val exact = reachable.firstOrNull {
                        it.uuid == scope.id || it.name == scope.name || it.sameHostFamily(scope.name)
                    }
                    when {
                        exact != null -> listOf(exact.uuid to exact.name)
                        host.isOnline && host.instanceId.isNotBlank() && host.instanceId != "unpaired" ->
                            listOf(host.instanceId to host.hostname)
                        else -> emptyList()
                    }
                }
                else -> {
                    if (reachable.isNotEmpty()) {
                        reachable
                            .sortedWith(
                                compareByDescending<RelayInstanceInfo> { it.uuid == host.instanceId }
                                    .thenBy { it.uuid }
                            )
                            .take(2)
                            .map { it.uuid to it.name }
                    } else if (host.isOnline && host.instanceId.isNotBlank() && host.instanceId != "unpaired") {
                        listOf(host.instanceId to host.hostname)
                    } else {
                        emptyList()
                    }
                }
            }
        } else {
            emptyList()
        }
        conversationSyncStore.startSummarySubscriptionStream(
            client = client,
            host = host,
            relayTargets = relayTargets,
            onStreamActivity = {
                lastBackendActivityAtMs = currentTimeMillis()
            },
            onStreamError = { err ->
                handleSummaryStreamError(err)
            },
            onShortPollingFallbackChanged = { degraded ->
                if (degraded) {
                    connectionStore.recordDiagnosticEvent(
                        code = "stream-fallback-http-poll",
                        detail = "Summary push stream degraded; using unary HTTP short-polling fallback",
                    )
                    startForegroundConnectivityLoopIfNeeded()
                } else {
                    connectionStore.recordDiagnosticEvent(
                        code = "stream-recovered",
                        detail = "Summary push stream recovered from HTTP short-polling fallback",
                    )
                }
            },
        )
    }

    private fun handleSummaryStreamError(error: Throwable) {
        if (isVerificationMode) return
        if (!ConnectionDomainStore.isBackendOfflineError(error)) return
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable || !conn.hasPairedBackend) return
        val nowMs = currentTimeMillis()
        if ((nowMs - lastStreamErrorProbeAtMs) < 5_000L) return
        lastStreamErrorProbeAtMs = nowMs

        connectionStore.recordDiagnosticEvent(
            code = "stream-drop",
            detail = error.message ?: error::class.simpleName ?: "summary stream error",
        )

        val generation = hostSwitchGeneration
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = scope.launch {
            try {
                val isAuthError = error is AntigravityRpcError.Unauthorized
                if (!isAuthError && streamErrorDebounceMs > 0L) {
                    // Always settle briefly (including on INSTANCE_NOT_REGISTERED / tunnel drops) so
                    // Desktop's ~1.2-1.5s WebChannel drain/reconnect cycle does not flash red Offline.
                    delay(streamErrorDebounceMs)
                    if (!isActive || hostSwitchGeneration != generation) return@launch
                    val refreshedConn = connectionStore.state.value
                    if (refreshedConn.isNetworkingSuspended || !refreshedConn.isDeviceNetworkReachable) return@launch
                    // If the push stream already reconnected, live backend traffic arrived, or
                    // the stream already degraded cleanly into HTTP short-polling fallback, skip
                    // the redundant probe so weak networks never cause false-offline flapping.
                    val syncSnapshot = conversationSyncStore.state.value
                    if (lastBackendActivityAtMs > nowMs ||
                        syncSnapshot.isStreamHealthy ||
                        syncSnapshot.isUsingShortPollingFallback
                    ) {
                        return@launch
                    }
                }
                val currentConn = connectionStore.state.value
                val allowCrossHost = currentConn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                val isRelay = currentConn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
                val isUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                // On explicit INSTANCE_NOT_REGISTERED, verify end-to-end (which already absorbs
                // 1-shot WebChannel reconnects); on passive transport/timeout stream drops, use
                // lightweight ListInstances so degraded cellular streaming stays ONLINE for unary
                // HTTP short-polling fallback.
                val shouldDeferOffline = !isAuthError && !isUnregistered && isRelay
                var probe = probeHostReachabilityInternal(
                    allowCrossHostFallback = allowCrossHost,
                    verifyEndToEnd = isUnregistered,
                    deferOfflineTransition = shouldDeferOffline,
                )
                if (hostSwitchGeneration != generation) return@launch
                if (!probe.isSelectedHostOnline && shouldDeferOffline) {
                    if (softOfflineConfirmDelayMs > 0L) {
                        delay(softOfflineConfirmDelayMs)
                    }
                    if (!isActive || hostSwitchGeneration != generation) return@launch
                    val postDelayConn = connectionStore.state.value
                    if (postDelayConn.isNetworkingSuspended || !postDelayConn.isDeviceNetworkReachable) return@launch
                    probe = probeHostReachabilityInternal(
                        allowCrossHostFallback = allowCrossHost,
                        verifyEndToEnd = false,
                        deferOfflineTransition = false,
                    )
                    if (hostSwitchGeneration != generation) return@launch
                    if (probe.isSelectedHostOnline) {
                        connectionStore.recordDiagnosticEvent(
                            code = "soft-offline-absorbed",
                            detail = "Host recovered on confirmation probe after stream drop",
                        )
                        return@launch
                    }
                    connectionStore.recordDiagnosticEvent(
                        code = "host-offline-confirmed",
                        detail = "Host confirmed offline on second probe after stream drop",
                    )
                }
                if (!probe.isSelectedHostOnline) {
                    relayTopologyEpoch.update { it + 1L }
                    relayOfflineEpoch.update { it + 1L }
                    val pendingPostSync = postConnectSyncJob
                    postConnectSyncJob = null
                    pendingPostSync?.cancel()
                    if (pendingPostSync != null) {
                        withTimeoutOrNull(250L) { pendingPostSync.join() }
                    }
                    conversationSyncStore.stopSummarySubscriptionStream()
                    startForegroundConnectivityLoopIfNeeded()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // probeHostReachability already reconciled offline state when applicable.
                if (hostSwitchGeneration == generation) {
                    startForegroundConnectivityLoopIfNeeded()
                }
            } finally {
                if (hostSwitchGeneration == generation) {
                    streamErrorProbeJob = null
                }
            }
        }
    }

    private fun handleNetworkRecovered() {
        if (isVerificationMode || !enableForegroundHeartbeatLoop) return
        if (connectionStore.state.value.isConnecting) return
        scope.launch {
            try {
                if (networkHandoffSettleMs > 0L) {
                    delay(networkHandoffSettleMs)
                }
                if (!isActive) return@launch
                val conn = connectionStore.state.value
                if (conn.isConnecting || conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return@launch
                reconnectNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                startForegroundConnectivityLoopIfNeeded()
            }
        }
    }

    private fun stopForegroundConnectivityLoop() {
        streamErrorProbeJob?.cancel()
        streamErrorProbeJob = null
        proactiveCookieRenewalJob?.cancel()
        proactiveCookieRenewalJob = null
        connectivityHeartbeatJob?.cancel()
        connectivityHeartbeatJob = null
    }

    /**
     * Proactively refreshes Google Cloud Relay session cookies via the platform headless browser when
     * foregrounded & network-reachable under either condition:
     * 1. Any auth cookie is within [cookieExpiryLeadTimeMs] (**1 hour**) of its known `Expires`/`Max-Age`
     *    timestamp (bounded by [proactiveExpiryRetryCooldownMs] to avoid spin on short-TTL cookies).
     * 2. The in-memory rotating cookie (`__Secure-1PSIDTS` / `SIDCC`) is older than
     *    [proactiveCookieRenewalIntervalMs] (**12 minutes**) to preempt Google's server-side rotation window.
     * Zero background activity; non-fatal on failure (401/403 reactive renewal remains the fallback).
     */
    @Throws(Throwable::class)
    public suspend fun renewCloudSessionIfStale(force: Boolean = false): SilentCookieRenewalResult? =
        withContext(workDispatcher) {
            renewCloudSessionIfStaleInternal(force = force)
        }

    private suspend fun renewCloudSessionIfStaleInternal(force: Boolean = false): SilentCookieRenewalResult? {
        if (isVerificationMode) return null
        val renewer = liveCookieProvider ?: return null
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend ||
            conn.isNetworkingSuspended ||
            !conn.isDeviceNetworkReachable ||
            conn.requiresCloudSignIn ||
            conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY
        ) {
            return null
        }
        val client = connectionStore.activeClient() ?: return null
        val intervalMs = proactiveCookieRenewalIntervalMs.coerceAtLeast(1_000L)
        val leadTimeMs = cookieExpiryLeadTimeMs.coerceAtLeast(1_000L)
        val expiryRetryCooldownMs = proactiveExpiryRetryCooldownMs.coerceAtLeast(1_000L)
        val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
            conn.activeHost.endpointUrl,
        )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
        return proactiveCookieRenewalMutex.withLock {
            val nowMs = currentTimeMillis()
            val freshAtMs = client.lastCookieFreshEpochMs()
            val elapsedSinceFresh = nowMs - freshAtMs
            val elapsedSinceAttempt = if (lastProactiveCookieRenewalAttemptAtMs > 0L) {
                nowMs - lastProactiveCookieRenewalAttemptAtMs
            } else {
                Long.MAX_VALUE
            }
            val clientExpiryMs = client.earliestCookieExpiryEpochMs()
            val jarExpiryMs = try {
                renewer.earliestAuthCookieExpiryEpochMs(originPrefix)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val earliestExpiryMs = listOfNotNull(clientExpiryMs, jarExpiryMs).minOrNull()
            val isExpiringWithinLeadTime = earliestExpiryMs != null && (earliestExpiryMs - nowMs) <= leadTimeMs
            val dueByExpiryLead = isExpiringWithinLeadTime && elapsedSinceAttempt >= expiryRetryCooldownMs
            val dueByRotationKeepAlive = elapsedSinceFresh >= intervalMs && elapsedSinceAttempt >= intervalMs
            if (!force && !dueByExpiryLead && !dueByRotationKeepAlive) {
                return@withLock null
            }
            val renewalReason = when {
                force -> "forced-keepalive"
                dueByExpiryLead -> "expiring-within-1h"
                else -> "proactive-keepalive"
            }
            lastProactiveCookieRenewalAttemptAtMs = nowMs
            val outcome = try {
                renewer.renewSessionSilently(
                    originUrl = originPrefix,
                    reason = renewalReason,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } ?: return@withLock null
            val renewedCookie = outcome.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (outcome.requiresInteractiveSignIn || renewedCookie == null) {
                return@withLock null
            }
            val applied = client.applyRenewedSession(
                cookieHeader = renewedCookie,
                relayApiKey = outcome.relayApiKey,
                authUser = outcome.authUser,
                earliestCookieExpiresAtEpochMs = outcome.earliestCookieExpiresAtEpochMs,
            )
            val newApiKey = outcome.relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
            if (applied && newApiKey != null) {
                try {
                    val saved = secretStore.loadCredentials()
                    if (saved != null && saved.channel == RemoteConnectionChannel.CLOUD_RELAY && saved.relayApiKey != newApiKey) {
                        secretStore.saveCredentials(
                            saved.copy(relayApiKey = newApiKey).sanitizedForCloudRelayStorage(stripSessionCookie = true),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort API key persistence; cookies stay exclusively in browser Cookie Jar & memory.
                }
            }
            if (applied) outcome else null
        }
    }

    private fun scheduleProactiveCloudRenewalIfStale() {
        if (isVerificationMode || liveCookieProvider == null) return
        if (proactiveCookieRenewalJob?.isActive == true) return
        val conn = connectionStore.state.value
        if (!conn.hasPairedBackend ||
            conn.isNetworkingSuspended ||
            !conn.isDeviceNetworkReachable ||
            conn.requiresCloudSignIn ||
            conn.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY
        ) {
            return
        }
        proactiveCookieRenewalJob = scope.launch {
            try {
                renewCloudSessionIfStale(force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal proactive keep-alive; never disrupt active foreground connectivity.
            } finally {
                proactiveCookieRenewalJob = null
            }
        }
    }

    private fun startForegroundConnectivityLoopIfNeeded() {
        if (isVerificationMode || !enableForegroundHeartbeatLoop) return
        if (connectivityHeartbeatJob?.isActive == true) return
        val initialConn = connectionStore.state.value
        if (initialConn.isNetworkingSuspended || !initialConn.isDeviceNetworkReachable || !initialConn.hasPairedBackend) {
            return
        }

        connectivityHeartbeatJob = scope.launch {
            try {
                while (isActive) {
                    val conn = connectionStore.state.value
                    if (isVerificationMode ||
                        conn.isNetworkingSuspended ||
                        !conn.isDeviceNetworkReachable ||
                        !conn.hasPairedBackend
                    ) {
                        break
                    }
                    val activeHost = conn.activeHost ?: break
                    val isLowPower = powerStateProvider.isLowPowerModeEnabled
                    val isOnline = conn.isConnected && activeHost.isOnline

                    if (isOnline) {
                        val streamHealthy = conversationSyncStore.state.value.isStreamHealthy
                        val isRelay = activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY
                        val reachableLocalCount = conn.availableRelayInstances.count { it.status.isReachable }
                        val needsFastLocalSync = needsActiveLocalFullSyncPolling(
                            isRelay = isRelay,
                            streamHealthy = streamHealthy,
                            reachableLocalCount = reachableLocalCount,
                        )
                        val needsFastCloudSync = isRelay &&
                            conn.isCloudOnline &&
                            !conn.requiresCloudSignIn &&
                            hasActiveCloudLiveTasks()
                        val needsFastActivePoll = needsFastLocalSync || needsFastCloudSync
                        val baseHeartbeatSec = if (isRelay) {
                            ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(
                                isLowPowerMode = isLowPower,
                                isExpensiveNetwork = conn.isNetworkExpensiveOrConstrained,
                            )
                        } else {
                            ConnectionPowerPolicy.onlineHeartbeatIntervalSeconds(
                                channel = activeHost.channel,
                                isLowPowerMode = isLowPower,
                                isExpensiveNetwork = conn.isNetworkExpensiveOrConstrained,
                                isStreamHealthy = streamHealthy,
                            )
                        }
                        val activeSyncSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = isLowPower,
                        )
                        val heartbeatSec = if (needsFastActivePoll) minOf(baseHeartbeatSec, activeSyncSec) else baseHeartbeatSec
                        val referenceActivityMs = if (needsFastLocalSync) {
                            lastFullSyncAtMs
                        } else if (needsFastCloudSync) {
                            maxOf(lastFullSyncAtMs, lastCloudActiveSyncAtMs)
                        } else if (isRelay) {
                            lastRelayTopologyProbeAtMs
                        } else {
                            lastBackendActivityAtMs
                        }
                        val elapsedSec = if (referenceActivityMs > 0L) {
                            ((currentTimeMillis() - referenceActivityMs).coerceAtLeast(0L)) / 1000.0
                        } else {
                            heartbeatSec
                        }
                        val sleepSec = (heartbeatSec - elapsedSec).coerceAtLeast(2.0)
                        delay((sleepSec * 1_000.0).toLong())
                        if (!isActive) break

                        val liveConn = connectionStore.state.value
                        if (liveConn.isNetworkingSuspended || !liveConn.isDeviceNetworkReachable || !liveConn.hasPairedBackend) {
                            break
                        }
                        if (!liveConn.isConnected || liveConn.activeHost?.isOnline != true) {
                            continue
                        }

                        val nowLowPower = powerStateProvider.isLowPowerModeEnabled
                        val syncSnapshot = conversationSyncStore.state.value
                        val nowStreamHealthy = syncSnapshot.isStreamHealthy
                        val nowReachableLocalCount = liveConn.availableRelayInstances.count { it.status.isReachable }
                        val nowNeedsFastLocalSync = needsActiveLocalFullSyncPolling(
                            isRelay = isRelay,
                            streamHealthy = nowStreamHealthy,
                            reachableLocalCount = nowReachableLocalCount,
                        )
                        val nowNeedsFastCloudSync = isRelay &&
                            liveConn.isCloudOnline &&
                            !liveConn.requiresCloudSignIn &&
                            hasActiveCloudLiveTasks()
                        val onlineFullSyncSec = ConnectionPowerPolicy.onlineFullSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = nowLowPower,
                        )
                        val activeLiveSyncSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = activeHost.channel,
                            isLowPowerMode = nowLowPower,
                        )
                        val localFullSyncSec = if (nowNeedsFastLocalSync) activeLiveSyncSec else onlineFullSyncSec
                        val elapsedSinceFullSyncMs = currentTimeMillis() - lastFullSyncAtMs
                        val elapsedSinceCloudSyncMs = currentTimeMillis() - maxOf(lastFullSyncAtMs, lastCloudActiveSyncAtMs)
                        val needsFullSync = !nowStreamHealthy ||
                            syncSnapshot.hasIncompleteSummarySync ||
                            elapsedSinceFullSyncMs >= (localFullSyncSec * 1_000.0).toLong()
                        val needsCloudOnlyActiveSync = !needsFullSync &&
                            nowNeedsFastCloudSync &&
                            elapsedSinceCloudSyncMs >= (activeLiveSyncSec * 1_000.0).toLong()
                        val allowCrossHost = liveConn.selectedHostScope !is AgentsHostFilterScope.LocalHost

                        try {
                            var probe = probeHostReachabilityInternal(
                                allowCrossHostFallback = allowCrossHost,
                                verifyEndToEnd = false,
                                deferOfflineTransition = isRelay,
                            )
                            if (!probe.isSelectedHostOnline && isRelay) {
                                if (softOfflineConfirmDelayMs > 0L) {
                                    delay(softOfflineConfirmDelayMs)
                                }
                                if (!isActive) break
                                val confirmConn = connectionStore.state.value
                                if (confirmConn.isNetworkingSuspended ||
                                    !confirmConn.isDeviceNetworkReachable ||
                                    !confirmConn.hasPairedBackend
                                ) {
                                    break
                                }
                                probe = probeHostReachabilityInternal(
                                    allowCrossHostFallback = allowCrossHost,
                                    verifyEndToEnd = false,
                                    deferOfflineTransition = false,
                                )
                                if (probe.isSelectedHostOnline) {
                                    connectionStore.recordDiagnosticEvent(
                                        code = "soft-offline-absorbed",
                                        detail = "Transient heartbeat DISCONNECTED blip absorbed on recheck",
                                    )
                                } else {
                                    connectionStore.recordDiagnosticEvent(
                                        code = "host-offline-confirmed",
                                        detail = "Host confirmed offline on heartbeat recheck",
                                    )
                                }
                            }
                            if (!probe.isSelectedHostOnline) {
                                conversationSyncStore.stopSummarySubscriptionStream()
                                continue
                            }
                            consecutiveSyncFailures = 0
                            lastBackendActivityAtMs = currentTimeMillis()

                            val client = connectionStore.activeClient()
                            val refreshedHost = connectionStore.state.value.activeHost
                            val isUsingShortPollingFallback = conversationSyncStore.state.value.isUsingShortPollingFallback
                            if (client != null && refreshedHost != null) {
                                if (probe.relayTopologyChanged || (!nowStreamHealthy && !isUsingShortPollingFallback)) {
                                    startManagedSummaryStream(client, refreshedHost)
                                }
                                if (probe.relayTopologyChanged || needsFullSync) {
                                    refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                } else if (needsCloudOnlyActiveSync) {
                                    refreshWorkspacesAndSummaries(
                                        hostScope = AgentsHostFilterScope.AntigravityCloud,
                                        skipRelayListRefresh = true,
                                    )
                                }
                            }
                            if (activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                                scheduleProactiveCloudRenewalIfStale()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (ConnectionDomainStore.isBackendOfflineError(e)) {
                                consecutiveSyncFailures += 1
                                val threshold = ConnectionPowerPolicy.offlineFailureThreshold(activeHost.channel, e)
                                if (consecutiveSyncFailures >= threshold) {
                                    connectionStore.markAllChannelHostsOffline(error = e)
                                    conversationSyncStore.stopSummarySubscriptionStream()
                                }
                            }
                        }
                    } else {
                        val hasActiveCloudTasks = conn.isCloudOnline && !conn.requiresCloudSignIn && hasActiveLiveTasks()
                        val attempt = connectionStore.currentReconnectAttempt()
                        val baseDelaySec = ConnectionPowerPolicy.offlineBackoffDelaySeconds(
                            attempt = attempt,
                            isLowPowerMode = isLowPower,
                            applyJitter = true,
                        )
                        val delaySec = if (hasActiveCloudTasks) {
                            minOf(
                                baseDelaySec,
                                ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                                    channel = activeHost.channel,
                                    isLowPowerMode = isLowPower,
                                ),
                            )
                        } else {
                            baseDelaySec
                        }
                        connectionStore.recordScheduledOfflineRetry(attempt = attempt, delaySeconds = delaySec)
                        delay((delaySec * 1_000.0).toLong())
                        if (!isActive) break

                        val liveConn = connectionStore.state.value
                        if (liveConn.isNetworkingSuspended || !liveConn.isDeviceNetworkReachable || !liveConn.hasPairedBackend) {
                            break
                        }
                        if (liveConn.isConnected && liveConn.activeHost?.isOnline == true) {
                            continue
                        }

                        val client = connectionStore.activeClient()
                        if (client == null) {
                            val restored = try {
                                restoreSavedSession(startSummaryStream = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                            if (restored?.isSelectedHostOnline != true) {
                                connectionStore.incrementReconnectAttempt()
                            }
                            continue
                        }

                        val allowCrossHost = liveConn.selectedHostScope !is AgentsHostFilterScope.LocalHost
                        val recovered = try {
                            val probe = probeHostReachability(
                                allowCrossHostFallback = allowCrossHost,
                                verifyEndToEnd = true,
                            )
                            if (probe.isSelectedHostOnline) {
                                val nextHost = connectionStore.state.value.activeHost
                                if (nextHost != null) {
                                    startManagedSummaryStream(client, nextHost)
                                }
                                try {
                                    refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort post-recovery refresh.
                                }
                                try {
                                    replayPendingOutbox()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort post-recovery outbox replay.
                                }
                                scheduleConversationPreload()
                                resyncActiveConversationAfterRecovery(forceLiveStreamRestart = true)
                                true
                            } else {
                                if (probe.isCloudReachable) {
                                    val nowLowPower = powerStateProvider.isLowPowerModeEnabled
                                    val cloudSyncSec = if (hasActiveLiveTasks()) {
                                        ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                                            channel = activeHost.channel,
                                            isLowPowerMode = nowLowPower,
                                        )
                                    } else {
                                        ConnectionPowerPolicy.onlineFullSyncIntervalSeconds(
                                            channel = activeHost.channel,
                                            isLowPowerMode = nowLowPower,
                                        )
                                    }
                                    val needsCloudSync = (currentTimeMillis() - lastFullSyncAtMs) >= (cloudSyncSec * 1_000.0).toLong()
                                    if (needsCloudSync) {
                                        try {
                                            refreshWorkspacesAndSummaries(
                                                hostScope = AgentsHostFilterScope.AntigravityCloud,
                                                skipRelayListRefresh = true,
                                            )
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort periodic Cloud sync while local Macs remain offline.
                                        }
                                    }
                                    if (projectionStorage.loadPendingOutbox().isNotEmpty()) {
                                        try {
                                            replayPendingOutbox()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort Cloud outbox replay.
                                        }
                                    }
                                    if (activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                                        scheduleProactiveCloudRenewalIfStale()
                                    }
                                }
                                false
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (e is AntigravityRpcError.Unauthorized) {
                                // Stop noisy 401 retries until the user signs in again.
                                repeat(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size) {
                                    connectionStore.incrementReconnectAttempt()
                                }
                            }
                            false
                        }
                        if (!recovered) {
                            connectionStore.incrementReconnectAttempt()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Never allow background connectivity heartbeat failures to crash the app.
            } finally {
                connectivityHeartbeatJob = null
            }
        }
    }

    private suspend fun onHandshakeSucceeded(
        handshake: BackendHandshakeResult,
        startSummaryStream: Boolean,
    ) {
        summaryStreamEnabled = startSummaryStream
        val host = connectionStore.state.value.activeHost ?: return
        val nowMs = currentTimeMillis()
        val hasAnyReachableBackend = handshake.isSelectedHostOnline || handshake.isCloudReachable
        consecutiveSyncFailures = 0
        if (handshake.availableRelayInstances.isNotEmpty()) {
            lastRelayTopologyProbeAtMs = nowMs
            relayTopologyEpoch.update { it + 1L }
        }
        conversationSyncStore.applyHandshake(host, handshake)
        if (hasAnyReachableBackend) {
            lastBackendActivityAtMs = nowMs
            if (handshake.initialSyncCompleted && !conversationSyncStore.state.value.hasIncompleteSummarySync) {
                lastFullSyncAtMs = nowMs
            }
        }
        reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
        conversationSyncStore.resetSettledEmptyTitles()
        val client = connectionStore.activeClient()
        cloudBackfillJob?.cancel()
        cloudBackfillJob = null
        postConnectSyncJob?.cancel()
        postConnectSyncJob = null
        if (client != null && host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            cloudBackfillJob = scope.launch {
                try {
                    conversationSyncStore.backfillRemainingCloudPagesIfNeeded(client = client, host = host)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort background Cloud conversation pagination backfill.
                }
            }
        }
        if (client != null && hasAnyReachableBackend) {
            if (startSummaryStream && handshake.isSelectedHostOnline) {
                startManagedSummaryStream(client, host)
            }
            if (enablePostConnectHydration) {
                if (host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    (!handshake.initialSyncCompleted || (handshake.summaries.isEmpty() && handshake.workspaces.isEmpty()))
                ) {
                    val activeScope = if (handshake.isSelectedHostOnline) {
                        connectionStore.state.value.selectedHostScope
                    } else {
                        AgentsHostFilterScope.AntigravityCloud
                    }
                    val generation = hostSwitchGeneration
                    val topologyEpochAtLaunch = relayTopologyEpoch.value
                    val offlineEpoch = relayOfflineEpoch.value
                    postConnectSyncJob?.cancel()
                    postConnectSyncJob = scope.launch {
                        try {
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            val synced = conversationSyncStore.refreshWorkspacesAndSummaries(
                                client = client,
                                host = host,
                                hostScope = activeScope,
                                skipRelayListRefresh = true,
                            )
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            val liveScope = connectionStore.state.value.selectedHostScope
                            val latestRelayInstances = client.currentCachedRelayInstances().ifEmpty { synced.availableRelayInstances }
                            if (!isActive || hostSwitchGeneration != generation || relayOfflineEpoch.value != offlineEpoch) return@launch
                            if (relayTopologyEpoch.value == topologyEpochAtLaunch) {
                                if (latestRelayInstances.isNotEmpty() || synced.cloudSucceeded) {
                                    connectionStore.syncRelayInstances(
                                        instances = latestRelayInstances,
                                        latencyMs = synced.latencyMs,
                                        succeededInstanceUuids = synced.succeededInstanceUuids,
                                        allowCrossHostPromotion = liveScope !is AgentsHostFilterScope.LocalHost,
                                        cloudSucceeded = synced.cloudSucceeded,
                                    )
                                }
                                if (activeScope is AgentsHostFilterScope.LocalHost && synced.succeededInstanceUuids.isEmpty()) {
                                    val relayStillReachable = latestRelayInstances.any {
                                        (it.uuid == host.instanceId || it.name == host.hostname) && it.status.isReachable
                                    }
                                    if (!relayStillReachable) {
                                        connectionStore.markInstanceOffline(
                                            instanceUuid = host.instanceId,
                                            errorMessage = "${host.hostname} is currently offline.",
                                        )
                                    }
                                } else if (synced.succeededInstanceUuids.isEmpty() &&
                                    !synced.cloudSucceeded &&
                                    latestRelayInstances.isNotEmpty() &&
                                    latestRelayInstances.all { !it.status.isReachable }
                                ) {
                                    connectionStore.markAllChannelHostsOffline(
                                        errorMessage = "No reachable Antigravity Desktop instances online",
                                    )
                                }
                            } else if (synced.cloudSucceeded) {
                                connectionStore.syncRelayInstances(
                                    instances = emptyList(),
                                    latencyMs = synced.latencyMs,
                                    succeededInstanceUuids = synced.succeededInstanceUuids,
                                    allowCrossHostPromotion = liveScope !is AgentsHostFilterScope.LocalHost,
                                    cloudSucceeded = true,
                                )
                            }
                            reconcileSelectedProjectForScope(connectionStore.state.value.selectedHostScope)
                            scheduleConversationPreload()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (hostSwitchGeneration == generation &&
                                relayTopologyEpoch.value == topologyEpochAtLaunch &&
                                ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                            ) {
                                if (host.instanceId.isNotBlank()) {
                                    client.markRelayInstancesDisconnected(setOf(host.instanceId))
                                }
                                connectionStore.markInstanceOffline(
                                    instanceUuid = host.instanceId,
                                    errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                                )
                            }
                        }
                    }
                } else if (handshake.isSelectedHostOnline) {
                    scheduleConversationPreload()
                }
                scheduleQuietBackgroundAutomationsRefresh(force = workspaceStore.state.value.automations.isEmpty())
                val hasLocalHostForMetadata =
                    host.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                        handshake.isSelectedHostOnline ||
                        connectionStore.state.value.hasAnyOnlineLocalHost
                if (hasLocalHostForMetadata) {
                    scope.launch {
                        try {
                            refreshModelCatalog()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort live model catalog hydration; sheet refreshes again on open.
                        }
                    }
                    scope.launch {
                        try {
                            refreshSlashCommands(force = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort live slash commands hydration.
                        }
                    }
                    scope.launch {
                        try {
                            refreshUserProfile()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort signed-in user profile hydration; greeting falls back cleanly without blocking handshake.
                        }
                    }
                    scope.launch {
                        try {
                            refreshPermissionSettings()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort synced permission settings hydration; Settings refreshes again on open.
                        }
                    }
                    if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) {
                        scope.launch {
                            try {
                                refreshCustomizations()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Best-effort live skills/customizations hydration on direct hosts.
                            }
                        }
                    }
                } else if (host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    connectionStore.state.value.isCloudOnline &&
                    !connectionStore.state.value.requiresCloudSignIn
                ) {
                    scope.launch {
                        try {
                            refreshModelCatalog()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort Cloud-only model catalog hydration via ListAvailableModels.
                        }
                    }
                }
                if (projectionStorage.loadPendingOutbox().isNotEmpty()) {
                    scope.launch {
                        try {
                            val liveConn = connectionStore.state.value
                            if (liveConn.isConnected || liveConn.isCloudOnline) {
                                val settings = settingsStore.state.value
                                replayPendingOutbox(
                                    modelId = settings.selectedModelId,
                                    effort = settings.selectedEffort,
                                    mode = settings.selectedMode,
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort outbox replay after reconnect; never crash process.
                        }
                    }
                }
            }
        }
        if (host.channel == RemoteConnectionChannel.CLOUD_RELAY && hasAnyReachableBackend) {
            scheduleProactiveCloudRenewalIfStale()
        }
        if (startSummaryStream) {
            startForegroundConnectivityLoopIfNeeded()
        }
    }

    private val embedResourceCacheMutex = Mutex()
    private val embedResourceCache = LinkedHashMap<String, ResolvedEmbedResource>()

    /**
     * Resolves an inline `data:` URI, `http(s)://` URL, or host-local `file://` image/artifact URI
     * with a bounded in-memory cache and live backend RPC fallback (`ReadFile` / `ReadArtifactFile` /
     * `GetArtifactSnapshots` / `GetRevisionArtifact`).
     */
    @Throws(Throwable::class)
    public suspend fun resolveEmbedResource(
        uri: String,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        resolveEmbedResourceInternal(uri = uri, cascadeId = cascadeId)
    }

    /**
     * Fetches the next 2 MB byte chunk of a truncated remote file starting at [offset]
     * strictly on [workDispatcher] (never blocking the main thread).
     */
    @Throws(Throwable::class)
    public suspend fun fetchEmbedResourceChunk(
        uri: String,
        offset: Long,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        val trimmed = uri.trim()
        if (trimmed.isEmpty() || offset <= 0L) return@withContext null
        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return@withContext null
        val client = connectionStore.activeClient() ?: return@withContext null
        val effectiveCascadeId = cascadeId?.takeIf { it.isNotBlank() } ?: chatStore.state.value.activeCascadeId
        val originUuid = conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == effectiveCascadeId }
            ?.originInstanceUuid
        try {
            client.fetchRemoteArtifactResource(
                uri = trimmed,
                cascadeId = effectiveCascadeId,
                instanceUuidOverride = originUuid,
                startOffset = offset,
                maxBytesOverride = ResolvedEmbedResource.TEXT_PREVIEW_CHUNK_BYTES,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Fetches the next 2 MB chunk for [current] using `current.nextByteOffset`, merges the decoded
     * text off the main thread on [workDispatcher], and updates the in-memory embed cache.
     */
    @Throws(Throwable::class)
    public suspend fun loadMoreEmbedResource(
        current: ResolvedEmbedResource,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? = withContext(workDispatcher) {
        if (!current.hasMoreRemoteBytes) return@withContext null
        val nextOffset = current.nextByteOffset ?: return@withContext null
        val chunk = fetchEmbedResourceChunk(
            uri = current.uri,
            offset = nextOffset,
            cascadeId = cascadeId,
        ) ?: return@withContext null
        val mergedText = when {
            current.textContent != null && chunk.textContent != null -> current.textContent + chunk.textContent
            chunk.textContent != null -> chunk.textContent
            else -> current.textContent
        }
        val merged = current.copy(
            textContent = mergedText,
            binaryData = null,
            isTruncated = chunk.isTruncated,
            nextByteOffset = chunk.nextByteOffset,
        )
        cacheResolvedEmbedResource(current.uri, merged)
        merged
    }

    private suspend fun resolveEmbedResourceInternal(
        uri: String,
        cascadeId: String? = null,
    ): ResolvedEmbedResource? {
        val trimmed = uri.trim()
        if (trimmed.isEmpty()) return null

        val cacheKey = ResolvedEmbedResource.normalizePath(trimmed).ifEmpty { trimmed }
        val targetBase = cacheKey.trimEnd('/').substringAfterLast('/').lowercase()
        embedResourceCacheMutex.withLock {
            embedResourceCache[cacheKey]?.let { return it }
            embedResourceCache[trimmed]?.let { return it }
            if (targetBase.isNotEmpty()) {
                val baseMatches = embedResourceCache.values.filter {
                    it.normalizedPath.trimEnd('/').substringAfterLast('/').lowercase() == targetBase
                }
                if (baseMatches.size == 1 || (baseMatches.isNotEmpty() && (cacheKey.contains("/brain/") || cacheKey.contains("/.gemini/")))) {
                    return baseMatches.first()
                }
            }
        }

        // Tier 1b: Harvest directly from active conversation steps & artifact snapshots (works offline & over Cloud Relay)
        val effectiveCascadeId = cascadeId?.takeIf { it.isNotBlank() } ?: chatStore.state.value.activeCascadeId
        lookupEmbedInLocalTrajectory(trimmed, cacheKey, targetBase, effectiveCascadeId)?.let { localHit ->
            cacheResolvedEmbedResource(trimmed, localHit)
            return localHit
        }

        val lower = trimmed.lowercase()
        if (lower.startsWith("data:")) {
            val decoded = ResolvedEmbedResource.decodeDataUri(trimmed) ?: return null
            cacheResolvedEmbedResource(trimmed, decoded)
            return decoded
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return ResolvedEmbedResource(
                uri = trimmed,
                normalizedPath = trimmed,
                mimeType = ResolvedEmbedResource.inferredMimeType(trimmed),
                textContent = null,
                binaryData = null,
                source = EmbedResourceSource.DIRECT_NETWORK,
            )
        }

        val conn = connectionStore.state.value
        if (conn.isNetworkingSuspended || !conn.isDeviceNetworkReachable) return null
        val client = connectionStore.activeClient() ?: return null
        val originUuid = conversationSyncStore.state.value.summaries
            .firstOrNull { it.cascadeId == effectiveCascadeId }
            ?.originInstanceUuid
        val fetched = try {
            client.fetchRemoteArtifactResource(
                uri = trimmed,
                cascadeId = effectiveCascadeId,
                instanceUuidOverride = originUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        cacheResolvedEmbedResource(trimmed, fetched)
        return fetched
    }

    private fun lookupEmbedInLocalTrajectory(
        rawUri: String,
        normalizedTarget: String,
        targetBase: String,
        cascadeId: String,
    ): ResolvedEmbedResource? {
        fun matchesPath(candidateRaw: String): Boolean {
            val norm = ResolvedEmbedResource.normalizePath(candidateRaw)
            if (norm == normalizedTarget) return true
            if (targetBase.isEmpty()) return false
            val candBase = norm.trimEnd('/').substringAfterLast('/').lowercase()
            if (candBase != targetBase) return false
            return !normalizedTarget.startsWith("/") ||
                normalizedTarget.contains("/brain/") ||
                normalizedTarget.contains("/.gemini/") ||
                norm.endsWith("/$normalizedTarget")
        }

        val matchedArtifact = reviewStore.state.value.artifacts.firstOrNull {
            it.content.isNotEmpty() && matchesPath(it.artifactPath)
        }
        if (matchedArtifact != null) {
            return ResolvedEmbedResource(
                uri = rawUri,
                normalizedPath = normalizedTarget,
                mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                textContent = matchedArtifact.content,
                binaryData = matchedArtifact.content.encodeToByteArray(),
                source = EmbedResourceSource.ARTIFACT_SNAPSHOT,
            )
        }

        val chatState = chatStore.state.value
        val stepLists = buildList {
            chatState.stepsByCascadeId[cascadeId]?.let { add(it) }
            val activeCid = chatState.activeCascadeId
            if (activeCid.isNotEmpty() && activeCid != cascadeId) {
                chatState.stepsByCascadeId[activeCid]?.let { add(it) }
            }
        }
        for (steps in stepLists) {
            for (step in steps.asReversed()) {
                val ca = step.codeAction
                val caContent = ca?.fileContent
                if (ca != null && !caContent.isNullOrEmpty() && matchesPath(ca.targetFileUri)) {
                    return ResolvedEmbedResource(
                        uri = rawUri,
                        normalizedPath = normalizedTarget,
                        mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                        textContent = caContent,
                        binaryData = caContent.encodeToByteArray(),
                        source = EmbedResourceSource.TRAJECTORY_STEP,
                    )
                }
                val vf = step.viewFile
                val vfContent = vf?.fileContent
                if (vf != null && !vfContent.isNullOrEmpty() && matchesPath(vf.fileUri)) {
                    return ResolvedEmbedResource(
                        uri = rawUri,
                        normalizedPath = normalizedTarget,
                        mimeType = ResolvedEmbedResource.inferredMimeType(rawUri),
                        textContent = vfContent,
                        binaryData = vfContent.encodeToByteArray(),
                        source = EmbedResourceSource.TRAJECTORY_STEP,
                    )
                }
            }
        }
        return null
    }

    private suspend fun cacheResolvedEmbedResource(rawUri: String, resource: ResolvedEmbedResource) {
        embedResourceCacheMutex.withLock {
            if (embedResourceCache.size >= 48) {
                val oldestKey = embedResourceCache.keys.firstOrNull()
                if (oldestKey != null) embedResourceCache.remove(oldestKey)
            }
            val key = resource.normalizedPath.ifEmpty { rawUri }
            embedResourceCache[key] = resource
        }
    }

    @Throws(Throwable::class)
    public suspend fun repairStepDetailIfNeeded(
        stepIndex: Int,
        cascadeId: String = chatStore.state.value.activeCascadeId,
    ): CascadeStep? {
        if (isVerificationMode || cascadeId.isBlank() || stepIndex < 0) return null
        val client = connectionStore.activeClient() ?: return null
        val summary = conversationSyncStore.state.value.summaries.firstOrNull { it.cascadeId == cascadeId }
        val repaired = client.fetchSingleStepDetailJson(
            cascadeId = cascadeId,
            stepIndex = stepIndex,
            instanceUuidOverride = summary?.originInstanceUuid,
            allowCrossHostFailover = summary?.isCloud == true,
        ) ?: return null
        chatStore.replaceRepairedStep(cascadeId, repaired)
        return repaired
    }

    private fun parseElapsedSeconds(rawLabel: String?): Int {
        if (rawLabel.isNullOrBlank()) return 0
        var total = 0
        for (token in rawLabel.trim().split(' ')) {
            when {
                token.endsWith("h") -> total += (token.dropLast(1).toIntOrNull() ?: 0) * 3600
                token.endsWith("m") -> total += (token.dropLast(1).toIntOrNull() ?: 0) * 60
                token.endsWith("s") -> total += token.dropLast(1).toIntOrNull() ?: 0
            }
        }
        return total
    }

    public companion object {
        public const val DEFAULT_AUTOMATION_GUIDED_PROMPT: String =
            "Guide me through creating an automated task"
        private const val MAX_BACKGROUND_HYDRATE_COUNT: Int = 32
        private const val MAX_RECENT_STEP_PRELOAD_COUNT: Int = 8
        private const val MAX_CLOUD_RELAY_RECENT_STEP_PRELOAD_COUNT: Int = 12
        internal const val MAX_CLOUD_RELAY_PRELOAD_STEP_COUNT: Int = 120
        private const val PRELOAD_RETRY_COOLDOWN_MS: Long = 30_000L
        private const val OFFLINE_HOST_RECHECK_MIN_INTERVAL_MS: Long = 5_000L
        public const val DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS: Long = 12L * 60L * 1_000L
        public const val DEFAULT_COOKIE_EXPIRY_LEAD_TIME_MS: Long = 60L * 60L * 1_000L
        public const val DEFAULT_EXPIRY_RETRY_COOLDOWN_MS: Long = 5L * 60L * 1_000L

        public fun createEsddVerificationCoordinator(): AntigravityCoreCoordinator =
            EsddVerificationFixtures.createVerificationCoordinator()
    }
}
