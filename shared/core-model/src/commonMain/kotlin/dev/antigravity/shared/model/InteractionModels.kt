package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Maps to `exa.cortex_pb.RequestedInteraction` (field 56 on `gemini_coder.Step`).
 * Authoritative specification of what interaction member the LanguageServer expects
 * in `HandleCascadeUserInteraction`.
 */
@Serializable
public data class RequestedInteraction(
    public val kind: MemberKind,
    public val permission: PermissionInteractionSpec? = null,
    public val filePermission: FilePermissionInteractionSpec? = null,
    public val runCommand: RunCommandInteractionSpec? = null,
    public val askQuestion: AskQuestionInteractionSpec? = null,
    public val executeUrl: ExecuteUrlInteractionSpec? = null,
    public val downloadUrl: DownloadUrlInteractionSpec? = null,
    public val browserUpload: BrowserUploadInteractionSpec? = null,
    public val workflowScript: WorkflowScriptInteractionSpec? = null,
    public val mcpServerName: String? = null,
    public val mcpToolName: String? = null,
    public val pluginName: String? = null,
    public val rawMemberKey: String? = null,
    public val rawSummary: String? = null,
    public val rawWireFieldNumber: Int? = null,
) {
    public val isUnrecognizedWireMember: Boolean
        get() = rawWireFieldNumber != null && rawMemberKey.isNullOrEmpty()

    @Serializable(with = MemberKindSerializer::class)
    public enum class MemberKind(public val wireKey: String) {
        DEPLOY("deploy"),
        RUN_COMMAND("runCommand"),
        OPEN_BROWSER_URL("openBrowserUrl"),
        RUN_EXTENSION_CODE("runExtensionCode"),
        EXECUTE_BROWSER_JAVASCRIPT("executeBrowserJavascript"),
        CAPTURE_BROWSER_SCREENSHOT("captureBrowserScreenshot"),
        CLICK_BROWSER_PIXEL("clickBrowserPixel"),
        BROWSER_ACTION("browserAction"),
        OPEN_BROWSER_SETUP("openBrowserSetup"),
        CONFIRM_BROWSER_SETUP("confirmBrowserSetup"),
        SEND_COMMAND_INPUT("sendCommandInput"),
        READ_URL_CONTENT("readUrlContent"),
        MCP("mcp"),
        FILE_PERMISSION("filePermission"),
        ELICITATION("elicitation"),
        PERMISSION("permission"),
        ASK_QUESTION("askQuestion"),
        APPROVAL_INTERACTION("approvalInteraction"),
        EXECUTE_URL("executeUrl"),
        DOWNLOAD_URL("downloadUrl"),
        BROWSER_UPLOAD("browserUpload"),
        WORKFLOW_SCRIPT("workflowScript");

        public companion object {
            public fun fromWireKey(raw: String): MemberKind? =
                entries.firstOrNull { it.wireKey.equals(raw, ignoreCase = true) }
        }
    }

    public object MemberKindSerializer : ResilientEnumSerializer<MemberKind>(
        serialName = "dev.antigravity.shared.model.RequestedInteraction.MemberKind",
        entriesProvider = { MemberKind.entries },
        fallbackProvider = { MemberKind.APPROVAL_INTERACTION },
        extraMatcher = { raw -> MemberKind.fromWireKey(raw) },
    )
}

@Serializable(with = PersistSuggestionTypeSerializer::class)
public enum class PersistSuggestionType(public val rawValue: Int) {
    UNSPECIFIED(0),
    SUGGESTED(1),
    BLOCKED(2);

    public companion object {
        public fun fromRaw(raw: Int): PersistSuggestionType =
            entries.firstOrNull { it.rawValue == raw } ?: SUGGESTED
    }
}

public object PersistSuggestionTypeSerializer : ResilientEnumSerializer<PersistSuggestionType>(
    serialName = "dev.antigravity.shared.model.PersistSuggestionType",
    entriesProvider = { PersistSuggestionType.entries },
    fallbackProvider = { PersistSuggestionType.SUGGESTED },
)

