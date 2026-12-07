import SwiftUI
import AntigravityData

/// State `UE05_CREATE_PROJECT`: Simplified, Antigravity-Web-aligned Create New Project sheet.
///
/// Device targeting rules:
/// - 0 online desktop hosts -> never shows a fake "MacBook Pro"; selects Cloud if available,
///   otherwise displays an explicit offline notice and disables submission.
/// - 1 online desktop host  -> shows the actual device hostname and selects it by default
///   (unless opened while scoped to Cloud).
/// - N online desktop hosts -> defaults to one online host (honoring active scope) and lets
///   the user switch between online hosts or Cloud.
///
/// Form fields dynamically adapt to the selected runtime:
/// - Cloud mode: Project Name + optional Resource attachment (GitHub or Google Drive).
/// - Desktop mode: Folder path + Project Name on the selected online device (zero cloud clutter).
public struct CreateProjectSheetView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var onDismiss: (() -> Void)?

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct GitHubRepoRowModel: Identifiable {
        let id: String
        let fullName: String
        let metadata: String
        let defaultSlug: String
        let accessibilityId: String
    }

    @State private var runsOn: ProjectRuntimeTarget
    @State private var selectedHostId: String?
    @State private var sourceKind: ProjectSourceKind
    @State private var repoSearchQuery: String = ""
    @State private var selectedRepoId: String
    @State private var projectName: String
    @State private var lastAutoFilledName: String = ""
    @State private var localFolderPath: String = ""
    @State private var showFolderPicker: Bool = false
    @State private var driveFolderURL: String = ""

    private let verificationRepositories: [GitHubRepoRowModel] = [
        GitHubRepoRowModel(
            id: "acme/ledger-svc",
            fullName: "acme/ledger-svc",
            metadata: "Private · Go · updated 2h ago",
            defaultSlug: "ledger-svc",
            accessibilityId: "repo-row-ledger-svc"
        ),
        GitHubRepoRowModel(
            id: "acme/web-console",
            fullName: "acme/web-console",
            metadata: "Private · TypeScript · updated 1d ago",
            defaultSlug: "web-console",
            accessibilityId: "repo-row-web-console"
        ),
        GitHubRepoRowModel(
            id: "acme/design-tokens",
            fullName: "acme/design-tokens",
            metadata: "Public · updated 5d ago",
            defaultSlug: "design-tokens",
            accessibilityId: "repo-row-design-tokens"
        )
    ]

    private var targetResolution: NewProjectTargetResolution {
        store.resolveNewProjectTargets()
    }

    private var selectedOnlineHost: NewProjectOnlineHost? {
        if let selectedHostId,
           let match = targetResolution.onlineHosts.first(where: { $0.instanceId == selectedHostId }) {
            return match
        }
        return targetResolution.defaultHost ?? targetResolution.onlineHosts.first
    }

    private var effectiveRunsOn: ProjectRuntimeTarget? {
        guard targetResolution.hasAnyAvailableTarget else { return nil }
        if runsOn == .cloud {
            return targetResolution.isCloudAvailable ? .cloud : .macBookPro
        }
        if !targetResolution.onlineHosts.isEmpty {
            return .macBookPro
        }
        return targetResolution.isCloudAvailable ? .cloud : nil
    }

    private var repositories: [GitHubRepoRowModel] {
        guard !store.isVerificationMode else { return verificationRepositories }
        return store.availableGitHubRepos.map { repo in
            let slug = repo.fullName.split(separator: "/").last.map(String.init) ?? repo.fullName
            return GitHubRepoRowModel(
                id: repo.id,
                fullName: repo.fullName,
                metadata: repo.visibilityLabel,
                defaultSlug: slug,
                accessibilityId: "repo-row-\(slug)"
            )
        }
    }

    private var derivedNameFromFolderPath: String {
        let trimmed = localFolderPath
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/\\"))
        guard !trimmed.isEmpty else { return "" }
        let normalized = trimmed.replacingOccurrences(of: "\\", with: "/")
        return normalized.split(separator: "/").last.map(String.init) ?? ""
    }

    private var effectiveSubmittedName: String {
        let trimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        if effectiveRunsOn == .macBookPro {
            return derivedNameFromFolderPath
        }
        return ""
    }

    private var canSubmit: Bool {
        guard targetResolution.hasAnyAvailableTarget else { return false }
        if store.isVerificationMode { return true }
        return !effectiveSubmittedName.isEmpty
    }

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.onDismiss = onDismiss
        let resolution = store.resolveNewProjectTargets()
        let initialRuntime = resolution.defaultRuntime ?? .cloud
        self._runsOn = State(initialValue: initialRuntime)
        self._selectedHostId = State(initialValue: resolution.defaultHost?.instanceId)

        self._sourceKind = State(initialValue: .noResource)
        self._selectedRepoId = State(initialValue: "")
        if store.isVerificationMode {
            self._projectName = State(initialValue: "ledger-svc")
            self._lastAutoFilledName = State(initialValue: "ledger-svc")
        } else {
            self._projectName = State(initialValue: "")
        }
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                VStack(spacing: 0) {
                    headerBar
                        .padding(.top, 16)
                        .padding(.bottom, 6)

                    ScrollView(.vertical, showsIndicators: false) {
                        formContent
                            .padding(.horizontal, 16)
                            .padding(.top, 6)
                            .padding(.bottom, 24)
                    }
                    .antigravitySoftVerticalScrollEdges()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
            } else {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.canvasObsidian.ignoresSafeArea()
                    AntigravityTheme.scrimOverlay.ignoresSafeArea()

                    VStack(spacing: 0) {
                        Capsule()
                            .fill(AntigravityTheme.sheetHandle)
                            .frame(width: 38, height: 5)
                            .padding(.top, 9)

                        headerBar

                        ScrollView(.vertical, showsIndicators: false) {
                            formContent
                                .padding(.horizontal, 16)
                                .padding(.top, 6)
                                .padding(.bottom, 20)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .background(
                        UnevenRoundedRectangle(
                            topLeadingRadius: 28,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: 28,
                            style: .continuous
                        )
                        .fill(AntigravityTheme.surfaceSheet)
                    )
                    .overlay(
                        UnevenRoundedRectangle(
                            topLeadingRadius: 28,
                            bottomLeadingRadius: 0,
                            bottomTrailingRadius: 0,
                            topTrailingRadius: 28,
                            style: .continuous
                        )
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                    .padding(.top, 14)
                }
                .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            }
        }
        .onChange(of: targetResolution) { _, updated in
            reconcileSelection(with: updated)
        }
        .onChange(of: selectedHostId) { oldValue, newValue in
            if oldValue != nil && oldValue != newValue {
                localFolderPath = ""
                let curName = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                if !lastAutoFilledName.isEmpty && curName == lastAutoFilledName {
                    projectName = ""
                    lastAutoFilledName = ""
                }
            }
        }
        .sheet(isPresented: $showFolderPicker) {
            RemoteFolderPickerSheetView(
                store: store,
                targetHostId: selectedOnlineHost?.instanceId,
                targetHostName: selectedOnlineHost?.displayName ?? lang.t("Desktop", "桌面设备"),
                initialPath: localFolderPath,
                onSelectFolder: { pickedPath in
                    localFolderPath = pickedPath
                    let derived = RemoteFolderPathUtils.basename(of: pickedPath)
                    let currentTrimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !derived.isEmpty && derived != "/" && (currentTrimmed.isEmpty || currentTrimmed == lastAutoFilledName) {
                        projectName = derived
                        lastAutoFilledName = derived
                    }
                    showFolderPicker = false
                },
                onDismiss: {
                    showFolderPicker = false
                }
            )
            .antigravityAdaptiveSheet(detents: [.large], cornerRadius: 28, dragIndicator: .visible)
        }
    }

    private var formContent: some View {
        VStack(alignment: .leading, spacing: 14) {
            runsOnSection

            if let activeTarget = effectiveRunsOn {
                if activeTarget == .cloud {
                    VStack(alignment: .leading, spacing: 14) {
                        projectNameCard
                        cloudResourcesSection
                    }
                    .transition(.opacity)
                } else {
                    desktopWorkspaceCard
                        .transition(.opacity)
                }
            }

            submitButton
        }
        .animation(AntigravityMotion.disclosure(reduceMotion: reduceMotion), value: effectiveRunsOn)
    }

    private func reconcileSelection(with resolution: NewProjectTargetResolution) {
        if let selectedHostId,
           !resolution.onlineHosts.contains(where: { $0.instanceId == selectedHostId }) {
            self.selectedHostId = resolution.defaultHost?.instanceId
        } else if selectedHostId == nil {
            self.selectedHostId = resolution.defaultHost?.instanceId
        }

        if runsOn == .macBookPro && resolution.onlineHosts.isEmpty && resolution.isCloudAvailable {
            runsOn = .cloud
        } else if runsOn == .cloud && !resolution.isCloudAvailable && !resolution.onlineHosts.isEmpty {
            runsOn = .macBookPro
        }
    }

    // MARK: - 1. Header Bar (Cancel / New Project)

    private var headerBar: some View {
        ZStack {
            Text(lang.t("New Project", "新建项目"))
                .font(.system(size: 17.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.textPrimary)

            HStack {
                if isPresentedAsNativeSheet {
                    AntigravityGlassCapsuleButton(
                        title: lang.t("Cancel", "取消"),
                        foregroundColor: AntigravityTheme.textSecondary,
                        accessibilityIdentifier: "btn-cancel-project"
                    ) {
                        onDismiss?()
                    }
                } else {
                    Button {
                        onDismiss?()
                    } label: {
                        Text(lang.t("Cancel", "取消"))
                            .font(.system(size: 16.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .frame(minWidth: 64, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-cancel-project")
                }

                Spacer()
            }
        }
        .padding(.horizontal, 16)
    }

    // MARK: - 2. RUNS ON (Online Devices & Cloud)

    private var runsOnSection: some View {
        let resolution = targetResolution
        let activeTarget = effectiveRunsOn

        return VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("RUNS ON", "运行环境"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            if !resolution.hasAnyAvailableTarget {
                offlineUnavailableCard
            } else if resolution.onlineHosts.isEmpty {
                // 0 online desktop hosts + Cloud online -> show Cloud directly, never a fake device name
                HStack(spacing: 8) {
                    Image(systemName: "cloud")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Cloud", "云端"))
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Spacer()
                    HStack(spacing: 5) {
                        Circle()
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 7, height: 7)
                        Text(lang.t("Online", "在线"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                }
                .padding(.horizontal, 14)
                .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                .background(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(AntigravityTheme.surfaceSheetGroup)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .accessibilityIdentifier("seg-runs-on-cloud")

                Text(lang.t(
                    "No desktop devices are online. This project will run in Antigravity Cloud.",
                    "当前没有在线的桌面设备，该项目将在云端运行。"
                ))
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            } else {
                // 1+ online desktop hosts: explicit side-by-side radio option cards
                HStack(spacing: 10) {
                    desktopRuntimeCard(
                        resolution: resolution,
                        isSelected: activeTarget == .macBookPro
                    )
                    if resolution.isCloudAvailable {
                        cloudRuntimeCard(isSelected: activeTarget == .cloud)
                    }
                }
            }
        }
    }

    private func runtimeOptionCardContent(
        icon: String,
        title: String,
        subtitle: String,
        statusDotColor: Color? = nil,
        isSelected: Bool
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.accentPeriwinkle
                            : AntigravityTheme.textSecondary
                    )
                Text(title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .lineLimit(1)
                Spacer(minLength: 4)
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 17, weight: isSelected ? .semibold : .regular))
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.accentPeriwinkle
                            : AntigravityTheme.textMuted.opacity(0.65)
                    )
                    .accessibilityHidden(true)
            }

            HStack(spacing: 5) {
                if let statusDotColor {
                    Circle()
                        .fill(statusDotColor)
                        .frame(width: 6.5, height: 6.5)
                        .accessibilityHidden(true)
                }
                Text(subtitle)
                    .font(.system(size: 12.5, weight: .medium))
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.textBody
                            : AntigravityTheme.textSecondary
                    )
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
        }
        .padding(.horizontal, 13)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(
                    isSelected
                        ? AntigravityTheme.surfaceSelectionTint
                        : AntigravityTheme.surfaceSheetGroup
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(
                    isSelected
                        ? AntigravityTheme.accentPeriwinkle
                        : (colorScheme == .light
                            ? Color.black.opacity(0.13)
                            : AntigravityTheme.glassHairline),
                    lineWidth: isSelected ? 1.5 : 1
                )
        )
        .shadow(
            color: (!isSelected && colorScheme == .light) ? Color.black.opacity(0.04) : Color.clear,
            radius: 3,
            x: 0,
            y: 1
        )
        .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    @ViewBuilder
    private func desktopRuntimeCard(
        resolution: NewProjectTargetResolution,
        isSelected: Bool
    ) -> some View {
        let subtitle: String = if resolution.canSwitchLocalHosts {
            lang.t(
                "\(resolution.onlineHosts.count) online",
                "\(resolution.onlineHosts.count) 台在线"
            )
        } else {
            selectedOnlineHost?.displayName ?? lang.t("Desktop", "桌面设备")
        }

        let cardBody = runtimeOptionCardContent(
            icon: "laptopcomputer",
            title: lang.t("Desktop", "桌面设备"),
            subtitle: subtitle,
            statusDotColor: AntigravityTheme.statusDone,
            isSelected: isSelected
        )

        if resolution.canSwitchLocalHosts && isSelected {
            Menu {
                ForEach(resolution.onlineHosts) { host in
                    Button {
                        AntigravityHaptics.selection()
                        selectedHostId = host.instanceId
                        runsOn = .macBookPro
                    } label: {
                        if host.instanceId == selectedOnlineHost?.instanceId {
                            Label(host.displayName, systemImage: "checkmark")
                        } else {
                            Text(host.displayName)
                        }
                    }
                    .accessibilityIdentifier("host-option-\(host.instanceId)")
                }
            } label: {
                cardBody
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.92))
            .accessibilityIdentifier("seg-runs-on-local")
            .accessibilityAddTraits(.isSelected)
        } else {
            Button {
                guard !isSelected else { return }
                AntigravityHaptics.selection()
                withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                    runsOn = .macBookPro
                    if selectedHostId == nil {
                        selectedHostId = resolution.defaultHost?.instanceId
                    }
                }
            } label: {
                cardBody
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.92))
            .accessibilityIdentifier("seg-runs-on-local")
            .accessibilityAddTraits(isSelected ? .isSelected : [])
        }
    }

    private func cloudRuntimeCard(isSelected: Bool) -> some View {
        Button {
            guard !isSelected else { return }
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                runsOn = .cloud
            }
        } label: {
            runtimeOptionCardContent(
                icon: "cloud",
                title: lang.t("Cloud", "云端"),
                subtitle: lang.t("Always online", "随时在线"),
                isSelected: isSelected
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.92))
        .accessibilityIdentifier("seg-runs-on-cloud")
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private var offlineUnavailableCard: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "wifi.slash")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(AntigravityTheme.statusError)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
                Text(lang.t("No online devices or Cloud connection", "暂无在线设备或云端连接"))
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                Text(lang.t(
                    "Connect a desktop device or sign in to Antigravity Cloud before creating a project.",
                    "请先连接一台在线桌面设备，或登录 Antigravity 云端后再创建项目。"
                ))
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.surfaceSheetGroup)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .accessibilityIdentifier("banner-no-online-targets")
    }

    // MARK: - 3A. Cloud Mode: Project Name + Optional Resources

    private var projectNameCard: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(lang.t("PROJECT NAME", "项目名称"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            HStack {
                TextField(lang.t("Enter project name", "输入项目名称"), text: $projectName)
                    .font(.system(size: 15.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .accessibilityIdentifier("input-project-name")
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSheetGroup)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
        }
    }

    private var cloudResourcesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(lang.t("RESOURCES · OPTIONAL", "资源 · 可选"))
                    .font(.system(size: 11.5, weight: .semibold))
                    .tracking(0.8)
                    .foregroundStyle(AntigravityTheme.textMuted)
                Spacer()
                if sourceKind != .noResource {
                    Button {
                        sourceKind = .noResource
                        selectedRepoId = ""
                        driveFolderURL = ""
                    } label: {
                        Text(lang.t("Clear", "清除"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-clear-resource")
                }
            }

            HStack(spacing: 10) {
                resourceOptionCard(
                    kind: .githubRepo,
                    title: lang.t("GitHub", "GitHub"),
                    symbol: "arrow.triangle.branch",
                    accessibilityId: "source-card-github"
                )
                resourceOptionCard(
                    kind: .driveFolder,
                    title: lang.t("Google Drive", "Google Drive"),
                    symbol: "folder",
                    accessibilityId: "source-card-drive"
                )
            }

            if sourceKind == .githubRepo {
                cloudGitHubPicker
            } else if sourceKind == .driveFolder {
                cloudDriveURLField
            }

            Text(lang.t(
                "Connected resources are mounted in your cloud environment. You can skip this and add resources later.",
                "关联的资源将挂载到云端环境中，也可以直接留空跳过。"
            ))
            .font(.system(size: 12.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func resourceOptionCard(
        kind: ProjectSourceKind,
        title: String,
        symbol: String,
        accessibilityId: String
    ) -> some View {
        let isSelected = (sourceKind == kind)
        return Button {
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                if isSelected {
                    sourceKind = .noResource
                } else {
                    sourceKind = kind
                }
            }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: symbol)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.textSecondary)
                Text(title)
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 16, weight: isSelected ? .semibold : .regular))
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.accentPeriwinkle
                            : AntigravityTheme.textMuted.opacity(0.65)
                    )
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, 13)
            .frame(maxWidth: .infinity, minHeight: 48)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(
                        isSelected
                            ? AntigravityTheme.surfaceSelectionTint
                            : AntigravityTheme.surfaceSheetGroup
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(
                        isSelected
                            ? AntigravityTheme.accentPeriwinkle
                            : (colorScheme == .light
                                ? Color.black.opacity(0.13)
                                : AntigravityTheme.glassHairline),
                        lineWidth: isSelected ? 1.5 : 1
                    )
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.92))
        .accessibilityIdentifier(accessibilityId)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    @ViewBuilder
    private var cloudGitHubPicker: some View {
        if repositories.isEmpty {
            HStack(spacing: 10) {
                Text(lang.t("No GitHub repositories connected.", "暂未连接 GitHub 仓库。"))
                    .font(.system(size: 13.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                Spacer()
                if let url = URL(string: "https://github.com/settings/installations") {
                    Link(lang.t("Configure", "去配置"), destination: url)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSheetGroup)
            )
        } else {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 9) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textMuted)
                    TextField(lang.t("Search repositories", "搜索仓库"), text: $repoSearchQuery)
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .tint(AntigravityTheme.accentPeriwinkle)
                }
                .padding(.horizontal, 13)
                .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                .background(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(AntigravityTheme.surfaceSheetGroup)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .accessibilityIdentifier("repo-search-input")

                let normalizedRepoQuery = repoSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                let visibleRepos = repositories.filter { repo in
                    normalizedRepoQuery.isEmpty || repo.fullName.lowercased().contains(normalizedRepoQuery)
                }

                LazyVStack(spacing: 0) {
                    if visibleRepos.isEmpty {
                        Text(lang.t("No matching repositories", "没有匹配的仓库"))
                            .font(.system(size: 13.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .padding(.horizontal, 14)
                            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                    } else {
                        ForEach(Array(visibleRepos.enumerated()), id: \.element.id) { index, repo in
                            let isSelected = (selectedRepoId == repo.id)
                            Button {
                                if isSelected {
                                    selectedRepoId = ""
                                } else {
                                    selectedRepoId = repo.id
                                    let currentTrimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                                    if currentTrimmed.isEmpty || currentTrimmed == lastAutoFilledName {
                                        projectName = repo.defaultSlug
                                        lastAutoFilledName = repo.defaultSlug
                                    }
                                }
                            } label: {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(repo.fullName)
                                            .font(.system(size: 14.5, weight: .medium, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.textPrimary)
                                        Text(repo.metadata)
                                            .font(.system(size: 12.5, weight: .regular))
                                            .foregroundStyle(AntigravityTheme.textSecondary)
                                    }
                                    Spacer()
                                    if isSelected {
                                        Image(systemName: "checkmark")
                                            .font(.system(size: 13.5, weight: .bold))
                                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    }
                                }
                                .padding(.horizontal, 14)
                                .frame(minHeight: 50)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier(repo.accessibilityId)

                            if index < visibleRepos.count - 1 {
                                Divider()
                                    .overlay(AntigravityTheme.subtleDivider)
                            }
                        }
                    }
                }
                .background(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(AntigravityTheme.surfaceSheetGroup)
                )

                if let url = URL(string: "https://github.com/settings/installations") {
                    Link(lang.t("Missing a repo? Configure on GitHub", "找不到仓库？前往 GitHub 配置"), destination: url)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.leading, 2)
                }
            }
        }
    }

    private var cloudDriveURLField: some View {
        HStack {
            TextField(
                lang.t("Google Drive folder link", "粘贴 Google Drive 文件夹链接"),
                text: $driveFolderURL
            )
            .font(.system(size: 14.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.textPrimary)
            .tint(AntigravityTheme.accentPeriwinkle)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            .accessibilityIdentifier("input-drive-url")
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 48)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.surfaceSheetGroup)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    // MARK: - 3B. Desktop Mode: Remote Folder Picker + Project Name (Zero Cloud Clutter)

    private var desktopWorkspaceCard: some View {
        let hostName = selectedOnlineHost?.displayName ?? lang.t("Desktop", "桌面设备")
        let trimmedFolder = localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)
        return VStack(alignment: .leading, spacing: 7) {
            Text(lang.t("WORKSPACE", "本地工作区"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            VStack(spacing: 0) {
                if targetResolution.canSwitchLocalHosts {
                    Menu {
                        ForEach(targetResolution.onlineHosts) { host in
                            Button {
                                AntigravityHaptics.selection()
                                selectedHostId = host.instanceId
                                runsOn = .macBookPro
                            } label: {
                                if host.instanceId == selectedOnlineHost?.instanceId {
                                    Label(host.displayName, systemImage: "checkmark")
                                } else {
                                    Text(host.displayName)
                                }
                            }
                            .accessibilityIdentifier("host-option-\(host.instanceId)")
                        }
                    } label: {
                        HStack(spacing: 8) {
                            Text(lang.t("Device", "设备"))
                                .font(.system(size: 15, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Spacer()
                            HStack(spacing: 6) {
                                Circle()
                                    .fill(AntigravityTheme.statusDone)
                                    .frame(width: 7, height: 7)
                                Text(hostName)
                                    .font(.system(size: 14.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 48)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-switch-desktop-host")

                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)
                }

                Button {
                    AntigravityHaptics.selection()
                    showFolderPicker = true
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: trimmedFolder.isEmpty ? "folder.badge.plus" : "folder.fill")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(
                                trimmedFolder.isEmpty
                                    ? lang.t("Choose folder on \(hostName)", "在 \(hostName) 上选择目录")
                                    : RemoteFolderPathUtils.basename(of: trimmedFolder)
                            )
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .lineLimit(1)
                            .truncationMode(.middle)

                            Text(
                                trimmedFolder.isEmpty
                                    ? lang.t("Browse directories or create a new folder", "浏览远程目录或新建文件夹")
                                    : trimmedFolder
                            )
                            .font(.system(size: 12.5, weight: .regular, design: trimmedFolder.isEmpty ? .default : .monospaced))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .lineLimit(1)
                            .truncationMode(.head)
                        }
                        Spacer(minLength: 6)
                        Text(lang.t("Browse", "浏览"))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceSelectionTint)
                            )
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textMuted)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-browse-folder")

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                HStack(spacing: 8) {
                    TextField(
                        lang.t("/path/to/folder on \(hostName)", "\(hostName) 上的目录绝对路径"),
                        text: $localFolderPath
                    )
                    .font(.system(size: 13.5, weight: .regular, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .accessibilityIdentifier("input-local-folder-path")

                    if !trimmedFolder.isEmpty {
                        Button {
                            localFolderPath = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 15))
                                .foregroundStyle(AntigravityTheme.textMuted)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Clear folder path", "清除目录路径"))
                        .accessibilityIdentifier("btn-clear-local-folder-path")
                    }
                }
                .padding(.horizontal, 14)
                .frame(minHeight: 44)

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                HStack(spacing: 10) {
                    Text(lang.t("Name", "名称"))
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Spacer()
                    TextField(
                        derivedNameFromFolderPath.isEmpty
                            ? lang.t("Project name", "项目名称")
                            : derivedNameFromFolderPath,
                        text: $projectName
                    )
                    .font(.system(size: 14.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textBody)
                    .multilineTextAlignment(.trailing)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .accessibilityIdentifier("input-project-name")
                }
                .padding(.horizontal, 14)
                .frame(minHeight: 48)
            }
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSheetGroup)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
        }
    }

    // MARK: - 4. Submit CTA

    private var submitButton: some View {
        Button {
            guard let activeTarget = effectiveRunsOn else { return }
            if !store.isVerificationMode {
                let isCloud = (activeTarget == .cloud)
                let chosenRepo = (isCloud && sourceKind == .githubRepo)
                    ? store.availableGitHubRepos.first(where: { $0.id == selectedRepoId })
                    : nil
                let trimmedDrive = driveFolderURL.trimmingCharacters(in: .whitespacesAndNewlines)
                let driveLinks = (isCloud && sourceKind == .driveFolder && !trimmedDrive.isEmpty)
                    ? [trimmedDrive]
                    : []
                _ = store.createNewProject(
                    name: effectiveSubmittedName,
                    runtime: activeTarget,
                    source: isCloud ? sourceKind : .noResource,
                    selectedRepo: chosenRepo,
                    branchWorktree: "",
                    targetHostId: isCloud ? nil : selectedOnlineHost?.instanceId,
                    targetHostName: isCloud ? nil : selectedOnlineHost?.displayName,
                    localFolderPath: isCloud ? "" : localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines),
                    driveResourceLinks: driveLinks
                )
            }
            onDismiss?()
        } label: {
            Text(lang.t("Create Project", "创建项目"))
                .font(.system(size: 16.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(
                    Capsule()
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(canSubmit ? 1.0 : 0.42))
                )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.98, pressedOpacity: 0.90))
        .disabled(!canSubmit)
        .padding(.top, 4)
        .accessibilityIdentifier("btn-submit-create-project")
    }
}
