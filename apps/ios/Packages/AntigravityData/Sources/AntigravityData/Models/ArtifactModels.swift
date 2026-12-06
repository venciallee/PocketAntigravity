import Foundation

public enum ArtifactKind: String, ResilientStringEnum {
    case implementationPlan
    case walkthrough
    case taskList
    case generativeUIHTML
    case urlBookmark
    case pdfDocument
    case jupyterNotebook
    case imageAsset
    case videoAsset
    /// Forward-compatible fallback for unrecognized artifact kinds produced by newer Desktop hosts.
    case unsupportedAsset

    public static var unknownFallback: ArtifactKind { .unsupportedAsset }
}

/// Represents an Antigravity artifact (`GetArtifactSnapshots` / `GetRevisionArtifact`).
public struct ArtifactSnapshot: Codable, Sendable, Equatable, Identifiable {
    public var id: String { artifactPath }
    public var artifactPath: String
    public var title: String
    public var summary: String
    public var kind: ArtifactKind
    public var rawKindName: String?
    public var content: String
    public var requestFeedback: Bool
    public var userFacing: Bool
    public var version: Int
    public var updatedAt: Date

    public init(
        artifactPath: String,
        title: String,
        summary: String,
        kind: ArtifactKind,
        content: String,
        requestFeedback: Bool = false,
        userFacing: Bool = true,
        version: Int = 1,
        updatedAt: Date = Date(),
        rawKindName: String? = nil
    ) {
        self.artifactPath = artifactPath
        self.title = title
        self.summary = summary
        self.kind = kind
        self.rawKindName = rawKindName
        self.content = content
        self.requestFeedback = requestFeedback
        self.userFacing = userFacing
        self.version = version
        self.updatedAt = updatedAt
    }

    private enum CodingKeys: String, CodingKey {
        case artifactPath, title, summary, kind, rawKindName, content, requestFeedback, userFacing, version, updatedAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.artifactPath = try container.decode(String.self, forKey: .artifactPath)
        self.title = try container.decodeIfPresent(String.self, forKey: .title) ?? ""
        self.summary = try container.decodeIfPresent(String.self, forKey: .summary) ?? ""
        self.kind = try container.decodeIfPresent(ArtifactKind.self, forKey: .kind) ?? .unsupportedAsset
        self.rawKindName = try container.decodeIfPresent(String.self, forKey: .rawKindName)
        self.content = try container.decodeIfPresent(String.self, forKey: .content) ?? ""
        self.requestFeedback = try container.decodeIfPresent(Bool.self, forKey: .requestFeedback) ?? false
        self.userFacing = try container.decodeIfPresent(Bool.self, forKey: .userFacing) ?? true
        self.version = try container.decodeIfPresent(Int.self, forKey: .version) ?? 1
        self.updatedAt = try container.decodeIfPresent(Date.self, forKey: .updatedAt) ?? Date()
    }
}

// MARK: - Remote Artifact & `<agent-embed>` Resource Resolution Models

public enum EmbedResourceSource: String, ResilientStringEnum, Equatable {
    case trajectoryStep
    case artifactSnapshot
    case remoteHost
    case directNetwork
    case inlineDataURI

    public static var unknownFallback: EmbedResourceSource { .remoteHost }
}

/// Resolved content backing an `<agent-embed src="file:///...">`, standalone image, or artifact preview.
public struct ResolvedEmbedResource: Codable, Sendable, Equatable {
    public var uri: String
    public var normalizedPath: String
    public var mimeType: String
    public var textContent: String?
    public var binaryData: Data?
    public var source: EmbedResourceSource

    public init(
        uri: String,
        normalizedPath: String? = nil,
        mimeType: String,
        textContent: String? = nil,
        binaryData: Data? = nil,
        source: EmbedResourceSource
    ) {
        self.uri = uri
        self.normalizedPath = normalizedPath ?? Self.normalizePath(uri)
        self.mimeType = mimeType
        self.textContent = textContent
        self.binaryData = binaryData
        self.source = source
    }

