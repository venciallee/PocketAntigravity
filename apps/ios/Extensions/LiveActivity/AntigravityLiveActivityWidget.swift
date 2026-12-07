import SwiftUI
import AppIntents
import AntigravityData
#if canImport(ActivityKit)
import ActivityKit
#endif
#if canImport(WidgetKit)
import WidgetKit
#endif
#if canImport(LocalAuthentication)
import LocalAuthentication
#endif

// MARK: - Live Activity AppIntents (Face ID Biometric Approval, Deny & Stop)

/// AppIntent enabling Face ID-gated command approval directly from the Expanded Dynamic Island (`UE13`).
public struct ApproveWaitingStepIntent: AppIntent {
    public static let title: LocalizedStringResource = "Approve Waiting Step"
    public static let description = IntentDescription(
        "Authenticates with Face ID (LAContext) and approves the waiting Antigravity command over Connect-RPC."
    )

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    @Parameter(title: "Step Index")
    public var stepIndex: Int

    public init() {
        self.cascadeId = "cas-rate-limiter"
        self.stepIndex = 5
    }

    public init(cascadeId: String, stepIndex: Int) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
    }

    public func perform() async throws -> some IntentResult {
        let outcome = await LiveActivityBiometricGate.evaluate(
            reason: "Approve terminal command execution on paired host"
        )
        guard outcome == .verified || outcome == .unavailable else {
            return .result()
        }
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            approved: true,
            faceIdVerified: outcome == .verified
        )
        return .result()
    }
}

private enum LiveActivityIntentDispatcher {
    static func makeRPCClient() async -> AntigravityRPCClient? {
        guard let creds = await KeychainStore.shared.loadCredentials(),
              let url = URL(string: creds.endpointURLString) else {
            return nil
        }
        let host = RemoteHostInstance(
            instanceId: creds.resolvedInstanceUuid ?? "live-activity",
            hostname: creds.hostname,
            channel: creds.channel,
            endpointURL: url,
            isOnline: true
        )
        return AntigravityRPCClient(
            host: host,
            csrfToken: creds.csrfToken,
            sessionCookie: creds.sessionCookie,
            authUser: creds.authUser,
            resolvedInstanceUuid: creds.resolvedInstanceUuid,
            pinnedFingerprintSHA256: creds.certFingerprintSHA256
        )
    }

    static func dispatchApproval(
        cascadeId: String,
        stepIndex: Int,
        approved: Bool,
        faceIdVerified: Bool
    ) async {
        var rpcSucceeded = false
        if let client = await makeRPCClient() {
            let payload = CascadeUserInteractionPayload(
                cascadeId: cascadeId,
                stepIndex: stepIndex,
                kind: .runCommand,
                runCommand: .init(
                    confirm: approved,
                    proposedCommandLine: "",
                    submittedCommandLine: "",
                    faceIdVerified: faceIdVerified
                )
            )
            do {
                _ = try await client.handleCascadeUserInteraction(payload)
                rpcSucceeded = true
            } catch {
                rpcSucceeded = false
            }
        }
        // Only queue for main-app reconciliation when direct extension RPC could not complete,
        // preventing duplicate approvals when returning to the app.
        if !rpcSucceeded {
            await SharedAppGroupBridge.shared.enqueueLiveActivityAction(
                PendingLiveActivityAction(
                    cascadeId: cascadeId,
                    stepIndex: stepIndex,
                    kind: approved ? .approveWithFaceID : .deny
                )
            )
        }
        await updateLiveActivityAfterAction(
            cascadeId: cascadeId,
            action: approved ? .approve : .deny,
            rpcSucceeded: rpcSucceeded
        )
    }

    static func dispatchStop(cascadeId: String) async {
        var rpcSucceeded = false
        if let client = await makeRPCClient() {
            do {
                try await client.cancelCascadeInvocation(cascadeId: cascadeId)
                rpcSucceeded = true
            } catch {
                rpcSucceeded = false
            }
        }
        if !rpcSucceeded {
            await SharedAppGroupBridge.shared.enqueueLiveActivityAction(
                PendingLiveActivityAction(
                    cascadeId: cascadeId,
                    stepIndex: 0,
                    kind: .stopTurn
                )
            )
        }
        await updateLiveActivityAfterAction(
            cascadeId: cascadeId,
            action: .stop,
            rpcSucceeded: rpcSucceeded
        )
    }

    private static func updateLiveActivityAfterAction(
        cascadeId: String,
        action: AntigravityActivityAttributes.UserActionKind,
        rpcSucceeded: Bool
    ) async {
        #if canImport(ActivityKit) && os(iOS)
        let activeActivities = Activity<AntigravityActivityAttributes>.activities.filter {
            $0.activityState == .active
        }
        guard let target = activeActivities.first(where: {
            $0.content.state.focusCascadeId == cascadeId || $0.attributes.cascadeId == cascadeId
        }) ?? activeActivities.first else {
            return
        }
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: target.content.state.preferredLanguageCode)
        let updatedState = target.content.state.applyingUserAction(
            action,
            isChinese: isZh,
            rpcSucceeded: rpcSucceeded
        )
        let staleInterval: TimeInterval = updatedState.phase == .completed ? 600 : 300
        let updatedContent = ActivityContent(
            state: updatedState,
            staleDate: Date().addingTimeInterval(staleInterval)
        )
        let shouldAutoEnd = rpcSucceeded
            && (action == .stop || action == .deny)
            && updatedState.effectiveRunningCount == 0
            && updatedState.effectiveWaitingCount == 0
        if shouldAutoEnd {
            await target.end(updatedContent, dismissalPolicy: .after(Date().addingTimeInterval(3.5)))
        } else {
            await target.update(updatedContent)
        }
        #else
        _ = (cascadeId, action, rpcSucceeded)
        #endif
    }
}

private enum LiveActivityBiometricGate {
    enum Outcome: Sendable {
        case verified
        case unavailable
        case failedOrCancelled
    }

    static func evaluate(reason: String) async -> Outcome {
        #if canImport(LocalAuthentication)
        return await withCheckedContinuation { (continuation: CheckedContinuation<Outcome, Never>) in
            let context = LAContext()
            var authError: NSError?
            guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &authError) else {
                continuation.resume(returning: .unavailable)
                return
            }
            context.evaluatePolicy(
                .deviceOwnerAuthenticationWithBiometrics,
                localizedReason: reason
            ) { success, _ in
                continuation.resume(returning: success ? .verified : .failedOrCancelled)
            }
        }
        #else
        return .unavailable
        #endif
    }
}

