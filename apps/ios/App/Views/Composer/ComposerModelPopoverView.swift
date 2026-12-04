import SwiftUI
import AntigravityData

// MARK: - Composer Model Trigger Anchor Preference

/// Reports the screen-space bounds of the composer's model selector button (`composer-pill-model`)
/// so the parent Home / Chat screen can anchor the floating Antigravity browser-style `Model`
/// and `Usage` popovers directly above the input toolbar without clipping.
public struct ComposerModelTriggerAnchorKey: PreferenceKey {
    public static let defaultValue: Anchor<CGRect>? = nil

    public static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) {
        if let next = nextValue() {
            value = next
        }
    }
}

// MARK: - Circular Quota Ring (`Usage` Popover)

/// Crisp circular progress indicator aligned with Antigravity Browser's Usage popover (`87% left ◯`).
public struct QuotaCircularProgressRing: View {
    public var fraction: Double
    public var size: CGFloat
    public var lineWidth: CGFloat

    public init(fraction: Double, size: CGFloat = 20, lineWidth: CGFloat = 2.5) {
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
            Circle()
                .trim(from: 0, to: CGFloat(fraction))
                .stroke(
                    strokeColor,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .rotationEffect(.degrees(-90))
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

// MARK: - Reusable Dual-Pool Usage Breakdown (`Gemini Models` + `Claude and GPT models`)

/// Structured dual-pool quota breakdown matching Antigravity Browser's `Usage` panel.
public struct ModelUsageBreakdownContent: View {
    public var quota: ModelUsageQuota
    public var language: AppLanguage

    public init(quota: ModelUsageQuota, language: AppLanguage) {
        self.quota = quota
        self.language = language
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            usagePoolSection(
                title: language.t("Gemini Models", "Gemini 模型"),
                weeklyPercent: quota.geminiWeeklyPercent,
                weeklyFraction: quota.geminiWeeklyRemaining,
                weeklyResetText: quota.resolvedGeminiWeeklyResetText(for: language),
                fiveHourPercent: quota.geminiFiveHourPercent,
                fiveHourFraction: quota.geminiFiveHourRemaining,
                fiveHourResetText: quota.resolvedGeminiFiveHourResetText(for: language),
                idPrefix: "usage-gemini"
            )

            usagePoolSection(
                title: language.t("Claude and GPT models", "Claude 与 GPT 模型"),
                weeklyPercent: quota.partnerWeeklyPercent,
                weeklyFraction: quota.partnerWeeklyRemaining,
                weeklyResetText: quota.resolvedPartnerWeeklyResetText(for: language),
                fiveHourPercent: quota.partnerFiveHourPercent,
                fiveHourFraction: quota.partnerFiveHourRemaining,
                fiveHourResetText: quota.resolvedPartnerFiveHourResetText(for: language),
                idPrefix: "usage-partner"
            )
        }
    }

    private func usagePoolSection(
        title: String,
        weeklyPercent: Int,
        weeklyFraction: Double,
        weeklyResetText: String?,
        fiveHourPercent: Int,
        fiveHourFraction: Double,
        fiveHourResetText: String?,
        idPrefix: String
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title)
                .font(.system(size: 14.5, weight: .bold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)

            usageLimitRow(
                label: language.t("Weekly limit", "每周额度"),
                resetText: weeklyResetText,
                percent: weeklyPercent,
                fraction: weeklyFraction,
                accessibilityId: "\(idPrefix)-weekly"
            )

            usageLimitRow(
                label: language.t("5h limit", "5 小时额度"),
                resetText: fiveHourResetText,
                percent: fiveHourPercent,
                fraction: fiveHourFraction,
                accessibilityId: "\(idPrefix)-5h"
            )
        }
    }

    private func usageLimitRow(
        label: String,
        resetText: String?,
        percent: Int,
        fraction: Double,
        accessibilityId: String
    ) -> some View {
        let clampedPct = max(0, min(100, percent))
        return HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(label)
                    .font(.system(size: 13.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                if let resetText, !resetText.isEmpty {
                    Text(resetText)
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: 8) {
                Text(language.t("\(clampedPct)% left", "剩余 \(clampedPct)%"))
                    .font(.system(size: 13.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)

                QuotaCircularProgressRing(fraction: fraction)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(accessibilityId)
    }
}

// MARK: - Antigravity Browser-Style Floating Composer Model & Usage Popover

/// Floating dark popover anchored directly above the composer's model selector button,
/// mirroring Antigravity Browser's `Model` list + inline Thinking Effort / Orchestrator selector
/// + cascading `View Usage >` (`Usage` panel with dual-pool circular quota rings).
public struct ComposerModelPickerPopoverOverlay: View {
    @Bindable public var store: AntigravitySessionStore
    public var triggerRect: CGRect?
    public var containerSize: CGSize
    public var safeAreaInsets: EdgeInsets
    public var onDismiss: () -> Void

    @State private var showMoreModels: Bool = false
    @State private var showUsagePopover: Bool = false

    public init(
        store: AntigravitySessionStore,
        triggerRect: CGRect?,
        containerSize: CGSize,
        safeAreaInsets: EdgeInsets,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.triggerRect = triggerRect
        self.containerSize = containerSize
        self.safeAreaInsets = safeAreaInsets
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var catalogModels: [CascadeModelConfig] {
        store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
    }

    private var orchestratorModels: [CascadeModelConfig] {
        catalogModels.filter(\.isOrchestrator)
    }

    private var activeOrchestrator: CascadeModelConfig? {
        orchestratorModels.first(where: { $0.containsModelId(store.selectedModelConfig.modelId) })
            ?? orchestratorModels.first
    }

    /// Orders popover entries to mirror Antigravity Browser:
    /// Gemini 4 Neon, Gemini 4 Carbon, Gemini 4 Hydrogen, Orchestrator, Claude Opus 5.5, Claude Sonnet 5.5,
    /// followed by any extra catalog models behind `More models`.
    private var orderedPopoverSections: (primary: [PopoverModelEntry], extra: [PopoverModelEntry]) {
        let nonOrch = catalogModels.filter { !$0.isOrchestrator }
        let orch = activeOrchestrator

        let matchers: [((CascadeModelConfig) -> Bool)] = [
            { $0.modelId == "MODEL_GOOGLE_GEMINI_4_NEON" || $0.canonicalDisplayName.lowercased().contains("gemini 4 neon") },
            { $0.modelId == "MODEL_GOOGLE_GEMINI_4_CARBON" || $0.canonicalDisplayName.lowercased().contains("gemini 4 carbon") },
            { $0.modelId == "MODEL_GOOGLE_GEMINI_4_HYDROGEN" || $0.canonicalDisplayName.lowercased().contains("gemini 4 hydrogen") },
            { $0.modelId == "MODEL_CLAUDE_5_5_OPUS_THINKING" || $0.canonicalDisplayName.lowercased().contains("claude opus 5.5") || $0.canonicalDisplayName.lowercased().contains("claude 5.5 opus") },
            { $0.modelId == "MODEL_CLAUDE_5_5_SONNET_THINKING" || $0.canonicalDisplayName.lowercased().contains("claude sonnet 5.5") || $0.canonicalDisplayName.lowercased().contains("claude 5.5 sonnet") },
        ]

        var usedIds = Set<String>()
        var preOrch: [PopoverModelEntry] = []
        var postOrch: [PopoverModelEntry] = []

        for (idx, matcher) in matchers.enumerated() {
            if let found = nonOrch.first(where: { !usedIds.contains($0.modelId) && matcher($0) }) {
                usedIds.insert(found.modelId)
                let entry = PopoverModelEntry.model(found)
                if idx < 3 {
                    preOrch.append(entry)
                } else {
                    postOrch.append(entry)
                }
            }
        }

        var primary: [PopoverModelEntry] = preOrch
        if let orch {
            primary.append(.orchestrator(orch))
        }
        primary.append(contentsOf: postOrch)

        if primary.count < 6 {
            for model in nonOrch where !usedIds.contains(model.modelId) {
                usedIds.insert(model.modelId)
                primary.append(.model(model))
                if primary.count >= 6 { break }
            }
        }

        let sortedPrimary: [PopoverModelEntry] = primary.sorted { lhs, rhs in
            let lDisabled: Bool = {
                if case .model(let cfg) = lhs { return cfg.isDisabled }
                return false
            }()
            let rDisabled: Bool = {
                if case .model(let cfg) = rhs { return cfg.isDisabled }
                return false
            }()
            return !lDisabled && rDisabled
        }

        let extra: [PopoverModelEntry] = nonOrch
            .filter { !usedIds.contains($0.modelId) }
            .sorted { !$0.isDisabled && $1.isDisabled }
            .map { .model($0) }

        return (sortedPrimary, extra)
    }

    private enum PopoverModelEntry: Identifiable {
        case model(CascadeModelConfig)
        case orchestrator(CascadeModelConfig)

        var id: String {
            switch self {
            case .model(let cfg): return cfg.modelId
            case .orchestrator: return "orchestrator-group"
            }
        }
    }

    public var body: some View {
        let modelCardWidth = min(max(244, containerSize.width * 0.67), 278)
        let usageCardWidth = min(max(264, containerSize.width - 68), 312)
        let rawLeading = (triggerRect?.minX ?? 24) - 10
        let leadingInset = max(14, min(rawLeading, max(14, containerSize.width - modelCardWidth - 14)))
        let anchorTopY = triggerRect?.minY ?? (containerSize.height - 96)
        let bottomClearance = max(62, min(containerSize.height - 160, containerSize.height - anchorTopY + 8))
        let maxListHeight = max(180, min(360, anchorTopY - 120))

        ZStack(alignment: .bottomLeading) {
            // Tap-outside backdrop scrim (keeps composer & hero greeting clearly visible underneath)
            Color.black.opacity(0.24)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture {
                    dismissAll()
                }
                .accessibilityIdentifier("composer-model-popover-scrim")

            VStack(spacing: 0) {
                Spacer(minLength: 12)

                ZStack(alignment: .bottomLeading) {
                    // Layer 1: Left-anchored `Model` Popover Card
                    modelPopoverCard(maxListHeight: maxListHeight)
                        .frame(width: modelCardWidth)
                        .padding(.leading, leadingInset)
                        .frame(maxWidth: .infinity, alignment: .bottomLeading)
                        .overlay {
                            if showUsagePopover {
                                // Tapping the exposed left edge of the Model card dismisses Usage back to Model
                                // instead of blindly changing the selected model underneath.
                                Color.clear
                                    .contentShape(Rectangle())
                                    .padding(.bottom, 50)
                                    .onTapGesture {
                                        withAnimation(.spring(duration: 0.22, bounce: 0.08)) {
                                            showUsagePopover = false
                                        }
                                    }
                            }
                        }

                    // Layer 2: Right-overlapping `Usage` Sub-Popover Card (sits directly above `View Usage >`)
                    if showUsagePopover {
                        usagePopoverCard
                            .frame(width: usageCardWidth)
                            .padding(.trailing, 14)
                            .padding(.bottom, 54)
                            .frame(maxWidth: .infinity, alignment: .bottomTrailing)
                            .transition(
                                .asymmetric(
                                    insertion: .opacity.combined(with: .scale(scale: 0.96, anchor: .bottomTrailing)),
                                    removal: .opacity
                                )
                            )
                    }
                }

                // Spacer aligning popover bottom edge directly above the composer's model selector trigger
                Color.clear
                    .frame(height: bottomClearance)
                    .allowsHitTesting(false)
            }
        }
        .sensoryFeedback(.selection, trigger: store.selectedModelConfig.modelId)
        .sensoryFeedback(.selection, trigger: store.selectedModelConfig.effort)
        .onAppear {
            revealExtraModelsIfSelected()
        }
        .task {
            if store.hasPairedBackend || store.isLiveBackendConnected {
                await store.refreshModelCatalog()
                revealExtraModelsIfSelected()
            }
        }
    }

    // MARK: - Model Popover Card

    private func modelPopoverCard(maxListHeight: CGFloat) -> some View {
        let sections = orderedPopoverSections

        return VStack(alignment: .leading, spacing: 0) {
            // Muted `Model` header
            Text(lang.t("Model", "模型"))
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, 14)
                .padding(.top, 11)
                .padding(.bottom, 6)

            // Model rows
            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(sections.primary) { entry in
                        popoverRow(for: entry)
                    }

                    if showMoreModels && !sections.extra.isEmpty {
                        ForEach(sections.extra) { entry in
                            popoverRow(for: entry)
                        }
                    }

                    if !sections.extra.isEmpty {
                        Button {
                            withAnimation(.easeOut(duration: 0.16)) {
                                showMoreModels.toggle()
                            }
                        } label: {
                            HStack(spacing: 6) {
                                Text(showMoreModels ? lang.t("Fewer models", "收起更多模型") : lang.t("More models", "更多模型"))
                                    .font(.system(size: 13.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Spacer(minLength: 4)
                                Image(systemName: showMoreModels ? "chevron.up" : "chevron.right")
                                    .font(.system(size: 10.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 8)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, 4)
                        .accessibilityIdentifier("composer-model-more-btn")
                    }
                }
                .padding(.bottom, 6)
            }
            .frame(maxHeight: maxListHeight)
            .scrollBounceBehavior(.basedOnSize)

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            // Bottom `View Usage >` trigger row
            Button {
                withAnimation(.spring(duration: 0.22, bounce: 0.08)) {
                    showUsagePopover.toggle()
                }
                if showUsagePopover && (store.hasPairedBackend || store.isLiveBackendConnected) {
                    Task {
                        await store.refreshModelCatalog()
                    }
                }
            } label: {
                HStack(spacing: 9) {
                    Image(systemName: "gauge.with.needle")
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(lang.t("View Usage", "查看用量"))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 9)
                .background(
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(showUsagePopover ? AntigravityTheme.surfaceActiveTabSlot : Color.clear)
                )
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .padding(5)
            .accessibilityIdentifier("composer-btn-view-usage")
        }
        .background(AntigravityTheme.surfacePopover)
        .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 15, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .shadow(color: Color.black.opacity(0.38), radius: 22, x: 0, y: 10)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-model-popover")
    }

    @ViewBuilder
    private func popoverRow(for entry: PopoverModelEntry) -> some View {
        switch entry {
        case .orchestrator(let orch):
            orchestratorPopoverRow(orch)
        case .model(let model):
            standardModelPopoverRow(model)
        }
    }

    private func orchestratorPopoverRow(_ orch: CascadeModelConfig) -> some View {
        let isSelected = store.selectedModelConfig.isOrchestrator
        let plannerLabel = orch.plannerModelName?.trimmingCharacters(in: .whitespacesAndNewlines)
            .nilIfEmpty ?? "Gemini 4 \(orch.shortOrchestratorRoleLabel)"

        return VStack(alignment: .leading, spacing: 7) {
            Button {
                if isSelected {
                    dismissAll()
                } else {
                    withAnimation(.easeOut(duration: 0.16)) {
                        store.selectModel(orch)
                    }
                    if orchestratorModels.count <= 1 {
                        dismissAll()
                    }
                }
            } label: {
                HStack(spacing: 6) {
                    Text(lang.t("Orchestrator", "编排器"))
                        .font(.system(size: 14.5, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel)
                        .lineLimit(1)
                    Text(plannerLabel)
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Spacer(minLength: 4)
                    if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("composer-model-row-orchestrator")

            if isSelected && orchestratorModels.count > 1 {
                HStack(spacing: 3) {
                    ForEach(orchestratorModels, id: \.modelId) { preset in
                        let presetSelected = preset.containsModelId(store.selectedModelConfig.modelId)
                        let role = preset.shortOrchestratorRoleLabel
                        Button {
                            store.selectModel(preset)
                            dismissAll()
                        } label: {
                            Text(role)
                                .font(.system(size: 12, weight: presetSelected ? .semibold : .regular))
                                .foregroundStyle(presetSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                                .frame(maxWidth: .infinity, minHeight: 28)
                                .background(
                                    Group {
                                        if presetSelected {
                                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                                .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                                                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                                                )
                                        }
                                    }
                                )
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("composer-orchestrator-chip-\(role.lowercased())")
                    }
                }
                .padding(3)
                .background(
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(AntigravityTheme.surfaceObsidian)
                )
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, isSelected && orchestratorModels.count > 1 ? 9 : 8)
        .background(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(isSelected ? AntigravityTheme.surfaceSelectionTint.opacity(0.65) : Color.clear)
        )
        .padding(.horizontal, 4)
    }

    private func standardModelPopoverRow(_ model: CascadeModelConfig) -> some View {
        let isDisabled = model.isDisabled
        let isSelected = !isDisabled && model.containsModelId(store.selectedModelConfig.modelId)
        let cleanName = model.canonicalDisplayName
        let supportsEfforts = !isDisabled && model.supportsEffortAdjustment
        let activeEffortText: String? = {
            guard isSelected && supportsEfforts else { return nil }
            return effortDisplayLabel(store.selectedModelConfig.effort)
        }()

        return VStack(alignment: .leading, spacing: 7) {
            Button {
                guard !isDisabled else { return }
                if isSelected {
                    dismissAll()
                } else {
                    withAnimation(.easeOut(duration: 0.16)) {
                        store.selectModel(model)
                    }
                    if !supportsEfforts {
                        dismissAll()
                    }
                }
            } label: {
                HStack(spacing: 6) {
                    Text(cleanName)
                        .font(.system(size: 14.5, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(isDisabled ? AntigravityTheme.inkMuted : (isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel))
                        .lineLimit(1)
                        .truncationMode(.tail)

                    if let activeEffortText {
                        Text(activeEffortText)
                            .font(.system(size: 13.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }

                    Spacer(minLength: 4)

                    if isDisabled {
                        Text(model.resolvedDisabledBadge(language: lang))
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.surfaceObsidian)
                                    .overlay(
                                        Capsule()
                                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                                    )
                            )
                            .fixedSize(horizontal: true, vertical: false)
                    } else if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(isDisabled)
            .accessibilityIdentifier(Self.accessibilityId(for: model))

            // Compact inline Thinking Effort selector for the selected model
            if isSelected && supportsEfforts {
                HStack(spacing: 3) {
                    ForEach(model.supportedEfforts, id: \.self) { effort in
                        let isEffortSelected = (store.selectedModelConfig.effort == effort)
                        Button {
                            store.selectThinkingEffort(effort)
                            dismissAll()
                        } label: {
                            Text(compactEffortLabel(effort))
                                .font(.system(size: 11.5, weight: isEffortSelected ? .semibold : .regular))
                                .foregroundStyle(isEffortSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .frame(maxWidth: .infinity, minHeight: 28)
                                .background(
                                    Group {
                                        if isEffortSelected {
                                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                                .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                                                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                                                )
                                        }
                                    }
                                )
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(effortDisplayLabel(effort))
                        .accessibilityIdentifier("composer-effort-chip-\(effort.rawValue.lowercased())")
                    }
                }
                .padding(3)
                .background(
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(AntigravityTheme.surfaceObsidian)
                )
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, isSelected && supportsEfforts ? 9 : 8)
        .background(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(isSelected ? AntigravityTheme.surfaceSelectionTint.opacity(0.65) : Color.clear)
        )
        .padding(.horizontal, 4)
    }

    // MARK: - Cascading `Usage` Popover Card

    private var usagePopoverCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(lang.t("Usage", "用量"))
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer()
                Button {
                    withAnimation(.spring(duration: 0.22, bounce: 0.08)) {
                        showUsagePopover = false
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 24, height: 24)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Close usage", "关闭用量"))
                .accessibilityIdentifier("composer-btn-close-usage")
            }

            ModelUsageBreakdownContent(quota: store.usageQuota, language: lang)
        }
        .padding(16)
        .background(AntigravityTheme.surfacePopover)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .shadow(color: Color.black.opacity(0.46), radius: 26, x: 0, y: 12)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-usage-popover")
    }

    // MARK: - Helpers

    private func revealExtraModelsIfSelected() {
        let extras = orderedPopoverSections.extra
        let selectedId = store.selectedModelConfig.modelId
        if extras.contains(where: { entry in
            if case .model(let cfg) = entry {
                return cfg.containsModelId(selectedId)
            }
            return false
        }) {
            showMoreModels = true
        }
    }

    private func dismissAll() {
        showUsagePopover = false
        onDismiss()
    }

    private func effortDisplayLabel(_ level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Medium", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Extra High", "极高")
        }
    }

    private func compactEffortLabel(_ level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Med", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Extra High", "极高")
        }
    }

    private static func accessibilityId(for option: CascadeModelConfig) -> String {
        let lower = option.canonicalDisplayName.lowercased()
        if lower.contains("gemini 4 neon") { return "composer-model-row-gemini-4-neon" }
        if lower.contains("gemini 4 carbon") { return "composer-model-row-gemini-4-carbon" }
        if lower.contains("gemini 4 hydrogen") { return "composer-model-row-gemini-4-hydrogen" }
        if lower.contains("opus") { return "composer-model-row-claude-opus" }
        if lower.contains("sonnet") { return "composer-model-row-claude-sonnet" }
        if lower.contains("3.8 flash") { return "composer-model-row-gemini-flash" }
        return "composer-model-row-\(option.modelId)"
    }
}

// MARK: - Screen-Level Host Overlay Modifier

public extension View {
    /// Attaches the floating Antigravity browser-style `Model` & `Usage` popover overlay anchored
    /// directly above `ChatComposerView`'s `composer-pill-model` button.
    func composerModelPopoverOverlay(
        store: AntigravitySessionStore,
        isPresented: Binding<Bool>
    ) -> some View {
        overlayPreferenceValue(ComposerModelTriggerAnchorKey.self) { anchor in
            if isPresented.wrappedValue {
                GeometryReader { proxy in
                    let triggerRect = anchor.map { proxy[$0] }
                    ComposerModelPickerPopoverOverlay(
                        store: store,
                        triggerRect: triggerRect,
                        containerSize: proxy.size,
                        safeAreaInsets: proxy.safeAreaInsets,
                        onDismiss: {
                            withAnimation(.easeOut(duration: 0.16)) {
                                isPresented.wrappedValue = false
                            }
                        }
                    )
                }
                .transition(.opacity)
                .zIndex(50)
            }
        }
    }
}

private extension String {
    var nilIfEmpty: String? {
        isEmpty ? nil : self
    }
}
