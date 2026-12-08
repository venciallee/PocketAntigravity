package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

@Serializable(with = PrimaryTabSerializer::class)
public enum class PrimaryTab(public val displayTitle: String) {
    AGENTS("Agents"),
    AUTOMATIONS("Automations"),
    SETTINGS("Settings"),
}

public object PrimaryTabSerializer : ResilientEnumSerializer<PrimaryTab>(
    serialName = "dev.antigravity.shared.model.PrimaryTab",
    entriesProvider = { PrimaryTab.entries },
    fallbackProvider = { PrimaryTab.AGENTS },
)

@Serializable(with = EsddVerifySceneCaseSerializer::class)
public enum class EsddVerifySceneCase(public val rawValue: String) {
    AGENTS_HOME("UE01_AGENTS_HOME"),
    SIDEBAR_DRAWER("UE01B_SIDEBAR_DRAWER"),
    DISPLAY_OPTIONS("UE02_DISPLAY_OPTIONS"),
    CONTEXT_MENU_PIN("UE03_CONTEXT_MENU_PIN"),
    CREATE_PROJECT("UE05_CREATE_PROJECT"),
    AUTOMATIONS("UE06_AUTOMATIONS"),
    AUTOMATION_DETAIL("UE06B_AUTOMATION_DETAIL"),
    AUTOMATION_EDIT("UE06C_AUTOMATION_EDIT"),
    CHAT_AND_COMPOSER("UE07_CHAT_AND_COMPOSER"),
    PERMISSIONS_PRESET("UE07B_PERMISSIONS_PRESET"),
    ADD_CONTEXT("UE08_ADD_CONTEXT"),
    SLASH_MENU("UE08B_SLASH_MENU"),
    MODEL_AND_MODE("UE09_MODEL_AND_MODE"),
    STRUCTURED_QUESTION("UE10_STRUCTURED_QUESTION"),
    PLAN_REVIEW("UE11_PLAN_REVIEW"),
    TURN_DIFF_REVIEW("UE12_TURN_DIFF_REVIEW"),
    LIVE_ACTIVITY_SPEC("UE13_LIVE_ACTIVITY_SPEC"),
    RULES_AND_SKILLS("UE14_RULES_AND_SKILLS"),
    SETTINGS("UE15_SETTINGS"),
}

public object EsddVerifySceneCaseSerializer : ResilientEnumSerializer<EsddVerifySceneCase>(
    serialName = "dev.antigravity.shared.model.EsddVerifySceneCase",
    entriesProvider = { EsddVerifySceneCase.entries },
    fallbackProvider = { EsddVerifySceneCase.AGENTS_HOME },
    extraMatcher = { raw -> EsddVerifySceneCase.entries.firstOrNull { it.rawValue.equals(raw, ignoreCase = true) } },
)

@Serializable(with = AgentsQuickFilterSerializer::class)
public enum class AgentsQuickFilter(public val displayTitle: String) {
    ALL("All"),
    RUNNING("Running"),
    NEEDS_YOU("Needs you"),
    UNREAD("Unread"),
}

public object AgentsQuickFilterSerializer : ResilientEnumSerializer<AgentsQuickFilter>(
    serialName = "dev.antigravity.shared.model.AgentsQuickFilter",
    entriesProvider = { AgentsQuickFilter.entries },
    fallbackProvider = { AgentsQuickFilter.ALL },
)

@Serializable(with = DisplayGroupBySerializer::class)
public enum class DisplayGroupBy(public val displayTitle: String) {
    PROJECT("Project"),
    HOST("Host"),
    NONE("None"),
}

public object DisplayGroupBySerializer : ResilientEnumSerializer<DisplayGroupBy>(
    serialName = "dev.antigravity.shared.model.DisplayGroupBy",
    entriesProvider = { DisplayGroupBy.entries },
    fallbackProvider = { DisplayGroupBy.PROJECT },
)

@Serializable(with = ConversationSortFieldSerializer::class)
public enum class ConversationSortField(public val displayTitle: String) {
    LAST_UPDATED("Last Updated"),
    DATE_CREATED("Date Created"),
    TITLE("Title"),
}

public object ConversationSortFieldSerializer : ResilientEnumSerializer<ConversationSortField>(
    serialName = "dev.antigravity.shared.model.ConversationSortField",
    entriesProvider = { ConversationSortField.entries },
    fallbackProvider = { ConversationSortField.LAST_UPDATED },
)

@Serializable
public data class AgentDisplayOptions(
    public val groupBy: DisplayGroupBy = DisplayGroupBy.PROJECT,
    public val sortBy: ConversationSortField = ConversationSortField.LAST_UPDATED,
    public val newestFirst: Boolean = true,
    public val sortProjectsOrder: String = "Custom Order",
    public val filterScopeLabel: String = "All conversations",
    public val densityLabel: String = "Comfortable · Previews",
    public val autoPinOnMessage: Boolean = false,
    public val archivedOnly: Boolean = false,
)

@Serializable(with = ProjectRuntimeTargetSerializer::class)
public enum class ProjectRuntimeTarget(public val displayTitle: String) {
    MAC_BOOK_PRO("Desktop"),
    CLOUD("Cloud");

    public val isLocalDevice: Boolean
        get() = this == MAC_BOOK_PRO

    public val isCloud: Boolean
        get() = this == CLOUD

    public val descriptionText: String
        get() = when (this) {
            MAC_BOOK_PRO -> "Runs locally on your paired desktop device with direct filesystem access."
            CLOUD -> "Runs in its own cloud VM and keeps working while your computer sleeps."
        }
}

public object ProjectRuntimeTargetSerializer : ResilientEnumSerializer<ProjectRuntimeTarget>(
    serialName = "dev.antigravity.shared.model.ProjectRuntimeTarget",
    entriesProvider = { ProjectRuntimeTarget.entries },
    fallbackProvider = { ProjectRuntimeTarget.CLOUD },
)

@Serializable(with = ProjectSourceKindSerializer::class)
public enum class ProjectSourceKind(public val displayTitle: String) {
    NONE("None"),
    GITHUB_REPO("GitHub repository"),
    DRIVE_FOLDER("Drive folder"),
}

public object ProjectSourceKindSerializer : ResilientEnumSerializer<ProjectSourceKind>(
    serialName = "dev.antigravity.shared.model.ProjectSourceKind",
    entriesProvider = { ProjectSourceKind.entries },
    fallbackProvider = { ProjectSourceKind.GITHUB_REPO },
)

@Serializable
public data class GitHubRepoItem(
    public val id: String,
    public val fullName: String,
    public val visibilityLabel: String,
    public val defaultBranch: String = "main",
)

@Serializable
public data class NewProjectDraft(
    public val runsOn: ProjectRuntimeTarget = ProjectRuntimeTarget.CLOUD,
    public val source: ProjectSourceKind = ProjectSourceKind.NONE,
    public val repoSearchQuery: String = "",
    public val selectedRepo: GitHubRepoItem? = null,
    public val branchWorktree: String = "",
    public val projectName: String = "",
    public val driveResourceLinks: List<String> = emptyList(),
    public val uploadedFilePaths: List<String> = emptyList(),
    public val envSetupScript: String = "",
    public val targetHostId: String? = null,
    public val targetHostName: String = "",
    public val localFolderPath: String = "",
) {
    public fun resolvedProjectName(): String {
        val explicit = projectName.trim()
        if (explicit.isNotEmpty()) return explicit
        if (runsOn == ProjectRuntimeTarget.MAC_BOOK_PRO) {
            val pathName = localFolderPath.trim()
                .trimEnd('/', '\\')
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .trim()
            if (pathName.isNotEmpty()) return pathName
        }
        val repoSlug = selectedRepo?.fullName?.substringAfterLast('/')?.trim().orEmpty()
        if (repoSlug.isNotEmpty()) return repoSlug
        return "new-project"
    }

    public fun resolvedLocalPathDisplay(slug: String = resolvedProjectName()): String {
        val explicitPath = localFolderPath.trim()
        return if (explicitPath.isNotEmpty()) explicitPath else "~/code/$slug"
    }

    public fun resolvedLocalWorkspaceUri(slug: String = resolvedProjectName()): String {
        val explicitPath = localFolderPath.trim()
        if (explicitPath.isEmpty()) return "file:///Users/dev/code/$slug"
        if (explicitPath.startsWith("file://", ignoreCase = true)) return explicitPath
        val normalizedSlashes = explicitPath.replace('\\', '/')
        return when {
            normalizedSlashes.startsWith("/") -> "file://$normalizedSlashes"
            normalizedSlashes.startsWith("~/") -> "file:///Users/dev/${normalizedSlashes.removePrefix("~/")}"
            normalizedSlashes.length >= 2 && normalizedSlashes[1] == ':' -> "file:///$normalizedSlashes"
            else -> "file:///Users/dev/code/$normalizedSlashes"
        }
    }
}

public data class NewProjectOnlineHost(
    public val instanceId: String,
    public val displayName: String,
)

public data class NewProjectTargetResolution(
    public val onlineHosts: List<NewProjectOnlineHost>,
    public val isCloudAvailable: Boolean,
    public val defaultRuntime: ProjectRuntimeTarget?,
    public val defaultHost: NewProjectOnlineHost?,
) {
    public val hasAnyAvailableTarget: Boolean
        get() = onlineHosts.isNotEmpty() || isCloudAvailable

    public val canSwitchLocalHosts: Boolean
        get() = onlineHosts.size > 1
}

public object NewProjectTargetResolver {
    public fun resolve(
        onlineHosts: List<NewProjectOnlineHost>,
        isCloudAvailable: Boolean,
        preferredHostScope: AgentsHostFilterScope,
    ): NewProjectTargetResolution {
        val dedupedHosts = onlineHosts
            .filter { it.instanceId.isNotBlank() && it.displayName.isNotBlank() }
            .distinctBy { it.instanceId }

        if (dedupedHosts.isEmpty()) {
            return NewProjectTargetResolution(
                onlineHosts = emptyList(),
                isCloudAvailable = isCloudAvailable,
                defaultRuntime = if (isCloudAvailable) ProjectRuntimeTarget.CLOUD else null,
                defaultHost = null,
            )
        }

        val preferredLocalHost = when (preferredHostScope) {
            is AgentsHostFilterScope.LocalHost -> dedupedHosts.firstOrNull {
                it.instanceId == preferredHostScope.id ||
                    it.displayName.equals(preferredHostScope.name, ignoreCase = true)
            } ?: dedupedHosts.first()
            else -> dedupedHosts.first()
        }

        val defaultRuntime = if (preferredHostScope is AgentsHostFilterScope.AntigravityCloud && isCloudAvailable) {
            ProjectRuntimeTarget.CLOUD
        } else {
            ProjectRuntimeTarget.MAC_BOOK_PRO
        }

        return NewProjectTargetResolution(
            onlineHosts = dedupedHosts,
            isCloudAvailable = isCloudAvailable,
            defaultRuntime = defaultRuntime,
            defaultHost = preferredLocalHost,
        )
    }
}

@Serializable
public data class RemoteDirectoryEntry(
    public val uri: String,
    public val path: String,
    public val name: String,
    public val isDirectory: Boolean = true,
) {
    public val isHidden: Boolean
        get() = name.startsWith(".")
}

@Serializable
public data class RemotePathStat(
    public val exists: Boolean,
    public val isDirectory: Boolean,
    public val normalizedUri: String,
    public val path: String,
)

@Serializable
public data class RemotePathBreadcrumb(
    public val label: String,
    public val path: String,
)

/**
 * Pure cross-platform path & `file://` URI normalizer for remote desktop directory browsing
 * (`GetLocalUserInfo` / `ReadDir` / `StatUri` / `CreateDirectory` / `CreateProject`).
 * Mirrors Antigravity Browser's `InteractiveFolderPicker` URI rules across POSIX and Windows hosts.
 */
public object RemoteFolderPathUtils {
    private val windowsDrivePattern = Regex("^[a-zA-Z]:")
    private val uriWindowsDrivePattern = Regex("^/([a-zA-Z]):(.*)$")
    private val uncPathPattern = Regex("^\\\\\\\\([^\\\\]+)(.*)$")

