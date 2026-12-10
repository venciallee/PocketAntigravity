import SwiftUI
import Observation
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

public typealias AntigravityShellController = AntigravityRootContainerView

/// Primary bottom navigation tabs in the Floating Liquid Glass Tab Bar.
public enum ShellTab: String, CaseIterable, Sendable, Identifiable {
    case agents
    case automations
    case settings

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .agents:      return "Agents"
        case .automations: return "Automations"
        case .settings:    return "Settings"
        }
    }

    public func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .agents:      return language.t("Agents", "代理")
        case .automations: return language.t("Automations", "自动化")
        case .settings:    return language.t("Settings", "设置")
        }
    }

    public var symbolName: String {
        switch self {
        case .agents:      return "bubble.left"
        case .automations: return "clock.arrow.circlepath"
        case .settings:    return "slider.horizontal.3"
        }
    }

    public var fabSymbolName: String {
        switch self {
        case .agents:      return "pencil"
        case .automations: return "plus"
        case .settings:    return "qrcode.viewfinder"
        }
    }

    public init(primaryTab: PrimaryTab) {
        switch primaryTab {
        case .agents:      self = .agents
        case .automations: self = .automations
        case .settings:    self = .settings
        }
    }

    public var defaultFABAccessibilityId: String {
        switch self {
        case .agents:      return "fab-compose"
        case .automations: return "fab-add-automation"
        case .settings:    return "fab-pair-host"
        }
    }
}

