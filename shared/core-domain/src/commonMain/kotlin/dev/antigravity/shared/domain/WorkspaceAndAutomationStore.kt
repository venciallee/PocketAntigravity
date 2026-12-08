package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOAuthValidator
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.RemotePathStat
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws
import kotlin.random.Random

public data class WorkspaceAndAutomationState(
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val automations: List<AutomationItem> = emptyList(),
    public val selectedAutomationId: String = "auto-nightly-audit",
    public val availableRepos: List<GitHubRepoItem> = emptyList(),
    public val contextCandidates: List<ContextCandidateItem> = emptyList(),
    public val attachedComposerChips: List<ComposerAttachmentChip> = emptyList(),
    public val displayOptions: AgentDisplayOptions = AgentDisplayOptions(),
    public val collapsedProjectIds: Set<String> = emptySet(),
    public val pinnedProjectIds: Set<String> = emptySet(),
    public val selectedProjectId: String = "ledger-svc",
    public val newProjectDraft: NewProjectDraft = NewProjectDraft(),
    public val isLoadingAutomations: Boolean = false,
    public val cloudTriggerAuthState: CloudTriggerAuthState = CloudTriggerAuthState(),
    public val isAuthorizingCloudTriggers: Boolean = false,
    public val isAwaitingCloudTriggerOAuthReturn: Boolean = false,
    public val pendingCloudTriggerOAuthOptionId: String? = null,
    public val isRenewingTriggerCredentials: Boolean = false,
    public val cloudTriggerAuthNotice: String? = null,
    public val cloudTriggerAuthNoticeIsError: Boolean = false,
    public val lastCapabilityError: String? = null,
)

/**
 * Shared KMP domain store managing Projects (`UE05`), Display Options (`UE02`),
 * Native Sidecar Automations (`UE06`), and Composer Add-Context candidates/chips (`UE08`).
 */
