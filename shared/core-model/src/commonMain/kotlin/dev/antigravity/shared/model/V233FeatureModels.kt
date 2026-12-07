package dev.antigravity.shared.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToInt

@Serializable
public data class ModelUsageQuota(
    public val planTierLabel: String = "Google AI Pro",
    public val usedPercent: Double = 0.0,
    public val refreshCountdownLabel: String = "",
    public val creditsRemaining: Int? = null,
    public val isQuotaWarning: Boolean = false,
    public val updatedAtEpochMs: Long = 0L,
    public val geminiWeeklyRemaining: Double = 1.0,
    public val geminiFiveHourRemaining: Double = 1.0,
    public val partnerWeeklyRemaining: Double = 1.0,
    public val partnerFiveHourRemaining: Double = 1.0,
    public val aiCreditOveragesEnabled: Boolean = false,
    public val geminiWeeklyResetLabel: String = "",
    public val geminiFiveHourResetLabel: String = "",
    public val partnerWeeklyResetLabel: String = "",
    public val partnerFiveHourResetLabel: String = "",
) {
    public val geminiWeeklyPercent: Int get() = (geminiWeeklyRemaining.coerceIn(0.0, 1.0) * 100.0).roundToInt()
    public val geminiFiveHourPercent: Int get() = (geminiFiveHourRemaining.coerceIn(0.0, 1.0) * 100.0).roundToInt()
    public val partnerWeeklyPercent: Int get() = (partnerWeeklyRemaining.coerceIn(0.0, 1.0) * 100.0).roundToInt()
    public val partnerFiveHourPercent: Int get() = (partnerFiveHourRemaining.coerceIn(0.0, 1.0) * 100.0).roundToInt()

    public fun resolvedGeminiWeeklyResetText(language: AppLanguage): String? =
        localizedResetLabel(geminiWeeklyResetLabel, language)

    public fun resolvedGeminiFiveHourResetText(language: AppLanguage): String? =
        localizedResetLabel(geminiFiveHourResetLabel.ifBlank { refreshCountdownLabel }, language)

    public fun resolvedPartnerWeeklyResetText(language: AppLanguage): String? =
        localizedResetLabel(partnerWeeklyResetLabel, language)

    public fun resolvedPartnerFiveHourResetText(language: AppLanguage): String? =
        localizedResetLabel(partnerFiveHourResetLabel, language)

    public companion object {
        /**
         * Formats an ISO-8601 UTC timestamp (e.g. `2026-12-10T16:00:00Z`) or raw epoch seconds/ms
         * into a compact duration token such as `6d 16h`, `2h 4m`, `45m`, or `<1m`.
         */
        public fun formatResetCountdownFromIso(isoOrRaw: String?, nowEpochMs: Long): String? {
            val trimmed = isoOrRaw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val targetMs = parseIso8601UtcToEpochMs(trimmed)
                ?: trimmed.toLongOrNull()?.let { raw -> if (raw > 10_000_000_000L) raw else raw * 1000L }
                ?: return null
            return formatResetCountdownMillis(targetEpochMs = targetMs, nowEpochMs = nowEpochMs)
        }

        public fun formatResetCountdownMillis(targetEpochMs: Long, nowEpochMs: Long): String {
            val remainingSec = ((targetEpochMs - nowEpochMs) / 1000L).coerceAtLeast(0L)
            if (remainingSec < 60L) return "<1m"
            val totalMinutes = remainingSec / 60L
            val days = totalMinutes / (60L * 24L)
            val hours = (totalMinutes % (60L * 24L)) / 60L
            val minutes = totalMinutes % 60L
            return when {
                days > 0L && hours > 0L -> "${days}d ${hours}h"
                days > 0L -> "${days}d"
                hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
                hours > 0L -> "${hours}h"
                else -> "${minutes}m"
            }
        }

        public fun localizedResetLabel(rawLabel: String?, language: AppLanguage): String? {
            val trimmed = rawLabel?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            val stripped = when {
                lower.startsWith("resets in ") -> trimmed.drop("resets in ".length).trim()
                lower.startsWith("resets ") -> trimmed.drop("resets ".length).trim()
                else -> trimmed
            }
            if (stripped.isEmpty()) return null
            val isDuration = DURATION_REGEX.matches(stripped) || stripped == "<1m"
            return if (language == AppLanguage.ZH_HANS) {
                if (stripped == "<1m") {
                    "即将重置"
                } else if (isDuration) {
                    val zh = stripped
                        .replace("d ", "天")
                        .replace("d", "天")
                        .replace("h ", "小时")
                        .replace("h", "小时")
                        .replace("m", "分钟")
                    "${zh}后重置"
                } else {
                    "$stripped 重置"
                }
            } else {
                if (isDuration) "Resets in $stripped" else "Resets $stripped"
            }
        }

        private val DURATION_REGEX = Regex("^(\\d+d(\\s+\\d+h)?|\\d+h(\\s+\\d+m)?|\\d+m)$")

        private fun parseIso8601UtcToEpochMs(iso: String): Long? {
            // Accepts YYYY-MM-DDTHH:MM:SS(.fraction)?(Z|+00:00|-00:00)
            val match = ISO_UTC_REGEX.matchEntire(iso) ?: return null
            val year = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val day = match.groupValues[3].toIntOrNull() ?: return null
            val hour = match.groupValues[4].toIntOrNull() ?: return null
            val minute = match.groupValues[5].toIntOrNull() ?: return null
            val second = match.groupValues[6].toIntOrNull() ?: return null
            if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..60) {
                return null
            }
            val tzSign = match.groupValues.getOrNull(7).orEmpty()
            val tzHour = match.groupValues.getOrNull(8)?.toIntOrNull() ?: 0
            val tzMin = match.groupValues.getOrNull(9)?.toIntOrNull() ?: 0
            val offsetSec = when (tzSign) {
                "+" -> (tzHour * 3600L + tzMin * 60L)
                "-" -> -(tzHour * 3600L + tzMin * 60L)
                else -> 0L
            }
            val days = daysFromCivil(year, month, day)
            val epochSec = days * 86_400L + hour * 3600L + minute * 60L + second - offsetSec
            return epochSec * 1000L
        }

        private val ISO_UTC_REGEX =
            Regex("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?(?:Z|([+-])(\\d{2}):?(\\d{2}))$")

        private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
            val y = year.toLong() - if (month <= 2) 1L else 0L
            val era = (if (y >= 0L) y else y - 399L) / 400L
            val yoe = y - era * 400L
            val m = month.toLong()
            val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
            val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
            return era * 146_097L + doe - 719_468L
        }
    }
}