/// Signature UE01 / UE06 global bottom navigation chrome:
/// Left Floating Liquid Glass 3-Tab Capsule (`Agents` | `Automations` | `Settings`)
/// + Detached Right `56×56pt` Periwinkle (`AntigravityTheme.accentPeriwinkle`) Circular FAB.
public struct AntigravityFloatingTabBar: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang

    public let selectedTab: ShellTab
    public let tabBarAccessibilityId: String
    public let fabAccessibilityId: String
    public var onSelectTab: (ShellTab) -> Void
    public var onTapFAB: () -> Void

    public init(
        selectedTab: ShellTab,
        tabBarAccessibilityId: String = "floating-tab-bar",
        fabAccessibilityId: String? = nil,
        onSelectTab: @escaping (ShellTab) -> Void = { _ in },
        onTapFAB: @escaping () -> Void = {}
    ) {
        self.selectedTab = selectedTab
        self.tabBarAccessibilityId = tabBarAccessibilityId
        self.fabAccessibilityId = fabAccessibilityId ?? selectedTab.defaultFABAccessibilityId
        self.onSelectTab = onSelectTab
        self.onTapFAB = onTapFAB
    }

    public var body: some View {
        let inactiveTabForeground: Color = colorScheme == .dark
            ? AntigravityTheme.inkLabel
            : AntigravityTheme.inkSecondary

        HStack(spacing: 12) {
            // Left: Floating Liquid Glass 3-Tab Capsule
            HStack(spacing: 2) {
                ForEach(ShellTab.allCases) { tab in
                    let isSelected = (tab == selectedTab)
                    Button {
                        onSelectTab(tab)
                    } label: {
                        VStack(spacing: 3) {
                            Image(systemName: tab.symbolName)
                                .font(.system(size: 17, weight: .semibold))
                            Text(tab.localizedTitle(for: lang))
                                .font(.system(size: 11, weight: isSelected ? .semibold : .medium))
                                .lineLimit(1)
                        }
                        .foregroundStyle(
                            isSelected
                                ? AntigravityTheme.accentPeriwinkle
                                : inactiveTabForeground
                        )
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(
                            Group {
                                if isSelected {
                                    Capsule()
                                        .fill(AntigravityTheme.surfaceActiveTabSlot)
                                }
                            }
                        )
                        .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("tab-item-\(tab.rawValue)")
                }
            }
            .padding(4)
            .frame(height: 60)
            .background(
                ZStack {
                    Capsule()
                        .fill(.ultraThinMaterial)
                    Capsule()
                        .fill(AntigravityTheme.surfaceGlassTab.opacity(0.90))
                }
            )
            .overlay(
                Capsule()
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .shadow(color: AntigravityTheme.glassShadow, radius: 18, x: 0, y: 8)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(tabBarAccessibilityId)

            // Right: Detached 56x56pt Periwinkle Circular FAB
            Button {
                onTapFAB()
            } label: {
                Image(systemName: selectedTab.fabSymbolName)
                    .font(.system(size: selectedTab == .automations ? 22 : 19, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(width: 56, height: 56)
                    .background(
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                    )
                    .shadow(color: AntigravityTheme.glassShadow, radius: 14, x: 0, y: 6)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(fabAccessibilityId)
        }
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 6)
    }
}

/// Full-bleed card row `ButtonStyle` ensuring 100% solid pixel hit-testing across
/// text, spacers, and padding on both iOS Simulator (`DeviceHub` mouse clicks) and physical touch,
/// with instant tactile press feedback and zero `PlainButtonStyle` transparent dead zones.
public struct AntigravityInteractiveRowButtonStyle: ButtonStyle {
    public init() {}

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                AntigravityTheme.surfaceCard
                    .overlay(AntigravityTheme.inkReading.opacity(configuration.isPressed ? 0.09 : 0.0))
            )
            .contentShape(Rectangle())
    }
}

/// Adaptive shell container (`AntigravityShellController`) routing all 20 UE v2.1 flows
/// via Sidebar-First IA or rendering deterministic isolated ESDD verification scenes (`UE01`..`UE15`).
public struct AntigravityRootContainerView: View {
    @Bindable public var store: AntigravitySessionStore
    @Binding public var activeVerifyCase: ESDDVerifySceneCase?
    public var activeShowcaseCase: ShowcaseSceneCase?

    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityDesignProfile) private var designProfile
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var selectedTab: ShellTab
    @State private var activeModalSheet: ModalSheetDestination?
    @State private var isOnboardingModalPresented: Bool = false
    @State private var navigationPath: [ShellPushDestination] = []
    @State private var splitColumnVisibility: NavigationSplitViewVisibility = .all
    @State private var activeInspectorDestination: WorkbenchInspectorDestination? = nil
    @State private var settingsScannerTriggered: Bool = false
    @State private var drawerMotion = SidebarDrawerMotionState()
    @State private var shellWidth: CGFloat = 393.0
    #if canImport(UIKit)
    @State private var popGestureHandler = InteractivePopGestureHandler()
    @State private var sidebarGestureHandler = SidebarDrawerGestureHandler()
    #endif

    private enum ModalSheetDestination: String, Identifiable {
        case displayOptions
        case createProject
        case contextMenuPreview

        var id: String { rawValue }
    }

    private enum ShellPushDestination: Hashable {
        case cascadeChat
        case automationDetail(String)
        case rulesAndSkills
        case settings
        case planReview
        case turnDiffReview
    }

    private enum WorkbenchInspectorDestination: Equatable {
        case planReview
        case turnDiffReview
    }

    private var isExpandedWorkbench: Bool {
        horizontalSizeClass == .regular && !store.isVerificationMode
    }

    public init(
        store: AntigravitySessionStore,
        activeVerifyCase: Binding<ESDDVerifySceneCase?>,
        activeShowcaseCase: ShowcaseSceneCase? = nil
    ) {
        self.store = store
        self._activeVerifyCase = activeVerifyCase
        self.activeShowcaseCase = activeShowcaseCase
        self._selectedTab = State(initialValue: ShellTab(primaryTab: store.selectedTab))
    }

    public var body: some View {
        Group {
            if let verifyCase = activeVerifyCase {
                isolatedESDDSceneView(for: verifyCase)
            } else if let showcaseCase = activeShowcaseCase {
                isolatedShowcaseSceneView(for: showcaseCase)
            } else {
                interactiveNavigationView
            }
        }
        .antigravityDesignProfileAuto()
        .antigravityDuoLayoutProfileAuto()
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .onChange(of: store.activeRoute) { _, newRoute in
            if activeVerifyCase == nil {
                syncNavigationPath(from: newRoute)
            }
        }
        .onChange(of: store.selectedTab) { _, newPrimaryTab in
            let mapped = ShellTab(primaryTab: newPrimaryTab)
            if selectedTab != mapped {
                selectedTab = mapped
            }
        }
        .onChange(of: selectedTab) { _, newTab in
            switch newTab {
            case .agents:      store.selectedTab = .agents
            case .automations: store.selectedTab = .automations
            case .settings:    store.selectedTab = .settings
            }
        }
    }

    // MARK: - Interactive Navigation Shell

    private var shouldShowWelcomeShell: Bool {
        if isOnboardingModalPresented {
            return true
        }
        return !store.isVerificationMode && !store.hasPairedBackend && !store.isLiveBackendConnected
    }

    @ViewBuilder
    private var interactiveNavigationView: some View {
        if shouldShowWelcomeShell {
            AntigravityWelcomeView(
                store: store,
                onConnected: {
                    if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                        selectedTab = .agents
                    } else {
                        store.activeRoute = .tabRoot
                        selectedTab = .agents
                    }
                },
                onModalPresentationChanged: { isPresented in
                    isOnboardingModalPresented = isPresented
                }
            )
        } else {
            pairedShellView
        }
    }

    private var drawerWidth: CGFloat {
        min(334.0, max(shellWidth, 320.0) * 0.83)
    }

    private var inspectorPresentedBinding: Binding<Bool> {
        Binding(
            get: { isExpandedWorkbench && activeInspectorDestination != nil },
            set: { isPresented in
                if !isPresented && activeInspectorDestination != nil {
                    activeInspectorDestination = nil
                    if store.activeRoute == .planReview || store.activeRoute == .turnDiffReview {
                        store.activeRoute = .cascadeChat(store.activeCascadeId)
                    }
                }
            }
        )
    }

    @ViewBuilder
    private var detailNavigationStack: some View {
        NavigationStack(path: $navigationPath) {
            withInteractivePopGesture(
                tabRootContentView
                    .antigravityDuoNavigationBarVisibility()
            )
            .navigationDestination(for: ShellPushDestination.self) { destination in
                withInteractivePopGesture(
                    pushedDestinationView(for: destination)
                        .antigravityDuoNavigationBarVisibility(hidesBackButtonWhenHorizontal: true)
                )
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    @ViewBuilder
    private func sidebarPanelView(isDocked: Bool, isVisible: Bool = true) -> some View {
        AgentsSidebarDrawerPanelView(
            store: store,
            isVisible: isVisible,
            onClose: {
                if isDocked {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        splitColumnVisibility = .detailOnly
                    }
                } else {
                    closeSidebarDrawer()
                }
            },
            onNewConversation: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .agents
                store.activeRoute = .tabRoot
            },
            onOpenAutomations: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .automations
                store.activeRoute = .tabRoot
            },
            onOpenCustomizations: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.openGlobalCustomizations()
            },
            onOpenSettings: {
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.activeRoute = .pairingSettings
            },
            onOpenDisplayOptions: {
                activeModalSheet = .displayOptions
            },
            onOpenNewProject: {
                activeModalSheet = .createProject
            },
            onSelectProject: { slug in
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                navigationPath.removeAll()
                selectedTab = .agents
                store.selectProject(slug)
            },
            onOpenProjectCustomizations: { slug in
                store.discardPendingDraftConversation()
                store.discardUnsentEmptyLocalDrafts()
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                store.openProjectCustomizations(projectId: slug)
            },
            onOpenConversation: { convId in
                if !isDocked { closeSidebarDrawer() }
                activeInspectorDestination = nil
                selectedTab = .agents
                openOrCreateConversation(convId, defaultProjectSlug: store.selectedProjectId)
            }
        )
    }

    @ViewBuilder
    private var workbenchInspectorContent: some View {
        switch activeInspectorDestination {
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        case .none:
            EmptyView()
        }
    }

    @ViewBuilder
    private var pairedShellView: some View {
        Group {
            if isExpandedWorkbench {
                NavigationSplitView(columnVisibility: $splitColumnVisibility) {
                    sidebarPanelView(isDocked: true)
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    detailNavigationStack
                        .inspector(isPresented: inspectorPresentedBinding) {
                            workbenchInspectorContent
                                .inspectorColumnWidth(min: 320, ideal: 380, max: 440)
                                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                        }
                }
                .navigationSplitViewStyle(.balanced)
                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            } else {
                ZStack(alignment: .leading) {
                    detailNavigationStack
                        .modifier(
                            SidebarDrawerParallaxModifier(
                                motion: drawerMotion,
                                parallaxPt: designProfile.drawerBackgroundParallaxPt,
                                layoutDirection: layoutDirection
                            )
                        )

                    // Slide-over Left Sidebar Drawer (`UE01B`) — progress and `isSidebarPresented`
                    // are isolated inside leaf views/modifiers so 60–120Hz interactive drags and
                    // open/close toggles never re-evaluate the root shell, NavigationStack, or
                    // home screen composer.
                    SidebarDrawerOverlayMountHost(
                        store: store,
                        motion: drawerMotion,
                        drawerWidth: drawerWidth,
                        layoutDirection: layoutDirection,
                        colorScheme: colorScheme,
                        designProfile: designProfile,
                        onTapScrim: {
                            closeSidebarDrawer()
                        }
                    ) { isPanelVisible in
                        sidebarPanelView(isDocked: false, isVisible: isPanelVisible)
                    }
                    .zIndex(50)
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.width
        } action: { newWidth in
            if newWidth > 0, abs(shellWidth - newWidth) > 0.5 {
                shellWidth = newWidth
            }
        }
        .background {
            SidebarDrawerPresentationObserverView(store: store) { isPresented in
                guard !drawerMotion.isDragging else { return }
                guard drawerMotion.targetPresented != isPresented else { return }
                dismissKeyboard()
                if isPresented {
                    animateDrawerOpen(fromCurrentProgress: drawerMotion.isMounted)
                } else {
                    animateDrawerClosed()
                }
            }
            #if canImport(UIKit)
            SidebarDrawerGestureHostView(
                store: store,
                handler: sidebarGestureHandler,
                isExpandedWorkbench: isExpandedWorkbench,
                canOpenBySwipe: canOpenSidebarBySwipe,
                currentProgress: { drawerMotion.isMounted ? drawerMotion.progress : 0.0 },
                onDragBegan: { startProgress in
                    handleSidebarDragBegan(startProgress)
                },
                onDragChanged: { progress in
                    handleSidebarDragChanged(progress)
                },
                onDragEnded: { shouldOpen, horizontalVelocityPtPerSec, drawerWidthPt, releaseProgress in
                    handleSidebarDragEnded(
                        shouldOpen: shouldOpen,
                        horizontalVelocityPtPerSec: horizontalVelocityPtPerSec,
                        drawerWidthPt: drawerWidthPt,
                        releaseProgress: releaseProgress
                    )
                }
            )
            #endif
        }
        .overlay(alignment: .top) {
            ShellCompatibilityNoticeOverlay(
                store: store,
                lang: lang,
                reduceMotion: reduceMotion
            )
        }
        .onAppear {
            var transaction = Transaction()
            transaction.disablesAnimations = true
            withTransaction(transaction) {
                syncNavigationPath(from: store.activeRoute)
                drawerMotion.targetPresented = store.isSidebarPresented
                drawerMotion.isAnimatingClose = false
                if store.isSidebarPresented {
                    drawerMotion.progress = 1.0
                    drawerMotion.isSettledClosed = false
                    drawerMotion.isMounted = true
                } else {
                    drawerMotion.isSettledClosed = true
                }
            }
            if !store.isSidebarPresented {
                scheduleIdleDrawerPrewarmIfNeeded()
            }
        }
        .onChange(of: navigationPath) { oldPath, newPath in
            if oldPath != newPath {
                dismissKeyboard()
            }
            syncActiveRoute(from: newPath)
        }
        .onChange(of: activeInspectorDestination) { _, newDestination in
            guard isExpandedWorkbench else { return }
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                splitColumnVisibility = (newDestination != nil) ? .detailOnly : .all
            }
        }
        .onChange(of: horizontalSizeClass) { _, newClass in
            let nowExpanded = (newClass == .regular && !store.isVerificationMode)
            if nowExpanded {
                closeSidebarDrawer(immediate: true, unmount: true)
                if navigationPath.last == .planReview {
                    navigationPath.removeLast()
                    activeInspectorDestination = .planReview
                } else if navigationPath.last == .turnDiffReview {
                    navigationPath.removeLast()
                    activeInspectorDestination = .turnDiffReview
                }
            } else {
                if let pendingInspector = activeInspectorDestination {
                    activeInspectorDestination = nil
                    switch pendingInspector {
                    case .planReview:
                        if navigationPath.last != .planReview {
                            navigationPath.append(.planReview)
                        }
                    case .turnDiffReview:
                        if navigationPath.last != .turnDiffReview {
                            navigationPath.append(.turnDiffReview)
                        }
                    }
                }
                if !store.isSidebarPresented {
                    scheduleIdleDrawerPrewarmIfNeeded()
                }
            }
        }
        .background {
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(item: $store.presentedSheet) { modal in
                    switch modal {
                    case .conversationOverview:
                        ConversationOverviewSheetView(store: store)
                    case .sideQuestion:
                        SideQuestionSheetView(store: store)
                    case .swarmBoard(let stepIndex):
                        SwarmBoardSheetView(store: store, stepIndex: stepIndex)
                    case .richArtifactViewer(let artifactPath):
                        RichArtifactViewerSheet(store: store, artifactPath: artifactPath)
                    case .fileDiffPreview(let filePath, let stepIndex):
                        SingleFileDiffSheetView(store: store, filePath: filePath, stepIndex: stepIndex)
                    case .customizationsSettings:
                        CustomizationsSettingsView(store: store, scope: .global)
                    case .automationEdit(let automationId):
                        AutomationEditSheetView(
                            store: store,
                            automationId: automationId,
                            onDismiss: { store.presentedSheet = nil }
                        )
                    case .permissionsPreset:
                        PermissionsSheetView(
                            store: store,
                            isRemoteOverride: store.activeRoute == .tabRoot
                                ? store.isHomeSelectedProjectCloud
                                : store.isActiveSessionCloud,
                            conversationCascadeId: store.activeRoute == .tabRoot ? "" : store.activeCascadeId,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .slashMenu:
                        SlashCommandMenuOverlayView(
                            store: store,
                            showHomeBackdrop: false,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .modelAndMode, .modelConfigPicker:
                        ModelAndModeSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.fraction(0.80), .large], dragIndicator: .visible)
                    case .addContext, .fileMentionPicker:
                        AddContextSheetView(
                            store: store,
                            startExpanded: true,
                            showHomeBackdrop: false,
                            isPresentedAsNativeSheet: true,
                            isCloudSession: store.activeSummary?.isCloud ?? (store.selectedHostScope == .antigravityCloud),
                            workspaceUri: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
                            instanceUuidOverride: store.activeSummary?.originInstanceUuid,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large], dragIndicator: .visible)
                    case .displayOptions:
                        DisplayOptionsSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large], dragIndicator: .visible)
                    case .createProject:
                        CreateProjectSheetView(
                            store: store,
                            isPresentedAsNativeSheet: true,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.large], dragIndicator: .visible)
                    case .contextMenuPreview(let cid):
                        ConversationContextPreviewMenu(
                            store: store,
                            targetCascadeId: cid.isEmpty ? "cas-flaky-settlement" : cid,
                            onDismiss: { store.presentedSheet = nil }
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .permissionGate(let stepIndex):
                        InteractionGateSheetController(store: store, mode: .permissionGate, stepIndex: stepIndex)
                    case .askQuestion(let stepIndex):
                        StructuredQuestionCardView(
                            store: store,
                            stepIndex: stepIndex,
                            isPresentedAsNativeSheet: true
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    case .newCascadeSheet:
                        StructuredQuestionCardView(
                            store: store,
                            isPresentedAsNativeSheet: true
                        )
                        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
                    }
                }
        }
        .background {
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(isPresented: $store.isPresentingCloudReauthSheet) {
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
                            store.isPresentingCloudReauthSheet = false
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
                            store.isPresentingCloudReauthSheet = false
                        }
                    )
                }
        }
        .sheet(item: $activeModalSheet) { sheet in
            switch sheet {
            case .displayOptions:
                DisplayOptionsSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeModalSheet = nil }
                )
                .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large], dragIndicator: .visible)
            case .createProject:
                CreateProjectSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: { activeModalSheet = nil }
                )
                .antigravityLiquidGlassSheet(detents: [.large], dragIndicator: .visible)
            case .contextMenuPreview:
                ConversationContextPreviewMenu(
                    store: store,
                    onDismiss: { activeModalSheet = nil }
                )
                .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
            }
        }
    }

    private var canPopNavigation: Bool {
        !navigationPath.isEmpty
    }

    private var canOpenSidebarBySwipe: Bool {
        guard !canPopNavigation else { return false }
        guard activeModalSheet == nil, store.presentedSheet == nil else { return false }
        return true
    }

    private func dismissKeyboard() {
        #if canImport(UIKit)
        dismissActiveKeyboard()
        #endif
    }

    private func scheduleIdleDrawerPrewarmIfNeeded() {
        guard !isExpandedWorkbench, !store.isVerificationMode, !drawerMotion.isMounted else { return }
        guard drawerMotion.idlePrewarmTask == nil else { return }
        drawerMotion.idlePrewarmTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled,
                  !isExpandedWorkbench,
                  !store.isVerificationMode,
                  !drawerMotion.isMounted,
                  !store.isSidebarPresented,
                  !drawerMotion.isDragging else {
                drawerMotion.idlePrewarmTask = nil
                return
            }
            var prewarmTransaction = Transaction()
            prewarmTransaction.disablesAnimations = true
            withTransaction(prewarmTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
                drawerMotion.isMounted = true
            }
            drawerMotion.idlePrewarmTask = nil
        }
    }

    private func openSidebarDrawer() {
        dismissKeyboard()
        if isExpandedWorkbench {
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                splitColumnVisibility = (splitColumnVisibility == .detailOnly) ? .all : .detailOnly
            }
            return
        }
        drawerMotion.targetPresented = true
        if !store.isSidebarPresented {
            store.isSidebarPresented = true
        }
        animateDrawerOpen(fromCurrentProgress: drawerMotion.isMounted)
    }

    private func closeSidebarDrawer(immediate: Bool = false, unmount: Bool = false) {
        dismissKeyboard()
        drawerMotion.targetPresented = false
        if store.isSidebarPresented {
            store.isSidebarPresented = false
        }
        if immediate {
            drawerMotion.idlePrewarmTask?.cancel()
            drawerMotion.idlePrewarmTask = nil
            drawerMotion.animationGeneration &+= 1
            drawerMotion.isAnimatingClose = false
            var resetTransaction = Transaction()
            resetTransaction.disablesAnimations = true
            withTransaction(resetTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
                if unmount {
                    drawerMotion.isMounted = false
                }
            }
        } else {
            animateDrawerClosed()
        }
    }

    private func animateDrawerOpen(
        fromCurrentProgress: Bool,
        initialVelocity: CGFloat = 0.0
    ) {
        drawerMotion.idlePrewarmTask?.cancel()
        drawerMotion.idlePrewarmTask = nil
        drawerMotion.animationGeneration &+= 1
        let gen = drawerMotion.animationGeneration
        drawerMotion.targetPresented = true
        drawerMotion.isAnimatingClose = false
        if !drawerMotion.isMounted {
            var mountTransaction = Transaction()
            mountTransaction.disablesAnimations = true
            withTransaction(mountTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = false
                drawerMotion.isMounted = true
            }
            Task { @MainActor in
                guard drawerMotion.animationGeneration == gen,
                      store.isSidebarPresented,
                      !drawerMotion.isDragging else { return }
                withAnimation(AntigravityMotion.drawerOpen(reduceMotion: reduceMotion)) {
                    drawerMotion.progress = 1.0
                }
            }
        } else {
            if drawerMotion.isSettledClosed {
                var revealTransaction = Transaction()
                revealTransaction.disablesAnimations = true
                withTransaction(revealTransaction) {
                    drawerMotion.isSettledClosed = false
                }
            }
            if fromCurrentProgress || drawerMotion.progress < 0.999 {
                let animation = abs(initialVelocity) > 0.05
                    ? AntigravityMotion.drawerSettle(
                        initialVelocity: initialVelocity,
                        isClosing: false,
                        reduceMotion: reduceMotion
                    )
                    : AntigravityMotion.drawerOpen(reduceMotion: reduceMotion)
                withAnimation(animation) {
                    drawerMotion.progress = 1.0
                }
            }
        }
    }

    private func animateDrawerClosed(initialVelocity: CGFloat = 0.0) {
        drawerMotion.targetPresented = false
        guard drawerMotion.isMounted else {
            drawerMotion.isAnimatingClose = false
            drawerMotion.isSettledClosed = true
            return
        }
        // Never clip an already-running close animation if a redundant close signal arrives.
        if drawerMotion.isAnimatingClose && drawerMotion.progress <= 0.001 {
            return
        }
        drawerMotion.animationGeneration &+= 1
        let gen = drawerMotion.animationGeneration
        if drawerMotion.progress <= 0.001 {
            drawerMotion.isAnimatingClose = false
            var settleTransaction = Transaction()
            settleTransaction.disablesAnimations = true
            withTransaction(settleTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
            }
            return
        }
        drawerMotion.isAnimatingClose = true
        let animation = abs(initialVelocity) > 0.05
            ? AntigravityMotion.drawerSettle(
                initialVelocity: initialVelocity,
                isClosing: true,
                reduceMotion: reduceMotion
            )
            : AntigravityMotion.drawerClose(reduceMotion: reduceMotion)
        withAnimation(animation) {
            drawerMotion.progress = 0.0
        } completion: {
            if drawerMotion.animationGeneration == gen
                && !store.isSidebarPresented
                && !drawerMotion.isDragging
                && drawerMotion.progress <= 0.001 {
                drawerMotion.isAnimatingClose = false
                var settleTransaction = Transaction()
                settleTransaction.disablesAnimations = true
                withTransaction(settleTransaction) {
                    drawerMotion.progress = 0.0
                    drawerMotion.isSettledClosed = true
                }
            }
        }
        // Generous safety fallback settle only after the spring has fully settled so it never clips motion.
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(520))
            guard drawerMotion.animationGeneration == gen,
                  !store.isSidebarPresented,
                  !drawerMotion.isDragging,
                  drawerMotion.isMounted,
                  !drawerMotion.isSettledClosed else { return }
            drawerMotion.isAnimatingClose = false
            var settleTransaction = Transaction()
            settleTransaction.disablesAnimations = true
            withTransaction(settleTransaction) {
                drawerMotion.progress = 0.0
                drawerMotion.isSettledClosed = true
            }
        }
    }

    private func handleSidebarDragBegan(_ startProgress: CGFloat) {
        drawerMotion.idlePrewarmTask?.cancel()
        drawerMotion.idlePrewarmTask = nil
        if drawerMotion.dragSignpost == nil {
            drawerMotion.dragSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.drawerDragSession)
        }
        dismissKeyboard()
        drawerMotion.animationGeneration &+= 1
        drawerMotion.isAnimatingClose = false
        drawerMotion.isDragging = true
        var beginTransaction = Transaction()
        beginTransaction.disablesAnimations = true
        withTransaction(beginTransaction) {
            if drawerMotion.isSettledClosed {
                drawerMotion.isSettledClosed = false
            }
            if !drawerMotion.isMounted {
                drawerMotion.progress = startProgress
                drawerMotion.isMounted = true
            }
        }
    }

    private func handleSidebarDragChanged(_ progress: CGFloat) {
        guard drawerMotion.isDragging else { return }
        var dragTransaction = Transaction()
        dragTransaction.disablesAnimations = true
        withTransaction(dragTransaction) {
            drawerMotion.progress = progress
        }
    }

    private func handleSidebarDragEnded(
        shouldOpen: Bool,
        horizontalVelocityPtPerSec: CGFloat,
        drawerWidthPt: CGFloat,
        releaseProgress: CGFloat
    ) {
        if let activeSignpost = drawerMotion.dragSignpost {
            AntigravityPerfSignpost.end(AntigravityPerfSignpost.drawerDragSession, activeSignpost)
            drawerMotion.dragSignpost = nil
        }
        let currentProgress = min(max(releaseProgress, 0.0), 1.0)
        let targetProgress: CGFloat = shouldOpen ? 1.0 : 0.0
        let springVelocity = AntigravityMotion.normalizedDrawerSpringVelocity(
            horizontalVelocityPtPerSec: horizontalVelocityPtPerSec,
            drawerWidthPt: drawerWidthPt,
            currentProgress: currentProgress,
            targetProgress: targetProgress
        )
        drawerMotion.isDragging = false
        drawerMotion.targetPresented = shouldOpen
        if shouldOpen {
            AntigravityHaptics.softImpact()
            if !store.isSidebarPresented {
                store.isSidebarPresented = true
            }
            animateDrawerOpen(fromCurrentProgress: true, initialVelocity: springVelocity)
        } else {
            if store.isSidebarPresented {
                store.isSidebarPresented = false
            }
            animateDrawerClosed(initialVelocity: springVelocity)
        }
    }

    @ViewBuilder
    private var tabRootContentView: some View {
        switch selectedTab {
        case .agents, .settings:
            AgentsHomeViewController(
                store: store,
                onSelectTab: { tab in selectedTab = tab },
                onOpenSidebar: {
                    openSidebarDrawer()
                },
                onOpenDisplayOptions: { activeModalSheet = .displayOptions },
                onOpenNewProject: { activeModalSheet = .createProject },
                onOpenContextMenuPreview: { activeModalSheet = .contextMenuPreview },
                onOpenConversation: { convId in
                    openOrCreateConversation(convId, defaultProjectSlug: store.selectedProjectId)
                },
                onOpenSettings: {
                    store.activeRoute = .pairingSettings
                }
            )
        case .automations:
            AutomationsViewController(
                store: store,
                onSelectTab: { tab in selectedTab = tab },
                onOpenDisplayOptions: { activeModalSheet = .displayOptions },
                onOpenSidebar: {
                    openSidebarDrawer()
                },
                onOpenAutomationDetail: { autoId in
                    store.openAutomationDetail(autoId)
                }
            )
        }
    }

    @ViewBuilder
    private func pushedDestinationView(for destination: ShellPushDestination) -> some View {
        switch destination {
        case .cascadeChat:
            CascadeChatViewController(
                store: store,
                onBack: {
                    popTopDestination()
                }
            )
        case .automationDetail(let automationId):
            AutomationDetailView(
                store: store,
                automationId: automationId,
                onBack: {
                    popTopDestination()
                }
            )
        case .rulesAndSkills:
            CustomizationsSettingsView(
                store: store,
                scope: store.customizationsPresentationScope,
                onBack: {
                    popTopDestination()
                }
            )
        case .settings:
            settingsDestinationView
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        }
    }

    @ViewBuilder
    private func withInteractivePopGesture<Content: View>(_ content: Content) -> some View {
        #if canImport(UIKit)
        content.antigravityInteractivePopGesture(
            handler: popGestureHandler,
            stackDepth: navigationPath.count,
            allowsInteractivePop: canPopNavigation,
            onPopFallback: {
                withAnimation(AntigravityMotion.navigationPop(reduceMotion: reduceMotion)) {
                    popTopDestination()
                }
            }
        )
        #else
        content
        #endif
    }

    private func popTopDestination() {
        dismissKeyboard()
        if !navigationPath.isEmpty {
            navigationPath.removeLast()
        } else {
            store.activeRoute = .tabRoot
        }
    }

    private func syncNavigationPath(from newRoute: AntigravityNavigationRoute) {
        switch newRoute {
        case .tabRoot:
            activeInspectorDestination = nil
            if !navigationPath.isEmpty {
                navigationPath.removeAll()
            }
        case .pairingSettings:
            activeInspectorDestination = nil
            if navigationPath.last == .settings {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .settings) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if navigationPath.contains(.cascadeChat) {
                navigationPath.append(.settings)
            } else {
                navigationPath = [.settings]
            }
        case .cascadeChat:
            activeInspectorDestination = nil
            if navigationPath.last == .cascadeChat {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .cascadeChat) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if case .automationDetail = navigationPath.last {
                navigationPath.append(.cascadeChat)
            } else {
                navigationPath = [.cascadeChat]
            }
        case .automationDetail(let aid):
            activeInspectorDestination = nil
            let target = ShellPushDestination.automationDetail(aid)
            if navigationPath.last == target {
                return
            }
            navigationPath = [target]
        case .rulesAndSkills:
            activeInspectorDestination = nil
            if navigationPath.last == .rulesAndSkills {
                return
            }
            if let existingIndex = navigationPath.lastIndex(of: .rulesAndSkills) {
                navigationPath.removeSubrange((existingIndex + 1)...)
            } else if navigationPath.contains(.cascadeChat) {
                navigationPath.append(.rulesAndSkills)
            } else {
                navigationPath = [.rulesAndSkills]
            }
        case .planReview:
            if isExpandedWorkbench {
                if navigationPath.last != .cascadeChat {
                    navigationPath = [.cascadeChat]
                }
                activeInspectorDestination = .planReview
                return
            }
            if navigationPath.last == .planReview {
                return
            }
            if let chatIdx = navigationPath.lastIndex(of: .cascadeChat) {
                var updated = Array(navigationPath.prefix(through: chatIdx))
                updated.append(.planReview)
                navigationPath = updated
            } else {
                navigationPath = [.cascadeChat, .planReview]
            }
        case .turnDiffReview:
            if isExpandedWorkbench {
                if navigationPath.last != .cascadeChat {
                    navigationPath = [.cascadeChat]
                }
                activeInspectorDestination = .turnDiffReview
                return
            }
            if navigationPath.last == .turnDiffReview {
                return
            }
            if let chatIdx = navigationPath.lastIndex(of: .cascadeChat) {
                var updated = Array(navigationPath.prefix(through: chatIdx))
                updated.append(.turnDiffReview)
                navigationPath = updated
            } else {
                navigationPath = [.cascadeChat, .turnDiffReview]
            }
        }
    }

    private func syncActiveRoute(from path: [ShellPushDestination]) {
        if !path.contains(.cascadeChat) {
            if store.activeCascadeId.isEmpty {
                store.discardPendingDraftConversation()
            }
            store.discardUnsentEmptyLocalDrafts()
        }
        switch path.last {
        case .none:
            if store.activeRoute != .tabRoot {
                store.activeRoute = .tabRoot
            }
        case .cascadeChat:
            if case .cascadeChat = store.activeRoute {
                // Keep exact activeCascadeId while already on the conversation route.
            } else {
                store.activeRoute = .cascadeChat(store.activeCascadeId)
            }
        case .automationDetail(let aid):
            if store.activeRoute != .automationDetail(aid) {
                store.activeRoute = .automationDetail(aid)
            }
        case .rulesAndSkills:
            if store.activeRoute != .rulesAndSkills {
                store.activeRoute = .rulesAndSkills
            }
        case .settings:
            if store.activeRoute != .pairingSettings {
                store.activeRoute = .pairingSettings
            }
        case .planReview:
            if store.activeRoute != .planReview {
                store.activeRoute = .planReview
            }
        case .turnDiffReview:
            if store.activeRoute != .turnDiffReview {
                store.activeRoute = .turnDiffReview
            }
        }
    }

    private var settingsDestinationView: some View {
        RemotePairingViewController(
            store: store,
            externalScannerTrigger: $settingsScannerTriggered,
            onConnected: {
                if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                    selectedTab = .agents
                } else {
                    navigationPath.removeAll()
                    selectedTab = .agents
                    store.activeRoute = .tabRoot
                }
            },
            onBack: {
                popTopDestination()
            }
        )
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private func openOrCreateConversation(_ rawId: String, defaultProjectSlug: String) {
        if rawId == "new-conversation" || rawId.hasPrefix("new-") {
            let slug: String = {
                if rawId.hasPrefix("new-") && rawId != "new-conversation" {
                    return String(rawId.dropFirst(4))
                }
                if !defaultProjectSlug.isEmpty {
                    return defaultProjectSlug
                }
                return (store.hasPairedBackend || store.isLiveBackendConnected)
                    ? AntigravityCloudDetector.noProjectDisplayName
                    : "ledger-svc"
            }()
            _ = store.createConversationInProject(slug)
            return
        }
        let mappedId: String = {
            switch rawId {
            case "conv-rate-limiter", "proj-conv-rate-limiter": return "cas-rate-limiter"
            case "conv-flaky-settlement", "proj-conv-flaky-batch": return "cas-flaky-settlement"
            case "conv-upgrade-go", "proj-conv-upgrade-go": return "cas-upgrade-go"
            case "conv-release-checklist": return "cas-release-checklist"
            default: return rawId
            }
        }()
        store.selectCascade(mappedId)
    }

    // MARK: - Isolated Deterministic ESDD Scenes (All 19 UE v2.1 Boards)

    @ViewBuilder
    private func isolatedESDDSceneView(for verifyCase: ESDDVerifySceneCase) -> some View {
        AntigravityDuoVerifySceneHost(
            verifyCase: verifyCase,
            store: store,
            sidebarBuilder: {
                sidebarPanelView(isDocked: true)
            },
            rawSceneBuilder: {
                rawIsolatedESDDSceneView(for: verifyCase)
            }
        )
    }

    @ViewBuilder
    private func rawIsolatedESDDSceneView(for verifyCase: ESDDVerifySceneCase) -> some View {
        switch verifyCase {
        case .agentsHome:
            AgentsHomeViewController(store: store)
        case .sidebarDrawer:
            AgentsSidebarDrawerView(store: store, showWelcomeBackdrop: true)
        case .displayOptions:
            DisplayOptionsSheetView(store: store)
        case .contextMenuPin:
            ConversationContextPreviewMenu(store: store)
        case .createProject:
            CreateProjectSheetView(store: store)
        case .automations:
            AutomationsViewController(store: store)
        case .automationDetail:
            AutomationDetailView(store: store)
        case .automationEdit:
            AutomationEditSheetView(store: store)
        case .chatAndComposer:
            CascadeChatViewController(store: store)
        case .permissionsPreset:
            PermissionsPresetPopoverView(store: store, showHomeBackdrop: true)
        case .addContext:
            AddContextSheetView(store: store, startExpanded: false, showHomeBackdrop: true)
        case .slashMenu:
            SlashCommandMenuOverlayView(store: store, showHomeBackdrop: true)
        case .modelAndMode:
            ModelAndModeSheetView(store: store)
        case .structuredQuestion:
            StructuredQuestionCardView(store: store)
        case .planReview:
            ImplementationPlanReviewViewController(store: store)
        case .turnDiffReview:
            TurnDiffReviewViewController(store: store)
        case .liveActivitySpec:
            AntigravityLiveActivitySpecShowcaseView(store: store)
        case .rulesAndSkills:
            CustomizationsSettingsView(store: store, projectName: "ledger-svc")
        case .settings:
            RemotePairingViewController(store: store)
        }
    }

    @ViewBuilder
    private func isolatedShowcaseSceneView(for showcaseCase: ShowcaseSceneCase) -> some View {
        switch showcaseCase {
        case .welcome:
            AntigravityWelcomeView(store: store)
        case .connectHost:
            AntigravityWelcomeView(store: store, initialShowConnectSheet: true)
        case .globalSearch:
            AgentsHomeViewController(store: store, initialShowGlobalSearch: true)
        case .conversationOverview:
            ConversationOverviewSheetView(store: store)
        case .modelUsage:
            ModelAndModeSheetView(store: store, initialShowUsagePage: true)
        case .liveActivityLive:
            CascadeChatViewController(store: store)
                .onAppear {
                    LiveActivityCoordinator.shared.startShowcaseDemoActivity()
                }
        }
    }
}

