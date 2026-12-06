import Foundation

// MARK: - @ Mention Autocomplete Models & Engine (iOS / Pure Swift 6)

/// Active trailing `@mention` token parsed from the composer draft.
/// Triggers on a bare `@` (empty `query`) as well as `@keyword`, and ignores emails like `foo@bar.com`.
public struct MentionMatchContext: Sendable, Equatable {
    public let query: String
    public let tokenStartIndex: String.Index

    public var isBareTrigger: Bool { query.isEmpty }

    public init(query: String, tokenStartIndex: String.Index) {
        self.query = query
        self.tokenStartIndex = tokenStartIndex
    }
}

/// Browse category pills displayed when the user types a bare `@`.
public enum MentionBrowseCategory: String, CaseIterable, Identifiable, Sendable {
    case rules = "Rules"
    case conversations = "Conversations"
    case plugins = "Plugins"

    public var id: String { rawValue }

    public func localizedTitle(for lang: AppLanguage) -> String {
        switch self {
        case .rules: return lang.t("Rules", "规则")
        case .conversations: return lang.t("Conversations", "对话")
        case .plugins: return lang.t("Plugins", "插件")
        }
    }
}

/// Single file or directory match returned by the host `SearchWorkspaceFiles` RPC.
public struct WorkspaceFileSearchItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String { path }
    public let path: String
    public let displayName: String
    public let uri: String
    public let isDirectory: Bool
    public let isRecent: Bool

    public init(
        path: String,
        displayName: String,
        uri: String,
        isDirectory: Bool = false,
        isRecent: Bool = false
    ) {
        self.path = path
        self.displayName = displayName
        self.uri = uri
        self.isDirectory = isDirectory
        self.isRecent = isRecent
    }
}

/// Result of querying the paired host's workspace file search (`SearchWorkspaceFiles`),
/// distinguishing empty matches from an unsupported Desktop host so the UI never fails silently.
public struct WorkspaceFileSearchResult: Codable, Sendable, Equatable {
    public let files: [WorkspaceFileSearchItem]
    public let isHostUnsupported: Bool
    public let unsupportedMessage: String?
    public let errorMessage: String?

    public static let empty = WorkspaceFileSearchResult()

    public init(
        files: [WorkspaceFileSearchItem] = [],
        isHostUnsupported: Bool = false,
        unsupportedMessage: String? = nil,
        errorMessage: String? = nil
    ) {
        self.files = files
        self.isHostUnsupported = isHostUnsupported
        self.unsupportedMessage = unsupportedMessage
        self.errorMessage = errorMessage
    }
}

/// Pure-Swift `@` mention parser, candidate builder, typo-tolerant ranker, and typed attachment mapper.
/// Mirrors `dev.antigravity.shared.model.MentionContextEngine` 1:1.
public enum MentionAutocompleteEngine: Sendable {

    public static func activeMentionContext(in draft: String) -> MentionMatchContext? {
        guard !draft.isEmpty, let lastChar = draft.last, !lastChar.isWhitespace else {
            return nil
        }
        var tokenStart = draft.endIndex
        while tokenStart > draft.startIndex {
            let prev = draft.index(before: tokenStart)
            if draft[prev].isWhitespace {
                break
            }
            tokenStart = prev
        }
        let activeToken = draft[tokenStart..<draft.endIndex]
        guard activeToken.hasPrefix("@") else { return nil }
        return MentionMatchContext(
            query: String(activeToken.dropFirst()),
            tokenStartIndex: tokenStart
        )
    }

    public static func applySelection(toDraft draft: String) -> String {
        guard let ctx = activeMentionContext(in: draft) else { return draft }
        return String(draft[draft.startIndex..<ctx.tokenStartIndex])
    }

    /// Appends a mention trigger token (e.g. `"@"` or `"@drive:"`) to `draft` with a clean
    /// whitespace boundary so `activeMentionContext(in:)` immediately activates the mention popup.
    public static func appendMentionTrigger(toDraft draft: String, token: String = "@") -> String {
        let cleanToken = token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "@" : token
        guard let last = draft.last else { return cleanToken }
        if draft.lowercased().hasSuffix(cleanToken.lowercased()) { return draft }
        if last.isWhitespace { return "\(draft)\(cleanToken)" }
        return "\(draft) \(cleanToken)"
    }

