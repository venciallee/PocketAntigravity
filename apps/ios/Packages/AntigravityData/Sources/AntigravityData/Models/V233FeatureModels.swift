import Foundation

// MARK: - Model Quota & Usage (v2.31 - v2.33)

/// Dual-pool model quota & usage telemetry surfaced in the Model Picker (`View Usage`).
public struct ModelUsageQuota: Codable, Sendable, Equatable {
    public var geminiWeeklyRemaining: Double
    public var geminiFiveHourRemaining: Double
    public var partnerWeeklyRemaining: Double
    public var partnerFiveHourRemaining: Double
    public var aiCreditOveragesEnabled: Bool
    public var planDisplayName: String
    public var updatedAt: Date
    public var geminiWeeklyResetLabel: String
    public var geminiFiveHourResetLabel: String
    public var partnerWeeklyResetLabel: String
    public var partnerFiveHourResetLabel: String

    private enum CodingKeys: String, CodingKey {
        case geminiWeeklyRemaining
        case geminiFiveHourRemaining
        case partnerWeeklyRemaining
        case partnerFiveHourRemaining
        case aiCreditOveragesEnabled
        case planDisplayName
        case updatedAt
        case geminiWeeklyResetLabel
        case geminiFiveHourResetLabel
        case partnerWeeklyResetLabel
        case partnerFiveHourResetLabel
    }

    public init(
        geminiWeeklyRemaining: Double = 1.0,
        geminiFiveHourRemaining: Double = 1.0,
        partnerWeeklyRemaining: Double = 1.0,
        partnerFiveHourRemaining: Double = 1.0,
        aiCreditOveragesEnabled: Bool = false,
        planDisplayName: String = "Google AI Pro",
        updatedAt: Date = Date(),
        geminiWeeklyResetLabel: String = "",
        geminiFiveHourResetLabel: String = "",
        partnerWeeklyResetLabel: String = "",
        partnerFiveHourResetLabel: String = ""
    ) {
        self.geminiWeeklyRemaining = min(1.0, max(0.0, geminiWeeklyRemaining))
        self.geminiFiveHourRemaining = min(1.0, max(0.0, geminiFiveHourRemaining))
        self.partnerWeeklyRemaining = min(1.0, max(0.0, partnerWeeklyRemaining))
        self.partnerFiveHourRemaining = min(1.0, max(0.0, partnerFiveHourRemaining))
        self.aiCreditOveragesEnabled = aiCreditOveragesEnabled
        self.planDisplayName = planDisplayName
        self.updatedAt = updatedAt
        self.geminiWeeklyResetLabel = geminiWeeklyResetLabel
        self.geminiFiveHourResetLabel = geminiFiveHourResetLabel
        self.partnerWeeklyResetLabel = partnerWeeklyResetLabel
        self.partnerFiveHourResetLabel = partnerFiveHourResetLabel
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.geminiWeeklyRemaining = min(1.0, max(0.0, (try? c.decode(Double.self, forKey: .geminiWeeklyRemaining)) ?? 1.0))
        self.geminiFiveHourRemaining = min(1.0, max(0.0, (try? c.decode(Double.self, forKey: .geminiFiveHourRemaining)) ?? 1.0))
        self.partnerWeeklyRemaining = min(1.0, max(0.0, (try? c.decode(Double.self, forKey: .partnerWeeklyRemaining)) ?? 1.0))
        self.partnerFiveHourRemaining = min(1.0, max(0.0, (try? c.decode(Double.self, forKey: .partnerFiveHourRemaining)) ?? 1.0))
        self.aiCreditOveragesEnabled = (try? c.decode(Bool.self, forKey: .aiCreditOveragesEnabled)) ?? false
        self.planDisplayName = (try? c.decode(String.self, forKey: .planDisplayName)) ?? "Google AI Pro"
        self.updatedAt = (try? c.decode(Date.self, forKey: .updatedAt)) ?? Date()
        self.geminiWeeklyResetLabel = (try? c.decode(String.self, forKey: .geminiWeeklyResetLabel)) ?? ""
        self.geminiFiveHourResetLabel = (try? c.decode(String.self, forKey: .geminiFiveHourResetLabel)) ?? ""
        self.partnerWeeklyResetLabel = (try? c.decode(String.self, forKey: .partnerWeeklyResetLabel)) ?? ""
        self.partnerFiveHourResetLabel = (try? c.decode(String.self, forKey: .partnerFiveHourResetLabel)) ?? ""
    }

    public var geminiWeeklyPercent: Int { Int((geminiWeeklyRemaining * 100.0).rounded()) }
    public var geminiFiveHourPercent: Int { Int((geminiFiveHourRemaining * 100.0).rounded()) }
    public var partnerWeeklyPercent: Int { Int((partnerWeeklyRemaining * 100.0).rounded()) }
    public var partnerFiveHourPercent: Int { Int((partnerFiveHourRemaining * 100.0).rounded()) }

    public func resolvedGeminiWeeklyResetText(for language: AppLanguage) -> String? {
        Self.localizedResetLabel(geminiWeeklyResetLabel, for: language)
    }

    public func resolvedGeminiFiveHourResetText(for language: AppLanguage) -> String? {
        Self.localizedResetLabel(geminiFiveHourResetLabel, for: language)
    }

    public func resolvedPartnerWeeklyResetText(for language: AppLanguage) -> String? {
        Self.localizedResetLabel(partnerWeeklyResetLabel, for: language)
    }

    public func resolvedPartnerFiveHourResetText(for language: AppLanguage) -> String? {
        Self.localizedResetLabel(partnerFiveHourResetLabel, for: language)
    }

    /// Formats an ISO-8601 UTC timestamp or epoch seconds/millis into a compact duration token
    /// such as `6d 16h`, `2h 4m`, `45m`, or `<1m`.
    public static func formatResetCountdown(fromISOOrEpoch raw: String?, now: Date = Date()) -> String? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        let targetDate: Date? = {
            if let numeric = Double(trimmed) {
                let seconds = numeric > 10_000_000_000 ? numeric / 1000.0 : numeric
                return Date(timeIntervalSince1970: seconds)
            }
            let fracFormatter = ISO8601DateFormatter()
            fracFormatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            if let parsed = fracFormatter.date(from: trimmed) {
                return parsed
            }
            let basicFormatter = ISO8601DateFormatter()
            basicFormatter.formatOptions = [.withInternetDateTime]
            return basicFormatter.date(from: trimmed)
        }()
        guard let targetDate else { return nil }
        return formatResetCountdown(targetDate: targetDate, now: now)
    }

    public static func formatResetCountdown(targetDate: Date, now: Date = Date()) -> String {
        let remainingSeconds = max(0, Int(targetDate.timeIntervalSince(now)))
        if remainingSeconds < 60 { return "<1m" }
        let totalMinutes = remainingSeconds / 60
        let days = totalMinutes / (60 * 24)
        let hours = (totalMinutes % (60 * 24)) / 60
        let minutes = totalMinutes % 60
        if days > 0 && hours > 0 { return "\(days)d \(hours)h" }
        if days > 0 { return "\(days)d" }
        if hours > 0 && minutes > 0 { return "\(hours)h \(minutes)m" }
        if hours > 0 { return "\(hours)h" }
        return "\(minutes)m"
    }

    public static func localizedResetLabel(_ rawLabel: String?, for language: AppLanguage) -> String? {
        guard let trimmed = rawLabel?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        let lower = trimmed.lowercased()
        let stripped: String
        if lower.hasPrefix("resets in ") {
            stripped = String(trimmed.dropFirst("resets in ".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        } else if lower.hasPrefix("resets ") {
            stripped = String(trimmed.dropFirst("resets ".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        } else {
            stripped = trimmed
        }
        guard !stripped.isEmpty else { return nil }
        let isDuration = stripped == "<1m"
            || stripped.range(of: #"^(\d+d(\s+\d+h)?|\d+h(\s+\d+m)?|\d+m)$"#, options: .regularExpression) != nil
        if language == .zhHans {
            if stripped == "<1m" { return "即将重置" }
            if isDuration {
                let zh = stripped
                    .replacingOccurrences(of: "d ", with: "天")
                    .replacingOccurrences(of: "d", with: "天")
                    .replacingOccurrences(of: "h ", with: "小时")
                    .replacingOccurrences(of: "h", with: "小时")
                    .replacingOccurrences(of: "m", with: "分钟")
                return "\(zh)后重置"
            }
            return "\(stripped) 重置"
        }
        return isDuration ? "Resets in \(stripped)" : "Resets \(stripped)"
    }
}

// MARK: - Fine-Grained Permission Rules (v2.23 - v2.33)
// Note: `AgentPermissionPreset` is unified in `WorkspaceModels.swift`.

public enum PermissionRuleListKind: String, ResilientStringEnum, CaseIterable {
    case deny = "Deny"
    case ask = "Ask"
    case allow = "Allow"

    public static var unknownFallback: PermissionRuleListKind { .ask }
}

public enum PermissionRuleAction: String, ResilientStringEnum, CaseIterable {
    case readFile = "read_file"
    case writeFile = "write_file"
    case readUrl = "read_url"
    case executeUrl = "execute_url"
    case downloadUrl = "download_url"
    case command = "command"
    case mcp = "mcp"

    public static var unknownFallback: PermissionRuleAction { .command }
}

public struct PermissionRuleEntry: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var list: PermissionRuleListKind
    public var action: PermissionRuleAction
    public var target: String

    public init(
        id: String = UUID().uuidString,
        list: PermissionRuleListKind,
        action: PermissionRuleAction,
        target: String
    ) {
        self.id = id
        self.list = list
        self.action = action
        self.target = target
    }

    public var formattedRule: String {
        "\(action.rawValue)(\(target))"
    }
}

// MARK: - Multi-Agent Orchestration: Subagents, Dynamic Workflows (/run-workflow), Swarms (/swarm), MCP & Overview

public struct SubagentPayload: Codable, Sendable, Equatable, Identifiable {
    public var id: String { subagentId }
    public var subagentId: String
    public var role: String
    public var typeName: String
    public var modelLabel: String
    public var status: CortexStepStatus
    public var summary: String
    public var waitingApprovalTitle: String?

    public init(
        subagentId: String,
        role: String,
        typeName: String = "self",
        modelLabel: String = "Gemini 4 Hydrogen",
        status: CortexStepStatus = .inProgress,
        summary: String = "",
        waitingApprovalTitle: String? = nil
    ) {
        self.subagentId = subagentId
        self.role = role
        self.typeName = typeName
        self.modelLabel = modelLabel
        self.status = status
        self.summary = summary
        self.waitingApprovalTitle = waitingApprovalTitle
    }
}

public struct WorkflowPhaseItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var name: String
    public var logs: [String]
    public var agents: [SubagentPayload]
    public var isCompleted: Bool

    public init(
        id: String = UUID().uuidString,
        name: String,
        logs: [String] = [],
        agents: [SubagentPayload] = [],
        isCompleted: Bool = false
    ) {
        self.id = id
        self.name = name
        self.logs = logs
        self.agents = agents
        self.isCompleted = isCompleted
    }
}

/// Payload for Antigravity v2.32.0 Dynamic Workflows (`/run-workflow`).
public struct DynamicWorkflowPayload: Codable, Sendable, Equatable {
    public var workflowId: String
    public var description: String
    public var pythonScript: String
    public var currentPhase: String
    public var completedAgents: Int
    public var totalAgents: Int
    public var phases: [WorkflowPhaseItem]
    public var outputPreview: String?
    public var requiresScriptApproval: Bool

    public init(
        workflowId: String,
        description: String,
        pythonScript: String,
        currentPhase: String,
        completedAgents: Int = 0,
        totalAgents: Int = 0,
        phases: [WorkflowPhaseItem] = [],
        outputPreview: String? = nil,
        requiresScriptApproval: Bool = false
    ) {
        self.workflowId = workflowId
        self.description = description
        self.pythonScript = pythonScript
        self.currentPhase = currentPhase
        self.completedAgents = completedAgents
        self.totalAgents = totalAgents
        self.phases = phases
        self.outputPreview = outputPreview
        self.requiresScriptApproval = requiresScriptApproval
    }
}

public struct SwarmMemberItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String { name }
    public var name: String
    public var role: String
    public var modelLabel: String
    public var status: CortexStepStatus
    public var conversationId: String?

    public init(
        name: String,
        role: String,
        modelLabel: String = "Gemini 4 Neon",
        status: CortexStepStatus = .inProgress,
        conversationId: String? = nil
    ) {
        self.name = name
        self.role = role
        self.modelLabel = modelLabel
        self.status = status
        self.conversationId = conversationId
    }
}

public struct SwarmBoardPost: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var authorName: String
    public var mentions: [String]
    public var bodyMarkdown: String
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        authorName: String,
        mentions: [String] = [],
        bodyMarkdown: String,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.authorName = authorName
        self.mentions = mentions
        self.bodyMarkdown = bodyMarkdown
        self.createdAt = createdAt
    }
}

