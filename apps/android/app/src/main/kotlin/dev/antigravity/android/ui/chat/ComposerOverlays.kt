package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityMaterialElevatedPopupSurface
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionBrowseCategory
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.localizedSummaryDescription
import dev.antigravity.shared.model.localizedTitle

/**
 * UE07B_PERMISSIONS_PRESET (`and-preset.png`): Anchored Material 3 Permissions Preset popup
 * over the composer (`Request Review`, `Default ✓`, `Auto`, `Turbo` on local projects;
 * `Request Review`, `Default`, `Turbo` on remote Cloud sessions).
 */
@Composable
fun PermissionsPresetOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit = {},
    isRemote: Boolean = false,
    cascadeId: String? = null,
    showHomeBackdrop: Boolean = true,
    actionScope: kotlinx.coroutines.CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val lang = LocalAppLanguage.current
    val fallbackScope = rememberCoroutineScope()
    val effectiveScope = actionScope ?: fallbackScope
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val targetCascadeId = if (showHomeBackdrop) null else cascadeId?.takeIf { it.isNotBlank() }
    val activeSummary = remember(syncState.summaries, targetCascadeId) {
        if (targetCascadeId == null) null
        else syncState.summaries.firstOrNull { it.cascadeId == targetCascadeId }
    }
    val globalPreset = settingsState.permissionPresetFor(isRemote = isRemote)
    val activePreset = settingsState.effectivePermissionPresetFor(
        cascadeId = targetCascadeId,
        isRemote = isRemote,
        summaryOverride = activeSummary?.permissionPreset,
    )

    BackHandler(onBack = onDismiss)

    val presets = AgentPermissionPreset.availablePresets(isRemote = isRemote).map { preset ->
        Triple(
            preset,
            preset.localizedTitle(lang),
            preset.localizedSummaryDescription(lang),
        )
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
                highlightPermissionsPill = true,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (colors.isDark) 0.34f else 0.18f))
                .clickable(onClick = onDismiss),
        )

        AntigravityMaterialElevatedPopupSurface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 140.dp)
                .width(304.dp)
                .testTag("permissions-preset-popover"),
            cornerRadius = 24.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
            ) {
                Text(
                    text = if (isRemote) {
                        tr("Remote Permissions", "远程权限")
                    } else {
                        tr("Permissions for this conversation", "当前会话权限")
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )

                presets.forEach { (preset, title, subtitle) ->
                    val selected = activePreset == preset
                    val isFromSettings = preset == globalPreset
                    val presetAccent = if (preset == AgentPermissionPreset.TURBO) {
                        colors.statusWaiting
                    } else {
                        colors.accentPeriwinkle
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                when {
                                    !selected -> Color.Transparent
                                    preset == AgentPermissionPreset.TURBO -> presetAccent.copy(alpha = 0.14f)
                                    else -> colorScheme.secondaryContainer.copy(alpha = 0.72f)
                                },
                            )
                            .clickable {
                                effectiveScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                    try {
                                        coordinator.updateConversationPermissionPreset(
                                            cascadeId = targetCascadeId,
                                            preset = preset,
                                            isRemote = isRemote,
                                        )
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Rolled back & surfaced via settingsStore
                                    }
                                }
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp)
                            .testTag("preset-option-${preset.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (selected) presetAccent.copy(alpha = 0.16f) else colors.surfaceSubtleBox,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = preset.semanticIcon.toMaterialIcon(),
                                contentDescription = null,
                                tint = if (selected) presetAccent else colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) colorScheme.onSecondaryContainer else colorScheme.onSurface,
                                )
                                if (isFromSettings) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) {
                                            colorScheme.onSecondaryContainer.copy(alpha = 0.14f)
                                        } else {
                                            colorScheme.surfaceContainerHighest
                                        },
                                    ) {
                                        Text(
                                            text = tr("From settings", "来自设置"),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (selected) {
                                                colorScheme.onSecondaryContainer
                                            } else {
                                                colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                color = if (selected) colorScheme.onSecondaryContainer.copy(alpha = 0.82f) else colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = tr("Selected", "已选"),
                                tint = if (preset == AgentPermissionPreset.TURBO) presetAccent else colorScheme.primary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = colorScheme.outlineVariant,
                )

                Text(
                    text = tr("Default for new turns: Settings > Permissions", "新轮次默认策略：设置 > 权限"),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            onOpenSettings()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .testTag("preset-settings-footer"),
                )
            }
        }
    }
}

