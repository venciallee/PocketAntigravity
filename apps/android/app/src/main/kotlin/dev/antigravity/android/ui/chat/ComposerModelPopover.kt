package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Circular quota progress indicator aligned with Antigravity Browser's `Usage` popover
 * (`87% left ◯` with emerald ring, amber <30%, coral <15%).
 */
@Composable
fun QuotaCircularProgressRing(
    fraction: Float,
    size: Dp = 20.dp,
    strokeWidth: Dp = 2.5.dp,
    modifier: Modifier = Modifier,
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
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke,
        )
        if (clamped > 0f) {
            drawArc(
                color = arcColor,
                startAngle = -90f,
                sweepAngle = clamped * 360f,
                useCenter = false,
                style = stroke,
            )
        }
    }
}

/**
 * Structured dual-pool quota breakdown (`Gemini Models` + `Claude and GPT models`,
 * each with `Weekly limit` & `5h limit`, reset countdowns, `% left`, and circular progress rings).
 */
@Composable
fun ModelUsageBreakdownContent(
    quota: ModelUsageQuota,
    modifier: Modifier = Modifier,
) {
    val lang = LocalAppLanguage.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        UsagePoolSection(
            title = tr("Gemini Models", "Gemini 模型"),
            weeklyPercent = quota.geminiWeeklyPercent,
            weeklyFraction = quota.geminiWeeklyRemaining.toFloat(),
            weeklyResetText = quota.resolvedGeminiWeeklyResetText(lang),
            fiveHourPercent = quota.geminiFiveHourPercent,
            fiveHourFraction = quota.geminiFiveHourRemaining.toFloat(),
            fiveHourResetText = quota.resolvedGeminiFiveHourResetText(lang),
            tagPrefix = "usage-gemini",
        )
        UsagePoolSection(
            title = tr("Claude and GPT models", "Claude 与 GPT 模型"),
            weeklyPercent = quota.partnerWeeklyPercent,
            weeklyFraction = quota.partnerWeeklyRemaining.toFloat(),
            weeklyResetText = quota.resolvedPartnerWeeklyResetText(lang),
            fiveHourPercent = quota.partnerFiveHourPercent,
            fiveHourFraction = quota.partnerFiveHourRemaining.toFloat(),
            fiveHourResetText = quota.resolvedPartnerFiveHourResetText(lang),
            tagPrefix = "usage-partner",
        )
    }
}

@Composable
private fun UsagePoolSection(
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = colors.inkReading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        UsageLimitRow(
            label = tr("Weekly limit", "每周额度"),
            resetText = weeklyResetText,
            percent = weeklyPercent,
            fraction = weeklyFraction,
            testTag = "$tagPrefix-weekly",
        )
        UsageLimitRow(
            label = tr("5h limit", "5 小时额度"),
            resetText = fiveHourResetText,
            percent = fiveHourPercent,
            fraction = fiveHourFraction,
            testTag = "$tagPrefix-5h",
        )
    }
}

@Composable
private fun UsageLimitRow(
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
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!resetText.isNullOrBlank()) {
                Text(
                    text = resetText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr("$clampedPct% left", "剩余 $clampedPct%"),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
            )
            QuotaCircularProgressRing(fraction = fraction)
        }
    }
}

private sealed interface PopoverModelEntry {
    val key: String

    data class Standard(val model: CascadeModelConfig) : PopoverModelEntry {
        override val key: String get() = model.modelId
    }

    data class Orchestrator(val active: CascadeModelConfig) : PopoverModelEntry {
        override val key: String get() = "orchestrator-group"
    }
}

/**
 * Antigravity Browser-style floating `Model` & cascading `Usage` popover anchored directly above
 * the composer's model selector trigger (`composer-pill-model` / `btn-model-picker`).
 */