/// Hosts isolated `--ui-verify` scenes inside the real iPhone Duo adaptive container when running
/// on iPhone Duo (unfolded Regular workbench `NavigationSplitView` + trailing `.inspector`, or
/// outer/vertical-bar `NavigationStack` so `.toolbar` items render in the iOS 27 side bar), while
/// remaining a zero-overhead pass-through on standard compact iPhones.
private struct AntigravityDuoVerifySceneHost<Sidebar: View, RawScene: View>: View {
    let verifyCase: ESDDVerifySceneCase
    @Bindable var store: AntigravitySessionStore
    @ViewBuilder let sidebarBuilder: () -> Sidebar
    @ViewBuilder let rawSceneBuilder: () -> RawScene

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var splitVisibility: NavigationSplitViewVisibility = .all

    private var needsVerticalBarNavigationHost: Bool {
        switch verifyCase {
        case .chatAndComposer, .automationDetail, .rulesAndSkills, .settings:
            return true
        default:
            return false
        }
    }

    var body: some View {
        if duoLayout.isExpandedWorkbench {
            switch verifyCase {
            case .agentsHome:
                NavigationSplitView(columnVisibility: $splitVisibility) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        AgentsHomeViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                }
                .navigationSplitViewStyle(.balanced)
            case .chatAndComposer:
                NavigationSplitView(columnVisibility: $splitVisibility) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        CascadeChatViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                }
                .navigationSplitViewStyle(.balanced)
            case .turnDiffReview:
                NavigationSplitView(columnVisibility: .constant(.detailOnly)) {
                    sidebarBuilder()
                        .navigationSplitViewColumnWidth(min: 220, ideal: 248, max: 276)
                        .toolbar(.hidden, for: .navigationBar)
                } detail: {
                    NavigationStack {
                        CascadeChatViewController(store: store)
                            .antigravityDuoNavigationBarVisibility()
                    }
                    .inspector(isPresented: .constant(true)) {
                        TurnDiffReviewViewController(store: store)
                            .inspectorColumnWidth(min: 320, ideal: 380, max: 440)
                            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                    }
                }
                .navigationSplitViewStyle(.balanced)
            default:
                if duoLayout.usesVerticalSystemBar && needsVerticalBarNavigationHost {
                    NavigationStack {
                        rawSceneBuilder()
                            .antigravityDuoNavigationBarVisibility()
                    }
                } else {
                    rawSceneBuilder()
                }
            }
        } else if duoLayout.usesVerticalSystemBar && needsVerticalBarNavigationHost {
            NavigationStack {
                rawSceneBuilder()
                    .antigravityDuoNavigationBarVisibility()
            }
        } else {
            rawSceneBuilder()
        }
    }
}