@Serializable(with = PermissionRuleListKindSerializer::class)
public enum class PermissionRuleListKind {
    ALLOW,
    DENY,
}

public object PermissionRuleListKindSerializer : ResilientEnumSerializer<PermissionRuleListKind>(
    serialName = "dev.antigravity.shared.model.PermissionRuleListKind",
    entriesProvider = { PermissionRuleListKind.entries },
    fallbackProvider = { PermissionRuleListKind.DENY },
)

@Serializable(with = PermissionRuleActionSerializer::class)
public enum class PermissionRuleAction {
    COMMAND,
    FILE_READ,
    FILE_WRITE,
    MCP,
    BROWSER,
}

public object PermissionRuleActionSerializer : ResilientEnumSerializer<PermissionRuleAction>(
    serialName = "dev.antigravity.shared.model.PermissionRuleAction",
    entriesProvider = { PermissionRuleAction.entries },
    fallbackProvider = { PermissionRuleAction.COMMAND },
)

@Serializable
public data class PermissionRuleEntry(
    public val id: String,
    public val list: PermissionRuleListKind,
    public val action: PermissionRuleAction,
    public val target: String,
    public val note: String? = null,
)

@Serializable
public data class SubagentPayload(
    public val subagentId: String,
    public val role: String,
    public val typeName: String,
    public val modelLabel: String = "Gemini 4 Hydrogen",
    public val status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
    public val summary: String = "",
    public val waitingApprovalTitle: String? = null,
) {
    public val id: String get() = subagentId
}

@Serializable
public data class WorkflowPhaseItem(
    public val id: String,
    public val name: String,
    public val isCompleted: Boolean = false,
    public val isActive: Boolean = false,
    public val durationLabel: String? = null,
)

@Serializable
public data class DynamicWorkflowPayload(
    public val workflowId: String,
    public val description: String,
    public val pythonScript: String,
    public val currentPhase: String,
    public val completedAgents: Int,
    public val totalAgents: Int,
    public val phases: List<WorkflowPhaseItem> = emptyList(),
)

@Serializable
public data class SwarmMemberItem(
    public val name: String,
    public val role: String,
    public val status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
    public val currentTask: String? = null,
) {
    public val id: String get() = name
}

@Serializable
public data class SwarmBoardPost(
    public val id: String,
    public val author: String,
    public val channel: String = "general",
    public val body: String,
    public val timestampLabel: String = "just now",
)

@Serializable
public data class SwarmBoardPayload(
    public val swarmId: String,
    public val title: String,
    public val members: List<SwarmMemberItem> = emptyList(),
    public val posts: List<SwarmBoardPost> = emptyList(),
)

@Serializable
public data class McpToolCallPayload(
    public val serverName: String,
    public val toolName: String,
    public val pluginName: String? = null,
    public val argumentsPreview: String = "{}",
    public val resultPreview: String? = null,
    public val isError: Boolean = false,
)

@Serializable
public data class BackgroundTaskItem(
    public val id: String,
    public val title: String,
    public val commandOrKind: String,
    public val status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
    public val elapsedLabel: String = "",
)

@Serializable
public data class ConversationGoalItem(
    public val id: String,
    public val title: String,
    public val isCompleted: Boolean = false,
)

@Serializable
public data class GitHubPullRequestInfo(
    public val number: Int,
    public val title: String,
    public val url: String,
    public val state: String = "OPEN",
    public val checksStatus: String = "PASSING",
    public val ownerRepo: String = "",
    public val additions: Int = 0,
    public val deletions: Int = 0,
) {
    public val resolvedOwnerRepo: String
        get() = ownerRepo.ifBlank { extractOwnerRepoFromUrl(url) }

    public val canonicalKey: String
        get() = resolvedOwnerRepo.takeIf { it.isNotEmpty() }?.let { "${it.lowercase()}#$number" }
            ?: "$number-${url.lowercase()}"

    public val normalizedState: String
        get() = normalizeState(rawState = state)

    public val id: String get() = "$number-$url"

    public companion object {
        private val prUrlRegex = Regex(
            pattern = """https?://github\.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)/pull/([0-9]+)""",
            option = RegexOption.IGNORE_CASE,
        )

        public fun extractOwnerRepoFromUrl(url: String): String {
            val match = prUrlRegex.find(url) ?: return ""
            return match.groupValues.getOrNull(1).orEmpty()
        }

        public fun normalizeState(
            rawState: String?,
            merged: Boolean = false,
            draft: Boolean = false,
        ): String {
            if (merged) return "MERGED"
            return when (rawState?.trim()?.uppercase()) {
                "MERGED" -> "MERGED"
                "CLOSED" -> "CLOSED"
                "DRAFT" -> "DRAFT"
                "OPEN" -> if (draft) "DRAFT" else "OPEN"
                else -> if (draft) "DRAFT" else "UNKNOWN"
            }
        }
    }
}