@Serializable
public data class PermissionInteractionSpec(
    public val action: String,
    public val target: String,
    public val suggestedPersistPattern: String? = null,
    public val persistSuggestionType: PersistSuggestionType = PersistSuggestionType.SUGGESTED,
    public val reason: String? = null,
    public val pluginName: String? = null,
    public val toolIconName: String? = null,
    public val actionDescription: String? = null,
    public val shellName: String? = null,
)

@Serializable
public data class ExecuteUrlInteractionSpec(
    public val url: String,
    public val domain: String,
    public val isRedirect: Boolean = false,
)

@Serializable
public data class DownloadUrlInteractionSpec(
    public val url: String,
    public val origin: String,
    public val fileName: String,
    public val mimeType: String = "application/octet-stream",
    public val destinationFolder: String = "~/Downloads",
)

@Serializable
public data class BrowserUploadInteractionSpec(
    public val origin: String,
    public val fileNames: List<String>,
)

@Serializable
public data class WorkflowScriptInteractionSpec(
    public val title: String,
    public val pythonScript: String,
    public val phaseNames: List<String> = emptyList(),
)

@Serializable
public data class FilePermissionInteractionSpec(
    public val absolutePathUri: String,
    public val isDirectory: Boolean = false,
    public val blockReason: String? = null,
)

@Serializable
public data class RunCommandInteractionSpec(
    public val proposedCommandLine: String,
    public val cwd: String,
    public val isDaemon: Boolean = false,
)

@Serializable
public data class AskQuestionInteractionSpec(
    public val question: String,
    public val options: List<String>,
    public val isMultiSelect: Boolean = false,
    public val optionIdByLabel: Map<String, String> = emptyMap(),
)

@Serializable
public data class StructuredQuestionStepItem(
    public val id: String,
    public val stepNumber: Int,
    public val shortTabTitle: String,
    public val questionTitle: String,
    public val options: List<String>,
    public val selectedOptions: Set<String> = emptySet(),
    public val customWriteIn: String = "",
    public val isCompleted: Boolean = false,
    public val isMultiSelect: Boolean = true,
)

/**
 * User decision mode when answering a permission gate or structured question.
 */
public sealed interface InteractionDecision {
    public data object AllowOnce : InteractionDecision
    public data object AllowWithBiometric : InteractionDecision
    public data object AlwaysAllowInTurn : InteractionDecision
    public data object AllowInConversation : InteractionDecision
    public data object AlwaysAllow : InteractionDecision
    public data class AllowWithModifiedCommand(public val commandLine: String) : InteractionDecision
    public data class AnswerQuestion(
        public val selectedOptions: List<String>,
        public val customWriteIn: String? = null,
    ) : InteractionDecision
    public data object Reject : InteractionDecision
}

/**
 * Strictly typed representation of `exa.cortex_pb.CascadeUserInteraction`.
 */
@Serializable
public data class CascadeUserInteractionPayload(
    public val cascadeId: String,
    public val stepIndex: Int,
    public val kind: RequestedInteraction.MemberKind,
    public val workspaceUri: String? = null,
    public val runCommand: RunCommandAnswer? = null,
    public val permission: PermissionAnswer? = null,
    public val filePermission: FilePermissionAnswer? = null,
    public val askQuestion: AskQuestionAnswer? = null,
    public val genericConfirm: Boolean? = null,
    public val approvalScope: String? = null,
    public val rawMemberKey: String? = null,
    public val trajectoryId: String? = null,
) {
    /** Authoritative `CascadeUserInteraction.trajectory_id` (falls back to [cascadeId]). */
    public val effectiveTrajectoryId: String
        get() = trajectoryId?.trim()?.takeIf { it.isNotEmpty() } ?: cascadeId
    @Serializable
    public data class RunCommandAnswer(
        public val confirm: Boolean,
        public val proposedCommandLine: String,
        public val submittedCommandLine: String,
        public val biometricVerified: Boolean = false,
    )

    @Serializable
    public data class PermissionAnswer(
        public val allow: Boolean,
        public val grantPatterns: List<String> = emptyList(),
        public val scope: String = "PERMISSION_SCOPE_ONCE",
    )

    @Serializable
    public data class FilePermissionAnswer(
        public val allow: Boolean,
        public val scope: String = "PERMISSION_SCOPE_ONCE",
        public val absolutePathUri: String? = null,
    )

    @Serializable
    public data class AskQuestionAnswer(
        public val selectedOptions: List<String>,
        public val customResponse: String? = null,
    )
}