    public fun pathToFileUri(rawPathOrUri: String): String {
        val trimmed = rawPathOrUri.trim()
        if (trimmed.isEmpty()) return "file:///"
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return trimmed
        }
        val uncMatch = uncPathPattern.matchEntire(trimmed)
        if (uncMatch != null) {
            val host = uncMatch.groupValues[1]
            val rest = uncMatch.groupValues[2].replace('\\', '/').ifEmpty { "/" }
            val normalizedRest = if (rest.startsWith("/")) rest else "/$rest"
            return "file://$host${percentEncodePath(normalizedRest)}"
        }
        if (windowsDrivePattern.containsMatchIn(trimmed)) {
            val slashes = trimmed.replace('\\', '/')
            return "file:///${percentEncodePath(slashes)}"
        }
        val normalized = trimmed.replace('\\', '/')
        val withLeadingSlash = if (normalized.startsWith("/")) normalized else "/$normalized"
        val collapsed = collapseMultipleSlashes(withLeadingSlash)
        return "file://${percentEncodePath(collapsed)}"
    }

    public fun fileUriToPath(rawUriOrPath: String): String {
        val trimmed = rawUriOrPath.trim()
        if (trimmed.isEmpty()) return "/"
        if (!trimmed.startsWith("file://", ignoreCase = true)) {
            return normalizeDisplayPath(trimmed)
        }
        val withoutScheme = trimmed.substring(7)
        val firstSlash = withoutScheme.indexOf('/')
        val authority = if (firstSlash > 0) withoutScheme.substring(0, firstSlash) else ""
        val rawPath = if (firstSlash >= 0) withoutScheme.substring(firstSlash) else "/"
        val decodedPath = percentDecodePath(rawPath).ifEmpty { "/" }
        if (authority.isNotEmpty() && !authority.equals("localhost", ignoreCase = true)) {
            val winRest = decodedPath.replace('/', '\\')
            return "\\\\$authority$winRest"
        }
        val winMatch = uriWindowsDrivePattern.matchEntire(decodedPath)
        if (winMatch != null) {
            val drive = winMatch.groupValues[1].uppercase()
            val tail = winMatch.groupValues[2].replace('/', '\\').ifEmpty { "\\" }
            return "$drive:$tail"
        }
        return normalizeDisplayPath(decodedPath)
    }

    public fun normalizeDisplayPath(rawPath: String): String {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) return "/"
        if (trimmed.startsWith("\\\\")) {
            val clean = trimmed.trimEnd('\\')
            return if (clean.length <= 2) trimmed else clean
        }
        if (windowsDrivePattern.containsMatchIn(trimmed)) {
            val win = trimmed.replace('/', '\\')
            val rootPrefix = "${win[0].uppercaseChar()}:\\"
            val rest = win.substring(2).trimStart('\\').trimEnd('\\')
            return if (rest.isEmpty()) rootPrefix else "$rootPrefix$rest"
        }
        val collapsed = collapseMultipleSlashes(trimmed.replace('\\', '/'))
        if (collapsed == "/") return "/"
        val stripped = collapsed.trimEnd('/')
        if (stripped.isEmpty()) return "/"
        return if (stripped.startsWith("/") || stripped.startsWith("~")) stripped else "/$stripped"
    }

    public fun parentPath(rawPath: String): String? {
        val path = normalizeDisplayPath(rawPath)
        if (path == "/") return null
        if (windowsDrivePattern.containsMatchIn(path)) {
            val rootPrefix = "${path[0].uppercaseChar()}:\\"
            if (path.equals(rootPrefix, ignoreCase = true)) return null
            val idx = path.lastIndexOf('\\')
            if (idx <= 2) return rootPrefix
            return path.substring(0, idx)
        }
        if (path.startsWith("\\\\")) {
            val idx = path.lastIndexOf('\\')
            return if (idx <= 2) null else path.substring(0, idx)
        }
        val idx = path.lastIndexOf('/')
        return when {
            idx < 0 -> null
            idx == 0 -> "/"
            else -> path.substring(0, idx)
        }
    }

    public fun basename(rawPathOrUri: String): String {
        val path = fileUriToPath(rawPathOrUri)
        if (path == "/") return "/"
        if (windowsDrivePattern.containsMatchIn(path) && path.length <= 3) return path
        val trimmed = path.trimEnd('/', '\\')
        val idx = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
        return if (idx >= 0) trimmed.substring(idx + 1) else trimmed
    }

    public fun validateFolderName(rawName: String): String? {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return "Folder name cannot be empty."
        if (trimmed == "." || trimmed == "..") return "Folder name cannot be '.' or '..'."
        if (trimmed.length > 255) return "Folder name is too long."
        if (trimmed.any { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }) {
            return "Folder name contains invalid characters."
        }
        return null
    }

    public fun joinChildPath(parentRawPath: String, childName: String): String {
        val parent = normalizeDisplayPath(parentRawPath)
        val cleanChild = childName.trim()
        if (cleanChild.isEmpty()) return parent
        if (windowsDrivePattern.containsMatchIn(parent) || parent.startsWith("\\\\")) {
            return if (parent.endsWith("\\")) "$parent$cleanChild" else "$parent\\$cleanChild"
        }
        return if (parent == "/") "/$cleanChild" else "$parent/$cleanChild"
    }

    public fun breadcrumbs(rawPath: String): List<RemotePathBreadcrumb> {
        val path = normalizeDisplayPath(rawPath)
        if (windowsDrivePattern.containsMatchIn(path)) {
            val root = "${path[0].uppercaseChar()}:\\"
            val parts = path.substring(3).split('\\').filter { it.isNotEmpty() }
            val result = mutableListOf(RemotePathBreadcrumb(label = root, path = root))
            var acc = root
            for (part in parts) {
                acc = if (acc.endsWith("\\")) "$acc$part" else "$acc\\$part"
                result.add(RemotePathBreadcrumb(label = part, path = acc))
            }
            return result
        }
        val result = mutableListOf(RemotePathBreadcrumb(label = "/", path = "/"))
        if (path == "/") return result
        val parts = path.trimStart('/').split('/').filter { it.isNotEmpty() }
        var acc = ""
        for (part in parts) {
            acc += "/$part"
            result.add(RemotePathBreadcrumb(label = part, path = acc))
        }
        return result
    }

    private fun collapseMultipleSlashes(input: String): String {
        val sb = StringBuilder(input.length)
        var prevSlash = false
        for (ch in input) {
            if (ch == '/') {
                if (!prevSlash) sb.append(ch)
                prevSlash = true
            } else {
                sb.append(ch)
                prevSlash = false
            }
        }
        return sb.toString()
    }

    private fun percentEncodePath(path: String): String {
        val bytes = path.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val u = b.toInt() and 0xFF
            val isSafe = (u in 'A'.code..'Z'.code) ||
                (u in 'a'.code..'z'.code) ||
                (u in '0'.code..'9'.code) ||
                u == '/'.code || u == '-'.code || u == '_'.code ||
                u == '.'.code || u == '~'.code || u == ':'.code
            if (isSafe) {
                sb.append(u.toChar())
            } else {
                sb.append('%')
                sb.append(HEX_CHARS[(u shr 4) and 0x0F])
                sb.append(HEX_CHARS[u and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun percentDecodePath(path: String): String {
        if (!path.contains('%')) return path
        val out = ByteArray(path.encodeToByteArray().size)
        var outIdx = 0
        var i = 0
        while (i < path.length) {
            val ch = path[i]
            if (ch == '%' && i + 2 < path.length) {
                val hi = hexDigit(path[i + 1])
                val lo = hexDigit(path[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out[outIdx++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            val chBytes = ch.toString().encodeToByteArray()
            if (outIdx + chBytes.size <= out.size) {
                for (b in chBytes) out[outIdx++] = b
            }
            i += 1
        }
        return out.copyOf(outIdx).decodeToString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> -1
    }

    private val HEX_CHARS: CharArray = "0123456789ABCDEF".toCharArray()
}

/**
 * Pure Kotlin Multiplatform detector & URI normalizer for Antigravity Cloud VM (`Jetski Remote Agents`),
 * GitHub Cloud Projects (`cloud://`, `vscode-vfs://`), and Remote-SSH / Tunnel / Devbox workspaces.
 */
public object AntigravityCloudDetector {
    public val cloudUriPrefixes: List<String> = listOf(
        "cloud://",
        "https://github.com/",
        "http://github.com/",
        "vscode-remote://",
        "vscode-vfs://",
        "ssh://",
        "remote://",
        "jetski://",
        "antigravity-cloud://",
        "antigravity-remote://",
        "devbox://",
        "codespace://",
    )

    public const val NO_PROJECT_DISPLAY_NAME: String = "Recents"
    public const val STANDALONE_PROJECT_ID: String = "outside-of-project"

    public val genericContainerRoots: Set<String> = setOf(
        "/home/antigravity",
        "/workspace",
        "/workspaces",
        "/root",
    )

    public fun stripProjectScopePrefix(rawSlug: String): String {
        val trimmed = rawSlug.trim()
        val lower = trimmed.lowercase()
        if (lower.startsWith("cloud:")) {
            return trimmed.drop("cloud:".length).trim()
        }
        if (lower.startsWith("host:")) {
            val rest = trimmed.drop("host:".length)
            val colonIdx = rest.indexOf(':')
            if (colonIdx >= 0) {
                return rest.substring(colonIdx + 1).trim()
            }
        }
        return trimmed
    }

    public fun isStandaloneProjectId(rawId: String?): Boolean {
        val lower = rawId?.trim()?.removePrefix("projects/")?.lowercase().orEmpty()
        return lower == STANDALONE_PROJECT_ID ||
            lower == "outside of project" ||
            lower == "outside_of_project" ||
            lower == "out-of-project" ||
            lower == "out of project" ||
            lower == "out_of_project"
    }

    public fun isNoProjectSlug(rawSlug: String): Boolean {
        val cleaned = stripProjectScopePrefix(rawSlug).trim('/')
        var lower = cleaned.lowercase()
        if (lower.startsWith("projects/")) {
            lower = lower.removePrefix("projects/").trim()
        }
        return lower.isEmpty() ||
            lower == "recents" ||
            lower == "recent" ||
            lower == "conversations" ||
            lower == "no project" ||
            lower == "no-project" ||
            lower == "no_project" ||
            lower == "noproject" ||
            lower == STANDALONE_PROJECT_ID ||
            lower == "outside_of_project" ||
            lower == "outside of project" ||
            lower == "outsideofproject" ||
            lower == "out-of-project" ||
            lower == "out_of_project" ||
            lower == "out of project" ||
            lower == "outofproject" ||
            lower == "unassigned" ||
            lower == "workspace" ||
            lower == "antigravity" ||
            lower == "antigravity-cloud" ||
            lower == "无项目" ||
            lower == "未选项目"
    }

    /**
     * Returns `true` when [rawSlug] represents an explicit standalone / "No Project" selection
     * (e.g. `"Recents"`, `"No Project"`, `"outside-of-project"`, `"cloud:Recents"`), distinguishing
     * it from an empty/unset selection (`""`) that should still auto-default to a scoped repository.
     */
    public fun isExplicitNoProjectSelection(rawSlug: String): Boolean {
        val trimmed = rawSlug.trim()
        return trimmed.isNotEmpty() && isNoProjectSlug(trimmed)
    }

    public fun nonSentinelCloudProjectId(rawProjectId: String?): String? {
        val trimmed = rawProjectId?.trim().orEmpty()
        if (trimmed.isEmpty() || isNoProjectSlug(trimmed)) return null
        return trimmed
    }

    public fun displayProjectLabel(
        rawSlug: String,
        fallback: String = NO_PROJECT_DISPLAY_NAME,
    ): String {
        val cleaned = stripProjectScopePrefix(rawSlug)
        return if (isNoProjectSlug(cleaned)) fallback else cleaned
    }

    public fun isGenericContainerUri(rawUri: String): Boolean {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) return true
        val decoded = percentDecodeUtf8(trimmed).trim('/')
        val lower = decoded.lowercase()
        if (lower.startsWith("cloud://")) {
            val tail = decoded.drop("cloud://".length).trim('/')
            return isNoProjectSlug(tail)
        }
        if (lower == "file:///users/dev/code/workspace") {
            return true
        }
        val fsPath: String? = when {
            lower.startsWith("file://") -> {
                val tail = decoded.drop("file://".length).trim('/')
                if (tail.isEmpty()) "/" else "/$tail"
            }
            decoded.startsWith("/") -> "/${decoded.trim('/')}"
            else -> null
        }
        if (fsPath != null) {
            val lowerFs = fsPath.lowercase()
            if (genericContainerRoots.contains(lowerFs) || genericContainerRoots.contains(fsPath)) {
                return true
            }
            for (root in genericContainerRoots) {
                val prefix = "$root/"
                if (lowerFs.startsWith(prefix)) {
                    val child = lowerFs.drop(prefix.length).trim('/')
                    if (child.isNotEmpty() && '/' !in child && isNoProjectSlug(child)) {
                        return true
                    }
                }
            }
        }
        return false
    }

    public fun isPlaygroundScratchUri(rawUri: String): Boolean {
        val decoded = percentDecodeUtf8(rawUri).trim().lowercase()
        return decoded.contains("/.gemini/antigravity/playground/") ||
            decoded.endsWith("/.gemini/antigravity/playground") ||
            decoded.contains("/.gemini/antigravity/scratch/") ||
            decoded.endsWith("/.gemini/antigravity/scratch") ||
            decoded.contains("/.antigravity/playground/") ||
            decoded.endsWith("/.antigravity/playground") ||
            decoded.contains("/.gemini/jetski/playground/") ||
            decoded.endsWith("/.gemini/jetski/playground")
    }

    public fun isCloudWorkspaceUri(
        rawUri: String,
        cascadeId: String = "",
        sourceHint: String = "",
    ): Boolean {
        val cid = cascadeId.trim().lowercase()
        if (cid.startsWith("v1/") || cid.contains("jetski_remote_agents") || cid.contains("remote_agent")) {
            return true
        }
        val src = sourceHint.trim().lowercase()
        if (src.contains("cloud") || src.contains("remote") || src.contains("jetski") || src.contains("github")) {
            return true
        }
        val decoded = percentDecodeUtf8(rawUri.trim())
        val lower = decoded.lowercase()
        if (cloudUriPrefixes.any { lower.startsWith(it) }) {
            return true
        }
        if (decoded == "file:///home/antigravity" || decoded.startsWith("file:///home/antigravity/")) {
            return true
        }
        return false
    }

    public fun normalizeWorkspaceUri(rawUri: String, isCloud: Boolean): String {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty() || isGenericContainerUri(trimmed)) return ""
        val decoded = percentDecodeUtf8(trimmed)
        val lower = decoded.lowercase()

        if (lower.startsWith("https://github.com/") || lower.startsWith("http://github.com/")) {
            val prefixLen = if (lower.startsWith("https://")) "https://github.com/".length else "http://github.com/".length
            var tail = decoded.drop(prefixLen).trim('/')
            if (tail.endsWith(".git")) tail = tail.dropLast(4)
            val parts = tail.split('/').filter { it.isNotEmpty() }
            if (parts.size >= 2) return "cloud://${parts[0]}/${parts[1]}"
            return if (tail.isEmpty() || isNoProjectSlug(tail)) "" else "cloud://$tail"
        }

        if (lower.startsWith("vscode-vfs://")) {
            val afterScheme = decoded.drop("vscode-vfs://".length)
            val slashIdx = afterScheme.indexOf('/')
            if (slashIdx >= 0) {
                val parts = afterScheme.substring(slashIdx + 1).split('/').filter { it.isNotEmpty() }
                if (parts.size >= 2) return "cloud://${parts[0]}/${parts[1]}"
            }
            return trimmed
        }

        if (decoded == "file:///home/antigravity" || decoded.startsWith("file:///home/antigravity/")) {
            val suffix = decoded.drop("file:///home/antigravity".length).trim('/')
            val parts = suffix.split('/').filter { it.isNotEmpty() }
            if (parts.size >= 2) {
                if (isNoProjectSlug(parts[0])) return ""
                return "cloud://${parts[0]}/${parts[1]}"
            }
            val first = parts.firstOrNull()
            return if (!first.isNullOrEmpty() && !isNoProjectSlug(first)) "cloud://$first" else ""
        }

        if (isCloud && decoded.startsWith("file://")) {
            val fsPath = decoded.drop("file://".length).trim('/')
            val slug = fsPath.split('/').lastOrNull { it.isNotEmpty() }
            return if (!slug.isNullOrEmpty() && !isNoProjectSlug(slug)) "cloud://$slug" else ""
        }

        return trimmed
    }

    public fun extractCloudLocationLabel(workspaceUri: String): String? {
        val decoded = percentDecodeUtf8(workspaceUri).trim()
        val lower = decoded.lowercase()
        if (lower.startsWith("cloud://")) {
            val tail = decoded.drop("cloud://".length).trim('/')
            return if (tail.isNotEmpty() && !isNoProjectSlug(tail)) tail else null
        }
        if (lower.startsWith("https://github.com/") || lower.startsWith("http://github.com/")) {
            return extractCloudLocationLabel(normalizeWorkspaceUri(decoded, isCloud = true))
        }
        if (lower.startsWith("vscode-remote://")) {
            val authority = decoded.drop("vscode-remote://".length).substringBefore('/')
            return authority.takeIf { it.isNotEmpty() }
        }
        return null
    }

    public fun bareCascadeIdentifier(cascadeId: String): String {
        val trimmed = cascadeId.trim()
        val slashIdx = trimmed.lastIndexOf('/')
        if (slashIdx < 0 || slashIdx >= trimmed.lastIndex) return trimmed
        val suffix = trimmed.substring(slashIdx + 1).trim()
        return if (suffix.length >= 8) suffix else trimmed
    }

    public fun matchesCascadeIdentifier(lhs: String, rhs: String): Boolean {
        val a = lhs.trim()
        val b = rhs.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val aHasSlash = '/' in a
        val bHasSlash = '/' in b
        if (aHasSlash == bHasSlash) return false
        return bareCascadeIdentifier(a) == bareCascadeIdentifier(b)
    }

    public fun preferCanonicalCascadeId(existingId: String, incomingId: String): String {
        val a = existingId.trim()
        val b = incomingId.trim()
        if ('/' in b && '/' !in a) return b
        if ('/' in a && '/' !in b) return a
        return b.ifEmpty { a }
    }

    /** Returns `true` when [raw] is a standard 36-character hyphenated UUID (`8-4-4-4-12` hex). */
    public fun isStandardHyphenatedUuid(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.length != 36) return false
        for (idx in trimmed.indices) {
            val ch = trimmed[idx]
            if (idx == 8 || idx == 13 || idx == 18 || idx == 23) {
                if (ch != '-') return false
            } else {
                val isHex = ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
                if (!isHex) return false
            }
        }
        return true
    }

    /** Returns `true` when [rawUri] is a synthetic `cloud://<uuid>` URI (optionally matching [matchingId]). */
    public fun isSyntheticUuidCloudUri(rawUri: String, matchingId: String? = null): Boolean {
        val trimmed = rawUri.trim()
        if (!trimmed.startsWith("cloud://", ignoreCase = true)) return false
        val tail = trimmed.drop("cloud://".length).trim('/')
        if (!isStandardHyphenatedUuid(tail)) return false
        val expected = matchingId?.trim()
        return expected.isNullOrEmpty() || tail.equals(expected, ignoreCase = true)
    }
}

@Serializable
public data class ProjectWorkspace(
    public val id: String,
    public val name: String,
    public val pathDisplay: String,
    public val workspaceUri: String,
    public val runtime: ProjectRuntimeTarget = ProjectRuntimeTarget.MAC_BOOK_PRO,
    public val hostName: String = "Desktop",
    public val activeBranch: String = "main",
    public val worktrees: List<String> = listOf("main"),
    public val isExpandedInHome: Boolean = true,
    public val rulesAndSkillsCount: Int = 4,
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val originInstanceUuid: String? = null,
) {
    public val isNoProject: Boolean
        get() = AntigravityCloudDetector.isNoProjectSlug(name) ||
            AntigravityCloudDetector.isNoProjectSlug(id) ||
            (!cloudProjectId.isNullOrBlank() && AntigravityCloudDetector.isNoProjectSlug(cloudProjectId))

    public fun homeSubtitle(isHostOnline: Boolean = true): String {
        if (isNoProject) {
            return when (runtime) {
                ProjectRuntimeTarget.MAC_BOOK_PRO -> "${if (isHostOnline) "Local" else "Offline"} · $hostName"
                ProjectRuntimeTarget.CLOUD -> "Antigravity Cloud"
            }
        }
        val branchSuffix = activeBranch.trim().let { if (it.isEmpty()) "" else " · $it" }
        return when (runtime) {
            ProjectRuntimeTarget.MAC_BOOK_PRO -> "${if (isHostOnline) "Local" else "Offline"} · $hostName$branchSuffix"
            ProjectRuntimeTarget.CLOUD -> {
                val cloudLabel = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri)
                if (cloudLabel != null && !cloudLabel.equals(name, ignoreCase = true)) {
                    "Cloud · $cloudLabel$branchSuffix"
                } else {
                    "Cloud$branchSuffix"
                }
            }
        }
    }
}

@Serializable(with = RemoteConnectionChannelSerializer::class)
public enum class RemoteConnectionChannel(public val displayName: String) {
    CLOUD_RELAY("Google Cloud Relay"),
    DIRECT_HOST("Direct LAN / Tailscale"),
}

public object RemoteConnectionChannelSerializer : ResilientEnumSerializer<RemoteConnectionChannel>(
    serialName = "dev.antigravity.shared.model.RemoteConnectionChannel",
    entriesProvider = { RemoteConnectionChannel.entries },
    fallbackProvider = { RemoteConnectionChannel.CLOUD_RELAY },
)

@Serializable
public data class RemoteHostInstance(
    public val instanceId: String,
    public val hostname: String,
    public val version: String = "v2.32.0",
    public val channel: RemoteConnectionChannel = RemoteConnectionChannel.CLOUD_RELAY,
    public val endpointUrl: String,
    public val isOnline: Boolean = true,
    public val latencyMs: Int = 18,
    public val certificateFingerprintSha256: String = "SHA256:9F:86:D0:81:88:4C:7D:65:9A:2F:EA:A0:C5:5A:D0:15",
) {
    public val id: String get() = instanceId

    public data class ParsedRemoteControlTarget(
        public val instanceId: String,
        public val conversationId: String? = null,
        public val authUser: String? = null,
        public val relayOrigin: String = "https://antigravity.google.com",
        public val originalUrlString: String? = null,
        public val requiresRedirectResolution: Boolean = false,
    ) {
        public val canonicalRelayUrlString: String
            get() {
                val trimmedOrigin = relayOrigin.trimEnd('/')
                return if (instanceId.isEmpty()) trimmedOrigin else "$trimmedOrigin/r/$instanceId"
            }
    }

    public companion object {
        /**
         * Normalizes a raw Antigravity Desktop / host version string (e.g. `"v2.38.0-2"`,
         * `"2.38.0"`, `"V2.38.0-dev"`) into a clean version number without leading `"v"`/`"V"`
         * prefix (`"2.38.0-2"`, `"2.38.0-dev"`), returning `null` for blank or sentinel values.
         */
        public fun normalizeHostVersionNumber(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            if (lower == "unknown" || lower == "n/a" || lower == "none" || lower == "-") return null
            val stripped = trimmed.trimStart { it == 'v' || it == 'V' }.trim()
            return stripped.takeIf { it.isNotEmpty() }
        }

        /**
         * Formats a host's Antigravity Desktop version for concise UI badges
         * (e.g. `"Ver 2.38.0-2"` in English, `"版本 2.38.0-2"` in Simplified Chinese).
         */
        public fun formatHostVersionBadge(raw: String?, language: AppLanguage): String? {
            val clean = normalizeHostVersionNumber(raw) ?: return null
            return if (language.isChinese) "版本 $clean" else "Ver $clean"
        }

        /**
         * Formats an explicit spoken accessibility description for a host's desktop version.
         */
        public fun formatHostVersionAccessibilityLabel(raw: String?, language: AppLanguage): String? {
            val clean = normalizeHostVersionNumber(raw) ?: return null
            return if (language.isChinese) {
                "Antigravity 桌面端版本 $clean"
            } else {
                "Antigravity Desktop version $clean"
            }
        }

        public fun isAntigravityRelayHost(rawHost: String): Boolean {
            val host = rawHost.lowercase()
            if (host == "accounts.google.com" || host == "www.google.com" || host == "google.com") {
                return false
            }
            if (host == "antigravity.google.com" || host == "antigravity.google" ||
                host.endsWith(".antigravity.google.com") || host.endsWith(".antigravity.google")
            ) {
                return true
            }
            if ((host.startsWith("antigravity.") || host.contains(".antigravity.") || host.contains("jetski")) &&
                (host.endsWith(".google.com") || host.endsWith(".google") || host.endsWith(".corp.google.com"))
            ) {
                return true
            }
            if (host == "antigravity.dev" || host.endsWith(".antigravity.dev") ||
                host == "antigravity.app" || host.endsWith(".antigravity.app")
            ) {
                return true
            }
            return false
        }

        public fun isGoogleShortlinkHost(rawHost: String): Boolean {
            val host = rawHost.lowercase()
            return host == "g.co" || host == "c.gle" || host == "goo.gl" ||
                host.endsWith(".goo.gl") || host.endsWith(".page.link")
        }

        public fun isLoopbackHost(rawHost: String): Boolean {
            val host = rawHost.lowercase()
            return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        }

        public fun isDirectLanPairingUri(rawInput: String): Boolean {
            val parsed = SimpleUriParts.parse(rawInput.trim()) ?: return false
            val scheme = parsed.scheme.lowercase()
            if (scheme != "pocketion" && scheme != "pocketagy" && scheme != "antigravity" && scheme != "agy" && scheme != "google-antigravity") return false
            val targetUrl = parsed.queryParams.firstOrNull { it.first == "url" }?.second
            if (targetUrl.isNullOrEmpty()) return false
            if (parsed.host.lowercase() == "pair") return true
            val csrf = parsed.queryParams.firstOrNull { it.first == "csrf" }?.second
            return !csrf.isNullOrEmpty()
        }

        public fun canonicalRelayHost(rawHost: String): String {
            val host = rawHost.trim().lowercase()
            return when {
                host == "antigravity.google" || host == "www.antigravity.google" -> "antigravity.google.com"
                host.endsWith(".antigravity.google") -> host.removeSuffix(".antigravity.google") + ".antigravity.google.com"
                else -> host
            }
        }

        private fun canonicalizeRelayUrlString(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return trimmed
            val uri = SimpleUriParts.parse(trimmed) ?: return trimmed
            val canonicalHost = canonicalRelayHost(uri.host)
            if (canonicalHost.equals(uri.host, ignoreCase = true)) return trimmed
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd < 0) return trimmed
            val hostStart = schemeEnd + 3
            val hostEnd = hostStart + uri.host.length
            if (hostEnd > trimmed.length) return trimmed
            return trimmed.substring(0, hostStart) + canonicalHost + trimmed.substring(hostEnd)
        }

        public fun resolveEffectiveRelayTarget(
            scannedInput: String,
            webViewFinalUrl: String?,
        ): String {
            val trimmedScanned = scannedInput.trim()
            val trimmedFinal = webViewFinalUrl?.trim().orEmpty()
            val scannedTarget = parseRemoteControlTarget(trimmedScanned)
            val finalTarget = if (trimmedFinal.isEmpty()) null else parseRemoteControlTarget(trimmedFinal)

            if (finalTarget != null && finalTarget.instanceId.isNotEmpty()) {
                if (scannedTarget == null || scannedTarget.instanceId.isEmpty() || scannedTarget.requiresRedirectResolution) {
                    return canonicalizeRelayUrlString(trimmedFinal)
                }
            }
            if (trimmedScanned.isNotEmpty()) {
                if (scannedTarget != null && !scannedTarget.requiresRedirectResolution) {
                    val scannedLower = trimmedScanned.lowercase()
                    val usesShortGoogleTld = scannedLower.contains("://antigravity.google/") ||
                        scannedLower.endsWith("://antigravity.google") ||
                        scannedLower.startsWith("antigravity.google/") ||
                        scannedLower == "antigravity.google"
                    if (usesShortGoogleTld && finalTarget != null &&
                        finalTarget.relayOrigin.equals("https://antigravity.google.com", ignoreCase = true) &&
                        (finalTarget.instanceId == scannedTarget.instanceId || finalTarget.instanceId.isNotEmpty())
                    ) {
                        return canonicalizeRelayUrlString(trimmedFinal)
                    }
                    return canonicalizeRelayUrlString(trimmedScanned)
                }
                if (trimmedFinal.isNotEmpty()) return canonicalizeRelayUrlString(trimmedFinal)
                return canonicalizeRelayUrlString(trimmedScanned)
            }
            return canonicalizeRelayUrlString(trimmedFinal.ifEmpty { "https://antigravity.google.com" })
        }

        public fun parseRemoteControlTarget(rawInput: String): ParsedRemoteControlTarget? =
            parseRemoteControlTargetInternal(rawInput, depth = 0)

        private fun parseRemoteControlTargetInternal(
            rawInput: String,
            depth: Int,
        ): ParsedRemoteControlTarget? {
            if (depth > 4) return null
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty() || isDirectLanPairingUri(trimmed)) return null

            // 1. Multi-word pasted prose containing embedded URL
            if (trimmed.any { it.isWhitespace() }) {
                val punct = setOf('"', '\'', '<', '>', '(', ')', '[', ']', '{', '}', ',', ';')
                for (rawToken in trimmed.split(Regex("\\s+"))) {
                    if (rawToken.isEmpty()) continue
                    var token = rawToken.trim { it in punct }
                    while (token.endsWith(".")) token = token.dropLast(1)
                    val lower = token.lowercase()
                    if (lower.contains("://") || lower.contains("antigravity.") ||
                        lower.contains(".google") || lower.startsWith("g.co/") || lower.startsWith("c.gle/")
                    ) {
                        parseRemoteControlTargetInternal(token, depth + 1)?.let { return it }
                    }
                }
                return null
            }

            // 2. Scheme-less URLs vs bare device slugs/UUIDs
            if (!trimmed.contains("://")) {
                val lower = trimmed.lowercase()
                val looksLikeSchemelessUrl = trimmed.contains("/") || trimmed.contains("?") ||
                    lower.startsWith("antigravity.") || lower.contains(".google.com") ||
                    lower.endsWith(".google") || lower.startsWith("g.co") ||
                    lower.startsWith("c.gle") || lower.startsWith("goo.gl") || lower.contains(".page.link")
                if (looksLikeSchemelessUrl) {
                    return parseRemoteControlTargetInternal("https://$trimmed", depth + 1)
                }
                val isBareSlug = trimmed.length in 3..128 &&
                    trimmed.all { it.isLetterOrDigit() || it == '-' || it == '_' }
                return if (isBareSlug) ParsedRemoteControlTarget(instanceId = trimmed) else null
            }

            val uri = SimpleUriParts.parse(trimmed) ?: return null
            val scheme = uri.scheme.lowercase()

            // 3. Custom PocketIon / Antigravity deep-link schemes
            if (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity" || scheme == "agy" || scheme == "google-antigravity") {
                val hostLower = uri.host.lowercase()
                if ((scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity") && (hostLower == "verify" || hostLower == "share")) return null
                unwrapRedirectQueryParameter(uri, depth)?.let { return it }
                val parts = uri.pathSegments
                var meta = extractMetadata(parts, uri.queryParams, uri.fragment)
                if (meta.instanceId.isEmpty()) {
                    val containerHosts = setOf("remote", "remote-control", "connect", "instance", "host", "open", "")
                    val reserved = setOf("c", "u")
                    val resolvedId = when {
                        hostLower == "r" && parts.isNotEmpty() -> parts[0]
                        hostLower in containerHosts && parts.isNotEmpty() && parts[0].lowercase() !in reserved -> parts[0]
                        hostLower.isNotEmpty() && hostLower !in containerHosts && hostLower !in reserved && parts.isEmpty() -> uri.host
                        else -> ""
                    }
                    meta = meta.copy(instanceId = resolvedId)
                }
                return ParsedRemoteControlTarget(
                    instanceId = meta.instanceId,
                    conversationId = meta.conversationId,
                    authUser = meta.authUser,
                    relayOrigin = "https://antigravity.google.com",
                    originalUrlString = trimmed,
                )
            }

            // 4. Standard https:// / http:// URLs
            if ((scheme != "https" && scheme != "http") || uri.host.isEmpty()) return null
            val host = uri.host.lowercase()
            val parts = uri.pathSegments

            unwrapRedirectQueryParameter(uri, depth)?.let { nested ->
                val mergedAuth = nested.authUser ?: extractMetadata(parts, uri.queryParams, uri.fragment).authUser
                return nested.copy(authUser = mergedAuth, originalUrlString = trimmed)
            }

            if (isGoogleShortlinkHost(host)) {
                if (parts.isEmpty()) return null
                return ParsedRemoteControlTarget(
                    instanceId = "",
                    relayOrigin = "https://antigravity.google.com",
                    originalUrlString = trimmed,
                    requiresRedirectResolution = true,
                )
            }
            if (host == "accounts.google.com" &&
                (trimmed.lowercase().contains("antigravity") || trimmed.lowercase().contains("jetski"))
            ) {
                return ParsedRemoteControlTarget(
                    instanceId = "",
                    relayOrigin = "https://antigravity.google.com",
                    originalUrlString = trimmed,
                    requiresRedirectResolution = true,
                )
            }

            val isAntigravity = isAntigravityRelayHost(host)
            val isLoopback = isLoopbackHost(host)
            if (isLoopback) {
                val lowerParts = parts.map { it.lowercase() }
                if ("r" !in lowerParts && "remote" !in lowerParts && "remote-control" !in lowerParts) {
                    return null
                }
            } else if (!isAntigravity) {
                return null
            }

            val extracted = extractMetadata(parts, uri.queryParams, uri.fragment)
            val canonicalHost = canonicalRelayHost(host)
            val origin = if (uri.port != null) "$scheme://$canonicalHost:${uri.port}" else "$scheme://$canonicalHost"
            return ParsedRemoteControlTarget(
                instanceId = extracted.instanceId,
                conversationId = extracted.conversationId,
                authUser = extracted.authUser,
                relayOrigin = origin,
                originalUrlString = trimmed,
                requiresRedirectResolution = false,
            )
        }

        private data class ExtractedMeta(
            val instanceId: String,
            val conversationId: String?,
            val authUser: String?,
        )

        private fun unwrapRedirectQueryParameter(
            uri: SimpleUriParts,
            depth: Int,
        ): ParsedRemoteControlTarget? {
            val redirectKeys = setOf(
                "continue", "url", "q", "redirect_uri", "redirect",
                "target", "link", "deep_link_id", "dest", "destination",
                "next", "followup",
            )
            val candidates = uri.queryParams.toMutableList()
            val frag = uri.fragment
            if (!frag.isNullOrEmpty() && frag.contains('=')) {
                candidates.addAll(SimpleUriParts.parseQuery(frag))
            }
            for ((k, v) in candidates) {
                if (k.lowercase() !in redirectKeys) continue
                val rawValue = v.trim()
                if (rawValue.isEmpty()) continue
                parseRemoteControlTargetInternal(rawValue, depth + 1)?.let { return it }
                val decoded = percentDecodeUtf8(rawValue)
                if (decoded != rawValue) {
                    parseRemoteControlTargetInternal(decoded, depth + 1)?.let { return it }
                }
            }
            return null
        }

        private fun extractMetadata(
            parts: List<String>,
            queryParams: List<Pair<String, String>>,
            fragment: String?,
        ): ExtractedMeta {
            val markerPrefixes = setOf("r", "remote", "remote-control", "instances", "instance", "host", "hosts", "d")
            val reservedSegments = setOf("c", "u", "login", "signin", "settings", "auth")

            var instanceId = ""
            val markerIdx = parts.indexOfFirst { it.lowercase() in markerPrefixes }
            if (markerIdx >= 0 && parts.size > markerIdx + 1) {
                val candidate = parts[markerIdx + 1]
                if (candidate.lowercase() !in reservedSegments) {
                    instanceId = candidate
                }
            }

            var authUser: String? = null
            val qAuth = queryParams.firstOrNull { it.first.equals("authuser", ignoreCase = true) }?.second
            if (!qAuth.isNullOrEmpty() && qAuth.all { it.isDigit() }) {
                authUser = qAuth
            } else {
                val uIdx = parts.indexOfFirst { it.equals("u", ignoreCase = true) }
                if (uIdx >= 0 && parts.size > uIdx + 1 && parts[uIdx + 1].isNotEmpty() && parts[uIdx + 1].all { it.isDigit() }) {
                    authUser = parts[uIdx + 1]
                }
            }

            var conversationId: String? = null
            val rawP = queryParams.firstOrNull { it.first.equals("p", ignoreCase = true) }?.second
            if (rawP != null) {
                val normalizedP = percentDecodeUtf8(rawP).removePrefix("/")
                if (normalizedP.startsWith("c/")) {
                    val cid = normalizedP.drop(2)
                    if (cid.isNotEmpty()) conversationId = cid
                }
            }
            if (conversationId == null) {
                val convKeys = setOf("c", "cascade", "cascade_id", "cascadeid", "conversation", "conversation_id", "conversationid")
                val rawConv = queryParams.firstOrNull { it.first.lowercase() in convKeys }?.second
                if (!rawConv.isNullOrBlank()) {
                    conversationId = percentDecodeUtf8(rawConv).trim().takeIf { it.isNotEmpty() }
                }
            }
            if (instanceId.isEmpty()) {
                val idKeys = setOf("instance", "instance_id", "instanceid", "host", "host_id", "hostid", "device", "device_id", "deviceid", "uuid", "r", "id", "slug")
                val rawInst = queryParams.firstOrNull { it.first.lowercase() in idKeys }?.second
                if (!rawInst.isNullOrBlank()) {
                    instanceId = percentDecodeUtf8(rawInst).trim()
                }
            }
            if (conversationId == null) {
                val cIdx = parts.indexOfFirst { it.equals("c", ignoreCase = true) }
                if (cIdx >= 0 && parts.size > cIdx + 1) {
                    val joined = parts.subList(cIdx + 1, parts.size).joinToString("/")
                    if (joined.isNotEmpty()) conversationId = joined
                }
            }

            if (!fragment.isNullOrEmpty() && (instanceId.isEmpty() || conversationId == null || authUser == null)) {
                val splitIdx = fragment.indexOf('?')
                val fragPath = if (splitIdx >= 0) fragment.substring(0, splitIdx) else fragment
                val fragQuery = when {
                    splitIdx >= 0 -> fragment.substring(splitIdx + 1)
                    !fragPath.contains('/') && fragPath.contains('=') -> fragPath
                    else -> null
                }
                val fragParts = if (fragPath.contains('=') && !fragPath.contains('/')) {
                    emptyList()
                } else {
                    fragPath.split('/').filter { it.isNotEmpty() }
                }
                val fragParams = fragQuery?.let { SimpleUriParts.parseQuery(it) } ?: emptyList()
                if (fragParts.isNotEmpty() || fragParams.isNotEmpty()) {
                    val fragMeta = extractMetadata(fragParts, fragParams, null)
                    if (instanceId.isEmpty()) instanceId = fragMeta.instanceId
                    if (conversationId == null) conversationId = fragMeta.conversationId
                    if (authUser == null) authUser = fragMeta.authUser
                }
            }

            return ExtractedMeta(instanceId, conversationId, authUser)
        }
    }
}

internal data class SimpleUriParts(
    val scheme: String,
    val host: String,
    val port: Int?,
    val pathSegments: List<String>,
    val queryParams: List<Pair<String, String>>,
    val fragment: String?,
) {
    companion object {
        fun parse(raw: String): SimpleUriParts? {
            val schemeEnd = raw.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = raw.substring(0, schemeEnd)
            var rest = raw.substring(schemeEnd + 3)

            var fragment: String? = null
            val hashIdx = rest.indexOf('#')
            if (hashIdx >= 0) {
                fragment = rest.substring(hashIdx + 1)
                rest = rest.substring(0, hashIdx)
            }

            var queryStr: String? = null
            val qIdx = rest.indexOf('?')
            if (qIdx >= 0) {
                queryStr = rest.substring(qIdx + 1)
                rest = rest.substring(0, qIdx)
            }

            val slashIdx = rest.indexOf('/')
            val authority = if (slashIdx >= 0) rest.substring(0, slashIdx) else rest
            val path = if (slashIdx >= 0) rest.substring(slashIdx) else ""

            val (host, port) = if (authority.startsWith("[")) {
                val closeBracket = authority.indexOf(']')
                if (closeBracket >= 0) {
                    val h = authority.substring(0, closeBracket + 1)
                    val p = authority.substring(closeBracket + 1).removePrefix(":").toIntOrNull()
                    h to p
                } else {
                    authority to null
                }
            } else {
                val colonIdx = authority.lastIndexOf(':')
                if (colonIdx > 0) {
                    val p = authority.substring(colonIdx + 1).toIntOrNull()
                    if (p != null) authority.substring(0, colonIdx) to p else authority to null
                } else {
                    authority to null
                }
            }

            val segments = path.split('/').filter { it.isNotEmpty() }.map { percentDecodeUtf8(it) }
            val queryParams = queryStr?.let { parseQuery(it) } ?: emptyList()
            return SimpleUriParts(scheme, host, port, segments, queryParams, fragment)
        }

        fun parseQuery(rawQuery: String): List<Pair<String, String>> =
            rawQuery.split('&').mapNotNull { entry ->
                if (entry.isEmpty()) return@mapNotNull null
                val eqIdx = entry.indexOf('=')
                if (eqIdx < 0) {
                    percentDecodeUtf8(entry) to ""
                } else {
                    percentDecodeUtf8(entry.substring(0, eqIdx)) to
                        percentDecodeUtf8(entry.substring(eqIdx + 1).replace('+', ' '))
                }
            }
    }
}

@Serializable
public data class WorkspaceInfo(
    public val workspaceUri: String,
    public val displayName: String,
    public val activeBranch: String = "main",
    public val worktrees: List<String> = listOf("main"),
    public val activeCascadeCount: Int = 0,
    public val indexedFiles: List<String> = emptyList(),
    public val isCloud: Boolean = AntigravityCloudDetector.isCloudWorkspaceUri(workspaceUri),
    public val localProjectId: String? = null,
    public val originInstanceUuid: String? = null,
    public val originHostName: String? = null,
) {
    public val id: String get() = workspaceUri
}

@Serializable(with = ThinkingEffortLevelSerializer::class)
public enum class ThinkingEffortLevel(
    public val displayTitle: String,
    public val cliValue: String,
    public val protoWireValue: String,
) {
    LOW("Low", "low", "LOW"),
    MEDIUM("Medium", "medium", "MEDIUM"),
    HIGH("High", "high", "HIGH"),
    EXTRA("Extra", "xhigh", "XHIGH"),
}

public object ThinkingEffortLevelSerializer : ResilientEnumSerializer<ThinkingEffortLevel>(
    serialName = "dev.antigravity.shared.model.ThinkingEffortLevel",
    entriesProvider = { ThinkingEffortLevel.entries },
    fallbackProvider = { ThinkingEffortLevel.HIGH },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        ThinkingEffortLevel.entries.firstOrNull {
            normalizeResilientEnumToken(it.cliValue) == norm ||
                normalizeResilientEnumToken(it.protoWireValue) == norm ||
                normalizeResilientEnumToken(it.displayTitle) == norm
        }
    },
)

@Serializable(with = CascadeExecutionModeSerializer::class)
public enum class CascadeExecutionMode(
    public val displayTitle: String,
    public val summaryDescription: String,
) {
    PLANNING("Planning", "Plans first and writes artifacts for you to review"),
    FAST("Fast", "Acts directly — best for small, local edits"),
}

public object CascadeExecutionModeSerializer : ResilientEnumSerializer<CascadeExecutionMode>(
    serialName = "dev.antigravity.shared.model.CascadeExecutionMode",
    entriesProvider = { CascadeExecutionMode.entries },
    fallbackProvider = { CascadeExecutionMode.PLANNING },
)

@Serializable(with = AgentPermissionPresetSerializer::class)
public enum class AgentPermissionPreset(
    public val rawValue: String,
    public val displayTitle: String,
    public val wireValue: String,
    public val semanticIcon: SemanticIcon,
) {
    REQUEST_REVIEW("request_review", "Request Review", "PERMISSION_PRESET_REQUEST_REVIEW", SemanticIcon.PERMISSION_REVIEW),
    DEFAULT_POLICY("default", "Default", "PERMISSION_PRESET_DEFAULT", SemanticIcon.PERMISSION_SANDBOX),
    AUTO("auto", "Auto", "PERMISSION_PRESET_AUTO", SemanticIcon.PERMISSION_AUTO),
    TURBO("turbo", "Turbo", "PERMISSION_PRESET_TURBO", SemanticIcon.PERMISSION_TURBO),
    INHERIT_GLOBAL("inherit_global", "Inherit Global", "PERMISSION_PRESET_INHERIT_GLOBAL", SemanticIcon.PERMISSION_INHERIT_GLOBAL);

    public val usesTerminalSandbox: Boolean
        get() = this == DEFAULT_POLICY || this == AUTO

    /** Canonical proto3 enum number for `.exa.codeium_common_pb.AgentPermissionPreset`. */
    public val protoEnumInt: Int
        get() = when (this) {
            DEFAULT_POLICY -> 1
            REQUEST_REVIEW -> 2
            TURBO -> 3
            AUTO -> 6
            INHERIT_GLOBAL -> 0
        }

    /** Resolves concrete preset for the target runtime (`Auto` is local-only; `Inherit Global` resolves to runtime default). */
    public fun resolveForRuntime(isRemote: Boolean): AgentPermissionPreset = when {
        this == INHERIT_GLOBAL -> defaultPreset(isRemote = isRemote)
        isRemote && this == AUTO -> DEFAULT_POLICY
        else -> this
    }

    public companion object {
        /** Alias for [DEFAULT_POLICY] matching desktop & v2.33 sandboxed default terminology. */
        public val DEFAULT_SANDBOXED: AgentPermissionPreset
            get() = DEFAULT_POLICY

        public fun fromRaw(raw: String): AgentPermissionPreset? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            entries.firstOrNull {
                it.rawValue.equals(trimmed, ignoreCase = true) ||
                    it.wireValue.equals(trimmed, ignoreCase = true) ||
                    it.name.equals(trimmed, ignoreCase = true)
            }?.let { return it }
            return fromProtoValue(rawInt = trimmed.toIntOrNull(), rawString = trimmed)
        }

        /**
         * Parses `.exa.codeium_common_pb.AgentPermissionPreset` from protojson (integer or prefixed/unprefixed string).
         * Returns `null` for `UNSPECIFIED (0)`, `NONE (5)`, `INHERIT_GLOBAL`, or unknown sentinel values.
         */
        public fun fromProtoValue(rawInt: Int? = null, rawString: String? = null): AgentPermissionPreset? {
            if (rawInt != null) {
                return when (rawInt) {
                    1 -> DEFAULT_POLICY
                    2 -> REQUEST_REVIEW
                    3 -> TURBO
                    4, 6 -> AUTO // VETTED (4) and AUTO (6) both resolve to Auto on local runtimes
                    0, 5 -> null // UNSPECIFIED (0) / NONE (5)
                    else -> null
                }
            }
            val normalized = rawString?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
            normalized.toIntOrNull()?.let { parsedInt ->
                return fromProtoValue(rawInt = parsedInt, rawString = null)
            }
            return when {
                normalized == "UNSPECIFIED" ||
                    normalized.endsWith("_UNSPECIFIED") ||
                    normalized == "NONE" ||
                    normalized.endsWith("_NONE") ||
                    normalized == "INHERIT_GLOBAL" ||
                    normalized.endsWith("_INHERIT_GLOBAL") -> null
                normalized == "REQUEST_REVIEW" || normalized.endsWith("_REQUEST_REVIEW") -> REQUEST_REVIEW
                normalized == "DEFAULT" || normalized == "DEFAULT_POLICY" || normalized.endsWith("_DEFAULT") -> DEFAULT_POLICY
                normalized == "AUTO" || normalized.endsWith("_AUTO") || normalized == "VETTED" || normalized.endsWith("_VETTED") -> AUTO
                normalized == "TURBO" || normalized.endsWith("_TURBO") -> TURBO
                else -> null
            }
        }

        public fun availablePresets(isRemote: Boolean): List<AgentPermissionPreset> =
            if (isRemote) listOf(REQUEST_REVIEW, DEFAULT_POLICY, TURBO)
            else listOf(REQUEST_REVIEW, DEFAULT_POLICY, AUTO, TURBO)

        public fun defaultPreset(isRemote: Boolean): AgentPermissionPreset =
            if (isRemote) TURBO else DEFAULT_POLICY
    }
}

/**
 * Snapshot of live permission presets synced from the paired Antigravity Desktop host:
 * - [localPreset]: `This Computer` global preset from `JetboxReadUserConfig` / `JetboxSubscribeToState` (`userConfig.userSettings`).
 * - [remotePreset]: `Remote` global preset from `GetPermissionSettings` (`globalPreset`).
 */
@Serializable
public data class SyncedPermissionSettingsSnapshot(
    public val localPreset: AgentPermissionPreset? = null,
    public val remotePreset: AgentPermissionPreset? = null,
    public val localSyncedFromHost: Boolean = false,
    public val remoteSyncedFromHost: Boolean = false,
    public val hostInstanceId: String? = null,
    public val hostName: String? = null,
)

@Serializable
public data class PermissionPresetWriteResult(
    public val succeeded: Boolean,
    public val errorMessage: String? = null,
)

public object AgentPermissionPresetSerializer : ResilientEnumSerializer<AgentPermissionPreset>(
    serialName = "dev.antigravity.shared.model.AgentPermissionPreset",
    entriesProvider = { AgentPermissionPreset.entries },
    fallbackProvider = { AgentPermissionPreset.DEFAULT_POLICY },
    extraMatcher = { raw -> AgentPermissionPreset.fromRaw(raw) },
)

@Serializable
public data class CascadeModelConfig(
    public val modelId: String,
    public val displayName: String,
    public val subtitle: String,
    public val mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
    public val supportsThinking: Boolean = true,
    public val isThinkingEnabled: Boolean = true,
    public val thinkingEffort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
    public val badgeTag: String? = null,
    public val agentPersona: String = "Default",
    public val isDefault: Boolean = false,
    public val isOrchestrator: Boolean = false,
    public val plannerModelName: String? = null,
    public val executorModelName: String? = null,
    public val supportedEfforts: List<ThinkingEffortLevel> =
        if (isOrchestrator) emptyList() else listOf(ThinkingEffortLevel.LOW, ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH),
    public val isNewBadge: Boolean = false,
    public val requiresUpgradeNote: String? = null,
    public val isModelAlias: Boolean = false,
    public val effortVariantModelIds: Map<String, String> = emptyMap(),
    public val effortVariantAliases: Map<String, Boolean> = emptyMap(),
    public val isDisabled: Boolean = false,
    public val disabledReason: String? = null,
    public val requiresPaidPlan: Boolean = false,
) {
    public val id: String get() = modelId

    public val isSelectable: Boolean get() = !isDisabled

    public val hasThinkingBadge: Boolean get() = supportsThinking

    public val supportsEffortAdjustment: Boolean
        get() = !isDisabled && !isOrchestrator && supportedEfforts.size > 1

    public val canonicalDisplayName: String
        get() = canonicalDisplayName(displayName)

    public fun resolvedDisabledBadge(language: AppLanguage = AppLanguage.ENGLISH): String =
        language.t("Unavailable", "不可用")

    public val shortOrchestratorRoleLabel: String
        get() {
            val planner = plannerModelName?.trim().orEmpty()
            if (planner.isNotEmpty()) {
                return stripGeminiFamilyPrefix(planner)
            }
            val start = displayName.indexOf('(')
            val end = displayName.lastIndexOf(')')
            if (start >= 0 && end > start + 1) {
                return stripGeminiFamilyPrefix(displayName.substring(start + 1, end).trim())
            }
            return "Neon"
        }

    public val orchestratorSubtitle: String
        get() {
            val plannerShort = shortOrchestratorRoleLabel
            val executorShort = executorModelName?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { stripGeminiFamilyPrefix(it) }
                ?: "Hydrogen"
            return "$plannerShort plans · $executorShort executes"
        }

    public fun resolvedModelId(effort: ThinkingEffortLevel = thinkingEffort): String =
        effortVariantModelIds[effort.cliValue]?.takeIf { it.isNotEmpty() } ?: modelId

    public fun resolvedIsModelAlias(effort: ThinkingEffortLevel = thinkingEffort): Boolean =
        effortVariantAliases[effort.cliValue] ?: isModelAlias

    public fun effortForVariantModelId(id: String): ThinkingEffortLevel? {
        if (id.isBlank()) return null
        val matchedKey = effortVariantModelIds.entries.firstOrNull { it.value == id }?.key ?: return null
        return ThinkingEffortLevel.entries.firstOrNull { it.cliValue == matchedKey }
    }

    public fun containsModelId(id: String): Boolean =
        id.isNotBlank() && (modelId == id || effortVariantModelIds.values.any { it == id })

    public fun clampedEffort(requested: ThinkingEffortLevel): ThinkingEffortLevel {
        if (isOrchestrator || supportedEfforts.isEmpty()) return thinkingEffort
        if (requested in supportedEfforts) return requested
        if (thinkingEffort in supportedEfforts) return thinkingEffort
        if (ThinkingEffortLevel.HIGH in supportedEfforts) return ThinkingEffortLevel.HIGH
        if (ThinkingEffortLevel.MEDIUM in supportedEfforts) return ThinkingEffortLevel.MEDIUM
        return supportedEfforts.first()
    }

    public fun selectingEffort(targetEffort: ThinkingEffortLevel): CascadeModelConfig {
        if (isOrchestrator || supportedEfforts.isEmpty()) return this
        val resolved = clampedEffort(targetEffort)
        return copy(
            modelId = resolvedModelId(resolved),
            thinkingEffort = resolved,
            isModelAlias = resolvedIsModelAlias(resolved),
        )
    }

    public data class ParsedEffortLabel(
        public val baseName: String,
        public val effort: ThinkingEffortLevel,
    )

    public data class RawModelVariantEntry(
        public val config: CascadeModelConfig,
        public val explicitSupportedEfforts: List<ThinkingEffortLevel>? = null,
        public val isRecommended: Boolean = false,
        public val rawDescription: String? = null,
        public val quotaSuffix: String? = null,
    )

    public companion object {
        private val CANONICAL_EFFORT_ORDER: List<ThinkingEffortLevel> = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH,
            ThinkingEffortLevel.EXTRA,
        )

        private val EFFORT_LABEL_SUFFIXES: List<Pair<String, ThinkingEffortLevel>> = listOf(
            " (Extra High)" to ThinkingEffortLevel.EXTRA,
            " (XHigh)" to ThinkingEffortLevel.EXTRA,
            " (X-High)" to ThinkingEffortLevel.EXTRA,
            " (Extra)" to ThinkingEffortLevel.EXTRA,
            " (Max)" to ThinkingEffortLevel.EXTRA,
            " (High)" to ThinkingEffortLevel.HIGH,
            " (Medium)" to ThinkingEffortLevel.MEDIUM,
            " (Med)" to ThinkingEffortLevel.MEDIUM,
            " (Low)" to ThinkingEffortLevel.LOW,
            " (Minimal)" to ThinkingEffortLevel.LOW,
            " Extra High" to ThinkingEffortLevel.EXTRA,
            " XHigh" to ThinkingEffortLevel.EXTRA,
            " X-High" to ThinkingEffortLevel.EXTRA,
            " High" to ThinkingEffortLevel.HIGH,
            " Medium" to ThinkingEffortLevel.MEDIUM,
            " Low" to ThinkingEffortLevel.LOW,
        )

        private fun stripGeminiFamilyPrefix(name: String): String {
            var cleaned = name.trim()
            for (prefix in listOf("Gemini 4 ", "Gemini 3.8 ", "Gemini 3.1 ", "Gemini 3 ", "Gemini ")) {
                if (cleaned.startsWith(prefix, ignoreCase = true) && cleaned.length > prefix.length) {
                    cleaned = cleaned.drop(prefix.length).trim()
                    break
                }
            }
            return cleaned.ifEmpty { name.trim() }
        }

        public val availableAgents: List<String> = listOf(
            "Default",
            "go-reviewer",
            "release-captain",
        )

        public fun isGenericBadgeLabel(text: String): Boolean {
            return when (text.trim().lowercase()) {
                "new", "beta", "preview", "alpha", "experimental", "recommended",
                "legacy", "leaving soon", "notice", "paid pro", "paid ultra",
                "paid", "unavailable", "disabled", "locked", "upgrade" -> true
                else -> false
            }
        }

        public fun isPaidOrLockedBadgeLabel(text: String?): Boolean {
            val norm = text?.trim()?.lowercase().orEmpty()
            if (norm.isEmpty()) return false
            return norm == "paid pro" ||
                norm == "paid ultra" ||
                norm == "paid" ||
                norm == "upgrade" ||
                norm == "upgrade required" ||
                norm == "unavailable" ||
                norm == "disabled" ||
                norm == "locked" ||
                norm == "not included" ||
                norm.startsWith("paid ") ||
                norm.contains("pro only") ||
                norm.contains("ultra only")
        }

        public fun canonicalDisplayName(label: String): String {
            var name = label.trim()
            if (name.endsWith(" (Thinking)", ignoreCase = true) && name.length > " (Thinking)".length) {
                name = name.dropLast(" (Thinking)".length).trim()
            }
            return name
        }

        public fun stripEffortSuffix(label: String): ParsedEffortLabel? {
            val trimmed = label.trim()
            for ((suffix, effort) in EFFORT_LABEL_SUFFIXES) {
                if (trimmed.endsWith(suffix, ignoreCase = true)) {
                    val base = trimmed.dropLast(suffix.length).trim()
                    if (base.isNotEmpty()) {
                        return ParsedEffortLabel(baseName = base, effort = effort)
                    }
                }
            }
            return null
        }

        public fun parseEffortToken(rawToken: String): ThinkingEffortLevel? =
            when (rawToken.trim().lowercase()) {
                "xhigh", "x-high", "extra", "extra high", "extra_high", "max" -> ThinkingEffortLevel.EXTRA
                "high" -> ThinkingEffortLevel.HIGH
                "medium", "med" -> ThinkingEffortLevel.MEDIUM
                "low", "minimal" -> ThinkingEffortLevel.LOW
                else -> null
            }

        private data class SuffixedMember(
            val entry: RawModelVariantEntry,
            val baseName: String,
            val effort: ThinkingEffortLevel,
        )

        /**
         * Groups flat per-effort upstream `clientModelConfigs` entries (e.g. `Gemini 4 Neon (High)`,
         * `Gemini 4 Neon (XHigh)`, `Gemini 4 Neon (Medium)`, `Gemini 4 Neon (Low)`) into a single
         * selectable model family (`Gemini 4 Neon`) whose `supportedEfforts` and `effortVariantModelIds`
         * reflect the exact effort tiers advertised by the server.
         *
         * Single-variant models with a fixed effort suffix (e.g. `GPT-OSS 120B (Medium)`) remain
         * ungrouped with `supportedEfforts = emptyList()` (matching Antigravity Desktop),
         * disabled/plan-locked families collapse cleanly into a single non-selectable row with
         * `isDisabled = true` and `supportedEfforts = emptyList()`, and Orchestrator presets
         * (`Orchestrator (Neon)`, `Orchestrator (Carbon)`, `Orchestrator (Argon)`) remain separate
         * entries without effort tiers.
         */
        public fun groupEffortVariants(
            entries: List<RawModelVariantEntry>,
            defaultModelId: String? = null,
        ): List<CascadeModelConfig> {
            if (entries.isEmpty()) return emptyList()

            val groupedByKey = linkedMapOf<String, MutableList<SuffixedMember>>()
            val entryGroupKey = arrayOfNulls<String>(entries.size)

            entries.forEachIndexed { idx, entry ->
                if (entry.config.isOrchestrator) return@forEachIndexed
                val parsed = stripEffortSuffix(entry.config.displayName) ?: return@forEachIndexed
                val cleanBase = canonicalDisplayName(parsed.baseName)
                val key = cleanBase.lowercase()
                entryGroupKey[idx] = key
                groupedByKey.getOrPut(key) { mutableListOf() }.add(
                    SuffixedMember(entry = entry, baseName = cleanBase, effort = parsed.effort),
                )
            }

            val emittedKeys = mutableSetOf<String>()
            val result = mutableListOf<CascadeModelConfig>()

            entries.forEachIndexed { idx, entry ->
                val key = entryGroupKey[idx]
                if (key == null) {
                    val cfg = when {
                        entry.config.isDisabled -> entry.config.copy(
                            supportedEfforts = emptyList(),
                            isNewBadge = false,
                            isDefault = false,
                        )
                        entry.config.isOrchestrator -> entry.config.copy(supportedEfforts = emptyList())
                        else -> entry.config
                    }
                    result.add(cfg)
                    return@forEachIndexed
                }

                if (!emittedKeys.add(key)) return@forEachIndexed
                val members = groupedByKey[key].orEmpty()
                if (members.size == 1) {
                    val only = members.first().entry
                    val explicit = only.explicitSupportedEfforts
                    when {
                        only.config.isDisabled -> result.add(
                            only.config.copy(
                                displayName = members.first().baseName,
                                supportedEfforts = emptyList(),
                                isNewBadge = false,
                                isDefault = false,
                            ),
                        )
                        explicit != null && explicit.size > 1 -> result.add(only.config.copy(supportedEfforts = explicit))
                        else -> result.add(only.config.copy(supportedEfforts = emptyList()))
                    }
                    return@forEachIndexed
                }

                val enabledMembers = members.filterNot { it.entry.config.isDisabled }
                val allDisabled = enabledMembers.isEmpty()
                val activeMembers = if (allDisabled) members else enabledMembers

                val variantIds = linkedMapOf<String, String>()
                val variantAliases = linkedMapOf<String, Boolean>()
                if (!allDisabled) {
                    for (member in activeMembers) {
                        val effortKey = member.effort.cliValue
                        if (effortKey !in variantIds) {
                            variantIds[effortKey] = member.entry.config.modelId
                            variantAliases[effortKey] = member.entry.config.isModelAlias
                        }
                    }
                }
                val sortedEfforts = if (allDisabled) {
                    emptyList()
                } else {
                    CANONICAL_EFFORT_ORDER.filter { it.cliValue in variantIds }
                }
                val representative = activeMembers.firstOrNull { defaultModelId != null && it.entry.config.modelId == defaultModelId }
                    ?: activeMembers.firstOrNull { it.entry.isRecommended }
                    ?: activeMembers.first()

                val cleanName = members.first().baseName
                val nonNewTag = activeMembers.firstNotNullOfOrNull { member ->
                    member.entry.config.badgeTag?.takeIf { it.isNotBlank() && !it.equals("New", ignoreCase = true) }
                }
                val isNew = !allDisabled && nonNewTag == null && activeMembers.any { it.entry.config.isNewBadge }
                val resolvedBadgeTag = nonNewTag
                    ?: activeMembers.firstNotNullOfOrNull { it.entry.config.badgeTag?.takeIf { t -> t.isNotBlank() } }
                    ?: if (isNew) "New" else null
                val rawDesc = representative.entry.rawDescription
                    ?: activeMembers.firstNotNullOfOrNull { it.entry.rawDescription }
                val baseSubtitle = rawDesc ?: descriptiveSubtitle(cleanName)
                val finalSubtitle = representative.entry.quotaSuffix?.let { "$baseSubtitle · $it" } ?: baseSubtitle

                result.add(
                    representative.entry.config.copy(
                        modelId = representative.entry.config.modelId,
                        displayName = cleanName,
                        subtitle = finalSubtitle,
                        supportsThinking = activeMembers.any { it.entry.config.supportsThinking },
                        isThinkingEnabled = activeMembers.any { it.entry.config.isThinkingEnabled },
                        thinkingEffort = representative.effort,
                        badgeTag = resolvedBadgeTag,
                        isDefault = !allDisabled && (
                            activeMembers.any { it.entry.config.isDefault } ||
                                (defaultModelId != null && activeMembers.any { it.entry.config.modelId == defaultModelId })
                            ),
                        supportedEfforts = sortedEfforts,
                        isNewBadge = isNew,
                        requiresUpgradeNote = representative.entry.config.requiresUpgradeNote
                            ?: activeMembers.firstNotNullOfOrNull { it.entry.config.requiresUpgradeNote },
                        isModelAlias = representative.entry.config.isModelAlias,
                        effortVariantModelIds = variantIds,
                        effortVariantAliases = variantAliases,
                        isDisabled = allDisabled,
                        disabledReason = if (allDisabled) {
                            representative.entry.config.disabledReason
                                ?: members.firstNotNullOfOrNull { it.entry.config.disabledReason }
                        } else {
                            null
                        },
                        requiresPaidPlan = if (allDisabled) {
                            members.any { it.entry.config.requiresPaidPlan }
                        } else {
                            false
                        },
                    ),
                )
            }

            return result
        }

        /**
         * Partitions selectable (`!isDisabled`) non-orchestrator models into primary picker rows
         * (up to 6, ordered by official Antigravity flagship priority using ID OR clean name matching
         * so live `MODEL_PLACEHOLDER_Mxx` IDs never fall back to stale offline defaults) and remaining
         * `More models` rows. Disabled/plan-locked models are returned separately by [disabledModels].
         */
        public fun partitionPrimaryAndExtraModels(
            catalog: List<CascadeModelConfig>,
        ): Pair<List<CascadeModelConfig>, List<CascadeModelConfig>> {
            val nonOrch = catalog.filterNot { it.isOrchestrator || it.isDisabled }
            if (nonOrch.isEmpty()) return emptyList<CascadeModelConfig>() to emptyList()

            val matchers: List<(CascadeModelConfig) -> Boolean> = listOf(
                { m -> m.modelId == "MODEL_GOOGLE_GEMINI_4_NEON" || m.canonicalDisplayName.contains("gemini 4 neon", ignoreCase = true) },
                { m -> m.modelId == "MODEL_GOOGLE_GEMINI_4_CARBON" || m.canonicalDisplayName.contains("gemini 4 carbon", ignoreCase = true) },
                { m -> m.modelId == "MODEL_GOOGLE_GEMINI_4_ARGON" || m.canonicalDisplayName.contains("gemini 4 argon", ignoreCase = true) },
                { m -> m.modelId == "MODEL_GOOGLE_GEMINI_4_HYDROGEN" || m.canonicalDisplayName.contains("gemini 4 hydrogen", ignoreCase = true) },
                { m ->
                    m.modelId == "MODEL_CLAUDE_5_5_OPUS_THINKING" ||
                        m.canonicalDisplayName.contains("claude opus 5.5", ignoreCase = true) ||
                        m.canonicalDisplayName.contains("claude 5.5 opus", ignoreCase = true)
                },
                { m -> m.modelId == "MODEL_GOOGLE_GEMINI_3_8_FLASH" || m.canonicalDisplayName.contains("gemini 3.8 flash", ignoreCase = true) },
            )

            val primary = mutableListOf<CascadeModelConfig>()
            val usedIds = mutableSetOf<String>()

            for (matcher in matchers) {
                val found = nonOrch.firstOrNull { it.modelId !in usedIds && matcher(it) }
                if (found != null) {
                    primary.add(found)
                    usedIds.add(found.modelId)
                }
            }
            if (primary.size < 6) {
                for (model in nonOrch) {
                    if (model.modelId !in usedIds) {
                        primary.add(model)
                        usedIds.add(model.modelId)
                        if (primary.size >= 6) break
                    }
                }
            }
            val extra = nonOrch.filterNot { it.modelId in usedIds }
            return primary to extra
        }

        /**
         * Returns server-reported disabled / plan-locked models (e.g. `Paid Pro` models on Starter accounts)
         * deduplicated by canonical display name while preserving server order.
         */
        public fun disabledModels(catalog: List<CascadeModelConfig>): List<CascadeModelConfig> {
            val seen = mutableSetOf<String>()
            return catalog.filter { model ->
                model.isDisabled && seen.add(model.canonicalDisplayName.lowercase())
            }
        }

        public fun descriptiveSubtitle(modelLabel: String): String {
            val lower = modelLabel.lowercase()
            return when {
                lower.contains("flash") -> "Fastest responses and lightweight edits"
                lower.contains("opus") -> "Frontier Anthropic reasoning for complex architecture"
                lower.contains("sonnet") -> "Balanced Anthropic coding & reasoning"
                lower.contains("(xhigh)") || lower.contains("(x-high)") ||
                    lower.contains("(extra high)") || lower.contains("(max)") ->
                    "Maximum reasoning depth for the hardest tasks"
                lower.contains("(high)") -> "Deep reasoning for complex, multi-step tasks"
                lower.contains("(medium)") || lower.contains("(med)") ->
                    "Balanced speed and reasoning for daily work"
                lower.contains("(low)") || lower.contains("(minimal)") ->
                    "Faster responses for quick, everyday edits"
                lower.contains("gpt") || lower.contains("o3") || lower.contains("o4") ->
                    "OpenAI coding & reasoning model"
                else -> "Deep reasoning for long, multi-step tasks"
            }
        }

        /**
         * Live Antigravity 2.33+ default model catalog (Gemini 4 Neon default, Carbon, Argon,
         * Hydrogen, Orchestrator dual-model presets, Gemini 3.8 Flash, Claude 5.5, and Gemini 3.1/3).
         */
        public val liveDefaultCatalog: List<CascadeModelConfig> = listOf(
            CascadeModelConfig(
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                displayName = "Gemini 4 Neon",
                subtitle = "Default frontier reasoning · 512K context · 4 thinking levels",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                badgeTag = "New",
                isDefault = true,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                    ThinkingEffortLevel.EXTRA,
                ),
                isNewBadge = true,
            ),
            CascadeModelConfig(
                modelId = "MODEL_ORCHESTRATOR_NEON",
                displayName = "Orchestrator (Neon)",
                subtitle = "Plans with Gemini 4 Neon · implements with Gemini 4 Hydrogen",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                isOrchestrator = true,
                plannerModelName = "Gemini 4 Neon",
                executorModelName = "Gemini 4 Hydrogen",
                supportedEfforts = emptyList(),
                isNewBadge = false,
                isModelAlias = true,
            ),
            CascadeModelConfig(
                modelId = "MODEL_ORCHESTRATOR_CARBON",
                displayName = "Orchestrator (Carbon)",
                subtitle = "Plans with Gemini 4 Carbon · implements with Gemini 4 Hydrogen",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                isOrchestrator = true,
                plannerModelName = "Gemini 4 Carbon",
                executorModelName = "Gemini 4 Hydrogen",
                supportedEfforts = emptyList(),
                isNewBadge = false,
                requiresUpgradeNote = "Google AI Ultra",
                isModelAlias = true,
            ),
            CascadeModelConfig(
                modelId = "MODEL_ORCHESTRATOR_ARGON",
                displayName = "Orchestrator (Argon)",
                subtitle = "Plans with Gemini 4 Argon · implements with Gemini 4 Hydrogen",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                isOrchestrator = true,
                plannerModelName = "Gemini 4 Argon",
                executorModelName = "Gemini 4 Hydrogen",
                supportedEfforts = emptyList(),
                isNewBadge = false,
                isModelAlias = true,
            ),
            CascadeModelConfig(
                modelId = "MODEL_GOOGLE_GEMINI_4_CARBON",
                displayName = "Gemini 4 Carbon",
                subtitle = "Strongest long-horizon SWE, scientific & security reasoning",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
                isNewBadge = false,
                requiresUpgradeNote = "Google AI Ultra",
            ),
            CascadeModelConfig(
                modelId = "MODEL_GOOGLE_GEMINI_4_ARGON",
                displayName = "Gemini 4 Argon",
                subtitle = "High-depth architecture & multi-file debugging",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
                isNewBadge = false,
            ),
            CascadeModelConfig(
                modelId = "MODEL_GOOGLE_GEMINI_4_HYDROGEN",
                displayName = "Gemini 4 Hydrogen",
                subtitle = "Fast, dependable coding & agentic execution · 4 thinking levels",
                mode = CascadeExecutionMode.FAST,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                    ThinkingEffortLevel.EXTRA,
                ),
                isNewBadge = false,
            ),
            CascadeModelConfig(
                modelId = "MODEL_GOOGLE_GEMINI_3_8_FLASH",
                displayName = "Gemini 3.8 Flash",
                subtitle = "Fastest responses across all plans",
                mode = CascadeExecutionMode.FAST,
                supportsThinking = false,
                isThinkingEnabled = false,
                thinkingEffort = ThinkingEffortLevel.MEDIUM,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
            ),
            CascadeModelConfig(
                modelId = "MODEL_CLAUDE_5_5_OPUS_THINKING",
                displayName = "Claude Opus 5.5 (Thinking)",
                subtitle = "Frontier Anthropic reasoning for complex architecture",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
                isNewBadge = false,
                requiresUpgradeNote = "Google AI Pro or Ultra",
            ),
            CascadeModelConfig(
                modelId = "MODEL_CLAUDE_5_5_SONNET_THINKING",
                displayName = "Claude Sonnet 5.5 (Thinking)",
                subtitle = "Balanced Anthropic coding & extended thinking",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
                isNewBadge = false,
                requiresUpgradeNote = "Google AI Pro or Ultra",
            ),
            CascadeModelConfig(
                modelId = "MODEL_PLACEHOLDER_M37",
                displayName = "Gemini 3.1 Pro",
                subtitle = "Deep reasoning for long, multi-step tasks",
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = true,
                thinkingEffort = ThinkingEffortLevel.HIGH,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
            ),
            CascadeModelConfig(
                modelId = "MODEL_PLACEHOLDER_M18",
                displayName = "Gemini 3 Flash",
                subtitle = "Legacy Gemini 3 fast execution model",
                mode = CascadeExecutionMode.FAST,
                supportsThinking = false,
                isThinkingEnabled = false,
                thinkingEffort = ThinkingEffortLevel.MEDIUM,
                supportedEfforts = listOf(
                    ThinkingEffortLevel.LOW,
                    ThinkingEffortLevel.MEDIUM,
                    ThinkingEffortLevel.HIGH,
                ),
            ),
        )
    }
}

