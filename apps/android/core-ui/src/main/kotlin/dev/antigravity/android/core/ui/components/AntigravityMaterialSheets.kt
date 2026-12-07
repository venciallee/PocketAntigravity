package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import kotlinx.coroutines.launch

/**
 * Material Design 3 Modal Bottom Sheet overlay container following M3 tonal surface hierarchy:
 * - Scrim using M3 scrim opacity with tap-to-dismiss and optional custom scrim action
 * - `surfaceContainerLow` sheet container with `28dp` top corners (`BottomSheetDefaults.ExpandedShape`)
 * - Official M3 [BottomSheetDefaults.DragHandle] with interactive swipe-down-to-dismiss gesture
 * - Built-in system [BackHandler] dismissal, navigation bar & IME inset handling
 * - Renders inside the caller's composition root so both live devices and Compose/Roborazzi UI
 *   tests observe unified bounds and semantics cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityMaterialSheetContainer(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    scrimTestTag: String? = null,
    onScrimClick: (() -> Unit)? = null,
    enableBackHandler: Boolean = true,
    showDragHandle: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shadowElevation: Dp = 8.dp,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }

    BackHandler(enabled = enableBackHandler) {
        onDismiss()
    }

    val scrimColor = if (colors.isDark) {
        Color.Black.copy(alpha = 0.54f)
    } else {
        BottomSheetDefaults.ScrimColor
    }

    Box(modifier = modifier.fillMaxSize()) {
        backdrop?.invoke(this)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val dragFraction = (dragOffsetY.value / (dismissThresholdPx * 3f)).coerceIn(0f, 0.7f)
                    alpha = 1f - dragFraction
                }
                .background(scrimColor)
                .then(if (scrimTestTag != null) Modifier.testTag(scrimTestTag) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onScrimClick ?: onDismiss,
                ),
        )

        Surface(
            modifier = sheetModifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { translationY = dragOffsetY.value },
            shape = BottomSheetDefaults.ExpandedShape,
            color = containerColor,
            tonalElevation = 1.dp,
            shadowElevation = shadowElevation,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (showDragHandle) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta ->
                                    scope.launch {
                                        val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
                                        dragOffsetY.snapTo(next)
                                    }
                                },
                                onDragStopped = { velocity ->
                                    if (dragOffsetY.value > dismissThresholdPx || velocity > 900f) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
                                            )
                                        }
                                    }
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        BottomSheetDefaults.DragHandle(
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    }
                }
                content()
            }
        }
    }
}

/**
 * Material Design 3 Elevated Popup / Menu container (`surfaceContainerHigh`, soft tonal elevation,
 * zero heavy outer stroke) used by anchored menus, slash command autocomplete, and sort dropdowns.
 */
@Composable
fun AntigravityMaterialElevatedPopupSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tonalElevation: Dp = 3.dp,
    shadowElevation: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        content = content,
    )
}

/**
 * Material Design 3 Tonal Section Card (`surfaceContainer`, `20dp` radius, zero hard border)
 * designed for grouped rows inside M3 bottom sheets.
 */
@Composable
fun AntigravityMaterialSheetGroupCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        tonalElevation = 1.dp,
        content = content,
    )
}

/**
 * Authentic Material Design 3 `56dp` Pill Search Bar (`CircleShape`, `surfaceContainerHighest`,
 * leading back/search affordance, clear icon button, `48dp` touch targets).
 */
@Composable
fun AntigravityMaterialSearchBarPill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    inputTestTag: String,
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null,
    onSubmit: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp),
        shape = CircleShape,
        color = colorScheme.surfaceContainerHighest,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBackClick != null) 4.dp else 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onBackClick != null) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-close-search"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Close search", "关闭搜索"),
                        tint = colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 14.dp)
                    .testTag(inputTestTag),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    color = colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
                decorationBox = { innerTextField ->
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                },
            )

            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-clear-search"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Clear search", "清除搜索内容"),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
