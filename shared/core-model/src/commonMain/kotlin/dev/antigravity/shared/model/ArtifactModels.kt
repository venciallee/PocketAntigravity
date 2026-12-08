package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

@Serializable(with = ArtifactKindSerializer::class)
public enum class ArtifactKind {
    IMPLEMENTATION_PLAN,
    WALKTHROUGH,
    TASK_LIST,
    GENERATIVE_UI_HTML,
    URL_BOOKMARK,
    PDF_DOCUMENT,
    JUPYTER_NOTEBOOK,
    IMAGE_ASSET,
    VIDEO_ASSET,
    UNKNOWN,
}

public object ArtifactKindSerializer : ResilientEnumSerializer<ArtifactKind>(
    serialName = "dev.antigravity.shared.model.ArtifactKind",
    entriesProvider = { ArtifactKind.entries },
    fallbackProvider = { ArtifactKind.UNKNOWN },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        when (norm) {
            "unsupportedasset", "unknown" -> ArtifactKind.UNKNOWN
            else -> null
        }
    },
)

@Serializable
public data class ArtifactSnapshot(
    public val artifactPath: String,
    public val title: String,
    public val summary: String,
    public val kind: ArtifactKind,
    public val content: String,
    public val requestFeedback: Boolean = false,
    public val userFacing: Boolean = true,
    public val version: Int = 1,
    public val updatedAtEpochMs: Long = 0L,
    public val rawKindName: String? = null,
) {
    public val id: String get() = artifactPath

    public val isUserVisibleArtifact: Boolean
        get() = userFacing && !isInternalOrUploadedPath(artifactPath)

    public companion object {
        /**
         * Returns `true` for user-uploaded attachments (`.user_uploaded/`, `uploaded_media_*`)
         * and internal agent scratch/log/metadata files that must never surface as user-facing
         * artifacts or Implementation Plans.
         */
        public fun isInternalOrUploadedPath(path: String): Boolean {
            val normalized = ResolvedEmbedResource.normalizePath(path).trim().lowercase()
            if (normalized.isEmpty()) return true
            if (normalized.contains("/.user_uploaded/") ||
                normalized.contains("/.system_generated/") ||
                normalized.contains("/scratch/")
            ) {
                return true
            }
            val base = normalized.trimEnd('/').substringAfterLast('/')
            if (base.isEmpty()) return true
            if (base.startsWith("uploaded_media_") || base.startsWith(".")) return true
            if (base == "transcript.jsonl" ||
                base == "transcript_full.jsonl" ||
                base.endsWith(".metadata.json") ||
                base.endsWith(".resolved")
            ) {
                return true
            }
            return false
        }

        /**
         * Infers [ArtifactKind] from a path without misclassifying arbitrary extensionless files
         * (such as `uploaded_media_0_*`) as [ArtifactKind.IMPLEMENTATION_PLAN].
         */
        public fun inferKindFromPath(path: String): Pair<ArtifactKind, String?> {
            val lower = path.lowercase()
            val base = lower.trimEnd('/').substringAfterLast('/')
            val dotIdx = base.lastIndexOf('.')
            val ext = if (dotIdx in 1 until base.lastIndex) base.substring(dotIdx + 1) else ""
            val category = ResolvedEmbedResource.fileCategory(path)
            return when {
                category == EmbedFileCategory.PDF -> ArtifactKind.PDF_DOCUMENT to null
                lower.endsWith(".ipynb") -> ArtifactKind.JUPYTER_NOTEBOOK to null
                category == EmbedFileCategory.IMAGE -> ArtifactKind.IMAGE_ASSET to null
                category == EmbedFileCategory.VIDEO -> ArtifactKind.VIDEO_ASSET to null
                category == EmbedFileCategory.HTML -> ArtifactKind.GENERATIVE_UI_HTML to null
                lower.endsWith(".url.json") -> ArtifactKind.URL_BOOKMARK to null
                lower.contains("walkthrough") && (ext.isEmpty() || ext == "md" || ext == "markdown" || ext == "txt") ->
                    ArtifactKind.WALKTHROUGH to null
                lower.contains("task") && (ext.isEmpty() || ext == "md" || ext == "markdown" || ext == "txt") ->
                    ArtifactKind.TASK_LIST to null
                ext == "md" || ext == "markdown" || ext == "txt" ->
                    ArtifactKind.IMPLEMENTATION_PLAN to null
                ext.isEmpty() && lower.contains("plan") ->
                    ArtifactKind.IMPLEMENTATION_PLAN to null
                else -> ArtifactKind.UNKNOWN to ext.uppercase().takeIf { it.isNotEmpty() }
            }
        }

        /**
         * Synthesizes user-visible artifacts from trajectory steps (`codeAction` with `isArtifactFile`)
         * so Cloud Direct and hosts without `GetArtifactSnapshots` still surface real conversation artifacts.
         */
        public fun synthesizeFromSteps(steps: List<CascadeStep>): List<ArtifactSnapshot> {
            val orderedKeys = mutableListOf<String>()
            val byKey = LinkedHashMap<String, ArtifactSnapshot>()
            for (step in steps) {
                val ca = step.codeAction ?: continue
                if (!ca.isArtifactFile || !ca.hasResolvedFilePath) continue
                val path = ca.targetFileUri.trim()
                if (path.isEmpty() || isInternalOrUploadedPath(path)) continue
                val key = ResolvedEmbedResource.normalizePath(path).lowercase()
                if (key.isEmpty()) continue
                val (kind, rawKindName) = inferKindFromPath(path)
                val base = ResolvedEmbedResource.normalizePath(path).trimEnd('/').substringAfterLast('/')
                val title = base.ifBlank { path }
                val existing = byKey[key]
                val nextContent = ca.fileContent?.takeIf { it.isNotBlank() } ?: existing?.content.orEmpty()
                val nextSummary = ca.description.takeIf { it.isNotBlank() } ?: existing?.summary.orEmpty()
                if (existing == null) {
                    orderedKeys.add(key)
                }
                byKey[key] = ArtifactSnapshot(
                    artifactPath = path,
                    title = title,
                    summary = nextSummary,
                    kind = kind,
                    content = nextContent,
                    requestFeedback = existing?.requestFeedback ?: false,
                    userFacing = true,
                    version = (existing?.version ?: 0) + 1,
                    rawKindName = rawKindName,
                )
            }
            return orderedKeys.mapNotNull { byKey[it] }
        }

        /**
         * Merges remote `GetArtifactSnapshots` results with step-synthesized artifacts,
         * excluding internal/uploaded files and preserving non-empty content.
         */
        public fun mergeUserVisible(
            remote: List<ArtifactSnapshot>,
            steps: List<CascadeStep>,
        ): List<ArtifactSnapshot> {
            val orderedKeys = mutableListOf<String>()
            val byKey = LinkedHashMap<String, ArtifactSnapshot>()
            fun upsert(item: ArtifactSnapshot) {
                if (!item.isUserVisibleArtifact) return
                val key = ResolvedEmbedResource.normalizePath(item.artifactPath).lowercase()
                if (key.isEmpty()) return
                val existing = byKey[key]
                if (existing == null) {
                    orderedKeys.add(key)
                    byKey[key] = item
                } else {
                    byKey[key] = existing.copy(
                        title = item.title.ifBlank { existing.title },
                        summary = item.summary.ifBlank { existing.summary },
                        content = item.content.ifBlank { existing.content },
                        requestFeedback = existing.requestFeedback || item.requestFeedback,
                        version = maxOf(existing.version, item.version),
                    )
                }
            }
            for (snap in remote) upsert(snap)
            for (snap in synthesizeFromSteps(steps)) upsert(snap)
            return orderedKeys.mapNotNull { byKey[it] }
        }
    }
}

