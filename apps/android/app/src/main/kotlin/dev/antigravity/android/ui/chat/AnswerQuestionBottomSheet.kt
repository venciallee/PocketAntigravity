package dev.antigravity.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.StructuredQuestionStepItem

private data class ModalQuestionStep(
    val index: Int,
    val pillLabel: String,
    val prompt: String,
    val options: List<String>,
    val isMultiSelect: Boolean,
)

/**
 * Native Material 3 Expressive modal bottom sheet for live `ASK_QUESTION` / `ELICITATION` gates,
 * keeping chat context visible without pushing a separate full-screen route.
 *
 * Mirrors iOS's Liquid Glass Question sheet:
 * - Compact header (badge + close `✕`, no full-page navigation bar)
 * - Multi-step pills and `Back` button shown only when more than 1 question exists
 * - Single-select radio / multi-select checkbox rows with tactile press feedback
 * - Single unified write-in input with leading Edit icon (no microphone button)
 */
@Composable
internal fun AnswerQuestionBottomSheet(
    step: CascadeStep,
    requested: RequestedInteraction,
    structuredSteps: List<StructuredQuestionStepItem>,
    onSubmit: (InteractionDecision.AnswerQuestion) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val fallbackQuestionPrompt = tr("Agent needs your input to continue.", "Agent 需要你的确认才能继续。")
    val fallbackTabLabel = tr("1 Question", "1 问题")

    val modalSteps = remember(step.waitingInteractionKey, requested, structuredSteps, fallbackQuestionPrompt, fallbackTabLabel) {
        val askSpec = requested.askQuestion
        if (askSpec != null) {
            val promptText = askSpec.question.trim().takeIf { it.isNotEmpty() }
                ?: requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            listOf(
                ModalQuestionStep(
                    index = 0,
                    pillLabel = fallbackTabLabel,
                    prompt = promptText,
                    options = askSpec.options,
                    isMultiSelect = askSpec.isMultiSelect,
                ),
            )
        } else if (structuredSteps.isNotEmpty()) {
            structuredSteps.mapIndexed { idx, item ->
                ModalQuestionStep(
                    index = idx,
                    pillLabel = "${item.stepNumber} ${item.shortTabTitle}",
                    prompt = item.questionTitle,
                    options = item.options,
                    isMultiSelect = item.isMultiSelect,
                )
            }
        } else {
            val promptText = requested.rawSummary?.trim()?.takeIf { it.isNotEmpty() }
                ?: fallbackQuestionPrompt
            listOf(
                ModalQuestionStep(
                    index = 0,
                    pillLabel = fallbackTabLabel,
                    prompt = promptText,
                    options = emptyList(),
                    isMultiSelect = false,
                ),
            )
        }
    }

    var currentStepIndex by remember(step.waitingInteractionKey) { mutableIntStateOf(0) }
    val selectedByStep = remember(step.waitingInteractionKey) { mutableStateMapOf<Int, Set<String>>() }
    var customWriteIn by remember(step.waitingInteractionKey) { mutableStateOf("") }

    val safeIndex = currentStepIndex.coerceIn(0, modalSteps.lastIndex)
    val activeStep = modalSteps[safeIndex]
    val isMultiStep = modalSteps.size > 1
    val isLastStep = safeIndex >= modalSteps.lastIndex
    val currentSelections = selectedByStep[safeIndex].orEmpty()
    val hasCurrentAnswer = currentSelections.isNotEmpty() || customWriteIn.trim().isNotEmpty()

    fun submitAllAnswers() {
        val orderedAnswers = buildList {
            for (item in modalSteps) {
                val chosen = selectedByStep[item.index].orEmpty()
                if (chosen.isNotEmpty()) {
                    val orderedForStep = item.options.filter { it in chosen }
                    if (orderedForStep.isNotEmpty()) {
                        addAll(orderedForStep)
                    } else {
                        addAll(chosen.sorted())
                    }
                }
            }
        }
        val trimmedWriteIn = customWriteIn.trim().takeIf { it.isNotEmpty() }
        onSubmit(
            InteractionDecision.AnswerQuestion(
                selectedOptions = orderedAnswers,
                customWriteIn = trimmedWriteIn,
            ),
        )
    }

    fun handlePrimaryAction() {
        if (!hasCurrentAnswer) return
        if (!isLastStep) {
            currentStepIndex = (safeIndex + 1).coerceAtMost(modalSteps.lastIndex)
        } else {
            submitAllAnswers()
        }
    }

    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        scrimTestTag = "question-sheet-scrim",
        containerColor = colors.surfaceSheet,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("answer-question-modal-sheet"),
        ) {
            // Compact Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.accentPeriwinkle.copy(alpha = if (colors.isDark) 0.16f else 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QuestionAnswer,
                        contentDescription = null,
                        tint = colors.accentPeriwinkle,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (isMultiStep) {
                            tr(
                                "Question ${safeIndex + 1} of ${modalSteps.size}",
                                "待回答问题 · 第 ${safeIndex + 1}/${modalSteps.size} 题",
                            )
                        } else {
                            tr("Question Pending", "待回答问题")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (activeStep.isMultiSelect) {
                            tr("Select all that apply · Optional note", "可多选 · 可补充说明")
                        } else {
                            tr("Choose one · Optional note", "单选 · 可补充说明")
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-close-question-sheet"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Close", "关闭"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Scrollable Question Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isMultiStep) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        modalSteps.forEach { item ->
                            val isActive = item.index == safeIndex
                            val isDone = selectedByStep[item.index].orEmpty().isNotEmpty() && !isActive
                            Surface(
                                onClick = { currentStepIndex = item.index },
                                shape = RoundedCornerShape(100.dp),
                                color = if (isActive) colors.pillActiveBackground else colors.surfaceBadge,
                                modifier = Modifier.testTag("q-step-${item.index + 1}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isDone) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.statusDone,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        text = item.pillLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.5.sp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (isActive) colors.pillActiveForeground else colors.inkSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = activeStep.prompt,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                )

                if (activeStep.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeStep.options.forEachIndexed { optionIdx, option ->
                            val isSelected = option in currentSelections
                            val rowInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    val updated = currentSelections.toMutableSet()
                                    if (isSelected) {
                                        updated.remove(option)
                                    } else if (activeStep.isMultiSelect) {
                                        updated.add(option)
                                    } else {
                                        updated.clear()
                                        updated.add(option)
                                    }
                                    selectedByStep[safeIndex] = updated
                                },
                                interactionSource = rowInteraction,
                                shape = RoundedCornerShape(15.dp),
                                color = if (isSelected) colors.surfaceSelectionTint else colors.surfaceSheetGroup,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) colors.accentPeriwinkle else colors.cardBorder,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .antigravityTactilePress(rowInteraction)
                                    .testTag("q-opt-live-$safeIndex-$optionIdx"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (activeStep.isMultiSelect) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.background(colors.accentPeriwinkle)
                                                    } else {
                                                        Modifier.border(
                                                            width = 1.5.dp,
                                                            color = colors.inkSecondary.copy(alpha = 0.45f),
                                                            shape = RoundedCornerShape(7.dp),
                                                        )
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.inkOnPrimaryCta,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .border(
                                                    width = if (isSelected) 1.75.dp else 1.5.dp,
                                                    color = if (isSelected) {
                                                        colors.accentPeriwinkle
                                                    } else {
                                                        colors.inkSecondary.copy(alpha = 0.45f)
                                                    },
                                                    shape = CircleShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(10.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.accentPeriwinkle),
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = option,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.5.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = colors.inkReading,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Single unified write-in input with leading edit icon (no mic button)
                Surface(
                    shape = RoundedCornerShape(15.dp),
                    color = colors.surfaceSheetGroup,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        val placeholder = tr("Something else...", "其他补充...")
                        BasicTextField(
                            value = customWriteIn,
                            onValueChange = { customWriteIn = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("q-input-something-else"),
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = { handlePrimaryAction() },
                            ),
                            decorationBox = { inner ->
                                if (customWriteIn.isEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                        color = colors.inkMuted,
                                    )
                                }
                                inner()
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.subtleDivider, thickness = 1.dp)

            // Footer Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isMultiStep && safeIndex > 0) {
                    Surface(
                        onClick = { currentStepIndex = (safeIndex - 1).coerceAtLeast(0) },
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfaceBadge,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 84.dp, minHeight = 46.dp)
                            .testTag("q-btn-back"),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("Back", "上一步"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.inkReading,
                            )
                        }
                    }
                }

                Button(
                    onClick = { handlePrimaryAction() },
                    enabled = hasCurrentAnswer,
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPeriwinkle,
                        contentColor = colors.inkOnPrimaryCta,
                        disabledContainerColor = colors.surfaceBadge,
                        disabledContentColor = colors.inkMuted,
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .testTag("q-btn-next"),
                ) {
                    Text(
                        text = if (isLastStep) tr("Submit", "提交回答") else tr("Next", "下一步"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
        }
    }
}
