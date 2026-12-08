import SwiftUI
import AntigravityData

// MARK: - Antigravity 2.0 (v2.33) Step Cards (Subagent, Workflow, Swarm, MCP, Voice Summary, PR Pills, Extended Approvals)

internal struct SubagentStepCardView: View {
    let subagent: SubagentPayload
    let onStop: () -> Void
    @Environment(\.appLanguage) private var lang

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "person.2.wave.2.fill")
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(subagent.role)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text("\(subagent.typeName) · \(subagent.modelLabel)")
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                Spacer()
                Text(subagent.status.localizedTitle(for: lang))
                    .font(.system(size: 10, weight: .bold))
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(AntigravityTheme.accentPeriwinkle.opacity(0.16), in: Capsule())
                    .foregroundStyle(subagent.status == .done ? AntigravityTheme.statusDone : AntigravityTheme.accentPeriwinkle)
            }
            if !subagent.summary.isEmpty {
                Text(subagent.summary)
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(3)
            }
            if subagent.status == .inProgress || subagent.status == .waiting {
                Button(lang.t("Stop Subagent", "停止子代理"), action: onStop)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusError)
            }
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }
}

internal struct DynamicWorkflowStepCardView: View {
    let workflow: DynamicWorkflowPayload
    @Environment(\.appLanguage) private var lang
    @State private var showScript: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Label(lang.t("Dynamic Workflow · \(workflow.currentPhase)", "动态工作流 · \(workflow.currentPhase)"), systemImage: "point.3.connected.trianglepath.dotted")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                Spacer()
                Text("\(workflow.completedAgents)/\(max(1, workflow.totalAgents))")
                    .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Text(workflow.description)
                .font(.system(size: 13))
                .foregroundStyle(AntigravityTheme.inkReading)
            ForEach(workflow.phases) { phase in
                HStack(spacing: 6) {
                    Image(systemName: phase.isCompleted ? "checkmark.circle.fill" : "circle.dashed")
                        .font(.system(size: 12))
                        .foregroundStyle(phase.isCompleted ? AntigravityTheme.statusDone : AntigravityTheme.accentPeriwinkle)
                    Text(phase.name)
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                }
            }
            if !workflow.pythonScript.isEmpty {
                Button(showScript ? lang.t("Hide Python Orchestrator", "隐藏 Python 编排脚本") : lang.t("Inspect Python Orchestrator", "查看 Python 编排脚本")) {
                    showScript.toggle()
                }
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                if showScript {
                    Text(workflow.pythonScript)
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 8))
                }
            }
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }
}

internal struct SwarmStepCardView: View {
    let board: SwarmBoardPayload
    let onOpenBoard: () -> Void
    @Environment(\.appLanguage) private var lang

    var body: some View {
        Button(action: onOpenBoard) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Label(lang.t("Agent Swarm · \(board.title)", "多代理协作 · \(board.title)"), systemImage: "hexagon.fill")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Spacer()
                    Text(lang.t("\(board.members.count) specialists", "\(board.members.count) 位专家"))
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                HStack(spacing: 6) {
                    ForEach(board.members.prefix(4)) { member in
                        Text("@\(member.name)")
                            .font(.system(size: 11, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(AntigravityTheme.surfaceElevated, in: Capsule())
                    }
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
            .padding(12)
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

internal struct McpToolStepCardView: View {
    let mcp: McpToolCallPayload

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Image(systemName: "server.rack")
                    .foregroundStyle(mcp.isError ? AntigravityTheme.statusError : AntigravityTheme.accentPeriwinkle)
                Text("\(mcp.serverName) · \(mcp.toolName)")
                    .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
                if let plugin = mcp.pluginName {
                    Text(plugin)
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.14), in: Capsule())
                }
            }
            let trimmedArgs = mcp.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmedArgs.isEmpty && trimmedArgs != "{}" {
                Text(trimmedArgs)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
            }
            if let res = mcp.resultPreview, !res.isEmpty {
                Text(res)
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(mcp.isError ? AntigravityTheme.statusError : AntigravityTheme.inkLabel)
                    .lineLimit(3)
                    .padding(8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 8))
            }
        }
        .padding(11)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
    }
}

