package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserPromptCapsuleParserTest {

    @Test
    fun parsesLeadingSlashCommandAndChainedCommands() {
        val single = UserPromptCapsuleParser.parse(
            promptText = "/swarm 发消息后输入框不会自动滚到底",
            attachedMentions = listOf("/swarm"),
        )
        assertTrue(single.hasInlineCapsules)
        assertEquals(
            listOf(
                UserPromptInlineSegment.Capsule(
                    PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/swarm", "/swarm"),
                ),
                UserPromptInlineSegment.Text(" 发消息后输入框不会自动滚到底"),
            ),
            single.segments,
        )
        assertTrue(single.remainingChips.isEmpty(), "Leading /swarm should deduplicate attachedMentions")

        val chained = UserPromptCapsuleParser.parse("/plan /grill-me 重构认证模块")
        assertEquals(
            listOf(
                UserPromptInlineSegment.Capsule(PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/plan", "/plan")),
                UserPromptInlineSegment.Text(" "),
                UserPromptInlineSegment.Capsule(PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/grill-me", "/grill-me")),
                UserPromptInlineSegment.Text(" 重构认证模块"),
            ),
            chained.segments,
        )
    }

    @Test
    fun parsesUpstreamBracketMentionsAndDeduplicatesAttachedChip() {
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "介绍下是啥 @[conversation:\"修复点击展开闪烁问题\"]",
            attachedMentions = listOf("@修复点击展开闪烁问题"),
        )
        assertTrue(parsed.hasInlineCapsules)
        assertEquals(
            listOf(
                UserPromptInlineSegment.Text("介绍下是啥 "),
                UserPromptInlineSegment.Capsule(
                    PromptCapsule(
                        kind = PromptCapsuleKind.CONVERSATION,
                        label = "修复点击展开闪烁问题",
                        rawToken = "@[conversation:\"修复点击展开闪烁问题\"]",
                    ),
                ),
            ),
            parsed.segments,
        )
        assertTrue(parsed.remainingChips.isEmpty(), "Inline conversation mention must not duplicate bottom chip")
        assertEquals("介绍下是啥 @修复点击展开闪烁问题", parsed.accessibilityText)
    }

    @Test
    fun parsesMidSentenceMultipleMentionsAndLeadingSlashTogether() {
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "/plan 对比 @[file:\"docs/AGENTS.md\"] 和 @[conversation:\"修复点击展开闪烁问题\"] 里的规则",
            attachedMentions = listOf("@AGENTS.md", "@修复点击展开闪烁问题", "@rule:coding-style"),
        )
        assertEquals(
            listOf(
                UserPromptInlineSegment.Capsule(PromptCapsule(PromptCapsuleKind.SLASH_COMMAND, "/plan", "/plan")),
                UserPromptInlineSegment.Text(" 对比 "),
                UserPromptInlineSegment.Capsule(
                    PromptCapsule(PromptCapsuleKind.FILE, "AGENTS.md", "@[file:\"docs/AGENTS.md\"]"),
                ),
                UserPromptInlineSegment.Text(" 和 "),
                UserPromptInlineSegment.Capsule(
                    PromptCapsule(
                        PromptCapsuleKind.CONVERSATION,
                        "修复点击展开闪烁问题",
                        "@[conversation:\"修复点击展开闪烁问题\"]",
                    ),
                ),
                UserPromptInlineSegment.Text(" 里的规则"),
            ),
            parsed.segments,
        )
        assertEquals(
            listOf(PromptCapsule(PromptCapsuleKind.RULE, "coding-style", "@rule:coding-style")),
            parsed.remainingChips,
        )
    }

    @Test
    fun ignoresPathsEmailsAndMidSentenceSlashes() {
        val unixPath = UserPromptCapsuleParser.parse("/Users/dev/project/AGENTS.md 是什么")
        assertFalse(unixPath.hasInlineCapsules)

        val email = UserPromptCapsuleParser.parse("联系 dev@example.com 确认")
        assertFalse(email.hasInlineCapsules)

        val midPath = UserPromptCapsuleParser.parse("fix apps/ios/App/StepCellViews.swift")
        assertFalse(midPath.hasInlineCapsules)
    }

    @Test
    fun keepsComposerOnlyAttachedMentionsAsTypedRemainingChips() {
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "解释下核心规范",
            attachedMentions = listOf("@AGENTS.md", "@shared/", "Skill · go-testing"),
        )
        assertFalse(parsed.hasInlineCapsules)
        assertEquals(
            listOf(
                PromptCapsule(PromptCapsuleKind.FILE, "AGENTS.md", "@AGENTS.md"),
                PromptCapsule(PromptCapsuleKind.FOLDER, "shared/", "@shared/"),
                PromptCapsule(PromptCapsuleKind.SKILL, "go-testing", "Skill · go-testing"),
            ),
            parsed.remainingChips,
        )
    }

    @Test
    fun matchesPlainInlineKnownMentionAndLeadingSlashRanges() {
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "请看下 @AGENTS.md 和 @rule:style-guide",
            attachedMentions = listOf("@AGENTS.md"),
        )
        assertEquals(4, parsed.segments.size)
        assertEquals(
            UserPromptInlineSegment.Capsule(PromptCapsule(PromptCapsuleKind.FILE, "AGENTS.md", "@AGENTS.md")),
            parsed.segments[1],
        )
        assertEquals(
            UserPromptInlineSegment.Capsule(PromptCapsule(PromptCapsuleKind.RULE, "style-guide", "@rule:style-guide")),
            parsed.segments[3],
        )
        assertTrue(parsed.remainingChips.isEmpty())

        assertEquals(
            listOf(0..4, 6..14),
            UserPromptCapsuleParser.leadingSlashCommandRanges("/plan /grill-me fix bug"),
        )
        assertTrue(UserPromptCapsuleParser.leadingSlashCommandRanges("/Users/dev/file").isEmpty())
    }
}
