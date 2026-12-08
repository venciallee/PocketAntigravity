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

    public var isUserVisibleArtifact: Bool {
        userFacing && !Self.isInternalOrUploadedPath(artifactPath)
    }

    /// Returns `true` for user-uploaded attachments (`.user_uploaded/`, `uploaded_media_*`)
    /// and internal scratch/log/metadata files that must never surface as user-facing
    /// artifacts or Implementation Plans (1:1 parity with KMP `ArtifactSnapshot.isInternalOrUploadedPath`).
    public static func isInternalOrUploadedPath(_ path: String) -> Bool {
        let normalized = ResolvedEmbedResource.normalizePath(path)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        guard !normalized.isEmpty else { return true }
        if normalized.contains("/.user_uploaded/")
            || normalized.contains("/.system_generated/")
            || normalized.contains("/scratch/") {
            return true
        }
        let base = (normalized as NSString).lastPathComponent
        guard !base.isEmpty else { return true }
        if base.hasPrefix("uploaded_media_") || base.hasPrefix(".") {
            return true
        }
        if base == "transcript.jsonl"
            || base == "transcript_full.jsonl"
            || base.hasSuffix(".metadata.json")
            || base.hasSuffix(".resolved") {
            return true
        }
        return false
    }

    /// Infers `ArtifactKind` from an explicit kind token or file path without misclassifying
    /// arbitrary extensionless files (such as `uploaded_media_0_*`) as `.implementationPlan`.
    public static func inferKind(
        rawKindStr: String?,
        path: String,
        hasUrlPayload: Bool = false
    ) -> (kind: ArtifactKind, rawKindName: String?) {
        if let rawKindStr, !rawKindStr.isEmpty {
            if let parsed = ArtifactKind(rawValue: rawKindStr) {
                return (parsed, parsed == .unsupportedAsset ? rawKindStr : nil)
            }
            return (.unsupportedAsset, rawKindStr)
        }
        if hasUrlPayload { return (.urlBookmark, nil) }
        let lower = path.lowercased()
        let ext = (path as NSString).pathExtension.lowercased()
        let category = ResolvedEmbedResource.fileCategory(for: path)
        if category == .pdf { return (.pdfDocument, nil) }
        if lower.hasSuffix(".ipynb") { return (.jupyterNotebook, nil) }
        if category == .image { return (.imageAsset, nil) }
        if category == .video { return (.videoAsset, nil) }
        if category == .html { return (.generativeUIHTML, nil) }
        if lower.hasSuffix(".url.json") { return (.urlBookmark, nil) }
        if lower.contains("walkthrough") && (ext.isEmpty || ext == "md" || ext == "markdown" || ext == "txt") {
            return (.walkthrough, nil)
        }
        if lower.contains("task") && (ext.isEmpty || ext == "md" || ext == "markdown" || ext == "txt") {
            return (.taskList, nil)
        }
        if ext == "md" || ext == "markdown" || ext == "txt" {
            return (.implementationPlan, nil)
        }
        if ext.isEmpty && lower.contains("plan") {
            return (.implementationPlan, nil)
        }
        return (.unsupportedAsset, ext.isEmpty ? nil : ext.uppercased())
    }

    /// Synthesizes user-visible artifacts from trajectory steps (`codeAction` with `isArtifactFile`)
    /// so Cloud Direct and hosts without `GetArtifactSnapshots` still surface real conversation artifacts.
    public static func synthesizeFromSteps(_ steps: [CascadeStep]) -> [ArtifactSnapshot] {
        var orderedKeys: [String] = []
        var byKey: [String: ArtifactSnapshot] = [:]
        for step in steps {
            guard let ca = step.codeAction, ca.isArtifactFile, ca.hasResolvedFilePath else { continue }
            let path = ca.targetFileUri.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !path.isEmpty, !isInternalOrUploadedPath(path) else { continue }
            let key = ResolvedEmbedResource.normalizePath(path).lowercased()
            guard !key.isEmpty else { continue }
            let inferred = inferKind(rawKindStr: nil, path: path)
            let base = (ResolvedEmbedResource.normalizePath(path) as NSString).lastPathComponent
            let title = base.isEmpty ? path : base
            let existing = byKey[key]
            let nextContent = (ca.fileContent?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false ? ca.fileContent : nil)
                ?? existing?.content
                ?? ""
            let nextSummary = (!ca.description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? ca.description : nil)
                ?? existing?.summary
                ?? ""
            if existing == nil {
                orderedKeys.append(key)
            }
            byKey[key] = ArtifactSnapshot(
                artifactPath: path,
                title: title,
                summary: nextSummary,
                kind: inferred.kind,
                content: nextContent,
                requestFeedback: existing?.requestFeedback ?? false,
                userFacing: true,
                version: (existing?.version ?? 0) + 1,
                rawKindName: inferred.rawKindName
            )
        }
        return orderedKeys.compactMap { byKey[$0] }
    }

    /// Merges remote `GetArtifactSnapshots` results with step-synthesized artifacts,
    /// excluding internal/uploaded files and preserving non-empty content.
    public static func mergeUserVisible(
        remote: [ArtifactSnapshot],
        steps: [CascadeStep]
    ) -> [ArtifactSnapshot] {
        var orderedKeys: [String] = []
        var byKey: [String: ArtifactSnapshot] = [:]
        func upsert(_ item: ArtifactSnapshot) {
            guard item.isUserVisibleArtifact else { return }
            let key = ResolvedEmbedResource.normalizePath(item.artifactPath).lowercased()
            guard !key.isEmpty else { return }
            if var existing = byKey[key] {
                if !item.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    existing.title = item.title
                }
                if !item.summary.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    existing.summary = item.summary
                }
                if !item.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    existing.content = item.content
                }
                existing.requestFeedback = existing.requestFeedback || item.requestFeedback
                existing.version = max(existing.version, item.version)
                byKey[key] = existing
            } else {
                orderedKeys.append(key)
                byKey[key] = item
            }
        }
        for snap in remote { upsert(snap) }
        for snap in synthesizeFromSteps(steps) { upsert(snap) }
        return orderedKeys.compactMap { byKey[$0] }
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