@Serializable
public data class ConversationOverviewSnapshot(
    public val goals: List<ConversationGoalItem> = emptyList(),
    public val activeSubagents: List<SubagentPayload> = emptyList(),
    public val backgroundTasks: List<BackgroundTaskItem> = emptyList(),
    public val linkedPullRequests: List<GitHubPullRequestInfo> = emptyList(),
    public val changedFilesCount: Int = 0,
    public val totalAdditions: Int = 0,
    public val totalDeletions: Int = 0,
    public val modifiedFiles: List<String> = emptyList(),
    public val artifacts: List<ArtifactSnapshot> = emptyList(),
    public val documentLinks: List<String> = emptyList(),
)

@Serializable
public data class SideQuestionMessage(
    public val id: String,
    public val isUser: Boolean,
    public val text: String,
    public val createdAtEpochMs: Long = 0L,
)

@Serializable
public data class SideQuestionThread(
    public val parentCascadeId: String = "",
    public val messages: List<SideQuestionMessage> = emptyList(),
    public val isLoading: Boolean = false,
)

@Serializable(with = DiffCompareModeSerializer::class)
public enum class DiffCompareMode(public val displayTitle: String) {
    TURN("This Turn"),
    WORKING_TREE("Working Tree"),
    STAGED("Staged"),
    BRANCH_BASE("vs Base Branch"),
}

public object DiffCompareModeSerializer : ResilientEnumSerializer<DiffCompareMode>(
    serialName = "dev.antigravity.shared.model.DiffCompareMode",
    entriesProvider = { DiffCompareMode.entries },
    fallbackProvider = { DiffCompareMode.TURN },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        when (norm) {
            "perturn", "turn", "thisturn" -> DiffCompareMode.TURN
            "uncommitted", "workingtree" -> DiffCompareMode.WORKING_TREE
            "staged", "agentedits" -> DiffCompareMode.STAGED
            "branch", "branchbase", "vsbasebranch" -> DiffCompareMode.BRANCH_BASE
            else -> null
        }
    },
)

@Serializable(with = GitFileStatusLetterSerializer::class)
public enum class GitFileStatusLetter(public val code: String) {
    MODIFIED("M"),
    ADDED("A"),
    DELETED("D"),
    RENAMED("R"),
    UNTRACKED("U"),
}

public object GitFileStatusLetterSerializer : ResilientEnumSerializer<GitFileStatusLetter>(
    serialName = "dev.antigravity.shared.model.GitFileStatusLetter",
    entriesProvider = { GitFileStatusLetter.entries },
    fallbackProvider = { GitFileStatusLetter.MODIFIED },
    extraMatcher = { raw ->
        val upper = raw.trim().uppercase()
        GitFileStatusLetter.entries.firstOrNull { it.code == upper }
    },
)

@Serializable
public data class GitCommitDraft(
    public val message: String = "",
    public val amendLastCommit: Boolean = false,
    public val pushAfterCommit: Boolean = false,
    public val includeUnstaged: Boolean = true,
)

@Serializable
public data class GitCommitResult(
    public val commitHash: String,
    public val summary: String,
    public val pushed: Boolean = false,
    public val branchName: String = "main",
)

@Serializable
public data class VoiceTranscriptTurn(
    public val id: String,
    public val isUser: Boolean,
    public val text: String,
)

@Serializable
public data class VoiceCallTranscriptSummary(
    public val id: String,
    public val durationLabel: String,
    public val voiceName: String = "Kore",
    public val summaryText: String,
    public val turns: List<VoiceTranscriptTurn> = emptyList(),
)

@Serializable
public data class VoiceModeState(
    public val isActive: Boolean = false,
    public val isMuted: Boolean = false,
    public val selectedVoice: String = "Kore",
    public val liveTranscript: String = "",
    public val statusLabel: String = "Ready",
)

@Serializable
public data class SkillSummary(
    public val name: String,
    public val description: String,
    public val scope: String = "Workspace",
    public val isEnabled: Boolean = true,
) {
    public val id: String get() = name
}

@Serializable
public data class RuleSummary(
    public val name: String,
    public val scope: String = "Workspace",
    public val preview: String,
    public val isActive: Boolean = true,
) {
    public val id: String get() = name
}

@Serializable
public data class McpServerStatusItem(
    public val name: String,
    public val transport: String = "stdio",
    public val isConnected: Boolean = true,
    public val toolCount: Int = 0,
    public val errorMessage: String? = null,
    public val missingCommandHint: String? = null,
    public val oauthConnected: Boolean = true,
) {
    public val id: String get() = name
}

@Serializable
public data class PluginCatalogItem(
    public val id: String,
    public val name: String,
    public val summary: String,
    public val isInstalled: Boolean = false,
    public val isEnabled: Boolean = false,
    public val provider: String = name,
    public val isFeaturedPartner: Boolean = false,
    public val accountSignedIn: Boolean = false,
    public val mcpStartupError: String? = null,
    public val suggestedPrompts: List<String> = emptyList(),
    public val scope: String = "Global",
    public val directoryName: String = "",
    public val isBuiltIn: Boolean = false,
    public val skillCount: Int = 0,
    public val ruleCount: Int = 0,
    public val agentCount: Int = 0,
    public val mcpServerCount: Int = 0,
    public val hasHooks: Boolean = false,
)