@Serializable(with = EmbedResourceSourceSerializer::class)
public enum class EmbedResourceSource {
    TRAJECTORY_STEP,
    ARTIFACT_SNAPSHOT,
    REMOTE_HOST,
    DIRECT_NETWORK,
    INLINE_DATA_URI,
}

public object EmbedResourceSourceSerializer : ResilientEnumSerializer<EmbedResourceSource>(
    serialName = "dev.antigravity.shared.model.EmbedResourceSource",
    entriesProvider = { EmbedResourceSource.entries },
    fallbackProvider = { EmbedResourceSource.REMOTE_HOST },
)

/**
 * Preview category of a host file. [ResolvedEmbedResource.fileCategory] resolves it from one extension
 * table that also drives MIME inference, fetch size limits and embed kinds, so they cannot drift apart
 * (1:1 parity with Swift `EmbedFileCategory`).
 */
public enum class EmbedFileCategory {
    HTML,
    SVG,
    IMAGE,
    VIDEO,
    AUDIO,
    PDF,
    MARKDOWN,
    MERMAID,
    TEXT,
    DOCUMENT,
}

private val EMBED_FILE_TYPES: Map<String, Pair<String, EmbedFileCategory>> = buildMap {
    fun add(mimeType: String, category: EmbedFileCategory, vararg extensions: String) {
        for (ext in extensions) put(ext, mimeType to category)
    }
    add("text/html", EmbedFileCategory.HTML, "html", "htm")
    add("image/svg+xml", EmbedFileCategory.SVG, "svg")
    add("image/png", EmbedFileCategory.IMAGE, "png")
    add("image/jpeg", EmbedFileCategory.IMAGE, "jpg", "jpeg")
    add("image/webp", EmbedFileCategory.IMAGE, "webp")
    add("image/gif", EmbedFileCategory.IMAGE, "gif")
    add("image/heic", EmbedFileCategory.IMAGE, "heic")
    add("image/bmp", EmbedFileCategory.IMAGE, "bmp")
    add("image/x-icon", EmbedFileCategory.IMAGE, "ico")
    add("video/mp4", EmbedFileCategory.VIDEO, "mp4", "m4v")
    add("video/quicktime", EmbedFileCategory.VIDEO, "mov")
    add("video/webm", EmbedFileCategory.VIDEO, "webm")
    add("audio/mpeg", EmbedFileCategory.AUDIO, "mp3")
    add("audio/wav", EmbedFileCategory.AUDIO, "wav")
    add("audio/mp4", EmbedFileCategory.AUDIO, "m4a")
    add("audio/aac", EmbedFileCategory.AUDIO, "aac")
    add("audio/ogg", EmbedFileCategory.AUDIO, "ogg")
    add("application/pdf", EmbedFileCategory.PDF, "pdf")
    // Office / iWork documents: previewed natively (iOS QuickLook) or handed to another app (Android).
    // Keynote `.key` is deliberately absent: the extension is shared with private-key files.
    add("application/vnd.openxmlformats-officedocument.wordprocessingml.document", EmbedFileCategory.DOCUMENT, "docx")
    add("application/msword", EmbedFileCategory.DOCUMENT, "doc")
    add("application/rtf", EmbedFileCategory.DOCUMENT, "rtf")
    add("application/vnd.oasis.opendocument.text", EmbedFileCategory.DOCUMENT, "odt")
    add("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", EmbedFileCategory.DOCUMENT, "xlsx")
    add("application/vnd.ms-excel", EmbedFileCategory.DOCUMENT, "xls")
    add("application/vnd.oasis.opendocument.spreadsheet", EmbedFileCategory.DOCUMENT, "ods")
    add("application/vnd.openxmlformats-officedocument.presentationml.presentation", EmbedFileCategory.DOCUMENT, "pptx")
    add("application/vnd.ms-powerpoint", EmbedFileCategory.DOCUMENT, "ppt")
    add("application/vnd.oasis.opendocument.presentation", EmbedFileCategory.DOCUMENT, "odp")
    add("application/vnd.apple.pages", EmbedFileCategory.DOCUMENT, "pages")
    add("application/vnd.apple.numbers", EmbedFileCategory.DOCUMENT, "numbers")
    add("text/markdown", EmbedFileCategory.MARKDOWN, "md", "markdown")
    add("text/plain", EmbedFileCategory.MERMAID, "mmd", "mermaid")
    add("application/json", EmbedFileCategory.TEXT, "json")
    add("application/xml", EmbedFileCategory.TEXT, "xml")
    add("application/javascript", EmbedFileCategory.TEXT, "js", "mjs", "cjs")
    add("text/css", EmbedFileCategory.TEXT, "css")
    add("text/csv", EmbedFileCategory.TEXT, "csv")
    add("text/tab-separated-values", EmbedFileCategory.TEXT, "tsv")
    // Plain-text logs, configs and source code. Never add secret-bearing types (`env`, `pem`, `key`, `p12`).
    add(
        "text/plain",
        EmbedFileCategory.TEXT,
        "txt", "log", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "gradle", "kts",
        "kt", "java", "swift", "m", "mm", "h", "hpp", "c", "cc", "cpp", "cs", "go", "rs", "py", "rb",
        "php", "dart", "lua", "r", "scala", "ts", "tsx", "jsx", "vue", "svelte", "scss", "less",
        "sh", "bash", "zsh", "fish", "ps1", "sql", "graphql", "proto", "diff", "patch",
    )
}

