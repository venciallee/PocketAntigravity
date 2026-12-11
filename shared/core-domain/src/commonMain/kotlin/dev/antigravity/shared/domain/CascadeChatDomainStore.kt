package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ConversationTurnSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.StructuredQuestionStepItem
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.deriveLocalRevertFilePreviews
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.InteractionBuilder
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.Throws
import kotlin.random.Random

public object OutboxRetryPolicy {
    public val BACKOFF_DELAYS_MS: List<Long> = listOf(2_000L, 5_000L, 12_000L, 25_000L)
    public const val MAX_AUTO_RETRIES: Int = 4
    public const val STALE_OUTBOX_TTL_MS: Long = 120_000L
}

@Serializable
public data class FailedSendRequest(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val message: String,
    public val workspaceUri: String = "",
    public val attachments: List<ComposerAttachmentChip> = emptyList(),
    public val modelId: String = "MODEL_PLACEHOLDER_M37",
    public val effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
    public val mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    public val agentPersona: String = "Default",
    public val isCloud: Boolean = false,
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val instanceUuidOverride: String? = null,
    public val isOptimisticDraft: Boolean = false,
    public val isModelAlias: Boolean = false,
    public val knownStepCount: Int = 0,
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val errorMessage: String = "Failed to send message",
    public val attemptCount: Int = 0,
    public val failedAtEpochMs: Long = currentTimeMillis(),
    public val clientMessageId: String? = null,
)

public data class OutboxRetryStatus(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val attemptCount: Int,
    public val maxAttempts: Int = OutboxRetryPolicy.MAX_AUTO_RETRIES,
    public val nextRetryAtEpochMs: Long = 0L,
    public val isRetryingNow: Boolean = false,
    public val lastErrorMessage: String? = null,
)

public data class CascadeChatState(
    public val activeCascadeId: String = "",
    public val stepsByCascadeId: Map<String, List<CascadeStep>> = emptyMap(),
    public val displayItemsByCascadeId: Map<String, List<CascadeDisplayItem>> = emptyMap(),
    public val isLoadingSteps: Boolean = false,
    public val isSyncingLatestSteps: Boolean = false,
    public val stepLoadErrorText: String? = null,
    public val pendingOutboxCount: Int = 0,
    public val lastDispatchedInteraction: CascadeUserInteractionPayload? = null,
    public val structuredQuestions: List<StructuredQuestionStepItem> = emptyList(),
    public val activeQuestionStepIndex: Int = 1,
    public val expandedThinkingStepIds: Set<String> = emptySet(),
    public val expandedEvidenceGroupIds: Set<String> = emptySet(),
    public val expandedStepPlanGroupIds: Set<String> = emptySet(),
    public val draftInputText: String = "",
    public val homeDraftInputText: String = "",
    public val draftsByCascadeId: Map<String, String> = emptyMap(),
    public val pendingDraftConversation: PendingDraftConversation? = null,
    public val composerWorkflowCommand: String? = null,
    public val lastFailedSendByCascadeId: Map<String, FailedSendRequest> = emptyMap(),
    public val retryingOutboxByCascadeId: Map<String, OutboxRetryStatus> = emptyMap(),
    public val lastMigratedCascadeIds: Map<String, String> = emptyMap(),
    public val inFlightForegroundSyncCascadeIds: Set<String> = emptySet(),
    public val stepFeedbackByStepId: Map<String, MessageFeedbackKind> = emptyMap(),
    public val pendingOptimisticStepIndicesByCascadeId: Map<String, Set<Int>> = emptyMap(),
    public val isForkingConversation: Boolean = false,
    public val forkProgressTarget: ForkConversationTarget? = null,
    public val forkWarningText: String? = null,
    public val pendingSubagentWaitingStepsByCascadeId: Map<String, List<CascadeStep>> = emptyMap(),
    public val submittingApprovalKeys: Set<String> = emptySet(),
    public val approvalFailureByKey: Map<String, String> = emptyMap(),
    public val timelineRevisionByCascadeId: Map<String, Long> = emptyMap(),
) {
    public val activeTimelineRevision: Long
        get() = timelineRevisionByCascadeId[activeCascadeId] ?: 0L
    public fun isPendingOptimisticStep(cascadeId: String, stepIndex: Int): Boolean =
        pendingOptimisticStepIndicesByCascadeId[cascadeId]?.contains(stepIndex) == true
    public val activeSteps: List<CascadeStep>
        get() = stepsByCascadeId[activeCascadeId].orEmpty()

    public val activeSubagentWaitingSteps: List<CascadeStep>
        get() = pendingSubagentWaitingStepsByCascadeId[activeCascadeId]
            .orEmpty()
            .filter { it.isWaitingForUser }

    public fun pendingWaitingStepsFor(cascadeId: String): List<CascadeStep> {
        val merged = linkedMapOf<String, CascadeStep>()
        val unconfirmedIndices = pendingOptimisticStepIndicesByCascadeId[cascadeId].orEmpty()
        for (step in CascadeStep.activeMainWaitingSteps(stepsByCascadeId[cascadeId].orEmpty(), unconfirmedIndices)) {
            merged[step.waitingInteractionKey] = step
        }
        for (step in pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()) {
            if (step.isWaitingForUser) merged[step.waitingInteractionKey] = step
        }
        return merged.values.toList()
    }

    public val activePendingWaitingSteps: List<CascadeStep>
        get() = pendingWaitingStepsFor(activeCascadeId)

    public val activePendingWaitingStep: CascadeStep?
        get() = activePendingWaitingSteps.lastOrNull()

    public val steps: List<CascadeStep>
        get() = activeSteps

    public val activeDisplayItems: List<CascadeDisplayItem>
        get() = displayItemsByCascadeId[activeCascadeId].orEmpty()

    public val activeFailedSend: FailedSendRequest?
        get() = lastFailedSendByCascadeId[activeCascadeId]

    public val activeRetryingOutbox: OutboxRetryStatus?
        get() = retryingOutboxByCascadeId[activeCascadeId]

    public fun feedbackForStep(stepId: String): MessageFeedbackKind? =
        stepFeedbackByStepId[stepId]

    public fun isSubmittingApproval(cascadeId: String, step: CascadeStep): Boolean =
        approvalStateKey(cascadeId, step) in submittingApprovalKeys

    public fun approvalFailureMessage(cascadeId: String, step: CascadeStep): String? =
        approvalFailureByKey[approvalStateKey(cascadeId, step)]

    public fun draftForCascade(cascadeId: String): String {
        val key = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        return if (key.isEmpty()) "" else draftsByCascadeId[key].orEmpty()
    }

    public companion object {
        public fun approvalStateKey(cascadeId: String, step: CascadeStep): String =
            "$cascadeId|${step.waitingInteractionKey}"
    }
}

public data class SendMessageOutcome(
    public val resolvedCascadeId: String,
    public val dispatchedLive: Boolean,
    public val queuedInOutbox: Boolean,
    public val errorMessage: String? = null,
    public val hostOfflineDetected: Boolean = false,
)

public data class OutboxReplayResult(
    public val replayedCount: Int,
    public val migratedCascadeIds: Map<String, String> = emptyMap(),
)

/**
 * Shared KMP message-list & PC-side core interaction store (`StateFlow<CascadeChatState>`).
 *
 * Owns:
 * - Trajectory step fetching (Binary-first Protobuf + adaptive JSON ceiling discovery) + disk caching
 * - `CascadeDisplayItem.buildDisplayItems` evidence grouping
 * - Markdown AST parsing cache (`AntigravityMarkdownParser`)
 * - Durable Outbox message send & offline replay (`StartCascade` + `SendUserCascadeMessage`)
 * - Authoritative `HandleCascadeUserInteraction` approval/rejection (`InteractionBuilder`)
 * - Active turn cancellation (`CancelCascadeInvocation`), structured questions, and draft/expansion state
 */
