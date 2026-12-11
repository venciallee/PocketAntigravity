import Foundation

/// Maps to `exa.cortex_pb.CortexStepStatus` (binary field 4 on `gemini_coder.Step`).
public enum CortexStepStatus: Int, Codable, Sendable, CaseIterable {
    case unspecified = 0
    case pending = 1
    case inProgress = 2
    case done = 3
    case error = 4
    case cancelled = 5
    case blocked = 7
    case waiting = 9

    public var jsonName: String {
        switch self {
        case .unspecified: return "CORTEX_STEP_STATUS_UNSPECIFIED"
        case .pending: return "CORTEX_STEP_STATUS_PENDING"
        case .inProgress: return "CORTEX_STEP_STATUS_IN_PROGRESS"
        case .done: return "CORTEX_STEP_STATUS_DONE"
        case .error: return "CORTEX_STEP_STATUS_ERROR"
        case .cancelled: return "CORTEX_STEP_STATUS_CANCELLED"
        case .blocked: return "CORTEX_STEP_STATUS_BLOCKED"
        case .waiting: return "CORTEX_STEP_STATUS_WAITING"
        }
    }

    public var displayBadgeText: String {
        switch self {
        case .unspecified: return "IDLE"
        case .pending: return "QUEUED"
        case .inProgress: return "RUNNING"
        case .done: return "DONE"
        case .error: return "ERROR"
        case .cancelled: return "STOPPED"
        case .blocked: return "BLOCKED"
        case .waiting: return "WAITING"
        }
    }

    public static func from(jsonName: String) -> CortexStepStatus {
        for status in Self.allCases where status.jsonName == jsonName {
            return status
        }
        let upper = jsonName.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upper.contains("WAITING") || upper.contains("NEEDS_USER") || upper.contains("APPROVAL") || upper.contains("PAUSED") {
            return .waiting
        }
        if upper.contains("BLOCKED") {
            return .blocked
        }
        if upper.contains("RUNNING")
            || upper.contains("IN_PROGRESS")
            || upper.contains("GENERAT")
            || upper.contains("THINK")
            || upper.contains("PROCESS")
            || upper.contains("WORK")
            || upper.contains("ACTIVE")
            || upper.contains("BUSY")
            || upper.contains("STREAMING")
            || upper.contains("EXECUTING") {
            return .inProgress
        }
        if upper.contains("PENDING") || upper.contains("QUEUED") {
            return .pending
        }
        if upper.contains("ERROR") || upper.contains("FAIL") {
            return .error
        }
        if upper.contains("CANCEL") || upper.contains("ABORT") || upper.contains("STOP") || upper.contains("INTERRUPT") {
            return .cancelled
        }
        if upper.contains("DONE") || upper.contains("COMPLETE") || upper.contains("FINISH") {
            return .done
        }
        // Maps `CASCADE_RUN_STATUS_IDLE` and `UNSPECIFIED` cleanly to `.unspecified` (`IDLE`)
        return .unspecified
    }

    /// Maps upstream numeric `CascadeRunStatus` enum values:
    /// `0 = UNSPECIFIED`, `1 = IDLE`, `2 = RUNNING`, `3 = WAITING_FOR_USER`, `4 = CANCELLED`.
    public static func from(cascadeRunStatusCode code: Int) -> CortexStepStatus {
        switch code {
        case 2: return .inProgress
        case 3: return .waiting
        case 4: return .cancelled
        default: return .unspecified
        }
    }
}

/// Maps to `exa.cortex_pb.CortexStepType` (binary field 1 on `gemini_coder.Step`).
public enum CortexStepType: Int, Codable, Sendable, CaseIterable {
    case unspecified = 0
    case codeAction = 5
    case viewFile = 8
    case listDirectory = 9
    case userInput = 14
    case plannerResponse = 15
    case generateImage = 17
    case runCommand = 21
    case checkpoint = 23
    case commandStatus = 28
    case readUrlContent = 31
    case viewContentChunk = 32
    case search = 33
    case workspaceApi = 47
    case taskBoundary = 81
    case notifyUser = 82
    case codeAcknowledgement = 83
    case browserSubagent = 85
    case ephemeralMessage = 90
    case conversationHistory = 98
    case knowledgeArtifacts = 99
    case sendCommandInput = 100
    case subagentInvocation = 130
    case dynamicWorkflow = 131
    case swarmBoard = 132
    case mcpToolCall = 133
    case backgroundTask = 134
    case sideQuestion = 135
    case errorMessage = 136
    case generic = 137

    public var jsonName: String {
        switch self {
        case .unspecified: return "CORTEX_STEP_TYPE_UNSPECIFIED"
        case .codeAction: return "CORTEX_STEP_TYPE_CODE_ACTION"
        case .viewFile: return "CORTEX_STEP_TYPE_VIEW_FILE"
        case .listDirectory: return "CORTEX_STEP_TYPE_LIST_DIRECTORY"
        case .userInput: return "CORTEX_STEP_TYPE_USER_INPUT"
        case .plannerResponse: return "CORTEX_STEP_TYPE_PLANNER_RESPONSE"
        case .generateImage: return "CORTEX_STEP_TYPE_GENERATE_IMAGE"
        case .runCommand: return "CORTEX_STEP_TYPE_RUN_COMMAND"
        case .checkpoint: return "CORTEX_STEP_TYPE_CHECKPOINT"
        case .commandStatus: return "CORTEX_STEP_TYPE_COMMAND_STATUS"
        case .readUrlContent: return "CORTEX_STEP_TYPE_READ_URL_CONTENT"
        case .viewContentChunk: return "CORTEX_STEP_TYPE_VIEW_CONTENT_CHUNK"
        case .search: return "CORTEX_STEP_TYPE_SEARCH"
        case .workspaceApi: return "CORTEX_STEP_TYPE_WORKSPACE_API"
        case .taskBoundary: return "CORTEX_STEP_TYPE_TASK_BOUNDARY"
        case .notifyUser: return "CORTEX_STEP_TYPE_NOTIFY_USER"
        case .codeAcknowledgement: return "CORTEX_STEP_TYPE_CODE_ACKNOWLEDGEMENT"
        case .browserSubagent: return "CORTEX_STEP_TYPE_BROWSER_SUBAGENT"
        case .ephemeralMessage: return "CORTEX_STEP_TYPE_EPHEMERAL_MESSAGE"
        case .conversationHistory: return "CORTEX_STEP_TYPE_CONVERSATION_HISTORY"
        case .knowledgeArtifacts: return "CORTEX_STEP_TYPE_KNOWLEDGE_ARTIFACTS"
        case .sendCommandInput: return "CORTEX_STEP_TYPE_SEND_COMMAND_INPUT"
        case .subagentInvocation: return "CORTEX_STEP_TYPE_SUBAGENT_INVOCATION"
        case .dynamicWorkflow: return "CORTEX_STEP_TYPE_DYNAMIC_WORKFLOW"
        case .swarmBoard: return "CORTEX_STEP_TYPE_SWARM_BOARD"
        case .mcpToolCall: return "CORTEX_STEP_TYPE_MCP_TOOL_CALL"
        case .backgroundTask: return "CORTEX_STEP_TYPE_BACKGROUND_TASK"
        case .sideQuestion: return "CORTEX_STEP_TYPE_SIDE_QUESTION"
        case .errorMessage: return "CORTEX_STEP_TYPE_ERROR_MESSAGE"
        case .generic: return "CORTEX_STEP_TYPE_GENERIC"
        }
    }

    /// True if this step represents a file read, directory scan, search, file edit, or generic tool
    /// call that can be grouped into a collapsible `Working` / `Worked for` evidence row when consecutive.
    public var isGroupableEvidenceStep: Bool {
        switch self {
        case .codeAction, .viewFile, .listDirectory, .search, .viewContentChunk, .runCommand, .generic:
            return true
        default:
            return false
        }
    }
}

/// Thumbs up / thumbs down sentiment rating for an assistant response step,
/// matching Antigravity Browser's `FeedbackKind` (`"positive"` / `"negative"`).
public enum MessageFeedbackKind: String, ResilientStringEnum, Hashable, CaseIterable {
    case positive = "positive"
    case negative = "negative"

    public static var unknownFallback: MessageFeedbackKind { .positive }
}

// MARK: - 7-Segment Task Progress & Checklist (UE07, UE13)

/// Status of an individual checklist item inside a `TaskBoundaryPayload` (`UE07`).
public enum TaskChecklistStatus: String, ResilientStringEnum, CaseIterable {
    case done
    case inProgress
    case waiting
    case pending

    public static var unknownFallback: TaskChecklistStatus { .pending }
}

/// Status of an individual checklist item emitted by Antigravity `update_steps`.
public enum StepPlanStatus: String, ResilientStringEnum, CaseIterable {
    case done = "done"
    case inProgress = "in_progress"
    case pending = "pending"
    case skipped = "skipped"
    case failed = "failed"

    public static var unknownFallback: StepPlanStatus { .pending }

    public static func fromWireValue(_ raw: String?) -> StepPlanStatus {
        guard let raw else { return .pending }
        let normalized = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
            .replacingOccurrences(of: "-", with: "_")
        switch normalized {
        case "done", "completed", "complete":
            return .done
        case "in_progress", "inprogress", "running", "active":
            return .inProgress
        case "skipped", "skip", "cancelled", "canceled":
            return .skipped
        case "failed", "fail", "error":
            return .failed
        default:
            return .pending
        }
    }
}

public struct StepPlanItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(status.rawValue)-\(title)" }
    public var title: String
    public var status: StepPlanStatus

    public init(title: String, status: StepPlanStatus = .pending) {
        self.title = title
        self.status = status
    }
}

public struct StepPlanPayload: Codable, Sendable, Equatable {
    public var steps: [StepPlanItem]

    public init(steps: [StepPlanItem] = []) {
        self.steps = steps
    }

    public var totalCount: Int { steps.count }
    public var completedCount: Int { steps.filter { $0.status == .done }.count }
    public var progressFraction: Double {
        guard totalCount > 0 else { return 0 }
        return min(1.0, max(0.0, Double(completedCount) / Double(totalCount)))
    }

    public static func parseFromJSONString(_ raw: String?) -> StepPlanPayload? {
        guard let raw else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("["),
              let data = trimmed.data(using: .utf8),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            return nil
        }
        let parsed: [StepPlanItem] = arr.compactMap { obj in
            let titleRaw = (obj["title"] as? String)
                ?? (obj["text"] as? String)
                ?? (obj["label"] as? String)
            guard let title = titleRaw?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !title.isEmpty else {
                return nil
            }
            let status = StepPlanStatus.fromWireValue(obj["status"] as? String)
            return StepPlanItem(title: title, status: status)
        }
        return parsed.isEmpty ? nil : StepPlanPayload(steps: parsed)
    }
}

/// Checklist row rendered beneath the segmented progress bar in `CascadeChatViewController` (`UE07`).
public struct TaskChecklistItem: Codable, Sendable, Equatable, Identifiable {
    public typealias Status = TaskChecklistStatus

    public var id: String
    public var title: String
    public var status: TaskChecklistStatus
    public var trailingBadge: String?

    public init(
        id: String,
        title: String,
        status: TaskChecklistStatus,
        trailingBadge: String? = nil
    ) {
        self.id = id
        self.title = title
        self.status = status
        self.trailingBadge = trailingBadge
    }
}

/// Segmented task progress card payload (`Task · 4 of 7 done · 2m 41s` in `UE07`).
public struct TaskBoundaryPayload: Codable, Sendable, Equatable {
    public var taskName: String
    public var taskStatus: String
    public var taskSummary: String
    public var completedCount: Int
    public var totalCount: Int
    public var elapsedLabel: String
    public var checklist: [TaskChecklistItem]

    public init(
        taskName: String,
        taskStatus: String,
        taskSummary: String,
        completedCount: Int = 4,
        totalCount: Int = 7,
        elapsedLabel: String = "2m 41s",
        checklist: [TaskChecklistItem] = []
    ) {
        self.taskName = taskName
        self.taskStatus = taskStatus
        self.taskSummary = taskSummary
        self.completedCount = completedCount
        self.totalCount = totalCount
        self.elapsedLabel = elapsedLabel
        self.checklist = checklist
    }

    public var completedItems: Int {
        get { completedCount }
        set { completedCount = newValue }
    }

    public var totalItems: Int {
        get { totalCount }
        set { totalCount = newValue }
    }

    public var progressFraction: Double {
        guard totalCount > 0 else { return 0 }
        return min(1.0, max(0.0, Double(completedCount) / Double(totalCount)))
    }
}

// MARK: - Step Payloads

public struct PlannerResponsePayload: Codable, Sendable, Equatable {
    public var response: String
    public var thinking: String?
    public var thinkingDurationSeconds: Double?
    public var messageId: String?
    public var referencedFiles: [String]

    public init(
        response: String,
        thinking: String? = nil,
        thinkingDurationSeconds: Double? = nil,
        messageId: String? = nil,
        referencedFiles: [String] = []
    ) {
        self.response = response
        self.thinking = thinking
        self.thinkingDurationSeconds = thinkingDurationSeconds
        self.messageId = messageId
        self.referencedFiles = referencedFiles
    }
}

public struct RunCommandPayload: Codable, Sendable, Equatable {
    public var commandId: String
    public var commandLine: String
    public var proposedCommandLine: String?
    public var cwd: String
    public var exitCode: Int?
    public var outputPreview: String?
    public var durationMs: Int?

    public init(
        commandId: String,
        commandLine: String,
        proposedCommandLine: String? = nil,
        cwd: String,
        exitCode: Int? = nil,
        outputPreview: String? = nil,
        durationMs: Int? = nil
    ) {
        self.commandId = commandId
        self.commandLine = commandLine
        self.proposedCommandLine = proposedCommandLine
        self.cwd = cwd
        self.exitCode = exitCode
        self.outputPreview = outputPreview
        self.durationMs = durationMs
    }
}

