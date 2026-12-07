import SwiftUI
import AntigravityData

/// Floating, categorized `@` Mention Context autocomplete card aligned with Antigravity Web
/// and `SlashCommandAutocompletePopupView`.
///
/// Key layout invariants:
/// - Hosted in a parent `ZStack(alignment: .bottom)` above the docked composer card (including the
///   Home project/branch header row) so typing `@` never expands the composer container or pushes
///   project/branch controls upward.
/// - Treats `maxHeight` as the total popup card height budget (chrome + scrollable list) and computes
///   explicit bounded scroll height (`min(contentHeight, availableScrollHeight)`) so the popup stays
///   below the top navigation bar even when the software keyboard is open.
public struct MentionAutocompletePopupView: View {
    public var query: String
    public var candidates: [ContextCandidateItem]
    public var isCloudSession: Bool
    public var isSearchingHostFiles: Bool
    public var hostSearchUnsupportedMessage: String?
    public var hostSearchErrorMessage: String?
    public var activeBrowseFilter: MentionBrowseCategory?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var isGoogleDriveEnabled: Bool
    public var onSelectBrowseFilter: (MentionBrowseCategory?) -> Void
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onDismiss: () -> Void

    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0

    public init(
        query: String,
        candidates: [ContextCandidateItem],
        isCloudSession: Bool,
        isSearchingHostFiles: Bool,
        hostSearchUnsupportedMessage: String?,
        hostSearchErrorMessage: String? = nil,
        activeBrowseFilter: MentionBrowseCategory?,
        language: AppLanguage,
        maxHeight: CGFloat = 300,
        isGoogleDriveEnabled: Bool = false,
        onSelectBrowseFilter: @escaping (MentionBrowseCategory?) -> Void,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.query = query
        self.candidates = candidates
        self.isCloudSession = isCloudSession
        self.isSearchingHostFiles = isSearchingHostFiles
        self.hostSearchUnsupportedMessage = hostSearchUnsupportedMessage
        self.hostSearchErrorMessage = hostSearchErrorMessage
        self.activeBrowseFilter = activeBrowseFilter
        self.language = language
        self.maxHeight = maxHeight
        self.isGoogleDriveEnabled = isGoogleDriveEnabled
        self.onSelectBrowseFilter = onSelectBrowseFilter
        self.onSelectCandidate = onSelectCandidate
        self.onSelectGoogleDrive = onSelectGoogleDrive
        self.onDismiss = onDismiss
    }

    private var browseCategories: [MentionBrowseCategory] {
        MentionAutocompleteEngine.browseCategories(isCloudSession: isCloudSession)
    }

    private var recentFiles: [ContextCandidateItem] {
        candidates.filter { $0.isRecent && ($0.category == .files || $0.category == .folder) }
    }

    private var otherFiles: [ContextCandidateItem] {
        candidates.filter { !$0.isRecent && ($0.category == .files || $0.category == .folder) }
    }

    private var rules: [ContextCandidateItem] {
        candidates.filter { $0.category == .rules }
    }

    private var conversations: [ContextCandidateItem] {
        candidates.filter { $0.category == .mentions }
    }

    private var plugins: [ContextCandidateItem] {
        candidates.filter { $0.category == .plugins }
    }

    private var resolvedHostNoticeBanner: (message: String, accessibilityId: String)? {
        guard !isCloudSession else { return nil }
        if let unsupported = hostSearchUnsupportedMessage, !unsupported.isEmpty {
            return (unsupported, "mention-host-unsupported-banner")
        }
        if let err = hostSearchErrorMessage, !err.isEmpty {
            return (err, "mention-host-error-banner")
        }
        return nil
    }

    private var showsHostSearchUnsupportedBanner: Bool {
        resolvedHostNoticeBanner != nil
    }

    private var estimatedChromeHeight: CGFloat {
        var total: CGFloat = 45 // header bar + divider
        if query.isEmpty {
            total += 34 // browse category filter pills
        }
        if showsHostSearchUnsupportedBanner {
            total += 44 // unsupported notice banner
        }
        return total
    }