/// Observable motion state isolated from `AntigravityRootContainerView.body` so per-frame
/// drag updates only invalidate minimal transform/opacity leaf views and never rebuild the
/// sidebar list or NavigationStack content.
@MainActor
@Observable
private final class SidebarDrawerMotionState {
    var progress: CGFloat = 0.0
    var isMounted: Bool = false
    var isDragging: Bool = false
    /// True once the kept-alive drawer has finished closing (or during idle prewarm) so the
    /// offscreen subtree is hidden from rendering, hit-testing, and accessibility without unmounting.
    var isSettledClosed: Bool = true
    @ObservationIgnored var targetPresented: Bool = false
    @ObservationIgnored var isAnimatingClose: Bool = false
    @ObservationIgnored var animationGeneration: UInt64 = 0
    @ObservationIgnored var dragSignpost: AntigravityPerfSignpost.IntervalState? = nil
    @ObservationIgnored var idlePrewarmTask: Task<Void, Never>? = nil
}

/// GPU-only horizontal translation modifier that preserves SwiftUI spring interpolation
/// via `Animatable` without mutating layout geometry or triggering descendant `GeometryReader`,
/// `onGeometryChange`, or `UINavigationController.__viewWillLayoutSubviews` passes at 120Hz.
nonisolated private struct VisualHorizontalSlideModifier: ViewModifier, Animatable {
    var offsetX: CGFloat

    var animatableData: CGFloat {
        get { offsetX }
        set { offsetX = newValue }
    }

    @MainActor
    func body(content: Content) -> some View {
        let currentOffsetX = offsetX
        content.visualEffect { effect, _ in
            effect.offset(x: currentOffsetX)
        }
    }
}

