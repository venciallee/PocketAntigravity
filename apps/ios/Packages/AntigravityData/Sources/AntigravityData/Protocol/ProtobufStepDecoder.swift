import Foundation

/// Encodes and decodes binary Protobuf payloads for `GetCascadeTrajectorySteps`.
///
/// Why binary Protobuf is supported alongside JSON:
/// Upstream `language_server` enforces an unadvertised server-side ceiling on JSON
/// `GetCascadeTrajectorySteps` responses (which varies by version/payload size).
/// Sending `Content-Type: application/proto` bypasses JSON truncation dynamically and
/// reduces payload size by ~65% over mobile connections.
public enum ProtobufStepCodec {

    /// Encodes a `GetCascadeTrajectoryStepsRequest` (`cascade_id=1`, `step_offset=2`).
    /// Note: `endIndex` is retained in signature for source compatibility; field 3 in upstream
    /// `GetCascadeTrajectoryStepsRequest` is `verbosity` enum and must not be populated with step counts.
    public static func encodeGetStepsRequest(cascadeId: String, startIndex: Int, endIndex: Int = 0) -> Data {
        _ = endIndex
        var out = Data()
        let idBytes = Data(cascadeId.utf8)
        // field 1 (cascade_id), wire type 2 (length-delimited) -> tag 0x0A
        out.append(0x0A)
        out.append(contentsOf: encodeVarint(UInt64(idBytes.count)))
        out.append(idBytes)

        // field 2 (step_offset), wire type 0 (varint) -> tag 0x10
        out.append(0x10)
        out.append(contentsOf: encodeVarint(UInt64(max(0, startIndex))))
        return out
    }

    public static func encodeVarint(_ value: UInt64) -> [UInt8] {
        if value == 0 { return [0] }
        var v = value
        var bytes: [UInt8] = []
        while v > 0x7F {
            bytes.append(UInt8((v & 0x7F) | 0x80))
            v >>= 7
        }
        bytes.append(UInt8(v & 0x7F))
        return bytes
    }

    public static func readVarint(from data: Data, offset: inout Int) -> UInt64? {
        var result: UInt64 = 0
        var shift: UInt64 = 0
        while offset < data.count {
            let byte = data[data.startIndex + offset]
            offset += 1
            result |= UInt64(byte & 0x7F) << shift
            if (byte & 0x80) == 0 {
                return result
            }
            shift += 7
            if shift >= 64 { return nil }
        }
        return nil
    }

    /// Maps upstream `exa.cortex_pb.CortexStepStatus` integer values cleanly to `CortexStepStatus`.
    public static func decodeStepStatus(_ raw: Int) -> CortexStepStatus {
        switch raw {
        case 0, 5: return .unspecified // UNSPECIFIED, CLEARED
        case 1, 11: return .pending    // PENDING, QUEUED
        case 2, 8: return .inProgress  // RUNNING, GENERATING
        case 3: return .done           // DONE
        case 4, 7: return .error       // INVALID, ERROR
        case 6, 12: return .cancelled  // CANCELED, INTERRUPTED
        case 9: return .waiting        // WAITING
        default:
            return CortexStepStatus(rawValue: raw) ?? .unspecified
        }
    }

    /// Maps upstream `exa.cortex_pb.CortexStepType` integer values cleanly to `CortexStepType`.
    public static func decodeStepType(_ raw: Int) -> CortexStepType {
        switch raw {
        case 5, 24, 86: return .codeAction        // CODE_ACTION, PROPOSE_CODE, FILE_CHANGE
        case 7, 25, 33, 73, 84: return .search    // GREP_SEARCH, FIND, SEARCH_WEB, CODE_SEARCH, INTERNAL_SEARCH
        case 8, 13, 47: return .viewFile          // VIEW_FILE, VIEW_CODE_ITEM, VIEW_FILE_OUTLINE
        case 9: return .listDirectory             // LIST_DIRECTORY
        case 14: return .userInput                // USER_INPUT
        case 15: return .plannerResponse          // PLANNER_RESPONSE
        case 21, 112: return .runCommand          // RUN_COMMAND, SHELL_EXEC
        case 23, 1, 2, 3, 27, 29, 34, 55, 98:     // CHECKPOINT & housekeeping
            return .checkpoint
        case 28: return .commandStatus            // COMMAND_STATUS
        case 31: return .readUrlContent           // READ_URL_CONTENT
        case 32: return .viewContentChunk         // VIEW_CONTENT_CHUNK
        case 81: return .taskBoundary             // TASK_BOUNDARY
        case 82: return .notifyUser               // NOTIFY_USER
        case 83: return .codeAcknowledgement      // CODE_ACKNOWLEDGEMENT
        case 85: return .browserSubagent          // BROWSER_SUBAGENT
        case 90: return .ephemeralMessage         // EPHEMERAL_MESSAGE
        case 91: return .generateImage            // GENERATE_IMAGE
        case 99: return .knowledgeArtifacts       // KNOWLEDGE_ARTIFACTS
        case 100: return .sendCommandInput        // SEND_COMMAND_INPUT
        case 122: return .workspaceApi            // WORKSPACE_API
        case 130: return .subagentInvocation      // SUBAGENT_INVOCATION
        case 131: return .dynamicWorkflow         // DYNAMIC_WORKFLOW
        case 132: return .swarmBoard              // SWARM_BOARD
        case 133: return .mcpToolCall             // MCP_TOOL_CALL
        case 134: return .backgroundTask          // BACKGROUND_TASK
        case 135: return .sideQuestion            // SIDE_QUESTION
        default:
            return CortexStepType(rawValue: raw) ?? .unspecified
        }
    }

    /// Maps upstream `exa.codeium_common_pb.Model` integer enum values to proto enum names.
    public static func modelEnumName(fromProtoInt raw: Int) -> String? {
        guard raw > 0 else { return nil }
        if raw >= 1000 && raw <= 1200 {
            return "MODEL_PLACEHOLDER_M\(raw - 1000)"
        }
        switch raw {
        case 246: return "MODEL_GOOGLE_GEMINI_2_5_PRO"
        case 281: return "MODEL_CLAUDE_4_SONNET"
        case 282: return "MODEL_CLAUDE_4_SONNET_THINKING"
        case 290: return "MODEL_CLAUDE_4_OPUS"
        case 291: return "MODEL_CLAUDE_4_OPUS_THINKING"
        case 312: return "MODEL_GOOGLE_GEMINI_2_5_FLASH"
        case 313: return "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING"
        case 330: return "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE"
        case 333: return "MODEL_CLAUDE_4_5_SONNET"
        case 334: return "MODEL_CLAUDE_4_5_SONNET_THINKING"
        case 340: return "MODEL_CLAUDE_4_5_HAIKU"
        case 341: return "MODEL_CLAUDE_4_5_HAIKU_THINKING"
        case 342: return "MODEL_OPENAI_GPT_OSS_120B_MEDIUM"
        case 401: return "MODEL_GOOGLE_GEMINI_4_NEON"
        case 402: return "MODEL_GOOGLE_GEMINI_4_CARBON"
        case 403: return "MODEL_GOOGLE_GEMINI_4_ARGON"
        case 404: return "MODEL_GOOGLE_GEMINI_4_HYDROGEN"
        case 411: return "MODEL_ORCHESTRATOR_NEON"
        case 412: return "MODEL_ORCHESTRATOR_CARBON"
        case 413: return "MODEL_ORCHESTRATOR_ARGON"
        default: return nil
        }
    }

    /// Maps upstream `exa.codeium_common_pb.Model` proto enum names back to integer enum values
    /// for direct OnePlatform binary Protobuf requests (`StartCascade`, `SendUserCascadeMessage`).
    public static func modelEnumInt(fromProtoName rawName: String) -> Int? {
        let upper = rawName.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !upper.isEmpty else { return nil }
        if upper.hasPrefix("MODEL_PLACEHOLDER_M"),
           let num = Int(upper.dropFirst("MODEL_PLACEHOLDER_M".count)),
           num >= 0 && num <= 200 {
            return 1000 + num
        }
        switch upper {
        case "MODEL_GOOGLE_GEMINI_2_5_PRO": return 246
        case "MODEL_CLAUDE_4_SONNET": return 281
        case "MODEL_CLAUDE_4_SONNET_THINKING": return 282
        case "MODEL_CLAUDE_4_OPUS": return 290
        case "MODEL_CLAUDE_4_OPUS_THINKING": return 291
        case "MODEL_GOOGLE_GEMINI_2_5_FLASH": return 312
        case "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING": return 313
        case "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE": return 330
        case "MODEL_CLAUDE_4_5_SONNET": return 333
        case "MODEL_CLAUDE_4_5_SONNET_THINKING": return 334
        case "MODEL_CLAUDE_4_5_HAIKU": return 340
        case "MODEL_CLAUDE_4_5_HAIKU_THINKING": return 341
        case "MODEL_OPENAI_GPT_OSS_120B_MEDIUM": return 342
        case "MODEL_GOOGLE_GEMINI_4_NEON": return 401
        case "MODEL_GOOGLE_GEMINI_4_CARBON": return 402
        case "MODEL_GOOGLE_GEMINI_4_ARGON": return 403
        case "MODEL_GOOGLE_GEMINI_4_HYDROGEN": return 404
        case "MODEL_ORCHESTRATOR_NEON": return 411
        case "MODEL_ORCHESTRATOR_CARBON": return 412
        case "MODEL_ORCHESTRATOR_ARGON": return 413
        default: return nil
        }
    }