/// AppIntent rejecting a waiting step directly from the Expanded Dynamic Island (`UE13`).
public struct DenyWaitingStepIntent: AppIntent {
    public static let title: LocalizedStringResource = "Deny Waiting Step"

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    @Parameter(title: "Step Index")
    public var stepIndex: Int

    public init() {
        self.cascadeId = "cas-rate-limiter"
        self.stepIndex = 5
    }

    public init(cascadeId: String, stepIndex: Int) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchApproval(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            approved: false,
            faceIdVerified: false
        )
        return .result()
    }
}

/// AppIntent stopping an active turn from the Expanded Dynamic Island without biometric prompt (`UE13`).
public struct StopCascadeTurnIntent: AppIntent {
    public static let title: LocalizedStringResource = "Stop Agent Turn"

    @Parameter(title: "Cascade ID")
    public var cascadeId: String

    public init() {
        self.cascadeId = "cas-rate-limiter"
    }

    public init(cascadeId: String) {
        self.cascadeId = cascadeId
    }

    public func perform() async throws -> some IntentResult {
        await LiveActivityIntentDispatcher.dispatchStop(cascadeId: cascadeId)
        return .result()
    }
}

// MARK: - Live Activity Design Palette

private enum LiveActivityPalette {
    static let periwinkle = Color(red: 0x8E / 255.0, green: 0xB4 / 255.0, blue: 0xFF / 255.0) // #8EB4FF
    static let runningBlue = Color(red: 0x7D / 255.0, green: 0xA7 / 255.0, blue: 0xFF / 255.0) // #7DA7FF
    static let warmAmber = Color(red: 0xEB / 255.0, green: 0xB3 / 255.0, blue: 0x65 / 255.0) // #EBB365
    static let emeraldDone = Color(red: 0x57 / 255.0, green: 0xC8 / 255.0, blue: 0x8A / 255.0) // #57C88A
    static let coralDel = Color(red: 0xF0 / 255.0, green: 0x71 / 255.0, blue: 0x67 / 255.0) // #F07167
    static let darkCTAInk = Color(red: 0x0A / 255.0, green: 0x0E / 255.0, blue: 0x17 / 255.0) // #0A0E17
    static let islandBlack = Color.black
    static let pillNeutral = Color(red: 0x1E / 255.0, green: 0x20 / 255.0, blue: 0x28 / 255.0)
    static let codeBox = Color(red: 0x14 / 255.0, green: 0x15 / 255.0, blue: 0x19 / 255.0) // #141519
    static let specBoardBg = Color(red: 0xF3 / 255.0, green: 0xF5 / 255.0, blue: 0xF8 / 255.0)
    static let specTileBg = Color(red: 0xDD / 255.0, green: 0xE1 / 255.0, blue: 0xE7 / 255.0)
    static let lockWallpaper = Color(red: 0x20 / 255.0, green: 0x24 / 255.0, blue: 0x2E / 255.0)
    static let staleMuted = Color(red: 0x94 / 255.0, green: 0xA3 / 255.0, blue: 0xB8 / 255.0) // #94A3B8
    static let staleBrandInk = Color(red: 0xCB / 255.0, green: 0xD5 / 255.0, blue: 0xE1 / 255.0) // #CBD5E1
}

// MARK: - WidgetKit ActivityConfiguration (`AntigravityLiveActivityWidget`)

private enum LiveActivityLocale {
    static func isChinese(preferredLanguageCode: String? = nil) -> Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: preferredLanguageCode)
    }

    static var isChinese: Bool {
        isChinese(preferredLanguageCode: nil)
    }

    static func t(_ en: String, _ zh: String, isChinese: Bool? = nil) -> String {
        (isChinese ?? Self.isChinese) ? zh : en
    }
}

#if canImport(WidgetKit) && canImport(ActivityKit)
public struct AntigravityLiveActivityWidget: Widget {
    public init() {}

    public var body: some WidgetConfiguration {
        ActivityConfiguration(for: AntigravityActivityAttributes.self) { context in
            let focusCascadeId = context.state.focusCascadeId ?? context.attributes.cascadeId
            AntigravityLiveActivityView(
                attributes: context.attributes,
                state: context.state,
                isStale: context.isStale
            )
            .activityBackgroundTint(AntigravityTheme.surfaceCard)
            .activitySystemActionForegroundColor(AntigravityTheme.inkReading)
            .widgetURL(URL(string: "pocketagy://cascade/\(focusCascadeId)"))
        } dynamicIsland: { context in
            let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: context.state.preferredLanguageCode)
            let isStale = context.isStale && context.state.phase != .completed
            let focusCascadeId = context.state.focusCascadeId ?? context.attributes.cascadeId
            let focusTitle = context.state.focusTitle ?? context.attributes.cascadeTitle
            let runningTint = context.state.hasCompletedAndActiveBatch
                ? LiveActivityPalette.emeraldDone
                : LiveActivityPalette.periwinkle
            let ringProgress: Double? = context.state.hasDeterminateProgress
                ? context.state.ringProgressFraction
                : nil
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Group {
                        if isStale {
                            ZStack {
                                Circle()
                                    .fill(LiveActivityPalette.staleMuted.opacity(0.18))
                                    .frame(width: 26, height: 26)
                                AntigravityBrandCoreGlyph(
                                    tint: LiveActivityPalette.staleBrandInk,
                                    size: 13
                                )
                            }
                        } else if context.state.phase == .waitingApproval {
                            ZStack {
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .fill(LiveActivityPalette.warmAmber.opacity(0.18))
                                    .frame(width: 28, height: 28)
                                Image(systemName: context.state.pendingApprovalCommand != nil ? "terminal" : "hand.raised.fill")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(LiveActivityPalette.warmAmber)
                            }
                        } else if context.state.phase == .completed {
                            ZStack {
                                Circle()
                                    .fill(LiveActivityPalette.emeraldDone.opacity(0.2))
                                    .frame(width: 26, height: 26)
                                Image(systemName: "checkmark")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundStyle(LiveActivityPalette.emeraldDone)
                            }
                        } else {
                            AntigravityProgressRingGlyph(
                                progress: ringProgress,
                                tint: runningTint,
                                size: 26
                            )
                        }
                    }
                    .padding(.leading, 4)
                    .padding(.top, 2)
                }

