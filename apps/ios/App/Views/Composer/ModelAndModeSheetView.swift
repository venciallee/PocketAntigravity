import SwiftUI
import AntigravityData

/// State `UE09_MODEL_AND_MODE`: Official Model Picker sheet (`docs/ue/ios/ios-model.png`).
/// Per official Google Antigravity 2.x docs, Planning/Fast mode cards are removed (planning is `/plan`).
/// Uses a borderless focused floating-card layout: standalone `Orchestrator` feature card,
/// borderless single-model stack where only the active model floats into an elevated card with a
/// flat inline thinking-effort strip, expandable `More models`, unavailable/paid-plan section,
/// and a compact 2-column quota strip (`5h Limit` / `Weekly`).
public struct ModelAndModeSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var onSelectConfiguration: ((String, String, String) -> Void)?
    public var onDismiss: (() -> Void)?

    public static let sheetSurfaceColor = AntigravityTheme.surfaceSheet

    @Environment(\.openURL) private var openURL
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var showMoreModels: Bool = false
    @State private var showUsagePage: Bool = false
    @State private var selectedLockedModelForNotice: CascadeModelConfig? = nil

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false,
        initialShowUsagePage: Bool = false,
        onSelectConfiguration: ((String, String, String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        let catalog = store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
        let extras = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog).extra
        let initialShowMore = extras.contains(where: { $0.containsModelId(store.selectedModelConfig.modelId) })
        self._showMoreModels = State(initialValue: initialShowMore)
        self._showUsagePage = State(initialValue: initialShowUsagePage)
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
                    .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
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
        .task(id: refreshTaskKey) {
            guard isLivePairedMode else { return }
            // Defer automatic catalog refresh past the sheet presentation spring (~450ms)
            // so network responses and state updates never collide with opening or detent expansion.
            if !store.isVerificationMode {
                try? await Task.sleep(for: .milliseconds(450))
                guard !Task.isCancelled else { return }
            }
            await store.refreshModelCatalog()
            revealExtraModelsIfSelected()
        }
        .sheet(item: $selectedLockedModelForNotice) { lockedModel in
            thirdPartySubscriptionSheet(for: lockedModel)
                .antigravityLiquidGlassSheet(detents: [.medium], dragIndicator: .visible)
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

            // Header: leading Liquid Glass `< Model` or Refresh, centered title, trailing Liquid Glass `Done`
            ZStack {
                Text(showUsagePage ? lang.t("Usage", "用量") : lang.t("Model", "模型"))
                    .font(.system(size: 17.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)

                AntigravityGlassEffectGroup(spacing: 8) {
                    HStack {
                        if showUsagePage {
                            AntigravityGlassCapsuleButton(
                                title: lang.t("Model", "模型"),
                                leadingSystemImage: "chevron.left",
                                foregroundColor: AntigravityTheme.inkReading,
                                accessibilityIdentifier: "btn-usage-back"
                            ) {
                                withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                                    showUsagePage = false
                                }
                            }
                        } else if isLivePairedMode {
                            ModelPickerRefreshButton(
                                store: store,
                                lang: lang,
                                onRefreshCompleted: { revealExtraModelsIfSelected() }
                            )
                        }

                        Spacer()

                        AntigravityGlassCapsuleButton(
                            title: lang.t("Done", "完成"),
                            foregroundColor: AntigravityTheme.accentPeriwinkle,
                            accessibilityIdentifier: "btn-model-done"
                        ) {
                            applyAndDismiss()
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, isPresentedAsNativeSheet ? 16 : 6)
            .padding(.bottom, 8)

            if showUsagePage {
                ScrollView(.vertical, showsIndicators: false) {
                    usageDetailPage
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                        .padding(.bottom, 28)
                }
                .scrollBounceBehavior(.basedOnSize)
                .antigravitySoftVerticalScrollEdges()
                .transition(.asymmetric(
                    insertion: .move(edge: .trailing).combined(with: .opacity),
                    removal: .move(edge: .trailing).combined(with: .opacity)
                ))
            } else {
                let partitioned = partitionedModels
                let lockedModels = disabledModels
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 14) {
                        if isLivePairedMode {
                            ModelPickerSyncStatusBanner(store: store, lang: lang)
                        }
                        let orchModels = orchestratorModels
                        if !orchModels.isEmpty {
                            ModelPickerOrchestratorSection(
                                store: store,
                                orchestratorModels: orchModels,
                                lang: lang,
                                colorScheme: colorScheme,
                                reduceMotion: reduceMotion,
                                onSelectModel: { selectModelOption($0) }
                            )
                        }
                        borderlessModelStack(primaries: partitioned.primary, extras: partitioned.extra)
                        if !lockedModels.isEmpty {
                            disabledModelsCard(locked: lockedModels)
                        }
                        ModelPickerQuotaFooter(
                            store: store,
                            isLivePairedMode: isLivePairedMode,
                            lang: lang,
                            onOpenUsage: { openUsageSubpage() }
                        )
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
                    .padding(.bottom, 28)
                }
                .antigravitySoftVerticalScrollEdges()
                .transition(.asymmetric(
                    insertion: .move(edge: .leading).combined(with: .opacity),
                    removal: .move(edge: .leading).combined(with: .opacity)
                ))
            }
        }
    }


    // MARK: - Section 2: Borderless Model Stack (Focused Floating Active Card)

    private func borderlessModelStack(
        primaries: [CascadeModelConfig],
        extras: [CascadeModelConfig]
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(lang.t("Models", "模型"))
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .padding(.horizontal, 6)
                .padding(.bottom, 2)

            ForEach(primaries, id: \.modelId) { model in
                ModelPickerRowObserver(
                    store: store,
                    model: model,
                    lang: lang,
                    colorScheme: colorScheme,
                    accessibilityId: Self.accessibilityId(for: model),
                    reduceMotion: reduceMotion,
                    onSelectModel: { selectModelOption(model) },
                    onSelectEffort: { selectEffortOption($0) }
                )
            }

            if showMoreModels && !extras.isEmpty {
                ForEach(extras, id: \.modelId) { extra in
                    ModelPickerRowObserver(
                        store: store,
                        model: extra,
                        lang: lang,
                        colorScheme: colorScheme,
                        accessibilityId: Self.accessibilityId(for: extra),
                        reduceMotion: reduceMotion,
                        onSelectModel: { selectModelOption(extra) },
                        onSelectEffort: { selectEffortOption($0) }
                    )
                    .transition(.opacity.combined(with: .move(edge: .top)))
                }
            }

            if !extras.isEmpty {
                Button {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        showMoreModels.toggle()
                    }
                } label: {
                    HStack(spacing: 6) {
                        Text(showMoreModels ? lang.t("Fewer models", "收起更多模型") : lang.t("More models", "更多模型"))
                            .font(.system(size: 14.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                        Image(systemName: showMoreModels ? "chevron.up" : "chevron.down")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(.horizontal, 14)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.85))
                .accessibilityIdentifier("btn-more-models")
            }
        }
    }

    // MARK: - Unavailable Models & Third-Party Info Sheet

    private func disabledModelsCard(locked: [CascadeModelConfig]) -> some View {

        return VStack(alignment: .leading, spacing: 6) {
            Text(OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language: lang))
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 6)

            VStack(spacing: 0) {
                ForEach(Array(locked.enumerated()), id: \.element.modelId) { idx, model in
                    HStack(spacing: 10) {
                        Image(systemName: "lock.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)

                        Text(model.canonicalDisplayName)
                            .font(.system(size: 15, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)

                        Text(model.resolvedDisabledBadge(language: lang))
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.horizontal, 6.5)
                            .padding(.vertical, 2)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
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
                    .padding(.leading, 14)
                    .padding(.trailing, 8)
                    .padding(.vertical, 9)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        selectedLockedModelForNotice = model
                    }
                    .accessibilityIdentifier("model-row-disabled-\(model.modelId)")

                    if idx < locked.count - 1 {
                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.leading, 36)
                    }
                }
            }
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(AntigravityTheme.surfaceSheetMutedTile)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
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
                AntigravityGlassIconButton(
                    systemImage: "xmark",
                    diameter: 34,
                    iconSize: 13.5,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-close-subscription-notice"
                ) {
                    selectedLockedModelForNotice = nil
                }
            }

            Text(OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: lang))
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .antigravityGlassSheetCard(cornerRadius: 16)

            VStack(spacing: 10) {
                Button {
                    if let url = OfficialGoogleSubscriptionLinks.iosGoogleAppStoreURL {
                        openURL(url)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "arrow.up.right.square.fill")
                        Text(lang.t("Get Google App on App Store", "前往 App Store 下载 Google"))
                            .font(.system(size: 15, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(maxWidth: .infinity, minHeight: 46)
                    .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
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
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("third-party-subscription-sheet")
    }



    private func openUsageSubpage() {
        withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
            showUsagePage = true
        }
        if isLivePairedMode {
            Task {
                await store.refreshModelCatalog()
            }
        }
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
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        .antigravityGlassSheetCard(cornerRadius: 20)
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

    fileprivate static func formattedPlanQuotaLabel(plan: String, language: AppLanguage) -> String {
        let trimmed = plan.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let lower = trimmed.lowercased()
        switch language {
        case .english:
            return lower.hasSuffix("quota") ? trimmed : "\(trimmed) Quota"
        case .zhHans:
            if trimmed.hasSuffix("额度") {
                return trimmed
            }
            if lower.hasSuffix(" quota") {
                return "\(trimmed.dropLast(6)) 额度"
            }
            return "\(trimmed) 额度"
        }
    }

    // MARK: - Actions

    private func revealExtraModelsIfSelected() {
        if extraModels.contains(where: { $0.containsModelId(store.selectedModelConfig.modelId) }) {
            showMoreModels = true
        }
    }

    private func selectModelOption(_ option: CascadeModelConfig) {
        let previousModelId = store.selectedModelConfig.modelId
        store.selectModel(option)
        if store.selectedModelConfig.modelId != previousModelId {
            AntigravityHaptics.selection()
        }
        onSelectConfiguration?(
            store.selectedModelConfig.mode.rawValue,
            store.selectedModelConfig.displayName,
            store.selectedModelConfig.agentPersona
        )
    }

    private func selectEffortOption(_ effort: ThinkingEffortLevel) {
        let previousEffort = store.selectedModelConfig.effort
        store.selectThinkingEffort(effort)
        if store.selectedModelConfig.effort != previousEffort {
            AntigravityHaptics.selection()
        }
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

/// Isolated orchestrator card observing `store.selectedModelConfig` locally so switching
/// models never invalidates the parent `ModelAndModeSheetView` body.
private struct ModelPickerOrchestratorSection: View {
    let store: AntigravitySessionStore
    let orchestratorModels: [CascadeModelConfig]
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let reduceMotion: Bool
    let onSelectModel: (CascadeModelConfig) -> Void

    @Namespace private var orchestratorPillNamespace

    var body: some View {
        let selectedConfig = store.selectedModelConfig
        if let orch = orchestratorModels.first(where: { $0.containsModelId(selectedConfig.modelId) }) ?? orchestratorModels.first {
            let isOrchSelected = selectedConfig.isOrchestrator
            let cardShape = RoundedRectangle(cornerRadius: 18, style: .continuous)
            let trailingWash: Color = colorScheme == .dark
                ? Color.white.opacity(0.035)
                : Color.white.opacity(0.86)
            let leadingWash: Color = AntigravityTheme.accentPeriwinkle.opacity(
                isOrchSelected
                    ? (colorScheme == .dark ? 0.17 : 0.13)
                    : (colorScheme == .dark ? 0.11 : 0.08)
            )
            let borderColor = AntigravityTheme.accentPeriwinkle.opacity(
                isOrchSelected
                    ? (colorScheme == .dark ? 0.42 : 0.36)
                    : (colorScheme == .dark ? 0.20 : 0.18)
            )

            VStack(alignment: .leading, spacing: 12) {
                Button {
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        onSelectModel(orch)
                    }
                } label: {
                    HStack(spacing: 12) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(AntigravityTheme.accentPeriwinkle.opacity(isOrchSelected ? 0.24 : 0.16))
                                .frame(width: 34, height: 34)
                            Image(systemName: "sparkles")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .accessibilityHidden(true)

                        VStack(alignment: .leading, spacing: 2) {
                            Text(lang.t("Orchestrator", "编排器"))
                                .font(.system(size: 15.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Text(orch.orchestratorSubtitle)
                                .font(.system(size: 12.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }

                        Spacer(minLength: 8)

                        if isOrchSelected {
                            Image(systemName: "checkmark")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        } else {
                            Image(systemName: "chevron.right")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle.opacity(0.75))
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.90))
                .accessibilityIdentifier("model-row-orchestrator")

                if isOrchSelected && orchestratorModels.count > 1 {
                    HStack(spacing: 4) {
                        ForEach(orchestratorModels, id: \.modelId) { preset in
                            let isPresetSelected = preset.containsModelId(selectedConfig.modelId)
                            Button {
                                withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                    onSelectModel(preset)
                                }
                            } label: {
                                Text(preset.shortOrchestratorRoleLabel)
                                    .font(.system(size: 13, weight: isPresetSelected ? .semibold : .medium))
                                    .foregroundStyle(
                                        isPresetSelected
                                            ? AntigravityTheme.inkEffortSelection
                                            : AntigravityTheme.inkSecondary
                                    )
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                    .frame(maxWidth: .infinity, minHeight: 34)
                                    .background {
                                        if isPresetSelected {
                                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                .fill(AntigravityTheme.surfaceEffortSelection)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                        .strokeBorder(AntigravityTheme.borderEffortSelection, lineWidth: 1)
                                                )
                                                .matchedGeometryEffect(id: "activeOrchestratorPill", in: orchestratorPillNamespace)
                                        }
                                    }
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("orchestrator-chip-\(preset.shortOrchestratorRoleLabel.lowercased())")
                            .accessibilityAddTraits(isPresetSelected ? [.isSelected] : [])
                        }
                    }
                    .padding(4)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(AntigravityTheme.surfaceEffortTrack)
                    )
                    .transition(.opacity.combined(with: .scale(scale: 0.98, anchor: .top)))
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(
                cardShape.fill(
                    LinearGradient(
                        colors: [leadingWash, trailingWash],
                        startPoint: .leading,
                        endPoint: .trailing
                    )
                )
            )
            .overlay(cardShape.strokeBorder(borderColor, lineWidth: 1))
        }
    }
}

/// Isolated header refresh button observing `store.isRefreshingModels` locally so toggling the
/// refresh spinner never invalidates `ModelAndModeSheetView.body`.
private struct ModelPickerRefreshButton: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    let onRefreshCompleted: () -> Void

    var body: some View {
        AntigravityGlassIconButton(
            systemImage: "arrow.clockwise",
            diameter: 36,
            iconSize: 14.5,
            iconWeight: .semibold,
            iconTint: AntigravityTheme.inkReading,
            isLoading: store.isRefreshingModels,
            accessibilityLabel: lang.t("Refresh models", "刷新模型列表"),
            accessibilityIdentifier: "btn-refresh-models"
        ) {
            Task {
                await store.refreshModelCatalog(forceRefresh: true)
                onRefreshCompleted()
            }
        }
        .disabled(store.isRefreshingModels)
    }
}

/// Isolated sync status banner observing `hasLiveModelCatalog` / `isRefreshingModels` locally.
private struct ModelPickerSyncStatusBanner: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage

    var body: some View {
        if !store.hasLiveModelCatalog {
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
            .antigravityGlassSheetCard(cornerRadius: 14)
            .accessibilityIdentifier("model-sync-status-banner")
        }
    }
}

/// Isolated compact 2-column quota footer observing `store.usageQuota` and `accountPlanDisplayName`
/// locally, using a zero-`GeometryReader` progress bar so sheet detent resizes never re-run geometry passes.
private struct ModelPickerQuotaFooter: View {
    let store: AntigravitySessionStore
    let isLivePairedMode: Bool
    let lang: AppLanguage
    let onOpenUsage: () -> Void

    var body: some View {
        let fiveHourPct = max(0, min(100, store.usageQuota.geminiFiveHourPercent))
        let weeklyPct = max(0, min(100, store.usageQuota.geminiWeeklyPercent))
        let headerTitle: String = {
            if isLivePairedMode, let plan = store.accountPlanDisplayName, !plan.isEmpty {
                return ModelAndModeSheetView.formattedPlanQuotaLabel(plan: plan, language: lang)
            }
            return lang.t("Usage Quota", "用量额度")
        }()

        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(headerTitle)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                Spacer(minLength: 8)
                Button(action: onOpenUsage) {
                    HStack(spacing: 3) {
                        Text(lang.t("View Usage", "查看用量"))
                            .font(.system(size: 12.5, weight: .semibold))
                        Image(systemName: "chevron.right")
                            .font(.system(size: 10, weight: .bold))
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .padding(.vertical, 4)
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.78))
                .accessibilityIdentifier("btn-view-usage")
            }
            .padding(.horizontal, 6)

            HStack(spacing: 10) {
                quotaCompactTile(
                    title: lang.t("5h Limit", "5 小时额度"),
                    percent: fiveHourPct,
                    fraction: Double(fiveHourPct) / 100.0
                )
                quotaCompactTile(
                    title: lang.t("Weekly", "每周额度"),
                    percent: weeklyPct,
                    fraction: Double(weeklyPct) / 100.0
                )
            }
        }
        .padding(.top, 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-quota-card")
    }

    private func quotaCompactTile(title: String, percent: Int, fraction: Double) -> some View {
        let clamped = min(1.0, max(0.0, fraction))
        let fillColor: Color = {
            if clamped < 0.15 { return AntigravityTheme.statusError }
            if clamped < 0.30 { return AntigravityTheme.statusWaiting }
            return AntigravityTheme.accentPeriwinkle
        }()

        return Button(action: onOpenUsage) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 4) {
                    Text(title)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Text("\(percent)%")
                        .font(.system(size: 12.5, weight: .semibold).monospacedDigit())
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                }

                Capsule()
                    .fill(AntigravityTheme.surfaceProgressTrack)
                    .overlay(alignment: .leading) {
                        Capsule()
                            .fill(fillColor)
                            .scaleEffect(x: clamped, y: 1.0, anchor: .leading)
                    }
                    .clipShape(Capsule())
                    .frame(height: 5)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSheetMutedTile)
            )
            .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.98, pressedOpacity: 0.85))
    }
}

