package dev.antigravity.android.ui.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.shared.model.QueuedMessageItem

@Composable
private fun queuedPreviewText(queued: QueuedMessageItem): String {
    val trimmed = queued.text.trim()
    if (trimmed.isNotEmpty()) {
        return trimmed.replace("\n", " ")
    }
    val count = queued.attachments.size
    return if (count == 1) {
        tr("1 attachment", "1 个附件")
    } else {
        tr("$count attachments", "$count 个附件")
    }
}

/**
 * Compact Queued Follow-Up Messages Tray above the chat composer:
 * - Always renders a single breathable bar by default (never stacked cards crowding the viewport).
 * - 1 item: direct 1-line preview (tap to restore & edit) + 1-tap Steer/Send & Remove.
 * - 2+ items: collapsed single summary bar (tap summary -> native Bottom Sheet; tap chevron -> inline expand/collapse).
 */
@Composable
fun QueuedMessagesTray(
    items: List<QueuedMessageItem>,
    isStreaming: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenSheet: () -> Unit,
    onEditItem: (QueuedMessageItem) -> Unit,
    onSteerItem: (QueuedMessageItem) -> Unit,
    onRemoveItem: (QueuedMessageItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val colors = LocalAntigravityColors.current
    val designProfile = LocalAntigravityDesignProfile.current
    val sizeSpec = if (designProfile.usesExpressiveMotion) {
        spring<androidx.compose.ui.unit.IntSize>(dampingRatio = 0.84f, stiffness = 420f)
    } else {
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = sizeSpec)
            .testTag("composer-queued-messages-strip"),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        if (items.size == 1) {
            val single = items.first()
            QueuedSingleRow(
                queued = single,
                isStreaming = isStreaming,
                onEdit = { onEditItem(single) },
                onSteer = { onSteerItem(single) },
                onRemove = { onRemoveItem(single) },
            )
        } else if (!isExpanded) {
            val head = items.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onOpenSheet)
                        .padding(vertical = 2.dp)
                        .testTag("btn-queued-open-sheet"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.statusWaiting.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.statusWaiting,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "${items.size}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.statusWaiting,
                        )
                    }
                    Text(
                        text = queuedPreviewText(head),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .clickable(role = Role.Button, onClick = onToggleExpand)
                        .testTag("btn-queued-toggle-expand"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = tr("Expand queued messages inline", "原位展开排队消息"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.statusWaiting,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = tr("Queued · ${items.size}", "排队中 · ${items.size}"),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                            .clickable(role = Role.Button, onClick = onOpenSheet)
                            .testTag("btn-queued-open-sheet"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = tr("Open queued messages sheet", "弹窗查看全部排队消息"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                            .clickable(role = Role.Button, onClick = onToggleExpand)
                            .testTag("btn-queued-toggle-expand"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = tr("Collapse queued messages", "折叠排队消息"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                HorizontalDivider(color = colors.subtleDivider, thickness = 0.75.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 196.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    items.forEachIndexed { index, queued ->
                        QueuedCompactRow(
                            queued = queued,
                            index = index,
                            isStreaming = isStreaming,
                            onEdit = { onEditItem(queued) },
                            onSteer = { onSteerItem(queued) },
                            onRemove = { onRemoveItem(queued) },
                        )
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                color = colors.subtleDivider,
                                thickness = 0.75.dp,
                                modifier = Modifier.padding(start = 34.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuedSingleRow(
    queued: QueuedMessageItem,
    isStreaming: Boolean,
    onEdit: () -> Unit,
    onSteer: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
            .testTag("composer-queued-row-${queued.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onEdit)
                .padding(vertical = 2.dp)
                .testTag("btn-edit-queued-${queued.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = colors.statusWaiting,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = queuedPreviewText(queued),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        QueuedRowActions(
            queuedId = queued.id,
            isStreaming = isStreaming,
            onSteer = onSteer,
            onRemove = onRemove,
        )
    }
}

@Composable
private fun QueuedCompactRow(
    queued: QueuedMessageItem,
    index: Int,
    isStreaming: Boolean,
    onEdit: () -> Unit,
    onSteer: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
            .testTag("composer-queued-row-${queued.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onEdit)
                .padding(vertical = 2.dp)
                .testTag("btn-edit-queued-${queued.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (index == 0) colors.statusWaiting else colors.inkMuted,
                modifier = Modifier.width(16.dp),
            )
            Text(
                text = queuedPreviewText(queued),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        QueuedRowActions(
            queuedId = queued.id,
            isStreaming = isStreaming,
            onSteer = onSteer,
            onRemove = onRemove,
        )
    }
}

@Composable
private fun QueuedRowActions(
    queuedId: String,
    isStreaming: Boolean,
    onSteer: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        onClick = onSteer,
        shape = RoundedCornerShape(50),
        color = colors.accentPeriwinkle.copy(alpha = 0.15f),
        border = BorderStroke(0.75.dp, colors.accentPeriwinkle.copy(alpha = 0.30f)),
        modifier = Modifier.testTag("btn-steer-queued-$queuedId"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.5.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (isStreaming) tr("Steer", "引导") else tr("Send", "发送"),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.accentPeriwinkle,
            )
        }
    }

    IconButton(
        onClick = onRemove,
        modifier = Modifier
            .size(26.dp)
            .testTag("btn-remove-queued-$queuedId"),
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = tr("Remove queued message", "删除排队消息"),
            tint = colors.inkMuted,
            modifier = Modifier.size(15.dp),
        )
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
                text = tr("Queued (${items.size})", "排队消息 (${items.size})"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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
                    val count = item.attachments.size
                    if (count == 1) tr("1 attachment", "1 个附件") else tr("$count attachments", "$count 个附件")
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