/**
 * Official store links & third-party client disclosure copy for paid Google AI Pro / Ultra models.
 * PocketAntigravity is an independent third-party client and does NOT process in-app purchases;
 * users subscribe via the official Google app and refresh their catalog.
 */
public object OfficialGoogleSubscriptionLinks {
    public const val IOS_GOOGLE_APP_STORE_URL: String =
        "https://apps.apple.com/app/google/id284815942"
    public const val ANDROID_GOOGLE_APP_PACKAGE: String =
        "com.google.android.googlequicksearchbox"
    public const val ANDROID_GOOGLE_APP_PLAY_STORE_URL: String =
        "https://play.google.com/store/apps/details?id=com.google.android.googlequicksearchbox"

    public fun paidModelsSectionHeader(
        language: AppLanguage,
        @Suppress("UNUSED_PARAMETER") hasPaidPlanRestriction: Boolean = false,
    ): String = language.t(
        "Unavailable on your current account",
        "当前账号暂不可用",
    )

    public fun thirdPartyPurchaseNotice(language: AppLanguage): String = language.t(
        "This is a third-party app and does not support purchases. To use this model, please download the official Google app to subscribe, then tap Refresh.",
        "本 App 是第三方应用，不支持购买。如需使用此模型，请下载官方 Google 应用购买，开通后点击刷新即可同步。",
    )
}

