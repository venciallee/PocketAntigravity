import Foundation
import Observation

/// Lightweight, secret-redacted diagnostic event recorded during connection lifecycle transitions.
public struct ConnectionDiagnosticEvent: Sendable, Equatable, Identifiable {
    public let id: String
    public let timestamp: Date
    public let code: String
    public let detail: String

    public init(id: String = UUID().uuidString, timestamp: Date = Date(), code: String, detail: String) {
        self.id = id
        self.timestamp = timestamp
        self.code = code
        self.detail = detail
    }
}

/// Active navigation destination in `AntigravityShellController` across all 19 UE screens.
public enum AntigravityNavigationRoute: Sendable, Equatable, Hashable {
    case tabRoot
    case cascadeChat(String)
    case automationDetail(String)
    case rulesAndSkills
    case planReview
    case turnDiffReview
    case pairingSettings

    // Compatibility aliases
    public static var workspaceHome: AntigravityNavigationRoute { .tabRoot }
    public static var chatAndComposer: AntigravityNavigationRoute { .cascadeChat("cas-rate-limiter") }
    public static var artifactInspector: AntigravityNavigationRoute { .planReview }
    public static var turnDiffInspector: AntigravityNavigationRoute { .turnDiffReview }
    public static var pairingQR: AntigravityNavigationRoute { .pairingSettings }
}

/// Modal sheet presentation state in `AntigravityShellController`.
public enum AntigravityModalSheet: Identifiable, Sendable, Equatable {
    case displayOptions
    case contextMenuPreview(cascadeId: String)
    case createProject
    case automationEdit(automationId: String)
    case permissionsPreset
    case addContext
    case slashMenu
    case modelAndMode
    case permissionGate(stepIndex: Int)
    case askQuestion(stepIndex: Int)
    case modelConfigPicker
    case fileMentionPicker
    case newCascadeSheet
    case conversationOverview
    case sideQuestion
    case swarmBoard(stepIndex: Int)
    case richArtifactViewer(artifactPath: String)
    case fileDiffPreview(filePath: String, stepIndex: Int?)
    case customizationsSettings

    public var id: String {
        switch self {
        case .displayOptions: return "display-options"
        case .contextMenuPreview(let cid): return "context-menu-\(cid)"
        case .createProject: return "create-project"
        case .automationEdit(let aid): return "automation-edit-\(aid)"
        case .permissionsPreset: return "permissions-preset"
        case .addContext: return "add-context"
        case .slashMenu: return "slash-menu"
        case .modelAndMode: return "model-and-mode"
        case .permissionGate(let idx): return "permission-\(idx)"
        case .askQuestion(let idx): return "question-\(idx)"
        case .modelConfigPicker: return "model-picker"
        case .fileMentionPicker: return "file-picker"
        case .newCascadeSheet: return "new-cascade"
        case .conversationOverview: return "conversation-overview"
        case .sideQuestion: return "side-question"
        case .swarmBoard(let idx): return "swarm-board-\(idx)"
        case .richArtifactViewer(let path): return "rich-artifact-\(path)"
        case .fileDiffPreview(let path, let stepIndex): return "file-diff-\(path)-\(stepIndex ?? -1)"
        case .customizationsSettings: return "customizations-settings"
        }
    }
}

/// Central `@Observable` state coordinator for `PocketAntigravity` (v2.1 UE Aligned).
/// Drives all 19 UE screens: Agents Home (`UE01`), Sidebar Drawer (`UE01B`), Display Options (`UE02`),
/// Long-Press & Pin (`UE03`), Create New Project (`UE05`), Automations (`UE06`),
/// Automation Detail (`UE06B`), Automation Edit (`UE06C`), Chat & Composer (`UE07`), Permissions Preset (`UE07B`),
/// Add Context (`UE08`), Slash Menu (`UE08B`), Model & Effort (`UE09`), Structured Multi-Step Question (`UE10`),
/// Implementation Plan Review (`UE11`), Turn Diff Line Review (`UE12`), Live Activity (`UE13`),
/// Rules & Skills (`UE14`), and Settings (`UE15`).
@MainActor
@Observable
public final class AntigravitySessionStore {

    // MARK: - Top-Level Navigation & Sheet State
    public var selectedTab: PrimaryTab = .agents
    public var activeRoute: AntigravityNavigationRoute = .tabRoot
    public var presentedSheet: AntigravityModalSheet? = nil
    public var isSidebarPresented: Bool = false
    public var isGlobalSearchPresented: Bool = false

    public var currentRoute: AntigravityNavigationRoute {
        get { activeRoute }
        set {
            if newValue == .chatAndComposer {
                activeRoute = .cascadeChat(activeCascadeId)
            } else {
                activeRoute = newValue
            }
        }
    }

    // MARK: - Agents Home, Display Options & Search State (`UE01`, `UE01B`, `UE02`, `UE03`)
    public var quickFilter: AgentsQuickFilter = .all
    public var displayOptions: AgentDisplayOptions = AgentDisplayOptions()
    public var isSortPopoverPresented: Bool = false
    public var searchQuery: String = ""
    public var selectedFilterCategory: SessionFilterCategory = .all
    public var selectedWorktreeFilter: String? = nil
    public var isRefreshingSummaries: Bool = false
    public var hydratingCascadeIds: Set<String> = []
    public var settledEmptyTitleCascadeIds: Set<String> = []
    public var contextMenuTargetCascadeId: String = "cas-flaky-settlement"
    public var swipePreviewCascadeId: String = "cas-upgrade-go"

    // MARK: - Hosts, Projects & Create Project State (`UE01`, `UE05`)
    public var hosts: [RemoteHostInstance]
    public var activeHost: RemoteHostInstance
    /// Monotonic revision bumped whenever `projects` or `summaries` mutates so sidebar snapshot
    /// caches stay O(1) to validate and never go stale on in-place pin/title/status changes.
    public private(set) var sidebarSnapshotRevision: UInt64 = 0

    public var projects: [ProjectWorkspace] {
        didSet {
            sidebarSnapshotRevision &+= 1
        }
    }
    public var selectedProjectId: String = "ledger-svc"
    public var newProjectDraft: NewProjectDraft = NewProjectDraft()
    internal var verificationCreatedDirectories: Set<String> = []
    public var availableGitHubRepos: [GitHubRepoItem] = GitHubRepoItem.sampleCatalog
    public var workspaces: [WorkspaceInfo]
    public var selectedWorkspaceUri: String

    // MARK: - Conversations, Automations & Context State (`UE01`, `UE06`, `UE06B`, `UE06C`, `UE08`)
    public internal(set) var cachedActiveSummary: CascadeSummary? = nil
    public var summaries: [CascadeSummary] {
        didSet {
            sidebarSnapshotRevision &+= 1
            refreshCachedActiveSummary()
            recordKnownCloudIds(from: summaries)
            syncSubagentWaitingStepsFromSummaries(summaries)
        }
    }
    public var automations: [AutomationItem]
    public var selectedAutomationId: String = "auto-nightly-audit"
    public var automationPromptDraft: String = ""
    public var isLoadingAutomations: Bool = false
    public var isMutatingAutomation: Bool = false
    public var automationsErrorText: String? = nil
    public var isAutomationsAuthExpired: Bool = false
    public var cloudTriggerAuthState: CloudTriggerAuthState = CloudTriggerAuthState()
    public var isAuthorizingCloudTriggers: Bool = false
    public var isAwaitingCloudTriggerOAuthReturn: Bool = false
    public var pendingCloudTriggerOAuthOptionId: String? = nil
    public var isRenewingTriggerCredentials: Bool = false
    public var cloudTriggerAuthNotice: String? = nil
    public var cloudTriggerAuthNoticeIsError: Bool = false
    @ObservationIgnored internal var cloudTriggerOAuthPollTask: Task<Void, Never>? = nil
    public var contextCandidates: [ContextCandidateItem]
    public var contextSearchQuery: String = ""
    public var selectedContextCategoryFilter: ContextCategory? = nil
    /// Feature-flag override enabling optional side-question entry in slash command popup (false by default in live mode).
    public var includeSideQuestionInSlashMenu: Bool = false

    // MARK: - Active Trajectory & Message List State (`UE07`)
    public var activeCascadeId: String {
        didSet {
            refreshCachedActiveSummary()
            guard !isApplyingPersistedDraftMutation else { return }
            let oldKey = Self.canonicalDraftCascadeKey(oldValue)
            let newKey = Self.canonicalDraftCascadeKey(activeCascadeId)
            guard oldKey != newKey else { return }
            flushPendingComposerDraftPersistence()
            guard pendingDraftConversation == nil else { return }
            withSuppressedDraftPersistence {
                composerDraftText = savedDraft(forCascadeId: activeCascadeId)
            }
        }
    }
    public var stepsByCascadeId: [String: [CascadeStep]] = [:] {
        didSet {
            guard !isApplyingPrecomputedSteps else { return }
            guard !displayItemsCacheByCascadeId.isEmpty else { return }
            let cachedKeys = Array(displayItemsCacheByCascadeId.keys)
            for cid in cachedKeys {
                let newSteps = stepsByCascadeId[cid]
                let oldSteps = oldValue[cid]
                // Fast O(1) structural check before any deep comparison; avoids O(N) main-thread diffs on large histories.
                let definitelyChanged = (newSteps?.count != oldSteps?.count)
                    || (newSteps?.last != oldSteps?.last)
                    || (newSteps?.first?.stepIndex != oldSteps?.first?.stepIndex)
                if definitelyChanged || ((newSteps?.count ?? 0) <= 64 && newSteps != oldSteps) {
                    if let newSteps, !newSteps.isEmpty, !isVerificationMode, newSteps.count > 40 {
                        // Stale-while-revalidating: keep serving cached items so live chats with > 40
                        // steps never flash `displayItems == []` and unmount `ChatTimelineCollectionView`
                        // while off-main projection computes the updated snapshot.
                        scheduleOffMainChatProjection(
                            cascadeId: cid,
                            steps: newSteps,
                            includeEmbedHarvest: false,
                            applyStepsToStore: false
                        )
                    } else {
                        activeDisplayProjectionTasks[cid]?.cancel()
                        activeDisplayProjectionTasks.removeValue(forKey: cid)
                        projectionEpochByCascadeId[cid] = (projectionEpochByCascadeId[cid] ?? 0) &+ 1
                        displayItemsCacheByCascadeId.removeValue(forKey: cid)
                    }
                    displayItemsRevisionByCascadeId[cid] = (displayItemsRevisionByCascadeId[cid] ?? 0) &+ 1
                }
            }
        }
    }
    /// Monotonic revision per cascade bumped whenever precomputed `displayItems` are updated.
    public internal(set) var displayItemsRevisionByCascadeId: [String: UInt64] = [:]
    public var pendingSubagentWaitingStepsByCascadeId: [String: [CascadeStep]] = [:]
    /// Approval interaction keys currently submitting (`"\(cascadeId)|\(step.waitingInteractionKey)"`).
    public var submittingApprovalKeys: Set<String> = []
    /// Most recent approval submission error per interaction key (`"\(cascadeId)|\(step.waitingInteractionKey)"`),
    /// rendered inline beneath the approval card title so users can retry even after leaving and re-entering the chat.
    public var approvalFailureByKey: [String: String] = [:]
    public var expandedThinkingStepIds: Set<String> = []
    public var expandedEvidenceGroupIds: Set<String> = []
    public var expandedStepPlanGroupIds: Set<String> = []
    public var expandedTerminalStepIds: Set<String> = []
    /// Monotonic counter bumped whenever any timeline expand/collapse or step feedback state mutates,
    /// guaranteeing O(1) collision-free invalidation of `ChatTimelineCollectionView`'s render fingerprint.
    public internal(set) var timelineInteractionRevision: UInt64 = 0
    public var isAutoScrollPinnedToBottom: Bool = true
    public var userScrollToBottomNonce: Int = 0
    public var unreadStreamingStepCount: Int = 0

    // MARK: - Composer, Model & Permission State (`UE07`, `UE08`, `UE09`)
    public static let defaultAutomationGuidedPrompt = "Guide me through creating an automated task"
    public var pendingDraftConversation: PendingDraftConversation? = nil
    public var composerWorkflowCommand: String? = nil
    public var homeDraftText: String = "" {
        didSet {
            guard !isApplyingPersistedDraftMutation else { return }
            persistHomeDraftIfNeeded(homeDraftText)
        }
    }
    public var composerDraftText: String = "" {
        didSet {
            guard !isApplyingPersistedDraftMutation else { return }
            persistActiveConversationDraftIfNeeded(composerDraftText)
        }
    }
    @ObservationIgnored public internal(set) var draftsByCascadeId: [String: String] = [:]
    @ObservationIgnored internal var draftCascadeOrder: [String] = []
    @ObservationIgnored internal var isApplyingPersistedDraftMutation: Bool = false
    @ObservationIgnored internal var lastPersistedHomeDraft: String? = nil
    @ObservationIgnored internal var composerDraftPersistDebounceTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var hasPendingComposerDraftPersist: Bool = false
    public var composerAttachments: [ComposerAttachmentChip] = []
    public var stepFeedbackByStepId: [String: MessageFeedbackKind] = [:]
    public var isForkingConversation: Bool = false
    public var forkProgressTarget: ForkConversationTarget? = nil
    public var forkWarningBannerText: String? = nil

    public func dismissForkWarning() {
        forkWarningBannerText = nil
    }

    public func feedbackKind(for step: CascadeStep) -> MessageFeedbackKind? {
        stepFeedbackByStepId[step.id]
    }

    public func canForkStep(
        _ step: CascadeStep,
        isCloudConversation: Bool,
        isStepActivelyStreaming: Bool = false
    ) -> Bool {
        guard !isVerificationMode else { return false }
        guard !activeHostCapabilities.isMethodKnownUnsupported("ForkConversation") else { return false }
        return ForkConversationResult.canForkAssistantStep(
            step,
            isCloudConversation: isCloudConversation,
            isStepActivelyStreaming: isStepActivelyStreaming
        )
    }
    public var selectedModelConfig: CascadeModelConfig
    public var availableModels: [CascadeModelConfig]
    public var availableAgents: [String]
    public var isRefreshingModels: Bool = false
    public var hasLiveModelCatalog: Bool = false
    public var accountPlanDisplayName: String? = nil
    public var isStarterOrFreeTier: Bool = false
    public var upgradeSubscriptionUri: String? = nil
    public var localPermissionPreset: AgentPermissionPreset = .defaultPolicy
    public var remotePermissionPreset: AgentPermissionPreset = .turbo
    public var draftLocalPermissionOverride: AgentPermissionPreset? = nil
    public var draftRemotePermissionOverride: AgentPermissionPreset? = nil
    public var isSyncingPermissions: Bool = false
    public var isUpdatingLocalPermission: Bool = false
    public var isUpdatingRemotePermission: Bool = false
    public var localPermissionSyncedFromHost: Bool = false
    public var remotePermissionSyncedFromHost: Bool = false
    public var syncedPermissionHostName: String? = nil
    public var permissionSyncError: String? = nil
    public var isSlashPopupDismissedManually: Bool = false

    internal static let localPermissionDefaultsKey = "antigravity.ios.permissionPreset.local"
    internal static let remotePermissionDefaultsKey = "antigravity.ios.permissionPreset.remote"
    public static let appearanceModeDefaultsKey = "antigravity.ios.appearanceMode"
    public static let appLanguageDefaultsKey = "antigravity.ios.appLanguage"
    internal static let composerDraftsDefaultsKey = "antigravity.ios.composerDrafts.v1"
    internal static let maxPersistedDraftConversations = 50
    internal static let maxPersistedDraftLength = 16_000
    internal var hasModifiedAppearanceModeInSession: Bool = false
    internal var hasModifiedLanguageInSession: Bool = false
    internal var hasModifiedDisplayOptionsInSession: Bool = false

    internal func recordKnownCloudIds(from items: [CascadeSummary]) {
        for s in items where s.isCloud && !s.cascadeId.isEmpty {
            knownCloudCascadeIds.insert(s.cascadeId)
            knownCloudCascadeIds.insert(AntigravityCloudDetector.bareCascadeIdentifier(s.cascadeId))
        }
    }

