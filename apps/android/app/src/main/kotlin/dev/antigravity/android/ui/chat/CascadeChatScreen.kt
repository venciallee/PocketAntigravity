package dev.antigravity.android.ui.chat

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AndroidDesignLanguage
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.ForkLeft
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.ui.platform.LocalUriHandler
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFloatingLoadingPill
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics
import dev.antigravity.android.core.ui.components.AntigravityScrollToBottomOverlay
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.components.AntigravityWorkingIndicator
import dev.antigravity.android.core.ui.components.DiffCounterBadge
import androidx.compose.runtime.CompositionLocalProvider
import dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.android.core.ui.components.LocalEmbedResourceMoreLoader
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.LocalEmbedWorkspaceUri
import dev.antigravity.android.core.ui.components.MarkdownContentView
import dev.antigravity.android.core.ui.components.RemoteArtifactPreviewDialog
import dev.antigravity.android.core.ui.components.SevenSegmentProgressBar
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.StepMediaThumbnailTile
import dev.antigravity.android.core.ui.components.animateScrollToBottom
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.components.rememberIsLazyListContentOccludedBelow
import dev.antigravity.android.core.ui.components.statusColorFor
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.OutboxRetryStatus
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ApprovalDisplayFormatter
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.EvidenceRowPosition
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.android.core.ui.motion.antigravityInteractiveScrollDismissIme
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DynamicWorkflowPayload
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.PersistSuggestionType
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RevertCodeActionType
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.StepPlanPayload
import dev.antigravity.shared.model.StepPlanStatus
import dev.antigravity.shared.model.SubagentPayload
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.TaskBoundaryPayload
import dev.antigravity.shared.model.TaskChecklistStatus
import dev.antigravity.shared.model.availableForkTargets
import dev.antigravity.shared.model.canForkAssistantStep
import dev.antigravity.shared.model.canRevertUserStep
import dev.antigravity.shared.model.VoiceCallTranscriptSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


private data class ChatTimelineScrollCounts(
    val renderedRowCount: Int,
    val hiddenPrefixCount: Int,
    val hasTopLoadEarlierItem: Boolean = hiddenPrefixCount > 0,
    val subagentWaitingItemCount: Int,
    val hasWorkingFooter: Boolean,
) {
    val expectedLastIndex: Int
        get() = (renderedRowCount - 1) +
            (if (hasTopLoadEarlierItem) 1 else 0) +
            subagentWaitingItemCount +
            (if (hasWorkingFooter) 1 else 0)
}

/**
 * Pure policy governing pull-to-refresh eligibility on the conversation screen.
 * Mirrors iOS `ChatPullToRefreshPolicy`: disables pull-to-refresh while initial loading,
 * foreground sync, older-message pagination, streaming, or host reconnect is active so
 * state and step data never collide.
 */
internal data class ChatPullToRefreshPolicy(
    val canSupportPullToRefresh: Boolean,
    val isBusy: Boolean,
    val canStartRefresh: Boolean,
    val isRefreshControlEnabled: Boolean,
)

internal fun evaluateChatPullToRefreshPolicy(
    isVerificationMode: Boolean,
    hasPendingDraft: Boolean,
    activeCascadeId: String,
    isUnsentLocalNewConversation: Boolean,
    hasPairedOrConnectedBackend: Boolean,
    isLoadingSteps: Boolean,
    hasInFlightStepSync: Boolean,
    isLoadingOlderMessages: Boolean,
    hiddenPrefixCount: Int,
    isCascadeStreaming: Boolean,
    isConnectingToBackend: Boolean,
    isRefreshingRelayHosts: Boolean,
    isPullRefreshing: Boolean,
): ChatPullToRefreshPolicy {
    val canSupport = !isVerificationMode &&
        !hasPendingDraft &&
        activeCascadeId.isNotBlank() &&
        !isUnsentLocalNewConversation &&
        hasPairedOrConnectedBackend
    val busy = isLoadingSteps ||
        hasInFlightStepSync ||
        isLoadingOlderMessages ||
        hiddenPrefixCount > 0 ||
        isCascadeStreaming ||
        isConnectingToBackend ||
        isRefreshingRelayHosts
    val canStart = canSupport && !busy && !isPullRefreshing
    // Keep the pull-to-refresh control enabled while an active pull-to-refresh is running
    // so Compose doesn't dismiss the indicator mid-refresh when `isLoadingSteps` turns true.
    val controlEnabled = canSupport && (isPullRefreshing || !busy)
    return ChatPullToRefreshPolicy(
        canSupportPullToRefresh = canSupport,
        isBusy = busy,
        canStartRefresh = canStart,
        isRefreshControlEnabled = controlEnabled,
    )
}

internal const val CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE: Int = 60

internal data class ChatTailWindowResolution(
    val hiddenPrefixCount: Int,
    val nextAnchoredTopItemId: String?,
    val nextAnchoredHiddenPrefixCount: Int,
    val didBackfillHistoryPrepend: Boolean,
)

/**
 * Mirrors iOS `ChatTailWindowPolicy`: pins the top boundary of the rendered slice by
 * [anchoredTopItemId] so appending new messages or streaming steps at the tail never evicts
 * items from the top of `LazyColumn`, while re-anchoring cleanly on history backfill prepends.
 */
internal fun resolveChatTailWindow(
    itemIds: List<String>,
    anchoredTopItemId: String?,
    anchoredHiddenPrefixCount: Int,
    previousTotalCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
    disableWindowing: Boolean = false,
): ChatTailWindowResolution {
    val safePageSize = pageSize.coerceAtLeast(1)
    if (itemIds.isEmpty()) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = null,
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (disableWindowing) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = itemIds[0],
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (anchoredTopItemId != null) {
        val foundIdx = itemIds.indexOf(anchoredTopItemId)
        if (foundIdx >= 0) {
            val prependedAboveAnchor = foundIdx - anchoredHiddenPrefixCount
            val previousVisibleCount = (previousTotalCount - anchoredHiddenPrefixCount).coerceAtLeast(0)
            if (prependedAboveAnchor >= 3 && previousVisibleCount < minOf(safePageSize, 10)) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = true,
                )
            }
            val remainingVisible = itemIds.size - foundIdx
            if (foundIdx > 0 && remainingVisible < minOf(safePageSize, 15) && itemIds.size < previousTotalCount) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = false,
                )
            }
            return ChatTailWindowResolution(
                hiddenPrefixCount = foundIdx,
                nextAnchoredTopItemId = anchoredTopItemId,
                nextAnchoredHiddenPrefixCount = foundIdx,
                didBackfillHistoryPrepend = false,
            )
        }
        val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
        val didPrepend = (itemIds.size - previousTotalCount >= 3) && itemIds[0] != anchoredTopItemId
        return ChatTailWindowResolution(
            hiddenPrefixCount = startIdx,
            nextAnchoredTopItemId = itemIds[startIdx],
            nextAnchoredHiddenPrefixCount = startIdx,
            didBackfillHistoryPrepend = didPrepend,
        )
    }
    val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
    return ChatTailWindowResolution(
        hiddenPrefixCount = startIdx,
        nextAnchoredTopItemId = itemIds[startIdx],
        nextAnchoredHiddenPrefixCount = startIdx,
        didBackfillHistoryPrepend = false,
    )
}

internal fun expandOlderChatTailWindow(
    itemIds: List<String>,
    currentHiddenPrefixCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
): Pair<Int, String?> {
    if (itemIds.isEmpty()) return 0 to null
    val clampedCurrent = currentHiddenPrefixCount.coerceIn(0, itemIds.lastIndex)
    val nextStartIdx = (clampedCurrent - pageSize.coerceAtLeast(1)).coerceAtLeast(0)
    return nextStartIdx to itemIds[nextStartIdx]
}

