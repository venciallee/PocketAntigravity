import SwiftUI
import AntigravityData

/// State `UE09_MODEL_AND_MODE`: Official Model Picker sheet (`docs/ue/ios/ios-model.png`).
/// Per official Google Antigravity 2.x docs, Planning/Fast mode cards are removed (planning is `/plan`).
/// Displays `Orchestrator` (`Neon plans · Hydrogen executes`), `Gemini 4 Neon` `[New]` with 4-level
/// thinking segmented control (`Low` / `Medium` / `High` / `Extra High`), primary models,
/// expandable `More models`, and `Five Hour Limit Remaining` / `Weekly Limit Remaining` quota bars.
public struct ModelAndModeSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var onSelectConfiguration: ((String, String, String) -> Void)?
    public var onDismiss: (() -> Void)?

    public static let sheetSurfaceColor = AntigravityTheme.surfaceSheet

    @Environment(\.openURL) private var openURL

    @State private var showMoreModels: Bool = false
    @State private var showUsagePage: Bool = false
    @State private var selectedLockedModelForNotice: CascadeModelConfig? = nil

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false,
        onSelectConfiguration: ((String, String, String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.onSelectConfiguration = onSelectConfiguration
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isLivePairedMode: Bool {
        store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var catalogModels: [CascadeModelConfig] {
        store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
    }

    private var orchestratorModels: [CascadeModelConfig] {
        catalogModels.filter { $0.isOrchestrator && !$0.isDisabled }
    }

    private var activeOrchestrator: CascadeModelConfig? {
        orchestratorModels.first(where: { $0.containsModelId(store.selectedModelConfig.modelId) })
            ?? orchestratorModels.first
    }

    private var partitionedModels: (primary: [CascadeModelConfig], extra: [CascadeModelConfig]) {
        CascadeModelConfig.partitionPrimaryAndExtraModels(catalogModels)
    }

    private var primaryModels: [CascadeModelConfig] {
        partitionedModels.primary
    }

    private var extraModels: [CascadeModelConfig] {
        partitionedModels.extra
    }

    private var disabledModels: [CascadeModelConfig] {
        CascadeModelConfig.disabledModels(catalogModels)
    }

    private var refreshTaskKey: String {
        "\(store.hasPairedBackend)-\(store.isLiveBackendConnected)-\(store.isCloudOnline)-\(store.activeHost.instanceId)"
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                sheetInnerContent
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                    .background(Self.sheetSurfaceColor.ignoresSafeArea())
            } else {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.canvasObsidian.ignoresSafeArea()
                        .contentShape(Rectangle())
                        .onTapGesture { applyAndDismiss() }

                    sheetInnerContent
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .background(
                            UnevenRoundedRectangle(
                                topLeadingRadius: 28,
                                bottomLeadingRadius: 0,
                                bottomTrailingRadius: 0,
                                topTrailingRadius: 28,
                                style: .continuous
                            )
                            .fill(Self.sheetSurfaceColor)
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
                        .padding(.top, 118)
                        .ignoresSafeArea(edges: .bottom)
                }
            }
        }
        .sensoryFeedback(.selection, trigger: store.selectedModelConfig.modelId)
        .sensoryFeedback(.selection, trigger: store.selectedModelConfig.effort)
        .onAppear {
            revealExtraModelsIfSelected()
        }
        .task(id: refreshTaskKey) {
            if isLivePairedMode {
                await store.refreshModelCatalog()
                revealExtraModelsIfSelected()
            }
        }
        .sheet(item: $selectedLockedModelForNotice) { lockedModel in
            thirdPartySubscriptionSheet(for: lockedModel)
                .presentationDetents([.medium])
                .presentationDragIndicator(.visible)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-picker-sheet")
    }

    // MARK: - Sheet Inner Content

    private var sheetInnerContent: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Capsule()
                    .fill(AntigravityTheme.sheetHandle)
                    .frame(width: 38, height: 4.5)
                    .padding(.top, 10)
            }

            // Header: leading `< Model` (on Usage page) or live Refresh (on Model page), centered title, trailing blue `Done`
            ZStack {
                Text(showUsagePage ? lang.t("Usage", "用量") : lang.t("Model", "模型"))
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)

                HStack {
                    if showUsagePage {
                        Button {
                            withAnimation(.spring(duration: 0.26, bounce: 0.0)) {
                                showUsagePage = false
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "chevron.left")
                                    .font(.system(size: 14.5, weight: .semibold))
                                Text(lang.t("Model", "模型"))
                                    .font(.system(size: 16, weight: .medium))
                            }
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .frame(minHeight: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-usage-back")
                    } else if isLivePairedMode {
                        Button {
                            Task {
                                await store.refreshModelCatalog(forceRefresh: true)
                                revealExtraModelsIfSelected()
                            }
                        } label: {
                            Group {
                                if store.isRefreshingModels {
                                    ProgressView()
                                        .controlSize(.small)
                                        .tint(AntigravityTheme.accentPeriwinkle)
                                } else {
                                    Image(systemName: "arrow.clockwise")
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                }
                            }
                            .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(store.isRefreshingModels)
                        .accessibilityLabel(lang.t("Refresh models", "刷新模型列表"))
                        .accessibilityIdentifier("btn-refresh-models")
                    }

                    Spacer()

                    Button {
                        applyAndDismiss()
                    } label: {
                        Text(lang.t("Done", "完成"))
                            .font(.system(size: 16.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .frame(minWidth: 52, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .trailing)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-model-done")
                }
            }
            .padding(.horizontal, 18)
            .padding(.top, isPresentedAsNativeSheet ? 10 : 6)
            .padding(.bottom, 6)

            if showUsagePage {
                ScrollView(.vertical, showsIndicators: false) {
                    usageDetailPage
                        .padding(.horizontal, 16)
                        .padding(.top, 10)
                        .padding(.bottom, 28)
                }
                .scrollBounceBehavior(.basedOnSize)
                .transition(.asymmetric(
                    insertion: .move(edge: .trailing).combined(with: .opacity),
                    removal: .move(edge: .trailing).combined(with: .opacity)
                ))
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 18) {
                        if isLivePairedMode && !store.hasLiveModelCatalog {
                            liveCatalogSyncBanner
                        }
                        groupedModelCard
                        if !disabledModels.isEmpty {
                            disabledModelsCard
                        }
                        quotaLimitsFooter
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 28)
                }
                .scrollBounceBehavior(.basedOnSize)
                .transition(.asymmetric(
                    insertion: .move(edge: .leading).combined(with: .opacity),
                    removal: .move(edge: .leading).combined(with: .opacity)
                ))
            }
        }
    }

    private var liveCatalogSyncBanner: some View {
        HStack(spacing: 10) {
            if store.isRefreshingModels || store.isConnectingToBackend {
                ProgressView()
                    .controlSize(.small)
                    .tint(AntigravityTheme.accentPeriwinkle)
                Text(lang.t("Syncing your account's model list...", "正在同步当前账号的模型列表…"))
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            } else {
                Image(systemName: "arrow.triangle.2.circlepath")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(lang.t("Showing default catalog · Connect a host and tap Refresh to sync account models", "当前为默认列表 · 连接在线主机后点击刷新以同步账号模型"))
                    .font(.system(size: 12.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Spacer(minLength: 4)
        }
        .padding(.horizontal, 13)
        .padding(.vertical, 10)
        .background(AntigravityTheme.surfaceElevated.opacity(0.72))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityIdentifier("model-sync-status-banner")
    }

    // MARK: - Single Grouped Model Card (`ios-model.png`)

    private var groupedModelCard: some View {
        let isOrchSelected = store.selectedModelConfig.isOrchestrator
        let primaries = primaryModels
        let extras = extraModels

        return VStack(spacing: 0) {
            // Row 0: Orchestrator (with inline planner selector when selected and multiple presets exist)
            if let orch = activeOrchestrator {
                VStack(alignment: .leading, spacing: 12) {
                    Button {
                        withAnimation(.easeOut(duration: 0.18)) {
                            selectModelOption(orch)
                        }
                    } label: {
                        HStack(spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(lang.t("Orchestrator", "编排器"))
                                    .font(.system(size: 16.5, weight: isOrchSelected ? .semibold : .medium))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Text(orch.orchestratorSubtitle)
                                    .font(.system(size: 13.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                            Spacer()
                            if isOrchSelected {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            } else {
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("model-row-orchestrator")

                    if isOrchSelected && orchestratorModels.count > 1 {
                        HStack(spacing: 4) {
                            ForEach(orchestratorModels, id: \.modelId) { preset in
                                let isPresetSelected = preset.containsModelId(store.selectedModelConfig.modelId)
                                Button {
                                    selectModelOption(preset)
                                } label: {
                                    Text(preset.shortOrchestratorRoleLabel)
                                        .font(.system(size: 13.5, weight: isPresetSelected ? .semibold : .regular))
                                        .foregroundStyle(isPresetSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.85)
                                        .frame(maxWidth: .infinity, minHeight: 34)
                                        .background(
                                            Group {
                                                if isPresetSelected {
                                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                        .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                        .overlay(
                                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                                        )
                                                }
                                            }
                                        )
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("orchestrator-chip-\(preset.shortOrchestratorRoleLabel.lowercased())")
                            }
                        }
                        .padding(4)
                        .background(
                            RoundedRectangle(cornerRadius: 13, style: .continuous)
                                .fill(AntigravityTheme.surfaceObsidian)
                        )
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, isOrchSelected && orchestratorModels.count > 1 ? 14 : 13)
                .background(isOrchSelected ? AntigravityTheme.surfaceSelectionTint : Color.clear)

                if !primaries.isEmpty {
                    Divider().overlay(AntigravityTheme.subtleDivider)
                }
            }

            // Primary Models (one clean row per model family; effort selector expands only for the selected model)
            ForEach(Array(primaries.enumerated()), id: \.element.modelId) { idx, model in
                modelRowView(model)
                if idx < primaries.count - 1 {
                    Divider().overlay(AntigravityTheme.subtleDivider)
                }
            }

            if showMoreModels && !extras.isEmpty {
                ForEach(extras, id: \.modelId) { extra in
                    Divider().overlay(AntigravityTheme.subtleDivider)
                    modelRowView(extra)
                }
            }

            if !extras.isEmpty {
                Divider().overlay(AntigravityTheme.subtleDivider)

                // More models expandable footer row
                Button {
                    withAnimation(.easeOut(duration: 0.18)) {
                        showMoreModels.toggle()
                    }
                } label: {
                    HStack {
                        Text(showMoreModels ? lang.t("Fewer models", "收起更多模型") : lang.t("More models", "更多模型"))
                            .font(.system(size: 16, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                        Image(systemName: showMoreModels ? "chevron.up" : "chevron.right")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-more-models")
            }
        }
        .background(AntigravityTheme.surfaceSheetGroup)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    @ViewBuilder
    private func modelRowView(_ model: CascadeModelConfig) -> some View {
        let isSelected = model.containsModelId(store.selectedModelConfig.modelId)
        let cleanName = model.canonicalDisplayName
        let supportsEfforts = model.supportsEffortAdjustment
        let nonNewStatusTag: String? = {
            guard let tag = model.badgeTitle,
                  !tag.isEmpty,
                  tag.caseInsensitiveCompare("New") != .orderedSame else {
                return nil
            }
            return tag
        }()

        VStack(alignment: .leading, spacing: 12) {
            Button {
                withAnimation(.easeOut(duration: 0.18)) {
                    selectModelOption(model)
                }
            } label: {
                HStack(spacing: 8) {
                    Text(cleanName)
                        .font(.system(size: 16.5, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    if model.isNewBadge && !model.isDisabled {
                        Text(lang.t("New", "新"))
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 2.5)
                            .background(
                                RoundedRectangle(cornerRadius: 7, style: .continuous)
                                    .fill(AntigravityTheme.accentPeriwinkle.opacity(0.16))
                            )
                    } else if let statusTag = nonNewStatusTag {
                        Text(statusTag)
                            .font(.system(size: 11.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(
                                RoundedRectangle(cornerRadius: 7, style: .continuous)
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                    }

                    Spacer()

                    if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: 14.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(Self.accessibilityId(for: model))

            // Step 2: Inline Thinking Effort selector showing ONLY the selected model's supported tiers
            if isSelected && supportsEfforts {
                HStack(spacing: 4) {
                    ForEach(model.supportedEfforts, id: \.self) { effort in
                        let isEffortSelected = (store.selectedModelConfig.effort == effort)
                        Button {
                            selectEffortOption(effort)
                        } label: {
                            Text(effortDisplayLabel(effort))
                                .font(.system(size: 13.5, weight: isEffortSelected ? .semibold : .regular))
                                .foregroundStyle(isEffortSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                                .frame(maxWidth: .infinity, minHeight: 36)
                                .background(
                                    Group {
                                        if isEffortSelected {
                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                                )
                                        }
                                    }
                                )
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("effort-chip-\(effort.rawValue.lowercased())")
                    }
                }
                .padding(4)
                .background(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(AntigravityTheme.surfaceObsidian)
                )
            }
        }
        .padding(.horizontal, 18)
        .padding(.vertical, isSelected && supportsEfforts ? 15 : 14)
        .background(isSelected ? AntigravityTheme.surfaceSelectionTint : Color.clear)
    }

    private func effortDisplayLabel(_ level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Medium", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Extra High", "极高")
        }
    }

    // MARK: - Unavailable Models & Third-Party Info Sheet

    private var disabledModelsCard: some View {
        let locked = disabledModels

        return VStack(alignment: .leading, spacing: 0) {
            Text(OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language: lang))
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 16)
                .padding(.top, 14)
                .padding(.bottom, 10)

            Divider().overlay(AntigravityTheme.subtleDivider)

            ForEach(Array(locked.enumerated()), id: \.element.modelId) { idx, model in
                HStack(spacing: 10) {
                    Image(systemName: "lock.fill")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)

                    Text(model.canonicalDisplayName)
                        .font(.system(size: 15.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)

                    Text(model.resolvedDisabledBadge(language: lang))
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2.5)
                        .background(
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(AntigravityTheme.surfaceElevated)
                        )

                    Spacer()

                    Button {
                        selectedLockedModelForNotice = model
                    } label: {
                        Image(systemName: "info.circle")
                            .font(.system(size: 15, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 30, height: 30)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Why unavailable", "查看不可用说明"))
                    .accessibilityIdentifier("btn-disabled-model-info-\(model.modelId)")
                }
                .padding(.leading, 16)
                .padding(.trailing, 10)
                .padding(.vertical, 10)
                .contentShape(Rectangle())
                .onTapGesture {
                    selectedLockedModelForNotice = model
                }
                .accessibilityIdentifier("model-row-disabled-\(model.modelId)")

                if idx < locked.count - 1 {
                    Divider().overlay(AntigravityTheme.subtleDivider)
                }
            }
        }
        .background(AntigravityTheme.surfaceSheetGroup)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("disabled-models-section")
    }

    private func thirdPartySubscriptionSheet(for lockedModel: CascadeModelConfig) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 10) {
                Image(systemName: "info.circle.fill")
                    .font(.system(size: 26))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(lockedModel.canonicalDisplayName)
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(lockedModel.resolvedDisabledBadge(language: lang))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                Spacer()
                Button {
                    selectedLockedModelForNotice = nil
                } label: {
                    Text(lang.t("Close", "关闭"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
                .buttonStyle(.plain)
            }

            Text(OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: lang))
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceSheetGroup)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )

            VStack(spacing: 10) {
                Button {
                    if let url = OfficialGoogleSubscriptionLinks.iosGoogleOneAppStoreURL {
                        openURL(url)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "arrow.up.right.square.fill")
                        Text(lang.t("Get Google One on App Store", "前往 App Store 下载 Google One"))
                            .font(.system(size: 15, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.canvasObsidian)
                    .frame(maxWidth: .infinity, minHeight: 46)
                    .background(AntigravityTheme.accentPeriwinkle)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-sheet-google-one")

                Button {
                    if let url = OfficialGoogleSubscriptionLinks.iosGoogleAppStoreURL {
                        openURL(url)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "arrow.up.right.square")
                        Text(lang.t("Get Google App on App Store", "前往 App Store 下载 Google"))
                            .font(.system(size: 15, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(maxWidth: .infinity, minHeight: 46)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-sheet-google-app")

                Button {
                    selectedLockedModelForNotice = nil
                    Task {
                        await store.refreshModelCatalog(forceRefresh: true)
                    }
                } label: {
                    Text(lang.t("Already subscribed? Refresh models", "已购买？刷新模型列表"))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(maxWidth: .infinity, minHeight: 40)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-sheet-refresh-models")
            }

            Spacer(minLength: 0)
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(Self.sheetSurfaceColor.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("third-party-subscription-sheet")
    }

    // MARK: - Dual Quota Progress Bars (`Five Hour Limit Remaining` / `Weekly Limit Remaining`)

    private var quotaLimitsFooter: some View {
        let fiveHourPct = max(0, min(100, store.usageQuota.geminiFiveHourPercent))
        let weeklyPct = max(0, min(100, store.usageQuota.geminiWeeklyPercent))

        return VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 7) {
                HStack {
                    Text(lang.t("Five Hour Limit Remaining", "5 小时剩余额度"))
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer()
                    Button {
                        withAnimation(.spring(duration: 0.26, bounce: 0.0)) {
                            showUsagePage = true
                        }
                        if isLivePairedMode {
                            Task {
                                await store.refreshModelCatalog()
                            }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Text(lang.t("View Usage", "查看用量"))
                                .font(.system(size: 13.5, weight: .semibold))
                            Image(systemName: "chevron.right")
                                .font(.system(size: 10.5, weight: .bold))
                        }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-view-usage")
                }

                quotaProgressBar(fraction: Double(fiveHourPct) / 100.0)
            }

            VStack(alignment: .leading, spacing: 7) {
                HStack {
                    Text(lang.t("Weekly Limit Remaining", "每周剩余额度"))
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer()
                }

                quotaProgressBar(fraction: Double(weeklyPct) / 100.0)
            }

            if isLivePairedMode, let plan = store.accountPlanDisplayName, !plan.isEmpty {
                HStack {
                    Text(lang.t("\(plan) Quota", "\(plan) 额度"))
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Spacer()
                }
                .padding(.top, 2)
            }
        }
        .padding(.horizontal, 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-quota-card")
    }

    // MARK: - In-Sheet `Usage` Sub-Page (Dual-Pool Circular Quota Rings)

    private var usageDetailPage: some View {
        let quota = store.usageQuota
        let resolvedPlanName = store.accountPlanDisplayName ?? quota.planDisplayName

        return VStack(alignment: .leading, spacing: 16) {
            usagePoolCard(
                title: lang.t("Gemini Models", "Gemini 模型"),
                weeklyPercent: quota.geminiWeeklyPercent,
                weeklyFraction: quota.geminiWeeklyRemaining,
                weeklyResetText: quota.resolvedGeminiWeeklyResetText(for: lang),
                fiveHourPercent: quota.geminiFiveHourPercent,
                fiveHourFraction: quota.geminiFiveHourRemaining,
                fiveHourResetText: quota.resolvedGeminiFiveHourResetText(for: lang),
                idPrefix: "usage-gemini"
            )

            usagePoolCard(
                title: lang.t("Claude and GPT models", "Claude 与 GPT 模型"),
                weeklyPercent: quota.partnerWeeklyPercent,
                weeklyFraction: quota.partnerWeeklyRemaining,
                weeklyResetText: quota.resolvedPartnerWeeklyResetText(for: lang),
                fiveHourPercent: quota.partnerFiveHourPercent,
                fiveHourFraction: quota.partnerFiveHourRemaining,
                fiveHourResetText: quota.resolvedPartnerFiveHourResetText(for: lang),
                idPrefix: "usage-partner"
            )

            HStack {
                Text(lang.t("Plan: \(resolvedPlanName)", "套餐：\(resolvedPlanName)"))
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                Spacer()
                if isLivePairedMode {
                    Button {
                        Task {
                            await store.refreshModelCatalog(forceRefresh: true)
                        }
                    } label: {
                        HStack(spacing: 5) {
                            if store.isRefreshingModels {
                                ProgressView()
                                    .controlSize(.mini)
                                    .tint(AntigravityTheme.accentPeriwinkle)
                            } else {
                                Image(systemName: "arrow.clockwise")
                                    .font(.system(size: 12, weight: .semibold))
                            }
                            Text(lang.t("Refresh", "刷新"))
                                .font(.system(size: 13, weight: .medium))
                        }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                    .buttonStyle(.plain)
                    .disabled(store.isRefreshingModels)
                    .accessibilityIdentifier("btn-usage-refresh")
                }
            }
            .padding(.horizontal, 6)
            .padding(.top, 2)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-page")
    }

    private func usagePoolCard(
        title: String,
        weeklyPercent: Int,
        weeklyFraction: Double,
        weeklyResetText: String?,
        fiveHourPercent: Int,
        fiveHourFraction: Double,
        fiveHourResetText: String?,
        idPrefix: String
    ) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(.system(size: 15.5, weight: .bold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(.horizontal, 18)
                .padding(.top, 16)
                .padding(.bottom, 12)

            Divider().overlay(AntigravityTheme.subtleDivider)

            usageLimitRow(
                label: lang.t("Weekly limit", "每周额度"),
                resetText: weeklyResetText,
                percent: weeklyPercent,
                fraction: weeklyFraction,
                accessibilityId: "\(idPrefix)-weekly"
            )

            Divider()
                .overlay(AntigravityTheme.subtleDivider)
                .padding(.leading, 18)

            usageLimitRow(
                label: lang.t("5h limit", "5 小时额度"),
                resetText: fiveHourResetText,
                percent: fiveHourPercent,
                fraction: fiveHourFraction,
                accessibilityId: "\(idPrefix)-5h"
            )
        }
        .background(AntigravityTheme.surfaceSheetGroup)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }

    private func usageLimitRow(
        label: String,
        resetText: String?,
        percent: Int,
        fraction: Double,
        accessibilityId: String
    ) -> some View {
        let clampedPct = max(0, min(100, percent))
        return HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(label)
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                if let resetText, !resetText.isEmpty {
                    Text(resetText)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: 10) {
                Text(lang.t("\(clampedPct)% left", "剩余 \(clampedPct)%"))
                    .font(.system(size: 14.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)

                QuotaCircularProgressRing(fraction: fraction, size: 24, lineWidth: 2.8)
            }
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 14)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(accessibilityId)
    }

    private func quotaProgressBar(fraction: Double) -> some View {
        GeometryReader { geo in
            let width = max(0, geo.size.width * min(1, max(0, fraction)))
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(AntigravityTheme.surfaceElevated)
                Capsule()
                    .fill(AntigravityTheme.accentPeriwinkle)
                    .frame(width: width)
            }
        }
        .frame(height: 5)
    }

    // MARK: - Actions

    private func revealExtraModelsIfSelected() {
        if extraModels.contains(where: { $0.containsModelId(store.selectedModelConfig.modelId) }) {
            showMoreModels = true
        }
    }

    private func selectModelOption(_ option: CascadeModelConfig) {
        store.selectModel(option)
        onSelectConfiguration?(
            store.selectedModelConfig.mode.rawValue,
            store.selectedModelConfig.displayName,
            store.selectedModelConfig.agentPersona
        )
    }

    private func selectEffortOption(_ effort: ThinkingEffortLevel) {
        store.selectThinkingEffort(effort)
        onSelectConfiguration?(
            store.selectedModelConfig.mode.rawValue,
            store.selectedModelConfig.displayName,
            store.selectedModelConfig.agentPersona
        )
    }

    private func applyAndDismiss() {
        onSelectConfiguration?(
            store.selectedModelConfig.mode.rawValue,
            store.selectedModelConfig.displayName,
            store.selectedModelConfig.agentPersona
        )
        if let onDismiss {
            onDismiss()
        } else {
            store.presentedSheet = nil
            store.currentRoute = .chatAndComposer
        }
    }

    private static func accessibilityId(for option: CascadeModelConfig) -> String {
        let lower = option.canonicalDisplayName.lowercased()
        if lower.contains("gemini 4 neon") { return "model-row-gemini-4-neon" }
        if lower.contains("gemini 4 carbon") { return "model-row-gemini-4-carbon" }
        if lower.contains("opus") { return "model-row-claude-opus" }
        if lower.contains("3.8 flash") { return "model-row-gemini-flash" }
        return "model-row-\(option.modelId)"
    }
}

/// Circular progress ring rendered inside the Model sheet's `Usage` sub-page (`87% left ◯`).
public struct QuotaCircularProgressRing: View {
    public var fraction: Double
    public var size: CGFloat
    public var lineWidth: CGFloat

    public init(fraction: Double, size: CGFloat = 24, lineWidth: CGFloat = 2.8) {
        self.fraction = min(1.0, max(0.0, fraction))
        self.size = size
        self.lineWidth = lineWidth
    }

    private var strokeColor: Color {
        if fraction < 0.15 { return AntigravityTheme.statusError }
        if fraction < 0.30 { return AntigravityTheme.statusWaiting }
        return AntigravityTheme.statusDone
    }

    public var body: some View {
        ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: lineWidth)
            if fraction > 0 {
                Circle()
                    .trim(from: 0, to: CGFloat(fraction))
                    .stroke(
                        strokeColor,
                        style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
