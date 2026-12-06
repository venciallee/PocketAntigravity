import SwiftUI
import AntigravityData

/// State `UE08_ADD_CONTEXT`: Unified Add Context popover & adaptive sheet aligned with Antigravity Web.
///
/// - **ESDD Verification / Showcase mode** (`store.isVerificationMode == true`):
///   - `startExpanded == false` renders the canonical anchored popover (`docs/ue/ios/ios-add-context.png`).
///   - `startExpanded == true` renders the multi-select verification fixture picker.
/// - **Live mode** (`store.isVerificationMode == false`):
///   - Clean categorized native sheet offering:
///     - Device media uploads (`Photos` + `Device Files` ≤ 8 MB)
///     - Remote Control workspace `Files` & `Folder` drill-down backed by live `SearchWorkspaceFiles` RPC
///       + `ws.indexedFiles` (hidden on Cloud sessions)
///     - `Mentions` (`@`) & `Actions` (`/`) that directly trigger the composer's live floating popups
///     - `Browser` quick workflow pill (`/browser`)
///     - `Drive` (`Set up` -> Global Customizations when the official Google Drive plugin is not enabled,
///       or `@drive:` trigger when enabled; hidden on Cloud sessions where Drive lives under Project Resources).
public struct AddContextSheetView: View {
    public enum CategoryTile: String, CaseIterable, Identifiable, Sendable {
        case files = "Files"
        case folder = "Folder"
        case mentions = "Mentions"
        case actions = "Actions"
        case skills = "Skills"

        public var id: String { rawValue }

        public var iconName: String {
            switch self {
            case .files: return "doc"
            case .folder: return "folder"
            case .mentions: return "at"
            case .actions: return "bolt"
            case .skills: return "cube"
            }
        }