private struct SidebarDrawerParallaxModifier: ViewModifier {
    let motion: SidebarDrawerMotionState
    let parallaxPt: CGFloat
    let layoutDirection: LayoutDirection

    func body(content: Content) -> some View {
        let clamped = min(max(motion.progress, 0.0), 1.0)
        let xOffset: CGFloat = motion.isMounted
            ? (layoutDirection == .rightToLeft ? -1.0 : 1.0) * clamped * parallaxPt
            : 0.0
        content.modifier(VisualHorizontalSlideModifier(offsetX: xOffset))
    }
}

private struct SidebarDrawerOverlayMountHost<PanelContent: View>: View {
    let store: AntigravitySessionStore
    let motion: SidebarDrawerMotionState
    let drawerWidth: CGFloat
    let layoutDirection: LayoutDirection
    let colorScheme: ColorScheme
    let designProfile: AntigravityDesignProfile
    let onTapScrim: () -> Void
    @ViewBuilder let panelContent: (Bool) -> PanelContent

    var body: some View {
        if motion.isMounted {
            let isPanelVisible = store.isSidebarPresented || motion.isDragging
            ZStack(alignment: .leading) {
                SidebarDrawerScrimView(
                    store: store,
                    motion: motion,
                    drawerWidth: drawerWidth,
                    colorScheme: colorScheme,
                    designProfile: designProfile,
                    onTapScrim: onTapScrim
                )
                .zIndex(49)

                panelContent(isPanelVisible)
                    .frame(width: drawerWidth)
                    .frame(maxHeight: .infinity)
                    .background {
                        SidebarDrawerShadowBackdropView(
                            motion: motion,
                            layoutDirection: layoutDirection,
                            colorScheme: colorScheme,
                            designProfile: designProfile
                        )
                    }
                    .ignoresSafeArea(.keyboard, edges: .bottom)
                    .modifier(
                        SidebarDrawerPanelSlideModifier(
                            store: store,
                            motion: motion,
                            drawerWidth: drawerWidth,
                            layoutDirection: layoutDirection
                        )
                    )
                    .zIndex(50)
            }
        }
    }
}

