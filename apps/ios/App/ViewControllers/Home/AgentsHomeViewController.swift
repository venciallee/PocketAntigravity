import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE01_AGENTS_HOME`: Minimalist New Conversation Home (`docs/ue/ios/Main.png`).
/// - Top bar: Left sidebar trigger (`btn-sidebar`), centered Host Switcher capsule (`host-switcher-pill`),
///   right Global Search trigger (`btn-global-search`).
/// - Center: Dynamic hero greeting (`Welcome back, <name>.`, or nameless fallback) + subtle subtitle (`Your personal dev agent`).
/// - Bottom: Compact amber `Needs approval` banner (when an agent awaits approval) + docked outer
///   project/branch selector wrapping `ChatComposerView`.
public struct AgentsHomeViewController: View {
    @Bindable public var store: AntigravitySessionStore

    public var onSelectTab: ((ShellTab) -> Void)?
    public var onOpenSidebar: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenNewProject: (() -> Void)?
    public var onOpenContextMenuPreview: (() -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenSettings: (() -> Void)?

    public typealias HostFilterTarget = AgentsHostFilterScope

    private let initialShowGlobalSearch: Bool
    @State private var activeHomeSheet: HomeModalSheet?
    @State private var pendingOpenConversationId: String? = nil
    @State private var hasTriggeredInitialGlobalSearch: Bool = false
    @State private var homeDraftText: String
    @State private var homeCanvasHeight: CGFloat = 480
    @State private var isHomeMentionPopupDismissed: Bool = false
    @State private var isHomeSlashPopupForced: Bool = false

    private enum HomeModalSheet: String, Identifiable {
        case globalSearch
        case displayOptions
        case newProject
        case contextMenu
        case googleSignIn
        case pendingApprovals

        var id: String { rawValue }
    }

    public init(
        store: AntigravitySessionStore,
        initialShowGlobalSearch: Bool = false,
        onSelectTab: ((ShellTab) -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenNewProject: (() -> Void)? = nil,
        onOpenContextMenuPreview: (() -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil
    ) {
        self.store = store
        self.initialShowGlobalSearch = initialShowGlobalSearch
        self.onSelectTab = onSelectTab
        self.onOpenSidebar = onOpenSidebar
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
        self.onOpenConversation = onOpenConversation
        self.onOpenSettings = onOpenSettings
        self._homeDraftText = State(initialValue: store.homeDraftText)
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var selectedHost: AgentsHostFilterScope {
        store.selectedHostScope
    }

    private var usesLiveStoreData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var waitingApprovalConversations: [CascadeSummary] {
        store.summaries.filter {
            !$0.isArchived
                && !store.isUnsentLocalNewConversation($0.cascadeId)
                && ($0.status == .waiting
                    || $0.status == .blocked
                    || !($0.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                    || !$0.pendingWaitingSteps.isEmpty)
                && (!usesLiveStoreData || store.summaryMatchesHostScope($0))
        }
    }

    private var selectableProjects: [ProjectWorkspace] {
        let scoped = store.projects.filter { proj in
            !proj.isNoProject && store.projectMatchesHostScope(proj)
        }
        if usesLiveStoreData {
            return scoped
        }
        if !scoped.isEmpty { return scoped }
        let fallbackFixtures = [
            ProjectWorkspace(
                id: "ledger-svc",
                name: "ledger-svc",
                pathDisplay: "~/code/ledger-svc",
                workspaceUri: "file:///Users/alex/code/ledger-svc",
                runtime: .macBookPro,
                hostName: "MacBook Pro",
                activeBranch: "main"
            ),
            ProjectWorkspace(
                id: "web-console",
                name: "acme/web-console",
                pathDisplay: "Cloud · acme/web-console",
                workspaceUri: "cloud://acme/web-console",
                runtime: .cloud,
                hostName: "Antigravity Cloud",
                activeBranch: "main"
            )
        ]
        let scopedFallback = fallbackFixtures.filter { store.projectMatchesHostScope($0) }
        return scopedFallback.isEmpty ? fallbackFixtures : scopedFallback
    }

    private var isExplicitNoProjectSelected: Bool {
        AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId)
    }

    private var resolvedSelectedProject: ProjectWorkspace? {
        if isExplicitNoProjectSelected {
            return nil
        }
        let currentId = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !currentId.isEmpty {
            if let match = selectableProjects.first(where: { $0.id == currentId }) {
                return match
            }
            if let match = selectableProjects.first(where: { $0.name == currentId }) {
                return match
            }
        }
        if selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected) {
            return selectableProjects.first(where: { $0.runtime == .cloud })
        }
        return selectableProjects.first(where: { $0.runtime != .cloud }) ?? selectableProjects.first
    }

    private var isSelectedProjectCloud: Bool {
        if let project = resolvedSelectedProject {
            return project.runtime == .cloud
        }
        return selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected)
    }

    private func syncSelectedProjectWithLiveStore() {
        if usesLiveStoreData {
            store.reconcileSelectedProjectForCurrentHostScope()
            return
        }
        if AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId) {
            let normalized = AntigravityCloudDetector.noProjectDisplayName
            if store.selectedProjectId != normalized {
                store.selectedProjectId = normalized
            }
            if !store.selectedWorkspaceUri.isEmpty {
                store.selectedWorkspaceUri = ""
            }
            return
        }
        if let resolved = resolvedSelectedProject {
            if store.selectedProjectId.isEmpty {
                store.selectedProjectId = resolved.id
            }
            if store.selectedWorkspaceUri != resolved.workspaceUri {
                store.selectedWorkspaceUri = resolved.workspaceUri
            }
        }
    }

    private var activeHomeSlashCommands: [SlashCommandItem] {
        guard !store.isSlashPopupDismissedManually else { return [] }
        if isHomeSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: isSelectedProjectCloud,
                isNewConversation: true
            )
        }
        return store.filteredSlashCommands(
            for: homeDraftText,
            isRemoteOverride: isSelectedProjectCloud,
            isNewConversation: true
        )
    }

    private func dismissHomeKeyboard() {
        #if canImport(UIKit)
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        #endif
    }

    private func handleHomeSlashSelection(_ cmd: SlashCommandItem) {
        isHomeSlashPopupForced = false
        if cmd.executionKind == .clientAction {
            homeDraftText = ""
            dismissHomeKeyboard()
            _ = store.executeImmediateSlashClientAction(cmd)
            return
        }
        homeDraftText = SlashCommandItem.applySelection(cmd, toDraft: homeDraftText)
    }

    private var activeHomeMentionWorkspaceUri: String {
        if isExplicitNoProjectSelected {
            return ""
        }
        if let ws = resolvedSelectedProject?.workspaceUri, !ws.isEmpty {
            return ws
        }
        return store.selectedWorkspaceUri
    }

    private var activeHomeMentionContext: MentionMatchContext? {
        guard !isHomeMentionPopupDismissed, activeHomeSlashCommands.isEmpty else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: homeDraftText)
    }

    private func handleHomeMentionSelection(_ candidate: ContextCandidateItem) {
        let chip = MentionAutocompleteEngine.toAttachmentChip(
            candidate: candidate,
            workspaceUri: activeHomeMentionWorkspaceUri
        )
        if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
            store.composerAttachments.append(chip)
        }
        homeDraftText = MentionAutocompleteEngine.applySelection(toDraft: homeDraftText)
    }

    public var body: some View {
        let slashMatches = activeHomeSlashCommands
        let mentionContext = activeHomeMentionContext
        let isAutocompleteOpen = !slashMatches.isEmpty || mentionContext != nil
        let popupAnimationKey = "\(slashMatches.map(\.id).joined(separator: ","))|\(mentionContext?.query ?? "")"
        let popupMaxHeight = min(340, max(120, homeCanvasHeight - 24))

        VStack(spacing: 0) {
            topNavigationBar
                .padding(.horizontal, 14)
                .padding(.top, 8)

            // Main Home Canvas: Status/Error Banners + Centered Hero Greeting (`Main.png`).
            // Avoid wrapping the docked composer in a `GeometryReader` + fixed-frame `ZStack`
            // so SwiftUI's native keyboard safe-area avoidance keeps the composer above the keyboard.
            ZStack {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture {
                        dismissHomeKeyboard()
                    }
                    .accessibilityHidden(true)

                VStack(spacing: 0) {
                    if store.isInteractiveDemoMode {
                        Button {
                            Task {
                                await store.exitInteractiveDemoMode()
                            }
                        } label: {
                            HStack(spacing: 10) {
                                Circle()
                                    .fill(AntigravityTheme.accentPeriwinkle)
                                    .frame(width: 8, height: 8)
                                Text(lang.t("Offline Demo · Sample data", "离线演示模式 · 本地示例数据"))
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                    .lineLimit(1)
                                Spacer(minLength: 8)
                                Text(lang.t("Pair Host", "配对主机"))
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .accessibilityIdentifier("btn-exit-demo-mode")
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .frame(maxWidth: .infinity)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(AntigravityTheme.surfaceCard)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.35), lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, 16)
                        .padding(.top, 10)
                        .accessibilityIdentifier("home-demo-mode-banner")
                    }

                    if store.shouldShowHomeCloudReauthBanner {
                        googleSessionExpiredBanner
                            .padding(.horizontal, 16)
                            .padding(.top, 10)
                    } else if usesLiveStoreData,
                              let syncErr = store.connectionErrorText,
                              syncErr.contains("Cloud state sync failed") {
                        cloudSyncErrorBanner(syncErr)
                            .padding(.horizontal, 16)
                            .padding(.top, 10)
                    }

                    Spacer(minLength: 8)

                    // Centered Hero Greeting (`Main.png`)
                    VStack(spacing: 8) {
                        Text(store.homeHeroGreetingText)
                            .font(.system(size: 30, weight: .bold))
                            .tracking(-0.5)
                            .lineSpacing(3)
                            .multilineTextAlignment(.center)
                            .minimumScaleFactor(0.72)
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .accessibilityIdentifier("home-hero-greeting")

                        Text(store.homeHeroSubtitleText)
                            .font(.system(size: 15, weight: .regular))
                            .multilineTextAlignment(.center)
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .accessibilityIdentifier("home-hero-subtitle")
                    }
                    .padding(.horizontal, 28)

                    Spacer(minLength: 8)
                }
                .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity)
                .antigravityDismissKeyboardOnTap(isEnabled: !isAutocompleteOpen)
            }
            .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity)
            .clipped()
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.height
            } action: { newHeight in
                if newHeight > 1, abs(homeCanvasHeight - newHeight) > 1 {
                    homeCanvasHeight = newHeight
                }
            }
            .overlay(alignment: .bottom) {
                if !slashMatches.isEmpty {
                    SlashCommandAutocompletePopupView(
                        commands: slashMatches,
                        language: lang,
                        maxHeight: popupMaxHeight,
                        onSelect: { cmd in
                            handleHomeSlashSelection(cmd)
                        },
                        onDismiss: {
                            store.isSlashPopupDismissedManually = true
                            isHomeSlashPopupForced = false
                        }
                    )
                    .padding(.horizontal, 14)
                    .padding(.bottom, 10)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                } else if let mentionContext {
                    ComposerMentionAutocompleteHostView(
                        store: store,
                        mentionContext: mentionContext,
                        isCloudSession: isSelectedProjectCloud,
                        workspaceUri: activeHomeMentionWorkspaceUri,
                        instanceUuidOverride: resolvedSelectedProject?.originInstanceUuid,
                        activeCascadeIdOverride: "",
                        language: lang,
                        maxHeight: popupMaxHeight,
                        onSelectCandidate: { candidate in
                            handleHomeMentionSelection(candidate)
                        },
                        onSelectGoogleDrive: {
                            if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                                let base = MentionAutocompleteEngine.applySelection(toDraft: homeDraftText)
                                homeDraftText = MentionAutocompleteEngine.appendMentionTrigger(toDraft: base, token: "@drive:")
                                isHomeMentionPopupDismissed = false
                            } else {
                                isHomeMentionPopupDismissed = true
                                dismissHomeKeyboard()
                                store.openGlobalCustomizations()
                            }
                        },
                        onDismiss: {
                            isHomeMentionPopupDismissed = true
                        }
                    )
                    .padding(.horizontal, 14)
                    .padding(.bottom, 10)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.easeOut(duration: 0.16), value: popupAnimationKey)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 10) {
                let pendingApprovals = waitingApprovalConversations
                if !isAutocompleteOpen, !pendingApprovals.isEmpty {
                    needsApprovalBanner(pendingApprovals)
                }

                homeComposerContainer
            }
            .padding(.horizontal, 14)
            .padding(.bottom, 10)
            .antigravityReadableContentWidth()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AntigravityTheme.canvasObsidian)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("agents-home-screen")
        .onAppear {
            if homeDraftText != store.homeDraftText {
                homeDraftText = store.homeDraftText
            }
            syncSelectedProjectWithLiveStore()
            if initialShowGlobalSearch && !hasTriggeredInitialGlobalSearch {
                hasTriggeredInitialGlobalSearch = true
                DispatchQueue.main.async {
                    activeHomeSheet = .globalSearch
                }
            }
        }
        .onChange(of: homeDraftText) { _, newValue in
            if store.homeDraftText != newValue {
                store.homeDraftText = newValue
            }
            store.isSlashPopupDismissedManually = false
            isHomeMentionPopupDismissed = false
            isHomeSlashPopupForced = false
        }
        .onChange(of: store.homeDraftText) { _, newValue in
            if homeDraftText != newValue {
                homeDraftText = newValue
            }
        }
        .onChange(of: store.selectedHostScope) { _, _ in
            // Live `store.selectHostScope(_:)` already reconciles the selected project synchronously;
            // avoid running a duplicate `UserDefaults` decode & project scan on the same frame.
            if !usesLiveStoreData {
                syncSelectedProjectWithLiveStore()
            }
        }
        .onChange(of: store.activeHost.instanceId) { _, _ in
            syncSelectedProjectWithLiveStore()
        }
        .onChange(of: store.projects.map { "\($0.id):\($0.runtime.rawValue):\($0.originInstanceUuid ?? ""):\($0.hostName)" }) { _, _ in
            syncSelectedProjectWithLiveStore()
        }
        .onChange(of: store.selectedProjectId) { _, newProjectId in
            if AntigravityCloudDetector.isExplicitNoProjectSelection(newProjectId) {
                if !store.selectedWorkspaceUri.isEmpty {
                    store.selectedWorkspaceUri = ""
                }
            } else if let matched = selectableProjects.first(where: { $0.id == newProjectId }) {
                if store.selectedWorkspaceUri != matched.workspaceUri {
                    store.selectedWorkspaceUri = matched.workspaceUri
                }
            } else if newProjectId.isEmpty {
                syncSelectedProjectWithLiveStore()
            }
        }
        .sheet(item: $activeHomeSheet, onDismiss: {
            if let cid = pendingOpenConversationId {
                pendingOpenConversationId = nil
                triggerOpenConversation(cid)
            }
        }) { modal in
            switch modal {
            case .globalSearch:
                GlobalConversationSearchSheet(
                    store: store,
                    onSelectConversation: { cid in
                        pendingOpenConversationId = cid
                        activeHomeSheet = nil
                    },
                    onSelectProject: { slug in
                        activeHomeSheet = nil
                        store.selectProject(slug)
                    },
                    onDismiss: {
                        activeHomeSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)

            case .displayOptions:
                DisplayOptionsSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeHomeSheet = nil }
                )
                .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large], dragIndicator: .visible)

            case .newProject:
                CreateProjectSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeHomeSheet = nil }
                )
                .antigravityLiquidGlassSheet(detents: [.large], dragIndicator: .visible)

            case .contextMenu:
                ConversationContextPreviewMenu(store: store, onDismiss: { activeHomeSheet = nil })
                    .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)

            case .googleSignIn:
                let targetURL = store.lastScannedRelayURL.isEmpty
                    ? store.activeHost.endpointURL.absoluteString
                    : store.lastScannedRelayURL
                CloudRelaySignInSheet(
                    targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                    clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                            scannedInput: targetURL,
                            webViewFinalURL: finalURL
                        )
                        store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                        activeHomeSheet = nil
                        Task {
                            _ = await store.connectCloudRelay(
                                relayURLString: effectiveURL,
                                sessionCookie: cookieHeader,
                                authUser: detectedAuthUser,
                                relayApiKey: detectedRelayApiKey,
                                ignoreCachedRelayApiKey: true
                            )
                        }
                    },
                    onDismiss: {
                        activeHomeSheet = nil
                    }
                )

            case .pendingApprovals:
                HomePendingApprovalsSheet(
                    store: store,
                    waitingConversations: waitingApprovalConversations,
                    onSelectConversation: { cid in
                        pendingOpenConversationId = cid
                        activeHomeSheet = nil
                    },
                    onDismiss: {
                        activeHomeSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
            }
        }
    }

    // MARK: - Top Bar (Sidebar Trigger + Centered Host Pill + Search Trigger)

    private var topNavigationBar: some View {
        HStack(spacing: 8) {
            Button {
                if let onOpenSidebar {
                    onOpenSidebar()
                } else {
                    withAnimation(.spring(duration: 0.34, bounce: 0.0)) {
                        store.isSidebarPresented = true
                    }
                }
            } label: {
                Image(systemName: "sidebar.left")
                    .font(.system(size: 19, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .overlay(alignment: .topTrailing) {
                        if !store.lastFailedSendByCascadeId.isEmpty {
                            Circle()
                                .fill(AntigravityTheme.statusError)
                                .frame(width: 7, height: 7)
                                .offset(x: 3, y: -2)
                                .accessibilityIdentifier("sidebar-trigger-failed-dot")
                        }
                    }
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .layoutPriority(1)
            .accessibilityLabel(lang.t("Open sidebar", "打开侧边栏"))
            .accessibilityIdentifier("btn-sidebar")

            // Centered Host Switcher Capsule isolated in its own view so unrelated Home
            // updates (summaries, draft edits, composer height) never rebuild or diff `UIMenu`.
            HomeHostSwitcherMenuView(
                store: store,
                onOpenGoogleSignIn: {
                    activeHomeSheet = .googleSignIn
                },
                onOpenSettings: onOpenSettings
            )

            Button {
                activeHomeSheet = .globalSearch
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 18, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt, alignment: .trailing)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .layoutPriority(1)
            .accessibilityLabel(lang.t("Search conversations", "搜索对话"))
            .accessibilityIdentifier("btn-global-search")
        }
    }

    // MARK: - Waiting Approval Banner (Zero-Shadow Liquid Glass Pill)

    private func needsApprovalBanner(_ summaries: [CascadeSummary]) -> some View {
        let first = summaries[0]
        let count = summaries.count
        let isMultiple = count > 1
        return Button {
            AntigravityHaptics.selection()
            if isMultiple {
                dismissHomeKeyboard()
                activeHomeSheet = .pendingApprovals
            } else {
                triggerOpenConversation(first.cascadeId)
            }
        } label: {
            HStack(spacing: 9) {
                Circle()
                    .fill(AntigravityTheme.statusWaiting)
                    .frame(width: 8, height: 8)

                HStack(spacing: 0) {
                    Text(lang.t("Needs approval", "需要审批"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(" · \(store.displayTitle(for: first))")
                        .font(.system(size: 14, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if isMultiple {
                    Text("\(count)")
                        .font(.system(size: 12, weight: .bold).monospacedDigit())
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .padding(.horizontal, 7.5)
                        .padding(.vertical, 2.5)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.statusWaiting.opacity(0.14))
                        )
                        .accessibilityIdentifier("banner-needs-approval-count")
                }

                Image(systemName: isMultiple ? "chevron.up" : "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textSecondary)
            }
            .padding(.horizontal, 15)
            .frame(maxWidth: .infinity, minHeight: 44)
            .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.975))
        .accessibilityIdentifier("banner-needs-approval")
    }

    // MARK: - Docked Project/Branch Selector + Composer (`Main.png`)

    private var homeComposerContainer: some View {
        VStack(alignment: .leading, spacing: 8) {
            HomeComposerProjectSelectorBarView(
                store: store,
                onOpenNewProject: {
                    if let onOpenNewProject {
                        onOpenNewProject()
                    } else {
                        activeHomeSheet = .newProject
                    }
                }
            )
            .padding(.horizontal, 12)
            .padding(.top, 10)

            ChatComposerView(
                store: store,
                placeholderOverride: lang.t("Ask anything, @ to mention, / for actions", "输入任何内容，@ 引用上下文，/ 快捷操作"),
                isHomeComposer: true,
                isRemoteSessionOverride: isSelectedProjectCloud,
                externalDraftText: $homeDraftText,
                presentsInlineSlashPopup: false,
                presentsInlineMentionPopup: false,
                onRequestOpenMentions: { token in
                    isHomeSlashPopupForced = false
                    homeDraftText = MentionAutocompleteEngine.appendMentionTrigger(toDraft: homeDraftText, token: token)
                    isHomeMentionPopupDismissed = false
                },
                onRequestOpenActions: {
                    isHomeMentionPopupDismissed = true
                    store.isSlashPopupDismissedManually = false
                    if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: homeDraftText) {
                        homeDraftText = prepared
                        isHomeSlashPopupForced = false
                    } else {
                        isHomeSlashPopupForced = true
                    }
                },
                onSubmitDraft: { promptText in
                    homeDraftText = ""
                    store.homeDraftText = ""
                    let slug: String = {
                        if isExplicitNoProjectSelected {
                            return AntigravityCloudDetector.noProjectDisplayName
                        }
                        return resolvedSelectedProject?.id
                            ?? (usesLiveStoreData ? AntigravityCloudDetector.noProjectDisplayName : "ledger-svc")
                    }()
                    let attachments = store.composerAttachments
                    let workflowPrefix = store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let trimmedPrompt = promptText.trimmingCharacters(in: .whitespacesAndNewlines)
                    let combinedPrompt: String = {
                        if workflowPrefix.isEmpty { return trimmedPrompt }
                        if trimmedPrompt.isEmpty { return workflowPrefix }
                        if trimmedPrompt.lowercased().hasPrefix(workflowPrefix.lowercased()) { return trimmedPrompt }
                        return "\(workflowPrefix) \(trimmedPrompt)"
                    }()
                    store.composerWorkflowCommand = nil
                    let cleanTitle = String(combinedPrompt.prefix(48))
                    let fallbackTitle = attachments.first?.label ?? lang.t("New Conversation", "新建对话")
                    _ = store.createConversationInProject(
                        slug,
                        title: cleanTitle.isEmpty ? fallbackTitle : cleanTitle,
                        initialPrompt: combinedPrompt,
                        initialAttachments: attachments,
                        isCloudOverride: isSelectedProjectCloud
                    )
                }
            )
            .padding(.horizontal, 6)
            .padding(.bottom, 6)
        }
        .background(
            RoundedRectangle(cornerRadius: 26, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 26, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private var googleSessionExpiredBanner: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.statusWaiting)
                Text(lang.t("Google sign-in session expired. Tap below to sign in again.", "Google 登录会话已过期，请点击下方重新登录。"))
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Button {
                activeHomeSheet = .googleSignIn
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "person.crop.circle.badge.checkmark")
                        .font(.system(size: 13.5, weight: .semibold))
                    Text(lang.t("Sign in with Google Again", "重新登录 Google"))
                        .font(.system(size: 13.5, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .padding(.horizontal, 14)
                .frame(minHeight: 36)
                .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-home-google-reauth")
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.statusWaiting.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.32), lineWidth: 1)
        )
        .accessibilityIdentifier("home-google-auth-expired-banner")
    }

    private func cloudSyncErrorBanner(_ message: String) -> some View {
        HStack(spacing: 10) {
            Circle()
                .fill(AntigravityTheme.statusError)
                .frame(width: 7, height: 7)
            Text(
                lang.t(
                    message,
                    "Antigravity 云端状态同步重试 3 次后失败，请点击重试或下拉刷新。"
                )
            )
            .font(.system(size: 13, weight: .medium))
            .foregroundStyle(AntigravityTheme.textPrimary)
            .lineLimit(3)
            .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                store.connectionErrorText = nil
                Task {
                    _ = await store.refreshConversationsForHostScope(selectedHost, forceFullSync: true)
                }
            } label: {
                Text(lang.t("Retry", "重试"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 10)
                    .frame(minHeight: 32)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-home-cloud-sync-retry")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.statusError.opacity(0.35), lineWidth: 1)
        )
        .accessibilityIdentifier("home-cloud-sync-error-banner")
    }

    private func triggerOpenConversation(_ id: String) {
        if let onOpenConversation {
            onOpenConversation(id)
        } else {
            store.selectCascade(id)
        }
    }
}

/// Isolated project + branch `Menu` bar above `ChatComposerView` so unrelated Home updates
/// (draft typing, approval banners, canvas height) never re-evaluate or diff `UIMenu`, and
/// selecting a project or branch never destroys the `Menu` anchor mid-collapse or rebuilds
/// the entire `AgentsHomeViewController` + `ChatComposerView` tree on the collapse frame.
private struct HomeComposerProjectSelectorBarView: View {
    @Bindable var store: AntigravitySessionStore
    var onOpenNewProject: () -> Void

    @State private var selectedBranchOption: String = "Repo default"
    @State private var deferredProjectSelectTask: Task<Void, Never>?
    @State private var deferredBranchSelectTask: Task<Void, Never>?

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var selectedHost: AgentsHostFilterScope {
        store.selectedHostScope
    }

    private var usesLiveStoreData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var selectedHostDisplayName: String {
        switch selectedHost {
        case .antigravityCloud:
            return "Antigravity Cloud"
        case .localHost(let id, let name):
            return store.resolvedHostName(forInstanceUuid: id, fallback: name)
        case .allHosts:
            if store.hasPairedBackend {
                if store.isCloudOnlyConnected {
                    return "Antigravity Cloud"
                }
                return store.pairedLocalHosts.count > 1 ? lang.t("All Hosts", "全部主机") : store.activeHost.hostname
            }
            return store.isVerificationMode ? store.activeHost.hostname : lang.t("Desktop", "桌面设备")
        }
    }

    private func localizedBranchOptionLabel(_ raw: String) -> String {
        switch raw {
        case "Repo default": return lang.t("Repo default", "仓库默认")
        case "New worktree": return lang.t("New worktree", "新建 Worktree")
        default: return raw
        }
    }

    private var selectableProjects: [ProjectWorkspace] {
        let scoped = store.projects.filter { proj in
            !proj.isNoProject && store.projectMatchesHostScope(proj)
        }
        if usesLiveStoreData {
            return scoped
        }
        if !scoped.isEmpty { return scoped }
        let fallbackFixtures = [
            ProjectWorkspace(
                id: "ledger-svc",
                name: "ledger-svc",
                pathDisplay: "~/code/ledger-svc",
                workspaceUri: "file:///Users/alex/code/ledger-svc",
                runtime: .macBookPro,
                hostName: "MacBook Pro",
                activeBranch: "main"
            ),
            ProjectWorkspace(
                id: "web-console",
                name: "acme/web-console",
                pathDisplay: "Cloud · acme/web-console",
                workspaceUri: "cloud://acme/web-console",
                runtime: .cloud,
                hostName: "Antigravity Cloud",
                activeBranch: "main"
            )
        ]
        let scopedFallback = fallbackFixtures.filter { store.projectMatchesHostScope($0) }
        return scopedFallback.isEmpty ? fallbackFixtures : scopedFallback
    }

    private var isExplicitNoProjectSelected: Bool {
        AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId)
    }

    private var resolvedSelectedProject: ProjectWorkspace? {
        if isExplicitNoProjectSelected {
            return nil
        }
        let currentId = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !currentId.isEmpty {
            if let match = selectableProjects.first(where: { $0.id == currentId }) {
                return match
            }
            if let match = selectableProjects.first(where: { $0.name == currentId }) {
                return match
            }
        }
        if selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected) {
            return selectableProjects.first(where: { $0.runtime == .cloud })
        }
        return selectableProjects.first(where: { $0.runtime != .cloud }) ?? selectableProjects.first
    }

    private var isShowingProjectLoadingPlaceholder: Bool {
        guard resolvedSelectedProject == nil, !isExplicitNoProjectSelected, usesLiveStoreData else {
            return false
        }
        if store.isSwitchingHost {
            return true
        }
        let isCloudScoped = (selectedHost == .antigravityCloud)
            || (selectedHost == .allHosts && store.isCloudOnlyConnected)
        if isCloudScoped && store.hasCompletedCloudSync {
            return false
        }
        return store.isRefreshingSelectedHost
    }

    private var resolvedSelectedProjectTitle: String {
        if isExplicitNoProjectSelected {
            return lang.t("No Project", "无项目")
        }
        if let project = resolvedSelectedProject {
            return project.name
        }
        if usesLiveStoreData {
            if isShowingProjectLoadingPlaceholder {
                return lang.t("Loading...", "加载中...")
            }
            return lang.t("No Project", "无项目")
        }
        return "ledger-svc"
    }

    private var isSelectedProjectCloud: Bool {
        if let project = resolvedSelectedProject {
            return project.runtime == .cloud
        }
        return selectedHost == .antigravityCloud || (selectedHost == .allHosts && store.isCloudOnlyConnected)
    }

    /// Defers live project selection past UIKit's `UIMenu` collapse morph so the anchor label does
    /// not resize/re-layout or run synchronous `UserDefaults` + JSON encoding mid-collapse.
    private func selectHomeProjectAfterMenuCollapse(_ projectSlug: String, workspaceUri: String) {
        deferredProjectSelectTask?.cancel()
        if store.isVerificationMode {
            store.selectHomeProject(projectSlug, workspaceUri: workspaceUri)
            return
        }
        deferredProjectSelectTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            store.selectHomeProject(projectSlug, workspaceUri: workspaceUri)
        }
    }

    private func selectBranchOptionAfterMenuCollapse(_ option: String) {
        guard selectedBranchOption != option else { return }
        deferredBranchSelectTask?.cancel()
        if store.isVerificationMode {
            selectedBranchOption = option
            return
        }
        deferredBranchSelectTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            selectedBranchOption = option
        }
    }

    var body: some View {
        let projects = selectableProjects
        let selectedProject = resolvedSelectedProject
        let isCloud = isSelectedProjectCloud
        let isNoProjectActive = isExplicitNoProjectSelected
            || (selectedProject == nil && usesLiveStoreData && !isShowingProjectLoadingPlaceholder)

        HStack(spacing: 12) {
            Menu {
                Button {
                    selectHomeProjectAfterMenuCollapse(
                        AntigravityCloudDetector.noProjectDisplayName,
                        workspaceUri: ""
                    )
                } label: {
                    if isNoProjectActive {
                        Label(lang.t("No Project", "无项目"), systemImage: "checkmark")
                    } else {
                        Label(lang.t("No Project", "无项目"), systemImage: "folder.badge.minus")
                    }
                }
                .accessibilityIdentifier("home-project-option-no-project")

                Divider()

                if projects.isEmpty && usesLiveStoreData {
                    Button {} label: {
                        Text(
                            (store.isSwitchingHost || store.isRefreshingSelectedHost)
                                ? lang.t("Syncing repositories...", "正在同步仓库...")
                                : lang.t("No repositories on \(selectedHostDisplayName)", "\(selectedHostDisplayName) 上暂无仓库")
                        )
                    }
                    .disabled(true)

                    Button {
                        Task {
                            _ = await store.refreshConversationsForHostScope(selectedHost, forceFullSync: true)
                        }
                    } label: {
                        Label(lang.t("Sync Repositories", "同步仓库"), systemImage: "arrow.clockwise")
                    }
                } else {
                    let localProjects = projects.filter { $0.runtime != .cloud }
                    let cloudProjects = projects.filter { $0.runtime == .cloud }
                    if !localProjects.isEmpty {
                        Section(lang.t("Local", "本地")) {
                            ForEach(localProjects) { proj in
                                Button {
                                    selectHomeProjectAfterMenuCollapse(proj.id, workspaceUri: proj.workspaceUri)
                                } label: {
                                    if proj.id == selectedProject?.id {
                                        Label(proj.name, systemImage: "checkmark")
                                    } else {
                                        Label(proj.name, systemImage: "folder")
                                    }
                                }
                            }
                        }
                    }
                    if !cloudProjects.isEmpty {
                        Section(lang.t("Cloud", "云端")) {
                            ForEach(cloudProjects) { proj in
                                Button {
                                    selectHomeProjectAfterMenuCollapse(proj.id, workspaceUri: proj.workspaceUri)
                                } label: {
                                    if proj.id == selectedProject?.id {
                                        Label(proj.name, systemImage: "checkmark")
                                    } else {
                                        Label(proj.name, systemImage: "cloud")
                                    }
                                }
                            }
                        }
                    }
                }
                Divider()
                Button {
                    onOpenNewProject()
                } label: {
                    Label(lang.t("New Project...", "新建项目..."), systemImage: "folder.badge.plus")
                }
            } label: {
                HStack(spacing: 6) {
                    Image(
                        systemName: selectedProject == nil
                            ? "folder.badge.minus"
                            : (isCloud ? "cloud.fill" : "folder")
                    )
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(
                        (selectedProject != nil && isCloud)
                            ? AntigravityTheme.accentPeriwinkle
                            : AntigravityTheme.textSecondary
                    )
                    .fixedSize()
                    Text(resolvedSelectedProjectTitle)
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textBody)
                        .lineLimit(1)
                        .truncationMode(.tail)
                        .layoutPriority(-1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .fixedSize()
                }
                .frame(minHeight: 34)
                .contentShape(Rectangle())
            }
            .accessibilityValue(isCloud ? "cloud" : "local")
            .accessibilityIdentifier("home-project-selector")

            if selectedProject != nil {
                Menu {
                    ForEach(["Repo default", "main", "New worktree"], id: \.self) { opt in
                        Button {
                            selectBranchOptionAfterMenuCollapse(opt)
                        } label: {
                            if opt == selectedBranchOption {
                                Label(localizedBranchOptionLabel(opt), systemImage: "checkmark")
                            } else {
                                Text(localizedBranchOptionLabel(opt))
                            }
                        }
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.triangle.branch")
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                        Text(localizedBranchOptionLabel(selectedBranchOption))
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textBody)
                            .lineLimit(1)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                    .frame(minHeight: 34)
                    .contentShape(Rectangle())
                }
                .fixedSize(horizontal: true, vertical: false)
                .layoutPriority(1)
                .accessibilityIdentifier("home-branch-selector")
            }

            Spacer(minLength: 0)
        }
        .onDisappear {
            deferredProjectSelectTask?.cancel()
            deferredProjectSelectTask = nil
            deferredBranchSelectTask?.cancel()
            deferredBranchSelectTask = nil
        }
    }
}

/// Isolated top Host Switcher `Menu` pill so unrelated `AgentsHomeViewController` updates
/// (conversation summaries, composer drafts, autocomplete geometry) never re-evaluate or diff
/// UIKit's `UIMenu` during Liquid Glass expand/collapse morph animations.
private struct HomeHostSwitcherMenuView: View {
    @Bindable var store: AntigravitySessionStore
    var onOpenGoogleSignIn: () -> Void
    var onOpenSettings: (() -> Void)?

    @Environment(\.displayScale) private var displayScale
    @Environment(\.colorScheme) private var colorScheme
    @State private var deferredSwitchTask: Task<Void, Never>?

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var selectedHost: AgentsHostFilterScope {
        store.selectedHostScope
    }

    private var pairedLocalHosts: [RemoteHostInstance] {
        store.pairedLocalHosts
    }

    private func selectedLocalHostResolvedName(id: String, fallback: String) -> String {
        store.resolvedHostName(forInstanceUuid: id, fallback: fallback)
    }

    private func isLocalHostOnline(_ host: RemoteHostInstance) -> Bool {
        store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
    }

    private var isSelectedHostOnline: Bool {
        switch selectedHost {
        case .antigravityCloud:
            guard store.isDeviceNetworkReachable else { return false }
            if store.activeHost.channel == .cloudRelay {
                return !store.hasPairedBackend || (store.isCloudOnline && !store.isCloudReauthRequired)
            }
            return !store.hasPairedBackend || (store.isLiveBackendConnected && store.activeHost.isOnline)
        case .localHost(let id, let name):
            if !store.hasPairedBackend { return true }
            return store.isLocalHostOnline(instanceId: id, hostname: name)
        case .allHosts:
            if !store.hasPairedBackend { return true }
            guard store.isDeviceNetworkReachable else { return false }
            if store.hasAnyOnlineLocalHost {
                return true
            }
            return store.isCloudOnlyConnected
        }
    }

    private var selectedHostDisplayName: String {
        switch selectedHost {
        case .antigravityCloud:
            return "Antigravity Cloud"
        case .localHost(let id, let name):
            return selectedLocalHostResolvedName(id: id, fallback: name)
        case .allHosts:
            if store.hasPairedBackend {
                if store.isCloudOnlyConnected {
                    return "Antigravity Cloud"
                }
                return pairedLocalHosts.count > 1 ? lang.t("All Hosts", "全部主机") : store.activeHost.hostname
            }
            return store.isVerificationMode ? store.activeHost.hostname : lang.t("Desktop", "桌面设备")
        }
    }

    private var isConnectingToHost: Bool {
        if selectedHost == .antigravityCloud && store.activeHost.channel == .cloudRelay && store.isCloudOnline && !store.isCloudReauthRequired {
            return false
        }
        return !store.isVerificationMode
            && store.hasPairedBackend
            && store.isDeviceNetworkReachable
            && !store.isLiveBackendConnected
            && (store.isConnectingToBackend || store.connectionLifecyclePhase == .connecting)
    }

    private var hostSwitcherDotColor: Color {
        switch selectedHost {
        case .antigravityCloud:
            return isSelectedHostOnline ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.statusError
        case .allHosts:
            if store.hasPairedBackend {
                if store.isCloudOnlyConnected {
                    return AntigravityTheme.accentPeriwinkle
                }
                return isSelectedHostOnline ? AntigravityTheme.statusDone : AntigravityTheme.statusError
            }
            return AntigravityTheme.statusDone
        case .localHost:
            if store.hasPairedBackend {
                return isSelectedHostOnline ? AntigravityTheme.statusDone : AntigravityTheme.statusError
            }
            return AntigravityTheme.statusDone
        }
    }

    private var hostSwitcherLabelText: String {
        if store.hasPairedBackend && !store.isDeviceNetworkReachable {
            return lang.t("No Network", "无网络")
        }
        switch selectedHost {
        case .antigravityCloud:
            if store.hasPairedBackend && !isConnectingToHost && !isSelectedHostOnline {
                return lang.t("Antigravity · Offline", "Antigravity · 离线")
            }
            return "Antigravity"
        case .localHost(let id, let fallbackName):
            let resolved = selectedLocalHostResolvedName(id: id, fallback: fallbackName)
            if store.hasPairedBackend && !isConnectingToHost {
                return isSelectedHostOnline ? resolved : lang.t("\(resolved) · Offline", "\(resolved) · 离线")
            }
            return resolved
        case .allHosts:
            if store.hasPairedBackend {
                if !isConnectingToHost && store.isCloudOnlyConnected {
                    return lang.t("Cloud Only", "仅云端")
                }
                if pairedLocalHosts.count > 1 {
                    if isConnectingToHost { return lang.t("All Hosts", "全部主机") }
                    return isSelectedHostOnline ? lang.t("All Hosts", "全部主机") : lang.t("All Hosts · Offline", "全部主机 · 离线")
                }
                if isConnectingToHost { return store.activeHost.hostname }
                return isSelectedHostOnline
                    ? store.activeHost.hostname
                    : lang.t("\(store.activeHost.hostname) · Offline", "\(store.activeHost.hostname) · 离线")
            }
            return store.isVerificationMode ? store.activeHost.hostname : lang.t("Desktop", "桌面设备")
        }
    }

    private var hostSwitcherAccessibilityValue: String {
        if isConnectingToHost {
            return lang.t("Connecting", "连接中")
        }
        if store.isRefreshingSelectedHost || store.isSwitchingHost {
            return lang.t("Syncing", "同步中")
        }
        if store.hasPairedBackend && !store.isDeviceNetworkReachable {
            return lang.t("No Network", "无网络")
        }
        if store.hasPairedBackend && !isSelectedHostOnline {
            return lang.t("Offline", "离线")
        }
        return lang.t("Online", "在线")
    }

    private var offlineMenuSummaryText: String? {
        guard !store.isVerificationMode, store.hasPairedBackend, !isSelectedHostOnline, !isConnectingToHost else {
            return nil
        }
        let isZh = (lang == .zhHans)
        let reason = ConnectionPowerPolicy.formatConciseOfflineReason(
            isDeviceNetworkReachable: store.isDeviceNetworkReachable,
            requiresCloudSignIn: store.isCloudReauthRequired,
            errorText: store.connectionErrorText,
            isChinese: isZh
        )
        if !store.isDeviceNetworkReachable || store.isCloudReauthRequired {
            return reason
        }
        let remainingSec: Int? = {
            if let nextAt = store.nextReconnectAt {
                return max(0, Int(ceil(nextAt.timeIntervalSinceNow)))
            }
            if case .offlineBackoff(_, let nextRetrySeconds) = store.connectionLifecyclePhase {
                return max(0, Int(ceil(nextRetrySeconds)))
            }
            return nil
        }()
        if let remainingSec {
            let retryLabel = ConnectionPowerPolicy.formatRetryCountdownLabel(
                remainingSeconds: remainingSec,
                isChinese: isZh
            )
            return "\(reason) · \(retryLabel)"
        }
        return reason
    }

    private func isHostSelected(_ target: AgentsHostFilterScope) -> Bool {
        switch (selectedHost, target) {
        case (.allHosts, .allHosts), (.antigravityCloud, .antigravityCloud):
            return true
        case (.localHost(let lhsId, let lhsName), .localHost(let rhsId, let rhsName)):
            return lhsId == rhsId || lhsName == rhsName
        default:
            return false
        }
    }

    @ViewBuilder
    private func hostScopeMenuIcon(
        selectedSymbol: String,
        unselectedSymbol: String,
        isSelected: Bool
    ) -> some View {
        #if canImport(UIKit)
        if isSelected,
           let uiImage = DeviceStatusMenuIconRenderer.selectedSymbolImage(
               systemName: selectedSymbol,
               isDark: colorScheme == .dark,
               scale: displayScale
           ) {
            Image(uiImage: uiImage)
                .renderingMode(.original)
        } else {
            Image(systemName: isSelected ? selectedSymbol : unselectedSymbol)
        }
        #else
        Image(systemName: isSelected ? selectedSymbol : unselectedSymbol)
        #endif
    }

    @ViewBuilder
    private func deviceStatusMenuIcon(isOnline: Bool, isSelected: Bool) -> some View {
        #if canImport(UIKit)
        Image(
            uiImage: DeviceStatusMenuIconRenderer.image(
                isOnline: isOnline,
                isSelected: isSelected,
                isDark: colorScheme == .dark,
                scale: displayScale
            )
        )
        .renderingMode(.original)
        #else
        Image(systemName: isOnline ? "laptopcomputer" : "laptopcomputer.slash")
        #endif
    }

    /// Defers live host-scope switching past UIKit's `UIMenu` collapse morph so the source capsule
    /// does not resize/swap to a spinner or run synchronous `UserDefaults` + stream teardown mid-collapse.
    private func selectHostScopeAfterMenuCollapse(_ target: AgentsHostFilterScope) {
        guard store.selectedHostScope != target else { return }
        deferredSwitchTask?.cancel()
        if store.isVerificationMode {
            store.selectHostScope(target)
            return
        }
        deferredSwitchTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(140))
            guard !Task.isCancelled else { return }
            store.selectHostScope(target)
        }
    }

    var body: some View {
        Menu {
            Section {
                if store.hasPairedBackend {
                    if !isSelectedHostOnline && store.isCloudReauthRequired {
                        Button {
                            onOpenGoogleSignIn()
                        } label: {
                            Label(
                                lang.t("Sign in with Google", "重新登录 Google"),
                                systemImage: "person.crop.circle.badge.exclamationmark"
                            )
                        }
                    }
                    Button {
                        Task {
                            if isSelectedHostOnline {
                                _ = await store.refreshConversationsForHostScope(selectedHost, forceFullSync: true)
                            } else {
                                await store.reconnectNow(userInitiated: true)
                            }
                        }
                    } label: {
                        Label(
                            isSelectedHostOnline
                                ? (selectedHost == .allHosts
                                    ? lang.t("Sync Desktop & Cloud Now", "立即同步桌面端与云端")
                                    : lang.t("Sync \(selectedHostDisplayName) Now", "立即同步 \(selectedHostDisplayName)"))
                                : lang.t("Reconnect \(selectedHostDisplayName)", "重新连接 \(selectedHostDisplayName)"),
                            systemImage: isSelectedHostOnline ? "arrow.clockwise" : "bolt.horizontal.circle"
                        )
                    }
                } else {
                    Button {
                        if let onOpenSettings {
                            onOpenSettings()
                        } else {
                            store.activeRoute = .pairingSettings
                        }
                    } label: {
                        Label(lang.t("Pair Mac / Cloud Host...", "配对 Mac / 云端主机..."), systemImage: "qrcode.viewfinder")
                    }
                }
            } header: {
                if let offlineHint = offlineMenuSummaryText {
                    Text(offlineHint)
                }
            }

            Section {
                let isAllHostsSelected = isHostSelected(.allHosts)
                Button {
                    selectHostScopeAfterMenuCollapse(.allHosts)
                } label: {
                    Label {
                        Text(lang.t("All Hosts (Cloud & Local)", "全部主机（云端与本地）"))
                    } icon: {
                        hostScopeMenuIcon(
                            selectedSymbol: "square.stack.3d.up.fill",
                            unselectedSymbol: "square.stack.3d.up",
                            isSelected: isAllHostsSelected
                        )
                    }
                }
                .accessibilityAddTraits(isAllHostsSelected ? .isSelected : [])

                let isCloudSelected = isHostSelected(.antigravityCloud)
                Button {
                    selectHostScopeAfterMenuCollapse(.antigravityCloud)
                } label: {
                    Label {
                        Text(lang.t("Antigravity (Cloud)", "Antigravity（云端）"))
                    } icon: {
                        hostScopeMenuIcon(
                            selectedSymbol: "cloud.fill",
                            unselectedSymbol: "cloud",
                            isSelected: isCloudSelected
                        )
                    }
                }
                .accessibilityAddTraits(isCloudSelected ? .isSelected : [])

                if store.hasPairedBackend {
                    ForEach(pairedLocalHosts, id: \.instanceId) { host in
                        let target = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
                        let online = isLocalHostOnline(host)
                        let selected = isHostSelected(target)
                        let statusLabel = online ? lang.t("Online", "在线") : lang.t("Offline", "离线")
                        let versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, language: lang)
                        let versionA11y = RemoteHostInstance.formatHostVersionAccessibilityLabel(host.version, language: lang)
                        let subtitleText = versionBadge.map { "\(statusLabel) · \($0)" } ?? statusLabel
                        Button {
                            selectHostScopeAfterMenuCollapse(target)
                        } label: {
                            Label {
                                Text(host.hostname)
                                Text(subtitleText)
                            } icon: {
                                deviceStatusMenuIcon(isOnline: online, isSelected: selected)
                            }
                        }
                        .accessibilityLabel(
                            [host.hostname, statusLabel, versionA11y]
                                .compactMap { $0 }
                                .joined(separator: ", ")
                        )
                        .accessibilityAddTraits(selected ? .isSelected : [])
                    }
                } else {
                    let fallbackHostName = store.isVerificationMode
                        ? store.activeHost.hostname
                        : lang.t("Desktop", "桌面设备")
                    let fallbackTarget = AgentsHostFilterScope.localHost(id: store.activeHost.instanceId, name: fallbackHostName)
                    let selected = isHostSelected(fallbackTarget)
                    Button {
                        selectHostScopeAfterMenuCollapse(fallbackTarget)
                    } label: {
                        Label {
                            Text(fallbackHostName)
                        } icon: {
                            deviceStatusMenuIcon(isOnline: true, isSelected: selected)
                        }
                    }
                    .accessibilityLabel("\(fallbackHostName), \(lang.t("Online", "在线"))")
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
        } label: {
            HStack(spacing: 8) {
                if isConnectingToHost || store.isSwitchingHost {
                    ProgressView()
                        .controlSize(.mini)
                        .tint(AntigravityTheme.accentPeriwinkle)
                        .fixedSize()
                        .accessibilityHidden(true)
                } else {
                    Circle()
                        .fill(hostSwitcherDotColor)
                        .frame(width: 8, height: 8)
                        .fixedSize()
                        .accessibilityHidden(true)
                }
                Text(hostSwitcherLabelText)
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .layoutPriority(-1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .fixedSize()
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, 14)
            .frame(height: 38)
            .background(Capsule().fill(AntigravityTheme.surfaceCard))
            .overlay(
                Capsule()
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .frame(minHeight: AntigravityTheme.minTouchTargetPt)
        }
        .accessibilityIdentifier("host-switcher-pill")
        .accessibilityValue(hostSwitcherAccessibilityValue)
        .frame(minWidth: 0, maxWidth: .infinity, alignment: .center)
        .task(id: "\(colorScheme == .dark)-\(Int((displayScale * 10).rounded()))") {
            #if canImport(UIKit)
            let isDark = (colorScheme == .dark)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: true, isSelected: false, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: true, isSelected: true, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: false, isSelected: false, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.image(isOnline: false, isSelected: true, isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.selectedSymbolImage(systemName: "square.stack.3d.up.fill", isDark: isDark, scale: displayScale)
            _ = DeviceStatusMenuIconRenderer.selectedSymbolImage(systemName: "cloud.fill", isDark: isDark, scale: displayScale)
            #endif
        }
        .onDisappear {
            deferredSwitchTask?.cancel()
            deferredSwitchTask = nil
        }
    }
}

// MARK: - State `UE01B_SIDEBAR_DRAWER`: Left Slide-Over Sidebar Drawer (`docs/ue/ios/ios-drawer.png`)

public struct AgentsSidebarDrawerView: View {
    @Bindable public var store: AntigravitySessionStore
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.antigravityDesignProfile) private var designProfile
    public var showWelcomeBackdrop: Bool
    public var presentationProgress: CGFloat
    public var onClose: (() -> Void)?
    public var onNewConversation: (() -> Void)?
    public var onOpenAutomations: (() -> Void)?
    public var onOpenCustomizations: (() -> Void)?
    public var onOpenSettings: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenNewProject: (() -> Void)?
    public var onSelectProject: ((String) -> Void)?
    public var onOpenProjectCustomizations: ((String) -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenContextMenuPreview: ((String) -> Void)?

    public init(
        store: AntigravitySessionStore,
        showWelcomeBackdrop: Bool = false,
        presentationProgress: CGFloat = 1.0,
        onClose: (() -> Void)? = nil,
        onNewConversation: (() -> Void)? = nil,
        onOpenAutomations: (() -> Void)? = nil,
        onOpenCustomizations: (() -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenNewProject: (() -> Void)? = nil,
        onSelectProject: ((String) -> Void)? = nil,
        onOpenProjectCustomizations: ((String) -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenContextMenuPreview: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.showWelcomeBackdrop = showWelcomeBackdrop
        self.presentationProgress = presentationProgress
        self.onClose = onClose
        self.onNewConversation = onNewConversation
        self.onOpenAutomations = onOpenAutomations
        self.onOpenCustomizations = onOpenCustomizations
        self.onOpenSettings = onOpenSettings
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onSelectProject = onSelectProject
        self.onOpenProjectCustomizations = onOpenProjectCustomizations
        self.onOpenConversation = onOpenConversation
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
    }

    public var body: some View {
        let clampedProgress = min(max(presentationProgress, 0.0), 1.0)

        GeometryReader { geo in
            let drawerWidth = min(334, geo.size.width * 0.83)
            let hiddenOffsetX: CGFloat = (layoutDirection == .rightToLeft ? drawerWidth : -drawerWidth) * (1.0 - clampedProgress)

            ZStack(alignment: .leading) {
                // Dimmed scrim & subtle right-edge peek of Home (`ios-drawer.png`)
                ZStack(alignment: .trailing) {
                    Color.black.opacity(
                        showWelcomeBackdrop
                            ? (colorScheme == .dark ? 0.94 : designProfile.drawerScrimOpacity(for: colorScheme))
                            : designProfile.drawerScrimOpacity(for: colorScheme)
                    )
                        .ignoresSafeArea()
                    if showWelcomeBackdrop {
                        Text("Wel")
                            .font(.system(size: 30, weight: .bold))
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.42))
                            .padding(.trailing, 4)
                            .offset(y: -48)
                    }
                }
                .opacity(clampedProgress)
                .contentShape(Rectangle())
                .allowsHitTesting(clampedProgress > 0.01)
                .onTapGesture {
                    dismissDrawer()
                }
                .accessibilityIdentifier(clampedProgress <= 0.01 ? "" : "sidebar-drawer-scrim")
                .accessibilityHidden(clampedProgress <= 0.01)

                // Left Sidebar Drawer Panel — full-height edge-to-edge straight edge (iOS HIG)
                AgentsSidebarDrawerPanelView(
                    store: store,
                    isVisible: clampedProgress > 0.05,
                    onClose: onClose,
                    onNewConversation: onNewConversation,
                    onOpenAutomations: onOpenAutomations,
                    onOpenCustomizations: onOpenCustomizations,
                    onOpenSettings: onOpenSettings,
                    onOpenDisplayOptions: onOpenDisplayOptions,
                    onOpenNewProject: onOpenNewProject,
                    onSelectProject: onSelectProject,
                    onOpenProjectCustomizations: onOpenProjectCustomizations,
                    onOpenConversation: onOpenConversation,
                    onOpenContextMenuPreview: onOpenContextMenuPreview
                )
                .frame(width: drawerWidth)
                .frame(maxHeight: .infinity)
                .background {
                    let shadowOpacity = designProfile.drawerShadowOpacity(for: colorScheme)
                    let isRTL = (layoutDirection == .rightToLeft)
                    Rectangle()
                        .fill(AntigravityTheme.surfaceSheet)
                        .ignoresSafeArea(edges: [.vertical, .leading])
                        .overlay(alignment: .trailing) {
                            LinearGradient(
                                colors: [
                                    Color.black.opacity(shadowOpacity),
                                    Color.black.opacity(shadowOpacity * 0.35),
                                    Color.clear
                                ],
                                startPoint: isRTL ? .trailing : .leading,
                                endPoint: isRTL ? .leading : .trailing
                            )
                            .frame(width: 24)
                            .offset(x: isRTL ? -24 : 24)
                            .ignoresSafeArea(edges: .vertical)
                        }
                        .opacity(clampedProgress)
                        .allowsHitTesting(false)
                }
                .offset(x: hiddenOffsetX)
                .allowsHitTesting(clampedProgress > 0.01)
                .accessibilityElement(children: clampedProgress <= 0.01 ? .ignore : .contain)
                .accessibilityIdentifier(clampedProgress <= 0.01 ? "" : "sidebar-drawer-panel")
                .accessibilityHidden(clampedProgress <= 0.01)
            }
        }
        .ignoresSafeArea(.keyboard, edges: .bottom)
    }

    private func dismissDrawer() {
        if let onClose {
            onClose()
        } else {
            withAnimation(.spring(duration: 0.28, bounce: 0.0)) {
                store.isSidebarPresented = false
            }
        }
    }
}

/// Isolated left sidebar panel content without `presentationProgress` dependencies so GPU slide-in,
/// slide-out, and 1:1 interactive swipe transforms never trigger list body re-evaluations.
public struct AgentsSidebarDrawerPanelView: View {
    @Bindable public var store: AntigravitySessionStore
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var isVisible: Bool
    public var onClose: (() -> Void)?
    public var onNewConversation: (() -> Void)?
    public var onOpenAutomations: (() -> Void)?
    public var onOpenCustomizations: (() -> Void)?
    public var onOpenSettings: (() -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenNewProject: (() -> Void)?
    public var onSelectProject: ((String) -> Void)?
    public var onOpenProjectCustomizations: ((String) -> Void)?
    public var onOpenConversation: ((String) -> Void)?
    public var onOpenContextMenuPreview: ((String) -> Void)?

    @State private var isSearchExpanded: Bool = false
    @State private var searchQuery: String = ""
    @State private var renameTargetRow: DrawerConversationRow? = nil
    @State private var renameDraftTitle: String = ""
    @State private var deleteTargetRow: DrawerConversationRow? = nil
    @State private var copiedFeedbackMessage: String? = nil
    @State private var stickyTracker = DrawerStickyTracker()
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()
    @State private var sideEffectState = DrawerPanelSideEffectState()
    @State private var cachedLiveSnapshot: DrawerSidebarSnapshot? = nil
    @State private var cachedLiveSnapshotKey: Int? = nil

    private struct PersistentSnapshotCacheEntry {
        weak var store: AntigravitySessionStore?
        var snapshotKey: Int
        var snapshot: DrawerSidebarSnapshot
    }

    @MainActor
    private static var persistentSnapshotCacheByStoreId: [ObjectIdentifier: PersistentSnapshotCacheEntry] = [:]

    @MainActor
    private static func cachedPersistentSnapshot(for store: AntigravitySessionStore) -> (key: Int, snapshot: DrawerSidebarSnapshot)? {
        let storeId = ObjectIdentifier(store)
        guard let entry = persistentSnapshotCacheByStoreId[storeId], entry.store === store else {
            return nil
        }
        return (entry.snapshotKey, entry.snapshot)
    }

    @MainActor
    private static func storePersistentSnapshot(
        _ snapshot: DrawerSidebarSnapshot,
        key: Int,
        for store: AntigravitySessionStore
    ) {
        let storeId = ObjectIdentifier(store)
        persistentSnapshotCacheByStoreId = persistentSnapshotCacheByStoreId.filter { _, entry in
            entry.store != nil
        }
        persistentSnapshotCacheByStoreId[storeId] = PersistentSnapshotCacheEntry(
            store: store,
            snapshotKey: key,
            snapshot: snapshot
        )
    }

    private static let drawerContentCoordinateSpace = "drawer-scroll-content"

    public init(
        store: AntigravitySessionStore,
        isVisible: Bool = true,
        onClose: (() -> Void)? = nil,
        onNewConversation: (() -> Void)? = nil,
        onOpenAutomations: (() -> Void)? = nil,
        onOpenCustomizations: (() -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenNewProject: (() -> Void)? = nil,
        onSelectProject: ((String) -> Void)? = nil,
        onOpenProjectCustomizations: ((String) -> Void)? = nil,
        onOpenConversation: ((String) -> Void)? = nil,
        onOpenContextMenuPreview: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.isVisible = isVisible
        self.onClose = onClose
        self.onNewConversation = onNewConversation
        self.onOpenAutomations = onOpenAutomations
        self.onOpenCustomizations = onOpenCustomizations
        self.onOpenSettings = onOpenSettings
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenNewProject = onOpenNewProject
        self.onSelectProject = onSelectProject
        self.onOpenProjectCustomizations = onOpenProjectCustomizations
        self.onOpenConversation = onOpenConversation
        self.onOpenContextMenuPreview = onOpenContextMenuPreview
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var usesLiveData: Bool {
        !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
    }

    private struct DrawerConversationRow: Identifiable {
        let id: String
        let title: String
        let projectSlug: String
        let projectId: String?
        let projectDisplayName: String?
        let status: CortexStepStatus
        let isUnread: Bool
        let isPinned: Bool
        let isArchived: Bool
        let timestampLabel: String
        let isSelected: Bool
        var hasFailedSend: Bool = false
        var isRetryingSend: Bool = false

        var isActive: Bool {
            status == .inProgress || status == .pending || status == .waiting
        }
    }

    private struct DrawerProjectGroup: Identifiable {
        let id: String
        let displayName: String
        let isCloud: Bool
        let conversations: [DrawerConversationRow]
    }

    private struct DrawerSidebarSnapshot {
        let pinned: [DrawerConversationRow]
        let projects: [DrawerProjectGroup]
        let recents: [DrawerConversationRow]
        let flat: [DrawerConversationRow]
    }

    /// Non-observed reference container for drawer panel background tasks and snapshot bookkeeping
    /// so cancelling/replacing tasks never triggers redundant SwiftUI transactions.
    @MainActor
    private final class DrawerPanelSideEffectState {
        var openSideEffectTask: Task<Void, Never>?
        var copiedFeedbackTask: Task<Void, Never>?
        var prewarmSnapshotTask: Task<Void, Never>?
        var lastComputedSnapshotKey: Int?
        var lastRenderedSnapshot: DrawerSidebarSnapshot?
    }

    /// One row of the drawer's single flat `LazyVStack`. Nesting lazy stacks inside the outer one collapses
    /// SwiftUI lazy virtualization on iOS 18+ and blanks the viewport while scrolling long lists.
    private enum DrawerFlatEntry: Identifiable {
        case sectionSpacer(id: String, height: CGFloat)
        case pinnedHeader(isCollapsed: Bool, entryCount: Int)
        case pinnedConversation(DrawerConversationRow)
        case projectsSectionHeader(groupBy: DisplayGroupBy)
        case runtimeSectionHeader(isCloud: Bool, topPadding: CGFloat)
        case projectHeader(
            group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastInRuntimeSection: Bool
        )
        case projectConversation(
            row: DrawerConversationRow,
            projectId: String,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastInRuntimeSection: Bool
        )
        case flatConversation(DrawerConversationRow)
        case recentsHeader(groupId: String, displayName: String, count: Int, isCollapsed: Bool)
        case recentsConversation(DrawerConversationRow)

        var id: String {
            switch self {
            case .sectionSpacer(let id, _):
                return id
            case .pinnedHeader:
                return "section-pinned"
            case .pinnedConversation(let row):
                return "pinned-conv-\(row.id)"
            case .projectsSectionHeader:
                return "section-projects"
            case .runtimeSectionHeader(let isCloud, _):
                return isCloud ? "runtime-header-cloud" : "runtime-header-local"
            case .projectHeader(let group, _, let isPinnedGroup, _):
                return (isPinnedGroup ? "pinned-proj-header-" : "proj-header-") + group.id
            case .projectConversation(let row, let projectId, _, let isPinnedGroup, _):
                return (isPinnedGroup ? "pinned-proj-conv-" : "proj-conv-") + "\(projectId)-\(row.id)"
            case .flatConversation(let row):
                return "flat-conv-\(row.id)"
            case .recentsHeader:
                return "section-recents"
            case .recentsConversation(let row):
                return "recents-conv-\(row.id)"
            }
        }
    }

    private struct DrawerFlatLayout {
        let entries: [DrawerFlatEntry]
        let stickyIndexMap: DrawerStickyIndexMap
    }

    /// Builds the flat row list and its sticky section/project index ranges in one pass so row indices and
    /// sticky bounds can never drift apart (parity with Android `drawerListEntries` + `DrawerStickyIndexMap`).
    private func buildDrawerFlatLayout(
        sections: DrawerSidebarSnapshot,
        groupBy: DisplayGroupBy,
        pinnedProjectGroups: [DrawerProjectGroup],
        unpinnedProjects: [DrawerProjectGroup],
        isPinnedCollapsed: Bool,
        isRecentsCollapsed: Bool,
        hasRecentsSection: Bool,
        recentsGroupId: String,
        recentsDisplayName: String
    ) -> DrawerFlatLayout {
        var entries: [DrawerFlatEntry] = []
        var sectionRanges: [DrawerStickySectionRange] = []
        var projectRanges: [DrawerStickyProjectRange] = []

        func appendProjectGroup(
            _ group: DrawerProjectGroup,
            nestedUnderRuntime: Bool,
            isPinnedGroup: Bool,
            isLastProjectInRuntimeSection: Bool
        ) {
            let isCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
            let hasVisibleRows = !isCollapsed && !group.conversations.isEmpty
            let headerIndex = entries.count
            entries.append(
                .projectHeader(
                    group: group,
                    nestedUnderRuntime: nestedUnderRuntime,
                    isPinnedGroup: isPinnedGroup,
                    isLastInRuntimeSection: isLastProjectInRuntimeSection && !hasVisibleRows
                )
            )
            guard hasVisibleRows else { return }
            for (rowIndex, row) in group.conversations.enumerated() {
                entries.append(
                    .projectConversation(
                        row: row,
                        projectId: group.id,
                        nestedUnderRuntime: nestedUnderRuntime,
                        isPinnedGroup: isPinnedGroup,
                        isLastInRuntimeSection: isLastProjectInRuntimeSection && rowIndex == group.conversations.count - 1
                    )
                )
            }
            projectRanges.append(
                DrawerStickyProjectRange(
                    projectId: group.id,
                    section: isPinnedGroup ? .pinned : .projects,
                    headerIndex: headerIndex,
                    endIndexInclusive: entries.count - 1
                )
            )
        }

        let hasPinnedSection = !sections.pinned.isEmpty || !pinnedProjectGroups.isEmpty
        if hasPinnedSection {
            entries.append(.sectionSpacer(id: "spacer-before-pinned", height: 12))
            let pinnedHeaderIndex = entries.count
            entries.append(
                .pinnedHeader(
                    isCollapsed: isPinnedCollapsed,
                    entryCount: sections.pinned.count + pinnedProjectGroups.count
                )
            )
            if !isPinnedCollapsed {
                for row in sections.pinned {
                    entries.append(.pinnedConversation(row))
                }
                for group in pinnedProjectGroups {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: false,
                        isPinnedGroup: true,
                        isLastProjectInRuntimeSection: false
                    )
                }
            }
            // The gap before `Projects` belongs to `Pinned` so the next header pushes the sticky one out (Android parity).
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: 18))
            if !isPinnedCollapsed {
                sectionRanges.append(
                    DrawerStickySectionRange(
                        kind: .pinned,
                        headerIndex: pinnedHeaderIndex,
                        endIndexInclusive: entries.count - 1
                    )
                )
            }
        } else {
            entries.append(.sectionSpacer(id: "spacer-before-projects", height: 12))
        }

        let projectsHeaderIndex = entries.count
        entries.append(.projectsSectionHeader(groupBy: groupBy))

        // Project Groups & Conversations honoring DisplayOptions.groupBy:
        // - `.project` (default): flat project list with leading Local/Cloud icon, no Local/Cloud section headers
        // - `.host`: grouped under `Local` and `Cloud` parent headers with vertical guide line & nested indentation
        // - `.none`: flat sorted conversation list without project or runtime grouping
        switch groupBy {
        case .project:
            for group in unpinnedProjects {
                appendProjectGroup(
                    group,
                    nestedUnderRuntime: false,
                    isPinnedGroup: false,
                    isLastProjectInRuntimeSection: false
                )
            }
        case .host:
            let localGroups = unpinnedProjects.filter { !$0.isCloud }
            let cloudGroups = unpinnedProjects.filter { $0.isCloud }

            if !localGroups.isEmpty {
                entries.append(.runtimeSectionHeader(isCloud: false, topPadding: 6))
                for (index, group) in localGroups.enumerated() {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: true,
                        isPinnedGroup: false,
                        isLastProjectInRuntimeSection: index == localGroups.count - 1
                    )
                }
            }

            if !cloudGroups.isEmpty {
                entries.append(.runtimeSectionHeader(isCloud: true, topPadding: localGroups.isEmpty ? 6 : 12))
                for (index, group) in cloudGroups.enumerated() {
                    appendProjectGroup(
                        group,
                        nestedUnderRuntime: true,
                        isPinnedGroup: false,
                        isLastProjectInRuntimeSection: index == cloudGroups.count - 1
                    )
                }
            }
        case .none:
            for row in sections.flat {
                entries.append(.flatConversation(row))
            }
        }

        if hasRecentsSection {
            entries.append(.sectionSpacer(id: "spacer-before-recents", height: 20))
        }
        sectionRanges.append(
            DrawerStickySectionRange(
                kind: .projects,
                headerIndex: projectsHeaderIndex,
                endIndexInclusive: entries.count - 1
            )
        )

        // Unified `Recents` Section for standalone / unassigned / `outside-of-project` conversations
        if hasRecentsSection {
            let recentsHeaderIndex = entries.count
            entries.append(
                .recentsHeader(
                    groupId: recentsGroupId,
                    displayName: recentsDisplayName,
                    count: sections.recents.count,
                    isCollapsed: isRecentsCollapsed
                )
            )
            if !isRecentsCollapsed {
                for row in sections.recents {
                    entries.append(.recentsConversation(row))
                }
                sectionRanges.append(
                    DrawerStickySectionRange(
                        kind: .recents,
                        headerIndex: recentsHeaderIndex,
                        endIndexInclusive: entries.count - 1
                    )
                )
            }
        }

        return DrawerFlatLayout(
            entries: entries,
            stickyIndexMap: DrawerStickyIndexMap(
                entryIds: entries.map(\.id),
                sections: sectionRanges,
                projects: projectRanges
            )
        )
    }

    private func computeSidebarSnapshot() -> DrawerSidebarSnapshot {
        let normalizedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let hasQuery = !normalizedQuery.isEmpty
        func matchesNormalizedSearch(_ row: DrawerConversationRow) -> Bool {
            guard hasQuery else { return true }
            return row.title.lowercased().contains(normalizedQuery)
                || row.projectSlug.lowercased().contains(normalizedQuery)
        }

        let displayOptions = store.displayOptions
        let groupBy = displayOptions.groupBy
        let archivedOnly = displayOptions.archivedOnly
        let currentLang = lang

        if !usesLiveData {
            let pinnedRows: [DrawerConversationRow] = archivedOnly
                ? []
                : [
                    DrawerConversationRow(
                        id: "cas-release-checklist",
                        title: "Release checklist v2.3",
                        projectSlug: "web-console",
                        projectId: "web-console",
                        projectDisplayName: "acme/web-console",
                        status: .done,
                        isUnread: false,
                        isPinned: true,
                        isArchived: false,
                        timestampLabel: AppLocalizationFormatter.localizeRelativeTime("1h", language: currentLang),
                        isSelected: false
                    )
                ].filter(matchesNormalizedSearch)

            let ledgerRows: [DrawerConversationRow] = [
                DrawerConversationRow(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter to /transfers",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .waiting,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: "",
                    isSelected: true
                ),
                DrawerConversationRow(
                    id: "cas-flaky-settlement",
                    title: "Fix flaky TestSettlementBatch",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: true,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: "",
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-upgrade-go",
                    title: "Upgrade to Go 1.25",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("4h", language: currentLang),
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-idempotency-keys",
                    title: "Idempotency keys for payouts",
                    projectSlug: "ledger-svc",
                    projectId: "ledger-svc",
                    projectDisplayName: "ledger-svc",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("1d", language: currentLang),
                    isSelected: false
                )
            ].filter(matchesNormalizedSearch)

            let webRows: [DrawerConversationRow] = [
                DrawerConversationRow(
                    id: "cas-dark-mode-settings",
                    title: "Dark mode for settings page",
                    projectSlug: "web-console",
                    projectId: "web-console",
                    projectDisplayName: "acme/web-console",
                    status: .inProgress,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: "",
                    isSelected: false
                ),
                DrawerConversationRow(
                    id: "cas-audit-bundle-size",
                    title: "Audit bundle size",
                    projectSlug: "web-console",
                    projectId: "web-console",
                    projectDisplayName: "acme/web-console",
                    status: .done,
                    isUnread: false,
                    isPinned: false,
                    isArchived: false,
                    timestampLabel: AppLocalizationFormatter.localizeRelativeTime("2d", language: currentLang),
                    isSelected: false
                )
            ].filter(matchesNormalizedSearch)

            var fixtureGroups = [
                DrawerProjectGroup(id: "ledger-svc", displayName: "ledger-svc", isCloud: false, conversations: ledgerRows),
                DrawerProjectGroup(id: "web-console", displayName: "acme/web-console", isCloud: true, conversations: webRows)
            ].filter { !$0.conversations.isEmpty || !hasQuery }
            if displayOptions.sortProjectsOrder == "Alphabetical" {
                fixtureGroups.sort {
                    let cmp = $0.displayName.localizedCaseInsensitiveCompare($1.displayName)
                    return cmp == .orderedSame ? ($0.id < $1.id) : (cmp == .orderedAscending)
                }
            }
            return DrawerSidebarSnapshot(
                pinned: pinnedRows,
                projects: fixtureGroups,
                recents: [],
                flat: ledgerRows + webRows
            )
        }

        // Pre-index scoped named projects once in O(P) so per-summary resolution is O(1)
        // while preserving exact `store.projects.first(where:)` matching precedence.
        let scopedNamedProjects = store.projects.filter { !$0.isNoProject && store.projectMatchesHostScope($0) }
        var slugProjectIndex: [String: Int] = [:]
        slugProjectIndex.reserveCapacity(scopedNamedProjects.count * 2)
        var cloudIdProjectIndex: [String: Int] = [:]
        var localIdProjectIndex: [String: Int] = [:]
        for (idx, proj) in scopedNamedProjects.enumerated() {
            let r = (proj.runtime == .cloud)
            let idKey = "\(r)|\(proj.id)"
            if slugProjectIndex[idKey] == nil { slugProjectIndex[idKey] = idx }
            let nameKey = "\(r)|\(proj.name)"
            if slugProjectIndex[nameKey] == nil { slugProjectIndex[nameKey] = idx }
            if let cid = proj.cloudProjectId, !cid.isEmpty {
                let cKey = "\(r)|\(cid)"
                if cloudIdProjectIndex[cKey] == nil { cloudIdProjectIndex[cKey] = idx }
            }
            if cloudIdProjectIndex[idKey] == nil { cloudIdProjectIndex[idKey] = idx }
            if let lid = proj.localProjectId, !lid.isEmpty {
                let lKey = "\(r)|\(lid)"
                if localIdProjectIndex[lKey] == nil { localIdProjectIndex[lKey] = idx }
            }
            if localIdProjectIndex[idKey] == nil { localIdProjectIndex[idKey] = idx }
        }

        let activeCascadeId = store.activeCascadeId
        let isCascadeChatRoute: Bool = {
            if case .cascadeChat = store.activeRoute { return true }
            return false
        }()

        func resolvedNamedProject(for summary: CascadeSummary, isCloud: Bool) -> ProjectWorkspace? {
            var bestIdx: Int? = slugProjectIndex["\(isCloud)|\(summary.projectSlug)"]
            if let cid = summary.cloudProjectId, !cid.isEmpty,
               let idx = cloudIdProjectIndex["\(isCloud)|\(cid)"] {
                if bestIdx == nil || idx < bestIdx! { bestIdx = idx }
            }
            if let lid = summary.localProjectId, !lid.isEmpty,
               let idx = localIdProjectIndex["\(isCloud)|\(lid)"] {
                if bestIdx == nil || idx < bestIdx! { bestIdx = idx }
            }
            return bestIdx.map { scopedNamedProjects[$0] }
        }

        func makeRowModel(from summary: CascadeSummary, isCloud: Bool) -> DrawerConversationRow {
            let matchedProject = resolvedNamedProject(for: summary, isCloud: isCloud)
            let fallbackName = AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug)
                ? nil
                : AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug)
            return DrawerConversationRow(
                id: summary.cascadeId,
                title: store.displayTitle(for: summary),
                projectSlug: summary.projectSlug,
                projectId: matchedProject?.id,
                projectDisplayName: matchedProject?.name ?? fallbackName,
                status: summary.status,
                isUnread: summary.isUnread,
                isPinned: summary.isPinned,
                isArchived: summary.isArchived,
                timestampLabel: AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: currentLang),
                isSelected: isCascadeChatRoute && summary.cascadeId == activeCascadeId,
                hasFailedSend: store.hasFailedSend(for: summary.cascadeId),
                isRetryingSend: store.isRetryingSend(for: summary.cascadeId)
            )
        }

        // Single pass over `store.summaries` to collect pinned rows and main-list candidates.
        let activeOnly = (displayOptions.filterScopeLabel == "Active only")
        var pinnedRows: [DrawerConversationRow] = []
        var mainSummaries: [(summary: CascadeSummary, isCloud: Bool)] = []
        mainSummaries.reserveCapacity(store.summaries.count)

        for summary in store.summaries {
            guard !store.isUnsentLocalNewConversation(summary.cascadeId) else { continue }
            guard store.summaryMatchesHostScope(summary) else { continue }

            let summaryIsCloud = store.isSummaryCloudRuntime(summary)
            if !archivedOnly && summary.isPinned && !summary.isArchived {
                let row = makeRowModel(from: summary, isCloud: summaryIsCloud)
                if matchesNormalizedSearch(row) {
                    pinnedRows.append(row)
                }
                continue
            }
            if archivedOnly {
                guard summary.isArchived else { continue }
            } else {
                guard !summary.isArchived && !summary.isPinned else { continue }
            }
            if activeOnly {
                guard summary.status == .inProgress
                    || summary.status == .pending
                    || summary.status == .waiting
                    || summary.status == .blocked
                    || store.hasFailedSend(for: summary.cascadeId)
                    || store.isRetryingSend(for: summary.cascadeId) else { continue }
            }
            mainSummaries.append((summary, summaryIsCloud))
        }

        mainSummaries.sort { lhs, rhs in
            switch displayOptions.sortBy {
            case .title:
                let cmp = store.displayTitle(for: lhs.summary).localizedCaseInsensitiveCompare(store.displayTitle(for: rhs.summary))
                if cmp != .orderedSame {
                    return displayOptions.newestFirst ? (cmp == .orderedAscending) : (cmp == .orderedDescending)
                }
                return lhs.summary.cascadeId < rhs.summary.cascadeId
            case .lastUpdated, .dateCreated:
                if lhs.summary.updatedAt != rhs.summary.updatedAt {
                    return displayOptions.newestFirst
                        ? (lhs.summary.updatedAt > rhs.summary.updatedAt)
                        : (lhs.summary.updatedAt < rhs.summary.updatedAt)
                }
                return lhs.summary.cascadeId < rhs.summary.cascadeId
            }
        }

        if groupBy == .none {
            var seenFlatIds: Set<String> = []
            seenFlatIds.reserveCapacity(mainSummaries.count)
            var flatRows: [DrawerConversationRow] = []
            flatRows.reserveCapacity(mainSummaries.count)
            for item in mainSummaries {
                guard seenFlatIds.insert(item.summary.cascadeId).inserted else { continue }
                let row = makeRowModel(from: item.summary, isCloud: item.isCloud)
                if matchesNormalizedSearch(row) {
                    flatRows.append(row)
                }
            }
            return DrawerSidebarSnapshot(
                pinned: pinnedRows,
                projects: [],
                recents: [],
                flat: flatRows
            )
        }

        // Single O(S) bucketing pass into named project groups + unified `Recents`.
        var projectBuckets: [[DrawerConversationRow]] = Array(repeating: [], count: scopedNamedProjects.count)
        var recentsRows: [DrawerConversationRow] = []
        var seenMainIds: Set<String> = []
        seenMainIds.reserveCapacity(mainSummaries.count)

        for item in mainSummaries {
            guard seenMainIds.insert(item.summary.cascadeId).inserted else { continue }
            let bucketIdx = slugProjectIndex["\(item.isCloud)|\(item.summary.projectSlug)"]
            let row = makeRowModel(from: item.summary, isCloud: item.isCloud)
            guard matchesNormalizedSearch(row) else { continue }
            if let bucketIdx {
                projectBuckets[bucketIdx].append(row)
            } else {
                recentsRows.append(row)
            }
        }

        var groups: [DrawerProjectGroup] = []
        groups.reserveCapacity(scopedNamedProjects.count)
        for (idx, proj) in scopedNamedProjects.enumerated() {
            let rows = projectBuckets[idx]
            if !rows.isEmpty || !hasQuery {
                groups.append(
                    DrawerProjectGroup(
                        id: proj.id,
                        displayName: proj.name,
                        isCloud: proj.runtime == .cloud,
                        conversations: rows
                    )
                )
            }
        }
        // Only suppress empty duplicate project rows within the SAME runtime (Local vs Cloud),
        // so identically named projects opened in both Local and Cloud stay visible in their respective sections.
        let populatedRuntimeNames = Set(groups.filter { !$0.conversations.isEmpty }.map { "\($0.isCloud)|\($0.displayName)" })
        groups.removeAll { $0.conversations.isEmpty && populatedRuntimeNames.contains("\($0.isCloud)|\($0.displayName)") }
        if displayOptions.sortProjectsOrder == "Alphabetical" {
            groups.sort {
                let cmp = $0.displayName.localizedCaseInsensitiveCompare($1.displayName)
                return cmp == .orderedSame ? ($0.id < $1.id) : (cmp == .orderedAscending)
            }
        }

        return DrawerSidebarSnapshot(
            pinned: pinnedRows,
            projects: groups,
            recents: recentsRows,
            flat: []
        )
    }

    private var recentsTargetProjectId: String {
        if store.selectedHostScope == .antigravityCloud {
            return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
        }
        return AntigravityCloudDetector.noProjectDisplayName
    }

    private func copyTextWithToast(_ value: String, label: String) {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = trimmed
        #endif
        sideEffectState.copiedFeedbackTask?.cancel()
        withAnimation(.easeOut(duration: 0.16)) {
            copiedFeedbackMessage = lang.t("Copied \(label)", "已复制\(label)")
        }
        sideEffectState.copiedFeedbackTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(1600))
            guard !Task.isCancelled else { return }
            withAnimation(.easeIn(duration: 0.18)) {
                copiedFeedbackMessage = nil
            }
        }
    }

    public var body: some View {
        let topIconFill = colorScheme == .dark
            ? Color.white.opacity(0.07)
            : Color.black.opacity(0.045)
        let trailingHairlineWidth = 1.0 / max(displayScale, 1.0)
        // While the keep-alive drawer is hidden offscreen, pause live snapshot observation so
        // background sync ticks never recompute drawer list sections until the drawer becomes visible.
        let pauseSnapshotUpdates = !isVisible && usesLiveData && !store.isVerificationMode
        let shouldDeferLiveSnapshot = !pauseSnapshotUpdates && usesLiveData && !store.isVerificationMode && store.summaries.count > 40
        let liveSnapshotTaskKey: Int = {
            guard !pauseSnapshotUpdates && usesLiveData && !store.isVerificationMode else { return 0 }
            var hasher = Hasher()
            hasher.combine(store.sidebarSnapshotRevision)
            hasher.combine(store.summaries.count)
            hasher.combine(store.projects.count)
            hasher.combine(store.selectedHostScope)
            hasher.combine(store.displayOptions.groupBy)
            hasher.combine(store.displayOptions.sortBy)
            hasher.combine(store.displayOptions.newestFirst)
            hasher.combine(store.displayOptions.archivedOnly)
            hasher.combine(store.displayOptions.filterScopeLabel)
            hasher.combine(store.displayOptions.sortProjectsOrder)
            hasher.combine(store.activeCascadeId)
            hasher.combine(store.activeRoute)
            hasher.combine(searchQuery)
            hasher.combine(lang)
            hasher.combine(store.lastFailedSendByCascadeId.count)
            hasher.combine(store.retryingOutboxByCascadeId.count)
            return hasher.finalize()
        }()

        VStack(alignment: .leading, spacing: 0) {
            // Drawer Top Bar
            HStack {
                Button {
                    dismissDrawer()
                } label: {
                    Image(systemName: "sidebar.left")
                        .font(.system(size: 18, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .frame(width: 36, height: 36)
                        .background(Circle().fill(topIconFill))
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Close sidebar", "关闭侧边栏"))
                .accessibilityIdentifier("btn-close-sidebar")

                Spacer()

                Button {
                    withAnimation(AntigravityMotion.disclosure()) {
                        isSearchExpanded.toggle()
                        if !isSearchExpanded { searchQuery = "" }
                    }
                } label: {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 17, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .frame(width: 36, height: 36)
                        .background(Circle().fill(topIconFill))
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Search sidebar", "搜索侧边栏"))
                .accessibilityIdentifier("btn-drawer-search")
            }
            .padding(.horizontal, 12)
            .padding(.top, 8)

            if isSearchExpanded {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 14))
                        .foregroundStyle(AntigravityTheme.textMuted)
                    TextField(lang.t("Search conversations", "搜索对话"), text: $searchQuery)
                        .font(.system(size: 15))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .accessibilityIdentifier("drawer-search-input")
                    if !searchQuery.isEmpty {
                        Button {
                            searchQuery = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(AntigravityTheme.textSecondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 12)
                .frame(height: 38)
                .background(
                    RoundedRectangle(cornerRadius: 11, style: .continuous)
                        .fill(AntigravityTheme.surfaceElevated)
                )
                .padding(.horizontal, 14)
                .padding(.bottom, 10)
            }

            let persistentEntry = (!pauseSnapshotUpdates && shouldDeferLiveSnapshot)
                ? Self.cachedPersistentSnapshot(for: store)
                : nil
            let sections: DrawerSidebarSnapshot = {
                if pauseSnapshotUpdates {
                    return cachedLiveSnapshot
                        ?? sideEffectState.lastRenderedSnapshot
                        ?? Self.cachedPersistentSnapshot(for: store)?.snapshot
                        ?? DrawerSidebarSnapshot(pinned: [], projects: [], recents: [], flat: [])
                }
                if !shouldDeferLiveSnapshot {
                    let computed = computeSidebarSnapshot()
                    sideEffectState.lastRenderedSnapshot = computed
                    if usesLiveData && !store.isVerificationMode && searchQuery.isEmpty {
                        Self.storePersistentSnapshot(computed, key: liveSnapshotTaskKey, for: store)
                    }
                    return computed
                }
                if let cached = cachedLiveSnapshot, cachedLiveSnapshotKey == liveSnapshotTaskKey {
                    sideEffectState.lastRenderedSnapshot = cached
                    return cached
                }
                if let persistentEntry, persistentEntry.key == liveSnapshotTaskKey {
                    sideEffectState.lastRenderedSnapshot = persistentEntry.snapshot
                    return persistentEntry.snapshot
                }
                if let fallback = cachedLiveSnapshot ?? sideEffectState.lastRenderedSnapshot ?? persistentEntry?.snapshot {
                    return fallback
                }
                let initial = computeSidebarSnapshot()
                sideEffectState.lastRenderedSnapshot = initial
                if searchQuery.isEmpty {
                    Self.storePersistentSnapshot(initial, key: liveSnapshotTaskKey, for: store)
                }
                return initial
            }()
            let pinnedRows = sections.pinned
            let groupBy = store.displayOptions.groupBy
            let pinnedProjectGroups = (store.displayOptions.archivedOnly || groupBy == .none)
                ? []
                : sections.projects.filter { store.isProjectPinned($0.id) }
            let unpinnedProjects = (store.displayOptions.archivedOnly || groupBy == .none)
                ? sections.projects
                : sections.projects.filter { !store.isProjectPinned($0.id) }
            let hasPinnedSection = !pinnedRows.isEmpty || !pinnedProjectGroups.isEmpty
            let isPinnedCollapsed = searchQuery.isEmpty && store.isPinnedSectionCollapsed
            let pinnedEntryCount = pinnedRows.count + pinnedProjectGroups.count
            let recentsGroupId = AntigravityCloudDetector.noProjectDisplayName
            let recentsDisplayName = lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
            let isRecentsCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(recentsGroupId)
            let hasRecentsSection = groupBy != .none && !sections.recents.isEmpty

            let validStickySections: Set<DrawerStickySectionKind> = {
                var result: Set<DrawerStickySectionKind> = [.projects]
                if hasPinnedSection && !isPinnedCollapsed { result.insert(.pinned) }
                if hasRecentsSection && !isRecentsCollapsed { result.insert(.recents) }
                return result
            }()
            let projectsById: [String: DrawerProjectGroup] = Dictionary(
                uniqueKeysWithValues: (pinnedProjectGroups + unpinnedProjects).map { ($0.id, $0) }
            )
            let eligibleStickyProjectIds: Set<String> = Set(
                (pinnedProjectGroups + unpinnedProjects)
                    .filter { group in
                        let collapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
                        return !collapsed && !group.conversations.isEmpty
                    }
                    .map(\.id)
            )
            let flatLayout = buildDrawerFlatLayout(
                sections: sections,
                groupBy: groupBy,
                pinnedProjectGroups: pinnedProjectGroups,
                unpinnedProjects: unpinnedProjects,
                isPinnedCollapsed: isPinnedCollapsed,
                isRecentsCollapsed: isRecentsCollapsed,
                hasRecentsSection: hasRecentsSection,
                recentsGroupId: recentsGroupId,
                recentsDisplayName: recentsDisplayName
            )

            // Fixed Primary Action & Navigation Section (pinned above the scrollable conversation list
            // so pull-to-refresh only pulls conversations beneath the divider — matching Android parity).
            Button {
                if let onNewConversation {
                    onNewConversation()
                } else {
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    store.isSidebarPresented = false
                    store.selectedTab = .agents
                    store.activeRoute = .tabRoot
                }
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "plus")
                        .font(.system(size: 16, weight: .medium))
                    Text(lang.t("New Conversation", "新建对话"))
                        .font(.system(size: 16, weight: .medium))
                    Spacer()
                }
                .foregroundStyle(AntigravityTheme.textPrimary)
                .padding(.horizontal, 14)
                .frame(maxWidth: .infinity, minHeight: 46)
                .background(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(AntigravityTheme.surfaceElevated)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder.opacity(0.65), lineWidth: 0.75)
                )
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .padding(.bottom, 12)
            .accessibilityIdentifier("btn-new-conversation")

            // Primary Navigation Rows (`Automations`, `Customizations`)
            drawerPrimaryNavRow(
                icon: "clock",
                title: lang.t("Automations", "自动化"),
                testId: "drawer-nav-automations"
            ) {
                if let onOpenAutomations {
                    onOpenAutomations()
                } else {
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    store.isSidebarPresented = false
                    store.selectedTab = .automations
                    store.activeRoute = .tabRoot
                }
            }
            .padding(.bottom, 6)

            drawerPrimaryNavRow(
                icon: "puzzlepiece.extension",
                title: lang.t("Plugins", "插件"),
                testId: "drawer-nav-customizations"
            ) {
                if let onOpenCustomizations {
                    onOpenCustomizations()
                } else {
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    store.isSidebarPresented = false
                    store.openGlobalCustomizations()
                }
            }
            .padding(.bottom, 8)

            Divider()
                .overlay(AntigravityTheme.subtleDivider)
                .padding(.horizontal, 14)

            // Reset scroll offset and sticky header state whenever filter/grouping changes so
            // shrinking the list (e.g., enabling Archived Only while scrolled down) never leaves
            // the LazyVStack viewport stranded on a blank offset.
            let drawerScrollResetKey = "\(store.displayOptions.archivedOnly)|\(store.displayOptions.filterScopeLabel)|\(store.displayOptions.groupBy.rawValue)"

            // Single flat LazyVStack (zero nested LazyVStacks) to avoid SwiftUI iOS 18+/26 lazy virtualization
            // collapse / blank-viewport bugs while scrolling long lists. Sticky headers track per-row frames.
            ScrollView(.vertical, showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    let stickyBoundaryIds = flatLayout.stickyIndexMap.boundaryEntryIds
                    ForEach(flatLayout.entries) { entry in
                        drawerFlatEntryView(entry)
                            .modifier(
                                DrawerStickyBoundaryGeometryModifier(
                                    entryId: entry.id,
                                    isBoundary: stickyBoundaryIds.contains(entry.id),
                                    coordinateSpaceName: Self.drawerContentCoordinateSpace,
                                    tracker: stickyTracker
                                )
                            )
                    }

                    let hasAnyVisibleDrawerContent = !pinnedRows.isEmpty
                        || !pinnedProjectGroups.isEmpty
                        || (groupBy == .none
                            ? !sections.flat.isEmpty
                            : (!unpinnedProjects.isEmpty || !sections.recents.isEmpty))

                    if !hasAnyVisibleDrawerContent && searchQuery.isEmpty && store.isDrawerSyncing {
                        VStack(spacing: 10) {
                            ProgressView()
                                .tint(AntigravityTheme.accentPeriwinkle)
                            Text(lang.t("Loading conversations...", "正在加载对话..."))
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 36)
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("sidebar-loading-state")
                    } else if !hasAnyVisibleDrawerContent && searchQuery.isEmpty && (store.displayOptions.archivedOnly || store.displayOptions.filterScopeLabel != "All conversations") {
                        VStack(spacing: 10) {
                            Image(systemName: store.displayOptions.archivedOnly ? "archivebox" : "line.3.horizontal.decrease.circle")
                                .font(.system(size: 22, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Text(
                                store.displayOptions.archivedOnly
                                    ? lang.t("No archived conversations", "暂无已归档对话")
                                    : lang.t("No matching conversations", "暂无符合条件的对话")
                            )
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            Button {
                                store.updateDisplayOptions {
                                    $0.archivedOnly = false
                                    $0.filterScopeLabel = "All conversations"
                                }
                            } label: {
                                Text(lang.t("Show all conversations", "显示全部对话"))
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 7)
                                    .background(
                                        Capsule()
                                            .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                                    )
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-sidebar-clear-filter")
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 36)
                        .accessibilityIdentifier("sidebar-empty-filter-state")
                    }
                }
                .padding(.bottom, 16)
                .coordinateSpace(name: Self.drawerContentCoordinateSpace)
                .antigravityPullToRefreshStyle(isEnabled: usesLiveData && store.hasPairedBackend)
            }
            .antigravityRefreshable(isEnabled: usesLiveData && store.hasPairedBackend) {
                guard usesLiveData, store.hasPairedBackend else { return }
                if store.isLiveBackendConnected || store.isCloudOnline {
                    _ = await store.refreshConversationsForHostScope(store.selectedHostScope, forceFullSync: true)
                } else {
                    await store.reconnectNow(userInitiated: true)
                }
            }
            .id(drawerScrollResetKey)
            .onScrollGeometryChange(for: Double.self) { geometry in
                Double(geometry.contentOffset.y + geometry.contentInsets.top)
            } action: { _, offsetY in
                stickyTracker.updateScrollOffset(offsetY)
            }
            .onScrollPhaseChange { _, newPhase in
                preloadCoalescer.setScrolling(newPhase != .idle) { ids in
                    for id in ids {
                        store.requestPreloadForVisibleConversation(id)
                    }
                }
            }
            .onChange(of: drawerScrollResetKey) { _, _ in
                stickyTracker.reset()
            }
            .onChange(of: flatLayout.stickyIndexMap, initial: true) { _, indexMap in
                stickyTracker.updateIndexMap(indexMap)
            }
            .overlay(alignment: .top) {
                DrawerStickyOverlayView(
                    tracker: stickyTracker,
                    validSections: validStickySections,
                    eligibleProjectIds: eligibleStickyProjectIds,
                    hairlineHeight: trailingHairlineWidth,
                    tier1Content: { section in
                        switch section {
                        case .pinned:
                            drawerPinnedSectionHeader(
                                isPinnedCollapsed: isPinnedCollapsed,
                                pinnedEntryCount: pinnedEntryCount,
                                isSticky: true
                            )
                        case .projects:
                            drawerProjectsSectionHeader(groupBy: groupBy, isSticky: true)
                        case .recents:
                            drawerRecentsSectionHeader(
                                recentsGroupId: recentsGroupId,
                                recentsDisplayName: recentsDisplayName,
                                recentsCount: sections.recents.count,
                                isRecentsCollapsed: isRecentsCollapsed,
                                isSticky: true
                            )
                        }
                    },
                    tier2Content: { projectId, section in
                        if let group = projectsById[projectId] {
                            let isPinnedGroup = (section == .pinned)
                            let isNested = !isPinnedGroup && groupBy == .host
                            drawerProjectGroupHeaderRow(
                                group,
                                nestedUnderRuntime: isNested,
                                isPinnedGroup: isPinnedGroup,
                                isSticky: true
                            )
                            .overlay(alignment: .leading) {
                                if isNested {
                                    Rectangle()
                                        .fill(AntigravityTheme.cardBorder)
                                        .frame(width: 1)
                                        .padding(.leading, 25.5)
                                        .allowsHitTesting(false)
                                }
                            }
                        }
                    }
                )
            }

            // Bottom Pinned Settings Footer (`ios-drawer.png`)
            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            Button {
                if let onOpenSettings {
                    onOpenSettings()
                } else {
                    store.discardPendingDraftConversation()
                    store.discardUnsentEmptyLocalDrafts()
                    store.isSidebarPresented = false
                    store.activeRoute = .pairingSettings
                }
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "gearshape")
                        .font(.system(size: 17, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    Text(lang.t("Settings", "设置"))
                        .font(.system(size: 16, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Spacer()
                }
                .padding(.horizontal, 18)
                .frame(maxWidth: .infinity, minHeight: 54)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("drawer-nav-settings")
        }
        .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(AntigravityTheme.cardBorder)
                .frame(width: trailingHairlineWidth)
                .ignoresSafeArea(edges: .vertical)
        }
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .overlay(alignment: .bottom) {
            if let message = copiedFeedbackMessage {
                HStack(spacing: 6) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusDone)
                    Text(message)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .lineLimit(1)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(
                    Capsule()
                        .fill(AntigravityTheme.surfacePopover)
                )
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .shadow(color: AntigravityTheme.glassShadow, radius: 12, x: 0, y: 4)
                .padding(.bottom, 64)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .accessibilityIdentifier("drawer-copy-toast")
            }
        }
        .alert(
            lang.t("Rename Conversation", "重命名会话"),
            isPresented: Binding(
                get: { renameTargetRow != nil },
                set: { presented in
                    if !presented {
                        renameTargetRow = nil
                        renameDraftTitle = ""
                    }
                }
            )
        ) {
            TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                renameTargetRow = nil
                renameDraftTitle = ""
            }
            Button(lang.t("Save", "保存")) {
                if let target = renameTargetRow {
                    let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty {
                        store.renameCascade(target.id, newTitle: trimmed)
                    }
                }
                renameTargetRow = nil
                renameDraftTitle = ""
            }
            .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .alert(
            lang.t("Delete Conversation?", "删除此会话？"),
            isPresented: Binding(
                get: { deleteTargetRow != nil },
                set: { presented in
                    if !presented { deleteTargetRow = nil }
                }
            ),
            presenting: deleteTargetRow
        ) { target in
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                deleteTargetRow = nil
            }
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteCascade(target.id)
                deleteTargetRow = nil
            }
        } message: { target in
            Text(
                lang.t(
                    "\"\(target.title)\" will be permanently deleted.",
                    "“\(target.title)”将被永久删除，无法恢复。"
                )
            )
        }
        .onAppear {
            if isVisible {
                scheduleDrawerOpenSideEffects(includeOfflineRecovery: store.isSidebarPresented)
            } else if usesLiveData && !store.isVerificationMode && cachedLiveSnapshot == nil {
                // Idle keep-alive prewarm: populate the initial snapshot once offscreen so the
                // very first drawer open renders rows immediately without firing network refreshes.
                sideEffectState.prewarmSnapshotTask?.cancel()
                sideEffectState.prewarmSnapshotTask = Task { @MainActor in
                    await Task.yield()
                    guard !Task.isCancelled, cachedLiveSnapshot == nil else { return }
                    let snapshot = computeSidebarSnapshot()
                    sideEffectState.lastRenderedSnapshot = snapshot
                    cachedLiveSnapshot = snapshot
                }
            }
        }
        .onChange(of: isVisible) { _, visible in
            if visible {
                sideEffectState.prewarmSnapshotTask?.cancel()
                sideEffectState.prewarmSnapshotTask = nil
                scheduleDrawerOpenSideEffects(includeOfflineRecovery: true)
            } else {
                sideEffectState.openSideEffectTask?.cancel()
                sideEffectState.openSideEffectTask = nil
                preloadCoalescer.reset()
                stickyTracker.reset()
            }
        }
        .onDisappear {
            sideEffectState.openSideEffectTask?.cancel()
            sideEffectState.openSideEffectTask = nil
            sideEffectState.copiedFeedbackTask?.cancel()
            sideEffectState.copiedFeedbackTask = nil
            sideEffectState.prewarmSnapshotTask?.cancel()
            sideEffectState.prewarmSnapshotTask = nil
            preloadCoalescer.reset()
        }
        .onChange(of: searchQuery) { _, _ in
            stickyTracker.reset()
        }
        .task(id: liveSnapshotTaskKey) { @MainActor in
            guard shouldDeferLiveSnapshot, liveSnapshotTaskKey != 0 else { return }
            if let cached = cachedLiveSnapshot, cachedLiveSnapshotKey == liveSnapshotTaskKey {
                sideEffectState.lastRenderedSnapshot = cached
                sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
                return
            }
            if let persistent = Self.cachedPersistentSnapshot(for: store), persistent.key == liveSnapshotTaskKey {
                sideEffectState.lastRenderedSnapshot = persistent.snapshot
                sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
                cachedLiveSnapshot = persistent.snapshot
                cachedLiveSnapshotKey = liveSnapshotTaskKey
                return
            }
            guard sideEffectState.lastComputedSnapshotKey != liveSnapshotTaskKey else { return }
            if !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                try? await Task.sleep(for: .milliseconds(100))
                guard !Task.isCancelled else { return }
            }
            let updated = computeSidebarSnapshot()
            sideEffectState.lastRenderedSnapshot = updated
            sideEffectState.lastComputedSnapshotKey = liveSnapshotTaskKey
            cachedLiveSnapshot = updated
            cachedLiveSnapshotKey = liveSnapshotTaskKey
            if searchQuery.isEmpty {
                Self.storePersistentSnapshot(updated, key: liveSnapshotTaskKey, for: store)
            }
        }
    }

    private func drawerPinnedSectionHeader(
        isPinnedCollapsed: Bool,
        pinnedEntryCount: Int,
        isSticky: Bool
    ) -> some View {
        let pinnedLabel = lang.t("Pinned", "已置顶")
        return HStack(spacing: 2) {
            Button {
                AntigravityHaptics.selection()
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    store.togglePinnedSectionCollapsedPersisted()
                }
            } label: {
                HStack(spacing: 8) {
                    Text(pinnedLabel)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isPinnedCollapsed {
                        Text("\(pinnedEntryCount)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .accessibilityIdentifier(isSticky ? "sticky-sidebar-pinned-collapsed-count" : "sidebar-pinned-collapsed-count")
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 34, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(isPinnedCollapsed ? lang.t("Collapsed", "已收起") : lang.t("Expanded", "已展开"))
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-pinned" : "sidebar-section-pinned")

            Button {
                AntigravityHaptics.selection()
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    store.togglePinnedSectionCollapsedPersisted()
                }
            } label: {
                Image(systemName: isPinnedCollapsed ? "chevron.right" : "chevron.down")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPinnedCollapsed ? lang.t("Expand \(pinnedLabel)", "展开 \(pinnedLabel)") : lang.t("Collapse \(pinnedLabel)", "收起 \(pinnedLabel)"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-pinned" : "btn-toggle-pinned")
        }
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
    }

    private func drawerProjectsSectionHeader(groupBy: DisplayGroupBy, isSticky: Bool) -> some View {
        HStack(spacing: 8) {
            Text(groupBy == .none ? lang.t("Conversations", "对话") : lang.t("Projects", "项目"))
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-projects" : "sidebar-section-projects")

            DrawerSyncingBadgeView(store: store, isSticky: isSticky)

            Spacer()

            Button {
                if let onOpenDisplayOptions {
                    onOpenDisplayOptions()
                } else {
                    store.presentedSheet = .displayOptions
                }
            } label: {
                Image(systemName: "line.3.horizontal.decrease")
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Display options", "显示选项"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-display-options" : "btn-display-options")

            Button {
                if let onOpenNewProject {
                    onOpenNewProject()
                } else {
                    store.presentedSheet = .createProject
                }
            } label: {
                Image(systemName: "folder.badge.plus")
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("New project", "新建项目"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-new-project" : "btn-new-project")
        }
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
    }

    private func drawerRecentsSectionHeader(
        recentsGroupId: String,
        recentsDisplayName: String,
        recentsCount: Int,
        isRecentsCollapsed: Bool,
        isSticky: Bool
    ) -> some View {
        HStack(spacing: 2) {
            Button {
                withAnimation(.snappy(duration: 0.2)) {
                    store.toggleProjectCollapsedPersisted(recentsGroupId)
                }
            } label: {
                HStack(spacing: 8) {
                    Text(recentsDisplayName)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isRecentsCollapsed {
                        Text("\(recentsCount)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(recentsGroupId)" : "project-collapsed-count-\(recentsGroupId)")
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 34, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-section-recents" : "project-header-\(recentsGroupId)")
            .contextMenu {
                Button {
                    if let onOpenConversation {
                        onOpenConversation("new-\(recentsTargetProjectId)")
                    } else {
                        store.isSidebarPresented = false
                        _ = store.createConversationInProject(recentsTargetProjectId)
                    }
                } label: {
                    Label(lang.t("New Conversation", "新建对话"), systemImage: "plus.bubble")
                }
            }

            Button {
                withAnimation(.snappy(duration: 0.2)) {
                    store.toggleProjectCollapsedPersisted(recentsGroupId)
                }
            } label: {
                Image(systemName: isRecentsCollapsed ? "chevron.right" : "chevron.down")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .frame(width: 32, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isRecentsCollapsed ? lang.t("Expand \(recentsDisplayName)", "展开 \(recentsDisplayName)") : lang.t("Collapse \(recentsDisplayName)", "收起 \(recentsDisplayName)"))
            .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-project-\(recentsGroupId)" : "btn-toggle-project-\(recentsGroupId)")

            Button {
                if let onOpenConversation {
                    onOpenConversation("new-\(recentsTargetProjectId)")
                } else {
                    store.isSidebarPresented = false
                    _ = store.createConversationInProject(recentsTargetProjectId)
                }
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 36, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(recentsGroupId)" : "btn-add-conv-\(recentsGroupId)")
        }
        .padding(.leading, 18)
        .padding(.trailing, 10)
        .padding(.vertical, 4)
    }

    private func drawerRuntimeSectionHeader(isCloud: Bool, topPadding: CGFloat) -> some View {
        let iconTint = isCloud ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.statusDone
        let textTint = isCloud ? AntigravityTheme.accentPeriwinkle.opacity(0.92) : AntigravityTheme.textSecondary
        return HStack(spacing: 6) {
            Image(systemName: isCloud ? "cloud.fill" : "laptopcomputer")
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(iconTint)
                .frame(width: 16)
            Text(isCloud ? lang.t("Cloud", "云端") : lang.t("Local", "本地"))
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(textTint)
            Spacer()
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(isCloud ? "sidebar-projects-section-cloud" : "sidebar-projects-section-local")
        .padding(.leading, 18)
        .padding(.trailing, 14)
        .padding(.top, topPadding)
        .padding(.bottom, 3)
    }

    @ViewBuilder
    private func drawerFlatEntryView(_ entry: DrawerFlatEntry) -> some View {
        switch entry {
        case .sectionSpacer(_, let height):
            Color.clear
                .frame(height: height)

        case .pinnedHeader(let isCollapsed, let entryCount):
            drawerPinnedSectionHeader(
                isPinnedCollapsed: isCollapsed,
                pinnedEntryCount: entryCount,
                isSticky: false
            )
            .onGeometryChange(for: Double.self) { proxy in
                Double(proxy.size.height)
            } action: { height in
                stickyTracker.updateSectionHeaderHeight(.pinned, height: height)
            }

        case .pinnedConversation(let row):
            drawerConversationItem(row, indentLevel: 0)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .projectsSectionHeader(let groupBy):
            drawerProjectsSectionHeader(groupBy: groupBy, isSticky: false)
                .onGeometryChange(for: Double.self) { proxy in
                    Double(proxy.size.height)
                } action: { height in
                    stickyTracker.updateSectionHeaderHeight(.projects, height: height)
                }

        case .runtimeSectionHeader(let isCloud, let topPadding):
            drawerRuntimeSectionHeader(isCloud: isCloud, topPadding: topPadding)
                .padding(.top, 2)

        case .projectHeader(let group, let nestedUnderRuntime, let isPinnedGroup, let isLastInRuntimeSection):
            drawerProjectGroupHeaderRow(
                group,
                nestedUnderRuntime: nestedUnderRuntime,
                isPinnedGroup: isPinnedGroup,
                isSticky: false
            )
            .onGeometryChange(for: Double.self) { proxy in
                Double(proxy.size.height)
            } action: { height in
                stickyTracker.updateProjectHeaderHeight(id: group.id, height: height)
            }
            .padding(.top, 2)
            .overlay(alignment: .leading) {
                if nestedUnderRuntime {
                    drawerRuntimeGuideLine(isLastInRuntimeSection: isLastInRuntimeSection)
                }
            }

        case .projectConversation(let row, _, let nestedUnderRuntime, _, let isLastInRuntimeSection):
            drawerConversationItem(row, indentLevel: nestedUnderRuntime ? 2 : 1)
                .padding(.top, 2)
                .overlay(alignment: .leading) {
                    if nestedUnderRuntime {
                        drawerRuntimeGuideLine(isLastInRuntimeSection: isLastInRuntimeSection)
                    }
                }
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .flatConversation(let row):
            drawerConversationItem(row, indentLevel: 0)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }

        case .recentsHeader(let groupId, let displayName, let count, let isCollapsed):
            drawerRecentsSectionHeader(
                recentsGroupId: groupId,
                recentsDisplayName: displayName,
                recentsCount: count,
                isRecentsCollapsed: isCollapsed,
                isSticky: false
            )
            .onGeometryChange(for: Double.self) { proxy in
                Double(proxy.size.height)
            } action: { height in
                stickyTracker.updateSectionHeaderHeight(.recents, height: height)
            }

        case .recentsConversation(let row):
            drawerConversationItem(row, indented: false)
                .padding(.top, 2)
                .onAppear {
                    preloadCoalescer.handleVisible(id: row.id) { id in
                        store.requestPreloadForVisibleConversation(id)
                    }
                }
        }
    }

    /// Per-row segment of the `.host` grouping tree guide, so the flat list needs no runtime container view.
    private func drawerRuntimeGuideLine(isLastInRuntimeSection: Bool) -> some View {
        Rectangle()
            .fill(AntigravityTheme.cardBorder)
            .frame(width: 1)
            .padding(.leading, 25.5)
            .padding(.bottom, isLastInRuntimeSection ? 6 : 0)
            .allowsHitTesting(false)
    }

    private func drawerProjectGroupHeaderRow(
        _ group: DrawerProjectGroup,
        nestedUnderRuntime: Bool,
        isPinnedGroup: Bool,
        isSticky: Bool
    ) -> some View {
        let isCollapsed = searchQuery.isEmpty && store.isProjectCollapsed(group.id)
        let isProjectPinned = isPinnedGroup || store.isProjectPinned(group.id)
        let leadingIconName: String = {
            if nestedUnderRuntime {
                return "folder"
            }
            return group.isCloud ? "cloud" : "laptopcomputer"
        }()
        let leadingIconTint: Color = group.isCloud
            ? AntigravityTheme.accentPeriwinkle.opacity(0.88)
            : AntigravityTheme.textSecondary
        return HStack(spacing: 2) {
            Button {
                if !group.conversations.isEmpty {
                    withAnimation(.snappy(duration: 0.2)) {
                        store.toggleProjectCollapsedPersisted(group.id)
                    }
                } else if let onSelectProject {
                    onSelectProject(group.id)
                } else {
                    store.isSidebarPresented = false
                    store.selectProject(group.id)
                }
            } label: {
                HStack(spacing: 9) {
                    Image(systemName: leadingIconName)
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(leadingIconTint)
                        .frame(width: 20)
                    Text(group.displayName)
                        .font(.system(size: 15.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    if isPinnedGroup {
                        Image(systemName: "pin.fill")
                            .font(.system(size: 10.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle.opacity(0.88))
                            .accessibilityIdentifier(isSticky ? "sticky-project-pinned-badge-\(group.id)" : "project-pinned-badge-\(group.id)")
                    }
                    if isCollapsed && !group.conversations.isEmpty {
                        Text("\(group.conversations.count)")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .accessibilityIdentifier(isSticky ? "sticky-project-collapsed-count-\(group.id)" : "project-collapsed-count-\(group.id)")
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 38, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(group.isCloud ? "cloud" : "local")
            .accessibilityIdentifier(isSticky ? "sticky-project-header-\(group.id)" : "project-header-\(group.id)")
            .contextMenu {
                Button {
                    withAnimation(.snappy(duration: 0.2)) {
                        store.toggleProjectPinnedPersisted(group.id)
                    }
                } label: {
                    Label(
                        isProjectPinned ? lang.t("Unpin Project", "取消置顶项目") : lang.t("Pin Project", "置顶项目"),
                        systemImage: isProjectPinned ? "pin.slash" : "pin"
                    )
                }

                Button {
                    copyTextWithToast(group.displayName, label: lang.t("project name", "项目名称"))
                } label: {
                    Label(lang.t("Copy Project Name", "复制项目名称"), systemImage: "doc.on.doc")
                }

                Divider()

                Button {
                    if let onOpenConversation {
                        onOpenConversation("new-\(group.id)")
                    } else {
                        store.isSidebarPresented = false
                        _ = store.createConversationInProject(group.id)
                    }
                } label: {
                    Label(lang.t("New Conversation in Project", "在项目中新建会话"), systemImage: "plus.bubble")
                }

                Button {
                    if let onOpenProjectCustomizations {
                        onOpenProjectCustomizations(group.id)
                    } else {
                        store.isSidebarPresented = false
                        store.openProjectCustomizations(projectId: group.id)
                    }
                } label: {
                    Label(lang.t("Project Rules & Skills", "项目规则与技能"), systemImage: "doc.text")
                }

                if !group.isCloud {
                    Button {
                        store.revealProjectInFinder(group.id)
                    } label: {
                        Label(lang.t("Reveal in Finder on Mac", "在 Mac 访达中显示"), systemImage: "laptopcomputer")
                    }
                }
            }

            if !group.conversations.isEmpty {
                Button {
                    withAnimation(.snappy(duration: 0.2)) {
                        store.toggleProjectCollapsedPersisted(group.id)
                    }
                } label: {
                    Image(systemName: isCollapsed ? "chevron.right" : "chevron.down")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .frame(width: 32, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isCollapsed ? lang.t("Expand \(group.displayName)", "展开 \(group.displayName)") : lang.t("Collapse \(group.displayName)", "收起 \(group.displayName)"))
                .accessibilityIdentifier(isSticky ? "sticky-btn-toggle-project-\(group.id)" : "btn-toggle-project-\(group.id)")
            }

            Button {
                if let onOpenConversation {
                    onOpenConversation("new-\(group.id)")
                } else {
                    store.isSidebarPresented = false
                    _ = store.createConversationInProject(group.id)
                }
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 36, height: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(isSticky ? "sticky-btn-add-conv-\(group.id)" : "btn-add-conv-\(group.id)")
        }
        .padding(.leading, nestedUnderRuntime ? 36 : 18)
        .padding(.trailing, 10)
        .padding(.vertical, 2)
    }

    private func drawerPrimaryNavRow(
        icon: String,
        title: String,
        testId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 22)
                Text(title)
                    .font(.system(size: 16, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                Spacer()
            }
            .padding(.horizontal, 18)
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    private func drawerConversationItem(_ row: DrawerConversationRow, indented: Bool) -> some View {
        drawerConversationItem(row, indentLevel: indented ? 1 : 0)
    }

    private func drawerConversationItem(_ row: DrawerConversationRow, indentLevel: Int) -> some View {
        let outerLeading: CGFloat = indentLevel >= 2 ? 30 : 10
        let innerLeading: CGFloat = {
            switch indentLevel {
            case 2...: return 24
            case 1: return 28
            default: return 14
            }
        }()
        return Button {
            if let onOpenConversation {
                onOpenConversation(row.id)
            } else {
                store.isSidebarPresented = false
                store.selectCascade(row.id)
            }
        } label: {
            HStack(spacing: 10) {
                Text(row.title)
                    .font(.system(size: 15.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)

                Spacer(minLength: 6)

                trailingIndicator(for: row)
            }
            .padding(.leading, innerLeading)
            .padding(.trailing, 14)
            .frame(maxWidth: .infinity, minHeight: 42)
            .background(
                RoundedRectangle(cornerRadius: 11, style: .continuous)
                    .fill(row.isSelected ? AntigravityTheme.surfaceElevated : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.leading, outerLeading)
        .padding(.trailing, 10)
        .contextMenu {
            let showProjectPinSplit = row.projectId != nil && store.displayOptions.groupBy == .project
            Button {
                renameDraftTitle = row.title
                renameTargetRow = row
            } label: {
                Label(lang.t("Rename", "重命名"), systemImage: "pencil")
            }

            Button {
                store.togglePinCascade(row.id)
            } label: {
                let pinTitle: String = {
                    if showProjectPinSplit {
                        return row.isPinned
                            ? lang.t("Unpin This Conversation", "取消置顶此会话")
                            : lang.t("Pin This Conversation", "置顶此会话")
                    }
                    return row.isPinned ? lang.t("Unpin", "取消置顶") : lang.t("Pin", "置顶")
                }()
                Label(pinTitle, systemImage: row.isPinned ? "pin.slash" : "pin")
            }

            if showProjectPinSplit, let projectId = row.projectId {
                let isProjectPinned = store.isProjectPinned(projectId)
                Button {
                    withAnimation(.snappy(duration: 0.2)) {
                        store.toggleProjectPinnedPersisted(projectId)
                    }
                } label: {
                    Label(
                        isProjectPinned
                            ? lang.t("Unpin Project", "取消置顶项目")
                            : lang.t("Pin Entire Project", "置顶整个项目"),
                        systemImage: isProjectPinned ? "pin.slash" : "pin"
                    )
                }
            }

            Button {
                store.toggleUnreadCascade(row.id)
            } label: {
                Label(
                    row.isUnread ? lang.t("Mark Read", "标为已读") : lang.t("Mark Unread", "标为未读"),
                    systemImage: row.isUnread ? "envelope.open" : "envelope.badge"
                )
            }

            Divider()

            Menu {
                Button {
                    copyTextWithToast(row.title, label: lang.t("conversation name", "会话名称"))
                } label: {
                    Label(lang.t("Conversation Name", "会话名称"), systemImage: "text.quote")
                }

                Button {
                    copyTextWithToast(row.id, label: lang.t("conversation ID", "会话 ID"))
                } label: {
                    Label(lang.t("Conversation ID", "会话 ID"), systemImage: "number")
                }

                if let projectName = row.projectDisplayName, !projectName.isEmpty {
                    Button {
                        copyTextWithToast(projectName, label: lang.t("project name", "项目名称"))
                    } label: {
                        Label(lang.t("Project Name", "项目名称"), systemImage: "folder")
                    }
                }
            } label: {
                Label(lang.t("Copy", "复制"), systemImage: "doc.on.doc")
            }

            Divider()

            if row.isActive {
                Button {
                    store.stopCascadeStreaming(row.id)
                } label: {
                    Label(lang.t("Stop", "停止"), systemImage: "stop.circle")
                }
            }

            Button {
                store.setCascadeArchived(row.id, isArchived: !row.isArchived)
            } label: {
                Label(
                    row.isArchived ? lang.t("Unarchive", "取消归档") : lang.t("Archive", "归档"),
                    systemImage: row.isArchived ? "tray.and.arrow.up" : "archivebox"
                )
            }

            Button(role: .destructive) {
                deleteTargetRow = row
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
        }
        .accessibilityIdentifier("drawer-conv-\(row.id)")
    }

    @ViewBuilder
    private func trailingIndicator(for row: DrawerConversationRow) -> some View {
        if row.hasFailedSend {
            ZStack {
                Circle()
                    .fill(AntigravityTheme.statusError.opacity(0.22))
                    .frame(width: 18, height: 18)
                Circle()
                    .fill(AntigravityTheme.statusError)
                    .frame(width: 8, height: 8)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Send failed", "发送失败"))
            .accessibilityIdentifier("drawer-failed-dot-\(row.id)")
        } else if row.isRetryingSend {
            AntigravityThinSpinnerView(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected),
                size: 14,
                lineWidth: 2.0,
                tint: AntigravityTheme.statusWaiting
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Retrying send", "正在重试发送"))
            .accessibilityIdentifier("drawer-retrying-\(row.id)")
        } else if row.status == .waiting {
            Circle()
                .fill(AntigravityTheme.statusWaiting)
                .frame(width: 8, height: 8)
        } else if row.status == .inProgress || row.status == .pending {
            AntigravityRunningArcIndicatorView(
                isAnimated: isVisible && (!store.isVerificationMode || store.isLiveBackendConnected)
            )
                .accessibilityIdentifier("loading-four-dots-\(row.id)")
        } else if row.isUnread {
            Circle()
                .fill(AntigravityTheme.accentPeriwinkle)
                .frame(width: 8, height: 8)
        } else if !row.timestampLabel.isEmpty {
            Text(row.timestampLabel)
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(AntigravityTheme.textMuted)
        }
    }

    /// Coalesces and defers drawer-open preloads & stale network refreshes past the slide-in spring
    /// so interactive swipe frames never compete with `scheduleConversationPreload()` or redundant
    /// full-list refreshes when the summary push stream is already healthy.
    private func scheduleDrawerOpenSideEffects(includeOfflineRecovery: Bool) {
        sideEffectState.openSideEffectTask?.cancel()
        if store.isVerificationMode {
            store.scheduleConversationPreload()
            if includeOfflineRecovery {
                store.triggerPassiveOfflineRecoveryIfNeeded()
            }
            sideEffectState.openSideEffectTask = Task { @MainActor in
                await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: 5.0, verifyEndToEnd: false)
                guard !Task.isCancelled else { return }
                _ = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: 8.0)
            }
            return
        }
        preloadCoalescer.setPresentationSettling(true) { _ in }
        sideEffectState.openSideEffectTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled, store.isSidebarPresented else { return }
            preloadCoalescer.setPresentationSettling(false) { ids in
                for id in ids {
                    store.requestPreloadForVisibleConversation(id)
                }
            }
            store.scheduleConversationPreload()
            if includeOfflineRecovery && (!store.isLiveBackendConnected || !store.activeHost.isOnline) {
                store.triggerPassiveOfflineRecoveryIfNeeded()
            }
            let hostProbeMinInterval: TimeInterval = (store.isLiveBackendConnected && store.activeHost.isOnline) ? 20.0 : 5.0
            await store.refreshAvailableRelayHostsIfStale(minIntervalSeconds: hostProbeMinInterval, verifyEndToEnd: false)
            guard !Task.isCancelled, store.isSidebarPresented else { return }
            let drawerRefreshMinInterval: TimeInterval = store.isSummaryStreamHealthy ? 45.0 : 12.0
            _ = await store.refreshConversationsForDrawerIfNeeded(minIntervalSeconds: drawerRefreshMinInterval)
        }
    }

    private func dismissDrawer() {
        if let onClose {
            onClose()
        } else {
            withAnimation(.spring(duration: 0.28, bounce: 0.0)) {
                store.isSidebarPresented = false
            }
        }
    }
}

/// Leaf badge isolating `store.isDrawerSyncing` so sync-start/finish toggles never
/// invalidate `AgentsSidebarDrawerPanelView.body` or recompute the full sidebar snapshot.
private struct DrawerSyncingBadgeView: View {
    @Bindable var store: AntigravitySessionStore
    let isSticky: Bool

    var body: some View {
        if store.isDrawerSyncing {
            HStack(spacing: 5) {
                ProgressView()
                    .controlSize(.mini)
                    .tint(AntigravityTheme.textSecondary)
                Text(store.appearancePreferences.language.t("Syncing", "同步中"))
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textMuted)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier(isSticky ? "sticky-sidebar-syncing-indicator" : "sidebar-syncing-indicator")
        }
    }
}

// MARK: - Home Pending Approvals Sheet (iOS 26 Liquid Glass / iOS 18 Material)

private struct HomePendingApprovalsSheet: View {
    @Bindable var store: AntigravitySessionStore
    let waitingConversations: [CascadeSummary]
    var onSelectConversation: (String) -> Void
    var onDismiss: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var resolvingCascadeIds: Set<String> = []
    @State private var isApprovingAll: Bool = false

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var directApprovableConversations: [CascadeSummary] {
        waitingConversations.filter { !store.isWaitingConversationQuestionOnly($0) }
    }

    private func approveOrDeny(_ summary: CascadeSummary, allow: Bool) {
        guard !resolvingCascadeIds.contains(summary.cascadeId), !isApprovingAll else { return }
        if allow {
            AntigravityHaptics.lightImpact()
        } else {
            AntigravityHaptics.softImpact()
        }
        resolvingCascadeIds.insert(summary.cascadeId)
        Task { @MainActor in
            let resolved = await store.resolveWaitingApprovalForConversation(summary.cascadeId, allow: allow)
            resolvingCascadeIds.remove(summary.cascadeId)
            if !resolved && store.isWaitingConversationQuestionOnly(summary) {
                onSelectConversation(summary.cascadeId)
            }
        }
    }

    private func approveAll() {
        let targets = directApprovableConversations
        guard !targets.isEmpty, !isApprovingAll else { return }
        AntigravityHaptics.lightImpact()
        isApprovingAll = true
        Task { @MainActor in
            for summary in targets {
                resolvingCascadeIds.insert(summary.cascadeId)
                _ = await store.resolveWaitingApprovalForConversation(summary.cascadeId, allow: true)
                resolvingCascadeIds.remove(summary.cascadeId)
            }
            isApprovingAll = false
        }
    }

    var body: some View {
        let directCount = directApprovableConversations.count
        VStack(spacing: 0) {
            // Header: Title + Count Badge + Approve All + Close
            HStack(spacing: 8) {
                Text(lang.t("Needs approval", "待审批"))
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)

                Text("\(waitingConversations.count)")
                    .font(.system(size: 12, weight: .bold).monospacedDigit())
                    .foregroundStyle(AntigravityTheme.statusWaiting)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 2.5)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.statusWaiting.opacity(0.14))
                    )
                    .accessibilityIdentifier("approvals-sheet-count")

                Spacer(minLength: 6)

                if directCount > 0 {
                    Button {
                        approveAll()
                    } label: {
                        HStack(spacing: 5) {
                            if isApprovingAll {
                                ProgressView()
                                    .controlSize(.mini)
                                    .tint(AntigravityTheme.inkOnAmberCTA)
                            } else {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 11.5, weight: .bold))
                            }
                            Text(lang.t("Approve All", "全部批准"))
                                .font(.system(size: 13, weight: .semibold))
                        }
                        .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                        .padding(.horizontal, 13)
                        .frame(height: 34)
                        .background(AntigravityTheme.statusWaiting, in: Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .disabled(isApprovingAll || !resolvingCascadeIds.isEmpty)
                    .accessibilityIdentifier("btn-approve-all")
                }

                AntigravityGlassIconButton(
                    systemImage: "xmark",
                    diameter: 32,
                    iconSize: 12.5,
                    iconWeight: .bold,
                    iconTint: AntigravityTheme.inkSecondary,
                    accessibilityLabel: lang.t("Close approvals", "关闭审批列表"),
                    accessibilityIdentifier: "btn-close-approvals-sheet",
                    action: onDismiss
                )
            }
            .padding(.horizontal, 16)
            .padding(.top, 18)
            .padding(.bottom, 12)

            if waitingConversations.isEmpty {
                VStack(spacing: 10) {
                    Spacer(minLength: 24)
                    Image(systemName: "checkmark.circle")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(AntigravityTheme.statusDone)
                    Text(lang.t("All approvals handled", "已全部审批完成"))
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    LazyVStack(spacing: 10) {
                        ForEach(waitingConversations) { summary in
                            approvalItemCard(summary)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 2)
                    .padding(.bottom, 28)
                }
                .scrollBounceBehavior(.basedOnSize)
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .onChange(of: waitingConversations.isEmpty) { _, isEmpty in
            if isEmpty {
                onDismiss()
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home-pending-approvals-sheet")
    }

    private func approvalItemCard(_ summary: CascadeSummary) -> some View {
        let isQuestionOnly = store.isWaitingConversationQuestionOnly(summary)
        let isResolving = resolvingCascadeIds.contains(summary.cascadeId)
        let isCloud = store.isSummaryCloudRuntime(summary)
        let projectLabel = AntigravityCloudDetector.displayProjectLabel(
            summary.projectSlug,
            fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
        )
        let envLabel = isCloud ? lang.t("Cloud", "云端") : lang.t("Local", "本地")
        let actionPreview = store.waitingApprovalPreview(for: summary)
            ?? (isQuestionOnly
                ? lang.t("Needs your reply", "需要你的回复")
                : lang.t("Waiting for your approval", "等待你的审批"))

        return VStack(alignment: .leading, spacing: 10) {
            Button {
                AntigravityHaptics.selection()
                onSelectConversation(summary.cascadeId)
            } label: {
                HStack(alignment: .top, spacing: 10) {
                    VStack(alignment: .leading, spacing: 5) {
                        HStack(spacing: 7) {
                            Circle()
                                .fill(AntigravityTheme.statusWaiting)
                                .frame(width: 7.5, height: 7.5)
                            Text(store.displayTitle(for: summary))
                                .font(.system(size: 14.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }

                        Text("\(projectLabel) · \(envLabel)")
                            .font(.system(size: 11.5, weight: .medium))
                            .foregroundStyle(isCloud ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 2.5)
                            .background(
                                RoundedRectangle(cornerRadius: 6, style: .continuous)
                                    .fill(isCloud
                                        ? AntigravityTheme.accentPeriwinkle.opacity(0.12)
                                        : (colorScheme == .dark ? Color.white.opacity(0.08) : Color.black.opacity(0.055)))
                            )
                    }

                    Spacer(minLength: 6)

                    Image(systemName: "chevron.right")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .padding(.top, 3)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("approval-item-open-\(summary.cascadeId)")

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            HStack(spacing: 8) {
                Text(actionPreview)
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if isQuestionOnly {
                    Button {
                        AntigravityHaptics.selection()
                        onSelectConversation(summary.cascadeId)
                    } label: {
                        HStack(spacing: 4) {
                            Text(lang.t("Reply", "去回复"))
                                .font(.system(size: 12.5, weight: .semibold))
                            Image(systemName: "chevron.right")
                                .font(.system(size: 10.5, weight: .bold))
                        }
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 12)
                        .frame(height: 32)
                        .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .accessibilityIdentifier("btn-approval-item-reply-\(summary.cascadeId)")
                } else {
                    HStack(spacing: 7) {
                        Button {
                            approveOrDeny(summary, allow: false)
                        } label: {
                            Image(systemName: "xmark")
                                .font(.system(size: 11.5, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 32, height: 32)
                                .background(
                                    Circle()
                                        .fill(colorScheme == .dark ? Color.white.opacity(0.09) : Color.black.opacity(0.06))
                                )
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94))
                        .disabled(isResolving || isApprovingAll)
                        .accessibilityLabel(lang.t("Deny", "拒绝"))
                        .accessibilityIdentifier("btn-approval-item-deny-\(summary.cascadeId)")

                        Button {
                            approveOrDeny(summary, allow: true)
                        } label: {
                            HStack(spacing: 4) {
                                if isResolving {
                                    ProgressView()
                                        .controlSize(.mini)
                                        .tint(AntigravityTheme.inkOnAmberCTA)
                                } else {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 11, weight: .bold))
                                }
                                Text(lang.t("Approve", "批准"))
                                    .font(.system(size: 12.5, weight: .semibold))
                            }
                            .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                            .padding(.horizontal, 12)
                            .frame(height: 32)
                            .background(AntigravityTheme.statusWaiting, in: Capsule())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                        .disabled(isResolving || isApprovingAll)
                        .accessibilityIdentifier("btn-approval-item-approve-\(summary.cascadeId)")
                    }
                }
            }
        }
        .padding(14)
        .antigravityGlassSheetCard(cornerRadius: 18)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("approval-item-card-\(summary.cascadeId)")
    }
}

// MARK: - Global Conversation Search Sheet

private struct GlobalConversationSearchSheet: View {
    @Bindable var store: AntigravitySessionStore
    var onSelectConversation: (String) -> Void
    var onSelectProject: (String) -> Void
    var onDismiss: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @FocusState private var isSearchFieldFocused: Bool
    @State private var query: String = ""
    @State private var debouncedMatches: [CascadeSummary] = []
    @State private var hasComputedInitialMatches: Bool = false
    @State private var searchTask: Task<Void, Never>? = nil
    @State private var preloadCoalescer = DrawerScrollPreloadCoalescer()

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func baseSearchPool() -> (summaries: [CascadeSummary], titlesById: [String: String]) {
        let isLive = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
        var seenIds = Set<String>()
        var pool: [CascadeSummary] = []
        pool.reserveCapacity(store.summaries.count)
        var titles: [String: String] = [:]
        titles.reserveCapacity(store.summaries.count)
        for s in store.summaries {
            guard !s.isArchived,
                  !store.isUnsentLocalNewConversation(s.cascadeId),
                  (!isLive || store.summaryMatchesHostScope(s)),
                  seenIds.insert(s.id).inserted else {
                continue
            }
            pool.append(s)
            titles[s.cascadeId] = store.displayTitle(for: s)
        }
        return (pool, titles)
    }

    private func scheduleOffMainSearch(immediate: Bool) {
        searchTask?.cancel()
        let currentQuery = trimmedQuery
        let (pool, titlesById) = baseSearchPool()
        if currentQuery.isEmpty {
            debouncedMatches = Array(pool.prefix(12))
            hasComputedInitialMatches = true
            return
        }
        if immediate || store.isVerificationMode {
            let q = currentQuery.lowercased()
            debouncedMatches = pool.filter { s in
                let title = titlesById[s.cascadeId] ?? s.title
                return title.lowercased().contains(q)
                    || s.projectSlug.lowercased().contains(q)
                    || s.statusSubtitle.lowercased().contains(q)
            }
            hasComputedInitialMatches = true
            return
        }
        searchTask = Task {
            try? await Task.sleep(for: .milliseconds(120))
            guard !Task.isCancelled else { return }
            let matches = await Task.detached(priority: .userInitiated) {
                let q = currentQuery.lowercased()
                return pool.filter { s in
                    let title = titlesById[s.cascadeId] ?? s.title
                    return title.lowercased().contains(q)
                        || s.projectSlug.lowercased().contains(q)
                        || s.statusSubtitle.lowercased().contains(q)
                }
            }.value
            guard !Task.isCancelled else { return }
            await MainActor.run {
                debouncedMatches = matches
                hasComputedInitialMatches = true
            }
        }
    }

    var body: some View {
        let results = hasComputedInitialMatches ? debouncedMatches : Array(baseSearchPool().summaries.prefix(12))
        VStack(spacing: 0) {
            AntigravityLiquidGlassSearchField(
                text: $query,
                placeholder: lang.t("Search conversations & projects", "搜索对话与项目"),
                inputAccessibilityIdentifier: "global-search-input",
                clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容"),
                dismissAccessibilityLabel: lang.t("Close search", "关闭搜索"),
                dismissAccessibilityIdentifier: "btn-close-global-search",
                onDismiss: onDismiss
            )
            .padding(.horizontal, 16)
            .padding(.top, 20)
            .padding(.bottom, 12)
            .onAppear {
                scheduleOffMainSearch(immediate: true)
            }
            .onChange(of: query) { _, _ in
                scheduleOffMainSearch(immediate: false)
            }
            .onChange(of: store.summaries.count) { _, _ in
                scheduleOffMainSearch(immediate: trimmedQuery.isEmpty)
            }
            .onDisappear {
                searchTask?.cancel()
                searchTask = nil
            }

            if results.isEmpty {
                VStack(spacing: 10) {
                    Spacer(minLength: 28)
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Text(
                        trimmedQuery.isEmpty
                            ? lang.t("No recent conversations", "暂无最近对话")
                            : lang.t("No results for \"\(trimmedQuery)\"", "未找到与“\(trimmedQuery)”匹配的对话")
                    )
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.horizontal, 28)
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(
                            trimmedQuery.isEmpty
                                ? lang.t("RECENT", "最近")
                                : lang.t("RESULTS (\(results.count))", "匹配结果（\(results.count)）")
                        )
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.6)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, 6)

                        LazyVStack(spacing: 0) {
                            ForEach(Array(results.enumerated()), id: \.element.id) { index, summary in
                                searchResultRow(summary, showsDivider: index < results.count - 1)
                            }
                        }
                        .antigravityGlassSheetCard(cornerRadius: 20)
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    .padding(.bottom, 28)
                }
                .scrollBounceBehavior(.basedOnSize)
                .antigravitySoftVerticalScrollEdges()
                .onScrollPhaseChange { _, newPhase in
                    preloadCoalescer.setScrolling(newPhase != .idle) { ids in
                        for id in ids {
                            store.requestPreloadForVisibleConversation(id)
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("global-search-sheet")
    }

    private func searchResultRow(_ summary: CascadeSummary, showsDivider: Bool) -> some View {
        let displayProject = AntigravityCloudDetector.displayProjectLabel(
            summary.projectSlug,
            fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
        )
        return VStack(spacing: 0) {
            Button {
                onSelectConversation(summary.cascadeId)
            } label: {
                HStack(spacing: 12) {
                    searchStatusIndicator(for: summary)
                        .frame(width: 16, height: 16)

                    VStack(alignment: .leading, spacing: 2.5) {
                        Text(store.displayTitle(for: summary))
                            .font(.system(size: 15.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                        Text("\(displayProject) · \(summary.statusSubtitle)")
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }

                    Spacer(minLength: 8)

                    Text(AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, language: lang))
                        .font(.system(size: 12.5).monospacedDigit())
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .frame(minHeight: 56)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .onAppear {
                preloadCoalescer.handleVisible(id: summary.cascadeId) { id in
                    store.requestPreloadForVisibleConversation(id)
                }
            }

            if showsDivider {
                Divider()
                    .overlay(AntigravityTheme.subtleDivider)
                    .padding(.leading, 40)
            }
        }
    }

    @ViewBuilder
    private func searchStatusIndicator(for summary: CascadeSummary) -> some View {
        if store.hasFailedSend(for: summary.cascadeId) {
            ZStack {
                Circle()
                    .fill(AntigravityTheme.statusError.opacity(0.22))
                    .frame(width: 16, height: 16)
                Circle()
                    .fill(AntigravityTheme.statusError)
                    .frame(width: 8, height: 8)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Send failed", "发送失败"))
            .accessibilityIdentifier("search-failed-dot-\(summary.cascadeId)")
        } else if store.isRetryingSend(for: summary.cascadeId) {
            AntigravityThinSpinnerView(
                isAnimated: !store.isVerificationMode || store.isLiveBackendConnected,
                size: 14,
                lineWidth: 2.0,
                tint: AntigravityTheme.statusWaiting
            )
        } else if summary.status == .waiting {
            Circle()
                .fill(AntigravityTheme.statusWaiting)
                .frame(width: 8, height: 8)
        } else if summary.status == .inProgress || summary.status == .pending {
            AntigravityRunningArcIndicatorView(isAnimated: !store.isVerificationMode || store.isLiveBackendConnected)
        } else if summary.isUnread {
            Circle()
                .fill(AntigravityTheme.accentPeriwinkle)
                .frame(width: 8, height: 8)
        } else {
            Image(systemName: summary.isCloud ? "cloud" : "bubble.left")
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}

#if canImport(UIKit)
@MainActor
internal enum DeviceStatusMenuIconRenderer {
    private static var cache: [String: UIImage] = [:]

    /// Renders a `24×20pt` always-original `UIImage` combining `laptopcomputer` (neutral hollow when unselected,
    /// `accentPeriwinkle` solid-filled silhouette when selected) with a top-right online (solid emerald dot) or offline
    /// (hollow coral ring) status indicator so iOS `UIMenu` preserves status color and brand selection accent
    /// without reserving a leading checkmark gutter.
    static func image(isOnline: Bool, isSelected: Bool = false, isDark: Bool = true, scale: CGFloat) -> UIImage {
        let clampedScale = max(scale, 2.0)
        let cacheKey = "\(isOnline ? "online" : "offline")-\(isSelected ? "selected" : "unselected")-\(isDark ? "dark" : "light")-\(Int((clampedScale * 10).rounded()))"
        if let cached = cache[cacheKey] {
            return cached
        }

        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let canvasSize = CGSize(width: 24, height: 20)
        let format = UIGraphicsImageRendererFormat()
        format.scale = clampedScale
        format.opaque = false

        let baseColor = isSelected
            ? AntigravityTheme.accentPeriwinkleUIColor
            : AntigravityTheme.inkReadingUIColor
        let glyphAlpha: CGFloat = isOnline
            ? (isSelected ? 1.0 : 0.94)
            : (isSelected ? 0.82 : 0.48)
        let glyphColor = baseColor
            .resolvedColor(with: traits)
            .withAlphaComponent(glyphAlpha)

        let renderer = UIGraphicsImageRenderer(size: canvasSize, format: format)
        let rendered = renderer.image { ctx in
            let cg = ctx.cgContext
            let symbolConfig = UIImage.SymbolConfiguration(pointSize: 15, weight: .regular)
            if let baseSymbol = UIImage(systemName: "laptopcomputer", withConfiguration: symbolConfig) {
                let symbolSize = baseSymbol.size
                let drawRect = CGRect(
                    x: max(0, (21.5 - symbolSize.width) * 0.5),
                    y: max(0, (canvasSize.height - symbolSize.height) * 0.5 + 1.0),
                    width: symbolSize.width,
                    height: symbolSize.height
                )
                if isSelected,
                   let filledImage = filledSilhouetteImage(
                       baseSymbol: baseSymbol,
                       drawRect: drawRect,
                       canvasSize: canvasSize,
                       tintColor: glyphColor,
                       scale: clampedScale
                   ) {
                    filledImage.draw(in: CGRect(origin: .zero, size: canvasSize))
                } else {
                    baseSymbol
                        .withTintColor(glyphColor, renderingMode: .alwaysOriginal)
                        .draw(in: drawRect)
                }
            }

            let dotCenter = CGPoint(x: 19.5, y: 4.8)
            let cutoutRadius: CGFloat = 4.3
            let cutoutRect = CGRect(
                x: dotCenter.x - cutoutRadius,
                y: dotCenter.y - cutoutRadius,
                width: cutoutRadius * 2,
                height: cutoutRadius * 2
            )
            cg.saveGState()
            cg.setBlendMode(.clear)
            cg.fillEllipse(in: cutoutRect)
            cg.restoreGState()

            if isOnline {
                let dotRadius: CGFloat = 3.0
                let dotRect = CGRect(
                    x: dotCenter.x - dotRadius,
                    y: dotCenter.y - dotRadius,
                    width: dotRadius * 2,
                    height: dotRadius * 2
                )
                UIColor(AntigravityTheme.statusDone).resolvedColor(with: traits).setFill()
                cg.fillEllipse(in: dotRect)
            } else {
                let lineWidth: CGFloat = 1.5
                let ringRadius: CGFloat = 3.0 - lineWidth * 0.5
                let ringRect = CGRect(
                    x: dotCenter.x - ringRadius,
                    y: dotCenter.y - ringRadius,
                    width: ringRadius * 2,
                    height: ringRadius * 2
                )
                UIColor(AntigravityTheme.statusError).resolvedColor(with: traits).setStroke()
                cg.setLineWidth(lineWidth)
                cg.strokeEllipse(in: ringRect)
            }
        }.withRenderingMode(.alwaysOriginal)

        cache[cacheKey] = rendered
        return rendered
    }

    /// Renders a `24×20pt` always-original `UIImage` for selected host-scope SF Symbols
    /// (`square.stack.3d.up.fill`, `cloud.fill`) tinted with `accentPeriwinkle` so iOS `UIMenu`
    /// preserves the brand selection accent instead of re-tinting template symbols monochrome.
    static func selectedSymbolImage(systemName: String, isDark: Bool = true, scale: CGFloat) -> UIImage? {
        let clampedScale = max(scale, 2.0)
        let cacheKey = "symbol-\(systemName)-\(isDark ? "dark" : "light")-\(Int((clampedScale * 10).rounded()))"
        if let cached = cache[cacheKey] {
            return cached
        }

        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let symbolConfig = UIImage.SymbolConfiguration(pointSize: 16, weight: .regular)
        guard let baseSymbol = UIImage(systemName: systemName, withConfiguration: symbolConfig) else {
            return nil
        }

        let canvasSize = CGSize(width: 24, height: 20)
        let format = UIGraphicsImageRendererFormat()
        format.scale = clampedScale
        format.opaque = false

        let tintColor = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
        let symbolSize = baseSymbol.size
        let fitScale = min(
            1.0,
            canvasSize.width / max(symbolSize.width, 1),
            canvasSize.height / max(symbolSize.height, 1)
        )
        let drawWidth = symbolSize.width * fitScale
        let drawHeight = symbolSize.height * fitScale
        let drawRect = CGRect(
            x: (canvasSize.width - drawWidth) * 0.5,
            y: (canvasSize.height - drawHeight) * 0.5,
            width: drawWidth,
            height: drawHeight
        )

        let rendered = UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            baseSymbol
                .withTintColor(tintColor, renderingMode: .alwaysOriginal)
                .draw(in: drawRect)
        }.withRenderingMode(.alwaysOriginal)

        cache[cacheKey] = rendered
        return rendered
    }

    /// Fills the enclosed screen interior of the `laptopcomputer` SF Symbol along each horizontal scanline
    /// while preserving its exact outer anti-aliased silhouette, producing a native-looking solid variant.
    private static func filledSilhouetteImage(
        baseSymbol: UIImage,
        drawRect: CGRect,
        canvasSize: CGSize,
        tintColor: UIColor,
        scale: CGFloat
    ) -> UIImage? {
        let maskFormat = UIGraphicsImageRendererFormat()
        maskFormat.scale = scale
        maskFormat.opaque = false
        let maskImage = UIGraphicsImageRenderer(size: canvasSize, format: maskFormat).image { _ in
            baseSymbol
                .withTintColor(.white, renderingMode: .alwaysOriginal)
                .draw(in: drawRect)
        }
        guard let cgMask = maskImage.cgImage else { return nil }

        let width = cgMask.width
        let height = cgMask.height
        guard width > 0, height > 0 else { return nil }

        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.premultipliedLast.rawValue

        var red: CGFloat = 0
        var green: CGFloat = 0
        var blue: CGFloat = 0
        var alpha: CGFloat = 1
        guard tintColor.getRed(&red, green: &green, blue: &blue, alpha: &alpha) else {
            return nil
        }

        let filledCG: CGImage? = pixels.withUnsafeMutableBytes { rawBuffer in
            guard let baseAddress = rawBuffer.baseAddress,
                  let bitmapContext = CGContext(
                      data: baseAddress,
                      width: width,
                      height: height,
                      bitsPerComponent: 8,
                      bytesPerRow: width * 4,
                      space: colorSpace,
                      bitmapInfo: bitmapInfo
                  ) else {
                return nil
            }
            bitmapContext.draw(cgMask, in: CGRect(x: 0, y: 0, width: width, height: height))

            let bytes = rawBuffer
            for y in 0..<height {
                let rowOffset = y * width
                var firstX = -1
                var lastX = -1
                for x in 0..<width {
                    if bytes[(rowOffset + x) * 4 + 3] >= 128 {
                        if firstX == -1 { firstX = x }
                        lastX = x
                    }
                }
                if firstX >= 0 && lastX > firstX {
                    for x in firstX...lastX {
                        bytes[(rowOffset + x) * 4 + 3] = 255
                    }
                }
                for x in 0..<width {
                    let idx = (rowOffset + x) * 4
                    let maskAlpha = CGFloat(bytes[idx + 3]) / 255.0
                    if maskAlpha > 0 {
                        let outAlpha = maskAlpha * alpha
                        bytes[idx + 0] = UInt8(min(255, max(0, (red * outAlpha * 255.0).rounded())))
                        bytes[idx + 1] = UInt8(min(255, max(0, (green * outAlpha * 255.0).rounded())))
                        bytes[idx + 2] = UInt8(min(255, max(0, (blue * outAlpha * 255.0).rounded())))
                        bytes[idx + 3] = UInt8(min(255, max(0, (outAlpha * 255.0).rounded())))
                    } else {
                        bytes[idx + 0] = 0
                        bytes[idx + 1] = 0
                        bytes[idx + 2] = 0
                        bytes[idx + 3] = 0
                    }
                }
            }
            return bitmapContext.makeImage()
        }

        guard let filledCG else { return nil }
        return UIImage(cgImage: filledCG, scale: scale, orientation: .up)
    }
}
#endif