    /// Determines accurately whether a conversation summary targets Antigravity Cloud vs a paired local Mac/PC,
    /// without letting a same-name Cloud project or stale Home selection hijack a local workspace.
    public func isSummaryCloudRuntime(_ summary: CascadeSummary) -> Bool {
        let bareId = AntigravityCloudDetector.bareCascadeIdentifier(summary.cascadeId)
        if summary.isCloud || knownCloudCascadeIds.contains(summary.cascadeId) || knownCloudCascadeIds.contains(bareId) {
            return true
        }
        if AntigravityCloudDetector.isCloudWorkspaceURI(summary.workspaceUri, cascadeId: summary.cascadeId) {
            return true
        }
        if summary.workspaceUri.hasPrefix("file://")
            && !AntigravityCloudDetector.isPlaygroundScratchURI(summary.workspaceUri) {
            return false
        }
        if let cpid = summary.cloudProjectId, !cpid.isEmpty,
           let matchedCloud = projects.first(where: { $0.cloudProjectId == cpid || $0.id == cpid }) {
            return matchedCloud.runtime == .cloud
        }
        if !summary.workspaceUri.isEmpty,
           let matchedUri = projects.first(where: {
               $0.workspaceUri.caseInsensitiveCompare(summary.workspaceUri) == .orderedSame
           }) {
            return matchedUri.runtime == .cloud
        }
        if !summary.projectSlug.isEmpty {
            let slugMatches = projects.filter { $0.id == summary.projectSlug || $0.name == summary.projectSlug }
            if slugMatches.count == 1 {
                return slugMatches[0].runtime == .cloud
            }
            return false
        }
        return false
    }

    /// Resolves Cloud vs Local runtime for `cascadeId` even when `summary` has not arrived yet or was evicted.
    public func resolveEffectiveCloudRuntime(for cascadeId: String, summary: CascadeSummary? = nil) -> Bool {
        let effectiveSummary = summary ?? summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        if let effectiveSummary {
            return isSummaryCloudRuntime(effectiveSummary)
        }
        let bareId = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
        if knownCloudCascadeIds.contains(cascadeId) || knownCloudCascadeIds.contains(bareId) {
            return true
        }
        if AntigravityCloudDetector.isCloudWorkspaceURI(selectedWorkspaceUri, cascadeId: cascadeId) {
            return true
        }
        return isHomeSelectedProjectCloud
    }

    /// `true` when the currently selected Home project / host scope targets Antigravity Cloud.
    public var isHomeSelectedProjectCloud: Bool {
        if let proj = selectedProject, !proj.isNoProject {
            return proj.runtime == .cloud
        }
        if selectedHostScope == .antigravityCloud {
            return true
        }
        if case .localHost = selectedHostScope {
            return false
        }
        return selectedWorkspaceUri.hasPrefix("cloud://")
    }

    /// `true` when the active conversation or selected project targets Antigravity Cloud / Remote Agents.
    public var isActiveSessionCloud: Bool {
        if let draft = pendingDraftConversation, activeCascadeId.isEmpty {
            return draft.isCloud
        }
        return resolveEffectiveCloudRuntime(for: activeCascadeId, summary: activeSummary)
    }

    /// Returns the concrete permission preset for the specified runtime (`Auto` is supported on local projects).
    public func permissionPreset(isRemote: Bool) -> AgentPermissionPreset {
        (isRemote ? remotePermissionPreset : localPermissionPreset).resolvedForRuntime(isRemote: isRemote)
    }

    /// Active permission preset for the current session runtime (`Remote Permissions` vs local `Permissions`).
    public var activePermissionPreset: AgentPermissionPreset {
        get { permissionPreset(isRemote: isActiveSessionCloud) }
        set { setActivePermissionPreset(newValue) }
    }

    public func setActivePermissionPreset(_ preset: AgentPermissionPreset, isRemoteOverride: Bool? = nil) {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        if !activeCascadeId.isEmpty && isRemote == isActiveSessionCloud {
            conversationPermissionPresets.removeValue(forKey: activeCascadeId)
        }
        if isRemote {
            remotePermissionPreset = resolved
            if !isVerificationMode {
                preferencesStore.set(resolved.rawValue, forKey: Self.remotePermissionDefaultsKey)
            }
        } else {
            localPermissionPreset = resolved
            appearancePreferences.globalPermissionPreset = resolved
            appearancePreferences.terminalSandboxEnabled = resolved.usesTerminalSandbox
            if !isVerificationMode {
                preferencesStore.set(resolved.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
        }
    }

    // MARK: - Structured Multi-Step Question State (`UE10`)
    public var questionSteps: [StructuredQuestionStepItem]
    public var activeQuestionStepIndex: Int = 1
    public var questionFreeformReplyDraft: String = ""

    // MARK: - Implementation Plan Review State (`UE11`)
    public var safeAutoAcceptEnabled: Bool
    public var activeTurnGrants: Set<String> = ["ReadOnlyWorkspace", "verification/*"]
    public var activeArtifacts: [ArtifactSnapshot]
    public var selectedArtifactPath: String = "/brain/implementation_plan.md"
    @ObservationIgnored public var resolvedEmbedCache: [String: ResolvedEmbedResource] = [:]
    public var planChanges: [PlanProposedFileChange]
    public var planComments: [PlanInlineComment]

    // MARK: - Multi-Turn Line-Level Diff Review State (`UE12`)
    public var activeTurnDiffs: [FilePatchDiff]
    public var isLoadingTurnDiffs: Bool = false
    /// Why the last live turn-diff load failed (cleared on the next attempt); `activeTurnDiffs` may still hold a fallback.
    public var turnDiffLoadFailure: DiffLoadFailure? = nil
    public var pendingSelectedDiffFilePath: String? = nil
    public var selectedDiffTurn: Int = 3
    public var selectedDiffFileIndex: Int = 0
    public var selectedDiffLineNumber: Int? = 29
    public var activeLineCommentDraft: String
    public var diffComments: [DiffLineComment] = []
    public var lastDispatchedInteraction: CascadeUserInteractionPayload? = nil

    // MARK: - Antigravity 2.0 (v2.33) State: Quota, Permissions, Overview, /btw, Voice, Git VCS, Customizations & Appearance
    public var usageQuota: ModelUsageQuota = ModelUsageQuota(
        geminiWeeklyRemaining: 0.86,
        geminiFiveHourRemaining: 0.94,
        partnerWeeklyRemaining: 0.72,
        partnerFiveHourRemaining: 0.81,
        aiCreditOveragesEnabled: false,
        planDisplayName: "Google AI Ultra",
        geminiWeeklyResetLabel: "6d 16h",
        geminiFiveHourResetLabel: "2h 4m",
        partnerWeeklyResetLabel: "6d 21h",
        partnerFiveHourResetLabel: "2h 47m"
    )
    public var conversationPermissionPresets: [String: AgentPermissionPreset] = [:]
    public var permissionRules: [PermissionRuleEntry] = [
        PermissionRuleEntry(list: .allow, action: .readFile, target: "workspace/**"),
        PermissionRuleEntry(list: .ask, action: .command, target: "git push*"),
        PermissionRuleEntry(list: .deny, action: .readFile, target: "~/.ssh/**")
    ]
    public var conversationOverview: ConversationOverviewSnapshot = ConversationOverviewSnapshot()
    public var resolvedPullRequestsByKey: [String: GitHubPullRequestInfo] = [:]
    internal var externallyOpenedPullRequestKeys: Set<String> = []
    public var sideQuestionThread: SideQuestionThread = SideQuestionThread()
    public var queuedMessages: [QueuedMessageItem] = []
    public var customizations: CustomizationsCatalog = CustomizationsCatalog.empty
    public var customizationsLoadPhase: CustomizationsLoadPhase = .idle
    public var customizationsErrorMessage: String? = nil
    public var customizationsHostName: String? = nil
    public var customizationsScopeKey: String? = nil
    public var customizationsPresentationScope: CustomizationsPresentationScope = .global
    public var isRefreshingCustomizations: Bool = false
    /// True once `customizations` has been hydrated from a real host fetch
    /// (prevents offline ESDD fixture skills from polluting live hosts' `/` slash menu).
    public var hasLiveCustomizationsCatalog: Bool = false
    /// Live Desktop slash commands fetched from upstream `GetSlashCommands`, `GetAllWorkflows`,
    /// and `ListMcpPrompts` (`nil` until hydrated or when offline / Cloud).
    public var liveSlashCommands: [SlashCommandItem]? = nil
    internal var lastSlashCommandsFetchDate: Date? = nil
    internal var lastSlashCommandsScopeKey: String? = nil
    public var appearancePreferences: AppAppearancePreferences = AppAppearancePreferences()
    public var diffCompareMode: DiffCompareMode = .turn
    public var gitCommitDraft: GitCommitDraft = GitCommitDraft()
    public var lastCommitResult: GitCommitResult? = nil
    public var imageRegionComments: [ImageRegionComment] = []
    public var isScheduledFilterActive: Bool = false
    public var remoteSearchResults: [CascadeSummary] = []
    public var isSearchingAllConversations: Bool = false
    public var manuallyCancelledCascadeIds: Set<String> = []
    public var locallyCreatedEmptyCascadeIds: Set<String> = []
    public var lastNotificationEvent: (id: String, title: String, body: String, cascadeId: String)? = nil
    /// Direct callback fired synchronously on `MainActor` for every eligible status-transition
    /// notification (works both in foreground and during iOS background grace-window polling
    /// without dropping sibling transitions in the same batch).
    public var onLocalNotificationEvent: (@MainActor (LocalNotificationEvent) -> Void)? = nil
    /// Direct callback fired synchronously on `MainActor` when the user dispatches a message or
    /// starts an agent task, allowing `NotificationCoordinator` to request notification permission
    /// contextually instead of interrupting cold launch.
    public var onUserTaskDispatched: (@MainActor () -> Void)? = nil

    internal func notifyUserTaskDispatched() {
        guard !isVerificationMode, !isInteractiveDemoMode else { return }
        guard hasPairedBackend || isLiveBackendConnected else { return }
        onUserTaskDispatched?()
    }
    /// Tracks whether the iOS app scene is currently active in the foreground so alerts for the
    /// open chat are suppressed only while actively viewed on screen.
    public var isAppInForeground: Bool = true
    internal var lastNotifiedAlertSignatureByCascadeId: [String: String] = [:]

    // MARK: - Live Backend Connectivity & Auth State
    public var isVerificationMode: Bool = false
    public var isInteractiveDemoMode: Bool = false
    public var isInitialSessionCheckComplete: Bool = false
    public var hasPairedBackend: Bool = false
    public var isLiveBackendConnected: Bool = false
    /// Whether Antigravity Cloud (`aicode.clients6.google.com` Direct OnePlatform) is reachable,
    /// decoupled from local Mac Cloud Relay instance reachability (`isLiveBackendConnected`).
    public var isCloudOnline: Bool = false
    public var isConnectingToBackend: Bool = false
    public var connectionStatusText: String = "Not Connected"
    public var connectionErrorText: String? = nil
    public var lastPingLatencyMs: Int? = nil
    public var availableRelayInstances: [RelayInstanceInfo] = []
    public var isRefreshingRelayHosts: Bool = false
    public var activeAuthUser: String = "0"
    public var userDisplayName: String? = nil
    public var lastScannedRelayURL: String = ""

    /// Whether at least one paired local Desktop host is currently online.
    public var hasAnyOnlineLocalHost: Bool {
        guard hasPairedBackend, isDeviceNetworkReachable else { return false }
        if activeHost.channel == .cloudRelay {
            guard !isCloudReauthRequired else { return false }
            return availableRelayInstances.contains(where: \.status.isReachable)
                || (isLiveBackendConnected && activeHost.isOnline)
        }
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// Whether Antigravity Cloud is online via Direct OnePlatform while all local Desktop hosts are offline.
    public var isCloudOnlyConnected: Bool {
        hasPairedBackend
            && isDeviceNetworkReachable
            && activeHost.channel == .cloudRelay
            && isCloudOnline
            && !isCloudReauthRequired
            && !hasAnyOnlineLocalHost
    }

    /// True once at least one Cloud sync pass has completed in this session (so switching to Cloud
    /// with zero named Cloud projects shows `"No Project"` cleanly instead of flashing `"Loading..."`).
    public var hasCompletedCloudSync: Bool {
        lastCloudActiveSyncAt > .distantPast || (isCloudOnline && lastFullSyncAt > .distantPast)
    }

    /// Resolved greeting display name: uses the deterministic `"Alex"` fixture ONLY in offline
    /// ESDD verification mode; live mode uses the real user's name from `GetUserStatus` (or `nil`
    /// for a clean nameless greeting).
    public var homeGreetingDisplayName: String? {
        if isVerificationMode && !hasPairedBackend && !isLiveBackendConnected {
            return UserGreetingFormatter.formatGreetingName(userDisplayName) ?? "Alex"
        }
        return UserGreetingFormatter.formatGreetingName(userDisplayName)
    }

    public var homeHeroGreetingText: String {
        UserGreetingFormatter.homeHeroGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }

    public var homeHeroSubtitleText: String {
        UserGreetingFormatter.homeHeroSubtitle(
            language: appearancePreferences.language
        )
    }

    public var homeAddContextBackdropGreetingText: String {
        UserGreetingFormatter.addContextBackdropGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }

    public var homeCompactBackdropGreetingText: String {
        UserGreetingFormatter.compactBackdropGreeting(
            displayName: homeGreetingDisplayName,
            language: appearancePreferences.language
        )
    }
    public typealias FailedSendSnapshot = PersistedFailedSendRecord

    public static let defaultOutboxBackoffDelaysSeconds: [TimeInterval] = [2.0, 5.0, 12.0, 25.0]
    public static let maxOutboxAutoRetries: Int = 4
    public static let staleOutboxTTLSeconds: TimeInterval = 120.0

    public var isLoadingSteps: Bool = false
    public var isSyncingLatestSteps: Bool = false
    /// Cascade identifier currently running an active (non-sleeping) foreground step sync.
    public var inFlightStepSyncCascadeId: String? = nil
    public var stepLoadErrorText: String? = nil
    public var lastFailedSendByCascadeId: [String: FailedSendSnapshot] = [:]
    public var retryingOutboxByCascadeId: [String: KmpOutboxRetryInfo] = [:]
    public var activeFailedSend: FailedSendSnapshot? {
        lastFailedSendByCascadeId[activeCascadeId]
    }
    public var activeRetryingOutbox: KmpOutboxRetryInfo? {
        retryingOutboxByCascadeId[activeCascadeId]
    }
    public func hasFailedSend(for cascadeId: String) -> Bool {
        lastFailedSendByCascadeId[cascadeId] != nil
    }
    public func isRetryingSend(for cascadeId: String) -> Bool {
        retryingOutboxByCascadeId[cascadeId] != nil
    }
    public var cloudAgentWarmingUp: Bool = false
    public var connectionLifecyclePhase: ConnectionLifecyclePhase = .disconnected
    public var isDeviceNetworkReachable: Bool = true
    public var isNetworkingSuspended: Bool = false
    public var recentConnectionDiagnostics: [ConnectionDiagnosticEvent] = []
    internal var isSwiftSummaryStreamInShortPollingFallback: Bool = false
    internal var consecutiveSwiftSummaryStreamErrors: Int = 0
    internal var nextSwiftSummaryStreamRetryAt: Date = .distantPast
    internal var pendingBackgroundSuspensionTask: Task<Void, Never>? = nil
    internal var shortBackgroundGraceSeconds: TimeInterval = ConnectionPowerPolicy.shortBackgroundGraceSeconds
    internal var softOfflineConfirmDelaySeconds: TimeInterval = ConnectionPowerPolicy.softOfflineRecheckDelaySeconds
    internal var networkHandoffSettleSeconds: TimeInterval = ConnectionPowerPolicy.networkHandoffSettleSeconds
    internal var lastPassiveOfflineRecoveryAttemptAt: Date = .distantPast
    /// Cascade IDs whose fetched/preloaded steps confirmed an unresolved `.waiting`/`.blocked` step
    /// at the tail of the latest turn, protecting their `.waiting` badge from being clobbered by a
    /// stale remote `CASCADE_RUN_STATUS_IDLE` summary at equal `stepCount`.
    internal var stepConfirmedWaitingCascadeIds: Set<String> = []

    /// `true` when the summary push stream degraded after repeated weak-network failures and
    /// unary HTTP short-polling fallback is actively keeping conversations synchronized.
    public var isUsingShortPollingFallback: Bool {
        if let kmpEngine {
            return kmpEngine.isUsingShortPollingFallback
        }
        return isSwiftSummaryStreamInShortPollingFallback
    }
    public var reconnectAttemptCount: Int = 0
    public var nextReconnectAt: Date? = nil
    public var pendingOutboxCount: Int = 0
    public var selectedHostScope: AgentsHostFilterScope = .allHosts
    public var isSwitchingHost: Bool = false
    public var refreshingHostScopeKeys: Set<String> = []
    public var hostCapabilitiesByKey: [String: HostCapabilityProfile] = [:]
    public var compatibilityNoticeText: String? = nil {
        didSet {
            if let text = compatibilityNoticeText,
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                compatibilityNoticeRevision &+= 1
            }
        }
    }
    public private(set) var compatibilityNoticeRevision: UInt64 = 0
    public var isCloudReauthRequired: Bool = false
    public var isPresentingCloudReauthSheet: Bool = false
    public var shouldClearCookiesOnNextCloudReauth: Bool = false

    /// Whether the Home screen should display the amber Google Sign-In expired banner.
    /// Hidden while a connection handshake or host switch is actively in progress so returning from
    /// `CloudRelaySignInSheet` (or restoring a session) never flashes a stale expired prompt under a spinner.
    public var shouldShowHomeCloudReauthBanner: Bool {
        let usesLiveData = !isVerificationMode || hasPairedBackend || isLiveBackendConnected
        guard usesLiveData,
              activeHost.channel == .cloudRelay,
              !isConnectingToBackend,
              !isSwitchingHost,
              connectionLifecyclePhase != .connecting else {
            return false
        }
        return isCloudReauthRequired
            || connectionStatusText.contains("Expired")
            || (connectionErrorText?.lowercased().contains("unauthorized") ?? false)
            || (connectionErrorText?.lowercased().contains("sign-in required") ?? false)
    }

    /// Runtime-discovered compatibility profile for the currently active host.
    public var activeHostCapabilities: HostCapabilityProfile {
        let candidateKeys: [String] = {
            var keys: [String] = []
            if !activeHost.instanceId.isEmpty {
                keys.append(activeHost.instanceId)
            }
            if activeHost.channel == .directHost, let host = activeHost.endpointURL.host {
                if let port = activeHost.endpointURL.port {
                    keys.append("direct:\(host):\(port)")
                }
                keys.append("direct:\(host)")
            }
            return keys
        }()
        for key in candidateKeys {
            if let profile = hostCapabilitiesByKey[key] {
                return profile
            }
        }
        return HostCapabilityProfile(
            hostKey: candidateKeys.first ?? "default",
            reportedVersion: activeHost.version
        )
    }

    /// Returns `false` once runtime discovery has confirmed the active live Desktop host does not support `capability`.
    /// Always returns `true` during offline / ESDD verification mode or before negative proof is observed.
    public func isCapabilitySupportedOnActiveHost(_ capability: HostCapability) -> Bool {
        guard !isVerificationMode, (hasPairedBackend || isLiveBackendConnected) else {
            return true
        }
        return activeHostCapabilities.supportState(for: capability) != .unsupported
    }

    public func presentCompatibilityNotice(_ message: String) {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        compatibilityNoticeText = trimmed
    }

    public func dismissCompatibilityNotice(matchingRevision: UInt64? = nil) {
        if let matchingRevision, compatibilityNoticeRevision != matchingRevision {
            return
        }
        compatibilityNoticeText = nil
    }

    public func refreshHostCapabilitiesFromClient() async {
        guard let client = rpcClient else { return }
        let snapshot = await client.allCapabilityProfiles()
        for (key, profile) in snapshot {
            hostCapabilitiesByKey[key] = profile
        }
        var activeProfile = await client.capabilityProfile()
        if activeProfile.reportedVersion == nil,
           let knownVer = HostCapabilityProfile.normalizedVersionString(activeHost.version) {
            activeProfile.reportedVersion = knownVer
        }
        hostCapabilitiesByKey[activeProfile.hostKey] = activeProfile
        if !activeHost.instanceId.isEmpty {
            hostCapabilitiesByKey[activeHost.instanceId] = activeProfile
        }
        if let version = activeProfile.reportedVersion, !version.isEmpty, activeHost.version != version {
            activeHost.version = version
            if let idx = hosts.firstIndex(where: { $0.instanceId == activeHost.instanceId }) {
                hosts[idx].version = version
            }
        }
    }

    /// True when operating against a real paired live host (always `false` in `--ui-verify` ESDD mode).
    public var isLiveBackendActive: Bool {
        !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
    }

    internal func handleLiveCapabilityWriteError(
        _ error: Error,
        capability: HostCapability,
        fallbackActionLabel: String
    ) async {
        await refreshHostCapabilitiesFromClient()
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            markLocalHostOffline(
                instanceUuid: activeHost.instanceId,
                hostname: activeHost.hostname,
                error: error
            )
        }
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            presentCompatibilityNotice(activeHostCapabilities.userFacingUnsupportedMessage(for: capability))
        } else {
            let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            presentCompatibilityNotice("\(fallbackActionLabel) failed: \(formatted)")
        }
    }

