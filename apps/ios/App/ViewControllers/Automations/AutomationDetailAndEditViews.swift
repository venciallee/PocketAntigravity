import SwiftUI
import AntigravityData

/// State `UE06B_AUTOMATION_DETAIL`: Automation detail screen (`docs/ue/ios/ios-automation-detail.png`).
/// Shows status badge, Run Now / Pause actions, Prompt card, Schedule metadata card,
/// and Recent Runs history with inline Retry for failed executions.
public struct AutomationDetailView: View {
    @Bindable public var store: AntigravitySessionStore
    public var automationId: String?
    public var onBack: (() -> Void)?
    public var onEdit: ((String) -> Void)?

    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var isPresentingEditSheet: Bool = false
    @State private var isShowingDeleteConfirm: Bool = false

    public init(
        store: AntigravitySessionStore,
        automationId: String? = nil,
        onBack: (() -> Void)? = nil,
        onEdit: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.automationId = automationId
        self.onBack = onBack
        self.onEdit = onEdit
    }

    private var item: AutomationItem {
        if let automationId,
           let match = store.automations.first(where: { $0.id == automationId }) {
            return match
        }
        if let selected = store.selectedAutomation {
            return selected
        }
        return AutomationItem(
            id: "auto-nightly-audit",
            title: "Nightly dependency audit",
            projectSlug: "ledger-svc",
            scheduleSummary: "ledger-svc · Daily at 02:00 · Flash",
            section: .scheduled,
            nextRunText: "Tonight, 2:00 AM (GMT+8:00)",
            lastRunText: "Succeeded · 22h ago",
            prompt: "Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest.",
            modelLabel: "Flash",
            repeatsLabel: "Every day · 2:00 AM",
            timeLabel: "2:00 AM",
            timezoneLabel: "GMT+8:00",
            recentRuns: [
                AutomationRunRecord(
                    id: "run-1",
                    status: .succeeded,
                    relativeTimeLabel: "22h ago",
                    summaryText: "No vulnerable modules · 2 patch bumps",
                    cascadeId: "cas-rate-limiter"
                ),
                AutomationRunRecord(
                    id: "run-2",
                    status: .needsReview,
                    relativeTimeLabel: "2d ago",
                    summaryText: "PR for golang.org/x/net waiting",
                    cascadeId: "cas-flaky-settlement"
                ),
                AutomationRunRecord(
                    id: "run-3",
                    status: .failed,
                    relativeTimeLabel: "3d ago",
                    summaryText: "Google sign-in expired",
                    cascadeId: nil
                )
            ]
        )
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isPaused: Bool {
        item.section == .paused || !item.isEnabled
    }

    private var triggerLabel: String {
        item.section == .alwaysOn ? lang.t("Always on", "常驻运行") : lang.t("Schedule", "定时触发")
    }

    private var statusBadgeTitle: String {
        if isPaused {
            return lang.t("Paused", "已暂停")
        }
        return item.section == .alwaysOn
            ? lang.t("Always on · Active", "常驻 · 运行中")
            : lang.t("Scheduled · Active", "定时 · 运行中")
    }

    private var displayNextRun: String {
        if item.nextRunText == "Paused" {
            return lang.t("Paused", "已暂停")
        }
        if item.nextRunText.contains("GMT") || item.nextRunText.contains("PDT") {
            return item.nextRunText
        }
        if item.nextRunText == "Tonight, 02:00" {
            return "Tonight, 2:00 AM (GMT+8:00)"
        }
        return "\(item.nextRunText) (\(item.timezoneLabel))"
    }

    private var displayRepeats: String {
        if item.repeatsLabel.contains("·") {
            return item.repeatsLabel
        }
        if item.repeatsLabel.caseInsensitiveCompare("Daily") == .orderedSame {
            return "Every day · 2:00 AM"
        }
        return "\(item.repeatsLabel) · \(item.timeLabel)"
    }

    private var displayedRecentRuns: [AutomationRunRecord] {
        if !item.recentRuns.isEmpty {
            return item.recentRuns
        }
        return [
            AutomationRunRecord(
                id: "run-1",
                status: .succeeded,
                relativeTimeLabel: "22h ago",
                summaryText: "No vulnerable modules · 2 patch bumps",
                cascadeId: item.lastRunCascadeId ?? "cas-rate-limiter"
            ),
            AutomationRunRecord(
                id: "run-2",
                status: .needsReview,
                relativeTimeLabel: "2d ago",
                summaryText: "PR for golang.org/x/net waiting",
                cascadeId: "cas-flaky-settlement"
            ),
            AutomationRunRecord(
                id: "run-3",
                status: .failed,
                relativeTimeLabel: "3d ago",
                summaryText: "Google sign-in expired",
                cascadeId: nil
            )
        ]
    }

    public var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 14) {
                headerSection
                actionButtonsRow
                promptCard
                scheduleMetadataCard
                recentRunsSection
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 28)
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            topNavBar
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        if let onEdit {
                            onEdit(item.id)
                        } else {
                            isPresentingEditSheet = true
                        }
                    } label: {
                        Label(lang.t("Edit", "编辑"), systemImage: "pencil")
                    }
                    .accessibilityIdentifier("toolbar-edit-automation")
                }
                .antigravityDuoToolbarVisibilityPriority(.high)

                ToolbarItem(placement: .primaryAction) {
                    Button {
                        store.triggerAutomationNow(item.id)
                    } label: {
                        Label(lang.t("Run Now", "立即运行"), systemImage: "play.fill")
                    }
                    .accessibilityIdentifier("toolbar-run-automation")
                }
                .antigravityDuoToolbarVisibilityPriority(.automatic)

                #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                if #available(iOS 27.0, *) {
                    ToolbarOverflowMenu {
                        automationOverflowMenuActions
                    }
                } else {
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            automationOverflowMenuActions
                        } label: {
                            Label(lang.t("Actions", "更多操作"), systemImage: "ellipsis")
                        }
                    }
                }
                #else
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        automationOverflowMenuActions
                    } label: {
                        Label(lang.t("Actions", "更多操作"), systemImage: "ellipsis")
                    }
                }
                #endif
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-detail-screen")
        .sheet(isPresented: $isPresentingEditSheet) {
            AutomationEditSheetView(
                store: store,
                automationId: item.id,
                onDismiss: {
                    isPresentingEditSheet = false
                },
                onDeleted: {
                    isPresentingEditSheet = false
                    if let onBack {
                        onBack()
                    } else {
                        store.activeRoute = .tabRoot
                    }
                }
            )
            .presentationDetents([.large])
            .presentationDragIndicator(.visible)
        }
        .alert(
            lang.t("Delete Task", "删除任务"),
            isPresented: $isShowingDeleteConfirm
        ) {
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteAutomation(item.id)
                if let onBack {
                    onBack()
                } else {
                    store.selectedTab = .automations
                    store.activeRoute = .tabRoot
                }
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
        } message: {
            Text(
                lang.t(
                    "Are you sure you want to delete \"\(item.title)\"? Existing conversation history will remain intact.",
                    "确定要删除“\(item.title)”吗？已有对话记录将保留。"
                )
            )
        }
    }

    @ViewBuilder
    private var automationOverflowMenuActions: some View {
        Button {
            if isPaused {
                store.resumeAutomation(item.id)
            } else {
                store.pauseAutomation(item.id)
            }
        } label: {
            Label(
                isPaused ? lang.t("Resume", "恢复") : lang.t("Pause", "暂停"),
                systemImage: isPaused ? "play.circle" : "pause.circle"
            )
        }
        .accessibilityIdentifier("toolbar-pause-automation")

        Button(role: .destructive) {
            isShowingDeleteConfirm = true
        } label: {
            Label(lang.t("Delete", "删除"), systemImage: "trash")
        }
        .accessibilityIdentifier("toolbar-delete-automation")
    }

    private var topNavBar: some View {
        AntigravityFloatingBackBar(
            backAccessibilityLabel: lang.t("Back", "返回"),
            backAccessibilityIdentifier: "btn-back-automations",
            onBack: {
                if let onBack {
                    onBack()
                } else {
                    store.selectedTab = .automations
                    store.activeRoute = .tabRoot
                }
            }
        ) {
            HStack(spacing: 8) {
                Button {
                    if let onEdit {
                        onEdit(item.id)
                    } else {
                        isPresentingEditSheet = true
                    }
                } label: {
                    Text(lang.t("Edit", "编辑"))
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 40)
                        .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
                        .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .trailing)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-edit-automation")

                Menu {
                    Button(role: .destructive) {
                        isShowingDeleteConfirm = true
                    } label: {
                        Label(lang.t("Delete", "删除"), systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .rotationEffect(.degrees(90))
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: 40, height: 40)
                        .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(lang.t("Actions", "更多操作"))
                .accessibilityIdentifier("btn-detail-overflow-automation")
            }
        }
    }

    private var headerSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(item.title)
                .font(.system(size: 29, weight: .bold))
                .tracking(-0.4)
                .foregroundStyle(AntigravityTheme.textPrimary)
                .accessibilityIdentifier("automation-detail-title")

            HStack(spacing: 10) {
                HStack(spacing: 6) {
                    Circle()
                        .fill(isPaused ? AntigravityTheme.textSecondary : AntigravityTheme.statusDone)
                        .frame(width: 7, height: 7)
                    Text(statusBadgeTitle)
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(isPaused ? AntigravityTheme.textSecondary : AntigravityTheme.statusDone)
                }
                .padding(.horizontal, 11)
                .padding(.vertical, 5)
                .background(
                    Capsule()
                        .fill(isPaused ? AntigravityTheme.surfaceElevated : AntigravityTheme.statusDone.opacity(0.14))
                )
                .accessibilityIdentifier("automation-detail-status-badge")

                Text("\(item.projectSlug) · \(item.modelLabel ?? "Flash")")
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .lineLimit(1)
            }
        }
    }

    private var actionButtonsRow: some View {
        HStack(spacing: 10) {
            Button {
                store.triggerAutomationNow(item.id)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 12, weight: .bold))
                    Text(item.isRunningNow ? lang.t("Running...", "运行中...") : lang.t("Run Now", "立即运行"))
                        .font(.system(size: 16, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-automation-run-now")

            Button {
                if isPaused {
                    store.resumeAutomation(item.id)
                } else {
                    store.pauseAutomation(item.id)
                }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: isPaused ? "play.fill" : "pause")
                        .font(.system(size: 12, weight: .bold))
                    Text(isPaused ? lang.t("Resume", "恢复") : lang.t("Pause", "暂停"))
                        .font(.system(size: 16, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.textPrimary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Capsule().fill(AntigravityTheme.surfacePopover))
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-automation-pause-toggle")
        }
        .padding(.top, 2)
    }

    private var promptCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(lang.t("PROMPT", "提示词"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            Text(item.prompt)
                .font(.system(size: 15.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .lineSpacing(3.5)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityIdentifier("automation-detail-prompt-card")
    }

    private var scheduleMetadataCard: some View {
        VStack(spacing: 0) {
            metadataRow(label: lang.t("Trigger", "触发方式"), value: triggerLabel)
            Divider()
                .overlay(AntigravityTheme.subtleDivider)
                .padding(.horizontal, 16)
            metadataRow(label: lang.t("Repeats", "重复频率"), value: displayRepeats)
            Divider()
                .overlay(AntigravityTheme.subtleDivider)
                .padding(.horizontal, 16)
            metadataRow(label: lang.t("Next run", "下次运行"), value: displayNextRun)
        }
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityIdentifier("automation-detail-schedule-card")
    }

    private func metadataRow(label: String, value: String) -> some View {
        HStack(spacing: 12) {
            Text(label)
                .font(.system(size: 15.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.textPrimary)
            Spacer(minLength: 8)
            Text(value)
                .font(.system(size: 15.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.textSecondary)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 48)
    }

    private var recentRunsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(lang.t("RECENT RUNS", "近期运行"))
                    .font(.system(size: 11.5, weight: .semibold))
                    .tracking(0.8)
                    .foregroundStyle(AntigravityTheme.textMuted)
                Spacer()
                Text(lang.t("Each run opens a new conversation", "每次运行都会开启新对话"))
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textMuted)
            }
            .padding(.horizontal, 2)
            .padding(.top, 2)

            VStack(spacing: 0) {
                ForEach(Array(displayedRecentRuns.enumerated()), id: \.element.id) { idx, run in
                    recentRunRow(run)
                    if idx < displayedRecentRuns.count - 1 {
                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.leading, 46)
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

    @ViewBuilder
    private func recentRunRow(_ run: AutomationRunRecord) -> some View {
        let titleColor: Color = {
            switch run.status {
            case .succeeded: return AntigravityTheme.textPrimary
            case .needsReview: return AntigravityTheme.statusWaiting
            case .failed: return AntigravityTheme.statusError
            case .running: return AntigravityTheme.accentPeriwinkle
            }
        }()

        HStack(spacing: 12) {
            Group {
                switch run.status {
                case .succeeded:
                    Image(systemName: "checkmark")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.statusDone)
                case .needsReview:
                    Circle()
                        .fill(AntigravityTheme.statusWaiting)
                        .frame(width: 9, height: 9)
                case .failed:
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(AntigravityTheme.statusError)
                case .running:
                    ProgressView()
                        .controlSize(.mini)
                        .tint(AntigravityTheme.accentPeriwinkle)
                }
            }
            .frame(width: 22)

            VStack(alignment: .leading, spacing: 2.5) {
                Text("\(run.status.localizedTitle(for: lang)) · \(AppLocalizationFormatter.localizeRelativeTime(run.relativeTimeLabel, language: lang))")
                    .font(.system(size: 15.5, weight: .medium))
                    .foregroundStyle(titleColor)
                Text(run.summaryText)
                    .font(.system(size: 13.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .lineLimit(1)
            }
            .contentShape(Rectangle())
            .onTapGesture {
                if let cid = run.cascadeId, !cid.isEmpty {
                    store.selectCascade(cid)
                }
            }

            Spacer(minLength: 8)

            if run.status == .failed {
                Button {
                    store.retryAutomationRun(automationId: item.id, runId: run.id)
                } label: {
                    Text(lang.t("Retry", "重试"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .padding(.horizontal, 16)
                        .frame(minHeight: 34)
                        .background(Capsule().fill(AntigravityTheme.surfacePopover))
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-retry-run-\(run.id)")
            } else {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textMuted)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 13)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-run-row-\(run.id)")
    }
}

/// State `UE06C_AUTOMATION_EDIT`: Edit Automation bottom sheet (`docs/ue/ios/ios-automation-edit.png`).
public struct AutomationEditSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var automationId: String?
    public var onDismiss: (() -> Void)?
    public var onDeleted: (() -> Void)?
    @Environment(\.dismiss) private var dismiss

    private let repeatOptions = ["Every hour", "Every day", "Weekdays", "Every week"]
    private let isAlwaysOnAutomation: Bool

    @State private var nameText: String
    @State private var promptText: String
    @State private var selectedProjectSlug: String
    @State private var selectedRepeat: String
    @State private var selectedTimeLabel: String
    @State private var selectedModelArg: String?
    @State private var selectedModelLabel: String
    @State private var isShowingDeleteConfirm: Bool = false

    public init(
        store: AntigravitySessionStore,
        automationId: String? = nil,
        onDismiss: (() -> Void)? = nil,
        onDeleted: (() -> Void)? = nil
    ) {
        self.store = store
        self.automationId = automationId
        self.onDismiss = onDismiss
        self.onDeleted = onDeleted

        let target = (automationId.flatMap { id in store.automations.first(where: { $0.id == id }) })
            ?? store.selectedAutomation
        let initialName = target?.title ?? "Nightly dependency audit"
        let initialPrompt = target?.prompt
            ?? "Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest."
        let initialProject = target?.projectSlug ?? "ledger-svc"
        self.isAlwaysOnAutomation = (target?.section == .alwaysOn)
        let initialRepeat: String = {
            let raw = target?.repeatsLabel.lowercased() ?? "every day"
            if raw.contains("hour") { return "Every hour" }
            if raw.contains("weekday") { return "Weekdays" }
            if raw.contains("week") { return "Every week" }
            return "Every day"
        }()
        let initialTime = target?.timeLabel.isEmpty == false ? (target?.timeLabel ?? "2:00 AM") : "2:00 AM"
        let normalizedTime = initialTime == "02:00" ? "2:00 AM" : initialTime

        let enabledModels = store.availableModels.filter { !$0.isDisabled }
        let rawModelLabel = target?.modelLabel?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let matchedModel = enabledModels.first(where: {
            $0.modelId.caseInsensitiveCompare(rawModelLabel) == .orderedSame
                || $0.displayName.caseInsensitiveCompare(rawModelLabel) == .orderedSame
                || $0.canonicalDisplayName.caseInsensitiveCompare(rawModelLabel) == .orderedSame
        })
        let initialModelArg: String? = matchedModel?.modelId
        let initialModelLabel: String = matchedModel?.displayName ?? store.selectedModelConfig.displayName

        self._nameText = State(initialValue: initialName)
        self._promptText = State(initialValue: initialPrompt)
        self._selectedProjectSlug = State(initialValue: initialProject)
        self._selectedRepeat = State(initialValue: initialRepeat)
        self._selectedTimeLabel = State(initialValue: normalizedTime)
        self._selectedModelArg = State(initialValue: initialModelArg)
        self._selectedModelLabel = State(initialValue: initialModelLabel)
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private func localizedRepeatLabel(_ opt: String) -> String {
        switch opt {
        case "Every hour": return lang.t("Every hour", "每小时")
        case "Every day": return lang.t("Every day", "每天")
        case "Weekdays": return lang.t("Weekdays", "工作日")
        case "Every week": return lang.t("Every week", "每周")
        default: return opt
        }
    }

    private var targetAutomationId: String {
        automationId ?? store.selectedAutomationId
    }

    private var selectableProjects: [String] {
        let names = store.projects.map(\.name).filter { !$0.isEmpty }
        if names.isEmpty {
            return ["ledger-svc", "acme/web-console"]
        }
        return names.contains(selectedProjectSlug) ? names : ([selectedProjectSlug] + names)
    }

    private var enabledModels: [CascadeModelConfig] {
        store.availableModels.filter { !$0.isDisabled }
    }

    private var parsedHourMinute: (hour: Int, minute: Int) {
        let trimmed = selectedTimeLabel.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let isPM = trimmed.hasSuffix("PM")
        let isAM = trimmed.hasSuffix("AM")
        let numeric = trimmed
            .replacingOccurrences(of: "AM", with: "")
            .replacingOccurrences(of: "PM", with: "")
            .trimmingCharacters(in: .whitespaces)
        let parts = numeric.split(separator: ":")
        guard let rawHour = parts.first.flatMap({ Int($0) }) else { return (2, 0) }
        let minute = parts.count > 1 ? (Int(parts[1]) ?? 0) : 0
        var hour = rawHour
        if isPM && hour < 12 { hour += 12 }
        if isAM && hour == 12 { hour = 0 }
        return (min(max(hour, 0), 23), min(max(minute, 0), 59))
    }

    private var cronForSelection: String {
        let tzId = TimeZone.current.identifier
        let (hour, minute) = parsedHourMinute
        switch selectedRepeat {
        case "Every hour": return "CRON_TZ=\(tzId) \(minute) * * * *"
        case "Weekdays": return "CRON_TZ=\(tzId) \(minute) \(hour) * * 1-5"
        case "Every week": return "CRON_TZ=\(tzId) \(minute) \(hour) * * 1"
        default: return "CRON_TZ=\(tzId) \(minute) \(hour) * * *"
        }
    }

    public var body: some View {
        VStack(spacing: 0) {
            // Sheet Grabber
            Capsule()
                .fill(AntigravityTheme.inkMuted.opacity(0.6))
                .frame(width: 38, height: 4.5)
                .padding(.top, 10)
                .padding(.bottom, 8)

            // Header: Cancel | Edit Automation | Save
            HStack {
                Button {
                    closeSheet()
                } label: {
                    Text(lang.t("Cancel", "取消"))
                        .font(.system(size: 16.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textBody)
                        .frame(minWidth: 64, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-cancel-automation-edit")

                Spacer()

                Text(lang.t("Edit Automation", "编辑自动化"))
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.textPrimary)

                Spacer()

                Button {
                    saveChanges()
                } label: {
                    Text(lang.t("Save", "保存"))
                        .font(.system(size: 16.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(minWidth: 64, minHeight: AntigravityTheme.minTouchTargetPt, alignment: .trailing)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-save-automation-edit")
            }
            .padding(.horizontal, 18)
            .padding(.bottom, 10)

            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 14) {
                    // Name & Prompt Card
                    VStack(spacing: 0) {
                        HStack(alignment: .center, spacing: 14) {
                            Text(lang.t("Name", "名称"))
                                .font(.system(size: 14.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                                .frame(width: 60, alignment: .leading)
                            TextField(lang.t("Automation name", "自动化名称"), text: $nameText)
                                .font(.system(size: 15.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                                .accessibilityIdentifier("field-automation-name")
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 13)

                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.horizontal, 14)

                        HStack(alignment: .top, spacing: 14) {
                            Text(lang.t("Prompt", "提示词"))
                                .font(.system(size: 14.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                                .frame(width: 60, alignment: .leading)
                                .padding(.top, 2)
                            TextField(lang.t("What should this automation do?", "此自动化任务需要做什么？"), text: $promptText, axis: .vertical)
                                .lineLimit(3...6)
                                .font(.system(size: 15.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                                .lineSpacing(3)
                                .accessibilityIdentifier("field-automation-prompt")
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 13)
                    }
                    .background(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(AntigravityTheme.surfaceElevated)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )

                    // Project & Read-Only Trigger Card
                    VStack(spacing: 0) {
                        HStack {
                            Text(lang.t("Project", "项目"))
                                .font(.system(size: 15.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Spacer()
                            Menu {
                                ForEach(selectableProjects, id: \.self) { slug in
                                    Button {
                                        selectedProjectSlug = slug
                                    } label: {
                                        if slug == selectedProjectSlug {
                                            Label(slug, systemImage: "checkmark")
                                        } else {
                                            Text(slug)
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(selectedProjectSlug)
                                        .font(.system(size: 15.5, weight: .regular))
                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                    Image(systemName: "chevron.up.chevron.down")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                }
                            }
                            .accessibilityIdentifier("picker-automation-project")
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 48)

                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.horizontal, 14)

                        HStack {
                            Text(lang.t("Trigger", "触发方式"))
                                .font(.system(size: 15.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Spacer()
                            HStack(spacing: 6) {
                                Image(systemName: isAlwaysOnAutomation ? "bolt.fill" : "clock")
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                Text(
                                    isAlwaysOnAutomation
                                        ? lang.t("Always on", "常驻")
                                        : lang.t("Scheduled", "定时执行")
                                )
                                .font(.system(size: 15, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                            .accessibilityIdentifier("label-automation-trigger")
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 48)
                    }
                    .background(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(AntigravityTheme.surfaceElevated)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )

                    // REPEATS & Time (Scheduled automations only)
                    if !isAlwaysOnAutomation {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(lang.t("REPEATS", "重复频率"))
                                .font(.system(size: 11.5, weight: .semibold))
                                .tracking(0.8)
                                .foregroundStyle(AntigravityTheme.textMuted)
                                .padding(.leading, 2)

                            HStack(spacing: 6) {
                                ForEach(repeatOptions, id: \.self) { opt in
                                    let isSelected = (selectedRepeat == opt)
                                    Button {
                                        selectedRepeat = opt
                                    } label: {
                                        Text(localizedRepeatLabel(opt))
                                            .font(.system(size: 13, weight: isSelected ? .semibold : .regular))
                                            .foregroundStyle(isSelected ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.82)
                                            .frame(maxWidth: .infinity, minHeight: 40)
                                            .background(
                                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                    .fill(isSelected ? AntigravityTheme.surfaceSelectionTint : AntigravityTheme.surfaceElevated)
                                            )
                                            .overlay(
                                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                    .strokeBorder(
                                                        isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.cardBorder,
                                                        lineWidth: isSelected ? 1.2 : 1
                                                    )
                                            )
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityIdentifier("repeat-pill-\(opt.lowercased().replacingOccurrences(of: " ", with: "-"))")
                                }
                            }

                            // Time Row
                            HStack {
                                Text(lang.t("Time", "时间"))
                                    .font(.system(size: 15.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                Spacer()
                                Menu {
                                    ForEach(["2:00 AM", "3:00 AM", "8:00 AM", "9:00 AM", "6:00 PM"], id: \.self) { t in
                                        Button(t) { selectedTimeLabel = t }
                                    }
                                } label: {
                                    Text(selectedTimeLabel)
                                        .font(.system(size: 14.5, weight: .medium))
                                        .foregroundStyle(AntigravityTheme.textPrimary)
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 6)
                                        .background(
                                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                .fill(AntigravityTheme.surfacePopover)
                                        )
                                }
                                .accessibilityIdentifier("picker-automation-time")

                                Text("GMT+8:00")
                                    .font(.system(size: 13.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                            .padding(.horizontal, 14)
                            .frame(minHeight: 50)
                            .background(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .fill(AntigravityTheme.surfaceElevated)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                        }
                    }

                    // MODEL Dynamic Menu Picker (aligned with Create Automation)
                    VStack(alignment: .leading, spacing: 8) {
                        Text(lang.t("MODEL", "模型"))
                            .font(.system(size: 11.5, weight: .semibold))
                            .tracking(0.8)
                            .foregroundStyle(AntigravityTheme.textMuted)
                            .padding(.leading, 2)

                        HStack {
                            Text(lang.t("Model", "模型"))
                                .font(.system(size: 15.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.textPrimary)
                            Spacer(minLength: 12)
                            Menu {
                                Button {
                                    selectedModelArg = nil
                                    selectedModelLabel = store.selectedModelConfig.displayName
                                } label: {
                                    let defaultTitle = lang.t(
                                        "\(store.selectedModelConfig.displayName) (Default)",
                                        "\(store.selectedModelConfig.displayName)（默认）"
                                    )
                                    if selectedModelArg == nil {
                                        Label(defaultTitle, systemImage: "checkmark")
                                    } else {
                                        Text(defaultTitle)
                                    }
                                }
                                Divider()
                                ForEach(enabledModels) { model in
                                    Button {
                                        selectedModelArg = model.modelId
                                        selectedModelLabel = model.displayName
                                    } label: {
                                        if selectedModelArg == model.modelId {
                                            Label(model.displayName, systemImage: "checkmark")
                                        } else {
                                            Text(model.displayName)
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(
                                        selectedModelArg == nil
                                            ? lang.t("\(selectedModelLabel) (Default)", "\(selectedModelLabel)（默认）")
                                            : selectedModelLabel
                                    )
                                    .font(.system(size: 15, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .lineLimit(1)
                                    Image(systemName: "chevron.up.chevron.down")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                }
                            }
                            .accessibilityIdentifier("picker-automation-model")
                        }
                        .padding(.horizontal, 14)
                        .frame(minHeight: 50)
                        .background(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(AntigravityTheme.surfaceElevated)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                    }

                    // Unattended Policy Footnote
                    Text(
                        lang.t(
                            "Runs unattended: anything that needs approval is denied automatically and the run shows up as Needs review.",
                            "无人值守运行：需要审批的操作将自动拒绝，运行结果会标记为“待审查”。"
                        )
                    )
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineSpacing(3)
                        .padding(.top, 2)

                    // Delete Automation CTA
                    Button {
                        isShowingDeleteConfirm = true
                    } label: {
                        Text(lang.t("Delete Automation", "删除自动化任务"))
                            .font(.system(size: 16, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .frame(maxWidth: .infinity, minHeight: AntigravityTheme.minTouchTargetPt)
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 8)
                    .accessibilityIdentifier("btn-delete-automation")
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 28)
            }
        }
        .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("automation-edit-sheet")
        .alert(lang.t("Delete Automation?", "删除自动化任务？"), isPresented: $isShowingDeleteConfirm) {
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteAutomation(targetAutomationId)
                if let onDeleted {
                    onDeleted()
                } else {
                    closeSheet()
                }
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
        } message: {
            Text(
                lang.t(
                    "This removes \"\(nameText)\". Existing run conversations remain intact.",
                    "这将移除“\(nameText)”。已有运行记录对应的对话仍将保留。"
                )
            )
        }
    }

    private func saveChanges() {
        let id = targetAutomationId
        let repeatsCombined = "\(selectedRepeat) · \(selectedTimeLabel)"
        Task {
            _ = await store.updateAutomation(
                automationId: id,
                displayName: nameText,
                prompt: promptText,
                cronExpression: cronForSelection,
                projectSlug: selectedProjectSlug,
                modelArg: selectedModelArg
            )
            if let idx = store.automations.firstIndex(where: { $0.id == id }) {
                store.automations[idx].repeatsLabel = repeatsCombined
                store.automations[idx].timeLabel = selectedTimeLabel
                store.automations[idx].modelLabel = selectedModelLabel
            }
            closeSheet()
        }
    }

    private func closeSheet() {
        store.presentedSheet = nil
        if let onDismiss {
            onDismiss()
        } else {
            dismiss()
        }
    }
}
