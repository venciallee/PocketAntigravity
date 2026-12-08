package dev.antigravity.android.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Extended Antigravity semantic design tokens providing 1:1 color & status parity across
 * Linear-refined Neutral Obsidian Dark (`#090A0D` / `#13151A`) and Ion Porcelain Light (`#F3F5FA`)
 * themes, while locking semantic status hues even when Material You Dynamic Color is enabled on Android 12+.
 */
@Immutable
data class AntigravityExtendedColors(
    val isDark: Boolean,
    // Surfaces & Borders
    val canvasObsidian: Color,
    val surfaceObsidian: Color,
    val surfaceCard: Color,
    val surfaceSheet: Color,
    val surfacePill: Color,
    val surfaceSubtleBox: Color,
    val surfaceElevated: Color,
    val surfaceSheetGroup: Color,
    val surfacePopover: Color,
    val surfaceActiveTab: Color,
    val cardBorder: Color,
    val subtleDivider: Color,
    // Brand Accents & CTAs
    val accentPeriwinkle: Color,
    val accentSecondary: Color,
    val inkOnPrimaryCta: Color,
    val inkOnAmberCta: Color,
    val pillActiveBackground: Color,
    val pillActiveForeground: Color,
    // Locked Semantic Status Palette (Cross-Platform Invariant)
    val statusRunning: Color,
    val statusWaiting: Color,
    val statusDone: Color,
    val statusError: Color,
    // Ink & Text Hierarchy
    val inkReading: Color,
    val inkLabel: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    // Extended Component Tokens
    val surfaceSelectionTint: Color,
    val surfaceAmberTint: Color,
    val surfaceCodeBlock: Color,
    val surfaceInlineCode: Color,
    val inkInlineCode: Color,
    val surfaceDiffAdd: Color,
    val surfaceDiffRemove: Color,
    val ringTrack: Color,
    // Syntax Highlighting Palette
    val syntaxComment: Color,
    val syntaxKeyword: Color,
    val syntaxString: Color,
    val syntaxNumber: Color,
    val syntaxType: Color,
    val syntaxFunction: Color,
    val syntaxProperty: Color,
    // Additional Rich Markdown & Chrome Tokens
    val surfaceKbd: Color = if (isDark) Color(0xFF21252F) else Color(0xFFEAEFF8),
    val inkKbd: Color = if (isDark) Color(0xFFF5F6F8) else Color(0xFF0B0E17),
    val surfaceMarkHighlight: Color = if (isDark) Color(0xFFEBB365).copy(alpha = 0.26f) else Color(0xFFFFE082).copy(alpha = 0.55f),
    val inkMarkHighlight: Color = if (isDark) Color(0xFFFFF3D6) else Color(0xFF4A3000),
    val surfaceInput: Color = if (isDark) Color(0xFF121419) else Color(0xFFFFFFFF),
    val surfaceBadge: Color = if (isDark) Color(0xFF1E222B) else Color(0xFFE6ECF6),
    val sheetHandle: Color = if (isDark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.18f),
    val composerStopBackground: Color = if (isDark) Color(0xFF1E222B) else Color(0xFFEAEFF7),
    val composerStopIcon: Color = if (isDark) Color(0xFFE5534B) else Color(0xFFCF372E),
    val composerOuterRim: Color = if (isDark) Color.White.copy(alpha = 0.055f) else Color.Black.copy(alpha = 0.06f),
    val composerUserBubble: Color = if (isDark) Color(0xFF161920) else Color(0xFFE6ECF7),
    /** Deep rich cobalt CTA fill for crisp white-label pills (e.g. error card Retry) on tinted surfaces. */
    val accentCobaltCta: Color = if (isDark) Color(0xFF2B63D9) else Color(0xFF2050CC),
) {
    /** Subtle coral surface tint for compact terminal error cards (aligned with iOS `surfaceErrorCardTint`). */
    val surfaceErrorCardTint: Color
        get() = statusError.copy(alpha = if (isDark) 0.085f else 0.055f)

    /** Hairline coral border for compact terminal error cards (aligned with iOS `borderErrorCard`). */
    val borderErrorCard: Color
        get() = statusError.copy(alpha = if (isDark) 0.28f else 0.24f)
    val canvasBackgroundHex: Int
        get() = canvasObsidian.toArgb()

    val accentPeriwinkleHex: Int
        get() = accentPeriwinkle.toArgb()

    val statusRunningHex: Int
        get() = statusRunning.toArgb()

    val statusWaitingHex: Int
        get() = statusWaiting.toArgb()

    val statusDoneHex: Int
        get() = statusDone.toArgb()

    val statusErrorHex: Int
        get() = statusError.toArgb()
}

/**
 * Normative Android Material 3 geometry & color token factory aligned with `AntigravityTheme.swift`.
 */
object AntigravityDesignTokens {
    const val MIN_TOUCH_TARGET_DP: Int = 48