    public var isHTML: Bool {
        mimeType.lowercased().contains("html") || normalizedPath.lowercased().hasSuffix(".html") || normalizedPath.lowercased().hasSuffix(".htm")
    }

    public var isSVG: Bool {
        mimeType.lowercased().contains("svg") || normalizedPath.lowercased().hasSuffix(".svg")
    }

    public var isImage: Bool {
        let lowerPath = normalizedPath.lowercased()
        return (mimeType.lowercased().hasPrefix("image/") && !isSVG)
            || lowerPath.hasSuffix(".png")
            || lowerPath.hasSuffix(".jpg")
            || lowerPath.hasSuffix(".jpeg")
            || lowerPath.hasSuffix(".webp")
            || lowerPath.hasSuffix(".gif")
            || lowerPath.hasSuffix(".heic")
            || lowerPath.hasSuffix(".bmp")
            || lowerPath.hasSuffix(".ico")
    }

    public var isVideo: Bool {
        let lowerPath = normalizedPath.lowercased()
        return mimeType.lowercased().hasPrefix("video/")
            || lowerPath.hasSuffix(".mp4")
            || lowerPath.hasSuffix(".mov")
            || lowerPath.hasSuffix(".webm")
            || lowerPath.hasSuffix(".m4v")
    }

    public var isPDF: Bool {
        mimeType.lowercased().contains("pdf") || normalizedPath.lowercased().hasSuffix(".pdf")
    }

    public static func normalizePath(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.lowercased().hasPrefix("file://") {
            s = String(s.dropFirst("file://".count))
        }
        if let decoded = s.removingPercentEncoding {
            s = decoded
        }
        if let hashIdx = s.firstIndex(of: "#") {
            s = String(s[..<hashIdx])
        }
        if let queryIdx = s.firstIndex(of: "?") {
            s = String(s[..<queryIdx])
        }
        return s
    }

