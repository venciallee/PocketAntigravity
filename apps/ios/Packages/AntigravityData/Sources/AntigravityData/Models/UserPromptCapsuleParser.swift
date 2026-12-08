import Foundation

/// Semantic category for `/` slash command and `@` context mention capsules rendered inside
/// user prompt bubbles and the composer strip.
/// Mirrors `dev.antigravity.shared.model.PromptCapsuleKind`.
public enum PromptCapsuleKind: String, ResilientStringEnum, Hashable {
    case slashCommand
    case skill
    case conversation
    case file
    case folder
    case rule
    case plugin
    case terminal
    case mention

    public static var unknownFallback: PromptCapsuleKind { .mention }

    /// `true` for action/command capsules (`/swarm`, `/plan`, skills) styled with the Periwinkle
    /// accent capsule; `false` for neutral elevated `@` context reference capsules with semantic icons.
    public var isSlashStyle: Bool {
        self == .slashCommand || self == .skill
    }

    /// SF Symbol name representing this capsule's semantic kind.
    public var sfSymbolName: String? {
        switch self {
        case .slashCommand: return nil
        case .skill: return "sparkles"
        case .conversation: return "bubble.left"
        case .file: return "doc.text"
        case .folder: return "folder"
        case .rule: return "list.bullet.rectangle"
        case .plugin: return "puzzlepiece.extension"
        case .terminal: return "terminal"
        case .mention: return "at"
        }
    }
}

/// Single parsed `/` command or `@` context capsule.
public struct PromptCapsule: Codable, Sendable, Equatable, Hashable {
    public let kind: PromptCapsuleKind
    public let label: String
    public let rawToken: String

    public init(kind: PromptCapsuleKind, label: String, rawToken: String? = nil) {
        self.kind = kind
        self.label = label
        self.rawToken = rawToken ?? label
    }
}

/// Inline run inside a parsed user prompt bubble.
public enum UserPromptInlineSegment: Sendable, Equatable {
    case text(String)
    case capsule(PromptCapsule)
}

/// Result of parsing a user prompt's raw text and `attachedMentions` into inline capsule segments
/// plus deduplicated remaining attachment chips.
public struct ParsedUserPrompt: Sendable, Equatable {
    public let segments: [UserPromptInlineSegment]
    public let remainingChips: [PromptCapsule]

    public var hasInlineCapsules: Bool {
        segments.contains {
            if case .capsule = $0 { return true }
            return false
        }
    }

    public var accessibilityText: String {
        var out = ""
        for seg in segments {
            switch seg {
            case .text(let s):
                out.append(s)
            case .capsule(let c):
                if c.kind == .slashCommand {
                    out.append(c.label)
                } else {
                    out.append("@")
                    out.append(c.label)
                }
            }
        }
        return out
    }
}

/// Linear-time parser (1:1 parity with KMP `UserPromptCapsuleParser`) that turns leading `/command`
/// tokens and inline `@[kind:"label"]` / `@mention` references in user messages into structured
/// inline capsules while deduplicating matching entries in `attachedMentions`.
public enum UserPromptCapsuleParser {

    private static let explicitPrefixes: [(String, PromptCapsuleKind)] = [
        ("@conversation:", .conversation),
        ("@rule:", .rule),
        ("@file:", .file),
        ("@folder:", .folder),
        ("@dir:", .folder),
        ("@directory:", .folder),
        ("@plugin:", .plugin),
        ("@mcp:", .plugin),
        ("@terminal:", .terminal),
        ("@skill:", .skill),
        ("@workflow:", .skill),
        ("@drive:", .file),
    ]