/// Preview category of a host file. `ResolvedEmbedResource.fileCategory(for:)` resolves it from one extension
/// table that also drives MIME inference, fetch size limits and embed kinds, so they cannot drift apart
/// (1:1 parity with KMP `EmbedFileCategory`).
public enum EmbedFileCategory: String, Sendable, Equatable {
    case html
    case svg
    case image
    case video
    case audio
    case pdf
    case markdown
    case mermaid
    case text
    case document
}

private struct EmbedFileType: Sendable {
    let mimeType: String
    let category: EmbedFileCategory
}

private let embedFileTypes: [String: EmbedFileType] = {
    var table: [String: EmbedFileType] = [:]
    func add(_ mimeType: String, _ category: EmbedFileCategory, _ extensions: String...) {
        for ext in extensions {
            table[ext] = EmbedFileType(mimeType: mimeType, category: category)
        }
    }
    add("text/html", .html, "html", "htm")
    add("image/svg+xml", .svg, "svg")
    add("image/png", .image, "png")
    add("image/jpeg", .image, "jpg", "jpeg")
    add("image/webp", .image, "webp")
    add("image/gif", .image, "gif")
    add("image/heic", .image, "heic")
    add("image/bmp", .image, "bmp")
    add("image/x-icon", .image, "ico")
    add("video/mp4", .video, "mp4", "m4v")
    add("video/quicktime", .video, "mov")
    add("video/webm", .video, "webm")
    add("audio/mpeg", .audio, "mp3")
    add("audio/wav", .audio, "wav")
    add("audio/mp4", .audio, "m4a")
    add("audio/aac", .audio, "aac")
    add("audio/ogg", .audio, "ogg")
    add("application/pdf", .pdf, "pdf")
    // Office / iWork documents: previewed natively (iOS QuickLook) or handed to another app (Android).
    // Keynote `.key` is deliberately absent: the extension is shared with private-key files.
    add("application/vnd.openxmlformats-officedocument.wordprocessingml.document", .document, "docx")
    add("application/msword", .document, "doc")
    add("application/rtf", .document, "rtf")
    add("application/vnd.oasis.opendocument.text", .document, "odt")
    add("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", .document, "xlsx")
    add("application/vnd.ms-excel", .document, "xls")
    add("application/vnd.oasis.opendocument.spreadsheet", .document, "ods")
    add("application/vnd.openxmlformats-officedocument.presentationml.presentation", .document, "pptx")
    add("application/vnd.ms-powerpoint", .document, "ppt")
    add("application/vnd.oasis.opendocument.presentation", .document, "odp")
    add("application/vnd.apple.pages", .document, "pages")
    add("application/vnd.apple.numbers", .document, "numbers")
    add("text/markdown", .markdown, "md", "markdown")
    add("text/plain", .mermaid, "mmd", "mermaid")
    add("application/json", .text, "json")
    add("application/xml", .text, "xml")
    add("application/javascript", .text, "js", "mjs", "cjs")
    add("text/css", .text, "css")
    add("text/csv", .text, "csv")
    add("text/tab-separated-values", .text, "tsv")
    // Plain-text logs, configs and source code. Never add secret-bearing types (`env`, `pem`, `key`, `p12`).
    add(
        "text/plain", .text,
        "txt", "log", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "gradle", "kts",
        "kt", "java", "swift", "m", "mm", "h", "hpp", "c", "cc", "cpp", "cs", "go", "rs", "py", "rb",
        "php", "dart", "lua", "r", "scala", "ts", "tsx", "jsx", "vue", "svelte", "scss", "less",
        "sh", "bash", "zsh", "fish", "ps1", "sql", "graphql", "proto", "diff", "patch"
    )
    return table
}()

