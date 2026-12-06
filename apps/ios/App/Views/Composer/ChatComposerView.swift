import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Native Matte Obsidian Composer (`ChatComposerView`) pinned at the bottom of `UE01` (New Conversation Home)
/// and `UE07_CHAT_AND_COMPOSER` (`docs/ue/ios/Main.png` & `docs/ue/ios/ios-chat.png`).
/// Unified toolbar across Live and ESDD verification modes aligned with Antigravity Remote Control:
/// - Clean multi-line `TextField` on top (contextual `/` slash popup, `@` mention popup, attached image
///   thumbnails & file chips, workflow pill, and queued follow-ups appear only when active)
/// - Single-line bottom toolbar: `+` (`AddContextSheetView` with Photos & Files), single-line
///   `[Gemini 4 Neon Extra High ⌄]` (`ModelAndModeSheetView`), compact `🛡` (`PermissionsSheetView`),
///   `mic` dictation button, and adaptive primary action circle (`→` send / dark-circle red `■` stop).
public struct ChatComposerView: View {
    private enum PrimaryActionMode: Equatable {
        case disabledSend
        case send
        case stop
    }

    private enum PendingPostSheetAction: Equatable {
        case photos
        case files
        case triggerMentions(String)
        case triggerActions
        case openDriveSetup
    }

    private enum ComposerModalSheet: String, Identifiable {
        case addContext
        case modelAndMode
        case permissions
        case queuedMessages

        var id: String { rawValue }
    }

    private struct PreparedMediaPayload: Sendable {
        let base64: String
        let mimeType: String
        let byteSize: Int
        let fileExtension: String
    }

    @Bindable public var store: AntigravitySessionStore
    public var placeholderOverride: String?
    public var isHomeComposer: Bool
    public var isRemoteSessionOverride: Bool?
    public var externalDraftText: Binding<String>?
    public var presentsInlineSlashPopup: Bool
    public var presentsInlineMentionPopup: Bool
    public var isSendBlocked: Bool
    public var onRequestOpenMentions: ((String) -> Void)?
    public var onRequestOpenActions: (() -> Void)?
    public var onSubmitDraft: ((String) -> Void)?
    @FocusState private var isInputFocused: Bool