    public static func parse(
        promptText: String?,
        attachedMentions: [String] = []
    ) -> ParsedUserPrompt {
        let text = promptText ?? ""
        var consumedKeys = Set<String>()

        func recordConsumed(_ capsule: PromptCapsule) {
            consumedKeys.formUnion(normalizationKeys(capsule.rawToken))
            consumedKeys.formUnion(normalizationKeys(capsule.label))
        }

        var segments: [UserPromptInlineSegment] = []
        if !text.isEmpty {
            let chars = Array(text)
            let len = chars.count
            var idx = 0
            while idx < len && (chars[idx] == " " || chars[idx] == "\t") {
                idx += 1
            }
            let leadingWs = idx > 0 ? String(chars[0..<idx]) : ""
            var consumedAnySlash = false

            // 1. Parse leading /command (or composable chain `/plan /grill-me ...`)
            var scan = idx
            while scan < len && chars[scan] == "/" {
                let tokenEnd = findWhitespaceEnd(chars, from: scan)
                let token = String(chars[scan..<tokenEnd])
                if !isValidSlashCommandToken(token) {
                    break
                }
                if !consumedAnySlash && !leadingWs.isEmpty {
                    appendTextSegment(&segments, leadingWs)
                }
                consumedAnySlash = true
                let capsule = PromptCapsule(kind: .slashCommand, label: token, rawToken: token)
                segments.append(.capsule(capsule))
                recordConsumed(capsule)
                scan = tokenEnd

                var wsEnd = scan
                while wsEnd < len && (chars[wsEnd] == " " || chars[wsEnd] == "\t") {
                    wsEnd += 1
                }
                if wsEnd > scan && wsEnd < len && chars[wsEnd] == "/" {
                    let nextEnd = findWhitespaceEnd(chars, from: wsEnd)
                    let nextToken = String(chars[wsEnd..<nextEnd])
                    if isValidSlashCommandToken(nextToken) {
                        appendTextSegment(&segments, String(chars[scan..<wsEnd]))
                        scan = wsEnd
                        continue
                    }
                }
                break
            }

            let bodyStart = consumedAnySlash ? scan : 0

            // Prepare known attached mention candidates (longest first)
            var seenTargetLower = Set<String>()
            var knownMatchers: [(chars: [Character], capsule: PromptCapsule)] = []
            for raw in attachedMentions {
                let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty, !trimmed.hasPrefix("/") else { continue }
                let capsule = classifyChip(trimmed)
                guard !capsule.kind.isSlashStyle else { continue }
                let matchTarget = trimmed.hasPrefix("@") ? trimmed : "@\(capsule.label)"
                let key = matchTarget.lowercased()
                if seenTargetLower.insert(key).inserted {
                    knownMatchers.append((Array(matchTarget), capsule))
                }
            }
            knownMatchers.sort { $0.chars.count > $1.chars.count }

            // 2. Scan remaining body for `@[kind:"label"]`, explicit `@prefix:name`, and known `@mention`
            var plainChars: [Character] = []
            func flushPlain() {
                if !plainChars.isEmpty {
                    appendTextSegment(&segments, String(plainChars))
                    plainChars.removeAll(keepingCapacity: true)
                }
            }

            var i = bodyStart
            while i < len {
                let ch = chars[i]
                if ch == "@" {
                    if i + 1 < len && chars[i + 1] == "[" {
                        if let match = tryParseBracketMention(chars, from: i) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                    }

                    if isMentionBoundary(chars, at: i) {
                        if let match = tryParseExplicitPrefixMention(chars, from: i) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                        if let match = tryMatchKnownMention(chars, from: i, matchers: knownMatchers) {
                            flushPlain()
                            segments.append(.capsule(match.capsule))
                            recordConsumed(match.capsule)
                            i = match.nextIndex
                            continue
                        }
                    }
                }
                plainChars.append(ch)
                i += 1
            }
            flushPlain()
        }

        // 3. Deduplicate attachedMentions against inline capsules and against each other
        var remainingChips: [PromptCapsule] = []
        var seenRemaining = Set<String>()
        for raw in attachedMentions {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            let capsule = classifyChip(trimmed)
            let keys = normalizationKeys(trimmed).union(normalizationKeys(capsule.label))
            if !keys.isDisjoint(with: consumedKeys) { continue }
            let dedupKey = "\(capsule.kind.rawValue):\(capsule.label.lowercased())"
            if seenRemaining.insert(dedupKey).inserted {
                remainingChips.append(capsule)
            }
        }

        return ParsedUserPrompt(segments: segments, remainingChips: remainingChips)
    }

