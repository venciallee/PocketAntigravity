package dev.antigravity.android.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.OfficialGoogleSubscriptionLinks
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * UE09_MODEL_AND_MODE (`and-model.png`): Official Antigravity 2.x Model & Thinking Effort
 * Material 3 bottom sheet — zero legacy Planning/Fast toggle, featuring Orchestrator,
 * grouped model families (one row per model; inline Thinking FilterChips expand ONLY for
 * the selected model using that model's actual `supportedEfforts`), expandable `More models`,
 * disabled/paid-plan models with third-party Google / Google One guidance, and Five Hour / Weekly quota bars.
 */
@Composable
fun ModelAndModeSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val settingsState by coordinator.settingsStore.state.collectAsState()
    val connectionState by coordinator.connectionState.collectAsState()
    var showMoreModels by remember { mutableStateOf(false) }
    var showUsagePage by remember { mutableStateOf(false) }
    var selectedLockedModelForNotice by remember { mutableStateOf<CascadeModelConfig?>(null) }

    BackHandler(enabled = showUsagePage) {
        showUsagePage = false
    }

    val selectedModelId = settingsState.selectedModelId
    val selectedEffort = settingsState.selectedEffort
    val quota = settingsState.quota
    val isLivePairedMode = connectionState.hasPairedBackend || connectionState.isConnected
    val resolvedPlanName = settingsState.accountPlanDisplayName?.takeIf { it.isNotBlank() } ?: quota.planTierLabel

    val catalogModels = remember(settingsState.models) {
        settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
    }
    val orchestratorModels = remember(catalogModels) {
        catalogModels.filter { it.isOrchestrator && !it.isDisabled }
    }
    val activeOrchestrator = remember(orchestratorModels, selectedModelId) {
        orchestratorModels.firstOrNull { it.containsModelId(selectedModelId) }
            ?: orchestratorModels.firstOrNull()
    }
    val partitioned = remember(catalogModels) {
        CascadeModelConfig.partitionPrimaryAndExtraModels(catalogModels)
    }
    val primaryModels = partitioned.first
    val extraModels = partitioned.second
    val disabledModels = remember(catalogModels) {
        CascadeModelConfig.disabledModels(catalogModels)
    }

    LaunchedEffect(
        connectionState.hasPairedBackend,
        connectionState.isConnected,
        connectionState.isCloudOnline,
        connectionState.activeHost?.instanceId,
    ) {
        if (connectionState.hasPairedBackend || connectionState.isConnected) {
            try {
                coordinator.refreshModelCatalog()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live catalog refresh when opening model sheet.
            }
        }
    }

    LaunchedEffect(selectedModelId, extraModels) {
        if (extraModels.any { it.containsModelId(selectedModelId) }) {
            showMoreModels = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
    ) {
        if (showHomeBackdrop) {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                showGreeting = false,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (colors.isDark) 0.56f else 0.34f))
                .clickable(onClick = onDismiss),
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .testTag("model-picker-sheet"),
            shape = RoundedCornerShape(
                topStart = AntigravityDesignTokens.SheetCornerRadius,
                topEnd = AntigravityDesignTokens.SheetCornerRadius,
            ),
            color = colors.surfaceSheet,
            border = BorderStroke(1.dp, colors.cardBorder),
            tonalElevation = 4.dp,
        ) {
            val bodyScrollState = rememberScrollState()
            LaunchedEffect(showUsagePage) {
                bodyScrollState.scrollTo(0)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                // Drag Handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 12.dp, bottom = 10.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(colors.sheetHandle),
                )

                // Header: Model (or `< Model` + `Usage`) + live Refresh + Done
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (showUsagePage) 12.dp else 24.dp, end = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showUsagePage) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showUsagePage = false }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .testTag("btn-usage-back"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = tr("Back to models", "返回模型"),
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = tr("Model", "模型"),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.accentPeriwinkle,
                            )
                        }
                        Text(
                            text = tr("Usage", "用量"),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.inkReading,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                        )
                    } else {
                        Text(
                            text = tr("Model", "模型"),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            color = colors.inkReading,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (isLivePairedMode) {
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    try {
                                        coordinator.refreshModelCatalog(forceRefresh = true)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Non-fatal manual refresh failure.
                                    }
                                }
                            },
                            enabled = !settingsState.isRefreshingModels,
                            modifier = Modifier.testTag("btn-refresh-models"),
                        ) {
                            if (settingsState.isRefreshingModels) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentPeriwinkle,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = tr("Refresh models", "刷新模型列表"),
                                    tint = colors.accentPeriwinkle,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("btn-model-done"),
                    ) {
                        Text(
                            text = tr("Done", "完成"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(bodyScrollState)
                        .padding(bottom = 22.dp),
                ) {
                if (showUsagePage) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("model-usage-page"),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        UsagePoolCard(
                            title = tr("Gemini Models", "Gemini 模型"),
                            weeklyPercent = quota.geminiWeeklyPercent,
                            weeklyFraction = quota.geminiWeeklyRemaining.toFloat(),
                            weeklyResetText = quota.resolvedGeminiWeeklyResetText(lang),
                            fiveHourPercent = quota.geminiFiveHourPercent,
                            fiveHourFraction = quota.geminiFiveHourRemaining.toFloat(),
                            fiveHourResetText = quota.resolvedGeminiFiveHourResetText(lang),
                            tagPrefix = "usage-gemini",
                        )
                        UsagePoolCard(
                            title = tr("Claude and GPT models", "Claude 与 GPT 模型"),
                            weeklyPercent = quota.partnerWeeklyPercent,
                            weeklyFraction = quota.partnerWeeklyRemaining.toFloat(),
                            weeklyResetText = quota.resolvedPartnerWeeklyResetText(lang),
                            fiveHourPercent = quota.partnerFiveHourPercent,
                            fiveHourFraction = quota.partnerFiveHourRemaining.toFloat(),
                            fiveHourResetText = quota.resolvedPartnerFiveHourResetText(lang),
                            tagPrefix = "usage-partner",
                        )
                        Text(
                            text = tr(
                                "Plan: $resolvedPlanName",
                                "套餐：$resolvedPlanName",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                } else {

                // Live sync status banner when paired but account model list has not synced yet
                if (isLivePairedMode && !settingsState.hasLiveModelCatalog) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .testTag("model-sync-status-banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (settingsState.isRefreshingModels || connectionState.isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentPeriwinkle,
                                )
                                Text(
                                    text = tr(
                                        "Syncing your account's model list...",
                                        "正在同步当前账号的模型列表…",
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colors.inkSecondary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = tr(
                                        "Showing default catalog · Connect a host and tap Refresh to sync account models",
                                        "当前为默认列表 · 连接在线主机后点击刷新以同步账号模型",
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }

                // Orchestrator row (with inline planner selector when selected and multiple presets exist)
                if (activeOrchestrator != null) {
                    val orchestratorSelected = settingsState.isEffortLockedForOrchestrator
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (orchestratorSelected) colors.surfaceElevated else Color.Transparent)
                            .clickable { coordinator.settingsStore.selectModel(activeOrchestrator.modelId) }
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                            .testTag("model-row-orchestrator"),
                        verticalArrangement = Arrangement.spacedBy(if (orchestratorSelected && orchestratorModels.size > 1) 10.dp else 2.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = tr("Orchestrator", "编排器"),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.5.sp),
                                    color = colors.inkReading,
                                )
                                if (orchestratorSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = tr("Selected", "已选"),
                                        tint = colors.accentPeriwinkle,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = activeOrchestrator.orchestratorSubtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = colors.inkSecondary,
                            )
                        }

                        if (orchestratorSelected && orchestratorModels.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                orchestratorModels.forEach { preset ->
                                    val presetSelected = preset.containsModelId(selectedModelId)
                                    val roleLabel = preset.shortOrchestratorRoleLabel
                                    Surface(
                                        onClick = { coordinator.settingsStore.selectModel(preset.modelId) },
                                        modifier = Modifier.testTag("orchestrator-chip-${roleLabel.lowercase()}"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (presetSelected) colors.surfaceActiveTab else Color.Transparent,
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (presetSelected) colors.surfaceActiveTab else colors.cardBorder,
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (presetSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.pillActiveForeground,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                            Text(
                                                text = roleLabel,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = if (presetSelected) colors.pillActiveForeground else colors.inkReading,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 1: Primary Models List (one row per model family; Step 2 effort chips expand when selected)
                primaryModels.forEach { model ->
                    ModelPickerRow(
                        model = model,
                        isSelected = model.containsModelId(selectedModelId),
                        selectedEffort = selectedEffort,
                        onSelectModel = { coordinator.settingsStore.selectModel(model.modelId) },
                        onSelectEffort = { level -> coordinator.settingsStore.selectThinkingEffort(level) },
                    )
                }

                // Expandable `More models ⌄`
                if (extraModels.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showMoreModels = !showMoreModels }
                            .padding(horizontal = 24.dp, vertical = 14.dp)
                            .testTag("btn-more-models"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (showMoreModels) tr("Fewer models", "收起更多模型") else tr("More models", "更多模型"),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                            color = colors.accentPeriwinkle,
                        )
                        Icon(
                            imageVector = if (showMoreModels) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (showMoreModels) {
                        extraModels.forEach { extra ->
                            ModelPickerRow(
                                model = extra,
                                isSelected = extra.containsModelId(selectedModelId),
                                selectedEffort = selectedEffort,
                                onSelectModel = { coordinator.settingsStore.selectModel(extra.modelId) },
                                onSelectEffort = { level -> coordinator.settingsStore.selectThinkingEffort(level) },
                            )
                        }
                    }
                }

                // Disabled / Paid-Plan Models + Third-Party Google / Google One Guidance
                if (disabledModels.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        color = colors.subtleDivider,
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("disabled-models-section"),
                    ) {
                        Text(
                            text = OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language = lang),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        )

                        disabledModels.forEach { lockedModel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedLockedModelForNotice = lockedModel }
                                    .padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                                    .testTag("model-row-disabled-${lockedModel.modelId}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = tr("Unavailable", "不可用"),
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = lockedModel.canonicalDisplayName,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = colors.surfaceElevated,
                                ) {
                                    Text(
                                        text = lockedModel.resolvedDisabledBadge(lang),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.inkSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { selectedLockedModelForNotice = lockedModel },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .testTag("btn-disabled-model-info-${lockedModel.modelId}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = tr("Why unavailable", "查看不可用说明"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    color = colors.subtleDivider,
                )

                // Quota Bars: Five Hour Limit Remaining & Weekly Limit Remaining
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    QuotaProgressBarRow(
                        label = tr("Five Hour Limit Remaining", "5 小时剩余额度"),
                        trailing = "${quota.geminiFiveHourPercent}% · ${quota.refreshCountdownLabel}",
                        fraction = quota.geminiFiveHourRemaining.toFloat(),
                    )
                    QuotaProgressBarRow(
                        label = tr("Weekly Limit Remaining", "本周剩余额度"),
                        trailing = tr(
                            "${quota.geminiWeeklyPercent}% · resets Mon",
                            "${quota.geminiWeeklyPercent}% · 周一重置",
                        ),
                        fraction = quota.geminiWeeklyRemaining.toFloat(),
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                showUsagePage = true
                                if (isLivePairedMode) {
                                    coroutineScope.launch {
                                        try {
                                            coordinator.refreshModelCatalog()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            // Best-effort quota refresh.
                                        }
                                    }
                                }
                            }
                            .padding(top = 4.dp, bottom = 2.dp)
                            .testTag("btn-view-usage"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = tr("View Usage", "查看用量"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    if (isLivePairedMode && !settingsState.accountPlanDisplayName.isNullOrBlank()) {
                        Text(
                            text = tr(
                                "${settingsState.accountPlanDisplayName} Quota",
                                "${settingsState.accountPlanDisplayName} 额度",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = colors.inkMuted,
                        )
                    }
                }
                }
                }
            }
        }

        val activeLockedModel = selectedLockedModelForNotice
        if (activeLockedModel != null) {
            AlertDialog(
                onDismissRequest = { selectedLockedModelForNotice = null },
                modifier = Modifier.testTag("third-party-subscription-dialog"),
                containerColor = colors.surfaceSheet,
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = activeLockedModel.canonicalDisplayName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = activeLockedModel.resolvedDisabledBadge(lang),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkSecondary,
                        )
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(lang),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkReading,
                        )
                        Button(
                            onClick = {
                                openPlayStoreApp(
                                    context = context,
                                    packageName = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_ONE_PACKAGE,
                                    fallbackUrl = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_ONE_PLAY_STORE_URL,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-sheet-google-one"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.canvasObsidian,
                            ),
                        ) {
                            Text(tr("Get Google One on Google Play", "前往下载 Google One"))
                        }
                        OutlinedButton(
                            onClick = {
                                openPlayStoreApp(
                                    context = context,
                                    packageName = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PACKAGE,
                                    fallbackUrl = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PLAY_STORE_URL,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-sheet-google-app"),
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                            Text(
                                text = tr("Get Google App on Google Play", "前往下载 Google"),
                                color = colors.inkReading,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            selectedLockedModelForNotice = null
                            coroutineScope.launch {
                                try {
                                    coordinator.refreshModelCatalog(forceRefresh = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Non-fatal refresh failure.
                                }
                            }
                        },
                        modifier = Modifier.testTag("btn-sheet-refresh-models"),
                    ) {
                        Text(
                            text = tr("Refresh models", "刷新模型"),
                            color = colors.accentPeriwinkle,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selectedLockedModelForNotice = null }) {
                        Text(
                            text = tr("Close", "关闭"),
                            color = colors.inkSecondary,
                        )
                    }
                },
            )
        }
    }
}

private fun openPlayStoreApp(
    context: Context,
    packageName: String,
    fallbackUrl: String,
) {
    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedMarket = runCatching { context.startActivity(marketIntent) }.isSuccess
    if (!openedMarket) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(webIntent) }
    }
}

@Composable
private fun ModelPickerRow(
    model: CascadeModelConfig,
    isSelected: Boolean,
    selectedEffort: ThinkingEffortLevel,
    onSelectModel: () -> Unit,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val cleanName = model.canonicalDisplayName
    val supportsEffort = model.supportsEffortAdjustment
    val nonNewTag = model.badgeTag?.takeIf { it.isNotBlank() && !it.equals("New", ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.surfaceElevated else Color.Transparent)
            .clickable(onClick = onSelectModel)
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("model-row-${model.modelId}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = cleanName,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.5.sp),
                color = colors.inkReading,
            )
            if (model.isNewBadge && !model.isDisabled) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colors.surfaceActiveTab,
                ) {
                    Text(
                        text = tr("New", "新"),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.pillActiveForeground,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            } else if (nonNewTag != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colors.surfaceElevated,
                ) {
                    Text(
                        text = nonNewTag,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = tr("Selected", "已选"),
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (isSelected && supportsEffort) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                model.supportedEfforts.forEach { level ->
                    val label = effortDisplayLabel(level, lang)
                    val chipSelected = selectedEffort == level
                    Surface(
                        onClick = { onSelectEffort(level) },
                        modifier = Modifier.testTag("effort-chip-${level.name.lowercase()}"),
                        shape = RoundedCornerShape(8.dp),
                        color = if (chipSelected) colors.surfaceActiveTab else Color.Transparent,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (chipSelected) colors.surfaceActiveTab else colors.cardBorder,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (chipSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.pillActiveForeground,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = if (chipSelected) colors.pillActiveForeground else colors.inkReading,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun effortDisplayLabel(level: ThinkingEffortLevel, lang: AppLanguage): String = when (level) {
    ThinkingEffortLevel.LOW -> lang.t("Low", "低")
    ThinkingEffortLevel.MEDIUM -> lang.t("Medium", "中")
    ThinkingEffortLevel.HIGH -> lang.t("High", "高")
    ThinkingEffortLevel.EXTRA -> lang.t("Extra High", "极高")
}

@Composable
private fun QuotaProgressBarRow(
    label: String,
    trailing: String,
    fraction: Float,
) {
    val colors = LocalAntigravityColors.current
    val clamped = fraction.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = colors.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = colors.inkSecondary,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(colors.ringTrack),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(100.dp))
                    .background(colors.accentPeriwinkle),
            )
        }
    }
}

@Composable
private fun UsagePoolCard(
    title: String,
    weeklyPercent: Int,
    weeklyFraction: Float,
    weeklyResetText: String?,
    fiveHourPercent: Int,
    fiveHourFraction: Float,
    fiveHourResetText: String?,
    tagPrefix: String,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp),
            )
            HorizontalDivider(color = colors.subtleDivider)
            UsageLimitMetricRow(
                label = tr("Weekly limit", "每周额度"),
                resetText = weeklyResetText,
                percent = weeklyPercent,
                fraction = weeklyFraction,
                testTag = "$tagPrefix-weekly",
            )
            HorizontalDivider(
                modifier = Modifier.padding(start = 18.dp),
                color = colors.subtleDivider,
            )
            UsageLimitMetricRow(
                label = tr("5h limit", "5 小时额度"),
                resetText = fiveHourResetText,
                percent = fiveHourPercent,
                fraction = fiveHourFraction,
                testTag = "$tagPrefix-5h",
            )
        }
    }
}

@Composable
private fun UsageLimitMetricRow(
    label: String,
    resetText: String?,
    percent: Int,
    fraction: Float,
    testTag: String,
) {
    val colors = LocalAntigravityColors.current
    val clampedPct = percent.coerceIn(0, 100)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!resetText.isNullOrBlank()) {
                Text(
                    text = resetText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr("$clampedPct% left", "剩余 $clampedPct%"),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
            )
            QuotaCircularProgressRing(fraction = fraction, size = 24.dp, strokeWidth = 2.8.dp)
        }
    }
}

@Composable
fun QuotaCircularProgressRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    strokeWidth: Dp = 2.8.dp,
) {
    val colors = LocalAntigravityColors.current
    val clamped = fraction.coerceIn(0f, 1f)
    val arcColor = when {
        clamped < 0.15f -> colors.statusError
        clamped < 0.30f -> colors.statusWaiting
        else -> colors.statusDone
    }
    val trackColor = colors.ringTrack
    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
        drawCircle(color = trackColor, style = stroke)
        if (clamped > 0f) {
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = false,
                style = stroke,
            )
        }
    }
}
