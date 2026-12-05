import SwiftUI
import AntigravityData

/// Floating, categorized `@` Mention Context autocomplete card aligned with Antigravity Web
/// and `SlashCommandAutocompletePopupView`.
public struct MentionAutocompletePopupView: View {
    public var query: String
    public var candidates: [ContextCandidateItem]
    public var isCloudSession: Bool
    public var isSearchingHostFiles: Bool
    public var hostSearchUnsupportedMessage: String?
    public var activeBrowseFilter: MentionBrowseCategory?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelectBrowseFilter: (MentionBrowseCategory?) -> Void
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onDismiss: () -> Void

    public init(
        query: String,
        candidates: [ContextCandidateItem],
        isCloudSession: Bool,
        isSearchingHostFiles: Bool,
        hostSearchUnsupportedMessage: String?,
        activeBrowseFilter: MentionBrowseCategory?,
        language: AppLanguage,
        maxHeight: CGFloat = 280,
        onSelectBrowseFilter: @escaping (MentionBrowseCategory?) -> Void,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.query = query
        self.candidates = candidates
        self.isCloudSession = isCloudSession
        self.isSearchingHostFiles = isSearchingHostFiles
        self.hostSearchUnsupportedMessage = hostSearchUnsupportedMessage
        self.activeBrowseFilter = activeBrowseFilter
        self.language = language
        self.maxHeight = maxHeight
        self.onSelectBrowseFilter = onSelectBrowseFilter
        self.onSelectCandidate = onSelectCandidate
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

    public var body: some View {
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
                        .background(AntigravityTheme.surfaceElevated, in: Capsule())
                }

                Spacer(minLength: 4)

                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 26, height: 26)
                        .background(AntigravityTheme.surfaceElevated.opacity(0.8), in: Circle())
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(language.t("Dismiss mention menu", "关闭引用菜单"))
                .accessibilityIdentifier("composer-mention-dismiss")
            }
            .padding(.horizontal, 12)
            .padding(.top, 9)
            .padding(.bottom, 6)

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

            if let unsupported = hostSearchUnsupportedMessage, !unsupported.isEmpty, !isCloudSession {
                HStack(spacing: 6) {
                    Image(systemName: "info.circle")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(unsupported)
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
                .accessibilityIdentifier("mention-host-unsupported-banner")
            }

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            if candidates.isEmpty {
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
                    }
                    .padding(.horizontal, 6)
                    .padding(.vertical, 6)
                }
                .frame(maxHeight: max(140, maxHeight))
            }
        }
        .background(AntigravityTheme.surfacePopover, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .shadow(color: Color.black.opacity(0.28), radius: 14, y: 6)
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
                    selected ? AntigravityTheme.accentPeriwinkle.opacity(0.18) : AntigravityTheme.surfaceElevated,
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
                Image(systemName: iconName)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 20)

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
}
