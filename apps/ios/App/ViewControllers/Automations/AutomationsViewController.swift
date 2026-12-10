import SwiftUI
import AntigravityData

/// State `UE06_AUTOMATIONS`: Automations Hub (`SCHEDULED · 2`, `ALWAYS ON · 1`, `PAUSED · 1`).
/// Matches `/home/antigravity/iOS_·_Automations.png` 1:1.
public struct AutomationsViewController: View {
    @Bindable public var store: AntigravitySessionStore
    public var onSelectTab: ((ShellTab) -> Void)?
    public var onOpenDisplayOptions: (() -> Void)?
    public var onOpenSidebar: (() -> Void)?
    public var onOpenAutomationDetail: ((String) -> Void)?

    public struct ScheduledAutomationCardModel: Identifiable {
        public let id: String
        public var title: String
        public var subtitle: String
        public var nextRunText: String
        public var lastRunText: String
        public var needsReview: Bool
        public let cardAccessibilityId: String
        public let playAccessibilityId: String
    }

    private enum AutomationSectionFilter: String, CaseIterable, Identifiable {
        case all = "All"
        case scheduled = "Scheduled"
        case alwaysOn = "Always On"
        case paused = "Paused"

        var id: String { rawValue }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .all: return lang.t("All", "全部")
            case .scheduled: return lang.t("Scheduled", "定时")
            case .alwaysOn: return lang.t("Always On", "常驻")
            case .paused: return lang.t("Paused", "已暂停")
            }
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase

    @State private var quickPromptText: String = ""
    @State private var isPausedResumed: Bool = false
    @State private var isShowingEditorSheet: Bool = false
    @State private var isShowingGoogleSignIn: Bool = false
    @State private var editingAutomation: AutomationItem? = nil
    @State private var sectionFilter: AutomationSectionFilter = .all
    @State private var deletingAutomation: AutomationItem? = nil