@Serializable
public data class ResolvedEmbedResource(
    public val uri: String,
    public val normalizedPath: String = normalizePath(uri),
    public val mimeType: String,
    public val textContent: String? = null,
    public val binaryData: ByteArray? = null,
    public val source: EmbedResourceSource,
    public val isTruncated: Boolean = false,
    public val nextByteOffset: Long? = null,
) {
    public val hasMoreRemoteBytes: Boolean
        get() = isTruncated && (nextByteOffset ?: 0L) > 0L

    public val isHtml: Boolean
        get() = mimeType.lowercase().contains("html") ||
            normalizedPath.lowercase().endsWith(".html") ||
            normalizedPath.lowercase().endsWith(".htm")

    public val isSvg: Boolean
        get() = mimeType.lowercase().contains("svg") ||
            normalizedPath.lowercase().endsWith(".svg")

    private val pathCategory: EmbedFileCategory?
        get() = fileCategory(normalizedPath)

    public val isImage: Boolean
        get() = (mimeType.lowercase().startsWith("image/") && !isSvg) || pathCategory == EmbedFileCategory.IMAGE

    public val isVideo: Boolean
        get() = mimeType.lowercase().startsWith("video/") || pathCategory == EmbedFileCategory.VIDEO

    public val isAudio: Boolean
        get() = mimeType.lowercase().startsWith("audio/") || pathCategory == EmbedFileCategory.AUDIO

    public val isPdf: Boolean
        get() = mimeType.lowercase().contains("pdf") || pathCategory == EmbedFileCategory.PDF

    /** Office / iWork document (`.docx`, `.xlsx`, `.pptx`, `.pages`, ...). */
    public val isDocument: Boolean
        get() = pathCategory == EmbedFileCategory.DOCUMENT

    /** `.mmd` / `.mermaid` source, rendered through the existing Mermaid code-fence renderer. */
    public val isMermaid: Boolean
        get() = pathCategory == EmbedFileCategory.MERMAID

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ResolvedEmbedResource) return false
        return uri == other.uri &&
            normalizedPath == other.normalizedPath &&
            mimeType == other.mimeType &&
            textContent == other.textContent &&
            (binaryData?.contentEquals(other.binaryData) ?: (other.binaryData == null)) &&
            source == other.source &&
            isTruncated == other.isTruncated &&
            nextByteOffset == other.nextByteOffset
    }

    override fun hashCode(): Int {
        var result = uri.hashCode()
        result = 31 * result + normalizedPath.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + (textContent?.hashCode() ?: 0)
        result = 31 * result + (binaryData?.contentHashCode() ?: 0)
        result = 31 * result + source.hashCode()
        result = 31 * result + isTruncated.hashCode()
        result = 31 * result + (nextByteOffset?.hashCode() ?: 0)
        return result
    }

    public companion object {
        public fun normalizePath(raw: String): String {
            var s = raw.trim()
            if (s.lowercase().startsWith("file://")) {
                s = s.drop("file://".length)
            }
            s = percentDecodeUtf8(s)
            val hashIdx = s.indexOf('#')
            if (hashIdx >= 0) s = s.substring(0, hashIdx)
            val queryIdx = s.indexOf('?')
            if (queryIdx >= 0) s = s.substring(0, queryIdx)
            return s
        }

        /**
         * Short path for preview headers. A local file under [workspaceUri] shows its workspace-relative
         * path (`docs/specs/report.docx`), and any other local file shows `parent/file`, so absolute host
         * paths never appear. Web and sidecar URLs show their last segment. `data:` URIs show nothing.
         */
        public fun displayPath(rawPathOrUri: String, workspaceUri: String? = null): String {
            val trimmed = rawPathOrUri.trim()
            if (trimmed.startsWith("data:", ignoreCase = true)) return ""
            val path = slashPath(trimmed)
            val segments = path.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return ""
            if (!isLocalPathOrFileUri(trimmed)) return segments.last()
            val root = workspaceUri?.trim()
                ?.takeIf { it.isNotEmpty() && isLocalPathOrFileUri(it) }
                ?.let { slashPath(it) }
                .orEmpty()
            if (root.isNotEmpty()) {
                if (path == root) return segments.last()
                if (path.startsWith("$root/")) return path.removePrefix("$root/")
            }
            return segments.takeLast(2).joinToString("/")
        }

        private fun isLocalPathOrFileUri(raw: String): Boolean =
            raw.startsWith("file://", ignoreCase = true) || !raw.contains("://")

        private fun slashPath(raw: String): String = normalizePath(raw).replace('\\', '/').trimEnd('/')

        public fun toFileUriIfLocalPath(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return trimmed
            if (trimmed.contains("://")) {
                return trimmed.substringBefore('#').substringBefore('?')
            }
            val cleaned = trimmed.substringBefore('#').substringBefore('?')
            return if (cleaned.startsWith("/")) "file://$cleaned" else "file:///$cleaned"
        }

        /** Preview category by file extension; `null` for unknown types and `data:` URIs. */
        public fun fileCategory(rawPathOrUri: String): EmbedFileCategory? = fileType(rawPathOrUri)?.second

        private fun fileType(rawPathOrUri: String): Pair<String, EmbedFileCategory>? {
            val trimmed = rawPathOrUri.trim()
            if (trimmed.startsWith("data:", ignoreCase = true)) return null
            val fileName = normalizePath(trimmed).trimEnd('/').substringAfterLast('/')
            val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
            return if (ext.isEmpty()) null else EMBED_FILE_TYPES[ext]
        }

        public fun inferredMimeType(rawPathOrUri: String): String = fileType(rawPathOrUri)?.first ?: "text/plain"

        /** Per-request chunk ceiling for text/code previews (2 MB); larger files load incrementally by byte offset. */
        public const val TEXT_PREVIEW_CHUNK_BYTES: Int = 2 * 1024 * 1024

        /** Fetch ceiling: 16 MB for media, PDFs and documents, 2 MB per chunk for text/code. */
        public fun maxPreviewBytes(rawPathOrUri: String): Int = when (fileCategory(rawPathOrUri)) {
            EmbedFileCategory.SVG,
            EmbedFileCategory.IMAGE,
            EmbedFileCategory.VIDEO,
            EmbedFileCategory.AUDIO,
            EmbedFileCategory.PDF,
            EmbedFileCategory.DOCUMENT,
            -> 16 * 1024 * 1024
            else -> TEXT_PREVIEW_CHUNK_BYTES
        }

        /**
         * Returns the number of incomplete trailing UTF-8 bytes (0..3) at the end of a truncated
         * byte chunk so callers can slice on a clean character boundary and resume `ReadFile(offset)`
         * at the exact start of the split character.
         */
        public fun trimIncompleteTrailingUtf8Count(bytes: ByteArray): Int {
            if (bytes.isEmpty()) return 0
            val maxLookback = minOf(3, bytes.size)
            var trailingContinuations = 0
            var idx = bytes.size - 1
            while (idx >= bytes.size - maxLookback) {
                val b = bytes[idx].toInt() and 0xFF
                if ((b and 0xC0) == 0x80) {
                    trailingContinuations += 1
                    idx -= 1
                } else {
                    val expectedLen = when {
                        (b and 0x80) == 0 -> 1
                        (b and 0xE0) == 0xC0 -> 2
                        (b and 0xF0) == 0xE0 -> 3
                        (b and 0xF8) == 0xF0 -> 4
                        else -> 1
                    }
                    val actualLen = trailingContinuations + 1
                    return if (actualLen < expectedLen) actualLen else 0
                }
            }
            return 0
        }

        public fun isEmbeddableTextArtifactPath(rawPathOrUri: String): Boolean {
            val lower = normalizePath(rawPathOrUri).lowercase()
            return lower.endsWith(".html") ||
                lower.endsWith(".htm") ||
                lower.endsWith(".svg") ||
                lower.endsWith(".md") ||
                lower.endsWith(".markdown") ||
                lower.endsWith(".mmd") ||
                lower.endsWith(".mermaid") ||
                lower.endsWith(".json")
        }

        public fun isPreviewableArtifactPath(rawPathOrUri: String): Boolean = fileCategory(rawPathOrUri) != null

        /**
         * Strict UTF-8 decode for text previews. Returns `null` for binary payloads (invalid UTF-8 or NUL bytes),
         * so files like `.docx` or `.zip` are never rendered as garbled text (parity with Swift `decodePreviewText`).
         */
        public fun decodePreviewTextOrNull(bytes: ByteArray): String? {
            if (0.toByte() in bytes) return null
            return try {
                bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                null
            }
        }

        public fun decodeDataUri(rawUri: String): ResolvedEmbedResource? {
            val trimmed = rawUri.trim()
            if (!trimmed.lowercase().startsWith("data:")) return null
            val commaIdx = trimmed.indexOf(',')
            if (commaIdx < 0) return null
            val header = trimmed.substring(5, commaIdx)
            val payload = trimmed.substring(commaIdx + 1)
            val parts = header.split(';')
            val mime = parts.firstOrNull()?.takeIf { it.isNotEmpty() } ?: "text/plain"
            val isBase64 = parts.any { it.equals("base64", ignoreCase = true) }

            return if (isBase64) {
                val bytes = decodeBase64FlexibleBytes(payload) ?: return null
                val text = if (mime.lowercase().startsWith("text/") || mime.lowercase().contains("svg")) {
                    decodePreviewTextOrNull(bytes)
                } else {
                    null
                }
                ResolvedEmbedResource(
                    uri = trimmed,
                    normalizedPath = trimmed,
                    mimeType = mime,
                    textContent = text,
                    binaryData = bytes,
                    source = EmbedResourceSource.INLINE_DATA_URI,
                )
            } else {
                val decodedText = percentDecodeUtf8(payload)
                ResolvedEmbedResource(
                    uri = trimmed,
                    normalizedPath = trimmed,
                    mimeType = mime,
                    textContent = decodedText,
                    binaryData = decodedText.encodeToByteArray(),
                    source = EmbedResourceSource.INLINE_DATA_URI,
                )
            }
        }
    }
}

