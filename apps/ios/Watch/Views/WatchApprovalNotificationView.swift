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
/// Supports `Show details` progressive disclosure, risk-tiered `Allow once` / `Always allow` / `Deny`,
/// guarded low-risk spoken `Yes / No` confirmation with cancelable countdown, and `Reply by voice`.
public struct WatchApprovalNotificationView: View {
    public let approval: WatchPendingApproval
    public var isVoiceConfirmListening: Bool
    public var voiceConfirmCountdownSeconds: Double
    public var onAllow: @MainActor () -> Void
    public var onAlwaysAllow: (@MainActor () -> Void)?
    public var onDeny: @MainActor () -> Void
    public var onReplyByVoice: @MainActor () -> Void
    public var onStartVoiceConfirm: (@MainActor () -> Void)?
    public var onCancelVoiceCountdown: (@MainActor () -> Void)?

    @State private var isShowingDetails: Bool = false

    public init(
        approval: WatchPendingApproval,
        isVoiceConfirmListening: Bool = false,
        voiceConfirmCountdownSeconds: Double = 0,
        onAllow: @MainActor @escaping () -> Void,
        onAlwaysAllow: (@MainActor () -> Void)? = nil,
        onDeny: @MainActor @escaping () -> Void,
        onReplyByVoice: @MainActor @escaping () -> Void,
        onStartVoiceConfirm: (@MainActor () -> Void)? = nil,
        onCancelVoiceCountdown: (@MainActor () -> Void)? = nil
    ) {
        self.approval = approval
        self.isVoiceConfirmListening = isVoiceConfirmListening
        self.voiceConfirmCountdownSeconds = voiceConfirmCountdownSeconds
        self.onAllow = onAllow
        self.onAlwaysAllow = onAlwaysAllow
        self.onDeny = onDeny
        self.onReplyByVoice = onReplyByVoice
        self.onStartVoiceConfirm = onStartVoiceConfirm
        self.onCancelVoiceCountdown = onCancelVoiceCountdown
    }

    private var showsAlwaysAllow: Bool {
        approval.allowsAlwaysAllow && onAlwaysAllow != nil
    }

    private var showsVoiceConfirm: Bool {
        approval.allowsVoiceConfirmation && onStartVoiceConfirm != nil
    }

    public var body: some View {
        Group {
            if isShowingDetails {
                WatchApprovalDetailsSheetView(approval: approval) {
                    isShowingDetails = false
                }
            } else {
                approvalMainScrollBody
            }
        }
        .background(WatchTheme.canvas.ignoresSafeArea())
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }

