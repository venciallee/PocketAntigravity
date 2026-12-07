package dev.antigravity.android.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.MarkdownContentView
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.PlanInlineComment
import dev.antigravity.shared.model.PlanProposedFileChange
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * UE11_PLAN_REVIEW: Native Material 3 Implementation Plan Review screen featuring Amber paused
 * review banner, MODIFY/NEW proposed file change badges, highlighted review spans, pending inline
 * comment cards, Material 3 floating text-selection action pill (`Comment` / `Copy`), and docked
 * `Proceed` + `Send N comments` decision bar.
 */
@Composable
fun ImplementationPlanReviewScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    onProceed: () -> Unit = onBack,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val chatState by coordinator.chatState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val embedResolver = LocalEmbedResourceResolver.current
    val scope = rememberCoroutineScope()

    val isVerify = coordinator.isVerificationMode
    val activeCascadeId = chatState.activeCascadeId.ifBlank { if (isVerify) "cas-flaky-settlement" else "" }
    val planChanges = reviewState.planChanges
    val planComments = reviewState.planComments
    val pendingCount = planComments.count { !it.statusLabel.equals("Sent", ignoreCase = true) }
        .let { if (it == 0 && planComments.isNotEmpty()) planComments.size else it }

    val visibleArtifacts = remember(reviewState.artifacts) {
        reviewState.artifacts.filter { it.isUserVisibleArtifact }
    }
    val livePlanArtifact = remember(visibleArtifacts, reviewState.selectedArtifactPath, isVerify) {
        if (isVerify) {
            null
        } else {
            visibleArtifacts.firstOrNull {
                it.artifactPath == reviewState.selectedArtifactPath && it.kind == ArtifactKind.IMPLEMENTATION_PLAN
            } ?: visibleArtifacts.firstOrNull {
                it.kind == ArtifactKind.IMPLEMENTATION_PLAN
            } ?: visibleArtifacts.firstOrNull {
                it.artifactPath == reviewState.selectedArtifactPath
            }
        }
    }
    val hasWaitingStep = remember(chatState.activeSteps) {
        chatState.activeSteps.any { it.status == CortexStepStatus.WAITING }
    }
    val isAwaitingReview = isVerify || (livePlanArtifact != null && (livePlanArtifact.requestFeedback || hasWaitingStep))
    val activeSummaryTitle = remember(syncState.summaries, activeCascadeId) {
        syncState.summaries.firstOrNull { it.cascadeId == activeCascadeId }?.title?.trim().orEmpty()
    }

    var showCommentComposer by remember { mutableStateOf(false) }
    var newCommentText by remember { mutableStateOf("") }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var isLoadingPlan by remember(activeCascadeId) { mutableStateOf(false) }
    var resolvedLiveContent by remember(livePlanArtifact?.artifactPath) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeCascadeId) {
        if (!isVerify && activeCascadeId.isNotBlank()) {
            isLoadingPlan = true
            try {
                val client = coordinator.connectionStore.activeClient()
                coordinator.reviewStore.refreshArtifacts(
                    client = client,
                    cascadeId = activeCascadeId,
                    fallbackSteps = chatState.activeSteps,
                )
            } finally {
                isLoadingPlan = false
            }
        }
    }

    LaunchedEffect(livePlanArtifact?.artifactPath, livePlanArtifact?.content, embedResolver) {
        val target = livePlanArtifact ?: return@LaunchedEffect
        if (isVerify || target.content.isNotBlank() || embedResolver == null) return@LaunchedEffect
        isLoadingPlan = true
        try {
            resolvedLiveContent = embedResolver(target.artifactPath)?.textContent
        } finally {
            isLoadingPlan = false
        }
    }

    val headerSubtitle = when {
        isVerify -> "Fix flaky TestSettlementBatch · v${reviewState.selectedArtifact?.version ?: 2}"
        livePlanArtifact != null -> "${livePlanArtifact.title} · v${livePlanArtifact.version}"
        else -> activeSummaryTitle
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
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AntigravityBackButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("btn-back-from-plan"),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = tr("Implementation Plan", "实施计划"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (headerSubtitle.isNotBlank()) {
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isVerify || livePlanArtifact != null) {
                    // Comment Counter Pill `[💬 N]`
                    Surface(
                        onClick = { showCommentComposer = !showCommentComposer },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .defaultMinSize(minWidth = 54.dp, minHeight = 36.dp)
                            .testTag("plan-comments-badge"),
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfacePill,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = tr("Comments", "评论"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = planComments.size.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (isVerify || isAwaitingReview || planComments.isNotEmpty()) {
                val lang = LocalAppLanguage.current
                val canSendComments = pendingCount > 0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.canvasObsidian)
                        .navigationBarsPadding(),
                ) {
                    HorizontalDivider(color = colors.subtleDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (isAwaitingReview) {
                            FilledTonalButton(
                                onClick = {
                                    coordinator.reviewStore.proceedPlan()
                                    onProceed()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                                    .testTag("btn-plan-proceed"),
                                shape = RoundedCornerShape(100.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.surfaceElevated,
                                    contentColor = colors.inkReading,
                                ),
                            ) {
                                Text(
                                    text = tr("Proceed", "继续执行"),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }

                        Button(
                            onClick = {
                                if (!canSendComments) return@Button
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    coordinator.notifyUserTaskDispatched()
                                    val client = coordinator.connectionStore.activeClient()
                                    coordinator.reviewStore.sendPlanComments(
                                        client = client,
                                        cascadeId = activeCascadeId,
                                    )
                                }
                                statusNotice = lang.t(
                                    "Sent $pendingCount review comments to agent",
                                    "已向代理发送 $pendingCount 条评审意见",
                                )
                            },
                            enabled = canSendComments,
                            modifier = Modifier
                                .weight(1.25f)
                                .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                                .testTag("btn-plan-send-comments"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.inkOnPrimaryCta,
                            ),
                        ) {
                            Text(
                                text = tr("Send $pendingCount comments", "发送 $pendingCount 条评论"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val bodyLang = LocalAppLanguage.current
        if (!isVerify) {
            if (livePlanArtifact == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 28.dp)
                        .testTag("plan-empty-state"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoadingPlan) {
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
                                text = tr("Loading implementation plan…", "正在加载实施计划…"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary,
                            )
                        }
                    } else {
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
                                text = tr("No implementation plan yet", "当前对话暂无实施计划"),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                            Text(
                                text = tr(
                                    "When the agent writes an implementation plan for this conversation, it will appear here.",
                                    "当代理为此对话生成实施计划时，将显示在这里。",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                val effectiveMarkdown = livePlanArtifact.content.ifBlank { resolvedLiveContent.orEmpty() }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    if (isAwaitingReview) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("plan-paused-banner"),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceCard,
                            border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.32f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceAmberTint)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StatusDot(color = colors.statusWaiting, size = 8.dp)
                                Text(
                                    text = tr(
                                        "Agent is paused until you review. Tap or select any text to comment.",
                                        "代理已暂停等待你审阅。点击或选中任意文本即可添加评论。",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.statusWaiting,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    Text(
                        text = livePlanArtifact.title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 22.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                    )

                    if (effectiveMarkdown.isBlank() && isLoadingPlan) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                            Text(
                                text = tr("Loading plan content…", "正在加载计划内容…"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary,
                            )
                        }
                    } else if (effectiveMarkdown.isBlank()) {
                        Text(
                            text = tr("Plan content is unavailable on this host.", "当前主机暂无法加载此计划内容。"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                        )
                    } else {
                        MarkdownContentView(markdown = effectiveMarkdown)
                    }

                    if (planComments.isNotEmpty()) {
                        Text(
                            text = tr("Review Comments (${planComments.size})", "审阅评论（${planComments.size}）"),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.inkReading,
                        )
                        planComments.forEach { comment ->
                            PendingInlineCommentCard(comment = comment)
                        }
                    }

                    if (showCommentComposer) {
                        AntigravitySurfaceCard(
                            modifier = Modifier.fillMaxWidth(),
                            borderColor = colors.accentPeriwinkle.copy(alpha = 0.55f),
                            contentPadding = PaddingValues(12.dp),
                        ) {
                            Text(
                                text = tr(
                                    "New comment on ${FilePatchDiff.cleanDisplayFilePath(livePlanArtifact.artifactPath)}",
                                    "针对 ${FilePatchDiff.cleanDisplayFilePath(livePlanArtifact.artifactPath)} 的新评论",
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentPeriwinkle,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (newCommentText.isEmpty()) {
                                    Text(
                                        text = tr("Write your review feedback...", "输入你的审阅意见…"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkMuted,
                                    )
                                }
                                BasicTextField(
                                    value = newCommentText,
                                    onValueChange = { newCommentText = it },
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        color = colors.inkReading,
                                    ),
                                    cursorBrush = SolidColor(colors.accentPeriwinkle),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("plan-new-comment-input"),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    onClick = {
                                        val text = newCommentText.trim()
                                        if (text.isNotEmpty()) {
                                            coordinator.reviewStore.addPlanComment(
                                                targetFilePath = livePlanArtifact.artifactPath,
                                                quotedSpan = livePlanArtifact.title,
                                                body = text,
                                            )
                                            newCommentText = ""
                                            showCommentComposer = false
                                        }
                                    },
                                    shape = RoundedCornerShape(100.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.accentPeriwinkle,
                                        contentColor = colors.inkOnPrimaryCta,
                                    ),
                                ) {
                                    Text(tr("Add comment", "添加评论"))
                                }
                            }
                        }
                    }

                    if (statusNotice != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.statusDone.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.statusDone.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = statusNotice.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.statusDone,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            // 1. Amber Paused Review Banner
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plan-paused-banner"),
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.32f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceAmberTint)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusDot(color = colors.statusWaiting, size = 8.dp)
                    Text(
                        text = tr(
                            "Agent is paused until you review. Tap or select any text to comment.",
                            "代理已暂停等待你审阅。点击或选中任意文本即可添加评论。",
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.statusWaiting,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 2. Plan Heading & Problem Summary
            Text(
                text = "Isolate the fake clock in settlement tests",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
            )

            Text(
                text = buildAnnotatedString {
                    append("TestSettlementBatch fails in ~3% of CI runs. Parallel subtests share one fake clock, so ")
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            color = colors.inkInlineCode,
                            background = colors.surfaceInlineCode,
                        ),
                    ) {
                        append(" Advance() ")
                    }
                    append(" in one subtest moves time for the others.")
                },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                ),
                color = colors.inkLabel,
            )

            // 3. Proposed Changes Section
            Text(
                text = tr("Proposed changes", "拟定改动"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
            )

            val firstChange = planChanges.getOrNull(0)
            val secondChange = planChanges.getOrNull(1)
            val thirdChange = planChanges.getOrNull(2)
            val primaryComment = planComments.firstOrNull()

            // Change 1: MODIFY settlement/batch.go + highlighted span + WL You Pending Card
            if (firstChange != null) {
                PlanChangeRowView(
                    change = firstChange,
                    highlightTint = colors.statusWaiting,
                )
            }
            if (primaryComment != null) {
                PendingInlineCommentCard(
                    comment = primaryComment,
                    modifier = Modifier.testTag("plan-pending-comment-card"),
                )
            }

            // Floating Material 3 Selection Action Pill (`Comment` | `Copy`)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.pillActiveBackground,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.height(42.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clickable { showCommentComposer = true }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("selection-callout-comment"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = tr("Add comment", "添加评论"),
                                tint = colors.pillActiveForeground,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = tr("Comment", "评论"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = colors.pillActiveForeground,
                            )
                        }
                        VerticalDivider(
                            modifier = Modifier.height(22.dp),
                            color = colors.pillActiveForeground.copy(alpha = 0.2f),
                        )
                        Box(
                            modifier = Modifier
                                .clickable {
                                    statusNotice = bodyLang.t("Copied selected plan snippet", "已复制选中的计划片段")
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Copy", "复制"),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.pillActiveForeground,
                            )
                        }
                    }
                }
            }

            // Change 2: MODIFY settlement/settlement_test.go + blue selection highlight
            if (secondChange != null) {
                PlanChangeRowView(
                    change = secondChange,
                    highlightTint = colors.accentPeriwinkle,
                )
            }

            // Inline Comment Composer (toggled when user taps Comment or badge)
            if (showCommentComposer) {
                AntigravitySurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = colors.accentPeriwinkle.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Text(
                        text = tr(
                            "New comment on settlement/settlement_test.go",
                            "针对 settlement/settlement_test.go 的新评论",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentPeriwinkle,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (newCommentText.isEmpty()) {
                            Text(
                                text = tr("Write your review feedback...", "输入你的审阅意见…"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = newCommentText,
                            onValueChange = { newCommentText = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("plan-new-comment-input"),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                val text = newCommentText.trim()
                                if (text.isNotEmpty()) {
                                    coordinator.reviewStore.addPlanComment(
                                        targetFilePath = "settlement/settlement_test.go",
                                        quotedSpan = "remove the package-level clk variable",
                                        body = text,
                                    )
                                    newCommentText = ""
                                    showCommentComposer = false
                                }
                            },
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.inkOnPrimaryCta,
                            ),
                        ) {
                            Text(tr("Add comment", "添加评论"))
                        }
                    }
                }
            }

            // Change 3: NEW testutil/clock.go
            if (thirdChange != null) {
                PlanChangeRowView(
                    change = thirdChange,
                    highlightTint = colors.statusDone,
                )
            }

            // 4. Verification Section
            Text(
                text = tr("Verification", "验证步骤"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.inkReading,
                modifier = Modifier.padding(top = 2.dp),
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Text(
                    text = "go test -race -count=100 ./internal/settlement/...",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = colors.inkInlineCode,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            if (statusNotice != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.statusDone.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colors.statusDone.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = statusNotice.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.statusDone,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanChangeRowView(
    change: PlanProposedFileChange,
    highlightTint: Color,
) {
    val colors = LocalAntigravityColors.current
    val isNew = change.changeKind.equals("NEW", ignoreCase = true)
    val badgeColor = if (isNew) colors.statusDone else colors.statusWaiting

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = badgeColor.copy(alpha = 0.16f),
            ) {
                Text(
                    text = change.changeKind.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                    ),
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            Text(
                text = change.filePath,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkReading,
            )
        }

        val span = change.highlightedSpan
        val annotated = buildAnnotatedString {
            val full = change.summaryText
            val idx = if (!span.isNullOrBlank()) full.indexOf(span) else -1
            if (idx >= 0 && span != null) {
                append(full.substring(0, idx))
                withStyle(
                    SpanStyle(
                        color = colors.inkReading,
                        background = highlightTint.copy(alpha = 0.22f),
                        textDecoration = if (highlightTint == colors.statusWaiting) TextDecoration.Underline else TextDecoration.None,
                    ),
                ) {
                    append(span)
                }
                append(full.substring(idx + span.length))
            } else {
                append(full)
            }
        }

        Text(
            text = annotated,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
            ),
            color = colors.inkLabel,
        )
    }
}

@Composable
private fun PendingInlineCommentCard(
    comment: PlanInlineComment,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    AntigravitySurfaceCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = colors.surfaceCard,
        borderColor = colors.cardBorder,
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(13.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = comment.authorInitials,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                    ),
                    color = colors.inkReading,
                )
            }
            Text(
                text = comment.authorName,
                style = MaterialTheme.typography.titleSmall,
                color = colors.inkReading,
            )
            Text(
                text = comment.statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (comment.statusLabel.equals("Sent", ignoreCase = true)) {
                    colors.statusDone
                } else {
                    colors.inkMuted
                },
            )
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = comment.body,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
            color = colors.inkLabel,
        )
    }
}