@Serializable
public data class LiveModelCatalogResult(
    public val models: List<CascadeModelConfig>,
    public val quota: ModelUsageQuota? = null,
    public val customAgents: List<String> = emptyList(),
    public val defaultModelId: String? = models.firstOrNull { !it.isDisabled }?.modelId ?: models.firstOrNull()?.modelId,
    public val isFromLiveServer: Boolean = true,
    public val accountPlanDisplayName: String? = null,
    public val isStarterOrFreeTier: Boolean = false,
    public val upgradeSubscriptionUri: String? = null,
)

@Serializable(with = SlashCommandCategorySerializer::class)
public enum class SlashCommandCategory {
    FEATURED,
    APP_AND_CLI,
    APP_ONLY,
    CUSTOM_SKILL,
}

public object SlashCommandCategorySerializer : ResilientEnumSerializer<SlashCommandCategory>(
    serialName = "dev.antigravity.shared.model.SlashCommandCategory",
    entriesProvider = { SlashCommandCategory.entries },
    fallbackProvider = { SlashCommandCategory.APP_AND_CLI },
)

@Serializable(with = SlashCommandExecutionKindSerializer::class)
public enum class SlashCommandExecutionKind {
    PROMPT_PREFIX,
    CLIENT_ACTION,
}

public object SlashCommandExecutionKindSerializer : ResilientEnumSerializer<SlashCommandExecutionKind>(
    serialName = "dev.antigravity.shared.model.SlashCommandExecutionKind",
    entriesProvider = { SlashCommandExecutionKind.entries },
    fallbackProvider = { SlashCommandExecutionKind.PROMPT_PREFIX },
)

