package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.shared.model.ParsedUserPrompt
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.UserPromptCapsuleParser
import dev.antigravity.shared.model.UserPromptInlineSegment

internal data class PromptCapsuleVisualColors(
    val fill: Color,
    val border: Color,
    val foreground: Color,
    val iconTint: Color,
)

internal fun resolvePromptCapsuleColors(
    kind: PromptCapsuleKind,
    colors: AntigravityExtendedColors,
): PromptCapsuleVisualColors {
    return if (kind.isSlashStyle) {
        if (colors.isDark) {
            PromptCapsuleVisualColors(
                fill = Color(0xFF8DB8FF).copy(alpha = 0.16f),
                border = Color(0xFF8DB8FF).copy(alpha = 0.34f),
                foreground = Color(0xFF9EC3FF),
                iconTint = Color(0xFF8DB8FF),
            )
        } else {
            PromptCapsuleVisualColors(
                fill = Color(0xFF2F66E8).copy(alpha = 0.11f),
                border = Color(0xFF2F66E8).copy(alpha = 0.25f),
                foreground = Color(0xFF1E52CC),
                iconTint = Color(0xFF2F66E8),
            )
        }
    } else {
        val iconTint = when (kind) {
            PromptCapsuleKind.CONVERSATION,
            PromptCapsuleKind.RULE,
            PromptCapsuleKind.PLUGIN,
            -> colors.accentPeriwinkle
            else -> colors.inkSecondary
        }
        if (colors.isDark) {
            PromptCapsuleVisualColors(
                fill = Color.White.copy(alpha = 0.085f),
                border = Color.White.copy(alpha = 0.13f),
                foreground = Color(0xFFE6E9F0),
                iconTint = iconTint,
            )
        } else {
            PromptCapsuleVisualColors(
                fill = Color.White.copy(alpha = 0.88f),
                border = Color.Black.copy(alpha = 0.09f),
                foreground = Color(0xFF1E222D),
                iconTint = iconTint,
            )
        }
    }
}

internal fun promptCapsuleIcon(kind: PromptCapsuleKind): ImageVector? = when (kind) {
    PromptCapsuleKind.SLASH_COMMAND -> null
    PromptCapsuleKind.SKILL -> Icons.Rounded.AutoAwesome
    PromptCapsuleKind.CONVERSATION -> Icons.Rounded.ChatBubbleOutline
    PromptCapsuleKind.FILE -> Icons.Rounded.Description
    PromptCapsuleKind.FOLDER -> Icons.Rounded.Folder
    PromptCapsuleKind.RULE -> Icons.Rounded.Gavel
    PromptCapsuleKind.PLUGIN -> Icons.Rounded.Extension
    PromptCapsuleKind.TERMINAL -> Icons.Rounded.Terminal
    PromptCapsuleKind.MENTION -> Icons.Rounded.AlternateEmail
}

/**
 * Reusable capsule pill used for remaining (non-inline) bubble context chips and composer chips.
 */
@Composable
internal fun PromptCapsuleChip(
    capsule: PromptCapsule,
    modifier: Modifier = Modifier,
    isBinaryAttachment: Boolean = false,
    onRemove: (() -> Unit)? = null,
    removeContentDescription: String? = null,
) {
    val colors = LocalAntigravityColors.current
    val palette = resolvePromptCapsuleColors(capsule.kind, colors)
    val leadingIcon = if (isBinaryAttachment) Icons.Rounded.AttachFile else promptCapsuleIcon(capsule.kind)
    val iconTint = if (isBinaryAttachment) colors.accentPeriwinkle else palette.iconTint

    Surface(
        shape = CircleShape,
        color = palette.fill,
        border = BorderStroke(0.9.dp, palette.border),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (leadingIcon != null) 8.dp else 10.dp,
                end = if (onRemove != null) 8.dp else 10.dp,
                top = if (onRemove != null) 5.dp else 4.dp,
                bottom = if (onRemove != null) 5.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(12.5.dp),
                )
            }
            Text(
                text = capsule.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (onRemove != null) 12.5.sp else 12.sp,
                    fontWeight = if (capsule.kind.isSlashStyle) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onRemove != null) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = removeContentDescription ?: "Remove ${capsule.label}",
                    tint = if (capsule.kind.isSlashStyle) {
                        palette.foreground.copy(alpha = 0.75f)
                    } else {
                        colors.inkMuted
                    },
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRemove),
                )
            }
        }
    }
}

/**
 * Renders a user prompt containing inline `/` slash command and `@` mention capsules natively
 * inside wrapping multi-line Compose [Text] via [InlineTextContent] with exact measured pill widths.
 */
