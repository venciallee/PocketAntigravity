import SwiftUI
import AntigravityData

/// State `UE14_RULES_AND_SKILLS` + Global `Customizations` installed-plugins viewer.
///
/// - When opened from Left Sidebar `Customizations` (`scope == .global`): renders a lightweight,
///   Antigravity-Web-inspired installed plugins overview (`Customizations`, search field, `(i)` callout,
///   grouped Installed / Built-in plugins, optional Custom Agents) backed strictly by real remote RPC
///   (`GetAllPlugins` + `GetAllCustomAgentConfigs`).
/// - When opened from a project menu (`Project Rules & Skills`) or ESDD verification `UE14_RULES_AND_SKILLS`:
///   renders the project-scoped `Rules & skills` view (1:1 aligned with `docs/ue/ios/ios-customizations.png`
///   when `loadedTokensLabel` is populated, and strictly live-backed without fake defaults in live mode).
public struct CustomizationsSettingsView: View {
    @Bindable public var store: AntigravitySessionStore
    public var scope: CustomizationsPresentationScope
    public var onBack: (() -> Void)?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout

    private enum CustomizationTab: Int, CaseIterable, Identifiable {
        case skills = 0
        case rules = 1
        case plugins = 2
        case agents = 3

        var id: Int { rawValue }
    }

    @State private var selectedTab: CustomizationTab = .skills
    @State private var searchQuery: String = ""
    @State private var debouncedSearchQuery: String = ""
    @State private var searchDebounceTask: Task<Void, Never>? = nil

    public init(
        store: AntigravitySessionStore,
        scope: CustomizationsPresentationScope,
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.scope = scope
        self.onBack = onBack
    }