private struct SidebarDrawerScrimView: View {
    let store: AntigravitySessionStore
    let motion: SidebarDrawerMotionState
    let drawerWidth: CGFloat
    let colorScheme: ColorScheme
    let designProfile: AntigravityDesignProfile
    let onTapScrim: () -> Void

    var body: some View {
        if !motion.isSettledClosed {
            let clampedProgress = min(max(motion.progress, 0.0), 1.0)
            let isInteractive = (store.isSidebarPresented || motion.isDragging)
                && clampedProgress > 0.01
            ZStack(alignment: .trailing) {
                Color.black.opacity(designProfile.drawerScrimOpacity(for: colorScheme))
                    .ignoresSafeArea()
                    .opacity(clampedProgress)
                    .allowsHitTesting(false)

                // Expose the tappable dismiss Button strictly across the visible trailing strip
                // outside `drawerWidth` so both user taps and VoiceOver/XCUITest scrim taps never
                // land underneath the drawer panel or get ignored by Color.onTapGesture.
                Button(action: onTapScrim) {
                    Color.clear
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .allowsHitTesting(isInteractive)
                .accessibilityLabel("Close sidebar")
                .accessibilityIdentifier("sidebar-drawer-scrim")
                .padding(.leading, drawerWidth)
                .ignoresSafeArea()
            }
        }
    }
}

private struct SidebarDrawerShadowBackdropView: View {
    let motion: SidebarDrawerMotionState
    let layoutDirection: LayoutDirection
    let colorScheme: ColorScheme
    let designProfile: AntigravityDesignProfile

    var body: some View {
        let clampedProgress = min(max(motion.progress, 0.0), 1.0)
        let shadowOpacity = designProfile.drawerShadowOpacity(for: colorScheme)
        let isRTL = (layoutDirection == .rightToLeft)
        // Use a GPU-composited trailing gradient strip instead of a full-height 24pt `.shadow(...)`
        // so CoreAnimation never performs an offscreen Gaussian blur pass on Frame 0 of cold mount.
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
            .opacity(motion.isSettledClosed ? 0.0 : clampedProgress)
            .allowsHitTesting(false)
    }
}

private struct SidebarDrawerPanelSlideModifier: ViewModifier {
    let store: AntigravitySessionStore
    let motion: SidebarDrawerMotionState
    let drawerWidth: CGFloat
    let layoutDirection: LayoutDirection

