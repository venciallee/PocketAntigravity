import SwiftUI
import AntigravityData

/// State `UE10_STRUCTURED_QUESTION`: Interactive Multi-Step Multi-Select Question Card (`iOS · 结构化多选问答（可交互）`).
/// Features:
/// - Header `Audit log for admin actions` (`ledger-svc · Planning · Gemini 3.1 Pro`)
/// - Assistant intro (`Before I draft the plan I need three decisions. Tap to answer — you can also reply in your own words.`)
/// - Interactive card with 3-step pills (`✓ 1 Storage`, `2 Actions` active white pill, `3 Retention`)
/// - `Question 2 of 3 · Select all that apply`, **Which admin actions should be audited?**
/// - 4 checkbox cards (`Account freeze / unfreeze ✓`, `Limit changes ✓`, `Manual ledger adjustments ✓`, `Role & permission changes`)
/// - Dashed `✏️ Something else...` write-in input (`q-input-something-else`)
/// - `Back` (`q-btn-back`) + Periwinkle `Next` (`q-btn-next`) buttons
/// - Bottom `Reply in your own words` + mic bar (`composer-freeform-reply`).
public struct StructuredQuestionCardView: View {
    private struct QuestionStepModel: Identifiable {
        let index: Int
        let pillLabel: String
        let pillTestId: String
        let prompt: String
        let options: [(title: String, testId: String)]
        let isMultiSelect: Bool

        var id: Int { index }
    }

    @Bindable public var store: AntigravitySessionStore
    public var stepIndex: Int?
    public var isPresentedAsNativeSheet: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    @State private var currentStepIndex: Int = 1 // Default to `2 Actions` (0-based index 1)
    @State private var completedSteps: Set<Int> = [0]
    @State private var selectedByStep: [Int: Set<String>] = [
        0: ["Dedicated audit_events table (PostgreSQL)"],
        1: [
            "Account freeze / unfreeze",
            "Limit changes",
            "Manual ledger adjustments"
        ],
        2: ["7 years (SOC2 + financial compliance)"]
    ]
    @State private var somethingElseText: String = ""
    @State private var freeformReplyText: String = ""
    @State private var voiceManager = VoiceInputManager()

    private let steps: [QuestionStepModel] = [
        QuestionStepModel(
            index: 0,
            pillLabel: "1 Storage",
            pillTestId: "q-step-1-storage",
            prompt: "Where should immutable admin audit events be stored?",
            options: [
                ("Dedicated audit_events table (PostgreSQL)", "q-opt-storage-pg"),
                ("Append-only Kafka topic + S3 sink", "q-opt-storage-kafka"),
                ("Both transactional DB outbox and S3 archive", "q-opt-storage-both")
            ],
            isMultiSelect: false
        ),
        QuestionStepModel(
            index: 1,
            pillLabel: "2 Actions",
            pillTestId: "q-step-2-actions",
            prompt: "Which admin actions should be audited?",
            options: [
                ("Account freeze / unfreeze", "q-opt-freeze"),
                ("Limit changes", "q-opt-limit"),
                ("Manual ledger adjustments", "q-opt-ledger"),
                ("Role & permission changes", "q-opt-role")
            ],
            isMultiSelect: true
        ),
        QuestionStepModel(
            index: 2,
            pillLabel: "3 Retention",
            pillTestId: "q-step-3-retention",
            prompt: "How long should audit records be retained online?",
            options: [
                ("90 days hot + glacier archive", "q-opt-ret-90d"),
                ("1 year hot queryable", "q-opt-ret-1y"),
                ("7 years (SOC2 + financial compliance)", "q-opt-ret-7y")
            ],
            isMultiSelect: false
        )
    ]

