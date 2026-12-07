package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOption
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ThinkingEffortLevel
import kotlin.math.max

/**
 * Binary Protobuf encoder/decoder & streaming frame parser for direct 1-hop Google OnePlatform
 * `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/<Method>`
 * RPCs, matching Chrome Remote Control's `RemoteAgents` (`Mc2QKe`) wire format.
 *
 * Covers:
 * - Cloud conversations & projects: `ListConversations`, `ListProjects`, `CreateProject`,
 *   `ListAvailableResources`, `UpsertConversationConfig`, `DeleteConversation`
 * - Cloud automations (Remote Triggers): `ListTriggers`, `CreateTrigger`, `UpdateTrigger`,
 *   `RunTrigger`, `DeleteTrigger`
 * - Cloud messaging, interactions & streaming: `EnsureEnvironment`, `StartCascade`,
 *   `SendUserCascadeMessage`, `HandleCascadeUserInteraction`, `CancelCascade`,
 *   `StreamAgentStateUpdates` + incremental `PbStreamParser`
 */
public object DirectOnePlatformCodec {

    public const val CLOUD_TRIGGER_ID_PREFIX: String = "cloud:"
    public const val CLOUD_TRIGGER_ORIGIN_UUID: String = "cloud:aicode"
    public const val STANDALONE_PROJECT_ID: String = "outside-of-project"

    public fun isCloudTriggerAutomationId(automationId: String, originInstanceUuid: String? = null): Boolean =
        originInstanceUuid == CLOUD_TRIGGER_ORIGIN_UUID || automationId.startsWith(CLOUD_TRIGGER_ID_PREFIX)

    public fun stripCloudTriggerPrefix(automationId: String): String =
        if (automationId.startsWith(CLOUD_TRIGGER_ID_PREFIX)) {
            automationId.removePrefix(CLOUD_TRIGGER_ID_PREFIX)
        } else {
            automationId
        }

    // MARK: - Protobuf Wire Builder Primitives

    internal class ProtoWriter {
        private val chunks = ArrayList<ByteArray>(16)
        private var totalSize = 0

        fun writeTag(fieldNumber: Int, wireType: Int) {
            val raw = ((fieldNumber.toULong() shl 3) or (wireType.toULong() and 0x07UL))
            append(ProtobufStepCodec.encodeVarint(raw))
        }

        fun writeVarintField(fieldNumber: Int, value: ULong, writeIfZero: Boolean = false) {
            if (value == 0UL && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value))
        }