/**
 * UE08B_SLASH_MENU (`and-slash.png`): Categorized Slash Command autocomplete card (`Actions` + `Skills`)
 * docked cleanly above the composer with `/` entered.
 */
@Composable
fun SlashMenuOverlayScreen(
    coordinator: AntigravityCoreCoordinator,
    onSelectCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    includeSideQuestionPreview: Boolean = false,
    showHomeBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val isRemoteSession = if (showHomeBackdrop) {
        connectionState.selectedHostScope is dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud
    } else {
        val activeSummary = syncState.summaries.firstOrNull { it.cascadeId == chatState.activeCascadeId }
        coordinator.isSummaryCloudRuntime(chatState.activeCascadeId, activeSummary)
    }
    val liveCommands = if (isRemoteSession || coordinator.isVerificationMode) null else settingsState.liveSlashCommands

    // Feature-flag gated preview entry for UE08B visual parity while keeping `/btw` deferred in live mode.
    val actionItems = if (coordinator.isVerificationMode) {
        buildList {
            add("/plan" to tr("Explore first, then draft a reviewable plan", "先探索代码，再起草可审核的实施计划"))
            add("/goal" to tr("Keep working until the goal is verified", "持续推进直到验证达成目标"))
            add("/schedule" to tr("Wake this conversation later", "稍后定时唤醒此会话"))
            add("/automation" to tr("Set up a recurring automation", "设置周期性自动化任务"))
            if (includeSideQuestionPreview) {
                add("/btw" to tr("Side question in a read-only fork", "在只读分支中顺便提问"))
            }
        }
    } else {
        SlashCommandItem.commands(
            isRemoteAgent = isRemoteSession,
            customSkills = coordinator.effectiveCustomSkillsForSlashMenu(),
            isNewConversation = showHomeBackdrop,
            liveCommands = liveCommands,
        ).filterNot { it.isSkillSection }.map { it.command to localizedSlashSummary(it, lang) }
    }
    val skillItems = if (coordinator.isVerificationMode) {
        listOf(
            "/go-testing" to tr("Table-driven tests with -race", "使用 -race 运行表驱动测试"),
            "/api-review" to tr("Check handlers against API rules", "按 API 规范检查接口处理器"),
        )
    } else {
        SlashCommandItem.commands(
            isRemoteAgent = isRemoteSession,
            customSkills = coordinator.effectiveCustomSkillsForSlashMenu(),
            isNewConversation = showHomeBackdrop,
            liveCommands = liveCommands,
        ).filter { it.isSkillSection }.map { it.command to localizedSlashSummary(it, lang) }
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
                composerDraftOverride = "/",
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
                .clickable(onClick = onDismiss),
        )

        AntigravityMaterialElevatedPopupSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 196.dp)
                .fillMaxWidth()
                .testTag("slash-menu-card"),
            cornerRadius = 24.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (coordinator.isVerificationMode) {
                            Modifier
                        } else {
                            Modifier
                                .heightIn(max = 460.dp)
                                .verticalScroll(rememberScrollState())
                        },
                    )
                    .padding(vertical = 12.dp),
            ) {
                Text(
                    text = tr("Actions", "操作"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )

                actionItems.forEachIndexed { idx, (cmd, desc) ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (idx == 0) colors.surfaceActiveTab else Color.Transparent)
                            .clickable { onSelectCommand(cmd) }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .testTag("slash-item-${cmd.removePrefix("/")}"),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = cmd,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = colors.subtleDivider,
                )

                Text(
                    text = tr("Skills", "技能"),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )

                skillItems.forEach { (cmd, desc) ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectCommand(cmd) }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .testTag("slash-skill-${cmd.removePrefix("/")}"),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = cmd,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Floating, categorized `/` Slash Command & Skill autocomplete card shared across
 * Android `AgentsHomeScreen` and `CascadeChatScreen`, aligned with Antigravity 2.0 Web
 * (`antigravity.google.com`) and iOS `SlashCommandAutocompletePopupView`.
 */
@Composable
fun SlashCommandAutocompletePopup(
    commands: List<SlashCommandItem>,
    onSelectCommand: (SlashCommandItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 284.dp,
) {
    if (commands.isEmpty()) return
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val actionCommands = remember(commands) { commands.filterNot { it.isSkillSection } }
    val skillCommands = remember(commands) { commands.filter { it.isSkillSection } }
    val firstCommandId = actionCommands.firstOrNull()?.id ?: skillCommands.firstOrNull()?.id

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-slash-popup"),
        cornerRadius = 24.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact header bar with match count and dismiss button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = tr("Commands & Skills", "快捷指令与技能"),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkSecondary,
                )
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceElevated,
                ) {
                    Text(
                        text = commands.size.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated.copy(alpha = 0.85f))
                        .clickable(onClick = onDismiss)
                        .testTag("composer-slash-dismiss"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Dismiss slash commands", "关闭快捷指令列表"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = maxHeight),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (actionCommands.isNotEmpty()) {
                    item(key = "slash-section-actions") {
                        Text(
                            text = tr("Actions", "快捷指令"),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    items(
                        items = actionCommands,
                        key = { "action-${it.id}" },
                    ) { cmd ->
                        SlashCommandAutocompleteRow(
                            cmd = cmd,
                            isHighlighted = cmd.id == firstCommandId,
                            lang = lang,
                            onClick = { onSelectCommand(cmd) },
                        )
                    }
                }

                if (skillCommands.isNotEmpty()) {
                    if (actionCommands.isNotEmpty()) {
                        item(key = "slash-section-divider") {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                color = colors.subtleDivider,
                            )
                        }
                    }
                    item(key = "slash-section-skills") {
                        Text(
                            text = tr("Skills", "技能"),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    items(
                        items = skillCommands,
                        key = { "skill-${it.id}" },
                    ) { cmd ->
                        SlashCommandAutocompleteRow(
                            cmd = cmd,
                            isHighlighted = cmd.id == firstCommandId,
                            lang = lang,
                            onClick = { onSelectCommand(cmd) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlashCommandAutocompleteRow(
    cmd: SlashCommandItem,
    isHighlighted: Boolean,
    lang: AppLanguage,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isHighlighted) colors.surfaceActiveTab else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("composer-slash-item-${cmd.command.removePrefix("/")}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isHighlighted) colors.accentPeriwinkle.copy(alpha = 0.16f) else colors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = cmd.icon.toMaterialIcon(),
                contentDescription = null,
                tint = if (isHighlighted) colors.accentPeriwinkle else colors.inkLabel,
                modifier = Modifier.size(16.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = cmd.command,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (cmd.requiresPaidPlan) {
                    Surface(
                        shape = CircleShape,
                        color = colors.accentPeriwinkle.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = "Pro",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                } else if (!cmd.scopeLabel.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceElevated,
                    ) {
                        Text(
                            text = localizedScopeLabel(cmd.scopeLabel.orEmpty(), lang),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
            }

            Text(
                text = localizedSlashSummary(cmd, lang),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun localizedScopeLabel(scope: String, lang: AppLanguage): String = when (scope.lowercase()) {
    "workspace", "project" -> if (lang.isChinese) "项目" else "Project"
    "global" -> if (lang.isChinese) "全局" else "Global"
    "plugin" -> if (lang.isChinese) "插件" else "Plugin"
    "built-in" -> if (lang.isChinese) "内置" else "Built-in"
    else -> scope
}

private fun localizedSlashSummary(cmd: SlashCommandItem, lang: AppLanguage): String {
    if (!lang.isChinese) return cmd.summary
    return when (cmd.command.lowercase()) {
        "/plan" -> "先探索代码库，再起草可审查的分步实施计划"
        "/grill-me" -> "逐题访谈对齐需求与设计决策，再开始执行"
        "/goal" -> "持续自主推进与验证，直至完整达成目标"
        "/compact" -> "压缩总结当前对话上下文以释放窗口，可附带后续指令"
        "/schedule" -> "在当前对话内设置一次性定时提醒或周期任务"
        "/browser" -> "调用浏览器子代理浏览网页、排查问题或交互测试"
        "/boost" -> "多代理深度推理与对抗验证，攻克复杂难题"
        "/swarm" -> "并行调度多名具名工作代理与验证者协作完成大任务"
        "/teamwork" -> "组建自主代理团队协同推进大型多阶段项目"
        "/run-workflow" -> "生成并审批 Python 动态编排脚本，并行/流水线执行"
        "/learn" -> "将本次会话的经验与纠偏沉淀为持久化规则和技能"
        "/automation" -> "交互式引导创建跨项目定时循环自动化任务"
        "/plugin" -> "安装、启停、管理或创建扩展插件（技能/规则/MCP）"
        "/new" -> "清空当前会话视图并新建一段全新对话（别名 /clear）"
        "/model" -> "打开模型与思考深度选择器"
        "/permissions" -> "切换当前对话的权限预设（审查/默认/自动/极速）"
        "/generative_ui" -> "在对话内渲染交互式 HTML 图表、架构图与控件"
        "/agy-customizations" -> "查看与编写规则、技能、插件、Hook 与 MCP 配置"
        "/antigravity-guide" -> "内置 Antigravity 2.0 功能与工作流速查指南"
        "/conversations" -> "列出、搜索、重命名、置顶、归档或新建本地会话"
        "/mcp-app-development" -> "构建、打包、主题化与调试交互式 MCP Apps"
        "/migrate-agent-settings" -> "从 Claude Code / Codex / Cursor / Gemini CLI 导入配置"
        "/migrate-workflows" -> "将旧版 Workflows 迁移为现代 Agent Skills"
        else -> cmd.summary
    }
}

/**
 * Floating, categorized `@` Mention Context autocomplete card shared across
 * Android `AgentsHomeScreen` and `CascadeChatScreen`, aligned with Antigravity Web
 * and iOS `MentionAutocompletePopupView`.
 */
@Composable
fun MentionAutocompletePopup(
    query: String,
    candidates: List<ContextCandidateItem>,
    isCloudSession: Boolean,
    isSearchingHostFiles: Boolean,
    hostSearchUnsupportedMessage: String?,
    hostSearchErrorMessage: String? = null,
    activeBrowseFilter: MentionBrowseCategory?,
    onSelectBrowseFilter: (MentionBrowseCategory?) -> Unit,
    onSelectCandidate: (ContextCandidateItem) -> Unit,
    onDismiss: () -> Unit,
    isGoogleDriveEnabled: Boolean = false,
    onSelectGoogleDrive: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 296.dp,
) {
    val colors = LocalAntigravityColors.current
    val browseCategories = remember(isCloudSession) {
        MentionContextEngine.browseCategories(isCloudSession)
    }
    val showsGoogleDriveRow = remember(isCloudSession, isGoogleDriveEnabled, onSelectGoogleDrive, query, activeBrowseFilter) {
        if (isCloudSession || !isGoogleDriveEnabled || onSelectGoogleDrive == null) {
            false
        } else {
            val q = query.trim().lowercase()
            if (q.isNotEmpty()) {
                "drive".startsWith(q) || "gdrive".startsWith(q) || "google drive".contains(q)
            } else {
                activeBrowseFilter == null || activeBrowseFilter == MentionBrowseCategory.PLUGINS
            }
        }
    }
    val recentFiles = remember(candidates) {
        candidates.filter {
            it.isRecent && (it.category == ContextCandidateCategory.FILES || it.category == ContextCandidateCategory.FOLDER)
        }
    }
    val otherFiles = remember(candidates) {
        candidates.filter {
            !it.isRecent && (it.category == ContextCandidateCategory.FILES || it.category == ContextCandidateCategory.FOLDER)
        }
    }
    val rules = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.RULES }
    }
    val conversations = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.MENTIONS }
    }
    val plugins = remember(candidates) {
        candidates.filter { it.category == ContextCandidateCategory.PLUGINS }
    }

    AntigravityMaterialElevatedPopupSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-mention-popup"),
        cornerRadius = 24.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AlternateEmail,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = if (isCloudSession) {
                        tr("Mention (Cloud)", "引用上下文（云端）")
                    } else {
                        tr("Mention Context", "引用上下文")
                    },
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkSecondary,
                )
                if (isSearchingHostFiles) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = colors.accentPeriwinkle,
                    )
                } else {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceElevated,
                    ) {
                        Text(
                            text = candidates.size.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated.copy(alpha = 0.85f))
                        .clickable(onClick = onDismiss)
                        .testTag("composer-mention-dismiss"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Dismiss mention menu", "关闭引用菜单"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            // Browse category filter pills (always available when bare `@` is typed)
            if (query.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MentionBrowseFilterChip(
                        label = tr("All", "全部"),
                        selected = activeBrowseFilter == null,
                        onClick = { onSelectBrowseFilter(null) },
                        testTag = "mention-filter-all",
                    )
                    for (cat in browseCategories) {
                        MentionBrowseFilterChip(
                            label = when (cat) {
                                MentionBrowseCategory.RULES -> tr("Rules", "规则")
                                MentionBrowseCategory.CONVERSATIONS -> tr("Conversations", "对话")
                                MentionBrowseCategory.PLUGINS -> tr("Plugins", "插件")
                            },
                            selected = activeBrowseFilter == cat,
                            onClick = { onSelectBrowseFilter(if (activeBrowseFilter == cat) null else cat) },
                            testTag = "mention-filter-${cat.name.lowercase()}",
                        )
                    }
                }
            }

            val hostBannerMessage = hostSearchUnsupportedMessage?.takeIf { it.isNotBlank() }
                ?: hostSearchErrorMessage?.takeIf { it.isNotBlank() }
            val hostBannerTag = if (!hostSearchUnsupportedMessage.isNullOrBlank()) {
                "mention-host-unsupported-banner"
            } else {
                "mention-host-error-banner"
            }
            if (!hostBannerMessage.isNullOrBlank() && !isCloudSession) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.statusWaiting.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag(hostBannerTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.statusWaiting,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = hostBannerMessage,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            if (candidates.isEmpty() && !showsGoogleDriveRow) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                ) {
                    Text(
                        text = when {
                            isSearchingHostFiles -> tr("Searching workspace files…", "正在搜索主机文件…")
                            isCloudSession -> tr(
                                "No matching rules or conversations. Cloud sessions support Rules and Conversations only.",
                                "未找到匹配的规则或对话。云端对话仅支持引用规则与对话。",
                            )
                            else -> tr(
                                "No matching files, rules, conversations, or plugins.",
                                "未找到匹配的文件、规则、对话或插件。",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = colors.inkMuted,
                    )
                }
            } else {
                val listState = rememberLazyListState()
                val topCandidateKey = remember(recentFiles, otherFiles, rules, conversations, plugins) {
                    recentFiles.firstOrNull()?.id
                        ?: otherFiles.firstOrNull()?.id
                        ?: rules.firstOrNull()?.id
                        ?: conversations.firstOrNull()?.id
                        ?: plugins.firstOrNull()?.id
                        ?: ""
                }
                LaunchedEffect(query, activeBrowseFilter, topCandidateKey) {
                    listState.scrollToItem(0)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (recentFiles.isNotEmpty()) {
                        item(key = "mention-sec-recent") {
                            MentionSectionHeader(tr("Recently opened", "最近打开"))
                        }
                        items(recentFiles, key = { "recent-${it.id}" }) { item ->
                            MentionCandidateRow(item = item, onClick = { onSelectCandidate(item) })
                        }
                    }
                    if (otherFiles.isNotEmpty()) {
                        item(key = "mention-sec-files") {
                            MentionSectionHeader(tr("Files", "文件"))
                        }
                        items(otherFiles, key = { "file-${it.id}" }) { item ->
                            MentionCandidateRow(item = item, onClick = { onSelectCandidate(item) })
                        }
                    }
                    if (rules.isNotEmpty()) {
                        item(key = "mention-sec-rules") {
                            MentionSectionHeader(tr("Rules", "规则"))
                        }
                        items(rules, key = { "rule-${it.id}" }) { item ->
                            MentionCandidateRow(item = item, onClick = { onSelectCandidate(item) })
                        }
                    }
                    if (conversations.isNotEmpty()) {
                        item(key = "mention-sec-convs") {
                            MentionSectionHeader(tr("Conversations", "对话"))
                        }
                        items(conversations, key = { "conv-${it.id}" }) { item ->
                            MentionCandidateRow(item = item, onClick = { onSelectCandidate(item) })
                        }
                    }
                    if (plugins.isNotEmpty()) {
                        item(key = "mention-sec-plugins") {
                            MentionSectionHeader(tr("Plugins", "插件"))
                        }
                        items(plugins, key = { "plugin-${it.id}" }) { item ->
                            MentionCandidateRow(item = item, onClick = { onSelectCandidate(item) })
                        }
                    }
                    if (showsGoogleDriveRow && onSelectGoogleDrive != null) {
                        item(key = "mention-sec-integrations") {
                            MentionSectionHeader(tr("Integrations", "扩展集成"))
                        }
                        item(key = "mention-row-google-drive") {
                            MentionGoogleDriveRow(
                                isEnabled = isGoogleDriveEnabled,
                                onClick = onSelectGoogleDrive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionBrowseFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.accentPeriwinkle.copy(alpha = 0.18f) else colors.surfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colors.accentPeriwinkle.copy(alpha = 0.45f) else colors.cardBorder,
        ),
        modifier = Modifier.testTag(testTag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (selected) colors.accentPeriwinkle else colors.inkSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MentionSectionHeader(title: String) {
    val colors = LocalAntigravityColors.current
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        ),
        color = colors.inkMuted,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun MentionCandidateRow(
    item: ContextCandidateItem,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val icon = when {
        item.isRecent -> Icons.Rounded.History
        item.category == ContextCandidateCategory.FOLDER -> Icons.Rounded.Folder
        item.category == ContextCandidateCategory.FILES -> Icons.Rounded.Description
        item.category == ContextCandidateCategory.RULES -> Icons.Rounded.Gavel
        item.category == ContextCandidateCategory.PLUGINS -> Icons.Rounded.Extension
        else -> Icons.Rounded.ChatBubbleOutline
    }
    val isMono = item.category == ContextCandidateCategory.FILES ||
        item.category == ContextCandidateCategory.FOLDER ||
        item.category == ContextCandidateCategory.RULES

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("mention-row-${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!item.isRecent && (item.category == ContextCandidateCategory.FILES || item.category == ContextCandidateCategory.FOLDER)) {
            AntigravityFileIcon(
                path = item.subtitle.ifBlank { item.title },
                isDirectory = item.category == ContextCandidateCategory.FOLDER,
                size = 20.dp,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (isMono) FontFamily.Monospace else FontFamily.Default,
                ),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MentionGoogleDriveRow(
    isEnabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("mention-row-google-drive"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudQueue,
            contentDescription = null,
            tint = if (isEnabled) colors.accentPeriwinkle else colors.inkMuted,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = tr("Google Drive", "Google Drive"),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (isEnabled) colors.inkReading else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isEnabled) {
                    tr("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或直接粘贴 Drive 链接")
                } else {
                    tr(
                        "Install or enable the Google Drive plugin in Customizations to search with @drive:",
                        "在自定义中安装并启用 Google Drive 插件后即可使用 @drive:",
                    )
                },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isEnabled) {
            Text(
                text = tr("Set up", "去配置"),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.accentPeriwinkle,
            )
        }
    }
}