    func body(content: Content) -> some View {
        let clampedProgress = min(max(motion.progress, 0.0), 1.0)
        let slideOriginX: CGFloat = (layoutDirection == .rightToLeft ? drawerWidth : -drawerWidth)
        let dragOffsetX: CGFloat = slideOriginX * (1.0 - clampedProgress)
        let isInteractive = !motion.isSettledClosed
            && (store.isSidebarPresented || motion.isDragging)
            && clampedProgress > 0.01
        content
            .modifier(VisualHorizontalSlideModifier(offsetX: dragOffsetX))
            .opacity(motion.isSettledClosed ? 0.0 : 1.0)
            .allowsHitTesting(isInteractive)
            .accessibilityElement(children: motion.isSettledClosed ? .ignore : .contain)
            .accessibilityIdentifier(motion.isSettledClosed ? "" : "sidebar-drawer-panel")
            .accessibilityHidden(motion.isSettledClosed)
    }
}

/// Zero-size leaf observer that isolates `store.isSidebarPresented` tracking from
/// `AntigravityRootContainerView.pairedShellView` so toggling the drawer never re-evaluates
/// `AgentsHomeViewController`, `ChatComposerView`, or `TextViewAdaptor`.
private struct SidebarDrawerPresentationObserverView: View {
    let store: AntigravitySessionStore
    let onPresentedChanged: (Bool) -> Void

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: store.isSidebarPresented) { _, isPresented in
                onPresentedChanged(isPresented)
            }
    }
}

/// Isolated top notice overlay so `store.isSidebarPresented` and `store.compatibilityNoticeText`
/// changes only invalidate the banner overlay instead of the root shell container.
private struct ShellCompatibilityNoticeOverlay: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    let reduceMotion: Bool

    var body: some View {
        let trimmedNotice = store.compatibilityNoticeText?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let visibleNotice = (!store.isVerificationMode && !store.isSidebarPresented && trimmedNotice?.isEmpty == false)
            ? trimmedNotice
            : nil

        ZStack(alignment: .top) {
            if let notice = visibleNotice {
                AntigravityTopNoticeBanner(
                    message: notice,
                    revision: store.compatibilityNoticeRevision,
                    dismissAccessibilityLabel: lang.t("Dismiss notice", "关闭提示"),
                    onDismiss: {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissCompatibilityNotice()
                        }
                    },
                    onAutoDismiss: { finishedRevision in
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissCompatibilityNotice(matchingRevision: finishedRevision)
                        }
                    }
                )
                .padding(.horizontal, 14)
                .padding(.top, AntigravityTopNoticeBanner.defaultTopBarClearancePt)
                .transition(
                    reduceMotion
                        ? .opacity
                        : .move(edge: .top).combined(with: .opacity)
                )
            }
        }
        .animation(
            AntigravityMotion.disclosure(reduceMotion: reduceMotion),
            value: visibleNotice != nil
        )
    }
}

#if canImport(UIKit)
@MainActor
private var lastActiveKeyboardDismissUptime: TimeInterval = 0

/// Resigns the active first responder and ends editing across windows; shared by shell gestures,
/// `InteractivePopGestureSupport`, and `CascadeChatViewController` with short-circuit deduplication
/// so back-navigation pop transitions never trigger redundant full-window `endEditing(true)` walks.
@MainActor
func dismissActiveKeyboard(in window: UIWindow? = nil) {
    let resignedResponder = UIApplication.shared.sendAction(
        #selector(UIResponder.resignFirstResponder),
        to: nil,
        from: nil,
        for: nil
    )
    let now = ProcessInfo.processInfo.systemUptime
    if resignedResponder {
        lastActiveKeyboardDismissUptime = now
        return
    }
    if (now - lastActiveKeyboardDismissUptime) < 0.15 {
        return
    }
    lastActiveKeyboardDismissUptime = now
    if let window {
        _ = window.endEditing(true)
    } else {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for sceneWindow in windowScene.windows {
                _ = sceneWindow.endEditing(true)
            }
        }
    }
}

/// Native UIKit `UIPanGestureRecognizer` coordinator enabling 1:1 interactive left-to-right
/// swipe-to-open and right-to-left swipe-to-close for the Left Sidebar Drawer (`UE01B`) across
/// all top-level sidebar screens without interfering with vertical scrolling, horizontal code
/// blocks, modal sheets, or pushed `<` back-navigation edge-swipe pops.
@MainActor
private final class SidebarDrawerGestureHandler: NSObject, UIGestureRecognizerDelegate {
    private static let leadingEdgeBandPt: CGFloat = 56.0

    private struct WeakPanRecognizer {
        weak var recognizer: UIPanGestureRecognizer?
    }

    private(set) weak var attachedView: UIView?
    private var dragStartProgress: CGFloat = 0.0
    private var dragStartTranslationX: CGFloat = 0.0
    private var trackedScrollPans: [WeakPanRecognizer] = []

    private lazy var panRecognizer: UIPanGestureRecognizer = {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
        pan.maximumNumberOfTouches = 1
        pan.cancelsTouchesInView = true
        pan.delegate = self
        return pan
    }()

    var isDrawerOpen: Bool = false
    var canOpenBySwipe: Bool = true
    var currentProgress: (@MainActor () -> CGFloat)?
    var onDragBegan: (@MainActor (CGFloat) -> Void)?
    var onDragChanged: (@MainActor (CGFloat) -> Void)?
    var onDragEnded: (@MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void)?

    override init() {
        super.init()
    }

    func attach(to containerView: UIView) {
        if attachedView !== containerView {
            if let previousView = panRecognizer.view {
                previousView.removeGestureRecognizer(panRecognizer)
            }
            attachedView = containerView
        }
        if panRecognizer.view !== containerView {
            containerView.addGestureRecognizer(panRecognizer)
        }
    }

    func detach(from containerView: UIView?) {
        guard let containerView, attachedView === containerView else { return }
        if panRecognizer.view === containerView {
            containerView.removeGestureRecognizer(panRecognizer)
        }
        attachedView = nil
        trackedScrollPans.removeAll()
    }