/// Payload for Antigravity v2.31.0 Agent Swarms (`/swarm`).
public struct SwarmBoardPayload: Codable, Sendable, Equatable {
    public var swarmId: String
    public var title: String
    public var status: CortexStepStatus
    public var members: [SwarmMemberItem]
    public var posts: [SwarmBoardPost]

    public init(
        swarmId: String,
        title: String,
        status: CortexStepStatus = .inProgress,
        members: [SwarmMemberItem] = [],
        posts: [SwarmBoardPost] = []
    ) {
        self.swarmId = swarmId
        self.title = title
        self.status = status
        self.members = members
        self.posts = posts
    }
}

/// Structured MCP or custom tool invocation step (v2.26+).
public struct McpToolCallPayload: Codable, Sendable, Equatable {
    public var serverName: String
    public var toolName: String
    public var pluginName: String?
    public var argumentsPreview: String
    public var resultPreview: String?
    public var isError: Bool

    public init(
        serverName: String,
        toolName: String,
        pluginName: String? = nil,
        argumentsPreview: String = "{}",
        resultPreview: String? = nil,
        isError: Bool = false
    ) {
        self.serverName = serverName
        self.toolName = toolName
        self.pluginName = pluginName
        self.argumentsPreview = argumentsPreview
        self.resultPreview = resultPreview
        self.isError = isError
    }
}

public struct BackgroundTaskItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var title: String
    public var commandSummary: String
    public var status: CortexStepStatus
    public var elapsedLabel: String
    public var canCancel: Bool

    public init(
        id: String,
        title: String,
        commandSummary: String,
        status: CortexStepStatus = .inProgress,
        elapsedLabel: String = "running",
        canCancel: Bool = true
    ) {
        self.id = id
        self.title = title
        self.commandSummary = commandSummary
        self.status = status
        self.elapsedLabel = elapsedLabel
        self.canCancel = canCancel
    }
}

public struct ConversationGoalItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var title: String
    public var status: CortexStepStatus
    public var progressText: String

    public init(
        id: String,
        title: String,
        status: CortexStepStatus = .inProgress,
        progressText: String = "Active"
    ) {
        self.id = id
        self.title = title
        self.status = status
        self.progressText = progressText
    }
}

/// Live GitHub Pull Request pill & Overview card (Antigravity v2.33.0).
public struct GitHubPullRequestInfo: Codable, Sendable, Equatable, Identifiable {
    public enum PRState: String, ResilientStringEnum {
        case open
        case draft
        case merged
        case closed
        case unknown

        public static var unknownFallback: PRState { .open }

        public static func normalized(
            rawState: String?,
            merged: Bool = false,
            draft: Bool = false
        ) -> PRState {
            if merged { return .merged }
            switch rawState?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            case "merged": return .merged
            case "closed": return .closed
            case "draft": return .draft
            case "open": return draft ? .draft : .open
            default: return draft ? .draft : .unknown
            }
        }
    }

    public var id: String { "\(ownerRepo)#\(number)" }
    public var canonicalKey: String { "\(ownerRepo.lowercased())#\(number)" }
    public var ownerRepo: String
    public var number: Int
    public var title: String
    public var state: PRState
    public var checksSummary: String
    public var url: String
    public var additions: Int
    public var deletions: Int

    public init(
        ownerRepo: String,
        number: Int,
        title: String,
        state: PRState = .open,
        checksSummary: String = "Checks passing",
        url: String,
        additions: Int = 0,
        deletions: Int = 0
    ) {
        self.ownerRepo = ownerRepo
        self.number = number
        self.title = title
        self.state = state
        self.checksSummary = checksSummary
        self.url = url
        self.additions = additions
        self.deletions = deletions
    }
}

public struct ConversationOverviewSnapshot: Codable, Sendable, Equatable {
    public var reviewAdditions: Int
    public var reviewDeletions: Int
    public var modifiedFiles: [String]
    public var subagents: [SubagentPayload]
    public var backgroundTasks: [BackgroundTaskItem]
    public var goals: [ConversationGoalItem]
    public var artifacts: [ArtifactSnapshot]
    public var documentLinks: [String]
    public var pullRequests: [GitHubPullRequestInfo]

    public init(
        reviewAdditions: Int = 0,
        reviewDeletions: Int = 0,
        modifiedFiles: [String] = [],
        subagents: [SubagentPayload] = [],
        backgroundTasks: [BackgroundTaskItem] = [],
        goals: [ConversationGoalItem] = [],
        artifacts: [ArtifactSnapshot] = [],
        documentLinks: [String] = [],
        pullRequests: [GitHubPullRequestInfo] = []
    ) {
        self.reviewAdditions = reviewAdditions
        self.reviewDeletions = reviewDeletions
        self.modifiedFiles = modifiedFiles
        self.subagents = subagents
        self.backgroundTasks = backgroundTasks
        self.goals = goals
        self.artifacts = artifacts
        self.documentLinks = documentLinks
        self.pullRequests = pullRequests
    }
}

// MARK: - Multi-Turn /btw Side Question Thread (v2.32.2 - v2.33.0)

public struct SideQuestionMessage: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var isUser: Bool
    public var text: String
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        isUser: Bool,
        text: String,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.isUser = isUser
        self.text = text
        self.createdAt = createdAt
    }
}

public struct SideQuestionThread: Codable, Sendable, Equatable {
    public var threadId: String
    public var parentCascadeId: String
    public var messages: [SideQuestionMessage]
    public var isStreaming: Bool

    public init(
        threadId: String = UUID().uuidString.lowercased(),
        parentCascadeId: String = "",
        messages: [SideQuestionMessage] = [],
        isStreaming: Bool = false
    ) {
        self.threadId = threadId
        self.parentCascadeId = parentCascadeId
        self.messages = messages
        self.isStreaming = isStreaming
    }

    public var latestAssistantAnswer: String? {
        messages.last(where: { !$0.isUser })?.text
    }
}

// MARK: - Git VCS Review Extensions (v2.28 - v2.33)

public enum DiffCompareMode: String, ResilientStringEnum, CaseIterable, Identifiable {
    case turn = "Per Turn"
    case uncommitted = "Uncommitted"
    case branch = "Branch"
    case agentEdits = "Agent Edits"

    public var id: String { rawValue }
    public static var unknownFallback: DiffCompareMode { .turn }
}

public enum GitFileStatusLetter: String, ResilientStringEnum, CaseIterable {
    case modified = "M"
    case added = "A"
    case untracked = "U"
    case deleted = "D"
    case renamed = "R"

    public static var unknownFallback: GitFileStatusLetter { .modified }
}

public struct GitCommitDraft: Codable, Sendable, Equatable {
    public var message: String
    public var includeUnstaged: Bool
    public var amend: Bool

    public init(
        message: String = "",
        includeUnstaged: Bool = true,
        amend: Bool = false
    ) {
        self.message = message
        self.includeUnstaged = includeUnstaged
        self.amend = amend
    }
}

public struct GitCommitResult: Codable, Sendable, Equatable {
    public var commitSha: String
    public var commitMessage: String
    public var branchName: String
    public var pushed: Bool

    public init(
        commitSha: String,
        commitMessage: String,
        branchName: String = "main",
        pushed: Bool = false
    ) {
        self.commitSha = commitSha
        self.commitMessage = commitMessage
        self.branchName = branchName
        self.pushed = pushed
    }
}

// MARK: - Jupyter Notebook (.ipynb) & Image Region Comments (v2.27 - v2.29)

public enum JupyterCellKind: String, ResilientStringEnum {
    case markdown
    case code
    case raw

    public static var unknownFallback: JupyterCellKind { .raw }
}

public struct JupyterCellOutput: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var text: String?
    public var imageBase64PNG: String?
    public var errorName: String?
    public var errorValue: String?

    public init(
        id: String = UUID().uuidString,
        text: String? = nil,
        imageBase64PNG: String? = nil,
        errorName: String? = nil,
        errorValue: String? = nil
    ) {
        self.id = id
        self.text = text
        self.imageBase64PNG = imageBase64PNG
        self.errorName = errorName
        self.errorValue = errorValue
    }
}

public struct JupyterNotebookCell: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var cellType: JupyterCellKind
    public var executionCount: Int?
    public var source: String
    public var outputs: [JupyterCellOutput]

    public init(
        id: String = UUID().uuidString,
        cellType: JupyterCellKind,
        executionCount: Int? = nil,
        source: String,
        outputs: [JupyterCellOutput] = []
    ) {
        self.id = id
        self.cellType = cellType
        self.executionCount = executionCount
        self.source = source
        self.outputs = outputs
    }
}

public struct JupyterNotebookDocument: Codable, Sendable, Equatable {
    public var kernelName: String
    public var cells: [JupyterNotebookCell]

    public init(kernelName: String = "python3", cells: [JupyterNotebookCell] = []) {
        self.kernelName = kernelName
        self.cells = cells
    }

    /// Parses standard `.ipynb` JSON into a native Swift 6 cell model without UIKit dependencies.
    public static func parse(jsonString: String) -> JupyterNotebookDocument? {
        guard let data = jsonString.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return nil
        }
        let metadata = root["metadata"] as? [String: Any]
        let kernelspec = metadata?["kernelspec"] as? [String: Any]
        let kernelName = (kernelspec?["display_name"] as? String)
            ?? (kernelspec?["name"] as? String)
            ?? "python3"