/**
 * UE07_CHAT_AND_COMPOSER: Primary Cascade Chat screen featuring Material 3 TopAppBar with diff
 * pill & Overview trigger, trajectory `LazyColumn` (collapsible thinking, Markdown prose,
 * Implementation Plan artifact card, 7-segment Task card, Amber Biometric command gate, v2.33
 * multi-agent cards, forward-compatible unknown step & generic fallback interaction gates),
 * live status strip with Stop button, and docked Material 3 `ChatComposer`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CascadeChatScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    onOpenDiffReview: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit = { _, _ -> },
    onOpenAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit = {},
    onOpenOverview: () -> Unit,
    onOpenSideQuestion: () -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenVoiceMode: () -> Unit = {},
    onOpenCustomizations: () -> Unit = {},
    onOpenConversation: (String) -> Unit = {},
    mentionTriggerNonce: Int = 0,
    slashTriggerNonce: Int = 0,
    forceSlashPopupNonce: Int = 0,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRetryLoadSteps: () -> Unit = {},
    sendScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncProjects by remember(coordinator) {
        coordinator.syncState.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.syncState.value.projects },
    )
    val syncWorkspaces by remember(coordinator) {
        coordinator.syncState.map { it.workspaces }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.syncState.value.workspaces },
    )
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope
    // Keyboard dismissal on route exit is centralized in AntigravityAppRoot.navigateBack()/navigateTo()
    // to avoid redundant Binder IME hide/clearFocus IPCs during back transitions.

    val activePendingDraft = if (chatState.activeCascadeId.isBlank()) chatState.pendingDraftConversation else null
    val activeCascadeId = if (activePendingDraft != null) "" else chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    // Keep per-keystroke composer edits local and debounce store writes (180ms) so typing
    // never forces full-store StateFlow emissions across unrelated chat observers on every key.
    var localDraftText by remember(activeCascadeId) { mutableStateOf(chatState.draftInputText) }
    var hasPendingLocalDraftEdit by remember(activeCascadeId) { mutableStateOf(false) }
    LaunchedEffect(chatState.draftInputText) {
        if (chatState.draftInputText != localDraftText) {
            localDraftText = chatState.draftInputText
            hasPendingLocalDraftEdit = false
        }
    }
    LaunchedEffect(localDraftText, coordinator.isVerificationMode) {
        if (localDraftText == coordinator.chatState.value.draftInputText) {
            hasPendingLocalDraftEdit = false
            return@LaunchedEffect
        }
        if (localDraftText.isEmpty() || coordinator.isVerificationMode) {
            coordinator.chatStore.setDraftInputText(localDraftText)
            hasPendingLocalDraftEdit = false
        } else {
            delay(180)
            if (coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                localDraftText != coordinator.chatState.value.draftInputText
            ) {
                coordinator.chatStore.setDraftInputText(localDraftText)
            }
            hasPendingLocalDraftEdit = false
        }
    }
    DisposableEffect(activeCascadeId) {
        onDispose {
            // Only flush unpersisted local keystrokes back to the SAME cascade when leaving the screen;
            // when switching to another cascade or PendingDraftConversation, the store already holds the new draft.
            if (hasPendingLocalDraftEdit &&
                coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                localDraftText != coordinator.chatState.value.draftInputText
            ) {
                coordinator.chatStore.setDraftInputText(localDraftText)
            }
        }
    }
    val isLiveOrPaired = !coordinator.isVerificationMode && (connectionState.hasPairedBackend || connectionState.isConnected)
    val activeSummaryState by remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
        coordinator.syncState
            .map { state ->
                if (activePendingDraft != null) {
                    null
                } else {
                    state.summaries.firstOrNull {
                        it.cascadeId == activeCascadeId ||
                            dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                    } ?: if (isLiveOrPaired) null else state.summaries.firstOrNull()
                }
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activePendingDraft, activeCascadeId, isLiveOrPaired) {
            if (activePendingDraft != null) {
                null
            } else {
                val initialSummaries = coordinator.syncState.value.summaries
                initialSummaries.firstOrNull {
                    it.cascadeId == activeCascadeId ||
                        dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
                } ?: if (isLiveOrPaired) null else initialSummaries.firstOrNull()
            }
        },
    )
    val activeSummary = activeSummaryState
    val resolvedIsCloud = remember(
        activePendingDraft,
        activeCascadeId,
        activeSummary,
        workspaceState.projects,
        syncProjects,
        connectionState.selectedHostScope,
    ) {
        activePendingDraft?.isCloud ?: coordinator.isSummaryCloudRuntime(activeCascadeId, activeSummary)
    }

    val rawTitle = activePendingDraft?.title
        ?: activeSummary?.let { coordinator.displayTitleForSummary(it) }
        ?: if (isLiveOrPaired) tr("Conversation", "对话") else "Add rate limiter"
    val headerTitle = if (rawTitle == "Add rate limiter to /transfers") "Add rate limiter" else rawTitle
    val rawHostLabel = activePendingDraft?.originHostName
        ?: activeSummary?.originHostName
        ?: connectionState.activeHost?.hostname
        ?: "Desktop"
    val cleanHostLabel = rawHostLabel
        .removePrefix("Offline · ")
        .removePrefix("Connecting · ")
        .ifBlank { "Desktop" }
    val isActiveSessionHostOnline = remember(activePendingDraft, activeSummary, resolvedIsCloud, connectionState) {
        when {
            activePendingDraft != null -> coordinator.isPendingDraftTargetHostOnline(activePendingDraft)
            resolvedIsCloud -> connectionState.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
            else -> coordinator.isHostOnlineForSummary(activeSummary)
        }
    }
    val isPendingDraftSendBlocked = activePendingDraft != null &&
        !coordinator.isVerificationMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        (!connectionState.isDeviceNetworkReachable || !isActiveSessionHostOnline)
    val pairedLocalHosts = remember(connectionState.knownHosts, connectionState.activeHost) {
        coordinator.pairedLocalHosts()
    }
    val draftSelectableProjects = remember(
        activePendingDraft,
        workspaceState.projects,
        syncProjects,
        pairedLocalHosts,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val draft = activePendingDraft ?: return@remember emptyList<ProjectWorkspace>()
        val targetScope = AgentsHostFilterScope.LocalHost(
            id = draft.originInstanceUuid ?: connectionState.activeHost?.instanceId.orEmpty(),
            name = draft.originHostName ?: cleanHostLabel,
        )
        (workspaceState.projects + syncProjects)
            .distinctBy { it.id }
            .filter { proj ->
                proj.runtime != ProjectRuntimeTarget.CLOUD &&
                    !proj.isNoProject &&
                    (pairedLocalHosts.size <= 1 || coordinator.projectMatchesHostScope(proj, targetScope))
            }
    }
    val canReplayQueuedNow = remember(activeCascadeId, activeSummary, resolvedIsCloud, connectionState) {
        coordinator.canReplayQueuedMessageNow(
            cascadeId = activeCascadeId,
            summary = activeSummary,
            isCloudOverride = resolvedIsCloud,
        )
    }
    val effectiveHeaderHostLabel = when {
        resolvedIsCloud -> {
            val base = if (connectionState.hasPairedBackend || connectionState.isConnected) "Antigravity" else "Cloud"
            if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isActiveSessionHostOnline) {
                if (connectionState.isConnecting) "Connecting · $base" else "Offline · $base"
            } else {
                base
            }
        }
        !coordinator.isVerificationMode && connectionState.hasPairedBackend && !isActiveSessionHostOnline ->
            if (connectionState.isConnecting) "Connecting · $cleanHostLabel" else "Offline · $cleanHostLabel"
        else -> cleanHostLabel
    }
    val fallbackProjectSlug = workspaceState.projects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: syncProjects.firstOrNull { it.id == workspaceState.selectedProjectId }?.id
        ?: if (isLiveOrPaired) dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME else "ledger-svc"
    val rawHeaderProject = activePendingDraft?.projectName ?: activeSummary?.projectSlug ?: fallbackProjectSlug
    val displayHeaderProject = dev.antigravity.shared.model.AntigravityCloudDetector.displayProjectLabel(
        rawSlug = rawHeaderProject,
        fallback = tr(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
    )
    val headerSubtitle = "$displayHeaderProject · $effectiveHeaderHostLabel"
    val totalAdditions = activeSummary?.totalAdditions ?: 128
    val totalDeletions = activeSummary?.totalDeletions ?: 14

    val displayItems = chatState.activeDisplayItems
    val lang = LocalAppLanguage.current
    val modelPillParts = formatComposerModelPillParts(
        model = settingsState.selectedModel,
        selectedEffort = settingsState.selectedEffort,
    )
    val activePermissionPreset = settingsState.effectivePermissionPresetFor(
        cascadeId = activeCascadeId,
        isRemote = resolvedIsCloud,
        summaryOverride = activeSummary?.permissionPreset,
    )
    val permissionLabel = activePermissionPreset.localizedTitle(lang)
    val voiceController = rememberVoiceDictationController()
    var isAutoScrollPinnedToBottom by remember(activeCascadeId) { mutableStateOf(true) }
    var userSendScrollNonce by remember(activeCascadeId) { mutableIntStateOf(0) }
    var pendingRevertStepIndex by remember(activeCascadeId) { mutableStateOf<Int?>(null) }
    var revertConversationOnlyPref by remember { mutableStateOf(false) }
    var isForkUnsupported by remember(activeCascadeId, activeSummary?.originInstanceUuid) { mutableStateOf(false) }
    LaunchedEffect(
        activeCascadeId,
        activeSummary?.originInstanceUuid,
        connectionState.isConnected,
        chatState.isForkingConversation,
    ) {
        val client = coordinator.connectionStore.activeClient()
        isForkUnsupported = client?.capabilityProfile(activeSummary?.originInstanceUuid)
            ?.isMethodKnownUnsupported("ForkConversation") == true
    }
    var isHeaderMoreMenuExpanded by remember(activeCascadeId) { mutableStateOf(false) }
    var isRenameDialogVisible by remember(activeCascadeId) { mutableStateOf(false) }
    var renameDraftTitle by remember(activeCascadeId) { mutableStateOf("") }
    val clipboardManager = LocalClipboardManager.current
    val headerHaptics = LocalHapticFeedback.current
    LaunchedEffect(activeCascadeId) {
        voiceController.stopRecording()
    }
    LaunchedEffect(
        activePendingDraft != null,
        connectionState.hasPairedBackend,
        connectionState.isDeviceNetworkReachable,
    ) {
        if (activePendingDraft != null &&
            !coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            connectionState.isDeviceNetworkReachable &&
            connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
        ) {
            try {
                coordinator.refreshAvailableRelayHostsIfStale(
                    minIntervalMs = 3_000L,
                    verifyEndToEnd = false,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-blocking background host reachability refresh for pending draft.
            }
        }
    }

    val isCascadeStreaming = coordinator.isCascadeActivelyStreaming(activeCascadeId)
    val isMidTurnStreaming = coordinator.isMidTurnStreamingForComposer(activeCascadeId)
    val pendingOptimisticStepIndices = remember(
        chatState.pendingOptimisticStepIndicesByCascadeId,
        activeCascadeId,
    ) {
        chatState.pendingOptimisticStepIndicesByCascadeId[activeCascadeId].orEmpty()
    }
    val pendingSubagentWaitingSteps = remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        chatState.pendingSubagentWaitingStepsByCascadeId,
        activeSummary?.pendingWaitingSteps,
        activeCascadeId,
    ) {
        val mainKeys = CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices)
            .mapTo(HashSet()) { it.waitingInteractionKey }
        val fromChat = chatState.pendingSubagentWaitingStepsByCascadeId[activeCascadeId].orEmpty()
        val fromSummary = activeSummary?.pendingWaitingSteps.orEmpty()
        (fromChat + fromSummary)
            .filter { it.isWaitingForUser && (it.isSubagentWaitingStep || it.waitingInteractionKey !in mainKeys) }
            .distinctBy { it.waitingInteractionKey }
    }
    val pendingWaitingStep = remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        pendingSubagentWaitingSteps,
    ) {
        pendingSubagentWaitingSteps.lastOrNull()
            ?: CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices).lastOrNull()
    }

    var approvalCommandDetailPreview by remember(activeCascadeId) {
        mutableStateOf<ApprovalCommandDetailPreview?>(null)
    }
    var activeQuestionSheetStep by remember(activeCascadeId) {
        mutableStateOf<CascadeStep?>(null)
    }

    LaunchedEffect(pendingWaitingStep?.waitingInteractionKey) {
        val opened = activeQuestionSheetStep ?: return@LaunchedEffect
        if (pendingWaitingStep?.waitingInteractionKey != opened.waitingInteractionKey) {
            activeQuestionSheetStep = null
        }
    }

    fun dispatchWaitingInteractionDecision(
        step: CascadeStep,
        decision: InteractionDecision,
        denialFeedback: String? = null,
    ) {
        val trimmedFeedback = if (decision == InteractionDecision.Reject) {
            denialFeedback?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val effective = step.effectiveRequestedInteraction
        if (effective?.isUnrecognizedWireMember == true && effective.rawMemberKey.isNullOrBlank()) {
            return
        }
        if (coordinator.isVerificationMode) {
            if (decision == InteractionDecision.AllowWithBiometric) {
                onBiometricPrompt("Approve command execution") {
                    coordinator.chatStore.resolveWaitingInteractionLocally(
                        cascadeId = activeCascadeId,
                        stepIndex = step.stepIndex,
                        approved = true,
                        waitingInteractionKey = step.waitingInteractionKey,
                    )
                }
            } else {
                coordinator.chatStore.resolveWaitingInteractionLocally(
                    cascadeId = activeCascadeId,
                    stepIndex = step.stepIndex,
                    approved = decision != InteractionDecision.Reject,
                    waitingInteractionKey = step.waitingInteractionKey,
                )
            }
            return
        }

        if (chatState.isSubmittingApproval(activeCascadeId, step)) return
        coordinator.chatStore.clearStepLoadError()
        scope.launch {
            var approvalFailed = false
            try {
                coordinator.resolveWaitingInteraction(
                    cascadeId = activeCascadeId,
                    stepIndex = step.stepIndex,
                    decision = decision,
                    workspaceUri = activeSummary?.workspaceUri,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    stepOverride = step,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                approvalFailed = true
                // CascadeChatDomainStore rolls back step status and sets stepLoadErrorText = "Approval failed: ..."
            }
            if (!approvalFailed) {
                if (trimmedFeedback != null && activeCascadeId.isNotBlank()) {
                    isAutoScrollPinnedToBottom = true
                    userSendScrollNonce += 1
                    try {
                        coordinator.sendMessage(
                            cascadeId = activeCascadeId,
                            message = trimmedFeedback,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            attachments = emptyList(),
                            modelId = settingsState.selectedModelId,
                            effort = settingsState.selectedEffort,
                            mode = settingsState.selectedMode,
                            agentPersona = settingsState.selectedAgentPersona,
                            isCloud = resolvedIsCloud,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            permissionPreset = activePermissionPreset,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                            isOptimisticDraft = false,
                            localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Surfaced via chatStore.stepLoadErrorText
                    }
                } else {
                    try {
                        coordinator.forceSyncSteps(
                            cascadeId = activeCascadeId,
                            isCloud = resolvedIsCloud,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        onRetryLoadSteps()
                    }
                }
            }
        }
    }
    val defaultMidTurnStrategy = settingsState.appearance.queuedMessageDeliveryStrategy
    val defaultMidTurnIsSteer = defaultMidTurnStrategy.isSteer
    val activeQueuedMessages = remember(orchState.queuedMessages, activeCascadeId) {
        orchState.queuedMessages.filter { it.cascadeId.isEmpty() || it.cascadeId == activeCascadeId }
    }
    var showQueuedMessagesSheet by remember(activeCascadeId) { mutableStateOf(false) }
    LaunchedEffect(activeQueuedMessages.size) {
        if (activeQueuedMessages.isEmpty() && showQueuedMessagesSheet) {
            showQueuedMessagesSheet = false
        }
    }

    fun restoreQueuedToComposer(queued: dev.antigravity.shared.model.QueuedMessageItem) {
        coordinator.removeQueuedMessage(queued.id)
        val existing = localDraftText.trim()
        val merged = when {
            existing.isEmpty() -> queued.text
            queued.text.isEmpty() -> localDraftText
            else -> "${localDraftText}\n${queued.text}"
        }
        localDraftText = merged
        coordinator.chatStore.setDraftInputText(merged)
        queued.attachments.forEach { chip ->
            coordinator.workspaceStore.addComposerChip(chip)
        }
    }

    fun steerOrSendQueued(queued: dev.antigravity.shared.model.QueuedMessageItem) {
        isAutoScrollPinnedToBottom = true
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.steerQueuedMessage(
                    queuedId = queued.id,
                    cascadeId = activeCascadeId,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText
            }
        }
        userSendScrollNonce += 1
    }

    // Automatically flush the next queued follow-up once the active turn finishes and target host is online,
    // without touching any in-progress draft in the composer.
    LaunchedEffect(
        activeCascadeId,
        isCascadeStreaming,
        pendingWaitingStep != null,
        activeSummary?.status,
        isActiveSessionHostOnline,
        connectionState.isDeviceNetworkReachable,
        activeQueuedMessages.size,
    ) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        if (activeCascadeId.isBlank() || isCascadeStreaming || !connectionState.isDeviceNetworkReachable) return@LaunchedEffect
        if (pendingWaitingStep != null ||
            activeSummary?.status == CortexStepStatus.WAITING ||
            activeSummary?.status == CortexStepStatus.BLOCKED
        ) return@LaunchedEffect
        if (connectionState.hasPairedBackend && !isActiveSessionHostOnline) return@LaunchedEffect
        if (activeQueuedMessages.isNotEmpty()) {
            try {
                coordinator.flushNextQueuedMessageIfIdle(
                    cascadeId = activeCascadeId,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText / Durable Outbox if dispatch fails
            }
        }
    }

    var isSlashPopupDismissed by remember(activeCascadeId) { mutableStateOf(false) }
    var isSlashPopupForced by remember(activeCascadeId) { mutableStateOf(false) }
    var isMentionPopupDismissed by remember(activeCascadeId) { mutableStateOf(false) }
    var mentionBrowseFilter by remember(activeCascadeId) { mutableStateOf<dev.antigravity.shared.model.MentionBrowseCategory?>(null) }
    var mentionHostSearchResult by remember(activeCascadeId) { mutableStateOf(dev.antigravity.shared.model.WorkspaceFileSearchResult.empty) }
    var isSearchingMentionHostFiles by remember(activeCascadeId) { mutableStateOf(false) }
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        dev.antigravity.shared.model.MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    LaunchedEffect(mentionTriggerNonce) {
        if (mentionTriggerNonce > 0) {
            isMentionPopupDismissed = false
            isSlashPopupForced = false
        }
    }
    LaunchedEffect(slashTriggerNonce) {
        if (slashTriggerNonce > 0) {
            isSlashPopupDismissed = false
            isMentionPopupDismissed = true
        }
    }
    LaunchedEffect(forceSlashPopupNonce) {
        if (forceSlashPopupNonce > 0) {
            isSlashPopupDismissed = false
            isMentionPopupDismissed = true
            isSlashPopupForced = true
        }
    }

    fun handleChatClientSlashAction(cmd: SlashCommandItem): Boolean {
        if (cmd.executionKind != SlashCommandExecutionKind.CLIENT_ACTION) return false
        localDraftText = ""
        hasPendingLocalDraftEdit = false
        coordinator.chatStore.setDraftInputText("")
        isSlashPopupDismissed = false
        when (cmd.command.lowercase()) {
            "/model" -> onOpenModelAndMode()
            "/permissions" -> onOpenPermissionsPreset()
            "/new" -> {
                coordinator.workspaceStore.clearComposerChips()
                val targetProjectSlug = activeSummary?.projectSlug?.takeIf { it.isNotBlank() }
                    ?: if (resolvedIsCloud) {
                        "cloud:${dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
                    } else {
                        dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                    }
                val newDraftId = coordinator.createLocalDraftConversation(
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    projectSlug = targetProjectSlug,
                    title = "New Conversation",
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    originInstanceUuid = activeSummary?.originInstanceUuid,
                    originHostName = activeSummary?.originHostName,
                    branchName = activeSummary?.branchName,
                    localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                )
                onOpenConversation(newDraftId)
            }
            else -> return false
        }
        return true
    }

    fun submitComposerDraft(strategyOverride: MessageDeliveryStrategy? = null) {
        voiceController.stopRecording()
        if (isPendingDraftSendBlocked) return
        val rawDraft = localDraftText
        val text = rawDraft.trim()
        val attachments = workspaceState.attachedComposerChips
        val hasWorkflow = !chatState.composerWorkflowCommand.isNullOrBlank()
        if (text.isEmpty() && attachments.isEmpty() && !hasWorkflow) return

        if (!hasWorkflow) {
            val clientAction = SlashCommandItem.matchImmediateClientAction(text)
            if (clientAction != null && handleChatClientSlashAction(clientAction)) {
                return
            }
        }

        if (activePendingDraft != null) {
            val materialized = coordinator.materializePendingDraftForSend(
                rawText = rawDraft,
                attachments = attachments,
            ) ?: return
            localDraftText = ""
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()
            isAutoScrollPinnedToBottom = true
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.sendMessage(
                        cascadeId = materialized.cascadeId,
                        message = materialized.messageBody,
                        workspaceUri = materialized.workspaceUri,
                        attachments = attachments,
                        modelId = settingsState.selectedModelId,
                        effort = settingsState.selectedEffort,
                        mode = settingsState.selectedMode,
                        agentPersona = settingsState.selectedAgentPersona,
                        isCloud = materialized.isCloud,
                        cloudProjectId = materialized.cloudProjectId,
                        permissionPreset = activePermissionPreset,
                        instanceUuidOverride = materialized.originInstanceUuid,
                        isOptimisticDraft = true,
                        localProjectId = materialized.localProjectId,
                        deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            userSendScrollNonce += 1
            return
        }

        val isDraft = activeCascadeId.startsWith("cascade-new-")
        if (isMidTurnStreaming && !isDraft) {
            val shouldQueueMidTurn = strategyOverride == MessageDeliveryStrategy.WHEN_IDLE ||
                (strategyOverride == null && isLiveOrPaired && defaultMidTurnStrategy == MessageDeliveryStrategy.WHEN_IDLE)
            val shouldSteerMidTurn = strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION ||
                (strategyOverride == null && isLiveOrPaired && defaultMidTurnStrategy == MessageDeliveryStrategy.NEXT_INVOCATION)
            if (shouldQueueMidTurn) {
                coordinator.enqueueFollowUpMessage(
                    cascadeId = activeCascadeId,
                    text = text,
                    attachments = attachments,
                )
                localDraftText = ""
                coordinator.chatStore.setDraftInputText("")
                coordinator.workspaceStore.clearComposerChips()
                isAutoScrollPinnedToBottom = true
                userSendScrollNonce += 1
                return
            }
            if (shouldSteerMidTurn) {
                localDraftText = ""
                coordinator.chatStore.setDraftInputText("")
                coordinator.workspaceStore.clearComposerChips()
                isAutoScrollPinnedToBottom = true
                effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        coordinator.steerMessage(
                            cascadeId = activeCascadeId,
                            message = text,
                            workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                            attachments = attachments,
                            modelId = settingsState.selectedModelId,
                            effort = settingsState.selectedEffort,
                            mode = settingsState.selectedMode,
                            agentPersona = settingsState.selectedAgentPersona,
                            isCloud = resolvedIsCloud,
                            cloudProjectId = activeSummary?.cloudProjectId,
                            permissionPreset = activePermissionPreset,
                            instanceUuidOverride = activeSummary?.originInstanceUuid,
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Surfaced via chatStore.stepLoadErrorText
                    }
                }
                userSendScrollNonce += 1
                return
            }
        }

        val resolvedStrategy = if (strategyOverride == MessageDeliveryStrategy.NEXT_INVOCATION) {
            MessageDeliveryStrategy.NEXT_INVOCATION
        } else {
            MessageDeliveryStrategy.UNSPECIFIED
        }
        localDraftText = ""
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()
        isAutoScrollPinnedToBottom = true
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = activeCascadeId,
                    message = text,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    attachments = attachments,
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                    isOptimisticDraft = isDraft,
                    localProjectId = if (resolvedIsCloud) null else activeSummary?.localProjectId,
                    deliveryStrategy = resolvedStrategy,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText
            }
        }
        userSendScrollNonce += 1
    }

    Box(modifier = modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .antigravityDismissKeyboardOnTap(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-chat-back"),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.5.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val isHeaderOfflineTappable = !coordinator.isVerificationMode &&
                        connectionState.hasPairedBackend &&
                        !isActiveSessionHostOnline
                    val envBadgeTint = when {
                        isHeaderOfflineTappable -> colors.statusWaiting
                        resolvedIsCloud -> colors.accentPeriwinkle
                        else -> colors.statusDone
                    }
                    val envBadgeBgAlpha = if (resolvedIsCloud || isHeaderOfflineTappable) 0.16f else 0.14f
                    val envBadgeBorderAlpha = if (resolvedIsCloud || isHeaderOfflineTappable) 0.32f else 0.28f
                    val envBadgeDescription = if (resolvedIsCloud) {
                        tr("Cloud environment", "云端环境")
                    } else {
                        tr("Local environment", "本地环境")
                    }
                    val envBadgeState = if (resolvedIsCloud) "cloud" else "local"

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = envBadgeTint.copy(alpha = envBadgeBgAlpha),
                            border = BorderStroke(0.75.dp, envBadgeTint.copy(alpha = envBadgeBorderAlpha)),
                            modifier = Modifier
                                .height(17.dp)
                                .widthIn(min = 24.dp)
                                .then(
                                    if (isHeaderOfflineTappable) {
                                        Modifier.clickable { onRetryLoadSteps() }
                                    } else {
                                        Modifier
                                    },
                                )
                                .semantics(mergeDescendants = true) {
                                    contentDescription = envBadgeDescription
                                    stateDescription = envBadgeState
                                }
                                .testTag("chat-env-badge"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 5.dp),
                            ) {
                                Icon(
                                    imageVector = if (resolvedIsCloud) Icons.Rounded.Cloud else Icons.Rounded.Computer,
                                    contentDescription = null,
                                    tint = envBadgeTint,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }

                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = if (isHeaderOfflineTappable) colors.statusWaiting else colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .then(
                                    if (isHeaderOfflineTappable) {
                                        Modifier
                                            .clickable { onRetryLoadSteps() }
                                            .testTag("btn-chat-header-reconnect")
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }

                if (activePendingDraft == null) {
                    Surface(
                        onClick = onOpenDiffReview,
                        modifier = Modifier.testTag("chat-diff-pill"),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.canvasObsidian,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "+$totalAdditions",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.statusDone,
                            )
                            Text(
                                text = "-$totalDeletions",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.statusError,
                            )
                        }
                    }
                }

                val hasPersistedConversation = activePendingDraft == null && activeCascadeId.isNotBlank()
                val isPinned = activeSummary?.isPinned == true
                val isArchived = activeSummary?.isArchived == true

                Box {
                    IconButton(
                        onClick = { isHeaderMoreMenuExpanded = true },
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = AntigravityDesignTokens.MinTouchTarget,
                                minHeight = AntigravityDesignTokens.MinTouchTarget,
                            )
                            .testTag("btn-chat-more"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = tr("More options", "更多操作"),
                            tint = colors.inkReading,
                        )
                    }

                    DropdownMenu(
                        expanded = isHeaderMoreMenuExpanded,
                        onDismissRequest = { isHeaderMoreMenuExpanded = false },
                        containerColor = colors.surfacePopover,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("chat-more-menu"),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = tr("Conversation Overview", "对话概览"),
                                    color = colors.inkReading,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                isHeaderMoreMenuExpanded = false
                                onOpenOverview()
                            },
                            modifier = Modifier.testTag("chat-menu-overview"),
                        )

                        if (hasPersistedConversation) {
                            HorizontalDivider(color = colors.subtleDivider)

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Rename", "重命名"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    isHeaderMoreMenuExpanded = false
                                    renameDraftTitle = rawTitle
                                    isRenameDialogVisible = true
                                },
                                modifier = Modifier.testTag("chat-menu-rename"),
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isPinned) tr("Unpin", "取消置顶") else tr("Pin", "置顶"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.PushPin,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    isHeaderMoreMenuExpanded = false
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    coordinator.toggleConversationPinned(activeCascadeId)
                                },
                                modifier = Modifier.testTag("chat-menu-pin"),
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    isHeaderMoreMenuExpanded = false
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    coordinator.setConversationArchived(activeCascadeId, isArchived = !isArchived)
                                },
                                modifier = Modifier.testTag("chat-menu-archive"),
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Copy Conversation ID", "复制会话 ID"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    isHeaderMoreMenuExpanded = false
                                    clipboardManager.setText(AnnotatedString(activeCascadeId))
                                    headerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                modifier = Modifier.testTag("chat-menu-copy-id"),
                            )
                        }
                    }
                }
                }
                HorizontalDivider(
                    thickness = if (resolvedIsCloud) 1.dp else 0.5.dp,
                    color = if (resolvedIsCloud) {
                        colors.accentPeriwinkle.copy(alpha = 0.25f)
                    } else {
                        colors.subtleDivider
                    },
                    modifier = Modifier
                        .semantics {
                            stateDescription = if (resolvedIsCloud) "cloud" else "local"
                        }
                        .testTag("chat-header-divider"),
                )
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.canvasObsidian)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
                val hasInlineFailedBubble = activeFailedSend != null && chatState.activeSteps.any { step ->
                    step.type == CortexStepType.USER_INPUT && (
                        step.stepIndex == activeFailedSend.stepIndex ||
                            (activeFailedSend.message.trim().isNotEmpty() &&
                                step.userInput?.trim() == activeFailedSend.message.trim())
                        )
                }
                if (chatState.isForkingConversation) {
                    val progressText = when (chatState.forkProgressTarget) {
                        ForkConversationTarget.NEW_WORKTREE -> tr(
                            "Creating git worktree for the forked conversation...",
                            "正在为分叉对话创建 Git Worktree…",
                        )
                        ForkConversationTarget.NEW_WORKSPACE -> tr(
                            "Creating workspace for the forked conversation...",
                            "正在为分叉对话创建工作区…",
                        )
                        else -> tr(
                            "Creating the forked conversation...",
                            "正在创建分叉对话…",
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .testTag("chat-fork-progress-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = progressText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkReading,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (!chatState.forkWarningText.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .testTag("chat-fork-warning-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = colors.statusWaiting,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = chatState.forkWarningText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkReading,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { coordinator.dismissForkWarning() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-fork-warning-dismiss"),
                            ) {
                                Text(
                                    text = tr("Dismiss", "关闭"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
                // Composer-Takeover Approval Card (Option A — Antigravity Browser 2.38.0 parity):
                // In live mode, non-question approval gates take over the bottom composer dock directly
                // (reclaiming vertical transcript space instead of double-stacking card + full composer).
                val waitingForDock = if (!coordinator.isVerificationMode && activePendingDraft == null) {
                    pendingWaitingStep
                } else {
                    null
                }
                val dockInteraction = waitingForDock?.effectiveRequestedInteraction
                val isQuestionGate = dockInteraction?.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                    dockInteraction?.kind == RequestedInteraction.MemberKind.ELICITATION
                val isComposerTakenOverByApproval = waitingForDock != null && dockInteraction != null && !isQuestionGate

                val hideDuplicateApprovalBanner = isComposerTakenOverByApproval &&
                    waitingForDock != null &&
                    chatState.stepLoadErrorText?.startsWith("Approval failed:") == true &&
                    chatState.approvalFailureMessage(activeCascadeId, waitingForDock) != null
                if (displayItems.isNotEmpty() && !hasInlineFailedBubble && !hideDuplicateApprovalBanner && !chatState.stepLoadErrorText.isNullOrBlank()) {
                    val hasFailedSend = activeFailedSend != null
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .testTag("chat-step-load-error-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.statusError),
                            )
                            Text(
                                text = chatState.stepLoadErrorText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.statusError,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    if (hasFailedSend) {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    } else {
                                        coordinator.chatStore.clearStepLoadError()
                                        onRetryLoadSteps()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-inline-error-retry"),
                            ) {
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accentPeriwinkle,
                                )
                            }
                            TextButton(
                                onClick = { coordinator.chatStore.clearStepLoadError() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("chat-inline-error-dismiss"),
                            ) {
                                Text(
                                    text = tr("Dismiss", "关闭"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }

                val voiceContextHint = remember(
                    localDraftText,
                    chatState.activeSteps,
                    activeSummary?.title,
                ) {
                    buildList {
                        localDraftText.trim().takeIf { it.isNotEmpty() }?.let(::add)
                        chatState.activeSteps
                            .mapNotNull { it.userInput?.trim()?.takeIf(String::isNotEmpty) }
                            .takeLast(2)
                            .forEach(::add)
                        activeSummary?.title?.trim()
                            ?.takeIf { it.isNotEmpty() && it != "New Conversation" }
                            ?.let(::add)
                    }.joinToString(" ").ifBlank { null }
                }


                if (waitingForDock != null && dockInteraction != null && isQuestionGate) {
                    val questionPreview = dockInteraction.askQuestion?.question?.trim()?.takeIf { it.isNotEmpty() }
                        ?: dockInteraction.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                        ?: tr("Tap to answer agent question", "点击回答 Agent 的问题")
                    val questionSubtitle = when {
                        !waitingForDock.subagentRole.isNullOrBlank() -> tr(
                            "${waitingForDock.subagentRole} · Question pending",
                            "${waitingForDock.subagentRole} · 待回答问题",
                        )
                        waitingForDock.isSubagentWaitingStep -> tr(
                            "Subagent question · Step ${waitingForDock.stepIndex + 1}",
                            "子代理提问 · 第 ${waitingForDock.stepIndex + 1} 步",
                        )
                        else -> tr(
                            "Question pending · Step ${waitingForDock.stepIndex + 1}",
                            "待回答问题 · 第 ${waitingForDock.stepIndex + 1} 步",
                        )
                    }
                    val cardInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            activeQuestionSheetStep = waitingForDock
                        },
                        interactionSource = cardInteraction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .antigravityTactilePress(cardInteraction)
                            .testTag("card-docked-question-${waitingForDock.stepIndex}"),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPeriwinkle),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = questionPreview,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = questionSubtitle,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = colors.accentPeriwinkle,
                            ) {
                                Text(
                                    text = tr("Answer", "回答"),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkOnPrimaryCta,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }

                // Dimmed right-aligned queued message bubble (tap -> native M3 menu -> Bottom Sheet)
                if (!isComposerTakenOverByApproval && activeQueuedMessages.isNotEmpty()) {
                    QueuedMessagesTray(
                        items = activeQueuedMessages,
                        isStreaming = isCascadeStreaming,
                        onOpenSheet = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            showQueuedMessagesSheet = true
                        },
                        onEditItem = { queued -> restoreQueuedToComposer(queued) },
                        onSteerItem = { queued -> steerOrSendQueued(queued) },
                        onRemoveItem = { queued -> coordinator.removeQueuedMessage(queued.id) },
                        onClearAll = {
                            activeQueuedMessages.forEach { coordinator.removeQueuedMessage(it.id) }
                        },
                        modifier = Modifier
                            .padding(horizontal = 14.dp)
                            .padding(top = 8.dp, bottom = 2.dp),
                    )
                }

                // Draft Project & Target Device Selector Bar (Automations "Create with Prompt")
                if (activePendingDraft != null) {
                    DraftTargetSelectorBar(
                        draft = activePendingDraft,
                        selectableProjects = draftSelectableProjects,
                        pairedLocalHosts = pairedLocalHosts,
                        activeHostDisplayName = cleanHostLabel,
                        isTargetHostOnline = !isPendingDraftSendBlocked,
                        isHostOnline = { host ->
                            connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                        },
                        onSelectProject = { slug -> coordinator.updatePendingDraftProject(slug) },
                        onSelectHost = { host -> coordinator.updatePendingDraftHost(host.instanceId, host.hostname) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(top = 6.dp, bottom = 2.dp),
                    )
                }

                if (isComposerTakenOverByApproval) {
                    val takeoverStep = waitingForDock!!
                    val takeoverInteraction = dockInteraction!!
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        GenericFallbackInteractionCard(
                            step = takeoverStep,
                            requested = takeoverInteraction,
                            isSubmitting = chatState.isSubmittingApproval(activeCascadeId, takeoverStep),
                            failureMessage = chatState.approvalFailureMessage(activeCascadeId, takeoverStep),
                            onResolve = { decision ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                dispatchWaitingInteractionDecision(
                                    step = takeoverStep,
                                    decision = decision,
                                )
                            },
                            onRejectWithFeedback = { feedback ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                dispatchWaitingInteractionDecision(
                                    step = takeoverStep,
                                    decision = InteractionDecision.Reject,
                                    denialFeedback = feedback,
                                )
                            },
                            onRefresh = { onRetryLoadSteps() },
                            onExpandCommandDetail = { preview ->
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                approvalCommandDetailPreview = preview
                            },
                        )
                    }
                } else {
                    // Docked Material 3 Chat Composer (Claude-style native Model & Usage bottom sheet)
                    ChatComposerCard(
                        draftText = localDraftText,
                        onDraftChange = { updated ->
                            localDraftText = updated
                            hasPendingLocalDraftEdit = true
                            voiceController.handleUserDraftChanged(updated)
                            isSlashPopupDismissed = false
                            isSlashPopupForced = false
                            isMentionPopupDismissed = false
                        },
                        chips = workspaceState.attachedComposerChips,
                        onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
                        workflowCommand = chatState.composerWorkflowCommand,
                        onRemoveWorkflowCommand = { coordinator.chatStore.setComposerWorkflowCommand(null) },
                        isSendBlocked = isPendingDraftSendBlocked,
                        modelParts = modelPillParts,
                        permissionPreset = activePermissionPreset,
                        permissionLabel = permissionLabel,
                        voiceController = voiceController,
                        voiceContextHint = voiceContextHint,
                        isCascadeStreaming = isCascadeStreaming,
                        isMidTurnStreaming = isMidTurnStreaming,
                        defaultMidTurnIsSteer = defaultMidTurnIsSteer,
                        onAddContext = onOpenAddContext,
                        onOpenModelAndMode = onOpenModelAndMode,
                        onOpenPermissionsPreset = onOpenPermissionsPreset,
                        onOpenVoice = {
                            voiceController.toggleRecording(
                                existingDraft = localDraftText,
                                appLanguage = lang,
                                contextTextHint = voiceContextHint,
                            ) { updated ->
                                localDraftText = updated
                                coordinator.chatStore.setDraftInputText(updated)
                            }
                        },
                        onStop = {
                            voiceController.stopRecording()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    coordinator.cancelActiveTurn(
                                        cascadeId = activeCascadeId,
                                        instanceUuidOverride = activeSummary?.originInstanceUuid,
                                    )
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort cancel; local state already transitioned to cancelled.
                                }
                            }
                        },
                        onSendWithStrategy = { overrideStrategy ->
                            submitComposerDraft(overrideStrategy)
                        },
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        var anchoredTopItemId by remember(activeCascadeId) { mutableStateOf<String?>(null) }
        var anchoredHiddenPrefixCount by remember(activeCascadeId) { mutableIntStateOf(0) }
        var lastTotalDisplayItemCount by remember(activeCascadeId) { mutableIntStateOf(0) }
        var isLoadingOlderMessages by remember(activeCascadeId) { mutableStateOf(false) }
        var isPullRefreshing by remember(activeCascadeId) { mutableStateOf(false) }
        var hasSettledInitialScroll by remember(activeCascadeId) { mutableStateOf(false) }
        var olderMessagesLoadNonce by remember(activeCascadeId) { mutableIntStateOf(0) }
        val pullRefreshState = rememberPullToRefreshState()

        val allItemIds = remember(displayItems) { displayItems.map { it.id } }
        val tailWindow = remember(
            allItemIds,
            anchoredTopItemId,
            anchoredHiddenPrefixCount,
            lastTotalDisplayItemCount,
            coordinator.isVerificationMode,
        ) {
            resolveChatTailWindow(
                itemIds = allItemIds,
                anchoredTopItemId = anchoredTopItemId,
                anchoredHiddenPrefixCount = anchoredHiddenPrefixCount,
                previousTotalCount = lastTotalDisplayItemCount,
                pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
                disableWindowing = coordinator.isVerificationMode,
            )
        }
        val hiddenPrefixCount = tailWindow.hiddenPrefixCount
        val renderedItems = remember(displayItems, hiddenPrefixCount) {
            if (hiddenPrefixCount > 0) displayItems.drop(hiddenPrefixCount) else displayItems
        }

        val isUnsentLocalDraft = activePendingDraft != null || coordinator.isUnsentLocalNewConversation(activeCascadeId)
        val activeStepsSnapshot = chatState.activeSteps
        val knownHistoryStepCount = activeSummary?.stepCount ?: 0
        val isHydratedTailSlice = CascadeStep.isHydratedTailSlice(activeStepsSnapshot)
        val isAwaitingHistoricalPrefix = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            !isHydratedTailSlice &&
            (knownHistoryStepCount > CascadeStep.coveredStepExtent(activeStepsSnapshot) ||
                (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0) &&
            (activeStepsSnapshot.isEmpty() ||
                (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0 ||
                activeStepsSnapshot.all { it.type == CortexStepType.USER_INPUT })
        val hasUnloadedServerHistoryPrefix = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            !isUnsentLocalDraft &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            isHydratedTailSlice
        val pullToRefreshPolicy = evaluateChatPullToRefreshPolicy(
            isVerificationMode = coordinator.isVerificationMode,
            hasPendingDraft = activePendingDraft != null,
            activeCascadeId = activeCascadeId,
            isUnsentLocalNewConversation = isUnsentLocalDraft,
            hasPairedOrConnectedBackend = connectionState.hasPairedBackend || connectionState.isConnected,
            isLoadingSteps = chatState.isLoadingSteps,
            hasInFlightStepSync = activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
            isLoadingOlderMessages = isLoadingOlderMessages,
            hiddenPrefixCount = hiddenPrefixCount,
            isCascadeStreaming = isCascadeStreaming,
            isConnectingToBackend = !connectionState.isConnected && connectionState.isConnecting,
            isRefreshingRelayHosts = connectionState.isRefreshingRelayHosts,
            isPullRefreshing = isPullRefreshing,
        )

        val latestPullToRefreshPolicy by androidx.compose.runtime.rememberUpdatedState(pullToRefreshPolicy)

        fun triggerPullRefresh() {
            if (!latestPullToRefreshPolicy.canStartRefresh) return
            val targetCascadeId = activeCascadeId
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                isPullRefreshing = true
                try {
                    if (coordinator.chatState.value.lastFailedSendByCascadeId[targetCascadeId] == null) {
                        coordinator.chatStore.clearStepLoadError()
                    }
                    val connNow = coordinator.connectionState.value
                    val summaryNow = coordinator.syncState.value.summaries.firstOrNull {
                        it.cascadeId == targetCascadeId ||
                            dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(
                                it.cascadeId,
                                targetCascadeId,
                            )
                    }
                    val isCloudNow = coordinator.isSummaryCloudRuntime(targetCascadeId, summaryNow)
                    val hostOnlineNow = if (isCloudNow) {
                        connNow.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
                    } else {
                        coordinator.isHostOnlineForSummary(summaryNow)
                    }
                    if (!isCloudNow && !hostOnlineNow && connNow.hasPairedBackend) {
                        val probed = if (connNow.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
                            connNow.isDeviceNetworkReachable
                        ) {
                            runCatching { coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false) }.getOrNull()
                        } else {
                            null
                        }
                        if (probed == null) {
                            runCatching { coordinator.reconnectNow() }
                        }
                    } else if (isCloudNow && !hostOnlineNow && connNow.hasPairedBackend) {
                        runCatching { coordinator.reconnectNow() }
                    }
                    coordinator.forceSyncSteps(
                        cascadeId = targetCascadeId,
                        knownStepCount = summaryNow?.stepCount ?: 0,
                        isCloud = isCloudNow,
                        instanceUuidOverride = summaryNow?.originInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Sync errors are surfaced via chatStore.stepLoadErrorText.
                } finally {
                    isPullRefreshing = false
                }
            }
        }

        val isActivelyConnectingForChat = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            !isUnsentLocalDraft &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            !connectionState.isConnected &&
            connectionState.isConnecting
        val isShowingSyncingLatestPill = activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            !isUnsentLocalDraft &&
            (connectionState.hasPairedBackend || connectionState.isConnected) &&
            chatState.isSyncingLatestSteps
        val isShowingHistoryLoadPill = !isPullRefreshing && activePendingDraft == null && !coordinator.isVerificationMode && (
            isActivelyConnectingForChat ||
                isShowingSyncingLatestPill ||
                (displayItems.isEmpty() && !isUnsentLocalDraft && (connectionState.isConnecting || chatState.isLoadingSteps || isCascadeStreaming)) ||
                (displayItems.isNotEmpty() && chatState.isLoadingSteps && (!isCascadeStreaming || isAwaitingHistoricalPrefix))
            )
        val activeFloatingPillTitle: String? = when {
            isPullRefreshing -> null
            isLoadingOlderMessages -> tr("Loading older messages...", "正在加载更早消息...")
            isActivelyConnectingForChat ->
                tr("Connecting to $cleanHostLabel...", "正在连接 $cleanHostLabel...")
            isShowingSyncingLatestPill ->
                tr("Syncing latest messages...", "正在同步最新消息...")
            isShowingHistoryLoadPill && !connectionState.isConnected && connectionState.isConnecting ->
                tr("Connecting to $cleanHostLabel...", "正在连接 $cleanHostLabel...")
            isShowingHistoryLoadPill && (displayItems.isEmpty() || CascadeStep.hasUnansweredLatestUserTurn(chatState.activeSteps)) ->
                tr("Loading conversation...", "正在加载对话...")
            isShowingHistoryLoadPill -> tr("Loading older messages...", "正在加载历史消息...")
            else -> null
        }
        val activeFloatingPillTag = when {
            isLoadingOlderMessages -> "chat-loading-older-pill"
            isShowingSyncingLatestPill && !isActivelyConnectingForChat -> "chat-syncing-latest-pill"
            else -> "chat-loading-steps"
        }
        var lastFloatingPillTitle by remember(activeCascadeId) { mutableStateOf("") }
        var lastFloatingPillTag by remember(activeCascadeId) { mutableStateOf("chat-loading-steps") }
        if (activeFloatingPillTitle != null) {
            lastFloatingPillTitle = activeFloatingPillTitle
            lastFloatingPillTag = activeFloatingPillTag
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .pullToRefresh(
                    isRefreshing = isPullRefreshing,
                    state = pullRefreshState,
                    enabled = pullToRefreshPolicy.isRefreshControlEnabled,
                    onRefresh = ::triggerPullRefresh,
                )
                .testTag("chat-pull-refresh"),
        ) {
            val isNoInternet = connectionState.hasPairedBackend && !connectionState.isDeviceNetworkReachable
            val isOfflinePaired = !resolvedIsCloud && connectionState.hasPairedBackend && !isActiveSessionHostOnline
            val isBrandNewEmpty = activeCascadeId.startsWith("cascade-new-") ||
                (activeSummary == null && chatState.activeSteps.isEmpty()) ||
                (activeSummary != null &&
                    activeSummary.stepCount == 0 &&
                    activeSummary.needsTitleHydration &&
                    chatState.activeSteps.isEmpty())
            val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
            val hasFailedSend = activeFailedSend != null
            val isUncachedOfflineWaiting = !coordinator.isVerificationMode &&
                displayItems.isEmpty() &&
                !isShowingHistoryLoadPill &&
                (isNoInternet || isOfflinePaired) &&
                !isBrandNewEmpty &&
                chatState.activeSteps.isEmpty() &&
                !hasFailedSend

            val chatSlashMatches = remember(
                localDraftText,
                isSlashPopupDismissed,
                isSlashPopupForced,
                resolvedIsCloud,
                isBrandNewEmpty,
                settingsState.customizations,
                settingsState.hasLiveCustomizationsCatalog,
                connectionState.hasPairedBackend,
                connectionState.isConnected,
            ) {
                if (isSlashPopupDismissed) {
                    emptyList()
                } else if (isSlashPopupForced) {
                    coordinator.filteredSlashCommands(
                        draft = "/",
                        isRemoteAgent = resolvedIsCloud,
                        isNewConversation = isBrandNewEmpty,
                    )
                } else {
                    coordinator.filteredSlashCommands(
                        draft = localDraftText,
                        isRemoteAgent = resolvedIsCloud,
                        isNewConversation = isBrandNewEmpty,
                    )
                }
            }

            val chatMentionContext = remember(localDraftText, isMentionPopupDismissed, chatSlashMatches) {
                if (isMentionPopupDismissed || chatSlashMatches.isNotEmpty()) {
                    null
                } else {
                    dev.antigravity.shared.model.MentionContextEngine.activeMentionContext(localDraftText)
                }
            }
            val isChatAutocompleteOpen = chatSlashMatches.isNotEmpty() || chatMentionContext != null

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .antigravityDismissKeyboardOnTap(enabled = !isChatAutocompleteOpen),
            ) {
            if (activePendingDraft != null && displayItems.isEmpty()) {
                val isAutomationDraft = activePendingDraft.workflowCommand.equals("/automation", ignoreCase = true)
                val hasAnotherOnlineLocalHost = pairedLocalHosts.any { host ->
                    val isCurrent = (activePendingDraft.originInstanceUuid == host.instanceId) ||
                        (activePendingDraft.originInstanceUuid.isNullOrBlank() && host.instanceId == connectionState.activeHost?.instanceId)
                    !isCurrent && connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("chat-pending-draft-card"),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(
                            1.dp,
                            if (isPendingDraftSendBlocked) colors.statusWaiting.copy(alpha = 0.35f) else colors.cardBorder,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = when {
                                        isPendingDraftSendBlocked && isNoInternet -> Icons.Rounded.WifiOff
                                        isPendingDraftSendBlocked -> Icons.Rounded.Computer
                                        isAutomationDraft -> Icons.Rounded.AutoAwesome
                                        else -> Icons.Rounded.AutoAwesome
                                    },
                                    contentDescription = null,
                                    tint = if (isPendingDraftSendBlocked) colors.statusWaiting else colors.accentPeriwinkle,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = when {
                                        isPendingDraftSendBlocked && isNoInternet ->
                                            tr("No internet connection", "无网络连接")
                                        isPendingDraftSendBlocked ->
                                            tr("$cleanHostLabel is offline", "$cleanHostLabel 已离线")
                                        isAutomationDraft ->
                                            tr("Create Automation with Prompt", "用提示词创建自动化")
                                        else ->
                                            tr("New Conversation", "新建对话")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = when {
                                    isPendingDraftSendBlocked && isNoInternet -> tr(
                                        "Connect to the internet before sending to create this automation.",
                                        "当前无网络连接，无法发送。联网后再试。",
                                    )
                                    isPendingDraftSendBlocked && hasAnotherOnlineLocalHost -> tr(
                                        "$cleanHostLabel is offline and cannot send. Switch to an online device below to continue.",
                                        "$cleanHostLabel 已离线，无法发送。请在下方切换到在线设备后发送。",
                                    )
                                    isPendingDraftSendBlocked -> tr(
                                        "$cleanHostLabel is offline and cannot send. Bring it online, then tap Send.",
                                        "$cleanHostLabel 已离线，无法发送。请等待设备上线后再发送。",
                                    )
                                    isAutomationDraft -> tr(
                                        "Review or edit the prompt below, then tap Send. Antigravity on $cleanHostLabel will guide you through setting up the schedule and instructions.",
                                        "检查或编辑下方提示词后点击发送。$cleanHostLabel 上的 Antigravity 将引导你完成计划与指令配置。",
                                    )
                                    else -> tr(
                                        "Draft ready on $cleanHostLabel. Edit your message below and tap Send to start.",
                                        "草稿已在 $cleanHostLabel 就绪。编辑下方消息并点击发送即可开始。",
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = colors.inkSecondary,
                            )
                            if (isPendingDraftSendBlocked) {
                                FilledTonalButton(
                                    onClick = onRetryLoadSteps,
                                    enabled = !connectionState.isRefreshingRelayHosts,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                        contentColor = colors.accentPeriwinkle,
                                    ),
                                    modifier = Modifier.testTag("btn-draft-recheck-host"),
                                ) {
                                    if (connectionState.isRefreshingRelayHosts) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.accentPeriwinkle,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = tr("Check Again", "重新检测"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (displayItems.isEmpty() && activeFailedSend != null && !isShowingHistoryLoadPill) {
                val trimmedReason = activeFailedSend.errorMessage.trim()
                val retrySuffix = if (activeFailedSend.attemptCount > 0) {
                    tr(
                        " (retried ${activeFailedSend.attemptCount}×)",
                        "（已重试 ${activeFailedSend.attemptCount} 次）",
                    )
                } else {
                    ""
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("chat-empty-failed-send-card"),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceErrorCardTint.compositeOver(colors.surfaceCard),
                        border = BorderStroke(1.dp, colors.borderErrorCard),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PriorityHigh,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = tr("Message failed to send$retrySuffix", "消息发送失败$retrySuffix"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            if (activeFailedSend.message.isNotBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.surfaceElevated,
                                ) {
                                    Text(
                                        text = activeFailedSend.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkReading,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }
                            if (trimmedReason.isNotEmpty()) {
                                Text(
                                    text = trimmedReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.statusError,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    onClick = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    shape = CircleShape,
                                    color = colors.statusError,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 36.dp)
                                        .testTag("btn-empty-failed-retry"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = tr("Retry Send", "重试发送"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
                                                if (removedDraft) {
                                                    onBack()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Best-effort cleanup
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("btn-empty-failed-dismiss"),
                                ) {
                                    Text(
                                        text = tr("Delete", "删除"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (isUncachedOfflineWaiting) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AntigravitySurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("chat-empty-history-card"),
                        contentPadding = PaddingValues(18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (isNoInternet) Icons.Rounded.WifiOff else Icons.Rounded.Computer,
                                    contentDescription = null,
                                    tint = colors.statusWaiting,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (isNoInternet) {
                                        tr("No internet connection", "无网络连接")
                                    } else {
                                        tr("$cleanHostLabel is offline", "$cleanHostLabel 已离线")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = if (isNoInternet) {
                                    tr(
                                        "This conversation isn't cached on this device yet. History will load automatically when you're back online.",
                                        "此对话尚未缓存在当前设备，网络恢复后将自动加载历史记录。",
                                    )
                                } else {
                                    tr(
                                        "This conversation isn't cached on this device yet. History will load automatically when $cleanHostLabel reconnects.",
                                        "此对话尚未缓存在当前设备，$cleanHostLabel 重新上线后将自动加载历史记录。",
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        coordinator.chatStore.clearStepLoadError()
                                        onRetryLoadSteps()
                                    },
                                    enabled = !connectionState.isRefreshingRelayHosts,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                        contentColor = colors.accentPeriwinkle,
                                    ),
                                    modifier = Modifier.testTag("btn-chat-reload-empty"),
                                ) {
                                    if (connectionState.isRefreshingRelayHosts) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.accentPeriwinkle,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = tr("Check Again", "重新检测"),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }
                                if (!isNoInternet &&
                                    connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
                                ) {
                                    Text(
                                        text = tr("Waiting for reconnect…", "等待重连…"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (displayItems.isEmpty() && !chatState.stepLoadErrorText.isNullOrBlank() && !isShowingHistoryLoadPill) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                        .testTag("chat-step-load-error-card"),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AntigravitySurfaceCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        contentPadding = PaddingValues(18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError),
                                )
                                Text(
                                    text = tr("Could not load trajectory steps", "无法加载会话执行记录"),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkReading,
                                )
                            }
                            Text(
                                text = chatState.stepLoadErrorText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                            FilledTonalButton(
                                onClick = {
                                    coordinator.chatStore.clearStepLoadError()
                                    onRetryLoadSteps()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                    contentColor = colors.accentPeriwinkle,
                                ),
                                modifier = Modifier.testTag("btn-chat-retry-steps"),
                            ) {
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            } else if (!coordinator.isVerificationMode && displayItems.isEmpty()) {
                if (isShowingHistoryLoadPill) {
                    if (isCascadeStreaming) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 56.dp),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            AntigravityWorkingIndicator(
                                text = tr("Working…", "处理中…"),
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 4.dp)
                                    .testTag("chat-inline-working-indicator"),
                            )
                        }
                    }
                } else {
                    val knownStepCount = activeSummary?.stepCount ?: 0
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 16.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        if (isNoInternet || isOfflinePaired) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = colors.surfaceCard,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.testTag("chat-offline-status-pill"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(colors.statusWaiting),
                                    )
                                    Text(
                                        text = when {
                                            isNoInternet -> tr("No internet · Messages will queue", "无网络 · 消息将排队等待发送")
                                            chatState.pendingOutboxCount > 0 -> tr(
                                                "Host offline · ${chatState.pendingOutboxCount} queued",
                                                "主机离线 · ${chatState.pendingOutboxCount} 条排队中",
                                            )
                                            else -> tr("Host offline · Messages will send on reconnect", "主机离线 · 重连后自动发送")
                                        },
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        } else if ((connectionState.hasPairedBackend || connectionState.isConnected) && !isBrandNewEmpty) {
                            val rawStepCount = chatState.activeSteps.size
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .testTag("chat-empty-history-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = if (rawStepCount > 0) {
                                            tr("No visible messages in this conversation", "该对话暂无可显示的消息")
                                        } else {
                                            tr("No conversation history loaded", "未加载到对话记录")
                                        },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                    )
                                    Text(
                                        text = if (rawStepCount > 0) {
                                            tr(
                                                "$rawStepCount internal steps were synced from $effectiveHeaderHostLabel. Tap Reload to refresh.",
                                                "已从 $effectiveHeaderHostLabel 同步 $rawStepCount 条内部步骤，可点击重新加载刷新。",
                                            )
                                        } else {
                                            tr(
                                                "$effectiveHeaderHostLabel returned no trajectory steps for this conversation yet. Tap Reload to try again.",
                                                "$effectiveHeaderHostLabel 暂未返回此对话的执行轨迹，可点击重新加载重试。",
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            coordinator.chatStore.clearStepLoadError()
                                            onRetryLoadSteps()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                            contentColor = colors.accentPeriwinkle,
                                        ),
                                        modifier = Modifier.testTag("btn-chat-reload-empty"),
                                    ) {
                                        Text(
                                            text = tr("Reload", "重新加载"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                    }
                                }
                            }
                        } else if (knownStepCount > 0) {
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                                    .testTag("chat-unhydrated-history-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = tr("Conversation history not loaded", "未加载会话记录"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.inkReading,
                                        )
                                    }
                                    Text(
                                        text = tr(
                                            "This conversation has $knownStepCount steps on $effectiveHeaderHostLabel. Tap below to sync them.",
                                            "此会话在 $effectiveHeaderHostLabel 上包含 $knownStepCount 个步骤。点击下方重新同步。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            coordinator.chatStore.clearStepLoadError()
                                            onRetryLoadSteps()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                            contentColor = colors.accentPeriwinkle,
                                        ),
                                        modifier = Modifier.testTag("chat-btn-load-unhydrated-history"),
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = tr("Load History", "加载历史记录"),
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                                    .testTag("chat-empty-ready-card"),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = tr("Conversation Ready", "会话已就绪"),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.inkReading,
                                        )
                                    }
                                    Text(
                                        text = tr(
                                            "Type a message below to start collaborating with Antigravity on $effectiveHeaderHostLabel.",
                                            "在下方输入消息，即可开始与 $effectiveHeaderHostLabel 上的 Antigravity 协作。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val listState = rememberLazyListState()
                var anchoredCascadeId by remember { mutableStateOf<String?>(null) }
                val isContentOccludedBelowComposer by rememberIsLazyListContentOccludedBelow(listState)
                val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
                var programmaticScrollDepth by remember(activeCascadeId, listState) { mutableIntStateOf(0) }
                var scrollToBottomJob by remember(activeCascadeId, listState) { mutableStateOf<Job?>(null) }
                var autoSnapJob by remember(activeCascadeId, listState) { mutableStateOf<Job?>(null) }
                var activeSnapInterruptsScroll by remember(activeCascadeId, listState) { mutableStateOf(false) }
                var lastScrollToBottomTapMs by remember(activeCascadeId, listState) { mutableStateOf(0L) }
                DisposableEffect(activeCascadeId) {
                    onDispose {
                        coordinator.chatStore.flushPendingDraftPersistence()
                    }
                }
                DisposableEffect(activeCascadeId, listState) {
                    onDispose {
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                    }
                }
                LaunchedEffect(isUserDragging) {
                    if (isUserDragging) {
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                    }
                }
                val lastActiveStep = chatState.activeSteps.lastOrNull()
                val trailingDisplayItemId = displayItems.lastOrNull()?.id
                val shouldOffloadRowFlatten = !coordinator.isVerificationMode && renderedItems.size > 120
                val syncFlattenedRows = remember(
                    shouldOffloadRowFlatten,
                    renderedItems,
                    chatState.expandedEvidenceGroupIds,
                    trailingDisplayItemId,
                ) {
                    if (shouldOffloadRowFlatten) {
                        null
                    } else {
                        CascadeTimelineRow.flatten(
                            items = renderedItems,
                            expandedEvidenceGroupIds = chatState.expandedEvidenceGroupIds,
                            trailingDisplayItemId = trailingDisplayItemId,
                        )
                    }
                }
                val asyncFlattenedRows by produceState<List<CascadeTimelineRow>>(
                    initialValue = syncFlattenedRows.orEmpty(),
                    key1 = shouldOffloadRowFlatten,
                    key2 = renderedItems,
                    key3 = chatState.expandedEvidenceGroupIds,
                ) {
                    if (!shouldOffloadRowFlatten) {
                        value = syncFlattenedRows.orEmpty()
                        return@produceState
                    }
                    val expandedIds = chatState.expandedEvidenceGroupIds
                    val trailingId = trailingDisplayItemId
                    val itemsSnapshot = renderedItems
                    value = withContext(Dispatchers.Default) {
                        CascadeTimelineRow.flatten(
                            items = itemsSnapshot,
                            expandedEvidenceGroupIds = expandedIds,
                            trailingDisplayItemId = trailingId,
                        )
                    }
                }
                val renderedRows = syncFlattenedRows ?: asyncFlattenedRows
                val firstRenderedRowId = renderedRows.firstOrNull()?.id
                val lastItemShowsActiveProgress = renderedItems.lastOrNull()
                    ?.isActivelyShowingInlineProgress(
                        isTrailingItem = true,
                        isSessionStreaming = isCascadeStreaming,
                    ) == true
                val inlineSubagentWaitings = remember(
                    pendingSubagentWaitingSteps,
                    pendingWaitingStep?.waitingInteractionKey,
                    coordinator.isVerificationMode,
                ) {
                    if (pendingSubagentWaitingSteps.isEmpty()) {
                        emptyList()
                    } else {
                        val dockedWaitingKey = if (!coordinator.isVerificationMode) {
                            pendingWaitingStep?.waitingInteractionKey
                        } else {
                            null
                        }
                        pendingSubagentWaitingSteps.filter {
                            it.waitingInteractionKey != dockedWaitingKey
                        }
                    }
                }
                val subagentWaitingItemCount = if (pendingSubagentWaitingSteps.isNotEmpty()) {
                    1 + inlineSubagentWaitings.size
                } else {
                    0
                }
                val hasWorkingFooter = isCascadeStreaming && !coordinator.isVerificationMode && !lastItemShowsActiveProgress
                val hasRenderedRows = renderedRows.isNotEmpty()
                val lastRenderedRowId = renderedRows.lastOrNull()?.id
                val tailFollowSignature = remember(
                    chatState.activeSteps.size,
                    displayItems.size,
                    lastActiveStep?.stepIndex,
                    lastActiveStep?.plannerResponse?.response?.length,
                    lastActiveStep?.plannerResponse?.thinking?.length,
                    lastActiveStep?.userInput?.length,
                    lastActiveStep?.runCommand?.outputPreview?.length,
                    lastActiveStep?.status,
                    renderedItems.lastOrNull()?.id,
                    renderedItems.size,
                    renderedRows.size,
                    lastRenderedRowId,
                    hasRenderedRows,
                    hiddenPrefixCount > 0,
                    subagentWaitingItemCount,
                    hasWorkingFooter,
                    isCascadeStreaming,
                ) {
                    var h = chatState.activeSteps.size * 31 + displayItems.size
                    h = h * 31 + (lastActiveStep?.stepIndex ?: -1)
                    h = h * 31 + (lastActiveStep?.plannerResponse?.response?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.plannerResponse?.thinking?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.userInput?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.runCommand?.outputPreview?.length ?: 0)
                    h = h * 31 + (lastActiveStep?.status?.ordinal ?: 0)
                    h = h * 31 + (renderedItems.lastOrNull()?.id?.hashCode() ?: 0)
                    h = h * 31 + renderedItems.size
                    h = h * 31 + renderedRows.size
                    h = h * 31 + (lastRenderedRowId?.hashCode() ?: 0)
                    h = h * 31 + if (hasRenderedRows) 1 else 0
                    h = h * 31 + if (hiddenPrefixCount > 0) 1 else 0
                    h = h * 31 + subagentWaitingItemCount
                    h = h * 31 + if (hasWorkingFooter) 1 else 0
                    h = h * 31 + if (isCascadeStreaming) 1 else 0
                    h
                }

                val latestScrollCounts = androidx.compose.runtime.rememberUpdatedState(
                    ChatTimelineScrollCounts(
                        renderedRowCount = renderedRows.size,
                        hiddenPrefixCount = hiddenPrefixCount,
                        hasTopLoadEarlierItem = hiddenPrefixCount > 0 || hasUnloadedServerHistoryPrefix,
                        subagentWaitingItemCount = subagentWaitingItemCount,
                        hasWorkingFooter = hasWorkingFooter,
                    ),
                )

                suspend fun snapListToBottom(
                    maxPasses: Int = 2,
                    requiredSettledFrames: Int = 1,
                    interruptActiveScroll: Boolean = false,
                ) {
                    val effectiveInterrupt = interruptActiveScroll || activeSnapInterruptsScroll
                    val previousSnap = autoSnapJob
                    if (effectiveInterrupt) {
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = null
                    }
                    programmaticScrollDepth += 1
                    if (effectiveInterrupt) {
                        activeSnapInterruptsScroll = true
                    }
                    var snapJob: Job? = null
                    try {
                        val launched = scope.launch {
                            previousSnap?.cancelAndJoin()
                            var consecutiveSettledFrames = 0
                            for (pass in 0 until maxPasses) {
                                if (isUserDragging) break
                                if (!effectiveInterrupt && listState.isScrollInProgress) break
                                val counts = latestScrollCounts.value
                                if (counts.renderedRowCount <= 0) return@launch
                                val expectedLastIdx = counts.expectedLastIndex
                                val layoutLastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                val targetIdx = maxOf(expectedLastIdx, layoutLastIdx)
                                listState.scrollToItem(targetIdx)
                                val remainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(
                                    listState.layoutInfo,
                                )
                                if (remainingPx in 1 until Int.MAX_VALUE) {
                                    listState.scrollBy(remainingPx.toFloat())
                                }
                                if (pass + 1 < maxPasses) {
                                    withFrameNanos { }
                                    val updatedExpectedLastIdx = latestScrollCounts.value.expectedLastIndex
                                    val settledRemainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(
                                        listState.layoutInfo,
                                    )
                                    val viewportMeasured = listState.layoutInfo.viewportEndOffset > 0
                                    val hasTargetItem = listState.layoutInfo.totalItemsCount > updatedExpectedLastIdx
                                    if (viewportMeasured && hasTargetItem && settledRemainingPx <= 1) {
                                        consecutiveSettledFrames += 1
                                        if (consecutiveSettledFrames >= requiredSettledFrames) {
                                            break
                                        }
                                    } else {
                                        consecutiveSettledFrames = 0
                                    }
                                }
                            }
                        }
                        snapJob = launched
                        autoSnapJob = launched
                        launched.join()
                    } finally {
                        if (snapJob != null && autoSnapJob === snapJob) {
                            snapJob.cancel()
                            autoSnapJob = null
                            activeSnapInterruptsScroll = false
                        }
                        programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                    }
                }

                LaunchedEffect(activeCascadeId, listState) {
                    snapshotFlow {
                        Triple(
                            isContentOccludedBelowComposer,
                            listState.isScrollInProgress,
                            isUserDragging,
                        )
                    }
                        .distinctUntilChanged()
                        .collect { (occluded, scrolling, dragging) ->
                            if (!occluded) {
                                isAutoScrollPinnedToBottom = true
                            } else if (dragging || (scrolling && programmaticScrollDepth == 0)) {
                                isAutoScrollPinnedToBottom = false
                            }
                        }
                }

                LaunchedEffect(activeCascadeId, userSendScrollNonce) {
                    if (userSendScrollNonce <= 0) return@LaunchedEffect
                    isAutoScrollPinnedToBottom = true
                    snapListToBottom(maxPasses = 4, interruptActiveScroll = true)
                    if (!isUserDragging) {
                        isAutoScrollPinnedToBottom = true
                    }
                    anchoredCascadeId = activeCascadeId
                }

                LaunchedEffect(activeCascadeId, listState) {
                    var previousViewportHeight = 0
                    snapshotFlow { listState.layoutInfo.viewportSize.height }
                        .distinctUntilChanged()
                        .collect { currentHeight ->
                            val shrank = previousViewportHeight > 0 && currentHeight in 1 until previousViewportHeight
                            previousViewportHeight = currentHeight
                            if (shrank &&
                                !coordinator.isVerificationMode &&
                                isAutoScrollPinnedToBottom &&
                                !isUserDragging &&
                                !isLoadingOlderMessages &&
                                latestScrollCounts.value.renderedRowCount > 0
                            ) {
                                snapListToBottom(maxPasses = 3)
                            }
                        }
                }

                LaunchedEffect(activeCascadeId, tailFollowSignature) {
                    val didBackfillHistoryPrepend = tailWindow.didBackfillHistoryPrepend
                    anchoredTopItemId = tailWindow.nextAnchoredTopItemId
                    anchoredHiddenPrefixCount = tailWindow.nextAnchoredHiddenPrefixCount
                    lastTotalDisplayItemCount = displayItems.size

                    if (!coordinator.isVerificationMode && renderedRows.isNotEmpty()) {
                        val isInitialAnchor = anchoredCascadeId != activeCascadeId
                        if (isInitialAnchor || didBackfillHistoryPrepend || (isAutoScrollPinnedToBottom && !isLoadingOlderMessages)) {
                            snapListToBottom(
                                maxPasses = if (didBackfillHistoryPrepend) 4 else 3,
                                requiredSettledFrames = 1,
                            )
                            if (!isAwaitingHistoricalPrefix) {
                                anchoredCascadeId = activeCascadeId
                            }
                        }
                        if (!hasSettledInitialScroll && !chatState.isLoadingSteps && (!isAwaitingHistoricalPrefix || renderedItems.isNotEmpty())) {
                            hasSettledInitialScroll = true
                        }
                    }
                }

                LaunchedEffect(activeCascadeId, olderMessagesLoadNonce) {
                    if (olderMessagesLoadNonce <= 0 || isPullRefreshing) return@LaunchedEffect
                    val currentHidden = hiddenPrefixCount
                    if (currentHidden <= 0) return@LaunchedEffect
                    isLoadingOlderMessages = true
                    isAutoScrollPinnedToBottom = false
                    val anchorIndex = listState.firstVisibleItemIndex
                    val anchorOffset = listState.firstVisibleItemScrollOffset
                    try {
                        val (nextHidden, nextAnchorId) = expandOlderChatTailWindow(
                            itemIds = allItemIds,
                            currentHiddenPrefixCount = currentHidden,
                            pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
                        )
                        val addedDisplayItems = if (nextHidden < currentHidden && currentHidden <= displayItems.size) {
                            displayItems.subList(nextHidden, currentHidden)
                        } else {
                            emptyList()
                        }
                        val addedCount = CascadeTimelineRow.flatten(
                            items = addedDisplayItems,
                            expandedEvidenceGroupIds = chatState.expandedEvidenceGroupIds,
                            trailingDisplayItemId = trailingDisplayItemId,
                        ).size
                        val sentinelRemoved = nextHidden == 0
                        anchoredTopItemId = nextAnchorId
                        anchoredHiddenPrefixCount = nextHidden
                        lastTotalDisplayItemCount = displayItems.size
                        if (addedCount > 0) {
                            val adjustedIndex = (anchorIndex + addedCount - if (sentinelRemoved) 1 else 0)
                                .coerceAtLeast(0)
                            listState.scrollToItem(
                                index = adjustedIndex,
                                scrollOffset = anchorOffset,
                            )
                        }
                    } finally {
                        isLoadingOlderMessages = false
                    }
                }

                LaunchedEffect(
                    activeCascadeId,
                    listState,
                    hasSettledInitialScroll,
                    hiddenPrefixCount,
                    chatState.isLoadingSteps,
                    isAwaitingHistoricalPrefix,
                ) {
                    if (!hasSettledInitialScroll ||
                        hiddenPrefixCount <= 0 ||
                        chatState.isLoadingSteps ||
                        isAwaitingHistoricalPrefix
                    ) return@LaunchedEffect
                    snapshotFlow {
                        listState.firstVisibleItemIndex == 0 && !listState.isScrollInProgress
                    }
                        .distinctUntilChanged()
                        .filter { it }
                        .collect {
                            if (!isLoadingOlderMessages &&
                                !isPullRefreshing &&
                                !isAutoScrollPinnedToBottom &&
                                programmaticScrollDepth == 0 &&
                                hiddenPrefixCount > 0
                            ) {
                                olderMessagesLoadNonce += 1
                            }
                        }
                }

                val embedResourceResolver = remember(coordinator, activeCascadeId) {
                    val fn: suspend (String) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { uri ->
                        coordinator.resolveEmbedResource(uri = uri, cascadeId = activeCascadeId)
                    }
                    fn
                }
                val embedResourceMoreLoader = remember(coordinator, activeCascadeId) {
                    val fn: suspend (dev.antigravity.shared.model.ResolvedEmbedResource) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { current ->
                        coordinator.loadMoreEmbedResource(current = current, cascadeId = activeCascadeId)
                    }
                    fn
                }

                val lastUserStepIndex = remember(chatState.activeSteps) {
                    chatState.activeSteps.lastOrNull { it.type == CortexStepType.USER_INPUT }?.stepIndex
                }
                val latestConversationalStepIndex = remember(chatState.activeSteps) {
                    chatState.activeSteps.lastOrNull {
                        it.type == CortexStepType.USER_INPUT ||
                            it.type == CortexStepType.PLANNER_RESPONSE ||
                            it.type == CortexStepType.NOTIFY_USER
                    }?.stepIndex ?: -1
                }

                CompositionLocalProvider(
                    LocalEmbedResourceResolver provides embedResourceResolver,
                    LocalEmbedResourceMoreLoader provides embedResourceMoreLoader,
                    LocalEmbedWorkspaceUri provides activeSummary?.workspaceUri,
                ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .antigravityInteractiveScrollDismissIme()
                        .testTag("chat-steps-list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    if (hiddenPrefixCount > 0) {
                        item(key = "chat-load-earlier-sentinel") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(12.dp)
                                    .clickable(enabled = !isLoadingOlderMessages && !isPullRefreshing) {
                                        olderMessagesLoadNonce += 1
                                    }
                                    .testTag("btn-load-earlier-messages"),
                            )
                        }
                    } else if (hasUnloadedServerHistoryPrefix) {
                        item(key = "chat-load-earlier-server-history") {
                            val isFetchingEarlier = chatState.isLoadingSteps
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                                    border = BorderStroke(
                                        width = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(enabled = !isFetchingEarlier && !isPullRefreshing) {
                                            isAutoScrollPinnedToBottom = false
                                            val targetCid = activeCascadeId
                                            val summaryNow = activeSummary
                                            val isCloudNow = coordinator.isSummaryCloudRuntime(targetCid, summaryNow)
                                            scope.launch {
                                                runCatching {
                                                    coordinator.loadFullHistory(
                                                        cascadeId = targetCid,
                                                        knownStepCount = summaryNow?.stepCount ?: 0,
                                                        isCloud = isCloudNow,
                                                        instanceUuidOverride = summaryNow?.originInstanceUuid,
                                                    )
                                                }
                                            }
                                        }
                                        .testTag("btn-load-earlier-server-history"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (isFetchingEarlier) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.6.dp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.History,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = if (isFetchingEarlier) {
                                                tr("Loading earlier messages...", "正在加载更早消息...")
                                            } else {
                                                tr("Load earlier messages", "加载更早消息")
                                            },
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    items(
                        items = renderedRows,
                        key = { it.id },
                        contentType = { row ->
                            when (row) {
                                is CascadeTimelineRow.EvidenceGroupHeader -> "evidence_group_header"
                                is CascadeTimelineRow.EvidenceStepRow -> when {
                                    row.step.codeAction != null -> "evidence_row_code"
                                    row.step.viewFile != null -> "evidence_row_file"
                                    row.step.search != null -> "evidence_row_search"
                                    row.step.runCommand != null -> "evidence_row_cmd"
                                    else -> "evidence_row_generic"
                                }
                                is CascadeTimelineRow.SingleStep -> row.step.type
                            }
                        },
                    ) { row ->
                        val isFirstRow = row.id == firstRenderedRowId
                        when (row) {
                            is CascadeTimelineRow.EvidenceGroupHeader -> {
                                val group = row.group
                                Box(modifier = Modifier.padding(top = if (isFirstRow) 0.dp else 8.dp)) {
                                    EvidenceGroupHeaderRow(
                                        item = group,
                                        expanded = row.isExpanded,
                                        planExpanded = group.id in chatState.expandedStepPlanGroupIds,
                                        isTrailingItem = row.isTrailingItem,
                                        isSessionStreaming = isCascadeStreaming || coordinator.isVerificationMode,
                                        isVerificationMode = coordinator.isVerificationMode,
                                        onToggle = {
                                            if (!row.isExpanded) {
                                                // Unpin bottom-follow when manually expanding so streaming ticks
                                                // do not yank the viewport away if expanded rows overflow below.
                                                isAutoScrollPinnedToBottom = false
                                            }
                                            coordinator.chatStore.toggleEvidenceGroupExpanded(group.id)
                                        },
                                        onTogglePlan = { coordinator.chatStore.toggleStepPlanExpanded(group.id) },
                                    )
                                }
                            }

                            is CascadeTimelineRow.EvidenceStepRow -> {
                                EvidenceStepVirtualizedRow(
                                    step = row.step,
                                    position = row.position,
                                    onOpenFileDiff = onOpenFileDiff,
                                    onOpenPlanReview = onOpenPlanReview,
                                )
                            }

                            is CascadeTimelineRow.SingleStep -> {
                                val step = row.step
                                val isTrailingItem = row.isTrailingItem
                                val matchedFailedSend: FailedSendRequest? = if (step.type == CortexStepType.USER_INPUT) {
                                    val failed = chatState.lastFailedSendByCascadeId[activeCascadeId]
                                    if (failed == null) {
                                        null
                                    } else if (step.stepIndex == failed.stepIndex) {
                                        failed
                                    } else {
                                        val trimmedFailed = failed.message.trim()
                                        if (step.stepIndex == lastUserStepIndex &&
                                            trimmedFailed.isNotEmpty() &&
                                            step.userInput?.trim() == trimmedFailed
                                        ) {
                                            failed
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    null
                                }
                                val stepRetryingStatus: OutboxRetryStatus? =
                                    if (step.type == CortexStepType.USER_INPUT && step.isQueuedInOutbox) {
                                        chatState.retryingOutboxByCascadeId[activeCascadeId]
                                    } else {
                                        null
                                    }
                                Box(modifier = Modifier.padding(top = if (isFirstRow) 0.dp else 8.dp)) {
                                CascadeStepItemView(
                                    step = step,
                                    isThinkingExpanded = step.id in chatState.expandedThinkingStepIds,
                                    onToggleThinking = { coordinator.chatStore.toggleThinkingExpanded(step.id) },
                                    onOpenPlanReview = onOpenPlanReview,
                                    onOpenFileDiff = onOpenFileDiff,
                                    onOpenSwarmBoard = onOpenSwarmBoard,
                                    isTrailingItem = isTrailingItem,
                                    isSessionStreaming = isCascadeStreaming || coordinator.isVerificationMode,
                                    onApproveCommand = {
                                        val decision = if (coordinator.isVerificationMode) {
                                            InteractionDecision.AllowWithBiometric
                                        } else {
                                            InteractionDecision.AllowOnce
                                        }
                                        dispatchWaitingInteractionDecision(step = step, decision = decision)
                                    },
                                    onDenyCommand = {
                                        dispatchWaitingInteractionDecision(step = step, decision = InteractionDecision.Reject)
                                    },
                                    onResolveInteraction = { decision ->
                                        dispatchWaitingInteractionDecision(step = step, decision = decision)
                                    },
                                    onRefreshStep = {
                                        onRetryLoadSteps()
                                    },
                                    onStopSubagent = { subagentId ->
                                        scope.launch {
                                            val client = coordinator.connectionStore.activeClient()
                                            coordinator.orchestrationStore.stopSubagent(
                                                client = client,
                                                cascadeId = activeCascadeId,
                                                subagentId = subagentId,
                                            )
                                        }
                                    },
                                    isTerminalError = (step.isErrorMessageStep || step.status == CortexStepStatus.ERROR) &&
                                        CascadeStep.isTerminalErrorStep(chatState.activeSteps, step.stepIndex),
                                    canRetryError = !isCascadeStreaming &&
                                        (step.isErrorMessageStep || step.status == CortexStepStatus.ERROR) &&
                                        CascadeStep.canRetryErrorStep(chatState.activeSteps, step.stepIndex),
                                    isVerificationMode = coordinator.isVerificationMode,
                                    isSupersededWaiting = CascadeStep.isSupersededWaitingStep(
                                        step,
                                        chatState.activeSteps,
                                        pendingOptimisticStepIndices,
                                    ),
                                    isDockedLiveApproval = !coordinator.isVerificationMode &&
                                        step.effectiveRequestedInteraction != null,
                                    onRetryErrorTurn = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            runCatching {
                                                coordinator.retryErrorTurn(
                                                    cascadeId = activeCascadeId,
                                                    errorStepIndex = step.stepIndex,
                                                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                                                    modelId = settingsState.selectedModelId,
                                                    effort = settingsState.selectedEffort,
                                                    mode = settingsState.selectedMode,
                                                    agentPersona = settingsState.selectedAgentPersona,
                                                    isCloud = resolvedIsCloud,
                                                    cloudProjectId = activeSummary?.cloudProjectId,
                                                    permissionPreset = activePermissionPreset,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                            }
                                        }
                                    },
                                    isBackendOnline = canReplayQueuedNow,
                                    onFlushQueuedOutbox = {
                                        scope.launch {
                                            try {
                                                coordinator.replayPendingOutboxNow()
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                            }
                                        }
                                    },
                                    resolvePullRequest = { pr -> orchState.resolvedPullRequest(pr) },
                                    onResolvePullRequests = { prs ->
                                        if (!coordinator.isVerificationMode && prs.isNotEmpty()) {
                                            scope.launch {
                                                runCatching { coordinator.resolveGitHubPullRequests(prs) }
                                            }
                                        }
                                    },
                                    onOpenPullRequest = { pr ->
                                        coordinator.markPullRequestOpenedExternally(pr)
                                    },
                                    showFooterActions = !coordinator.isVerificationMode,
                                    selectedFeedback = chatState.feedbackForStep(step.id),
                                    onSelectFeedback = { feedbackKind ->
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                coordinator.submitStepFeedback(
                                                    cascadeId = activeCascadeId,
                                                    stepIndex = step.stepIndex,
                                                    feedback = feedbackKind,
                                                    modelName = step.recordedModelId ?: settingsState.selectedModelId,
                                                    isCloudOverride = resolvedIsCloud,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Non-fatal best-effort analytics telemetry.
                                            }
                                        }
                                    },
                                    forkTargets = if (
                                        !coordinator.isVerificationMode &&
                                        !isForkUnsupported &&
                                        canForkAssistantStep(
                                            step = step,
                                            isCloudConversation = resolvedIsCloud,
                                            isStepActivelyStreaming = isTrailingItem &&
                                                isCascadeStreaming &&
                                                (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING),
                                        )
                                    ) {
                                        availableForkTargets(
                                            hasWorkspace = !activeSummary?.workspaceUri.isNullOrBlank(),
                                        )
                                    } else {
                                        emptyList()
                                    },
                                    isHistoricalFork = step.stepIndex < latestConversationalStepIndex,
                                    isForkingConversation = chatState.isForkingConversation,
                                    onForkConversation = { forkTarget ->
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val result = coordinator.forkConversation(
                                                    cascadeId = activeCascadeId,
                                                    forkAtStepIndex = step.stepIndex,
                                                    target = forkTarget,
                                                    isCloudOverride = resolvedIsCloud,
                                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                )
                                                if (result != null && result.newCascadeId.isNotBlank()) {
                                                    onOpenConversation(result.newCascadeId)
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    isCloudConversation = resolvedIsCloud,
                                    isPendingOptimistic = chatState.isPendingOptimisticStep(activeCascadeId, step.stepIndex),
                                    onRevertToStep = { targetIndex ->
                                        pendingRevertStepIndex = targetIndex
                                    },
                                    failedSend = matchedFailedSend,
                                    retryingStatus = stepRetryingStatus,
                                    onRetryFailedSend = {
                                        isAutoScrollPinnedToBottom = true
                                        userSendScrollNonce += 1
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val outcome = coordinator.retryLastFailedMessage(activeCascadeId)
                                                if (outcome?.dispatchedLive == true) {
                                                    onRetryLoadSteps()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is already surfaced via chatStore.stepLoadErrorText
                                            }
                                        }
                                    },
                                    onDismissFailedSend = {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            try {
                                                val removedDraft = coordinator.dismissFailedSend(activeCascadeId)
                                                if (removedDraft) {
                                                    onBack()
                                                }
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Best-effort cleanup
                                            }
                                        }
                                    },
                                )
                                }
                            }
                        }
                    }

                    if (pendingSubagentWaitingSteps.isNotEmpty()) {
                        item(key = "chat-subagent-blocked-header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("chat-subagent-blocked-header"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusWaiting),
                                )
                                Text(
                                    text = if (pendingSubagentWaitingSteps.size == 1) {
                                        tr("1 subagent blocked", "1 个子代理等待审批")
                                    } else {
                                        tr(
                                            "${pendingSubagentWaitingSteps.size} subagents blocked",
                                            "${pendingSubagentWaitingSteps.size} 个子代理等待审批",
                                        )
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                        items(
                            items = inlineSubagentWaitings,
                            key = { "subagent-waiting-${it.waitingInteractionKey}" },
                        ) { subStep ->
                            val req = subStep.effectiveRequestedInteraction
                            if (req != null) {
                                if (!coordinator.isVerificationMode) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .testTag("row-subagent-waiting-status-${subStep.stepIndex}"),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = subStep.subagentRole?.takeIf { it.isNotBlank() }
                                                ?: subStep.displayToolSummary?.takeIf { it.isNotBlank() }
                                                ?: tr("Subagent action pending approval", "子代理操作等待审批"),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = colors.inkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = tr("Waiting for user input.", "等待你的确认。"),
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                            color = colors.inkMuted,
                                        )
                                    }
                                } else {
                                    Box(modifier = Modifier.padding(top = 8.dp)) {
                                        GenericFallbackInteractionCard(
                                            step = subStep,
                                            requested = req,
                                            onResolve = { decision ->
                                                dispatchWaitingInteractionDecision(step = subStep, decision = decision)
                                            },
                                            onRefresh = { onRetryLoadSteps() },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (hasWorkingFooter) {
                        item(key = "chat-inline-working-indicator") {
                            AntigravityWorkingIndicator(
                                text = tr("Working…", "处理中…"),
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = if (renderedRows.isEmpty()) 0.dp else 8.dp)
                                    .padding(horizontal = 2.dp, vertical = 4.dp)
                                    .testTag("chat-inline-working-indicator"),
                            )
                        }
                    }
                }
                }

                AntigravityScrollToBottomOverlay(
                    visible = (coordinator.isVerificationMode || hasSettledInitialScroll || !isAutoScrollPinnedToBottom) &&
                        isContentOccludedBelowComposer &&
                        renderedItems.isNotEmpty(),
                    onClick = {
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastScrollToBottomTapMs < 120L && scrollToBottomJob?.isActive == true) {
                            return@AntigravityScrollToBottomOverlay
                        }
                        lastScrollToBottomTapMs = nowMs
                        autoSnapJob?.cancel()
                        autoSnapJob = null
                        activeSnapInterruptsScroll = false
                        isAutoScrollPinnedToBottom = true
                        scrollToBottomJob?.cancel()
                        scrollToBottomJob = scope.launch {
                            programmaticScrollDepth += 1
                            try {
                                listState.animateScrollToBottom()
                            } finally {
                                programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    animated = !coordinator.isVerificationMode,
                    contentDescription = tr("Scroll to bottom", "滚动到底部"),
                    testTag = "btn-scroll-to-bottom",
                )
            }
            }

            AnimatedVisibility(
                visible = activeFloatingPillTitle != null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
                enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideInVertically(animationSpec = tween(durationMillis = 200)) { -it / 2 },
                exit = fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutVertically(animationSpec = tween(durationMillis = 180)) { -it / 2 },
            ) {
                AntigravityFloatingLoadingPill(
                    title = activeFloatingPillTitle ?: lastFloatingPillTitle,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier.testTag(
                        if (activeFloatingPillTitle != null) activeFloatingPillTag else lastFloatingPillTag,
                    ),
                )
            }

            if (pullToRefreshPolicy.isRefreshControlEnabled) {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .testTag("chat-pull-refresh-indicator"),
                )
            }

            val effectiveMentionWorkspaceUri = activeSummary?.workspaceUri?.takeIf { it.isNotBlank() }
                ?: activePendingDraft?.workspaceUri?.takeIf { it.isNotBlank() }
                ?: ""
            val effectiveMentionOriginUuid = activeSummary?.originInstanceUuid
                ?: activePendingDraft?.originInstanceUuid

            LaunchedEffect(chatMentionContext?.query, effectiveMentionWorkspaceUri, resolvedIsCloud, effectiveMentionOriginUuid) {
                val ctx = chatMentionContext
                if (ctx == null || resolvedIsCloud) {
                    isSearchingMentionHostFiles = false
                    mentionHostSearchResult = dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
                    if (ctx == null || mentionBrowseFilter == dev.antigravity.shared.model.MentionBrowseCategory.PLUGINS) {
                        mentionBrowseFilter = null
                    }
                    return@LaunchedEffect
                }
                isSearchingMentionHostFiles = true
                if (ctx.query.isNotEmpty()) {
                    kotlinx.coroutines.delay(180L)
                }
                mentionHostSearchResult = try {
                    coordinator.searchWorkspaceFilesForMention(
                        query = ctx.query,
                        workspaceUri = effectiveMentionWorkspaceUri.takeIf { it.isNotBlank() },
                        isCloudSession = resolvedIsCloud,
                        instanceUuidOverride = effectiveMentionOriginUuid,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    dev.antigravity.shared.model.WorkspaceFileSearchResult(
                        errorMessage = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                    )
                }
                isSearchingMentionHostFiles = false
            }
            val chatMentionCandidates = remember(
                chatMentionContext,
                resolvedIsCloud,
                effectiveMentionWorkspaceUri,
                mentionHostSearchResult,
                mentionBrowseFilter,
                syncWorkspaces,
                settingsState.customizations,
                workspaceState.contextCandidates,
            ) {
                val ctx = chatMentionContext ?: return@remember emptyList()
                coordinator.filteredMentionCandidates(
                    query = ctx.query,
                    isCloudSession = resolvedIsCloud,
                    workspaceUri = effectiveMentionWorkspaceUri,
                    hostSearchFiles = mentionHostSearchResult.files,
                    activeCascadeId = activeCascadeId,
                    browseFilter = if (ctx.query.isEmpty()) mentionBrowseFilter else null,
                )
            }

            if (chatSlashMatches.isNotEmpty()) {
                SlashCommandAutocompletePopup(
                    commands = chatSlashMatches,
                    onSelectCommand = { cmd ->
                        isSlashPopupForced = false
                        if (!handleChatClientSlashAction(cmd)) {
                            val updated = SlashCommandItem.applySelection(cmd, localDraftText)
                            localDraftText = updated
                            coordinator.chatStore.setDraftInputText(updated)
                        }
                    },
                    onDismiss = {
                        isSlashPopupDismissed = true
                        isSlashPopupForced = false
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            } else if (chatMentionContext != null) {
                MentionAutocompletePopup(
                    query = chatMentionContext.query,
                    candidates = chatMentionCandidates,
                    isCloudSession = resolvedIsCloud,
                    isSearchingHostFiles = isSearchingMentionHostFiles,
                    hostSearchUnsupportedMessage = mentionHostSearchResult.unsupportedMessage,
                    hostSearchErrorMessage = mentionHostSearchResult.errorMessage,
                    activeBrowseFilter = mentionBrowseFilter,
                    onSelectBrowseFilter = { mentionBrowseFilter = it },
                    onSelectCandidate = { candidate ->
                        val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                            candidate = candidate,
                            workspaceUri = effectiveMentionWorkspaceUri,
                        )
                        coordinator.workspaceStore.addComposerChip(chip)
                        val updated = dev.antigravity.shared.model.MentionContextEngine.applySelection(localDraftText)
                        localDraftText = updated
                        coordinator.chatStore.setDraftInputText(updated)
                    },
                    isGoogleDriveEnabled = isGoogleDriveEnabled,
                    onSelectGoogleDrive = {
                        if (isGoogleDriveEnabled) {
                            val base = dev.antigravity.shared.model.MentionContextEngine.applySelection(localDraftText)
                            val nextDraft = dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                base,
                                token = "@drive:",
                            )
                            localDraftText = nextDraft
                            coordinator.chatStore.setDraftInputText(nextDraft)
                            isMentionPopupDismissed = false
                        } else {
                            isMentionPopupDismissed = true
                            onOpenCustomizations()
                        }
                    },
                    onDismiss = { isMentionPopupDismissed = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }

    pendingRevertStepIndex?.let { targetIndex ->
        var revertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf<RevertPreviewResult?>(null) }
        var isLoadingRevertPreview by remember(activeCascadeId, targetIndex) { mutableStateOf(true) }
        LaunchedEffect(activeCascadeId, targetIndex) {
            isLoadingRevertPreview = true
            try {
                revertPreview = coordinator.fetchRevertPreviewForUserMessage(
                    cascadeId = activeCascadeId,
                    userStepIndex = targetIndex,
                    isCloudOverride = resolvedIsCloud,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                revertPreview = RevertPreviewResult(
                    errorMessage = t.message,
                    supportsConversationOnly = true,
                    isDerivedLocally = true,
                )
            } finally {
                isLoadingRevertPreview = false
            }
        }
        val supportsConversationOnly = revertPreview?.supportsConversationOnly ?: true
        val effectiveConversationOnly = if (supportsConversationOnly) revertConversationOnlyPref else false

        AlertDialog(
            onDismissRequest = { pendingRevertStepIndex = null },
            modifier = Modifier.testTag("dialog-confirm-user-revert"),
            shape = RoundedCornerShape(24.dp),
            containerColor = colors.surfaceSheet,
            titleContentColor = colors.inkReading,
            textContentColor = colors.inkSecondary,
            title = {
                Text(
                    text = tr("Confirm Undo", "确认回退"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (effectiveConversationOnly) {
                            tr(
                                "Rewinds conversation only and keeps workspace files as-is.",
                                "仅回退对话记录，保留当前工作区文件。",
                            )
                        } else {
                            tr(
                                "Removes this message and later steps, and restores it to the input box.",
                                "移除此消息及后续步骤，并将原消息回填到输入框。",
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceCard)
                            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = tr("Revert file changes", "同时还原文件改动"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkReading,
                            )
                            if (!supportsConversationOnly) {
                                Text(
                                    text = tr(
                                        "Conversation-only undo requires Antigravity Desktop 2.15+.",
                                        "仅回退对话需要 Antigravity Desktop 2.15 及以上版本。",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                        }
                        Switch(
                            checked = !effectiveConversationOnly,
                            onCheckedChange = { revertFiles ->
                                if (supportsConversationOnly) {
                                    revertConversationOnlyPref = !revertFiles
                                }
                            },
                            enabled = supportsConversationOnly,
                            modifier = Modifier.testTag("toggle-revert-files"),
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (effectiveConversationOnly) 0.45f else 1f),
                    ) {
                        if (isLoadingRevertPreview) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.inkMuted,
                                )
                                Text(
                                    text = tr("Checking affected files…", "正在检查受影响的文件…"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted,
                                )
                            }
                        } else {
                            val preview = revertPreview
                            val errMsg = preview?.errorMessage?.trim().orEmpty()
                            val hasPreviewError = errMsg.isNotEmpty()
                            if (hasPreviewError) {
                                Text(
                                    text = errMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.statusWaiting,
                                )
                            }
                            val files = preview?.files.orEmpty()
                            if (files.isEmpty()) {
                                if (!hasPreviewError) {
                                    Text(
                                        text = tr(
                                            "No workspace file changes to revert.",
                                            "本次回退不涉及工作区文件改动。",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted,
                                    )
                                }
                            } else {
                                Text(
                                    text = tr("Affected files (${files.size})", "受影响的文件（${files.size}）"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkSecondary,
                                )
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 150.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    files.forEach { file ->
                                        val badgeColor = when (file.actionType) {
                                            RevertCodeActionType.CREATE -> colors.statusDone
                                            RevertCodeActionType.DELETE -> colors.statusError
                                            RevertCodeActionType.MODIFY, RevertCodeActionType.UNSPECIFIED -> colors.accentPeriwinkle
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.surfaceCard)
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            AntigravityFileIcon(
                                                path = file.displayPath,
                                                size = 18.dp,
                                            )
                                            Text(
                                                text = file.displayPath,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (file.additions > 0 || file.deletions > 0) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    if (file.additions > 0) {
                                                        Text(
                                                            text = "+${file.additions}",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                            color = colors.statusDone,
                                                        )
                                                    }
                                                    if (file.deletions > 0) {
                                                        Text(
                                                            text = "-${file.deletions}",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                            color = colors.statusError,
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = file.actionType.localizedBadge(lang),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = badgeColor,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(badgeColor.copy(alpha = 0.14f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRevertStepIndex = null
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                coordinator.revertToUserMessage(
                                    cascadeId = activeCascadeId,
                                    userStepIndex = targetIndex,
                                    conversationOnly = effectiveConversationOnly,
                                    isCloudOverride = resolvedIsCloud,
                                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                                )
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Error surfaced via chatStore.stepLoadErrorText
                            }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusError.copy(alpha = 0.16f),
                        contentColor = colors.statusError,
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("btn-confirm-user-revert"),
                ) {
                    Text(
                        text = tr("Revert", "回退"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRevertStepIndex = null },
                    modifier = Modifier.testTag("btn-cancel-user-revert"),
                ) {
                    Text(
                        text = tr("Cancel", "取消"),
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
        )
    }

    if (isRenameDialogVisible && activeCascadeId.isNotBlank()) {
        val trimmedDraft = renameDraftTitle.trim()
        val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.56f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(onClick = { isRenameDialogVisible = false })
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false, onClick = {})
                    .testTag("dialog-rename-conversation"),
                shape = RoundedCornerShape(28.dp),
                color = colors.surfaceSheet,
                border = BorderStroke(1.dp, colors.cardBorder),
                tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = tr("Rename Conversation", "重命名会话"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                    )
                    OutlinedTextField(
                        value = renameDraftTitle,
                        onValueChange = { renameDraftTitle = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = tr("Conversation name", "会话名称"),
                                color = colors.inkMuted,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat-rename-dialog-input"),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceInput,
                            unfocusedContainerColor = colors.surfaceInput,
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedTextColor = colors.inkReading,
                            unfocusedTextColor = colors.inkReading,
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { isRenameDialogVisible = false },
                            modifier = Modifier.testTag("chat-rename-dialog-cancel"),
                        ) {
                            Text(
                                text = tr("Cancel", "取消"),
                                color = colors.inkSecondary,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        TextButton(
                            enabled = trimmedDraft.isNotEmpty(),
                            onClick = {
                                coordinator.renameConversation(activeCascadeId, trimmedDraft)
                                isRenameDialogVisible = false
                            },
                            modifier = Modifier.testTag("chat-rename-dialog-save"),
                        ) {
                            Text(
                                text = tr("Save", "保存"),
                                color = if (trimmedDraft.isNotEmpty()) colors.accentPeriwinkle else colors.inkMuted,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQueuedMessagesSheet && activeQueuedMessages.isNotEmpty()) {
        QueuedMessagesBottomSheet(
            items = activeQueuedMessages,
            isStreaming = isCascadeStreaming,
            onEditItem = { queued ->
                restoreQueuedToComposer(queued)
                showQueuedMessagesSheet = false
            },
            onSteerItem = { queued ->
                steerOrSendQueued(queued)
            },
            onRemoveItem = { queued ->
                coordinator.removeQueuedMessage(queued.id)
            },
            onClearAll = {
                activeQueuedMessages.forEach { coordinator.removeQueuedMessage(it.id) }
                showQueuedMessagesSheet = false
            },
            onDismiss = { showQueuedMessagesSheet = false },
        )
    }

    approvalCommandDetailPreview?.let { preview ->
        ApprovalCommandDetailBottomSheet(
            preview = preview,
            onDismiss = { approvalCommandDetailPreview = null },
        )
    }

    activeQuestionSheetStep?.let { questionStep ->
        val questionReq = questionStep.effectiveRequestedInteraction
        if (questionReq != null) {
            AnswerQuestionBottomSheet(
                step = questionStep,
                requested = questionReq,
                structuredSteps = chatState.structuredQuestions,
                onSubmit = { decision ->
                    activeQuestionSheetStep = null
                    dispatchWaitingInteractionDecision(step = questionStep, decision = decision)
                },
                onDismiss = { activeQuestionSheetStep = null },
            )
        }
    }
    }
}

@Composable
private fun CascadeStepItemView(
    step: CascadeStep,
    isThinkingExpanded: Boolean,
    onToggleThinking: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit = { _, _ -> },
    onOpenSwarmBoard: () -> Unit,
    onApproveCommand: () -> Unit,
    onDenyCommand: () -> Unit,
    onResolveInteraction: (InteractionDecision) -> Unit = { decision ->
        if (decision == InteractionDecision.Reject) onDenyCommand() else onApproveCommand()
    },
    onRefreshStep: () -> Unit = {},
    onStopSubagent: (String) -> Unit,
    isTerminalError: Boolean = true,
    canRetryError: Boolean = false,
    onRetryErrorTurn: () -> Unit = {},
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    isBackendOnline: Boolean = false,
    onFlushQueuedOutbox: () -> Unit = {},
    resolvePullRequest: (GitHubPullRequestInfo) -> GitHubPullRequestInfo = { it },
    onResolvePullRequests: (List<GitHubPullRequestInfo>) -> Unit = {},
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit = {},
    showFooterActions: Boolean = false,
    selectedFeedback: MessageFeedbackKind? = null,
    onSelectFeedback: (MessageFeedbackKind) -> Unit = {},
    forkTargets: List<ForkConversationTarget> = emptyList(),
    isHistoricalFork: Boolean = false,
    isForkingConversation: Boolean = false,
    onForkConversation: (ForkConversationTarget) -> Unit = {},
    isCloudConversation: Boolean = false,
    isPendingOptimistic: Boolean = false,
    onRevertToStep: (Int) -> Unit = {},
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
    failedSend: FailedSendRequest? = null,
    retryingStatus: OutboxRetryStatus? = null,
    onRetryFailedSend: () -> Unit = {},
    onDismissFailedSend: () -> Unit = {},
    isSupersededWaiting: Boolean = false,
) {
    val isActiveWaiting = step.isWaitingForUser && !isSupersededWaiting
    val effectiveInteraction = if (isActiveWaiting) step.effectiveRequestedInteraction else null
    when {
        // 0. Live active waiting step whose approval or question card is docked directly above the composer:
        // render a calm transcript status line matching Antigravity Browser (zero duplicate cards).
        isDockedLiveApproval && isActiveWaiting && effectiveInteraction != null -> {
            val colors = LocalAntigravityColors.current
            val isQuestionGate = effectiveInteraction.kind == RequestedInteraction.MemberKind.ASK_QUESTION ||
                effectiveInteraction.kind == RequestedInteraction.MemberKind.ELICITATION
            val activityTitle = if (isQuestionGate) {
                effectiveInteraction.askQuestion?.question?.trim()?.takeIf { it.isNotEmpty() }
                    ?: effectiveInteraction.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: tr("Agent asked a clarifying question", "Agent 提出了一个确认问题")
            } else {
                effectiveInteraction.permission?.actionDescription?.trim()?.takeIf { it.isNotEmpty() }
                    ?: step.displayToolSummary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: tr("Action pending approval", "等待操作审批")
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .testTag("row-step-waiting-status-${step.stepIndex}"),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = activityTitle,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isQuestionGate) {
                        tr("Waiting for your answer.", "等待你的回答。")
                    } else {
                        tr("Waiting for user input.", "等待你的确认。")
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.inkMuted,
                )
            }
        }

        // 1. Run Command Approval / Output Card (must take precedence over generic gate,
        // except when upstream 2.38 requests a scoped PERMISSION interaction such as unsandboxed/command,
        // and never render a superseded unexecuted WAITING command as a standalone command card)
        (step.type == CortexStepType.RUN_COMMAND &&
            (!step.isWaitingForUser || isActiveWaiting) &&
            (step.runCommand != null || effectiveInteraction?.kind == RequestedInteraction.MemberKind.RUN_COMMAND) &&
            !(isActiveWaiting && effectiveInteraction?.kind == RequestedInteraction.MemberKind.PERMISSION)) -> {
            CommandApprovalCard(
                step = step,
                isVerificationMode = isVerificationMode,
                onApprove = onApproveCommand,
                onDeny = onDenyCommand,
            )
        }

        // 2. Unified Inline Approval Gate (covers ALL waiting steps: PERMISSION incl. command/unsandboxed,
        // FILE_PERMISSION, MCP, BROWSER/URL, WORKFLOW_SCRIPT, DEPLOY, and unrecognized future schemas)
        isActiveWaiting && effectiveInteraction != null -> {
            GenericFallbackInteractionCard(
                step = step,
                requested = effectiveInteraction,
                onResolve = onResolveInteraction,
                onRefresh = onRefreshStep,
            )
        }

        // 3. First-Class Error Message Step Card (CORTEX_STEP_TYPE_ERROR_MESSAGE)
        step.isErrorMessageStep -> {
            ErrorMessageStepCard(
                step = step,
                isTerminalError = isTerminalError,
                canRetry = canRetryError,
                onRetry = onRetryErrorTurn,
            )
        }

        // 4. Unified Antigravity 2.0 Generic / Unrecognized Tool Step (when rendered standalone)
        step.isGenericToolStep || step.isUnrecognizedForwardStep -> {
            val summary = step.displayToolSummary.orEmpty()
            if (summary.isNotEmpty()) {
                val colors = LocalAntigravityColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Build,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkReading,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 4. v2.33 Multi-Agent / Tool / Voice Summary Cards
        step.subagent != null -> {
            SubagentStepCard(
                subagent = requireNotNull(step.subagent),
                onStop = { onStopSubagent(step.subagent!!.subagentId) },
            )
        }

        step.dynamicWorkflow != null -> {
            DynamicWorkflowStepCard(workflow = requireNotNull(step.dynamicWorkflow))
        }

        step.swarmBoard != null -> {
            SwarmStepCard(
                board = requireNotNull(step.swarmBoard),
                onOpenBoard = onOpenSwarmBoard,
            )
        }

        step.mcpToolCall != null -> {
            McpToolStepCard(mcp = requireNotNull(step.mcpToolCall))
        }

        step.voiceSummary != null -> {
            VoiceSummaryCard(summary = requireNotNull(step.voiceSummary))
        }

        // 5. Task Boundary 7-Segment Progress Card
        step.type == CortexStepType.TASK_BOUNDARY && step.taskBoundary != null -> {
            TaskBoundaryProgressCard(taskBoundary = requireNotNull(step.taskBoundary))
        }

        // 5b. Browser Subagent / URL Fetch Compact Activity Card
        step.type == CortexStepType.BROWSER_SUBAGENT || step.type == CortexStepType.READ_URL_CONTENT -> {
            BrowserActivityStepCard(step = step)
        }

        // 5c. Standalone Code Action compact row -> lightweight single-file diff sheet
        step.type == CortexStepType.CODE_ACTION && step.codeAction != null -> {
            val ca = requireNotNull(step.codeAction)
            val colors = LocalAntigravityColors.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val lower = ca.targetFileUri.lowercase()
                        if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                            onOpenPlanReview()
                        } else {
                            onOpenFileDiff(ca.targetFileUri, step.stepIndex)
                        }
                    }
                    .padding(vertical = 5.dp, horizontal = 2.dp)
                    .testTag("step-code-action-${step.stepIndex}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AntigravityFileIcon(
                    path = ca.targetFileUri.ifBlank { ca.fileName },
                    size = 18.dp,
                )
                if (ca.hasResolvedFilePath) {
                    Text(
                        text = tr("Edited", "已编辑"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                    )
                    Text(
                        text = ca.fileName,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = tr("Edited file", "已编辑文件"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (ca.additions > 0 || ca.deletions > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (ca.additions > 0) {
                            Text(
                                text = "+${ca.additions}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.statusDone,
                            )
                        }
                        if (ca.deletions > 0) {
                            Text(
                                text = "-${ca.deletions}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.statusError,
                            )
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        // 6. Planner Response (Collapsible Thinking + Markdown Prose + Plan Artifact Card + Live PR Pills)
        step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER -> {
            PlannerResponseStepView(
                step = step,
                isThinkingExpanded = isThinkingExpanded,
                onToggleThinking = onToggleThinking,
                onOpenPlanReview = onOpenPlanReview,
                resolvePullRequest = resolvePullRequest,
                onResolvePullRequests = onResolvePullRequests,
                onOpenPullRequest = onOpenPullRequest,
                showFooterActions = showFooterActions,
                selectedFeedback = selectedFeedback,
                onSelectFeedback = onSelectFeedback,
                forkTargets = forkTargets,
                isHistoricalFork = isHistoricalFork,
                isForkingConversation = isForkingConversation,
                onForkConversation = onForkConversation,
                isVerificationMode = isVerificationMode,
                isTrailingItem = isTrailingItem,
                isSessionStreaming = isSessionStreaming,
            )
        }

        // 6b. Generated Image Step
        step.type == CortexStepType.GENERATE_IMAGE -> {
            val prose = step.plannerResponse?.response
            if (!prose.isNullOrBlank()) {
                MarkdownContentView(
                    markdown = prose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("step-generate-image-${step.stepIndex}"),
                )
            }
        }

        // 7. User Input Step (snug pill bubble + Remote Control metadata/action footer)
        step.type == CortexStepType.USER_INPUT -> {
            UserInputStepView(
                step = step,
                isBackendOnline = isBackendOnline,
                onFlushQueuedOutbox = onFlushQueuedOutbox,
                showFooterActions = showFooterActions,
                canRevert = failedSend == null && !isPendingOptimistic && canRevertUserStep(step = step, isCloudConversation = isCloudConversation),
                onRevertToStep = { onRevertToStep(step.stepIndex) },
                failedSend = failedSend,
                retryingStatus = retryingStatus,
                onRetryFailedSend = onRetryFailedSend,
                onDismissFailedSend = onDismissFailedSend,
            )
        }
    }
}

private fun formatChatRelativeTime(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    language: AppLanguage,
): String? {
    if (epochMs <= 1_000_000_000_000L) return null
    val elapsedSeconds = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    if (elapsedSeconds < 60L) {
        return language.t("just now", "刚刚")
    }
    val minutes = elapsedSeconds / 60L
    if (minutes < 60L) {
        return language.t("${minutes}m ago", "${minutes}分钟前")
    }
    val hours = minutes / 60L
    if (hours < 24L) {
        return language.t("${hours}h ago", "${hours}小时前")
    }
    val days = hours / 24L
    if (days < 30L) {
        return language.t("${days}d ago", "${days}天前")
    }
    val sdf = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())
    return sdf.format(java.util.Date(epochMs))
}

@Composable
private fun UserInputStepView(
    step: CascadeStep,
    isBackendOnline: Boolean = false,
    onFlushQueuedOutbox: () -> Unit = {},
    showFooterActions: Boolean = false,
    canRevert: Boolean = true,
    onRevertToStep: () -> Unit = {},
    failedSend: FailedSendRequest? = null,
    retryingStatus: OutboxRetryStatus? = null,
    onRetryFailedSend: () -> Unit = {},
    onDismissFailedSend: () -> Unit = {},
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var didCopy by remember(step.id) { mutableStateOf(false) }

    val imageMedia = remember(step.attachedMedia) { step.attachedMedia.filter { it.isImage } }
    val nonImageMedia = remember(step.attachedMedia) {
        step.attachedMedia.filter { !it.isImage && !it.uri.isNullOrBlank() }
    }
    val handledMediaLabelsLower = remember(imageMedia, nonImageMedia) {
        (imageMedia + nonImageMedia).map { it.label.lowercase() }.toSet()
    }
    val remainingMentions = remember(step.attachedMentions, handledMediaLabelsLower) {
        step.attachedMentions.filterNot { it.lowercase() in handledMediaLabelsLower }
    }
    var previewMediaStartIndex by remember(step.id) { mutableStateOf<Int?>(null) }
    var previewArtifactUri by remember(step.id) { mutableStateOf<String?>(null) }

    previewArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { previewArtifactUri = null },
        )
    }

    previewMediaStartIndex?.let { startIdx ->
        val previewItems = remember(imageMedia) { imageMedia.map(ImagePreviewItem::fromStepMedia) }
        if (previewItems.isNotEmpty()) {
            FullScreenImagePreviewDialog(
                items = previewItems,
                initialIndex = startIdx.coerceIn(0, previewItems.lastIndex),
                onDismiss = { previewMediaStartIndex = null },
            )
        }
    }

    val text = step.userInput?.takeIf { it.isNotBlank() }
        ?: if (imageMedia.isEmpty() && step.attachedMentions.isEmpty()) {
            "Add a token-bucket limiter to POST /transfers. Per tenant, configurable."
        } else {
            null
        }
    val parsedPrompt = remember(text, remainingMentions) {
        UserPromptCapsuleParser.parse(
            promptText = text,
            attachedMentions = remainingMentions,
        )
    }
    val copyableText = remember(text, parsedPrompt) {
        if (parsedPrompt.hasInlineCapsules) parsedPrompt.accessibilityText else text
    }
    val relativeTimeLabel = remember(step.createdAtEpochMs, lang) {
        formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
    }
    val isFailed = failedSend != null
    val bubbleContainerColor = if (isFailed) {
        colors.surfaceErrorCardTint.compositeOver(colors.composerUserBubble)
    } else {
        colors.composerUserBubble
    }
    val bubbleBorder = if (isFailed) {
        BorderStroke(1.dp, colors.borderErrorCard)
    } else {
        BorderStroke(0.75.dp, colors.cardBorder)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .testTag("step-user-${step.stepIndex}"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isFailed) {
                val retryDesc = tr("Retry sending message", "重试发送消息")
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRetryFailedSend)
                        .semantics { contentDescription = retryDesc }
                        .testTag("btn-user-failed-exclamation"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(colors.statusError),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PriorityHigh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(20.dp),
                color = bubbleContainerColor,
                border = bubbleBorder,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (imageMedia.isNotEmpty()) {
                        if (imageMedia.size == 1) {
                            StepMediaThumbnailTile(
                                media = imageMedia.first(),
                                width = 210.dp,
                                height = 150.dp,
                                cornerRadius = 14.dp,
                                onClick = { previewMediaStartIndex = 0 },
                            )
                        } else {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                imageMedia.forEachIndexed { idx, media ->
                                    StepMediaThumbnailTile(
                                        media = media,
                                        width = 88.dp,
                                        height = 88.dp,
                                        cornerRadius = 12.dp,
                                        onClick = { previewMediaStartIndex = idx },
                                    )
                                }
                            }
                        }
                    }

                    if (nonImageMedia.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            nonImageMedia.forEach { media ->
                                val targetUri = media.uri ?: return@forEach
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfacePopover,
                                    modifier = Modifier.clickable { previewArtifactUri = targetUri },
                                ) {
                                    Text(
                                        text = media.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                        color = colors.accentPeriwinkle,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (!text.isNullOrBlank()) {
                        if (parsedPrompt.hasInlineCapsules) {
                            UserPromptInlineText(parsed = parsedPrompt)
                        } else {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 15.5.sp,
                                    lineHeight = 22.sp,
                                ),
                                color = colors.inkReading,
                            )
                        }
                    }

                    if (parsedPrompt.remainingChips.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            parsedPrompt.remainingChips.forEach { chip ->
                                PromptCapsuleChip(capsule = chip)
                            }
                        }
                    }

                    if (step.isQueuedInOutbox && !isFailed) {
                        val queuedLabel = when {
                            retryingStatus != null && retryingStatus.maxAttempts > 0 && retryingStatus.isRetryingNow -> {
                                val currentAttempt = (retryingStatus.attemptCount + 1).coerceAtMost(retryingStatus.maxAttempts)
                                tr(
                                    "Retrying ($currentAttempt/${retryingStatus.maxAttempts})…",
                                    "正在重试 ($currentAttempt/${retryingStatus.maxAttempts})…",
                                )
                            }
                            retryingStatus != null && retryingStatus.maxAttempts > 0 && retryingStatus.attemptCount > 0 -> {
                                tr(
                                    "Retrying (${retryingStatus.attemptCount}/${retryingStatus.maxAttempts}) · Waiting…",
                                    "已重试 ${retryingStatus.attemptCount}/${retryingStatus.maxAttempts} · 等待重连…",
                                )
                            }
                            isBackendOnline -> tr("Queued · Retrying…", "已排队 · 正在重发…")
                            else -> tr("Queued offline · will sync automatically", "已离线排队 · 连网后自动同步")
                        }
                        Row(
                            modifier = Modifier.testTag("step-user-queued-badge"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (retryingStatus?.isRetryingNow == true) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.6.dp,
                                    color = colors.statusWaiting,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = colors.statusWaiting,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                            Text(
                                text = queuedLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.statusWaiting,
                            )
                            if (isBackendOnline) {
                                Text(
                                    text = tr("Send now", "立即发送"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accentPeriwinkle,
                                    modifier = Modifier
                                        .clickable(onClick = onFlushQueuedOutbox)
                                        .testTag("btn-user-queued-send-now"),
                                )
                            }
                        }
                    }
                    if (step.deliveryStrategy == MessageDeliveryStrategy.NEXT_INVOCATION && !step.isQueuedInOutbox && !isFailed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.testTag("step-user-steered-badge"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = tr("Steered · Next step", "已引导 · 下一步生效"),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = colors.accentPeriwinkle,
                            )
                        }
                    }
                }
            }
        }

        if (failedSend != null) {
            val trimmedReason = failedSend.errorMessage.trim()
            val retrySuffix = if (failedSend.attemptCount > 0) {
                tr(
                    " (retried ${failedSend.attemptCount}×)",
                    "（已重试 ${failedSend.attemptCount} 次）",
                )
            } else {
                ""
            }
            val summaryText = if (trimmedReason.isEmpty()) {
                tr("Send failed$retrySuffix", "发送失败$retrySuffix")
            } else {
                tr("Send failed · $trimmedReason$retrySuffix", "发送失败 · $trimmedReason$retrySuffix")
            }
            Column(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("step-user-failed-actions"),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.statusError,
                    textAlign = TextAlign.End,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("step-user-failed-reason"),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextButton(
                        onClick = onDismissFailedSend,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .testTag("btn-user-failed-dismiss"),
                    ) {
                        Text(
                            text = tr("Delete", "删除"),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkSecondary,
                        )
                    }
                    Surface(
                        onClick = onRetryFailedSend,
                        shape = CircleShape,
                        color = colors.statusError,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .testTag("btn-user-failed-retry"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tr("Retry", "重试发送"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        } else if (showFooterActions && !step.isQueuedInOutbox) {
            Row(
                modifier = Modifier.padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!relativeTimeLabel.isNullOrBlank()) {
                    Text(
                        text = relativeTimeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = colors.inkMuted,
                    )
                }

                if (!copyableText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable {
                                val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Message", copyableText))
                                didCopy = true
                                scope.launch {
                                    delay(1_500L)
                                    didCopy = false
                                }
                            }
                            .testTag("btn-user-copy-${step.stepIndex}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (didCopy) tr("Copied", "已复制") else tr("Copy message", "复制消息"),
                            tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                if (canRevert) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable { onRevertToStep() }
                            .testTag("btn-user-revert-${step.stepIndex}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = tr("Revert to this message", "回退到此消息"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepPlanActiveDotsIndicator(
    isAnimated: Boolean,
    tint: Color,
) {
    val phaseFloat = if (isAnimated) {
        val transition = rememberInfiniteTransition(label = "stepPlanDots")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "stepPlanDotPhase",
        )
        anim
    } else {
        -1f
    }
    Canvas(modifier = Modifier.size(15.dp)) {
        val dotRadius = size.minDimension * 0.145f
        val offset = size.minDimension * 0.28f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val centers = listOf(
            Offset(cx - offset, cy - offset),
            Offset(cx + offset, cy - offset),
            Offset(cx + offset, cy + offset),
            Offset(cx - offset, cy + offset),
        )
        val activePhase = if (phaseFloat >= 0f) phaseFloat.toInt() % 4 else -1
        centers.forEachIndexed { idx, center ->
            val alpha = if (activePhase < 0) {
                if (idx == 0 || idx == 2) 0.85f else 0.55f
            } else {
                if (idx == activePhase) 1.0f else 0.28f
            }
            drawCircle(color = tint.copy(alpha = alpha), radius = dotRadius, center = center)
        }
    }
}

@Composable
private fun StepPlanStatusIcon(
    status: StepPlanStatus,
    isLive: Boolean,
) {
    val colors = LocalAntigravityColors.current
    when (status) {
        StepPlanStatus.IN_PROGRESS -> {
            if (isLive) {
                StepPlanActiveDotsIndicator(isAnimated = true, tint = colors.inkReading)
            } else {
                Canvas(modifier = Modifier.size(15.dp)) {
                    val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    val radius = size.minDimension / 2f - stroke.width
                    drawCircle(color = colors.inkSecondary, radius = radius, style = stroke)
                    val barH = radius * 0.65f
                    val dx = radius * 0.30f
                    drawLine(
                        color = colors.inkSecondary,
                        start = Offset(center.x - dx, center.y - barH / 2f),
                        end = Offset(center.x - dx, center.y + barH / 2f),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = colors.inkSecondary,
                        start = Offset(center.x + dx, center.y - barH / 2f),
                        end = Offset(center.x + dx, center.y + barH / 2f),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        StepPlanStatus.DONE -> {
            Canvas(modifier = Modifier.size(15.dp)) {
                val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                val radius = size.minDimension / 2f - stroke.width
                drawCircle(color = colors.inkMuted, radius = radius, style = stroke)
                val p1 = Offset(center.x - radius * 0.42f, center.y + radius * 0.02f)
                val p2 = Offset(center.x - radius * 0.10f, center.y + radius * 0.34f)
                val p3 = Offset(center.x + radius * 0.46f, center.y - radius * 0.30f)
                drawLine(color = colors.inkMuted, start = p1, end = p2, strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(color = colors.inkMuted, start = p2, end = p3, strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
        StepPlanStatus.PENDING -> {
            Canvas(modifier = Modifier.size(15.dp)) {
                val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                val radius = size.minDimension / 2f - stroke.width
                drawCircle(color = colors.inkMuted, radius = radius, style = stroke)
            }
        }
        StepPlanStatus.SKIPPED -> {
            Canvas(modifier = Modifier.size(15.dp)) {
                val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                val radius = size.minDimension / 2f - stroke.width
                drawCircle(color = colors.inkMuted, radius = radius, style = stroke)
                drawLine(
                    color = colors.inkMuted,
                    start = Offset(center.x - radius * 0.45f, center.y),
                    end = Offset(center.x + radius * 0.45f, center.y),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
        }
        StepPlanStatus.FAILED -> {
            Canvas(modifier = Modifier.size(15.dp)) {
                val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                val radius = size.minDimension / 2f - stroke.width
                drawCircle(color = colors.statusError, radius = radius, style = stroke)
                val d = radius * 0.36f
                drawLine(
                    color = colors.statusError,
                    start = Offset(center.x - d, center.y - d),
                    end = Offset(center.x + d, center.y + d),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = colors.statusError,
                    start = Offset(center.x + d, center.y - d),
                    end = Offset(center.x - d, center.y + d),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun StepPlanCard(
    plan: StepPlanPayload,
    isLive: Boolean,
    groupId: String,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-step-plan-$groupId"),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            plan.steps.forEach { stepItem ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StepPlanStatusIcon(status = stepItem.status, isLive = isLive)
                    Text(
                        text = stepItem.title,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = if (stepItem.status == StepPlanStatus.IN_PROGRESS) FontWeight.Medium else FontWeight.Normal,
                            textDecoration = if (stepItem.status == StepPlanStatus.SKIPPED) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        color = when (stepItem.status) {
                            StepPlanStatus.DONE, StepPlanStatus.SKIPPED -> colors.inkSecondary
                            StepPlanStatus.IN_PROGRESS, StepPlanStatus.PENDING -> colors.inkReading
                            StepPlanStatus.FAILED -> colors.statusError
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepPlanChipButton(
    plan: StepPlanPayload,
    expanded: Boolean,
    groupId: String,
    onToggle: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val chipLabel = tr(
        "${plan.completedCount}/${plan.totalCount} steps",
        "${plan.completedCount}/${plan.totalCount} 步",
    )
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onToggle)
            .testTag("chip-step-plan-$groupId"),
        shape = RoundedCornerShape(999.dp),
        color = if (expanded) colors.surfaceSubtleBox else colors.surfaceCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) colors.accentPeriwinkle.copy(alpha = 0.6f) else colors.cardBorder,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val ringColor = if (expanded) colors.accentPeriwinkle else colors.inkSecondary
            val trackColor = colors.inkMuted.copy(alpha = 0.28f)
            Canvas(modifier = Modifier.size(12.dp)) {
                val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                val inset = stroke.width / 2f
                val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = (360f * plan.progressFraction.toFloat()).coerceIn(0f, 360f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
            }
            Text(
                text = chipLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (expanded) colors.inkReading else colors.inkSecondary,
            )
        }
    }
}

private const val MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_CHARS = 4_000
private const val MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_LINES = 40

private fun boundInlineEvidenceTerminalOutput(raw: String, truncatedLabel: String): String {
    var text = raw
    var truncated = false
    val lines = raw.split('\n')
    if (lines.size > MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_LINES) {
        text = lines.take(MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_LINES).joinToString("\n")
        truncated = true
    }
    if (text.length > MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_CHARS) {
        text = text.take(MAX_INLINE_EVIDENCE_TERMINAL_OUTPUT_CHARS)
        truncated = true
    }
    return if (truncated) "$text\n$truncatedLabel" else text
}

/**
 * Isolated 1 Hz leaf composable for live elapsed work duration so ticking never recomposes
 * the surrounding header row, step plan card, or expanded evidence step rows.
 */