    @objc
    private func handlePan(_ pan: UIPanGestureRecognizer) {
        guard let containerView = attachedView else { return }
        let bounds = containerView.bounds
        guard bounds.width > 0 else { return }

        let drawerWidth = min(334.0, bounds.width * 0.83)
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        let translation = pan.translation(in: containerView)
        let velocity = pan.velocity(in: containerView)
        let dx = isRTL ? -translation.x : translation.x
        let vx = isRTL ? -velocity.x : velocity.x

        switch pan.state {
        case .began:
            cancelTrackedScrollPans()
            let baseline = currentProgress?() ?? (isDrawerOpen ? 1.0 : 0.0)
            dragStartProgress = min(max(baseline, 0.0), 1.0)
            dragStartTranslationX = dx
            onDragBegan?(dragStartProgress)

        case .changed:
            let progress = CGFloat(
                SidebarDrawerGestureMath.dragProgress(
                    startProgress: Double(dragStartProgress),
                    translationX: Double(dx),
                    startTranslationX: Double(dragStartTranslationX),
                    drawerWidth: Double(drawerWidth)
                )
            )
            onDragChanged?(progress)

        case .ended:
            let progress = CGFloat(
                SidebarDrawerGestureMath.dragProgress(
                    startProgress: Double(dragStartProgress),
                    translationX: Double(dx),
                    startTranslationX: Double(dragStartTranslationX),
                    drawerWidth: Double(drawerWidth)
                )
            )
            let shouldOpen = SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: Double(dragStartProgress),
                currentProgress: Double(progress),
                totalTranslationX: Double(dx),
                velocityX: Double(vx)
            )
            trackedScrollPans.removeAll()
            onDragEnded?(shouldOpen, vx, drawerWidth, progress)

        case .cancelled, .failed:
            let fallbackProgress = currentProgress?() ?? dragStartProgress
            trackedScrollPans.removeAll()
            onDragEnded?(dragStartProgress >= 0.5, 0.0, drawerWidth, fallbackProgress)

        default:
            break
        }
    }

    func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView else { return false }
        guard !hasActiveModalPresentation(in: containerView) else { return false }

        let bounds = containerView.bounds
        guard bounds.width > 0 else { return false }

        let location = panRecognizer.location(in: containerView)
        let translation = panRecognizer.translation(in: containerView)
        let velocity = panRecognizer.velocity(in: containerView)
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft

        let dx = isRTL ? -translation.x : translation.x
        let vx = isRTL ? -velocity.x : velocity.x
        let dy = abs(translation.y)
        let vy = abs(velocity.y)

        // Require predominantly horizontal motion so vertical scrolling never triggers the drawer.
        if vy > max(abs(vx) * 0.85, 35.0) { return false }
        if dy > max(abs(dx) * 0.85, 12.0) { return false }

        let startPoint = CGPoint(x: location.x - translation.x, y: location.y - translation.y)
        let leadingStartX = isRTL ? (bounds.width - startPoint.x) : startPoint.x

        if isDrawerOpen {
            // Drawer is open: allow dragging toward the leading edge to close.
            guard dx < -2.0 || vx < -25.0 else { return false }
            if isEditingTextInput(in: containerView, at: startPoint) {
                return false
            }
            return true
        } else {
            // Drawer is closed: allow dragging from leading toward trailing edge to open.
            guard canOpenBySwipe else { return false }
            guard dx > 2.0 || vx > 25.0 else { return false }

            if leadingStartX <= Self.leadingEdgeBandPt {
                return true
            }

            if touchesInteractiveHorizontalControlOrText(in: containerView, at: startPoint) {
                return false
            }
            if touchesScrollableHorizontalScrollView(in: containerView, at: startPoint, isRTL: isRTL) {
                return false
            }
            return true
        }
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView,
              let otherPan = otherGestureRecognizer as? UIPanGestureRecognizer,
              let scrollView = otherPan.view as? UIScrollView else {
            return false
        }

        let bounds = containerView.bounds
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        if !isDrawerOpen && canOpenBySwipe && panRecognizer.numberOfTouches > 0 && bounds.width > 0 {
            let loc = panRecognizer.location(in: containerView)
            let leadingX = isRTL ? (bounds.width - loc.x) : loc.x
            if leadingX <= Self.leadingEdgeBandPt {
                return false
            }
        }

        let canScrollHorizontally = scrollView.contentSize.width > scrollView.bounds.width + 1.0
        if canScrollHorizontally {
            let atLeadingEdge = isRTL
                ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
            if !atLeadingEdge {
                return false
            }
        }

        trackedScrollPans.removeAll { $0.recognizer == nil || $0.recognizer === otherPan }
        trackedScrollPans.append(WeakPanRecognizer(recognizer: otherPan))
        return true
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldBeRequiredToFailBy otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard gestureRecognizer === panRecognizer,
              let containerView = attachedView,
              !hasActiveModalPresentation(in: containerView),
              otherGestureRecognizer is UIPanGestureRecognizer else {
            return false
        }
        guard !isDrawerOpen && canOpenBySwipe && panRecognizer.numberOfTouches > 0 else { return false }

        let bounds = containerView.bounds
        guard bounds.width > 0 else { return false }
        let isRTL = containerView.effectiveUserInterfaceLayoutDirection == .rightToLeft
        let loc = panRecognizer.location(in: containerView)
        let leadingX = isRTL ? (bounds.width - loc.x) : loc.x
        return leadingX <= Self.leadingEdgeBandPt
    }

    private func cancelTrackedScrollPans() {
        for entry in trackedScrollPans {
            guard let scrollPan = entry.recognizer else { continue }
            if scrollPan.state == .began || scrollPan.state == .changed || scrollPan.state == .possible {
                scrollPan.isEnabled = false
                scrollPan.isEnabled = true
            }
        }
        trackedScrollPans.removeAll()
    }

    private func hasActiveModalPresentation(in view: UIView) -> Bool {
        guard let rootVC = view.window?.rootViewController else { return false }
        return hasPresentedViewController(in: rootVC)
    }

    private func hasPresentedViewController(in vc: UIViewController) -> Bool {
        if vc.presentedViewController != nil {
            return true
        }
        for child in vc.children {
            if hasPresentedViewController(in: child) {
                return true
            }
        }
        return false
    }

    private func isEditingTextInput(in containerView: UIView, at point: CGPoint) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if (view is UITextField || view is UITextView) && view.isFirstResponder {
                return true
            }
            current = view.superview
        }
        return false
    }

    private func touchesInteractiveHorizontalControlOrText(in containerView: UIView, at point: CGPoint) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if view is UISlider || view is UISwitch || view is UITextField || view is UITextView {
                return true
            }
            if let button = view as? UIButton, button.showsMenuAsPrimaryAction {
                return true
            }
            if view.interactions.contains(where: { $0 is UIContextMenuInteraction }) {
                return true
            }
            current = view.superview
        }
        return false
    }

    private func touchesScrollableHorizontalScrollView(
        in containerView: UIView,
        at point: CGPoint,
        isRTL: Bool
    ) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if let scrollView = view as? UIScrollView,
               scrollView.isScrollEnabled,
               scrollView.contentSize.width > scrollView.bounds.width + 1.0 {
                let atLeadingEdge = isRTL
                    ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                    : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
                if !atLeadingEdge {
                    return true
                }
            }
            current = view.superview
        }
        return false
    }
}

/// Leaf wrapper isolating `store.isSidebarPresented` reads from `pairedShellView`
/// when synchronizing `SidebarDrawerGestureInstaller`.
private struct SidebarDrawerGestureHostView: View {
    let store: AntigravitySessionStore
    let handler: SidebarDrawerGestureHandler
    let isExpandedWorkbench: Bool
    let canOpenBySwipe: Bool
    let currentProgress: @MainActor () -> CGFloat
    let onDragBegan: @MainActor (CGFloat) -> Void
    let onDragChanged: @MainActor (CGFloat) -> Void
    let onDragEnded: @MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void

    var body: some View {
        SidebarDrawerGestureInstaller(
            handler: handler,
            isDrawerOpen: !isExpandedWorkbench && store.isSidebarPresented,
            canOpenBySwipe: !isExpandedWorkbench && canOpenBySwipe,
            currentProgress: currentProgress,
            onDragBegan: onDragBegan,
            onDragChanged: onDragChanged,
            onDragEnded: onDragEnded
        )
        .frame(width: 0, height: 0)
    }
}

private struct SidebarDrawerGestureInstaller: UIViewControllerRepresentable {
    let handler: SidebarDrawerGestureHandler
    let isDrawerOpen: Bool
    let canOpenBySwipe: Bool
    let currentProgress: @MainActor () -> CGFloat
    let onDragBegan: @MainActor (CGFloat) -> Void
    let onDragChanged: @MainActor (CGFloat) -> Void
    let onDragEnded: @MainActor (Bool, CGFloat, CGFloat, CGFloat) -> Void

    func makeUIViewController(context: Context) -> SidebarDrawerGestureAnchorViewController {
        syncHandler()
        return SidebarDrawerGestureAnchorViewController(handler: handler)
    }

    func updateUIViewController(_ uiViewController: SidebarDrawerGestureAnchorViewController, context: Context) {
        syncHandler()
        uiViewController.handler = handler
        uiViewController.configureContainerView()
    }

    static func dismantleUIViewController(_ uiViewController: SidebarDrawerGestureAnchorViewController, coordinator: ()) {
        uiViewController.detachHandler()
    }

    private func syncHandler() {
        handler.isDrawerOpen = isDrawerOpen
        handler.canOpenBySwipe = canOpenBySwipe
        handler.currentProgress = currentProgress
        handler.onDragBegan = onDragBegan
        handler.onDragChanged = onDragChanged
        handler.onDragEnded = onDragEnded
    }
}

@MainActor
private final class SidebarDrawerGestureAnchorViewController: UIViewController {
    var handler: SidebarDrawerGestureHandler
    private weak var lastAttachedView: UIView?

    init(handler: SidebarDrawerGestureHandler) {
        self.handler = handler
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func loadView() {
        let anchorView = UIView(frame: .zero)
        anchorView.backgroundColor = .clear
        anchorView.isUserInteractionEnabled = false
        anchorView.isAccessibilityElement = false
        anchorView.accessibilityElementsHidden = true
        self.view = anchorView
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        configureContainerView()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        configureContainerView()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        configureContainerView()
        Task { @MainActor [weak self] in
            self?.configureContainerView()
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        configureContainerView()
    }

    func configureContainerView() {
        guard let containerView = resolveContainerView() else { return }
        if lastAttachedView === containerView && handler.attachedView === containerView {
            return
        }
        lastAttachedView = containerView
        handler.attach(to: containerView)
    }

    func detachHandler() {
        handler.detach(from: lastAttachedView)
        lastAttachedView = nil
    }

    private func resolveContainerView() -> UIView? {
        if let parentView = self.parent?.view {
            return parentView
        }
        if let rootView = self.view.window?.rootViewController?.view {
            return rootView
        }
        var current = self.view.superview
        var topMost: UIView?
        while let view = current {
            if view is UIWindow { break }
            topMost = view
            current = view.superview
        }
        return topMost
    }
}
#endif

