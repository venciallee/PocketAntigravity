package dev.antigravity.android.ui.home

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.ComposerMorphingToolbar
import dev.antigravity.android.ui.chat.SlashCommandHighlightVisualTransformation
import dev.antigravity.android.ui.chat.resolvePromptCapsuleColors
import dev.antigravity.shared.model.PromptCapsuleKind
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Public
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.MentionAutocompletePopup
import dev.antigravity.android.ui.chat.SlashCommandAutocompletePopup
import dev.antigravity.android.ui.chat.VoiceLanguageDropdownMenu
import dev.antigravity.android.ui.chat.formatComposerModelPillParts
import dev.antigravity.android.ui.chat.rememberVoiceDictationController
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.WorkspaceAndAutomationStore
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UE01_AGENTS_HOME (`and-new.png`): Native Material 3 New Conversation Home with top hamburger,
 * host switcher pill, search action, centered greeting, needs-approval banner, and bottom
 * project-scoped composer card.
 */
@Composable
fun AgentsHomeScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenSidebar: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenAddContext: () -> Unit = {},
    onOpenModelPicker: () -> Unit = {},
    onOpenPermissionsPreset: (Boolean) -> Unit = {},
    onOpenSlashMenu: () -> Unit = {},
    onOpenVoiceMode: () -> Unit = {},
    onOpenCustomizations: () -> Unit = {},
    onOpenReSignIn: () -> Unit = {},
    onExitDemoMode: () -> Unit = {},
    composerDraftOverride: String? = null,
    highlightAddContextButton: Boolean = false,
    highlightPermissionsPill: Boolean = false,
    showGreeting: Boolean = true,
    showNeedsApprovalBanner: Boolean = true,
    showSearchAction: Boolean = true,
    showHostChevron: Boolean = true,
    initialSearchOpen: Boolean = false,
    sendScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val homeDraftInputText by remember(coordinator) {
        coordinator.chatState.map { it.homeDraftInputText }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.homeDraftInputText },
    )
    val composerWorkflowCommand by remember(coordinator) {
        coordinator.chatState.map { it.composerWorkflowCommand }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.composerWorkflowCommand },
    )
    val hasFailedSend by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.isNotEmpty() },
    )
    val unsentLocalDraftIds by remember(coordinator) {
        combine(coordinator.chatState, coordinator.syncState) { _, sync ->
            sync.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.syncState.value.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        },
    )
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope

    var hostMenuExpanded by remember { mutableStateOf(false) }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var branchMenuExpanded by remember { mutableStateOf(false) }
    var isSearchOpen by rememberSaveable(initialSearchOpen) { mutableStateOf(initialSearchOpen) }
    var isApprovalsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var overrideDraftText by rememberSaveable(composerDraftOverride) {
        mutableStateOf(composerDraftOverride ?: "")
    }
    val draftText = if (composerDraftOverride != null) overrideDraftText else homeDraftInputText
    fun updateHomeDraft(updated: String) {
        if (composerDraftOverride != null) {
            overrideDraftText = updated
        } else {
            coordinator.chatStore.setHomeDraftInputText(updated)
        }
    }
    var selectedBranchLabel by rememberSaveable { mutableStateOf("Repo default") }

    val hostScope = connectionState.selectedHostScope
    val pairedLocalHosts = remember(connectionState.knownHosts) {
        connectionState.knownHosts
            .filter {
                it.instanceId != "unpaired" &&
                    it.instanceId != "antigravity-cloud" &&
                    !it.hostname.equals("cloud", ignoreCase = true)
            }
            .distinctBy { it.instanceId }
    }

    val allProjects = remember(
        workspaceState.projects,
        syncState.projects,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        (workspaceState.projects + syncState.projects)
            .distinctBy { it.id }
            .filter { project ->
                !project.isNoProject && coordinator.projectMatchesHostScope(project, hostScope)
            }
    }
    val isExplicitNoProjectSelected = AntigravityCloudDetector.isExplicitNoProjectSelection(
        workspaceState.selectedProjectId,
    )
    val isCloudOnlyOnline = !coordinator.isVerificationMode && connectionState.isCloudOnlyOnline
    val selectedProject = remember(
        allProjects,
        workspaceState.selectedProjectId,
        hostScope,
        isExplicitNoProjectSelected,
        isCloudOnlyOnline,
    ) {
        if (isExplicitNoProjectSelected) {
            null
        } else {
            allProjects.firstOrNull { it.id == workspaceState.selectedProjectId }
                ?: when {
                    hostScope is AgentsHostFilterScope.AntigravityCloud ||
                        (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline) ->
                        allProjects.firstOrNull { it.runtime == ProjectRuntimeTarget.CLOUD }
                    else ->
                        allProjects.firstOrNull { it.runtime != ProjectRuntimeTarget.CLOUD }
                            ?: allProjects.firstOrNull()
                }
        }
    }
    val isCloudScopedForProjectPlaceholder = hostScope is AgentsHostFilterScope.AntigravityCloud ||
        (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline)
    val isShowingProjectLoadingPlaceholder = selectedProject == null &&
        !isExplicitNoProjectSelected &&
        !coordinator.isVerificationMode &&
        syncState.isRefreshing &&
        !(isCloudScopedForProjectPlaceholder && syncState.lastSyncedAtEpochMs > 0L)
    val selectedProjectName = when {
        isExplicitNoProjectSelected -> tr("No Project", "无项目")
        selectedProject != null -> selectedProject.name
        isShowingProjectLoadingPlaceholder -> tr("Loading...", "加载中…")
        !coordinator.isVerificationMode -> tr("No Project", "无项目")
        else -> "ledger-svc"
    }
    val isSelectedProjectCloud = selectedProject?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
        ?: (hostScope is AgentsHostFilterScope.AntigravityCloud ||
            (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline))
    LaunchedEffect(selectedProject?.id, hostScope, isExplicitNoProjectSelected) {
        if (isExplicitNoProjectSelected) {
            if (workspaceState.selectedProjectId != AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME) {
                coordinator.workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = hostScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return@LaunchedEffect
        }
        val targetProject = selectedProject
        if (targetProject != null && workspaceState.selectedProjectId != targetProject.id) {
            coordinator.workspaceStore.selectProject(
                projectId = targetProject.id,
                hostScope = hostScope,
                persist = false,
                isFallback = true,
            )
        }
    }
    val isConnectingToHost = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        connectionState.isDeviceNetworkReachable &&
        !connectionState.isConnected &&
        !(hostScope is AgentsHostFilterScope.AntigravityCloud && connectionState.isCloudOnline && !connectionState.requiresCloudSignIn) &&
        (connectionState.isConnecting || connectionState.lifecyclePhase is ConnectionLifecyclePhase.Connecting)

    val isHostOnline = remember(hostScope, connectionState) {
        connectionState.isHostScopeOnline(hostScope)
    }

    val hostDisplayName = remember(hostScope, connectionState, pairedLocalHosts, isHostOnline, isConnectingToHost, isCloudOnlyOnline, lang, coordinator.isVerificationMode) {
        if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !connectionState.isDeviceNetworkReachable) {
            return@remember lang.t("No Network", "无网络")
        }
        when (hostScope) {
            AgentsHostFilterScope.AntigravityCloud -> {
                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isConnectingToHost && !isHostOnline) {
                    lang.t("Cloud · Offline", "云端 · 离线")
                } else {
                    lang.t("Cloud", "云端")
                }
            }
            is AgentsHostFilterScope.LocalHost -> {
                val baseName = hostScope.name.ifBlank { lang.t("Desktop", "桌面设备") }
                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isConnectingToHost && !isHostOnline) {
                    lang.t("$baseName · Offline", "$baseName · 离线")
                } else {
                    baseName
                }
            }
            AgentsHostFilterScope.AllHosts -> {
                if (coordinator.isVerificationMode) {
                    connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
                } else if (connectionState.hasPairedBackend) {
                    if (!isConnectingToHost && isCloudOnlyOnline) {
                        lang.t("Cloud Only", "仅云端")
                    } else if (pairedLocalHosts.size > 1) {
                        if (isConnectingToHost || isHostOnline) {
                            lang.t("All Hosts", "全部主机")
                        } else {
                            lang.t("All Hosts · Offline", "全部主机 · 离线")
                        }
                    } else {
                        val activeName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
                        if (isConnectingToHost || isHostOnline) {
                            activeName
                        } else {
                            lang.t("$activeName · Offline", "$activeName · 离线")
                        }
                    }
                } else {
                    lang.t("Desktop", "桌面设备")
                }
            }
        }
    }

    val hostDotColor = when (hostScope) {
        AgentsHostFilterScope.AntigravityCloud -> if (isHostOnline) colors.accentPeriwinkle else colors.statusError
        AgentsHostFilterScope.AllHosts -> when {
            isCloudOnlyOnline -> colors.accentPeriwinkle
            isHostOnline -> colors.statusDone
            else -> colors.statusError
        }
        is AgentsHostFilterScope.LocalHost -> if (isHostOnline) colors.statusDone else colors.statusError
    }

    val scopedSummaries = remember(
        syncState.summaries,
        unsentLocalDraftIds,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        syncState.summaries.filter {
            it.cascadeId !in unsentLocalDraftIds &&
                coordinator.summaryMatchesHostScope(it, hostScope)
        }
    }

    val waitingApprovalSummaries = remember(scopedSummaries) {
        scopedSummaries.filter {
            !it.isArchived && (it.pendingInteractionTitle != null || it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED)
        }
    }

    val voiceController = rememberVoiceDictationController()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val modelPillParts = formatComposerModelPillParts(
        model = settingsState.selectedModel,
        selectedEffort = settingsState.selectedEffort,
    )
    val activePermissionPreset = settingsState.effectivePermissionPresetFor(
        cascadeId = null,
        isRemote = isSelectedProjectCloud,
    )
    val permissionLabel = activePermissionPreset.localizedTitle(lang)

    var isSlashPopupDismissed by remember { mutableStateOf(false) }
    var isSlashPopupForced by remember { mutableStateOf(false) }
    var isMentionPopupDismissed by remember { mutableStateOf(false) }
    var isAddContextOverlayOpen by remember { mutableStateOf(false) }
    var mentionBrowseFilter by remember { mutableStateOf<dev.antigravity.shared.model.MentionBrowseCategory?>(null) }
    var mentionHostSearchResult by remember { mutableStateOf(dev.antigravity.shared.model.WorkspaceFileSearchResult.empty) }
    var isSearchingMentionHostFiles by remember { mutableStateOf(false) }
    var homeComposerHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        dev.antigravity.shared.model.MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    val homeSlashMatches = remember(
        draftText,
        composerDraftOverride,
        isSlashPopupDismissed,
        isSlashPopupForced,
        isSelectedProjectCloud,
        settingsState.customizations,
        settingsState.hasLiveCustomizationsCatalog,
        connectionState.hasPairedBackend,
        connectionState.isConnected,
    ) {
        if (composerDraftOverride != null || isSlashPopupDismissed) {
            emptyList()
        } else if (isSlashPopupForced) {
            coordinator.filteredSlashCommands(
                draft = "/",
                isRemoteAgent = isSelectedProjectCloud,
                isNewConversation = true,
            )
        } else {
            coordinator.filteredSlashCommands(
                draft = draftText,
                isRemoteAgent = isSelectedProjectCloud,
                isNewConversation = true,
            )
        }
    }

    val homeMentionContext = remember(draftText, composerDraftOverride, isMentionPopupDismissed, homeSlashMatches) {
        if (composerDraftOverride != null || isMentionPopupDismissed || homeSlashMatches.isNotEmpty()) {
            null
        } else {
            dev.antigravity.shared.model.MentionContextEngine.activeMentionContext(draftText)
        }
    }

    fun handleHomeClientSlashAction(cmd: SlashCommandItem): Boolean {
        if (cmd.executionKind != SlashCommandExecutionKind.CLIENT_ACTION) return false
        updateHomeDraft("")
        isSlashPopupDismissed = false
        when (cmd.command.lowercase()) {
            "/model" -> onOpenModelPicker()
            "/permissions" -> onOpenPermissionsPreset(isSelectedProjectCloud)
            "/new" -> coordinator.workspaceStore.clearComposerChips()
            else -> return false
        }
        return true
    }

    fun submitHomePrompt() {
        voiceController.stopRecording()
        val latestDraft = if (composerDraftOverride != null) {
            overrideDraftText
        } else {
            coordinator.chatState.value.homeDraftInputText
        }
        val rawText = latestDraft.trim()
        val workflowPrefix = coordinator.chatState.value.composerWorkflowCommand?.trim().orEmpty()
        val attachments = workspaceState.attachedComposerChips
        if (rawText.isEmpty() && attachments.isEmpty() && workflowPrefix.isEmpty()) return
        val text = when {
            workflowPrefix.isEmpty() -> rawText
            rawText.isEmpty() -> workflowPrefix
            rawText.startsWith(workflowPrefix, ignoreCase = true) -> rawText
            else -> "$workflowPrefix $rawText"
        }
        if (workflowPrefix.isEmpty()) {
            val clientAction = SlashCommandItem.matchImmediateClientAction(text)
            if (clientAction != null && handleHomeClientSlashAction(clientAction)) {
                return
            }
        }
        coordinator.chatStore.setComposerWorkflowCommand(null)
        if (coordinator.isVerificationMode) {
            updateHomeDraft("")
            coordinator.workspaceStore.clearComposerChips()
            coordinator.chatStore.setActiveCascade("cas-rate-limiter")
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.sendMessage(
                        cascadeId = "cas-rate-limiter",
                        message = text,
                        attachments = attachments,
                        modelId = settingsState.selectedModelId,
                        effort = settingsState.selectedEffort,
                        mode = settingsState.selectedMode,
                        agentPersona = settingsState.selectedAgentPersona,
                        isCloud = isSelectedProjectCloud,
                        permissionPreset = activePermissionPreset,
                        isOptimisticDraft = false,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            onOpenConversation("cas-rate-limiter")
            return
        }
        val titleCandidate = text.take(48).ifBlank { attachments.firstOrNull()?.label ?: "New Conversation" }
        val targetProjectSlug = selectedProject?.id ?: if (isSelectedProjectCloud) {
            "cloud:${AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
        } else {
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val targetOriginUuid = if (isSelectedProjectCloud) {
            selectedProject?.originInstanceUuid
        } else {
            selectedProject?.originInstanceUuid
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
                ?: connectionState.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
        }
        val targetOriginHostName = if (isSelectedProjectCloud) {
            "Antigravity"
        } else {
            selectedProject?.hostName?.takeIf { it.isNotBlank() && it != "Cloud" }
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.activeHost?.hostname
        }
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = selectedProject?.workspaceUri.orEmpty(),
            projectSlug = targetProjectSlug,
            title = titleCandidate,
            isCloud = isSelectedProjectCloud,
            cloudProjectId = selectedProject?.cloudProjectId,
            originInstanceUuid = targetOriginUuid,
            originHostName = targetOriginHostName,
            branchName = selectedProject?.activeBranch,
            localProjectId = if (isSelectedProjectCloud) null else selectedProject?.localProjectId,
        )
        updateHomeDraft("")
        coordinator.workspaceStore.clearComposerChips()
        // Navigate to the newly created draft BEFORE launching `sendMessage` so a fast `StartCascade`
        // migration on the background thread cannot be overwritten back to `draftId` by `openConversation`.
        onOpenConversation(draftId)
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = draftId,
                    message = text,
                    workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                    attachments = attachments,
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = isSelectedProjectCloud,
                    cloudProjectId = selectedProject?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = targetOriginUuid,
                    isOptimisticDraft = true,
                    localProjectId = if (isSelectedProjectCloud) null else selectedProject?.localProjectId,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText / Durable Outbox
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top bar: Hamburger · Bounded Centered Host Pill · Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .antigravityDismissKeyboardOnTap()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onOpenSidebar,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-sidebar"),
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = tr("Open sidebar", "打开侧边栏"),
                            tint = colors.inkReading,
                            modifier = Modifier.size(24.dp),
                        )
                        if (hasFailedSend) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.statusError)
                                    .testTag("sidebar-trigger-failed-dot"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box {
                        var lastPassiveRecoveryAtMs by remember { mutableStateOf(0L) }
                        Surface(
                            onClick = {
                                hostMenuExpanded = true
                                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend) {
                                    val nowMs = currentTimeMillis()
                                    val shouldAccelerateBackoff =
                                        connectionState.lifecyclePhase is ConnectionLifecyclePhase.OfflineBackoff &&
                                            connectionState.isDeviceNetworkReachable &&
                                            !connectionState.requiresCloudSignIn &&
                                            !connectionState.isConnecting &&
                                            (nowMs - lastPassiveRecoveryAtMs) >= 3_000L
                                    if (shouldAccelerateBackoff) {
                                        lastPassiveRecoveryAtMs = nowMs
                                    }
                                    scope.launch {
                                        try {
                                            if (shouldAccelerateBackoff) {
                                                coordinator.reconnectNow()
                                            } else {
                                                coordinator.refreshAvailableRelayHostsIfStale(
                                                    minIntervalMs = 5_000L,
                                                    verifyEndToEnd = false,
                                                )
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort live host status refresh when opening switcher.
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .semantics {
                                    stateDescription = when {
                                        isConnectingToHost -> lang.t("Connecting", "连接中")
                                        !coordinator.isVerificationMode &&
                                            connectionState.hasPairedBackend &&
                                            !connectionState.isDeviceNetworkReachable -> lang.t("No Network", "无网络")
                                        !coordinator.isVerificationMode &&
                                            connectionState.hasPairedBackend &&
                                            !isHostOnline -> lang.t("Offline", "离线")
                                        else -> lang.t("Online", "在线")
                                    }
                                }
                                .testTag("host-switcher-pill"),
                            shape = RoundedCornerShape(100.dp),
                            color = colors.surfaceCard,
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isConnectingToHost) {
                                    CircularProgressIndicator(
                                        strokeWidth = 1.8.dp,
                                        color = colors.accentPeriwinkle,
                                        modifier = Modifier
                                            .size(10.dp)
                                            .testTag("host-switcher-loading-indicator"),
                                    )
                                } else {
                                    StatusDot(
                                        color = hostDotColor,
                                        size = 8.dp,
                                        glow = false,
                                    )
                                }
                                Text(
                                    text = hostDisplayName,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (showHostChevron) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = tr("Switch host", "切换主机"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = hostMenuExpanded,
                            onDismissRequest = { hostMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            if (!coordinator.isVerificationMode && connectionState.hasPairedBackend) {
                                if (!isHostOnline && !isConnectingToHost) {
                                    var menuRemainingSec by remember(hostMenuExpanded, connectionState.nextReconnectAtEpochMs) {
                                        mutableStateOf(
                                            connectionState.nextReconnectAtEpochMs?.let { nextAt ->
                                                ceil((nextAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                            },
                                        )
                                    }
                                    LaunchedEffect(hostMenuExpanded, connectionState.nextReconnectAtEpochMs) {
                                        val targetAt = connectionState.nextReconnectAtEpochMs ?: return@LaunchedEffect
                                        var rem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                        menuRemainingSec = rem
                                        while (hostMenuExpanded && rem > 0) {
                                            delay(1_000L)
                                            val wallRem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                            rem = minOf(rem - 1, wallRem).coerceAtLeast(0)
                                            menuRemainingSec = rem
                                        }
                                    }
                                    val isZh = (lang == AppLanguage.ZH_HANS)
                                    val offlineReason = ConnectionPowerPolicy.formatConciseOfflineReason(
                                        isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
                                        requiresCloudSignIn = connectionState.requiresCloudSignIn,
                                        errorText = connectionState.errorText,
                                        isChinese = isZh,
                                    )
                                    val retrySuffix = if (connectionState.isDeviceNetworkReachable && !connectionState.requiresCloudSignIn) {
                                        val remSec = menuRemainingSec
                                            ?: (connectionState.lifecyclePhase as? ConnectionLifecyclePhase.OfflineBackoff)?.let { phase ->
                                                ceil(phase.nextRetrySeconds).toInt()
                                            }
                                        remSec?.let {
                                            " · " + ConnectionPowerPolicy.formatRetryCountdownLabel(it, isChinese = isZh)
                                        }.orEmpty()
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = "$offlineReason$retrySuffix",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("host-menu-offline-reason"),
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (isHostOnline) {
                                                tr("Sync Now", "立即同步")
                                            } else if (connectionState.requiresCloudSignIn) {
                                                tr("Sign in with Google", "重新登录 Google")
                                            } else {
                                                tr("Reconnect Now", "立即重连")
                                            },
                                            color = colors.accentPeriwinkle,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                        )
                                    },
                                    onClick = {
                                        hostMenuExpanded = false
                                        if (!isHostOnline && connectionState.requiresCloudSignIn) {
                                            onOpenReSignIn()
                                            return@DropdownMenuItem
                                        }
                                        scope.launch {
                                            try {
                                                if (isHostOnline) {
                                                    coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
                                                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                                } else {
                                                    coordinator.reconnectNow()
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is reflected in connectionState.
                                            }
                                            if (coordinator.connectionState.value.requiresCloudSignIn) {
                                                onOpenReSignIn()
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("host-option-sync-now"),
                                )
                                HorizontalDivider(color = colors.subtleDivider)
                            }
                            val isAllHostsSelected = hostScope is AgentsHostFilterScope.AllHosts
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        tr("All Hosts (Cloud & Local)", "所有主机（云端与本地）"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isAllHostsSelected) Icons.Rounded.Layers else Icons.Outlined.Layers,
                                        contentDescription = null,
                                        tint = hostScopeMenuIconTint(colors = colors, isSelected = isAllHostsSelected),
                                    )
                                },
                                onClick = {
                                    hostMenuExpanded = false
                                    coordinator.selectHostScope(AgentsHostFilterScope.AllHosts)
                                },
                                modifier = Modifier
                                    .testTag("host-option-all")
                                    .semantics { selected = isAllHostsSelected },
                            )
                            val isCloudSelected = hostScope is AgentsHostFilterScope.AntigravityCloud
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        tr("Antigravity (Cloud)", "Antigravity（云端）"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isCloudSelected) Icons.Rounded.Cloud else Icons.Outlined.Cloud,
                                        contentDescription = null,
                                        tint = hostScopeMenuIconTint(colors = colors, isSelected = isCloudSelected),
                                    )
                                },
                                onClick = {
                                    hostMenuExpanded = false
                                    coordinator.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
                                },
                                modifier = Modifier
                                    .testTag("host-option-cloud")
                                    .semantics { selected = isCloudSelected },
                            )
                            pairedLocalHosts.forEach { host ->
                                val isSelectedHost = hostScope is AgentsHostFilterScope.LocalHost &&
                                    (hostScope.id == host.instanceId || hostScope.name == host.hostname)
                                val hostOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                host.hostname,
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val stateLabel = if (hostOnline) tr("Online", "在线") else tr("Offline", "离线")
                                            val versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, lang)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Text(
                                                    text = stateLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (hostOnline) colors.statusDone else colors.statusError,
                                                    maxLines = 1,
                                                )
                                                if (versionBadge != null) {
                                                    Text(
                                                        text = "·",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.inkMuted,
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Sell,
                                                            contentDescription = null,
                                                            tint = colors.inkMuted,
                                                            modifier = Modifier.size(11.dp),
                                                        )
                                                        Text(
                                                            text = versionBadge,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = FontFamily.Monospace,
                                                            ),
                                                            color = colors.inkSecondary,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        HostDeviceMenuIcon(
                                            isOnline = hostOnline,
                                            isSelected = isSelectedHost,
                                        )
                                    },
                                    onClick = {
                                        hostMenuExpanded = false
                                        coordinator.selectHostScope(
                                            AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname),
                                        )
                                    },
                                    modifier = Modifier
                                        .testTag("host-option-${host.instanceId}")
                                        .semantics { selected = isSelectedHost },
                                )
                            }
                        }
                    }
                }

                if (showSearchAction) {
                    IconButton(
                        onClick = { isSearchOpen = !isSearchOpen },
                        modifier = Modifier
                            .size(AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-search"),
                    ) {
                        Icon(
                            imageVector = if (isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = tr("Search conversations", "搜索会话"),
                            tint = colors.inkReading,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(AntigravityDesignTokens.MinTouchTarget))
                }
            }

            if (connectionState.isDemoMode) {
                Surface(
                    onClick = onExitDemoMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("home-demo-mode-banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatusDot(color = colors.accentPeriwinkle, size = 8.dp, glow = false)
                        Text(
                            text = tr(
                                "Offline Demo · Sample data",
                                "离线演示模式 · 本地示例数据",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = tr("Pair Host", "配对主机"),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.testTag("btn-exit-demo-mode"),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (shouldShowHomeCloudReauthBanner(
                    isVerificationMode = coordinator.isVerificationMode,
                    connectionState = connectionState,
                    isConnectingToHost = isConnectingToHost,
                )
            ) {
                Surface(
                    onClick = onOpenReSignIn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("home-google-reauth-banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceAmberTint,
                    border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatusDot(color = colors.statusWaiting, size = 8.dp, glow = false)
                        Text(
                            text = tr(
                                "Google sign-in session required. Tap to sign in.",
                                "需要登录 Google 会话，点击立即登录。",
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else if (!syncState.errorText.isNullOrBlank() &&
                syncState.errorText!!.contains("Cloud state sync failed")
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("home-cloud-sync-error-banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusDot(color = colors.statusError, size = 7.dp, glow = false)
                        Text(
                            text = tr(
                                syncState.errorText.orEmpty(),
                                "Antigravity 云端状态同步重试 3 次后失败，请点击重试或下拉刷新。",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Error state remains visible in syncState.errorText.
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("btn-home-cloud-sync-retry"),
                        ) {
                            Text(
                                text = tr("Retry", "重试"),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentPeriwinkle,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Center Greeting Canvas
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .antigravityDismissKeyboardOnTap(
                                    enabled = homeSlashMatches.isEmpty() && homeMentionContext == null,
                                )
                                .padding(horizontal = 32.dp)
                                .testTag("home-hero-canvas"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (showGreeting) {
                                val greetingDisplayName = if (coordinator.isVerificationMode) {
                                    connectionState.userDisplayName ?: "Alex"
                                } else {
                                    connectionState.userDisplayName
                                }
                                val heroGreetingText = remember(greetingDisplayName, lang) {
                                    UserGreetingFormatter.homeHeroGreeting(greetingDisplayName, language = lang)
                                }
                                val heroSubtitleText = remember(lang) {
                                    UserGreetingFormatter.homeHeroSubtitle(language = lang)
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = heroGreetingText,
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = 30.sp,
                                            lineHeight = 36.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.5).sp,
                                        ),
                                        color = colors.inkReading,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.testTag("home-greeting"),
                                    )
                                    Text(
                                        text = heroSubtitleText,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 15.sp,
                                            lineHeight = 20.sp,
                                            fontWeight = FontWeight.Normal,
                                        ),
                                        color = colors.inkSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.testTag("home-greeting-subtitle"),
                                    )
                                }
                            }
                        }

                        // Needs approval floating capsule directly above composer (hidden while `/` or `@` popup is open)
                        val firstWaitingSummary = waitingApprovalSummaries.firstOrNull()
                        if (homeSlashMatches.isEmpty() && homeMentionContext == null && showNeedsApprovalBanner && firstWaitingSummary != null) {
                            val approvalCount = waitingApprovalSummaries.size
                            val hasMultipleApprovals = approvalCount > 1
                            val needsApprovalText = tr("Needs approval", "待审批")
                            Surface(
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    if (hasMultipleApprovals) {
                                        isApprovalsSheetOpen = true
                                    } else {
                                        onOpenConversation(firstWaitingSummary.cascadeId)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 12.dp)
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("home-needs-approval-banner"),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                border = BorderStroke(1.dp, colors.cardBorder.copy(alpha = 0.72f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    StatusDot(
                                        color = colors.statusWaiting,
                                        size = 8.dp,
                                        glow = false,
                                    )
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(
                                                SpanStyle(
                                                    color = colors.statusWaiting,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                            ) {
                                                append(needsApprovalText)
                                            }
                                            withStyle(SpanStyle(color = colors.inkSecondary)) {
                                                append(" · ")
                                            }
                                            withStyle(
                                                SpanStyle(
                                                    color = colors.inkReading,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                            ) {
                                                append(coordinator.displayTitleForSummary(firstWaitingSummary))
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (hasMultipleApprovals) {
                                        Surface(
                                            shape = CircleShape,
                                            color = colors.statusWaiting.copy(alpha = 0.16f),
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                            modifier = Modifier.testTag("home-needs-approval-count"),
                                        ) {
                                            Text(
                                                text = "$approvalCount",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = colors.statusWaiting,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = tr("Show all approvals", "查看全部审批"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = tr("Open approval", "打开审批"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom New Conversation Composer Card (`and-new.png`)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .padding(bottom = 14.dp)
                                .onSizeChanged { size ->
                                    if (size.height > 0 && homeComposerHeightPx != size.height) {
                                        homeComposerHeightPx = size.height
                                    }
                                }
                                .testTag("home-composer-card"),
                            shape = RoundedCornerShape(24.dp),
                            color = colors.surfaceCard,
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Top project + branch row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(modifier = Modifier.weight(1f, fill = false)) {
                                val isNoProjectActive = isExplicitNoProjectSelected ||
                                    (selectedProject == null && !coordinator.isVerificationMode && !isShowingProjectLoadingPlaceholder)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { projectMenuExpanded = true }
                                        .padding(vertical = 2.dp)
                                        .testTag("home-project-picker"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = when {
                                            selectedProject == null -> Icons.Rounded.FolderOff
                                            isSelectedProjectCloud -> Icons.Rounded.Cloud
                                            else -> Icons.Rounded.Folder
                                        },
                                        contentDescription = when {
                                            selectedProject == null -> tr("No Project", "无项目")
                                            isSelectedProjectCloud -> tr("Cloud project", "云端项目")
                                            else -> tr("Local project", "本地项目")
                                        },
                                        tint = if (selectedProject != null && isSelectedProjectCloud) colors.accentPeriwinkle else colors.inkSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = selectedProjectName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                        color = colors.inkLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }

                                DropdownMenu(
                                    expanded = projectMenuExpanded,
                                    onDismissRequest = { projectMenuExpanded = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderOff,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        text = {
                                            Text(
                                                tr("No Project", "无项目"),
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailingIcon = {
                                            if (isNoProjectActive) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.accentPeriwinkle,
                                                )
                                            }
                                        },
                                        onClick = {
                                            projectMenuExpanded = false
                                            coordinator.selectProjectForCurrentScope(
                                                AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                                            )
                                        },
                                        modifier = Modifier.testTag("home-project-option-no-project"),
                                    )
                                    HorizontalDivider(
                                        color = colors.subtleDivider,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                    if (allProjects.isEmpty() && !coordinator.isVerificationMode) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (syncState.isRefreshing) {
                                                        tr("Syncing repositories...", "正在同步仓库…")
                                                    } else {
                                                        tr(
                                                            "No repositories on $hostDisplayName",
                                                            "$hostDisplayName 上暂无仓库",
                                                        )
                                                    },
                                                    color = colors.inkSecondary,
                                                )
                                            },
                                            enabled = false,
                                            onClick = {},
                                        )
                                        DropdownMenuItem(
                                            text = { Text(tr("Sync Repositories", "同步仓库"), color = colors.inkReading) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.accentPeriwinkle)
                                            },
                                            onClick = {
                                                projectMenuExpanded = false
                                                scope.launch {
                                                    try {
                                                        coordinator.refreshWorkspacesAndSummaries(
                                                            hostScope = hostScope,
                                                            skipRelayListRefresh = false,
                                                        )
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                        // Best-effort manual refresh; error state is tracked in syncStore.
                                                    }
                                                }
                                            },
                                        )
                                    } else {
                                        val localProjects = allProjects.filter { it.runtime != ProjectRuntimeTarget.CLOUD }
                                        val cloudProjects = allProjects.filter { it.runtime == ProjectRuntimeTarget.CLOUD }
                                        if (localProjects.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .testTag("home-project-section-local"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Computer,
                                                    contentDescription = null,
                                                    tint = colors.statusDone,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = tr("Local", "本地"),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.inkMuted,
                                                )
                                            }
                                            localProjects.forEach { project ->
                                                DropdownMenuItem(
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Folder,
                                                            contentDescription = null,
                                                            tint = colors.inkSecondary,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    },
                                                    text = {
                                                        Text(
                                                            project.name,
                                                            color = colors.inkReading,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        if (project.id == selectedProject?.id) {
                                                            Icon(
                                                                Icons.Rounded.Check,
                                                                contentDescription = null,
                                                                tint = colors.accentPeriwinkle,
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        projectMenuExpanded = false
                                                        coordinator.selectProjectForCurrentScope(project.id)
                                                    },
                                                    modifier = Modifier.testTag("home-project-option-${project.id}"),
                                                )
                                            }
                                        }
                                        if (localProjects.isNotEmpty() && cloudProjects.isNotEmpty()) {
                                            HorizontalDivider(
                                                color = colors.subtleDivider,
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                        }
                                        if (cloudProjects.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .testTag("home-project-section-cloud"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Cloud,
                                                    contentDescription = null,
                                                    tint = colors.accentPeriwinkle,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = tr("Cloud", "云端"),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.accentPeriwinkle.copy(alpha = 0.88f),
                                                )
                                            }
                                            cloudProjects.forEach { project ->
                                                DropdownMenuItem(
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Cloud,
                                                            contentDescription = null,
                                                            tint = colors.accentPeriwinkle.copy(alpha = 0.88f),
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    },
                                                    text = {
                                                        Text(
                                                            project.name,
                                                            color = colors.inkReading,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        if (project.id == selectedProject?.id) {
                                                            Icon(
                                                                Icons.Rounded.Check,
                                                                contentDescription = null,
                                                                tint = colors.accentPeriwinkle,
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        projectMenuExpanded = false
                                                        coordinator.selectProjectForCurrentScope(project.id)
                                                    },
                                                    modifier = Modifier.testTag("home-project-option-${project.id}"),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = selectedProject != null,
                                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180)),
                                exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = tween(150)),
                            ) {
                                Box {
                                    val localizedBranchLabel = when (selectedBranchLabel) {
                                        "Repo default" -> tr("Repo default", "仓库默认")
                                        "New worktree" -> tr("New worktree", "新建工作树")
                                        else -> selectedBranchLabel
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { branchMenuExpanded = true }
                                            .padding(vertical = 2.dp)
                                            .testTag("home-branch-picker"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountTree,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = localizedBranchLabel,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                            color = colors.inkLabel,
                                            maxLines = 1,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = branchMenuExpanded,
                                        onDismissRequest = { branchMenuExpanded = false },
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(16.dp),
                                    ) {
                                        listOf(
                                            "Repo default" to tr("Repo default", "仓库默认"),
                                            "main" to "main",
                                            "New worktree" to tr("New worktree", "新建工作树"),
                                        ).forEach { (branchKey, branchDisplay) ->
                                            DropdownMenuItem(
                                                text = { Text(branchDisplay, color = colors.inkReading) },
                                                onClick = {
                                                    branchMenuExpanded = false
                                                    selectedBranchLabel = branchKey
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Inner text input + bottom toolbar container (aligned with iOS ChatComposerView)
                        val homeInputFocusRequester = remember { FocusRequester() }
                        var homeEditHandoffHighlight by remember { mutableStateOf(false) }
                        val homeCardBorderColor by animateColorAsState(
                            targetValue = if (voiceController.isVoiceSessionUiActive) {
                                colors.accentPeriwinkle.copy(alpha = 0.28f)
                            } else {
                                colors.cardBorder
                            },
                            animationSpec = tween(durationMillis = 280),
                            label = "home-composer-border",
                        )
                        val homeEditHighlightBg by animateColorAsState(
                            targetValue = if (homeEditHandoffHighlight) {
                                colors.accentPeriwinkle.copy(alpha = 0.14f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(durationMillis = if (homeEditHandoffHighlight) 160 else 320),
                            label = "home-voice-edit-handoff",
                        )
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                            shape = RoundedCornerShape(20.dp),
                            color = colors.surfaceElevated.copy(alpha = if (colors.isDark) 0.65f else 0.55f),
                            border = BorderStroke(1.dp, homeCardBorderColor),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (workspaceState.attachedComposerChips.isNotEmpty()) {
                                    ComposerAttachmentsStrip(
                                        chips = workspaceState.attachedComposerChips,
                                        onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
                                    )
                                }

                                val cleanHomeWorkflow = composerWorkflowCommand?.trim().orEmpty()
                                if (cleanHomeWorkflow.isNotEmpty()) {
                                    val workflowName = cleanHomeWorkflow.removePrefix("/")
                                    val workflowDisplay = "/$workflowName"
                                    val homeSlashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            onClick = { coordinator.chatStore.setComposerWorkflowCommand(null) },
                                            shape = CircleShape,
                                            color = homeSlashPalette.fill,
                                            border = BorderStroke(0.9.dp, homeSlashPalette.border),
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
                                                    tint = homeSlashPalette.iconTint,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = workflowDisplay,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = homeSlashPalette.foreground,
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = tr("Remove workflow", "移除工作流"),
                                                    tint = homeSlashPalette.foreground.copy(alpha = 0.75f),
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                val placeholderCopy = tr(
                                    "Ask anything, @ to mention, / for actions",
                                    "随便问点什么，输入 @ 引用，/ 调用指令",
                                )

                                voiceController.errorMessage?.let { voiceErr ->
                                    Text(
                                        text = voiceErr,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = colors.statusWaiting,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { voiceController.clearError() }
                                            .testTag("home-voice-error"),
                                    )
                                }

                                val homeInputSlashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                                val homeSlashVisual = remember(homeInputSlashPalette) {
                                    SlashCommandHighlightVisualTransformation(
                                        accentColor = homeInputSlashPalette.foreground,
                                        chipBgColor = homeInputSlashPalette.fill,
                                    )
                                }
                                BasicTextField(
                                    value = draftText,
                                    onValueChange = { updated ->
                                        voiceController.handleUserDraftChanged(updated)
                                        updateHomeDraft(updated)
                                        isSlashPopupDismissed = false
                                        isSlashPopupForced = false
                                        isMentionPopupDismissed = false
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 42.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(homeEditHighlightBg)
                                        .padding(horizontal = 2.dp, vertical = 2.dp)
                                        .focusRequester(homeInputFocusRequester)
                                        .testTag("home-composer-input"),
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 16.sp,
                                        lineHeight = 22.sp,
                                        color = colors.inkReading,
                                    ),
                                    visualTransformation = homeSlashVisual,
                                    cursorBrush = SolidColor(colors.accentPeriwinkle),
                                    decorationBox = { inner ->
                                        if (draftText.isEmpty()) {
                                            Text(
                                                text = when {
                                                    voiceController.isStarting ->
                                                        tr("Starting microphone…", "正在启动麦克风…")
                                                    voiceController.isRecording || voiceController.isFinishingForSend ->
                                                        tr("Listening…", "正在聆听…")
                                                    else -> placeholderCopy
                                                },
                                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                                                color = colors.inkMuted,
                                            )
                                        }
                                        inner()
                                    },
                                )

                                val canSendHome = draftText.isNotBlank() ||
                                    workspaceState.attachedComposerChips.isNotEmpty() ||
                                    !composerWorkflowCommand.isNullOrBlank()
                                val homeVoiceContextHint = remember(draftText, scopedSummaries) {
                                    buildList {
                                        draftText.trim().takeIf { it.isNotEmpty() }?.let(::add)
                                        scopedSummaries.take(3)
                                            .map { it.title.trim() }
                                            .filter { it.isNotEmpty() && it != "New Conversation" }
                                            .forEach(::add)
                                    }.joinToString(" ").ifBlank { null }
                                }
                                var homeVoiceMenuExpanded by remember { mutableStateOf(false) }

                                // Persistent shared-anchor bottom toolbar with interruptible iOS-style spring morph
                                ComposerMorphingToolbar(
                                    isVoiceActive = voiceController.isVoiceSessionUiActive,
                                    isVoiceStarting = voiceController.isStarting,
                                    isVoiceRecording = voiceController.isRecording,
                                    isFinishingForSend = voiceController.isFinishingForSend,
                                    waveformFeed = voiceController.waveformFeed,
                                    canSend = canSendHome,
                                    showStreamingStop = false,
                                    showSteerIcon = false,
                                    addContextTestTag = "btn-add-context",
                                    addIconTint = colors.inkReading,
                                    highlightAddContext = highlightAddContextButton,
                                    micTestTag = "btn-voice-mode",
                                    micIconTint = colors.inkLabel,
                                    micIconSizeDp = 20f,
                                    primarySendTestTag = "btn-home-send",
                                    idleSendBackground = if (canSendHome) {
                                        colors.accentPeriwinkle
                                    } else {
                                        colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.22f else 0.16f)
                                    },
                                    idleSendForeground = if (canSendHome) {
                                        colors.inkOnPrimaryCta
                                    } else {
                                        colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.80f else 0.85f)
                                    },
                                    sendContentDescription = tr("Send", "发送"),
                                    onAddContext = {
                                        keyboardController?.hide()
                                        if (coordinator.isVerificationMode) {
                                            onOpenAddContext()
                                        } else {
                                            isAddContextOverlayOpen = true
                                        }
                                    },
                                    onCancelVoice = {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        voiceController.cancelRecordingAndRestoreDraft()
                                    },
                                    onStartVoice = {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        voiceController.toggleRecording(
                                            existingDraft = draftText,
                                            appLanguage = lang,
                                            contextTextHint = homeVoiceContextHint,
                                        ) { updated ->
                                            updateHomeDraft(updated)
                                        }
                                    },
                                    onLongClickMic = { homeVoiceMenuExpanded = true },
                                    onStopVoiceToEdit = {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        voiceController.stopRecordingAndKeepDraft()
                                        if (draftText.isNotBlank()) {
                                            runCatching { homeInputFocusRequester.requestFocus() }
                                            scope.launch {
                                                homeEditHandoffHighlight = true
                                                delay(260L)
                                                homeEditHandoffHighlight = false
                                            }
                                        }
                                    },
                                    onPrimaryAction = { submitHomePrompt() },
                                    onDirectSendVoice = {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        voiceController.finishRecordingAndSend {
                                            submitHomePrompt()
                                        }
                                    },
                                    idleCenterContent = {
                                        // Wrap model pill inside a non-clickable weighted container so trailing empty
                                        // space between the model label and permissions icon never triggers model selection.
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = !voiceController.isVoiceSessionUiActive) {
                                                        keyboardController?.hide()
                                                        focusManager.clearFocus()
                                                        onOpenModelPicker()
                                                    }
                                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                                    .testTag("btn-model-picker"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = modelPillParts.name,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                    color = colors.inkReading,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                if (!modelPillParts.effort.isNullOrBlank()) {
                                                    Text(
                                                        text = modelPillParts.effort,
                                                        style = MaterialTheme.typography.labelMedium.copy(
                                                            fontSize = 12.5.sp,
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
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }

                                        // Compact Permissions Preset trigger (eye / lock / checkmark-shield / alert-shield, aligned with iOS & CascadeChatScreen)
                                        Surface(
                                            onClick = { onOpenPermissionsPreset(isSelectedProjectCloud) },
                                            enabled = !voiceController.isVoiceSessionUiActive,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .semantics { stateDescription = activePermissionPreset.rawValue }
                                                .testTag("btn-permissions-preset"),
                                            shape = CircleShape,
                                            color = if (highlightPermissionsPill) colors.surfaceActiveTab else Color.Transparent,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = activePermissionPreset.semanticIcon.toMaterialIcon(),
                                                    contentDescription = tr("Permissions $permissionLabel", "权限 $permissionLabel"),
                                                    tint = when {
                                                        activePermissionPreset == AgentPermissionPreset.TURBO -> colors.statusWaiting
                                                        highlightPermissionsPill -> colors.accentPeriwinkle
                                                        else -> colors.inkSecondary
                                                    },
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    },
                                    voiceLanguageMenuContent = {
                                        VoiceLanguageDropdownMenu(
                                            expanded = homeVoiceMenuExpanded,
                                            selectedLanguage = voiceController.preferredLanguage,
                                            onDismiss = { homeVoiceMenuExpanded = false },
                                            onSelect = { chosen ->
                                                homeVoiceMenuExpanded = false
                                                voiceController.selectLanguage(
                                                    language = chosen,
                                                    appLanguage = lang,
                                                    existingDraft = draftText,
                                                    contextTextHint = homeVoiceContextHint,
                                                    onDraftUpdated = { updateHomeDraft(it) },
                                                )
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                    }
                    }

                    LaunchedEffect(homeMentionContext?.query, selectedProject?.workspaceUri, isSelectedProjectCloud, selectedProject?.originInstanceUuid) {
                        val ctx = homeMentionContext
                        if (ctx == null || isSelectedProjectCloud) {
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
                                workspaceUri = selectedProject?.workspaceUri,
                                isCloudSession = isSelectedProjectCloud,
                                instanceUuidOverride = selectedProject?.originInstanceUuid,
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
                    val homeMentionCandidates = remember(
                        homeMentionContext,
                        isSelectedProjectCloud,
                        selectedProject?.workspaceUri,
                        mentionHostSearchResult,
                        mentionBrowseFilter,
                        syncState.summaries,
                        syncState.workspaces,
                        settingsState.customizations,
                        workspaceState.contextCandidates,
                    ) {
                        val ctx = homeMentionContext ?: return@remember emptyList()
                        coordinator.filteredMentionCandidates(
                            query = ctx.query,
                            isCloudSession = isSelectedProjectCloud,
                            workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                            hostSearchFiles = mentionHostSearchResult.files,
                            activeCascadeId = "",
                            browseFilter = if (ctx.query.isEmpty()) mentionBrowseFilter else null,
                        )
                    }

                    // Floating `/` Slash Command & Skill or `@` Mention Autocomplete directly above home-composer-card
                    if (homeSlashMatches.isNotEmpty()) {
                        val composerOffsetDp = with(density) { homeComposerHeightPx.toDp() }.coerceAtLeast(148.dp)
                        SlashCommandAutocompletePopup(
                            commands = homeSlashMatches,
                            onSelectCommand = { cmd ->
                                isSlashPopupForced = false
                                if (!handleHomeClientSlashAction(cmd)) {
                                    updateHomeDraft(SlashCommandItem.applySelection(cmd, draftText))
                                }
                            },
                            onDismiss = {
                                isSlashPopupDismissed = true
                                isSlashPopupForced = false
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    start = 14.dp,
                                    end = 14.dp,
                                    top = 8.dp,
                                    bottom = composerOffsetDp + 22.dp,
                                ),
                        )
                    } else if (homeMentionContext != null) {
                        val composerOffsetDp = with(density) { homeComposerHeightPx.toDp() }.coerceAtLeast(148.dp)
                        MentionAutocompletePopup(
                            query = homeMentionContext.query,
                            candidates = homeMentionCandidates,
                            isCloudSession = isSelectedProjectCloud,
                            isSearchingHostFiles = isSearchingMentionHostFiles,
                            hostSearchUnsupportedMessage = mentionHostSearchResult.unsupportedMessage,
                            hostSearchErrorMessage = mentionHostSearchResult.errorMessage,
                            activeBrowseFilter = mentionBrowseFilter,
                            onSelectBrowseFilter = { mentionBrowseFilter = it },
                            onSelectCandidate = { candidate ->
                                val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                                    candidate = candidate,
                                    workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                                )
                                coordinator.workspaceStore.addComposerChip(chip)
                                updateHomeDraft(dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText))
                            },
                            isGoogleDriveEnabled = isGoogleDriveEnabled,
                            onSelectGoogleDrive = {
                                if (isGoogleDriveEnabled) {
                                    val base = dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText)
                                    updateHomeDraft(
                                        dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                            base,
                                            token = "@drive:",
                                        ),
                                    )
                                    isMentionPopupDismissed = false
                                } else {
                                    isMentionPopupDismissed = true
                                    keyboardController?.hide()
                                    onOpenCustomizations()
                                }
                            },
                            onDismiss = { isMentionPopupDismissed = true },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    start = 14.dp,
                                    end = 14.dp,
                                    top = 8.dp,
                                    bottom = composerOffsetDp + 22.dp,
                                ),
                        )
                    }
            }
        }

        if (isAddContextOverlayOpen) {
            AddContextSheetScreen(
                coordinator = coordinator,
                onDismiss = { isAddContextOverlayOpen = false },
                showHomeBackdrop = false,
                isCloudSessionOverride = isSelectedProjectCloud,
                workspaceUriOverride = selectedProject?.workspaceUri.orEmpty(),
                instanceUuidOverride = selectedProject?.originInstanceUuid,
                onTriggerMentions = { token ->
                    isSlashPopupForced = false
                    updateHomeDraft(
                        dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                            draftText,
                            token = token,
                        ),
                    )
                    isMentionPopupDismissed = false
                },
                onTriggerActions = {
                    isMentionPopupDismissed = true
                    isSlashPopupDismissed = false
                    val prepared = dev.antigravity.shared.model.MentionContextEngine.prepareSlashTriggerDraft(draftText)
                    if (prepared != null) {
                        updateHomeDraft(prepared)
                        isSlashPopupForced = false
                    } else {
                        isSlashPopupForced = true
                    }
                },
                onActivateBrowserWorkflow = {
                    coordinator.chatStore.setComposerWorkflowCommand("/browser")
                },
                onOpenDriveSetup = onOpenCustomizations,
            )
        }

        if (isApprovalsSheetOpen) {
            HomePendingApprovalsSheet(
                coordinator = coordinator,
                summaries = waitingApprovalSummaries,
                onOpenConversation = { cascadeId ->
                    isApprovalsSheetOpen = false
                    onOpenConversation(cascadeId)
                },
                onDismiss = { isApprovalsSheetOpen = false },
            )
        }

        if (isSearchOpen) {
            GlobalSearchModalSheet(
                coordinator = coordinator,
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                summaries = scopedSummaries,
                onSelectConversation = { cascadeId ->
                    isSearchOpen = false
                    onOpenConversation(cascadeId)
                },
                onDismiss = { isSearchOpen = false },
            )
        }
    }
}

@Composable
private fun HomePendingApprovalsSheet(
    coordinator: AntigravityCoreCoordinator,
    summaries: List<CascadeSummary>,
    onOpenConversation: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val colorScheme = MaterialTheme.colorScheme
    val questionOnlyIds by remember(coordinator, summaries) {
        coordinator.chatState.map {
            summaries.asSequence()
                .filter { coordinator.isWaitingConversationQuestionOnly(it) }
                .map { it.cascadeId }
                .toSet()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, summaries) {
            summaries.asSequence()
                .filter { coordinator.isWaitingConversationQuestionOnly(it) }
                .map { it.cascadeId }
                .toSet()
        },
    )
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var resolvingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isApprovingAll by remember { mutableStateOf(false) }

    LaunchedEffect(summaries.size) {
        if (summaries.isEmpty()) {
            onDismiss()
        }
    }

    val directApprovableSummaries = remember(summaries, questionOnlyIds) {
        summaries.filter { it.cascadeId !in questionOnlyIds }
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier,
        sheetModifier = Modifier
            .heightIn(max = 560.dp)
            .testTag("home-pending-approvals-sheet"),
        scrimTestTag = "home-pending-approvals-scrim",
        shadowElevation = 0.dp,
    ) {
        // Sheet header: title + count + Approve All + Close
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(
                color = colors.statusWaiting,
                size = 9.dp,
                glow = false,
            )
            Text(
                text = tr("Needs approval", "待审批"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colorScheme.onSurface,
            )
            Surface(
                shape = CircleShape,
                color = colors.statusWaiting.copy(alpha = 0.16f),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Text(
                    text = "${summaries.size}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.statusWaiting,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            if (directApprovableSummaries.isNotEmpty()) {
                Surface(
                    onClick = {
                        if (isApprovingAll) return@Surface
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        isApprovingAll = true
                        val targets = directApprovableSummaries.map { it.cascadeId }
                        scope.launch {
                            try {
                                for (cascadeId in targets) {
                                    resolvingIds = resolvingIds + cascadeId
                                    try {
                                        coordinator.resolveHomeApproval(cascadeId = cascadeId, allow = true)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Continue resolving remaining approvals; failed item stays visible.
                                    } finally {
                                        resolvingIds = resolvingIds - cascadeId
                                    }
                                }
                            } finally {
                                isApprovingAll = false
                            }
                        }
                    },
                    enabled = !isApprovingAll,
                    shape = CircleShape,
                    color = colors.statusWaiting,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.testTag("btn-approve-all-home"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isApprovingAll) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = tr("Approve All", "全部批准"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                        )
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("btn-close-approvals-sheet"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Close", "关闭"),
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        HorizontalDivider(color = colors.subtleDivider)

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(summaries, key = { it.cascadeId }) { summary ->
                val isQuestionOnly = summary.cascadeId in questionOnlyIds
                val isResolving = summary.cascadeId in resolvingIds || (isApprovingAll && !isQuestionOnly)
                val previewText = coordinator.waitingApprovalPreview(summary).orEmpty()
                val displayTitle = coordinator.displayTitleForSummary(summary)
                val projectLabel = AntigravityCloudDetector.displayProjectLabel(
                    rawSlug = summary.projectSlug,
                    fallback = tr("Recent", "最近"),
                )

                Surface(
                    onClick = { onOpenConversation(summary.cascadeId) },
                    shape = RoundedCornerShape(18.dp),
                    color = colorScheme.surfaceContainer,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, colors.cardBorder.copy(alpha = 0.72f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home-approval-item-${summary.cascadeId}"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = if (summary.isCloud) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = if (summary.isCloud) colors.accentPeriwinkle else colors.inkMuted,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = projectLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = tr("Open conversation", "打开会话"),
                                tint = colors.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        if (previewText.isNotBlank()) {
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                ),
                                color = colors.inkSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            if (isQuestionOnly) {
                                Surface(
                                    onClick = { onOpenConversation(summary.cascadeId) },
                                    shape = CircleShape,
                                    color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier.testTag("btn-approval-reply-${summary.cascadeId}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = tr("Reply", "去回复"),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = colors.accentPeriwinkle,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        onClick = {
                                            if (isResolving) return@Surface
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                            resolvingIds = resolvingIds + summary.cascadeId
                                            scope.launch {
                                                try {
                                                    coordinator.resolveHomeApproval(cascadeId = summary.cascadeId, allow = false)
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Throwable) {
                                                    // Keep item visible on RPC failure.
                                                } finally {
                                                    resolvingIds = resolvingIds - summary.cascadeId
                                                }
                                            }
                                        },
                                        enabled = !isResolving,
                                        shape = CircleShape,
                                        color = colors.surfaceElevated,
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        modifier = Modifier
                                            .size(34.dp)
                                            .testTag("btn-approval-deny-${summary.cascadeId}"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = tr("Deny", "拒绝"),
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            if (isResolving) return@Surface
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                            resolvingIds = resolvingIds + summary.cascadeId
                                            scope.launch {
                                                try {
                                                    coordinator.resolveHomeApproval(cascadeId = summary.cascadeId, allow = true)
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (_: Throwable) {
                                                    // Keep item visible on RPC failure.
                                                } finally {
                                                    resolvingIds = resolvingIds - summary.cascadeId
                                                }
                                            }
                                        },
                                        enabled = !isResolving,
                                        shape = CircleShape,
                                        color = colors.statusWaiting,
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 34.dp)
                                            .testTag("btn-approval-approve-${summary.cascadeId}"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (isResolving) {
                                                CircularProgressIndicator(
                                                    strokeWidth = 1.8.dp,
                                                    color = Color.White,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                            Text(
                                                text = tr("Approve", "批准"),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontSize = 12.5.sp,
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
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchModalSheet(
    coordinator: AntigravityCoreCoordinator,
    query: String,
    onQueryChange: (String) -> Unit,
    summaries: List<CascadeSummary>,
    onSelectConversation: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val colorScheme = MaterialTheme.colorScheme
    val lang = LocalAppLanguage.current
    val failedCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.keys },
    )
    val retryingCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.retryingOutboxByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.retryingOutboxByCascadeId.keys },
    )
    val trimmedQuery = query.trim()
    fun computeFilteredSummaries(snapshot: List<CascadeSummary>, qRaw: String): List<CascadeSummary> {
        val q = qRaw.lowercase()
        val nonArchived = snapshot
            .distinctBy { it.cascadeId }
            .filter { !it.isArchived && !coordinator.isUnsentLocalNewConversation(it.cascadeId) }
        return if (q.isEmpty()) {
            nonArchived.take(12)
        } else {
            nonArchived.filter { s ->
                coordinator.displayTitleForSummary(s).lowercase().contains(q) ||
                    s.projectSlug.lowercase().contains(q) ||
                    s.statusSubtitle.lowercase().contains(q)
            }
        }
    }
    val shouldOffloadSearch = !coordinator.isVerificationMode && (summaries.size > 40 || trimmedQuery.isNotEmpty())
    val filtered by produceState(
        initialValue = if (shouldOffloadSearch && trimmedQuery.isNotEmpty()) {
            emptyList()
        } else {
            computeFilteredSummaries(summaries, trimmedQuery)
        },
        key1 = summaries,
        key2 = trimmedQuery,
        key3 = coordinator.isVerificationMode,
    ) {
        val snapshot = summaries
        val q = trimmedQuery
        if (coordinator.isVerificationMode || (q.isEmpty() && snapshot.size <= 40)) {
            value = computeFilteredSummaries(snapshot, q)
        } else {
            if (q.isNotEmpty()) {
                delay(120)
            }
            value = withContext(Dispatchers.Default) {
                computeFilteredSummaries(snapshot, q)
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(listState, filtered, coordinator.isVerificationMode) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (!scrolling) {
                    for (item in listState.layoutInfo.visibleItemsInfo) {
                        filtered.getOrNull(item.index)?.let {
                            coordinator.prioritizeConversationPreload(it.cascadeId)
                        }
                    }
                }
            }
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier,
        sheetModifier = Modifier
            .fillMaxHeight(0.84f)
            .testTag("global-search-sheet"),
        scrimTestTag = "global-search-scrim",
        shadowElevation = 0.dp,
    ) {
        AntigravityMaterialSearchBarPill(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = tr("Search conversations & projects", "搜索会话与项目"),
            inputTestTag = "search-input",
            onBackClick = onDismiss,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        )

        HorizontalDivider(color = colorScheme.outlineVariant)

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 32.dp, vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp),
                )
                Text(
                    text = if (trimmedQuery.isEmpty()) {
                        tr("No recent conversations", "暂无最近会话")
                    } else {
                        tr("No results for \"$trimmedQuery\"", "未找到与“$trimmedQuery”匹配的会话")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Text(
                text = if (trimmedQuery.isEmpty()) {
                    tr("RECENT", "最近")
                } else {
                    tr("RESULTS (${filtered.size})", "匹配结果（${filtered.size}）")
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 0.6.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(filtered, key = { _, item -> item.cascadeId }) { index, item ->
                    val displayTitle = coordinator.displayTitleForSummary(item)
                    val displayProject = AntigravityCloudDetector.displayProjectLabel(
                        rawSlug = item.projectSlug,
                        fallback = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
                    )

                    Column(modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "$displayProject · ${item.statusSubtitle}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingContent = {
                                Box(
                                    modifier = Modifier.size(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        item.cascadeId in failedCascadeIds -> {
                                            DrawerFailedSendDot(
                                                cascadeId = item.cascadeId,
                                                tagPrefix = "search-failed-dot",
                                                outerSize = 16.dp,
                                            )
                                        }
                                        item.cascadeId in retryingCascadeIds -> {
                                            MiniProgressRing(
                                                color = colors.statusWaiting,
                                                trackColor = colors.ringTrack,
                                                size = 14.dp,
                                            )
                                        }
                                        item.status == CortexStepStatus.WAITING -> {
                                            StatusDot(color = colors.statusWaiting, size = 9.dp, glow = false)
                                        }
                                        item.status == CortexStepStatus.IN_PROGRESS || item.status == CortexStepStatus.PENDING -> {
                                            StatusDot(color = colors.statusRunning, size = 9.dp, glow = false)
                                        }
                                        item.isUnread -> {
                                            StatusDot(color = colorScheme.primary, size = 9.dp, glow = false)
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = if (item.isCloud) Icons.Outlined.Cloud else Icons.Rounded.ChatBubbleOutline,
                                                contentDescription = null,
                                                tint = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            },
                            trailingContent = {
                                Text(
                                    text = AppLocalizationFormatter.localizeRelativeTime(item.relativeTimeLabel, lang),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectConversation(item.cascadeId) }
                                .testTag("search-result-${item.cascadeId}"),
                        )

                        if (index < filtered.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier
                                    .padding(start = 56.dp, end = 16.dp)
                                    .testTag("search-result-divider-${item.cascadeId}"),
                                color = colors.subtleDivider,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * UE01B_SIDEBAR_DRAWER (`and-home.png`): Left Material 3 Modal Navigation Drawer overlay
 * rendered over the dimmed New Conversation Home screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgentsSidebarDrawerOverlay(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onNewConversation: (projectId: String) -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit = {},
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit = { _, _ -> },
    onRevealProjectInFinder: (String) -> Unit = {},
    onOpenConversation: (String) -> Unit,
    onLongPressConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    activeHighlightCascadeId: String = "cas-rate-limiter",
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val scrimColor = if (colors.isDark) Color.Black.copy(alpha = 0.62f) else Color.Black.copy(alpha = 0.36f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        // Underlying New Conversation Home backdrop visible on the right margin
        AgentsHomeScreen(
            coordinator = coordinator,
            onOpenSidebar = {},
            onOpenConversation = {},
            showNeedsApprovalBanner = false,
            modifier = Modifier.fillMaxSize(),
        )

        // Tap-to-dismiss scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .testTag("sidebar-scrim")
                .clickable(onClick = onDismiss),
        )

        // Left-docked Material 3 Navigation Drawer sheet (~81% width)
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.815f)
                .align(Alignment.CenterStart)
                .testTag("sidebar-drawer"),
            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
            color = colors.surfaceObsidian,
            border = BorderStroke(1.dp, colors.subtleDivider),
        ) {
            AgentsSidebarDrawerContent(
                coordinator = coordinator,
                onNewConversation = onNewConversation,
                onOpenAutomations = onOpenAutomations,
                onOpenCustomizations = onOpenCustomizations,
                onOpenDisplayOptions = onOpenDisplayOptions,
                onOpenNewProject = onOpenNewProject,
                onSelectProject = onSelectProject,
                onOpenProjectCustomizations = onOpenProjectCustomizations,
                onRevealProjectInFinder = onRevealProjectInFinder,
                onOpenConversation = onOpenConversation,
                onLongPressConversation = onLongPressConversation,
                onOpenSettings = onOpenSettings,
                activeHighlightCascadeId = activeHighlightCascadeId,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AgentsSidebarDrawerContent(
    coordinator: AntigravityCoreCoordinator,
    onNewConversation: (projectId: String) -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit = {},
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit = { _, _ -> },
    onRevealProjectInFinder: (String) -> Unit = {},
    onOpenConversation: (String) -> Unit,
    onLongPressConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    activeHighlightCascadeId: String = "cas-rate-limiter",
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val displayOptions = workspaceState.displayOptions
    val hostScope = connectionState.selectedHostScope
    // Narrow observation to only unsent local draft IDs so background step preloads and live
    // chat streaming updates never recompose the entire drawer list during scroll.
    val unsentLocalDraftIds by remember(coordinator) {
        combine(
            coordinator.chatState,
            coordinator.syncState,
        ) { _, sync ->
            sync.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.syncState.value.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        },
    )
    val failedCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.keys },
    )
    val retryingCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.retryingOutboxByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.retryingOutboxByCascadeId.keys },
    )
    val scope = rememberCoroutineScope()
    var isPullRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()
    val isDrawerSyncing = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        (connectionState.isConnecting || syncState.isRefreshing || isPullRefreshing)

    fun triggerDrawerPullRefresh() {
        if (isPullRefreshing || coordinator.isVerificationMode || !connectionState.hasPairedBackend) return
        scope.launch {
            isPullRefreshing = true
            try {
                if (connectionState.isConnected || connectionState.isCloudOnline) {
                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = false)
                } else {
                    coordinator.reconnectNow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Errors are surfaced via connectionState / syncState.
            } finally {
                isPullRefreshing = false
            }
        }
    }

    val allProjects = remember(
        workspaceState.projects,
        syncState.projects,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        (workspaceState.projects + syncState.projects)
            .distinctBy { it.id }
            .filter { coordinator.projectMatchesHostScope(it, hostScope) }
    }

    fun computeVisibleSummaries(): List<CascadeSummary> {
        val filtered = syncState.summaries
            .distinctBy { it.cascadeId }
            .filter { s ->
                if (s.cascadeId in unsentLocalDraftIds) return@filter false
                val matchesArchive = if (displayOptions.archivedOnly) s.isArchived else !s.isArchived
                val matchesActiveOnly = displayOptions.filterScopeLabel != "Active only" ||
                    s.status == CortexStepStatus.IN_PROGRESS ||
                    s.status == CortexStepStatus.PENDING ||
                    s.status == CortexStepStatus.WAITING ||
                    s.status == CortexStepStatus.BLOCKED ||
                    s.cascadeId in failedCascadeIds ||
                    s.cascadeId in retryingCascadeIds
                coordinator.summaryMatchesHostScope(s, hostScope) && matchesArchive && matchesActiveOnly
            }
        val comparator: Comparator<CascadeSummary> = when (displayOptions.sortBy) {
            ConversationSortField.LAST_UPDATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.DATE_CREATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.TITLE -> compareBy { it.title.lowercase() }
        }
        return if (displayOptions.sortBy == ConversationSortField.TITLE) {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
        } else {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator.reversed()) else filtered.sortedWith(comparator)
        }
    }
    val shouldOffloadDrawerProjection = !coordinator.isVerificationMode && syncState.summaries.size > 40
    val cachedDrawerProjection = remember(coordinator) {
        SidebarDrawerProjectionCache.get(coordinator)
    }
    val initialVisibleSummaries = remember(coordinator) {
        cachedDrawerProjection?.visibleSummaries ?: computeVisibleSummaries()
    }
    val visibleSummaries by produceState(
        initialValue = initialVisibleSummaries,
        syncState.summaries,
        unsentLocalDraftIds,
        failedCascadeIds,
        retryingCascadeIds,
        displayOptions,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val next = if (shouldOffloadDrawerProjection) {
            withContext(Dispatchers.Default) { computeVisibleSummaries() }
        } else {
            computeVisibleSummaries()
        }
        value = next
        if (!coordinator.isVerificationMode) {
            SidebarDrawerProjectionCache.putVisibleSummaries(coordinator, next)
        }
    }

    // Match `and-home.png` in ESDD mode while showing all pinned items (including the active session) in Pinned in live mode
    val esddProjectAnchoredId = if (coordinator.isVerificationMode) activeHighlightCascadeId else ""
    val pinnedItems = remember(visibleSummaries, esddProjectAnchoredId, displayOptions.archivedOnly) {
        if (displayOptions.archivedOnly) {
            emptyList()
        } else {
            visibleSummaries.filter { it.isPinned && it.cascadeId != esddProjectAnchoredId }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 18.dp),
    ) {
        // Primary tonal CTA pill: + New Conversation
        Surface(
            onClick = { onNewConversation("") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .defaultMinSize(minHeight = 52.dp)
                .testTag("btn-new-conversation"),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceActiveTab,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = colors.pillActiveForeground,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = tr("New Conversation", "新建会话"),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.pillActiveForeground,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Top nav shortcuts: Automations & Customizations
        DrawerNavItem(
            icon = Icons.Rounded.Schedule,
            label = tr("Automations", "自动化"),
            onClick = onOpenAutomations,
            modifier = Modifier.testTag("drawer-automations"),
        )
        DrawerNavItem(
            icon = Icons.Rounded.Extension,
            label = tr("Plugins", "插件"),
            onClick = onOpenCustomizations,
            modifier = Modifier.testTag("drawer-customizations"),
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            color = colors.subtleDivider,
        )

        // Scrollable Pinned & Projects list — memoized so drawer open/close state transitions
        // never recompute project grouping on the settle-animation frame.
        val clipboardManager = LocalClipboardManager.current
        val groupBy = displayOptions.groupBy
        fun computeDrawerSections(): SidebarDrawerSections {
            return if (groupBy == DisplayGroupBy.NONE) {
                val flatItems = visibleSummaries.filter { s ->
                    displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId
                }
                SidebarDrawerSections(
                    pinnedProjectGroups = emptyList(),
                    unpinnedGroups = emptyList(),
                    runtimeProjectSections = emptyList(),
                    flatItems = flatItems,
                    recentsItems = emptyList(),
                )
            } else {
                val consumedIds = HashSet<String>(visibleSummaries.size)
                val namedProjects = allProjects.filterNot { project ->
                    project.isNoProject || AntigravityCloudDetector.isNoProjectSlug(project.id)
                }
                val rawGroups = namedProjects.map { project ->
                    val projIsCloud = project.runtime == ProjectRuntimeTarget.CLOUD
                    val projectItems = visibleSummaries.filter { s ->
                        if (s.cascadeId in consumedIds) return@filter false
                        val summaryIsCloud = coordinator.isSummaryCloudRuntime(s.cascadeId, s)
                        if (summaryIsCloud != projIsCloud) return@filter false
                        val sameHostForFallback = projIsCloud ||
                            project.originInstanceUuid.isNullOrBlank() ||
                            s.originInstanceUuid.isNullOrBlank() ||
                            s.originInstanceUuid == project.originInstanceUuid
                        val matchesProject = s.projectSlug == project.id ||
                            (s.projectSlug == project.name && sameHostForFallback)
                        matchesProject && (displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId)
                    }
                    projectItems.forEach { consumedIds.add(it.cascadeId) }
                    project to projectItems
                }
                val populatedRuntimeNames = rawGroups
                    .filter { (_, items) -> items.isNotEmpty() }
                    .map { (proj, _) -> "${proj.runtime == ProjectRuntimeTarget.CLOUD}|${proj.name}" }
                    .toSet()
                val dedupedGroups = rawGroups
                    .filterNot { (proj, items) ->
                        items.isEmpty() && "${proj.runtime == ProjectRuntimeTarget.CLOUD}|${proj.name}" in populatedRuntimeNames
                    }
                    .let { groups ->
                        if (displayOptions.sortProjectsOrder == "Alphabetical") {
                            groups.sortedWith(
                                compareBy<Pair<ProjectWorkspace, List<CascadeSummary>>>(
                                    { (proj, _) -> proj.name.lowercase() },
                                    { (proj, _) -> proj.id },
                                ),
                            )
                        } else {
                            groups
                        }
                    }
                val pinnedProjectGroups = if (displayOptions.archivedOnly) {
                    emptyList()
                } else {
                    dedupedGroups.filter { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
                }
                val unpinnedGroups = if (displayOptions.archivedOnly) {
                    dedupedGroups
                } else {
                    dedupedGroups.filterNot { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
                }
                val runtimeProjectSections = if (groupBy == DisplayGroupBy.HOST) {
                    val localProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime != ProjectRuntimeTarget.CLOUD }
                    val cloudProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime == ProjectRuntimeTarget.CLOUD }
                    buildList {
                        if (localProjectGroups.isNotEmpty()) add(false to localProjectGroups)
                        if (cloudProjectGroups.isNotEmpty()) add(true to cloudProjectGroups)
                    }
                } else {
                    emptyList()
                }
                val recentsItems = visibleSummaries.filter { s ->
                    s.cascadeId !in consumedIds && (displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId)
                }
                SidebarDrawerSections(
                    pinnedProjectGroups = pinnedProjectGroups,
                    unpinnedGroups = unpinnedGroups,
                    runtimeProjectSections = runtimeProjectSections,
                    flatItems = emptyList(),
                    recentsItems = recentsItems,
                )
            }
        }
        val initialSections = remember(coordinator) {
            cachedDrawerProjection?.sections ?: computeDrawerSections()
        }
        val sections by produceState(
            initialValue = initialSections,
            allProjects,
            visibleSummaries,
            displayOptions,
            workspaceState.pinnedProjectIds,
            esddProjectAnchoredId,
        ) {
            val next = if (shouldOffloadDrawerProjection) {
                withContext(Dispatchers.Default) { computeDrawerSections() }
            } else {
                computeDrawerSections()
            }
            value = next
            if (!coordinator.isVerificationMode) {
                SidebarDrawerProjectionCache.putSections(coordinator, next)
            }
        }
        val pinnedProjectGroups = sections.pinnedProjectGroups
        val unpinnedGroups = sections.unpinnedGroups
        val recentsItems = sections.recentsItems
        val recentsGroupId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        val recentsTargetProjectId = if (hostScope is AgentsHostFilterScope.AntigravityCloud) {
            "cloud:$recentsGroupId"
        } else {
            recentsGroupId
        }
        val isRecentsCollapsed = recentsGroupId in workspaceState.collapsedProjectIds

        val projectsById = remember(pinnedProjectGroups, unpinnedGroups) {
            (pinnedProjectGroups + unpinnedGroups).associate { (proj, items) -> proj.id to (proj to items) }
        }

        val hasPinnedSection = pinnedItems.isNotEmpty() || pinnedProjectGroups.isNotEmpty()
        val isPinnedCollapsed =
            WorkspaceAndAutomationStore.PINNED_SECTION_COLLAPSE_ID in workspaceState.collapsedProjectIds
        val pinnedEntryCount = pinnedItems.size + pinnedProjectGroups.size

        // Memoize flat item list + sticky-section index map so drawer recompositions never
        // rebuild the full entry list or invalidate LazyColumn/sticky overlay keys.
        val (drawerListEntries, stickyIndexMap) = remember(
            sections,
            pinnedItems,
            pinnedProjectGroups,
            unpinnedGroups,
            recentsItems,
            groupBy,
            workspaceState.collapsedProjectIds,
            recentsGroupId,
            recentsTargetProjectId,
            hasPinnedSection,
            isPinnedCollapsed,
            pinnedEntryCount,
            isRecentsCollapsed,
        ) {
            val entries = mutableListOf<DrawerListEntry>()
            val stickySectionRanges = mutableListOf<DrawerStickySectionRange>()
            val stickyProjectRanges = mutableListOf<DrawerStickyProjectRange>()

            fun appendProjectGroupEntries(
                project: ProjectWorkspace,
                projectItems: List<CascadeSummary>,
                nestedUnderRuntime: Boolean,
                isLastProjectInSection: Boolean,
                isPinnedGroup: Boolean,
            ) {
                val isCollapsed = project.id in workspaceState.collapsedProjectIds
                val headerIndex = entries.size
                entries += DrawerListEntry.ProjectHeader(
                    project = project,
                    projectItems = projectItems,
                    isCollapsed = isCollapsed,
                    nestedUnderRuntime = nestedUnderRuntime,
                    isLastProjectInSection = isLastProjectInSection,
                    isPinnedGroup = isPinnedGroup,
                )
                if (!isCollapsed && projectItems.isNotEmpty()) {
                    projectItems.forEachIndexed { index, summary ->
                        entries += DrawerListEntry.ProjectConversation(
                            project = project,
                            summary = summary,
                            nestedUnderRuntime = nestedUnderRuntime,
                            isLastRowInSection = isLastProjectInSection && index == projectItems.lastIndex,
                            isPinnedGroup = isPinnedGroup,
                        )
                    }
                    stickyProjectRanges += DrawerStickyProjectRange(
                        projectId = project.id,
                        section = if (isPinnedGroup) DrawerStickySectionKind.PINNED else DrawerStickySectionKind.PROJECTS,
                        isPinnedGroup = isPinnedGroup,
                        nestedUnderRuntime = nestedUnderRuntime,
                        headerIndex = headerIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            if (hasPinnedSection) {
                val pinnedHeaderIndex = entries.size
                entries += DrawerListEntry.PinnedSectionHeader(
                    isCollapsed = isPinnedCollapsed,
                    entryCount = pinnedEntryCount,
                )
                if (!isPinnedCollapsed) {
                    pinnedItems.forEach { summary ->
                        entries += DrawerListEntry.PinnedConversation(summary)
                    }
                    pinnedProjectGroups.forEach { (project, projectItems) ->
                        appendProjectGroupEntries(
                            project = project,
                            projectItems = projectItems,
                            nestedUnderRuntime = false,
                            isLastProjectInSection = false,
                            isPinnedGroup = true,
                        )
                    }
                }
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-projects", heightDp = 8)
                if (!isPinnedCollapsed) {
                    stickySectionRanges += DrawerStickySectionRange(
                        kind = DrawerStickySectionKind.PINNED,
                        headerIndex = pinnedHeaderIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            val projectsHeaderIndex = entries.size
            entries += DrawerListEntry.ProjectsSectionHeader(groupBy = groupBy)

            when (groupBy) {
                DisplayGroupBy.PROJECT -> {
                    unpinnedGroups.forEach { (project, projectItems) ->
                        appendProjectGroupEntries(
                            project = project,
                            projectItems = projectItems,
                            nestedUnderRuntime = false,
                            isLastProjectInSection = false,
                            isPinnedGroup = false,
                        )
                    }
                }

                DisplayGroupBy.HOST -> {
                    sections.runtimeProjectSections.forEachIndexed { sectionIndex, (sectionIsCloud, sectionGroups) ->
                        entries += DrawerListEntry.RuntimeSectionHeader(
                            isCloud = sectionIsCloud,
                            isFirstSection = sectionIndex == 0,
                        )
                        sectionGroups.forEachIndexed { projectIndex, (project, projectItems) ->
                            appendProjectGroupEntries(
                                project = project,
                                projectItems = projectItems,
                                nestedUnderRuntime = true,
                                isLastProjectInSection = projectIndex == sectionGroups.lastIndex,
                                isPinnedGroup = false,
                            )
                        }
                    }
                }

                DisplayGroupBy.NONE -> {
                    sections.flatItems.forEach { summary ->
                        entries += DrawerListEntry.FlatConversation(summary)
                    }
                }
            }

            if (recentsItems.isNotEmpty()) {
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-recents", heightDp = 10)
            }
            stickySectionRanges += DrawerStickySectionRange(
                kind = DrawerStickySectionKind.PROJECTS,
                headerIndex = projectsHeaderIndex,
                endIndexInclusive = entries.lastIndex,
            )

            if (recentsItems.isNotEmpty()) {
                val recentsHeaderIndex = entries.size
                entries += DrawerListEntry.RecentsSectionHeader(
                    recentsGroupId = recentsGroupId,
                    recentsTargetProjectId = recentsTargetProjectId,
                    recentsCount = recentsItems.size,
                    isCollapsed = isRecentsCollapsed,
                )
                if (!isRecentsCollapsed) {
                    recentsItems.forEach { summary ->
                        entries += DrawerListEntry.RecentsConversation(summary)
                    }
                    stickySectionRanges += DrawerStickySectionRange(
                        kind = DrawerStickySectionKind.RECENTS,
                        headerIndex = recentsHeaderIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            entries.toList() to DrawerStickyIndexMap(
                sections = stickySectionRanges.toList(),
                projects = stickyProjectRanges.toList(),
            )
        }
        val listState = rememberLazyListState()
        val sectionHeaderHeightsPx = remember { mutableStateMapOf<DrawerStickySectionKind, Int>() }
        val projectHeaderHeightsPx = remember { mutableStateMapOf<String, Int>() }

        // Defer visible conversation preloads until vertical scrolling settles so fast flings
        // never launch per-row LaunchedEffects or saturate coordinator preload queues mid-scroll.
        LaunchedEffect(listState, drawerListEntries, coordinator.isVerificationMode) {
            if (coordinator.isVerificationMode) return@LaunchedEffect
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling) {
                    val visibleItems = listState.layoutInfo.visibleItemsInfo
                    for (item in visibleItems) {
                        val entry = drawerListEntries.getOrNull(item.index) ?: continue
                        val cascadeId = when (entry) {
                            is DrawerListEntry.PinnedConversation -> entry.summary.cascadeId
                            is DrawerListEntry.ProjectConversation -> entry.summary.cascadeId
                            is DrawerListEntry.FlatConversation -> entry.summary.cascadeId
                            is DrawerListEntry.RecentsConversation -> entry.summary.cascadeId
                            else -> null
                        }
                        if (cascadeId != null) {
                            coordinator.prioritizeConversationPreload(cascadeId)
                        }
                    }
                }
            }
        }

        val hasAnyVisibleDrawerContent = pinnedItems.isNotEmpty() ||
            pinnedProjectGroups.isNotEmpty() ||
            if (groupBy == DisplayGroupBy.NONE) {
                visibleSummaries.any { s ->
                    displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId
                }
            } else {
                unpinnedGroups.isNotEmpty() || recentsItems.isNotEmpty()
            }

        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = ::triggerDrawerPullRefresh,
            state = pullRefreshState,
            indicator = {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isVerificationMode,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("sidebar-pull-refresh"),
        ) {
            LaunchedEffect(displayOptions.archivedOnly, displayOptions.filterScopeLabel, displayOptions.groupBy) {
                listState.scrollToItem(0)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("sidebar-drawer-list"),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(
                    items = drawerListEntries,
                    key = { it.key },
                    contentType = { it::class },
                ) { entry ->
                    when (entry) {
                        is DrawerListEntry.PinnedSectionHeader -> {
                            DrawerPinnedSectionHeader(
                                isCollapsed = entry.isCollapsed,
                                entryCount = entry.entryCount,
                                isSticky = false,
                                coordinator = coordinator,
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] = size.height
                                    }
                                },
                            )
                        }
                        is DrawerListEntry.PinnedConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                indentLevel = 0,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                onVisible = {
                                    if (!coordinator.isVerificationMode) {
                                        coordinator.prioritizeConversationPreload(entry.summary.cascadeId)
                                    }
                                },
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                onLongClick = { onLongPressConversation(entry.summary.cascadeId) },
                            )
                        }

                        is DrawerListEntry.SectionSpacer -> {
                            Spacer(modifier = Modifier.height(entry.heightDp.dp))
                        }

                        is DrawerListEntry.ProjectsSectionHeader -> {
                            DrawerProjectsSectionHeader(
                                groupBy = entry.groupBy,
                                isSticky = false,
                                isDrawerSyncing = isDrawerSyncing,
                                onOpenDisplayOptions = onOpenDisplayOptions,
                                onOpenNewProject = onOpenNewProject,
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.RuntimeSectionHeader -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 20.dp,
                                        end = 12.dp,
                                        top = if (entry.isFirstSection) 6.dp else 12.dp,
                                        bottom = 3.dp,
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag(if (entry.isCloud) "sidebar-projects-section-cloud" else "sidebar-projects-section-local"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isCloud) Icons.Rounded.Cloud else Icons.Rounded.Computer,
                                        contentDescription = null,
                                        tint = if (entry.isCloud) colors.accentPeriwinkle else colors.statusDone,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (entry.isCloud) tr("Cloud", "云端") else tr("Local", "本地"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = if (entry.isCloud) {
                                            colors.accentPeriwinkle.copy(alpha = 0.92f)
                                        } else {
                                            colors.inkSecondary
                                        },
                                    )
                                }
                            }
                        }

                        is DrawerListEntry.ProjectHeader -> {
                            DrawerProjectHeaderRow(
                                project = entry.project,
                                projectItems = entry.projectItems,
                                isCollapsed = entry.isCollapsed,
                                nestedUnderRuntime = entry.nestedUnderRuntime,
                                isLastProjectInSection = entry.isLastProjectInSection,
                                isPinnedGroup = entry.isPinnedGroup,
                                isSticky = false,
                                coordinator = coordinator,
                                onSelectProject = onSelectProject,
                                onNewConversation = onNewConversation,
                                onOpenProjectCustomizations = onOpenProjectCustomizations,
                                onRevealProjectInFinder = onRevealProjectInFinder,
                                onCopyProjectName = { name ->
                                    clipboardManager.setText(AnnotatedString(name))
                                },
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && projectHeaderHeightsPx[entry.project.id] != size.height) {
                                        projectHeaderHeightsPx[entry.project.id] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.ProjectConversation -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (entry.nestedUnderRuntime) {
                                            Modifier.runtimeTreeGuide(
                                                lineColor = colors.cardBorder,
                                                xOffset = 27.dp,
                                                isLastInGroup = entry.isLastRowInSection,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                DrawerConversationRow(
                                    summary = entry.summary,
                                    isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                    hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                    isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                    indentLevel = if (entry.nestedUnderRuntime) 2 else 1,
                                    displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                    onVisible = {
                                        if (!coordinator.isVerificationMode) {
                                            coordinator.prioritizeConversationPreload(entry.summary.cascadeId)
                                        }
                                    },
                                    onClick = { onOpenConversation(entry.summary.cascadeId) },
                                    onLongClick = { onLongPressConversation(entry.summary.cascadeId) },
                                )
                            }
                        }

                        is DrawerListEntry.FlatConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                indentLevel = 0,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                onVisible = {
                                    if (!coordinator.isVerificationMode) {
                                        coordinator.prioritizeConversationPreload(entry.summary.cascadeId)
                                    }
                                },
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                onLongClick = { onLongPressConversation(entry.summary.cascadeId) },
                            )
                        }

                        is DrawerListEntry.RecentsSectionHeader -> {
                            DrawerRecentsSectionHeader(
                                recentsGroupId = entry.recentsGroupId,
                                recentsTargetProjectId = entry.recentsTargetProjectId,
                                recentsCount = entry.recentsCount,
                                isRecentsCollapsed = entry.isCollapsed,
                                isSticky = false,
                                coordinator = coordinator,
                                onNewConversation = onNewConversation,
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.RecentsConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                indented = false,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                onVisible = {
                                    if (!coordinator.isVerificationMode) {
                                        coordinator.prioritizeConversationPreload(entry.summary.cascadeId)
                                    }
                                },
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                onLongClick = { onLongPressConversation(entry.summary.cascadeId) },
                            )
                        }
                    }
                }
                if (isDrawerSyncing && !hasAnyVisibleDrawerContent) {
                    item(key = "sidebar-loading-state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp)
                                .testTag("sidebar-loading-state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.2.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = tr("Loading conversations...", "正在加载对话..."),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkSecondary,
                            )
                        }
                    }
                } else if (!hasAnyVisibleDrawerContent && (displayOptions.archivedOnly || displayOptions.filterScopeLabel != "All conversations")) {
                    item(key = "sidebar-empty-filter-state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp, horizontal = 16.dp)
                                .testTag("sidebar-empty-filter-state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (displayOptions.archivedOnly) {
                                    tr("No archived conversations", "暂无已归档对话")
                                } else {
                                    tr("No matching conversations", "暂无符合条件的对话")
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkSecondary,
                            )
                            TextButton(
                                onClick = {
                                    coordinator.workspaceStore.updateDisplayOptions {
                                        it.copy(archivedOnly = false, filterScopeLabel = "All conversations")
                                    }
                                },
                                modifier = Modifier.testTag("btn-sidebar-clear-filter"),
                            ) {
                                Text(
                                    text = tr("Show all conversations", "显示全部对话"),
                                    color = colors.accentPeriwinkle,
                                )
                            }
                        }
                    }
                }
            }

            DrawerStickyHeaderOverlay(
                listState = listState,
                stickyIndexMap = stickyIndexMap,
                sectionHeaderHeightsPx = sectionHeaderHeightsPx,
                projectHeaderHeightsPx = projectHeaderHeightsPx,
                groupBy = groupBy,
                projectsById = projectsById,
                collapsedProjectIds = workspaceState.collapsedProjectIds,
                isPinnedCollapsed = isPinnedCollapsed,
                pinnedEntryCount = pinnedEntryCount,
                recentsGroupId = recentsGroupId,
                recentsTargetProjectId = recentsTargetProjectId,
                recentsCount = recentsItems.size,
                isRecentsCollapsed = isRecentsCollapsed,
                isDrawerSyncing = isDrawerSyncing,
                coordinator = coordinator,
                onOpenDisplayOptions = onOpenDisplayOptions,
                onOpenNewProject = onOpenNewProject,
                onSelectProject = onSelectProject,
                onNewConversation = onNewConversation,
                onOpenProjectCustomizations = onOpenProjectCustomizations,
                onRevealProjectInFinder = onRevealProjectInFinder,
                onCopyProjectName = { name ->
                    clipboardManager.setText(AnnotatedString(name))
                },
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

        // Bottom Settings Footer
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = colors.subtleDivider,
        )
        DrawerNavItem(
            icon = Icons.Rounded.Settings,
            label = tr("Settings", "设置"),
            onClick = onOpenSettings,
            modifier = Modifier
                .padding(vertical = 8.dp)
                .testTag("drawer-settings"),
        )
    }
}

private data class SidebarDrawerSections(
    val pinnedProjectGroups: List<Pair<ProjectWorkspace, List<CascadeSummary>>>,
    val unpinnedGroups: List<Pair<ProjectWorkspace, List<CascadeSummary>>>,
    val runtimeProjectSections: List<Pair<Boolean, List<Pair<ProjectWorkspace, List<CascadeSummary>>>>>,
    val flatItems: List<CascadeSummary>,
    val recentsItems: List<CascadeSummary>,
)

private data class SidebarDrawerProjectionSnapshot(
    val visibleSummaries: List<CascadeSummary>? = null,
    val sections: SidebarDrawerSections? = null,
)

private object SidebarDrawerProjectionCache {
    private val cache = java.util.WeakHashMap<AntigravityCoreCoordinator, SidebarDrawerProjectionSnapshot>()

    @Synchronized
    fun get(coordinator: AntigravityCoreCoordinator): SidebarDrawerProjectionSnapshot? = cache[coordinator]

    @Synchronized
    fun putVisibleSummaries(coordinator: AntigravityCoreCoordinator, summaries: List<CascadeSummary>) {
        val current = cache[coordinator] ?: SidebarDrawerProjectionSnapshot()
        cache[coordinator] = current.copy(visibleSummaries = summaries)
    }

    @Synchronized
    fun putSections(coordinator: AntigravityCoreCoordinator, sections: SidebarDrawerSections) {
        val current = cache[coordinator] ?: SidebarDrawerProjectionSnapshot()
        cache[coordinator] = current.copy(sections = sections)
    }
}

@Composable
private fun DrawerNavItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkLabel,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = colors.inkReading,
        )
    }
}

private fun Modifier.runtimeTreeGuide(
    lineColor: Color,
    xOffset: Dp = 27.dp,
    isLastInGroup: Boolean = false,
): Modifier = drawBehind {
    val x = xOffset.toPx()
    val strokeWidth = 1.dp.toPx()
    val endY = if (isLastInGroup) (size.height - 6.dp.toPx()).coerceAtLeast(0f) else size.height
    drawLine(
        color = lineColor,
        start = Offset(x, 0f),
        end = Offset(x, endY),
        strokeWidth = strokeWidth,
    )
}

private sealed interface DrawerListEntry {
    val key: String

    data class PinnedSectionHeader(val isCollapsed: Boolean, val entryCount: Int) : DrawerListEntry {
        override val key: String = "section-pinned"
    }

    data class PinnedConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "pinned-${summary.cascadeId}"
    }

    data class SectionSpacer(override val key: String, val heightDp: Int) : DrawerListEntry

    data class ProjectsSectionHeader(val groupBy: DisplayGroupBy) : DrawerListEntry {
        override val key: String = "section-projects"
    }

    data class RuntimeSectionHeader(val isCloud: Boolean, val isFirstSection: Boolean) : DrawerListEntry {
        override val key: String = if (isCloud) "section-projects-cloud" else "section-projects-local"
    }

    data class ProjectHeader(
        val project: ProjectWorkspace,
        val projectItems: List<CascadeSummary>,
        val isCollapsed: Boolean,
        val nestedUnderRuntime: Boolean,
        val isLastProjectInSection: Boolean,
        val isPinnedGroup: Boolean,
    ) : DrawerListEntry {
        override val key: String = if (isPinnedGroup) "pinned-project-header-${project.id}" else "project-header-${project.id}"
    }

    data class ProjectConversation(
        val project: ProjectWorkspace,
        val summary: CascadeSummary,
        val nestedUnderRuntime: Boolean,
        val isLastRowInSection: Boolean,
        val isPinnedGroup: Boolean,
    ) : DrawerListEntry {
        override val key: String = (if (isPinnedGroup) "pinned-proj-" else "proj-") + "${project.id}-${summary.cascadeId}"
    }

    data class FlatConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "flat-${summary.cascadeId}"
    }

    data class RecentsSectionHeader(
        val recentsGroupId: String,
        val recentsTargetProjectId: String,
        val recentsCount: Int,
        val isCollapsed: Boolean,
    ) : DrawerListEntry {
        override val key: String = "section-recents"
    }

    data class RecentsConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "recents-${summary.cascadeId}"
    }
}

@Composable
private fun DrawerPinnedSectionHeader(
    isCollapsed: Boolean,
    entryCount: Int,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val view = LocalView.current
    val pinnedLabel = tr("Pinned", "已置顶")
    val togglePinned = {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        coordinator.workspaceStore.togglePinnedSectionCollapsed(
            persist = !coordinator.isVerificationMode,
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = togglePinned)
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
            .semantics {
                stateDescription = if (isCollapsed) "collapsed" else "expanded"
            }
            .testTag(if (isSticky) "sticky-section-pinned" else "sidebar-section-pinned"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = pinnedLabel,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isCollapsed) {
            Surface(
                shape = RoundedCornerShape(100.dp),
                color = colors.surfaceActiveTab,
                modifier = Modifier.testTag(
                    if (isSticky) "sticky-pinned-collapsed-count" else "sidebar-pinned-collapsed-count",
                ),
            ) {
                Text(
                    text = "$entryCount",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkMuted,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        IconButton(
            onClick = togglePinned,
            modifier = Modifier
                .size(34.dp)
                .testTag(if (isSticky) "sticky-btn-toggle-pinned" else "btn-toggle-pinned"),
        ) {
            Icon(
                imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (isCollapsed) {
                    tr("Expand $pinnedLabel", "展开 $pinnedLabel")
                } else {
                    tr("Collapse $pinnedLabel", "收起 $pinnedLabel")
                },
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun DrawerProjectsSectionHeader(
    groupBy: DisplayGroupBy,
    isSticky: Boolean,
    isDrawerSyncing: Boolean = false,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
            .testTag(if (isSticky) "sticky-section-projects" else "sidebar-section-projects"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (groupBy == DisplayGroupBy.NONE) {
                    tr("Conversations", "对话")
                } else {
                    tr("Projects", "项目")
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkSecondary,
            )
            if (isDrawerSyncing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.testTag(
                        if (isSticky) "sticky-sidebar-syncing-indicator" else "sidebar-syncing-indicator",
                    ),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 1.8.dp,
                        color = colors.inkSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = tr("Syncing", "同步中"),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkMuted,
                    )
                }
            }
        }
        IconButton(
            onClick = onOpenDisplayOptions,
            modifier = Modifier
                .size(38.dp)
                .testTag(if (isSticky) "sticky-btn-display-options" else "btn-display-options"),
        ) {
            Icon(
                imageVector = Icons.Rounded.FilterList,
                contentDescription = tr("Display options", "显示选项"),
                tint = colors.inkLabel,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(
            onClick = onOpenNewProject,
            modifier = Modifier
                .size(38.dp)
                .testTag(if (isSticky) "sticky-btn-create-project" else "btn-create-project"),
        ) {
            Icon(
                imageVector = Icons.Rounded.CreateNewFolder,
                contentDescription = tr("New project", "新建项目"),
                tint = colors.inkLabel,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerRecentsSectionHeader(
    recentsGroupId: String,
    recentsTargetProjectId: String,
    recentsCount: Int,
    isRecentsCollapsed: Boolean,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onNewConversation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    var recentsMenuExpanded by remember { mutableStateOf(false) }
    val recentsLabel = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近")
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        coordinator.workspaceStore.toggleProjectExpanded(
                            projectId = recentsGroupId,
                            persist = !coordinator.isVerificationMode,
                        )
                    },
                    onLongClick = { recentsMenuExpanded = true },
                )
                .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
                .testTag(if (isSticky) "sticky-section-recents" else "project-header-$recentsGroupId"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = recentsLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isRecentsCollapsed) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = colors.surfaceActiveTab,
                    modifier = Modifier.testTag(
                        if (isSticky) "sticky-project-collapsed-count-$recentsGroupId" else "project-collapsed-count-$recentsGroupId",
                    ),
                ) {
                    Text(
                        text = "$recentsCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            IconButton(
                onClick = {
                    coordinator.workspaceStore.toggleProjectExpanded(
                        projectId = recentsGroupId,
                        persist = !coordinator.isVerificationMode,
                    )
                },
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-toggle-$recentsGroupId" else "project-toggle-$recentsGroupId"),
            ) {
                Icon(
                    imageVector = if (isRecentsCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isRecentsCollapsed) {
                        tr("Expand $recentsLabel", "展开 $recentsLabel")
                    } else {
                        tr("Collapse $recentsLabel", "收起 $recentsLabel")
                    },
                    tint = colors.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { onNewConversation(recentsTargetProjectId) },
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-add-$recentsGroupId" else "project-add-$recentsGroupId"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = tr("New conversation", "新建会话"),
                    tint = colors.inkLabel,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (recentsMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { recentsMenuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag(if (isSticky) "sticky-project-context-menu-$recentsGroupId" else "project-context-menu-$recentsGroupId"),
            ) {
                DropdownMenuItem(
                    text = { Text(tr("New conversation", "新建会话"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        recentsMenuExpanded = false
                        onNewConversation(recentsTargetProjectId)
                    },
                    modifier = Modifier.testTag("project-menu-new-conv-$recentsGroupId"),
                )
            }
        }
    }
}

@Composable
private fun DrawerStickyHeaderOverlay(
    listState: androidx.compose.foundation.lazy.LazyListState,
    stickyIndexMap: DrawerStickyIndexMap,
    sectionHeaderHeightsPx: MutableMap<DrawerStickySectionKind, Int>,
    projectHeaderHeightsPx: MutableMap<String, Int>,
    groupBy: DisplayGroupBy,
    projectsById: Map<String, Pair<ProjectWorkspace, List<CascadeSummary>>>,
    collapsedProjectIds: Set<String>,
    isPinnedCollapsed: Boolean,
    pinnedEntryCount: Int,
    recentsGroupId: String,
    recentsTargetProjectId: String,
    recentsCount: Int,
    isRecentsCollapsed: Boolean,
    isDrawerSyncing: Boolean = false,
    coordinator: AntigravityCoreCoordinator,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit,
    onNewConversation: (String) -> Unit,
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit,
    onRevealProjectInFinder: (projectId: String) -> Unit,
    onCopyProjectName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val density = LocalDensity.current

    val stickyState by remember(listState, stickyIndexMap) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val rawVisible = layoutInfo.visibleItemsInfo
            val visibleMetrics = ArrayList<DrawerVisibleItemMetric>(rawVisible.size)
            for (i in rawVisible.indices) {
                val item = rawVisible[i]
                visibleMetrics.add(
                    DrawerVisibleItemMetric(
                        index = item.index,
                        offset = item.offset,
                        size = item.size,
                    ),
                )
            }
            resolveDrawerStickyState(
                indexMap = stickyIndexMap,
                firstVisibleIndex = listState.firstVisibleItemIndex,
                firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
                visibleItems = visibleMetrics,
                cachedSectionHeaderHeightsPx = sectionHeaderHeightsPx,
                cachedProjectHeaderHeightsPx = projectHeaderHeightsPx,
            )
        }
    }

    val stickyHeaderIdentity by remember(listState, stickyIndexMap) {
        derivedStateOf {
            Triple(stickyState.activeSection, stickyState.activeProject, stickyState.tier1HeightPx)
        }
    }
    val activeSection = stickyHeaderIdentity.first ?: return
    val activeProjectRange = stickyHeaderIdentity.second
    val tier1HeightPx = stickyHeaderIdentity.third
    val activeProjectPair = activeProjectRange?.let { projectsById[it.projectId] }
    val showTier2 = activeProjectRange != null && activeProjectPair != null && activeProjectRange.projectId !in collapsedProjectIds

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("sticky-drawer-overlay"),
    ) {
        if (showTier2 && activeProjectRange != null && activeProjectPair != null) {
            val (project, projectItems) = activeProjectPair
            val tier1HeightDp = with(density) { tier1HeightPx.coerceAtLeast(0).toDp() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = tier1HeightDp)
                    .graphicsLayer {
                        val pushOffset = stickyState.tier1OffsetYPx + stickyState.tier2OffsetYPx
                        translationY = pushOffset.toFloat()
                    }
                    .background(colors.surfaceObsidian)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .zIndex(0f),
            ) {
                DrawerProjectHeaderRow(
                    project = project,
                    projectItems = projectItems,
                    isCollapsed = false,
                    nestedUnderRuntime = activeProjectRange.nestedUnderRuntime,
                    isLastProjectInSection = false,
                    isPinnedGroup = activeProjectRange.isPinnedGroup,
                    isSticky = true,
                    coordinator = coordinator,
                    onSelectProject = onSelectProject,
                    onNewConversation = onNewConversation,
                    onOpenProjectCustomizations = onOpenProjectCustomizations,
                    onRevealProjectInFinder = onRevealProjectInFinder,
                    onCopyProjectName = onCopyProjectName,
                    modifier = Modifier.onSizeChanged { size ->
                        if (size.height > 0 && projectHeaderHeightsPx[project.id] != size.height) {
                            projectHeaderHeightsPx[project.id] = size.height
                        }
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.subtleDivider,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = stickyState.tier1OffsetYPx.toFloat()
                }
                .background(colors.surfaceObsidian)
                .pointerInput(Unit) { detectTapGestures { } }
                .zIndex(1f),
        ) {
            when (activeSection) {
                DrawerStickySectionKind.PINNED -> {
                    DrawerPinnedSectionHeader(
                        isCollapsed = isPinnedCollapsed,
                        entryCount = pinnedEntryCount,
                        isSticky = true,
                        coordinator = coordinator,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] = size.height
                            }
                        },
                    )
                }

                DrawerStickySectionKind.PROJECTS -> {
                    DrawerProjectsSectionHeader(
                        groupBy = groupBy,
                        isSticky = true,
                        isDrawerSyncing = isDrawerSyncing,
                        onOpenDisplayOptions = onOpenDisplayOptions,
                        onOpenNewProject = onOpenNewProject,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] = size.height
                            }
                        },
                    )
                }

                DrawerStickySectionKind.RECENTS -> {
                    DrawerRecentsSectionHeader(
                        recentsGroupId = recentsGroupId,
                        recentsTargetProjectId = recentsTargetProjectId,
                        recentsCount = recentsCount,
                        isRecentsCollapsed = isRecentsCollapsed,
                        isSticky = true,
                        coordinator = coordinator,
                        onNewConversation = onNewConversation,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] = size.height
                            }
                        },
                    )
                }
            }
            if (!showTier2) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.subtleDivider,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerProjectHeaderRow(
    project: ProjectWorkspace,
    projectItems: List<CascadeSummary>,
    isCollapsed: Boolean,
    nestedUnderRuntime: Boolean,
    isLastProjectInSection: Boolean,
    isPinnedGroup: Boolean,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onSelectProject: (String) -> Unit,
    onNewConversation: (String) -> Unit,
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit,
    onRevealProjectInFinder: (projectId: String) -> Unit,
    onCopyProjectName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val isCloudProject = project.runtime == ProjectRuntimeTarget.CLOUD
    val isLocalProject = !isCloudProject
    val hasVisibleItems = !isCollapsed && projectItems.isNotEmpty()
    val displayProjectName = if (coordinator.isVerificationMode && isCloudProject && !project.name.contains("/")) {
        "acme/${project.name}"
    } else {
        project.name
    }
    var projectMenuExpanded by remember(project.id, isSticky) { mutableStateOf(false) }
    val leadingIcon = when {
        nestedUnderRuntime -> Icons.Rounded.Folder
        isCloudProject -> Icons.Rounded.Cloud
        else -> Icons.Rounded.Computer
    }
    val leadingTint = if (isCloudProject) {
        colors.accentPeriwinkle.copy(alpha = 0.88f)
    } else {
        colors.inkSecondary
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (nestedUnderRuntime) {
                    Modifier.runtimeTreeGuide(
                        lineColor = colors.cardBorder,
                        xOffset = 27.dp,
                        isLastInGroup = !isSticky && isLastProjectInSection && !hasVisibleItems,
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = if (nestedUnderRuntime) 38.dp else 20.dp, end = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (projectItems.isNotEmpty()) {
                            coordinator.workspaceStore.toggleProjectExpanded(
                                projectId = project.id,
                                persist = !coordinator.isVerificationMode,
                            )
                        } else {
                            onSelectProject(project.id)
                        }
                    },
                    onLongClick = { projectMenuExpanded = true },
                )
                .padding(top = 6.dp, bottom = 4.dp)
                .semantics {
                    stateDescription = if (isCloudProject) "cloud" else "local"
                }
                .testTag(if (isSticky) "sticky-project-header-${project.id}" else "project-header-${project.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier
                    .size(17.dp)
                    .semantics {
                        stateDescription = if (isCloudProject) "cloud" else "local"
                    }
                    .testTag(if (isSticky) "sticky-project-runtime-icon-${project.id}" else "project-runtime-icon-${project.id}"),
            )
            Text(
                text = displayProjectName,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isPinnedGroup) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = tr("Pinned project", "已置顶项目"),
                    tint = colors.accentPeriwinkle.copy(alpha = 0.88f),
                    modifier = Modifier
                        .size(13.dp)
                        .testTag(if (isSticky) "sticky-project-pinned-badge-${project.id}" else "project-pinned-badge-${project.id}"),
                )
            }
            if (isCollapsed && projectItems.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = colors.surfaceActiveTab,
                    modifier = Modifier.testTag(if (isSticky) "sticky-project-collapsed-count-${project.id}" else "project-collapsed-count-${project.id}"),
                ) {
                    Text(
                        text = "${projectItems.size}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            if (projectItems.isNotEmpty()) {
                IconButton(
                    onClick = {
                        coordinator.workspaceStore.toggleProjectExpanded(
                            projectId = project.id,
                            persist = !coordinator.isVerificationMode,
                        )
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag(if (isSticky) "sticky-project-toggle-${project.id}" else "project-toggle-${project.id}"),
                ) {
                    Icon(
                        imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isCollapsed) {
                            tr("Expand ${project.name}", "展开 ${project.name}")
                        } else {
                            tr("Collapse ${project.name}", "收起 ${project.name}")
                        },
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(
                onClick = { onNewConversation(project.id) },
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-add-${project.id}" else "project-add-${project.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = tr("New conversation in ${project.name}", "在 ${project.name} 中新建会话"),
                    tint = colors.inkLabel,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (projectMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag(if (isSticky) "sticky-project-context-menu-${project.id}" else "project-context-menu-${project.id}"),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isPinnedGroup) {
                                tr("Unpin project", "取消置顶项目")
                            } else {
                                tr("Pin project", "置顶项目")
                            },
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
                        projectMenuExpanded = false
                        coordinator.toggleProjectPinned(project.id)
                    },
                    modifier = Modifier.testTag("project-menu-pin-${project.id}"),
                )
                DropdownMenuItem(
                    text = { Text(tr("Copy project name", "复制项目名称"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onCopyProjectName(displayProjectName)
                    },
                    modifier = Modifier.testTag("project-menu-copy-name-${project.id}"),
                )
                HorizontalDivider(color = colors.subtleDivider)
                DropdownMenuItem(
                    text = { Text(tr("New conversation in project", "在项目中新建会话"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onNewConversation(project.id)
                    },
                    modifier = Modifier.testTag("project-menu-new-conv-${project.id}"),
                )
                DropdownMenuItem(
                    text = { Text(tr("Project rules & skills", "项目规则与技能"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onOpenProjectCustomizations(project.id, project.name)
                    },
                    modifier = Modifier.testTag("project-menu-rules-skills-${project.id}"),
                )
                if (isLocalProject) {
                    DropdownMenuItem(
                        text = { Text(tr("Reveal in Finder on Mac", "在 Mac 访达中显示"), color = colors.inkReading) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Computer,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            projectMenuExpanded = false
                            onRevealProjectInFinder(project.id)
                        },
                        modifier = Modifier.testTag("project-menu-reveal-finder-${project.id}"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerConversationRow(
    summary: CascadeSummary,
    isSelected: Boolean,
    hasFailedSend: Boolean = false,
    isRetryingSend: Boolean = false,
    indented: Boolean = false,
    indentLevel: Int = if (indented) 1 else 0,
    displayTitle: String = summary.title,
    onVisible: () -> Unit = {},
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val outerStartPadding = if (indentLevel >= 2) 32.dp else 10.dp
    val innerStartPadding = when {
        indentLevel >= 2 -> 24.dp
        indentLevel == 1 -> 36.dp
        else -> 10.dp
    }
    val containerModifier = if (isSelected) {
        Modifier
            .fillMaxWidth()
            .padding(start = outerStartPadding, end = 10.dp, top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(colors.surfaceActiveTab)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(start = outerStartPadding, end = 10.dp, top = 1.dp, bottom = 1.dp)
            .clip(RoundedCornerShape(12.dp))
    }

    Row(
        modifier = containerModifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(
                start = innerStartPadding,
                end = 14.dp,
                top = 12.dp,
                bottom = 12.dp,
            )
            .testTag("conversation-row-${summary.cascadeId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                fontWeight = if (isSelected || summary.isUnread) FontWeight.Medium else FontWeight.Normal,
            ),
            color = colors.inkReading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        DrawerConversationTrailingIndicator(
            summary = summary,
            hasFailedSend = hasFailedSend,
            isRetryingSend = isRetryingSend,
        )
    }
}

@Composable
internal fun DrawerConversationTrailingIndicator(
    summary: CascadeSummary,
    hasFailedSend: Boolean = false,
    isRetryingSend: Boolean = false,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    when {
        hasFailedSend -> {
            DrawerFailedSendDot(
                cascadeId = summary.cascadeId,
                tagPrefix = "drawer-failed-dot",
                outerSize = 18.dp,
            )
        }

        isRetryingSend -> {
            val retryingDesc = tr("Retrying send", "正在重试发送")
            Box(
                modifier = Modifier
                    .semantics { contentDescription = retryingDesc }
                    .testTag("drawer-retrying-${summary.cascadeId}"),
                contentAlignment = Alignment.Center,
            ) {
                MiniProgressRing(
                    color = colors.statusWaiting,
                    trackColor = colors.ringTrack,
                    size = 14.dp,
                )
            }
        }

        summary.pendingInteractionTitle != null ||
            summary.status == CortexStepStatus.WAITING ||
            summary.status == CortexStepStatus.BLOCKED -> {
            if (summary.cascadeId == "cas-flaky-settlement") {
                StatusDot(color = colors.statusRunning, size = 8.dp, glow = false)
            } else {
                StatusDot(color = colors.statusWaiting, size = 8.dp, glow = false)
            }
        }

        summary.status == CortexStepStatus.IN_PROGRESS || summary.status == CortexStepStatus.PENDING -> {
            MiniProgressRing(
                color = colors.statusRunning,
                trackColor = colors.ringTrack,
                size = 15.dp,
            )
        }

        summary.isUnread -> {
            StatusDot(color = colors.statusRunning, size = 8.dp, glow = false)
        }

        else -> {
            Text(
                text = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                color = colors.inkMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DrawerFailedSendDot(
    cascadeId: String,
    tagPrefix: String,
    outerSize: Dp = 18.dp,
) {
    val colors = MaterialTheme.antigravityColors
    val failedDesc = tr("Send failed", "发送失败")
    Box(
        modifier = Modifier
            .size(outerSize)
            .semantics { contentDescription = failedDesc }
            .testTag("$tagPrefix-$cascadeId"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(outerSize)
                .clip(CircleShape)
                .background(colors.statusError.copy(alpha = 0.22f)),
        )
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.statusError),
        )
    }
}

@Composable
internal fun MiniProgressRing(
    color: Color,
    trackColor: Color,
    size: Dp = 15.dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color = trackColor, style = stroke)
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 120f,
            useCenter = false,
            style = stroke,
        )
    }
}

internal fun hostScopeMenuIconTint(
    colors: AntigravityExtendedColors,
    isSelected: Boolean,
): Color = if (isSelected) colors.accentPeriwinkle else colors.inkSecondary

internal fun hostDeviceMenuGlyphColor(
    colors: AntigravityExtendedColors,
    isOnline: Boolean,
    isSelected: Boolean,
): Color {
    val baseColor = if (isSelected) colors.accentPeriwinkle else colors.inkReading
    val glyphAlpha = if (isOnline) {
        if (isSelected) 1.0f else 0.90f
    } else {
        if (isSelected) 0.82f else 0.48f
    }
    return baseColor.copy(alpha = glyphAlpha)
}

@Composable
private fun HostDeviceMenuIcon(
    isOnline: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val glyphColor = hostDeviceMenuGlyphColor(
        colors = colors,
        isOnline = isOnline,
        isSelected = isSelected,
    )
    val statusColor = if (isOnline) colors.statusDone else colors.statusError

    Canvas(
        modifier = modifier
            .size(width = 24.dp, height = 20.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val strokeWidth = 1.6.dp.toPx()
        val screenLeft = 3.2.dp.toPx()
        val screenTop = 4.6.dp.toPx()
        val screenWidth = 15.1.dp.toPx()
        val screenHeight = 9.8.dp.toPx()
        val screenCorner = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx())

        if (isSelected) {
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(screenLeft, screenTop),
                size = Size(screenWidth, screenHeight),
                cornerRadius = screenCorner,
            )
        } else {
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(screenLeft + strokeWidth / 2f, screenTop + strokeWidth / 2f),
                size = Size(screenWidth - strokeWidth, screenHeight - strokeWidth),
                cornerRadius = screenCorner,
                style = Stroke(width = strokeWidth),
            )
        }

        val baseHeight = 1.8.dp.toPx()
        val baseLeft = 1.2.dp.toPx()
        val baseWidth = 19.1.dp.toPx()
        val baseTop = screenTop + screenHeight + 0.5.dp.toPx()
        drawRoundRect(
            color = glyphColor,
            topLeft = Offset(baseLeft, baseTop),
            size = Size(baseWidth, baseHeight),
            cornerRadius = CornerRadius(baseHeight / 2f, baseHeight / 2f),
        )

        val dotCenter = Offset(19.5.dp.toPx(), 4.8.dp.toPx())
        drawCircle(
            color = Color.Transparent,
            radius = 4.2.dp.toPx(),
            center = dotCenter,
            blendMode = BlendMode.Clear,
        )
        if (isOnline) {
            drawCircle(
                color = statusColor,
                radius = 3.0.dp.toPx(),
                center = dotCenter,
            )
        } else {
            val ringStroke = 1.5.dp.toPx()
            drawCircle(
                color = statusColor,
                radius = 3.0.dp.toPx() - ringStroke / 2f,
                center = dotCenter,
                style = Stroke(width = ringStroke),
            )
        }
    }
}

internal fun shouldShowHomeCloudReauthBanner(
    isVerificationMode: Boolean,
    connectionState: dev.antigravity.shared.domain.ConnectionState,
    isConnectingToHost: Boolean,
): Boolean = !isVerificationMode &&
    connectionState.hasPairedBackend &&
    connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
    connectionState.requiresCloudSignIn &&
    !isConnectingToHost &&
    !connectionState.isConnecting &&
    connectionState.lifecyclePhase !is dev.antigravity.shared.protocol.ConnectionLifecyclePhase.Connecting
