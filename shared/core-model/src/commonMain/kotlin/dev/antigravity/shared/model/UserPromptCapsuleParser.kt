package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Semantic category for `/` slash command and `@` context mention capsules rendered inside
 * user prompt bubbles and the composer strip.
 */
@Serializable(with = PromptCapsuleKindSerializer::class)
public enum class PromptCapsuleKind {
    SLASH_COMMAND,
    SKILL,
    CONVERSATION,
    FILE,
    FOLDER,
    RULE,
    PLUGIN,
    TERMINAL,
    MENTION,
    ;

    /**
     * `true` for action/command capsules (`/swarm`, `/plan`, skills) styled with the Periwinkle
     * accent capsule; `false` for neutral elevated `@` context reference capsules with semantic icons.
     */
    public val isSlashStyle: Boolean
        get() = this == SLASH_COMMAND || this == SKILL
}

public object PromptCapsuleKindSerializer : ResilientEnumSerializer<PromptCapsuleKind>(
    serialName = "dev.antigravity.shared.model.PromptCapsuleKind",
    entriesProvider = { PromptCapsuleKind.entries },
    fallbackProvider = { PromptCapsuleKind.MENTION },
)

/**
 * Single parsed `/` command or `@` context capsule.
 */
@Serializable
public data class PromptCapsule(
    public val kind: PromptCapsuleKind,
    public val label: String,
    public val rawToken: String = label,
)

/**
 * Inline run inside a parsed user prompt bubble.
 */
public sealed interface UserPromptInlineSegment {
    public data class Text(public val value: String) : UserPromptInlineSegment
    public data class Capsule(public val capsule: PromptCapsule) : UserPromptInlineSegment
}

/**
 * Result of parsing a user prompt's raw text and `attachedMentions` into inline capsule segments
 * plus deduplicated remaining attachment chips.
 */
public data class ParsedUserPrompt(
    public val segments: List<UserPromptInlineSegment>,
    public val remainingChips: List<PromptCapsule>,
) {
    public val hasInlineCapsules: Boolean
        get() = segments.any { it is UserPromptInlineSegment.Capsule }

    public val accessibilityText: String
        get() = buildString {
            for (seg in segments) {
                when (seg) {
                    is UserPromptInlineSegment.Text -> append(seg.value)
                    is UserPromptInlineSegment.Capsule -> {
                        val c = seg.capsule
                        if (c.kind == PromptCapsuleKind.SLASH_COMMAND) {
                            append(c.label)
                        } else {
                            append("@")
                            append(c.label)
                        }
                    }
                }
            }
        }
}

/**
 * Linear-time parser that turns leading `/command` tokens and inline `@[kind:"label"]` / `@mention`
 * references in user messages into structured inline capsules, while deduplicating any matching
 * entries in `attachedMentions` so bubbles never leak raw upstream syntax or show duplicate chips.
 */
public object UserPromptCapsuleParser {

    private val explicitPrefixes: List<Pair<String, PromptCapsuleKind>> = listOf(
        "@conversation:" to PromptCapsuleKind.CONVERSATION,
        "@rule:" to PromptCapsuleKind.RULE,
        "@file:" to PromptCapsuleKind.FILE,
        "@folder:" to PromptCapsuleKind.FOLDER,
        "@dir:" to PromptCapsuleKind.FOLDER,
        "@directory:" to PromptCapsuleKind.FOLDER,
        "@plugin:" to PromptCapsuleKind.PLUGIN,
        "@mcp:" to PromptCapsuleKind.PLUGIN,
        "@terminal:" to PromptCapsuleKind.TERMINAL,
        "@skill:" to PromptCapsuleKind.SKILL,
        "@workflow:" to PromptCapsuleKind.SKILL,
        "@drive:" to PromptCapsuleKind.FILE,
    )