@Composable
internal fun UserPromptInlineText(
    parsed: ParsedUserPrompt,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 15.5.sp,
        lineHeight = 26.sp,
    )
    val slashTextStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 16.sp,
    )
    val mentionTextStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp,
    )

    val (annotated, inlineContent) = remember(parsed, colors.isDark, density.density, density.fontScale) {
        val contentMap = LinkedHashMap<String, InlineTextContent>()
        val built = buildAnnotatedString {
            var capsuleIndex = 0
            for (seg in parsed.segments) {
                when (seg) {
                    is UserPromptInlineSegment.Text -> append(seg.value)
                    is UserPromptInlineSegment.Capsule -> {
                        val capsule = seg.capsule
                        val id = "prompt-capsule-$capsuleIndex"
                        capsuleIndex += 1
                        val altText = if (capsule.kind == PromptCapsuleKind.SLASH_COMMAND) {
                            capsule.label
                        } else {
                            "@${capsule.label}"
                        }
                        appendInlineContent(id = id, alternateText = altText)

                        val icon = promptCapsuleIcon(capsule.kind)
                        val pillStyle: TextStyle = if (capsule.kind.isSlashStyle) slashTextStyle else mentionTextStyle
                        val measured = textMeasurer.measure(
                            text = capsule.label,
                            style = pillStyle,
                            maxLines = 1,
                        )
                        val maxPillWidthPx = with(density) { 240.dp.toPx() }
                        val outerHorizontalPx = with(density) { 4.dp.toPx() } // 2.dp breathing margin on each side
                        val outerVerticalPx = with(density) { 3.dp.toPx() }   // 1.5.dp breathing margin top & bottom
                        val iconExtraPx = with(density) { if (icon != null) (12.dp + 4.dp).toPx() else 0f }
                        val horizontalPaddingPx = with(density) {
                            (if (icon != null) 7.dp else 8.5.dp).toPx() + 8.5.dp.toPx()
                        }
                        // Add a tiny safety cushion (+3dp) so font rendering differences never trigger premature ellipsis
                        val rawWidthPx = measured.size.width + iconExtraPx + horizontalPaddingPx + outerHorizontalPx + with(density) { 3.dp.toPx() }
                        val clampedWidthPx = rawWidthPx.coerceAtMost(maxPillWidthPx)
                        val pillHeightPx = maxOf(
                            measured.size.height + with(density) { 5.5.dp.toPx() },
                            with(density) { 21.5.dp.toPx() },
                        ) + outerVerticalPx

                        val widthSp = with(density) { clampedWidthPx.toSp() }
                        val heightSp = with(density) { pillHeightPx.toSp() }

                        contentMap[id] = InlineTextContent(
                            placeholder = Placeholder(
                                width = widthSp,
                                height = heightSp,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                            ),
                        ) {
                            val liveColors = LocalAntigravityColors.current
                            val palette = resolvePromptCapsuleColors(capsule.kind, liveColors)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 2.dp, vertical = 1.5.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.fill,
                                    border = BorderStroke(0.85.dp, palette.border),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(
                                                start = if (icon != null) 6.5.dp else 8.dp,
                                                end = 8.dp,
                                            ),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (icon != null) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = palette.iconTint,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                            Text(
                                                text = capsule.label,
                                                style = pillStyle,
                                                color = palette.foreground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        built to contentMap
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = bodyStyle,
        color = colors.inkReading,
        modifier = modifier.semantics {
            contentDescription = parsed.accessibilityText
        },
    )
}

/**
 * Lightweight 1:1 [VisualTransformation] that accent-styles leading `/command` tokens in the
 * composer `BasicTextField` without modifying character indices or interfering with CJK IME input.
 */
internal class SlashCommandHighlightVisualTransformation(
    private val accentColor: Color,
    private val chipBgColor: Color,
) : VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): TransformedText {
        val raw = text.text
        val ranges = UserPromptCapsuleParser.leadingSlashCommandRanges(raw)
        if (ranges.isEmpty()) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val styled = buildAnnotatedString {
            append(raw)
            for (range in ranges) {
                addStyle(
                    style = SpanStyle(
                        color = accentColor,
                        fontWeight = FontWeight.SemiBold,
                        background = chipBgColor,
                    ),
                    start = range.first,
                    end = range.last + 1,
                )
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlashCommandHighlightVisualTransformation) return false
        return accentColor == other.accentColor && chipBgColor == other.chipBgColor
    }

    override fun hashCode(): Int = 31 * accentColor.hashCode() + chipBgColor.hashCode()
}