        public func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Files", "文件")
            case .folder: return lang.t("Folder", "文件夹")
            case .mentions: return lang.t("Mentions", "引用")
            case .actions: return lang.t("Actions", "快捷指令")
            case .skills: return lang.t("Skills", "技能")
            }
        }

        public var testId: String {
            switch self {
            case .files: return "tile-files"
            case .folder: return "tile-folder"
            case .mentions: return "tile-mentions"
            case .actions: return "tile-actions"
            case .skills: return "tile-skills"
            }
        }
    }

    private enum LiveWorkspaceDrilldown: String, Equatable {
        case files
        case folder

        var candidateCategory: ContextCategory {
            switch self {
            case .files: return .files
            case .folder: return .folder
            }
        }

        func localizedTitle(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Workspace Files", "工作区文件")
            case .folder: return lang.t("Workspace Folders", "工作区文件夹")
            }
        }

        func searchPlaceholder(for lang: AppLanguage) -> String {
            switch self {
            case .files: return lang.t("Search host files...", "搜索主机文件...")
            case .folder: return lang.t("Search host folders...", "搜索主机文件夹...")
            }
        }
    }

    private struct ContextRowSpec: Identifiable {
        let id: String
        let section: String
        let category: CategoryTile
        let iconName: String
        let title: String
        let subtitle: String
        let isMonospacedTitle: Bool
        let usesPlusAffordance: Bool
        let testId: String
    }

    @Bindable public var store: AntigravitySessionStore
    public var isCloudSession: Bool
    public var workspaceUri: String
    public var instanceUuidOverride: String?
    public var onAddLabels: (([String]) -> Void)?
    public var onAttachChips: (([ComposerAttachmentChip]) -> Void)?
    public var onPickPhotos: (() -> Void)?
    public var onPickDeviceFile: (() -> Void)?
    public var onTriggerMentions: ((String) -> Void)?
    public var onTriggerActions: (() -> Void)?
    public var onActivateBrowserWorkflow: (() -> Void)?
    public var onOpenDriveSetup: (() -> Void)?
    public var onDismiss: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.antigravityDesignProfile) private var designProfile
    @State private var searchQuery: String = ""
    @State private var activeCategoryFilter: CategoryTile? = nil
    @State private var selectedItemIds: Set<String>
    @State private var isExpandedToPicker: Bool
    @State private var liveWorkspaceDrilldown: LiveWorkspaceDrilldown? = nil
    @State private var liveSearchResult: WorkspaceFileSearchResult = .empty
    @State private var isSearchingWorkspace: Bool = false
    @State private var liveSelectedIds: Set<String> = []
    @State private var liveSelectedCandidatesById: [String: ContextCandidateItem] = [:]

    public var showHomeBackdrop: Bool
    public var isPresentedAsNativeSheet: Bool

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isGoogleDriveEnabled: Bool {
        MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins)
    }

    private var hostDisplayName: String {
        let raw = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return raw.isEmpty ? lang.t("Desktop", "桌面设备") : raw
    }

    private func localizedSectionTitle(_ section: String) -> String {
        switch section {
        case "FILES & FOLDERS": return lang.t("FILES & FOLDERS", "文件与文件夹")
        case "MENTIONS": return lang.t("MENTIONS", "引用")
        case "ACTIONS & SKILLS": return lang.t("ACTIONS & SKILLS", "指令与技能")
        default: return section
        }
    }

    private let verificationRows: [ContextRowSpec] = [
        ContextRowSpec(
            id: "ratelimit.go",
            section: "FILES & FOLDERS",
            category: .files,
            iconName: "doc",
            title: "ratelimit.go",
            subtitle: "internal/middleware · changed this turn",
            isMonospacedTitle: true,
            usesPlusAffordance: false,
            testId: "ctx-row-ratelimit"
        ),
        ContextRowSpec(
            id: "load/",
            section: "FILES & FOLDERS",
            category: .folder,
            iconName: "folder",
            title: "load/",
            subtitle: "Folder · 3 files",
            isMonospacedTitle: true,
            usesPlusAffordance: false,
            testId: "ctx-row-load-folder"
        ),
        ContextRowSpec(
            id: "idempotency-payouts",
            section: "MENTIONS",
            category: .mentions,
            iconName: "bubble.left",
            title: "Idempotency keys for payouts",
            subtitle: "Conversation · ledger-svc",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-idempotency"
        ),
        ContextRowSpec(
            id: "terminal-last-test",
            section: "MENTIONS",
            category: .mentions,
            iconName: "terminal",
            title: "Terminal · last test run",
            subtitle: "Output · 214 lines",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-terminal"
        ),
        ContextRowSpec(
            id: "/plan",
            section: "ACTIONS & SKILLS",
            category: .actions,
            iconName: "slash.circle",
            title: "/plan",
            subtitle: "Action · explore first, then draft a reviewable plan",
            isMonospacedTitle: true,
            usesPlusAffordance: true,
            testId: "ctx-row-plan"
        ),
        ContextRowSpec(
            id: "go-testing",
            section: "ACTIONS & SKILLS",
            category: .skills,
            iconName: "cube",
            title: "go-testing",
            subtitle: "Skill · table-driven tests, -race, golden files",
            isMonospacedTitle: false,
            usesPlusAffordance: false,
            testId: "ctx-row-go-testing"
        )
    ]

    public init(
        store: AntigravitySessionStore,
        startExpanded: Bool = false,
        showHomeBackdrop: Bool = true,
        isPresentedAsNativeSheet: Bool = false,
        isCloudSession: Bool = false,
        workspaceUri: String = "",
        instanceUuidOverride: String? = nil,
        onAddLabels: (([String]) -> Void)? = nil,
        onAttachChips: (([ComposerAttachmentChip]) -> Void)? = nil,
        onPickPhotos: (() -> Void)? = nil,
        onPickDeviceFile: (() -> Void)? = nil,
        onTriggerMentions: ((String) -> Void)? = nil,
        onTriggerActions: (() -> Void)? = nil,
        onActivateBrowserWorkflow: (() -> Void)? = nil,
        onOpenDriveSetup: (() -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.showHomeBackdrop = showHomeBackdrop
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.isCloudSession = isCloudSession
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.onAddLabels = onAddLabels
        self.onAttachChips = onAttachChips
        self.onPickPhotos = onPickPhotos
        self.onPickDeviceFile = onPickDeviceFile
        self.onTriggerMentions = onTriggerMentions
        self.onTriggerActions = onTriggerActions
        self.onActivateBrowserWorkflow = onActivateBrowserWorkflow
        self.onOpenDriveSetup = onOpenDriveSetup
        self.onDismiss = onDismiss
        self._isExpandedToPicker = State(initialValue: startExpanded)
        if store.isVerificationMode {
            self._selectedItemIds = State(initialValue: ["ratelimit.go", "idempotency-payouts", "go-testing"])
        } else {
            self._selectedItemIds = State(initialValue: [])
        }
    }

    private func filteredVerificationRows(in section: String) -> [ContextRowSpec] {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return verificationRows.filter { row in
            guard row.section == section else { return false }
            if let cat = activeCategoryFilter, row.category != cat {
                return false
            }
            guard !q.isEmpty else { return true }
            return row.title.lowercased().contains(q) || row.subtitle.lowercased().contains(q)
        }
    }

    private var liveWorkspaceCandidates: [ContextCandidateItem] {
        guard let drilldown = liveWorkspaceDrilldown else { return [] }
        return store.filteredMentionCandidates(
            for: searchQuery,
            isCloudSession: false,
            workspaceUri: workspaceUri,
            hostSearchFiles: liveSearchResult.files
        ).filter { $0.category == drilldown.candidateCategory }
    }

    private var liveWorkspaceSearchTaskKey: String {
        guard let drilldown = liveWorkspaceDrilldown else { return "idle" }
        return "\(drilldown.rawValue)|\(workspaceUri)|\(instanceUuidOverride ?? "")|\(searchQuery)"
    }

    public var body: some View {
        if store.isVerificationMode {
            if !isExpandedToPicker {
                anchoredAddContextPopover
            } else {
                verificationMultiSelectPickerBody
            }
        } else {
            liveAdaptiveSheetBody
        }
    }

    // MARK: - Live Mode: Antigravity-Web-Aligned Adaptive Sheet

    private var liveAdaptiveSheetBody: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Spacer(minLength: 18)
            }

            VStack(spacing: 0) {
                if !isPresentedAsNativeSheet {
                    Capsule()
                        .fill(AntigravityTheme.sheetHandle)
                        .frame(width: 38, height: 5)
                        .padding(.top, 10)
                        .padding(.bottom, 6)
                }

                // Header Bar (Back on workspace drilldown + Title + Close)
                ZStack {
                    Text(
                        liveWorkspaceDrilldown?.localizedTitle(for: lang)
                            ?? lang.t("Add Context", "添加上下文")
                    )
                    .font(.system(size: 17.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)

                    HStack {
                        if liveWorkspaceDrilldown != nil {
                            AntigravityGlassIconButton(
                                systemImage: "chevron.left",
                                diameter: 36,
                                iconSize: 13.5,
                                iconWeight: .semibold,
                                iconTint: AntigravityTheme.inkReading,
                                accessibilityLabel: lang.t("Back", "返回"),
                                accessibilityIdentifier: "btn-add-context-back"
                            ) {
                                AntigravityHaptics.selection()
                                withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                    liveWorkspaceDrilldown = nil
                                    searchQuery = ""
                                }
                            }
                        }

                        Spacer()

                        AntigravityGlassIconButton(
                            systemImage: "xmark",
                            diameter: 36,
                            iconSize: 13.5,
                            iconWeight: .semibold,
                            iconTint: AntigravityTheme.inkReading,
                            accessibilityLabel: lang.t("Close", "关闭"),
                            accessibilityIdentifier: "btn-close-add-context"
                        ) {
                            dismissSheet()
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, isPresentedAsNativeSheet ? 16 : 0)
                .padding(.bottom, 8)

                if let drilldown = liveWorkspaceDrilldown {
                    liveWorkspacePickerContent(for: drilldown)
                } else {
                    liveMenuRootContent
                }
            }
            .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.surfaceSheet)
            .clipShape(
                RoundedRectangle(
                    cornerRadius: isPresentedAsNativeSheet ? 0 : 28,
                    style: .continuous
                )
            )
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
        .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.canvasObsidian)
        .sensoryFeedback(.selection, trigger: liveSelectedIds.count)
        .task(id: liveWorkspaceSearchTaskKey) {
            guard liveWorkspaceDrilldown != nil, !isCloudSession else {
                isSearchingWorkspace = false
                return
            }
            isSearchingWorkspace = true
            if !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                try? await Task.sleep(for: .milliseconds(180))
                guard !Task.isCancelled else { return }
            }
            let result = await store.searchWorkspaceFilesForMention(
                query: searchQuery,
                workspaceUri: workspaceUri,
                isCloudSession: false,
                instanceUuidOverride: instanceUuidOverride
            )
            guard !Task.isCancelled else { return }
            liveSearchResult = result
            isSearchingWorkspace = false
        }
    }

    private var liveMenuRootContent: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                // 1. Mobile-Native Device Media & File Uploads (available in both Cloud & Remote Control)
                if onPickPhotos != nil || onPickDeviceFile != nil {
                    HStack(spacing: 10) {
                        if let onPickPhotos {
                            Button {
                                AntigravityHaptics.selection()
                                onPickPhotos()
                            } label: {
                                HStack(spacing: 10) {
                                    Image(systemName: "photo.on.rectangle.angled")
                                        .font(.system(size: 16, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                        .frame(width: 22)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(lang.t("Photos", "相册"))
                                            .font(.system(size: 14.5, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                            .lineLimit(1)
                                        Text(lang.t("Photo Library", "照片图库"))
                                            .font(.system(size: 12))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.horizontal, 13)
                                .frame(maxWidth: .infinity, minHeight: 54)
                                .antigravityGlassSheetCard(cornerRadius: 16)
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97))
                            .accessibilityLabel(lang.t("Choose images from Photos", "从相册选择图片"))
                            .accessibilityIdentifier("ctx-row-pick-photos")
                        }

                        if let onPickDeviceFile {
                            Button {
                                AntigravityHaptics.selection()
                                onPickDeviceFile()
                            } label: {
                                HStack(spacing: 10) {
                                    Image(systemName: "paperclip")
                                        .font(.system(size: 15.5, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                        .frame(width: 22)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(lang.t("Device Files", "本地文件"))
                                            .font(.system(size: 14.5, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                            .lineLimit(1)
                                        Text(lang.t("PDF, doc, media", "PDF、文档、媒体"))
                                            .font(.system(size: 12))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.horizontal, 13)
                                .frame(maxWidth: .infinity, minHeight: 54)
                                .antigravityGlassSheetCard(cornerRadius: 16)
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97))
                            .accessibilityLabel(lang.t("Attach file or media from device", "从设备附加文档或媒体"))
                            .accessibilityIdentifier("ctx-row-attach-device-file")
                        }
                    }
                }

                // 2. Context & Actions (Antigravity Web parity: Cloud vs Remote Control)
                VStack(spacing: 0) {
                    if !isCloudSession {
                        liveMenuActionRow(
                            icon: "doc.text",
                            title: lang.t("Files", "文件"),
                            subtitle: lang.t("Workspace files on \(hostDisplayName)", "\(hostDisplayName) 上的工作区文件"),
                            trailingBadge: nil,
                            showsChevron: true,
                            testId: "ctx-menu-files"
                        ) {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                searchQuery = ""
                                liveWorkspaceDrilldown = .files
                            }
                        }

                        rowDivider

                        liveMenuActionRow(
                            icon: "folder",
                            title: lang.t("Folder", "文件夹"),
                            subtitle: lang.t("Workspace directories on \(hostDisplayName)", "\(hostDisplayName) 上的工作区目录"),
                            trailingBadge: nil,
                            showsChevron: true,
                            testId: "ctx-menu-folder"
                        ) {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                searchQuery = ""
                                liveWorkspaceDrilldown = .folder
                            }
                        }

                        rowDivider
                    }

                    liveMenuActionRow(
                        icon: "at",
                        title: lang.t("Mentions", "引用"),
                        subtitle: isCloudSession
                            ? lang.t("Rules & past conversations", "规则与历史对话")
                            : lang.t("Files, rules, conversations & plugins", "文件、规则、对话与插件"),
                        trailingBadge: nil,
                        showsChevron: true,
                        testId: "ctx-menu-mentions"
                    ) {
                        AntigravityHaptics.selection()
                        if let onTriggerMentions {
                            onTriggerMentions("@")
                        } else {
                            store.composerDraftText = MentionAutocompleteEngine.appendMentionTrigger(
                                toDraft: store.composerDraftText,
                                token: "@"
                            )
                            dismissSheet()
                        }
                    }

                    rowDivider

                    liveMenuActionRow(
                        icon: "slash.circle",
                        title: lang.t("Actions", "快捷指令"),
                        subtitle: lang.t("Slash commands & skills", "斜杠命令与技能"),
                        trailingBadge: nil,
                        showsChevron: true,
                        testId: "ctx-menu-actions"
                    ) {
                        AntigravityHaptics.selection()
                        if let onTriggerActions {
                            onTriggerActions()
                        } else {
                            if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: store.composerDraftText) {
                                store.composerDraftText = prepared
                            }
                            dismissSheet()
                        }
                    }

                    rowDivider

                    liveMenuActionRow(
                        icon: "globe",
                        title: lang.t("Browser", "浏览器"),
                        subtitle: lang.t("Attach /browser workflow agent", "附加 /browser 浏览器代理"),
                        trailingBadge: nil,
                        showsChevron: false,
                        testId: "ctx-menu-browser"
                    ) {
                        AntigravityHaptics.selection()
                        if let onActivateBrowserWorkflow {
                            onActivateBrowserWorkflow()
                        } else {
                            store.composerWorkflowCommand = "/browser"
                            dismissSheet()
                        }
                    }

                    if !isCloudSession {
                        rowDivider

                        liveMenuActionRow(
                            icon: "externaldrive",
                            title: lang.t("Drive", "云端硬盘"),
                            subtitle: isGoogleDriveEnabled
                                ? lang.t("Search Google Drive with @drive:", "使用 @drive: 搜索云端硬盘文件")
                                : lang.t("Install Google Drive plugin in Customizations", "在自定义中安装 Google Drive 插件"),
                            trailingBadge: isGoogleDriveEnabled ? nil : lang.t("Set up", "去配置"),
                            showsChevron: isGoogleDriveEnabled,
                            testId: "ctx-menu-drive"
                        ) {
                            AntigravityHaptics.selection()
                            if isGoogleDriveEnabled {
                                if let onTriggerMentions {
                                    onTriggerMentions("@drive:")
                                } else {
                                    store.composerDraftText = MentionAutocompleteEngine.appendMentionTrigger(
                                        toDraft: store.composerDraftText,
                                        token: "@drive:"
                                    )
                                    dismissSheet()
                                }
                            } else if let onOpenDriveSetup {
                                onOpenDriveSetup()
                            } else {
                                dismissSheet()
                                store.openGlobalCustomizations()
                            }
                        }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .antigravityGlassSheetCard(cornerRadius: 18)

                if !isCloudSession {
                    Text(
                        lang.t(
                            "Files and folders come from \(hostDisplayName)",
                            "文件和文件夹来自 \(hostDisplayName)"
                        )
                    )
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .padding(.horizontal, 6)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .antigravitySoftVerticalScrollEdges()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("add-context-live-menu")
    }

    private var rowDivider: some View {
        Divider()
            .overlay(AntigravityTheme.subtleDivider)
            .padding(.leading, 48)
    }

    private func liveMenuActionRow(
        icon: String,
        title: String,
        subtitle: String,
        trailingBadge: String?,
        showsChevron: Bool,
        testId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 24)

                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 15.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(subtitle)
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 8)

                if let trailingBadge {
                    Text(trailingBadge)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                } else if showsChevron {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 56)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    private func liveWorkspacePickerContent(for drilldown: LiveWorkspaceDrilldown) -> some View {
        let candidates = liveWorkspaceCandidates
        return VStack(spacing: 0) {
            AntigravityLiquidGlassSearchField(
                text: $searchQuery,
                placeholder: drilldown.searchPlaceholder(for: lang),
                inputAccessibilityIdentifier: "context-search-input",
                clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容")
            )
            .padding(.horizontal, 16)
            .padding(.top, 4)

            if let unsupported = liveSearchResult.unsupportedMessage, !unsupported.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "info.circle")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(unsupported)
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.statusWaiting.opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, 16)
                .padding(.top, 10)
                .accessibilityIdentifier("ctx-workspace-unsupported-banner")
            } else if let errorMsg = liveSearchResult.errorMessage, !errorMsg.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "exclamationmark.circle")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusError)
                    Text(errorMsg)
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.statusError.opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, 16)
                .padding(.top, 10)
                .accessibilityIdentifier("ctx-workspace-error-banner")
            }

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if isSearchingWorkspace && candidates.isEmpty {
                        HStack(spacing: 10) {
                            ProgressView()
                                .controlSize(.small)
                            Text(
                                drilldown == .folder
                                    ? lang.t("Searching workspace folders…", "正在搜索主机文件夹…")
                                    : lang.t("Searching workspace files…", "正在搜索主机文件…")
                            )
                            .font(.system(size: 13.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.vertical, 32)
                    } else if candidates.isEmpty {
                        VStack(spacing: 6) {
                            Image(systemName: drilldown == .folder ? "folder" : "doc.text.magnifyingglass")
                                .font(.system(size: 24, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                            Text(
                                drilldown == .folder
                                    ? lang.t("No matching folders found", "未找到匹配的文件夹")
                                    : lang.t("No matching files found", "未找到匹配的文件")
                            )
                            .font(.system(size: 14.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            Text(
                                lang.t(
                                    "Try another keyword or make sure \(hostDisplayName) is connected.",
                                    "请更换搜索关键词，或确认 \(hostDisplayName) 已在线连接。"
                                )
                            )
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 24)
                        .padding(.vertical, 32)
                        .accessibilityIdentifier("ctx-workspace-empty-state")
                    } else {
                        VStack(spacing: 0) {
                            ForEach(Array(candidates.enumerated()), id: \.element.id) { idx, item in
                                liveCandidateRow(item)
                                if idx < candidates.count - 1 {
                                    Divider()
                                        .overlay(AntigravityTheme.subtleDivider)
                                        .padding(.leading, 44)
                                }
                            }
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .antigravityGlassSheetCard(cornerRadius: 18)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
            .antigravitySoftVerticalScrollEdges()

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            HStack {
                Text(lang.t("\(liveSelectedIds.count) selected", "已选 \(liveSelectedIds.count) 项"))
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                Spacer()

                Button {
                    AntigravityHaptics.lightImpact()
                    commitLiveWorkspaceSelection()
                } label: {
                    Text(
                        liveSelectedIds.isEmpty
                            ? lang.t("Done", "完成")
                            : lang.t("Add to message", "添加到消息")
                    )
                    .font(.system(size: 15.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 46)
                    .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                .accessibilityIdentifier("btn-add-to-message")
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("add-context-workspace-picker")
    }

    private func liveCandidateRow(_ item: ContextCandidateItem) -> some View {
        let isSelected = liveSelectedIds.contains(item.id)
        let iconName = item.category == .folder ? "folder" : (item.isRecent ? "clock" : "doc.text")
        return Button {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                if isSelected {
                    liveSelectedIds.remove(item.id)
                    liveSelectedCandidatesById.removeValue(forKey: item.id)
                } else {
                    liveSelectedIds.insert(item.id)
                    liveSelectedCandidatesById[item.id] = item
                }
            }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: iconName)
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 22)

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.system(size: 14.5, weight: .medium, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    if !item.subtitle.isEmpty {
                        Text(item.subtitle)
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }

                Spacer()

                if isSelected {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 24, height: 24)
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    }
                } else {
                    Circle()
                        .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                        .frame(width: 24, height: 24)
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 54)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ctx-row-\(item.id)")
    }

    private func commitLiveWorkspaceSelection() {
        let selectedItems = liveSelectedIds.compactMap { liveSelectedCandidatesById[$0] }
            .sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
        let chips = selectedItems.map { candidate in
            MentionAutocompleteEngine.toAttachmentChip(
                candidate: candidate,
                workspaceUri: workspaceUri
            )
        }
        if !chips.isEmpty {
            if let onAttachChips {
                onAttachChips(chips)
            } else {
                for chip in chips where !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                    store.composerAttachments.append(chip)
                }
            }
            onAddLabels?(chips.map(\.label))
        }
        dismissSheet()
    }

    // MARK: - ESDD Verification / Showcase Mode (`UE08_ADD_CONTEXT`)

    /// Official anchored `Add Context` popover (`docs/ue/ios/ios-add-context.png`).
    private var anchoredAddContextPopover: some View {
        ZStack(alignment: .bottom) {
            Group {
                if showHomeBackdrop {
                    VStack {
                        Spacer()
                        Text(store.homeAddContextBackdropGreetingText)
                            .font(.system(size: 30, weight: .bold))
                            .multilineTextAlignment(.center)
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.32))
                            .padding(.bottom, 120)
                        Spacer()
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                } else {
                    Color.black.opacity(0.45).ignoresSafeArea()
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                dismissSheet()
            }

            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Add Context", "添加上下文"))
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .padding(.horizontal, 18)
                        .padding(.top, 16)
                        .padding(.bottom, 8)

                    if let onPickPhotos {
                        popoverCategoryRow(icon: "photo.on.rectangle.angled", title: lang.t("Photos", "相册"), trailingLabel: nil, testId: "ctx-menu-photos") {
                            onPickPhotos()
                        }
                    }
                    popoverCategoryRow(icon: "paperclip", title: lang.t("Files", "文件"), trailingLabel: nil, testId: "ctx-menu-files") {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .files
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "folder", title: lang.t("Folder", "文件夹"), trailingLabel: nil, testId: "ctx-menu-folder") {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .folder
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "at", title: lang.t("Mentions", "引用"), trailingLabel: nil, testId: "ctx-menu-mentions") {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .mentions
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "slash.circle", title: lang.t("Actions", "快捷指令"), trailingLabel: nil, testId: "ctx-menu-actions") {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            activeCategoryFilter = .actions
                            isExpandedToPicker = true
                        }
                    }
                    popoverCategoryRow(icon: "externaldrive", title: lang.t("Drive", "云端硬盘"), trailingLabel: lang.t("Set up", "去配置"), testId: "ctx-menu-drive") {
                        dismissSheet()
                        store.openGlobalCustomizations()
                    }
                }
                .padding(.bottom, 10)
                .frame(width: 274)
                .antigravityLiquidGlassPopover(cornerRadius: 24)
                .padding(.leading, 14)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("add-context-popover")

                if showHomeBackdrop {
                    dockedBackdropComposerBar(
                        highlightPermissions: false,
                        highlightAdd: true,
                        draftText: nil,
                        language: lang
                    )
                    .padding(.horizontal, 14)
                    .padding(.bottom, 10)
                }
            }
        }
        .background((showHomeBackdrop ? AntigravityTheme.canvasObsidian : Color.clear).ignoresSafeArea())
    }

    private func popoverCategoryRow(
        icon: String,
        title: String,
        trailingLabel: String?,
        testId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textBody)
                    .frame(width: 22)
                Text(title)
                    .font(.system(size: 16.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                Spacer()
                if let trailingLabel {
                    Text(trailingLabel)
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .padding(.horizontal, 18)
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    private var verificationMultiSelectPickerBody: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Spacer(minLength: 18)
            }

            VStack(spacing: 0) {
                if !isPresentedAsNativeSheet {
                    Capsule()
                        .fill(AntigravityTheme.sheetHandle)
                        .frame(width: 38, height: 5)
                        .padding(.top, 10)
                        .padding(.bottom, 6)
                }

                // Header Bar
                ZStack {
                    Text(lang.t("Add Context", "添加上下文"))
                        .font(.system(size: 17.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)

                    HStack {
                        Spacer()
                        AntigravityGlassIconButton(
                            systemImage: "xmark",
                            diameter: 36,
                            iconSize: 13.5,
                            iconWeight: .semibold,
                            iconTint: AntigravityTheme.inkReading,
                            accessibilityLabel: lang.t("Close", "关闭"),
                            accessibilityIdentifier: "btn-close-add-context"
                        ) {
                            dismissSheet()
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, isPresentedAsNativeSheet ? 16 : 0)

                // Liquid Glass Capsule Search Bar
                AntigravityLiquidGlassSearchField(
                    text: $searchQuery,
                    placeholder: lang.t("Search files, folders, skills...", "搜索文件、文件夹、技能..."),
                    inputAccessibilityIdentifier: "context-search-input",
                    clearAccessibilityLabel: lang.t("Clear search", "清除搜索内容")
                )
                .padding(.horizontal, 16)
                .padding(.top, 10)

                // 5 Category Tiles
                HStack(spacing: 8) {
                    ForEach(CategoryTile.allCases) { tile in
                        let isSelected = activeCategoryFilter == tile
                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                activeCategoryFilter = (activeCategoryFilter == tile) ? nil : tile
                            }
                        } label: {
                            VStack(spacing: 6) {
                                Image(systemName: tile.iconName)
                                    .font(.system(size: 18, weight: .medium))
                                    .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkReading)
                                Text(tile.localizedTitle(for: lang))
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkLabel)
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, minHeight: 62)
                            .background(
                                isSelected ? AntigravityTheme.surfaceSheetSelectionWash : Color.clear,
                                in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                            )
                            .antigravityGlassSheetCard(cornerRadius: 16)
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .strokeBorder(
                                        isSelected ? AntigravityTheme.accentPeriwinkle : Color.clear,
                                        lineWidth: isSelected ? 1.5 : 0
                                    )
                            )
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                        .accessibilityIdentifier(tile.testId)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)

                // Grouped Sections ScrollView
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        ForEach(["FILES & FOLDERS", "MENTIONS", "ACTIONS & SKILLS"], id: \.self) { sectionTitle in
                            let rows = filteredVerificationRows(in: sectionTitle)
                            if !rows.isEmpty {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text(localizedSectionTitle(sectionTitle))
                                        .font(.system(size: 11.5, weight: .semibold))
                                        .tracking(0.6)
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .padding(.horizontal, 4)

                                    VStack(spacing: 0) {
                                        ForEach(Array(rows.enumerated()), id: \.element.id) { idx, row in
                                            contextRowButton(row)
                                            if idx < rows.count - 1 {
                                                Divider()
                                                    .overlay(AntigravityTheme.subtleDivider)
                                                    .padding(.leading, 44)
                                            }
                                        }
                                    }
                                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                                    .antigravityGlassSheetCard(cornerRadius: 18)
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                }
                .antigravitySoftVerticalScrollEdges()

                // Sticky Bottom Footer
                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                HStack {
                    Text(lang.t("\(selectedItemIds.count) selected", "已选 \(selectedItemIds.count) 项"))
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    Spacer()

                    Button {
                        AntigravityHaptics.lightImpact()
                        commitVerificationSelection()
                    } label: {
                        Text(lang.t("Add to message", "添加到消息"))
                            .font(.system(size: 15.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .padding(.horizontal, 24)
                            .frame(minHeight: 46)
                            .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .accessibilityIdentifier("btn-add-to-message")
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 12)
            }
            .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.surfaceSheet)
            .clipShape(
                RoundedRectangle(
                    cornerRadius: isPresentedAsNativeSheet ? 0 : 28,
                    style: .continuous
                )
            )
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
        .background(isPresentedAsNativeSheet ? Color.clear : AntigravityTheme.canvasObsidian)
        .sensoryFeedback(.selection, trigger: selectedItemIds.count)
    }

    private func contextRowButton(_ row: ContextRowSpec) -> some View {
        let isSelected = selectedItemIds.contains(row.id)
        return Button {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                if isSelected {
                    selectedItemIds.remove(row.id)
                } else {
                    selectedItemIds.insert(row.id)
                }
            }
        } label: {
            HStack(spacing: 12) {
                if row.category == .files || row.category == .folder {
                    AntigravityFileIconView(
                        path: row.subtitle.isEmpty ? row.title : row.subtitle,
                        isDirectory: row.category == .folder,
                        size: 22
                    )
                } else {
                    Image(systemName: row.iconName)
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 22)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(row.title)
                        .font(
                            row.isMonospacedTitle
                                ? .system(size: 14.5, weight: .medium, design: .monospaced)
                                : .system(size: 15, weight: .medium)
                        )
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(row.subtitle)
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer()

                if isSelected {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 24, height: 24)
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    }
                } else if row.usesPlusAffordance {
                    Image(systemName: "plus")
                        .font(.system(size: 16, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 24, height: 24)
                } else {
                    Circle()
                        .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                        .frame(width: 24, height: 24)
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 54)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(row.testId)
    }

    private func commitVerificationSelection() {
        let labels = verificationRows
            .filter { selectedItemIds.contains($0.id) }
            .map { row in
                row.category == .files ? "@\(row.title)" : row.title
            }
        if selectedItemIds.contains("ratelimit.go") {
            store.attachFileMention("internal/middleware/ratelimit.go")
        }
        onAddLabels?(labels)
        dismissSheet()
    }

    private func dismissSheet() {
        if let onDismiss {
            onDismiss()
        } else {
            store.currentRoute = .chatAndComposer
        }
    }
}