        fun writeInt32Field(fieldNumber: Int, value: Int, writeIfZero: Boolean = false) {
            if (value == 0 && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value.toLong().toULong()))
        }

        fun writeInt64Field(fieldNumber: Int, value: Long, writeIfZero: Boolean = false) {
            if (value == 0L && !writeIfZero) return
            writeTag(fieldNumber, 0)
            append(ProtobufStepCodec.encodeVarint(value.toULong()))
        }

        fun writeBoolField(fieldNumber: Int, value: Boolean, writeIfFalse: Boolean = false) {
            if (!value && !writeIfFalse) return
            writeTag(fieldNumber, 0)
            append(byteArrayOf(if (value) 1 else 0))
        }

        fun writeStringField(fieldNumber: Int, value: String?, writeIfEmpty: Boolean = false) {
            val s = value ?: return
            if (s.isEmpty() && !writeIfEmpty) return
            val bytes = s.encodeToByteArray()
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(bytes.size.toULong()))
            append(bytes)
        }

        fun writeBytesField(fieldNumber: Int, value: ByteArray?, writeIfEmpty: Boolean = false) {
            val bytes = value ?: return
            if (bytes.isEmpty() && !writeIfEmpty) return
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(bytes.size.toULong()))
            append(bytes)
        }

        fun writeMessageField(fieldNumber: Int, payload: ByteArray, writeIfEmpty: Boolean = false) {
            if (payload.isEmpty() && !writeIfEmpty) return
            writeTag(fieldNumber, 2)
            append(ProtobufStepCodec.encodeVarint(payload.size.toULong()))
            append(payload)
        }

        fun writeTimestampField(fieldNumber: Int, epochMs: Long) {
            if (epochMs <= 0L) return
            val secs = epochMs / 1000L
            val nanos = ((epochMs % 1000L) * 1_000_000L).toInt()
            val sub = ProtoWriter().apply {
                writeInt64Field(1, secs)
                writeInt32Field(2, nanos)
            }.toByteArray()
            writeMessageField(fieldNumber, sub)
        }

        private fun append(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            chunks.add(bytes)
            totalSize += bytes.size
        }

        fun toByteArray(): ByteArray {
            if (totalSize == 0) return ByteArray(0)
            val out = ByteArray(totalSize)
            var pos = 0
            for (c in chunks) {
                c.copyInto(out, pos)
                pos += c.size
            }
            return out
        }
    }

    private class Reader(private val data: ByteArray) {
        private val offsetRef = IntArray(1)

        val hasRemaining: Boolean get() = offsetRef[0] < data.size

        fun readTag(): Pair<Int, Int>? {
            val raw = ProtobufStepCodec.readVarint(data, offsetRef) ?: return null
            return (raw shr 3).toInt() to (raw and 0x07UL).toInt()
        }

        fun readVarint(): ULong? = ProtobufStepCodec.readVarint(data, offsetRef)

        fun readLengthDelimited(): ByteArray? {
            val len = readVarint()?.toInt() ?: return null
            if (len < 0 || offsetRef[0] + len > data.size) {
                offsetRef[0] = data.size
                return null
            }
            val slice = data.copyOfRange(offsetRef[0], offsetRef[0] + len)
            offsetRef[0] += len
            return slice
        }

        fun readString(): String? = readLengthDelimited()?.decodeToString()

        fun readFloat(): Float? {
            if (offsetRef[0] + 4 > data.size) {
                offsetRef[0] = data.size
                return null
            }
            val i = offsetRef[0]
            val bits = (data[i].toInt() and 0xFF) or
                ((data[i + 1].toInt() and 0xFF) shl 8) or
                ((data[i + 2].toInt() and 0xFF) shl 16) or
                ((data[i + 3].toInt() and 0xFF) shl 24)
            offsetRef[0] += 4
            return Float.fromBits(bits)
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> offsetRef[0] = minOf(data.size, offsetRef[0] + 8)
                2 -> {
                    val len = readVarint()?.toInt() ?: (data.size - offsetRef[0])
                    offsetRef[0] = minOf(data.size, offsetRef[0] + max(0, len))
                }
                5 -> offsetRef[0] = minOf(data.size, offsetRef[0] + 4)
                else -> offsetRef[0] = data.size
            }
        }
    }

    private fun decodeTimestampEpochMs(data: ByteArray): Long? {
        val r = Reader(data)
        var secs: Long? = null
        var nanos = 0L
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> secs = r.readVarint()?.toLong()
                field == 2 && wire == 0 -> nanos = r.readVarint()?.toLong() ?: 0L
                else -> r.skipField(wire)
            }
        }
        val s = secs ?: return null
        if (s <= 946_684_800L) return null
        return s * 1000L + nanos / 1_000_000L
    }

    // MARK: - Enum Wire Mappers

    public fun permissionPresetEnumNumber(preset: AgentPermissionPreset?): Int = when (preset) {
        AgentPermissionPreset.DEFAULT_POLICY -> 1
        AgentPermissionPreset.REQUEST_REVIEW -> 2
        AgentPermissionPreset.TURBO -> 3
        AgentPermissionPreset.AUTO -> 6
        AgentPermissionPreset.INHERIT_GLOBAL, null -> 0
    }

    public fun permissionScopeEnumNumber(scope: String): Int {
        val upper = scope.uppercase()
        return when {
            upper.contains("UNSPECIFIED") -> 0
            upper.contains("ONCE") -> 1
            upper.contains("CONVERSATION") || upper.contains("TURN") -> 2
            upper.contains("WORKSPACE") -> 3
            upper.contains("GLOBAL") || upper.contains("ALWAYS") -> 4
            upper.contains("PROJECT") -> 5
            else -> 1
        }
    }

    // MARK: - 1. Cloud Conversations (`ListConversations`)

    public data class DirectCloudConversationsPage(
        public val summaries: List<CascadeSummary>,
        public val nextPageToken: String,
    )

    public fun encodeListConversationsRequest(
        pageSize: Int = 100,
        pageToken: String? = null,
        projectId: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, pageToken)
        writeInt32Field(2, pageSize)
        writeStringField(4, projectId)
    }.toByteArray()

    public fun decodeListConversationsResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        nowEpochMs: Long = currentTimeMillis(),
    ): DirectCloudConversationsPage {
        val r = Reader(data)
        val summaries = mutableListOf<CascadeSummary>()
        var nextPageToken = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    decodeConversationSummary(sub, cloudProjectsById, nowEpochMs)?.let { summaries.add(it) }
                }
                field == 2 && wire == 2 -> {
                    nextPageToken = r.readString().orEmpty()
                }
                else -> r.skipField(wire)
            }
        }
        return DirectCloudConversationsPage(
            summaries = summaries,
            nextPageToken = nextPageToken,
        )
    }

    private fun decodeConversationSummary(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace>,
        nowEpochMs: Long,
    ): CascadeSummary? {
        val r = Reader(data)
        var summaryText = ""
        var stepCount = 0
        var lastModifiedMs: Long? = null
        var createdMs: Long? = null
        var trajectoryId = ""
        var rawRunStatus = 0
        var hasWaitingSteps = false
        var primaryWorkspaceUri = ""
        var branchName: String? = null
        var annotTitle: String? = null
        var isArchived = false
        var isPinned = false
        var markedAsUnread = false
        var lastUserViewTimeMs: Long? = null
        var annotProjectId: String? = null
        var metaProjectId: String? = null
        var killed = false
        var lastUserInputStepIndex = 0

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> summaryText = r.readString().orEmpty().trim()
                field == 2 && wire == 0 -> stepCount = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    lastModifiedMs = decodeTimestampEpochMs(sub)
                }
                field == 4 && wire == 2 -> trajectoryId = r.readString().orEmpty().trim()
                field == 5 && wire == 0 -> rawRunStatus = r.readVarint()?.toInt() ?: 0
                field == 7 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    createdMs = decodeTimestampEpochMs(sub)
                }
                field == 8 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    if (sub.isNotEmpty()) hasWaitingSteps = true
                }
                field == 9 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val (wsUri, wsBranch) = decodeWorkspaceProto(sub)
                    if (primaryWorkspaceUri.isEmpty() && wsUri.isNotEmpty()) {
                        primaryWorkspaceUri = wsUri
                    }
                    if (branchName == null && !wsBranch.isNullOrEmpty()) {
                        branchName = wsBranch
                    }
                }
                field == 15 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val ar = Reader(sub)
                    while (ar.hasRemaining) {
                        val (af, aw) = ar.readTag() ?: break
                        when {
                            af == 1 && aw == 2 -> {
                                val t = ar.readString()?.trim()
                                if (!t.isNullOrEmpty()) annotTitle = t
                            }
                            af == 4 && aw == 0 -> isArchived = (ar.readVarint() ?: 0UL) != 0UL
                            af == 7 && aw == 2 -> {
                                val ts = ar.readLengthDelimited() ?: break
                                lastUserViewTimeMs = decodeTimestampEpochMs(ts)
                            }
                            af == 8 && aw == 0 -> markedAsUnread = (ar.readVarint() ?: 0UL) != 0UL
                            af == 12 && aw == 0 -> isPinned = (ar.readVarint() ?: 0UL) != 0UL
                            af == 23 && aw == 2 -> {
                                val p = ar.readString()?.trim()
                                if (!p.isNullOrEmpty()) annotProjectId = p
                            }
                            else -> ar.skipField(aw)
                        }
                    }
                }
                field == 16 && wire == 0 -> lastUserInputStepIndex = r.readVarint()?.toInt() ?: 0
                field == 17 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val mr = Reader(sub)
                    while (mr.hasRemaining) {
                        val (mf, mw) = mr.readTag() ?: break
                        when {
                            mf == 1 && mw == 2 -> {
                                val wsBytes = mr.readLengthDelimited() ?: break
                                val (wsUri, wsBranch) = decodeWorkspaceProto(wsBytes)
                                if (primaryWorkspaceUri.isEmpty() && wsUri.isNotEmpty()) {
                                    primaryWorkspaceUri = wsUri
                                }
                                if (branchName == null && !wsBranch.isNullOrEmpty()) {
                                    branchName = wsBranch
                                }
                            }
                            mf == 2 && mw == 2 -> {
                                val ts = mr.readLengthDelimited() ?: break
                                if (createdMs == null) createdMs = decodeTimestampEpochMs(ts)
                            }
                            mf == 7 && mw == 2 -> {
                                val uri = mr.readString()?.trim().orEmpty()
                                if (primaryWorkspaceUri.isEmpty() && uri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(uri)) {
                                    primaryWorkspaceUri = uri
                                }
                            }
                            mf == 18 && mw == 2 -> {
                                val p = mr.readString()?.trim()
                                if (!p.isNullOrEmpty()) metaProjectId = p
                            }
                            else -> mr.skipField(mw)
                        }
                    }
                }
                field == 23 && wire == 0 -> killed = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }

        if (trajectoryId.isEmpty()) return null
        if (killed && rawRunStatus == 0) return null

        val effectiveStepCount = max(stepCount, if (lastUserInputStepIndex > 0) lastUserInputStepIndex + 1 else 0)
        val rawProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(annotProjectId)
            ?: AntigravityCloudDetector.nonSentinelCloudProjectId(metaProjectId)
        val matchedProject = resolveCloudProject(
            cloudProjectId = rawProjectId,
            workspaceUri = primaryWorkspaceUri,
            cloudProjectsById = cloudProjectsById,
        )

        val effectiveWorkspaceUri = matchedProject?.workspaceUri
            ?: primaryWorkspaceUri
                .takeIf { it.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(it) && !AntigravityCloudDetector.isPlaygroundScratchUri(it) }
                ?.let { AntigravityCloudDetector.normalizeWorkspaceUri(it, isCloud = true) }
                ?.takeUnless { AntigravityCloudDetector.isSyntheticUuidCloudUri(it) }
            ?: ""

        val effectiveProjectSlug = matchedProject?.name
            ?: effectiveWorkspaceUri.takeIf { it.isNotEmpty() }?.let { uri ->
                AntigravityCloudDetector.extractCloudLocationLabel(uri)
                    ?.takeUnless { AntigravityCloudDetector.isStandardHyphenatedUuid(it) }
                    ?: uri.substringAfterLast('/').takeIf {
                        it.isNotEmpty() &&
                            !AntigravityCloudDetector.isNoProjectSlug(it) &&
                            !AntigravityCloudDetector.isStandardHyphenatedUuid(it)
                    }
            }
            ?: AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        val isUnassigned = matchedProject == null &&
            rawProjectId == null &&
            AntigravityCloudDetector.isNoProjectSlug(effectiveProjectSlug)

        val chosenTitle = annotTitle?.takeIf { it.isNotEmpty() }
            ?: summaryText.takeIf { it.isNotEmpty() }
        val hasResolvedTitle = !chosenTitle.isNullOrEmpty()
        val displayTitle = chosenTitle ?: "Cloud Task ${trajectoryId.substringAfterLast('/').take(8)}"

        val status = when {
            hasWaitingSteps -> CortexStepStatus.WAITING
            rawRunStatus == 2 || rawRunStatus == 4 -> CortexStepStatus.IN_PROGRESS
            rawRunStatus == 3 -> CortexStepStatus.CANCELLED
            rawRunStatus == 1 -> CortexStepStatus.DONE
            else -> if (effectiveStepCount > 0) CortexStepStatus.DONE else CortexStepStatus.UNSPECIFIED
        }

        val updatedMs = lastModifiedMs ?: createdMs ?: nowEpochMs
        val isUnread = when {
            status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING -> false
            markedAsUnread || status == CortexStepStatus.WAITING -> true
            lastUserViewTimeMs != null -> (updatedMs - lastUserViewTimeMs) > 500L
            else -> false
        }

        val statusSubtitle = when {
            status == CortexStepStatus.IN_PROGRESS || status == CortexStepStatus.PENDING -> "Running"
            status == CortexStepStatus.WAITING || status == CortexStepStatus.BLOCKED -> "Waiting for approval"
            status == CortexStepStatus.ERROR -> "Needs attention"
            status == CortexStepStatus.CANCELLED -> "Cancelled"
            isUnread -> "Unread"
            effectiveStepCount > 0 -> "$effectiveStepCount steps"
            else -> "Idle"
        }

        return CascadeSummary(
            cascadeId = trajectoryId,
            title = displayTitle,
            workspaceUri = if (isUnassigned) "" else effectiveWorkspaceUri,
            projectSlug = effectiveProjectSlug,
            branchName = if (isUnassigned) "" else (branchName ?: matchedProject?.activeBranch ?: "main"),
            stepCount = effectiveStepCount,
            status = status,
            updatedAtEpochMs = updatedMs,
            relativeTimeLabel = formatRelativeTimeLabel(updatedMs, nowEpochMs),
            statusSubtitle = statusSubtitle,
            isPinned = isPinned,
            isArchived = isArchived,
            isUnread = isUnread,
            currentStepIndex = max(1, effectiveStepCount),
            totalSteps = max(1, effectiveStepCount),
            isCloud = true,
            cloudProjectId = if (isUnassigned) null else (matchedProject?.cloudProjectId ?: matchedProject?.id ?: rawProjectId),
            originInstanceUuid = null,
            originHostName = "Antigravity",
            hasResolvedTitle = hasResolvedTitle,
            lastUserViewTimeEpochMs = lastUserViewTimeMs,
            hasAuthoritativeAnnotations = true,
        )
    }

    private fun decodeWorkspaceProto(data: ByteArray): Pair<String, String?> {
        val r = Reader(data)
        var folderUri = ""
        var gitRootUri = ""
        var branch: String? = null
        while (r.hasRemaining) {
            val (f, w) = r.readTag() ?: break
            when {
                f == 1 && w == 2 -> folderUri = r.readString().orEmpty().trim()
                f == 2 && w == 2 -> gitRootUri = r.readString().orEmpty().trim()
                f == 4 && w == 2 -> branch = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(w)
            }
        }
        val bestUri = folderUri.ifEmpty { gitRootUri }
        return bestUri to branch
    }

    private fun resolveCloudProject(
        cloudProjectId: String?,
        workspaceUri: String,
        cloudProjectsById: Map<String, ProjectWorkspace>,
    ): ProjectWorkspace? {
        if (cloudProjectsById.isEmpty()) return null
        val namedProjects = cloudProjectsById.values.filter { !it.isNoProject }
        if (namedProjects.isEmpty()) return null
        val sanitizedProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(cloudProjectId)
        if (!sanitizedProjectId.isNullOrEmpty()) {
            cloudProjectsById[sanitizedProjectId]?.takeIf { !it.isNoProject }?.let { return it }
            val norm = sanitizedProjectId.removePrefix("projects/").lowercase()
            namedProjects.firstOrNull { cp ->
                val cid = (cp.cloudProjectId ?: cp.id).removePrefix("projects/").lowercase()
                cid == norm || cp.id.removePrefix("projects/").lowercase() == norm
            }?.let { return it }
        }
        if (workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(workspaceUri)) {
            namedProjects.firstOrNull {
                it.workspaceUri.equals(workspaceUri, ignoreCase = true)
            }?.let { return it }
            val label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri)
            if (!label.isNullOrEmpty()) {
                namedProjects.firstOrNull { cp ->
                    cp.name.equals(label, ignoreCase = true) ||
                        AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri).equals(label, ignoreCase = true)
                }?.let { return it }
            }
        }
        return null
    }

    // MARK: - 2. Cloud Projects & Resources (`ListProjects`, `CreateProject`, `ListAvailableResources`)

    public fun encodeListProjectsRequest(): ByteArray = ByteArray(0)

    public fun decodeListProjectsResponse(data: ByteArray): List<ProjectWorkspace> {
        val r = Reader(data)
        val projects = mutableListOf<ProjectWorkspace>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                decodeProjectProto(sub)?.let { projects.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return projects
    }

    public fun decodeCreateProjectResponse(data: ByteArray): ProjectWorkspace? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                return decodeProjectProto(sub)
            } else {
                r.skipField(wire)
            }
        }
        return null
    }

    public fun encodeCreateProjectRequest(
        projectId: String,
        title: String,
        setupScript: String = "",
        githubRepoFullName: String? = null,
        driveLinks: List<String> = emptyList(),
    ): ByteArray {
        val projectBytes = ProtoWriter().apply {
            writeStringField(1, projectId)
            writeStringField(2, title)
            if (!githubRepoFullName.isNullOrBlank()) {
                val res = ProtoWriter().apply {
                    writeStringField(1, "github")
                    writeStringField(2, githubRepoFullName.trim())
                    writeStringField(3, githubRepoFullName.trim())
                }.toByteArray()
                writeMessageField(5, res)
            }
            for (link in driveLinks) {
                val trimmed = link.trim()
                if (trimmed.isEmpty()) continue
                val res = ProtoWriter().apply {
                    writeStringField(1, "google_drive")
                    writeStringField(2, trimmed)
                    writeStringField(3, trimmed)
                    writeStringField(4, trimmed)
                }.toByteArray()
                writeMessageField(5, res)
            }
            writeStringField(7, setupScript.trim().takeIf { it.isNotEmpty() })
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, projectBytes)
            writeStringField(2, projectId)
        }.toByteArray()
    }

    public fun encodeListAvailableResourcesRequest(resourceType: String = "github"): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, resourceType)
        }.toByteArray()

    public fun decodeListAvailableResourcesResponse(data: ByteArray): List<GitHubRepoItem> {
        val r = Reader(data)
        val repos = mutableListOf<GitHubRepoItem>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                decodeProjectResourceAsRepo(sub)?.let { repos.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return repos
    }

    private fun decodeProjectProto(data: ByteArray): ProjectWorkspace? {
        val r = Reader(data)
        var projectId = ""
        var title = ""
        var archived = false
        var repoDisplay: String? = null
        var defaultBranch = "main"

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> projectId = r.readString().orEmpty().trim()
                field == 2 && wire == 2 -> title = r.readString().orEmpty().trim()
                field == 4 && wire == 0 -> archived = (r.readVarint() ?: 0UL) != 0UL
                field == 5 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val (resName, resBranch) = decodeProjectResourceLabel(sub)
                    if (repoDisplay == null && !resName.isNullOrEmpty()) {
                        repoDisplay = resName
                    }
                    if (!resBranch.isNullOrEmpty()) {
                        defaultBranch = resBranch
                    }
                }
                else -> r.skipField(wire)
            }
        }
        if (projectId.isEmpty() || archived || AntigravityCloudDetector.isNoProjectSlug(projectId)) return null
        if (repoDisplay.isNullOrEmpty() && title.isNotEmpty() && AntigravityCloudDetector.isNoProjectSlug(title)) {
            return null
        }
        val displayName = title.ifEmpty { repoDisplay?.substringAfterLast('/') ?: projectId }
        if (AntigravityCloudDetector.isNoProjectSlug(displayName)) return null
        val slug = repoDisplay ?: projectId
        val workspaceUri = "cloud://$slug"
        return ProjectWorkspace(
            id = projectId,
            name = displayName,
            pathDisplay = workspaceUri,
            workspaceUri = workspaceUri,
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            activeBranch = defaultBranch,
            cloudProjectId = projectId,
            originInstanceUuid = null,
        )
    }

    private fun decodeProjectResourceLabel(data: ByteArray): Pair<String?, String?> {
        val r = Reader(data)
        var resourceId = ""
        var displayName = ""
        var url = ""
        var defaultBranch: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 2 && wire == 2 -> resourceId = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 4 && wire == 2 -> url = r.readString().orEmpty().trim()
                field == 13 && wire == 2 -> defaultBranch = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(wire)
            }
        }
        val raw = displayName.ifEmpty { resourceId }.ifEmpty { url }
        if (raw.isEmpty()) return null to defaultBranch
        val cleaned = raw
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("cloud://")
            .trim('/')
            .removeSuffix(".git")
        return cleaned.takeIf { it.isNotEmpty() } to defaultBranch
    }

    private fun decodeProjectResourceAsRepo(data: ByteArray): GitHubRepoItem? {
        val r = Reader(data)
        var resourceId = ""
        var displayName = ""
        var visibility = 0
        var defaultBranch = "main"
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 2 && wire == 2 -> resourceId = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 12 && wire == 0 -> visibility = r.readVarint()?.toInt() ?: 0
                field == 13 && wire == 2 -> {
                    val b = r.readString()?.trim()
                    if (!b.isNullOrEmpty()) defaultBranch = b
                }
                else -> r.skipField(wire)
            }
        }
        val fullName = displayName.ifEmpty { resourceId }
        if (fullName.isEmpty()) return null
        return GitHubRepoItem(
            id = "repo-$fullName",
            fullName = fullName,
            visibilityLabel = if (visibility == 2) "Private" else "GitHub",
            defaultBranch = defaultBranch,
        )
    }

    // MARK: - 3. Cloud Automations / Remote Triggers (`ListTriggers`, `CreateTrigger`, `UpdateTrigger`, `RunTrigger`, `DeleteTrigger`)

    public data class DirectCloudTriggersPage(
        public val automations: List<AutomationItem>,
        public val nextPageToken: String,
    )

    public fun encodeListTriggersRequest(
        pageSize: Int = 50,
        pageToken: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeInt32Field(1, pageSize)
        writeStringField(2, pageToken)
    }.toByteArray()

    public fun decodeListTriggersResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        projectNameById: Map<String, String> = emptyMap(),
        nowEpochMs: Long = currentTimeMillis(),
    ): DirectCloudTriggersPage {
        val r = Reader(data)
        val items = mutableListOf<AutomationItem>()
        var nextPageToken = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    decodeTriggerProto(sub, cloudProjectsById, projectNameById, nowEpochMs)?.let { items.add(it) }
                }
                field == 2 && wire == 2 -> nextPageToken = r.readString().orEmpty()
                else -> r.skipField(wire)
            }
        }
        return DirectCloudTriggersPage(automations = items, nextPageToken = nextPageToken)
    }

    public fun decodeSingleTriggerResponse(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace> = emptyMap(),
        projectNameById: Map<String, String> = emptyMap(),
        nowEpochMs: Long = currentTimeMillis(),
    ): AutomationItem? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: break
                return decodeTriggerProto(sub, cloudProjectsById, projectNameById, nowEpochMs)
            } else {
                r.skipField(wire)
            }
        }
        return null
    }

    public fun encodeCreateTriggerRequest(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectId: String? = null,
        timeZone: String? = null,
        enabled: Boolean = true,
    ): ByteArray {
        val triggerBytes = encodeTriggerMessage(
            triggerId = null,
            state = if (enabled) 1 else 2,
            displayName = displayName,
            prompt = prompt,
            optionId = "cron",
            cronExpression = cronExpression,
            timeZone = timeZone,
            projectId = projectId,
        )
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
        }.toByteArray()
    }

    public fun encodeUpdateTriggerStateRequest(
        triggerId: String,
        paused: Boolean,
    ): ByteArray {
        val cleanId = stripCloudTriggerPrefix(triggerId)
        val triggerBytes = ProtoWriter().apply {
            writeStringField(1, cleanId)
            writeInt32Field(3, if (paused) 2 else 1) // 1=ACTIVE, 2=PAUSED
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
            writeStringField(2, "state")
        }.toByteArray()
    }

    public fun encodeUpdateTriggerRequest(
        triggerId: String,
        displayName: String? = null,
        prompt: String? = null,
        cronExpression: String? = null,
        timeZone: String? = null,
        projectId: String? = null,
        paused: Boolean? = null,
    ): ByteArray {
        val cleanId = stripCloudTriggerPrefix(triggerId)
        val mask = mutableListOf<String>()
        if (paused != null) mask.add("state")
        if (!displayName.isNullOrBlank()) mask.add("display_name")
        if (!prompt.isNullOrBlank()) mask.add("prompt")
        if (!cronExpression.isNullOrBlank()) mask.add("fields")
        if (projectId != null) mask.add("project_id")

        val triggerBytes = encodeTriggerMessage(
            triggerId = cleanId,
            state = paused?.let { if (it) 2 else 1 },
            displayName = displayName,
            prompt = prompt,
            optionId = if (!cronExpression.isNullOrBlank()) "cron" else null,
            cronExpression = cronExpression,
            timeZone = timeZone,
            projectId = projectId,
        )
        return ProtoWriter().apply {
            writeMessageField(1, triggerBytes)
            for (path in mask) {
                writeStringField(2, path)
            }
        }.toByteArray()
    }

    public fun encodeRunTriggerRequest(triggerId: String): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, stripCloudTriggerPrefix(triggerId))
        }.toByteArray()

    public fun encodeDeleteTriggerRequest(
        triggerId: String,
        abortActiveRuns: Boolean = true,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, stripCloudTriggerPrefix(triggerId))
        writeBoolField(2, abortActiveRuns)
    }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.ListTriggerOptionsRequest`:
     * field 1 (`string`): `agent_id` (optional; omitted for user-level automations).
     */
    public fun encodeListTriggerOptionsRequest(agentId: String? = null): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, agentId?.trim()?.takeIf { it.isNotEmpty() })
        }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.ListTriggerOptionsResponse`:
     * - field 1 (`repeated TriggerOption`): `trigger_options`
     * - field 2 (`bool`): `oauth_consent_required`
     * - field 3 (`string`): `oauth_authorize_uri`
     */
    public fun decodeListTriggerOptionsResponse(data: ByteArray): CloudTriggerAuthState {
        val r = Reader(data)
        val options = mutableListOf<CloudTriggerOption>()
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    decodeTriggerOptionProto(sub)?.let { options.add(it) }
                }
                field == 2 && wire == 0 -> oauthConsentRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 3 && wire == 2 -> {
                    val uri = r.readString()?.trim()
                    if (!uri.isNullOrEmpty()) oauthAuthorizeUri = uri
                }
                else -> r.skipField(wire)
            }
        }
        return CloudTriggerAuthState(
            options = options,
            oauthConsentRequired = oauthConsentRequired,
            oauthAuthorizeUri = if (oauthConsentRequired) oauthAuthorizeUri else null,
        )
    }

    private fun decodeTriggerOptionProto(data: ByteArray): CloudTriggerOption? {
        val r = Reader(data)
        var id = ""
        var displayName = ""
        var description = ""
        var category = 1
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> id = r.readString().orEmpty().trim()
                field == 2 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 3 && wire == 2 -> description = r.readString().orEmpty().trim()
                field == 4 && wire == 0 -> category = r.readVarint()?.toInt() ?: 1
                field == 6 && wire == 0 -> oauthConsentRequired = (r.readVarint() ?: 0UL) != 0UL
                field == 7 && wire == 2 -> {
                    val uri = r.readString()?.trim()
                    if (!uri.isNullOrEmpty()) oauthAuthorizeUri = uri
                }
                else -> r.skipField(wire)
            }
        }
        if (id.isEmpty()) return null
        return CloudTriggerOption(
            id = id,
            displayName = displayName.ifEmpty { id },
            description = description,
            category = category,
            oauthConsentRequired = oauthConsentRequired,
            oauthAuthorizeUri = if (oauthConsentRequired) oauthAuthorizeUri else null,
        )
    }

    /**
     * `google.gca.aicode.v1alpha.RenewTriggerCredentialsRequest`:
     * - field 1 (`repeated string`): `trigger_ids` (empty renews all user triggers)
     * - field 2 (`string`): `agent_id` (optional)
     */
    public fun encodeRenewTriggerCredentialsRequest(
        triggerIds: List<String> = emptyList(),
        agentId: String? = null,
    ): ByteArray = ProtoWriter().apply {
        for (id in triggerIds) {
            val clean = stripCloudTriggerPrefix(id).trim()
            if (clean.isNotEmpty()) {
                writeStringField(1, clean)
            }
        }
        writeStringField(2, agentId?.trim()?.takeIf { it.isNotEmpty() })
    }.toByteArray()

    /**
     * `google.gca.aicode.v1alpha.RenewTriggerCredentialsResponse`:
     * - field 1 (`int32`): `renewed_count`
     * - field 2 (`int32`): `trigger_count`
     * - field 3 (`google.protobuf.Timestamp`): `agent_credential_expire_time`
     * - field 4 (`bool`): `agent_credential_refresh_required`
     */
    public fun decodeRenewTriggerCredentialsResponse(data: ByteArray): CloudTriggerRenewCredentialsResult {
        val r = Reader(data)
        var renewedCount = 0
        var triggerCount = 0
        var expireMs: Long? = null
        var refreshRequired = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> renewedCount = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 0 -> triggerCount = r.readVarint()?.toInt() ?: 0
                field == 3 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    expireMs = decodeTimestampEpochMs(ts)
                }
                field == 4 && wire == 0 -> refreshRequired = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        return CloudTriggerRenewCredentialsResult(
            renewedCount = renewedCount,
            triggerCount = triggerCount,
            agentCredentialExpireTimeEpochMs = expireMs,
            agentCredentialRefreshRequired = refreshRequired,
        )
    }

    private fun encodeTriggerMessage(
        triggerId: String?,
        state: Int?,
        displayName: String?,
        prompt: String?,
        optionId: String?,
        cronExpression: String?,
        timeZone: String?,
        projectId: String?,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, triggerId)
        if (state != null && state > 0) writeInt32Field(3, state)
        writeStringField(4, displayName)
        writeStringField(5, prompt)
        writeStringField(11, optionId)
        if (!cronExpression.isNullOrBlank()) {
            writeTriggerFieldEntry(this, "expression", cronExpression.trim())
        }
        if (!timeZone.isNullOrBlank()) {
            writeTriggerFieldEntry(this, "time_zone", timeZone.trim())
        }
        if (!projectId.isNullOrBlank()) {
            writeStringField(15, projectId.trim())
        }
    }.toByteArray()

    private fun writeTriggerFieldEntry(writer: ProtoWriter, key: String, value: String) {
        val valuesMsg = ProtoWriter().apply {
            writeStringField(1, value)
        }.toByteArray()
        val entryMsg = ProtoWriter().apply {
            writeStringField(1, key)
            writeMessageField(2, valuesMsg)
        }.toByteArray()
        writer.writeMessageField(12, entryMsg)
    }

    private fun decodeTriggerProto(
        data: ByteArray,
        cloudProjectsById: Map<String, ProjectWorkspace>,
        projectNameById: Map<String, String>,
        nowEpochMs: Long,
    ): AutomationItem? {
        val r = Reader(data)
        var triggerId = ""
        var state = 0
        var displayName = ""
        var prompt = ""
        var workspaceUri = ""
        var optionId = ""
        var summary = ""
        var projectId: String? = null
        var interactionId: String? = null
        var lastErrorCid: String? = null
        var credentialExpirationMs: Long? = null
        var lastFiredMs: Long? = null
        var lastErrorCode = 0
        var modelLabel: String? = null
        val fieldsMap = linkedMapOf<String, String>()

        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> triggerId = r.readString().orEmpty().trim()
                field == 3 && wire == 0 -> state = r.readVarint()?.toInt() ?: 0
                field == 4 && wire == 2 -> displayName = r.readString().orEmpty().trim()
                field == 5 && wire == 2 -> prompt = r.readString().orEmpty().trim()
                field == 6 && wire == 2 -> {
                    val uri = r.readString().orEmpty().trim()
                    if (workspaceUri.isEmpty()) workspaceUri = uri
                }
                field == 8 && wire == 2 -> {
                    val cfg = r.readLengthDelimited() ?: break
                    val cr = Reader(cfg)
                    while (cr.hasRemaining) {
                        val (cf, cw) = cr.readTag() ?: break
                        when {
                            cf == 1 && cw == 0 -> {
                                val mInt = cr.readVarint()?.toInt() ?: 0
                                val name = ProtobufStepCodec.modelEnumName(mInt)
                                if (name != null) modelLabel = shortModelBadge(name)
                            }
                            cf == 2 && cw == 0 -> {
                                val tier = cr.readVarint()?.toInt() ?: 0
                                if (modelLabel == null) {
                                    modelLabel = when (tier) {
                                        1 -> "Flash Lite"
                                        2 -> "Flash"
                                        3 -> "Pro"
                                        else -> null
                                    }
                                }
                            }
                            else -> cr.skipField(cw)
                        }
                    }
                }
                field == 11 && wire == 2 -> optionId = r.readString().orEmpty().trim()
                field == 12 && wire == 2 -> {
                    val entryBytes = r.readLengthDelimited() ?: break
                    val (k, v) = decodeTriggerFieldMapEntry(entryBytes)
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        fieldsMap[k] = v
                    }
                }
                field == 13 && wire == 2 -> summary = r.readString().orEmpty().trim()
                field == 14 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    credentialExpirationMs = decodeTimestampEpochMs(ts)
                }
                field == 15 && wire == 2 -> {
                    AntigravityCloudDetector.nonSentinelCloudProjectId(r.readString())?.let {
                        projectId = it
                    }
                }
                field == 16 && wire == 2 -> {
                    val cid = r.readString()?.trim()
                    if (!cid.isNullOrEmpty()) interactionId = cid
                }
                field == 19 && wire == 2 -> {
                    val ts = r.readLengthDelimited() ?: break
                    lastFiredMs = decodeTimestampEpochMs(ts)
                }
                field == 23 && wire == 0 -> lastErrorCode = r.readVarint()?.toInt() ?: 0
                field == 25 && wire == 2 -> {
                    val cid = r.readString()?.trim()
                    if (!cid.isNullOrEmpty()) lastErrorCid = cid
                }
                else -> r.skipField(wire)
            }
        }

        if (triggerId.isEmpty()) return null
        val isActive = state == 1 || state == 5 || state == 0
        val isCron = optionId.equals("cron", ignoreCase = true) || optionId.isEmpty() || fieldsMap.containsKey("expression")
        val section = when {
            !isActive -> AutomationSectionKind.PAUSED
            isCron -> AutomationSectionKind.SCHEDULED
            else -> AutomationSectionKind.ALWAYS_ON
        }

        val cronExpr = fieldsMap["expression"].orEmpty()
        val timeZone = fieldsMap["time_zone"].orEmpty().ifEmpty { "UTC" }
        val resolvedProject = resolveCloudProject(projectId, workspaceUri, cloudProjectsById)
        val projectSlug = when {
            resolvedProject != null -> resolvedProject.name
            projectId != null && !projectNameById[projectId].isNullOrEmpty() -> projectNameById[projectId]!!
            workspaceUri.isNotEmpty() -> AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri)
                ?: AntigravityCloudDetector.extractCloudLocationLabel(
                    AntigravityCloudDetector.normalizeWorkspaceUri(workspaceUri, isCloud = true)
                )
                ?: "Antigravity Cloud"
            else -> "Antigravity Cloud"
        }
        val resolvedTitle = displayName.ifEmpty { summary.ifEmpty { prompt.take(64).ifEmpty { triggerId } } }
        val resolvedModel = modelLabel ?: "Flash"
        val scheduleLabel = if (isCron) {
            when {
                cronExpr.isNotEmpty() -> humanCronSummary(cronExpr)
                summary.isNotEmpty() -> summary
                else -> "Scheduled"
            }
        } else {
            optionId.ifEmpty { "Event trigger" }
        }
        val scheduleSummaryText = if (summary.isNotEmpty() && cronExpr.isEmpty() && modelLabel == null) {
            summary
        } else {
            "$projectSlug · $scheduleLabel · $resolvedModel"
        }
        val hasError = state == 5 || lastErrorCode != 0
        val lastRunText = when {
            hasError -> "Needs review"
            !isActive -> if (state == 3) "Expired" else "Paused"
            lastFiredMs != null -> "Ran · ${formatRelativeTimeLabel(lastFiredMs, nowEpochMs)}"
            else -> "Cloud · Ready"
        }
        val nextRunText = when {
            !isActive -> if (state == 3) "Expired" else "Paused"
            isCron -> if (cronExpr.isNotEmpty()) humanCronSummary(cronExpr) else "Active (Cloud)"
            else -> "Listening"
        }

        return AutomationItem(
            id = triggerId,
            title = resolvedTitle,
            projectSlug = projectSlug,
            scheduleSummary = scheduleSummaryText,
            section = section,
            nextRunText = nextRunText,
            lastRunText = lastRunText,
            needsReview = hasError,
            isRunningNow = false,
            descriptionText = summary.ifEmpty { prompt },
            prompt = prompt.ifEmpty { resolvedTitle },
            cronExpression = cronExpr,
            projectId = projectId,
            allProjects = projectId == null && workspaceUri.isEmpty(),
            modelLabel = resolvedModel,
            lastRunCascadeId = lastErrorCid ?: interactionId,
            lastError = if (hasError) "Cloud trigger error ($lastErrorCode)" else null,
            isEnabled = isActive,
            isScheduleBuiltin = isCron,
            originInstanceUuid = CLOUD_TRIGGER_ORIGIN_UUID,
            repeatsLabel = scheduleLabel,
            timezoneLabel = timeZone,
            optionId = optionId.takeIf { it.isNotEmpty() },
            credentialExpirationTimeEpochMs = credentialExpirationMs,
        )
    }

    private fun decodeTriggerFieldMapEntry(data: ByteArray): Pair<String, String> {
        val r = Reader(data)
        var key = ""
        var firstVal = ""
        while (r.hasRemaining) {
            val (f, w) = r.readTag() ?: break
            when {
                f == 1 && w == 2 -> key = r.readString().orEmpty()
                f == 2 && w == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    val vr = Reader(sub)
                    while (vr.hasRemaining) {
                        val (vf, vw) = vr.readTag() ?: break
                        if (vf == 1 && vw == 2 && firstVal.isEmpty()) {
                            firstVal = vr.readString().orEmpty()
                        } else {
                            vr.skipField(vw)
                        }
                    }
                }
                else -> r.skipField(w)
            }
        }
        return key to firstVal
    }

    // MARK: - 4. Cloud Environment, Messaging, Interactions, Cancel & Config

    public data class EnsureEnvironmentOutcome(
        public val vmId: String,
        public val connectionState: Int, // 0=UNSPECIFIED, 1=STARTING, 2=CONNECTED, 3=DISCONNECTED
        public val setupStep: Int,
    ) {
        public val isConnected: Boolean get() = connectionState == 2

        public val setupStepLabel: String
            get() = when (setupStep) {
                1 -> "SETTING_UP_VM"
                2 -> "SETTING_UP_ENVIRONMENT"
                3 -> "CLONING_REPOSITORIES"
                4 -> "COPYING_FILES"
                else -> if (isConnected) "CONNECTED" else "STARTING"
            }
    }

    public fun encodeEnsureEnvironmentAceRequest(
        projectId: String? = null,
        vmId: String? = null,
        cascadeId: String? = null,
        prepareSpare: Boolean = false,
    ): ByteArray {
        val aceBytes = ProtoWriter().apply {
            AntigravityCloudDetector.nonSentinelCloudProjectId(projectId)?.let {
                writeStringField(1, it)
            }
            writeStringField(2, vmId?.trim())
            writeStringField(3, cascadeId?.trim())
            if (prepareSpare) {
                writeBoolField(4, true)
            }
        }.toByteArray()
        return ProtoWriter().apply {
            // oneof provider: ace = 2 (always emit even when empty AceOptions)
            writeMessageField(2, aceBytes, writeIfEmpty = true)
        }.toByteArray()
    }

    public fun decodeEnsureEnvironmentResponse(data: ByteArray): EnsureEnvironmentOutcome {
        val r = Reader(data)
        var vmId = ""
        var connState = 0
        var setupStep = 0
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val envBytes = r.readLengthDelimited() ?: break
                val er = Reader(envBytes)
                while (er.hasRemaining) {
                    val (ef, ew) = er.readTag() ?: break
                    when {
                        ef == 3 && ew == 2 -> {
                            val aceBytes = er.readLengthDelimited() ?: break
                            val ar = Reader(aceBytes)
                            while (ar.hasRemaining) {
                                val (af, aw) = ar.readTag() ?: break
                                when {
                                    af == 1 && aw == 2 -> vmId = ar.readString().orEmpty()
                                    af == 2 && aw == 0 -> setupStep = ar.readVarint()?.toInt() ?: 0
                                    else -> ar.skipField(aw)
                                }
                            }
                        }
                        ef == 4 && ew == 0 -> connState = er.readVarint()?.toInt() ?: 0
                        else -> er.skipField(ew)
                    }
                }
            } else {
                r.skipField(wire)
            }
        }
        return EnsureEnvironmentOutcome(vmId = vmId, connectionState = connState, setupStep = setupStep)
    }

    public fun encodeStartCascadeRequest(
        initialPrompt: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String? = null,
        isModelAlias: Boolean = false,
        permissionPreset: AgentPermissionPreset? = null,
        projectId: String? = null,
        aceVmId: String? = null,
        workspaceUris: List<String> = emptyList(),
        title: String? = null,
        clientMessageId: String? = null,
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val configOverrides = if (includeConfigOverrides) {
            encodeConfigOverrides(
                modelId = modelId,
                isModelAlias = isModelAlias,
                permissionPreset = permissionPreset,
            )
        } else {
            ByteArray(0)
        }
        return ProtoWriter().apply {
            writeStringField(2, initialPrompt)
            for (uri in workspaceUris) {
                val cleaned = ProtobufStepCodec.sanitizeDirectCloudWorkspaceUri(uri)
                if (cleaned != null) {
                    writeStringField(4, cleaned)
                }
            }
            writeMessageField(6, configOverrides)
            val encodedItems = encodeTextAndScopeItems(initialPrompt, attachments)
            for (item in encodedItems) {
                writeMessageField(7, item)
            }
            val effectiveProj = AntigravityCloudDetector.nonSentinelCloudProjectId(projectId) ?: STANDALONE_PROJECT_ID
            writeStringField(9, effectiveProj)
            writeStringField(10, aceVmId?.trim())
            for (media in encodeInlineMedia(attachments)) {
                writeMessageField(11, media)
            }
            writeStringField(12, title?.trim())
            writeStringField(14, clientMessageId?.trim())
        }.toByteArray()
    }

    public fun decodeStartCascadeResponse(data: ByteArray): String? = decodeCascadeIdField1(data)

    public fun encodeSendUserCascadeMessageRequest(
        cascadeId: String,
        messageText: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String? = null,
        isModelAlias: Boolean = false,
        deliveryStrategy: Int = 0,
        clientMessageId: String? = null,
        includeConfigOverrides: Boolean = true,
    ): ByteArray {
        val configOverrides = if (includeConfigOverrides) {
            encodeConfigOverrides(
                modelId = modelId,
                isModelAlias = isModelAlias,
                permissionPreset = null,
            )
        } else {
            ByteArray(0)
        }
        return ProtoWriter().apply {
            writeStringField(1, cascadeId)
            writeStringField(2, messageText)
            val encodedItems = encodeTextAndScopeItems(messageText, attachments)
            for (item in encodedItems) {
                writeMessageField(4, item)
            }
            if (deliveryStrategy > 0) writeInt32Field(5, deliveryStrategy)
            writeMessageField(7, configOverrides)
            for (media in encodeInlineMedia(attachments)) {
                writeMessageField(8, media)
            }
            writeStringField(13, clientMessageId?.trim())
        }.toByteArray()
    }

    public fun decodeSendUserCascadeMessageResponse(data: ByteArray): String? = decodeCascadeIdField1(data)

    private fun decodeCascadeIdField1(data: ByteArray): String? {
        val r = Reader(data)
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                return r.readString()?.trim()?.takeIf { it.isNotEmpty() }
            }
            r.skipField(wire)
        }
        return null
    }

    private fun encodeConfigOverrides(
        modelId: String?,
        isModelAlias: Boolean,
        permissionPreset: AgentPermissionPreset?,
    ): ByteArray {
        val modelEnum = if (!isModelAlias && !modelId.isNullOrBlank()) {
            ProtobufStepCodec.modelEnumNumber(JsonStepAndSummaryDecoder.normalizeProtoModelEnum(modelId))
                ?.takeIf { ProtobufStepCodec.isValidDirectOnePlatformModelEnum(it) }
        } else {
            null
        }
        val presetEnum = permissionPresetEnumNumber(permissionPreset)
        return ProtoWriter().apply {
            if (modelEnum != null) writeInt32Field(1, modelEnum)
            if (presetEnum > 0) writeInt32Field(4, presetEnum)
        }.toByteArray()
    }

    private fun encodeTextAndScopeItems(
        messageText: String,
        attachments: List<ComposerAttachmentChip>,
    ): List<ByteArray> {
        val nonMediaAttachments = attachments.filter { it.inlinePayload.isNullOrEmpty() }
        if (nonMediaAttachments.isEmpty()) return emptyList()
        val out = ArrayList<ByteArray>(nonMediaAttachments.size + 1)
        if (messageText.isNotEmpty()) {
            out.add(ProtoWriter().apply { writeStringField(1, messageText) }.toByteArray())
        }
        for (chip in nonMediaAttachments) {
            val uri = chip.targetUri ?: chip.label
            val scopeItem = when (chip.kind) {
                ComposerAttachmentChip.Kind.FOLDER -> {
                    val dirMsg = ProtoWriter().apply { writeStringField(5, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(2, dirMsg) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.DIFF_QUOTE -> {
                    val flr = ProtoWriter().apply { writeStringField(1, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(10, flr) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> {
                    val conv = ProtoWriter().apply {
                        writeStringField(1, uri)
                        writeStringField(2, chip.label)
                    }.toByteArray()
                    ProtoWriter().apply { writeMessageField(23, conv) }.toByteArray()
                }
                ComposerAttachmentChip.Kind.RULE_MENTION,
                ComposerAttachmentChip.Kind.PLUGIN_MENTION,
                ComposerAttachmentChip.Kind.SKILL,
                ComposerAttachmentChip.Kind.WORKFLOW -> {
                    // Direct Cloud OnePlatform proto has no dedicated rule/plugin scope message;
                    // preserve the typed mention cleanly as an explicit text context item instead of misclassifying it as a file.
                    val tag = when (chip.kind) {
                        ComposerAttachmentChip.Kind.RULE_MENTION -> "rule"
                        ComposerAttachmentChip.Kind.PLUGIN_MENTION -> "plugin"
                        ComposerAttachmentChip.Kind.SKILL -> "skill"
                        else -> "workflow"
                    }
                    out.add(ProtoWriter().apply { writeStringField(1, "[Attached $tag: ${chip.label}]") }.toByteArray())
                    ByteArray(0)
                }
                else -> {
                    val fileMsg = ProtoWriter().apply { writeStringField(5, uri) }.toByteArray()
                    ProtoWriter().apply { writeMessageField(1, fileMsg) }.toByteArray()
                }
            }
            if (scopeItem.isNotEmpty()) {
                out.add(ProtoWriter().apply { writeMessageField(2, scopeItem) }.toByteArray())
            }
        }
        return out
    }

    private fun encodeInlineMedia(attachments: List<ComposerAttachmentChip>): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        for (chip in attachments) {
            val b64 = chip.inlinePayload?.takeIf { it.isNotEmpty() } ?: continue
            val rawBytes = CloudRelayJspbCodec.decodeBase64Flexible(b64) ?: continue
            if (rawBytes.isEmpty()) continue
            val mime = chip.mimeType ?: when (chip.kind) {
                ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT -> "image/jpeg"
                ComposerAttachmentChip.Kind.PDF_DOCUMENT -> "application/pdf"
                ComposerAttachmentChip.Kind.AUDIO_CLIP -> "audio/m4a"
                ComposerAttachmentChip.Kind.VIDEO_CLIP -> "video/mp4"
                else -> "application/octet-stream"
            }
            val mediaMsg = ProtoWriter().apply {
                writeStringField(1, mime)
                writeBytesField(2, rawBytes)
                writeStringField(4, chip.label.takeIf { it.isNotBlank() })
            }.toByteArray()
            out.add(mediaMsg)
        }
        return out
    }

    public fun encodeHandleCascadeUserInteractionRequest(
        conversationId: String,
        payload: CascadeUserInteractionPayload,
    ): ByteArray {
        val interactionTrajectoryId = payload.trajectoryId?.trim()?.takeIf { it.isNotEmpty() } ?: conversationId
        val interactionBytes = ProtoWriter().apply {
            writeStringField(1, interactionTrajectoryId)
            writeInt32Field(2, payload.stepIndex, writeIfZero = true)
            val rc = payload.runCommand
            val perm = payload.permission
            val fp = payload.filePermission
            val qa = payload.askQuestion
            val confirm = payload.genericConfirm
            when {
                rc != null -> {
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, rc.confirm)
                        writeStringField(2, rc.proposedCommandLine)
                        writeStringField(3, rc.submittedCommandLine)
                    }.toByteArray()
                    writeMessageField(5, sub, writeIfEmpty = true)
                }
                perm != null -> {
                    val grants = if (perm.grantPatterns.isNotEmpty()) {
                        ProtoWriter().apply {
                            for (g in perm.grantPatterns) writeStringField(1, g)
                        }.toByteArray()
                    } else {
                        ByteArray(0)
                    }
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, perm.allow)
                        writeInt32Field(2, permissionScopeEnumNumber(perm.scope))
                        writeMessageField(4, grants)
                    }.toByteArray()
                    writeMessageField(21, sub, writeIfEmpty = true)
                }
                fp != null -> {
                    val sub = ProtoWriter().apply {
                        writeBoolField(1, fp.allow)
                        writeInt32Field(2, permissionScopeEnumNumber(fp.scope))
                        writeStringField(3, fp.absolutePathUri)
                    }.toByteArray()
                    writeMessageField(19, sub, writeIfEmpty = true)
                }
                qa != null -> {
                    val respEntry = ProtoWriter().apply {
                        for (opt in qa.selectedOptions) writeStringField(4, opt)
                        writeStringField(5, qa.customResponse)
                    }.toByteArray()
                    val sub = ProtoWriter().apply {
                        writeMessageField(1, respEntry, writeIfEmpty = true)
                    }.toByteArray()
                    writeMessageField(22, sub, writeIfEmpty = true)
                }
                confirm != null -> {
                    val fieldNum = when (payload.kind) {
                        RequestedInteraction.MemberKind.DEPLOY -> 4
                        RequestedInteraction.MemberKind.OPEN_BROWSER_URL -> 6
                        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE -> 7
                        RequestedInteraction.MemberKind.EXECUTE_BROWSER_JAVASCRIPT -> 8
                        RequestedInteraction.MemberKind.CAPTURE_BROWSER_SCREENSHOT -> 9
                        RequestedInteraction.MemberKind.CLICK_BROWSER_PIXEL -> 10
                        RequestedInteraction.MemberKind.BROWSER_ACTION -> 13
                        RequestedInteraction.MemberKind.OPEN_BROWSER_SETUP -> 14
                        RequestedInteraction.MemberKind.CONFIRM_BROWSER_SETUP -> 15
                        RequestedInteraction.MemberKind.SEND_COMMAND_INPUT -> 16
                        RequestedInteraction.MemberKind.READ_URL_CONTENT -> 17
                        RequestedInteraction.MemberKind.MCP -> 18
                        else -> 23 // approvalInteraction
                    }
                    val sub = if (payload.kind == RequestedInteraction.MemberKind.DEPLOY) {
                        ProtoWriter().apply { writeBoolField(1, !confirm) }.toByteArray()
                    } else {
                        ProtoWriter().apply { writeBoolField(1, confirm) }.toByteArray()
                    }
                    writeMessageField(fieldNum, sub, writeIfEmpty = true)
                }
            }
        }.toByteArray()

        return ProtoWriter().apply {
            writeStringField(1, conversationId)
            writeMessageField(2, interactionBytes)
        }.toByteArray()
    }

    public fun encodeCancelCascadeRequest(
        cascadeId: String,
        reason: String? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, cascadeId)
        writeStringField(2, reason)
    }.toByteArray()

    public fun encodeUpsertConversationConfigRequest(
        interactionId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        title: String? = null,
        lastUserViewTimeEpochMs: Long? = null,
    ): ByteArray {
        val paths = mutableListOf<String>()
        val cfgBytes = ProtoWriter().apply {
            writeStringField(1, interactionId)
            if (pinned != null) {
                writeBoolField(2, pinned)
                paths.add("pinned")
            }
            if (archived != null) {
                writeBoolField(3, archived)
                paths.add("archived")
            }
            if (title != null) {
                writeStringField(4, title)
                paths.add("title")
            }
            if (lastUserViewTimeEpochMs != null && lastUserViewTimeEpochMs > 0L) {
                writeTimestampField(6, lastUserViewTimeEpochMs)
                paths.add("last_user_view_time")
            }
        }.toByteArray()
        val maskBytes = ProtoWriter().apply {
            for (p in paths) writeStringField(1, p)
        }.toByteArray()
        return ProtoWriter().apply {
            writeMessageField(1, cfgBytes)
            writeMessageField(2, maskBytes)
        }.toByteArray()
    }

    public fun encodeDeleteConversationRequest(conversationId: String): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, conversationId)
        }.toByteArray()

    /**
     * Encodes `google.gca.aicode.v1alpha.RevertCascadeToStepRequest`:
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`int32`): `step_index` (signed two's-complement varint; `-1` reverts step 0)
     * - field 3 (`bool`): `conversation_only`
     * - field 4 (`string`): `request_id`
     */
    public fun encodeRevertCascadeToStepRequest(
        conversationId: String,
        stepIndex: Int,
        conversationOnly: Boolean = false,
        requestId: String = "",
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        writeInt32Field(2, stepIndex, writeIfZero = true)
        writeBoolField(3, conversationOnly)
        writeStringField(4, requestId)
    }.toByteArray()

    /**
     * Encodes `google.gca.aicode.v1alpha.ForkConversationRequest`:
     * - field 1 (`string`): `source_conversation_id`
     * - field 2 (`enum .exa.language_server_pb.ForkTarget`): `target`
     * - field 3 (`optional int32`): `fork_step_index`
     */
    public fun encodeForkConversationRequest(
        sourceConversationId: String,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        forkStepIndex: Int? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, sourceConversationId)
        if (target.protoValue != 0) {
            writeInt32Field(2, target.protoValue)
        }
        if (forkStepIndex != null && forkStepIndex >= 0) {
            writeInt32Field(3, forkStepIndex, writeIfZero = true)
        }
    }.toByteArray()

    /**
     * Decodes `google.gca.aicode.v1alpha.ForkConversationResponse`:
     * - field 1 (`string`): `new_conversation_id`
     * - field 2 (`string`): `new_workspace_uri`
     * - field 3 (`string`): `new_workspace_display_name`
     * - field 4 (`int32`): `forked_step_index`
     * - field 5 (`string`): `new_project_id`
     * - field 6 (`string`): `new_environment_id`
     * - field 7 (`repeated string`): `warnings`
     */
    public fun decodeForkConversationResponse(data: ByteArray): ForkConversationResult {
        val r = Reader(data)
        var newConversationId = ""
        var newWorkspaceUri = ""
        var newWorkspaceDisplayName = ""
        var forkedStepIndex = -1
        var newProjectId = ""
        var newEnvironmentId = ""
        val warnings = mutableListOf<String>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> newConversationId = r.readString().orEmpty()
                field == 2 && wire == 2 -> newWorkspaceUri = r.readString().orEmpty()
                field == 3 && wire == 2 -> newWorkspaceDisplayName = r.readString().orEmpty()
                field == 4 && wire == 0 -> forkedStepIndex = (r.readVarint() ?: 0UL).toInt()
                field == 5 && wire == 2 -> newProjectId = r.readString().orEmpty()
                field == 6 && wire == 2 -> newEnvironmentId = r.readString().orEmpty()
                field == 7 && wire == 2 -> r.readString()?.trim()?.takeIf { it.isNotEmpty() }?.let { warnings.add(it) }
                else -> r.skipField(wire)
            }
        }
        return ForkConversationResult(
            newCascadeId = newConversationId,
            newWorkspaceUri = newWorkspaceUri,
            newWorkspaceName = newWorkspaceDisplayName,
            forkedAtStepIndex = forkedStepIndex,
            newProjectId = newProjectId,
            newEnvironmentId = newEnvironmentId,
            warnings = warnings,
        )
    }

    /**
     * Encodes `ReadFileRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `uri`
     * - field 2 (`string`): `conversation_id`
     * - field 3 (`bool`): `user_initiated`
     * - field 4 (`int64`): `offset`
     */
    public fun encodeReadFileRequest(
        uri: String,
        conversationId: String = "",
        userInitiated: Boolean = true,
        offset: Long = 0L,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, uri)
        writeStringField(2, conversationId)
        writeBoolField(3, userInitiated)
        if (offset > 0L) {
            writeInt64Field(4, offset)
        }
    }.toByteArray()

    /**
     * Encodes `GetTurnDiffRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`string`): `conversation_id`
     * - field 2 (`uint32`): `step_index`
     * - field 3 (`bool`): `stats_only`
     * - field 4 (`repeated string`): `file_uris`
     */
    public fun encodeGetTurnDiffRequest(
        conversationId: String,
        stepIndex: Int? = null,
        statsOnly: Boolean = false,
        fileUris: List<String> = emptyList(),
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        if (stepIndex != null && stepIndex > 0) {
            writeInt32Field(2, stepIndex)
        }
        if (statsOnly) {
            writeBoolField(3, true)
        }
        for (uri in fileUris) {
            if (uri.isNotEmpty()) {
                writeStringField(4, uri)
            }
        }
    }.toByteArray()

    public data class DecodedTurnFileDiff(
        public val uri: String,
        public val additions: Int = 0,
        public val deletions: Int = 0,
        public val originalContents: String = "",
        public val modifiedContents: String = "",
        public val isArtifactFile: Boolean = false,
    )

    public data class DecodedGetTurnDiffResponse(
        public val fileDiffs: List<DecodedTurnFileDiff> = emptyList(),
        public val totalAdditions: Int = 0,
        public val totalDeletions: Int = 0,
        public val turnStartIndex: Int = 0,
        public val turnEndIndexExclusive: Int = 0,
    )

    /**
     * Decodes `GetTurnDiffResponse` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
     * - field 1 (`map<string, FileDiffData>`): `file_diffs` (entry: #1 `key`, #2 `value`)
     *   - `FileDiffData`: #1 `additions`, #2 `deletions`, #3 `original_contents`, #4 `modified_contents`, #5 `is_artifact_file`
     * - field 2 (`int32`): `total_additions`
     * - field 3 (`int32`): `total_deletions`
     * - field 5 (`int32`): `turn_start_index`
     * - field 6 (`int32`): `turn_end_index_exclusive`
     */
    public fun decodeGetTurnDiffResponse(data: ByteArray): DecodedGetTurnDiffResponse {
        val r = Reader(data)
        val entries = mutableListOf<DecodedTurnFileDiff>()
        var totalAdditions = 0
        var totalDeletions = 0
        var turnStartIndex = 0
        var turnEndIndexExclusive = 0
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val entryBytes = r.readLengthDelimited() ?: continue
                    decodeTurnDiffMapEntry(entryBytes)?.let { entries.add(it) }
                }
                field == 2 && wire == 0 -> totalAdditions = (r.readVarint() ?: 0L).toInt()
                field == 3 && wire == 0 -> totalDeletions = (r.readVarint() ?: 0L).toInt()
                field == 5 && wire == 0 -> turnStartIndex = (r.readVarint() ?: 0L).toInt()
                field == 6 && wire == 0 -> turnEndIndexExclusive = (r.readVarint() ?: 0L).toInt()
                else -> r.skipField(wire)
            }
        }
        return DecodedGetTurnDiffResponse(
            fileDiffs = entries,
            totalAdditions = totalAdditions,
            totalDeletions = totalDeletions,
            turnStartIndex = turnStartIndex,
            turnEndIndexExclusive = turnEndIndexExclusive,
        )
    }

    private fun decodeTurnDiffMapEntry(data: ByteArray): DecodedTurnFileDiff? {
        val r = Reader(data)
        var key = ""
        var valueBytes: ByteArray? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> key = r.readString() ?: ""
                field == 2 && wire == 2 -> valueBytes = r.readLengthDelimited()
                else -> r.skipField(wire)
            }
        }
        if (key.isEmpty()) return null
        var additions = 0
        var deletions = 0
        var originalContents = ""
        var modifiedContents = ""
        var isArtifactFile = false
        if (valueBytes != null) {
            val vr = Reader(valueBytes)
            while (vr.hasRemaining) {
                val (vField, vWire) = vr.readTag() ?: break
                when {
                    vField == 1 && vWire == 0 -> additions = (vr.readVarint() ?: 0L).toInt()
                    vField == 2 && vWire == 0 -> deletions = (vr.readVarint() ?: 0L).toInt()
                    vField == 3 && vWire == 2 -> originalContents = vr.readString() ?: ""
                    vField == 4 && vWire == 2 -> modifiedContents = vr.readString() ?: ""
                    vField == 5 && vWire == 0 -> isArtifactFile = (vr.readVarint() ?: 0L) != 0L
                    else -> vr.skipField(vWire)
                }
            }
        }
        return DecodedTurnFileDiff(
            uri = key,
            additions = additions,
            deletions = deletions,
            originalContents = originalContents,
            modifiedContents = modifiedContents,
            isArtifactFile = isArtifactFile,
        )
    }

    public data class DecodedReadFileResponse(
        public val content: ByteArray,
        public val truncated: Boolean,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DecodedReadFileResponse) return false
            return content.contentEquals(other.content) && truncated == other.truncated
        }

        override fun hashCode(): Int = 31 * content.contentHashCode() + truncated.hashCode()
    }

    /**
     * Decodes `ReadFileResponse`:
     * - field 1 (`bytes`): `content`
     * - field 3 (`bool`): `truncated`
     */
    public fun decodeReadFileResponse(data: ByteArray): DecodedReadFileResponse {
        val r = Reader(data)
        val chunks = mutableListOf<ByteArray>()
        var totalSize = 0
        var truncated = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val bytes = r.readLengthDelimited()
                    if (bytes != null && bytes.isNotEmpty()) {
                        chunks.add(bytes)
                        totalSize += bytes.size
                    }
                }
                field == 3 && wire == 0 -> truncated = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        val merged = if (chunks.size == 1) {
            chunks[0]
        } else {
            ByteArray(totalSize).also { out ->
                var pos = 0
                for (c in chunks) {
                    c.copyInto(out, pos)
                    pos += c.size
                }
            }
        }
        return DecodedReadFileResponse(content = merged, truncated = truncated)
    }

    // MARK: - 5. Direct Cloud Streaming (`StreamAgentStateUpdates`) & OnePlatform `PbStreamParser`

    public fun encodeStreamAgentStateUpdatesRequest(
        conversationId: String,
        trajectoryVerbosity: Int = 2,
        resumeToken: String? = null,
        startIndex: Int? = null,
        endIndexExclusive: Int? = null,
    ): ByteArray = ProtoWriter().apply {
        writeStringField(1, conversationId)
        if (startIndex != null || endIndexExclusive != null) {
            val bounds = ProtoWriter().apply {
                if (startIndex != null && startIndex > 0) writeInt32Field(1, startIndex)
                if (endIndexExclusive != null && endIndexExclusive > 0) writeInt32Field(2, endIndexExclusive)
            }.toByteArray()
            writeMessageField(3, bounds)
        }
        if (trajectoryVerbosity > 0) writeInt32Field(4, trajectoryVerbosity)
        writeStringField(5, resumeToken)
    }.toByteArray()

    public data class DecodedStreamAgentStateResponse(
        public val update: ProtobufStepCodec.DecodedAgentStateUpdate?,
        public val resumeToken: String,
        public val replayingSnapshot: Boolean,
    )

    public fun decodeStreamAgentStateUpdatesResponse(
        data: ByteArray,
        cascadeId: String,
    ): DecodedStreamAgentStateResponse {
        val r = Reader(data)
        var update: ProtobufStepCodec.DecodedAgentStateUpdate? = null
        var resumeToken = ""
        var replayingSnapshot = false
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 2 -> {
                    val sub = r.readLengthDelimited() ?: break
                    update = ProtobufStepCodec.decodeAgentStateUpdate(sub, cascadeId)
                }
                field == 2 && wire == 2 -> resumeToken = r.readString().orEmpty()
                field == 5 && wire == 0 -> replayingSnapshot = (r.readVarint() ?: 0UL) != 0UL
                else -> r.skipField(wire)
            }
        }
        return DecodedStreamAgentStateResponse(
            update = update,
            resumeToken = resumeToken,
            replayingSnapshot = replayingSnapshot,
        )
    }

    public data class DirectCloudModelOption(
        public val modelEnum: Int,
        public val modelProtoName: String,
        public val displayName: String,
        public val description: String,
        public val isDefault: Boolean,
        public val remainingFraction: Double? = null,
        public val resetTimeEpochMs: Long? = null,
        public val modelIdString: String? = null,
    )

    public data class DecodedDirectCloudModels(
        public val options: List<DirectCloudModelOption>,
        public val groupedModels: List<CascadeModelConfig>,
        public val validModelIds: Set<String>,
        public val defaultModelId: String?,
    )

    /**
     * Encodes `google.gca.aicode.v1alpha.ListAvailableModelsRequest` (`execution_identity = 1`).
     */
    public fun encodeListAvailableModelsRequest(executionIdentity: String? = null): ByteArray =
        ProtoWriter().apply {
            writeStringField(1, executionIdentity?.trim())
        }.toByteArray()

    /**
     * Decodes `google.gca.aicode.v1alpha.ListAvailableModelsResponse` (`repeated ModelOption models = 1`)
     * into both raw options and grouped [CascadeModelConfig] families ready for the model picker.
     */
    public fun decodeListAvailableModelsResponse(data: ByteArray): DecodedDirectCloudModels {
        val r = Reader(data)
        val options = mutableListOf<DirectCloudModelOption>()
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            if (field == 1 && wire == 2) {
                val sub = r.readLengthDelimited() ?: continue
                decodeDirectCloudModelOption(sub)?.let { options.add(it) }
            } else {
                r.skipField(wire)
            }
        }
        return buildGroupedDirectCloudModels(options)
    }

    private fun decodeDirectCloudModelOption(data: ByteArray): DirectCloudModelOption? {
        val r = Reader(data)
        var modelEnum = 0
        var displayName = ""
        var description = ""
        var isDefault = false
        var remainingFraction: Double? = null
        var resetTimeEpochMs: Long? = null
        var modelIdString: String? = null
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> modelEnum = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 2 -> displayName = r.readString()?.trim().orEmpty()
                field == 3 && wire == 2 -> description = r.readString()?.trim().orEmpty()
                field == 4 && wire == 0 -> isDefault = (r.readVarint() ?: 0UL) != 0UL
                field == 5 && wire == 2 -> {
                    val qBytes = r.readLengthDelimited() ?: continue
                    val qr = Reader(qBytes)
                    while (qr.hasRemaining) {
                        val (qf, qw) = qr.readTag() ?: break
                        when {
                            qf == 1 && qw == 5 -> remainingFraction = qr.readFloat()?.toDouble()
                            qf == 2 && qw == 2 -> {
                                val ts = qr.readLengthDelimited()
                                if (ts != null) resetTimeEpochMs = decodeTimestampEpochMs(ts)
                            }
                            else -> qr.skipField(qw)
                        }
                    }
                }
                field == 6 && wire == 2 -> modelIdString = r.readString()?.trim()?.takeIf { it.isNotEmpty() }
                else -> r.skipField(wire)
            }
        }
        if (modelEnum <= 0 || !ProtobufStepCodec.isValidDirectOnePlatformModelEnum(modelEnum)) return null
        val protoName = ProtobufStepCodec.modelEnumName(modelEnum) ?: return null
        val resolvedName = displayName.ifEmpty { modelIdString ?: protoName }
        return DirectCloudModelOption(
            modelEnum = modelEnum,
            modelProtoName = protoName,
            displayName = resolvedName,
            description = description,
            isDefault = isDefault,
            remainingFraction = remainingFraction,
            resetTimeEpochMs = resetTimeEpochMs,
            modelIdString = modelIdString,
        )
    }

    private fun buildGroupedDirectCloudModels(options: List<DirectCloudModelOption>): DecodedDirectCloudModels {
        if (options.isEmpty()) {
            return DecodedDirectCloudModels(
                options = emptyList(),
                groupedModels = emptyList(),
                validModelIds = emptySet(),
                defaultModelId = null,
            )
        }
        val validIds = linkedSetOf<String>()
        var explicitDefaultId: String? = null
        val rawEntries = mutableListOf<CascadeModelConfig.RawModelVariantEntry>()
        for (opt in options) {
            if (!validIds.add(opt.modelProtoName)) continue
            if (opt.isDefault && explicitDefaultId == null) {
                explicitDefaultId = opt.modelProtoName
            }
            val lower = opt.displayName.lowercase()
            val isOrchestrator = lower.contains("orchestrator")
            val supportsThinking = lower.contains("thinking") ||
                lower.contains("neon") ||
                lower.contains("carbon") ||
                lower.contains("argon") ||
                lower.contains("hydrogen") ||
                lower.contains("opus")
            val parsedEffort = CascadeModelConfig.stripEffortSuffix(opt.displayName)?.effort
                ?: when {
                    lower.contains("xhigh") || lower.contains("extra") -> ThinkingEffortLevel.EXTRA
                    lower.contains("low") -> ThinkingEffortLevel.LOW
                    lower.contains("medium") || lower.contains("med") -> ThinkingEffortLevel.MEDIUM
                    else -> ThinkingEffortLevel.HIGH
                }
            val cleanDesc = opt.description.takeIf { it.isNotEmpty() && !CascadeModelConfig.isGenericBadgeLabel(it) }
            val quotaSuffix = opt.remainingFraction?.let { frac ->
                val pct = (frac.coerceIn(0.0, 1.0) * 100.0).toInt()
                "$pct% left"
            }
            val baseSubtitle = cleanDesc ?: CascadeModelConfig.descriptiveSubtitle(opt.displayName)
            val fullSubtitle = quotaSuffix?.let { "$baseSubtitle · $it" } ?: baseSubtitle
            val cfg = CascadeModelConfig(
                modelId = opt.modelProtoName,
                displayName = opt.displayName,
                subtitle = fullSubtitle,
                supportsThinking = supportsThinking,
                isThinkingEnabled = supportsThinking,
                thinkingEffort = parsedEffort,
                isDefault = opt.isDefault,
                isOrchestrator = isOrchestrator,
                supportedEfforts = emptyList(),
                isModelAlias = false,
                isDisabled = false,
            )
            rawEntries.add(
                CascadeModelConfig.RawModelVariantEntry(
                    config = cfg,
                    rawDescription = cleanDesc,
                    quotaSuffix = quotaSuffix,
                    isRecommended = opt.isDefault,
                    explicitSupportedEfforts = null,
                ),
            )
        }
        val grouped = CascadeModelConfig.groupEffortVariants(rawEntries, defaultModelId = explicitDefaultId)
        val defaultId = explicitDefaultId ?: grouped.firstOrNull { !it.isDisabled }?.modelId
        return DecodedDirectCloudModels(
            options = options,
            groupedModels = grouped,
            validModelIds = validIds,
            defaultModelId = defaultId,
        )
    }

    public data class DecodedRpcStatus(
        public val code: Int,
        public val message: String,
    )

    public fun decodeGoogleRpcStatus(data: ByteArray): DecodedRpcStatus {
        val r = Reader(data)
        var code = 0
        var message = ""
        while (r.hasRemaining) {
            val (field, wire) = r.readTag() ?: break
            when {
                field == 1 && wire == 0 -> code = r.readVarint()?.toInt() ?: 0
                field == 2 && wire == 2 -> message = r.readString().orEmpty()
                else -> r.skipField(wire)
            }
        }
        return DecodedRpcStatus(code = code, message = message)
    }

    /**
     * Incremental Google OnePlatform `application/x-protobuf` server-stream parser (`PbStreamParser`).
     * Wire format is a sequence of length-delimited `StreamBody` fields:
     * - tag 1 (`0x0A`): response message payload
     * - tag 2 (`0x12`): trailing `google.rpc.Status`
     * - tag 15 (`0x7A`): padding/keepalive frame (ignored)
     */
    public class PbStreamFrameParser {
        public sealed interface Frame {
            public data class Message(val payload: ByteArray) : Frame
            public data class Status(val status: DecodedRpcStatus) : Frame
        }

        private var state: Int = 0 // 0=INIT, 1=LENGTH, 2=MESSAGE, 3=INVALID
        private var currentTag: Int = 0
        private var currentLength: Int = 0
        private var lengthBytesRead: Int = 0
        private var messageBuffer: ByteArray = ByteArray(0)
        private var messageBytesRead: Int = 0

        public val isInvalid: Boolean get() = state == 3

        public fun feed(chunk: ByteArray, length: Int = chunk.size): List<Frame> {
            if (length <= 0 || state == 3) return emptyList()
            val out = mutableListOf<Frame>()
            var i = 0
            while (i < length) {
                val b = chunk[i].toInt() and 0xFF
                when (state) {
                    0 -> { // INIT: single-byte tag
                        if ((b and 0x80) != 0 || (b and 0x07) != 2) {
                            state = 3
                            return out
                        }
                        val fieldNum = b ushr 3
                        if (fieldNum != 1 && fieldNum != 2 && fieldNum != 15) {
                            state = 3
                            return out
                        }
                        currentTag = fieldNum
                        currentLength = 0
                        lengthBytesRead = 0
                        state = 1
                    }
                    1 -> { // LENGTH: varint
                        lengthBytesRead += 1
                        if (lengthBytesRead == 5 && (b and 0xF0) != 0) {
                            state = 3
                            return out
                        }
                        currentLength = currentLength or ((b and 0x7F) shl ((lengthBytesRead - 1) * 7))
                        if ((b and 0x80) == 0) {
                            if (currentLength < 0 || currentLength > 64 * 1024 * 1024) {
                                state = 3
                                return out
                            }
                            if (currentLength == 0) {
                                emitCurrent(out)
                                state = 0
                            } else {
                                messageBuffer = ByteArray(currentLength)
                                messageBytesRead = 0
                                state = 2
                            }
                        }
                    }
                    2 -> { // MESSAGE payload copy
                        val needed = currentLength - messageBytesRead
                        val avail = length - i
                        val toCopy = minOf(needed, avail)
                        chunk.copyInto(messageBuffer, destinationOffset = messageBytesRead, startIndex = i, endIndex = i + toCopy)
                        messageBytesRead += toCopy
                        i += toCopy - 1
                        if (messageBytesRead == currentLength) {
                            emitCurrent(out)
                            state = 0
                        }
                    }
                    else -> return out
                }
                i += 1
            }
            return out
        }

        private fun emitCurrent(out: MutableList<Frame>) {
            when (currentTag) {
                1 -> out.add(Frame.Message(messageBuffer))
                2 -> out.add(Frame.Status(decodeGoogleRpcStatus(messageBuffer)))
                15 -> { /* padding/keepalive */ }
            }
            messageBuffer = ByteArray(0)
            messageBytesRead = 0
            currentLength = 0
        }
    }

    // MARK: - Helpers

    private fun shortModelBadge(protoModel: String): String {
        val upper = protoModel.uppercase()
        return when {
            upper.contains("FLASH") -> "Flash"
            upper.contains("SONNET") -> "Sonnet"
            upper.contains("OPUS") -> "Opus"
            upper.contains("PRO") || upper.contains("M37") || upper.contains("M36") -> "Pro"
            else -> "Cloud"
        }
    }

    internal fun humanCronSummary(cron: String): String {
        val rawTokens = cron.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val parts = if (rawTokens.firstOrNull()?.let { it.startsWith("CRON_TZ=") || it.startsWith("TZ=") } == true) {
            rawTokens.drop(1)
        } else {
            rawTokens
        }
        if (parts.size < 5) return cron.ifEmpty { "Scheduled" }
        val min = parts[0]
        val hour = parts[1]
        val dow = parts[4]
        if (hour == "*" && min.all { it.isDigit() }) {
            return if (min == "0") "Hourly" else "Hourly :${min.padStart(2, '0')}"
        }
        val timeStr = if (hour.all { it.isDigit() } && min.all { it.isDigit() }) {
            "${hour.padStart(2, '0')}:${min.padStart(2, '0')}"
        } else {
            return parts.take(5).joinToString(" ")
        }
        return when (dow) {
            "*" -> "Daily $timeStr"
            "1-5" -> "Weekdays $timeStr"
            "0,6", "6,0" -> "Weekends $timeStr"
            else -> "Scheduled $timeStr"
        }
    }

    private fun formatRelativeTimeLabel(epochMs: Long, nowMs: Long): String {
        val diffSec = max(0L, (nowMs - epochMs) / 1000L)
        return when {
            diffSec < 60L -> "now"
            diffSec < 3600L -> "${diffSec / 60L}m"
            diffSec < 86_400L -> "${diffSec / 3600L}h"
            else -> "${diffSec / 86_400L}d"
        }
    }
}
