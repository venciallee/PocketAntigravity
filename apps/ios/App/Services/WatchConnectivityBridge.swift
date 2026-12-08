import Foundation
import AntigravityData
#if canImport(WatchConnectivity) && os(iOS)
import WatchConnectivity
#endif

/// Synchronizes live `AntigravitySessionStore` state from iPhone (`PocketIon`) to Apple Watch (`PocketIonWatch`)
/// over `WatchConnectivity`, and executes Watch remote actions (device switching, approval allow/deny,
/// voice reply, accept-all changes, and iPhone Handoff) directly on the live session store.
@MainActor
public final class WatchConnectivityBridge: NSObject {
    public static let shared = WatchConnectivityBridge()

    private weak var attachedStore: AntigravitySessionStore?
    private var lastPushedSnapshot: WatchCompanionSnapshot?
    private var debounceTask: Task<Void, Never>?
    private var isAttached: Bool = false
    private var isActivated: Bool = false

    private override init() {
        super.init()
    }

    public func attach(store: AntigravitySessionStore) {
        self.attachedStore = store
        self.isAttached = true
        activateIfNeeded()
        sync(with: store, immediate: true)
    }

    public func activateIfNeeded() {
        guard !isActivated else { return }
        #if canImport(WatchConnectivity) && os(iOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        session.delegate = self
        session.activate()
        isActivated = true
        #endif
    }

    public func sync(with store: AntigravitySessionStore, immediate: Bool = false) {
        self.attachedStore = store
        guard !store.isVerificationMode, isAttached else { return }
        activateIfNeeded()

        debounceTask?.cancel()
        if immediate {
            pushSnapshotNow(from: store)
            return
        }
        debounceTask = Task { @MainActor [weak self, weak store] in
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, let self, let store else { return }
            self.pushSnapshotNow(from: store)
        }
    }