public class WorkspaceAndAutomationStore(
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val onCapabilityError: (String) -> Unit = {},
) {
    private var isFixtureSeeded: Boolean = false
    private var persistedSelectedProjectByScope: Map<String, String> =
        loadPersistedSelectedProjectByScope(preferencesStore)
    private var selectedProjectIsFallback: Boolean = persistedSelectedProjectByScope.isEmpty()

    private val _state = MutableStateFlow(
        WorkspaceAndAutomationState(
            displayOptions = loadPersistedDisplayOptions(preferencesStore),
            collapsedProjectIds = loadPersistedCollapsedProjectIds(preferencesStore),
            pinnedProjectIds = loadPersistedPinnedProjectIds(preferencesStore),
            selectedProjectId = persistedSelectedProjectByScope[SCOPE_KEY_ALL]
                ?: persistedSelectedProjectByScope[SCOPE_KEY_LAST]
                ?: "ledger-svc",
        ),
    )
    public val state: StateFlow<WorkspaceAndAutomationState> = _state.asStateFlow()
    private val verificationCreatedDirectories: MutableSet<String> = mutableSetOf()

    public fun seedFixture(
        projects: List<ProjectWorkspace>,
        automations: List<AutomationItem>,
        availableRepos: List<GitHubRepoItem>,
        contextCandidates: List<ContextCandidateItem>,
        attachedComposerChips: List<ComposerAttachmentChip> = emptyList(),
        selectedProjectId: String = "ledger-svc",
    ) {
        isFixtureSeeded = true
        selectedProjectIsFallback = false
        _state.update {
            it.copy(
                projects = projects,
                automations = automations,
                availableRepos = availableRepos,
                contextCandidates = contextCandidates,
                attachedComposerChips = attachedComposerChips,
                displayOptions = AgentDisplayOptions(),
                collapsedProjectIds = emptySet(),
                pinnedProjectIds = emptySet(),
                selectedProjectId = selectedProjectId,
                newProjectDraft = NewProjectDraft(
                    runsOn = ProjectRuntimeTarget.CLOUD,
                    source = dev.antigravity.shared.model.ProjectSourceKind.GITHUB_REPO,
                    selectedRepo = availableRepos.firstOrNull(),
                    projectName = "ledger-svc-cloud",
                ),
                cloudTriggerAuthState = CloudTriggerAuthState(),
                isAuthorizingCloudTriggers = false,
                isAwaitingCloudTriggerOAuthReturn = false,
                pendingCloudTriggerOAuthOptionId = null,
                isRenewingTriggerCredentials = false,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
                lastCapabilityError = null,
            )
        }
    }

    public fun updateDisplayOptions(transform: (AgentDisplayOptions) -> AgentDisplayOptions) {
        var nextSnapshot: AgentDisplayOptions? = null
        _state.update { prev ->
            val updated = transform(prev.displayOptions)
            if (updated != prev.displayOptions) {
                nextSnapshot = updated
            }
            prev.copy(displayOptions = updated)
        }
        if (!isFixtureSeeded) {
            nextSnapshot?.let(::persistDisplayOptions)
        }
    }

    public fun resetDisplayOptions() {
        val reset = AgentDisplayOptions()
        _state.update { it.copy(displayOptions = reset) }
        if (!isFixtureSeeded) {
            persistDisplayOptions(reset)
        }
    }

    private fun persistDisplayOptions(options: AgentDisplayOptions) {
        runCatching {
            val encoded = displayOptionsJson.encodeToString(options)
            preferencesStore.putString(KEY_DISPLAY_OPTIONS, encoded)
        }
    }

    public fun isProjectCollapsed(projectId: String): Boolean =
        projectId in _state.value.collapsedProjectIds

    public fun isPinnedSectionCollapsed(): Boolean =
        isProjectCollapsed(PINNED_SECTION_COLLAPSE_ID)

    public fun togglePinnedSectionCollapsed(persist: Boolean = true) {
        toggleProjectExpanded(PINNED_SECTION_COLLAPSE_ID, persist = persist)
    }

    public fun toggleProjectExpanded(projectId: String, persist: Boolean = true) {
        var nextCollapsedSnapshot: Set<String> = emptySet()
        _state.update { prev ->
            val nowCollapsed = projectId !in prev.collapsedProjectIds
            val nextCollapsed = if (nowCollapsed) {
                prev.collapsedProjectIds + projectId
            } else {
                prev.collapsedProjectIds - projectId
            }
            nextCollapsedSnapshot = nextCollapsed
            val nextProjects = prev.projects.map { proj ->
                if (proj.id == projectId) proj.copy(isExpandedInHome = !nowCollapsed) else proj
            }
            prev.copy(
                collapsedProjectIds = nextCollapsed,
                projects = nextProjects,
            )
        }
        if (persist) {
            persistCollapsedProjectIds(nextCollapsedSnapshot)
        }
    }

    private fun persistCollapsedProjectIds(ids: Set<String>) {
        runCatching {
            val encoded = Json.encodeToString(ids.sorted())
            preferencesStore.putString(KEY_COLLAPSED_PROJECT_IDS, encoded)
        }
    }

    public fun isProjectPinned(projectId: String): Boolean =
        projectId in _state.value.pinnedProjectIds

    public fun toggleProjectPinned(projectId: String, persist: Boolean = true) {
        if (projectId.isBlank()) return
        var nextPinnedSnapshot: Set<String> = emptySet()
        _state.update { prev ->
            val nextPinned = if (projectId in prev.pinnedProjectIds) {
                prev.pinnedProjectIds - projectId
            } else {
                prev.pinnedProjectIds + projectId
            }
            nextPinnedSnapshot = nextPinned
            prev.copy(pinnedProjectIds = nextPinned)
        }
        if (persist && !isFixtureSeeded) {
            persistPinnedProjectIds(nextPinnedSnapshot)
        }
    }

    private fun persistPinnedProjectIds(ids: Set<String>) {
        runCatching {
            val encoded = Json.encodeToString(ids.sorted())
            preferencesStore.putString(KEY_PINNED_PROJECT_IDS, encoded)
        }
    }

    public fun selectProject(projectId: String) {
        selectProject(
            projectId = projectId,
            hostScope = null,
            persist = false,
            isFallback = false,
        )
    }

    public fun selectProject(
        projectId: String,
        hostScope: AgentsHostFilterScope? = null,
        persist: Boolean = false,
        isFallback: Boolean = false,
    ) {
        selectedProjectIsFallback = isFallback
        _state.update { it.copy(selectedProjectId = projectId) }
        if (persist && !isFixtureSeeded) {
            val scopeKey = hostScope?.let(::scopePersistenceKey)
            val normalized = projectId.trim()
            val updated = persistedSelectedProjectByScope.toMutableMap()
            if (normalized.isEmpty()) {
                if (scopeKey != null) updated.remove(scopeKey)
            } else {
                if (scopeKey != null) updated[scopeKey] = normalized
                updated[SCOPE_KEY_LAST] = normalized
            }
            persistedSelectedProjectByScope = updated
            persistSelectedProjectByScope(updated)
        }
    }

    public fun persistedProjectIdForScope(hostScope: AgentsHostFilterScope): String? {
        if (isFixtureSeeded) return null
        val key = scopePersistenceKey(hostScope)
        return persistedSelectedProjectByScope[key]
            ?: if (hostScope is AgentsHostFilterScope.AllHosts) {
                persistedSelectedProjectByScope[SCOPE_KEY_LAST]
            } else {
                null
            }
    }

    public fun isUsingFallbackProjectSelection(): Boolean = selectedProjectIsFallback

    public fun clearPersistedSelectedProjects() {
        persistedSelectedProjectByScope = emptyMap()
        selectedProjectIsFallback = false
        preferencesStore.putString(KEY_SELECTED_PROJECT_BY_SCOPE, null)
        _state.update { it.copy(selectedProjectId = "") }
    }

    public fun exitFixtureMode() {
        isFixtureSeeded = false
        persistedSelectedProjectByScope = loadPersistedSelectedProjectByScope(preferencesStore)
        selectedProjectIsFallback = true
        _state.update {
            it.copy(
                projects = emptyList(),
                selectedProjectId = "",
            )
        }
    }

    private fun persistSelectedProjectByScope(map: Map<String, String>) {
        runCatching {
            val encoded = Json.encodeToString(map)
            preferencesStore.putString(KEY_SELECTED_PROJECT_BY_SCOPE, encoded)
        }
    }

    public companion object {
        public const val PINNED_SECTION_COLLAPSE_ID: String = "__pinned__"
        public val DEFAULT_OAUTH_POLL_BACKOFF_MS: List<Long> = listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L)
        internal const val KEY_COLLAPSED_PROJECT_IDS: String = "antigravity.kmp.collapsedProjectIds.v1"
        internal const val KEY_PINNED_PROJECT_IDS: String = "antigravity.kmp.pinnedProjectIds.v1"
        internal const val KEY_DISPLAY_OPTIONS: String = "antigravity.kmp.displayOptions.v1"
        internal const val KEY_SELECTED_PROJECT_BY_SCOPE: String = "antigravity.kmp.selectedProjectByScope.v1"
        internal const val SCOPE_KEY_ALL: String = "all"
        internal const val SCOPE_KEY_CLOUD: String = "cloud"
        internal const val SCOPE_KEY_LAST: String = "__last__"
        private val displayOptionsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private val VERIFICATION_SEED_DIRECTORIES: Set<String> = setOf(
            "/",
            "/Users",
            "/Users/dev",
            "/Users/dev/workspace",
            "/Users/dev/workspace/ledger-svc",
            "/Users/dev/workspace/web-console",
            "/Users/dev/workspace/design-tokens",
            "/Users/dev/Documents",
            "/Users/dev/Desktop",
            "/Users/dev/.config",
        )

        public fun scopePersistenceKey(scope: AgentsHostFilterScope): String = when (scope) {
            AgentsHostFilterScope.AllHosts -> SCOPE_KEY_ALL
            AgentsHostFilterScope.AntigravityCloud -> SCOPE_KEY_CLOUD
            is AgentsHostFilterScope.LocalHost -> {
                val normName = scope.name.trim().lowercase()
                val normId = scope.id.trim().lowercase()
                "local:${normName.ifEmpty { normId }}"
            }
        }

        private fun loadPersistedSelectedProjectByScope(preferencesStore: KeyValuePreferencesStore): Map<String, String> {
            val raw = preferencesStore.getString(KEY_SELECTED_PROJECT_BY_SCOPE) ?: return emptyMap()
            return runCatching {
                Json.decodeFromString<Map<String, String>>(raw)
                    .filterValues { it.isNotBlank() }
            }.getOrDefault(emptyMap())
        }

        private fun loadPersistedCollapsedProjectIds(preferencesStore: KeyValuePreferencesStore): Set<String> {
            val raw = preferencesStore.getString(KEY_COLLAPSED_PROJECT_IDS) ?: return emptySet()
            return runCatching {
                Json.decodeFromString<List<String>>(raw).toSet()
            }.getOrDefault(emptySet())
        }

        private fun loadPersistedPinnedProjectIds(preferencesStore: KeyValuePreferencesStore): Set<String> {
            val raw = preferencesStore.getString(KEY_PINNED_PROJECT_IDS) ?: return emptySet()
            return runCatching {
                Json.decodeFromString<List<String>>(raw).toSet()
            }.getOrDefault(emptySet())
        }

        private fun loadPersistedDisplayOptions(preferencesStore: KeyValuePreferencesStore): AgentDisplayOptions {
            val raw = preferencesStore.getString(KEY_DISPLAY_OPTIONS) ?: return AgentDisplayOptions()
            return runCatching {
                displayOptionsJson.decodeFromString<AgentDisplayOptions>(raw)
            }.getOrDefault(AgentDisplayOptions())
        }
    }

    public fun updateNewProjectDraft(transform: (NewProjectDraft) -> NewProjectDraft) {
        _state.update { it.copy(newProjectDraft = transform(it.newProjectDraft)) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshAutomations(
        client: AntigravityKmpRpcClient?,
        silent: Boolean = false,
        includeAllOnlineLocalHosts: Boolean = false,
    ): List<AutomationItem> {
        if (client == null) return _state.value.automations
        if (!silent) {
            _state.update { it.copy(isLoadingAutomations = true) }
        }
        return try {
            val (remote, optionsSnapshot) = coroutineScope {
                val automationsDeferred = async {
                    client.listAutomations(includeAllOnlineLocalHosts = includeAllOnlineLocalHosts)
                }
                val optionsDeferred = async {
                    try {
                        client.listCloudTriggerOptions()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
                automationsDeferred.await() to optionsDeferred.await()
            }
            _state.update { prev ->
                val rawAuth = optionsSnapshot ?: prev.cloudTriggerAuthState
                val nextAuth = if (prev.isAuthorizingCloudTriggers || prev.isAwaitingCloudTriggerOAuthReturn) {
                    rawAuth.clearingOneTimeAuthorizeUri(prev.pendingCloudTriggerOAuthOptionId)
                } else {
                    rawAuth
                }
                prev.copy(
                    automations = remote,
                    selectedAutomationId = prev.selectedAutomationId.takeIf { id ->
                        remote.any { it.id == id }
                    } ?: remote.firstOrNull()?.id.orEmpty(),
                    isLoadingAutomations = false,
                    cloudTriggerAuthState = nextAuth,
                    lastCapabilityError = null,
                )
            }
            remote
        } catch (e: CancellationException) {
            if (!silent) {
                _state.update { it.copy(isLoadingAutomations = false) }
            }
            throw e
        } catch (e: Throwable) {
            if (!silent) {
                _state.update { it.copy(isLoadingAutomations = false) }
                recordCapabilityError(ProtocolCompatibilityEngine.formatUserFacingRpcError(e))
            }
            _state.value.automations
        }
    }

    @Throws(Throwable::class)
    public suspend fun refreshCloudTriggerAuthState(
        client: AntigravityKmpRpcClient?,
    ): CloudTriggerAuthState {
        if (client == null) return _state.value.cloudTriggerAuthState
        return try {
            val latest = client.listCloudTriggerOptions()
            _state.update { prev ->
                val nextAuth = if (prev.isAuthorizingCloudTriggers || prev.isAwaitingCloudTriggerOAuthReturn) {
                    latest.clearingOneTimeAuthorizeUri(prev.pendingCloudTriggerOAuthOptionId)
                } else {
                    latest
                }
                prev.copy(cloudTriggerAuthState = nextAuth)
            }
            _state.value.cloudTriggerAuthState
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            _state.value.cloudTriggerAuthState
        }
    }

    /**
     * Resolves and strictly validates a one-time Google OAuth offline consent URL (`https://accounts.google.com/...`)
     * for Cloud Automations, clears the one-time URI from memory immediately, and arms foreground return polling.
     */
    @Throws(Throwable::class)
    public suspend fun beginCloudTriggerOAuthAuthorization(
        client: AntigravityKmpRpcClient?,
        optionId: String? = null,
    ): String? {
        if (client == null) {
            _state.update {
                it.copy(
                    cloudTriggerAuthNotice = "Failed to refresh credentials",
                    cloudTriggerAuthNoticeIsError = true,
                )
            }
            return null
        }
        _state.update {
            it.copy(
                isAuthorizingCloudTriggers = true,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
        try {
            var snapshot = _state.value.cloudTriggerAuthState
            val currentAutomations = _state.value.automations
            val targetOptionId = optionId?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (snapshot.isGlobalOAuthConsentRequired) null else snapshot.pendingOptionIds(currentAutomations).firstOrNull()
            var candidateUri = snapshot.resolveAuthorizeUri(targetOptionId)
            if (candidateUri == null) {
                snapshot = client.listCloudTriggerOptions()
                _state.update { it.copy(cloudTriggerAuthState = snapshot) }
                val refreshedTarget = optionId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (snapshot.isGlobalOAuthConsentRequired) null else snapshot.pendingOptionIds(currentAutomations).firstOrNull()
                val stillRequired = if (refreshedTarget != null && !snapshot.isGlobalOAuthConsentRequired) {
                    snapshot.options.any { it.id == refreshedTarget && it.oauthConsentRequired }
                } else {
                    snapshot.needsOAuthConsent(currentAutomations)
                }
                if (!stillRequired) {
                    _state.update {
                        it.copy(
                            isAuthorizingCloudTriggers = false,
                            isAwaitingCloudTriggerOAuthReturn = false,
                            pendingCloudTriggerOAuthOptionId = null,
                            cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                            cloudTriggerAuthNoticeIsError = false,
                        )
                    }
                    return null
                }
                candidateUri = snapshot.resolveAuthorizeUri(refreshedTarget)
            }

            // Immediately scrub one-time authorize URI from memory regardless of validation outcome.
            _state.update { prev ->
                prev.copy(cloudTriggerAuthState = prev.cloudTriggerAuthState.clearingOneTimeAuthorizeUri(targetOptionId))
            }

            val validated = CloudTriggerOAuthValidator.validateAuthorizeUri(candidateUri)
            if (validated == null) {
                _state.update {
                    it.copy(
                        isAuthorizingCloudTriggers = false,
                        isAwaitingCloudTriggerOAuthReturn = false,
                        pendingCloudTriggerOAuthOptionId = null,
                        cloudTriggerAuthNotice = "OAuth authorization URL is not available for remote automations.",
                        cloudTriggerAuthNoticeIsError = true,
                    )
                }
                return null
            }

            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = true,
                    pendingCloudTriggerOAuthOptionId = targetOptionId,
                )
            }
            return validated
        } catch (e: CancellationException) {
            _state.update { it.copy(isAuthorizingCloudTriggers = false) }
            throw e
        } catch (_: Throwable) {
            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = false,
                    pendingCloudTriggerOAuthOptionId = null,
                    cloudTriggerAuthNotice = "Failed to refresh credentials",
                    cloudTriggerAuthNoticeIsError = true,
                )
            }
            return null
        }
    }

    /**
     * Polls `ListTriggerOptions` with upstream's backoff (`[2s, 4s, 8s, 16s, 30s]`) after the user
     * returns from the system browser OAuth consent page.
     */
    @Throws(Throwable::class)
    public suspend fun pollCloudTriggerOAuthCompletion(
        client: AntigravityKmpRpcClient?,
        includeAllOnlineLocalHosts: Boolean = true,
        backoffDelaysMs: List<Long> = DEFAULT_OAUTH_POLL_BACKOFF_MS,
    ): Boolean {
        if (client == null || !_state.value.isAwaitingCloudTriggerOAuthReturn) return false
        val targetOptionId = _state.value.pendingCloudTriggerOAuthOptionId

        fun isStillRequired(snapshot: CloudTriggerAuthState, automations: List<AutomationItem>): Boolean {
            return if (targetOptionId != null && !snapshot.isGlobalOAuthConsentRequired) {
                snapshot.options.any { it.id == targetOptionId && it.oauthConsentRequired }
            } else {
                snapshot.needsOAuthConsent(automations)
            }
        }

        _state.update { it.copy(isAuthorizingCloudTriggers = true) }
        try {
            val attempts = listOf(0L) + backoffDelaysMs
            for (waitMs in attempts) {
                if (waitMs > 0L) delay(waitMs)
                if (!_state.value.isAwaitingCloudTriggerOAuthReturn) {
                    _state.update { it.copy(isAuthorizingCloudTriggers = false) }
                    return false
                }
                val latest = try {
                    client.listCloudTriggerOptions()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                } ?: continue

                _state.update { it.copy(cloudTriggerAuthState = latest) }
                val currentAutomations = _state.value.automations
                if (!isStillRequired(latest, currentAutomations)) {
                    // Best-effort renew active triggers for newly consented option, matching upstream web behavior.
                    if (targetOptionId != null) {
                        val activeIds = currentAutomations
                            .filter { it.isEnabled && it.optionId == targetOptionId }
                            .map { it.id }
                        if (activeIds.isNotEmpty()) {
                            performLiveCapabilityWrite(
                                client = client,
                                capability = HostCapability.SIDECAR_AUTOMATIONS,
                                onUnsupported = {},
                                rollback = {},
                            ) { rpc ->
                                rpc.renewCloudTriggerCredentials(triggerIds = activeIds)
                            }
                        }
                    }
                    refreshAutomations(
                        client = client,
                        silent = true,
                        includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                    )
                    _state.update {
                        it.copy(
                            isAuthorizingCloudTriggers = false,
                            isAwaitingCloudTriggerOAuthReturn = false,
                            pendingCloudTriggerOAuthOptionId = null,
                            cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                            cloudTriggerAuthNoticeIsError = false,
                        )
                    }
                    return true
                }
            }

            _state.update {
                it.copy(
                    isAuthorizingCloudTriggers = false,
                    isAwaitingCloudTriggerOAuthReturn = false,
                    pendingCloudTriggerOAuthOptionId = null,
                    cloudTriggerAuthNotice = "Account connection was not completed.",
                    cloudTriggerAuthNoticeIsError = false,
                )
            }
            return false
        } catch (e: CancellationException) {
            _state.update { it.copy(isAuthorizingCloudTriggers = false) }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun renewCloudTriggerCredentials(
        client: AntigravityKmpRpcClient?,
        triggerIds: List<String> = emptyList(),
        includeAllOnlineLocalHosts: Boolean = true,
    ): CloudTriggerRenewCredentialsResult? {
        if (client == null || _state.value.isRenewingTriggerCredentials) return null
        _state.update {
            it.copy(
                isRenewingTriggerCredentials = true,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
        var writeFailed = false
        return try {
            val result = performLiveCapabilityWrite(
                client = client,
                capability = HostCapability.SIDECAR_AUTOMATIONS,
                onUnsupported = { msg ->
                    writeFailed = true
                    recordCapabilityError(msg)
                    _state.update {
                        it.copy(
                            cloudTriggerAuthNotice = "Failed to refresh credentials",
                            cloudTriggerAuthNoticeIsError = true,
                        )
                    }
                },
                rollback = { writeFailed = true },
            ) { rpc ->
                rpc.renewCloudTriggerCredentials(triggerIds = triggerIds)
            }
            if (!writeFailed && result != null) {
                refreshAutomations(
                    client = client,
                    silent = true,
                    includeAllOnlineLocalHosts = includeAllOnlineLocalHosts,
                )
                _state.update {
                    it.copy(
                        isRenewingTriggerCredentials = false,
                        cloudTriggerAuthNotice = "Refreshed credentials for all automations.",
                        cloudTriggerAuthNoticeIsError = false,
                    )
                }
            } else {
                _state.update { it.copy(isRenewingTriggerCredentials = false) }
            }
            result
        } catch (e: CancellationException) {
            _state.update { it.copy(isRenewingTriggerCredentials = false) }
            throw e
        }
    }

    public fun clearCloudTriggerAuthNotice() {
        _state.update {
            it.copy(
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
    }

    public fun resetCloudTriggerAuthState() {
        _state.update {
            it.copy(
                cloudTriggerAuthState = CloudTriggerAuthState(),
                isAuthorizingCloudTriggers = false,
                isAwaitingCloudTriggerOAuthReturn = false,
                pendingCloudTriggerOAuthOptionId = null,
                isRenewingTriggerCredentials = false,
                cloudTriggerAuthNotice = null,
                cloudTriggerAuthNoticeIsError = false,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun createProject(
        client: AntigravityKmpRpcClient?,
        draft: NewProjectDraft = _state.value.newProjectDraft,
    ): ProjectWorkspace {
        val isCloud = draft.runsOn == ProjectRuntimeTarget.CLOUD
        val slug = draft.resolvedProjectName()
        val effectiveRepo = if (isCloud && draft.source == dev.antigravity.shared.model.ProjectSourceKind.GITHUB_REPO) {
            draft.selectedRepo
        } else {
            null
        }
        val repoPath = effectiveRepo?.fullName ?: slug
        val pathDisplay = if (isCloud) "cloud://$repoPath" else draft.resolvedLocalPathDisplay(slug)
        val workspaceUri = if (isCloud) "cloud://$repoPath" else draft.resolvedLocalWorkspaceUri(slug)
        val branch = effectiveRepo?.defaultBranch ?: "main"
        val resolvedHostName = if (isCloud) {
            "Antigravity"
        } else {
            draft.targetHostName.trim().ifBlank { "Desktop" }
        }
        val resolvedInstanceUuid = if (isCloud) {
            null
        } else {
            draft.targetHostId?.trim()?.takeIf { it.isNotEmpty() }
        }

        val optimistic = ProjectWorkspace(
            id = slug,
            name = slug,
            pathDisplay = pathDisplay,
            workspaceUri = workspaceUri,
            runtime = draft.runsOn,
            hostName = resolvedHostName,
            activeBranch = branch,
            worktrees = listOf(branch),
            isExpandedInHome = true,
            rulesAndSkillsCount = 4,
            originInstanceUuid = resolvedInstanceUuid,
        )

        val previousProjects = _state.value.projects
        val previousSelectedId = _state.value.selectedProjectId
        val previousIsFallback = selectedProjectIsFallback
        selectedProjectIsFallback = false
        _state.update { prev ->
            val updated = if (prev.projects.any { it.id == optimistic.id }) {
                prev.projects.map { if (it.id == optimistic.id) optimistic else it }
            } else {
                prev.projects + optimistic
            }
            prev.copy(
                projects = updated,
                selectedProjectId = optimistic.id,
                lastCapabilityError = null,
            )
        }

        val remote = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.CONVERSATION_ANNOTATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = {
                selectedProjectIsFallback = previousIsFallback
                _state.update {
                    it.copy(
                        projects = previousProjects,
                        selectedProjectId = previousSelectedId,
                    )
                }
            },
        ) { rpc ->
            rpc.createProjectWorkspace(draft)
        }

        if (remote != null) {
            selectedProjectIsFallback = false
            _state.update { prev ->
                val updated = prev.projects.map { proj ->
                    if (proj.id == optimistic.id) remote else proj
                }
                prev.copy(projects = updated, selectedProjectId = remote.id)
            }
            return remote
        }
        return optimistic
    }

    private fun allVerificationDirectories(): Set<String> =
        VERIFICATION_SEED_DIRECTORIES + verificationCreatedDirectories

    @Throws(Throwable::class)
    public suspend fun fetchRemoteHomeDirectory(
        client: AntigravityKmpRpcClient?,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): String {
        if (isVerificationMode || client == null) return "/Users/dev"
        val home = client.fetchRemoteHomeDirectory(instanceUuidOverride = targetHostId)
        return home?.trim()?.takeIf { it.isNotEmpty() } ?: "/"
    }

    @Throws(Throwable::class)
    public suspend fun readRemoteDirectory(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): List<RemoteDirectoryEntry> {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if (isVerificationMode || client == null) {
            return allVerificationDirectories()
                .filter { candidate ->
                    candidate != normalized && RemoteFolderPathUtils.parentPath(candidate) == normalized
                }
                .map { candidate ->
                    RemoteDirectoryEntry(
                        uri = RemoteFolderPathUtils.pathToFileUri(candidate),
                        path = candidate,
                        name = RemoteFolderPathUtils.basename(candidate),
                        isDirectory = true,
                    )
                }
                .sortedWith(
                    compareBy<RemoteDirectoryEntry> { it.isHidden }
                        .thenBy { it.name.lowercase() },
                )
        }
        return client.readRemoteDirectory(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun resolveRemotePathStat(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): RemotePathStat {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        val uri = RemoteFolderPathUtils.pathToFileUri(normalized)
        if (isVerificationMode || client == null) {
            val exists = allVerificationDirectories().contains(normalized)
            return RemotePathStat(exists = exists, isDirectory = exists, normalizedUri = uri, path = normalized)
        }
        return client.resolveRemotePathStat(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun createRemoteDirectory(
        client: AntigravityKmpRpcClient?,
        path: String,
        targetHostId: String? = null,
        isVerificationMode: Boolean = false,
    ): String {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if (isVerificationMode || client == null) {
            var cursor: String? = normalized
            while (cursor != null) {
                verificationCreatedDirectories.add(cursor)
                cursor = RemoteFolderPathUtils.parentPath(cursor)
            }
            return normalized
        }
        return client.createRemoteDirectory(pathOrUri = normalized, instanceUuidOverride = targetHostId)
    }

    @Throws(Throwable::class)
    public suspend fun createAutomationFromPrompt(
        client: AntigravityKmpRpcClient?,
        prompt: String,
        projectSlug: String = "ledger-svc",
    ): AutomationItem? {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return null

        val optimistic = AutomationItem(
            id = "auto-${currentTimeMillis()}-${Random.nextInt(100, 999)}",
            title = trimmed.take(64),
            projectSlug = projectSlug,
            scheduleSummary = "$projectSlug · Scheduled · Pro",
            section = AutomationSectionKind.SCHEDULED,
            nextRunText = "Tomorrow, 09:00",
            lastRunText = "Just created",
            needsReview = false,
            isRunningNow = false,
            prompt = trimmed,
            isEnabled = true,
            isScheduleBuiltin = true,
        )

        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = listOf(optimistic) + prev.automations,
                lastCapabilityError = null,
            )
        }

        val remote = performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.createAutomation(prompt = trimmed, projectSlug = projectSlug)
        }

        if (remote != null) {
            _state.update { prev ->
                prev.copy(
                    automations = prev.automations.map { item ->
                        if (item.id == optimistic.id) remote else item
                    },
                )
            }
            return remote
        }
        return optimistic
    }

    @Throws(Throwable::class)
    public suspend fun runAutomationNow(
        client: AntigravityKmpRpcClient?,
        automationId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        item.copy(
                            isRunningNow = true,
                            lastRunText = "Running now...",
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.triggerAutomationNow(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
    }

    @Throws(Throwable::class)
    public suspend fun resumeAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        val restoredSection = if (item.isScheduleBuiltin) {
                            AutomationSectionKind.SCHEDULED
                        } else {
                            AutomationSectionKind.ALWAYS_ON
                        }
                        item.copy(
                            section = restoredSection,
                            isEnabled = true,
                            nextRunText = when {
                                restoredSection == AutomationSectionKind.ALWAYS_ON -> "Listening"
                                item.nextRunText.equals("Paused", ignoreCase = true) -> "Tomorrow, 08:00"
                                else -> item.nextRunText
                            },
                            lastRunText = "Resumed",
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.setAutomationPaused(
                automationId = automationId,
                paused = false,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun pauseAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        item.copy(
                            section = AutomationSectionKind.PAUSED,
                            isEnabled = false,
                            isRunningNow = false,
                            nextRunText = "Paused",
                            lastRunText = "Paused · just now",
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.setAutomationPaused(
                automationId = automationId,
                paused = true,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun restartAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        item.copy(
                            lastRunText = "Restarting...",
                            needsReview = false,
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.restartAutomation(
                automationId = automationId,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    public fun selectAutomation(automationId: String) {
        _state.update { it.copy(selectedAutomationId = automationId) }
    }

    @Throws(Throwable::class)
    public suspend fun updateAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        title: String,
        prompt: String,
        projectSlug: String,
        section: AutomationSectionKind,
        repeatsLabel: String,
        timeLabel: String,
        modelLabel: String,
        modelArg: String? = null,
        cronExpression: String = "",
    ) {
        val trimmedTitle = title.trim().ifEmpty { "Scheduled automation" }
        val trimmedPrompt = prompt.trim().ifEmpty { trimmedTitle }
        val summary = if (section == AutomationSectionKind.ALWAYS_ON) {
            "$projectSlug · Always On · $modelLabel"
        } else {
            "$projectSlug · $repeatsLabel at $timeLabel · $modelLabel"
        }
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        item.copy(
                            title = trimmedTitle,
                            prompt = trimmedPrompt,
                            projectSlug = projectSlug,
                            section = section,
                            scheduleSummary = summary,
                            repeatsLabel = "$repeatsLabel · $timeLabel",
                            timeLabel = timeLabel,
                            modelLabel = modelLabel,
                            isScheduleBuiltin = section != AutomationSectionKind.ALWAYS_ON,
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.updateAutomation(
                automationId = automationId,
                displayName = trimmedTitle,
                prompt = trimmedPrompt,
                cronExpression = cronExpression,
                projectSlug = projectSlug,
                paused = section == AutomationSectionKind.PAUSED,
                modelArg = modelArg,
                instanceUuidOverride = targetOrigin,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun deleteAutomation(
        client: AntigravityKmpRpcClient?,
        automationId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            val remaining = prev.automations.filterNot { it.id == automationId }
            prev.copy(
                automations = remaining,
                selectedAutomationId = if (prev.selectedAutomationId == automationId) {
                    remaining.firstOrNull()?.id.orEmpty()
                } else {
                    prev.selectedAutomationId
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.deleteAutomation(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
    }

    @Throws(Throwable::class)
    public suspend fun retryAutomationRun(
        client: AntigravityKmpRpcClient?,
        automationId: String,
        runId: String,
    ) {
        val previous = _state.value.automations
        _state.update { prev ->
            prev.copy(
                automations = prev.automations.map { item ->
                    if (item.id == automationId) {
                        item.copy(
                            isRunningNow = true,
                            lastRunText = "Retrying now...",
                            recentRuns = item.recentRuns.map { run ->
                                if (run.id == runId) {
                                    run.copy(
                                        status = dev.antigravity.shared.model.AutomationRunStatus.RUNNING,
                                        timestampLabel = "Running · just now",
                                        canRetry = false,
                                    )
                                } else {
                                    run
                                }
                            },
                        )
                    } else {
                        item
                    }
                },
                lastCapabilityError = null,
            )
        }
        val targetOrigin = previous.firstOrNull { it.id == automationId }?.originInstanceUuid
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.SIDECAR_AUTOMATIONS,
            onUnsupported = ::recordCapabilityError,
            rollback = { _state.update { it.copy(automations = previous) } },
        ) { rpc ->
            rpc.triggerAutomationNow(automationId = automationId, instanceUuidOverride = targetOrigin)
        }
    }

    public fun toggleContextCandidate(candidateId: String) {
        _state.update { prev ->
            prev.copy(
                contextCandidates = prev.contextCandidates.map { candidate ->
                    if (candidate.id == candidateId) {
                        candidate.copy(isSelected = !candidate.isSelected)
                    } else {
                        candidate
                    }
                },
            )
        }
    }

    public fun applySelectedContextToComposer() {
        _state.update { prev ->
            val selectedChips = prev.contextCandidates
                .filter { it.isSelected }
                .map { candidate ->
                    ComposerAttachmentChip(
                        id = "chip-${candidate.id}",
                        kind = candidate.attachmentKind,
                        label = candidate.chipLabel,
                        targetUri = candidate.title,
                    )
                }
            val merged = linkedMapOf<String, ComposerAttachmentChip>()
            for (chip in prev.attachedComposerChips) {
                merged[chip.label] = chip
            }
            for (chip in selectedChips) {
                merged.putIfAbsentCompat(chip.label, chip)
            }
            prev.copy(attachedComposerChips = merged.values.toList())
        }
    }

    public fun addComposerChip(chip: ComposerAttachmentChip) {
        _state.update { prev ->
            if (prev.attachedComposerChips.any { it.id == chip.id || (it.targetUri != null && it.targetUri == chip.targetUri && it.label == chip.label) }) {
                prev
            } else {
                prev.copy(attachedComposerChips = prev.attachedComposerChips + chip)
            }
        }
    }

    public fun removeComposerChip(chipId: String) {
        _state.update { prev ->
            prev.copy(
                attachedComposerChips = prev.attachedComposerChips.filterNot { it.id == chipId },
            )
        }
    }

    public fun clearComposerChips() {
        _state.update { it.copy(attachedComposerChips = emptyList()) }
    }

    public fun setComposerChips(chips: List<ComposerAttachmentChip>) {
        _state.update { it.copy(attachedComposerChips = chips) }
    }

    public fun clearCapabilityError() {
        _state.update { it.copy(lastCapabilityError = null) }
    }

    private fun recordCapabilityError(message: String) {
        _state.update { it.copy(lastCapabilityError = message) }
        onCapabilityError(message)
    }

    private fun MutableMap<String, ComposerAttachmentChip>.putIfAbsentCompat(
        key: String,
        value: ComposerAttachmentChip,
    ) {
        if (!containsKey(key)) put(key, value)
    }
}
