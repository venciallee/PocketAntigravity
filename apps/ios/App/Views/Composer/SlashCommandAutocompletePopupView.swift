import SwiftUI
import AntigravityData

/// Floating, categorized `/` Slash Command & Skill autocomplete card aligned with
/// Antigravity 2.0 Web (`antigravity.google.com`) and `docs/ue/ios/ios-slash.png`.
///
/// Key layout invariants:
/// - Hosted in a parent `ZStack(alignment: .bottom)` above the composer card so it NEVER gets
///   trapped inside the Home project/branch card or crushed by the hero greeting + software keyboard.
/// - Computes explicit bounded height (`min(contentHeight, maxHeight)`) so SwiftUI's `ScrollView`
///   never collapses to a single clipped row, while scrolling smoothly across all matching commands
///   and dynamically discovered workspace/global/plugin skills.
public struct SlashCommandAutocompletePopupView: View {
    public var commands: [SlashCommandItem]
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelect: (SlashCommandItem) -> Void
    public var onDismiss: () -> Void

    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0

    public init(
        commands: [SlashCommandItem],
        language: AppLanguage,
        maxHeight: CGFloat = 340,
        onSelect: @escaping (SlashCommandItem) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.commands = commands
        self.language = language
        self.maxHeight = maxHeight
        self.onSelect = onSelect
        self.onDismiss = onDismiss
    }

    private var actionCommands: [SlashCommandItem] {
        commands.filter { !$0.isSkillSection }
    }

    private var skillCommands: [SlashCommandItem] {
        commands.filter { $0.isSkillSection }
    }

    private var firstCommandId: String? {
        actionCommands.first?.id ?? skillCommands.first?.id
    }

    private var estimatedContentHeight: CGFloat {
        var total: CGFloat = 16 // top + bottom padding
        if !actionCommands.isEmpty {
            total += 28 // Actions section header
            total += CGFloat(actionCommands.count) * 58
        }
        if !skillCommands.isEmpty {
            total += !actionCommands.isEmpty ? 38 : 28 // Divider + Skills section header
            total += CGFloat(skillCommands.count) * 58
        }
        return max(72, total)
    }

