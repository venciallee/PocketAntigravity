package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * Dismisses the active software keyboard and clears input focus on a single tap anywhere inside
 * the decorated area, without consuming pointer events from child buttons, links, scroll lists,
 * or text-selection long-press gestures.
 */
fun Modifier.antigravityDismissKeyboardOnTap(
    enabled: Boolean = true,
    onDismiss: (() -> Unit)? = null,
): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    pointerInput(enabled, focusManager, keyboardController, onDismiss) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                ?: return@awaitEachGesture
            val elapsedMs = up.uptimeMillis - down.uptimeMillis
            val distance = (up.position - down.position).getDistance()
            if (elapsedMs < viewConfiguration.longPressTimeoutMillis &&
                distance <= viewConfiguration.touchSlop
            ) {
                focusManager.clearFocus(force = false)
                keyboardController?.hide()
                onDismiss?.invoke()
            }
        }
    }
}