internal struct VoiceCallSummaryCardView: View {
    let summary: VoiceCallTranscriptSummary
    @Environment(\.appLanguage) private var lang
    @State private var isExpanded: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button {
                isExpanded.toggle()
            } label: {
                HStack {
                    Image(systemName: "waveform.circle.fill")
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(summary.summaryText)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .multilineTextAlignment(.leading)
                    Spacer()
                    Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                        .font(.system(size: 11))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
            .buttonStyle(.plain)
            if isExpanded {
                ForEach(summary.turns) { turn in
                    Text("\(turn.isUser ? lang.t("You", "我") : "Gemini"): \(turn.transcript)")
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
        }
        .padding(11)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(AntigravityTheme.accentPeriwinkle.opacity(0.25), lineWidth: 1))
    }
}

internal struct GitHubPRStatusPillsRow: View {
    let pullRequests: [GitHubPullRequestInfo]
    var onAppearPRs: () -> Void = {}
    var onOpenPR: (GitHubPullRequestInfo) -> Void = { _ in }

    @Environment(\.openURL) private var openURL

    private func accentColor(for state: GitHubPullRequestInfo.PRState) -> Color {
        switch state {
        case .open:
            return AntigravityTheme.statusDone
        case .merged:
            return AntigravityTheme.statusMerged
        case .closed:
            return AntigravityTheme.statusError
        case .draft, .unknown:
            return AntigravityTheme.inkSecondary
        }
    }

    private func iconName(for state: GitHubPullRequestInfo.PRState) -> String {
        switch state {
        case .merged:
            return "arrow.triangle.merge"
        case .closed:
            return "xmark.circle"
        case .open, .draft, .unknown:
            return "arrow.triangle.pull"
        }
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(pullRequests) { pr in
                    if let url = URL(string: pr.url) {
                        let tint = accentColor(for: pr.state)
                        Button {
                            onOpenPR(pr)
                            openURL(url)
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: iconName(for: pr.state))
                                    .font(.system(size: 11, weight: .semibold))
                                Text("\(pr.ownerRepo) #\(pr.number)")
                                    .font(.system(size: 12, weight: .semibold, design: .monospaced))
                                if pr.state != .unknown {
                                    Text(pr.state.rawValue.uppercased())
                                        .font(.system(size: 9.5, weight: .bold))
                                        .padding(.horizontal, 5)
                                        .padding(.vertical, 2)
                                        .background(tint.opacity(0.18), in: Capsule())
                                }
                            }
                            .foregroundStyle(tint)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(AntigravityTheme.surfaceCard, in: Capsule())
                            .overlay(Capsule().stroke(tint.opacity(0.32), lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.vertical, 1)
            .padding(.horizontal, 1)
        }
        .task(id: pullRequests.map(\.canonicalKey).joined(separator: ",")) {
            onAppearPRs()
        }
    }
}

public struct StepInlineApprovalCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public let step: CascadeStep
    public let requested: RequestedInteraction

    public init(
        store: AntigravitySessionStore,
        step: CascadeStep,
        requested: RequestedInteraction
    ) {
        self.store = store
        self.step = step
        self.requested = requested
    }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct CardDescriptor {
        let icon: String
        let iconTintIsWarning: Bool
        let title: String
        let detail: String
        let secondaryNote: String?
        let supportsScopedAllow: Bool
    }

    private enum ApprovalOptionKind: Hashable {
        case allowOnce
        case allowInConversation
        case alwaysAllow
        case reject
    }

    private struct ApprovalOptionRow: Identifiable {
        let number: Int
        let kind: ApprovalOptionKind
        let title: String
        let subtitle: String?
        let accessibilityId: String

        var id: ApprovalOptionKind { kind }
    }

    @State private var selectedOption: ApprovalOptionKind = .allowOnce
    @State private var rejectReasonText: String = ""
    @State private var isCommandDetailSheetPresented: Bool = false
    @FocusState private var isRejectReasonFocused: Bool