    @State private var attachedChipLabels: [String]
    @State private var draftMessageText: String
    @State private var activeModalSheet: ComposerModalSheet? = nil
    @State private var isShowingPhotoPicker: Bool = false
    @State private var isShowingFileImporter: Bool = false
    @State private var pendingPostSheetAction: PendingPostSheetAction? = nil
    @State private var pendingPostSheetTask: Task<Void, Never>? = nil
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var isImportingMedia: Bool = false
    @State private var mediaErrorMessage: String? = nil
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var voiceManager = VoiceInputManager()
    @State private var isMentionPopupDismissed: Bool = false
    @State private var isStandaloneSlashPopupForced: Bool = false
    @State private var voiceEditHandoffHighlight: Bool = false
    @State private var voiceEditHandoffTask: Task<Void, Never>? = nil
    @State private var isQueueInlineExpanded: Bool = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        placeholderOverride: String? = nil,
        isHomeComposer: Bool = false,
        isRemoteSessionOverride: Bool? = nil,
        externalDraftText: Binding<String>? = nil,
        presentsInlineSlashPopup: Bool = true,
        presentsInlineMentionPopup: Bool = true,
        isSendBlocked: Bool = false,
        onRequestOpenMentions: ((String) -> Void)? = nil,
        onRequestOpenActions: (() -> Void)? = nil,
        onSubmitDraft: ((String) -> Void)? = nil
    ) {
        self.store = store
        self.placeholderOverride = placeholderOverride
        self.isHomeComposer = isHomeComposer
        self.isRemoteSessionOverride = isRemoteSessionOverride
        self.externalDraftText = externalDraftText
        self.presentsInlineSlashPopup = presentsInlineSlashPopup
        self.presentsInlineMentionPopup = presentsInlineMentionPopup
        self.isSendBlocked = isSendBlocked
        self.onRequestOpenMentions = onRequestOpenMentions
        self.onRequestOpenActions = onRequestOpenActions
        self.onSubmitDraft = onSubmitDraft
        if isHomeComposer || !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            self._attachedChipLabels = State(initialValue: isHomeComposer ? [] : store.composerAttachments.map(\.label))
            self._draftMessageText = State(initialValue: externalDraftText?.wrappedValue ?? (isHomeComposer ? store.homeDraftText : store.composerDraftText))
        } else {
            self._attachedChipLabels = State(initialValue: ["@ratelimit.go"])
            self._draftMessageText = State(initialValue: externalDraftText?.wrappedValue ?? "Use 1000/s instead — staging is smaller than prod.")
        }
    }

    private var currentDraftText: String {
        externalDraftText?.wrappedValue ?? draftMessageText
    }

    private func setCurrentDraftText(_ newValue: String) {
        let previous = currentDraftText
        if let externalDraftText {
            if externalDraftText.wrappedValue != newValue {
                externalDraftText.wrappedValue = newValue
            }
        } else if draftMessageText != newValue {
            draftMessageText = newValue
        }
        if newValue != previous {
            voiceManager.handleDraftTextChanged(newValue)
            if store.isSlashPopupDismissedManually {
                store.isSlashPopupDismissedManually = false
            }
            if isMentionPopupDismissed {
                isMentionPopupDismissed = false
            }
            if isStandaloneSlashPopupForced {
                isStandaloneSlashPopupForced = false
            }
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var voiceContextHint: String? {
        var parts: [String] = []
        let trimmedDraft = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedDraft.isEmpty {
            parts.append(trimmedDraft)
        }
        if !isHomeComposer {
            let recentUserInputs = store.activeSteps
                .compactMap { $0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
                .suffix(2)
            parts.append(contentsOf: recentUserInputs)
            if let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines),
               !title.isEmpty, title != "New Conversation" {
                parts.append(title)
            }
        } else {
            let recentTitles = store.summaries
                .prefix(3)
                .map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && $0 != "New Conversation" }
            parts.append(contentsOf: recentTitles)
        }
        let joined = parts.joined(separator: " ")
        return joined.isEmpty ? nil : joined
    }

    private var activeMentionContext: MentionMatchContext? {
        guard presentsInlineMentionPopup, !isMentionPopupDismissed, activeSlashCommands.isEmpty else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: currentDraftText)
    }

    private var activeMentionWorkspaceUri: String {
        if !isHomeComposer, let ws = store.activeSummary?.workspaceUri, !ws.isEmpty {
            return ws
        }
        return store.selectedWorkspaceUri
    }

    private var activeSlashCommands: [SlashCommandItem] {
        guard presentsInlineSlashPopup, !store.isSlashPopupDismissedManually else { return [] }
        if isStandaloneSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: resolvedIsRemoteSession,
                isNewConversation: isHomeComposer
            )
        }
        return store.filteredSlashCommands(
            for: currentDraftText,
            isRemoteOverride: resolvedIsRemoteSession,
            isNewConversation: isHomeComposer
        )
    }

    private var activeQueuedMessages: [QueuedMessageItem] {
        guard !isHomeComposer, !store.activeCascadeId.isEmpty else { return [] }
        return store.queuedMessages.filter { $0.cascadeId == store.activeCascadeId }
    }

    private var isMidTurnStreaming: Bool {
        !isHomeComposer && store.isMidTurnStreamingForComposer
    }

    private var defaultMidTurnIsSteer: Bool {
        store.appearancePreferences.queuedMessageDeliveryStrategy.isSteer
    }

    private var canSendDraft: Bool {
        let hasText = !currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasAttachments = !attachedChipLabels.isEmpty || !store.composerAttachments.isEmpty
        let hasWorkflow = !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return hasText || hasAttachments || hasWorkflow
    }

    private var primaryActionMode: PrimaryActionMode {
        if isSendBlocked {
            return .disabledSend
        }
        if canSendDraft {
            return .send
        }
        if store.isCascadeStreaming && !isHomeComposer {
            return .stop
        }
        return .disabledSend
    }

    private var modelPillComponents: (name: String, effort: String?) {
        let config = store.selectedModelConfig
        if config.isOrchestrator {
            return (lang.t("Orchestrator", "编排器"), config.shortOrchestratorRoleLabel)
        }
        var name = config.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        var parsedEffort: String? = nil

        let effortSuffixes: [(String, String)] = [
            (" (XHigh)", "Extra High"),
            (" (X-High)", "Extra High"),
            (" (Extra High)", "Extra High"),
            (" (Extra)", "Extra High"),
            (" (Max)", "Max"),
            (" (High)", "High"),
            (" (Medium)", "Medium"),
            (" (Med)", "Medium"),
            (" (Low)", "Low"),
            (" (Minimal)", "Minimal")
        ]
        for (suffix, label) in effortSuffixes where name.lowercased().hasSuffix(suffix.lowercased()) {
            name = String(name.dropLast(suffix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
            parsedEffort = label
            break
        }

        if name.lowercased().hasSuffix(" (thinking)") {
            name = String(name.dropLast(" (thinking)".count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }

        let effortLabel: String? = {
            if let parsedEffort { return parsedEffort }
            if config.supportsEffortAdjustment {
                switch config.effort {
                case .low: return "Low"
                case .medium: return "Medium"
                case .high: return "High"
                case .extra: return "Extra High"
                }
            }
            return nil
        }()

        return (name, effortLabel)
    }

    private var resolvedIsRemoteSession: Bool {
        isRemoteSessionOverride ?? store.isActiveSessionCloud
    }

    private var resolvedPermissionPreset: AgentPermissionPreset {
        if isHomeComposer {
            return store.effectivePermissionPreset(
                for: "",
                isRemoteOverride: resolvedIsRemoteSession
            )
        }
        return store.effectivePermissionPreset(
            for: store.activeCascadeId,
            isRemoteOverride: resolvedIsRemoteSession
        )
    }

    private var primaryActionIconName: String {
        switch primaryActionMode {
        case .disabledSend:
            return "arrow.right"
        case .send:
            if isMidTurnStreaming && defaultMidTurnIsSteer {
                return "bolt.fill"
            }
            return "arrow.right"
        case .stop:
            return "stop.fill"
        }
    }

    private var primaryActionIconSize: CGFloat {
        switch primaryActionMode {
        case .disabledSend, .send:
            return (isMidTurnStreaming && defaultMidTurnIsSteer) ? 14.5 : 15.5
        case .stop:
            return 12.5
        }
    }

    private var primaryActionForeground: Color {
        switch primaryActionMode {
        case .send:
            return AntigravityTheme.inkOnPrimaryCTA
        case .disabledSend:
            return AntigravityTheme.inkSecondary
        case .stop:
            return AntigravityTheme.composerStopIcon
        }
    }

    private var primaryActionBackground: Color {
        switch primaryActionMode {
        case .send:
            return AntigravityTheme.accentPeriwinkle
        case .disabledSend:
            return AntigravityTheme.surfacePopover
        case .stop:
            return AntigravityTheme.composerStopBackground
        }
    }

    private var primaryActionAccessibilityId: String {
        switch primaryActionMode {
        case .disabledSend, .send:
            return "composer-btn-send"
        case .stop:
            return "composer-btn-stop"
        }
    }

    private var primaryActionAccessibilityLabel: String {
        switch primaryActionMode {
        case .disabledSend:
            return lang.t("Send message", "发送消息")
        case .send:
            if isMidTurnStreaming {
                return defaultMidTurnIsSteer
                    ? lang.t("Steer agent at next step", "下一步立即引导代理")
                    : lang.t("Queue follow-up message", "排队等待当前轮结束发送")
            }
            return lang.t("Send message", "发送消息")
        case .stop:
            return lang.t("Stop response", "停止回复")
        }
    }

    private var resolvedPlaceholder: String {
        if voiceManager.isStarting {
            return lang.t("Starting microphone…", "正在启动麦克风…")
        }
        if voiceManager.isRecording || voiceManager.isFinishingForSend {
            return lang.t("Listening…", "正在聆听…")
        }
        if let placeholderOverride {
            return placeholderOverride
        }
        if isMidTurnStreaming {
            return defaultMidTurnIsSteer
                ? lang.t("Steer the agent or add a follow-up...", "输入引导指令或追问...")
                : lang.t("Queue a follow-up or steer...", "输入排队追问或点击引导...")
        }
        return lang.t("Ask anything, @ to mention, / for actions", "输入任何问题，@ 引用上下文，/ 使用快捷指令")
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            // Contextual Slash Command Popup (fallback when embedded standalone without a parent floating host)
            if !activeSlashCommands.isEmpty {
                SlashCommandAutocompletePopupView(
                    commands: activeSlashCommands,
                    language: lang,
                    maxHeight: 280,
                    onSelect: { cmd in
                        handleSlashCommandSelection(cmd)
                    },
                    onDismiss: {
                        store.isSlashPopupDismissedManually = true
                        isStandaloneSlashPopupForced = false
                    }
                )
                .layoutPriority(2)
            }

            // Categorized @Mention Autocomplete Popup (fallback when embedded standalone without a parent floating host)
            if let mentionCtx = activeMentionContext {
                ComposerMentionAutocompleteHostView(
                    store: store,
                    mentionContext: mentionCtx,
                    isCloudSession: resolvedIsRemoteSession,
                    workspaceUri: activeMentionWorkspaceUri,
                    instanceUuidOverride: isHomeComposer ? nil : store.activeSummary?.originInstanceUuid,
                    language: lang,
                    maxHeight: 280,
                    onSelectCandidate: { candidate in
                        let chip = MentionAutocompleteEngine.toAttachmentChip(
                            candidate: candidate,
                            workspaceUri: activeMentionWorkspaceUri
                        )
                        if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                            store.composerAttachments.append(chip)
                        }
                        if !attachedChipLabels.contains(chip.label) {
                            attachedChipLabels.append(chip.label)
                        }
                        let updated = MentionAutocompleteEngine.applySelection(toDraft: currentDraftText)
                        setCurrentDraftText(updated)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            let updated = MentionAutocompleteEngine.appendMentionTrigger(
                                toDraft: MentionAutocompleteEngine.applySelection(toDraft: currentDraftText),
                                token: "@drive:"
                            )
                            setCurrentDraftText(updated)
                        } else {
                            isMentionPopupDismissed = true
                            dismissComposerKeyboard()
                            store.openGlobalCustomizations()
                        }
                    },
                    onDismiss: {
                        isMentionPopupDismissed = true
                    }
                )
                .layoutPriority(2)
            }

            // Compact Queued Follow-Up Tray:
            // - Single clean bar with generous vertical breathing room (no stacked multi-card clutter)
            // - 1 item: direct preview + 1-tap Steer/Send & Remove (tap text to restore & edit)
            // - 2+ items: collapsed single summary bar (tap summary -> native Bottom Sheet; tap chevron -> inline expand/collapse)
            if !isHomeComposer && !activeQueuedMessages.isEmpty {
                queuedMessagesTray
                    .padding(.top, 4)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("composer-queued-messages-strip")
            }

            // Composer Card
            VStack(alignment: .leading, spacing: 8) {
                // Context & Image Preview Chips Strip (only rendered when attachments or media import active)
                if !attachedChipLabels.isEmpty || isImportingMedia {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(attachedChipLabels, id: \.self) { label in
                                attachmentChipView(for: label)
                            }
                            if isImportingMedia {
                                HStack(spacing: 6) {
                                    ProgressView()
                                        .controlSize(.mini)
                                    Text(lang.t("Adding photo…", "正在添加图片…"))
                                        .font(.system(size: 12.5, weight: .medium))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                }
                                .padding(.horizontal, 11)
                                .frame(height: 30)
                                .background(AntigravityTheme.surfaceElevated)
                                .clipShape(Capsule())
                            }
                        }
                    }
                }

                // Workflow Command Pill (e.g. `⏱ automation` or `🌐 browser`)
                if let rawWorkflow = store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !rawWorkflow.isEmpty {
                    let workflowName = rawWorkflow.hasPrefix("/") ? String(rawWorkflow.dropFirst()) : rawWorkflow
                    let workflowIcon: String = {
                        switch workflowName.lowercased() {
                        case "automation": return "clock"
                        case "browser": return "globe"
                        default: return "sparkles"
                        }
                    }()
                    HStack(spacing: 6) {
                        Button {
                            store.composerWorkflowCommand = nil
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: workflowIcon)
                                    .font(.system(size: 12.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Text(workflowName)
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Image(systemName: "xmark")
                                    .font(.system(size: 9.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                            .padding(.horizontal, 10)
                            .frame(height: 30)
                            .background(AntigravityTheme.surfacePill)
                            .overlay(
                                Capsule()
                                    .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                            .clipShape(Capsule())
                            .frame(minHeight: 36)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Workflow \(workflowName). Tap to remove.", "工作流 \(workflowName)，点击移除"))
                        .accessibilityIdentifier("composer-workflow-chip")

                        Spacer(minLength: 0)
                    }
                }

                if let voiceErr = voiceManager.errorMessage {
                    Text(voiceErr)
                        .font(.system(size: 11.5))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .padding(.horizontal, 4)
                        .accessibilityIdentifier("composer-voice-error")
                        .onTapGesture {
                            voiceManager.clearError()
                        }
                }

                if let mediaErr = mediaErrorMessage {
                    Text(mediaErr)
                        .font(.system(size: 11.5))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .padding(.horizontal, 4)
                }

                // Multi-line Draft Input (2-line minimum height gives a generous native tap-to-focus zone
                // cleanly separated from the bottom toolbar without intercepting TextField focus gestures)
                TextField(
                    resolvedPlaceholder,
                    text: Binding(
                        get: { currentDraftText },
                        set: { newValue in
                            setCurrentDraftText(newValue)
                        }
                    ),
                    axis: .vertical
                )
                .lineLimit(2...5)
                .font(.system(size: 16))
                .foregroundStyle(AntigravityTheme.inkReading)
                .focused($isInputFocused)
                .onChange(of: currentDraftText) { _, newValue in
                    voiceManager.handleDraftTextChanged(newValue)
                    // When `externalDraftText` is supplied (e.g. `CascadeComposerDockSection`), the parent
                    // owns syncing to `store.composerDraftText` so two competing `.onChange` observers never
                    // ping-pong during IME composition or Send commits.
                    guard externalDraftText == nil else { return }
                    if isHomeComposer {
                        if store.homeDraftText != newValue {
                            store.homeDraftText = newValue
                        }
                    } else if store.composerDraftText != newValue {
                        store.composerDraftText = newValue
                    }
                }
                .onSubmit {
                    submitMessage()
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 2)
                .background(
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(voiceEditHandoffHighlight ? 0.15 : 0.0))
                )
                .accessibilityIdentifier("composer-text-input")

                // Unified Persistent Shared-Anchor Bottom Toolbar:
                // Morphs seamlessly between Text Mode (`+`, Model, `🛡`, `mic`, `→`) and
                // Voice Mode (`×`, staggered waveform, `■`, `→`) using interruptible iOS springs.
                unifiedComposerToolbar
            }
            .padding(.horizontal, 12)
            .padding(.top, 12)
            .padding(.bottom, 8)
            .background(isHomeComposer ? AntigravityTheme.surfaceElevated.opacity(0.65) : AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: isHomeComposer ? 22 : 20, style: .continuous)
                    .stroke(
                        voiceManager.isVoiceSessionUIActive
                            ? AntigravityTheme.accentPeriwinkle.opacity(0.28)
                            : AntigravityTheme.cardBorder,
                        lineWidth: 1
                    )
                    .animation(.spring(duration: 0.36, bounce: 0.06), value: voiceManager.isVoiceSessionUIActive)
            )
            .clipShape(RoundedRectangle(cornerRadius: isHomeComposer ? 22 : 20, style: .continuous))
            .padding(isHomeComposer ? 0 : 3)
            .overlay {
                if !isHomeComposer {
                    RoundedRectangle(cornerRadius: 23, style: .continuous)
                        .stroke(AntigravityTheme.composerOuterRim, lineWidth: 1)
                }
            }
        }
        .onAppear {
            let isLiveSurface = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
            if isHomeComposer {
                if currentDraftText != store.homeDraftText {
                    setCurrentDraftText(store.homeDraftText)
                }
            } else if isLiveSurface {
                if currentDraftText != store.composerDraftText {
                    setCurrentDraftText(store.composerDraftText)
                }
            } else if !store.composerDraftText.isEmpty && currentDraftText.isEmpty {
                setCurrentDraftText(store.composerDraftText)
            }
            if !store.composerAttachments.isEmpty {
                attachedChipLabels = store.composerAttachments.map(\.label)
            }
        }
        .onChange(of: store.activeCascadeId) { _, _ in
            if !isHomeComposer {
                voiceManager.stopRecording()
            }
            isQueueInlineExpanded = false
            if activeModalSheet == .queuedMessages {
                activeModalSheet = nil
            }
        }
        .onChange(of: activeQueuedMessages.count) { _, newCount in
            if newCount < 2 && isQueueInlineExpanded {
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    isQueueInlineExpanded = false
                }
            }
            if newCount == 0 && activeModalSheet == .queuedMessages {
                activeModalSheet = nil
            }
        }
        .onChange(of: store.homeDraftText) { _, newValue in
            guard externalDraftText == nil else { return }
            if isHomeComposer && draftMessageText != newValue {
                draftMessageText = newValue
            }
        }
        .onChange(of: store.composerDraftText) { _, newValue in
            guard externalDraftText == nil else { return }
            if !isHomeComposer && draftMessageText != newValue {
                draftMessageText = newValue
            }
        }
        .onChange(of: store.composerAttachments.map(\.id)) { _, _ in
            if !store.composerAttachments.isEmpty || !store.isVerificationMode || isHomeComposer {
                attachedChipLabels = store.composerAttachments.map(\.label)
            }
        }
        .onChange(of: selectedPhotoItems) { _, newItems in
            guard !newItems.isEmpty else { return }
            let picked = newItems
            selectedPhotoItems = []
            Task {
                await importSelectedPhotoItems(picked)
            }
        }
        .onDisappear {
            if isInputFocused || !isHomeComposer {
                dismissComposerKeyboard()
            } else {
                isInputFocused = false
            }
            voiceManager.stopRecording()
            voiceEditHandoffTask?.cancel()
            voiceEditHandoffTask = nil
            pendingPostSheetTask?.cancel()
            pendingPostSheetTask = nil
        }
        .background {
            // Isolate PhotosPicker and FileImporter on separate sibling presentation anchors so
            // iOS 18+ SwiftUI never stacks multiple modal presentation hosts on the same view.
            Color.clear
                .frame(width: 0, height: 0)
                .photosPicker(
                    isPresented: $isShowingPhotoPicker,
                    selection: $selectedPhotoItems,
                    maxSelectionCount: 5,
                    matching: .images
                )
            Color.clear
                .frame(width: 0, height: 0)
                .fileImporter(
                    isPresented: $isShowingFileImporter,
                    allowedContentTypes: [.item, .pdf, .image, .audio, .movie, .zip],
                    allowsMultipleSelection: true
                ) { result in
                    if case .success(let urls) = result {
                        Task {
                            await importSelectedFileURLs(urls)
                        }
                    }
                }
            #if os(iOS)
            Color.clear
                .frame(width: 0, height: 0)
                .fullScreenCover(item: $imagePreviewPresentation) { presentation in
                    FullScreenImagePreviewSheet(
                        items: presentation.items,
                        initialIndex: presentation.initialIndex,
                        store: store
                    )
                }
            #else
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(item: $imagePreviewPresentation) { presentation in
                    FullScreenImagePreviewSheet(
                        items: presentation.items,
                        initialIndex: presentation.initialIndex,
                        store: store
                    )
                }
            #endif
        }
        .sheet(item: $activeModalSheet, onDismiss: {
            presentPendingPostSheetActionIfNeeded()
        }) { sheet in
            switch sheet {
            case .addContext:
                AddContextSheetView(
                    store: store,
                    startExpanded: true,
                    showHomeBackdrop: false,
                    isPresentedAsNativeSheet: true,
                    isCloudSession: resolvedIsRemoteSession,
                    workspaceUri: activeMentionWorkspaceUri,
                    instanceUuidOverride: isHomeComposer ? nil : store.activeSummary?.originInstanceUuid,
                    onAddLabels: { added in
                        for item in added where !attachedChipLabels.contains(item) {
                            attachedChipLabels.append(item)
                        }
                    },
                    onAttachChips: { chips in
                        for chip in chips {
                            if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                                store.composerAttachments.append(chip)
                            }
                            if !attachedChipLabels.contains(chip.label) {
                                attachedChipLabels.append(chip.label)
                            }
                        }
                    },
                    onPickPhotos: {
                        pendingPostSheetAction = .photos
                        activeModalSheet = nil
                    },
                    onPickDeviceFile: {
                        pendingPostSheetAction = .files
                        activeModalSheet = nil
                    },
                    onTriggerMentions: { token in
                        pendingPostSheetAction = .triggerMentions(token)
                        activeModalSheet = nil
                    },
                    onTriggerActions: {
                        pendingPostSheetAction = .triggerActions
                        activeModalSheet = nil
                    },
                    onActivateBrowserWorkflow: {
                        store.composerWorkflowCommand = "/browser"
                        activeModalSheet = nil
                    },
                    onOpenDriveSetup: {
                        pendingPostSheetAction = .openDriveSetup
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(detents: [.fraction(0.76), .large], dragIndicator: .visible)

            case .modelAndMode:
                ModelAndModeSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(detents: [.fraction(0.80), .large], dragIndicator: .visible)

            case .permissions:
                PermissionsSheetView(
                    store: store,
                    isRemoteOverride: resolvedIsRemoteSession,
                    conversationCascadeId: isHomeComposer ? "" : store.activeCascadeId,
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(
                    detents: [.height(resolvedIsRemoteSession ? 364 : 436), .large],
                    dragIndicator: .visible
                )

            case .queuedMessages:
                QueuedMessagesSheetView(
                    store: store,
                    cascadeId: store.activeCascadeId,
                    onEditItem: { id in
                        store.restoreQueuedMessageToComposer(id: id)
                        activeModalSheet = nil
                        Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(220))
                            isInputFocused = true
                        }
                    },
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
            }
        }
    }

    // MARK: - Queued Follow-Up Tray (Single-Row Collapsed + Inline Expand + Bottom Sheet)

    private func queuedPreviewText(for queued: QueuedMessageItem) -> String {
        let trimmed = queued.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            return trimmed.replacingOccurrences(of: "\n", with: " ")
        }
        let count = queued.attachments.count
        return count == 1
            ? lang.t("1 attachment", "1 个附件")
            : lang.t("\(count) attachments", "\(count) 个附件")
    }

    @ViewBuilder
    private var queuedMessagesTray: some View {
        if activeQueuedMessages.count == 1, let single = activeQueuedMessages.first {
            queuedSingleRow(single)
                .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
        } else if activeQueuedMessages.count >= 2, let head = activeQueuedMessages.first {
            VStack(spacing: 0) {
                if isQueueInlineExpanded {
                    // Expanded header inside unified card
                    HStack(spacing: 8) {
                        HStack(spacing: 6) {
                            Image(systemName: "clock.arrow.circlepath")
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.statusWaiting)
                            Text(lang.t("Queued · \(activeQueuedMessages.count)", "排队中 · \(activeQueuedMessages.count)"))
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .monospacedDigit()
                        }

                        Spacer(minLength: 4)

                        Button {
                            AntigravityHaptics.selection()
                            openComposerSheet(.queuedMessages)
                        } label: {
                            Image(systemName: "arrow.up.left.and.arrow.down.right")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 28, height: 28)
                                .background(AntigravityTheme.surfaceSubtleBox, in: Circle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityLabel(lang.t("Open queued messages sheet", "弹窗查看全部排队消息"))
                        .accessibilityIdentifier("btn-queued-open-sheet")

                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                isQueueInlineExpanded = false
                            }
                        } label: {
                            Image(systemName: "chevron.down")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 28, height: 28)
                                .background(AntigravityTheme.surfaceSubtleBox, in: Circle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityLabel(lang.t("Collapse queued messages", "折叠排队消息"))
                        .accessibilityIdentifier("btn-queued-toggle-expand")
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)

                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)

                    if activeQueuedMessages.count <= 3 {
                        expandedQueuedRowsList
                    } else {
                        ScrollView(.vertical, showsIndicators: false) {
                            expandedQueuedRowsList
                        }
                        .frame(height: 184)
                    }
                } else {
                    // Collapsed single summary bar
                    HStack(spacing: 10) {
                        Button {
                            AntigravityHaptics.selection()
                            openComposerSheet(.queuedMessages)
                        } label: {
                            HStack(spacing: 8) {
                                HStack(spacing: 4) {
                                    Image(systemName: "clock.arrow.circlepath")
                                        .font(.system(size: 11.5, weight: .semibold))
                                    Text("\(activeQueuedMessages.count)")
                                        .font(.system(size: 12, weight: .semibold))
                                        .monospacedDigit()
                                }
                                .foregroundStyle(AntigravityTheme.statusWaiting)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(AntigravityTheme.statusWaiting.opacity(0.14), in: Capsule())

                                Text(queuedPreviewText(for: head))
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(
                            lang.t(
                                "\(activeQueuedMessages.count) queued messages. Tap to manage in sheet.",
                                "\(activeQueuedMessages.count) 条排队消息，点击打开管理弹窗"
                            )
                        )
                        .accessibilityIdentifier("btn-queued-open-sheet")

                        Button {
                            AntigravityHaptics.selection()
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                isQueueInlineExpanded = true
                            }
                        } label: {
                            Image(systemName: "chevron.up")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 28, height: 28)
                                .background(AntigravityTheme.surfaceSubtleBox, in: Circle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityLabel(lang.t("Expand queued messages inline", "原位展开排队消息"))
                        .accessibilityIdentifier("btn-queued-toggle-expand")
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .frame(minHeight: 46)
                }
            }
            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }

    @ViewBuilder
    private var expandedQueuedRowsList: some View {
        VStack(spacing: 0) {
            ForEach(Array(activeQueuedMessages.enumerated()), id: \.element.id) { idx, queued in
                queuedCompactRow(queued, index: idx)
                if idx < activeQueuedMessages.count - 1 {
                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)
                        .padding(.leading, 34)
                }
            }
        }
    }

    @ViewBuilder
    private func queuedSingleRow(_ queued: QueuedMessageItem) -> some View {
        let preview = queuedPreviewText(for: queued)
        HStack(spacing: 8) {
            Button {
                AntigravityHaptics.selection()
                store.restoreQueuedMessageToComposer(id: queued.id)
                isInputFocused = true
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "clock.arrow.circlepath")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(preview)
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Edit queued message: \(preview)", "编辑排队消息：\(preview)"))
            .accessibilityIdentifier("btn-edit-queued-\(queued.id)")

            queuedRowTrailingActions(for: queued)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .frame(minHeight: 46)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-queued-row-\(queued.id)")
    }

    @ViewBuilder
    private func queuedCompactRow(_ queued: QueuedMessageItem, index: Int) -> some View {
        let preview = queuedPreviewText(for: queued)
        HStack(spacing: 8) {
            Button {
                AntigravityHaptics.selection()
                store.restoreQueuedMessageToComposer(id: queued.id)
                isInputFocused = true
            } label: {
                HStack(spacing: 8) {
                    Text("\(index + 1)")
                        .font(.system(size: 11.5, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(index == 0 ? AntigravityTheme.statusWaiting : AntigravityTheme.inkMuted)
                        .frame(width: 16, alignment: .center)
                    Text(preview)
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Edit queued message: \(preview)", "编辑排队消息：\(preview)"))
            .accessibilityIdentifier("btn-edit-queued-\(queued.id)")

            queuedRowTrailingActions(for: queued)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-queued-row-\(queued.id)")
    }

    @ViewBuilder
    private func queuedRowTrailingActions(for queued: QueuedMessageItem) -> some View {
        Button {
            AntigravityHaptics.lightImpact()
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                store.steerOrSendQueuedMessage(id: queued.id)
            }
        } label: {
            HStack(spacing: 3.5) {
                Image(systemName: store.isCascadeStreaming ? "bolt.fill" : "arrow.up")
                    .font(.system(size: 10, weight: .bold))
                Text(store.isCascadeStreaming ? lang.t("Steer", "引导") : lang.t("Send", "发送"))
                    .font(.system(size: 11.5, weight: .semibold))
            }
            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            .padding(.horizontal, 9.5)
            .padding(.vertical, 5)
            .background(AntigravityTheme.accentPeriwinkle.opacity(0.15), in: Capsule())
            .overlay(
                Capsule()
                    .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.30), lineWidth: 0.75)
            )
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(
            store.isCascadeStreaming
                ? lang.t("Steer agent with queued message", "用该消息立即引导代理")
                : lang.t("Send queued message now", "立即发送该排队消息")
        )
        .accessibilityIdentifier("btn-steer-queued-\(queued.id)")

        Button {
            AntigravityHaptics.lightImpact()
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                store.removeQueuedMessage(id: queued.id)
            }
        } label: {
            Image(systemName: "xmark")
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 26, height: 26)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(lang.t("Remove queued message", "删除排队消息"))
        .accessibilityIdentifier("btn-remove-queued-\(queued.id)")
    }

    private func openComposerSheet(_ sheet: ComposerModalSheet) {
        dismissComposerKeyboard()
        activeModalSheet = sheet
    }

    private func dismissComposerKeyboard() {
        isInputFocused = false
        #if canImport(UIKit)
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for window in windowScene.windows {
                _ = window.endEditing(true)
            }
        }
        #endif
    }

    private enum VoiceHapticKind {
        case light
        case soft
        case medium
    }

    private func triggerVoiceHaptic(_ kind: VoiceHapticKind) {
        #if canImport(UIKit) && os(iOS)
        let style: UIImpactFeedbackGenerator.FeedbackStyle = switch kind {
        case .light: .light
        case .soft: .soft
        case .medium: .medium
        }
        let generator = UIImpactFeedbackGenerator(style: style)
        generator.impactOccurred()
        #endif
    }

    /// Brief tactile accent wash + keyboard focus handoff when stopping dictation into text editing.
    private func triggerVoiceEditHandoffHighlight() {
        voiceEditHandoffTask?.cancel()
        guard !currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        isInputFocused = true
        withAnimation(.easeOut(duration: 0.16)) {
            voiceEditHandoffHighlight = true
        }
        voiceEditHandoffTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(260))
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.34)) {
                voiceEditHandoffHighlight = false
            }
        }
    }

    // MARK: - Attachment Chip / Image Thumbnail Preview

    #if canImport(UIKit)
    @MainActor
    private static let thumbnailImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 48
        return cache
    }()

    @MainActor
    private static func cachedThumbnailImage(for chip: ComposerAttachmentChip) -> UIImage? {
        let cacheKey = "\(chip.id):\(chip.byteSize ?? 0)" as NSString
        if let cached = thumbnailImageCache.object(forKey: cacheKey) {
            return cached
        }
        guard let b64 = chip.inlineBase64Data,
              let data = Data(base64Encoded: b64),
              let fullImage = UIImage(data: data) else {
            return nil
        }
        let maxThumbPx: CGFloat = 168
        let pixelW = fullImage.size.width * fullImage.scale
        let pixelH = fullImage.size.height * fullImage.scale
        let largest = max(pixelW, pixelH)
        let thumbImage: UIImage
        if largest > maxThumbPx && largest > 0 {
            let ratio = maxThumbPx / largest
            let target = CGSize(width: max(1, (pixelW * ratio).rounded()), height: max(1, (pixelH * ratio).rounded()))
            let fmt = UIGraphicsImageRendererFormat()
            fmt.scale = 1.0
            thumbImage = UIGraphicsImageRenderer(size: target, format: fmt).image { _ in
                fullImage.draw(in: CGRect(origin: .zero, size: target))
            }
        } else {
            thumbImage = fullImage
        }
        thumbnailImageCache.setObject(thumbImage, forKey: cacheKey)
        return thumbImage
    }
    #endif

    @ViewBuilder
    private func attachmentChipView(for label: String) -> some View {
        let chip = store.composerAttachments.first(where: { $0.label == label })
        #if canImport(UIKit)
        if let chip,
           chip.kind == .imageScreenshot,
           let uiImage = Self.cachedThumbnailImage(for: chip) {
            ZStack(alignment: .topTrailing) {
                Button {
                    openComposerImagePreview(startingAt: chip)
                } label: {
                    Image(uiImage: uiImage)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.90))
                .accessibilityLabel(lang.t("Preview image \(label)", "预览图片 \(label)"))
                .accessibilityIdentifier("composer-image-preview-\(label)")

                Button {
                    attachedChipLabels.removeAll { $0 == label }
                    store.composerAttachments.removeAll { $0.label == label }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundStyle(Color.white)
                        .frame(width: 20, height: 20)
                        .background(Color.black.opacity(0.72), in: Circle())
                        .overlay(
                            Circle()
                                .strokeBorder(Color.white.opacity(0.25), lineWidth: 0.75)
                        )
                }
                .buttonStyle(.plain)
                .offset(x: 4, y: -4)
                .accessibilityLabel(lang.t("Remove image \(label)", "移除图片 \(label)"))
                .accessibilityIdentifier("composer-image-remove-\(label)")
            }
            .padding(.top, 4)
            .padding(.trailing, 4)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("composer-image-chip-\(label)")
        } else {
            textAttachmentChipButton(label: label, isMedia: chip?.inlineBase64Data != nil)
        }
        #else
        textAttachmentChipButton(label: label, isMedia: chip?.inlineBase64Data != nil)
        #endif
    }

    private func openComposerImagePreview(startingAt tappedChip: ComposerAttachmentChip) {
        let imageChips = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }
        let items = imageChips.map(ImagePreviewItem.fromComposerChip)
        guard !items.isEmpty else { return }
        let startIndex = imageChips.firstIndex(where: { $0.id == tappedChip.id || $0.label == tappedChip.label }) ?? 0
        AntigravityHaptics.selection()
        dismissComposerKeyboard()
        imagePreviewPresentation = ImagePreviewPresentation(items: items, initialIndex: startIndex)
    }

    private func textAttachmentChipButton(label: String, isMedia: Bool) -> some View {
        Button {
            attachedChipLabels.removeAll { $0 == label }
            store.composerAttachments.removeAll { $0.label == label }
        } label: {
            HStack(spacing: 6) {
                if isMedia {
                    Image(systemName: "paperclip")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
                Text(label)
                    .font(.system(size: 13, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Image(systemName: "xmark")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .padding(.horizontal, 11)
            .frame(height: 30)
            .background(AntigravityTheme.surfaceElevated)
            .overlay(
                Capsule()
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(Capsule())
            .frame(minHeight: 36)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(
            label.contains("ratelimit")
                ? "composer-chip-ratelimit"
                : "composer-chip-\(label)"
        )
    }

    // MARK: - Unified Persistent Shared-Anchor Toolbar (Text Mode ⇄ Voice Mode iOS Spring Morph)

    private var unifiedComposerToolbar: some View {
        let modelPill = modelPillComponents
        let isVoiceActive = voiceManager.isVoiceSessionUIActive
        let isFinishingVoice = voiceManager.isFinishingForSend
        let isMidTurnSteer = isMidTurnStreaming && defaultMidTurnIsSteer

        let morphSpring = Animation.spring(duration: 0.36, bounce: 0.08)
        let waveSpring = Animation.spring(duration: 0.38, bounce: 0.08)

        let canSendVoiceDraft = canSendDraft && !isSendBlocked
        let pinnedSendBackground: Color = isVoiceActive
            ? ((canSendVoiceDraft || isFinishingVoice) ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfacePopover)
            : primaryActionBackground
        let pinnedSendForeground: Color = isVoiceActive
            ? ((canSendVoiceDraft || isFinishingVoice) ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkSecondary)
            : primaryActionForeground
        let isPinnedSendDisabled: Bool = isVoiceActive
            ? (!canSendVoiceDraft || isFinishingVoice)
            : (primaryActionMode == .disabledSend)
        let showPinnedStreamingStop: Bool = !isVoiceActive && primaryActionMode == .stop
        let pinnedSendIconName: String = isVoiceActive
            ? (isMidTurnSteer ? "bolt.fill" : "arrow.right")
            : primaryActionIconName
        let pinnedSendIconSize: CGFloat = isVoiceActive
            ? (isMidTurnSteer ? 14.5 : 15.5)
            : primaryActionIconSize

        return HStack(spacing: 8) {
            // 1. Left Shared Anchor: `+` Add Context seamlessly rotates 45° into `×` Cancel & Restore
            Button {
                if isVoiceActive {
                    triggerVoiceHaptic(.soft)
                    voiceManager.cancelRecordingAndRestoreDraft()
                } else {
                    openComposerSheet(.addContext)
                }
            } label: {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.surfaceBadge)
                        .frame(width: 36, height: 36)
                        .scaleEffect(isVoiceActive ? 1.0 : 0.55)
                        .opacity(isVoiceActive ? 1.0 : 0.0)

                    Image(systemName: "plus")
                        .font(.system(size: isVoiceActive ? 16.5 : 17.5, weight: isVoiceActive ? .medium : .regular))
                        .foregroundStyle(isVoiceActive ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel)
                        .rotationEffect(.degrees(isVoiceActive ? 45 : 0))
                }
                .frame(width: 36, height: 36)
                .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(
                isVoiceActive
                    ? lang.t("Cancel dictation", "取消语音输入")
                    : lang.t("Add context", "添加上下文")
            )
            .accessibilityIdentifier(isVoiceActive ? "composer-btn-voice-cancel" : "composer-btn-add-context")

            // 2. Center Morphing Track: Model + Shield (GPU opacity/scale glide) ⇄ Staggered Dot-Bar Waveform
            ZStack {
                HStack(spacing: 6) {
                    Button {
                        AntigravityHaptics.selection()
                        openComposerSheet(.modelAndMode)
                    } label: {
                        HStack(spacing: 5) {
                            Text(modelPill.name)
                                .font(.system(size: 13.5, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                                .truncationMode(.tail)
                            if let effort = modelPill.effort, !effort.isEmpty {
                                Text(effort)
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                    .fixedSize(horizontal: true, vertical: false)
                            }
                            Image(systemName: "chevron.down")
                                .font(.system(size: 9.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .padding(.horizontal, 6)
                        .frame(height: 30)
                        .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.78))
                    .layoutPriority(1)
                    .accessibilityLabel(
                        modelPill.effort.map { "\(modelPill.name), \($0) effort" } ?? modelPill.name
                    )
                    .accessibilityIdentifier("composer-pill-model")

                    Spacer(minLength: 8)

                    let activePermissionPreset = resolvedPermissionPreset
                    Button {
                        openComposerSheet(.permissions)
                    } label: {
                        Image(systemName: activePermissionPreset.semanticIcon.sfSymbolName)
                            .font(.system(size: 14.5, weight: .regular))
                            .foregroundStyle(
                                activePermissionPreset == .turbo
                                    ? AntigravityTheme.statusWaiting
                                    : AntigravityTheme.inkSecondary
                            )
                            .contentTransition(.symbolEffect(.replace))
                            .frame(width: 32, height: 36)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Permissions \(activePermissionPreset.localizedTitle(for: lang))", "权限 \(activePermissionPreset.localizedTitle(for: lang))"))
                    .accessibilityValue(activePermissionPreset.rawValue)
                    .accessibilityIdentifier("composer-pill-permissions")
                }
                .opacity(isVoiceActive ? 0.0 : 1.0)
                .scaleEffect(isVoiceActive ? 0.94 : 1.0)
                .offset(y: isVoiceActive ? 4.5 : 0.0)
                .allowsHitTesting(!isVoiceActive)
                .accessibilityHidden(isVoiceActive)

                VoiceWaveformStripView(
                    feed: voiceManager.waveformFeed,
                    isStarting: voiceManager.isStarting,
                    isRecording: voiceManager.isRecording,
                    isFlushing: isFinishingVoice,
                    revealProgress: isVoiceActive ? 1.0 : 0.0
                )
                .frame(maxWidth: .infinity)
                .frame(height: 30)
                .animation(waveSpring, value: isVoiceActive)
                .allowsHitTesting(false)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    voiceManager.isStarting
                        ? lang.t("Starting microphone", "正在启动麦克风")
                        : (isFinishingVoice
                            ? lang.t("Finalizing speech", "正在收尾语音")
                            : lang.t("Listening to voice input", "正在聆听语音输入"))
                )
                .accessibilityHidden(!isVoiceActive)
                .accessibilityIdentifier("composer-voice-waveform")
            }
            .frame(maxWidth: .infinity)

            // 3. Right-1 Shared Anchor: `mic` morphs in-slot into circular `■` Stop-to-Edit
            Button {
                if isVoiceActive {
                    triggerVoiceHaptic(.light)
                    voiceManager.stopRecordingAndKeepDraft()
                    triggerVoiceEditHandoffHighlight()
                } else {
                    triggerVoiceHaptic(.light)
                    voiceManager.toggleRecording(
                        existingDraft: currentDraftText,
                        appLanguage: lang,
                        contextTextHint: voiceContextHint
                    ) { updatedDraft in
                        setCurrentDraftText(updatedDraft)
                    }
                }
            } label: {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.surfaceBadge)
                        .frame(width: 36, height: 36)
                        .scaleEffect(isVoiceActive ? 1.0 : 0.58)
                        .opacity(isVoiceActive ? (isFinishingVoice ? 0.45 : 1.0) : 0.0)

                    Image(systemName: "mic")
                        .font(.system(size: 15.5, weight: .regular))
                        .foregroundStyle(
                            voiceManager.isRefining ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary
                        )
                        .opacity(isVoiceActive ? 0.0 : 1.0)
                        .scaleEffect(isVoiceActive ? 0.65 : 1.0)

                    RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                        .fill(AntigravityTheme.inkReading)
                        .frame(width: 10.5, height: 10.5)
                        .opacity(isVoiceActive ? (isFinishingVoice ? 0.45 : 1.0) : 0.0)
                        .scaleEffect(isVoiceActive ? 1.0 : 0.48)
                }
                .frame(width: 36, height: 36)
                .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(isVoiceActive && isFinishingVoice)
            .contextMenu {
                Section(lang.t("Voice Dictation Language", "语音识别语言")) {
                    ForEach(VoiceDictationLanguage.allCases) { option in
                        Button {
                            voiceManager.selectLanguage(
                                option,
                                existingDraft: currentDraftText,
                                appLanguage: lang,
                                contextTextHint: voiceContextHint
                            ) { updatedDraft in
                                setCurrentDraftText(updatedDraft)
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
            .accessibilityLabel(
                isVoiceActive
                    ? lang.t("Stop dictation and edit", "停止收音并编辑")
                    : lang.t("Dictate message", "语音输入")
            )
            .accessibilityIdentifier(isVoiceActive ? "composer-btn-voice-stop" : "composer-btn-mic")

            // 3.5. Compact Mid-Turn Alternate Action Pill (appears inline inside toolbar only while streaming with draft)
            let showInlineMidTurnAlternate = isMidTurnStreaming && canSendDraft && !isVoiceActive && !isSendBlocked
            if showInlineMidTurnAlternate {
                Button {
                    AntigravityHaptics.lightImpact()
                    submitMessage(
                        deliveryStrategyOverride: defaultMidTurnIsSteer ? .whenIdle : .nextInvocation
                    )
                } label: {
                    HStack(spacing: 3.5) {
                        Image(systemName: defaultMidTurnIsSteer ? "clock" : "bolt.fill")
                            .font(.system(size: 10.5, weight: .bold))
                        Text(defaultMidTurnIsSteer ? lang.t("Queue", "排队") : lang.t("Steer", "引导"))
                            .font(.system(size: 12, weight: .semibold))
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundStyle(defaultMidTurnIsSteer ? AntigravityTheme.inkSecondary : AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 9.5)
                    .frame(height: 34)
                    .background(
                        defaultMidTurnIsSteer
                            ? AntigravityTheme.surfacePopover
                            : AntigravityTheme.accentPeriwinkle.opacity(0.15),
                        in: Capsule()
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(
                                defaultMidTurnIsSteer
                                    ? AntigravityTheme.cardBorder
                                    : AntigravityTheme.accentPeriwinkle.opacity(0.32),
                                lineWidth: 0.75
                            )
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .transition(.opacity.combined(with: .scale(scale: 0.92)))
                .accessibilityLabel(
                    defaultMidTurnIsSteer
                        ? lang.t("Queue after current turn", "当前轮次完成后发送")
                        : lang.t("Steer agent at next step", "在下一步推理前立即引导")
                )
                .accessibilityIdentifier(defaultMidTurnIsSteer ? "composer-btn-queue-now" : "composer-btn-steer-now")
            }

            // 4. Right-2 Shared Anchor: `→` Send / `⚡` Steer / Stop stays 100% physically pinned (zero flicker!)
            Button {
                if isVoiceActive {
                    triggerVoiceHaptic(.medium)
                    voiceManager.finishRecordingAndSend {
                        submitMessage()
                    }
                } else {
                    handlePrimaryAction()
                }
            } label: {
                ZStack {
                    Circle()
                        .fill(pinnedSendBackground)
                        .overlay {
                            if showPinnedStreamingStop {
                                Circle()
                                    .stroke(AntigravityTheme.cardBorder, lineWidth: 1)
                            }
                        }
                        .frame(width: 36, height: 36)

                    if isVoiceActive && isFinishingVoice {
                        ProgressView()
                            .controlSize(.small)
                            .tint(AntigravityTheme.inkOnPrimaryCTA)
                    } else if showPinnedStreamingStop {
                        RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                            .fill(pinnedSendForeground)
                            .frame(width: 11.5, height: 11.5)
                    } else {
                        Image(systemName: pinnedSendIconName)
                            .font(.system(size: pinnedSendIconSize, weight: .bold))
                            .foregroundStyle(pinnedSendForeground)
                    }
                }
                .frame(width: 36, height: 36)
                .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(isPinnedSendDisabled)
            .animation(.snappy(duration: 0.2), value: primaryActionMode)
            .animation(.snappy(duration: 0.2), value: canSendDraft)
            .animation(.snappy(duration: 0.2), value: isFinishingVoice)
            .accessibilityLabel(
                isVoiceActive
                    ? (isMidTurnSteer
                        ? lang.t("Finish dictation and steer agent", "完成语音并立即引导代理")
                        : lang.t("Finish dictation and send", "完成语音并发送"))
                    : primaryActionAccessibilityLabel
            )
            .accessibilityIdentifier(isVoiceActive ? "composer-btn-voice-send" : primaryActionAccessibilityId)
        }
        .animation(morphSpring, value: isVoiceActive)
        .animation(AntigravityMotion.disclosure(reduceMotion: reduceMotion), value: isMidTurnStreaming && canSendDraft && !isVoiceActive && !isSendBlocked)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(isVoiceActive ? "composer-voice-recording-bar" : "composer-idle-toolbar")
    }

    // MARK: - Post-Sheet Action Handoff (PhotosPicker, FileImporter, Mentions, Actions, Drive Setup)

    private func presentPendingPostSheetActionIfNeeded() {
        guard let next = pendingPostSheetAction else { return }
        pendingPostSheetAction = nil
        pendingPostSheetTask?.cancel()
        pendingPostSheetTask = Task { @MainActor in
            // Allow UIKit sheet dismissal transition to finish cleanly before presenting system pickers or navigation.
            try? await Task.sleep(for: .milliseconds(220))
            guard !Task.isCancelled, activeModalSheet == nil else { return }
            switch next {
            case .photos:
                isShowingPhotoPicker = true
            case .files:
                isShowingFileImporter = true
            case .triggerMentions(let token):
                if let onRequestOpenMentions {
                    onRequestOpenMentions(token)
                } else {
                    let updated = MentionAutocompleteEngine.appendMentionTrigger(
                        toDraft: currentDraftText,
                        token: token
                    )
                    setCurrentDraftText(updated)
                    isMentionPopupDismissed = false
                }
                isInputFocused = true
            case .triggerActions:
                store.isSlashPopupDismissedManually = false
                if let onRequestOpenActions {
                    onRequestOpenActions()
                } else if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: currentDraftText) {
                    setCurrentDraftText(prepared)
                } else {
                    isStandaloneSlashPopupForced = true
                }
                isInputFocused = true
            case .openDriveSetup:
                store.openGlobalCustomizations()
            }
        }
    }

    private func importSelectedPhotoItems(_ items: [PhotosPickerItem]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let existingImageCount = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        let expectedTotalImages = existingImageCount + items.count

        var failedCount = 0
        for item in items {
            let preferredMime = item.supportedContentTypes.first?.preferredMIMEType
            guard let rawData = try? await item.loadTransferable(type: Data.self), !rawData.isEmpty else {
                failedCount += 1
                continue
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                Self.prepareImagePayload(
                    from: rawData,
                    preferredMimeType: preferredMime,
                    expectedTotalImages: expectedTotalImages
                )
            }.value
            guard let prepared else {
                failedCount += 1
                continue
            }
            let label = uniqueAttachmentLabel(base: "photo", ext: prepared.fileExtension)
            let chipId = UUID().uuidString
            let chip = ComposerAttachmentChip(
                id: chipId,
                kind: .imageScreenshot,
                label: label,
                targetUri: "attachment://photo/\(chipId)/\(label)",
                mimeType: prepared.mimeType,
                byteSize: prepared.byteSize,
                inlineBase64Data: prepared.base64
            )
            store.composerAttachments.append(chip)
            if !attachedChipLabels.contains(label) {
                attachedChipLabels.append(label)
            }
        }
        await rebalanceAttachedImagesIfNeeded()
        if failedCount > 0 {
            mediaErrorMessage = failedCount == 1
                ? lang.t("Could not load 1 selected photo.", "无法加载 1 张所选照片。")
                : lang.t("Could not load \(failedCount) selected photos.", "无法加载 \(failedCount) 张所选照片。")
        }
    }

    private func importSelectedFileURLs(_ urls: [URL]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let incomingImageCount = urls.filter {
            ["png", "jpg", "jpeg", "webp", "heic", "heif", "gif"].contains($0.pathExtension.lowercased())
        }.count
        let existingImageCount = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        let expectedTotalImages = max(1, existingImageCount + incomingImageCount)

        var failedCount = 0
        for url in urls {
            let ext = url.pathExtension.lowercased()
            let originalName = url.lastPathComponent.isEmpty ? "file" : url.lastPathComponent
            let kind: ComposerAttachmentChip.Kind = {
                if ext == "pdf" { return .pdfDocument }
                if ext == "zip" { return .archiveZip }
                if ["png", "jpg", "jpeg", "webp", "heic", "heif", "gif"].contains(ext) { return .imageScreenshot }
                if ["m4a", "mp3", "wav", "aac", "flac"].contains(ext) { return .audioRecording }
                if ["mp4", "mov", "m4v"].contains(ext) { return .videoClip }
                return .genericFile
            }()
            let inferredMime = UTType(filenameExtension: ext)?.preferredMIMEType ?? "application/octet-stream"

            let prepared: PreparedMediaPayload? = await Task.detached(priority: .userInitiated) {
                let accessed = url.startAccessingSecurityScopedResource()
                defer {
                    if accessed { url.stopAccessingSecurityScopedResource() }
                }
                guard let rawData = try? Data(contentsOf: url), !rawData.isEmpty else {
                    return nil
                }
                if kind == .imageScreenshot {
                    return Self.prepareImagePayload(
                        from: rawData,
                        preferredMimeType: inferredMime,
                        expectedTotalImages: expectedTotalImages
                    )
                }
                let maxFileBytes = 8 * 1024 * 1024
                guard rawData.count <= maxFileBytes else { return nil }
                return PreparedMediaPayload(
                    base64: rawData.base64EncodedString(),
                    mimeType: inferredMime,
                    byteSize: rawData.count,
                    fileExtension: ext.isEmpty ? "bin" : ext
                )
            }.value

            guard let prepared else {
                failedCount += 1
                continue
            }

            let chipLabel: String = {
                if kind == .imageScreenshot && (ext == "heic" || ext == "heif") {
                    let stem = (originalName as NSString).deletingPathExtension
                    return "\(stem).\(prepared.fileExtension)"
                }
                return originalName
            }()
            let uniqueLabel = attachedChipLabels.contains(chipLabel)
                ? uniqueAttachmentLabel(base: (chipLabel as NSString).deletingPathExtension, ext: prepared.fileExtension)
                : chipLabel
            let chipId = UUID().uuidString
            let chip = ComposerAttachmentChip(
                id: chipId,
                kind: kind,
                label: uniqueLabel,
                targetUri: "attachment://file/\(chipId)/\(uniqueLabel)",
                mimeType: prepared.mimeType,
                byteSize: prepared.byteSize,
                inlineBase64Data: prepared.base64
            )
            store.composerAttachments.append(chip)
            if !attachedChipLabels.contains(uniqueLabel) {
                attachedChipLabels.append(uniqueLabel)
            }
        }
        await rebalanceAttachedImagesIfNeeded()
        if failedCount > 0 {
            mediaErrorMessage = lang.t("Some files could not be attached (exceeds 8 MB or unreadable).", "部分文件无法附加（超过 8 MB 或不可读）。")
        }
    }

    private func rebalanceAttachedImagesIfNeeded() async {
        let snapshot = store.composerAttachments
        guard InlineMediaBudget.totalInlineImageRawBytes(in: snapshot) > InlineMediaBudget.maxTotalTurnImageBytes else {
            return
        }
        let imageCount = snapshot.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        guard imageCount > 0 else { return }
        let perChipBudget = InlineMediaBudget.perImageByteBudget(totalImageCount: imageCount)
        let rebalanced = await Task.detached(priority: .userInitiated) {
            snapshot.map { chip -> ComposerAttachmentChip in
                guard chip.kind == .imageScreenshot,
                      let b64 = chip.inlineBase64Data,
                      !b64.isEmpty else {
                    return chip
                }
                let currentBytes = chip.byteSize ?? InlineMediaBudget.estimatedRawBytesFromBase64(b64.count)
                guard currentBytes > perChipBudget,
                      let raw = Data(base64Encoded: b64),
                      let recompressed = Self.prepareImagePayload(
                          from: raw,
                          preferredMimeType: chip.mimeType,
                          expectedTotalImages: imageCount
                      ) else {
                    return chip
                }
                var updated = chip
                updated.mimeType = recompressed.mimeType
                updated.byteSize = recompressed.byteSize
                updated.inlineBase64Data = recompressed.base64
                return updated
            }
        }.value
        store.composerAttachments = rebalanced
    }

    private func uniqueAttachmentLabel(base: String, ext: String) -> String {
        let cleanBase = base.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "photo" : base
        let cleanExt = ext.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "jpg" : ext
        var counter = 1
        while true {
            let candidate = "\(cleanBase)-\(counter).\(cleanExt)"
            if !attachedChipLabels.contains(candidate)
                && !store.composerAttachments.contains(where: { $0.label == candidate }) {
                return candidate
            }
            counter += 1
        }
    }

    private nonisolated static func prepareImagePayload(
        from rawData: Data,
        preferredMimeType: String?,
        expectedTotalImages: Int = 1
    ) -> PreparedMediaPayload? {
        #if canImport(UIKit)
        guard let image = UIImage(data: rawData) else { return nil }
        // Enforce both per-image and total-turn raw byte budgets (`<= 1,536 KB` total raw across all
        // attached photos) so double Base64 encoding over Desktop Cloud Relay stays well under gRPC's 4 MB ceiling.
        let maxEncodedBytes = InlineMediaBudget.perImageByteBudget(totalImageCount: expectedTotalImages)
        let maxPassthroughBytes = maxEncodedBytes
        let maxDimension = CGFloat(InlineMediaBudget.maxDimensionPx(forByteBudget: maxEncodedBytes))
        let pixelWidth = image.size.width * image.scale
        let pixelHeight = image.size.height * image.scale
        let largest = max(pixelWidth, pixelHeight)

        let lowerMime = (preferredMimeType ?? "").lowercased()
        let isStandardWebImage = lowerMime == "image/png" || lowerMime == "image/jpeg" || lowerMime == "image/jpg"
        let hasUpOrientation = image.imageOrientation == .up
        if isStandardWebImage && hasUpOrientation && largest <= maxDimension && rawData.count <= maxPassthroughBytes {
            let normalizedMime = lowerMime == "image/png" ? "image/png" : "image/jpeg"
            let ext = normalizedMime == "image/png" ? "png" : "jpg"
            return PreparedMediaPayload(
                base64: rawData.base64EncodedString(),
                mimeType: normalizedMime,
                byteSize: rawData.count,
                fileExtension: ext
            )
        }

        let baseScale: CGFloat = largest > maxDimension && largest > 0 ? (maxDimension / largest) : 1.0
        let scaleSteps: [CGFloat] = [1.0, 0.75, 0.55]
        var encoded: Data? = nil
        var lastRenderedImage: UIImage? = nil

        for stepScale in scaleSteps {
            let effectiveScale = baseScale * stepScale
            let targetSize = CGSize(
                width: max(1, (pixelWidth * effectiveScale).rounded()),
                height: max(1, (pixelHeight * effectiveScale).rounded())
            )
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1.0
            format.opaque = (lowerMime != "image/png") || stepScale < 1.0
            let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
            let normalizedImage = renderer.image { _ in
                image.draw(in: CGRect(origin: .zero, size: targetSize))
            }
            lastRenderedImage = normalizedImage

            let qualities: [CGFloat] = stepScale == 1.0 ? [0.76, 0.64, 0.52, 0.40] : [0.42, 0.34]
            var fitWithinBudget = false
            for quality in qualities {
                if let jpeg = normalizedImage.jpegData(compressionQuality: quality) {
                    encoded = jpeg
                    if jpeg.count <= maxEncodedBytes {
                        fitWithinBudget = true
                        break
                    }
                }
            }
            if fitWithinBudget {
                break
            }
        }
        guard let finalData = encoded ?? lastRenderedImage?.pngData(), !finalData.isEmpty else {
            return nil
        }
        let mime = encoded != nil ? "image/jpeg" : "image/png"
        let ext = encoded != nil ? "jpg" : "png"
        return PreparedMediaPayload(
            base64: finalData.base64EncodedString(),
            mimeType: mime,
            byteSize: finalData.count,
            fileExtension: ext
        )
        #else
        let mime = preferredMimeType ?? "image/jpeg"
        let ext = mime.contains("png") ? "png" : "jpg"
        return PreparedMediaPayload(
            base64: rawData.base64EncodedString(),
            mimeType: mime,
            byteSize: rawData.count,
            fileExtension: ext
        )
        #endif
    }

    // MARK: - Actions

    private func handleSlashCommandSelection(_ cmd: SlashCommandItem) {
        isStandaloneSlashPopupForced = false
        if cmd.executionKind == .clientAction {
            setCurrentDraftText("")
            handleImmediateClientAction(cmd)
            return
        }
        let updated = SlashCommandItem.applySelection(cmd, toDraft: currentDraftText)
        setCurrentDraftText(updated)
    }

    private func handleImmediateClientAction(_ cmd: SlashCommandItem) {
        dismissComposerKeyboard()
        switch cmd.command.lowercased() {
        case "/model":
            openComposerSheet(.modelAndMode)
        case "/permissions":
            openComposerSheet(.permissions)
        case "/voice":
            store.startVoiceMode()
        case "/new":
            attachedChipLabels.removeAll()
            store.composerAttachments.removeAll()
            if !isHomeComposer {
                _ = store.executeImmediateSlashClientAction(cmd)
            }
        default:
            _ = store.executeImmediateSlashClientAction(cmd)
        }
    }

    private func handlePrimaryAction() {
        switch primaryActionMode {
        case .disabledSend:
            break
        case .stop:
            voiceManager.stopRecording()
            store.stopActiveCascadeStreaming()
        case .send:
            submitMessage()
        }
    }

    private func submitMessage(deliveryStrategyOverride: MessageDeliveryStrategy? = nil) {
        guard !isSendBlocked else { return }
        voiceManager.stopRecording()
        mediaErrorMessage = nil
        let trimmed = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasWorkflow = !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        guard !trimmed.isEmpty || !attachedChipLabels.isEmpty || !store.composerAttachments.isEmpty || hasWorkflow else { return }

        if !hasWorkflow, let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed) {
            setCurrentDraftText("")
            handleImmediateClientAction(clientCmd)
            return
        }

        let existingByLabel = Dictionary(
            store.composerAttachments.map { ($0.label, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        let effectiveLabels: [String] = {
            var merged = attachedChipLabels
            for chip in store.composerAttachments where !merged.contains(chip.label) {
                merged.append(chip.label)
            }
            return merged
        }()
        let resolvedAttachments: [ComposerAttachmentChip] = effectiveLabels.map { label in
            if let existing = existingByLabel[label] {
                return existing
            }
            let cleanFile = label.replacingOccurrences(of: "@", with: "")
            let mentionWorkspaceUri = activeMentionWorkspaceUri
            let targetUri: String
            if mentionWorkspaceUri.hasPrefix("cloud://") || mentionWorkspaceUri.isEmpty {
                targetUri = store.isVerificationMode
                    ? "file:///Users/wl/code/ledger-svc/\(cleanFile)"
                    : "antigravity://file/\(cleanFile)"
            } else {
                let rawPath = mentionWorkspaceUri
                    .replacingOccurrences(of: "file://", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                targetUri = "file:///\(rawPath)/\(cleanFile)"
            }
            return ComposerAttachmentChip(
                kind: .fileMention,
                label: label,
                targetUri: targetUri
            )
        }
        if store.composerAttachments != resolvedAttachments {
            store.composerAttachments = resolvedAttachments
        }
        let didDispatch: Bool
        if let onSubmitDraft {
            onSubmitDraft(trimmed)
            didDispatch = true
        } else {
            if store.composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines) != trimmed {
                store.composerDraftText = trimmed
            }
            didDispatch = store.sendCurrentDraft(
                bypassStreamingQueue: deliveryStrategyOverride == .nextInvocation,
                deliveryStrategyOverride: deliveryStrategyOverride
            )
        }
        if didDispatch {
            setCurrentDraftText("")
            if !attachedChipLabels.isEmpty {
                attachedChipLabels.removeAll()
            }
        }
    }
}
