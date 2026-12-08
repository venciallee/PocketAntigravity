import Foundation

// MARK: - Top-Level Navigation, ESDD Scene & Filter Enumerations

/// Primary bottom Liquid Glass navigation tab (`UE01`, `UE06`).
public enum PrimaryTab: String, ResilientStringEnum, CaseIterable, Identifiable {
    case agents = "Agents"
    case automations = "Automations"
    case settings = "Settings"

    public var id: String { rawValue }
    public static var unknownFallback: PrimaryTab { .agents }
}

/// Deterministic ESDD verification scene identifiers (`UE01` .. `UE15`, 19 aligned boards).
public enum ESDDVerifySceneCase: String, ResilientStringEnum, CaseIterable, Identifiable {
    case agentsHome = "UE01_AGENTS_HOME"
    case sidebarDrawer = "UE01B_SIDEBAR_DRAWER"
    case displayOptions = "UE02_DISPLAY_OPTIONS"
    case contextMenuPin = "UE03_CONTEXT_MENU_PIN"
    case createProject = "UE05_CREATE_PROJECT"
    case automations = "UE06_AUTOMATIONS"
    case automationDetail = "UE06B_AUTOMATION_DETAIL"
    case automationEdit = "UE06C_AUTOMATION_EDIT"
    case chatAndComposer = "UE07_CHAT_AND_COMPOSER"
    case permissionsPreset = "UE07B_PERMISSIONS_PRESET"
    case addContext = "UE08_ADD_CONTEXT"
    case slashMenu = "UE08B_SLASH_MENU"
    case modelAndMode = "UE09_MODEL_AND_MODE"
    case structuredQuestion = "UE10_STRUCTURED_QUESTION"
    case planReview = "UE11_PLAN_REVIEW"
    case turnDiffReview = "UE12_TURN_DIFF_REVIEW"
    case liveActivitySpec = "UE13_LIVE_ACTIVITY_SPEC"
    case rulesAndSkills = "UE14_RULES_AND_SKILLS"
    case settings = "UE15_SETTINGS"

    public var id: String { rawValue }
    public static var unknownFallback: ESDDVerifySceneCase { .agentsHome }
}

/// Quick filter pills on `AgentsHomeViewController` (`UE01`).
public enum AgentsQuickFilter: String, ResilientStringEnum, CaseIterable, Identifiable {
    case all = "All"
    case running = "Running"
    case needsYou = "Needs you"
    case unread = "Unread"

    public var id: String { rawValue }
    public static var unknownFallback: AgentsQuickFilter { .all }
}

/// Active host filter scope shared by `AntigravitySessionStore` and `AgentsHomeViewController`.
public enum AgentsHostFilterScope: Codable, Sendable, Equatable, Hashable, Identifiable {
    case allHosts
    case antigravityCloud
    case localHost(id: String, name: String)

    public var id: String {
        switch self {
        case .allHosts:
            return "all-hosts"
        case .antigravityCloud:
            return "antigravity-cloud"
        case .localHost(let id, _):
            return "host-\(id)"
        }
    }

    public static func == (lhs: AgentsHostFilterScope, rhs: AgentsHostFilterScope) -> Bool {
        switch (lhs, rhs) {
        case (.allHosts, .allHosts):
            return true
        case (.antigravityCloud, .antigravityCloud):
            return true
        case (.localHost(let lhsId, _), .localHost(let rhsId, _)):
            return lhsId == rhsId
        default:
            return false
        }
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(id)
    }
}

/// Grouping dimension in `DisplayOptionsSheetView` (`UE02`).
public enum DisplayGroupBy: String, ResilientStringEnum, CaseIterable, Identifiable {
    case project = "Project"
    case host = "Host"
    case none = "None"

    public var id: String { rawValue }
    public static var unknownFallback: DisplayGroupBy { .project }
}

/// Conversation sort field in `DisplayOptionsSheetView` (`UE02`).
public enum ConversationSortField: String, ResilientStringEnum, CaseIterable, Identifiable {
    case lastUpdated = "Last Updated"
    case dateCreated = "Date Created"
    case title = "Title"

    public var id: String { rawValue }
    public static var unknownFallback: ConversationSortField { .lastUpdated }
}

/// Persisted display & sorting preferences for `AgentsHomeViewController` (`UE02`).
public struct AgentDisplayOptions: Codable, Sendable, Equatable {
    public var groupBy: DisplayGroupBy
    public var sortBy: ConversationSortField
    public var newestFirst: Bool
    public var sortProjectsOrder: String
    public var filterScopeLabel: String
    public var densityLabel: String
    public var autoPinOnMessage: Bool
    public var archivedOnly: Bool

    public init(
        groupBy: DisplayGroupBy = .project,
        sortBy: ConversationSortField = .lastUpdated,
        newestFirst: Bool = true,
        sortProjectsOrder: String = "Custom Order",
        filterScopeLabel: String = "All conversations",
        densityLabel: String = "Comfortable · Previews",
        autoPinOnMessage: Bool = false,
        archivedOnly: Bool = false
    ) {
        self.groupBy = groupBy
        self.sortBy = sortBy
        self.newestFirst = newestFirst
        self.sortProjectsOrder = sortProjectsOrder
        self.filterScopeLabel = filterScopeLabel
        self.densityLabel = densityLabel
        self.autoPinOnMessage = autoPinOnMessage
        self.archivedOnly = archivedOnly
    }

    public var sortAscending: Bool {
        get { !newestFirst }
        set { newestFirst = !newValue }
    }
}

/// Execution host target for a project (`UE01`, `UE05`).
public enum ProjectRuntimeTarget: String, ResilientStringEnum, CaseIterable, Identifiable {
    case macBookPro = "MacBook Pro"
    case cloud = "Cloud"

    public static var localDevice: ProjectRuntimeTarget { .macBookPro }
    public var id: String { rawValue }
    public static var unknownFallback: ProjectRuntimeTarget { .macBookPro }

    public var isLocalDevice: Bool { self == .macBookPro }
    public var isCloud: Bool { self == .cloud }

    public var displayTitle: String {
        switch self {
        case .macBookPro: return "Desktop"
        case .cloud: return "Cloud"
        }
    }

    public var descriptionText: String {
        switch self {
        case .macBookPro:
            return "Runs locally on your paired desktop device with direct filesystem access."
        case .cloud:
            return "Runs in its own cloud VM and keeps working while your computer sleeps."
        }
    }
}

/// Repository or folder source when creating a cloud project (`UE05`).
public enum ProjectSourceKind: String, ResilientStringEnum, CaseIterable, Identifiable {
    case noResource = "None"
    case githubRepo = "GitHub repository"
    case driveFolder = "Drive folder"

    public var id: String { rawValue }
    public static var unknownFallback: ProjectSourceKind { .githubRepo }
}

/// GitHub repository candidate row in `CreateProjectSheetView` (`UE05`).
public struct GitHubRepoItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var fullName: String
    public var visibilityLabel: String
    public var defaultBranch: String

    public init(
        id: String,
        fullName: String,
        visibilityLabel: String,
        defaultBranch: String = "main"
    ) {
        self.id = id
        self.fullName = fullName
        self.visibilityLabel = visibilityLabel
        self.defaultBranch = defaultBranch
    }

    public static let sampleCatalog: [GitHubRepoItem] = [
        GitHubRepoItem(
            id: "repo-ledger-svc",
            fullName: "acme/ledger-svc",
            visibilityLabel: "Private · Go · updated 2h ago",
            defaultBranch: "main"
        ),
        GitHubRepoItem(
            id: "repo-web-console",
            fullName: "acme/web-console",
            visibilityLabel: "Private · TypeScript · updated 1d ago",
            defaultBranch: "main"
        ),
        GitHubRepoItem(
            id: "repo-design-tokens",
            fullName: "acme/design-tokens",
            visibilityLabel: "Public · updated 5d ago",
            defaultBranch: "main"
        )
    ]
}

/// Draft form state for `CreateProjectSheetView` (`UE05`).
public struct NewProjectDraft: Codable, Sendable, Equatable {
    public var runsOn: ProjectRuntimeTarget
    public var source: ProjectSourceKind
    public var repoSearchQuery: String
    public var selectedRepo: GitHubRepoItem?
    public var branchWorktree: String
    public var projectName: String
    public var driveResourceLinks: [String]
    public var uploadedFilePaths: [String]
    public var envSetupScript: String
    public var targetHostId: String?
    public var targetHostName: String
    public var localFolderPath: String

    public init(
        runsOn: ProjectRuntimeTarget = .cloud,
        source: ProjectSourceKind = .noResource,
        repoSearchQuery: String = "",
        selectedRepo: GitHubRepoItem? = nil,
        branchWorktree: String = "",
        projectName: String = "",
        driveResourceLinks: [String] = [],
        uploadedFilePaths: [String] = [],
        envSetupScript: String = "",
        targetHostId: String? = nil,
        targetHostName: String = "",
        localFolderPath: String = ""
    ) {
        self.runsOn = runsOn
        self.source = source
        self.repoSearchQuery = repoSearchQuery
        self.selectedRepo = selectedRepo
        self.branchWorktree = branchWorktree
        self.projectName = projectName
        self.driveResourceLinks = driveResourceLinks
        self.uploadedFilePaths = uploadedFilePaths
        self.envSetupScript = envSetupScript
        self.targetHostId = targetHostId
        self.targetHostName = targetHostName
        self.localFolderPath = localFolderPath
    }

    public func resolvedProjectName() -> String {
        let explicit = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !explicit.isEmpty { return explicit }
        if runsOn == .macBookPro {
            let trimmedPath = localFolderPath
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .trimmingCharacters(in: CharacterSet(charactersIn: "/\\"))
            if !trimmedPath.isEmpty {
                let normalized = trimmedPath.replacingOccurrences(of: "\\", with: "/")
                if let last = normalized.split(separator: "/").last, !last.isEmpty {
                    return String(last)
                }
            }
        }
        if let repoSlug = selectedRepo?.fullName.split(separator: "/").last.map(String.init),
           !repoSlug.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return repoSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return "new-project"
    }

    public func resolvedLocalPathDisplay(slug: String? = nil) -> String {
        let explicitPath = localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)
        if !explicitPath.isEmpty { return explicitPath }
        return "~/code/\(slug ?? resolvedProjectName())"
    }

    public func resolvedLocalWorkspaceURI(slug: String? = nil) -> String {
        let explicitPath = localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveSlug = slug ?? resolvedProjectName()
        if explicitPath.isEmpty { return "file:///Users/dev/code/\(effectiveSlug)" }
        if explicitPath.lowercased().hasPrefix("file://") { return explicitPath }
        let normalized = explicitPath.replacingOccurrences(of: "\\", with: "/")
        if normalized.hasPrefix("/") {
            return "file://\(normalized)"
        }
        if normalized.hasPrefix("~/") {
            return "file:///Users/dev/\(normalized.dropFirst(2))"
        }
        if normalized.count >= 2 && normalized[normalized.index(after: normalized.startIndex)] == ":" {
            return "file:///\(normalized)"
        }
        return "file:///Users/dev/code/\(normalized)"
    }
}

/// Online desktop host option available for project creation.
public struct NewProjectOnlineHost: Sendable, Equatable, Identifiable {
    public var instanceId: String
    public var displayName: String

    public var id: String { instanceId }

    public init(instanceId: String, displayName: String) {
        self.instanceId = instanceId
        self.displayName = displayName
    }
}

/// Resolved target capabilities & defaults for `CreateProjectSheetView`.
public struct NewProjectTargetResolution: Sendable, Equatable {
    public var onlineHosts: [NewProjectOnlineHost]
    public var isCloudAvailable: Bool
    public var defaultRuntime: ProjectRuntimeTarget?
    public var defaultHost: NewProjectOnlineHost?

    public var hasAnyAvailableTarget: Bool {
        !onlineHosts.isEmpty || isCloudAvailable
    }

    public var canSwitchLocalHosts: Bool {
        onlineHosts.count > 1
    }

    public init(
        onlineHosts: [NewProjectOnlineHost],
        isCloudAvailable: Bool,
        defaultRuntime: ProjectRuntimeTarget?,
        defaultHost: NewProjectOnlineHost?
    ) {
        self.onlineHosts = onlineHosts
        self.isCloudAvailable = isCloudAvailable
        self.defaultRuntime = defaultRuntime
        self.defaultHost = defaultHost
    }
}

/// Pure resolver enforcing the cross-platform 0 / 1 / N online device rules for New Project.
public enum NewProjectTargetResolver {
    public static func resolve(
        onlineHosts: [NewProjectOnlineHost],
        isCloudAvailable: Bool,
        preferredHostScope: AgentsHostFilterScope
    ) -> NewProjectTargetResolution {
        var seen = Set<String>()
        let dedupedHosts = onlineHosts.filter { host in
            let id = host.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
            let name = host.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !id.isEmpty, !name.isEmpty else { return false }
            return seen.insert(id).inserted
        }

        if dedupedHosts.isEmpty {
            return NewProjectTargetResolution(
                onlineHosts: [],
                isCloudAvailable: isCloudAvailable,
                defaultRuntime: isCloudAvailable ? .cloud : nil,
                defaultHost: nil
            )
        }

        let preferredLocalHost: NewProjectOnlineHost = {
            if case .localHost(let id, let name) = preferredHostScope,
               let match = dedupedHosts.first(where: {
                   $0.instanceId == id || $0.displayName.caseInsensitiveCompare(name) == .orderedSame
               }) {
                return match
            }
            return dedupedHosts[0]
        }()

        let defaultRuntime: ProjectRuntimeTarget = (preferredHostScope == .antigravityCloud && isCloudAvailable)
            ? .cloud
            : .macBookPro

        return NewProjectTargetResolution(
            onlineHosts: dedupedHosts,
            isCloudAvailable: isCloudAvailable,
            defaultRuntime: defaultRuntime,
            defaultHost: preferredLocalHost
        )
    }
}

/// Remote directory entry returned by `LanguageServerService/ReadDir`.
public struct RemoteDirectoryEntry: Codable, Sendable, Equatable, Identifiable {
    public var uri: String
    public var path: String
    public var name: String
    public var isDirectory: Bool

    public var id: String { path }
    public var isHidden: Bool { name.hasPrefix(".") }

    public init(
        uri: String,
        path: String,
        name: String,
        isDirectory: Bool = true
    ) {
        self.uri = uri
        self.path = path
        self.name = name
        self.isDirectory = isDirectory
    }
}

/// Remote filesystem stat result returned by `LanguageServerService/StatUri`.
public struct RemotePathStat: Codable, Sendable, Equatable {
    public var exists: Bool
    public var isDirectory: Bool
    public var normalizedUri: String
    public var path: String

    public init(
        exists: Bool,
        isDirectory: Bool,
        normalizedUri: String,
        path: String
    ) {
        self.exists = exists
        self.isDirectory = isDirectory
        self.normalizedUri = normalizedUri
        self.path = path
    }
}

/// Breadcrumb segment for remote directory navigation.
public struct RemotePathBreadcrumb: Sendable, Equatable, Identifiable {
    public var label: String
    public var path: String

    public var id: String { path }

    public init(label: String, path: String) {
        self.label = label
        self.path = path
    }
}

/// Pure Swift 6 path & `file://` URI normalizer for remote desktop folder browsing.
/// Keeps exact parity with KMP `RemoteFolderPathUtils` and Antigravity Browser's `InteractiveFolderPicker`.
public enum RemoteFolderPathUtils {
    private static let allowedPathChars: CharacterSet = {
        var set = CharacterSet.alphanumerics
        set.insert(charactersIn: "/-_.~:")
        return set
    }()

