import SwiftUI
import AntigravityData

/// Native iOS Remote Folder Picker sheet for `CreateProjectSheetView` (`UE05`).
///
/// Mirrors Antigravity Browser's `InteractiveFolderPicker` (`GetLocalUserInfo` -> `ReadDir` ->
/// `StatUri` -> `CreateDirectory`) while staying simple, tactile, and safe on mobile:
/// - Starts at the selected desktop host's home directory (falling back to `/`).
/// - Tap breadcrumbs or `..` to navigate up; tap any subfolder to enter it.
/// - Create a new folder inside the current directory via `+` (`CreateDirectory`).
/// - Optional manual path jump validated with `StatUri` (with offer to create missing folders),
///   which also acts as a graceful fallback if an older host does not support `ReadDir`.
public struct RemoteFolderPickerSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var targetHostId: String?
    public var targetHostName: String
    public var initialPath: String
    public var onSelectFolder: (String) -> Void
    public var onDismiss: () -> Void

    private var lang: AppLanguage { store.appearancePreferences.language }

    @State private var currentPath: String = ""
    @State private var entries: [RemoteDirectoryEntry] = []
    @State private var isLoading: Bool = true
    @State private var errorMessage: String? = nil
    @State private var isReadDirUnsupported: Bool = false
    @State private var showHiddenFolders: Bool = false

    @State private var isEditingPathManually: Bool = false
    @State private var manualPathInput: String = ""
    @State private var isResolvingManualPath: Bool = false

    @State private var showCreateFolderAlert: Bool = false
    @State private var newFolderNameInput: String = ""
    @State private var createFolderError: String? = nil
    @State private var isCreatingFolder: Bool = false

    @State private var pendingMissingPathToCreate: String? = nil

    public init(
        store: AntigravitySessionStore,
        targetHostId: String?,
        targetHostName: String,
        initialPath: String = "",
        onSelectFolder: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.targetHostId = targetHostId
        self.targetHostName = targetHostName
        self.initialPath = initialPath
        self.onSelectFolder = onSelectFolder
        self.onDismiss = onDismiss
    }

    private var visibleEntries: [RemoteDirectoryEntry] {
        showHiddenFolders ? entries : entries.filter { !$0.isHidden }
    }

    private var hiddenCount: Int {
        entries.filter(\.isHidden).count
    }

    private var parentPath: String? {
        guard !currentPath.isEmpty else { return nil }
        return RemoteFolderPathUtils.parentPath(of: currentPath)
    }

    private var currentFolderDisplayName: String {
        guard !currentPath.isEmpty else { return "/" }
        return RemoteFolderPathUtils.basename(of: currentPath)
    }

    private var breadcrumbs: [RemotePathBreadcrumb] {
        guard !currentPath.isEmpty else { return [] }
        return RemoteFolderPathUtils.breadcrumbs(for: currentPath)
    }

    public var body: some View {
        VStack(spacing: 0) {
            headerBar
                .padding(.top, 16)
                .padding(.bottom, 10)

            pathAndToolbarSection
                .padding(.horizontal, 16)
                .padding(.bottom, 10)

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            directoryContentArea
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            bottomConfirmBar
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .task {
            await loadInitialDirectory()
        }
        .alert(
            lang.t("New Folder", "新建文件夹"),
            isPresented: $showCreateFolderAlert
        ) {
            TextField(
                lang.t("Folder name", "文件夹名称"),
                text: $newFolderNameInput
            )
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                newFolderNameInput = ""
                createFolderError = nil
            }
            Button(lang.t("Create", "创建")) {
                let candidate = newFolderNameInput.trimmingCharacters(in: .whitespacesAndNewlines)
                Task {
                    await createSubfolder(named: candidate)
                }
            }
        } message: {
            Text(
                lang.t(
                    "Create a new folder inside \(currentPath.isEmpty ? "/" : currentPath).",
                    "将在 \(currentPath.isEmpty ? "/" : currentPath) 下创建新文件夹。"
                )
            )
        }
        .alert(
            lang.t("Create Folder?", "创建该目录？"),
            isPresented: Binding(
                get: { pendingMissingPathToCreate != nil },
                set: { if !$0 { pendingMissingPathToCreate = nil } }
            )
        ) {
            Button(lang.t("Cancel", "取消"), role: .cancel) {
                pendingMissingPathToCreate = nil
            }
            Button(lang.t("Create & Select", "创建并选择")) {
                if let path = pendingMissingPathToCreate {
                    pendingMissingPathToCreate = nil
                    Task {
                        await createAndSelectPath(path)
                    }
                }
            }
        } message: {
            if let path = pendingMissingPathToCreate {
                let name = RemoteFolderPathUtils.basename(of: path)
                Text(
                    lang.t(
                        "The folder \"\(name)\" does not exist at \(path). Create it now?",
                        "目录「\(name)」不存在（\(path)），是否立即创建？"
                    )
                )
            }
        }
    }

    // MARK: - Header Bar

    private var headerBar: some View {
        ZStack {
            VStack(spacing: 2) {
                Text(lang.t("Choose Folder", "选择目录"))
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                HStack(spacing: 5) {
                    Circle()
                        .fill(AntigravityTheme.statusDone)
                        .frame(width: 6.5, height: 6.5)
                    Text(targetHostName.isEmpty ? lang.t("Desktop", "桌面设备") : targetHostName)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                }
            }

            HStack {
                AntigravityGlassCapsuleButton(
                    title: lang.t("Cancel", "取消"),
                    foregroundColor: AntigravityTheme.textSecondary,
                    accessibilityIdentifier: "btn-cancel-folder-picker"
                ) {
                    onDismiss()
                }

                Spacer()

                Button {
                    newFolderNameInput = ""
                    createFolderError = nil
                    showCreateFolderAlert = true
                } label: {
                    Image(systemName: "folder.badge.plus")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(
                            (currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder)
                                ? AntigravityTheme.textMuted
                                : AntigravityTheme.accentPeriwinkle
                        )
                        .frame(width: 40, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(currentPath.isEmpty || isReadDirUnsupported || isCreatingFolder)
                .accessibilityLabel(lang.t("New folder", "新建文件夹"))
                .accessibilityIdentifier("btn-new-folder")
            }
        }
        .padding(.horizontal, 16)
    }

    // MARK: - Breadcrumbs & Manual Path Bar

    private var pathAndToolbarSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            if isEditingPathManually {
                HStack(spacing: 8) {
                    TextField(
                        lang.t("/path/to/folder", "输入目录绝对路径"),
                        text: $manualPathInput
                    )
                    .font(.system(size: 14, weight: .regular, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .submitLabel(.go)
                    .onSubmit {
                        Task { await navigateOrValidateManualPath() }
                    }
                    .accessibilityIdentifier("input-folder-picker-manual-path")

                    Button {
                        Task { await navigateOrValidateManualPath() }
                    } label: {
                        if isResolvingManualPath {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Text(lang.t("Go", "前往"))
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                    }
                    .buttonStyle(.plain)
                    .disabled(manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isResolvingManualPath)
                    .accessibilityIdentifier("btn-folder-picker-go")

                    if !isReadDirUnsupported {
                        Button {
                            isEditingPathManually = false
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 15))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 12)
                .frame(minHeight: 42)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(AntigravityTheme.surfaceSheetGroup)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.6), lineWidth: 1)
                )
            } else {
                HStack(spacing: 8) {
                    ScrollViewReader { proxy in
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 4) {
                                ForEach(Array(breadcrumbs.enumerated()), id: \.element.id) { idx, crumb in
                                    if idx > 0 {
                                        Image(systemName: "chevron.right")
                                            .font(.system(size: 10, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.textMuted)
                                    }
                                    let isLast = idx == breadcrumbs.count - 1
                                    Button {
                                        guard !isLast else { return }
                                        AntigravityHaptics.selection()
                                        Task { await loadDirectory(path: crumb.path) }
                                    } label: {
                                        Text(crumb.label)
                                            .font(.system(size: 13.5, weight: isLast ? .semibold : .medium, design: .monospaced))
                                            .foregroundStyle(isLast ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 5)
                                            .background(
                                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                                    .fill(isLast ? AntigravityTheme.surfaceActiveTabSlot : AntigravityTheme.surfaceSheetGroup)
                                            )
                                    }
                                    .buttonStyle(.plain)
                                    .id(crumb.id)
                                    .accessibilityIdentifier("breadcrumb-\(idx)")
                                }
                            }
                            .padding(.vertical, 2)
                        }
                        .onChange(of: currentPath) { _, newValue in
                            if let lastId = RemoteFolderPathUtils.breadcrumbs(for: newValue).last?.id {
                                withAnimation(.easeOut(duration: 0.2)) {
                                    proxy.scrollTo(lastId, anchor: .trailing)
                                }
                            }
                        }
                    }

                    Button {
                        manualPathInput = currentPath
                        isEditingPathManually = true
                    } label: {
                        Image(systemName: "pencil")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .frame(width: 32, height: 32)
                            .background(
                                RoundedRectangle(cornerRadius: 9, style: .continuous)
                                    .fill(AntigravityTheme.surfaceSheetGroup)
                            )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Enter path manually", "手动输入路径"))
                    .accessibilityIdentifier("btn-manual-path-toggle")

                    Button {
                        AntigravityHaptics.selection()
                        showHiddenFolders.toggle()
                    } label: {
                        Image(systemName: showHiddenFolders ? "eye" : "eye.slash")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(showHiddenFolders ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.textSecondary)
                            .frame(width: 32, height: 32)
                            .background(
                                RoundedRectangle(cornerRadius: 9, style: .continuous)
                                    .fill(showHiddenFolders ? AntigravityTheme.surfaceSelectionTint : AntigravityTheme.surfaceSheetGroup)
                            )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Toggle hidden folders", "显示或隐藏隐藏目录"))
                    .accessibilityIdentifier("btn-toggle-hidden-folders")
                }
            }

            if let createFolderError {
                Text(createFolderError)
                    .font(.system(size: 12.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.statusError)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("folder-picker-inline-error")
            }
        }
    }

    // MARK: - Directory List Area

    @ViewBuilder
    private var directoryContentArea: some View {
        if isLoading {
            VStack(spacing: 12) {
                ProgressView()
                    .controlSize(.regular)
                Text(lang.t("Loading folders…", "正在读取目录…"))
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if let errorMessage {
            VStack(spacing: 14) {
                Image(systemName: isReadDirUnsupported ? "folder.badge.questionmark" : "exclamationmark.triangle")
                    .font(.system(size: 28, weight: .medium))
                    .foregroundStyle(isReadDirUnsupported ? AntigravityTheme.textSecondary : AntigravityTheme.statusError)
                Text(errorMessage)
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)

                HStack(spacing: 10) {
                    if !isReadDirUnsupported {
                        Button {
                            Task { await loadDirectory(path: currentPath.isEmpty ? "/" : currentPath) }
                        } label: {
                            Text(lang.t("Retry", "重试"))
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                .padding(.horizontal, 16)
                                .frame(minHeight: 38)
                                .background(
                                    Capsule()
                                        .fill(AntigravityTheme.surfaceSheetGroup)
                                )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-retry-folder-picker")
                    }

                    if !isEditingPathManually {
                        Button {
                            manualPathInput = currentPath
                            isEditingPathManually = true
                        } label: {
                            Text(lang.t("Enter path manually", "手动输入路径"))
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                                .padding(.horizontal, 16)
                                .frame(minHeight: 38)
                                .background(
                                    Capsule()
                                        .fill(AntigravityTheme.surfaceSheetGroup)
                                )
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .accessibilityIdentifier("folder-picker-error-state")
        } else {
            ScrollView(.vertical, showsIndicators: true) {
                LazyVStack(spacing: 0) {
                    if let parent = parentPath {
                        Button {
                            AntigravityHaptics.selection()
                            Task { await loadDirectory(path: parent) }
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "arrow.up.left")
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .frame(width: 24)
                                Text("..")
                                    .font(.system(size: 15, weight: .medium, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                Text(lang.t("Parent folder", "上一级目录"))
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textMuted)
                                Spacer()
                            }
                            .padding(.horizontal, 16)
                            .frame(minHeight: 48)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("row-parent-folder")

                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.leading, 52)
                    }

                    if visibleEntries.isEmpty {
                        VStack(spacing: 10) {
                            Image(systemName: "folder")
                                .font(.system(size: 26, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Text(lang.t("No subfolders in this directory", "此目录下没有子文件夹"))
                                .font(.system(size: 14, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                            if hiddenCount > 0 && !showHiddenFolders {
                                Button {
                                    AntigravityHaptics.selection()
                                    showHiddenFolders = true
                                } label: {
                                    Text(
                                        lang.t(
                                            "Show \(hiddenCount) hidden folder(s)",
                                            "显示 \(hiddenCount) 个隐藏目录"
                                        )
                                    )
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 44)
                        .accessibilityIdentifier("folder-picker-empty-state")
                    } else {
                        ForEach(Array(visibleEntries.enumerated()), id: \.element.id) { index, entry in
                            Button {
                                AntigravityHaptics.selection()
                                Task { await loadDirectory(path: entry.path) }
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: entry.isHidden ? "folder.fill" : "folder.fill")
                                        .font(.system(size: 17, weight: .regular))
                                        .foregroundStyle(
                                            entry.isHidden
                                                ? AntigravityTheme.textMuted
                                                : AntigravityTheme.accentPeriwinkle
                                        )
                                        .frame(width: 24)
                                    Text(entry.name)
                                        .font(.system(size: 15.5, weight: .regular))
                                        .foregroundStyle(
                                            entry.isHidden
                                                ? AntigravityTheme.textSecondary
                                                : AntigravityTheme.textPrimary
                                        )
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.textMuted)
                                }
                                .padding(.horizontal, 16)
                                .frame(minHeight: 48)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("folder-row-\(entry.name)")

                            if index < visibleEntries.count - 1 {
                                Divider()
                                    .overlay(AntigravityTheme.subtleDivider)
                                    .padding(.leading, 52)
                            }
                        }
                    }
                }
                .padding(.bottom, 16)
            }
            .antigravitySoftVerticalScrollEdges()
        }
    }

    // MARK: - Sticky Bottom Confirm Bar

    private var bottomConfirmBar: some View {
        let canConfirmCurrent = !currentPath.isEmpty && !isLoading && errorMessage == nil
        let manualTrimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let canConfirmManual = isEditingPathManually && !manualTrimmed.isEmpty && !isResolvingManualPath
        let enabled = canConfirmCurrent || canConfirmManual

        return VStack(spacing: 8) {
            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            VStack(alignment: .leading, spacing: 8) {
                Text(
                    isEditingPathManually && !manualTrimmed.isEmpty
                        ? manualTrimmed
                        : (currentPath.isEmpty ? "/" : currentPath)
                )
                .font(.system(size: 12.5, weight: .regular, design: .monospaced))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .lineLimit(1)
                .truncationMode(.head)

                Button {
                    if isEditingPathManually && !manualTrimmed.isEmpty && manualTrimmed != currentPath {
                        Task { await confirmManualPath(manualTrimmed) }
                    } else if !currentPath.isEmpty {
                        AntigravityHaptics.selection()
                        onSelectFolder(currentPath)
                    }
                } label: {
                    Text(
                        lang.t(
                            "Select \"\(currentFolderDisplayName)\"",
                            "选择「\(currentFolderDisplayName)」"
                        )
                    )
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.accentPeriwinkle.opacity(enabled ? 1.0 : 0.42))
                    )
                }
                .buttonStyle(.plain)
                .disabled(!enabled)
                .accessibilityIdentifier("btn-confirm-select-folder")
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 14)
        }
    }

    // MARK: - Async Directory Operations

    @MainActor
    private func loadInitialDirectory() async {
        isLoading = true
        errorMessage = nil
        isReadDirUnsupported = false
        createFolderError = nil

        let trimmedInitial = initialPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let startPath: String
        if !trimmedInitial.isEmpty {
            startPath = RemoteFolderPathUtils.normalizeDisplayPath(trimmedInitial)
        } else {
            do {
                startPath = try await store.fetchRemoteHomeDirectory(targetHostId: targetHostId)
            } catch {
                startPath = "/"
            }
        }
        await loadDirectory(path: startPath)
    }

    @MainActor
    private func loadDirectory(path: String) async {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        currentPath = normalized
        manualPathInput = normalized
        isLoading = true
        errorMessage = nil
        createFolderError = nil

        do {
            let loaded = try await store.readRemoteDirectory(path: normalized, targetHostId: targetHostId)
            entries = loaded
            isReadDirUnsupported = false
            isLoading = false
        } catch {
            entries = []
            isLoading = false
            if isUnsupportedCapabilityError(error) {
                isReadDirUnsupported = true
                isEditingPathManually = true
                errorMessage = lang.t(
                    "Folder browsing is not supported on this host version. Enter a folder path manually above.",
                    "当前桌面主机版本暂不支持目录浏览，请在上方手动输入目录路径。"
                )
            } else {
                errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            }
        }
    }

    @MainActor
    private func navigateOrValidateManualPath() async {
        let trimmed = manualPathInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if isReadDirUnsupported {
            onSelectFolder(RemoteFolderPathUtils.normalizeDisplayPath(trimmed))
            return
        }
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(trimmed)
        isResolvingManualPath = true
        createFolderError = nil
        defer { isResolvingManualPath = false }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    isEditingPathManually = false
                    await loadDirectory(path: stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path).",
                        "该路径已存在同名文件：\(stat.path)。"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            // Fall back to direct ReadDir attempt if StatUri isn't implemented
            isEditingPathManually = false
            await loadDirectory(path: normalized)
        }
    }

    @MainActor
    private func confirmManualPath(_ rawPath: String) async {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(rawPath)
        if isReadDirUnsupported {
            onSelectFolder(normalized)
            return
        }
        isResolvingManualPath = true
        createFolderError = nil
        defer { isResolvingManualPath = false }

        do {
            let stat = try await store.resolveRemotePathStat(path: normalized, targetHostId: targetHostId)
            if stat.exists {
                if stat.isDirectory {
                    onSelectFolder(stat.path)
                } else {
                    createFolderError = lang.t(
                        "A file already exists at \(stat.path).",
                        "该路径已存在同名文件：\(stat.path)。"
                    )
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    @MainActor
    private func createSubfolder(named rawName: String) async {
        if let validationError = RemoteFolderPathUtils.validateFolderName(rawName) {
            createFolderError = validationError
            return
        }
        let targetPath = RemoteFolderPathUtils.joinChildPath(
            parent: currentPath.isEmpty ? "/" : currentPath,
            childName: rawName
        )
        isCreatingFolder = true
        createFolderError = nil
        defer { isCreatingFolder = false }

        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.selection()
            await loadDirectory(path: created)
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    @MainActor
    private func createAndSelectPath(_ targetPath: String) async {
        isCreatingFolder = true
        createFolderError = nil
        defer { isCreatingFolder = false }

        do {
            let created = try await store.createRemoteDirectory(path: targetPath, targetHostId: targetHostId)
            AntigravityHaptics.selection()
            onSelectFolder(created)
        } catch {
            createFolderError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    private func isUnsupportedCapabilityError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(code, body) = error {
            return ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body)
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("unimplemented")
            || lower.contains("unknown method")
            || lower.contains("method not found")
            || lower.contains("not supported")
    }
}