@Serializable
public data class LifecycleHookItem(
    public val id: String,
    public val event: String,
    public val command: String,
    public val isEnabled: Boolean = true,
    public val matcher: String = "*",
    public val timeoutSeconds: Int = 60,
)

public enum class CustomizationsLoadPhase {
    IDLE,
    LOADING,
    LOADED,
    DISCONNECTED,
    UNSUPPORTED,
    ERROR,
}

@Serializable
public data class CustomizationsCatalog(
    public val skills: List<SkillSummary> = emptyList(),
    public val rules: List<RuleSummary> = emptyList(),
    public val mcpServers: List<McpServerStatusItem> = emptyList(),
    public val plugins: List<PluginCatalogItem> = emptyList(),
    public val hooks: List<LifecycleHookItem> = emptyList(),
    public val customAgents: List<String> = emptyList(),
    public val loadedTokensLabel: String = "",
    public val supportsPluginToggle: Boolean = false,
) {
    public val isEmpty: Boolean
        get() = skills.isEmpty() &&
            rules.isEmpty() &&
            mcpServers.isEmpty() &&
            plugins.isEmpty() &&
            hooks.isEmpty() &&
            customAgents.isEmpty()

    public companion object {
        public val empty: CustomizationsCatalog = CustomizationsCatalog()

        public val defaultCatalog: CustomizationsCatalog = CustomizationsCatalog(
            skills = listOf(
                SkillSummary(name = "go-testing", description = "Table-driven tests with -race", scope = "Global"),
                SkillSummary(name = "pr-summary", description = "Write PR descriptions from the diff", scope = "Global"),
                SkillSummary(name = "api-review", description = "Check handlers against API rules · .agents/skills", scope = "Workspace"),
                SkillSummary(name = "add-endpoint", description = "Scaffold handler + test + route · .agents/skills", scope = "Workspace"),
                SkillSummary(name = "firebase:deploy", description = "From plugin firebase", scope = "Plugin"),
            ),
            rules = listOf(
                RuleSummary(name = "AGENTS.md", scope = "Workspace", preview = "KMP shared core parity & 4-gate ESDD verification."),
                RuleSummary(name = "go-concurrency.md", scope = "Workspace", preview = "Always inject Clock interfaces; avoid package-level mutable state."),
                RuleSummary(name = "api-errors.md", scope = "Workspace", preview = "Return RFC 9457 Problem JSON with Retry-After on 429 responses."),
                RuleSummary(name = "security-baseline.md", scope = "Global", preview = "Never commit credentials or bypass sandbox permission checks."),
            ),
            mcpServers = listOf(
                McpServerStatusItem(name = "firebase", transport = "remote-oauth", isConnected = true, toolCount = 12, oauthConnected = true),
                McpServerStatusItem(name = "datadog", transport = "remote-api", isConnected = false, toolCount = 0, errorMessage = "MCP needs an API key", oauthConnected = false),
            ),
            plugins = listOf(
                PluginCatalogItem(
                    id = "plugin-firebase",
                    name = "Firebase",
                    summary = "2 skills · 1 MCP server",
                    isInstalled = true,
                    isEnabled = true,
                    provider = "Firebase",
                    isFeaturedPartner = true,
                    accountSignedIn = true,
                    suggestedPrompts = listOf("Deploy preview channel"),
                    scope = "Global",
                    directoryName = "firebase",
                    skillCount = 2,
                    mcpServerCount = 1,
                ),
                PluginCatalogItem(
                    id = "plugin-datadog",
                    name = "Datadog",
                    summary = "MCP needs an API key",
                    isInstalled = true,
                    isEnabled = false,
                    provider = "Datadog",
                    isFeaturedPartner = true,
                    accountSignedIn = false,
                    mcpStartupError = "MCP needs an API key",
                    scope = "Workspace",
                    directoryName = "datadog",
                    mcpServerCount = 1,
                ),
            ),
            hooks = listOf(
                LifecycleHookItem(
                    id = "hook-pre-tool",
                    event = "PreToolUse",
                    command = "scripts/verify-safe-cmd.sh",
                    isEnabled = true,
                    matcher = "run_command",
                    timeoutSeconds = 30,
                ),
            ),
            customAgents = listOf("go-reviewer"),
            loadedTokensLabel = "6.2k tokens",
            supportsPluginToggle = true,
        )
    }
}

@Serializable(with = InterfaceLayoutModeSerializer::class)
public enum class InterfaceLayoutMode(public val displayTitle: String) {
    COMPACT("Compact"),
    COMFORTABLE("Comfortable"),
}

public object InterfaceLayoutModeSerializer : ResilientEnumSerializer<InterfaceLayoutMode>(
    serialName = "dev.antigravity.shared.model.InterfaceLayoutMode",
    entriesProvider = { InterfaceLayoutMode.entries },
    fallbackProvider = { InterfaceLayoutMode.COMFORTABLE },
)

