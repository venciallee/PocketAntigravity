package dev.antigravity.android.core.ui.motion

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile

/**
 * Semantic, physics-driven Jetpack Compose motion tokens aligned with Material 3 Expressive
 * (Android 16+) and Material 3 Standard (Android 12–15 / 10–11 fallback).
 */
object AntigravityMotion {
    fun drawerOpenSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.84f, stiffness = 360f)
        } else {
            spring(dampingRatio = 0.92f, stiffness = 400f)
        }

    fun drawerCloseSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.90f, stiffness = 440f)
        } else {
            spring(dampingRatio = 0.95f, stiffness = 460f)
        }

    fun drawerSettleSpring(
        profile: AntigravityDesignProfile,
        isClosing: Boolean = false,
    ): SpringSpec<Float> =
        if (isClosing) {
            if (profile.usesExpressiveMotion) {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f)
            }
        } else if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.85f, stiffness = 390f)
        } else {
            spring(dampingRatio = 0.93f, stiffness = 420f)
        }

    fun selectionPillSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.78f, stiffness = 480f)
        } else {
            spring(dampingRatio = 0.90f, stiffness = 500f)
        }

    fun pressScaleSpring(profile: AntigravityDesignProfile): SpringSpec<Float> =
        if (profile.usesExpressiveMotion) {
            spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium)
        } else {
            spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessHigh)
        }

    fun routeTransition(profile: AntigravityDesignProfile): ContentTransform {
        val enterDuration = if (profile.usesExpressiveMotion) 240 else 200
        val exitDuration = if (profile.usesExpressiveMotion) 180 else 150
        return (fadeIn(animationSpec = tween(durationMillis = enterDuration)) +
            scaleIn(
                initialScale = if (profile.usesExpressiveMotion) 0.985f else 0.992f,
                animationSpec = tween(durationMillis = enterDuration),
            )) togetherWith fadeOut(animationSpec = tween(durationMillis = exitDuration))
    }
}

/**
 * Adds subtle spring press-scale tactile feedback adapted to the active [AntigravityDesignProfile].
 */
fun Modifier.antigravityTactilePress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val profile = LocalAntigravityDesignProfile.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = AntigravityMotion.pressScaleSpring(profile),
        label = "antigravityTactilePressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