@Serializable
public data class PlanProposedFileChange(
    public val id: String,
    public val changeKind: String,
    public val filePath: String,
    public val summaryText: String,
    public val highlightedSpan: String? = null,
    public val isSelectedForCallout: Boolean = false,
)

@Serializable
public data class PlanInlineComment(
    public val id: String,
    public val authorInitials: String = "WL",
    public val authorName: String = "You",
    public val statusLabel: String = "Pending",
    public val targetFilePath: String,
    public val quotedSpan: String,
    public val body: String,
)

@Serializable
public data class IntSpan(
    public val start: Int,
    public val endExclusive: Int,
)

@Serializable
public data class DiffLine(
    public val id: Int,
    public val kind: Kind,
    public val oldLineNumber: Int? = null,
    public val newLineNumber: Int? = null,
    public val text: String,
    public val wordHighlightRange: String? = null,
    public val emphasizedRanges: List<IntSpan> = emptyList(),
) {
    @Serializable(with = DiffLineKindSerializer::class)
    public enum class Kind {
        CONTEXT,
        ADDITION,
        DELETION,
        HUNK_HEADER,
    }

    public object DiffLineKindSerializer : ResilientEnumSerializer<Kind>(
        serialName = "dev.antigravity.shared.model.DiffLine.Kind",
        entriesProvider = { Kind.entries },
        fallbackProvider = { Kind.CONTEXT },
    )

    public val displayLineNumber: Int?
        get() = newLineNumber ?: oldLineNumber
}

