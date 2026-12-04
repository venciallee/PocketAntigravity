package dev.antigravity.android.ui.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.VoiceWaveformNormalizer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * In-place Claude-inspired voice recording toolbar rendered inside both Home and Chat composers
 * whenever live dictation is starting, recording, or flushing trailing words for direct send.
 *
 * Layout (matches iOS `VoiceRecordingToolbarView` 1:1 with zero vertical jump):
 * `[ × Cancel & Restore ]   [ •••|||••||••• Scrolling Dot-Bar Waveform ]   [ ■ Stop ] [ → Send ]`
 */
@Composable
fun VoiceRecordingToolbar(
    samples: List<Float>,
    isStarting: Boolean,
    isFinishingForSend: Boolean,
    canSend: Boolean,
    isMidTurnSteer: Boolean,
    onCancel: () -> Unit,
    onStopToEdit: () -> Unit,
    onDirectSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val isSendEnabled = canSend && !isFinishingForSend
    val sendBackground = if (canSend || isFinishingForSend) {
        colors.accentPeriwinkle
    } else {
        colors.surfacePopover
    }
    val sendForeground = if (canSend || isFinishingForSend) {
        colors.inkOnPrimaryCta
    } else {
        colors.inkSecondary
    }

    val cancelCd = tr("Cancel dictation", "取消语音输入")
    val stopCd = tr("Stop dictation and edit", "停止收音并编辑")
    val sendCd = if (isMidTurnSteer) {
        tr("Finish dictation and steer agent", "完成语音并立即引导代理")
    } else {
        tr("Finish dictation and send", "完成语音并发送")
    }
    val waveformCd = when {
        isStarting -> tr("Starting microphone", "正在启动麦克风")
        isFinishingForSend -> tr("Finalizing speech", "正在收尾语音")
        else -> tr("Listening to voice input", "正在聆听语音输入")
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .testTag("composer-voice-recording-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Left: Cancel & Restore Original Draft (`×`)
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.surfaceBadge)
                .clickable(
                    role = Role.Button,
                    onClickLabel = cancelCd,
                    onClick = onCancel,
                )
                .testTag("composer-btn-voice-cancel"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = cancelCd,
                tint = colors.inkReading,
                modifier = Modifier.size(17.dp),
            )
        }

        // 2. Center: Scrolling Dot-Bar Live Waveform
        VoiceWaveformStrip(
            samples = samples,
            isStarting = isStarting,
            isFlushing = isFinishingForSend,
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
                .semantics { contentDescription = waveformCd }
                .testTag("composer-voice-waveform"),
        )

        // 3. Right: Stop-to-Edit (`■`) + Direct-Send (`→` / `⚡`)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .alpha(if (isFinishingForSend) 0.45f else 1f)
                    .clip(CircleShape)
                    .background(colors.surfaceBadge)
                    .clickable(
                        enabled = !isFinishingForSend,
                        role = Role.Button,
                        onClickLabel = stopCd,
                        onClick = onStopToEdit,
                    )
                    .semantics { contentDescription = stopCd }
                    .testTag("composer-btn-voice-stop"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.5.dp)
                        .clip(RoundedCornerShape(2.5.dp))
                        .background(colors.inkReading),
                )
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(sendBackground)
                    .clickable(
                        enabled = isSendEnabled,
                        role = Role.Button,
                        onClickLabel = sendCd,
                        onClick = onDirectSend,
                    )
                    .semantics { contentDescription = sendCd }
                    .testTag("composer-btn-voice-send"),
                contentAlignment = Alignment.Center,
            ) {
                if (isFinishingForSend) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        color = colors.inkOnPrimaryCta,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (isMidTurnSteer) {
                            Icons.Rounded.Bolt
                        } else {
                            Icons.AutoMirrored.Rounded.ArrowForward
                        },
                        contentDescription = sendCd,
                        tint = sendForeground,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Pure Compose `Canvas` rendering a scrolling dot-bar acoustic waveform:
 * quiet moments form crisp minimal dots (`2.4dp`), speech expands into rounded vertical bars
 * flowing smoothly right-to-left with subtle horizontal edge fade.
 */
@Composable
private fun VoiceWaveformStrip(
    samples: List<Float>,
    isStarting: Boolean,
    isFlushing: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val baseColor = colors.inkReading

    val shimmerPhase = if (isStarting) {
        val transition = rememberInfiniteTransition(label = "voice-starting-wave")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "voice-starting-phase",
        )
        animated
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        if (size.width <= 8f || size.height <= 4f) return@Canvas

        val barWidthPx = 2.4.dp.toPx()
        val minSpacingPx = 3.0.dp.toPx()
        val slotWidthPx = barWidthPx + minSpacingPx
        val maxFitCount = max(8, ((size.width + minSpacingPx) / slotWidthPx).toInt())
        val barCount = min(max(samples.size, VoiceWaveformNormalizer.DEFAULT_BAR_COUNT), maxFitCount)
        if (barCount <= 0) return@Canvas

        val actualGapPx = if (barCount > 1) {
            (size.width - barCount * barWidthPx) / (barCount - 1)
        } else {
            0f
        }
        val totalWidthPx = barCount * barWidthPx + max(0, barCount - 1) * actualGapPx
        val startX = (size.width - totalWidthPx) * 0.5f
        val midY = size.height * 0.5f
        val minDotHeightPx = 2.4.dp.toPx()
        val maxBarHeightPx = max(minDotHeightPx + 2f, min(22.dp.toPx(), size.height - 4.dp.toPx()))
        val cornerRadius = CornerRadius(barWidthPx * 0.5f, barWidthPx * 0.5f)
        val sourceStart = max(0, samples.size - barCount)

        for (idx in 0 until barCount) {
            val amplitude = when {
                isStarting -> {
                    val normPos = idx.toFloat() / max(1, barCount - 1).toFloat()
                    val wave = 0.5f + 0.5f * sin(shimmerPhase - normPos * 5.2f)
                    0.05f + 0.14f * wave
                }
                isFlushing -> 0f
                else -> {
                    val sampleIdx = sourceStart + idx
                    if (sampleIdx < samples.size) samples[sampleIdx].coerceIn(0f, 1f) else 0f
                }
            }

            val barHeightPx = minDotHeightPx + amplitude * (maxBarHeightPx - minDotHeightPx)
            val x = startX + idx * (barWidthPx + actualGapPx)
            val y = midY - barHeightPx * 0.5f

            val edgeFade = min(
                min((idx + 1).toFloat() / 4f, (barCount - idx).toFloat() / 3f),
                1f,
            )
            val intensityAlpha = when {
                isFlushing -> 0.24f
                amplitude > 0.12f -> 0.48f + amplitude * 0.52f
                else -> 0.28f
            }
            val finalAlpha = (intensityAlpha * (0.30f + 0.70f * edgeFade)).coerceIn(0f, 1f)

            drawRoundRect(
                color = baseColor.copy(alpha = finalAlpha),
                topLeft = Offset(x, y),
                size = Size(barWidthPx, barHeightPx),
                cornerRadius = cornerRadius,
            )
        }
    }
}