@Serializable(with = AppAppearanceModeSerializer::class)
public enum class AppAppearanceMode(public val displayTitle: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

public object AppAppearanceModeSerializer : ResilientEnumSerializer<AppAppearanceMode>(
    serialName = "dev.antigravity.shared.model.AppAppearanceMode",
    entriesProvider = { AppAppearanceMode.entries },
    fallbackProvider = { AppAppearanceMode.SYSTEM },
)

@Serializable(with = AppLanguageSerializer::class)
public enum class AppLanguage(
    public val displayTitle: String,
    public val languageTag: String,
) {
    ENGLISH("English", "en"),
    ZH_HANS("简体中文", "zh-Hans");

    public val isChinese: Boolean
        get() = this == ZH_HANS

    public fun t(en: String, zh: String): String = if (isChinese) zh else en

    public companion object {
        public fun fromTag(raw: String?): AppLanguage {
            val norm = normalizeResilientEnumToken(raw.orEmpty())
            return when (norm) {
                "zh", "zhcn", "zhhans", "chinese", "简体中文" -> ZH_HANS
                else -> ENGLISH
            }
        }
    }
}

public object AppLanguageSerializer : ResilientEnumSerializer<AppLanguage>(
    serialName = "dev.antigravity.shared.model.AppLanguage",
    entriesProvider = { AppLanguage.entries },
    fallbackProvider = { AppLanguage.ENGLISH },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        when (norm) {
            "en", "english", "enus" -> AppLanguage.ENGLISH
            "zh", "zhcn", "zhhans", "chinese", "简体中文" -> AppLanguage.ZH_HANS
            else -> null
        }
    },
)

/**
 * Upstream `exa.cortex_pb.MessageDeliveryStrategy` controlling how follow-up messages are delivered
 * while an agent is actively running a turn.
 *
 * - [NEXT_INVOCATION] (`1`): Step-boundary steering ("Steer" / "Send Immediately") — lets the active
 *   tool call finish safely, then injects the user's message right before the next model invocation.
 * - [WHEN_IDLE] (`2`): FIFO queue ("Queue") — holds the message until the current turn finishes.
 */
@Serializable(with = MessageDeliveryStrategySerializer::class)
public enum class MessageDeliveryStrategy(
    public val protoInt: Int,
    public val protoWireName: String,
) {
    UNSPECIFIED(0, "MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED"),
    NEXT_INVOCATION(1, "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"),
    WHEN_IDLE(2, "MESSAGE_DELIVERY_STRATEGY_WHEN_IDLE");

    public val isSteer: Boolean get() = this == NEXT_INVOCATION

    public fun localizedTitle(lang: AppLanguage): String = when (this) {
        NEXT_INVOCATION -> lang.t("Steer (Send Immediately)", "即时引导 (Steer)")
        WHEN_IDLE -> lang.t("Queue", "排队等待 (Queue)")
        UNSPECIFIED -> lang.t("Default", "默认")
    }

    public fun localizedDescription(lang: AppLanguage): String = when (this) {
        NEXT_INVOCATION -> lang.t(
            "Inject at the next step boundary without stopping active tools.",
            "不中断正在执行的工具，在下一步模型推理前即时注入你的引导消息。",
        )
        WHEN_IDLE -> lang.t(
            "Hold follow-up messages until the current turn completes.",
            "保留待发消息，等待当前轮次完全结束后按顺序自动发送。",
        )
        UNSPECIFIED -> ""
    }

    public companion object {
        public fun fromProtoInt(value: Int): MessageDeliveryStrategy = when (value) {
            1 -> NEXT_INVOCATION
            2 -> WHEN_IDLE
            else -> UNSPECIFIED
        }

        public fun fromRawOrWire(raw: String?): MessageDeliveryStrategy {
            val cleaned = raw?.trim()?.uppercase().orEmpty()
            if (cleaned.isEmpty()) return UNSPECIFIED
            entries.firstOrNull { it.name == cleaned || it.protoWireName == cleaned }?.let { return it }
            return when {
                cleaned.contains("NEXT_INVOCATION") ||
                    cleaned.contains("STEER") ||
                    cleaned.contains("IMMEDIATE") -> NEXT_INVOCATION
                cleaned.contains("WHEN_IDLE") ||
                    cleaned.contains("QUEUE") -> WHEN_IDLE
                else -> UNSPECIFIED
            }
        }
    }
}

public object MessageDeliveryStrategySerializer : ResilientEnumSerializer<MessageDeliveryStrategy>(
    serialName = "dev.antigravity.shared.model.MessageDeliveryStrategy",
    entriesProvider = { MessageDeliveryStrategy.entries },
    fallbackProvider = { MessageDeliveryStrategy.UNSPECIFIED },
    extraMatcher = { raw -> MessageDeliveryStrategy.fromRawOrWire(raw) },
)

@Serializable
public data class AppAppearancePreferences(
    public val layoutMode: InterfaceLayoutMode = InterfaceLayoutMode.COMFORTABLE,
    public val appearanceMode: AppAppearanceMode = AppAppearanceMode.SYSTEM,
    public val collapsedProjectIds: Set<String> = emptySet(),
    public val pinnedProjectIds: Set<String> = emptySet(),
    public val globalPermissionPreset: AgentPermissionPreset = AgentPermissionPreset.DEFAULT_POLICY,
    public val useDynamicColor: Boolean = false,
    public val language: AppLanguage = AppLanguage.ENGLISH,
    public val notificationsEnabled: Boolean = true,
    public val suppressManualStopNotification: Boolean = true,
    public val liveUpdatesEnabled: Boolean = true,
    public val queuedMessageDeliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.WHEN_IDLE,
)

/**
 * Emitted by KMP whenever a live conversation transitions into a user-notifiable status
 * (waiting approval, blocked gate, natural completion, or error).
 */
@Serializable
public data class ConversationNotificationEvent(
    public val id: String,
    public val cascadeId: String,
    public val title: String,
    public val previousStatus: CortexStepStatus,
    public val newStatus: CortexStepStatus,
    public val stepIndex: Int = 1,
    public val totalSteps: Int = 1,
    public val pendingActionPreview: String? = null,
    public val isApproval: Boolean = (newStatus == CortexStepStatus.WAITING || newStatus == CortexStepStatus.BLOCKED),
)

