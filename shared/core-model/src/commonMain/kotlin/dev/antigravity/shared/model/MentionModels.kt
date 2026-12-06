package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Active trailing `@mention` token parsed from the composer draft.
 * Triggers on a bare `@` (empty [query]) as well as `@keyword`, and ignores emails such as `foo@bar.com`.
 */
@Serializable
public data class MentionMatchContext(
    public val query: String,
    public val tokenStartIndex: Int,
) {
    public val isBareTrigger: Boolean get() = query.isEmpty()
}

/**
 * Category filter when browsing `@` mentions after typing a bare `@`.
 */
@Serializable(with = MentionBrowseCategorySerializer::class)
public enum class MentionBrowseCategory(public val displayTitle: String) {
    RULES("Rules"),
    CONVERSATIONS("Conversations"),
    PLUGINS("Plugins"),
}

public object MentionBrowseCategorySerializer : ResilientEnumSerializer<MentionBrowseCategory>(
    serialName = "dev.antigravity.shared.model.MentionBrowseCategory",
    entriesProvider = { MentionBrowseCategory.entries },
    fallbackProvider = { MentionBrowseCategory.CONVERSATIONS },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        MentionBrowseCategory.entries.firstOrNull { normalizeResilientEnumToken(it.displayTitle) == norm }
    },
)

/**
 * Single file or directory match returned by the host `SearchWorkspaceFiles` RPC.
 */
@Serializable
public data class WorkspaceFileSearchItem(
    public val path: String,
    public val displayName: String,
    public val uri: String,
    public val isDirectory: Boolean = false,
    public val isRecent: Boolean = false,
)

/**
 * Result of querying the paired host's workspace file search (`SearchWorkspaceFiles`),
 * distinguishing empty matches from an unsupported Desktop host so the UI never fails silently.
 */
@Serializable
public data class WorkspaceFileSearchResult(
    public val files: List<WorkspaceFileSearchItem> = emptyList(),
    public val isHostUnsupported: Boolean = false,
    public val unsupportedMessage: String? = null,
    public val errorMessage: String? = null,
) {
    public companion object {
        public val empty: WorkspaceFileSearchResult = WorkspaceFileSearchResult()
    }
}

/**
 * Unified KMP `@` mention parser, candidate builder, typo-tolerant ranker, and typed attachment mapper.
 *
 * Parity with Antigravity Web:
 * - Remote Control (Desktop host): bare `@` browses Rules, Conversations, and installed Plugins
 *   (plus recently opened / indexed workspace files); typing `@keyword` searches host files
 *   (grouped into Recently opened + Files) alongside Rules, Conversations, and Plugins.
 * - Cloud sessions (`/remote`): only Rules and Conversations are shown (host files & plugins excluded).
 */
public object MentionContextEngine {

    /**
     * Detects an active trailing `@token` in [draft].
     * Returns `null` when [draft] ends with whitespace, has no `@`, or the `@` is preceded by a
     * non-whitespace character (e.g. `user@example.com`).
     */
    public fun activeMentionContext(draft: String): MentionMatchContext? {
        if (draft.isEmpty() || draft.last().isWhitespace()) return null
        var tokenStart = draft.length
        while (tokenStart > 0 && !draft[tokenStart - 1].isWhitespace()) {
            tokenStart -= 1
        }
        val activeToken = draft.substring(tokenStart)
        if (!activeToken.startsWith("@")) return null
        val query = activeToken.drop(1)
        return MentionMatchContext(
            query = query,
            tokenStartIndex = tokenStart,
        )
    }

    /**
     * Removes the active trailing `@token` from [toDraft] after a candidate chip is attached.
     */
    public fun applySelection(toDraft: String): String {
        val ctx = activeMentionContext(toDraft) ?: return toDraft
        val prefix = toDraft.substring(0, ctx.tokenStartIndex)
        return prefix
    }

    /**
     * Appends a mention trigger token (e.g. `"@"` or `"@drive:"`) to [toDraft] with a clean
     * whitespace boundary so [activeMentionContext] immediately opens the floating mention popup.
     */
    public fun appendMentionTrigger(toDraft: String, token: String = "@"): String {
        val cleanToken = token.ifBlank { "@" }
        if (toDraft.isEmpty()) return cleanToken
        if (toDraft.endsWith(cleanToken, ignoreCase = true)) return toDraft
        if (toDraft.last().isWhitespace()) return "$toDraft$cleanToken"
        return "$toDraft $cleanToken"
    }