@Composable
fun ComposerModelPopoverPopup(
    coordinator: AntigravityCoreCoordinator,
    expanded: Boolean,
    onDismiss: () -> Unit,
) {
    if (!expanded) return

    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val settingsState by coordinator.settingsStore.state.collectAsState()
    val connectionState by coordinator.connectionState.collectAsState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp

    var showMoreModels by remember { mutableStateOf(false) }
    var showUsagePopover by remember { mutableStateOf(false) }

    val catalogModels = remember(settingsState.models) {
        settingsState.models.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
    }
    val orchestratorModels = remember(catalogModels) {
        catalogModels.filter { it.isOrchestrator }
    }
    val activeOrchestrator = remember(orchestratorModels, settingsState.selectedModelId) {
        orchestratorModels.firstOrNull { it.containsModelId(settingsState.selectedModelId) }
            ?: orchestratorModels.firstOrNull()
    }
    val orderedSections = remember(catalogModels, activeOrchestrator) {
        partitionBrowserOrderedPopoverModels(catalogModels, activeOrchestrator)
    }

    LaunchedEffect(expanded, connectionState.hasPairedBackend, connectionState.isConnected) {
        if (expanded && (connectionState.hasPairedBackend || connectionState.isConnected)) {
            try {
                coordinator.refreshModelCatalog()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live catalog & quota refresh when opening popover.
            }
        }
    }

    LaunchedEffect(expanded, settingsState.selectedModelId, orderedSections.second) {
        if (orderedSections.second.any { entry ->
                entry is PopoverModelEntry.Standard && entry.model.containsModelId(settingsState.selectedModelId)
            }
        ) {
            showMoreModels = true
        }
    }

    val modelCardWidth = (screenWidthDp * 0.67f).coerceIn(244.dp, 278.dp)
    val usageCardWidth = (screenWidthDp - 68.dp).coerceIn(264.dp, 312.dp)

    val positionProvider = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val gapPx = with(density) { 8.dp.roundToPx() }
                val topMarginPx = with(density) { 12.dp.roundToPx() }
                val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(topMarginPx)
                return IntOffset(x = 0, y = y)
            }
        }
    }

    fun dismissAll() {
        showUsagePopover = false
        onDismiss()
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = ::dismissAll,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
        ) {
            // Layer 1: Left-anchored `Model` Popover Card
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(modelCardWidth),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("composer-model-popover"),
                    shape = RoundedCornerShape(15.dp),
                    color = colors.surfacePopover,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 14.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = tr("Model", "模型"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 6.dp),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            orderedSections.first.forEach { entry ->
                                when (entry) {
                                    is PopoverModelEntry.Orchestrator -> {
                                        OrchestratorPopoverRow(
                                            activeOrchestrator = entry.active,
                                            orchestratorModels = orchestratorModels,
                                            selectedModelId = settingsState.selectedModelId,
                                            isSelected = settingsState.isEffortLockedForOrchestrator,
                                            onSelectOrchestrator = { preset, shouldDismiss ->
                                                coordinator.settingsStore.selectModel(preset.modelId)
                                                if (shouldDismiss) dismissAll()
                                            },
                                            onDismiss = ::dismissAll,
                                        )
                                    }

                                    is PopoverModelEntry.Standard -> {
                                        StandardModelPopoverRow(
                                            model = entry.model,
                                            isSelected = entry.model.containsModelId(settingsState.selectedModelId),
                                            selectedEffort = settingsState.selectedEffort,
                                            onSelectModel = { shouldDismiss ->
                                                coordinator.settingsStore.selectModel(entry.model.modelId)
                                                if (shouldDismiss) dismissAll()
                                            },
                                            onSelectEffort = { level ->
                                                coordinator.settingsStore.selectThinkingEffort(level)
                                                dismissAll()
                                            },
                                            onDismiss = ::dismissAll,
                                        )
                                    }
                                }
                            }

                            if (showMoreModels && orderedSections.second.isNotEmpty()) {
                                orderedSections.second.forEach { entry ->
                                    if (entry is PopoverModelEntry.Standard) {
                                        StandardModelPopoverRow(
                                            model = entry.model,
                                            isSelected = entry.model.containsModelId(settingsState.selectedModelId),
                                            selectedEffort = settingsState.selectedEffort,
                                            onSelectModel = { shouldDismiss ->
                                                coordinator.settingsStore.selectModel(entry.model.modelId)
                                                if (shouldDismiss) dismissAll()
                                            },
                                            onSelectEffort = { level ->
                                                coordinator.settingsStore.selectThinkingEffort(level)
                                                dismissAll()
                                            },
                                            onDismiss = ::dismissAll,
                                        )
                                    }
                                }
                            }

                            if (orderedSections.second.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showMoreModels = !showMoreModels }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("composer-model-more-btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (showMoreModels) tr("Fewer models", "收起更多模型") else tr("More models", "更多模型"),
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                        color = colors.inkSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (showMoreModels) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = colors.subtleDivider)

                        // Bottom `View Usage >` trigger row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(5.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (showUsagePopover) colors.surfaceActiveTab else Color.Transparent,
                                )
                                .clickable {
                                    val next = !showUsagePopover
                                    showUsagePopover = next
                                    if (next && (connectionState.hasPairedBackend || connectionState.isConnected)) {
                                        scope.launch {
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
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("composer-btn-view-usage"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = colors.inkReading,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tr("View Usage", "查看用量"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkReading,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // When Usage sub-popover is open, tapping the exposed upper-left strip of the Model
                // card returns cleanly to the Model list without accidentally changing models.
                if (showUsagePopover) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .padding(bottom = 50.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { showUsagePopover = false },
                            ),
                    )
                }
            }

            // Layer 2: Right-overlapping `Usage` Sub-Popover Card (aligned above `View Usage >`)
            AnimatedVisibility(
                visible = showUsagePopover,
                enter = fadeIn() + scaleIn(
                    initialScale = 0.96f,
                    transformOrigin = TransformOrigin(1f, 1f),
                ),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 54.dp)
                    .width(usageCardWidth),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("composer-usage-popover"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfacePopover,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 20.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("Usage", "用量"),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showUsagePopover = false }
                                    .testTag("composer-btn-close-usage"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = tr("Close usage", "关闭用量"),
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        ModelUsageBreakdownContent(quota = settingsState.quota)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrchestratorPopoverRow(
    activeOrchestrator: CascadeModelConfig,
    orchestratorModels: List<CascadeModelConfig>,
    selectedModelId: String,
    isSelected: Boolean,
    onSelectOrchestrator: (CascadeModelConfig, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val plannerLabel = activeOrchestrator.plannerModelName?.trim()?.takeIf { it.isNotEmpty() }
        ?: "Gemini 4 ${activeOrchestrator.shortOrchestratorRoleLabel}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) colors.surfaceSelectionTint.copy(alpha = 0.65f) else Color.Transparent)
            .clickable {
                if (isSelected) {
                    onDismiss()
                } else {
                    onSelectOrchestrator(activeOrchestrator, orchestratorModels.size <= 1)
                }
            }
            .padding(horizontal = 10.dp, vertical = if (isSelected && orchestratorModels.size > 1) 9.dp else 8.dp)
            .testTag("composer-model-row-orchestrator"),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = tr("Orchestrator", "编排器"),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isSelected) colors.inkReading else colors.inkLabel,
                maxLines = 1,
            )
            Text(
                text = plannerLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = tr("Selected", "已选"),
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (isSelected && orchestratorModels.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.surfaceObsidian)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                orchestratorModels.forEach { preset ->
                    val presetSelected = preset.containsModelId(selectedModelId)
                    val role = preset.shortOrchestratorRoleLabel
                    Surface(
                        onClick = { onSelectOrchestrator(preset, true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("composer-orchestrator-chip-${role.lowercase()}"),
                        shape = RoundedCornerShape(7.dp),
                        color = if (presetSelected) colors.surfaceActiveTab else Color.Transparent,
                        border = if (presetSelected) BorderStroke(0.75.dp, colors.cardBorder) else null,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = role,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (presetSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (presetSelected) colors.inkReading else colors.inkSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StandardModelPopoverRow(
    model: CascadeModelConfig,
    isSelected: Boolean,
    selectedEffort: ThinkingEffortLevel,
    onSelectModel: (Boolean) -> Unit,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val isDisabled = model.isDisabled
    val effectiveSelected = !isDisabled && isSelected
    val cleanName = model.canonicalDisplayName
    val supportsEfforts = !isDisabled && model.supportsEffortAdjustment
    val activeEffortText = if (effectiveSelected && supportsEfforts) {
        popoverFullEffortLabel(selectedEffort, lang)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (effectiveSelected) colors.surfaceSelectionTint.copy(alpha = 0.65f) else Color.Transparent)
            .clickable(enabled = !isDisabled) {
                if (effectiveSelected) {
                    onDismiss()
                } else {
                    onSelectModel(!supportsEfforts)
                }
            }
            .padding(horizontal = 10.dp, vertical = if (effectiveSelected && supportsEfforts) 9.dp else 8.dp)
            .testTag(popoverRowTestTag(model)),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = cleanName,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        fontWeight = if (effectiveSelected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = when {
                        isDisabled -> colors.inkMuted
                        effectiveSelected -> colors.inkReading
                        else -> colors.inkLabel
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (activeEffortText != null) {
                    Text(
                        text = activeEffortText,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            if (isDisabled) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceObsidian,
                    border = BorderStroke(0.75.dp, colors.cardBorder),
                ) {
                    Text(
                        text = model.resolvedDisabledBadge(lang),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkMuted,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            } else if (effectiveSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = tr("Selected", "已选"),
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (effectiveSelected && supportsEfforts) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.surfaceObsidian)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                model.supportedEfforts.forEach { level ->
                    val chipSelected = selectedEffort == level
                    Surface(
                        onClick = { onSelectEffort(level) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("composer-effort-chip-${level.name.lowercase()}"),
                        shape = RoundedCornerShape(7.dp),
                        color = if (chipSelected) colors.surfaceActiveTab else Color.Transparent,
                        border = if (chipSelected) BorderStroke(0.75.dp, colors.cardBorder) else null,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = popoverCompactEffortLabel(level, lang),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = if (chipSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (chipSelected) colors.inkReading else colors.inkSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun partitionBrowserOrderedPopoverModels(
    catalog: List<CascadeModelConfig>,
    activeOrchestrator: CascadeModelConfig?,
): Pair<List<PopoverModelEntry>, List<PopoverModelEntry>> {
    val nonOrch = catalog.filterNot { it.isOrchestrator }
    val matchers: List<(CascadeModelConfig) -> Boolean> = listOf(
        { it.modelId == "MODEL_GOOGLE_GEMINI_4_NEON" || it.canonicalDisplayName.contains("gemini 4 neon", ignoreCase = true) },
        { it.modelId == "MODEL_GOOGLE_GEMINI_4_CARBON" || it.canonicalDisplayName.contains("gemini 4 carbon", ignoreCase = true) },
        { it.modelId == "MODEL_GOOGLE_GEMINI_4_HYDROGEN" || it.canonicalDisplayName.contains("gemini 4 hydrogen", ignoreCase = true) },
        {
            it.modelId == "MODEL_CLAUDE_5_5_OPUS_THINKING" ||
                it.canonicalDisplayName.contains("claude opus 5.5", ignoreCase = true) ||
                it.canonicalDisplayName.contains("claude 5.5 opus", ignoreCase = true)
        },
        {
            it.modelId == "MODEL_CLAUDE_5_5_SONNET_THINKING" ||
                it.canonicalDisplayName.contains("claude sonnet 5.5", ignoreCase = true) ||
                it.canonicalDisplayName.contains("claude 5.5 sonnet", ignoreCase = true)
        },
    )

    val usedIds = mutableSetOf<String>()
    val preOrch = mutableListOf<PopoverModelEntry>()
    val postOrch = mutableListOf<PopoverModelEntry>()

    matchers.forEachIndexed { idx, matcher ->
        val found = nonOrch.firstOrNull { it.modelId !in usedIds && matcher(it) }
        if (found != null) {
            usedIds.add(found.modelId)
            val entry = PopoverModelEntry.Standard(found)
            if (idx < 3) preOrch.add(entry) else postOrch.add(entry)
        }
    }

    val primary = mutableListOf<PopoverModelEntry>()
    primary.addAll(preOrch)
    if (activeOrchestrator != null) {
        primary.add(PopoverModelEntry.Orchestrator(activeOrchestrator))
    }
    primary.addAll(postOrch)

    if (primary.size < 6) {
        for (model in nonOrch) {
            if (model.modelId !in usedIds) {
                usedIds.add(model.modelId)
                primary.add(PopoverModelEntry.Standard(model))
                if (primary.size >= 6) break
            }
        }
    }

    val sortedPrimary = primary.sortedBy { entry ->
        if (entry is PopoverModelEntry.Standard && entry.model.isDisabled) 1 else 0
    }
    val extra = nonOrch
        .filterNot { it.modelId in usedIds }
        .sortedBy { if (it.isDisabled) 1 else 0 }
        .map { PopoverModelEntry.Standard(it) }
    return sortedPrimary to extra
}

private fun popoverRowTestTag(model: CascadeModelConfig): String {
    val lower = model.canonicalDisplayName.lowercase()
    return when {
        lower.contains("gemini 4 neon") -> "composer-model-row-gemini-4-neon"
        lower.contains("gemini 4 carbon") -> "composer-model-row-gemini-4-carbon"
        lower.contains("gemini 4 hydrogen") -> "composer-model-row-gemini-4-hydrogen"
        lower.contains("opus") -> "composer-model-row-claude-opus"
        lower.contains("sonnet") -> "composer-model-row-claude-sonnet"
        lower.contains("3.8 flash") -> "composer-model-row-gemini-flash"
        else -> "composer-model-row-${model.modelId}"
    }
}

private fun popoverFullEffortLabel(level: ThinkingEffortLevel, lang: AppLanguage): String = when (level) {
    ThinkingEffortLevel.LOW -> lang.t("Low", "低")
    ThinkingEffortLevel.MEDIUM -> lang.t("Medium", "中")
    ThinkingEffortLevel.HIGH -> lang.t("High", "高")
    ThinkingEffortLevel.EXTRA -> lang.t("Extra High", "极高")
}

private fun popoverCompactEffortLabel(level: ThinkingEffortLevel, lang: AppLanguage): String = when (level) {
    ThinkingEffortLevel.LOW -> lang.t("Low", "低")
    ThinkingEffortLevel.MEDIUM -> lang.t("Med", "中")
    ThinkingEffortLevel.HIGH -> lang.t("High", "高")
    ThinkingEffortLevel.EXTRA -> lang.t("Extra High", "极高")
}