/// Thin per-row observer that reads `store.selectedModelConfig` locally and gates
/// `ModelPickerRowView` behind `Equatable` so unselected rows skip body re-evaluation.
private struct ModelPickerRowObserver: View {
    let store: AntigravitySessionStore
    let model: CascadeModelConfig
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let accessibilityId: String
    let reduceMotion: Bool
    let onSelectModel: () -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    var body: some View {
        let config = store.selectedModelConfig
        let isSelected = model.containsModelId(config.modelId)
        let effort = isSelected ? config.effort : model.effort
        ModelPickerRowView(
            model: model,
            isSelected: isSelected,
            selectedEffort: effort,
            lang: lang,
            colorScheme: colorScheme,
            accessibilityId: accessibilityId,
            onSelectModel: {
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    onSelectModel()
                }
            },
            onSelectEffort: { nextEffort in
                withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                    onSelectEffort(nextEffort)
                }
            }
        )
        .equatable()
    }
}

/// Isolated model picker row with its own local `@Namespace` so `matchedGeometryEffect`
/// only slides the active thinking-effort pill within the same selected model, avoiding
/// cross-row geometry morphing and spring contention when switching between models.
private struct ModelPickerRowView: View, Equatable {
    let model: CascadeModelConfig
    let isSelected: Bool
    let selectedEffort: ThinkingEffortLevel
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let accessibilityId: String
    let onSelectModel: () -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    @Namespace private var effortPillNamespace