                DynamicIslandExpandedRegion(.trailing) {
                    Group {
                        if isStale {
                            Text(
                                context.state.effectiveCompactTrailingText(isChinese: isZh, isStale: true)
                                    ?? LiveActivityLocale.t("1 task", "1 任务", isChinese: isZh)
                            )
                                .font(.system(size: 11, weight: .semibold))
                                .monospacedDigit()
                                .foregroundStyle(LiveActivityPalette.staleMuted)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .fixedSize(horizontal: true, vertical: false)
                        } else if context.state.shouldShowLiveTimer(isStale: false), let startedAt = context.state.startedAt {
                            Text(startedAt, style: .timer)
                                .font(.system(size: 12, weight: .medium, design: .monospaced))
                                .monospacedDigit()
                                .foregroundStyle(Color.white.opacity(0.65))
                                .multilineTextAlignment(.trailing)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .frame(maxWidth: 52, alignment: .trailing)
                        } else if context.state.phase != .waitingApproval {
                            Text(context.state.formattedElapsed)
                                .font(.system(size: 12, weight: .medium, design: .monospaced))
                                .foregroundStyle(Color.white.opacity(0.65))
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .fixedSize(horizontal: true, vertical: false)
                        }
                    }
                    .padding(.trailing, 6)
                    .padding(.top, 4)
                }