public class CascadeChatDomainStore(
    private val projectionStorage: ProjectionStoragePort,
    private val preferencesStore: KeyValuePreferencesStore = InMemoryPreferencesStore(),
    private val onCapabilityError: (String) -> Unit = {},
    private val onActiveCascadeChanged: ((String) -> Unit)? = null,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state: MutableStateFlow<CascadeChatState> = run {
        val (persistedHome, persistedConversations) = loadPersistedDrafts(preferencesStore)
        MutableStateFlow(
            CascadeChatState(
                homeDraftInputText = persistedHome,
                draftsByCascadeId = persistedConversations,
            )
        )
    }
    public val state: StateFlow<CascadeChatState> = _state.asStateFlow()

    public var isVerificationMode: Boolean = false

    private data class SyncedTrajectoryMarker(
        val stepCount: Int,
        val summaryUpdatedAtEpochMs: Long,
        val validatedAtEpochMs: Long = currentTimeMillis(),
    )

    internal var stepCacheSoftTtlMs: Long = DEFAULT_STEP_CACHE_SOFT_TTL_MS

    private data class PendingOptimisticUserTurn(
        val id: String,
        val baselineMaxStepIndex: Int,
        val normalizedPrompt: String,
        val isBrandNewSession: Boolean,
        val step: CascadeStep,
        val expiresAtEpochMs: Long,
    )

    private val markdownCache = linkedMapOf<String, List<MarkdownBlock>>()
    private val outboxMutex = Mutex()
    private val inFlightOutboxIds = mutableSetOf<String>()
    private val fetchMutex = Mutex()
    private val inFlightStepFetches = linkedMapOf<String, CompletableDeferred<List<CascadeStep>>>()
    private val draftPersistenceScope = CoroutineScope(
        SupervisorJob() + workDispatcher + CoroutineExceptionHandler { _, _ -> },
    )
    private var draftPersistJob: Job? = null
    private var pendingDraftPersist: Pair<String, Map<String, String>>? = null
    internal var draftPersistDebounceMs: Long = 400L
    private val activeSyncGenerationByCascadeId = MutableStateFlow<Map<String, Long>>(emptyMap())
    private var nextSyncGeneration: Long = 0L
    private var nextTimelineRevision: Long = 0L
    private var activePeekHydrationJob: Job? = null
    private val syncedMarkersByCascadeId = MutableStateFlow<Map<String, SyncedTrajectoryMarker>>(emptyMap())
    private val pendingOptimisticTurnsByCascadeId =
        MutableStateFlow<Map<String, List<PendingOptimisticUserTurn>>>(emptyMap())
    private val confirmedServerStepsByCascadeId =
        MutableStateFlow<Map<String, List<CascadeStep>>>(emptyMap())

    public fun isUnsentLocalNewConversation(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return true
        if (!isOptimisticLocalDraftId(cascadeId)) return false
        val current = _state.value
        if (current.lastFailedSendByCascadeId.containsKey(cascadeId)) return false
        if (current.retryingOutboxByCascadeId.containsKey(cascadeId)) return false
        return current.stepsByCascadeId[cascadeId].isNullOrEmpty()
    }

    public fun setActiveCascade(
        cascadeId: String,
        markLoadingIfEmpty: Boolean = false,
        markSyncingLatest: Boolean = false,
    ) {
        if (canonicalDraftKey(_state.value.activeCascadeId) != canonicalDraftKey(cascadeId)) {
            flushPendingDraftPersistence()
        }
        onActiveCascadeChanged?.invoke(cascadeId)
        activePeekHydrationJob?.cancel()
        activePeekHydrationJob = null
        val rawPeekedSteps = if (cascadeId.isNotBlank() && _state.value.stepsByCascadeId[cascadeId].isNullOrEmpty()) {
            projectionStorage.peekCachedSteps(cascadeId)?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        // For large cached histories (> 40 steps) outside verification mode, offload step sanitization
        // and `buildDisplayItems` to `workDispatcher` so tapping a conversation in the drawer never
        // blocks the UI click / drawer-close transition frame.
        val shouldDeferPeekBuild = rawPeekedSteps != null && !isVerificationMode && rawPeekedSteps.size > 40
        val peekedSteps = if (shouldDeferPeekBuild) {
            null
        } else {
            rawPeekedSteps?.map { it.sanitizingLegacyCorruptedMcpStep() }
        }
        val peekedDisplayItems = peekedSteps?.let { CascadeDisplayItem.buildDisplayItems(it) }
        val peekRevision = if (!peekedSteps.isNullOrEmpty()) (++nextTimelineRevision) else 0L
        _state.update { prev ->
            val existingInState = prev.stepsByCascadeId[cascadeId]
            val hydratedStepsMap = if (existingInState.isNullOrEmpty() && !peekedSteps.isNullOrEmpty()) {
                prev.stepsByCascadeId + (cascadeId to peekedSteps)
            } else {
                prev.stepsByCascadeId
            }
            val hydratedDisplayMap = if (existingInState.isNullOrEmpty() && !peekedDisplayItems.isNullOrEmpty()) {
                prev.displayItemsByCascadeId + (cascadeId to peekedDisplayItems)
            } else {
                prev.displayItemsByCascadeId
            }
            val hydratedRevisionMap = if (existingInState.isNullOrEmpty() && peekRevision > 0L) {
                prev.timelineRevisionByCascadeId + (cascadeId to peekRevision)
            } else {
                prev.timelineRevisionByCascadeId
            }
            val hasCachedSteps = !hydratedStepsMap[cascadeId].isNullOrEmpty()
            val isDraft = isOptimisticLocalDraftId(cascadeId)
            val nextLoading = when {
                hasCachedSteps || isDraft -> false
                markLoadingIfEmpty && cascadeId.isNotBlank() -> true
                else -> prev.activeCascadeId == cascadeId && prev.isLoadingSteps
            }
            val nextSyncingLatest = when {
                isDraft || cascadeId.isBlank() -> false
                markSyncingLatest -> true
                else -> prev.activeCascadeId == cascadeId && prev.isSyncingLatestSteps
            }
            val failedForTarget = prev.lastFailedSendByCascadeId[cascadeId]
            val nextErrorText = when {
                failedForTarget != null -> formatSendBannerMessage(failedForTarget.errorMessage)
                prev.activeCascadeId == cascadeId -> prev.stepLoadErrorText
                else -> null
            }
            val clearPendingDraft = cascadeId.isNotBlank() && prev.pendingDraftConversation != null
            val prevKey = canonicalDraftKey(prev.activeCascadeId)
            val nextKey = canonicalDraftKey(cascadeId)
            val shouldSwitchDraft = prevKey != nextKey || clearPendingDraft
            val nextDraftText = if (shouldSwitchDraft) {
                if (nextKey.isEmpty()) "" else prev.draftsByCascadeId[nextKey].orEmpty()
            } else {
                prev.draftInputText
            }
            prev.copy(
                activeCascadeId = cascadeId,
                stepsByCascadeId = hydratedStepsMap,
                displayItemsByCascadeId = hydratedDisplayMap,
                timelineRevisionByCascadeId = hydratedRevisionMap,
                isLoadingSteps = nextLoading,
                isSyncingLatestSteps = nextSyncingLatest,
                stepLoadErrorText = nextErrorText,
                draftInputText = nextDraftText,
                pendingDraftConversation = if (clearPendingDraft) null else prev.pendingDraftConversation,
                composerWorkflowCommand = if (clearPendingDraft) null else prev.composerWorkflowCommand,
            )
        }
        if (shouldDeferPeekBuild && rawPeekedSteps != null) {
            val targetCid = cascadeId
            activePeekHydrationJob = draftPersistenceScope.launch {
                val sanitized = CascadeStep.canonicalizeSteps(rawPeekedSteps.map { it.sanitizingLegacyCorruptedMcpStep() })
                val built = CascadeDisplayItem.buildDisplayItems(sanitized)
                val rev = ++nextTimelineRevision
                _state.update { prev ->
                    if (!prev.stepsByCascadeId[targetCid].isNullOrEmpty()) {
                        prev
                    } else {
                        prev.copy(
                            stepsByCascadeId = prev.stepsByCascadeId + (targetCid to sanitized),
                            displayItemsByCascadeId = prev.displayItemsByCascadeId + (targetCid to built),
                            timelineRevisionByCascadeId = prev.timelineRevisionByCascadeId + (targetCid to rev),
                            isLoadingSteps = if (prev.activeCascadeId == targetCid) false else prev.isLoadingSteps,
                        )
                    }
                }
            }
        }
    }

    /**
     * Hydrates persisted failed-send records and pending outbox entries from [projectionStorage]
     * on cold launch. Any outbox entry that already reached [OutboxRetryPolicy.MAX_AUTO_RETRIES]
     * or exceeded [OutboxRetryPolicy.STALE_OUTBOX_TTL_MS] while the app was closed is promoted
     * straight into a persisted [FailedSendRequest] so stale prompts never fire silently hours later.
     *
     * Returns `true` if fresh pending outbox entries remain and should resume exponential backoff.
     */
    @Throws(Throwable::class)
    public suspend fun hydratePersistedDeliveryState(nowMs: Long = currentTimeMillis()): Boolean =
        withContext(workDispatcher) {
        val persistedFailed = projectionStorage.loadFailedSends()
        val failedMap = linkedMapOf<String, FailedSendRequest>()
        for (req in persistedFailed) {
            if (req.cascadeId.isNotBlank()) {
                failedMap[req.cascadeId] = req
            }
        }
        val pending = projectionStorage.loadPendingOutbox()
        val activeRetrying = linkedMapOf<String, OutboxRetryStatus>()
        var freshPendingCount = 0
        for (entry in pending) {
            if (entry.kind != OutboxPayloadKind.USER_MESSAGE || entry.messageText.isNullOrBlank()) {
                projectionStorage.removeOutbox(entry.id)
                continue
            }
            val isExhausted = entry.retryCount >= OutboxRetryPolicy.MAX_AUTO_RETRIES
            val isStaleAfterRestart = entry.createdAtEpochMs > 0L &&
                (nowMs - entry.createdAtEpochMs) > OutboxRetryPolicy.STALE_OUTBOX_TTL_MS
            if (isExhausted || isStaleAfterRestart) {
                projectionStorage.removeOutbox(entry.id)
                entry.stepIndex?.let { markStepQueued(entry.cascadeId, it, queued = false) }
                val reason = when {
                    !entry.lastErrorMessage.isNullOrBlank() -> entry.lastErrorMessage
                    isStaleAfterRestart -> "Send timed out while app was closed"
                    else -> "Host offline (failed after ${OutboxRetryPolicy.MAX_AUTO_RETRIES} retries)"
                }
                val promoted = FailedSendRequest(
                    cascadeId = entry.cascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    message = entry.messageText,
                    workspaceUri = entry.workspaceUri,
                    attachments = entry.attachments,
                    modelId = entry.modelId ?: "MODEL_PLACEHOLDER_M37",
                    effort = entry.effort ?: ThinkingEffortLevel.HIGH,
                    mode = entry.mode ?: CascadeExecutionMode.PLANNING,
                    agentPersona = entry.agentPersona,
                    isCloud = entry.isCloud,
                    cloudProjectId = entry.cloudProjectId,
                    localProjectId = entry.localProjectId,
                    permissionPreset = entry.permissionPreset,
                    instanceUuidOverride = entry.instanceUuidOverride,
                    isOptimisticDraft = entry.isOptimisticDraft || isOptimisticLocalDraftId(entry.cascadeId),
                    isModelAlias = entry.isModelAlias,
                    knownStepCount = entry.knownStepCount,
                    deliveryStrategy = entry.deliveryStrategy,
                    errorMessage = reason,
                    attemptCount = maxOf(entry.retryCount, OutboxRetryPolicy.MAX_AUTO_RETRIES),
                    failedAtEpochMs = nowMs,
                    clientMessageId = entry.clientMessageId,
                )
                projectionStorage.saveFailedSend(promoted)
                failedMap[entry.cascadeId] = promoted
            } else {
                freshPendingCount += 1
                activeRetrying[entry.cascadeId] = OutboxRetryStatus(
                    cascadeId = entry.cascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    attemptCount = entry.retryCount,
                    maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                    nextRetryAtEpochMs = entry.nextRetryAtEpochMs,
                    isRetryingNow = false,
                    lastErrorMessage = entry.lastErrorMessage,
                )
            }
        }
        val cidsToWarm = (failedMap.keys + activeRetrying.keys).distinct()
        for (cid in cidsToWarm) {
            var steps = _state.value.stepsByCascadeId[cid].orEmpty()
            if (steps.isEmpty()) {
                val cached = projectionStorage.loadSteps(cid)
                if (cached.isNotEmpty()) {
                    putSteps(cid, cached)
                    steps = cached
                }
            }
            val failed = failedMap[cid]
            if (failed != null) {
                val existingStep = steps.lastOrNull {
                    it.type == CortexStepType.USER_INPUT &&
                        (it.stepIndex == failed.stepIndex || it.userInput == failed.message)
                }
                val stepToPreserve = existingStep ?: CascadeStep(
                    cascadeId = cid,
                    stepIndex = maxOf(failed.stepIndex, (steps.maxOfOrNull { it.stepIndex } ?: -1) + 1),
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = failed.failedAtEpochMs,
                    userInput = failed.message,
                    attachedMentions = failed.attachments.map { it.label },
                    isQueuedInOutbox = false,
                    deliveryStrategy = failed.deliveryStrategy,
                    recordedExecutionMode = failed.mode,
                    recordedModelId = failed.modelId,
                )
                if (existingStep == null) {
                    val nextSteps = steps + stepToPreserve
                    putSteps(cid, nextSteps)
                    projectionStorage.saveSteps(cid, nextSteps)
                }
                val baselineIdx = maxOf(-1, stepToPreserve.stepIndex - 1)
                pendingOptimisticTurnsByCascadeId.update { prev ->
                    val existingPending = prev[cid].orEmpty()
                    if (existingPending.any { it.step.stepIndex == stepToPreserve.stepIndex }) {
                        prev
                    } else {
                        prev + (cid to (existingPending + PendingOptimisticUserTurn(
                            id = "hydrated-fail-${cid}-${stepToPreserve.stepIndex}",
                            baselineMaxStepIndex = baselineIdx,
                            normalizedPrompt = normalizeOptimisticPrompt(failed.message),
                            isBrandNewSession = failed.isOptimisticDraft || isOptimisticLocalDraftId(cid),
                            step = stepToPreserve,
                            expiresAtEpochMs = nowMs + 60_000L,
                        )))
                    }
                }
            }
        }
        _state.update { prev ->
            val mergedFailed = failedMap + prev.lastFailedSendByCascadeId
            val mergedRetrying = activeRetrying + prev.retryingOutboxByCascadeId
            val activeFailed = mergedFailed[prev.activeCascadeId]
            prev.copy(
                pendingOutboxCount = freshPendingCount,
                lastFailedSendByCascadeId = mergedFailed,
                retryingOutboxByCascadeId = mergedRetrying,
                stepLoadErrorText = if (activeFailed != null && prev.stepLoadErrorText.isNullOrBlank()) {
                    formatSendBannerMessage(activeFailed.errorMessage)
                } else {
                    prev.stepLoadErrorText
                },
            )
        }
        return@withContext freshPendingCount > 0
    }

    public fun setSyncingLatestSteps(cascadeId: String, isSyncing: Boolean) {
        _state.update { prev ->
            if (prev.activeCascadeId != cascadeId) {
                prev
            } else {
                val isDraft = isOptimisticLocalDraftId(cascadeId)
                val nextSyncing = isSyncing && !isDraft && cascadeId.isNotBlank()
                if (prev.isSyncingLatestSteps == nextSyncing && (!nextSyncing || prev.stepLoadErrorText == null)) {
                    prev
                } else {
                    prev.copy(
                        isSyncingLatestSteps = nextSyncing,
                        stepLoadErrorText = if (nextSyncing || isDraft) {
                            prev.lastFailedSendByCascadeId[cascadeId]?.let { formatSendBannerMessage(it.errorMessage) }
                        } else {
                            prev.stepLoadErrorText
                        },
                    )
                }
            }
        }
    }

    public fun clearLoadingState(cascadeId: String? = null) {
        _state.update { prev ->
            if (cascadeId == null || prev.activeCascadeId == cascadeId) {
                prev.copy(
                    isLoadingSteps = false,
                    isSyncingLatestSteps = false,
                )
            } else {
                prev
            }
        }
    }

    public fun injectDebugSteps(extraSteps: List<CascadeStep>) {
        if (extraSteps.isEmpty()) return
        val grouped = extraSteps.groupBy { it.cascadeId.ifBlank { _state.value.activeCascadeId } }
        for ((cascadeId, incoming) in grouped) {
            if (cascadeId.isEmpty()) continue
            val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            val byIndex = linkedMapOf<Int, CascadeStep>()
            for (step in existing) byIndex[step.stepIndex] = step
            for (step in incoming) byIndex[step.stepIndex] = step.copy(cascadeId = cascadeId)
            val merged = byIndex.values.sortedBy { it.stepIndex }
            putSteps(cascadeId, merged)
        }
    }

    public fun seedFixtureSteps(
        stepsByCascade: Map<String, List<CascadeStep>>,
        questions: List<StructuredQuestionStepItem>,
        activeQuestionStepIndex: Int = 1,
    ) {
        val displayMap = stepsByCascade.mapValues { (_, steps) ->
            CascadeDisplayItem.buildDisplayItems(steps)
        }
        val clampedQuestionIdx = if (questions.isEmpty()) {
            activeQuestionStepIndex
        } else {
            activeQuestionStepIndex.coerceIn(0, questions.lastIndex)
        }
        _state.update { prev ->
            prev.copy(
                stepsByCascadeId = stepsByCascade,
                displayItemsByCascadeId = displayMap,
                structuredQuestions = questions,
                activeQuestionStepIndex = clampedQuestionIdx,
                homeDraftInputText = "",
                draftsByCascadeId = emptyMap(),
                isLoadingSteps = false,
                isSyncingLatestSteps = false,
                stepLoadErrorText = null,
            )
        }
    }

    public fun setHomeDraftInputText(text: String) {
        var nextHome = ""
        var nextDrafts: Map<String, String> = emptyMap()
        var shouldPersist = false
        var isCleared = false
        _state.update { prev ->
            val prevNormalized = normalizePersistedDraft(prev.homeDraftInputText)
            val nextNormalized = normalizePersistedDraft(text)
            shouldPersist = prevNormalized != nextNormalized
            isCleared = nextNormalized == null
            nextHome = text
            nextDrafts = prev.draftsByCascadeId
            if (prev.homeDraftInputText == text) {
                prev
            } else {
                prev.copy(homeDraftInputText = text)
            }
        }
        if (shouldPersist && !isVerificationMode) {
            if (isCleared) {
                persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
            } else {
                scheduleDebouncedDraftPersistence(homeDraft = nextHome, conversationDrafts = nextDrafts)
            }
        }
    }

    public fun setDraftInputText(text: String) {
        var nextHome = ""
        var nextDrafts: Map<String, String> = emptyMap()
        var shouldPersist = false
        var isCleared = false
        _state.update { prev ->
            val activeKey = if (prev.pendingDraftConversation == null) {
                canonicalDraftKey(prev.activeCascadeId)
            } else {
                ""
            }
            val updatedDrafts = if (activeKey.isNotEmpty()) {
                updateConversationDraftMap(prev.draftsByCascadeId, activeKey, text)
            } else {
                prev.draftsByCascadeId
            }
            shouldPersist = activeKey.isNotEmpty() && updatedDrafts != prev.draftsByCascadeId
            isCleared = normalizePersistedDraft(text) == null
            nextHome = prev.homeDraftInputText
            nextDrafts = updatedDrafts
            if (prev.draftInputText == text && updatedDrafts == prev.draftsByCascadeId) {
                prev
            } else {
                prev.copy(
                    draftInputText = text,
                    draftsByCascadeId = updatedDrafts,
                )
            }
        }
        if (shouldPersist && !isVerificationMode) {
            if (isCleared) {
                persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
            } else {
                scheduleDebouncedDraftPersistence(homeDraft = nextHome, conversationDrafts = nextDrafts)
            }
        }
    }

    public fun removeDraftForCascade(cascadeId: String) {
        val key = canonicalDraftKey(cascadeId)
        if (key.isEmpty()) return
        var nextHome = ""
        var nextDrafts: Map<String, String> = emptyMap()
        var shouldPersist = false
        _state.update { prev ->
            val existed = key in prev.draftsByCascadeId
            val updatedDrafts = if (existed) prev.draftsByCascadeId - key else prev.draftsByCascadeId
            val clearActive = canonicalDraftKey(prev.activeCascadeId) == key && prev.pendingDraftConversation == null
            shouldPersist = existed
            nextHome = prev.homeDraftInputText
            nextDrafts = updatedDrafts
            if (!existed && (!clearActive || prev.draftInputText.isEmpty())) {
                prev
            } else {
                prev.copy(
                    draftInputText = if (clearActive) "" else prev.draftInputText,
                    draftsByCascadeId = updatedDrafts,
                )
            }
        }
        if (shouldPersist && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = nextHome, conversationDrafts = nextDrafts)
        }
    }

    /**
     * Flushes any debounced composer draft write synchronously to [preferencesStore].
     * Safe to call on conversation switch, screen exit, backgrounding, or coordinator teardown.
     */
    public fun flushPendingDraftPersistence() {
        draftPersistJob?.cancel()
        draftPersistJob = null
        val pending = pendingDraftPersist ?: return
        pendingDraftPersist = null
        if (!isVerificationMode) {
            persistDrafts(homeDraft = pending.first, conversationDrafts = pending.second)
        }
    }

    public fun closeDraftPersistence() {
        flushPendingDraftPersistence()
        draftPersistenceScope.cancel()
    }

    private fun scheduleDebouncedDraftPersistence(
        homeDraft: String,
        conversationDrafts: Map<String, String>,
    ) {
        pendingDraftPersist = homeDraft to conversationDrafts
        draftPersistJob?.cancel()
        val debounceMs = draftPersistDebounceMs
        if (debounceMs <= 0L) {
            flushPendingDraftPersistence()
            return
        }
        draftPersistJob = draftPersistenceScope.launch {
            delay(debounceMs)
            flushPendingDraftPersistence()
        }
    }

    private fun persistDraftsImmediately(
        homeDraft: String,
        conversationDrafts: Map<String, String>,
    ) {
        draftPersistJob?.cancel()
        draftPersistJob = null
        pendingDraftPersist = null
        persistDrafts(homeDraft = homeDraft, conversationDrafts = conversationDrafts)
    }

    public fun setComposerWorkflowCommand(command: String?) {
        val normalized = command?.trim()?.takeIf { it.isNotEmpty() }
        _state.update { it.copy(composerWorkflowCommand = normalized) }
    }

    public fun setPendingDraftConversation(
        draft: PendingDraftConversation?,
        workflowCommand: String? = draft?.workflowCommand,
        draftText: String? = null,
    ) {
        val normalizedWorkflow = workflowCommand?.trim()?.takeIf { it.isNotEmpty() }
        _state.update { prev ->
            prev.copy(
                activeCascadeId = if (draft != null) "" else prev.activeCascadeId,
                pendingDraftConversation = draft,
                composerWorkflowCommand = normalizedWorkflow,
                draftInputText = draftText ?: prev.draftInputText,
                isLoadingSteps = false,
                isSyncingLatestSteps = false,
                stepLoadErrorText = null,
            )
        }
    }

    public fun updatePendingDraftConversation(
        transform: (PendingDraftConversation) -> PendingDraftConversation,
    ) {
        _state.update { prev ->
            val current = prev.pendingDraftConversation ?: return@update prev
            prev.copy(pendingDraftConversation = transform(current))
        }
    }

    public fun discardPendingDraftConversation() {
        _state.update { prev ->
            if (prev.pendingDraftConversation == null && prev.composerWorkflowCommand == null) {
                prev
            } else {
                prev.copy(
                    pendingDraftConversation = null,
                    composerWorkflowCommand = null,
                    draftInputText = "",
                    isLoadingSteps = false,
                    isSyncingLatestSteps = false,
                    stepLoadErrorText = null,
                )
            }
        }
    }

    public fun removeLocalDraftState(cascadeId: String) {
        if (cascadeId.isBlank()) return
        pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
        activeSyncGenerationByCascadeId.update { it - cascadeId }
        syncedMarkersByCascadeId.update { it - cascadeId }
        _state.update { prev ->
            val clearingActive = prev.activeCascadeId == cascadeId
            prev.copy(
                activeCascadeId = if (clearingActive) "" else prev.activeCascadeId,
                stepsByCascadeId = prev.stepsByCascadeId - cascadeId,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - cascadeId,
                isLoadingSteps = if (clearingActive) false else prev.isLoadingSteps,
                stepLoadErrorText = if (clearingActive) null else prev.stepLoadErrorText,
            )
        }
    }

    public fun toggleThinkingExpanded(stepId: String) {
        _state.update { prev ->
            val next = if (stepId in prev.expandedThinkingStepIds) {
                prev.expandedThinkingStepIds - stepId
            } else {
                prev.expandedThinkingStepIds + stepId
            }
            prev.copy(expandedThinkingStepIds = next)
        }
    }

    public fun toggleEvidenceGroupExpanded(groupId: String) {
        _state.update { prev ->
            val next = if (groupId in prev.expandedEvidenceGroupIds) {
                prev.expandedEvidenceGroupIds - groupId
            } else {
                prev.expandedEvidenceGroupIds + groupId
            }
            prev.copy(expandedEvidenceGroupIds = next)
        }
    }

    public fun toggleStepPlanExpanded(groupId: String) {
        _state.update { prev ->
            val next = if (groupId in prev.expandedStepPlanGroupIds) {
                prev.expandedStepPlanGroupIds - groupId
            } else {
                prev.expandedStepPlanGroupIds + groupId
            }
            prev.copy(expandedStepPlanGroupIds = next)
        }
    }

    public fun setActiveQuestionStepIndex(stepIndex: Int) {
        _state.update { prev ->
            val clamped = if (prev.structuredQuestions.isEmpty()) {
                stepIndex.coerceAtLeast(0)
            } else {
                stepIndex.coerceIn(0, prev.structuredQuestions.lastIndex)
            }
            prev.copy(activeQuestionStepIndex = clamped)
        }
    }

    public fun toggleQuestionOption(option: String, stepIndex: Int? = null) {
        _state.update { prev ->
            val targetIdx = stepIndex ?: prev.activeQuestionStepIndex
            if (targetIdx !in prev.structuredQuestions.indices) return@update prev
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx != targetIdx) {
                    item
                } else {
                    val nextSelected = if (item.isMultiSelect) {
                        if (option in item.selectedOptions) item.selectedOptions - option else item.selectedOptions + option
                    } else {
                        setOf(option)
                    }
                    item.copy(
                        selectedOptions = nextSelected,
                        isCompleted = nextSelected.isNotEmpty() || item.customWriteIn.isNotBlank(),
                    )
                }
            }
            prev.copy(structuredQuestions = updated)
        }
    }

    public fun setQuestionCustomWriteIn(text: String, stepIndex: Int? = null) {
        _state.update { prev ->
            val targetIdx = stepIndex ?: prev.activeQuestionStepIndex
            if (targetIdx !in prev.structuredQuestions.indices) return@update prev
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx != targetIdx) {
                    item
                } else {
                    item.copy(
                        customWriteIn = text,
                        isCompleted = item.selectedOptions.isNotEmpty() || text.isNotBlank(),
                    )
                }
            }
            prev.copy(structuredQuestions = updated)
        }
    }

    public fun advanceQuestionStep() {
        _state.update { prev ->
            if (prev.structuredQuestions.isEmpty()) return@update prev
            val currentIdx = prev.activeQuestionStepIndex.coerceIn(0, prev.structuredQuestions.lastIndex)
            val nextIdx = (currentIdx + 1).coerceAtMost(prev.structuredQuestions.lastIndex)
            val updated = prev.structuredQuestions.mapIndexed { idx, item ->
                if (idx == currentIdx) {
                    item.copy(
                        isCompleted = item.selectedOptions.isNotEmpty() ||
                            item.customWriteIn.isNotBlank() ||
                            item.isCompleted,
                    )
                } else {
                    item
                }
            }
            prev.copy(
                structuredQuestions = updated,
                activeQuestionStepIndex = nextIdx,
            )
        }
    }

    public fun previousQuestionStep() {
        _state.update { prev ->
            prev.copy(activeQuestionStepIndex = (prev.activeQuestionStepIndex - 1).coerceAtLeast(0))
        }
    }

    public fun applySubagentWaitingSteps(
        cascadeId: String,
        waitingSteps: List<CascadeStep>,
    ) {
        if (cascadeId.isBlank()) return
        val filtered = waitingSteps
            .filter { it.isWaitingForUser }
            .distinctBy { it.waitingInteractionKey }
        _state.update { prev ->
            val current = prev.pendingSubagentWaitingStepsByCascadeId[cascadeId].orEmpty()
            if (current == filtered) {
                prev
            } else {
                val nextMap = if (filtered.isEmpty()) {
                    prev.pendingSubagentWaitingStepsByCascadeId - cascadeId
                } else {
                    prev.pendingSubagentWaitingStepsByCascadeId + (cascadeId to filtered)
                }
                prev.copy(pendingSubagentWaitingStepsByCascadeId = nextMap)
            }
        }
    }

    public fun syncSubagentWaitingStepsFromSummaries(summaries: List<CascadeSummary>) {
        if (summaries.isEmpty()) return
        _state.update { prev ->
            var changed = false
            val nextMap = prev.pendingSubagentWaitingStepsByCascadeId.toMutableMap()
            for (summary in summaries) {
                val cid = summary.cascadeId
                if (cid.isBlank()) continue
                val mainKeys = prev.stepsByCascadeId[cid]
                    .orEmpty()
                    .filter { it.isWaitingForUser }
                    .mapTo(HashSet()) { it.waitingInteractionKey }
                val summaryExtra = summary.pendingWaitingSteps
                    .filter { it.isWaitingForUser && (it.isSubagentWaitingStep || it.waitingInteractionKey !in mainKeys) }
                    .distinctBy { it.waitingInteractionKey }
                val existing = nextMap[cid].orEmpty()
                if (summaryExtra.isNotEmpty()) {
                    if (existing != summaryExtra) {
                        nextMap[cid] = summaryExtra
                        changed = true
                    }
                } else if (existing.isNotEmpty() &&
                    summary.status != CortexStepStatus.WAITING &&
                    summary.status != CortexStepStatus.BLOCKED
                ) {
                    nextMap.remove(cid)
                    changed = true
                }
            }
            if (changed) prev.copy(pendingSubagentWaitingStepsByCascadeId = nextMap) else prev
        }
    }

    public fun resolveWaitingInteractionLocally(
        cascadeId: String,
        stepIndex: Int,
        approved: Boolean,
        waitingInteractionKey: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val currentSubagentWaitings = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
        val matchedSubagent = currentSubagentWaitings.firstOrNull { ws ->
            (!waitingInteractionKey.isNullOrBlank() && ws.waitingInteractionKey == waitingInteractionKey) ||
                (waitingInteractionKey.isNullOrBlank() && ws.stepIndex == stepIndex)
        }
        if (matchedSubagent != null) {
            val remaining = currentSubagentWaitings.filterNot { it.waitingInteractionKey == matchedSubagent.waitingInteractionKey }
            applySubagentWaitingSteps(targetCascadeId, remaining)
            return
        }
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        if (currentSteps.isEmpty()) return
        val nextStatus = if (approved) CortexStepStatus.DONE else CortexStepStatus.CANCELLED
        val updated = currentSteps.map { step ->
            if (step.stepIndex == stepIndex) step.copy(status = nextStatus) else step
        }
        putSteps(targetCascadeId, updated)
    }

    @Throws(Throwable::class)
    public suspend fun fetchRevertPreview(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): RevertPreviewResult {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val cachedSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        if (client == null) {
            return RevertPreviewResult(
                files = deriveLocalRevertFilePreviews(cachedSteps, stepIndex),
                supportsConversationOnly = true,
                isDerivedLocally = true,
            )
        }
        return client.getRevertPreview(
            cascadeId = targetCascadeId,
            stepIndex = stepIndex,
            cachedSteps = cachedSteps,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun revertToStep(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        conversationOnly: Boolean = false,
        restoredDraftText: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): Boolean {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val previousPending = pendingOptimisticTurnsByCascadeId.value[targetCascadeId]
        val previousConfirmed = confirmedServerStepsByCascadeId.value[targetCascadeId]
        pendingOptimisticTurnsByCascadeId.update { it - targetCascadeId }
        val previousSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val previousFeedback = _state.value.stepFeedbackByStepId
        val previousDraft = _state.value.draftInputText
        val truncated = previousSteps.filter { it.stepIndex <= stepIndex }
        if (previousConfirmed != null) {
            confirmedServerStepsByCascadeId.update { it + (targetCascadeId to previousConfirmed.filter { s -> s.stepIndex <= stepIndex }) }
        }
        val removedIds = previousSteps.filter { it.stepIndex > stepIndex }.map { it.id }.toSet()
        val targetDraftKey = canonicalDraftKey(targetCascadeId)
        var revertedHome = ""
        var revertedDrafts: Map<String, String> = emptyMap()
        var shouldPersistRevertedDraft = false
        _state.update { prev ->
            val nextDraftText = restoredDraftText ?: prev.draftInputText
            val updatedDrafts = if (restoredDraftText != null && targetDraftKey.isNotEmpty()) {
                updateConversationDraftMap(prev.draftsByCascadeId, targetDraftKey, nextDraftText)
            } else {
                prev.draftsByCascadeId
            }
            shouldPersistRevertedDraft = restoredDraftText != null && targetDraftKey.isNotEmpty() && updatedDrafts != prev.draftsByCascadeId
            revertedHome = prev.homeDraftInputText
            revertedDrafts = updatedDrafts
            prev.copy(
                stepFeedbackByStepId = if (removedIds.isNotEmpty()) prev.stepFeedbackByStepId - removedIds else prev.stepFeedbackByStepId,
                draftInputText = nextDraftText,
                draftsByCascadeId = updatedDrafts,
                stepLoadErrorText = null,
            )
        }
        if (shouldPersistRevertedDraft && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = revertedHome, conversationDrafts = revertedDrafts)
        }
        putSteps(targetCascadeId, truncated)
        var rolledBack = false
        performLiveCapabilityWrite(
            client = client,
            capability = HostCapability.REVERT_TO_STEP,
            onUnsupported = { msg ->
                onCapabilityError(msg)
            },
            rollback = {
                rolledBack = true
                if (!previousPending.isNullOrEmpty()) {
                    pendingOptimisticTurnsByCascadeId.update { it + (targetCascadeId to previousPending) }
                }
                if (previousConfirmed != null) {
                    confirmedServerStepsByCascadeId.update { it + (targetCascadeId to previousConfirmed) }
                }
                var rollbackHome = ""
                var rollbackDrafts: Map<String, String> = emptyMap()
                var shouldPersistRollback = false
                _state.update { prev ->
                    val shouldRestoreDraft = restoredDraftText != null && prev.draftInputText == restoredDraftText
                    val nextDraft = if (shouldRestoreDraft) previousDraft else prev.draftInputText
                    val updatedDrafts = if (shouldRestoreDraft && targetDraftKey.isNotEmpty()) {
                        updateConversationDraftMap(prev.draftsByCascadeId, targetDraftKey, nextDraft)
                    } else {
                        prev.draftsByCascadeId
                    }
                    shouldPersistRollback = shouldRestoreDraft && targetDraftKey.isNotEmpty() && updatedDrafts != prev.draftsByCascadeId
                    rollbackHome = prev.homeDraftInputText
                    rollbackDrafts = updatedDrafts
                    prev.copy(
                        stepFeedbackByStepId = previousFeedback,
                        draftInputText = nextDraft,
                        draftsByCascadeId = updatedDrafts,
                    )
                }
                if (shouldPersistRollback && !isVerificationMode) {
                    persistDraftsImmediately(homeDraft = rollbackHome, conversationDrafts = rollbackDrafts)
                }
                putSteps(targetCascadeId, previousSteps)
            },
        ) { rpc ->
            rpc.revertConversationToStep(
                cascadeId = targetCascadeId,
                stepIndex = stepIndex,
                conversationOnly = conversationOnly,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
            )
        }
        return !rolledBack
    }

    public fun dismissForkWarning() {
        _state.update { it.copy(forkWarningText = null) }
    }

    /**
     * Forks [cascadeId] at [forkAtStepIndex] into a new conversation (`LanguageServerService/ForkConversation`
     * on Desktop/Relay or `JetskiRemoteAgentProxyService/ForkConversation` on Cloud Direct), matching
     * Antigravity Browser 2.38.0 (`Yhd`).
     *
     * Pre-seeds the forked conversation's steps up to `result.forkedAtStepIndex` locally so opening
     * the new conversation renders immediately without a blank flash while authoritative sync catches up.
     */
    @Throws(Throwable::class)
    public suspend fun forkConversation(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        sourceWorkspaceUris: List<String> = emptyList(),
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): ForkConversationResult? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }.trim()
        if (targetCascadeId.isEmpty()) return null
        if (_state.value.isForkingConversation) return null

        _state.update {
            it.copy(
                isForkingConversation = true,
                forkProgressTarget = target,
                forkWarningText = null,
                stepLoadErrorText = null,
            )
        }
        return try {
            val result: ForkConversationResult? = if (isVerificationMode || client == null) {
                val effectiveIdx = forkAtStepIndex.coerceAtLeast(0)
                ForkConversationResult(
                    newCascadeId = "cas-fork-${currentTimeMillis()}",
                    newWorkspaceUri = sourceWorkspaceUris.firstOrNull().orEmpty(),
                    forkedAtStepIndex = effectiveIdx,
                )
            } else {
                performLiveCapabilityWrite(
                    client = client,
                    capability = HostCapability.FORK_CONVERSATION,
                    onUnsupported = { msg ->
                        _state.update { it.copy(stepLoadErrorText = msg) }
                        onCapabilityError(msg)
                    },
                    rollback = {},
                ) { rpc ->
                    rpc.forkConversation(
                        sourceCascadeId = targetCascadeId,
                        forkAtStepIndex = forkAtStepIndex,
                        target = target,
                        sourceWorkspaceUris = sourceWorkspaceUris,
                        isCloud = isCloud,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }
            }
            if (result != null && result.newCascadeId.isNotBlank()) {
                val effectiveStepIndex = if (result.forkedAtStepIndex >= 0) result.forkedAtStepIndex else forkAtStepIndex
                val sourceSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                if (sourceSteps.isNotEmpty()) {
                    val seededSteps = sourceSteps
                        .asSequence()
                        .filter { effectiveStepIndex < 0 || it.stepIndex <= effectiveStepIndex }
                        .filter { !it.isQueuedInOutbox }
                        .map { step ->
                            step.copy(cascadeId = result.newCascadeId)
                        }
                        .toList()
                    if (seededSteps.isNotEmpty()) {
                        putSteps(result.newCascadeId, seededSteps)
                    }
                }
                if (result.warnings.isNotEmpty()) {
                    _state.update { it.copy(forkWarningText = result.warnings.joinToString("\n")) }
                }
            }
            result
        } finally {
            _state.update {
                it.copy(
                    isForkingConversation = false,
                    forkProgressTarget = null,
                )
            }
        }
    }

    /**
     * Toggles thumbs-up / thumbs-down feedback for an assistant step (`null -> kind`,
     * `kind -> null`, or `other -> kind`), matching Antigravity Browser's `useTurnFeedback`.
     *
     * When newly selected on a live non-Cloud Desktop host, dispatches best-effort
     * `LanguageServerService/RecordAnalyticsEvent` (`agent_response_feedback_submitted`).
     * Un-toggling clears the local rating without sending a redundant RPC.
     */
    @Throws(Throwable::class)
    public suspend fun submitStepFeedback(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String = "",
        executionId: String = "",
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): MessageFeedbackKind? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val stepId = "$targetCascadeId-$stepIndex"
        var resulting: MessageFeedbackKind? = null
        _state.update { prev ->
            val current = prev.stepFeedbackByStepId[stepId]
            if (current == feedback) {
                resulting = null
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId - stepId)
            } else {
                resulting = feedback
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId + (stepId to feedback))
            }
        }
        val activeRating = resulting ?: return null
        if (!isVerificationMode && !isCloud && client != null) {
            try {
                client.recordResponseFeedback(
                    cascadeId = targetCascadeId,
                    stepIndex = stepIndex,
                    feedback = activeRating,
                    modelName = modelName,
                    executionId = executionId,
                    instanceUuidOverride = instanceUuidOverride,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal best-effort analytics telemetry (matches Antigravity Browser `fireEvent`).
                // Per-host 404/501 negative caching is handled automatically inside `callUnaryJson`.
            }
        }
        return activeRating
    }

    /**
     * Explicitly sets (or clears when [feedback] is `null`) assistant feedback for a step and,
     * when non-null on a live non-Cloud Desktop host, dispatches best-effort `RecordAnalyticsEvent`.
     * Used by bridged clients (such as iOS `AntigravitySessionStore`) that already applied the toggle.
     */
    @Throws(Throwable::class)
    public suspend fun setStepFeedback(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind?,
        modelName: String = "",
        executionId: String = "",
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val stepId = "$targetCascadeId-$stepIndex"
        _state.update { prev ->
            if (feedback == null) {
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId - stepId)
            } else {
                prev.copy(stepFeedbackByStepId = prev.stepFeedbackByStepId + (stepId to feedback))
            }
        }
        if (feedback != null && !isVerificationMode && !isCloud && client != null) {
            try {
                client.recordResponseFeedback(
                    cascadeId = targetCascadeId,
                    stepIndex = stepIndex,
                    feedback = feedback,
                    modelName = modelName,
                    executionId = executionId,
                    instanceUuidOverride = instanceUuidOverride,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal best-effort analytics telemetry.
            }
        }
    }

    public fun turnSummaries(cascadeId: String = _state.value.activeCascadeId): List<ConversationTurnSummary> {
        val steps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (steps.isEmpty()) return emptyList()
        val userIndices = steps.indices.filter { steps[it].type == CortexStepType.USER_INPUT }
        if (userIndices.isEmpty()) return emptyList()
        return userIndices.mapIndexed { turnIdx, startPos ->
            val endPos = if (turnIdx + 1 < userIndices.size) userIndices[turnIdx + 1] - 1 else steps.lastIndex
            val slice = steps.subList(startPos, endPos + 1)
            val changedFiles = slice
                .mapNotNull { it.codeAction?.takeIf { ca -> ca.hasResolvedFilePath }?.targetFileUri }
                .distinct()
                .size
            ConversationTurnSummary(
                turnIndex = turnIdx + 1,
                startStepIndex = steps[startPos].stepIndex,
                endStepIndex = steps[endPos].stepIndex,
                userPromptPreview = steps[startPos].userInput?.trim().orEmpty().ifEmpty { "Turn ${turnIdx + 1}" },
                changedFileCount = changedFiles,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun loadCachedSteps(cascadeId: String): List<CascadeStep> {
        val cached = projectionStorage.loadSteps(cascadeId)
        if (cached.isNotEmpty()) {
            putSteps(cascadeId, cached)
        }
        return cached
    }

    /**
     * Warms persisted trajectory steps from disk into memory for [cascadeIds] so entering cached
     * conversations renders immediately on Frame 0 without flashing a loading card.
     */
    @Throws(Throwable::class)
    public suspend fun warmCachedSteps(cascadeIds: List<String>): Map<String, List<CascadeStep>> {
        if (cascadeIds.isEmpty()) return emptyMap()
        val loaded = linkedMapOf<String, List<CascadeStep>>()
        for (cid in cascadeIds) {
            if (cid.isEmpty()) continue
            val existing = _state.value.stepsByCascadeId[cid].orEmpty()
            if (existing.isNotEmpty()) {
                loaded[cid] = existing
                continue
            }
            val diskSteps = projectionStorage.loadSteps(cid)
            if (diskSteps.isNotEmpty()) {
                putSteps(cid, diskSteps)
                loaded[cid] = diskSteps
            }
        }
        return loaded
    }

    public fun invalidateFreshness(cascadeId: String) {
        if (cascadeId.isEmpty()) return
        syncedMarkersByCascadeId.update { prev ->
            if (cascadeId in prev) prev - cascadeId else prev
        }
    }

    /**
     * Marks all in-session trajectory markers stale for Stale-While-Revalidate (SWR) without
     * discarding cached messages. Called on app foreground resume so the next entry into any
     * cached conversation paints in 0ms while silently running a lightweight incremental delta
     * check against the server.
     */
    public fun markAllFreshnessStaleForRevalidation() {
        syncedMarkersByCascadeId.update { prev ->
            if (prev.isEmpty()) {
                prev
            } else {
                prev.mapValues { (_, marker) -> marker.copy(validatedAtEpochMs = 0L) }
            }
        }
    }

    private suspend fun executeCoalescedStepFetch(
        cascadeId: String,
        forceNewRequest: Boolean = false,
        fetcher: suspend () -> List<CascadeStep>,
    ): List<CascadeStep> {
        if (!forceNewRequest) {
            val existingDeferred = fetchMutex.withLock { inFlightStepFetches[cascadeId] }
            if (existingDeferred != null) {
                return try {
                    existingDeferred.await()
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                    // Background owner was cancelled while foreground is still waiting: run our own fetch.
                    executeCoalescedStepFetch(cascadeId = cascadeId, forceNewRequest = true, fetcher = fetcher)
                }
            }
        }
        val ownedDeferred = CompletableDeferred<List<CascadeStep>>()
        fetchMutex.withLock {
            if (!forceNewRequest) {
                val raced = inFlightStepFetches[cascadeId]
                if (raced != null) {
                    return@withLock raced
                }
            }
            inFlightStepFetches[cascadeId] = ownedDeferred
            null
        }?.let { raced ->
            return try {
                raced.await()
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                executeCoalescedStepFetch(cascadeId = cascadeId, forceNewRequest = true, fetcher = fetcher)
            }
        }
        return try {
            val result = fetcher()
            ownedDeferred.complete(result)
            result
        } catch (e: Throwable) {
            ownedDeferred.completeExceptionally(e)
            throw e
        } finally {
            withContext(NonCancellable) {
                fetchMutex.withLock {
                    if (inFlightStepFetches[cascadeId] === ownedDeferred) {
                        inFlightStepFetches.remove(cascadeId)
                    }
                }
            }
        }
    }

    private fun hasActiveOrPendingSteps(steps: List<CascadeStep>): Boolean =
        CascadeStep.hasActiveTrailingStep(steps) ||
            steps.any {
                it.status == CortexStepStatus.WAITING ||
                    it.status == CortexStepStatus.BLOCKED ||
                    it.isQueuedInOutbox
            }

    /**
     * Preloads and caches trajectory steps for [cascadeId] in the background WITHOUT mutating
     * `activeCascadeId`, `isLoadingSteps`, or `stepLoadErrorText`.
     *
     * Checks in-memory and disk caches first; skips network RPCs when cached steps already satisfy
     * [knownStepCount] and [requireRemoteRefresh] is `false`.
     */
    @Throws(Throwable::class)
    public suspend fun preloadSteps(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        requireRemoteRefresh: Boolean = false,
    ): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        val inMemory = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val inMemoryExtent = CascadeStep.coveredStepExtent(inMemory)
        if (inMemory.isNotEmpty() && !requireRemoteRefresh && (knownStepCount <= 0 || inMemoryExtent >= knownStepCount)) {
            return inMemory
        }
        val diskSteps = if (inMemory.isEmpty()) projectionStorage.loadSteps(cascadeId) else emptyList()
        if (diskSteps.isNotEmpty()) {
            putSteps(cascadeId, diskSteps)
            val diskExtent = CascadeStep.coveredStepExtent(diskSteps)
            if (!requireRemoteRefresh && (knownStepCount <= 0 || diskExtent >= knownStepCount)) {
                return diskSteps
            }
        }
        val baselineSteps = inMemory.ifEmpty { diskSteps }
        val remoteSteps = executeCoalescedStepFetch(cascadeId = cascadeId, forceNewRequest = false) {
            client.fetchAllTrajectorySteps(
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                isCloud = isCloud,
                instanceUuidOverride = instanceUuidOverride,
                existingSteps = if (requireRemoteRefresh) emptyList() else baselineSteps,
                isBackgroundPreload = true,
                preferTailOnly = true,
            )
        }
        if (remoteSteps.isNotEmpty()) {
            val prefixMerged = mergeIncomingWithCachedPrefix(
                existing = baselineSteps,
                incoming = remoteSteps,
                preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId),
            )
            val merged = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, prefixMerged)
            if (merged != baselineSteps) {
                putSteps(cascadeId, merged)
                val persisted = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { merged }
                saveStepsToDisk(cascadeId, persisted)
            }
            return _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { merged }
        }
        return baselineSteps
    }

    public fun clearStepLoadError() {
        _state.update { it.copy(stepLoadErrorText = null) }
    }

    public fun setStepLoadError(message: String?) {
        _state.update { it.copy(stepLoadErrorText = message?.takeIf { s -> s.isNotBlank() }) }
    }

    public fun setLoadingSteps(cascadeId: String, isLoading: Boolean) {
        _state.update { prev ->
            if (prev.activeCascadeId != cascadeId) {
                prev
            } else {
                val existingSteps = prev.stepsByCascadeId[cascadeId].orEmpty()
                val needsVisibleLoading = existingSteps.isEmpty() ||
                    CascadeStep.hasUnansweredLatestUserTurn(existingSteps)
                val isDraft = isOptimisticLocalDraftId(cascadeId)
                prev.copy(
                    isLoadingSteps = if (isLoading && !isDraft) needsVisibleLoading else false,
                    stepLoadErrorText = if (isLoading || isDraft) null else prev.stepLoadErrorText,
                )
            }
        }
    }

    public fun hasCachedSteps(cascadeId: String): Boolean =
        !_state.value.stepsByCascadeId[cascadeId].isNullOrEmpty()

    public fun hasPendingOptimisticUserTurn(cascadeId: String): Boolean =
        !pendingOptimisticTurnsByCascadeId.value[cascadeId].isNullOrEmpty()

    /**
     * Returns only server-confirmed steps for [cascadeId], strictly excluding locally synthesized
     * unconfirmed optimistic `USER_INPUT` turns and outbox-queued placeholders so streaming
     * `StreamAgentStateUpdates` and incremental delta catch-up never poison `stepsByIndex`
     * with phantom optimistic bubbles across sparse `PROD_UI` indices.
     */
    public fun confirmedServerSteps(cascadeId: String): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        confirmedServerStepsByCascadeId.value[cascadeId]?.let { return it }
        val current = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (current.isEmpty()) return emptyList()
        val pending = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        if (pending.isEmpty()) {
            return current.filterNot { it.isQueuedInOutbox }
        }
        val minBaseline = pending.minOf { it.baselineMaxStepIndex }
        val pendingPrompts = pending.map { it.normalizedPrompt }.toSet()
        return current.filterNot { step ->
            step.isQueuedInOutbox || (
                step.type == CortexStepType.USER_INPUT &&
                    step.stepIndex > minBaseline &&
                    normalizeOptimisticPrompt(step.userInput) in pendingPrompts
                )
        }
    }

    private fun mergeServerPrefix(
        existingConfirmed: List<CascadeStep>,
        incoming: List<CascadeStep>,
    ): List<CascadeStep> {
        if (incoming.isEmpty()) return existingConfirmed
        if (existingConfirmed.isEmpty()) return incoming
        val firstIncomingIdx = incoming.first().stepIndex
        val firstExistingIdx = existingConfirmed.first().stepIndex
        if (firstIncomingIdx > 0 && firstExistingIdx < firstIncomingIdx) {
            val byIndex = LinkedHashMap<Int, CascadeStep>(existingConfirmed.size + incoming.size)
            for (step in existingConfirmed) {
                if (step.stepIndex < firstIncomingIdx) {
                    byIndex[step.stepIndex] = step
                }
            }
            for (step in incoming) {
                byIndex[step.stepIndex] = step
            }
            return byIndex.values.sortedBy { it.stepIndex }
        }
        return incoming
    }

    private fun hasConfirmedMatchingUserInput(
        cascadeId: String,
        baselineMaxStepIndex: Int,
        normalizedPrompt: String,
    ): Boolean {
        val confirmed = confirmedServerSteps(cascadeId)
        return confirmed.any { step ->
            step.stepIndex > baselineMaxStepIndex &&
                step.type == CortexStepType.USER_INPUT &&
                optimisticPromptMatchesRemote(step.userInput, normalizedPrompt)
        }
    }

    /**
     * Seeds in-memory trajectory steps (e.g. from iOS Swift `LocalProjectionStore` on cold start)
     * so KMP incremental binary delta sync (`tryFetchIncrementalBinaryDelta`) hits on the very first sync.
     */
    public fun seedCachedSteps(cascadeId: String, steps: List<CascadeStep>) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (existing.size >= steps.size) return
        val confirmedSeed = steps.filterNot { it.isQueuedInOutbox }
        if (confirmedSeed.isNotEmpty()) {
            confirmedServerStepsByCascadeId.update { it + (cascadeId to confirmedSeed) }
        }
        val merged = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, steps)
        putSteps(cascadeId, merged)
    }

    /**
     * Applies progressive or live-streamed steps immediately to UI state without blocking on disk I/O.
     * Preserves any earlier cached prefix when [steps] is a tail-first partial slice (`first().stepIndex > 0`).
     */
    public fun applyLiveSteps(
        cascadeId: String,
        steps: List<CascadeStep>,
        keepLoadingWhileBackfillingOlder: Boolean = false,
        totalLengthHint: Int? = null,
        isSnapshotComplete: Boolean = false,
    ) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val confirmedBase = confirmedServerSteps(cascadeId)
        val confirmedMerged = mergeIncomingWithCachedPrefix(
            existing = confirmedBase,
            incoming = steps,
            preserveUnmatchedRecentSteers = false,
            totalLengthHint = totalLengthHint,
            isSnapshotComplete = isSnapshotComplete,
            steerSourceSteps = emptyList(),
        )
        confirmedServerStepsByCascadeId.update { it + (cascadeId to confirmedMerged) }
        val prefixMerged = mergeIncomingWithCachedPrefix(
            existing = confirmedBase,
            incoming = confirmedMerged,
            preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId),
            totalLengthHint = totalLengthHint,
            isSnapshotComplete = isSnapshotComplete,
            steerSourceSteps = existing,
        )
        val merged = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, prefixMerged)
        val existingTimestampByIdx = if (existing.isNotEmpty()) {
            existing.associate { it.stepIndex to it.createdAtEpochMs }
        } else {
            emptyMap()
        }
        val normalized = if (existingTimestampByIdx.isNotEmpty()) {
            merged.map { step ->
                if (step.createdAtEpochMs <= 0L) {
                    val prevTs = existingTimestampByIdx[step.stepIndex] ?: 0L
                    if (prevTs > 0L) step.copy(createdAtEpochMs = prevTs) else step
                } else {
                    step
                }
            }
        } else {
            merged
        }
        if (existing != normalized) {
            putSteps(cascadeId, normalized)
        }
        _state.update {
            if (it.activeCascadeId == cascadeId) {
                val nextLoading = if (keepLoadingWhileBackfillingOlder) it.isLoadingSteps else false
                val nextSyncingLatest = if (keepLoadingWhileBackfillingOlder) it.isSyncingLatestSteps else false
                if (it.isLoadingSteps == nextLoading &&
                    it.isSyncingLatestSteps == nextSyncingLatest &&
                    it.stepLoadErrorText == null
                ) {
                    it
                } else {
                    it.copy(
                        isLoadingSteps = nextLoading,
                        isSyncingLatestSteps = nextSyncingLatest,
                        stepLoadErrorText = null,
                    )
                }
            } else {
                it
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun persistLiveStepsSnapshot(cascadeId: String, steps: List<CascadeStep>, summaryUpdatedAtEpochMs: Long = 0L) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val canonical = CascadeStep.canonicalizeSteps(steps)
        // Never overwrite disk cache with a tail-only partial slice (`first().stepIndex > 0`)
        // or a corrupted/non-monotonic snapshot.
        if ((canonical.firstOrNull()?.stepIndex ?: 0) > 0) return
        val inMemory = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val persisted = if (inMemory.isNotEmpty()) {
            StepMediaAttachment.preserveLocalMediaAcrossSync(inMemory, canonical)
        } else {
            canonical
        }
        saveStepsToDisk(cascadeId, persisted)
        if (!hasPendingOptimisticUserTurn(cascadeId)) {
            val nextMarker = SyncedTrajectoryMarker(
                stepCount = canonical.size,
                summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
            )
            syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
        }
    }
    @Throws(Throwable::class)
    public suspend fun syncSteps(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        summaryStatus: CortexStepStatus? = null,
        summaryUpdatedAtEpochMs: Long = 0L,
        forceRefresh: Boolean = false,
        bypassIdleCache: Boolean = false,
        preferTailOnly: Boolean = true,
        showLatestSyncIndicator: Boolean = false,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
        onPartialStatus: (suspend (CortexStepStatus?, Int?) -> Unit)? = null,
    ): List<CascadeStep> {
        if (cascadeId.isEmpty()) return emptyList()
        if (isOptimisticLocalDraftId(cascadeId)) {
            var localSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
            if (localSteps.isEmpty()) {
                val cached = projectionStorage.loadSteps(cascadeId)
                if (cached.isNotEmpty()) {
                    val mergedCached = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, cached)
                    putSteps(cascadeId, mergedCached)
                    localSteps = mergedCached
                }
            }
            clearLoadingState(cascadeId)
            return localSteps
        }
        val generation = fetchMutex.withLock {
            nextSyncGeneration += 1L
            val gen = nextSyncGeneration
            activeSyncGenerationByCascadeId.update { it + (cascadeId to gen) }
            gen
        }
        var existingSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val needsDiskHydration = existingSteps.isEmpty() ||
            ((existingSteps.firstOrNull()?.stepIndex ?: 0) > 0 &&
                !CascadeStep.isHydratedTailSlice(existingSteps) &&
                knownStepCount > existingSteps.size)
        if (needsDiskHydration) {
            val cached = projectionStorage.loadSteps(cascadeId)
            val cachedCoversMore = cached.size > existingSteps.size ||
                ((cached.firstOrNull()?.stepIndex ?: Int.MAX_VALUE) < (existingSteps.firstOrNull()?.stepIndex ?: Int.MAX_VALUE))
            if (cached.isNotEmpty() && (existingSteps.isEmpty() || cachedCoversMore)) {
                val mergedCached = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, cached)
                putSteps(cascadeId, mergedCached)
                existingSteps = mergedCached
            } else if (existingSteps.isEmpty()) {
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        it.copy(
                            isLoadingSteps = true,
                            stepLoadErrorText = if (keepFailedSendError) it.stepLoadErrorText else null,
                        )
                    } else {
                        it
                    }
                }
            }
        }

        if (client == null) {
            clearLoadingState(cascadeId)
            return existingSteps
        }
        val activeClient = client

        // Idle cached fast-path (0 RTT): if the conversation is terminal or idle (`CASCADE_RUN_STATUS_IDLE`
        // maps to `CortexStepStatus.UNSPECIFIED`) and cached steps already satisfy `knownStepCount`
        // (or match a previously synced Cloud `summaryUpdatedAtEpochMs` when `knownStepCount == 0`)
        // with no pending/in-progress/waiting steps, render immediately with 0 RTT even after cold restart.
        val isActiveSummary = summaryStatus == CortexStepStatus.IN_PROGRESS ||
            summaryStatus == CortexStepStatus.PENDING ||
            summaryStatus == CortexStepStatus.WAITING ||
            summaryStatus == CortexStepStatus.BLOCKED
        val hasPendingOptimistic = hasPendingOptimisticUserTurn(cascadeId)
        val marker = syncedMarkersByCascadeId.value[cascadeId]
        val canSkipIdleRefresh = summaryStatus != null && !isActiveSummary && !hasPendingOptimistic
        val existingExtent = CascadeStep.coveredStepExtent(existingSteps)
        val hasOriginOrHydratedTail = (existingSteps.firstOrNull()?.stepIndex ?: 0) == 0 ||
            CascadeStep.isHydratedTailSlice(existingSteps)
        val satisfiesKnownCountOrSyncedMarker =
            (knownStepCount > 0 && existingExtent >= knownStepCount) ||
                (knownStepCount == 0 &&
                    marker != null &&
                    summaryUpdatedAtEpochMs > 0L &&
                    marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs)
        val hasUnansweredUserTurn = CascadeStep.hasUnansweredLatestUserTurn(existingSteps)
        if (!forceRefresh &&
            !bypassIdleCache &&
            existingSteps.isNotEmpty() &&
            !CascadeStep.hasSuspiciousStepOrdering(existingSteps) &&
            hasOriginOrHydratedTail &&
            canSkipIdleRefresh &&
            satisfiesKnownCountOrSyncedMarker &&
            !hasActiveOrPendingSteps(existingSteps) &&
            !hasUnansweredUserTurn
        ) {
            val nowMs = currentTimeMillis()
            val updatedAtUnchanged = marker == null ||
                summaryUpdatedAtEpochMs <= 0L ||
                marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs
            val withinSoftTtl = marker == null ||
                stepCacheSoftTtlMs <= 0L ||
                (nowMs - marker.validatedAtEpochMs) < stepCacheSoftTtlMs
            if (updatedAtUnchanged && withinSoftTtl) {
                val nextMarker = SyncedTrajectoryMarker(
                    stepCount = maxOf(knownStepCount, existingExtent),
                    summaryUpdatedAtEpochMs = maxOf(marker?.summaryUpdatedAtEpochMs ?: 0L, summaryUpdatedAtEpochMs),
                    validatedAtEpochMs = marker?.validatedAtEpochMs ?: nowMs,
                )
                syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        val keepFailedApprovalError = it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                            existingSteps.any { s -> s.isWaitingForUser }
                        it.copy(
                            isLoadingSteps = false,
                            isSyncingLatestSteps = false,
                            stepLoadErrorText = if (keepFailedSendError || keepFailedApprovalError) it.stepLoadErrorText else null,
                        )
                    } else {
                        it
                    }
                }
                return existingSteps
            }
        }

        val hasMissingHistoryPrefix = existingSteps.isNotEmpty() && !CascadeStep.isHydratedTailSlice(existingSteps) && (
            (existingSteps.firstOrNull()?.stepIndex ?: 0) > 0 ||
                (knownStepCount > existingExtent && existingSteps.all { it.type == CortexStepType.USER_INPUT })
            )
        val needsHistoryBackfillIndicator = existingSteps.isEmpty() ||
            hasMissingHistoryPrefix ||
            ((forceRefresh || knownStepCount > existingExtent || hasUnansweredUserTurn) &&
                !isActiveSummary &&
                !hasActiveOrPendingSteps(existingSteps) &&
                !hasPendingOptimistic)
        if (needsHistoryBackfillIndicator || showLatestSyncIndicator) {
            _state.update {
                if (it.activeCascadeId == cascadeId) {
                    val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                    val keepFailedApprovalError = it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                        existingSteps.any { s -> s.isWaitingForUser }
                    it.copy(
                        isLoadingSteps = if (needsHistoryBackfillIndicator) true else it.isLoadingSteps,
                        isSyncingLatestSteps = if (showLatestSyncIndicator) true else it.isSyncingLatestSteps,
                        stepLoadErrorText = if (keepFailedSendError || keepFailedApprovalError) it.stepLoadErrorText else null,
                    )
                } else {
                    it
                }
            }
        }

        _state.update { it.copy(inFlightForegroundSyncCascadeIds = it.inFlightForegroundSyncCascadeIds + cascadeId) }

        return try {
            // Run the network fetch, decode and merge off the caller thread, but only after the
            // in-flight marker above is set synchronously so UI de-dupe guards observe it immediately.
            withContext(workDispatcher) {
                val remoteSteps = executeCoalescedStepFetch(
                    cascadeId = cascadeId,
                    forceNewRequest = forceRefresh || bypassIdleCache,
                ) {
                    activeClient.fetchAllTrajectorySteps(
                        cascadeId = cascadeId,
                        knownStepCount = knownStepCount,
                        isCloud = isCloud,
                        instanceUuidOverride = instanceUuidOverride,
                        existingSteps = if (forceRefresh) emptyList() else confirmedServerSteps(cascadeId),
                        preferTailOnly = preferTailOnly && !forceRefresh,
                        onPartialSteps = { partial ->
                            if (partial.isNotEmpty()) {
                                val hasRenderable = partial.any { it.hasRenderableChatContent }
                                val isSparseUserOnlyTail = (partial.firstOrNull()?.stepIndex ?: 0) > 0 &&
                                    partial.all { it.type == CortexStepType.USER_INPUT }
                                val stillLoadingOlderPrefix = !hasRenderable ||
                                    isSparseUserOnlyTail ||
                                    CascadeStep.hasUnansweredLatestUserTurn(partial)
                                applyLiveSteps(
                                    cascadeId = cascadeId,
                                    steps = partial,
                                    keepLoadingWhileBackfillingOlder = stillLoadingOlderPrefix,
                                )
                                val mergedPartial = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { partial }
                                onPartialSteps?.invoke(mergedPartial)
                            }
                        },
                        onPartialStatus = onPartialStatus,
                    )
                }
                val latestStored = _state.value.stepsByCascadeId[cascadeId].orEmpty()
                val mergedSteps = if (remoteSteps.isNotEmpty()) {
                    val confirmedBase = confirmedServerSteps(cascadeId)
                    val confirmedMerged = mergeServerPrefix(confirmedBase, remoteSteps)
                    confirmedServerStepsByCascadeId.update { it + (cascadeId to confirmedMerged) }
                    val prefixMerged = mergeIncomingWithCachedPrefix(
                        existing = confirmedBase,
                        incoming = confirmedMerged,
                        preserveUnmatchedRecentSteers = !hasPendingOptimisticUserTurn(cascadeId),
                        steerSourceSteps = latestStored,
                    )
                    mergeRemoteStepsPreservingOptimisticTurn(cascadeId, prefixMerged)
                } else {
                    emptyList()
                }
                val remoteAdvanced = mergedSteps.size > existingSteps.size ||
                    (hasPendingOptimistic && !hasPendingOptimisticUserTurn(cascadeId))
                if (mergedSteps.isNotEmpty()) {
                    if (mergedSteps != latestStored) {
                        putSteps(cascadeId, mergedSteps)
                    }
                    val persistedSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty().ifEmpty { mergedSteps }
                    if (persistedSteps != existingSteps) {
                        saveStepsToDisk(cascadeId, persistedSteps)
                    }
                    if (!hasPendingOptimisticUserTurn(cascadeId)) {
                        val nextMarker = SyncedTrajectoryMarker(
                            stepCount = maxOf(knownStepCount, CascadeStep.coveredStepExtent(mergedSteps)),
                            summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                        )
                        syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                    }
                }
                _state.update {
                    if (it.activeCascadeId == cascadeId && activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                        val keepFailedSendError = !remoteAdvanced && it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        val keepFailedApprovalError = !remoteAdvanced &&
                            it.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                            mergedSteps.any { s -> s.isWaitingForUser }
                        val storedNow = it.stepsByCascadeId[cascadeId].orEmpty()
                        val hasRenderableNow = storedNow.any { s -> s.hasRenderableChatContent }
                        val stillWaitingForFirstVisibleStep = !hasRenderableNow &&
                            (isActiveSummary || hasActiveOrPendingSteps(storedNow))
                        val fallbackError = when {
                            keepFailedSendError || keepFailedApprovalError -> it.stepLoadErrorText
                            mergedSteps.isEmpty() && knownStepCount > 0 && storedNow.isEmpty() && !isActiveSummary ->
                                "Could not load trajectory steps. Tap retry to reload."
                            else -> null
                        }
                        it.copy(
                            isLoadingSteps = stillWaitingForFirstVisibleStep,
                            isSyncingLatestSteps = false,
                            stepLoadErrorText = fallbackError,
                            lastFailedSendByCascadeId = if (remoteAdvanced) {
                                it.lastFailedSendByCascadeId - cascadeId
                            } else {
                                it.lastFailedSendByCascadeId
                            },
                        )
                    } else {
                        it
                    }
                }
                if (mergedSteps.isNotEmpty()) mergedSteps else remoteSteps
            }
        } catch (e: CancellationException) {
            if (activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        it.copy(
                            isLoadingSteps = false,
                            isSyncingLatestSteps = false,
                        )
                    } else {
                        it
                    }
                }
            }
            throw e
        } catch (e: Throwable) {
            val isLocalHostOfflineError = !isCloud && isLocalHostOfflineSyncError(e)
            val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            _state.update {
                if (it.activeCascadeId == cascadeId && activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                    val existingForChat = it.stepsByCascadeId[cascadeId].orEmpty()
                    val hasServerSteps = existingForChat.any { s -> s.type != CortexStepType.USER_INPUT }
                    val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId) && !it.stepLoadErrorText.isNullOrBlank()
                    val summaryExpectsUpdates = isActiveSummary ||
                        knownStepCount > CascadeStep.coveredStepExtent(existingForChat)
                    val stepsExpectUpdates = CascadeStep.hasUnansweredLatestUserTurn(existingForChat) ||
                        CascadeStep.hasActiveTrailingStep(existingForChat) ||
                        it.pendingWaitingStepsFor(cascadeId).isNotEmpty()
                    val shouldSurfaceLoadError = forceRefresh ||
                        showLatestSyncIndicator ||
                        !hasServerSteps ||
                        summaryExpectsUpdates ||
                        stepsExpectUpdates
                    val nextErrorText = when {
                        keepFailedSendError -> it.stepLoadErrorText
                        hasServerSteps && isLocalHostOfflineError -> null
                        shouldSurfaceLoadError -> formatted
                        else -> it.stepLoadErrorText
                    }
                    it.copy(
                        isLoadingSteps = false,
                        isSyncingLatestSteps = false,
                        stepLoadErrorText = nextErrorText,
                    )
                } else {
                    it
                }
            }
            throw e
        } finally {
            if (activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                _state.update { prev ->
                    if (cascadeId in prev.inFlightForegroundSyncCascadeIds) {
                        prev.copy(inFlightForegroundSyncCascadeIds = prev.inFlightForegroundSyncCascadeIds - cascadeId)
                    } else {
                        prev
                    }
                }
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun startConversation(
        client: AntigravityKmpRpcClient,
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        localProjectId: String? = null,
    ): String {
        val cascadeId = client.startCascade(
            workspaceUri = workspaceUri,
            initialPrompt = initialPrompt,
            modelId = modelId,
            cloudProjectId = cloudProjectId,
            isCloud = isCloud,
            instanceUuidOverride = instanceUuidOverride,
            localProjectId = localProjectId,
        )
        _state.update { prev ->
            prev.copy(
                activeCascadeId = cascadeId,
                stepsByCascadeId = prev.stepsByCascadeId + (cascadeId to prev.stepsByCascadeId[cascadeId].orEmpty()),
            )
        }
        return cascadeId
    }

    @Throws(Throwable::class)
    public suspend fun sendMessage(
        client: AntigravityKmpRpcClient?,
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
        localProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isDeviceNetworkReachable: Boolean = true,
        isOptimisticDraft: Boolean = false,
        isVerificationMode: Boolean = this.isVerificationMode,
        isModelAlias: Boolean = false,
        knownStepCount: Int = 0,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        onCascadeIdAllocated: ((oldId: String, newId: String) -> Unit)? = null,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
        clientMessageId: String? = null,
    ): SendMessageOutcome = sendMessageWithDeferredClient(
        client = client,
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
        localProjectId = localProjectId,
        permissionPreset = permissionPreset,
        instanceUuidOverride = instanceUuidOverride,
        isDeviceNetworkReachable = isDeviceNetworkReachable,
        isOptimisticDraft = isOptimisticDraft,
        isVerificationMode = isVerificationMode,
        isModelAlias = isModelAlias,
        knownStepCount = knownStepCount,
        deliveryStrategy = deliveryStrategy,
        preserveDraftInput = preserveDraftInput,
        onCascadeIdAllocated = onCascadeIdAllocated,
        onInFlightSendReadyForStream = onInFlightSendReadyForStream,
        clientMessageId = clientMessageId,
    )

    @Throws(Throwable::class)
    internal suspend fun sendMessageWithDeferredClient(
        client: AntigravityKmpRpcClient?,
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
        localProjectId: String? = null,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isDeviceNetworkReachable: Boolean = true,
        isOptimisticDraft: Boolean = false,
        isVerificationMode: Boolean = this.isVerificationMode,
        isModelAlias: Boolean = false,
        knownStepCount: Int = 0,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        preserveDraftInput: Boolean = false,
        onCascadeIdAllocated: ((oldId: String, newId: String) -> Unit)? = null,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
        clientMessageId: String? = null,
        resolveClient: (suspend () -> AntigravityKmpRpcClient?)? = null,
        isDeviceNetworkReachableProvider: (() -> Boolean)? = null,
    ): SendMessageOutcome {
        val trimmed = message.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) {
            return SendMessageOutcome(cascadeId, dispatchedLive = false, queuedInOutbox = false)
        }
        val effectiveMessage = trimmed.ifEmpty {
            "Inspect attached context: ${attachments.joinToString(", ") { it.label }}"
        }

        var targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val existingSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val confirmedSteps = confirmedServerSteps(targetCascadeId)
        if (confirmedSteps.isNotEmpty() && !confirmedServerStepsByCascadeId.value.containsKey(targetCascadeId)) {
            confirmedServerStepsByCascadeId.update { it + (targetCascadeId to confirmedSteps) }
        }
        val hasNoPriorServerTurns = if (confirmedSteps.isEmpty()) {
            knownStepCount <= 0
        } else {
            confirmedSteps.all { it.type == CortexStepType.USER_INPUT } && knownStepCount <= confirmedSteps.size
        }
        val confirmedMaxIndex = confirmedSteps.maxOfOrNull { it.stepIndex } ?: -1
        val baselineMaxStepIndex = if (confirmedSteps.isNotEmpty()) {
            if (knownStepCount > existingSteps.size) {
                maxOf(confirmedMaxIndex, knownStepCount - 1)
            } else {
                confirmedMaxIndex
            }
        } else {
            maxOf(
                existingSteps.maxOfOrNull { it.stepIndex } ?: -1,
                knownStepCount - 1,
            )
        }
        val nextStepIndex = maxOf(
            baselineMaxStepIndex + 1,
            (existingSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1,
        )
        val isOfflineVerification = client == null && resolveClient == null && isVerificationMode
        val nowMs = currentTimeMillis()
        val optimisticMedia = attachments.mapIndexedNotNull { idx, chip ->
            StepMediaAttachment.fromComposerChip(chip, idx)
        }
        val resolvedClientMessageId = clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "msg-${nowMs}-${Random.nextInt(100_000, 999_999)}"
        val normalizedPrompt = normalizeOptimisticPrompt(effectiveMessage)
        val optimisticStep = CascadeStep(
            cascadeId = targetCascadeId,
            stepIndex = nextStepIndex,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            createdAtEpochMs = nowMs,
            userInput = effectiveMessage,
            attachedMentions = attachments.map { it.label },
            attachedMedia = optimisticMedia,
            isQueuedInOutbox = !isOfflineVerification && (!isDeviceNetworkReachable || (client == null && resolveClient == null)),
            deliveryStrategy = deliveryStrategy,
            recordedExecutionMode = mode,
            recordedModelId = modelId,
        )
        if (!isOfflineVerification && targetCascadeId.isNotEmpty()) {
            val expiryMs = if (deliveryStrategy.isSteer) 300_000L else 90_000L
            val pendingTurn = PendingOptimisticUserTurn(
                id = "opt-${nowMs}-${Random.nextInt(1000, 9999)}",
                baselineMaxStepIndex = baselineMaxStepIndex,
                normalizedPrompt = normalizedPrompt,
                isBrandNewSession = isOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId),
                step = optimisticStep,
                expiresAtEpochMs = nowMs + expiryMs,
            )
            pendingOptimisticTurnsByCascadeId.update { prev ->
                prev + (targetCascadeId to (prev[targetCascadeId].orEmpty() + pendingTurn))
            }
        }
        val updatedSteps = existingSteps + optimisticStep
        putSteps(targetCascadeId, updatedSteps)
        val sentDraftKey = canonicalDraftKey(targetCascadeId)
        var postSendHome = ""
        var postSendDrafts: Map<String, String> = emptyMap()
        var shouldPersistClearedDraft = false
        _state.update { prev ->
            val updatedDrafts = if (!preserveDraftInput && sentDraftKey.isNotEmpty() && sentDraftKey in prev.draftsByCascadeId) {
                prev.draftsByCascadeId - sentDraftKey
            } else {
                prev.draftsByCascadeId
            }
            shouldPersistClearedDraft = updatedDrafts != prev.draftsByCascadeId
            postSendHome = prev.homeDraftInputText
            postSendDrafts = updatedDrafts
            val clearActiveDraft = !preserveDraftInput &&
                (prev.activeCascadeId.isEmpty() || canonicalDraftKey(prev.activeCascadeId) == sentDraftKey)
            prev.copy(
                draftInputText = if (clearActiveDraft) "" else prev.draftInputText,
                draftsByCascadeId = updatedDrafts,
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        return withContext(workDispatcher) {
            projectionStorage.removeFailedSend(targetCascadeId)
            if (shouldPersistClearedDraft && !isVerificationMode) {
                persistDraftsImmediately(homeDraft = postSendHome, conversationDrafts = postSendDrafts)
            }
            // NOTE: #246's synchronous projectionStorage.saveSteps(...) here is intentionally
            // dropped. Every send path below persists the optimistic steps itself — the offline
            // verification return, the outbox/offline return, and (for the live path) the
            // concurrent preSendPersistJob — so a blocking pre-send write would only re-introduce
            // the disk-serialization latency this change removes.
            // When sending while history is still loading (no steps in memory yet but the server
            // reports earlier steps), none of those paths may persist the optimistic-only list:
            // it would later hydrate as the whole conversation and hide the historical prefix.
            val hasMissingHistoricalPrefix = existingSteps.isEmpty() &&
                knownStepCount > 0 &&
                !isOptimisticDraft &&
                !isOptimisticLocalDraftId(targetCascadeId)
            if (isOfflineVerification) {
                if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(targetCascadeId, updatedSteps)
                }
                return@withContext SendMessageOutcome(targetCascadeId, dispatchedLive = false, queuedInOutbox = false)
            }

            val resolvedClient = client ?: resolveClient?.invoke()
            val effectiveNetworkReachable = isDeviceNetworkReachableProvider?.invoke() ?: isDeviceNetworkReachable
            val attemptingOnlineNow = resolvedClient != null && effectiveNetworkReachable
            var currentOutboxEntry = DurableOutboxEntry(
                id = "outbox-${currentTimeMillis()}-${Random.nextInt(1000, 9999)}",
                cascadeId = targetCascadeId,
                kind = OutboxPayloadKind.USER_MESSAGE,
                messageText = effectiveMessage,
                stepIndex = nextStepIndex,
                workspaceUri = workspaceUri,
                attachments = attachments,
                isCloud = isCloud,
                cloudProjectId = cloudProjectId,
                localProjectId = if (isCloud) null else localProjectId,
                permissionPreset = permissionPreset,
                instanceUuidOverride = instanceUuidOverride,
                isOptimisticDraft = isOptimisticDraft || targetCascadeId.isEmpty() ||
                    isOptimisticLocalDraftId(targetCascadeId),
                agentPersona = agentPersona,
                deliveryStrategy = deliveryStrategy,
                retryCount = 0,
                nextRetryAtEpochMs = nowMs + OutboxRetryPolicy.BACKOFF_DELAYS_MS.first(),
                modelId = modelId,
                effort = effort,
                mode = mode,
                isModelAlias = isModelAlias,
                knownStepCount = knownStepCount,
                clientMessageId = resolvedClientMessageId,
                baselineMaxStepIndex = baselineMaxStepIndex,
                wasDispatchedOnline = attemptingOnlineNow,
            )
            if (resolvedClient == null || !effectiveNetworkReachable) {
                val offlineReason = if (!effectiveNetworkReachable) "No internet connection" else "Host is offline"
                currentOutboxEntry = currentOutboxEntry.copy(lastErrorMessage = offlineReason)
                if (!optimisticStep.isQueuedInOutbox) {
                    markStepQueued(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        queued = true,
                        persistToDisk = !hasMissingHistoricalPrefix,
                    )
                } else if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(targetCascadeId, updatedSteps)
                }
                projectionStorage.enqueueOutbox(currentOutboxEntry)
                updateRetryingOutboxStatus(
                    OutboxRetryStatus(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        attemptCount = 0,
                        maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                        nextRetryAtEpochMs = currentOutboxEntry.nextRetryAtEpochMs,
                        isRetryingNow = false,
                        lastErrorMessage = offlineReason,
                    )
                )
                refreshOutboxCount()
                return@withContext SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = offlineReason,
                    hostOfflineDetected = effectiveNetworkReachable && resolvedClient == null,
                )
            }

            val initialTargetCascadeId = targetCascadeId
            val initialOutboxEntry = currentOutboxEntry
            outboxMutex.withLock { inFlightOutboxIds.add(initialOutboxEntry.id) }

            coroutineScope {
            // Run optimistic step + durable outbox persistence concurrently with live RPC dispatch
            // so disk serialization/I/O never delays sending the message over the wire.
            val preSendPersistJob = launch {
                if (!hasMissingHistoricalPrefix) {
                    projectionStorage.saveSteps(initialTargetCascadeId, updatedSteps)
                }
                projectionStorage.enqueueOutbox(initialOutboxEntry)
                refreshOutboxCount()
            }
            var didCallStartCascade = false
            var didAllocateServerCascade = false
            var directCloudAtomicSent = false
            try {
            if (targetCascadeId.isEmpty() || isOptimisticDraft) {
                didCallStartCascade = true
                val atomicCreatedId = if (isCloud) {
                    resolvedClient.tryStartAndSendDirectCloudCascade(
                        workspaceUri = workspaceUri,
                        message = effectiveMessage,
                        attachments = attachments,
                        modelId = modelId,
                        permissionPreset = permissionPreset,
                        cloudProjectId = cloudProjectId,
                        isModelAlias = isModelAlias,
                    )
                } else {
                    null
                }
                val createdId = if (!atomicCreatedId.isNullOrEmpty()) {
                    directCloudAtomicSent = true
                    atomicCreatedId
                } else {
                    resolvedClient.startCascade(
                        workspaceUri = workspaceUri,
                        initialPrompt = "",
                        modelId = modelId,
                        cloudProjectId = cloudProjectId,
                        isCloud = isCloud,
                        instanceUuidOverride = instanceUuidOverride,
                        localProjectId = if (isCloud) null else localProjectId,
                    )
                }
                if (createdId.isNotEmpty()) {
                    didAllocateServerCascade = true
                }
                if (createdId.isNotEmpty() && createdId != targetCascadeId) {
                    preSendPersistJob.join()
                    val previousId = targetCascadeId
                    migrateLocalSteps(previousId, createdId)
                    targetCascadeId = createdId
                    projectionStorage.removeOutbox(currentOutboxEntry.id)
                    currentOutboxEntry = currentOutboxEntry.copy(
                        cascadeId = createdId,
                        isOptimisticDraft = false,
                    )
                    projectionStorage.enqueueOutbox(currentOutboxEntry)
                    onCascadeIdAllocated?.invoke(previousId, createdId)
                }
            }

            suspend fun dispatchSend(cid: String) = coroutineScope {
                val delayedStreamJob = if (onInFlightSendReadyForStream != null &&
                    cid.isNotEmpty() &&
                    !isOptimisticLocalDraftId(cid)
                ) {
                    launch {
                        delay(1_200L)
                        onInFlightSendReadyForStream.invoke(cid)
                    }
                } else {
                    null
                }
                try {
                    resolvedClient.sendUserCascadeMessage(
                        cascadeId = cid,
                        message = effectiveMessage,
                        attachments = attachments,
                        modelId = modelId,
                        effort = effort,
                        mode = mode,
                        agentPersona = agentPersona,
                        isCloud = isCloud,
                        permissionPreset = permissionPreset,
                        instanceUuidOverride = instanceUuidOverride,
                        isModelAlias = isModelAlias,
                        deliveryStrategy = deliveryStrategy,
                        clientMessageId = currentOutboxEntry.clientMessageId,
                    )
                } finally {
                    delayedStreamJob?.cancel()
                }
            }

            if (!directCloudAtomicSent) {
                try {
                    dispatchSend(targetCascadeId)
                } catch (sendErr: CancellationException) {
                    throw sendErr
                } catch (sendErr: Throwable) {
                    if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(sendErr)) {
                        throw sendErr
                    }
                    if (didCallStartCascade) {
                        // Brief settle delay in case the newly allocated cascade executor is still registering
                        delay(350L)
                        dispatchSend(targetCascadeId)
                    } else if (hasNoPriorServerTurns) {
                        // Conversation had 0 server-persisted assistant/tool turns (evicted empty draft or prior first-send
                        // failure): allocate a fresh server cascade transparently and deliver the user's message.
                        didCallStartCascade = true
                        val atomicFreshId = if (isCloud) {
                            resolvedClient.tryStartAndSendDirectCloudCascade(
                                workspaceUri = workspaceUri,
                                message = effectiveMessage,
                                attachments = attachments,
                                modelId = modelId,
                                permissionPreset = permissionPreset,
                                cloudProjectId = cloudProjectId,
                                isModelAlias = isModelAlias,
                            )
                        } else {
                            null
                        }
                        val freshId = if (!atomicFreshId.isNullOrEmpty()) {
                            directCloudAtomicSent = true
                            atomicFreshId
                        } else {
                            resolvedClient.startCascade(
                                workspaceUri = workspaceUri,
                                initialPrompt = "",
                                modelId = modelId,
                                cloudProjectId = cloudProjectId,
                                isCloud = isCloud,
                                instanceUuidOverride = instanceUuidOverride,
                                localProjectId = if (isCloud) null else localProjectId,
                            )
                        }
                        if (freshId.isNotEmpty()) {
                            didAllocateServerCascade = true
                        }
                        if (freshId.isNotEmpty() && freshId != targetCascadeId) {
                            preSendPersistJob.join()
                            val previousId = targetCascadeId
                            migrateLocalSteps(previousId, freshId)
                            targetCascadeId = freshId
                            projectionStorage.removeOutbox(currentOutboxEntry.id)
                            currentOutboxEntry = currentOutboxEntry.copy(
                                cascadeId = freshId,
                                isOptimisticDraft = false,
                            )
                            projectionStorage.enqueueOutbox(currentOutboxEntry)
                            onCascadeIdAllocated?.invoke(previousId, freshId)
                        }
                        if (!directCloudAtomicSent) {
                            dispatchSend(targetCascadeId)
                        }
                    } else {
                        throw sendErr
                    }
                }
            }

            preSendPersistJob.join()
            projectionStorage.removeOutbox(currentOutboxEntry.id)
            projectionStorage.removeFailedSend(targetCascadeId)
            markStepQueued(
                cascadeId = targetCascadeId,
                stepIndex = nextStepIndex,
                queued = false,
                persistToDisk = !hasMissingHistoricalPrefix,
            )
            _state.update { prev ->
                prev.copy(
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                    lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                    retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
                )
            }
            refreshOutboxCount()
            SendMessageOutcome(targetCascadeId, dispatchedLive = true, queuedInOutbox = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            preSendPersistJob.join()
            if (!didCallStartCascade &&
                targetCascadeId.isNotEmpty() &&
                !isOptimisticLocalDraftId(targetCascadeId) &&
                hasConfirmedMatchingUserInput(
                    cascadeId = targetCascadeId,
                    baselineMaxStepIndex = baselineMaxStepIndex,
                    normalizedPrompt = normalizedPrompt,
                )
            ) {
                projectionStorage.removeOutbox(currentOutboxEntry.id)
                markStepQueued(
                    cascadeId = targetCascadeId,
                    stepIndex = nextStepIndex,
                    queued = false,
                    persistToDisk = !hasMissingHistoricalPrefix,
                )
                refreshOutboxCount()
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                        lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                    )
                }
                return@coroutineScope SendMessageOutcome(targetCascadeId, dispatchedLive = true, queuedInOutbox = false)
            }
            val isInstanceUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            val isOffline = if (isCloud && effectiveNetworkReachable) {
                false
            } else {
                shouldQueueSendFailureInOutbox(e, isDeviceNetworkReachable = effectiveNetworkReachable)
            }
            val formattedError = ProtocolCompatibilityEngine.formatUserFacingSendError(e)
            if (isOffline) {
                val nextRetryMs = currentTimeMillis() + OutboxRetryPolicy.BACKOFF_DELAYS_MS.first()
                currentOutboxEntry = currentOutboxEntry.copy(
                    cascadeId = targetCascadeId,
                    isOptimisticDraft = (isOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId)) && !didAllocateServerCascade,
                    nextRetryAtEpochMs = nextRetryMs,
                    lastErrorMessage = formattedError,
                )
                projectionStorage.updateOutbox(currentOutboxEntry)
                markStepQueued(targetCascadeId, nextStepIndex, queued = true)
                updateRetryingOutboxStatus(
                    OutboxRetryStatus(
                        cascadeId = targetCascadeId,
                        stepIndex = nextStepIndex,
                        attemptCount = currentOutboxEntry.retryCount,
                        maxAttempts = OutboxRetryPolicy.MAX_AUTO_RETRIES,
                        nextRetryAtEpochMs = nextRetryMs,
                        isRetryingNow = false,
                        lastErrorMessage = formattedError,
                    )
                )
                refreshOutboxCount()
                SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = true,
                    errorMessage = formattedError,
                    hostOfflineDetected = isInstanceUnregistered ||
                        (e is AntigravityRpcError.HttpError && e.statusCode in setOf(502, 503, 504)),
                )
            } else {
                projectionStorage.removeOutbox(currentOutboxEntry.id)
                val failedRequest = FailedSendRequest(
                    cascadeId = targetCascadeId,
                    stepIndex = nextStepIndex,
                    message = effectiveMessage,
                    workspaceUri = workspaceUri,
                    attachments = attachments,
                    modelId = modelId,
                    effort = effort,
                    mode = mode,
                    agentPersona = agentPersona,
                    isCloud = isCloud,
                    cloudProjectId = cloudProjectId,
                    localProjectId = if (isCloud) null else localProjectId,
                    permissionPreset = permissionPreset,
                    instanceUuidOverride = instanceUuidOverride,
                    isOptimisticDraft = (isOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId)) && !didAllocateServerCascade,
                    isModelAlias = isModelAlias,
                    knownStepCount = knownStepCount,
                    deliveryStrategy = deliveryStrategy,
                    errorMessage = formattedError,
                    attemptCount = 0,
                    failedAtEpochMs = currentTimeMillis(),
                    clientMessageId = resolvedClientMessageId,
                )
                projectionStorage.saveFailedSend(failedRequest)
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = formatSendBannerMessage(formattedError),
                        lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId + (targetCascadeId to failedRequest),
                        retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
                    )
                }
                refreshOutboxCount()
                SendMessageOutcome(
                    resolvedCascadeId = targetCascadeId,
                    dispatchedLive = false,
                    queuedInOutbox = false,
                    errorMessage = formattedError,
                    hostOfflineDetected = false,
                )
            }
            } finally {
                withContext(NonCancellable) {
                    outboxMutex.withLock { inFlightOutboxIds.remove(currentOutboxEntry.id) }
                }
            }
        }
        }
    }

    @Throws(Throwable::class)
    public suspend fun retryLastFailedSend(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        isDeviceNetworkReachable: Boolean = true,
        isVerificationMode: Boolean = this.isVerificationMode,
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
    ): SendMessageOutcome? {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        val failed = _state.value.lastFailedSendByCascadeId[targetCascadeId] ?: return null
        val normalizedFailedPrompt = normalizeOptimisticPrompt(failed.message)
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val existingPending = prev[targetCascadeId].orEmpty()
            val lastIdx = existingPending.indexOfLast {
                it.step.stepIndex == failed.stepIndex || it.normalizedPrompt == normalizedFailedPrompt
            }
            if (lastIdx < 0) {
                prev
            } else {
                val nextPending = existingPending.filterIndexed { idx, _ -> idx != lastIdx }
                if (nextPending.isEmpty()) prev - targetCascadeId else prev + (targetCascadeId to nextPending)
            }
        }
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val dedupedSteps = if (currentSteps.lastOrNull()?.let {
                it.stepIndex == failed.stepIndex &&
                    it.type == CortexStepType.USER_INPUT &&
                    it.userInput == failed.message
            } == true
        ) {
            currentSteps.dropLast(1)
        } else {
            currentSteps
        }
        putSteps(targetCascadeId, dedupedSteps)
        projectionStorage.saveSteps(targetCascadeId, dedupedSteps)
        projectionStorage.removeFailedSend(targetCascadeId)
        _state.update { prev ->
            prev.copy(
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        return sendMessage(
            client = client,
            cascadeId = targetCascadeId,
            message = failed.message,
            workspaceUri = failed.workspaceUri,
            attachments = failed.attachments,
            modelId = failed.modelId,
            effort = failed.effort,
            mode = failed.mode,
            agentPersona = failed.agentPersona,
            isCloud = failed.isCloud,
            cloudProjectId = failed.cloudProjectId,
            localProjectId = failed.localProjectId,
            permissionPreset = failed.permissionPreset,
            instanceUuidOverride = failed.instanceUuidOverride,
            isDeviceNetworkReachable = isDeviceNetworkReachable,
            isOptimisticDraft = failed.isOptimisticDraft,
            isVerificationMode = isVerificationMode,
            isModelAlias = failed.isModelAlias,
            knownStepCount = failed.knownStepCount,
            deliveryStrategy = failed.deliveryStrategy,
            onInFlightSendReadyForStream = onInFlightSendReadyForStream,
            clientMessageId = failed.clientMessageId,
        )
    }

    /**
     * Permanently dismisses/deletes a failed unsent message for [cascadeId], clearing both in-memory
     * and disk-persisted failure records plus the unsent optimistic user bubble.
     *
     * Returns `true` when [cascadeId] is an unmaterialized local draft (`cas-*`/`cascade-new-*`)
     * that now has zero remaining steps so the caller can also remove the empty draft summary.
     */
    @Throws(Throwable::class)
    public suspend fun dismissFailedSend(cascadeId: String): Boolean {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        if (targetCascadeId.isBlank()) return false
        val failed = _state.value.lastFailedSendByCascadeId[targetCascadeId]
        projectionStorage.removeFailedSend(targetCascadeId)
        val pendingOutbox = projectionStorage.loadPendingOutbox()
        for (entry in pendingOutbox) {
            if (entry.cascadeId == targetCascadeId) {
                projectionStorage.removeOutbox(entry.id)
            }
        }
        if (failed != null) {
            val normalizedFailedPrompt = normalizeOptimisticPrompt(failed.message)
            pendingOptimisticTurnsByCascadeId.update { prev ->
                val existingPending = prev[targetCascadeId].orEmpty()
                val filtered = existingPending.filterNot {
                    it.step.stepIndex == failed.stepIndex || it.normalizedPrompt == normalizedFailedPrompt
                }
                if (filtered.isEmpty()) prev - targetCascadeId else prev + (targetCascadeId to filtered)
            }
            val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
            val idxToRemove = currentSteps.indexOfLast {
                it.type == CortexStepType.USER_INPUT &&
                    (it.stepIndex == failed.stepIndex || it.userInput == failed.message)
            }
            val updatedSteps = if (idxToRemove >= 0) {
                currentSteps.filterIndexed { idx, _ -> idx != idxToRemove }
            } else {
                currentSteps
            }
            putSteps(targetCascadeId, updatedSteps)
            projectionStorage.saveSteps(targetCascadeId, updatedSteps)
        }
        val remainingSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val shouldRemoveDraft = isOptimisticLocalDraftId(targetCascadeId) && remainingSteps.isEmpty()
        _state.update { prev ->
            prev.copy(
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        refreshOutboxCount()
        return shouldRemoveDraft
    }

    @Throws(Throwable::class)
    public suspend fun resolveWaitingInteraction(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        stepIndex: Int,
        decision: InteractionDecision,
        workspaceUri: String? = null,
        instanceUuidOverride: String? = null,
        stepOverride: CascadeStep? = null,
        summaryTrajectoryId: String? = null,
        isCloud: Boolean = false,
    ): CascadeUserInteractionPayload {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val currentSubagentWaitings = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
        val matchedSubagentStep = stepOverride?.takeIf { it.isSubagentWaitingStep }
            ?: currentSubagentWaitings.firstOrNull { ws ->
                (stepOverride != null && ws.waitingInteractionKey == stepOverride.waitingInteractionKey) ||
                    (stepOverride == null && ws.stepIndex == stepIndex)
            }
        val isSubagentTarget = matchedSubagentStep != null
        val originalStep = if (isSubagentTarget) {
            matchedSubagentStep
        } else {
            currentSteps.firstOrNull { it.stepIndex == stepIndex }
        }
        val targetStep = stepOverride ?: originalStep
            ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex not found in $targetCascadeId")

        val payload = InteractionBuilder.buildPayload(
            step = targetStep,
            decision = decision,
            workspaceUri = workspaceUri,
            summaryTrajectoryId = if (isSubagentTarget) null else summaryTrajectoryId,
        ) ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex has no requestedInteraction")

        val approvalKey = CascadeChatState.approvalStateKey(targetCascadeId, targetStep)
        _state.update {
            it.copy(
                lastDispatchedInteraction = payload,
                submittingApprovalKeys = it.submittingApprovalKeys + approvalKey,
                approvalFailureByKey = it.approvalFailureByKey - approvalKey,
                stepLoadErrorText = if (it.activeCascadeId == targetCascadeId && it.stepLoadErrorText?.startsWith("Approval failed:") == true) {
                    null
                } else {
                    it.stepLoadErrorText
                },
            )
        }

        val outboxEntry = DurableOutboxEntry(
            id = "interaction-${currentTimeMillis()}-${Random.nextInt(1000, 9999)}",
            cascadeId = targetCascadeId,
            kind = OutboxPayloadKind.INTERACTION_APPROVAL,
            stepIndex = stepIndex,
        )
        projectionStorage.enqueueOutbox(outboxEntry)
        refreshOutboxCount()

        try {
            if (client != null) {
                withContext(workDispatcher) {
                    client.handleCascadeUserInteraction(
                        payload = payload,
                        instanceUuidOverride = instanceUuidOverride,
                        isCloud = isCloud,
                    )
                }
            }
            val nextStatus = if (decision is InteractionDecision.Reject) {
                CortexStepStatus.CANCELLED
            } else {
                CortexStepStatus.DONE
            }
            if (isSubagentTarget) {
                val remaining = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId]
                    .orEmpty()
                    .filterNot { it.waitingInteractionKey == targetStep.waitingInteractionKey }
                applySubagentWaitingSteps(targetCascadeId, remaining)
            } else if (currentSteps.isNotEmpty()) {
                val updated = currentSteps.map { step ->
                    if (step.stepIndex == stepIndex) step.copy(status = nextStatus) else step
                }
                putSteps(targetCascadeId, updated)
                projectionStorage.saveSteps(targetCascadeId, updated)
            }
            return payload
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // When the server confirms `input not registered for step N`, the interaction gate has
            // already expired or moved past on the host. Settle it cleanly instead of rolling back
            // into an un-dismissible WAITING + HTTP 500 error loop.
            if (ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(e)) {
                if (isSubagentTarget) {
                    val remaining = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId]
                        .orEmpty()
                        .filterNot { it.waitingInteractionKey == targetStep.waitingInteractionKey }
                    applySubagentWaitingSteps(targetCascadeId, remaining)
                } else {
                    val latestSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                    if (latestSteps.isNotEmpty()) {
                        val settled = latestSteps.map { step ->
                            if (step.stepIndex == stepIndex) step.copy(status = CortexStepStatus.DONE) else step
                        }
                        putSteps(targetCascadeId, settled)
                        projectionStorage.saveSteps(targetCascadeId, settled)
                    }
                }
                _state.update { prev ->
                    prev.copy(
                        approvalFailureByKey = prev.approvalFailureByKey - approvalKey,
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId && prev.stepLoadErrorText?.startsWith("Approval failed:") == true) {
                            null
                        } else {
                            prev.stepLoadErrorText
                        },
                    )
                }
                return payload
            }
            // Explicit rollback: restore waiting status and surface transparent error banner
            val rollbackStep = (originalStep ?: targetStep).copy(status = CortexStepStatus.WAITING)
            if (isSubagentTarget) {
                val existingSub = _state.value.pendingSubagentWaitingStepsByCascadeId[targetCascadeId].orEmpty()
                if (existingSub.none { it.waitingInteractionKey == rollbackStep.waitingInteractionKey }) {
                    applySubagentWaitingSteps(targetCascadeId, existingSub + rollbackStep)
                }
            } else {
                val latestSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
                if (latestSteps.isNotEmpty()) {
                    val rolledBack = latestSteps.map { step ->
                        if (step.stepIndex == stepIndex) rollbackStep else step
                    }
                    putSteps(targetCascadeId, rolledBack)
                    projectionStorage.saveSteps(targetCascadeId, rolledBack)
                }
            }
            val detail = (e.message ?: e::class.simpleName ?: "Unknown error").trim()
            _state.update { prev ->
                prev.copy(
                    approvalFailureByKey = prev.approvalFailureByKey + (approvalKey to detail),
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) {
                        "Approval failed: $detail"
                    } else {
                        prev.stepLoadErrorText
                    },
                )
            }
            throw e
        } finally {
            _state.update { prev ->
                prev.copy(submittingApprovalKeys = prev.submittingApprovalKeys - approvalKey)
            }
            projectionStorage.removeOutbox(outboxEntry.id)
            refreshOutboxCount()
        }
    }

    @Throws(Throwable::class)
    public suspend fun cancelActiveTurn(
        client: AntigravityKmpRpcClient?,
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        invalidateFreshness(cascadeId)
        val currentSteps = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (currentSteps.isNotEmpty()) {
            val updated = currentSteps.map { step ->
                if (step.status == CortexStepStatus.IN_PROGRESS ||
                    step.status == CortexStepStatus.PENDING ||
                    step.status == CortexStepStatus.WAITING
                ) {
                    step.copy(status = CortexStepStatus.CANCELLED)
                } else {
                    step
                }
            }
            putSteps(cascadeId, updated)
        }
        if (client != null) {
            withContext(workDispatcher) {
                client.cancelCascadeInvocation(cascadeId, instanceUuidOverride = instanceUuidOverride)
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun replayPendingOutbox(
        client: AntigravityKmpRpcClient?,
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        isModelAlias: Boolean = false,
        promotePersistentFailureToRetry: Boolean = false,
        incrementRetryOnSkippedUnreachable: Boolean = false,
        maxAutoRetries: Int = OutboxRetryPolicy.MAX_AUTO_RETRIES,
        backoffDelaysMs: List<Long> = OutboxRetryPolicy.BACKOFF_DELAYS_MS,
        shouldReplayEntry: ((DurableOutboxEntry) -> Boolean)? = null,
        unreachableReasonForEntry: ((DurableOutboxEntry) -> String)? = null,
        onCascadeMigrated: ((oldId: String, newId: String, isCloud: Boolean) -> Unit)? = null,
        onEntryReplayed: ((cascadeId: String, isCloud: Boolean) -> Unit)? = null,
        onEntryFailedPermanently: (suspend (FailedSendRequest) -> Unit)? = null,
    ): Int {
        val pending = projectionStorage.loadPendingOutbox()
        if (pending.isEmpty()) {
            _state.update { it.copy(pendingOutboxCount = 0, retryingOutboxByCascadeId = emptyMap()) }
            return 0
        }
        if (client == null && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry) {
            refreshOutboxCount()
            return 0
        }
        var replayed = 0
        val migratedIdMap = mutableMapOf<String, String>()
        val effectiveDelays = backoffDelaysMs.ifEmpty { OutboxRetryPolicy.BACKOFF_DELAYS_MS }
        val effectiveMaxRetries = maxAutoRetries.coerceAtLeast(1)

        suspend fun promoteEntryToPermanentFailure(
            entry: DurableOutboxEntry,
            targetCascadeId: String,
            effectiveModelId: String,
            effectiveEffort: ThinkingEffortLevel,
            effectiveMode: CascadeExecutionMode,
            effectiveIsAlias: Boolean,
            needsStartCascade: Boolean,
            didStart: Boolean,
            reason: String,
            attempts: Int,
            clientMessageId: String? = entry.clientMessageId,
        ) {
            projectionStorage.removeOutbox(entry.id)
            entry.stepIndex?.let { markStepQueued(targetCascadeId, it, queued = false) }
            val failedRequest = FailedSendRequest(
                cascadeId = targetCascadeId,
                stepIndex = entry.stepIndex ?: 0,
                message = entry.messageText.orEmpty(),
                workspaceUri = entry.workspaceUri,
                attachments = entry.attachments,
                modelId = effectiveModelId,
                effort = effectiveEffort,
                mode = effectiveMode,
                agentPersona = entry.agentPersona,
                isCloud = entry.isCloud,
                cloudProjectId = entry.cloudProjectId,
                localProjectId = entry.localProjectId,
                permissionPreset = entry.permissionPreset,
                instanceUuidOverride = entry.instanceUuidOverride,
                isOptimisticDraft = needsStartCascade && !didStart,
                isModelAlias = effectiveIsAlias,
                knownStepCount = entry.knownStepCount,
                deliveryStrategy = entry.deliveryStrategy,
                errorMessage = reason,
                attemptCount = attempts,
                failedAtEpochMs = currentTimeMillis(),
                clientMessageId = clientMessageId,
            )
            projectionStorage.saveFailedSend(failedRequest)
            _state.update { prev ->
                prev.copy(
                    stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) {
                        formatSendBannerMessage(reason)
                    } else {
                        prev.stepLoadErrorText
                    },
                    lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId + (targetCascadeId to failedRequest),
                    retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId - entry.cascadeId,
                )
            }
            onEntryFailedPermanently?.invoke(failedRequest)
        }

        for (entry in pending) {
            if (entry.kind != OutboxPayloadKind.USER_MESSAGE || entry.messageText.isNullOrBlank()) {
                projectionStorage.removeOutbox(entry.id)
                continue
            }
            val effectiveModelId = entry.modelId?.takeIf { it.isNotBlank() } ?: modelId
            val effectiveEffort = entry.effort ?: effort
            val effectiveMode = entry.mode ?: mode
            val effectiveIsAlias = if (entry.modelId != null) entry.isModelAlias else isModelAlias
            var targetCascadeId = migratedIdMap[entry.cascadeId] ?: entry.cascadeId
            val needsStartCascade = targetCascadeId.isBlank() ||
                isOptimisticLocalDraftId(targetCascadeId) ||
                (entry.isOptimisticDraft && entry.cascadeId !in migratedIdMap)

            val canAttemptNow = client != null && (shouldReplayEntry == null || shouldReplayEntry(entry))
            if (!canAttemptNow) {
                if (!incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry) {
                    continue
                }
                val claimedSkipped = outboxMutex.withLock {
                    if (entry.id in inFlightOutboxIds) {
                        false
                    } else {
                        inFlightOutboxIds.add(entry.id)
                        true
                    }
                }
                if (!claimedSkipped) continue
                try {
                    val nextAttempt = entry.retryCount + 1
                    val reason = unreachableReasonForEntry?.invoke(entry)
                        ?: entry.lastErrorMessage?.takeIf { it.isNotBlank() }
                        ?: "Host is offline"
                    if (promotePersistentFailureToRetry || nextAttempt >= effectiveMaxRetries) {
                        promoteEntryToPermanentFailure(
                            entry = entry,
                            targetCascadeId = targetCascadeId,
                            effectiveModelId = effectiveModelId,
                            effectiveEffort = effectiveEffort,
                            effectiveMode = effectiveMode,
                            effectiveIsAlias = effectiveIsAlias,
                            needsStartCascade = needsStartCascade,
                            didStart = false,
                            reason = reason,
                            attempts = nextAttempt,
                        )
                    } else {
                        val nextDelayMs = effectiveDelays.getOrElse(nextAttempt) { effectiveDelays.last() }
                        val nextRetryAt = currentTimeMillis() + nextDelayMs
                        val updatedEntry = entry.copy(
                            cascadeId = targetCascadeId,
                            retryCount = nextAttempt,
                            nextRetryAtEpochMs = nextRetryAt,
                            lastErrorMessage = reason,
                        )
                        projectionStorage.updateOutbox(updatedEntry)
                        updateRetryingOutboxStatus(
                            OutboxRetryStatus(
                                cascadeId = targetCascadeId,
                                stepIndex = entry.stepIndex ?: 0,
                                attemptCount = nextAttempt,
                                maxAttempts = effectiveMaxRetries,
                                nextRetryAtEpochMs = nextRetryAt,
                                isRetryingNow = false,
                                lastErrorMessage = reason,
                            )
                        )
                    }
                } finally {
                    withContext(NonCancellable) {
                        outboxMutex.withLock { inFlightOutboxIds.remove(entry.id) }
                    }
                }
                continue
            }

            val claimed = outboxMutex.withLock {
                if (entry.id in inFlightOutboxIds) {
                    false
                } else {
                    inFlightOutboxIds.add(entry.id)
                    true
                }
            }
            if (!claimed) continue

            updateRetryingOutboxStatus(
                OutboxRetryStatus(
                    cascadeId = targetCascadeId,
                    stepIndex = entry.stepIndex ?: 0,
                    attemptCount = entry.retryCount,
                    maxAttempts = effectiveMaxRetries,
                    nextRetryAtEpochMs = entry.nextRetryAtEpochMs,
                    isRetryingNow = true,
                    lastErrorMessage = entry.lastErrorMessage,
                )
            )
            var didStart = false
            var directCloudAtomicSent = false
            try {
                val activeClient = client!!
                if (needsStartCascade) {
                    didStart = true
                    val atomicCreatedId = if (entry.isCloud) {
                        activeClient.tryStartAndSendDirectCloudCascade(
                            workspaceUri = entry.workspaceUri,
                            message = entry.messageText,
                            attachments = entry.attachments,
                            modelId = effectiveModelId,
                            permissionPreset = entry.permissionPreset,
                            cloudProjectId = entry.cloudProjectId,
                            isModelAlias = effectiveIsAlias,
                        )
                    } else {
                        null
                    }
                    val createdId = if (!atomicCreatedId.isNullOrEmpty()) {
                        directCloudAtomicSent = true
                        atomicCreatedId
                    } else {
                        activeClient.startCascade(
                            workspaceUri = entry.workspaceUri,
                            initialPrompt = "",
                            modelId = effectiveModelId,
                            cloudProjectId = entry.cloudProjectId,
                            isCloud = entry.isCloud,
                            instanceUuidOverride = entry.instanceUuidOverride,
                            localProjectId = if (entry.isCloud) null else entry.localProjectId,
                        )
                    }
                    if (createdId.isNotEmpty() && createdId != targetCascadeId) {
                        val oldId = targetCascadeId
                        migrateLocalSteps(oldId, createdId)
                        migratedIdMap[oldId] = createdId
                        targetCascadeId = createdId
                        onCascadeMigrated?.invoke(oldId, createdId, entry.isCloud)
                    }
                }
                val stableReplayClientMessageId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "msg-${entry.createdAtEpochMs}-${entry.id.hashCode().and(0x7fffffff)}"
                if (!directCloudAtomicSent) {
                    val entryBaseline = entry.baselineMaxStepIndex
                    val entryPromptNorm = normalizeOptimisticPrompt(entry.messageText)
                    var alreadyCommittedOnServer = !needsStartCascade &&
                        entryBaseline != null &&
                        targetCascadeId.isNotBlank() &&
                        !isOptimisticLocalDraftId(targetCascadeId) &&
                        hasConfirmedMatchingUserInput(
                            cascadeId = targetCascadeId,
                            baselineMaxStepIndex = entryBaseline,
                            normalizedPrompt = entryPromptNorm,
                        )
                    if (!alreadyCommittedOnServer &&
                        !needsStartCascade &&
                        entry.wasDispatchedOnline &&
                        entryBaseline != null &&
                        targetCascadeId.isNotBlank() &&
                        !isOptimisticLocalDraftId(targetCascadeId)
                    ) {
                        val probeSteps = if (!entry.isCloud && !activeClient.isBinaryProtobufStepsUnsupported(entry.instanceUuidOverride)) {
                            runCatching {
                                activeClient.fetchTrajectoryStepsProtobuf(
                                    cascadeId = targetCascadeId,
                                    startIndex = (entryBaseline + 1).coerceAtLeast(0),
                                    endIndex = maxOf((entry.stepIndex ?: entryBaseline) + 8, entryBaseline + 16),
                                    instanceUuidOverride = entry.instanceUuidOverride,
                                    allowCrossHostFailover = false,
                                    allowNonCriticalRepair = false,
                                    repairUnknownSteps = false,
                                )
                            }.getOrElse { probeErr ->
                                if (probeErr is CancellationException) throw probeErr
                                val cachedConfirmed = confirmedServerSteps(targetCascadeId)
                                runCatching {
                                    withTimeoutOrNull(4_000L) {
                                        activeClient.fetchAllTrajectorySteps(
                                            cascadeId = targetCascadeId,
                                            knownStepCount = maxOf(entryBaseline + 1, cachedConfirmed.size),
                                            isCloud = entry.isCloud,
                                            instanceUuidOverride = entry.instanceUuidOverride,
                                            existingSteps = cachedConfirmed,
                                        )
                                    }.orEmpty()
                                }.getOrElse { fallbackErr ->
                                    if (fallbackErr is CancellationException) throw fallbackErr
                                    emptyList()
                                }
                            }
                        } else {
                            val cachedConfirmed = confirmedServerSteps(targetCascadeId)
                            runCatching {
                                withTimeoutOrNull(4_000L) {
                                    activeClient.fetchAllTrajectorySteps(
                                        cascadeId = targetCascadeId,
                                        knownStepCount = maxOf(entryBaseline + 1, cachedConfirmed.size),
                                        isCloud = entry.isCloud,
                                        instanceUuidOverride = entry.instanceUuidOverride,
                                        existingSteps = cachedConfirmed,
                                    )
                                }.orEmpty()
                            }.getOrElse { fallbackErr ->
                                if (fallbackErr is CancellationException) throw fallbackErr
                                emptyList()
                            }
                        }
                        if (probeSteps.any { step ->
                                step.stepIndex > entryBaseline &&
                                    step.type == CortexStepType.USER_INPUT &&
                                    optimisticPromptMatchesRemote(step.userInput, entryPromptNorm)
                            }
                        ) {
                            alreadyCommittedOnServer = true
                        }
                    }
                    if (!alreadyCommittedOnServer) {
                        activeClient.sendUserCascadeMessage(
                            cascadeId = targetCascadeId,
                            message = entry.messageText,
                            attachments = entry.attachments,
                            modelId = effectiveModelId,
                            effort = effectiveEffort,
                            mode = effectiveMode,
                            agentPersona = entry.agentPersona,
                            isCloud = entry.isCloud,
                            permissionPreset = entry.permissionPreset,
                            instanceUuidOverride = entry.instanceUuidOverride,
                            isModelAlias = effectiveIsAlias,
                            deliveryStrategy = entry.deliveryStrategy,
                            clientMessageId = stableReplayClientMessageId,
                        )
                    }
                }
                projectionStorage.removeOutbox(entry.id)
                projectionStorage.removeFailedSend(targetCascadeId)
                if (entry.cascadeId != targetCascadeId) {
                    projectionStorage.removeFailedSend(entry.cascadeId)
                }
                entry.stepIndex?.let { markStepQueued(targetCascadeId, it, queued = false) }
                _state.update { prev ->
                    prev.copy(
                        stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                        lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId - entry.cascadeId,
                        retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId - entry.cascadeId,
                    )
                }
                onEntryReplayed?.invoke(targetCascadeId, entry.isCloud)
                replayed += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val nextAttempt = entry.retryCount + 1
                val formattedError = ProtocolCompatibilityEngine.formatUserFacingSendError(e)
                val shouldKeepQueued = !promotePersistentFailureToRetry &&
                    nextAttempt < effectiveMaxRetries &&
                    shouldQueueSendFailureInOutbox(e, isDeviceNetworkReachable = true)
                val stableFailedClientMessageId = entry.clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "msg-${entry.createdAtEpochMs}-${entry.id.hashCode().and(0x7fffffff)}"
                if (shouldKeepQueued) {
                    val nextDelayMs = effectiveDelays.getOrElse(nextAttempt) { effectiveDelays.last() }
                    val nextRetryAt = currentTimeMillis() + nextDelayMs
                    val updatedEntry = entry.copy(
                        cascadeId = targetCascadeId,
                        isOptimisticDraft = if (didStart) false else entry.isOptimisticDraft,
                        retryCount = nextAttempt,
                        nextRetryAtEpochMs = nextRetryAt,
                        lastErrorMessage = formattedError,
                        clientMessageId = stableFailedClientMessageId,
                        wasDispatchedOnline = true,
                    )
                    projectionStorage.updateOutbox(updatedEntry)
                    updateRetryingOutboxStatus(
                        OutboxRetryStatus(
                            cascadeId = targetCascadeId,
                            stepIndex = entry.stepIndex ?: 0,
                            attemptCount = nextAttempt,
                            maxAttempts = effectiveMaxRetries,
                            nextRetryAtEpochMs = nextRetryAt,
                            isRetryingNow = false,
                            lastErrorMessage = formattedError,
                        )
                    )
                } else {
                    promoteEntryToPermanentFailure(
                        entry = entry,
                        targetCascadeId = targetCascadeId,
                        effectiveModelId = effectiveModelId,
                        effectiveEffort = effectiveEffort,
                        effectiveMode = effectiveMode,
                        effectiveIsAlias = effectiveIsAlias,
                        needsStartCascade = needsStartCascade,
                        didStart = didStart,
                        reason = formattedError,
                        attempts = nextAttempt,
                        clientMessageId = stableFailedClientMessageId,
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    outboxMutex.withLock { inFlightOutboxIds.remove(entry.id) }
                }
            }
        }
        refreshOutboxCount()
        return replayed
    }

    public fun parseMarkdown(markdown: String): List<MarkdownBlock> {
        markdownCache[markdown]?.let { return it }
        val parsed = AntigravityMarkdownParser.parse(markdown)
        if (markdownCache.size >= 256) {
            markdownCache.keys.firstOrNull()?.let { markdownCache.remove(it) }
        }
        markdownCache[markdown] = parsed
        return parsed
    }

    public fun clear(clearPersistedDrafts: Boolean = false) {
        markdownCache.clear()
        syncedMarkersByCascadeId.value = emptyMap()
        pendingOptimisticTurnsByCascadeId.value = emptyMap()
        confirmedServerStepsByCascadeId.value = emptyMap()
        if (clearPersistedDrafts) {
            draftPersistJob?.cancel()
            draftPersistJob = null
            pendingDraftPersist = null
            if (!isVerificationMode) {
                preferencesStore.putString(KEY_COMPOSER_DRAFTS, null)
            }
            _state.value = CascadeChatState()
        } else if (!isVerificationMode) {
            flushPendingDraftPersistence()
            val (persistedHome, persistedConversations) = loadPersistedDrafts(preferencesStore)
            _state.value = CascadeChatState(
                homeDraftInputText = persistedHome,
                draftsByCascadeId = persistedConversations,
            )
        } else {
            draftPersistJob?.cancel()
            draftPersistJob = null
            pendingDraftPersist = null
            _state.value = CascadeChatState()
        }
    }

    internal fun mergeIncomingWithCachedPrefix(
        existing: List<CascadeStep>,
        incoming: List<CascadeStep>,
        preserveUnmatchedRecentSteers: Boolean = true,
        totalLengthHint: Int? = null,
        isSnapshotComplete: Boolean = true,
        steerSourceSteps: List<CascadeStep>? = null,
    ): List<CascadeStep> {
        if (incoming.isEmpty()) return existing
        val canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        if (existing.isEmpty()) return canonicalIncoming
        val canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        val firstIncomingIdx = canonicalIncoming.first().stepIndex
        val firstExistingIdx = canonicalExisting.first().stepIndex
        val isSparseOrPartialUpdate = firstIncomingIdx > 0 ||
            (!isSnapshotComplete && totalLengthHint != null && canonicalIncoming.size < totalLengthHint)
        val baseMerged: List<CascadeStep> = if (isSparseOrPartialUpdate && firstExistingIdx <= firstIncomingIdx) {
            val byIndex = LinkedHashMap<Int, CascadeStep>(canonicalExisting.size + canonicalIncoming.size)
            for (step in canonicalExisting) {
                if (totalLengthHint == null || totalLengthHint < 0 || step.stepIndex < totalLengthHint) {
                    byIndex[step.stepIndex] = step
                }
            }
            for (step in canonicalIncoming) {
                if (totalLengthHint == null || totalLengthHint < 0 || step.stepIndex < totalLengthHint) {
                    byIndex[step.stepIndex] = step
                }
            }
            byIndex.values.sortedBy { it.stepIndex }
        } else {
            canonicalIncoming
        }
        val steerSource = steerSourceSteps ?: existing
        val steeredExisting = steerSource.filter {
            it.type == CortexStepType.USER_INPUT &&
                it.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION &&
                !it.userInput.isNullOrBlank()
        }
        if (steeredExisting.isEmpty()) return baseMerged

        // Match each steered user message by occurrence count (priorCount of identical normalized
        // user messages strictly before it) rather than a global text Set so repeated short phrases
        // like "ok" / "continue" never collide with earlier turns and disappear.
        val mergedUserIndicesByNormText = mutableMapOf<String, MutableList<Int>>()
        baseMerged.forEachIndexed { pos, step ->
            if (step.type == CortexStepType.USER_INPUT) {
                val norm = normalizeOptimisticPrompt(step.userInput)
                if (norm.isNotEmpty()) {
                    mergedUserIndicesByNormText.getOrPut(norm) { mutableListOf() }.add(pos)
                }
            }
        }
        val positionsToTag = mutableSetOf<Int>()
        val unmatchedSteers = mutableListOf<CascadeStep>()
        for (localSteer in steeredExisting) {
            val norm = normalizeOptimisticPrompt(localSteer.userInput)
            if (norm.isEmpty()) continue
            val priorCount = steerSource.count {
                it.type == CortexStepType.USER_INPUT &&
                    it.stepIndex < localSteer.stepIndex &&
                    normalizeOptimisticPrompt(it.userInput) == norm
            }
            val matchesInMerged = mergedUserIndicesByNormText[norm].orEmpty()
            if (matchesInMerged.size > priorCount) {
                positionsToTag.add(matchesInMerged[priorCount])
            } else {
                unmatchedSteers.add(localSteer)
            }
        }

        val tagged = if (positionsToTag.isEmpty()) {
            baseMerged
        } else {
            baseMerged.mapIndexed { pos, step ->
                if (pos in positionsToTag && step.deliveryStrategy == MessageDeliveryStrategy.UNSPECIFIED) {
                    step.copy(deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION)
                } else {
                    step
                }
            }
        }

        if (!preserveUnmatchedRecentSteers || unmatchedSteers.isEmpty()) return tagged

        // Keep recent optimistic mid-turn Steer steps visible while the active tool finishes before
        // the server injects them at the next model invocation.
        val nowMs = currentTimeMillis()
        val isActivelyStreaming = hasActiveOrPendingSteps(tagged)
        val maxKeepAgeMs = if (isActivelyStreaming) 600_000L else 300_000L
        val missingRecentSteers = unmatchedSteers.filter { localSteer ->
            val ageMs = nowMs - localSteer.createdAtEpochMs
            localSteer.createdAtEpochMs > 0L && ageMs in 0L..maxKeepAgeMs
        }
        if (missingRecentSteers.isEmpty()) return tagged
        var tailIdx = (tagged.maxOfOrNull { it.stepIndex } ?: -1) + 1
        val preservedTail = missingRecentSteers.map { steerStep ->
            val adjusted = steerStep.copy(stepIndex = tailIdx)
            tailIdx += 1
            adjusted
        }
        return tagged + preservedTail
    }

    internal fun replaceRepairedStep(cascadeId: String, step: CascadeStep) {
        val current = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (current.isEmpty()) return
        val idx = current.indexOfFirst { it.stepIndex == step.stepIndex }
        if (idx < 0) return
        val updated = current.toMutableList()
        updated[idx] = step
        putSteps(cascadeId, updated)
    }

    private fun compactStepsForDisk(steps: List<CascadeStep>): List<CascadeStep> =
        steps.map { step ->
            if (step.isQueuedInOutbox || step.attachedMedia.isEmpty()) {
                step
            } else {
                val compacted = step.attachedMedia.map { it.compactedForDiskCache() }
                if (compacted == step.attachedMedia) step else step.copy(attachedMedia = compacted)
            }
        }

    private suspend fun saveStepsToDisk(cascadeId: String, steps: List<CascadeStep>) {
        projectionStorage.saveSteps(cascadeId, compactStepsForDisk(steps))
    }

    private fun putSteps(cascadeId: String, steps: List<CascadeStep>) {
        val sanitized = CascadeStep.canonicalizeSteps(steps.map { it.sanitizingLegacyCorruptedMcpStep() })
        val pendingIndices = pendingOptimisticTurnsByCascadeId.value[cascadeId]
            ?.map { it.step.stepIndex }
            ?.toSet()
            .orEmpty()
        // Precompute merged steps and display items outside `_state.update` so CAS retries
        // never re-run O(N) `buildDisplayItems` work.
        val previousStepsSnapshot = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val merged = StepMediaAttachment.preserveLocalMediaAcrossSync(previousStepsSnapshot, sanitized)
        val displayItems = CascadeDisplayItem.buildDisplayItems(merged)
        val nextRev = ++nextTimelineRevision
        _state.update { prev ->
            val nextPendingMap = if (pendingIndices.isEmpty()) {
                prev.pendingOptimisticStepIndicesByCascadeId - cascadeId
            } else {
                prev.pendingOptimisticStepIndicesByCascadeId + (cascadeId to pendingIndices)
            }
            prev.copy(
                stepsByCascadeId = prev.stepsByCascadeId + (cascadeId to merged),
                displayItemsByCascadeId = prev.displayItemsByCascadeId + (cascadeId to displayItems),
                timelineRevisionByCascadeId = prev.timelineRevisionByCascadeId + (cascadeId to nextRev),
                pendingOptimisticStepIndicesByCascadeId = nextPendingMap,
            )
        }
    }

    private suspend fun migrateLocalSteps(oldId: String, newId: String) {
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val migratedTurns = prev[oldId]?.map { turn ->
                turn.copy(
                    isBrandNewSession = true,
                    step = turn.step.copy(cascadeId = newId),
                )
            }
            if (migratedTurns.isNullOrEmpty()) {
                prev - oldId
            } else {
                (prev - oldId) + (newId to (prev[newId].orEmpty() + migratedTurns))
            }
        }
        val migratedConfirmed = confirmedServerStepsByCascadeId.value[oldId]
            ?.map { it.copy(cascadeId = newId) }
        if (migratedConfirmed != null) {
            confirmedServerStepsByCascadeId.update { prev ->
                (prev - oldId) + (newId to migratedConfirmed)
            }
        } else {
            confirmedServerStepsByCascadeId.update { it - oldId }
        }
        val oldMigrated = _state.value.stepsByCascadeId[oldId].orEmpty().map { it.copy(cascadeId = newId) }
        val existingNew = _state.value.stepsByCascadeId[newId].orEmpty()
        val finalSteps = if (existingNew.isNotEmpty()) {
            mergeRemoteStepsPreservingOptimisticTurn(newId, existingNew)
        } else {
            oldMigrated
        }
        val display = CascadeDisplayItem.buildDisplayItems(finalSteps)
        var migratedFailed: FailedSendRequest? = null
        val oldDraftKey = canonicalDraftKey(oldId)
        val newDraftKey = canonicalDraftKey(newId)
        var migratedHome = ""
        var migratedDrafts: Map<String, String> = emptyMap()
        var shouldPersistMigratedDraft = false
        _state.update { prev ->
            val nextSteps = prev.stepsByCascadeId.toMutableMap().apply {
                remove(oldId)
                put(newId, finalSteps)
            }
            val nextDisplay = prev.displayItemsByCascadeId.toMutableMap().apply {
                remove(oldId)
                put(newId, display)
            }
            val nextFailed = prev.lastFailedSendByCascadeId.toMutableMap().apply {
                remove(oldId)?.let {
                    val moved = it.copy(cascadeId = newId, isOptimisticDraft = false)
                    migratedFailed = moved
                    put(newId, moved)
                }
            }
            val nextRetrying = prev.retryingOutboxByCascadeId.toMutableMap().apply {
                remove(oldId)?.let { put(newId, it.copy(cascadeId = newId)) }
            }
            val nextMigrations = LinkedHashMap(prev.lastMigratedCascadeIds).apply {
                put(oldId, newId)
                while (size > 16) {
                    keys.firstOrNull()?.let(::remove)
                }
            }
            val nextDrafts = if (oldDraftKey.isNotEmpty() && oldDraftKey != newDraftKey && oldDraftKey in prev.draftsByCascadeId) {
                LinkedHashMap(prev.draftsByCascadeId).apply {
                    val carried = remove(oldDraftKey)
                    if (carried != null && newDraftKey.isNotEmpty() && !containsKey(newDraftKey)) {
                        put(newDraftKey, carried)
                    }
                }
            } else {
                prev.draftsByCascadeId
            }
            shouldPersistMigratedDraft = nextDrafts != prev.draftsByCascadeId
            migratedHome = prev.homeDraftInputText
            migratedDrafts = nextDrafts
            prev.copy(
                activeCascadeId = if (prev.activeCascadeId == oldId || prev.activeCascadeId.isEmpty()) newId else prev.activeCascadeId,
                stepsByCascadeId = nextSteps,
                displayItemsByCascadeId = nextDisplay,
                lastFailedSendByCascadeId = nextFailed,
                retryingOutboxByCascadeId = nextRetrying,
                lastMigratedCascadeIds = nextMigrations,
                draftsByCascadeId = nextDrafts,
            )
        }
        if (migratedFailed != null) {
            projectionStorage.removeFailedSend(oldId)
            projectionStorage.saveFailedSend(migratedFailed!!)
        }
        if (shouldPersistMigratedDraft && !isVerificationMode) {
            persistDraftsImmediately(homeDraft = migratedHome, conversationDrafts = migratedDrafts)
        }
        if (finalSteps.isNotEmpty()) {
            saveStepsToDisk(newId, finalSteps)
        }
        if (oldId.isNotBlank() && oldId != newId) {
            projectionStorage.removeSteps(oldId)
        }
    }

    private suspend fun markStepQueued(
        cascadeId: String,
        stepIndex: Int,
        queued: Boolean,
        persistToDisk: Boolean = true,
    ) {
        pendingOptimisticTurnsByCascadeId.update { prev ->
            val existingTurns = prev[cascadeId] ?: return@update prev
            val updatedTurns = existingTurns.map { turn ->
                if (turn.step.stepIndex == stepIndex) {
                    turn.copy(step = turn.step.copy(isQueuedInOutbox = queued))
                } else {
                    turn
                }
            }
            prev + (cascadeId to updatedTurns)
        }
        val current = _state.value.stepsByCascadeId[cascadeId] ?: return
        val updated = current.map { step ->
            if (step.stepIndex == stepIndex && step.type == CortexStepType.USER_INPUT) {
                step.copy(isQueuedInOutbox = queued)
            } else {
                step
            }
        }
        putSteps(cascadeId, updated)
        if (persistToDisk) {
            saveStepsToDisk(cascadeId, updated)
        }
    }

    private fun normalizeOptimisticPrompt(text: String?): String =
        text.orEmpty()
            .trim()
            .lines()
            .joinToString(" ") { it.trim() }
            .trim()
            .lowercase()

    private fun optimisticPromptMatchesRemote(remoteInput: String?, normalizedOptimistic: String): Boolean {
        if (normalizedOptimistic.isEmpty()) return !remoteInput.isNullOrBlank()
        val remoteNorm = normalizeOptimisticPrompt(remoteInput)
        if (remoteNorm.isEmpty()) return false
        return remoteNorm == normalizedOptimistic || remoteNorm.contains(normalizedOptimistic)
    }

    /**
     * Preserves locally sent optimistic `USER_INPUT` turns whenever a remote step fetch or initial
     * `StreamAgentStateUpdates` snapshot returns pre-turn historical steps (`stepIndex <= baselineMaxStepIndex`)
     * before the server executor commits the newly dispatched user message. Once the server snapshot
     * includes the new user turn (or subsequent renderable/error steps past `baselineMaxStepIndex`),
     * retires the pending optimistic entry so zero duplicate bubbles ever appear.
     */
    private fun mergeRemoteStepsPreservingOptimisticTurn(
        cascadeId: String,
        remoteSteps: List<CascadeStep>,
    ): List<CascadeStep> {
        if (remoteSteps.isEmpty() || cascadeId.isEmpty()) return remoteSteps
        val mediaPreservedRemoteSteps = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous = _state.value.stepsByCascadeId[cascadeId].orEmpty(),
            incoming = remoteSteps,
        )
        val pendingList = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        if (pendingList.isEmpty()) return mediaPreservedRemoteSteps

        val nowMs = currentTimeMillis()
        val hasFailedSend = _state.value.lastFailedSendByCascadeId.containsKey(cascadeId)
        val isActivelyStreaming = hasActiveOrPendingSteps(remoteSteps)
        val validPending = pendingList.filter { turn ->
            val keepWhileStreamingSteer = turn.step.deliveryStrategy.isSteer &&
                isActivelyStreaming &&
                turn.step.createdAtEpochMs > 0L &&
                (nowMs - turn.step.createdAtEpochMs) in 0L..600_000L
            nowMs <= turn.expiresAtEpochMs || turn.step.isQueuedInOutbox || hasFailedSend || keepWhileStreamingSteer
        }
        if (validPending.isEmpty()) {
            pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
            return mediaPreservedRemoteSteps
        }

        val consumedRemoteStepIndices = mutableSetOf<Int>()
        val steeredRemoteStepIndices = mutableSetOf<Int>()
        val carriedLocalStepByRemoteStepIndex = mutableMapOf<Int, CascadeStep>()
        val remainingPending = mutableListOf<PendingOptimisticUserTurn>()
        for (turn in validPending) {
            val isSteerTurn = turn.step.deliveryStrategy.isSteer
            val isConfirmedOnServer = if (turn.baselineMaxStepIndex >= 0) {
                val matchingUser = mediaPreservedRemoteSteps.firstOrNull { remote ->
                    remote.stepIndex > turn.baselineMaxStepIndex &&
                        remote.type == CortexStepType.USER_INPUT &&
                        remote.stepIndex !in consumedRemoteStepIndices &&
                        (!isSteerTurn || optimisticPromptMatchesRemote(remote.userInput, turn.normalizedPrompt))
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    if (isSteerTurn) steeredRemoteStepIndices.add(matchingUser.stepIndex)
                    if (turn.step.attachedMedia.isNotEmpty() || turn.step.attachedMentions.isNotEmpty()) {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    true
                } else if (isSteerTurn) {
                    // Never retire a mid-turn Steer just because the active tool emitted new
                    // renderable steps past `baselineMaxStepIndex` before the next invocation.
                    false
                } else {
                    val remoteStartsAfterBaseline = (mediaPreservedRemoteSteps.firstOrNull()?.stepIndex ?: 0) > turn.baselineMaxStepIndex + 1
                    val postSteps = mediaPreservedRemoteSteps.filter { it.stepIndex > turn.baselineMaxStepIndex }
                    remoteStartsAfterBaseline && postSteps.any { it.hasRenderableChatContent || it.isErrorMessageStep }
                }
            } else if (turn.isBrandNewSession) {
                val matchingUser = mediaPreservedRemoteSteps.firstOrNull { remote ->
                    remote.type == CortexStepType.USER_INPUT && remote.stepIndex !in consumedRemoteStepIndices
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    if (isSteerTurn) steeredRemoteStepIndices.add(matchingUser.stepIndex)
                    if (turn.step.attachedMedia.isNotEmpty() || turn.step.attachedMentions.isNotEmpty()) {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    true
                } else {
                    !isSteerTurn && mediaPreservedRemoteSteps.any { it.hasRenderableChatContent || it.isErrorMessageStep }
                }
            } else {
                val matchingUser = mediaPreservedRemoteSteps.lastOrNull { remote ->
                    remote.type == CortexStepType.USER_INPUT &&
                        remote.stepIndex !in consumedRemoteStepIndices &&
                        optimisticPromptMatchesRemote(remote.userInput, turn.normalizedPrompt)
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    if (isSteerTurn) steeredRemoteStepIndices.add(matchingUser.stepIndex)
                    if (turn.step.attachedMedia.isNotEmpty() || turn.step.attachedMentions.isNotEmpty()) {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    true
                } else {
                    false
                }
            }

            if (!isConfirmedOnServer) {
                remainingPending.add(turn)
            }
        }

        val enrichedRemoteSteps = if (carriedLocalStepByRemoteStepIndex.isEmpty()) {
            mediaPreservedRemoteSteps
        } else {
            mediaPreservedRemoteSteps.map { remote ->
                val localStep = carriedLocalStepByRemoteStepIndex[remote.stepIndex]
                if (localStep != null) {
                    StepMediaAttachment.mergeUserStepAttachments(remote = remote, local = localStep)
                } else {
                    remote
                }
            }
        }

        val taggedRemoteSteps = if (steeredRemoteStepIndices.isEmpty()) {
            enrichedRemoteSteps
        } else {
            enrichedRemoteSteps.map { step ->
                if (step.stepIndex in steeredRemoteStepIndices &&
                    step.deliveryStrategy == MessageDeliveryStrategy.UNSPECIFIED
                ) {
                    step.copy(deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION)
                } else {
                    step
                }
            }
        }

        if (remainingPending.isEmpty()) {
            if (pendingList.isNotEmpty()) {
                pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
            }
            return taggedRemoteSteps
        }

        var nextIdx = (taggedRemoteSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1
        val merged = ArrayList<CascadeStep>(taggedRemoteSteps.size + remainingPending.size)
        merged.addAll(taggedRemoteSteps)
        val reindexedRemaining = ArrayList<PendingOptimisticUserTurn>(remainingPending.size)
        for (turn in remainingPending) {
            val adjustedStep = turn.step.copy(
                cascadeId = cascadeId,
                stepIndex = nextIdx,
            )
            merged.add(adjustedStep)
            reindexedRemaining.add(turn.copy(step = adjustedStep))
            nextIdx += 1
        }
        pendingOptimisticTurnsByCascadeId.update { prev ->
            prev + (cascadeId to reindexedRemaining)
        }
        return merged
    }

    private fun updateRetryingOutboxStatus(status: OutboxRetryStatus) {
        if (status.cascadeId.isBlank()) return
        _state.update { prev ->
            prev.copy(retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId + (status.cascadeId to status))
        }
    }

    private fun formatSendBannerMessage(detail: String): String {
        val trimmed = detail.trim()
        if (trimmed.isEmpty()) return "Failed to send message."
        if (trimmed.lowercase().startsWith("failed to send message:")) return trimmed
        return "Failed to send message: $trimmed"
    }

    private suspend fun refreshOutboxCount() {
        val pending = projectionStorage.loadPendingOutbox()
        val activeOutboxCids = pending
            .filter { it.kind == OutboxPayloadKind.USER_MESSAGE }
            .map { it.cascadeId }
            .toSet()
        _state.update { prev ->
            val prunedRetrying = prev.retryingOutboxByCascadeId.filterKeys { it in activeOutboxCids }
            prev.copy(
                pendingOutboxCount = pending.size,
                retryingOutboxByCascadeId = prunedRetrying,
            )
        }
    }

    internal fun shouldQueueSendFailureInOutbox(
        e: Throwable,
        isDeviceNetworkReachable: Boolean,
    ): Boolean {
        if (!isDeviceNetworkReachable) return true
        return when (e) {
            is AntigravityRpcError.HttpError -> {
                if (e.statusCode == 408 || e.statusCode == 413) {
                    false
                } else if (e.statusCode == 504 && isOnlineRequestTimeoutMessage(e.body)) {
                    false
                } else {
                    e.statusCode in setOf(502, 503, 504) ||
                        ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                }
            }
            is AntigravityRpcError.Unauthorized,
            is AntigravityRpcError.DecodingError,
            is AntigravityRpcError.InteractionRejected,
            is AntigravityRpcError.InvalidEndpoint -> false
            else -> !isOnlineRequestTimeoutException(e)
        }
    }

    private fun isOnlineRequestTimeoutMessage(raw: String): Boolean {
        val lower = raw.lowercase()
        if (lower.contains("connect timed out") || lower.contains("connection timed out")) {
            return false
        }
        return lower.contains("antigravity cloud timed out") ||
            lower.contains("the request timed out") ||
            lower.contains("request timeout") ||
            lower.contains("deadline exceeded") ||
            lower.contains("timed out") ||
            lower.contains("timeout")
    }

    private fun isOnlineRequestTimeoutException(root: Throwable): Boolean {
        var cur: Throwable? = root
        var depth = 0
        while (cur != null && depth < 6) {
            val simpleName = cur::class.simpleName.orEmpty()
            if (simpleName.contains("ConnectTimeout", ignoreCase = true)) {
                return false
            }
            val msgLower = cur.message?.lowercase().orEmpty()
            if (msgLower.contains("connect timed out") || msgLower.contains("connection timed out")) {
                return false
            }
            if (simpleName == "HttpRequestTimeoutException" ||
                simpleName == "SocketTimeoutException" ||
                simpleName == "TimeoutCancellationException"
            ) {
                return true
            }
            if (msgLower.contains("the request timed out") ||
                msgLower.contains("request timeout") ||
                msgLower.contains("request timed out") ||
                msgLower.contains("read timed out") ||
                msgLower.contains("write timed out") ||
                msgLower.contains("code=-1001")
            ) {
                return true
            }
            cur = cur.cause
            depth += 1
        }
        return false
    }

    private fun persistDrafts(
        homeDraft: String,
        conversationDrafts: Map<String, String>,
    ) {
        val normalizedHome = normalizePersistedDraft(homeDraft)
        val entries = conversationDrafts.entries.mapNotNull { (id, text) ->
            val normalizedId = canonicalDraftKey(id)
            val normalizedText = normalizePersistedDraft(text)
            if (normalizedId.isEmpty() || normalizedText == null) {
                null
            } else {
                PersistedConversationDraft(id = normalizedId, text = normalizedText)
            }
        }
        if (normalizedHome == null && entries.isEmpty()) {
            preferencesStore.putString(KEY_COMPOSER_DRAFTS, null)
            return
        }
        val encoded = runCatching {
            draftsJson.encodeToString(
                PersistedComposerDraftsPayload(
                    home = normalizedHome,
                    conversations = entries.takeLast(MAX_PERSISTED_CONVERSATION_DRAFTS),
                )
            )
        }.getOrNull()
        preferencesStore.putString(KEY_COMPOSER_DRAFTS, encoded)
    }

    public companion object {
        public const val DEFAULT_STEP_CACHE_SOFT_TTL_MS: Long = 120_000L
        internal const val KEY_COMPOSER_DRAFTS: String = "antigravity.kmp.composerDrafts.v1"
        internal const val MAX_PERSISTED_CONVERSATION_DRAFTS: Int = 50
        internal const val MAX_PERSISTED_DRAFT_CHARS: Int = 16_000

        private val draftsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        internal fun isLocalHostOfflineSyncError(error: Throwable): Boolean {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) {
                return true
            }
            val http = error as? AntigravityRpcError.HttpError ?: return false
            if (http.statusCode != 503) return false
            val lower = http.body.lowercase()
            return lower.contains("desktop host is offline") ||
                lower.contains("host is offline") ||
                lower.contains("no reachable") ||
                lower.contains("is currently offline") ||
                lower.contains("no active backend")
        }

        internal fun canonicalDraftKey(cascadeId: String): String =
            AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)

        private fun normalizePersistedDraft(text: String?): String? {
            if (text.isNullOrBlank()) return null
            return if (text.length > MAX_PERSISTED_DRAFT_CHARS) {
                text.take(MAX_PERSISTED_DRAFT_CHARS)
            } else {
                text
            }
        }

        private fun updateConversationDraftMap(
            current: Map<String, String>,
            key: String,
            text: String,
        ): Map<String, String> {
            val normalized = normalizePersistedDraft(text)
            if (normalized == null) {
                return if (key in current) current - key else current
            }
            if (current[key] == normalized && current.keys.lastOrNull() == key) {
                return current
            }
            val ordered = LinkedHashMap<String, String>(current.size + 1)
            for ((k, v) in current) {
                if (k != key) {
                    ordered[k] = v
                }
            }
            ordered[key] = normalized
            while (ordered.size > MAX_PERSISTED_CONVERSATION_DRAFTS) {
                val eldest = ordered.keys.firstOrNull() ?: break
                ordered.remove(eldest)
            }
            return ordered
        }

        private fun loadPersistedDrafts(
            preferencesStore: KeyValuePreferencesStore,
        ): Pair<String, Map<String, String>> {
            val raw = preferencesStore.getString(KEY_COMPOSER_DRAFTS) ?: return "" to emptyMap()
            val payload = runCatching {
                draftsJson.decodeFromString<PersistedComposerDraftsPayload>(raw)
            }.getOrNull() ?: return "" to emptyMap()
            val home = normalizePersistedDraft(payload.home).orEmpty()
            val conversations = LinkedHashMap<String, String>()
            for (entry in payload.conversations) {
                val key = canonicalDraftKey(entry.id)
                val value = normalizePersistedDraft(entry.text)
                if (key.isNotEmpty() && value != null) {
                    conversations.remove(key)
                    conversations[key] = value
                }
            }
            while (conversations.size > MAX_PERSISTED_CONVERSATION_DRAFTS) {
                val eldest = conversations.keys.firstOrNull() ?: break
                conversations.remove(eldest)
            }
            return home to conversations
        }
    }
}

@Serializable
private data class PersistedConversationDraft(
    val id: String,
    val text: String,
)

@Serializable
private data class PersistedComposerDraftsPayload(
    val home: String? = null,
    val conversations: List<PersistedConversationDraft> = emptyList(),
)

/**
 * Matches only unsynced client-side optimistic draft IDs:
 * - KMP / Android drafts: `cascade-new-<timestamp>-<rand>`
 * - iOS drafts: `cas-<8hex>` (12 chars, generated via `UUID().uuidString.prefix(8)`)
 * Does NOT match server or fixture IDs like `cas-rate-limiter` or `cas-coordinator-stream-1`.
 */
internal fun isOptimisticLocalDraftId(cascadeId: String): Boolean {
    if (cascadeId.startsWith("cascade-new-")) return true
    if (cascadeId.length == 12 && cascadeId.startsWith("cas-")) {
        for (i in 4 until 12) {
            val c = cascadeId[i]
            val isHex = (c in '0'..'9') || (c in 'a'..'f') || (c in 'A'..'F')
            if (!isHex) return false
        }
        return true
    }
    return false
}
