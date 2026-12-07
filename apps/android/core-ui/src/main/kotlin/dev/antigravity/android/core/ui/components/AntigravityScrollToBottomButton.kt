package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr

/**
 * Pure geometry helpers determining whether scrollable content extends below the unobscured
 * bottom edge of its viewport (for example, occluded beneath a bottom composer / input box).
 */
object AntigravityScrollOcclusionMetrics {
    /**
     * Default distance (in dp) past the bottom edge before surfacing the scroll-to-bottom button.
     * Matches iOS [AntigravityScrollOcclusionMetrics.defaultOcclusionThreshold] (`16pt`).
     */
    val DefaultOcclusionThreshold: Dp = 16.dp

    /**
     * Remaining distance (in px) from the unobscured bottom of a [LazyListLayoutInfo] viewport
     * to the bottom edge of the last visible item (positive when occluded below).
     * Returns [Int.MAX_VALUE] when items remain completely off-screen below the last visible item.
     */
    fun lazyListDistanceFromBottomPx(layoutInfo: LazyListLayoutInfo): Int {
        val totalItemsCount = layoutInfo.totalItemsCount
        if (totalItemsCount <= 0) return 0
        val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return 0
        if (lastVisible.index < totalItemsCount - 1) return Int.MAX_VALUE
        val contentViewportEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
        val lastItemBottom = lastVisible.offset + lastVisible.size
        return (lastItemBottom - contentViewportEnd).coerceAtLeast(0)
    }

    /**
     * Pure numeric predicate checking whether a lazy list has content occluded below the bottom
     * edge (covered by an input box / composer).
     */
    fun isLazyListContentOccludedBelow(
        totalItemsCount: Int,
        lastVisibleItemIndex: Int,
        lastVisibleItemBottomPx: Int,
        viewportEndOffsetPx: Int,
        afterContentPaddingPx: Int,
        thresholdPx: Int,
    ): Boolean {
        if (totalItemsCount <= 0 || lastVisibleItemIndex < 0) return false
        if (lastVisibleItemIndex < totalItemsCount - 1) return true
        val contentViewportEnd = viewportEndOffsetPx - afterContentPaddingPx
        val occludedPx = lastVisibleItemBottomPx - contentViewportEnd
        return occludedPx > thresholdPx
    }

    /**
     * Checks whether a [LazyListLayoutInfo] currently has content extending beyond the unobscured
     * bottom viewport edge by more than [thresholdPx].
     */
    fun isLazyListContentOccludedBelow(
        layoutInfo: LazyListLayoutInfo,
        thresholdPx: Int,
    ): Boolean {
        val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return false
        return isLazyListContentOccludedBelow(
            totalItemsCount = layoutInfo.totalItemsCount,
            lastVisibleItemIndex = lastVisible.index,
            lastVisibleItemBottomPx = lastVisible.offset + lastVisible.size,
            viewportEndOffsetPx = layoutInfo.viewportEndOffset,
            afterContentPaddingPx = layoutInfo.afterContentPadding,
            thresholdPx = thresholdPx,
        )
    }

    /**
     * Pure numeric predicate checking whether a [ScrollState] (`verticalScroll`) has content
     * occluded below the bottom edge by more than [thresholdPx].
     */
    fun isScrollStateContentOccludedBelow(
        scrollValuePx: Int,
        maxValuePx: Int,
        thresholdPx: Int,
    ): Boolean {
        if (maxValuePx <= 0 || maxValuePx == Int.MAX_VALUE) return false
        val distanceFromBottomPx = (maxValuePx - scrollValuePx).coerceAtLeast(0)
        return distanceFromBottomPx > thresholdPx
    }
}

/**
 * Smoothly scrolls a [LazyListState] all the way to the exact bottom edge of its final item,
 * including when the last item itself is taller than the viewport or variable-height items
 * materialize/expand mid-scroll.
 */