                DynamicIslandExpandedRegion(.bottom) {
                    if isStale {
                        VStack(alignment: .leading, spacing: 10) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(focusTitle)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(.white.opacity(0.88))
                                    .lineLimit(1)
                                Text(LiveActivityLocale.t(
                                    "Not live in bg · Agent continues",
                                    "后台未实时同步 · 远端任务不受影响",
                                    isChinese: isZh
                                ))
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(LiveActivityPalette.staleMuted)
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            Link(destination: URL(string: "pocketagy://cascade/\(focusCascadeId)")!) {
                                Text(LiveActivityLocale.t("Check Status", "查看最新状态", isChinese: isZh))
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .background(LiveActivityPalette.pillNeutral)
                                    .clipShape(Capsule())
                            }
                        }
                    } else if context.state.phase == .waitingApproval {
                        let waitingHeader: String = {
                            if context.state.effectiveWaitingCount > 1 {
                                return LiveActivityLocale.t(
                                    "\(context.state.effectiveWaitingCount) tasks need confirmation",
                                    "\(context.state.effectiveWaitingCount) 项任务待你确认",
                                    isChinese: isZh
                                )
                            }
                            if context.state.pendingApprovalCommand != nil {
                                return LiveActivityLocale.t("Run this command?", "需要确认执行", isChinese: isZh)
                            }
                            return LiveActivityLocale.t("Needs your confirmation", "需要你确认", isChinese: isZh)
                        }()

                        VStack(alignment: .leading, spacing: 10) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(waitingHeader)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(LiveActivityPalette.warmAmber)
                                    .lineLimit(1)
                                Text("\(focusTitle) · \(context.state.expandedProgressSubtitle(isChinese: isZh))")
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(Color.white.opacity(0.65))
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            if let cmd = context.state.pendingApprovalCommand, !cmd.isEmpty {
                                Text(cmd)
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundStyle(.white)
                                    .lineLimit(1)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 8)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(LiveActivityPalette.codeBox)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                                HStack(spacing: 8) {
                                    Button(intent: DenyWaitingStepIntent(
                                        cascadeId: focusCascadeId,
                                        stepIndex: context.state.currentStepIndex
                                    )) {
                                        Text(LiveActivityLocale.t("Deny", "拒绝", isChinese: isZh))
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundStyle(.white)
                                            .frame(maxWidth: .infinity, minHeight: 44)
                                            .background(LiveActivityPalette.pillNeutral)
                                            .clipShape(Capsule())
                                    }
                                    .buttonStyle(.plain)

                                    Button(intent: ApproveWaitingStepIntent(
                                        cascadeId: focusCascadeId,
                                        stepIndex: context.state.currentStepIndex
                                    )) {
                                        HStack(spacing: 5) {
                                            Image(systemName: "faceid")
                                                .font(.system(size: 13, weight: .semibold))
                                            Text(LiveActivityLocale.t("Allow", "确认", isChinese: isZh))
                                                .font(.system(size: 13, weight: .bold))
                                        }
                                        .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                        .frame(maxWidth: .infinity, minHeight: 44)
                                        .background(LiveActivityPalette.warmAmber)
                                        .clipShape(Capsule())
                                    }
                                    .buttonStyle(.plain)
                                }
                            } else {
                                Text(context.state.localizedToolAction(isChinese: isZh))
                                    .font(.system(size: 12))
                                    .foregroundStyle(.white.opacity(0.88))
                                    .lineLimit(2)

                                Link(destination: URL(string: "pocketagy://cascade/\(focusCascadeId)")!) {
                                    Text(LiveActivityLocale.t("Review & Confirm", "进入确认", isChinese: isZh))
                                        .font(.system(size: 13, weight: .bold))
                                        .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                        .frame(maxWidth: .infinity, minHeight: 44)
                                        .background(LiveActivityPalette.warmAmber)
                                        .clipShape(Capsule())
                                }
                            }
                        }
                    } else {
                        let subtitle = context.state.portfolioSummaryLabel(isChinese: isZh)
                            ?? "\(context.attributes.workspaceName) · \(context.attributes.hostName)"
                        VStack(alignment: .leading, spacing: 10) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(focusTitle)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .lineLimit(1)
                                Text(subtitle)
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(
                                        context.state.hasCompletedAndActiveBatch
                                            ? LiveActivityPalette.emeraldDone.opacity(0.9)
                                            : Color.white.opacity(0.6)
                                    )
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)

                            if let feedback = context.state.actionFeedback, !feedback.isEmpty {
                                let isQueuedWarn = context.state.actionFeedbackIsError == true
                                let feedbackTint = isQueuedWarn ? LiveActivityPalette.warmAmber : LiveActivityPalette.emeraldDone
                                HStack(spacing: 6) {
                                    Image(systemName: isQueuedWarn ? "clock.arrow.circlepath" : "checkmark.circle.fill")
                                        .font(.system(size: 12, weight: .semibold))
                                    Text(feedback)
                                        .font(.system(size: 12, weight: .semibold))
                                        .lineLimit(1)
                                }
                                .foregroundStyle(feedbackTint)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(feedbackTint.opacity(0.16))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            } else {
                                Text(context.state.localizedToolAction(isChinese: isZh))
                                    .font(.system(size: 11, design: .monospaced))
                                    .foregroundStyle(Color.white.opacity(0.8))
                                    .lineLimit(1)
                            }

                            if context.state.hasDeterminateProgress {
                                HStack(spacing: 4) {
                                    ForEach(0..<context.state.displaySegmentCount, id: \.self) { idx in
                                        Capsule()
                                            .fill(
                                                idx < context.state.displayFilledSegments
                                                    ? ((context.state.phase == .completed || context.state.hasCompletedAndActiveBatch)
                                                        ? LiveActivityPalette.emeraldDone
                                                        : LiveActivityPalette.periwinkle)
                                                    : Color.white.opacity(0.16)
                                            )
                                            .frame(height: 3.5)
                                    }
                                }
                            } else {
                                Capsule()
                                    .fill(LiveActivityPalette.periwinkle.opacity(0.32))
                                    .frame(height: 3.5)
                            }

                            if context.state.phase == .completed {
                                Link(destination: URL(string: "pocketagy://cascade/\(focusCascadeId)")!) {
                                    Text(LiveActivityLocale.t("Open Result", "查看结果", isChinese: isZh))
                                        .font(.system(size: 13, weight: .bold))
                                        .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                        .frame(maxWidth: .infinity, minHeight: 44)
                                        .background(LiveActivityPalette.emeraldDone)
                                        .clipShape(Capsule())
                                }
                            } else {
                                HStack(spacing: 8) {
                                    Button(intent: StopCascadeTurnIntent(cascadeId: focusCascadeId)) {
                                        Text(LiveActivityLocale.t("Stop", "停止", isChinese: isZh))
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundStyle(.white)
                                            .frame(maxWidth: .infinity, minHeight: 44)
                                            .background(LiveActivityPalette.pillNeutral)
                                            .clipShape(Capsule())
                                    }
                                    .buttonStyle(.plain)

                                    Link(destination: URL(string: "pocketagy://cascade/\(focusCascadeId)")!) {
                                        Text(LiveActivityLocale.t("Open", "进入", isChinese: isZh))
                                            .font(.system(size: 13, weight: .bold))
                                            .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                            .frame(maxWidth: .infinity, minHeight: 44)
                                            .background(LiveActivityPalette.periwinkle)
                                            .clipShape(Capsule())
                                    }
                                }
                            }
                        }
                    }
                }
            } compactLeading: {
                if isStale {
                    ZStack {
                        Circle()
                            .fill(LiveActivityPalette.staleMuted.opacity(0.18))
                            .frame(width: 18, height: 18)
                        AntigravityBrandCoreGlyph(
                            tint: LiveActivityPalette.staleBrandInk,
                            size: 9.5
                        )
                    }
                    .padding(.leading, 2)
                } else {
                    switch context.state.phase {
                    case .running:
                        AntigravityProgressRingGlyph(
                            progress: ringProgress,
                            tint: runningTint,
                            size: 18
                        )
                        .padding(.leading, 2)
                    case .waitingApproval:
                        ZStack {
                            Circle()
                                .fill(LiveActivityPalette.warmAmber.opacity(0.24))
                                .frame(width: 18, height: 18)
                            Image(systemName: "exclamationmark")
                                .font(.system(size: 10, weight: .heavy))
                                .foregroundStyle(LiveActivityPalette.warmAmber)
                        }
                        .padding(.leading, 2)
                    case .completed:
                        ZStack {
                            Circle()
                                .fill(LiveActivityPalette.emeraldDone.opacity(0.2))
                                .frame(width: 18, height: 18)
                            Image(systemName: "checkmark")
                                .font(.system(size: 9, weight: .bold))
                                .foregroundStyle(LiveActivityPalette.emeraldDone)
                        }
                        .padding(.leading, 2)
                    }
                }
            } compactTrailing: {
                if isStale {
                    Text(
                        context.state.effectiveCompactTrailingText(isChinese: isZh, isStale: true)
                            ?? LiveActivityLocale.t("1 task", "1 任务", isChinese: isZh)
                    )
                        .font(.system(size: 11, weight: .semibold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(LiveActivityPalette.staleMuted)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .padding(.trailing, 2)
                } else {
                    switch context.state.phase {
                    case .waitingApproval:
                        Text(context.state.compactTrailingText(isChinese: isZh) ?? LiveActivityLocale.t("Approve", "待确认", isChinese: isZh))
                            .font(.system(size: 11.5, weight: .semibold))
                            .monospacedDigit()
                            .foregroundStyle(LiveActivityPalette.warmAmber)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                            .padding(.trailing, 2)
                    case .running:
                        if let label = context.state.compactTrailingText(isChinese: isZh) {
                            Text(label)
                                .font(
                                    context.state.hasDeterminateTotal && !context.state.hasCompletedAndActiveBatch
                                        ? .system(size: 12, weight: .semibold, design: .monospaced)
                                        : .system(size: 11.5, weight: .semibold, design: .rounded)
                                )
                                .monospacedDigit()
                                .foregroundStyle(runningTint)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .padding(.trailing, 2)
                        } else if context.state.shouldShowLiveTimer(isStale: false), let startedAt = context.state.startedAt {
                            Text(startedAt, style: .timer)
                                .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                                .monospacedDigit()
                                .foregroundStyle(LiveActivityPalette.periwinkle)
                                .multilineTextAlignment(.trailing)
                                .frame(maxWidth: 44, alignment: .trailing)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .padding(.trailing, 2)
                        } else {
                            Text(LiveActivityLocale.t("Running", "运行中", isChinese: isZh))
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(LiveActivityPalette.periwinkle)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .padding(.trailing, 2)
                        }
                    case .completed:
                        if let label = context.state.compactTrailingText(isChinese: isZh) {
                            Text(label)
                                .font(.system(size: 11.5, weight: .semibold, design: .rounded))
                                .monospacedDigit()
                                .foregroundStyle(LiveActivityPalette.emeraldDone)
                                .lineLimit(1)
                                .minimumScaleFactor(0.75)
                                .padding(.trailing, 2)
                        } else {
                            HStack(spacing: 3) {
                                Text("+\(context.state.additions)")
                                    .foregroundStyle(LiveActivityPalette.emeraldDone)
                                Text("-\(context.state.deletions)")
                                    .foregroundStyle(LiveActivityPalette.coralDel)
                            }
                            .font(.system(size: 11, weight: .semibold, design: .monospaced))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                            .padding(.trailing, 2)
                        }
                    }
                }
            } minimal: {
                if isStale {
                    ZStack {
                        Circle()
                            .fill(LiveActivityPalette.staleMuted.opacity(0.18))
                            .frame(width: 18, height: 18)
                        AntigravityBrandCoreGlyph(
                            tint: LiveActivityPalette.staleBrandInk,
                            size: 9.5
                        )
                    }
                    .padding(1)
                } else {
                    switch context.state.phase {
                    case .waitingApproval:
                        ZStack {
                            Circle()
                                .fill(LiveActivityPalette.warmAmber.opacity(0.24))
                                .frame(width: 18, height: 18)
                            Image(systemName: "exclamationmark")
                                .font(.system(size: 10, weight: .heavy))
                                .foregroundStyle(LiveActivityPalette.warmAmber)
                        }
                        .padding(1)
                    case .completed:
                        ZStack {
                            Circle()
                                .fill(LiveActivityPalette.emeraldDone.opacity(0.2))
                                .frame(width: 18, height: 18)
                            Image(systemName: "checkmark")
                                .font(.system(size: 9, weight: .bold))
                                .foregroundStyle(LiveActivityPalette.emeraldDone)
                        }
                        .padding(1)
                    case .running:
                        AntigravityProgressRingGlyph(
                            progress: ringProgress,
                            tint: runningTint,
                            size: 18
                        )
                        .padding(1)
                    }
                }
            }
            .widgetURL(URL(string: "pocketagy://cascade/\(focusCascadeId)"))
            .keylineTint(
                isStale
                    ? LiveActivityPalette.staleMuted
                    : (context.state.phase == .waitingApproval
                        ? LiveActivityPalette.warmAmber
                        : (context.state.phase == .completed
                            ? LiveActivityPalette.emeraldDone
                            : runningTint))
            )
        }
        .supplementalActivityFamilies([.small])
    }
}
#endif