    private var showsGoogleDriveRow: Bool {
        guard !isCloudSession, isGoogleDriveEnabled, onSelectGoogleDrive != nil else { return false }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !q.isEmpty {
            return "drive".hasPrefix(q) || "gdrive".hasPrefix(q) || "google drive".contains(q)
        }
        return activeBrowseFilter == nil || activeBrowseFilter == .plugins
    }

    private var estimatedContentHeight: CGFloat {
        let nonEmptySections = [
            !recentFiles.isEmpty,
            !otherFiles.isEmpty,
            !rules.isEmpty,
            !conversations.isEmpty,
            !plugins.isEmpty,
            showsGoogleDriveRow
        ].filter { $0 }.count
        let totalRows = recentFiles.count + otherFiles.count + rules.count + conversations.count + plugins.count + (showsGoogleDriveRow ? 1 : 0)
        let total = 12 + CGFloat(nonEmptySections) * 24 + CGFloat(totalRows) * 52
        return max(60, total)
    }

    private var resolvedScrollHeight: CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : estimatedChromeHeight
        let availableScroll = max(60, maxHeight - chromeHeight)
        let desired = measuredContentHeight > 1 ? measuredContentHeight : estimatedContentHeight
        return min(desired, availableScroll)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                // Compact header bar
                HStack(spacing: 8) {
                    Image(systemName: "at")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(
                        isCloudSession
                            ? language.t("Mention (Cloud)", "引用上下文（云端）")
                            : language.t("Mention Context", "引用上下文")
                    )
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                    if isSearchingHostFiles {
                        ProgressView()
                            .controlSize(.mini)
                    } else {
                        Text("\(candidates.count)")
                            .font(.system(size: 11, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 1.5)
                            .background(AntigravityTheme.surfaceSheetChip, in: Capsule())
                    }

                    Spacer(minLength: 4)

                    Button(action: onDismiss) {
                        Image(systemName: "xmark")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 28, height: 28)
                            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.t("Dismiss mention menu", "关闭引用菜单"))
                    .accessibilityIdentifier("composer-mention-dismiss")
                }
                .padding(.horizontal, 14)
                .padding(.top, 10)
                .padding(.bottom, 7)

