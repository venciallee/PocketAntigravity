import Foundation
import Observation
import AntigravityData
#if canImport(WatchConnectivity) && os(watchOS)
import WatchConnectivity
#endif
#if canImport(WidgetKit) && os(watchOS)
import WidgetKit
#endif

/// Navigation routes pushed onto `NavigationStack` inside `PocketAGYWatch`.
public enum WatchNavigationDestination: Hashable, Sendable {
    case devices
    case chat(cascadeId: String)
    case artifact(cascadeId: String)
    case changes(cascadeId: String)
}

/// Central `@Observable` Watch state coordinator handling `WatchConnectivity` sync with iPhone,
/// local offline snapshot persistence + Complication mirroring, Handoff (`NSUserActivity`),
/// Path A voice capture / native TTS playback / interruption Resume, guarded approval voice confirm,
/// and deterministic `--watch-verify` / `POCKETAGY_WATCH_VERIFY` scene launching.
@MainActor
@Observable
public final class WatchAppStore {
    public static let cachedSnapshotDefaultsKey = "pocketagy.watch.cached_snapshot.v1"

    // MARK: - Synced Data State
    public var snapshot: WatchCompanionSnapshot
    public var isPhoneReachable: Bool = false
    public var hasSyncedFromPhone: Bool = false
    public var isVerificationMode: Bool = false
    public var activeVerifyScene: WatchVerifySceneCase? = nil
    public var statusToastMessage: String? = nil

    // MARK: - Navigation & Sheet State
    public var navigationPath: [WatchNavigationDestination] = []
    public var isVoiceSheetPresented: Bool = false
    /// `nil` means creating a brand-new task (`To: New task`), matching the top-right mic CTA on `W01_SESSIONS`.
    /// Non-nil targets an existing session (from `W03` chat FAB or `W08` Reply by voice).
    public var voiceTargetCascadeId: String? = nil
    public var voiceCommittedText: String = ""
    public var voicePartialWord: String = ""
    public var isVoiceListening: Bool = false
    public var activeApprovalSheet: WatchPendingApproval? = nil
    public var acceptedChangesCascadeIds: Set<String> = []
    public var proceededArtifactIds: Set<String> = []
    public var isAuthorizingApproval: Bool = false

    // MARK: - Path A Voice Engine & Guarded Approval Confirmation State
    public let voiceEngine = WatchVoiceEngine()
    public var activeVoiceSessionId: String? = nil
    public var isApprovalVoiceListening: Bool = false
    public var voiceApprovalCountdownApproval: WatchPendingApproval? = nil
    public var voiceApprovalCountdownSecondsRemaining: Double = 0

    // MARK: - Wrist-Unlock Guard, Handoff Activity & Connectivity Proxy
    private let wristAuthorizer: any WatchWristUnlockAuthorizing
    private var currentHandoffActivity: NSUserActivity?
    private var toastClearTask: Task<Void, Never>?
    private var voiceApprovalCountdownTask: Task<Void, Never>?
    private var activeVoiceCapturePurpose: WatchVoiceCapturePurpose = .dictatePrompt
    private var voiceCaptureTargetApproval: WatchPendingApproval? = nil
    #if canImport(WatchConnectivity) && os(watchOS)
    private var sessionDelegateProxy: WatchSessionDelegateProxy?
    #endif

    public init(wristAuthorizer: (any WatchWristUnlockAuthorizing)? = nil) {
        let launchScene = Self.detectLaunchVerifyScene()
        if let wristAuthorizer {
            self.wristAuthorizer = wristAuthorizer
        } else if launchScene != nil {
            self.wristAuthorizer = Self.detectVerifyWristLocked()
                ? LockedOffWristVerifier()
                : AlwaysAuthorizedWristVerifier()
        } else {
            self.wristAuthorizer = WatchWristUnlockGuard()
        }

        if let launchScene {
            self.snapshot = WatchVerificationFixtures.makeSnapshot(for: launchScene)
            self.isVerificationMode = true
            self.hasSyncedFromPhone = true
            self.activeVerifyScene = launchScene
        } else if let cached = Self.loadCachedSnapshot() {
            self.snapshot = cached
            self.isVerificationMode = false
            self.hasSyncedFromPhone = true
        } else {
            self.snapshot = .emptyAwaitingSync
            self.isVerificationMode = false
            self.hasSyncedFromPhone = false
        }

        wireVoiceEngineCallbacks()

        if let launchScene {
            configureForVerifyScene(launchScene)
        } else {
            activateWatchConnectivity()
        }

        if let deepLinkStr = Self.detectLaunchDeepLink(),
           let url = URL(string: deepLinkStr) {
            handleDeepLinkURL(url)
        }
    }

    private func wireVoiceEngineCallbacks() {
        voiceEngine.onAutoCaptureReady = { [weak self] pcm, purpose in
            guard let self else { return }
            self.dispatchCapturedAudioForTranscription(pcm: pcm, purpose: purpose)
        }
        voiceEngine.onFallbackDictationRequested = { [weak self] in
            guard let self, !self.isVerificationMode else { return }
            self.launchNativeWatchDictationFallback()
        }
    }

