package dev.antigravity.android.core.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AndroidDesignLanguage
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.tr
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure geometry and motion helpers for [AntigravityPullToRefreshIndicator],
 * mirroring iOS `AntigravityPullToRefreshMetrics`.
 */
object AntigravityPullToRefreshMetrics {
    const val MaxDistanceFraction: Float = 1.35f

    fun indicatorAlpha(distanceFraction: Float, isRefreshing: Boolean): Float {
        if (isRefreshing) return 1f
        return ((distanceFraction - 0.08f) / 0.34f).coerceIn(0f, 1f)
    }

    fun indicatorScale(
        distanceFraction: Float,
        isRefreshing: Boolean,
        isExpressive: Boolean,
    ): Float {
        if (isRefreshing) return 1f
        val clamped = distanceFraction.coerceIn(0f, MaxDistanceFraction)
        return if (clamped < 1f) {
            0.72f + 0.28f * clamped
        } else {
            val overPull = ((clamped - 1f) / 0.35f).coerceIn(0f, 1f)
            val peakBoost = if (isExpressive) 0.09f else 0.04f
            1f + peakBoost * overPull
        }
    }

    fun pullArcSweepDegrees(distanceFraction: Float): Float {
        val clamped = distanceFraction.coerceIn(0f, 1f)
        return 36f + 244f * clamped
    }

    fun pullStartAngleDegrees(distanceFraction: Float): Float {
        val clamped = distanceFraction.coerceIn(0f, MaxDistanceFraction)
        return -90f + clamped * 210f
    }
}