    public init(
        store: AntigravitySessionStore,
        stepIndex: Int? = nil,
        isPresentedAsNativeSheet: Bool = false
    ) {
        self.store = store
        self.stepIndex = stepIndex
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var displayedSteps: [QuestionStepModel] {
        if !store.isVerificationMode && !store.questionSteps.isEmpty {
            return store.questionSteps.enumerated().map { idx, item in
                QuestionStepModel(
                    index: idx,
                    pillLabel: "\(item.stepNumber) \(item.shortTabTitle)",
                    pillTestId: "q-step-\(idx + 1)",
                    prompt: item.questionTitle,
                    options: item.options.enumerated().map { oIdx, opt in (opt, "q-opt-live-\(idx)-\(oIdx)") },
                    isMultiSelect: item.isMultiSelect
                )
            }
        }
        return steps
    }

    private var activeStep: QuestionStepModel {
        let list = displayedSteps
        return list[min(max(0, currentStepIndex), max(0, list.count - 1))]
    }

    private var hasCurrentStepAnswer: Bool {
        let hasSelection = !(selectedByStep[currentStepIndex]?.isEmpty ?? true)
        let hasWriteIn = !somethingElseText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasSelection || hasWriteIn
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                nativeLiquidGlassSheetBody
            } else {
                fullPageVerificationBody
            }
        }
        .task {
            if !store.isVerificationMode {
                // Clear ESDD fixture defaults before hydrating live agent questions so stale
                // sample option strings are never submitted to `HandleCascadeUserInteraction`.
                currentStepIndex = 0
                completedSteps = []
                selectedByStep = [:]
                somethingElseText = ""
                freeformReplyText = ""
                store.syncActiveLiveQuestionFromSteps(stepIndex: stepIndex)
            }
        }
        .onDisappear {
            voiceManager.stopRecording()
        }
    }

    // MARK: - Native Liquid Glass Modal Sheet (Live)

    private var nativeLiquidGlassSheetBody: some View {
        let activeList = displayedSteps
        let isMultiStep = activeList.count > 1
        let isLastStep = currentStepIndex >= activeList.count - 1
        let canAdvance = hasCurrentStepAnswer

        return VStack(spacing: 0) {
            // Compact sheet header (no full-page nav bar, back button, or conversation title)
            HStack(alignment: .center, spacing: 10) {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(colorScheme == .dark ? 0.16 : 0.12))
                        .frame(width: 32, height: 32)
                    Image(systemName: "list.bullet.rectangle.portrait")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
                .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 2) {
                    Text(
                        isMultiStep
                            ? lang.t(
                                "Question \(currentStepIndex + 1) of \(activeList.count)",
                                "待回答问题 · 第 \(currentStepIndex + 1)/\(activeList.count) 题"
                            )
                            : lang.t("Question Pending", "待回答问题")
                    )
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                    Text(
                        activeStep.isMultiSelect
                            ? lang.t("Select all that apply · Optional note", "可多选 · 可补充说明")
                            : lang.t("Choose one · Optional note", "单选 · 可补充说明")
                    )
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                }

                Spacer(minLength: 8)

                Button {
                    AntigravityHaptics.lightImpact()
                    store.presentedSheet = nil
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 32, height: 32)
                        .antigravityFlatLiquidGlass(in: Circle(), isInteractive: true)
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92))
                .accessibilityLabel(lang.t("Close", "关闭"))
                .accessibilityIdentifier("btn-close-question-sheet")
            }
            .padding(.horizontal, 18)
            .padding(.top, 18)
            .padding(.bottom, 12)

            ScrollView(.vertical, showsIndicators: true) {
                VStack(alignment: .leading, spacing: 14) {
                    if isMultiStep {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(activeList) { step in
                                    let isActive = step.index == currentStepIndex
                                    let isDone = (completedSteps.contains(step.index) || !(selectedByStep[step.index]?.isEmpty ?? true)) && !isActive
                                    Button {
                                        AntigravityHaptics.selection()
                                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                            currentStepIndex = step.index
                                        }
                                    } label: {
                                        HStack(spacing: 5) {
                                            if isDone {
                                                Image(systemName: "checkmark")
                                                    .font(.system(size: 10, weight: .bold))
                                                    .foregroundStyle(AntigravityTheme.statusDone)
                                            }
                                            Text(step.pillLabel)
                                                .font(.system(size: 12.5, weight: isActive ? .bold : .medium))
                                                .foregroundStyle(
                                                    isActive
                                                        ? AntigravityTheme.pillActiveForeground
                                                        : AntigravityTheme.inkSecondary
                                                )
                                                .lineLimit(1)
                                        }
                                        .padding(.horizontal, 12)
                                        .frame(minHeight: 34)
                                        .background(
                                            isActive ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceSheetChip,
                                            in: Capsule()
                                        )
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityIdentifier(step.pillTestId)
                                }
                            }
                        }
                    }

                    Text(activeStep.prompt)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true)

                    if !activeStep.options.isEmpty {
                        VStack(spacing: 8) {
                            ForEach(activeStep.options, id: \.title) { option in
                                sheetOptionRow(title: option.title, testId: option.testId)
                            }
                        }
                    }

                    // Single unified write-in input with leading edit icon (no mic button)
                    HStack(alignment: .center, spacing: 10) {
                        Image(systemName: "pencil")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .accessibilityHidden(true)

                        TextField(
                            lang.t("Something else...", "其他补充..."),
                            text: $somethingElseText,
                            axis: .vertical
                        )
                        .font(.system(size: 15))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1...3)
                        .submitLabel(.send)
                        .onSubmit {
                            if hasCurrentStepAnswer {
                                advanceOrSubmit(activeList: activeList)
                            }
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .frame(minHeight: 48)
                    .antigravityGlassSheetCard(cornerRadius: 15)
                    .accessibilityIdentifier("q-input-something-else")
                }
                .padding(.horizontal, 18)
                .padding(.top, 2)
                .padding(.bottom, 14)
            }

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            HStack(spacing: 10) {
                if isMultiStep && currentStepIndex > 0 {
                    Button {
                        AntigravityHaptics.lightImpact()
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            currentStepIndex -= 1
                        }
                    } label: {
                        Text(lang.t("Back", "上一步"))
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, 20)
                            .frame(minWidth: 84, minHeight: 46)
                            .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .accessibilityIdentifier("q-btn-back")
                }

                Button {
                    advanceOrSubmit(activeList: activeList)
                } label: {
                    Text(isLastStep ? lang.t("Submit", "提交回答") : lang.t("Next", "下一步"))
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(canAdvance ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkMuted)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .background(
                            canAdvance ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfaceSheetChip,
                            in: Capsule()
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97))
                .disabled(!canAdvance)
                .accessibilityIdentifier("q-btn-next")
            }
            .padding(.horizontal, 18)
            .padding(.top, 12)
            .padding(.bottom, 16)
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
    }

    private func advanceOrSubmit(activeList: [QuestionStepModel]) {
        AntigravityHaptics.lightImpact()
        completedSteps.insert(currentStepIndex)
        if currentStepIndex < activeList.count - 1 {
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                currentStepIndex += 1
            }
        } else {
            submitStructuredAnswers()
        }
    }

    private func sheetOptionRow(title: String, testId: String) -> some View {
        let stepSelections = selectedByStep[currentStepIndex] ?? []
        let isSelected = stepSelections.contains(title)
        let rowShape = RoundedRectangle(cornerRadius: 15, style: .continuous)

        return Button {
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                var updated = selectedByStep[currentStepIndex] ?? []
                if isSelected {
                    updated.remove(title)
                } else if activeStep.isMultiSelect {
                    updated.insert(title)
                } else {
                    updated = [title]
                }
                selectedByStep[currentStepIndex] = updated
            }
        } label: {
            HStack(spacing: 12) {
                if activeStep.isMultiSelect {
                    if isSelected {
                        ZStack {
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 22, height: 22)
                            Image(systemName: "checkmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        }
                    } else {
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                            .frame(width: 22, height: 22)
                    }
                } else {
                    ZStack {
                        Circle()
                            .stroke(
                                isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary.opacity(0.45),
                                lineWidth: isSelected ? 1.75 : 1.5
                            )
                            .frame(width: 20, height: 20)
                        if isSelected {
                            Circle()
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 10, height: 10)
                        }
                    }
                }

                Text(title)
                    .font(.system(size: 14.5, weight: isSelected ? .semibold : .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.leading)

                Spacer(minLength: 4)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .frame(minHeight: 48, alignment: .leading)
            .background {
                if isSelected {
                    rowShape
                        .fill(AntigravityTheme.surfaceSelectionTint)
                        .overlay(rowShape.strokeBorder(AntigravityTheme.accentPeriwinkle, lineWidth: 1.5))
                } else {
                    Color.clear
                        .antigravityGlassSheetCard(cornerRadius: 15)
                }
            }
            .contentShape(rowShape)
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier(testId)
    }

    // MARK: - Static ESDD Full-Page Verification Layout

    private var fullPageVerificationBody: some View {
        VStack(spacing: 0) {
            topNavigationBar

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            AntigravityDuoFoldedSplitContainer {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        // Assistant Intro
                        HStack(alignment: .top, spacing: 10) {
                            Image(systemName: "eye")
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .padding(.top, 4)

                            Text(
                                (!store.isVerificationMode && !store.questionSteps.isEmpty)
                                    ? lang.t("Agent needs your clarification before continuing. Tap options below or reply in your own words.", "Agent 需要你的确认才能继续。点击下方选项，或直接输入你的回复。")
                                    : lang.t("Before I draft the plan I need three decisions. Tap to answer — you can also reply in your own words.", "在起草方案前需要你确认三项决策。可点击选项作答，或直接输入说明。")
                            )
                                .font(.system(size: 15))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineSpacing(3)
                                .fixedSize(horizontal: false, vertical: true)
                        }

                        // Interactive Structured Question Card
                        questionWizardCard
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                    .antigravityReadableContentWidth()
                }
            } secondary: {
                // Bottom `Reply in your own words` + Mic Bar
                freeformComposerBar
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .antigravityReadableContentWidth()
            }
        }
        .background(AntigravityTheme.canvasObsidian)
    }

    // MARK: - Top Navigation Bar

    private var topNavigationBar: some View {
        let navTitle = (!store.isVerificationMode ? store.activeSummary?.title : nil) ?? "Audit log for admin actions"
        let rawProject = store.activeSummary?.projectSlug ?? ""
        let projectLabel = AntigravityCloudDetector.displayProjectLabel(
            rawProject,
            fallback: lang.t(AntigravityCloudDetector.noProjectDisplayName, "最近")
        )
        let navSub = !store.isVerificationMode
            ? "\(projectLabel) · \(lang.t("/plan interview", "/plan 需求确认")) · \(store.selectedModelConfig.displayName)"
            : "ledger-svc · /plan interview · Gemini 4 Neon"

        return HStack(spacing: 8) {
            AntigravityBackButton(
                diameter: 38,
                iconSize: 15.5,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-back-from-question"
            ) {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(navTitle)
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(navSub)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }

            Spacer()

            Button {
                store.presentedSheet = nil
                store.currentRoute = .chatAndComposer
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
        }
        .padding(.leading, 12)
        .padding(.trailing, 6)
        .padding(.vertical, 4)
    }

    // MARK: - Interactive Question Wizard Card

    private var questionWizardCard: some View {
        let activeList = displayedSteps
        return VStack(alignment: .leading, spacing: 12) {
            // Step Pills (`✓ 1 Storage`, `2 Actions`, `3 Retention` or live steps)
            HStack(spacing: 8) {
                ForEach(activeList) { step in
                    let isActive = step.index == currentStepIndex
                    let isDone = completedSteps.contains(step.index) && !isActive
                    Button {
                        currentStepIndex = step.index
                    } label: {
                        HStack(spacing: 5) {
                            if isDone {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundStyle(AntigravityTheme.statusDone)
                            }
                            Text(step.pillLabel)
                                .font(.system(size: 12.5, weight: isActive ? .bold : .medium))
                                .foregroundStyle(
                                    isActive
                                        ? AntigravityTheme.pillActiveForeground
                                        : AntigravityTheme.inkSecondary
                                )
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(isActive ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfaceBadge)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier(step.pillTestId)
                }
            }

            // Question Metadata & Heading
            VStack(alignment: .leading, spacing: 4) {
                Text(
                    activeStep.isMultiSelect
                        ? lang.t(
                            "Question \(currentStepIndex + 1) of \(max(1, activeList.count)) · Select all that apply",
                            "第 \(currentStepIndex + 1) / \(max(1, activeList.count)) 题 · 可多选"
                        )
                        : lang.t(
                            "Question \(currentStepIndex + 1) of \(max(1, activeList.count)) · Choose one option",
                            "第 \(currentStepIndex + 1) / \(max(1, activeList.count)) 题 · 单选"
                        )
                )
                    .font(.system(size: 13))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                Text(activeStep.prompt)
                    .font(.system(size: 18.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
            }

            // Multi-Select Option Cards
            VStack(spacing: 9) {
                ForEach(activeStep.options, id: \.title) { option in
                    optionCheckboxRow(title: option.title, testId: option.testId)
                }
            }

            // Dashed `✏️ Something else...` Input
            HStack(spacing: 10) {
                Image(systemName: "pencil")
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                TextField(lang.t("Something else...", "其他补充..."), text: $somethingElseText)
                    .font(.system(size: 15))
                    .foregroundStyle(AntigravityTheme.inkReading)
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(
                        AntigravityTheme.inkSecondary.opacity(0.35),
                        style: StrokeStyle(lineWidth: 1, dash: [5, 4])
                    )
            )
            .accessibilityIdentifier("q-input-something-else")

            // Footer `Back` + Periwinkle `Next`
            HStack(spacing: 10) {
                Button {
                    if currentStepIndex > 0 {
                        currentStepIndex -= 1
                    }
                } label: {
                    Text(lang.t("Back", "上一步"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 22)
                        .frame(minWidth: 88, minHeight: 48)
                        .background(AntigravityTheme.surfaceBadge)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("q-btn-back")

                Button {
                    completedSteps.insert(currentStepIndex)
                    if currentStepIndex < activeList.count - 1 {
                        currentStepIndex += 1
                    } else {
                        submitStructuredAnswers()
                    }
                } label: {
                    Text(currentStepIndex < activeList.count - 1 ? lang.t("Next", "下一步") : lang.t("Submit", "提交"))
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(AntigravityTheme.accentPeriwinkle)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("q-btn-next")
            }
            .padding(.top, 2)
        }
        .padding(16)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private func optionCheckboxRow(title: String, testId: String) -> some View {
        let stepSelections = selectedByStep[currentStepIndex] ?? []
        let isSelected = stepSelections.contains(title)

        return Button {
            var updated = selectedByStep[currentStepIndex] ?? []
            if isSelected {
                updated.remove(title)
            } else if activeStep.isMultiSelect {
                updated.insert(title)
            } else {
                updated = [title]
            }
            selectedByStep[currentStepIndex] = updated
        } label: {
            HStack(spacing: 12) {
                if isSelected {
                    ZStack {
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .fill(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 22, height: 22)
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    }
                } else {
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
                        .frame(width: 22, height: 22)
                }

                Text(title)
                    .font(.system(size: 15, weight: isSelected ? .semibold : .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.leading)

                Spacer()
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 50)
            .background(isSelected ? AntigravityTheme.surfaceSelectionTint : AntigravityTheme.surfaceSubtleBox)
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(
                        isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.cardBorder,
                        lineWidth: isSelected ? 1.5 : 1
                    )
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(testId)
    }

    // MARK: - Bottom Freeform Composer Bar

    private var freeformComposerBar: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let voiceErr = voiceManager.errorMessage {
                Text(voiceErr)
                    .font(.system(size: 11.5))
                    .foregroundStyle(AntigravityTheme.statusWaiting)
                    .padding(.horizontal, 10)
            }
            HStack(spacing: 10) {
                TextField(
                    lang.t("Reply in your own words", "直接输入你的回复"),
                    text: Binding(
                        get: { freeformReplyText },
                        set: { newValue in
                            let previous = freeformReplyText
                            freeformReplyText = newValue
                            if newValue != previous {
                                voiceManager.handleDraftTextChanged(newValue)
                            }
                        }
                    )
                )
                    .font(.system(size: 15))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .onChange(of: freeformReplyText) { _, newValue in
                        voiceManager.handleDraftTextChanged(newValue)
                    }
                    .onSubmit {
                        submitFreeformReply()
                    }

                Button {
                    let hasTypedText = !freeformReplyText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    if hasTypedText && !voiceManager.isRecording && !voiceManager.isStarting && !voiceManager.isRefining {
                        submitFreeformReply()
                    } else {
                        let contextHint = [freeformReplyText, activeStep.prompt]
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                            .joined(separator: " ")
                        voiceManager.toggleRecording(
                            existingDraft: freeformReplyText,
                            appLanguage: lang,
                            contextTextHint: contextHint.isEmpty ? nil : contextHint
                        ) { updatedDraft in
                            freeformReplyText = updatedDraft
                        }
                    }
                } label: {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.surfaceBadge)
                            .frame(width: 36, height: 36)
                        Image(systemName: voiceManager.isRecording ? "stop.fill" : "mic")
                            .font(.system(size: voiceManager.isRecording ? 12 : 15, weight: .medium))
                            .foregroundStyle(
                                voiceManager.isRecording
                                    ? AntigravityTheme.statusError
                                    : (voiceManager.isStarting || voiceManager.isRefining
                                        ? AntigravityTheme.accentPeriwinkle
                                        : AntigravityTheme.inkLabel)
                            )
                    }
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                }
                .buttonStyle(.plain)
                .contextMenu {
                    Section(lang.t("Voice Dictation Language", "语音识别语言")) {
                        ForEach(VoiceDictationLanguage.allCases) { option in
                            Button {
                                let contextHint = [freeformReplyText, activeStep.prompt]
                                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                                    .filter { !$0.isEmpty }
                                    .joined(separator: " ")
                                voiceManager.selectLanguage(
                                    option,
                                    existingDraft: freeformReplyText,
                                    appLanguage: lang,
                                    contextTextHint: contextHint.isEmpty ? nil : contextHint
                                ) { updatedDraft in
                                    freeformReplyText = updatedDraft
                                }
                            } label: {
                                if voiceManager.preferredLanguage == option {
                                    Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                                } else {
                                    Text(option.localizedTitle(for: lang))
                                }
                            }
                        }
                    }
                }
            }
            .padding(.leading, 16)
            .padding(.trailing, 6)
            .frame(minHeight: 50)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                Capsule()
                    .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(Capsule())
        }
        .accessibilityIdentifier("composer-freeform-reply")
    }

    private func submitStructuredAnswers() {
        voiceManager.stopRecording()
        let orderedIndices = displayedSteps.map(\.index)
        var answers: [String] = []
        for idx in orderedIndices {
            if let selected = selectedByStep[idx] {
                let orderedForStep = displayedSteps[idx].options.map(\.title).filter { selected.contains($0) }
                if orderedForStep.isEmpty {
                    answers.append(contentsOf: selected.sorted())
                } else {
                    answers.append(contentsOf: orderedForStep)
                }
            }
        }
        let trimmedWriteIn = somethingElseText.trimmingCharacters(in: .whitespacesAndNewlines)
        if let waiting = store.waitingStep(at: stepIndex) {
            store.resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(
                    selectedOptions: answers,
                    customWriteIn: trimmedWriteIn.isEmpty ? nil : trimmedWriteIn
                ),
                stepOverride: waiting
            )
        }
        store.presentedSheet = nil
        if !isPresentedAsNativeSheet {
            store.currentRoute = .chatAndComposer
        }
    }

    private func submitFreeformReply() {
        voiceManager.stopRecording()
        let trimmed = freeformReplyText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        freeformReplyText = ""
        if let waiting = store.waitingStep(at: stepIndex) {
            store.resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: [], customWriteIn: trimmed),
                stepOverride: waiting
            )
        } else {
            store.composerDraftText = trimmed
            store.sendCurrentDraft()
        }
        store.presentedSheet = nil
        if !isPresentedAsNativeSheet {
            store.currentRoute = .chatAndComposer
        }
    }
}
