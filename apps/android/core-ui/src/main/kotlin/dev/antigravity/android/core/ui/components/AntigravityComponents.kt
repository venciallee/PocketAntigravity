package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownAlertKind
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.markdown.MarkdownDesktopOnlyLinkKind
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.markdown.MarkdownInline
import dev.antigravity.shared.markdown.MarkdownListMarker
import dev.antigravity.shared.markdown.MarkdownTableAlignment
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ResolvedEmbedResource

/**
 * Resolves the locked semantic status color for a KMP [CortexStepStatus].
 */
fun AntigravityExtendedColors.statusColorFor(status: CortexStepStatus): Color = when (status) {
    CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> statusRunning
    CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> statusWaiting
    CortexStepStatus.DONE -> statusDone
    CortexStepStatus.ERROR -> statusError
    CortexStepStatus.CANCELLED, CortexStepStatus.UNSPECIFIED -> inkMuted
}

/**
 * Material 3 tonal surface container card with crisp 1dp border matching Antigravity UE cards.
 */
@Composable
fun AntigravitySurfaceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalAntigravityColors.current.surfaceCard,
    borderColor: Color = LocalAntigravityColors.current.cardBorder,
    cornerRadius: Dp = AntigravityDesignTokens.CardCornerRadius,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val border = BorderStroke(1.dp, borderColor)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget),
            shape = shape,
            color = containerColor,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * Circular semantic status indicator dot with optional soft halo glow.
 */
@Composable
fun StatusDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    glow: Boolean = false,
) {
    if (glow) {
        Box(
            modifier = modifier
                .size(size + 6.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * Convenience [StatusDot] overload bound directly to [CortexStepStatus].
 */
@Composable
fun StatusDot(
    status: CortexStepStatus,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    glow: Boolean = status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.WAITING,
) {
    val colors = LocalAntigravityColors.current
    StatusDot(
        color = colors.statusColorFor(status),
        modifier = modifier,
        size = size,
        glow = glow,
    )
}

/**
 * Monospace `+additions -deletions` diff counter badge rendered in locked Emerald & Coral hues.
 */
@Composable
fun DiffCounterBadge(
    additions: Int,
    deletions: Int,
    modifier: Modifier = Modifier,
    showBackground: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalAntigravityColors.current
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(
                horizontal = if (showBackground) 10.dp else 0.dp,
                vertical = if (showBackground) 5.dp else 0.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = "+${additions.coerceAtLeast(0)}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = colors.statusDone,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "-${deletions.coerceAtLeast(0)}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = colors.statusError,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    if (!showBackground && onClick == null) {
        Box(modifier = modifier) { content() }
        return
    }

    val shape = RoundedCornerShape(AntigravityDesignTokens.PillCornerRadius)
    val bg = if (showBackground) colors.surfacePill else Color.Transparent
    val border = if (showBackground) BorderStroke(1.dp, colors.cardBorder) else null
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = bg,
            border = border,
        ) {
            content()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = bg,
            border = border,
        ) {
            content()
        }
    }
}

/**
 * Segmented progress bar aligned with UE07 Task cards and UE13 Android 16 Live Update segments.
 */
@Composable
fun SevenSegmentProgressBar(
    completedCount: Int,
    totalCount: Int,
    hasWaitingStep: Boolean = false,
    modifier: Modifier = Modifier,
    segmentHeight: Dp = 6.dp,
    segmentSpacing: Dp = 4.dp,
) {
    val colors = LocalAntigravityColors.current
    val segments = totalCount.coerceIn(1, 12)
    val clampedCompleted = completedCount.coerceIn(0, segments)
    val allComplete = clampedCompleted >= segments && !hasWaitingStep

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(segmentSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until segments) {
            val segmentColor = when {
                allComplete -> colors.statusDone
                index < clampedCompleted -> colors.statusRunning
                index == clampedCompleted && hasWaitingStep -> colors.statusWaiting
                index == clampedCompleted && clampedCompleted < segments -> colors.statusRunning.copy(alpha = 0.45f)
                else -> colors.ringTrack
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(segmentHeight)
                    .clip(RoundedCornerShape(100.dp))
                    .background(segmentColor),
            )
        }
    }
}

/**
 * Uppercase tracked section header label (`PINNED`, `PROJECTS`, `SCHEDULED`, `THIS PROJECT`).
 */
@Composable
fun SectionHeaderLabel(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.9.sp,
            ),
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted,
                maxLines = 1,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

/**
 * Rounded Antigravity filter/metadata/action pill chip honoring 48dp interactive target rules.
 */
@Composable
fun AntigravityChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    leadingIcon: ImageVector? = null,
    leadingDotColor: Color? = null,
    badgeCount: Int? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalAntigravityColors.current
    val resolvedContainer = containerColor ?: if (selected) colors.pillActiveBackground else colors.surfacePill
    val resolvedContent = contentColor ?: if (selected) colors.pillActiveForeground else colors.inkLabel
    val resolvedBorder = borderColor ?: if (selected) Color.Transparent else colors.cardBorder
    val shape = RoundedCornerShape(AntigravityDesignTokens.PillCornerRadius)

    val inner: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingDotColor != null) {
                StatusDot(color = leadingDotColor, size = 7.dp)
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = resolvedContent,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = resolvedContent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (badgeCount != null && badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(
                            if (selected) resolvedContent.copy(alpha = 0.16f) else colors.surfaceElevated,
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = resolvedContent,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = resolvedContainer,
            border = if (resolvedBorder != Color.Transparent) BorderStroke(1.dp, resolvedBorder) else null,
        ) {
            inner()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = resolvedContainer,
            border = if (resolvedBorder != Color.Transparent) BorderStroke(1.dp, resolvedBorder) else null,
        ) {
            inner()
        }
    }
}

/**
 * TopAppBar Host Switcher Pill (`UE01`) displaying active Mac/Cloud host name, live reachability dot,
 * and dropdown chevron with guaranteed >= 48dp minimum touch target.
 */
@Composable
fun HostSwitcherPill(
    hostName: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
    isCloud: Boolean = false,
    subtitle: String? = null,
    onClick: () -> Unit = {},
) {
    val colors = LocalAntigravityColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget),
        shape = RoundedCornerShape(AntigravityDesignTokens.PillCornerRadius),
        color = colors.surfacePill,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(
                color = if (isOnline) colors.statusDone else colors.statusWaiting,
                size = 8.dp,
                glow = isOnline,
            )
            Icon(
                imageVector = if (isCloud) Icons.Rounded.Cloud else Icons.Rounded.Computer,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
            Column(
                modifier = Modifier.widthIn(max = 176.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = hostName,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = tr("Switch host", "切换主机"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private object MarkdownAstLruCache {
    private const val MAX_ENTRIES = 256
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, List<MarkdownBlock>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean =
            size > MAX_ENTRIES
    }

    fun parseCached(markdown: String): List<MarkdownBlock> {
        synchronized(lock) {
            cache[markdown]?.let { return it }
        }
        val parsed = AntigravityMarkdownParser.parse(markdown)
        synchronized(lock) {
            cache[markdown] = parsed
        }
        return parsed
    }
}

/**
 * Convenience overload parsing raw Markdown via KMP [AntigravityMarkdownParser] before rendering,
 * backed by a process-wide bounded LRU AST cache so `LazyColumn` recycles and re-entries are O(1).
 */
@Composable
fun MarkdownContentView(
    markdown: String,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val blocks = remember(markdown) { MarkdownAstLruCache.parseCached(markdown) }
    MarkdownContentView(
        blocks = blocks,
        modifier = modifier,
        onLinkClick = onLinkClick,
    )
}

/**
 * Native Jetpack Compose renderer for the KMP [MarkdownBlock] / [MarkdownInline] AST.
 * Supports headings, rich inline paragraphs (bold/italic/code/strikethrough/underline/highlight/
 * sup/sub/kbd/links/math/footnotes), syntax-framed code blocks, blockquotes & GitHub alerts
 * (`NOTE`/`TIP`/`IMPORTANT`/`WARNING`/`CAUTION`), bullet/ordered/task lists, horizontally scrollable
 * tables, YAML frontmatter pills, Mermaid/embed/plugin/image preview cards, details accordions,
 * carousels, and horizontal rules.
 */
@Composable
fun MarkdownContentView(
    blocks: List<MarkdownBlock>,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
    isBlockquote: Boolean = false,
) {
    var inspectedArtifactUri by remember { mutableStateOf<String?>(null) }
    var desktopOnlyLinkNotice by remember { mutableStateOf<MarkdownDesktopOnlyLinkKind?>(null) }
    val embedResolver = LocalEmbedResourceResolver.current
    val uriHandler = LocalUriHandler.current
    val colors = LocalAntigravityColors.current
    val language = LocalAppLanguage.current

    inspectedArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { inspectedArtifactUri = null },
        )
    }

    desktopOnlyLinkNotice?.let { kind ->
        AlertDialog(
            onDismissRequest = { desktopOnlyLinkNotice = null },
            modifier = Modifier.testTag("dialog-desktop-only-link"),
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.inkReading,
            textContentColor = colors.inkSecondary,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                )
            },
            title = {
                Text(
                    text = kind.alertTitle(language),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = kind.alertMessage(language),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { desktopOnlyLinkNotice = null },
                    modifier = Modifier.testTag("btn-desktop-only-link-ok"),
                ) {
                    Text(tr("OK", "知道了"))
                }
            },
        )
    }

    val effectiveLinkClick: (String, String?) -> Unit = remember(onLinkClick, embedResolver, uriHandler) {
        { target, label ->
            val trimmed = target.trim()
            val desktopKind = MarkdownDesktopOnlyLinkKind.detect(trimmed, label)
            if (desktopKind != null) {
                desktopOnlyLinkNotice = desktopKind
            } else if (embedResolver != null && dev.antigravity.shared.model.ResolvedEmbedResource.isPreviewableArtifactPath(trimmed)) {
                inspectedArtifactUri = trimmed
            } else if (onLinkClick != null) {
                onLinkClick(target)
            } else {
                val lower = trimmed.lowercase()
                if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                    runCatching { uriHandler.openUri(trimmed) }
                }
            }
        }
    }

    MarkdownBlockList(
        blocks = blocks,
        modifier = modifier,
        onLinkClick = effectiveLinkClick,
        isBlockquote = isBlockquote,
    )
}

