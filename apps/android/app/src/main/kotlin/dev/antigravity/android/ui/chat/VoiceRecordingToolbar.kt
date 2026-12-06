package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.VoiceWaveformNormalizer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Zero-recomposition, zero-allocation live acoustic waveform feed shared between
 * [VoiceDictationController] (`onRmsChanged`) and [VoiceWaveformStrip]'s VSync-driven `Canvas`.
 *
 * Advances a fixed-size [FloatArray] ring buffer directly in the Choreographer frame loop so
 * parent composer screens (`CascadeChatScreen`, `AgentsHomeScreen`) perform zero recompositions
 * during live voice dictation and bars scroll continuously at 60/120fps.
 */
@Stable
class VoiceWaveformFeed(
    capacity: Int = VoiceWaveformNormalizer.DEFAULT_BAR_COUNT,
) {
    val capacity: Int = max(8, capacity)
    private val ring = FloatArray(this.capacity)
    private var head: Int = 0
    private var liveNormalized: Float = 0f
    private var stepPeakNormalized: Float = 0f
    private var lastInputNanos: Long = 0L
    private var isAcceptingInput: Boolean = false

    private var liveLevel: Float = 0f
    private var scrollAccumulatorSec: Double = 0.0
    private var lastFrameNanos: Long = 0L
    private var startingBlend: Float = 0f
    private var shimmerPhaseRad: Float = 0f

    fun resetForNewSession(isStarting: Boolean = true) {
        ring.fill(0f)
        head = 0
        liveNormalized = 0f
        stepPeakNormalized = 0f
        lastInputNanos = 0L
        isAcceptingInput = true
        liveLevel = 0f
        scrollAccumulatorSec = 0.0
        lastFrameNanos = 0L
        startingBlend = if (isStarting) 1f else 0f
        shimmerPhaseRad = 0f
    }

    /**
     * Freezes the current visual bar heights when stopping/cancelling so the exit spring
     * (`revealProgress: 1f -> 0f`) smoothly collapses active bars into baseline dots instead of
     * snapping flat on Frame 0.
     */
    fun freezeForCollapse() {
        liveNormalized = 0f
        stepPeakNormalized = 0f
        isAcceptingInput = false
        lastFrameNanos = 0L
    }

    fun pushNormalizedRms(
        normalized: Float,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    ) {
        if (!isAcceptingInput) return
        val clamped = normalized.coerceIn(0f, 1f)
        liveNormalized = clamped
        if (clamped > stepPeakNormalized) {
            stepPeakNormalized = clamped
        }
        lastInputNanos = nowNanos
    }

    fun advance(
        frameTimeNanos: Long,
        isStarting: Boolean,
        isRecording: Boolean,
        isFlushing: Boolean,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    ) {
        val dtSec = if (lastFrameNanos > 0L && frameTimeNanos >= lastFrameNanos) {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).coerceIn(0.0, 0.1)
        } else {
            0.0
        }
        lastFrameNanos = frameTimeNanos

        if (dtSec > 0.0) {
            shimmerPhaseRad = ((shimmerPhaseRad + (dtSec * 4.2).toFloat()) % (Math.PI.toFloat() * 2f))
            val targetBlend = if (isStarting) 1f else 0f
            val blendStep = (dtSec / 0.18).toFloat()
            startingBlend = when {
                startingBlend < targetBlend -> min(targetBlend, startingBlend + blendStep)
                startingBlend > targetBlend -> max(targetBlend, startingBlend - blendStep)
                else -> startingBlend
            }
        }

        val stepInterval = VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS
        if (isRecording && !isFlushing) {
            val ageMs = if (lastInputNanos > 0L) (nowNanos - lastInputNanos) / 1_000_000L else Long.MAX_VALUE
            val incomingTarget = if (isAcceptingInput && ageMs in 0L..160L) {
                max(liveNormalized, stepPeakNormalized)
            } else {
                0f
            }
            liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous = liveLevel,
                incoming = incomingTarget,
                deltaSeconds = dtSec,
            )
            scrollAccumulatorSec += dtSec
            var commits = 0
            while (scrollAccumulatorSec >= stepInterval && commits < 4) {
                scrollAccumulatorSec -= stepInterval
                ring[head] = liveLevel
                head = (head + 1) % ring.size
                stepPeakNormalized = 0f
                commits += 1
            }
            if (scrollAccumulatorSec >= stepInterval) {
                scrollAccumulatorSec %= stepInterval
            }
        } else if (isFlushing) {
            liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous = liveLevel,
                incoming = 0f,
                deltaSeconds = dtSec,
            )
        }
    }

    fun sampleAtLogicalIndex(index: Int): Float {
        if (index !in 0 until ring.size) return 0f
        return ring[(head + index) % ring.size]
    }

    fun currentScrollFraction(isRecording: Boolean): Float =
        if (!isRecording) {
            0f
        } else {
            (scrollAccumulatorSec / VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS)
                .toFloat()
                .coerceIn(0f, 0.999f)
        }

    fun currentLiveLevel(): Float = liveLevel

    fun currentStartingBlend(): Float = startingBlend

    fun currentShimmerPhase(): Float = shimmerPhaseRad
}