/**
 * Single cross-platform policy determining whether a conversation status transition
 * should trigger a local approval / completion / error notification.
 */
public object NotificationTransitionPolicy {
    public fun shouldNotify(
        previousStatus: CortexStepStatus,
        newStatus: CortexStepStatus,
        wasManuallyCancelled: Boolean,
        notificationsEnabled: Boolean = true,
        suppressManualStopNotification: Boolean = true,
        hasNewWaitingInteraction: Boolean = false,
    ): Boolean {
        if (!notificationsEnabled) return false
        if (wasManuallyCancelled && suppressManualStopNotification) return false
        if (previousStatus == newStatus) {
            return hasNewWaitingInteraction &&
                (newStatus == CortexStepStatus.WAITING || newStatus == CortexStepStatus.BLOCKED)
        }
        val settledFromActiveRun = (
            previousStatus == CortexStepStatus.IN_PROGRESS ||
                previousStatus == CortexStepStatus.PENDING
            ) && newStatus == CortexStepStatus.UNSPECIFIED
        return newStatus == CortexStepStatus.WAITING ||
            newStatus == CortexStepStatus.BLOCKED ||
            newStatus == CortexStepStatus.DONE ||
            newStatus == CortexStepStatus.ERROR ||
            settledFromActiveRun
    }
}

@Serializable
public data class QueuedMessageItem(
    public val id: String,
    public val text: String,
    public val attachments: List<ComposerAttachmentChip> = emptyList(),
    public val createdAtEpochMs: Long = 0L,
    public val cascadeId: String = "",
)

@Serializable
public data class ConversationTurnSummary(
    public val turnIndex: Int,
    public val startStepIndex: Int,
    public val endStepIndex: Int,
    public val userPromptPreview: String,
    public val changedFileCount: Int = 0,
) {
    public constructor(
        turnIndex: Int,
        title: String,
        stepStartIndex: Int,
        stepEndIndex: Int,
        changedFileCount: Int = 0,
    ) : this(
        turnIndex = turnIndex,
        startStepIndex = stepStartIndex,
        endStepIndex = stepEndIndex,
        userPromptPreview = title,
        changedFileCount = changedFileCount,
    )

    public val id: String get() = "turn-$turnIndex"
    public val title: String get() = userPromptPreview
    public val stepStartIndex: Int get() = startStepIndex
    public val stepEndIndex: Int get() = endStepIndex
}

// MARK: - Jupyter Notebook (.ipynb) & Image Region Comments (v2.27 - v2.33)

@Serializable(with = JupyterCellKindSerializer::class)
public enum class JupyterCellKind {
    MARKDOWN,
    CODE,
    RAW,
}

public object JupyterCellKindSerializer : ResilientEnumSerializer<JupyterCellKind>(
    serialName = "dev.antigravity.shared.model.JupyterCellKind",
    entriesProvider = { JupyterCellKind.entries },
    fallbackProvider = { JupyterCellKind.RAW },
)

@Serializable
public data class JupyterCellOutput(
    public val id: String,
    public val text: String? = null,
    public val imageBase64Png: String? = null,
    public val errorName: String? = null,
    public val errorValue: String? = null,
)

@Serializable
public data class JupyterNotebookCell(
    public val id: String,
    public val cellType: JupyterCellKind,
    public val executionCount: Int? = null,
    public val source: String,
    public val outputs: List<JupyterCellOutput> = emptyList(),
)