@Composable
private fun MarkdownBlockList(
    blocks: List<MarkdownBlock>,
    modifier: Modifier = Modifier,
    onLinkClick: (String, String?) -> Unit,
    isBlockquote: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                val prev = blocks[index - 1]
                val gap = when {
                    prev is MarkdownBlock.ListItem && block is MarkdownBlock.ListItem -> if (isBlockquote) 4.dp else 6.dp
                    prev is MarkdownBlock.Heading -> if (isBlockquote) 4.dp else 6.dp
                    block is MarkdownBlock.Heading -> if (block.level <= 2) 16.dp else 13.dp
                    else -> if (isBlockquote) 6.dp else 10.dp
                }
                Spacer(modifier = Modifier.height(gap))
            }
            MarkdownBlockItem(
                block = block,
                onLinkClick = onLinkClick,
                isBlockquote = isBlockquote,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkdownBlockItem(
    block: MarkdownBlock,
    onLinkClick: (String, String?) -> Unit,
    isBlockquote: Boolean = false,
) {
    val colors = LocalAntigravityColors.current
    val bodyStyle = if (isBlockquote) {
        MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp)
    } else {
        MaterialTheme.typography.bodyLarge
    }
    val bodyColor = if (isBlockquote) colors.inkLabel else colors.inkReading
    val inlineCodeSize = scaledInlineCodeFontSize(bodyStyle)
    when (block) {
        is MarkdownBlock.Frontmatter -> {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                block.entries.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfacePill,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${entry.key}:",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                            )
                            Text(
                                text = entry.value,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkLabel,
                            )
                        }
                    }
                }
            }
        }

        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                3 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            }
            val codeSize = scaledInlineCodeFontSize(style)
            val annotated = buildInlineAnnotatedString(block.inlines, colors, onLinkClick, codeFontSize = codeSize)
            MarkdownRichText(
                text = annotated,
                style = style,
                color = colors.inkReading,
            )
        }

        is MarkdownBlock.Paragraph -> {
            val annotated = buildInlineAnnotatedString(block.inlines, colors, onLinkClick, codeFontSize = inlineCodeSize)
            MarkdownRichText(
                text = annotated,
                style = bodyStyle,
                color = bodyColor,
            )
        }

        is MarkdownBlock.CodeBlock -> {
            if (block.isMermaidDiagram) {
                MermaidPreviewCard(source = block.code)
            } else {
                CodeBlockCard(
                    language = block.language,
                    code = block.code,
                )
            }
        }

        is MarkdownBlock.ListItem -> {
            val clampedIndent = block.indentLevel.coerceIn(0, 5)
            val indentDp = (clampedIndent * 16).dp
            val isCompletedTask = (block.marker as? MarkdownListMarker.Task)?.checked == true
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = indentDp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val marker = block.marker) {
                    MarkdownListMarker.Bullet -> {
                        MarkdownBulletMarker(
                            indentLevel = clampedIndent,
                            colors = colors,
                            lineHeightDp = if (isBlockquote) 22.dp else 24.dp,
                        )
                    }

                    is MarkdownListMarker.Ordered -> {
                        Text(
                            text = "${marker.number}.",
                            style = bodyStyle.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.defaultMinSize(minWidth = 20.dp),
                            textAlign = TextAlign.End,
                        )
                    }

                    is MarkdownListMarker.Task -> {
                        Icon(
                            imageVector = if (marker.checked) {
                                Icons.Rounded.CheckBox
                            } else {
                                Icons.Rounded.CheckBoxOutlineBlank
                            },
                            contentDescription = if (marker.checked) "Completed" else "Incomplete",
                            tint = if (marker.checked) colors.statusDone else colors.inkSecondary,
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .size(18.dp),
                        )
                    }
                }
                val annotated = buildInlineAnnotatedString(block.inlines, colors, onLinkClick, codeFontSize = inlineCodeSize)
                MarkdownRichText(
                    text = annotated,
                    style = bodyStyle,
                    color = if (isCompletedTask) colors.inkSecondary else bodyColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is MarkdownBlock.Blockquote -> {
            val alert = block.alert
            if (alert != null) {
                val accent = when (alert) {
                    MarkdownAlertKind.NOTE -> colors.accentPeriwinkle
                    MarkdownAlertKind.TIP -> colors.statusDone
                    MarkdownAlertKind.IMPORTANT -> colors.syntaxKeyword
                    MarkdownAlertKind.WARNING -> colors.statusWaiting
                    MarkdownAlertKind.CAUTION -> colors.statusError
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = if (colors.isDark) 0.11f else 0.08f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                drawRoundRect(
                                    color = accent,
                                    topLeft = Offset.Zero,
                                    size = Size(3.5.dp.toPx(), size.height),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                )
                            }
                            .padding(start = 14.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = alert.semanticIcon.toMaterialIcon(),
                                contentDescription = alert.displayTitle,
                                tint = accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = alert.displayTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = accent,
                            )
                        }
                        MarkdownBlockList(
                            blocks = block.blocks,
                            onLinkClick = onLinkClick,
                            isBlockquote = true,
                        )
                    }
                }
            } else {
                val barColor = colors.accentPeriwinkle.copy(alpha = 0.45f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val verticalInset = 2.dp.toPx()
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(0f, verticalInset),
                                size = Size(3.dp.toPx(), (size.height - verticalInset * 2f).coerceAtLeast(1f)),
                                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                            )
                        }
                        .padding(start = 13.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    MarkdownBlockList(
                        blocks = block.blocks,
                        onLinkClick = onLinkClick,
                        isBlockquote = true,
                    )
                }
            }
        }

        is MarkdownBlock.Table -> {
            MarkdownTableCard(
                table = block,
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.ThematicBreak -> {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                thickness = 1.dp,
                color = colors.subtleDivider,
            )
        }

        is MarkdownBlock.MathBlock -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceCodeBlock,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = block.latex,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontStyle = FontStyle.Italic,
                        ),
                        color = colors.inkInlineCode,
                    )
                }
            }
        }

        is MarkdownBlock.AgentEmbed -> {
            val title = AntigravityMarkdownParser.humanReadableEmbedTitle(block.src, block.title)
            if (block.kind == MarkdownEmbedKind.IMAGE && !block.isStreamingIncomplete) {
                MarkdownInlineImageCard(
                    id = "embed-${block.id}",
                    src = block.src,
                    caption = title,
                    onFallbackClick = { onLinkClick(block.src, title) },
                )
            } else {
                MarkdownAgentEmbedCard(
                    src = block.src,
                    explicitTitle = block.title,
                    kind = block.kind,
                    isStreamingIncomplete = block.isStreamingIncomplete,
                )
            }
        }

        is MarkdownBlock.PluginCard -> {
            AntigravitySurfaceCard(
                containerColor = colors.surfaceCard,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = tr("Plugin", "插件"),
                        tint = colors.accentPeriwinkle,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = block.title?.takeIf { it.isNotBlank() } ?: block.catalogId,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.inkReading,
                        )
                        Text(
                            text = tr("Plugin · ${block.catalogId}", "插件 · ${block.catalogId}"),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted,
                        )
                    }
                }
            }
        }

        is MarkdownBlock.Image -> {
            val label = block.title?.takeIf { it.isNotBlank() }
                ?: block.alt.takeIf { it.isNotBlank() }
                ?: block.src.substringBefore('?').substringAfterLast('/').ifBlank { block.src }
            MarkdownInlineImageCard(
                id = "md-img-${block.id}",
                src = block.src,
                caption = label,
                onFallbackClick = { onLinkClick(block.src, label) },
            )
        }

        is MarkdownBlock.Details -> {
            var expanded by remember(block.id) { mutableStateOf(block.isOpenByDefault) }
            val summaryText = buildInlineAnnotatedString(block.summary, colors, onLinkClick)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceSubtleBox,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) tr("Collapse", "收起") else tr("Expand", "展开"),
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        MarkdownRichText(
                            text = summaryText,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.inkLabel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (expanded && block.blocks.isNotEmpty()) {
                        HorizontalDivider(color = colors.subtleDivider)
                        Box(modifier = Modifier.padding(12.dp)) {
                            MarkdownBlockList(
                                blocks = block.blocks,
                                onLinkClick = onLinkClick,
                            )
                        }
                    }
                }
            }
        }

        is MarkdownBlock.Carousel -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                block.slides.forEach { slideBlocks ->
                    AntigravitySurfaceCard(
                        modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
                        containerColor = colors.surfaceSubtleBox,
                        cornerRadius = 14.dp,
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        MarkdownBlockList(
                            blocks = slideBlocks,
                            onLinkClick = onLinkClick,
                        )
                    }
                }
            }
        }

        is MarkdownBlock.Mermaid -> {
            MermaidPreviewCard(source = block.source)
        }

        is MarkdownBlock.FootnoteSection -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HorizontalDivider(color = colors.subtleDivider)
                block.items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "[${item.label}]",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentPeriwinkle,
                        )
                        MarkdownRichText(
                            text = buildInlineAnnotatedString(item.inlines, colors, onLinkClick, codeFontSize = 11.5.sp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String?,
    code: String,
) {
    val colors = LocalAntigravityColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCodeBlock,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = language?.takeIf { it.isNotBlank() }?.lowercase() ?: "code",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkSecondary,
                )
            }
            HorizontalDivider(color = colors.subtleDivider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = code.trimEnd('\n'),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 19.sp,
                    ),
                    color = colors.inkLabel,
                )
            }
        }
    }
}

