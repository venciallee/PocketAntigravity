package dev.antigravity.android.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.ProjectRuntimeTarget

/**
 * UE03_CONTEXT_MENU_PIN (`and-context-menu.png`): Material 3 Modal Bottom Sheet over
 * dimmed Sidebar Drawer with compact conversation preview card and Antigravity Browser-aligned
 * context actions (`Rename`, `Pin This Conversation`, `Pin Entire Project`, `Mark Unread`,
 * `Copy >`, contextual `Stop`, `Archive` / `Unarchive`, and confirmed `Delete`).
 */
@Composable
fun ConversationContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    targetCascadeId: String = "cas-flaky-settlement",
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    val clipboardManager = LocalClipboardManager.current
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()

    val targetSummary = remember(syncState.summaries, targetCascadeId) {
        syncState.summaries.firstOrNull {
            it.cascadeId == targetCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, targetCascadeId)
        }
    }
    val allProjects = remember(workspaceState.projects, syncState.projects) {
        (workspaceState.projects + syncState.projects).distinctBy { it.id }
    }
    val resolvedProject = remember(allProjects, targetSummary) {
        val summary = targetSummary ?: return@remember null
        val summaryIsCloud = coordinator.isSummaryCloudRuntime(summary.cascadeId, summary)
        allProjects.firstOrNull { proj ->
            if (proj.isNoProject || AntigravityCloudDetector.isNoProjectSlug(proj.id)) return@firstOrNull false
            val projIsCloud = proj.runtime == ProjectRuntimeTarget.CLOUD
            if (projIsCloud != summaryIsCloud) return@firstOrNull false
            proj.id == summary.projectSlug ||
                proj.name == summary.projectSlug ||
                (!summary.cloudProjectId.isNullOrBlank() && (proj.cloudProjectId == summary.cloudProjectId || proj.id == summary.cloudProjectId)) ||
                (!summary.localProjectId.isNullOrBlank() && (proj.localProjectId == summary.localProjectId || proj.id == summary.localProjectId))
        }
    }

    val title = targetSummary?.let { coordinator.displayTitleForSummary(it) } ?: "Fix flaky TestSettlementBatch"
    val metadataLine = if (targetSummary != null) {
        val displayProject = AntigravityCloudDetector.displayProjectLabel(
            rawSlug = targetSummary.projectSlug,
            fallback = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
        )
        "$displayProject · ${targetSummary.modelLabel} · ${AppLocalizationFormatter.localizeRelativeTime(targetSummary.relativeTimeLabel, lang)}"
    } else {
        "ledger-svc · Gemini 4 Neon · ${AppLocalizationFormatter.localizeRelativeTime("8m", lang)}"
    }
    val previewExcerpt = targetSummary?.lastMessagePreview?.takeIf { it.isNotBlank() }
        ?: "The flake comes from a shared fake clock across parallel subtests. I wrote a plan to isolate it per test."

    val isPinned = targetSummary?.isPinned == true
    val isUnread = targetSummary?.isUnread == true
    val isArchived = targetSummary?.isArchived == true
    val isActive = targetSummary?.status == CortexStepStatus.IN_PROGRESS ||
        targetSummary?.status == CortexStepStatus.PENDING ||
        targetSummary?.status == CortexStepStatus.WAITING
    val showProjectPinSplit = resolvedProject != null &&
        workspaceState.displayOptions.groupBy == DisplayGroupBy.PROJECT
    val isProjectPinned = resolvedProject != null && resolvedProject.id in workspaceState.pinnedProjectIds
    val copyableProjectName = resolvedProject?.name
        ?: targetSummary?.projectSlug?.takeUnless { AntigravityCloudDetector.isNoProjectSlug(it) }
            ?.let { AntigravityCloudDetector.stripProjectScopePrefix(it) }
            ?.takeIf { it.isNotBlank() }

    val statusDotColor = when (targetSummary?.status) {
        CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> colors.statusWaiting
        CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> colors.statusRunning
        CortexStepStatus.ERROR -> colors.statusError
        else -> colors.statusDone
    }

    var isCopyExpanded by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(title) { mutableStateOf(title) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val scrimColor = if (colors.isDark) Color.Black.copy(alpha = 0.56f) else Color.Black.copy(alpha = 0.34f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        AgentsSidebarDrawerOverlay(
            coordinator = coordinator,
            onDismiss = {},
            onNewConversation = {},
            onOpenAutomations = {},
            onOpenCustomizations = {},
            onOpenDisplayOptions = {},
            onOpenNewProject = {},
            onOpenConversation = {},
            onLongPressConversation = {},
            onOpenSettings = {},
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(onClick = onDismiss),
        )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .testTag("context-menu-sheet"),
            shape = RoundedCornerShape(
                topStart = AntigravityDesignTokens.SheetCornerRadius,
                topEnd = AntigravityDesignTokens.SheetCornerRadius,
            ),
            color = colors.surfaceSheet,
            border = BorderStroke(1.dp, colors.cardBorder),
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 12.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(colors.sheetHandle),
                )

                // Compact preview card (`and-context-menu.png`)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("context-preview-card"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatusDot(
                                color = statusDotColor,
                                size = 8.dp,
                                glow = false,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = metadataLine,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                )
                            }
                        }

                        Text(
                            text = previewExcerpt,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp,
                            ),
                            color = colors.inkLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    ContextSheetActionRow(
                        icon = Icons.Rounded.Edit,
                        label = tr("Rename", "重命名"),
                        onClick = {
                            renameDraft = title
                            showRenameDialog = true
                        },
                        modifier = Modifier.testTag("action-rename"),
                    )

                    ContextSheetActionRow(
                        icon = Icons.Rounded.PushPin,
                        label = when {
                            showProjectPinSplit && isPinned -> tr("Unpin This Conversation", "取消置顶此会话")
                            showProjectPinSplit -> tr("Pin This Conversation", "置顶此会话")
                            isPinned -> tr("Unpin", "取消置顶")
                            else -> tr("Pin", "置顶")
                        },
                        onClick = {
                            coordinator.toggleConversationPinned(targetCascadeId)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("action-pin"),
                    )

                    if (showProjectPinSplit && resolvedProject != null) {
                        ContextSheetActionRow(
                            icon = Icons.Rounded.PushPin,
                            label = if (isProjectPinned) {
                                tr("Unpin Project", "取消置顶项目")
                            } else {
                                tr("Pin Entire Project", "置顶整个项目")
                            },
                            onClick = {
                                coordinator.toggleProjectPinned(resolvedProject.id)
                                onDismiss()
                            },
                            modifier = Modifier.testTag("action-pin-project"),
                        )
                    }

                    ContextSheetActionRow(
                        icon = Icons.Rounded.RadioButtonChecked,
                        label = if (isUnread) tr("Mark Read", "标为已读") else tr("Mark Unread", "标为未读"),
                        onClick = {
                            coordinator.toggleConversationUnread(targetCascadeId)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("action-unread"),
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        color = colors.subtleDivider,
                    )

                    ContextSheetActionRow(
                        icon = Icons.Rounded.ContentCopy,
                        label = tr("Copy", "复制"),
                        trailingIcon = if (isCopyExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                        onClick = { isCopyExpanded = !isCopyExpanded },
                        modifier = Modifier.testTag("action-copy"),
                    )

                    if (isCopyExpanded) {
                        ContextSheetSubActionRow(
                            icon = Icons.Rounded.Title,
                            label = tr("Conversation Name", "会话名称"),
                            onClick = {
                                clipboardManager.setText(AnnotatedString(title))
                                onDismiss()
                            },
                            modifier = Modifier.testTag("action-copy-name"),
                        )
                        ContextSheetSubActionRow(
                            icon = Icons.Rounded.Tag,
                            label = tr("Conversation ID", "会话 ID"),
                            onClick = {
                                clipboardManager.setText(AnnotatedString(targetCascadeId))
                                onDismiss()
                            },
                            modifier = Modifier.testTag("action-copy-id"),
                        )
                        if (!copyableProjectName.isNullOrBlank()) {
                            ContextSheetSubActionRow(
                                icon = Icons.Rounded.Folder,
                                label = tr("Project Name", "项目名称"),
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(copyableProjectName))
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("action-copy-project"),
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        color = colors.subtleDivider,
                    )

                    if (isActive) {
                        ContextSheetActionRow(
                            icon = Icons.Rounded.StopCircle,
                            label = tr("Stop", "停止"),
                            onClick = {
                                coordinator.stopConversation(targetCascadeId)
                                onDismiss()
                            },
                            modifier = Modifier.testTag("action-stop"),
                        )
                    }

                    ContextSheetActionRow(
                        icon = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                        label = if (isArchived) tr("Unarchive", "取消归档") else tr("Archive", "归档"),
                        onClick = {
                            coordinator.setConversationArchived(targetCascadeId, isArchived = !isArchived)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("action-archive"),
                    )

                    ContextSheetActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        label = tr("Delete", "删除"),
                        tint = colors.statusError,
                        onClick = { showDeleteConfirmDialog = true },
                        modifier = Modifier.testTag("action-delete"),
                    )
                }
            }
        }

        if (showRenameDialog) {
            val trimmedDraft = renameDraft.trim()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(onClick = { showRenameDialog = false })
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = false, onClick = {})
                        .testTag("rename-conversation-dialog"),
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surfacePopover,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    tonalElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = tr("Rename Conversation", "重命名会话"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        OutlinedTextField(
                            value = renameDraft,
                            onValueChange = { renameDraft = it },
                            singleLine = true,
                            placeholder = { Text(tr("Conversation name", "会话名称"), color = colors.inkMuted) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rename-dialog-input"),
                            shape = RoundedCornerShape(12.dp),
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
                                onClick = { showRenameDialog = false },
                                modifier = Modifier.testTag("rename-dialog-cancel"),
                            ) {
                                Text(tr("Cancel", "取消"), color = colors.inkSecondary)
                            }
                            TextButton(
                                enabled = trimmedDraft.isNotEmpty(),
                                onClick = {
                                    coordinator.renameConversation(targetCascadeId, trimmedDraft)
                                    showRenameDialog = false
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("rename-dialog-save"),
                            ) {
                                Text(tr("Save", "保存"), color = colors.accentPeriwinkle)
                            }
                        }
                    }
                }
            }
        }

        if (showDeleteConfirmDialog) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(onClick = { showDeleteConfirmDialog = false })
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = false, onClick = {})
                        .testTag("delete-conversation-dialog"),
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surfacePopover,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    tonalElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = tr("Delete Conversation?", "删除此会话？"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr(
                                "\"$title\" will be permanently deleted.",
                                "“$title”将被永久删除，无法恢复。",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = { showDeleteConfirmDialog = false },
                                modifier = Modifier.testTag("delete-dialog-cancel"),
                            ) {
                                Text(tr("Cancel", "取消"), color = colors.inkSecondary)
                            }
                            TextButton(
                                onClick = {
                                    showDeleteConfirmDialog = false
                                    coordinator.deleteConversation(targetCascadeId)
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("delete-dialog-confirm"),
                            ) {
                                Text(tr("Delete", "删除"), color = colors.statusError)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextSheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.antigravityColors.inkReading,
    trailingIcon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ContextSheetSubActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
            .clickable(onClick = onClick)
            .padding(start = 52.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
            color = colors.inkReading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
