package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.QueuedMessageItem

@Composable
private fun queuedPreviewText(queued: QueuedMessageItem): String {
    val trimmed = queued.text.trim()
    if (trimmed.isNotEmpty()) {
        return trimmed.replace("\n", " ")
    }
    val labels = queued.attachments.map { it.label }.filter { it.isNotBlank() }
    if (labels.isNotEmpty()) {
        return labels.joinToString(", ")
    }
    val count = queued.attachments.size
    return if (count == 1) {
        tr("1 attachment", "1 个附件")
    } else {
        tr("$count attachments", "$count 个附件")
    }
}

/**
 * Dimmed right-aligned queued message bubble anchored cleanly above the chat composer:
 * - Always occupies a single calm row (zero exposed Steer/Delete chrome, matching Claude-style UX).
 * - Multi-item queues display a subtle `+N` badge + stacked pill depth hint.
 * - Tapping opens a native Material 3 floating DropdownMenu (`Show full / View all`, `Send now`,
 *   `Undo send`, `Remove / Clear all`), with full multi-item inspection delegating to the native Bottom Sheet.
 */
@Composable
fun QueuedMessagesTray(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    onOpenSheet: () -> Unit,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItem: (QueuedMessageItem) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val head = items.firstOrNull() ?: return
    val isMultiple = items.size >= 2
    val colors = LocalAntigravityColors.current
    var menuExpanded by remember(items.size, head.id) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("composer-queued-messages-strip"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box {
            Column(
                horizontalAlignment = Alignment.End,
            ) {
                Surface(
                    onClick = { menuExpanded = true },
                    interactionSource = interactionSource,
                    shape = CircleShape,
                    color = colors.surfaceCard.copy(alpha = if (colors.isDark) 0.78f else 0.88f),
                    border = BorderStroke(1.dp, colors.cardBorder.copy(alpha = 0.78f)),
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .widthIn(max = 316.dp)
                        .heightIn(min = 42.dp)
                        .alpha(0.88f)
                        .antigravityTactilePress(interactionSource, pressedScale = 0.97f)
                        .testTag("btn-queued-bubble"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = queuedPreviewText(head),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isMultiple) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.surfaceElevated.copy(alpha = 0.78f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "+${items.size - 1}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.inkMuted,
                                )
                            }
                        }
                    }
                }

                if (isMultiple) {
                    Surface(
                        shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                        color = colors.surfaceCard.copy(alpha = 0.55f),
                        border = BorderStroke(0.75.dp, colors.cardBorder.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .padding(end = 18.dp)
                            .width(96.dp)
                            .height(5.dp),
                    ) {}
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = colors.surfacePopover,
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.testTag("queued-bubble-menu"),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("View all ${items.size} queued", "查看全部 ${items.size} 条")
                            } else {
                                tr("Show full message", "查看全文")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenSheet()
                    },
                    modifier = Modifier.testTag("btn-queued-menu-show-all"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                if (isStreaming) tr("Send next now", "立即引导下一条") else tr("Send next now", "立即发送下一条")
                            } else {
                                if (isStreaming) tr("Send now", "立即引导") else tr("Send now", "立即发送")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.accentPeriwinkle,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onSteerItem(head)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-send-now"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("Undo last queued", "撤回最近一条")
                            } else {
                                tr("Undo send", "撤回编辑")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        val target = if (isMultiple) items.last() else head
                        onEditItem(target)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-undo"),
                )

                HorizontalDivider(
                    color = colors.subtleDivider,
                    thickness = 0.75.dp,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isMultiple) {
                                tr("Clear all (${items.size})", "清空全部 (${items.size})")
                            } else {
                                tr("Remove", "删除")
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.statusError,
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
                        menuExpanded = false
                        if (isMultiple) onClearAll() else onRemoveItem(head)
                    },
                    modifier = Modifier.testTag("btn-queued-menu-delete"),
                )
            }
        }
    }
}

/**
 * Native Material 3 Bottom Sheet for inspecting and managing all queued follow-up messages.
 */
@Composable
fun QueuedMessagesBottomSheet(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItem: (QueuedMessageItem) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        containerColor = colors.surfaceSheet,
        sheetModifier = Modifier
            .heightIn(max = 560.dp)
            .testTag("queued-messages-sheet"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (items.size >= 2) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.testTag("btn-queued-clear-all"),
                ) {
                    Text(
                        text = tr("Clear All", "清空"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = colors.statusError,
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(64.dp))
            }

            Text(
                text = if (items.size == 1) {
                    tr("Queued Message", "排队消息")
                } else {
                    tr("Queued (${items.size})", "排队消息 (${items.size})")
                },
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("btn-queued-sheet-done"),
            ) {
                Text(
                    text = tr("Done", "完成"),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentPeriwinkle,
                )
            }
        }

        Text(
            text = if (isStreaming) {
                tr(
                    "Sent in order after the current turn, or tap Steer to inject at the next step.",
                    "当前轮结束后按顺序发送，或点击引导在下一步立即插入。",
                )
            } else {
                tr(
                    "Waiting to send in order. Tap Send to dispatch immediately or edit in composer.",
                    "等待按顺序发送。可点击立即发送，或回填到输入框编辑。",
                )
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            color = colors.inkSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 12.dp),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items.forEachIndexed { index, item ->
                val fullText = item.text.trim().ifEmpty {
                    val labels = item.attachments.map { it.label }.filter { it.isNotBlank() }
                    if (labels.isNotEmpty()) {
                        labels.joinToString(", ")
                    } else {
                        val count = item.attachments.size
                        if (count == 1) tr("1 attachment", "1 个附件") else tr("$count attachments", "$count 个附件")
                    }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet-queued-row-${item.id}"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = if (index == 0) colors.statusWaiting else colors.inkSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (index == 0) {
                                    tr("#1 · Next", "#1 · 下一条")
                                } else {
                                    "#${index + 1}"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (index == 0) colors.statusWaiting else colors.inkSecondary,
                            )

                            if (item.attachments.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AttachFile,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = "${item.attachments.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                        }

                        Text(
                            text = fullText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                lineHeight = 20.sp,
                            ),
                            color = colors.inkReading,
                        )

                        HorizontalDivider(color = colors.subtleDivider, thickness = 0.75.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                onClick = { onEditItem(item) },
                                shape = CircleShape,
                                color = colors.surfaceElevated,
                                modifier = Modifier.testTag("btn-sheet-edit-queued-${item.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = tr("Edit", "编辑"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = colors.inkSecondary,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceElevated)
                                    .clickable(role = Role.Button, onClick = { onRemoveItem(item) })
                                    .testTag("btn-sheet-remove-queued-${item.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = tr("Remove queued message", "删除排队消息"),
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }

                            Surface(
                                onClick = { onSteerItem(item) },
                                shape = CircleShape,
                                color = colors.accentPeriwinkle.copy(alpha = 0.16f),
                                border = BorderStroke(0.75.dp, colors.accentPeriwinkle.copy(alpha = 0.34f)),
                                modifier = Modifier.testTag("btn-sheet-steer-queued-${item.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                                        contentDescription = null,
                                        tint = colors.accentPeriwinkle,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = if (isStreaming) tr("Steer", "引导") else tr("Send", "发送"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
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
}
