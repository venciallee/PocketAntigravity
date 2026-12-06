package dev.antigravity.android.ui.chat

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityChip
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityScrollToBottomOverlay
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.components.DiffCounterBadge
import dev.antigravity.android.core.ui.components.SectionHeaderLabel
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.rememberIsScrollStateContentOccludedBelow
import dev.antigravity.android.core.ui.components.statusColorFor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.FilePatchDiff
import kotlinx.coroutines.launch

/**
 * Streamlined Conversation Overview Sheet aligned with Antigravity Browser:
 * surfaces only real conversation data on demand — Changed Files, user-visible Artifacts,
 * and linked GitHub Pull Requests — with a clean empty state when none are present.
 */
@Composable
fun ConversationOverviewSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenFileDiff: (filePath: String) -> Unit = {},
    onOpenArtifact: (artifact: ArtifactSnapshot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val uriHandler = LocalUriHandler.current
    val orchState by coordinator.orchestrationStore.state.collectAsState()
    val reviewState by coordinator.reviewStore.state.collectAsState()
    val chatState by coordinator.chatState.collectAsState()
    val overview = orchState.overview
    val activeCascadeId = chatState.activeCascadeId.ifBlank {
        if (coordinator.isVerificationMode) "cas-rate-limiter" else ""
    }

    var isRefreshing by remember(activeCascadeId) { mutableStateOf(false) }

    LaunchedEffect(activeCascadeId) {
        if (!coordinator.isVerificationMode && activeCascadeId.isNotBlank()) {
            isRefreshing = true
            try {
                runCatching { coordinator.refreshConversationOverview(activeCascadeId) }
            } finally {
                isRefreshing = false
            }
        }
    }

    val diffs = remember(reviewState.diffs, chatState.activeSteps, coordinator.isVerificationMode) {
        if (reviewState.diffs.isNotEmpty() || coordinator.isVerificationMode) {
            reviewState.diffs
        } else {
            FilePatchDiff.synthesizeFromSteps(chatState.activeSteps)
        }
    }
    val changedFilePaths = remember(diffs, overview.modifiedFiles) {
        if (diffs.isNotEmpty()) diffs.map { it.filePath } else overview.modifiedFiles
    }
    val totalAdditions = remember(diffs, overview.totalAdditions) {
        val sum = diffs.sumOf { it.additions.coerceAtLeast(0) }
        if (sum > 0) sum else overview.totalAdditions.coerceAtLeast(0)
    }
    val totalDeletions = remember(diffs, overview.totalDeletions) {
        val sum = diffs.sumOf { it.deletions.coerceAtLeast(0) }
        if (sum > 0) sum else overview.totalDeletions.coerceAtLeast(0)
    }
    val visibleArtifacts = remember(reviewState.artifacts, overview.artifacts) {
        val primary = reviewState.artifacts.filter { it.isUserVisibleArtifact }
        if (primary.isNotEmpty()) primary else overview.artifacts.filter { it.isUserVisibleArtifact }
    }
    val linkedPrs = overview.linkedPullRequests
    val hasAnyContent = changedFilePaths.isNotEmpty() || visibleArtifacts.isNotEmpty() || linkedPrs.isNotEmpty()

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-conversation-overview"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("Conversation Overview", "对话概览"),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.inkReading,
                    modifier = Modifier.padding(start = 6.dp),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = AntigravityDesignTokens.MinTouchTarget,
                            minHeight = AntigravityDesignTokens.MinTouchTarget,
                        )
                        .testTag("btn-close-overview"),
                ) {
                    Text(
                        text = tr("Done", "完成"),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accentPeriwinkle,
                    )
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            if (!hasAnyContent && isRefreshing) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentPeriwinkle,
                        )
                        Text(
                            text = tr("Loading overview…", "正在加载对话概览…"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    }
                }
            } else if (!hasAnyContent) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp)
                        .testTag("overview-empty-state"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = tr("Nothing to review yet", "暂无可概览内容"),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr(
                                "Changed files, artifacts, and linked pull requests from this conversation will appear here.",
                                "当前对话中修改的文件、生成的产物和关联的 Pull Request 会显示在这里。",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Changed Files Card (only when there are real changes)
                    if (changedFilePaths.isNotEmpty()) {
                        AntigravitySurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                SectionHeaderLabel(
                                    title = tr("CHANGED FILES", "变更文件"),
                                    count = changedFilePaths.size,
                                )
                                if (totalAdditions > 0 || totalDeletions > 0) {
                                    DiffCounterBadge(
                                        additions = totalAdditions,
                                        deletions = totalDeletions,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                changedFilePaths.forEach { filePath ->
                                    val matchingDiff = diffs.firstOrNull { it.filePath == filePath }
                                    val displayPath = FilePatchDiff.cleanDisplayFilePath(filePath)
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .clickable {
                                                onDismiss()
                                                onOpenFileDiff(filePath)
                                            },
                                        shape = RoundedCornerShape(11.dp),
                                        color = colors.surfaceElevated,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            AntigravityFileIcon(
                                                path = filePath,
                                                size = 18.dp,
                                            )
                                            Text(
                                                text = displayPath,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 12.5.sp,
                                                ),
                                                color = colors.inkLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (matchingDiff != null && (matchingDiff.additions > 0 || matchingDiff.deletions > 0)) {
                                                DiffCounterBadge(
                                                    additions = matchingDiff.additions,
                                                    deletions = matchingDiff.deletions,
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenDiffReview()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 42.dp)
                                    .testTag("btn-overview-open-diff-review"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accentPeriwinkle,
                                    contentColor = colors.inkOnPrimaryCta,
                                ),
                            ) {
                                Text(
                                    text = tr("View All Changed Files", "查看全部变更文件"),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }

                    // Artifacts Card (only user-visible artifacts; opens RichArtifactViewerSheet)
                    if (visibleArtifacts.isNotEmpty()) {
                        AntigravitySurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            SectionHeaderLabel(
                                title = tr("ARTIFACTS", "产物"),
                                count = visibleArtifacts.size,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                visibleArtifacts.forEach { artifact ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                coordinator.reviewStore.selectArtifact(artifact.artifactPath)
                                                onDismiss()
                                                onOpenArtifact(artifact)
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.surfaceElevated,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            AntigravityFileIcon(
                                                path = artifact.artifactPath,
                                                size = 18.dp,
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = artifact.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = colors.inkReading,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = FontFamily.Monospace,
                                                    ),
                                                    color = colors.inkSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Linked Pull Requests
                    if (linkedPrs.isNotEmpty()) {
                        AntigravitySurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            SectionHeaderLabel(title = tr("PULL REQUESTS", "拉取请求"), count = linkedPrs.size)
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                linkedPrs.forEach { rawPr ->
                                    val pr = orchState.resolvedPullRequest(rawPr)
                                    val state = pr.normalizedState
                                    val dotColor = githubPrStateAccentColor(
                                        normalizedState = state,
                                        statusDone = colors.statusDone,
                                        statusError = colors.statusError,
                                        inkSecondary = colors.inkSecondary,
                                    )
                                    val subtitle = buildList {
                                        if (state != "UNKNOWN") add(state)
                                        if (pr.checksStatus.isNotBlank()) {
                                            add(tr("Checks: ${pr.checksStatus}", "检查：${pr.checksStatus}"))
                                        }
                                    }.joinToString(" · ")
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                coordinator.markPullRequestOpenedExternally(pr)
                                                runCatching { uriHandler.openUri(pr.url) }
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.surfaceElevated,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            StatusDot(
                                                color = dotColor,
                                                size = 8.dp,
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "#${pr.number} ${pr.title}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = colors.inkReading,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (subtitle.isNotBlank()) {
                                                    Text(
                                                        text = subtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.inkSecondary,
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
            }
        }
    }
}

/**
 * Multi-turn `/btw` Read-Only Side Question sheet with "Insert into main conversation".
 */
@Composable
fun SideQuestionSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val orchState by coordinator.orchestrationStore.state.collectAsState()
    val chatState by coordinator.chatState.collectAsState()
    val scope = rememberCoroutineScope()

    val activeCascadeId = chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    LaunchedEffect(activeCascadeId) {
        coordinator.orchestrationStore.openSideQuestion(activeCascadeId)
    }

    var draft by remember { mutableStateOf("") }
    val thread = orchState.sideQuestionThread

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-side-question"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forum,
                        contentDescription = null,
                        tint = colors.accentPeriwinkle,
                    )
                    Text(
                        text = tr("/btw Side Question", "/btw 旁路提问"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(tr("Done", "完成"), color = colors.accentPeriwinkle)
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceObsidian,
            ) {
                Text(
                    text = tr(
                        "Read-only side thread · Keeps main conversation context clean",
                        "只读旁路对话 · 保持主对话上下文整洁",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            val sideScrollState = rememberScrollState()
            val isSideContentOccludedBelow by rememberIsScrollStateContentOccludedBelow(sideScrollState)

            Box(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(sideScrollState)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (thread.messages.isEmpty()) {
                        Text(
                            text = tr(
                                "Ask a quick /btw question to inspect code or clarify edge cases without interrupting the active agent turn.",
                                "快速发起 /btw 旁路提问，在不中断当前智能体执行的情况下查看代码或确认细节。",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    } else {
                        thread.messages.forEach { msg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (msg.isUser) colors.accentPeriwinkle else colors.surfaceCard,
                                    border = if (msg.isUser) null else BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier.widthIn(max = 310.dp),
                                ) {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                        color = if (msg.isUser) colors.inkOnPrimaryCta else colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                AntigravityScrollToBottomOverlay(
                    visible = isSideContentOccludedBelow && thread.messages.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            sideScrollState.animateScrollTo(sideScrollState.maxValue)
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    contentDescription = tr("Scroll to bottom", "滚动到底部"),
                    testTag = "btn-side-question-scroll-to-bottom",
                )
            }

            if (thread.messages.any { !it.isUser }) {
                Button(
                    onClick = {
                        val snippet = coordinator.orchestrationStore.insertSideQuestionIntoMain()
                        if (!snippet.isNullOrBlank()) {
                            coordinator.chatStore.setDraftInputText(snippet)
                        }
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-insert-btw-into-main"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(tr("Insert into main conversation", "插入主对话"), style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceObsidian)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                        if (draft.isEmpty()) {
                            Text(
                                text = tr("Ask a side question...", "输入旁路问题..."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input-side-question"),
                        )
                    }
                }
                Surface(
                    onClick = {
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            draft = ""
                            scope.launch {
                                val client = coordinator.connectionStore.activeClient()
                                coordinator.orchestrationStore.sendSideQuestion(
                                    client = client,
                                    prompt = text,
                                    cascadeId = activeCascadeId,
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("btn-send-side-question"),
                    shape = CircleShape,
                    color = if (draft.isNotBlank()) colors.accentPeriwinkle else colors.surfaceElevated,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = tr("Send side question", "发送旁路问题"),
                            tint = if (draft.isNotBlank()) colors.inkOnPrimaryCta else colors.inkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * `/swarm` Agent Swarm Board Sheet surfacing Specialist Roster, `@member` filter pills, and posts.
 */
@Composable
fun SwarmBoardSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val orchState by coordinator.orchestrationStore.state.collectAsState()
    val board = orchState.swarmBoard
    val memberFilter = orchState.swarmMemberFilter

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-swarm-board"),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeviceHub,
                        contentDescription = null,
                        tint = colors.accentPeriwinkle,
                    )
                    Text(
                        text = board?.title ?: tr("Agent Swarm Board", "智能体协作群看板"),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (board == null) {
                    Text(
                        text = tr("No active Agent Swarm board in this conversation.", "此对话中暂无活跃的智能体协作群看板。"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                    )
                } else {
                    SectionHeaderLabel(title = tr("SWARM ROSTER", "协作群成员"), count = board.members.size)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AntigravityChip(
                            label = tr("All", "全部"),
                            selected = memberFilter == null,
                            onClick = { coordinator.orchestrationStore.setSwarmMemberFilter(null) },
                        )
                        board.members.forEach { member ->
                            val isSelected = memberFilter == member.name
                            AntigravityChip(
                                label = "@${member.name} · ${member.role}",
                                selected = isSelected,
                                leadingDotColor = colors.statusColorFor(member.status),
                                onClick = {
                                    coordinator.orchestrationStore.setSwarmMemberFilter(
                                        if (isSelected) null else member.name,
                                    )
                                },
                                modifier = Modifier.testTag("swarm-member-${member.name}"),
                            )
                        }
                    }

                    val filteredPosts = board.posts.filter { post ->
                        memberFilter == null ||
                            post.author.equals(memberFilter, ignoreCase = true) ||
                            post.body.contains("@$memberFilter", ignoreCase = true)
                    }

                    SectionHeaderLabel(title = tr("DISCUSSION BOARD", "讨论区"), count = filteredPosts.size)
                    if (filteredPosts.isEmpty()) {
                        Text(
                            text = tr("No swarm posts matching @$memberFilter.", "没有匹配 @$memberFilter 的讨论记录。"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    } else {
                        filteredPosts.forEach { post ->
                            AntigravitySurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "@${post.author} · #${post.channel}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = colors.accentPeriwinkle,
                                    )
                                    Text(
                                        text = post.timestampLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = post.body,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    color = colors.inkReading,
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
 * Gemini Live Voice Mode Sheet with voice selector, mute/unmute, live turn entry, and
 * End Call -> persisted `VoiceCallTranscriptSummary`.
 */
@Composable
fun VoiceModeSheet(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val appLanguage = LocalAppLanguage.current
    val orchState by coordinator.orchestrationStore.state.collectAsState()
    val voiceState = orchState.voiceState
    val voiceController = rememberVoiceDictationController()

    LaunchedEffect(Unit) {
        if (!voiceState.isActive) {
            coordinator.orchestrationStore.startVoiceMode()
        }
    }

    var turnDraft by remember { mutableStateOf("") }
    val voices = listOf("Kore", "Aoede", "Puck", "Charon", "Fenrir")

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("sheet-voice-mode"),
        color = colors.canvasObsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("Gemini Live Voice Mode", "Gemini Live 语音模式"),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.inkReading,
                )
                TextButton(
                    onClick = {
                        voiceController.stopRecording()
                        coordinator.orchestrationStore.endVoiceMode()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("btn-end-voice-mode"),
                ) {
                    Text(tr("End Call", "结束通话"), color = colors.statusError, fontWeight = FontWeight.SemiBold)
                }
            }

            AntigravitySurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    voiceController.isRecording -> colors.accentPeriwinkle.copy(alpha = 0.28f)
                                    voiceState.isMuted -> colors.statusError.copy(alpha = 0.16f)
                                    else -> colors.accentPeriwinkle.copy(alpha = 0.2f)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (voiceState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.GraphicEq,
                            contentDescription = voiceState.statusLabel,
                            tint = if (voiceState.isMuted) colors.statusError else colors.accentPeriwinkle,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Text(
                        text = when {
                            voiceController.isRecording -> tr("Listening...", "正在聆听...")
                            voiceController.isStarting -> tr("Starting microphone...", "正在启动麦克风...")
                            else -> voiceState.statusLabel
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkReading,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        voices.forEach { voice ->
                            AntigravityChip(
                                label = voice,
                                selected = voiceState.selectedVoice == voice,
                                onClick = { coordinator.orchestrationStore.setVoiceOption(voice) },
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (orchState.voiceTranscriptTurns.isEmpty()) {
                    Text(
                        text = tr(
                            "Speak or type a live turn below. Ending the call saves a collapsible Call Summary card to the conversation.",
                            "在下方说话或输入实时对话。结束通话后会在对话中保存一张可折叠的通话摘要卡片。",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                    )
                } else {
                    orchState.voiceTranscriptTurns.forEach { turn ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (turn.isUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (turn.isUser) colors.accentPeriwinkle else colors.surfaceCard,
                            ) {
                                Text(
                                    text = turn.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (turn.isUser) colors.inkOnPrimaryCta else colors.inkReading,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
            }

            voiceController.errorMessage?.let { voiceErr ->
                Text(
                    text = voiceErr,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusWaiting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { voiceController.clearError() }
                        .testTag("voice-mode-error"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                        if (turnDraft.isEmpty()) {
                            Text(
                                text = tr("Or type a live voice turn...", "或输入实时语音消息..."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = turnDraft,
                            onValueChange = { updated ->
                                voiceController.handleUserDraftChanged(updated)
                                turnDraft = updated
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.inkReading),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Button(
                    onClick = {
                        voiceController.stopRecording()
                        val t = turnDraft.trim()
                        if (t.isNotEmpty()) {
                            turnDraft = ""
                            coordinator.orchestrationStore.appendVoiceTurn(isUser = true, text = t)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                ) {
                    Text(tr("Send", "发送"))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        coordinator.orchestrationStore.toggleVoiceMute()
                        if (!voiceState.isMuted) {
                            voiceController.stopRecording()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.surfaceElevated,
                        contentColor = colors.inkReading,
                    ),
                ) {
                    Icon(
                        imageVector = if (voiceState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (voiceState.isMuted) tr("Unmute", "取消静音") else tr("Mute", "静音"))
                }
                Button(
                    onClick = {
                        if (!voiceController.isRecording && !voiceController.isStarting && voiceState.isMuted) {
                            coordinator.orchestrationStore.toggleVoiceMute()
                        }
                        val contextHint = buildList {
                            turnDraft.trim().takeIf { it.isNotEmpty() }?.let(::add)
                            orchState.voiceTranscriptTurns
                                .takeLast(3)
                                .map { it.text.trim() }
                                .filter { it.isNotEmpty() }
                                .forEach(::add)
                        }.joinToString(" ").ifBlank { null }
                        voiceController.toggleRecording(
                            existingDraft = turnDraft,
                            appLanguage = appLanguage,
                            contextTextHint = contextHint,
                        ) { updated ->
                            turnDraft = updated
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-voice-mode-speak"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (voiceController.isRecording) colors.statusError else colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                ) {
                    Icon(
                        imageVector = if (voiceController.isRecording || voiceController.isStarting) {
                            Icons.Rounded.Stop
                        } else {
                            Icons.Rounded.GraphicEq
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        when {
                            voiceController.isRecording -> tr("Stop Mic", "停止收音")
                            voiceController.isStarting -> tr("Starting...", "启动中...")
                            else -> tr("Speak", "说话")
                        },
                    )
                }
            }
        }
    }
}