/**
 * Persistent shared-anchor composer bottom toolbar implementing an interruptible spring morph
 * between Text Input Mode and Voice Dictation Mode across both Home and Chat composers:
 *
 * - **Left anchor (`+ ⇄ ×`)**: `+` rotates 45° in place into `×` while its soft pill blooms/retracts.
 * - **Center track**: Model & permissions chrome glides/fades cleanly via GPU `graphicsLayer` while
 *   the 36-dot scrolling waveform unfurls right-to-left out of the mic slot and smoothly collapses back.
 * - **Right-1 anchor (`🎤 ⇄ ■`)**: Matched-slot pill bloom + optical scale/alpha glyph swap.
 * - **Right-2 anchor (`→ / ⚡ / ■`)**: 100% physically pinned across modes (zero flicker or jump).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComposerMorphingToolbar(
    isVoiceActive: Boolean,
    isVoiceStarting: Boolean,
    isFinishingForSend: Boolean,
    waveformSamples: List<Float> = emptyList(),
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
    trailingBeforeSendContent: (@Composable RowScope.() -> Unit)? = null,
    sendDropdownMenuContent: (@Composable BoxScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isVoiceRecording: Boolean = false,
    waveformFeed: VoiceWaveformFeed? = null,
) {
    val colors = LocalAntigravityColors.current
    val designProfile = LocalAntigravityDesignProfile.current

    val morphSpring = remember(designProfile.usesExpressiveMotion) {
        if (designProfile.usesExpressiveMotion) {
            spring<Float>(dampingRatio = 0.84f, stiffness = 360f)
        } else {
            spring(dampingRatio = 0.90f, stiffness = 380f)
        }
    }
    val waveSpring = remember(designProfile.usesExpressiveMotion) {
        if (designProfile.usesExpressiveMotion) {
            spring<Float>(dampingRatio = 0.84f, stiffness = 280f)
        } else {
            spring(dampingRatio = 0.90f, stiffness = 300f)
        }
    }

    val morphProgress by animateFloatAsState(
        targetValue = if (isVoiceActive) 1f else 0f,
        animationSpec = morphSpring,
        label = "composer-voice-morph",
    )
    val waveReveal by animateFloatAsState(
        targetValue = if (isVoiceActive) 1f else 0f,
        animationSpec = waveSpring,
        label = "composer-wave-reveal",
    )

    val clampedMorph = morphProgress.coerceIn(0f, 1f)
    val chromeAlpha = (1f - clampedMorph * 1.40f).coerceIn(0f, 1f)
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
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 1. Left Shared Anchor: `+` smoothly rotates 45° into `×` with blooming circular pill
        // Fixed 36dp slot avoids mid-morph toolbar relayout and Canvas width thrashing.
        Box(
            modifier = Modifier
                .size(36.dp)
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

        // 2. Center Morphing Track: Idle Chrome (GPU opacity/scale glide) ⇄ Staggered Dot-Bar Waveform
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
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    content = idleCenterContent,
                )
            }

            if (waveReveal > 0.005f) {
                VoiceWaveformStrip(
                    samples = waveformSamples,
                    feed = waveformFeed,
                    isStarting = isVoiceStarting,
                    isRecording = isVoiceRecording,
                    isFlushing = isFinishingForSend,
                    revealProgress = waveReveal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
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
                    .size(36.dp)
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
                            },
                    )
                }

                if (stopAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .size(10.5.dp)
                            .graphicsLayer {
                                alpha = stopAlpha
                                val s = (0.48f + 0.52f * morphProgress).coerceAtLeast(0.3f)
                                scaleX = s
                                scaleY = s
                            }
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(colors.inkReading),
                    )
                }
            }
            voiceLanguageMenuContent()
        }

        // 3.5. Optional compact action slot right before Primary Send (e.g., inline mid-turn Steer / Queue pill)
        if (!isVoiceActive && trailingBeforeSendContent != null) {
            trailingBeforeSendContent()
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
    isRecording: Boolean = false,
    feed: VoiceWaveformFeed? = null,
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
            feed = feed,
            isStarting = isStarting,
            isRecording = isRecording,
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
 * Pure Compose VSync-driven `Canvas` rendering a continuously scrolling 60/120fps dot-bar acoustic
 * waveform with right-to-left staggered dot unfurl (`revealProgress: 0f -> 1f`) and smooth vertical
 * bar collapse + gather back toward the mic anchor (`revealProgress: 1f -> 0f`).
 *
 * Frame timing is read exclusively inside `Canvas`'s draw scope so live animation skips Composition
 * and Layout completely.
 */