/**
 * Shared Antigravity-Browser-aligned formatting for permission approval prompts
 * (human-readable question titles and clean `~/`-abbreviated paths without raw action prefixes).
 */
public object ApprovalDisplayFormatter {
    private val fileActions = setOf(
        "write_file",
        "edit_file",
        "read_file",
        "list_dir",
        "delete_file",
        "create_directory",
    )

    public fun isFileAction(action: String): Boolean =
        action.trim().lowercase() in fileActions

    public fun abbreviateHomePath(raw: String): String {
        val trimmed = raw.trim().removePrefix("file://")
        if (trimmed.isEmpty()) return ""
        val prefixes = listOf("/Users/", "/home/")
        for (prefix in prefixes) {
            if (trimmed.startsWith(prefix)) {
                val rest = trimmed.removePrefix(prefix)
                val slashIdx = rest.indexOf('/')
                return if (slashIdx > 0) {
                    "~/" + rest.substring(slashIdx + 1)
                } else if (rest.isNotEmpty() && !rest.contains('/')) {
                    "~"
                } else {
                    trimmed
                }
            }
        }
        val lower = trimmed.lowercase()
        if (lower.length >= 10 && lower[1] == ':' && lower.substring(2, 9) == "\\users\\") {
            val rest = trimmed.substring(9)
            val sepIdx = rest.indexOf('\\')
            if (sepIdx > 0) {
                return "~\\" + rest.substring(sepIdx + 1)
            }
        }
        return trimmed
    }

    public fun permissionQuestionTitle(
        action: String,
        fallbackDescription: String? = null,
        pluginName: String? = null,
        isZh: Boolean = false,
    ): String {
        return when (action.trim().lowercase()) {
            "write_file", "edit_file" ->
                if (isZh) "允许写入此路径？" else "Allow write access to this path?"
            "read_file" ->
                if (isZh) "允许读取此路径？" else "Allow read access to this path?"
            "list_dir" ->
                if (isZh) "允许访问此文件夹？" else "Allow access to this folder?"
            "delete_file" ->
                if (isZh) "允许删除此路径？" else "Allow deleting this path?"
            "create_directory" ->
                if (isZh) "允许创建此文件夹？" else "Allow creating this folder?"
            "unsandboxed" ->
                if (isZh) "允许在沙箱外运行此命令？" else "Allow running outside sandbox?"
            "command" ->
                if (isZh) "允许运行此命令？" else "Allow running this command?"
            else -> {
                val desc = fallbackDescription?.trim().orEmpty()
                if (desc.isNotEmpty()) {
                    desc
                } else {
                    val pluginSuffix = pluginName?.trim()?.takeIf { it.isNotEmpty() }?.let { " [$it]" }.orEmpty()
                    if (isZh) "允许执行此操作？$pluginSuffix" else "Allow this action?$pluginSuffix"
                }
            }
        }
    }

    public fun formattedPermissionTarget(action: String, target: String): String {
        val cleanAction = action.trim()
        val lowerAction = cleanAction.lowercase()
        val cleanTarget = target.trim()
        if (lowerAction == "command" || lowerAction == "unsandboxed") {
            return cleanTarget.ifEmpty { cleanAction }
        }
        if (lowerAction in fileActions) {
            return if (cleanTarget.isNotEmpty() && cleanTarget != "*") {
                abbreviateHomePath(cleanTarget)
            } else {
                cleanAction
            }
        }
        return when {
            cleanTarget.isNotEmpty() && cleanTarget != "*" -> "$cleanAction: $cleanTarget"
            cleanAction.isNotEmpty() -> cleanAction
            else -> ""
        }
    }
}
