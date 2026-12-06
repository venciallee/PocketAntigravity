package dev.antigravity.android.core.ui.motion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.CancellationSignal
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Velocity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationControlListenerCompat
import androidx.core.view.WindowInsetsAnimationControllerCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/**
 * Pure, deterministic interpolation helpers for proportional IME collapse driven by
 * vertical scroll drags or predictive back progress (`0f..1f`).
 */
object InteractiveImeMath {
    const val DEFAULT_DISMISS_FRACTION_THRESHOLD: Float = 0.30f
    const val DEFAULT_DISMISS_FLING_VELOCITY_PX_PER_SEC: Float = 400f

    /**
     * Maps a normalized collapse progress (`0f` = fully shown, `1f` = fully hidden)
     * to the target bottom IME inset in pixels.
     */
    fun bottomInsetForProgress(
        hiddenBottomPx: Int,
        shownBottomPx: Int,
        collapseProgress: Float,
    ): Int {
        val clamped = collapseProgress.coerceIn(0f, 1f)
        val span = (shownBottomPx - hiddenBottomPx).coerceAtLeast(0)
        return (shownBottomPx - (span * clamped))
            .roundToInt()
            .coerceIn(hiddenBottomPx, shownBottomPx)
    }

    /**
     * Computes the updated bottom IME inset after applying a vertical drag delta
     * (`dragDownDeltaPx > 0` moves finger downward to collapse the keyboard;
     * `dragDownDeltaPx < 0` moves finger upward to pull it back up during an active scrub).
     */
    fun bottomInsetAfterDrag(
        currentBottomPx: Int,
        hiddenBottomPx: Int,
        shownBottomPx: Int,
        dragDownDeltaPx: Float,
    ): Int {
        val target = (currentBottomPx - dragDownDeltaPx).roundToInt()
        return target.coerceIn(hiddenBottomPx, shownBottomPx)
    }