    public static func toFileURIIfLocalPath(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return trimmed }
        let noFrag = trimmed.split(separator: "#", maxSplits: 1).first.map(String.init) ?? trimmed
        let cleaned = noFrag.split(separator: "?", maxSplits: 1).first.map(String.init) ?? noFrag
        if cleaned.contains("://") {
            return cleaned
        }
        return cleaned.hasPrefix("/") ? "file://\(cleaned)" : "file:///\(cleaned)"
    }

    public static func inferredMimeType(for rawPathOrURI: String) -> String {
        let lower = normalizePath(rawPathOrURI).lowercased()
        if lower.hasSuffix(".html") || lower.hasSuffix(".htm") { return "text/html" }
        if lower.hasSuffix(".svg") { return "image/svg+xml" }
        if lower.hasSuffix(".png") { return "image/png" }
        if lower.hasSuffix(".jpg") || lower.hasSuffix(".jpeg") { return "image/jpeg" }
        if lower.hasSuffix(".webp") { return "image/webp" }
        if lower.hasSuffix(".gif") { return "image/gif" }
        if lower.hasSuffix(".heic") { return "image/heic" }
        if lower.hasSuffix(".bmp") { return "image/bmp" }
        if lower.hasSuffix(".ico") { return "image/x-icon" }
        if lower.hasSuffix(".mp4") || lower.hasSuffix(".m4v") { return "video/mp4" }
        if lower.hasSuffix(".mov") { return "video/quicktime" }
        if lower.hasSuffix(".webm") { return "video/webm" }
        if lower.hasSuffix(".pdf") { return "application/pdf" }
        if lower.hasSuffix(".mp3") { return "audio/mpeg" }
        if lower.hasSuffix(".wav") { return "audio/wav" }
        if lower.hasSuffix(".m4a") { return "audio/mp4" }
        if lower.hasSuffix(".ogg") { return "audio/ogg" }
        if lower.hasSuffix(".md") || lower.hasSuffix(".markdown") { return "text/markdown" }
        if lower.hasSuffix(".json") { return "application/json" }
        if lower.hasSuffix(".css") { return "text/css" }
        if lower.hasSuffix(".js") { return "application/javascript" }
        return "text/plain"
    }

    public static func isEmbeddableTextArtifactPath(_ rawPathOrURI: String) -> Bool {
        let lower = normalizePath(rawPathOrURI).lowercased()
        return lower.hasSuffix(".html")
            || lower.hasSuffix(".htm")
            || lower.hasSuffix(".svg")
            || lower.hasSuffix(".md")
            || lower.hasSuffix(".markdown")
            || lower.hasSuffix(".mmd")
            || lower.hasSuffix(".mermaid")
            || lower.hasSuffix(".json")
    }

    public static func isPreviewableArtifactPath(_ rawPathOrURI: String) -> Bool {
        let lower = normalizePath(rawPathOrURI).lowercased()
        return isEmbeddableTextArtifactPath(rawPathOrURI)
            || lower.hasSuffix(".png")
            || lower.hasSuffix(".jpg")
            || lower.hasSuffix(".jpeg")
            || lower.hasSuffix(".webp")
            || lower.hasSuffix(".gif")
            || lower.hasSuffix(".heic")
            || lower.hasSuffix(".bmp")
            || lower.hasSuffix(".ico")
            || lower.hasSuffix(".mp4")
            || lower.hasSuffix(".mov")
            || lower.hasSuffix(".webm")
            || lower.hasSuffix(".m4v")
            || lower.hasSuffix(".pdf")
    }

    /// Strict UTF-8 decode for text previews. Returns `nil` for binary payloads (invalid UTF-8 or NUL bytes),
    /// so files like `.docx` or `.zip` are never rendered as garbled text (parity with KMP `decodePreviewTextOrNull`).
    public static func decodePreviewText(_ data: Data) -> String? {
        guard !data.contains(0) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    /// Decodes a `data:<mime>[;base64],<payload>` URI directly into a `ResolvedEmbedResource`.
    public static func decodeDataURI(_ rawURI: String) -> ResolvedEmbedResource? {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.lowercased().hasPrefix("data:"),
              let commaIdx = trimmed.firstIndex(of: ",") else {
            return nil
        }
        let header = String(trimmed[trimmed.index(trimmed.startIndex, offsetBy: 5)..<commaIdx])
        let payload = String(trimmed[trimmed.index(after: commaIdx)...])
        let parts = header.split(separator: ";").map(String.init)
        let mime = (parts.first?.isEmpty == false) ? parts[0] : "text/plain"
        let isBase64 = parts.contains { $0.lowercased() == "base64" }

        if isBase64 {
            guard let data = Data(base64Encoded: payload, options: .ignoreUnknownCharacters) else {
                return nil
            }
            let text = mime.lowercased().hasPrefix("text/") || mime.lowercased().contains("svg")
                ? decodePreviewText(data)
                : nil
            return ResolvedEmbedResource(
                uri: trimmed,
                normalizedPath: trimmed,
                mimeType: mime,
                textContent: text,
                binaryData: data,
                source: .inlineDataURI
            )
        } else {
            let decodedText = payload.removingPercentEncoding ?? payload
            return ResolvedEmbedResource(
                uri: trimmed,
                normalizedPath: trimmed,
                mimeType: mime,
                textContent: decodedText,
                binaryData: Data(decodedText.utf8),
                source: .inlineDataURI
            )
        }
    }
}

// MARK: - Implementation Plan Review Models (UE11)

/// Proposed file modification or addition inside `ImplementationPlanReviewViewController` (`UE11`).
public struct PlanProposedFileChange: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var changeKind: String
    public var filePath: String
    public var summaryText: String
    public var highlightedSpan: String?
    public var isSelectedForCallout: Bool

    public init(
        id: String,
        changeKind: String,
        filePath: String,
        summaryText: String,
        highlightedSpan: String? = nil,
        isSelectedForCallout: Bool = false
    ) {
        self.id = id
        self.changeKind = changeKind
        self.filePath = filePath
        self.summaryText = summaryText
        self.highlightedSpan = highlightedSpan
        self.isSelectedForCallout = isSelectedForCallout
    }
}

