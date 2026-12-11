package dev.antigravity.shared.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Maps to `exa.cortex_pb.CortexStepStatus` (binary field 4 on `gemini_coder.Step`).
 */
@Serializable(with = CortexStepStatusSerializer::class)
public enum class CortexStepStatus(public val rawValue: Int) {
    UNSPECIFIED(0),
    PENDING(1),
    IN_PROGRESS(2),
    DONE(3),
    ERROR(4),
    CANCELLED(5),
    BLOCKED(7),
    WAITING(9);

    public val jsonName: String
        get() = when (this) {
            UNSPECIFIED -> "CORTEX_STEP_STATUS_UNSPECIFIED"
            PENDING -> "CORTEX_STEP_STATUS_PENDING"
            IN_PROGRESS -> "CORTEX_STEP_STATUS_IN_PROGRESS"
            DONE -> "CORTEX_STEP_STATUS_DONE"
            ERROR -> "CORTEX_STEP_STATUS_ERROR"
            CANCELLED -> "CORTEX_STEP_STATUS_CANCELLED"
            BLOCKED -> "CORTEX_STEP_STATUS_BLOCKED"
            WAITING -> "CORTEX_STEP_STATUS_WAITING"
        }

    public val displayBadgeText: String
        get() = when (this) {
            UNSPECIFIED -> "IDLE"
            PENDING -> "QUEUED"
            IN_PROGRESS -> "RUNNING"
            DONE -> "DONE"
            ERROR -> "ERROR"
            CANCELLED -> "STOPPED"
            BLOCKED -> "BLOCKED"
            WAITING -> "WAITING"
        }

    public companion object {
        public fun fromRaw(raw: Int): CortexStepStatus =
            entries.firstOrNull { it.rawValue == raw } ?: UNSPECIFIED

        public fun fromJsonName(jsonName: String): CortexStepStatus {
            entries.firstOrNull { it.jsonName == jsonName }?.let { return it }
            val upper = jsonName.trim().uppercase()
            return when {
                upper.contains("WAITING") || upper.contains("NEEDS_USER") ||
                    upper.contains("APPROVAL") || upper.contains("PAUSED") -> WAITING
                upper.contains("BLOCKED") -> BLOCKED
                upper.contains("RUNNING") || upper.contains("IN_PROGRESS") ||
                    upper.contains("GENERAT") || upper.contains("THINK") ||
                    upper.contains("PROCESS") || upper.contains("WORK") ||
                    upper.contains("ACTIVE") || upper.contains("BUSY") ||
                    upper.contains("STREAMING") || upper.contains("EXECUTING") -> IN_PROGRESS
                upper.contains("PENDING") || upper.contains("QUEUED") -> PENDING
                upper.contains("ERROR") || upper.contains("FAIL") -> ERROR
                upper.contains("CANCEL") || upper.contains("ABORT") ||
                    upper.contains("STOP") || upper.contains("INTERRUPT") -> CANCELLED
                upper.contains("DONE") || upper.contains("COMPLETE") ||
                    upper.contains("FINISH") -> DONE
                else -> UNSPECIFIED
            }
        }

        /**
         * Maps upstream numeric `CascadeRunStatus` enum values:
         * `0 = UNSPECIFIED`, `1 = IDLE`, `2 = RUNNING`, `3 = WAITING_FOR_USER`, `4 = CANCELLED`.
         */
        public fun fromCascadeRunStatusCode(code: Int): CortexStepStatus = when (code) {
            2 -> IN_PROGRESS
            3 -> WAITING
            4 -> CANCELLED
            else -> UNSPECIFIED
        }
    }
}

public object CortexStepStatusSerializer : ResilientEnumSerializer<CortexStepStatus>(
    serialName = "dev.antigravity.shared.model.CortexStepStatus",
    entriesProvider = { CortexStepStatus.entries },
    fallbackProvider = { CortexStepStatus.UNSPECIFIED },
    extraMatcher = { raw -> CortexStepStatus.fromJsonName(raw) },
)

/**
 * Maps to `exa.cortex_pb.CortexStepType` (binary field 1 on `gemini_coder.Step`).
 */
@Serializable(with = CortexStepTypeSerializer::class)
public enum class CortexStepType(public val rawValue: Int) {
    UNSPECIFIED(0),
    CODE_ACTION(5),
    VIEW_FILE(8),
    LIST_DIRECTORY(9),
    USER_INPUT(14),
    PLANNER_RESPONSE(15),
    GENERATE_IMAGE(17),
    RUN_COMMAND(21),
    CHECKPOINT(23),
    COMMAND_STATUS(28),
    READ_URL_CONTENT(31),
    VIEW_CONTENT_CHUNK(32),
    SEARCH(33),
    WORKSPACE_API(47),
    TASK_BOUNDARY(81),
    NOTIFY_USER(82),
    CODE_ACKNOWLEDGEMENT(83),
    BROWSER_SUBAGENT(85),
    EPHEMERAL_MESSAGE(90),
    CONVERSATION_HISTORY(98),
    KNOWLEDGE_ARTIFACTS(99),
    SEND_COMMAND_INPUT(100),
    SUBAGENT_INVOCATION(130),
    DYNAMIC_WORKFLOW(131),
    SWARM_BOARD(132),
    MCP_TOOL_CALL(133),
    BACKGROUND_TASK(134),
    SIDE_QUESTION(135),
    ERROR_MESSAGE(136),
    GENERIC(137);

    public val jsonName: String
        get() = "CORTEX_STEP_TYPE_$name"

    public val isGroupableEvidenceStep: Boolean
        get() = when (this) {
            CODE_ACTION, VIEW_FILE, LIST_DIRECTORY, SEARCH, VIEW_CONTENT_CHUNK, RUN_COMMAND, GENERIC -> true
            else -> false
        }

    public companion object {
        public fun fromRaw(raw: Int): CortexStepType =
            entries.firstOrNull { it.rawValue == raw } ?: UNSPECIFIED
    }
}

public object CortexStepTypeSerializer : ResilientEnumSerializer<CortexStepType>(
    serialName = "dev.antigravity.shared.model.CortexStepType",
    entriesProvider = { CortexStepType.entries },
    fallbackProvider = { CortexStepType.UNSPECIFIED },
    extraMatcher = { raw ->
        CortexStepType.entries.firstOrNull { it.jsonName.equals(raw, ignoreCase = true) }
    },
)

@Serializable(with = TaskChecklistStatusSerializer::class)
public enum class TaskChecklistStatus {
    DONE,
    IN_PROGRESS,
    WAITING,
    PENDING,
}

public object TaskChecklistStatusSerializer : ResilientEnumSerializer<TaskChecklistStatus>(
    serialName = "dev.antigravity.shared.model.TaskChecklistStatus",
    entriesProvider = { TaskChecklistStatus.entries },
    fallbackProvider = { TaskChecklistStatus.PENDING },
)

/**
 * Status of an individual checklist item emitted by Antigravity `update_steps`.
 */
@Serializable(with = StepPlanStatusSerializer::class)
public enum class StepPlanStatus(public val wireValue: String) {
    DONE("done"),
    IN_PROGRESS("in_progress"),
    PENDING("pending"),
    SKIPPED("skipped"),
    FAILED("failed");

    public companion object {
        public fun fromWireValue(raw: String?): StepPlanStatus =
            when (raw?.trim()?.lowercase()?.replace('-', '_')) {
                "done", "completed", "complete" -> DONE
                "in_progress", "inprogress", "running", "active" -> IN_PROGRESS
                "skipped", "skip", "cancelled", "canceled" -> SKIPPED
                "failed", "fail", "error" -> FAILED
                else -> PENDING
            }
    }
}

public object StepPlanStatusSerializer : ResilientEnumSerializer<StepPlanStatus>(
    serialName = "dev.antigravity.shared.model.StepPlanStatus",
    entriesProvider = { StepPlanStatus.entries },
    fallbackProvider = { StepPlanStatus.PENDING },
    extraMatcher = { raw -> StepPlanStatus.fromWireValue(raw) },
)

@Serializable
public data class StepPlanItem(
    public val title: String,
    public val status: StepPlanStatus = StepPlanStatus.PENDING,
)

@Serializable
public data class StepPlanPayload(
    public val steps: List<StepPlanItem> = emptyList(),
) {
    public val totalCount: Int get() = steps.size
    public val completedCount: Int get() = steps.count { it.status == StepPlanStatus.DONE }
    public val progressFraction: Double
        get() = if (totalCount <= 0) 0.0 else (completedCount.toDouble() / totalCount.toDouble()).coerceIn(0.0, 1.0)
}

/**
 * Thumbs up / thumbs down sentiment rating for an assistant response step,
 * matching Antigravity Browser's `FeedbackKind` (`"positive"` / `"negative"`).
 */
@Serializable(with = MessageFeedbackKindSerializer::class)
public enum class MessageFeedbackKind(public val wireValue: String) {
    POSITIVE("positive"),
    NEGATIVE("negative");

    public companion object {
        public fun fromWireValue(raw: String?): MessageFeedbackKind? =
            when (raw?.trim()?.lowercase()) {
                "positive", "up", "thumbs_up", "good" -> POSITIVE
                "negative", "down", "thumbs_down", "bad" -> NEGATIVE
                else -> null
            }
    }
}

public object MessageFeedbackKindSerializer : ResilientEnumSerializer<MessageFeedbackKind>(
    serialName = "dev.antigravity.shared.model.MessageFeedbackKind",
    entriesProvider = { MessageFeedbackKind.entries },
    fallbackProvider = { MessageFeedbackKind.POSITIVE },
    extraMatcher = { raw -> MessageFeedbackKind.fromWireValue(raw) },
)

@Serializable
public data class TaskChecklistItem(
    public val id: String,
    public val title: String,
    public val status: TaskChecklistStatus,
    public val trailingBadge: String? = null,
)

@Serializable
public data class TaskBoundaryPayload(
    public val taskName: String,
    public val taskStatus: String,
    public val taskSummary: String,
    public val completedCount: Int = 4,
    public val totalCount: Int = 7,
    public val elapsedLabel: String = "2m 41s",
    public val checklist: List<TaskChecklistItem> = emptyList(),
) {
    public val progressFraction: Double
        get() = if (totalCount <= 0) 0.0 else (completedCount.toDouble() / totalCount.toDouble()).coerceIn(0.0, 1.0)
}

@Serializable
public data class PlannerResponsePayload(
    public val response: String,
    public val thinking: String? = null,
    public val thinkingDurationSeconds: Double? = null,
    public val messageId: String? = null,
    public val referencedFiles: List<String> = emptyList(),
)

@Serializable
public data class RunCommandPayload(
    public val commandId: String,
    public val commandLine: String,
    public val proposedCommandLine: String? = null,
    public val cwd: String,
    public val exitCode: Int? = null,
    public val outputPreview: String? = null,
    public val durationMs: Int? = null,
)

@Serializable
public data class CodeActionPayload(
    public val targetFileUri: String,
    public val description: String,
    public val additions: Int,
    public val deletions: Int,
    public val isArtifactFile: Boolean = false,
    public val startLine: Int? = null,
    public val endLine: Int? = null,
    public val diffPreviewLines: List<String> = emptyList(),
    public val fileContent: String? = null,
) {
    public val hasResolvedFilePath: Boolean
        get() = !isPlaceholderUri(targetFileUri)

    public val fileName: String
        get() = if (hasResolvedFilePath) lastPathComponent(targetFileUri) else ""

    public val hasMeaningfulDescription: Boolean
        get() = !isPlaceholderDescription(description)

    public companion object {
        public fun isPlaceholderUri(uri: String?): Boolean {
            val trimmed = uri?.trim().orEmpty()
            return trimmed.isEmpty() ||
                trimmed.equals("workspace/file", ignoreCase = true) ||
                trimmed.equals("file://workspace/file", ignoreCase = true)
        }

        public fun isPlaceholderDescription(description: String?): Boolean {
            val trimmed = description?.trim().orEmpty()
            return trimmed.isEmpty() ||
                trimmed.equals("Modified file", ignoreCase = true) ||
                trimmed.equals("Updated file", ignoreCase = true)
        }
    }
}