    /**
     * Computes the normalized collapse fraction (`0f` = fully shown, `1f` = fully hidden).
     */
    fun collapseFraction(
        currentBottomPx: Int,
        hiddenBottomPx: Int,
        shownBottomPx: Int,
    ): Float {
        val span = (shownBottomPx - hiddenBottomPx).coerceAtLeast(1)
        return ((shownBottomPx - currentBottomPx).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Decides whether releasing an interactive IME scrub should finish hiding (`true`)
     * or spring back open (`false`).
     * `downwardVelocityPxPerSec > 0` indicates a downward fling toward dismissal.
     */
    fun shouldCommitDismiss(
        collapseFraction: Float,
        downwardVelocityPxPerSec: Float,
        fractionThreshold: Float = DEFAULT_DISMISS_FRACTION_THRESHOLD,
        velocityThresholdPxPerSec: Float = DEFAULT_DISMISS_FLING_VELOCITY_PX_PER_SEC,
    ): Boolean {
        if (downwardVelocityPxPerSec <= -velocityThresholdPxPerSec) {
            return false
        }
        return collapseFraction >= fractionThreshold ||
            downwardVelocityPxPerSec >= velocityThresholdPxPerSec
    }
}

/**
 * Coordinates proportional software keyboard (IME) collapse on Android 11+ (API 30+)
 * via [WindowInsetsAnimationControllerCompat], with a clean immediate-dismiss fallback
 * on Android 10 (API 29). Never opens a closed keyboard on scroll.
 */
@Stable
class InteractiveImeScrubber internal constructor(
    private val view: View,
    private val keyboardController: SoftwareKeyboardController?,
    private val focusManager: FocusManager,
) {
    private var animationController: WindowInsetsAnimationControllerCompat? = null
    private var cancellationSignal: CancellationSignal? = null
    private var isRequestInFlight: Boolean = false
    private var currentBottomPx: Int = 0
    private var pendingProgress: Float? = null
    private var pendingDragDownPx: Float = 0f
    private var pendingFinishDismiss: Boolean? = null
    private var fallbackDragDownPx: Float = 0f

    val isScrubbing: Boolean
        get() = animationController != null || isRequestInFlight

    fun isImeVisible(): Boolean {
        val insets = ViewCompat.getRootWindowInsets(view) ?: return false
        return insets.isVisible(WindowInsetsCompat.Type.ime())
    }

    /**
     * Begins an interactive IME collapse session if the keyboard is currently visible.
     * Returns `true` if a scrub session is active or in-flight.
     */
    fun beginInteractiveDismissIfVisible(): Boolean {
        if (isScrubbing) return true
        if (!isImeVisible()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return true
        }
        val window = view.context.findActivityWindow() ?: return false
        val insetsController = WindowCompat.getInsetsController(window, view)
        val signal = CancellationSignal()
        cancellationSignal = signal
        isRequestInFlight = true
        pendingProgress = null
        pendingDragDownPx = 0f
        pendingFinishDismiss = null

        insetsController.controlWindowInsetsAnimation(
            WindowInsetsCompat.Type.ime(),
            -1L,
            null,
            signal,
            object : WindowInsetsAnimationControlListenerCompat {
                override fun onReady(
                    controller: WindowInsetsAnimationControllerCompat,
                    types: Int,
                ) {
                    if (cancellationSignal !== signal) {
                        if (controller.isReady) {
                            controller.finish(true)
                        }
                        return
                    }
                    isRequestInFlight = false
                    animationController = controller
                    currentBottomPx = controller.shownStateInsets.bottom

                    val queuedFinish = pendingFinishDismiss
                    if (queuedFinish != null) {
                        finishController(controller, dismiss = queuedFinish)
                        return
                    }
                    val queuedProgress = pendingProgress
                    if (queuedProgress != null) {
                        pendingProgress = null
                        applyProgress(controller, queuedProgress)
                    } else if (pendingDragDownPx != 0f) {
                        val delta = pendingDragDownPx
                        pendingDragDownPx = 0f
                        applyDragDelta(controller, delta)
                    }
                }

                override fun onFinished(controller: WindowInsetsAnimationControllerCompat) {
                    if (animationController === controller) {
                        resetState()
                    }
                }

                override fun onCancelled(controller: WindowInsetsAnimationControllerCompat?) {
                    if (controller == null || animationController === controller || cancellationSignal === signal) {
                        resetState()
                    }
                }
            },
        )
        return true
    }

    /**
     * Updates the keyboard collapse proportionally to a normalized progress (`0f..1f`),
     * such as predictive back gesture progress.
     */
    fun updateDismissProgress(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (clamped >= 0.15f && isImeVisible()) {
                keyboardController?.hide()
                focusManager.clearFocus()
            }
            return
        }
        val controller = animationController
        if (controller != null && controller.isReady) {
            applyProgress(controller, clamped)
        } else if (isRequestInFlight) {
            pendingProgress = clamped
        }
    }

    /**
     * Tracks a vertical user scroll delta (`dragDownDeltaPx > 0` when dragging downward)
     * to proportionally collapse an already-open keyboard.
     */
    fun onVerticalScrollDelta(dragDownDeltaPx: Float, touchSlopPx: Float) {
        if (!isScrubbing) {
            if (dragDownDeltaPx <= 0f) {
                fallbackDragDownPx = 0f
                return
            }
            if (!isImeVisible()) {
                fallbackDragDownPx = 0f
                return
            }
            fallbackDragDownPx += dragDownDeltaPx
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                if (fallbackDragDownPx >= touchSlopPx) {
                    fallbackDragDownPx = 0f
                    keyboardController?.hide()
                    focusManager.clearFocus()
                }
                return
            }
            if (fallbackDragDownPx >= touchSlopPx * 0.5f) {
                val excessDelta = (fallbackDragDownPx - touchSlopPx * 0.5f).coerceAtLeast(0f)
                fallbackDragDownPx = 0f
                if (beginInteractiveDismissIfVisible() && excessDelta > 0f) {
                    pendingDragDownPx += excessDelta
                }
            }
            return
        }

        val controller = animationController
        if (controller != null && controller.isReady) {
            applyDragDelta(controller, dragDownDeltaPx)
        } else if (isRequestInFlight) {
            pendingDragDownPx += dragDownDeltaPx
        }
    }

    /**
     * Completes or cancels an active vertical-scroll IME scrub upon finger release.
     */
    fun onVerticalScrollSettled(downwardVelocityPxPerSec: Float) {
        fallbackDragDownPx = 0f
        if (!isScrubbing) return

        val controller = animationController
        val shouldDismiss = if (controller != null && controller.isReady) {
            val fraction = InteractiveImeMath.collapseFraction(
                currentBottomPx = currentBottomPx,
                hiddenBottomPx = controller.hiddenStateInsets.bottom,
                shownBottomPx = controller.shownStateInsets.bottom,
            )
            InteractiveImeMath.shouldCommitDismiss(
                collapseFraction = fraction,
                downwardVelocityPxPerSec = downwardVelocityPxPerSec,
            )
        } else {
            downwardVelocityPxPerSec >= InteractiveImeMath.DEFAULT_DISMISS_FLING_VELOCITY_PX_PER_SEC ||
                pendingDragDownPx > 0f
        }
        finishInteractiveDismiss(dismiss = shouldDismiss)
    }