@Composable
private fun MermaidPreviewCard(source: String) {
    val colors = LocalAntigravityColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCodeBlock,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSelectionTint.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = tr("Mermaid Diagram", "Mermaid 图表"),
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = tr("Mermaid Diagram", "Mermaid 图表"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.inkLabel,
                )
            }
            HorizontalDivider(color = colors.subtleDivider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = source.trim(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = colors.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    table: MarkdownBlock.Table,
    onLinkClick: (String, String?) -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val columnCount = maxOf(
        table.headers.size,
        table.rows.maxOfOrNull { it.size } ?: 0,
    ).coerceAtLeast(1)

    val headerStyle = MaterialTheme.typography.titleSmall.copy(
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val cellStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
    )
    val tableCodeFontSize = 11.8.sp
    val cellHorizontalPadding = 12.dp
    val minColContentWidth = 36.dp
    val maxColContentWidth = 260.dp

    val headerTexts = remember(table.headers, colors, onLinkClick) {
        List(columnCount) { col ->
            buildInlineAnnotatedString(
                table.headers.getOrNull(col).orEmpty(),
                colors,
                onLinkClick,
                codeFontSize = tableCodeFontSize,
            )
        }
    }
    val rowTexts = remember(table.rows, colors, onLinkClick) {
        table.rows.map { rowCells ->
            List(columnCount) { col ->
                buildInlineAnnotatedString(
                    rowCells.getOrNull(col).orEmpty(),
                    colors,
                    onLinkClick,
                    codeFontSize = tableCodeFontSize,
                )
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown-table-card"),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val availableCardWidth = maxWidth
            val horizontalPadPerCol = cellHorizontalPadding * 2

            val naturalContentWidths = remember(
                headerTexts,
                rowTexts,
                headerStyle,
                cellStyle,
                density,
            ) {
                val sampleRows = rowTexts.take(40)
                val pillOutsetMarginDp = 8.dp
                List(columnCount) { col ->
                    var maxW = minColContentWidth
                    if (table.headers.isNotEmpty() && headerTexts[col].isNotEmpty()) {
                        val measuredPx = measureTableCellNaturalWidthPx(
                            textMeasurer = textMeasurer,
                            text = headerTexts[col],
                            style = headerStyle,
                        )
                        val measuredDp = with(density) { ceil(measuredPx).toDp() } + pillOutsetMarginDp
                        if (measuredDp > maxW) maxW = measuredDp
                    }
                    for (row in sampleRows) {
                        val cellText = row[col]
                        if (cellText.isNotEmpty()) {
                            val measuredPx = measureTableCellNaturalWidthPx(
                                textMeasurer = textMeasurer,
                                text = cellText,
                                style = cellStyle,
                            )
                            val measuredDp = with(density) { ceil(measuredPx).toDp() } + pillOutsetMarginDp
                            if (measuredDp > maxW) maxW = measuredDp
                        }
                    }
                    maxW.coerceIn(minColContentWidth, maxColContentWidth)
                }
            }

            val columnWidths = remember(naturalContentWidths, availableCardWidth) {
                val contentSum = naturalContentWidths.fold(0.dp) { acc, w -> acc + w }
                val totalPadding = horizontalPadPerCol * columnCount
                val naturalTotal = contentSum + totalPadding
                if (availableCardWidth > 40.dp && naturalTotal < availableCardWidth && contentSum > 0.dp) {
                    val extra = availableCardWidth - naturalTotal
                    var distributed = 0.dp
                    naturalContentWidths.mapIndexed { idx, w ->
                        val share = if (idx == naturalContentWidths.lastIndex) {
                            (extra - distributed).coerceAtLeast(0.dp)
                        } else {
                            val proportional = (extra.value * (w.value / contentSum.value)).toInt().dp
                            distributed += proportional
                            proportional
                        }
                        w + share + horizontalPadPerCol
                    }
                } else {
                    naturalContentWidths.map { it + horizontalPadPerCol }
                }
            }

            val totalTableWidth = columnWidths.fold(0.dp) { acc, w -> acc + w }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(modifier = Modifier.width(totalTableWidth)) {
                    if (table.headers.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .width(totalTableWidth)
                                .background(colors.surfaceElevated)
                                .padding(vertical = 9.dp)
                                .testTag("markdown-table-header"),
                            verticalAlignment = Alignment.Top,
                        ) {
                            for (col in 0 until columnCount) {
                                val align = table.alignments.getOrNull(col).toTextAlign()
                                MarkdownRichText(
                                    text = headerTexts[col],
                                    style = headerStyle,
                                    color = colors.inkReading,
                                    textAlign = align,
                                    modifier = Modifier
                                        .width(columnWidths[col])
                                        .padding(horizontal = cellHorizontalPadding)
                                        .testTag("markdown-table-header-cell-$col"),
                                )
                            }
                        }
                        if (rowTexts.isNotEmpty()) {
                            HorizontalDivider(
                                modifier = Modifier.width(totalTableWidth),
                                color = colors.subtleDivider,
                            )
                        }
                    }

                    rowTexts.forEachIndexed { rowIndex, rowCells ->
                        val rowBg = if (rowIndex % 2 == 1) {
                            colors.surfaceSubtleBox.copy(alpha = 0.55f)
                        } else {
                            Color.Transparent
                        }
                        Row(
                            modifier = Modifier
                                .width(totalTableWidth)
                                .background(rowBg)
                                .padding(vertical = 8.dp)
                                .testTag("markdown-table-row-$rowIndex"),
                            verticalAlignment = Alignment.Top,
                        ) {
                            for (col in 0 until columnCount) {
                                val align = table.alignments.getOrNull(col).toTextAlign()
                                MarkdownRichText(
                                    text = rowCells[col],
                                    style = cellStyle,
                                    color = colors.inkLabel,
                                    textAlign = align,
                                    modifier = Modifier
                                        .width(columnWidths[col])
                                        .padding(horizontal = cellHorizontalPadding)
                                        .testTag("markdown-table-cell-$rowIndex-$col"),
                                )
                            }
                        }
                        if (rowIndex < rowTexts.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.width(totalTableWidth),
                                color = colors.subtleDivider.copy(alpha = colors.subtleDivider.alpha * 0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun measureTableCellNaturalWidthPx(
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    text: AnnotatedString,
    style: TextStyle,
): Float {
    val result = textMeasurer.measure(
        text = text,
        style = style,
        softWrap = false,
        constraints = Constraints(maxWidth = 10_000),
    )
    var widest = 0f
    for (line in 0 until result.lineCount) {
        val w = result.getLineRight(line) - result.getLineLeft(line)
        if (w > widest) widest = w
    }
    return widest.coerceAtLeast(result.size.width.toFloat())
}

private fun scaledInlineCodeFontSize(style: TextStyle): TextUnit {
    val baseSp = if (style.fontSize.isSpecified) style.fontSize.value else 15.5f
    return (baseSp - 1.7f).coerceAtLeast(11.5f).sp
}

private fun MarkdownTableAlignment?.toTextAlign(): TextAlign = when (this) {
    MarkdownTableAlignment.CENTER -> TextAlign.Center
    MarkdownTableAlignment.TRAILING -> TextAlign.End
    MarkdownTableAlignment.LEADING, null -> TextAlign.Start
}

private const val MARKDOWN_PILL_TAG = "agy_markdown_pill"
private const val MARKDOWN_TRAILING_KERN_TAG = "agy_markdown_trailing_kern"
private const val PILL_KIND_CODE = "code"
private const val PILL_KIND_CODE_LINK = "code_link"
private const val PILL_KIND_KBD = "kbd"
private const val PILL_KIND_HIGHLIGHT = "highlight"

@Composable
private fun MarkdownBulletMarker(
    indentLevel: Int,
    colors: AntigravityExtendedColors,
    lineHeightDp: androidx.compose.ui.unit.Dp = 24.dp,
) {
    Box(
        modifier = Modifier
            .width(12.dp)
            .height(lineHeightDp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(6.dp)) {
            when {
                indentLevel <= 0 -> {
                    drawCircle(
                        color = colors.accentPeriwinkle,
                        radius = 2.75.dp.toPx(),
                    )
                }

                indentLevel == 1 -> {
                    val strokePx = 1.35.dp.toPx()
                    drawCircle(
                        color = colors.inkSecondary,
                        radius = (2.75.dp.toPx() - strokePx / 2f).coerceAtLeast(1f),
                        style = Stroke(width = strokePx),
                    )
                }

                else -> {
                    val side = 4.5.dp.toPx()
                    val offset = (size.width - side) / 2f
                    val radius = 1.dp.toPx()
                    drawRoundRect(
                        color = colors.inkSecondary,
                        topLeft = Offset(offset, offset),
                        size = Size(side, side),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownRichText(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    val colors = LocalAntigravityColors.current
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = text,
        style = style,
        color = color,
        textAlign = textAlign,
        onTextLayout = { layoutResult = it },
        modifier = modifier.drawBehind {
            val result = layoutResult ?: return@drawBehind
            val rawText = text.text
            if (result.layoutInput.text.text != rawText || rawText.isEmpty()) return@drawBehind

            val pillAnnotations = text.getStringAnnotations(
                tag = MARKDOWN_PILL_TAG,
                start = 0,
                end = rawText.length,
            )
            if (pillAnnotations.isEmpty()) return@drawBehind

            val trailingKernAnnotations = text.getStringAnnotations(
                tag = MARKDOWN_TRAILING_KERN_TAG,
                start = 0,
                end = rawText.length,
            )
            val trailingKernByIndex = HashMap<Int, Float>(trailingKernAnnotations.size)
            for (kernAnn in trailingKernAnnotations) {
                val kernSp = kernAnn.item.toFloatOrNull() ?: continue
                if (kernAnn.end > kernAnn.start) {
                    trailingKernByIndex[kernAnn.end - 1] = kernSp.sp.toPx()
                }
            }

            val lineCount = result.lineCount
            if (lineCount <= 0) return@drawBehind
            val defaultFontSizePx = (if (style.fontSize.isSpecified) style.fontSize else 15.sp).toPx()

            for (annotation in pillAnnotations) {
                var spanStart = annotation.start.coerceIn(0, rawText.length)
                var spanEnd = annotation.end.coerceIn(spanStart, rawText.length)
                while (spanStart < spanEnd && rawText[spanStart].isWhitespace()) spanStart++
                while (spanEnd > spanStart && rawText[spanEnd - 1].isWhitespace()) spanEnd--
                if (spanEnd <= spanStart) continue

                val fillColor: Color
                val borderColor: Color
                val borderWidthPx: Float
                val cornerRadiusPx: Float
                val horizontalOutsetPx: Float
                val verticalPadPx: Float
                when (annotation.item) {
                    PILL_KIND_CODE_LINK -> {
                        fillColor = colors.accentPeriwinkle.copy(alpha = 0.14f)
                        borderColor = colors.accentPeriwinkle.copy(alpha = 0.22f)
                        borderWidthPx = 0.5.dp.toPx()
                        cornerRadiusPx = 5.5.dp.toPx()
                        horizontalOutsetPx = 3.2.dp.toPx()
                        verticalPadPx = 0.75.dp.toPx()
                    }

                    PILL_KIND_KBD -> {
                        fillColor = colors.surfaceKbd
                        borderColor = colors.cardBorder
                        borderWidthPx = 0.75.dp.toPx()
                        cornerRadiusPx = 5.5.dp.toPx()
                        horizontalOutsetPx = 3.4.dp.toPx()
                        verticalPadPx = 0.85.dp.toPx()
                    }

                    PILL_KIND_HIGHLIGHT -> {
                        fillColor = colors.surfaceMarkHighlight
                        borderColor = Color.Transparent
                        borderWidthPx = 0f
                        cornerRadiusPx = 4.5.dp.toPx()
                        horizontalOutsetPx = 2.0.dp.toPx()
                        verticalPadPx = 0.6.dp.toPx()
                    }

                    else -> {
                        fillColor = colors.surfaceInlineCode
                        borderColor = if (colors.isDark) {
                            Color.White.copy(alpha = 0.08f)
                        } else {
                            Color.Black.copy(alpha = 0.08f)
                        }
                        borderWidthPx = 0.5.dp.toPx()
                        cornerRadiusPx = 5.5.dp.toPx()
                        horizontalOutsetPx = 3.2.dp.toPx()
                        verticalPadPx = 0.75.dp.toPx()
                    }
                }

                val firstLine = result.getLineForOffset(spanStart).coerceIn(0, lineCount - 1)
                val lastLine = result.getLineForOffset((spanEnd - 1).coerceAtLeast(0)).coerceIn(firstLine, lineCount - 1)

                for (line in firstLine..lastLine) {
                    val lineStart = result.getLineStart(line)
                    val lineVisibleEnd = result.getLineEnd(line, visibleEnd = true)
                    var segStart = maxOf(spanStart, lineStart)
                    var segEnd = minOf(spanEnd, lineVisibleEnd)
                    while (segStart < segEnd && rawText[segStart].isWhitespace()) segStart++
                    while (segEnd > segStart && rawText[segEnd - 1].isWhitespace()) segEnd--
                    if (segEnd <= segStart) continue

                    var minLeft = Float.POSITIVE_INFINITY
                    var maxRight = Float.NEGATIVE_INFINITY
                    for (idx in segStart until segEnd) {
                        val box = result.getBoundingBox(idx)
                        if (box.right > box.left) {
                            if (box.left < minLeft) minLeft = box.left
                            if (box.right > maxRight) maxRight = box.right
                        }
                    }
                    if (!minLeft.isFinite() || !maxRight.isFinite() || maxRight <= minLeft) continue

                    val lastCharIdx = segEnd - 1
                    val trailingKernPx = trailingKernByIndex[lastCharIdx] ?: 0f
                    if (segEnd == spanEnd && trailingKernPx > 0f && (maxRight - minLeft) > trailingKernPx + 1.5f) {
                        maxRight -= trailingKernPx
                    }

                    val lineTop = result.getLineTop(line)
                    val lineBottom = result.getLineBottom(line)
                    val baseline = result.multiParagraph.getLineBaseline(line)
                    val pillTop = (baseline - defaultFontSizePx * 0.86f - verticalPadPx).coerceAtLeast(lineTop)
                    val pillBottom = (baseline + defaultFontSizePx * 0.24f + verticalPadPx).coerceAtMost(lineBottom)
                    if (pillBottom <= pillTop + 1f) continue

                    val rectLeft = minLeft - horizontalOutsetPx
                    val rectRight = maxRight + horizontalOutsetPx
                    val rectSize = Size((rectRight - rectLeft).coerceAtLeast(1f), pillBottom - pillTop)
                    val corner = CornerRadius(cornerRadiusPx, cornerRadiusPx)

                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(rectLeft, pillTop),
                        size = rectSize,
                        cornerRadius = corner,
                    )
                    if (borderWidthPx > 0f && borderColor.alpha > 0f) {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(rectLeft, pillTop),
                            size = rectSize,
                            cornerRadius = corner,
                            style = Stroke(width = borderWidthPx),
                        )
                    }
                }
            }
        },
    )
}

private fun buildInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    colors: AntigravityExtendedColors,
    onLinkClick: (String, String?) -> Unit,
    codeFontSize: TextUnit = 13.8.sp,
): AnnotatedString {
    val raw = buildAnnotatedString {
        appendMarkdownInlines(inlines, colors, onLinkClick, inLink = false, codeFontSize = codeFontSize)
    }
    return applyTightPillSpacing(raw)
}

object MarkdownPillSpacingPolicy {
    private const val CJK_TRAILING_SPACED_PUNCT = "：，。、；！？）】」』》〉”’"
    private const val CJK_LEADING_SPACED_PUNCT = "（【「『《〈“‘"

    fun shouldAddLeadingSpacing(prevChar: Char): Boolean =
        !prevChar.isWhitespace() && prevChar !in CJK_TRAILING_SPACED_PUNCT

    fun shouldAddTrailingSpacing(nextChar: Char): Boolean =
        !nextChar.isWhitespace() && nextChar !in CJK_LEADING_SPACED_PUNCT
}

private fun applyTightPillSpacing(raw: AnnotatedString): AnnotatedString {
    val str = raw.text
    if (str.length <= 1) return raw
    val pills = raw.getStringAnnotations(tag = MARKDOWN_PILL_TAG, start = 0, end = str.length)
    if (pills.isEmpty()) return raw

    val pillMask = BooleanArray(str.length)
    for (p in pills) {
        val s = p.start.coerceIn(0, str.length)
        val e = p.end.coerceIn(s, str.length)
        for (i in s until e) pillMask[i] = true
    }

    return buildAnnotatedString {
        append(raw)
        for (pill in pills) {
            val start = pill.start.coerceIn(0, str.length)
            val end = pill.end.coerceIn(start, str.length)
            if (end <= start) continue

            if (start > 0) {
                val prevIdx = start - 1
                val prevChar = str[prevIdx]
                if (MarkdownPillSpacingPolicy.shouldAddLeadingSpacing(prevChar) && !pillMask[prevIdx]) {
                    val prevCharStart = if (prevIdx > 0 && prevChar.isLowSurrogate() && str[prevIdx - 1].isHighSurrogate()) {
                        prevIdx - 1
                    } else {
                        prevIdx
                    }
                    addStyle(SpanStyle(letterSpacing = 3.6.sp), prevCharStart, start)
                }
            }

            if (end < str.length) {
                val nextChar = str[end]
                if (MarkdownPillSpacingPolicy.shouldAddTrailingSpacing(nextChar)) {
                    val spacingSp = if (pillMask[end]) 6.8f else 3.6f
                    val lastIdx = end - 1
                    val lastCharStart = if (lastIdx > start && str[lastIdx].isLowSurrogate() && str[lastIdx - 1].isHighSurrogate()) {
                        lastIdx - 1
                    } else {
                        lastIdx
                    }
                    addStyle(SpanStyle(letterSpacing = spacingSp.sp), lastCharStart, end)
                    addStringAnnotation(
                        tag = MARKDOWN_TRAILING_KERN_TAG,
                        annotation = spacingSp.toString(),
                        start = lastCharStart,
                        end = end,
                    )
                }
            }
        }
    }
}

private fun AnnotatedString.Builder.appendMarkdownInlines(
    inlines: List<MarkdownInline>,
    colors: AntigravityExtendedColors,
    onLinkClick: (String, String?) -> Unit,
    inLink: Boolean = false,
    codeFontSize: TextUnit = 13.8.sp,
) {
    for (inline in inlines) {
        when (inline) {
            is MarkdownInline.Text -> append(inline.value)

            MarkdownInline.SoftBreak -> append("\n")

            is MarkdownInline.Code -> {
                if (inline.value.isNotEmpty()) {
                    val pillKind = if (inLink) PILL_KIND_CODE_LINK else PILL_KIND_CODE
                    val start = length
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            color = if (inLink) colors.accentPeriwinkle else colors.inkInlineCode,
                            textDecoration = TextDecoration.None,
                        ),
                    ) {
                        append(inline.value)
                    }
                    addStringAnnotation(
                        tag = MARKDOWN_PILL_TAG,
                        annotation = pillKind,
                        start = start,
                        end = length,
                    )
                }
            }

            is MarkdownInline.Strong -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    appendMarkdownInlines(inline.children, colors, onLinkClick, inLink = inLink, codeFontSize = codeFontSize)
                }
            }

            is MarkdownInline.Emphasis -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendMarkdownInlines(inline.children, colors, onLinkClick, inLink = inLink, codeFontSize = codeFontSize)
                }
            }

            is MarkdownInline.Strikethrough -> {
                withStyle(
                    SpanStyle(
                        textDecoration = TextDecoration.LineThrough,
                        color = colors.inkSecondary,
                    ),
                ) {
                    appendMarkdownInlines(inline.children, colors, onLinkClick, inLink = inLink, codeFontSize = codeFontSize)
                }
            }

            is MarkdownInline.Underline -> {
                withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                    appendMarkdownInlines(inline.children, colors, onLinkClick, inLink = inLink, codeFontSize = codeFontSize)
                }
            }

            is MarkdownInline.Highlight -> {
                val start = length
                withStyle(
                    SpanStyle(
                        color = colors.inkMarkHighlight,
                    ),
                ) {
                    appendMarkdownInlines(inline.children, colors, onLinkClick, inLink = inLink, codeFontSize = codeFontSize)
                }
                if (length > start) {
                    addStringAnnotation(
                        tag = MARKDOWN_PILL_TAG,
                        annotation = PILL_KIND_HIGHLIGHT,
                        start = start,
                        end = length,
                    )
                }
            }

            is MarkdownInline.Superscript -> {
                withStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Superscript,
                        fontSize = 11.sp,
                    ),
                ) {
                    append(inline.value)
                }
            }

            is MarkdownInline.SubscriptText -> {
                withStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Subscript,
                        fontSize = 11.sp,
                    ),
                ) {
                    append(inline.value)
                }
            }

            is MarkdownInline.KeyboardKey -> {
                if (inline.value.isNotEmpty()) {
                    val start = length
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkKbd,
                        ),
                    ) {
                        append(inline.value)
                    }
                    addStringAnnotation(
                        tag = MARKDOWN_PILL_TAG,
                        annotation = PILL_KIND_KBD,
                        start = start,
                        end = length,
                    )
                }
            }

            is MarkdownInline.Link -> {
                val isCodeOnlyLink = inline.label.isNotEmpty() && inline.label.all { it is MarkdownInline.Code }
                withLink(
                    LinkAnnotation.Clickable(
                        tag = inline.destination,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = colors.accentPeriwinkle,
                                textDecoration = if (isCodeOnlyLink) TextDecoration.None else TextDecoration.Underline,
                            ),
                        ),
                        linkInteractionListener = {
                            onLinkClick(inline.destination, inline.plainText)
                        },
                    ),
                ) {
                    appendMarkdownInlines(inline.label, colors, onLinkClick, inLink = true, codeFontSize = codeFontSize)
                }
            }

            is MarkdownInline.InlineMath -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontStyle = FontStyle.Italic,
                        color = colors.inkInlineCode,
                    ),
                ) {
                    append(inline.latex)
                }
            }

            is MarkdownInline.InlineImage -> {
                val start = length
                withStyle(
                    SpanStyle(
                        color = colors.accentPeriwinkle,
                    ),
                ) {
                    append("[${inline.alt.ifBlank { inline.src }}]")
                }
                if (length > start) {
                    addStringAnnotation(
                        tag = MARKDOWN_PILL_TAG,
                        annotation = PILL_KIND_CODE_LINK,
                        start = start,
                        end = length,
                    )
                }
            }

            is MarkdownInline.FootnoteRef -> {
                withStyle(
                    SpanStyle(
                        baselineShift = BaselineShift.Superscript,
                        fontSize = 11.sp,
                        color = colors.accentPeriwinkle,
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) {
                    append("[${inline.label}]")
                }
            }
        }
    }
}