    // MARK: - Launch Verification Detection (`--watch-verify` / `POCKETAGY_WATCH_VERIFY`)

    public static func detectLaunchVerifyScene() -> WatchVerifySceneCase? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETAGY_WATCH_VERIFY"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !envVal.isEmpty {
            return parseSceneCase(envVal)
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-verify"), idx + 1 < args.count {
            return parseSceneCase(args[idx + 1])
        }
        return nil
    }

    public static func detectVerifyWristLocked() -> Bool {
        if let envVal = ProcessInfo.processInfo.environment["POCKETAGY_WATCH_WRIST_LOCKED"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           envVal == "1" || envVal == "true" || envVal == "yes" {
            return true
        }
        return CommandLine.arguments.contains("--watch-wrist-locked")
    }

    public static func detectVerifyVoiceInterrupted() -> Bool {
        if let envVal = ProcessInfo.processInfo.environment["POCKETAGY_WATCH_VOICE_INTERRUPTED"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           envVal == "1" || envVal == "true" || envVal == "yes" {
            return true
        }
        return CommandLine.arguments.contains("--watch-voice-interrupted")
    }

    public static func detectVerifyApprovalRisk() -> WatchApprovalRiskLevel? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETAGY_WATCH_APPROVAL_RISK"]?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
           !envVal.isEmpty {
            return WatchApprovalRiskLevel(rawValue: envVal)
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-approval-risk"), idx + 1 < args.count {
            return WatchApprovalRiskLevel(rawValue: args[idx + 1].lowercased())
        }
        return nil
    }

    public static func detectLaunchDeepLink() -> String? {
        if let envVal = ProcessInfo.processInfo.environment["POCKETAGY_WATCH_DEEPLINK"]?
            .trimmingCharacters(in: .whitespacesAndNewlines),
           !envVal.isEmpty {
            return envVal
        }
        let args = CommandLine.arguments
        if let idx = args.firstIndex(of: "--watch-deeplink"), idx + 1 < args.count {
            return args[idx + 1]
        }
        return nil
    }

    public static func parseSceneCase(_ raw: String) -> WatchVerifySceneCase? {
        let upper = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if let exact = WatchVerifySceneCase(rawValue: upper) {
            return exact
        }
        switch upper {
        case "W01", "SESSIONS": return .sessions
        case "W02", "DEVICES": return .devices
        case "W03", "CHAT", "CHAT_STREAM": return .chatStream
        case "W04", "ARTIFACT", "ARTIFACT_SUMMARY": return .artifactSummary
        case "W05", "CHANGES", "CHANGES_COMPACT": return .changedFilesCompact
        case "W06", "CHANGES_GROUPED", "GROUPED": return .changedFilesGrouped
        case "W07", "VOICE", "VOICE_INPUT": return .voiceInput
        case "W08", "APPROVAL", "NOTIFICATION": return .approvalNotification
        default: return nil
        }
    }

    public func configureForVerifyScene(_ scene: WatchVerifySceneCase) {
        isVerificationMode = true
        hasSyncedFromPhone = true
        activeVerifyScene = scene
        snapshot = WatchVerificationFixtures.makeSnapshot(for: scene)
        navigationPath = []
        isVoiceSheetPresented = false
        activeApprovalSheet = nil
        voiceEngine.cancelAll()

        switch scene {
        case .sessions:
            break
        case .devices:
            navigationPath = [.devices]
        case .chatStream:
            navigationPath = [.chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)]
        case .artifactSummary:
            navigationPath = [
                .chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId),
                .artifact(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)
            ]
        case .changedFilesCompact, .changedFilesGrouped:
            navigationPath = [
                .chat(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId),
                .changes(cascadeId: WatchVerificationFixtures.rateLimiterCascadeId)
            ]
        case .voiceInput:
            voiceTargetCascadeId = WatchVerificationFixtures.rateLimiterCascadeId
            voiceCommittedText = WatchVerificationFixtures.sampleVoiceCommittedTranscript
            voicePartialWord = WatchVerificationFixtures.sampleVoicePartialWord
            isVoiceSheetPresented = true
            if Self.detectVerifyVoiceInterrupted() {
                isVoiceListening = false
                voiceEngine.simulateInterruption(from: .listening)
            } else {
                isVoiceListening = true
                voiceEngine.phase = .listening
            }
        case .approvalNotification:
            let selectedApproval: WatchPendingApproval
            switch Self.detectVerifyApprovalRisk() {
            case .low:
                selectedApproval = WatchVerificationFixtures.makeLowRiskPendingApproval()
            case .high:
                selectedApproval = WatchVerificationFixtures.makeHighRiskPendingApproval()
            case .standard, .none:
                selectedApproval = snapshot.activeApproval ?? WatchVerificationFixtures.makePendingApproval()
            }
            snapshot.activeApproval = selectedApproval
            if !snapshot.sessions.isEmpty {
                snapshot.sessions[0].pendingApproval = selectedApproval
            }
            activeApprovalSheet = selectedApproval
        }
    }

    // MARK: - Complication, Smart Stack & Action Button Deep-Link Routing

    public func handleDeepLinkURL(_ url: URL) {
        guard let route = WatchDeepLinkRoute.parse(url: url) else { return }
        handleDeepLinkRoute(route)
    }

    public func handleDeepLinkRoute(_ route: WatchDeepLinkRoute) {
        WatchHaptics.click()
        switch route {
        case .home:
            activeApprovalSheet = nil
            dismissVoiceInput()
            navigationPath = []
        case .devices:
            activeApprovalSheet = nil
            dismissVoiceInput()
            navigationPath = [.devices]
        case .newVoiceTask:
            activeApprovalSheet = nil
            openNewVoiceTask()
        case .voiceReply(let cascadeId):
            activeApprovalSheet = nil
            openVoiceInput(for: cascadeId)
        case .session(let cascadeId):
            activeApprovalSheet = nil
            dismissVoiceInput()
            navigationPath = [.chat(cascadeId: cascadeId)]
        case .approval(let cascadeId):
            dismissVoiceInput()
            if let cascadeId,
               let matching = snapshot.sessions.first(where: { $0.cascadeId == cascadeId })?.pendingApproval {
                activeApprovalSheet = matching
            } else if let active = snapshot.activeApproval
                        ?? snapshot.sessions.first(where: { $0.pendingApproval != nil })?.pendingApproval {
                activeApprovalSheet = active
            } else {
                navigationPath = []
                showToast("No pending approvals")
            }
        }
    }

    // MARK: - Derived Lookups

    public func session(for cascadeId: String) -> WatchSessionSnapshot? {
        snapshot.sessions.first(where: { $0.cascadeId == cascadeId })
    }

    public var isVoiceNewTask: Bool {
        voiceTargetCascadeId == nil
    }

    public var voiceTargetSession: WatchSessionSnapshot? {
        guard let id = voiceTargetCascadeId else { return nil }
        return session(for: id)
    }

    public var voiceTargetDisplayTitle: String {
        voiceTargetSession?.title ?? "New task"
    }

    public var combinedVoiceDraftText: String {
        (voiceCommittedText + voicePartialWord).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public var voicePhase: WatchVoiceSessionPhase {
        voiceEngine.phase
    }

    // MARK: - User Actions (Optimistic Local Update + WatchConnectivity Dispatch)

    public func selectDevice(_ device: WatchDeviceSnapshot) {
        guard device.isOnline || isVerificationMode else {
            showToast("\(device.name) is offline")
            WatchHaptics.failure()
            return
        }
        snapshot.activeDeviceId = device.id
        snapshot.activeDeviceName = device.name
        snapshot.activeDeviceKind = device.kind
        snapshot.activeDeviceOnline = device.isOnline
        for idx in snapshot.devices.indices {
            snapshot.devices[idx].isSelected = (snapshot.devices[idx].id == device.id)
        }
        persistCachedSnapshot()
        sendCommand(WatchRemoteCommand(kind: .selectDevice, deviceId: device.id))
        if !navigationPath.isEmpty {
            navigationPath.removeLast()
        }
    }

    /// Top-right mic CTA on `W01_SESSIONS` (or Complication / Action Button): opens Voice Input targeting **New task** creation.
    public func openNewVoiceTask() {
        voiceTargetCascadeId = nil
        if isVerificationMode {
            voiceCommittedText = WatchVerificationFixtures.sampleNewTaskVoiceTranscript
            voicePartialWord = ""
        } else {
            voiceCommittedText = ""
            voicePartialWord = ""
        }
        isVoiceSheetPresented = true
        beginVoiceSession(purpose: .dictatePrompt)
    }

    /// Chat FAB (`W03`) or Approval Reply (`W08`): opens Voice Input targeting a specific session.
    public func openVoiceInput(for cascadeId: String? = nil) {
        voiceTargetCascadeId = cascadeId
        if !isVerificationMode {
            voiceCommittedText = ""
            voicePartialWord = ""
        } else if voiceCommittedText.isEmpty && voicePartialWord.isEmpty {
            voiceCommittedText = WatchVerificationFixtures.sampleVoiceCommittedTranscript
            voicePartialWord = WatchVerificationFixtures.sampleVoicePartialWord
        }
        isVoiceSheetPresented = true
        beginVoiceSession(purpose: .dictatePrompt)
    }

    public func dismissVoiceInput() {
        isVoiceListening = false
        isVoiceSheetPresented = false
        activeVoiceSessionId = nil
        voiceEngine.cancelAll()
    }

    public func beginVoiceSession(purpose: WatchVoiceCapturePurpose = .dictatePrompt) {
        activeVoiceCapturePurpose = purpose
        activeVoiceSessionId = UUID().uuidString
        isVoiceListening = true
        voiceEngine.startListening(
            purpose: purpose,
            isVerificationMode: isVerificationMode,
            canStreamToPhone: isPhoneReachable
        )
    }

    public func toggleVoiceCaptureOrStop() {
        WatchHaptics.click()
        if voiceEngine.phase == .interrupted {
            resumeVoiceSession()
            return
        }
        if voiceEngine.phase == .speaking {
            // Instant barge-in: stop TTS and resume listening.
            beginVoiceSession(purpose: .dictatePrompt)
            return
        }
        if isVoiceListening || voiceEngine.phase == .listening {
            isVoiceListening = false
            if isVerificationMode {
                voiceEngine.phase = .idle
            } else {
                let pcm = voiceEngine.stopCaptureAndCollectPCM()
                if !pcm.isEmpty {
                    dispatchCapturedAudioForTranscription(pcm: pcm, purpose: .dictatePrompt)
                } else {
                    voiceEngine.phase = .idle
                }
            }
        } else {
            beginVoiceSession(purpose: .dictatePrompt)
        }
    }

    public func resumeVoiceSession() {
        WatchHaptics.click()
        isVoiceListening = true
        voiceEngine.resumeAfterInterruption(
            isVerificationMode: isVerificationMode,
            canStreamToPhone: isPhoneReachable
        )
    }

    public func toggleVoiceMute() {
        WatchHaptics.click()
        voiceEngine.toggleMute()
    }

    public func toggleVoiceFeedback() {
        WatchHaptics.click()
        voiceEngine.isVoiceFeedbackEnabled.toggle()
        showToast(voiceEngine.isVoiceFeedbackEnabled ? "Voice reply on" : "Voice reply muted")
    }

    public func launchNativeWatchDictationFallback() {
        voiceEngine.presentSystemDictation(suggestions: []) { [weak self] text in
            guard let self else { return }
            if let text, !text.isEmpty {
                if self.voiceCommittedText.isEmpty {
                    self.voiceCommittedText = text
                } else {
                    self.voiceCommittedText += " " + text
                }
                self.voicePartialWord = ""
                self.isVoiceListening = false
                self.voiceEngine.phase = .idle
            }
        }
    }

    public func cycleVoiceTargetSession() {
        guard !snapshot.sessions.isEmpty else {
            voiceTargetCascadeId = nil
            return
        }
        guard let currentId = voiceTargetCascadeId else {
            voiceTargetCascadeId = snapshot.sessions.first?.cascadeId
            return
        }
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == currentId }) {
            let nextIdx = idx + 1
            if nextIdx < snapshot.sessions.count {
                voiceTargetCascadeId = snapshot.sessions[nextIdx].cascadeId
            } else {
                voiceTargetCascadeId = nil
            }
        } else {
            voiceTargetCascadeId = nil
        }
    }

    public func submitVoiceReply() {
        // If user taps Send while still recording live audio with no text yet, finalize capture & transcribe first.
        if !isVerificationMode && combinedVoiceDraftText.isEmpty && voiceEngine.phase == .listening {
            let pcm = voiceEngine.stopCaptureAndCollectPCM()
            isVoiceListening = false
            if !pcm.isEmpty {
                dispatchCapturedAudioForTranscription(pcm: pcm, purpose: .dictatePrompt)
                return
            }
        }

        let text = combinedVoiceDraftText
        guard !text.isEmpty else {
            dismissVoiceInput()
            return
        }

        let activeDevice = snapshot.activeDeviceName
        if let targetId = voiceTargetCascadeId,
           let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == targetId }) {
            let targetTitle = snapshot.sessions[idx].title
            snapshot.sessions[idx].recentMessages.append(
                WatchChatBubbleItem(isUser: true, isVoiceInput: true, text: text)
            )
            snapshot.sessions[idx].status = .running
            snapshot.sessions[idx].statusSubtitle = "Running"
            isVoiceListening = false
            voiceCommittedText = ""
            voicePartialWord = ""
            isVoiceSheetPresented = false
            voiceEngine.cancelAll()
            WatchHaptics.success()
            persistCachedSnapshot()
            sendCommand(WatchRemoteCommand(kind: .sendVoiceReply, cascadeId: targetId, text: text))
            showToast("Sent")
            if !isVerificationMode {
                let spoken = WatchSpokenSummaryFormatter.taskDispatchedSummary(
                    targetTitle: targetTitle,
                    isNewTask: false,
                    deviceName: activeDevice
                )
                voiceEngine.speakSummary(spoken, isVerificationMode: false)
            }
        } else {
            let newId = "cas-watch-\(UUID().uuidString.prefix(6).lowercased())"
            let newTitle = WatchRemoteCommand.derivedTaskTitle(from: text)
            let isCloud = snapshot.activeDeviceKind == .cloud
            let newSession = WatchSessionSnapshot(
                cascadeId: newId,
                title: newTitle,
                status: .running,
                isCloud: isCloud,
                currentStepIndex: 1,
                totalSteps: 1,
                statusSubtitle: isCloud ? "Cloud · Starting" : "Starting…",
                hostName: snapshot.activeDeviceName,
                recentMessages: [
                    WatchChatBubbleItem(isUser: true, isVoiceInput: true, text: text)
                ]
            )
            snapshot.sessions.insert(newSession, at: 0)
            isVoiceListening = false
            voiceCommittedText = ""
            voicePartialWord = ""
            isVoiceSheetPresented = false
            voiceEngine.cancelAll()
            WatchHaptics.success()
            persistCachedSnapshot()
            sendCommand(
                WatchRemoteCommand(
                    kind: .createVoiceTask,
                    deviceId: snapshot.activeDeviceId,
                    text: text
                )
            )
            showToast("New task sent")
            if !isVerificationMode {
                let spoken = WatchSpokenSummaryFormatter.taskDispatchedSummary(
                    targetTitle: newTitle,
                    isNewTask: true,
                    deviceName: activeDevice
                )
                voiceEngine.speakSummary(spoken, isVerificationMode: false)
            }
        }
    }

    // MARK: - Approval Actions (Tiered Scope + Wrist-Unlock Gate + Guarded Spoken Yes/No)

    /// Approval action (`W08` Allow / Allow once / Always allow): requires Watch unlocked AND worn on wrist.
    public func approveCommand(
        _ approval: WatchPendingApproval,
        scope: WatchApprovalGrantScope = .once,
        confirmedByVoice: Bool = false
    ) {
        cancelVoiceApprovalCountdown()
        stopApprovalVoiceConfirmation()

        // Enforce risk tier on Watch before even prompting LAContext.
        let effectiveScope: WatchApprovalGrantScope = (scope == .always && !approval.allowsAlwaysAllow) ? .once : scope
        if confirmedByVoice && !approval.allowsVoiceConfirmation {
            WatchHaptics.failure()
            showToast("Tap or Double Tap to approve")
            return
        }

        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isAuthorizingApproval = false }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Approve \(approval.cascadeTitle) command"
            )
            guard verified else {
                WatchHaptics.failure()
                self.showToast("Unlock Watch on wrist to approve")
                return
            }
            if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == approval.cascadeId }) {
                self.snapshot.sessions[idx].status = .running
                self.snapshot.sessions[idx].currentStepIndex = min(
                    self.snapshot.sessions[idx].totalSteps,
                    approval.stepIndex + 1
                )
                self.snapshot.sessions[idx].statusSubtitle = "Step \(self.snapshot.sessions[idx].currentStepIndex) of \(self.snapshot.sessions[idx].totalSteps)"
                self.snapshot.sessions[idx].pendingApproval = nil
            }
            let nextPending = self.snapshot.sessions.first(where: {
                $0.status == .waitingApproval && $0.pendingApproval != nil
            })?.pendingApproval
            if self.snapshot.activeApproval?.id == approval.id || self.snapshot.activeApproval == nil {
                self.snapshot.activeApproval = nextPending
            }
            let remainingWaiting = self.snapshot.sessions.filter { $0.status == .waitingApproval }.count
            self.activeApprovalSheet = (!self.isVerificationMode && nextPending != nil) ? nextPending : nil
            WatchHaptics.success()
            self.persistCachedSnapshot()
            self.sendCommand(
                WatchRemoteCommand(
                    kind: .approveCommand,
                    cascadeId: approval.cascadeId,
                    stepIndex: approval.stepIndex,
                    approvalScope: effectiveScope,
                    confirmedByVoice: confirmedByVoice,
                    wristVerified: true
                )
            )
            let baseToast = effectiveScope == .always ? "Always allowed" : "Allowed"
            self.showToast(remainingWaiting > 0 ? "\(baseToast) · \(remainingWaiting) more waiting" : baseToast)
            if !self.isVerificationMode {
                let spoken = WatchSpokenSummaryFormatter.approvalResolvedSummary(approved: true, scope: effectiveScope)
                self.voiceEngine.speakSummary(spoken, isVerificationMode: false)
            }
        }
    }

    public func denyCommand(_ approval: WatchPendingApproval) {
        cancelVoiceApprovalCountdown()
        stopApprovalVoiceConfirmation()
        if let idx = snapshot.sessions.firstIndex(where: { $0.cascadeId == approval.cascadeId }) {
            snapshot.sessions[idx].status = .idle
            snapshot.sessions[idx].statusSubtitle = "Denied"
            snapshot.sessions[idx].pendingApproval = nil
        }
        let nextPending = snapshot.sessions.first(where: {
            $0.status == .waitingApproval && $0.pendingApproval != nil
        })?.pendingApproval
        if snapshot.activeApproval?.id == approval.id || snapshot.activeApproval == nil {
            snapshot.activeApproval = nextPending
        }
        let remainingWaiting = snapshot.sessions.filter { $0.status == .waitingApproval }.count
        activeApprovalSheet = (!isVerificationMode && nextPending != nil) ? nextPending : nil
        WatchHaptics.click()
        persistCachedSnapshot()
        sendCommand(
            WatchRemoteCommand(
                kind: .denyCommand,
                cascadeId: approval.cascadeId,
                stepIndex: approval.stepIndex
            )
        )
        showToast(remainingWaiting > 0 ? "Denied · \(remainingWaiting) more waiting" : "Denied")
        if !isVerificationMode {
            let spoken = WatchSpokenSummaryFormatter.approvalResolvedSummary(approved: false, scope: .once)
            voiceEngine.speakSummary(spoken, isVerificationMode: false)
        }
    }

    public func replyByVoice(for approval: WatchPendingApproval) {
        cancelVoiceApprovalCountdown()
        stopApprovalVoiceConfirmation()
        activeApprovalSheet = nil
        openVoiceInput(for: approval.cascadeId)
    }

    /// Starts guarded spoken `Yes / No` confirmation for `.low`-risk approvals only.
    public func startApprovalVoiceConfirmation(for approval: WatchPendingApproval) {
        guard approval.allowsVoiceConfirmation else {
            WatchHaptics.failure()
            showToast("Tap or Double Tap to approve")
            return
        }
        cancelVoiceApprovalCountdown()
        voiceCaptureTargetApproval = approval
        isApprovalVoiceListening = true
        activeVoiceSessionId = UUID().uuidString

        if isVerificationMode {
            voiceEngine.phase = .listening
            return
        }

        let prompt = WatchSpokenSummaryFormatter.approvalPromptSummary(for: approval)
        if voiceEngine.isVoiceFeedbackEnabled {
            voiceEngine.speakSummary(prompt, isVerificationMode: false) { [weak self] in
                guard let self, self.isApprovalVoiceListening else { return }
                self.voiceEngine.startListening(
                    purpose: .approvalConfirmation,
                    isVerificationMode: false,
                    canStreamToPhone: self.isPhoneReachable
                )
            }
        } else {
            voiceEngine.startListening(
                purpose: .approvalConfirmation,
                isVerificationMode: false,
                canStreamToPhone: isPhoneReachable
            )
        }
    }

    public func stopApprovalVoiceConfirmation() {
        isApprovalVoiceListening = false
        voiceCaptureTargetApproval = nil
        if activeVoiceCapturePurpose == .approvalConfirmation {
            voiceEngine.cancelAll()
        }
    }

    /// Applies a spoken transcript during guarded low-risk approval confirmation.
    /// Affirmative intent (`yes / 允许`) starts a 1.5s cancelable haptic countdown before invoking wrist-unlocked approval.
    public func applySpokenApprovalTranscript(_ transcript: String, for approval: WatchPendingApproval) {
        isApprovalVoiceListening = false
        let intent = WatchVoiceApprovalParser.parseIntent(from: transcript)
        switch intent {
        case .approve:
            guard approval.allowsVoiceConfirmation else {
                WatchHaptics.failure()
                showToast("Tap or Double Tap to approve")
                return
            }
            beginVoiceApprovalCountdown(for: approval)
        case .deny:
            denyCommand(approval)
        case .none:
            WatchHaptics.failure()
            showToast("Say yes or no")
        }
    }

    private func beginVoiceApprovalCountdown(for approval: WatchPendingApproval) {
        cancelVoiceApprovalCountdown()
        voiceApprovalCountdownApproval = approval
        voiceApprovalCountdownSecondsRemaining = 1.5
        WatchHaptics.notification()

        voiceApprovalCountdownTask = Task { @MainActor [weak self] in
            guard let self else { return }
            try? await Task.sleep(for: .milliseconds(500))
            guard !Task.isCancelled else { return }
            self.voiceApprovalCountdownSecondsRemaining = 1.0
            try? await Task.sleep(for: .milliseconds(500))
            guard !Task.isCancelled else { return }
            self.voiceApprovalCountdownSecondsRemaining = 0.5
            try? await Task.sleep(for: .milliseconds(500))
            guard !Task.isCancelled else { return }
            self.voiceApprovalCountdownApproval = nil
            self.voiceApprovalCountdownSecondsRemaining = 0
            self.approveCommand(approval, scope: .once, confirmedByVoice: true)
        }
    }

    public func cancelVoiceApprovalCountdown() {
        voiceApprovalCountdownTask?.cancel()
        voiceApprovalCountdownTask = nil
        voiceApprovalCountdownApproval = nil
        voiceApprovalCountdownSecondsRemaining = 0
    }

    /// Approval action (`W04` Proceed on Implementation Plan): requires Watch to be unlocked AND worn on wrist.
    public func proceedPlan(cascadeId: String, artifact: WatchArtifactSummarySnapshot) {
        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isAuthorizingApproval = false }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Proceed with \(artifact.title)"
            )
            guard verified else {
                WatchHaptics.failure()
                self.showToast("Unlock Watch on wrist to approve")
                return
            }
            self.proceededArtifactIds.insert(artifact.id)
            if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                self.snapshot.sessions[idx].status = .running
                self.snapshot.sessions[idx].statusSubtitle = "Running"
            }
            WatchHaptics.success()
            self.persistCachedSnapshot()
            self.sendCommand(
                WatchRemoteCommand(
                    kind: .proceedPlan,
                    cascadeId: cascadeId,
                    artifactPath: artifact.artifactPath,
                    wristVerified: true
                )
            )
            self.showToast("Proceeding")
        }
    }

    /// Approval action (`W05` Accept all): allowed ONLY when `<= 5` files with zero risk items AND Watch unlocked on wrist.
    public func acceptAllChanges(for cascadeId: String) {
        if let changes = session(for: cascadeId)?.changes, !changes.canAcceptAllOnWatch {
            WatchHaptics.failure()
            openOnPhone(cascadeId: cascadeId, target: .changes)
            return
        }
        guard !isAuthorizingApproval else { return }
        isAuthorizingApproval = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isAuthorizingApproval = false }
            let verified = await self.wristAuthorizer.verifyUnlockedOnWrist(
                reason: "Accept all file changes"
            )
            guard verified else {
                WatchHaptics.failure()
                self.showToast("Unlock Watch on wrist to approve")
                return
            }
            self.acceptedChangesCascadeIds.insert(cascadeId)
            if let idx = self.snapshot.sessions.firstIndex(where: { $0.cascadeId == cascadeId }) {
                self.snapshot.sessions[idx].status = .done
                self.snapshot.sessions[idx].statusSubtitle = "Done"
            }
            WatchHaptics.success()
            self.persistCachedSnapshot()
            self.sendCommand(
                WatchRemoteCommand(
                    kind: .acceptAllChanges,
                    cascadeId: cascadeId,
                    wristVerified: true
                )
            )
            self.showToast("Accepted all")
        }
    }

    public func openOnPhone(cascadeId: String, target: WatchPhoneHandoffTarget) {
        WatchHaptics.click()
        advertiseHandoff(cascadeId: cascadeId, target: target)
        sendCommand(
            WatchRemoteCommand(
                kind: .openOnPhone,
                cascadeId: cascadeId,
                handoffTarget: target
            )
        )
        showToast("Opened on iPhone")
    }

    public func requestRefreshFromPhone(userInitiated: Bool = false) {
        sendCommand(WatchRemoteCommand(kind: .requestRefresh))
        if userInitiated {
            showToast(isPhoneReachable ? "Syncing with iPhone…" : "Open Pocket AGY on iPhone")
        }
    }

    public func advertiseHandoff(cascadeId: String, target: WatchPhoneHandoffTarget) {
        let activity = NSUserActivity(activityType: WatchConnectivityCodec.handoffActivityType)
        activity.title = "Continue in Pocket AGY"
        activity.isEligibleForHandoff = true
        activity.userInfo = [
            "cascadeId": cascadeId,
            "target": target.rawValue
        ]
        activity.becomeCurrent()
        currentHandoffActivity = activity
    }

    public func showToast(_ message: String) {
        toastClearTask?.cancel()
        statusToastMessage = message
        let duration: Double = isVerificationMode ? 4.0 : 2.2
        toastClearTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(duration))
            guard !Task.isCancelled else { return }
            self?.statusToastMessage = nil
        }
    }

    // MARK: - Path A Watch -> iPhone Speech-to-Text Dispatch

    private func dispatchCapturedAudioForTranscription(pcm: Data, purpose: WatchVoiceCapturePurpose) {
        guard !isVerificationMode else { return }
        let sessionId = activeVoiceSessionId ?? UUID().uuidString
        activeVoiceSessionId = sessionId
        voiceEngine.phase = .thinking

        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else {
            voiceEngine.phase = .idle
            launchNativeWatchDictationFallback()
            return
        }
        let session = WCSession.default
        guard session.activationState == .activated, session.isReachable else {
            voiceEngine.phase = .idle
            showToast("iPhone unreachable · tap to dictate")
            launchNativeWatchDictationFallback()
            return
        }

        let localeHint = Locale.preferredLanguages.first
        if pcm.count <= WatchVoiceEngine.inlineMessageByteLimit {
            let request = WatchVoiceAudioRequest(
                sessionId: sessionId,
                sampleRate: WatchVoiceEngine.defaultSampleRate,
                pcm16MonoData: pcm,
                localeHint: localeHint,
                purpose: purpose,
                isFinal: true
            )
            guard let payload = WatchConnectivityCodec.encodeVoiceAudioRequestPayload(request) else {
                voiceEngine.phase = .idle
                return
            }
            session.sendMessage(
                payload,
                replyHandler: { [weak self] reply in
                    let decoded = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(reply)
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        if let decoded {
                            self.applyVoiceTranscriptResponse(decoded)
                        } else {
                            self.voiceEngine.phase = .idle
                        }
                    }
                },
                errorHandler: { [weak self] _ in
                    Task { @MainActor [weak self] in
                        guard let self else { return }
                        self.voiceEngine.phase = .idle
                        self.showToast("Transcription retry needed")
                    }
                }
            )
        } else if let wavURL = WatchVoiceEngine.writeTempWAVFile(pcmData: pcm, sampleRate: WatchVoiceEngine.defaultSampleRate) {
            var metadata: [String: Any] = [
                WatchConnectivityCodec.voiceAudioFileKindKey: true,
                "sessionId": sessionId,
                "purpose": purpose.rawValue
            ]
            if let localeHint {
                metadata["localeHint"] = localeHint
            }
            session.transferFile(wavURL, metadata: metadata)
        } else {
            voiceEngine.phase = .idle
        }
        #endif
    }

    fileprivate func applyVoiceTranscriptResponse(_ response: WatchVoiceTranscriptResponse) {
        guard activeVoiceSessionId == nil || response.sessionId == activeVoiceSessionId else { return }
        voiceEngine.phase = .idle
        isVoiceListening = false

        if let errorMsg = response.errorMessage, response.committedText.isEmpty {
            isApprovalVoiceListening = false
            showToast(errorMsg)
            return
        }

        if isApprovalVoiceListening, let approval = voiceCaptureTargetApproval ?? activeApprovalSheet {
            if response.detectedApprovalIntent != .none {
                applySpokenApprovalTranscript(response.committedText, for: approval)
            } else {
                applySpokenApprovalTranscript(response.committedText, for: approval)
            }
            return
        }

        let cleaned = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleaned.isEmpty {
            if voiceCommittedText.isEmpty {
                voiceCommittedText = cleaned
            } else {
                voiceCommittedText += " " + cleaned
            }
            voicePartialWord = response.partialText
            WatchHaptics.click()
        }
    }

    // MARK: - WatchConnectivity Session Management

    private func activateWatchConnectivity() {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let proxy = WatchSessionDelegateProxy(store: self)
        self.sessionDelegateProxy = proxy
        let session = WCSession.default
        session.delegate = proxy
        session.activate()
        if let existing = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext) {
            applyReceivedSnapshot(existing)
        }
        #endif
    }

    private func sendCommand(_ command: WatchRemoteCommand) {
        guard !isVerificationMode else { return }
        #if canImport(WatchConnectivity) && os(watchOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated,
              let data = WatchConnectivityCodec.encodeCommand(command) else { return }
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil) { _ in
                WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
            }
        } else {
            session.transferUserInfo(payload)
        }
        #endif
    }

    fileprivate func applyReceivedSnapshot(_ nextSnapshot: WatchCompanionSnapshot) {
        guard !isVerificationMode else { return }
        let previousById = Dictionary(uniqueKeysWithValues: snapshot.sessions.map { ($0.cascadeId, $0.status) })
        let hadPriorSync = hasSyncedFromPhone

        self.hasSyncedFromPhone = true
        self.snapshot = nextSnapshot
        persistCachedSnapshot()

        // Concise spoken feedback when a running session finishes or requests approval while Watch is foregrounded.
        if hadPriorSync && voiceEngine.phase == .idle && !isVoiceSheetPresented {
            for updated in nextSnapshot.sessions {
                let prior = previousById[updated.cascadeId]
                if prior == .running && (updated.status == .done || updated.status == .waitingApproval),
                   let summary = WatchSpokenSummaryFormatter.sessionUpdateSummary(for: updated) {
                    voiceEngine.speakSummary(summary, isVerificationMode: false)
                    break
                }
            }
        }
    }

    // MARK: - Local Snapshot Cache + Complication Mirror

    private func persistCachedSnapshot() {
        guard !isVerificationMode,
              let data = WatchConnectivityCodec.encodeSnapshot(snapshot) else { return }
        UserDefaults.standard.set(data, forKey: Self.cachedSnapshotDefaultsKey)
        WatchComplicationSnapshotStore.save(snapshot)
        #if canImport(WidgetKit) && os(watchOS)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }

    private static func loadCachedSnapshot() -> WatchCompanionSnapshot? {
        if let data = UserDefaults.standard.data(forKey: Self.cachedSnapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        return WatchComplicationSnapshotStore.load()
    }
}

#if canImport(WatchConnectivity) && os(watchOS)
private final class WatchSessionDelegateProxy: NSObject, WCSessionDelegate, @unchecked Sendable {
    private weak var store: WatchAppStore?

    init(store: WatchAppStore) {
        self.store = store
        super.init()
    }

    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        let reachable = session.isReachable
        let existingSnapshot = WatchConnectivityCodec.decodeSnapshotPayload(session.receivedApplicationContext)
        let weakStore = store
        Task { @MainActor in
            guard let weakStore else { return }
            weakStore.isPhoneReachable = reachable
            if let existingSnapshot {
                weakStore.applyReceivedSnapshot(existingSnapshot)
            }
            if activationState == .activated {
                weakStore.requestRefreshFromPhone()
            }
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        let reachable = session.isReachable
        let weakStore = store
        Task { @MainActor in
            weakStore?.isPhoneReachable = reachable
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        guard let decoded = WatchConnectivityCodec.decodeSnapshotPayload(applicationContext) else { return }
        let weakStore = store
        Task { @MainActor in
            weakStore?.applyReceivedSnapshot(decoded)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        if let transcript = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(message) {
            let weakStore = store
            Task { @MainActor in
                weakStore?.applyVoiceTranscriptResponse(transcript)
            }
            return
        }
        guard let decoded = WatchConnectivityCodec.decodeSnapshotPayload(message) else { return }
        let weakStore = store
        Task { @MainActor in
            weakStore?.applyReceivedSnapshot(decoded)
        }
    }
}
#endif