        let rawCells = root["cells"] as? [[String: Any]] ?? []
        var parsedCells: [JupyterNotebookCell] = []

        for (idx, cell) in rawCells.enumerated() {
            let typeRaw = (cell["cell_type"] as? String ?? "code").lowercased()
            let cellType = JupyterCellKind(rawValue: typeRaw) ?? .code
            let execCount = cell["execution_count"] as? Int
            let source: String = {
                if let arr = cell["source"] as? [String] {
                    return arr.joined()
                }
                return cell["source"] as? String ?? ""
            }()

            var outputs: [JupyterCellOutput] = []
            if let rawOutputs = cell["outputs"] as? [[String: Any]] {
                for (oIdx, out) in rawOutputs.enumerated() {
                    let outType = (out["output_type"] as? String ?? "").lowercased()
                    if outType == "stream" {
                        let txt = (out["text"] as? [String])?.joined() ?? (out["text"] as? String)
                        outputs.append(JupyterCellOutput(id: "\(idx)-o-\(oIdx)", text: txt))
                    } else if outType == "error" {
                        outputs.append(
                            JupyterCellOutput(
                                id: "\(idx)-o-\(oIdx)",
                                errorName: out["ename"] as? String,
                                errorValue: out["evalue"] as? String
                            )
                        )
                    } else if let dataObj = out["data"] as? [String: Any] {
                        let txt = (dataObj["text/plain"] as? [String])?.joined() ?? (dataObj["text/plain"] as? String)
                        let png = dataObj["image/png"] as? String
                        outputs.append(JupyterCellOutput(id: "\(idx)-o-\(oIdx)", text: txt, imageBase64PNG: png))
                    }
                }
            }

            parsedCells.append(
                JupyterNotebookCell(
                    id: (cell["id"] as? String) ?? "cell-\(idx)",
                    cellType: cellType,
                    executionCount: execCount,
                    source: source,
                    outputs: outputs
                )
            )
        }
        return JupyterNotebookDocument(kernelName: kernelName, cells: parsedCells)
    }
}

public struct ImageRegionComment: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var artifactPath: String
    public var normalizedX: Double
    public var normalizedY: Double
    public var normalizedWidth: Double
    public var normalizedHeight: Double
    public var body: String
    public var author: String
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        artifactPath: String,
        normalizedX: Double,
        normalizedY: Double,
        normalizedWidth: Double,
        normalizedHeight: Double,
        body: String,
        author: String = "You",
        createdAt: Date = Date()
    ) {
        self.id = id
        self.artifactPath = artifactPath
        self.normalizedX = min(1.0, max(0.0, normalizedX))
        self.normalizedY = min(1.0, max(0.0, normalizedY))
        self.normalizedWidth = min(1.0, max(0.01, normalizedWidth))
        self.normalizedHeight = min(1.0, max(0.01, normalizedHeight))
        self.body = body
        self.author = author
        self.createdAt = createdAt
    }
}

// MARK: - Voice Mode (Gemini Live, v2.29 - v2.31)

public struct GeminiLiveVoiceOption: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var displayName: String
    public var toneSummary: String

    public init(id: String, displayName: String, toneSummary: String) {
        self.id = id
        self.displayName = displayName
        self.toneSummary = toneSummary
    }

    /// 9 official Gemini Live voice options.
    public static let allVoices: [GeminiLiveVoiceOption] = [
        GeminiLiveVoiceOption(id: "aoede", displayName: "Aoede", toneSummary: "Warm & conversational"),
        GeminiLiveVoiceOption(id: "charon", displayName: "Charon", toneSummary: "Calm & informative"),
        GeminiLiveVoiceOption(id: "fenrir", displayName: "Fenrir", toneSummary: "Crisp & energetic"),
        GeminiLiveVoiceOption(id: "kore", displayName: "Kore", toneSummary: "Clear & focused"),
        GeminiLiveVoiceOption(id: "puck", displayName: "Puck", toneSummary: "Upbeat & responsive"),
        GeminiLiveVoiceOption(id: "leda", displayName: "Leda", toneSummary: "Balanced & composed"),
        GeminiLiveVoiceOption(id: "orus", displayName: "Orus", toneSummary: "Steady & technical"),
        GeminiLiveVoiceOption(id: "zephyr", displayName: "Zephyr", toneSummary: "Bright & direct"),
        GeminiLiveVoiceOption(id: "callirrhoe", displayName: "Callirrhoe", toneSummary: "Smooth & measured")
    ]
}

public struct VoiceTranscriptTurn: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var isUser: Bool
    public var transcript: String
    public var timestamp: Date

    public init(
        id: String = UUID().uuidString,
        isUser: Bool,
        transcript: String,
        timestamp: Date = Date()
    ) {
        self.id = id
        self.isUser = isUser
        self.transcript = transcript
        self.timestamp = timestamp
    }
}

public struct VoiceCallTranscriptSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var cascadeId: String
    public var durationSeconds: Int
    public var summaryText: String
    public var turns: [VoiceTranscriptTurn]
    public var endedAt: Date

    public init(
        id: String = UUID().uuidString,
        cascadeId: String,
        durationSeconds: Int,
        summaryText: String,
        turns: [VoiceTranscriptTurn],
        endedAt: Date = Date()
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.durationSeconds = durationSeconds
        self.summaryText = summaryText
        self.turns = turns
        self.endedAt = endedAt
    }
}

public struct VoiceModeState: Codable, Sendable, Equatable {
    public var isActive: Bool
    public var isMuted: Bool
    public var isAgentSpeaking: Bool
    public var selectedVoiceId: String
    public var playbackSpeed: Double
    public var activeTurns: [VoiceTranscriptTurn]
    public var startedAt: Date?
    public var lastCallSummary: VoiceCallTranscriptSummary?

    public init(
        isActive: Bool = false,
        isMuted: Bool = false,
        isAgentSpeaking: Bool = false,
        selectedVoiceId: String = "aoede",
        playbackSpeed: Double = 1.0,
        activeTurns: [VoiceTranscriptTurn] = [],
        startedAt: Date? = nil,
        lastCallSummary: VoiceCallTranscriptSummary? = nil
    ) {
        self.isActive = isActive
        self.isMuted = isMuted
        self.isAgentSpeaking = isAgentSpeaking
        self.selectedVoiceId = selectedVoiceId
        self.playbackSpeed = min(2.0, max(0.75, playbackSpeed))
        self.activeTurns = activeTurns
        self.startedAt = startedAt
        self.lastCallSummary = lastCallSummary
    }
}

// MARK: - Customizations Hub (Skills, Rules, MCP, Plugins Marketplace, Hooks)

public struct SkillSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String { name }
    public var name: String
    public var description: String
    public var scope: String
    public var isEnabled: Bool

    public init(name: String, description: String, scope: String = "Workspace", isEnabled: Bool = true) {
        self.name = name
        self.description = description
        self.scope = scope
        self.isEnabled = isEnabled
    }
}

public struct RuleSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String { name }
    public var name: String
    public var scope: String
    public var preview: String
    public var isActive: Bool

    public init(name: String, scope: String = "Workspace", preview: String, isActive: Bool = true) {
        self.name = name
        self.scope = scope
        self.preview = preview
        self.isActive = isActive
    }
}

public struct McpServerStatusItem: Codable, Sendable, Equatable, Identifiable {
    public enum ConnectionState: String, ResilientStringEnum {
        case connected
        case stopped
        case error

        public static var unknownFallback: ConnectionState { .stopped }
    }

    public var id: String { name }
    public var name: String
    public var transport: String
    public var state: ConnectionState
    public var toolCount: Int
    public var errorMessage: String?
    public var missingCommandHint: String?
    public var oauthConnected: Bool

    public init(
        name: String,
        transport: String = "stdio",
        state: ConnectionState = .connected,
        toolCount: Int = 0,
        errorMessage: String? = nil,
        missingCommandHint: String? = nil,
        oauthConnected: Bool = true
    ) {
        self.name = name
        self.transport = transport
        self.state = state
        self.toolCount = toolCount
        self.errorMessage = errorMessage
        self.missingCommandHint = missingCommandHint
        self.oauthConnected = oauthConnected
    }
}

public struct PluginCatalogItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var name: String
    public var provider: String
    public var description: String
    public var scope: String
    public var isInstalled: Bool
    public var isEnabled: Bool
    public var isFeaturedPartner: Bool
    public var accountSignedIn: Bool
    public var mcpStartupError: String?
    public var suggestedPrompts: [String]
    public var directoryName: String
    public var isBuiltIn: Bool
    public var skillCount: Int
    public var ruleCount: Int
    public var agentCount: Int
    public var mcpServerCount: Int
    public var hasHooks: Bool

    public init(
        id: String,
        name: String,
        provider: String,
        description: String,
        scope: String = "Global",
        isInstalled: Bool = false,
        isEnabled: Bool = true,
        isFeaturedPartner: Bool = false,
        accountSignedIn: Bool = false,
        mcpStartupError: String? = nil,
        suggestedPrompts: [String] = [],
        directoryName: String = "",
        isBuiltIn: Bool = false,
        skillCount: Int = 0,
        ruleCount: Int = 0,
        agentCount: Int = 0,
        mcpServerCount: Int = 0,
        hasHooks: Bool = false
    ) {
        self.id = id
        self.name = name
        self.provider = provider
        self.description = description
        self.scope = scope
        self.isInstalled = isInstalled
        self.isEnabled = isEnabled
        self.isFeaturedPartner = isFeaturedPartner
        self.accountSignedIn = accountSignedIn
        self.mcpStartupError = mcpStartupError
        self.suggestedPrompts = suggestedPrompts
        self.directoryName = directoryName
        self.isBuiltIn = isBuiltIn
        self.skillCount = skillCount
        self.ruleCount = ruleCount
        self.agentCount = agentCount
        self.mcpServerCount = mcpServerCount
        self.hasHooks = hasHooks
    }

    private enum CodingKeys: String, CodingKey {
        case id, name, provider, description, scope
        case isInstalled, isEnabled, isFeaturedPartner, accountSignedIn
        case mcpStartupError, suggestedPrompts
        case directoryName, isBuiltIn, skillCount, ruleCount, agentCount, mcpServerCount, hasHooks
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decode(String.self, forKey: .id)
        self.name = try c.decode(String.self, forKey: .name)
        self.provider = try c.decodeIfPresent(String.self, forKey: .provider) ?? self.name
        self.description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        self.scope = try c.decodeIfPresent(String.self, forKey: .scope) ?? "Global"
        self.isInstalled = try c.decodeIfPresent(Bool.self, forKey: .isInstalled) ?? false
        self.isEnabled = try c.decodeIfPresent(Bool.self, forKey: .isEnabled) ?? true
        self.isFeaturedPartner = try c.decodeIfPresent(Bool.self, forKey: .isFeaturedPartner) ?? false
        self.accountSignedIn = try c.decodeIfPresent(Bool.self, forKey: .accountSignedIn) ?? false
        self.mcpStartupError = try c.decodeIfPresent(String.self, forKey: .mcpStartupError)
        self.suggestedPrompts = try c.decodeIfPresent([String].self, forKey: .suggestedPrompts) ?? []
        self.directoryName = try c.decodeIfPresent(String.self, forKey: .directoryName) ?? ""
        self.isBuiltIn = try c.decodeIfPresent(Bool.self, forKey: .isBuiltIn) ?? false
        self.skillCount = try c.decodeIfPresent(Int.self, forKey: .skillCount) ?? 0
        self.ruleCount = try c.decodeIfPresent(Int.self, forKey: .ruleCount) ?? 0
        self.agentCount = try c.decodeIfPresent(Int.self, forKey: .agentCount) ?? 0
        self.mcpServerCount = try c.decodeIfPresent(Int.self, forKey: .mcpServerCount) ?? 0
        self.hasHooks = try c.decodeIfPresent(Bool.self, forKey: .hasHooks) ?? false
    }
}

