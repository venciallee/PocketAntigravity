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
        case 132: return .generic                 // Antigravity 2.0 unified generic tool step; synthetic SwarmBoard on field 132 upgrades explicitly
        case 133: return .mcpToolCall             // MCP_TOOL_CALL
        case 134: return .backgroundTask          // BACKGROUND_TASK
        case 135: return .sideQuestion            // SIDE_QUESTION
        case 137: return .unspecified             // internal-only rawValue; upstream GENERIC wire IDs are decoded via 132 or learned via JSON
        default:
            return CortexStepType(rawValue: raw) ?? .unspecified
        }
    }

    /// Maps upstream `exa.codeium_common_pb.Model` integer enum values to proto enum names.
    public static func modelEnumName(fromProtoInt raw: Int) -> String? {
        guard raw > 0 else { return nil }
        if raw >= 1000 && raw <= 3000 {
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
           num >= 0 && num <= 2000 {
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

    public static func modelEnumNumber(for rawModelId: String) -> Int? {
        modelEnumInt(fromProtoName: rawModelId)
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
        public let runStatus: CortexStepStatus?
        public let fullyIdle: Bool

        public init(
            conversationId: String,
            steps: [CascadeStep],
            totalLength: Int?,
            nextPageToken: String,
            resumeToken: String,
            sawMainTrajectory: Bool,
            runStatus: CortexStepStatus? = nil,
            fullyIdle: Bool = false
        ) {
            self.conversationId = conversationId
            self.steps = steps
            self.totalLength = totalLength
            self.nextPageToken = nextPageToken
            self.resumeToken = resumeToken
            self.sawMainTrajectory = sawMainTrajectory
            self.runStatus = runStatus
            self.fullyIdle = fullyIdle
        }
    }

    public struct DecodedAgentStateUpdate: Sendable {
        public let conversationId: String
        public let steps: [CascadeStep]
        public let totalLength: Int?
        public let sawMainTrajectory: Bool
        public let runStatus: CortexStepStatus?
        public let fullyIdle: Bool

        public init(
            conversationId: String,
            steps: [CascadeStep],
            totalLength: Int?,
            sawMainTrajectory: Bool,
            runStatus: CortexStepStatus?,
            fullyIdle: Bool
        ) {
            self.conversationId = conversationId
            self.steps = steps
            self.totalLength = totalLength
            self.sawMainTrajectory = sawMainTrajectory
            self.runStatus = runStatus
            self.fullyIdle = fullyIdle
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
        var runStatus: CortexStepStatus? = nil
        var fullyIdle = false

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
                    let parsed = decodeAgentStateUpdate(updateBytes, cascadeId: cascadeId)
                    if parsed.sawMainTrajectory {
                        sawMainTrajectory = true
                    }
                    if let parsedTotal = parsed.totalLength {
                        totalLength = parsedTotal
                    }
                    if !parsed.steps.isEmpty {
                        steps = parsed.steps
                    }
                    if let parsedStatus = parsed.runStatus {
                        runStatus = parsedStatus
                    }
                    if parsed.fullyIdle {
                        fullyIdle = true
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
            sawMainTrajectory: sawMainTrajectory,
            runStatus: runStatus,
            fullyIdle: fullyIdle
        )
    }

    public static func decodeAgentStateUpdate(
        _ data: Data,
        cascadeId: String
    ) -> DecodedAgentStateUpdate {
        var offset = 0
        var conversationId = cascadeId
        var steps: [CascadeStep] = []
        var totalLength: Int? = nil
        var sawMainTrajectory = false
        var runStatus: CortexStepStatus? = nil
        var fullyIdle = false
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                if let sub = readLengthDelimited(from: data, offset: &offset),
                   let s = String(data: sub, encoding: .utf8), !s.isEmpty {
                    conversationId = s
                }
            case (3, 0):
                if let raw = readVarint(from: data, offset: &offset) {
                    switch Int(raw) {
                    case 1: runStatus = .done
                    case 2, 4: runStatus = .inProgress
                    case 3: runStatus = .cancelled
                    default: break
                    }
                }
            case (7, 2):
                if let mainTrajBytes = readLengthDelimited(from: data, offset: &offset) {
                    let parsed = decodeMainTrajectoryUpdate(mainTrajBytes, cascadeId: cascadeId)
                    if parsed.sawMainTrajectory { sawMainTrajectory = true }
                    if let t = parsed.totalLength { totalLength = t }
                    if !parsed.steps.isEmpty { steps = parsed.steps }
                }
            case (18, 0):
                if let v = readVarint(from: data, offset: &offset), v != 0 {
                    fullyIdle = true
                    if runStatus == nil { runStatus = .done }
                }
            default:
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return DecodedAgentStateUpdate(
            conversationId: conversationId,
            steps: steps,
            totalLength: totalLength,
            sawMainTrajectory: sawMainTrajectory,
            runStatus: runStatus,
            fullyIdle: fullyIdle
        )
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

    /// Extracts a human-readable error message from a binary `google.rpc.Status` (`message = 2`,
    /// `details = 3` unpacking `google.rpc.ErrorInfo` / `PreconditionFailure` / `BadRequest`)
    /// or JSPB/plain-text error response for safe, zero-secret diagnostics.
    public static func extractGoogleRpcStatusMessage(from data: Data) -> String {
        guard !data.isEmpty else { return "" }
        // Fast path: JSON / JSPB error array or plain text
        if let first = data.first, first == UInt8(ascii: "[") || first == UInt8(ascii: "{") {
            let text = String(decoding: data.prefix(512), as: UTF8.self)
            return text.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        // Binary `google.rpc.Status`: field 1 = code (int32), field 2 = message (string), field 3 = details (Any)
        var offset = 0
        var statusMsg = ""
        var detailTags: [String] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == 2 && wireType == 2 {
                if let msgBytes = readLengthDelimited(from: data, offset: &offset) {
                    let msg = String(decoding: msgBytes.prefix(240), as: UTF8.self)
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    if !msg.isEmpty && statusMsg.isEmpty { statusMsg = msg }
                }
            } else if fieldNumber == 3 && wireType == 2 {
                if let anyBytes = readLengthDelimited(from: data, offset: &offset),
                   let tagText = extractGoogleRpcStatusAnyDetail(anyBytes),
                   !tagText.isEmpty,
                   !detailTags.contains(tagText) {
                    detailTags.append(tagText)
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        let detailSummary = detailTags.prefix(2).joined(separator: "; ")
        if !statusMsg.isEmpty {
            if !detailSummary.isEmpty && !statusMsg.localizedCaseInsensitiveContains(detailSummary) {
                return String("\(statusMsg) [\(detailSummary)]".prefix(180))
            }
            return String(statusMsg.prefix(180))
        }
        if !detailSummary.isEmpty {
            return String(detailSummary.prefix(180))
        }
        let printable = String(decoding: data.prefix(240), as: UTF8.self)
            .filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0.isPunctuation || $0 == " ") }
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return String(printable.prefix(160))
    }

    private static func extractGoogleRpcStatusAnyDetail(_ anyBytes: Data) -> String? {
        let typeUrl = extractStringField(anyBytes, targetField: 1)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard let valueBytes = extractMessageField(anyBytes, targetField: 2), !valueBytes.isEmpty else {
            return nil
        }
        if typeUrl.hasSuffix("/google.rpc.ErrorInfo") {
            let reason = extractStringField(valueBytes, targetField: 1)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return (!reason.isEmpty && isHumanReadableText(reason)) ? String(reason.prefix(80)) : nil
        }
        if typeUrl.hasSuffix("/google.rpc.PreconditionFailure") {
            guard let violation = extractMessageField(valueBytes, targetField: 1) else { return nil }
            let desc = extractStringField(violation, targetField: 3)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let type = extractStringField(violation, targetField: 1)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let chosen = desc.isEmpty ? type : desc
            return (!chosen.isEmpty && isHumanReadableText(chosen)) ? String(chosen.prefix(96)) : nil
        }
        if typeUrl.hasSuffix("/google.rpc.BadRequest") {
            guard let fv = extractMessageField(valueBytes, targetField: 1) else { return nil }
            let field = extractStringField(fv, targetField: 1)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let desc = extractStringField(fv, targetField: 2)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let chosen: String
            if !field.isEmpty && !desc.isEmpty {
                chosen = "\(field): \(desc)"
            } else if !desc.isEmpty {
                chosen = desc
            } else {
                chosen = field
            }
            return (!chosen.isEmpty && isHumanReadableText(chosen)) ? String(chosen.prefix(96)) : nil
        }
        return nil
    }

    /// Encodes `google.gca.aicode.v1alpha.ListConversationsRequest` (`page_token = 1`, `page_size = 2`).
    public static func encodeListConversationsRequest(pageSize: Int = 50, pageToken: String? = nil) -> Data {
        DirectOnePlatformCodec.encodeListConversationsRequest(pageSize: pageSize, pageToken: pageToken)
    }

    /// Decodes `google.gca.aicode.v1alpha.ListConversationsResponse` (`conversations = 1`, `next_page_token = 2`).
    public static func decodeListConversationsResponse(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace] = [:]
    ) -> (summaries: [CascadeSummary], nextPageToken: String) {
        let page = DirectOnePlatformCodec.decodeListConversationsResponse(
            data,
            cloudProjectsById: cloudProjectsById
        )
        return (page.summaries, page.nextPageToken)
    }

    /// Decodes `google.gca.aicode.v1alpha.ListProjectsResponse` (`projects = 1`, each `ProjectConfig`).
    public static func decodeListProjectsResponse(_ data: Data) -> [ProjectWorkspace] {
        DirectOnePlatformCodec.decodeListProjectsResponse(data)
    }

    /// Encodes `google.gca.aicode.v1alpha.ListTriggersRequest` (`page_size = 1`, `page_token = 2`).
    public static func encodeListTriggersRequest(pageSize: Int = 50, pageToken: String? = nil) -> Data {
        DirectOnePlatformCodec.encodeListTriggersRequest(pageSize: pageSize, pageToken: pageToken)
    }

    /// Decodes `google.gca.aicode.v1alpha.ListTriggersResponse` (`triggers = 1`, `next_page_token = 2`).
    public static func decodeListTriggersResponse(
        _ data: Data,
        projectNameById: [String: String] = [:],
        cloudProjectsById: [String: ProjectWorkspace] = [:]
    ) -> [AutomationItem] {
        DirectOnePlatformCodec.decodeListTriggersResponse(
            data,
            cloudProjectsById: cloudProjectsById,
            projectNameById: projectNameById
        ).automations
    }

    public static func encodeRunTriggerRequest(triggerId: String) -> Data {
        DirectOnePlatformCodec.encodeRunTriggerRequest(triggerId: triggerId)
    }

    public static func encodeDeleteTriggerRequest(triggerId: String) -> Data {
        DirectOnePlatformCodec.encodeDeleteTriggerRequest(triggerId: triggerId)
    }

    /// Synthetic fallback UI model enum tags (`401..413`, e.g. `MODEL_GOOGLE_GEMINI_4_NEON`) are local
    /// display placeholders and NOT valid Google `exa.codeium_common_pb.Model` wire numbers on
    /// `aicode.clients6.google.com` (which expects server `MODEL_PLACEHOLDER_M*` = `1000+N` or `246..342`).
    public static func isValidDirectOnePlatformModelEnum(_ protoInt: Int) -> Bool {
        protoInt > 0 && !(400...499).contains(protoInt)
    }

    public static func sanitizeDirectCloudWorkspaceUri(_ raw: String) -> String? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !AntigravityCloudDetector.isGenericContainerURI(trimmed) else {
            return nil
        }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("cloud://")
            || lower.hasPrefix("https://")
            || lower.hasPrefix("http://")
            || lower.hasPrefix("antigravity-cloud://")
            || lower.hasPrefix("antigravity-remote://")
            || lower.hasPrefix("jetski://")
            || lower.hasPrefix("attachment://")
            || lower.hasPrefix("antigravity://") {
            return nil
        }
        let cleaned = trimmed.hasPrefix("file://")
            ? String(trimmed.dropFirst("file://".count)).trimmingCharacters(in: .whitespacesAndNewlines)
            : trimmed
        return cleaned.isEmpty ? nil : cleaned
    }

    /// Encodes `google.gca.aicode.v1alpha.StartCascadeRequest`:
    /// `initial_prompt = 2`, `workspace_uris = 4`, `config_overrides (model=1) = 6`, `project_id = 9`, `media = 11`.
    public static func encodeStartCascadeRequest(
        initialPrompt: String? = nil,
        workspaceUris: [String] = [],
        projectId: String? = nil,
        modelProtoName: String? = nil,
        media: [DirectCloudMediaItem] = [],
        includeConfigOverrides: Bool = true
    ) -> Data {
        var out = Data()
        if let initialPrompt, !initialPrompt.isEmpty {
            appendProtoString(&out, field: 2, value: initialPrompt)
        }
        for uri in workspaceUris {
            if let cleaned = sanitizeDirectCloudWorkspaceUri(uri) {
                appendProtoString(&out, field: 4, value: cleaned)
            }
        }
        if includeConfigOverrides,
           let modelName = modelProtoName,
           let modelInt = modelEnumInt(fromProtoName: modelName),
           isValidDirectOnePlatformModelEnum(modelInt) {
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
        media: [DirectCloudMediaItem] = [],
        includeConfigOverrides: Bool = true
    ) -> Data {
        var out = Data()
        appendProtoString(&out, field: 1, value: cascadeId)
        appendProtoString(&out, field: 2, value: messageText)
        if includeConfigOverrides,
           let modelName = modelProtoName,
           let modelInt = modelEnumInt(fromProtoName: modelName),
           isValidDirectOnePlatformModelEnum(modelInt) {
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

    /// Encodes `google.gca.aicode.v1alpha.CancelCascadeRequest` (`cascade_id = 1`, `reason = 2`, `ace_vm_id = 3`).
    public static func encodeCancelCascadeRequest(
        cascadeId: String = "",
        reason: String? = nil,
        aceVmId: String? = nil
    ) -> Data {
        var out = Data()
        if !cascadeId.isEmpty {
            appendProtoString(&out, field: 1, value: cascadeId)
        }
        if let reason, !reason.isEmpty {
            appendProtoString(&out, field: 2, value: reason)
        }
        if let aceVmId, !aceVmId.isEmpty {
            appendProtoString(&out, field: 3, value: aceVmId)
        }
        return out
    }

    private static func decodeSingleStep(_ data: Data, cascadeId: String, defaultIndex: Int) -> CascadeStep? {
        var offset = 0
        var rawType: Int = 0
        var stepType: CortexStepType = .unspecified
        var stepStatus: CortexStepStatus = .unspecified
        var createdAt: Date = Date(timeIntervalSince1970: 0)

        var userInputText: String?
        var attachedMentions: [String] = []
        var attachedMedia: [StepMediaAttachment] = []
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
        var deferredCodeActionData: Data? = nil
        var sourceTrajectoryId: String? = nil
        var sourceStepIndex: Int? = nil
        var sourceCascadeId: String? = nil
        var focusUpdateText: String? = nil
        var stepPlanPayload: StepPlanPayload? = nil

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
            case (5, 2): // CortexStepMetadata (field 1 = created_at Timestamp, field 20 = SourceTrajectoryStepInfo)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let ts = extractTimestampField(nested, targetField: 1) {
                        createdAt = ts
                    }
                    if let srcInfo = extractMessageField(nested, targetField: 20) {
                        if let tid = nonEmpty(extractStringField(srcInfo, targetField: 1)) {
                            sourceTrajectoryId = tid
                        }
                        if let sIdx = extractVarintField(srcInfo, targetField: 2) {
                            sourceStepIndex = Int(sIdx)
                        }
                        if let cid = nonEmpty(extractStringField(srcInfo, targetField: 4)) {
                            sourceCascadeId = cid
                        }
                    }
                }
            case (10, 2), (23, 2), (98, 2): // code_action (10), write_to_file (23), file_change (98)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let parsed = decodeCodeActionSubmessage(
                        nested,
                        allowEmptyUri: fieldNumber == 10 || stepType == .codeAction
                    ) {
                        codeActionPayload = parsed
                        if stepType == .unspecified { stepType = .codeAction }
                    } else {
                        deferredCodeActionData = nested
                    }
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
                        var capturedViewContent: String? = nil
                        if fieldNumber == 14 && ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri) {
                            let rawContent = nonEmpty(extractStringField(nested, targetField: 9))
                                ?? nonEmpty(extractStringField(nested, targetField: 4))
                            if let rawContent, rawContent.utf8.count <= 524_288 {
                                capturedViewContent = rawContent
                            }
                        }
                        let startLine = Int(extractVarintField(nested, targetField: 2) ?? 1)
                        let endLine = Int(extractVarintField(nested, targetField: 3) ?? 120)
                        viewFilePayload = ViewFilePayload(
                            fileUri: uri,
                            startLine: max(1, startLine),
                            endLine: max(1, endLine),
                            fileContent: capturedViewContent
                        )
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
                    let parsed = decodeUserInput(nested, stepIndex: defaultIndex)
                    userInputText = parsed.text
                    attachedMentions = parsed.mentions
                    attachedMedia = parsed.media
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
                    if (rawType == 0 || rawType == 130),
                       let subId = extractSingleLineStringField(nested, targetField: 1),
                       let role = extractSingleLineStringField(nested, targetField: 2) {
                        let typeName = extractSingleLineStringField(nested, targetField: 3) ?? "self"
                        let summary = nonEmpty(extractStringField(nested, targetField: 4)) ?? ""
                        let modelLbl = extractSingleLineStringField(nested, targetField: 5) ?? "Gemini 4 Hydrogen"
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
                    } else if unknownPayloadSummary == nil {
                        unknownPayloadSummary = extractReadableSummaryFromUnknownSubmessage(nested)
                    }
                }
            case (131, 2): // DynamicWorkflow
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if (rawType == 0 || rawType == 131),
                       let wfId = extractSingleLineStringField(nested, targetField: 1),
                       let desc = nonEmpty(extractStringField(nested, targetField: 2)) {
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
                    } else if unknownPayloadSummary == nil {
                        unknownPayloadSummary = extractReadableSummaryFromUnknownSubmessage(nested)
                    }
                }
            case (132, 2): // Synthetic SwarmBoard or upstream Antigravity 2.0 generic tool payload
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    let swId = extractSingleLineStringField(nested, targetField: 1)
                    let title = extractSingleLineStringField(nested, targetField: 2)
                    let memberNames = extractRepeatedStringField(nested, targetField: 3)
                    let isGenuineSwarm = (rawType == 0 || rawType == 132)
                        && swId != nil
                        && title != nil
                        && (swId!.lowercased().hasPrefix("swarm") || !memberNames.isEmpty)
                    if isGenuineSwarm, let swId, let title {
                        let members = memberNames.map { name in
                            SwarmMemberItem(name: name, role: "Specialist", status: .inProgress)
                        }
                        swarmBoardPayload = SwarmBoardPayload(swarmId: swId, title: title, members: members, posts: [])
                        stepType = .swarmBoard
                    } else if let decodedTool = decodeGenericToolSubmessage(
                        nested,
                        defaultIndex: defaultIndex,
                        strictForKnownToolKeys: rawType != 132 && stepType != .generic
                    ) {
                        switch decodedTool {
                        case .housekeeping(let focus, let plan):
                            stepType = .ephemeralMessage
                            unknownPayloadSummary = nil
                            if focusUpdateText == nil, let focus { focusUpdateText = focus }
                            if stepPlanPayload == nil, let plan { stepPlanPayload = plan }
                        case .runCommand(let payload):
                            if runCommandPayload == nil { runCommandPayload = payload }
                            stepType = .runCommand
                        case .search(let payload):
                            if searchPayload == nil { searchPayload = payload }
                            stepType = .search
                        case .generic(let summary):
                            if stepType == .unspecified { stepType = .generic }
                            if unknownPayloadSummary == nil, let summary, !summary.isEmpty {
                                unknownPayloadSummary = summary
                            }
                        }
                    } else if unknownPayloadSummary == nil {
                        unknownPayloadSummary = extractReadableSummaryFromUnknownSubmessage(nested)
                    }
                }
            case (133, 2): // McpToolCall (synthetic v2.33) or upstream browser/permission action submessage
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if (rawType == 0 || rawType == 133),
                       let server = extractSingleLineStringField(nested, targetField: 1),
                       let tool = extractSingleLineStringField(nested, targetField: 2) {
                        let args = nonEmpty(extractStringField(nested, targetField: 3)) ?? "{}"
                        let out = nonEmpty(extractStringField(nested, targetField: 4))
                        let plugin = extractSingleLineStringField(nested, targetField: 5)
                        mcpToolCallPayload = McpToolCallPayload(
                            serverName: server,
                            toolName: tool,
                            pluginName: plugin,
                            argumentsPreview: args,
                            resultPreview: out,
                            isError: stepStatus == .error
                        )
                        stepType = .mcpToolCall
                    } else if let decodedAction = decodeUpstreamField133ActionStep(nested), decodedAction.isBrowser {
                        if plannerPayload == nil {
                            plannerPayload = PlannerResponsePayload(response: decodedAction.summary)
                        }
                        if stepType == .unspecified || stepType == .browserSubagent || rawType == 133 {
                            stepType = .browserSubagent
                        }
                    } else if unknownPayloadSummary == nil {
                        unknownPayloadSummary = decodeUpstreamField133ActionStep(nested)?.summary
                            ?? extractReadableSummaryFromUnknownSubmessage(nested)
                    }
                }
            default:
                if wireType == 2 {
                    if let nested = readLengthDelimited(from: data, offset: &offset), fieldNumber > 6 {
                        let isGenericCandidate = rawType == 132 || stepType == .generic || stepType == .unspecified
                        if isGenericCandidate && stepType != .ephemeralMessage,
                           let decodedTool = decodeGenericToolSubmessage(
                               nested,
                               defaultIndex: defaultIndex,
                               strictForKnownToolKeys: rawType != 132 && stepType != .generic
                           ) {
                            switch decodedTool {
                            case .housekeeping(let focus, let plan):
                                stepType = .ephemeralMessage
                                unknownPayloadSummary = nil
                                if focusUpdateText == nil, let focus { focusUpdateText = focus }
                                if stepPlanPayload == nil, let plan { stepPlanPayload = plan }
                            case .runCommand(let payload):
                                if runCommandPayload == nil { runCommandPayload = payload }
                                stepType = .runCommand
                            case .search(let payload):
                                if searchPayload == nil { searchPayload = payload }
                                stepType = .search
                            case .generic(let summary):
                                if stepType == .unspecified { stepType = .generic }
                                if unknownPayloadSummary == nil, let summary, !summary.isEmpty {
                                    unknownPayloadSummary = summary
                                }
                            }
                        } else if unknownPayloadSummary == nil {
                            unknownPayloadSummary = extractReadableSummaryFromUnknownSubmessage(nested)
                        }
                    }
                } else {
                    skipField(wireType: wireType, data: data, offset: &offset)
                }
            }
        }

        if stepType == .codeAction && codeActionPayload == nil, let deferred = deferredCodeActionData {
            codeActionPayload = decodeCodeActionSubmessage(deferred, allowEmptyUri: true)
        }
        // Legacy mock_language_server compatibility: rawType 17 with no error payload stays .generateImage
        if rawType == 17 && errorMessagePayload == nil && plannerPayload == nil {
            stepType = .generateImage
        }
        if (rawType == 130 && subagentPayload == nil && stepType == .subagentInvocation)
            || (rawType == 131 && dynamicWorkflowPayload == nil && stepType == .dynamicWorkflow)
            || (rawType == 133 && mcpToolCallPayload == nil && stepType == .mcpToolCall) {
            stepType = .unspecified
        }
        if (stepType == .plannerResponse || stepType == .notifyUser)
            && plannerPayload == nil
            && (stepStatus == .inProgress || stepStatus == .pending) {
            plannerPayload = PlannerResponsePayload(response: "")
        }

        let rawTypeName: String? = (stepType == .unspecified && rawType > 0)
            ? "STEP_TYPE_\(rawType)"
            : nil
        let fallbackSummary: String? = ((stepType == .unspecified || stepType == .generic) && plannerPayload == nil)
            ? unknownPayloadSummary
            : nil

        // Reconcile `requestedInteraction` + `runCommandPayload` AFTER all step fields are parsed
        // (field 56 can appear before or after field 28, and upstream `CascadeRunCommandInteractionSpec`
        // is an empty message `{}` whose actual proposed command lives on `step.runCommand`).
        if requestedInteraction?.kind == .runCommand {
            let spec = requestedInteraction?.runCommand
            let resolvedCmd = nonEmpty(runCommandPayload?.proposedCommandLine)
                ?? nonEmpty(runCommandPayload?.commandLine)
                ?? nonEmpty(spec?.proposedCommandLine)
                ?? ""
            let resolvedCwd = nonEmpty(runCommandPayload?.cwd)
                ?? nonEmpty(spec?.cwd)
                ?? ""
            requestedInteraction?.runCommand = RunCommandInteractionSpec(
                proposedCommandLine: resolvedCmd,
                cwd: resolvedCwd,
                isDaemon: spec?.isDaemon ?? false
            )
            if requestedInteraction?.rawMemberKey == nil {
                requestedInteraction?.rawMemberKey = "runCommand"
            }
            if runCommandPayload == nil && !resolvedCmd.isEmpty {
                runCommandPayload = RunCommandPayload(
                    commandId: "cmd-\(defaultIndex)",
                    commandLine: resolvedCmd,
                    proposedCommandLine: resolvedCmd,
                    cwd: resolvedCwd.isEmpty ? "~" : resolvedCwd
                )
            }
        }

        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: defaultIndex,
            type: stepType,
            status: stepStatus,
            createdAt: createdAt,
            userInput: userInputText,
            attachedMentions: attachedMentions,
            attachedMedia: attachedMedia,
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
            fallbackSummary: fallbackSummary,
            sourceTrajectoryId: sourceTrajectoryId,
            sourceStepIndex: sourceStepIndex,
            sourceCascadeId: sourceCascadeId,
            focusUpdate: focusUpdateText,
            stepPlan: stepPlanPayload
        )
    }

    private static func decodeUserInput(_ data: Data, stepIndex: Int = 0) -> (
        text: String?,
        mentions: [String],
        media: [StepMediaAttachment],
        mode: CascadeExecutionMode?,
        modelId: String?
    ) {
        var offset = 0
        var queryText: String?
        var userResponseText: String?
        var itemTexts: [String] = []
        var mentions: [String] = []
        var mediaItems: [StepMediaAttachment] = []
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
                    if let scopeData = extractMessageField(itemData, targetField: 2) {
                        if let fileData = extractMessageField(scopeData, targetField: 1),
                           let fileUri = nonEmpty(extractStringField(fileData, targetField: 5))
                            ?? nonEmpty(extractStringField(fileData, targetField: 1)) {
                            let name = URL(string: fileUri)?.lastPathComponent ?? (fileUri as NSString).lastPathComponent
                            let chip = name.hasPrefix("@") ? name : "@\(name)"
                            if !name.isEmpty && !mentions.contains(chip) {
                                mentions.append(chip)
                            }
                        }
                        if let dirData = extractMessageField(scopeData, targetField: 2),
                           let dirUri = nonEmpty(extractStringField(dirData, targetField: 5))
                            ?? nonEmpty(extractStringField(dirData, targetField: 1)) {
                            let trimmed = dirUri.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                            let name = URL(string: trimmed)?.lastPathComponent ?? (trimmed as NSString).lastPathComponent
                            let chip = name.isEmpty ? "" : "@\(name)/"
                            if !chip.isEmpty && !mentions.contains(chip) {
                                mentions.append(chip)
                            }
                        }
                        if let quoteData = extractMessageField(scopeData, targetField: 10),
                           let quoteUri = nonEmpty(extractStringField(quoteData, targetField: 1)),
                           !mentions.contains(quoteUri) {
                            mentions.append(quoteUri)
                        }
                        if let convData = extractMessageField(scopeData, targetField: 23),
                           let convLabel = nonEmpty(extractStringField(convData, targetField: 2))
                            ?? nonEmpty(extractStringField(convData, targetField: 1)) {
                            let chip = convLabel.hasPrefix("@") ? convLabel : "@\(convLabel)"
                            if !mentions.contains(chip) {
                                mentions.append(chip)
                            }
                        }
                    }
                }
            case (5, 2): // repeated ImageData images (1=base64_data, 2=mime_type, 3=caption, 4=uri)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let decodedImage = tryDecodeProtoImageData(nested, stepIndex: stepIndex, mediaIndex: mediaItems.count, strictSchema: false) {
                        mediaItems.append(decodedImage)
                        if !mentions.contains(decodedImage.label) {
                            mentions.append(decodedImage.label)
                        }
                    } else if let decodedMedia = tryDecodeProtoMedia(nested, stepIndex: stepIndex, mediaIndex: mediaItems.count, strictSchema: false) {
                        mediaItems.append(decodedMedia)
                        if !mentions.contains(decodedMedia.label) {
                            mentions.append(decodedMedia.label)
                        }
                    }
                }
            case (6, 2), (9, 2): // repeated Media media (upstream field 6, bridge field 9)
                if let nested = readLengthDelimited(from: data, offset: &offset) {
                    if let decodedMedia = tryDecodeProtoMedia(nested, stepIndex: stepIndex, mediaIndex: mediaItems.count, strictSchema: false) {
                        mediaItems.append(decodedMedia)
                        if !mentions.contains(decodedMedia.label) {
                            mentions.append(decodedMedia.label)
                        }
                    } else if let decodedImage = tryDecodeProtoImageData(nested, stepIndex: stepIndex, mediaIndex: mediaItems.count, strictSchema: false) {
                        mediaItems.append(decodedImage)
                        if !mentions.contains(decodedImage.label) {
                            mentions.append(decodedImage.label)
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
                if wireType == 2 {
                    if let nested = readLengthDelimited(from: data, offset: &offset),
                       let decodedMedia = tryDecodeProtoMedia(nested, stepIndex: stepIndex, mediaIndex: mediaItems.count, strictSchema: true) {
                        mediaItems.append(decodedMedia)
                        if !mentions.contains(decodedMedia.label) {
                            mentions.append(decodedMedia.label)
                        }
                    }
                } else {
                    skipField(wireType: wireType, data: data, offset: &offset)
                }
            }
        }

        let joinedItems = nonEmpty(itemTexts.joined(separator: "\n"))
        let resolvedText = userResponseText ?? joinedItems ?? queryText
        return (resolvedText, mentions, mediaItems, recordedMode, recordedModelId)
    }

    private static func tryDecodeProtoImageData(
        _ data: Data,
        stepIndex: Int,
        mediaIndex: Int,
        strictSchema: Bool = true
    ) -> StepMediaAttachment? {
        guard data.count >= 4 else { return nil }
        var offset = 0
        var base64Data: String?
        var mimeType: String?
        var caption: String?
        var uri: String?

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { return nil }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                base64Data = nonEmpty(String(data: bytes, encoding: .utf8))
            case (2, 2):
                guard let bytes = readLengthDelimited(from: data, offset: &offset),
                      let s = String(data: bytes, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
                      isValidMediaMimeType(s) else {
                    return nil
                }
                mimeType = s
            case (3, 2):
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                caption = nonEmpty(String(data: bytes, encoding: .utf8))
            case (4, 2):
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                uri = nonEmpty(String(data: bytes, encoding: .utf8))
            default:
                guard wireType <= 5 && fieldNumber > 0 && (!strictSchema || fieldNumber <= 32) else { return nil }
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        let resolvedMime: String? = mimeType
            ?? StepMediaAttachment.inferMimeTypeFromPath(uri)
            ?? StepMediaAttachment.inferMimeTypeFromPath(caption)
            ?? ((!strictSchema && base64Data != nil) ? "image/jpeg" : nil)
        guard let resolvedMime,
              base64Data != nil || uri != nil || caption != nil else {
            return nil
        }
        let label = caption
            ?? uri.flatMap { raw -> String? in
                let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
                let last = (clean as NSString).lastPathComponent
                return last.isEmpty ? nil : last
            }
            ?? "image-\(mediaIndex + 1)"
        return StepMediaAttachment(
            id: "image-\(stepIndex)-\(mediaIndex)-\(label)",
            label: label,
            mimeType: resolvedMime,
            inlineBase64Data: base64Data,
            thumbnailBase64Data: nil,
            uri: uri
        )
    }

    private static func tryDecodeProtoMedia(
        _ data: Data,
        stepIndex: Int,
        mediaIndex: Int,
        strictSchema: Bool = true
    ) -> StepMediaAttachment? {
        guard data.count >= 4 else { return nil }
        var offset = 0
        var mimeType: String?
        var inlineBytes: Data?
        var uri: String?
        var legacyField3Uri: String?
        var sourceUri: String?
        var description: String?
        var displayName: String?
        var thumbnailBytes: Data?

        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { return nil }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2): // mime_type
                guard let bytes = readLengthDelimited(from: data, offset: &offset),
                      let s = String(data: bytes, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
                      isValidMediaMimeType(s) else {
                    return nil
                }
                mimeType = s
            case (2, 2): // inline_data
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                if !bytes.isEmpty { inlineBytes = bytes }
            case (3, 2): // upstream Blobref message, or legacy plain URI string
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                if let candidate = nonEmpty(String(data: bytes, encoding: .utf8)),
                   Self.looksLikeMediaUriString(candidate) {
                    legacyField3Uri = candidate
                }
            case (4, 2): // description
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                description = nonEmpty(String(data: bytes, encoding: .utf8))
            case (5, 2): // upstream Media.uri (string), or legacy raw image thumbnail bytes
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                if !bytes.isEmpty {
                    if Self.detectBinaryImageMime(bytes) != nil {
                        if thumbnailBytes == nil { thumbnailBytes = bytes }
                    } else if let candidate = nonEmpty(String(data: bytes, encoding: .utf8)),
                              Self.looksLikeMediaUriString(candidate) {
                        uri = candidate
                    }
                }
            case (6, 2): // upstream Media.thumbnail (bytes)
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                if !bytes.isEmpty { thumbnailBytes = bytes }
            case (9, 2): // upstream Media.display_name (string)
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                displayName = nonEmpty(String(data: bytes, encoding: .utf8))
            case (25, 2): // upstream Media.source_uri (string)
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                if let candidate = nonEmpty(String(data: bytes, encoding: .utf8)),
                   Self.looksLikeMediaUriString(candidate) {
                    sourceUri = candidate
                }
            default:
                guard wireType <= 5 && fieldNumber > 0 && (!strictSchema || fieldNumber <= 40) else { return nil }
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }

        let resolvedUri = uri ?? sourceUri ?? legacyField3Uri
        let inferredMime: String? = strictSchema
            ? nil
            : (inlineBytes.flatMap(Self.detectBinaryImageMime)
                ?? thumbnailBytes.flatMap(Self.detectBinaryImageMime)
                ?? StepMediaAttachment.inferMimeTypeFromPath(resolvedUri)
                ?? StepMediaAttachment.inferMimeTypeFromPath(displayName)
                ?? StepMediaAttachment.inferMimeTypeFromPath(description))
        guard let resolvedMime = mimeType ?? inferredMime,
              inlineBytes != nil || thumbnailBytes != nil || resolvedUri != nil || description != nil || displayName != nil else {
            return nil
        }
        let label = displayName
            ?? description
            ?? resolvedUri.flatMap { raw -> String? in
                let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
                let last = (clean as NSString).lastPathComponent
                return last.isEmpty ? nil : last
            }
            ?? (resolvedMime.lowercased().hasPrefix("image/") ? "image-\(mediaIndex + 1)" : "media-\(mediaIndex + 1)")
        return StepMediaAttachment(
            id: "media-\(stepIndex)-\(mediaIndex)-\(label)",
            label: label,
            mimeType: resolvedMime,
            inlineBase64Data: inlineBytes?.base64EncodedString(),
            thumbnailBase64Data: thumbnailBytes?.base64EncodedString(),
            uri: resolvedUri
        )
    }

    private static func detectBinaryImageMime(_ data: Data) -> String? {
        guard data.count >= 4 else { return nil }
        let b = [UInt8](data.prefix(12))
        if b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47 { return "image/png" }
        if b[0] == 0xFF && b[1] == 0xD8 && b[2] == 0xFF { return "image/jpeg" }
        if b[0] == 0x47 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x38 { return "image/gif" }
        if b.count >= 12 && b[0] == 0x52 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x46
            && b[8] == 0x57 && b[9] == 0x45 && b[10] == 0x42 && b[11] == 0x50 { return "image/webp" }
        if b[0] == 0x42 && b[1] == 0x4D { return "image/bmp" }
        return nil
    }

    private static func looksLikeMediaUriString(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed.count <= 2048 else { return false }
        if trimmed.unicodeScalars.contains(where: { $0.value < 32 }) { return false }
        let lower = trimmed.lowercased()
        return lower.hasPrefix("file://")
            || lower.hasPrefix("https://")
            || lower.hasPrefix("http://")
            || lower.hasPrefix("data:")
            || trimmed.hasPrefix("/")
            || trimmed.contains("/")
    }

    private static func isValidMediaMimeType(_ raw: String) -> Bool {
        let lower = raw.lowercased()
        guard let slash = lower.firstIndex(of: "/"),
              slash > lower.startIndex,
              lower.index(after: slash) < lower.endIndex,
              lower.count <= 64 else {
            return false
        }
        let prefix = String(lower[..<slash])
        guard prefix == "image" || prefix == "audio" || prefix == "video" || prefix == "application" else {
            return false
        }
        return lower.unicodeScalars.allSatisfy { s in
            (s.value >= 97 && s.value <= 122) // a-z
                || (s.value >= 48 && s.value <= 57) // 0-9
                || s == "/" || s == "-" || s == "." || s == "+"
        }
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
        let stdout = nonEmpty(extractStringField(data, targetField: 4, allowAnsiEscape: true))
            ?? nonEmpty(extractStringField(data, targetField: 7, allowAnsiEscape: true))
            ?? nonEmpty(extractNestedStringField(data, outerField: 21, innerField: 1, allowAnsiEscape: true))
            ?? ""
        let stderr = nonEmpty(extractStringField(data, targetField: 5, allowAnsiEscape: true))
            ?? nonEmpty(extractStringField(data, targetField: 8, allowAnsiEscape: true))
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
                return RequestedInteraction(kind: .deploy, rawMemberKey: "deploy")
            case 3: // Upstream `CascadeRunCommandInteractionSpec` is empty `{}`; never fabricate "/workspace"
                let cmd = nonEmpty(extractStringField(nested, targetField: 2)) ?? ""
                let cwd = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                return RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(
                        proposedCommandLine: cmd,
                        cwd: cwd
                    ),
                    rawMemberKey: "runCommand"
                )
            case 4: // OpenBrowserUrlInteractionSpec
                let url = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                let domain = nonEmpty(extractStringField(nested, targetField: 2))
                    ?? URL(string: url)?.host
                    ?? url
                let isRedirect = (extractVarintField(nested, targetField: 3) ?? 0) != 0
                return RequestedInteraction(
                    kind: .openBrowserUrl,
                    executeUrl: ExecuteUrlInteractionSpec(url: url, domain: domain, isRedirect: isRedirect),
                    rawMemberKey: "openBrowserUrl",
                    rawSummary: nonEmpty(url)
                )
            case 5: // RunExtensionCode
                let summary = nonEmpty(extractStringField(nested, targetField: 1))
                    ?? nonEmpty(extractStringField(nested, targetField: 2))
                return RequestedInteraction(
                    kind: .runExtensionCode,
                    rawMemberKey: "runExtensionCode",
                    rawSummary: summary
                )
            case 7: // ExecuteBrowserJavascript
                let summary = nonEmpty(extractStringField(nested, targetField: 1))
                return RequestedInteraction(
                    kind: .executeBrowserJavascript,
                    rawMemberKey: "executeBrowserJavascript",
                    rawSummary: summary
                )
            case 8: // CaptureBrowserScreenshot
                return RequestedInteraction(
                    kind: .captureBrowserScreenshot,
                    rawMemberKey: "captureBrowserScreenshot",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 9: // ClickBrowserPixel
                return RequestedInteraction(
                    kind: .clickBrowserPixel,
                    rawMemberKey: "clickBrowserPixel",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 10: // ExecuteUrlInteractionSpec (legacy synthetic / companion)
                let url = nonEmpty(extractStringField(nested, targetField: 1)) ?? ""
                let domain = nonEmpty(extractStringField(nested, targetField: 2))
                    ?? URL(string: url)?.host
                    ?? url
                let isRedirect = (extractVarintField(nested, targetField: 3) ?? 0) != 0
                return RequestedInteraction(
                    kind: .executeUrl,
                    executeUrl: ExecuteUrlInteractionSpec(url: url, domain: domain, isRedirect: isRedirect),
                    rawMemberKey: "executeUrl"
                )
            case 13: // BrowserAction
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
            case 14: // OpenBrowserSetup
                return RequestedInteraction(
                    kind: .openBrowserSetup,
                    rawMemberKey: "openBrowserSetup",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 15: // ConfirmBrowserSetup
                return RequestedInteraction(
                    kind: .confirmBrowserSetup,
                    rawMemberKey: "confirmBrowserSetup",
                    rawSummary: nonEmpty(extractStringField(nested, targetField: 1))
                )
            case 16: // SendCommandInput
                let input = nonEmpty(extractStringField(nested, targetField: 1))
                    ?? nonEmpty(extractStringField(nested, targetField: 2))
                return RequestedInteraction(
                    kind: .sendCommandInput,
                    rawMemberKey: "sendCommandInput",
                    rawSummary: input
                )
            case 17: // ReadUrlContent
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
                let reason = nonEmpty(extractStringField(nested, targetField: 3)) ?? {
                    switch extractVarintField(nested, targetField: 3) {
                    case 1: return "Outside workspace"
                    case 2: return "Gitignored path"
                    default: return nil
                    }
                }()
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
                let serverName = nonEmpty(extractStringField(nested, targetField: 1))
                let q = nonEmpty(extractStringField(nested, targetField: 3))
                    ?? nonEmpty(extractStringField(nested, targetField: 1))
                    ?? "Input required"
                let opts = extractRepeatedStringField(nested, targetField: 2)
                return RequestedInteraction(
                    kind: .elicitation,
                    askQuestion: AskQuestionInteractionSpec(question: q, options: opts, isMultiSelect: false),
                    mcpServerName: serverName,
                    rawMemberKey: "elicitation",
                    rawSummary: q
                )
            case 21: // Upstream `PermissionInteractionSpec` (1: PermissionResource{1:action,2:target}, 2: pattern, 3: persistType varint, 4: reason, 5: actionDesc, 7: shellName) + legacy synthetic fallback
                let resourceData = extractMessageField(nested, targetField: 1)
                let resAction = resourceData.flatMap { nonEmpty(extractStringField($0, targetField: 1)) }
                let resTarget = resourceData.flatMap { nonEmpty(extractStringField($0, targetField: 2)) }
                let upstreamPersistVarint = extractVarintField(nested, targetField: 3).map { Int($0) }
                let isUpstreamLayout = (resAction != nil || resTarget != nil) || upstreamPersistVarint != nil
                let pattern = nonEmpty(extractStringField(nested, targetField: 2))
                let action: String
                let target: String
                let persistRaw: Int
                let reason: String?
                let plugin: String?
                let actionDesc: String?
                let shellName: String?
                if isUpstreamLayout {
                    action = resAction ?? nonEmpty(extractStringField(nested, targetField: 1)) ?? "tool"
                    target = resTarget ?? pattern ?? "*"
                    persistRaw = upstreamPersistVarint ?? 1
                    reason = nonEmpty(extractStringField(nested, targetField: 4))
                    plugin = nil
                    actionDesc = nonEmpty(extractStringField(nested, targetField: 5))
                    shellName = nonEmpty(extractStringField(nested, targetField: 7))
                } else {
                    action = nonEmpty(extractStringField(nested, targetField: 1)) ?? "read"
                    target = pattern ?? "*"
                    persistRaw = Int(extractVarintField(nested, targetField: 5) ?? 1)
                    reason = nonEmpty(extractStringField(nested, targetField: 3))
                    plugin = nonEmpty(extractStringField(nested, targetField: 4))
                    actionDesc = nil
                    shellName = nil
                }
                let persistType = PersistSuggestionType(rawValue: persistRaw) ?? .suggested
                return RequestedInteraction(
                    kind: .permission,
                    permission: PermissionInteractionSpec(
                        action: action,
                        target: target,
                        suggestedPersistPattern: pattern,
                        persistSuggestionType: persistType,
                        reason: reason,
                        pluginName: plugin,
                        actionDescription: actionDesc,
                        shellName: shellName
                    ),
                    pluginName: plugin,
                    rawMemberKey: "permission",
                    rawSummary: actionDesc ?? reason ?? target
                )
            case 22, 24: // Upstream `AskQuestionInteractionSpec`: field 1 = repeated AskQuestionEntry { 1: question, 2: repeated Option{1:id,2:text}, 3: is_multi_select }
                let spec: AskQuestionInteractionSpec
                if let entryData = extractMessageField(nested, targetField: 1),
                   let entryQuestion = nonEmpty(extractStringField(entryData, targetField: 1)) {
                    var opts: [String] = []
                    var optIdByLabel: [String: String] = [:]
                    for optData in extractRepeatedMessageField(entryData, targetField: 2) {
                        let optId = nonEmpty(extractStringField(optData, targetField: 1))
                        let optText = nonEmpty(extractStringField(optData, targetField: 2))
                        guard let label = optText ?? optId else { continue }
                        opts.append(label)
                        if let optId {
                            optIdByLabel[label] = optId
                        }
                    }
                    let multi = (extractVarintField(entryData, targetField: 3) ?? 0) != 0
                    spec = AskQuestionInteractionSpec(
                        question: entryQuestion,
                        options: opts,
                        isMultiSelect: multi,
                        optionIdByLabel: optIdByLabel
                    )
                } else {
                    let q = extractStringField(nested, targetField: 1) ?? "Clarification needed"
                    let opts = extractRepeatedStringField(nested, targetField: 2)
                    let multi = (extractVarintField(nested, targetField: 3) ?? 0) != 0
                    spec = AskQuestionInteractionSpec(question: q, options: opts, isMultiSelect: multi)
                }
                return RequestedInteraction(
                    kind: .askQuestion,
                    askQuestion: spec,
                    rawMemberKey: "askQuestion"
                )
            case 23: // ApprovalInteractionSpec (23 real) or mock_language_server runCommand (when stepType == .runCommand)
                if hintStepType == .runCommand,
                   let cmd = nonEmpty(extractStringField(nested, targetField: 1)) {
                    return RequestedInteraction(
                        kind: .runCommand,
                        runCommand: RunCommandInteractionSpec(proposedCommandLine: cmd, cwd: ""),
                        rawMemberKey: "runCommand"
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
            let deepField1 = extractOrderedReadableStringsDeep(field1, maxDepth: 3)
            if let primary = deepField1.first {
                let extra = deepField1.dropFirst().filter { $0 != primary }
                let detail = extra.isEmpty ? nil : extra.joined(separator: "\n\n")
                return ErrorMessagePayload(message: primary, detail: detail)
            }
            if let direct = nonEmpty(decodeValidatedUtf8String(field1, allowNewlines: true)?.trimmingCharacters(in: .whitespacesAndNewlines)),
               isHumanReadableText(direct) {
                return ErrorMessagePayload(message: direct)
            }
        }
        let deepTop = extractOrderedReadableStringsDeep(data, maxDepth: 3)
        if let primary = deepTop.first {
            let extra = deepTop.dropFirst().filter { $0 != primary }
            let detail = extra.isEmpty ? nil : extra.joined(separator: "\n\n")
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

    private static func extractOrderedReadableStringsDeep(_ data: Data, maxDepth: Int = 3) -> [String] {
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
                if (1...32).contains(fieldNumber), !bytes.isEmpty {
                    if let direct = decodeValidatedUtf8String(bytes, allowNewlines: true)?.trimmingCharacters(in: .whitespacesAndNewlines),
                       isHumanReadableText(direct) {
                        found.append((fieldNumber, direct))
                    } else if maxDepth > 0 {
                        for nestedStr in extractOrderedReadableStringsDeep(bytes, maxDepth: maxDepth - 1) {
                            found.append((fieldNumber, nestedStr))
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
        return found
            .sorted { $0.0 < $1.0 }
            .map(\.1)
            .filter { seen.insert($0).inserted }
    }

    private static func isBrowserOrUrlActionToken(_ token: String) -> Bool {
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

    private static func decodeUpstreamField133ActionStep(_ nested: Data) -> (isBrowser: Bool, summary: String)? {
        let tokens = extractOrderedReadableStringsDeep(nested, maxDepth: 3)
        guard !tokens.isEmpty else { return nil }
        if let browserIdx = tokens.firstIndex(where: { isBrowserOrUrlActionToken($0) }) {
            let action = tokens[browserIdx]
            let target = tokens.dropFirst(browserIdx + 1).first(where: { !isBrowserOrUrlActionToken($0) })
            let parts = [action, target].compactMap { $0 }
            let joined = parts.joined(separator: " · ")
            let summary = joined.count > 240 ? String(joined.prefix(240)) : joined
            return summary.isEmpty ? nil : (true, summary)
        }
        let joined = tokens.prefix(3).joined(separator: " · ")
        let summary = joined.count > 240 ? String(joined.prefix(240)) : joined
        return summary.isEmpty ? nil : (false, summary)
    }

    private enum DecodedGenericTool {
        case housekeeping(focus: String?, stepPlan: StepPlanPayload?)
        case runCommand(RunCommandPayload)
        case search(SearchPayload)
        case generic(String?)
    }

    private static let knownGenericToolArgKeys: Set<String> = [
        "steps", "focus", "commandline", "proposedcommandline", "command", "cwd",
        "toolsummary", "tool_summary", "waitmsbeforeasync", "bypasssandbox", "isdaemon",
        "notificationtimeoutseconds", "path", "filepath", "fileuri", "targetfile",
        "startline", "endline", "byteoffset", "overwrite", "append", "target", "replacement",
        "edits", "query", "pattern", "domain", "prompt", "role", "typename", "description"
    ]

    private static let ignoredGenericArgKeys: Set<String> = [
        "waitmsbeforeasync", "bypasssandbox", "isdaemon", "notificationtimeoutseconds",
        "startline", "endline", "byteoffset", "overwrite", "append", "exacttiming",
        "maxiterations", "timercondition", "durationseconds", "model", "workspace",
        "typename", "taskid", "recipient", "conversationids", "action", "toolcallid",
        "callid", "id", "status", "type"
    ]

    private static func isProtoArgKey(_ raw: String) -> Bool {
        guard !raw.isEmpty, raw.count <= 64, let first = raw.first else { return false }
        guard first.isLetter || first == "_" else { return false }
        return raw.allSatisfy { $0.isLetter || $0.isNumber || $0 == "_" || $0 == "." || $0 == "-" }
    }

    private static func isTimestampStatusOutput(_ text: String) -> Bool {
        let lower = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !lower.isEmpty else { return false }
        return lower.hasPrefix("created at:")
            && (lower.contains("completed at:") || lower.hasSuffix("ok"))
    }

    /// Parses a Protobuf map entry (`map<string, string>` or `map<string, google.protobuf.Value>`).
    private static func tryParseProtobufMapEntry(_ bytes: Data) -> (key: String, value: String, rawValueBytes: Data?)? {
        guard bytes.count >= 3, bytes.count <= 65_536 else { return nil }
        var offset = 0
        var key: String? = nil
        var value = ""
        var rawValBytes: Data? = nil
        var sawField2 = false
        while offset < bytes.count {
            guard let tag = readVarint(from: bytes, offset: &offset) else { return nil }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            switch (fieldNumber, wireType) {
            case (1, 2):
                guard let keyBytes = readLengthDelimited(from: bytes, offset: &offset),
                      let k = decodeValidatedUtf8String(keyBytes, allowNewlines: false)?
                          .trimmingCharacters(in: .whitespacesAndNewlines),
                      isProtoArgKey(k) else {
                    return nil
                }
                key = k
            case (2, 2):
                sawField2 = true
                guard let valBytes = readLengthDelimited(from: bytes, offset: &offset) else { return nil }
                rawValBytes = valBytes
                if let direct = decodeValidatedUtf8String(valBytes, allowNewlines: true)?
                    .trimmingCharacters(in: .whitespacesAndNewlines) {
                    value = direct
                } else if let strVal = extractStringField(valBytes, targetField: 3, allowNewlines: true)?
                    .trimmingCharacters(in: .whitespacesAndNewlines) {
                    value = strVal
                } else if let boolVal = extractVarintField(valBytes, targetField: 4) {
                    value = boolVal != 0 ? "true" : "false"
                } else {
                    let joined = extractOrderedReadableStringsDeep(valBytes, maxDepth: 2).joined(separator: " · ")
                    value = joined.count > 240 ? String(joined.prefix(240)) : joined
                }
            case (2, 0):
                sawField2 = true
                guard let num = readVarint(from: bytes, offset: &offset) else { return nil }
                value = String(num)
            case (2, 1):
                sawField2 = true
                guard offset + 8 <= bytes.count else { return nil }
                offset += 8
            default:
                return nil
            }
        }
        guard let finalKey = key, sawField2 else { return nil }
        return (finalKey, value, rawValBytes)
    }

    private static func decodeStepPlanFromProtobufValue(_ rawValueBytes: Data?) -> StepPlanPayload? {
        guard let rawValueBytes, !rawValueBytes.isEmpty else { return nil }
        let listBytes = extractMessageField(rawValueBytes, targetField: 6) ?? rawValueBytes
        var items: [StepPlanItem] = []
        var offset = 0
        while offset < listBytes.count {
            guard let tag = readVarint(from: listBytes, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if wireType == 2 && (fieldNumber == 1 || fieldNumber == 5) {
                guard let elemBytes = readLengthDelimited(from: listBytes, offset: &offset) else { break }
                let structBytes = extractMessageField(elemBytes, targetField: 5) ?? elemBytes
                var itemOrder: [String] = []
                var itemKv: [String: String] = [:]
                var itemRaw: [String: Data] = [:]
                var itemStandalone: [String] = []
                collectGenericToolWireData(
                    structBytes,
                    kvOrder: &itemOrder,
                    kvLower: &itemKv,
                    rawMapValues: &itemRaw,
                    standalone: &itemStandalone,
                    maxDepth: 2
                )
                if let title = nonEmpty(itemKv["title"]) ?? nonEmpty(itemKv["text"]) ?? nonEmpty(itemKv["label"]) {
                    let status = StepPlanStatus.fromWireValue(itemKv["status"])
                    items.append(StepPlanItem(title: title, status: status))
                }
            } else {
                skipField(wireType: wireType, data: listBytes, offset: &offset)
            }
        }
        return items.isEmpty ? nil : StepPlanPayload(steps: items)
    }

    private static func collectGenericToolWireData(
        _ data: Data,
        kvOrder: inout [String],
        kvLower: inout [String: String],
        rawMapValues: inout [String: Data],
        standalone: inout [String],
        maxDepth: Int = 4
    ) {
        guard !data.isEmpty, data.count <= 65_536 else { return }
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { return }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { return }
            switch wireType {
            case 0:
                guard readVarint(from: data, offset: &offset) != nil else { return }
            case 1:
                guard offset + 8 <= data.count else { return }
                offset += 8
            case 2:
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return }
                if bytes.isEmpty { continue }
                if let entry = tryParseProtobufMapEntry(bytes) {
                    let lk = entry.key.lowercased()
                    if kvLower[lk] == nil {
                        kvOrder.append(lk)
                        kvLower[lk] = entry.value
                    } else if kvLower[lk]?.isEmpty == true && !entry.value.isEmpty {
                        kvLower[lk] = entry.value
                    }
                    if lk == "steps", let rawBytes = entry.rawValueBytes, rawMapValues[lk] == nil {
                        rawMapValues[lk] = rawBytes
                    }
                    continue
                }
                if let direct = decodeValidatedUtf8String(bytes, allowNewlines: true)?
                    .trimmingCharacters(in: .whitespacesAndNewlines),
                   isHumanReadableText(direct) {
                    if !isTimestampStatusOutput(direct) {
                        standalone.append(direct)
                    }
                } else if maxDepth > 0 {
                    collectGenericToolWireData(
                        bytes,
                        kvOrder: &kvOrder,
                        kvLower: &kvLower,
                        rawMapValues: &rawMapValues,
                        standalone: &standalone,
                        maxDepth: maxDepth - 1
                    )
                }
            case 5:
                guard offset + 4 <= data.count else { return }
                offset += 4
            default:
                return
            }
        }
    }

    private static func decodeGenericToolSubmessage(
        _ nested: Data,
        defaultIndex: Int,
        strictForKnownToolKeys: Bool
    ) -> DecodedGenericTool? {
        var kvOrder: [String] = []
        var kvLower: [String: String] = [:]
        var rawMapValues: [String: Data] = [:]
        var standalone: [String] = []
        collectGenericToolWireData(
            nested,
            kvOrder: &kvOrder,
            kvLower: &kvLower,
            rawMapValues: &rawMapValues,
            standalone: &standalone,
            maxDepth: 4
        )

        let hasKnownToolKey = kvLower.keys.contains(where: { knownGenericToolArgKeys.contains($0) })
        let normalizedStandalone = standalone.compactMap { raw -> String? in
            let stripped = raw.hasPrefix("default_api:")
                ? String(raw.dropFirst("default_api:".count))
                : raw
            let trimmed = stripped.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        let explicitToolName = normalizedStandalone.first(where: { token in
            let lt = token.lowercased()
            return lt == "update_steps" || lt == "update_focus"
                || lt == "run_command" || lt == "search_web" || lt == "web_search"
                || lt == "grep_search" || lt == "find_by_name"
                || lt == "read_file" || lt == "edit_file" || lt == "write_file"
        })?.lowercased()

        if strictForKnownToolKeys && !hasKnownToolKey && explicitToolName == nil {
            return nil
        }

        let cmdLine = nonEmpty(kvLower["commandline"])
            ?? nonEmpty(kvLower["proposedcommandline"])
            ?? nonEmpty(kvLower["command"])
        let pathVal = nonEmpty(kvLower["path"])
            ?? nonEmpty(kvLower["filepath"])
            ?? nonEmpty(kvLower["fileuri"])
            ?? nonEmpty(kvLower["targetfile"])
        let queryVal = nonEmpty(kvLower["query"]) ?? nonEmpty(kvLower["pattern"])

        // 1. UI-control tools (`update_steps`, `update_focus`) — parsed into structured turn metadata
        // while keeping `ephemeralMessage` so raw payloads never render as standalone tool cards.
        let stepsVal = (kvLower["steps"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let parsedStepPlan: StepPlanPayload? = (cmdLine == nil && pathVal == nil && queryVal == nil && kvLower["steps"] != nil)
            ? (StepPlanPayload.parseFromJSONString(stepsVal) ?? decodeStepPlanFromProtobufValue(rawMapValues["steps"]))
            : nil
        let parsedFocus: String? = (cmdLine == nil && pathVal == nil && queryVal == nil)
            ? nonEmpty(kvLower["focus"])
            : nil
        let looksLikeStepsChecklist = kvLower["steps"] != nil && (
            parsedStepPlan != nil
                || (stepsVal.hasPrefix("[") && (stepsVal.contains("\"status\"") || stepsVal.contains("\"title\"")))
                || stepsVal.contains("in_progress")
                || stepsVal.contains("pending")
                || stepsVal.contains("done")
        )
        let isUiControlTool = explicitToolName == "update_steps"
            || explicitToolName == "update_focus"
            || parsedFocus != nil
            || (looksLikeStepsChecklist && cmdLine == nil && pathVal == nil && queryVal == nil)
        if isUiControlTool {
            return .housekeeping(focus: parsedFocus, stepPlan: parsedStepPlan)
        }

        // 2. Terminal command (`run_command`)
        if let cmdLine {
            let cwd = nonEmpty(kvLower["cwd"]) ?? "~"
            return .runCommand(
                RunCommandPayload(
                    commandId: "cmd-\(defaultIndex)",
                    commandLine: cmdLine,
                    proposedCommandLine: cmdLine,
                    cwd: cwd
                )
            )
        }

        // 3. Search (`search_web`, `grep_search`, `find_by_name`)
        if let queryVal {
            let isWeb = explicitToolName == "search_web"
                || explicitToolName == "web_search"
                || kvLower["domain"] != nil
            let scope = nonEmpty(kvLower["domain"])
                ?? nonEmpty(kvLower["searchpath"])
                ?? nonEmpty(kvLower["searchdirectory"])
                ?? (isWeb ? "web" : ".")
            return .search(SearchPayload(query: queryVal, scopeDirectory: scope, matchCount: 0))
        }

        // 4. Other generic tools: pick the cleanest human-readable summary, skipping technical arg keys
        let pathBaseName: String? = pathVal.map { rawPath in
            let clean = ResolvedEmbedResource.normalizePath(rawPath).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            if let last = clean.split(separator: "/").last, !last.isEmpty {
                return String(last)
            }
            return clean
        }

        let kvFallback: String? = {
            for k in kvOrder where !ignoredGenericArgKeys.contains(k) {
                guard let cleanV = nonEmpty(kvLower[k]) else { continue }
                let lv = cleanV.lowercased()
                if lv == "true" || lv == "false" || cleanV.allSatisfy(\.isNumber) || isTimestampStatusOutput(cleanV) {
                    continue
                }
                return cleanV
            }
            return nil
        }()

        let standaloneFallback = normalizedStandalone.first(where: { token in
            let lt = token.lowercased()
            return !ignoredGenericArgKeys.contains(lt)
                && lt != "true"
                && lt != "false"
                && !token.allSatisfy(\.isNumber)
                && !isTimestampStatusOutput(token)
        })

        let preferredSummaryKeys = [
            "toolsummary", "tool_summary", "description", "summary", "title"
        ]
        let secondarySummaryKeys = [
            "role", "prompt", "url", "question", "message", "reason"
        ]
        var rawChosen: String? = nil
        for key in preferredSummaryKeys {
            if let hit = nonEmpty(kvLower[key]) {
                rawChosen = hit
                break
            }
        }
        if rawChosen == nil {
            rawChosen = pathBaseName
        }
        if rawChosen == nil {
            for key in secondarySummaryKeys {
                if let hit = nonEmpty(kvLower[key]) {
                    rawChosen = hit
                    break
                }
            }
        }
        if rawChosen == nil {
            rawChosen = kvFallback ?? standaloneFallback
        }
        if rawChosen == nil
            && (kvLower["waitmsbeforeasync"] != nil || kvLower["bypasssandbox"] != nil || kvLower["isdaemon"] != nil) {
            rawChosen = "Ran command"
        }

        let truncated = rawChosen.map { $0.count > 240 ? String($0.prefix(240)) : $0 }
        return .generic(truncated)
    }

    /// Safely extracts readable UTF-8 strings from an unknown Protobuf submessage
    /// (up to 3 nested submessage levels) so future Desktop step/interaction types display
    /// meaningful context instead of raw binary wire bytes or vanishing.
    private static func extractReadableSummaryFromUnknownSubmessage(_ data: Data, depth: Int = 3) -> String? {
        guard !data.isEmpty, data.count <= 65_536 else { return nil }
        let deepTokens = extractOrderedReadableStringsDeep(data, maxDepth: depth)
        if !deepTokens.isEmpty {
            let joined = deepTokens.prefix(3).joined(separator: " · ")
            if !joined.isEmpty {
                return joined.count > 240 ? String(joined.prefix(240)) : joined
            }
        }
        for field in 1...8 {
            guard let bytes = extractMessageField(data, targetField: field) else { continue }
            if let candidate = nonEmpty(decodeValidatedUtf8String(bytes, allowNewlines: true)),
               isHumanReadableText(candidate) {
                return candidate.count > 240 ? String(candidate.prefix(240)) : candidate
            }
            if depth > 0, let nested = extractReadableSummaryFromUnknownSubmessage(bytes, depth: depth - 1) {
                return nested
            }
        }
        if let direct = nonEmpty(decodeValidatedUtf8String(data, allowNewlines: true)),
           isHumanReadableText(direct) {
            return direct.count > 240 ? String(direct.prefix(240)) : direct
        }
        return nil
    }

    private static func looksLikeEmbeddedProtobufSubmessage(_ bytes: Data) -> Bool {
        guard bytes.count >= 3, bytes[bytes.startIndex] == 0x0A else { return false }
        var offset = 0
        var wireType2Count = 0
        while offset < bytes.count {
            guard let tag = readVarint(from: bytes, offset: &offset) else { return false }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard (1...32).contains(fieldNumber) else { return false }
            switch wireType {
            case 0:
                guard readVarint(from: bytes, offset: &offset) != nil else { return false }
            case 2:
                guard let lenRaw = readVarint(from: bytes, offset: &offset) else { return false }
                let len = Int(lenRaw)
                guard len >= 1, offset + len <= bytes.count else { return false }
                offset += len
                wireType2Count += 1
            default:
                return false
            }
        }
        return offset == bytes.count && wireType2Count >= 1
    }

    private static func decodeValidatedUtf8String(
        _ bytes: Data,
        allowNewlines: Bool = true,
        allowAnsiEscape: Bool = false
    ) -> String? {
        guard !bytes.isEmpty, let decoded = String(data: bytes, encoding: .utf8) else { return nil }
        for scalar in decoded.unicodeScalars {
            let v = scalar.value
            if v == 0x7F || v == 0xFFFD { return nil }
            if v < 0x20 {
                let allowed = v == 0x09
                    || (allowNewlines && (v == 0x0A || v == 0x0D))
                    || (allowAnsiEscape && v == 0x1B)
                if !allowed { return nil }
            }
        }
        if allowNewlines && !allowAnsiEscape && looksLikeEmbeddedProtobufSubmessage(bytes) {
            return nil
        }
        return decoded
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

    private static func decodeCodeActionSubmessage(
        _ nested: Data,
        allowEmptyUri: Bool
    ) -> CodeActionPayload? {
        let directUri: String? = {
            if let f1 = nonEmpty(extractStringField(nested, targetField: 1, allowNewlines: false)),
               looksLikeCodeActionFilePath(f1) {
                return f1.trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if let f11 = nonEmpty(extractNestedStringField(nested, outerField: 1, innerField: 1, allowNewlines: false)),
               looksLikeCodeActionFilePath(f11) {
                return f11.trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return nil
        }()
        let uri = directUri ?? extractDeepFileUriFromSubmessage(nested, maxDepth: 5)
        if uri == nil && !allowEmptyUri { return nil }

        let descCandidates: [String?] = [
            extractStringField(nested, targetField: 4, allowNewlines: false),
            extractStringField(nested, targetField: 2, allowNewlines: false)
        ]
        let desc = descCandidates.compactMap { cand -> String? in
            guard let trimmed = nonEmpty(cand)?.trimmingCharacters(in: .whitespacesAndNewlines) else { return nil }
            guard isHumanReadableText(trimmed),
                  !looksLikeCodeActionFilePath(trimmed),
                  !trimmed.contains("@@ -") else { return nil }
            return trimmed
        }.first ?? ""

        let resolvedUri = uri ?? ""
        let lowerUri = resolvedUri.lowercased()
        let isArtifact = !resolvedUri.isEmpty && (lowerUri.contains("/.gemini/") || lowerUri.contains("/brain/"))

        let diffLines = extractUnifiedDiffLinesFromSubmessage(nested, maxDepth: 4)
        let additions = diffLines.filter { $0.hasPrefix("+") && !$0.hasPrefix("+++") }.count
        let deletions = diffLines.filter { $0.hasPrefix("-") && !$0.hasPrefix("---") }.count

        var capturedContent: String? = nil
        if !resolvedUri.isEmpty && (ResolvedEmbedResource.isEmbeddableTextArtifactPath(resolvedUri) || isArtifact) {
            let candidates: [String?] = [
                extractStringField(nested, targetField: 2),
                extractStringField(nested, targetField: 3),
                extractNestedStringField(nested, outerField: 1, innerField: 2),
                extractNestedStringField(nested, outerField: 1, innerField: 3),
                extractNestedStringField(nested, outerField: 2, innerField: 2)
            ]
            for cand in candidates {
                if let c = cand, c.utf8.count <= 524_288, Self.looksLikeArtifactDocument(c, forURI: resolvedUri) {
                    capturedContent = c
                    break
                }
            }
        }

        return CodeActionPayload(
            targetFileUri: resolvedUri,
            description: desc,
            additions: additions,
            deletions: deletions,
            isArtifactFile: isArtifact,
            diffPreviewLines: diffLines,
            fileContent: capturedContent
        )
    }

    private static func looksLikeCodeActionFilePath(_ raw: String?) -> Bool {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !trimmed.isEmpty, trimmed.count <= 1024 else { return false }
        guard !CodeActionPayload.isPlaceholderUri(trimmed) else { return false }
        guard !trimmed.contains("\n"), !trimmed.contains("\r") else { return false }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") || lower.hasPrefix("data:") { return false }
        if lower.hasPrefix("file://") { return trimmed.count > 8 }
        if trimmed.hasPrefix("@@") || trimmed.hasPrefix("{") || trimmed.hasPrefix("<") { return false }
        guard let slashIdx = trimmed.lastIndex(of: "/") else { return false }
        let lastSeg = String(trimmed[trimmed.index(after: slashIdx)...])
        guard !lastSeg.isEmpty, !lastSeg.hasPrefix("-") else { return false }
        if lastSeg.contains(" ") && !lastSeg.contains(".") { return false }
        if trimmed.hasPrefix("/") {
            let slashCount = trimmed.filter { $0 == "/" }.count
            return !trimmed.contains("  ") && (lastSeg.contains(".") || slashCount >= 2)
        }
        return lastSeg.contains(".") && !trimmed.contains(": ") && !trimmed.contains("  ")
    }

    private static func extractDeepFileUriFromSubmessage(_ data: Data, maxDepth: Int = 5) -> String? {
        var fallbackPath: String? = nil

        func walk(_ bytes: Data, depth: Int) -> String? {
            guard !bytes.isEmpty, bytes.count <= 262_144, depth >= 0 else { return nil }
            var offset = 0
            var visited = 0
            while offset < bytes.count && visited < 64 {
                visited += 1
                guard let tag = readVarint(from: bytes, offset: &offset) else { break }
                let fieldNumber = Int(tag >> 3)
                let wireType = Int(tag & 0x07)
                guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { break }
                if wireType == 2 {
                    guard let slice = readLengthDelimited(from: bytes, offset: &offset) else { break }
                    if slice.isEmpty { continue }
                    if slice.count <= 1024,
                       let candidate = decodeValidatedUtf8String(slice, allowNewlines: false),
                       looksLikeCodeActionFilePath(candidate) {
                        let trimmed = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
                        if trimmed.lowercased().hasPrefix("file://") {
                            return trimmed
                        }
                        if fallbackPath == nil {
                            fallbackPath = trimmed
                        }
                        continue
                    }
                    if depth > 0 && slice.count <= 262_144,
                       let nestedHit = walk(slice, depth: depth - 1) {
                        return nestedHit
                    }
                } else {
                    skipField(wireType: wireType, data: bytes, offset: &offset)
                }
            }
            return nil
        }

        return walk(data, depth: maxDepth) ?? fallbackPath
    }

    private static func extractUnifiedDiffLinesFromSubmessage(_ data: Data, maxDepth: Int = 4) -> [String] {
        func walk(_ bytes: Data, depth: Int) -> [String]? {
            guard !bytes.isEmpty, bytes.count <= 262_144, depth >= 0 else { return nil }
            var offset = 0
            var visited = 0
            while offset < bytes.count && visited < 64 {
                visited += 1
                guard let tag = readVarint(from: bytes, offset: &offset) else { break }
                let fieldNumber = Int(tag >> 3)
                let wireType = Int(tag & 0x07)
                guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { break }
                if wireType == 2 {
                    guard let slice = readLengthDelimited(from: bytes, offset: &offset) else { break }
                    if slice.isEmpty || slice.count > 262_144 { continue }
                    if let text = decodeValidatedUtf8String(slice, allowNewlines: true),
                       text.contains("\n"),
                       (text.contains("@@ -") || (text.hasPrefix("--- ") && text.contains("\n+++ "))) {
                        let lines = Array(text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n").prefix(1200))
                        if lines.contains(where: { $0.hasPrefix("+") && !$0.hasPrefix("+++") }) ||
                            lines.contains(where: { $0.hasPrefix("-") && !$0.hasPrefix("---") }) {
                            return lines
                        }
                    }
                    if depth > 0, let nested = walk(slice, depth: depth - 1) {
                        return nested
                    }
                } else {
                    skipField(wireType: wireType, data: bytes, offset: &offset)
                }
            }
            return nil
        }
        return walk(data, depth: maxDepth) ?? []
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

    private static func extractRepeatedMessageField(_ data: Data, targetField: Int) -> [Data] {
        var offset = 0
        var results: [Data] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                if let sub = readLengthDelimited(from: data, offset: &offset) {
                    results.append(sub)
                }
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return results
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

    private static func extractNestedStringField(
        _ data: Data,
        outerField: Int,
        innerField: Int,
        allowNewlines: Bool = true,
        allowAnsiEscape: Bool = false
    ) -> String? {
        guard let nested = extractMessageField(data, targetField: outerField) else { return nil }
        return extractStringField(
            nested,
            targetField: innerField,
            allowNewlines: allowNewlines,
            allowAnsiEscape: allowAnsiEscape
        )
    }

    private static func extractSingleLineStringField(_ data: Data, targetField: Int) -> String? {
        nonEmpty(extractStringField(data, targetField: targetField, allowNewlines: false))
    }

    private static func extractStringField(
        _ data: Data,
        targetField: Int,
        allowNewlines: Bool = true,
        allowAnsiEscape: Bool = false
    ) -> String? {
        var offset = 0
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                guard let bytes = readLengthDelimited(from: data, offset: &offset) else { return nil }
                return decodeValidatedUtf8String(bytes, allowNewlines: allowNewlines, allowAnsiEscape: allowAnsiEscape)
            } else {
                skipField(wireType: wireType, data: data, offset: &offset)
            }
        }
        return nil
    }

    private static func extractRepeatedStringField(
        _ data: Data,
        targetField: Int,
        allowNewlines: Bool = true
    ) -> [String] {
        var offset = 0
        var results: [String] = []
        while offset < data.count {
            guard let tag = readVarint(from: data, offset: &offset) else { break }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if fieldNumber == targetField && wireType == 2 {
                if let bytes = readLengthDelimited(from: data, offset: &offset),
                   let s = decodeValidatedUtf8String(bytes, allowNewlines: allowNewlines),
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
