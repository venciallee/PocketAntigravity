package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.WaitingInteractionPreviewFormatter
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.Throws

public data class SummaryStatusTransition(
    public val previous: CascadeSummary?,
    public val updated: CascadeSummary,
)

public data class ConversationSyncState(
    public val workspaces: List<WorkspaceInfo> = emptyList(),
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val summaries: List<CascadeSummary> = emptyList(),
    public val isRefreshing: Boolean = false,
    public val isStreamHealthy: Boolean = false,
    public val isUsingShortPollingFallback: Boolean = false,
    public val lastSyncedAtEpochMs: Long = 0L,
    public val errorText: String? = null,
    public val hydratingCascadeIds: Set<String> = emptySet(),
    public val settledEmptyTitleCascadeIds: Set<String> = emptySet(),
    public val cachedStepCascadeIds: Set<String> = emptySet(),
    public val hasIncompleteSummarySync: Boolean = false,
)

/**
 * Shared KMP conversation & workspace synchronization store (`StateFlow<ConversationSyncState>`).
 *
 * Implements per-host sharded offline caching (`HostProjectionShard`) so refreshing an online
 * host never overwrites or discards cached conversations belonging to an offline peer host,
 * plus live 5-byte Connect-RPC `JetboxSubscribeToSummaries` stream updates.
 */
