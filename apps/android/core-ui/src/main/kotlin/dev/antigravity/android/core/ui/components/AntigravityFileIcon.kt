package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.shared.model.FileTypeIconKind
import dev.antigravity.shared.model.FileTypeIconResolver

/**
 * Adaptive Light & Dark file/language icon badge with 1:1 parity against iOS `AntigravityFileIconView`.
 *
 * Reads [LocalAntigravityColors] (`isDark`) so in-app theme overrides and system light/dark
 * switches always render WCAG-verified foreground/tile contrast.
 */
@Composable
fun AntigravityFileIcon(
    path: String,
    modifier: Modifier = Modifier,
    isDirectory: Boolean = false,
    size: Dp = 18.dp,
) {
    val kind = remember(path, isDirectory) {
        FileTypeIconResolver.resolve(path, isDirectory = isDirectory)
    }
    AntigravityFileIcon(
        kind = kind,
        modifier = modifier,
        size = size,
    )
}

@Composable
fun AntigravityFileIcon(
    kind: FileTypeIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val colors = LocalAntigravityColors.current
    val rgb = if (colors.isDark) kind.darkColorRgb else kind.lightColorRgb
    val accentColor = remember(rgb) { Color(0xFF000000L or rgb) }

    val fillAlpha = if (colors.isDark) {
        if (kind == FileTypeIconKind.GENERIC) 0.12f else 0.16f
    } else {
        if (kind == FileTypeIconKind.GENERIC) 0.08f else 0.11f
    }
    val borderAlpha = if (colors.isDark) {
        if (kind == FileTypeIconKind.GENERIC) 0.22f else 0.28f
    } else {
        if (kind == FileTypeIconKind.GENERIC) 0.18f else 0.24f
    }
    val cornerRadius = (size.value * 0.25f).coerceAtLeast(3.5f).dp
    val density = LocalDensity.current

    Surface(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
        shape = RoundedCornerShape(cornerRadius),
        color = accentColor.copy(alpha = fillAlpha),
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = borderAlpha)),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val label = kind.badgeLabel
            if (label != null) {
                val scale = when (label.length) {
                    1 -> 0.56f
                    2 -> 0.44f
                    else -> 0.33f
                }
                // Keep badge typography strictly proportional to the fixed icon tile even under large font scales.
                val glyphFontSize = with(density) { (size.value * scale).coerceAtLeast(5.5f).dp.toSp() }
                val letterSpacing = when {
                    label.length >= 3 -> (-0.4).sp
                    label.length == 2 -> (-0.15).sp
                    else -> 0.sp
                }
                Text(
                    text = label,
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = glyphFontSize,
                        lineHeight = glyphFontSize,
                        letterSpacing = letterSpacing,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    modifier = Modifier.padding(horizontal = 1.dp),
                )
            } else {
                Icon(
                    imageVector = kind.toMaterialSymbol(),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size((size.value * 0.58f).coerceAtLeast(10f).dp),
                )
            }
        }
    }
}

private fun FileTypeIconKind.toMaterialSymbol(): ImageVector = when (this) {
    FileTypeIconKind.SQL -> Icons.Rounded.Storage
    FileTypeIconKind.DOCKER -> Icons.Rounded.Inventory2
    FileTypeIconKind.GIT -> Icons.Rounded.AccountTree
    FileTypeIconKind.BUILD -> Icons.Rounded.Build
    FileTypeIconKind.ENV -> Icons.Rounded.VpnKey
    FileTypeIconKind.LOCKFILE -> Icons.Rounded.Lock
    FileTypeIconKind.CONFIG -> Icons.Rounded.Tune
    FileTypeIconKind.CSV -> Icons.Rounded.TableChart
    FileTypeIconKind.IMAGE -> Icons.Rounded.Image
    FileTypeIconKind.VIDEO -> Icons.Rounded.Movie
    FileTypeIconKind.AUDIO -> Icons.Rounded.GraphicEq
    FileTypeIconKind.ARCHIVE -> Icons.Rounded.FolderZip
    FileTypeIconKind.DIFF -> Icons.Rounded.Difference
    FileTypeIconKind.LICENSE -> Icons.Rounded.Verified
    FileTypeIconKind.FOLDER -> Icons.Rounded.Folder
    else -> Icons.Rounded.Description
}