public struct LifecycleHookItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var eventName: String
    public var matcher: String
    public var command: String
    public var timeoutSeconds: Int
    public var isValid: Bool

    public init(
        id: String = UUID().uuidString,
        eventName: String,
        matcher: String = "*",
        command: String,
        timeoutSeconds: Int = 60,
        isValid: Bool = true
    ) {
        self.id = id
        self.eventName = eventName
        self.matcher = matcher
        self.command = command
        self.timeoutSeconds = timeoutSeconds
        self.isValid = isValid
    }
}

public enum CustomizationsLoadPhase: String, Sendable, Equatable {
    case idle
    case loading
    case loaded
    case disconnected
    case unsupported
    case error
}

public enum CustomizationsPresentationScope: Sendable, Equatable, Hashable {
    case global
    case project(
        projectId: String?,
        projectName: String,
        workspaceUri: String?,
        originInstanceUuid: String?,
        isCloud: Bool
    )

    public var isGlobal: Bool {
        if case .global = self { return true }
        return false
    }

    public var scopeKey: String {
        switch self {
        case .global:
            return "global"
        case .project(let projectId, let projectName, let workspaceUri, _, _):
            let anchor = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines)
            if let anchor, !anchor.isEmpty {
                return "project:\(anchor)"
            }
            return "project:\(projectId ?? projectName)"
        }
    }

    public var displayProjectName: String? {
        switch self {
        case .global:
            return nil
        case .project(_, let projectName, _, _, _):
            return projectName
        }
    }
}

public struct CustomizationsCatalog: Codable, Sendable, Equatable {
    public var skills: [SkillSummary]
    public var rules: [RuleSummary]
    public var customAgents: [String]
    public var mcpServers: [McpServerStatusItem]
    public var plugins: [PluginCatalogItem]
    public var hooks: [LifecycleHookItem]
    public var loadedTokensLabel: String
    public var supportsPluginToggle: Bool

    public var isEmpty: Bool {
        skills.isEmpty
            && rules.isEmpty
            && customAgents.isEmpty
            && mcpServers.isEmpty
            && plugins.isEmpty
            && hooks.isEmpty
    }

    public init(
        skills: [SkillSummary] = [],
        rules: [RuleSummary] = [],
        customAgents: [String] = [],
        mcpServers: [McpServerStatusItem] = [],
        plugins: [PluginCatalogItem] = [],
        hooks: [LifecycleHookItem] = [],
        loadedTokensLabel: String = "",
        supportsPluginToggle: Bool = false
    ) {
        self.skills = skills
        self.rules = rules
        self.customAgents = customAgents
        self.mcpServers = mcpServers
        self.plugins = plugins
        self.hooks = hooks
        self.loadedTokensLabel = loadedTokensLabel
        self.supportsPluginToggle = supportsPluginToggle
    }

    private enum CodingKeys: String, CodingKey {
        case skills, rules, customAgents, mcpServers, plugins, hooks, loadedTokensLabel, supportsPluginToggle
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.skills = try c.decodeIfPresent([SkillSummary].self, forKey: .skills) ?? []
        self.rules = try c.decodeIfPresent([RuleSummary].self, forKey: .rules) ?? []
        self.customAgents = try c.decodeIfPresent([String].self, forKey: .customAgents) ?? []
        self.mcpServers = try c.decodeIfPresent([McpServerStatusItem].self, forKey: .mcpServers) ?? []
        self.plugins = try c.decodeIfPresent([PluginCatalogItem].self, forKey: .plugins) ?? []
        self.hooks = try c.decodeIfPresent([LifecycleHookItem].self, forKey: .hooks) ?? []
        self.loadedTokensLabel = try c.decodeIfPresent(String.self, forKey: .loadedTokensLabel) ?? ""
        self.supportsPluginToggle = try c.decodeIfPresent(Bool.self, forKey: .supportsPluginToggle) ?? false
    }

    public static let empty = CustomizationsCatalog()

    public static let defaultCatalog = CustomizationsCatalog(
        skills: [
            SkillSummary(name: "go-testing", description: "Table-driven tests with -race", scope: "Global"),
            SkillSummary(name: "pr-summary", description: "Write PR descriptions from the diff", scope: "Global"),
            SkillSummary(name: "api-review", description: "Check handlers against API rules · .agents/skills", scope: "Project"),
            SkillSummary(name: "add-endpoint", description: "Scaffold handler + test + route · .agents/skills", scope: "Project"),
            SkillSummary(name: "firebase:deploy", description: "From plugin firebase", scope: "Plugin")
        ],
        rules: [
            RuleSummary(name: "AGENTS.md", scope: "Project", preview: "Injected clock, deterministic tests, zero package-level mutable state."),
            RuleSummary(name: "go-style.md", scope: "Project", preview: "Wrap errors with %w, table-driven subtests, no naked returns."),
            RuleSummary(name: "security-invariants.md", scope: "Project", preview: "Rate limits & idempotency keys required on all transfer mutations."),
            RuleSummary(name: "global-conventions.md", scope: "Global", preview: "Prefer concise diffs and cite exact file paths.")
        ],
        customAgents: ["go-reviewer"],
        mcpServers: [
            McpServerStatusItem(name: "firebase", transport: "remote-oauth", state: .connected, toolCount: 6, oauthConnected: true),
            McpServerStatusItem(name: "datadog", transport: "stdio", state: .error, toolCount: 4, errorMessage: "MCP needs an API key", oauthConnected: false)
        ],
        plugins: [
            PluginCatalogItem(
                id: "plugin-firebase",
                name: "Firebase",
                provider: "Google",
                description: "2 skills · 1 MCP server",
                scope: "Global",
                isInstalled: true,
                isEnabled: true,
                isFeaturedPartner: true,
                accountSignedIn: true,
                suggestedPrompts: ["Inspect Crashlytics regressions for latest build"],
                directoryName: "firebase",
                skillCount: 2,
                mcpServerCount: 1
            ),
            PluginCatalogItem(
                id: "plugin-datadog",
                name: "Datadog",
                provider: "Datadog",
                description: "MCP needs an API key",
                scope: "Workspace",
                isInstalled: true,
                isEnabled: false,
                isFeaturedPartner: true,
                accountSignedIn: false,
                mcpStartupError: "MCP needs an API key",
                suggestedPrompts: ["Check p99 latency on /transfers"],
                directoryName: "datadog",
                mcpServerCount: 1
            )
        ],
        hooks: [
            LifecycleHookItem(eventName: "PreToolUse", matcher: "run_command", command: "scripts/verify-safe-cmd.sh", timeoutSeconds: 30)
        ],
        loadedTokensLabel: "6.2k tokens",
        supportsPluginToggle: true
    )
}

// MARK: - Appearance, Language, Layout, Queued Messages & Turn Navigator (v2.28 - v2.34)

public enum InterfaceLayoutMode: String, ResilientStringEnum, CaseIterable, Identifiable {
    case softwareEngineering = "Software Engineering"
    case knowledgeWork = "Knowledge Work"

    public var id: String { rawValue }
    public static var unknownFallback: InterfaceLayoutMode { .softwareEngineering }
}

/// User-facing color appearance preference (`System` follows iOS Dark/Light setting).
public enum AppAppearanceMode: String, ResilientStringEnum, CaseIterable, Identifiable {
    case system = "System"
    case dark = "Dark"
    case light = "Light"

    public var id: String { rawValue }
    public static var unknownFallback: AppAppearanceMode { .system }

    public var displayLabel: String {
        switch self {
        case .system: return "System"
        case .dark: return "Dark"
        case .light: return "Light"
        }
    }

    public var sfSymbolName: String {
        switch self {
        case .system: return "circle.lefthalf.filled"
        case .dark: return "moon.fill"
        case .light: return "sun.max.fill"
        }
    }
}

/// User-facing display language preference (`UE15` Settings).
public enum AppLanguage: String, ResilientStringEnum, CaseIterable, Identifiable {
    case english = "en"
    case zhHans = "zh-Hans"

    public var id: String { rawValue }
    public static var unknownFallback: AppLanguage { .english }

    public var displayLabel: String {
        switch self {
        case .english: return "English"
        case .zhHans: return "简体中文"
        }
    }

    public var isChinese: Bool {
        self == .zhHans
    }

    public var localeIdentifier: String {
        switch self {
        case .english: return "en"
        case .zhHans: return "zh-Hans"
        }
    }

    public func t(_ english: String, _ chinese: String) -> String {
        isChinese ? chinese : english
    }

    public static func fromTag(_ raw: String?) -> AppLanguage {
        let normalized = (raw ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
            .replacingOccurrences(of: "_", with: "")
            .replacingOccurrences(of: "-", with: "")
        switch normalized {
        case "zh", "zhcn", "zhhans", "chinese", "简体中文":
            return .zhHans
        default:
            return .english
        }
    }
}

/// User-selectable speech-to-text dictation language preference (persisted per device).
///
/// Defaults to `.auto`, which prioritizes in-app `AppLanguage`, OS `Locale.preferredLanguages`
/// (ahead of `Locale.current`, which iOS pins to the app bundle's development region `en`),
/// and active keyboard language when dictating on an English-system device with a Chinese keyboard.
public enum VoiceDictationLanguage: String, ResilientStringEnum, CaseIterable, Identifiable {
    case auto = "auto"
    case zhCN = "zh-CN"
    case zhTW = "zh-TW"
    case zhHK = "zh-HK"
    case enUS = "en-US"

    public var id: String { rawValue }
    public static var unknownFallback: VoiceDictationLanguage { .auto }

    public var bcp47Tag: String? {
        switch self {
        case .auto: return nil
        case .zhCN: return "zh-CN"
        case .zhTW: return "zh-TW"
        case .zhHK: return "zh-HK"
        case .enUS: return "en-US"
        }
    }