    val MinTouchTarget = MIN_TOUCH_TARGET_DP.dp
    val CardCornerRadius = 18.dp
    val SheetCornerRadius = 28.dp
    val PillCornerRadius = 100.dp
    val FabCornerRadius = 16.dp
    val FabSize = 56.dp

    // Locked cross-platform semantic status colors (Dark, Obsidian Brand aligned)
    private val DarkStatusRunning = Color(0xFF7DA7FF)
    private val DarkStatusWaiting = Color(0xFFF2B866)
    private val DarkStatusDone = Color(0xFF6FD8A6)
    private val DarkStatusError = Color(0xFFF07167)

    // Locked cross-platform semantic status colors (Light, WCAG AA >= 4.5:1)
    private val LightStatusRunning = Color(0xFF255CE6)
    private val LightStatusWaiting = Color(0xFFB86E00)
    private val LightStatusDone = Color(0xFF198754)
    private val LightStatusError = Color(0xFFCF372E)

    private val ObsidianDark = AntigravityExtendedColors(
        isDark = true,
        canvasObsidian = Color(0xFF090A0D),
        surfaceObsidian = Color(0xFF0E1014),
        surfaceCard = Color(0xFF13151A),
        surfaceSheet = Color(0xFF121419),
        surfacePill = Color(0xFF161920),
        surfaceSubtleBox = Color(0xFF181B22),
        surfaceElevated = Color(0xFF1A1D24),
        surfaceSheetGroup = Color(0xFF1A1D24),
        surfacePopover = Color(0xFF22262F),
        surfaceActiveTab = Color(0xFF272D3A),
        cardBorder = Color.White.copy(alpha = 0.08f),
        subtleDivider = Color.White.copy(alpha = 0.07f),
        accentPeriwinkle = Color(0xFF8EB4FF),
        accentSecondary = Color(0xFF7AA5FF),
        inkOnPrimaryCta = Color(0xFF090D16),
        inkOnAmberCta = Color(0xFF090D16),
        pillActiveBackground = Color(0xFF272D3A),
        pillActiveForeground = Color(0xFFF5F6F8),
        statusRunning = DarkStatusRunning,
        statusWaiting = DarkStatusWaiting,
        statusDone = DarkStatusDone,
        statusError = DarkStatusError,
        inkReading = Color(0xFFF5F6F8),
        inkLabel = Color(0xFFD4D7DF),
        inkSecondary = Color(0xFF9095A0),
        inkMuted = Color(0xFF666B76),
        surfaceSelectionTint = Color(0xFF1C2230),
        surfaceAmberTint = Color(0xFF221C13),
        surfaceCodeBlock = Color(0xFF0C0E12),
        surfaceInlineCode = Color(0xFF1B1F27),
        inkInlineCode = Color(0xFFDCE8FF),
        surfaceDiffAdd = DarkStatusDone.copy(alpha = 0.14f),
        surfaceDiffRemove = DarkStatusError.copy(alpha = 0.14f),
        ringTrack = Color(0xFF262B36),
        syntaxComment = Color(0xFF6E768A),
        syntaxKeyword = Color(0xFFC594F6),
        syntaxString = Color(0xFF6FD8A6),
        syntaxNumber = Color(0xFFF2B866),
        syntaxType = Color(0xFF8EB4FF),
        syntaxFunction = Color(0xFF7CC7FF),
        syntaxProperty = Color(0xFFE6A4B4),
    )

    private val ObsidianLight = AntigravityExtendedColors(
        isDark = false,
        canvasObsidian = Color(0xFFF3F5FA),
        surfaceObsidian = Color(0xFFEAEFF8),
        surfaceCard = Color(0xFFFFFFFF),
        surfaceSheet = Color(0xFFF6F8FC),
        surfacePill = Color(0xFFE6ECF7),
        surfaceSubtleBox = Color(0xFFECF0F8),
        surfaceElevated = Color(0xFFE4EAF6),
        surfaceSheetGroup = Color(0xFFFFFFFF),
        surfacePopover = Color(0xFFFFFFFF),
        surfaceActiveTab = Color(0xFFDFE7F5),
        cardBorder = Color.Black.copy(alpha = 0.09f),
        subtleDivider = Color.Black.copy(alpha = 0.08f),
        accentPeriwinkle = Color(0xFF255CE6),
        accentSecondary = Color(0xFF3268EC),
        inkOnPrimaryCta = Color(0xFFFFFFFF),
        inkOnAmberCta = Color(0xFFFFFFFF),
        pillActiveBackground = Color(0xFF0B0E17),
        pillActiveForeground = Color(0xFFFFFFFF),
        statusRunning = LightStatusRunning,
        statusWaiting = LightStatusWaiting,
        statusDone = LightStatusDone,
        statusError = LightStatusError,
        inkReading = Color(0xFF0B0E17),
        inkLabel = Color(0xFF222836),
        inkSecondary = Color(0xFF525B6E),
        inkMuted = Color(0xFF616B80),
        surfaceSelectionTint = Color(0xFFE8F0FF),
        surfaceAmberTint = LightStatusWaiting.copy(alpha = 0.10f),
        surfaceCodeBlock = Color(0xFFEEF2F9),
        surfaceInlineCode = Color(0xFFE6ECF7),
        inkInlineCode = Color(0xFF1B44A6),
        surfaceDiffAdd = LightStatusDone.copy(alpha = 0.12f),
        surfaceDiffRemove = LightStatusError.copy(alpha = 0.12f),
        ringTrack = Color(0xFFD4DDF0),
        syntaxComment = Color(0xFF6A737D),
        syntaxKeyword = Color(0xFF8238C8),
        syntaxString = Color(0xFF177A4A),
        syntaxNumber = Color(0xFFB35C00),
        syntaxType = Color(0xFF1E52CC),
        syntaxFunction = Color(0xFF0969DA),
        syntaxProperty = Color(0xFFA6294F),
    )