    private func pushSnapshotNow(from store: AntigravitySessionStore) {
        #if canImport(WatchConnectivity) && os(iOS)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated,
              session.isPaired,
              session.isWatchAppInstalled else {
            return
        }

        let snapshot = WatchCompanionProjector.project(from: store)
        if let previous = lastPushedSnapshot, previous.contentEquals(snapshot) {
            return
        }
        guard let data = WatchConnectivityCodec.encodeSnapshot(snapshot) else { return }
        lastPushedSnapshot = snapshot

        let payload: [String: Any] = [WatchConnectivityCodec.snapshotKey: data]
        try? session.updateApplicationContext(payload)
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil, errorHandler: nil)
        }
        #else
        let snapshot = WatchCompanionProjector.project(from: store)
        if let previous = lastPushedSnapshot, previous.contentEquals(snapshot) {
            return
        }
        guard WatchConnectivityCodec.encodeSnapshot(snapshot) != nil else { return }
        lastPushedSnapshot = snapshot
        #endif
    }

    /// Applies an incoming `WatchRemoteCommand` from Apple Watch onto the attached `AntigravitySessionStore`.
    public func handleIncomingCommand(_ command: WatchRemoteCommand) {
        guard let store = attachedStore else { return }

        // Defense-in-depth: approval-class commands MUST be verified on an unlocked Watch worn on wrist.
        if command.kind.requiresWristUnlockApproval && !command.wristVerified {
            return
        }

        switch command.kind {
        case .selectDevice:
            applyDeviceSelection(command.deviceId, in: store)

        case .approveCommand:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
                if store.activeCascadeId != cascadeId {
                    store.selectCascade(cascadeId)
                }
            }
            let targetStepIdx = command.stepIndex ?? store.pendingWaitingStep?.stepIndex
            let pendingCmdText = store.pendingWaitingStep?.runCommand?.proposedCommandLine
                ?? store.pendingWaitingStep?.runCommand?.commandLine
                ?? ""
            let riskLevel = WatchApprovalRiskClassifier.classify(commandLine: pendingCmdText).level

            // Defense-in-depth: spoken auto-approval is strictly restricted to low-risk commands.
            if command.confirmedByVoice && !riskLevel.allowsVoiceConfirmation {
                return
            }

            if let resolvedIdx = targetStepIdx {
                switch command.approvalScope ?? .once {
                case .always where riskLevel.allowsAlwaysAllow:
                    store.resolveWaitingStep(stepIndex: resolvedIdx, decision: .alwaysAllow)
                case .session where riskLevel != .high:
                    store.resolveWaitingStep(stepIndex: resolvedIdx, decision: .allowInConversation)
                case .once, .session, .always:
                    store.approveWaitingCommandWithFaceID(stepIndex: resolvedIdx)
                }
            } else {
                store.approveWaitingCommandWithFaceID(stepIndex: command.stepIndex)
            }

        case .denyCommand:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cascadeId)
                if store.activeCascadeId != cascadeId {
                    store.selectCascade(cascadeId)
                }
            }
            store.denyWaitingCommand(stepIndex: command.stepIndex)

        case .sendVoiceReply:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else { return }
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            store.composerDraftText = trimmed
            store.sendCurrentDraft()

        case .createVoiceTask:
            let trimmed = command.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !trimmed.isEmpty else { return }
            if let deviceId = command.deviceId, !deviceId.isEmpty {
                applyDeviceSelection(deviceId, in: store)
            }
            let title = WatchRemoteCommand.derivedTaskTitle(from: trimmed)
            store.createNewCascade(title: title, initialPrompt: trimmed)

        case .proceedPlan:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            let path = (command.artifactPath?.isEmpty == false)
                ? command.artifactPath!
                : "/brain/implementation_plan.md"
            store.approveArtifactPlan(artifactPath: path)

        case .acceptAllChanges:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
                store.selectCascade(cascadeId)
            }
            // Enforce the same <= 5 files & zero risk items gate on iPhone before accepting all diffs.
            let triage = WatchDiffTriageEngine.buildChangesSnapshot(from: store.activeTurnDiffs)
            guard triage.canAcceptAllOnWatch else {
                store.activeRoute = .turnDiffReview
                break
            }
            store.acceptAllTurnDiffs()

        case .openOnPhone:
            if let cascadeId = command.cascadeId, !cascadeId.isEmpty {
                store.selectCascade(cascadeId)
                switch command.handoffTarget ?? .chat {
                case .chat:
                    store.activeRoute = .cascadeChat(cascadeId)
                case .artifact:
                    store.activeRoute = .planReview
                case .changes:
                    store.activeRoute = .turnDiffReview
                }
            }

        case .requestRefresh:
            Task { @MainActor [weak self, weak store] in
                guard let self, let store else { return }
                await store.refreshWorkspacesAndSummaries(forceFullSync: true)
                self.lastPushedSnapshot = nil
                self.pushSnapshotNow(from: store)
            }
            return
        }

        // Push updated state back to Apple Watch immediately after applying mutation.
        lastPushedSnapshot = nil
        pushSnapshotNow(from: store)
    }

    private func applyDeviceSelection(_ deviceId: String?, in store: AntigravitySessionStore) {
        guard let deviceId, !deviceId.isEmpty else { return }
        if deviceId.lowercased() == "cloud" {
            store.selectHostScope(.antigravityCloud)
        } else if deviceId.lowercased() == "all" {
            store.selectHostScope(.allHosts)
        } else if let host = store.pairedLocalHosts.first(where: { $0.instanceId == deviceId || $0.hostname == deviceId }) {
            store.selectHostScope(.localHost(id: host.instanceId, name: host.hostname))
        } else {
            store.selectHostScope(.localHost(id: deviceId, name: deviceId))
        }
    }

    /// Handles Handoff (`NSUserActivity`) opened on iPhone from Apple Watch ("Open on iPhone").
    public func handleHandoffUserInfo(_ userInfo: [AnyHashable: Any], in store: AntigravitySessionStore) {
        guard let cascadeId = userInfo["cascadeId"] as? String, !cascadeId.isEmpty else { return }
        let targetRaw = (userInfo["target"] as? String) ?? WatchPhoneHandoffTarget.chat.rawValue
        let target = WatchPhoneHandoffTarget(rawValue: targetRaw) ?? .chat
        store.selectCascade(cascadeId)
        switch target {
        case .chat:
            store.activeRoute = .cascadeChat(cascadeId)
        case .artifact:
            store.activeRoute = .planReview
        case .changes:
            store.activeRoute = .turnDiffReview
        }
    }
}

