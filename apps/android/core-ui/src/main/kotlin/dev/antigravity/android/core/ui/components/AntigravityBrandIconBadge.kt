package dev.antigravity.android.core.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared Pocket AGY rounded brand icon tile used across Welcome hero, Settings About card,
 * and secondary in-app surfaces so all icon badges stay visually consistent with `assets/brand/`.
 */
@Composable
fun AntigravityBrandIconBadge(
    @DrawableRes iconResId: Int,
    size: Dp,
    cornerRadius: Dp,
    surfaceColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 0.dp,
    contentDescription: String = "Pocket AGY",
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier.size(size),
        shape = shape,
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = shadowElevation,
    ) {
        Image(
            painter = painterResource(id = iconResId),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(shape),
        )
    }
}

/**
 * Shared monochrome brand glyph rendered from the single-source-of-truth `ic_stat_brand`
 * vector drawable (used in notifications, Live Updates cards, and compact badges).
 */
@Composable
fun AntigravityBrandStatusGlyph(
    @DrawableRes iconResId: Int,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Icon(
        painter = painterResource(id = iconResId),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}