/// Inline review comment anchored to a quoted text span in an Implementation Plan (`UE11`).
public struct PlanInlineComment: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var authorInitials: String
    public var authorName: String
    public var statusLabel: String
    public var targetFilePath: String
    public var quotedSpan: String
    public var body: String

    public init(
        id: String = UUID().uuidString,
        authorInitials: String = "WL",
        authorName: String = "You",
        statusLabel: String = "Pending",
        targetFilePath: String,
        quotedSpan: String,
        body: String
    ) {
        self.id = id
        self.authorInitials = authorInitials
        self.authorName = authorName
        self.statusLabel = statusLabel
        self.targetFilePath = targetFilePath
        self.quotedSpan = quotedSpan
        self.body = body
    }
}

// MARK: - Multi-Turn Line-Level Diff Review Models (UE12 + Git VCS)

public struct DiffLine: Codable, Sendable, Equatable, Identifiable {
    public enum Kind: String, ResilientStringEnum {
        case context
        case addition
        case deletion
        case hunkHeader

        public static var unknownFallback: Kind { .context }
    }

    public var id: Int
    public var kind: Kind
    public var oldLineNumber: Int?
    public var newLineNumber: Int?
    public var text: String
    public var wordHighlightRange: String?
    public var emphasizedRanges: [Range<Int>]

    public init(
        id: Int,
        kind: Kind,
        oldLineNumber: Int? = nil,
        newLineNumber: Int? = nil,
        text: String,
        wordHighlightRange: String? = nil,
        emphasizedRanges: [Range<Int>] = []
    ) {
        self.id = id
        self.kind = kind
        self.oldLineNumber = oldLineNumber
        self.newLineNumber = newLineNumber
        self.text = text
        self.wordHighlightRange = wordHighlightRange
        self.emphasizedRanges = emphasizedRanges
    }

    public var displayLineNumber: Int? {
        newLineNumber ?? oldLineNumber
    }
}