/**
 * Minimal open-arc rotating spinner matching the official Antigravity mobile history loading pill.
 */
@Composable
fun AntigravityThinSpinner(
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    size: Dp = 13.5.dp,
    strokeWidth: Dp = 1.6.dp,
    tint: Color = LocalAntigravityColors.current.inkSecondary,
) {
    val startAngle = if (animated) {
        val transition = rememberInfiniteTransition(label = "antigravity-thin-spinner")
        val animatedAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 950, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "antigravity-thin-spinner-angle",
        )
        animatedAngle - 90f
    } else {
        -90f
    }

    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        drawArc(
            color = tint,
            startAngle = startAngle,
            sweepAngle = 245f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - strokePx, this.size.height - strokePx),
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

/**
 * Floating top-center capsule pill overlaid over the chat viewport while loading historical or older messages.
 */
@Composable
fun AntigravityFloatingLoadingPill(
    title: String,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
) {
    val colors = LocalAntigravityColors.current
    val shape = RoundedCornerShape(14.dp)
    val containerColor = if (colors.isDark) {
        colors.surfacePill.copy(alpha = 0.96f)
    } else {
        colors.surfaceCard.copy(alpha = 0.97f)
    }
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }

    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (colors.isDark) 8.dp else 5.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AntigravityThinSpinner(
                animated = animated,
                size = 13.5.dp,
                strokeWidth = 1.6.dp,
                tint = colors.inkSecondary,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkLabel.copy(alpha = 0.86f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Leading periwinkle running-arc indicator matching iOS `AntigravityRunningArcIndicatorView`.
 */
@Composable
fun AntigravityRunningArcIndicator(
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    size: Dp = 14.dp,
) {
    val colors = LocalAntigravityColors.current
    val startAngle = if (animated) {
        val transition = rememberInfiniteTransition(label = "antigravity-running-arc")
        val animatedAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1333, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "antigravity-running-arc-angle",
        )
        animatedAngle - 85f
    } else {
        -85f
    }

    Canvas(modifier = modifier.size(size)) {
        val trackStrokePx = 1.8.dp.toPx()
        val arcStrokePx = 2.0.dp.toPx()
        val inset = arcStrokePx / 2f
        drawCircle(
            color = colors.ringTrack,
            radius = (this.size.minDimension - trackStrokePx) / 2f,
            style = Stroke(width = trackStrokePx),
        )
        drawArc(
            color = colors.statusRunning,
            startAngle = startAngle,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - arcStrokePx, this.size.height - arcStrokePx),
            style = Stroke(width = arcStrokePx, cap = StrokeCap.Round),
        )
    }
}