    nonisolated static func == (lhs: ModelPickerRowView, rhs: ModelPickerRowView) -> Bool {
        lhs.model.modelId == rhs.model.modelId
            && lhs.model.displayName == rhs.model.displayName
            && lhs.model.badgeTitle == rhs.model.badgeTitle
            && lhs.model.supportedEfforts == rhs.model.supportedEfforts
            && lhs.isSelected == rhs.isSelected
            && lhs.selectedEffort == rhs.selectedEffort
            && lhs.lang == rhs.lang
            && lhs.colorScheme == rhs.colorScheme
            && lhs.accessibilityId == rhs.accessibilityId
    }

    var body: some View {
        let cleanName = model.canonicalDisplayName
        let supportsEfforts = model.supportsEffortAdjustment
        let useCompactEffortLabels = model.supportedEfforts.count >= 4
        let cardShape = RoundedRectangle(cornerRadius: 18, style: .continuous)
        let nonNewStatusTag: String? = {
            guard let tag = model.badgeTitle,
                  !tag.isEmpty,
                  tag.caseInsensitiveCompare("New") != .orderedSame else {
                return nil
            }
            return tag
        }()

        VStack(alignment: .leading, spacing: 11) {
            Button(action: onSelectModel) {
                HStack(spacing: 10) {
                    Circle()
                        .fill(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted.opacity(0.34))
                        .frame(width: 6, height: 6)
                        .accessibilityHidden(true)

                    Text(cleanName)
                        .font(.system(size: 15.5, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkReading.opacity(0.86))
                        .lineLimit(1)

                    if model.isNewBadge && !model.isDisabled {
                        Text(lang.t("New", "新"))
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 6.5)
                            .padding(.vertical, 2)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                            )
                    } else if let statusTag = nonNewStatusTag {
                        Text(statusTag)
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 6.5)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceSheetChip)
                            )
                    }

