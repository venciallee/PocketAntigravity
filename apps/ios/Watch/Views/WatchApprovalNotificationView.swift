import SwiftUI
import Observation
import AntigravityData
#if os(watchOS)
import UserNotifications
import WatchKit
#if canImport(WatchConnectivity)
import WatchConnectivity
#endif
#endif

/// Screen `W08_APPROVAL_NOTIFICATION`: Watch · 通知（待批准）
/// Used both as the in-app pending command approval sheet and as the watchOS custom Long-Look Notification view.
public struct WatchApprovalNotificationView: View {
    public let approval: WatchPendingApproval
    public var onAllow: @MainActor () -> Void
    public var onDeny: @MainActor () -> Void
    public var onReplyByVoice: @MainActor () -> Void

    public init(
        approval: WatchPendingApproval,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
        onReplyByVoice: @MainActor @escaping () -> Void
    ) {
        self.approval = approval
        self.onAllow = onAllow
        self.onDeny = onDeny
        self.onReplyByVoice = onReplyByVoice
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    WatchBrandGlyphView()
                    Text("Agents · \(approval.relativeTimeLabel)")
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(WatchTheme.inkSecondary)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
                .padding(.top, WatchTheme.topSafeInsetCompact)

                Text(approval.promptTitle)
                    .font(.system(size: 15.5, weight: .bold))
                    .foregroundStyle(WatchTheme.amber)
                    .padding(.top, 5.5)
                    .accessibilityIdentifier("watch.approval.title")

                Text(approval.contextSubtitle)
                    .font(.system(size: 11.5, weight: .regular))
                    .foregroundStyle(WatchTheme.inkSecondary)
                    .lineLimit(1)
                    .padding(.top, 1.5)

                Text(approval.commandLine)
                    .font(.system(size: 11.2, weight: .regular, design: .monospaced))
                    .foregroundStyle(WatchTheme.inkBody)
                    .lineSpacing(1.4)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 6)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(WatchTheme.card)
                    )
                    .padding(.top, 5.5)
                    .accessibilityIdentifier("watch.approval.command")

                VStack(spacing: 5.5) {
                    Button {
                        onAllow()
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "hand.tap")
                                .font(.system(size: 13, weight: .semibold))
                            Text("Allow")
                                .font(.system(size: 14, weight: .bold))
                        }
                        .foregroundStyle(WatchTheme.inkOnAmber)
                        .frame(maxWidth: .infinity)
                        .frame(height: 34)
                        .background(Capsule().fill(WatchTheme.amber))
                    }
                    .buttonStyle(.plain)
                    .watchPrimaryDoubleTap()
                    .accessibilityIdentifier("watch.approval.allow")

                    Button {
                        onDeny()
                    } label: {
                        Text("Deny")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(WatchTheme.inkPrimary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 34)
                            .background(Capsule().fill(WatchTheme.elevatedButton))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("watch.approval.deny")

                    Button {
                        onReplyByVoice()
                    } label: {
                        Text("Reply by voice")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(WatchTheme.inkPrimary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 34)
                            .background(Capsule().fill(WatchTheme.elevatedButton))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("watch.approval.replyByVoice")
                }
                .padding(.top, 7)
                .padding(.bottom, 12)
            }
            .padding(.horizontal, 10)
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .background(WatchTheme.canvas.ignoresSafeArea())
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }
}

#if os(watchOS)
/// Observable UI state backing the interactive Long-Look notification scene (`W08`).
@MainActor
@Observable
public final class WatchApprovalNotificationState {
    public var approval: WatchPendingApproval
    public var isReplyingByVoice: Bool = false
    public var replyText: String = ""
    public var statusMessage: String? = nil
    public var isAuthorizing: Bool = false

    public init(approval: WatchPendingApproval = WatchVerificationFixtures.makePendingApproval()) {
        self.approval = approval
    }
}

/// Interactive SwiftUI root hosted by `WatchApprovalNotificationController`, supporting `Allow`, `Deny`,
/// and inline watchOS dictation/Scribble `Reply by voice` without leaving the notification scene.
public struct WatchApprovalNotificationSceneView: View {
    @Bindable public var state: WatchApprovalNotificationState
    public var onAllow: @MainActor () -> Void
    public var onDeny: @MainActor () -> Void
    public var onSendVoiceReply: @MainActor (String) -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping () -> Void,
        onDeny: @MainActor @escaping () -> Void,
        onSendVoiceReply: @MainActor @escaping (String) -> Void
    ) {
        self.state = state
        self.onAllow = onAllow
        self.onDeny = onDeny
        self.onSendVoiceReply = onSendVoiceReply
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if state.isReplyingByVoice {
                notificationVoiceReplyView
            } else {
                WatchApprovalNotificationView(
                    approval: state.approval,
                    onAllow: onAllow,
                    onDeny: onDeny,
                    onReplyByVoice: {
                        WatchHaptics.click()
                        state.statusMessage = nil
                        state.isReplyingByVoice = true
                    }
                )
            }

            if let status = state.statusMessage {
                Text(status)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(WatchTheme.inkPrimary)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .minimumScaleFactor(0.85)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .fill(WatchTheme.elevatedButton.opacity(0.95))
                    )
                    .padding(.horizontal, 10)
                    .padding(.bottom, 10)
            }
        }
        .background(WatchTheme.canvas.ignoresSafeArea())
    }

    private var notificationVoiceReplyView: some View {
        let trimmedReply = state.replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                WatchCircleChromeButton(
                    systemName: "chevron.left",
                    accessibilityId: "watch.approval.voiceBack",
                    action: {
                        state.isReplyingByVoice = false
                    }
                )
                Text("Reply")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(WatchTheme.inkPrimary)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.top, WatchTheme.topSafeInsetCompact)

            Text("To: \(state.approval.cascadeTitle)")
                .font(.system(size: 11.5, weight: .regular))
                .foregroundStyle(WatchTheme.inkSubtlePill)
                .lineLimit(1)
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(Capsule().fill(WatchTheme.card))

            TextField("Tap to dictate…", text: $state.replyText)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(WatchTheme.inkPrimary)
                .accessibilityIdentifier("watch.approval.voiceField")

            Spacer(minLength: 4)

            Button {
                onSendVoiceReply(trimmedReply)
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "arrow.up")
                        .font(.system(size: 13.5, weight: .bold))
                    Text("Send")
                        .font(.system(size: 14.5, weight: .bold))
                }
                .foregroundStyle(WatchTheme.inkOnPeriwinkle)
                .frame(maxWidth: .infinity)
                .frame(height: WatchTheme.bottomControlHeight)
                .background(
                    Capsule().fill(
                        trimmedReply.isEmpty
                            ? WatchTheme.accentPeriwinkle.opacity(0.45)
                            : WatchTheme.accentPeriwinkle
                    )
                )
            }
            .buttonStyle(.plain)
            .disabled(trimmedReply.isEmpty)
            .watchPrimaryDoubleTap(enabled: !trimmedReply.isEmpty)
            .padding(.bottom, WatchTheme.bottomBezelInset)
            .accessibilityIdentifier("watch.approval.voiceSend")
        }
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchTheme.canvas.ignoresSafeArea())
        .ignoresSafeArea(.container, edges: [.top, .bottom])
    }
}

