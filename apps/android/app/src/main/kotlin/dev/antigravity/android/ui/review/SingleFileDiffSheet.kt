package dev.antigravity.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityChip
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SingleFileDisplayMode {
    DIFF,
    CONTENT,
}

/**
 * Lightweight single-file Diff & Content preview sheet opened when tapping a modified or viewed
 * file inside chat steps or Conversation Overview. Keeps chrome minimal (single top bar + compact
 * path strip + full code body) with optional one-tap escalation to multi-file TurnDiffReviewScreen.
 */
@Composable
fun SingleFileDiffSheet(
    coordinator: AntigravityCoreCoordinator,
    filePath: String,
    stepIndex: Int? = null,
    onDismiss: () -> Unit,
    // `null` when opened from the multi-file review page itself, so the sheet does not offer to go back there.
    onOpenFullReview: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()

    val matchedStep = remember(chatState.activeSteps, filePath, stepIndex) {
        if (stepIndex != null) {
            chatState.activeSteps.firstOrNull { it.stepIndex == stepIndex }
        } else {
            null
        } ?: if (CodeActionPayload.isPlaceholderUri(filePath)) {
            null
        } else {
            chatState.activeSteps.lastOrNull { step ->
                step.codeAction?.let { it.hasResolvedFilePath && FilePatchDiff.matchesFilePath(it.targetFileUri, filePath) } == true ||
                    step.viewFile?.let { FilePatchDiff.matchesFilePath(it.fileUri, filePath) } == true
            }
        }
    }
    val effectiveFilePath = remember(matchedStep, filePath) {
        matchedStep?.codeAction?.takeIf { it.hasResolvedFilePath }?.targetFileUri
            ?: matchedStep?.viewFile?.fileUri?.takeIf { !CodeActionPayload.isPlaceholderUri(it) }
            ?: filePath
    }
    val hasValidFilePath = remember(effectiveFilePath) {
        !CodeActionPayload.isPlaceholderUri(effectiveFilePath)
    }
    val displayPath = remember(effectiveFilePath, hasValidFilePath) {
        if (hasValidFilePath) FilePatchDiff.cleanDisplayFilePath(effectiveFilePath) else ""
    }
    val fallbackTitle = tr("File change", "文件变更")
    val fileName = remember(displayPath, hasValidFilePath, fallbackTitle) {
        if (hasValidFilePath) {
            displayPath.substringAfterLast('/').ifBlank { displayPath }
        } else {
            fallbackTitle
        }
    }
    val matchedCodeAction = remember(matchedStep, chatState.activeSteps, effectiveFilePath, hasValidFilePath) {
        matchedStep?.codeAction ?: if (!hasValidFilePath) {
            null
        } else {
            chatState.activeSteps.asReversed()
                .mapNotNull { it.codeAction }
                .firstOrNull { it.hasResolvedFilePath && FilePatchDiff.matchesFilePath(it.targetFileUri, effectiveFilePath) }
        }
    }
    val matchedViewFile = remember(matchedStep, chatState.activeSteps, effectiveFilePath, hasValidFilePath) {
        matchedStep?.viewFile ?: if (!hasValidFilePath) {
            null
        } else {
            chatState.activeSteps.asReversed()
                .mapNotNull { it.viewFile }
                .firstOrNull { FilePatchDiff.matchesFilePath(it.fileUri, effectiveFilePath) }
        }
    }

    val synthesizedDiffs = remember(chatState.activeSteps) {
        FilePatchDiff.synthesizeFromSteps(chatState.activeSteps)
    }
    val effectiveDiffs = remember(reviewState.diffs, synthesizedDiffs, coordinator.isVerificationMode) {
        if (reviewState.diffs.isNotEmpty() || coordinator.isVerificationMode) {
            reviewState.diffs
        } else {
            synthesizedDiffs
        }
    }
    val matchedPatch = remember(effectiveDiffs, effectiveFilePath, hasValidFilePath) {
        if (!hasValidFilePath) {
            null
        } else {
            effectiveDiffs.firstOrNull { FilePatchDiff.matchesFilePath(it.filePath, effectiveFilePath) }
        }
    }

    val stepParsedDiffLines = remember(matchedCodeAction) {
        val ca = matchedCodeAction
        if (ca != null && ca.diffPreviewLines.isNotEmpty()) {
            FilePatchDiff.parseUnifiedDiffLines(ca.diffPreviewLines, startLineHint = ca.startLine)
        } else {
            emptyList()
        }
    }
    val resolvedDiffLines = remember(stepParsedDiffLines, matchedPatch) {
        when {
            stepParsedDiffLines.isNotEmpty() -> stepParsedDiffLines
            matchedPatch != null && matchedPatch.lines.isNotEmpty() -> matchedPatch.lines
            else -> emptyList()
        }
    }
    val resolvedTextContent = remember(matchedCodeAction, matchedViewFile) {
        matchedCodeAction?.fileContent?.takeIf { it.isNotEmpty() }
            ?: matchedViewFile?.fileContent?.takeIf { it.isNotEmpty() }
    }

    val additionsCount = remember(matchedCodeAction, matchedPatch, resolvedDiffLines) {
        when {
            matchedCodeAction != null && (matchedCodeAction.additions > 0 || matchedCodeAction.deletions > 0) ->
                matchedCodeAction.additions
            matchedPatch != null -> matchedPatch.additions
            else -> resolvedDiffLines.count { it.kind == DiffLine.Kind.ADDITION }
        }
    }
    val deletionsCount = remember(matchedCodeAction, matchedPatch, resolvedDiffLines) {
        when {
            matchedCodeAction != null && (matchedCodeAction.additions > 0 || matchedCodeAction.deletions > 0) ->
                matchedCodeAction.deletions
            matchedPatch != null -> matchedPatch.deletions
            else -> resolvedDiffLines.count { it.kind == DiffLine.Kind.DELETION }
        }
    }

    var displayMode by remember(filePath) { mutableStateOf(SingleFileDisplayMode.DIFF) }
    var isLoadingRemote by remember(filePath) { mutableStateOf(false) }
    // `false` until the first load pass ends, so the first frame shows a skeleton, not an empty state.
    var hasFinishedInitialLoad by remember(filePath) { mutableStateOf(false) }
    var loadFailure by remember(filePath) { mutableStateOf<DiffLoadFailure?>(null) }
    var didCopy by remember(filePath) { mutableStateOf(false) }

    val canToggleDiffAndContent = resolvedDiffLines.isNotEmpty() && resolvedTextContent != null
    val effectiveMode = when {
        resolvedDiffLines.isNotEmpty() && (displayMode == SingleFileDisplayMode.DIFF || resolvedTextContent == null) ->
            SingleFileDisplayMode.DIFF
        resolvedTextContent != null -> SingleFileDisplayMode.CONTENT
        else -> SingleFileDisplayMode.DIFF
    }

    val latestResolvedDiffLines by rememberUpdatedState(resolvedDiffLines)
    val latestResolvedTextContent by rememberUpdatedState(resolvedTextContent)
    val latestHasValidFilePath by rememberUpdatedState(hasValidFilePath)
    val loadIfNeeded: suspend (Boolean) -> Unit = { forceTurnDiffReload ->
        val cascadeId = chatState.activeCascadeId
        try {
            if (!coordinator.isVerificationMode && cascadeId.isNotBlank()) {
                loadFailure = null
                val needsStepRepair = !latestHasValidFilePath ||
                    (latestResolvedDiffLines.isEmpty() && latestResolvedTextContent == null)
                if (stepIndex != null && needsStepRepair) {
                    isLoadingRemote = true
                    try {
                        coordinator.repairStepDetailIfNeeded(stepIndex = stepIndex, cascadeId = cascadeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best effort: the diff request below reports its own failure.
                    }
                }
                val hasNoDiffs = coordinator.reviewStore.state.value.diffs.isEmpty()
                if (latestResolvedDiffLines.isEmpty() && (forceTurnDiffReload || hasNoDiffs)) {
                    isLoadingRemote = true
                    val matchedSummary = coordinator.conversationSyncStore.state.value.summaries.firstOrNull {
                        it.cascadeId == cascadeId ||
                            dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, cascadeId)
                    }
                    coordinator.reviewStore.refreshTurnDiff(
                        client = coordinator.connectionStore.activeClient(),
                        cascadeId = cascadeId,
                        fallbackSteps = chatState.activeSteps,
                        instanceUuidOverride = matchedSummary?.originInstanceUuid,
                        isCloudHint = matchedSummary?.isCloud == true,
                    )
                }
                if (latestResolvedDiffLines.isEmpty() && latestResolvedTextContent == null) {
                    // A failed request is reported as such, not as "the host did not include line changes".
                    loadFailure = coordinator.reviewStore.state.value.turnDiffLoadFailure
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            loadFailure = coordinator.reviewStore.state.value.turnDiffLoadFailure
        } finally {
            isLoadingRemote = false
            hasFinishedInitialLoad = true
        }
    }

    LaunchedEffect(filePath, stepIndex, chatState.activeCascadeId) {
        loadIfNeeded(false)
    }
    val isLoading = isLoadingRemote || reviewState.isLoadingTurnDiff ||
        (!hasFinishedInitialLoad && !coordinator.isVerificationMode)

    fun copyToClipboard(payload: String) {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(fileName, payload))
        didCopy = true
        scope.launch {
            delay(1500L)
            didCopy = false
        }
    }

    val copyablePayload = remember(effectiveMode, resolvedDiffLines, resolvedTextContent, displayPath) {
        when {
            effectiveMode == SingleFileDisplayMode.DIFF && resolvedDiffLines.isNotEmpty() ->
                resolvedDiffLines.joinToString("\n") { line ->
                    when (line.kind) {
                        DiffLine.Kind.ADDITION -> "+${line.text}"
                        DiffLine.Kind.DELETION -> "-${line.text}"
                        DiffLine.Kind.HUNK_HEADER -> line.text
                        DiffLine.Kind.CONTEXT -> " ${line.text}"
                    }
                }
            !resolvedTextContent.isNullOrEmpty() -> resolvedTextContent
            else -> displayPath
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-single-file-diff"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Single compact top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (copyablePayload.isNotEmpty()) {
                    IconButton(
                        onClick = { copyToClipboard(copyablePayload) },
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = AntigravityDesignTokens.MinTouchTarget,
                                minHeight = AntigravityDesignTokens.MinTouchTarget,
                            )
                            .testTag("btn-single-file-copy"),
                    ) {
                        Icon(
                            imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = tr("Copy", "复制"),
                            tint = if (didCopy) colors.statusDone else colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(AntigravityDesignTokens.MinTouchTarget))
                }

                Text(
                    text = fileName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("single-file-diff-title"),
                )

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = AntigravityDesignTokens.MinTouchTarget,
                            minHeight = AntigravityDesignTokens.MinTouchTarget,
                        )
                        .testTag("btn-single-file-done"),
                ) {
                    Text(
                        text = tr("Done", "完成"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accentPeriwinkle,
                    )
                }
            }

            // Compact path + +/- + optional mode strip
            if (hasValidFilePath || additionsCount > 0 || deletionsCount > 0 || canToggleDiffAndContent) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceObsidian)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                AntigravityFileIcon(
                    path = displayPath,
                    size = 18.dp,
                )
                Text(
                    text = displayPath,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                    ),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (additionsCount > 0 || deletionsCount > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (additionsCount > 0) {
                            Text(
                                text = "+$additionsCount",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.statusDone,
                            )
                        }
                        if (deletionsCount > 0) {
                            Text(
                                text = "-$deletionsCount",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.statusError,
                            )
                        }
                    }
                } else if (matchedViewFile != null) {
                    Text(
                        text = "L${matchedViewFile.startLine}–${matchedViewFile.endLine}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkSecondary,
                    )
                }

                if (canToggleDiffAndContent) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AntigravityChip(
                            label = tr("Diff", "变更"),
                            selected = effectiveMode == SingleFileDisplayMode.DIFF,
                            onClick = { displayMode = SingleFileDisplayMode.DIFF },
                        )
                        AntigravityChip(
                            label = tr("File", "全文"),
                            selected = effectiveMode == SingleFileDisplayMode.CONTENT,
                            onClick = { displayMode = SingleFileDisplayMode.CONTENT },
                        )
                    }
                }
                }

                HorizontalDivider(color = colors.subtleDivider)
            }

            // Main scrollable code / diff body
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    effectiveMode == SingleFileDisplayMode.DIFF && resolvedDiffLines.isNotEmpty() -> {
                        val hiddenLineCounts = remember(resolvedDiffLines) {
                            FilePatchDiff.hiddenLineCountsByHunkLineId(resolvedDiffLines)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 6.dp),
                        ) {
                            resolvedDiffLines.forEach { line ->
                                SingleFileDiffLineRow(line = line, hiddenLineCount = hiddenLineCounts[line.id])
                            }
                        }
                    }

                    effectiveMode == SingleFileDisplayMode.CONTENT && !resolvedTextContent.isNullOrEmpty() -> {
                        val contentLines = remember(resolvedTextContent) {
                            resolvedTextContent.replace("\r\n", "\n").split('\n')
                        }
                        val startLine = (matchedViewFile?.startLine ?: 1).coerceAtLeast(1)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 6.dp),
                        ) {
                            contentLines.forEachIndexed { idx, lineText ->
                                SingleFilePlainCodeRow(
                                    lineNumber = startLine + idx,
                                    text = lineText,
                                )
                            }
                        }
                    }

                    isLoading -> {
                        DiffLoadingSkeleton(
                            label = tr("Loading file changes…", "正在加载文件变更…"),
                            rowCount = 16,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("single-file-loading-skeleton"),
                        )
                    }

                    loadFailure != null -> loadFailure?.let { failure ->
                        DiffLoadFailureView(
                            failure = failure,
                            title = if (failure.kind == DiffLoadFailure.Kind.OTHER) {
                                tr("Couldn't load this file's changes", "无法获取这个文件的变更")
                            } else {
                                null
                            },
                            onRetry = { scope.launch { loadIfNeeded(true) } },
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 28.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AntigravityFileIcon(
                                path = displayPath,
                                size = 34.dp,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = fileName,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = colors.inkReading,
                            )
                            val desc = matchedCodeAction?.takeIf { it.hasMeaningfulDescription }?.description.orEmpty()
                            if (desc.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = tr(
                                    "Line-by-line patch content was not included by this host for this step.",
                                    "当前主机未返回此步骤的逐行变更内容。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                                textAlign = TextAlign.Center,
                            )
                            if (hasValidFilePath) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Surface(
                                    onClick = { copyToClipboard(displayPath) },
                                    shape = RoundedCornerShape(100.dp),
                                    color = colors.surfacePill,
                                ) {
                                    Text(
                                        text = if (didCopy) {
                                            tr("Copied path", "已复制路径")
                                        } else {
                                            tr("Copy file path", "复制文件路径")
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    )
                                }
                            } else if (effectiveDiffs.isNotEmpty() && onOpenFullReview != null) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Surface(
                                    onClick = {
                                        onDismiss()
                                        onOpenFullReview()
                                    },
                                    shape = RoundedCornerShape(100.dp),
                                    color = colors.surfacePill,
                                ) {
                                    Text(
                                        text = tr("Review changed files", "查看变更文件"),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (effectiveDiffs.size > 1 && onOpenFullReview != null) {
                HorizontalDivider(color = colors.subtleDivider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceCard)
                        .clickable {
                            coordinator.reviewStore.hydrateFromStepsIfEmpty(chatState.activeSteps)
                            coordinator.reviewStore.selectDiffFileByPath(displayPath)
                            onDismiss()
                            onOpenFullReview()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("btn-single-file-open-full-review"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = tr(
                            "Review all ${effectiveDiffs.size} changed files",
                            "审查全部 ${effectiveDiffs.size} 个变更文件",
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleFileDiffLineRow(line: DiffLine, hiddenLineCount: Int?) {
    val colors = LocalAntigravityColors.current
    if (line.kind == DiffLine.Kind.HUNK_HEADER) {
        DiffHunkGapRow(header = line.text, hiddenLineCount = hiddenLineCount)
        return
    }

    val isAdd = line.kind == DiffLine.Kind.ADDITION
    val isDel = line.kind == DiffLine.Kind.DELETION
    val rowBg = when {
        isAdd -> colors.surfaceDiffAdd
        isDel -> colors.surfaceDiffRemove
        else -> Color.Transparent
    }
    val numColor = when {
        isAdd -> colors.statusDone
        isDel -> colors.statusError
        else -> colors.inkMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(start = 10.dp, end = 14.dp, top = 2.5.dp, bottom = 2.5.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = line.displayLineNumber?.toString().orEmpty(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
            ),
            color = numColor,
            textAlign = TextAlign.End,
            modifier = Modifier.width(34.dp),
        )
        Text(
            text = if (isAdd) "+" else if (isDel) "-" else " ",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            color = if (isAdd) colors.statusDone else if (isDel) colors.statusError else Color.Transparent,
            modifier = Modifier.width(10.dp),
        )
        // Long lines wrap instead of scrolling sideways, matching the multi-file review.
        Text(
            text = line.text.ifEmpty { " " },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            color = colors.inkReading,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SingleFilePlainCodeRow(
    lineNumber: Int,
    text: String,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = lineNumber.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
            ),
            color = colors.inkMuted,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp),
        )
        Text(
            text = text.ifEmpty { " " },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            ),
            color = colors.inkReading,
            modifier = Modifier.weight(1f),
        )
    }
}
