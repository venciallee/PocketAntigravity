package dev.antigravity.android.ui.chat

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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.pow
import kotlin.math.sin

/**
 * Persistent shared-anchor composer bottom toolbar implementing an iOS-native interruptible spring
 * morph between Text Input Mode and Voice Dictation Mode across both Home and Chat composers:
 *
 * - **Left anchor (`+ ⇄ ×`)**: `+` rotates 45° in place into `×` while its soft pill blooms/retracts.
 * - **Center track**: Model & permissions chrome glides/softens via blur-replace while the 36-dot
 *   scrolling waveform unfurls right-to-left out of the mic slot and smoothly collapses back on exit.
 * - **Right-1 anchor (`🎤 ⇄ ■`)**: Matched-slot pill bloom + optical scale/blur glyph swap.
 * - **Right-2 anchor (`→ / ⚡ / ■`)**: 100% physically pinned across modes (zero flicker or jump).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComposerMorphingToolbar(
    isVoiceActive: Boolean,
    isVoiceStarting: Boolean,
    isFinishingForSend: Boolean,
    waveformSamples: List<Float>,
    canSend: Boolean,
    showStreamingStop: Boolean,
    showSteerIcon: Boolean,
    addContextTestTag: String,
    addIconTint: Color,
    highlightAddContext: Boolean,
    micTestTag: String,
    micIconTint: Color,
    micIconSizeDp: Float,
    primarySendTestTag: String,
    idleSendBackground: Color,
    idleSendForeground: Color,
    sendContentDescription: String,
    onAddContext: () -> Unit,
    onCancelVoice: () -> Unit,
    onStartVoice: () -> Unit,
    onLongClickMic: () -> Unit,
    onStopVoiceToEdit: () -> Unit,
    onPrimaryAction: () -> Unit,
    onLongClickPrimarySend: (() -> Unit)? = null,
    onDirectSendVoice: () -> Unit,
    idleCenterContent: @Composable RowScope.() -> Unit,
    voiceLanguageMenuContent: @Composable BoxScope.() -> Unit,
    sendDropdownMenuContent: (@Composable BoxScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current

    val morphProgress by animateFloatAsState(
        targetValue = if (isVoiceActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f),
        label = "composer-voice-morph",
    )
    val waveReveal by animateFloatAsState(
        targetValue = if (isVoiceActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 260f),
        label = "composer-wave-reveal",
    )
    val anchorSlotSize by animateDpAsState(
        targetValue = if (isVoiceActive) 36.dp else 34.dp,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f),
        label = "composer-anchor-size",
    )

    val clampedMorph = morphProgress.coerceIn(0f, 1f)
    val chromeAlpha = (1f - clampedMorph * 1.40f).coerceIn(0f, 1f)
    val chromeBlurDp = ((1f - chromeAlpha) * 3.5f).dp
    val micAlpha = (1f - clampedMorph * 1.45f).coerceIn(0f, 1f)
    val stopAlpha = ((clampedMorph - 0.25f) * 1.45f).coerceIn(0f, 1f) *
        if (isFinishingForSend) 0.45f else 1f
    val pillAlpha = clampedMorph
    val stopPillAlpha = clampedMorph * if (isFinishingForSend) 0.45f else 1f

    val targetSendBg = when {
        isVoiceActive && (canSend || isFinishingForSend) -> colors.accentPeriwinkle
        isVoiceActive -> colors.surfacePopover
        else -> idleSendBackground
    }
    val targetSendFg = when {
        isVoiceActive && (canSend || isFinishingForSend) -> colors.inkOnPrimaryCta
        isVoiceActive -> colors.inkSecondary
        else -> idleSendForeground
    }
    val sendBackground by animateColorAsState(
        targetValue = targetSendBg,
        animationSpec = tween(durationMillis = 180),
        label = "composer-send-bg",
    )
    val sendForeground by animateColorAsState(
        targetValue = targetSendFg,
        animationSpec = tween(durationMillis = 180),
        label = "composer-send-fg",
    )
    val leftIconTint by animateColorAsState(
        targetValue = if (isVoiceActive) colors.inkReading else addIconTint,
        animationSpec = tween(durationMillis = 180),
        label = "composer-left-tint",
    )

    val cancelCd = tr("Cancel dictation", "取消语音输入")
    val addCd = tr("Add context", "添加上下文")
    val stopCd = tr("Stop dictation and edit", "停止收音并编辑")
    val dictateCd = tr("Dictate message", "语音听写")
    val voiceSendCd = if (showSteerIcon) {
        tr("Finish dictation and steer agent", "完成语音并立即引导代理")
    } else {
        tr("Finish dictation and send", "完成语音并发送")
    }
    val waveformCd = when {
        isVoiceStarting -> tr("Starting microphone", "正在启动麦克风")
        isFinishingForSend -> tr("Finalizing speech", "正在收尾语音")
        else -> tr("Listening to voice input", "正在聆听语音输入")
    }

    val isPrimaryEnabled = if (isVoiceActive) {
        canSend && !isFinishingForSend
    } else {
        canSend || showStreamingStop
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .let { base ->
                if (isVoiceActive) base.testTag("composer-voice-recording-bar") else base
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isVoiceActive) 6.dp else 4.dp),
    ) {
        // 1. Left Shared Anchor: `+` smoothly rotates 45° into `×` with blooming circular pill
        Box(
            modifier = Modifier
                .size(anchorSlotSize)
                .clip(CircleShape)
                .background(
                    if (!isVoiceActive && highlightAddContext) colors.surfaceActiveTab else Color.Transparent,
                )
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (isVoiceActive) cancelCd else addCd,
                    onClick = {
                        if (isVoiceActive) onCancelVoice() else onAddContext()
                    },
                )
                .testTag(if (isVoiceActive) "composer-btn-voice-cancel" else addContextTestTag),
            contentAlignment = Alignment.Center,
        ) {
            if (pillAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val s = (0.55f + 0.45f * morphProgress).coerceAtLeast(0.35f)
                            scaleX = s
                            scaleY = s
                            alpha = pillAlpha
                        }
                        .clip(CircleShape)
                        .background(colors.surfaceBadge),
                )
            }
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = if (isVoiceActive) cancelCd else addCd,
                tint = leftIconTint,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        rotationZ = morphProgress * 45f
                    },
            )
        }

        // 2. Center Morphing Track: Idle Chrome (blur-replace glide) ⇄ Staggered Dot-Bar Waveform
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (chromeAlpha > 0.01f && (!isVoiceActive || clampedMorph < 0.99f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = chromeAlpha
                            val s = 0.94f + 0.06f * chromeAlpha
                            scaleX = s
                            scaleY = s
                            translationY = (1f - chromeAlpha) * 5.dp.toPx()
                        }
                        .let { base ->
                            if (chromeBlurDp > 0.1.dp) base.blur(chromeBlurDp) else base
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    content = idleCenterContent,
                )
            }

            if (waveReveal > 0.005f) {
                val waveBlurDp = ((1f - waveReveal.coerceIn(0f, 1f)) * 1.6f).dp
                VoiceWaveformStrip(
                    samples = waveformSamples,
                    isStarting = isVoiceStarting,
                    isFlushing = isFinishingForSend,
                    revealProgress = waveReveal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .let { base ->
                            if (waveBlurDp > 0.1.dp) base.blur(waveBlurDp) else base
                        }
                        .let { base ->
                            if (isVoiceActive) {
                                base
                                    .semantics { contentDescription = waveformCd }
                                    .testTag("composer-voice-waveform")
                            } else {
                                base
                            }
                        },
                )
            }
        }

        // 3. Right-1 Shared Anchor: `🎤` morphs in-slot into circular `■` Stop-to-Edit
        Box {
            Box(
                modifier = Modifier
                    .size(anchorSlotSize)
                    .clip(CircleShape)
                    .combinedClickable(
                        enabled = !(isVoiceActive && isFinishingForSend),
                        role = Role.Button,
                        onClickLabel = if (isVoiceActive) stopCd else dictateCd,
                        onClick = {
                            if (isVoiceActive) onStopVoiceToEdit() else onStartVoice()
                        },
                        onLongClick = {
                            if (!isVoiceActive) onLongClickMic()
                        },
                    )
                    .semantics {
                        contentDescription = if (isVoiceActive) stopCd else dictateCd
                    }
                    .testTag(if (isVoiceActive) "composer-btn-voice-stop" else micTestTag),
                contentAlignment = Alignment.Center,
            ) {
                if (stopPillAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val s = (0.58f + 0.42f * morphProgress).coerceAtLeast(0.35f)
                                scaleX = s
                                scaleY = s
                                alpha = stopPillAlpha
                            }
                            .clip(CircleShape)
                            .background(colors.surfaceBadge),
                    )
                }

                if (micAlpha > 0.01f) {
                    val micBlurDp = (clampedMorph * 2.8f).dp
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = if (!isVoiceActive) dictateCd else null,
                        tint = micIconTint,
                        modifier = Modifier
                            .size(micIconSizeDp.dp)
                            .graphicsLayer {
                                alpha = micAlpha
                                val s = (1f - clampedMorph * 0.35f).coerceAtLeast(0.4f)
                                scaleX = s
                                scaleY = s
                            }
                            .let { base ->
                                if (micBlurDp > 0.1.dp) base.blur(micBlurDp) else base
                            },
                    )
                }

                if (stopAlpha > 0.01f) {
                    val stopBlurDp = ((1f - clampedMorph) * 2.8f).dp
                    Box(
                        modifier = Modifier
                            .size(10.5.dp)
                            .graphicsLayer {
                                alpha = stopAlpha
                                val s = (0.48f + 0.52f * morphProgress).coerceAtLeast(0.3f)
                                scaleX = s
                                scaleY = s
                            }
                            .let { base ->
                                if (stopBlurDp > 0.1.dp) base.blur(stopBlurDp) else base
                            }
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(colors.inkReading),
                    )
                }
            }
            voiceLanguageMenuContent()
        }

        // 4. Right-2 Shared Anchor: `→` / `⚡` / Streaming `■` stays 100% physically pinned (zero flicker!)
        Box {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(sendBackground)
                    .let { base ->
                        if (!isVoiceActive && showStreamingStop) {
                            base.border(BorderStroke(1.dp, colors.cardBorder), CircleShape)
                        } else {
                            base
                        }
                    }
                    .combinedClickable(
                        enabled = isPrimaryEnabled,
                        role = Role.Button,
                        onClickLabel = if (isVoiceActive) voiceSendCd else sendContentDescription,
                        onClick = {
                            if (isVoiceActive) {
                                onDirectSendVoice()
                            } else {
                                onPrimaryAction()
                            }
                        },
                        onLongClick = {
                            if (!isVoiceActive) {
                                onLongClickPrimarySend?.invoke()
                            }
                        },
                    )
                    .semantics {
                        contentDescription = if (isVoiceActive) voiceSendCd else sendContentDescription
                    }
                    .testTag(if (isVoiceActive) "composer-btn-voice-send" else primarySendTestTag),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isVoiceActive && isFinishingForSend -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = colors.inkOnPrimaryCta,
                            strokeWidth = 2.dp,
                        )
                    }
                    !isVoiceActive && showStreamingStop -> {
                        Box(
                            modifier = Modifier
                                .size(11.5.dp)
                                .clip(RoundedCornerShape(2.5.dp))
                                .background(colors.composerStopIcon),
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = if (showSteerIcon) {
                                Icons.Rounded.Bolt
                            } else {
                                Icons.AutoMirrored.Rounded.ArrowForward
                            },
                            contentDescription = if (isVoiceActive) voiceSendCd else sendContentDescription,
                            tint = sendForeground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            sendDropdownMenuContent?.invoke(this)
        }
    }
}

/**
 * Standalone Claude-inspired voice recording toolbar retained for previews and direct unit tests.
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
                imageVector = Icons.Rounded.Add,
                contentDescription = cancelCd,
                tint = colors.inkReading,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer { rotationZ = 45f },
            )
        }

        VoiceWaveformStrip(
            samples = samples,
            isStarting = isStarting,
            isFlushing = isFinishingForSend,
            revealProgress = 1f,
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
                .semantics { contentDescription = waveformCd }
                .testTag("composer-voice-waveform"),
        )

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
 * Pure Compose `Canvas` rendering a scrolling dot-bar acoustic waveform with right-to-left
 * staggered dot unfurl (`revealProgress: 0f -> 1f`) and smooth vertical bar collapse + gather
 * back toward the mic anchor (`revealProgress: 1f -> 0f`).
 */