#if canImport(WatchConnectivity)
private final class WatchNotificationSessionFallbackDelegate: NSObject, WCSessionDelegate, @unchecked Sendable {
    static let shared = WatchNotificationSessionFallbackDelegate()
    private let lock = NSLock()
    private var pendingPayloads: [Data] = []

    func enqueue(_ data: Data) {
        lock.lock()
        pendingPayloads.append(data)
        lock.unlock()
    }

    private func drainPayloads() -> [Data] {
        lock.lock()
        let items = pendingPayloads
        pendingPayloads.removeAll()
        lock.unlock()
        return items
    }

    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: (any Error)?
    ) {
        guard activationState == .activated else { return }
        for data in drainPayloads() {
            let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
            if session.isReachable {
                session.sendMessage(payload, replyHandler: nil) { _ in
                    WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
                }
            } else {
                session.transferUserInfo(payload)
            }
        }
    }
}
#endif

/// watchOS custom Long-Look Notification controller for `AGPOCKET_APPROVAL_REQUEST`.
public final class WatchApprovalNotificationController: WKUserNotificationHostingController<WatchApprovalNotificationSceneView> {
    public override class var isInteractive: Bool { true }

    private let state = WatchApprovalNotificationState()

    public override var body: WatchApprovalNotificationSceneView {
        WatchApprovalNotificationSceneView(
            state: state,
            onAllow: { [state] in
                guard !state.isAuthorizing else { return }
                state.isAuthorizing = true
                let approval = state.approval
                Task { @MainActor in
                    defer { state.isAuthorizing = false }
                    let verified = await WatchWristUnlockGuard().verifyUnlockedOnWrist(
                        reason: "Approve \(approval.cascadeTitle) command"
                    )
                    guard verified else {
                        WatchHaptics.failure()
                        state.statusMessage = "Unlock Watch on wrist to approve"
                        return
                    }
                    WatchHaptics.success()
                    state.statusMessage = "Allowed"
                    Self.dispatchNotificationCommand(
                        WatchRemoteCommand(
                            kind: .approveCommand,
                            cascadeId: approval.cascadeId,
                            stepIndex: approval.stepIndex,
                            wristVerified: true
                        )
                    )
                }
            },
            onDeny: { [state] in
                let approval = state.approval
                WatchHaptics.click()
                state.statusMessage = "Denied"
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .denyCommand,
                        cascadeId: approval.cascadeId,
                        stepIndex: approval.stepIndex
                    )
                )
            },
            onSendVoiceReply: { [state] text in
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { return }
                let approval = state.approval
                WatchHaptics.success()
                state.replyText = ""
                state.isReplyingByVoice = false
                state.statusMessage = "Sent"
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .sendVoiceReply,
                        cascadeId: approval.cascadeId,
                        text: trimmed
                    )
                )
            }
        )
    }

    public override func didReceive(_ notification: UNNotification) {
        let userInfo = notification.request.content.userInfo
        if let parsed = WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: userInfo) {
            state.approval = parsed
            state.isReplyingByVoice = false
            state.replyText = ""
            state.statusMessage = nil
        }
    }

    private static func dispatchNotificationCommand(_ command: WatchRemoteCommand) {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported(),
              let data = WatchConnectivityCodec.encodeCommand(command) else { return }
        let session = WCSession.default
        if session.activationState == .activated {
            sendEncodedPayload(data, via: session)
            return
        }
        if session.delegate == nil {
            WatchNotificationSessionFallbackDelegate.shared.enqueue(data)
            session.delegate = WatchNotificationSessionFallbackDelegate.shared
            session.activate()
            return
        }
        session.activate()
        Task { @MainActor in
            for _ in 0..<14 {
                if WCSession.default.activationState == .activated {
                    sendEncodedPayload(data, via: WCSession.default)
                    return
                }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
        #endif
    }

    #if canImport(WatchConnectivity)
    private static func sendEncodedPayload(_ data: Data, via session: WCSession) {
        let payload: [String: Any] = [WatchConnectivityCodec.commandKey: data]
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil) { _ in
                WCSession.default.transferUserInfo([WatchConnectivityCodec.commandKey: data])
            }
        } else {
            session.transferUserInfo(payload)
        }
    }
    #endif
}
#endif