/**
 * Minimal leading-aligned shimmering `Working…` indicator paired with the periwinkle running arc,
 * shared by standalone chat progress rows and live evidence group headers.
 */
@Composable
fun AntigravityWorkingIndicator(
    text: String = "Working…",
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    showsLeadingIndicator: Boolean = true,
    fontSize: TextUnit = 13.5.sp,
) {
    val colors = LocalAntigravityColors.current
    val baseColor = if (colors.isDark) Color(0xFF7E8392) else Color(0xFF7A808F)
    val highlightColor = if (colors.isDark) Color(0xFFF2F4FA) else Color(0xFF141824)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showsLeadingIndicator) {
            AntigravityRunningArcIndicator(
                animated = animated,
                size = 14.dp,
            )
        }
        if (animated) {
            val infiniteTransition = rememberInfiniteTransition(label = "workingShimmer")
            val progress by infiniteTransition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "workingShimmerProgress",
            )
            val startX = (progress - 0.35f) * 240f
            val endX = (progress + 0.35f) * 240f
            val shimmerBrush = Brush.linearGradient(
                colors = listOf(baseColor, highlightColor, baseColor),
                start = Offset(startX, 0f),
                end = Offset(endX, 0f),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = fontSize,
                    fontWeight = FontWeight.Normal,
                    brush = shimmerBrush,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = fontSize,
                    fontWeight = FontWeight.Normal,
                ),
                color = baseColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