    fun extendedColors(
        darkTheme: Boolean = true,
    ): AntigravityExtendedColors = if (darkTheme) ObsidianDark else ObsidianLight
}

val LocalAntigravityColors = staticCompositionLocalOf {
    AntigravityDesignTokens.extendedColors(darkTheme = true)
}

val MaterialTheme.antigravityColors: AntigravityExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAntigravityColors.current

/**
 * 5-Tier Semantic Typography aligned with PRD Section 1.2:
 * - Large Title: `displaySmall` / `headlineMedium`
 * - Tier 1 (Reading): `bodyLarge` (16sp / 24sp Normal)
 * - Tier 2 (Evidence): `titleSmall` (14sp / 20sp SemiBold)
 * - Tier 3 (Process): `bodyMedium` (13sp / 18sp Normal)
 * - Tier 4 (Metadata): `labelSmall` (11sp / 14sp Medium Monospace)
 * - Tier 5 (Chrome): `labelLarge` (13sp / 18sp SemiBold)
 */
val AntigravityTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    ),
)

val AntigravityShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun AntigravityExtendedColors.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = accentPeriwinkle,
        onPrimary = inkOnPrimaryCta,
        primaryContainer = surfaceSelectionTint,
        onPrimaryContainer = accentPeriwinkle,
        secondary = accentSecondary,
        onSecondary = inkOnPrimaryCta,
        secondaryContainer = surfaceElevated,
        onSecondaryContainer = inkLabel,
        tertiary = statusWaiting,
        onTertiary = inkOnAmberCta,
        tertiaryContainer = surfaceAmberTint,
        onTertiaryContainer = statusWaiting,
        error = statusError,
        onError = inkOnPrimaryCta,
        errorContainer = surfaceDiffRemove,
        onErrorContainer = statusError,
        background = canvasObsidian,
        onBackground = inkReading,
        surface = canvasObsidian,
        onSurface = inkReading,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = canvasObsidian,
        surfaceContainerLow = surfaceObsidian,
        surfaceContainer = surfaceCard,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfacePopover,
        outline = inkMuted,
        outlineVariant = cardBorder,
    )
} else {
    lightColorScheme(
        primary = accentPeriwinkle,
        onPrimary = inkOnPrimaryCta,
        primaryContainer = surfaceSelectionTint,
        onPrimaryContainer = accentPeriwinkle,
        secondary = accentSecondary,
        onSecondary = inkOnPrimaryCta,
        secondaryContainer = surfaceElevated,
        onSecondaryContainer = inkLabel,
        tertiary = statusWaiting,
        onTertiary = inkOnAmberCta,
        tertiaryContainer = surfaceAmberTint,
        onTertiaryContainer = statusWaiting,
        error = statusError,
        onError = inkOnPrimaryCta,
        errorContainer = surfaceDiffRemove,
        onErrorContainer = statusError,
        background = canvasObsidian,
        onBackground = inkReading,
        surface = canvasObsidian,
        onSurface = inkReading,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = surfaceCard,
        surfaceContainerLow = surfaceSheet,
        surfaceContainer = surfaceCard,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceActiveTab,
        outline = inkMuted,
        outlineVariant = cardBorder,
    )
}

@Composable
fun AntigravityTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    useDynamicColor: Boolean = false,
    language: dev.antigravity.shared.model.AppLanguage = dev.antigravity.shared.model.AppLanguage.ENGLISH,
    content: @Composable () -> Unit,
) {
    val extendedColors = AntigravityDesignTokens.extendedColors(darkTheme = darkTheme)

    val designProfile = AntigravityDesignProfile.forSdkInt()

    val colorScheme = if (useDynamicColor && designProfile.supportsDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val dynamicScheme = if (darkTheme) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
        // Keep semantic error & approval roles consistent while adopting Material You surfaces/accents
        dynamicScheme.copy(
            error = extendedColors.statusError,
            tertiary = extendedColors.statusWaiting,
        )
    } else {
        extendedColors.toMaterialColorScheme()
    }

    CompositionLocalProvider(
        LocalAntigravityColors provides extendedColors,
        LocalAntigravityDesignProfile provides designProfile,
        LocalAppLanguage provides language,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AntigravityTypography,
            shapes = AntigravityShapes,
            content = content,
        )
    }
}