@Serializable
public data class SlashCommandMatchContext(
    public val query: String,
    public val tokenStartIndex: Int,
    public val precedingCommands: Set<String> = emptySet(),
) {
    public val isChainedCommand: Boolean get() = precedingCommands.isNotEmpty()
}

@Serializable
public data class SlashCommandItem(
    public val command: String,
    public val title: String,
    public val summary: String,
    public val icon: SemanticIcon,
    public val category: SlashCommandCategory = SlashCommandCategory.FEATURED,
    public val availableInRemoteAgent: Boolean = true,
    public val requiresPaidPlan: Boolean = false,
    public val aliases: List<String> = emptyList(),
    public val executionKind: SlashCommandExecutionKind = SlashCommandExecutionKind.PROMPT_PREFIX,
    public val availableInNewConversation: Boolean = true,
    public val scopeLabel: String? = null,
    public val isBuiltInSkill: Boolean = false,
) {
    public val id: String get() = command

    /** True when this command belongs under the `Skills` section in the `/` picker. */
    public val isSkillSection: Boolean
        get() = category == SlashCommandCategory.CUSTOM_SKILL || isBuiltInSkill

    public companion object {
        /**
         * Complete Antigravity 2.0 Web / App slash command & built-in skill catalog (v2.37 aligned).
         * Dynamic workspace / global / plugin skills are merged via [commands].
         */
        public val allCommands: List<SlashCommandItem> = listOf(
            // Core Actions — Planning, Context, Autonomy & Orchestration
            SlashCommandItem(
                command = "/plan",
                title = "Implementation Plan",
                summary = "Explore first, then draft a reviewable step-by-step plan before editing",
                icon = SemanticIcon.COMMAND_PLAN,
                category = SlashCommandCategory.FEATURED,
                aliases = listOf("/planning"),
            ),
            SlashCommandItem(
                command = "/grill-me",
                title = "Design Alignment Interview",
                summary = "Interview one question at a time to resolve design decisions before building",
                icon = SemanticIcon.COMMAND_GRILL_ME,
                category = SlashCommandCategory.FEATURED,
            ),
            SlashCommandItem(
                command = "/goal",
                title = "Autonomous Goal Loop",
                summary = "Keep working autonomously until the goal is verified complete",
                icon = SemanticIcon.COMMAND_GOAL,
                category = SlashCommandCategory.FEATURED,
            ),
            SlashCommandItem(
                command = "/compact",
                title = "Compact Context",
                summary = "Summarize conversation history to free up context; optionally add a next instruction",
                icon = SemanticIcon.COMMAND_COMPACT,
                category = SlashCommandCategory.FEATURED,
                availableInNewConversation = false,
            ),
            SlashCommandItem(
                command = "/schedule",
                title = "Schedule Task",
                summary = "Run an instruction on a recurring cron schedule or a one-time timer",
                icon = SemanticIcon.COMMAND_SCHEDULE,
                category = SlashCommandCategory.APP_AND_CLI,
            ),
            SlashCommandItem(
                command = "/browser",
                title = "Browser Subagent",
                summary = "Browse the web, inspect live pages, and interact with web applications",
                icon = SemanticIcon.COMMAND_BROWSER,
                category = SlashCommandCategory.APP_AND_CLI,
                availableInRemoteAgent = false,
            ),
            SlashCommandItem(
                command = "/boost",
                title = "Deep Reasoning Boost",
                summary = "Deep thinking, strategic planning, multiple perspectives, and rigorous verification",
                icon = SemanticIcon.COMMAND_BOOST,
                category = SlashCommandCategory.FEATURED,
                requiresPaidPlan = true,
            ),
            SlashCommandItem(
                command = "/swarm",
                title = "Agent Swarm",
                summary = "Coordinate named parallel workers and a verifier over a shared message board",
                icon = SemanticIcon.COMMAND_SWARM,
                category = SlashCommandCategory.FEATURED,
                requiresPaidPlan = true,
            ),
            SlashCommandItem(
                command = "/teamwork",
                title = "Collaborative Agent Team",
                summary = "Tackle large multi-step projects with a team of autonomous agents",
                icon = SemanticIcon.COMMAND_TEAMWORK,
                category = SlashCommandCategory.FEATURED,
                requiresPaidPlan = true,
                aliases = listOf("/teamwork-preview"),
            ),
            SlashCommandItem(
                command = "/run-workflow",
                title = "Dynamic Python Workflow",
                summary = "Generate & approve a Python script orchestrating parallel() / pipeline() agents",
                icon = SemanticIcon.COMMAND_WORKFLOW,
                category = SlashCommandCategory.FEATURED,
                requiresPaidPlan = true,
            ),
            SlashCommandItem(
                command = "/learn",
                title = "Learn Rules & Skills",
                summary = "Persist corrections and setups from this session as reusable rules and skills",
                icon = SemanticIcon.COMMAND_LEARN,
                category = SlashCommandCategory.APP_AND_CLI,
            ),
            SlashCommandItem(
                command = "/automation",
                title = "Create Automation",
                summary = "Interactive guide to design and create a recurring scheduled automation",
                icon = SemanticIcon.COMMAND_AUTOMATION,
                category = SlashCommandCategory.APP_ONLY,
            ),
            SlashCommandItem(
                command = "/plugin",
                title = "Manage Plugins",
                summary = "Install, enable, disable, or author plugins bundling skills, rules, and MCP servers",
                icon = SemanticIcon.COMMAND_PLUGIN,
                category = SlashCommandCategory.APP_AND_CLI,
                aliases = listOf("/plugins"),
            ),
            // Client-Executed Session & UI Shortcuts
            SlashCommandItem(
                command = "/new",
                title = "New Conversation",
                summary = "Clear the current thread view and start a fresh conversation",
                icon = SemanticIcon.COMMAND_NEW_CHAT,
                category = SlashCommandCategory.APP_AND_CLI,
                aliases = listOf("/clear"),
                executionKind = SlashCommandExecutionKind.CLIENT_ACTION,
                availableInNewConversation = false,
            ),
            SlashCommandItem(
                command = "/model",
                title = "Switch Model",
                summary = "Open the Model & Thinking Effort selector",
                icon = SemanticIcon.COMMAND_MODEL,
                category = SlashCommandCategory.APP_AND_CLI,
                aliases = listOf("/mode"),
                executionKind = SlashCommandExecutionKind.CLIENT_ACTION,
            ),
            SlashCommandItem(
                command = "/permissions",
                title = "Permissions Preset",
                summary = "Choose Request Review, Default, Auto, or Turbo permissions for this conversation",
                icon = SemanticIcon.COMMAND_PERMISSIONS,
                category = SlashCommandCategory.APP_AND_CLI,
                executionKind = SlashCommandExecutionKind.CLIENT_ACTION,
            ),
            // Built-in Antigravity Skills
            SlashCommandItem(
                command = "/generative_ui",
                title = "Generative UI",
                summary = "Render rich interactive HTML charts, diagrams, and control widgets inline",
                icon = SemanticIcon.COMMAND_GENERATIVE_UI,
                category = SlashCommandCategory.APP_ONLY,
                aliases = listOf("/generative-ui"),
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/agy-customizations",
                title = "Customizations Guide",
                summary = "Inspect and author rules, skills, plugins, hooks, and MCP servers",
                icon = SemanticIcon.COMMAND_CUSTOMIZATIONS,
                category = SlashCommandCategory.APP_AND_CLI,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/antigravity-guide",
                title = "Antigravity Guide",
                summary = "Quick reference and documentation guide for Antigravity App, CLI, IDE & SDK",
                icon = SemanticIcon.COMMAND_GUIDE,
                category = SlashCommandCategory.APP_AND_CLI,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/conversations",
                title = "Manage Conversations",
                summary = "List, search, rename, pin, archive, tag, or create local conversations",
                icon = SemanticIcon.COMMAND_CONVERSATIONS,
                category = SlashCommandCategory.APP_ONLY,
                availableInRemoteAgent = false,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/mcp-app-development",
                title = "MCP App Development",
                summary = "Build, package, theme, and debug interactive MCP Apps for Antigravity",
                icon = SemanticIcon.COMMAND_PLUGIN,
                category = SlashCommandCategory.APP_ONLY,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/migrate-agent-settings",
                title = "Migrate Agent Settings",
                summary = "Import MCP servers, skills, commands & rules from Claude Code, Codex, or Cursor",
                icon = SemanticIcon.COMMAND_MIGRATE,
                category = SlashCommandCategory.APP_AND_CLI,
                availableInRemoteAgent = false,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
            SlashCommandItem(
                command = "/migrate-workflows",
                title = "Migrate Legacy Workflows",
                summary = "Migrate legacy workflow files to modern Agent Skills",
                icon = SemanticIcon.COMMAND_MIGRATE,
                category = SlashCommandCategory.APP_AND_CLI,
                availableInRemoteAgent = false,
                scopeLabel = "Built-in",
                isBuiltInSkill = true,
            ),
        )

        public fun commands(
            isRemoteAgent: Boolean,
            customSkills: List<SkillSummary> = emptyList(),
            isNewConversation: Boolean = false,
            liveCommands: List<SlashCommandItem>? = null,
        ): List<SlashCommandItem> {
            val baseCommands = if (!liveCommands.isNullOrEmpty()) {
                val filteredLive = liveCommands.filter { item ->
                    (!isRemoteAgent || item.availableInRemoteAgent) &&
                        (!isNewConversation || item.availableInNewConversation)
                }
                val liveSeen = filteredLive.map { it.command.lowercase() }.toMutableSet()
                val localClientActions = allCommands.filter { item ->
                    item.executionKind == SlashCommandExecutionKind.CLIENT_ACTION &&
                        (!isRemoteAgent || item.availableInRemoteAgent) &&
                        (!isNewConversation || item.availableInNewConversation) &&
                        liveSeen.add(item.command.lowercase())
                }
                filteredLive + localClientActions
            } else {
                allCommands.filter { item ->
                    (!isRemoteAgent || item.availableInRemoteAgent) &&
                        (!isNewConversation || item.availableInNewConversation)
                }
            }
            val seen = baseCommands.map { it.command.lowercase() }.toMutableSet()
            val dynamicSkills = mutableListOf<SlashCommandItem>()
            for (skill in customSkills) {
                if (!skill.isEnabled) continue
                val cleanName = skill.name.trim().removePrefix("/")
                if (cleanName.isEmpty()) continue
                val cmd = "/$cleanName"
                if (seen.add(cmd.lowercase())) {
                    dynamicSkills.add(
                        SlashCommandItem(
                            command = cmd,
                            title = cleanName,
                            summary = skill.description.ifBlank { "${skill.scope} skill" },
                            icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                            category = SlashCommandCategory.CUSTOM_SKILL,
                            scopeLabel = skill.scope.ifBlank { "Workspace" },
                        ),
                    )
                }
            }
            // Place workspace/global/plugin skills right ahead of built-in skills so user skills stay prominent.
            val actions = baseCommands.filterNot { it.isSkillSection }
            val builtInSkills = baseCommands.filter { it.isSkillSection }
            return actions + dynamicSkills + builtInSkills
        }

        /**
         * Detects an active trailing `/command` token in [draft] (including composable chains
         * like `/plan /gr`), returning `null` once a trailing space or non-command prose starts.
         */
        public fun activeSlashContext(draft: String): SlashCommandMatchContext? {
            if (draft.isEmpty() || draft.last().isWhitespace()) return null
            val leadingTrimmedStart = draft.indexOfFirst { !it.isWhitespace() }
            if (leadingTrimmedStart < 0 || draft[leadingTrimmedStart] != '/') return null

            var tokenStart = draft.length
            while (tokenStart > leadingTrimmedStart && !draft[tokenStart - 1].isWhitespace()) {
                tokenStart -= 1
            }
            val activeToken = draft.substring(tokenStart)
            if (!activeToken.startsWith("/")) return null

            val prefixSegment = draft.substring(leadingTrimmedStart, tokenStart).trim()
            val preceding = if (prefixSegment.isEmpty()) {
                emptySet()
            } else {
                val tokens = prefixSegment.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (tokens.any { !it.startsWith("/") || it.length < 2 }) return null
                tokens.map { it.lowercase() }.toSet()
            }

            return SlashCommandMatchContext(
                query = activeToken.drop(1).lowercase(),
                tokenStartIndex = tokenStart,
                precedingCommands = preceding,
            )
        }

        public fun filterForDraft(
            draft: String,
            isRemoteAgent: Boolean,
            customSkills: List<SkillSummary> = emptyList(),
            isNewConversation: Boolean = false,
            liveCommands: List<SlashCommandItem>? = null,
        ): List<SlashCommandItem> {
            val ctx = activeSlashContext(draft) ?: return emptyList()
            val eligible = commands(
                isRemoteAgent = isRemoteAgent,
                customSkills = customSkills,
                isNewConversation = isNewConversation,
                liveCommands = liveCommands,
            ).filter { item ->
                val lowerCmd = item.command.lowercase()
                if (lowerCmd in ctx.precedingCommands) return@filter false
                if (item.aliases.any { it.lowercase() in ctx.precedingCommands }) return@filter false
                if (ctx.isChainedCommand && item.executionKind == SlashCommandExecutionKind.CLIENT_ACTION) {
                    return@filter false
                }
                true
            }
            val q = ctx.query
            if (q.isEmpty()) return eligible

            fun matchRank(item: SlashCommandItem): Int? {
                val cmdName = item.command.drop(1).lowercase()
                val aliasNames = item.aliases.map { it.removePrefix("/").lowercase() }
                if (cmdName == q || aliasNames.any { it == q }) return 0
                if (cmdName.startsWith(q) || aliasNames.any { it.startsWith(q) }) return 1
                if (cmdName.contains(q) || aliasNames.any { it.contains(q) }) return 2
                if (item.title.lowercase().contains(q)) return 3
                if (item.summary.lowercase().contains(q)) return 4
                return null
            }

            return eligible
                .mapIndexedNotNull { index, item -> matchRank(item)?.let { rank -> Triple(rank, index, item) } }
                .sortedWith(compareBy<Triple<Int, Int, SlashCommandItem>> { it.first }.thenBy { it.second })
                .map { it.third }
        }

        /**
         * Replaces the active trailing `/token` in [draft] with [item.command] + trailing space,
         * preserving composed prefixes such as `/plan /gr` -> `/plan /grill-me `.
         */
        public fun applySelection(item: SlashCommandItem, toDraft: String): String {
            val ctx = activeSlashContext(toDraft)
            if (ctx == null) {
                val trimmed = toDraft.trim()
                return if (trimmed.isEmpty()) "${item.command} " else "${item.command} $trimmed"
            }
            val prefix = toDraft.substring(0, ctx.tokenStartIndex)
            return "$prefix${item.command} "
        }

        /**
         * Matches an exact standalone client-action command (including aliases like `/clear` -> `/new`).
         */
        public fun matchImmediateClientAction(draft: String): SlashCommandItem? {
            val normalized = draft.trim().lowercase()
            if (!normalized.startsWith("/") || normalized.contains(' ')) return null
            return allCommands.firstOrNull { item ->
                item.executionKind == SlashCommandExecutionKind.CLIENT_ACTION &&
                    (item.command.lowercase() == normalized || item.aliases.any { it.lowercase() == normalized })
            }
        }
    }
}

@Serializable
public data class ComposerAttachmentChip(
    public val id: String,
    public val kind: Kind,
    public val label: String,
    public val targetUri: String? = null,
    public val mimeType: String? = null,
    public val inlinePayload: String? = null,
) {
    @Serializable(with = KindSerializer::class)
    public enum class Kind {
        FILE_MENTION,
        FOLDER,
        CONVERSATION_MENTION,
        RULE_MENTION,
        PLUGIN_MENTION,
        IMAGE_SCREENSHOT,
        TERMINAL_LOG,
        SKILL,
        WORKFLOW,
        AUDIO_CLIP,
        PDF_DOCUMENT,
        VIDEO_CLIP,
        DIFF_QUOTE,
    }

    public object KindSerializer : ResilientEnumSerializer<Kind>(
        serialName = "dev.antigravity.shared.model.ComposerAttachmentChip.Kind",
        entriesProvider = { Kind.entries },
        fallbackProvider = { Kind.FILE_MENTION },
    )
}

@Serializable
public data class PendingDraftConversation(
    public val projectId: String = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
    public val projectName: String = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
    public val workspaceUri: String = "",
    public val isCloud: Boolean = false,
    public val cloudProjectId: String? = null,
    public val originInstanceUuid: String? = null,
    public val originHostName: String? = null,
    public val localProjectId: String? = null,
    public val title: String = "New Conversation",
    public val workflowCommand: String? = null,
    public val defaultGuidedPrompt: String? = null,
)

@Serializable
public sealed interface AgentsHostFilterScope {
    @Serializable
    public data object AllHosts : AgentsHostFilterScope

    @Serializable
    public data object AntigravityCloud : AgentsHostFilterScope

    @Serializable
    public data class LocalHost(
        public val id: String,
        public val name: String,
    ) : AgentsHostFilterScope
}

/**
 * Shared multi-photo payload budget keeping combined inline image bytes strictly under `1,536 KB` raw
 * (`~2.73 MB` after double Base64 encoding inside JSON `media[].inlineData` + JSPB `ProxyCommand`),
 * safely below gRPC's 4 MB (`4,194,304` B) message ceiling across both 1-hop Cloud and 2-hop Desktop Relay.
 */
public object InlineMediaBudget {
    public const val MAX_SINGLE_IMAGE_BYTES: Int = 560 * 1024
    public const val MAX_TOTAL_TURN_IMAGE_BYTES: Int = 1536 * 1024
    public const val MIN_PER_IMAGE_FLOOR_BYTES: Int = 180 * 1024

    public fun perImageByteBudget(totalImageCount: Int): Int {
        val count = maxOf(1, totalImageCount)
        return maxOf(
            MIN_PER_IMAGE_FLOOR_BYTES,
            minOf(MAX_SINGLE_IMAGE_BYTES, MAX_TOTAL_TURN_IMAGE_BYTES / count),
        )
    }

    public fun maxDimensionPx(byteBudget: Int): Int = when {
        byteBudget >= 480 * 1024 -> 1440
        byteBudget >= 340 * 1024 -> 1280
        else -> 1080
    }

    public fun estimatedRawBytesFromBase64(base64Length: Int): Int =
        (maxOf(0, base64Length) * 3) / 4

    public fun totalInlineImageRawBytes(attachments: List<ComposerAttachmentChip>): Int =
        attachments.sumOf { chip ->
            if (chip.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !chip.inlinePayload.isNullOrEmpty()) {
                estimatedRawBytesFromBase64(chip.inlinePayload.length)
            } else {
                0
            }
        }
}