    public func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .auto: return language.t("Auto", "自动")
        case .zhCN: return "中文 (简体)"
        case .zhTW: return "中文 (繁體)"
        case .zhHK: return "粵語 (香港)"
        case .enUS: return "English"
        }
    }

    public func shortBadgeLabel(for language: AppLanguage) -> String {
        switch self {
        case .auto: return language.t("Auto", "自动")
        case .zhCN: return "中文"
        case .zhTW: return "繁體"
        case .zhHK: return "粵語"
        case .enUS: return "EN"
        }
    }

    public static func fromTag(_ raw: String?) -> VoiceDictationLanguage {
        let normalized = (raw ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
            .replacingOccurrences(of: "_", with: "")
            .replacingOccurrences(of: "-", with: "")
        switch normalized {
        case "zhcn", "zhhans", "zhhanscn", "zh", "chinese":
            return .zhCN
        case "zhtw", "zhhant", "zhhanttw":
            return .zhTW
        case "zhhk", "zhhanthk", "yue", "yuehk":
            return .zhHK
        case "enus", "en", "english":
            return .enUS
        default:
            return .auto
        }
    }
}

/// Candidate speech transcription output evaluated during automatic bilingual language detection.
///
/// Mirrors `shared/core-model/VoiceTranscriptCandidate` so iOS and Android share identical
/// auto-fallback thresholds and confidence/script coherence scoring.
public struct VoiceTranscriptCandidate: Sendable, Equatable {
    public let localeTag: String
    public let text: String
    public let averageConfidence: Double
    public let hasPopulatedConfidence: Bool

    public init(
        localeTag: String,
        text: String,
        averageConfidence: Double = 0.0,
        hasPopulatedConfidence: Bool = false
    ) {
        self.localeTag = localeTag
        self.text = text
        self.averageConfidence = averageConfidence
        self.hasPopulatedConfidence = hasPopulatedConfidence
    }
}

/// Pure Swift speech-recognition locale resolver & auto-detection evaluator mirroring
/// `shared/core-model/VoiceLocaleResolver.kt`.
///
/// Prevents iOS from picking an English `SFSpeechRecognizer` (`Locale.current == "en_CN"`)
/// on Chinese iPhones when the app bundle does not ship a `.lproj` localization directory,
/// and supports automatic bilingual Chinese <-> English detection without manual language switching.
public enum VoiceLocaleResolver {
    public static func normalizeSpeechLocaleTags(_ raw: String) -> [String] {
        let cleaned = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "_", with: "-")
        guard !cleaned.isEmpty else { return [] }

        let parts = cleaned.split(separator: "-").map(String.init).filter { !$0.isEmpty }
        guard let first = parts.first else { return [] }

        let lang = first.lowercased()
        let lowerParts = Set(parts.map { $0.lowercased() })

        switch lang {
        case "zh":
            if lowerParts.contains("hk") {
                return ["zh-HK", "zh-TW", "zh-CN"]
            }
            if lowerParts.contains("hant") || lowerParts.contains("tw") || lowerParts.contains("mo") {
                return ["zh-TW", "zh-HK", "zh-CN"]
            }
            if lowerParts.contains("sg") {
                return ["zh-CN", "zh-SG", "zh-Hans-CN"]
            }
            if lowerParts.contains("hans") {
                return ["zh-CN", "zh-Hans-CN", "zh-SG"]
            }
            return ["zh-CN", "zh-Hans-CN", "zh-TW", "zh-HK"]

        case "yue":
            return ["zh-HK", "yue-HK", "zh-TW", "zh-CN"]

        case "en":
            let region = (parts.count >= 2 && parts.last?.count == 2) ? parts.last?.uppercased() : nil
            if region == nil || region == "CN" {
                return ["en-US", "en-GB"]
            }
            if region == "US" {
                return ["en-US"]
            }
            return ["en-\(region!)", "en-US"]

        default:
            let region = (parts.count >= 2 && parts.last?.count == 2) ? parts.last?.uppercased() : nil
            let canonical = region.map { "\(lang)-\($0)" } ?? lang
            return [canonical]
        }
    }

    public static func inferLocaleTag(fromText text: String?) -> String? {
        let trimmed = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        var cjkIdeographs = 0
        var japaneseKana = 0
        var koreanHangul = 0
        var latinLetters = 0

        for scalar in trimmed.unicodeScalars {
            let v = scalar.value
            if (0x3040...0x30FF).contains(v) {
                japaneseKana += 1
            } else if (0xAC00...0xD7AF).contains(v) || (0x1100...0x11FF).contains(v) {
                koreanHangul += 1
            } else if (0x4E00...0x9FFF).contains(v) || (0x3400...0x4DBF).contains(v) || (0xF900...0xFAFF).contains(v) {
                cjkIdeographs += 1
            } else if (0x41...0x5A).contains(v) || (0x61...0x7A).contains(v) {
                latinLetters += 1
            }
        }

        if japaneseKana >= 2 { return "ja-JP" }
        if koreanHangul >= 2 { return "ko-KR" }
        if cjkIdeographs >= 2 || (cjkIdeographs >= 1 && latinLetters <= 8) { return "zh-CN" }
        if latinLetters >= 12 && cjkIdeographs == 0 && japaneseKana == 0 && koreanHangul == 0 { return "en-US" }
        return nil
    }

    public static func buildCandidateLocaleTags(
        preference: VoiceDictationLanguage,
        appLanguage: AppLanguage,
        systemPreferredLanguages: [String],
        activeKeyboardLanguage: String? = nil,
        installedKeyboardLanguages: [String] = [],
        contextTextHint: String? = nil,
        lastDetectedLocaleTag: String? = nil,
        fallbackLocaleTag: String? = nil
    ) -> [String] {
        var result: [String] = []
        var seen = Set<String>()

        func appendNormalized(_ raw: String?) {
            guard let raw, !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
            for tag in normalizeSpeechLocaleTags(raw) where seen.insert(tag).inserted {
                result.append(tag)
            }
        }

        // 1. Explicit user dictation language override always wins.
        if preference != .auto, let tag = preference.bcp47Tag {
            appendNormalized(tag)
        } else {
            let primarySystem = systemPreferredLanguages.first {
                !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
            let primarySystemLang = primaryLanguageCode(primarySystem)
            let keyboardLang = primaryLanguageCode(activeKeyboardLanguage)
            let contextLocale = inferLocaleTag(fromText: contextTextHint)
            let contextLang = primaryLanguageCode(contextLocale)
            let lastDetectedLang = primaryLanguageCode(lastDetectedLocaleTag)

            var chineseSearchPool: [String] = []
            if let activeKeyboardLanguage, !activeKeyboardLanguage.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                chineseSearchPool.append(activeKeyboardLanguage)
            }
            chineseSearchPool.append(contentsOf: systemPreferredLanguages)
            chineseSearchPool.append(contentsOf: installedKeyboardLanguages)
            let preferredChineseSource = chineseSearchPool.first { tag in
                let lang = primaryLanguageCode(tag)
                return lang == "zh" || lang == "yue"
            }

            let hasChineseSignal = appLanguage == .zhHans
                || keyboardLang == "zh"
                || keyboardLang == "yue"
                || preferredChineseSource != nil
                || contextLang == "zh"
                || lastDetectedLang == "zh"
                || lastDetectedLang == "yue"

            // 2. Active conversation/draft text containing Chinese immediately prioritizes the
            //    user's preferred Chinese variant.
            if contextLang == "zh" {
                appendNormalized(preferredChineseSource ?? "zh-CN")
            }

            // 3. Pure-English conversation context combined with recent English voice detection
            //    keeps English primary (with Chinese right behind for auto-fallback).
            if contextLang == "en" && lastDetectedLang == "en" {
                appendNormalized(lastDetectedLocaleTag)
                appendNormalized("en-US")
            }

            // 4. If user switched in-app language to Chinese, prefer their Chinese variant (or zh-CN).
            if appLanguage == .zhHans {
                appendNormalized(preferredChineseSource ?? "zh-CN")
            }

            // 5. On an English-system device, if the user currently has a non-English keyboard open
            //    (e.g. Chinese Pinyin keyboard), honor the active keyboard language first.
            if primarySystemLang == "en", let keyboardLang, keyboardLang != "en" {
                appendNormalized(activeKeyboardLanguage)
            }

            // 6. Bilingual English-OS user with Chinese OS secondary language or installed Chinese
            //    keyboard: start with Chinese unless their very last auto-detected turn was English.
            if primarySystemLang == "en" && hasChineseSignal && lastDetectedLang != "en" {
                appendNormalized(preferredChineseSource ?? "zh-CN")
            }

            // 7. Remembered auto-detected locale from the previous turn (when not overridden above).
            appendNormalized(lastDetectedLocaleTag)

            // 8. OS preferred languages (MUST come before Locale.current, which iOS pins to bundle dev region).
            for sysLang in systemPreferredLanguages {
                appendNormalized(sysLang)
            }

            // 9. Active & installed keyboards as additional bilingual signals.
            appendNormalized(activeKeyboardLanguage)
            for kbLang in installedKeyboardLanguages {
                appendNormalized(kbLang)
            }

            // 10. Context locale hint (e.g. ja-JP / ko-KR / en-US).
            appendNormalized(contextLocale)
        }

        // 11. Fallback locale & ultimate en-US safety net.
        appendNormalized(fallbackLocaleTag)
        if seen.insert("en-US").inserted {
            result.append("en-US")
        }
        return result
    }

    public static func buildAutoDetectionAllowedLocales(
        candidates: [String],
        includeBilingualFallback: Bool = false,
        maxCount: Int = 4
    ) -> [String] {
        guard maxCount > 0 else { return [] }
        var selected: [String] = []
        var seenPrimary = Set<String>()

        for candidate in candidates {
            if selected.count >= maxCount { break }
            guard let normalized = normalizeSpeechLocaleTags(candidate).first,
                  let primary = primaryLanguageCode(normalized) else {
                continue
            }
            let bucket = (primary == "yue") ? "zh" : primary
            if seenPrimary.insert(bucket).inserted {
                selected.append(normalized)
            }
        }

        if includeBilingualFallback && selected.count == 1 && maxCount >= 2 {
            let primary = primaryLanguageCode(selected[0])
            if primary == "en" {
                selected.append("zh-CN")
            } else if primary == "zh" || primary == "yue" {
                selected.append("en-US")
            }
        }

        return selected
    }

    public static func shouldProbeAlternateLocale(
        primary: VoiceTranscriptCandidate,
        alternateLocaleTag: String?,
        activeSpeechDurationMs: Int,
        isFinal: Bool
    ) -> Bool {
        let altTag = (alternateLocaleTag ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !altTag.isEmpty,
              let primaryLang = primaryLanguageCode(primary.localeTag),
              let altLang = primaryLanguageCode(altTag),
              primaryLang != altLang,
              activeSpeechDurationMs >= 400 else {
            return false
        }

        let trimmedText = primary.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedText.isEmpty {
            return isFinal || activeSpeechDurationMs >= 1600
        }

        if primary.hasPopulatedConfidence {
            if !isFinal {
                return activeSpeechDurationMs >= 1400 && primary.averageConfidence < 0.52
            }
            if primary.averageConfidence < 0.76 {
                return true
            }
        }

        guard isFinal else { return false }

        let inferredLang = primaryLanguageCode(inferLocaleTag(fromText: trimmedText))
        if primaryLang == "zh" && altLang == "en" && inferredLang == "en" {
            return true
        }
        if primaryLang == "en" && altLang == "zh" && !primary.hasPopulatedConfidence {
            return looksLikeSuspiciousEnglishPhoneticGibberish(trimmedText)
        }
        return false
    }

    public static func chooseBetterAutoDetectTranscript(
        primary: VoiceTranscriptCandidate,
        alternate: VoiceTranscriptCandidate
    ) -> VoiceTranscriptCandidate {
        let primaryText = primary.text.trimmingCharacters(in: .whitespacesAndNewlines)
        let alternateText = alternate.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if primaryText.isEmpty && !alternateText.isEmpty { return alternate }
        if alternateText.isEmpty { return primary }

        let primaryScore = scoreAutoDetectCandidate(primary)
        let alternateScore = scoreAutoDetectCandidate(alternate)

        if alternateScore >= primaryScore + 0.05 {
            return alternate
        }

        let primaryLang = primaryLanguageCode(primary.localeTag)
        let altLang = primaryLanguageCode(alternate.localeTag)
        let primaryInferred = primaryLanguageCode(inferLocaleTag(fromText: primaryText))
        let altInferred = primaryLanguageCode(inferLocaleTag(fromText: alternateText))
        if primaryLang == "zh"
            && altLang == "en"
            && primaryInferred == "en"
            && altInferred == "en"
            && alternateScore >= primaryScore - 0.02 {
            return alternate
        }

        return primary
    }

    static func looksLikeSuspiciousEnglishPhoneticGibberish(_ text: String) -> Bool {
        let words = text
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .split(whereSeparator: \.isWhitespace)
            .map { token in token.filter(\.isLetter) }
            .filter { !$0.isEmpty }
        guard !words.isEmpty else { return true }
        if words.count <= 5 { return true }
        let totalLetters = words.reduce(0) { $0 + $1.count }
        let avgWordLength = Double(totalLetters) / Double(words.count)
        return avgWordLength <= 3.6
    }

    private static func scoreAutoDetectCandidate(_ candidate: VoiceTranscriptCandidate) -> Double {
        let trimmed = candidate.text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return 0.0 }

        var score: Double = candidate.hasPopulatedConfidence
            ? min(max(candidate.averageConfidence, 0.0), 1.0)
            : 0.60

        let candLang = primaryLanguageCode(candidate.localeTag)
        let inferred = primaryLanguageCode(inferLocaleTag(fromText: trimmed))

        if candLang == "zh" {
            if inferred == "zh" { score += 0.06 }
            if inferred == "en" { score -= 0.08 }
        } else if candLang == "en" {
            if inferred == "en" { score += 0.04 }
            let words = trimmed
                .split(whereSeparator: \.isWhitespace)
                .map { token in token.filter(\.isLetter) }
                .filter { !$0.isEmpty }
            if words.count >= 3 {
                let totalLetters = words.reduce(0) { $0 + $1.count }
                let avgLen = Double(totalLetters) / Double(words.count)
                if avgLen < 3.4 {
                    score -= 0.08
                }
            }
        }

        return score
    }

    public static func resolveBestLocaleTag(
        candidates: [String],
        supportedLocaleTags: Set<String>
    ) -> String? {
        guard let firstCandidate = candidates.first else { return nil }
        guard !supportedLocaleTags.isEmpty else { return firstCandidate }

        var normalizedToOriginal: [String: String] = [:]
        var orderedEntries: [(norm: String, original: String)] = []
        for supported in supportedLocaleTags.sorted() {
            let norm = supported
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .replacingOccurrences(of: "_", with: "-")
                .lowercased()
            if !norm.isEmpty && normalizedToOriginal[norm] == nil {
                normalizedToOriginal[norm] = supported
                orderedEntries.append((norm: norm, original: supported))
            }
        }

        // Match each candidate in priority order:
        // 1. Exact normalized BCP-47 match immediately wins.
        // 2. Once all explicit regional variants for a language have been checked without an exact match,
        //    match any supported locale sharing that primary language (e.g. `ja-US` -> `ja-JP`)
        //    before falling through to lower-priority languages such as the `en-US` safety net.
        for (index, candidate) in candidates.enumerated() {
            let norm = candidate
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .replacingOccurrences(of: "_", with: "-")
                .lowercased()
            if let exact = normalizedToOriginal[norm] {
                return exact
            }
            guard let targetLang = primaryLanguageCode(candidate) else { continue }
            let hasLaterSameLanguage = candidates.dropFirst(index + 1).contains { later in
                primaryLanguageCode(later) == targetLang
            }
            if !hasLaterSameLanguage,
               let matched = orderedEntries.first(where: { primaryLanguageCode($0.norm) == targetLang })?.original {
                return matched
            }
        }

        return nil
    }

    public static func shortDisplayLabel(forLocaleTag localeTag: String?) -> String {
        let cleaned = (localeTag ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "_", with: "-")
        guard !cleaned.isEmpty else { return "Auto" }
        let lower = cleaned.lowercased()
        guard let lang = primaryLanguageCode(lower) else { return cleaned.uppercased() }
        switch lang {
        case "zh":
            if lower.contains("-hk") { return "粵語" }
            if lower.contains("-tw") || lower.contains("-hant") || lower.contains("-mo") { return "繁體" }
            return "中文"
        case "yue":
            return "粵語"
        case "en":
            return "EN"
        case "ja":
            return "日本語"
        case "ko":
            return "한국어"
        default:
            return lang.uppercased()
        }
    }

    private static func primaryLanguageCode(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let cleaned = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "_", with: "-")
        guard !cleaned.isEmpty else { return nil }
        let code = cleaned.split(separator: "-").first.map { String($0).lowercased() }
        return (code?.isEmpty == false) ? code : nil
    }
}