    private var approvalMainScrollBody: some View {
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

                VStack(alignment: .leading, spacing: 4) {
                    Text(approval.commandLine)
                        .font(.system(size: 11.2, weight: .regular, design: .monospaced))
                        .foregroundStyle(WatchTheme.inkBody)
                        .lineSpacing(1.4)
                        .lineLimit(3)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityIdentifier("watch.approval.command")

                    Button {
                        WatchHaptics.click()
                        isShowingDetails = true
                    } label: {
                        HStack(spacing: 3) {
                            Text("Show details")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(WatchTheme.accentPeriwinkle)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 8.5, weight: .bold))
                                .foregroundStyle(WatchTheme.accentPeriwinkle)
                            Spacer(minLength: 0)
                            if approval.riskLevel == .high {
                                Text("High risk")
                                    .font(.system(size: 9.5, weight: .bold))
                                    .foregroundStyle(WatchTheme.coralRed)
                            } else if approval.riskLevel == .low {
                                Text("Low risk")
                                    .font(.system(size: 9.5, weight: .bold))
                                    .foregroundStyle(WatchTheme.emerald)
                            }
                        }
                        .frame(minHeight: 22)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("watch.approval.showDetails")
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 6)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(WatchTheme.card)
                )
                .padding(.top, 5.5)

                if voiceConfirmCountdownSeconds > 0 {
                    Button {
                        WatchHaptics.click()
                        onCancelVoiceCountdown?()
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 12, weight: .bold))
                            Text(String(format: "Allowing %.1fs · Cancel", voiceConfirmCountdownSeconds))
                                .font(.system(size: 12, weight: .bold))
                                .lineLimit(1)
                        }
                        .foregroundStyle(WatchTheme.inkPrimary)
                        .frame(maxWidth: .infinity)
                        .frame(height: 32)
                        .background(Capsule().fill(WatchTheme.iconTileRed))
                        .overlay(Capsule().stroke(WatchTheme.coralRed.opacity(0.7), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 6)
                    .accessibilityIdentifier("watch.approval.voiceCancelCountdown")
                }

                VStack(spacing: 5.5) {
                    Button {
                        onAllow()
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "hand.tap")
                                .font(.system(size: 13, weight: .semibold))
                            Text(showsAlwaysAllow ? "Allow once" : "Allow")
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

                    if showsAlwaysAllow, let onAlwaysAllow {
                        Button {
                            onAlwaysAllow()
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: "checkmark.shield")
                                    .font(.system(size: 12, weight: .semibold))
                                Text("Always allow")
                                    .font(.system(size: 13.5, weight: .semibold))
                            }
                            .foregroundStyle(WatchTheme.amber)
                            .frame(maxWidth: .infinity)
                            .frame(height: 33)
                            .background(Capsule().fill(WatchTheme.cardWorthALook))
                            .overlay(Capsule().stroke(WatchTheme.amber.opacity(0.45), lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("watch.approval.alwaysAllow")
                    }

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

                    if showsVoiceConfirm, let onStartVoiceConfirm {
                        Button {
                            WatchHaptics.click()
                            onStartVoiceConfirm()
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: isVoiceConfirmListening ? "waveform" : "mic.fill")
                                    .font(.system(size: 12, weight: .semibold))
                                Text(isVoiceConfirmListening ? "Listening · Yes / No" : "Say Yes / No")
                                    .font(.system(size: 13, weight: .semibold))
                                    .lineLimit(1)
                            }
                            .foregroundStyle(isVoiceConfirmListening ? WatchTheme.inkOnPeriwinkle : WatchTheme.accentPeriwinkle)
                            .frame(maxWidth: .infinity)
                            .frame(height: 33)
                            .background(
                                Capsule().fill(
                                    isVoiceConfirmListening ? WatchTheme.accentPeriwinkle : WatchTheme.iconTileBlue
                                )
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("watch.approval.voiceConfirm")
                    }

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
    }
}

/// Progressive-disclosure view presented inline from `Show details` on `W08` (works both in-app and inside
/// watchOS interactive Long-Look Notifications) showing full command, working directory, risk tier, and scope rules.
public struct WatchApprovalDetailsSheetView: View {
    public let approval: WatchPendingApproval
    public var onDismiss: () -> Void

    public init(approval: WatchPendingApproval, onDismiss: @escaping () -> Void) {
        self.approval = approval
        self.onDismiss = onDismiss
    }

    private var riskColor: Color {
        switch approval.riskLevel {
        case .low: return WatchTheme.emerald
        case .standard: return WatchTheme.accentPeriwinkle
        case .high: return WatchTheme.coralRed
        }
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 7) {
                HStack(spacing: 6) {
                    WatchCircleChromeButton(
                        systemName: "chevron.left",
                        diameter: WatchTheme.topChromeDiameter,
                        iconSize: 13,
                        accessibilityId: "watch.approval.detailsDone",
                        action: onDismiss
                    )
                    Text(approval.riskLevel.badgeTitle)
                        .font(.system(size: 11.5, weight: .bold))
                        .foregroundStyle(riskColor)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3.5)
                        .background(Capsule().fill(WatchTheme.card))
                        .accessibilityIdentifier("watch.approval.detailsRiskBadge")
                    Spacer(minLength: 0)
                }
                .padding(.top, WatchTheme.topSafeInsetCompact)

                Text(approval.riskReason)
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(WatchTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)

                VStack(alignment: .leading, spacing: 3) {
                    Text("COMMAND")
                        .font(.system(size: 9.5, weight: .bold))
                        .foregroundStyle(WatchTheme.inkMuted)
                    Text(approval.commandLine)
                        .font(.system(size: 11.5, weight: .regular, design: .monospaced))
                        .foregroundStyle(WatchTheme.inkPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: 11, style: .continuous)
                        .fill(WatchTheme.card)
                )