#if canImport(WatchConnectivity) && os(iOS)
private final class WatchReplyHandlerBox: @unchecked Sendable {
    private let handler: ([String: Any]) -> Void

    init(_ handler: @escaping ([String: Any]) -> Void) {
        self.handler = handler
    }

    func send(_ payload: [String: Any]) {
        handler(payload)
    }
}

extension WatchConnectivityBridge: WCSessionDelegate {
    public nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        guard activationState == .activated else { return }
        Task { @MainActor in
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
    }

    public nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}

    public nonisolated func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }

    public nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        guard session.isReachable else { return }
        Task { @MainActor in
            if let store = WatchConnectivityBridge.shared.attachedStore {
                WatchConnectivityBridge.shared.lastPushedSnapshot = nil
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
    }

    public nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        if let audioRequest = WatchConnectivityCodec.decodeVoiceAudioRequestPayload(message) {
            Task {
                let response = await WatchVoiceTranscriptionService.shared.transcribe(audioRequest)
                guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
                let activeSession = WCSession.default
                if activeSession.activationState == .activated && activeSession.isReachable {
                    activeSession.sendMessage(payload, replyHandler: nil, errorHandler: nil)
                }
            }
            return
        }
        guard let command = WatchConnectivityCodec.decodeCommandPayload(message) else { return }
        Task { @MainActor in
            WatchConnectivityBridge.shared.handleIncomingCommand(command)
        }
    }

    public nonisolated func session(
        _ session: WCSession,
        didReceiveMessage message: [String: Any],
        replyHandler: @escaping ([String: Any]) -> Void
    ) {
        if let audioRequest = WatchConnectivityCodec.decodeVoiceAudioRequestPayload(message) {
            let replyBox = WatchReplyHandlerBox(replyHandler)
            Task {
                let response = await WatchVoiceTranscriptionService.shared.transcribe(audioRequest)
                if let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) {
                    replyBox.send(payload)
                } else {
                    replyBox.send(["ack": false])
                }
            }
            return
        }
        let command = WatchConnectivityCodec.decodeCommandPayload(message)
        if let command {
            Task { @MainActor in
                WatchConnectivityBridge.shared.handleIncomingCommand(command)
            }
            replyHandler(["ack": true])
        } else {
            replyHandler(["ack": false])
        }
    }

    public nonisolated func session(_ session: WCSession, didReceive file: WCSessionFile) {
        let metadata = file.metadata ?? [:]
        guard (metadata[WatchConnectivityCodec.voiceAudioFileKindKey] as? Bool) == true else { return }
        let sessionId = (metadata["sessionId"] as? String) ?? UUID().uuidString
        let localeHint = metadata["localeHint"] as? String
        let purposeRaw = (metadata["purpose"] as? String) ?? WatchVoiceCapturePurpose.dictatePrompt.rawValue
        let purpose = WatchVoiceCapturePurpose(rawValue: purposeRaw) ?? .dictatePrompt

        // Copy synchronously before returning (WatchConnectivity removes file.fileURL right after delegate returns).
        let ext = file.fileURL.pathExtension.isEmpty ? "caf" : file.fileURL.pathExtension
        let stagedURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-watch-rx-\(UUID().uuidString).\(ext)")
        do {
            try FileManager.default.copyItem(at: file.fileURL, to: stagedURL)
        } catch {
            return
        }

        Task {
            defer { try? FileManager.default.removeItem(at: stagedURL) }
            let response = await WatchVoiceTranscriptionService.shared.transcribeAudioFile(
                at: stagedURL,
                sessionId: sessionId,
                localeHint: localeHint,
                purpose: purpose
            )
            guard let payload = WatchConnectivityCodec.encodeVoiceTranscriptResponsePayload(response) else { return }
            let activeSession = WCSession.default
            if activeSession.activationState == .activated && activeSession.isReachable {
                activeSession.sendMessage(payload, replyHandler: nil, errorHandler: nil)
            }
        }
    }

    public nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) {
        guard let command = WatchConnectivityCodec.decodeCommandPayload(userInfo) else { return }
        Task { @MainActor in
            WatchConnectivityBridge.shared.handleIncomingCommand(command)
        }
    }
}
#endif