@Composable
fun VoiceWaveformStrip(
    samples: List<Float>,
    isStarting: Boolean,
    isFlushing: Boolean,
    revealProgress: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val baseColor = colors.inkReading
    val clampedReveal = revealProgress.coerceIn(0f, 1f)

    val shimmerPhase = if (isStarting && clampedReveal > 0.01f) {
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
        if (clampedReveal <= 0.005f || size.width <= 8f || size.height <= 4f) return@Canvas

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
        val driftMaxPx = 8.dp.toPx()

        for (idx in 0 until barCount) {
            // Right-to-left stagger emanating from the Mic/Stop anchor slot
            val distFromMic = (barCount - 1 - idx).toFloat() / max(1, barCount - 1).toFloat()
            val delay = distFromMic * 0.36f
            val localReveal = ((clampedReveal - delay) / (1f - delay)).coerceIn(0f, 1f)
            if (localReveal <= 0.01f) continue

            val baseAmplitude = when {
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

            // Active bars flatten smoothly toward baseline dots before dots gather away
            val shapedAmplitude = baseAmplitude * localReveal.toDouble().pow(1.35).toFloat()
            val barHeightPx = max(
                1.5f,
                (minDotHeightPx + shapedAmplitude * (maxBarHeightPx - minDotHeightPx)) * (0.35f + 0.65f * localReveal),
            )
            val driftX = (1f - localReveal) * driftMaxPx
            val x = startX + idx * (barWidthPx + actualGapPx) + driftX
            val y = midY - barHeightPx * 0.5f

            val edgeFade = min(
                min((idx + 1).toFloat() / 4f, (barCount - idx).toFloat() / 3f),
                1f,
            )
            val intensityAlpha = when {
                isFlushing -> 0.24f
                shapedAmplitude > 0.12f -> 0.48f + shapedAmplitude * 0.52f
                else -> 0.28f
            }
            val finalAlpha = (intensityAlpha * (0.30f + 0.70f * edgeFade) * localReveal).coerceIn(0f, 1f)

            drawRoundRect(
                color = baseColor.copy(alpha = finalAlpha),
                topLeft = Offset(x, y),
                size = Size(barWidthPx, barHeightPx),
                cornerRadius = cornerRadius,
            )
        }
    }
}