    public static func pathToFileUri(_ rawPathOrUri: String) -> String {
        let trimmed = rawPathOrUri.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "file:///" }
        if trimmed.lowercased().hasPrefix("file://") {
            return trimmed
        }
        if trimmed.hasPrefix("\\\\") {
            let withoutPrefix = String(trimmed.dropFirst(2))
            let parts = withoutPrefix.split(separator: "\\", maxSplits: 1, omittingEmptySubsequences: false)
            let host = parts.first.map(String.init) ?? ""
            let tail = parts.count > 1 ? "/" + parts[1].replacingOccurrences(of: "\\", with: "/") : "/"
            let encoded = tail.addingPercentEncoding(withAllowedCharacters: allowedPathChars) ?? tail
            return "file://\(host)\(encoded)"
        }
        if isWindowsDrivePath(trimmed) {
            let slashes = trimmed.replacingOccurrences(of: "\\", with: "/")
            let encoded = slashes.addingPercentEncoding(withAllowedCharacters: allowedPathChars) ?? slashes
            return "file:///\(encoded)"
        }
        let normalized = trimmed.replacingOccurrences(of: "\\", with: "/")
        let withLeading = normalized.hasPrefix("/") ? normalized : "/\(normalized)"
        let collapsed = collapseMultipleSlashes(withLeading)
        let encoded = collapsed.addingPercentEncoding(withAllowedCharacters: allowedPathChars) ?? collapsed
        return "file://\(encoded)"
    }

    public static func fileUriToPath(_ rawUriOrPath: String) -> String {
        let trimmed = rawUriOrPath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "/" }
        guard trimmed.lowercased().hasPrefix("file://") else {
            return normalizeDisplayPath(trimmed)
        }
        let withoutScheme = String(trimmed.dropFirst(7))
        let authority: String
        let rawPath: String
        if let firstSlash = withoutScheme.firstIndex(of: "/") {
            authority = String(withoutScheme[..<firstSlash])
            rawPath = String(withoutScheme[firstSlash...])
        } else {
            authority = withoutScheme
            rawPath = "/"
        }
        let decodedPath = (rawPath.removingPercentEncoding ?? rawPath)
        let effectivePath = decodedPath.isEmpty ? "/" : decodedPath
        if !authority.isEmpty && authority.caseInsensitiveCompare("localhost") != .orderedSame {
            return "\\\\\(authority)\(effectivePath.replacingOccurrences(of: "/", with: "\\"))"
        }
        if effectivePath.count >= 3,
           effectivePath.first == "/",
           let second = effectivePath.dropFirst().first,
           second.isASCII && second.isLetter,
           effectivePath.dropFirst(2).first == ":" {
            let drive = String(second).uppercased()
            let rest = String(effectivePath.dropFirst(3)).replacingOccurrences(of: "/", with: "\\")
            return rest.isEmpty ? "\(drive):\\" : "\(drive):\(rest)"
        }
        return normalizeDisplayPath(effectivePath)
    }

    public static func normalizeDisplayPath(_ rawPath: String) -> String {
        let trimmed = rawPath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "/" }
        if trimmed.hasPrefix("\\\\") {
            let clean = trimmed.trimmingCharacters(in: CharacterSet(charactersIn: "\\"))
            return clean.isEmpty ? trimmed : "\\\\\(clean)"
        }
        if isWindowsDrivePath(trimmed) {
            let win = trimmed.replacingOccurrences(of: "/", with: "\\")
            let drive = String(win.prefix(1)).uppercased()
            let rest = String(win.dropFirst(2))
                .trimmingCharacters(in: CharacterSet(charactersIn: "\\"))
            return rest.isEmpty ? "\(drive):\\" : "\(drive):\\\(rest)"
        }
        let collapsed = collapseMultipleSlashes(trimmed.replacingOccurrences(of: "\\", with: "/"))
        if collapsed == "/" { return "/" }
        var stripped = collapsed
        while stripped.count > 1 && stripped.hasSuffix("/") {
            stripped.removeLast()
        }
        if stripped.isEmpty { return "/" }
        return (stripped.hasPrefix("/") || stripped.hasPrefix("~")) ? stripped : "/\(stripped)"
    }

    public static func parentPath(of rawPath: String) -> String? {
        let path = normalizeDisplayPath(rawPath)
        if path == "/" { return nil }
        if isWindowsDrivePath(path) {
            let rootPrefix = "\(String(path.prefix(1)).uppercased()):\\"
            if path.caseInsensitiveCompare(rootPrefix) == .orderedSame { return nil }
            guard let idx = path.lastIndex(of: "\\") else { return rootPrefix }
            let dist = path.distance(from: path.startIndex, to: idx)
            if dist <= 2 { return rootPrefix }
            return String(path[..<idx])
        }
        if path.hasPrefix("\\\\") {
            guard let idx = path.lastIndex(of: "\\") else { return nil }
            let dist = path.distance(from: path.startIndex, to: idx)
            return dist <= 2 ? nil : String(path[..<idx])
        }
        guard let idx = path.lastIndex(of: "/") else { return nil }
        if idx == path.startIndex { return "/" }
        return String(path[..<idx])
    }

    public static func basename(of rawPathOrUri: String) -> String {
        let path = fileUriToPath(rawPathOrUri)
        if path == "/" { return "/" }
        if isWindowsDrivePath(path) && path.count <= 3 { return path }
        let trimmed = path.trimmingCharacters(in: CharacterSet(charactersIn: "/\\"))
        if let idx = trimmed.lastIndex(where: { $0 == "/" || $0 == "\\" }) {
            return String(trimmed[trimmed.index(after: idx)...])
        }
        return trimmed
    }

    public static func validateFolderName(_ rawName: String) -> String? {
        let trimmed = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "Folder name cannot be empty." }
        if trimmed == "." || trimmed == ".." { return "Folder name cannot be '.' or '..'." }
        if trimmed.count > 255 { return "Folder name is too long." }
        if trimmed.unicodeScalars.contains(where: { scalar in
            scalar == "/" || scalar == "\\" || scalar.value < 32 || scalar.value == 127
        }) {
            return "Folder name contains invalid characters."
        }
        return nil
    }

    public static func joinChildPath(parent parentRawPath: String, childName: String) -> String {
        let parent = normalizeDisplayPath(parentRawPath)
        let cleanChild = childName.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleanChild.isEmpty { return parent }
        if isWindowsDrivePath(parent) || parent.hasPrefix("\\\\") {
            return parent.hasSuffix("\\") ? "\(parent)\(cleanChild)" : "\(parent)\\\(cleanChild)"
        }
        return parent == "/" ? "/\(cleanChild)" : "\(parent)/\(cleanChild)"
    }

    public static func breadcrumbs(for rawPath: String) -> [RemotePathBreadcrumb] {
        let path = normalizeDisplayPath(rawPath)
        if isWindowsDrivePath(path) {
            let root = "\(String(path.prefix(1)).uppercased()):\\"
            let rest = path.count > 3 ? String(path.dropFirst(3)) : ""
            let parts = rest.split(separator: "\\").map(String.init).filter { !$0.isEmpty }
            var result = [RemotePathBreadcrumb(label: root, path: root)]
            var acc = root
            for part in parts {
                acc = acc.hasSuffix("\\") ? "\(acc)\(part)" : "\(acc)\\\(part)"
                result.append(RemotePathBreadcrumb(label: part, path: acc))
            }
            return result
        }
        var result = [RemotePathBreadcrumb(label: "/", path: "/")]
        if path == "/" { return result }
        let parts = path.dropFirst().split(separator: "/").map(String.init).filter { !$0.isEmpty }
        var acc = ""
        for part in parts {
            acc += "/\(part)"
            result.append(RemotePathBreadcrumb(label: part, path: acc))
        }
        return result
    }

    private static func isWindowsDrivePath(_ s: String) -> Bool {
        guard s.count >= 2 else { return false }
        let first = s[s.startIndex]
        let second = s[s.index(after: s.startIndex)]
        return first.isASCII && first.isLetter && second == ":"
    }

    private static func collapseMultipleSlashes(_ input: String) -> String {
        var result = ""
        result.reserveCapacity(input.count)
        var prevSlash = false
        for ch in input {
            if ch == "/" {
                if !prevSlash { result.append(ch) }
                prevSlash = true
            } else {
                result.append(ch)
                prevSlash = false
            }
        }
        return result
    }
}

/// Pure Swift 6 detector & URI normalizer for Antigravity Cloud VM (`Jetski Remote Agents`),
/// GitHub Cloud Projects (`cloud://`, `vscode-vfs://`), and Remote-SSH / Tunnel / Devbox workspaces (`vscode-remote://`).
public enum AntigravityCloudDetector {
    public static let cloudURIPrefixes: [String] = [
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
        "codespace://"
    ]

    public static let noProjectDisplayName = "Recents"
    public static let standaloneProjectId = "outside-of-project"

    public static let genericContainerRoots: Set<String> = [
        "/home/antigravity",
        "/workspace",
        "/workspaces",
        "/root"
    ]