    public static func classifyChip(_ raw: String) -> PromptCapsule {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return PromptCapsule(kind: .mention, label: "", rawToken: raw)
        }
        if trimmed.hasPrefix("/") {
            return PromptCapsule(kind: .slashCommand, label: trimmed, rawToken: trimmed)
        }
        let lower = trimmed.lowercased()
        if lower.hasPrefix("skill · ") || lower.hasPrefix("skill:") {
            let clean = trimmed
                .replacingOccurrences(of: "Skill · ", with: "", options: [.caseInsensitive, .anchored])
                .replacingOccurrences(of: "skill:", with: "", options: [.caseInsensitive, .anchored])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return PromptCapsule(kind: .skill, label: clean.isEmpty ? trimmed : clean, rawToken: trimmed)
        }
        if lower.hasPrefix("workflow · ") || lower.hasPrefix("workflow:") {
            let clean = trimmed
                .replacingOccurrences(of: "Workflow · ", with: "", options: [.caseInsensitive, .anchored])
                .replacingOccurrences(of: "workflow:", with: "", options: [.caseInsensitive, .anchored])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return PromptCapsule(kind: .skill, label: clean.isEmpty ? trimmed : clean, rawToken: trimmed)
        }

        for (prefix, kind) in explicitPrefixes {
            if lower.hasPrefix(prefix) {
                let payload = String(trimmed.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                let label = cleanDisplayLabel(kind: kind, rawPayload: payload)
                let fallback = trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed
                return PromptCapsule(kind: kind, label: label.isEmpty ? fallback : label, rawToken: trimmed)
            }
        }

        let withoutAt = (trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if withoutAt.hasSuffix("/") && withoutAt.count > 1 {
            return PromptCapsule(
                kind: .folder,
                label: cleanDisplayLabel(kind: .folder, rawPayload: withoutAt),
                rawToken: trimmed
            )
        }
        if looksLikeFileReference(withoutAt) {
            return PromptCapsule(
                kind: .file,
                label: cleanDisplayLabel(kind: .file, rawPayload: withoutAt),
                rawToken: trimmed
            )
        }
        return PromptCapsule(kind: .mention, label: withoutAt.isEmpty ? trimmed : withoutAt, rawToken: trimmed)
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip) -> PromptCapsule {
        let trimmed = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
        let kind: PromptCapsuleKind
        switch chip.kind {
        case .conversationMention:
            kind = .conversation
        case .fileMention, .genericFile, .pdfDocument, .archiveZip, .codeQuote, .imageScreenshot, .audioRecording, .videoClip:
            kind = .file
        case .folder:
            kind = .folder
        case .ruleMention:
            kind = .rule
        case .pluginMention:
            kind = .plugin
        case .terminalLog:
            kind = .terminal
        case .skill, .action:
            kind = trimmed.hasPrefix("/") ? .slashCommand : .skill
        }
        let cleanLabel: String
        if kind == .slashCommand {
            cleanLabel = trimmed
        } else {
            let stripped = stripKnownPrefix(trimmed)
            let cleaned = cleanDisplayLabel(kind: kind, rawPayload: stripped)
            cleanLabel = cleaned.isEmpty ? (trimmed.hasPrefix("@") ? String(trimmed.dropFirst()) : trimmed) : cleaned
        }
        return PromptCapsule(kind: kind, label: cleanLabel, rawToken: trimmed)
    }

    // MARK: - Private Helpers

    private struct InlineMatch {
        let capsule: PromptCapsule
        let nextIndex: Int
    }

    private static func tryParseBracketMention(_ chars: [Character], from start: Int) -> InlineMatch? {
        let len = chars.count
        guard start + 2 < len, chars[start] == "@", chars[start + 1] == "[" else { return nil }
        var i = start + 2
        var inQuotes = false
        var escaped = false
        var closeBracket = -1
        while i < len {
            let c = chars[i]
            if c == "\n" || c == "\r" { return nil }
            if escaped {
                escaped = false
            } else if c == "\\" && inQuotes {
                escaped = true
            } else if c == "\"" {
                inQuotes.toggle()
            } else if c == "]" && !inQuotes {
                closeBracket = i
                break
            }
            i += 1
        }
        guard closeBracket >= 0 else { return nil }
        let inner = String(chars[(start + 2)..<closeBracket]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !inner.isEmpty else { return nil }
        let rawToken = String(chars[start...closeBracket])

        let kind: PromptCapsuleKind
        let rawPayload: String
        if let colonIdx = inner.firstIndex(of: ":") {
            let kindWord = String(inner[..<colonIdx])
            if isAsciiKindWord(kindWord) {
                let rest = String(inner[inner.index(after: colonIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                kind = mapBracketKind(kindWord.lowercased())
                rawPayload = unquote(rest)
            } else {
                let unquoted = unquote(inner)
                kind = classifyChip(unquoted).kind
                rawPayload = unquoted
            }
        } else {
            let unquoted = unquote(inner)
            kind = classifyChip(unquoted).kind
            rawPayload = unquoted
        }

        let label = cleanDisplayLabel(kind: kind, rawPayload: rawPayload)
        guard !label.isEmpty else { return nil }
        return InlineMatch(
            capsule: PromptCapsule(kind: kind, label: label, rawToken: rawToken),
            nextIndex: closeBracket + 1
        )
    }

    private static func tryParseExplicitPrefixMention(_ chars: [Character], from start: Int) -> InlineMatch? {
        let slice = String(chars[start...])
        let lower = slice.lowercased()
        for (prefix, kind) in explicitPrefixes {
            guard lower.hasPrefix(prefix) else { continue }
            let payloadStart = start + prefix.count
            guard payloadStart < chars.count, !chars[payloadStart].isWhitespace else { return nil }
            var end = payloadStart
            while end < chars.count && !chars[end].isWhitespace && !isClosingBoundaryPunctuation(chars[end]) {
                end += 1
            }
            while end > payloadStart && ",.;:!?".contains(chars[end - 1]) {
                end -= 1
            }
            guard end > payloadStart else { return nil }
            let rawPayload = String(chars[payloadStart..<end])
            let label = cleanDisplayLabel(kind: kind, rawPayload: rawPayload)
            guard !label.isEmpty else { return nil }
            let rawToken = String(chars[start..<end])
            return InlineMatch(
                capsule: PromptCapsule(kind: kind, label: label, rawToken: rawToken),
                nextIndex: end
            )
        }
        return nil
    }

    private static func tryMatchKnownMention(
        _ chars: [Character],
        from start: Int,
        matchers: [(chars: [Character], capsule: PromptCapsule)]
    ) -> InlineMatch? {
        for matcher in matchers {
            let end = start + matcher.chars.count
            guard end <= chars.count else { continue }
            let candidate = String(chars[start..<end])
            let target = String(matcher.chars)
            guard candidate.caseInsensitiveCompare(target) == .orderedSame else { continue }
            if end < chars.count && isAsciiWordChar(chars[end]) { continue }
            return InlineMatch(
                capsule: PromptCapsule(kind: matcher.capsule.kind, label: matcher.capsule.label, rawToken: candidate),
                nextIndex: end
            )
        }
        return nil
    }

    private static func mapBracketKind(_ kindWord: String) -> PromptCapsuleKind {
        switch kindWord {
        case "conversation", "chat", "cascade": return .conversation
        case "file", "code", "file_line_range", "drive", "artifact": return .file
        case "folder", "dir", "directory": return .folder
        case "rule": return .rule
        case "plugin", "mcp": return .plugin
        case "terminal": return .terminal
        case "skill", "workflow": return .skill
        case "slash", "slash_command", "command": return .slashCommand
        default: return .mention
        }
    }

    private static func cleanDisplayLabel(kind: PromptCapsuleKind, rawPayload: String) -> String {
        let trimmed = rawPayload.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        switch kind {
        case .slashCommand:
            return trimmed.hasPrefix("/") ? trimmed : "/\(trimmed)"
        case .file:
            var normalized = trimmed
            if normalized.hasPrefix("file://") {
                normalized = String(normalized.dropFirst("file://".count))
            }
            while normalized.hasSuffix("/") { normalized.removeLast() }
            if let lastSlash = normalized.lastIndex(of: "/") {
                return String(normalized[normalized.index(after: lastSlash)...])
            }
            return normalized
        case .folder:
            var normalized = trimmed
            if normalized.hasPrefix("file://") {
                normalized = String(normalized.dropFirst("file://".count))
            }
            while normalized.hasSuffix("/") { normalized.removeLast() }
            let base: String
            if let lastSlash = normalized.lastIndex(of: "/") {
                base = String(normalized[normalized.index(after: lastSlash)...])
            } else {
                base = normalized
            }
            return base.isEmpty ? trimmed : "\(base)/"
        default:
            return trimmed
        }
    }

    private static func stripKnownPrefix(_ raw: String) -> String {
        let lower = raw.lowercased()
        for (prefix, _) in explicitPrefixes {
            if lower.hasPrefix(prefix) {
                return String(raw.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        if lower.hasPrefix("skill · ") || lower.hasPrefix("workflow · ") {
            if let dot = raw.firstIndex(of: "·") {
                return String(raw[raw.index(after: dot)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        return (raw.hasPrefix("@") ? String(raw.dropFirst()) : raw).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func normalizationKeys(_ raw: String) -> Set<String> {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        var out = Set<String>()
        out.insert(trimmed.lowercased())
        let stripped = stripKnownPrefix(trimmed)
        if !stripped.isEmpty {
            out.insert(stripped.lowercased())
            out.insert("@\(stripped.lowercased())")
            var normalizedPath = stripped
            if normalizedPath.hasPrefix("file://") {
                normalizedPath = String(normalizedPath.dropFirst("file://".count))
            }
            while normalizedPath.hasSuffix("/") { normalizedPath.removeLast() }
            if let lastSlash = normalizedPath.lastIndex(of: "/") {
                let base = String(normalizedPath[normalizedPath.index(after: lastSlash)...])
                if !base.isEmpty {
                    out.insert(base.lowercased())
                    out.insert("@\(base.lowercased())")
                    out.insert("\(base.lowercased())/")
                }
            }
        }
        if trimmed.hasPrefix("/") {
            out.insert(String(trimmed.dropFirst()).lowercased())
        }
        return out
    }

    private static func appendTextSegment(_ segments: inout [UserPromptInlineSegment], _ value: String) {
        guard !value.isEmpty else { return }
        if case .text(let existing) = segments.last {
            segments[segments.count - 1] = .text(existing + value)
        } else {
            segments.append(.text(value))
        }
    }

    private static func findWhitespaceEnd(_ chars: [Character], from start: Int) -> Int {
        var i = start
        while i < chars.count && !chars[i].isWhitespace {
            i += 1
        }
        return i
    }

    private static func isValidSlashCommandToken(_ token: String) -> Bool {
        let chars = Array(token)
        guard chars.count >= 2, chars[0] == "/" else { return false }
        let first = chars[1]
        guard (first >= "a" && first <= "z") || (first >= "A" && first <= "Z") else { return false }
        var seenColon = false
        for idx in 2..<chars.count {
            let c = chars[idx]
            if c == "/" { return false }
            if c == ":" {
                if seenColon || idx == chars.count - 1 { return false }
                seenColon = true
                continue
            }
            if !((c >= "a" && c <= "z") || (c >= "A" && c <= "Z") || (c >= "0" && c <= "9") || c == "_" || c == "-" || c == ".") {
                return false
            }
        }
        return true
    }

    private static func isMentionBoundary(_ chars: [Character], at index: Int) -> Bool {
        guard index > 0 else { return true }
        let prev = chars[index - 1]
        return !isAsciiWordChar(prev) && prev != "." && prev != "-" && prev != "+"
    }

    private static func isAsciiWordChar(_ c: Character) -> Bool {
        (c >= "a" && c <= "z") || (c >= "A" && c <= "Z") || (c >= "0" && c <= "9") || c == "_"
    }

    private static func isAsciiKindWord(_ s: String) -> Bool {
        !s.isEmpty && s.allSatisfy { ($0 >= "a" && $0 <= "z") || ($0 >= "A" && $0 <= "Z") || $0 == "_" || $0 == "-" }
    }

    private static func isClosingBoundaryPunctuation(_ c: Character) -> Bool {
        ")]})】」』\"'，。、；：？！".contains(c)
    }

    private static func unquote(_ s: String) -> String {
        if s.count >= 2 && s.first == "\"" && s.last == "\"" {
            return String(s.dropFirst().dropLast())
                .replacingOccurrences(of: "\\\"", with: "\"")
                .replacingOccurrences(of: "\\\\", with: "\\")
        }
        return s
    }

    private static func looksLikeFileReference(_ name: String) -> Bool {
        guard !name.isEmpty, !name.contains(" ") else { return false }
        let beforeColon = name.split(separator: ":", maxSplits: 1).first.map(String.init) ?? name
        let base = beforeColon.split(separator: "/").last.map(String.init) ?? beforeColon
        guard let dot = base.lastIndex(of: "."), dot > base.startIndex else { return false }
        let ext = String(base[base.index(after: dot)...])
        return ext.count >= 1 && ext.count <= 10 && ext.allSatisfy {
            ($0 >= "a" && $0 <= "z") || ($0 >= "A" && $0 <= "Z") || ($0 >= "0" && $0 <= "9")
        }
    }
}