    /// Decodes a binary `GetCascadeTrajectoryStepsResponse` (`repeated Step steps = 1`).
    public static func decodeStepsResponse(_ data: Data, cascadeId: String, startingIndex: Int = 0) -> [CascadeStep] {
        var offset = 0
        var steps: [CascadeStep] = []
        var index = startingIndex

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            if fieldNumber == 1 && wireType == 2 {
                guard let length = readVarint(from: data, offset: &offset) else { break }
                let len = Int(length)
                guard offset + len <= data.count else { break }
                let sub = data.subdata(in: (data.startIndex + offset)..<(data.startIndex + offset + len))
                offset += len
                if let step = decodeSingleStep(sub, cascadeId: cascadeId, defaultIndex: index) {
                    steps.append(step)
                    index += 1
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return steps
    }

    /// Decoded page returned by direct Google OnePlatform
    /// `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/GetConversation` (`application/x-protobuf`).
    public struct DirectCloudConversationPage: Sendable {
        public let conversationId: String
        public let steps: [CascadeStep]
        public let totalLength: Int?
        public let nextPageToken: String
        public let resumeToken: String
        public let sawMainTrajectory: Bool

        public init(
            conversationId: String,
            steps: [CascadeStep],
            totalLength: Int?,
            nextPageToken: String,
            resumeToken: String,
            sawMainTrajectory: Bool
        ) {
            self.conversationId = conversationId
            self.steps = steps
            self.totalLength = totalLength
            self.nextPageToken = nextPageToken
            self.resumeToken = resumeToken
            self.sawMainTrajectory = sawMainTrajectory
        }
    }

    /// Encodes a binary `google.gca.aicode.v1alpha.GetConversationRequest`:
    /// `conversation_id = 1`, `page_token = 2`, `page_size = 3`, `trajectory_verbosity = 5` (`2` = `PROD_UI`).
    public static func encodeGetConversationRequest(
        conversationId: String,
        pageToken: String? = nil,
        pageSize: Int? = nil,
        trajectoryVerbosity: Int = 2
    ) -> Data {
        var out = Data()
        let idBytes = Data(conversationId.utf8)
        // field 1 (conversation_id), wire type 2 -> tag 0x0A
        out.append(0x0A)
        out.append(contentsOf: encodeVarint(UInt64(idBytes.count)))
        out.append(idBytes)

        if let token = pageToken, !token.isEmpty {
            let tokenBytes = Data(token.utf8)
            // field 2 (page_token), wire type 2 -> tag 0x12
            out.append(0x12)
            out.append(contentsOf: encodeVarint(UInt64(tokenBytes.count)))
            out.append(tokenBytes)
        }

        if let pageSize, pageSize > 0 {
            // field 3 (page_size), wire type 0 -> tag 0x18
            out.append(0x18)
            out.append(contentsOf: encodeVarint(UInt64(pageSize)))
        }

        if trajectoryVerbosity > 0 {
            // field 5 (trajectory_verbosity), wire type 0 -> tag 0x28
            out.append(0x28)
            out.append(contentsOf: encodeVarint(UInt64(trajectoryVerbosity)))
        }
        return out
    }

    /// Decodes a binary `google.gca.aicode.v1alpha.GetConversationResponse`:
    /// `conversation_id = 1`, `update (AgentStateUpdate) = 2`, `next_page_token = 3`, `resume_token = 4`.
    public static func decodeGetConversationResponse(_ data: Data, cascadeId: String) -> DirectCloudConversationPage {
        var offset = 0
        var responseConversationId = cascadeId
        var nextPageToken = ""
        var resumeToken = ""
        var steps: [CascadeStep] = []
        var totalLength: Int? = nil
        var sawMainTrajectory = false

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let s = String(data: sub, encoding: .utf8), !s.isEmpty {
                    responseConversationId = s
                }
            case (2, 2):
                if let updateBytes = readLengthDelimited(from: data, offset: &offset) {
                    let parsed = decodeAgentStateUpdateMainTrajectory(updateBytes, cascadeId: cascadeId)
                    if parsed.sawMainTrajectory {
                        sawMainTrajectory = true
                    }
                    if let parsedTotal = parsed.totalLength {
                        totalLength = parsedTotal
                    }
                    if !parsed.steps.isEmpty {
                        steps = parsed.steps
                    }
                }
            case (3, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let s = String(data: sub, encoding: .utf8) {
                    nextPageToken = s
                }
            case (4, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let s = String(data: sub, encoding: .utf8) {
                    resumeToken = s
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        return DirectCloudConversationPage(
            conversationId: responseConversationId,
            steps: steps,
            totalLength: totalLength,
            nextPageToken: nextPageToken,
            resumeToken: resumeToken,
            sawMainTrajectory: sawMainTrajectory
        )
    }

    private static func decodeAgentStateUpdateMainTrajectory(
        _ data: Data,
        cascadeId: String
    ) -> (steps: [CascadeStep], totalLength: Int?, sawMainTrajectory: Bool) {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 7 && wireType == 2 {
                if let mainTrajBytes = readLengthDelimited(from: data, offset: &offset) {
                    return decodeMainTrajectoryUpdate(mainTrajBytes, cascadeId: cascadeId)
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return ([], nil, false)
    }

    private static func decodeMainTrajectoryUpdate(
        _ data: Data,
        cascadeId: String
    ) -> (steps: [CascadeStep], totalLength: Int?, sawMainTrajectory: Bool) {
        var offset = 0
        var steps: [CascadeStep] = []
        var totalLength: Int? = nil
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 1 && wireType == 2 {
                if let stepsUpdateBytes = readLengthDelimited(from: data, offset: &offset) {
                    let parsed = decodeStepsUpdate(stepsUpdateBytes, cascadeId: cascadeId)
                    steps = parsed.steps
                    totalLength = parsed.totalLength
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return (steps, totalLength, true)
    }

    private static func decodeStepsUpdate(
        _ data: Data,
        cascadeId: String
    ) -> (steps: [CascadeStep], totalLength: Int?) {
        var offset = 0
        var indices: [Int] = []
        var rawStepPayloads: [Data] = []
        var totalLength: Int? = nil

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            switch (fieldNumber, wireType) {
            case (1, 0): // unpacked repeated uint32 indices
                if let v = readVarint(from: data, offset: &offset) {
                    indices.append(Int(v))
                }
            case (1, 2): // packed repeated uint32 indices
                if let packed = readLengthDelimited(from: data, offset: &offset) {
                    var pOffset = 0
                    while pOffset < packed.count {
                        guard let v = readVarint(from: packed, offset: &pOffset) else { break }
                        indices.append(Int(v))
                    }
                }
            case (2, 2): // repeated CortexTrajectoryStep steps
                if let stepSub = readLengthDelimited(from: data, offset: &offset) {
                    rawStepPayloads.append(stepSub)
                }
            case (3, 0): // uint32 total_length
                if let v = readVarint(from: data, offset: &offset) {
                    totalLength = Int(v)
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        var decoded: [CascadeStep] = []
        decoded.reserveCapacity(rawStepPayloads.count)
        for (i, payload) in rawStepPayloads.enumerated() {
            let stepIndex = i < indices.count ? indices[i] : i
            if let step = decodeSingleStep(payload, cascadeId: cascadeId, defaultIndex: stepIndex) {
                decoded.append(step)
            }
        }
        return (decoded, totalLength)
    }

    // MARK: - Direct Google OnePlatform Cloud RPC Codecs (`aicode.clients6.google.com`)

    public struct DirectCloudMediaItem: Sendable {
        public let mimeType: String
        public let inlineData: Data
        public let description: String

        public init(mimeType: String, inlineData: Data, description: String = "") {
            self.mimeType = mimeType
            self.inlineData = inlineData
            self.description = description
        }
    }

    private static func appendProtoString(_ out: inout Data, field: Int, value: String) {
        guard !value.isEmpty else { return }
        let bytes = Data(value.utf8)
        out.append(contentsOf: encodeVarint(UInt64((field << 3) | 2)))
        out.append(contentsOf: encodeVarint(UInt64(bytes.count)))
        out.append(bytes)
    }

    private static func appendProtoBytes(_ out: inout Data, field: Int, value: Data) {
        guard !value.isEmpty else { return }
        out.append(contentsOf: encodeVarint(UInt64((field << 3) | 2)))
        out.append(contentsOf: encodeVarint(UInt64(value.count)))
        out.append(value)
    }

    private static func appendProtoVarint(_ out: inout Data, field: Int, value: UInt64) {
        out.append(contentsOf: encodeVarint(UInt64((field << 3) | 0)))
        out.append(contentsOf: encodeVarint(value))
    }

    private static func encodeDirectCloudMedia(_ item: DirectCloudMediaItem) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: item.mimeType)
        appendProtoBytes(&out, field: 2, value: item.inlineData)
        appendProtoString(&out, field: 4, value: item.description)
        return out
    }

    /// Extracts a human-readable error message from a binary `google.rpc.Status` (`message = 2`)
    /// or JSPB/plain-text error response for safe, zero-secret diagnostics.
    public static func extractGoogleRpcStatusMessage(from data: Data) -> String {
        guard !data.isEmpty else { return "" }
        // Fast path: JSON / JSPB error array or plain text
        if let first = data.first, first == UInt8(ascii: "[") || first == UInt8(ascii: "{") {
            let text = String(decoding: data.prefix(512), as: UTF8.self)
            return text.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        // Binary `google.rpc.Status`: field 1 = code (int32), field 2 = message (string)
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 2 && wireType == 2 {
                if let msgBytes = readLengthDelimited(from: data, offset: &offset) {
                    let msg = String(decoding: msgBytes.prefix(240), as: UTF8.self)
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    if !msg.isEmpty { return msg }
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        let printable = String(decoding: data.prefix(240), as: UTF8.self)
            .filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0.isPunctuation || $0 == " ") }
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return String(printable.prefix(160))
    }

    /// Encodes `google.gca.aicode.v1alpha.ListConversationsRequest` (`page_token = 1`, `page_size = 2`).
    public static func encodeListConversationsRequest(pageSize: Int = 50, pageToken: String? = nil) -> Data {
        var out = Data()
        if let pageToken, !pageToken.isEmpty {
            appendProtoString(&out, field: 1, value: pageToken)
        }
        if pageSize > 0 {
            appendProtoVarint(&out, field: 2, value: UInt64(pageSize))
        }
        return out
    }

    /// Decodes `google.gca.aicode.v1alpha.ListConversationsResponse` (`conversations = 1`, `next_page_token = 2`).
    public static func decodeListConversationsResponse(
        _ data: Data
    ) -> (summaries: [CascadeSummary], nextPageToken: String) {
        var offset = 0
        var summaries: [CascadeSummary] = []
        var nextPageToken = ""
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let summary = decodeCloudConversationSummary(sub) {
                    summaries.append(summary)
                }
            case (2, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    nextPageToken = String(decoding: sub, as: UTF8.self)
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return (summaries, nextPageToken)
    }

    private static func decodeCloudConversationSummary(_ data: Data) -> CascadeSummary? {
        var offset = 0
        var summaryTitle = ""
        var trajectoryId = ""
        var protoStepCount = 0
        var runStatusRaw = 0
        var lastModified: Date? = nil
        var createdTime: Date? = nil
        var hasWaitingSteps = false
        var workspaceUri = ""
        var branchName = "main"
        var lastUserInputStepIndex = 0

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    summaryTitle = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (2, 0):
                if let v = readVarint(from: data, offset: &offset) {
                    protoStepCount = Int(v)
                }
            case (3, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let ts = decodeTimestampMessage(sub) {
                    lastModified = ts
                }
            case (4, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    trajectoryId = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (5, 0):
                if let v = readVarint(from: data, offset: &offset) {
                    runStatusRaw = Int(v)
                }
            case (7, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let ts = decodeTimestampMessage(sub) {
                    createdTime = ts
                }
            case (8, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset), !sub.isEmpty {
                    hasWaitingSteps = true
                }
            case (9, 2):
                if let wsBytes = readLengthDelimited(from: data, offset: &offset), workspaceUri.isEmpty {
                    let ws = decodeWorkspaceMetadataMessage(wsBytes)
                    if !ws.uri.isEmpty { workspaceUri = ws.uri }
                    if !ws.branch.isEmpty { branchName = ws.branch }
                }
            case (16, 0):
                if let v = readVarint(from: data, offset: &offset) {
                    lastUserInputStepIndex = Int(v)
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        guard !trajectoryId.isEmpty else { return nil }
        let updatedAt = lastModified ?? createdTime ?? Date()
        let status: CortexStepStatus = {
            if hasWaitingSteps { return .waiting }
            switch runStatusRaw {
            case 2, 3, 4: return .inProgress // RUNNING, CANCELING, BUSY
            case 1: return .done             // IDLE
            default: return .done
            }
        }()
        let resolvedSlug: String = {
            if workspaceUri.isEmpty {
                return AntigravityCloudDetector.noProjectDisplayName
            }
            if let label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri), !label.isEmpty {
                return label
            }
            let normalized = AntigravityCloudDetector.normalizeWorkspaceURI(workspaceUri, isCloud: true)
            if let label = AntigravityCloudDetector.extractCloudLocationLabel(normalized), !label.isEmpty {
                return label
            }
            return AntigravityCloudDetector.noProjectDisplayName
        }()
        let title = summaryTitle.isEmpty ? "Untitled Conversation" : summaryTitle
        let stepCount = max(protoStepCount, lastUserInputStepIndex > 0 ? lastUserInputStepIndex + 1 : 0)
        return CascadeSummary(
            cascadeId: trajectoryId,
            title: title,
            projectSlug: resolvedSlug,
            workspaceUri: workspaceUri.isEmpty ? "cloud://\(trajectoryId)" : workspaceUri,
            branchName: branchName,
            status: status,
            stepCount: stepCount,
            currentStepIndex: max(1, stepCount),
            totalSteps: max(1, stepCount),
            updatedAt: updatedAt,
            relativeTimeLabel: "just now",
            statusSubtitle: status == .waiting ? "Needs approval" : (status == .inProgress ? "Running..." : "Completed"),
            isCloud: true,
            originHostName: "Antigravity"
        )
    }

    private static func decodeTimestampMessage(_ data: Data) -> Date? {
        var offset = 0
        var seconds: Int64 = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 1 && wireType == 0, let v = readVarint(from: data, offset: &offset) {
                seconds = Int64(bitPattern: v)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        guard seconds > 1_000_000_000 else { return nil }
        return Date(timeIntervalSince1970: TimeInterval(seconds))
    }

    private static func decodeWorkspaceMetadataMessage(_ data: Data) -> (uri: String, branch: String) {
        var offset = 0
        var folderUri = ""
        var gitRootUri = ""
        var branch = ""
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    folderUri = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (2, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    gitRootUri = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (4, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    branch = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return (folderUri.isEmpty ? gitRootUri : folderUri, branch)
    }

    /// Decodes `google.gca.aicode.v1alpha.ListProjectsResponse` (`projects = 1`, each `ProjectConfig`).
    public static func decodeListProjectsResponse(_ data: Data) -> [ProjectWorkspace] {
        var offset = 0
        var projects: [ProjectWorkspace] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 1 && wireType == 2,
               let sub = readLengthDelimited(from: data, offset: &offset),
               let proj = decodeCloudProjectConfig(sub) {
                projects.append(proj)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return projects
    }

    private static func decodeCloudProjectConfig(_ data: Data) -> ProjectWorkspace? {
        var offset = 0
        var projectId = ""
        var title = ""
        var archived = false
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    projectId = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (2, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    title = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (4, 0):
                if let v = readVarint(from: data, offset: &offset) {
                    archived = (v != 0)
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        guard !projectId.isEmpty, !archived else { return nil }
        let displayName = title.isEmpty ? projectId : title
        return ProjectWorkspace(
            id: projectId,
            name: displayName,
            pathDisplay: "cloud://\(projectId)",
            workspaceUri: "cloud://\(projectId)",
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: "main",
            cloudProjectId: projectId
        )
    }

    /// Encodes `google.gca.aicode.v1alpha.ListTriggersRequest` (`page_size = 1`, `page_token = 2`).
    public static func encodeListTriggersRequest(pageSize: Int = 50, pageToken: String? = nil) -> Data {
        var out = Data()
        if pageSize > 0 {
            appendProtoVarint(&out, field: 1, value: UInt64(pageSize))
        }
        if let pageToken, !pageToken.isEmpty {
            appendProtoString(&out, field: 2, value: pageToken)
        }
        return out
    }

    /// Decodes `google.gca.aicode.v1alpha.ListTriggersResponse` (`triggers = 1`, `next_page_token = 2`).
    public static func decodeListTriggersResponse(
        _ data: Data,
        projectNameById: [String: String] = [:]
    ) -> [AutomationItem] {
        var offset = 0
        var items: [AutomationItem] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 1 && wireType == 2,
               let sub = readLengthDelimited(from: data, offset: &offset),
               let item = decodeRemoteTrigger(sub, projectNameById: projectNameById) {
                items.append(item)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return items
    }

    private static func decodeRemoteTrigger(_ data: Data, projectNameById: [String: String]) -> AutomationItem? {
        var offset = 0
        var triggerId = ""
        var stateRaw = 1
        var displayName = ""
        var prompt = ""
        var workspaceUri = ""
        var summaryText = ""
        var projectId = ""
        var lastFired: Date? = nil
        var lastErrorCid: String? = nil
        var hasError = false

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    triggerId = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (3, 0):
                if let v = readVarint(from: data, offset: &offset) {
                    stateRaw = Int(v)
                }
            case (4, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    displayName = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (5, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    prompt = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (6, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset), workspaceUri.isEmpty {
                    workspaceUri = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (13, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    summaryText = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (15, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    projectId = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            case (19, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    lastFired = decodeTimestampMessage(sub)
                }
            case (23, 0):
                if let v = readVarint(from: data, offset: &offset), v != 0 {
                    hasError = true
                }
            case (25, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    let s = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !s.isEmpty { lastErrorCid = s }
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        guard !triggerId.isEmpty else { return nil }
        let title = !displayName.isEmpty ? displayName : (!summaryText.isEmpty ? summaryText : (!prompt.isEmpty ? String(prompt.prefix(48)) : "Cloud Automation"))
        let isEnabled = (stateRaw == 1 || stateRaw == 5)
        let section: AutomationSectionKind = isEnabled ? .scheduled : .paused
        let slug: String = {
            if !projectId.isEmpty, let name = projectNameById[projectId], !name.isEmpty {
                return name
            }
            if !workspaceUri.isEmpty {
                if let label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri), !label.isEmpty {
                    return label
                }
                let normalized = AntigravityCloudDetector.normalizeWorkspaceURI(workspaceUri, isCloud: true)
                if let label = AntigravityCloudDetector.extractCloudLocationLabel(normalized), !label.isEmpty {
                    return label
                }
            }
            return "Antigravity Cloud"
        }()
        let lastRunText: String = {
            if let lastFired {
                let rel = AutomationScheduleCodec.relativeTimeLabel(
                    from: Int64(lastFired.timeIntervalSince1970 * 1000.0),
                    now: Date()
                )
                return hasError ? "Failed · \(rel)" : "Succeeded · \(rel)"
            }
            return hasError ? "Needs attention" : "Never run"
        }()
        return AutomationItem(
            id: triggerId,
            title: title,
            projectSlug: slug,
            scheduleSummary: summaryText.isEmpty ? "Cloud trigger" : summaryText,
            section: section,
            nextRunText: isEnabled ? "Active (Cloud)" : "Paused",
            lastRunText: lastRunText,
            needsReview: hasError || stateRaw == 5,
            isRunningNow: false,
            descriptionText: summaryText,
            prompt: prompt.isEmpty ? title : prompt,
            cronExpression: "",
            projectId: projectId.isEmpty ? nil : projectId,
            allProjects: projectId.isEmpty && workspaceUri.isEmpty,
            lastRunCascadeId: lastErrorCid,
            lastError: (hasError || stateRaw == 5) ? "Last run reported an error" : nil,
            isEnabled: isEnabled,
            isScheduleBuiltin: true,
            originInstanceUuid: "cloud:aicode"
        )
    }

    public static func encodeRunTriggerRequest(triggerId: String) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: triggerId)
        return out
    }

    public static func encodeDeleteTriggerRequest(triggerId: String) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: triggerId)
        return out
    }

    /// Encodes `google.gca.aicode.v1alpha.StartCascadeRequest`:
    /// `initial_prompt = 2`, `workspace_uris = 4`, `config_overrides (model=1) = 6`, `project_id = 9`, `media = 11`.
    public static func encodeStartCascadeRequest(
        initialPrompt: String? = nil,
        workspaceUris: [String] = [],
        projectId: String? = nil,
        modelProtoName: String? = nil,
        media: [DirectCloudMediaItem] = []
    ) -> Data {
        var out = Data()
        if let initialPrompt, !initialPrompt.isEmpty {
            appendProtoString(&out, field: 2, value: initialPrompt)
        }
        for uri in workspaceUris where !uri.isEmpty {
            appendProtoString(&out, field: 4, value: uri)
        }
        if let modelName = modelProtoName, let modelInt = modelEnumInt(fromProtoName: modelName) {
            var overrides = Data()
            appendProtoVarint(&overrides, field: 1, value: UInt64(modelInt))
            appendProtoBytes(&out, field: 6, value: overrides)
        }
        if let projectId, !projectId.isEmpty {
            appendProtoString(&out, field: 9, value: projectId)
        }
        for m in media {
            appendProtoBytes(&out, field: 11, value: encodeDirectCloudMedia(m))
        }
        return out
    }

    /// Decodes `google.gca.aicode.v1alpha.StartCascadeResponse` (`cascade_id = 1`).
    public static func decodeStartCascadeResponse(_ data: Data) -> String? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 1 && wireType == 2,
               let sub = readLengthDelimited(from: data, offset: &offset) {
                let s = String(decoding: sub, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                if !s.isEmpty { return s }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return nil
    }

    /// Encodes `google.gca.aicode.v1alpha.SendUserCascadeMessageRequest`:
    /// `cascade_id = 1`, `message_text = 2`, `config_overrides (model=1) = 7`, `media = 8`.
    public static func encodeSendUserCascadeMessageRequest(
        cascadeId: String,
        messageText: String,
        modelProtoName: String? = nil,
        media: [DirectCloudMediaItem] = []
    ) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: cascadeId)
        appendProtoString(&out, field: 2, value: messageText)
        if let modelName = modelProtoName, let modelInt = modelEnumInt(fromProtoName: modelName) {
            var overrides = Data()
            appendProtoVarint(&overrides, field: 1, value: UInt64(modelInt))
            appendProtoBytes(&out, field: 7, value: overrides)
        }
        for m in media {
            appendProtoBytes(&out, field: 8, value: encodeDirectCloudMedia(m))
        }
        return out
    }

    /// Decodes `google.gca.aicode.v1alpha.SendUserCascadeMessageResponse` (`cascade_id = 1`).
    public static func decodeSendUserCascadeMessageResponse(_ data: Data) -> String? {
        decodeStartCascadeResponse(data)
    }

    /// Encodes `google.gca.aicode.v1alpha.CancelCascadeRequest` (`cascade_id = 1`, `reason = 2`).
    public static func encodeCancelCascadeRequest(cascadeId: String, reason: String? = nil) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: cascadeId)
        if let reason, !reason.isEmpty {
            appendProtoString(&out, field: 2, value: reason)
        }
        return out
    }

    private static func decodeSingleStep(_ data: Data, cascadeId: String, defaultIndex: Int) -> CascadeStep? {
        var offset = 0
        var rawType: Int = 0
        var stepType: CortexStepType = .unspecified
        var stepStatus: CortexStepStatus = .unspecified
        var createdAt: Date = Date()

        var userInputText: String?
        var attachedMentions: [String] = []
        var recordedMode: CascadeExecutionMode?
        var recordedModelId: String?

        var plannerPayload: PlannerResponsePayload?
        var taskBoundaryPayload: TaskBoundaryPayload?
        var runCommandPayload: RunCommandPayload?
        var codeActionPayload: CodeActionPayload?
        var viewFilePayload: ViewFilePayload?
        var searchPayload: SearchPayload?
        var errorMessagePayload: ErrorMessagePayload?
        var requestedInteraction: RequestedInteraction?
        var subagentPayload: SubagentPayload?
        var dynamicWorkflowPayload: DynamicWorkflowPayload?
        var swarmBoardPayload: SwarmBoardPayload?
        var mcpToolCallPayload: McpToolCallPayload?
        var unknownPayloadSummary: String? = nil

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            switch (fieldNumber, wireType) {
            case (1, 0): // CortexStepType
                if let raw = readVarint(from: data, offset: &offset) {
                    rawType = Int(raw)
                    stepType = decodeStepType(rawType)
                }
            case (4, 0): // CortexStepStatus
                if let raw = readVarint(from: data, offset: &offset) {
                    stepStatus = decodeStepStatus(Int(raw))
                }
            case (5, 2): // CortexStepMetadata (field 1 = created_at Timestamp)
                if let nested = readLengthDelimited(from: data, offset: &offset),
                   let ts = extractTimestampField(nested, targetField: 1) {
                    createdAt = ts
                }
            case (10, 2), (23, 2), (98, 2): // code_action (10), write_to_file (23), file_change (98)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let uri = nonEmpty(extractStringField(nested, targetField: 1))
                        ?? nonEmpty(extractNestedStringField(nested, outerField: 1, innerField: 1))
                        ?? "workspace/file"
                    let desc = nonEmpty(extractStringField(nested, targetField: 4))
                        ?? nonEmpty(extractStringField(nested, targetField: 2))
                        ?? "Modified file"
                    let lowerUri = uri.lowercased()
                    let isArtifact = lowerUri.contains("/.gemini/") || lowerUri.contains("/brain/")
                    var capturedContent: String? = nil
                    if ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri) || isArtifact {
                        // Look for written content in common code_action / write_to_file / create_file fields (capped at 512 KB)
                        let candidates: [String?] = [
                            extractStringField(nested, targetField: 2),
                            extractStringField(nested, targetField: 3),
                            extractNestedStringField(nested, outerField: 1, innerField: 2),
                            extractNestedStringField(nested, outerField: 1, innerField: 3),
                            extractNestedStringField(nested, outerField: 2, innerField: 2)
                        ]
                        for cand in candidates {
                            if let c = cand, c.utf8.count <= 524_288, Self.looksLikeArtifactDocument(c, forURI: uri) {
                                capturedContent = c
                                break
                            }
                        }
                    }
                    codeActionPayload = CodeActionPayload(
                        targetFileUri: uri,
                        description: desc,
                        additions: 0,
                        deletions: 0,
                        isArtifactFile: isArtifact,
                        fileContent: capturedContent
                    )
                    if stepType == .unspecified { stepType = .codeAction }
                }
            case (13, 2), (34, 2), (42, 2), (85, 2): // grep_search (13), find (34), search_web (42), code_search (85)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let q = nonEmpty(extractStringField(nested, targetField: 3))
                        ?? nonEmpty(extractStringField(nested, targetField: 1))
                        ?? nonEmpty(extractStringField(nested, targetField: 2))
                        ?? "search"
                    let scope = nonEmpty(extractStringField(nested, targetField: 1)) ?? "workspace"
                    searchPayload = SearchPayload(query: q, scopeDirectory: scope, matchCount: 0)
                    if stepType == .unspecified { stepType = .search }
                }
            case (14, 2), (22, 2), (58, 2): // view_file (14), view_code_item (22), view_file_outline (58)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let uri = nonEmpty(extractStringField(nested, targetField: 1)) {
                        viewFilePayload = ViewFilePayload(fileUri: uri)
                        if stepType == .unspecified { stepType = .viewFile }
                    }
                }
            case (15, 2): // list_directory (15)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let uri = nonEmpty(extractStringField(nested, targetField: 1)) {
                        viewFilePayload = ViewFilePayload(fileUri: uri)
                        if stepType == .unspecified { stepType = .listDirectory }
                    }
                }
            case (19, 2): // CortexStepUserInput
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let parsed = decodeUserInput(nested)
                    userInputText = parsed.text
                    attachedMentions = parsed.mentions
                    recordedMode = parsed.mode
                    recordedModelId = parsed.modelId
                    if stepType == .unspecified { stepType = .userInput }
                }
            case (20, 2): // CortexStepPlannerResponse
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    plannerPayload = decodePlannerResponse(nested)
                    if stepType == .unspecified { stepType = .plannerResponse }
                }
            case (24, 2): // CortexStepErrorMessage
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    errorMessagePayload = decodeErrorMessage(nested)
                    stepType = .errorMessage
                    stepStatus = .error
                }
            case (28, 2): // CortexStepRunCommand
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    runCommandPayload = decodeRunCommand(nested, fallbackStepIndex: defaultIndex)
                    if stepType == .unspecified { stepType = .runCommand }
                }
            case (56, 2): // RequestedInteraction oneof
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    requestedInteraction = decodeRequestedInteraction(nested, hintStepType: stepType)
                    if requestedInteraction?.kind == .runCommand,
                       let spec = requestedInteraction?.runCommand {
                        if runCommandPayload == nil {
                            runCommandPayload = RunCommandPayload(
                                commandId: "cmd-\(defaultIndex)",
                                commandLine: spec.proposedCommandLine,
                                proposedCommandLine: spec.proposedCommandLine,
                                cwd: spec.cwd
                            )
                        } else if runCommandPayload?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == true,
                                  !spec.proposedCommandLine.isEmpty {
                            runCommandPayload?.commandLine = spec.proposedCommandLine
                            runCommandPayload?.proposedCommandLine = spec.proposedCommandLine
                        }
                    }
                }
            case (93, 2): // CortexStepTaskBoundary
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let tName = nonEmpty(extractStringField(nested, targetField: 1)) ?? "Task Progress"
                    let tStatus = nonEmpty(extractStringField(nested, targetField: 2)) ?? ""
                    let tSummary = nonEmpty(extractStringField(nested, targetField: 3)) ?? tStatus
                    taskBoundaryPayload = TaskBoundaryPayload(
                        taskName: tName,
                        taskStatus: tStatus,
                        taskSummary: tSummary,
                        completedCount: 0,
                        totalCount: 0,
                        elapsedLabel: ""
                    )
                    stepType = .taskBoundary
                }
            case (94, 2): // CortexStepNotifyUser
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let reviewUris = extractRepeatedStringField(nested, targetField: 1)
                    let content = nonEmpty(extractStringField(nested, targetField: 2)) ?? ""
                    if !content.isEmpty || !reviewUris.isEmpty {
                        plannerPayload = PlannerResponsePayload(
                            response: content.isEmpty ? "Ready for review." : content,
                            referencedFiles: reviewUris
                        )
                        stepType = .notifyUser
                    }
                }
            case (130, 2): // SubagentInvocation
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let subId = nonEmpty(extractStringField(nested, targetField: 1)) ?? "sub-\(defaultIndex)"
                    let role = nonEmpty(extractStringField(nested, targetField: 2)) ?? "Subagent"
                    let typeName = nonEmpty(extractStringField(nested, targetField: 3)) ?? "self"
                    let summary = nonEmpty(extractStringField(nested, targetField: 4)) ?? ""
                    let modelLbl = nonEmpty(extractStringField(nested, targetField: 5)) ?? "Gemini 4 Hydrogen"
                    let waitingTitle = nonEmpty(extractStringField(nested, targetField: 6))
                    subagentPayload = SubagentPayload(
                        subagentId: subId,
                        role: role,
                        typeName: typeName,
                        modelLabel: modelLbl,
                        status: stepStatus == .done ? .done : (stepStatus == .error ? .error : .inProgress),
                        summary: summary,
                        waitingApprovalTitle: waitingTitle
                    )
                    stepType = .subagentInvocation
                }
            case (131, 2): // DynamicWorkflow
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let wfId = nonEmpty(extractStringField(nested, targetField: 1)) ?? "wf-\(defaultIndex)"
                    let desc = nonEmpty(extractStringField(nested, targetField: 2)) ?? "Dynamic Workflow"
                    let script = nonEmpty(extractStringField(nested, targetField: 3)) ?? ""
                    let phaseNames = extractRepeatedStringField(nested, targetField: 4)
                    let phases = phaseNames.enumerated().map { idx, name in
                        WorkflowPhaseItem(id: "phase-\(idx)", name: name, isCompleted: false)
                    }
                    dynamicWorkflowPayload = DynamicWorkflowPayload(
                        workflowId: wfId,
                        description: desc,
                        pythonScript: script,
                        currentPhase: phaseNames.first ?? "Phase 1",
                        completedAgents: 0,
                        totalAgents: max(1, phaseNames.count),
                        phases: phases
                    )
                    stepType = .dynamicWorkflow
                }
            case (132, 2): // SwarmBoard
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let swId = nonEmpty(extractStringField(nested, targetField: 1)) ?? "swarm-\(defaultIndex)"
                    let title = nonEmpty(extractStringField(nested, targetField: 2)) ?? "Swarm Team"
                    let memberNames = extractRepeatedStringField(nested, targetField: 3)
                    let members = memberNames.map { name in
                        SwarmMemberItem(name: name, role: "Specialist", status: .inProgress)
                    }
                    swarmBoardPayload = SwarmBoardPayload(swarmId: swId, title: title, members: members, posts: [])
                    stepType = .swarmBoard
                }
            case (133, 2): // McpToolCall
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let server = nonEmpty(extractStringField(nested, targetField: 1)) ?? "mcp"
                    let tool = nonEmpty(extractStringField(nested, targetField: 2)) ?? "call"
                    let args = nonEmpty(extractStringField(nested, targetField: 3)) ?? "{}"
                    let out = nonEmpty(extractStringField(nested, targetField: 4))
                    let plugin = nonEmpty(extractStringField(nested, targetField: 5))
                    mcpToolCallPayload = McpToolCallPayload(
                        serverName: server,
                        toolName: tool,
                        pluginName: plugin,
                        argumentsPreview: args,
                        resultPreview: out,
                        isError: stepStatus == .error
                    )
                    stepType = .mcpToolCall
                }
            default:
                if wireType == 2 {
                    if let nested = readLengthDelimited(from: data, offset: &offset),
                       unknownPayloadSummary == nil,
                       fieldNumber > 6 {
                        unknownPayloadSummary = extractReadableSummaryFromUnknownSubmessage(nested)
                    }
                } else {
                    skipField(wireType: wireType, data: data, offset: &offset)
                }
            }
        }

        // Legacy mock_language_server compatibility: rawType 17 with no error payload stays .generateImage
        if rawType == 17 && errorMessagePayload == nil && plannerPayload == nil {
            stepType = .generateImage
        }
        if (stepType == .plannerResponse || stepType == .notifyUser)
            && plannerPayload == nil
            && (stepStatus == .inProgress || stepStatus == .pending) {
            plannerPayload = PlannerResponsePayload(response: "")
        }

        let rawTypeName: String? = (stepType == .unspecified && rawType > 0)
            ? "STEP_TYPE_\(rawType)"
            : nil
        let fallbackSummary: String? = (stepType == .unspecified && plannerPayload == nil)
            ? unknownPayloadSummary
            : nil

        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: defaultIndex,
            type: stepType,
            status: stepStatus,
            createdAt: createdAt,
            userInput: userInputText,
            attachedMentions: attachedMentions,
            plannerResponse: plannerPayload,
            taskBoundary: taskBoundaryPayload,
            runCommand: runCommandPayload,
            codeAction: codeActionPayload,
            viewFile: viewFilePayload,
            search: searchPayload,
            errorMessage: errorMessagePayload,
            requestedInteraction: requestedInteraction,
            recordedExecutionMode: recordedMode,
            recordedModelId: recordedModelId,
            subagent: subagentPayload,
            dynamicWorkflow: dynamicWorkflowPayload,
            swarmBoard: swarmBoardPayload,
            mcpToolCall: mcpToolCallPayload,
            rawTypeName: rawTypeName,
            fallbackSummary: fallbackSummary
        )
    }

    private static func decodeUserInput(_ data: Data) -> (
        text: String?,
        mentions: [String],
        mode: CascadeExecutionMode?,
        modelId: String?
    ) {
        var offset = 0
        var queryText: String?
        var userResponseText: String?
        var itemTexts: [String] = []
        var mentions: [String] = []
        var recordedMode: CascadeExecutionMode?
        var recordedModelId: String?

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            switch (fieldNumber, wireType) {
            case (1, 2): // query
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = nonEmpty(String(data: bytes, encoding: .utf8)) {
                    queryText = s
                }
            case (2, 2): // user_response
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = nonEmpty(String(data: bytes, encoding: .utf8)) {
                    userResponseText = s
                }
            case (3, 2): // repeated TextOrScopeItem items (field 1 = text, field 2 = item)
                if let itemData = readLengthDelimited(from: data, offset: &offset) {
                    if let t = nonEmpty(extractStringField(itemData, targetField: 1)) {
                        itemTexts.append(t)
                    }
                    if let scopeData = extractMessageField(itemData, targetField: 2),
                       let fileData = extractMessageField(scopeData, targetField: 1),
                       let fileUri = nonEmpty(extractStringField(fileData, targetField: 1)) {
                        let name = URL(string: fileUri)?.lastPathComponent ?? (fileUri as NSString).lastPathComponent
                        if !name.isEmpty {
                            mentions.append("@\(name)")
                        }
                    }
                }
            case (12, 2), (13, 2): // user_config (12) or last_user_config (13): CascadeConfig
                if let cfgData = readLengthDelimited(from: data, offset: &offset) {
                    let parsedCfg = decodeCascadeConfig(cfgData)
                    if let m = parsedCfg.mode { recordedMode = m }
                    if let mid = parsedCfg.modelId { recordedModelId = mid }
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        let joinedItems = nonEmpty(itemTexts.joined(separator: "\n"))
        let resolvedText = userResponseText ?? joinedItems ?? queryText
        return (resolvedText, mentions, recordedMode, recordedModelId)
    }

    private static func decodeCascadeConfig(_ data: Data) -> (mode: CascadeExecutionMode?, modelId: String?) {
        // CascadeConfig.planner_config = field 1
        guard let plannerData = extractMessageField(data, targetField: 1) else {
            return (nil, nil)
        }
        var mode: CascadeExecutionMode?
        var modelId: String?

        // CascadePlannerConfig.conversational = field 2 -> agentic_mode = field 14 (bool)
        if let convData = extractMessageField(plannerData, targetField: 2) {
            if let agenticVal = extractVarintField(convData, targetField: 14) {
                mode = (agenticVal != 0) ? .planning : .fast
            } else {
                // Present conversational block with omitted proto3 false default (`agentic_mode = false`) -> Fast
                mode = .fast
            }
        }

        // CascadePlannerConfig.requested_model = field 15 (ModelOrAlias: field 1 = model varint, field 2 = alias varint/string)
        if let reqModelData = extractMessageField(plannerData, targetField: 15) {
            if let modelInt = extractVarintField(reqModelData, targetField: 1),
               let enumName = modelEnumName(fromProtoInt: Int(modelInt)) {
                modelId = enumName
            } else if let aliasStr = nonEmpty(extractStringField(reqModelData, targetField: 2)) {
                modelId = aliasStr
            }
        }

        // Fallback: CascadePlannerConfig.plan_model = field 1 (used by Cloud Remote Agents)
        if modelId == nil,
           let planModelInt = extractVarintField(plannerData, targetField: 1),
           let enumName = modelEnumName(fromProtoInt: Int(planModelInt)) {
            modelId = enumName
        }

        return (mode, modelId)
    }

    private static func decodePlannerResponse(_ data: Data) -> PlannerResponsePayload? {
        var offset = 0
        var responseText: String?
        var modifiedResponseText: String?
        var thinkingText: String?
        var durationSeconds: Double?

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)

            switch (fieldNumber, wireType) {
            case (1, 2): // response
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = nonEmpty(String(data: bytes, encoding: .utf8)) {
                    responseText = s
                }
            case (3, 2): // thinking
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = nonEmpty(String(data: bytes, encoding: .utf8)) {
                    thinkingText = s
                }
            case (8, 2): // modified_response
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = nonEmpty(String(data: bytes, encoding: .utf8)) {
                    modifiedResponseText = s
                }
            case (11, 2): // thinking_duration (google.protobuf.Duration: seconds=1, nanos=2)
                if let durData = readLengthDelimited(from: data, offset: &offset) {
                    let secs = Double(extractVarintField(durData, targetField: 1) ?? 0)
                    let nanos = Double(extractVarintField(durData, targetField: 2) ?? 0) / 1_000_000_000.0
                    let total = secs + nanos
                    if total > 0 {
                        durationSeconds = total
                    }
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        let finalResponse = modifiedResponseText ?? responseText ?? ""
        if finalResponse.isEmpty && thinkingText == nil {
            return nil
        }
        return PlannerResponsePayload(
            response: finalResponse,
            thinking: thinkingText,
            thinkingDurationSeconds: durationSeconds
        )
    }

    private static func decodeRunCommand(_ data: Data, fallbackStepIndex: Int) -> RunCommandPayload {
        let cmdLine = nonEmpty(extractStringField(data, targetField: 23)) // command_line
            ?? nonEmpty(extractStringField(data, targetField: 25))        // proposed_command_line
            ?? nonEmpty(extractStringField(data, targetField: 1))         // command
            ?? ""
        let proposed = nonEmpty(extractStringField(data, targetField: 25)) ?? cmdLine
        let cwd = nonEmpty(extractStringField(data, targetField: 2)) ?? ""
        let cmdId = nonEmpty(extractStringField(data, targetField: 13)) ?? "cmd-\(fallbackStepIndex)"
        let exitCodeRaw = extractVarintField(data, targetField: 6)
        let exitCode = exitCodeRaw.map { Int(Int32(truncatingIfNeeded: $0)) }
        let stdout = nonEmpty(extractStringField(data, targetField: 4))
            ?? nonEmpty(extractStringField(data, targetField: 7))
            ?? nonEmpty(extractNestedStringField(data, outerField: 21, innerField: 1))
            ?? ""
        let stderr = nonEmpty(extractStringField(data, targetField: 5))
            ?? nonEmpty(extractStringField(data, targetField: 8))
            ?? ""
        let combined = [stdout, stderr].filter { !$0.isEmpty }.joined(separator: "\n")

        return RunCommandPayload(
            commandId: cmdId,
            commandLine: cmdLine,
            proposedCommandLine: proposed,
            cwd: cwd,
            exitCode: exitCode,
            outputPreview: String(combined.prefix(2000))
        )
    }

    private static func decodeRequestedInteraction(_ data: Data, hintStepType: CortexStepType) -> RequestedInteraction? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard wireType == 2, let nested = readLengthDelimited(from: data, offset: &offset) else {
                skipField(wireType: wireType, data: data, offset: &offset)
                continue
            }
            switch fieldNumber {
            case 2:
                return RequestedInteraction(kind: .deploy)
            case 3: // CascadeRunCommandInteractionSpec
                let cmd = nonEmpty(extractStringField(nested, targetField: 2))
                    ?? nonEmpty(extractStringField(nested, targetField: 1))
                    ?? ""
                let cwd = nonEmpty(extractStringField(nested, targetField: 1)) ?? "/workspace"
                return RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(
                        proposedCommandLine: cmd.isEmpty ? cwd : cmd,
                        cwd: cwd
                    )
                )
            case 4, 10: // OpenBrowserUrl / ExecuteUrlInteractionSpec
                let url = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                let domain = nonEmpty(extractStringField(nested, targetField: 2))
                    ?? URL(string: url)?.host
                    ?? url
                let isRedirect = (extractVarintField(nested, targetField: 3) ?? 0) != 0
                return RequestedInteraction(
                    kind: .executeUrl,
                    executeUrl: ExecuteUrlInteractionSpec(url: url, domain: domain, isRedirect: isRedirect)
                )
            case 5: // RunExtensionCode
                let summary = nonEmpty(extractStringField(nested, targetField: 1))
                    ?? nonEmpty(extractStringField(nested, targetField: 2))
                return RequestedInteraction(
                    kind: .runExtensionCode,
                    rawMemberKey: "runExtensionCode",
                    rawSummary: summary
                )
            case 6: // ExecuteBrowserJavascript
                let summary = nonEmpty(extractStringField(nested, targetField: 1))
                return RequestedInteraction(
                    kind: .executeBrowserJavascript,
                    rawMemberKey: "executeBrowserJavascript",
                    rawSummary: summary
                )
            case 7: // CaptureBrowserScreenshot
                return RequestedInteraction(
                    kind: .captureBrowserScreenshot,
                    rawMemberKey: "captureBrowserScreenshot",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 8: // ClickBrowserPixel
                return RequestedInteraction(
                    kind: .clickBrowserPixel,
                    rawMemberKey: "clickBrowserPixel",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 9: // BrowserAction
                let url = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                return RequestedInteraction(
                    kind: .browserAction,
                    executeUrl: url.isEmpty ? nil : ExecuteUrlInteractionSpec(
                        url: url,
                        domain: URL(string: url)?.host ?? url
                    ),
                    rawMemberKey: "browserAction",
                    rawSummary: nonEmpty(url) ?? nonEmpty(extractStringField(nested, targetField: 2))
                )
            case 11: // ConfirmBrowserSetup
                return RequestedInteraction(
                    kind: .confirmBrowserSetup,
                    rawMemberKey: "confirmBrowserSetup",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 12: // SendCommandInput
                let input = nonEmpty(extractStringField(nested, targetField: 2))
                    ?? nonEmpty(extractStringField(nested, targetField: 1))
                return RequestedInteraction(
                    kind: .sendCommandInput,
                    rawMemberKey: "sendCommandInput",
                    rawSummary: input
                )
            case 13: // ReadUrlContent
                let url = nonEmpty(extractStringField(nested, targetField: 1))
                return RequestedInteraction(
                    kind: .readUrlContent,
                    rawMemberKey: "readUrlContent",
                    rawSummary: url
                )
            case 18: // McpInteractionSpec
                let serverName = nonEmpty(extractStringField(nested, targetField: 1)) ?? "mcp-server"
                let toolName = nonEmpty(extractStringField(nested, targetField: 2)) ?? "invoke_tool"
                let pluginName = nonEmpty(extractStringField(nested, targetField: 3))
                return RequestedInteraction(
                    kind: .mcp,
                    mcpServerName: serverName,
                    mcpToolName: toolName,
                    pluginName: pluginName,
                    rawMemberKey: "mcp"
                )
            case 19: // FilePermissionInteractionSpec
                let uri = extractStringField(nested, targetField: 1) ?? ""
                let isDir = (extractVarintField(nested, targetField: 2) ?? 0) != 0
                let reason = nonEmpty(extractStringField(nested, targetField: 3))
                return RequestedInteraction(
                    kind: .filePermission,
                    filePermission: FilePermissionInteractionSpec(
                        absolutePathUri: uri,
                        isDirectory: isDir,
                        blockReason: reason
                    ),
                    rawMemberKey: "filePermission"
                )
            case 20: // ElicitationInteractionSpec
                let q = nonEmpty(extractStringField(nested, targetField: 1)) ?? "Input required"
                let opts = extractRepeatedStringField(nested, targetField: 2)
                return RequestedInteraction(
                    kind: .elicitation,
                    askQuestion: AskQuestionInteractionSpec(question: q, options: opts, isMultiSelect: false),
                    rawMemberKey: "elicitation",
                    rawSummary: q
                )
            case 21: // PermissionInteractionSpec (action=1, target/pattern=2, reason=3, pluginName=4, persistType=5)
                let action = nonEmpty(extractStringField(nested, targetField: 1)) ?? "read"
                let pattern = nonEmpty(extractStringField(nested, targetField: 2))
                let reason = nonEmpty(extractStringField(nested, targetField: 3))
                let plugin = nonEmpty(extractStringField(nested, targetField: 4))
                let persistRaw = Int(extractVarintField(nested, targetField: 5) ?? 1)
                let persistType = PersistSuggestionType(rawValue: persistRaw) ?? .suggested
                return RequestedInteraction(
                    kind: .permission,
                    permission: PermissionInteractionSpec(
                        action: action,
                        target: pattern ?? "*",
                        suggestedPersistPattern: pattern,
                        persistSuggestionType: persistType,
                        reason: reason,
                        pluginName: plugin
                    ),
                    pluginName: plugin,
                    rawMemberKey: "permission"
                )
            case 22, 24: // AskQuestionInteractionSpec (22 real, 24 mock_language_server)
                let q = extractStringField(nested, targetField: 1) ?? "Clarification needed"
                let opts = extractRepeatedStringField(nested, targetField: 2)
                let multi = (extractVarintField(nested, targetField: 3) ?? 0) != 0
                return RequestedInteraction(
                    kind: .askQuestion,
                    askQuestion: AskQuestionInteractionSpec(question: q, options: opts, isMultiSelect: multi),
                    rawMemberKey: "askQuestion"
                )
            case 23: // ApprovalInteractionSpec (23 real) or mock_language_server runCommand (when stepType == .runCommand)
                if hintStepType == .runCommand,
                   let cmd = nonEmpty(extractStringField(nested, targetField: 1)) {
                    return RequestedInteraction(
                        kind: .runCommand,
                        runCommand: RunCommandInteractionSpec(proposedCommandLine: cmd, cwd: "/workspace")
                    )
                }
                let summary = nonEmpty(extractStringField(nested, targetField: 1))
                    ?? nonEmpty(extractStringField(nested, targetField: 2))
                return RequestedInteraction(
                    kind: .approvalInteraction,
                    rawMemberKey: "approvalInteraction",
                    rawSummary: summary
                )
            case 25: // DownloadUrlInteractionSpec
                let url = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                let origin = nonEmpty(extractStringField(nested, targetField: 2)) ?? (URL(string: url)?.host ?? "unknown")
                let fileName = nonEmpty(extractStringField(nested, targetField: 3)) ?? (URL(string: url)?.lastPathComponent ?? "download.bin")
                let mime = nonEmpty(extractStringField(nested, targetField: 4)) ?? "application/octet-stream"
                let dest = nonEmpty(extractStringField(nested, targetField: 5)) ?? "~/Downloads"
                return RequestedInteraction(
                    kind: .downloadUrl,
                    downloadUrl: DownloadUrlInteractionSpec(
                        url: url,
                        origin: origin,
                        fileName: fileName,
                        mimeType: mime,
                        destinationFolder: dest
                    ),
                    rawMemberKey: "downloadUrl"
                )
            case 26: // BrowserUploadInteractionSpec
                let origin = nonEmpty(extractStringField(nested, targetField: 1)) ?? "https://app.example.com"
                let files = extractRepeatedStringField(nested, targetField: 2)
                return RequestedInteraction(
                    kind: .browserUpload,
                    browserUpload: BrowserUploadInteractionSpec(origin: origin, fileNames: files),
                    rawMemberKey: "browserUpload"
                )
            case 27: // WorkflowScriptInteractionSpec
                let title = nonEmpty(extractStringField(nested, targetField: 1)) ?? "Dynamic Workflow"
                let script = nonEmpty(extractStringField(nested, targetField: 2)) ?? ""
                let phases = extractRepeatedStringField(nested, targetField: 3)
                return RequestedInteraction(
                    kind: .workflowScript,
                    workflowScript: WorkflowScriptInteractionSpec(title: title, pythonScript: script, phaseNames: phases),
                    rawMemberKey: "workflowScript"
                )
            default:
                let summary = extractReadableSummaryFromUnknownSubmessage(nested)
                    ?? nonEmpty(extractStringField(nested, targetField: 1))
                    ?? nonEmpty(extractStringField(nested, targetField: 2))
                return RequestedInteraction(
                    kind: .approvalInteraction,
                    rawMemberKey: nil,
                    rawSummary: summary,
                    isUnrecognizedWireMember: true,
                    rawWireFieldNumber: fieldNumber
                )
            }
        }
        return nil
    }

    private static func nonEmpty(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        return value
    }

    private static func decodeErrorMessage(_ data: Data) -> ErrorMessagePayload {
        if let field1 = extractMessageField(data, targetField: 1), !field1.isEmpty {
            let nestedStrings = extractOrderedReadableStrings(field1)
            if let primary = nestedStrings.first {
                let detail = nestedStrings.dropFirst().first { $0 != primary }
                return ErrorMessagePayload(message: primary, detail: detail)
            }
            if let direct = nonEmpty(String(data: field1, encoding: .utf8)),
               isHumanReadableText(direct) {
                return ErrorMessagePayload(message: direct)
            }
        }
        let topStrings = extractOrderedReadableStrings(data)
        if let primary = topStrings.first {
            let detail = topStrings.dropFirst().first { $0 != primary }
            return ErrorMessagePayload(message: primary, detail: detail)
        }
        return ErrorMessagePayload(message: extractReadableSummaryFromUnknownSubmessage(data) ?? "")
    }

    /// Parses `data` strictly as a protobuf submessage and returns ordered human-readable strings
    /// from length-delimited fields (`1...12`). Returns `[]` if `data` is not valid protobuf wire data.
    private static func extractOrderedReadableStrings(_ data: Data) -> [String] {
        guard !data.isEmpty, data.count <= 65_536 else { return [] }
        var offset = 0
        var found: [(Int, String)] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { return [] }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { return [] }
            switch wireType {
            case 0:
                guard readVarint(from: data, offset: &offset) != nil else { return [] }
            case 1:
                guard offset + 8 <= data.count else { return [] }
                offset += 8
            case 2:
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return [] }
                if (1...12).contains(fieldNumber), !bytes.isEmpty,
                   let candidate = nonEmpty(String(data: bytes, encoding: .utf8)),
                   isHumanReadableText(candidate) {
                    found.append((fieldNumber, candidate))
                }
            case 5:
                guard offset + 4 <= data.count else { return [] }
                offset += 4
            default:
                return []
            }
        }
        var seen: Set<String> = []
        return found
            .sorted { $0.0 < $1.0 }
            .map(\.1)
            .filter { seen.insert($0).inserted }
    }

    /// Safely extracts the first short printable UTF-8 string from an unknown Protobuf submessage
    /// (fields 1..8, plus 1 nested submessage level) so future Desktop step/interaction types display
    /// meaningful context instead of vanishing.
    private static func extractReadableSummaryFromUnknownSubmessage(_ data: Data, depth: Int = 1) -> String? {
        guard !data.isEmpty, data.count <= 65_536 else { return nil }
        for field in 1...8 {
            guard let bytes = extractMessageField(data, targetField: field) else { continue }
            if let candidate = nonEmpty(String(data: bytes, encoding: .utf8)),
               isHumanReadableText(candidate) {
                return candidate.count > 240 ? String(candidate.prefix(240)) : candidate
            }
            if depth > 0, let nested = extractReadableSummaryFromUnknownSubmessage(bytes, depth: depth - 1) {
                return nested
            }
        }
        if let direct = nonEmpty(String(data: data, encoding: .utf8)),
           isHumanReadableText(direct) {
            return direct.count > 240 ? String(direct.prefix(240)) : direct
        }
        return nil
    }

    private static func isHumanReadableText(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return false }
        var controlCount = 0
        for scalar in trimmed.unicodeScalars {
            if scalar.value < 0x20 && scalar != "\n" && scalar != "\r" && scalar != "\t" {
                controlCount += 1
            } else if scalar.value == 0x7F || scalar.value == 0xFFFD {
                controlCount += 1
            }
        }
        return controlCount == 0
    }

    private static func looksLikeArtifactDocument(_ content: String, forURI uri: String) -> Bool {
        let trimmed = content.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 16 else { return false }
        let lowerURI = ResolvedEmbedResource.normalizePath(uri).lowercased()
        let lowerBody = trimmed.lowercased()
        if lowerURI.hasSuffix(".html") || lowerURI.hasSuffix(".htm") {
            return lowerBody.contains("<html")
                || lowerBody.contains("<!doctype")
                || lowerBody.contains("<div")
                || lowerBody.contains("<svg")
                || lowerBody.contains("<style")
                || lowerBody.contains("<script")
        }
        if lowerURI.hasSuffix(".svg") {
            return lowerBody.contains("<svg")
        }
        if lowerURI.hasSuffix(".json") {
            return trimmed.hasPrefix("{") || trimmed.hasPrefix("[")
        }
        return trimmed.contains("\n") || trimmed.count >= 48
    }

    private static func readLengthDelimited(from data: Data, offset: inout Int) -> Data? {
        guard let length = readVarint(from: data, offset: &offset) else { return nil }
        let len = Int(length)
        guard offset + len <= data.count else { return nil }
        let slice = data.subdata(in: (data.startIndex + offset)..<(data.startIndex + offset + len))
        offset += len
        return slice
    }

    private static func extractMessageField(_ data: Data, targetField: Int) -> Data? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                return readLengthDelimited(from: data, offset: &offset)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return nil
    }

    private static func extractVarintField(_ data: Data, targetField: Int) -> UInt64? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 0 {
                return readVarint(from: data, offset: &offset)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return nil
    }

    private static func extractTimestampField(_ data: Data, targetField: Int) -> Date? {
        guard let tsData = extractMessageField(data, targetField: targetField),
              let secs = extractVarintField(tsData, targetField: 1) else {
            return nil
        }
        let nanos = extractVarintField(tsData, targetField: 2) ?? 0
        let epoch = TimeInterval(Int64(bitPattern: secs)) + (TimeInterval(nanos) / 1_000_000_000.0)
        guard epoch > 946_684_800 else { return nil }
        return Date(timeIntervalSince1970: epoch)
    }

    private static func extractNestedStringField(_ data: Data, outerField: Int, innerField: Int) -> String? {
        guard let nested = extractMessageField(data, targetField: outerField) else { return nil }
        return extractStringField(nested, targetField: innerField)
    }

    private static func extractStringField(_ data: Data, targetField: Int) -> String? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                return String(data: bytes, encoding: .utf8)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return nil
    }

    private static func extractRepeatedStringField(_ data: Data, targetField: Int) -> [String] {
        var offset = 0
        var results: [String] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = String(data: bytes, encoding: .utf8),
                   !s.isEmpty {
                    results.append(s)
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return results
    }

    private static func skipField(wireType: Int, data: Data, offset: inout Int) {
        switch wireType {
        case 0:
            _ = readVarint(from: data, offset: &offset)
        case 1:
            offset = min(data.count, offset + 8)
        case 2:
            if let len = readVarint(from: data, offset: &offset) {
                offset = min(data.count, offset + Int(len))
            }
        case 5:
            offset = min(data.count, offset + 4)
        default:
            offset = data.count
        }
    }
}