@Serializable
public data class FilePatchDiff(
    public val turnNumber: Int = 3,
    public val filePath: String,
    public val additions: Int,
    public val deletions: Int,
    public val hunkHeader: String = "@@ -18,9 +18,27 @@ Allow",
    public val isReviewed: Boolean = false,
    public val statusLetter: GitFileStatusLetter = GitFileStatusLetter.MODIFIED,
    public val isStaged: Boolean = false,
    public val compareScope: DiffCompareMode = DiffCompareMode.TURN,
    public val lines: List<DiffLine>,
) {
    public val id: String get() = "$turnNumber:$filePath"

    public companion object {
        public fun parseUnifiedDiffText(unifiedDiff: String): List<DiffLine> {
            if (unifiedDiff.isBlank()) return emptyList()
            return parseUnifiedDiffLines(unifiedDiff.replace("\r\n", "\n").split('\n'))
        }

        public fun parseUnifiedDiffLines(rawLines: List<String>, startLineHint: Int? = null): List<DiffLine> {
            if (rawLines.isEmpty()) return emptyList()
            val result = ArrayList<DiffLine>(rawLines.size)
            var oldNum = (startLineHint ?: 1).coerceAtLeast(1)
            var newNum = (startLineHint ?: 1).coerceAtLeast(1)
            rawLines.forEachIndexed { idx, rawLine ->
                when {
                    rawLine.startsWith("@@") -> {
                        parseHunkStartLines(rawLine)?.let { (o, n) ->
                            oldNum = o
                            newNum = n
                        }
                        result.add(DiffLine(id = idx, kind = DiffLine.Kind.HUNK_HEADER, text = rawLine))
                    }
                    rawLine.startsWith("---") || rawLine.startsWith("+++") -> Unit
                    rawLine.startsWith("+") -> {
                        result.add(
                            DiffLine(
                                id = idx,
                                kind = DiffLine.Kind.ADDITION,
                                oldLineNumber = null,
                                newLineNumber = newNum++,
                                text = rawLine.drop(1),
                            ),
                        )
                    }
                    rawLine.startsWith("-") -> {
                        result.add(
                            DiffLine(
                                id = idx,
                                kind = DiffLine.Kind.DELETION,
                                oldLineNumber = oldNum++,
                                newLineNumber = null,
                                text = rawLine.drop(1),
                            ),
                        )
                    }
                    else -> {
                        val content = if (rawLine.startsWith(" ")) rawLine.drop(1) else rawLine
                        result.add(
                            DiffLine(
                                id = idx,
                                kind = DiffLine.Kind.CONTEXT,
                                oldLineNumber = oldNum++,
                                newLineNumber = newNum++,
                                text = content,
                            ),
                        )
                    }
                }
            }
            return result
        }

        public data class BuiltContentDiff(
            public val lines: List<DiffLine>,
            public val additions: Int,
            public val deletions: Int,
            public val firstHunkHeader: String,
            public val statusLetter: GitFileStatusLetter,
        )

        /**
         * Builds unified diff [DiffLine] hunks (with `@@ -oldStart,oldCount +newStart,newCount @@`
         * headers) directly from full [original] and [modified] file contents returned by upstream
         * `GetTrajectoryFileDiffs` and `GetTurnDiff`.
         */
        public fun buildDiffLinesFromContents(
            original: String,
            modified: String,
            contextLines: Int = 3,
            maxEmittedLines: Int = 2000,
        ): BuiltContentDiff {
            val statusLetter = when {
                original.isEmpty() && modified.isNotEmpty() -> GitFileStatusLetter.ADDED
                original.isNotEmpty() && modified.isEmpty() -> GitFileStatusLetter.DELETED
                else -> GitFileStatusLetter.MODIFIED
            }

            fun splitLines(text: String): List<String> {
                if (text.isEmpty()) return emptyList()
                val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
                val stripped = if (normalized.endsWith("\n")) normalized.dropLast(1) else normalized
                return stripped.split("\n")
            }

            val oldLines = splitLines(original)
            val newLines = splitLines(modified)

            if (oldLines == newLines) {
                return BuiltContentDiff(
                    lines = emptyList(),
                    additions = 0,
                    deletions = 0,
                    firstHunkHeader = "",
                    statusLetter = statusLetter,
                )
            }

            var prefix = 0
            val minLen = minOf(oldLines.size, newLines.size)
            while (prefix < minLen && oldLines[prefix] == newLines[prefix]) {
                prefix++
            }
            var suffix = 0
            while (suffix < (minLen - prefix) &&
                oldLines[oldLines.size - 1 - suffix] == newLines[newLines.size - 1 - suffix]
            ) {
                suffix++
            }

            val midOldStart = prefix
            val midOldEnd = oldLines.size - suffix
            val midNewStart = prefix
            val midNewEnd = newLines.size - suffix

            // Op: 0 = context, -1 = deletion, +1 = addition
            data class RawOp(val kind: Int, val oldIdx: Int, val newIdx: Int, val text: String)

            val ops = ArrayList<RawOp>(oldLines.size + newLines.size)
            for (i in 0 until prefix) {
                ops.add(RawOp(0, i + 1, i + 1, oldLines[i]))
            }

            val midOldCount = midOldEnd - midOldStart
            val midNewCount = midNewEnd - midNewStart
            if (midOldCount > 0 && midNewCount > 0 && midOldCount.toLong() * midNewCount.toLong() <= 250_000L) {
                // Exact LCS table on the changed middle region
                val cols = midNewCount + 1
                val dp = IntArray((midOldCount + 1) * cols)
                for (i in midOldCount - 1 downTo 0) {
                    val rowOff = i * cols
                    val nextRowOff = (i + 1) * cols
                    val oLine = oldLines[midOldStart + i]
                    for (j in midNewCount - 1 downTo 0) {
                        dp[rowOff + j] = if (oLine == newLines[midNewStart + j]) {
                            dp[nextRowOff + j + 1] + 1
                        } else {
                            maxOf(dp[nextRowOff + j], dp[rowOff + j + 1])
                        }
                    }
                }
                var i = 0
                var j = 0
                while (i < midOldCount || j < midNewCount) {
                    when {
                        i < midOldCount && j < midNewCount && oldLines[midOldStart + i] == newLines[midNewStart + j] -> {
                            ops.add(RawOp(0, midOldStart + i + 1, midNewStart + j + 1, oldLines[midOldStart + i]))
                            i++
                            j++
                        }
                        j < midNewCount && (i == midOldCount || dp[i * cols + j + 1] >= dp[(i + 1) * cols + j]) -> {
                            ops.add(RawOp(1, -1, midNewStart + j + 1, newLines[midNewStart + j]))
                            j++
                        }
                        else -> {
                            ops.add(RawOp(-1, midOldStart + i + 1, -1, oldLines[midOldStart + i]))
                            i++
                        }
                    }
                }
            } else {
                // Bounded fallback for very large rewrites
                for (i in midOldStart until midOldEnd) {
                    ops.add(RawOp(-1, i + 1, -1, oldLines[i]))
                }
                for (j in midNewStart until midNewEnd) {
                    ops.add(RawOp(1, -1, j + 1, newLines[j]))
                }
            }

            for (k in 0 until suffix) {
                val oIdx = midOldEnd + k
                val nIdx = midNewEnd + k
                ops.add(RawOp(0, oIdx + 1, nIdx + 1, oldLines[oIdx]))
            }

            var totalAdditions = 0
            var totalDeletions = 0
            val changeIndices = ArrayList<Int>()
            for (idx in ops.indices) {
                when (ops[idx].kind) {
                    1 -> {
                        totalAdditions++
                        changeIndices.add(idx)
                    }
                    -1 -> {
                        totalDeletions++
                        changeIndices.add(idx)
                    }
                }
            }

            if (changeIndices.isEmpty()) {
                return BuiltContentDiff(
                    lines = emptyList(),
                    additions = 0,
                    deletions = 0,
                    firstHunkHeader = "",
                    statusLetter = statusLetter,
                )
            }

            // Group changes into hunks with surrounding context
            val safeContext = contextLines.coerceAtLeast(0)
            val ranges = ArrayList<IntRange>()
            var hunkStart = (changeIndices.first() - safeContext).coerceAtLeast(0)
            var hunkEnd = (changeIndices.first() + safeContext).coerceAtMost(ops.lastIndex)
            for (cIdx in 1 until changeIndices.size) {
                val nextStart = (changeIndices[cIdx] - safeContext).coerceAtLeast(0)
                val nextEnd = (changeIndices[cIdx] + safeContext).coerceAtMost(ops.lastIndex)
                if (nextStart <= hunkEnd + 1) {
                    hunkEnd = maxOf(hunkEnd, nextEnd)
                } else {
                    ranges.add(hunkStart..hunkEnd)
                    hunkStart = nextStart
                    hunkEnd = nextEnd
                }
            }
            ranges.add(hunkStart..hunkEnd)

            val emitted = ArrayList<DiffLine>()
            var nextLineId = 0
            var firstHeader = ""
            val cap = maxEmittedLines.coerceAtLeast(1)

            for (range in ranges) {
                if (emitted.size >= cap) break
                val slice = ops.subList(range.first, range.last + 1)
                val oldCount = slice.count { it.kind <= 0 }
                val newCount = slice.count { it.kind >= 0 }
                val firstOldNum = slice.firstOrNull { it.kind <= 0 }?.oldIdx
                    ?: run {
                        var lastOld = 0
                        for (k in range.first - 1 downTo 0) {
                            if (ops[k].kind <= 0) {
                                lastOld = ops[k].oldIdx
                                break
                            }
                        }
                        if (oldCount == 0) lastOld else lastOld + 1
                    }
                val firstNewNum = slice.firstOrNull { it.kind >= 0 }?.newIdx
                    ?: run {
                        var lastNew = 0
                        for (k in range.first - 1 downTo 0) {
                            if (ops[k].kind >= 0) {
                                lastNew = ops[k].newIdx
                                break
                            }
                        }
                        if (newCount == 0) lastNew else lastNew + 1
                    }
                val header = "@@ -$firstOldNum,$oldCount +$firstNewNum,$newCount @@"
                if (firstHeader.isEmpty()) firstHeader = header
                emitted.add(DiffLine(id = nextLineId++, kind = DiffLine.Kind.HUNK_HEADER, text = header))
                for (op in slice) {
                    if (emitted.size >= cap) break
                    when (op.kind) {
                        1 -> emitted.add(
                            DiffLine(
                                id = nextLineId++,
                                kind = DiffLine.Kind.ADDITION,
                                oldLineNumber = null,
                                newLineNumber = op.newIdx,
                                text = op.text,
                            ),
                        )
                        -1 -> emitted.add(
                            DiffLine(
                                id = nextLineId++,
                                kind = DiffLine.Kind.DELETION,
                                oldLineNumber = op.oldIdx,
                                newLineNumber = null,
                                text = op.text,
                            ),
                        )
                        else -> emitted.add(
                            DiffLine(
                                id = nextLineId++,
                                kind = DiffLine.Kind.CONTEXT,
                                oldLineNumber = op.oldIdx,
                                newLineNumber = op.newIdx,
                                text = op.text,
                            ),
                        )
                    }
                }
            }

            return BuiltContentDiff(
                lines = emitted,
                additions = totalAdditions,
                deletions = totalDeletions,
                firstHunkHeader = firstHeader,
                statusLetter = statusLetter,
            )
        }

        public fun cleanDisplayFilePath(rawUri: String): String {
            var cleaned = rawUri.trim()
            if (cleaned.startsWith("file://")) {
                cleaned = cleaned.removePrefix("file://")
            }
            cleaned = percentDecodeUtf8(cleaned)
            val normalized = cleaned.trimEnd('/')
            if (normalized.isEmpty()) return rawUri.trim()
            if (normalized.startsWith("/")) {
                val segments = normalized.split('/').filter { it.isNotEmpty() }
                // Trim common local workspace root prefixes like `/Users/<name>/.../repo/...` when long
                if (segments.size >= 4 && (segments[0] == "Users" || segments[0] == "home")) {
                    val repoIdx = segments.indexOfFirst {
                        it == "workspace" || it == "code" || it == "repos" || it == "projects" || it == "src"
                    }
                    if (repoIdx >= 1 && repoIdx + 2 < segments.size) {
                        return segments.drop(repoIdx + 2).joinToString("/")
                    }
                    return segments.takeLast(3).joinToString("/")
                }
            }
            return normalized
        }

        public fun matchesFilePath(candidate: String, target: String): Boolean {
            val normA = normalizeComparisonPath(candidate)
            val normB = normalizeComparisonPath(target)
            if (normA.isEmpty() || normB.isEmpty()) return false
            if (normA == normB) return true
            if (normA.endsWith("/$normB") || normB.endsWith("/$normA")) return true
            val baseA = normA.substringAfterLast('/')
            val baseB = normB.substringAfterLast('/')
            return baseA.isNotEmpty() && baseA == baseB && (!normA.contains('/') || !normB.contains('/'))
        }

        public fun synthesizeFromSteps(steps: List<CascadeStep>): List<FilePatchDiff> {
            data class Acc(
                val displayPath: String,
                var turnNumber: Int,
                var additions: Int,
                var deletions: Int,
                var hunkHeader: String,
                var statusLetter: GitFileStatusLetter,
                val lines: MutableList<DiffLine>,
            )

            val byKey = LinkedHashMap<String, Acc>()
            var currentTurn = 0

            for (step in steps) {
                if (step.type == CortexStepType.USER_INPUT) {
                    currentTurn += 1
                    continue
                }
                val ca = step.codeAction ?: continue
                if (ca.isArtifactFile || !ca.hasResolvedFilePath) continue

                val turn = currentTurn.coerceAtLeast(1)
                val displayPath = cleanDisplayFilePath(ca.targetFileUri)
                val key = normalizeComparisonPath(displayPath)

                val parsedLines = when {
                    ca.diffPreviewLines.isNotEmpty() -> parseUnifiedDiffLines(
                        rawLines = ca.diffPreviewLines,
                        startLineHint = ca.startLine,
                    )
                    !ca.fileContent.isNullOrEmpty() -> {
                        val contentLines = ca.fileContent.replace("\r\n", "\n").split('\n').take(800)
                        contentLines.mapIndexed { idx, lineText ->
                            DiffLine(
                                id = idx,
                                kind = DiffLine.Kind.ADDITION,
                                oldLineNumber = null,
                                newLineNumber = idx + 1,
                                text = lineText,
                            )
                        }
                    }
                    else -> emptyList()
                }

                val inferredAdds = if (ca.additions > 0) {
                    ca.additions
                } else {
                    parsedLines.count { it.kind == DiffLine.Kind.ADDITION }
                }
                val inferredDels = if (ca.deletions > 0) {
                    ca.deletions
                } else {
                    parsedLines.count { it.kind == DiffLine.Kind.DELETION }
                }
                val firstHunk = parsedLines.firstOrNull { it.kind == DiffLine.Kind.HUNK_HEADER }?.text.orEmpty()
                val isNewFile = inferredDels == 0 && (
                    ca.description.contains("creat", ignoreCase = true) ||
                        (!ca.fileContent.isNullOrEmpty() && ca.diffPreviewLines.isEmpty())
                    )

                val existing = byKey[key]
                if (existing == null) {
                    byKey[key] = Acc(
                        displayPath = displayPath,
                        turnNumber = turn,
                        additions = inferredAdds,
                        deletions = inferredDels,
                        hunkHeader = firstHunk,
                        statusLetter = if (isNewFile) GitFileStatusLetter.ADDED else GitFileStatusLetter.MODIFIED,
                        lines = parsedLines.toMutableList(),
                    )
                } else {
                    existing.turnNumber = turn
                    existing.additions += inferredAdds
                    existing.deletions += inferredDels
                    if (existing.hunkHeader.isEmpty() && firstHunk.isNotEmpty()) {
                        existing.hunkHeader = firstHunk
                    }
                    if (parsedLines.isNotEmpty()) {
                        val baseId = existing.lines.size
                        parsedLines.forEachIndexed { idx, line ->
                            existing.lines.add(line.copy(id = baseId + idx))
                        }
                    }
                }
            }

            return byKey.values.map { acc ->
                FilePatchDiff(
                    turnNumber = acc.turnNumber,
                    filePath = acc.displayPath,
                    additions = acc.additions,
                    deletions = acc.deletions,
                    hunkHeader = acc.hunkHeader,
                    isReviewed = false,
                    statusLetter = acc.statusLetter,
                    isStaged = false,
                    compareScope = DiffCompareMode.TURN,
                    lines = acc.lines,
                )
            }
        }

        /**
         * Unchanged lines hidden before the hunk `header` ("N unchanged lines"), derived only from the
         * `@@ -a,b +c,d @@` ranges. `previousHeader` is the hunk right above it in the same file (`null`
         * for the first hunk). Returns `null` when a header cannot be parsed or the hunks are out of
         * order, so callers fall back to the raw header text.
         */
        public fun hiddenLineCountBeforeHunk(header: String, previousHeader: String?): Int? {
            val current = parseHunkRange(header) ?: return null
            val gap = if (previousHeader == null) {
                current.newFirstLine - 1
            } else {
                val previous = parseHunkRange(previousHeader) ?: return null
                current.newFirstLine - (previous.newFirstLine + previous.newCount)
            }
            return gap.takeIf { it >= 0 }
        }

        /** [hiddenLineCountBeforeHunk] for every hunk header in `lines`, keyed by [DiffLine.id]. */
        public fun hiddenLineCountsByHunkLineId(lines: List<DiffLine>): Map<Int, Int> {
            val result = LinkedHashMap<Int, Int>()
            var previousHeader: String? = null
            for (line in lines) {
                if (line.kind != DiffLine.Kind.HUNK_HEADER) continue
                hiddenLineCountBeforeHunk(line.text, previousHeader)?.let { result[line.id] = it }
                previousHeader = line.text
            }
            return result
        }

        private class HunkRange(val newFirstLine: Int, val newCount: Int)

        /** Parses the new-file side of `@@ -a[,b] +c[,d] @@`; a zero-length side sits after line `c`. */
        private fun parseHunkRange(header: String): HunkRange? {
            val match = HUNK_RANGE_REGEX.find(header) ?: return null
            val newStart = match.groupValues[3].toIntOrNull() ?: return null
            val newCount = match.groupValues[4].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 1
            val firstLine = if (newCount == 0) newStart + 1 else newStart
            return HunkRange(newFirstLine = firstLine, newCount = newCount)
        }

        private val HUNK_RANGE_REGEX = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@""")

        private fun normalizeComparisonPath(raw: String): String =
            cleanDisplayFilePath(raw).trim().trimStart('/').lowercase()

        private fun parseHunkStartLines(header: String): Pair<Int, Int>? {
            val minusIdx = header.indexOf('-')
            if (minusIdx < 0) return null
            val oldStart = readLeadingInt(header, minusIdx + 1) ?: return null
            val plusIdx = header.indexOf('+', startIndex = minusIdx + 1)
            if (plusIdx < 0) return oldStart to oldStart
            val newStart = readLeadingInt(header, plusIdx + 1) ?: oldStart
            return oldStart.coerceAtLeast(1) to newStart.coerceAtLeast(1)
        }

        private fun readLeadingInt(s: String, startIndex: Int): Int? {
            var i = startIndex
            var value = 0
            var found = false
            while (i < s.length && s[i] in '0'..'9') {
                value = value * 10 + (s[i] - '0')
                found = true
                i += 1
            }
            return if (found) value else null
        }
    }
}

@Serializable
public data class DiffLineComment(
    public val id: String,
    public val filePath: String,
    public val lineNumber: Int,
    public val body: String,
    public val sentToAgent: Boolean = false,
    public val author: String = "You",
    public val createdAtEpochMs: Long = 0L,
)

internal fun percentDecodeUtf8(input: String): String {
    if (!input.contains('%')) return input
    val out = ArrayList<Byte>(input.length)
    var i = 0
    while (i < input.length) {
        val ch = input[i]
        if (ch == '%' && i + 2 < input.length) {
            val hi = input[i + 1].digitToIntOrNull(16)
            val lo = input[i + 2].digitToIntOrNull(16)
            if (hi != null && lo != null) {
                out.add(((hi shl 4) or lo).toByte())
                i += 3
                continue
            }
        }
        for (b in ch.toString().encodeToByteArray()) {
            out.add(b)
        }
        i += 1
    }
    return out.toByteArray().decodeToString()
}

internal fun decodeBase64FlexibleBytes(raw: String): ByteArray? {
    val cleaned = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '-' -> append('+')
                '_' -> append('/')
                '\r', '\n', ' ', '\t' -> Unit
                else -> append(ch)
            }
        }
    }
    if (cleaned.isEmpty()) return ByteArray(0)
    if (cleaned.length % 4 == 1) return null
    val padded = when (cleaned.length % 4) {
        0 -> cleaned
        2 -> "$cleaned=="
        3 -> "$cleaned="
        else -> return null
    }
    val out = ByteArray((padded.length / 4) * 3)
    var outIdx = 0
    var i = 0
    while (i < padded.length) {
        val c0 = base64CharValue(padded[i]) ?: return null
        val c1 = base64CharValue(padded[i + 1]) ?: return null
        val p2 = padded[i + 2]
        val p3 = padded[i + 3]
        val c2 = if (p2 == '=') -1 else (base64CharValue(p2) ?: return null)
        val c3 = if (p3 == '=') -1 else (base64CharValue(p3) ?: return null)

        out[outIdx++] = ((c0 shl 2) or (c1 shr 4)).toByte()
        if (c2 >= 0) {
            out[outIdx++] = (((c1 and 0x0F) shl 4) or (c2 shr 2)).toByte()
            if (c3 >= 0) {
                out[outIdx++] = (((c2 and 0x03) shl 6) or c3).toByte()
            }
        }
        i += 4
    }
    return out.copyOf(outIdx)
}

private fun base64CharValue(ch: Char): Int? = when (ch) {
    in 'A'..'Z' -> ch - 'A'
    in 'a'..'z' -> ch - 'a' + 26
    in '0'..'9' -> ch - '0' + 52
    '+' -> 62
    '/' -> 63
    else -> null
}