suspend fun LazyListState.animateScrollToBottom() {
    for (pass in 0 until 6) {
        val total = layoutInfo.totalItemsCount
        if (total <= 0) return
        val lastIndex = total - 1
        val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
        if (lastVisible == null || lastVisible.index < lastIndex) {
            val itemGap = if (lastVisible == null) Int.MAX_VALUE else lastIndex - lastVisible.index
            if (pass > 0 || itemGap > 8) {
                // Instant jump across long variable-height history avoids estimated-height
                // smooth-scroll drift/bounce and immediately materializes the tail.
                scrollToItem(index = lastIndex)
            } else {
                animateScrollToItem(index = lastIndex)
            }
            withFrameNanos { }
        }
        val remainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(layoutInfo)
        if (remainingPx == Int.MAX_VALUE) {
            // Another item materialized or was appended; retry the next bounded pass.
            withFrameNanos { }
            continue
        }
        if (remainingPx > 1) {
            if (pass == 0) {
                animateScrollBy(remainingPx.toFloat())
            } else {
                scrollBy(remainingPx.toFloat())
            }
            withFrameNanos { }
            val afterPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(layoutInfo)
            if (afterPx <= 1) return
        } else {
            return
        }
    }
}

/**
 * Remembers a [derivedStateOf]-backed boolean indicating whether [listState] has content occluded
 * below the bottom viewport edge (covered by a bottom composer / input box).
 * Only triggers recomposition when the boolean flips.
 */
@Composable
fun rememberIsLazyListContentOccludedBelow(
    listState: LazyListState,
    threshold: Dp = AntigravityScrollOcclusionMetrics.DefaultOcclusionThreshold,
): State<Boolean> {
    val thresholdPx = with(LocalDensity.current) { threshold.roundToPx() }
    return remember(listState, thresholdPx) {
        derivedStateOf {
            AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                layoutInfo = listState.layoutInfo,
                thresholdPx = thresholdPx,
            )
        }
    }
}

/**
 * Remembers a [derivedStateOf]-backed boolean indicating whether [scrollState] has content
 * occluded below the bottom viewport edge (covered by a bottom composer / input box).
 */
@Composable
fun rememberIsScrollStateContentOccludedBelow(
    scrollState: ScrollState,
    threshold: Dp = AntigravityScrollOcclusionMetrics.DefaultOcclusionThreshold,
): State<Boolean> {
    val thresholdPx = with(LocalDensity.current) { threshold.roundToPx() }
    return remember(scrollState, thresholdPx) {
        derivedStateOf {
            AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = scrollState.value,
                maxValuePx = scrollState.maxValue,
                thresholdPx = thresholdPx,
            )
        }
    }
}

/**
 * Reusable Codex-inspired circular floating scroll-to-bottom button (`↓`).
 * Uses translucent frosted Material 3 surface elevation with a crisp hairline rim matching
 * iOS [AntigravityScrollToBottomButton].
 */
@Composable
fun AntigravityScrollToBottomButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = tr("Scroll to bottom", "滚动到底部"),
    icon: ImageVector = Icons.Rounded.ArrowDownward,
    diameter: Dp = 40.dp,
) {
    val colors = LocalAntigravityColors.current
    val containerColor = if (colors.isDark) {
        colors.surfacePopover.copy(alpha = 0.92f)
    } else {
        colors.surfaceCard.copy(alpha = 0.95f)
    }
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }

    Surface(
        onClick = onClick,
        modifier = modifier.size(diameter),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (colors.isDark) 8.dp else 6.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = colors.inkReading,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Reusable animated overlay wrapper positioning [AntigravityScrollToBottomButton] horizontally
 * centered above a bottom composer / input box whenever [visible] is `true`.
 */
@Composable
fun AntigravityScrollToBottomOverlay(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 12.dp,
    animated: Boolean = true,
    contentDescription: String = tr("Scroll to bottom", "滚动到底部"),
    testTag: String = "btn-scroll-to-bottom",
) {
    if (animated) {
        AnimatedVisibility(
            visible = visible,
            modifier = modifier.padding(bottom = bottomPadding),
            enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
                scaleIn(initialScale = 0.84f, animationSpec = tween(durationMillis = 200)) +
                slideInVertically(animationSpec = tween(durationMillis = 200)) { it / 3 },
            exit = fadeOut(animationSpec = tween(durationMillis = 150)) +
                scaleOut(targetScale = 0.84f, animationSpec = tween(durationMillis = 160)) +
                slideOutVertically(animationSpec = tween(durationMillis = 160)) { it / 3 },
        ) {
            AntigravityScrollToBottomButton(
                onClick = onClick,
                contentDescription = contentDescription,
                modifier = Modifier.testTag(testTag),
            )
        }
    } else if (visible) {
        Box(modifier = modifier.padding(bottom = bottomPadding)) {
            AntigravityScrollToBottomButton(
                onClick = onClick,
                contentDescription = contentDescription,
                modifier = Modifier.testTag(testTag),
            )
        }
    }
}