    @State private var scheduledAutomations: [ScheduledAutomationCardModel] = [
        ScheduledAutomationCardModel(
            id: "auto-nightly-audit",
            title: "Nightly dependency audit",
            subtitle: "ledger-svc · Daily at 02:00 · Flash",
            nextRunText: "Tonight, 02:00",
            lastRunText: "Succeeded · 22h ago",
            needsReview: false,
            cardAccessibilityId: "automation-card-nightly",
            playAccessibilityId: "btn-run-nightly"
        ),
        ScheduledAutomationCardModel(
            id: "auto-weekly-flaky",
            title: "Weekly flaky-test report",
            subtitle: "ledger-svc · Mondays at 09:00 · Pro",
            nextRunText: "Mon, 09:00",
            lastRunText: "Needs review · 2d",
            needsReview: true,
            cardAccessibilityId: "automation-card-flaky",
            playAccessibilityId: "btn-run-flaky"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        onSelectTab: ((ShellTab) -> Void)? = nil,
        onOpenDisplayOptions: (() -> Void)? = nil,
        onOpenSidebar: (() -> Void)? = nil,
        onOpenAutomationDetail: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.onSelectTab = onSelectTab
        self.onOpenDisplayOptions = onOpenDisplayOptions
        self.onOpenSidebar = onOpenSidebar
        self.onOpenAutomationDetail = onOpenAutomationDetail
    }

    private var isLiveMode: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    private var isAuthExpired: Bool {
        !store.isConnectingToBackend
            && store.connectionLifecyclePhase != .connecting
            && (store.isAutomationsAuthExpired
                || store.isCloudReauthRequired
                || store.connectionStatusText == "Google Sign-In Expired")
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 10) {
                topFilterToolbar
                Text(lang.t("Automations", "自动化"))
                    .font(.system(size: 32, weight: .bold))
                    .tracking(-0.5)
                    .foregroundStyle(AntigravityTheme.textPrimary)

                if isLiveMode {
                    liveAutomationsBody
                } else {
                    quickCreateCapsuleBar
                    scheduledSection
                    alwaysOnSection
                    pausedSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 6)
            .padding(.bottom, 28)
            .antigravityPullToRefreshStyle()
        }
        .scrollBounceBehavior(.always, axes: .vertical)
        .antigravityRefreshable {
            await store.reconnectNow(userInitiated: true, includeAutomations: true)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .task {
            guard isLiveMode else { return }
            store.selectedTab = .automations
            await store.refreshAutomations()
        }
        .onChange(of: store.activeRoute) { oldRoute, newRoute in
            guard isLiveMode, store.selectedTab == .automations else { return }
            if oldRoute != .tabRoot && newRoute == .tabRoot {
                Task {
                    await store.refreshAutomations(silent: !store.automations.isEmpty)
                }
            }
        }
        .onChange(of: scenePhase) { _, newPhase in
            guard isLiveMode, newPhase == .active else { return }
            store.handleForegroundReturnForCloudTriggerOAuth()
        }
        .task(id: store.cloudTriggerAuthNotice) {
            guard let notice = store.cloudTriggerAuthNotice,
                  !notice.isEmpty,
                  !store.cloudTriggerAuthNoticeIsError else { return }
            try? await Task.sleep(nanoseconds: 6_000_000_000)
            if !Task.isCancelled && store.cloudTriggerAuthNotice == notice {
                store.clearCloudTriggerAuthNotice()
            }
        }
        .sheet(isPresented: $isShowingEditorSheet) {
            AutomationEditorSheetView(
                store: store,
                editingItem: editingAutomation,
                initialPromptSeed: "",
                onRequestSignIn: {
                    isShowingEditorSheet = false
                    isShowingGoogleSignIn = true
                },
                onDismiss: {
                    isShowingEditorSheet = false
                    editingAutomation = nil
                }
            )
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
        }
        .sheet(isPresented: $isShowingGoogleSignIn) {
            let targetURL = store.lastScannedRelayURL.isEmpty
                ? store.activeHost.endpointURL.absoluteString
                : store.lastScannedRelayURL
            CloudRelaySignInSheet(
                targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
                clearExistingSession: true,
                onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                    let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                        scannedInput: targetURL,
                        webViewFinalURL: finalURL
                    )
                    store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                    isShowingGoogleSignIn = false
                    Task {
                        let ok = await store.connectCloudRelay(
                            relayURLString: effectiveURL,
                            sessionCookie: cookieHeader,
                            authUser: detectedAuthUser,
                            relayApiKey: detectedRelayApiKey,
                            ignoreCachedRelayApiKey: true
                        )
                        if ok {
                            await store.refreshAutomations()
                        }
                    }
                },
                onDismiss: {
                    isShowingGoogleSignIn = false
                }
            )
        }
        .alert(
            lang.t("Delete Task", "删除任务"),
            isPresented: Binding(
                get: { deletingAutomation != nil },
                set: { if !$0 { deletingAutomation = nil } }
            ),
            presenting: deletingAutomation
        ) { target in
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteAutomation(target.id)
                deletingAutomation = nil
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                deletingAutomation = nil
            }
        } message: { target in
            Text(
                lang.t(
                    "Are you sure you want to delete \"\(target.title)\"? Existing conversation history will remain intact.",
                    "确定要删除“\(target.title)”吗？已有对话记录将保留。"
                )
            )
        }
    }

    // MARK: - 1. Top Sidebar & Filter Toolbar

    private func triggerOpenAutomationDetail(_ id: String) {
        if let onOpenAutomationDetail {
            onOpenAutomationDetail(id)
        } else {
            store.openAutomationDetail(id)
        }
    }

    private var topFilterToolbar: some View {
        HStack(spacing: 10) {
            Button {
                if let onOpenSidebar {
                    onOpenSidebar()
                } else {
                    store.isSidebarPresented = true
                }
            } label: {
                Image(systemName: "sidebar.left")
                    .font(.system(size: 18, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Open sidebar", "打开侧边栏"))
            .accessibilityIdentifier("btn-sidebar")

            if isLiveMode && sectionFilter != .all {
                Button {
                    sectionFilter = .all
                } label: {
                    HStack(spacing: 6) {
                        Text(sectionFilter.localizedTitle(for: lang))
                            .font(.system(size: 13, weight: .semibold))
                        Image(systemName: "xmark")
                            .font(.system(size: 10.5, weight: .bold))
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 34)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.28), lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
            }

            Spacer()

            if isLiveMode {
                Menu {
                    ForEach(AutomationSectionFilter.allCases) { option in
                        Button {
                            sectionFilter = option
                        } label: {
                            if sectionFilter == option {
                                Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                            } else {
                                Text(option.localizedTitle(for: lang))
                            }
                        }
                    }
                    Divider()
                    Button {
                        store.openAutomationPromptDraft(prompt: "")
                    } label: {
                        Label(lang.t("Create with Prompt", "用提示词创建"), systemImage: "sparkles")
                    }
                } label: {
                    ZStack(alignment: .topTrailing) {
                        Image(systemName: "line.3.horizontal.decrease")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(sectionFilter == .all ? AntigravityTheme.textPrimary : AntigravityTheme.accentPeriwinkle)
                            .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                            .background(Circle().fill(AntigravityTheme.surfacePill))
                            .overlay(Circle().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        if sectionFilter != .all {
                            Circle()
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 8, height: 8)
                                .offset(x: -2, y: 2)
                        }
                    }
                }
                .accessibilityIdentifier("btn-automations-filter")
            } else {
                Button {
                    onOpenDisplayOptions?()
                } label: {
                    Image(systemName: "line.3.horizontal.decrease")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                        .background(Circle().fill(AntigravityTheme.surfacePill))
                        .overlay(Circle().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-automations-filter")
            }
        }
    }

    // MARK: - 2. Natural-Language Quick Create Bar

    private var quickCreateCapsuleBar: some View {
        HStack(spacing: 8) {
            HStack(spacing: 9) {
                Image(systemName: "bolt")
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)

                TextField(lang.t("Every weekday at 9, summarize", "每个工作日 9 点汇总变更"), text: $quickPromptText)
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .lineLimit(1)
                    .submitLabel(.done)
                    .onSubmit {
                        createInlineAutomation()
                    }
            }
            .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .leading)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("automation-prompt-input")

            Button {
                createInlineAutomation()
            } label: {
                Text(lang.t("Create", "创建"))
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .padding(.horizontal, 16)
                    .frame(minWidth: 74, minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceBadge)
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-create-automation-inline")
        }
        .padding(.leading, 15)
        .padding(.trailing, 5)
        .frame(minHeight: 52)
        .background(
            Capsule()
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    // MARK: - 3. SCHEDULED · 2 Section

    private var scheduledSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("SCHEDULED · \(scheduledAutomations.count)", "定时运行 · \(scheduledAutomations.count)"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)
                .padding(.leading, 2)
                .padding(.top, 2)

            ForEach(scheduledAutomations.indices, id: \.self) { index in
                let item = scheduledAutomations[index]
                VStack(alignment: .leading, spacing: 9) {
                    HStack(alignment: .center, spacing: 10) {
                        Button {
                            triggerOpenAutomationDetail(item.id)
                        } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.title)
                                    .font(.system(size: 16, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                Text(item.subtitle)
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        automationRowActionControls(
                            title: item.title,
                            showRunButton: true,
                            isEnabled: true,
                            isRunningNow: false,
                            showRestartAction: false,
                            deferToggleCommit: false,
                            runAccessibilityId: item.playAccessibilityId,
                            overflowAccessibilityId: "btn-overflow-\(item.id)",
                            toggleAccessibilityId: "toggle-automation-\(item.id)",
                            onRunNow: {
                                if let idx = scheduledAutomations.firstIndex(where: { $0.id == item.id }) {
                                    scheduledAutomations[idx].lastRunText = lang.t("Running · just now", "运行中 · 刚刚")
                                    scheduledAutomations[idx].needsReview = false
                                }
                            },
                            onToggleEnabled: { enabled in
                                if !enabled {
                                    scheduledAutomations.removeAll { $0.id == item.id }
                                }
                            },
                            onDelete: {
                                scheduledAutomations.removeAll { $0.id == item.id }
                            }
                        )
                    }

                    HStack(spacing: 9) {
                        // NEXT RUN Stat Box
                        VStack(alignment: .leading, spacing: 3) {
                            Text(lang.t("NEXT RUN", "下次运行"))
                                .font(.system(size: 10.5, weight: .semibold))
                                .tracking(0.5)
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Text(item.nextRunText)
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                        }
                        .padding(.horizontal, 11)
                        .padding(.vertical, 9)
                        .frame(maxWidth: .infinity, minHeight: 50, alignment: .topLeading)
                        .background(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(AntigravityTheme.surfaceSubtleBox)
                        )

                        // LAST RUN Stat Box
                        VStack(alignment: .leading, spacing: 3) {
                            Text(lang.t("LAST RUN", "上次运行"))
                                .font(.system(size: 10.5, weight: .semibold))
                                .tracking(0.5)
                                .foregroundStyle(
                                    item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.textMuted
                                )

                            HStack(alignment: .firstTextBaseline, spacing: 5) {
                                if !item.needsReview {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 10.5, weight: .bold))
                                        .foregroundStyle(AntigravityTheme.statusDone)
                                }
                                Text(item.lastRunText)
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(
                                        item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.textPrimary
                                    )
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                            }
                        }
                        .padding(.horizontal, 11)
                        .padding(.vertical, 9)
                        .frame(maxWidth: .infinity, minHeight: 50, alignment: .topLeading)
                        .background(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(
                                    item.needsReview
                                        ? AntigravityTheme.surfaceAmberTint
                                        : AntigravityTheme.surfaceSubtleBox
                                )
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(
                                    item.needsReview ? AntigravityTheme.statusWaiting.opacity(0.24) : Color.clear,
                                    lineWidth: 1
                                )
                        )
                    }
                }
                .padding(13)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier(item.cardAccessibilityId)
            }
        }
    }

    // MARK: - 4. ALWAYS ON · 1 Section

    private var alwaysOnSection: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(lang.t("ALWAYS ON · 1", "常驻运行 · 1"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)
                .padding(.leading, 2)
                .padding(.top, 2)

            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.statusDone.opacity(0.22))
                        .frame(width: 20, height: 20)
                    Circle()
                        .fill(AntigravityTheme.statusDone)
                        .frame(width: 9.5, height: 9.5)
                }

                VStack(alignment: .leading, spacing: 2.5) {
                    Text("Triage new pull requests")
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text("web-console · On PR opened · Flash Lite")
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    Text("Last run 14m ago")
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textBody)
                }

                Spacer()

                Image(systemName: "chevron.right")
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .accessibilityIdentifier("automation-card-always-on")
        }
    }

    // MARK: - 5. PAUSED · 1 Section

    private var pausedSection: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(lang.t("PAUSED · \(isPausedResumed ? 0 : 1)", "已暂停 · \(isPausedResumed ? 0 : 1)"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)
                .padding(.leading, 2)
                .padding(.top, 2)

            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Bundle size watch")
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(
                            isPausedResumed
                                ? AntigravityTheme.textPrimary
                                : AntigravityTheme.textSecondary
                        )
                    Text("web-console · Daily at 08:00 · Flash")
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)
                }

                Spacer()

                automationRowActionControls(
                    title: "Bundle size watch",
                    showRunButton: true,
                    isEnabled: isPausedResumed,
                    isRunningNow: false,
                    showRestartAction: false,
                    deferToggleCommit: false,
                    runAccessibilityId: "btn-run-auto-bundle-size",
                    overflowAccessibilityId: "btn-overflow-auto-bundle-size",
                    toggleAccessibilityId: "btn-resume-paused",
                    onRunNow: {},
                    onToggleEnabled: { enabled in
                        isPausedResumed = enabled
                    },
                    onDelete: {}
                )
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
    }

    // MARK: - Live Backend Automations View

    @ViewBuilder
    private var liveAutomationsBody: some View {
        if let err = store.automationsErrorText, !err.isEmpty {
            automationErrorBanner(err)
        }

        if let notice = store.cloudTriggerAuthNotice, !notice.isEmpty {
            cloudTriggerAuthNoticeBanner(notice, isError: store.cloudTriggerAuthNoticeIsError)
        }

        if store.cloudTriggerAuthState.needsOAuthConsent(for: store.automations) {
            cloudTriggerOAuthConsentBanner
        } else {
            let expiry = CloudTriggerAuthState.credentialExpiryStatus(for: store.automations)
            if expiry != .none {
                cloudTriggerCredentialExpiryBanner(status: expiry)
            }
        }

        if store.automations.isEmpty {
            if !store.hasPairedBackend && !store.isLiveBackendConnected {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 10) {
                        Image(systemName: "bolt.slash")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(lang.t("Pair a Host to Use Automations", "配对主机以使用自动化"))
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                    }
                    Text(
                        lang.t(
                            "Connect to Antigravity Desktop via Cloud Relay or Direct LAN in Settings to view, create, and trigger scheduled Automations.",
                            "请在“设置”中通过云端中继或局域网直连绑定 Antigravity 桌面端，以查看、创建和触发定时自动化任务。"
                        )
                    )
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineSpacing(2)

                    Button {
                        onSelectTab?(.settings)
                    } label: {
                        Text(lang.t("Open Settings", "打开设置"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                            .background(
                                Capsule().fill(AntigravityTheme.accentPeriwinkle)
                            )
                    }
                    .buttonStyle(.plain)
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            } else {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 10) {
                        ZStack {
                            Circle()
                                .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                                .frame(width: 36, height: 36)
                            Image(systemName: "clock.badge.checkmark")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(lang.t("No automations yet", "暂无自动化任务"))
                                .font(.system(size: 16.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            let activeHostOnline = store.isLocalHostOnline(
                                instanceId: store.activeHost.instanceId,
                                hostname: store.activeHost.hostname
                            )
                            let fallbackOnlineHost = activeHostOnline
                                ? nil
                                : store.pairedLocalHosts.first(where: {
                                    store.isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname)
                                })
                            let effectiveOnlineHostName = activeHostOnline
                                ? store.activeHost.hostname
                                : fallbackOnlineHost?.hostname
                            if let onlineName = effectiveOnlineHostName {
                                Text(lang.t("Running on \(onlineName)", "运行主机：\(onlineName)"))
                                    .font(.system(size: 12.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textMuted)
                            } else {
                                Text(lang.t("\(store.activeHost.hostname) is offline", "\(store.activeHost.hostname) 已离线"))
                                    .font(.system(size: 12.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.statusWaiting)
                            }
                        }
                    }

                    Text(
                        lang.t(
                            "Run a prompt on a schedule, like a morning summary of yesterday's changes. Runs show up here.",
                            "按计划定时执行提示词，例如每天早上汇总昨天的变更。运行记录将显示在此处。"
                        )
                    )
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineSpacing(2)

                    HStack(spacing: 10) {
                        Button {
                            store.openAutomationPromptDraft(prompt: "")
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "sparkles")
                                    .font(.system(size: 13, weight: .semibold))
                                Text(lang.t("Create with Prompt", "用提示词创建"))
                                    .font(.system(size: 14, weight: .semibold))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.88)
                            }
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .padding(.horizontal, 14)
                            .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                            .background(
                                Capsule().fill(AntigravityTheme.surfaceBadge)
                            )
                            .overlay(
                                Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-empty-agent-automation")

                        Button {
                            editingAutomation = nil
                            isShowingEditorSheet = true
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: "plus")
                                    .font(.system(size: 13, weight: .bold))
                                Text(lang.t("New", "新建"))
                                    .font(.system(size: 14, weight: .semibold))
                                    .lineLimit(1)
                            }
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .padding(.horizontal, 20)
                            .frame(minWidth: 96, minHeight: AntigravityTheme.minTouchTargetPt)
                            .background(
                                Capsule().fill(AntigravityTheme.accentPeriwinkle)
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-empty-new-automation")
                    }

                    if store.isLoadingAutomations {
                        HStack(spacing: 8) {
                            ProgressView()
                                .controlSize(.mini)
                                .tint(AntigravityTheme.accentPeriwinkle)
                            Text(lang.t("Syncing existing automations…", "正在同步已有自动化任务…"))
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                        .padding(.top, 2)
                        .accessibilityIdentifier("automations-syncing-indicator")
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
        } else {
            HStack(spacing: 10) {
                Button {
                    store.openAutomationPromptDraft(prompt: "")
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 13, weight: .semibold))
                        Text(lang.t("Create with Prompt", "用提示词创建"))
                            .font(.system(size: 14, weight: .semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.88)
                    }
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .padding(.horizontal, 14)
                    .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(
                        Capsule().fill(AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-automations-create-with-prompt")

                Button {
                    editingAutomation = nil
                    isShowingEditorSheet = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "plus")
                            .font(.system(size: 13, weight: .bold))
                        Text(lang.t("New", "新建"))
                            .font(.system(size: 14, weight: .semibold))
                            .lineLimit(1)
                    }
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 18)
                    .frame(minWidth: 88, minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(
                        Capsule().fill(AntigravityTheme.accentPeriwinkle)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-automations-new")
            }

            if store.isLoadingAutomations {
                HStack(spacing: 8) {
                    ProgressView()
                        .controlSize(.mini)
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Syncing automations…", "正在同步自动化任务…"))
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textMuted)
                }
                .padding(.horizontal, 4)
                .accessibilityIdentifier("automations-syncing-indicator")
            }

            let showScheduled = (sectionFilter == .all || sectionFilter == .scheduled) && !store.scheduledAutomations.isEmpty
            let showAlwaysOn = (sectionFilter == .all || sectionFilter == .alwaysOn) && !store.alwaysOnAutomations.isEmpty
            let showPaused = (sectionFilter == .all || sectionFilter == .paused) && !store.pausedAutomations.isEmpty

            if !showScheduled && !showAlwaysOn && !showPaused {
                HStack {
                    Text(lang.t("No \(sectionFilter.rawValue.lowercased()) automations.", "暂无\(sectionFilter.localizedTitle(for: lang))自动化任务。"))
                        .font(.system(size: 14, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    Spacer()
                    Button(lang.t("Show All", "显示全部")) {
                        sectionFilter = .all
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
                .padding(16)
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }

            if showScheduled {
                VStack(alignment: .leading, spacing: 8) {
                    Text(lang.t("SCHEDULED · \(store.scheduledAutomations.count)", "定时运行 · \(store.scheduledAutomations.count)"))
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.8)
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .padding(.leading, 2)
                        .padding(.top, 2)

                    ForEach(store.scheduledAutomations) { item in
                        liveScheduledCard(item)
                    }
                }
            }

            if showAlwaysOn {
                VStack(alignment: .leading, spacing: 8) {
                    Text(lang.t("ALWAYS ON · \(store.alwaysOnAutomations.count)", "常驻运行 · \(store.alwaysOnAutomations.count)"))
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.8)
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .padding(.leading, 2)
                        .padding(.top, 2)

                    ForEach(store.alwaysOnAutomations) { item in
                        liveAlwaysOnCard(item)
                    }
                }
            }

            if showPaused {
                VStack(alignment: .leading, spacing: 8) {
                    Text(lang.t("PAUSED · \(store.pausedAutomations.count)", "已暂停 · \(store.pausedAutomations.count)"))
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.8)
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .padding(.leading, 2)
                        .padding(.top, 2)

                    ForEach(store.pausedAutomations) { item in
                        livePausedCard(item)
                    }
                }
            }
        }
    }

    private func automationErrorBanner(_ message: String) -> some View {
        let authExpired = isAuthExpired && store.activeHost.channel == .cloudRelay
        let accentColor = authExpired ? AntigravityTheme.statusWaiting : AntigravityTheme.statusError
        return HStack(alignment: .top, spacing: 10) {
            Image(systemName: authExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(accentColor)
                .padding(.top, 2)

            VStack(alignment: .leading, spacing: 8) {
                Text(message)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)

                HStack(spacing: 10) {
                    if authExpired {
                        Button {
                            isShowingGoogleSignIn = true
                        } label: {
                            Text(lang.t("Sign in to Google", "重新登录 Google"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                                .padding(.horizontal, 12)
                                .frame(minHeight: 32)
                                .background(
                                    Capsule().fill(AntigravityTheme.statusWaiting)
                                )
                        }
                        .buttonStyle(.plain)
                    } else {
                        Button {
                            Task { await store.refreshAutomations() }
                        } label: {
                            Text(lang.t("Retry", "重试"))
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Spacer(minLength: 4)

            Button {
                store.automationsErrorText = nil
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
        }
        .padding(12)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(accentColor.opacity(0.12))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(accentColor.opacity(0.32), lineWidth: 1)
        )
    }

    private func localizedCloudTriggerNotice(_ raw: String) -> String {
        switch raw {
        case "Refreshed credentials for all automations.":
            return lang.t(
                "Refreshed credentials for all automations.",
                "已刷新全部自动化任务的凭证。"
            )
        case "Account connection was not completed.":
            return lang.t(
                "Account connection was not completed.",
                "账号关联尚未完成。"
            )
        case "Failed to refresh credentials":
            return lang.t(
                "Failed to refresh credentials",
                "刷新凭证失败。"
            )
        case "OAuth authorization URL is not available for remote automations.":
            return lang.t(
                "OAuth authorization URL is not available for remote automations.",
                "当前无法获取云端自动化授权链接，请稍后重试或在网页端完成关联。"
            )
        default:
            return raw
        }
    }

    private var cloudTriggerOAuthConsentBanner: some View {
        let pendingNames = store.cloudTriggerAuthState.pendingOptionNames(for: store.automations)
        let message: String = {
            if !pendingNames.isEmpty {
                let enNames = pendingNames.joined(separator: ", ")
                let zhNames = pendingNames.joined(separator: "、")
                return lang.t(
                    "Connect an account for \(enNames) so the agent can run automations while you're offline.",
                    "关联 \(zhNames) 账号，以便在你离线时运行云端自动化任务。"
                )
            }
            return lang.t(
                "Connect an account so the agent can run automations while you're offline.",
                "关联账号，以便在你离线时运行云端自动化任务。"
            )
        }()
        let isBusy = store.isAuthorizingCloudTriggers
        return HStack(alignment: .center, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(AntigravityTheme.statusWaiting)

            Text(message)
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                Task {
                    if let url = await store.beginCloudTriggerOAuthAuthorization() {
                        openURL(url)
                    }
                }
            } label: {
                HStack(spacing: 6) {
                    if isBusy {
                        ProgressView()
                            .controlSize(.mini)
                            .tint(AntigravityTheme.textPrimary)
                    }
                    Text(
                        isBusy
                            ? lang.t("Refreshing…", "正在关联…")
                            : lang.t("Connect", "关联")
                    )
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)
                }
                .foregroundStyle(AntigravityTheme.textPrimary)
                .padding(.horizontal, 12)
                .frame(minHeight: 34)
                .background(Capsule().fill(AntigravityTheme.surfaceBadge))
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .disabled(isBusy)
            .accessibilityIdentifier("btn-cloud-trigger-oauth-connect")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.statusWaiting.opacity(0.10))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-cloud-trigger-oauth-consent")
    }

    private func cloudTriggerCredentialExpiryBanner(status: TriggerCredentialExpiryStatus) -> some View {
        let isExpired = (status == .expired)
        let accent = isExpired ? AntigravityTheme.statusError : AntigravityTheme.statusWaiting
        let message = isExpired
            ? lang.t(
                "Credentials for one or more automations have expired.",
                "一个或多个云端自动化任务的凭证已过期。"
            )
            : lang.t(
                "Credentials for one or more automations expire in less than a week.",
                "一个或多个云端自动化任务的凭证将在一周内过期。"
            )
        let isBusy = store.isRenewingTriggerCredentials
        return HStack(alignment: .center, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(accent)

            Text(message)
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                Task { await store.renewAllCloudTriggerCredentials() }
            } label: {
                HStack(spacing: 6) {
                    if isBusy {
                        ProgressView()
                            .controlSize(.mini)
                            .tint(AntigravityTheme.textPrimary)
                    }
                    Text(
                        isBusy
                            ? lang.t("Refreshing…", "刷新中…")
                            : lang.t("Refresh", "刷新凭证")
                    )
                    .font(.system(size: 13, weight: .semibold))
                    .lineLimit(1)
                }
                .foregroundStyle(AntigravityTheme.textPrimary)
                .padding(.horizontal, 12)
                .frame(minHeight: 34)
                .background(Capsule().fill(AntigravityTheme.surfaceBadge))
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .disabled(isBusy)
            .accessibilityIdentifier("btn-cloud-trigger-renew-credentials")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(accent.opacity(0.10))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(accent.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-cloud-trigger-credential-expiry")
    }

    private func cloudTriggerAuthNoticeBanner(_ notice: String, isError: Bool) -> some View {
        let isSuccess = notice == "Refreshed credentials for all automations."
        let accent: Color = isError
            ? AntigravityTheme.statusError
            : (isSuccess ? AntigravityTheme.statusDone : AntigravityTheme.statusWaiting)
        let icon = isError
            ? "exclamationmark.triangle.fill"
            : (isSuccess ? "checkmark.circle.fill" : "info.circle.fill")
        return HStack(alignment: .center, spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 14.5, weight: .semibold))
                .foregroundStyle(accent)

            Text(localizedCloudTriggerNotice(notice))
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                store.clearCloudTriggerAuthNotice()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(accent.opacity(0.10))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(accent.opacity(0.28), lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-cloud-trigger-auth-notice")
    }

    /// Antigravity Web-aligned trailing card controls:
    /// outlined `▷` Run Now (disabled when paused) + vertical `⋮` Actions menu (Delete only for
    /// scheduled/paused, Restart + Delete for Always On listeners) + native enable/pause Toggle switch.
    private func automationRowActionControls(
        title: String,
        showRunButton: Bool,
        isEnabled: Bool,
        isRunningNow: Bool,
        showRestartAction: Bool,
        deferToggleCommit: Bool = true,
        runAccessibilityId: String,
        overflowAccessibilityId: String,
        toggleAccessibilityId: String,
        onRunNow: @escaping () -> Void,
        onToggleEnabled: @escaping (Bool) -> Void,
        onRestart: (() -> Void)? = nil,
        onDelete: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 4) {
            if showRunButton {
                let runDisabled = !isEnabled || isRunningNow
                Button(action: onRunNow) {
                    Group {
                        if isRunningNow {
                            ProgressView()
                                .tint(AntigravityTheme.accentPeriwinkle)
                                .scaleEffect(0.7)
                        } else {
                            Image(systemName: "play")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                        }
                    }
                    .frame(width: 34, height: 38)
                    .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(runDisabled)
                .opacity(runDisabled && !isRunningNow ? 0.35 : 1.0)
                .accessibilityLabel(lang.t("Run \(title) now", "立即运行 \(title)"))
                .accessibilityIdentifier(runAccessibilityId)
            }

            Menu {
                if showRestartAction, let onRestart {
                    Button(action: onRestart) {
                        Label(lang.t("Restart", "重启"), systemImage: "arrow.clockwise")
                    }
                    Divider()
                }
                Button(role: .destructive, action: onDelete) {
                    Label(lang.t("Delete", "删除"), systemImage: "trash")
                }
            } label: {
                Image(systemName: "ellipsis")
                    .rotationEffect(.degrees(90))
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .frame(width: 32, height: 38)
                    .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
            .accessibilityLabel(lang.t("Actions", "更多操作"))
            .accessibilityIdentifier(overflowAccessibilityId)

            AutomationRowToggleSwitch(
                isEnabled: isEnabled,
                deferCommit: deferToggleCommit && !store.isVerificationMode,
                accessibilityLabel: isEnabled
                    ? lang.t("Pause \(title)", "暂停 \(title)")
                    : lang.t("Resume \(title)", "恢复 \(title)"),
                accessibilityIdentifier: toggleAccessibilityId,
                onToggleEnabled: onToggleEnabled
            )
        }
    }

    private func liveScheduledCard(_ item: AutomationItem) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(alignment: .center, spacing: 8) {
                Button {
                    triggerOpenAutomationDetail(item.id)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title)
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .lineLimit(2)
                        Text(item.scheduleSummary)
                            .font(.system(size: 13, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                automationRowActionControls(
                    title: item.title,
                    showRunButton: true,
                    isEnabled: true,
                    isRunningNow: item.isRunningNow,
                    showRestartAction: false,
                    runAccessibilityId: "btn-run-\(item.id)",
                    overflowAccessibilityId: "btn-overflow-\(item.id)",
                    toggleAccessibilityId: "toggle-automation-\(item.id)",
                    onRunNow: {
                        store.triggerAutomationNow(item.id)
                    },
                    onToggleEnabled: { enabled in
                        if enabled {
                            store.resumeAutomation(item.id)
                        } else {
                            store.pauseAutomation(item.id)
                        }
                    },
                    onDelete: {
                        deletingAutomation = item
                    }
                )
            }

            HStack(spacing: 9) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(lang.t("NEXT RUN", "下次运行"))
                        .font(.system(size: 10.5, weight: .semibold))
                        .tracking(0.5)
                        .foregroundStyle(AntigravityTheme.textMuted)
                    Text(item.nextRunText)
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                }
                .padding(.horizontal, 11)
                .padding(.vertical, 9)
                .frame(maxWidth: .infinity, minHeight: 50, alignment: .topLeading)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(AntigravityTheme.surfaceSubtleBox)
                )

                liveLastRunBox(item)
            }
        }
        .padding(13)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    @ViewBuilder
    private func liveLastRunBox(_ item: AutomationItem) -> some View {
        let boxContent = VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 4) {
                Text(lang.t("LAST RUN", "上次运行"))
                    .font(.system(size: 10.5, weight: .semibold))
                    .tracking(0.5)
                    .foregroundStyle(item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.textMuted)
                Spacer(minLength: 2)
                if let cid = item.lastRunCascadeId, !cid.isEmpty {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textMuted)
                }
            }

            HStack(alignment: .firstTextBaseline, spacing: 5) {
                if item.isRunningNow {
                    Image(systemName: "bolt.fill")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.statusRunning)
                } else if item.needsReview {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                } else {
                    Image(systemName: "checkmark")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.statusDone)
                }
                Text(item.lastRunText)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 9)
        .frame(maxWidth: .infinity, minHeight: 50, alignment: .topLeading)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(
                    item.needsReview
                        ? AntigravityTheme.surfaceAmberTint
                        : AntigravityTheme.surfaceSubtleBox
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(
                    item.needsReview ? AntigravityTheme.statusWaiting.opacity(0.24) : Color.clear,
                    lineWidth: 1
                )
        )

        if let cid = item.lastRunCascadeId, !cid.isEmpty {
            Button {
                store.selectCascade(cid)
            } label: {
                boxContent
            }
            .buttonStyle(.plain)
        } else {
            boxContent
        }
    }

    private func liveAlwaysOnCard(_ item: AutomationItem) -> some View {
        HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill((item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.statusDone).opacity(0.22))
                    .frame(width: 20, height: 20)
                Circle()
                    .fill(item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.statusDone)
                    .frame(width: 9.5, height: 9.5)
            }

            Button {
                triggerOpenAutomationDetail(item.id)
            } label: {
                VStack(alignment: .leading, spacing: 2.5) {
                    Text(item.title)
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .lineLimit(2)
                    Text(item.scheduleSummary)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                    Text(item.lastRunText)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(item.needsReview ? AntigravityTheme.statusWaiting : AntigravityTheme.textBody)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            automationRowActionControls(
                title: item.title,
                showRunButton: false,
                isEnabled: true,
                isRunningNow: item.isRunningNow,
                showRestartAction: true,
                runAccessibilityId: "btn-run-\(item.id)",
                overflowAccessibilityId: "btn-overflow-\(item.id)",
                toggleAccessibilityId: "toggle-automation-\(item.id)",
                onRunNow: {},
                onToggleEnabled: { enabled in
                    if enabled {
                        store.resumeAutomation(item.id)
                    } else {
                        store.pauseAutomation(item.id)
                    }
                },
                onRestart: {
                    store.restartAutomation(item.id)
                },
                onDelete: {
                    deletingAutomation = item
                }
            )
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private func livePausedCard(_ item: AutomationItem) -> some View {
        HStack(spacing: 8) {
            Button {
                triggerOpenAutomationDetail(item.id)
            } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(2)
                    Text(item.scheduleSummary)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            automationRowActionControls(
                title: item.title,
                showRunButton: item.isScheduleBuiltin,
                isEnabled: false,
                isRunningNow: false,
                showRestartAction: false,
                runAccessibilityId: "btn-run-\(item.id)",
                overflowAccessibilityId: "btn-overflow-\(item.id)",
                toggleAccessibilityId: "toggle-automation-\(item.id)",
                onRunNow: {},
                onToggleEnabled: { enabled in
                    if enabled {
                        store.resumeAutomation(item.id)
                    }
                },
                onDelete: {
                    deletingAutomation = item
                }
            )
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private func createInlineAutomation() {
        let trimmed = quickPromptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = trimmed.isEmpty ? "Weekday morning summary" : trimmed
        let newCard = ScheduledAutomationCardModel(
            id: "auto-\(scheduledAutomations.count + 1)",
            title: title,
            subtitle: "ledger-svc · Weekdays at 09:00 · Flash",
            nextRunText: "Tomorrow, 09:00",
            lastRunText: "Scheduled · Ready",
            needsReview: false,
            cardAccessibilityId: "automation-card-custom-\(scheduledAutomations.count + 1)",
            playAccessibilityId: "btn-run-custom-\(scheduledAutomations.count + 1)"
        )
        scheduledAutomations.insert(newCard, at: 0)
        quickPromptText = ""
    }
}

/// Isolates each row's native `UISwitch` (`Toggle`) so flipping an automation between `PAUSED`
/// and `SCHEDULED`/`ALWAYS ON` never tears down the active `UISwitch` (or removes the last card's
/// section container) synchronously inside UIKit's `.valueChanged` / iOS 26 Liquid Glass morph.
private struct AutomationRowToggleSwitch: View {
    let isEnabled: Bool
    let deferCommit: Bool
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    let onToggleEnabled: (Bool) -> Void

    @State private var visualIsOn: Bool
    @State private var pendingCommitTask: Task<Void, Never>?

    init(
        isEnabled: Bool,
        deferCommit: Bool,
        accessibilityLabel: String,
        accessibilityIdentifier: String,
        onToggleEnabled: @escaping (Bool) -> Void
    ) {
        self.isEnabled = isEnabled
        self.deferCommit = deferCommit
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.onToggleEnabled = onToggleEnabled
        self._visualIsOn = State(initialValue: isEnabled)
    }

    var body: some View {
        Toggle(
            isOn: Binding(
                get: { visualIsOn },
                set: { next in
                    guard next != visualIsOn else { return }
                    visualIsOn = next
                    pendingCommitTask?.cancel()
                    pendingCommitTask = nil
                    guard next != isEnabled else { return }
                    if deferCommit {
                        let commit = onToggleEnabled
                        pendingCommitTask = Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 180_000_000)
                            guard !Task.isCancelled else { return }
                            commit(next)
                        }
                    } else {
                        onToggleEnabled(next)
                    }
                }
            )
        ) {
            EmptyView()
        }
        .labelsHidden()
        .tint(AntigravityTheme.accentPeriwinkle)
        .scaleEffect(0.82)
        .frame(width: 44, height: 38)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
        .onChange(of: isEnabled) { _, latest in
            pendingCommitTask?.cancel()
            pendingCommitTask = nil
            if visualIsOn != latest {
                visualIsOn = latest
            }
        }
    }
}

// MARK: - PC-Style Minimal Create / Edit Automation Sheet

private struct AutomationEditorSheetView: View {
    @Bindable var store: AntigravitySessionStore
    let editingItem: AutomationItem?
    let onRequestSignIn: () -> Void
    let onDismiss: () -> Void

    private var lang: AppLanguage { store.appearancePreferences.language }

    private enum TriggerFrequency: String, CaseIterable, Identifiable {
        case daily = "Every day"
        case weekdays = "Weekdays"
        case weekly = "Every week"
        case hourly = "Every hour"

        var id: String { rawValue }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .daily: return lang.t("Every day", "每天")
            case .weekdays: return lang.t("Weekdays", "工作日")
            case .weekly: return lang.t("Every week", "每周")
            case .hourly: return lang.t("Every hour", "每小时")
            }
        }
    }

    private struct TimeSlot: Hashable, Identifiable {
        let hour: Int
        let minute: Int

        var id: Int { hour * 60 + minute }

        var label: String {
            let period = hour < 12 ? "AM" : "PM"
            let displayHour = (hour % 12 == 0) ? 12 : (hour % 12)
            return String(format: "%d:%02d %@", displayHour, minute, period)
        }
    }

    private static let weekdayItems: [(Int, String, String)] = [
        (1, "Mon", "周一"), (2, "Tue", "周二"), (3, "Wed", "周三"),
        (4, "Thu", "周四"), (5, "Fri", "周五"), (6, "Sat", "周六"), (0, "Sun", "周日")
    ]

    private static let defaultProjectToken = "__default__"
    private static let allProjectsToken = "__all__"

    @State private var displayName: String
    @State private var promptText: String
    @State private var frequency: TriggerFrequency
    @State private var selectedHour: Int
    @State private var selectedMinute: Int
    @State private var selectedWeekday: Int
    @State private var selectedProjectToken: String
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isSubmitting: Bool = false
    @State private var submitError: String? = nil

    init(
        store: AntigravitySessionStore,
        editingItem: AutomationItem?,
        initialPromptSeed: String = "",
        onRequestSignIn: @escaping () -> Void = {},
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.editingItem = editingItem
        self.onRequestSignIn = onRequestSignIn
        self.onDismiss = onDismiss

        var initName = ""
        var initPrompt = ""
        var initFrequency: TriggerFrequency = .daily
        var initHour = 9
        var initMinute = 0
        var initWeekday = 1
        var initProjectToken = Self.defaultProjectToken
        var initModelArg: String? = nil
        var initModelLabel = store.selectedModelConfig.displayName

        if let item = editingItem {
            initName = item.title
            initPrompt = item.prompt.isEmpty ? item.title : item.prompt
            if let badge = item.modelLabel, !badge.isEmpty {
                initModelLabel = badge
            }
            if item.allProjects {
                initProjectToken = Self.allProjectsToken
            } else if !item.projectSlug.isEmpty
                && item.projectSlug != "This Computer"
                && item.projectSlug != "This computer"
                && item.projectSlug != "All projects" {
                initProjectToken = item.projectSlug
            }

            let (_, expr) = AutomationScheduleCodec.splitCronAndTimeZone(item.cronExpression)
            let parts = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
            if parts.count == 5 {
                let minF = parts[0], hourF = parts[1], dowF = parts[4]
                if hourF == "*", let m = Int(minF) {
                    initFrequency = .hourly
                    initMinute = m
                } else if let m = Int(minF), let h = Int(hourF) {
                    initMinute = m
                    initHour = h
                    if dowF == "1-5" {
                        initFrequency = .weekdays
                    } else if let wd = Int(dowF), (0...7).contains(wd) {
                        initFrequency = .weekly
                        initWeekday = wd == 7 ? 0 : wd
                    } else {
                        initFrequency = .daily
                    }
                }
            }
        } else {
            let trimmedSeed = initialPromptSeed.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmedSeed.isEmpty {
                let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(trimmedSeed)
                initName = parsed.displayName
                initPrompt = parsed.prompt
                let (_, expr) = AutomationScheduleCodec.splitCronAndTimeZone(parsed.cronExpression)
                let parts = expr.split(whereSeparator: { $0.isWhitespace }).map(String.init)
                if parts.count == 5 {
                    if parts[1] == "*", let m = Int(parts[0]) {
                        initFrequency = .hourly
                        initMinute = m
                    } else if let m = Int(parts[0]), let h = Int(parts[1]) {
                        initMinute = m
                        initHour = h
                        if parts[4] == "1-5" {
                            initFrequency = .weekdays
                        } else if let wd = Int(parts[4]), (0...7).contains(wd) {
                            initFrequency = .weekly
                            initWeekday = wd == 7 ? 0 : wd
                        } else {
                            initFrequency = .daily
                        }
                    }
                }
            }
        }

        _displayName = State(initialValue: initName)
        _promptText = State(initialValue: initPrompt)
        _frequency = State(initialValue: initFrequency)
        _selectedHour = State(initialValue: initHour)
        _selectedMinute = State(initialValue: initMinute)
        _selectedWeekday = State(initialValue: initWeekday)
        _selectedProjectToken = State(initialValue: initProjectToken)
        _selectedModelArg = State(initialValue: initModelArg)
        _selectedModelLabel = State(initialValue: initModelLabel)
    }

    private var localProjects: [ProjectWorkspace] {
        store.projects.filter { $0.runtime != .cloud && !$0.isNoProject }
    }

    private var targetDisplayLabel: String {
        if selectedProjectToken == Self.defaultProjectToken {
            return lang.t("This computer", "此电脑")
        }
        if selectedProjectToken == Self.allProjectsToken {
            return lang.t("All projects", "所有项目")
        }
        return selectedProjectToken
    }

    private var timeZoneShortLabel: String {
        let offsetSec = TimeZone.current.secondsFromGMT()
        let hours = offsetSec / 3600
        let mins = abs(offsetSec % 3600) / 60
        if mins == 0 {
            return hours >= 0 ? "GMT+\(hours)" : "GMT\(hours)"
        }
        return String(format: "GMT%+d:%02d", hours, mins)
    }

    private var timeSlots: [TimeSlot] {
        var set = Set<TimeSlot>()
        for h in 0..<24 {
            set.insert(TimeSlot(hour: h, minute: 0))
            set.insert(TimeSlot(hour: h, minute: 30))
        }
        set.insert(TimeSlot(hour: selectedHour, minute: selectedMinute))
        return set.sorted { $0.id < $1.id }
    }

    private var currentTimeLabel: String {
        if frequency == .hourly {
            return String(format: ":%02d", selectedMinute)
        }
        return TimeSlot(hour: selectedHour, minute: selectedMinute).label
    }

    private var computedCronExpression: String {
        let tzId = TimeZone.current.identifier
        switch frequency {
        case .hourly:
            return "CRON_TZ=\(tzId) \(selectedMinute) * * * *"
        case .daily:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * *"
        case .weekdays:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * 1-5"
        case .weekly:
            return "CRON_TZ=\(tzId) \(selectedMinute) \(selectedHour) * * \(selectedWeekday)"
        }
    }

    private var resolvedProjectParams: (slug: String, projectId: String?, allProjects: Bool) {
        if selectedProjectToken == Self.allProjectsToken {
            return ("All projects", nil, true)
        }
        if selectedProjectToken == Self.defaultProjectToken {
            return ("This Computer", nil, false)
        }
        let preservedId = (editingItem?.projectSlug == selectedProjectToken) ? editingItem?.projectId : nil
        return (selectedProjectToken, preservedId, false)
    }

    private var hasValidPrompt: Bool {
        !promptText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var canSubmit: Bool {
        !isSubmitting && hasValidPrompt
    }

    /// Keep primary CTA contrast (`accentPeriwinkle` + `inkOnPrimaryCTA` spinner) while submitting
    /// instead of dropping to `surfaceSelectionTint`, which makes the spinner nearly invisible.
    private var isSubmitButtonProminent: Bool {
        canSubmit || isSubmitting
    }

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 18) {
                headerBar
                contextBar
                submitErrorBanner
                triggerSection
                instructionsSection
            }
            .padding(.horizontal, 18)
            .padding(.top, 20)
            .padding(.bottom, 28)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
    }

    private var headerBar: some View {
        HStack(alignment: .center, spacing: 10) {
            TextField(lang.t("Untitled", "未命名"), text: $displayName)
                .font(.system(size: 24, weight: .semibold))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .tint(AntigravityTheme.accentPeriwinkle)
                .lineLimit(1)

            Button {
                onDismiss()
            } label: {
                Text(lang.t("Cancel", "取消"))
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textBody)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 36)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceBadge)
                    )
            }
            .buttonStyle(.plain)

            Button {
                Task { await submit() }
            } label: {
                Group {
                    if isSubmitting {
                        ProgressView()
                            .controlSize(.small)
                            .tint(AntigravityTheme.inkOnPrimaryCTA)
                    } else {
                        Text(editingItem == nil ? lang.t("Create", "创建") : lang.t("Save", "保存"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(isSubmitButtonProminent ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.textMuted)
                    }
                }
                .padding(.horizontal, 16)
                .frame(minWidth: 74, minHeight: 36)
                .background(
                    Capsule()
                        .fill(isSubmitButtonProminent ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfaceSelectionTint)
                )
            }
            .buttonStyle(.plain)
            .disabled(!canSubmit)
            .accessibilityIdentifier("btn-automation-editor-submit")
        }
    }

    private var contextBar: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Menu {
                    Button(lang.t("This computer", "此电脑")) {
                        selectedProjectToken = Self.defaultProjectToken
                    }
                    Button(lang.t("All projects", "所有项目")) {
                        selectedProjectToken = Self.allProjectsToken
                    }
                    if !localProjects.isEmpty {
                        Divider()
                        ForEach(localProjects) { proj in
                            Button(proj.name) {
                                selectedProjectToken = proj.name
                            }
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(targetDisplayLabel)
                            .font(.system(size: 14.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textBody)
                            .lineLimit(1)
                        if !localProjects.isEmpty {
                            Image(systemName: "chevron.down")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                    }
                }

                Menu {
                    Button {
                        selectedModelArg = nil
                        selectedModelLabel = store.selectedModelConfig.displayName
                    } label: {
                        Text(lang.t("\(store.selectedModelConfig.displayName) (Default)", "\(store.selectedModelConfig.displayName)（默认）"))
                    }
                    Divider()
                    let enabledModels = store.availableModels.filter { !$0.isDisabled }
                    if !enabledModels.isEmpty {
                        ForEach(enabledModels) { model in
                            Button {
                                selectedModelArg = model.modelId
                                selectedModelLabel = model.displayName
                            } label: {
                                Text(model.displayName)
                            }
                        }
                    } else {
                        Button("Gemini 3 Flash") {
                            selectedModelArg = "gemini-3-flash"
                            selectedModelLabel = "Gemini 3 Flash"
                        }
                        Button("Gemini 3 Flash Lite") {
                            selectedModelArg = "gemini-3-flash-lite"
                            selectedModelLabel = "Gemini 3 Flash Lite"
                        }
                        Button("Gemini 3.1 Pro") {
                            selectedModelArg = "gemini-3.1-pro"
                            selectedModelLabel = "Gemini 3.1 Pro"
                        }
                    }
                } label: {
                    HStack(spacing: 6) {
                        Text(selectedModelLabel)
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .lineLimit(1)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textMuted)
                    }
                    .padding(.horizontal, 11)
                    .frame(minHeight: 32)
                    .background(
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .fill(AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                }

                Spacer(minLength: 0)
            }

            Text(lang.t("Uses your local files and tools. Schedules only.", "使用本地文件与工具，仅支持定时调度。"))
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(AntigravityTheme.textMuted)
        }
    }

    @ViewBuilder
    private var submitErrorBanner: some View {
        if let err = submitError, !err.isEmpty {
            let authExpired = store.isAutomationsAuthExpired && store.activeHost.channel == .cloudRelay
            let color = authExpired ? AntigravityTheme.statusWaiting : AntigravityTheme.statusError
            HStack(spacing: 10) {
                Image(systemName: authExpired ? "person.crop.circle.badge.exclamationmark" : "exclamationmark.triangle.fill")
                    .foregroundStyle(color)
                Text(err)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 4)
                if authExpired {
                    Button(lang.t("Sign In", "重新登录")) {
                        onRequestSignIn()
                    }
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                    .padding(.horizontal, 10)
                    .frame(minHeight: 28)
                    .background(Capsule().fill(AntigravityTheme.statusWaiting))
                    .buttonStyle(.plain)
                }
            }
            .padding(12)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(color.opacity(0.14))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(color.opacity(0.32), lineWidth: 1)
            )
        }
    }

    private var triggerSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("Trigger", "触发方式"))
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.textSecondary)

            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 7) {
                    Image(systemName: "clock")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                    Text(lang.t("Scheduled", "定时执行"))
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                }

                HStack(spacing: 8) {
                    Menu {
                        ForEach(TriggerFrequency.allCases) { option in
                            Button {
                                frequency = option
                            } label: {
                                if frequency == option {
                                    Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                                } else {
                                    Text(option.localizedTitle(for: lang))
                                }
                            }
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Text(frequency.localizedTitle(for: lang))
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Image(systemName: "chevron.down")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 36)
                        .background(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(AntigravityTheme.surfaceSubtleBox)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                    }

                    Text(lang.t("at", "于"))
                        .font(.system(size: 14, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)

                    Menu {
                        if frequency == .hourly {
                            ForEach(Array(Set([0, 15, 30, 45, selectedMinute])).sorted(), id: \.self) { m in
                                Button(String(format: ":%02d", m)) {
                                    selectedMinute = m
                                }
                            }
                        } else {
                            ForEach(timeSlots) { slot in
                                Button(slot.label) {
                                    selectedHour = slot.hour
                                    selectedMinute = slot.minute
                                }
                            }
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Text(currentTimeLabel)
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Image(systemName: "chevron.down")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 36)
                        .background(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(AntigravityTheme.surfaceSubtleBox)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                    }

                    Text(timeZoneShortLabel)
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)

                    Spacer(minLength: 0)
                }

                if frequency == .weekly {
                    HStack(spacing: 6) {
                        ForEach(Self.weekdayItems, id: \.0) { dayNum, enLabel, zhLabel in
                            let active = (selectedWeekday == dayNum)
                            Button {
                                selectedWeekday = dayNum
                            } label: {
                                Text(lang.t(enLabel, zhLabel))
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(active ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.textSecondary)
                                    .frame(maxWidth: .infinity, minHeight: 30)
                                    .background(
                                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                                            .fill(active ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfaceSubtleBox)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
    }

    private var instructionsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("Instructions", "执行指令"))
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.textSecondary)

            ZStack(alignment: .topLeading) {
                if promptText.isEmpty {
                    Text(
                        lang.t(
                            "What should the agent do on each run? For example: summarize new bugs assigned to me and anything that changed overnight.",
                            "希望 Agent 在每次运行时做什么？例如：汇总分配给我的新缺陷及隔夜代码变更。"
                        )
                    )
                        .font(.system(size: 14.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 13)
                        .allowsHitTesting(false)
                }
                TextEditor(text: $promptText)
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .scrollContentBackground(.hidden)
                    .frame(minHeight: 136, maxHeight: 220)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 7)
            }
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
    }

    private func submit() async {
        guard canSubmit else { return }
        isSubmitting = true
        submitError = nil
        defer { isSubmitting = false }

        let trimmedPrompt = promptText.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawTitle = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveTitle: String = {
            if !rawTitle.isEmpty && rawTitle.caseInsensitiveCompare("Untitled") != .orderedSame {
                return rawTitle
            }
            let firstLine = trimmedPrompt.split(separator: "\n").first.map(String.init) ?? trimmedPrompt
            return String(firstLine.prefix(48))
        }()

        let target = resolvedProjectParams
        let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: computedCronExpression)
        let desc = "\(humanSched): \(trimmedPrompt)"

        let success: Bool
        if let existing = editingItem {
            success = await store.updateAutomation(
                automationId: existing.id,
                displayName: effectiveTitle,
                prompt: trimmedPrompt,
                cronExpression: computedCronExpression,
                projectSlug: target.slug,
                projectId: target.projectId,
                allProjects: target.allProjects,
                modelArg: selectedModelArg,
                description: desc
            )
        } else {
            success = await store.createAutomation(
                displayName: effectiveTitle,
                prompt: trimmedPrompt,
                cronExpression: computedCronExpression,
                projectSlug: target.slug,
                projectId: target.projectId,
                allProjects: target.allProjects,
                modelArg: selectedModelArg,
                description: desc,
                enableImmediately: true
            )
        }
        if success {
            onDismiss()
        } else {
            submitError = store.automationsErrorText ?? lang.t("Failed to save automation.", "保存自动化任务失败。")
        }
    }
}