@Composable
fun VoiceWaveformStrip(
    samples: List<Float> = emptyList(),
    isStarting: Boolean,
    isFlushing: Boolean,
    revealProgress: Float = 1f,
    modifier: Modifier = Modifier,
    isRecording: Boolean = false,
    feed: VoiceWaveformFeed? = null,
) {
    val colors = LocalAntigravityColors.current
    val baseColor = colors.inkReading
    val clampedReveal = revealProgress.coerceIn(0f, 1f)
    val shouldAnimate = clampedReveal > 0.005f && (
        isStarting ||
            isRecording ||
            (isFlushing && feed != null && (feed.currentLiveLevel() > 0.001f || feed.currentStartingBlend() > 0.001f))
        )

    // Frame clock read ONLY inside Canvas draw lambda -> zero recomposition / zero relayout!
    var frameTickNanos by remember { mutableLongStateOf(0L) }
    var fallbackShimmerPhase by remember { mutableLongStateOf(0L) }

    LaunchedEffect(shouldAnimate, feed, isStarting, isRecording, isFlushing) {
        if (!shouldAnimate) return@LaunchedEffect
        var startNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                if (feed != null) {
                    feed.advance(
                        frameTimeNanos = frameNanos,
                        isStarting = isStarting,
                        isRecording = isRecording,
                        isFlushing = isFlushing,
                    )
                } else {
                    fallbackShimmerPhase = frameNanos - startNanos
                }
                frameTickNanos = frameNanos
            }
            if (isFlushing && !isStarting && !isRecording &&
                (feed == null || (feed.currentLiveLevel() <= 0.001f && feed.currentStartingBlend() <= 0.001f))
            ) {
                break
            }
        }
    }

    Canvas(modifier = modifier) {
        // Subscribe this draw pass (and ONLY this draw pass) to the VSync frame clock.
        @Suppress("UNUSED_VARIABLE")
        val drawTick = frameTickNanos
        if (clampedReveal <= 0.005f || size.width <= 8f || size.height <= 4f) return@Canvas

        val barWidthPx = 2.4.dp.toPx()
        val minSpacingPx = 3.0.dp.toPx()
        val slotWidthPx = barWidthPx + minSpacingPx
        val maxFitCount = max(8, ((size.width + minSpacingPx) / slotWidthPx).toInt())
        val sourceCount = feed?.capacity ?: samples.size
        val barCount = min(max(sourceCount, VoiceWaveformNormalizer.DEFAULT_BAR_COUNT), maxFitCount)
        if (barCount <= 0) return@Canvas

        val actualGapPx = if (barCount > 1) {
            (size.width - barCount * barWidthPx) / (barCount - 1)
        } else {
            0f
        }
        val slotStepPx = barWidthPx + actualGapPx
        val totalWidthPx = barCount * barWidthPx + max(0, barCount - 1) * actualGapPx
        val startX = (size.width - totalWidthPx) * 0.5f
        val midY = size.height * 0.5f
        val minDotHeightPx = 2.4.dp.toPx()
        val maxBarHeightPx = max(minDotHeightPx + 2f, min(22.dp.toPx(), size.height - 4.dp.toPx()))
        val cornerRadius = CornerRadius(barWidthPx * 0.5f, barWidthPx * 0.5f)
        val sourceStart = max(0, sourceCount - barCount)
        val driftMaxPx = 8.dp.toPx()

        val scrollFraction = feed?.currentScrollFraction(isRecording = isRecording) ?: 0f
        val startingBlend = feed?.currentStartingBlend() ?: if (isStarting) 1f else 0f
        val shimmerPhase = feed?.currentShimmerPhase()
            ?: ((fallbackShimmerPhase / 1_000_000_000.0) * 4.2).toFloat()

        val drawSlotCount = if (feed != null && scrollFraction > 0.0005f) barCount + 1 else barCount
        val leftFadeWidth = max(slotStepPx * 3.5f, 1f)
        val rightFadeWidth = max(slotStepPx * 2.5f, 1f)
        val leftEdgeBound = startX - slotStepPx * 0.5f
        val rightEdgeBound = startX + totalWidthPx + slotStepPx * 0.5f

        clipRect {
            for (slot in 0 until drawSlotCount) {
                // Right-to-left stagger emanating from the Mic/Stop anchor slot
                val clampedLogical = min(slot, barCount - 1).toFloat()
                val distFromMic = if (barCount > 1) {
                    (barCount - 1 - clampedLogical) / (barCount - 1).toFloat()
                } else {
                    0f
                }
                val delay = distFromMic * 0.36f
                val localReveal = ((clampedReveal - delay) / (1f - delay)).coerceIn(0f, 1f)
                if (localReveal <= 0.01f) continue

                val liveAmplitude = when {
                    isFlushing && feed == null -> 0f
                    feed != null -> {
                        if (slot == barCount) {
                            feed.currentLiveLevel().coerceIn(0f, 1f)
                        } else {
                            feed.sampleAtLogicalIndex(sourceStart + slot).coerceIn(0f, 1f)
                        }
                    }
                    else -> {
                        val sampleIdx = sourceStart + slot
                        if (sampleIdx < samples.size) samples[sampleIdx].coerceIn(0f, 1f) else 0f
                    }
                }

                val baseAmplitude = if (startingBlend > 0.001f) {
                    val normPos = clampedLogical / max(1, barCount - 1).toFloat()
                    val wave = 0.5f + 0.5f * sin(shimmerPhase - normPos * 5.2f)
                    val shimmerAmp = 0.05f + 0.14f * wave
                    shimmerAmp * startingBlend + liveAmplitude * (1f - startingBlend)
                } else {
                    liveAmplitude
                }

                // Active bars flatten smoothly toward baseline dots before dots gather away
                val shapedAmplitude = baseAmplitude * localReveal.toDouble().pow(1.35).toFloat()
                val barHeightPx = max(
                    1.5f,
                    (minDotHeightPx + shapedAmplitude * (maxBarHeightPx - minDotHeightPx)) * (0.35f + 0.65f * localReveal),
                )
                val driftX = (1f - localReveal) * driftMaxPx
                val x = startX + (slot - scrollFraction) * slotStepPx + driftX
                val centerX = x + barWidthPx * 0.5f

                val leftFade = ((centerX - leftEdgeBound) / leftFadeWidth).coerceIn(0f, 1f)
                val rightFade = ((rightEdgeBound - centerX) / rightFadeWidth).coerceIn(0f, 1f)
                val edgeFade = min(leftFade, rightFade)
                if (edgeFade <= 0.005f) continue

                val y = midY - barHeightPx * 0.5f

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
}