    private var descriptor: CardDescriptor {
        switch requested.kind {
        case .runCommand:
            let resolvedCmd = requested.runCommand?.proposedCommandLine
                ?? step.runCommand?.proposedCommandLine
                ?? step.runCommand?.commandLine
                ?? ""
            return CardDescriptor(
                icon: "terminal",
                iconTintIsWarning: false,
                title: lang.t("Allow running this command?", "允许运行此命令？"),
                detail: resolvedCmd.isEmpty
                    ? lang.t("Confirm pending terminal command", "确认待执行的终端命令")
                    : resolvedCmd,
                secondaryNote: nil,
                supportsScopedAllow: true
            )
        case .permission:
            let spec = requested.permission
            let action = spec?.action ?? "action"
            let lowerAction = action.lowercased()
            let target = spec?.target ?? "*"
            let allowScopes = (spec?.persistSuggestionType != .blocked)
            let isUnsandboxed = (lowerAction == "unsandboxed")
            let isCommand = (lowerAction == "command" || isUnsandboxed)
            let isFile = ApprovalDisplayFormatter.isFileAction(action)
            let icon: String = {
                if isUnsandboxed { return "exclamationmark.triangle" }
                if isCommand { return "terminal" }
                if lowerAction == "list_dir" || lowerAction == "create_directory" { return "folder" }
                if isFile { return "doc.text" }
                return "shield"
            }()
            let title = ApprovalDisplayFormatter.permissionQuestionTitle(
                action: action,
                fallbackDescription: spec?.actionDescription,
                pluginName: spec?.pluginName,
                language: lang
            )
            let detail = ApprovalDisplayFormatter.formattedPermissionTarget(action: action, target: target)
            let cautionNote = isUnsandboxed
                ? lang.t(
                    "Confirm the command is safe to run outside the sandbox with full network and disk access.",
                    "请确认该命令安全，它将在沙箱外运行并拥有完整的网络与磁盘访问权限。"
                )
                : spec?.reason
            return CardDescriptor(
                icon: icon,
                iconTintIsWarning: isUnsandboxed,
                title: title,
                detail: detail.isEmpty ? action : detail,
                secondaryNote: cautionNote,
                supportsScopedAllow: allowScopes
            )
        case .filePermission:
            let rawPath = requested.filePermission?.absolutePathUri
                ?? step.viewFile?.fileUri
                ?? step.codeAction?.targetFileUri
                ?? ""
            let cleanedPath = ApprovalDisplayFormatter.abbreviateHomePath(rawPath)
            let isDir = requested.filePermission?.isDirectory ?? (step.type == .listDirectory)
            return CardDescriptor(
                icon: isDir ? "folder" : "doc.text",
                iconTintIsWarning: false,
                title: isDir
                    ? lang.t("Allow access to this folder?", "允许访问此文件夹？")
                    : lang.t("Allow access to this path?", "允许访问此路径？"),
                detail: cleanedPath.isEmpty
                    ? lang.t("Confirm access to workspace or external file", "确认访问工作区或外部文件")
                    : cleanedPath,
                secondaryNote: requested.filePermission?.blockReason,
                supportsScopedAllow: true
            )
        case .executeUrl, .openBrowserUrl, .browserAction, .executeBrowserJavascript,
             .captureBrowserScreenshot, .clickBrowserPixel, .openBrowserSetup, .confirmBrowserSetup:
            let domain = requested.executeUrl?.domain ?? lang.t("Browser", "浏览器")
            let detail = requested.executeUrl?.url
                ?? requested.rawSummary
                ?? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作")
            return CardDescriptor(
                icon: "safari",
                iconTintIsWarning: false,
                title: lang.t("Allow browser action on \(domain)?", "允许在 \(domain) 执行浏览器操作？"),
                detail: detail.isEmpty ? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作") : detail,
                secondaryNote: nil,
                supportsScopedAllow: true
            )
        case .downloadUrl:
            let file = requested.downloadUrl?.fileName ?? "file"
            let origin = requested.downloadUrl?.origin ?? ""
            return CardDescriptor(
                icon: "arrow.down.circle",
                iconTintIsWarning: false,
                title: lang.t("Allow downloading \(file)?", "允许下载 \(file)？"),
                detail: lang.t("From \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")", "从 \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")"),
                secondaryNote: nil,
                supportsScopedAllow: true
            )
        case .browserUpload:
            let files = requested.browserUpload?.fileNames.joined(separator: ", ") ?? "files"
            return CardDescriptor(
                icon: "arrow.up.doc",
                iconTintIsWarning: false,
                title: lang.t("Allow uploading files?", "允许上传文件？"),
                detail: lang.t("Upload \(files) to \(requested.browserUpload?.origin ?? "site")", "上传 \(files) 至 \(requested.browserUpload?.origin ?? "站点")"),
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        case .workflowScript:
            return CardDescriptor(
                icon: "flowchart",
                iconTintIsWarning: false,
                title: lang.t("Allow running workflow script?", "允许运行动态工作流脚本？"),
                detail: requested.workflowScript?.title ?? lang.t("Python orchestrator script", "Python 编排脚本"),
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        case .mcp:
            let server = requested.mcpServerName ?? step.mcpToolCall?.serverName ?? "MCP"
            let tool = requested.mcpToolName ?? step.mcpToolCall?.toolName ?? "tool"
            return CardDescriptor(
                icon: "wrench.and.screwdriver",
                iconTintIsWarning: false,
                title: lang.t("Allow \(server) tool action?", "允许调用 \(server) 工具？"),
                detail: tool,
                secondaryNote: requested.rawSummary,
                supportsScopedAllow: true
            )
        case .sendCommandInput:
            let stdinText = requested.rawSummary ?? step.runCommand?.commandLine ?? lang.t("Send input to running terminal process", "向运行中的终端进程发送输入")
            return CardDescriptor(
                icon: "terminal",
                iconTintIsWarning: false,
                title: lang.t("Allow sending terminal input?", "允许发送终端输入？"),
                detail: stdinText,
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        case .readUrlContent:
            return CardDescriptor(
                icon: "globe",
                iconTintIsWarning: false,
                title: lang.t("Allow fetching this URL?", "允许读取此网页？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to fetch external web content", "允许 Agent 读取外部网页内容"),
                secondaryNote: nil,
                supportsScopedAllow: true
            )
        case .deploy:
            return CardDescriptor(
                icon: "paperplane",
                iconTintIsWarning: false,
                title: lang.t("Allow this deployment?", "允许执行部署？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to proceed with deployment", "允许 Agent 执行部署"),
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        case .runExtensionCode:
            return CardDescriptor(
                icon: "puzzlepiece.extension",
                iconTintIsWarning: false,
                title: lang.t("Allow extension action?", "允许执行扩展操作？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to execute IDE extension action", "允许 Agent 执行 IDE 扩展操作"),
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        default:
            let fallbackCandidates: [String?] = [
                requested.rawSummary,
                requested.filePermission.map { ApprovalDisplayFormatter.abbreviateHomePath($0.absolutePathUri) },
                step.viewFile.map { ApprovalDisplayFormatter.abbreviateHomePath($0.fileUri) },
                step.codeAction.map { ApprovalDisplayFormatter.abbreviateHomePath($0.targetFileUri) },
                step.search?.query,
                step.runCommand?.commandLine
            ]
            let fallbackDetail = fallbackCandidates
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first(where: { !$0.isEmpty })
                ?? lang.t("Step \(step.stepIndex + 1) is waiting for your approval to continue.", "第 \(step.stepIndex + 1) 步正等待你的审批以继续。")
            let title: String = {
                if step.type == .notifyUser {
                    return lang.t("Ready for your review", "等待你的审查")
                }
                if let key = requested.rawMemberKey, !key.isEmpty, key != "approvalInteraction" {
                    return lang.t("Allow \(key)?", "允许 \(key)？")
                }
                return lang.t("Allow this action?", "允许执行此操作？")
            }()
            return CardDescriptor(
                icon: "shield",
                iconTintIsWarning: false,
                title: title,
                detail: fallbackDetail,
                secondaryNote: nil,
                supportsScopedAllow: false
            )
        }
    }

    private func options(for info: CardDescriptor) -> [ApprovalOptionRow] {
        var rows: [ApprovalOptionRow] = [
            ApprovalOptionRow(
                number: 1,
                kind: .allowOnce,
                title: lang.t("Yes, allow this time", "允许本次"),
                subtitle: nil,
                accessibilityId: "btn-approval-option-once-\(step.stepIndex)"
            )
        ]
        if info.supportsScopedAllow {
            rows.append(
                ApprovalOptionRow(
                    number: 2,
                    kind: .allowInConversation,
                    title: lang.t("Yes, and always allow in this conversation", "本对话内始终允许"),
                    subtitle: nil,
                    accessibilityId: "btn-approval-option-chat-\(step.stepIndex)"
                )
            )
            rows.append(
                ApprovalOptionRow(
                    number: 3,
                    kind: .alwaysAllow,
                    title: lang.t("Yes, and always allow", "始终允许"),
                    subtitle: nil,
                    accessibilityId: "btn-approval-option-always-\(step.stepIndex)"
                )
            )
        }
        rows.append(
            ApprovalOptionRow(
                number: rows.count + 1,
                kind: .reject,
                title: lang.t("No", "拒绝"),
                subtitle: lang.t("(tell the agent what to do instead)", "（可告诉 Agent 改怎么做）"),
                accessibilityId: "btn-approval-option-deny-\(step.stepIndex)"
            )
        )
        return rows
    }

    private func submitSelectedOption() {
        guard !store.isSubmittingApproval(for: step) else { return }
        isRejectReasonFocused = false
        switch selectedOption {
        case .allowOnce:
            store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .allowOnce, stepOverride: step)
        case .allowInConversation:
            store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .allowInConversation, stepOverride: step)
        case .alwaysAllow:
            store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .alwaysAllow, stepOverride: step)
        case .reject:
            let feedback = rejectReasonText.trimmingCharacters(in: .whitespacesAndNewlines)
            store.resolveWaitingStep(
                stepIndex: step.stepIndex,
                decision: .reject,
                stepOverride: step,
                denialFeedback: feedback.isEmpty ? nil : feedback
            )
        }
    }

    public var body: some View {
        let isStaticVerificationFixture = store.isVerificationMode && !store.isLiveBackendConnected
        if requested.kind == .runCommand && isStaticVerificationFixture {
            let resolvedCmd = requested.runCommand?.proposedCommandLine
                ?? step.runCommand?.proposedCommandLine
                ?? step.runCommand?.commandLine
                ?? ""
            InlineCommandApprovalCardView(
                store: store,
                commandLine: resolvedCmd,
                stepIndex: step.stepIndex,
                hostName: store.activeSummary?.originHostName ?? store.activeHost.hostname
            )
        } else if requested.kind == .askQuestion || requested.kind == .elicitation {
            Button {
                store.syncActiveLiveQuestionFromSteps(stepIndex: step.stepIndex)
                store.presentedSheet = .askQuestion(stepIndex: step.stepIndex)
            } label: {
                HStack(spacing: 10) {
                    Image(systemName: "list.bullet.rectangle.portrait")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(lang.t("Question Pending", "待回答问题"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Text(requested.askQuestion?.question ?? requested.rawSummary ?? lang.t("Tap to answer agent question", "点击回答 Agent 的问题"))
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(3)
                    }
                    Spacer(minLength: 6)
                    Text(lang.t("Answer", "回答"))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 34)
                        .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                }
                .padding(14)
                .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("card-step-approval-\(step.stepIndex)")
        } else if requested.isUnrecognizedWireMember && (requested.rawMemberKey?.isEmpty != false) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Image(systemName: "desktopcomputer.and.arrow.down")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(lang.t("Approve on Desktop", "请在桌面端处理此审批"))
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                    Spacer()
                    if let fieldNum = requested.rawWireFieldNumber {
                        Text("#\(fieldNum)")
                            .font(.system(size: 10.5, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }

                if let summary = requested.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !summary.isEmpty {
                    Text(summary)
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(2)
                        .lineLimit(4)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                Text(
                    lang.t(
                        "This Antigravity Desktop host requested a newer interaction schema. Approve or deny it directly in Antigravity Desktop, then refresh.",
                        "此 Antigravity 桌面端请求了较新版协议的审批类型。请直接在桌面端批准或拒绝后点击刷新。"
                    )
                )
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                Button {
                    store.syncStepsForCascade(step.cascadeId, pollUntilIdle: false, forceRefresh: true)
                } label: {
                    Label(lang.t("Refresh Status", "刷新状态"), systemImage: "arrow.clockwise")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-step-approval-refresh-\(step.stepIndex)")
            }
            .padding(14)
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-step-approval-desktop-required-\(step.stepIndex)")
        } else {
            let info = descriptor
            let optionRows = options(for: info)
            let canExpandDetail = info.detail.count > 84 || info.detail.contains("\n")
            let isSubmitting = store.isSubmittingApproval(for: step)
            let failureMessage = store.approvalFailureMessage(for: step)?.trimmingCharacters(in: .whitespacesAndNewlines)
            let cardShape = RoundedRectangle(cornerRadius: 22, style: .continuous)

            VStack(alignment: .leading, spacing: 10) {
                if let subRole = step.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !subRole.isEmpty {
                    HStack(spacing: 6) {
                        Image(systemName: step.subagentTypeName?.lowercased() == "browser" ? "globe" : "cpu")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(subRole)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }

                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: info.icon)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(info.iconTintIsWarning ? AntigravityTheme.statusWaiting : AntigravityTheme.inkSecondary)
                        .frame(width: 26, height: 26)
                        .background(
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .fill(info.iconTintIsWarning ? AntigravityTheme.surfaceAmberTint : AntigravityTheme.surfaceSubtleBox)
                        )
                        .accessibilityHidden(true)

                    Text(info.title)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.top, 2)

                    if canExpandDetail {
                        Button {
                            AntigravityHaptics.lightImpact()
                            isCommandDetailSheetPresented = true
                        } label: {
                            Image(systemName: "arrow.up.left.and.arrow.down.right")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 30, height: 30)
                                .background(AntigravityTheme.surfaceSubtleBox, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92))
                        .accessibilityLabel(lang.t("Expand full command", "展开完整命令"))
                        .accessibilityIdentifier("btn-approval-expand-\(step.stepIndex)")
                    }
                }

                if !isSubmitting, let failure = failureMessage, !failure.isEmpty {
                    HStack(alignment: .top, spacing: 6) {
                        Image(systemName: "exclamationmark.circle.fill")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .padding(.top, 1.5)
                        Text(
                            lang.t(
                                "Submission failed: \(failure). Please try again.",
                                "刚才提交失败：\(failure)，请重试"
                            )
                        )
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.statusError)
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    .accessibilityIdentifier("label-approval-failure-\(step.stepIndex)")
                }

                // Reason / unsandboxed risk note directly below title (natural Browser 2.38.0 reading order)
                if let note = info.secondaryNote?.trimmingCharacters(in: .whitespacesAndNewlines), !note.isEmpty {
                    if info.iconTintIsWarning {
                        HStack(alignment: .top, spacing: 7) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.statusWaiting)
                                .padding(.top, 1)
                            Text(note)
                                .font(.system(size: 12, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceAmberTint, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    } else {
                        Text(note)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineSpacing(2)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }

                // Scrollable, selectable monospaced target/command box (never collapses in safeAreaInset)
                ApprovalScrollableCodeBox(
                    text: info.detail,
                    lineSpacing: 2.5,
                    horizontalPadding: 11,
                    verticalPadding: 9,
                    maxHeight: 104
                )

                VStack(spacing: 4) {
                    ForEach(optionRows) { option in
                        let isSelected = (selectedOption == option.kind)
                        let rowShape = RoundedRectangle(cornerRadius: 11, style: .continuous)
                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                selectedOption = option.kind
                            }
                            if option.kind == .reject {
                                isRejectReasonFocused = true
                            } else {
                                isRejectReasonFocused = false
                            }
                        } label: {
                            HStack(alignment: .top, spacing: 10) {
                                Text("\(option.number)")
                                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(isSelected ? Color.white : AntigravityTheme.inkSecondary)
                                    .frame(width: 20, height: 20)
                                    .background(
                                        RoundedRectangle(cornerRadius: 6, style: .continuous)
                                            .fill(isSelected ? AntigravityTheme.accentCobaltCTA : AntigravityTheme.surfaceSheetChip)
                                    )
                                    .padding(.top, 1)

                                HStack(spacing: 4) {
                                    Text(option.title)
                                        .font(.system(size: 13.5, weight: isSelected ? .medium : .regular))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                    if let sub = option.subtitle {
                                        Text(sub)
                                            .font(.system(size: 12.5))
                                            .foregroundStyle(AntigravityTheme.inkMuted)
                                            .lineLimit(1)
                                    }
                                }
                                .lineLimit(2)
                                .multilineTextAlignment(.leading)

                                Spacer(minLength: 4)

                                if isSelected {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 12, weight: .bold))
                                        .foregroundStyle(AntigravityTheme.accentCobaltCTA)
                                        .padding(.top, 3)
                                }
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 8)
                            .frame(maxWidth: .infinity, minHeight: 40, alignment: .leading)
                            .background(
                                rowShape.fill(isSelected ? AntigravityTheme.surfaceSheetSelectionWash : Color.clear)
                            )
                            .overlay(
                                rowShape.strokeBorder(
                                    isSelected ? AntigravityTheme.borderEffortSelection : Color.clear,
                                    lineWidth: 1
                                )
                            )
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(isSubmitting)
                        .opacity(isSubmitting ? 0.6 : 1.0)
                        .accessibilityAddTraits(isSelected ? .isSelected : [])
                        .accessibilityIdentifier(option.accessibilityId)
                    }
                }

                if selectedOption == .reject {
                    TextField(
                        lang.t("Tell the agent what to do instead (optional)", "告诉 Agent 改怎么做（可选）"),
                        text: $rejectReasonText,
                        axis: .vertical
                    )
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1...3)
                    .focused($isRejectReasonFocused)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 9)
                    .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .strokeBorder(AntigravityTheme.borderEffortSelection, lineWidth: 1)
                    )
                    .disabled(isSubmitting)
                    .submitLabel(.send)
                    .onSubmit {
                        submitSelectedOption()
                    }
                    .accessibilityIdentifier("field-approval-reject-reason-\(step.stepIndex)")
                }

                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)