/**
 * Version-adaptive Android pull-to-refresh indicator aligned with the OS design language:
 * - **Android 16+ (API 36+ · Material 3 Expressive)**: Expressive spring physics with subtle
 *   threshold bounce, soft squircle-to-circle container morphing, tinted tonal container, and
 *   dynamic breathing-sweep rotating arc.
 * - **Android 12–15 (API 31–35 · Material 3 / Material You)**: Circular M3 tonal surface
 *   (`surfaceContainerHigh`), crisp hairline border, standard spring settling, and smooth arc.
 * - **Android 10–11 (API 29–30 · Material 2 Fallback)**: Elevated circular container with crisp
 *   border, conservative shadow, and non-oscillating motion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    threshold: Dp = PullToRefreshDefaults.PositionalThreshold,
) {
    val colors = LocalAntigravityColors.current
    val profile = LocalAntigravityDesignProfile.current
    val view = LocalView.current
    val density = LocalDensity.current

    val rawFraction = state.distanceFraction
    val isVisible = isRefreshing || rawFraction > 0.02f
    if (!isVisible) return

    val isExpressive = profile.designLanguage == AndroidDesignLanguage.ANDROID_16_EXPRESSIVE
    val isMaterialYou = profile.designLanguage == AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU
    val isThresholdReached = isRefreshing || rawFraction >= 1f

    // Fire a single tactile detent when the user pulls past the refresh threshold.
    var hasFiredThresholdHaptic by remember { mutableStateOf(false) }
    LaunchedEffect(rawFraction >= 1f, isRefreshing, rawFraction <= 0.05f) {
        if (!isRefreshing && rawFraction >= 1f && !hasFiredThresholdHaptic) {
            hasFiredThresholdHaptic = true
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (!isRefreshing && rawFraction <= 0.05f) {
            hasFiredThresholdHaptic = false
        }
    }

    val containerSize = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE -> 44.dp
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> 42.dp
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> 40.dp
    }

    val targetScale = AntigravityPullToRefreshMetrics.indicatorScale(
        distanceFraction = rawFraction,
        isRefreshing = isRefreshing,
        isExpressive = isExpressive,
    )
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (isExpressive) {
            spring(dampingRatio = 0.72f, stiffness = 380f)
        } else if (isMaterialYou) {
            spring(dampingRatio = 0.90f, stiffness = 420f)
        } else {
            tween(durationMillis = 150)
        },
        label = "pullRefreshScale",
    )

    // Expressive M3 shape morph: soft squircle (16dp) while pulling -> full circle (22dp) when refreshing.
    val cornerRadius by animateDpAsState(
        targetValue = when {
            isExpressive && !isRefreshing && rawFraction < 1f -> 15.dp
            else -> containerSize / 2
        },
        animationSpec = if (isExpressive) {
            spring(dampingRatio = 0.76f, stiffness = 400f)
        } else {
            tween(durationMillis = 140)
        },
        label = "pullRefreshCornerRadius",
    )
    val shape = if (isExpressive) RoundedCornerShape(cornerRadius) else CircleShape

    val baseContainerColor = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE,
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> MaterialTheme.colorScheme.surfaceContainerHigh
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> colors.surfaceElevated
    }
    val targetContainerColor = if (isExpressive && isThresholdReached) {
        colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.16f else 0.12f)
            .compositeOver(baseContainerColor)
    } else {
        baseContainerColor
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 160),
        label = "pullRefreshContainerColor",
    )

    val borderColor by animateColorAsState(
        targetValue = if (isThresholdReached) {
            colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.42f else 0.34f)
        } else if (colors.isDark) {
            Color.White.copy(alpha = 0.12f)
        } else {
            Color.Black.copy(alpha = 0.08f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "pullRefreshBorderColor",
    )

    val arcColor by animateColorAsState(
        targetValue = if (isThresholdReached) colors.accentPeriwinkle else colors.inkSecondary,
        animationSpec = tween(durationMillis = 140),
        label = "pullRefreshArcColor",
    )

    val tonalElevation = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE -> 4.dp
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> 3.dp
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> 0.dp
    }
    val shadowElevation = when (profile.designLanguage) {
        AndroidDesignLanguage.ANDROID_16_EXPRESSIVE -> if (colors.isDark) 4.dp else 3.dp
        AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU -> if (colors.isDark) 3.dp else 2.dp
        AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK -> 4.dp
    }

    val effectiveAlpha = AntigravityPullToRefreshMetrics.indicatorAlpha(rawFraction, isRefreshing)
    val thresholdPx = with(density) { threshold.toPx() }
    val sizePx = with(density) { containerSize.toPx() }
    val topMarginPx = with(density) { 12.dp.toPx() }
    val effectiveFraction = if (isRefreshing) 1f else rawFraction.coerceIn(0f, 1.25f)
    val translationYPx = (effectiveFraction * thresholdPx - sizePx * 0.5f).coerceAtLeast(topMarginPx * effectiveFraction)

    val description = if (isRefreshing) {
        tr("Refreshing", "正在刷新")
    } else {
        tr("Pull to refresh", "下拉刷新")
    }

    Surface(
        modifier = modifier
            .graphicsLayer {
                translationY = translationYPx
                scaleX = animatedScale
                scaleY = animatedScale
                alpha = effectiveAlpha
            }
            .size(containerSize)
            .semantics { contentDescription = description },
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isRefreshing && animated) {
                ExpressiveRefreshingArc(
                    arcColor = colors.accentPeriwinkle,
                    trackColor = colors.ringTrack,
                    isExpressive = isExpressive,
                )
            } else {
                val sweep = if (isRefreshing) {
                    245f
                } else {
                    AntigravityPullToRefreshMetrics.pullArcSweepDegrees(rawFraction)
                }
                val startAngle = if (isRefreshing) {
                    -90f
                } else {
                    AntigravityPullToRefreshMetrics.pullStartAngleDegrees(rawFraction)
                }
                Canvas(modifier = Modifier.size(19.dp)) {
                    val strokeWidth = 2.2.dp.toPx()
                    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    drawCircle(color = colors.ringTrack, style = stroke)
                    drawArc(
                        color = arcColor,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = stroke,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveRefreshingArc(
    arcColor: Color,
    trackColor: Color,
    isExpressive: Boolean,
) {
    val transition = rememberInfiniteTransition(label = "antigravityPullRefreshSpin")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isExpressive) 900 else 1050,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pullRefreshRotation",
    )
    val sweepPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isExpressive) 1400 else 1600,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pullRefreshSweepBreath",
    )

    Canvas(modifier = Modifier.size(19.dp)) {
        val strokeWidth = 2.2.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        val breath = 0.5f + 0.5f * sin(sweepPhase)
        val minSweep = if (isExpressive) 54f else 90f
        val maxSweep = if (isExpressive) 260f else 245f
        val sweep = minSweep + (maxSweep - minSweep) * breath

        drawCircle(color = trackColor, style = stroke)
        drawArc(
            color = arcColor,
            startAngle = rotation - 90f,
            sweepAngle = sweep,
            useCenter = false,
            style = stroke,
        )
    }
}