public struct FilePatchDiff: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(turnNumber):\(filePath)" }
    public var turnNumber: Int
    public var filePath: String
    public var additions: Int
    public var deletions: Int
    public var hunkHeader: String
    public var isReviewed: Bool
    public var statusLetter: GitFileStatusLetter
    public var isStaged: Bool
    public var compareScope: DiffCompareMode
    public var lines: [DiffLine]

    public init(
        turnNumber: Int = 3,
        filePath: String,
        additions: Int,
        deletions: Int,
        hunkHeader: String = "@@ -18,9 +18,27 @@ Allow",
        isReviewed: Bool = false,
        statusLetter: GitFileStatusLetter = .modified,
        isStaged: Bool = false,
        compareScope: DiffCompareMode = .turn,
        lines: [DiffLine]
    ) {
        self.turnNumber = turnNumber
        self.filePath = filePath
        self.additions = additions
        self.deletions = deletions
        self.hunkHeader = hunkHeader
        self.isReviewed = isReviewed
        self.statusLetter = statusLetter
        self.isStaged = isStaged
        self.compareScope = compareScope
        self.lines = lines
    }

    public static func parseUnifiedDiffText(_ unifiedDiff: String) -> [DiffLine] {
        guard !unifiedDiff.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return [] }
        let normalized = unifiedDiff.replacingOccurrences(of: "\r\n", with: "\n")
        return parseUnifiedDiffLines(normalized.components(separatedBy: "\n"))
    }

    public static func parseUnifiedDiffLines(_ rawLines: [String], startLineHint: Int? = nil) -> [DiffLine] {
        guard !rawLines.isEmpty else { return [] }
        var result: [DiffLine] = []
        result.reserveCapacity(rawLines.count)
        var oldNum = max(1, startLineHint ?? 1)
        var newNum = max(1, startLineHint ?? 1)
        for (idx, rawLine) in rawLines.enumerated() {
            if rawLine.hasPrefix("@@") {
                if let (o, n) = parseHunkStartLines(rawLine) {
                    oldNum = o
                    newNum = n
                }
                result.append(DiffLine(id: idx, kind: .hunkHeader, text: rawLine))
            } else if rawLine.hasPrefix("---") || rawLine.hasPrefix("+++") {
                continue
            } else if rawLine.hasPrefix("+") {
                result.append(
                    DiffLine(
                        id: idx,
                        kind: .addition,
                        oldLineNumber: nil,
                        newLineNumber: newNum,
                        text: String(rawLine.dropFirst())
                    )
                )
                newNum += 1
            } else if rawLine.hasPrefix("-") {
                result.append(
                    DiffLine(
                        id: idx,
                        kind: .deletion,
                        oldLineNumber: oldNum,
                        newLineNumber: nil,
                        text: String(rawLine.dropFirst())
                    )
                )
                oldNum += 1
            } else {
                let content = rawLine.hasPrefix(" ") ? String(rawLine.dropFirst()) : rawLine
                result.append(
                    DiffLine(
                        id: idx,
                        kind: .context,
                        oldLineNumber: oldNum,
                        newLineNumber: newNum,
                        text: content
                    )
                )
                oldNum += 1
                newNum += 1
            }
        }
        return result
    }

    public static func cleanDisplayFilePath(_ rawUri: String) -> String {
        var cleaned = rawUri.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix("file://") {
            cleaned = String(cleaned.dropFirst("file://".count))
        }
        if let decoded = cleaned.removingPercentEncoding {
            cleaned = decoded
        }
        while cleaned.count > 1 && cleaned.hasSuffix("/") {
            cleaned.removeLast()
        }
        guard !cleaned.isEmpty else { return rawUri.trimmingCharacters(in: .whitespacesAndNewlines) }
        if cleaned.hasPrefix("/") {
            let segments = cleaned.split(separator: "/").map(String.init)
            if segments.count >= 4 && (segments[0] == "Users" || segments[0] == "home") {
                let markers: Set<String> = ["workspace", "code", "repos", "projects", "src"]
                if let repoIdx = segments.firstIndex(where: { markers.contains($0) }),
                   repoIdx >= 1,
                   repoIdx + 2 < segments.count {
                    return segments[(repoIdx + 2)...].joined(separator: "/")
                }
                return segments.suffix(3).joined(separator: "/")
            }
        }
        return cleaned
    }

    public static func matchesFilePath(_ candidate: String, _ target: String) -> Bool {
        let normA = normalizeComparisonPath(candidate)
        let normB = normalizeComparisonPath(target)
        guard !normA.isEmpty, !normB.isEmpty else { return false }
        if normA == normB { return true }
        if normA.hasSuffix("/\(normB)") || normB.hasSuffix("/\(normA)") { return true }
        let baseA = (normA as NSString).lastPathComponent
        let baseB = (normB as NSString).lastPathComponent
        return !baseA.isEmpty && baseA == baseB && (!normA.contains("/") || !normB.contains("/"))
    }

    public static func synthesizeFromSteps(_ steps: [CascadeStep]) -> [FilePatchDiff] {
        struct Acc {
            let displayPath: String
            var turnNumber: Int
            var additions: Int
            var deletions: Int
            var hunkHeader: String
            var statusLetter: GitFileStatusLetter
            var lines: [DiffLine]
        }

        var orderedKeys: [String] = []
        var byKey: [String: Acc] = [:]
        var currentTurn = 0

        for step in steps {
            if step.type == .userInput {
                currentTurn += 1
                continue
            }
            guard let ca = step.codeAction, !ca.isArtifactFile, ca.hasResolvedFilePath else { continue }

            let turn = max(1, currentTurn)
            let displayPath = cleanDisplayFilePath(ca.targetFileUri)
            let key = normalizeComparisonPath(displayPath)

            let parsedLines: [DiffLine]
            if !ca.diffPreviewLines.isEmpty {
                parsedLines = parseUnifiedDiffLines(ca.diffPreviewLines, startLineHint: ca.startLine)
            } else if let content = ca.fileContent, !content.isEmpty {
                let rawContentLines = content
                    .replacingOccurrences(of: "\r\n", with: "\n")
                    .components(separatedBy: "\n")
                    .prefix(800)
                parsedLines = rawContentLines.enumerated().map { idx, lineText in
                    DiffLine(
                        id: idx,
                        kind: .addition,
                        oldLineNumber: nil,
                        newLineNumber: idx + 1,
                        text: lineText
                    )
                }
            } else {
                parsedLines = []
            }

            let inferredAdds = ca.additions > 0
                ? ca.additions
                : parsedLines.filter { $0.kind == .addition }.count
            let inferredDels = ca.deletions > 0
                ? ca.deletions
                : parsedLines.filter { $0.kind == .deletion }.count
            let firstHunk = parsedLines.first(where: { $0.kind == .hunkHeader })?.text ?? ""
            let isNewFile = inferredDels == 0 && (
                ca.description.localizedCaseInsensitiveContains("creat")
                    || ((ca.fileContent?.isEmpty == false) && ca.diffPreviewLines.isEmpty)
            )

            if var existing = byKey[key] {
                existing.turnNumber = turn
                existing.additions += inferredAdds
                existing.deletions += inferredDels
                if existing.hunkHeader.isEmpty && !firstHunk.isEmpty {
                    existing.hunkHeader = firstHunk
                }
                if !parsedLines.isEmpty {
                    let baseId = existing.lines.count
                    for (idx, line) in parsedLines.enumerated() {
                        var copy = line
                        copy.id = baseId + idx
                        existing.lines.append(copy)
                    }
                }
                byKey[key] = existing
            } else {
                orderedKeys.append(key)
                byKey[key] = Acc(
                    displayPath: displayPath,
                    turnNumber: turn,
                    additions: inferredAdds,
                    deletions: inferredDels,
                    hunkHeader: firstHunk,
                    statusLetter: isNewFile ? .added : .modified,
                    lines: parsedLines
                )
            }
        }

        return orderedKeys.compactMap { key -> FilePatchDiff? in
            guard let acc = byKey[key] else { return nil }
            return FilePatchDiff(
                turnNumber: acc.turnNumber,
                filePath: acc.displayPath,
                additions: acc.additions,
                deletions: acc.deletions,
                hunkHeader: acc.hunkHeader,
                isReviewed: false,
                statusLetter: acc.statusLetter,
                isStaged: false,
                compareScope: .agentEdits,
                lines: acc.lines
            )
        }
    }

    private static func normalizeComparisonPath(_ raw: String) -> String {
        var norm = cleanDisplayFilePath(raw).trimmingCharacters(in: .whitespacesAndNewlines)
        while norm.hasPrefix("/") {
            norm.removeFirst()
        }
        return norm.lowercased()
    }

    private static func parseHunkStartLines(_ header: String) -> (Int, Int)? {
        guard let minusIdx = header.firstIndex(of: "-") else { return nil }
        let afterMinus = header.index(after: minusIdx)
        guard let oldStart = readLeadingInt(header, from: afterMinus) else { return nil }
        guard let plusIdx = header[afterMinus...].firstIndex(of: "+") else {
            return (max(1, oldStart), max(1, oldStart))
        }
        let afterPlus = header.index(after: plusIdx)
        let newStart = readLeadingInt(header, from: afterPlus) ?? oldStart
        return (max(1, oldStart), max(1, newStart))
    }

    private static func readLeadingInt(_ s: String, from start: String.Index) -> Int? {
        var idx = start
        var value = 0
        var found = false
        while idx < s.endIndex, let ascii = s[idx].asciiValue, ascii >= 48, ascii <= 57 {
            value = value * 10 + Int(ascii - 48)
            found = true
            idx = s.index(after: idx)
        }
        return found ? value : nil
    }
}

/// Inline review annotation attached to a specific line in `TurnDiffReviewViewController` (`UE12`).
public struct DiffLineComment: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var filePath: String
    public var lineNumber: Int
    public var body: String
    public var sentToAgent: Bool
    public var author: String
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        filePath: String,
        lineNumber: Int,
        body: String,
        sentToAgent: Bool = false,
        author: String = "You",
        createdAt: Date = Date()
    ) {
        self.id = id
        self.filePath = filePath
        self.lineNumber = lineNumber
        self.body = body
        self.sentToAgent = sentToAgent
        self.author = author
        self.createdAt = createdAt
    }

    public var commentText: String {
        get { body }
        set { body = newValue }
    }
}

public typealias DiffLineReviewComment = DiffLineComment