    /// Standardized live-backend write transaction template eliminating ad-hoc `try?` fake successes.
    /// - Executes `optimistic()` immediately on `@MainActor`.
    /// - In offline/ESDD verification mode (`!isLiveBackendActive`), returns `offlineResult()` without network I/O.
    /// - Against a live host, dispatches `remote(client)`; on error, runs `rollback()` and posts an honest
    ///   compatibility or failure notice via `handleLiveCapabilityWriteError`.
    @discardableResult
    public func performLiveCapabilityWrite<ResultValue: Sendable>(
        capability: HostCapability,
        actionLabel: String,
        optimistic: () -> Void = {},
        offlineResult: () -> ResultValue? = { nil },
        remote: @escaping @Sendable (AntigravityRPCClient) async throws -> ResultValue,
        onSuccess: (ResultValue) -> Void = { _ in },
        rollback: () -> Void = {}
    ) async -> ResultValue? {
        optimistic()
        guard isLiveBackendActive, let client = rpcClient else {
            let value = offlineResult()
            if let value { onSuccess(value) }
            return value
        }
        do {
            let value = try await remote(client)
            await refreshHostCapabilitiesFromClient()
            onSuccess(value)
            return value
        } catch {
            rollback()
            await handleLiveCapabilityWriteError(
                error,
                capability: capability,
                fallbackActionLabel: actionLabel
            )
            return nil
        }
    }

    // MARK: - Dependencies
    internal static let selectedHostScopeDefaultsKey = "antigravity.ios.selectedHostScope.v1"
    internal static let selectedProjectByScopeDefaultsKey = "antigravity.ios.selectedProjectByScope.v1"
    internal static let pairedHostLaunchHintDefaultsKey = "antigravity.ios.pairedHostLaunchHint.v1"
    internal static let userDisplayNameDefaultsKey = "antigravity.userDisplayName.v1"
    internal struct PendingPinOverride: Sendable {
        let isPinned: Bool
        let expiresAt: Date
    }

    internal struct PendingUnreadOverride: Sendable {
        let isUnread: Bool
        let expiresAt: Date
    }

    internal let projectionStore: LocalProjectionStore
    internal let secretStore: any SecretStore
    internal let networkMonitor: any NetworkReachabilityMonitoring
    internal let powerStateProvider: any PowerStateProviding
    internal let preferencesStore: any KeyValuePreferencesStore
    public var kmpEngine: (any AntigravityKmpEnginePort)? {
        didSet {
            kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
        }
    }
    public var isUsingKmpEngine: Bool { kmpEngine != nil }
    @ObservationIgnored public var liveCookieReader: (@Sendable (String) async -> String?)? = nil
    @ObservationIgnored public var liveCookieSetter: (@Sendable (String, [String]) async -> Void)? = nil
    @ObservationIgnored public var liveCookieSeeder: (@Sendable (String, String) async -> Void)? = nil
    @ObservationIgnored public var liveCookieCleaner: (@Sendable () async -> Void)? = nil
    @ObservationIgnored public var liveSessionRenewer: (@Sendable (String, String) async -> CloudRelaySilentRenewalOutcome?)? = nil
    @ObservationIgnored internal var lastProactiveCloudRenewalCheckAt: Date = .distantPast
    internal var pendingPinOverrideByCascadeId: [String: PendingPinOverride] = [:]
    internal var pendingUnreadOverrideByCascadeId: [String: PendingUnreadOverride] = [:]
    internal var kmpSummaryStreamTask: Task<Void, Never>? = nil
    internal var kmpLiveChatStreamTask: Task<Void, Never>? = nil
    internal var kmpConnectionStateTask: Task<Void, Never>? = nil
    internal var kmpChatDeliveryStateTask: Task<Void, Never>? = nil
    internal var kmpTrackedFailedSendCascadeIds: Set<String> = []
    internal var kmpPendingOutboxCount: Int = 0
    internal var liveStepPersistDebounceTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var liveStepPersistInFlightTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var liveStepPersistGenerationByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored internal var lastStepsPersistedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var lastPersistedStepCountByCascadeId: [String: Int] = [:]
    internal var rpcClient: AntigravityRPCClient?
    internal var isOptimisticInitialPairing: Bool = false
    internal var localSummaryStreamTasks: [String: Task<Void, Never>] = [:]
    internal var cloudSummaryStreamTask: Task<Void, Never>? = nil
    internal var hasReceivedLocalStreamEvent: Bool = false
    internal var hasReceivedCloudStreamEvent: Bool = false
    internal var summaryPollingTask: Task<Void, Never>? = nil
    internal var stepPollingTask: Task<Void, Never>? = nil {
        didSet {
            if stepPollingTask == nil, inFlightStepSyncCascadeId != nil {
                inFlightStepSyncCascadeId = nil
            }
        }
    }
    @ObservationIgnored internal var conversationPreloadTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var conversationPreloadQueue: [String] = []
    @ObservationIgnored internal var preloadAttemptedAtByCascadeId: [String: Date] = [:]
    @ObservationIgnored internal var preloadPersistDebounceTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var pendingPersistHostKeys: Set<String> = []
    internal var hostSwitchTask: Task<Void, Never>? = nil
    internal var hostSwitchGeneration: UInt64 = 0
    internal var inFlightHostRefreshTasks: [String: Task<Bool, Never>] = [:]
    internal var activeRefreshCount: Int = 0
    internal var locallyViewedAtByCascadeId: [String: Date] = [:]
    internal var optimisticActiveUntilByCascadeId: [String: Date] = [:]
    internal var recentlyCreatedCascadeExpiryById: [String: Date] = [:]
    internal var knownCloudCascadeIds: Set<String> = []
    internal var selectedProjectIsFallback: Bool = false
    @ObservationIgnored internal var migratedCascadeIdByDraftId: [String: String] = [:]

