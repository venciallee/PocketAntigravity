package dev.antigravity.android.ui.automations

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationRunStatus
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.TriggerCredentialExpiryStatus
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * UE06_AUTOMATIONS (`and-automations.png`): Native Material 3 Automations Hub with
 * hamburger top bar, filter chips, Create with Prompt card, Scheduled/Always on/Paused sections,
 * and anchored overflow action menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenSidebar: () -> Unit = {},
    onOpenAutomationDetail: (String) -> Unit = {},
    onEditAutomation: (String) -> Unit = {},
    onCreateWithPrompt: (String) -> Unit = {},
    initialExpandedMenuAutomationId: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner, coordinator) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !coordinator.isVerificationMode) {
                coordinator.resumeCloudTriggerOAuthPollingIfAwaiting()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(workspaceState.cloudTriggerAuthNotice, workspaceState.cloudTriggerAuthNoticeIsError) {
        val notice = workspaceState.cloudTriggerAuthNotice
        if (!notice.isNullOrEmpty() && !workspaceState.cloudTriggerAuthNoticeIsError) {
            delay(6_000L)
            if (coordinator.workspaceStore.state.value.cloudTriggerAuthNotice == notice) {
                coordinator.clearCloudTriggerAuthNotice()
            }
        }
    }

    LaunchedEffect(
        connectionState.isConnected,
        connectionState.hasPairedBackend,
        connectionState.isDeviceNetworkReachable,
        connectionState.activeHost?.instanceId,
        connectionState.selectedHostScope,
    ) {
        val canFetch = connectionState.isConnected ||
            (connectionState.hasPairedBackend && connectionState.isDeviceNetworkReachable)
        if (!coordinator.isVerificationMode && canFetch) {
            coordinator.refreshAutomations(
                silent = workspaceState.automations.isNotEmpty(),
            )
        }
    }

    var promptInput by rememberSaveable { mutableStateOf("") }
    var sectionFilter by rememberSaveable { mutableStateOf<AutomationSectionKind?>(null) }
    var expandedMenuAutomationId by remember(initialExpandedMenuAutomationId) {
        mutableStateOf(initialExpandedMenuAutomationId)
    }
    var deletingAutomation by remember { mutableStateOf<AutomationItem?>(null) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()

    val automations = workspaceState.automations
    val scheduledItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.SCHEDULED }
    }
    val alwaysOnItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.ALWAYS_ON }
    }
    val pausedItems = remember(automations) {
        automations.filter { it.section == AutomationSectionKind.PAUSED }
    }

    fun submitQuickCreate() {
        val text = promptInput.trim()
        if (!coordinator.isVerificationMode) {
            promptInput = ""
            onCreateWithPrompt(text)
            return
        }
        if (text.isEmpty()) return
        promptInput = ""
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            coordinator.workspaceStore.createAutomationFromPrompt(
                client = null,
                prompt = text,
                projectSlug = "ledger-svc",
            )
        }
    }

    fun triggerPullRefresh() {
        if (isPullRefreshing || coordinator.isVerificationMode) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isPullRefreshing = true
            try {
                val canReconnect = connectionState.hasPairedBackend && connectionState.isDeviceNetworkReachable
                if (canReconnect) {
                    coordinator.reconnectNow()
                }
                coordinator.refreshAutomations(silent = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Connection and automation refresh errors are surfaced via store state.
            } finally {
                isPullRefreshing = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = ::triggerPullRefresh,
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
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("automations-pull-refresh"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            // 1. Top Bar: Hamburger | Automations | Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    )
                }
                Text(
                    text = tr("Automations", "自动化"),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = colors.inkReading,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {},
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-automations-search"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = tr("Search automations", "搜索自动化"),
                        tint = colors.inkReading,
                    )
                }
            }

            // 2. Single-line FilterChip strip (`All`, `Scheduled 2`, `Always on 1`, `Paused 1`)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AutomationFilterChip(
                    label = tr("All", "全部"),
                    selected = sectionFilter == null,
                    onClick = { sectionFilter = null },
                    modifier = Modifier.testTag("filter-auto-all"),
                )
                AutomationFilterChip(
                    label = tr("Scheduled ${scheduledItems.size}", "定时 ${scheduledItems.size}"),
                    selected = sectionFilter == AutomationSectionKind.SCHEDULED,
                    onClick = { sectionFilter = AutomationSectionKind.SCHEDULED },
                    modifier = Modifier.testTag("filter-auto-scheduled"),
                )
                AutomationFilterChip(
                    label = tr("Always on ${alwaysOnItems.size}", "持续运行 ${alwaysOnItems.size}"),
                    selected = sectionFilter == AutomationSectionKind.ALWAYS_ON,
                    onClick = { sectionFilter = AutomationSectionKind.ALWAYS_ON },
                    modifier = Modifier.testTag("filter-auto-always-on"),
                )
                AutomationFilterChip(
                    label = tr("Paused ${pausedItems.size}", "已暂停 ${pausedItems.size}"),
                    selected = sectionFilter == AutomationSectionKind.PAUSED,
                    onClick = { sectionFilter = AutomationSectionKind.PAUSED },
                    modifier = Modifier.testTag("filter-auto-paused"),
                )
            }

            // 3. Create with Prompt card (`and-automations.png`).
            // In live empty state, the empty card below already renders the primary "Create with Prompt" CTA,
            // so hide this card to avoid stacking duplicate creation controls.
            if (coordinator.isVerificationMode || automations.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automation-create-card"),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = tr("Create with Prompt", "通过提示词创建"),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(100.dp),
                                color = colors.surfaceElevated,
                            ) {
                                BasicTextField(
                                    value = promptInput,
                                    onValueChange = { promptInput = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 13.dp)
                                        .testTag("input-automation-prompt"),
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.5.sp,
                                        color = colors.inkReading,
                                    ),
                                    cursorBrush = SolidColor(colors.accentPeriwinkle),
                                    decorationBox = { inner ->
                                        if (promptInput.isEmpty()) {
                                            Text(
                                                text = tr("Every weekday at 9, summarize...", "每个工作日 9 点总结..."),
                                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                                                color = colors.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        inner()
                                    },
                                )
                            }

                            Button(
                                onClick = { submitQuickCreate() },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("btn-create-automation"),
                                shape = RoundedCornerShape(100.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accentPeriwinkle,
                                    contentColor = colors.inkOnPrimaryCta,
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = tr("Create", "创建"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            }

            // Non-blocking background sync indicator & Cloud Trigger OAuth / credential status callouts
            if (!coordinator.isVerificationMode) {
                val authNotice = workspaceState.cloudTriggerAuthNotice
                if (!authNotice.isNullOrEmpty()) {
                    CloudTriggerAuthNoticeBanner(
                        notice = authNotice,
                        isError = workspaceState.cloudTriggerAuthNoticeIsError,
                        onDismiss = { coordinator.clearCloudTriggerAuthNotice() },
                    )
                }

                val authState = workspaceState.cloudTriggerAuthState
                if (authState.needsOAuthConsent(automations)) {
                    CloudTriggerOAuthConsentBanner(
                        pendingOptionNames = authState.pendingOptionNames(automations),
                        isBusy = workspaceState.isAuthorizingCloudTriggers,
                        onConnect = {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val validatedUrl = coordinator.beginCloudTriggerOAuthAuthorization()
                                    if (validatedUrl != null) {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(validatedUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Handled via workspaceStore.cloudTriggerAuthNotice
                                }
                            }
                        },
                    )
                } else {
                    val expiryStatus = remember(automations) {
                        CloudTriggerAuthState.credentialExpiryStatus(
                            automations = automations,
                            nowEpochMs = currentTimeMillis(),
                        )
                    }
                    if (expiryStatus != TriggerCredentialExpiryStatus.NONE) {
                        CloudTriggerCredentialExpiryBanner(
                            status = expiryStatus,
                            isBusy = workspaceState.isRenewingTriggerCredentials,
                            onRefresh = {
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    try {
                                        coordinator.renewAllCloudTriggerCredentials()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Handled via workspaceStore.cloudTriggerAuthNotice
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (!coordinator.isVerificationMode && workspaceState.isLoadingAutomations && !isPullRefreshing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .testTag("automations-syncing-indicator"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.accentPeriwinkle,
                    )
                    Text(
                        text = tr("Syncing automations…", "正在同步自动化任务…"),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.inkMuted,
                    )
                }
            }

            if (!coordinator.isVerificationMode && automations.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automations-empty-card"),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = tr("No automations yet", "暂无自动化任务"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        val activeHost = connectionState.activeHost
                        val activeHostName = activeHost?.hostname?.takeIf { it.isNotBlank() }
                        if (activeHost != null && activeHostName != null) {
                            val activeOnline = connectionState.isLocalHostOnline(
                                instanceId = activeHost.instanceId,
                                hostname = activeHostName,
                            )
                            val fallbackOnline = if (activeOnline) {
                                null
                            } else {
                                coordinator.pairedLocalHosts().firstOrNull { host ->
                                    connectionState.isLocalHostOnline(host.instanceId, host.hostname)
                                }
                            }
                            val effectiveOnlineHost = if (activeOnline) activeHostName else fallbackOnline?.hostname
                            if (effectiveOnlineHost != null) {
                                Text(
                                    text = tr("Running on $effectiveOnlineHost", "运行主机：$effectiveOnlineHost"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.inkMuted,
                                )
                            } else {
                                Text(
                                    text = tr("$activeHostName is offline", "$activeHostName 已离线"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = colors.statusWaiting,
                                )
                            }
                        }
                        Text(
                            text = tr(
                                "Run a prompt on a schedule, like a morning summary of yesterday's changes. Runs show up here.",
                                "按计划定时执行提示词，例如每天早上汇总昨天的变更。运行记录将显示在此处。",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                        OutlinedButton(
                            onClick = {
                                val seed = promptInput.trim()
                                promptInput = ""
                                onCreateWithPrompt(seed)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("btn-empty-agent-automation"),
                            shape = RoundedCornerShape(100.dp),
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr("Create with Prompt", "用提示词创建"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            }

            // 4. Scheduled Section
            if ((sectionFilter == null || sectionFilter == AutomationSectionKind.SCHEDULED) &&
                (coordinator.isVerificationMode || scheduledItems.isNotEmpty())
            ) {
                Text(
                    text = tr("Scheduled · ${scheduledItems.size}", "定时运行 · ${scheduledItems.size}"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(top = 4.dp),
                )
                scheduledItems.forEach { item ->
                    ScheduledAutomationCard(
                        item = item,
                        isMenuExpanded = expandedMenuAutomationId == item.id,
                        onOpenDetail = { onOpenAutomationDetail(item.id) },
                        onRunNow = {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                coordinator.notifyUserTaskDispatched()
                                val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                coordinator.workspaceStore.runAutomationNow(client = rpc, automationId = item.id)
                            }
                        },
                        onOpenOverflow = { expandedMenuAutomationId = item.id },
                        onDismissOverflow = { expandedMenuAutomationId = null },
                        onToggleEnabled = { enabled ->
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                if (enabled) {
                                    coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                } else {
                                    coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = item.id)
                                }
                            }
                        },
                        onRequestDelete = { deletingAutomation = item },
                    )
                }
            }

            // 5. Always on Section
            if ((sectionFilter == null || sectionFilter == AutomationSectionKind.ALWAYS_ON) &&
                (coordinator.isVerificationMode || alwaysOnItems.isNotEmpty())
            ) {
                Text(
                    text = tr("Always on · ${alwaysOnItems.size}", "持续运行 · ${alwaysOnItems.size}"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(top = 4.dp),
                )
                alwaysOnItems.forEach { item ->
                    Surface(
                        onClick = { onOpenAutomationDetail(item.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("automation-card-${item.id}"),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusDot(
                                color = if (item.needsReview) colors.statusWaiting else colors.statusDone,
                                size = 9.dp,
                                glow = false,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${item.scheduleSummary} · ${item.lastRunText}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AutomationRowActionControls(
                                item = item,
                                showRunButton = false,
                                isEnabled = true,
                                showRestartAction = true,
                                isMenuExpanded = expandedMenuAutomationId == item.id,
                                onRunNow = {},
                                onOpenOverflow = { expandedMenuAutomationId = item.id },
                                onDismissOverflow = { expandedMenuAutomationId = null },
                                onToggleEnabled = { enabled ->
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                        if (enabled) {
                                            coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                        } else {
                                            coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = item.id)
                                        }
                                    }
                                },
                                onRestart = {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                        coordinator.workspaceStore.restartAutomation(client = rpc, automationId = item.id)
                                    }
                                },
                                onRequestDelete = { deletingAutomation = item },
                            )
                        }
                    }
                }
            }

            // 6. Paused Section
            if ((sectionFilter == null || sectionFilter == AutomationSectionKind.PAUSED) &&
                (coordinator.isVerificationMode || pausedItems.isNotEmpty())
            ) {
                Text(
                    text = tr("Paused · ${pausedItems.size}", "已暂停 · ${pausedItems.size}"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(top = 4.dp),
                )
                pausedItems.forEach { item ->
                    Surface(
                        onClick = { onOpenAutomationDetail(item.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("automation-card-${item.id}"),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.scheduleSummary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AutomationRowActionControls(
                                item = item,
                                showRunButton = item.isScheduleBuiltin,
                                isEnabled = false,
                                showRestartAction = false,
                                isMenuExpanded = expandedMenuAutomationId == item.id,
                                onRunNow = {},
                                onOpenOverflow = { expandedMenuAutomationId = item.id },
                                onDismissOverflow = { expandedMenuAutomationId = null },
                                onToggleEnabled = { enabled ->
                                    if (enabled) {
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                            coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = item.id)
                                        }
                                    }
                                },
                                onRestart = {},
                                onRequestDelete = { deletingAutomation = item },
                            )
                        }
                    }
                }
            }
        }
        }

        val pendingDelete = deletingAutomation
        if (pendingDelete != null) {
            DeleteAutomationConfirmDialog(
                title = pendingDelete.title,
                onDismiss = { deletingAutomation = null },
                onConfirm = {
                    val targetId = pendingDelete.id
                    deletingAutomation = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = targetId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun localizedCloudTriggerNotice(raw: String): String = when (raw) {
    "Refreshed credentials for all automations." ->
        tr("Refreshed credentials for all automations.", "已刷新全部自动化任务的凭证。")
    "Account connection was not completed." ->
        tr("Account connection was not completed.", "账号关联尚未完成。")
    "Failed to refresh credentials" ->
        tr("Failed to refresh credentials", "刷新凭证失败。")
    "OAuth authorization URL is not available for remote automations." ->
        tr(
            "OAuth authorization URL is not available for remote automations.",
            "当前无法获取云端自动化授权链接，请稍后重试或在网页端完成关联。",
        )
    else -> raw
}

@Composable
private fun CloudTriggerOAuthConsentBanner(
    pendingOptionNames: List<String>,
    isBusy: Boolean,
    onConnect: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val message = if (pendingOptionNames.isNotEmpty()) {
        val enNames = pendingOptionNames.joinToString(", ")
        val zhNames = pendingOptionNames.joinToString("、")
        tr(
            "Connect an account for $enNames so the agent can run automations while you're offline.",
            "关联 $zhNames 账号，以便在你离线时运行云端自动化任务。",
        )
    } else {
        tr(
            "Connect an account so the agent can run automations while you're offline.",
            "关联账号，以便在你离线时运行云端自动化任务。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-oauth-consent"),
        shape = RoundedCornerShape(14.dp),
        color = colors.statusWaiting.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.statusWaiting,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onConnect,
                enabled = !isBusy,
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .testTag("btn-cloud-trigger-oauth-connect"),
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.inkReading,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = colors.inkReading,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isBusy) tr("Refreshing…", "正在关联…") else tr("Connect", "关联"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CloudTriggerCredentialExpiryBanner(
    status: TriggerCredentialExpiryStatus,
    isBusy: Boolean,
    onRefresh: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val isExpired = status == TriggerCredentialExpiryStatus.EXPIRED
    val accent = if (isExpired) colors.statusError else colors.statusWaiting
    val message = if (isExpired) {
        tr(
            "Credentials for one or more automations have expired.",
            "一个或多个云端自动化任务的凭证已过期。",
        )
    } else {
        tr(
            "Credentials for one or more automations expire in less than a week.",
            "一个或多个云端自动化任务的凭证将在一周内过期。",
        )
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-credential-expiry"),
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onRefresh,
                enabled = !isBusy,
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .testTag("btn-cloud-trigger-renew-credentials"),
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.inkReading,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = colors.inkReading,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isBusy) tr("Refreshing…", "刷新中…") else tr("Refresh", "刷新凭证"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CloudTriggerAuthNoticeBanner(
    notice: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val isSuccess = notice == "Refreshed credentials for all automations."
    val accent = when {
        isError -> colors.statusError
        isSuccess -> colors.statusDone
        else -> colors.statusWaiting
    }
    val icon = when {
        isError -> Icons.Rounded.WarningAmber
        isSuccess -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.Info
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("banner-cloud-trigger-auth-notice"),
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = localizedCloudTriggerNotice(notice),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Dismiss", "关闭"),
                    tint = colors.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun AutomationFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
            )
        },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.surfaceActiveTab,
            selectedLabelColor = colors.pillActiveForeground,
            selectedLeadingIconColor = colors.pillActiveForeground,
            containerColor = colors.canvasObsidian,
            labelColor = colors.inkReading,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.cardBorder,
            selectedBorderColor = colors.surfaceActiveTab,
        ),
    )
}

@Composable
private fun AutomationRowActionControls(
    item: AutomationItem,
    showRunButton: Boolean,
    isEnabled: Boolean,
    showRestartAction: Boolean,
    isMenuExpanded: Boolean,
    onRunNow: () -> Unit,
    onOpenOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (showRunButton) {
            val runDisabled = !isEnabled || item.isRunningNow
            IconButton(
                onClick = onRunNow,
                enabled = !runDisabled,
                modifier = Modifier
                    .size(38.dp)
                    .alpha(if (runDisabled && !item.isRunningNow) 0.35f else 1f)
                    .testTag("btn-run-${item.id}"),
            ) {
                if (item.isRunningNow) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.accentPeriwinkle,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = tr("Run ${item.title} now", "立即运行 ${item.title}"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Box {
            IconButton(
                onClick = onOpenOverflow,
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        color = if (isMenuExpanded) colors.surfaceElevated else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .testTag("btn-overflow-${item.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = tr("Actions", "更多操作"),
                    tint = if (isMenuExpanded) colors.inkReading else colors.inkSecondary,
                    modifier = Modifier.size(19.dp),
                )
            }

            DropdownMenu(
                expanded = isMenuExpanded,
                onDismissRequest = onDismissOverflow,
                containerColor = colors.surfacePopover,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .width(168.dp)
                    .testTag("automation-overflow-menu"),
            ) {
                if (showRestartAction) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("Restart", "重启"),
                                color = colors.inkReading,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            onDismissOverflow()
                            onRestart()
                        },
                        modifier = Modifier.testTag("menu-restart-automation"),
                    )
                    HorizontalDivider(color = colors.subtleDivider)
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = tr("Delete", "删除"),
                            color = colors.statusError,
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = colors.statusError,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        onDismissOverflow()
                        onRequestDelete()
                    },
                    modifier = Modifier.testTag("menu-delete-automation"),
                )
            }
        }

        Switch(
            checked = isEnabled,
            onCheckedChange = onToggleEnabled,
            modifier = Modifier
                .scale(0.8f)
                .testTag("toggle-automation-${item.id}"),
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.inkOnPrimaryCta,
                checkedTrackColor = colors.accentPeriwinkle,
                uncheckedThumbColor = colors.inkSecondary,
                uncheckedTrackColor = colors.surfaceElevated,
                uncheckedBorderColor = colors.cardBorder,
            ),
        )
    }
}

@Composable
private fun DeleteAutomationConfirmDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dialog-delete-automation"),
        containerColor = colors.surfacePopover,
        titleContentColor = colors.inkReading,
        textContentColor = colors.inkSecondary,
        title = {
            Text(
                text = tr("Delete Task", "删除任务"),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
        },
        text = {
            Text(
                text = tr(
                    "Are you sure you want to delete \"$title\"? Existing conversation history will remain intact.",
                    "确定要删除“$title”吗？已有对话记录将保留。",
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("btn-cancel-delete-automation"),
            ) {
                Text(tr("Cancel", "取消"), color = colors.inkSecondary)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("btn-confirm-delete-automation"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.statusError,
                    contentColor = Color.White,
                ),
            ) {
                Text(tr("Delete", "删除"))
            }
        },
    )
}

@Composable
private fun ScheduledAutomationCard(
    item: AutomationItem,
    isMenuExpanded: Boolean,
    onOpenDetail: () -> Unit,
    onRunNow: () -> Unit,
    onOpenOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    Surface(
        onClick = onOpenDetail,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("automation-card-${item.id}"),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.scheduleSummary,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                AutomationRowActionControls(
                    item = item,
                    showRunButton = true,
                    isEnabled = true,
                    showRestartAction = false,
                    isMenuExpanded = isMenuExpanded,
                    onRunNow = onRunNow,
                    onOpenOverflow = onOpenOverflow,
                    onDismissOverflow = onDismissOverflow,
                    onToggleEnabled = onToggleEnabled,
                    onRestart = {},
                    onRequestDelete = onRequestDelete,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr("NEXT RUN", "下次运行"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.5.sp),
                        color = colors.inkMuted,
                    )
                    Text(
                        text = item.nextRunText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = colors.inkReading,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr("LAST RUN", "上次运行"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.5.sp),
                        color = colors.inkMuted,
                    )
                    Text(
                        text = if (item.isRunningNow) tr("Running now...", "正在运行...") else item.lastRunText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = when {
                            item.isRunningNow -> colors.statusRunning
                            item.needsReview -> colors.statusWaiting
                            else -> colors.statusDone
                        },
                    )
                }
            }
        }
    }
}

/**
 * UE06B_AUTOMATION_DETAIL (`and-automation-detail.png`): Full-screen Automation Detail view
 * showing status badges, Run now / Pause primary pills, Prompt card, Next run & Runs on metadata,
 * and Recent runs history with Retry action on failed runs.
 */
@Composable
fun AutomationDetailScreen(
    coordinator: AntigravityCoreCoordinator,
    automationId: String = "auto-nightly-audit",
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenConversation: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val automation = remember(workspaceState.automations, automationId) {
        workspaceState.automations.firstOrNull { it.id == automationId }
            ?: workspaceState.automations.firstOrNull()
    }
    if (automation == null) {
        Box(modifier = modifier.fillMaxSize().background(colors.canvasObsidian))
        return
    }
    val isPaused = automation.section == AutomationSectionKind.PAUSED
    var detailMenuExpanded by remember { mutableStateOf(false) }
    var showDetailDeleteConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp),
    ) {
        // Top App Bar: Back | Title + subtitle | Edit doc icon + Overflow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AntigravityBackButton(
                onClick = onBack,
                modifier = Modifier.testTag("btn-back"),
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = automation.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.Normal),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${automation.projectSlug} · ${automation.modelLabel}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.inkSecondary,
                )
            }

            IconButton(
                onClick = { onEdit(automation.id) },
                modifier = Modifier
                    .size(AntigravityDesignTokens.MinTouchTarget)
                    .testTag("btn-edit-automation"),
            ) {
                Icon(Icons.Rounded.Description, contentDescription = tr("Edit automation", "编辑自动化"), tint = colors.inkReading, modifier = Modifier.size(21.dp))
            }

            Box {
                IconButton(
                    onClick = { detailMenuExpanded = true },
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-detail-overflow-automation"),
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = tr("Actions", "更多操作"), tint = colors.inkReading)
                }
                DropdownMenu(
                    expanded = detailMenuExpanded,
                    onDismissRequest = { detailMenuExpanded = false },
                    containerColor = colors.surfacePopover,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .width(168.dp)
                        .testTag("automation-detail-overflow-menu"),
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("Delete", "删除"),
                                color = colors.statusError,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = colors.statusError,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            detailMenuExpanded = false
                            showDetailDeleteConfirm = true
                        },
                        modifier = Modifier.testTag("menu-detail-delete-automation"),
                    )
                }
            }
        }

        if (showDetailDeleteConfirm) {
            DeleteAutomationConfirmDialog(
                title = automation.title,
                onDismiss = { showDetailDeleteConfirm = false },
                onConfirm = {
                    showDetailDeleteConfirm = false
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = automation.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                    onBack()
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Status pills row: ● Scheduled · Active | Every day · 2:00 AM
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isPaused) colors.surfaceElevated else colors.statusDone.copy(alpha = if (colors.isDark) 0.18f else 0.14f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        StatusDot(
                            color = if (isPaused) colors.inkMuted else colors.statusDone,
                            size = 7.dp,
                            glow = false,
                        )
                        Text(
                            text = if (isPaused) tr("Paused", "已暂停") else tr("Scheduled · Active", "定时运行 · 已启用"),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                            color = if (isPaused) colors.inkSecondary else colors.statusDone,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.canvasObsidian,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Text(
                        text = automation.repeatsLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        color = colors.inkReading,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            // Primary Dual Pill CTAs: Run now | Pause/Resume
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            coordinator.notifyUserTaskDispatched()
                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                            coordinator.workspaceStore.runAutomationNow(client = rpc, automationId = automation.id)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn-automation-run-now"),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                ) {
                    Text(
                        text = if (automation.isRunningNow) tr("Running...", "运行中...") else tr("Run now", "立即运行"),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    )
                }

                Button(
                    onClick = {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                            if (isPaused) {
                                coordinator.workspaceStore.resumeAutomation(client = rpc, automationId = automation.id)
                            } else {
                                coordinator.workspaceStore.pauseAutomation(client = rpc, automationId = automation.id)
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn-automation-pause-resume"),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceActiveTab,
                        contentColor = colors.pillActiveForeground,
                    ),
                ) {
                    Text(
                        text = if (isPaused) tr("Resume", "恢复") else tr("Pause", "暂停"),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            // Prompt Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("automation-prompt-card"),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr("Prompt", "提示词"),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        color = colors.accentPeriwinkle,
                    )
                    Text(
                        text = automation.prompt,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = colors.inkReading,
                    )
                }
            }

            // Schedule metadata rows: Next run + Runs on
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.inkLabel, modifier = Modifier.size(21.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr("Next run", "下次运行"), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp), color = colors.inkReading)
                        Text(
                            text = tr(
                                "Tonight, ${automation.timeLabel} (${automation.timezoneLabel})",
                                "今晚 ${automation.timeLabel}（${automation.timezoneLabel}）",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val runsOnHostLabel = remember(automation, connectionState) {
                        val originUuid = automation.originInstanceUuid?.trim().orEmpty()
                        val resolved = if (originUuid.isNotEmpty()) {
                            connectionState.availableRelayInstances
                                .firstOrNull { it.uuid == originUuid }?.name?.takeIf { it.isNotBlank() }
                                ?: connectionState.knownHosts
                                    .firstOrNull { it.instanceId == originUuid }?.hostname?.takeIf { it.isNotBlank() }
                        } else null
                        resolved
                            ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
                            ?: "Desktop"
                    }
                    Icon(Icons.Rounded.Computer, contentDescription = null, tint = colors.inkLabel, modifier = Modifier.size(21.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr("Runs on", "运行主机"), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp), color = colors.inkReading)
                        Text(
                            text = tr("$runsOnHostLabel · new conversation per run", "$runsOnHostLabel · 每次运行新建对话"),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }
            }

            // Recent runs header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("Recent runs", "最近运行"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tr("Each run opens a conversation", "每次运行都会创建新对话"),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = colors.inkSecondary,
                )
            }

            // Recent run rows
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                automation.recentRuns.forEach { run ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenConversation(automation.lastRunCascadeId ?: "cas-upgrade-go")
                            }
                            .testTag("automation-run-${run.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            when (run.status) {
                                AutomationRunStatus.SUCCEEDED -> Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.statusDone,
                                    modifier = Modifier.size(20.dp),
                                )
                                AutomationRunStatus.NEEDS_REVIEW -> StatusDot(color = colors.statusWaiting, size = 10.dp, glow = false)
                                AutomationRunStatus.FAILED -> Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = colors.statusError,
                                    modifier = Modifier.size(20.dp),
                                )
                                AutomationRunStatus.RUNNING -> StatusDot(color = colors.statusRunning, size = 10.dp, glow = true)
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = run.timestampLabel,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                color = when (run.status) {
                                    AutomationRunStatus.NEEDS_REVIEW -> colors.statusWaiting
                                    AutomationRunStatus.FAILED -> colors.statusError
                                    else -> colors.inkReading
                                },
                            )
                            Text(
                                text = run.summary,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = colors.inkSecondary,
                            )
                        }

                        if (run.canRetry) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                                        coordinator.workspaceStore.retryAutomationRun(
                                            client = rpc,
                                            automationId = automation.id,
                                            runId = run.id,
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("btn-retry-${run.id}"),
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.dp, colors.cardBorder),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.accentPeriwinkle,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * UE06C_AUTOMATION_EDIT (`and-automation-edit.png`): Full-screen Material 3 Edit Automation
 * dialog with Name/Prompt/Project OutlinedTextFields, read-only Trigger row + Repeat FilterChips,
 * Time row, dynamic Model dropdown menu, unattended footer, and Delete automation button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutomationEditScreen(
    coordinator: AntigravityCoreCoordinator,
    automationId: String = "auto-nightly-audit",
    onDismiss: () -> Unit,
    onDeleted: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val automation = remember(workspaceState.automations, automationId) {
        workspaceState.automations.firstOrNull { it.id == automationId }
            ?: workspaceState.automations.firstOrNull()
    }
    val isAlwaysOnAutomation = automation?.section == AutomationSectionKind.ALWAYS_ON
    val preservedSection = automation?.section ?: AutomationSectionKind.SCHEDULED

    val catalogModels = remember(settingsState.models) {
        settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
    }
    val enabledModels = remember(catalogModels) {
        catalogModels.filter { !it.isDisabled }
    }
    val defaultModel = remember(catalogModels, enabledModels, settingsState.selectedModelId) {
        catalogModels.firstOrNull { it.containsModelId(settingsState.selectedModelId) }
            ?: enabledModels.firstOrNull()
    }
    val defaultModelDisplayName = defaultModel?.displayName ?: "Gemini 4 Neon"
    val initialMatchedModel = remember(automationId, automation?.modelLabel, enabledModels) {
        val raw = automation?.modelLabel?.trim().orEmpty()
        if (raw.isEmpty()) {
            null
        } else {
            enabledModels.firstOrNull {
                it.modelId.equals(raw, ignoreCase = true) ||
                    it.displayName.equals(raw, ignoreCase = true) ||
                    it.canonicalDisplayName.equals(raw, ignoreCase = true)
            }
        }
    }

    var name by remember(automationId) { mutableStateOf(automation?.title ?: "Nightly dependency audit") }
    var prompt by remember(automationId) {
        mutableStateOf(
            automation?.prompt
                ?: "Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest.",
        )
    }
    var projectSlug by remember(automationId) { mutableStateOf(automation?.projectSlug ?: "ledger-svc") }
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var repeatCadence by remember(automationId) { mutableStateOf("Every day") }
    var timeLabel by remember(automationId) { mutableStateOf(automation?.timeLabel ?: "2:00 AM") }
    var selectedModelArg by remember(automationId) { mutableStateOf<String?>(initialMatchedModel?.modelId) }
    var selectedModelLabel by remember(automationId) {
        mutableStateOf(initialMatchedModel?.displayName ?: defaultModelDisplayName)
    }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    val projectChoices = remember(workspaceState.projects, projectSlug) {
        val names = workspaceState.projects.map { it.name }.filter { it.isNotBlank() }.distinct()
        when {
            names.isEmpty() -> listOf("ledger-svc", "web-console")
            projectSlug in names -> names
            else -> listOf(projectSlug) + names
        }
    }

    fun computeCronExpression(): String {
        val tzId = java.util.TimeZone.getDefault().id
        val cleaned = timeLabel.trim().uppercase()
        val isPm = cleaned.endsWith("PM")
        val isAm = cleaned.endsWith("AM")
        val parts = cleaned.removeSuffix("AM").removeSuffix("PM").trim().split(":")
        var hour = parts.firstOrNull()?.toIntOrNull() ?: 2
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
        if (isPm && hour < 12) hour += 12
        if (isAm && hour == 12) hour = 0
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        return when (repeatCadence) {
            "Every hour" -> "CRON_TZ=$tzId $clampedMinute * * * *"
            "Weekdays" -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * 1-5"
            "Every week" -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * 1"
            else -> "CRON_TZ=$tzId $clampedMinute $clampedHour * * *"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top Header: X | Edit Automation | [Save]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(AntigravityDesignTokens.MinTouchTarget)
                    .testTag("btn-close-edit-automation"),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = tr("Close", "关闭"), tint = colors.inkReading)
            }

            Text(
                text = tr("Edit Automation", "编辑自动化"),
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 21.sp, fontWeight = FontWeight.Normal),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )

            Button(
                onClick = {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        val rpc = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                        coordinator.workspaceStore.updateAutomation(
                            client = rpc,
                            automationId = automationId,
                            title = name,
                            prompt = prompt,
                            projectSlug = projectSlug,
                            section = preservedSection,
                            repeatsLabel = repeatCadence,
                            timeLabel = timeLabel,
                            modelLabel = selectedModelLabel,
                            modelArg = selectedModelArg,
                            cronExpression = computeCronExpression(),
                        )
                    }
                    onDismiss()
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 42.dp)
                    .testTag("btn-save-automation"),
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPeriwinkle,
                    contentColor = colors.inkOnPrimaryCta,
                ),
            ) {
                Text(tr("Save", "保存"), style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Name", "名称")) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input-edit-automation-name"),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentPeriwinkle,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedLabelColor = colors.accentPeriwinkle,
                    unfocusedLabelColor = colors.inkSecondary,
                ),
            )

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text(tr("Prompt", "提示词")) },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input-edit-automation-prompt"),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading, lineHeight = 22.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentPeriwinkle,
                    unfocusedBorderColor = colors.accentPeriwinkle,
                    focusedLabelColor = colors.accentPeriwinkle,
                    unfocusedLabelColor = colors.accentPeriwinkle,
                ),
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = projectSlug,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(tr("Project", "项目")) },
                    leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = colors.inkSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentPeriwinkle,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedLabelColor = colors.accentPeriwinkle,
                        unfocusedLabelColor = colors.inkSecondary,
                    ),
                )
                Box(modifier = Modifier.matchParentSize().clickable { projectMenuExpanded = true })
                DropdownMenu(
                    expanded = projectMenuExpanded,
                    onDismissRequest = { projectMenuExpanded = false },
                    containerColor = colors.surfacePopover,
                ) {
                    projectChoices.forEach { slug ->
                        DropdownMenuItem(
                            text = { Text(slug, color = colors.inkReading) },
                            onClick = {
                                projectSlug = slug
                                projectMenuExpanded = false
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .testTag("label-automation-trigger"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr("Trigger", "触发方式"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isAlwaysOnAutomation) tr("Always on", "常驻") else tr("Scheduled", "定时执行"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = colors.inkSecondary,
                )
            }

            if (!isAlwaysOnAutomation) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Every hour" to tr("Every hour", "每小时"),
                        "Every day" to tr("Every day", "每天"),
                        "Weekdays" to tr("Weekdays", "工作日"),
                        "Every week" to tr("Every week", "每周"),
                    ).forEach { (option, displayLabel) ->
                        val selected = repeatCadence == option
                        FilterChip(
                            selected = selected,
                            onClick = { repeatCadence = option },
                            label = { Text(displayLabel) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.surfaceActiveTab,
                                selectedLabelColor = colors.pillActiveForeground,
                                selectedLeadingIconColor = colors.pillActiveForeground,
                                containerColor = colors.canvasObsidian,
                                labelColor = colors.inkReading,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = colors.cardBorder,
                                selectedBorderColor = colors.surfaceActiveTab,
                            ),
                        )
                    }
                }

                // Time row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            timeLabel = if (timeLabel == "2:00 AM") "9:00 AM" else "2:00 AM"
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.inkLabel, modifier = Modifier.size(21.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr("Time", "时间"), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp), color = colors.inkReading)
                        Text(
                            text = tr(
                                "${automation?.timezoneLabel ?: "GMT+8:00"} · from this phone",
                                "${automation?.timezoneLabel ?: "GMT+8:00"} · 来自本机时区",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = colors.inkSecondary,
                        )
                    }
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                }
            }

            Text(
                text = tr("Model", "模型"),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.accentPeriwinkle,
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                val modelFieldText = if (selectedModelArg == null) {
                    tr("$selectedModelLabel (Default)", "$selectedModelLabel（默认）")
                } else {
                    selectedModelLabel
                }
                OutlinedTextField(
                    value = modelFieldText,
                    onValueChange = {},
                    readOnly = true,
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        Icon(
                            Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("picker-automation-model"),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentPeriwinkle,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedLabelColor = colors.accentPeriwinkle,
                        unfocusedLabelColor = colors.inkSecondary,
                    ),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable { modelMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = modelMenuExpanded,
                    onDismissRequest = { modelMenuExpanded = false },
                    containerColor = colors.surfacePopover,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = tr("$defaultModelDisplayName (Default)", "$defaultModelDisplayName（默认）"),
                                color = colors.inkReading,
                            )
                        },
                        trailingIcon = if (selectedModelArg == null) {
                            {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.accentPeriwinkle,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else null,
                        onClick = {
                            selectedModelArg = null
                            selectedModelLabel = defaultModelDisplayName
                            modelMenuExpanded = false
                        },
                        modifier = Modifier.testTag("model-option-default"),
                    )
                    HorizontalDivider(color = colors.subtleDivider)
                    enabledModels.forEach { model ->
                        val isSelected = selectedModelArg == model.modelId
                        DropdownMenuItem(
                            text = { Text(model.displayName, color = colors.inkReading) },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.accentPeriwinkle,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else null,
                            onClick = {
                                selectedModelArg = model.modelId
                                selectedModelLabel = model.displayName
                                modelMenuExpanded = false
                            },
                            modifier = Modifier.testTag("model-option-${model.modelId}"),
                        )
                    }
                }
            }

            Text(
                text = tr(
                    "Runs unattended: anything that needs approval is denied automatically and the run shows up as Needs review.",
                    "无人值守运行：需要审批的操作将自动拒绝，本次运行会标记为「待审查」。",
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = colors.inkSecondary,
            )

            TextButton(
                onClick = {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            coordinator.deleteAutomation(automationId = automationId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Rollback & error surfaced via coordinator.workspaceStore
                        }
                    }
                    onDeleted()
                },
                modifier = Modifier.testTag("btn-delete-automation"),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
            ) {
                Text(
                    text = tr("Delete automation", "删除自动化"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = colors.statusError,
                )
            }
        }
    }
}
