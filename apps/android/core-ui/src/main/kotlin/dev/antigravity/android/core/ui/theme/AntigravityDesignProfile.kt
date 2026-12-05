package dev.antigravity.android.core.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Supported Android OS design language generations resolved from `Build.VERSION.SDK_INT`.
 * Adding future Material / Android generations only requires adding an enum value and
 * configuring its profile properties without modifying feature screens.
 */
enum class AndroidDesignLanguage {
    /** Android 16+ (API 36+): Material 3 Expressive with spring physics and richer depth. */
    ANDROID_16_EXPRESSIVE,

    /** Android 12–15 (API 31–35): Material 3 / Material You with Dynamic Color and tonal surfaces. */
    ANDROID_12_MATERIAL_YOU,

    /** Android 10–11 (API 29–30): Material 2 fallback running inside the M3 Compose theme. */
    ANDROID_10_LEGACY_FALLBACK,
}

/**
 * Version-adaptive Android UI & motion capability profile injected via [LocalAntigravityDesignProfile].
 */
@Immutable
data class AntigravityDesignProfile(
    val designLanguage: AndroidDesignLanguage,
    val supportsDynamicColor: Boolean,
    val usesExpressiveMotion: Boolean,
    val supportsPredictiveBack: Boolean,
    val drawerCornerRadius: Dp,
    val sheetCornerRadius: Dp,
    val drawerBackgroundParallax: Dp,
) {
    companion object {
        fun forSdkInt(sdkInt: Int = Build.VERSION.SDK_INT): AntigravityDesignProfile = when {
            sdkInt >= 36 -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_16_EXPRESSIVE,
                supportsDynamicColor = true,
                usesExpressiveMotion = true,
                supportsPredictiveBack = true,
                drawerCornerRadius = 24.dp,
                sheetCornerRadius = 28.dp,
                drawerBackgroundParallax = 20.dp,
            )

            sdkInt >= Build.VERSION_CODES.S -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_12_MATERIAL_YOU,
                supportsDynamicColor = true,
                usesExpressiveMotion = false,
                supportsPredictiveBack = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                drawerCornerRadius = 20.dp,
                sheetCornerRadius = 28.dp,
                drawerBackgroundParallax = 16.dp,
            )

            else -> AntigravityDesignProfile(
                designLanguage = AndroidDesignLanguage.ANDROID_10_LEGACY_FALLBACK,
                supportsDynamicColor = false,
                usesExpressiveMotion = false,
                supportsPredictiveBack = false,
                drawerCornerRadius = 16.dp,
                sheetCornerRadius = 24.dp,
                drawerBackgroundParallax = 12.dp,
            )
        }
    }
}

val LocalAntigravityDesignProfile = staticCompositionLocalOf {
    AntigravityDesignProfile.forSdkInt()
}

val MaterialTheme.antigravityDesignProfile: AntigravityDesignProfile
    @Composable
    @ReadOnlyComposable
    get() = LocalAntigravityDesignProfile.current