    private var resolvedScrollHeight: CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : 46
        let desired = measuredContentHeight > 0 ? measuredContentHeight : estimatedContentHeight
        let upper = max(64, maxHeight - chromeHeight)
        return min(desired, upper)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                // Compact top header bar with live count & explicit dismiss trigger
                HStack(spacing: 8) {
                    Image(systemName: "slash.circle")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(language.t("Commands & Skills", "快捷指令与技能"))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text("\(commands.count)")
                        .font(.system(size: 11, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 1.5)
                        .background(AntigravityTheme.surfaceSheetChip, in: Capsule())

                    Spacer(minLength: 4)

                    Button(action: onDismiss) {
                        Image(systemName: "xmark")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 28, height: 28)
                            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.t("Dismiss slash commands", "关闭快捷指令列表"))
                    .accessibilityIdentifier("composer-slash-dismiss")
                }
                .padding(.horizontal, 14)
                .padding(.top, 10)
                .padding(.bottom, 7)

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredChromeHeight - newHeight) > 1 {
                    measuredChromeHeight = newHeight
                }
            }

            ScrollView(.vertical, showsIndicators: true) {
                VStack(alignment: .leading, spacing: 4) {
                    if !actionCommands.isEmpty {
                        sectionHeader(language.t("Actions", "快捷指令"))
                        ForEach(actionCommands) { cmd in
                            commandRow(cmd, isHighlighted: cmd.id == firstCommandId)
                        }
                    }

                    if !skillCommands.isEmpty {
                        if !actionCommands.isEmpty {
                            Divider()
                                .overlay(AntigravityTheme.subtleDivider)
                                .padding(.vertical, 4)
                                .padding(.horizontal, 8)
                        }
                        sectionHeader(language.t("Skills", "技能"))
                        ForEach(skillCommands) { cmd in
                            commandRow(cmd, isHighlighted: cmd.id == firstCommandId)
                        }
                    }
                }
                .padding(.horizontal, 6)
                .padding(.vertical, 6)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                    if newHeight > 1, abs(measuredContentHeight - newHeight) > 1 {
                        measuredContentHeight = newHeight
                    }
                }
            }
            .frame(height: resolvedScrollHeight)
            .antigravitySoftVerticalScrollEdges()
        }
        .antigravityLiquidGlassPopover(cornerRadius: 24)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-slash-popup")
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title)
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .padding(.horizontal, 10)
            .padding(.top, 4)
            .padding(.bottom, 2)
    }

    private func commandRow(_ cmd: SlashCommandItem, isHighlighted: Bool) -> some View {
        Button {
            onSelect(cmd)
        } label: {
            HStack(spacing: 11) {
                Image(systemName: cmd.icon.sfSymbolName)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(
                        isHighlighted
                            ? AntigravityTheme.accentPeriwinkle
                            : AntigravityTheme.inkLabel
                    )
                    .frame(width: 30, height: 30)
                    .background(
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .fill(
                                isHighlighted
                                    ? AntigravityTheme.surfaceSheetSelectionWash
                                    : AntigravityTheme.surfaceSheetChip
                            )
                    )
                    .fixedSize()

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(cmd.command)
                            .font(.system(size: 14.5, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        if cmd.requiresPaidPlan {
                            badgePill(
                                title: "Pro",
                                foreground: AntigravityTheme.accentPeriwinkle,
                                background: AntigravityTheme.surfaceSheetSelectionWash
                            )
                        } else if let scope = cmd.scopeLabel, !scope.isEmpty {
                            badgePill(
                                title: localizedScope(scope),
                                foreground: AntigravityTheme.inkSecondary,
                                background: AntigravityTheme.surfaceSheetChip
                            )
                        }
                    }

                    Text(localizedSummary(for: cmd))
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }

                Spacer(minLength: 4)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .frame(minHeight: 50, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(isHighlighted ? AntigravityTheme.surfaceSheetChip : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("composer-slash-item-\(cmd.command.dropFirst())")
    }

    private func badgePill(title: String, foreground: Color, background: Color) -> some View {
        Text(title)
            .font(.system(size: 10.5, weight: .semibold))
            .foregroundStyle(foreground)
            .padding(.horizontal, 6)
            .padding(.vertical, 1.5)
            .background(background, in: Capsule())
            .fixedSize()
    }

    private func localizedScope(_ scope: String) -> String {
        switch scope.lowercased() {
        case "workspace", "project": return language.t("Project", "项目")
        case "global": return language.t("Global", "全局")
        case "plugin": return language.t("Plugin", "插件")
        case "built-in": return language.t("Built-in", "内置")
        default: return scope
        }
    }

    private func localizedSummary(for cmd: SlashCommandItem) -> String {
        guard language == .zhHans else { return cmd.summary }
        switch cmd.command.lowercased() {
        case "/plan": return "先探索代码库，再起草可审查的分步实施计划"
        case "/grill-me": return "逐题访谈对齐需求与设计决策，再开始执行"
        case "/goal": return "持续自主推进与验证，直至完整达成目标"
        case "/compact": return "压缩总结当前对话上下文以释放窗口，可附带后续指令"
        case "/schedule": return "在当前对话内设置一次性定时提醒或周期任务"
        case "/browser": return "调用浏览器子代理浏览网页、排查问题或交互测试"
        case "/boost": return "多代理深度推理与对抗验证，攻克复杂难题"
        case "/swarm": return "并行调度多名具名工作代理与验证者协作完成大任务"
        case "/teamwork": return "组建自主代理团队协同推进大型多阶段项目"
        case "/run-workflow": return "生成并审批 Python 动态编排脚本，并行/流水线执行"
        case "/learn": return "将本次会话的经验与纠偏沉淀为持久化规则和技能"
        case "/automation": return "交互式引导创建跨项目定时循环自动化任务"
        case "/plugin": return "安装、启停、管理或创建扩展插件（技能/规则/MCP）"
        case "/voice": return "启动 Gemini Live 双向语音对话模式"
        case "/new": return "清空当前会话视图并新建一段全新对话（别名 /clear）"
        case "/model": return "打开模型与思考深度选择器"
        case "/permissions": return "切换当前对话的权限预设（审查/默认/自动/极速）"
        case "/generative_ui": return "在对话内渲染交互式 HTML 图表、架构图与控件"
        case "/agy-customizations": return "查看与编写规则、技能、插件、Hook 与 MCP 配置"
        case "/antigravity-guide": return "内置 Antigravity 2.0 功能与工作流速查指南"
        case "/conversations": return "列出、搜索、重命名、置顶、归档或新建本地会话"
        case "/mcp-app-development": return "构建、打包、主题化与调试交互式 MCP Apps"
        case "/migrate-agent-settings": return "从 Claude Code / Codex / Cursor / Gemini CLI 导入配置"
        case "/migrate-workflows": return "将旧版 Workflows 迁移为现代 Agent Skills"
        default: return cmd.summary
        }
    }
}