                // Browse filter pills on bare `@`
                if query.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            filterPill(
                                title: language.t("All", "全部"),
                                selected: activeBrowseFilter == nil,
                                id: "mention-filter-all"
                            ) {
                                onSelectBrowseFilter(nil)
                            }
                            ForEach(browseCategories) { cat in
                                filterPill(
                                    title: cat.localizedTitle(for: language),
                                    selected: activeBrowseFilter == cat,
                                    id: "mention-filter-\(cat.rawValue.lowercased())"
                                ) {
                                    onSelectBrowseFilter(activeBrowseFilter == cat ? nil : cat)
                                }
                            }
                        }
                        .padding(.horizontal, 10)
                        .padding(.bottom, 6)
                    }
                }

                if let notice = resolvedHostNoticeBanner {
                    HStack(spacing: 6) {
                        Image(systemName: "info.circle")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Text(notice.message)
                            .font(.system(size: 11.5))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.statusWaiting.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .padding(.horizontal, 10)
                    .padding(.bottom, 6)
                    .accessibilityIdentifier(notice.accessibilityId)
                }

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredChromeHeight - newHeight) > 1 {
                    measuredChromeHeight = newHeight
                }
            }

            if candidates.isEmpty && !showsGoogleDriveRow {
                Text(
                    isSearchingHostFiles
                        ? language.t("Searching workspace files…", "正在搜索主机文件…")
                        : (isCloudSession
                            ? language.t("No matching rules or conversations. Cloud sessions support Rules and Conversations only.", "未找到匹配的规则或对话。云端对话仅支持引用规则与对话。")
                            : language.t("No matching files, rules, conversations, or plugins.", "未找到匹配的文件、规则、对话或插件。"))
                )
                .font(.system(size: 12.5))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .padding(.horizontal, 14)
                .padding(.vertical, 14)
            } else {
                ScrollView(.vertical, showsIndicators: true) {
                    VStack(alignment: .leading, spacing: 4) {
                        if !recentFiles.isEmpty {
                            sectionHeader(language.t("Recently opened", "最近打开"))
                            ForEach(recentFiles) { item in
                                candidateRow(item)
                            }
                        }
                        if !otherFiles.isEmpty {
                            sectionHeader(language.t("Files", "文件"))
                            ForEach(otherFiles) { item in
                                candidateRow(item)
                            }
                        }
                        if !rules.isEmpty {
                            sectionHeader(language.t("Rules", "规则"))
                            ForEach(rules) { item in
                                candidateRow(item)
                            }
                        }
                        if !conversations.isEmpty {
                            sectionHeader(language.t("Conversations", "对话"))
                            ForEach(conversations) { item in
                                candidateRow(item)
                            }
                        }
                        if !plugins.isEmpty {
                            sectionHeader(language.t("Plugins", "插件"))
                            ForEach(plugins) { item in
                                candidateRow(item)
                            }
                        }
                        if showsGoogleDriveRow, let onSelectGoogleDrive {
                            sectionHeader(language.t("Integrations", "扩展集成"))
                            googleDriveRow(action: onSelectGoogleDrive)
                        }
                    }
                    .padding(.horizontal, 6)
                    .padding(.vertical, 6)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                        if newHeight > 1, abs(measuredContentHeight - newHeight) > 1 {
                            measuredContentHeight = newHeight
                        }
                    }
                }
                .frame(height: resolvedScrollHeight)
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .antigravityLiquidGlassPopover(cornerRadius: 24)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-mention-popup")
    }

    private func filterPill(
        title: String,
        selected: Bool,
        id: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(selected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(
                    selected ? AntigravityTheme.accentPeriwinkle.opacity(0.18) : AntigravityTheme.surfaceSheetChip,
                    in: Capsule()
                )
                .overlay(
                    Capsule()
                        .strokeBorder(
                            selected ? AntigravityTheme.accentPeriwinkle.opacity(0.45) : AntigravityTheme.cardBorder,
                            lineWidth: 1
                        )
                )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title.uppercased())
            .font(.system(size: 10.5, weight: .semibold))
            .tracking(0.6)
            .foregroundStyle(AntigravityTheme.inkMuted)
            .padding(.horizontal, 10)
            .padding(.top, 6)
            .padding(.bottom, 2)
    }

    private func candidateRow(_ item: ContextCandidateItem) -> some View {
        let iconName: String = {
            if item.isRecent { return "clock" }
            switch item.category {
            case .folder: return "folder"
            case .files: return "doc.text"
            case .rules: return "list.bullet.rectangle"
            case .plugins: return "puzzlepiece.extension"
            case .mentions: return "bubble.left"
            case .actions: return "bolt"
            case .skills: return "cube"
            case .drive: return "externaldrive"
            }
        }()
        let isMono = item.category == .files || item.category == .folder || item.category == .rules

        return Button {
            onSelectCandidate(item)
        } label: {
            HStack(spacing: 10) {
                if !item.isRecent && (item.category == .files || item.category == .folder) {
                    AntigravityFileIconView(
                        path: item.subtitle.isEmpty ? item.title : item.subtitle,
                        isDirectory: item.category == .folder,
                        size: 20
                    )
                } else {
                    Image(systemName: iconName)
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(width: 20)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.system(size: 13.5, weight: .semibold, design: isMono ? .monospaced : .default))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    if !item.subtitle.isEmpty {
                        Text(item.subtitle)
                            .font(.system(size: 11.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 4)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 7)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mention-row-\(item.id)")
    }

    private func googleDriveRow(action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 10) {
                Image(systemName: "externaldrive")
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(isGoogleDriveEnabled ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted)
                    .frame(width: 20)

                VStack(alignment: .leading, spacing: 2) {
                    Text(language.t("Google Drive", "Google Drive"))
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(isGoogleDriveEnabled ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    Text(
                        isGoogleDriveEnabled
                            ? language.t("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或直接粘贴 Drive 链接")
                            : language.t("Install or enable the Google Drive plugin in Customizations to search with @drive:", "在自定义中安装并启用 Google Drive 插件后即可使用 @drive:")
                    )
                    .font(.system(size: 11.5))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(2)
                }

                Spacer(minLength: 4)

                if !isGoogleDriveEnabled {
                    Text(language.t("Set up", "去配置"))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 7)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mention-row-google-drive")
    }
}

/// Self-contained floating `@` mention autocomplete host shared across `AgentsHomeViewController`,
/// `CascadeChatViewController`, and standalone `ChatComposerView` fallbacks.
public struct ComposerMentionAutocompleteHostView: View {
    @Bindable public var store: AntigravitySessionStore
    public var mentionContext: MentionMatchContext
    public var isCloudSession: Bool
    public var workspaceUri: String
    public var instanceUuidOverride: String?
    public var activeCascadeIdOverride: String?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onDismiss: () -> Void

    @State private var mentionBrowseFilter: MentionBrowseCategory? = nil
    @State private var mentionHostSearchResult: WorkspaceFileSearchResult = .empty
    @State private var isSearchingMentionHostFiles: Bool = false

    public init(
        store: AntigravitySessionStore,
        mentionContext: MentionMatchContext,
        isCloudSession: Bool,
        workspaceUri: String,
        instanceUuidOverride: String? = nil,
        activeCascadeIdOverride: String? = nil,
        language: AppLanguage,
        maxHeight: CGFloat = 300,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.mentionContext = mentionContext
        self.isCloudSession = isCloudSession
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.activeCascadeIdOverride = activeCascadeIdOverride
        self.language = language
        self.maxHeight = maxHeight
        self.onSelectCandidate = onSelectCandidate
        self.onSelectGoogleDrive = onSelectGoogleDrive
        self.onDismiss = onDismiss
    }

    private var searchTaskKey: String {
        "\(isCloudSession ? "cloud" : "local")|\(workspaceUri)|\(instanceUuidOverride ?? "")|\(mentionContext.query)"
    }

    public var body: some View {
        let matches = store.filteredMentionCandidates(
            for: mentionContext.query,
            isCloudSession: isCloudSession,
            workspaceUri: workspaceUri,
            hostSearchFiles: mentionHostSearchResult.files,
            browseFilter: mentionContext.isBareTrigger ? mentionBrowseFilter : nil,
            activeCascadeId: activeCascadeIdOverride
        )
        let driveEnabled = MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins)
        MentionAutocompletePopupView(
            query: mentionContext.query,
            candidates: matches,
            isCloudSession: isCloudSession,
            isSearchingHostFiles: isSearchingMentionHostFiles,
            hostSearchUnsupportedMessage: mentionHostSearchResult.unsupportedMessage,
            hostSearchErrorMessage: mentionHostSearchResult.errorMessage,
            activeBrowseFilter: mentionBrowseFilter,
            language: language,
            maxHeight: maxHeight,
            isGoogleDriveEnabled: driveEnabled,
            onSelectBrowseFilter: { mentionBrowseFilter = $0 },
            onSelectCandidate: onSelectCandidate,
            onSelectGoogleDrive: onSelectGoogleDrive,
            onDismiss: onDismiss
        )
        .task(id: searchTaskKey) {
            if isCloudSession {
                isSearchingMentionHostFiles = false
                mentionHostSearchResult = .empty
                return
            }
            isSearchingMentionHostFiles = true
            if !mentionContext.query.isEmpty {
                try? await Task.sleep(for: .milliseconds(180))
                guard !Task.isCancelled else { return }
            }
            let res = await store.searchWorkspaceFilesForMention(
                query: mentionContext.query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride
            )
            guard !Task.isCancelled else { return }
            mentionHostSearchResult = res
            isSearchingMentionHostFiles = false
        }
    }
}