public class ConversationSyncStore(
    private val scope: CoroutineScope,
    private val projectionStorage: ProjectionStoragePort,
    private val onSummaryTransitions: ((transitions: List<SummaryStatusTransition>, isInitialSync: Boolean) -> Unit)? = null,
) {
    private data class RefreshConcurrencyTracker(
        val activeCount: Int = 0,
        val latestGeneration: Long = 0L,
    )

    private val _state = MutableStateFlow(ConversationSyncState())
    public val state: StateFlow<ConversationSyncState> = _state.asStateFlow()

    private data class PendingPinOverride(
        val isPinned: Boolean,
        val expiresAtEpochMs: Long,
    )

    private data class PendingUnreadOverride(
        val isUnread: Boolean,
        val expiresAtEpochMs: Long,
    )

    private var summaryStreamJob: Job? = null
    internal var summaryStreamRetryDelaysMs: LongArray = longArrayOf(1_500L, 5_000L)
    internal var summaryStreamDegradedRetryDelayMs: Long = ConnectionPowerPolicy.STREAM_SHORT_POLL_DEGRADED_RETRY_MS
    private val refreshTracker = MutableStateFlow(RefreshConcurrencyTracker())
    private val protectedSummaryExpiryMs = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val pendingPinOverrides = MutableStateFlow<Map<String, PendingPinOverride>>(emptyMap())
    private val pendingUnreadOverrides = MutableStateFlow<Map<String, PendingUnreadOverride>>(emptyMap())
    private val activeViewedCascadeId = MutableStateFlow("")
    private val observedCloudCascadeIds = MutableStateFlow<Set<String>>(emptySet())
    private val childWaitingByParentId =
        MutableStateFlow<Map<String, Map<String, JsonStepAndSummaryDecoder.ChildWaitingSummaryUpdate>>>(emptyMap())
    private val stepConfirmedWaitingCascadeIds = MutableStateFlow<Set<String>>(emptySet())

    public fun clearStepConfirmedWaiting(cascadeId: String) {
        if (cascadeId.isBlank()) return
        stepConfirmedWaitingCascadeIds.update { prev ->
            if (cascadeId !in prev) prev else prev - cascadeId
        }
    }

    internal fun recordObservedCloudIds(summaries: Iterable<CascadeSummary>) {
        val discovered = HashSet<String>()
        for (s in summaries) {
            if (s.isCloud && s.cascadeId.isNotBlank()) {
                discovered.add(s.cascadeId)
                discovered.add(AntigravityCloudDetector.bareCascadeIdentifier(s.cascadeId))
            }
        }
        if (discovered.isNotEmpty()) {
            observedCloudCascadeIds.update { prev ->
                if (prev.containsAll(discovered)) prev else prev + discovered
            }
        }
    }

    public fun isKnownCloudCascadeId(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return false
        val bare = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        val known = observedCloudCascadeIds.value
        return cascadeId in known || bare in known
    }

    public fun setActiveViewedCascadeId(cascadeId: String) {
        activeViewedCascadeId.value = cascadeId.trim()
    }

    public fun protectSummaryTemporarily(cascadeId: String, ttlMs: Long = 120_000L) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        protectedSummaryExpiryMs.update { prev ->
            val current = prev[cascadeId] ?: 0L
            if (current >= expiry) prev else prev + (cascadeId to expiry)
        }
    }

    @Throws(Throwable::class)
    public suspend fun hydrateFromCache() {
        val shards = projectionStorage.loadAllHostShards()
        if (shards.isEmpty()) return
        val rawProjects = shards.flatMap { it.projects }.distinctBy { it.id }
        val cachedCloudProjects = rawProjects.filter { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
        val knownCloudProjectIds = buildSet {
            for (cp in cachedCloudProjects) {
                if (cp.id.isNotBlank()) add(cp.id.lowercase())
                cp.cloudProjectId?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
            }
        }
        val rawSummaries = shards.flatMap { shard ->
            shard.summaries
                .filterNot(::isUnsentEmptyLocalDraftSummary)
                .map { summary ->
                    val healed = if (!shard.isCloud) {
                        healCachedLocalShardSummary(summary, knownCloudProjectIds)
                    } else {
                        summary
                    }
                    demoteTransientCachedStatus(healed)
                }
        }
            .distinctBy { it.cascadeId }
            .sortedWith(compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId })
        val cachedWorkspaces = rawProjects
            .filter { it.runtime != ProjectRuntimeTarget.CLOUD && !it.isNoProject && it.workspaceUri.isNotBlank() }
            .map { p ->
                WorkspaceInfo(
                    workspaceUri = p.workspaceUri,
                    displayName = p.name,
                    activeBranch = p.activeBranch,
                    worktrees = p.worktrees,
                    isCloud = false,
                    localProjectId = p.localProjectId,
                    originInstanceUuid = p.originInstanceUuid,
                    originHostName = p.hostName,
                )
            }
        val defaultHostName = shards.firstOrNull { !it.isCloud && it.hostname.isNotBlank() }?.hostname ?: "Desktop"
        val defaultInstanceUuid = shards.firstOrNull { !it.isCloud && !it.instanceId.isNullOrBlank() }?.instanceId
        val (reconciledProjects, normalizedSummaries) = reconcileProjects(
            workspaces = cachedWorkspaces,
            summaries = rawSummaries,
            cloudProjects = cachedCloudProjects,
            defaultHostName = defaultHostName,
            defaultInstanceUuid = defaultInstanceUuid,
        )
        recordObservedCloudIds(normalizedSummaries)
        _state.update { prev ->
            if (prev.summaries.isNotEmpty()) prev
            else prev.copy(
                workspaces = cachedWorkspaces,
                summaries = normalizedSummaries,
                projects = reconciledProjects,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun applyHandshake(
        host: RemoteHostInstance,
        handshake: BackendHandshakeResult,
    ) {
        val hasExplicitAuthoritative = handshake.authoritativeSummaryInstanceUuids != null
        val authoritativeUuids = handshake.effectiveAuthoritativeSummaryInstanceUuids().toSet()
        val refreshedSummaryKeys = computeRefreshedHostKeys(
            host = host,
            availableInstances = handshake.availableRelayInstances.map { it.uuid to it.status.isReachable },
            hasCloudData = handshake.effectiveCloudSummariesSucceeded(),
            hostOnline = handshake.isSelectedHostOnline,
            succeededInstanceUuids = authoritativeUuids,
            initialSyncCompleted = handshake.initialSyncCompleted,
            hasLocalIncomingData = if (hasExplicitAuthoritative) {
                false
            } else {
                handshake.workspaces.any { !it.isCloud } || handshake.summaries.any { !it.isCloud }
            },
        )
        val hasExplicitAuthoritativeWorkspace = handshake.authoritativeWorkspaceInstanceUuids != null
        val authoritativeWorkspaceUuids = handshake.effectiveAuthoritativeWorkspaceInstanceUuids().toSet()
        val refreshedWorkspaceKeys = computeRefreshedHostKeys(
            host = host,
            availableInstances = handshake.availableRelayInstances.map { it.uuid to it.status.isReachable },
            hasCloudData = handshake.effectiveCloudSummariesSucceeded() || handshake.cloudProjects.isNotEmpty(),
            hostOnline = handshake.isSelectedHostOnline,
            succeededInstanceUuids = authoritativeWorkspaceUuids,
            initialSyncCompleted = handshake.initialSyncCompleted,
            hasLocalIncomingData = if (hasExplicitAuthoritativeWorkspace) {
                false
            } else {
                handshake.workspaces.any { !it.isCloud } || handshake.summaries.any { !it.isCloud }
            },
        )
        mergeAndPersist(
            host = host,
            incomingWorkspaces = handshake.workspaces,
            incomingSummaries = handshake.summaries,
            incomingCloudProjects = handshake.cloudProjects,
            refreshedSummaryHostKeys = refreshedSummaryKeys,
            refreshedWorkspaceHostKeys = refreshedWorkspaceKeys,
            preserveOlderCloudTailBeforeMs = if (handshake.hasMoreCloudPages) {
                handshake.summaries.filter { it.isCloud }.minOfOrNull { it.updatedAtEpochMs }
            } else {
                null
            },
            isInitialSync = true,
        )
        val missingReachableSummaryHosts = host.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            (!handshake.initialSyncCompleted ||
                handshake.availableRelayInstances.any { it.status.isReachable && it.uuid !in authoritativeUuids })
        _state.update { it.copy(hasIncompleteSummarySync = missingReachableSummaryHosts) }
    }

    @Throws(Throwable::class)
    public suspend fun refreshWorkspacesAndSummaries(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        skipRelayListRefresh: Boolean = false,
    ): FederatedWorkspaceSyncResult {
        val started = refreshTracker.updateAndGet { cur ->
            cur.copy(activeCount = cur.activeCount + 1, latestGeneration = cur.latestGeneration + 1L)
        }
        val myGeneration = started.latestGeneration
        _state.update { it.copy(isRefreshing = true, errorText = null) }
        return try {
            val isRelay = host.channel == RemoteConnectionChannel.CLOUD_RELAY
            val targetUuid = if (isRelay && hostScope is AgentsHostFilterScope.LocalHost) hostScope.id else null
            val includeLocal = !isRelay || hostScope !is AgentsHostFilterScope.AntigravityCloud
            val includeCloud = !isRelay || hostScope !is AgentsHostFilterScope.LocalHost

            val result = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = skipRelayListRefresh,
                targetInstanceUuid = targetUuid,
                includeLocal = includeLocal,
                includeCloud = includeCloud,
            )

            val authoritativeUuids = result.effectiveAuthoritativeSummaryInstanceUuids()
            val authoritativeWorkspaceUuids = result.effectiveAuthoritativeWorkspaceInstanceUuids()
            val authoritativeUuidSet = authoritativeUuids.toSet()
            val refreshedSummaryKeys = mutableSetOf<String>()
            val refreshedWorkspaceKeys = mutableSetOf<String>()
            if (isRelay) {
                for (uuid in authoritativeUuids) refreshedSummaryKeys.add("host:$uuid")
                for (uuid in authoritativeWorkspaceUuids) refreshedWorkspaceKeys.add("host:$uuid")
                if (includeCloud && result.cloudSucceeded) {
                    refreshedSummaryKeys.add("cloud")
                    refreshedWorkspaceKeys.add("cloud")
                } else if (includeCloud && result.cloudProjects.isNotEmpty()) {
                    refreshedWorkspaceKeys.add("cloud")
                }
            } else {
                val directKey = HostProjectionKey.compute(
                    isCloud = false,
                    instanceId = host.instanceId,
                    hostname = host.hostname,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                if (authoritativeUuids.isNotEmpty()) {
                    refreshedSummaryKeys.add(directKey)
                }
                if (authoritativeWorkspaceUuids.isNotEmpty()) {
                    refreshedWorkspaceKeys.add(directKey)
                }
                if (result.summaries.any { it.isCloud }) {
                    refreshedSummaryKeys.add("cloud")
                    refreshedWorkspaceKeys.add("cloud")
                }
            }

            val hasMoreCloudPages = isRelay && includeCloud && result.cloudSucceeded &&
                (result.hasMoreCloudPages || client.hasPendingCloudConversationsPage())
            val preserveOlderCloudTailBeforeMs = if (hasMoreCloudPages) {
                result.summaries.filter { it.isCloud }.minOfOrNull { it.updatedAtEpochMs }
            } else {
                null
            }

            mergeAndPersist(
                host = host,
                incomingWorkspaces = result.workspaces,
                incomingSummaries = result.summaries,
                incomingCloudProjects = result.cloudProjects,
                refreshedSummaryHostKeys = refreshedSummaryKeys,
                refreshedWorkspaceHostKeys = refreshedWorkspaceKeys,
                preserveOlderCloudTailBeforeMs = preserveOlderCloudTailBeforeMs,
            )
            val missingTargetedSummaryHost = isRelay && includeLocal && when {
                targetUuid != null -> {
                    val targetReachable = result.availableRelayInstances.any { it.uuid == targetUuid && it.status.isReachable } ||
                        targetUuid in result.succeededInstanceUuids
                    targetReachable && targetUuid !in authoritativeUuidSet
                }
                else -> {
                    result.succeededInstanceUuids.any { it !in authoritativeUuidSet } ||
                        result.availableRelayInstances.any { it.status.isReachable && it.uuid !in authoritativeUuidSet }
                }
            }
            val cloudExpected = !includeLocal ||
                result.cloudProjects.isNotEmpty() ||
                _state.value.summaries.any { it.isCloud }
            val missingCloudSummary = isRelay && includeCloud && cloudExpected && !result.cloudSucceeded && !result.cloudWarmingUp
            val incompleteSync = missingTargetedSummaryHost || missingCloudSummary
            if (hasMoreCloudPages) {
                scope.launch {
                    try {
                        backfillRemainingCloudPagesIfNeeded(client, host)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort background Cloud page backfill
                    }
                }
            }
            val cloudSyncError = if (isRelay && includeCloud && !result.cloudSucceeded && !result.cloudWarmingUp && (!includeLocal || result.succeededInstanceUuids.isEmpty())) {
                "Antigravity Cloud state sync failed after retrying. Pull to refresh to retry."
            } else {
                null
            }
            val finished = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            val isLatest = finished.latestGeneration == myGeneration
            _state.update { cur ->
                cur.copy(
                    isRefreshing = finished.activeCount > 0,
                    errorText = if (isLatest) cloudSyncError else cur.errorText,
                    lastSyncedAtEpochMs = if (!incompleteSync) currentTimeMillis() else cur.lastSyncedAtEpochMs,
                    hasIncompleteSummarySync = if (isLatest) incompleteSync else cur.hasIncompleteSummarySync,
                )
            }
            result
        } catch (e: CancellationException) {
            val cancelled = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            _state.update { it.copy(isRefreshing = cancelled.activeCount > 0) }
            throw e
        } catch (e: Throwable) {
            val failed = refreshTracker.updateAndGet { cur ->
                cur.copy(activeCount = (cur.activeCount - 1).coerceAtLeast(0))
            }
            val isLatest = failed.latestGeneration == myGeneration
            _state.update { cur ->
                cur.copy(
                    isRefreshing = failed.activeCount > 0,
                    errorText = if (isLatest) (e.message ?: "Sync failed") else cur.errorText,
                )
            }
            throw e
        }
    }

    /**
     * Non-blocking background pagination (`boq-jetski` `backfillWalk`) that merges older pages of
     * Direct OnePlatform Cloud conversations without delaying handshake or first paint.
     */
    @Throws(Throwable::class)
    public suspend fun backfillRemainingCloudPagesIfNeeded(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
    ) {
        if (host.channel != RemoteConnectionChannel.CLOUD_RELAY) return
        for (page in 0 until 2) {
            if (!client.hasPendingCloudConversationsPage()) break
            val extra = client.fetchNextCloudConversationsPageIfAvailable(pageSize = 100)
            if (extra.isEmpty()) break
            mergeAndPersist(
                host = host,
                incomingWorkspaces = emptyList(),
                incomingSummaries = extra,
                incomingCloudProjects = emptyList(),
                refreshedSummaryHostKeys = emptySet(),
            )
            val snapshot = _state.value
            persistShards(
                host = host,
                summaries = snapshot.summaries,
                projects = snapshot.projects,
                refreshedHostKeys = setOf("cloud"),
            )
        }
    }

    public fun startSummarySubscriptionStream(
        client: AntigravityKmpRpcClient,
        host: RemoteHostInstance,
        relayTargets: List<Pair<String, String>> = emptyList(),
        onStreamActivity: (() -> Unit)? = null,
        onStreamError: ((Throwable) -> Unit)? = null,
        onShortPollingFallbackChanged: ((Boolean) -> Unit)? = null,
    ) {
        stopSummarySubscriptionStream()
        val isRelay = host.channel == RemoteConnectionChannel.CLOUD_RELAY
        val cleanEofDelayMs = if (isRelay) 5_000L else 2_000L
        val effectiveTargets: List<Pair<String?, String>> = if (isRelay && relayTargets.isNotEmpty()) {
            relayTargets.distinctBy { it.first }.take(2).map { (uuid, name) ->
                uuid.takeIf { it.isNotBlank() } to name.ifBlank { host.hostname }
            }
        } else {
            listOf((if (isRelay) host.instanceId.takeIf { it.isNotBlank() && it != "unpaired" } else null) to host.hostname)
        }
        val healthMutex = Mutex()
        val healthyTargetKeys = mutableSetOf<String>()
        val degradedTargetKeys = mutableSetOf<String>()

        summaryStreamJob = scope.launch {
            try {
                coroutineScope {
                    for ((targetUuid, targetHostName) in effectiveTargets) {
                        val targetKey = targetUuid ?: "direct"
                        val isPrimaryTarget = targetUuid == null || targetUuid == host.instanceId
                        launch {
                            var consecutiveErrors = 0
                            var wasDegraded = false
                            while (isActive) {
                                var receivedFrame = false
                                try {
                                    client.subscribeEnvelopeStream(
                                        method = "JetboxSubscribeToSummaries",
                                        instanceUuidOverride = targetUuid,
                                        allowCrossHostFailover = false,
                                    ).collect { jsonObj ->
                                        receivedFrame = true
                                        consecutiveErrors = 0
                                        onStreamActivity?.invoke()
                                        val (anyHealthy, anyDegraded, exitedFallback) = healthMutex.withLock {
                                            healthyTargetKeys.add(targetKey)
                                            val removed = degradedTargetKeys.remove(targetKey)
                                            Triple(
                                                healthyTargetKeys.isNotEmpty(),
                                                degradedTargetKeys.isNotEmpty() && healthyTargetKeys.isEmpty(),
                                                removed && wasDegraded,
                                            )
                                        }
                                        if (exitedFallback) {
                                            wasDegraded = false
                                            if (isPrimaryTarget) {
                                                onShortPollingFallbackChanged?.invoke(false)
                                            }
                                        }
                                        val event = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
                                            obj = jsonObj,
                                            originInstanceUuid = targetUuid ?: host.instanceId,
                                            originHostName = targetHostName,
                                        )
                                        if (event.summaries.isNotEmpty() ||
                                            event.removedCascadeIds.isNotEmpty() ||
                                            event.childWaitingUpdates.isNotEmpty()
                                        ) {
                                            applyStreamEvent(event)
                                            _state.update { prev ->
                                                prev.copy(
                                                    isStreamHealthy = anyHealthy,
                                                    isUsingShortPollingFallback = anyDegraded,
                                                )
                                            }
                                        } else {
                                            _state.update { prev ->
                                                prev.copy(
                                                    isStreamHealthy = anyHealthy,
                                                    isUsingShortPollingFallback = anyDegraded,
                                                )
                                            }
                                        }
                                    }
                                    if (!isActive) break
                                    if (!receivedFrame) {
                                        val (anyHealthy, anyDegraded) = healthMutex.withLock {
                                            healthyTargetKeys.remove(targetKey)
                                            healthyTargetKeys.isNotEmpty() to (degradedTargetKeys.isNotEmpty() && healthyTargetKeys.isEmpty())
                                        }
                                        _state.update { prev ->
                                            prev.copy(
                                                isStreamHealthy = anyHealthy,
                                                isUsingShortPollingFallback = anyDegraded,
                                            )
                                        }
                                    }
                                    delay(cleanEofDelayMs)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    val isDefiniteFatal = (e is AntigravityRpcError.Unauthorized) ||
                                        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                                    consecutiveErrors += 1
                                    val enterShortPollingFallback = !isDefiniteFatal &&
                                        consecutiveErrors >= ConnectionPowerPolicy.STREAM_SHORT_POLL_DEGRADATION_THRESHOLD
                                    val (anyHealthy, anyDegraded, enteredNow) = healthMutex.withLock {
                                        healthyTargetKeys.remove(targetKey)
                                        var newlyDegraded = false
                                        if (enterShortPollingFallback) {
                                            degradedTargetKeys.add(targetKey)
                                            if (!wasDegraded) {
                                                wasDegraded = true
                                                newlyDegraded = true
                                            }
                                        }
                                        Triple(
                                            healthyTargetKeys.isNotEmpty(),
                                            degradedTargetKeys.isNotEmpty() && healthyTargetKeys.isEmpty(),
                                            newlyDegraded,
                                        )
                                    }
                                    _state.update { prev ->
                                        prev.copy(
                                            isStreamHealthy = anyHealthy,
                                            isUsingShortPollingFallback = anyDegraded,
                                        )
                                    }
                                    if (enteredNow && isPrimaryTarget) {
                                        onShortPollingFallbackChanged?.invoke(true)
                                    }
                                    if (isPrimaryTarget && (isDefiniteFatal || !enterShortPollingFallback)) {
                                        onStreamError?.invoke(e)
                                    }
                                    if (!isActive) break
                                    val backoffMs = if (enterShortPollingFallback) {
                                        summaryStreamDegradedRetryDelayMs
                                    } else {
                                        val idx = (consecutiveErrors - 1).coerceIn(
                                            0,
                                            summaryStreamRetryDelaysMs.lastIndex.coerceAtLeast(0),
                                        )
                                        summaryStreamRetryDelaysMs.getOrElse(idx) { 5_000L }
                                    }
                                    delay(backoffMs)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _state.update { prev ->
                    prev.copy(
                        isStreamHealthy = false,
                        isUsingShortPollingFallback = false,
                    )
                }
            }
        }
    }

    public fun hasActiveSummaryStream(): Boolean = summaryStreamJob?.isActive == true

    public fun stopSummarySubscriptionStream() {
        summaryStreamJob?.cancel()
        summaryStreamJob = null
        _state.update { it.copy(isStreamHealthy = false, isUsingShortPollingFallback = false) }
    }

    private fun projectSummaryWithTrackedChildWaitings(
        summary: CascadeSummary,
        childIndex: Map<String, Map<String, JsonStepAndSummaryDecoder.ChildWaitingSummaryUpdate>>,
    ): CascadeSummary {
        val activeChildren = childIndex.entries
            .filter { (parentKey, _) ->
                parentKey == summary.cascadeId ||
                    AntigravityCloudDetector.matchesCascadeIdentifier(parentKey, summary.cascadeId)
            }
            .flatMap { it.value.values }
            .filter { !it.isTerminalOrCleared && it.waitingSteps.isNotEmpty() }
            .distinctBy { it.childCascadeId }

        val mainOnlyWaiting = summary.pendingWaitingSteps.filterNot { it.isSubagentWaitingStep }
        if (activeChildren.isEmpty()) {
            // If previously waiting solely because of a child subagent, clear back to IDLE/DONE
            if (summary.blockedSubagentCount > 0 && mainOnlyWaiting.isEmpty() && summary.status == CortexStepStatus.WAITING) {
                return summary.copy(
                    status = CortexStepStatus.DONE,
                    pendingWaitingSteps = emptyList(),
                    blockedSubagentCount = 0,
                    pendingInteractionTitle = null,
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = CortexStepStatus.DONE,
                        stepCount = summary.stepCount,
                        isUnread = summary.isUnread,
                    ),
                )
            }
            if (summary.blockedSubagentCount > 0 && summary.pendingWaitingSteps.any { it.isSubagentWaitingStep }) {
                return summary.copy(
                    pendingWaitingSteps = mainOnlyWaiting,
                    blockedSubagentCount = 0,
                )
            }
            return summary
        }

        val mergedByKey = linkedMapOf<String, CascadeStep>()
        for (ws in mainOnlyWaiting) {
            mergedByKey[ws.waitingInteractionKey] = ws
        }
        for (child in activeChildren) {
            for (ws in child.waitingSteps) {
                val normalized = if (ws.cascadeId != summary.cascadeId) ws.copy(cascadeId = summary.cascadeId) else ws
                mergedByKey[normalized.waitingInteractionKey] = normalized
            }
        }
        val mergedWaiting = mergedByKey.values.toList()
        val nextStatus = if (summary.status != CortexStepStatus.ERROR &&
            summary.status != CortexStepStatus.CANCELLED &&
            summary.status != CortexStepStatus.BLOCKED
        ) {
            CortexStepStatus.WAITING
        } else {
            summary.status
        }
        val preview = mergedWaiting.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
            ?: summary.pendingInteractionTitle
        return summary.copy(
            status = nextStatus,
            isUnread = true,
            pendingInteractionTitle = preview,
            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = nextStatus,
                stepCount = summary.stepCount,
                isUnread = true,
            ),
            pendingWaitingSteps = mergedWaiting,
            blockedSubagentCount = activeChildren.size,
        )
    }

    public fun clearResolvedWaitingStep(
        cascadeId: String,
        waitingInteractionKey: String,
        targetCascadeId: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val nextIndex = childWaitingByParentId.updateAndGet { prev ->
            val updated = prev.toMutableMap()
            for ((parentKey, children) in prev) {
                val nextChildren = children.mapValues { (_, child) ->
                    val remaining = child.waitingSteps.filterNot {
                        it.waitingInteractionKey == waitingInteractionKey ||
                            (!targetCascadeId.isNullOrBlank() && child.childCascadeId == targetCascadeId && child.waitingSteps.size <= 1)
                    }
                    if (remaining.size == child.waitingSteps.size) child
                    else child.copy(waitingSteps = remaining, isTerminalOrCleared = remaining.isEmpty())
                }.filterValues { !it.isTerminalOrCleared && it.waitingSteps.isNotEmpty() }
                if (nextChildren.isEmpty()) updated.remove(parentKey) else updated[parentKey] = nextChildren
            }
            updated
        }
        _state.update { prev ->
            var changed = false
            val updatedSummaries = prev.summaries.map { summary ->
                if (summary.cascadeId != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                    summary
                } else {
                    val remaining = summary.pendingWaitingSteps.filterNot { it.waitingInteractionKey == waitingInteractionKey }
                    val remainingSubagentCount = remaining.count { it.isSubagentWaitingStep }
                    val nextStatus = if (remaining.isEmpty() && summary.status == CortexStepStatus.WAITING) {
                        CortexStepStatus.DONE
                    } else {
                        summary.status
                    }
                    val nextPreview = remaining.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                    val candidate = summary.copy(
                        status = nextStatus,
                        pendingWaitingSteps = remaining,
                        blockedSubagentCount = remainingSubagentCount,
                        pendingInteractionTitle = if (remaining.isEmpty()) null else nextPreview,
                        statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = nextStatus,
                            stepCount = summary.stepCount,
                            isUnread = summary.isUnread,
                        ),
                    )
                    val projected = projectSummaryWithTrackedChildWaitings(candidate, nextIndex)
                    if (projected != summary) changed = true
                    projected
                }
            }
            if (changed) prev.copy(summaries = updatedSummaries) else prev
        }
    }

    public fun applyStreamEvent(event: JsonStepAndSummaryDecoder.JetboxDecodedEvent) {
        recordObservedCloudIds(event.summaries)
        val affectedParents = linkedSetOf<String>()
        val updatedChildIndex = if (event.childWaitingUpdates.isNotEmpty() || event.removedCascadeIds.isNotEmpty()) {
            childWaitingByParentId.updateAndGet { prev ->
                val mutable = prev.mapValues { (_, v) -> v.toMutableMap() }.toMutableMap()
                for (removedId in event.removedCascadeIds) {
                    val iter = mutable.entries.iterator()
                    while (iter.hasNext()) {
                        val (parentKey, children) = iter.next()
                        if (children.remove(removedId) != null) {
                            affectedParents.add(parentKey)
                            if (children.isEmpty()) iter.remove()
                        }
                    }
                }
                for (child in event.childWaitingUpdates) {
                    val parentKeys = buildList {
                        add(child.parentCascadeId)
                        child.rootCascadeId?.takeIf { it.isNotBlank() && it != child.parentCascadeId }?.let { add(it) }
                    }
                    for (parentKey in parentKeys) {
                        affectedParents.add(parentKey)
                        if (child.isTerminalOrCleared || child.waitingSteps.isEmpty()) {
                            mutable[parentKey]?.remove(child.childCascadeId)
                            if (mutable[parentKey]?.isEmpty() == true) mutable.remove(parentKey)
                        } else {
                            mutable.getOrPut(parentKey) { linkedMapOf() }[child.childCascadeId] = child
                        }
                    }
                }
                mutable.mapValues { (_, v) -> v.toMap() }
            }
        } else {
            childWaitingByParentId.value
        }

        var committedTransitions: List<SummaryStatusTransition> = emptyList()
        _state.update { prev ->
            val byId = prev.summaries.associateBy { it.cascadeId }.toMutableMap()
            val nextHydrating = prev.hydratingCascadeIds.toMutableSet()
            val nextSettled = prev.settledEmptyTitleCascadeIds.toMutableSet()
            val transitions = mutableListOf<SummaryStatusTransition>()
            val processedParentIds = hashSetOf<String>()
            for (removedId in event.removedCascadeIds) {
                byId.remove(removedId)
                nextHydrating.remove(removedId)
                nextSettled.remove(removedId)
            }
            for (incoming in event.summaries) {
                val matchedKey = if (incoming.cascadeId in byId) {
                    incoming.cascadeId
                } else {
                    byId.keys.firstOrNull { AntigravityCloudDetector.matchesCascadeIdentifier(it, incoming.cascadeId) }
                }
                val existing = matchedKey?.let { byId[it] }
                val preferredCid = if (matchedKey != null) {
                    AntigravityCloudDetector.preferCanonicalCascadeId(matchedKey, incoming.cascadeId)
                } else {
                    incoming.cascadeId
                }
                if (matchedKey != null && matchedKey != preferredCid) {
                    byId.remove(matchedKey)
                }
                val mergedRaw = mergeIncomingSummary(
                    existing = existing,
                    incoming = if (incoming.cascadeId == preferredCid) incoming else incoming.copy(cascadeId = preferredCid),
                )
                val normalizedRaw = normalizeStreamSummaryAgainstProjects(mergedRaw, prev.projects)
                val mergedItem = projectSummaryWithTrackedChildWaitings(normalizedRaw, updatedChildIndex)
                byId[preferredCid] = mergedItem
                processedParentIds.add(preferredCid)
                val waitingKeysChanged = existing != null &&
                    mergedItem.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                    existing.pendingWaitingSteps.map { it.waitingInteractionKey }
                if (existing == null || existing.status != mergedItem.status || waitingKeysChanged) {
                    transitions.add(SummaryStatusTransition(previous = existing, updated = mergedItem))
                }
                if (mergedItem.hasResolvedTitle) {
                    nextHydrating.remove(preferredCid)
                    nextSettled.remove(preferredCid)
                }
            }
            // Re-project parents affected by child-only incremental Jetbox frames
            for (parentKey in affectedParents) {
                val matchedCid = if (parentKey in byId) {
                    parentKey
                } else {
                    byId.keys.firstOrNull { AntigravityCloudDetector.matchesCascadeIdentifier(it, parentKey) }
                } ?: continue
                if (matchedCid in processedParentIds) continue
                val existing = byId[matchedCid] ?: continue
                val projected = projectSummaryWithTrackedChildWaitings(existing, updatedChildIndex)
                if (projected != existing) {
                    byId[matchedCid] = projected
                    val waitingKeysChanged = projected.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                        existing.pendingWaitingSteps.map { it.waitingInteractionKey }
                    if (existing.status != projected.status || waitingKeysChanged) {
                        transitions.add(SummaryStatusTransition(previous = existing, updated = projected))
                    }
                }
            }
            val merged = byId.values.sortedWith(
                compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
            )
            committedTransitions = transitions
            prev.copy(
                summaries = merged,
                isStreamHealthy = true,
                lastSyncedAtEpochMs = currentTimeMillis(),
                hydratingCascadeIds = nextHydrating,
                settledEmptyTitleCascadeIds = nextSettled,
            )
        }
        if (committedTransitions.isNotEmpty()) {
            onSummaryTransitions?.invoke(committedTransitions, false)
        }
    }

    public fun recordPendingPinOverride(
        cascadeId: String,
        isPinned: Boolean,
        ttlMs: Long = 15_000L,
    ) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        pendingPinOverrides.update { prev ->
            prev + (cascadeId to PendingPinOverride(isPinned = isPinned, expiresAtEpochMs = expiry))
        }
    }

    public fun clearPendingPinOverride(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingPinOverrides.update { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
    }

    private fun resolveMergedPinState(
        cascadeId: String,
        existingPinned: Boolean,
        incoming: CascadeSummary,
        nowMs: Long = currentTimeMillis(),
    ): Boolean {
        val currentOverrides = pendingPinOverrides.value
        if (currentOverrides.isNotEmpty()) {
            val matchedEntry = currentOverrides[cascadeId]?.let { cascadeId to it }
                ?: currentOverrides.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
                }?.let { it.key to it.value }
            if (matchedEntry != null) {
                val (key, override) = matchedEntry
                if (override.expiresAtEpochMs <= nowMs ||
                    (incoming.hasAuthoritativeAnnotations && incoming.isPinned == override.isPinned)
                ) {
                    pendingPinOverrides.update { it - key }
                } else {
                    return override.isPinned
                }
            }
        }
        return if (incoming.hasAuthoritativeAnnotations) {
            incoming.isPinned
        } else {
            existingPinned
        }
    }

    public fun recordPendingUnreadOverride(
        cascadeId: String,
        isUnread: Boolean,
        ttlMs: Long = 45_000L,
    ) {
        if (cascadeId.isBlank()) return
        val expiry = currentTimeMillis() + ttlMs
        pendingUnreadOverrides.update { prev ->
            prev + (cascadeId to PendingUnreadOverride(isUnread = isUnread, expiresAtEpochMs = expiry))
        }
    }

    public fun clearPendingUnreadOverride(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingUnreadOverrides.update { prev ->
            prev.filterKeys { key ->
                key != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
            }
        }
    }

    private fun resolveMergedUnreadState(
        cascadeId: String,
        fallbackUnread: Boolean,
        incoming: CascadeSummary,
        nowMs: Long = currentTimeMillis(),
    ): Boolean {
        val currentOverrides = pendingUnreadOverrides.value
        if (currentOverrides.isNotEmpty()) {
            val matchedEntry = currentOverrides[cascadeId]?.let { cascadeId to it }
                ?: currentOverrides.entries.firstOrNull { (k, _) ->
                    AntigravityCloudDetector.matchesCascadeIdentifier(k, cascadeId)
                }?.let { it.key to it.value }
            if (matchedEntry != null) {
                val (key, override) = matchedEntry
                if (override.expiresAtEpochMs <= nowMs ||
                    (incoming.hasAuthoritativeAnnotations && incoming.isUnread == override.isUnread)
                ) {
                    pendingUnreadOverrides.update { it - key }
                } else {
                    return override.isUnread
                }
            }
        }
        return fallbackUnread
    }

    private fun mergeIncomingSummary(
        existing: CascadeSummary?,
        incoming: CascadeSummary,
    ): CascadeSummary {
        if (existing == null) return incoming
        val nowMs = currentTimeMillis()
        val mergedStepCount = maxOf(existing.stepCount, incoming.stepCount)
        val hasNewActivity = incoming.stepCount > existing.stepCount ||
            (incoming.updatedAtEpochMs - existing.updatedAtEpochMs) > 500L
        val latestViewed = listOfNotNull(existing.lastUserViewTimeEpochMs, incoming.lastUserViewTimeEpochMs).maxOrNull()
        val isWaitingConfirmedBySteps = (existing.status == CortexStepStatus.WAITING || existing.status == CortexStepStatus.BLOCKED) &&
            incoming.status == CortexStepStatus.UNSPECIFIED &&
            !hasNewActivity &&
            (existing.cascadeId in stepConfirmedWaitingCascadeIds.value ||
                incoming.cascadeId in stepConfirmedWaitingCascadeIds.value)
        val resolvedStatus = if (isWaitingConfirmedBySteps) existing.status else incoming.status
        if (!isWaitingConfirmedBySteps &&
            (hasNewActivity || resolvedStatus != CortexStepStatus.WAITING && resolvedStatus != CortexStepStatus.BLOCKED)
        ) {
            clearStepConfirmedWaiting(existing.cascadeId)
            clearStepConfirmedWaiting(incoming.cascadeId)
        }
        val computedUnread = when {
            resolvedStatus == CortexStepStatus.IN_PROGRESS || resolvedStatus == CortexStepStatus.PENDING -> false
            resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED -> true
            hasNewActivity -> incoming.isUnread
            latestViewed != null && incoming.updatedAtEpochMs <= latestViewed -> false
            else -> incoming.isUnread
        }
        val effectiveUnread = resolveMergedUnreadState(
            cascadeId = incoming.cascadeId,
            fallbackUnread = computedUnread,
            incoming = incoming,
            nowMs = nowMs,
        )
        val effectiveSubtitle = if (effectiveUnread == incoming.isUnread && resolvedStatus == incoming.status) {
            incoming.statusSubtitle
        } else {
            JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = resolvedStatus,
                stepCount = mergedStepCount,
                isUnread = effectiveUnread,
            )
        }
        val keepExistingTitle = existing.hasResolvedTitle && !incoming.hasResolvedTitle
        val resolvedTitle = if (keepExistingTitle) existing.title else incoming.title
        val resolvedHasTitle = existing.hasResolvedTitle || incoming.hasResolvedTitle
        val resolvedPinned = resolveMergedPinState(
            cascadeId = incoming.cascadeId,
            existingPinned = existing.isPinned,
            incoming = incoming,
            nowMs = nowMs,
        )
        val resolvedArchived = if (incoming.hasAuthoritativeAnnotations) {
            incoming.isArchived
        } else {
            existing.isArchived || incoming.isArchived
        }
        val resolvedPermissionPreset = if (incoming.hasAuthoritativeAnnotations) {
            incoming.permissionPreset
        } else {
            incoming.permissionPreset ?: existing.permissionPreset
        }
        val existingWasMisclassifiedLocal = isMisclassifiedLocalSummary(existing, incoming)
        val incomingHasNamedProj = !AntigravityCloudDetector.isNoProjectSlug(incoming.projectSlug) &&
            !AntigravityCloudDetector.isStandardHyphenatedUuid(AntigravityCloudDetector.stripProjectScopePrefix(incoming.projectSlug))
        val existingHasNamedProj = !existingWasMisclassifiedLocal &&
            !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug) &&
            !AntigravityCloudDetector.isStandardHyphenatedUuid(AntigravityCloudDetector.stripProjectScopePrefix(existing.projectSlug))
        val resolvedProjectSlug = when {
            incomingHasNamedProj -> incoming.projectSlug
            existingHasNamedProj -> existing.projectSlug
            else -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val cleanIncomingUri = incoming.workspaceUri.takeUnless { AntigravityCloudDetector.isGenericContainerUri(it) }.orEmpty()
        val cleanExistingUri = if (existingWasMisclassifiedLocal) {
            ""
        } else {
            existing.workspaceUri.takeUnless { AntigravityCloudDetector.isGenericContainerUri(it) }.orEmpty()
        }
        val resolvedWorkspaceUri = when {
            incomingHasNamedProj && cleanIncomingUri.isNotBlank() -> cleanIncomingUri
            existingHasNamedProj && cleanExistingUri.isNotBlank() -> cleanExistingUri
            else -> cleanIncomingUri.ifBlank { cleanExistingUri }
        }
        val resolvedCloudProjectId = if (existingWasMisclassifiedLocal) {
            null
        } else {
            AntigravityCloudDetector.nonSentinelCloudProjectId(incoming.cloudProjectId)
                ?: AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId)
        }
        val resolvedIsCloud = if (existingWasMisclassifiedLocal) false else (existing.isCloud || incoming.isCloud)
        val resolvedBranch = if (!incomingHasNamedProj && !existingHasNamedProj) {
            ""
        } else {
            incoming.branchName.ifBlank { existing.branchName }
        }
        val resolvedOriginUuid = if (resolvedIsCloud) {
            incoming.originInstanceUuid ?: existing.originInstanceUuid
        } else {
            incoming.originInstanceUuid?.takeIf { it.isNotBlank() } ?: existing.originInstanceUuid
        }
        val resolvedOriginHostName = if (resolvedIsCloud) {
            "Antigravity"
        } else {
            incoming.originHostName?.takeIf { it.isNotBlank() } ?: existing.originHostName
        }
        return existing.copy(
            title = resolvedTitle,
            hasResolvedTitle = resolvedHasTitle,
            projectSlug = resolvedProjectSlug,
            workspaceUri = resolvedWorkspaceUri,
            branchName = resolvedBranch,
            status = resolvedStatus,
            stepCount = mergedStepCount,
            currentStepIndex = incoming.currentStepIndex,
            totalSteps = maxOf(existing.totalSteps, incoming.totalSteps),
            updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, incoming.updatedAtEpochMs),
            relativeTimeLabel = incoming.relativeTimeLabel,
            statusSubtitle = effectiveSubtitle,
            isPinned = resolvedPinned,
            isArchived = resolvedArchived,
            isUnread = effectiveUnread,
            isCloud = resolvedIsCloud,
            cloudProjectId = resolvedCloudProjectId,
            localProjectId = if (resolvedIsCloud) null else (incoming.localProjectId ?: existing.localProjectId),
            originInstanceUuid = resolvedOriginUuid,
            originHostName = resolvedOriginHostName,
            lastUserViewTimeEpochMs = latestViewed,
            permissionPreset = resolvedPermissionPreset,
            pendingInteractionTitle = when {
                resolvedStatus == CortexStepStatus.WAITING || resolvedStatus == CortexStepStatus.BLOCKED ->
                    incoming.pendingInteractionTitle ?: existing.pendingInteractionTitle
                else -> null
            },
            trajectoryId = incoming.trajectoryId ?: existing.trajectoryId,
            pendingWaitingSteps = when {
                incoming.pendingWaitingSteps.isNotEmpty() -> incoming.pendingWaitingSteps
                incoming.status == CortexStepStatus.WAITING || incoming.status == CortexStepStatus.BLOCKED ->
                    existing.pendingWaitingSteps
                else -> emptyList()
            },
            blockedSubagentCount = when {
                incoming.pendingWaitingSteps.isNotEmpty() -> incoming.blockedSubagentCount
                incoming.status == CortexStepStatus.WAITING || incoming.status == CortexStepStatus.BLOCKED ->
                    maxOf(incoming.blockedSubagentCount, existing.blockedSubagentCount)
                else -> 0
            },
            hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || incoming.hasAuthoritativeAnnotations,
        )
    }

    public fun markHydrating(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            if (cascadeId in prev.hydratingCascadeIds) prev
            else prev.copy(hydratingCascadeIds = prev.hydratingCascadeIds + cascadeId)
        }
    }

    public fun clearHydrating(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            if (cascadeId !in prev.hydratingCascadeIds) prev
            else prev.copy(hydratingCascadeIds = prev.hydratingCascadeIds - cascadeId)
        }
    }

    public fun markSettledEmptyTitle(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        _state.update { prev ->
            prev.copy(
                hydratingCascadeIds = prev.hydratingCascadeIds - cascadeId,
                settledEmptyTitleCascadeIds = prev.settledEmptyTitleCascadeIds + cascadeId,
            )
        }
    }

    public fun resetSettledEmptyTitles() {
        _state.update { prev ->
            if (prev.settledEmptyTitleCascadeIds.isEmpty()) prev
            else prev.copy(settledEmptyTitleCascadeIds = emptySet())
        }
    }

    public fun markStepsCached(cascadeIds: Collection<String>) {
        if (cascadeIds.isEmpty()) return
        _state.update { prev ->
            prev.copy(cachedStepCascadeIds = prev.cachedStepCascadeIds + cascadeIds)
        }
    }

    /**
     * Applies step-derived metadata (`title`, `hasResolvedTitle`, `stepCount`) for [cascadeId] and
     * persists the updated host projection shard so future launches render the hydrated title instantly.
     */
    @Throws(Throwable::class)
    public suspend fun applyHydratedStepsMetadata(
        host: RemoteHostInstance?,
        cascadeId: String,
        steps: List<CascadeStep>,
        persist: Boolean = true,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
    ): Boolean {
        if (cascadeId.isEmpty()) return false
        val derivedTitle = if ((steps.firstOrNull()?.stepIndex ?: 0) == 0) {
            CascadeSummaryTitleResolver.deriveTitleFromSteps(steps)
        } else {
            null
        }
        val coveredStepCount = CascadeStep.coveredStepExtent(steps)
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
        val waitingStep = if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            null
        } else {
            turnTail.lastOrNull {
                it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
            }
        }
        val hydratedWaitingTitle = waitingStep?.let { step ->
            val req = step.effectiveRequestedInteraction
            req?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: req?.askQuestion?.question?.takeIf { it.isNotBlank() }
                ?: req?.permission?.let { p ->
                    p.actionDescription?.takeIf { it.isNotBlank() } ?: "${p.action}(${p.target})"
                }
                ?: req?.filePermission?.absolutePathUri?.takeIf { it.isNotBlank() }
                ?: req?.mcpToolName?.takeIf { it.isNotBlank() }
                ?: req?.rawSummary?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }
        }
        if (waitingStep != null) {
            stepConfirmedWaitingCascadeIds.update { it + cascadeId }
        } else if (steps.isNotEmpty()) {
            clearStepConfirmedWaiting(cascadeId)
        }
        var changed = false
        var touchedSummary: CascadeSummary? = null

        _state.update { prev ->
            val idx = prev.summaries.indexOfFirst {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            val nextHydrating = prev.hydratingCascadeIds - cascadeId
            val nextCached = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds
            if (idx < 0) {
                if (steps.isEmpty()) {
                    return@update prev.copy(
                        hydratingCascadeIds = nextHydrating,
                        cachedStepCascadeIds = nextCached,
                    )
                }
                val resolvedCloud = isCloudHint || AntigravityCloudDetector.isCloudWorkspaceUri(defaultWorkspaceUri, cascadeId = cascadeId)
                val synthTitle = derivedTitle?.takeIf { it.isNotBlank() } ?: CascadeSummaryTitleResolver.UNTITLED_FALLBACK
                val synthSlug = defaultProjectSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
                val synthesized = CascadeSummary(
                    cascadeId = cascadeId,
                    title = synthTitle,
                    projectSlug = synthSlug,
                    workspaceUri = defaultWorkspaceUri,
                    status = CortexStepStatus.DONE,
                    stepCount = coveredStepCount,
                    currentStepIndex = maxOf(1, coveredStepCount),
                    totalSteps = maxOf(1, coveredStepCount),
                    updatedAtEpochMs = steps.lastOrNull()?.createdAtEpochMs?.takeIf { it > 0L } ?: currentTimeMillis(),
                    statusSubtitle = "$coveredStepCount steps",
                    isCloud = resolvedCloud,
                    originInstanceUuid = if (resolvedCloud) null else host?.instanceId,
                    originHostName = if (resolvedCloud) "Antigravity" else host?.hostname,
                    hasResolvedTitle = !derivedTitle.isNullOrBlank(),
                )
                changed = true
                touchedSummary = synthesized
                return@update prev.copy(
                    summaries = listOf(synthesized) + prev.summaries,
                    hydratingCascadeIds = nextHydrating,
                    cachedStepCascadeIds = nextCached,
                )
            }
            val current = prev.summaries[idx]
            val canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(current.cascadeId, cascadeId)
            val nextStepCount = maxOf(current.stepCount, coveredStepCount)
            val shouldUpdateTitle = current.needsTitleHydration && !derivedTitle.isNullOrBlank()
            val nextStatus = when {
                waitingStep != null -> CortexStepStatus.WAITING
                (current.status == CortexStepStatus.WAITING || current.status == CortexStepStatus.BLOCKED) &&
                    steps.isNotEmpty() &&
                    (terminalTurnStatus == CortexStepStatus.DONE ||
                        terminalTurnStatus == CortexStepStatus.ERROR ||
                        terminalTurnStatus == CortexStepStatus.CANCELLED) -> terminalTurnStatus
                else -> current.status
            }
            val nextPendingTitle = when {
                nextStatus == CortexStepStatus.WAITING || nextStatus == CortexStepStatus.BLOCKED ->
                    hydratedWaitingTitle ?: current.pendingInteractionTitle
                else -> null
            }
            val nextUnread = if (nextStatus == CortexStepStatus.WAITING && activeViewedCascadeId.value != canonicalId) {
                true
            } else {
                current.isUnread
            }
            val updated = if (shouldUpdateTitle ||
                nextStepCount != current.stepCount ||
                canonicalId != current.cascadeId ||
                nextStatus != current.status ||
                nextPendingTitle != current.pendingInteractionTitle ||
                nextUnread != current.isUnread
            ) {
                changed = true
                if (waitingStep != null && canonicalId != cascadeId) {
                    stepConfirmedWaitingCascadeIds.update { it + canonicalId }
                }
                current.copy(
                    cascadeId = canonicalId,
                    title = if (shouldUpdateTitle) derivedTitle!! else current.title,
                    hasResolvedTitle = if (shouldUpdateTitle) true else current.hasResolvedTitle,
                    status = nextStatus,
                    stepCount = nextStepCount,
                    currentStepIndex = maxOf(1, nextStepCount),
                    totalSteps = maxOf(current.totalSteps, nextStepCount),
                    isUnread = nextUnread,
                    pendingInteractionTitle = nextPendingTitle,
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = nextStatus,
                        stepCount = nextStepCount,
                        isUnread = nextUnread,
                    ),
                )
            } else {
                current
            }
            touchedSummary = updated
            val nextSummaries = if (changed) {
                prev.summaries.toMutableList().apply { this[idx] = updated }
            } else {
                prev.summaries
            }
            val nextSettled = when {
                updated.hasResolvedTitle -> prev.settledEmptyTitleCascadeIds - cascadeId
                current.needsTitleHydration -> prev.settledEmptyTitleCascadeIds + cascadeId
                else -> prev.settledEmptyTitleCascadeIds
            }
            prev.copy(
                summaries = nextSummaries,
                hydratingCascadeIds = nextHydrating,
                settledEmptyTitleCascadeIds = nextSettled,
                cachedStepCascadeIds = nextCached,
            )
        }

        val summary = touchedSummary
        if (persist && changed && host != null && summary != null) {
            val hostKey = HostProjectionKey.compute(
                isCloud = summary.isCloud,
                instanceId = summary.originInstanceUuid,
                hostname = summary.originHostName,
                fallbackHostId = host.instanceId,
                fallbackHostName = host.hostname,
            )
            val snapshot = _state.value
            persistShards(
                host = host,
                summaries = snapshot.summaries,
                projects = snapshot.projects,
                refreshedHostKeys = setOf(hostKey),
            )
        }
        return changed
    }

    /**
     * Immediately reconciles live conversation `status`, `stepCount`, `statusSubtitle`, and
     * derived `title` from real-time `StreamAgentStateUpdates` frames or fetched steps.
     * Returns `true` when the conversation is actively running (`IN_PROGRESS` or `PENDING`).
     */
    public fun reconcileLiveRunStatus(
        cascadeId: String,
        steps: List<CascadeStep>,
        runStatus: String? = null,
        totalLengthHint: Int? = null,
        isCloudHint: Boolean = false,
        defaultProjectSlug: String = "",
        defaultWorkspaceUri: String = "",
        withinOptimisticSendWindow: Boolean = false,
        pendingWaitingSteps: List<CascadeStep> = emptyList(),
        hasWaitingStepsUpdate: Boolean = false,
    ): Boolean {
        if (cascadeId.isEmpty()) return false
        val terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(steps)
        val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
        val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
        val waitingStep = if (terminalTurnStatus == CortexStepStatus.ERROR || terminalTurnStatus == CortexStepStatus.CANCELLED) {
            null
        } else {
            turnTail.lastOrNull {
                it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED
            }
        }
        val extraWaitingSteps = pendingWaitingSteps.filter { it.isWaitingForUser }
        val hasActiveTrailingStep = CascadeStep.hasActiveTrailingStep(steps)
        val hasFreshActiveTrailingStep = CascadeStep.hasFreshActiveTrailingStep(steps, nowEpochMs = currentTimeMillis())
        val upperRun = runStatus?.uppercase().orEmpty()
        val parsedRunStatus: CortexStepStatus? = when {
            upperRun.contains("WAITING") || upperRun.contains("BLOCKED") -> CortexStepStatus.WAITING
            upperRun.contains("RUNNING") || upperRun.contains("IN_PROGRESS") || upperRun.contains("PENDING") -> CortexStepStatus.IN_PROGRESS
            upperRun.contains("ERROR") || upperRun.contains("FAIL") -> CortexStepStatus.ERROR
            upperRun.contains("CANCEL") -> CortexStepStatus.CANCELLED
            upperRun.contains("IDLE") || upperRun.contains("DONE") || upperRun.contains("COMPLETED") -> CortexStepStatus.DONE
            else -> null
        }

        val endsWithPendingUserTurn = lastUserIdx >= 0 && terminalTurnStatus == null
        val isAuthoritativeTerminalRunStatus = parsedRunStatus == CortexStepStatus.DONE ||
            parsedRunStatus == CortexStepStatus.ERROR ||
            parsedRunStatus == CortexStepStatus.CANCELLED

        val resolvedStatus = when {
            terminalTurnStatus == CortexStepStatus.ERROR -> CortexStepStatus.ERROR
            terminalTurnStatus == CortexStepStatus.CANCELLED -> CortexStepStatus.CANCELLED
            waitingStep != null || extraWaitingSteps.isNotEmpty() -> CortexStepStatus.WAITING
            withinOptimisticSendWindow && endsWithPendingUserTurn && parsedRunStatus == CortexStepStatus.DONE ->
                CortexStepStatus.IN_PROGRESS
            isAuthoritativeTerminalRunStatus -> parsedRunStatus
            parsedRunStatus != null -> parsedRunStatus
            terminalTurnStatus == CortexStepStatus.DONE -> CortexStepStatus.DONE
            withinOptimisticSendWindow && endsWithPendingUserTurn -> CortexStepStatus.IN_PROGRESS
            hasActiveTrailingStep -> null // Resolved below using existing summary authority & staleness guard
            endsWithPendingUserTurn -> null
            steps.isNotEmpty() -> CortexStepStatus.DONE
            else -> null
        }
        if (waitingStep != null) {
            stepConfirmedWaitingCascadeIds.update { it + cascadeId }
        } else if (steps.isNotEmpty() || isAuthoritativeTerminalRunStatus) {
            clearStepConfirmedWaiting(cascadeId)
        }
        val derivedTitle = if (steps.isNotEmpty()) CascadeSummaryTitleResolver.deriveTitleFromSteps(steps) else null

        var isRunning = resolvedStatus == CortexStepStatus.IN_PROGRESS || resolvedStatus == CortexStepStatus.PENDING
        var committedTransition: SummaryStatusTransition? = null
        _state.update { prev ->
            val idx = prev.summaries.indexOfFirst {
                it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
            }
            if (idx < 0) {
                if (steps.isEmpty() && resolvedStatus == null) {
                    committedTransition = null
                    return@update prev
                }
                val effectiveCount = maxOf(steps.size, totalLengthHint ?: 0)
                val nextStatus = resolvedStatus
                    ?: if (hasFreshActiveTrailingStep || withinOptimisticSendWindow) {
                        CortexStepStatus.IN_PROGRESS
                    } else {
                        CortexStepStatus.DONE
                    }
                isRunning = nextStatus == CortexStepStatus.IN_PROGRESS || nextStatus == CortexStepStatus.PENDING
                val resolvedCloud = isCloudHint || AntigravityCloudDetector.isCloudWorkspaceUri(defaultWorkspaceUri, cascadeId = cascadeId)
                val synthTitle = derivedTitle?.takeIf { it.isNotBlank() } ?: CascadeSummaryTitleResolver.PLACEHOLDER_TITLE
                val synthSlug = defaultProjectSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
                val effectiveWaitingList = buildList {
                    waitingStep?.let { add(it) }
                    addAll(extraWaitingSteps)
                }.distinctBy { it.waitingInteractionKey }
                val synthesized = CascadeSummary(
                    cascadeId = cascadeId,
                    title = synthTitle,
                    projectSlug = synthSlug,
                    workspaceUri = defaultWorkspaceUri,
                    status = nextStatus,
                    stepCount = effectiveCount,
                    currentStepIndex = maxOf(1, effectiveCount),
                    totalSteps = maxOf(1, effectiveCount),
                    updatedAtEpochMs = steps.lastOrNull()?.createdAtEpochMs?.takeIf { it > 0L } ?: currentTimeMillis(),
                    statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                        status = nextStatus,
                        stepCount = effectiveCount,
                        isUnread = false,
                    ),
                    pendingInteractionTitle = effectiveWaitingList.lastOrNull()?.let { WaitingInteractionPreviewFormatter.formatPreview(it) },
                    isCloud = resolvedCloud,
                    originHostName = if (resolvedCloud) "Antigravity" else null,
                    hasResolvedTitle = !derivedTitle.isNullOrBlank(),
                    pendingWaitingSteps = effectiveWaitingList,
                    blockedSubagentCount = effectiveWaitingList.count { it.isSubagentWaitingStep },
                )
                committedTransition = SummaryStatusTransition(previous = null, updated = synthesized)
                return@update prev.copy(
                    summaries = listOf(synthesized) + prev.summaries,
                    cachedStepCascadeIds = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds,
                )
            }
            val current = prev.summaries[idx]
            val canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(current.cascadeId, cascadeId)
            val retainedSubagentWaitings = if (hasWaitingStepsUpdate) {
                extraWaitingSteps
            } else {
                val merged = linkedMapOf<String, CascadeStep>()
                for (ws in current.pendingWaitingSteps) {
                    if (ws.isSubagentWaitingStep && ws.isWaitingForUser) {
                        merged[ws.waitingInteractionKey] = ws
                    }
                }
                for (ws in extraWaitingSteps) {
                    merged[ws.waitingInteractionKey] = ws
                }
                merged.values.toList()
            }
            val effectiveWaitingList = buildList {
                waitingStep?.let { add(it) }
                addAll(retainedSubagentWaitings)
            }.distinctBy { it.waitingInteractionKey }
            val currentIsSettledIdle = current.status == CortexStepStatus.DONE ||
                current.status == CortexStepStatus.UNSPECIFIED ||
                current.status == CortexStepStatus.ERROR ||
                current.status == CortexStepStatus.CANCELLED
            val nextStatus = when {
                terminalTurnStatus == CortexStepStatus.ERROR -> CortexStepStatus.ERROR
                terminalTurnStatus == CortexStepStatus.CANCELLED -> CortexStepStatus.CANCELLED
                effectiveWaitingList.isNotEmpty() -> CortexStepStatus.WAITING
                resolvedStatus != null -> resolvedStatus
                hasActiveTrailingStep -> {
                    if (!currentIsSettledIdle || withinOptimisticSendWindow || hasFreshActiveTrailingStep) {
                        CortexStepStatus.IN_PROGRESS
                    } else {
                        current.status
                    }
                }
                endsWithPendingUserTurn && (current.status == CortexStepStatus.IN_PROGRESS || current.status == CortexStepStatus.PENDING) ->
                    CortexStepStatus.IN_PROGRESS
                else -> current.status
            }
            isRunning = nextStatus == CortexStepStatus.IN_PROGRESS || nextStatus == CortexStepStatus.PENDING
            val nextStepCount = maxOf(current.stepCount, maxOf(steps.size, totalLengthHint ?: 0))
            val shouldUpdateTitle = current.needsTitleHydration && !derivedTitle.isNullOrBlank()
            val primaryWaiting = effectiveWaitingList.lastOrNull()
            val pendingTitle = primaryWaiting?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
                ?: if (nextStatus == CortexStepStatus.WAITING) current.pendingInteractionTitle else null

            val nextSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = nextStatus,
                stepCount = nextStepCount,
                isUnread = current.isUnread,
            )
            val nextBlockedSubagentCount = effectiveWaitingList.count { it.isSubagentWaitingStep }
            val shouldSettleEmptyTitle = steps.isNotEmpty() &&
                !isRunning &&
                current.needsTitleHydration &&
                !shouldUpdateTitle &&
                cascadeId !in prev.settledEmptyTitleCascadeIds
            if (nextStatus == current.status &&
                nextStepCount == current.stepCount &&
                !shouldUpdateTitle &&
                !shouldSettleEmptyTitle &&
                canonicalId == current.cascadeId &&
                pendingTitle == current.pendingInteractionTitle &&
                nextSubtitle == current.statusSubtitle &&
                effectiveWaitingList == current.pendingWaitingSteps &&
                nextBlockedSubagentCount == current.blockedSubagentCount
            ) {
                committedTransition = null
                return@update prev
            }
            val updated = current.copy(
                cascadeId = canonicalId,
                title = if (shouldUpdateTitle) derivedTitle!! else current.title,
                hasResolvedTitle = if (shouldUpdateTitle) true else current.hasResolvedTitle,
                status = nextStatus,
                stepCount = nextStepCount,
                currentStepIndex = maxOf(1, nextStepCount),
                totalSteps = maxOf(current.totalSteps, nextStepCount),
                statusSubtitle = nextSubtitle,
                pendingInteractionTitle = pendingTitle,
                pendingWaitingSteps = effectiveWaitingList,
                blockedSubagentCount = nextBlockedSubagentCount,
            )
            val waitingKeysChanged = updated.pendingWaitingSteps.map { it.waitingInteractionKey } !=
                current.pendingWaitingSteps.map { it.waitingInteractionKey }
            committedTransition = if (current.status != updated.status || waitingKeysChanged) {
                SummaryStatusTransition(previous = current, updated = updated)
            } else {
                null
            }
            val nextList = prev.summaries.toMutableList().apply { this[idx] = updated }
            val nextSettled = when {
                updated.hasResolvedTitle -> prev.settledEmptyTitleCascadeIds - cascadeId
                shouldSettleEmptyTitle -> prev.settledEmptyTitleCascadeIds + cascadeId
                else -> prev.settledEmptyTitleCascadeIds
            }
            prev.copy(
                summaries = nextList,
                hydratingCascadeIds = if (updated.hasResolvedTitle || shouldSettleEmptyTitle) {
                    prev.hydratingCascadeIds - cascadeId
                } else {
                    prev.hydratingCascadeIds
                },
                settledEmptyTitleCascadeIds = nextSettled,
                cachedStepCascadeIds = if (steps.isNotEmpty()) prev.cachedStepCascadeIds + cascadeId else prev.cachedStepCascadeIds,
            )
        }
        committedTransition?.let { transition ->
            onSummaryTransitions?.invoke(listOf(transition), false)
        }
        return isRunning
    }

    public fun upsertSummary(summary: CascadeSummary) {
        recordObservedCloudIds(listOf(summary))
        if (summary.cascadeId.startsWith("cas-") ||
            summary.cascadeId.startsWith("cascade-new-") ||
            summary.status == CortexStepStatus.IN_PROGRESS ||
            summary.status == CortexStepStatus.PENDING
        ) {
            protectSummaryTemporarily(summary.cascadeId)
        }
        _state.update { prev ->
            val byId = prev.summaries.associateBy { it.cascadeId }.toMutableMap()
            byId[summary.cascadeId] = summary
            val sorted = byId.values.sortedWith(
                compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
            )
            prev.copy(summaries = sorted)
        }
    }

    public fun replaceCascadeId(oldId: String, newId: String) {
        if (oldId == newId || newId.isEmpty()) return
        val expiry = currentTimeMillis() + 120_000L
        protectedSummaryExpiryMs.update { prev ->
            (prev - oldId) + (newId to maxOf(prev[newId] ?: 0L, expiry))
        }
        pendingPinOverrides.update { prev ->
            val existingOverride = prev[oldId] ?: return@update prev
            (prev - oldId) + (newId to existingOverride)
        }
        pendingUnreadOverrides.update { prev ->
            val existingOverride = prev[oldId] ?: return@update prev
            (prev - oldId) + (newId to existingOverride)
        }
        _state.update { prev ->
            val oldSummary = prev.summaries.firstOrNull { it.cascadeId == oldId }
            val existingNew = prev.summaries.firstOrNull {
                it.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, newId)
            }
            val next = if (oldSummary != null && existingNew != null) {
                val mergedNew = mergeIncomingSummary(
                    existing = oldSummary.copy(cascadeId = existingNew.cascadeId),
                    incoming = existingNew,
                )
                prev.summaries.mapNotNull { s ->
                    when {
                        s.cascadeId == oldId -> null
                        s.cascadeId == existingNew.cascadeId -> mergedNew
                        else -> s
                    }
                }
            } else {
                prev.summaries.map { s ->
                    if (s.cascadeId == oldId) s.copy(cascadeId = newId) else s
                }.distinctBy { it.cascadeId }
            }
            val nextCached = if (oldId in prev.cachedStepCascadeIds) {
                (prev.cachedStepCascadeIds - oldId) + newId
            } else {
                prev.cachedStepCascadeIds
            }
            prev.copy(
                summaries = next,
                cachedStepCascadeIds = nextCached,
            )
        }
    }

    public fun removeSummary(cascadeId: String) {
        val target = cascadeId.trim()
        if (target.isEmpty()) return
        val matchingIds = _state.value.summaries
            .filter { it.cascadeId == target || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, target) }
            .map { it.cascadeId }
            .toSet() + target
        protectedSummaryExpiryMs.update { it - matchingIds }
        matchingIds.forEach {
            clearPendingPinOverride(it)
            clearPendingUnreadOverride(it)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.filterNot { it.cascadeId in matchingIds },
                hydratingCascadeIds = prev.hydratingCascadeIds - matchingIds,
                settledEmptyTitleCascadeIds = prev.settledEmptyTitleCascadeIds - matchingIds,
                cachedStepCascadeIds = prev.cachedStepCascadeIds - matchingIds,
            )
        }
    }

    public fun seedFixtureData(
        workspaces: List<WorkspaceInfo>,
        projects: List<ProjectWorkspace>,
        summaries: List<CascadeSummary>,
    ) {
        _state.update {
            it.copy(
                workspaces = workspaces,
                projects = projects,
                summaries = summaries,
                isRefreshing = false,
                isStreamHealthy = true,
                lastSyncedAtEpochMs = currentTimeMillis(),
                errorText = null,
            )
        }
    }

    public fun markAllRead() {
        val now = currentTimeMillis()
        pendingUnreadOverrides.value = emptyMap()
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    summary.copy(
                        isUnread = false,
                        lastUserViewTimeEpochMs = maxOf(now, summary.updatedAtEpochMs),
                        statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                            status = summary.status,
                            stepCount = summary.stepCount,
                            isUnread = false,
                        ),
                    )
                },
            )
        }
    }

    public fun setPinned(
        cascadeId: String,
        isPinned: Boolean,
        recordOverride: Boolean = true,
    ) {
        if (cascadeId.isBlank()) return
        if (recordOverride) {
            recordPendingPinOverride(cascadeId = cascadeId, isPinned = isPinned)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(isPinned = isPinned, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun togglePinned(cascadeId: String) {
        var toggledValue: Boolean? = null
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        val next = !summary.isPinned
                        toggledValue = next
                        summary.copy(isPinned = next, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
        toggledValue?.let { recordPendingPinOverride(cascadeId = cascadeId, isPinned = it) }
    }

    public fun setPermissionPreset(cascadeId: String, preset: AgentPermissionPreset?) {
        if (cascadeId.isBlank()) return
        val normalized = preset?.takeUnless { it == AgentPermissionPreset.INHERIT_GLOBAL }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(permissionPreset = normalized, hasAuthoritativeAnnotations = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun setUnread(
        cascadeId: String,
        isUnread: Boolean,
        recordOverride: Boolean = true,
    ) {
        if (cascadeId.isBlank()) return
        val now = currentTimeMillis()
        if (recordOverride) {
            recordPendingUnreadOverride(cascadeId = cascadeId, isUnread = isUnread)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        val nextViewedAt = if (isUnread) {
                            minOf(
                                summary.lastUserViewTimeEpochMs ?: (summary.updatedAtEpochMs - 60_000L),
                                summary.updatedAtEpochMs - 60_000L,
                            ).coerceAtLeast(946_685_000_000L)
                        } else {
                            maxOf(now, summary.updatedAtEpochMs)
                        }
                        summary.copy(
                            isUnread = isUnread,
                            lastUserViewTimeEpochMs = nextViewedAt,
                            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                                status = summary.status,
                                stepCount = summary.stepCount,
                                isUnread = isUnread,
                            ),
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun toggleUnread(cascadeId: String) {
        val current = _state.value.summaries.firstOrNull {
            it.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
        } ?: return
        setUnread(cascadeId = cascadeId, isUnread = !current.isUnread, recordOverride = true)
    }

    public fun renameConversation(cascadeId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (cascadeId.isBlank() || trimmed.isEmpty()) return
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(title = trimmed, hasResolvedTitle = true)
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun setArchived(cascadeId: String, isArchived: Boolean) {
        if (isArchived) {
            clearPendingPinOverride(cascadeId)
        }
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(
                            isArchived = isArchived,
                            isPinned = if (isArchived) false else summary.isPinned,
                            hasAuthoritativeAnnotations = true,
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun archiveConversation(cascadeId: String) {
        setArchived(cascadeId = cascadeId, isArchived = true)
    }

    public fun markConversationCancelled(cascadeId: String) {
        if (cascadeId.isBlank()) return
        _state.update { prev ->
            prev.copy(
                summaries = prev.summaries.map { summary ->
                    if (summary.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(summary.cascadeId, cascadeId)) {
                        summary.copy(
                            status = CortexStepStatus.CANCELLED,
                            statusSubtitle = "Stopped",
                        )
                    } else {
                        summary
                    }
                },
            )
        }
    }

    public fun deleteConversation(cascadeId: String) {
        removeSummary(cascadeId)
    }

    public fun updateSummaries(transform: (List<CascadeSummary>) -> List<CascadeSummary>) {
        _state.update { prev ->
            prev.copy(summaries = transform(prev.summaries))
        }
    }

    public fun summaryMatchesHostScope(
        summary: CascadeSummary,
        hostScope: AgentsHostFilterScope,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): Boolean = when (hostScope) {
        AgentsHostFilterScope.AllHosts -> true
        AgentsHostFilterScope.AntigravityCloud -> summary.isCloud
        is AgentsHostFilterScope.LocalHost -> {
            if (summary.isCloud) {
                false
            } else {
                val distinctLocalHosts = knownLocalHosts
                    .filter { it.instanceId != "unpaired" && !it.hostname.equals("cloud", ignoreCase = true) }
                    .distinctBy { it.instanceId }
                val originId = summary.originInstanceUuid?.takeIf { it.isNotBlank() }
                val originHost = summary.originHostName?.takeIf { it.isNotBlank() }
                if (distinctLocalHosts.size <= 1) {
                    if (originId != null) {
                        originId == hostScope.id || originId == activeHost?.instanceId || originHost == hostScope.name
                    } else {
                        true
                    }
                } else {
                    when {
                        originId != null -> originId == hostScope.id || (originHost != null && originHost == hostScope.name)
                        originHost != null -> originHost == hostScope.name
                        else -> activeHost?.instanceId == hostScope.id || activeHost?.hostname == hostScope.name
                    }
                }
            }
        }
    }

    public fun projectMatchesHostScope(
        project: ProjectWorkspace,
        hostScope: AgentsHostFilterScope,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): Boolean = when (hostScope) {
        AgentsHostFilterScope.AllHosts -> true
        AgentsHostFilterScope.AntigravityCloud -> project.runtime == ProjectRuntimeTarget.CLOUD
        is AgentsHostFilterScope.LocalHost -> {
            if (project.runtime == ProjectRuntimeTarget.CLOUD) {
                false
            } else {
                val distinctLocalHosts = knownLocalHosts
                    .filter { it.instanceId != "unpaired" && !it.hostname.equals("cloud", ignoreCase = true) }
                    .distinctBy { it.instanceId }
                val originId = project.originInstanceUuid?.takeIf { it.isNotBlank() }
                val hostLabel = project.hostName.trim()
                if (distinctLocalHosts.size <= 1) {
                    if (originId != null) {
                        originId == hostScope.id || originId == activeHost?.instanceId || hostLabel == hostScope.name
                    } else {
                        true
                    }
                } else {
                    when {
                        originId != null -> originId == hostScope.id || (hostLabel.isNotEmpty() && hostLabel == hostScope.name)
                        hostLabel.isNotEmpty() -> hostLabel == hostScope.name
                        else -> activeHost?.instanceId == hostScope.id || activeHost?.hostname == hostScope.name
                    }
                }
            }
        }
    }

    public fun filteredProjects(
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
        excludeNoProject: Boolean = true,
    ): List<ProjectWorkspace> = _state.value.projects.filter { project ->
        if (excludeNoProject && project.isNoProject) return@filter false
        projectMatchesHostScope(
            project = project,
            hostScope = hostScope,
            knownLocalHosts = knownLocalHosts,
            activeHost = activeHost,
        )
    }

    public fun filteredSummaries(
        hostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
        quickFilter: AgentsQuickFilter = AgentsQuickFilter.ALL,
        searchQuery: String = "",
        includeArchived: Boolean = false,
        knownLocalHosts: List<RemoteHostInstance> = emptyList(),
        activeHost: RemoteHostInstance? = null,
    ): List<CascadeSummary> {
        val q = searchQuery.trim().lowercase()
        return _state.value.summaries.filter { s ->
            if (!includeArchived && s.isArchived) return@filter false
            val matchesScope = summaryMatchesHostScope(
                summary = s,
                hostScope = hostScope,
                knownLocalHosts = knownLocalHosts,
                activeHost = activeHost,
            )
            if (!matchesScope) return@filter false
            val matchesFilter = when (quickFilter) {
                AgentsQuickFilter.ALL -> true
                AgentsQuickFilter.RUNNING -> s.status == CortexStepStatus.IN_PROGRESS || s.status == CortexStepStatus.PENDING
                AgentsQuickFilter.NEEDS_YOU -> s.status == CortexStepStatus.WAITING || s.status == CortexStepStatus.BLOCKED
                AgentsQuickFilter.UNREAD -> s.isUnread
            }
            if (!matchesFilter) return@filter false
            if (q.isNotEmpty()) {
                s.title.lowercase().contains(q) || s.projectSlug.lowercase().contains(q)
            } else {
                true
            }
        }
    }

    public fun clear() {
        stopSummarySubscriptionStream()
        refreshTracker.value = RefreshConcurrencyTracker()
        protectedSummaryExpiryMs.value = emptyMap()
        pendingPinOverrides.value = emptyMap()
        activeViewedCascadeId.value = ""
        _state.value = ConversationSyncState()
    }

    private suspend fun mergeAndPersist(
        host: RemoteHostInstance,
        incomingWorkspaces: List<WorkspaceInfo>,
        incomingSummaries: List<CascadeSummary>,
        incomingCloudProjects: List<ProjectWorkspace>,
        refreshedSummaryHostKeys: Set<String>,
        refreshedWorkspaceHostKeys: Set<String> = refreshedSummaryHostKeys,
        preserveOlderCloudTailBeforeMs: Long? = null,
        isInitialSync: Boolean = false,
    ) {
        fun workspaceCompositeKey(ws: WorkspaceInfo): String {
            val hostKey = HostProjectionKey.compute(
                isCloud = ws.isCloud,
                instanceId = ws.originInstanceUuid,
                hostname = ws.originHostName,
                fallbackHostId = host.instanceId,
                fallbackHostName = host.hostname,
            )
            return "$hostKey|${ws.workspaceUri.lowercase()}"
        }

        val nowMs = currentTimeMillis()
        var committedIncomingIds: Set<String> = emptySet()
        var committedMatchedExistingIds: Set<String> = emptySet()
        var committedMergedProjects: List<ProjectWorkspace> = emptyList()
        var committedNormalizedSummaries: List<CascadeSummary> = emptyList()
        var committedTransitions: List<SummaryStatusTransition> = emptyList()

        // Compute the entire merge atomically inside `_state.update` so concurrent mutations
        // (such as outbox draft `replaceCascadeId` / `upsertSummary` racing with `postConnectSyncJob`)
        // trigger CAS retry instead of losing migrated summaries to a stale snapshot.
        _state.update { prev ->
            val existingById = prev.summaries.associateBy { it.cascadeId }
            val matchedExistingIds = HashSet<String>()
            val transitions = mutableListOf<SummaryStatusTransition>()
            val reconciledIncomingSummaries = incomingSummaries.map { incoming ->
                val exact = existingById[incoming.cascadeId]
                val existing = exact ?: if (incoming.isCloud) {
                    prev.summaries.firstOrNull { cand ->
                        cand.isCloud && AntigravityCloudDetector.matchesCascadeIdentifier(cand.cascadeId, incoming.cascadeId)
                    }
                } else {
                    null
                }
                if (existing != null) {
                    matchedExistingIds.add(existing.cascadeId)
                }
                val canonicalId = if (existing != null && incoming.isCloud) {
                    AntigravityCloudDetector.preferCanonicalCascadeId(existing.cascadeId, incoming.cascadeId)
                } else {
                    incoming.cascadeId
                }
                val normalizedIncoming = if (canonicalId == incoming.cascadeId) incoming else incoming.copy(cascadeId = canonicalId)
                val mergedItem = mergeIncomingSummary(existing = existing, incoming = normalizedIncoming).let { merged ->
                    if (merged.cascadeId == canonicalId) merged else merged.copy(cascadeId = canonicalId)
                }
                if (existing == null || existing.status != mergedItem.status) {
                    transitions.add(SummaryStatusTransition(previous = existing, updated = mergedItem))
                }
                mergedItem
            }
            val incomingIds = reconciledIncomingSummaries.map { it.cascadeId }.toSet()
            val activeProtectedIds = protectedSummaryExpiryMs.value
                .filter { (cid, expiry) -> cid !in incomingIds && cid !in matchedExistingIds && expiry > nowMs }
                .keys
            val viewedId = activeViewedCascadeId.value

            // Preserve local optimistic drafts, recently created/migrated conversations, the currently open conversation,
            // older paged Cloud conversations beyond page 0, and summaries belonging to offline/unrefreshed host shards.
            val preservedSummaries = prev.summaries.filter { existing ->
                if (existing.cascadeId in incomingIds || existing.cascadeId in matchedExistingIds) return@filter false
                if (existing.cascadeId.startsWith("cas-") || existing.cascadeId.startsWith("cascade-new-")) return@filter true
                if (existing.cascadeId in activeProtectedIds) return@filter true
                if (viewedId.isNotEmpty() && AntigravityCloudDetector.matchesCascadeIdentifier(existing.cascadeId, viewedId)) {
                    return@filter true
                }
                if (existing.isCloud && preserveOlderCloudTailBeforeMs != null && existing.updatedAtEpochMs <= preserveOlderCloudTailBeforeMs) {
                    return@filter true
                }
                val key = HostProjectionKey.compute(
                    isCloud = existing.isCloud,
                    instanceId = existing.originInstanceUuid,
                    hostname = existing.originHostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                key !in refreshedSummaryHostKeys
            }

            val mergedSummaries = (reconciledIncomingSummaries + preservedSummaries)
                .distinctBy { it.cascadeId }
                .sortedWith(compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId })

            val incomingWsKeys = incomingWorkspaces.map(::workspaceCompositeKey).toSet()
            val preservedWorkspaces = prev.workspaces.filter { ws ->
                if (workspaceCompositeKey(ws) in incomingWsKeys) return@filter false
                val key = HostProjectionKey.compute(
                    isCloud = ws.isCloud,
                    instanceId = ws.originInstanceUuid,
                    hostname = ws.originHostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                key !in refreshedWorkspaceHostKeys
            }.toMutableList()

            // Preserve unrefreshed local hosts' 0-conversation projects even when prev.workspaces wasn't populated (e.g., cache hydration)
            val keptWsKeySet = (incomingWorkspaces + preservedWorkspaces).map(::workspaceCompositeKey).toMutableSet()
            for (existingProj in prev.projects) {
                if (existingProj.runtime == ProjectRuntimeTarget.CLOUD || existingProj.isNoProject || existingProj.workspaceUri.isBlank()) {
                    continue
                }
                val projHostKey = HostProjectionKey.compute(
                    isCloud = false,
                    instanceId = existingProj.originInstanceUuid,
                    hostname = existingProj.hostName,
                    fallbackHostId = host.instanceId,
                    fallbackHostName = host.hostname,
                )
                if (projHostKey in refreshedWorkspaceHostKeys) continue
                val candidate = WorkspaceInfo(
                    workspaceUri = existingProj.workspaceUri,
                    displayName = existingProj.name,
                    activeBranch = existingProj.activeBranch,
                    worktrees = existingProj.worktrees,
                    isCloud = false,
                    originInstanceUuid = existingProj.originInstanceUuid,
                    originHostName = existingProj.hostName,
                )
                val ck = workspaceCompositeKey(candidate)
                if (keptWsKeySet.add(ck)) {
                    preservedWorkspaces.add(candidate)
                }
            }

            val mergedWorkspaces = (incomingWorkspaces + preservedWorkspaces).distinctBy(::workspaceCompositeKey)
            val effectiveCloudProjects = if ("cloud" in refreshedWorkspaceHostKeys || incomingCloudProjects.isNotEmpty()) {
                incomingCloudProjects
            } else {
                prev.projects.filter { it.runtime == ProjectRuntimeTarget.CLOUD && !it.isNoProject }
            }
            val (mergedProjects, normalizedSummaries) = reconcileProjects(
                workspaces = mergedWorkspaces,
                summaries = mergedSummaries,
                cloudProjects = effectiveCloudProjects,
                defaultHostName = host.hostname,
                defaultInstanceUuid = host.instanceId,
            )

            committedIncomingIds = incomingIds
            committedMatchedExistingIds = matchedExistingIds
            committedMergedProjects = mergedProjects
            committedNormalizedSummaries = normalizedSummaries
            committedTransitions = transitions

            prev.copy(
                workspaces = mergedWorkspaces,
                projects = mergedProjects,
                summaries = normalizedSummaries,
                lastSyncedAtEpochMs = nowMs,
            )
        }

        if (committedTransitions.isNotEmpty()) {
            onSummaryTransitions?.invoke(committedTransitions, isInitialSync)
        }

        protectedSummaryExpiryMs.update { map ->
            map.filter { (cid, expiry) ->
                cid !in committedIncomingIds && cid !in committedMatchedExistingIds && expiry > nowMs
            }
        }
        recordObservedCloudIds(committedNormalizedSummaries)

        // Persist ONLY refreshed host shards so offline/partial host shards on disk stay intact.
        // Never rewrite shards when a failed/deferred handshake returned empty data.
        val keysToPersist = refreshedSummaryHostKeys + refreshedWorkspaceHostKeys
        if (keysToPersist.isNotEmpty() || incomingWorkspaces.isNotEmpty() || incomingSummaries.isNotEmpty() || incomingCloudProjects.isNotEmpty()) {
            persistShards(host, committedNormalizedSummaries, committedMergedProjects, keysToPersist)
        }
    }

    private fun isUnsentEmptyLocalDraftSummary(summary: CascadeSummary): Boolean {
        if (!isOptimisticLocalDraftId(summary.cascadeId)) return false
        return summary.stepCount <= 0 &&
            summary.status != CortexStepStatus.IN_PROGRESS &&
            summary.status != CortexStepStatus.PENDING &&
            summary.status != CortexStepStatus.ERROR
    }

    @Throws(Throwable::class)
    public suspend fun persistSummaryShard(
        host: RemoteHostInstance?,
        summary: CascadeSummary,
    ) {
        val effectiveHost = host ?: return
        val hostKey = HostProjectionKey.compute(
            isCloud = summary.isCloud,
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
            fallbackHostId = effectiveHost.instanceId,
            fallbackHostName = effectiveHost.hostname,
        )
        val snapshot = _state.value
        persistShards(
            host = effectiveHost,
            summaries = snapshot.summaries,
            projects = snapshot.projects,
            refreshedHostKeys = setOf(hostKey),
        )
    }

    private suspend fun persistShards(
        host: RemoteHostInstance,
        summaries: List<CascadeSummary>,
        projects: List<ProjectWorkspace>,
        refreshedHostKeys: Set<String>,
    ) {
        val summariesByKey = mutableMapOf<String, MutableList<CascadeSummary>>()
        val projectsByKey = mutableMapOf<String, MutableList<ProjectWorkspace>>()
        for (s in summaries) {
            if (isUnsentEmptyLocalDraftSummary(s)) continue
            val k = HostProjectionKey.compute(s.isCloud, s.originInstanceUuid, s.originHostName, host.instanceId, host.hostname)
            summariesByKey.getOrPut(k) { mutableListOf() }.add(s)
        }
        for (p in projects) {
            val k = HostProjectionKey.compute(p.runtime == ProjectRuntimeTarget.CLOUD, p.originInstanceUuid, p.hostName, host.instanceId, host.hostname)
            projectsByKey.getOrPut(k) { mutableListOf() }.add(p)
        }
        val keysToWrite = refreshedHostKeys.ifEmpty { summariesByKey.keys + projectsByKey.keys }
        val now = currentTimeMillis()
        val shards = keysToWrite.map { key ->
            val isCloud = (key == "cloud")
            val rawId = key.removePrefix("host:")
            val hostName = if (isCloud) "Antigravity" else {
                summariesByKey[key]?.firstOrNull()?.originHostName
                    ?: projectsByKey[key]?.firstOrNull()?.hostName
                    ?: host.hostname
            }
            HostProjectionShard(
                hostKey = key,
                instanceId = if (isCloud) null else rawId,
                hostname = hostName,
                isCloud = isCloud,
                summaries = summariesByKey[key].orEmpty(),
                projects = projectsByKey[key].orEmpty(),
                updatedAtEpochMs = now,
            )
        }
        if (shards.isNotEmpty()) {
            projectionStorage.saveHostShards(shards)
        }
    }

    @Throws(Throwable::class)
    public suspend fun persistHostShardForSummary(
        host: RemoteHostInstance?,
        summary: CascadeSummary,
    ) {
        val effectiveHost = host ?: return
        val key = HostProjectionKey.compute(
            isCloud = summary.isCloud,
            instanceId = summary.originInstanceUuid,
            hostname = summary.originHostName,
            fallbackHostId = effectiveHost.instanceId,
            fallbackHostName = effectiveHost.hostname,
        )
        val snapshot = _state.value
        persistShards(
            host = effectiveHost,
            summaries = snapshot.summaries,
            projects = snapshot.projects,
            refreshedHostKeys = setOf(key),
        )
    }

    private fun computeRefreshedHostKeys(
        host: RemoteHostInstance,
        availableInstances: List<Pair<String, Boolean>>,
        hasCloudData: Boolean,
        hostOnline: Boolean,
        succeededInstanceUuids: Set<String> = emptySet(),
        initialSyncCompleted: Boolean = true,
        hasLocalIncomingData: Boolean = true,
    ): Set<String> {
        if (!initialSyncCompleted) return emptySet()
        val keys = mutableSetOf<String>()
        if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
            if (succeededInstanceUuids.isNotEmpty()) {
                for (uuid in succeededInstanceUuids) {
                    if (uuid.isNotEmpty() && uuid != "unpaired") {
                        keys.add("host:$uuid")
                    }
                }
            } else if (hasLocalIncomingData) {
                for ((uuid, reachable) in availableInstances) {
                    if (reachable) keys.add("host:$uuid")
                }
                if (hostOnline && host.instanceId.isNotEmpty() && host.instanceId != "unpaired") {
                    keys.add("host:${host.instanceId}")
                }
            }
        } else if (hostOnline || succeededInstanceUuids.isNotEmpty() || hasLocalIncomingData) {
            keys.add(HostProjectionKey.compute(false, host.instanceId, host.hostname, host.instanceId, host.hostname))
        }
        if (hasCloudData) keys.add("cloud")
        return keys
    }

    private fun reconcileProjects(
        workspaces: List<WorkspaceInfo>,
        summaries: List<CascadeSummary>,
        cloudProjects: List<ProjectWorkspace>,
        defaultHostName: String,
        defaultInstanceUuid: String? = null,
    ): Pair<List<ProjectWorkspace>, List<CascadeSummary>> {
        val byId = linkedMapOf<String, ProjectWorkspace>()
        val keyToProjectId = mutableMapOf<String, String>()

        fun allocateProjectId(
            baseName: String,
            isCloud: Boolean,
            originUuid: String?,
            originHostName: String?,
        ): String {
            if (!byId.containsKey(baseName)) return baseName
            if (isCloud) {
                val cloudId = "cloud:$baseName"
                if (!byId.containsKey(cloudId)) return cloudId
            }
            val hostKey = originUuid?.takeIf { it.isNotBlank() }
                ?: originHostName?.takeIf { it.isNotBlank() }
                ?: defaultInstanceUuid?.takeIf { it.isNotBlank() }
                ?: defaultHostName
            return if (isCloud) "cloud:$baseName" else "host:$hostKey:$baseName"
        }

        fun dedupeKey(
            name: String,
            isCloud: Boolean,
            originUuid: String?,
            originHostName: String?,
            workspaceUri: String,
        ): String {
            val scopeKey = if (isCloud) {
                "cloud"
            } else {
                originUuid?.takeIf { it.isNotBlank() }
                    ?: originHostName?.takeIf { it.isNotBlank() }
                    ?: defaultHostName
            }
            val normalizedUri = workspaceUri.trim().lowercase()
            return if (normalizedUri.isNotEmpty()) "$scopeKey|uri|$normalizedUri" else "$scopeKey|name|${name.lowercase()}"
        }

        for (cp in cloudProjects) {
            if (cp.isNoProject) continue
            val key = dedupeKey(cp.name, true, cp.originInstanceUuid, "Cloud", cp.workspaceUri)
            if (!keyToProjectId.containsKey(key)) {
                val id = if (cp.id.isNotBlank() && !byId.containsKey(cp.id)) cp.id else allocateProjectId(cp.name, true, cp.originInstanceUuid, "Cloud")
                byId[id] = cp.copy(id = id, runtime = ProjectRuntimeTarget.CLOUD, hostName = "Cloud")
                keyToProjectId[key] = id
            }
        }

        for (ws in workspaces) {
            val baseName = ws.displayName.ifBlank { ws.workspaceUri }
            if (AntigravityCloudDetector.isNoProjectSlug(baseName) ||
                AntigravityCloudDetector.isGenericContainerUri(ws.workspaceUri) ||
                AntigravityCloudDetector.isPlaygroundScratchUri(ws.workspaceUri)
            ) {
                continue
            }
            val isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceUri(ws.workspaceUri)
            val resolvedHost = if (isCloud) "Cloud" else (ws.originHostName?.takeIf { it.isNotBlank() } ?: defaultHostName)
            val resolvedUuid = ws.originInstanceUuid?.takeIf { it.isNotBlank() } ?: if (isCloud) null else defaultInstanceUuid
            val key = dedupeKey(baseName, isCloud, resolvedUuid, resolvedHost, ws.workspaceUri)
            if (keyToProjectId.containsKey(key)) continue
            if (!isCloud && !ws.localProjectId.isNullOrBlank()) {
                val existingByLocalId = byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime != ProjectRuntimeTarget.CLOUD &&
                        existing.localProjectId.equals(ws.localProjectId, ignoreCase = true) &&
                        (resolvedUuid.isNullOrBlank() || existing.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid == resolvedUuid)
                }
                if (existingByLocalId != null) {
                    keyToProjectId[key] = existingByLocalId.id
                    continue
                }
            }
            val id = allocateProjectId(baseName, isCloud, resolvedUuid, resolvedHost)
            if (!byId.containsKey(id)) {
                byId[id] = ProjectWorkspace(
                    id = id,
                    name = baseName,
                    pathDisplay = ws.workspaceUri.removePrefix("file://"),
                    workspaceUri = ws.workspaceUri,
                    runtime = if (isCloud) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = resolvedHost,
                    activeBranch = ws.activeBranch,
                    worktrees = ws.worktrees,
                    localProjectId = if (!isCloud) ws.localProjectId else null,
                    originInstanceUuid = resolvedUuid,
                )
            }
            keyToProjectId[key] = id
        }

        val normalizedSummaries = summaries.map { s ->
            val sanitizedCloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(s.cloudProjectId)
            val cleanedUri = if (AntigravityCloudDetector.isGenericContainerUri(s.workspaceUri)) "" else s.workspaceUri
            val matchedByCloudId = sanitizedCloudProjectId?.let { cpid ->
                byId.values.firstOrNull { existing ->
                    !existing.isNoProject && (
                        existing.cloudProjectId.equals(cpid, ignoreCase = true) ||
                            existing.id.equals(cpid, ignoreCase = true)
                    )
                }
            }
            if (matchedByCloudId != null) {
                return@map s.copy(
                    isCloud = true,
                    projectSlug = matchedByCloudId.id,
                    workspaceUri = matchedByCloudId.workspaceUri.ifEmpty { cleanedUri },
                    cloudProjectId = matchedByCloudId.cloudProjectId ?: matchedByCloudId.id,
                    localProjectId = null,
                    originHostName = "Antigravity",
                )
            }

            if (!s.isCloud && !s.localProjectId.isNullOrBlank()) {
                val matchedLocalById = byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime != ProjectRuntimeTarget.CLOUD &&
                        existing.localProjectId.equals(s.localProjectId, ignoreCase = true) &&
                        (s.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid.isNullOrBlank() || existing.originInstanceUuid == s.originInstanceUuid)
                }
                if (matchedLocalById != null) {
                    return@map s.copy(
                        isCloud = false,
                        projectSlug = matchedLocalById.id,
                        workspaceUri = matchedLocalById.workspaceUri.ifBlank { cleanedUri },
                        branchName = s.branchName.ifBlank { matchedLocalById.activeBranch },
                        cloudProjectId = null,
                        localProjectId = matchedLocalById.localProjectId ?: s.localProjectId,
                    )
                }
            }

            val rawSlug = s.projectSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
            val strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
            val isScratch = AntigravityCloudDetector.isPlaygroundScratchUri(cleanedUri)
            val isSyntheticUuidOnly = AntigravityCloudDetector.isStandardHyphenatedUuid(strippedSlug) &&
                (cleanedUri.isEmpty() || AntigravityCloudDetector.isSyntheticUuidCloudUri(cleanedUri))
            val isUnmatchedUuidCloudOnly = sanitizedCloudProjectId != null &&
                AntigravityCloudDetector.isStandardHyphenatedUuid(sanitizedCloudProjectId) &&
                (AntigravityCloudDetector.isNoProjectSlug(strippedSlug) || isSyntheticUuidOnly)
            val isNoProj = isUnmatchedUuidCloudOnly ||
                isSyntheticUuidOnly ||
                ((sanitizedCloudProjectId == null) &&
                    (AntigravityCloudDetector.isNoProjectSlug(strippedSlug) || isScratch))
            val baseName = if (isNoProj) {
                AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
            } else {
                strippedSlug.ifBlank { AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME }
            }
            val effectiveWorkspaceUri = if (isNoProj) "" else cleanedUri
            val effectiveBranch = if (isNoProj) "" else s.branchName
            val resolvedHost = if (s.isCloud) "Cloud" else (s.originHostName?.takeIf { it.isNotBlank() } ?: defaultHostName)
            val resolvedUuid = s.originInstanceUuid?.takeIf { it.isNotBlank() } ?: if (s.isCloud) null else defaultInstanceUuid
            val key = dedupeKey(baseName, s.isCloud, resolvedUuid, resolvedHost, effectiveWorkspaceUri)

            val matchedProjectId = (if (!isNoProj && sanitizedCloudProjectId != null) {
                byId.values.firstOrNull { existing ->
                    !existing.isNoProject &&
                        existing.runtime == ProjectRuntimeTarget.CLOUD &&
                        (existing.cloudProjectId == sanitizedCloudProjectId || existing.id == sanitizedCloudProjectId)
                }?.id
            } else {
                null
            })
                ?: keyToProjectId[key]
                ?: byId.values.firstOrNull { existing ->
                    (if (isNoProj) existing.isNoProject else existing.name.equals(baseName, ignoreCase = true)) &&
                        (existing.runtime == ProjectRuntimeTarget.CLOUD) == s.isCloud &&
                        (s.isCloud || existing.originInstanceUuid == resolvedUuid || existing.hostName == resolvedHost)
                }?.id
                ?: run {
                    val id = allocateProjectId(baseName, s.isCloud, resolvedUuid, resolvedHost)
                    if (!byId.containsKey(id)) {
                        byId[id] = ProjectWorkspace(
                            id = id,
                            name = baseName,
                            pathDisplay = if (isNoProj) {
                                if (s.isCloud) "Antigravity Cloud · Recents" else "Recents · $resolvedHost"
                            } else {
                                effectiveWorkspaceUri.removePrefix("file://").ifBlank { baseName }
                            },
                            workspaceUri = effectiveWorkspaceUri,
                            runtime = if (s.isCloud) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = resolvedHost,
                            activeBranch = effectiveBranch,
                            worktrees = if (isNoProj) emptyList() else listOf(s.branchName.ifBlank { "main" }),
                            cloudProjectId = if (isNoProj) null else sanitizedCloudProjectId,
                            localProjectId = if (isNoProj || s.isCloud) null else s.localProjectId,
                            originInstanceUuid = resolvedUuid,
                        )
                    }
                    keyToProjectId[key] = id
                    id
                }

            if (!isNoProj && !s.isCloud && !s.localProjectId.isNullOrBlank()) {
                val existingProj = byId[matchedProjectId]
                if (existingProj != null && existingProj.localProjectId.isNullOrBlank()) {
                    byId[matchedProjectId] = existingProj.copy(localProjectId = s.localProjectId)
                }
            }

            val finalUri = if (isNoProj && !isScratch) "" else cleanedUri
            val finalCloudProjectId = if (isNoProj && !isUnmatchedUuidCloudOnly) null else sanitizedCloudProjectId
            val finalLocalProjectId = if (s.isCloud) null else s.localProjectId
            if (s.projectSlug == matchedProjectId &&
                s.workspaceUri == finalUri &&
                s.branchName == effectiveBranch &&
                s.cloudProjectId == finalCloudProjectId &&
                s.localProjectId == finalLocalProjectId
            ) {
                s
            } else {
                s.copy(
                    projectSlug = matchedProjectId,
                    workspaceUri = finalUri,
                    branchName = effectiveBranch,
                    cloudProjectId = finalCloudProjectId,
                    localProjectId = finalLocalProjectId,
                )
            }
        }
        val (unassignedProjects, namedProjects) = byId.values.partition { it.isNoProject }
        return (namedProjects + unassignedProjects) to normalizedSummaries
    }

    private fun normalizeStreamSummaryAgainstProjects(
        summary: CascadeSummary,
        projects: List<ProjectWorkspace>,
    ): CascadeSummary {
        if (projects.isEmpty()) return summary
        if (summary.isCloud) {
            val cpid = AntigravityCloudDetector.nonSentinelCloudProjectId(summary.cloudProjectId) ?: return summary
            val matchedCloud = projects.firstOrNull { proj ->
                !proj.isNoProject &&
                    proj.runtime == ProjectRuntimeTarget.CLOUD &&
                    (proj.cloudProjectId.equals(cpid, ignoreCase = true) || proj.id.equals(cpid, ignoreCase = true))
            } ?: return summary
            return summary.copy(
                projectSlug = matchedCloud.id,
                workspaceUri = matchedCloud.workspaceUri.ifBlank { summary.workspaceUri },
                branchName = summary.branchName.ifBlank { matchedCloud.activeBranch },
                cloudProjectId = matchedCloud.cloudProjectId ?: matchedCloud.id,
            )
        }
        val lpid = summary.localProjectId?.trim()?.takeIf { it.isNotEmpty() } ?: return summary
        val matchedLocal = projects.firstOrNull { proj ->
            !proj.isNoProject &&
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                proj.localProjectId.equals(lpid, ignoreCase = true) &&
                (summary.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid.isNullOrBlank() || proj.originInstanceUuid == summary.originInstanceUuid)
        } ?: return summary
        return summary.copy(
            projectSlug = matchedLocal.id,
            workspaceUri = matchedLocal.workspaceUri.ifBlank { summary.workspaceUri },
            branchName = summary.branchName.ifBlank { matchedLocal.activeBranch },
            localProjectId = matchedLocal.localProjectId ?: lpid,
        )
    }

    private fun isMisclassifiedLocalSummary(
        existing: CascadeSummary,
        incoming: CascadeSummary,
    ): Boolean {
        if (incoming.isCloud) return false
        val incomingLocalId = incoming.localProjectId?.trim()?.takeIf { it.isNotEmpty() }
        val existingCloudId = existing.cloudProjectId?.trim()?.takeIf { it.isNotEmpty() }
        if (incomingLocalId != null && existingCloudId != null && incomingLocalId.equals(existingCloudId, ignoreCase = true)) {
            return true
        }
        return '/' !in existing.cascadeId &&
            !existing.originInstanceUuid.isNullOrBlank() &&
            AntigravityCloudDetector.isSyntheticUuidCloudUri(existing.workspaceUri, matchingId = existingCloudId)
    }

    /**
     * Disk-cached host projections capture whatever transient `IN_PROGRESS`/`PENDING` state existed
     * at last persist time. On cold hydration before any live host responds, demote those transient
     * statuses to `UNSPECIFIED` (`IDLE`) so offline hosts or rotated legacy shards never resurrect
     * phantom running tasks in the sidebar or Live Activity / Live Updates. Online hosts immediately
     * restore real live `IN_PROGRESS` status on handshake/sync.
     */
    private fun demoteTransientCachedStatus(summary: CascadeSummary): CascadeSummary {
        if (summary.status != CortexStepStatus.IN_PROGRESS && summary.status != CortexStepStatus.PENDING) {
            return summary
        }
        return summary.copy(
            status = CortexStepStatus.UNSPECIFIED,
            statusSubtitle = JsonStepAndSummaryDecoder.buildLiveStatusSubtitle(
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = summary.stepCount,
                isUnread = summary.isUnread,
            ),
        )
    }

    private fun healCachedLocalShardSummary(
        summary: CascadeSummary,
        knownCloudProjectIds: Set<String>,
    ): CascadeSummary {
        if ('/' in summary.cascadeId) return summary
        val cpid = summary.cloudProjectId?.trim()?.takeIf { it.isNotEmpty() } ?: return summary
        if (!AntigravityCloudDetector.isStandardHyphenatedUuid(cpid)) return summary
        if (cpid.lowercase() in knownCloudProjectIds) return summary
        val hasSyntheticUri = summary.workspaceUri.isBlank() ||
            AntigravityCloudDetector.isSyntheticUuidCloudUri(summary.workspaceUri, matchingId = cpid)
        if (!hasSyntheticUri) return summary
        return summary.copy(
            isCloud = false,
            localProjectId = summary.localProjectId ?: cpid,
            cloudProjectId = null,
            workspaceUri = "",
            projectSlug = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            branchName = "",
        )
    }
}
