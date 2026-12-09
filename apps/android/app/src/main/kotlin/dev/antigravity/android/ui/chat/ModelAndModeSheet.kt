package dev.antigravity.android.ui.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetGroupCard
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.OfficialGoogleSubscriptionLinks
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * UE09_MODEL_AND_MODE (`and-model.png`): Official Antigravity 2.x Model & Thinking Effort
 * Material 3 bottom sheet — zero legacy Planning/Fast toggle.
 * Uses a focused floating-card layout aligned with iOS: standalone Orchestrator feature card,
 * borderless model stack where only the selected model elevates into a floating tonal card with
 * a flat single-layer Thinking Effort strip, expandable `More models`, unavailable/paid-plan
 * section with third-party Google App guidance, and a compact 2-column quota strip (`5h Limit` / `Weekly`).
 */
@Composable
fun ModelAndModeSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    initialShowUsagePage: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val designProfile = LocalAntigravityDesignProfile.current
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    var showUsagePage by remember(initialShowUsagePage) { mutableStateOf(initialShowUsagePage) }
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
    var showMoreModels by remember {
        mutableStateOf(extraModels.any { it.containsModelId(selectedModelId) })
    }

    LaunchedEffect(
        connectionState.hasPairedBackend,
        connectionState.isConnected,
        connectionState.isCloudOnline,
        connectionState.activeHost?.instanceId,
    ) {
        if (connectionState.hasPairedBackend || connectionState.isConnected) {
            // Defer background catalog refresh past the bottom sheet settle spring (~450ms)
            // when a live catalog is already cached so opening and dragging stay stutter-free.
            if (settingsState.hasLiveModelCatalog) {
                delay(450L)
            }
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

    Box(modifier = modifier.fillMaxSize()) {
        AntigravityMaterialSheetContainer(
            onDismiss = onDismiss,
            modifier = Modifier
                .fillMaxSize()
                .background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
            sheetModifier = Modifier.testTag("model-picker-sheet"),
            enableBackHandler = !showUsagePage,
            backdrop = if (showHomeBackdrop) {
                {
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
            } else {
                null
            },
        ) {
            val bodyScrollState = rememberScrollState()
            LaunchedEffect(showUsagePage) {
                bodyScrollState.scrollTo(0)
            }

            // Material 3 Header: Model (or `< Model` + `Usage`) + Refresh + FilledTonal Done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (showUsagePage) 10.dp else 24.dp, end = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showUsagePage) {
                    TextButton(
                        onClick = { showUsagePage = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("btn-usage-back"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = tr("Back to models", "返回模型"),
                            tint = colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = tr("Model", "模型"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colorScheme.primary,
                        )
                    }
                    Text(
                        text = tr("Usage", "用量"),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp),
                    )
                } else {
                    Text(
                        text = tr("Model", "模型"),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colorScheme.onSurface,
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
                                color = colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = tr("Refresh models", "刷新模型列表"),
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                FilledTonalButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("btn-model-done"),
                ) {
                    Text(
                        text = tr("Done", "完成"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }

            val openUsageSubpage: () -> Unit = {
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(bodyScrollState)
                    .padding(bottom = 22.dp),
            ) {
                AnimatedContent(
                    targetState = showUsagePage,
                    transitionSpec = { AntigravityMotion.routeTransition(designProfile) },
                    label = "modelSheetSubpageTransition",
                    modifier = Modifier.fillMaxWidth(),
                ) { showingUsage ->
                    if (showingUsage) {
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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
                                    modifier = Modifier.weight(1f),
                                )
                                if (isLivePairedMode) {
                                    TextButton(
                                        onClick = {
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
                                        enabled = !settingsState.isRefreshingModels,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("btn-usage-refresh"),
                                    ) {
                                        if (settingsState.isRefreshingModels) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(13.dp),
                                                strokeWidth = 1.8.dp,
                                                color = colors.accentPeriwinkle,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                tint = colors.accentPeriwinkle,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = tr("Refresh", "刷新"),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = colors.accentPeriwinkle,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            // Live sync status banner when paired but account model list has not synced yet
                            if (isLivePairedMode && !settingsState.hasLiveModelCatalog) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("model-sync-status-banner"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (colors.isDark) colorScheme.surfaceContainer else colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (settingsState.isRefreshingModels || connectionState.isConnecting) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = colorScheme.primary,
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

                            // Section 1: Standalone Orchestrator feature card
                            if (activeOrchestrator != null) {
                                val orchestratorSelected = settingsState.isEffortLockedForOrchestrator
                                OrchestratorFeatureCard(
                                    orchestrator = activeOrchestrator,
                                    orchestratorModels = orchestratorModels,
                                    selectedModelId = selectedModelId,
                                    isSelected = orchestratorSelected,
                                    onSelectModel = { coordinator.settingsStore.selectModel(it) },
                                )
                            }

                            // Section 2: Borderless model stack — only the selected model floats
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = tr("Models", "模型"),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkMuted,
                                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 2.dp),
                                )

                                primaryModels.forEach { model ->
                                    ModelPickerRow(
                                        model = model,
                                        isSelected = model.containsModelId(selectedModelId),
                                        selectedEffort = selectedEffort,
                                        onSelectModel = { coordinator.settingsStore.selectModel(model.modelId) },
                                        onSelectEffort = { level -> coordinator.settingsStore.selectThinkingEffort(level) },
                                    )
                                }

                                if (extraModels.isNotEmpty()) {
                                    AnimatedVisibility(
                                        visible = showMoreModels,
                                        enter = fadeIn() + expandVertically(),
                                        exit = fadeOut() + shrinkVertically(),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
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

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { showMoreModels = !showMoreModels }
                                            .defaultMinSize(minHeight = 44.dp)
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .testTag("btn-more-models"),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (showMoreModels) tr("Fewer models", "收起更多模型") else tr("More models", "更多模型"),
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = colors.inkSecondary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            imageVector = if (showMoreModels) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            // Disabled / Paid-Plan Models + Third-Party Google App Guidance
                            if (disabledModels.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("disabled-models-section"),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language = lang),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.inkMuted,
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                    )

                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (colors.isDark) colorScheme.surfaceContainer else colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            disabledModels.forEachIndexed { idx, lockedModel ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { selectedLockedModelForNotice = lockedModel }
                                                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                                                        .testTag("model-row-disabled-${lockedModel.modelId}"),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Lock,
                                                        contentDescription = tr("Unavailable", "不可用"),
                                                        tint = colors.inkMuted,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Text(
                                                        text = lockedModel.canonicalDisplayName,
                                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                                        color = colors.inkSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = Color.Transparent,
                                                        border = BorderStroke(0.75.dp, colorScheme.outlineVariant),
                                                    ) {
                                                        Text(
                                                            text = lockedModel.resolvedDisabledBadge(lang),
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontSize = 10.5.sp,
                                                                fontWeight = FontWeight.Medium,
                                                            ),
                                                            color = colors.inkMuted,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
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
                                                            modifier = Modifier.size(17.dp),
                                                        )
                                                    }
                                                }
                                                if (idx < disabledModels.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(start = 38.dp),
                                                        color = colors.subtleDivider,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Section 3: Compact 2-column Quota strip (`5h Limit` / `Weekly`)
                            val quotaHeaderLabel = if (isLivePairedMode && !settingsState.accountPlanDisplayName.isNullOrBlank()) {
                                formatPlanQuotaLabel(
                                    plan = settingsState.accountPlanDisplayName.orEmpty(),
                                    lang = lang,
                                )
                            } else {
                                tr("Usage Quota", "用量额度")
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = quotaHeaderLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = colors.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(onClick = openUsageSubpage)
                                            .padding(horizontal = 4.dp, vertical = 4.dp)
                                            .testTag("btn-view-usage"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = tr("View Usage", "查看用量"),
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = colorScheme.primary,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    QuotaCompactTile(
                                        label = tr("5h Limit", "5 小时额度"),
                                        percent = quota.geminiFiveHourPercent,
                                        fraction = quota.geminiFiveHourRemaining.toFloat(),
                                        onClick = openUsageSubpage,
                                        modifier = Modifier.weight(1f),
                                    )
                                    QuotaCompactTile(
                                        label = tr("Weekly", "每周额度"),
                                        percent = quota.geminiWeeklyPercent,
                                        fraction = quota.geminiWeeklyRemaining.toFloat(),
                                        onClick = openUsageSubpage,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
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
                containerColor = colorScheme.surfaceContainerHigh,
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
                                    packageName = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PACKAGE,
                                    fallbackUrl = OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PLAY_STORE_URL,
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn-sheet-google-app"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.inkOnPrimaryCta,
                            ),
                        ) {
                            Text(tr("Get Google App on Google Play", "前往下载 Google"))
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
private fun OrchestratorFeatureCard(
    orchestrator: CascadeModelConfig,
    orchestratorModels: List<CascadeModelConfig>,
    selectedModelId: String,
    isSelected: Boolean,
    onSelectModel: (String) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)

    val leadingWash = colorScheme.primary.copy(
        alpha = when {
            isSelected && colors.isDark -> 0.17f
            isSelected -> 0.13f
            colors.isDark -> 0.11f
            else -> 0.08f
        },
    )
    val trailingWash = if (colors.isDark) {
        Color.White.copy(alpha = 0.035f)
    } else {
        colorScheme.surfaceContainerLowest.copy(alpha = 0.90f)
    }
    val borderColor = colorScheme.primary.copy(
        alpha = if (isSelected) (if (colors.isDark) 0.42f else 0.36f) else 0.20f,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(leadingWash, trailingWash)))
            .border(BorderStroke(1.dp, borderColor), shape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { onSelectModel(orchestrator.modelId) },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("model-row-orchestrator"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colorScheme.primary.copy(alpha = if (isSelected) 0.24f else 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = tr("Orchestrator", "编排器"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = orchestrator.orchestratorSubtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.ChevronRight,
                contentDescription = if (isSelected) tr("Selected", "已选") else null,
                tint = if (isSelected) colorScheme.primary else colorScheme.primary.copy(alpha = 0.75f),
                modifier = Modifier.size(19.dp),
            )
        }

        AnimatedVisibility(
            visible = isSelected && orchestratorModels.size > 1,
            enter = expandVertically(animationSpec = tween(durationMillis = 180)) +
                fadeIn(animationSpec = tween(durationMillis = 140)),
            exit = shrinkVertically(animationSpec = tween(durationMillis = 150)) +
                fadeOut(animationSpec = tween(durationMillis = 110)),
        ) {
            FlatSegmentedPillStrip(
                items = orchestratorModels.map { preset ->
                    FlatSegmentItem(
                        label = preset.shortOrchestratorRoleLabel,
                        accessibilityLabel = preset.shortOrchestratorRoleLabel,
                        selected = preset.containsModelId(selectedModelId),
                        testTag = "orchestrator-chip-${preset.shortOrchestratorRoleLabel.lowercase()}",
                        onClick = { onSelectModel(preset.modelId) },
                    )
                },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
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
    val colorScheme = MaterialTheme.colorScheme
    val lang = LocalAppLanguage.current
    val cleanName = model.canonicalDisplayName
    val supportsEffort = model.supportsEffortAdjustment
    val useCompactEffortLabels = model.supportedEfforts.size >= 4
    val nonNewTag = model.badgeTag?.takeIf { it.isNotBlank() && !it.equals("New", ignoreCase = true) }
    val interactionSource = remember { MutableInteractionSource() }
    val cardShape = RoundedCornerShape(18.dp)

    val containerColor by animateColorAsState(
        targetValue = when {
            !isSelected -> Color.Transparent
            colors.isDark -> colorScheme.surfaceContainerHigh
            else -> colorScheme.surfaceContainerLowest
        },
        animationSpec = tween(durationMillis = 140),
        label = "modelRowSurfaceColor",
    )
    val borderStroke = if (isSelected) {
        BorderStroke(
            width = 1.dp,
            color = if (colors.isDark) Color.White.copy(alpha = 0.11f) else colorScheme.outlineVariant,
        )
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape,
        color = containerColor,
        border = borderStroke,
        tonalElevation = if (isSelected) 2.dp else 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onSelectModel,
                )
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 14.dp, vertical = if (isSelected) 13.dp else 11.dp)
                .testTag("model-row-${model.modelId}"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) colorScheme.primary else colors.inkMuted.copy(alpha = 0.35f),
                            ),
                    )

                    Text(
                        text = cleanName,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.86f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    if (model.isNewBadge && !model.isDisabled) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(0.75.dp, colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = tr("New", "新"),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.5.dp, vertical = 2.dp),
                            )
                        }
                    } else if (nonNewTag != null) {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = nonNewTag,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = tr("Selected", "已选"),
                        tint = colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = isSelected && supportsEffort,
                enter = expandVertically(animationSpec = tween(durationMillis = 180)) +
                    fadeIn(animationSpec = tween(durationMillis = 140)),
                exit = shrinkVertically(animationSpec = tween(durationMillis = 150)) +
                    fadeOut(animationSpec = tween(durationMillis = 110)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("Thinking effort", "思考深度"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = effortDisplayLabel(selectedEffort, lang),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colorScheme.primary,
                        )
                    }

                    FlatSegmentedPillStrip(
                        items = model.supportedEfforts.map { level ->
                            FlatSegmentItem(
                                label = effortSegmentLabel(level, lang, compact = useCompactEffortLabels),
                                accessibilityLabel = effortDisplayLabel(level, lang),
                                selected = selectedEffort == level,
                                testTag = "effort-chip-${level.name.lowercase()}",
                                onClick = { onSelectEffort(level) },
                            )
                        },
                    )
                }
            }
        }
    }
}

private data class FlatSegmentItem(
    val label: String,
    val accessibilityLabel: String,
    val selected: Boolean,
    val testTag: String,
    val onClick: () -> Unit,
)

@Composable
private fun FlatSegmentedPillStrip(
    items: List<FlatSegmentItem>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val trackColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.055f)
    } else {
        Color.Black.copy(alpha = 0.05f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val pillColor by animateColorAsState(
                targetValue = if (item.selected) {
                    colorScheme.primary.copy(alpha = if (colors.isDark) 0.20f else 0.12f)
                } else {
                    Color.Transparent
                },
                label = "flatSegmentPillColor",
            )
            val textColor by animateColorAsState(
                targetValue = if (item.selected) {
                    colorScheme.onPrimaryContainer
                } else {
                    colorScheme.onSurfaceVariant
                },
                label = "flatSegmentTextColor",
            )
            val pillShape = RoundedCornerShape(9.dp)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(pillShape)
                    .background(pillColor)
                    .then(
                        if (item.selected) {
                            Modifier.border(
                                BorderStroke(
                                    width = 1.dp,
                                    color = colorScheme.primary.copy(alpha = if (colors.isDark) 0.36f else 0.28f),
                                ),
                                pillShape,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .semantics {
                        selected = item.selected
                        role = Role.RadioButton
                        contentDescription = item.accessibilityLabel
                    }
                    .clickable(onClick = item.onClick)
                    .testTag(item.testTag),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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

private fun effortSegmentLabel(
    level: ThinkingEffortLevel,
    lang: AppLanguage,
    compact: Boolean,
): String {
    if (!compact) return effortDisplayLabel(level, lang)
    return when (level) {
        ThinkingEffortLevel.LOW -> lang.t("Low", "低")
        ThinkingEffortLevel.MEDIUM -> lang.t("Med", "中")
        ThinkingEffortLevel.HIGH -> lang.t("High", "高")
        ThinkingEffortLevel.EXTRA -> lang.t("Max", "极高")
    }
}

internal fun formatPlanQuotaLabel(plan: String, lang: AppLanguage): String {
    val trimmed = plan.trim()
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    return when (lang) {
        AppLanguage.ENGLISH -> if (lower.endsWith("quota")) trimmed else "$trimmed Quota"
        AppLanguage.ZH_HANS -> when {
            trimmed.endsWith("额度") -> trimmed
            lower.endsWith(" quota") -> "${trimmed.dropLast(6)} 额度"
            else -> "$trimmed 额度"
        }
    }
}

@Composable
private fun QuotaCompactTile(
    label: String,
    percent: Int,
    fraction: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val clamped = fraction.coerceIn(0f, 1f)
    val clampedPct = percent.coerceIn(0, 100)
    val barColor = when {
        clamped < 0.15f -> colors.statusError
        clamped < 0.30f -> colors.statusWaiting
        else -> colorScheme.primary
    }
    val tileColor = if (colors.isDark) {
        colorScheme.surfaceContainer
    } else {
        colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
    }
    val tileShape = RoundedCornerShape(14.dp)

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = tileShape,
        color = tileColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$clampedPct%",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            LinearProgressIndicator(
                progress = { clamped },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = barColor,
                trackColor = colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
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
    val colorScheme = MaterialTheme.colorScheme
    AntigravityMaterialSheetGroupCard(cornerRadius = 20.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colorScheme.onSurface,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp),
            )
            HorizontalDivider(color = colorScheme.outlineVariant)
            UsageLimitMetricRow(
                label = tr("Weekly limit", "每周额度"),
                resetText = weeklyResetText,
                percent = weeklyPercent,
                fraction = weeklyFraction,
                testTag = "$tagPrefix-weekly",
            )
            HorizontalDivider(
                modifier = Modifier.padding(start = 18.dp),
                color = colorScheme.outlineVariant,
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