// MARK: - Single Lock Screen & Apple Watch Smart Stack Card View (`AntigravityLiveActivityView`)

public struct AntigravityLiveActivityView: View {
    public let attributes: AntigravityActivityAttributes
    public let state: AntigravityActivityAttributes.ContentState
    public let isStale: Bool

    #if canImport(WidgetKit) && canImport(ActivityKit)
    @Environment(\.activityFamily) private var activityFamily
    #endif

    public init(
        attributes: AntigravityActivityAttributes,
        state: AntigravityActivityAttributes.ContentState,
        isStale: Bool = false
    ) {
        self.attributes = attributes
        self.state = state
        self.isStale = isStale
    }

    private var effectiveStale: Bool {
        isStale && state.phase != .completed
    }

    private var statusDotColor: Color {
        if effectiveStale {
            return LiveActivityPalette.staleMuted
        }
        switch state.phase {
        case .waitingApproval:
            return AntigravityTheme.statusWaiting
        case .completed:
            return LiveActivityPalette.emeraldDone
        case .running:
            return AntigravityTheme.statusRunning
        }
    }

    public var body: some View {
        #if canImport(WidgetKit) && canImport(ActivityKit)
        if activityFamily == .small {
            watchSmartStackBody
        } else {
            lockScreenBody
        }
        #else
        lockScreenBody
        #endif
    }

    private var lockScreenBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let focusCascadeId = state.focusCascadeId ?? attributes.cascadeId
        let detailSubtitle = state.lockScreenDetailSubtitle(
            hostName: attributes.hostName,
            isChinese: isZh,
            isStale: effectiveStale
        )
        let detailColor: Color = {
            if effectiveStale {
                return LiveActivityPalette.staleMuted
            }
            if state.actionFeedback != nil {
                return state.actionFeedbackIsError == true
                    ? AntigravityTheme.statusWaiting
                    : LiveActivityPalette.emeraldDone
            }
            if state.phase == .waitingApproval {
                return AntigravityTheme.statusWaiting
            }
            return AntigravityTheme.inkSecondary
        }()

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 6) {
                AntigravityBrandMonochromeMark(
                    tint: effectiveStale ? LiveActivityPalette.staleMuted : AntigravityTheme.inkSecondary,
                    size: 13
                )
                Text(state.portfolioSummaryLabel(isChinese: isZh) ?? "\(attributes.workspaceName) · \(attributes.hostName)")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(effectiveStale ? LiveActivityPalette.staleMuted : AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                Spacer()
                if effectiveStale {
                    Text(
                        state.effectiveCompactTrailingText(isChinese: isZh, isStale: true)
                            ?? LiveActivityLocale.t("1 task", "1 任务", isChinese: isZh)
                    )
                        .font(.system(size: 11.5, weight: .medium))
                        .monospacedDigit()
                        .foregroundStyle(LiveActivityPalette.staleMuted)
                } else if state.shouldShowLiveTimer(isStale: false), let startedAt = state.startedAt {
                    Text(startedAt, style: .timer)
                        .font(.system(size: 12, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.trailing)
                        .frame(maxWidth: 52, alignment: .trailing)
                } else {
                    Text(state.formattedElapsed)
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            HStack(spacing: 10) {
                Circle()
                    .fill(statusDotColor)
                    .frame(width: 8, height: 8)

                VStack(alignment: .leading, spacing: 2) {
                    Text(focusTitle)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(effectiveStale ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(detailSubtitle)
                        .font(.system(size: 12))
                        .foregroundStyle(detailColor)
                        .lineLimit(1)
                }

                Spacer()

                if state.phase == .waitingApproval && !effectiveStale {
                    if state.pendingApprovalCommand != nil {
                        Button(intent: ApproveWaitingStepIntent(
                            cascadeId: focusCascadeId,
                            stepIndex: state.currentStepIndex
                        )) {
                            Text(LiveActivityLocale.t("Allow", "确认", isChinese: isZh))
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                                .padding(.horizontal, 14)
                                .frame(minHeight: 44)
                                .background(AntigravityTheme.statusWaiting)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    } else {
                        Link(destination: URL(string: "pocketagy://cascade/\(focusCascadeId)")!) {
                            Text(LiveActivityLocale.t("Review", "确认", isChinese: isZh))
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkOnAmberCTA)
                                .padding(.horizontal, 14)
                                .frame(minHeight: 44)
                                .background(AntigravityTheme.statusWaiting)
                                .clipShape(Capsule())
                        }
                    }
                }
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard)
    }

    /// Compact Apple Watch Smart Stack presentation mirrored via `.supplementalActivityFamilies([.small])`.
    private var watchSmartStackBody: some View {
        let isZh = LiveActivityLocale.isChinese(preferredLanguageCode: state.preferredLanguageCode)
        let focusTitle = state.focusTitle ?? attributes.cascadeTitle
        let headerBadge: String = {
            if effectiveStale {
                return state.effectiveCompactTrailingText(isChinese: isZh, isStale: true)
                    ?? LiveActivityLocale.t("1 task", "1 任务", isChinese: isZh)
            }
            if state.phase == .waitingApproval {
                return state.effectiveWaitingCount > 1
                    ? LiveActivityLocale.t("\(state.effectiveWaitingCount) Approve", "待确认 \(state.effectiveWaitingCount)", isChinese: isZh)
                    : LiveActivityLocale.t("Approve", "待确认", isChinese: isZh)
            }
            if state.phase == .completed {
                return LiveActivityLocale.t("Done", "已完成", isChinese: isZh)
            }
            return state.portfolioSummaryLabel(isChinese: isZh) ?? LiveActivityLocale.t("Running", "运行中", isChinese: isZh)
        }()

        return VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 5) {
                Circle()
                    .fill(statusDotColor)
                    .frame(width: 7, height: 7)
                Text(headerBadge)
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(statusDotColor)
                    .lineLimit(1)
                Spacer(minLength: 2)
                if state.shouldShowLiveTimer(isStale: effectiveStale), let startedAt = state.startedAt {
                    Text(startedAt, style: .timer)
                        .font(.system(size: 10.5, design: .monospaced))
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.trailing)
                        .frame(maxWidth: 42, alignment: .trailing)
                }
            }

            Text(focusTitle)
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)

            Text(state.lockScreenDetailSubtitle(
                hostName: attributes.hostName,
                isChinese: isZh,
                isStale: effectiveStale
            ))
            .font(.system(size: 11))
            .foregroundStyle(
                effectiveStale
                    ? LiveActivityPalette.staleMuted
                    : (state.phase == .waitingApproval ? AntigravityTheme.statusWaiting : AntigravityTheme.inkSecondary)
            )
            .lineLimit(1)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(AntigravityTheme.surfaceCard)
    }
}