/// Resolved content backing an `<agent-embed src="file:///...">`, standalone image, or artifact preview.
public struct ResolvedEmbedResource: Codable, Sendable, Equatable {
    public var uri: String
    public var normalizedPath: String
    public var mimeType: String
    public var textContent: String?
    public var binaryData: Data?
    public var source: EmbedResourceSource
    public var isTruncated: Bool
    public var nextByteOffset: Int64?

    public init(
        uri: String,
        normalizedPath: String? = nil,
        mimeType: String,
        textContent: String? = nil,
        binaryData: Data? = nil,
        source: EmbedResourceSource,
        isTruncated: Bool = false,
        nextByteOffset: Int64? = nil
    ) {
        self.uri = uri
        self.normalizedPath = normalizedPath ?? Self.normalizePath(uri)
        self.mimeType = mimeType
        self.textContent = textContent
        self.binaryData = binaryData
        self.source = source
        self.isTruncated = isTruncated
        self.nextByteOffset = nextByteOffset
    }

    public var hasMoreRemoteBytes: Bool {
        isTruncated && (nextByteOffset ?? 0) > 0
    }

    public var isHTML: Bool {
        mimeType.lowercased().contains("html") || normalizedPath.lowercased().hasSuffix(".html") || normalizedPath.lowercased().hasSuffix(".htm")
    }

    public var isSVG: Bool {
        mimeType.lowercased().contains("svg") || normalizedPath.lowercased().hasSuffix(".svg")
    }

    private var pathCategory: EmbedFileCategory? {
        Self.fileCategory(for: normalizedPath)
    }

    public var isImage: Bool {
        (mimeType.lowercased().hasPrefix("image/") && !isSVG) || pathCategory == .image
    }

    public var isVideo: Bool {
        mimeType.lowercased().hasPrefix("video/") || pathCategory == .video
    }

    public var isAudio: Bool {
        mimeType.lowercased().hasPrefix("audio/") || pathCategory == .audio
    }

    public var isPDF: Bool {
        mimeType.lowercased().contains("pdf") || pathCategory == .pdf
    }

    /// Office / iWork document (`.docx`, `.xlsx`, `.pptx`, `.pages`, ...).
    public var isDocument: Bool {
        pathCategory == .document
    }

