import XCTest
@testable import AntigravityData

final class UserPromptCapsuleParserTests: XCTestCase {

    func testParsesLeadingSlashCommandAndChainedCommands() {
        let single = UserPromptCapsuleParser.parse(
            promptText: "/swarm 发消息后输入框不会自动滚到底",
            attachedMentions: ["/swarm"]
        )
        XCTAssertTrue(single.hasInlineCapsules)
        XCTAssertEqual(
            single.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/swarm", rawToken: "/swarm")),
                .text(" 发消息后输入框不会自动滚到底"),
            ]
        )
        XCTAssertTrue(single.remainingChips.isEmpty)

        let chained = UserPromptCapsuleParser.parse(promptText: "/plan /grill-me 重构认证模块")
        XCTAssertEqual(
            chained.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/plan", rawToken: "/plan")),
                .text(" "),
                .capsule(PromptCapsule(kind: .slashCommand, label: "/grill-me", rawToken: "/grill-me")),
                .text(" 重构认证模块"),
            ]
        )
    }

    func testParsesUpstreamBracketMentionsAndDeduplicatesAttachedChip() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "介绍下是啥 @[conversation:\"修复点击展开闪烁问题\"]",
            attachedMentions: ["@修复点击展开闪烁问题"]
        )
        XCTAssertTrue(parsed.hasInlineCapsules)
        XCTAssertEqual(
            parsed.segments,
            [
                .text("介绍下是啥 "),
                .capsule(
                    PromptCapsule(
                        kind: .conversation,
                        label: "修复点击展开闪烁问题",
                        rawToken: "@[conversation:\"修复点击展开闪烁问题\"]"
                    )
                ),
            ]
        )
        XCTAssertTrue(parsed.remainingChips.isEmpty)
        XCTAssertEqual(parsed.accessibilityText, "介绍下是啥 @修复点击展开闪烁问题")
    }

    func testParsesMidSentenceMultipleMentionsAndLeadingSlashTogether() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "/plan 对比 @[file:\"docs/AGENTS.md\"] 和 @[conversation:\"修复点击展开闪烁问题\"] 里的规则",
            attachedMentions: ["@AGENTS.md", "@修复点击展开闪烁问题", "@rule:coding-style"]
        )
        XCTAssertEqual(
            parsed.segments,
            [
                .capsule(PromptCapsule(kind: .slashCommand, label: "/plan", rawToken: "/plan")),
                .text(" 对比 "),
                .capsule(PromptCapsule(kind: .file, label: "AGENTS.md", rawToken: "@[file:\"docs/AGENTS.md\"]")),
                .text(" 和 "),
                .capsule(
                    PromptCapsule(
                        kind: .conversation,
                        label: "修复点击展开闪烁问题",
                        rawToken: "@[conversation:\"修复点击展开闪烁问题\"]"
                    )
                ),
                .text(" 里的规则"),
            ]
        )
        XCTAssertEqual(
            parsed.remainingChips,
            [PromptCapsule(kind: .rule, label: "coding-style", rawToken: "@rule:coding-style")]
        )
    }

    func testIgnoresPathsEmailsAndMidSentenceSlashes() {
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "/Users/dev/project/AGENTS.md 是什么").hasInlineCapsules)
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "联系 dev@example.com 确认").hasInlineCapsules)
        XCTAssertFalse(UserPromptCapsuleParser.parse(promptText: "fix apps/ios/App/StepCellViews.swift").hasInlineCapsules)
    }

    func testKeepsComposerOnlyAttachedMentionsAsTypedRemainingChips() {
        let parsed = UserPromptCapsuleParser.parse(
            promptText: "解释下核心规范",
            attachedMentions: ["@AGENTS.md", "@shared/", "Skill · go-testing"]
        )
        XCTAssertFalse(parsed.hasInlineCapsules)
        XCTAssertEqual(
            parsed.remainingChips,
            [
                PromptCapsule(kind: .file, label: "AGENTS.md", rawToken: "@AGENTS.md"),
                PromptCapsule(kind: .folder, label: "shared/", rawToken: "@shared/"),
                PromptCapsule(kind: .skill, label: "go-testing", rawToken: "Skill · go-testing"),
            ]
        )
    }
}