    /// Prepares `draft` for opening the `/` Actions & Skills slash popup from Add Context.
    /// Returns `nil` when prose is already present so the UI can present the slash popup in forced mode
    /// and let `SlashCommandItem.applySelection` prepend the selected `/command`.
    public static func prepareSlashTriggerDraft(forDraft draft: String) -> String? {
        let trimmed = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "/" }
        if SlashCommandItem.activeSlashContext(in: draft) != nil { return draft }
        let tokens = trimmed.split(whereSeparator: \.isWhitespace)
        if !tokens.isEmpty && tokens.allSatisfy({ $0.hasPrefix("/") && $0.count >= 2 }) {
            let trimmedRight = draft.replacingOccurrences(of: "\\s+$", with: "", options: .regularExpression)
            return "\(trimmedRight) /"
        }
        return nil
    }

    /// Returns `true` when `plugin` corresponds to the official Antigravity Google Drive plugin.
    public static func isGoogleDrivePlugin(_ plugin: PluginCatalogItem) -> Bool {
        let candidates = [plugin.id, plugin.name, plugin.directoryName]
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
            .filter { !$0.isEmpty }
        return candidates.contains { raw in
            raw == "gdrive" ||
                raw == "google drive" ||
                raw == "google-drive" ||
                raw == "google_drive" ||
                raw.hasSuffix("/gdrive") ||
                raw.hasSuffix("-gdrive") ||
                raw.contains("google-drive") ||
                raw.contains("google_drive") ||
                raw.contains("google drive")
        }
    }

    /// Returns `true` when the connected host has the Google Drive plugin installed and enabled.
    /// Mirrors Antigravity Web: Remote Control shows `Drive · Set up` until enabled, then allows `@drive:`.
    public static func hasGoogleDrivePluginEnabled(in plugins: [PluginCatalogItem]) -> Bool {
        plugins.contains { $0.isEnabled && isGoogleDrivePlugin($0) }
    }

    public static func browseCategories(isCloudSession: Bool) -> [MentionBrowseCategory] {
        if isCloudSession {
            return [.rules, .conversations]
        }
        return [.rules, .conversations, .plugins]
    }

    public static func buildCandidates(
        query: String,
        isCloudSession: Bool,
        hostSearchFiles: [WorkspaceFileSearchItem] = [],
        workspaceIndexedFiles: [String] = [],
        workspaceUri: String = "",
        rules: [RuleSummary] = [],
        conversations: [CascadeSummary] = [],
        plugins: [PluginCatalogItem] = [],
        fixtureCandidates: [ContextCandidateItem] = [],
        activeCascadeId: String = "",
        browseFilter: MentionBrowseCategory? = nil,
        maxPerSection: Int = 12
    ) -> [ContextCandidateItem] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        var seenIds = Set<String>()
        var rawPool: [ContextCandidateItem] = []

        func addCandidate(_ item: ContextCandidateItem) {
            if seenIds.insert(item.id).inserted {
                rawPool.append(item)
            }
        }

        // 1. Host Files (Recently opened + Files) — Remote Control / Desktop only
        if !isCloudSession && browseFilter == nil {
            var seenPaths = Set<String>()
            for file in hostSearchFiles {
                let normPath = file.path.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !normPath.isEmpty, seenPaths.insert(normPath.lowercased()).inserted else { continue }
                let category: ContextCategory = file.isDirectory ? .folder : .files
                let fallbackTitle = normPath.split(separator: "/").last.map(String.init) ?? normPath
                let title = file.displayName.isEmpty ? fallbackTitle : file.displayName
                let dirPart = (normPath as NSString).deletingLastPathComponent
                let dirSubtitle = dirPart.isEmpty ? normPath : dirPart
                addCandidate(
                    ContextCandidateItem(
                        id: "file:\(normPath)",
                        category: category,
                        title: title,
                        subtitle: file.isRecent ? "Recently opened · \(dirSubtitle)" : dirSubtitle,
                        chipLabel: "@\(title)",
                        targetUri: file.uri.isEmpty ? resolveFileUri(normPath, workspaceUri: workspaceUri) : file.uri,
                        isRecent: file.isRecent
                    )
                )
            }

            for rawPath in workspaceIndexedFiles {
                let normPath = rawPath.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !normPath.isEmpty, seenPaths.insert(normPath.lowercased()).inserted else { continue }
                let isDir = normPath.hasSuffix("/")
                let trimmed = normPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let baseName = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
                let title = isDir ? "\(baseName)/" : baseName
                addCandidate(
                    ContextCandidateItem(
                        id: "file:\(normPath)",
                        category: isDir ? .folder : .files,
                        title: title,
                        subtitle: normPath,
                        chipLabel: "@\(title)",
                        targetUri: resolveFileUri(normPath, workspaceUri: workspaceUri),
                        isRecent: false
                    )
                )
            }
        }

        // 2. Rules — available on both Remote Control and Cloud
        if browseFilter == nil || browseFilter == .rules {
            for rule in rules where rule.isActive {
                let cleanName = rule.name.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !cleanName.isEmpty else { continue }
                addCandidate(
                    ContextCandidateItem(
                        id: "rule:\(rule.id)",
                        category: .rules,
                        title: cleanName,
                        subtitle: rule.preview.isEmpty ? "\(rule.scope) rule" : rule.preview,
                        chipLabel: "@rule:\(cleanName)",
                        targetUri: "rule://\(rule.scope.lowercased())/\(cleanName)"
                    )
                )
            }
        }

        // 3. Conversations — available on both Remote Control and Cloud
        if browseFilter == nil || browseFilter == .conversations {
            let eligible = conversations
                .filter { !$0.isArchived && $0.cascadeId != activeCascadeId && !$0.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                .prefix(24)
            for summary in eligible {
                let title = summary.title.trimmingCharacters(in: .whitespacesAndNewlines)
                let sub = summary.projectSlug.isEmpty ? "Conversation" : "Conversation · \(summary.projectSlug)"
                addCandidate(
                    ContextCandidateItem(
                        id: "conv:\(summary.cascadeId)",
                        category: .mentions,
                        title: title,
                        subtitle: sub,
                        chipLabel: "@\(title)",
                        targetUri: summary.cascadeId
                    )
                )
            }
        }

        // 4. Installed / Enabled Plugins — Remote Control / Desktop only
        if !isCloudSession && (browseFilter == nil || browseFilter == .plugins) {
            for plugin in plugins where plugin.isInstalled || plugin.isEnabled {
                let cleanName = plugin.name.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !cleanName.isEmpty else { continue }
                addCandidate(
                    ContextCandidateItem(
                        id: "plugin:\(plugin.id)",
                        category: .plugins,
                        title: cleanName,
                        subtitle: plugin.description.isEmpty ? "\(plugin.scope) plugin" : plugin.description,
                        chipLabel: "@\(cleanName)",
                        targetUri: "plugin://\(plugin.id)"
                    )
                )
            }
        }

        // 5. Verification / ESDD fixture candidates (filtered for Cloud)
        for fixture in fixtureCandidates {
            if isCloudSession && (
                fixture.category == .files ||
                fixture.category == .folder ||
                fixture.category == .plugins ||
                fixture.category == .drive
            ) {
                continue
            }
            let matchesBrowse: Bool = switch browseFilter {
            case .none: true
            case .rules: fixture.category == .rules
            case .conversations: fixture.category == .mentions
            case .plugins: fixture.category == .plugins
            }
            if matchesBrowse {
                addCandidate(fixture)
            }
        }

        if q.isEmpty {
            return limitPerCategory(rawPool, maxPerSection: maxPerSection)
        }

        let ranked: [(Int, Int, ContextCandidateItem)] = rawPool.enumerated().compactMap { idx, candidate in
            guard let rank = matchRank(queryLower: q, title: candidate.title, subtitle: candidate.subtitle) else {
                return nil
            }
            return (rank, idx, candidate)
        }
        .sorted { lhs, rhs in
            if lhs.0 != rhs.0 { return lhs.0 < rhs.0 }
            if lhs.2.isRecent != rhs.2.isRecent { return lhs.2.isRecent && !rhs.2.isRecent }
            return lhs.1 < rhs.1
        }
        return limitPerCategory(ranked.map(\.2), maxPerSection: maxPerSection)
    }

    public static func toAttachmentChip(
        candidate: ContextCandidateItem,
        workspaceUri: String = ""
    ) -> ComposerAttachmentChip {
        let kind = candidate.attachmentKind
        let label = candidate.chipLabel.isEmpty ? "@\(candidate.title)" : candidate.chipLabel
        let resolvedUri: String = {
            if let existing = candidate.targetUri?.trimmingCharacters(in: .whitespacesAndNewlines), !existing.isEmpty {
                return existing
            }
            switch kind {
            case .fileMention, .folder:
                return resolveFileUri(candidate.title, workspaceUri: workspaceUri)
            case .conversationMention:
                return candidate.id.hasPrefix("conv:") ? String(candidate.id.dropFirst(5)) : candidate.id
            case .ruleMention:
                return "rule://\(candidate.title)"
            case .pluginMention:
                let pid = candidate.id.hasPrefix("plugin:") ? String(candidate.id.dropFirst(7)) : candidate.id
                return "plugin://\(pid)"
            case .skill:
                return "skill://\(candidate.title)"
            case .action:
                return "workflow://\(candidate.title)"
            case .terminalLog:
                return "terminal://\(candidate.id)"
            default:
                return candidate.id
            }
        }()
        return ComposerAttachmentChip(
            id: "mention-\(candidate.id)",
            kind: kind,
            label: label,
            targetUri: resolvedUri
        )
    }

    public static func matchRank(queryLower: String, title: String, subtitle: String) -> Int? {
        if queryLower.isEmpty { return 0 }
        let titleLower = title.lowercased()
        let hay = "\(titleLower) \(subtitle.lowercased())"
        if titleLower == queryLower { return 0 }
        if titleLower.hasPrefix(queryLower) { return 1 }
        if titleLower.contains(queryLower) { return 2 }
        if hay.contains(queryLower) { return 3 }
        if isSubsequence(needle: queryLower, haystack: titleLower) { return 4 }
        if isSubsequence(needle: queryLower, haystack: hay) { return 5 }
        return nil
    }

    private static func isSubsequence(needle: String, haystack: String) -> Bool {
        var qIdx = needle.startIndex
        for ch in haystack {
            if qIdx < needle.endIndex && ch == needle[qIdx] {
                qIdx = needle.index(after: qIdx)
            }
        }
        return qIdx == needle.endIndex
    }

    private static func limitPerCategory(
        _ items: [ContextCandidateItem],
        maxPerSection: Int
    ) -> [ContextCandidateItem] {
        guard maxPerSection > 0 else { return items }
        var counts: [String: Int] = [:]
        var out: [ContextCandidateItem] = []
        for item in items {
            let bucket = (item.isRecent && (item.category == .files || item.category == .folder))
                ? "RECENT"
                : item.category.rawValue
            let current = counts[bucket] ?? 0
            if current < maxPerSection {
                counts[bucket] = current + 1
                out.append(item)
            }
        }
        return out
    }

    private static func resolveFileUri(_ pathOrName: String, workspaceUri: String) -> String {
        let cleaned = pathOrName.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix("file://") || cleaned.hasPrefix("cloud://") || cleaned.hasPrefix("antigravity://") {
            return cleaned
        }
        if cleaned.hasPrefix("/") {
            return "file://\(cleaned)"
        }
        let ws = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        if ws.isEmpty || ws.hasPrefix("cloud://") {
            return "antigravity://file/\(cleaned)"
        }
        let base = ws
            .replacingOccurrences(of: "file://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return "file:///\(base)/\(cleaned)"
    }
}