@Serializable
public data class ViewFilePayload(
    public val fileUri: String,
    public val startLine: Int = 1,
    public val endLine: Int = 120,
    public val totalLines: Int = 240,
    public val fileContent: String? = null,
) {
    public val fileName: String
        get() = lastPathComponent(fileUri)
}

@Serializable
public data class SearchPayload(
    public val query: String,
    public val scopeDirectory: String,
    public val matchCount: Int,
)

@Serializable
public data class ErrorMessagePayload(
    public val message: String = "",
    public val detail: String? = null,
    public val errorCode: String? = null,
)

/**
 * Structured, compact UI presentation derived from a [CascadeStep] error payload.
 *
 * Splits legacy ` · `-concatenated protobuf dumps and verbose multi-line diagnostic blocks
 * (`Sherlog:`, `TraceID:`, `Headers:`, HTTP/gRPC stack traces) into a concise 1–2 line summary
 * plus an expandable full diagnostic body, keeping collapsed mobile error cards compact like Desktop.
 */
public data class ErrorMessagePresentation(
    public val headline: String? = null,
    public val shortReason: String? = null,
    public val detail: String? = null,
    public val errorCode: String? = null,
    public val errorId: String? = null,
) {
    public val hasExpandableContent: Boolean
        get() = !detail.isNullOrBlank() ||
            !errorId.isNullOrBlank() ||
            !shortReason.isNullOrBlank() ||
            (headline?.length ?: 0) > 88
}

@Serializable
public data class StepMediaAttachment(
    public val id: String,
    public val label: String,
    public val mimeType: String = "image/jpeg",
    public val inlineBase64Data: String? = null,
    public val thumbnailBase64Data: String? = null,
    public val uri: String? = null,
) {
    public val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true) ||
            hasImageExtension(label) ||
            hasImageExtension(uri)

    public val hasInlineVisualData: Boolean
        get() = !inlineBase64Data.isNullOrBlank() || !thumbnailBase64Data.isNullOrBlank()

    public val hasFetchableRemoteUri: Boolean
        get() = uri?.trim()?.let { u ->
            u.startsWith("http://", ignoreCase = true) ||
                u.startsWith("https://", ignoreCase = true) ||
                u.startsWith("file://", ignoreCase = true) ||
                u.startsWith("/")
        } == true

    public fun compactedForDiskCache(maxInlineCharsWhenRemoteUri: Int = 128_000): StepMediaAttachment {
        if (hasFetchableRemoteUri &&
            !thumbnailBase64Data.isNullOrBlank() &&
            (inlineBase64Data?.length ?: 0) > maxInlineCharsWhenRemoteUri
        ) {
            return copy(inlineBase64Data = null)
        }
        return this
    }

    public companion object {
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "svg")

        public fun hasImageExtension(pathOrName: String?): Boolean {
            if (pathOrName.isNullOrBlank()) return false
            val clean = pathOrName.substringBefore('?').substringBefore('#').trim()
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot >= clean.length - 1) return false
            return clean.substring(dot + 1).lowercase() in IMAGE_EXTENSIONS
        }

        public fun inferMimeTypeFromPath(pathOrName: String?): String? {
            if (pathOrName.isNullOrBlank()) return null
            val clean = pathOrName.substringBefore('?').substringBefore('#').trim()
            val dot = clean.lastIndexOf('.')
            if (dot < 0 || dot >= clean.length - 1) return null
            return when (clean.substring(dot + 1).lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "bmp" -> "image/bmp"
                "svg" -> "image/svg+xml"
                "pdf" -> "application/pdf"
                "mp4", "mov", "webm", "mkv" -> "video/mp4"
                "m4a", "mp3", "wav", "aac" -> "audio/m4a"
                else -> null
            }
        }

        private fun isGenericAutoLabel(label: String): Boolean {
            val lower = label.trim().lowercase()
            return lower.isEmpty() ||
                lower.startsWith("image-") ||
                lower.startsWith("media-") ||
                lower.startsWith("media_")
        }

        public fun fromComposerChip(chip: ComposerAttachmentChip, index: Int = 0): StepMediaAttachment? {
            val isImageChip = chip.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT ||
                chip.mimeType?.startsWith("image/", ignoreCase = true) == true ||
                hasImageExtension(chip.label)
            if (!isImageChip && chip.inlinePayload.isNullOrBlank()) return null
            val mime = chip.mimeType?.takeIf { it.isNotBlank() }
                ?: inferMimeTypeFromPath(chip.label)
                ?: when (chip.kind) {
                    ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT -> "image/jpeg"
                    ComposerAttachmentChip.Kind.PDF_DOCUMENT -> "application/pdf"
                    ComposerAttachmentChip.Kind.AUDIO_CLIP -> "audio/m4a"
                    ComposerAttachmentChip.Kind.VIDEO_CLIP -> "video/mp4"
                    else -> "application/octet-stream"
                }
            val safeUri = chip.targetUri?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("data:", ignoreCase = true)
            }
            return StepMediaAttachment(
                id = chip.id.ifBlank { "media-$index-${chip.label}" },
                label = chip.label.ifBlank { "image-${index + 1}" },
                mimeType = mime,
                inlineBase64Data = chip.inlinePayload?.takeIf { it.isNotBlank() },
                thumbnailBase64Data = null,
                uri = safeUri,
            )
        }

        /**
         * Merges remote and local [StepMediaAttachment] lists without dropping items or stripping
         * local inline image data when the server omits `inlineData` or renames uploaded files.
         */
        public fun mergeAttachmentLists(
            remote: List<StepMediaAttachment>,
            local: List<StepMediaAttachment>,
        ): List<StepMediaAttachment> {
            if (local.isEmpty()) return remote
            if (remote.isEmpty()) return local
            val consumedLocalIndices = mutableSetOf<Int>()
            val merged = remote.mapIndexed { idx, r ->
                val matchedLocalIdx = local.indices.firstOrNull { li ->
                    li !in consumedLocalIndices &&
                        local[li].label.equals(r.label, ignoreCase = true) &&
                        (local[li].hasInlineVisualData || !r.hasInlineVisualData)
                } ?: local.indices.firstOrNull { li ->
                    li !in consumedLocalIndices &&
                        !r.uri.isNullOrBlank() &&
                        !local[li].uri.isNullOrBlank() &&
                        local[li].uri.equals(r.uri, ignoreCase = true)
                } ?: if (idx < local.size && idx !in consumedLocalIndices) idx else null

                if (matchedLocalIdx != null) {
                    consumedLocalIndices.add(matchedLocalIdx)
                    val l = local[matchedLocalIdx]
                    val preferredLabel = if (isGenericAutoLabel(r.label) && !isGenericAutoLabel(l.label)) {
                        l.label
                    } else {
                        r.label.ifBlank { l.label }
                    }
                    r.copy(
                        label = preferredLabel,
                        mimeType = r.mimeType.ifBlank { l.mimeType },
                        inlineBase64Data = r.inlineBase64Data ?: l.inlineBase64Data,
                        thumbnailBase64Data = r.thumbnailBase64Data ?: l.thumbnailBase64Data,
                        uri = r.uri ?: l.uri,
                    )
                } else {
                    r
                }
            }.toMutableList()

            for (li in local.indices) {
                if (li in consumedLocalIndices) continue
                val extra = local[li]
                val alreadyPresent = merged.any { existing ->
                    existing.id == extra.id ||
                        (existing.label.equals(extra.label, ignoreCase = true) && existing.uri == extra.uri)
                }
                if (!alreadyPresent) {
                    merged.add(extra)
                }
            }
            return merged
        }

        /**
         * Carries both [CascadeStep.attachedMedia] and any missing attachment labels in
         * [CascadeStep.attachedMentions] from a local optimistic/cached user step onto a confirmed remote step.
         */
        public fun mergeUserStepAttachments(
            remote: CascadeStep,
            local: CascadeStep,
        ): CascadeStep {
            val mergedMedia = mergeAttachmentLists(remote.attachedMedia, local.attachedMedia)
            val mergedMentions = remote.attachedMentions.toMutableList()
            fun appendMentionIfMissing(candidate: String) {
                val clean = candidate.trim()
                if (clean.isNotEmpty() && mergedMentions.none { it.equals(clean, ignoreCase = true) }) {
                    mergedMentions.add(clean)
                }
            }
            for (media in mergedMedia) {
                appendMentionIfMissing(media.label)
            }
            if (remote.attachedMentions.isEmpty()) {
                for (mention in local.attachedMentions) {
                    appendMentionIfMissing(mention)
                }
            } else {
                for (mention in local.attachedMentions) {
                    if (hasImageExtension(mention)) {
                        appendMentionIfMissing(mention)
                    }
                }
            }
            return if (mergedMedia == remote.attachedMedia && mergedMentions == remote.attachedMentions) {
                remote
            } else {
                remote.copy(
                    attachedMedia = mergedMedia,
                    attachedMentions = mergedMentions,
                )
            }
        }

        private fun normalizeUserPrompt(text: String?): String =
            text.orEmpty()
                .trim()
                .lines()
                .joinToString(" ") { it.trim() }
                .trim()
                .lowercase()

        private fun isSyntheticAttachmentPrompt(normalized: String): Boolean =
            normalized.startsWith("inspect attached context:")

        private fun promptsCompatible(localText: String?, remoteText: String?): Boolean {
            val localNorm = normalizeUserPrompt(localText)
            val remoteNorm = normalizeUserPrompt(remoteText)
            if (localNorm.isEmpty() && remoteNorm.isEmpty()) return true
            if (remoteNorm.isEmpty() && isSyntheticAttachmentPrompt(localNorm)) return true
            if (localNorm.isEmpty() || remoteNorm.isEmpty()) return false
            return localNorm == remoteNorm || remoteNorm.contains(localNorm) || localNorm.contains(remoteNorm)
        }

        private fun hasOverlappingAttachmentLabel(local: CascadeStep, remote: CascadeStep): Boolean {
            val localLabels = buildSet {
                local.attachedMedia.forEach { if (it.label.isNotBlank()) add(it.label.lowercase()) }
                local.attachedMentions.forEach { if (it.isNotBlank()) add(it.lowercase()) }
            }
            if (localLabels.isEmpty()) return false
            return remote.attachedMedia.any { it.label.lowercase() in localLabels } ||
                remote.attachedMentions.any { it.lowercase() in localLabels }
        }

        /**
         * Preserves local/cached user-turn media attachments across remote trajectory refreshes
         * using strict 1-to-1 consumption so shifted step indices and image-only turns retain
         * their photos while repeated identical prompts never bleed photos across turns.
         */
        public fun preserveLocalMediaAcrossSync(
            previous: List<CascadeStep>,
            incoming: List<CascadeStep>,
        ): List<CascadeStep> {
            if (previous.isEmpty() || incoming.isEmpty()) return incoming
            val prevUserSteps = previous.filter { it.type == CortexStepType.USER_INPUT }
            val prevRichSteps = prevUserSteps.filter { step ->
                step.attachedMedia.isNotEmpty() || step.attachedMentions.any { hasImageExtension(it) }
            }
            if (prevRichSteps.isEmpty()) return incoming

            val incomingUserSteps = incoming.filter { it.type == CortexStepType.USER_INPUT }
            if (incomingUserSteps.isEmpty()) return incoming

            val prevRichByIndex = prevRichSteps.associateBy { it.stepIndex }
            val consumedLocalIndices = mutableSetOf<Int>()
            val matchedByRemoteIndex = mutableMapOf<Int, CascadeStep>()

            // Pass 1: Exact stepIndex match when prompt text is compatible or attachment labels overlap.
            for (remote in incomingUserSteps) {
                val local = prevRichByIndex[remote.stepIndex] ?: continue
                if (local.stepIndex in consumedLocalIndices) continue
                if (promptsCompatible(local.userInput, remote.userInput) || hasOverlappingAttachmentLabel(local, remote)) {
                    consumedLocalIndices.add(local.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = local
                }
            }

            // Pass 2: USER_INPUT turn ordinal match (handles server inserting CHECKPOINT / housekeeping steps).
            if (consumedLocalIndices.size < prevRichSteps.size) {
                for ((ordinal, remote) in incomingUserSteps.withIndex()) {
                    if (remote.stepIndex in matchedByRemoteIndex) continue
                    val local = prevUserSteps.getOrNull(ordinal) ?: continue
                    if (local.stepIndex !in prevRichByIndex || local.stepIndex in consumedLocalIndices) continue
                    if (promptsCompatible(local.userInput, remote.userInput) || hasOverlappingAttachmentLabel(local, remote)) {
                        consumedLocalIndices.add(local.stepIndex)
                        matchedByRemoteIndex[remote.stepIndex] = local
                    }
                }
            }

            // Pass 3: Partial-slice fallback via overlapping media label or unique normalized prompt.
            if (consumedLocalIndices.size < prevRichSteps.size) {
                val remainingRemote = incomingUserSteps.filter { it.stepIndex !in matchedByRemoteIndex }
                val remainingLocal = prevRichSteps.filter { it.stepIndex !in consumedLocalIndices }
                val remotePromptCounts = remainingRemote
                    .map { normalizeUserPrompt(it.userInput) }
                    .filter { it.isNotEmpty() }
                    .groupingBy { it }
                    .eachCount()
                val localPromptCounts = remainingLocal
                    .map { normalizeUserPrompt(it.userInput) }
                    .filter { it.isNotEmpty() }
                    .groupingBy { it }
                    .eachCount()

                for (remote in remainingRemote) {
                    val byLabel = remainingLocal.firstOrNull { local ->
                        local.stepIndex !in consumedLocalIndices && hasOverlappingAttachmentLabel(local, remote)
                    }
                    if (byLabel != null) {
                        consumedLocalIndices.add(byLabel.stepIndex)
                        matchedByRemoteIndex[remote.stepIndex] = byLabel
                        continue
                    }
                    val remoteNorm = normalizeUserPrompt(remote.userInput)
                    if (remoteNorm.isNotEmpty() &&
                        remotePromptCounts[remoteNorm] == 1 &&
                        localPromptCounts[remoteNorm] == 1
                    ) {
                        val byUniquePrompt = remainingLocal.firstOrNull { local ->
                            local.stepIndex !in consumedLocalIndices &&
                                normalizeUserPrompt(local.userInput) == remoteNorm
                        }
                        if (byUniquePrompt != null) {
                            consumedLocalIndices.add(byUniquePrompt.stepIndex)
                            matchedByRemoteIndex[remote.stepIndex] = byUniquePrompt
                        }
                    }
                }
            }

            if (matchedByRemoteIndex.isEmpty()) return incoming
            return incoming.map { step ->
                val matchedLocal = matchedByRemoteIndex[step.stepIndex]
                if (matchedLocal != null) {
                    mergeUserStepAttachments(remote = step, local = matchedLocal)
                } else {
                    step
                }
            }
        }
    }
}