    /**
     * Settles the interactive keyboard animation to either fully dismissed (`dismiss = true`)
     * or restored (`dismiss = false`).
     */
    fun finishInteractiveDismiss(dismiss: Boolean) {
        fallbackDragDownPx = 0f
        val controller = animationController
        if (controller != null && controller.isReady) {
            finishController(controller, dismiss = dismiss)
            return
        }
        if (isRequestInFlight) {
            if (dismiss) {
                cancellationSignal?.cancel()
                resetState()
                keyboardController?.hide()
                focusManager.clearFocus()
            } else {
                pendingFinishDismiss = false
            }
            return
        }
        if (dismiss) {
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    fun release() {
        val controller = animationController
        if (controller != null && controller.isReady) {
            controller.finish(false)
        }
        cancellationSignal?.cancel()
        resetState()
    }

    private fun applyProgress(
        controller: WindowInsetsAnimationControllerCompat,
        progress: Float,
    ) {
        val hiddenBottom = controller.hiddenStateInsets.bottom
        val shownBottom = controller.shownStateInsets.bottom
        val targetBottom = InteractiveImeMath.bottomInsetForProgress(
            hiddenBottomPx = hiddenBottom,
            shownBottomPx = shownBottom,
            collapseProgress = progress,
        )
        currentBottomPx = targetBottom
        controller.setInsetsAndAlpha(
            Insets.of(0, 0, 0, targetBottom),
            1f,
            progress.coerceIn(0f, 1f),
        )
    }

    private fun applyDragDelta(
        controller: WindowInsetsAnimationControllerCompat,
        dragDownDeltaPx: Float,
    ) {
        val hiddenBottom = controller.hiddenStateInsets.bottom
        val shownBottom = controller.shownStateInsets.bottom
        val targetBottom = InteractiveImeMath.bottomInsetAfterDrag(
            currentBottomPx = currentBottomPx,
            hiddenBottomPx = hiddenBottom,
            shownBottomPx = shownBottom,
            dragDownDeltaPx = dragDownDeltaPx,
        )
        currentBottomPx = targetBottom
        val fraction = InteractiveImeMath.collapseFraction(
            currentBottomPx = targetBottom,
            hiddenBottomPx = hiddenBottom,
            shownBottomPx = shownBottom,
        )
        controller.setInsetsAndAlpha(
            Insets.of(0, 0, 0, targetBottom),
            1f,
            fraction,
        )
    }

    private fun finishController(
        controller: WindowInsetsAnimationControllerCompat,
        dismiss: Boolean,
    ) {
        resetState()
        if (controller.isReady) {
            controller.finish(!dismiss)
        }
        if (dismiss) {
            focusManager.clearFocus()
        }
    }

    private fun resetState() {
        animationController = null
        cancellationSignal = null
        isRequestInFlight = false
        currentBottomPx = 0
        pendingProgress = null
        pendingDragDownPx = 0f
        pendingFinishDismiss = null
    }
}

@Composable
fun rememberInteractiveImeScrubber(): InteractiveImeScrubber {
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scrubber = remember(view, keyboardController, focusManager) {
        InteractiveImeScrubber(
            view = view,
            keyboardController = keyboardController,
            focusManager = focusManager,
        )
    }
    DisposableEffect(scrubber) {
        onDispose {
            scrubber.release()
        }
    }
    return scrubber
}

/**
 * Attaches a dismiss-only interactive nested scroll connection so dragging down through
 * a scrollable chat transcript collapses the software keyboard proportionally 1:1 with the
 * scroll gesture on Android 11+ (API 30+), while never opening a closed keyboard on overscroll.
 */
fun Modifier.antigravityInteractiveScrollDismissIme(): Modifier = composed {
    val scrubber = rememberInteractiveImeScrubber()
    val touchSlopPx = LocalViewConfiguration.current.touchSlop
    val connection = remember(scrubber, touchSlopPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    scrubber.onVerticalScrollDelta(
                        dragDownDeltaPx = available.y,
                        touchSlopPx = touchSlopPx,
                    )
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                scrubber.onVerticalScrollSettled(downwardVelocityPxPerSec = available.y)
                return Velocity.Zero
            }
        }
    }
    this.nestedScroll(connection)
}

private tailrec fun Context.findActivityWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext?.findActivityWindow()
    else -> null
}