public struct CodeActionPayload: Codable, Sendable, Equatable {
    public var targetFileUri: String
    public var description: String
    public var additions: Int
    public var deletions: Int
    public var isArtifactFile: Bool
    public var startLine: Int?
    public var endLine: Int?
    public var diffPreviewLines: [String]
    public var fileContent: String?

    public init(
        targetFileUri: String,
        description: String,
        additions: Int,
        deletions: Int,
        isArtifactFile: Bool = false,
        startLine: Int? = nil,
        endLine: Int? = nil,
        diffPreviewLines: [String] = [],
        fileContent: String? = nil
    ) {
        self.targetFileUri = targetFileUri
        self.description = description
        self.additions = additions
        self.deletions = deletions
        self.isArtifactFile = isArtifactFile
        self.startLine = startLine
        self.endLine = endLine
        self.diffPreviewLines = diffPreviewLines
        self.fileContent = fileContent
    }

    public static func isPlaceholderUri(_ uri: String?) -> Bool {
        let trimmed = uri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty
            || trimmed.caseInsensitiveCompare("workspace/file") == .orderedSame
            || trimmed.caseInsensitiveCompare("file://workspace/file") == .orderedSame
    }

    public static func isPlaceholderDescription(_ description: String?) -> Bool {
        let trimmed = description?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty
            || trimmed.caseInsensitiveCompare("Modified file") == .orderedSame
            || trimmed.caseInsensitiveCompare("Updated file") == .orderedSame
    }

    public var hasResolvedFilePath: Bool {
        !Self.isPlaceholderUri(targetFileUri)
    }

    public var hasMeaningfulDescription: Bool {
        !Self.isPlaceholderDescription(description)
    }

    public var fileName: String {
        guard hasResolvedFilePath else { return "" }
        return URL(string: targetFileUri)?.lastPathComponent ?? (targetFileUri as NSString).lastPathComponent
    }
}

public struct ViewFilePayload: Codable, Sendable, Equatable {
    public var fileUri: String
    public var startLine: Int
    public var endLine: Int
    public var totalLines: Int
    public var fileContent: String?

    public init(
        fileUri: String,
        startLine: Int = 1,
        endLine: Int = 120,
        totalLines: Int = 240,
        fileContent: String? = nil
    ) {
        self.fileUri = fileUri
        self.startLine = startLine
        self.endLine = endLine
        self.totalLines = totalLines
        self.fileContent = fileContent
    }

    public var fileName: String {
        URL(string: fileUri)?.lastPathComponent ?? (fileUri as NSString).lastPathComponent
    }
}

public struct SearchPayload: Codable, Sendable, Equatable {
    public var query: String
    public var scopeDirectory: String
    public var matchCount: Int

    public init(query: String, scopeDirectory: String, matchCount: Int) {
        self.query = query
        self.scopeDirectory = scopeDirectory
        self.matchCount = matchCount
    }
}

public struct ErrorMessagePayload: Codable, Sendable, Equatable {
    public var message: String
    public var detail: String?
    public var errorCode: String?

    public init(
        message: String = "",
        detail: String? = nil,
        errorCode: String? = nil
    ) {
        self.message = message
        self.detail = detail
        self.errorCode = errorCode
    }
}

/// Structured, compact UI presentation derived from a `CascadeStep` error payload.
///
/// Splits legacy ` · `-concatenated protobuf dumps and verbose multi-line diagnostic blocks
/// (`Sherlog:`, `TraceID:`, `Headers:`, HTTP/gRPC stack traces) into a concise 1–2 line summary
/// plus an expandable full diagnostic body, keeping collapsed mobile error cards compact like Desktop.
public struct ErrorMessagePresentation: Sendable, Equatable {
    public let headline: String?
    public let shortReason: String?
    public let detail: String?
    public let errorCode: String?
    public let errorId: String?

    public init(
        headline: String? = nil,
        shortReason: String? = nil,
        detail: String? = nil,
        errorCode: String? = nil,
        errorId: String? = nil
    ) {
        self.headline = headline
        self.shortReason = shortReason
        self.detail = detail
        self.errorCode = errorCode
        self.errorId = errorId
    }

    public var hasExpandableContent: Bool {
        if let detail, !detail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        if let errorId, !errorId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        if let shortReason, !shortReason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        return (headline?.count ?? 0) > 88
    }
}

