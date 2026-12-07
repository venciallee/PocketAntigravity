package dev.antigravity.android

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.PromptCapsuleChip
import dev.antigravity.android.ui.chat.UserPromptInlineText
import dev.antigravity.shared.model.UserPromptCapsuleParser
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Android Compose inline `/` slash command and `@` context mention capsule rendering,
 * ensuring raw `@[conversation:"..."]` tokens never leak into UI and matching attached mentions
 * are deduplicated without duplicate chips.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class UserPromptCapsuleUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersLeadingSlashAndUpstreamConversationInlineCapsulesWithoutRawSyntaxLeak() {
        val slashParsed = UserPromptCapsuleParser.parse(
            promptText = "/swarm 发消息后输入框不会自动滚到底",
            attachedMentions = listOf("/swarm"),
        )
        val mentionParsed = UserPromptCapsuleParser.parse(
            promptText = "介绍下是啥 @[conversation:\"修复点击展开闪烁问题\"]",
            attachedMentions = listOf("@修复点击展开闪烁问题"),
        )
        val remainingParsed = UserPromptCapsuleParser.parse(
            promptText = "解释下核心规范",
            attachedMentions = listOf("@AGENTS.md", "Skill · go-testing"),
        )

        assertTrue(slashParsed.remainingChips.isEmpty())
        assertTrue(mentionParsed.remainingChips.isEmpty())

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Column {
                    UserPromptInlineText(parsed = slashParsed)
                    UserPromptInlineText(parsed = mentionParsed)
                    remainingParsed.remainingChips.forEach { chip ->
                        PromptCapsuleChip(capsule = chip)
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("/swarm 发消息后输入框不会自动滚到底").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("介绍下是啥 @修复点击展开闪烁问题").assertIsDisplayed()
        composeRule.onNodeWithText("@[conversation:", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("AGENTS.md").assertIsDisplayed()
        composeRule.onNodeWithText("go-testing").assertIsDisplayed()
    }
}