/// Upstream `exa.cortex_pb.MessageDeliveryStrategy` controlling how follow-up messages are delivered
/// while an agent is actively running a turn.
/// - `nextInvocation` (`1`): Non-destructive step-boundary steering ("Steer" / "Send Immediately").
/// - `whenIdle` (`2`): FIFO queue ("Queue") held until the active turn completes.
public enum MessageDeliveryStrategy: String, ResilientStringEnum, CaseIterable, Hashable {
    case unspecified = "MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED"
    case nextInvocation = "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"
    case whenIdle = "MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE"

    public static var unknownFallback: MessageDeliveryStrategy { .unspecified }

    public var protoInt: Int {
        switch self {
        case .unspecified: return 0
        case .nextInvocation: return 1
        case .whenIdle: return 2
        }
    }

    public var protoWireName: String { rawValue }

    public var isSteer: Bool { self == .nextInvocation }

    public static func fromProtoInt(_ value: Int) -> MessageDeliveryStrategy {
        switch value {
        case 1: return .nextInvocation
        case 2: return .whenIdle
        default: return .unspecified
        }
    }

    public static func fromRawOrWire(_ raw: String?) -> MessageDeliveryStrategy {
        let cleaned = (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !cleaned.isEmpty else { return .unspecified }
        if let exact = MessageDeliveryStrategy(rawValue: cleaned) { return exact }
        if cleaned.contains("NEXT_INVOCATION") || cleaned.contains("STEER") || cleaned.contains("IMMEDIATE") {
            return .nextInvocation
        }
        if cleaned.contains("WHEN_IDLE") || cleaned.contains("QUEUE") {
            return .whenIdle
        }
        return .unspecified
    }

    public func localizedTitle(for lang: AppLanguage) -> String {
        switch self {
        case .nextInvocation:
            return lang.t("Steer (Send Immediately)", "即时引导 (Steer)")
        case .whenIdle:
            return lang.t("Queue", "排队等待 (Queue)")
        case .unspecified:
            return lang.t("Default", "默认")
        }
    }

    public func localizedDescription(for lang: AppLanguage) -> String {
        switch self {
        case .nextInvocation:
            return lang.t(
                "Inject at the next step boundary without stopping active tools.",
                "不中断正在执行的工具，在下一步模型推理前即时注入你的引导消息。"
            )
        case .whenIdle:
            return lang.t(
                "Hold follow-up messages until the current turn completes.",
                "保留待发消息，等待当前轮次完全结束后按顺序自动发送。"
            )
        case .unspecified:
            return ""
        }
    }
}

/// Pure cross-platform dictation draft synchronization state machine mirroring
/// `shared/core-model/VoiceDictationLanguage.kt` (`VoiceDictationDraftSession`).
///
/// Prevents deleted or manually edited text from ever being overwritten by cumulative
/// `SFSpeechRecognizer` callbacks or delayed graceful-finalization / alternate-language refine
/// results.
public struct VoiceDictationDraftSession: Sendable, Equatable {
    public private(set) var sessionId: UInt64 = 0
    public private(set) var isActive: Bool = false
    public private(set) var draftPrefix: String = ""
    public private(set) var lastAppliedDraft: String? = nil
    public private(set) var latestTranscript: String = ""

    public init() {}

    public static func mergeTranscript(prefix: String, transcript: String) -> String {
        let trimmedTranscript = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedTranscript.isEmpty else { return prefix }
        if prefix.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return trimmedTranscript
        }
        if let last = prefix.last, last.isWhitespace || last.isNewline {
            return prefix + trimmedTranscript
        }
        return prefix + " " + trimmedTranscript
    }

    @discardableResult
    public mutating func beginSession(existingDraft: String) -> UInt64 {
        sessionId &+= 1
        isActive = true
        draftPrefix = existingDraft
        lastAppliedDraft = existingDraft
        latestTranscript = ""
        return sessionId
    }

    public mutating func applyTranscript(sessionId: UInt64, transcript: String) -> String? {
        guard isActive, sessionId == self.sessionId else { return nil }
        let trimmed = transcript.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        latestTranscript = trimmed
        let merged = Self.mergeTranscript(prefix: draftPrefix, transcript: trimmed)
        guard merged != lastAppliedDraft else { return nil }
        lastAppliedDraft = merged
        return merged
    }

    public mutating func resetLiveTranscript(sessionId: UInt64) {
        if isActive && sessionId == self.sessionId {
            latestTranscript = ""
        }
    }

    /// Evaluates a draft text change observed from the UI text field.
    /// Returns `true` when the change represents a genuine user edit/deletion during an active or
    /// finalizing session (cancelling the session immediately so stale callbacks are dropped).
    @discardableResult
    public mutating func handleDraftChanged(_ newDraft: String) -> Bool {
        guard isActive else { return false }
        if newDraft == lastAppliedDraft {
            return false
        }
        cancelSession()
        return true
    }

    public mutating func cancelSession() {
        sessionId &+= 1
        isActive = false
        draftPrefix = ""
        lastAppliedDraft = nil
        latestTranscript = ""
    }

    /// Cancels an active dictation session and returns the exact pre-dictation `draftPrefix` so the
    /// UI can roll back speech transcribed during this session without losing pre-existing typed
    /// text. Returns `nil` when no session was active.
    @discardableResult
    public mutating func cancelAndRestoreDraft() -> String? {
        guard isActive else { return nil }
        let restored = draftPrefix
        cancelSession()
        return restored
    }