@Serializable
public data class CascadeStep(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val type: CortexStepType,
    public val status: CortexStepStatus,
    public val createdAtEpochMs: Long = 0L,
    public val userInput: String? = null,
    public val attachedMentions: List<String> = emptyList(),
    public val attachedMedia: List<StepMediaAttachment> = emptyList(),
    public val isQueuedInOutbox: Boolean = false,
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val plannerResponse: PlannerResponsePayload? = null,
    public val taskBoundary: TaskBoundaryPayload? = null,
    public val runCommand: RunCommandPayload? = null,
    public val codeAction: CodeActionPayload? = null,
    public val viewFile: ViewFilePayload? = null,
    public val search: SearchPayload? = null,
    public val errorMessage: ErrorMessagePayload? = null,
    public val requestedInteraction: RequestedInteraction? = null,
    public val recordedExecutionMode: CascadeExecutionMode? = null,
    public val recordedModelId: String? = null,
    public val subagent: SubagentPayload? = null,
    public val dynamicWorkflow: DynamicWorkflowPayload? = null,
    public val swarmBoard: SwarmBoardPayload? = null,
    public val mcpToolCall: McpToolCallPayload? = null,
    public val voiceSummary: VoiceCallTranscriptSummary? = null,
    public val rawTypeName: String? = null,
    public val fallbackSummary: String? = null,
    public val sourceTrajectoryId: String? = null,
    public val sourceStepIndex: Int? = null,
    public val sourceCascadeId: String? = null,
    public val subagentRole: String? = null,
    public val subagentTypeName: String? = null,
    public val focusUpdate: String? = null,
    public val stepPlan: StepPlanPayload? = null,
) {
    public val id: String get() = "$cascadeId-$stepIndex"

    public val isWaitingForUser: Boolean
        get() = status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED

    public val effectiveApprovalTargetCascadeId: String
        get() = sourceCascadeId?.trim()?.takeIf { it.isNotEmpty() } ?: cascadeId

    public val waitingInteractionKey: String
        get() = "$effectiveApprovalTargetCascadeId|${sourceTrajectoryId?.trim().orEmpty()}|${sourceStepIndex ?: stepIndex}"

    public val isSubagentWaitingStep: Boolean
        get() = !subagentRole.isNullOrBlank() ||
            !subagentTypeName.isNullOrBlank() ||
            (!sourceCascadeId.isNullOrBlank() && sourceCascadeId != cascadeId)

    /**
     * Authoritative [requestedInteraction] if provided by the server, or a deterministic fallback
     * synthesized from the step type & payload when [isWaitingForUser] is true so approval UI
     * and `HandleCascadeUserInteraction` dispatch can never be missing on a waiting step.
     */
    public val effectiveRequestedInteraction: RequestedInteraction?
        get() {
            if (requestedInteraction != null) return requestedInteraction
            if (!isWaitingForUser) return null
            runCommand?.let { cmd ->
                val proposed = cmd.proposedCommandLine?.trim()?.takeIf { it.isNotEmpty() }
                    ?: cmd.commandLine.trim()
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = RunCommandInteractionSpec(
                        proposedCommandLine = proposed,
                        cwd = cmd.cwd.ifBlank { "~" },
                    ),
                    rawMemberKey = "runCommand",
                )
            }
            if (type == CortexStepType.RUN_COMMAND) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = RunCommandInteractionSpec(
                        proposedCommandLine = "",
                        cwd = "~",
                    ),
                    rawMemberKey = "runCommand",
                )
            }
            if (type == CortexStepType.SEND_COMMAND_INPUT) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
                    rawMemberKey = "sendCommandInput",
                    rawSummary = plannerResponse?.response,
                )
            }
            mcpToolCall?.let { mcp ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.MCP,
                    mcpServerName = mcp.serverName,
                    mcpToolName = mcp.toolName,
                    pluginName = mcp.pluginName,
                    rawMemberKey = "mcp",
                    rawSummary = mcp.argumentsPreview,
                )
            }
            if (type == CortexStepType.MCP_TOOL_CALL) {
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.MCP,
                    rawMemberKey = "mcp",
                )
            }
            dynamicWorkflow?.let { wf ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
                    workflowScript = WorkflowScriptInteractionSpec(
                        title = wf.description,
                        pythonScript = wf.pythonScript,
                        phaseNames = wf.phases.map { it.name },
                    ),
                    rawMemberKey = "workflowScript",
                )
            }
            viewFile?.let { vf ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                    filePermission = FilePermissionInteractionSpec(
                        absolutePathUri = vf.fileUri,
                        isDirectory = type == CortexStepType.LIST_DIRECTORY,
                    ),
                    rawMemberKey = "filePermission",
                    rawSummary = vf.fileUri,
                )
            }
            codeAction?.let { ca ->
                return RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                    filePermission = FilePermissionInteractionSpec(
                        absolutePathUri = ca.targetFileUri,
                        isDirectory = false,
                    ),
                    rawMemberKey = "filePermission",
                    rawSummary = ca.targetFileUri,
                )
            }
            return RequestedInteraction(
                kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                rawMemberKey = "approvalInteraction",
                rawSummary = fallbackSummary ?: plannerResponse?.response,
            )
        }

    public val isErrorMessageStep: Boolean
        get() = type == CortexStepType.ERROR_MESSAGE ||
            errorMessage != null ||
            (type == CortexStepType.UNSPECIFIED &&
                rawTypeName?.uppercase()?.contains("ERROR_MESSAGE") == true)

    public val isGenericToolStep: Boolean
        get() = type == CortexStepType.GENERIC ||
            (type == CortexStepType.UNSPECIFIED && isGenericRawTypeName(rawTypeName))

    public val isInternalHousekeepingStep: Boolean
        get() {
            if (status == CortexStepStatus.WAITING ||
                status == CortexStepStatus.BLOCKED ||
                requestedInteraction != null ||
                isErrorMessageStep
            ) {
                return false
            }
            if (type == CortexStepType.CHECKPOINT ||
                type == CortexStepType.EPHEMERAL_MESSAGE ||
                type == CortexStepType.CONVERSATION_HISTORY ||
                type == CortexStepType.CODE_ACKNOWLEDGEMENT ||
                type == CortexStepType.KNOWLEDGE_ARTIFACTS
            ) {
                return true
            }
            if (type == CortexStepType.UNSPECIFIED || type == CortexStepType.GENERIC) {
                if (isInternalHousekeepingRawTypeName(rawTypeName)) return true
                if (isInternalSystemMessageEnvelope(fallbackSummary)) return true
                if (isInternalUiControlToolSummary(fallbackSummary)) return true
            }
            return false
        }

    public val isUnrecognizedForwardStep: Boolean
        get() = type == CortexStepType.UNSPECIFIED &&
            !isErrorMessageStep &&
            !isInternalHousekeepingStep &&
            !isGenericToolStep &&
            (!rawTypeName.isNullOrBlank() || !fallbackSummary.isNullOrBlank())

    /**
     * Clean, human-readable one-line tool summary for `GENERIC` and unrecognized non-waiting
     * tool steps rendered inside the collapsed `Working` / `Worked for` evidence group.
     * Strips timestamp boilerplate and self-heals legacy cached raw parameter-key dumps
     * (e.g. `WaitMsBeforeAsync · 10000 · toolSummary`).
     */
    public val displayToolSummary: String?
        get() = sanitizeToolFallbackSummary(fallbackSummary)

    public val hasRenderableChatContent: Boolean
        get() {
            if (isWaitingForUser || requestedInteraction != null) return true
            if (isErrorMessageStep) return true
            if (isInternalHousekeepingStep) return false
            if (isUnrecognizedForwardStep) {
                return !displayToolSummary.isNullOrBlank() ||
                    status == CortexStepStatus.IN_PROGRESS ||
                    status == CortexStepStatus.PENDING
            }
            if (voiceSummary != null || subagent != null || dynamicWorkflow != null ||
                swarmBoard != null || mcpToolCall != null
            ) {
                return true
            }
            if (isGenericToolStep) {
                return !displayToolSummary.isNullOrBlank() ||
                    search != null ||
                    runCommand != null ||
                    viewFile != null ||
                    codeAction != null ||
                    status == CortexStepStatus.IN_PROGRESS ||
                    status == CortexStepStatus.PENDING
            }
            return when (type) {
                CortexStepType.USER_INPUT ->
                    !userInput.isNullOrBlank() || attachedMentions.isNotEmpty() || attachedMedia.isNotEmpty()
                CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
                    !plannerResponse?.response.isNullOrBlank() ||
                        !plannerResponse?.thinking.isNullOrBlank() ||
                        status == CortexStepStatus.IN_PROGRESS ||
                        status == CortexStepStatus.PENDING
                CortexStepType.ERROR_MESSAGE -> true
                CortexStepType.TASK_BOUNDARY -> taskBoundary != null
                CortexStepType.RUN_COMMAND -> runCommand != null
                CortexStepType.CODE_ACTION -> codeAction != null
                CortexStepType.VIEW_FILE, CortexStepType.VIEW_CONTENT_CHUNK -> viewFile != null
                CortexStepType.SEARCH, CortexStepType.LIST_DIRECTORY -> search != null || viewFile != null
                CortexStepType.SUBAGENT_INVOCATION,
                CortexStepType.DYNAMIC_WORKFLOW,
                CortexStepType.SWARM_BOARD,
                CortexStepType.MCP_TOOL_CALL -> false
                CortexStepType.GENERATE_IMAGE,
                CortexStepType.READ_URL_CONTENT,
                CortexStepType.BROWSER_SUBAGENT ->
                    !plannerResponse?.response.isNullOrBlank() ||
                        (plannerResponse?.referencedFiles?.isNotEmpty() == true) ||
                        viewFile != null || search != null ||
                        status == CortexStepStatus.IN_PROGRESS
                else -> !plannerResponse?.response.isNullOrBlank()
            }
        }

    public fun resolveErrorPresentation(): ErrorMessagePresentation {
        val rawPrimary = listOf(errorMessage?.message, fallbackSummary, plannerResponse?.response)
            .firstNotNullOfOrNull { candidate ->
                candidate?.trim()?.removePrefix("⚠️")?.trim()?.takeIf(String::isNotEmpty)
            }
        val rawDetail = errorMessage?.detail?.trim()?.takeIf(String::isNotEmpty)
        val explicitCode = errorMessage?.errorCode?.trim()?.takeIf { raw ->
            if (raw.isEmpty()) return@takeIf false
            val upper = raw.uppercase()
            raw != "0" && upper != "OK" && upper != "ERROR" && upper != "UNKNOWN" && !upper.endsWith("_UNSPECIFIED")
        }

        var headline: String? = rawPrimary
        val detailSections = mutableListOf<String>()

        if (headline != null) {
            val dotSegments = headline.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            val shouldSplitDotDump = dotSegments.size >= 2 && (
                dotSegments.size >= 3 ||
                    dotSegments.drop(1).any { isDiagnosticErrorChunk(it) }
                )
            if (shouldSplitDotDump) {
                headline = dotSegments.first()
                detailSections.addAll(dotSegments.drop(1))
            }

            val currentHeadline = headline
            if (currentHeadline != null && currentHeadline.contains('\n')) {
                val lines = currentHeadline.replace("\r\n", "\n").split('\n')
                var diagnosticStartIdx = -1
                for (i in 1 until lines.size) {
                    val trimmedLine = lines[i].trim()
                    if (trimmedLine.isNotEmpty() && isDiagnosticBoundaryLine(trimmedLine)) {
                        diagnosticStartIdx = i
                        break
                    }
                }
                if (diagnosticStartIdx > 0) {
                    val headPart = lines.subList(0, diagnosticStartIdx).joinToString("\n").trim()
                    val tailPart = lines.subList(diagnosticStartIdx, lines.size).joinToString("\n").trim()
                    if (headPart.isNotEmpty() && tailPart.isNotEmpty()) {
                        headline = headPart
                        detailSections.add(0, tailPart)
                    }
                } else {
                    val nonEmptyLines = lines.map { it.trim() }.filter { it.isNotEmpty() }
                    if (nonEmptyLines.size >= 3 || (nonEmptyLines.size >= 2 && currentHeadline.length > 160)) {
                        headline = nonEmptyLines.first()
                        val rest = lines.dropWhile { it.trim().isEmpty() }.drop(1).joinToString("\n").trim()
                        if (rest.isNotEmpty()) {
                            detailSections.add(0, rest)
                        }
                    }
                }
            }
        }

        if (rawDetail != null && rawDetail != headline) {
            if (detailSections.none { it == rawDetail || it.contains(rawDetail) }) {
                detailSections.add(rawDetail)
            }
        }

        val mergedDetail = detailSections
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != headline }
            .distinct()
            .joinToString("\n\n")
            .ifEmpty { null }

        val resolvedCode = explicitCode
            ?: extractConciseStatusCode(headline)
            ?: extractConciseStatusCode(mergedDetail)

        var shortReason: String? = null
        if (headline != null && isGenericErrorHeadline(headline) && mergedDetail != null) {
            val candidateLine = mergedDetail
                .replace("\r\n", "\n")
                .split('\n')
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !isPureNoiseDiagnosticLine(it) }
            if (candidateLine != null) {
                val cleaned = cleanHumanReadableErrorReason(candidateLine)
                if (cleaned != null && !cleaned.equals(headline, ignoreCase = true)) {
                    shortReason = cleaned
                }
            }
        }

        val errorId = cascadeId.trim().takeIf { it.isNotEmpty() }?.let { "$it-$stepIndex" }

        return ErrorMessagePresentation(
            headline = headline,
            shortReason = shortReason,
            detail = mergedDetail,
            errorCode = resolvedCode,
            errorId = errorId,
        )
    }

    public fun formatErrorDebugInfo(): String = buildString {
        val presentation = resolveErrorPresentation()
        if (cascadeId.isNotBlank()) {
            append("Trajectory ID: ").append(cascadeId).append('\n')
            append("Error ID: ").append(cascadeId).append('-').append(stepIndex).append('\n')
        }
        presentation.errorCode?.let { code ->
            append("Error Code: ").append(code).append('\n')
        }
        presentation.headline?.let { primary ->
            append("Message: ").append(primary).append('\n')
        }
        presentation.detail?.takeIf { it != presentation.headline }?.let { detail ->
            append("\n").append(detail)
        }
    }.trim()

    /**
     * Self-heals legacy disk-cached steps that were mis-decoded before field 133 / binary string
     * validation hardened `ProtobufStepCodec` — covering both:
     * 1. Empty synthetic placeholder cards (`mcp · call` / `mcp · tool` with empty `{}` args and no
     *    result/plugin, generated when pre-hardening field 133 or empty JSON `mcp` objects fell back to defaults).
     * 2. Raw UTF-8 wire bytes dumped into `mcpToolCall.toolName` / `serverName` (e.g. `execute_url` / `github.com`).
     */
    public fun sanitizingLegacyCorruptedMcpStep(): CascadeStep {
        val mcp = mcpToolCall ?: return this
        if (status != CortexStepStatus.WAITING &&
            requestedInteraction == null &&
            isSyntheticPlaceholderMcp(mcp)
        ) {
            return copy(
                type = if (type == CortexStepType.MCP_TOOL_CALL) CortexStepType.UNSPECIFIED else type,
                mcpToolCall = null,
            )
        }
        val corrupted = hasBinaryWireControlChars(mcp.toolName) || hasBinaryWireControlChars(mcp.serverName)
        if (!corrupted) return this
        val tokens = extractCleanTokensFromCorruptedWireText(mcp.toolName, mcp.serverName)
        val browserIdx = tokens.indexOfFirst { isBrowserActionToken(it) }
        if (browserIdx >= 0) {
            val action = tokens[browserIdx]
            val target = tokens.drop(browserIdx + 1).firstOrNull { !isBrowserActionToken(it) }
            val summary = listOfNotNull(action, target).joinToString(" · ").take(240)
            return copy(
                type = CortexStepType.BROWSER_SUBAGENT,
                mcpToolCall = null,
                plannerResponse = plannerResponse ?: PlannerResponsePayload(response = summary),
                rawTypeName = null,
                fallbackSummary = null,
            )
        }
        val fallback = tokens.take(3).joinToString(" · ").take(240).ifEmpty { null }
        return copy(
            type = if (type == CortexStepType.MCP_TOOL_CALL) CortexStepType.UNSPECIFIED else type,
            mcpToolCall = null,
            rawTypeName = rawTypeName ?: "STEP_TYPE_133",
            fallbackSummary = fallbackSummary ?: fallback,
        )
    }

    public companion object {
        /**
         * Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step has already been superseded
         * by a subsequent server-confirmed conversational or terminal step (for example, an
         * `askQuestion` gate that timed out or advanced on the server and was followed by a newer
         * `PLANNER_RESPONSE` or confirmed `USER_INPUT`), so the client never traps the user with a
         * stale `Question Pending` card or `HTTP 500: input not registered for step N`.
         *
         * Locally queued outbox items, mid-turn steered messages (`NEXT_INVOCATION`), and unconfirmed
         * optimistic turns in [ignoringStepIndices] never supersede an active server waiting gate.
         */
        public fun isSupersededWaitingStep(
            step: CascadeStep,
            steps: List<CascadeStep>,
            ignoringStepIndices: Set<Int> = emptySet(),
        ): Boolean {
            if (!step.isWaitingForUser || step.isSubagentWaitingStep) return false
            return steps.any { later ->
                later.stepIndex > step.stepIndex &&
                    !later.isQueuedInOutbox &&
                    later.stepIndex !in ignoringStepIndices &&
                    !(later.type == CortexStepType.USER_INPUT && later.deliveryStrategy.isSteer) &&
                    (
                        later.type == CortexStepType.USER_INPUT ||
                            later.type == CortexStepType.PLANNER_RESPONSE ||
                            later.type == CortexStepType.NOTIFY_USER ||
                            later.type == CortexStepType.ERROR_MESSAGE
                        )
            }
        }

        /**
         * Returns main-trajectory steps that are genuinely still waiting for user input, excluding
         * stale waiting steps already superseded by later turns or responses.
         */
        public fun activeMainWaitingSteps(
            steps: List<CascadeStep>,
            ignoringStepIndices: Set<Int> = emptySet(),
        ): List<CascadeStep> =
            steps.filter { it.isWaitingForUser && !isSupersededWaitingStep(it, steps, ignoringStepIndices) }

        private val HTTP_STATUS_CODE_REGEX = Regex("""\bHTTP\s+([45]\d{2})\b""", RegexOption.IGNORE_CASE)
        private val PAREN_STATUS_CODE_REGEX = Regex("""\(\s*code\s+([45]\d{2})\s*\)""", RegexOption.IGNORE_CASE)
        private val KEY_STATUS_CODE_REGEX = Regex("""\bcode\s*=\s*([45]\d{2})\b""", RegexOption.IGNORE_CASE)
        private val GRPC_PREFIX_REGEX = Regex("""^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$""")
        private val HTTP_PREFIX_REGEX = Regex("""^HTTP\s+\d{3}[^:]*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val HTTP_ONLY_LINE_REGEX = Regex("""^HTTP\s+\d{3}(?:\s+[A-Za-z][A-Za-z\s-]{1,32})?$""", RegexOption.IGNORE_CASE)
        private val RPC_DESC_REGEX = Regex("""\bdesc\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)

        private fun isDiagnosticErrorChunk(chunk: String): Boolean {
            val trimmed = chunk.trim()
            if (trimmed.isEmpty()) return false
            if (trimmed.contains('\n')) return true
            return isDiagnosticBoundaryLine(trimmed) ||
                GRPC_PREFIX_REGEX.containsMatchIn(trimmed) ||
                PAREN_STATUS_CODE_REGEX.containsMatchIn(trimmed)
        }

        private fun isDiagnosticBoundaryLine(trimmedLine: String): Boolean {
            val lower = trimmedLine.lowercase()
            return lower.startsWith("sherlog:") ||
                lower.startsWith("traceid:") ||
                lower.startsWith("trace id:") ||
                lower.startsWith("headers:") ||
                lower.startsWith("rpc error:") ||
                lower.startsWith("stack trace:") ||
                lower.startsWith("stacktrace:") ||
                lower.startsWith("traceback") ||
                lower.startsWith("caused by:") ||
                lower.startsWith("request id:") ||
                lower.startsWith("{") ||
                HTTP_STATUS_CODE_REGEX.containsMatchIn(trimmedLine)
        }

        private fun isPureNoiseDiagnosticLine(trimmedLine: String): Boolean {
            val lower = trimmedLine.lowercase()
            if (lower.startsWith("sherlog:") ||
                lower.startsWith("traceid:") ||
                lower.startsWith("trace id:") ||
                lower.startsWith("headers:") ||
                lower.startsWith("stack trace:") ||
                lower.startsWith("stacktrace:") ||
                lower.startsWith("traceback") ||
                lower.startsWith("request id:") ||
                lower.startsWith("{") ||
                lower.startsWith("[") ||
                HTTP_ONLY_LINE_REGEX.matches(trimmedLine)
            ) {
                return true
            }
            if (lower.startsWith("rpc error:") && !RPC_DESC_REGEX.containsMatchIn(trimmedLine)) {
                return true
            }
            return false
        }

        private fun isGenericErrorHeadline(headline: String): Boolean {
            val normalized = headline.trim().trimEnd('.', '!', '。', '！').lowercase()
            return normalized == "agent execution terminated due to error" ||
                normalized.startsWith("agent execution terminated") ||
                normalized == "an error occurred" ||
                normalized == "an unknown error occurred" ||
                normalized == "unknown error" ||
                normalized == "error" ||
                normalized == "internal error" ||
                normalized == "execution failed" ||
                normalized == "request failed" ||
                normalized == "turn failed"
        }

        private fun cleanHumanReadableErrorReason(line: String): String? {
            var cleaned = line.trim()
            if (cleaned.isEmpty()) return null
            if (cleaned.lowercase().startsWith("rpc error:")) {
                cleaned = RPC_DESC_REGEX.find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            } else {
                GRPC_PREFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    cleaned = it
                }
                HTTP_PREFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    cleaned = it
                }
            }
            return cleaned.takeIf { it.isNotEmpty() && !isPureNoiseDiagnosticLine(it) }
        }

        private fun extractConciseStatusCode(text: String?): String? {
            if (text.isNullOrBlank()) return null
            val httpMatch = HTTP_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (httpMatch != null) return "HTTP $httpMatch"
            val parenMatch = PAREN_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (parenMatch != null) return "HTTP $parenMatch"
            val keyMatch = KEY_STATUS_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)
            if (keyMatch != null) return "HTTP $keyMatch"
            return null
        }

        private fun isSyntheticPlaceholderMcp(mcp: McpToolCallPayload): Boolean {
            val server = mcp.serverName.trim().lowercase()
            val tool = mcp.toolName.trim().lowercase()
            val args = mcp.argumentsPreview.trim()
            val result = mcp.resultPreview?.trim().orEmpty()
            val plugin = mcp.pluginName?.trim().orEmpty()
            val placeholderServer = server.isEmpty() || server == "mcp"
            val placeholderTool = tool.isEmpty() || tool == "call" || tool == "tool"
            val emptyPayload = (args.isEmpty() || args == "{}") && result.isEmpty() && plugin.isEmpty()
            return placeholderServer && placeholderTool && emptyPayload
        }

        private fun hasBinaryWireControlChars(text: String): Boolean {
            for (ch in text) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || code == 0xFFFD) return true
            }
            return false
        }

        private fun isBrowserActionToken(token: String): Boolean {
            val lower = token.trim().lowercase()
            if (lower.isEmpty()) return false
            return lower == "execute_url" ||
                lower == "open_browser_url" ||
                lower == "browser_action" ||
                lower == "execute_browser_javascript" ||
                lower == "capture_browser_screenshot" ||
                lower == "click_browser_pixel" ||
                lower == "open_browser_setup" ||
                lower == "confirm_browser_setup" ||
                lower == "download_url" ||
                lower == "browser_upload" ||
                lower == "read_url_content" ||
                lower == "fetch_url" ||
                lower == "navigate" ||
                lower.startsWith("browser_")
        }

        private fun extractProtoReadableStrings(bytes: ByteArray, depth: Int = 3): List<String> {
            if (bytes.isEmpty() || bytes.size > 65_536) return emptyList()
            var offset = 0
            val found = mutableListOf<Pair<Int, String>>()
            fun readVarint(): ULong? {
                var result = 0UL
                var shift = 0
                while (offset < bytes.size) {
                    val b = bytes[offset].toInt() and 0xFF
                    offset += 1
                    result = result or ((b and 0x7F).toULong() shl shift)
                    if ((b and 0x80) == 0) return result
                    shift += 7
                    if (shift >= 64) return null
                }
                return null
            }
            while (offset < bytes.size) {
                val tag = readVarint() ?: return emptyList()
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                if (fieldNumber <= 0 || fieldNumber > 536_870_911) return emptyList()
                when (wireType) {
                    0 -> readVarint() ?: return emptyList()
                    1 -> {
                        if (offset + 8 > bytes.size) return emptyList()
                        offset += 8
                    }
                    2 -> {
                        val len = readVarint()?.toInt() ?: return emptyList()
                        if (len < 0 || offset + len > bytes.size) return emptyList()
                        val slice = bytes.copyOfRange(offset, offset + len)
                        offset += len
                        if (fieldNumber in 1..32 && slice.isNotEmpty()) {
                            val str = try {
                                slice.decodeToString(throwOnInvalidSequence = true)
                            } catch (_: Throwable) {
                                null
                            }?.trim()
                            if (str != null && str.length >= 2 && !hasBinaryWireControlChars(str)) {
                                found.add(fieldNumber to str)
                            } else if (depth > 0) {
                                for (sub in extractProtoReadableStrings(slice, depth - 1)) {
                                    found.add(fieldNumber to sub)
                                }
                            }
                        }
                    }
                    5 -> {
                        if (offset + 4 > bytes.size) return emptyList()
                        offset += 4
                    }
                    else -> return emptyList()
                }
            }
            return found.sortedBy { it.first }.map { it.second }.distinct()
        }

        private fun extractCleanTokensFromCorruptedWireText(toolName: String, serverName: String): List<String> {
            val protoTokens = extractProtoReadableStrings(toolName.encodeToByteArray(), depth = 3)
            if (protoTokens.isNotEmpty()) return protoTokens
            val fallback = mutableListOf<String>()
            val combined = buildString {
                if (serverName.isNotBlank() && !serverName.equals("mcp", ignoreCase = true)) {
                    append(serverName).append('\n')
                }
                append(toolName)
            }
            val current = StringBuilder()
            fun flush() {
                val token = current.toString().trim()
                if (token.length >= 2) fallback.add(token)
                current.clear()
            }
            for (ch in combined) {
                val code = ch.code
                if (code < 0x20 || code == 0x7F || code == 0xFFFD) {
                    flush()
                } else {
                    current.append(ch)
                }
            }
            flush()
            return fallback.distinct()
        }

        public fun isGenericRawTypeName(rawTypeName: String?): Boolean {
            val upper = rawTypeName?.trim()?.uppercase().orEmpty()
            return upper == "CORTEX_STEP_TYPE_GENERIC" ||
                upper == "GENERIC" ||
                upper == "CORTEX_STEP_TYPE_GENERIC_TOOL" ||
                upper == "GENERIC_TOOL"
        }

        public fun isInternalHousekeepingRawTypeName(rawTypeName: String?): Boolean {
            val upper = rawTypeName?.trim()?.uppercase().orEmpty()
            if (upper.isEmpty()) return false
            return upper.contains("CHECKPOINT") ||
                upper.contains("EPHEMERAL_MESSAGE") ||
                upper.contains("SYSTEM_MESSAGE") ||
                upper.contains("SYSTEM_PROMPT") ||
                upper.contains("INTERNAL_MESSAGE") ||
                upper.contains("CONVERSATION_HISTORY") ||
                upper.contains("CODE_ACKNOWLEDGEMENT") ||
                upper.contains("COMMAND_STATUS") ||
                upper.contains("KNOWLEDGE_ARTIFACTS") ||
                upper.contains("METADATA") ||
                upper.contains("UPDATE_FOCUS") ||
                upper.contains("UPDATE_STEPS")
        }

        public fun isInternalSystemMessageEnvelope(summary: String?): Boolean {
            val trimmed = summary?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase()
            return lower.startsWith("[message]") &&
                (lower.contains("sender=system") || lower.contains("priority=message_priority_"))
        }

        /**
         * Canonicalizes a trajectory step list by deduplicating by `stepIndex` (preserving valid
         * timestamps when a newer update omits `createdAtEpochMs`) and sorting strictly ascending
         * by `stepIndex`. Guarantees deterministic message order and prevents duplicate-key crashes
         * or view reuse glitches in Compose/SwiftUI lists.
         */
        public fun canonicalizeSteps(steps: List<CascadeStep>): List<CascadeStep> {
            if (steps.size <= 1) return steps
            var alreadyCanonical = true
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex <= steps[i - 1].stepIndex) {
                    alreadyCanonical = false
                    break
                }
            }
            if (alreadyCanonical) return steps
            val byIndex = LinkedHashMap<Int, CascadeStep>(steps.size)
            for (step in steps) {
                val prev = byIndex[step.stepIndex]
                byIndex[step.stepIndex] = if (step.createdAtEpochMs <= 0L && prev != null && prev.createdAtEpochMs > 0L) {
                    step.copy(createdAtEpochMs = prev.createdAtEpochMs)
                } else {
                    step
                }
            }
            return byIndex.values.sortedBy { it.stepIndex }
        }

        /**
         * Detects corrupted/mis-indexed cached trajectories (duplicate or non-ascending `stepIndex`,
         * or a >5-minute backward timestamp jump between consecutive user/assistant turns) so the
         * sync layer can automatically self-heal with a clean full fetch instead of trusting stale cache.
         */
        public fun hasSuspiciousStepOrdering(steps: List<CascadeStep>): Boolean {
            if (steps.size <= 1) return false
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex <= steps[i - 1].stepIndex) return true
            }
            var maxSeenTurnTs = 0L
            for (step in steps) {
                val ts = step.createdAtEpochMs
                if (ts <= 1_000_000_000_000L) continue
                val isMajorTurnStep = step.type == CortexStepType.USER_INPUT ||
                    ((step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                        !step.plannerResponse?.response.isNullOrBlank())
                if (!isMajorTurnStep) continue
                if (maxSeenTurnTs > 0L && ts + 300_000L < maxSeenTurnTs) {
                    return true
                }
                if (ts > maxSeenTurnTs) {
                    maxSeenTurnTs = ts
                }
            }
            return false
        }

        /**
         * Returns `true` when [steps] contains at least 2 steps with strictly consecutive server
         * indices `base, base + 1, ..., base + size - 1` (`base >= 0`), whether starting at step 0
         * or a server-hydrated tail slice (`base > 0`).
         */
        public fun hasContiguousStepRange(steps: List<CascadeStep>): Boolean {
            if (steps.size < 2) return false
            val base = steps.first().stepIndex
            if (base < 0) return false
            if (steps.last().stepIndex != base + steps.size - 1) return false
            for (i in 1 until steps.size) {
                if (steps[i].stepIndex != base + i) return false
            }
            return true
        }

        /**
         * Returns the highest server step count covered by [steps] (`max(size, last.stepIndex + 1)`),
         * so tail-cached slices (`790..837`) accurately compare against `summary.stepCount` (`838`).
         */
        public fun coveredStepExtent(steps: List<CascadeStep>): Int {
            if (steps.isEmpty()) return 0
            val lastIdx = steps.last().stepIndex
            return if (lastIdx >= 0) maxOf(steps.size, lastIdx + 1) else steps.size
        }

        /**
         * Returns `true` when [steps] is a healthy server-hydrated contiguous tail slice
         * (`first.stepIndex > 0`, `size >= 2`, renderable chat content, not an optimistic-only
         * `USER_INPUT` stub). Used to distinguish on-demand earlier history from incomplete stubs.
         */
        public fun isHydratedTailSlice(steps: List<CascadeStep>): Boolean {
            if (!hasContiguousStepRange(steps)) return false
            if (steps.first().stepIndex <= 0) return false
            if (steps.all { it.type == CortexStepType.USER_INPUT }) return false
            return steps.any { it.hasRenderableChatContent }
        }

        /**
         * Returns the genuinely active trailing step in the latest turn, if any.
         *
         * Historical mid-turn steps occasionally retain `IN_PROGRESS` / `PENDING` on Desktop even
         * after subsequent tool calls or a completed assistant reply have landed. This helper inspects
         * ONLY the trailing edge (the final meaningful step, or the trailing contiguous groupable
         * evidence block when tools execute in parallel) so buried zombie steps never hijack UI state.
         */
        public fun activeTrailingStep(steps: List<CascadeStep>): CascadeStep? {
            if (steps.isEmpty()) return null
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
            val meaningfulTail = turnTail.filter { !it.isInternalHousekeepingStep }
            val lastMeaningful = meaningfulTail.lastOrNull() ?: return null
            if (lastMeaningful.isErrorMessageStep ||
                lastMeaningful.status == CortexStepStatus.ERROR ||
                lastMeaningful.status == CortexStepStatus.CANCELLED
            ) {
                return null
            }
            if ((lastMeaningful.type == CortexStepType.PLANNER_RESPONSE ||
                    lastMeaningful.type == CortexStepType.NOTIFY_USER) &&
                lastMeaningful.status == CortexStepStatus.DONE &&
                !lastMeaningful.plannerResponse?.response.isNullOrBlank()
            ) {
                return null
            }
            fun isStepActive(step: CascadeStep): Boolean =
                step.status == CortexStepStatus.IN_PROGRESS ||
                    (step.status == CortexStepStatus.PENDING && !step.isQueuedInOutbox)

            if (isStepActive(lastMeaningful)) {
                return lastMeaningful
            }
            val isTrailingEvidence = (lastMeaningful.type.isGroupableEvidenceStep || lastMeaningful.isGenericToolStep) &&
                !lastMeaningful.isWaitingForUser &&
                lastMeaningful.requestedInteraction == null
            if (!isTrailingEvidence) return null
            for (idx in meaningfulTail.lastIndex - 1 downTo 0) {
                val candidate = meaningfulTail[idx]
                val sameEvidenceBlock = (candidate.type.isGroupableEvidenceStep || candidate.isGenericToolStep) &&
                    !candidate.isWaitingForUser &&
                    candidate.requestedInteraction == null
                if (!sameEvidenceBlock) break
                if (isStepActive(candidate)) return candidate
            }
            return null
        }

        public fun hasActiveTrailingStep(steps: List<CascadeStep>): Boolean =
            activeTrailingStep(steps) != null

        /**
         * Returns `true` when [steps] has an active trailing step that is NOT obviously stale
         * compared to [nowEpochMs] (default threshold 120s). Used when an authoritative server
         * summary already reports `IDLE`/`DONE` so a 90-minute-old zombie step cannot flip an
         * idle conversation back into `Running`.
         */
        public fun hasFreshActiveTrailingStep(
            steps: List<CascadeStep>,
            nowEpochMs: Long,
            maxStaleAgeMs: Long = 120_000L,
        ): Boolean {
            val active = activeTrailingStep(steps) ?: return false
            val ts = active.createdAtEpochMs
            if (ts <= 1_000_000_000_000L) return true
            return (nowEpochMs - ts) <= maxStaleAgeMs
        }

        /**
         * Returns the 0-based list index of the earliest non-outbox step that is still in a
         * non-terminal state (`IN_PROGRESS`, `PENDING`, `WAITING`, or `BLOCKED`), or `-1` if all
         * steps have settled. Incremental delta sync and tail-window stream subscriptions backtrack
         * to this index so async/background steps that finish after newer steps are appended never
         * stay stuck at `IN_PROGRESS` in memory or cache.
         */
        public fun earliestNonTerminalStepIndex(steps: List<CascadeStep>): Int =
            steps.indexOfFirst { step ->
                !step.isQueuedInOutbox && (
                    step.status == CortexStepStatus.IN_PROGRESS ||
                        step.status == CortexStepStatus.PENDING ||
                        step.status == CortexStepStatus.WAITING ||
                        step.status == CortexStepStatus.BLOCKED
                    )
            }

        /**
         * Returns `true` when the active trailing segment of the latest turn (non-housekeeping
         * steps after the last `USER_INPUT` AND after the last completed assistant reply) still
         * contains an `IN_PROGRESS` or non-outbox `PENDING` step.
         */
        public fun hasTrailingActiveStep(steps: List<CascadeStep>): Boolean =
            hasActiveTrailingStep(steps)

        /**
         * Detects Antigravity UI-control tools (`update_focus`, `update_steps`) whose raw payloads
         * drive live status/checklist state in Antigravity Web and must never render as chat cards
         * or noise rows (including legacy disk-cached steps).
         */
        public fun isInternalUiControlToolSummary(summary: String?): Boolean {
            val trimmed = summary?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase()
            if (lower == "update_focus" || lower == "update_steps" ||
                lower.startsWith("update_focus · ") || lower.startsWith("update_steps · ")
            ) {
                return true
            }
            if (lower.startsWith("focus · ")) return true
            if (lower.startsWith("steps · [") && (lower.contains("\"status\"") || lower.contains("\"title\""))) {
                return true
            }
            if (lower.startsWith("[{") && lower.contains("\"status\"") && lower.contains("\"title\"")) {
                return true
            }
            return false
        }

        private val BOILERPLATE_TOOL_ARG_KEYS: Set<String> = setOf(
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
            "action",
        )

        private val COMMAND_ARG_KEYS: Set<String> = setOf(
            "waitmsbeforeasync",
            "commandline",
            "bypasssandbox",
            "isdaemon",
            "notificationtimeoutseconds",
            "toolsummary",
        )

        private val FILE_ARG_KEYS: Set<String> = setOf(
            "path",
            "startline",
            "endline",
            "byteoffset",
            "overwrite",
            "append",
            "target",
            "replacement",
            "edits",
        )

        public fun sanitizeToolFallbackSummary(rawSummary: String?): String? {
            val trimmed = rawSummary?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val withoutTimestampTail = trimmed
                .substringBefore(" · Created At:")
                .substringBefore("\nCreated At:")
                .trim()
            if (withoutTimestampTail.isEmpty()) return null
            val lowerHead = withoutTimestampTail.lowercase()
            if (lowerHead.startsWith("created at:") &&
                (lowerHead.contains("completed at:") || lowerHead.endsWith("ok"))
            ) {
                return null
            }
            val parts = withoutTimestampTail.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                val allBoilerplate = parts.all { token ->
                    val lt = token.lowercase()
                    lt in BOILERPLATE_TOOL_ARG_KEYS ||
                        lt == "true" ||
                        lt == "false" ||
                        token.all { it.isDigit() }
                }
                if (allBoilerplate) {
                    val lowerParts = parts.map { it.lowercase() }
                    return when {
                        lowerParts.any { it in COMMAND_ARG_KEYS } -> "Ran command"
                        lowerParts.any { it in FILE_ARG_KEYS } -> "File operation"
                        else -> null
                    }
                }
            }
            return withoutTimestampTail
        }

        /**
         * Returns the terminal status (`.ERROR`, `.CANCELLED`, or `.DONE`) of the latest turn
         * (steps after the last `USER_INPUT`), ignoring trailing internal housekeeping steps.
         * A trailing `ERROR_MESSAGE`, `CANCELLED`, or completed assistant reply terminates execution
         * even if an earlier buried step (such as a `TASK_BOUNDARY`, thinking step, or pre-restart
         * tool step) still carries `IN_PROGRESS`.
         */
        public fun latestTurnTerminalStatus(steps: List<CascadeStep>): CortexStepStatus? {
            if (steps.isEmpty()) return null
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            val turnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
            val meaningfulTail = turnTail.filter { !it.isInternalHousekeepingStep }
            val lastMeaningful = meaningfulTail.lastOrNull() ?: return null
            if (lastMeaningful.isErrorMessageStep || lastMeaningful.status == CortexStepStatus.ERROR) {
                return CortexStepStatus.ERROR
            }
            if (lastMeaningful.status == CortexStepStatus.CANCELLED) {
                return CortexStepStatus.CANCELLED
            }
            if (meaningfulTail.any {
                    it.status == CortexStepStatus.WAITING ||
                        it.status == CortexStepStatus.BLOCKED
                }
            ) {
                return null
            }
            if ((lastMeaningful.type == CortexStepType.PLANNER_RESPONSE ||
                    lastMeaningful.type == CortexStepType.NOTIFY_USER) &&
                lastMeaningful.status == CortexStepStatus.DONE &&
                !lastMeaningful.plannerResponse?.response.isNullOrBlank()
            ) {
                return CortexStepStatus.DONE
            }
            if (hasActiveTrailingStep(steps)) {
                return null
            }
            return null
        }

        public fun hasTerminalTurnOutcome(steps: List<CascadeStep>): Boolean =
            latestTurnTerminalStatus(steps) != null

        /**
         * Returns `true` when [steps] contains a non-queued `USER_INPUT` step with no subsequent
         * non-housekeeping step (such as a reply, tool call, error, or cancellation).
         * Cached trajectories ending on an unanswered user prompt must never skip remote refresh
         * via the 0-RTT idle cache fast-path and must keep the loading indicator visible while
         * fetching the missing assistant turn.
         */
        public fun hasUnansweredLatestUserTurn(steps: List<CascadeStep>): Boolean {
            val lastUserIdx = steps.indexOfLast { it.type == CortexStepType.USER_INPUT }
            if (lastUserIdx < 0) return false
            val lastUser = steps[lastUserIdx]
            if (lastUser.isQueuedInOutbox ||
                lastUser.status == CortexStepStatus.ERROR ||
                lastUser.status == CortexStepStatus.CANCELLED
            ) {
                return false
            }
            return steps.subList(lastUserIdx + 1, steps.size).none { !it.isInternalHousekeepingStep }
        }

        /**
         * Returns `true` only when [errorStepIndex] is the latest renderable non-housekeeping step
         * in [steps] and represents an error step — i.e., this error actually terminated the active
         * turn. Earlier, superseded, or auto-retried errors (such as `API error (attempt 1)` followed
         * by a subsequent retry step or newer turn) return `false` so the UI can collapse them into
         * a subtle single-line gray disclosure row instead of a prominent red error card.
         */
        public fun isTerminalErrorStep(steps: List<CascadeStep>, errorStepIndex: Int): Boolean {
            val lastRenderable = steps.lastOrNull { it.hasRenderableChatContent } ?: return false
            return lastRenderable.stepIndex == errorStepIndex &&
                (lastRenderable.isErrorMessageStep || lastRenderable.status == CortexStepStatus.ERROR)
        }

        /**
         * Returns `true` only when [errorStepIndex] is the latest renderable non-housekeeping step
         * in [steps] and represents an error step, so only the trailing error card displays a Retry CTA.
         */
        public fun canRetryErrorStep(steps: List<CascadeStep>, errorStepIndex: Int): Boolean =
            isTerminalErrorStep(steps, errorStepIndex)

        /**
         * Resolves the retry prompt to send via `SendUserCascadeMessage` when retrying a terminated error turn:
         * - If the error occurred immediately after a `USER_INPUT` with no substantive agent work in between,
         *   re-sends the user's exact prompt so the model directly answers the failed turn.
         * - If the agent had already executed substantive steps/prose before failing mid-turn (or no user
         *   prompt exists), sends `"Continue"` so the agent resumes without restarting from scratch.
         */
        public fun resolveErrorTurnRetryPrompt(steps: List<CascadeStep>, errorStepIndex: Int): String {
            val errorPos = steps.indexOfLast { it.stepIndex == errorStepIndex }
            val searchLimit = if (errorPos >= 0) errorPos else steps.size
            val prefix = steps.subList(0, searchLimit)
            val lastUserIdx = prefix.indexOfLast { it.type == CortexStepType.USER_INPUT }
            if (lastUserIdx < 0) return "Continue"
            val userText = prefix[lastUserIdx].userInput?.trim().orEmpty()
            if (userText.isEmpty()) return "Continue"
            val between = prefix.subList(lastUserIdx + 1, prefix.size)
            val hasSubstantiveProgress = between.any { step ->
                if (step.isInternalHousekeepingStep || step.isErrorMessageStep) return@any false
                when (step.type) {
                    CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER ->
                        !step.plannerResponse?.response.isNullOrBlank()
                    CortexStepType.CODE_ACTION,
                    CortexStepType.RUN_COMMAND,
                    CortexStepType.VIEW_FILE,
                    CortexStepType.VIEW_CONTENT_CHUNK,
                    CortexStepType.SEARCH,
                    CortexStepType.LIST_DIRECTORY,
                    CortexStepType.SUBAGENT_INVOCATION,
                    CortexStepType.DYNAMIC_WORKFLOW,
                    CortexStepType.SWARM_BOARD,
                    CortexStepType.MCP_TOOL_CALL,
                    CortexStepType.BROWSER_SUBAGENT,
                    CortexStepType.READ_URL_CONTENT,
                    CortexStepType.GENERATE_IMAGE,
                    CortexStepType.GENERIC,
                    -> true
                    else -> step.isGenericToolStep || step.isUnrecognizedForwardStep
                }
            }
            return if (hasSubstantiveProgress) "Continue" else userText
        }
    }
}