    public fun parse(
        promptText: String?,
        attachedMentions: List<String> = emptyList(),
    ): ParsedUserPrompt {
        val text = promptText.orEmpty()
        val consumedKeys = mutableSetOf<String>()

        fun recordConsumed(capsule: PromptCapsule) {
            consumedKeys.addAll(normalizationKeys(capsule.rawToken))
            consumedKeys.addAll(normalizationKeys(capsule.label))
        }

        val segments = mutableListOf<UserPromptInlineSegment>()
        if (text.isNotEmpty()) {
            var idx = 0
            val len = text.length

            // Preserve any leading horizontal whitespace before checking leading /commands
            while (idx < len && (text[idx] == ' ' || text[idx] == '\t')) {
                idx += 1
            }
            val leadingWs = if (idx > 0) text.substring(0, idx) else ""
            var consumedAnySlash = false

            // 1. Parse leading /command (or composable chain `/plan /grill-me ...`)
            var scan = idx
            while (scan < len && text[scan] == '/') {
                val tokenEnd = findWhitespaceEnd(text, scan)
                val token = text.substring(scan, tokenEnd)
                if (!isValidSlashCommandToken(token)) {
                    break
                }
                if (!consumedAnySlash && leadingWs.isNotEmpty()) {
                    appendTextSegment(segments, leadingWs)
                }
                consumedAnySlash = true
                val capsule = PromptCapsule(
                    kind = PromptCapsuleKind.SLASH_COMMAND,
                    label = token,
                    rawToken = token,
                )
                segments.add(UserPromptInlineSegment.Capsule(capsule))
                recordConsumed(capsule)
                scan = tokenEnd

                // Look ahead for chained `/command` separated only by horizontal spaces
                var wsEnd = scan
                while (wsEnd < len && (text[wsEnd] == ' ' || text[wsEnd] == '\t')) {
                    wsEnd += 1
                }
                if (wsEnd > scan && wsEnd < len && text[wsEnd] == '/') {
                    val nextEnd = findWhitespaceEnd(text, wsEnd)
                    val nextToken = text.substring(wsEnd, nextEnd)
                    if (isValidSlashCommandToken(nextToken)) {
                        appendTextSegment(segments, text.substring(scan, wsEnd))
                        scan = wsEnd
                        continue
                    }
                }
                break
            }

            val bodyStart = if (consumedAnySlash) scan else 0

            // Prepare known attached mention candidates (longest first) for safe inline @mention matching
            val knownMentionMatchers: List<Pair<String, PromptCapsule>> = attachedMentions
                .mapNotNull { raw ->
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("/")) return@mapNotNull null
                    val capsule = classifyChip(trimmed)
                    if (capsule.kind.isSlashStyle) return@mapNotNull null
                    val matchTarget = if (trimmed.startsWith("@")) trimmed else "@${capsule.label}"
                    matchTarget to capsule
                }
                .distinctBy { it.first.lowercase() }
                .sortedByDescending { it.first.length }

            // 2. Scan remaining body for `@[kind:"label"]`, explicit `@prefix:name`, and known `@mention`
            val plainBuffer = StringBuilder()
            fun flushPlain() {
                if (plainBuffer.isNotEmpty()) {
                    appendTextSegment(segments, plainBuffer.toString())
                    plainBuffer.setLength(0)
                }
            }

            var i = bodyStart
            while (i < len) {
                val ch = text[i]
                if (ch == '@') {
                    // 2a. Structured `@[kind:"label"]` / `@[kind:label]` / `@[label]`
                    if (i + 1 < len && text[i + 1] == '[') {
                        val bracketMatch = tryParseBracketMention(text, i)
                        if (bracketMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(bracketMatch.capsule))
                            recordConsumed(bracketMatch.capsule)
                            i = bracketMatch.nextIndex
                            continue
                        }
                    }

                    // 2b. Check boundary so emails (`user@example.com`) are never matched
                    if (isMentionBoundary(text, i)) {
                        val prefixMatch = tryParseExplicitPrefixMention(text, i)
                        if (prefixMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(prefixMatch.capsule))
                            recordConsumed(prefixMatch.capsule)
                            i = prefixMatch.nextIndex
                            continue
                        }

                        val knownMatch = tryMatchKnownMention(text, i, knownMentionMatchers)
                        if (knownMatch != null) {
                            flushPlain()
                            segments.add(UserPromptInlineSegment.Capsule(knownMatch.capsule))
                            recordConsumed(knownMatch.capsule)
                            i = knownMatch.nextIndex
                            continue
                        }
                    }
                }
                plainBuffer.append(ch)
                i += 1
            }
            flushPlain()
        }

        // 3. Deduplicate attachedMentions against inline capsules and against each other
        val remainingChips = mutableListOf<PromptCapsule>()
        val seenRemaining = mutableSetOf<String>()
        for (raw in attachedMentions) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val capsule = classifyChip(trimmed)
            val keys = normalizationKeys(trimmed) + normalizationKeys(capsule.label)
            if (keys.any { it in consumedKeys }) continue
            val dedupKey = "${capsule.kind.name}:${capsule.label.lowercase()}"
            if (seenRemaining.add(dedupKey)) {
                remainingChips.add(capsule)
            }
        }

        return ParsedUserPrompt(
            segments = segments,
            remainingChips = remainingChips,
        )
    }

    /**
     * Classifies a raw chip label (from `attachedMentions` or composer) into a typed [PromptCapsule].
     */
    public fun classifyChip(raw: String): PromptCapsule {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return PromptCapsule(kind = PromptCapsuleKind.MENTION, label = "", rawToken = raw)
        }
        if (trimmed.startsWith("/")) {
            return PromptCapsule(kind = PromptCapsuleKind.SLASH_COMMAND, label = trimmed, rawToken = trimmed)
        }
        val lower = trimmed.lowercase()
        if (lower.startsWith("skill · ") || lower.startsWith("skill:")) {
            val clean = trimmed.substringAfter("·").substringAfter(":").trim().ifEmpty { trimmed }
            return PromptCapsule(kind = PromptCapsuleKind.SKILL, label = clean, rawToken = trimmed)
        }
        if (lower.startsWith("workflow · ") || lower.startsWith("workflow:")) {
            val clean = trimmed.substringAfter("·").substringAfter(":").trim().ifEmpty { trimmed }
            return PromptCapsule(kind = PromptCapsuleKind.SKILL, label = clean, rawToken = trimmed)
        }

        for ((prefix, kind) in explicitPrefixes) {
            if (lower.startsWith(prefix)) {
                val payload = trimmed.substring(prefix.length).trim()
                val label = cleanDisplayLabel(kind, payload).ifEmpty { trimmed.removePrefix("@") }
                return PromptCapsule(kind = kind, label = label, rawToken = trimmed)
            }
        }

        val withoutAt = trimmed.removePrefix("@").trim()
        if (withoutAt.endsWith("/") && withoutAt.length > 1) {
            return PromptCapsule(
                kind = PromptCapsuleKind.FOLDER,
                label = cleanDisplayLabel(PromptCapsuleKind.FOLDER, withoutAt),
                rawToken = trimmed,
            )
        }
        if (looksLikeFileReference(withoutAt)) {
            return PromptCapsule(
                kind = PromptCapsuleKind.FILE,
                label = cleanDisplayLabel(PromptCapsuleKind.FILE, withoutAt),
                rawToken = trimmed,
            )
        }
        return PromptCapsule(
            kind = PromptCapsuleKind.MENTION,
            label = withoutAt.ifEmpty { trimmed },
            rawToken = trimmed,
        )
    }

    /**
     * Maps a [ComposerAttachmentChip] into a [PromptCapsule] for consistent capsule rendering
     * across both composer and user message bubbles.
     */
    public fun fromComposerChip(chip: ComposerAttachmentChip): PromptCapsule {
        val trimmed = chip.label.trim()
        val kind = when (chip.kind) {
            ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> PromptCapsuleKind.CONVERSATION
            ComposerAttachmentChip.Kind.FILE_MENTION,
            ComposerAttachmentChip.Kind.PDF_DOCUMENT,
            ComposerAttachmentChip.Kind.DIFF_QUOTE,
            -> PromptCapsuleKind.FILE
            ComposerAttachmentChip.Kind.FOLDER -> PromptCapsuleKind.FOLDER
            ComposerAttachmentChip.Kind.RULE_MENTION -> PromptCapsuleKind.RULE
            ComposerAttachmentChip.Kind.PLUGIN_MENTION -> PromptCapsuleKind.PLUGIN
            ComposerAttachmentChip.Kind.TERMINAL_LOG -> PromptCapsuleKind.TERMINAL
            ComposerAttachmentChip.Kind.SKILL,
            ComposerAttachmentChip.Kind.WORKFLOW,
            -> if (trimmed.startsWith("/")) PromptCapsuleKind.SLASH_COMMAND else PromptCapsuleKind.SKILL
            ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            ComposerAttachmentChip.Kind.AUDIO_CLIP,
            ComposerAttachmentChip.Kind.VIDEO_CLIP,
            -> PromptCapsuleKind.FILE
        }
        val cleanLabel = when {
            kind == PromptCapsuleKind.SLASH_COMMAND -> trimmed
            else -> {
                val stripped = stripKnownPrefix(trimmed)
                cleanDisplayLabel(kind, stripped).ifEmpty { trimmed.removePrefix("@") }
            }
        }
        return PromptCapsule(kind = kind, label = cleanLabel, rawToken = trimmed)
    }

    /**
     * Finds the ranges of leading valid `/command` tokens in a composer draft string, used to
     * accent-highlight slash commands in the composer input without altering cursor offsets.
     */
    public fun leadingSlashCommandRanges(draft: String): List<IntRange> {
        if (draft.isEmpty()) return emptyList()
        val ranges = mutableListOf<IntRange>()
        var scan = 0
        val len = draft.length
        while (scan < len && (draft[scan] == ' ' || draft[scan] == '\t')) {
            scan += 1
        }
        while (scan < len && draft[scan] == '/') {
            val end = findWhitespaceEnd(draft, scan)
            val token = draft.substring(scan, end)
            if (!isValidSlashCommandToken(token)) break
            ranges.add(scan until end)
            var wsEnd = end
            while (wsEnd < len && (draft[wsEnd] == ' ' || draft[wsEnd] == '\t')) {
                wsEnd += 1
            }
            if (wsEnd > end && wsEnd < len && draft[wsEnd] == '/') {
                scan = wsEnd
            } else {
                break
            }
        }
        return ranges
    }

    private data class InlineMatch(
        val capsule: PromptCapsule,
        val nextIndex: Int,
    )

    private fun tryParseBracketMention(text: String, start: Int): InlineMatch? {
        val len = text.length
        if (start + 2 >= len || text[start] != '@' || text[start + 1] != '[') return null
        var i = start + 2
        var inQuotes = false
        var escaped = false
        var closeBracket = -1
        while (i < len) {
            val c = text[i]
            if (c == '\n' || c == '\r') return null
            if (escaped) {
                escaped = false
            } else if (c == '\\' && inQuotes) {
                escaped = true
            } else if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ']' && !inQuotes) {
                closeBracket = i
                break
            }
            i += 1
        }
        if (closeBracket < 0) return null
        val inner = text.substring(start + 2, closeBracket).trim()
        if (inner.isEmpty()) return null
        val rawToken = text.substring(start, closeBracket + 1)

        val colonIdx = inner.indexOf(':')
        val (kind, rawPayload) = if (colonIdx > 0 && isAsciiKindWord(inner.substring(0, colonIdx))) {
            val kindWord = inner.substring(0, colonIdx).lowercase()
            val rest = inner.substring(colonIdx + 1).trim()
            mapBracketKind(kindWord) to unquote(rest)
        } else {
            val unquoted = unquote(inner)
            classifyChip(unquoted).kind to unquoted
        }

        val label = cleanDisplayLabel(kind, rawPayload)
        if (label.isEmpty()) return null
        return InlineMatch(
            capsule = PromptCapsule(kind = kind, label = label, rawToken = rawToken),
            nextIndex = closeBracket + 1,
        )
    }

    private fun tryParseExplicitPrefixMention(text: String, start: Int): InlineMatch? {
        val remaining = text.substring(start)
        val remainingLower = remaining.lowercase()
        for ((prefix, kind) in explicitPrefixes) {
            if (!remainingLower.startsWith(prefix)) continue
            val payloadStart = start + prefix.length
            if (payloadStart >= text.length || text[payloadStart].isWhitespace()) return null
            var end = payloadStart
            while (end < text.length && !text[end].isWhitespace() && !isClosingBoundaryPunctuation(text[end])) {
                end += 1
            }
            while (end > payloadStart && text[end - 1] in ",.;:!?") {
                end -= 1
            }
            if (end <= payloadStart) return null
            val rawPayload = text.substring(payloadStart, end)
            val label = cleanDisplayLabel(kind, rawPayload)
            if (label.isEmpty()) return null
            val rawToken = text.substring(start, end)
            return InlineMatch(
                capsule = PromptCapsule(kind = kind, label = label, rawToken = rawToken),
                nextIndex = end,
            )
        }
        return null
    }

    private fun tryMatchKnownMention(
        text: String,
        start: Int,
        knownMatchers: List<Pair<String, PromptCapsule>>,
    ): InlineMatch? {
        for ((target, capsule) in knownMatchers) {
            val end = start + target.length
            if (end > text.length) continue
            val slice = text.substring(start, end)
            if (!slice.equals(target, ignoreCase = true)) continue
            if (end < text.length && isAsciiWordChar(text[end])) continue
            return InlineMatch(
                capsule = capsule.copy(rawToken = slice),
                nextIndex = end,
            )
        }
        return null
    }

    private fun mapBracketKind(kindWord: String): PromptCapsuleKind = when (kindWord) {
        "conversation", "chat", "cascade" -> PromptCapsuleKind.CONVERSATION
        "file", "code", "file_line_range", "drive", "artifact" -> PromptCapsuleKind.FILE
        "folder", "dir", "directory" -> PromptCapsuleKind.FOLDER
        "rule" -> PromptCapsuleKind.RULE
        "plugin", "mcp" -> PromptCapsuleKind.PLUGIN
        "terminal" -> PromptCapsuleKind.TERMINAL
        "skill", "workflow" -> PromptCapsuleKind.SKILL
        "slash", "slash_command", "command" -> PromptCapsuleKind.SLASH_COMMAND
        else -> PromptCapsuleKind.MENTION
    }

    private fun cleanDisplayLabel(kind: PromptCapsuleKind, rawPayload: String): String {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return ""
        return when (kind) {
            PromptCapsuleKind.SLASH_COMMAND -> if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            PromptCapsuleKind.FILE -> {
                val normalized = trimmed.removePrefix("file://").trimEnd('/')
                if ('/' in normalized) normalized.substringAfterLast('/') else normalized
            }
            PromptCapsuleKind.FOLDER -> {
                val normalized = trimmed.removePrefix("file://").trimEnd('/')
                val base = if ('/' in normalized) normalized.substringAfterLast('/') else normalized
                if (base.isEmpty()) trimmed else "$base/"
            }
            else -> trimmed
        }
    }

    private fun stripKnownPrefix(raw: String): String {
        val lower = raw.lowercase()
        for ((prefix, _) in explicitPrefixes) {
            if (lower.startsWith(prefix)) {
                return raw.substring(prefix.length).trim()
            }
        }
        if (lower.startsWith("skill · ") || lower.startsWith("workflow · ")) {
            return raw.substringAfter("·").trim()
        }
        return raw.removePrefix("@").trim()
    }

    private fun normalizationKeys(raw: String): Set<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptySet()
        val out = mutableSetOf<String>()
        out.add(trimmed.lowercase())
        val stripped = stripKnownPrefix(trimmed)
        if (stripped.isNotEmpty()) {
            out.add(stripped.lowercase())
            out.add("@${stripped.lowercase()}")
            val normalizedPath = stripped.removePrefix("file://").trimEnd('/')
            if ('/' in normalizedPath) {
                val base = normalizedPath.substringAfterLast('/')
                if (base.isNotEmpty()) {
                    out.add(base.lowercase())
                    out.add("@${base.lowercase()}")
                    out.add("${base.lowercase()}/")
                }
            }
        }
        if (trimmed.startsWith("/")) {
            out.add(trimmed.removePrefix("/").lowercase())
        }
        return out
    }

    private fun appendTextSegment(segments: MutableList<UserPromptInlineSegment>, value: String) {
        if (value.isEmpty()) return
        val last = segments.lastOrNull()
        if (last is UserPromptInlineSegment.Text) {
            segments[segments.lastIndex] = UserPromptInlineSegment.Text(last.value + value)
        } else {
            segments.add(UserPromptInlineSegment.Text(value))
        }
    }

    private fun findWhitespaceEnd(text: String, start: Int): Int {
        var i = start
        while (i < text.length && !text[i].isWhitespace()) {
            i += 1
        }
        return i
    }

    private fun isValidSlashCommandToken(token: String): Boolean {
        if (token.length < 2 || token[0] != '/') return false
        val first = token[1]
        if (!((first in 'a'..'z') || (first in 'A'..'Z'))) return false
        var seenColon = false
        for (idx in 2 until token.length) {
            val c = token[idx]
            if (c == '/') return false
            if (c == ':') {
                if (seenColon || idx == token.lastIndex) return false
                seenColon = true
                continue
            }
            if (!(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == '.')) {
                return false
            }
        }
        return true
    }

    private fun isMentionBoundary(text: String, index: Int): Boolean {
        if (index == 0) return true
        val prev = text[index - 1]
        return !isAsciiWordChar(prev) && prev != '.' && prev != '-' && prev != '+'
    }

    private fun isAsciiWordChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private fun isAsciiKindWord(s: String): Boolean =
        s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it == '_' || it == '-' }

    private fun isClosingBoundaryPunctuation(c: Char): Boolean =
        c in ")]}）】」』\"'，。、；：？！"

    private fun unquote(s: String): String {
        if (s.length >= 2 && s.first() == '"' && s.last() == '"') {
            return s.substring(1, s.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        return s
    }

    private fun looksLikeFileReference(name: String): Boolean {
        if (name.isEmpty() || name.contains(' ')) return false
        val base = name.substringBefore(':').substringAfterLast('/')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot >= base.lastIndex) return false
        val ext = base.substring(dot + 1)
        return ext.length in 1..10 && ext.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
    }
}