                    Spacer(minLength: 8)

                    if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: 14, weight: .bold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                }
                .frame(minHeight: 24)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(accessibilityId)
            .accessibilityAddTraits(isSelected ? [.isSelected] : [])

            if isSelected && supportsEfforts {
                VStack(alignment: .leading, spacing: 7) {
                    HStack {
                        Text(lang.t("Thinking effort", "思考深度"))
                            .font(.system(size: 11.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                        Spacer()
                        Text(effortDisplayLabel(selectedEffort))
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                    .padding(.horizontal, 2)

                    HStack(spacing: 4) {
                        ForEach(model.supportedEfforts, id: \.self) { effort in
                            let isEffortSelected = (selectedEffort == effort)
                            Button {
                                onSelectEffort(effort)
                            } label: {
                                Text(effortSegmentLabel(effort, compact: useCompactEffortLabels))
                                    .font(.system(size: 13, weight: isEffortSelected ? .semibold : .medium))
                                    .foregroundStyle(
                                        isEffortSelected
                                            ? AntigravityTheme.inkEffortSelection
                                            : AntigravityTheme.inkSecondary
                                    )
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                    .frame(maxWidth: .infinity, minHeight: 34)
                                    .background {
                                        if isEffortSelected {
                                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                .fill(AntigravityTheme.surfaceEffortSelection)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                        .strokeBorder(AntigravityTheme.borderEffortSelection, lineWidth: 1)
                                                )
                                                .matchedGeometryEffect(id: "activeEffortPill", in: effortPillNamespace)
                                        }
                                    }
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(effortDisplayLabel(effort))
                            .accessibilityIdentifier("effort-chip-\(effort.rawValue.lowercased())")
                            .accessibilityAddTraits(isEffortSelected ? [.isSelected] : [])
                        }
                    }
                    .padding(4)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(AntigravityTheme.surfaceEffortTrack)
                    )
                }
                .transition(.opacity)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, isSelected ? 13 : 11)
        .background {
            if isSelected {
                cardShape
                    .fill(AntigravityTheme.surfaceSheetFloatingCard)
                    .overlay(cardShape.strokeBorder(AntigravityTheme.borderSheetFloatingCard, lineWidth: 1))
            }
        }
    }

    private func effortDisplayLabel(_ level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Medium", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Extra High", "极高")
        }
    }

    private func effortSegmentLabel(_ level: ThinkingEffortLevel, compact: Bool) -> String {
        guard compact else { return effortDisplayLabel(level) }
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Med", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Max", "极高")
        }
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