public sealed interface CascadeDisplayItem {
    public val id: String

    /**
     * Returns `true` when this display item is the trailing item in the chat timeline and is
     * already rendering an active inline progress indicator (`<focus> Xs` or `Working… Xs`),
     * so the chat screen can suppress a redundant bottom `Working…` footer underneath it.
     *
     * A trailing [EvidenceGroup] while the session is still streaming stays merged in its live
     * running state across inter-step gaps (after a tool completes and before the next step or
     * prose reply arrives), preventing a jarring `Worked for Xs ›` + separate `Working…` split.
     */
    public fun isActivelyShowingInlineProgress(
        isTrailingItem: Boolean,
        isSessionStreaming: Boolean,
    ): Boolean = when (this) {
        is EvidenceGroup -> isTrailingItem && isSessionStreaming
        is Single -> isTrailingItem && isSessionStreaming &&
            (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
            (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING) &&
            !step.plannerResponse?.thinking.isNullOrBlank() &&
            step.plannerResponse?.response.isNullOrBlank()
    }

    public data class Single(public val step: CascadeStep) : CascadeDisplayItem {
        override val id: String get() = "${step.id}-${step.type.rawValue}"
    }

    public data class EvidenceGroup(
        override val id: String,
        public val steps: List<CascadeStep>,
        public val absorbedThinkingSeconds: Int = 0,
        public val startedAtEpochMs: Long = 0L,
        public val endedAtEpochMs: Long = 0L,
        public val latestFocus: String? = null,
        public val stepPlan: StepPlanPayload? = null,
        public val hasActiveWork: Boolean = false,
        public val cachedWorkedDurationSeconds: Int? = null,
    ) : CascadeDisplayItem {
        public val isRunningWork: Boolean
            get() = hasActiveWork || steps.any {
                it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING
            }

        public fun resolveWorkedDurationSeconds(): Int {
            cachedWorkedDurationSeconds?.takeIf { it > 0 }?.let { return it }
            return computeWorkedDurationSeconds(
                steps = steps,
                absorbedThinkingSeconds = absorbedThinkingSeconds,
                startedAtEpochMs = startedAtEpochMs,
                endedAtEpochMs = endedAtEpochMs,
            )
        }

        public fun formatWorkedDuration(overrideSeconds: Int? = null): String =
            formatDurationSeconds(overrideSeconds ?: resolveWorkedDurationSeconds())

        public companion object {
            public fun computeWorkedDurationSeconds(
                steps: List<CascadeStep>,
                absorbedThinkingSeconds: Int = 0,
                startedAtEpochMs: Long = 0L,
                endedAtEpochMs: Long = 0L,
            ): Int {
                var totalMs = 0L
                var stepThinkSec = 0L
                var firstValidTs = 0L
                var lastValidTs = 0L
                for (step in steps) {
                    totalMs += step.runCommand?.durationMs?.toLong() ?: 0L
                    stepThinkSec += (step.plannerResponse?.thinkingDurationSeconds ?: 0.0).toLong()
                    val ts = step.createdAtEpochMs
                    if (ts > 1_000_000_000_000L) {
                        if (firstValidTs == 0L) firstValidTs = ts
                        lastValidTs = ts
                    }
                }
                val sumSec = ((totalMs / 1000L) + stepThinkSec + absorbedThinkingSeconds.toLong()).toInt()
                val spanStart = if (startedAtEpochMs > 1_000_000_000_000L) startedAtEpochMs else firstValidTs
                val spanEnd = if (endedAtEpochMs > 1_000_000_000_000L) endedAtEpochMs else lastValidTs
                val timeDiffSec = if (spanStart > 0L && spanEnd > spanStart) {
                    ((spanEnd - spanStart) / 1000L).toInt().coerceAtLeast(0)
                } else 0
                return maxOf(1, maxOf(sumSec, timeDiffSec))
            }

            public fun formatDurationSeconds(seconds: Int): String {
                val s = maxOf(1, seconds)
                if (s < 60) return "${s}s"
                if (s < 3600) {
                    val mins = s / 60
                    val rem = s % 60
                    return if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
                }
                val hours = s / 3600
                val mins = (s % 3600) / 60
                return if (mins == 0) "${hours}h" else "${hours}h ${mins}m"
            }
        }
    }

    public companion object {
        private fun isThinkingOnlyPlannerStep(step: CascadeStep): Boolean {
            if (step.type != CortexStepType.PLANNER_RESPONSE && step.type != CortexStepType.NOTIFY_USER) {
                return false
            }
            if (step.isWaitingForUser || step.requestedInteraction != null || step.status == CortexStepStatus.ERROR) {
                return false
            }
            if (step.voiceSummary != null) return false
            val prose = step.plannerResponse?.response?.trim().orEmpty()
            return prose.isEmpty()
        }

        public fun buildDisplayItems(steps: List<CascadeStep>): List<CascadeDisplayItem> {
            val result = mutableListOf<CascadeDisplayItem>()
            val bufferSteps = mutableListOf<CascadeStep>()
            var bufferFirstIdx: Int? = null
            var bufferCascadeId: String? = null
            var bufferAbsorbedThinkingSec = 0
            var bufferStartMs = 0L
            var bufferEndMs = 0L
            var bufferFocus: String? = null
            var bufferStepPlan: StepPlanPayload? = null
            var bufferHasActiveWork = false
            var latestPlanGroupResultIdxInTurn: Int? = null

            fun recordMeta(step: CascadeStep, markActiveWork: Boolean = true) {
                if (bufferFirstIdx == null) bufferFirstIdx = step.stepIndex
                if (bufferCascadeId == null) bufferCascadeId = step.cascadeId
                val ts = step.createdAtEpochMs
                if (ts > 1_000_000_000_000L) {
                    if (bufferStartMs == 0L || ts < bufferStartMs) bufferStartMs = ts
                    if (ts > bufferEndMs) bufferEndMs = ts
                }
                if (markActiveWork && (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING)) {
                    bufferHasActiveWork = true
                }
            }

            fun resetBuffer() {
                bufferSteps.clear()
                bufferFirstIdx = null
                bufferCascadeId = null
                bufferAbsorbedThinkingSec = 0
                bufferStartMs = 0L
                bufferEndMs = 0L
                bufferFocus = null
                bufferStepPlan = null
                bufferHasActiveWork = false
            }

            fun flushBuffer() {
                val shouldEmit = bufferSteps.isNotEmpty() ||
                    (bufferStepPlan != null && bufferStepPlan!!.steps.isNotEmpty()) ||
                    bufferHasActiveWork
                if (!shouldEmit) {
                    resetBuffer()
                    return
                }
                val firstIdx = bufferFirstIdx ?: bufferSteps.firstOrNull()?.stepIndex ?: 0
                val cid = bufferCascadeId ?: bufferSteps.firstOrNull()?.cascadeId ?: "cas"
                val plan = bufferStepPlan?.takeIf { it.steps.isNotEmpty() }
                if (plan != null) {
                    latestPlanGroupResultIdxInTurn?.let { prevIdx ->
                        val prev = result.getOrNull(prevIdx) as? EvidenceGroup
                        if (prev != null && prev.stepPlan != null) {
                            result[prevIdx] = prev.copy(stepPlan = null)
                        }
                    }
                    latestPlanGroupResultIdxInTurn = result.size
                }
                val snapshotSteps = bufferSteps.toList()
                val cachedDurationSec = EvidenceGroup.computeWorkedDurationSeconds(
                    steps = snapshotSteps,
                    absorbedThinkingSeconds = bufferAbsorbedThinkingSec,
                    startedAtEpochMs = bufferStartMs,
                    endedAtEpochMs = bufferEndMs,
                )
                result.add(
                    EvidenceGroup(
                        id = "$cid-group-$firstIdx",
                        steps = snapshotSteps,
                        absorbedThinkingSeconds = bufferAbsorbedThinkingSec,
                        startedAtEpochMs = bufferStartMs,
                        endedAtEpochMs = bufferEndMs,
                        latestFocus = bufferFocus,
                        stepPlan = plan,
                        hasActiveWork = bufferHasActiveWork,
                        cachedWorkedDurationSeconds = cachedDurationSec,
                    )
                )
                resetBuffer()
            }

            for (rawStep in steps) {
                val step = rawStep.sanitizingLegacyCorruptedMcpStep()

                // Harvest Antigravity UI-control payloads (`update_focus`, `update_steps`) even though
                // their step type is `EPHEMERAL_MESSAGE` (`hasRenderableChatContent == false`).
                val focusText = step.focusUpdate?.trim()?.takeIf { it.isNotEmpty() }
                val planPayload = step.stepPlan?.takeIf { it.steps.isNotEmpty() }
                if (focusText != null || planPayload != null) {
                    recordMeta(step)
                    if (focusText != null) bufferFocus = focusText
                    if (planPayload != null) bufferStepPlan = planPayload
                    continue
                }

                if (!step.hasRenderableChatContent) continue

                if (step.type == CortexStepType.USER_INPUT) {
                    flushBuffer()
                    latestPlanGroupResultIdxInTurn = null
                    result.add(Single(step))
                } else if (isThinkingOnlyPlannerStep(step)) {
                    // Absorb intermediate thinking-only planner turns into the single WorkGroup:
                    // keeps total duration accurate while eliminating noisy `Thought for Xs` rows.
                    // Empty placeholder streaming steps (`thinking == null && response == ""`) do NOT
                    // synthesize an empty WorkGroup on their own so the clean `Working…` footer shows
                    // until thinking, focus, TODOs, or tool calls actually arrive.
                    val hasThinkingContent = !step.plannerResponse?.thinking.isNullOrBlank()
                    val thinkSec = step.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
                    val hasActiveStream = step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING
                    if (hasThinkingContent || thinkSec > 0 || bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferFocus != null) {
                        recordMeta(step, markActiveWork = hasThinkingContent || bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferFocus != null || !hasActiveStream)
                        if (thinkSec > 0) bufferAbsorbedThinkingSec += thinkSec
                    }
                } else if (step.type == CortexStepType.TASK_BOUNDARY) {
                    flushBuffer()
                    result.add(Single(step))
                } else if ((step.type.isGroupableEvidenceStep ||
                        step.isGenericToolStep ||
                        step.isUnrecognizedForwardStep) &&
                    !step.isWaitingForUser &&
                    step.requestedInteraction == null
                ) {
                    recordMeta(step)
                    bufferSteps.add(step)
                } else {
                    // For a prose reply (`PLANNER_RESPONSE` / `NOTIFY_USER` with response text),
                    // roll its thinking duration into the preceding WorkGroup before flushing
                    // (do not overwrite `bufferEndMs` with the prose reply's timestamp, since a
                    // reply can arrive minutes after a single command with its own `durationMs`).
                    if ((step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
                        (bufferSteps.isNotEmpty() || bufferStepPlan != null || bufferHasActiveWork)
                    ) {
                        val thinkSec = step.plannerResponse?.thinkingDurationSeconds?.toInt() ?: 0
                        if (thinkSec > 0) bufferAbsorbedThinkingSec += thinkSec
                    }
                    flushBuffer()
                    result.add(Single(step))
                }
            }
            flushBuffer()
            return result
        }
    }
}

/**
 * Corner-radius position of an individual flattened step row inside an expanded [CascadeDisplayItem.EvidenceGroup].
 */
public enum class EvidenceRowPosition {
    ONLY,
    FIRST,
    MIDDLE,
    LAST,
}

/**
 * Flat, viewport-virtualizable chat timeline row projected from [CascadeDisplayItem]s and
 * `expandedEvidenceGroupIds`. Expanding a work group with hundreds of tool steps emits one
 * [EvidenceGroupHeader] plus individual top-level [EvidenceStepRow] items so `LazyColumn` /
 * `LazyVStack` only materialize the ~15–20 visible rows in the viewport.
 */
public sealed interface CascadeTimelineRow {
    public val id: String

    public data class SingleStep(
        public val step: CascadeStep,
        public val isTrailingItem: Boolean,
    ) : CascadeTimelineRow {
        override val id: String get() = "${step.id}-${step.type.rawValue}"
    }

    public data class EvidenceGroupHeader(
        public val group: CascadeDisplayItem.EvidenceGroup,
        public val isExpanded: Boolean,
        public val isTrailingItem: Boolean,
    ) : CascadeTimelineRow {
        override val id: String get() = group.id
    }

    public data class EvidenceStepRow(
        public val groupId: String,
        public val step: CascadeStep,
        public val position: EvidenceRowPosition,
    ) : CascadeTimelineRow {
        override val id: String get() = "$groupId-step-${step.id}"
    }

    public companion object {
        public fun flatten(
            items: List<CascadeDisplayItem>,
            expandedEvidenceGroupIds: Set<String>,
            trailingDisplayItemId: String? = items.lastOrNull()?.id,
        ): List<CascadeTimelineRow> {
            val out = ArrayList<CascadeTimelineRow>(items.size)
            for (item in items) {
                val isTrailing = item.id == trailingDisplayItemId
                when (item) {
                    is CascadeDisplayItem.Single -> {
                        out.add(SingleStep(step = item.step, isTrailingItem = isTrailing))
                    }

                    is CascadeDisplayItem.EvidenceGroup -> {
                        val isExpanded = item.id in expandedEvidenceGroupIds && item.steps.isNotEmpty()
                        out.add(
                            EvidenceGroupHeader(
                                group = item,
                                isExpanded = isExpanded,
                                isTrailingItem = isTrailing,
                            )
                        )
                        if (isExpanded) {
                            val total = item.steps.size
                            for (idx in 0 until total) {
                                val pos = when {
                                    total == 1 -> EvidenceRowPosition.ONLY
                                    idx == 0 -> EvidenceRowPosition.FIRST
                                    idx == total - 1 -> EvidenceRowPosition.LAST
                                    else -> EvidenceRowPosition.MIDDLE
                                }
                                out.add(
                                    EvidenceStepRow(
                                        groupId = item.id,
                                        step = item.steps[idx],
                                        position = pos,
                                    )
                                )
                            }
                        }
                    }
                }
            }
            return out
        }
    }
}

/**
 * Shared title placeholder detection and step-based title derivation so dormant/unhydrated server
 * conversations show a truthful loading state instead of `"New Conversation"` until hydrated.
 */
public object CascadeSummaryTitleResolver {
    public const val PLACEHOLDER_TITLE: String = "New Conversation"
    public const val UNTITLED_FALLBACK: String = "Untitled conversation"

    public fun isPlaceholderTitle(title: String?): Boolean {
        val trimmed = title?.trim().orEmpty()
        return trimmed.isEmpty() || trimmed.equals(PLACEHOLDER_TITLE, ignoreCase = true)
    }

    public fun cleanSingleLine(raw: String?): String? {
        val collapsed = raw
            ?.replace('\r', ' ')
            ?.replace('\n', ' ')
            ?.split(' ', '\t')
            ?.filter { it.isNotEmpty() }
            ?.joinToString(" ")
            ?.trim()
        return collapsed?.takeIf { it.isNotEmpty() }
    }

    public fun truncateTitle(text: String, maxLength: Int = 64): String {
        val trimmed = text.trim()
        if (trimmed.length <= maxLength) return trimmed
        return trimmed.take((maxLength - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    /**
     * Derives a concise, single-line human-readable conversation title from trajectory [steps]:
     * 1. First non-empty `USER_INPUT` prompt,
     * 2. First non-empty `TASK_BOUNDARY` task name,
     * 3. First meaningful line of a `PLANNER_RESPONSE` / `NOTIFY_USER` reply.
     */
    public fun deriveTitleFromSteps(steps: List<CascadeStep>, maxLength: Int = 64): String? {
        val firstPrompt = steps.firstOrNull { it.type == CortexStepType.USER_INPUT }
            ?.userInput
            ?.let(::cleanSingleLine)
        if (!firstPrompt.isNullOrEmpty()) return truncateTitle(firstPrompt, maxLength)

        val firstTaskName = steps.firstOrNull { it.type == CortexStepType.TASK_BOUNDARY }
            ?.taskBoundary
            ?.taskName
            ?.let(::cleanSingleLine)
        if (!firstTaskName.isNullOrEmpty()) return truncateTitle(firstTaskName, maxLength)

        val firstReply = steps.firstOrNull {
            it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER
        }?.plannerResponse?.response
            ?.lineSequence()
            ?.map { it.trim().trimStart('#', '*', '-', '>', ' ') }
            ?.firstOrNull { it.isNotEmpty() }
            ?.let(::cleanSingleLine)
        if (!firstReply.isNullOrEmpty()) return truncateTitle(firstReply, maxLength)

        return null
    }
}

@Serializable
public data class CascadeSummary(
    public val cascadeId: String,
    public val title: String,
    public val projectSlug: String = "ledger-svc",
    public val workspaceUri: String,
    public val branchName: String = "main",
    public val status: CortexStepStatus,
    public val stepCount: Int,
    public val currentStepIndex: Int = 1,
    public val totalSteps: Int = 7,
    public val updatedAtEpochMs: Long = 0L,
    public val relativeTimeLabel: String = "now",
    public val statusSubtitle: String = status.displayBadgeText,
    public val isPinned: Boolean = false,
    public val isArchived: Boolean = false,
    public val isUnread: Boolean = false,
    public val modelLabel: String = "Gemini 3.1 Pro",
    public val pendingInteractionTitle: String? = null,
    public val lastMessagePreview: String? = null,
    public val totalAdditions: Int = 0,
    public val totalDeletions: Int = 0,
    public val isCloud: Boolean = AntigravityCloudDetector.isCloudWorkspaceUri(workspaceUri, cascadeId),
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val originInstanceUuid: String? = null,
    public val originHostName: String? = null,
    public val lastUserViewTimeEpochMs: Long? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val hasResolvedTitle: Boolean = !CascadeSummaryTitleResolver.isPlaceholderTitle(title),
    public val trajectoryId: String? = null,
    public val pendingWaitingSteps: List<CascadeStep> = emptyList(),
    public val blockedSubagentCount: Int = 0,
    @Transient public val hasAuthoritativeAnnotations: Boolean = false,
) {
    public val id: String get() = cascadeId

    public val needsTitleHydration: Boolean
        get() = !hasResolvedTitle || CascadeSummaryTitleResolver.isPlaceholderTitle(title)
}

public object WaitingInteractionPreviewFormatter {
    public fun formatPreview(step: CascadeStep, includeSubagentRole: Boolean = true): String? {
        val req = step.effectiveRequestedInteraction ?: step.requestedInteraction
        val base = when {
            !step.runCommand?.proposedCommandLine.isNullOrBlank() -> step.runCommand?.proposedCommandLine?.trim()
            !step.runCommand?.commandLine.isNullOrBlank() -> step.runCommand?.commandLine?.trim()
            !req?.runCommand?.proposedCommandLine.isNullOrBlank() -> req?.runCommand?.proposedCommandLine?.trim()
            !req?.askQuestion?.question.isNullOrBlank() -> req?.askQuestion?.question?.trim()
            req?.permission != null -> {
                val perm = req.permission
                val lowerAction = perm.action.trim().lowercase()
                val desc = perm.actionDescription?.trim()?.takeIf { it.isNotEmpty() }
                val pattern = perm.suggestedPersistPattern?.trim()?.takeIf { it.isNotEmpty() }
                val target = perm.target.trim().takeIf { it.isNotEmpty() && it != "*" }
                when {
                    lowerAction == "execute_url" -> {
                        val hostOrUrl = pattern ?: target ?: perm.reason?.trim()
                        val headline = desc ?: "Allow executing actions on this URL?"
                        if (!hostOrUrl.isNullOrEmpty()) "$headline ($hostOrUrl)" else headline
                    }
                    desc != null && target != null -> "$desc · $target"
                    desc != null -> desc
                    target != null -> "${perm.action}($target)"
                    else -> perm.action
                }
            }
            !req?.executeUrl?.url.isNullOrBlank() -> {
                val domain = req?.executeUrl?.domain?.trim()?.takeIf { it.isNotEmpty() }
                domain?.let { "Allow executing actions on $it" } ?: req?.executeUrl?.url?.trim()
            }
            !req?.filePermission?.absolutePathUri.isNullOrBlank() -> req?.filePermission?.absolutePathUri?.trim()
            !req?.mcpToolName.isNullOrBlank() -> req?.mcpToolName?.trim()
            !req?.rawSummary.isNullOrBlank() -> req?.rawSummary?.trim()
            !step.fallbackSummary.isNullOrBlank() -> step.fallbackSummary?.trim()
            else -> null
        } ?: return null

        val role = if (includeSubagentRole) step.subagentRole?.trim()?.takeIf { it.isNotEmpty() } else null
        return if (role != null) "$role · $base" else base
    }
}

internal fun lastPathComponent(rawUri: String): String {
    val clean = ResolvedEmbedResource.normalizePath(rawUri).trimEnd('/')
    val slash = clean.lastIndexOf('/')
    return if (slash >= 0) clean.substring(slash + 1) else clean
}
