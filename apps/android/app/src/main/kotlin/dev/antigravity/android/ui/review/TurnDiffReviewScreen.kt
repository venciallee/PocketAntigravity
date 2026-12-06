package dev.antigravity.android.ui.review

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravityChip
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.components.MarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.JupyterCellKind
import dev.antigravity.shared.model.JupyterNotebookDocument
import dev.antigravity.shared.protocol.CapabilitySupportState
import dev.antigravity.shared.protocol.HostCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * UE12_TURN_DIFF_REVIEW: Minimalist Changed Files & Unified Diff view aligned with
 * Antigravity Web/Browser ("Make Things Simple and Safe").
 *
 * Surfaces only real-protocol capabilities:
 * - Compact top bar (`Changed files` + conversation title + total `+N -M` pill, plus optional
 *   live-only overflow `Revert file` with confirmation when the host supports `TURN_DIFF`).
 * - Horizontal changed-file pill strip + slim full-path bar.
 * - Full-viewport unified syntax-highlighted code diff with word-level emphasis.
 * - On-demand inline line comment composer (collapsed by default; tap any line to ask the agent
 *   directly via `SendUserCascadeMessage`).
 */
@Composable
fun TurnDiffReviewScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    sendScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val lang = LocalAppLanguage.current
    val reviewState by coordinator.reviewStore.state.collectAsState()
    val chatState by coordinator.chatState.collectAsState()
    val syncState by coordinator.syncState.collectAsState()
    val settingsState by coordinator.settingsStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope

    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatState.activeCascadeId.ifBlank { if (isVerify) "cas-rate-limiter" else "" }
    val activeSummary = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull {
            it.cascadeId == activeCascadeId ||
                dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, activeCascadeId)
        }
    }
    val headerSubtitle = if (isVerify) {
        "Add rate limiter to /transfers"
    } else {
        activeSummary?.title?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Conversation changes", "当前对话变更")
    }

    var hostSupportsTurnDiff by remember { mutableStateOf(false) }
    // `false` until the first load pass ends, so the first frame shows a skeleton, not "No changed files".
    var hasFinishedInitialLoad by remember(activeCascadeId) { mutableStateOf(false) }

    val loadDiffs: suspend () -> Unit = {
        try {
            coordinator.reviewStore.hydrateFromStepsIfEmpty(chatState.activeSteps)
            val client = coordinator.connectionStore.activeClient()
            hostSupportsTurnDiff = client?.capabilityProfile()?.supportState(HostCapability.TURN_DIFF) ==
                CapabilitySupportState.SUPPORTED
            coordinator.reviewStore.refreshTurnDiff(
                client = client,
                cascadeId = activeCascadeId,
                fallbackSteps = chatState.activeSteps,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // refreshTurnDiff reports request failures via reviewState.turnDiffLoadFailure
        } finally {
            hasFinishedInitialLoad = true
        }
    }

    LaunchedEffect(activeCascadeId) {
        if (!isVerify && activeCascadeId.isNotBlank()) {
            loadDiffs()
        }
    }
    val retryLoad: () -> Unit = { scope.launch { loadDiffs() } }
    val isLoadingDiffs = !isVerify && activeCascadeId.isNotBlank() &&
        (reviewState.isLoadingTurnDiff || !hasFinishedInitialLoad)
    val loadFailure = reviewState.turnDiffLoadFailure?.takeIf { !isVerify && !reviewState.isLoadingTurnDiff }

    val diffs = remember(reviewState.diffs, chatState.activeSteps, isVerify) {
        if (reviewState.diffs.isNotEmpty() || isVerify) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(chatState.activeSteps)
        }
    }
    val fileIndex = reviewState.selectedDiffFileIndex.coerceIn(0, (diffs.size - 1).coerceAtLeast(0))
    val activeDiff = diffs.getOrNull(fileIndex)
    val totalAdditions = remember(diffs) { diffs.sumOf { it.additions.coerceAtLeast(0) } }
    val totalDeletions = remember(diffs) { diffs.sumOf { it.deletions.coerceAtLeast(0) } }

    val canRevertActiveLiveFile = !isVerify && activeDiff != null && hostSupportsTurnDiff

    var selectedCommentLine by remember(activeCascadeId, fileIndex) { mutableStateOf<Int?>(null) }
    var lineCommentDraft by remember(activeCascadeId, fileIndex) { mutableStateOf("") }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRevertDialog by remember { mutableStateOf(false) }

    if (showRevertDialog && activeDiff != null) {
        val cleanPath = FilePatchDiff.cleanDisplayFilePath(activeDiff.filePath)
        AlertDialog(
            onDismissRequest = { showRevertDialog = false },
            containerColor = colors.surfaceCard,
            titleContentColor = colors.inkReading,
            textContentColor = colors.inkSecondary,
            title = {
                Text(
                    text = tr("Revert file changes?", "还原此文件的更改？"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = tr(
                        "This discards uncommitted edits in $cleanPath on the connected host.",
                        "此操作将丢弃远程主机上 $cleanPath 的未提交更改。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRevertDialog = false
                        val targetPath = activeDiff.filePath
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                val client = coordinator.connectionStore.activeClient()
                                coordinator.reviewStore.discardFile(
                                    client = client,
                                    cascadeId = activeCascadeId,
                                    filePath = targetPath,
                                )
                                feedbackBanner = lang.t("Reverted $cleanPath", "已还原 $cleanPath")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (t: Throwable) {
                                feedbackBanner = t.message ?: lang.t("Failed to revert file", "还原文件失败")
                            }
                        }
                    },
                ) {
                    Text(
                        text = tr("Revert file", "还原文件"),
                        color = colors.statusError,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevertDialog = false }) {
                    Text(tr("Cancel", "取消"), color = colors.inkSecondary)
                }
            },
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
        containerColor = colors.canvasObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-back-diff-review"),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = tr("Changed files", "变更文件"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                    )
                    Text(
                        text = headerSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (diffs.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.testTag("diff-summary-pill"),
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfacePill,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "+$totalAdditions",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.statusDone,
                                maxLines = 1,
                            )
                            Text(
                                text = "-$totalDeletions",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.statusError,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (canRevertActiveLiveFile) {
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = AntigravityDesignTokens.MinTouchTarget,
                                    minHeight = AntigravityDesignTokens.MinTouchTarget,
                                )
                                .testTag("btn-diff-overflow-menu"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = tr("More actions", "更多操作"),
                                tint = colors.inkReading,
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = colors.surfacePopover,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Revert file", "还原此文件"),
                                        color = colors.statusError,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showRevertDialog = true
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            if (diffs.isNotEmpty()) {
                if (isLoadingDiffs) {
                    DiffSyncStrip()
                } else if (loadFailure != null) {
                    DiffRefreshFailedBanner(failure = loadFailure, onRetry = retryLoad)
                }
            }

            // Horizontal Changed-File Pill Strip
            if (diffs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("diff-file-switcher"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    diffs.forEachIndexed { idx, diff ->
                        val isSelected = idx == fileIndex
                        val cleanPath = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
                        val shortName = cleanPath.substringAfterLast('/').ifBlank { cleanPath }
                        Surface(
                            onClick = {
                                coordinator.reviewStore.selectDiffFile(idx)
                                selectedCommentLine = null
                                lineCommentDraft = ""
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("diff-file-chip-$idx"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) colors.surfaceCard else colors.surfacePill,
                            border = BorderStroke(
                                width = if (isSelected) 1.2.dp else 0.8.dp,
                                color = if (isSelected) {
                                    colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.68f else 0.78f)
                                } else {
                                    colors.cardBorder
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AntigravityFileIcon(
                                    path = cleanPath,
                                    size = 16.dp,
                                )
                                Text(
                                    text = shortName,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (isSelected) colors.inkReading else colors.inkSecondary,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "+${diff.additions}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.statusDone,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "-${diff.deletions}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.statusError,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (activeDiff != null) {
                val activeDisplayPath = FilePatchDiff.cleanDisplayFilePath(activeDiff.filePath)

                // Slim Active File Path Strip
                HorizontalDivider(color = colors.subtleDivider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceCodeBlock)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("diff-active-file-bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = activeDisplayPath,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (diffs.size > 1) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${fileIndex + 1} / ${diffs.size}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = colors.inkMuted,
                        )
                    }
                }
                HorizontalDivider(color = colors.subtleDivider)

                // Full-Viewport Scrollable Unified Diff + On-Demand Inline Line Comment
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val hasInlineHunk = activeDiff.lines.firstOrNull()?.kind == DiffLine.Kind.HUNK_HEADER
                    if (!hasInlineHunk && activeDiff.hunkHeader.isNotBlank()) {
                        DiffHunkGapRow(
                            header = activeDiff.hunkHeader,
                            hiddenLineCount = FilePatchDiff.hiddenLineCountBeforeHunk(activeDiff.hunkHeader, previousHeader = null),
                        )
                    }
                    val hiddenLineCounts = remember(activeDiff.lines) {
                        FilePatchDiff.hiddenLineCountsByHunkLineId(activeDiff.lines)
                    }

                    val codeLines = activeDiff.lines.filter { it.kind != DiffLine.Kind.HUNK_HEADER }
                    if (codeLines.isEmpty() && !isVerify && reviewState.isLoadingTurnDiff) {
                        Row(
                            modifier = Modifier
                                .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp)
                                .testTag("diff-file-lines-loading"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                color = colors.inkMuted,
                                strokeWidth = 1.5.dp,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = tr("Fetching line changes…", "正在获取逐行变更…"),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = colors.inkMuted,
                            )
                        }
                        DiffSkeletonRows(rowCount = 8, seed = 2)
                    } else if (codeLines.isEmpty() && !isVerify) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 44.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr(
                                    "Patch lines were not returned by this host for $activeDisplayPath.",
                                    "当前主机未返回 $activeDisplayPath 的逐行变更内容。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        activeDiff.lines.forEach { line ->
                            if (line.kind == DiffLine.Kind.HUNK_HEADER) {
                                DiffHunkGapRow(header = line.text, hiddenLineCount = hiddenLineCounts[line.id])
                            } else {
                                val lineNum = line.displayLineNumber
                                val isSelectedLine = lineNum != null && lineNum == selectedCommentLine
                                DiffCodeLineRow(
                                    line = line,
                                    isSelected = isSelectedLine,
                                    onClick = {
                                        if (lineNum != null) {
                                            if (selectedCommentLine == lineNum) {
                                                selectedCommentLine = null
                                            } else {
                                                coordinator.reviewStore.selectDiffLine(lineNum)
                                                selectedCommentLine = lineNum
                                                if (isVerify && lineNum == 29 && lineCommentDraft.isBlank()) {
                                                    lineCommentDraft = EsddVerificationFixtures.INITIAL_LINE_COMMENT_DRAFT
                                                } else if (!isVerify) {
                                                    lineCommentDraft = ""
                                                }
                                            }
                                        }
                                    },
                                    modifier = if (activeDisplayPath == "middleware/ratelimit.go" && lineNum == 29) {
                                        Modifier.testTag("diff-line-29")
                                    } else {
                                        Modifier
                                    },
                                )

                                AnimatedVisibility(
                                    visible = isSelectedLine && lineNum != null,
                                    enter = fadeIn() + expandVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ),
                                    exit = fadeOut() + shrinkVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ),
                                ) {
                                    val targetLine = lineNum ?: 29
                                    InlineLineCommentComposerCard(
                                        lineNumber = targetLine,
                                        draftText = lineCommentDraft,
                                        onDraftChange = { lineCommentDraft = it },
                                        onDismiss = { selectedCommentLine = null },
                                        onSendToAgent = {
                                            val trimmed = lineCommentDraft.trim()
                                            if (trimmed.isNotEmpty()) {
                                                coordinator.reviewStore.addDiffLineComment(
                                                    filePath = activeDisplayPath,
                                                    lineNumber = targetLine,
                                                    body = trimmed,
                                                    sentToAgent = true,
                                                )
                                                if (!isVerify && activeCascadeId.isNotBlank()) {
                                                    val formattedPrompt = "$activeDisplayPath:$targetLine — $trimmed"
                                                    effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                        try {
                                                            coordinator.sendMessage(
                                                                cascadeId = activeCascadeId,
                                                                message = formattedPrompt,
                                                                workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                                                                modelId = settingsState.selectedModelId,
                                                                effort = settingsState.selectedEffort,
                                                                mode = settingsState.selectedMode,
                                                                agentPersona = settingsState.selectedAgentPersona,
                                                                isCloud = activeSummary?.isCloud == true,
                                                                cloudProjectId = activeSummary?.cloudProjectId,
                                                                instanceUuidOverride = activeSummary?.originInstanceUuid,
                                                                localProjectId = if (activeSummary?.isCloud == true) null else activeSummary?.localProjectId,
                                                                preserveDraftInput = true,
                                                            )
                                                        } catch (e: CancellationException) {
                                                            throw e
                                                        } catch (_: Throwable) {
                                                            // Surfaced via chatStore.stepLoadErrorText
                                                        }
                                                    }
                                                }
                                                feedbackBanner = lang.t(
                                                    "Sent line $targetLine comment to agent",
                                                    "已将第 $targetLine 行的评论发送给智能体",
                                                )
                                                lineCommentDraft = ""
                                                selectedCommentLine = null
                                            }
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }

                        if (feedbackBanner != null) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = colors.statusDone.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, colors.statusDone.copy(alpha = 0.35f)),
                            ) {
                                Text(
                                    text = feedbackBanner.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.statusDone,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }

                        // Subtle Footer Hint (zero heavy buttons)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 20.dp)
                                .testTag("diff-tap-line-hint"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr(
                                    "Tap any line to comment and send to agent",
                                    "轻点任意代码行即可评论并发送给智能体",
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
            } else if (isLoadingDiffs) {
                DiffLoadingSkeleton(
                    label = tr("Loading changed files…", "正在加载变更文件…"),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("diff-loading-skeleton"),
                )
            } else if (loadFailure != null) {
                DiffLoadFailureView(
                    failure = loadFailure,
                    onRetry = retryLoad,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("diff-empty-state"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    ) {
                        Text(
                            text = tr("No changed files yet", "暂无变更文件"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr(
                                "Files edited during this conversation will appear here.",
                                "当前对话中修改过的文件会显示在这里。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffCodeLineRow(
    line: DiffLine,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val rowBg = when {
        isSelected -> colors.surfaceSelectionTint
        line.kind == DiffLine.Kind.ADDITION -> colors.surfaceDiffAdd
        line.kind == DiffLine.Kind.DELETION -> colors.surfaceDiffRemove
        else -> Color.Transparent
    }
    val prefixSymbol = when (line.kind) {
        DiffLine.Kind.ADDITION -> "+"
        DiffLine.Kind.DELETION -> "-"
        else -> " "
    }
    val prefixColor = when (line.kind) {
        DiffLine.Kind.ADDITION -> colors.statusDone
        DiffLine.Kind.DELETION -> colors.statusError
        else -> Color.Transparent
    }
    val lineNumColor = when {
        isSelected -> colors.accentPeriwinkle
        line.kind == DiffLine.Kind.ADDITION -> colors.statusDone
        line.kind == DiffLine.Kind.DELETION -> colors.statusError
        else -> colors.inkMuted
    }

    val highlightedCode = remember(line.text, line.wordHighlightRange, line.kind, colors) {
        buildSyntaxHighlightedDiffLine(line, colors)
    }

    val selectionBarColor = colors.accentPeriwinkle
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = if (isSelected) 34.dp else 26.dp)
            .background(rowBg)
            .drawBehind {
                if (isSelected) {
                    drawRect(color = selectionBarColor, size = Size(3.dp.toPx(), size.height))
                }
            }
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 12.dp, top = if (isSelected) 6.dp else 4.dp, bottom = if (isSelected) 6.dp else 4.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(
                text = line.displayLineNumber?.toString().orEmpty(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                ),
                color = lineNumColor,
                textAlign = TextAlign.End,
                modifier = Modifier.width(24.dp),
            )
            Text(
                text = prefixSymbol,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                ),
                color = prefixColor,
                modifier = Modifier.width(10.dp),
            )
            // Long lines wrap instead of being cut off with an ellipsis.
            Text(
                text = highlightedCode,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InlineLineCommentComposerCard(
    lineNumber: Int,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSendToAgent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val canSend = draftText.isNotBlank()
    AntigravitySurfaceCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("line-comment-composer"),
        containerColor = colors.surfaceCard,
        borderColor = colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.45f else 0.55f),
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(13.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("Line $lineNumber", "第 $lineNumber 行"),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.accentPeriwinkle,
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("btn-close-line-comment"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Close", "关闭"),
                    tint = colors.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(modifier = Modifier.fillMaxWidth()) {
            if (draftText.isEmpty()) {
                Text(
                    text = tr("Ask agent about this line…", "针对此行向智能体提问或提出建议…"),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    ),
                    color = colors.inkMuted,
                )
            }
            BasicTextField(
                value = draftText,
                onValueChange = onDraftChange,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = colors.inkReading,
                ),
                cursorBrush = SolidColor(colors.accentPeriwinkle),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("line-comment-input"),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onSendToAgent,
                enabled = canSend,
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .testTag("btn-send-to-agent"),
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPeriwinkle,
                    contentColor = colors.inkOnPrimaryCta,
                    disabledContainerColor = colors.surfacePill,
                    disabledContentColor = colors.inkMuted,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = tr("Send to agent", "发送给智能体"),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

private fun buildSyntaxHighlightedDiffLine(
    line: DiffLine,
    colors: AntigravityExtendedColors,
): AnnotatedString = buildAnnotatedString {
    val text = line.text
    val highlight = line.wordHighlightRange
    val highlightStart = if (!highlight.isNullOrEmpty()) text.indexOf(highlight) else -1
    val keywords = setOf("type", "struct", "const", "func", "defer", "return", "if", "else", "for", "var", "let", "val", "fun")
    val types = setOf("float64", "string", "bool", "int", "Time", "Mutex", "Limiter", "Router", "String", "Int", "Bool")

    var i = 0
    while (i < text.length) {
        if (highlight != null && highlightStart >= 0 && i == highlightStart) {
            val bg = when (line.kind) {
                DiffLine.Kind.DELETION -> colors.statusError.copy(alpha = if (colors.isDark) 0.34f else 0.22f)
                DiffLine.Kind.ADDITION -> colors.statusDone.copy(alpha = if (colors.isDark) 0.32f else 0.22f)
                else -> colors.surfaceSelectionTint
            }
            withStyle(SpanStyle(background = bg, color = colors.inkReading, fontWeight = FontWeight.Medium)) {
                append(highlight)
            }
            i += highlight.length
            continue
        }
        val ch = text[i]
        if (ch == '"') {
            var j = i + 1
            while (j < text.length && text[j] != '"') j++
            if (j < text.length) j++
            withStyle(SpanStyle(color = colors.syntaxString)) { append(text.substring(i, j)) }
            i = j
            continue
        }
        if (ch.isLetter() || ch == '_') {
            var j = i
            while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            val token = text.substring(i, j)
            val tint = when {
                token in keywords -> colors.syntaxKeyword
                token in types -> colors.syntaxType
                else -> colors.inkReading
            }
            withStyle(SpanStyle(color = tint)) { append(token) }
            i = j
        } else if (ch.isDigit()) {
            withStyle(SpanStyle(color = colors.syntaxNumber)) { append(ch) }
            i++
        } else {
            append(ch)
            i++
        }
    }
}

/**
 * Rich multi-format artifact viewer sheet supporting Markdown, PDF, Jupyter `.ipynb` notebooks,
 * Images/Videos, Generative UI HTML, and forward-compatible unknown artifacts.
 */
@Composable
fun RichArtifactViewerSheet(
    artifact: ArtifactSnapshot,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val embedResolver = dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver.current
    var showRawNotebook by remember { mutableStateOf(false) }
    var resolvedResource by remember(artifact.artifactPath) {
        mutableStateOf<dev.antigravity.shared.model.ResolvedEmbedResource?>(null)
    }
    var isLoadingResource by remember(artifact.artifactPath) { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(artifact.artifactPath, embedResolver) {
        val needsRemote = artifact.content.isBlank() ||
            artifact.kind == ArtifactKind.IMAGE_ASSET ||
            artifact.kind == ArtifactKind.VIDEO_ASSET ||
            artifact.kind == ArtifactKind.PDF_DOCUMENT
        if (!needsRemote || embedResolver == null) return@LaunchedEffect
        isLoadingResource = true
        try {
            resolvedResource = embedResolver(artifact.artifactPath)
        } finally {
            isLoadingResource = false
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-rich-artifact-viewer"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 6.dp),
                ) {
                    Text(
                        text = artifact.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = artifact.artifactPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(tr("Done", "完成"), color = colors.accentPeriwinkle)
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (artifact.kind) {
                    ArtifactKind.JUPYTER_NOTEBOOK -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AntigravityChip(
                                label = tr("Preview", "预览"),
                                selected = !showRawNotebook,
                                onClick = { showRawNotebook = false },
                            )
                            AntigravityChip(
                                label = tr("Raw JSON", "原始 JSON"),
                                selected = showRawNotebook,
                                onClick = { showRawNotebook = true },
                            )
                        }
                        if (showRawNotebook) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surfaceCodeBlock,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = artifact.content,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.inkLabel,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        } else {
                            val doc = remember(artifact.content) {
                                JupyterNotebookDocument.parse(artifact.content)
                            }
                            if (doc != null) {
                                Text(
                                    text = tr(
                                        "Kernel: ${doc.kernelName} · ${doc.cells.size} cells",
                                        "内核：${doc.kernelName} · ${doc.cells.size} 个单元格",
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accentPeriwinkle,
                                )
                                doc.cells.forEachIndexed { idx, cell ->
                                    AntigravitySurfaceCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentPadding = PaddingValues(12.dp),
                                    ) {
                                        Text(
                                            text = if (cell.cellType == JupyterCellKind.CODE) {
                                                "In [${cell.executionCount ?: " "}]:"
                                            } else {
                                                "Markdown #${idx + 1}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.inkMuted,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = cell.source,
                                            style = if (cell.cellType == JupyterCellKind.CODE) {
                                                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                                            } else {
                                                MaterialTheme.typography.bodyMedium
                                            },
                                            color = colors.inkReading,
                                        )
                                        cell.outputs.forEach { out ->
                                            val outputText = out.errorValue?.let { "${out.errorName ?: "Error"}: $it" }
                                                ?: out.text
                                            if (!outputText.isNullOrBlank()) {
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = outputText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (out.errorValue != null) colors.statusError else colors.statusDone,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = artifact.content,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.inkLabel,
                                )
                            }
                        }
                    }

                    ArtifactKind.PDF_DOCUMENT -> {
                        val pdfBytes = resolvedResource?.binaryData ?: remember(artifact.content) {
                            runCatching {
                                if (artifact.content.isNotBlank()) android.util.Base64.decode(artifact.content, android.util.Base64.DEFAULT) else null
                            }.getOrNull()
                        }
                        if (pdfBytes != null && pdfBytes.isNotEmpty()) {
                            dev.antigravity.android.core.ui.components.SandboxedPdfPreviewView(
                                pdfBytes = pdfBytes,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (isLoadingResource) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = tr("PDF Document", "PDF 文档"),
                                        tint = colors.statusError,
                                        modifier = Modifier.size(24.dp),
                                    )
                                    Column {
                                        Text(
                                            text = artifact.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.inkReading,
                                        )
                                        Text(
                                            text = artifact.summary.ifBlank { tr("PDF Document Preview", "PDF 文档预览") },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ArtifactKind.IMAGE_ASSET -> {
                        val imageBitmap = remember(resolvedResource?.binaryData, artifact.content) {
                            resolvedResource?.binaryData?.let { bytes ->
                                dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBytesSync(
                                    cacheKey = "art-img:${artifact.artifactPath}:${bytes.size}",
                                    bytes = bytes,
                                    isThumbnail = false,
                                )
                            } ?: dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache.decodeBase64Sync(
                                cacheKey = "art-img-b64:${artifact.artifactPath}:${artifact.content.length}",
                                base64Data = artifact.content.takeIf { it.isNotBlank() },
                                isThumbnail = false,
                            )
                        }
                        if (imageBitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = imageBitmap,
                                contentDescription = artifact.title,
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(360.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceCodeBlock),
                            )
                        } else if (isLoadingResource) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Image,
                                        contentDescription = tr("Image Asset", "图片资源"),
                                        tint = colors.accentPeriwinkle,
                                        modifier = Modifier.size(24.dp),
                                    )
                                    Column {
                                        Text(
                                            text = artifact.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.inkReading,
                                        )
                                        Text(
                                            text = artifact.summary.ifBlank { artifact.artifactPath },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ArtifactKind.VIDEO_ASSET -> {
                        val videoBytes = resolvedResource?.binaryData
                        val remoteUrl = artifact.content.takeIf {
                            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                        }
                        if ((videoBytes != null && videoBytes.isNotEmpty()) || remoteUrl != null) {
                            dev.antigravity.android.core.ui.components.SandboxedVideoPreviewPlayer(
                                binaryData = videoBytes,
                                remoteUrl = remoteUrl,
                                fileNameHint = artifact.title.ifBlank { artifact.artifactPath },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(320.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                        } else if (isLoadingResource) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(16.dp),
                            ) {
                                Text(
                                    text = tr("Video preview unavailable: ${artifact.title}", "暂无法预览视频：${artifact.title}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }

                    ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> {
                        val effectiveContent = artifact.content.ifBlank { resolvedResource?.textContent.orEmpty() }
                        val isRemoteUrl = effectiveContent.trim().startsWith("http://", ignoreCase = true) ||
                            effectiveContent.trim().startsWith("https://", ignoreCase = true)
                        val isDark = androidx.compose.foundation.isSystemInDarkTheme()
                        if (effectiveContent.isBlank() && isLoadingResource) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                        } else if (effectiveContent.isNotBlank()) {
                            dev.antigravity.android.core.ui.components.SandboxedHtmlWidgetWebView(
                                htmlContent = if (isRemoteUrl) null else dev.antigravity.android.core.ui.components.AndroidEmbedHtmlWrapper.wrapHtml(effectiveContent, isDark),
                                remoteUrl = if (isRemoteUrl) effectiveContent.trim() else null,
                                isDarkMode = isDark,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(480.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                        } else {
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Text(
                                    text = tr("Interactive HTML preview unavailable.", "暂无法预览交互式 HTML。"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }

                    ArtifactKind.UNKNOWN -> {
                        AntigravitySurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = tr("Forward-compatible artifact", "前向兼容产物"),
                                    tint = colors.accentPeriwinkle,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = tr("Artifact Preview (${artifact.rawKindName ?: "Raw"})", "产物预览（${artifact.rawKindName ?: "原始"}）"),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.inkReading,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = artifact.content.ifBlank { artifact.summary },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.inkLabel,
                            )
                        }
                    }

                    ArtifactKind.IMPLEMENTATION_PLAN,
                    ArtifactKind.WALKTHROUGH,
                    ArtifactKind.TASK_LIST,
                    -> {
                        val effectiveMarkdown = artifact.content.ifBlank { resolvedResource?.textContent.orEmpty() }
                        val metaLine = buildList {
                            add("v${artifact.version}")
                            if (artifact.summary.isNotBlank()) add(artifact.summary)
                        }.joinToString(" · ")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                        }
                        if (effectiveMarkdown.isBlank() && isLoadingResource) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentPeriwinkle,
                                )
                                Text(
                                    text = tr("Loading artifact…", "正在加载产物内容…"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                            }
                        } else if (effectiveMarkdown.isBlank()) {
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Text(
                                    text = tr("Content unavailable.", "暂无法加载内容。"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                            }
                        } else {
                            MarkdownContentView(markdown = effectiveMarkdown)
                        }
                    }
                }
            }
        }
    }
}
