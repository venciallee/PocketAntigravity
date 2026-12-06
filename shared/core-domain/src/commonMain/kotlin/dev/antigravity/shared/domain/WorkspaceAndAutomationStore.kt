package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentDisplayOptions
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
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
            val remote = client.listAutomations(includeAllOnlineLocalHosts = includeAllOnlineLocalHosts)
            _state.update { prev ->
                prev.copy(
                    automations = remote,
                    selectedAutomationId = prev.selectedAutomationId.takeIf { id ->
                        remote.any { it.id == id }
                    } ?: remote.firstOrNull()?.id.orEmpty(),
                    isLoadingAutomations = false,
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
    ) {
        val trimmedTitle = title.trim().ifEmpty { "Scheduled automation" }
        val trimmedPrompt = prompt.trim().ifEmpty { trimmedTitle }
        val summary = if (section == AutomationSectionKind.ALWAYS_ON) {
            "$projectSlug · On PR opened · $modelLabel"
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
                projectSlug = projectSlug,
                paused = section == AutomationSectionKind.PAUSED,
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
