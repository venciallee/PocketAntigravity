package dev.antigravity.android.ui.home

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.ComposerMorphingToolbar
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope

    var hostMenuExpanded by remember { mutableStateOf(false) }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var branchMenuExpanded by remember { mutableStateOf(false) }
    var isSearchOpen by rememberSaveable(initialSearchOpen) { mutableStateOf(initialSearchOpen) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var draftText by rememberSaveable(composerDraftOverride) {
        mutableStateOf(composerDraftOverride ?: "")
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
    val selectedProject = remember(allProjects, workspaceState.selectedProjectId, hostScope, isExplicitNoProjectSelected) {
        if (isExplicitNoProjectSelected) {
            null
        } else {
            allProjects.firstOrNull { it.id == workspaceState.selectedProjectId }
                ?: when (hostScope) {
                    AgentsHostFilterScope.AntigravityCloud ->
                        allProjects.firstOrNull { it.runtime == ProjectRuntimeTarget.CLOUD }
                            ?: allProjects.firstOrNull()
                    else ->
                        allProjects.firstOrNull { it.runtime != ProjectRuntimeTarget.CLOUD }
                            ?: allProjects.firstOrNull()
                }
        }
    }
    val isCloudOnlyOnline = !coordinator.isVerificationMode && connectionState.isCloudOnlyOnline
    val selectedProjectName = when {
        isExplicitNoProjectSelected -> tr("No Project", "无项目")
        selectedProject != null -> selectedProject.name
        !coordinator.isVerificationMode && syncState.isRefreshing -> tr("Loading...", "加载中…")
        !coordinator.isVerificationMode -> tr("No Project", "无项目")
        else -> "ledger-svc"
    }
    val isSelectedProjectCloud = selectedProject?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
        ?: (hostScope is AgentsHostFilterScope.AntigravityCloud ||
            (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline))
    LaunchedEffect(selectedProject?.id, hostScope, isExplicitNoProjectSelected) {
        if (isExplicitNoProjectSelected) {
            if (workspaceState.selectedProjectId != AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME) {
                coordinator.workspaceStore.selectProject(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
            }
            return@LaunchedEffect
        }
        val targetProject = selectedProject
        if (targetProject != null && workspaceState.selectedProjectId != targetProject.id) {
            coordinator.workspaceStore.selectProject(targetProject.id)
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
        chatState.stepsByCascadeId,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        syncState.summaries.filter {
            !coordinator.isUnsentLocalNewConversation(it.cascadeId) &&
                coordinator.summaryMatchesHostScope(it, hostScope)
        }
    }

    val needsApprovalSummary = remember(scopedSummaries, coordinator.isVerificationMode) {
        scopedSummaries.firstOrNull {
            !it.isArchived && (it.pendingInteractionTitle != null || it.status == CortexStepStatus.WAITING || it.status == CortexStepStatus.BLOCKED)
        } ?: if (coordinator.isVerificationMode) {
            scopedSummaries.firstOrNull { it.cascadeId == "cas-rate-limiter" }
        } else {
            null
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
        draftText = ""
        isSlashPopupDismissed = false
        when (cmd.command.lowercase()) {
            "/model" -> onOpenModelPicker()
            "/permissions" -> onOpenPermissionsPreset(isSelectedProjectCloud)
            "/voice" -> onOpenVoiceMode()
            "/new" -> coordinator.workspaceStore.clearComposerChips()
            else -> return false
        }
        return true
    }

    fun submitHomePrompt() {
        voiceController.stopRecording()
        val rawText = draftText.trim()
        val workflowPrefix = chatState.composerWorkflowCommand?.trim().orEmpty()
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
            draftText = ""
            coordinator.workspaceStore.clearComposerChips()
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
        draftText = ""
        coordinator.workspaceStore.clearComposerChips()
        onOpenConversation(draftId)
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
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onOpenSidebar,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-sidebar"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = tr("Open sidebar", "打开侧边栏"),
                        tint = colors.inkReading,
                        modifier = Modifier.size(24.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box {
                        Surface(
                            onClick = {
                                hostMenuExpanded = true
                                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend) {
                                    scope.launch {
                                        try {
                                            coordinator.refreshAvailableRelayHostsIfStale(
                                                minIntervalMs = 5_000L,
                                                verifyEndToEnd = false,
                                            )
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
                                        tint = if (isAllHostsSelected) colors.inkReading else colors.inkSecondary,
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
                                        tint = if (isCloudSelected) colors.inkReading else colors.inkSecondary,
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

            if (!coordinator.isVerificationMode &&
                connectionState.hasPairedBackend &&
                connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
                connectionState.requiresCloudSignIn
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
                                .padding(horizontal = 32.dp),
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
                            }
                        }

                        // Needs approval banner directly above composer (hidden while `/` or `@` popup is open)
                        if (homeSlashMatches.isEmpty() && homeMentionContext == null && showNeedsApprovalBanner && needsApprovalSummary != null) {
                            val needsApprovalText = tr("Needs approval", "等待审批")
                            Surface(
                                onClick = { onOpenConversation(needsApprovalSummary.cascadeId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 14.dp)
                                    .defaultMinSize(minHeight = 52.dp)
                                    .testTag("home-needs-approval-banner"),
                                shape = RoundedCornerShape(18.dp),
                                color = colors.surfaceAmberTint,
                                border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.22f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                            withStyle(SpanStyle(color = colors.inkReading)) {
                                                append(coordinator.displayTitleForSummary(needsApprovalSummary))
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = tr("Open approval", "打开审批"),
                                        tint = colors.inkLabel,
                                        modifier = Modifier.size(20.dp),
                                    )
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
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(modifier = Modifier.weight(1f, fill = false)) {
                                val isNoProjectActive = isExplicitNoProjectSelected ||
                                    (selectedProject == null && !coordinator.isVerificationMode && !syncState.isRefreshing)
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
                                            coordinator.workspaceStore.selectProject(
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
                                                        coordinator.workspaceStore.selectProject(project.id)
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
                                                        coordinator.workspaceStore.selectProject(project.id)
                                                    },
                                                    modifier = Modifier.testTag("home-project-option-${project.id}"),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (selectedProject != null) {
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

                                val cleanHomeWorkflow = chatState.composerWorkflowCommand?.trim().orEmpty()
                                if (cleanHomeWorkflow.isNotEmpty()) {
                                    val workflowName = cleanHomeWorkflow.removePrefix("/")
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            onClick = { coordinator.chatStore.setComposerWorkflowCommand(null) },
                                            shape = CircleShape,
                                            color = colors.surfaceElevated,
                                            border = BorderStroke(1.dp, colors.cardBorder),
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
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = workflowName,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.inkReading,
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = tr("Remove workflow", "移除工作流"),
                                                    tint = colors.inkSecondary,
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

                                BasicTextField(
                                    value = draftText,
                                    onValueChange = { updated ->
                                        voiceController.handleUserDraftChanged(updated)
                                        draftText = updated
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
                                    !chatState.composerWorkflowCommand.isNullOrBlank()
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
                                    isFinishingForSend = voiceController.isFinishingForSend,
                                    waveformSamples = voiceController.waveformSamples,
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
                                            draftText = updated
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
                                                    onDraftUpdated = { draftText = it },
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
                                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: err::class.simpleName,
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
                                    draftText = SlashCommandItem.applySelection(cmd, draftText)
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
                                draftText = dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText)
                            },
                            isGoogleDriveEnabled = isGoogleDriveEnabled,
                            onSelectGoogleDrive = {
                                if (isGoogleDriveEnabled) {
                                    val base = dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText)
                                    draftText = dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                        base,
                                        token = "@drive:",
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
                    draftText = dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                        draftText,
                        token = token,
                    )
                    isMentionPopupDismissed = false
                },
                onTriggerActions = {
                    isMentionPopupDismissed = true
                    isSlashPopupDismissed = false
                    val prepared = dev.antigravity.shared.model.MentionContextEngine.prepareSlashTriggerDraft(draftText)
                    if (prepared != null) {
                        draftText = prepared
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
    val trimmedQuery = query.trim()
    val filtered = remember(summaries, trimmedQuery) {
        val q = trimmedQuery.lowercase()
        val nonArchived = summaries
            .distinctBy { it.cascadeId }
            .filter { !it.isArchived && !coordinator.isUnsentLocalNewConversation(it.cascadeId) }
        if (q.isEmpty()) {
            nonArchived.take(12)
        } else {
            nonArchived.filter { s ->
                coordinator.displayTitleForSummary(s).lowercase().contains(q) ||
                    s.projectSlug.lowercase().contains(q) ||
                    s.statusSubtitle.lowercase().contains(q)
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
                    LaunchedEffect(item.cascadeId, item.hasResolvedTitle) {
                        if (!coordinator.isVerificationMode) {
                            coordinator.prioritizeConversationPreload(item.cascadeId)
                        }
                    }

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

@OptIn(ExperimentalFoundationApi::class)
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
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val displayOptions = workspaceState.displayOptions
    val hostScope = connectionState.selectedHostScope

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

    val visibleSummaries = remember(
        syncState.summaries,
        chatState.stepsByCascadeId,
        displayOptions,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val filtered = syncState.summaries
            .distinctBy { it.cascadeId }
            .filter { s ->
                if (coordinator.isUnsentLocalNewConversation(s.cascadeId)) return@filter false
                val matchesArchive = if (displayOptions.archivedOnly) s.isArchived else !s.isArchived
                val matchesActiveOnly = displayOptions.filterScopeLabel != "Active only" ||
                    s.status == CortexStepStatus.IN_PROGRESS ||
                    s.status == CortexStepStatus.PENDING ||
                    s.status == CortexStepStatus.WAITING ||
                    s.status == CortexStepStatus.BLOCKED
                coordinator.summaryMatchesHostScope(s, hostScope) && matchesArchive && matchesActiveOnly
            }
        val comparator: Comparator<CascadeSummary> = when (displayOptions.sortBy) {
            ConversationSortField.LAST_UPDATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.DATE_CREATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.TITLE -> compareBy { it.title.lowercase() }
        }
        if (displayOptions.sortBy == ConversationSortField.TITLE) {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
        } else {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator.reversed()) else filtered.sortedWith(comparator)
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

        // Scrollable Pinned & Projects list
        val clipboardManager = LocalClipboardManager.current
        val groupBy = displayOptions.groupBy
        val consumedIds = mutableSetOf<String>()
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
        val pinnedProjectGroups = if (displayOptions.archivedOnly || groupBy == DisplayGroupBy.NONE) {
            emptyList()
        } else {
            dedupedGroups.filter { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
        }
        val unpinnedGroups = if (displayOptions.archivedOnly || groupBy == DisplayGroupBy.NONE) {
            dedupedGroups
        } else {
            dedupedGroups.filterNot { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (pinnedItems.isNotEmpty() || pinnedProjectGroups.isNotEmpty()) {
                val isPinnedCollapsed =
                    WorkspaceAndAutomationStore.PINNED_SECTION_COLLAPSE_ID in workspaceState.collapsedProjectIds
                val pinnedEntryCount = pinnedItems.size + pinnedProjectGroups.size
                item(key = "section-pinned") {
                    val view = LocalView.current
                    val pinnedLabel = tr("Pinned", "已置顶")
                    val togglePinned = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        coordinator.workspaceStore.togglePinnedSectionCollapsed(
                            persist = !coordinator.isVerificationMode,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = togglePinned)
                            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
                            .semantics {
                                stateDescription = if (isPinnedCollapsed) "collapsed" else "expanded"
                            }
                            .testTag("sidebar-section-pinned"),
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
                        if (isPinnedCollapsed) {
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = colors.surfaceActiveTab,
                                modifier = Modifier.testTag("sidebar-pinned-collapsed-count"),
                            ) {
                                Text(
                                    text = "$pinnedEntryCount",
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
                                .testTag("btn-toggle-pinned"),
                        ) {
                            Icon(
                                imageVector = if (isPinnedCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (isPinnedCollapsed) {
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
                if (!isPinnedCollapsed) {
                    items(pinnedItems, key = { "pinned-${it.cascadeId}" }) { summary ->
                        DrawerConversationRow(
                            summary = summary,
                            isSelected = summary.cascadeId == activeHighlightCascadeId,
                            indentLevel = 0,
                            displayTitle = coordinator.displayTitleForSummary(summary),
                            onVisible = {
                                if (!coordinator.isVerificationMode) {
                                    coordinator.prioritizeConversationPreload(summary.cascadeId)
                                }
                            },
                            onClick = { onOpenConversation(summary.cascadeId) },
                            onLongClick = { onLongPressConversation(summary.cascadeId) },
                        )
                    }
                    pinnedProjectGroups.forEach { (project, projectItems) ->
                        drawerProjectGroupItems(
                            project = project,
                            projectItems = projectItems,
                            isCollapsed = project.id in workspaceState.collapsedProjectIds,
                            nestedUnderRuntime = false,
                            isLastProjectInSection = false,
                            isPinnedGroup = true,
                            activeHighlightCascadeId = activeHighlightCascadeId,
                            coordinator = coordinator,
                            onSelectProject = onSelectProject,
                            onNewConversation = onNewConversation,
                            onOpenProjectCustomizations = onOpenProjectCustomizations,
                            onRevealProjectInFinder = onRevealProjectInFinder,
                            onOpenConversation = onOpenConversation,
                            onLongPressConversation = onLongPressConversation,
                            onCopyProjectName = { name ->
                                clipboardManager.setText(AnnotatedString(name))
                            },
                        )
                    }
                }
            }

            // Projects / Conversations Section Header with Display Options + Create Project icons
            item(key = "section-projects") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onOpenDisplayOptions,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("btn-display-options"),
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
                            .testTag("btn-create-project"),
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

            when (groupBy) {
                DisplayGroupBy.PROJECT -> {
                    unpinnedGroups.forEach { (project, projectItems) ->
                        drawerProjectGroupItems(
                            project = project,
                            projectItems = projectItems,
                            isCollapsed = project.id in workspaceState.collapsedProjectIds,
                            nestedUnderRuntime = false,
                            isLastProjectInSection = false,
                            isPinnedGroup = false,
                            activeHighlightCascadeId = activeHighlightCascadeId,
                            coordinator = coordinator,
                            onSelectProject = onSelectProject,
                            onNewConversation = onNewConversation,
                            onOpenProjectCustomizations = onOpenProjectCustomizations,
                            onRevealProjectInFinder = onRevealProjectInFinder,
                            onOpenConversation = onOpenConversation,
                            onLongPressConversation = onLongPressConversation,
                            onCopyProjectName = { name ->
                                clipboardManager.setText(AnnotatedString(name))
                            },
                        )
                    }
                }

                DisplayGroupBy.HOST -> {
                    val localProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime != ProjectRuntimeTarget.CLOUD }
                    val cloudProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime == ProjectRuntimeTarget.CLOUD }
                    val runtimeProjectSections = buildList {
                        if (localProjectGroups.isNotEmpty()) add(false to localProjectGroups)
                        if (cloudProjectGroups.isNotEmpty()) add(true to cloudProjectGroups)
                    }

                    runtimeProjectSections.forEachIndexed { sectionIndex, (sectionIsCloud, sectionGroups) ->
                        item(key = if (sectionIsCloud) "section-projects-cloud" else "section-projects-local") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 20.dp,
                                        end = 12.dp,
                                        top = if (sectionIndex == 0) 6.dp else 12.dp,
                                        bottom = 3.dp,
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag(if (sectionIsCloud) "sidebar-projects-section-cloud" else "sidebar-projects-section-local"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (sectionIsCloud) Icons.Rounded.Cloud else Icons.Rounded.Computer,
                                        contentDescription = null,
                                        tint = if (sectionIsCloud) colors.accentPeriwinkle else colors.statusDone,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (sectionIsCloud) tr("Cloud", "云端") else tr("Local", "本地"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = if (sectionIsCloud) {
                                            colors.accentPeriwinkle.copy(alpha = 0.92f)
                                        } else {
                                            colors.inkSecondary
                                        },
                                    )
                                }
                            }
                        }

                        sectionGroups.forEachIndexed { projectIndex, (project, projectItems) ->
                            drawerProjectGroupItems(
                                project = project,
                                projectItems = projectItems,
                                isCollapsed = project.id in workspaceState.collapsedProjectIds,
                                nestedUnderRuntime = true,
                                isLastProjectInSection = projectIndex == sectionGroups.lastIndex,
                                isPinnedGroup = false,
                                activeHighlightCascadeId = activeHighlightCascadeId,
                                coordinator = coordinator,
                                onSelectProject = onSelectProject,
                                onNewConversation = onNewConversation,
                                onOpenProjectCustomizations = onOpenProjectCustomizations,
                                onRevealProjectInFinder = onRevealProjectInFinder,
                                onOpenConversation = onOpenConversation,
                                onLongPressConversation = onLongPressConversation,
                                onCopyProjectName = { name ->
                                    clipboardManager.setText(AnnotatedString(name))
                                },
                            )
                        }
                    }
                }

                DisplayGroupBy.NONE -> {
                    val flatItems = visibleSummaries.filter { s ->
                        displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId
                    }
                    items(flatItems, key = { "flat-${it.cascadeId}" }) { summary ->
                        DrawerConversationRow(
                            summary = summary,
                            isSelected = summary.cascadeId == activeHighlightCascadeId,
                            indentLevel = 0,
                            displayTitle = coordinator.displayTitleForSummary(summary),
                            onVisible = {
                                if (!coordinator.isVerificationMode) {
                                    coordinator.prioritizeConversationPreload(summary.cascadeId)
                                }
                            },
                            onClick = { onOpenConversation(summary.cascadeId) },
                            onLongClick = { onLongPressConversation(summary.cascadeId) },
                        )
                    }
                }
            }

            // Unified `Recents` section for standalone / unassigned / `outside-of-project` conversations
            val recentsItems = if (groupBy == DisplayGroupBy.NONE) {
                emptyList()
            } else {
                visibleSummaries.filter { s ->
                    s.cascadeId !in consumedIds && (displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId)
                }
            }
            if (recentsItems.isNotEmpty()) {
                val recentsGroupId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
                val recentsTargetProjectId = if (hostScope is AgentsHostFilterScope.AntigravityCloud) {
                    "cloud:$recentsGroupId"
                } else {
                    recentsGroupId
                }
                val isRecentsCollapsed = recentsGroupId in workspaceState.collapsedProjectIds
                item(key = "section-recents") {
                    var recentsMenuExpanded by remember { mutableStateOf(false) }
                    val recentsLabel = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近")
                    Box(modifier = Modifier.fillMaxWidth()) {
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
                                .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 4.dp)
                                .testTag("project-header-$recentsGroupId"),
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
                                    modifier = Modifier.testTag("project-collapsed-count-$recentsGroupId"),
                                ) {
                                    Text(
                                        text = "${recentsItems.size}",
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
                                    .testTag("project-toggle-$recentsGroupId"),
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
                                    .testTag("project-add-$recentsGroupId"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = tr("New conversation", "新建会话"),
                                    tint = colors.inkLabel,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = recentsMenuExpanded,
                            onDismissRequest = { recentsMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.testTag("project-context-menu-$recentsGroupId"),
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

                if (!isRecentsCollapsed) {
                    items(recentsItems, key = { "recents-${it.cascadeId}" }) { summary ->
                        DrawerConversationRow(
                            summary = summary,
                            isSelected = summary.cascadeId == activeHighlightCascadeId,
                            indented = false,
                            displayTitle = coordinator.displayTitleForSummary(summary),
                            onVisible = {
                                if (!coordinator.isVerificationMode) {
                                    coordinator.prioritizeConversationPreload(summary.cascadeId)
                                }
                            },
                            onClick = { onOpenConversation(summary.cascadeId) },
                            onLongClick = { onLongPressConversation(summary.cascadeId) },
                        )
                    }
                }
            }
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

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.drawerProjectGroupItems(
    project: ProjectWorkspace,
    projectItems: List<CascadeSummary>,
    isCollapsed: Boolean,
    nestedUnderRuntime: Boolean,
    isLastProjectInSection: Boolean,
    isPinnedGroup: Boolean = false,
    activeHighlightCascadeId: String,
    coordinator: AntigravityCoreCoordinator,
    onSelectProject: (String) -> Unit,
    onNewConversation: (String) -> Unit,
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit,
    onRevealProjectInFinder: (projectId: String) -> Unit,
    onOpenConversation: (String) -> Unit,
    onLongPressConversation: (String) -> Unit,
    onCopyProjectName: (String) -> Unit,
) {
    val isCloudProject = project.runtime == ProjectRuntimeTarget.CLOUD
    val isLocalProject = !isCloudProject
    val hasVisibleItems = !isCollapsed && projectItems.isNotEmpty()
    val displayProjectName = if (coordinator.isVerificationMode && isCloudProject && !project.name.contains("/")) {
        "acme/${project.name}"
    } else {
        project.name
    }

    item(key = if (isPinnedGroup) "pinned-project-header-${project.id}" else "project-header-${project.id}") {
        val colors = MaterialTheme.antigravityColors
        var projectMenuExpanded by remember(project.id) { mutableStateOf(false) }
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
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (nestedUnderRuntime) {
                        Modifier.runtimeTreeGuide(
                            lineColor = colors.cardBorder,
                            xOffset = 27.dp,
                            isLastInGroup = isLastProjectInSection && !hasVisibleItems,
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
                    .padding(top = 8.dp, bottom = 4.dp)
                    .semantics {
                        stateDescription = if (isCloudProject) "cloud" else "local"
                    }
                    .testTag("project-header-${project.id}"),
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
                        .testTag("project-runtime-icon-${project.id}"),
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
                            .testTag("project-pinned-badge-${project.id}"),
                    )
                }
                if (isCollapsed && projectItems.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfaceActiveTab,
                        modifier = Modifier.testTag("project-collapsed-count-${project.id}"),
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
                            .testTag("project-toggle-${project.id}"),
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
                        .testTag("project-add-${project.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = tr("New conversation in ${project.name}", "在 ${project.name} 中新建会话"),
                        tint = colors.inkLabel,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            DropdownMenu(
                expanded = projectMenuExpanded,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("project-context-menu-${project.id}"),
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

    if (hasVisibleItems) {
        itemsIndexed(
            items = projectItems,
            key = { _, it -> (if (isPinnedGroup) "pinned-proj-" else "proj-") + "${project.id}-${it.cascadeId}" },
        ) { index, summary ->
            val colors = MaterialTheme.antigravityColors
            val isLastRowInSection = isLastProjectInSection && index == projectItems.lastIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (nestedUnderRuntime) {
                            Modifier.runtimeTreeGuide(
                                lineColor = colors.cardBorder,
                                xOffset = 27.dp,
                                isLastInGroup = isLastRowInSection,
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                DrawerConversationRow(
                    summary = summary,
                    isSelected = summary.cascadeId == activeHighlightCascadeId,
                    indentLevel = if (nestedUnderRuntime) 2 else 1,
                    displayTitle = coordinator.displayTitleForSummary(summary),
                    onVisible = {
                        if (!coordinator.isVerificationMode) {
                            coordinator.prioritizeConversationPreload(summary.cascadeId)
                        }
                    },
                    onClick = { onOpenConversation(summary.cascadeId) },
                    onLongClick = { onLongPressConversation(summary.cascadeId) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerConversationRow(
    summary: CascadeSummary,
    isSelected: Boolean,
    indented: Boolean = false,
    indentLevel: Int = if (indented) 1 else 0,
    displayTitle: String = summary.title,
    onVisible: () -> Unit = {},
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    LaunchedEffect(summary.cascadeId, summary.hasResolvedTitle) {
        onVisible()
    }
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

        DrawerConversationTrailingIndicator(summary = summary)
    }
}

@Composable
internal fun DrawerConversationTrailingIndicator(summary: CascadeSummary) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    when {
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

@Composable
private fun HostDeviceMenuIcon(
    isOnline: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val glyphAlpha = if (isOnline) {
        if (isSelected) 0.96f else 0.90f
    } else {
        if (isSelected) 0.80f else 0.48f
    }
    val glyphColor = colors.inkReading.copy(alpha = glyphAlpha)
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