                if let cwd = approval.workingDirectory, !cwd.isEmpty {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("DIRECTORY")
                            .font(.system(size: 9.5, weight: .bold))
                            .foregroundStyle(WatchTheme.inkMuted)
                        Text(cwd)
                            .font(.system(size: 11, weight: .regular, design: .monospaced))
                            .foregroundStyle(WatchTheme.inkBody)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("watch.approval.detailsCwd")
                    }
                    .padding(8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .fill(WatchTheme.card)
                    )
                }

                if let detail = approval.detailSummary, !detail.isEmpty {
                    Text(detail)
                        .font(.system(size: 11.5, weight: .regular))
                        .foregroundStyle(WatchTheme.inkBody)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, 2)
                }

                Text(
                    approval.allowsAlwaysAllow
                        ? "Always allow applies to this safe command across your paired workspace."
                        : "Requires wrist-unlocked tap or Double Tap. Voice auto-approval is disabled for this risk level."
                )
                .font(.system(size: 10.5, weight: .regular))
                .foregroundStyle(WatchTheme.inkMuted)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 2)
                .padding(.bottom, 14)
            }
            .padding(.horizontal, 8)
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .background(WatchTheme.canvas.ignoresSafeArea())
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
        .accessibilityIdentifier("watch.approval.detailsSheet")
    }
}

#if os(watchOS)
/// Outcome shown inside the Watch Long-Look notification scene right after the user acts,
/// preventing duplicate submissions and mirroring Dynamic Island's instant confirmation feedback.
public enum WatchApprovalResolutionOutcome: String, Sendable, Equatable {
    case allowed
    case alwaysAllowed
    case denied
    case replied
}

/// Observable UI state backing the interactive Long-Look notification scene (`W08`).
@MainActor
@Observable
public final class WatchApprovalNotificationState {
    public var approval: WatchPendingApproval
    public var isReplyingByVoice: Bool = false
    public var replyText: String = ""
    public var statusMessage: String? = nil
    public var isAuthorizing: Bool = false
    public var resolvedOutcome: WatchApprovalResolutionOutcome? = nil

    public init(approval: WatchPendingApproval = WatchVerificationFixtures.makePendingApproval()) {
        self.approval = approval
    }
}

/// Interactive SwiftUI root hosted by `WatchApprovalNotificationController`, supporting `Allow` / `Allow once`,
/// low-risk `Always allow`, `Show details`, `Deny`, and inline watchOS dictation/Scribble `Reply by voice`
/// without leaving the notification scene.
public struct WatchApprovalNotificationSceneView: View {
    @Bindable public var state: WatchApprovalNotificationState
    public var onAllow: @MainActor () -> Void
    public var onAlwaysAllow: (@MainActor () -> Void)?
    public var onDeny: @MainActor () -> Void
    public var onSendVoiceReply: @MainActor (String) -> Void

