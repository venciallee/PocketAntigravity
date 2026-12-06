package dev.antigravity.shared.domain

import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ConversationTurnSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.StructuredQuestionStepItem
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.deriveLocalRevertFilePreviews
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostCapability
import dev.antigravity.shared.protocol.InteractionBuilder
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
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
import kotlinx.serialization.Serializable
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
    public val stepLoadErrorText: String? = null,
    public val pendingOutboxCount: Int = 0,
    public val lastDispatchedInteraction: CascadeUserInteractionPayload? = null,
    public val structuredQuestions: List<StructuredQuestionStepItem> = emptyList(),
    public val activeQuestionStepIndex: Int = 1,
    public val expandedThinkingStepIds: Set<String> = emptySet(),
    public val expandedEvidenceGroupIds: Set<String> = emptySet(),
    public val draftInputText: String = "",
    public val pendingDraftConversation: PendingDraftConversation? = null,
    public val composerWorkflowCommand: String? = null,
    public val lastFailedSendByCascadeId: Map<String, FailedSendRequest> = emptyMap(),
    public val retryingOutboxByCascadeId: Map<String, OutboxRetryStatus> = emptyMap(),
    public val lastMigratedCascadeIds: Map<String, String> = emptyMap(),
    public val inFlightForegroundSyncCascadeIds: Set<String> = emptySet(),
    public val stepFeedbackByStepId: Map<String, MessageFeedbackKind> = emptyMap(),
) {
    public val activeSteps: List<CascadeStep>
        get() = stepsByCascadeId[activeCascadeId].orEmpty()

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
    private val onCapabilityError: (String) -> Unit = {},
    private val onActiveCascadeChanged: ((String) -> Unit)? = null,
) {
    private val _state = MutableStateFlow(CascadeChatState())
    public val state: StateFlow<CascadeChatState> = _state.asStateFlow()

    public var isVerificationMode: Boolean = false

    private data class SyncedTrajectoryMarker(
        val stepCount: Int,
        val summaryUpdatedAtEpochMs: Long,
    )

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
    private val activeSyncGenerationByCascadeId = MutableStateFlow<Map<String, Long>>(emptyMap())
    private var nextSyncGeneration: Long = 0L
    private val syncedMarkersByCascadeId = MutableStateFlow<Map<String, SyncedTrajectoryMarker>>(emptyMap())
    private val pendingOptimisticTurnsByCascadeId =
        MutableStateFlow<Map<String, List<PendingOptimisticUserTurn>>>(emptyMap())

    public fun isUnsentLocalNewConversation(cascadeId: String): Boolean {
        if (cascadeId.isBlank()) return true
        if (!isOptimisticLocalDraftId(cascadeId)) return false
        val current = _state.value
        if (current.lastFailedSendByCascadeId.containsKey(cascadeId)) return false
        if (current.retryingOutboxByCascadeId.containsKey(cascadeId)) return false
        return current.stepsByCascadeId[cascadeId].isNullOrEmpty()
    }

    public fun setActiveCascade(cascadeId: String, markLoadingIfEmpty: Boolean = false) {
        onActiveCascadeChanged?.invoke(cascadeId)
        _state.update { prev ->
            val hasCachedSteps = !prev.stepsByCascadeId[cascadeId].isNullOrEmpty()
            val isDraft = isOptimisticLocalDraftId(cascadeId)
            val nextLoading = when {
                hasCachedSteps || isDraft -> false
                markLoadingIfEmpty && cascadeId.isNotBlank() -> true
                else -> prev.activeCascadeId == cascadeId && prev.isLoadingSteps
            }
            val failedForTarget = prev.lastFailedSendByCascadeId[cascadeId]
            val nextErrorText = when {
                failedForTarget != null -> formatSendBannerMessage(failedForTarget.errorMessage)
                prev.activeCascadeId == cascadeId -> prev.stepLoadErrorText
                else -> null
            }
            val clearPendingDraft = cascadeId.isNotBlank() && prev.pendingDraftConversation != null
            prev.copy(
                activeCascadeId = cascadeId,
                isLoadingSteps = nextLoading,
                stepLoadErrorText = nextErrorText,
                pendingDraftConversation = if (clearPendingDraft) null else prev.pendingDraftConversation,
                composerWorkflowCommand = if (clearPendingDraft) null else prev.composerWorkflowCommand,
            )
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
    public suspend fun hydratePersistedDeliveryState(nowMs: Long = currentTimeMillis()): Boolean {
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
        return freshPendingCount > 0
    }

    public fun clearLoadingState(cascadeId: String? = null) {
        _state.update { prev ->
            if (cascadeId == null || prev.activeCascadeId == cascadeId) {
                prev.copy(isLoadingSteps = false)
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
                isLoadingSteps = false,
                stepLoadErrorText = null,
            )
        }
    }

    public fun setDraftInputText(text: String) {
        _state.update { it.copy(draftInputText = text) }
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

    public fun resolveWaitingInteractionLocally(
        cascadeId: String,
        stepIndex: Int,
        approved: Boolean,
    ) {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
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
        pendingOptimisticTurnsByCascadeId.update { it - targetCascadeId }
        val previousSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val previousFeedback = _state.value.stepFeedbackByStepId
        val previousDraft = _state.value.draftInputText
        val truncated = previousSteps.filter { it.stepIndex <= stepIndex }
        val removedIds = previousSteps.filter { it.stepIndex > stepIndex }.map { it.id }.toSet()
        _state.update { prev ->
            prev.copy(
                stepFeedbackByStepId = if (removedIds.isNotEmpty()) prev.stepFeedbackByStepId - removedIds else prev.stepFeedbackByStepId,
                draftInputText = restoredDraftText ?: prev.draftInputText,
                stepLoadErrorText = null,
            )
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
                _state.update { prev ->
                    val shouldRestoreDraft = restoredDraftText != null && prev.draftInputText == restoredDraftText
                    prev.copy(
                        stepFeedbackByStepId = previousFeedback,
                        draftInputText = if (shouldRestoreDraft) previousDraft else prev.draftInputText,
                    )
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
        steps.any {
            it.status == CortexStepStatus.IN_PROGRESS ||
                it.status == CortexStepStatus.PENDING ||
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
        if (inMemory.isNotEmpty() && !requireRemoteRefresh && (knownStepCount <= 0 || inMemory.size >= knownStepCount)) {
            return inMemory
        }
        val diskSteps = if (inMemory.isEmpty()) projectionStorage.loadSteps(cascadeId) else emptyList()
        if (diskSteps.isNotEmpty()) {
            putSteps(cascadeId, diskSteps)
            if (!requireRemoteRefresh && (knownStepCount <= 0 || diskSteps.size >= knownStepCount)) {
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
            )
        }
        if (remoteSteps.isNotEmpty()) {
            val prefixMerged = mergeIncomingWithCachedPrefix(existing = baselineSteps, incoming = remoteSteps)
            val merged = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, prefixMerged)
            if (merged != baselineSteps) {
                putSteps(cascadeId, merged)
                projectionStorage.saveSteps(cascadeId, merged)
            }
            return merged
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
                val hasSteps = !prev.stepsByCascadeId[cascadeId].isNullOrEmpty()
                val isDraft = isOptimisticLocalDraftId(cascadeId)
                prev.copy(
                    isLoadingSteps = if (isLoading && !isDraft) !hasSteps else false,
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
     * Seeds in-memory trajectory steps (e.g. from iOS Swift `LocalProjectionStore` on cold start)
     * so KMP incremental binary delta sync (`tryFetchIncrementalBinaryDelta`) hits on the very first sync.
     */
    public fun seedCachedSteps(cascadeId: String, steps: List<CascadeStep>) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        if (existing.size >= steps.size) return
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
    ) {
        if (cascadeId.isEmpty() || steps.isEmpty()) return
        val existing = _state.value.stepsByCascadeId[cascadeId].orEmpty()
        val prefixMerged = mergeIncomingWithCachedPrefix(existing = existing, incoming = steps)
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
                if (it.isLoadingSteps == nextLoading && it.stepLoadErrorText == null) {
                    it
                } else {
                    it.copy(
                        isLoadingSteps = nextLoading,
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
        projectionStorage.saveSteps(cascadeId, steps)
        if (!hasPendingOptimisticUserTurn(cascadeId)) {
            val nextMarker = SyncedTrajectoryMarker(
                stepCount = steps.size,
                summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
            )
            syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
        }
    }
    @Throws(Throwable::class)
    public suspend fun syncSteps(
        client: AntigravityKmpRpcClient,
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        summaryStatus: CortexStepStatus? = null,
        summaryUpdatedAtEpochMs: Long = 0L,
        forceRefresh: Boolean = false,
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
        if (existingSteps.isEmpty()) {
            val cached = projectionStorage.loadSteps(cascadeId)
            if (cached.isNotEmpty()) {
                val mergedCached = mergeRemoteStepsPreservingOptimisticTurn(cascadeId, cached)
                putSteps(cascadeId, mergedCached)
                existingSteps = mergedCached
            } else {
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
        val satisfiesKnownCountOrSyncedMarker =
            (knownStepCount > 0 && existingSteps.size >= knownStepCount) ||
                (knownStepCount == 0 &&
                    marker != null &&
                    summaryUpdatedAtEpochMs > 0L &&
                    marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs)
        if (!forceRefresh &&
            existingSteps.isNotEmpty() &&
            canSkipIdleRefresh &&
            satisfiesKnownCountOrSyncedMarker &&
            !hasActiveOrPendingSteps(existingSteps)
        ) {
            val updatedAtUnchanged = marker == null ||
                summaryUpdatedAtEpochMs <= 0L ||
                marker.summaryUpdatedAtEpochMs >= summaryUpdatedAtEpochMs
            if (updatedAtUnchanged) {
                val nextMarker = SyncedTrajectoryMarker(
                    stepCount = maxOf(knownStepCount, existingSteps.size),
                    summaryUpdatedAtEpochMs = maxOf(marker?.summaryUpdatedAtEpochMs ?: 0L, summaryUpdatedAtEpochMs),
                )
                syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId)
                        it.copy(
                            isLoadingSteps = false,
                            stepLoadErrorText = if (keepFailedSendError) it.stepLoadErrorText else null,
                        )
                    } else {
                        it
                    }
                }
                return existingSteps
            }
        }

        val needsHistoryBackfillIndicator = existingSteps.isEmpty() ||
            ((forceRefresh || knownStepCount > existingSteps.size) &&
                !isActiveSummary &&
                !hasActiveOrPendingSteps(existingSteps) &&
                !hasPendingOptimistic)
        if (needsHistoryBackfillIndicator) {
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

        _state.update { it.copy(inFlightForegroundSyncCascadeIds = it.inFlightForegroundSyncCascadeIds + cascadeId) }

        return try {
            val remoteSteps = executeCoalescedStepFetch(
                cascadeId = cascadeId,
                forceNewRequest = forceRefresh,
            ) {
                client.fetchAllTrajectorySteps(
                    cascadeId = cascadeId,
                    knownStepCount = knownStepCount,
                    isCloud = isCloud,
                    instanceUuidOverride = instanceUuidOverride,
                    existingSteps = if (forceRefresh) emptyList() else existingSteps,
                    onPartialSteps = { partial ->
                        if (partial.isNotEmpty()) {
                            val hasUserTurnOrOrigin = (partial.firstOrNull()?.stepIndex ?: 0) == 0 ||
                                partial.any { it.type == CortexStepType.USER_INPUT }
                            val hasRenderable = partial.any { it.hasRenderableChatContent }
                            val stillLoadingOlderPrefix = !hasRenderable || !hasUserTurnOrOrigin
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
                val prefixMerged = mergeIncomingWithCachedPrefix(existing = latestStored, incoming = remoteSteps)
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
                if (mergedSteps != existingSteps) {
                    projectionStorage.saveSteps(cascadeId, mergedSteps)
                }
                if (!hasPendingOptimisticUserTurn(cascadeId)) {
                    val nextMarker = SyncedTrajectoryMarker(
                        stepCount = maxOf(knownStepCount, mergedSteps.size),
                        summaryUpdatedAtEpochMs = summaryUpdatedAtEpochMs,
                    )
                    syncedMarkersByCascadeId.update { it + (cascadeId to nextMarker) }
                }
            }
            _state.update {
                if (it.activeCascadeId == cascadeId && activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                    val keepFailedSendError = !remoteAdvanced && it.lastFailedSendByCascadeId.containsKey(cascadeId)
                    val fallbackError = when {
                        keepFailedSendError -> it.stepLoadErrorText
                        mergedSteps.isEmpty() && knownStepCount > 0 && it.stepsByCascadeId[cascadeId].isNullOrEmpty() ->
                            "Could not load trajectory steps. Tap retry to reload."
                        else -> null
                    }
                    it.copy(
                        isLoadingSteps = false,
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
        } catch (e: CancellationException) {
            if (activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                _state.update {
                    if (it.activeCascadeId == cascadeId) {
                        it.copy(isLoadingSteps = false)
                    } else {
                        it
                    }
                }
            }
            throw e
        } catch (e: Throwable) {
            val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            _state.update {
                if (it.activeCascadeId == cascadeId && activeSyncGenerationByCascadeId.value[cascadeId] == generation) {
                    val existingForChat = it.stepsByCascadeId[cascadeId].orEmpty()
                    val hasServerSteps = existingForChat.any { s -> s.type != CortexStepType.USER_INPUT }
                    val keepFailedSendError = it.lastFailedSendByCascadeId.containsKey(cascadeId) && !it.stepLoadErrorText.isNullOrBlank()
                    val nextErrorText = when {
                        keepFailedSendError -> it.stepLoadErrorText
                        forceRefresh || !hasServerSteps -> formatted
                        else -> it.stepLoadErrorText
                    }
                    it.copy(
                        isLoadingSteps = false,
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
        onInFlightSendReadyForStream: ((String) -> Unit)? = null,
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
        val hasNoPriorServerTurns = if (existingSteps.isEmpty()) {
            knownStepCount <= 0
        } else {
            existingSteps.all { it.type == CortexStepType.USER_INPUT } && knownStepCount <= existingSteps.size
        }
        val baselineMaxStepIndex = maxOf(
            existingSteps.maxOfOrNull { it.stepIndex } ?: -1,
            knownStepCount - 1,
        )
        val nextStepIndex = baselineMaxStepIndex + 1
        val isOfflineVerification = client == null && isVerificationMode
        val nowMs = currentTimeMillis()
        val optimisticStep = CascadeStep(
            cascadeId = targetCascadeId,
            stepIndex = nextStepIndex,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            createdAtEpochMs = nowMs,
            userInput = effectiveMessage,
            attachedMentions = attachments.map { it.label },
            isQueuedInOutbox = !isOfflineVerification && (!isDeviceNetworkReachable || client == null),
            deliveryStrategy = deliveryStrategy,
            recordedExecutionMode = mode,
            recordedModelId = modelId,
        )
        if (!isOfflineVerification && targetCascadeId.isNotEmpty()) {
            val pendingTurn = PendingOptimisticUserTurn(
                id = "opt-${nowMs}-${Random.nextInt(1000, 9999)}",
                baselineMaxStepIndex = baselineMaxStepIndex,
                normalizedPrompt = normalizeOptimisticPrompt(effectiveMessage),
                isBrandNewSession = isOptimisticDraft || isOptimisticLocalDraftId(targetCascadeId),
                step = optimisticStep,
                expiresAtEpochMs = nowMs + 90_000L,
            )
            pendingOptimisticTurnsByCascadeId.update { prev ->
                prev + (targetCascadeId to (prev[targetCascadeId].orEmpty() + pendingTurn))
            }
        }
        val updatedSteps = existingSteps + optimisticStep
        putSteps(targetCascadeId, updatedSteps)
        _state.update { prev ->
            prev.copy(
                draftInputText = if (preserveDraftInput) prev.draftInputText else "",
                stepLoadErrorText = if (prev.activeCascadeId == targetCascadeId) null else prev.stepLoadErrorText,
                lastFailedSendByCascadeId = prev.lastFailedSendByCascadeId - targetCascadeId,
                retryingOutboxByCascadeId = prev.retryingOutboxByCascadeId - targetCascadeId,
            )
        }
        projectionStorage.removeFailedSend(targetCascadeId)
        projectionStorage.saveSteps(targetCascadeId, updatedSteps)

        if (isOfflineVerification) {
            return SendMessageOutcome(targetCascadeId, dispatchedLive = false, queuedInOutbox = false)
        }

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
        )
        if (client == null || !isDeviceNetworkReachable) {
            val offlineReason = if (!isDeviceNetworkReachable) "No internet connection" else "Host is offline"
            currentOutboxEntry = currentOutboxEntry.copy(lastErrorMessage = offlineReason)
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
            return SendMessageOutcome(
                resolvedCascadeId = targetCascadeId,
                dispatchedLive = false,
                queuedInOutbox = true,
                errorMessage = offlineReason,
                hostOfflineDetected = isDeviceNetworkReachable && client == null,
            )
        }

        outboxMutex.withLock { inFlightOutboxIds.add(currentOutboxEntry.id) }
        projectionStorage.enqueueOutbox(currentOutboxEntry)
        refreshOutboxCount()

        var didCallStartCascade = false
        var didAllocateServerCascade = false
        var directCloudAtomicSent = false
        return try {
            if (targetCascadeId.isEmpty() || isOptimisticDraft) {
                didCallStartCascade = true
                val atomicCreatedId = if (isCloud) {
                    client.tryStartAndSendDirectCloudCascade(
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
                    client.startCascade(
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
                    migrateLocalSteps(targetCascadeId, createdId)
                    targetCascadeId = createdId
                    projectionStorage.removeOutbox(currentOutboxEntry.id)
                    currentOutboxEntry = currentOutboxEntry.copy(
                        cascadeId = createdId,
                        isOptimisticDraft = false,
                    )
                    projectionStorage.enqueueOutbox(currentOutboxEntry)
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
                    client.sendUserCascadeMessage(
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
                            client.tryStartAndSendDirectCloudCascade(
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
                            client.startCascade(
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
                            migrateLocalSteps(targetCascadeId, freshId)
                            targetCascadeId = freshId
                            projectionStorage.removeOutbox(currentOutboxEntry.id)
                            currentOutboxEntry = currentOutboxEntry.copy(
                                cascadeId = freshId,
                                isOptimisticDraft = false,
                            )
                            projectionStorage.enqueueOutbox(currentOutboxEntry)
                        }
                        if (!directCloudAtomicSent) {
                            dispatchSend(targetCascadeId)
                        }
                    } else {
                        throw sendErr
                    }
                }
            }

            projectionStorage.removeOutbox(currentOutboxEntry.id)
            projectionStorage.removeFailedSend(targetCascadeId)
            markStepQueued(targetCascadeId, nextStepIndex, queued = false)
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
            val isInstanceUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            val isOffline = if (isCloud && isDeviceNetworkReachable) {
                false
            } else {
                shouldQueueSendFailureInOutbox(e, isDeviceNetworkReachable = isDeviceNetworkReachable)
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
    ): CascadeUserInteractionPayload {
        val targetCascadeId = cascadeId.ifBlank { _state.value.activeCascadeId }
        invalidateFreshness(targetCascadeId)
        val currentSteps = _state.value.stepsByCascadeId[targetCascadeId].orEmpty()
        val targetStep = stepOverride ?: currentSteps.firstOrNull { it.stepIndex == stepIndex }
            ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex not found in $targetCascadeId")

        val payload = InteractionBuilder.buildPayload(
            step = targetStep,
            decision = decision,
            workspaceUri = workspaceUri,
        ) ?: throw AntigravityRpcError.InteractionRejected("Step $stepIndex has no requestedInteraction")

        _state.update { it.copy(lastDispatchedInteraction = payload) }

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
                client.handleCascadeUserInteraction(payload, instanceUuidOverride = instanceUuidOverride)
            }
            val nextStatus = if (decision is InteractionDecision.Reject) {
                CortexStepStatus.CANCELLED
            } else {
                CortexStepStatus.DONE
            }
            if (currentSteps.isNotEmpty()) {
                val updated = currentSteps.map { step ->
                    if (step.stepIndex == stepIndex) step.copy(status = nextStatus) else step
                }
                putSteps(targetCascadeId, updated)
                projectionStorage.saveSteps(targetCascadeId, updated)
            }
            return payload
        } finally {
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
        client?.cancelCascadeInvocation(cascadeId, instanceUuidOverride = instanceUuidOverride)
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
                if (!directCloudAtomicSent) {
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
                    )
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
                if (shouldKeepQueued) {
                    val nextDelayMs = effectiveDelays.getOrElse(nextAttempt) { effectiveDelays.last() }
                    val nextRetryAt = currentTimeMillis() + nextDelayMs
                    val updatedEntry = entry.copy(
                        cascadeId = targetCascadeId,
                        isOptimisticDraft = if (didStart) false else entry.isOptimisticDraft,
                        retryCount = nextAttempt,
                        nextRetryAtEpochMs = nextRetryAt,
                        lastErrorMessage = formattedError,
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

    public fun clear() {
        markdownCache.clear()
        syncedMarkersByCascadeId.value = emptyMap()
        pendingOptimisticTurnsByCascadeId.value = emptyMap()
        _state.value = CascadeChatState()
    }

    internal fun mergeIncomingWithCachedPrefix(
        existing: List<CascadeStep>,
        incoming: List<CascadeStep>,
    ): List<CascadeStep> {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return incoming
        val firstIncomingIdx = incoming.first().stepIndex
        val firstExistingIdx = existing.first().stepIndex
        val baseMerged: List<CascadeStep> = if (firstIncomingIdx > 0 && firstExistingIdx < firstIncomingIdx) {
            val byIndex = LinkedHashMap<Int, CascadeStep>(existing.size + incoming.size)
            for (step in existing) {
                if (step.stepIndex < firstIncomingIdx) {
                    byIndex[step.stepIndex] = step
                }
            }
            for (step in incoming) {
                byIndex[step.stepIndex] = step
            }
            byIndex.values.sortedBy { it.stepIndex }
        } else {
            incoming
        }
        val steeredExisting = existing.filter {
            it.type == CortexStepType.USER_INPUT &&
                it.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION &&
                !it.userInput.isNullOrBlank()
        }
        if (steeredExisting.isEmpty()) return baseMerged

        // 1. Preserve `NEXT_INVOCATION` metadata onto server-materialized USER_INPUT steps with matching text.
        val steeredTexts = steeredExisting.mapNotNull { it.userInput?.trim()?.takeIf(String::isNotEmpty) }.toSet()
        val tagged = baseMerged.map { step ->
            if (step.type == CortexStepType.USER_INPUT &&
                step.deliveryStrategy == MessageDeliveryStrategy.UNSPECIFIED &&
                step.userInput?.trim() in steeredTexts
            ) {
                step.copy(deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION)
            } else {
                step
            }
        }

        // 2. Keep recent optimistic mid-turn Steer steps visible while the active tool finishes before
        //    the server injects them at the next model invocation.
        val nowMs = currentTimeMillis()
        val taggedUserTexts = tagged
            .filter { it.type == CortexStepType.USER_INPUT }
            .mapNotNull { it.userInput?.trim()?.takeIf(String::isNotEmpty) }
            .toSet()
        val missingRecentSteers = steeredExisting.filter { localSteer ->
            val cleanText = localSteer.userInput?.trim().orEmpty()
            val ageMs = nowMs - localSteer.createdAtEpochMs
            cleanText.isNotEmpty() &&
                cleanText !in taggedUserTexts &&
                localSteer.createdAtEpochMs > 0L &&
                ageMs in 0L..90_000L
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

    private fun putSteps(cascadeId: String, steps: List<CascadeStep>) {
        val sanitized = steps.map { it.sanitizingLegacyCorruptedMcpStep() }
        val displayItems = CascadeDisplayItem.buildDisplayItems(sanitized)
        _state.update { prev ->
            prev.copy(
                stepsByCascadeId = prev.stepsByCascadeId + (cascadeId to sanitized),
                displayItemsByCascadeId = prev.displayItemsByCascadeId + (cascadeId to displayItems),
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
        val existing = _state.value.stepsByCascadeId[oldId].orEmpty().map { it.copy(cascadeId = newId) }
        val display = CascadeDisplayItem.buildDisplayItems(existing)
        var migratedFailed: FailedSendRequest? = null
        _state.update { prev ->
            val nextSteps = prev.stepsByCascadeId.toMutableMap().apply {
                remove(oldId)
                put(newId, existing)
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
            prev.copy(
                activeCascadeId = if (prev.activeCascadeId == oldId || prev.activeCascadeId.isEmpty()) newId else prev.activeCascadeId,
                stepsByCascadeId = nextSteps,
                displayItemsByCascadeId = nextDisplay,
                lastFailedSendByCascadeId = nextFailed,
                retryingOutboxByCascadeId = nextRetrying,
                lastMigratedCascadeIds = nextMigrations,
            )
        }
        if (migratedFailed != null) {
            projectionStorage.removeFailedSend(oldId)
            projectionStorage.saveFailedSend(migratedFailed!!)
        }
        projectionStorage.saveSteps(newId, existing)
    }

    private suspend fun markStepQueued(cascadeId: String, stepIndex: Int, queued: Boolean) {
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
        projectionStorage.saveSteps(cascadeId, updated)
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
        val pendingList = pendingOptimisticTurnsByCascadeId.value[cascadeId].orEmpty()
        if (pendingList.isEmpty()) return remoteSteps

        val nowMs = currentTimeMillis()
        val hasFailedSend = _state.value.lastFailedSendByCascadeId.containsKey(cascadeId)
        val validPending = pendingList.filter { turn ->
            nowMs <= turn.expiresAtEpochMs || turn.step.isQueuedInOutbox || hasFailedSend
        }
        if (validPending.isEmpty()) {
            pendingOptimisticTurnsByCascadeId.update { it - cascadeId }
            return remoteSteps
        }

        val consumedRemoteStepIndices = mutableSetOf<Int>()
        val remainingPending = mutableListOf<PendingOptimisticUserTurn>()
        for (turn in validPending) {
            val isConfirmedOnServer = if (turn.baselineMaxStepIndex >= 0) {
                val matchingUser = remoteSteps.firstOrNull { remote ->
                    remote.stepIndex > turn.baselineMaxStepIndex &&
                        remote.type == CortexStepType.USER_INPUT &&
                        remote.stepIndex !in consumedRemoteStepIndices
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    true
                } else {
                    val remoteStartsAfterBaseline = (remoteSteps.firstOrNull()?.stepIndex ?: 0) > turn.baselineMaxStepIndex + 1
                    val postSteps = remoteSteps.filter { it.stepIndex > turn.baselineMaxStepIndex }
                    remoteStartsAfterBaseline && postSteps.any { it.hasRenderableChatContent || it.isErrorMessageStep }
                }
            } else if (turn.isBrandNewSession) {
                val matchingUser = remoteSteps.firstOrNull { remote ->
                    remote.type == CortexStepType.USER_INPUT && remote.stepIndex !in consumedRemoteStepIndices
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    true
                } else {
                    remoteSteps.any { it.hasRenderableChatContent || it.isErrorMessageStep }
                }
            } else {
                val matchingUser = remoteSteps.lastOrNull { remote ->
                    remote.type == CortexStepType.USER_INPUT &&
                        remote.stepIndex !in consumedRemoteStepIndices &&
                        optimisticPromptMatchesRemote(remote.userInput, turn.normalizedPrompt)
                }
                if (matchingUser != null) {
                    consumedRemoteStepIndices.add(matchingUser.stepIndex)
                    true
                } else {
                    false
                }
            }

            if (!isConfirmedOnServer) {
                remainingPending.add(turn)
            }
        }

        if (remainingPending.size != pendingList.size) {
            pendingOptimisticTurnsByCascadeId.update { prev ->
                if (remainingPending.isEmpty()) prev - cascadeId else prev + (cascadeId to remainingPending)
            }
        }
        if (remainingPending.isEmpty()) {
            return remoteSteps
        }

        var nextIdx = (remoteSteps.maxOfOrNull { it.stepIndex } ?: -1) + 1
        val merged = ArrayList<CascadeStep>(remoteSteps.size + remainingPending.size)
        merged.addAll(remoteSteps)
        for (turn in remainingPending) {
            merged.add(
                turn.step.copy(
                    cascadeId = cascadeId,
                    stepIndex = nextIdx,
                )
            )
            nextIdx += 1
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
        return lower.contains("antigravity cloud timed out") ||
            lower.contains("the request timed out") ||
            lower.contains("request timeout") ||
            lower.contains("deadline exceeded")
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
}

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