const val DEFAULT_TOP_NOTICE_AUTO_DISMISS_MS: Long = 6_000L
val DefaultTopBarNoticeClearance: Dp = 72.dp

/**
 * Auto-dismissing floating notice toast positioned cleanly below top app bars so titles,
 * navigation icons, and header controls remain unobstructed.
 *
 * Stays visible long enough to read multi-line error/compatibility notices ([DEFAULT_TOP_NOTICE_AUTO_DISMISS_MS]),
 * then auto-dismisses cleanly while supporting immediate tap-to-close or upward swipe.
 */
@Composable
fun AntigravityTopNoticeBanner(
    message: String,
    revision: Long,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = DEFAULT_TOP_NOTICE_AUTO_DISMISS_MS,
    dismissContentDescription: String = "Dismiss notice",
    onAutoDismiss: (Long) -> Unit = { onDismiss() },
) {
    val colors = LocalAntigravityColors.current
    val profile = LocalAntigravityDesignProfile.current
    val density = LocalDensity.current
    val dismissThresholdPx = remember(density) { with(density) { 24.dp.toPx() } }
    val maxRubberBandPx = remember(density) { with(density) { 12.dp.toPx() } }

    var dragOffsetPx by remember(revision) { mutableFloatStateOf(0f) }
    var isDragging by remember(revision) { mutableStateOf(false) }

    val animatedOffsetY by animateFloatAsState(
        targetValue = if (isDragging) dragOffsetPx else 0f,
        animationSpec = AntigravityMotion.drawerSettleSpring(profile),
        label = "topNoticeDragOffsetY",
    )

    LaunchedEffect(revision, autoDismissMs) {
        if (autoDismissMs > 0L) {
            delay(autoDismissMs)
            onAutoDismiss(revision)
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = animatedOffsetY
            }
            .pointerInput(revision, dismissThresholdPx, maxRubberBandPx) {
                detectVerticalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragCancel = {
                        isDragging = false
                        dragOffsetPx = 0f
                    },
                    onDragEnd = {
                        val shouldDismiss = dragOffsetPx < -dismissThresholdPx
                        isDragging = false
                        if (shouldDismiss) {
                            onDismiss()
                        } else {
                            dragOffsetPx = 0f
                        }
                    },
                    onVerticalDrag = { _, dragAmount ->
                        val next = dragOffsetPx + dragAmount
                        dragOffsetPx = if (next > 0f) {
                            (next * 0.25f).coerceAtMost(maxRubberBandPx)
                        } else {
                            next
                        }
                    },
                )
            }
            .testTag("banner-compatibility-notice"),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.42f)),
        shadowElevation = 8.dp,
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = colors.statusWaiting,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 17.sp,
                ),
                color = colors.inkReading,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(30.dp)
                    .testTag("btn-dismiss-compat-notice"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = dismissContentDescription,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}