                HStack(spacing: 8) {
                    if !info.supportsScopedAllow && step.type == .notifyUser && !store.activeArtifacts.isEmpty {
                        Button {
                            store.currentRoute = .planReview
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: "doc.text.magnifyingglass")
                                    .font(.system(size: 12, weight: .semibold))
                                Text(lang.t("Review Plan", "审查方案"))
                                    .font(.system(size: 13, weight: .semibold))
                            }
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .frame(minHeight: 36)
                        }
                        .buttonStyle(.plain)
                    }

                    Spacer(minLength: 4)

                    Button {
                        guard !isSubmitting else { return }
                        AntigravityHaptics.softImpact()
                        isRejectReasonFocused = false
                        rejectReasonText = ""
                        store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .reject, stepOverride: step)
                    } label: {
                        Text(lang.t("Skip", "跳过"))
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 12)
                            .frame(minHeight: 38)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95))
                    .disabled(isSubmitting)
                    .opacity(isSubmitting ? 0.45 : 1.0)
                    .accessibilityIdentifier("btn-step-deny-\(step.stepIndex)")

                    Button {
                        AntigravityHaptics.lightImpact()
                        submitSelectedOption()
                    } label: {
                        HStack(spacing: 6) {
                            if isSubmitting {
                                ProgressView()
                                    .controlSize(.mini)
                                    .tint(.white)
                                Text(lang.t("Submitting...", "提交中…"))
                                    .font(.system(size: 13.5, weight: .semibold))
                            } else {
                                Text(selectedOption == .reject ? lang.t("Send", "发送") : lang.t("Submit", "提交"))
                                    .font(.system(size: 13.5, weight: .semibold))
                                Image(systemName: "return")
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .opacity(0.84)
                            }
                        }
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 38)
                        .background(
                            AntigravityTheme.accentCobaltCTA.opacity(isSubmitting ? 0.78 : 1.0),
                            in: Capsule()
                        )
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95))
                    .disabled(isSubmitting)
                    .accessibilityIdentifier("btn-step-approve-\(step.stepIndex)")
                }
            }
            .padding(14)
            .background(cardShape.fill(AntigravityTheme.surfaceCard))
            .overlay(
                cardShape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .shadow(
                color: colorScheme == .light ? AntigravityTheme.glassShadow : .clear,
                radius: colorScheme == .light ? 12 : 0,
                x: 0,
                y: colorScheme == .light ? 3 : 0
            )
            .onChange(of: step.stepIndex) { _, _ in
                selectedOption = .allowOnce
                rejectReasonText = ""
                isRejectReasonFocused = false
            }
            .sheet(isPresented: $isCommandDetailSheetPresented) {
                ApprovalCommandDetailSheet(
                    title: info.title,
                    commandText: info.detail,
                    reasonText: info.secondaryNote,
                    lang: lang
                )
                .antigravityAdaptiveSheet(detents: [.medium, .large])
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-step-approval-\(step.stepIndex)")
        }
    }
}