    public mutating func finishSession(sessionId: UInt64) {
        guard self.sessionId == sessionId else { return }
        isActive = false
        draftPrefix = ""
        lastAppliedDraft = nil
        latestTranscript = ""
    }
}

/// Pure cross-platform acoustic amplitude normalizer & rolling bar history helper mirroring
/// `shared/core-model/VoiceDictationLanguage.kt` (`VoiceWaveformNormalizer`).
public enum VoiceWaveformNormalizer {
    public static let defaultBarCount: Int = 36
    public static let stepIntervalSeconds: Double = 0.055

    private static let linearNoiseFloorRms: Double = 0.004
    private static let linearMinDb: Double = -50.0
    private static let linearMaxDb: Double = -8.0

    private static let androidMinRmsDb: Float = -0.5
    private static let androidMaxRmsDb: Float = 10.0

    private static let attackTimeConstantSeconds: Double = 0.045
    private static let releaseTimeConstantSeconds: Double = 0.115

    public static func initialSamples(count: Int = defaultBarCount) -> [Float] {
        guard count > 0 else { return [] }
        return Array(repeating: 0, count: count)
    }

    /// Normalizes a linear PCM RMS amplitude (`0.0...1.0`, e.g. from iOS `AVAudioEngine`) into `0...1`.
    public static func normalizeLinearRms(_ rms: Double) -> Float {
        guard rms.isFinite, rms >= linearNoiseFloorRms else { return 0 }
        let db = 20.0 * log10(max(rms, 1e-6))
        let linear = min(max((db - linearMinDb) / (linearMaxDb - linearMinDb), 0.0), 1.0)
        return Float(min(max(pow(linear, 0.85), 0.0), 1.0))
    }

    /// Normalizes Android `RecognitionListener.onRmsChanged(rmsdB)` into `0...1` for cross-platform parity.
    public static func normalizeAndroidRmsDb(_ rmsDb: Float) -> Float {
        guard rmsDb.isFinite, rmsDb > androidMinRmsDb else { return 0 }
        let linear = min(max((rmsDb - androidMinRmsDb) / (androidMaxRmsDb - androidMinRmsDb), 0), 1)
        return Float(min(max(pow(Double(linear), 0.85), 0.0), 1.0))
    }

    /// Applies fast-attack / natural-decay envelope smoothing between consecutive waveform ticks.
    public static func smoothLevel(previous: Float, incoming: Float) -> Float {
        let prev = min(max(previous, 0), 1)
        let next = min(max(incoming, 0), 1)
        let blended = next >= prev
            ? (prev * 0.30 + next * 0.70)
            : (prev * 0.62 + next * 0.38)
        return blended < 0.02 ? 0 : min(max(blended, 0), 1)
    }

    /// Applies frame-rate-independent fast-attack / natural-decay envelope smoothing so 60Hz and
    /// 120Hz ProMotion displays converge along the exact same acoustic curve.
    public static func smoothLevelForDelta(
        previous: Float,
        incoming: Float,
        deltaSeconds: Double
    ) -> Float {
        let prev = min(max(previous, 0), 1)
        let next = min(max(incoming, 0), 1)
        guard deltaSeconds.isFinite, deltaSeconds > 0 else { return prev }
        let clampedDt = min(max(deltaSeconds, 0), 0.25)
        let tau = next >= prev ? attackTimeConstantSeconds : releaseTimeConstantSeconds
        let alpha = Float(min(max(1.0 - exp(-clampedDt / tau), 0), 1))
        let blended = prev + (next - prev) * alpha
        return (blended < 0.015 && next <= 0.015) ? 0 : min(max(blended, 0), 1)
    }

    /// Shifts a rolling waveform buffer left by 1 slot and appends `sample` at the right edge.
    public static func appendSample(
        to history: [Float],
        sample: Float,
        capacity: Int = defaultBarCount
    ) -> [Float] {
        guard capacity > 0 else { return [] }
        let clamped = min(max(sample, 0), 1)
        let keepCount = capacity - 1
        var result: [Float] = []
        result.reserveCapacity(capacity)
        let padCount = max(0, keepCount - history.count)
        if padCount > 0 {
            result.append(contentsOf: repeatElement(Float(0), count: padCount))
        }
        let startIdx = max(0, history.count - keepCount)
        for idx in startIdx..<history.count {
            result.append(min(max(history[idx], 0), 1))
        }
        result.append(clamped)
        return result
    }
}

public struct AppAppearancePreferences: Codable, Sendable, Equatable {
    public var interfaceLayout: InterfaceLayoutMode
    public var appearanceMode: AppAppearanceMode
    public var language: AppLanguage
    public var fontSizePt: Int
    public var collapsedProjectIds: Set<String>
    public var pinnedProjectIds: Set<String>
    public var notificationsEnabled: Bool
    public var suppressManualStopNotification: Bool
    public var liveUpdatesEnabled: Bool
    public var globalPermissionPreset: AgentPermissionPreset
    public var terminalSandboxEnabled: Bool
    public var queuedMessageDeliveryStrategy: MessageDeliveryStrategy

    public init(
        interfaceLayout: InterfaceLayoutMode = .softwareEngineering,
        appearanceMode: AppAppearanceMode = .system,
        language: AppLanguage = .english,
        fontSizePt: Int = 14,
        collapsedProjectIds: Set<String> = [],
        pinnedProjectIds: Set<String> = [],
        notificationsEnabled: Bool = true,
        suppressManualStopNotification: Bool = true,
        liveUpdatesEnabled: Bool = true,
        globalPermissionPreset: AgentPermissionPreset = .defaultSandbox,
        terminalSandboxEnabled: Bool = true,
        queuedMessageDeliveryStrategy: MessageDeliveryStrategy = .whenIdle
    ) {
        self.interfaceLayout = interfaceLayout
        self.appearanceMode = appearanceMode
        self.language = language
        self.fontSizePt = [12, 14, 16].contains(fontSizePt) ? fontSizePt : 14
        self.collapsedProjectIds = collapsedProjectIds
        self.pinnedProjectIds = pinnedProjectIds
        self.notificationsEnabled = notificationsEnabled
        self.suppressManualStopNotification = suppressManualStopNotification
        self.liveUpdatesEnabled = liveUpdatesEnabled
        self.globalPermissionPreset = globalPermissionPreset
        self.terminalSandboxEnabled = terminalSandboxEnabled
        self.queuedMessageDeliveryStrategy = queuedMessageDeliveryStrategy == .unspecified ? .whenIdle : queuedMessageDeliveryStrategy
    }

    private enum CodingKeys: String, CodingKey {
        case interfaceLayout
        case appearanceMode
        case language
        case fontSizePt
        case collapsedProjectIds
        case pinnedProjectIds
        case notificationsEnabled
        case suppressManualStopNotification
        case liveUpdatesEnabled
        case globalPermissionPreset
        case terminalSandboxEnabled
        case queuedMessageDeliveryStrategy
    }

    private enum LegacyCodingKeys: String, CodingKey {
        case theme
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let decodedLayout = try container.decodeIfPresent(InterfaceLayoutMode.self, forKey: .interfaceLayout) ?? .softwareEngineering
        let decodedAppearanceMode: AppAppearanceMode
        if let explicitMode = try container.decodeIfPresent(AppAppearanceMode.self, forKey: .appearanceMode) {
            decodedAppearanceMode = explicitMode
        } else {
            // Migrate legacy `appearance_prefs.json` snapshots without `appearanceMode`.
            let legacyContainer = try decoder.container(keyedBy: LegacyCodingKeys.self)
            let legacyTheme = try legacyContainer.decodeIfPresent(String.self, forKey: .theme)
            decodedAppearanceMode = (legacyTheme == "Everforest Light") ? .light : .system
        }
        let decodedLanguage = try container.decodeIfPresent(AppLanguage.self, forKey: .language) ?? .english
        let rawFontSize = try container.decodeIfPresent(Int.self, forKey: .fontSizePt) ?? 14
        let decodedCollapsed = try container.decodeIfPresent(Set<String>.self, forKey: .collapsedProjectIds) ?? []
        let decodedPinned = try container.decodeIfPresent(Set<String>.self, forKey: .pinnedProjectIds) ?? []
        let decodedNotifications = try container.decodeIfPresent(Bool.self, forKey: .notificationsEnabled) ?? true
        let decodedSuppressStop = try container.decodeIfPresent(Bool.self, forKey: .suppressManualStopNotification) ?? true
        let decodedLiveUpdates = try container.decodeIfPresent(Bool.self, forKey: .liveUpdatesEnabled) ?? true
        let decodedPermission = try container.decodeIfPresent(AgentPermissionPreset.self, forKey: .globalPermissionPreset) ?? .defaultSandbox
        let decodedSandbox = try container.decodeIfPresent(Bool.self, forKey: .terminalSandboxEnabled) ?? true
        let decodedDelivery = try container.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .queuedMessageDeliveryStrategy) ?? .whenIdle

        self.init(
            interfaceLayout: decodedLayout,
            appearanceMode: decodedAppearanceMode,
            language: decodedLanguage,
            fontSizePt: rawFontSize,
            collapsedProjectIds: decodedCollapsed,
            pinnedProjectIds: decodedPinned,
            notificationsEnabled: decodedNotifications,
            suppressManualStopNotification: decodedSuppressStop,
            liveUpdatesEnabled: decodedLiveUpdates,
            globalPermissionPreset: decodedPermission,
            terminalSandboxEnabled: decodedSandbox,
            queuedMessageDeliveryStrategy: decodedDelivery
        )
    }
}

public struct QueuedMessageItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var cascadeId: String
    public var text: String
    public var attachments: [ComposerAttachmentChip]
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        cascadeId: String,
        text: String,
        attachments: [ComposerAttachmentChip] = [],
        createdAt: Date = Date()
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.text = text
        self.attachments = attachments
        self.createdAt = createdAt
    }
}

public struct ConversationTurnSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(stepIndex)" }
    public var turnNumber: Int
    public var stepIndex: Int
    public var promptPreview: String
    public var timestamp: Date

    public init(turnNumber: Int, stepIndex: Int, promptPreview: String, timestamp: Date = Date()) {
        self.turnNumber = turnNumber
        self.stepIndex = stepIndex
        self.promptPreview = promptPreview
        self.timestamp = timestamp
    }
}

/// Structured local notification payload emitted when a live conversation transitions
/// into a user-notifiable state (approval required, run completed, or error).
public struct LocalNotificationEvent: Sendable, Equatable {
    public let id: String
    public let cascadeId: String
    public let title: String
    public let body: String
    public let newStatus: CortexStepStatus
    public let isApproval: Bool
    public let stepIndex: Int
    public let totalSteps: Int
    public let pendingActionPreview: String?