@Serializable
public data class JupyterNotebookDocument(
    public val kernelName: String = "python3",
    public val cells: List<JupyterNotebookCell> = emptyList(),
) {
    public companion object {
        private val parserJson = Json { ignoreUnknownKeys = true }

        /**
         * Pure KMP parser for standard `.ipynb` JSON documents into [JupyterNotebookDocument].
         */
        public fun parse(jsonString: String): JupyterNotebookDocument? {
            val root = runCatching { parserJson.parseToJsonElement(jsonString) as? JsonObject }.getOrNull()
                ?: return null
            val metadata = root["metadata"] as? JsonObject
            val kernelspec = metadata?.get("kernelspec") as? JsonObject
            val kernelName = (kernelspec?.get("display_name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: (kernelspec?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "python3"

            val rawCells = root["cells"] as? JsonArray ?: JsonArray(emptyList())
            val parsedCells = rawCells.mapIndexedNotNull { idx, cellEl ->
                val cell = cellEl as? JsonObject ?: return@mapIndexedNotNull null
                val typeRaw = (cell["cell_type"] as? JsonPrimitive)?.contentOrNull ?: "code"
                val cellType = decodeResilientEnumOrDefault(
                    raw = typeRaw,
                    values = JupyterCellKind.entries,
                    fallback = JupyterCellKind.CODE,
                )
                val execCount = (cell["execution_count"] as? JsonPrimitive)?.intOrNull
                val source = joinJsonStringOrArray(cell["source"]) ?: ""
                val rawOutputs = cell["outputs"] as? JsonArray ?: JsonArray(emptyList())
                val outputs = rawOutputs.mapIndexedNotNull { oIdx, outEl ->
                    val out = outEl as? JsonObject ?: return@mapIndexedNotNull null
                    val outType = (out["output_type"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
                    when {
                        outType == "stream" -> JupyterCellOutput(
                            id = "$idx-o-$oIdx",
                            text = joinJsonStringOrArray(out["text"]),
                        )
                        outType == "error" -> JupyterCellOutput(
                            id = "$idx-o-$oIdx",
                            errorName = (out["ename"] as? JsonPrimitive)?.contentOrNull,
                            errorValue = (out["evalue"] as? JsonPrimitive)?.contentOrNull,
                        )
                        out["data"] is JsonObject -> {
                            val dataObj = out["data"] as JsonObject
                            JupyterCellOutput(
                                id = "$idx-o-$oIdx",
                                text = joinJsonStringOrArray(dataObj["text/plain"]),
                                imageBase64Png = (dataObj["image/png"] as? JsonPrimitive)?.contentOrNull,
                            )
                        }
                        else -> null
                    }
                }
                JupyterNotebookCell(
                    id = (cell["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "cell-$idx",
                    cellType = cellType,
                    executionCount = execCount,
                    source = source,
                    outputs = outputs,
                )
            }
            return JupyterNotebookDocument(kernelName = kernelName, cells = parsedCells)
        }

        private fun joinJsonStringOrArray(element: kotlinx.serialization.json.JsonElement?): String? = when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("")
            else -> null
        }
    }
}

@Serializable
public data class ImageRegionComment(
    public val id: String,
    public val artifactPath: String,
    public val normalizedX: Double,
    public val normalizedY: Double,
    public val normalizedWidth: Double,
    public val normalizedHeight: Double,
    public val body: String,
    public val author: String = "You",
    public val createdAtEpochMs: Long = 0L,
)

/**
 * Upstream `exa.language_server_pb.CodeRevertActionType` returned by
 * `LanguageServerService/GetRevertPreview` or derived locally for Cloud sessions.
 */
@Serializable(with = RevertCodeActionTypeSerializer::class)
public enum class RevertCodeActionType(
    public val protoWireName: String,
) {
    UNSPECIFIED("CODE_REVERT_ACTION_TYPE_UNSPECIFIED"),
    MODIFY("CODE_REVERT_ACTION_TYPE_MODIFY"),
    CREATE("CODE_REVERT_ACTION_TYPE_CREATE"),
    DELETE("CODE_REVERT_ACTION_TYPE_DELETE");

    public fun localizedBadge(lang: AppLanguage): String = when (this) {
        CREATE -> lang.t("Create", "还原新建")
        DELETE -> lang.t("Delete", "删除")
        MODIFY, UNSPECIFIED -> lang.t("Modified", "还原修改")
    }

    public companion object {
        public fun fromRawOrWire(raw: String?): RevertCodeActionType {
            val cleaned = raw?.trim()?.uppercase().orEmpty()
            if (cleaned.isEmpty()) return UNSPECIFIED
            entries.firstOrNull { it.name == cleaned || it.protoWireName == cleaned }?.let { return it }
            return when {
                cleaned == "1" || cleaned.contains("MODIFY") -> MODIFY
                cleaned == "2" || cleaned.contains("CREATE") -> CREATE
                cleaned == "3" || cleaned.contains("DELETE") -> DELETE
                else -> UNSPECIFIED
            }
        }
    }
}

public object RevertCodeActionTypeSerializer : ResilientEnumSerializer<RevertCodeActionType>(
    serialName = "dev.antigravity.shared.model.RevertCodeActionType",
    entriesProvider = { RevertCodeActionType.entries },
    fallbackProvider = { RevertCodeActionType.UNSPECIFIED },
    extraMatcher = { raw -> RevertCodeActionType.fromRawOrWire(raw) },
)

@Serializable
public data class RevertFilePreview(
    public val fileUri: String,
    public val displayPath: String,
    public val actionType: RevertCodeActionType = RevertCodeActionType.MODIFY,
    public val additions: Int = 0,
    public val deletions: Int = 0,
)

@Serializable
public data class RevertPreviewResult(
    public val files: List<RevertFilePreview> = emptyList(),
    public val errorMessage: String? = null,
    public val supportsConversationOnly: Boolean = true,
    public val isDerivedLocally: Boolean = false,
)

/**
 * Derives affected workspace files locally from cached steps after [targetStepIndex],
 * matching Antigravity Browser's client-side Cloud preview (`Mc2QKe`).
 */
public fun deriveLocalRevertFilePreviews(
    steps: List<CascadeStep>,
    targetStepIndex: Int,
): List<RevertFilePreview> {
    val byUri = LinkedHashMap<String, RevertFilePreview>()
    val sorted = steps
        .asSequence()
        .filter { it.stepIndex > targetStepIndex }
        .sortedBy { it.stepIndex }
    for (step in sorted) {
        if (step.type != CortexStepType.CODE_ACTION) continue
        if (step.status != CortexStepStatus.DONE) continue
        val ca = step.codeAction ?: continue
        if (ca.isArtifactFile || !ca.hasResolvedFilePath) continue
        val uri = ca.targetFileUri.trim()
        if (uri.isEmpty()) continue
        val existing = byUri[uri]
        if (existing == null) {
            val inferredAction = when {
                ca.additions > 0 && ca.deletions == 0 && ca.description.contains("create", ignoreCase = true) ->
                    RevertCodeActionType.DELETE
                ca.deletions > 0 && ca.additions == 0 && ca.description.contains("delete", ignoreCase = true) ->
                    RevertCodeActionType.CREATE
                else -> RevertCodeActionType.MODIFY
            }
            byUri[uri] = RevertFilePreview(
                fileUri = uri,
                displayPath = ca.fileName.ifBlank { uri },
                actionType = inferredAction,
                additions = ca.additions.coerceAtLeast(0),
                deletions = ca.deletions.coerceAtLeast(0),
            )
        } else {
            byUri[uri] = existing.copy(
                additions = existing.additions + ca.additions.coerceAtLeast(0),
                deletions = existing.deletions + ca.deletions.coerceAtLeast(0),
            )
        }
    }
    return byUri.values.toList()
}

/**
 * Returns `true` when a conversation step is eligible for the Revert ("Undo to this point") action,
 * aligned with Antigravity Browser (`shd` + `Lhd`):
 * - Only delivered user-input steps (`USER_INPUT`, not queued in outbox, not failed/pending).
 * - On Cloud (`remote`) sessions, interrupting steer steps sent while the agent was running are
 *   not revertible.
 */
public fun canRevertUserStep(
    step: CascadeStep,
    isCloudConversation: Boolean,
): Boolean {
    if (step.type != CortexStepType.USER_INPUT) return false
    if (step.isQueuedInOutbox) return false
    if (step.status == CortexStepStatus.ERROR || step.status == CortexStepStatus.PENDING) return false
    if (isCloudConversation && step.deliveryStrategy.isSteer) return false
    return true
}

/**
 * Upstream `exa.language_server_pb.ForkTarget` enum shared by both
 * `LanguageServerService/ForkConversation` and `JetskiRemoteAgentProxyService/ForkConversation`.
 */
@Serializable(with = ForkConversationTargetSerializer::class)
public enum class ForkConversationTarget(
    public val wireValue: String,
    public val protoValue: Int,
) {
    UNSPECIFIED("FORK_TARGET_UNSPECIFIED", 0),
    CURRENT_WORKSPACE("FORK_TARGET_CURRENT_WORKSPACE", 1),
    NEW_WORKTREE("FORK_TARGET_NEW_WORKTREE", 2),
    NEW_WORKSPACE("FORK_TARGET_NEW_WORKSPACE", 3);

    public companion object {
        public fun fromRawOrWire(raw: String?): ForkConversationTarget {
            val cleaned = raw?.trim()?.uppercase().orEmpty()
            if (cleaned.isEmpty()) return UNSPECIFIED
            entries.firstOrNull { it.wireValue == cleaned || it.name == cleaned }?.let { return it }
            return when {
                cleaned == "1" || cleaned.contains("CURRENT_WORKSPACE") -> CURRENT_WORKSPACE
                cleaned == "2" || cleaned.contains("WORKTREE") -> NEW_WORKTREE
                cleaned == "3" || cleaned.contains("NEW_WORKSPACE") -> NEW_WORKSPACE
                else -> UNSPECIFIED
            }
        }

        public fun fromProtoValue(value: Int): ForkConversationTarget =
            entries.firstOrNull { it.protoValue == value } ?: UNSPECIFIED
    }
}

public object ForkConversationTargetSerializer : ResilientEnumSerializer<ForkConversationTarget>(
    serialName = "dev.antigravity.shared.model.ForkConversationTarget",
    entriesProvider = { ForkConversationTarget.entries },
    fallbackProvider = { ForkConversationTarget.UNSPECIFIED },
    extraMatcher = { raw -> ForkConversationTarget.fromRawOrWire(raw) },
)

/**
 * Result returned by `LanguageServerService/ForkConversation` (Desktop/Relay) or
 * `JetskiRemoteAgentProxyService/ForkConversation` (Cloud Direct).
 */
@Serializable
public data class ForkConversationResult(
    public val newCascadeId: String,
    public val newWorkspaceUri: String = "",
    public val newWorkspaceName: String = "",
    public val forkedAtStepIndex: Int = -1,
    public val newProjectId: String = "",
    public val newEnvironmentId: String = "",
    public val warnings: List<String> = emptyList(),
)

/**
 * Returns `true` when a completed assistant response step is eligible for Fork Conversation,
 * aligned with Antigravity Browser 2.38.0 (`Zhd` / `ZP`):
 * - Must be a completed `PLANNER_RESPONSE` or `NOTIFY_USER` with non-blank prose and a valid `stepIndex >= 0`.
 * - Hidden on Cloud (`remote`) conversations where Antigravity 2.38.0 `remoteConversationCapabilities.fork` is `false`.
 */
public fun canForkAssistantStep(
    step: CascadeStep,
    isCloudConversation: Boolean,
    isStepActivelyStreaming: Boolean = false,
): Boolean {
    if (isCloudConversation) return false
    if (isStepActivelyStreaming) return false
    if (step.type != CortexStepType.PLANNER_RESPONSE && step.type != CortexStepType.NOTIFY_USER) return false
    if (step.stepIndex < 0) return false
    if (step.status == CortexStepStatus.ERROR ||
        step.status == CortexStepStatus.PENDING ||
        step.status == CortexStepStatus.IN_PROGRESS
    ) {
        return false
    }
    val responseText = step.plannerResponse?.response
    if (responseText.isNullOrBlank()) return false
    return true
}

/**
 * Computes the available Fork Conversation targets for a Desktop/Relay conversation,
 * matching Antigravity Browser 2.38.0 (`Uhd` + `productCopy`):
 * - Always offers `CURRENT_WORKSPACE` ("Fork in Current Folder").
 * - Offers `NEW_WORKTREE` ("Fork in New Git Worktree") when the conversation is attached to a workspace folder.
 */
public fun availableForkTargets(hasWorkspace: Boolean): List<ForkConversationTarget> =
    if (hasWorkspace) {
        listOf(ForkConversationTarget.CURRENT_WORKSPACE, ForkConversationTarget.NEW_WORKTREE)
    } else {
        listOf(ForkConversationTarget.CURRENT_WORKSPACE)
    }