/// Single-pass self-sizing scrollable code box for approval cards.
/// Uses a hidden `.fixedSize(horizontal: false, vertical: true)` text anchor capped at `maxHeight`
/// so short commands grow naturally to their content height and long commands cap cleanly with
/// vertical scrolling — never collapsing to near-zero height inside `safeAreaInset` or `UIHostingController`.
internal struct ApprovalScrollableCodeBox: View {
    let text: String
    let lineSpacing: CGFloat
    let horizontalPadding: CGFloat
    let verticalPadding: CGFloat
    let maxHeight: CGFloat

    init(
        text: String,
        lineSpacing: CGFloat = 2.5,
        horizontalPadding: CGFloat = 11,
        verticalPadding: CGFloat = 9,
        maxHeight: CGFloat = 104
    ) {
        self.text = text
        self.lineSpacing = lineSpacing
        self.horizontalPadding = horizontalPadding
        self.verticalPadding = verticalPadding
        self.maxHeight = maxHeight
    }

    private var formattedText: some View {
        Text(text)
            .font(.system(size: 12.5, design: .monospaced))
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, verticalPadding)
    }

    var body: some View {
        formattedText
            .hidden()
            .accessibilityHidden(true)
            .frame(minHeight: 36, maxHeight: maxHeight, alignment: .topLeading)
            .clipped()
            .overlay {
                ScrollView(.vertical, showsIndicators: true) {
                    formattedText
                        .textSelection(.enabled)
                }
                .scrollBounceBehavior(.basedOnSize)
            }
            .background(
                AntigravityTheme.surfaceCodeBlock,
                in: RoundedRectangle(cornerRadius: 12, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

/// Native iOS adaptive sheet showing the full, selectable command/detail text for long approvals.
private struct ApprovalCommandDetailSheet: View {
    let title: String
    let commandText: String
    let reasonText: String?
    let lang: AppLanguage

    @Environment(\.dismiss) private var dismiss
    @State private var didCopy: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                Text(title)
                    .font(.system(size: 16.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer(minLength: 4)
                Button {
                    #if canImport(UIKit)
                    UIPasteboard.general.string = commandText
                    #endif
                    AntigravityHaptics.lightImpact()
                    didCopy = true
                } label: {
                    Label(
                        didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                        systemImage: didCopy ? "checkmark" : "doc.on.doc"
                    )
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentCobaltCTA)
                    .padding(.horizontal, 10)
                    .frame(minHeight: 32)
                    .background(AntigravityTheme.surfaceSheetSelectionWash, in: Capsule())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94))

                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 32, height: 32)
                        .background(AntigravityTheme.surfaceSheetChip, in: Circle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92))
            }

            if let reasonText, !reasonText.isEmpty {
                Text(reasonText)
                    .font(.system(size: 13))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            ScrollView {
                Text(commandText)
                    .font(.system(size: 13, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineSpacing(3)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
            }
            .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
        .padding(16)
        .antigravitySheetContentBackground(isPresentedAsNativeSheet: true)
    }
}

internal struct InlineGenericInteractionCardView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let interaction: RequestedInteraction

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: interaction.kind == .askQuestion ? "questionmark.bubble" : "checkmark.shield")
                    .font(.system(size: 13.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(interaction.kind == .askQuestion ? lang.t("Agent needs your input", "Agent 需要你的输入") : lang.t("Permission required", "需要权限审批"))
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
            }

            if let qa = interaction.askQuestion {
                Text(qa.question)
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Button {
                    store.presentedSheet = .askQuestion(stepIndex: step.stepIndex)
                } label: {
                    Text(lang.t("Review & Answer", "查看并回答"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(AntigravityTheme.accentCobaltCTA)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97))
            } else {
                let targetText = interaction.filePermission?.absolutePathUri
                    ?? interaction.permission?.target
                    ?? lang.t("Workspace action", "工作区操作")
                Text(targetText)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(3)
                HStack(spacing: 10) {
                    Button {
                        store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .reject, stepOverride: step)
                    } label: {
                        Text(lang.t("Deny", "拒绝"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(AntigravityTheme.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))

                    Button {
                        store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .allowOnce, stepOverride: step)
                    } label: {
                        Text(lang.t("Allow Once", "仅允许一次"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(Color.white)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(AntigravityTheme.accentCobaltCTA)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                }
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }
}

// MARK: - Referenced Artifact / File Pills

internal struct ReferencedFilePillsRow: View {
    let paths: [String]
    let onTap: (String) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(paths, id: \.self) { rawPath in
                    Button {
                        onTap(rawPath)
                    } label: {
                        HStack(spacing: 6) {
                            AntigravityFileIconView(path: rawPath, size: 16)
                            Text(MarkdownLinkFormatting.shortFileBadge(rawPath))
                                .font(.system(size: 12, weight: .medium, design: .monospaced))
                                .lineLimit(1)
                        }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.12))
                        .overlay(
                            Capsule()
                                .stroke(AntigravityTheme.accentPeriwinkle.opacity(0.26), lineWidth: 1)
                        )
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}