    /// `.mmd` / `.mermaid` source, rendered through the existing Mermaid code-fence renderer.
    public var isMermaid: Bool {
        pathCategory == .mermaid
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

    /// Short path for preview headers. A local file under `workspaceURI` shows its workspace-relative
    /// path (`docs/specs/report.docx`), and any other local file shows `parent/file`, so absolute host
    /// paths never appear. Web and sidecar URLs show their last segment. `data:` URIs show nothing.
    public static func displayPath(for rawPathOrURI: String, workspaceURI: String? = nil) -> String {
        let trimmed = rawPathOrURI.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.lowercased().hasPrefix("data:") { return "" }
        let path = slashPath(trimmed)
        let segments = path.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
        guard let last = segments.last else { return "" }
        guard isLocalPathOrFileURI(trimmed) else { return last }
        if let ws = workspaceURI?.trimmingCharacters(in: .whitespacesAndNewlines),
           !ws.isEmpty, isLocalPathOrFileURI(ws) {
            let root = slashPath(ws)
            if !root.isEmpty {
                if path == root { return last }
                if path.hasPrefix(root + "/") { return String(path.dropFirst(root.count + 1)) }
            }
        }
        return segments.suffix(2).joined(separator: "/")
    }

    private static func isLocalPathOrFileURI(_ raw: String) -> Bool {
        raw.lowercased().hasPrefix("file://") || !raw.contains("://")
    }

    private static func slashPath(_ raw: String) -> String {
        var s = normalizePath(raw).replacingOccurrences(of: "\\", with: "/")
        while s.hasSuffix("/") { s.removeLast() }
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

    /// Preview category by file extension; `nil` for unknown types and `data:` URIs.
    public static func fileCategory(for rawPathOrURI: String) -> EmbedFileCategory? {
        fileType(for: rawPathOrURI)?.category
    }

    private static func fileType(for rawPathOrURI: String) -> EmbedFileType? {
        let trimmed = rawPathOrURI.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.lowercased().hasPrefix("data:") { return nil }
        var path = normalizePath(trimmed)
        while path.hasSuffix("/") { path.removeLast() }
        let fileName = path.split(separator: "/", omittingEmptySubsequences: false).last.map(String.init) ?? path
        guard let dotIdx = fileName.lastIndex(of: ".") else { return nil }
        let ext = fileName[fileName.index(after: dotIdx)...].lowercased()
        guard !ext.isEmpty else { return nil }
        return embedFileTypes[ext]
    }

    public static func inferredMimeType(for rawPathOrURI: String) -> String {
        fileType(for: rawPathOrURI)?.mimeType ?? "text/plain"
    }

    /// Per-request chunk ceiling for text/code previews (2 MB); larger files load incrementally by byte offset.
    public static let textPreviewChunkBytes: Int = 2 * 1024 * 1024

    /// Fetch ceiling: 16 MB for media, PDFs and documents, 2 MB per chunk for text/code.
    public static func maxPreviewBytes(for rawPathOrURI: String) -> Int {
        switch fileCategory(for: rawPathOrURI) {
        case .svg, .image, .video, .audio, .pdf, .document:
            return 16 * 1024 * 1024
        default:
            return textPreviewChunkBytes
        }
    }

    /// Returns the number of incomplete trailing UTF-8 bytes (0..3) at the end of a truncated
    /// byte chunk so callers can slice on a clean character boundary and resume `ReadFile(offset)`
    /// at the exact start of the split character (1:1 parity with KMP `trimIncompleteTrailingUtf8Count`).
    public static func trimIncompleteTrailingUTF8Count(_ data: Data) -> Int {
        guard !data.isEmpty else { return 0 }
        let maxLookback = min(3, data.count)
        var trailingContinuations = 0
        var idx = data.count - 1
        let lowerBound = data.count - maxLookback
        while idx >= lowerBound {
            let b = data[idx]
            if (b & 0xC0) == 0x80 {
                trailingContinuations += 1
                idx -= 1
            } else {
                let expectedLen: Int
                if (b & 0x80) == 0 {
                    expectedLen = 1
                } else if (b & 0xE0) == 0xC0 {
                    expectedLen = 2
                } else if (b & 0xF0) == 0xE0 {
                    expectedLen = 3
                } else if (b & 0xF8) == 0xF0 {
                    expectedLen = 4
                } else {
                    expectedLen = 1
                }
                let actualLen = trailingContinuations + 1
                return actualLen < expectedLen ? actualLen : 0
            }
        }
        return 0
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
        fileCategory(for: rawPathOrURI) != nil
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

/// Why a live turn-diff load failed; diff screens render it inline so a failure never reads as
/// "no changed files". Mirrors KMP `DiffLoadFailure`.
public struct DiffLoadFailure: Sendable, Equatable {
    public enum Kind: String, Sendable, Equatable {
        /// HTTP 401/403: the host rejected this session.
        case auth
        /// The host does not implement `GetTurnDiff`; retrying will not help.
        case unsupported
        case other
    }

    public var kind: Kind
    public var detail: String

    public init(kind: Kind, detail: String) {
        self.kind = kind
        self.detail = detail
    }

    public static func from(_ error: Error, unsupportedMessage: String) -> DiffLoadFailure {
        let description = error.localizedDescription.trimmingCharacters(in: .whitespacesAndNewlines)
        if case AntigravityRPCError.unauthorized = error {
            return DiffLoadFailure(kind: .auth, detail: description.isEmpty ? "Unauthorized (401/403)" : description)
        }
        if case let AntigravityRPCError.httpError(code, _) = error, code == 401 || code == 403 {
            return DiffLoadFailure(kind: .auth, detail: description.isEmpty ? "Unauthorized (401/403)" : description)
        }
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return DiffLoadFailure(kind: .unsupported, detail: unsupportedMessage)
        }
        return DiffLoadFailure(kind: .other, detail: description.isEmpty ? "Failed to load turn diff" : description)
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

    public struct BuiltContentDiff: Sendable, Equatable {
        public let lines: [DiffLine]
        public let additions: Int
        public let deletions: Int
        public let firstHunkHeader: String
        public let statusLetter: GitFileStatusLetter
    }

    /// Builds unified diff `DiffLine` hunks (with `@@ -oldStart,oldCount +newStart,newCount @@`
    /// headers) directly from full `original` and `modified` file contents returned by upstream
    /// `GetTrajectoryFileDiffs` and `GetTurnDiff`.
    public static func buildDiffLinesFromContents(
        original: String,
        modified: String,
        contextLines: Int = 3,
        maxEmittedLines: Int = 2000
    ) -> BuiltContentDiff {
        let statusLetter: GitFileStatusLetter
        if original.isEmpty && !modified.isEmpty {
            statusLetter = .added
        } else if !original.isEmpty && modified.isEmpty {
            statusLetter = .deleted
        } else {
            statusLetter = .modified
        }

        func splitLines(_ text: String) -> [String] {
            guard !text.isEmpty else { return [] }
            let normalized = text
                .replacingOccurrences(of: "\r\n", with: "\n")
                .replacingOccurrences(of: "\r", with: "\n")
            let stripped = normalized.hasSuffix("\n") ? String(normalized.dropLast()) : normalized
            return stripped.components(separatedBy: "\n")
        }

        let oldLines = splitLines(original)
        let newLines = splitLines(modified)

        if oldLines == newLines {
            return BuiltContentDiff(
                lines: [],
                additions: 0,
                deletions: 0,
                firstHunkHeader: "",
                statusLetter: statusLetter
            )
        }

        var prefix = 0
        let minLen = min(oldLines.count, newLines.count)
        while prefix < minLen && oldLines[prefix] == newLines[prefix] {
            prefix += 1
        }
        var suffix = 0
        while suffix < (minLen - prefix)
                && oldLines[oldLines.count - 1 - suffix] == newLines[newLines.count - 1 - suffix] {
            suffix += 1
        }

        let midOldStart = prefix
        let midOldEnd = oldLines.count - suffix
        let midNewStart = prefix
        let midNewEnd = newLines.count - suffix

        // kind: 0 = context, -1 = deletion, +1 = addition
        struct RawOp {
            let kind: Int
            let oldIdx: Int
            let newIdx: Int
            let text: String
        }

        var ops: [RawOp] = []
        ops.reserveCapacity(oldLines.count + newLines.count)
        for i in 0..<prefix {
            ops.append(RawOp(kind: 0, oldIdx: i + 1, newIdx: i + 1, text: oldLines[i]))
        }

        let midOldCount = midOldEnd - midOldStart
        let midNewCount = midNewEnd - midNewStart
        if midOldCount > 0 && midNewCount > 0 && Int64(midOldCount) * Int64(midNewCount) <= 250_000 {
            let cols = midNewCount + 1
            var dp = Array(repeating: 0, count: (midOldCount + 1) * cols)
            for i in stride(from: midOldCount - 1, through: 0, by: -1) {
                let rowOff = i * cols
                let nextRowOff = (i + 1) * cols
                let oLine = oldLines[midOldStart + i]
                for j in stride(from: midNewCount - 1, through: 0, by: -1) {
                    if oLine == newLines[midNewStart + j] {
                        dp[rowOff + j] = dp[nextRowOff + j + 1] + 1
                    } else {
                        dp[rowOff + j] = max(dp[nextRowOff + j], dp[rowOff + j + 1])
                    }
                }
            }
            var i = 0
            var j = 0
            while i < midOldCount || j < midNewCount {
                if i < midOldCount && j < midNewCount && oldLines[midOldStart + i] == newLines[midNewStart + j] {
                    ops.append(RawOp(kind: 0, oldIdx: midOldStart + i + 1, newIdx: midNewStart + j + 1, text: oldLines[midOldStart + i]))
                    i += 1
                    j += 1
                } else if j < midNewCount && (i == midOldCount || dp[i * cols + j + 1] >= dp[(i + 1) * cols + j]) {
                    ops.append(RawOp(kind: 1, oldIdx: -1, newIdx: midNewStart + j + 1, text: newLines[midNewStart + j]))
                    j += 1
                } else {
                    ops.append(RawOp(kind: -1, oldIdx: midOldStart + i + 1, newIdx: -1, text: oldLines[midOldStart + i]))
                    i += 1
                }
            }
        } else {
            for i in midOldStart..<midOldEnd {
                ops.append(RawOp(kind: -1, oldIdx: i + 1, newIdx: -1, text: oldLines[i]))
            }
            for j in midNewStart..<midNewEnd {
                ops.append(RawOp(kind: 1, oldIdx: -1, newIdx: j + 1, text: newLines[j]))
            }
        }

        for k in 0..<suffix {
            let oIdx = midOldEnd + k
            let nIdx = midNewEnd + k
            ops.append(RawOp(kind: 0, oldIdx: oIdx + 1, newIdx: nIdx + 1, text: oldLines[oIdx]))
        }

        var totalAdditions = 0
        var totalDeletions = 0
        var changeIndices: [Int] = []
        for (idx, op) in ops.enumerated() {
            if op.kind == 1 {
                totalAdditions += 1
                changeIndices.append(idx)
            } else if op.kind == -1 {
                totalDeletions += 1
                changeIndices.append(idx)
            }
        }

        guard let firstChange = changeIndices.first else {
            return BuiltContentDiff(
                lines: [],
                additions: 0,
                deletions: 0,
                firstHunkHeader: "",
                statusLetter: statusLetter
            )
        }

        let safeContext = max(0, contextLines)
        var ranges: [ClosedRange<Int>] = []
        var hunkStart = max(0, firstChange - safeContext)
        var hunkEnd = min(ops.count - 1, firstChange + safeContext)
        for cIdx in changeIndices.dropFirst() {
            let nextStart = max(0, cIdx - safeContext)
            let nextEnd = min(ops.count - 1, cIdx + safeContext)
            if nextStart <= hunkEnd + 1 {
                hunkEnd = max(hunkEnd, nextEnd)
            } else {
                ranges.append(hunkStart...hunkEnd)
                hunkStart = nextStart
                hunkEnd = nextEnd
            }
        }
        ranges.append(hunkStart...hunkEnd)

        var emitted: [DiffLine] = []
        var nextLineId = 0
        var firstHeader = ""
        let cap = max(1, maxEmittedLines)

        for range in ranges {
            if emitted.count >= cap { break }
            let slice = ops[range]
            let oldCount = slice.reduce(0) { $0 + ($1.kind <= 0 ? 1 : 0) }
            let newCount = slice.reduce(0) { $0 + ($1.kind >= 0 ? 1 : 0) }
            let firstOldNum: Int = {
                if let first = slice.first(where: { $0.kind <= 0 }) {
                    return first.oldIdx
                }
                var lastOld = 0
                if range.lowerBound > 0 {
                    for k in stride(from: range.lowerBound - 1, through: 0, by: -1) {
                        if ops[k].kind <= 0 {
                            lastOld = ops[k].oldIdx
                            break
                        }
                    }
                }
                return oldCount == 0 ? lastOld : lastOld + 1
            }()
            let firstNewNum: Int = {
                if let first = slice.first(where: { $0.kind >= 0 }) {
                    return first.newIdx
                }
                var lastNew = 0
                if range.lowerBound > 0 {
                    for k in stride(from: range.lowerBound - 1, through: 0, by: -1) {
                        if ops[k].kind >= 0 {
                            lastNew = ops[k].newIdx
                            break
                        }
                    }
                }
                return newCount == 0 ? lastNew : lastNew + 1
            }()
            let header = "@@ -\(firstOldNum),\(oldCount) +\(firstNewNum),\(newCount) @@"
            if firstHeader.isEmpty { firstHeader = header }
            emitted.append(DiffLine(id: nextLineId, kind: .hunkHeader, text: header))
            nextLineId += 1

            for op in slice {
                if emitted.count >= cap { break }
                if op.kind == 1 {
                    emitted.append(
                        DiffLine(
                            id: nextLineId,
                            kind: .addition,
                            oldLineNumber: nil,
                            newLineNumber: op.newIdx,
                            text: op.text
                        )
                    )
                } else if op.kind == -1 {
                    emitted.append(
                        DiffLine(
                            id: nextLineId,
                            kind: .deletion,
                            oldLineNumber: op.oldIdx,
                            newLineNumber: nil,
                            text: op.text
                        )
                    )
                } else {
                    emitted.append(
                        DiffLine(
                            id: nextLineId,
                            kind: .context,
                            oldLineNumber: op.oldIdx,
                            newLineNumber: op.newIdx,
                            text: op.text
                        )
                    )
                }
                nextLineId += 1
            }
        }

        return BuiltContentDiff(
            lines: emitted,
            additions: totalAdditions,
            deletions: totalDeletions,
            firstHunkHeader: firstHeader,
            statusLetter: statusLetter
        )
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

    /// Unchanged lines hidden before the hunk `header` ("N unchanged lines"), derived only from the
    /// `@@ -a,b +c,d @@` ranges. `previousHeader` is the hunk right above it in the same file (`nil`
    /// for the first hunk). Returns `nil` when a header cannot be parsed or the hunks are out of
    /// order, so callers fall back to the raw header text. Mirrors KMP `FilePatchDiff`.
    public static func hiddenLineCountBeforeHunk(_ header: String, previousHeader: String?) -> Int? {
        guard let current = parseHunkNewRange(header) else { return nil }
        let gap: Int
        if let previousHeader {
            guard let previous = parseHunkNewRange(previousHeader) else { return nil }
            gap = current.firstLine - (previous.firstLine + previous.count)
        } else {
            gap = current.firstLine - 1
        }
        return gap >= 0 ? gap : nil
    }

    /// `hiddenLineCountBeforeHunk` for every hunk header in `lines`, keyed by `DiffLine.id`.
    public static func hiddenLineCountsByHunkLineId(_ lines: [DiffLine]) -> [Int: Int] {
        var result: [Int: Int] = [:]
        var previousHeader: String? = nil
        for line in lines where line.kind == .hunkHeader {
            if let count = hiddenLineCountBeforeHunk(line.text, previousHeader: previousHeader) {
                result[line.id] = count
            }
            previousHeader = line.text
        }
        return result
    }

    /// Parses the new-file side of `@@ -a[,b] +c[,d] @@`; a zero-length side sits after line `c`.
    private static func parseHunkNewRange(_ header: String) -> (firstLine: Int, count: Int)? {
        guard header.hasPrefix("@@ -") else { return nil }
        let parts = header.dropFirst(3).split(separator: " ", maxSplits: 2, omittingEmptySubsequences: false)
        guard parts.count >= 3, parts[0].hasPrefix("-"), parts[1].hasPrefix("+"), parts[2].hasPrefix("@@") else {
            return nil
        }
        func range(_ token: Substring) -> (start: Int, count: Int)? {
            let fields = token.dropFirst().split(separator: ",", omittingEmptySubsequences: false)
            guard fields.count == 1 || fields.count == 2,
                  let start = Int(fields[0]), start >= 0 else { return nil }
            guard fields.count == 2 else { return (start, 1) }
            guard let count = Int(fields[1]), count >= 0 else { return nil }
            return (start, count)
        }
        guard range(parts[0]) != nil, let new = range(parts[1]) else { return nil }
        return (new.count == 0 ? new.start + 1 : new.start, new.count)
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