    public init(
        store: AntigravitySessionStore,
        projectName: String = "ledger-svc",
        onBack: (() -> Void)? = nil
    ) {
        self.store = store
        self.scope = .project(
            projectId: projectName,
            projectName: projectName,
            workspaceUri: nil,
            originInstanceUuid: nil,
            isCloud: false
        )
        self.onBack = onBack
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var catalog: CustomizationsCatalog {
        store.customizations
    }

    private var isGlobalMode: Bool {
        scope.isGlobal
    }

    private var activeHostLabel: String? {
        if let loadedHost = store.customizationsHostName, !loadedHost.isEmpty {
            return loadedHost
        }
        if store.customizationsLoadPhase == .disconnected {
            return nil
        }
        if store.hasPairedBackend || store.isLiveBackendConnected {
            let name = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            return name.isEmpty ? nil : name
        }
        return nil
    }

    private var connectivitySyncKey: String {
        store.customizationsConnectivityKey(for: scope)
    }

    private var normalizedQuery: String {
        let active = store.isVerificationMode ? searchQuery : debouncedSearchQuery
        return active.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private var filteredPlugins: [PluginCatalogItem] {
        guard !normalizedQuery.isEmpty else { return catalog.plugins }
        return catalog.plugins.filter { plugin in
            plugin.name.lowercased().contains(normalizedQuery)
                || plugin.description.lowercased().contains(normalizedQuery)
                || plugin.scope.lowercased().contains(normalizedQuery)
                || plugin.directoryName.lowercased().contains(normalizedQuery)
        }
    }

    private var filteredCustomAgents: [String] {
        guard !normalizedQuery.isEmpty else { return catalog.customAgents }
        return catalog.customAgents.filter { $0.lowercased().contains(normalizedQuery) }
    }

    private var isShowingLiveStateCard: Bool {
        guard !store.isVerificationMode else { return false }
        switch store.customizationsLoadPhase {
        case .idle, .loading:
            return catalog.isEmpty
        case .disconnected, .unsupported, .error:
            return true
        case .loaded:
            return catalog.isEmpty
        }
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 10) {
                titleHeader

                if isGlobalMode {
                    globalCustomizationsBody
                } else {
                    projectRulesAndSkillsBody
                }

                desktopOnlyFootnote
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 20)
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            topBackBar
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar && !store.isVerificationMode {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        Task {
                            await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                        }
                    } label: {
                        Label(
                            lang.t("Refresh", "刷新"),
                            systemImage: "arrow.clockwise"
                        )
                    }
                    .disabled(store.isRefreshingCustomizations)
                    .accessibilityIdentifier("toolbar-refresh-customizations")
                }
                .antigravityDuoToolbarVisibilityPriority(.high)
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("rules-skills-screen")
        .task(id: connectivitySyncKey) {
            guard !store.isVerificationMode else { return }
            await store.refreshCustomizations(scope: scope)
        }
        .onChange(of: searchQuery) { _, newValue in
            searchDebounceTask?.cancel()
            let trimmed = newValue.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty || store.isVerificationMode {
                debouncedSearchQuery = newValue
                return
            }
            searchDebounceTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: 120_000_000)
                guard !Task.isCancelled else { return }
                debouncedSearchQuery = newValue
            }
        }
        .onDisappear {
            searchDebounceTask?.cancel()
            searchDebounceTask = nil
        }
    }

    // MARK: - Top Navigation

    private var topBackBar: some View {
        AntigravityFloatingBackBar(
            backAccessibilityLabel: lang.t("Back", "返回"),
            backAccessibilityIdentifier: "btn-back",
            onBack: {
                if let onBack {
                    onBack()
                } else {
                    store.presentedSheet = nil
                    if case .rulesAndSkills = store.activeRoute {
                        store.activeRoute = .tabRoot
                    }
                    dismiss()
                }
            }
        ) {
            if !store.isVerificationMode {
                Button {
                    Task {
                        await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                    }
                } label: {
                    Group {
                        if store.isRefreshingCustomizations {
                            ProgressView()
                                .controlSize(.small)
                                .tint(AntigravityTheme.inkReading)
                        } else {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 15.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    }
                    .frame(width: 40, height: 40)
                    .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                    .frame(
                        minWidth: AntigravityTheme.minTouchTargetPt,
                        minHeight: AntigravityTheme.minTouchTargetPt,
                        alignment: .trailing
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(store.isRefreshingCustomizations)
                .accessibilityLabel(lang.t("Refresh plugins", "刷新插件列表"))
                .accessibilityIdentifier("btn-refresh-customizations")
            }
        }
    }

    private var titleHeader: some View {
        Text(
            isGlobalMode
                ? lang.t("Plugins", "插件")
                : lang.t("Rules & skills", "规则与技能")
        )
        .font(.system(size: 32, weight: .bold))
        .tracking(-0.5)
        .foregroundStyle(AntigravityTheme.textPrimary)
        .lineLimit(1)
        .minimumScaleFactor(0.85)
        .accessibilityIdentifier("customizations-title")
    }

    // MARK: - Global Customizations Mode (Antigravity Web-Inspired Lightweight Installed Plugins)

    @ViewBuilder
    private var globalCustomizationsBody: some View {
        globalSearchBar
        globalInfoBanner

        if isShowingLiveStateCard {
            liveStateCard
        } else {
            let userInstalled = filteredPlugins.filter { !$0.isBuiltIn }
            let builtIn = filteredPlugins.filter { $0.isBuiltIn }

            if userInstalled.isEmpty && builtIn.isEmpty && filteredCustomAgents.isEmpty {
                emptySearchOrCatalogCard
            } else {
                if !userInstalled.isEmpty {
                    pluginGroupSection(
                        title: lang.t("INSTALLED PLUGINS", "已安装插件"),
                        plugins: userInstalled
                    )
                }
                if !builtIn.isEmpty {
                    pluginGroupSection(
                        title: lang.t("BUILT-IN PLUGINS", "内置插件"),
                        plugins: builtIn
                    )
                }
                if !filteredCustomAgents.isEmpty {
                    customAgentsCompactSection(filteredCustomAgents)
                }
            }
        }
    }

    private var globalSearchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.textMuted)
            TextField(
                lang.t("Search plugins...", "搜索已安装插件…"),
                text: $searchQuery
            )
            .font(.system(size: 15))
            .foregroundStyle(AntigravityTheme.textPrimary)
            .autocorrectionDisabled()
            .accessibilityIdentifier("customizations-search-field")

            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 15))
                        .foregroundStyle(AntigravityTheme.textMuted)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.surfaceSubtleBox)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private var globalInfoBanner: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "info.circle")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .padding(.top, 1.5)
            Text(
                activeHostLabel.map { host in
                    lang.t(
                        "Showing installed plugins on \(host). Installing from Marketplace stays in Antigravity Desktop.",
                        "展示 \(host) 已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。"
                    )
                } ?? lang.t(
                    "Showing remote installed plugins. Installing from Marketplace stays in Antigravity Desktop.",
                    "展示远程桌面已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。"
                )
            )
            .font(.system(size: 12.5))
            .lineSpacing(2)
            .foregroundStyle(AntigravityTheme.textSecondary)
        }
        .padding(.horizontal, 4)
        .padding(.vertical, 2)
    }

    // MARK: - Project Rules & Skills Mode (`UE14_RULES_AND_SKILLS`)

    @ViewBuilder
    private var projectRulesAndSkillsBody: some View {
        if !catalog.loadedTokensLabel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            tokenBudgetCard
        }

        if isShowingLiveStateCard {
            liveStateCard
        } else {
            segmentedTabsBar
            if selectedTab == .plugins {
                if catalog.plugins.isEmpty {
                    tabEmptyCard(
                        icon: "puzzlepiece.extension",
                        message: lang.t("No plugins reported for this project.", "当前项目暂无已安装的插件。")
                    )
                } else {
                    pluginsInProjectSection
                }
            } else {
                activeListCard
                if selectedTab == .skills && !catalog.plugins.isEmpty {
                    pluginsInProjectSection
                }
            }
        }
    }

    // MARK: - Live Loading / Disconnected / Unsupported / Error / Empty States

    @ViewBuilder
    private var liveStateCard: some View {
        switch store.customizationsLoadPhase {
        case .idle, .loading:
            VStack(spacing: 12) {
                ProgressView()
                    .tint(AntigravityTheme.accentPeriwinkle)
                Text(
                    activeHostLabel.map { host in
                        lang.t("Loading installed plugins from \(host)…", "正在从 \(host) 读取已安装插件…")
                    } ?? lang.t("Loading installed plugins…", "正在读取已安装插件…")
                )
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 32)
            .padding(.horizontal, 16)
            .background(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("customizations-loading-card")

        case .disconnected:
            statusMessageCard(
                icon: "wifi.slash",
                iconColor: AntigravityTheme.statusWaiting,
                title: lang.t("Desktop Host Unavailable", "桌面端主机不可用"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "Connect to Antigravity Desktop to view installed plugins.",
                    "连接 Antigravity 桌面端后即可查看已安装的插件。"
                ),
                showRetry: true,
                identifier: "customizations-status-card"
            )

        case .unsupported:
            statusMessageCard(
                icon: "puzzlepiece.extension",
                iconColor: AntigravityTheme.textSecondary,
                title: lang.t("Not Supported by This Host", "当前主机暂不支持"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "This Antigravity Desktop host does not expose remote plugin inventory.",
                    "当前连接的 Antigravity 桌面端主机暂不支持远程查询插件列表。"
                ),
                showRetry: true,
                identifier: "customizations-status-card"
            )

        case .error:
            statusMessageCard(
                icon: "exclamationmark.triangle",
                iconColor: AntigravityTheme.statusError,
                title: lang.t("Failed to Load Plugins", "加载插件失败"),
                message: store.customizationsErrorMessage ?? lang.t(
                    "Unable to fetch installed plugins from Antigravity Desktop.",
                    "无法从 Antigravity 桌面端读取已安装的插件。"
                ),
                showRetry: true,
                identifier: "customizations-status-card"
            )

        case .loaded:
            statusMessageCard(
                icon: "puzzlepiece.extension",
                iconColor: AntigravityTheme.textSecondary,
                title: isGlobalMode
                    ? lang.t("No Plugins Installed", "暂未安装任何插件")
                    : lang.t("No Rules or Plugins Found", "未发现规则或插件"),
                message: activeHostLabel.map { host in
                    lang.t(
                        "No installed plugins were reported by \(host). Install plugins in Antigravity Desktop → Plugins.",
                        "\(host) 未返回已安装的插件。请在 Antigravity 桌面端 → 插件中安装。"
                    )
                } ?? lang.t(
                    "Install plugins in Antigravity Desktop → Plugins.",
                    "请在 Antigravity 桌面端 → 插件中安装。"
                ),
                showRetry: false,
                identifier: "customizations-empty-card"
            )
        }
    }

    private var emptySearchOrCatalogCard: some View {
        statusMessageCard(
            icon: "magnifyingglass",
            iconColor: AntigravityTheme.textSecondary,
            title: lang.t("No Matching Plugins", "没有匹配的插件"),
            message: lang.t(
                "No installed plugins match \"\(searchQuery)\".",
                "没有已安装插件匹配“\(searchQuery)”。"
            ),
            showRetry: false,
            identifier: "customizations-empty-card"
        )
    }

    private func statusMessageCard(
        icon: String,
        iconColor: Color,
        title: String,
        message: String,
        showRetry: Bool,
        identifier: String
    ) -> some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 24, weight: .medium))
                .foregroundStyle(iconColor)
            Text(title)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .multilineTextAlignment(.center)
            Text(message)
                .font(.system(size: 13.5))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

            if showRetry {
                Button {
                    Task {
                        await store.refreshCustomizations(scope: scope, probeIfOffline: true)
                    }
                } label: {
                    Text(lang.t("Retry", "重试"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 8)
                        .background(
                            Capsule(style: .continuous)
                                .fill(AntigravityTheme.surfaceSelectionTint)
                        )
                }
                .buttonStyle(.plain)
                .padding(.top, 4)
                .accessibilityIdentifier("btn-retry-customizations")
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 26)
        .padding(.horizontal, 18)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(identifier)
    }

    private func tabEmptyCard(icon: String, message: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.textMuted)
            Text(message)
                .font(.system(size: 13.5))
                .foregroundStyle(AntigravityTheme.textSecondary)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 16)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    // MARK: - Token Budget Card ("Loaded every turn · 6.2k tokens")

    private var tokenBudgetCard: some View {
        VStack(alignment: .leading, spacing: 11) {
            HStack {
                Text(lang.t("Loaded every turn", "每轮自动加载"))
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkLabel)
                Spacer()
                Text(catalog.loadedTokensLabel)
                    .font(.system(size: 14.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
            }

            GeometryReader { geo in
                let totalW = max(1, geo.size.width)
                HStack(spacing: 2) {
                    Capsule()
                        .fill(AntigravityTheme.accentPeriwinkle)
                        .frame(width: totalW * 0.34)
                    Capsule()
                        .fill(AntigravityTheme.statusDone)
                        .frame(width: totalW * 0.16)
                    Capsule()
                        .fill(AntigravityTheme.statusWaiting)
                        .frame(width: totalW * 0.18)
                    Capsule()
                        .fill(AntigravityTheme.surfaceElevated)
                        .frame(maxWidth: .infinity)
                }
            }
            .frame(height: 6)

            HStack(spacing: 14) {
                legendDot(label: lang.t("Rules", "规则"), color: AntigravityTheme.accentPeriwinkle)
                legendDot(label: lang.t("Skills", "技能"), color: AntigravityTheme.statusDone)
                legendDot(label: lang.t("Plugins", "插件"), color: AntigravityTheme.statusWaiting)
            }
        }
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("rules-token-budget-card")
    }

    private func legendDot(label: String, color: Color) -> some View {
        HStack(spacing: 5) {
            Circle()
                .fill(AntigravityTheme.inkSecondary.opacity(0.65))
                .frame(width: 7, height: 7)
            Text(label)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(color)
        }
    }

    // MARK: - 4-Segment Control (Skills | Rules | Plugins | Agents)

    private var segmentedTabsBar: some View {
        let labels: [(CustomizationTab, String)] = [
            (.skills, lang.t("Skills \(catalog.skills.count)", "技能 \(catalog.skills.count)")),
            (.rules, lang.t("Rules \(catalog.rules.count)", "规则 \(catalog.rules.count)")),
            (.plugins, lang.t("Plugins \(catalog.plugins.count)", "插件 \(catalog.plugins.count)")),
            (.agents, lang.t("Agents \(catalog.customAgents.count)", "智能体 \(catalog.customAgents.count)"))
        ]
        return HStack(spacing: 3) {
            ForEach(labels, id: \.0.id) { tab, title in
                let isSelected = (selectedTab == tab)
                Button {
                    selectedTab = tab
                } label: {
                    Text(title)
                        .font(.system(size: 13.5, weight: isSelected ? .semibold : .medium))
                        .foregroundStyle(isSelected ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(
                            Group {
                                if isSelected {
                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                        .fill(AntigravityTheme.surfaceActiveTabSlot)
                                }
                            }
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("customizations-tab-\(tab.rawValue)")
            }
        }
        .padding(4)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.surfaceSubtleBox)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    // MARK: - Active Tab Catalog Card

    @ViewBuilder
    private var activeListCard: some View {
        switch selectedTab {
        case .skills:
            if catalog.skills.isEmpty {
                tabEmptyCard(
                    icon: "sparkle",
                    message: lang.t("No plugin skills reported for this project.", "当前项目暂无插件技能。")
                )
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(catalog.skills.enumerated()), id: \.element.id) { idx, skill in
                        HStack(alignment: .center, spacing: 12) {
                            Image(systemName: skill.scope == "Plugin" ? "puzzlepiece.extension" : "sparkle")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                                .frame(width: 22)

                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 8) {
                                    Text(skill.name)
                                        .font(.system(size: 15.5, weight: .medium, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.textPrimary)
                                        .lineLimit(1)
                                    if skill.scope == "Global" || skill.scope == "Plugin" {
                                        scopeBadge(skill.scope)
                                    }
                                }
                                Text(skill.description)
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .lineLimit(2)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9.5)
                        .accessibilityIdentifier("skill-row-\(skill.name)")

                        if idx < catalog.skills.count - 1 {
                            Divider()
                                .overlay(AntigravityTheme.subtleDivider)
                                .padding(.leading, 48)
                        }
                    }
                }
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }

        case .rules:
            if catalog.rules.isEmpty {
                tabEmptyCard(
                    icon: "doc.text",
                    message: lang.t("No plugin rules reported for this project.", "当前项目暂无插件规则。")
                )
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(catalog.rules.enumerated()), id: \.element.id) { idx, rule in
                        HStack(alignment: .top, spacing: 12) {
                            Image(systemName: "doc.text")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 22)
                                .padding(.top, 2)

                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 8) {
                                    Text(rule.name)
                                        .font(.system(size: 15, weight: .semibold, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.textPrimary)
                                    scopeBadge(rule.scope)
                                }
                                Text(rule.preview)
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 12)
                        .accessibilityIdentifier("rule-row-\(rule.name)")

                        if idx < catalog.rules.count - 1 {
                            Divider()
                                .overlay(AntigravityTheme.subtleDivider)
                                .padding(.leading, 48)
                        }
                    }
                }
                .background(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }

        case .plugins:
            EmptyView()

        case .agents:
            if catalog.customAgents.isEmpty {
                tabEmptyCard(
                    icon: "cpu",
                    message: lang.t("No custom agents configured on this host.", "当前主机暂未配置自定义智能体。")
                )
            } else {
                customAgentsCard(catalog.customAgents)
            }
        }
    }

    private func customAgentsCompactSection(_ agents: [String]) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(lang.t("CUSTOM AGENTS", "自定义智能体"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)
                .padding(.leading, 2)
                .padding(.top, 4)
            customAgentsCard(agents)
        }
    }

    private func customAgentsCard(_ agents: [String]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(agents.enumerated()), id: \.element) { idx, agent in
                HStack(spacing: 12) {
                    Image(systemName: "cpu")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(width: 22)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(agent)
                            .font(.system(size: 15.5, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                        Text(lang.t("Custom agent", "自定义智能体"))
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .accessibilityIdentifier("agent-row-\(agent)")

                if idx < agents.count - 1 {
                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)
                        .padding(.leading, 48)
                }
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    // MARK: - Installed Plugins Section

    private var pluginsInProjectSection: some View {
        pluginGroupSection(
            title: lang.t("PLUGINS IN THIS PROJECT", "当前项目中的插件"),
            plugins: catalog.plugins
        )
    }

    private func pluginGroupSection(title: String, plugins: [PluginCatalogItem]) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(title)
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)
                .padding(.leading, 2)
                .padding(.top, 2)

            VStack(spacing: 0) {
                ForEach(Array(plugins.enumerated()), id: \.element.id) { idx, plugin in
                    pluginRow(plugin)

                    if idx < plugins.count - 1 {
                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.leading, 42)
                    }
                }
            }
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

    private func pluginRow(_ plugin: PluginCatalogItem) -> some View {
        let hasError = (plugin.mcpStartupError != nil) || plugin.description.lowercased().contains("api key")
        let componentSummary = pluginComponentSummary(plugin)
        let secondaryLine: String = {
            if let err = plugin.mcpStartupError, !err.isEmpty {
                return err
            }
            if !plugin.description.isEmpty {
                return plugin.description
            }
            return componentSummary.isEmpty ? lang.t("Installed plugin", "已安装插件") : componentSummary
        }()
        let showComponentMetaLine = !hasError
            && !componentSummary.isEmpty
            && !plugin.description.isEmpty
            && !plugin.description.localizedCaseInsensitiveContains(componentSummary)

        return HStack(spacing: 9) {
            Image(systemName: "puzzlepiece.extension")
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(plugin.isEnabled ? AntigravityTheme.textSecondary : AntigravityTheme.textMuted)
                .frame(width: 20)

            VStack(alignment: .leading, spacing: 2) {
                Text(plugin.name)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(plugin.isEnabled ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                    .lineLimit(1)
                Text(secondaryLine)
                    .font(.system(size: 12.5))
                    .foregroundStyle(hasError ? AntigravityTheme.statusError : AntigravityTheme.textSecondary)
                    .lineLimit(isGlobalMode ? 2 : 1)
                    .minimumScaleFactor(0.84)
                if isGlobalMode && showComponentMetaLine {
                    Text(componentSummary)
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .lineLimit(1)
                }
            }
            .layoutPriority(1)

            Spacer(minLength: 4)

            scopeBadge(plugin.scope)
                .fixedSize(horizontal: true, vertical: false)

            if catalog.supportsPluginToggle {
                Toggle(
                    "",
                    isOn: Binding(
                        get: { plugin.isEnabled },
                        set: { enabled in
                            store.togglePlugin(plugin.id, isEnabled: enabled)
                        }
                    )
                )
                .labelsHidden()
                .tint(AntigravityTheme.statusDone)
                .accessibilityIdentifier("switch-plugin-\(plugin.id)")
            } else {
                pluginStatusPill(isEnabled: plugin.isEnabled)
                    .fixedSize(horizontal: true, vertical: false)
                    .accessibilityIdentifier("status-plugin-\(plugin.id)")
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .accessibilityIdentifier("plugin-row-\(plugin.id)")
    }

    private func pluginComponentSummary(_ plugin: PluginCatalogItem) -> String {
        var parts: [String] = []
        if plugin.skillCount > 0 {
            parts.append(lang.t(
                "\(plugin.skillCount) \(plugin.skillCount == 1 ? "skill" : "skills")",
                "\(plugin.skillCount) 个技能"
            ))
        }
        if plugin.mcpServerCount > 0 {
            parts.append(lang.t(
                "\(plugin.mcpServerCount) \(plugin.mcpServerCount == 1 ? "MCP" : "MCPs")",
                "\(plugin.mcpServerCount) 个 MCP"
            ))
        }
        if plugin.ruleCount > 0 {
            parts.append(lang.t(
                "\(plugin.ruleCount) \(plugin.ruleCount == 1 ? "rule" : "rules")",
                "\(plugin.ruleCount) 条规则"
            ))
        }
        if plugin.agentCount > 0 {
            parts.append(lang.t(
                "\(plugin.agentCount) \(plugin.agentCount == 1 ? "agent" : "agents")",
                "\(plugin.agentCount) 个智能体"
            ))
        }
        if plugin.hasHooks {
            parts.append(lang.t("hooks", "钩子"))
        }
        return parts.joined(separator: " · ")
    }

    private func pluginStatusPill(isEnabled: Bool) -> some View {
        Text(isEnabled ? lang.t("On", "已启用") : lang.t("Off", "已停用"))
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(isEnabled ? AntigravityTheme.statusDone : AntigravityTheme.textMuted)
            .padding(.horizontal, 8)
            .padding(.vertical, 3.5)
            .background(
                Capsule(style: .continuous)
                    .fill(isEnabled ? AntigravityTheme.statusDone.opacity(0.14) : AntigravityTheme.surfaceBadge)
            )
    }

    private func scopeBadge(_ scope: String) -> some View {
        let lower = scope.lowercased()
        let isGlobal = lower == "global"
        let localizedScope: String
        switch lower {
        case "global": localizedScope = lang.t("Global", "全局")
        case "plugin": localizedScope = lang.t("Plugin", "插件")
        case "built-in", "builtin": localizedScope = lang.t("Built-in", "内置")
        case "workspace", "project": localizedScope = lang.t(scope, "工作区")
        default: localizedScope = scope
        }
        return Text(localizedScope)
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(isGlobal ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.textSecondary)
            .padding(.horizontal, 7)
            .padding(.vertical, 3)
            .background(
                RoundedRectangle(cornerRadius: 6, style: .continuous)
                    .fill(isGlobal ? AntigravityTheme.surfaceSelectionTint : AntigravityTheme.surfaceBadge)
            )
    }

    private var desktopOnlyFootnote: some View {
        Text(
            catalog.supportsPluginToggle
                ? lang.t(
                    "Phone can view and switch plugins on or off. Installing from Marketplace, editing rules or SKILL.md, and entering API keys stay in Antigravity Desktop → Plugins.",
                    "手机端可查看并开关插件；从市场安装、编辑规则或 SKILL.md 以及配置 API 密钥，请在 Antigravity 桌面端 → 插件中操作。"
                )
                : lang.t(
                    "Read-only view of plugins installed on Antigravity Desktop. Switching plugins, installing from Marketplace, editing rules or SKILL.md, and entering API keys stay in Antigravity Desktop → Plugins.",
                    "当前为只读视图，展示 Antigravity 桌面端已安装的插件。启停插件、从市场安装、编辑规则或 SKILL.md 以及配置 API 密钥，请在 Antigravity 桌面端 → 插件中操作。"
                )
        )
        .font(.system(size: 12.5, weight: .regular))
        .lineSpacing(2.5)
        .foregroundStyle(AntigravityTheme.textSecondary)
        .padding(.top, 2)
    }
}