    /// Returns `true` when an existing local summary should be preserved across summary refreshes
    /// or initial handshakes even if the server's `GetAllCascadeTrajectories` index has not caught up yet
    /// (e.g. optimistic `cas-*` drafts, freshly materialized Cloud UUIDs, active viewed chats, or failed sends).
    internal func shouldPreserveLocalSummaryDuringRefresh(_ summary: CascadeSummary, now: Date = Date()) -> Bool {
        let cid = summary.cascadeId
        guard !cid.isEmpty, !Self.esddFixtureCascadeIds.contains(cid) else { return false }
        if cid.hasPrefix("cas-") { return true }
        if let expiry = recentlyCreatedCascadeExpiryById[cid], expiry > now { return true }
        if let optimisticUntil = optimisticActiveUntilByCascadeId[cid], optimisticUntil > now { return true }
        if lastFailedSendByCascadeId[cid] != nil { return true }
        if retryingOutboxByCascadeId[cid] != nil { return true }
        if !activeCascadeId.isEmpty,
           AntigravityCloudDetector.matchesCascadeIdentifier(cid, activeCascadeId),
           case .cascadeChat(let routeCid) = activeRoute,
           AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId) {
            return true
        }
        return false
    }
    internal var consecutiveSyncFailures: Int = 0
    internal var backgroundPollCounter: Int = 0
    internal var lastAutomationsSyncAt: Date? = nil
    internal var syncedConfigCascadeIds: Set<String> = []
    internal var stepSyncGeneration: UInt64 = 0
    @ObservationIgnored internal let projectionEngine = SessionProjectionEngine()
    @ObservationIgnored internal var displayItemsCacheByCascadeId: [String: [CascadeDisplayItem]] = [:]
    @ObservationIgnored internal var projectionEpochByCascadeId: [String: UInt64] = [:]
    @ObservationIgnored internal var activeDisplayProjectionTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored internal var isApplyingPrecomputedSteps: Bool = false

    /// Schedules off-main canonicalization, `buildDisplayItems`, and embed harvesting via `SessionProjectionEngine`,
    /// publishing the immutable snapshot back on `@MainActor` only if no newer epoch has superseded it.
    internal func scheduleOffMainChatProjection(
        cascadeId: String,
        steps: [CascadeStep],
        includeEmbedHarvest: Bool = true,
        applyStepsToStore: Bool = true
    ) {
        guard !cascadeId.isEmpty else { return }
        let nextEpoch = (projectionEpochByCascadeId[cascadeId] ?? 0) &+ 1
        projectionEpochByCascadeId[cascadeId] = nextEpoch
        activeDisplayProjectionTasks[cascadeId]?.cancel()
        let engine = projectionEngine
        activeDisplayProjectionTasks[cascadeId] = Task(priority: .userInitiated) { [weak self] in
            guard let projection = await engine.buildChatProjection(
                cascadeId: cascadeId,
                steps: steps,
                epoch: nextEpoch,
                includeEmbedHarvest: includeEmbedHarvest
            ) else {
                return
            }
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self else { return }
                guard self.projectionEpochByCascadeId[cascadeId] == nextEpoch else { return }
                self.displayItemsCacheByCascadeId[cascadeId] = projection.displayItems
                if applyStepsToStore {
                    self.isApplyingPrecomputedSteps = true
                    self.stepsByCascadeId[cascadeId] = projection.canonicalSteps
                    self.isApplyingPrecomputedSteps = false
                }
                for embed in projection.harvestedEmbeds {
                    if self.resolvedEmbedCache[embed.normalizedPath]?.textContent != embed.textContent {
                        self.storeResolvedEmbedInCache(embed)
                    }
                }
                self.displayItemsRevisionByCascadeId[cascadeId] = (self.displayItemsRevisionByCascadeId[cascadeId] ?? 0) &+ 1
                self.activeDisplayProjectionTasks.removeValue(forKey: cascadeId)
            }
        }
    }
    @ObservationIgnored internal var activeStepSyncCascadeId: String? = nil
    @ObservationIgnored internal var activeStepSyncPollsUntilIdle: Bool = false
    @ObservationIgnored internal var activeForegroundStepSyncCount: Int = 0
    @ObservationIgnored internal var isSleepingBetweenStepPolls: Bool = false
    @ObservationIgnored internal var pendingStreamResyncCascadeId: String? = nil
    @ObservationIgnored internal var pendingPrioritizedRefreshCascadeId: String? = nil
    @ObservationIgnored internal var inFlightPreloadTasksByCascadeId: [String: Task<[CascadeStep], Never>] = [:]
    internal struct PendingOptimisticUserTurn: Sendable {
        var id: String
        var baselineMaxStepIndex: Int
        var normalizedPrompt: String
        var isBrandNewSession: Bool
        var step: CascadeStep
        var expiresAt: Date
    }

    @ObservationIgnored internal var syncedStepsMarkerByCascadeId: [String: (stepCount: Int, updatedAt: Date)] = [:]
    @ObservationIgnored internal var stepCacheValidatedAtByCascadeId: [String: Date] = [:]
    internal var stepCacheSoftTtlSeconds: TimeInterval = 120.0
    @ObservationIgnored internal var pendingOptimisticTurnsByCascadeId: [String: [PendingOptimisticUserTurn]] = [:]
    @ObservationIgnored internal var confirmedServerStepsByCascadeId: [String: [CascadeStep]] = [:]
    @ObservationIgnored internal var inFlightSwiftOutboxIds: Set<UUID> = []
    @ObservationIgnored internal var kmpDeltaOffsetIgnoredHosts: Set<String> = []
    internal var lastNetworkStatus: NetworkReachabilityStatus? = nil
    internal var isNetworkExpensiveOrConstrained: Bool = false
    internal var lastBackendActivityAt: Date = .distantPast
    internal var lastRelayTopologyProbeAt: Date = .distantPast
    internal var lastFullSyncAt: Date = .distantPast
    internal var lastCloudActiveSyncAt: Date = .distantPast
    internal var lastBackgroundedAt: Date? = nil
    internal var briefBackgroundResumeWindowSeconds: TimeInterval = 25.0
    internal var briefResumeSkipFullSyncSeconds: TimeInterval = 30.0
    internal var hasIncompleteSummarySync: Bool = false
    internal var lastStreamReopenAttemptAt: Date = .distantPast
    internal var isReplayingOutbox: Bool = false
    @ObservationIgnored internal var outboxAutoReplayTask: Task<Void, Never>? = nil
    @ObservationIgnored internal var outboxBackoffDelaysSecondsForTesting: [TimeInterval]? = nil
    internal var lowPowerModeOverrideForTesting: Bool? = nil
    internal var hostRefreshExecutorOverrideForTesting: ((AgentsHostFilterScope) async throws -> ScopedWorkspaceSyncResult)? = nil

    internal var summaryStreamGeneration: UInt64 = 0

    internal func hasPendingOptimisticUserTurn(for cascadeId: String) -> Bool {
        !(pendingOptimisticTurnsByCascadeId[cascadeId]?.isEmpty ?? true)
    }

    /// Returns only server-confirmed steps for `cascadeId`, strictly excluding locally synthesized
    /// unconfirmed optimistic `USER_INPUT` turns and outbox-queued placeholders so streaming
    /// `StreamAgentStateUpdates` and incremental delta catch-up never poison `stepsByIndex`
    /// with phantom optimistic bubbles across sparse `PROD_UI` indices.
    internal func confirmedServerSteps(for cascadeId: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        if let confirmed = confirmedServerStepsByCascadeId[cascadeId] {
            return confirmed
        }
        let current = stepsByCascadeId[cascadeId] ?? []
        guard !current.isEmpty else { return [] }
        let pending = pendingOptimisticTurnsByCascadeId[cascadeId] ?? []
        guard !pending.isEmpty else {
            return current.filter { !$0.isQueuedInOutbox }
        }
        let minBaseline = pending.map(\.baselineMaxStepIndex).min() ?? -1
        let pendingPrompts = Set(pending.map(\.normalizedPrompt))
        return current.filter { step in
            if step.isQueuedInOutbox { return false }
            if step.type == .userInput,
               step.stepIndex > minBaseline,
               pendingPrompts.contains(Self.normalizeOptimisticPrompt(step.userInput)) {
                return false
            }
            return true
        }
    }

    nonisolated internal static func mergeConfirmedServerPrefix(
        existingConfirmed: [CascadeStep],
        incoming: [CascadeStep]
    ) -> [CascadeStep] {
        guard !incoming.isEmpty else { return existingConfirmed }
        guard !existingConfirmed.isEmpty,
              let firstIncomingIdx = incoming.first?.stepIndex,
              let firstExistingIdx = existingConfirmed.first?.stepIndex,
              firstIncomingIdx > 0,
              firstExistingIdx < firstIncomingIdx else {
            return incoming
        }
        var byIdx: [Int: CascadeStep] = [:]
        byIdx.reserveCapacity(existingConfirmed.count + incoming.count)
        for step in existingConfirmed where step.stepIndex < firstIncomingIdx {
            byIdx[step.stepIndex] = step
        }
        for step in incoming {
            byIdx[step.stepIndex] = step
        }
        return byIdx.values.sorted { $0.stepIndex < $1.stepIndex }
    }

    internal func hasConfirmedMatchingUserInput(
        cascadeId: String,
        baselineMaxStepIndex: Int,
        normalizedPrompt: String
    ) -> Bool {
        let confirmed = confirmedServerSteps(for: cascadeId)
        return confirmed.contains { step in
            step.stepIndex > baselineMaxStepIndex
                && step.type == .userInput
                && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: normalizedPrompt)
        }
    }

    nonisolated internal static func normalizeOptimisticPrompt(_ text: String?) -> String {
        guard let text else { return "" }
        return text
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    nonisolated internal static func optimisticPromptMatchesRemote(_ remoteInput: String?, normalizedOptimistic: String) -> Bool {
        if normalizedOptimistic.isEmpty {
            return !(remoteInput?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        let remoteNorm = normalizeOptimisticPrompt(remoteInput)
        guard !remoteNorm.isEmpty else { return false }
        return remoteNorm == normalizedOptimistic || remoteNorm.contains(normalizedOptimistic)
    }

    /// Returns the step indices of unconfirmed local optimistic user turns currently present in
    /// `stepsByCascadeId[cascadeId]` so they never supersede an active server `WAITING` approval gate.
    public func unconfirmedOptimisticStepIndices(for cascadeId: String) -> Set<Int> {
        let cid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        guard !cid.isEmpty,
              let pending = pendingOptimisticTurnsByCascadeId[cid],
              !pending.isEmpty else {
            return []
        }
        var indices = Set<Int>()
        for turn in pending {
            indices.insert(turn.step.stepIndex)
        }
        for step in stepsByCascadeId[cid] ?? [] where step.type == .userInput {
            if pending.contains(where: { turn in
                turn.step.stepIndex == step.stepIndex
                    || (step.stepIndex > turn.baselineMaxStepIndex
                        && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: turn.normalizedPrompt))
            }) {
                indices.insert(step.stepIndex)
            }
        }
        return indices
    }

    /// Returns `true` when `step` is an optimistic locally appended user message that has not yet
    /// been confirmed on the server (so its local `stepIndex` may exceed the server trajectory length).
    public func isPendingOptimisticStep(_ step: CascadeStep) -> Bool {
        guard step.type == .userInput else { return false }
        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        guard !cid.isEmpty,
              let pending = pendingOptimisticTurnsByCascadeId[cid],
              !pending.isEmpty else {
            return false
        }
        return pending.contains { turn in
            turn.step.stepIndex == step.stepIndex
                || (step.stepIndex > turn.baselineMaxStepIndex
                    && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: turn.normalizedPrompt))
        }
    }

    /// Returns `true` when a user step is eligible for the Revert ("Confirm Undo") action.
    /// Blocks unconfirmed optimistic turns so tapping Undo immediately after sending never hits
    /// `GetRevertPreview` / `RevertToCascadeStep` with an out-of-bounds local `stepIndex`.
    public func isStepRevertible(
        _ step: CascadeStep,
        isCloudConversation: Bool
    ) -> Bool {
        guard RevertPreviewResult.canRevertUserStep(step, isCloudConversation: isCloudConversation) else {
            return false
        }
        return !isPendingOptimisticStep(step)
    }

    /// Mirrors KMP `CascadeChatDomainStore.hasActiveOrPendingSteps`: only a trailing active step counts
    /// as running, so a stale mid-history `IN_PROGRESS` step never extends the Steer keep window.
    nonisolated internal static func hasActiveOrPendingSteps(_ steps: [CascadeStep]) -> Bool {
        CascadeStep.hasActiveTrailingStep(in: steps)
            || steps.contains {
                $0.status == .waiting
                    || $0.status == .blocked
                    || $0.isQueuedInOutbox
            }
    }

    /// Preserves locally sent optimistic `USER_INPUT` turns whenever a remote step fetch or initial
    /// `StreamAgentStateUpdates` snapshot returns pre-turn historical steps (`stepIndex <= baselineMaxStepIndex`)
    /// before the server commits the newly dispatched user message. Once the server snapshot includes
    /// the new user turn, retires the optimistic entry so zero duplicate bubbles ever appear.
    internal func mergeRemoteStepsPreservingOptimisticTurn(
        cascadeId: String,
        remoteSteps: [CascadeStep]
    ) -> [CascadeStep] {
        guard !remoteSteps.isEmpty, !cascadeId.isEmpty else { return remoteSteps }
        let mediaPreservedRemoteSteps = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous: stepsByCascadeId[cascadeId] ?? [],
            incoming: remoteSteps
        )
        guard let pendingList = pendingOptimisticTurnsByCascadeId[cascadeId], !pendingList.isEmpty else {
            return mediaPreservedRemoteSteps
        }

        let now = Date()
        let hasFailedSend = lastFailedSendByCascadeId[cascadeId] != nil
        let isActivelyStreaming = Self.hasActiveOrPendingSteps(remoteSteps)
        let validPending = pendingList.filter { turn in
            let age = now.timeIntervalSince(turn.step.createdAt)
            let keepWhileStreamingSteer = turn.step.deliveryStrategy.isSteer
                && isActivelyStreaming
                && age >= 0 && age <= 600.0
            return now <= turn.expiresAt || turn.step.isQueuedInOutbox || hasFailedSend || keepWhileStreamingSteer
        }
        guard !validPending.isEmpty else {
            pendingOptimisticTurnsByCascadeId.removeValue(forKey: cascadeId)
            return mediaPreservedRemoteSteps
        }

        var consumedRemoteStepIndices = Set<Int>()
        var steeredRemoteStepIndices = Set<Int>()
        var carriedLocalStepByRemoteStepIndex: [Int: CascadeStep] = [:]
        var remainingPending: [PendingOptimisticUserTurn] = []
        for turn in validPending {
            let isSteerTurn = turn.step.deliveryStrategy.isSteer
            let isConfirmedOnServer: Bool
            if turn.baselineMaxStepIndex >= 0 {
                if let matchingUser = mediaPreservedRemoteSteps.first(where: { remote in
                    remote.stepIndex > turn.baselineMaxStepIndex
                        && remote.type == .userInput
                        && !consumedRemoteStepIndices.contains(remote.stepIndex)
                        && (!isSteerTurn || Self.optimisticPromptMatchesRemote(remote.userInput, normalizedOptimistic: turn.normalizedPrompt))
                }) {
                    consumedRemoteStepIndices.insert(matchingUser.stepIndex)
                    if isSteerTurn { steeredRemoteStepIndices.insert(matchingUser.stepIndex) }
                    if !turn.step.attachedMedia.isEmpty || !turn.step.attachedMentions.isEmpty {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    isConfirmedOnServer = true
                } else if isSteerTurn {
                    // Never retire a mid-turn Steer just because the active tool emitted new
                    // renderable steps past `baselineMaxStepIndex` before the next invocation.
                    isConfirmedOnServer = false
                } else {
                    let remoteStartsAfterBaseline = (mediaPreservedRemoteSteps.first?.stepIndex ?? 0) > turn.baselineMaxStepIndex + 1
                    let postSteps = mediaPreservedRemoteSteps.filter { $0.stepIndex > turn.baselineMaxStepIndex }
                    isConfirmedOnServer = remoteStartsAfterBaseline
                        && postSteps.contains(where: { $0.hasRenderableChatContent || $0.isErrorMessageStep })
                }
            } else if turn.isBrandNewSession {
                if let matchingUser = mediaPreservedRemoteSteps.first(where: { remote in
                    remote.type == .userInput && !consumedRemoteStepIndices.contains(remote.stepIndex)
                }) {
                    consumedRemoteStepIndices.insert(matchingUser.stepIndex)
                    if isSteerTurn { steeredRemoteStepIndices.insert(matchingUser.stepIndex) }
                    if !turn.step.attachedMedia.isEmpty || !turn.step.attachedMentions.isEmpty {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    isConfirmedOnServer = true
                } else {
                    isConfirmedOnServer = !isSteerTurn
                        && mediaPreservedRemoteSteps.contains(where: { $0.hasRenderableChatContent || $0.isErrorMessageStep })
                }
            } else {
                if let matchingUser = mediaPreservedRemoteSteps.last(where: { remote in
                    remote.type == .userInput
                        && !consumedRemoteStepIndices.contains(remote.stepIndex)
                        && Self.optimisticPromptMatchesRemote(remote.userInput, normalizedOptimistic: turn.normalizedPrompt)
                }) {
                    consumedRemoteStepIndices.insert(matchingUser.stepIndex)
                    if isSteerTurn { steeredRemoteStepIndices.insert(matchingUser.stepIndex) }
                    if !turn.step.attachedMedia.isEmpty || !turn.step.attachedMentions.isEmpty {
                        carriedLocalStepByRemoteStepIndex[matchingUser.stepIndex] = turn.step
                    }
                    isConfirmedOnServer = true
                } else {
                    isConfirmedOnServer = false
                }
            }

            if !isConfirmedOnServer {
                remainingPending.append(turn)
            }
        }

        let enrichedRemoteSteps: [CascadeStep] = carriedLocalStepByRemoteStepIndex.isEmpty
            ? mediaPreservedRemoteSteps
            : mediaPreservedRemoteSteps.map { remote in
                guard let localStep = carriedLocalStepByRemoteStepIndex[remote.stepIndex] else { return remote }
                return StepMediaAttachment.mergeUserStepAttachments(remote: remote, local: localStep)
            }

        let taggedRemoteSteps: [CascadeStep] = steeredRemoteStepIndices.isEmpty
            ? enrichedRemoteSteps
            : enrichedRemoteSteps.map { step in
                guard steeredRemoteStepIndices.contains(step.stepIndex),
                      step.deliveryStrategy == .unspecified else {
                    return step
                }
                var copy = step
                copy.deliveryStrategy = .nextInvocation
                return copy
            }

        guard !remainingPending.isEmpty else {
            pendingOptimisticTurnsByCascadeId.removeValue(forKey: cascadeId)
            return taggedRemoteSteps
        }

        var nextIdx = (taggedRemoteSteps.map(\.stepIndex).max() ?? -1) + 1
        var merged = taggedRemoteSteps
        merged.reserveCapacity(taggedRemoteSteps.count + remainingPending.count)
        var reindexedRemaining: [PendingOptimisticUserTurn] = []
        reindexedRemaining.reserveCapacity(remainingPending.count)
        for var turn in remainingPending {
            var copy = turn.step
            copy.cascadeId = cascadeId
            copy.stepIndex = nextIdx
            merged.append(copy)
            turn.step = copy
            reindexedRemaining.append(turn)
            nextIdx += 1
        }
        pendingOptimisticTurnsByCascadeId[cascadeId] = reindexedRemaining
        return merged
    }

    public var isSummaryStreamHealthy: Bool {
        if let engine = kmpEngine {
            return kmpSummaryStreamTask != nil && engine.isSummaryStreamHealthy
        }
        if activeHost.channel == .cloudRelay {
            return (!localSummaryStreamTasks.isEmpty && hasReceivedLocalStreamEvent)
                || (cloudSummaryStreamTask != nil && hasReceivedCloudStreamEvent)
        }
        return !localSummaryStreamTasks.isEmpty && hasReceivedLocalStreamEvent
    }

    internal func cancelAllSummaryStreams() {
        summaryStreamGeneration &+= 1
        kmpSummaryStreamTask?.cancel()
        kmpSummaryStreamTask = nil
        kmpLiveChatStreamTask?.cancel()
        kmpLiveChatStreamTask = nil
        kmpEngine?.stopLiveChatStream()
        flushPendingStepsPersistence()
        for task in localSummaryStreamTasks.values {
            task.cancel()
        }
        localSummaryStreamTasks.removeAll()
        cloudSummaryStreamTask?.cancel()
        cloudSummaryStreamTask = nil
        hasReceivedLocalStreamEvent = false
        hasReceivedCloudStreamEvent = false
    }

    public func stopLiveChatStream() {
        flushPendingStepsPersistence(for: activeCascadeId)
        flushPendingComposerDraftPersistence()
        kmpEngine?.stopLiveChatStream()
    }

    internal func startKmpConnectionStateSubscriptionIfNeeded() {
        startKmpChatDeliveryStateSubscriptionIfNeeded()
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpConnectionStateTask != nil { return }
        let stream = engine.connectionStateUpdatesStream()
        kmpConnectionStateTask = Task { [weak self] in
            defer {
                if let self {
                    self.kmpConnectionStateTask = nil
                }
            }
            for await snapshot in stream {
                guard let self, !Task.isCancelled, !self.isNetworkingSuspended else { break }
                self.applyKmpConnectionStateSnapshot(snapshot)
            }
        }
    }

    internal func startKmpChatDeliveryStateSubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpChatDeliveryStateTask != nil { return }
        let stream = engine.chatDeliveryStateUpdatesStream()
        kmpChatDeliveryStateTask = Task { [weak self] in
            defer {
                if let self {
                    self.kmpChatDeliveryStateTask = nil
                }
            }
            for await snapshot in stream {
                guard let self, !Task.isCancelled else { break }
                self.applyKmpChatDeliveryState(snapshot)
            }
        }
    }

    internal func applyKmpChatDeliveryState(_ snapshot: KmpChatDeliveryStateSnapshot) {
        guard !isVerificationMode else { return }

        // 1. Apply any optimistic cas-* -> real server UUID migrations performed by background KMP replay
        for (oldId, newId) in snapshot.migratedCascadeIds where !oldId.isEmpty && !newId.isEmpty && oldId != newId {
            let hasOldLocally = activeCascadeId == oldId
                || summaries.contains(where: { $0.cascadeId == oldId })
                || stepsByCascadeId[oldId] != nil
                || lastFailedSendByCascadeId[oldId] != nil
                || retryingOutboxByCascadeId[oldId] != nil
            if hasOldLocally {
                migrateCascadeSession(from: oldId, to: newId)
            }
        }

        let previousRetryingCids = Set(retryingOutboxByCascadeId.keys)
        if kmpPendingOutboxCount != snapshot.pendingOutboxCount {
            kmpPendingOutboxCount = snapshot.pendingOutboxCount
        }
        if retryingOutboxByCascadeId != snapshot.retryingByCascadeId {
            retryingOutboxByCascadeId = snapshot.retryingByCascadeId
        }
        let nextPendingCount = max(snapshot.pendingOutboxCount, retryingOutboxByCascadeId.count)
        if pendingOutboxCount != nextPendingCount {
            pendingOutboxCount = nextPendingCount
        }

        // 2. Sync permanent failed-send records from KMP (including after 4x backoff exhaustion)
        let incomingFailedIds = Set(snapshot.failedSendsByCascadeId.keys)
        for staleCid in kmpTrackedFailedSendCascadeIds where !incomingFailedIds.contains(staleCid) {
            if lastFailedSendByCascadeId.removeValue(forKey: staleCid) != nil, activeCascadeId == staleCid {
                stepLoadErrorText = nil
            }
        }
        kmpTrackedFailedSendCascadeIds = incomingFailedIds

        let storeRef = projectionStore
        for (cid, failed) in snapshot.failedSendsByCascadeId {
            let isNewlyFailed = lastFailedSendByCascadeId[cid] != failed
            lastFailedSendByCascadeId[cid] = failed
            if var steps = stepsByCascadeId[cid] {
                var didChange = false
                for idx in steps.indices where steps[idx].isQueuedInOutbox && (steps[idx].stepIndex == failed.stepIndex || steps[idx].userInput == failed.message) {
                    steps[idx].isQueuedInOutbox = false
                    didChange = true
                }
                if !steps.contains(where: { $0.type == .userInput && ($0.stepIndex == failed.stepIndex || $0.userInput == failed.message) }) {
                    let synthesized = CascadeStep(
                        cascadeId: cid,
                        stepIndex: max(failed.stepIndex, (steps.map(\.stepIndex).max() ?? -1) + 1),
                        type: .userInput,
                        status: .done,
                        createdAt: failed.failedAt,
                        userInput: failed.message,
                        attachedMentions: failed.attachments.map(\.label),
                        isQueuedInOutbox: false,
                        deliveryStrategy: failed.deliveryStrategy
                    )
                    steps.append(synthesized)
                    didChange = true
                }
                if didChange {
                    stepsByCascadeId[cid] = steps
                    let snapshotSteps = steps
                    Task { await storeRef.saveProjectedSteps(snapshotSteps, for: cid) }
                }
            } else {
                let synthesized = CascadeStep(
                    cascadeId: cid,
                    stepIndex: failed.stepIndex,
                    type: .userInput,
                    status: .done,
                    createdAt: failed.failedAt,
                    userInput: failed.message,
                    attachedMentions: failed.attachments.map(\.label),
                    isQueuedInOutbox: false,
                    deliveryStrategy: failed.deliveryStrategy
                )
                stepsByCascadeId[cid] = [synthesized]
                Task { await storeRef.saveProjectedSteps([synthesized], for: cid) }
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                if summaries[sumIdx].status != .error || summaries[sumIdx].statusSubtitle != "Send failed · Tap to retry" {
                    summaries[sumIdx].status = .error
                    summaries[sumIdx].statusSubtitle = "Send failed · Tap to retry"
                    summaries[sumIdx].updatedAt = max(summaries[sumIdx].updatedAt, failed.failedAt)
                    scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
                }
            }
            if isNewlyFailed && activeCascadeId == cid {
                stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
            }
        }

        // 3. Detect cascades whose background KMP outbox retry succeeded (left retrying without failing)
        let currentRetryingCids = Set(snapshot.retryingByCascadeId.keys)
        for resolvedOldCid in previousRetryingCids where !currentRetryingCids.contains(resolvedOldCid) {
            let effectiveCid = snapshot.migratedCascadeIds[resolvedOldCid] ?? resolvedOldCid
            guard !incomingFailedIds.contains(effectiveCid) && !incomingFailedIds.contains(resolvedOldCid) else {
                continue
            }
            if var steps = stepsByCascadeId[effectiveCid], steps.contains(where: \.isQueuedInOutbox) {
                for idx in steps.indices where steps[idx].isQueuedInOutbox {
                    steps[idx].isQueuedInOutbox = false
                }
                stepsByCascadeId[effectiveCid] = steps
                let saved = steps
                Task { await storeRef.saveProjectedSteps(saved, for: effectiveCid) }
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == effectiveCid }),
               summaries[sumIdx].status == .pending || summaries[sumIdx].status == .error {
                summaries[sumIdx].status = .inProgress
                summaries[sumIdx].statusSubtitle = "Running"
            }
            if activeCascadeId == effectiveCid && !effectiveCid.hasPrefix("cas-") && !effectiveCid.hasPrefix("cascade-new-") {
                syncedStepsMarkerByCascadeId.removeValue(forKey: effectiveCid)
                optimisticActiveUntilByCascadeId[effectiveCid] = Date().addingTimeInterval(60)
                syncStepsForCascade(effectiveCid, pollUntilIdle: true, forceRefresh: true)
            }
        }
    }

    internal func applyKmpConnectionStateSnapshot(_ snapshot: KmpConnectionStateSnapshot) {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              !isSwitchingHost else {
            return
        }
        // Progressive handshake feedback: even while `isConnectingToBackend` is still true (waiting
        // on initial workspace/summary sync), immediately apply the real resolved hostname & relay
        // roster as soon as KMP's `ListInstances` completes (~1 RTT) so the top pill never sits on
        // a placeholder label longer than necessary.
        if isConnectingToBackend {
            let isRelaySnapshot = snapshot.isCloudRelay || activeHost.channel == .cloudRelay
            let isRelayResolvedSyncing = snapshot.isConnecting && (snapshot.statusText?.hasPrefix("Syncing") == true)
            let didVerifyRelayAuth = isRelaySnapshot
                && (isRelayResolvedSyncing
                    || (!snapshot.requiresCloudSignIn
                        && (!snapshot.availableRelayInstances.isEmpty
                            || snapshot.isCloudOnline
                            || snapshot.isConnected)))
            if didVerifyRelayAuth {
                isCloudReauthRequired = false
                isAutomationsAuthExpired = false
                isPresentingCloudReauthSheet = false
                shouldClearCookiesOnNextCloudReauth = false
                connectionErrorText = nil
                if !snapshot.availableRelayInstances.isEmpty {
                    availableRelayInstances = snapshot.availableRelayInstances
                }
            }
            if isRelaySnapshot,
               let resolvedName = snapshot.activeHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !resolvedName.isEmpty,
               resolvedName != "Antigravity Desktop",
               !RemoteHostInstance.isRawUuidPlaceholder(resolvedName) {
                var updated = activeHost
                if let resolvedId = snapshot.activeHostInstanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !resolvedId.isEmpty,
                   resolvedId != "unpaired" {
                    updated.instanceId = resolvedId
                }
                updated.hostname = resolvedName
                activeHost = updated
                if let idx = hosts.firstIndex(where: { $0.instanceId == updated.instanceId || RemoteHostInstance.isRawUuidPlaceholder($0.hostname) || $0.hostname == "Antigravity Desktop" }) {
                    hosts[idx] = updated
                }
                if !snapshot.availableRelayInstances.isEmpty {
                    availableRelayInstances = snapshot.availableRelayInstances
                }
                connectionStatusText = "Syncing · \(resolvedName)..."
            }
            return
        }
        guard snapshot.hasPairedBackend || snapshot.isConnected || snapshot.isCloudOnline || !snapshot.availableRelayInstances.isEmpty else {
            return
        }

        let wasOffline = !isLiveBackendConnected || !activeHost.isOnline
        let wasActiveChatHostOnline = isSummaryHostOnline(activeSummary)

        if (snapshot.isCloudRelay || activeHost.channel == .cloudRelay) && !snapshot.availableRelayInstances.isEmpty {
            lastRelayTopologyProbeAt = Date()
            let preferredActive: RelayInstanceInfo? = {
                guard let activeId = snapshot.activeHostInstanceId, !activeId.isEmpty else { return nil }
                let allowPromotion = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
                    || activeId == activeHost.instanceId
                guard allowPromotion else { return nil }
                return snapshot.availableRelayInstances.first(where: { $0.uuid == activeId })
            }()
            if snapshot.availableRelayInstances != availableRelayInstances
                || (preferredActive != nil && preferredActive?.uuid != activeHost.instanceId) {
                syncRelayInstancesToHosts(
                    snapshot.availableRelayInstances,
                    latencyMs: snapshot.lastPingLatencyMs,
                    preferredActiveInstance: preferredActive,
                    persistKeychainIfChanged: false
                )
            }
        }

        if let kmpLatency = snapshot.lastPingLatencyMs, kmpLatency > 0 {
            lastPingLatencyMs = kmpLatency
        }

        let isRelaySnapshot = snapshot.isCloudRelay || activeHost.channel == .cloudRelay
        if isRelaySnapshot && snapshot.requiresCloudSignIn {
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
            isCloudOnline = false
            isLiveBackendConnected = false
            var offlineHost = activeHost
            offlineHost.isOnline = false
            activeHost = offlineHost
            for idx in hosts.indices where hosts[idx].channel == .cloudRelay {
                hosts[idx].isOnline = false
            }
            if !availableRelayInstances.isEmpty {
                availableRelayInstances = availableRelayInstances.map { $0.withStatus(.disconnected) }
            }
            connectionStatusText = snapshot.statusText ?? "Google Sign-In Expired"
            if let err = snapshot.errorText, !err.isEmpty {
                connectionErrorText = err
            }
            return
        }

        if isRelaySnapshot && !snapshot.requiresCloudSignIn && (snapshot.isConnected || snapshot.isCloudOnline) {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            shouldClearCookiesOnNextCloudReauth = false
        }

        let nextCloudOnline: Bool = isRelaySnapshot
            ? (snapshot.isCloudOnline && !isCloudReauthRequired)
            : (snapshot.isConnected && snapshot.activeHostIsOnline)
        isCloudOnline = nextCloudOnline
        let isActiveChatHostOnlineNow = isSummaryHostOnline(activeSummary)
        if snapshot.isConnected && snapshot.activeHostIsOnline {
            let activeMatchesOrAllowed = !snapshot.isCloudRelay
                || snapshot.activeHostInstanceId == nil
                || snapshot.activeHostInstanceId == activeHost.instanceId
                || selectedHostScope == .allHosts
                || selectedHostScope == .antigravityCloud
            if activeMatchesOrAllowed && wasOffline {
                markBackendReconnected(forceReconnectedActions: true)
            } else if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                    if lastFailedSendByCascadeId[cid] == nil {
                        stepLoadErrorText = nil
                    }
                    syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
                }
                flushNextQueuedMessageIfIdle()
            }
        } else if (!snapshot.isConnected || !snapshot.activeHostIsOnline)
            && !snapshot.isConnecting
            && snapshot.hasPairedBackend {
            let isLocalHostScope: Bool = {
                if case .localHost = selectedHostScope { return true }
                return false
            }()
            let shouldMarkLocalOffline = (!snapshot.isCloudRelay
                || snapshot.activeHostInstanceId == activeHost.instanceId
                || !snapshot.availableRelayInstances.contains(where: \.status.isReachable))
                && (isLiveBackendConnected || activeHost.isOnline)
            if shouldMarkLocalOffline {
                isLiveBackendConnected = false
                var offlineHost = activeHost
                offlineHost.isOnline = false
                activeHost = offlineHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
                    hosts[idx] = offlineHost
                }
                if nextCloudOnline && !isLocalHostScope {
                    connectionStatusText = "Cloud Online · Local hosts offline"
                    connectionErrorText = nil
                } else {
                    connectionStatusText = "Offline · \(offlineHost.hostname)"
                }
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            } else if nextCloudOnline && !isLocalHostScope && !hasAnyOnlineLocalHost {
                connectionStatusText = "Cloud Online · Local hosts offline"
                connectionErrorText = nil
            }
            if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                    if lastFailedSendByCascadeId[cid] == nil {
                        stepLoadErrorText = nil
                    }
                    syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
                }
                flushNextQueuedMessageIfIdle()
            }
        } else if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                if lastFailedSendByCascadeId[cid] == nil {
                    stepLoadErrorText = nil
                }
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
            }
            flushNextQueuedMessageIfIdle()
        }
    }

    internal func startKmpLiveChatSubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpLiveChatStreamTask != nil { return }
        let generation = summaryStreamGeneration
        let stream = engine.liveChatUpdatesStream()
        kmpLiveChatStreamTask = Task { [weak self] in
            defer {
                if let self, self.summaryStreamGeneration == generation {
                    self.kmpLiveChatStreamTask = nil
                }
            }
            for await update in stream {
                guard let self, !Task.isCancelled, self.summaryStreamGeneration == generation else { break }
                self.applyKmpLiveChatUpdate(update)
            }
        }
    }

    internal func applyKmpLiveChatUpdate(_ update: KmpLiveChatUpdate) {
        let rawCid = update.cascadeId
        guard !rawCid.isEmpty else { return }
        let cid: String = {
            if !activeCascadeId.isEmpty && AntigravityCloudDetector.matchesCascadeIdentifier(rawCid, activeCascadeId) {
                return activeCascadeId
            }
            if let matched = summaries.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawCid) }) {
                return matched.cascadeId
            }
            return rawCid
        }()
        self.lastBackendActivityAt = Date()

        let hadPendingOptimistic = hasPendingOptimisticUserTurn(for: cid)
        let incomingSteps = update.steps
        if !incomingSteps.isEmpty {
            self.locallyCreatedEmptyCascadeIds.remove(cid)
            let existing = self.stepsByCascadeId[cid] ?? []
            let confirmedBase = self.confirmedServerSteps(for: cid)
            let confirmedMerged = Self.mergeIncomingStepsPreservingCachedPrefix(
                existing: confirmedBase,
                incoming: incomingSteps,
                preserveUnmatchedRecentSteers: false,
                totalLengthHint: update.totalLength,
                isSnapshotComplete: update.isSnapshotComplete,
                steerSourceSteps: []
            )
            self.confirmedServerStepsByCascadeId[cid] = confirmedMerged
            let prefixMerged = Self.mergeIncomingStepsPreservingCachedPrefix(
                existing: confirmedBase,
                incoming: confirmedMerged,
                preserveUnmatchedRecentSteers: !hadPendingOptimistic,
                totalLengthHint: update.totalLength,
                isSnapshotComplete: update.isSnapshotComplete,
                steerSourceSteps: existing
            )
            let mergedSteps = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: cid,
                remoteSteps: prefixMerged
            )

            let existingTimestampsByIdx: [Int: Date] = existing.isEmpty
                ? [:]
                : Dictionary(
                    existing.map { ($0.stepIndex, $0.createdAt) },
                    uniquingKeysWith: { _, latest in latest }
                )
            let normalizedMergedSteps: [CascadeStep]
            if existingTimestampsByIdx.isEmpty {
                normalizedMergedSteps = mergedSteps
            } else {
                normalizedMergedSteps = mergedSteps.map { step in
                    if step.createdAt.timeIntervalSince1970 <= 1.0,
                       let prevTs = existingTimestampsByIdx[step.stepIndex],
                       prevTs.timeIntervalSince1970 > 1.0 {
                        var copy = step
                        copy.createdAt = prevTs
                        return copy
                    }
                    return step
                }
            }

            if existing != normalizedMergedSteps {
                self.stepsByCascadeId[cid] = normalizedMergedSteps
                self.harvestEmbedResources(from: normalizedMergedSteps)
                let rawRunUpper = update.runStatus?.uppercased() ?? ""
                let runStatusIndicatesActive = rawRunUpper.contains("RUNNING")
                    || rawRunUpper.contains("IN_PROGRESS")
                    || rawRunUpper.contains("PENDING")
                let tailHasInProgress = normalizedMergedSteps.last.map {
                    $0.status == .inProgress || ($0.status == .pending && !$0.isQueuedInOutbox)
                } ?? false
                let isActivelyStreamingFrame = runStatusIndicatesActive || tailHasInProgress
                scheduleDebouncedStepsPersist(
                    normalizedMergedSteps,
                    for: cid,
                    immediate: update.isSnapshotComplete
                        && !isActivelyStreamingFrame
                        && !hasPendingOptimisticUserTurn(for: cid)
                )
            }
            if !self.syncedConfigCascadeIds.contains(cid),
               let latestCfgStep = normalizedMergedSteps.last(where: {
                   $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
               }) {
                self.syncedConfigCascadeIds.insert(cid)
                if self.activeCascadeId == cid {
                    self.applyRecordedConversationConfig(from: latestCfgStep)
                }
            }
            if self.activeCascadeId == cid {
                let hasRenderable = normalizedMergedSteps.contains(where: \.hasRenderableChatContent)
                let isSparseUserOnlyTail = (normalizedMergedSteps.first?.stepIndex ?? 0) > 0
                    && normalizedMergedSteps.allSatisfy { $0.type == .userInput }
                let isIncompletePartialSlice = !update.isSnapshotComplete
                    && (!hasRenderable
                        || isSparseUserOnlyTail
                        || CascadeStep.hasUnansweredLatestUserTurn(in: normalizedMergedSteps))
                if !isIncompletePartialSlice {
                    if self.isLoadingSteps {
                        self.isLoadingSteps = false
                    }
                    if self.isSyncingLatestSteps {
                        self.isSyncingLatestSteps = false
                    }
                }
                let remoteAdvanced = normalizedMergedSteps.count > existing.count
                    || (hadPendingOptimistic && !hasPendingOptimisticUserTurn(for: cid))
                let preserveApprovalFailureBanner = !remoteAdvanced
                    && (self.stepLoadErrorText?.hasPrefix("Approval failed:") == true)
                    && normalizedMergedSteps.contains(where: \.isWaitingForUser)
                if remoteAdvanced {
                    self.lastFailedSendByCascadeId.removeValue(forKey: cid)
                    self.stepLoadErrorText = nil
                } else if self.lastFailedSendByCascadeId[cid] == nil && !preserveApprovalFailureBanner {
                    self.stepLoadErrorText = nil
                }
            }
        }

        if update.hasWaitingStepsUpdate {
            let filtered = update.pendingWaitingSteps.filter(\.isWaitingForUser)
            if filtered.isEmpty {
                self.pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: cid)
            } else {
                self.pendingSubagentWaitingStepsByCascadeId[cid] = filtered
            }
        }

        let currentSteps = self.stepsByCascadeId[cid] ?? incomingSteps
        let activeExtraWaitings = self.pendingSubagentWaitingStepsByCascadeId[cid]?.filter(\.isWaitingForUser) ?? []
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = currentSteps.lastIndex(where: { $0.type == .userInput }) {
                return currentSteps[(lastUserIdx + 1)...]
            }
            return currentSteps[...]
        }()
        if CascadeStep.hasTerminalTurnOutcome(in: currentSteps)
            || turnTail.contains(where: { $0.status == .waiting || $0.status == .blocked })
            || !activeExtraWaitings.isEmpty {
            self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
        }
        let parsedRunStatus: CortexStepStatus? = {
            guard let raw = update.runStatus?.uppercased(), !raw.isEmpty else { return nil }
            if raw.contains("WAITING") || raw.contains("BLOCKED") { return .waiting }
            if raw.contains("RUNNING") || raw.contains("IN_PROGRESS") || raw.contains("PENDING") { return .inProgress }
            if raw.contains("ERROR") || raw.contains("FAIL") { return .error }
            if raw.contains("CANCEL") { return .cancelled }
            if raw.contains("IDLE") || raw.contains("DONE") || raw.contains("COMPLETED") { return .done }
            return nil
        }()

        if let sumIdx = self.summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        }) {
            let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cid].map { $0 > Date() } ?? false)
            var summaryDidMutate = false
            let nextStepCount = max(self.summaries[sumIdx].stepCount, max(update.totalLength ?? 0, currentSteps.count))
            if nextStepCount != self.summaries[sumIdx].stepCount {
                self.summaries[sumIdx].stepCount = nextStepCount
                self.summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
                self.summaries[sumIdx].totalSteps = max(self.summaries[sumIdx].totalSteps, nextStepCount)
                summaryDidMutate = true
            }
            if self.summaries[sumIdx].needsTitleHydration,
               let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: currentSteps) {
                self.summaries[sumIdx].title = derivedTitle
                self.summaries[sumIdx].hasResolvedTitle = true
                self.hydratingCascadeIds.remove(cid)
                self.settledEmptyTitleCascadeIds.remove(cid)
                summaryDidMutate = true
            }

            let reconciled = Self.reconcileSummaryStreamingStatus(
                currentStatus: parsedRunStatus ?? self.summaries[sumIdx].status,
                remoteSteps: currentSteps,
                withinOptimisticSendWindow: withinOptimistic,
                explicitServerRunStatus: parsedRunStatus,
                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cid)
            )
            let effectiveNextStatus: CortexStepStatus = {
                if !activeExtraWaitings.isEmpty,
                   reconciled.status != .error,
                   reconciled.status != .cancelled,
                   reconciled.status != .blocked {
                    return .waiting
                }
                return reconciled.status
            }()
            if self.summaries[sumIdx].status != effectiveNextStatus {
                self.summaries[sumIdx].status = effectiveNextStatus
                summaryDidMutate = true
            }
            if !activeExtraWaitings.isEmpty {
                let preview = activeExtraWaitings.last.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) }
                if let preview, self.summaries[sumIdx].pendingInteractionTitle != preview {
                    self.summaries[sumIdx].pendingInteractionTitle = preview
                    summaryDidMutate = true
                }
                if self.summaries[sumIdx].pendingWaitingSteps != activeExtraWaitings {
                    self.summaries[sumIdx].pendingWaitingSteps = activeExtraWaitings
                    self.summaries[sumIdx].blockedSubagentCount = activeExtraWaitings.filter(\.isSubagentWaitingStep).count
                    summaryDidMutate = true
                }
            } else if update.hasWaitingStepsUpdate && !self.summaries[sumIdx].pendingWaitingSteps.isEmpty {
                self.summaries[sumIdx].pendingWaitingSteps = []
                self.summaries[sumIdx].blockedSubagentCount = 0
                summaryDidMutate = true
            }
            if !reconciled.stillActive {
                self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
            }
            let nextSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: self.summaries[sumIdx].status,
                stepCount: self.summaries[sumIdx].stepCount,
                isUnread: self.summaries[sumIdx].isUnread
            )
            if self.summaries[sumIdx].statusSubtitle != nextSubtitle {
                self.summaries[sumIdx].statusSubtitle = nextSubtitle
                summaryDidMutate = true
            }
            if update.isSnapshotComplete && !hasPendingOptimisticUserTurn(for: cid) {
                self.syncedStepsMarkerByCascadeId[cid] = (
                    stepCount: self.summaries[sumIdx].stepCount,
                    updatedAt: self.summaries[sumIdx].updatedAt
                )
                self.stepCacheValidatedAtByCascadeId[cid] = Date()
            }
            let belongsToActiveHost = !self.summaries[sumIdx].isCloud && (
                self.summaries[sumIdx].originInstanceUuid == nil
                    || self.summaries[sumIdx].originInstanceUuid?.isEmpty == true
                    || self.summaries[sumIdx].originInstanceUuid == self.activeHost.instanceId
            )
            if belongsToActiveHost {
                self.connectionLifecyclePhase = reconciled.stillActive ? .onlineStreaming : .onlineIdle
            }
            if summaryDidMutate {
                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
            }
            if !reconciled.stillActive && cid == self.activeCascadeId {
                self.flushNextQueuedMessageIfIdle()
            }
        } else if !currentSteps.isEmpty || parsedRunStatus != nil {
            let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cid].map { $0 > Date() } ?? false)
            let reconciled = Self.reconcileSummaryStreamingStatus(
                currentStatus: parsedRunStatus ?? .done,
                remoteSteps: currentSteps,
                withinOptimisticSendWindow: withinOptimistic,
                explicitServerRunStatus: parsedRunStatus,
                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cid)
            )
            let synthCloud = self.resolveEffectiveCloudRuntime(for: cid)
            let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: currentSteps)
            let stepCount = max(update.totalLength ?? 0, currentSteps.count)
            let fallbackProj = self.selectedProject
            let synth = CascadeSummary(
                cascadeId: cid,
                title: derivedTitle ?? CascadeSummaryTitleResolver.placeholderTitle,
                projectSlug: fallbackProj?.id ?? AntigravityCloudDetector.noProjectDisplayName,
                workspaceUri: fallbackProj?.workspaceUri ?? self.selectedWorkspaceUri,
                branchName: fallbackProj?.activeBranch ?? "main",
                status: reconciled.status,
                stepCount: stepCount,
                currentStepIndex: max(1, stepCount),
                totalSteps: max(1, stepCount),
                updatedAt: currentSteps.last(where: { $0.createdAt.timeIntervalSince1970 > 1.0 })?.createdAt ?? Date(),
                relativeTimeLabel: "now",
                statusSubtitle: AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: reconciled.status,
                    stepCount: stepCount,
                    isUnread: false
                ),
                isCloud: synthCloud,
                cloudProjectId: synthCloud ? fallbackProj?.cloudProjectId : nil,
                originInstanceUuid: synthCloud ? nil : self.activeHost.instanceId,
                originHostName: synthCloud ? "Antigravity" : self.activeHost.hostname,
                hasResolvedTitle: derivedTitle != nil
            )
            self.summaries.insert(synth, at: 0)
            self.scheduleDebouncedHostProjectionPersist(for: synth)
        }
    }

    internal func markStepsPersistedToDisk(_ steps: [CascadeStep], for cascadeId: String, at date: Date = Date()) {
        guard !cascadeId.isEmpty else { return }
        lastStepsPersistedAtByCascadeId[cascadeId] = date
        lastPersistedStepCountByCascadeId[cascadeId] = steps.count
    }

    internal func flushPendingStepsPersistence(for cascadeId: String? = nil) {
        if cascadeId == nil {
            flushPendingComposerDraftPersistence()
        }
        guard !isVerificationMode else { return }
        var targets = Set<String>()
        if let cascadeId, !cascadeId.isEmpty {
            if let pendingTask = liveStepPersistDebounceTasks.removeValue(forKey: cascadeId) {
                pendingTask.cancel()
                targets.insert(cascadeId)
            } else if let steps = stepsByCascadeId[cascadeId], !steps.isEmpty,
                      !cascadeId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(cascadeId) {
                let lastCount = lastPersistedStepCountByCascadeId[cascadeId]
                if lastCount == nil || lastCount != steps.count {
                    targets.insert(cascadeId)
                }
            }
        } else {
            for (cid, task) in liveStepPersistDebounceTasks {
                task.cancel()
                targets.insert(cid)
            }
            liveStepPersistDebounceTasks.removeAll()
            if !activeCascadeId.isEmpty,
               !activeCascadeId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(activeCascadeId),
               let active = stepsByCascadeId[activeCascadeId], !active.isEmpty {
                targets.insert(activeCascadeId)
            }
        }
        guard !targets.isEmpty else { return }
        let now = Date()
        for cid in targets {
            guard let steps = stepsByCascadeId[cid], !steps.isEmpty else { continue }
            markStepsPersistedToDisk(steps, for: cid, at: now)
            enqueueSerializedStepsPersist(steps, for: cid)
        }
    }

    /// Serializes live step disk writes per `cascadeId` with a monotonic generation counter so a slower
    /// `.utility` frame can never overtake and overwrite a newer background flush in `LocalProjectionStore`.
    private func enqueueSerializedStepsPersist(_ steps: [CascadeStep], for cascadeId: String) {
        guard !cascadeId.isEmpty, !steps.isEmpty else { return }
        let generation = (liveStepPersistGenerationByCascadeId[cascadeId] ?? 0) &+ 1
        liveStepPersistGenerationByCascadeId[cascadeId] = generation
        let previousTask = liveStepPersistInFlightTasks[cascadeId]
        previousTask?.cancel()
        let storeRef = projectionStore
        let task = Task.detached(priority: .utility) { [weak self] in
            await previousTask?.value
            guard !Task.isCancelled else { return }
            let isLatest = await MainActor.run { [weak self] in
                self?.liveStepPersistGenerationByCascadeId[cascadeId] == generation
            }
            guard isLatest, !Task.isCancelled else { return }
            let canonical = CascadeStep.canonicalizeSteps(steps)
            guard (canonical.first?.stepIndex ?? 0) == 0 else { return }
            await storeRef.saveProjectedSteps(canonical, for: cascadeId)
            await MainActor.run { [weak self] in
                guard let self, self.liveStepPersistGenerationByCascadeId[cascadeId] == generation else { return }
                self.liveStepPersistInFlightTasks.removeValue(forKey: cascadeId)
            }
        }
        liveStepPersistInFlightTasks[cascadeId] = task
    }

    internal func waitForPendingStepsPersistenceForTesting(for cascadeId: String? = nil) async {
        if let cascadeId {
            while let task = liveStepPersistInFlightTasks[cascadeId] {
                await task.value
            }
            return
        }
        while !liveStepPersistInFlightTasks.isEmpty {
            let tasks = Array(liveStepPersistInFlightTasks.values)
            for task in tasks {
                await task.value
            }
        }
    }

    private func scheduleDebouncedStepsPersist(_ steps: [CascadeStep], for cascadeId: String, immediate: Bool) {
        guard !isVerificationMode, !steps.isEmpty else { return }
        // Fast O(1) check on `@MainActor`: never overwrite disk cache with an incomplete tail-only slice;
        // defer full O(N log N) `canonicalizeSteps` off `@MainActor` right before writing to disk.
        guard (steps.first?.stepIndex ?? 0) == 0 else { return }
        liveStepPersistDebounceTasks[cascadeId]?.cancel()
        let now = Date()
        let prevCount = lastPersistedStepCountByCascadeId[cascadeId]
        let prevTime = lastStepsPersistedAtByCascadeId[cascadeId]
        // Persist immediately on completion, first write for this conversation, step-count increase,
        // or periodic 2s checkpoint so continuous streaming frames never starve disk persistence.
        let shouldFlushNow = immediate
            || prevCount == nil
            || prevCount != steps.count
            || (prevTime.map { now.timeIntervalSince($0) >= 2.0 } ?? true)
        if shouldFlushNow {
            markStepsPersistedToDisk(steps, for: cascadeId, at: now)
            liveStepPersistDebounceTasks.removeValue(forKey: cascadeId)
            enqueueSerializedStepsPersist(steps, for: cascadeId)
            return
        }
        liveStepPersistDebounceTasks[cascadeId] = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self, !Task.isCancelled else { return }
                self.markStepsPersistedToDisk(steps, for: cascadeId)
                _ = self.liveStepPersistDebounceTasks.removeValue(forKey: cascadeId)
                self.enqueueSerializedStepsPersist(steps, for: cascadeId)
            }
        }
    }

    internal func startKmpSummarySubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        startKmpConnectionStateSubscriptionIfNeeded()
        startKmpLiveChatSubscriptionIfNeeded()
        kmpSummaryStreamTask?.cancel()
        let generation = summaryStreamGeneration
        let stream = engine.summaryUpdatesStream()
        kmpSummaryStreamTask = Task { [weak self] in
            for await updatedSummaries in stream {
                guard let self, !Task.isCancelled, self.summaryStreamGeneration == generation else { break }
                guard !updatedSummaries.isEmpty else { continue }
                self.hasReceivedLocalStreamEvent = true
                let now = Date()
                self.lastBackendActivityAt = now
                var byId = Dictionary(
                    self.summaries.map { ($0.cascadeId, $0) },
                    uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
                )
                let hadPriorSummaries = !byId.isEmpty
                var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
                var shouldSyncActiveChat = false

                for incoming in updatedSummaries {
                    let cid = incoming.cascadeId
                    let matchedKey = byId[cid] != nil
                        ? cid
                        : byId.keys.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0, cid) })
                    if let matchedKey, let existing = byId[matchedKey] {
                        let preferredCid = AntigravityCloudDetector.preferCanonicalCascadeId(
                            existingId: matchedKey,
                            incomingId: cid
                        )
                        if matchedKey != preferredCid {
                            byId.removeValue(forKey: matchedKey)
                        }
                        let rawIncomingStatus = incoming.status
                        var merged = incoming
                        merged.cascadeId = preferredCid
                        if existing.hasResolvedTitle && !merged.hasResolvedTitle {
                            merged.title = existing.title
                            merged.hasResolvedTitle = true
                        } else if merged.hasResolvedTitle {
                            self.hydratingCascadeIds.remove(preferredCid)
                            self.settledEmptyTitleCascadeIds.remove(preferredCid)
                        }
                        if existing.isCloud && !merged.isCloud {
                            merged.isCloud = true
                            merged.originHostName = "Antigravity"
                        }
                        merged.isPinned = self.resolveMergedPinState(
                            cascadeId: preferredCid,
                            existingPinned: existing.isPinned,
                            incoming: incoming,
                            now: now
                        )
                        merged.isArchived = self.resolveMergedArchiveState(
                            existingArchived: existing.isArchived,
                            incoming: incoming
                        )
                        merged.permissionPreset = self.resolveMergedPermissionPreset(
                            existingPreset: existing.permissionPreset,
                            incoming: incoming
                        )
                        merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || incoming.hasAuthoritativeAnnotations
                        merged.stepCount = max(existing.stepCount, incoming.stepCount)
                        merged.currentStepIndex = max(1, merged.stepCount)
                        merged.totalSteps = max(1, merged.stepCount)
                        merged.cloudProjectId = incoming.cloudProjectId ?? existing.cloudProjectId
                        merged.localProjectId = merged.isCloud ? nil : (incoming.localProjectId ?? existing.localProjectId)

                        if let optimisticExpiry = self.optimisticActiveUntilByCascadeId[preferredCid]
                            ?? self.optimisticActiveUntilByCascadeId[matchedKey],
                           optimisticExpiry > now,
                           merged.status != .waiting && merged.status != .blocked && merged.status != .error && merged.status != .cancelled {
                            merged.status = .inProgress
                        }

                        let latestViewed = [existing.lastUserViewTime, incoming.lastUserViewTime].compactMap { $0 }.max()
                        merged.lastUserViewTime = latestViewed

                        let stepCountAdvanced = merged.stepCount > existing.stepCount
                        let timestampAdvanced = incoming.updatedAt.timeIntervalSince(existing.updatedAt) > 0.5
                        let isActivelyRunningOrWaiting = merged.status == .inProgress
                            || merged.status == .pending
                            || merged.status == .waiting
                            || merged.status == .blocked
                        let wasActivelyRunningOrWaiting = existing.status == .inProgress
                            || existing.status == .pending
                            || existing.status == .waiting
                            || existing.status == .blocked
                        let isTerminalFailureStatus = rawIncomingStatus == .error || rawIncomingStatus == .cancelled
                        let rawLeftActiveRun = wasActivelyRunningOrWaiting
                            && rawIncomingStatus != .inProgress
                            && rawIncomingStatus != .pending
                        let meaningfulStatusChanged = (merged.status != existing.status
                            && (isActivelyRunningOrWaiting || wasActivelyRunningOrWaiting || isTerminalFailureStatus))
                            || isTerminalFailureStatus
                            || rawLeftActiveRun
                        let hasNewActivity = stepCountAdvanced || timestampAdvanced
                        let isViewingThisChat = self.activeCascadeId == preferredCid
                            || AntigravityCloudDetector.matchesCascadeIdentifier(preferredCid, self.activeCascadeId)

                        if hasNewActivity {
                            if !isViewingThisChat || self.activeRoute != .cascadeChat(self.activeCascadeId) {
                                merged.isUnread = (merged.status != .inProgress && merged.status != .pending)
                                self.locallyViewedAtByCascadeId.removeValue(forKey: preferredCid)
                            } else {
                                merged.isUnread = false
                                self.locallyViewedAtByCascadeId[preferredCid] = max(now, merged.updatedAt)
                            }
                        } else if merged.status == .inProgress || merged.status == .pending {
                            merged.isUnread = false
                        } else if let localViewed = self.locallyViewedAtByCascadeId[preferredCid] ?? self.locallyViewedAtByCascadeId[matchedKey], merged.updatedAt <= localViewed {
                            merged.isUnread = false
                        } else if let latestViewed, merged.updatedAt <= latestViewed {
                            merged.isUnread = false
                        } else {
                            merged.isUnread = incoming.isUnread
                        }

                        if let localViewed = self.locallyViewedAtByCascadeId[preferredCid] ?? self.locallyViewedAtByCascadeId[matchedKey], merged.updatedAt <= localViewed {
                            merged.isUnread = false
                        }
                        merged.isUnread = self.resolveMergedUnreadState(
                            cascadeId: preferredCid,
                            fallbackUnread: merged.isUnread,
                            incoming: incoming,
                            now: now
                        )

                        if merged.status == .waiting || merged.status == .blocked {
                            merged.pendingInteractionTitle = incoming.pendingInteractionTitle ?? existing.pendingInteractionTitle
                        } else {
                            merged.pendingInteractionTitle = nil
                        }
                        merged.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: merged.status,
                            stepCount: merged.stepCount,
                            isUnread: merged.isUnread
                        )
                        byId[preferredCid] = merged
                        if existing.status != merged.status {
                            pendingNotificationTransitions.append((previous: existing, updated: merged))
                        }

                        let existingLoadedStepsCount = (self.stepsByCascadeId[preferredCid] ?? self.stepsByCascadeId[matchedKey])?.count ?? 0
                        let hasUnfetchedSteps = merged.stepCount > existingLoadedStepsCount
                        if isViewingThisChat && (hasUnfetchedSteps || meaningfulStatusChanged || (timestampAdvanced && isActivelyRunningOrWaiting)) {
                            shouldSyncActiveChat = true
                        }
                    } else {
                        var fresh = incoming
                        if let localViewed = self.locallyViewedAtByCascadeId[cid], fresh.updatedAt <= localViewed {
                            fresh.isUnread = false
                            fresh.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                                status: fresh.status,
                                stepCount: fresh.stepCount,
                                isUnread: false
                            )
                        }
                        byId[cid] = fresh
                        if hadPriorSummaries && (fresh.status == .waiting || fresh.status == .blocked) {
                            pendingNotificationTransitions.append((previous: nil, updated: fresh))
                        }
                        if cid == self.activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(cid, self.activeCascadeId) {
                            let loadedCount = (self.stepsByCascadeId[cid] ?? self.stepsByCascadeId[self.activeCascadeId])?.count ?? 0
                            let freshIsActive = fresh.status == .inProgress
                                || fresh.status == .pending
                                || fresh.status == .waiting
                                || fresh.status == .blocked
                            if loadedCount == 0 || fresh.stepCount > loadedCount || freshIsActive {
                                shouldSyncActiveChat = true
                            }
                        }
                    }
                }

                var nextSummaries = byId.values.sorted { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt {
                        return lhs.updatedAt > rhs.updatedAt
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }
                let existingCloudProjects = self.projects.filter { $0.runtime == .cloud }
                self.projects = Self.reconcileLiveProjects(
                    workspaces: self.workspaces,
                    summaries: &nextSummaries,
                    existingProjects: self.projects,
                    hostName: self.activeHost.hostname,
                    cloudProjects: existingCloudProjects
                )
                self.summaries = nextSummaries
                self.processSummaryNotificationTransitions(pendingNotificationTransitions)

                if self.isLiveBackendConnected && self.activeHost.isOnline {
                    self.connectionLifecyclePhase = self.isCascadeStreaming ? .onlineStreaming : .onlineIdle
                }
                if shouldSyncActiveChat
                    && !self.activeCascadeId.isEmpty
                    && self.activeRoute == .cascadeChat(self.activeCascadeId) {
                    self.syncStepsForCascade(
                        self.activeCascadeId,
                        pollUntilIdle: true,
                        forceRefresh: false,
                        cancelInFlight: false
                    )
                }
            }
        }
    }

    public var isLowPowerModeEnabled: Bool {
        if let override = lowPowerModeOverrideForTesting {
            return override
        }
        return powerStateProvider.isLowPowerModeEnabled
    }

    public init(
        hosts: [RemoteHostInstance] = [],
        activeHost: RemoteHostInstance,
        projects: [ProjectWorkspace] = [],
        workspaces: [WorkspaceInfo] = [],
        selectedWorkspaceUri: String = "",
        summaries: [CascadeSummary] = [],
        automations: [AutomationItem] = [],
        contextCandidates: [ContextCandidateItem] = [],
        questionSteps: [StructuredQuestionStepItem] = [],
        activeQuestionStepIndex: Int = 1,
        planChanges: [PlanProposedFileChange] = [],
        planComments: [PlanInlineComment] = [],
        activeCascadeId: String = "",
        stepsByCascadeId: [String: [CascadeStep]] = [:],
        activeSteps: [CascadeStep] = [],
        activeArtifacts: [ArtifactSnapshot] = [],
        activeTurnDiffs: [FilePatchDiff] = [],
        selectedDiffTurn: Int = 3,
        selectedDiffFileIndex: Int = 0,
        activeLineCommentDraft: String = "",
        selectedModelConfig: CascadeModelConfig = CascadeModelConfig.catalog[0],
        availableModels: [CascadeModelConfig] = CascadeModelConfig.catalog,
        availableAgents: [String] = CascadeModelConfig.availableAgents,
        safeAutoAcceptEnabled: Bool = true,
        projectionStore: LocalProjectionStore = LocalProjectionStore(),
        secretStore: any SecretStore = KeychainStore.shared,
        networkMonitor: any NetworkReachabilityMonitoring = NetworkPathObserver(),
        powerStateProvider: any PowerStateProviding = SystemPowerStateProvider(),
        preferencesStore: any KeyValuePreferencesStore = UserDefaultsPreferencesStore(),
        kmpEngine: (any AntigravityKmpEnginePort)? = nil,
        createInitialRPCClient: Bool = true
    ) {
        self.hosts = hosts.isEmpty ? [activeHost] : hosts
        self.activeHost = activeHost
        self.projects = projects
        self.workspaces = workspaces
        self.selectedWorkspaceUri = selectedWorkspaceUri
        self.summaries = summaries
        self.automations = automations
        self.contextCandidates = contextCandidates
        self.questionSteps = questionSteps
        self.activeQuestionStepIndex = activeQuestionStepIndex
        self.planChanges = planChanges
        self.planComments = planComments
        self.activeCascadeId = activeCascadeId
        self.cachedActiveSummary = Self.resolveSummary(for: activeCascadeId, in: summaries)
        var mergedSteps = stepsByCascadeId
        if !activeCascadeId.isEmpty && mergedSteps[activeCascadeId] == nil && !activeSteps.isEmpty {
            mergedSteps[activeCascadeId] = activeSteps
        }
        self.stepsByCascadeId = mergedSteps
        self.activeArtifacts = activeArtifacts
        self.activeTurnDiffs = activeTurnDiffs
        self.selectedDiffTurn = selectedDiffTurn
        self.selectedDiffFileIndex = selectedDiffFileIndex
        self.activeLineCommentDraft = activeLineCommentDraft
        self.selectedModelConfig = selectedModelConfig
        self.availableModels = availableModels
        self.availableAgents = availableAgents
        self.safeAutoAcceptEnabled = safeAutoAcceptEnabled
        self.projectionStore = projectionStore
        self.secretStore = secretStore
        self.networkMonitor = networkMonitor
        self.powerStateProvider = powerStateProvider
        self.preferencesStore = preferencesStore
        self.kmpEngine = kmpEngine
        if createInitialRPCClient {
            self.rpcClient = AntigravityRPCClient(
                host: activeHost,
                csrfToken: "csrf-antigravity-ios-session-token"
            )
        } else {
            self.rpcClient = nil
        }
        self.harvestEmbedResources(from: activeArtifacts)
        for (_, stepList) in mergedSteps {
            self.harvestEmbedResources(from: stepList)
        }
        self.recordKnownCloudIds(from: summaries)
        kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
    }

    // MARK: - Persistent Composer Drafts (Home + Per-Conversation)

    private struct PersistedConversationDraft: Codable, Sendable, Equatable {
        let id: String
        let text: String
    }

    private struct PersistedComposerDraftsPayload: Codable, Sendable, Equatable {
        let home: String?
        let conversations: [PersistedConversationDraft]?
    }

    internal static func canonicalDraftCascadeKey(_ cascadeId: String) -> String {
        AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
    }

    private static func normalizePersistedDraft(_ text: String?) -> String? {
        guard let text else { return nil }
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        if text.count > maxPersistedDraftLength {
            return String(text.prefix(maxPersistedDraftLength))
        }
        return text
    }

    public func savedDraft(forCascadeId cascadeId: String) -> String {
        let key = Self.canonicalDraftCascadeKey(cascadeId)
        guard !key.isEmpty else { return "" }
        return draftsByCascadeId[key] ?? ""
    }

    internal func withSuppressedDraftPersistence(_ body: () -> Void) {
        let previous = isApplyingPersistedDraftMutation
        isApplyingPersistedDraftMutation = true
        defer { isApplyingPersistedDraftMutation = previous }
        body()
    }

    internal func hydratePersistedComposerDrafts() {
        guard !isVerificationMode else { return }
        guard let raw = preferencesStore.string(forKey: Self.composerDraftsDefaultsKey),
              let data = raw.data(using: .utf8),
              let payload = try? JSONDecoder().decode(PersistedComposerDraftsPayload.self, from: data) else {
            withSuppressedDraftPersistence {
                homeDraftText = ""
                lastPersistedHomeDraft = nil
                draftsByCascadeId = [:]
                draftCascadeOrder = []
                if pendingDraftConversation == nil {
                    composerDraftText = ""
                }
            }
            return
        }
        let normalizedHome = Self.normalizePersistedDraft(payload.home)
        var loadedMap: [String: String] = [:]
        var loadedOrder: [String] = []
        for entry in payload.conversations ?? [] {
            let key = Self.canonicalDraftCascadeKey(entry.id)
            guard !key.isEmpty, let value = Self.normalizePersistedDraft(entry.text) else { continue }
            if loadedMap[key] != nil {
                loadedOrder.removeAll { $0 == key }
            }
            loadedMap[key] = value
            loadedOrder.append(key)
        }
        while loadedOrder.count > Self.maxPersistedDraftConversations {
            let eldest = loadedOrder.removeFirst()
            loadedMap.removeValue(forKey: eldest)
        }
        withSuppressedDraftPersistence {
            homeDraftText = normalizedHome ?? ""
            lastPersistedHomeDraft = normalizedHome
            draftsByCascadeId = loadedMap
            draftCascadeOrder = loadedOrder
            if pendingDraftConversation == nil {
                composerDraftText = savedDraft(forCascadeId: activeCascadeId)
            }
        }
    }

    internal func persistHomeDraftIfNeeded(_ text: String) {
        let normalized = Self.normalizePersistedDraft(text)
        guard normalized != lastPersistedHomeDraft else { return }
        lastPersistedHomeDraft = normalized
        guard !isVerificationMode else { return }
        if normalized == nil {
            flushPendingComposerDraftPersistence(force: true)
        } else {
            scheduleDebouncedComposerDraftPersistence()
        }
    }

    internal func persistActiveConversationDraftIfNeeded(_ text: String) {
        guard pendingDraftConversation == nil else { return }
        let key = Self.canonicalDraftCascadeKey(activeCascadeId)
        guard !key.isEmpty else { return }
        let normalized = Self.normalizePersistedDraft(text)
        let didChange: Bool
        if let normalized {
            if draftsByCascadeId[key] == normalized && draftCascadeOrder.last == key {
                didChange = false
            } else {
                draftsByCascadeId[key] = normalized
                draftCascadeOrder.removeAll { $0 == key }
                draftCascadeOrder.append(key)
                while draftCascadeOrder.count > Self.maxPersistedDraftConversations {
                    let eldest = draftCascadeOrder.removeFirst()
                    draftsByCascadeId.removeValue(forKey: eldest)
                }
                didChange = true
            }
        } else {
            if draftsByCascadeId.removeValue(forKey: key) != nil {
                draftCascadeOrder.removeAll { $0 == key }
                didChange = true
            } else {
                didChange = false
            }
        }
        if didChange && !isVerificationMode {
            if normalized == nil {
                flushPendingComposerDraftPersistence(force: true)
            } else {
                scheduleDebouncedComposerDraftPersistence()
            }
        }
    }

    internal func migrateDraft(from oldId: String, to newId: String) {
        let oldKey = Self.canonicalDraftCascadeKey(oldId)
        let newKey = Self.canonicalDraftCascadeKey(newId)
        guard !oldKey.isEmpty, oldKey != newKey else { return }
        guard let carried = draftsByCascadeId.removeValue(forKey: oldKey) else { return }
        draftCascadeOrder.removeAll { $0 == oldKey }
        if !newKey.isEmpty && draftsByCascadeId[newKey] == nil {
            draftsByCascadeId[newKey] = carried
            draftCascadeOrder.removeAll { $0 == newKey }
            draftCascadeOrder.append(newKey)
        }
        if !isVerificationMode {
            flushPendingComposerDraftPersistence(force: true)
        }
    }

    public func removeDraft(forCascadeId cascadeId: String) {
        let key = Self.canonicalDraftCascadeKey(cascadeId)
        guard !key.isEmpty else { return }
        let removed = draftsByCascadeId.removeValue(forKey: key) != nil
        if removed {
            draftCascadeOrder.removeAll { $0 == key }
        }
        if Self.canonicalDraftCascadeKey(activeCascadeId) == key && pendingDraftConversation == nil {
            withSuppressedDraftPersistence {
                composerDraftText = ""
            }
        }
        if removed && !isVerificationMode {
            flushPendingComposerDraftPersistence(force: true)
        }
    }

    internal func clearAllComposerDrafts(clearPersisted: Bool) {
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = nil
        hasPendingComposerDraftPersist = false
        withSuppressedDraftPersistence {
            homeDraftText = ""
            lastPersistedHomeDraft = nil
            composerDraftText = ""
            draftsByCascadeId = [:]
            draftCascadeOrder = []
        }
        if clearPersisted && !isVerificationMode {
            preferencesStore.set(nil, forKey: Self.composerDraftsDefaultsKey)
        }
    }

    private func scheduleDebouncedComposerDraftPersistence() {
        hasPendingComposerDraftPersist = true
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            self?.flushPendingComposerDraftPersistence()
        }
    }

    /// Synchronously flushes any debounced composer draft edits to `preferencesStore`
    /// (called on conversation switch, view disappear, stream stop, or backgrounding).
    public func flushPendingComposerDraftPersistence(force: Bool = false) {
        composerDraftPersistDebounceTask?.cancel()
        composerDraftPersistDebounceTask = nil
        guard !isVerificationMode, (force || hasPendingComposerDraftPersist) else { return }
        hasPendingComposerDraftPersist = false
        persistComposerDraftsToPreferences()
    }

    private func persistComposerDraftsToPreferences() {
        let normalizedHome = Self.normalizePersistedDraft(homeDraftText)
        lastPersistedHomeDraft = normalizedHome
        let orderedEntries: [PersistedConversationDraft] = draftCascadeOrder.compactMap { key in
            guard let value = draftsByCascadeId[key],
                  let normalized = Self.normalizePersistedDraft(value) else {
                return nil
            }
            return PersistedConversationDraft(id: key, text: normalized)
        }
        if normalizedHome == nil && orderedEntries.isEmpty {
            preferencesStore.set(nil, forKey: Self.composerDraftsDefaultsKey)
            return
        }
        let payload = PersistedComposerDraftsPayload(
            home: normalizedHome,
            conversations: Array(orderedEntries.suffix(Self.maxPersistedDraftConversations))
        )
        if let data = try? JSONEncoder().encode(payload),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.composerDraftsDefaultsKey)
        }
    }

    internal func recordPendingPinOverride(
        cascadeId: String,
        isPinned: Bool,
        ttl: TimeInterval = 15.0
    ) {
        guard !cascadeId.isEmpty else { return }
        pendingPinOverrideByCascadeId[cascadeId] = PendingPinOverride(
            isPinned: isPinned,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }

    internal func clearPendingPinOverride(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = pendingPinOverrideByCascadeId.keys.filter { key in
            key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
        }
        for key in keysToRemove {
            pendingPinOverrideByCascadeId.removeValue(forKey: key)
        }
    }

    internal func migratePendingPinOverride(from oldId: String, to newId: String) {
        guard !oldId.isEmpty, !newId.isEmpty, oldId != newId else { return }
        if let existing = pendingPinOverrideByCascadeId.removeValue(forKey: oldId) {
            pendingPinOverrideByCascadeId[newId] = existing
        }
    }

    internal func resolveMergedPinState(
        cascadeId: String,
        existingPinned: Bool,
        incoming: CascadeSummary,
        now: Date = Date()
    ) -> Bool {
        if !pendingPinOverrideByCascadeId.isEmpty {
            let matchedKey: String? = pendingPinOverrideByCascadeId[cascadeId] != nil
                ? cascadeId
                : pendingPinOverrideByCascadeId.keys.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
                })
            if let matchedKey, let override = pendingPinOverrideByCascadeId[matchedKey] {
                if override.expiresAt <= now
                    || (incoming.hasAuthoritativeAnnotations && incoming.isPinned == override.isPinned) {
                    pendingPinOverrideByCascadeId.removeValue(forKey: matchedKey)
                } else {
                    return override.isPinned
                }
            }
        }
        return incoming.hasAuthoritativeAnnotations ? incoming.isPinned : existingPinned
    }

    internal func resolveMergedArchiveState(
        existingArchived: Bool,
        incoming: CascadeSummary
    ) -> Bool {
        incoming.hasAuthoritativeAnnotations ? incoming.isArchived : (existingArchived || incoming.isArchived)
    }

    internal func recordPendingUnreadOverride(
        cascadeId: String,
        isUnread: Bool,
        ttl: TimeInterval = 45.0
    ) {
        guard !cascadeId.isEmpty else { return }
        pendingUnreadOverrideByCascadeId[cascadeId] = PendingUnreadOverride(
            isUnread: isUnread,
            expiresAt: Date().addingTimeInterval(ttl)
        )
    }

    internal func clearPendingUnreadOverride(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        let keysToRemove = pendingUnreadOverrideByCascadeId.keys.filter { key in
            key == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(key, cascadeId)
        }
        for key in keysToRemove {
            pendingUnreadOverrideByCascadeId.removeValue(forKey: key)
        }
    }

    internal func resolveMergedUnreadState(
        cascadeId: String,
        fallbackUnread: Bool,
        incoming: CascadeSummary,
        now: Date = Date()
    ) -> Bool {
        if !pendingUnreadOverrideByCascadeId.isEmpty {
            let matchedKey: String? = pendingUnreadOverrideByCascadeId[cascadeId] != nil
                ? cascadeId
                : pendingUnreadOverrideByCascadeId.keys.first(where: {
                    AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
                })
            if let matchedKey, let override = pendingUnreadOverrideByCascadeId[matchedKey] {
                if override.expiresAt <= now
                    || (incoming.hasAuthoritativeAnnotations && incoming.isUnread == override.isUnread) {
                    pendingUnreadOverrideByCascadeId.removeValue(forKey: matchedKey)
                } else {
                    return override.isUnread
                }
            }
        }
        return fallbackUnread
    }

    internal func resolveMergedPermissionPreset(
        existingPreset: AgentPermissionPreset?,
        incoming: CascadeSummary
    ) -> AgentPermissionPreset? {
        incoming.hasAuthoritativeAnnotations ? incoming.permissionPreset : (incoming.permissionPreset ?? existingPreset)
    }

    internal func syncAutoPinToBackend(
        cascadeId: String,
        instanceUuidOverride: String?,
        previousPinned: Bool,
        handledByNativeEngine: Bool
    ) async {
        guard !cascadeId.isEmpty,
              !cascadeId.hasPrefix("cas-"),
              !Self.esddFixtureCascadeIds.contains(cascadeId) else {
            return
        }
        recordPendingPinOverride(cascadeId: cascadeId, isPinned: true)
        if let idx = summaries.firstIndex(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        }) {
            summaries[idx].isPinned = true
            summaries[idx].hasAuthoritativeAnnotations = true
        }
        await projectionStore.saveProjectedSummaries(summaries)

        guard !isVerificationMode, !handledByNativeEngine else { return }
        let isLive = isLiveBackendActive
        do {
            if let engine = kmpEngine, engine.supportsNativePinSync {
                try await engine.pinConversation(
                    cascadeId: cascadeId,
                    isPinned: true,
                    instanceUuidOverride: instanceUuidOverride
                )
            } else if let client = rpcClient {
                try await client.pinCascade(
                    cascadeId: cascadeId,
                    isPinned: true,
                    instanceUuidOverride: instanceUuidOverride
                )
                await refreshHostCapabilitiesFromClient()
            }
        } catch {
            guard isLive else { return }
            clearPendingPinOverride(cascadeId: cascadeId)
            if let rIdx = summaries.firstIndex(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            }) {
                summaries[rIdx].isPinned = previousPinned
                await projectionStore.saveProjectedSummaries(summaries)
            }
            await handleLiveCapabilityWriteError(
                error,
                capability: .conversationAnnotations,
                fallbackActionLabel: "Auto-pinning conversation"
            )
        }
    }


    /// Clean, empty production store used on real devices (`launchVerifyCase() == nil`).
    /// Contains zero mock/demo conversations, projects, automations, or context chips.
    public static func makeLiveStore(
        projectionStore: LocalProjectionStore = LocalProjectionStore(),
        secretStore: any SecretStore = KeychainStore.shared,
        networkMonitor: any NetworkReachabilityMonitoring = NetworkPathObserver(),
        powerStateProvider: any PowerStateProviding = SystemPowerStateProvider(),
        preferencesStore: any KeyValuePreferencesStore = UserDefaultsPreferencesStore(),
        kmpEngine: (any AntigravityKmpEnginePort)? = nil
    ) -> AntigravitySessionStore {
        let placeholderHost = RemoteHostInstance(
            instanceId: "unpaired",
            hostname: "Antigravity Desktop",
            version: "",
            channel: .cloudRelay,
            endpointURL: URL(string: SAPISIDHashGenerator.defaultOrigin)!,
            isOnline: false,
            latencyMs: 0
        )
        let store = AntigravitySessionStore(
            hosts: [],
            activeHost: placeholderHost,
            projects: [],
            workspaces: [],
            selectedWorkspaceUri: "",
            summaries: [],
            automations: [],
            contextCandidates: [],
            questionSteps: [],
            activeQuestionStepIndex: 1,
            planChanges: [],
            planComments: [],
            activeCascadeId: "",
            stepsByCascadeId: [:],
            activeArtifacts: [],
            activeTurnDiffs: [],
            selectedDiffTurn: 1,
            selectedDiffFileIndex: 0,
            activeLineCommentDraft: "",
            selectedModelConfig: CascadeModelConfig.liveDefaultCatalog[0],
            availableModels: CascadeModelConfig.liveDefaultCatalog,
            availableAgents: ["Default"],
            projectionStore: projectionStore,
            secretStore: secretStore,
            networkMonitor: networkMonitor,
            powerStateProvider: powerStateProvider,
            preferencesStore: preferencesStore,
            kmpEngine: kmpEngine,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.isInitialSessionCheckComplete = false
        store.selectedProjectId = ""
        store.contextMenuTargetCascadeId = ""
        store.swipePreviewCascadeId = ""
        store.selectedArtifactPath = ""
        store.selectedDiffLineNumber = nil
        store.availableGitHubRepos = []
        store.composerAttachments = []
        store.withSuppressedDraftPersistence {
            store.composerDraftText = ""
        }
        store.hydratePersistedComposerDrafts()
        store.permissionRules = []
        store.connectionStatusText = "Not Connected"
        if let rawLocal = store.preferencesStore.string(forKey: Self.localPermissionDefaultsKey),
           let savedLocal = AgentPermissionPreset(rawValue: rawLocal) {
            store.localPermissionPreset = savedLocal
            store.appearancePreferences.globalPermissionPreset = savedLocal
            store.appearancePreferences.terminalSandboxEnabled = savedLocal.usesTerminalSandbox
        }
        if let rawRemote = store.preferencesStore.string(forKey: Self.remotePermissionDefaultsKey),
           let savedRemote = AgentPermissionPreset(rawValue: rawRemote) {
            store.remotePermissionPreset = savedRemote
        }
        if let rawAppearance = store.preferencesStore.string(forKey: Self.appearanceModeDefaultsKey),
           let savedAppearance = AppAppearanceMode(rawValue: rawAppearance) {
            store.appearancePreferences.appearanceMode = savedAppearance
        }
        if let rawLanguage = store.preferencesStore.string(forKey: Self.appLanguageDefaultsKey) {
            store.appearancePreferences.language = AppLanguage.fromTag(rawLanguage)
        }
        if let rawUserName = store.preferencesStore.string(forKey: Self.userDisplayNameDefaultsKey),
           let savedUserName = UserGreetingFormatter.formatGreetingName(rawUserName) {
            store.userDisplayName = savedUserName
        }
        return store
    }
}