    /// Strips internal multi-host / Cloud scope prefixes (`cloud:` or `host:<instanceKey>:`) from a project slug.
    public static func stripProjectScopePrefix(_ rawSlug: String) -> String {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        if lower.hasPrefix("cloud:") {
            return String(trimmed.dropFirst("cloud:".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if lower.hasPrefix("host:") {
            let rest = trimmed.dropFirst("host:".count)
            if let colonIdx = rest.firstIndex(of: ":") {
                return String(rest[rest.index(after: colonIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        return trimmed
    }

    public static func isStandaloneProjectId(_ rawId: String?) -> Bool {
        guard let rawId else { return false }
        var lower = rawId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.hasPrefix("projects/") {
            lower = String(lower.dropFirst("projects/".count))
        }
        return lower == standaloneProjectId
            || lower == "outside of project"
            || lower == "outside_of_project"
            || lower == "out-of-project"
            || lower == "out of project"
            || lower == "out_of_project"
    }

    public static func isNoProjectSlug(_ rawSlug: String) -> Bool {
        let cleaned = stripProjectScopePrefix(rawSlug)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        var lower = cleaned.lowercased()
        if lower.hasPrefix("projects/") {
            lower = String(lower.dropFirst("projects/".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return lower.isEmpty
            || lower == "recents"
            || lower == "recent"
            || lower == "conversations"
            || lower == "no project"
            || lower == "no-project"
            || lower == "no_project"
            || lower == "noproject"
            || lower == standaloneProjectId
            || lower == "outside_of_project"
            || lower == "outside of project"
            || lower == "outsideofproject"
            || lower == "out-of-project"
            || lower == "out_of_project"
            || lower == "out of project"
            || lower == "outofproject"
            || lower == "unassigned"
            || lower == "workspace"
            || lower == "antigravity"
            || lower == "antigravity-cloud"
            || lower == "无项目"
            || lower == "未选项目"
    }

    /// Returns `true` when `rawSlug` represents an explicit standalone / "No Project" selection
    /// (e.g. `"Recents"`, `"No Project"`, `"outside-of-project"`, `"cloud:Recents"`), distinguishing
    /// it from an empty/unset selection (`""`) that should still auto-default to a scoped repository.
    public static func isExplicitNoProjectSelection(_ rawSlug: String) -> Bool {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        return !trimmed.isEmpty && isNoProjectSlug(trimmed)
    }

    public static func nonSentinelCloudProjectId(_ rawProjectId: String?) -> String? {
        guard let trimmed = rawProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty,
              !isNoProjectSlug(trimmed) else {
            return nil
        }
        return trimmed
    }

    public static func displayProjectLabel(
        _ rawSlug: String,
        fallback: String = noProjectDisplayName
    ) -> String {
        let cleaned = stripProjectScopePrefix(rawSlug)
        return isNoProjectSlug(cleaned) ? fallback : cleaned
    }

    public static func isGenericContainerURI(_ rawURI: String) -> Bool {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return true
        }
        let decoded = (trimmed.removingPercentEncoding ?? trimmed)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let lower = decoded.lowercased()
        if lower.hasPrefix("cloud://") {
            let tail = String(decoded.dropFirst("cloud://".count))
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            return isNoProjectSlug(tail)
        }
        if lower == "file:///users/dev/code/workspace" {
            return true
        }
        let fsPath: String?
        if lower.hasPrefix("file://") {
            let tail = String(decoded.dropFirst("file://".count))
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            fsPath = tail.isEmpty ? "/" : "/\(tail)"
        } else if decoded.hasPrefix("/") {
            fsPath = "/\(decoded.trimmingCharacters(in: CharacterSet(charactersIn: "/")))"
        } else {
            fsPath = nil
        }
        if let fsPath {
            let lowerFs = fsPath.lowercased()
            if genericContainerRoots.contains(lowerFs) || genericContainerRoots.contains(fsPath) {
                return true
            }
            for root in genericContainerRoots {
                let prefix = "\(root)/"
                if lowerFs.hasPrefix(prefix) {
                    let child = String(lowerFs.dropFirst(prefix.count))
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    if !child.isEmpty && !child.contains("/") && isNoProjectSlug(child) {
                        return true
                    }
                }
            }
        }
        return false
    }

    public static func isPlaygroundScratchURI(_ rawURI: String) -> Bool {
        let decoded = (rawURI.removingPercentEncoding ?? rawURI)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        return decoded.contains("/.gemini/antigravity/playground/")
            || decoded.hasSuffix("/.gemini/antigravity/playground")
            || decoded.contains("/.gemini/antigravity/scratch/")
            || decoded.hasSuffix("/.gemini/antigravity/scratch")
            || decoded.contains("/.antigravity/playground/")
            || decoded.hasSuffix("/.antigravity/playground")
            || decoded.contains("/.gemini/jetski/playground/")
            || decoded.hasSuffix("/.gemini/jetski/playground")
    }

    public static func isCloudWorkspaceURI(
        _ rawURI: String,
        cascadeId: String = "",
        sourceHint: String = ""
    ) -> Bool {
        let cid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if cid.hasPrefix("v1/") || cid.contains("jetski_remote_agents") || cid.contains("remote_agent") {
            return true
        }
        let src = sourceHint.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if src.contains("cloud") || src.contains("remote") || src.contains("jetski") || src.contains("github") {
            return true
        }
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        let decoded = (trimmed.removingPercentEncoding ?? trimmed)
        let lower = decoded.lowercased()
        if cloudURIPrefixes.contains(where: { lower.hasPrefix($0) }) {
            return true
        }
        if decoded == "file:///home/antigravity" || decoded.hasPrefix("file:///home/antigravity/") {
            return true
        }
        return false
    }

    public static func normalizeWorkspaceURI(_ rawURI: String, isCloud: Bool) -> String {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        if isGenericContainerURI(trimmed) {
            return ""
        }
        let decoded = (trimmed.removingPercentEncoding ?? trimmed)
        let lower = decoded.lowercased()

        if lower.hasPrefix("https://github.com/") || lower.hasPrefix("http://github.com/") {
            let prefixLen = lower.hasPrefix("https://") ? "https://github.com/".count : "http://github.com/".count
            var tail = String(decoded.dropFirst(prefixLen)).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            if tail.hasSuffix(".git") {
                tail = String(tail.dropLast(4))
            }
            let parts = tail.split(separator: "/").map(String.init)
            if parts.count >= 2 {
                return "cloud://\(parts[0])/\(parts[1])"
            }
            return (tail.isEmpty || isNoProjectSlug(tail)) ? "" : "cloud://\(tail)"
        }

        if lower.hasPrefix("vscode-vfs://") {
            if let url = URL(string: decoded) {
                let parts = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
                if parts.count >= 2 {
                    return "cloud://\(parts[0])/\(parts[1])"
                }
            }
            return trimmed
        }

        if decoded == "file:///home/antigravity" || decoded.hasPrefix("file:///home/antigravity/") {
            let suffix = String(decoded.dropFirst("file:///home/antigravity".count))
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let parts = suffix.split(separator: "/").map(String.init)
            if parts.count >= 2 {
                if isNoProjectSlug(parts[0]) { return "" }
                return "cloud://\(parts[0])/\(parts[1])"
            }
            if let first = parts.first, !first.isEmpty, !isNoProjectSlug(first) {
                return "cloud://\(first)"
            }
            return ""
        }

        if isCloud && decoded.hasPrefix("file://") {
            let fsPath = String(decoded.dropFirst("file://".count)).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let parts = fsPath.split(separator: "/").map(String.init)
            if let slug = parts.last, !slug.isEmpty, !isNoProjectSlug(slug) {
                return "cloud://\(slug)"
            }
            return ""
        }

        return trimmed
    }

    public static func extractCloudLocationLabel(_ workspaceUri: String) -> String? {
        let decoded = (workspaceUri.removingPercentEncoding ?? workspaceUri)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = decoded.lowercased()
        if lower.hasPrefix("cloud://") {
            let tail = String(decoded.dropFirst("cloud://".count))
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            guard !tail.isEmpty, !isNoProjectSlug(tail) else { return nil }
            return tail
        }
        if lower.hasPrefix("https://github.com/") || lower.hasPrefix("http://github.com/") {
            let norm = normalizeWorkspaceURI(decoded, isCloud: true)
            return extractCloudLocationLabel(norm)
        }
        if lower.hasPrefix("vscode-remote://") {
            let afterScheme = String(decoded.dropFirst("vscode-remote://".count))
            if let authority = afterScheme.split(separator: "/").first, !authority.isEmpty {
                return String(authority)
            }
        }
        return nil
    }

    public static func bareCascadeIdentifier(_ cascadeId: String) -> String {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let slashIdx = trimmed.lastIndex(of: "/"),
              slashIdx < trimmed.index(before: trimmed.endIndex) else {
            return trimmed
        }
        let suffix = String(trimmed[trimmed.index(after: slashIdx)...])
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return suffix.count >= 8 ? suffix : trimmed
    }

    public static func matchesCascadeIdentifier(_ lhs: String, _ rhs: String) -> Bool {
        let a = lhs.trimmingCharacters(in: .whitespacesAndNewlines)
        let b = rhs.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !a.isEmpty, !b.isEmpty else { return false }
        if a == b { return true }
        let aHasSlash = a.contains("/")
        let bHasSlash = b.contains("/")
        if aHasSlash == bHasSlash { return false }
        return bareCascadeIdentifier(a) == bareCascadeIdentifier(b)
    }

    public static func preferCanonicalCascadeId(existingId: String, incomingId: String) -> String {
        let a = existingId.trimmingCharacters(in: .whitespacesAndNewlines)
        let b = incomingId.trimmingCharacters(in: .whitespacesAndNewlines)
        if b.contains("/") && !a.contains("/") { return b }
        if a.contains("/") && !b.contains("/") { return a }
        return b.isEmpty ? a : b
    }

    /// Returns `true` when `raw` is a standard 36-character hyphenated UUID (`8-4-4-4-12` hex).
    public static func isStandardHyphenatedUuid(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let bytes = Array(trimmed.utf8)
        guard bytes.count == 36 else { return false }
        for idx in 0..<36 {
            let b = bytes[idx]
            if idx == 8 || idx == 13 || idx == 18 || idx == 23 {
                if b != 0x2D { return false }
            } else {
                let isDigit = (b >= 0x30 && b <= 0x39)
                let isLower = (b >= 0x61 && b <= 0x66)
                let isUpper = (b >= 0x41 && b <= 0x46)
                if !isDigit && !isLower && !isUpper { return false }
            }
        }
        return true
    }

    /// Returns `true` when `rawUri` is a synthetic `cloud://<uuid>` URI (optionally matching `matchingId`).
    public static func isSyntheticUuidCloudUri(_ rawUri: String, matchingId: String? = nil) -> Bool {
        let trimmed = rawUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.lowercased().hasPrefix("cloud://") else { return false }
        let tail = String(trimmed.dropFirst("cloud://".count))
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard isStandardHyphenatedUuid(tail) else { return false }
        if let expected = matchingId?.trimmingCharacters(in: .whitespacesAndNewlines), !expected.isEmpty {
            return tail.caseInsensitiveCompare(expected) == .orderedSame
        }
        return true
    }
}

/// Represents a local or cloud project workspace group (`UE01`, `UE04`, `UE05`).
public struct ProjectWorkspace: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var name: String
    public var pathDisplay: String
    public var workspaceUri: String
    public var runtime: ProjectRuntimeTarget
    public var hostName: String
    public var activeBranch: String
    public var worktrees: [String]
    public var isExpandedInHome: Bool
    public var rulesAndSkillsCount: Int
    public var cloudProjectId: String?
    public var localProjectId: String?
    public var originInstanceUuid: String?

    public init(
        id: String,
        name: String,
        pathDisplay: String,
        workspaceUri: String,
        runtime: ProjectRuntimeTarget = .macBookPro,
        hostName: String = "Desktop",
        activeBranch: String = "main",
        worktrees: [String] = ["main"],
        isExpandedInHome: Bool = true,
        rulesAndSkillsCount: Int = 4,
        cloudProjectId: String? = nil,
        localProjectId: String? = nil,
        originInstanceUuid: String? = nil
    ) {
        self.id = id
        self.name = name
        self.pathDisplay = pathDisplay
        self.workspaceUri = workspaceUri
        self.runtime = runtime
        self.hostName = hostName
        self.activeBranch = activeBranch
        self.worktrees = worktrees
        self.isExpandedInHome = isExpandedInHome
        self.rulesAndSkillsCount = rulesAndSkillsCount
        self.cloudProjectId = cloudProjectId
        self.localProjectId = localProjectId
        self.originInstanceUuid = originInstanceUuid
    }

    public var isNoProject: Bool {
        AntigravityCloudDetector.isNoProjectSlug(name)
            || AntigravityCloudDetector.isNoProjectSlug(id)
            || (cloudProjectId.map { !$0.isEmpty && AntigravityCloudDetector.isNoProjectSlug($0) } ?? false)
    }

    public var homeSubtitle: String {
        homeSubtitle(isHostOnline: true)
    }

    public func homeSubtitle(isHostOnline: Bool) -> String {
        if isNoProject {
            switch runtime {
            case .macBookPro:
                let statePrefix = isHostOnline ? "Local" : "Offline"
                return "\(statePrefix) · \(hostName)"
            case .cloud:
                return "Antigravity Cloud"
            }
        }
        let branchSuffix = activeBranch.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? ""
            : " · \(activeBranch)"
        switch runtime {
        case .macBookPro:
            let statePrefix = isHostOnline ? "Local" : "Offline"
            return "\(statePrefix) · \(hostName)\(branchSuffix)"
        case .cloud:
            if let cloudLabel = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri),
               cloudLabel.caseInsensitiveCompare(name) != .orderedSame {
                return "Cloud · \(cloudLabel)\(branchSuffix)"
            }
            return "Cloud\(branchSuffix)"
        }
    }

    public var runtimeBadgeText: String {
        switch runtime {
        case .macBookPro:
            return "Local · \(hostName)"
        case .cloud:
            return "Cloud VM"
        }
    }
}

// MARK: - Remote Host & Workspace Info

/// Connection transport channel for Antigravity Remote Control.
public enum RemoteConnectionChannel: String, ResilientStringEnum, CaseIterable {
    /// Connects via `https://antigravity.google.com/r/<instance-id>` QR link & Google OAuth session.
    case cloudRelay
    /// Connects directly to local/Tailscale `language_server` HTTPS port with `x-codeium-csrf-token`.
    case directHost

    public static var unknownFallback: RemoteConnectionChannel { .directHost }

    public var displayName: String {
        switch self {
        case .cloudRelay: return "Google Cloud Relay"
        case .directHost: return "Direct LAN / Tailscale"
        }
    }
}

/// Represents a paired Antigravity Desktop or Cloud VM host instance.
public struct RemoteHostInstance: Codable, Sendable, Equatable, Identifiable {
    public var id: String { instanceId }
    public var instanceId: String
    public var hostname: String
    public var version: String
    public var channel: RemoteConnectionChannel
    public var endpointURL: URL
    public var isOnline: Bool
    public var latencyMs: Int
    public var certificateFingerprintSHA256: String

    public init(
        instanceId: String,
        hostname: String,
        version: String = "v2.32.0",
        channel: RemoteConnectionChannel = .cloudRelay,
        endpointURL: URL,
        isOnline: Bool = true,
        latencyMs: Int = 18,
        certificateFingerprintSHA256: String = "SHA256:9F:86:D0:81:88:4C:7D:65:9A:2F:EA:A0:C5:5A:D0:15"
    ) {
        self.instanceId = instanceId
        self.hostname = hostname
        self.version = version
        self.channel = channel
        self.endpointURL = endpointURL
        self.isOnline = isOnline
        self.latencyMs = latencyMs
        self.certificateFingerprintSHA256 = certificateFingerprintSHA256
    }

    /// Structured result from parsing an official Antigravity Remote Control QR URL or device identifier.
    public struct ParsedRemoteControlTarget: Sendable, Equatable {
        public var instanceId: String
        public var conversationId: String?
        public var authUser: String?
        public var relayOrigin: String
        public var originalURLString: String?
        public var requiresRedirectResolution: Bool

        public init(
            instanceId: String,
            conversationId: String? = nil,
            authUser: String? = nil,
            relayOrigin: String = "https://antigravity.google.com",
            originalURLString: String? = nil,
            requiresRedirectResolution: Bool = false
        ) {
            self.instanceId = instanceId
            self.conversationId = conversationId
            self.authUser = authUser
            self.relayOrigin = relayOrigin
            self.originalURLString = originalURLString
            self.requiresRedirectResolution = requiresRedirectResolution
        }

        public var canonicalRelayURLString: String {
            let trimmedOrigin = relayOrigin.hasSuffix("/") ? String(relayOrigin.dropLast()) : relayOrigin
            if instanceId.isEmpty {
                return trimmedOrigin
            }
            return "\(trimmedOrigin)/r/\(instanceId)"
        }
    }

    /// Normalizes a raw Antigravity Desktop / host version string (e.g. `"v2.38.0-2"`,
    /// `"2.38.0"`, `"V2.38.0-dev"`) into a clean version number without leading `"v"`/`"V"`
    /// prefix (`"2.38.0-2"`, `"2.38.0-dev"`), returning `nil` for blank or sentinel values.
    public static func normalizeHostVersionNumber(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let lower = trimmed.lowercased()
        if lower == "unknown" || lower == "n/a" || lower == "none" || lower == "-" {
            return nil
        }
        let stripped = String(trimmed.drop(while: { $0 == "v" || $0 == "V" }))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return stripped.isEmpty ? nil : stripped
    }

    /// Formats a host's Antigravity Desktop version for concise UI badges
    /// (e.g. `"Ver 2.38.0-2"` in English, `"版本 2.38.0-2"` in Simplified Chinese).
    public static func formatHostVersionBadge(_ raw: String?, language: AppLanguage) -> String? {
        guard let clean = normalizeHostVersionNumber(raw) else { return nil }
        return language.t("Ver \(clean)", "版本 \(clean)")
    }

    /// Formats an explicit spoken accessibility description for a host's desktop version.
    public static func formatHostVersionAccessibilityLabel(_ raw: String?, language: AppLanguage) -> String? {
        guard let clean = normalizeHostVersionNumber(raw) else { return nil }
        return language.t(
            "Antigravity Desktop version \(clean)",
            "Antigravity 桌面端版本 \(clean)"
        )
    }

    /// Returns `true` when `rawHost` belongs to an official Antigravity Cloud Relay surface.
    public static func isAntigravityRelayHost(_ rawHost: String) -> Bool {
        let host = rawHost.lowercased()
        if host == "accounts.google.com" || host == "www.google.com" || host == "google.com" {
            return false
        }
        if host == "antigravity.google.com" || host == "antigravity.google"
            || host.hasSuffix(".antigravity.google.com") || host.hasSuffix(".antigravity.google") {
            return true
        }
        if (host.hasPrefix("antigravity.") || host.contains(".antigravity.") || host.contains("jetski"))
            && (host.hasSuffix(".google.com") || host.hasSuffix(".google") || host.hasSuffix(".corp.google.com")) {
            return true
        }
        if host == "antigravity.dev" || host.hasSuffix(".antigravity.dev")
            || host == "antigravity.app" || host.hasSuffix(".antigravity.app") {
            return true
        }
        return false
    }

    /// Returns `true` when `rawHost` is an official Google shortlink redirector (`g.co`, `c.gle`, `goo.gl`, `*.page.link`).
    public static func isGoogleShortlinkHost(_ rawHost: String) -> Bool {
        let host = rawHost.lowercased()
        return host == "g.co"
            || host == "c.gle"
            || host == "goo.gl"
            || host.hasSuffix(".goo.gl")
            || host.hasSuffix(".page.link")
    }

    /// Returns `true` for loopback hosts used by local mock Cloud Relay verification servers.
    public static func isLoopbackHost(_ rawHost: String) -> Bool {
        let host = rawHost.lowercased()
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }

    /// Returns `true` for Direct LAN / Companion Bridge pairing URIs (`pocketion://pair?url=...` or legacy `pocketagy://` / `antigravity://` pair URIs).
    public static func isDirectLANPairingURI(_ rawInput: String) -> Bool {
        let trimmed = rawInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let comps = URLComponents(string: trimmed),
              let scheme = comps.scheme?.lowercased(),
              (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity" || scheme == "agy" || scheme == "google-antigravity"),
              let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value,
              !targetURL.isEmpty else {
            return false
        }
        if comps.host?.lowercased() == "pair" {
            return true
        }
        if let csrf = comps.queryItems?.first(where: { $0.name == "csrf" })?.value, !csrf.isEmpty {
            return true
        }
        return false
    }

    /// Canonicalizes Google's vanity relay domain (`antigravity.google`) to the Boq API origin (`antigravity.google.com`)
    /// so `SAPISIDHASH` origin signing and `/$rpc` requests match Google's `.google.com` session cookies.
    public static func canonicalRelayHost(_ rawHost: String) -> String {
        let host = rawHost.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if host == "antigravity.google" || host == "www.antigravity.google" {
            return "antigravity.google.com"
        }
        if host.hasSuffix(".antigravity.google") {
            return String(host.dropLast(".antigravity.google".count)) + ".antigravity.google.com"
        }
        return host
    }

    private static func canonicalizeRelayURLString(_ rawURL: String) -> String {
        let trimmed = rawURL.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              var components = URLComponents(string: trimmed),
              let rawHost = components.host else {
            return trimmed
        }
        let canonical = canonicalRelayHost(rawHost)
        guard canonical.caseInsensitiveCompare(rawHost) != .orderedSame else {
            return trimmed
        }
        components.host = canonical
        return components.string ?? trimmed
    }

    /// Selects the best Cloud Relay target URL after `WKWebView` sign-in completes, preserving
    /// resolved shortlink destinations while never dropping an explicit scanned `instanceId`.
    public static func resolveEffectiveRelayTarget(
        scannedInput: String,
        webViewFinalURL: String?
    ) -> String {
        let trimmedScanned = scannedInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedFinal = webViewFinalURL?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        let scannedTarget = parseRemoteControlTarget(trimmedScanned)
        let finalTarget = trimmedFinal.isEmpty ? nil : parseRemoteControlTarget(trimmedFinal)

        if let finalTarget, !finalTarget.instanceId.isEmpty {
            if scannedTarget == nil || scannedTarget?.instanceId.isEmpty == true || scannedTarget?.requiresRedirectResolution == true {
                return canonicalizeRelayURLString(trimmedFinal)
            }
        }
        if !trimmedScanned.isEmpty {
            if let scannedTarget, !scannedTarget.requiresRedirectResolution {
                let scannedLower = trimmedScanned.lowercased()
                let usesShortGoogleTld = scannedLower.contains("://antigravity.google/")
                    || scannedLower.hasSuffix("://antigravity.google")
                    || scannedLower.hasPrefix("antigravity.google/")
                    || scannedLower == "antigravity.google"
                if usesShortGoogleTld,
                   let finalTarget,
                   finalTarget.relayOrigin.caseInsensitiveCompare("https://antigravity.google.com") == .orderedSame,
                   (finalTarget.instanceId == scannedTarget.instanceId || !finalTarget.instanceId.isEmpty) {
                    return canonicalizeRelayURLString(trimmedFinal)
                }
                return canonicalizeRelayURLString(trimmedScanned)
            }
            if !trimmedFinal.isEmpty {
                return canonicalizeRelayURLString(trimmedFinal)
            }
            return canonicalizeRelayURLString(trimmedScanned)
        }
        if !trimmedFinal.isEmpty {
            return canonicalizeRelayURLString(trimmedFinal)
        }
        return "https://antigravity.google.com"
    }

    /// Returns `true` when `raw` is empty or looks like an opaque instance UUID (standard hyphenated
    /// UUID or `<uuid>-v2`) that should not flash as a host display name before `ListInstances` resolves.
    public static func isRawUuidPlaceholder(_ raw: String?) -> Bool {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if trimmed.isEmpty { return true }
        if AntigravityCloudDetector.isStandardHyphenatedUuid(trimmed) { return true }
        if trimmed.lowercased().hasSuffix("-v2") {
            let stripped = String(trimmed.dropLast(3))
            if AntigravityCloudDetector.isStandardHyphenatedUuid(stripped) {
                return true
            }
        }
        return false
    }

    /// Maps empty, wildcard, or raw-UUID host identifiers to a clean human-friendly placeholder name
    /// while `ListInstances` resolves the authoritative machine name (~1 RTT).
    public static func friendlyPlaceholderHostName(
        from raw: String?,
        channel: RemoteConnectionChannel
    ) -> String {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if trimmed.isEmpty
            || trimmed.caseInsensitiveCompare("auto") == .orderedSame
            || trimmed.caseInsensitiveCompare("unpaired") == .orderedSame
            || isRawUuidPlaceholder(trimmed) {
            return channel == .cloudRelay ? "Antigravity Desktop" : "Desktop"
        }
        return trimmed
    }

    /// Parses an official Antigravity Remote Control QR URL (`https://antigravity.google.com/r/<id>?p=c%2F<conv>`),
    /// `/u/<authuser>/r/<id>`, Google `AccountChooser`/`ServiceLogin` wrappers, Google shortlinks (`g.co`, `c.gle`),
    /// scheme-less Antigravity links, custom `pocketion://` / `pocketagy://` / `antigravity://` / `agy://` URIs, JSON payloads, or bare device slugs.
    public static func parseRemoteControlTarget(_ rawInput: String) -> ParsedRemoteControlTarget? {
        parseRemoteControlTargetInternal(rawInput, depth: 0)
    }

    private static func parseRemoteControlTargetInternal(
        _ rawInput: String,
        depth: Int
    ) -> ParsedRemoteControlTarget? {
        guard depth <= 4 else { return nil }
        let trimmed = rawInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        if isDirectLANPairingURI(trimmed) {
            return nil
        }

        // 1. JSON payload support (`{"url": ...}` or `{"instanceId": ...}`)
        if trimmed.hasPrefix("{") && trimmed.hasSuffix("}"),
           let jsonData = trimmed.data(using: .utf8),
           let dict = (try? JSONSerialization.jsonObject(with: jsonData)) as? [String: Any] {
            let urlKeys = ["url", "relayUrl", "relay_url", "remoteUrl", "remote_url", "link", "href", "endpoint"]
            for key in urlKeys {
                if let urlStr = dict[key] as? String,
                   let nested = parseRemoteControlTargetInternal(urlStr, depth: depth + 1) {
                    return nested
                }
            }
            let idKeys = ["instanceId", "instance_id", "instance", "uuid", "deviceId", "device_id", "hostId", "host_id", "slug"]
            for key in idKeys {
                if let rawId = dict[key] as? String {
                    let cleanId = rawId.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !cleanId.isEmpty {
                        let conv = (dict["conversationId"] ?? dict["conversation_id"] ?? dict["cascadeId"] ?? dict["cascade_id"]) as? String
                        let auth = (dict["authUser"] ?? dict["authuser"] ?? dict["auth_user"]) as? String
                        return ParsedRemoteControlTarget(
                            instanceId: cleanId,
                            conversationId: conv,
                            authUser: auth
                        )
                    }
                }
            }
            return nil
        }

        // 2. Multi-word pasted CLI / prose text containing an embedded URL
        if trimmed.contains(where: \.isWhitespace) {
            let trimPunctuation = CharacterSet(charactersIn: "\"'<>()[]{},;")
            for rawToken in trimmed.components(separatedBy: .whitespacesAndNewlines) where !rawToken.isEmpty {
                var token = rawToken.trimmingCharacters(in: trimPunctuation)
                while token.hasSuffix(".") {
                    token.removeLast()
                }
                let lowerToken = token.lowercased()
                if lowerToken.contains("://")
                    || lowerToken.contains("antigravity.")
                    || lowerToken.contains(".google")
                    || lowerToken.hasPrefix("g.co/")
                    || lowerToken.hasPrefix("c.gle/") {
                    if let extracted = parseRemoteControlTargetInternal(token, depth: depth + 1) {
                        return extracted
                    }
                }
            }
            return nil
        }

        // 3. Inputs without an explicit `://` scheme (scheme-less URLs vs bare device slugs/UUIDs)
        if !trimmed.contains("://") {
            let lower = trimmed.lowercased()
            let looksLikeSchemelessURL =
                trimmed.contains("/")
                || trimmed.contains("?")
                || lower.hasPrefix("antigravity.")
                || lower.contains(".google.com")
                || lower.hasSuffix(".google")
                || lower.hasPrefix("g.co")
                || lower.hasPrefix("c.gle")
                || lower.hasPrefix("goo.gl")
                || lower.contains(".page.link")

            if looksLikeSchemelessURL {
                return parseRemoteControlTargetInternal("https://\(trimmed)", depth: depth + 1)
            }

            // Bare instance UUID or device slug (e.g. `mac09x8y7z-golden-star` or `a1b2c3d4-0001-4000-8000-000000000001-v2`)
            let isBareSlug =
                trimmed.count >= 3
                && trimmed.count <= 128
                && !trimmed.contains(":")
                && !trimmed.contains(".")
                && !trimmed.contains("@")
                && !trimmed.contains("=")
                && !trimmed.contains("&")
                && trimmed.unicodeScalars.allSatisfy { scalar in
                    CharacterSet.alphanumerics.contains(scalar) || scalar == "-" || scalar == "_"
                }
            if isBareSlug {
                return ParsedRemoteControlTarget(instanceId: trimmed)
            }
            return nil
        }

        guard let comps = URLComponents(string: trimmed),
              let scheme = comps.scheme?.lowercased() else {
            return nil
        }

        // 4. Custom PocketIon / Antigravity deep-link schemes (`pocketion://`, `pocketagy://`, `antigravity://`, `agy://`, `google-antigravity://`)
        if scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity" || scheme == "agy" || scheme == "google-antigravity" {
            let hostLower = comps.host?.lowercased() ?? ""
            if (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity") && (hostLower == "verify" || hostLower == "share") {
                return nil
            }
            if let nested = unwrapRedirectQueryParameter(from: comps, depth: depth) {
                return nested
            }
            let parts = comps.path.split(separator: "/").map(String.init)
            var extracted = extractMetadata(parts: parts, queryItems: comps.queryItems, fragment: comps.fragment)
            if extracted.instanceId.isEmpty {
                if hostLower == "r", let firstPart = parts.first {
                    extracted.instanceId = firstPart
                } else if ["remote", "remote-control", "connect", "instance", "host", "open", ""].contains(hostLower),
                          let firstPart = parts.first,
                          !["c", "u"].contains(firstPart.lowercased()) {
                    extracted.instanceId = firstPart
                } else if !hostLower.isEmpty,
                          !["remote", "remote-control", "connect", "instance", "host", "open", "c", "u"].contains(hostLower),
                          parts.isEmpty {
                    extracted.instanceId = comps.host ?? ""
                }
            }
            return ParsedRemoteControlTarget(
                instanceId: extracted.instanceId,
                conversationId: extracted.conversationId,
                authUser: extracted.authUser,
                relayOrigin: "https://antigravity.google.com",
                originalURLString: trimmed
            )
        }

        // 5. Standard `https://` / `http://` URLs
        guard (scheme == "https" || scheme == "http"),
              let rawHost = comps.host,
              !rawHost.isEmpty else {
            return nil
        }
        let host = rawHost.lowercased()
        let parts = comps.path.split(separator: "/").map(String.init)

        // 5a. Unwrap Google AccountChooser / ServiceLogin / Redirector URLs (`?continue=...`, `?q=...`, `?link=...`)
        if var nested = unwrapRedirectQueryParameter(from: comps, depth: depth) {
            if nested.authUser == nil {
                let outerMeta = extractMetadata(parts: parts, queryItems: comps.queryItems, fragment: comps.fragment)
                nested.authUser = outerMeta.authUser
            }
            nested.originalURLString = trimmed
            return nested
        }

        // 5b. Official Google shortlinks (`g.co/...`, `c.gle/...`, `goo.gl/...`, `*.page.link/...`)
        //     or `accounts.google.com` flows explicitly referencing Antigravity
        if isGoogleShortlinkHost(host) {
            guard !parts.isEmpty else { return nil }
            return ParsedRemoteControlTarget(
                instanceId: "",
                conversationId: nil,
                authUser: nil,
                relayOrigin: "https://antigravity.google.com",
                originalURLString: trimmed,
                requiresRedirectResolution: true
            )
        }
        if host == "accounts.google.com" && (trimmed.lowercased().contains("antigravity") || trimmed.lowercased().contains("jetski")) {
            return ParsedRemoteControlTarget(
                instanceId: "",
                conversationId: nil,
                authUser: nil,
                relayOrigin: "https://antigravity.google.com",
                originalURLString: trimmed,
                requiresRedirectResolution: true
            )
        }

        // 5c. Antigravity Relay hosts vs local mock loopback servers
        let isAntigravity = isAntigravityRelayHost(host)
        let isLoopback = isLoopbackHost(host)
        if isLoopback {
            let lowerParts = parts.map { $0.lowercased() }
            let hasRemoteControlPath =
                lowerParts.contains("r")
                || lowerParts.contains("remote")
                || lowerParts.contains("remote-control")
            guard hasRemoteControlPath else {
                return nil
            }
        } else if !isAntigravity {
            return nil
        }

        let extracted = extractMetadata(parts: parts, queryItems: comps.queryItems, fragment: comps.fragment)
        let canonicalHost = canonicalRelayHost(host)
        let origin: String
        if let port = comps.port {
            origin = "\(scheme)://\(canonicalHost):\(port)"
        } else {
            origin = "\(scheme)://\(canonicalHost)"
        }

        return ParsedRemoteControlTarget(
            instanceId: extracted.instanceId,
            conversationId: extracted.conversationId,
            authUser: extracted.authUser,
            relayOrigin: origin,
            originalURLString: trimmed,
            requiresRedirectResolution: false
        )
    }

    private static func unwrapRedirectQueryParameter(
        from comps: URLComponents,
        depth: Int
    ) -> ParsedRemoteControlTarget? {
        let redirectKeys: Set<String> = [
            "continue", "url", "q", "redirect_uri", "redirect",
            "target", "link", "deep_link_id", "dest", "destination",
            "next", "followup"
        ]
        var candidateItems: [URLQueryItem] = comps.queryItems ?? []
        if let fragment = comps.fragment, fragment.contains("="),
           let fragComps = URLComponents(string: "https://placeholder.invalid?\(fragment)"),
           let fragItems = fragComps.queryItems {
            candidateItems.append(contentsOf: fragItems)
        }
        for item in candidateItems where redirectKeys.contains(item.name.lowercased()) {
            guard let rawValue = item.value?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !rawValue.isEmpty else {
                continue
            }
            if let direct = parseRemoteControlTargetInternal(rawValue, depth: depth + 1) {
                return direct
            }
            if let onceDecoded = rawValue.removingPercentEncoding,
               onceDecoded != rawValue,
               let decoded = parseRemoteControlTargetInternal(onceDecoded, depth: depth + 1) {
                return decoded
            }
        }
        return nil
    }

    private static func extractMetadata(
        parts: [String],
        queryItems: [URLQueryItem]?,
        fragment: String?
    ) -> (instanceId: String, conversationId: String?, authUser: String?) {
        let markerPrefixes: Set<String> = [
            "r", "remote", "remote-control", "instances", "instance", "host", "hosts", "d"
        ]
        let reservedSegments: Set<String> = [
            "c", "u", "login", "signin", "settings", "auth"
        ]

        var instanceId = ""
        if let markerIdx = parts.firstIndex(where: { markerPrefixes.contains($0.lowercased()) }),
           parts.count > markerIdx + 1 {
            let candidate = parts[markerIdx + 1]
            if !reservedSegments.contains(candidate.lowercased()) {
                instanceId = candidate
            }
        }

        var authUser: String? = nil
        if let qAuth = queryItems?.first(where: { $0.name.lowercased() == "authuser" })?.value,
           !qAuth.isEmpty,
           qAuth.allSatisfy(\.isNumber) {
            authUser = qAuth
        } else if let uIndex = parts.firstIndex(where: { $0.lowercased() == "u" }),
                  parts.count > uIndex + 1,
                  !parts[uIndex + 1].isEmpty,
                  parts[uIndex + 1].allSatisfy(\.isNumber) {
            authUser = parts[uIndex + 1]
        }

        var conversationId: String? = nil
        if let queryItems {
            if let rawP = queryItems.first(where: { $0.name.lowercased() == "p" })?.value {
                let decodedP = rawP.removingPercentEncoding ?? rawP
                let normalizedP = decodedP.hasPrefix("/") ? String(decodedP.dropFirst()) : decodedP
                if normalizedP.hasPrefix("c/") {
                    let cid = String(normalizedP.dropFirst(2))
                    if !cid.isEmpty {
                        conversationId = cid
                    }
                }
            }
            if conversationId == nil {
                let convKeys: Set<String> = [
                    "c", "cascade", "cascade_id", "cascadeid",
                    "conversation", "conversation_id", "conversationid"
                ]
                if let rawConv = queryItems.first(where: { convKeys.contains($0.name.lowercased()) })?.value {
                    let decoded = (rawConv.removingPercentEncoding ?? rawConv).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !decoded.isEmpty {
                        conversationId = decoded
                    }
                }
            }
            if instanceId.isEmpty {
                let idKeys: Set<String> = [
                    "instance", "instance_id", "instanceid",
                    "host", "host_id", "hostid",
                    "device", "device_id", "deviceid",
                    "uuid", "r", "id", "slug"
                ]
                if let rawInst = queryItems.first(where: { idKeys.contains($0.name.lowercased()) })?.value {
                    let decoded = (rawInst.removingPercentEncoding ?? rawInst).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !decoded.isEmpty {
                        instanceId = decoded
                    }
                }
            }
        }

        if conversationId == nil,
           let cIdx = parts.firstIndex(where: { $0.lowercased() == "c" }),
           parts.count > cIdx + 1 {
            let joined = parts[(cIdx + 1)...].joined(separator: "/")
            if !joined.isEmpty {
                conversationId = joined
            }
        }

        // SPA hash-route fallback (`#/r/<id>?p=c%2F<conv>` or `#instance=<id>`)
        if let fragment, !fragment.isEmpty,
           (instanceId.isEmpty || conversationId == nil || authUser == nil) {
            let fragPartsAndQuery = fragment.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false).map(String.init)
            let fragPathRaw = fragPartsAndQuery[0]
            let fragQueryRaw: String? = {
                if fragPartsAndQuery.count > 1 { return fragPartsAndQuery[1] }
                if !fragPathRaw.contains("/") && fragPathRaw.contains("=") { return fragPathRaw }
                return nil
            }()
            let fragParts = fragPathRaw.contains("=") && !fragPathRaw.contains("/")
                ? []
                : fragPathRaw.split(separator: "/").map(String.init)
            let fragQueryItems = fragQueryRaw.flatMap {
                URLComponents(string: "https://placeholder.invalid?\($0)")?.queryItems
            }
            if !fragParts.isEmpty || fragQueryItems != nil {
                let fragMeta = extractMetadata(parts: fragParts, queryItems: fragQueryItems, fragment: nil)
                if instanceId.isEmpty { instanceId = fragMeta.instanceId }
                if conversationId == nil { conversationId = fragMeta.conversationId }
                if authUser == nil { authUser = fragMeta.authUser }
            }
        }

        return (instanceId, conversationId, authUser)
    }

    /// Parses an official Antigravity Remote Control QR URL (`https://antigravity.google.com/r/<id>?p=c%2F<conv>`).
    public static func parseRemoteControlQR(urlString: String) -> (instanceId: String, conversationId: String?)? {
        guard let target = parseRemoteControlTarget(urlString),
              !target.instanceId.isEmpty,
              urlString.contains("://") else {
            return nil
        }
        return (target.instanceId, target.conversationId)
    }
}

public struct WorkspaceInfo: Codable, Sendable, Equatable, Identifiable {
    public var id: String { workspaceUri }
    public var workspaceUri: String
    public var displayName: String
    public var activeBranch: String
    public var worktrees: [String]
    public var activeCascadeCount: Int
    public var indexedFiles: [String]
    public var isCloud: Bool
    public var localProjectId: String?
    public var originInstanceUuid: String?
    public var originHostName: String?

    public init(
        workspaceUri: String,
        displayName: String,
        activeBranch: String = "main",
        worktrees: [String] = ["main"],
        activeCascadeCount: Int = 0,
        indexedFiles: [String] = [],
        isCloud: Bool? = nil,
        localProjectId: String? = nil,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        self.workspaceUri = workspaceUri
        self.displayName = displayName
        self.activeBranch = activeBranch
        self.worktrees = worktrees
        self.activeCascadeCount = activeCascadeCount
        self.indexedFiles = indexedFiles
        self.isCloud = isCloud ?? AntigravityCloudDetector.isCloudWorkspaceURI(workspaceUri)
        self.localProjectId = localProjectId
        self.originInstanceUuid = originInstanceUuid
        self.originHostName = originHostName
    }

    private enum CodingKeys: String, CodingKey {
        case workspaceUri
        case displayName
        case activeBranch
        case worktrees
        case activeCascadeCount
        case indexedFiles
        case isCloud
        case localProjectId
        case originInstanceUuid
        case originHostName
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let uri = try container.decode(String.self, forKey: .workspaceUri)
        self.workspaceUri = uri
        self.displayName = try container.decode(String.self, forKey: .displayName)
        self.activeBranch = try container.decodeIfPresent(String.self, forKey: .activeBranch) ?? "main"
        self.worktrees = try container.decodeIfPresent([String].self, forKey: .worktrees) ?? ["main"]
        self.activeCascadeCount = try container.decodeIfPresent(Int.self, forKey: .activeCascadeCount) ?? 0
        self.indexedFiles = try container.decodeIfPresent([String].self, forKey: .indexedFiles) ?? []
        self.isCloud = try container.decodeIfPresent(Bool.self, forKey: .isCloud)
            ?? AntigravityCloudDetector.isCloudWorkspaceURI(uri)
        self.localProjectId = try container.decodeIfPresent(String.self, forKey: .localProjectId)
        self.originInstanceUuid = try container.decodeIfPresent(String.self, forKey: .originInstanceUuid)
        self.originHostName = try container.decodeIfPresent(String.self, forKey: .originHostName)
    }
}

/// Legacy filter category retained for compatibility.
public enum SessionFilterCategory: String, ResilientStringEnum, CaseIterable, Identifiable {
    case all = "All"
    case waitingApproval = "Waiting"
    case running = "Running"
    case pinned = "Pinned"
    case done = "Completed"

    public var id: String { rawValue }
    public static var unknownFallback: SessionFilterCategory { .all }
}

// MARK: - Model, Mode & Agent Configuration (UE09 + v2.31-v2.33)

public enum ThinkingEffortLevel: String, ResilientStringEnum, CaseIterable, Identifiable {
    case low = "Low"
    case medium = "Medium"
    case high = "High"
    case extra = "Extra"

    public var id: String { rawValue }
    public static var unknownFallback: ThinkingEffortLevel { .high }

    /// CLI / wire identifier (`low`, `medium`, `high`, `xhigh` per v2.33 Gemini 4 Neon/Hydrogen docs).
    public var cliValue: String {
        switch self {
        case .low: return "low"
        case .medium: return "medium"
        case .high: return "high"
        case .extra: return "xhigh"
        }
    }

    public var protoWireValue: String {
        switch self {
        case .low: return "LOW"
        case .medium: return "MEDIUM"
        case .high: return "HIGH"
        case .extra: return "XHIGH"
        }
    }
}

public enum CascadeExecutionMode: String, ResilientStringEnum, CaseIterable, Identifiable {
    case planning = "Planning"
    case fast = "Fast"

    public var id: String { rawValue }
    public static var unknownFallback: CascadeExecutionMode { .planning }

    public var summaryDescription: String {
        switch self {
        case .planning:
            return "Plans first and writes artifacts for you to review"
        case .fast:
            return "Acts directly — best for small, local edits"
        }
    }
}

/// Permission preset controlling terminal command execution and tool approvals
/// (`Request Review`, `Default`, `Auto`, `Turbo`) in Antigravity 2.x Local & Remote sessions.
public enum AgentPermissionPreset: String, ResilientStringEnum, Equatable, CaseIterable, Identifiable {
    case requestReview = "request_review"
    case defaultPolicy = "default"
    case auto = "auto"
    case turbo = "turbo"
    case inheritGlobal = "inherit_global"

    /// Source-compatibility alias for `.defaultPolicy` (sandboxed Default preset).
    public static var defaultSandbox: AgentPermissionPreset { .defaultPolicy }
    public static var unknownFallback: AgentPermissionPreset { .auto }

    public var id: String { rawValue }

    public var displayTitle: String {
        switch self {
        case .requestReview:
            return "Request Review"
        case .defaultPolicy:
            return "Default"
        case .auto:
            return "Auto"
        case .turbo:
            return "Turbo"
        case .inheritGlobal:
            return "Use Global Settings"
        }
    }

    public var summaryDescription: String {
        switch self {
        case .requestReview:
            return "Every command requires approval."
        case .defaultPolicy:
            return "Ask before sensitive operations."
        case .auto:
            return "Automatically decide if commands run."
        case .turbo:
            return "Run all commands without restrictions."
        case .inheritGlobal:
            return "Follow your global workstation or remote agent preset."
        }
    }

    public var shortDescription: String {
        switch self {
        case .requestReview:
            return "Always ask before terminal commands; workspace file access only."
        case .defaultPolicy:
            return "Commands run in isolated Terminal sandbox; ask before leaving sandbox."
        case .auto:
            return "Sandboxed by default; safe outside-sandbox commands auto-evaluated."
        case .turbo:
            return "Unrestricted local commands and file access (sensitive browser gates remain)."
        case .inheritGlobal:
            return "Follow your global workstation or remote agent preset."
        }
    }

    public var semanticIcon: SemanticIcon {
        switch self {
        case .requestReview:
            return .permissionReview
        case .defaultPolicy:
            return .permissionSandbox
        case .auto:
            return .permissionAuto
        case .turbo:
            return .permissionTurbo
        case .inheritGlobal:
            return .permissionInheritGlobal
        }
    }

    public var wireValue: String {
        switch self {
        case .requestReview: return "PERMISSION_PRESET_REQUEST_REVIEW"
        case .defaultPolicy: return "PERMISSION_PRESET_DEFAULT"
        case .auto: return "PERMISSION_PRESET_AUTO"
        case .turbo: return "PERMISSION_PRESET_TURBO"
        case .inheritGlobal: return "PERMISSION_PRESET_INHERIT_GLOBAL"
        }
    }

    public var usesTerminalSandbox: Bool {
        self == .defaultPolicy || self == .auto
    }

    /// Canonical proto3 enum number for `.exa.codeium_common_pb.AgentPermissionPreset`.
    public var protoEnumInt: Int {
        switch self {
        case .defaultPolicy: return 1
        case .requestReview: return 2
        case .turbo: return 3
        case .auto: return 6
        case .inheritGlobal: return 0
        }
    }

    /// Parses `.exa.codeium_common_pb.AgentPermissionPreset` from protojson (integer or prefixed/unprefixed string).
    /// Returns `nil` for `UNSPECIFIED (0)`, `NONE (5)`, `INHERIT_GLOBAL`, or unknown sentinel values.
    public static func fromProtoValue(rawInt: Int? = nil, rawString: String? = nil) -> AgentPermissionPreset? {
        if let rawInt {
            switch rawInt {
            case 1: return .defaultPolicy
            case 2: return .requestReview
            case 3: return .turbo
            case 4, 6: return .auto // VETTED (4) and AUTO (6)
            case 0, 5: return nil // UNSPECIFIED (0) / NONE (5)
            default: return nil
            }
        }
        guard let trimmed = rawString?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        if let parsedInt = Int(trimmed) {
            return fromProtoValue(rawInt: parsedInt)
        }
        let upper = trimmed.uppercased()
        if upper == "UNSPECIFIED"
            || upper.hasSuffix("_UNSPECIFIED")
            || upper == "NONE"
            || upper.hasSuffix("_NONE")
            || upper == "INHERIT_GLOBAL"
            || upper.hasSuffix("_INHERIT_GLOBAL") {
            return nil
        }
        if upper == "REQUEST_REVIEW" || upper.hasSuffix("_REQUEST_REVIEW") {
            return .requestReview
        }
        if upper == "DEFAULT" || upper == "DEFAULT_POLICY" || upper.hasSuffix("_DEFAULT") {
            return .defaultPolicy
        }
        if upper == "AUTO" || upper.hasSuffix("_AUTO") || upper == "VETTED" || upper.hasSuffix("_VETTED") {
            return .auto
        }
        if upper == "TURBO" || upper.hasSuffix("_TURBO") {
            return .turbo
        }
        return nil
    }

    /// Resolves a concrete preset for the target runtime (`Auto` is local-only; `Use Global Settings` resolves to runtime default).
    public func resolvedForRuntime(isRemote: Bool) -> AgentPermissionPreset {
        if self == .inheritGlobal {
            return Self.defaultPreset(isRemote: isRemote)
        }
        if isRemote && self == .auto {
            return .defaultPolicy
        }
        return self
    }

    public static var concretePresets: [AgentPermissionPreset] {
        [.requestReview, .defaultPolicy, .auto, .turbo]
    }

    /// Presets offered in Remote/Cloud (`Remote Permissions`) vs Local Desktop (`Permissions`).
    public static func availablePresets(isRemote: Bool) -> [AgentPermissionPreset] {
        isRemote
            ? [.requestReview, .defaultPolicy, .turbo]
            : [.requestReview, .defaultPolicy, .auto, .turbo]
    }

    /// Official Antigravity default preset per runtime (`Turbo` in isolated Cloud VMs, `Default` locally).
    public static func defaultPreset(isRemote: Bool) -> AgentPermissionPreset {
        isRemote ? .turbo : .defaultPolicy
    }
}

/// Snapshot of live permission presets synced from the paired Antigravity Desktop host:
/// - `localPreset`: `This Computer` global preset from `JetboxReadUserConfig` / `JetboxSubscribeToState` (`userConfig.userSettings`).
/// - `remotePreset`: `Remote` global preset from `GetPermissionSettings` (`globalPreset`).
public struct SyncedPermissionSettingsSnapshot: Codable, Sendable, Equatable {
    public var localPreset: AgentPermissionPreset?
    public var remotePreset: AgentPermissionPreset?
    public var localSyncedFromHost: Bool
    public var remoteSyncedFromHost: Bool
    public var hostInstanceId: String?
    public var hostName: String?

    public init(
        localPreset: AgentPermissionPreset? = nil,
        remotePreset: AgentPermissionPreset? = nil,
        localSyncedFromHost: Bool = false,
        remoteSyncedFromHost: Bool = false,
        hostInstanceId: String? = nil,
        hostName: String? = nil
    ) {
        self.localPreset = localPreset
        self.remotePreset = remotePreset
        self.localSyncedFromHost = localSyncedFromHost
        self.remoteSyncedFromHost = remoteSyncedFromHost
        self.hostInstanceId = hostInstanceId
        self.hostName = hostName
    }
}

public struct PermissionPresetWriteResult: Codable, Sendable, Equatable {
    public var succeeded: Bool
    public var errorMessage: String?

    public init(succeeded: Bool, errorMessage: String? = nil) {
        self.succeeded = succeeded
        self.errorMessage = errorMessage
    }
}

/// Model, execution mode, and custom agent persona configuration (`UE07`, `UE09`, v2.33 Gemini 4 & Orchestrator).
public struct CascadeModelConfig: Codable, Sendable, Equatable, Identifiable {
    public var id: String { modelId }
    public var modelId: String
    public var displayName: String
    public var subtitle: String
    public var hasThinkingBadge: Bool
    public var requiresUpgradeNote: String?
    public var mode: CascadeExecutionMode
    public var agentPersona: String
    public var effort: ThinkingEffortLevel
    public var isModelAlias: Bool
    public var badgeTitle: String?
    public var isOrchestrator: Bool
    public var plannerModelName: String?
    public var executorModelName: String?
    public var supportedEfforts: [ThinkingEffortLevel]
    public var isNewBadge: Bool
    public var effortVariantModelIds: [String: String]
    public var effortVariantAliases: [String: Bool]
    public var isDisabled: Bool
    public var disabledReason: String?
    public var requiresPaidPlan: Bool

    public struct ParsedEffortLabel: Sendable, Equatable {
        public let baseName: String
        public let effort: ThinkingEffortLevel

        public init(baseName: String, effort: ThinkingEffortLevel) {
            self.baseName = baseName
            self.effort = effort
        }
    }

    public struct RawModelVariantEntry: Sendable, Equatable {
        public let config: CascadeModelConfig
        public let explicitSupportedEfforts: [ThinkingEffortLevel]?
        public let isRecommended: Bool
        public let rawDescription: String?
        public let quotaSuffix: String?

        public init(
            config: CascadeModelConfig,
            explicitSupportedEfforts: [ThinkingEffortLevel]? = nil,
            isRecommended: Bool = false,
            rawDescription: String? = nil,
            quotaSuffix: String? = nil
        ) {
            self.config = config
            self.explicitSupportedEfforts = explicitSupportedEfforts
            self.isRecommended = isRecommended
            self.rawDescription = rawDescription
            self.quotaSuffix = quotaSuffix
        }
    }

    public init(
        modelId: String,
        displayName: String,
        subtitle: String = "Deep reasoning for long, multi-step tasks",
        hasThinkingBadge: Bool = false,
        requiresUpgradeNote: String? = nil,
        mode: CascadeExecutionMode = .planning,
        agentPersona: String = "Default",
        effort: ThinkingEffortLevel = .high,
        isModelAlias: Bool = false,
        badgeTitle: String? = nil,
        isOrchestrator: Bool = false,
        plannerModelName: String? = nil,
        executorModelName: String? = nil,
        supportedEfforts: [ThinkingEffortLevel] = [.low, .medium, .high],
        isNewBadge: Bool = false,
        effortVariantModelIds: [String: String] = [:],
        effortVariantAliases: [String: Bool] = [:],
        isDisabled: Bool = false,
        disabledReason: String? = nil,
        requiresPaidPlan: Bool = false
    ) {
        self.modelId = modelId
        self.displayName = displayName
        self.subtitle = subtitle
        self.hasThinkingBadge = hasThinkingBadge
        self.requiresUpgradeNote = requiresUpgradeNote
        self.mode = mode
        self.agentPersona = agentPersona
        self.effort = effort
        self.isModelAlias = isModelAlias
        self.badgeTitle = badgeTitle ?? (isNewBadge && !isDisabled ? "New" : nil)
        self.isOrchestrator = isOrchestrator
        self.plannerModelName = plannerModelName
        self.executorModelName = executorModelName
        self.supportedEfforts = (isOrchestrator || isDisabled) ? [] : supportedEfforts
        self.isNewBadge = !isDisabled && (isNewBadge || (badgeTitle?.caseInsensitiveCompare("New") == .orderedSame))
        self.effortVariantModelIds = effortVariantModelIds
        self.effortVariantAliases = effortVariantAliases
        self.isDisabled = isDisabled
        self.disabledReason = disabledReason
        self.requiresPaidPlan = requiresPaidPlan
    }

    private enum CodingKeys: String, CodingKey {
        case modelId
        case displayName
        case subtitle
        case hasThinkingBadge
        case requiresUpgradeNote
        case mode
        case agentPersona
        case effort
        case isModelAlias
        case badgeTitle
        case isOrchestrator
        case plannerModelName
        case executorModelName
        case supportedEfforts
        case isNewBadge
        case effortVariantModelIds
        case effortVariantAliases
        case isDisabled
        case disabledReason
        case requiresPaidPlan
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.modelId = try container.decode(String.self, forKey: .modelId)
        self.displayName = try container.decode(String.self, forKey: .displayName)
        self.subtitle = try container.decodeIfPresent(String.self, forKey: .subtitle) ?? "Deep reasoning for long, multi-step tasks"
        self.hasThinkingBadge = try container.decodeIfPresent(Bool.self, forKey: .hasThinkingBadge) ?? false
        self.requiresUpgradeNote = try container.decodeIfPresent(String.self, forKey: .requiresUpgradeNote)
        self.mode = try container.decodeIfPresent(CascadeExecutionMode.self, forKey: .mode) ?? .planning
        self.agentPersona = try container.decodeIfPresent(String.self, forKey: .agentPersona) ?? "Default"
        self.effort = try container.decodeIfPresent(ThinkingEffortLevel.self, forKey: .effort) ?? .high
        self.isModelAlias = try container.decodeIfPresent(Bool.self, forKey: .isModelAlias) ?? false
        self.badgeTitle = try container.decodeIfPresent(String.self, forKey: .badgeTitle)
        let orchestrator = try container.decodeIfPresent(Bool.self, forKey: .isOrchestrator)
            ?? self.displayName.lowercased().contains("orchestrator")
        self.isOrchestrator = orchestrator
        self.plannerModelName = try container.decodeIfPresent(String.self, forKey: .plannerModelName)
        self.executorModelName = try container.decodeIfPresent(String.self, forKey: .executorModelName)
        let disabled = try container.decodeIfPresent(Bool.self, forKey: .isDisabled) ?? false
        self.isDisabled = disabled
        self.disabledReason = try container.decodeIfPresent(String.self, forKey: .disabledReason)
        self.requiresPaidPlan = try container.decodeIfPresent(Bool.self, forKey: .requiresPaidPlan) ?? false
        self.supportedEfforts = try container.decodeIfPresent([ThinkingEffortLevel].self, forKey: .supportedEfforts)
            ?? ((orchestrator || disabled) ? [] : [.low, .medium, .high])
        let decodedNewBadge = try container.decodeIfPresent(Bool.self, forKey: .isNewBadge) ?? false
        self.isNewBadge = !disabled && decodedNewBadge
        self.effortVariantModelIds = try container.decodeIfPresent([String: String].self, forKey: .effortVariantModelIds) ?? [:]
        self.effortVariantAliases = try container.decodeIfPresent([String: Bool].self, forKey: .effortVariantAliases) ?? [:]
    }

    public var isSelectable: Bool { !isDisabled }
    public var supportsThinkingBadge: Bool { hasThinkingBadge }
    public var requiresProBadge: Bool { requiresPaidPlan || requiresUpgradeNote != nil }
    public var supportsEffortAdjustment: Bool { !isDisabled && !isOrchestrator && supportedEfforts.count > 1 }
    public var canonicalDisplayName: String { Self.canonicalDisplayName(for: displayName) }

    public func resolvedDisabledBadge(language: AppLanguage = .english) -> String {
        language.t("Unavailable", "不可用")
    }

    public var shortOrchestratorRoleLabel: String {
        if let planner = plannerModelName?.trimmingCharacters(in: .whitespacesAndNewlines), !planner.isEmpty {
            return Self.stripGeminiFamilyPrefix(planner)
        }
        if let start = displayName.firstIndex(of: "("),
           let end = displayName.lastIndex(of: ")"),
           end > displayName.index(after: start) {
            let inner = String(displayName[displayName.index(after: start)..<end])
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if !inner.isEmpty {
                return Self.stripGeminiFamilyPrefix(inner)
            }
        }
        return "Neon"
    }

    public var orchestratorSubtitle: String {
        let plannerShort = shortOrchestratorRoleLabel
        let executorShort: String = {
            if let executor = executorModelName?.trimmingCharacters(in: .whitespacesAndNewlines), !executor.isEmpty {
                return Self.stripGeminiFamilyPrefix(executor)
            }
            return "Hydrogen"
        }()
        return "\(plannerShort) plans · \(executorShort) executes"
    }

    public func resolvedModelId(for targetEffort: ThinkingEffortLevel? = nil) -> String {
        let eff = targetEffort ?? effort
        if let variantId = effortVariantModelIds[eff.cliValue], !variantId.isEmpty {
            return variantId
        }
        return modelId
    }

    public func resolvedIsModelAlias(for targetEffort: ThinkingEffortLevel? = nil) -> Bool {
        let eff = targetEffort ?? effort
        return effortVariantAliases[eff.cliValue] ?? isModelAlias
    }

    public func effort(forVariantModelId id: String) -> ThinkingEffortLevel? {
        let trimmed = id.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        guard let matchedKey = effortVariantModelIds.first(where: { $0.value == trimmed })?.key else {
            return nil
        }
        return ThinkingEffortLevel.allCases.first { $0.cliValue == matchedKey }
    }

    public func containsModelId(_ id: String) -> Bool {
        let trimmed = id.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        return modelId == trimmed || effortVariantModelIds.values.contains(trimmed)
    }

    public func clampedEffort(_ requested: ThinkingEffortLevel) -> ThinkingEffortLevel {
        if isOrchestrator || supportedEfforts.isEmpty { return effort }
        if supportedEfforts.contains(requested) { return requested }
        if supportedEfforts.contains(effort) { return effort }
        if supportedEfforts.contains(.high) { return .high }
        if supportedEfforts.contains(.medium) { return .medium }
        return supportedEfforts[0]
    }

    public func selectingEffort(_ targetEffort: ThinkingEffortLevel) -> CascadeModelConfig {
        if isOrchestrator || supportedEfforts.isEmpty { return self }
        let resolved = clampedEffort(targetEffort)
        var copy = self
        copy.effort = resolved
        copy.modelId = resolvedModelId(for: resolved)
        copy.isModelAlias = resolvedIsModelAlias(for: resolved)
        return copy
    }

    private static let canonicalEffortOrder: [ThinkingEffortLevel] = [.low, .medium, .high, .extra]

    private static let effortLabelSuffixes: [(String, ThinkingEffortLevel)] = [
        (" (Extra High)", .extra),
        (" (XHigh)", .extra),
        (" (X-High)", .extra),
        (" (Extra)", .extra),
        (" (Max)", .extra),
        (" (High)", .high),
        (" (Medium)", .medium),
        (" (Med)", .medium),
        (" (Low)", .low),
        (" (Minimal)", .low),
        (" Extra High", .extra),
        (" XHigh", .extra),
        (" X-High", .extra),
        (" High", .high),
        (" Medium", .medium),
        (" Low", .low)
    ]

    private static func stripGeminiFamilyPrefix(_ name: String) -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let prefixes = ["Gemini 4 ", "Gemini 3.8 ", "Gemini 3.1 ", "Gemini 3 ", "Gemini "]
        let lower = trimmed.lowercased()
        for prefix in prefixes {
            if lower.hasPrefix(prefix.lowercased()), trimmed.count > prefix.count {
                return String(trimmed.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
        }
        return trimmed
    }

    /// Returns `true` when a short label (e.g. `"New"`, `"Beta"`, `"Preview"`) is a pill tag rather than a description.
    public static func isGenericBadgeLabel(_ text: String) -> Bool {
        let normalized = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        switch normalized {
        case "new", "beta", "preview", "alpha", "experimental", "recommended",
             "legacy", "leaving soon", "notice", "paid pro", "paid ultra",
             "paid", "unavailable", "disabled", "locked", "upgrade":
            return true
        default:
            return false
        }
    }

    public static func isPaidOrLockedBadgeLabel(_ text: String?) -> Bool {
        let norm = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !norm.isEmpty else { return false }
        return norm == "paid pro"
            || norm == "paid ultra"
            || norm == "paid"
            || norm == "upgrade"
            || norm == "upgrade required"
            || norm == "unavailable"
            || norm == "disabled"
            || norm == "locked"
            || norm == "not included"
            || norm.hasPrefix("paid ")
            || norm.contains("pro only")
            || norm.contains("ultra only")
    }

    public static func canonicalDisplayName(for label: String) -> String {
        var name = label.trimmingCharacters(in: .whitespacesAndNewlines)
        if name.lowercased().hasSuffix(" (thinking)"), name.count > " (thinking)".count {
            name = String(name.dropLast(" (thinking)".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return name
    }

    public static func stripEffortSuffix(from label: String) -> ParsedEffortLabel? {
        let trimmed = label.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        for (suffix, effort) in effortLabelSuffixes {
            if lower.hasSuffix(suffix.lowercased()) {
                let base = String(trimmed.dropLast(suffix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !base.isEmpty {
                    return ParsedEffortLabel(baseName: base, effort: effort)
                }
            }
        }
        return nil
    }

    public static func parseEffortToken(_ rawToken: String) -> ThinkingEffortLevel? {
        switch rawToken.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "xhigh", "x-high", "extra", "extra high", "extra_high", "max":
            return .extra
        case "high":
            return .high
        case "medium", "med":
            return .medium
        case "low", "minimal":
            return .low
        default:
            return nil
        }
    }

    /// Groups flat per-effort upstream `clientModelConfigs` entries (e.g. `Gemini 4 Neon (High)`,
    /// `Gemini 4 Neon (XHigh)`, `Gemini 4 Neon (Medium)`, `Gemini 4 Neon (Low)`) into a single
    /// selectable model family (`Gemini 4 Neon`) whose `supportedEfforts` and `effortVariantModelIds`
    /// reflect the exact effort tiers advertised by the server.
    ///
    /// Disabled/plan-locked families collapse cleanly into a single non-selectable row with
    /// `isDisabled = true` and `supportedEfforts = []`.
    public static func groupEffortVariants(
        _ entries: [RawModelVariantEntry],
        defaultModelId: String? = nil
    ) -> [CascadeModelConfig] {
        guard !entries.isEmpty else { return [] }

        struct SuffixedMember {
            let entry: RawModelVariantEntry
            let baseName: String
            let effort: ThinkingEffortLevel
        }

        var groupedByKey: [String: [SuffixedMember]] = [:]
        var entryGroupKey: [String?] = Array(repeating: nil, count: entries.count)

        for (idx, entry) in entries.enumerated() {
            if entry.config.isOrchestrator { continue }
            guard let parsed = stripEffortSuffix(from: entry.config.displayName) else { continue }
            let cleanBase = canonicalDisplayName(for: parsed.baseName)
            let key = cleanBase.lowercased()
            entryGroupKey[idx] = key
            groupedByKey[key, default: []].append(
                SuffixedMember(entry: entry, baseName: cleanBase, effort: parsed.effort)
            )
        }

        var emittedKeys = Set<String>()
        var result: [CascadeModelConfig] = []

        for (idx, entry) in entries.enumerated() {
            guard let key = entryGroupKey[idx] else {
                var cfg = entry.config
                if cfg.isDisabled {
                    cfg.supportedEfforts = []
                    cfg.isNewBadge = false
                } else if cfg.isOrchestrator {
                    cfg.supportedEfforts = []
                }
                result.append(cfg)
                continue
            }

            guard emittedKeys.insert(key).inserted else { continue }
            let members = groupedByKey[key] ?? []
            if members.count == 1, let only = members.first?.entry {
                var cfg = only.config
                if cfg.isDisabled {
                    cfg.displayName = members[0].baseName
                    cfg.supportedEfforts = []
                    cfg.isNewBadge = false
                } else if let explicit = only.explicitSupportedEfforts, explicit.count > 1 {
                    cfg.supportedEfforts = explicit
                } else {
                    cfg.supportedEfforts = []
                }
                result.append(cfg)
                continue
            }

            let enabledMembers = members.filter { !$0.entry.config.isDisabled }
            let allDisabled = enabledMembers.isEmpty
            let activeMembers = allDisabled ? members : enabledMembers

            var variantIds: [String: String] = [:]
            var variantAliases: [String: Bool] = [:]
            if !allDisabled {
                for member in activeMembers {
                    let effortKey = member.effort.cliValue
                    if variantIds[effortKey] == nil {
                        variantIds[effortKey] = member.entry.config.modelId
                        variantAliases[effortKey] = member.entry.config.isModelAlias
                    }
                }
            }
            let sortedEfforts = allDisabled ? [] : canonicalEffortOrder.filter { variantIds[$0.cliValue] != nil }
            let representative = activeMembers.first(where: { defaultModelId != nil && $0.entry.config.modelId == defaultModelId })
                ?? activeMembers.first(where: { $0.entry.isRecommended })
                ?? activeMembers[0]

            let cleanName = members[0].baseName
            let nonNewTag = activeMembers.compactMap { member -> String? in
                guard let tag = member.entry.config.badgeTitle,
                      !tag.isEmpty,
                      tag.caseInsensitiveCompare("New") != .orderedSame else {
                    return nil
                }
                return tag
            }.first
            let isNew = !allDisabled && (nonNewTag == nil) && activeMembers.contains(where: { $0.entry.config.isNewBadge })
            let resolvedBadgeTitle = nonNewTag
                ?? activeMembers.compactMap { $0.entry.config.badgeTitle }.first(where: { !$0.isEmpty })
                ?? (isNew ? "New" : nil)
            let rawDesc = representative.entry.rawDescription
                ?? activeMembers.compactMap(\.entry.rawDescription).first
            let baseSubtitle = rawDesc ?? descriptiveSubtitle(forModelLabel: cleanName)
            let finalSubtitle = representative.entry.quotaSuffix.map { "\(baseSubtitle) · \($0)" } ?? baseSubtitle

            result.append(
                CascadeModelConfig(
                    modelId: representative.entry.config.modelId,
                    displayName: cleanName,
                    subtitle: finalSubtitle,
                    hasThinkingBadge: activeMembers.contains(where: { $0.entry.config.hasThinkingBadge }),
                    requiresUpgradeNote: representative.entry.config.requiresUpgradeNote
                        ?? activeMembers.compactMap(\.entry.config.requiresUpgradeNote).first,
                    mode: representative.entry.config.mode,
                    agentPersona: representative.entry.config.agentPersona,
                    effort: representative.effort,
                    isModelAlias: representative.entry.config.isModelAlias,
                    badgeTitle: resolvedBadgeTitle,
                    isOrchestrator: false,
                    plannerModelName: nil,
                    executorModelName: nil,
                    supportedEfforts: sortedEfforts,
                    isNewBadge: isNew,
                    effortVariantModelIds: variantIds,
                    effortVariantAliases: variantAliases,
                    isDisabled: allDisabled,
                    disabledReason: allDisabled
                        ? (representative.entry.config.disabledReason ?? members.compactMap(\.entry.config.disabledReason).first)
                        : nil,
                    requiresPaidPlan: allDisabled && members.contains(where: { $0.entry.config.requiresPaidPlan })
                )
            )
        }

        return result
    }

    /// Partitions selectable (`!isDisabled`) non-orchestrator models into primary picker rows (up to 6, ordered by official
    /// Antigravity flagship priority using ID OR clean name matching so live `MODEL_PLACEHOLDER_Mxx`
    /// IDs never fall back to duplicate flat entries) and remaining `More models` rows.
    /// Disabled / plan-locked models are returned separately by `disabledModels(_:)`.
    public static func partitionPrimaryAndExtraModels(
        _ catalog: [CascadeModelConfig]
    ) -> (primary: [CascadeModelConfig], extra: [CascadeModelConfig]) {
        let nonOrch = catalog.filter { !$0.isOrchestrator && !$0.isDisabled }
        guard !nonOrch.isEmpty else { return ([], []) }

        let matchers: [(CascadeModelConfig) -> Bool] = [
            { m in m.modelId == "MODEL_GOOGLE_GEMINI_4_NEON" || m.canonicalDisplayName.lowercased().contains("gemini 4 neon") },
            { m in m.modelId == "MODEL_GOOGLE_GEMINI_4_CARBON" || m.canonicalDisplayName.lowercased().contains("gemini 4 carbon") },
            { m in m.modelId == "MODEL_GOOGLE_GEMINI_4_ARGON" || m.canonicalDisplayName.lowercased().contains("gemini 4 argon") },
            { m in m.modelId == "MODEL_GOOGLE_GEMINI_4_HYDROGEN" || m.canonicalDisplayName.lowercased().contains("gemini 4 hydrogen") },
            { m in
                let lower = m.canonicalDisplayName.lowercased()
                return m.modelId == "MODEL_CLAUDE_5_5_OPUS_THINKING"
                    || lower.contains("claude opus 5.5")
                    || lower.contains("claude 5.5 opus")
            },
            { m in m.modelId == "MODEL_GOOGLE_GEMINI_3_8_FLASH" || m.canonicalDisplayName.lowercased().contains("gemini 3.8 flash") }
        ]

        var primary: [CascadeModelConfig] = []
        var usedIds = Set<String>()

        for matcher in matchers {
            if let found = nonOrch.first(where: { !usedIds.contains($0.modelId) && matcher($0) }) {
                primary.append(found)
                usedIds.insert(found.modelId)
            }
        }
        if primary.count < 6 {
            for model in nonOrch where !usedIds.contains(model.modelId) {
                primary.append(model)
                usedIds.insert(model.modelId)
                if primary.count >= 6 { break }
            }
        }
        let extra = nonOrch.filter { !usedIds.contains($0.modelId) }
        return (primary, extra)
    }

    /// Returns server-reported disabled / plan-locked models (e.g. `Paid Pro` models on Starter accounts)
    /// deduplicated by canonical display name while preserving server order.
    public static func disabledModels(_ catalog: [CascadeModelConfig]) -> [CascadeModelConfig] {
        var seen = Set<String>()
        return catalog.filter { model in
            model.isDisabled && seen.insert(model.canonicalDisplayName.lowercased()).inserted
        }
    }

    /// Generates a concise, tier-aware subtitle when the backend omits a human description.
    public static func descriptiveSubtitle(forModelLabel label: String) -> String {
        let lower = label.lowercased()
        if lower.contains("flash") {
            return "Fastest responses and lightweight edits"
        }
        if lower.contains("opus") {
            return "Frontier Anthropic reasoning for complex architecture"
        }
        if lower.contains("sonnet") {
            return "Balanced Anthropic coding & reasoning"
        }
        if lower.contains("(xhigh)") || lower.contains("(x-high)") || lower.contains("(extra high)") || lower.contains("(max)") {
            return "Maximum reasoning depth for the hardest tasks"
        }
        if lower.contains("(high)") {
            return "Deep reasoning for complex, multi-step tasks"
        }
        if lower.contains("(medium)") || lower.contains("(med)") {
            return "Balanced speed and reasoning for daily work"
        }
        if lower.contains("(low)") || lower.contains("(minimal)") {
            return "Faster responses for quick, everyday edits"
        }
        if lower.contains("gpt") || lower.contains("o3") || lower.contains("o4") {
            return "OpenAI coding & reasoning model"
        }
        return "Deep reasoning for long, multi-step tasks"
    }

    public static let availableAgents: [String] = [
        "Default",
        "go-reviewer",
        "release-captain"
    ]

    /// Live Antigravity 2.33+ default model list (Gemini 4 Neon default, Carbon, Argon, Hydrogen & Orchestrator)
    /// used before `GetAvailableModels` / `GetCascadeModelConfigs` resolves.
    public static let liveDefaultCatalog: [CascadeModelConfig] = [
        CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            displayName: "Gemini 4 Neon",
            subtitle: "Default frontier reasoning · 512K context · 4 thinking levels",
            hasThinkingBadge: true,
            mode: .planning,
            effort: .high,
            supportedEfforts: [.low, .medium, .high, .extra],
            isNewBadge: true
        ),
        CascadeModelConfig(
            modelId: "MODEL_ORCHESTRATOR_NEON",
            displayName: "Orchestrator (Neon)",
            subtitle: "Plans with Gemini 4 Neon · implements with Gemini 4 Hydrogen",
            hasThinkingBadge: true,
            mode: .planning,
            effort: .high,
            isModelAlias: true,
            isOrchestrator: true,
            plannerModelName: "Gemini 4 Neon",
            executorModelName: "Gemini 4 Hydrogen",
            supportedEfforts: [],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_ORCHESTRATOR_CARBON",
            displayName: "Orchestrator (Carbon)",
            subtitle: "Plans with Gemini 4 Carbon · implements with Gemini 4 Hydrogen",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Google AI Ultra",
            mode: .planning,
            effort: .high,
            isModelAlias: true,
            isOrchestrator: true,
            plannerModelName: "Gemini 4 Carbon",
            executorModelName: "Gemini 4 Hydrogen",
            supportedEfforts: [],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_ORCHESTRATOR_ARGON",
            displayName: "Orchestrator (Argon)",
            subtitle: "Plans with Gemini 4 Argon · implements with Gemini 4 Hydrogen",
            hasThinkingBadge: true,
            mode: .planning,
            effort: .high,
            isModelAlias: true,
            isOrchestrator: true,
            plannerModelName: "Gemini 4 Argon",
            executorModelName: "Gemini 4 Hydrogen",
            supportedEfforts: [],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_CARBON",
            displayName: "Gemini 4 Carbon",
            subtitle: "Strongest long-horizon SWE, scientific & security reasoning",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Google AI Ultra",
            mode: .planning,
            effort: .high,
            supportedEfforts: [.low, .medium, .high],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_ARGON",
            displayName: "Gemini 4 Argon",
            subtitle: "High-depth architecture & multi-file debugging",
            hasThinkingBadge: true,
            mode: .planning,
            effort: .high,
            supportedEfforts: [.low, .medium, .high],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_4_HYDROGEN",
            displayName: "Gemini 4 Hydrogen",
            subtitle: "Fast, dependable coding & agentic execution · 4 thinking levels",
            hasThinkingBadge: true,
            mode: .fast,
            effort: .high,
            supportedEfforts: [.low, .medium, .high, .extra],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_GOOGLE_GEMINI_3_8_FLASH",
            displayName: "Gemini 3.8 Flash",
            subtitle: "Fastest responses across all plans",
            hasThinkingBadge: false,
            mode: .fast,
            effort: .medium,
            supportedEfforts: [.low, .medium, .high]
        ),
        CascadeModelConfig(
            modelId: "MODEL_CLAUDE_5_5_OPUS_THINKING",
            displayName: "Claude Opus 5.5 (Thinking)",
            subtitle: "Frontier Anthropic reasoning for complex architecture",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Google AI Pro or Ultra",
            mode: .planning,
            effort: .high,
            supportedEfforts: [.low, .medium, .high],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_CLAUDE_5_5_SONNET_THINKING",
            displayName: "Claude Sonnet 5.5 (Thinking)",
            subtitle: "Balanced Anthropic coding & extended thinking",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Google AI Pro or Ultra",
            mode: .planning,
            effort: .high,
            supportedEfforts: [.low, .medium, .high],
            isNewBadge: false
        ),
        CascadeModelConfig(
            modelId: "MODEL_PLACEHOLDER_M18",
            displayName: "Gemini 3 Flash",
            subtitle: "Legacy Gemini 3 fast execution model",
            hasThinkingBadge: false,
            mode: .fast,
            effort: .medium,
            supportedEfforts: [.low, .medium, .high]
        )
    ]

    /// Deterministic ESDD UE09 verification catalog.
    public static let catalog: [CascadeModelConfig] = [
        CascadeModelConfig(
            modelId: "gemini-3-1-pro",
            displayName: "Gemini 3.1 Pro",
            subtitle: "Deep reasoning for long, multi-step tasks",
            hasThinkingBadge: false,
            requiresUpgradeNote: nil,
            mode: .planning,
            agentPersona: "Default",
            effort: .high,
            supportedEfforts: [.low, .high]
        ),
        CascadeModelConfig(
            modelId: "gemini-3-8-flash",
            displayName: "Gemini 3.8 Flash",
            subtitle: "Fastest responses, lowest cost",
            hasThinkingBadge: false,
            requiresUpgradeNote: nil,
            mode: .planning,
            agentPersona: "Default",
            effort: .medium,
            supportedEfforts: [.low, .medium, .high]
        ),
        CascadeModelConfig(
            modelId: "claude-opus-5-5",
            displayName: "Claude Opus 5.5",
            subtitle: "Requires Google AI Pro or Ultra",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Requires Google AI Pro or Ultra",
            mode: .planning,
            agentPersona: "Default",
            effort: .high,
            supportedEfforts: [.low, .medium, .high]
        ),
        CascadeModelConfig(
            modelId: "claude-sonnet-5-5",
            displayName: "Claude Sonnet 5.5",
            subtitle: "Requires Google AI Pro or Ultra",
            hasThinkingBadge: true,
            requiresUpgradeNote: "Requires Google AI Pro or Ultra",
            mode: .planning,
            agentPersona: "Default",
            effort: .high,
            supportedEfforts: [.low, .medium, .high]
        )
    ]
}

/// Official store links & third-party client disclosure copy for paid Google AI Pro / Ultra models.
/// PocketAntigravity is an independent third-party client and does NOT process in-app purchases;
/// users subscribe via the official Google app and refresh their catalog.
public enum OfficialGoogleSubscriptionLinks {
    public static let iosGoogleAppStoreURLString = "https://apps.apple.com/app/google/id284815942"

    public static var iosGoogleAppStoreURL: URL? { URL(string: iosGoogleAppStoreURLString) }

    public static func paidModelsSectionHeader(language: AppLanguage, hasPaidPlanRestriction: Bool = false) -> String {
        _ = hasPaidPlanRestriction
        return language.t(
            "Unavailable on your current account",
            "当前账号暂不可用"
        )
    }

    public static func thirdPartyPurchaseNotice(language: AppLanguage) -> String {
        language.t(
            "This is a third-party app and does not support purchases. To use this model, please download the official Google app to subscribe, then tap Refresh.",
            "本 App 是第三方应用，不支持购买。如需使用此模型，请下载官方 Google 应用购买，开通后点击刷新即可同步。"
        )
    }
}

// MARK: - Composer Slash Commands & Attachment Chips (UE07, UE08, v2.33)

public enum SlashCommandCategory: String, ResilientStringEnum, CaseIterable {
    case featured = "Featured"
    case appAndCLI = "App & CLI"
    case appOnly = "App Only"
    case customSkill = "Skill"

    public static var unknownFallback: SlashCommandCategory { .featured }
}

public enum SlashCommandExecutionKind: String, ResilientStringEnum, CaseIterable {
    case promptPrefix = "prompt_prefix"
    case clientAction = "client_action"

    public static var unknownFallback: SlashCommandExecutionKind { .promptPrefix }
}

public struct SlashCommandMatchContext: Sendable, Equatable {
    public var query: String
    public var tokenStartIndex: String.Index
    public var precedingCommands: Set<String>

    public var isChainedCommand: Bool { !precedingCommands.isEmpty }
}

/// Represents a `/slash` workflow command or skill available in `ChatComposerView`.
public struct SlashCommandItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String { command }
    public var command: String
    public var title: String
    public var summary: String
    public var icon: SemanticIcon
    public var category: SlashCommandCategory
    public var availableInRemoteAgent: Bool
    public var requiresPaidPlan: Bool
    public var aliases: [String]
    public var executionKind: SlashCommandExecutionKind
    public var availableInNewConversation: Bool
    public var scopeLabel: String?
    public var isBuiltInSkill: Bool

    /// True when this command belongs under the `Skills` section in the `/` picker.
    public var isSkillSection: Bool {
        category == .customSkill || isBuiltInSkill
    }

    public init(
        command: String,
        title: String,
        summary: String,
        icon: SemanticIcon,
        category: SlashCommandCategory = .featured,
        availableInRemoteAgent: Bool = true,
        requiresPaidPlan: Bool = false,
        aliases: [String] = [],
        executionKind: SlashCommandExecutionKind = .promptPrefix,
        availableInNewConversation: Bool = true,
        scopeLabel: String? = nil,
        isBuiltInSkill: Bool = false
    ) {
        self.command = command
        self.title = title
        self.summary = summary
        self.icon = icon
        self.category = category
        self.availableInRemoteAgent = availableInRemoteAgent
        self.requiresPaidPlan = requiresPaidPlan
        self.aliases = aliases
        self.executionKind = executionKind
        self.availableInNewConversation = availableInNewConversation
        self.scopeLabel = scopeLabel
        self.isBuiltInSkill = isBuiltInSkill
    }

    private enum CodingKeys: String, CodingKey {
        case command, title, summary, icon, category, availableInRemoteAgent, requiresPaidPlan
        case aliases, executionKind, availableInNewConversation, scopeLabel, isBuiltInSkill
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.command = try c.decode(String.self, forKey: .command)
        self.title = try c.decode(String.self, forKey: .title)
        self.summary = try c.decode(String.self, forKey: .summary)
        self.icon = try c.decode(SemanticIcon.self, forKey: .icon)
        self.category = try c.decodeIfPresent(SlashCommandCategory.self, forKey: .category) ?? .featured
        self.availableInRemoteAgent = try c.decodeIfPresent(Bool.self, forKey: .availableInRemoteAgent) ?? true
        self.requiresPaidPlan = try c.decodeIfPresent(Bool.self, forKey: .requiresPaidPlan) ?? false
        self.aliases = try c.decodeIfPresent([String].self, forKey: .aliases) ?? []
        self.executionKind = try c.decodeIfPresent(SlashCommandExecutionKind.self, forKey: .executionKind) ?? .promptPrefix
        self.availableInNewConversation = try c.decodeIfPresent(Bool.self, forKey: .availableInNewConversation) ?? true
        self.scopeLabel = try c.decodeIfPresent(String.self, forKey: .scopeLabel)
        self.isBuiltInSkill = try c.decodeIfPresent(Bool.self, forKey: .isBuiltInSkill) ?? false
    }

    /// Complete catalog of official Antigravity 2.0 Web / App slash commands & built-in skills (v2.37 aligned).
    public static let allCommands: [SlashCommandItem] = [
        // Core Actions — Planning, Context, Autonomy & Orchestration
        SlashCommandItem(
            command: "/plan",
            title: "Implementation Plan",
            summary: "Explore first, then draft a reviewable step-by-step plan before editing",
            icon: .commandPlan,
            category: .featured,
            aliases: ["/planning"]
        ),
        SlashCommandItem(
            command: "/grill-me",
            title: "Design Alignment Interview",
            summary: "Interview one question at a time to resolve design decisions before building",
            icon: .commandGrillMe,
            category: .featured
        ),
        SlashCommandItem(
            command: "/goal",
            title: "Autonomous Goal Loop",
            summary: "Keep working autonomously until the goal is verified complete",
            icon: .commandGoal,
            category: .featured
        ),
        SlashCommandItem(
            command: "/compact",
            title: "Compact Context",
            summary: "Summarize conversation history to free up context; optionally add a next instruction",
            icon: .commandCompact,
            category: .featured,
            availableInNewConversation: false
        ),
        SlashCommandItem(
            command: "/schedule",
            title: "Schedule Task",
            summary: "Run an instruction on a recurring cron schedule or a one-time timer",
            icon: .commandSchedule,
            category: .appAndCLI
        ),
        SlashCommandItem(
            command: "/browser",
            title: "Browser Subagent",
            summary: "Browse the web, inspect live pages, and interact with web applications",
            icon: .commandBrowser,
            category: .appAndCLI,
            availableInRemoteAgent: false
        ),
        SlashCommandItem(
            command: "/boost",
            title: "Deep Reasoning Boost",
            summary: "Deep thinking, strategic planning, multiple perspectives, and rigorous verification",
            icon: .commandBoost,
            category: .featured,
            requiresPaidPlan: true
        ),
        SlashCommandItem(
            command: "/swarm",
            title: "Agent Swarm",
            summary: "Coordinate named parallel workers and a verifier over a shared message board",
            icon: .commandSwarm,
            category: .featured,
            requiresPaidPlan: true
        ),
        SlashCommandItem(
            command: "/teamwork",
            title: "Collaborative Agent Team",
            summary: "Tackle large multi-step projects with a team of autonomous agents",
            icon: .commandTeamwork,
            category: .featured,
            requiresPaidPlan: true,
            aliases: ["/teamwork-preview"]
        ),
        SlashCommandItem(
            command: "/run-workflow",
            title: "Dynamic Python Workflow",
            summary: "Generate & approve a Python script orchestrating parallel() / pipeline() agents",
            icon: .commandWorkflow,
            category: .featured,
            requiresPaidPlan: true
        ),
        SlashCommandItem(
            command: "/learn",
            title: "Learn Rules & Skills",
            summary: "Persist corrections and setups from this session as reusable rules and skills",
            icon: .commandLearn,
            category: .appAndCLI
        ),
        SlashCommandItem(
            command: "/automation",
            title: "Create Automation",
            summary: "Interactive guide to design and create a recurring scheduled automation",
            icon: .commandAutomation,
            category: .appOnly
        ),
        SlashCommandItem(
            command: "/plugin",
            title: "Manage Plugins",
            summary: "Install, enable, disable, or author plugins bundling skills, rules, and MCP servers",
            icon: .commandPlugin,
            category: .appAndCLI,
            aliases: ["/plugins"]
        ),
        // Client-Executed Session & UI Shortcuts
        SlashCommandItem(
            command: "/new",
            title: "New Conversation",
            summary: "Clear the current thread view and start a fresh conversation",
            icon: .commandNewChat,
            category: .appAndCLI,
            aliases: ["/clear"],
            executionKind: .clientAction,
            availableInNewConversation: false
        ),
        SlashCommandItem(
            command: "/model",
            title: "Switch Model",
            summary: "Open the Model & Thinking Effort selector",
            icon: .commandModel,
            category: .appAndCLI,
            aliases: ["/mode"],
            executionKind: .clientAction
        ),
        SlashCommandItem(
            command: "/permissions",
            title: "Permissions Preset",
            summary: "Choose Request Review, Default, Auto, or Turbo permissions for this conversation",
            icon: .commandPermissions,
            category: .appAndCLI,
            executionKind: .clientAction
        ),
        // Built-in Antigravity Skills
        SlashCommandItem(
            command: "/generative_ui",
            title: "Generative UI",
            summary: "Render rich interactive HTML charts, diagrams, and control widgets inline",
            icon: .commandGenerativeUI,
            category: .appOnly,
            aliases: ["/generative-ui"],
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/agy-customizations",
            title: "Customizations Guide",
            summary: "Inspect and author rules, skills, plugins, hooks, and MCP servers",
            icon: .commandCustomizations,
            category: .appAndCLI,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/antigravity-guide",
            title: "Antigravity Guide",
            summary: "Quick reference and documentation guide for Antigravity App, CLI, IDE & SDK",
            icon: .commandGuide,
            category: .appAndCLI,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/conversations",
            title: "Manage Conversations",
            summary: "List, search, rename, pin, archive, tag, or create local conversations",
            icon: .commandConversations,
            category: .appOnly,
            availableInRemoteAgent: false,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/mcp-app-development",
            title: "MCP App Development",
            summary: "Build, package, theme, and debug interactive MCP Apps for Antigravity",
            icon: .commandPlugin,
            category: .appOnly,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/migrate-agent-settings",
            title: "Migrate Agent Settings",
            summary: "Import MCP servers, skills, commands & rules from Claude Code, Codex, or Cursor",
            icon: .commandMigrate,
            category: .appAndCLI,
            availableInRemoteAgent: false,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        ),
        SlashCommandItem(
            command: "/migrate-workflows",
            title: "Migrate Legacy Workflows",
            summary: "Migrate legacy workflow files to modern Agent Skills",
            icon: .commandMigrate,
            category: .appAndCLI,
            availableInRemoteAgent: false,
            scopeLabel: "Built-in",
            isBuiltInSkill: true
        )
    ]

    public static func commands(
        isRemoteAgent: Bool,
        customSkills: [SkillSummary] = [],
        isNewConversation: Bool = false,
        liveCommands: [SlashCommandItem]? = nil
    ) -> [SlashCommandItem] {
        let baseCommands: [SlashCommandItem]
        if let liveCommands, !liveCommands.isEmpty {
            let filteredLive = liveCommands.filter { item in
                (!isRemoteAgent || item.availableInRemoteAgent) &&
                    (!isNewConversation || item.availableInNewConversation)
            }
            var liveSeen = Set(filteredLive.map { $0.command.lowercased() })
            let localClientActions = allCommands.filter { item in
                item.executionKind == .clientAction &&
                    (!isRemoteAgent || item.availableInRemoteAgent) &&
                    (!isNewConversation || item.availableInNewConversation) &&
                    liveSeen.insert(item.command.lowercased()).inserted
            }
            baseCommands = filteredLive + localClientActions
        } else {
            baseCommands = allCommands.filter { item in
                (!isRemoteAgent || item.availableInRemoteAgent) &&
                    (!isNewConversation || item.availableInNewConversation)
            }
        }
        var seen = Set(baseCommands.map { $0.command.lowercased() })
        var dynamicSkills: [SlashCommandItem] = []
        for skill in customSkills where skill.isEnabled {
            let trimmed = skill.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanName = trimmed.hasPrefix("/") ? String(trimmed.dropFirst()) : trimmed
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            if seen.insert(cmd.lowercased()).inserted {
                let scope = skill.scope.trimmingCharacters(in: .whitespacesAndNewlines)
                dynamicSkills.append(
                    SlashCommandItem(
                        command: cmd,
                        title: cleanName,
                        summary: skill.description.isEmpty ? "\(scope.isEmpty ? "Workspace" : scope) skill" : skill.description,
                        icon: .commandCustomSkill,
                        category: .customSkill,
                        scopeLabel: scope.isEmpty ? "Workspace" : scope
                    )
                )
            }
        }
        let actions = baseCommands.filter { !$0.isSkillSection }
        let builtInSkills = baseCommands.filter { $0.isSkillSection }
        return actions + dynamicSkills + builtInSkills
    }

    /// Detects an active trailing `/command` token in `draft` (including composable chains
    /// such as `/plan /gr`), returning `nil` once trailing whitespace or normal prose begins.
    public static func activeSlashContext(in draft: String) -> SlashCommandMatchContext? {
        guard let lastChar = draft.last, !lastChar.isWhitespace else { return nil }
        guard let leadingStart = draft.firstIndex(where: { !$0.isWhitespace }),
              draft[leadingStart] == "/" else {
            return nil
        }

        var tokenStart = draft.endIndex
        while tokenStart > leadingStart {
            let prev = draft.index(before: tokenStart)
            if draft[prev].isWhitespace { break }
            tokenStart = prev
        }
        let activeToken = draft[tokenStart...]
        guard activeToken.hasPrefix("/") else { return nil }

        let prefixSegment = draft[leadingStart..<tokenStart].trimmingCharacters(in: .whitespacesAndNewlines)
        var preceding: Set<String> = []
        if !prefixSegment.isEmpty {
            let tokens = prefixSegment.split(whereSeparator: \.isWhitespace)
            for token in tokens {
                guard token.hasPrefix("/"), token.count >= 2 else { return nil }
                preceding.insert(String(token).lowercased())
            }
        }

        return SlashCommandMatchContext(
            query: String(activeToken.dropFirst()).lowercased(),
            tokenStartIndex: tokenStart,
            precedingCommands: preceding
        )
    }

    public static func filterForDraft(
        _ draft: String,
        isRemoteAgent: Bool,
        customSkills: [SkillSummary] = [],
        isNewConversation: Bool = false,
        liveCommands: [SlashCommandItem]? = nil
    ) -> [SlashCommandItem] {
        guard let ctx = activeSlashContext(in: draft) else { return [] }
        let eligible = commands(
            isRemoteAgent: isRemoteAgent,
            customSkills: customSkills,
            isNewConversation: isNewConversation,
            liveCommands: liveCommands
        ).filter { item in
            let lowerCmd = item.command.lowercased()
            if ctx.precedingCommands.contains(lowerCmd) { return false }
            if item.aliases.contains(where: { ctx.precedingCommands.contains($0.lowercased()) }) { return false }
            if ctx.isChainedCommand && item.executionKind == .clientAction { return false }
            return true
        }
        let q = ctx.query
        guard !q.isEmpty else { return eligible }

        func matchRank(_ item: SlashCommandItem) -> Int? {
            let cmdName = String(item.command.dropFirst()).lowercased()
            let aliasNames = item.aliases.map {
                let lower = $0.lowercased()
                return lower.hasPrefix("/") ? String(lower.dropFirst()) : lower
            }
            if cmdName == q || aliasNames.contains(q) { return 0 }
            if cmdName.hasPrefix(q) || aliasNames.contains(where: { $0.hasPrefix(q) }) { return 1 }
            if cmdName.contains(q) || aliasNames.contains(where: { $0.contains(q) }) { return 2 }
            if item.title.lowercased().contains(q) { return 3 }
            if item.summary.lowercased().contains(q) { return 4 }
            return nil
        }

        return eligible.enumerated()
            .compactMap { idx, item -> (Int, Int, SlashCommandItem)? in
                guard let rank = matchRank(item) else { return nil }
                return (rank, idx, item)
            }
            .sorted { lhs, rhs in
                if lhs.0 != rhs.0 { return lhs.0 < rhs.0 }
                return lhs.1 < rhs.1
            }
            .map(\.2)
    }

    /// Replaces the active trailing `/token` in `draft` with `item.command + " "`,
    /// preserving composed prefixes such as `/plan /gr` -> `/plan /grill-me `.
    public static func applySelection(_ item: SlashCommandItem, toDraft draft: String) -> String {
        guard let ctx = activeSlashContext(in: draft) else {
            let trimmed = draft.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? "\(item.command) " : "\(item.command) \(trimmed)"
        }
        let prefix = draft[..<ctx.tokenStartIndex]
        return "\(prefix)\(item.command) "
    }

    /// Matches an exact standalone client-action command (including aliases like `/clear` -> `/new`).
    public static func matchImmediateClientAction(for draft: String) -> SlashCommandItem? {
        let normalized = draft.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard normalized.hasPrefix("/"), !normalized.contains(where: \.isWhitespace) else { return nil }
        return allCommands.first { item in
            item.executionKind == .clientAction &&
                (item.command.lowercased() == normalized || item.aliases.contains(where: { $0.lowercased() == normalized }))
        }
    }
}

/// Represents a context chip attached to the Composer Input Box (`@ratelimit.go`, skill, audio, PDF, quote, etc.).
public struct ComposerAttachmentChip: Codable, Sendable, Equatable, Identifiable {
    public enum Kind: String, ResilientStringEnum {
        case fileMention
        case folder
        case conversationMention
        case ruleMention
        case imageScreenshot
        case terminalLog
        case action
        case skill
        case genericFile
        case pdfDocument
        case archiveZip
        case audioRecording
        case videoClip
        case codeQuote
        case pluginMention

        public static var unknownFallback: Kind { .genericFile }
    }

    public var id: String
    public var kind: Kind
    public var label: String
    public var targetUri: String
    public var mimeType: String?
    public var byteSize: Int?
    public var inlineBase64Data: String?

    public init(
        id: String = UUID().uuidString,
        kind: Kind,
        label: String,
        targetUri: String,
        mimeType: String? = nil,
        byteSize: Int? = nil,
        inlineBase64Data: String? = nil
    ) {
        self.id = id
        self.kind = kind
        self.label = label
        self.targetUri = targetUri
        self.mimeType = mimeType
        self.byteSize = byteSize
        self.inlineBase64Data = inlineBase64Data
    }
}

/// Represents an unsent draft conversation (such as Automations "Create with Prompt").
/// Stays purely client-side until the user taps Send — navigating back discards it without
/// invoking `StartCascade` or polluting `summaries`.
public struct PendingDraftConversation: Codable, Sendable, Equatable {
    public var title: String
    public var projectSlug: String
    public var isCloud: Bool
    public var workflowCommand: String?
    public var defaultGuidedPrompt: String?
    public var originInstanceUuid: String?
    public var originHostName: String?

    public init(
        title: String = "New Conversation",
        projectSlug: String = AntigravityCloudDetector.noProjectDisplayName,
        isCloud: Bool = false,
        workflowCommand: String? = nil,
        defaultGuidedPrompt: String? = nil,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        self.title = title
        self.projectSlug = projectSlug
        self.isCloud = isCloud
        self.workflowCommand = workflowCommand
        self.defaultGuidedPrompt = defaultGuidedPrompt
        self.originInstanceUuid = originInstanceUuid
        self.originHostName = originHostName
    }
}

/// Shared multi-photo payload budget keeping combined inline image bytes strictly under `1,536 KB` raw
/// (`~2.73 MB` after double Base64 encoding inside JSON `media[].inlineData` + JSPB `ProxyCommand`),
/// safely below gRPC's 4 MB (`4,194,304` B) message ceiling across both 1-hop Cloud and 2-hop Desktop Relay.
public enum InlineMediaBudget {
    public static let maxSingleImageBytes: Int = 560 * 1024
    public static let maxTotalTurnImageBytes: Int = 1536 * 1024
    public static let minPerImageFloorBytes: Int = 180 * 1024

    public static func perImageByteBudget(totalImageCount: Int) -> Int {
        let count = max(1, totalImageCount)
        return max(
            minPerImageFloorBytes,
            min(maxSingleImageBytes, maxTotalTurnImageBytes / count)
        )
    }

    public static func maxDimensionPx(forByteBudget byteBudget: Int) -> Int {
        if byteBudget >= 480 * 1024 {
            return 1440
        }
        if byteBudget >= 340 * 1024 {
            return 1280
        }
        return 1080
    }

    public static func estimatedRawBytesFromBase64(_ base64Length: Int) -> Int {
        (max(0, base64Length) * 3) / 4
    }

    public static func totalInlineImageRawBytes(in attachments: [ComposerAttachmentChip]) -> Int {
        attachments.reduce(0) { sum, chip in
            guard chip.kind == .imageScreenshot,
                  let b64 = chip.inlineBase64Data,
                  !b64.isEmpty else {
                return sum
            }
            if let byteSize = chip.byteSize, byteSize > 0 {
                return sum + byteSize
            }
            return sum + estimatedRawBytesFromBase64(b64.count)
        }
    }
}