    public init(
        id: String,
        cascadeId: String,
        title: String,
        body: String,
        newStatus: CortexStepStatus,
        isApproval: Bool,
        stepIndex: Int = 1,
        totalSteps: Int = 1,
        pendingActionPreview: String? = nil
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.title = title
        self.body = body
        self.newStatus = newStatus
        self.isApproval = isApproval
        self.stepIndex = stepIndex
        self.totalSteps = totalSteps
        self.pendingActionPreview = pendingActionPreview
    }
}

/// Evaluates whether a conversation status transition should emit a proactive push/local notification,
/// and provides surgical per-conversation notification cleanup filtering (never clearing sibling tasks).
public enum NotificationPolicy: Sendable {
    public struct DeliveredNotificationMeta: Sendable, Equatable {
        public let identifier: String
        public let threadIdentifier: String
        public let userInfoCascadeId: String?

        public init(identifier: String, threadIdentifier: String, userInfoCascadeId: String?) {
            self.identifier = identifier
            self.threadIdentifier = threadIdentifier
            self.userInfoCascadeId = userInfoCascadeId
        }
    }

    public static func shouldNotify(
        previousStatus: CortexStepStatus,
        newStatus: CortexStepStatus,
        wasManuallyCancelled: Bool,
        preferences: AppAppearancePreferences
    ) -> Bool {
        guard preferences.notificationsEnabled else { return false }
        if wasManuallyCancelled && preferences.suppressManualStopNotification {
            return false
        }
        if previousStatus == newStatus {
            return false
        }
        let settledFromActiveRun = (previousStatus == .inProgress || previousStatus == .pending)
            && newStatus == .unspecified
        return newStatus == .waiting
            || newStatus == .blocked
            || newStatus == .done
            || newStatus == .error
            || settledFromActiveRun
    }

    /// Returns ONLY the delivered notification identifiers belonging to `cascadeId`, ensuring
    /// interacting with or opening one task never dismisses notifications for other tasks.
    public static func matchingIdentifiersToClear(
        forCascadeId cascadeId: String,
        delivered: [DeliveredNotificationMeta]
    ) -> [String] {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        return delivered.compactMap { item in
            let matchesUserInfo = item.userInfoCascadeId.map {
                $0 == trimmed || AntigravityCloudDetector.matchesCascadeIdentifier($0, trimmed)
            } ?? false
            let matchesThread = item.threadIdentifier == trimmed
                || AntigravityCloudDetector.matchesCascadeIdentifier(item.threadIdentifier, trimmed)
            return (matchesUserInfo || matchesThread) ? item.identifier : nil
        }
    }
}

/// Upstream `exa.language_server_pb.CodeRevertActionType` returned by
/// `LanguageServerService/GetRevertPreview` or derived locally for Cloud sessions.
public enum RevertCodeActionType: String, ResilientStringEnum, CaseIterable, Hashable {
    case unspecified = "CODE_REVERT_ACTION_TYPE_UNSPECIFIED"
    case modify = "CODE_REVERT_ACTION_TYPE_MODIFY"
    case create = "CODE_REVERT_ACTION_TYPE_CREATE"
    case delete = "CODE_REVERT_ACTION_TYPE_DELETE"

    public static var unknownFallback: RevertCodeActionType { .unspecified }

    public func localizedBadge(language: AppLanguage) -> String {
        switch self {
        case .create: return language.t("Create", "还原新建")
        case .delete: return language.t("Delete", "删除")
        case .modify, .unspecified: return language.t("Modified", "还原修改")
        }
    }

    public static func fromRawOrWire(_ raw: String?) -> RevertCodeActionType {
        let cleaned = raw?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() ?? ""
        guard !cleaned.isEmpty else { return .unspecified }
        if let exact = Self.allCases.first(where: { $0.rawValue == cleaned }) {
            return exact
        }
        if cleaned == "1" || cleaned.contains("MODIFY") { return .modify }
        if cleaned == "2" || cleaned.contains("CREATE") { return .create }
        if cleaned == "3" || cleaned.contains("DELETE") { return .delete }
        return .unspecified
    }
}

public struct RevertFilePreview: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String { fileUri }
    public var fileUri: String
    public var displayPath: String
    public var actionType: RevertCodeActionType
    public var additions: Int
    public var deletions: Int

    public init(
        fileUri: String,
        displayPath: String,
        actionType: RevertCodeActionType = .modify,
        additions: Int = 0,
        deletions: Int = 0
    ) {
        self.fileUri = fileUri
        self.displayPath = displayPath
        self.actionType = actionType
        self.additions = additions
        self.deletions = deletions
    }
}

public struct RevertPreviewResult: Codable, Sendable, Equatable {
    public var files: [RevertFilePreview]
    public var errorMessage: String?
    public var supportsConversationOnly: Bool
    public var isDerivedLocally: Bool

    public init(
        files: [RevertFilePreview] = [],
        errorMessage: String? = nil,
        supportsConversationOnly: Bool = true,
        isDerivedLocally: Bool = false
    ) {
        self.files = files
        self.errorMessage = errorMessage
        self.supportsConversationOnly = supportsConversationOnly
        self.isDerivedLocally = isDerivedLocally
    }

    /// Derives affected workspace files locally from cached steps after `targetStepIndex`,
    /// matching Antigravity Browser's client-side Cloud preview (`Mc2QKe`).
    public static func deriveLocally(
        from steps: [CascadeStep],
        targetStepIndex: Int
    ) -> [RevertFilePreview] {
        var orderedUris: [String] = []
        var byUri: [String: RevertFilePreview] = [:]
        let sorted = steps
            .filter { $0.stepIndex > targetStepIndex }
            .sorted { $0.stepIndex < $1.stepIndex }
        for step in sorted {
            guard step.type == .codeAction,
                  step.status == .done,
                  let ca = step.codeAction,
                  !ca.isArtifactFile,
                  ca.hasResolvedFilePath else {
                continue
            }
            let uri = ca.targetFileUri.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !uri.isEmpty else { continue }
            if var existing = byUri[uri] {
                existing.additions += max(0, ca.additions)
                existing.deletions += max(0, ca.deletions)
                byUri[uri] = existing
            } else {
                let lowerDesc = ca.description.lowercased()
                let inferredAction: RevertCodeActionType
                if ca.additions > 0 && ca.deletions == 0 && lowerDesc.contains("create") {
                    inferredAction = .delete
                } else if ca.deletions > 0 && ca.additions == 0 && lowerDesc.contains("delete") {
                    inferredAction = .create
                } else {
                    inferredAction = .modify
                }
                let display = ca.fileName.trimmingCharacters(in: .whitespacesAndNewlines)
                orderedUris.append(uri)
                byUri[uri] = RevertFilePreview(
                    fileUri: uri,
                    displayPath: display.isEmpty ? uri : display,
                    actionType: inferredAction,
                    additions: max(0, ca.additions),
                    deletions: max(0, ca.deletions)
                )
            }
        }
        return orderedUris.compactMap { byUri[$0] }
    }

    /// Returns `true` when a step is eligible for the Revert ("Undo to this point") action,
    /// aligned with Antigravity Browser (`shd` + `Lhd`):
    /// - Only delivered `.userInput` steps (not queued in outbox, not failed/pending).
    /// - On Cloud (`remote`) sessions, interrupting steer steps sent while the agent was running
    ///   are not revertible.
    public static func canRevertUserStep(
        _ step: CascadeStep,
        isCloudConversation: Bool
    ) -> Bool {
        guard step.type == .userInput else { return false }
        if step.isQueuedInOutbox { return false }
        if step.status == .error || step.status == .pending { return false }
        if isCloudConversation && step.deliveryStrategy.isSteer { return false }
        return true
    }
}

/// Upstream `exa.language_server_pb.ForkTarget` enum shared by both
/// `LanguageServerService/ForkConversation` and `JetskiRemoteAgentProxyService/ForkConversation`.
public enum ForkConversationTarget: String, ResilientStringEnum, CaseIterable, Hashable {
    case unspecified = "FORK_TARGET_UNSPECIFIED"
    case currentWorkspace = "FORK_TARGET_CURRENT_WORKSPACE"
    case newWorktree = "FORK_TARGET_NEW_WORKTREE"
    case newWorkspace = "FORK_TARGET_NEW_WORKSPACE"

    public static var unknownFallback: ForkConversationTarget { .unspecified }

    public var protoValue: Int {
        switch self {
        case .unspecified: return 0
        case .currentWorkspace: return 1
        case .newWorktree: return 2
        case .newWorkspace: return 3
        }
    }

    public static func fromRawOrWire(_ raw: String?) -> ForkConversationTarget {
        let cleaned = raw?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() ?? ""
        guard !cleaned.isEmpty else { return .unspecified }
        if let exact = Self.allCases.first(where: { $0.rawValue == cleaned }) {
            return exact
        }
        if cleaned == "1" || cleaned.contains("CURRENT_WORKSPACE") { return .currentWorkspace }
        if cleaned == "2" || cleaned.contains("WORKTREE") { return .newWorktree }
        if cleaned == "3" || cleaned.contains("NEW_WORKSPACE") { return .newWorkspace }
        return .unspecified
    }
}

/// Result returned by `LanguageServerService/ForkConversation` (Desktop/Relay) or
/// `JetskiRemoteAgentProxyService/ForkConversation` (Cloud Direct).
public struct ForkConversationResult: Codable, Sendable, Equatable, Hashable {
    public var newCascadeId: String
    public var newWorkspaceUri: String
    public var newWorkspaceName: String
    public var forkedAtStepIndex: Int
    public var newProjectId: String
    public var newEnvironmentId: String
    public var warnings: [String]

    public init(
        newCascadeId: String,
        newWorkspaceUri: String = "",
        newWorkspaceName: String = "",
        forkedAtStepIndex: Int = -1,
        newProjectId: String = "",
        newEnvironmentId: String = "",
        warnings: [String] = []
    ) {
        self.newCascadeId = newCascadeId
        self.newWorkspaceUri = newWorkspaceUri
        self.newWorkspaceName = newWorkspaceName
        self.forkedAtStepIndex = forkedAtStepIndex
        self.newProjectId = newProjectId
        self.newEnvironmentId = newEnvironmentId
        self.warnings = warnings
    }

    /// Returns `true` when a completed assistant response step is eligible for Fork Conversation,
    /// aligned with Antigravity Browser 2.38.0 (`Zhd` / `ZP`).
    public static func canForkAssistantStep(
        _ step: CascadeStep,
        isCloudConversation: Bool,
        isStepActivelyStreaming: Bool = false
    ) -> Bool {
        guard !isCloudConversation, !isStepActivelyStreaming else { return false }
        guard step.type == .plannerResponse || step.type == .notifyUser else { return false }
        guard step.stepIndex >= 0 else { return false }
        if step.status == .error || step.status == .pending || step.status == .inProgress {
            return false
        }
        let prose = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return !prose.isEmpty
    }

    /// Computes available Fork targets matching Antigravity Browser 2.38.0 (`Uhd` + `productCopy`).
    public static func availableTargets(hasWorkspace: Bool) -> [ForkConversationTarget] {
        hasWorkspace ? [.currentWorkspace, .newWorktree] : [.currentWorkspace]
    }
}