    /**
     * Prepares [toDraft] for opening the `/` Actions & Skills slash popup from Add Context.
     * - Empty draft -> `"/"`
     * - Already an active slash token -> unchanged
     * - Composable chain of `/commands` -> appends `" /"`
     * - Existing prose draft -> returns `null` so the UI opens the slash popup in forced mode
     *   and [SlashCommandItem.applySelection] prepends the chosen `/command`.
     */
    public fun prepareSlashTriggerDraft(toDraft: String): String? {
        if (toDraft.trim().isEmpty()) return "/"
        if (SlashCommandItem.activeSlashContext(toDraft) != null) return toDraft
        val trimmed = toDraft.trim()
        val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isNotEmpty() && tokens.all { it.startsWith("/") && it.length >= 2 }) {
            return "${toDraft.trimEnd()} /"
        }
        return null
    }

    /**
     * Returns `true` when [plugin] corresponds to the official Antigravity Google Drive plugin.
     */
    public fun isGoogleDrivePlugin(plugin: PluginCatalogItem): Boolean {
        val candidates = listOf(plugin.id, plugin.name, plugin.directoryName)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return candidates.any { raw ->
            raw == "gdrive" ||
                raw == "google drive" ||
                raw == "google-drive" ||
                raw == "google_drive" ||
                raw.endsWith("/gdrive") ||
                raw.endsWith("-gdrive") ||
                raw.contains("google-drive") ||
                raw.contains("google_drive") ||
                raw.contains("google drive")
        }
    }

    /**
     * Returns `true` when the connected host has the Google Drive plugin installed and enabled.
     * Mirrors Antigravity Web: Remote Control shows `Drive · Set up` until enabled, then allows `@drive:`.
     */
    public fun hasGoogleDrivePluginEnabled(plugins: List<PluginCatalogItem>): Boolean =
        plugins.any { it.isEnabled && isGoogleDrivePlugin(it) }

    /**
     * Available browse categories for bare `@` depending on session runtime.
     */
    public fun browseCategories(isCloudSession: Boolean): List<MentionBrowseCategory> =
        if (isCloudSession) {
            listOf(MentionBrowseCategory.RULES, MentionBrowseCategory.CONVERSATIONS)
        } else {
            listOf(MentionBrowseCategory.RULES, MentionBrowseCategory.CONVERSATIONS, MentionBrowseCategory.PLUGINS)
        }

    /**
     * Builds ranked `@` mention candidates from live workspace files, host search results,
     * rules, conversations, plugins, and (in verification mode) fixture candidates.
     */
    public fun buildCandidates(
        query: String,
        isCloudSession: Boolean,
        hostSearchFiles: List<WorkspaceFileSearchItem> = emptyList(),
        workspaceIndexedFiles: List<String> = emptyList(),
        workspaceUri: String = "",
        rules: List<RuleSummary> = emptyList(),
        conversations: List<CascadeSummary> = emptyList(),
        plugins: List<PluginCatalogItem> = emptyList(),
        fixtureCandidates: List<ContextCandidateItem> = emptyList(),
        activeCascadeId: String = "",
        browseFilter: MentionBrowseCategory? = null,
        maxPerSection: Int = 12,
    ): List<ContextCandidateItem> {
        val q = query.trim().lowercase()
        val seenIds = linkedSetOf<String>()
        val rawPool = mutableListOf<ContextCandidateItem>()

        fun addCandidate(item: ContextCandidateItem) {
            if (seenIds.add(item.id)) {
                rawPool.add(item)
            }
        }

        // 1. Host Files (Recently opened + Files) — Remote Control / Desktop only
        if (!isCloudSession && browseFilter == null) {
            val seenPaths = linkedSetOf<String>()
            for (file in hostSearchFiles) {
                val normPath = file.path.trim()
                if (normPath.isEmpty() || !seenPaths.add(normPath.lowercase())) continue
                val category = if (file.isDirectory) ContextCandidateCategory.FOLDER else ContextCandidateCategory.FILES
                val title = file.displayName.ifBlank { normPath.substringAfterLast('/') }
                val dirSubtitle = normPath.substringBeforeLast('/', "").ifBlank { normPath }
                addCandidate(
                    ContextCandidateItem(
                        id = "file:$normPath",
                        category = category,
                        title = title,
                        subtitle = if (file.isRecent) "Recently opened · $dirSubtitle" else dirSubtitle,
                        chipLabel = "@$title",
                        targetUri = file.uri.ifBlank { resolveFileUri(normPath, workspaceUri) },
                        isRecent = file.isRecent,
                    ),
                )
            }

            for (rawPath in workspaceIndexedFiles) {
                val normPath = rawPath.trim()
                if (normPath.isEmpty() || !seenPaths.add(normPath.lowercase())) continue
                val isDir = normPath.endsWith("/")
                val trimmedPath = normPath.trimEnd('/')
                val title = if (isDir) "${trimmedPath.substringAfterLast('/')}/" else trimmedPath.substringAfterLast('/')
                addCandidate(
                    ContextCandidateItem(
                        id = "file:$normPath",
                        category = if (isDir) ContextCandidateCategory.FOLDER else ContextCandidateCategory.FILES,
                        title = title,
                        subtitle = normPath,
                        chipLabel = "@$title",
                        targetUri = resolveFileUri(normPath, workspaceUri),
                        isRecent = false,
                    ),
                )
            }
        }

        // 2. Rules — available on both Remote Control and Cloud
        if (browseFilter == null || browseFilter == MentionBrowseCategory.RULES) {
            for (rule in rules) {
                if (!rule.isActive) continue
                val cleanName = rule.name.trim()
                if (cleanName.isEmpty()) continue
                addCandidate(
                    ContextCandidateItem(
                        id = "rule:${rule.id}",
                        category = ContextCandidateCategory.RULES,
                        title = cleanName,
                        subtitle = rule.preview.ifBlank { "${rule.scope} rule" },
                        chipLabel = "@rule:$cleanName",
                        targetUri = "rule://${rule.scope.lowercase()}/$cleanName",
                    ),
                )
            }
        }

        // 3. Conversations — available on both Remote Control and Cloud
        if (browseFilter == null || browseFilter == MentionBrowseCategory.CONVERSATIONS) {
            val eligibleSummaries = conversations
                .filter { !it.isArchived && it.cascadeId != activeCascadeId && it.title.isNotBlank() }
                .take(24)
            for (summary in eligibleSummaries) {
                val title = summary.title.trim()
                if (title.isEmpty()) continue
                val sub = buildString {
                    append("Conversation")
                    if (summary.projectSlug.isNotBlank()) {
                        append(" · ")
                        append(summary.projectSlug)
                    }
                }
                addCandidate(
                    ContextCandidateItem(
                        id = "conv:${summary.cascadeId}",
                        category = ContextCandidateCategory.MENTIONS,
                        title = title,
                        subtitle = sub,
                        chipLabel = "@$title",
                        targetUri = summary.cascadeId,
                    ),
                )
            }
        }

        // 4. Installed / Enabled Plugins — Remote Control / Desktop only
        if (!isCloudSession && (browseFilter == null || browseFilter == MentionBrowseCategory.PLUGINS)) {
            val eligiblePlugins = plugins.filter { it.isInstalled || it.isEnabled }
            for (plugin in eligiblePlugins) {
                val cleanName = plugin.name.trim()
                if (cleanName.isEmpty()) continue
                addCandidate(
                    ContextCandidateItem(
                        id = "plugin:${plugin.id}",
                        category = ContextCandidateCategory.PLUGINS,
                        title = cleanName,
                        subtitle = plugin.summary.ifBlank { "${plugin.scope} plugin" },
                        chipLabel = "@$cleanName",
                        targetUri = "plugin://${plugin.id}",
                    ),
                )
            }
        }

        // 5. Verification / ESDD fixture fallback candidates (filtered for Cloud)
        for (fixture in fixtureCandidates) {
            if (isCloudSession && (
                fixture.category == ContextCandidateCategory.FILES ||
                    fixture.category == ContextCandidateCategory.FOLDER ||
                    fixture.category == ContextCandidateCategory.PLUGINS ||
                    fixture.category == ContextCandidateCategory.DRIVE
                )
            ) {
                continue
            }
            val matchesBrowse = when (browseFilter) {
                null -> true
                MentionBrowseCategory.RULES -> fixture.category == ContextCandidateCategory.RULES
                MentionBrowseCategory.CONVERSATIONS -> fixture.category == ContextCandidateCategory.MENTIONS
                MentionBrowseCategory.PLUGINS -> fixture.category == ContextCandidateCategory.PLUGINS
            }
            if (matchesBrowse) {
                addCandidate(fixture)
            }
        }

        if (q.isEmpty()) {
            return limitPerCategory(rawPool, maxPerSection)
        }

        val ranked = rawPool
            .mapIndexedNotNull { idx, candidate ->
                matchRank(q, candidate.title, candidate.subtitle)?.let { rank ->
                    Triple(rank, idx, candidate)
                }
            }
            .sortedWith(
                compareBy<Triple<Int, Int, ContextCandidateItem>> { it.first }
                    .thenByDescending { it.third.isRecent }
                    .thenBy { it.second },
            )
            .map { it.third }

        return limitPerCategory(ranked, maxPerSection)
    }

    /**
     * Converts a selected [ContextCandidateItem] into a typed [ComposerAttachmentChip],
     * preserving its true `Kind` (`FILE_MENTION`, `FOLDER`, `CONVERSATION_MENTION`, `RULE_MENTION`,
     * `PLUGIN_MENTION`, `SKILL`, `WORKFLOW`, `TERMINAL_LOG`) and `targetUri`.
     */
    public fun toAttachmentChip(
        candidate: ContextCandidateItem,
        workspaceUri: String = "",
    ): ComposerAttachmentChip {
        val kind = candidate.attachmentKind
        val label = candidate.chipLabel.ifBlank { "@${candidate.title}" }
        val resolvedUri = candidate.targetUri?.takeIf { it.isNotBlank() } ?: when (kind) {
            ComposerAttachmentChip.Kind.FILE_MENTION,
            ComposerAttachmentChip.Kind.FOLDER,
            -> resolveFileUri(candidate.title, workspaceUri)
            ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> candidate.id.removePrefix("conv:")
            ComposerAttachmentChip.Kind.RULE_MENTION -> "rule://${candidate.title}"
            ComposerAttachmentChip.Kind.PLUGIN_MENTION -> "plugin://${candidate.id.removePrefix("plugin:")}"
            ComposerAttachmentChip.Kind.SKILL -> "skill://${candidate.title}"
            ComposerAttachmentChip.Kind.WORKFLOW -> "workflow://${candidate.title}"
            ComposerAttachmentChip.Kind.TERMINAL_LOG -> "terminal://${candidate.id}"
            else -> candidate.id
        }
        return ComposerAttachmentChip(
            id = "mention-${candidate.id}",
            kind = kind,
            label = label,
            targetUri = resolvedUri,
        )
    }

    public fun matchRank(queryLower: String, title: String, subtitle: String): Int? {
        if (queryLower.isEmpty()) return 0
        val titleLower = title.lowercase()
        val hay = "$titleLower ${subtitle.lowercase()}"
        if (titleLower == queryLower) return 0
        if (titleLower.startsWith(queryLower)) return 1
        if (titleLower.contains(queryLower)) return 2
        if (hay.contains(queryLower)) return 3
        if (isSubsequence(queryLower, titleLower)) return 4
        if (isSubsequence(queryLower, hay)) return 5
        return null
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var ni = 0
        for (ch in haystack) {
            if (ni < needle.length && ch == needle[ni]) {
                ni += 1
            }
        }
        return ni == needle.length
    }

    private fun limitPerCategory(
        items: List<ContextCandidateItem>,
        maxPerSection: Int,
    ): List<ContextCandidateItem> {
        if (maxPerSection <= 0) return items
        val counts = mutableMapOf<String, Int>()
        val out = mutableListOf<ContextCandidateItem>()
        for (item in items) {
            val bucket = if (item.isRecent && (item.category == ContextCandidateCategory.FILES || item.category == ContextCandidateCategory.FOLDER)) {
                "RECENT"
            } else {
                item.category.name
            }
            val current = counts[bucket] ?: 0
            if (current < maxPerSection) {
                counts[bucket] = current + 1
                out.add(item)
            }
        }
        return out
    }

    private fun resolveFileUri(pathOrName: String, workspaceUri: String): String {
        val cleaned = pathOrName.trim()
        if (cleaned.startsWith("file://") || cleaned.startsWith("cloud://") || cleaned.startsWith("antigravity://")) {
            return cleaned
        }
        if (cleaned.startsWith("/")) {
            return "file://$cleaned"
        }
        val ws = workspaceUri.trim()
        if (ws.isEmpty() || ws.startsWith("cloud://")) {
            return "antigravity://file/$cleaned"
        }
        val base = ws.removePrefix("file://").trimEnd('/')
        return "file://$base/$cleaned"
    }
}