public struct StepMediaAttachment: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var label: String
    public var mimeType: String
    public var inlineBase64Data: String?
    public var thumbnailBase64Data: String?
    public var uri: String?

    public init(
        id: String,
        label: String,
        mimeType: String = "image/jpeg",
        inlineBase64Data: String? = nil,
        thumbnailBase64Data: String? = nil,
        uri: String? = nil
    ) {
        self.id = id
        self.label = label
        self.mimeType = mimeType
        self.inlineBase64Data = inlineBase64Data
        self.thumbnailBase64Data = thumbnailBase64Data
        self.uri = uri
    }

    public var isImage: Bool {
        mimeType.lowercased().hasPrefix("image/")
            || Self.hasImageExtension(label)
            || Self.hasImageExtension(uri)
    }

    public var hasInlineVisualData: Bool {
        !(inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            || !(thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    public var hasFetchableRemoteURI: Bool {
        guard let raw = uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return false
        }
        let lower = raw.lowercased()
        return lower.hasPrefix("http://")
            || lower.hasPrefix("https://")
            || lower.hasPrefix("file://")
            || raw.hasPrefix("/")
    }

    public func compactedForDiskCache(maxInlineCharsWhenRemoteURI: Int = 128_000) -> StepMediaAttachment {
        if hasFetchableRemoteURI,
           !(thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           (inlineBase64Data?.count ?? 0) > maxInlineCharsWhenRemoteURI {
            var copy = self
            copy.inlineBase64Data = nil
            return copy
        }
        return self
    }

    private static let imageExtensions: Set<String> = [
        "png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "svg",
    ]

    public static func hasImageExtension(_ pathOrName: String?) -> Bool {
        guard let raw = pathOrName?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return false
        }
        let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
        let withoutFragment = clean.split(separator: "#", maxSplits: 1).first.map(String.init) ?? clean
        let ext = (withoutFragment as NSString).pathExtension.lowercased()
        return !ext.isEmpty && imageExtensions.contains(ext)
    }

    public static func inferMimeTypeFromPath(_ pathOrName: String?) -> String? {
        guard let raw = pathOrName?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
        let withoutFragment = clean.split(separator: "#", maxSplits: 1).first.map(String.init) ?? clean
        let ext = (withoutFragment as NSString).pathExtension.lowercased()
        switch ext {
        case "png": return "image/png"
        case "jpg", "jpeg": return "image/jpeg"
        case "webp": return "image/webp"
        case "gif": return "image/gif"
        case "heic": return "image/heic"
        case "heif": return "image/heif"
        case "bmp": return "image/bmp"
        case "svg": return "image/svg+xml"
        case "pdf": return "application/pdf"
        case "mp4", "mov", "webm", "mkv": return "video/mp4"
        case "m4a", "mp3", "wav", "aac": return "audio/m4a"
        default: return nil
        }
    }

    private static func isGenericAutoLabel(_ label: String) -> Bool {
        let lower = label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.isEmpty
            || lower.hasPrefix("image-")
            || lower.hasPrefix("media-")
            || lower.hasPrefix("media_")
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip, index: Int = 0) -> StepMediaAttachment? {
        let isImageChip = chip.kind == .imageScreenshot
            || (chip.mimeType?.lowercased().hasPrefix("image/") == true)
            || hasImageExtension(chip.label)
        let b64 = chip.inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines)
        if !isImageChip && (b64?.isEmpty ?? true) {
            return nil
        }
        let mime: String = {
            if let explicit = chip.mimeType?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            if let inferred = inferMimeTypeFromPath(chip.label) {
                return inferred
            }
            switch chip.kind {
            case .imageScreenshot: return "image/jpeg"
            case .pdfDocument: return "application/pdf"
            case .audioRecording: return "audio/m4a"
            case .videoClip: return "video/mp4"
            default: return "application/octet-stream"
            }
        }()
        let lowerUri = chip.targetUri.lowercased()
        let safeUri: String? = (lowerUri.hasPrefix("http://")
            || lowerUri.hasPrefix("https://")
            || lowerUri.hasPrefix("file://")
            || lowerUri.hasPrefix("data:")) ? chip.targetUri : nil
        return StepMediaAttachment(
            id: chip.id.isEmpty ? "media-\(index)-\(chip.label)" : chip.id,
            label: chip.label.isEmpty ? "image-\(index + 1)" : chip.label,
            mimeType: mime,
            inlineBase64Data: (b64?.isEmpty == false) ? b64 : nil,
            thumbnailBase64Data: nil,
            uri: safeUri
        )
    }

    public static func mergeAttachmentLists(
        remote: [StepMediaAttachment],
        local: [StepMediaAttachment]
    ) -> [StepMediaAttachment] {
        guard !local.isEmpty else { return remote }
        guard !remote.isEmpty else { return local }
        var consumedLocalIndices = Set<Int>()
        var merged: [StepMediaAttachment] = remote.enumerated().map { idx, item in
            let matchedLocalIdx: Int? = local.indices.first(where: { li in
                !consumedLocalIndices.contains(li)
                    && local[li].label.caseInsensitiveCompare(item.label) == .orderedSame
                    && (local[li].hasInlineVisualData || !item.hasInlineVisualData)
            }) ?? local.indices.first(where: { li in
                guard !consumedLocalIndices.contains(li),
                      let rUri = item.uri, !rUri.isEmpty,
                      let lUri = local[li].uri, !lUri.isEmpty else { return false }
                return lUri.caseInsensitiveCompare(rUri) == .orderedSame
            }) ?? ((idx < local.count && !consumedLocalIndices.contains(idx)) ? idx : nil)

            guard let matchedLocalIdx else { return item }
            consumedLocalIndices.insert(matchedLocalIdx)
            let localItem = local[matchedLocalIdx]
            let preferredLabel: String
            if isGenericAutoLabel(item.label) && !isGenericAutoLabel(localItem.label) {
                preferredLabel = localItem.label
            } else {
                preferredLabel = item.label.isEmpty ? localItem.label : item.label
            }
            return StepMediaAttachment(
                id: item.id,
                label: preferredLabel,
                mimeType: item.mimeType.isEmpty ? localItem.mimeType : item.mimeType,
                inlineBase64Data: item.inlineBase64Data ?? localItem.inlineBase64Data,
                thumbnailBase64Data: item.thumbnailBase64Data ?? localItem.thumbnailBase64Data,
                uri: item.uri ?? localItem.uri
            )
        }

        for li in local.indices where !consumedLocalIndices.contains(li) {
            let extra = local[li]
            let alreadyPresent = merged.contains { existing in
                existing.id == extra.id
                    || (existing.label.caseInsensitiveCompare(extra.label) == .orderedSame && existing.uri == extra.uri)
            }
            if !alreadyPresent {
                merged.append(extra)
            }
        }
        return merged
    }

    public static func mergeUserStepAttachments(
        remote: CascadeStep,
        local: CascadeStep
    ) -> CascadeStep {
        let mergedMedia = mergeAttachmentLists(remote: remote.attachedMedia, local: local.attachedMedia)
        var mergedMentions = remote.attachedMentions
        func appendMentionIfMissing(_ candidate: String) {
            let clean = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !clean.isEmpty else { return }
            if !mergedMentions.contains(where: { $0.caseInsensitiveCompare(clean) == .orderedSame }) {
                mergedMentions.append(clean)
            }
        }
        for media in mergedMedia {
            appendMentionIfMissing(media.label)
        }
        if remote.attachedMentions.isEmpty {
            for mention in local.attachedMentions {
                appendMentionIfMissing(mention)
            }
        } else {
            for mention in local.attachedMentions where hasImageExtension(mention) {
                appendMentionIfMissing(mention)
            }
        }
        if mergedMedia == remote.attachedMedia && mergedMentions == remote.attachedMentions {
            return remote
        }
        var copy = remote
        copy.attachedMedia = mergedMedia
        copy.attachedMentions = mergedMentions
        return copy
    }

    private static func normalizeUserPrompt(_ text: String?) -> String {
        (text ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    private static func isSyntheticAttachmentPrompt(_ normalized: String) -> Bool {
        normalized.hasPrefix("inspect attached context:")
    }

    private static func promptsCompatible(localText: String?, remoteText: String?) -> Bool {
        let localNorm = normalizeUserPrompt(localText)
        let remoteNorm = normalizeUserPrompt(remoteText)
        if localNorm.isEmpty && remoteNorm.isEmpty { return true }
        if remoteNorm.isEmpty && isSyntheticAttachmentPrompt(localNorm) { return true }
        if localNorm.isEmpty || remoteNorm.isEmpty { return false }
        return localNorm == remoteNorm || remoteNorm.contains(localNorm) || localNorm.contains(remoteNorm)
    }

    private static func hasOverlappingAttachmentLabel(local: CascadeStep, remote: CascadeStep) -> Bool {
        var localLabels = Set<String>()
        for m in local.attachedMedia where !m.label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            localLabels.insert(m.label.lowercased())
        }
        for mention in local.attachedMentions where !mention.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            localLabels.insert(mention.lowercased())
        }
        guard !localLabels.isEmpty else { return false }
        return remote.attachedMedia.contains { localLabels.contains($0.label.lowercased()) }
            || remote.attachedMentions.contains { localLabels.contains($0.lowercased()) }
    }

    public static func preserveLocalMediaAcrossSync(
        previous: [CascadeStep],
        incoming: [CascadeStep]
    ) -> [CascadeStep] {
        guard !previous.isEmpty && !incoming.isEmpty else { return incoming }
        let prevUserSteps = previous.filter { $0.type == .userInput }
        let prevRichSteps = prevUserSteps.filter { step in
            !step.attachedMedia.isEmpty || step.attachedMentions.contains { hasImageExtension($0) }
        }
        guard !prevRichSteps.isEmpty else { return incoming }

        let incomingUserSteps = incoming.filter { $0.type == .userInput }
        guard !incomingUserSteps.isEmpty else { return incoming }

        let prevRichByIndex = Dictionary(uniqueKeysWithValues: prevRichSteps.map { ($0.stepIndex, $0) })
        var consumedLocalIndices = Set<Int>()
        var matchedByRemoteIndex: [Int: CascadeStep] = [:]

        // Pass 1: Exact stepIndex match when prompt is compatible or attachment labels overlap.
        for remote in incomingUserSteps {
            guard let local = prevRichByIndex[remote.stepIndex],
                  !consumedLocalIndices.contains(local.stepIndex) else { continue }
            if promptsCompatible(localText: local.userInput, remoteText: remote.userInput)
                || hasOverlappingAttachmentLabel(local: local, remote: remote) {
                consumedLocalIndices.insert(local.stepIndex)
                matchedByRemoteIndex[remote.stepIndex] = local
            }
        }

        // Pass 2: USER_INPUT turn ordinal match (survives server inserting CHECKPOINT / housekeeping steps).
        if consumedLocalIndices.count < prevRichSteps.count {
            for (ordinal, remote) in incomingUserSteps.enumerated() {
                if matchedByRemoteIndex[remote.stepIndex] != nil { continue }
                guard ordinal < prevUserSteps.count else { continue }
                let local = prevUserSteps[ordinal]
                guard prevRichByIndex[local.stepIndex] != nil,
                      !consumedLocalIndices.contains(local.stepIndex) else { continue }
                if promptsCompatible(localText: local.userInput, remoteText: remote.userInput)
                    || hasOverlappingAttachmentLabel(local: local, remote: remote) {
                    consumedLocalIndices.insert(local.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = local
                }
            }
        }

        // Pass 3: Partial-slice fallback via overlapping media label or unique normalized prompt.
        if consumedLocalIndices.count < prevRichSteps.count {
            let remainingRemote = incomingUserSteps.filter { matchedByRemoteIndex[$0.stepIndex] == nil }
            let remainingLocal = prevRichSteps.filter { !consumedLocalIndices.contains($0.stepIndex) }
            var remotePromptCounts: [String: Int] = [:]
            for r in remainingRemote {
                let norm = normalizeUserPrompt(r.userInput)
                if !norm.isEmpty { remotePromptCounts[norm, default: 0] += 1 }
            }
            var localPromptCounts: [String: Int] = [:]
            for l in remainingLocal {
                let norm = normalizeUserPrompt(l.userInput)
                if !norm.isEmpty { localPromptCounts[norm, default: 0] += 1 }
            }

            for remote in remainingRemote {
                if let byLabel = remainingLocal.first(where: { local in
                    !consumedLocalIndices.contains(local.stepIndex)
                        && hasOverlappingAttachmentLabel(local: local, remote: remote)
                }) {
                    consumedLocalIndices.insert(byLabel.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = byLabel
                    continue
                }
                let remoteNorm = normalizeUserPrompt(remote.userInput)
                if !remoteNorm.isEmpty,
                   remotePromptCounts[remoteNorm] == 1,
                   localPromptCounts[remoteNorm] == 1,
                   let byUniquePrompt = remainingLocal.first(where: { local in
                       !consumedLocalIndices.contains(local.stepIndex)
                           && normalizeUserPrompt(local.userInput) == remoteNorm
                   }) {
                    consumedLocalIndices.insert(byUniquePrompt.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = byUniquePrompt
                }
            }
        }

        guard !matchedByRemoteIndex.isEmpty else { return incoming }
        return incoming.map { step in
            guard let matchedLocal = matchedByRemoteIndex[step.stepIndex] else { return step }
            return mergeUserStepAttachments(remote: step, local: matchedLocal)
        }
    }
}

/// Represents a single step in a Cascade trajectory (`gemini_coder.Step`).
public struct CascadeStep: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(cascadeId)-\(stepIndex)" }
    public var cascadeId: String
    public var stepIndex: Int
    public var type: CortexStepType
    public var status: CortexStepStatus
    public var createdAt: Date
    public var userInput: String?
    public var attachedMentions: [String]
    public var attachedMedia: [StepMediaAttachment]
    public var isQueuedInOutbox: Bool
    public var deliveryStrategy: MessageDeliveryStrategy
    public var plannerResponse: PlannerResponsePayload?
    public var taskBoundary: TaskBoundaryPayload?
    public var runCommand: RunCommandPayload?
    public var codeAction: CodeActionPayload?
    public var viewFile: ViewFilePayload?
    public var search: SearchPayload?
    public var errorMessage: ErrorMessagePayload?
    public var requestedInteraction: RequestedInteraction?
    public var recordedExecutionMode: CascadeExecutionMode?
    public var recordedModelId: String?
    public var subagent: SubagentPayload?
    public var dynamicWorkflow: DynamicWorkflowPayload?
    public var swarmBoard: SwarmBoardPayload?
    public var mcpToolCall: McpToolCallPayload?
    public var voiceSummary: VoiceCallTranscriptSummary?
    /// Raw upstream step type name/number preserved when a newer Desktop host emits an unrecognized `CortexStepType`.
    public var rawTypeName: String?
    /// Human-readable summary heuristically extracted from an unrecognized future step payload.
    public var fallbackSummary: String?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.trajectoryId` when present on upstream steps.
    public var sourceTrajectoryId: String?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.stepIndex` when present on upstream steps.
    public var sourceStepIndex: Int?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.cascadeId` (or child subagent conversation ID).
    public var sourceCascadeId: String?
    /// Human-readable role label when this waiting step originated from a child subagent.
    public var subagentRole: String?
    /// Subagent type name (e.g. `"browser"`, `"research"`, `"self"`) when originated from a child subagent.
    public var subagentTypeName: String?
    /// Live focus phrase parsed from Antigravity `update_focus`.
    public var focusUpdate: String?
    /// Live TODO checklist snapshot parsed from Antigravity `update_steps`.
    public var stepPlan: StepPlanPayload?

    public init(
        cascadeId: String,
        stepIndex: Int,
        type: CortexStepType,
        status: CortexStepStatus,
        createdAt: Date = Date(),
        userInput: String? = nil,
        attachedMentions: [String] = [],
        attachedMedia: [StepMediaAttachment] = [],
        isQueuedInOutbox: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        plannerResponse: PlannerResponsePayload? = nil,
        taskBoundary: TaskBoundaryPayload? = nil,
        runCommand: RunCommandPayload? = nil,
        codeAction: CodeActionPayload? = nil,
        viewFile: ViewFilePayload? = nil,
        search: SearchPayload? = nil,
        errorMessage: ErrorMessagePayload? = nil,
        requestedInteraction: RequestedInteraction? = nil,
        recordedExecutionMode: CascadeExecutionMode? = nil,
        recordedModelId: String? = nil,
        subagent: SubagentPayload? = nil,
        dynamicWorkflow: DynamicWorkflowPayload? = nil,
        swarmBoard: SwarmBoardPayload? = nil,
        mcpToolCall: McpToolCallPayload? = nil,
        voiceSummary: VoiceCallTranscriptSummary? = nil,
        rawTypeName: String? = nil,
        fallbackSummary: String? = nil,
        sourceTrajectoryId: String? = nil,
        sourceStepIndex: Int? = nil,
        sourceCascadeId: String? = nil,
        subagentRole: String? = nil,
        subagentTypeName: String? = nil,
        focusUpdate: String? = nil,
        stepPlan: StepPlanPayload? = nil
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.type = type
        self.status = status
        self.createdAt = createdAt
        self.userInput = userInput
        self.attachedMentions = attachedMentions
        self.attachedMedia = attachedMedia
        self.isQueuedInOutbox = isQueuedInOutbox
        self.deliveryStrategy = deliveryStrategy
        self.plannerResponse = plannerResponse
        self.taskBoundary = taskBoundary
        self.runCommand = runCommand
        self.codeAction = codeAction
        self.viewFile = viewFile
        self.search = search
        self.errorMessage = errorMessage
        self.requestedInteraction = requestedInteraction
        self.recordedExecutionMode = recordedExecutionMode
        self.recordedModelId = recordedModelId
        self.subagent = subagent
        self.dynamicWorkflow = dynamicWorkflow
        self.swarmBoard = swarmBoard
        self.mcpToolCall = mcpToolCall
        self.voiceSummary = voiceSummary
        self.rawTypeName = rawTypeName
        self.fallbackSummary = fallbackSummary
        self.sourceTrajectoryId = sourceTrajectoryId
        self.sourceStepIndex = sourceStepIndex
        self.sourceCascadeId = sourceCascadeId
        self.subagentRole = subagentRole
        self.subagentTypeName = subagentTypeName
        self.focusUpdate = focusUpdate
        self.stepPlan = stepPlan
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId, stepIndex, type, status, createdAt, userInput, attachedMentions, attachedMedia, isQueuedInOutbox, deliveryStrategy
        case plannerResponse, taskBoundary, runCommand, codeAction, viewFile, search, errorMessage, requestedInteraction
        case recordedExecutionMode, recordedModelId, subagent, dynamicWorkflow, swarmBoard, mcpToolCall
        case voiceSummary, rawTypeName, fallbackSummary, sourceTrajectoryId, sourceStepIndex
        case sourceCascadeId, subagentRole, subagentTypeName
        case focusUpdate, stepPlan
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.stepIndex = try c.decode(Int.self, forKey: .stepIndex)
        self.type = (try? c.decode(CortexStepType.self, forKey: .type)) ?? .unspecified
        self.status = (try? c.decode(CortexStepStatus.self, forKey: .status)) ?? .unspecified
        self.createdAt = try c.decodeIfPresent(Date.self, forKey: .createdAt) ?? Date()
        self.userInput = try c.decodeIfPresent(String.self, forKey: .userInput)
        self.attachedMentions = try c.decodeIfPresent([String].self, forKey: .attachedMentions) ?? []
        self.attachedMedia = try c.decodeIfPresent([StepMediaAttachment].self, forKey: .attachedMedia) ?? []
        self.isQueuedInOutbox = try c.decodeIfPresent(Bool.self, forKey: .isQueuedInOutbox) ?? false
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.plannerResponse = try c.decodeIfPresent(PlannerResponsePayload.self, forKey: .plannerResponse)
        self.taskBoundary = try c.decodeIfPresent(TaskBoundaryPayload.self, forKey: .taskBoundary)
        self.runCommand = try c.decodeIfPresent(RunCommandPayload.self, forKey: .runCommand)
        self.codeAction = try c.decodeIfPresent(CodeActionPayload.self, forKey: .codeAction)
        self.viewFile = try c.decodeIfPresent(ViewFilePayload.self, forKey: .viewFile)
        self.search = try c.decodeIfPresent(SearchPayload.self, forKey: .search)
        self.errorMessage = try c.decodeIfPresent(ErrorMessagePayload.self, forKey: .errorMessage)
        self.requestedInteraction = try c.decodeIfPresent(RequestedInteraction.self, forKey: .requestedInteraction)
        self.recordedExecutionMode = try c.decodeIfPresent(CascadeExecutionMode.self, forKey: .recordedExecutionMode)
        self.recordedModelId = try c.decodeIfPresent(String.self, forKey: .recordedModelId)
        self.subagent = try c.decodeIfPresent(SubagentPayload.self, forKey: .subagent)
        self.dynamicWorkflow = try c.decodeIfPresent(DynamicWorkflowPayload.self, forKey: .dynamicWorkflow)
        self.swarmBoard = try c.decodeIfPresent(SwarmBoardPayload.self, forKey: .swarmBoard)
        self.mcpToolCall = try c.decodeIfPresent(McpToolCallPayload.self, forKey: .mcpToolCall)
        self.voiceSummary = try c.decodeIfPresent(VoiceCallTranscriptSummary.self, forKey: .voiceSummary)
        self.rawTypeName = try c.decodeIfPresent(String.self, forKey: .rawTypeName)
        self.fallbackSummary = try c.decodeIfPresent(String.self, forKey: .fallbackSummary)
        self.sourceTrajectoryId = try c.decodeIfPresent(String.self, forKey: .sourceTrajectoryId)
        self.sourceStepIndex = try c.decodeIfPresent(Int.self, forKey: .sourceStepIndex)
        self.sourceCascadeId = try c.decodeIfPresent(String.self, forKey: .sourceCascadeId)
        self.subagentRole = try c.decodeIfPresent(String.self, forKey: .subagentRole)
        self.subagentTypeName = try c.decodeIfPresent(String.self, forKey: .subagentTypeName)
        self.focusUpdate = try c.decodeIfPresent(String.self, forKey: .focusUpdate)
        self.stepPlan = try c.decodeIfPresent(StepPlanPayload.self, forKey: .stepPlan)
    }

    /// True when this step is paused waiting for explicit user approval, review, or structured input.
    public var isWaitingForUser: Bool {
        status == .waiting || status == .blocked
    }

    /// Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step has already been superseded
    /// by a subsequent server-confirmed conversational or terminal step (e.g. an `askQuestion` gate
    /// that timed out or advanced on the server and was followed by a newer `plannerResponse` or
    /// confirmed `userInput`).
    ///
    /// Locally queued outbox items, mid-turn steered messages (`.nextInvocation`), and unconfirmed
    /// optimistic turns in `ignoringStepIndices` never supersede an active server waiting gate.
    public static func isSupersededWaitingStep(
        _ step: CascadeStep,
        in steps: [CascadeStep],
        ignoringStepIndices: Set<Int> = []
    ) -> Bool {
        guard step.isWaitingForUser, !step.isSubagentWaitingStep else { return false }
        return steps.contains { later in
            later.stepIndex > step.stepIndex
                && !later.isQueuedInOutbox
                && !ignoringStepIndices.contains(later.stepIndex)
                && !(later.type == .userInput && later.deliveryStrategy.isSteer)
                && (later.type == .userInput
                    || later.type == .plannerResponse
                    || later.type == .notifyUser
                    || later.type == .errorMessage)
        }
    }

    /// Returns main-trajectory steps that are genuinely still waiting for user input, excluding
    /// stale waiting steps already superseded by later turns or responses.
    public static func activeMainWaitingSteps(
        in steps: [CascadeStep],
        ignoringStepIndices: Set<Int> = []
    ) -> [CascadeStep] {
        steps.filter { $0.isWaitingForUser && !isSupersededWaitingStep($0, in: steps, ignoringStepIndices: ignoringStepIndices) }
    }

    public var effectiveApprovalTargetCascadeId: String {
        if let s = sourceCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
            return s
        }
        return cascadeId
    }

    public var waitingInteractionKey: String {
        let tid = sourceTrajectoryId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return "\(effectiveApprovalTargetCascadeId)|\(tid)|\(sourceStepIndex ?? stepIndex)"
    }

    public var isSubagentWaitingStep: Bool {
        let hasRole = !(subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let hasType = !(subagentTypeName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let hasForeignCascade = {
            guard let s = sourceCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty else { return false }
            return s != cascadeId
        }()
        return hasRole || hasType || hasForeignCascade
    }

    /// Authoritative `requestedInteraction` if provided by the server, or a deterministic fallback
    /// synthesized from the step type & payload when `isWaitingForUser` is true so approval UI
    /// and `HandleCascadeUserInteraction` dispatch can never be missing on a waiting step.
    public var effectiveRequestedInteraction: RequestedInteraction? {
        if let requestedInteraction {
            return requestedInteraction
        }
        guard isWaitingForUser else {
            return nil
        }
        if let cmd = runCommand {
            let proposed = (cmd.proposedCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
                ? (cmd.proposedCommandLine ?? cmd.commandLine)
                : cmd.commandLine
            return RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: proposed,
                    cwd: cmd.cwd.isEmpty ? "~" : cmd.cwd
                )
            )
        }
        if type == .runCommand {
            return RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "",
                    cwd: "~"
                )
            )
        }
        if type == .sendCommandInput {
            return RequestedInteraction(
                kind: .sendCommandInput,
                rawMemberKey: "sendCommandInput",
                rawSummary: plannerResponse?.response
            )
        }
        if let mcp = mcpToolCall {
            return RequestedInteraction(
                kind: .mcp,
                mcpServerName: mcp.serverName,
                mcpToolName: mcp.toolName,
                pluginName: mcp.pluginName,
                rawMemberKey: "mcp",
                rawSummary: mcp.argumentsPreview
            )
        }
        if type == .mcpToolCall {
            return RequestedInteraction(kind: .mcp, rawMemberKey: "mcp")
        }
        if let wf = dynamicWorkflow {
            return RequestedInteraction(
                kind: .workflowScript,
                workflowScript: WorkflowScriptInteractionSpec(
                    title: wf.description,
                    pythonScript: wf.pythonScript,
                    phaseNames: wf.phases.map(\.name)
                ),
                rawMemberKey: "workflowScript"
            )
        }
        if let vf = viewFile {
            return RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: vf.fileUri,
                    isDirectory: type == .listDirectory
                ),
                rawMemberKey: "filePermission",
                rawSummary: vf.fileUri
            )
        }
        if let ca = codeAction {
            return RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: ca.targetFileUri,
                    isDirectory: false
                ),
                rawMemberKey: "filePermission",
                rawSummary: ca.targetFileUri
            )
        }
        if let sc = search {
            return RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(
                    action: "search",
                    target: sc.scopeDirectory,
                    reason: sc.query
                ),
                rawMemberKey: "permission",
                rawSummary: "\(sc.query) in \(sc.scopeDirectory)"
            )
        }
        if let sub = subagent {
            let summary = sub.waitingApprovalTitle ?? "\(sub.role): \(sub.summary)"
            return RequestedInteraction(
                kind: .approvalInteraction,
                rawSummary: summary
            )
        }
        let prose = plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines)
        let summary = (prose?.isEmpty == false) ? prose : fallbackSummary
        return RequestedInteraction(
            kind: .approvalInteraction,
            rawSummary: summary
        )
    }

    /// `true` when this step represents a standard upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` step
    /// (including legacy offline-cached steps decoded before explicit `errorMessage` support).
    public var isErrorMessageStep: Bool {
        type == .errorMessage
            || errorMessage != nil
            || (type == .unspecified && (rawTypeName ?? "").uppercased().contains("ERROR_MESSAGE"))
    }

    /// `true` when this step represents an Antigravity 2.0 unified `CORTEX_STEP_TYPE_GENERIC` tool call
    /// (including legacy offline-cached steps decoded before explicit `.generic` support).
    public var isGenericToolStep: Bool {
        type == .generic
            || (type == .unspecified && Self.isGenericRawTypeName(rawTypeName))
    }

    /// `true` when this step is an internal Desktop housekeeping / LLM system notice step
    /// (`CHECKPOINT`, `EPHEMERAL_MESSAGE`, `CORTEX_STEP_TYPE_SYSTEM_MESSAGE`, etc.) that Desktop
    /// hides from the user-facing transcript.
    public var isInternalHousekeepingStep: Bool {
        if isWaitingForUser || requestedInteraction != nil || isErrorMessageStep {
            return false
        }
        switch type {
        case .checkpoint, .ephemeralMessage, .conversationHistory, .codeAcknowledgement, .knowledgeArtifacts:
            return true
        case .unspecified, .generic:
            if Self.isInternalHousekeepingRawTypeName(rawTypeName) { return true }
            if Self.isInternalSystemMessageEnvelope(fallbackSummary) { return true }
            if Self.isInternalUiControlToolSummary(fallbackSummary) { return true }
            return false
        default:
            return false
        }
    }

    /// `true` when this step represents a newer Desktop `CortexStepType` unknown to this app build
    /// that carries user-visible metadata (`rawTypeName` or `fallbackSummary`).
    public var isUnrecognizedForwardStep: Bool {
        guard type == .unspecified, !isErrorMessageStep, !isInternalHousekeepingStep, !isGenericToolStep else { return false }
        let hasProse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if hasProse { return false }
        let hasRawType = !(rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasSummary = !(fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasRawType || hasSummary
    }

    /// Clean, human-readable one-line tool summary for `GENERIC` and unrecognized non-waiting
    /// tool steps rendered inside the collapsed `Working` / `Worked for` evidence group.
    /// Strips timestamp boilerplate and self-heals legacy cached raw parameter-key dumps
    /// (e.g. `WaitMsBeforeAsync · 10000 · toolSummary`).
    public var displayToolSummary: String? {
        Self.sanitizeToolFallbackSummary(fallbackSummary)
    }

    /// Returns true if this step carries user-visible chat, tool evidence, task progress, or approval UI.
    /// Filters out internal Desktop housekeeping steps (`CHECKPOINT`, `EPHEMERAL_MESSAGE`, `SYSTEM_MESSAGE`,
    /// `update_focus`, `update_steps`, empty tool-call wrappers) while collapsing non-waiting forward/generic
    /// tool steps into the compact `Working` / `Worked for` evidence row.
    public var hasRenderableChatContent: Bool {
        if isWaitingForUser || requestedInteraction != nil || isErrorMessageStep {
            return true
        }
        if isInternalHousekeepingStep {
            return false
        }
        if voiceSummary != nil || subagent != nil || dynamicWorkflow != nil || swarmBoard != nil || mcpToolCall != nil {
            return true
        }
        if isGenericToolStep {
            let hasSummary = !(displayToolSummary ?? "").isEmpty
            return hasSummary
                || search != nil
                || runCommand != nil
                || viewFile != nil
                || codeAction != nil
                || status == .inProgress
                || status == .pending
        }
        switch type {
        case .userInput:
            let hasText = !(userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasText || !attachedMentions.isEmpty || !attachedMedia.isEmpty
        case .plannerResponse, .notifyUser:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            let hasThinking = !(plannerResponse?.thinking ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasResponse || hasThinking || status == .inProgress || status == .pending
        case .errorMessage:
            return true
        case .taskBoundary:
            return taskBoundary != nil
        case .runCommand:
            return runCommand != nil
        case .codeAction:
            return codeAction != nil
        case .viewFile, .viewContentChunk:
            return viewFile != nil
        case .search, .listDirectory:
            return search != nil || viewFile != nil
        case .subagentInvocation:
            return subagent != nil
        case .dynamicWorkflow:
            return dynamicWorkflow != nil
        case .swarmBoard:
            return swarmBoard != nil
        case .mcpToolCall:
            return mcpToolCall != nil
        case .generateImage, .readUrlContent, .browserSubagent:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            let hasRefs = !(plannerResponse?.referencedFiles.isEmpty ?? true)
            return hasResponse || hasRefs || viewFile != nil || search != nil || status == .inProgress
        case .unspecified:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            if hasResponse { return true }
            guard isUnrecognizedForwardStep else { return false }
            let hasSummary = !(displayToolSummary ?? "").isEmpty
            return hasSummary || status == .inProgress || status == .pending
        default:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasResponse
        }
    }

    public func resolveErrorPresentation() -> ErrorMessagePresentation {
        let primaryCandidates: [String?] = [errorMessage?.message, fallbackSummary, plannerResponse?.response]
        var rawPrimary: String? = nil
        for candidate in primaryCandidates {
            guard var cleaned = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !cleaned.isEmpty else {
                continue
            }
            if cleaned.hasPrefix("⚠️") {
                cleaned = String(cleaned.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if !cleaned.isEmpty {
                rawPrimary = cleaned
                break
            }
        }
        let rawDetail: String? = {
            guard let trimmed = errorMessage?.detail?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
                return nil
            }
            return trimmed
        }()
        let explicitCode: String? = {
            guard let raw = errorMessage?.errorCode?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
                return nil
            }
            let upper = raw.uppercased()
            guard raw != "0", upper != "OK", upper != "ERROR", upper != "UNKNOWN", !upper.hasSuffix("_UNSPECIFIED") else {
                return nil
            }
            return raw
        }()

        var headline: String? = rawPrimary
        var detailSections: [String] = []

        if let current = headline {
            let dotSegments = current
                .components(separatedBy: " · ")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
            let shouldSplitDotDump = dotSegments.count >= 2 && (
                dotSegments.count >= 3
                    || dotSegments.dropFirst().contains(where: { Self.isDiagnosticErrorChunk($0) })
            )
            if shouldSplitDotDump {
                headline = dotSegments.first
                detailSections.append(contentsOf: dotSegments.dropFirst())
            }

            if let updated = headline, updated.contains("\n") {
                let normalized = updated.replacingOccurrences(of: "\r\n", with: "\n")
                let lines = normalized.components(separatedBy: "\n")
                var diagnosticStartIdx: Int? = nil
                if lines.count > 1 {
                    for idx in 1..<lines.count {
                        let trimmedLine = lines[idx].trimmingCharacters(in: .whitespacesAndNewlines)
                        if !trimmedLine.isEmpty && Self.isDiagnosticBoundaryLine(trimmedLine) {
                            diagnosticStartIdx = idx
                            break
                        }
                    }
                }
                if let splitIdx = diagnosticStartIdx {
                    let headPart = lines[0..<splitIdx].joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                    let tailPart = lines[splitIdx...].joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                    if !headPart.isEmpty && !tailPart.isEmpty {
                        headline = headPart
                        detailSections.insert(tailPart, at: 0)
                    }
                } else {
                    let nonEmptyLines = lines
                        .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty }
                    if nonEmptyLines.count >= 3 || (nonEmptyLines.count >= 2 && updated.count > 160) {
                        headline = nonEmptyLines.first
                        let rest = lines
                            .drop(while: { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })
                            .dropFirst()
                            .joined(separator: "\n")
                            .trimmingCharacters(in: .whitespacesAndNewlines)
                        if !rest.isEmpty {
                            detailSections.insert(rest, at: 0)
                        }
                    }
                }
            }
        }

        if let rawDetail, rawDetail != headline {
            let alreadyPresent = detailSections.contains { $0 == rawDetail || $0.contains(rawDetail) }
            if !alreadyPresent {
                detailSections.append(rawDetail)
            }
        }

        var seenDetails: Set<String> = []
        let dedupedDetails = detailSections
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && $0 != headline && seenDetails.insert($0).inserted }
        let mergedDetail: String? = dedupedDetails.isEmpty ? nil : dedupedDetails.joined(separator: "\n\n")

        let resolvedCode = explicitCode
            ?? Self.extractConciseStatusCode(from: headline)
            ?? Self.extractConciseStatusCode(from: mergedDetail)

        var shortReason: String? = nil
        if let headline, Self.isGenericErrorHeadline(headline), let mergedDetail {
            let candidateLine = mergedDetail
                .replacingOccurrences(of: "\r\n", with: "\n")
                .components(separatedBy: "\n")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first(where: { !$0.isEmpty && !Self.isPureNoiseDiagnosticLine($0) })
            if let candidateLine,
               let cleaned = Self.cleanHumanReadableErrorReason(candidateLine),
               cleaned.caseInsensitiveCompare(headline) != .orderedSame {
                shortReason = cleaned
            }
        }

        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let errorId = trimmedCid.isEmpty ? nil : "\(trimmedCid)-\(stepIndex)"

        return ErrorMessagePresentation(
            headline: headline,
            shortReason: shortReason,
            detail: mergedDetail,
            errorCode: resolvedCode,
            errorId: errorId
        )
    }

    public func formatErrorDebugInfo() -> String {
        let presentation = resolveErrorPresentation()
        var lines: [String] = []
        if !cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append("Trajectory ID: \(cascadeId)")
            lines.append("Error ID: \(cascadeId)-\(stepIndex)")
        }
        if let code = presentation.errorCode {
            lines.append("Error Code: \(code)")
        }
        if let primary = presentation.headline {
            lines.append("Message: \(primary)")
        }
        if let detail = presentation.detail, detail != presentation.headline {
            lines.append("")
            lines.append(detail)
        }
        return lines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func firstRegexCapture(
        pattern: String,
        in text: String,
        caseInsensitive: Bool = false
    ) -> String? {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return nil }
        let nsText = text as NSString
        let range = NSRange(location: 0, length: nsText.length)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges > 1 else {
            return nil
        }
        let captureRange = match.range(at: 1)
        guard captureRange.location != NSNotFound else { return nil }
        return nsText.substring(with: captureRange)
    }

    private static func regexMatches(
        pattern: String,
        in text: String,
        caseInsensitive: Bool = false
    ) -> Bool {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return false }
        let nsText = text as NSString
        let range = NSRange(location: 0, length: nsText.length)
        return regex.firstMatch(in: text, options: [], range: range) != nil
    }

    private static func isDiagnosticErrorChunk(_ chunk: String) -> Bool {
        let trimmed = chunk.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        if trimmed.contains("\n") { return true }
        return isDiagnosticBoundaryLine(trimmed)
            || regexMatches(pattern: #"^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$"#, in: trimmed)
            || regexMatches(pattern: #"\(\s*code\s+([45]\d{2})\s*\)"#, in: trimmed, caseInsensitive: true)
    }

    private static func isDiagnosticBoundaryLine(_ trimmedLine: String) -> Bool {
        let lower = trimmedLine.lowercased()
        return lower.hasPrefix("sherlog:")
            || lower.hasPrefix("traceid:")
            || lower.hasPrefix("trace id:")
            || lower.hasPrefix("headers:")
            || lower.hasPrefix("rpc error:")
            || lower.hasPrefix("stack trace:")
            || lower.hasPrefix("stacktrace:")
            || lower.hasPrefix("traceback")
            || lower.hasPrefix("caused by:")
            || lower.hasPrefix("request id:")
            || lower.hasPrefix("{")
            || regexMatches(pattern: #"\bHTTP\s+([45]\d{2})\b"#, in: trimmedLine, caseInsensitive: true)
    }

    private static func isPureNoiseDiagnosticLine(_ trimmedLine: String) -> Bool {
        let lower = trimmedLine.lowercased()
        if lower.hasPrefix("sherlog:")
            || lower.hasPrefix("traceid:")
            || lower.hasPrefix("trace id:")
            || lower.hasPrefix("headers:")
            || lower.hasPrefix("stack trace:")
            || lower.hasPrefix("stacktrace:")
            || lower.hasPrefix("traceback")
            || lower.hasPrefix("request id:")
            || lower.hasPrefix("{")
            || lower.hasPrefix("[")
            || regexMatches(pattern: #"^HTTP\s+\d{3}(?:\s+[A-Za-z][A-Za-z\s-]{1,32})?$"#, in: trimmedLine, caseInsensitive: true) {
            return true
        }
        if lower.hasPrefix("rpc error:"),
           !regexMatches(pattern: #"\bdesc\s*=\s*(.+)$"#, in: trimmedLine, caseInsensitive: true) {
            return true
        }
        return false
    }

    private static func isGenericErrorHeadline(_ headline: String) -> Bool {
        let normalized = headline
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: ".!。！"))
            .lowercased()
        return normalized == "agent execution terminated due to error"
            || normalized.hasPrefix("agent execution terminated")
            || normalized == "an error occurred"
            || normalized == "an unknown error occurred"
            || normalized == "unknown error"
            || normalized == "error"
            || normalized == "internal error"
            || normalized == "execution failed"
            || normalized == "request failed"
            || normalized == "turn failed"
    }

    private static func cleanHumanReadableErrorReason(_ line: String) -> String? {
        var cleaned = line.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return nil }
        if cleaned.lowercased().hasPrefix("rpc error:") {
            cleaned = firstRegexCapture(pattern: #"\bdesc\s*=\s*(.+)$"#, in: cleaned, caseInsensitive: true)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        } else {
            if let strippedGrpc = firstRegexCapture(
                pattern: #"^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$"#,
                in: cleaned
            )?.trimmingCharacters(in: .whitespacesAndNewlines), !strippedGrpc.isEmpty {
                cleaned = strippedGrpc
            }
            if let strippedHttp = firstRegexCapture(
                pattern: #"^HTTP\s+\d{3}[^:]*:\s*(.+)$"#,
                in: cleaned,
                caseInsensitive: true
            )?.trimmingCharacters(in: .whitespacesAndNewlines), !strippedHttp.isEmpty {
                cleaned = strippedHttp
            }
        }
        guard !cleaned.isEmpty, !isPureNoiseDiagnosticLine(cleaned) else { return nil }
        return cleaned
    }

    private static func extractConciseStatusCode(from text: String?) -> String? {
        guard let text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        if let httpCode = firstRegexCapture(pattern: #"\bHTTP\s+([45]\d{2})\b"#, in: text, caseInsensitive: true) {
            return "HTTP \(httpCode)"
        }
        if let parenCode = firstRegexCapture(pattern: #"\(\s*code\s+([45]\d{2})\s*\)"#, in: text, caseInsensitive: true) {
            return "HTTP \(parenCode)"
        }
        if let keyCode = firstRegexCapture(pattern: #"\bcode\s*=\s*([45]\d{2})\b"#, in: text, caseInsensitive: true) {
            return "HTTP \(keyCode)"
        }
        return nil
    }

    /// Self-heals legacy disk-cached steps that were mis-decoded before field 133 / binary string
    /// validation hardened `ProtobufStepCodec` — covering both:
    /// 1. Empty synthetic placeholder cards (`mcp · call` / `mcp · tool` with `{}` args and no
    ///    result/plugin, generated when pre-hardening field 133 or empty JSON `mcp` objects fell back to defaults).
    /// 2. Raw UTF-8 wire bytes dumped into `mcpToolCall.toolName` / `serverName` (e.g. `execute_url` / `github.com`).
    public func sanitizingLegacyCorruptedMcpStep() -> CascadeStep {
        guard let mcp = mcpToolCall else { return self }
        if !isWaitingForUser,
           requestedInteraction == nil,
           Self.isSyntheticPlaceholderMcp(mcp) {
            var healed = self
            healed.mcpToolCall = nil
            if healed.type == .mcpToolCall {
                healed.type = .unspecified
            }
            return healed
        }
        let corrupted = Self.hasBinaryWireControlChars(mcp.toolName) || Self.hasBinaryWireControlChars(mcp.serverName)
        guard corrupted else { return self }
        let tokens = Self.extractCleanTokensFromCorruptedWireText(toolName: mcp.toolName, serverName: mcp.serverName)
        var healed = self
        healed.mcpToolCall = nil
        if let browserIdx = tokens.firstIndex(where: { Self.isBrowserActionToken($0) }) {
            let action = tokens[browserIdx]
            let target = tokens.dropFirst(browserIdx + 1).first(where: { !Self.isBrowserActionToken($0) })
            let summary = String([action, target].compactMap { $0 }.joined(separator: " · ").prefix(240))
            healed.type = .browserSubagent
            if healed.plannerResponse == nil {
                healed.plannerResponse = PlannerResponsePayload(response: summary)
            }
            healed.rawTypeName = nil
            healed.fallbackSummary = nil
            return healed
        }
        let fallbackJoined = String(tokens.prefix(3).joined(separator: " · ").prefix(240))
        if healed.type == .mcpToolCall {
            healed.type = .unspecified
        }
        if healed.rawTypeName == nil {
            healed.rawTypeName = "STEP_TYPE_133"
        }
        if healed.fallbackSummary == nil && !fallbackJoined.isEmpty {
            healed.fallbackSummary = fallbackJoined
        }
        return healed
    }

    private static func isSyntheticPlaceholderMcp(_ mcp: McpToolCallPayload) -> Bool {
        let server = mcp.serverName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let tool = mcp.toolName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let args = mcp.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        let result = (mcp.resultPreview ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let plugin = (mcp.pluginName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let placeholderServer = server.isEmpty || server == "mcp"
        let placeholderTool = tool.isEmpty || tool == "call" || tool == "tool"
        let emptyPayload = (args.isEmpty || args == "{}") && result.isEmpty && plugin.isEmpty
        return placeholderServer && placeholderTool && emptyPayload
    }

    private static func hasBinaryWireControlChars(_ text: String) -> Bool {
        for scalar in text.unicodeScalars {
            let v = scalar.value
            if v < 0x20 || v == 0x7F || v == 0xFFFD { return true }
        }
        return false
    }

    private static func isBrowserActionToken(_ token: String) -> Bool {
        let lower = token.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !lower.isEmpty else { return false }
        return lower == "execute_url"
            || lower == "open_browser_url"
            || lower == "browser_action"
            || lower == "execute_browser_javascript"
            || lower == "capture_browser_screenshot"
            || lower == "click_browser_pixel"
            || lower == "open_browser_setup"
            || lower == "confirm_browser_setup"
            || lower == "download_url"
            || lower == "browser_upload"
            || lower == "read_url_content"
            || lower == "fetch_url"
            || lower == "navigate"
            || lower.hasPrefix("browser_")
    }

    private static func extractProtoReadableStrings(_ data: Data, depth: Int = 3) -> [String] {
        guard !data.isEmpty, data.count <= 65_536 else { return [] }
        var offset = 0
        var found: [(Int, String)] = []
        func readVarint() -> UInt64? {
            var result: UInt64 = 0
            var shift: UInt64 = 0
            while offset < data.count {
                let byte = data[data.startIndex + offset]
                offset += 1
                result |= UInt64(byte & 0x7F) << shift
                if (byte & 0x80) == 0 { return result }
                shift += 7
                if shift >= 64 { return nil }
            }
            return nil
        }
        while offset < data.count {
            guard let tag = readVarint() else { return [] }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { return [] }
            switch wireType {
            case 0:
                guard readVarint() != nil else { return [] }
            case 1:
                guard offset + 8 <= data.count else { return [] }
                offset += 8
            case 2:
                guard let lenRaw = readVarint() else { return [] }
                let len = Int(lenRaw)
                guard len >= 0, offset + len <= data.count else { return [] }
                let slice = data.subdata(in: (data.startIndex + offset)..<(data.startIndex + offset + len))
                offset += len
                if (1...32).contains(fieldNumber), !slice.isEmpty {
                    if let str = String(data: slice, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
                       str.count >= 2,
                       !hasBinaryWireControlChars(str) {
                        found.append((fieldNumber, str))
                    } else if depth > 0 {
                        for sub in extractProtoReadableStrings(slice, depth: depth - 1) {
                            found.append((fieldNumber, sub))
                        }
                    }
                }
            case 5:
                guard offset + 4 <= data.count else { return [] }
                offset += 4
            default:
                return []
            }
        }
        var seen: Set<String> = []
        return found.sorted { $0.0 < $1.0 }.map(\.1).filter { seen.insert($0).inserted }
    }

    private static func extractCleanTokensFromCorruptedWireText(toolName: String, serverName: String) -> [String] {
        let protoTokens = extractProtoReadableStrings(Data(toolName.utf8), depth: 3)
        if !protoTokens.isEmpty { return protoTokens }
        var combined = ""
        if !serverName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           serverName.caseInsensitiveCompare("mcp") != .orderedSame {
            combined += serverName + "\n"
        }
        combined += toolName
        var fallback: [String] = []
        var current = ""
        func flush() {
            let trimmed = current.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.count >= 2 { fallback.append(trimmed) }
            current = ""
        }
        for scalar in combined.unicodeScalars {
            let v = scalar.value
            if v < 0x20 || v == 0x7F || v == 0xFFFD {
                flush()
            } else {
                current.unicodeScalars.append(scalar)
            }
        }
        flush()
        var seen: Set<String> = []
        return fallback.filter { seen.insert($0).inserted }
    }

    public static func isGenericRawTypeName(_ rawTypeName: String?) -> Bool {
        let upper = (rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return upper == "CORTEX_STEP_TYPE_GENERIC"
            || upper == "GENERIC"
            || upper == "CORTEX_STEP_TYPE_GENERIC_TOOL"
            || upper == "GENERIC_TOOL"
    }

    public static func isInternalHousekeepingRawTypeName(_ rawTypeName: String?) -> Bool {
        let upper = (rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !upper.isEmpty else { return false }
        return upper.contains("CHECKPOINT")
            || upper.contains("EPHEMERAL_MESSAGE")
            || upper.contains("SYSTEM_MESSAGE")
            || upper.contains("SYSTEM_PROMPT")
            || upper.contains("INTERNAL_MESSAGE")
            || upper.contains("CONVERSATION_HISTORY")
            || upper.contains("CODE_ACKNOWLEDGEMENT")
            || upper.contains("COMMAND_STATUS")
            || upper.contains("KNOWLEDGE_ARTIFACTS")
            || upper.contains("METADATA")
            || upper.contains("UPDATE_FOCUS")
            || upper.contains("UPDATE_STEPS")
    }

    public static func isInternalSystemMessageEnvelope(_ summary: String?) -> Bool {
        let trimmed = (summary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let lower = trimmed.lowercased()
        return lower.hasPrefix("[message]")
            && (lower.contains("sender=system") || lower.contains("priority=message_priority_"))
    }

    /// Canonicalizes a trajectory step list by deduplicating by `stepIndex` (preserving valid
    /// timestamps when a newer update omits `createdAt`) and sorting strictly ascending by `stepIndex`.
    public static func canonicalizeSteps(_ steps: [CascadeStep]) -> [CascadeStep] {
        guard steps.count > 1 else { return steps }
        var alreadyCanonical = true
        for i in 1..<steps.count {
            if steps[i].stepIndex <= steps[i - 1].stepIndex {
                alreadyCanonical = false
                break
            }
        }
        if alreadyCanonical { return steps }
        var byIndex: [Int: CascadeStep] = [:]
        byIndex.reserveCapacity(steps.count)
        for step in steps {
            if var copy = Optional(step),
               copy.createdAt.timeIntervalSince1970 <= 1.0,
               let prev = byIndex[step.stepIndex],
               prev.createdAt.timeIntervalSince1970 > 1.0 {
                copy.createdAt = prev.createdAt
                byIndex[step.stepIndex] = copy
            } else {
                byIndex[step.stepIndex] = step
            }
        }
        return byIndex.values.sorted { $0.stepIndex < $1.stepIndex }
    }

    /// Detects corrupted or mis-indexed cached trajectories (duplicate/non-ascending `stepIndex`
    /// or >5-minute backward timestamp regression across major user/assistant turns) so the sync
    /// layer automatically self-heals with a clean full fetch instead of trusting stale disk cache.
    public static func hasSuspiciousStepOrdering(in steps: [CascadeStep]) -> Bool {
        guard steps.count > 1 else { return false }
        for i in 1..<steps.count {
            if steps[i].stepIndex <= steps[i - 1].stepIndex {
                return true
            }
        }
        var maxSeenTurnTs: TimeInterval = 0
        for step in steps {
            let ts = step.createdAt.timeIntervalSince1970
            guard ts > 1_000_000_000 else { continue }
            let isMajorTurnStep = step.type == .userInput
                || ((step.type == .plannerResponse || step.type == .notifyUser)
                    && !(step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            guard isMajorTurnStep else { continue }
            if maxSeenTurnTs > 0 && ts + 300.0 < maxSeenTurnTs {
                return true
            }
            if ts > maxSeenTurnTs {
                maxSeenTurnTs = ts
            }
        }
        return false
    }

    /// Returns the 0-based array index of the earliest non-outbox step that is still in a
    /// non-terminal state (`.inProgress`, `.pending`, `.waiting`, or `.blocked`), or `nil` if all
    /// steps have settled. Incremental delta sync backtracks to this index so async/background
    /// steps that finish after newer steps are appended never stay stuck at `.inProgress`.
    public static func earliestNonTerminalStepIndex(in steps: [CascadeStep]) -> Int? {
        steps.firstIndex(where: { step in
            !step.isQueuedInOutbox && (
                step.status == .inProgress
                    || step.status == .pending
                    || step.status == .waiting
                    || step.status == .blocked
            )
        })
    }

    /// Returns `true` when `steps` contains at least 2 steps with strictly consecutive server
    /// indices `base, base + 1, ..., base + count - 1` (`base >= 0`), whether starting at step 0
    /// or a server-hydrated tail slice (`base > 0`).
    public static func hasContiguousStepRange(in steps: [CascadeStep]) -> Bool {
        guard steps.count >= 2,
              let firstIdx = steps.first?.stepIndex,
              let lastIdx = steps.last?.stepIndex,
              firstIdx >= 0,
              lastIdx == firstIdx + steps.count - 1 else {
            return false
        }
        for i in 1..<steps.count {
            if steps[i].stepIndex != firstIdx + i {
                return false
            }
        }
        return true
    }

    /// Returns the highest server step count covered by `steps` (`max(count, last.stepIndex + 1)`),
    /// so tail-cached slices (`790..837`) accurately compare against `summary.stepCount` (`838`).
    public static func coveredStepExtent(in steps: [CascadeStep]) -> Int {
        guard let lastIdx = steps.last?.stepIndex else { return 0 }
        return lastIdx >= 0 ? max(steps.count, lastIdx + 1) : steps.count
    }

    /// Returns `true` when `steps` is a healthy server-hydrated contiguous tail slice
    /// (`first.stepIndex > 0`, `count >= 2`, renderable chat content, not an optimistic-only
    /// `USER_INPUT` stub). Used to distinguish on-demand earlier history from incomplete stubs.
    public static func isHydratedTailSlice(in steps: [CascadeStep]) -> Bool {
        guard hasContiguousStepRange(in: steps),
              (steps.first?.stepIndex ?? 0) > 0,
              !steps.allSatisfy({ $0.type == .userInput }) else {
            return false
        }
        return steps.contains(where: \.hasRenderableChatContent)
    }

    /// Returns the genuinely active trailing step in the latest turn, if any.
    /// Buried historical steps that retained `.inProgress`/`.pending` after subsequent tool calls or
    /// completed assistant replies are ignored so stale server step statuses never hijack UI state.
    public static func activeTrailingStep(in steps: [CascadeStep]) -> CascadeStep? {
        guard !steps.isEmpty else { return nil }
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = steps.lastIndex(where: { $0.type == .userInput }) {
                return steps[(lastUserIdx + 1)...]
            }
            return steps[...]
        }()
        let meaningfulTail = turnTail.filter { !$0.isInternalHousekeepingStep }
        guard let lastMeaningful = meaningfulTail.last else { return nil }
        if lastMeaningful.isErrorMessageStep
            || lastMeaningful.status == .error
            || lastMeaningful.status == .cancelled {
            return nil
        }
        if (lastMeaningful.type == .plannerResponse || lastMeaningful.type == .notifyUser),
           lastMeaningful.status == .done,
           !(lastMeaningful.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return nil
        }
        func isStepActive(_ step: CascadeStep) -> Bool {
            step.status == .inProgress || (step.status == .pending && !step.isQueuedInOutbox)
        }
        if isStepActive(lastMeaningful) {
            return lastMeaningful
        }
        let isTrailingEvidence = (lastMeaningful.type.isGroupableEvidenceStep || lastMeaningful.isGenericToolStep)
            && !lastMeaningful.isWaitingForUser
            && lastMeaningful.requestedInteraction == nil
        guard isTrailingEvidence else { return nil }
        for candidate in meaningfulTail.dropLast().reversed() {
            let sameEvidenceBlock = (candidate.type.isGroupableEvidenceStep || candidate.isGenericToolStep)
                && !candidate.isWaitingForUser
                && candidate.requestedInteraction == nil
            if !sameEvidenceBlock { break }
            if isStepActive(candidate) { return candidate }
        }
        return nil
    }

    public static func hasActiveTrailingStep(in steps: [CascadeStep]) -> Bool {
        activeTrailingStep(in: steps) != nil
    }

    public static func hasTrailingActiveStep(in steps: [CascadeStep]) -> Bool {
        hasActiveTrailingStep(in: steps)
    }

    /// Returns `true` when `steps` has an active trailing step that is not obviously stale
    /// compared to `now` (default threshold 120s). Prevents a 90-minute-old zombie step from
    /// flipping an already-settled idle summary back into `Running`.
    public static func hasFreshActiveTrailingStep(
        in steps: [CascadeStep],
        now: Date = Date(),
        maxStaleAgeSeconds: TimeInterval = 120.0
    ) -> Bool {
        guard let active = activeTrailingStep(in: steps) else { return false }
        let ts = active.createdAt.timeIntervalSince1970
        guard ts > 1_000_000_000 else { return true }
        return now.timeIntervalSince(active.createdAt) <= maxStaleAgeSeconds
    }

    /// Detects Antigravity UI-control tools (`update_focus`, `update_steps`) whose raw payloads
    /// drive live status/checklist state in Antigravity Web and must never render as chat cards
    /// or noise rows (including legacy disk-cached steps).
    public static func isInternalUiControlToolSummary(_ summary: String?) -> Bool {
        let trimmed = (summary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let lower = trimmed.lowercased()
        if lower == "update_focus" || lower == "update_steps"
            || lower.hasPrefix("update_focus · ") || lower.hasPrefix("update_steps · ") {
            return true
        }
        if lower.hasPrefix("focus · ") { return true }
        if lower.hasPrefix("steps · [") && (lower.contains("\"status\"") || lower.contains("\"title\"")) {
            return true
        }
        if lower.hasPrefix("[{") && lower.contains("\"status\"") && lower.contains("\"title\"") {
            return true
        }
        return false
    }

    private static let boilerplateToolArgKeys: Set<String> = [
        "waitmsbeforeasync",
        "toolsummary",
        "bypasssandbox",
        "isdaemon",
        "notificationtimeoutseconds",
        "commandline",
        "cwd",
        "startline",
        "endline",
        "byteoffset",
        "overwrite",
        "append",
        "exacttiming",
        "maxiterations",
        "timercondition",
        "durationseconds",
        "path",
        "content",
        "target",
        "replacement",
        "edits",
        "model",
        "workspace",
        "typename",
        "taskid",
        "recipient",
        "conversationids",
        "action"
    ]

    private static let commandArgKeys: Set<String> = [
        "waitmsbeforeasync",
        "commandline",
        "bypasssandbox",
        "isdaemon",
        "notificationtimeoutseconds",
        "toolsummary"
    ]

    private static let fileArgKeys: Set<String> = [
        "path",
        "startline",
        "endline",
        "byteoffset",
        "overwrite",
        "append",
        "target",
        "replacement",
        "edits"
    ]

    public static func sanitizeToolFallbackSummary(_ rawSummary: String?) -> String? {
        let trimmed = (rawSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        var withoutTimestamp = trimmed
        if let range = withoutTimestamp.range(of: " · Created At:") {
            withoutTimestamp = String(withoutTimestamp[..<range.lowerBound])
        }
        if let range = withoutTimestamp.range(of: "\nCreated At:") {
            withoutTimestamp = String(withoutTimestamp[..<range.lowerBound])
        }
        withoutTimestamp = withoutTimestamp.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !withoutTimestamp.isEmpty else { return nil }
        let lowerHead = withoutTimestamp.lowercased()
        if lowerHead.hasPrefix("created at:")
            && (lowerHead.contains("completed at:") || lowerHead.hasSuffix("ok")) {
            return nil
        }
        let parts = withoutTimestamp
            .components(separatedBy: " · ")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        if parts.count >= 2 {
            let allBoilerplate = parts.allSatisfy { token in
                let lt = token.lowercased()
                return boilerplateToolArgKeys.contains(lt)
                    || lt == "true"
                    || lt == "false"
                    || token.allSatisfy(\.isNumber)
            }
            if allBoilerplate {
                let lowerParts = parts.map { $0.lowercased() }
                if lowerParts.contains(where: { commandArgKeys.contains($0) }) {
                    return "Ran command"
                }
                if lowerParts.contains(where: { fileArgKeys.contains($0) }) {
                    return "File operation"
                }
                return nil
            }
        }
        return withoutTimestamp
    }

    /// Returns the terminal status (`.error`, `.cancelled`, or `.done`) of the latest turn
    /// (steps after the last `.userInput`), ignoring trailing internal housekeeping steps.
    /// A trailing `ERROR_MESSAGE`, `CANCELLED`, or completed assistant reply terminates execution
    /// even if an earlier buried step (such as a `TASK_BOUNDARY`, thinking step, or pre-restart
    /// tool step) still carries `.inProgress`.
    public static func latestTurnTerminalStatus(in steps: [CascadeStep]) -> CortexStepStatus? {
        guard !steps.isEmpty else { return nil }
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = steps.lastIndex(where: { $0.type == .userInput }) {
                return steps[(lastUserIdx + 1)...]
            }
            return steps[...]
        }()
        let meaningfulTail = turnTail.filter { !$0.isInternalHousekeepingStep }
        guard let lastMeaningful = meaningfulTail.last else { return nil }
        if lastMeaningful.isErrorMessageStep || lastMeaningful.status == .error {
            return .error
        }
        if lastMeaningful.status == .cancelled {
            return .cancelled
        }
        if meaningfulTail.contains(where: {
            $0.status == .waiting || $0.status == .blocked
        }) {
            return nil
        }
        if (lastMeaningful.type == .plannerResponse || lastMeaningful.type == .notifyUser),
           lastMeaningful.status == .done,
           !(lastMeaningful.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .done
        }
        if hasActiveTrailingStep(in: steps) {
            return nil
        }
        return nil
    }

    public static func hasTerminalTurnOutcome(in steps: [CascadeStep]) -> Bool {
        latestTurnTerminalStatus(in: steps) != nil
    }

    /// Returns `true` when `steps` contains a non-queued `.userInput` step with no subsequent
    /// non-housekeeping step (such as a reply, tool call, error, or cancellation).
    /// Cached trajectories ending on an unanswered user prompt must never skip remote refresh
    /// via the 0-RTT idle cache fast-path and must keep the loading indicator visible while
    /// fetching the missing assistant turn.
    public static func hasUnansweredLatestUserTurn(in steps: [CascadeStep]) -> Bool {
        guard let lastUserIdx = steps.lastIndex(where: { $0.type == .userInput }) else {
            return false
        }
        let lastUser = steps[lastUserIdx]
        if lastUser.isQueuedInOutbox || lastUser.status == .error || lastUser.status == .cancelled {
            return false
        }
        return !steps[(lastUserIdx + 1)...].contains { !$0.isInternalHousekeepingStep }
    }

    /// Returns `true` only when `errorStepIndex` is the latest renderable non-housekeeping step
    /// in `steps` and represents an error step — i.e., this error actually terminated the active
    /// turn. Earlier, superseded, or auto-retried errors (such as `API error (attempt 1)` followed
    /// by a subsequent retry step or newer turn) return `false` so the UI can collapse them into
    /// a subtle single-line gray disclosure row instead of a prominent red error card.
    public static func isTerminalErrorStep(in steps: [CascadeStep], errorStepIndex: Int) -> Bool {
        guard let lastRenderable = steps.last(where: { $0.hasRenderableChatContent }) else { return false }
        return lastRenderable.stepIndex == errorStepIndex
            && (lastRenderable.isErrorMessageStep || lastRenderable.status == .error)
    }

    /// Returns `true` only when `errorStepIndex` is the latest renderable non-housekeeping step
    /// in `steps` and represents an error step.
    public static func canRetryErrorStep(in steps: [CascadeStep], errorStepIndex: Int) -> Bool {
        isTerminalErrorStep(in: steps, errorStepIndex: errorStepIndex)
    }

    /// Resolves the retry prompt for a terminated error turn: re-sends the last user prompt when the
    /// agent failed immediately before producing substantive progress, or sends `"Continue"` otherwise.
    public static func resolveErrorTurnRetryPrompt(in steps: [CascadeStep], errorStepIndex: Int) -> String {
        let searchEnd = steps.lastIndex(where: { $0.stepIndex == errorStepIndex }) ?? steps.count
        let prefix = steps[0..<searchEnd]
        guard let lastUserIdx = prefix.lastIndex(where: { $0.type == .userInput }) else {
            return "Continue"
        }
        let userText = (prefix[lastUserIdx].userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !userText.isEmpty else { return "Continue" }
        let between = prefix[(lastUserIdx + 1)...]
        let hasSubstantiveProgress = between.contains { step in
            if step.isInternalHousekeepingStep || step.isErrorMessageStep { return false }
            switch step.type {
            case .plannerResponse, .notifyUser:
                return !(step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .codeAction, .runCommand, .viewFile, .viewContentChunk, .search, .listDirectory,
                 .subagentInvocation, .dynamicWorkflow, .swarmBoard, .mcpToolCall,
                 .browserSubagent, .readUrlContent, .generateImage, .generic:
                return true
            default:
                return step.isGenericToolStep || step.isUnrecognizedForwardStep
            }
        }
        return hasSubstantiveProgress ? "Continue" : userText
    }
}

public struct CascadeEvidenceGroupMetadata: Sendable, Equatable {
    public var absorbedThinkingSeconds: Int
    public var startedAt: Date?
    public var endedAt: Date?
    public var latestFocus: String?
    public var stepPlan: StepPlanPayload?
    public var hasActiveWork: Bool
    public var cachedWorkedDurationSeconds: Int?

    public static let empty = CascadeEvidenceGroupMetadata()

    public init(
        absorbedThinkingSeconds: Int = 0,
        startedAt: Date? = nil,
        endedAt: Date? = nil,
        latestFocus: String? = nil,
        stepPlan: StepPlanPayload? = nil,
        hasActiveWork: Bool = false,
        cachedWorkedDurationSeconds: Int? = nil
    ) {
        self.absorbedThinkingSeconds = absorbedThinkingSeconds
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.latestFocus = latestFocus
        self.stepPlan = stepPlan
        self.hasActiveWork = hasActiveWork
        self.cachedWorkedDurationSeconds = cachedWorkedDurationSeconds
    }

    public static func formatWorkedDurationSeconds(_ seconds: Int) -> String {
        let s = Swift.max(1, seconds)
        if s < 60 {
            return "\(s)s"
        }
        if s < 3600 {
            let mins = s / 60
            let rem = s % 60
            return rem == 0 ? "\(mins)m" : "\(mins)m \(rem)s"
        }
        let hours = s / 3600
        let mins = (s % 3600) / 60
        return mins == 0 ? "\(hours)h" : "\(hours)h \(mins)m"
    }
}

/// Groups contiguous intermediate thinking, tool calls, `update_focus`, and `update_steps` into a
/// single collapsible work group (matching Antigravity Web 2.38.0), while keeping user inputs,
/// assistant prose replies, errors, and waiting gates standalone.
public enum CascadeDisplayItem: Identifiable, Sendable, Equatable {
    case single(CascadeStep)
    case evidenceGroup(id: String, steps: [CascadeStep], metadata: CascadeEvidenceGroupMetadata = .empty)

    public var id: String {
        switch self {
        case .single(let step):
            return "\(step.id)-\(step.type.rawValue)"
        case .evidenceGroup(let groupId, _, _):
            return groupId
        }
    }

    /// Returns `true` when this display item is the trailing item in the chat timeline and is
    /// already rendering an active inline progress indicator (`<focus> Xs` or `Working… Xs`),
    /// so the chat screen can suppress a redundant bottom `Working…` footer underneath it.
    ///
    /// A trailing `.evidenceGroup` while the session is still streaming stays merged in its live
    /// running state across inter-step gaps (after a tool completes and before the next step or
    /// prose reply arrives), preventing a jarring `Worked for Xs ›` + separate `Working…` split.
    public func isActivelyShowingInlineProgress(
        isTrailingItem: Bool,
        isSessionStreaming: Bool
    ) -> Bool {
        guard isTrailingItem && isSessionStreaming else { return false }
        switch self {
        case .evidenceGroup:
            return true
        case .single(let step):
            guard step.type == .plannerResponse || step.type == .notifyUser,
                  step.status == .inProgress || step.status == .pending else {
                return false
            }
            let thinking = (step.plannerResponse?.thinking ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let prose = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !thinking.isEmpty && prose.isEmpty
        }
    }

    private static func isThinkingOnlyPlannerStep(_ step: CascadeStep) -> Bool {
        guard step.type == .plannerResponse || step.type == .notifyUser else { return false }
        guard !step.isWaitingForUser, step.requestedInteraction == nil, step.status != .error else { return false }
        guard step.voiceSummary == nil else { return false }
        let prose = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return prose.isEmpty
    }

    public static func buildDisplayItems(from steps: [CascadeStep]) -> [CascadeDisplayItem] {
        var result: [CascadeDisplayItem] = []
        var bufferSteps: [CascadeStep] = []
        var bufferFirstIdx: Int? = nil
        var bufferCascadeId: String? = nil
        var bufferAbsorbedThinkingSec = 0
        var bufferStart: Date? = nil
        var bufferEnd: Date? = nil
        var bufferFocus: String? = nil
        var bufferStepPlan: StepPlanPayload? = nil
        var bufferHasActiveWork = false
        var latestPlanGroupResultIdxInTurn: Int? = nil

        func recordMeta(_ step: CascadeStep, markActiveWork: Bool = true) {
            if bufferFirstIdx == nil { bufferFirstIdx = step.stepIndex }
            if bufferCascadeId == nil { bufferCascadeId = step.cascadeId }
            if step.createdAt.timeIntervalSince1970 > 1_000_000_000 {
                if bufferStart == nil || step.createdAt < bufferStart! {
                    bufferStart = step.createdAt
                }
                if bufferEnd == nil || step.createdAt > bufferEnd! {
                    bufferEnd = step.createdAt
                }
            }
            if markActiveWork && (step.status == .inProgress || step.status == .pending) {
                bufferHasActiveWork = true
            }
        }

        func resetBuffer() {
            bufferSteps.removeAll()
            bufferFirstIdx = nil
            bufferCascadeId = nil
            bufferAbsorbedThinkingSec = 0
            bufferStart = nil
            bufferEnd = nil
            bufferFocus = nil
            bufferStepPlan = nil
            bufferHasActiveWork = false
        }

        func flushBuffer() {
            let plan = bufferStepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
            let shouldEmit = !bufferSteps.isEmpty || plan != nil || bufferHasActiveWork
            guard shouldEmit else {
                resetBuffer()
                return
            }
            let firstIdx = bufferFirstIdx ?? bufferSteps.first?.stepIndex ?? 0
            let cid = bufferCascadeId ?? bufferSteps.first?.cascadeId ?? "cas"
            if plan != nil {
                if let prevIdx = latestPlanGroupResultIdxInTurn,
                   prevIdx < result.count,
                   case .evidenceGroup(let prevId, let prevSteps, var prevMeta) = result[prevIdx],
                   prevMeta.stepPlan != nil {
                    prevMeta.stepPlan = nil
                    result[prevIdx] = .evidenceGroup(id: prevId, steps: prevSteps, metadata: prevMeta)
                }
                latestPlanGroupResultIdxInTurn = result.count
            }
            let rawMetadata = CascadeEvidenceGroupMetadata(
                absorbedThinkingSeconds: bufferAbsorbedThinkingSec,
                startedAt: bufferStart,
                endedAt: bufferEnd,
                latestFocus: bufferFocus,
                stepPlan: plan,
                hasActiveWork: bufferHasActiveWork
            )
            let cachedDuration = bufferSteps.resolveWorkedDurationSeconds(metadata: rawMetadata)
            var metadata = rawMetadata
            metadata.cachedWorkedDurationSeconds = cachedDuration
            result.append(
                .evidenceGroup(
                    id: "\(cid)-group-\(firstIdx)",
                    steps: bufferSteps,
                    metadata: metadata
                )
            )
            resetBuffer()
        }

        for rawStep in steps {
            let step = rawStep.sanitizingLegacyCorruptedMcpStep()

            let focusText = step.focusUpdate?.trimmingCharacters(in: .whitespacesAndNewlines)
            let validFocus = (focusText?.isEmpty == false) ? focusText : nil
            let validPlan = step.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
            if validFocus != nil || validPlan != nil {
                recordMeta(step)
                if let validFocus { bufferFocus = validFocus }
                if let validPlan { bufferStepPlan = validPlan }
                continue
            }

            guard step.hasRenderableChatContent else { continue }

            if step.type == .userInput {
                flushBuffer()
                latestPlanGroupResultIdxInTurn = nil
                result.append(.single(step))
            } else if isThinkingOnlyPlannerStep(step) {
                let hasThinkingContent = !(step.plannerResponse?.thinking ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .isEmpty
                let thinkSec = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
                let hasActiveStream = step.status == .inProgress || step.status == .pending
                if hasThinkingContent || thinkSec > 0 || !bufferSteps.isEmpty || bufferStepPlan != nil || bufferFocus != nil {
                    recordMeta(
                        step,
                        markActiveWork: hasThinkingContent || !bufferSteps.isEmpty || bufferStepPlan != nil || bufferFocus != nil || !hasActiveStream
                    )
                    if thinkSec > 0 { bufferAbsorbedThinkingSec += thinkSec }
                }
            } else if step.type == .taskBoundary {
                flushBuffer()
                result.append(.single(step))
            } else if (step.type.isGroupableEvidenceStep || step.isGenericToolStep || step.isUnrecognizedForwardStep)
                && !step.isWaitingForUser
                && step.requestedInteraction == nil {
                recordMeta(step)
                bufferSteps.append(step)
            } else {
                if (step.type == .plannerResponse || step.type == .notifyUser)
                    && (!bufferSteps.isEmpty || bufferStepPlan != nil || bufferHasActiveWork) {
                    let thinkSec = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
                    if thinkSec > 0 { bufferAbsorbedThinkingSec += thinkSec }
                }
                flushBuffer()
                result.append(.single(step))
            }
        }
        flushBuffer()
        return result
    }
}

public extension CascadeStep {
    /// True when this step renders a visible row inside an expanded `CascadeDisplayItem.evidenceGroup`.
    var hasVisibleEvidenceRowContent: Bool {
        if codeAction != nil || viewFile != nil || search != nil || runCommand != nil {
            return true
        }
        if let summary = displayToolSummary, !summary.isEmpty {
            return true
        }
        return (isGenericToolStep || isUnrecognizedForwardStep)
            && (status == .inProgress || status == .pending)
    }
}

/// Corner-radius position of an individual flattened step row inside an expanded `.evidenceGroup`.
public enum EvidenceRowPosition: Sendable, Equatable {
    case only
    case first
    case middle
    case last
}

/// Flat, viewport-virtualizable chat timeline row projected from `[CascadeDisplayItem]` and
/// `expandedEvidenceGroupIds`. Expanding a work group with hundreds of tool steps emits one
/// `.evidenceGroupHeader` plus individual top-level `.evidenceStepRow` items so `LazyVStack`
/// only materializes visible viewport rows instead of one giant offscreen-clipped container.
public enum CascadeTimelineRow: Identifiable, Sendable, Equatable {
    case singleStep(CascadeStep, isTrailingItem: Bool)
    case evidenceGroupHeader(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        isExpanded: Bool,
        isTrailingItem: Bool
    )
    case evidenceStepRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition
    )

    public var id: String {
        switch self {
        case .singleStep(let step, _):
            return "\(step.id)-\(step.type.rawValue)"
        case .evidenceGroupHeader(let groupId, _, _, _, _, _):
            return groupId
        case .evidenceStepRow(let groupId, let step, _):
            return "\(groupId)-step-\(step.id)"
        }
    }

    public static func flatten(
        items: [CascadeDisplayItem],
        expandedEvidenceGroupIds: Set<String>,
        trailingDisplayItemId: String? = nil
    ) -> [CascadeTimelineRow] {
        let effectiveTrailingId = trailingDisplayItemId ?? items.last?.id
        var rows: [CascadeTimelineRow] = []
        rows.reserveCapacity(items.count)

        for item in items {
            let isTrailing = (item.id == effectiveTrailingId)
            switch item {
            case .single(let step):
                rows.append(.singleStep(step, isTrailingItem: isTrailing))

            case .evidenceGroup(let groupId, let steps, let metadata):
                let visibleSteps = steps.filter(\.hasVisibleEvidenceRowContent)
                let isExpanded = expandedEvidenceGroupIds.contains(groupId) && !visibleSteps.isEmpty
                let hasActiveStep = metadata.hasActiveWork
                    || steps.contains(where: { $0.status == .inProgress || $0.status == .pending })
                var resolvedMetadata = metadata
                if resolvedMetadata.cachedWorkedDurationSeconds == nil {
                    resolvedMetadata.cachedWorkedDurationSeconds = steps.resolveWorkedDurationSeconds(metadata: metadata)
                }
                rows.append(
                    .evidenceGroupHeader(
                        groupId: groupId,
                        stepCount: visibleSteps.count,
                        hasActiveStep: hasActiveStep,
                        metadata: resolvedMetadata,
                        isExpanded: isExpanded,
                        isTrailingItem: isTrailing
                    )
                )
                if isExpanded {
                    let total = visibleSteps.count
                    for (idx, step) in visibleSteps.enumerated() {
                        let position: EvidenceRowPosition
                        if total == 1 {
                            position = .only
                        } else if idx == 0 {
                            position = .first
                        } else if idx == total - 1 {
                            position = .last
                        } else {
                            position = .middle
                        }
                        rows.append(.evidenceStepRow(groupId: groupId, step: step, position: position))
                    }
                }
            }
        }
        return rows
    }
}

public extension Array where Element == CascadeStep {
    func resolveWorkedDurationSeconds(metadata: CascadeEvidenceGroupMetadata = .empty) -> Int {
        if let cached = metadata.cachedWorkedDurationSeconds, cached > 0 {
            return cached
        }
        var totalMs = 0
        var thinkSec = 0.0
        var firstValidDate: Date? = nil
        var lastValidDate: Date? = nil
        for step in self {
            if let ms = step.runCommand?.durationMs {
                totalMs += ms
            }
            if let t = step.plannerResponse?.thinkingDurationSeconds {
                thinkSec += t
            }
            if step.createdAt.timeIntervalSince1970 > 1_000_000_000 {
                if firstValidDate == nil { firstValidDate = step.createdAt }
                lastValidDate = step.createdAt
            }
        }
        let sumSec = (totalMs / 1000) + Int(thinkSec) + metadata.absorbedThinkingSeconds
        let spanStart = metadata.startedAt ?? firstValidDate
        let spanEnd = metadata.endedAt ?? lastValidDate
        let timeDiffSec: Int
        if let spanStart, let spanEnd, spanEnd > spanStart {
            timeDiffSec = Swift.max(0, Int(spanEnd.timeIntervalSince(spanStart)))
        } else {
            timeDiffSec = 0
        }
        return Swift.max(1, Swift.max(sumSec, timeDiffSec))
    }

    func formatWorkedDuration(
        metadata: CascadeEvidenceGroupMetadata = .empty,
        overrideSeconds: Int? = nil
    ) -> String {
        CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(
            overrideSeconds ?? resolveWorkedDurationSeconds(metadata: metadata)
        )
    }
}

/// Shared title placeholder detection and step-based title derivation (1:1 parity with KMP `CascadeSummaryTitleResolver`).
public enum CascadeSummaryTitleResolver {
    public static let placeholderTitle: String = "New Conversation"
    public static let untitledFallback: String = "Untitled conversation"

    public static func isPlaceholderTitle(_ title: String?) -> Bool {
        let trimmed = title?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty || trimmed.caseInsensitiveCompare(placeholderTitle) == .orderedSame
    }

    public static func cleanSingleLine(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let collapsed = raw
            .replacingOccurrences(of: "\r", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .split(whereSeparator: { $0 == " " || $0 == "\t" })
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return collapsed.isEmpty ? nil : collapsed
    }

    public static func truncateTitle(_ text: String, maxLength: Int = 64) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count > maxLength else { return trimmed }
        let limit = max(1, maxLength - 1)
        return String(trimmed.prefix(limit)).trimmingCharacters(in: .whitespacesAndNewlines) + "…"
    }

    public static func deriveTitle(from steps: [CascadeStep], maxLength: Int = 64) -> String? {
        if let rawPrompt = steps.first(where: { $0.type == .userInput })?.userInput,
           let firstPrompt = cleanSingleLine(rawPrompt) {
            return truncateTitle(firstPrompt, maxLength: maxLength)
        }
        if let rawTask = steps.first(where: { $0.type == .taskBoundary })?.taskBoundary?.taskName,
           let firstTask = cleanSingleLine(rawTask) {
            return truncateTitle(firstTask, maxLength: maxLength)
        }
        if let replyRaw = steps.first(where: { $0.type == .plannerResponse || $0.type == .notifyUser })?.plannerResponse?.response {
            for rawLine in replyRaw.components(separatedBy: .newlines) {
                let cleaned = rawLine.trimmingCharacters(in: CharacterSet(charactersIn: "#*-> \t\r"))
                if let single = cleanSingleLine(cleaned) {
                    return truncateTitle(single, maxLength: maxLength)
                }
            }
        }
        return nil
    }
}

/// Summary item emitted by `JetboxSubscribeToSummaries` and `GetAllCascadeTrajectories` (`UE01`, `UE03`, `UE04`, `UE13`).
public struct CascadeSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String { cascadeId }
    public var cascadeId: String
    public var title: String
    public var projectSlug: String
    public var workspaceUri: String
    public var branchName: String
    public var status: CortexStepStatus
    public var stepCount: Int
    public var currentStepIndex: Int
    public var totalSteps: Int
    public var updatedAt: Date
    public var relativeTimeLabel: String
    public var statusSubtitle: String
    public var isPinned: Bool
    public var isArchived: Bool
    public var isUnread: Bool
    public var modelLabel: String
    public var pendingInteractionTitle: String?
    public var lastMessagePreview: String?
    public var totalAdditions: Int
    public var totalDeletions: Int
    public var isCloud: Bool
    public var cloudProjectId: String?
    public var localProjectId: String?
    public var originInstanceUuid: String?
    public var originHostName: String?
    public var lastUserViewTime: Date?
    public var permissionPreset: AgentPermissionPreset?
    public var hasResolvedTitle: Bool
    public var trajectoryId: String?
    public var pendingWaitingSteps: [CascadeStep]
    public var blockedSubagentCount: Int
    public var hasAuthoritativeAnnotations: Bool

    public var needsTitleHydration: Bool {
        !hasResolvedTitle || CascadeSummaryTitleResolver.isPlaceholderTitle(title)
    }

    public init(
        cascadeId: String,
        title: String,
        projectSlug: String = "ledger-svc",
        workspaceUri: String,
        branchName: String = "main",
        status: CortexStepStatus,
        stepCount: Int,
        currentStepIndex: Int = 1,
        totalSteps: Int = 7,
        updatedAt: Date = Date(),
        relativeTimeLabel: String = "now",
        statusSubtitle: String = "",
        isPinned: Bool = false,
        isArchived: Bool = false,
        isUnread: Bool = false,
        modelLabel: String = "Gemini 3.1 Pro",
        pendingInteractionTitle: String? = nil,
        lastMessagePreview: String? = nil,
        totalAdditions: Int = 0,
        totalDeletions: Int = 0,
        isCloud: Bool? = nil,
        cloudProjectId: String? = nil,
        localProjectId: String? = nil,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil,
        lastUserViewTime: Date? = nil,
        permissionPreset: AgentPermissionPreset? = nil,
        hasResolvedTitle: Bool? = nil,
        trajectoryId: String? = nil,
        pendingWaitingSteps: [CascadeStep] = [],
        blockedSubagentCount: Int = 0,
        hasAuthoritativeAnnotations: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.projectSlug = projectSlug
        self.workspaceUri = workspaceUri
        self.branchName = branchName
        self.status = status
        self.stepCount = stepCount
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.updatedAt = updatedAt
        self.relativeTimeLabel = relativeTimeLabel
        self.statusSubtitle = statusSubtitle.isEmpty ? status.displayBadgeText : statusSubtitle
        self.isPinned = isPinned
        self.isArchived = isArchived
        self.isUnread = isUnread
        self.modelLabel = modelLabel
        self.pendingInteractionTitle = pendingInteractionTitle
        self.lastMessagePreview = lastMessagePreview
        self.totalAdditions = totalAdditions
        self.totalDeletions = totalDeletions
        self.isCloud = isCloud ?? AntigravityCloudDetector.isCloudWorkspaceURI(workspaceUri, cascadeId: cascadeId)
        self.cloudProjectId = cloudProjectId
        self.localProjectId = localProjectId
        self.originInstanceUuid = originInstanceUuid
        self.originHostName = originHostName
        self.lastUserViewTime = lastUserViewTime
        self.permissionPreset = permissionPreset
        self.hasResolvedTitle = hasResolvedTitle ?? !CascadeSummaryTitleResolver.isPlaceholderTitle(title)
        self.trajectoryId = trajectoryId
        self.pendingWaitingSteps = pendingWaitingSteps
        self.blockedSubagentCount = blockedSubagentCount
        self.hasAuthoritativeAnnotations = hasAuthoritativeAnnotations
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId
        case title
        case projectSlug
        case workspaceUri
        case branchName
        case status
        case stepCount
        case currentStepIndex
        case totalSteps
        case updatedAt
        case relativeTimeLabel
        case statusSubtitle
        case isPinned
        case isArchived
        case isUnread
        case modelLabel
        case pendingInteractionTitle
        case lastMessagePreview
        case totalAdditions
        case totalDeletions
        case isCloud
        case cloudProjectId
        case localProjectId
        case originInstanceUuid
        case originHostName
        case lastUserViewTime
        case permissionPreset
        case hasResolvedTitle
        case trajectoryId
        case pendingWaitingSteps
        case blockedSubagentCount
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let cid = try container.decode(String.self, forKey: .cascadeId)
        let wsUri = try container.decode(String.self, forKey: .workspaceUri)
        let decodedStatus = try container.decode(CortexStepStatus.self, forKey: .status)
        let rawSub = try container.decodeIfPresent(String.self, forKey: .statusSubtitle) ?? ""
        let decodedTitle = try container.decode(String.self, forKey: .title)

        self.cascadeId = cid
        self.title = decodedTitle
        self.projectSlug = try container.decodeIfPresent(String.self, forKey: .projectSlug) ?? "ledger-svc"
        self.workspaceUri = wsUri
        self.branchName = try container.decodeIfPresent(String.self, forKey: .branchName) ?? "main"
        self.status = decodedStatus
        self.stepCount = try container.decodeIfPresent(Int.self, forKey: .stepCount) ?? 0
        self.currentStepIndex = try container.decodeIfPresent(Int.self, forKey: .currentStepIndex) ?? 1
        self.totalSteps = try container.decodeIfPresent(Int.self, forKey: .totalSteps) ?? 7
        self.updatedAt = try container.decodeIfPresent(Date.self, forKey: .updatedAt) ?? Date()
        self.relativeTimeLabel = try container.decodeIfPresent(String.self, forKey: .relativeTimeLabel) ?? "now"
        self.statusSubtitle = rawSub.isEmpty ? decodedStatus.displayBadgeText : rawSub
        self.isPinned = try container.decodeIfPresent(Bool.self, forKey: .isPinned) ?? false
        self.isArchived = try container.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        self.isUnread = try container.decodeIfPresent(Bool.self, forKey: .isUnread) ?? false
        self.modelLabel = try container.decodeIfPresent(String.self, forKey: .modelLabel) ?? "Gemini 3.1 Pro"
        self.pendingInteractionTitle = try container.decodeIfPresent(String.self, forKey: .pendingInteractionTitle)
        self.lastMessagePreview = try container.decodeIfPresent(String.self, forKey: .lastMessagePreview)
        self.totalAdditions = try container.decodeIfPresent(Int.self, forKey: .totalAdditions) ?? 0
        self.totalDeletions = try container.decodeIfPresent(Int.self, forKey: .totalDeletions) ?? 0
        self.isCloud = try container.decodeIfPresent(Bool.self, forKey: .isCloud)
            ?? AntigravityCloudDetector.isCloudWorkspaceURI(wsUri, cascadeId: cid)
        self.cloudProjectId = try container.decodeIfPresent(String.self, forKey: .cloudProjectId)
        self.localProjectId = try container.decodeIfPresent(String.self, forKey: .localProjectId)
        self.originInstanceUuid = try container.decodeIfPresent(String.self, forKey: .originInstanceUuid)
        self.originHostName = try container.decodeIfPresent(String.self, forKey: .originHostName)
        self.lastUserViewTime = try container.decodeIfPresent(Date.self, forKey: .lastUserViewTime)
        self.permissionPreset = try container.decodeIfPresent(AgentPermissionPreset.self, forKey: .permissionPreset)
        self.hasResolvedTitle = try container.decodeIfPresent(Bool.self, forKey: .hasResolvedTitle)
            ?? !CascadeSummaryTitleResolver.isPlaceholderTitle(decodedTitle)
        self.trajectoryId = try container.decodeIfPresent(String.self, forKey: .trajectoryId)
        self.pendingWaitingSteps = try container.decodeIfPresent([CascadeStep].self, forKey: .pendingWaitingSteps) ?? []
        self.blockedSubagentCount = try container.decodeIfPresent(Int.self, forKey: .blockedSubagentCount) ?? 0
        self.hasAuthoritativeAnnotations = false
    }
}

public enum WaitingInteractionPreviewFormatter {
    public static func formatPreview(step: CascadeStep, includeSubagentRole: Bool = true) -> String? {
        let req = step.effectiveRequestedInteraction ?? step.requestedInteraction
        let base: String? = {
            if let s = step.runCommand?.proposedCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = step.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let perm = req?.permission {
                let lowerAction = perm.action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                let desc = perm.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                let pattern = perm.suggestedPersistPattern?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                let targetRaw = perm.target.trimmingCharacters(in: .whitespacesAndNewlines)
                let target = (!targetRaw.isEmpty && targetRaw != "*") ? targetRaw : nil
                if lowerAction == "execute_url" {
                    let hostOrUrl = pattern ?? target ?? perm.reason?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                    let headline = desc ?? "Allow executing actions on this URL?"
                    return hostOrUrl.map { "\(headline) (\($0))" } ?? headline
                }
                if let desc, let target { return "\(desc) · \(target)" }
                if let desc { return desc }
                if let target { return "\(perm.action)(\(target))" }
                return perm.action
            }
            if let eu = req?.executeUrl {
                let domain = eu.domain.trimmingCharacters(in: .whitespacesAndNewlines)
                if !domain.isEmpty { return "Allow executing actions on \(domain)" }
                let url = eu.url.trimmingCharacters(in: .whitespacesAndNewlines)
                if !url.isEmpty { return url }
            }
            if let s = req?.filePermission?.absolutePathUri.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.mcpToolName?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = step.fallbackSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            return nil
        }()
        guard let base else { return nil }
        if includeSubagentRole,
           let role = step.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines),
           !role.isEmpty {
            return "\(role) · \(base)"
        }
        return base
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