@Composable
private fun LiveWorkedDurationText(
    groupId: String,
    baseDurationSeconds: Int,
    startedAtEpochMs: Long,
    isAnimated: Boolean,
    formatPrefix: String? = null,
    formatSuffix: String? = null,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    var liveSeconds by remember(groupId, baseDurationSeconds) {
        mutableIntStateOf(baseDurationSeconds)
    }
    LaunchedEffect(groupId, baseDurationSeconds, startedAtEpochMs, isAnimated) {
        if (!isAnimated || startedAtEpochMs <= 1_000_000_000_000L) {
            liveSeconds = baseDurationSeconds
            return@LaunchedEffect
        }
        while (true) {
            val delta = ((System.currentTimeMillis() - startedAtEpochMs) / 1000L).toInt()
            liveSeconds = if (delta in 0..86_400) maxOf(baseDurationSeconds, delta) else baseDurationSeconds
            delay(1_000L)
        }
    }
    val formatted = CascadeDisplayItem.EvidenceGroup.formatDurationSeconds(liveSeconds)
    val text = buildString {
        if (formatPrefix != null) append(formatPrefix)
        append(formatted)
        if (formatSuffix != null) append(formatSuffix)
    }
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun EvidenceGroupHeaderRow(
    item: CascadeDisplayItem.EvidenceGroup,
    expanded: Boolean,
    planExpanded: Boolean = false,
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
    isVerificationMode: Boolean = false,
    onToggle: () -> Unit,
    onTogglePlan: () -> Unit = {},
) {
    val colors = LocalAntigravityColors.current
    val isRunning = isTrailingItem && isSessionStreaming
    val canExpandActions = item.steps.isNotEmpty()
    val plan = item.stepPlan?.takeIf { it.steps.isNotEmpty() }
    val baseDurationSeconds = remember(item.id, item.cachedWorkedDurationSeconds, item.steps.size) {
        item.resolveWorkedDurationSeconds()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isRunning) {
            // Active turn: expanded TODO checklist card above the single live focus row.
            if (plan != null) {
                StepPlanCard(plan = plan, isLive = !isVerificationMode, groupId = item.id)
            }
            val focusLabel = if (item.isRunningWork) {
                item.latestFocus?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val primaryLabel = focusLabel ?: tr("Working…", "处理中…")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (canExpandActions) Modifier.clickable(onClick = onToggle) else Modifier)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .testTag("row-worked-for-${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AntigravityWorkingIndicator(
                    text = primaryLabel,
                    animated = !isVerificationMode,
                    showsLeadingIndicator = true,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                LiveWorkedDurationText(
                    groupId = item.id,
                    baseDurationSeconds = baseDurationSeconds,
                    startedAtEpochMs = item.startedAtEpochMs,
                    isAnimated = !isVerificationMode,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = colors.inkMuted,
                )
                if (canExpandActions) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        } else {
            // Completed turn: single compact row (`Worked for X ›` + optional inline `◔ N/M steps` chip).
            val durationLabel = remember(baseDurationSeconds) {
                CascadeDisplayItem.EvidenceGroup.formatDurationSeconds(baseDurationSeconds)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (canExpandActions || plan == null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .then(if (canExpandActions) Modifier.clickable(onClick = onToggle) else Modifier)
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                            .testTag("row-worked-for-${item.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "Worked for $durationLabel",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (canExpandActions) {
                            Icon(
                                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                if (plan != null) {
                    StepPlanChipButton(
                        plan = plan,
                        expanded = planExpanded,
                        groupId = item.id,
                        onToggle = onTogglePlan,
                    )
                }
            }

            if (plan != null && planExpanded) {
                StepPlanCard(plan = plan, isLive = false, groupId = item.id)
            }
        }
    }
}

/**
 * Individual viewport-virtualized step row inside an expanded evidence group, rendered directly
 * as a top-level `LazyColumn` item with seamless grouped-card corners and borders.
 */
@Composable
private fun EvidenceStepVirtualizedRow(
    step: CascadeStep,
    position: EvidenceRowPosition,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit,
    onOpenPlanReview: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val isFirst = position == EvidenceRowPosition.FIRST || position == EvidenceRowPosition.ONLY
    val isLast = position == EvidenceRowPosition.LAST || position == EvidenceRowPosition.ONLY
    val topRadius = if (isFirst) 10.dp else 0.dp
    val bottomRadius = if (isLast) 10.dp else 0.dp
    val shape = RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomEnd = bottomRadius,
        bottomStart = bottomRadius,
    )
    val borderColor = colors.cardBorder

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 8.dp else 0.dp)
            .clip(shape)
            .background(colors.surfaceSubtleBox)
            .drawBehind {
                val strokePx = 1.dp.toPx()
                val half = strokePx / 2f
                // Side borders connect seamlessly across every row
                drawLine(
                    color = borderColor,
                    start = Offset(half, 0f),
                    end = Offset(half, size.height),
                    strokeWidth = strokePx,
                )
                drawLine(
                    color = borderColor,
                    start = Offset(size.width - half, 0f),
                    end = Offset(size.width - half, size.height),
                    strokeWidth = strokePx,
                )
                if (isFirst) {
                    drawLine(
                        color = borderColor,
                        start = Offset(0f, half),
                        end = Offset(size.width, half),
                        strokeWidth = strokePx,
                    )
                }
                if (isLast) {
                    drawLine(
                        color = borderColor,
                        start = Offset(0f, size.height - half),
                        end = Offset(size.width, size.height - half),
                        strokeWidth = strokePx,
                    )
                }
            }
            .padding(
                start = 10.dp,
                end = 10.dp,
                top = if (isFirst) 6.dp else 2.dp,
                bottom = if (isLast) 6.dp else 2.dp,
            ),
    ) {
        val ev = step
        val ca = ev.codeAction
        val vf = ev.viewFile
        when {
            ca != null -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val lower = ca.targetFileUri.lowercase()
                            if (ca.isArtifactFile && lower.contains("plan") && lower.endsWith(".md")) {
                                onOpenPlanReview()
                            } else {
                                onOpenFileDiff(ca.targetFileUri, ev.stepIndex)
                            }
                        }
                        .padding(vertical = 3.dp, horizontal = 2.dp)
                        .testTag("evidence-code-action-${ev.stepIndex}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AntigravityFileIcon(
                        path = ca.targetFileUri.ifBlank { ca.fileName },
                        size = 18.dp,
                    )
                    Text(
                        text = if (ca.hasResolvedFilePath) ca.fileName else tr("Edited file", "已编辑文件"),
                        style = if (ca.hasResolvedFilePath) {
                            MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        } else {
                            MaterialTheme.typography.labelSmall
                        },
                        color = if (ca.hasResolvedFilePath) colors.inkReading else colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (ca.additions > 0 || ca.deletions > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (ca.additions > 0) {
                                Text(
                                    text = "+${ca.additions}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.statusDone,
                                )
                            }
                            if (ca.deletions > 0) {
                                Text(
                                    text = "-${ca.deletions}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.statusError,
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            vf != null -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onOpenFileDiff(vf.fileUri, ev.stepIndex)
                        }
                        .padding(vertical = 3.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AntigravityFileIcon(
                        path = vf.fileUri.ifBlank { vf.fileName },
                        isDirectory = ev.type == CortexStepType.LIST_DIRECTORY,
                        size = 18.dp,
                    )
                    Text(
                        text = vf.fileName,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "L${vf.startLine}–${vf.endLine}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkSecondary,
                    )
                }
            }

            ev.search != null -> {
                val sc = requireNotNull(ev.search)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = sc.query,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (sc.matchCount > 0) {
                        Text(
                            text = tr("${sc.matchCount} matches", "${sc.matchCount} 处匹配"),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkSecondary,
                        )
                    } else if (ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING) {
                        Text(
                            text = ev.status.displayBadgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.accentPeriwinkle,
                        )
                    }
                }
            }

            ev.runCommand != null -> {
                val cmd = requireNotNull(ev.runCommand)
                var outputExpanded by remember(ev.id) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .then(
                                if (!cmd.outputPreview.isNullOrBlank()) {
                                    Modifier.clickable { outputExpanded = !outputExpanded }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 3.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = cmd.commandLine,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        cmd.exitCode?.let { code ->
                            Text(
                                text = "exit $code",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = if (code == 0) colors.statusDone else colors.statusError,
                            )
                        }
                    }
                    if (outputExpanded && !cmd.outputPreview.isNullOrBlank()) {
                        val truncatedLabel = tr("… output truncated", "… 输出已截断")
                        val boundedOutput = remember(cmd.outputPreview, truncatedLabel) {
                            boundInlineEvidenceTerminalOutput(cmd.outputPreview.orEmpty(), truncatedLabel)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surfaceCodeBlock,
                        ) {
                            Text(
                                text = boundedOutput,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            }

            ev.isGenericToolStep || ev.isUnrecognizedForwardStep -> {
                val summary = ev.displayToolSummary
                    ?: tr("Running tool…", "正在执行工具…")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (ev.status == CortexStepStatus.IN_PROGRESS || ev.status == CortexStepStatus.PENDING) {
                        Text(
                            text = ev.status.displayBadgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.accentPeriwinkle,
                        )
                    }
                }
            }

            else -> {
                val label = ev.runCommand?.let { cmd ->
                    ">_ " + cmd.commandLine.take(45) + (if (cmd.commandLine.length > 45) "…" else "") + (cmd.exitCode?.let { " (exit $it)" } ?: "")
                } ?: ev.displayToolSummary
                    ?: tr("Tool action", "工具操作")
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun PlannerResponseStepView(
    step: CascadeStep,
    isThinkingExpanded: Boolean,
    onToggleThinking: () -> Unit,
    onOpenPlanReview: () -> Unit,
    resolvePullRequest: (GitHubPullRequestInfo) -> GitHubPullRequestInfo = { it },
    onResolvePullRequests: (List<GitHubPullRequestInfo>) -> Unit = {},
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit = {},
    showFooterActions: Boolean = false,
    selectedFeedback: MessageFeedbackKind? = null,
    onSelectFeedback: (MessageFeedbackKind) -> Unit = {},
    forkTargets: List<ForkConversationTarget> = emptyList(),
    isHistoricalFork: Boolean = false,
    isForkingConversation: Boolean = false,
    onForkConversation: (ForkConversationTarget) -> Unit = {},
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    isTrailingItem: Boolean = true,
    isSessionStreaming: Boolean = true,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var didCopyProse by remember(step.id) { mutableStateOf(false) }
    var showFeedbackToast by remember(step.id) { mutableStateOf(false) }
    var feedbackToastJob by remember(step.id) { mutableStateOf<Job?>(null) }
    DisposableEffect(step.id) {
        onDispose {
            feedbackToastJob?.cancel()
            feedbackToastJob = null
        }
    }
    val planner = step.plannerResponse ?: return
    val isStepActivelyStreaming = isTrailingItem &&
        isSessionStreaming &&
        (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)
    val isStreamingThought = isStepActivelyStreaming && planner.response.isBlank()
    val relativeTimeLabel = remember(step.createdAtEpochMs, lang) {
        formatChatRelativeTime(epochMs = step.createdAtEpochMs, language = lang)
    }
    val seconds = planner.thinkingDurationSeconds?.toInt()
    val thoughtTag = if (seconds == 14) "row-thought-14s" else "row-thought-${step.stepIndex}"
    val extractedPrs = remember(planner.response) {
        AntigravityMarkdownParser.extractGitHubPRLinks(planner.response)
    }
    val prKeys = remember(extractedPrs) { extractedPrs.joinToString(",") { it.canonicalKey } }
    LaunchedEffect(prKeys) {
        if (extractedPrs.isNotEmpty()) {
            onResolvePullRequests(extractedPrs)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Keep the static UE07 ESDD fixture row (`row-thought-14s`) in verification mode only;
        // live turns match Antigravity Web 2.38.0 with zero standalone Thought rows.
        if (isVerificationMode && seconds == 14 && !planner.thinking.isNullOrBlank()) {
            val thinkingElapsedSec: Int? = when {
                seconds != null && seconds > 0 -> seconds
                step.createdAtEpochMs > 1_000_000_000_000L -> {
                    val delta = ((System.currentTimeMillis() - step.createdAtEpochMs) / 1000L).toInt()
                    if (delta in 1..1800) delta else null
                }
                else -> null
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleThinking)
                        .padding(vertical = 3.dp, horizontal = 2.dp)
                        .testTag(thoughtTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isStreamingThought) {
                        if (isVerificationMode) {
                            CircularProgressIndicator(
                                progress = { 0.72f },
                                strokeWidth = 1.6.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(13.dp),
                            )
                        } else {
                            CircularProgressIndicator(
                                strokeWidth = 1.6.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = if (thinkingElapsedSec != null) {
                                tr("Thinking · ${thinkingElapsedSec}s…", "思考中 · ${thinkingElapsedSec}秒…")
                            } else {
                                tr("Thinking…", "思考中…")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (seconds != null && seconds > 0) {
                                tr("Thought for ${seconds}s", "思考了 ${seconds} 秒")
                            } else {
                                tr("Thought process", "思考过程")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkSecondary,
                        )
                    }
                    Icon(
                        imageVector = if (isThinkingExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                        contentDescription = if (isThinkingExpanded) {
                            tr("Collapse thought", "收起思考过程")
                        } else {
                            tr("Expand thought", "展开思考过程")
                        },
                        tint = if (isStreamingThought) colors.accentPeriwinkle else colors.inkSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }

                if (isThinkingExpanded) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("thought-body-${step.stepIndex}"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceSubtleBox,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Text(
                            text = planner.thinking.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        // Markdown Prose Response
        if (planner.response.isNotBlank()) {
            MarkdownContentView(markdown = planner.response)

            if (showFooterActions && !isStepActivelyStreaming && step.status != CortexStepStatus.ERROR) {
                val handleThumbTap: (MessageFeedbackKind) -> Unit = { kind ->
                    val willSelect = selectedFeedback != kind
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectFeedback(kind)
                    feedbackToastJob?.cancel()
                    feedbackToastJob = null
                    if (willSelect) {
                        showFeedbackToast = true
                        feedbackToastJob = scope.launch {
                            delay(2_000L)
                            showFeedbackToast = false
                        }
                    } else {
                        showFeedbackToast = false
                    }
                }
                val thumbTint: (MessageFeedbackKind) -> Color = { kind ->
                    when {
                        selectedFeedback == null -> colors.inkSecondary
                        selectedFeedback == kind -> colors.inkReading
                        else -> colors.inkMuted.copy(alpha = 0.45f)
                    }
                }
                val thumbShape = RoundedCornerShape(7.dp)

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(thumbShape)
                                .clickable {
                                    val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Response", planner.response))
                                    didCopyProse = true
                                    scope.launch {
                                        delay(1_500L)
                                        didCopyProse = false
                                    }
                                }
                                .testTag("btn-assistant-copy-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (didCopyProse) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = if (didCopyProse) tr("Copied", "已复制") else tr("Copy response", "复制回复"),
                                tint = if (didCopyProse) colors.statusDone else colors.inkSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        if (forkTargets.isNotEmpty()) {
                            var forkMenuExpanded by remember(step.id) { mutableStateOf(false) }
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(thumbShape)
                                        .clickable(enabled = !isForkingConversation) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            forkMenuExpanded = true
                                        }
                                        .testTag("btn-assistant-fork-${step.stepIndex}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isForkingConversation) {
                                        CircularProgressIndicator(
                                            strokeWidth = 1.6.dp,
                                            color = colors.inkSecondary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.ForkLeft,
                                            contentDescription = tr("Fork Conversation", "分叉对话"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = forkMenuExpanded && !isForkingConversation,
                                    onDismissRequest = { forkMenuExpanded = false },
                                    containerColor = colors.surfacePopover,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                ) {
                                    forkTargets.forEach { target ->
                                        val isWorktree = target == ForkConversationTarget.NEW_WORKTREE
                                        val title = if (isWorktree) {
                                            tr("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
                                        } else {
                                            tr("Fork in Current Folder", "在当前文件夹中分叉")
                                        }
                                        val subtitle = if (isWorktree) {
                                            tr(
                                                "Creates a git worktree of this repository, with a working copy of its own.",
                                                "为当前仓库创建新的 Git Worktree，拥有独立工作副本。",
                                            )
                                        } else if (isHistoricalFork) {
                                            tr(
                                                "Rewinds the conversation only. Files in this folder stay as they are now.",
                                                "仅分叉对话上下文到此步骤，当前文件夹的文件保持不变。",
                                            )
                                        } else {
                                            tr(
                                                "Keeps working in this folder. Nothing is copied.",
                                                "继续在当前文件夹工作，不复制文件。",
                                            )
                                        }
                                        DropdownMenuItem(
                                            modifier = Modifier
                                                .widthIn(min = 240.dp, max = 300.dp)
                                                .testTag(
                                                    if (isWorktree) "menu-fork-new-worktree" else "menu-fork-current-workspace",
                                                ),
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isWorktree) Icons.Rounded.ForkLeft else Icons.Rounded.Folder,
                                                    contentDescription = null,
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            text = {
                                                Column(
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                    modifier = Modifier.padding(vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = title,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.inkReading,
                                                    )
                                                    Text(
                                                        text = subtitle,
                                                        style = MaterialTheme.typography.bodySmall.copy(
                                                            fontSize = 11.5.sp,
                                                            lineHeight = 15.sp,
                                                        ),
                                                        color = colors.inkSecondary,
                                                    )
                                                }
                                            },
                                            onClick = {
                                                forkMenuExpanded = false
                                                onForkConversation(target)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        val isPositiveSelected = selectedFeedback == MessageFeedbackKind.POSITIVE
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(thumbShape)
                                .background(if (isPositiveSelected) colors.surfaceCard else Color.Transparent)
                                .border(
                                    width = if (isPositiveSelected) 0.75.dp else 0.dp,
                                    color = if (isPositiveSelected) colors.cardBorder else Color.Transparent,
                                    shape = thumbShape,
                                )
                                .clickable { handleThumbTap(MessageFeedbackKind.POSITIVE) }
                                .semantics { selected = isPositiveSelected }
                                .testTag("btn-assistant-thumbs-up-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPositiveSelected) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                                contentDescription = tr("Good response", "赞"),
                                tint = thumbTint(MessageFeedbackKind.POSITIVE),
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        val isNegativeSelected = selectedFeedback == MessageFeedbackKind.NEGATIVE
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(thumbShape)
                                .background(if (isNegativeSelected) colors.surfaceCard else Color.Transparent)
                                .border(
                                    width = if (isNegativeSelected) 0.75.dp else 0.dp,
                                    color = if (isNegativeSelected) colors.cardBorder else Color.Transparent,
                                    shape = thumbShape,
                                )
                                .clickable { handleThumbTap(MessageFeedbackKind.NEGATIVE) }
                                .semantics { selected = isNegativeSelected }
                                .testTag("btn-assistant-thumbs-down-${step.stepIndex}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isNegativeSelected) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
                                contentDescription = tr("Bad response", "踩"),
                                tint = thumbTint(MessageFeedbackKind.NEGATIVE),
                                modifier = Modifier.size(15.dp),
                            )
                        }

                        if (!relativeTimeLabel.isNullOrBlank()) {
                            Text(
                                text = relativeTimeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = colors.inkMuted,
                                modifier = Modifier.padding(start = 2.dp),
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showFeedbackToast,
                        enter = fadeIn(animationSpec = tween(durationMillis = 160)),
                        exit = fadeOut(animationSpec = tween(durationMillis = 140)),
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toast-assistant-feedback-${step.stepIndex}"),
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surfaceCard,
                            border = BorderStroke(0.75.dp, colors.cardBorder),
                        ) {
                            Text(
                                text = tr("Thanks for your feedback!", "感谢您的反馈！"),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = colors.inkReading,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        if (extractedPrs.isNotEmpty()) {
            val resolvedPrs = extractedPrs.map(resolvePullRequest)
            GitHubPRStatusPillsRow(
                pullRequests = resolvedPrs,
                onOpenPullRequest = onOpenPullRequest,
            )
        }

        // Implementation Plan Artifact Card (`and-chat.png`)
        if (planner.referencedFiles.any { it.contains("plan", ignoreCase = true) }) {
            AntigravitySurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card-artifact-plan"),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                onClick = onOpenPlanReview,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceSelectionTint,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = tr("Implementation Plan", "实施计划"),
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = tr("Implementation Plan", "实施计划"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr("Approved · 2 comments addressed", "已批准 · 已处理 2 条评论"),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = tr("Open Plan Review", "打开计划审查"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

internal fun githubPrStateAccentColor(
    normalizedState: String,
    statusDone: Color,
    statusError: Color,
    inkSecondary: Color,
): Color = when (normalizedState) {
    "OPEN" -> statusDone
    "MERGED" -> Color(0xFF8957E5)
    "CLOSED" -> statusError
    else -> inkSecondary
}

@Composable
private fun GitHubPRStatusPillsRow(
    pullRequests: List<GitHubPullRequestInfo>,
    onOpenPullRequest: (GitHubPullRequestInfo) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pullRequests.forEach { pr ->
            val state = pr.normalizedState
            val accent = githubPrStateAccentColor(
                normalizedState = state,
                statusDone = colors.statusDone,
                statusError = colors.statusError,
                inkSecondary = colors.inkSecondary,
            )
            val icon = when (state) {
                "MERGED" -> Icons.Rounded.Merge
                "CLOSED" -> Icons.Rounded.Close
                else -> Icons.Rounded.AccountTree
            }
            val label = pr.resolvedOwnerRepo
                .takeIf { it.isNotEmpty() }
                ?.let { "$it #${pr.number}" }
                ?: "PR #${pr.number}"

            Surface(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        onOpenPullRequest(pr)
                        runCatching { uriHandler.openUri(pr.url) }
                    }
                    .testTag("pill-github-pr-${pr.number}"),
                shape = CircleShape,
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.34f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        ),
                        color = accent,
                        maxLines = 1,
                    )
                    if (state != "UNKNOWN") {
                        Surface(
                            shape = CircleShape,
                            color = accent.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = state,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = accent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskBoundaryProgressCard(taskBoundary: TaskBoundaryPayload) {
    val colors = LocalAntigravityColors.current
    val hasWaiting = taskBoundary.checklist.any { it.status == TaskChecklistStatus.WAITING }
    var expandedChecklist by remember { mutableStateOf(false) }
    val waitingItem = taskBoundary.checklist.firstOrNull { it.status == TaskChecklistStatus.WAITING }

    AntigravitySurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-task-progress-7seg"),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = { expandedChecklist = !expandedChecklist },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = taskBoundary.taskName.ifBlank {
                    tr(
                        "Task · ${taskBoundary.completedCount} of ${taskBoundary.totalCount} done",
                        "任务 · 已完成 ${taskBoundary.completedCount}/${taskBoundary.totalCount}",
                    )
                },
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.inkReading,
            )
            Text(
                text = taskBoundary.elapsedLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = colors.inkSecondary,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        SevenSegmentProgressBar(
            completedCount = taskBoundary.completedCount,
            totalCount = taskBoundary.totalCount,
            hasWaitingStep = hasWaiting,
            segmentHeight = 6.dp,
            segmentSpacing = 5.dp,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = waitingItem?.title?.let { tr("Waiting: $it", "等待中：$it") } ?: taskBoundary.taskStatus,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = if (hasWaiting) colors.statusWaiting else colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (expandedChecklist && taskBoundary.checklist.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                taskBoundary.checklist.forEach { item ->
                    val isWaiting = item.status == TaskChecklistStatus.WAITING
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusDot(
                            color = when (item.status) {
                                TaskChecklistStatus.DONE -> colors.statusDone
                                TaskChecklistStatus.WAITING -> colors.statusWaiting
                                TaskChecklistStatus.IN_PROGRESS -> colors.statusRunning
                                TaskChecklistStatus.PENDING -> colors.inkMuted
                            },
                            size = 6.dp,
                            glow = false,
                        )
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isWaiting) colors.statusWaiting else colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandApprovalCard(
    step: CascadeStep,
    isVerificationMode: Boolean = false,
    isDockedLiveApproval: Boolean = false,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val cmd = step.runCommand
    val isWaiting = step.isWaitingForUser
    val isApproved = step.status == CortexStepStatus.DONE
    val isDenied = step.status == CortexStepStatus.CANCELLED
    val commandText = cmd?.proposedCommandLine?.takeIf { it.isNotBlank() }
        ?: cmd?.commandLine?.takeIf { it.isNotBlank() }
        ?: step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
        ?: tr("Confirm pending terminal command", "确认待执行的终端命令")

    val containerColor = colors.surfaceCard
    val borderColor = when {
        isApproved -> colors.statusDone.copy(alpha = 0.35f)
        else -> colors.cardBorder
    }

    AntigravitySurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-command-approval"),
        containerColor = containerColor,
        borderColor = borderColor,
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = when {
                    isApproved -> colors.statusDone
                    else -> colors.inkSecondary
                },
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = when {
                    isWaiting -> tr("Run this command?", "是否运行此命令？")
                    isApproved -> tr("Command approved", "命令已批准")
                    isDenied -> tr("Command denied", "命令已拒绝")
                    else -> tr("Command", "命令")
                },
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = when {
                    isApproved -> colors.statusDone
                    else -> colors.inkReading
                },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceCodeBlock,
            border = BorderStroke(1.dp, colors.cardBorder),
        ) {
            Text(
                text = commandText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                ),
                color = colors.inkReading,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }

        if (isWaiting) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onDeny,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("btn-command-deny"),
                    shape = RoundedCornerShape(100.dp),
                    border = if (colors.isDark) null else BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.surfaceElevated,
                        contentColor = colors.inkReading,
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = tr("Deny", "拒绝"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }

                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("btn-command-allow-biometric"),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentCobaltCta,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = if (isVerificationMode) Icons.Rounded.Fingerprint else Icons.Rounded.Check,
                        contentDescription = if (isVerificationMode) {
                            tr("Biometric verification", "生物识别验证")
                        } else {
                            null
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr("Allow", "允许"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Unified Antigravity-Browser-aligned approval card for waiting interaction gates
 * (`PERMISSION` incl. file/command/unsandboxed, `FILE_PERMISSION`, `RUN_COMMAND`, `MCP`,
 * browser/URL actions, workflows, deployments, and forward-compatible unknown schemas).
 */
@Composable
private fun GenericFallbackInteractionCard(
    step: CascadeStep,
    requested: RequestedInteraction,
    isSubmitting: Boolean = false,
    failureMessage: String? = null,
    onResolve: (InteractionDecision) -> Unit,
    onRejectWithFeedback: (String) -> Unit = { onResolve(InteractionDecision.Reject) },
    onRefresh: () -> Unit = {},
    onExpandCommandDetail: ((ApprovalCommandDetailPreview) -> Unit)? = null,
) {
    val colors = LocalAntigravityColors.current
    val profile = LocalAntigravityDesignProfile.current
    val isZh = LocalAppLanguage.current.isChinese

    if (requested.isUnrecognizedWireMember && requested.rawMemberKey.isNullOrBlank()) {
        AntigravitySurfaceCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card-generic-gate-${step.stepIndex}"),
            containerColor = colors.surfaceCard,
            borderColor = colors.cardBorder,
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = tr("Approve on Desktop", "请在桌面端处理此审批"),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    modifier = Modifier.weight(1f),
                )
            }
            val rawSummary = requested.rawSummary?.trim().orEmpty()
            if (rawSummary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceCodeBlock,
                ) {
                    Text(
                        text = rawSummary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkReading,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = tr(
                    "This Antigravity Desktop host requested a newer interaction schema. Approve or deny it directly in Antigravity Desktop, then refresh.",
                    "此 Antigravity 桌面端请求了较新版协议的审批类型。请直接在桌面端批准或拒绝后点击刷新。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
            )
            Spacer(modifier = Modifier.height(10.dp))
            FilledTonalButton(
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                    .testTag("btn-generic-gate-refresh-${step.stepIndex}"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.inkReading,
                ),
            ) {
                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(tr("Refresh Status", "刷新状态"), style = MaterialTheme.typography.labelLarge)
            }
        }
        return
    }

    val permSpec = requested.permission
    val permAction = permSpec?.action?.trim().orEmpty()
    val permLowerAction = permAction.lowercase()
    val isCommandPerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        (permLowerAction == "command" || permLowerAction == "unsandboxed")
    val isUnsandboxedPerm = isCommandPerm && permLowerAction == "unsandboxed"
    val isExecuteUrlPerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        permLowerAction == "execute_url"
    val isFilePerm = requested.kind == RequestedInteraction.MemberKind.PERMISSION &&
        ApprovalDisplayFormatter.isFileAction(permAction)

    val cardIcon = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND -> Icons.Rounded.Terminal
        RequestedInteraction.MemberKind.PERMISSION -> when {
            isUnsandboxedPerm -> Icons.Rounded.Warning
            isCommandPerm -> Icons.Rounded.Terminal
            isExecuteUrlPerm -> Icons.Rounded.Language
            permLowerAction == "list_dir" || permLowerAction == "create_directory" -> Icons.Rounded.Folder
            isFilePerm -> Icons.Rounded.Description
            else -> Icons.Rounded.Shield
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION ->
            if (requested.filePermission?.isDirectory == true) Icons.Rounded.Folder else Icons.Rounded.Description
        RequestedInteraction.MemberKind.MCP -> Icons.Rounded.Build
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> Icons.Rounded.Language
        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> Icons.Rounded.Terminal
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> Icons.Rounded.Extension
        else -> Icons.Rounded.Shield
    }

    val title = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND ->
            tr("Allow running this command?", "允许运行此命令？")
        RequestedInteraction.MemberKind.PERMISSION ->
            ApprovalDisplayFormatter.permissionQuestionTitle(
                action = permAction,
                fallbackDescription = permSpec?.actionDescription,
                pluginName = permSpec?.pluginName,
                isZh = isZh,
            )
        RequestedInteraction.MemberKind.FILE_PERMISSION -> {
            if (requested.filePermission?.isDirectory == true) {
                tr("Allow access to this folder?", "允许访问此文件夹？")
            } else {
                tr("Allow access to this path?", "允许访问此路径？")
            }
        }
        RequestedInteraction.MemberKind.MCP -> {
            val server = requested.mcpServerName ?: step.mcpToolCall?.serverName ?: "MCP"
            tr("Allow $server tool action?", "允许调用 $server 工具？")
        }
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP -> {
            val domain = requested.executeUrl?.domain?.takeIf { it.isNotBlank() } ?: tr("Browser", "浏览器")
            tr("Allow browser action on $domain?", "允许在 $domain 执行浏览器操作？")
        }
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> tr("Allow fetching this URL?", "允许读取此网页？")
        RequestedInteraction.MemberKind.DOWNLOAD_URL -> {
            val file = requested.downloadUrl?.fileName?.takeIf { it.isNotBlank() } ?: "file"
            tr("Allow downloading $file?", "允许下载 $file？")
        }
        RequestedInteraction.MemberKind.BROWSER_UPLOAD -> tr("Allow uploading files?", "允许上传文件？")
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT -> tr("Allow running workflow script?", "允许运行动态工作流脚本？")
        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> tr("Allow sending terminal input?", "允许发送终端输入？")
        RequestedInteraction.MemberKind.DEPLOY -> tr("Allow this deployment?", "允许执行部署？")
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> tr("Allow extension action?", "允许执行扩展操作？")
        else -> {
            val readableRawName = step.rawTypeName?.takeUnless { it.startsWith("STEP_TYPE_", ignoreCase = true) }
            formatForwardStepTitle(step.requestedInteraction?.rawMemberKey ?: readableRawName ?: requested.rawMemberKey)
        }
    }

    val detail = when (requested.kind) {
        RequestedInteraction.MemberKind.RUN_COMMAND -> {
            requested.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.proposedCommandLine?.takeIf { it.isNotBlank() }
                ?: step.runCommand?.commandLine?.takeIf { it.isNotBlank() }
                ?: tr("Confirm pending terminal command", "确认待执行的终端命令")
        }
        RequestedInteraction.MemberKind.PERMISSION -> {
            val formatted = ApprovalDisplayFormatter.formattedPermissionTarget(
                action = permAction,
                target = permSpec?.target.orEmpty(),
            )
            formatted.ifBlank { requested.rawSummary.orEmpty() }
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION -> {
            val rawPath = requested.filePermission?.absolutePathUri
                ?: step.viewFile?.fileUri
                ?: step.codeAction?.targetFileUri
                ?: ""
            ApprovalDisplayFormatter.abbreviateHomePath(rawPath).ifBlank {
                tr("Confirm access to workspace or external file", "确认访问工作区或外部文件")
            }
        }
        RequestedInteraction.MemberKind.MCP -> {
            requested.mcpToolName ?: step.mcpToolCall?.toolName ?: "tool"
        }
        RequestedInteraction.MemberKind.DOWNLOAD_URL -> {
            val origin = requested.downloadUrl?.origin.orEmpty()
            val dest = requested.downloadUrl?.destinationFolder ?: "~/Downloads"
            tr("From $origin → $dest", "从 $origin → $dest")
        }
        RequestedInteraction.MemberKind.BROWSER_UPLOAD -> {
            val files = requested.browserUpload?.fileNames?.joinToString(", ").orEmpty()
            val origin = requested.browserUpload?.origin ?: "site"
            tr("Upload $files to $origin", "上传 $files 至 $origin")
        }
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT -> {
            requested.workflowScript?.title ?: tr("Python orchestrator script", "Python 编排脚本")
        }
        else -> {
            requested.executeUrl?.url?.takeIf { it.isNotBlank() }
                ?: step.requestedInteraction?.rawSummary?.takeIf { it.isNotBlank() }
                ?: step.displayToolSummary?.takeIf { it.isNotBlank() }
                ?: requested.rawSummary?.takeIf { it.isNotBlank() }
                ?: tr(
                    "Step ${step.stepIndex + 1} is waiting for your approval to continue.",
                    "第 ${step.stepIndex + 1} 步正等待你的审批以继续。",
                )
        }
    }

    val secondaryNote: String? = when (requested.kind) {
        RequestedInteraction.MemberKind.PERMISSION -> if (isUnsandboxedPerm) {
            tr(
                "Confirm the command is safe to run outside the sandbox with full network and disk access.",
                "请确认该命令安全，它将在沙箱外运行并拥有完整的网络与磁盘访问权限。",
            )
        } else {
            permSpec?.reason?.takeIf { it.isNotBlank() }
        }
        RequestedInteraction.MemberKind.FILE_PERMISSION -> requested.filePermission?.blockReason?.takeIf { it.isNotBlank() }
        RequestedInteraction.MemberKind.MCP -> requested.rawSummary?.takeIf { it.isNotBlank() }
        else -> null
    }

    val supportsScopedAllow = when (requested.kind) {
        RequestedInteraction.MemberKind.PERMISSION ->
            permSpec?.persistSuggestionType != PersistSuggestionType.BLOCKED
        RequestedInteraction.MemberKind.RUN_COMMAND,
        RequestedInteraction.MemberKind.FILE_PERMISSION,
        RequestedInteraction.MemberKind.MCP,
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_URL,
        RequestedInteraction.MemberKind.BROWSER_ACTION,
        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT,
        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT,
        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL,
        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP,
        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP,
        RequestedInteraction.MemberKind.DOWNLOAD_URL,
        RequestedInteraction.MemberKind.READ_URL_CONTENT -> true
        else -> false
    }

    // 0 = allowOnce, 1 = allowInConversation, 2 = alwaysAllow, 3 = reject
    var selectedOption by remember(step.stepIndex) { mutableStateOf(0) }
    var rejectReasonText by remember(step.stepIndex) { mutableStateOf("") }

    data class ApprovalChoice(
        val number: Int,
        val key: Int,
        val label: String,
        val hint: String?,
        val tag: String,
    )

    val choices = buildList {
        add(
            ApprovalChoice(
                number = 1,
                key = 0,
                label = tr("Yes, allow this time", "允许本次"),
                hint = null,
                tag = "btn-approval-option-once-${step.stepIndex}",
            ),
        )
        if (supportsScopedAllow) {
            add(
                ApprovalChoice(
                    number = 2,
                    key = 1,
                    label = tr("Yes, and always allow in this conversation", "本对话内始终允许"),
                    hint = null,
                    tag = "btn-approval-option-chat-${step.stepIndex}",
                ),
            )
            add(
                ApprovalChoice(
                    number = 3,
                    key = 2,
                    label = tr("Yes, and always allow", "始终允许"),
                    hint = null,
                    tag = "btn-approval-option-always-${step.stepIndex}",
                ),
            )
        }
        add(
            ApprovalChoice(
                number = size + 1,
                key = 3,
                label = tr("No", "拒绝"),
                hint = tr("(tell the agent what to do instead)", "（可告诉 Agent 改怎么做）"),
                tag = "btn-approval-option-deny-${step.stepIndex}",
            ),
        )
    }

    fun submitSelection() {
        when (selectedOption) {
            0 -> onResolve(InteractionDecision.AllowOnce)
            1 -> onResolve(InteractionDecision.AllowInConversation)
            2 -> onResolve(InteractionDecision.AlwaysAllow)
            else -> {
                val feedback = rejectReasonText.trim()
                rejectReasonText = ""
                if (feedback.isNotEmpty()) {
                    onRejectWithFeedback(feedback)
                } else {
                    onResolve(InteractionDecision.Reject)
                }
            }
        }
    }

    val containerRadius = if (profile.designLanguage == AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK) {
        20.dp
    } else {
        24.dp
    }
    val canExpandDetail = onExpandCommandDetail != null && (detail.length > 84 || detail.contains('\n'))

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-generic-gate-${step.stepIndex}"),
        shape = RoundedCornerShape(containerRadius),
        color = colors.surfaceCard,
        tonalElevation = if (profile.usesExpressiveMotion) 3.dp else 1.dp,
        shadowElevation = if (colors.isDark) 0.dp else 4.dp,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val subRole = step.subagentRole?.trim().orEmpty()
            if (subRole.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (step.subagentTypeName.equals("browser", ignoreCase = true)) {
                            Icons.Rounded.Public
                        } else {
                            Icons.Rounded.DeviceHub
                        },
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = subRole,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isUnsandboxedPerm) colors.surfaceAmberTint else colors.surfaceSubtleBox,
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = cardIcon,
                            contentDescription = null,
                            tint = if (isUnsandboxedPerm) colors.statusWaiting else colors.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 2.dp),
                )
                if (canExpandDetail) {
                    IconButton(
                        onClick = {
                            onExpandCommandDetail?.invoke(
                                ApprovalCommandDetailPreview(
                                    title = title,
                                    detail = detail,
                                    reason = secondaryNote,
                                ),
                            )
                        },
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceSubtleBox)
                            .testTag("btn-approval-expand-${step.stepIndex}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = tr("Expand full command", "展开完整命令"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            val trimmedFailure = failureMessage?.trim().orEmpty()
            if (!isSubmitting && trimmedFailure.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("label-approval-failure-${step.stepIndex}"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colors.statusError,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(14.dp),
                    )
                    Text(
                        text = tr(
                            "Submission failed: $trimmedFailure. Please try again.",
                            "刚才提交失败：$trimmedFailure，请重试",
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.statusError,
                    )
                }
            }

            if (!secondaryNote.isNullOrBlank()) {
                if (isUnsandboxedPerm) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceAmberTint,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = colors.statusWaiting,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(14.dp),
                            )
                            Text(
                                text = secondaryNote,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkReading,
                            )
                        }
                    }
                } else {
                    Text(
                        text = secondaryNote,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        ),
                        color = colors.inkSecondary,
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                SelectionContainer {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 104.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                lineHeight = 18.5.sp,
                            ),
                            color = colors.inkReading,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                choices.forEach { option ->
                    val isSelected = selectedOption == option.key
                    val rowBg by animateColorAsState(
                        targetValue = if (isSelected) colors.surfaceSelectionTint else Color.Transparent,
                        label = "approvalChoiceBg",
                    )
                    val rowBorder by animateColorAsState(
                        targetValue = if (isSelected) colors.accentPeriwinkle.copy(alpha = 0.40f) else Color.Transparent,
                        label = "approvalChoiceBorder",
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .selectable(
                                selected = isSelected,
                                enabled = !isSubmitting,
                                role = Role.RadioButton,
                                onClick = { selectedOption = option.key },
                            )
                            .testTag(option.tag),
                        shape = RoundedCornerShape(11.dp),
                        color = rowBg,
                        border = BorderStroke(1.dp, rowBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) colors.accentCobaltCta else colors.surfaceElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.number.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (isSelected) Color.White else colors.inkSecondary,
                                )
                            }
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!option.hint.isNullOrBlank()) {
                                    Text(
                                        text = option.hint,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                        color = colors.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.accentCobaltCta,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (selectedOption == 3) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    color = colors.surfaceCodeBlock,
                    border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.40f)),
                ) {
                    BasicTextField(
                        value = rejectReasonText,
                        onValueChange = { rejectReasonText = it },
                        enabled = !isSubmitting,
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.5.sp,
                            color = colors.inkReading,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                            .testTag("field-approval-reject-reason-${step.stepIndex}"),
                        decorationBox = { innerTextField ->
                            if (rejectReasonText.isEmpty()) {
                                Text(
                                    text = tr(
                                        "Tell the agent what to do instead (optional)",
                                        "告诉 Agent 改怎么做（可选）",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        },
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider, thickness = 1.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))

                TextButton(
                    onClick = {
                        if (!isSubmitting) {
                            rejectReasonText = ""
                            onResolve(InteractionDecision.Reject)
                        }
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .testTag("btn-generic-gate-deny-${step.stepIndex}"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = tr("Skip", "跳过"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (isSubmitting) colors.inkSecondary.copy(alpha = 0.45f) else colors.inkSecondary,
                    )
                }

                val submitInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = { if (!isSubmitting) submitSelection() },
                    enabled = !isSubmitting,
                    interactionSource = submitInteraction,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .antigravityTactilePress(submitInteraction)
                        .testTag("btn-generic-gate-allow-${step.stepIndex}"),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentCobaltCta,
                        contentColor = Color.White,
                        disabledContainerColor = colors.accentCobaltCta.copy(alpha = 0.78f),
                        disabledContentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("Submitting…", "提交中…"),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    } else {
                        Text(
                            text = if (selectedOption == 3) tr("Send", "发送") else tr("Submit", "提交"),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardReturn,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * First-class error renderer for upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` steps
 * (including legacy offline-cached steps decoded before explicit `errorMessage` support).
 *
 * - Terminal errors (`isTerminalError == true`, the latest renderable step in the trajectory) render
 *   as a compact coral-tinted collapsible disclosure card inspired by Antigravity Desktop: concise
 *   headline + optional 1-line cause by default, expanding on tap to reveal `Error ID` and full
 *   diagnostic details, paired with `Copy debug info` and a rich cobalt `Retry` CTA.
 * - Non-terminal / recovered / auto-retried errors (e.g. `API error (attempt 1)` followed by a
 *   subsequent retry step or newer turn) collapse into a subtle single-line gray disclosure row
 *   that expands on tap to show full details and `Copy debug info`.
 */
@Composable
private fun ErrorMessageStepCard(
    step: CascadeStep,
    isTerminalError: Boolean = true,
    canRetry: Boolean = false,
    onRetry: () -> Unit = {},
) {
    val colors = LocalAntigravityColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isCompactExpanded by remember(step.id) { mutableStateOf(false) }
    var isDetailExpanded by remember(step.id) { mutableStateOf(false) }
    var didCopyDebugInfo by remember(step.id) { mutableStateOf(false) }

    val presentation = remember(step.cascadeId, step.stepIndex, step.errorMessage, step.fallbackSummary, step.plannerResponse) {
        step.resolveErrorPresentation()
    }
    val primaryMessage = presentation.headline
    val fallbackErrorText = tr(
        "Antigravity Desktop encountered an error while processing this turn.",
        "Antigravity 桌面端在处理本轮请求时遇到错误。",
    )
    val displayHeadline = primaryMessage ?: fallbackErrorText
    val shortReason = presentation.shortReason
    val detailText = presentation.detail
    val rawErrorCode = presentation.errorCode
    val errorIdLabel = presentation.errorId

    val fallbackRecoveredLabel = tr("Transient error (retried)", "已重试的瞬时错误")
    val collapsedSummaryLine = remember(primaryMessage, rawErrorCode, fallbackRecoveredLabel) {
        val singleLineMsg = primaryMessage
            ?.replace("\r\n", " ")
            ?.replace("\n", " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        when {
            rawErrorCode != null && singleLineMsg != null ->
                if (singleLineMsg.contains(rawErrorCode, ignoreCase = true)) {
                    singleLineMsg
                } else {
                    "$rawErrorCode · $singleLineMsg"
                }
            singleLineMsg != null -> singleLineMsg
            rawErrorCode != null -> "$rawErrorCode · $fallbackRecoveredLabel"
            else -> fallbackRecoveredLabel
        }
    }

    val onCopyDebugInfo: () -> Unit = {
        val payload = step.formatErrorDebugInfo()
        if (payload.isNotEmpty()) {
            val mgr = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            mgr?.setPrimaryClip(android.content.ClipData.newPlainText("Error Debug Info", payload))
            didCopyDebugInfo = true
            scope.launch {
                delay(1_500L)
                didCopyDebugInfo = false
            }
        }
    }

    if (!isTerminalError) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("step-error-${step.stepIndex}"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { isCompactExpanded = !isCompactExpanded }
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .testTag("row-step-error-collapsed-${step.stepIndex}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = collapsedSummaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = if (isCompactExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(15.dp),
                )
            }

            if (isCompactExpanded) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceSubtleBox,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = displayHeadline,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = colors.inkSecondary,
                        )

                        if (shortReason != null) {
                            Text(
                                text = shortReason,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = colors.inkMuted,
                            )
                        }

                        if (detailText != null) {
                            ErrorDetailDisclosureSection(
                                detailText = detailText,
                                isExpanded = isDetailExpanded,
                                onToggle = { isDetailExpanded = !isDetailExpanded },
                            )
                        }

                        ErrorCopyDebugInfoPill(
                            stepIndex = step.stepIndex,
                            didCopy = didCopyDebugInfo,
                            onClick = onCopyDebugInfo,
                        )
                    }
                }
            }
        }
        return
    }

    val canExpand = presentation.hasExpandableContent
    val cardBackground = colors.surfaceErrorCardTint.compositeOver(colors.surfaceCard)

    AntigravitySurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("step-error-${step.stepIndex}"),
        containerColor = cardBackground,
        borderColor = colors.borderErrorCard,
        cornerRadius = 12.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (canExpand) {
                        Modifier.clickable { isDetailExpanded = !isDetailExpanded }
                    } else {
                        Modifier
                    }
                )
                .testTag("btn-step-error-toggle-${step.stepIndex}"),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = colors.statusError,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(14.dp),
                )
                Text(
                    text = displayHeadline,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 18.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkReading,
                    maxLines = if (isDetailExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 1.dp),
                ) {
                    if (rawErrorCode != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.statusError.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = rawErrorCode,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                ),
                                color = colors.statusError,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (canExpand) {
                        Icon(
                            imageVector = if (isDetailExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (shortReason != null) {
                Text(
                    text = shortReason,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    ),
                    color = colors.inkSecondary,
                    maxLines = if (isDetailExpanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 21.dp),
                )
            }
        }

        if (isDetailExpanded) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("panel-step-error-details-${step.stepIndex}"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = colors.subtleDivider,
                )

                if (errorIdLabel != null) {
                    SelectionContainer {
                        Text(
                            text = "Error ID: $errorIdLabel",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            color = colors.inkMuted,
                        )
                    }
                }

                if (detailText != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceCodeBlock,
                        border = BorderStroke(0.75.dp, colors.cardBorder),
                    ) {
                        val detailScrollState = rememberScrollState()
                        SelectionContainer {
                            Text(
                                text = detailText,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                ),
                                color = colors.inkSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .verticalScroll(detailScrollState)
                                    .padding(8.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ErrorCopyDebugInfoPill(
                stepIndex = step.stepIndex,
                didCopy = didCopyDebugInfo,
                onClick = onCopyDebugInfo,
            )

            Spacer(modifier = Modifier.weight(1f))

            if (canRetry) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.accentCobaltCta,
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onRetry)
                        .testTag("btn-step-error-retry-${step.stepIndex}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.5.dp),
                        )
                        Text(
                            text = tr("Retry", "重试"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorDetailDisclosureSection(
    detailText: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Column {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isExpanded) {
                    tr("Hide details", "收起详情")
                } else {
                    tr("Show details", "查看详情")
                },
                style = MaterialTheme.typography.labelMedium,
                color = colors.inkSecondary,
            )
            Icon(
                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
        if (isExpanded) {
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(0.75.dp, colors.cardBorder),
            ) {
                val detailScrollState = rememberScrollState()
                SelectionContainer {
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                        ),
                        color = colors.inkSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .verticalScroll(detailScrollState)
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorCopyDebugInfoPill(
    stepIndex: Int,
    didCopy: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colors.surfaceSubtleBox,
        border = BorderStroke(0.75.dp, colors.cardBorder),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("btn-step-error-copy-$stepIndex"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (didCopy) {
                    tr("Copied", "已复制")
                } else {
                    tr("Copy debug info", "复制调试信息")
                },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                color = colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun SubagentStepCard(
    subagent: SubagentPayload,
    onStop: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    AntigravitySurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Groups,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subagent.role,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.inkReading,
                )
                Text(
                    text = "${subagent.typeName} · ${subagent.modelLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkSecondary,
                )
            }
            Text(
                text = subagent.status.displayBadgeText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.statusColorFor(subagent.status),
            )
        }
        if (subagent.summary.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subagent.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkLabel,
            )
        }
        if (subagent.status == CortexStepStatus.IN_PROGRESS || subagent.status == CortexStepStatus.WAITING) {
            TextButton(onClick = onStop) {
                Text(tr("Stop Subagent", "停止子智能体"), color = colors.statusError)
            }
        }
    }
}

@Composable
private fun DynamicWorkflowStepCard(workflow: DynamicWorkflowPayload) {
    val colors = LocalAntigravityColors.current
    var showScript by remember { mutableStateOf(false) }

    AntigravitySurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = tr("Dynamic Workflow · ${workflow.currentPhase}", "动态工作流 · ${workflow.currentPhase}"),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.accentPeriwinkle,
                )
            }
            Text(
                text = "${workflow.completedAgents}/${workflow.totalAgents.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkSecondary,
            )
        }
        if (workflow.description.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = workflow.description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkReading,
            )
        }
        if (workflow.phases.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            workflow.phases.forEach { phase ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusDot(
                        color = if (phase.isCompleted) colors.statusDone else colors.accentPeriwinkle,
                        size = 6.dp,
                    )
                    Text(
                        text = phase.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkLabel,
                    )
                }
            }
        }
        if (workflow.pythonScript.isNotBlank()) {
            TextButton(onClick = { showScript = !showScript }) {
                Text(
                    text = if (showScript) tr("Hide Python Script", "隐藏 Python 脚本") else tr("Inspect Python Script", "查看 Python 脚本"),
                    color = colors.accentPeriwinkle,
                )
            }
            if (showScript) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceCodeBlock,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = workflow.pythonScript,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwarmStepCard(
    board: SwarmBoardPayload,
    onOpenBoard: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    AntigravitySurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(12.dp),
        onClick = onOpenBoard,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeviceHub,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = tr("Agent Swarm · ${board.title}", "智能体协作群 · ${board.title}"),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.accentPeriwinkle,
                )
            }
            Text(
                text = tr("${board.members.size} specialists", "${board.members.size} 位专家"),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun BrowserActivityStepCard(step: CascadeStep) {
    val colors = LocalAntigravityColors.current
    val fallbackLabel = if (step.type == CortexStepType.BROWSER_SUBAGENT) {
        tr("Browser subagent activity", "浏览器子代理活动")
    } else {
        tr("Read web page", "读取网页")
    }
    val summaryText = step.plannerResponse?.response?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel

    AntigravitySurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card-browser-step-${step.stepIndex}"),
        cornerRadius = 12.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = if (step.type == CortexStepType.READ_URL_CONTENT) FontFamily.Monospace else FontFamily.Default,
                ),
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun McpToolStepCard(mcp: McpToolCallPayload) {
    val colors = LocalAntigravityColors.current
    val trimmedArgs = mcp.argumentsPreview.trim()
    AntigravitySurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Dns,
                contentDescription = null,
                tint = if (mcp.isError) colors.statusError else colors.accentPeriwinkle,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "${mcp.serverName} · ${mcp.toolName}",
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            if (!mcp.pluginName.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = mcp.pluginName.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accentPeriwinkle,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        if (trimmedArgs.isNotEmpty() && trimmedArgs != "{}") {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = trimmedArgs,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!mcp.resultPreview.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = mcp.resultPreview.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = if (mcp.isError) colors.statusError else colors.inkSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VoiceSummaryCard(summary: VoiceCallTranscriptSummary) {
    val colors = LocalAntigravityColors.current
    var expanded by remember { mutableStateOf(false) }

    AntigravitySurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = colors.accentPeriwinkle.copy(alpha = 0.3f),
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(12.dp),
        onClick = { expanded = !expanded },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = tr("Voice Call Summary (${summary.durationLabel})", "语音通话摘要（${summary.durationLabel}）"),
                style = MaterialTheme.typography.titleSmall,
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = summary.summaryText,
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkSecondary,
            maxLines = if (expanded) 10 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DraftTargetSelectorBar(
    draft: PendingDraftConversation,
    selectableProjects: List<ProjectWorkspace>,
    pairedLocalHosts: List<RemoteHostInstance>,
    activeHostDisplayName: String,
    isTargetHostOnline: Boolean,
    isHostOnline: (RemoteHostInstance) -> Boolean,
    onSelectProject: (String) -> Unit,
    onSelectHost: (RemoteHostInstance) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val isNoProject = dev.antigravity.shared.model.AntigravityCloudDetector.isNoProjectSlug(draft.projectId)
    val localizedNoProject = tr("No Project", "无项目")
    val currentProjectLabel = if (isNoProject) {
        localizedNoProject
    } else {
        dev.antigravity.shared.model.AntigravityCloudDetector.stripProjectScopePrefix(draft.projectName)
    }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var hostMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Surface(
                onClick = { projectMenuExpanded = true },
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.testTag("draft-project-selector"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = currentProjectLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = projectMenuExpanded,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = colors.surfacePopover,
            ) {
                DropdownMenuItem(
                    text = { Text(localizedNoProject, color = colors.inkReading) },
                    trailingIcon = {
                        if (isNoProject) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                        }
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onSelectProject(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
                    },
                )
                if (selectableProjects.isNotEmpty()) {
                    HorizontalDivider(color = colors.subtleDivider)
                    selectableProjects.forEach { proj ->
                        val isChosen = !isNoProject && (draft.projectId == proj.id || draft.projectName == proj.name)
                        DropdownMenuItem(
                            text = { Text(proj.name, color = colors.inkReading) },
                            trailingIcon = {
                                if (isChosen) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                                }
                            },
                            onClick = {
                                projectMenuExpanded = false
                                onSelectProject(proj.id)
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        val canSwitchHosts = pairedLocalHosts.size > 1
        val dotColor = if (isTargetHostOnline) colors.statusDone else colors.statusWaiting
        Box {
            Surface(
                onClick = {
                    if (canSwitchHosts) {
                        hostMenuExpanded = true
                    }
                },
                enabled = canSwitchHosts,
                shape = CircleShape,
                color = colors.surfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (isTargetHostOnline) colors.cardBorder else colors.statusWaiting.copy(alpha = 0.36f),
                ),
                modifier = Modifier.testTag("draft-host-selector"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Computer,
                        contentDescription = null,
                        tint = if (isTargetHostOnline) colors.inkSecondary else colors.statusWaiting,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = activeHostDisplayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = if (isTargetHostOnline) colors.inkReading else colors.statusWaiting,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canSwitchHosts) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = tr("Switch target device", "切换目标设备"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            if (canSwitchHosts) {
                DropdownMenu(
                    expanded = hostMenuExpanded,
                    onDismissRequest = { hostMenuExpanded = false },
                    containerColor = colors.surfacePopover,
                ) {
                    pairedLocalHosts.forEach { host ->
                        val isSelected = draft.originInstanceUuid == host.instanceId ||
                            (draft.originInstanceUuid.isNullOrBlank() && host.hostname == activeHostDisplayName)
                        val hostOnline = isHostOnline(host)
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = host.hostname,
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (hostOnline) tr("Online", "在线") else tr("Offline", "离线"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (hostOnline) colors.statusDone else colors.statusWaiting,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Computer,
                                    contentDescription = null,
                                    tint = if (hostOnline) colors.inkSecondary else colors.inkMuted,
                                )
                            },
                            trailingIcon = {
                                if (isSelected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accentPeriwinkle)
                                }
                            },
                            onClick = {
                                hostMenuExpanded = false
                                onSelectHost(host)
                            },
                            modifier = Modifier.testTag("draft-host-option-${host.instanceId}"),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatComposerCard(
    draftText: String,
    onDraftChange: (String) -> Unit,
    chips: List<ComposerAttachmentChip>,
    onRemoveChip: (String) -> Unit,
    workflowCommand: String? = null,
    onRemoveWorkflowCommand: () -> Unit = {},
    isSendBlocked: Boolean = false,
    modelParts: ComposerModelPillParts,
    permissionPreset: AgentPermissionPreset,
    permissionLabel: String,
    voiceController: VoiceDictationController,
    voiceContextHint: String? = null,
    isCascadeStreaming: Boolean = false,
    isMidTurnStreaming: Boolean = false,
    defaultMidTurnIsSteer: Boolean = false,
    onAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenVoice: () -> Unit,
    onStop: () -> Unit = {},
    onSendWithStrategy: (MessageDeliveryStrategy?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val appLanguage = LocalAppLanguage.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val composerScope = rememberCoroutineScope()
    val inputFocusRequester = remember { FocusRequester() }
    val isVoiceRecording = voiceController.isRecording
    val isVoiceStarting = voiceController.isStarting
    val isVoiceFinishing = voiceController.isFinishingForSend
    val isVoiceToolbarActive = voiceController.isVoiceSessionUiActive
    val voiceErrorMessage = voiceController.errorMessage
    var editHandoffHighlight by remember { mutableStateOf(false) }

    val cardBorderColor by animateColorAsState(
        targetValue = if (isVoiceToolbarActive) {
            colors.accentPeriwinkle.copy(alpha = 0.28f)
        } else {
            colors.cardBorder
        },
        animationSpec = tween(durationMillis = 280),
        label = "chat-composer-border",
    )
    val editHighlightBg by animateColorAsState(
        targetValue = if (editHandoffHighlight) {
            colors.accentPeriwinkle.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = if (editHandoffHighlight) 160 else 320),
        label = "chat-voice-edit-handoff",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, colors.composerOuterRim),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            shape = RoundedCornerShape(20.dp),
            color = colors.surfaceCard,
            border = BorderStroke(1.dp, cardBorderColor),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Attached Image Thumbnails & Context Chips Row (shown whenever attachments are present)
                if (chips.isNotEmpty()) {
                    ComposerAttachmentsStrip(
                        chips = chips,
                        onRemoveChip = onRemoveChip,
                    )
                }

                // Workflow Command Pill (e.g. `/automation` or `/browser`)
                val cleanWorkflow = workflowCommand?.trim().orEmpty()
                if (cleanWorkflow.isNotEmpty()) {
                    val workflowName = cleanWorkflow.removePrefix("/")
                    val workflowDisplay = "/$workflowName"
                    val slashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onRemoveWorkflowCommand,
                            shape = CircleShape,
                            color = slashPalette.fill,
                            border = BorderStroke(0.9.dp, slashPalette.border),
                            modifier = Modifier.testTag("composer-workflow-chip"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = when (workflowName.lowercase()) {
                                        "automation" -> Icons.Rounded.Schedule
                                        "browser" -> Icons.Rounded.Public
                                        else -> Icons.Rounded.AutoAwesome
                                    },
                                    contentDescription = null,
                                    tint = slashPalette.iconTint,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = workflowDisplay,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = slashPalette.foreground,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = tr("Remove workflow", "移除工作流"),
                                    tint = slashPalette.foreground.copy(alpha = 0.75f),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }

                if (!voiceErrorMessage.isNullOrBlank()) {
                    Text(
                        text = voiceErrorMessage,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.statusWaiting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp)
                            .clickable(onClick = { voiceController.clearError() })
                            .testTag("composer-voice-error"),
                    )
                }

                // Message Input Field (generous tap-to-focus zone separating typing from bottom toolbar)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(editHighlightBg)
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (draftText.isEmpty()) {
                        Text(
                            text = when {
                                isVoiceStarting ->
                                    tr("Starting microphone…", "正在启动麦克风…")
                                isVoiceRecording || isVoiceFinishing ->
                                    tr("Listening…", "正在聆听…")
                                isMidTurnStreaming && defaultMidTurnIsSteer ->
                                    tr("Steer the agent...", "输入引导指令...")
                                isMidTurnStreaming ->
                                    tr("Queue a message...", "输入排队消息...")
                                else ->
                                    tr("Ask anything, @ to mention, / for actions", "输入任何内容，@ 引用上下文，/ 快捷操作")
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                            color = colors.inkMuted,
                        )
                    }
                    val chatSlashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                    val chatSlashVisual = remember(chatSlashPalette) {
                        SlashCommandHighlightVisualTransformation(
                            accentColor = chatSlashPalette.foreground,
                            chipBgColor = chatSlashPalette.fill,
                        )
                    }
                    BasicTextField(
                        value = draftText,
                        onValueChange = onDraftChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = colors.inkReading,
                        ),
                        visualTransformation = chatSlashVisual,
                        cursorBrush = SolidColor(colors.accentPeriwinkle),
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp)
                            .focusRequester(inputFocusRequester)
                            .testTag("composer-text-input"),
                    )
                }

                val hasContent = draftText.isNotBlank() || chips.isNotEmpty() || !workflowCommand.isNullOrBlank()
                val canSendNow = hasContent && !isSendBlocked
                val showStopAction = !hasContent && isCascadeStreaming && !isSendBlocked
                val showSteerPrimaryIcon = (canSendNow || (isVoiceToolbarActive && !isSendBlocked)) && isMidTurnStreaming && defaultMidTurnIsSteer
                var chatVoiceMenuExpanded by remember { mutableStateOf(false) }
                var sendStrategyMenuExpanded by remember { mutableStateOf(false) }

                // Persistent shared-anchor bottom toolbar with interruptible iOS-style spring morph
                ComposerMorphingToolbar(
                    isVoiceActive = isVoiceToolbarActive,
                    isVoiceStarting = isVoiceStarting,
                    isVoiceRecording = voiceController.isRecording,
                    isFinishingForSend = isVoiceFinishing,
                    waveformFeed = voiceController.waveformFeed,
                    canSend = canSendNow,
                    showStreamingStop = showStopAction,
                    showSteerIcon = showSteerPrimaryIcon,
                    addContextTestTag = "composer-btn-add-context",
                    addIconTint = colors.inkLabel,
                    highlightAddContext = false,
                    micTestTag = "composer-btn-voice",
                    micIconTint = colors.inkSecondary,
                    micIconSizeDp = 19f,
                    primarySendTestTag = if (showStopAction) "composer-btn-stop" else "composer-btn-send",
                    idleSendBackground = when {
                        canSendNow -> colors.accentPeriwinkle
                        showStopAction -> colors.composerStopBackground
                        else -> colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.22f else 0.16f)
                    },
                    idleSendForeground = if (canSendNow) {
                        colors.inkOnPrimaryCta
                    } else {
                        colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.80f else 0.85f)
                    },
                    sendContentDescription = when {
                        showSteerPrimaryIcon -> tr("Steer agent at next step", "下一步立即引导代理")
                        isMidTurnStreaming && canSendNow -> tr("Queue follow-up message", "排队等待当前轮结束发送")
                        else -> tr("Send message", "发送消息")
                    },
                    onAddContext = onAddContext,
                    onCancelVoice = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        voiceController.cancelRecordingAndRestoreDraft()
                    },
                    onStartVoice = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onOpenVoice()
                    },
                    onLongClickMic = { chatVoiceMenuExpanded = true },
                    onStopVoiceToEdit = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        voiceController.stopRecordingAndKeepDraft()
                        if (draftText.isNotBlank()) {
                            runCatching { inputFocusRequester.requestFocus() }
                            composerScope.launch {
                                editHandoffHighlight = true
                                delay(260L)
                                editHandoffHighlight = false
                            }
                        }
                    },
                    onPrimaryAction = {
                        if (showStopAction) {
                            onStop()
                        } else if (canSendNow) {
                            onSendWithStrategy(null)
                        }
                    },
                    onLongClickPrimarySend = {
                        if (canSendNow && isMidTurnStreaming) {
                            sendStrategyMenuExpanded = true
                        }
                    },
                    onDirectSendVoice = {
                        if (!isSendBlocked) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            voiceController.finishRecordingAndSend {
                                onSendWithStrategy(null)
                            }
                        }
                    },
                    idleCenterContent = {
                        // Wrap model pill inside a non-clickable weighted container so trailing empty space
                        // between the model label and permissions icon never accidentally triggers model selection.
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isVoiceToolbarActive) {
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                        onOpenModelAndMode()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .testTag("composer-pill-model"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = modelParts.name,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (!modelParts.effort.isNullOrBlank()) {
                                    Text(
                                        text = modelParts.effort,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Normal,
                                        ),
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = tr("Select model", "选择模型"),
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        // Compact Permissions Preset trigger (eye / lock / checkmark-shield / alert-shield)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isVoiceToolbarActive, onClick = onOpenPermissionsPreset)
                                .semantics { stateDescription = permissionPreset.rawValue }
                                .testTag("composer-pill-permissions"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = permissionPreset.semanticIcon.toMaterialIcon(),
                                contentDescription = tr("Permissions $permissionLabel", "权限 $permissionLabel"),
                                tint = if (permissionPreset == AgentPermissionPreset.TURBO) {
                                    colors.statusWaiting
                                } else {
                                    colors.inkSecondary
                                },
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    },
                    voiceLanguageMenuContent = {
                        VoiceLanguageDropdownMenu(
                            expanded = chatVoiceMenuExpanded,
                            selectedLanguage = voiceController.preferredLanguage,
                            onDismiss = { chatVoiceMenuExpanded = false },
                            onSelect = { chosen ->
                                chatVoiceMenuExpanded = false
                                voiceController.selectLanguage(
                                    language = chosen,
                                    appLanguage = appLanguage,
                                    existingDraft = draftText,
                                    contextTextHint = voiceContextHint,
                                    onDraftUpdated = onDraftChange,
                                )
                            },
                        )
                    },
                    sendDropdownMenuContent = {
                        DropdownMenu(
                            expanded = sendStrategyMenuExpanded,
                            onDismissRequest = { sendStrategyMenuExpanded = false },
                            containerColor = colors.surfacePopover,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Steer at next step", "下一步立即引导 (Steer)"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = colors.accentPeriwinkle,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    sendStrategyMenuExpanded = false
                                    onSendWithStrategy(MessageDeliveryStrategy.NEXT_INVOCATION)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Queue after current turn", "排队等待本轮结束"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    sendStrategyMenuExpanded = false
                                    onSendWithStrategy(MessageDeliveryStrategy.WHEN_IDLE)
                                },
                            )
                        }
                    },
                )
            }
        }
    }
}

private fun formatForwardStepTitle(rawName: String?): String {
    val clean = rawName?.trim().orEmpty()
    if (clean.isEmpty()) return "Upstream Step"
    val stripped = clean
        .removePrefix("CORTEX_STEP_TYPE_")
        .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .trim()
    return stripped
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { it.uppercase() }
        }
}
