package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr

/**
 * Reusable native Material 3 navigation back button for pushed secondary screens.
 *
 * Follows Material 3 Top App Bar guidelines:
 * - Guaranteed `48dp × 48dp` minimum touch target ([AntigravityDesignTokens.MinTouchTarget])
 * - Native circular Material 3 [IconButton] state layer and ripple
 * - RTL-mirrored `24dp` [Icons.AutoMirrored.Rounded.ArrowBack] tinted in `onSurface`
 */
@Composable
fun AntigravityBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = tr("Back", "返回"),
    tint: Color = LocalAntigravityColors.current.inkReading,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(
            minWidth = AntigravityDesignTokens.MinTouchTarget,
            minHeight = AntigravityDesignTokens.MinTouchTarget,
        ),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}