    public init(
        state: WatchApprovalNotificationState,
        onAllow: @MainActor @escaping () -> Void,
        onAlwaysAllow: (@MainActor () -> Void)? = nil,
        onDeny: @MainActor @escaping () -> Void,
        onSendVoiceReply: @MainActor @escaping (String) -> Void
    ) {
        self.state = state
        self.onAllow = onAllow
        self.onAlwaysAllow = onAlwaysAllow
        self.onDeny = onDeny
        self.onSendVoiceReply = onSendVoiceReply
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let outcome = state.resolvedOutcome {
                resolvedFeedbackView(outcome)
            } else if state.isReplyingByVoice {
                notificationVoiceReplyView
            } else {
                WatchApprovalNotificationView(
                    approval: state.approval,
                    onAllow: onAllow,
                    onAlwaysAllow: state.approval.allowsAlwaysAllow ? onAlwaysAllow : nil,
                    onDeny: onDeny,
                    onReplyByVoice: {
                        WatchHaptics.click()
                        state.statusMessage = nil
                        state.isReplyingByVoice = true
                    }
                )
            }

            if state.resolvedOutcome == nil, let status = state.statusMessage {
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

    private func resolvedFeedbackView(_ outcome: WatchApprovalResolutionOutcome) -> some View {
        let isZh = Locale.preferredLanguages.first?.lowercased().hasPrefix("zh") == true
        let accent: Color
        let symbol: String
        let headline: String
        switch outcome {
        case .allowed:
            accent = WatchTheme.emerald
            symbol = "checkmark.circle.fill"
            headline = isZh ? "已确认 · 继续执行" : "Allowed · Continuing"
        case .alwaysAllowed:
            accent = WatchTheme.emerald
            symbol = "checkmark.shield.fill"
            headline = isZh ? "已始终允许" : "Always allowed"
        case .denied:
            accent = WatchTheme.coralRed
            symbol = "xmark.circle.fill"
            headline = isZh ? "已拒绝此命令" : "Command denied"
        case .replied:
            accent = WatchTheme.accentPeriwinkle
            symbol = "paperplane.circle.fill"
            headline = isZh ? "语音回复已发送" : "Reply sent"
        }

        return VStack(spacing: 8) {
            Spacer(minLength: 4)
            Image(systemName: symbol)
                .font(.system(size: 30, weight: .semibold))
                .foregroundStyle(accent)
            Text(headline)
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(accent)
                .multilineTextAlignment(.center)
                .lineLimit(2)
            Text(state.approval.cascadeTitle)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(WatchTheme.inkPrimary)
                .lineLimit(1)
            Text(state.approval.commandLine)
                .font(.system(size: 10.5, design: .monospaced))
                .foregroundStyle(WatchTheme.inkSecondary)
                .lineLimit(2)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
                .frame(maxWidth: .infinity)
                .background(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(WatchTheme.card)
                )
            Spacer(minLength: 4)
        }
        .padding(.horizontal, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchTheme.canvas.ignoresSafeArea())
        .accessibilityIdentifier("watch.approval.resolvedBanner")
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

/// watchOS custom Long-Look Notification controller for `POCKETION_APPROVAL_REQUEST`.
public final class WatchApprovalNotificationController: WKUserNotificationHostingController<WatchApprovalNotificationSceneView> {
    public override class var isInteractive: Bool { true }

    private let state = WatchApprovalNotificationState()

    public override var body: WatchApprovalNotificationSceneView {
        WatchApprovalNotificationSceneView(
            state: state,
            onAllow: { [state] in
                Self.performWristVerifiedApproval(state: state, scope: .once)
            },
            onAlwaysAllow: { [state] in
                guard state.approval.allowsAlwaysAllow else { return }
                Self.performWristVerifiedApproval(state: state, scope: .always)
            },
            onDeny: { [state] in
                guard state.resolvedOutcome == nil else { return }
                let approval = state.approval
                WatchHaptics.click()
                state.statusMessage = "Denied"
                state.resolvedOutcome = .denied
                Self.dispatchNotificationCommand(
                    WatchRemoteCommand(
                        kind: .denyCommand,
                        cascadeId: approval.cascadeId,
                        stepIndex: approval.stepIndex
                    )
                )
            },
            onSendVoiceReply: { [state] text in
                guard state.resolvedOutcome == nil else { return }
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { return }
                let approval = state.approval
                WatchHaptics.success()
                state.replyText = ""
                state.isReplyingByVoice = false
                state.statusMessage = "Sent"
                state.resolvedOutcome = .replied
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

    private static func performWristVerifiedApproval(
        state: WatchApprovalNotificationState,
        scope: WatchApprovalGrantScope
    ) {
        guard !state.isAuthorizing, state.resolvedOutcome == nil else { return }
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
            state.statusMessage = scope == .always ? "Always allowed" : "Allowed"
            state.resolvedOutcome = scope == .always ? .alwaysAllowed : .allowed
            Self.dispatchNotificationCommand(
                WatchRemoteCommand(
                    kind: .approveCommand,
                    cascadeId: approval.cascadeId,
                    stepIndex: approval.stepIndex,
                    approvalScope: scope,
                    wristVerified: true
                )
            )
        }
    }

    public override func didReceive(_ notification: UNNotification) {
        let userInfo = notification.request.content.userInfo
        if let parsed = WatchConnectivityCodec.pendingApproval(fromNotificationUserInfo: userInfo) {
            state.approval = parsed
            state.isReplyingByVoice = false
            state.replyText = ""
            state.statusMessage = nil
            state.resolvedOutcome = nil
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
