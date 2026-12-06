package dev.antigravity.android.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.DiffLoadFailure

// Loading, refresh and failure states shared by `TurnDiffReviewScreen` and `SingleFileDiffSheet`,
// so a slow or failed load never reads as "no changes". iOS parity: `DiffLoadStateViews.swift`.

private val SkeletonWidthFractions = floatArrayOf(0.62f, 0.38f, 0.74f, 0.55f, 0.81f, 0.46f, 0.69f, 0.33f, 0.77f, 0.58f, 0.5f, 0.72f)

/** Placeholder code rows shown while a diff is loading; keeps the final layout so nothing jumps. */
@Composable
internal fun DiffSkeletonRows(
    rowCount: Int,
    modifier: Modifier = Modifier,
    seed: Int = 0,
) {
    val colors = LocalAntigravityColors.current
    Column(modifier = modifier.clearAndSetSemantics { }) {
        repeat(rowCount) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(23.dp)
                    .padding(start = 18.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(9.dp)
                        .background(colors.surfaceSubtleBox, RoundedCornerShape(4.5.dp)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(SkeletonWidthFractions[(idx + seed) % SkeletonWidthFractions.size])
                        .height(9.dp)
                        .background(colors.surfaceSubtleBox, RoundedCornerShape(4.5.dp)),
                )
            }
        }
    }
}

/** Skeleton filling the content area, announced as [label] to accessibility services. */
@Composable
internal fun DiffLoadingSkeleton(
    label: String,
    modifier: Modifier = Modifier,
    rowCount: Int = 18,
) {
    Box(
        modifier = modifier.semantics { contentDescription = label },
        contentAlignment = Alignment.TopStart,
    ) {
        DiffSkeletonRows(rowCount = rowCount, modifier = Modifier.padding(top = 10.dp))
    }
}

/** Slim "still syncing" strip shown while fresher changes load behind content that is already visible. */
@Composable
internal fun DiffSyncStrip(modifier: Modifier = Modifier) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("diff-sync-strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CircularProgressIndicator(
            color = colors.inkSecondary,
            strokeWidth = 1.5.dp,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = tr("Syncing latest changes from host…", "正在从主机同步最新变更…"),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun defaultFailureTitle(failure: DiffLoadFailure): String = when (failure.kind) {
    DiffLoadFailure.Kind.AUTH -> tr("The host rejected access", "主机拒绝了访问")
    DiffLoadFailure.Kind.UNSUPPORTED -> tr("This host can't load changes", "此主机不支持加载变更")
    DiffLoadFailure.Kind.OTHER -> tr("Couldn't load changes", "变更加载失败")
}

@Composable
private fun failureMessage(failure: DiffLoadFailure): String = when (failure.kind) {
    DiffLoadFailure.Kind.AUTH -> tr("Sign in again on the host, then retry.", "请在主机端重新登录后再重试。")
    DiffLoadFailure.Kind.UNSUPPORTED, DiffLoadFailure.Kind.OTHER -> failure.detail
}

/** Full-area failure state with the reason and a retry, used when there is nothing else to show. */
@Composable
internal fun DiffLoadFailureView(
    failure: DiffLoadFailure,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    val colors = LocalAntigravityColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("diff-load-failed"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(colors.statusError.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = colors.statusError,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = title ?: defaultFailureTitle(failure),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.inkReading,
                textAlign = TextAlign.Center,
            )
            Text(
                text = failureMessage(failure),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (failure.kind == DiffLoadFailure.Kind.AUTH) {
                Text(
                    text = failure.detail,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (failure.kind != DiffLoadFailure.Kind.UNSUPPORTED) {
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                    ),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-diff-retry"),
                ) {
                    Text(
                        text = tr("Retry", "重试"),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }
}

/** Banner shown above content that is still visible after a refresh failed (e.g. step fallback). */
@Composable
internal fun DiffRefreshFailedBanner(
    failure: DiffLoadFailure,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val text = when (failure.kind) {
        DiffLoadFailure.Kind.AUTH ->
            tr("Host rejected access · these may not be the latest changes", "主机拒绝了访问，当前显示的可能不是最新变更")
        DiffLoadFailure.Kind.UNSUPPORTED ->
            tr("Full diff unavailable · showing edits recorded in this conversation", "主机不支持完整对比，以下是对话中记录的编辑")
        DiffLoadFailure.Kind.OTHER ->
            tr("Couldn't refresh · these may not be the latest changes", "未能刷新，当前显示的可能不是最新变更")
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
            .testTag("diff-refresh-failed-banner"),
        shape = RoundedCornerShape(12.dp),
        color = colors.statusWaiting.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.statusWaiting,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = colors.inkLabel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp),
            )
            if (failure.kind != DiffLoadFailure.Kind.UNSUPPORTED) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-diff-banner-retry"),
                ) {
                    Text(
                        text = tr("Retry", "重试"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accentPeriwinkle,
                    )
                }
            }
        }
    }
}

/**
 * Separator between hunks: "N unchanged lines" when the ranges parse, the raw `@@` header otherwise,
 * and nothing when no lines are hidden.
 */
@Composable
internal fun DiffHunkGapRow(header: String, hiddenLineCount: Int?) {
    val colors = LocalAntigravityColors.current
    if (hiddenLineCount != null) {
        if (hiddenLineCount <= 0) return
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceObsidian)
                .padding(start = 12.dp, top = 7.dp, bottom = 7.dp)
                .testTag("diff-hunk-gap"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = if (hiddenLineCount == 1) {
                    tr("1 unchanged line", "1 行未改动")
                } else {
                    tr("$hiddenLineCount unchanged lines", "$hiddenLineCount 行未改动")
                },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = colors.inkSecondary,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceObsidian)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp),
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}