// MARK: - Dynamic Island Progress Ring & Brand Mark (`AntigravityBrandMark` SSOT)

/// Brand badge for Dynamic Island: renders a real determinate progress ring around the SSOT core glyph
/// when `progress` is known, or the SSOT 324° open-arc monochrome brand mark when open-ended.
private struct AntigravityProgressRingGlyph: View {
    let progress: Double?
    let tint: Color
    let size: CGFloat

    private var lineWidth: CGFloat {
        size <= 18 ? 1.8 : 2.1
    }

    var body: some View {
        let strokeInset = lineWidth / 2
        ZStack {
            if let progress {
                Circle()
                    .stroke(tint.opacity(0.22), lineWidth: lineWidth)
                    .padding(strokeInset)
                Circle()
                    .trim(from: 0, to: min(1.0, max(0.08, progress)))
                    .stroke(tint, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .padding(strokeInset)
                AntigravityBrandCoreGlyph(tint: tint, size: size * 0.48)
            } else {
                AntigravityBrandMonochromeMark(tint: tint, size: size)
            }
        }
        .frame(width: size, height: size)
    }
}

// MARK: - UE13 Showcase Spec Board (`800×500pt` — All 7 Required States)

/// Renders all 7 official `UE13_LIVE_ACTIVITY_SPEC` variants at 1:1 fidelity:
/// 1. `di-compact-running` (`4/7`)
/// 2. `di-compact-waiting` (`Approve`)
/// 3. `di-minimal-ring`
/// 4. `di-compact-done` (`+128 -14`)
/// 5. `di-expanded-running` (`Stop` / `Open`)
/// 6. `di-expanded-waiting` (`Deny` + Face ID `Allow`)
/// 7. `lockscreen-multi-agent-card` (`Agents · 2 running · 1 needs you`)
public struct AntigravityLiveActivitySpecShowcaseView: View {
    @State private var isWaitingApproved: Bool = false
    @State private var isRunningStopped: Bool = false

    public init() {}

    public init(store: AntigravitySessionStore) {}

    public var body: some View {
        GeometryReader { proxy in
            if proxy.size.width >= 760 {
                VStack(alignment: .leading, spacing: 14) {
                    specHeader(compactWidth: false)

                    HStack(alignment: .top, spacing: 12) {
                        compactRunningTile
                        compactWaitingTile
                        minimalRingTile
                        compactDoneTile
                    }

                    HStack(alignment: .top, spacing: 14) {
                        expandedRunningTile
                        expandedWaitingTile
                        lockScreenMultiAgentTile
                    }
                }
                .padding(.horizontal, 24)
                .padding(.vertical, 18)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .background(LiveActivityPalette.specBoardBg.ignoresSafeArea())
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 7) {
                        specHeader(compactWidth: true)

                        LazyVGrid(
                            columns: [
                                GridItem(.flexible(), spacing: 8, alignment: .top),
                                GridItem(.flexible(), spacing: 8, alignment: .top)
                            ],
                            spacing: 7
                        ) {
                            compactRunningTile(compactMode: true)
                            compactWaitingTile(compactMode: true)
                            minimalRingTile(compactMode: true)
                            compactDoneTile(compactMode: true)
                        }

                        expandedRunningTile(compactMode: true)
                        expandedWaitingTile(compactMode: true)
                        lockScreenMultiAgentTile(compactMode: true)
                    }
                    .padding(.horizontal, 14)
                    .padding(.top, 4)
                    .padding(.bottom, 12)
                }
                .background(LiveActivityPalette.specBoardBg.ignoresSafeArea())
            }
        }
        .background(LiveActivityPalette.specBoardBg.ignoresSafeArea())
    }

    // MARK: Header & Legend

    private func specHeader(compactWidth: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactWidth ? 4 : 8) {
            HStack(alignment: .center) {
                Text("Live Activity · 灵动岛")
                    .font(.system(size: compactWidth ? 17.5 : 20, weight: .bold))
                    .foregroundStyle(Color(red: 0.08, green: 0.09, blue: 0.12))
                Spacer(minLength: 6)
                HStack(spacing: compactWidth ? 7 : 10) {
                    legendDot(color: LiveActivityPalette.runningBlue, label: "运行中")
                    legendDot(color: LiveActivityPalette.warmAmber, label: "等你处理")
                    legendDot(color: LiveActivityPalette.emeraldDone, label: "完成")
                }
            }
            Text("一个 Live Activity 对应一个正在运行的会话。锁屏卡片聚合多个 Agent；需要批准时，灵动岛从“进度”切换为“琥珀色待办”，并可在展开态直接批准（必须 Face ID）。")
                .font(.system(size: compactWidth ? 10 : 11))
                .foregroundStyle(Color(red: 0.35, green: 0.38, blue: 0.44))
                .lineLimit(2)
        }
    }

    private func legendDot(color: Color, label: String) -> some View {
        HStack(spacing: 4) {
            Circle()
                .fill(color)
                .frame(width: 7.5, height: 7.5)
            Text(label)
                .font(.system(size: 10.5, weight: .medium))
                .foregroundStyle(Color(red: 0.30, green: 0.33, blue: 0.39))
        }
    }

    // MARK: 1. Compact Running (`di-compact-running`)

    private var compactRunningTile: some View { compactRunningTile(compactMode: false) }
    private func compactRunningTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 44 : 68)

                HStack {
                    AntigravityProgressRingGlyph(
                        progress: 4.0 / 7.0,
                        tint: LiveActivityPalette.periwinkle,
                        size: 17
                    )
                    Spacer()
                    Text("4/7")
                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                        .foregroundStyle(LiveActivityPalette.periwinkle)
                }
                .padding(.horizontal, 11)
                .frame(width: 148, height: compactMode ? 28 : 32)
                .background(LiveActivityPalette.islandBlack)
                .clipShape(Capsule())
            }
            .accessibilityIdentifier("di-compact-running")

            Text("Compact · 运行中")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("左：进度环；右：步骤计数。轻点进入会话。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 2. Compact Waiting (`di-compact-waiting`)

    private var compactWaitingTile: some View { compactWaitingTile(compactMode: false) }
    private func compactWaitingTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 44 : 68)

                HStack {
                    ZStack {
                        Circle()
                            .fill(LiveActivityPalette.warmAmber.opacity(0.25))
                            .frame(width: 17, height: 17)
                        Image(systemName: "exclamationmark")
                            .font(.system(size: 9.5, weight: .heavy))
                            .foregroundStyle(LiveActivityPalette.warmAmber)
                    }
                    Spacer()
                    Text("Approve")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(LiveActivityPalette.warmAmber)
                }
                .padding(.horizontal, 11)
                .frame(width: 148, height: compactMode ? 28 : 32)
                .background(LiveActivityPalette.islandBlack)
                .clipShape(Capsule())
            }
            .accessibilityIdentifier("di-compact-waiting")

            Text("Compact · 待批准")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("命令执行 / 计划审阅 / 问答时切换，伴随一次轻触感反馈。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 3. Minimal Coexistence Ring (`di-minimal-ring`)

    private var minimalRingTile: some View { minimalRingTile(compactMode: false) }
    private func minimalRingTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 44 : 68)

                HStack(spacing: 8) {
                    Capsule()
                        .fill(LiveActivityPalette.islandBlack)
                        .frame(width: 90, height: compactMode ? 28 : 32)

                    ZStack {
                        Circle()
                            .fill(LiveActivityPalette.islandBlack)
                            .frame(width: compactMode ? 28 : 32, height: compactMode ? 28 : 32)
                        AntigravityProgressRingGlyph(
                            progress: 4.0 / 7.0,
                            tint: LiveActivityPalette.periwinkle,
                            size: 17
                        )
                    }
                }
            }
            .accessibilityIdentifier("di-minimal-ring")

            Text("Minimal · 与其他活动并存")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("只保留进度环；有待批准时环变琥珀色。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 4. Compact Done (`di-compact-done`)

    private var compactDoneTile: some View { compactDoneTile(compactMode: false) }
    private func compactDoneTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 44 : 68)

                HStack {
                    ZStack {
                        Circle()
                            .fill(LiveActivityPalette.emeraldDone.opacity(0.22))
                            .frame(width: 17, height: 17)
                        Image(systemName: "checkmark")
                            .font(.system(size: 8.5, weight: .bold))
                            .foregroundStyle(LiveActivityPalette.emeraldDone)
                    }
                    Spacer()
                    HStack(spacing: 3) {
                        Text("+128")
                            .foregroundStyle(LiveActivityPalette.emeraldDone)
                        Text("−14")
                            .foregroundStyle(LiveActivityPalette.coralDel)
                    }
                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                }
                .padding(.horizontal, 11)
                .frame(width: 148, height: compactMode ? 28 : 32)
                .background(LiveActivityPalette.islandBlack)
                .clipShape(Capsule())
            }
            .accessibilityIdentifier("di-compact-done")

            Text("Compact · 完成")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("显示本轮改动行数，停留 8 秒后收起，进入通知。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 5. Expanded Running (`di-expanded-running`)

    private var expandedRunningTile: some View { expandedRunningTile(compactMode: false) }
    private func expandedRunningTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 132 : 196)

                VStack(alignment: .leading, spacing: compactMode ? 6 : 9) {
                    HStack(spacing: 8) {
                        AntigravityBrandMonochromeMark(tint: LiveActivityPalette.periwinkle, size: 22)
                        VStack(alignment: .leading, spacing: 1) {
                            Text("Add rate limiter to /transfers")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            Text("ledger-svc · MacBook Pro")
                                .font(.system(size: 10))
                                .foregroundStyle(Color.white.opacity(0.6))
                        }
                        Spacer()
                        Text("2:41")
                            .font(.system(size: 10.5, design: .monospaced))
                            .foregroundStyle(Color.white.opacity(0.6))
                    }

                    Text("go test ./internal/...")
                        .font(.system(size: 10.5, design: .monospaced))
                        .foregroundStyle(Color.white.opacity(0.82))

                    HStack(spacing: 4) {
                        ForEach(0..<7, id: \.self) { idx in
                            Capsule()
                                .fill(idx < 4 ? LiveActivityPalette.periwinkle : Color.white.opacity(0.16))
                                .frame(height: 3.5)
                        }
                    }

                    HStack(spacing: 8) {
                        Button {
                            isRunningStopped = true
                        } label: {
                            Text(isRunningStopped ? "Stopped" : "Stop")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity, minHeight: compactMode ? 32 : 44)
                                .background(LiveActivityPalette.pillNeutral)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            isRunningStopped = false
                        } label: {
                            Text("Open")
                                .font(.system(size: 11.5, weight: .bold))
                                .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                .frame(maxWidth: .infinity, minHeight: compactMode ? 32 : 44)
                                .background(LiveActivityPalette.periwinkle)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(compactMode ? 10 : 12)
                .background(LiveActivityPalette.islandBlack)
                .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                .padding(.horizontal, 8)
            }
            .accessibilityIdentifier("di-expanded-running")

            Text("Expanded · 运行中（长按）")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("当前命令 + 7 段进度条 + 用时。Stop 不需要验证，Open 深链到会话。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 6. Expanded Waiting (`di-expanded-waiting`)

    private var expandedWaitingTile: some View { expandedWaitingTile(compactMode: false) }
    private func expandedWaitingTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(LiveActivityPalette.specTileBg)
                    .frame(height: compactMode ? 132 : 196)

                VStack(alignment: .leading, spacing: compactMode ? 6 : 9) {
                    HStack(spacing: 8) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(LiveActivityPalette.warmAmber.opacity(0.18))
                                .frame(width: 24, height: 24)
                            Image(systemName: "terminal")
                                .font(.system(size: 10.5, weight: .semibold))
                                .foregroundStyle(LiveActivityPalette.warmAmber)
                        }
                        VStack(alignment: .leading, spacing: 1) {
                            Text("Run this command?")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(LiveActivityPalette.warmAmber)
                            Text("Add rate limiter · step 5 of 7")
                                .font(.system(size: 10))
                                .foregroundStyle(Color.white.opacity(0.6))
                        }
                        Spacer()
                    }

                    Text("vegeta attack -rate=2000/s -duration=30s")
                        .font(.system(size: 10.5, design: .monospaced))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                        .padding(.horizontal, 9)
                        .padding(.vertical, compactMode ? 5 : 7)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(LiveActivityPalette.codeBox)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                    HStack(spacing: 8) {
                        Button {
                            isWaitingApproved = false
                        } label: {
                            Text("Deny")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity, minHeight: compactMode ? 32 : 44)
                                .background(LiveActivityPalette.pillNeutral)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            authenticateShowcaseFaceID()
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "faceid")
                                    .font(.system(size: 11.5, weight: .semibold))
                                Text(isWaitingApproved ? "Allowed" : "Allow")
                                    .font(.system(size: 11.5, weight: .bold))
                            }
                            .foregroundStyle(LiveActivityPalette.darkCTAInk)
                            .frame(maxWidth: .infinity, minHeight: compactMode ? 32 : 44)
                            .background(LiveActivityPalette.warmAmber)
                            .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(compactMode ? 10 : 12)
                .background(LiveActivityPalette.islandBlack)
                .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                .padding(.horizontal, 8)
            }
            .accessibilityIdentifier("di-expanded-waiting")

            Text("Expanded · 待批准")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("Allow 走 App Intent + Face ID，签名后经配对通道回传桌面；Deny 可直接点。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 7. Lock Screen Multi-Agent Aggregation Card (`lockscreen-multi-agent-card`)

    private var lockScreenMultiAgentTile: some View { lockScreenMultiAgentTile(compactMode: false) }
    private func lockScreenMultiAgentTile(compactMode: Bool) -> some View {
        VStack(alignment: .leading, spacing: compactMode ? 3 : 6) {
            ZStack(alignment: .bottom) {
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(LiveActivityPalette.lockWallpaper)
                    .frame(height: compactMode ? 136 : 196)

                VStack(alignment: .leading, spacing: compactMode ? 6 : 8) {
                    HStack(spacing: 5) {
                        AntigravityBrandMonochromeMark(tint: Color.white.opacity(0.68), size: 12)
                        Text("Agents · 2 running · 1 needs you")
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.65))
                    }

                    HStack(spacing: 8) {
                        Circle()
                            .fill(LiveActivityPalette.warmAmber)
                            .frame(width: 7, height: 7)
                        VStack(alignment: .leading, spacing: 1) {
                            Text("Add rate limiter to /transfers")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            Text("Approve: vegeta attack...")
                                .font(.system(size: 10))
                                .foregroundStyle(LiveActivityPalette.warmAmber)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 4)
                        Button {
                            authenticateShowcaseFaceID()
                        } label: {
                            Text("Review")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(LiveActivityPalette.darkCTAInk)
                                .padding(.horizontal, 12)
                                .frame(minWidth: 56, minHeight: compactMode ? 30 : 44)
                                .background(LiveActivityPalette.warmAmber)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }

                    HStack(spacing: 8) {
                        Circle()
                            .fill(LiveActivityPalette.runningBlue)
                            .frame(width: 7, height: 7)
                        VStack(alignment: .leading, spacing: 1) {
                            Text("Dark mode for settings page")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            Text("Cloud · step 2 of 5")
                                .font(.system(size: 10))
                                .foregroundStyle(Color.white.opacity(0.55))
                        }
                        Spacer()
                        Text("12:04")
                            .font(.system(size: 10.5, design: .monospaced))
                            .foregroundStyle(Color.white.opacity(0.55))
                    }
                }
                .padding(compactMode ? 9 : 12)
                .background(LiveActivityPalette.codeBox)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(compactMode ? 8 : 10)
            }
            .accessibilityIdentifier("lockscreen-multi-agent-card")

            Text("Lock Screen · 多 Agent 聚合")
                .font(.system(size: compactMode ? 10.5 : 11, weight: .bold))
                .foregroundStyle(Color(red: 0.12, green: 0.14, blue: 0.18))
            Text("待处理排最前；本地会话随电脑在线，云端会话合盖后继续推送。")
                .font(.system(size: compactMode ? 9.5 : 10))
                .foregroundStyle(Color(red: 0.40, green: 0.43, blue: 0.49))
                .lineLimit(compactMode ? 1 : 2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func authenticateShowcaseFaceID() {
        Task {
            let outcome = await LiveActivityBiometricGate.evaluate(
                reason: "Approve terminal command execution"
            )
            if outcome == .verified || outcome == .unavailable {
                isWaitingApproved = true
            }
        }
    }
}
