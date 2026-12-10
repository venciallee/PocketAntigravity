import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Minimalist Settings & Remote Control pairing screen (`RemotePairingViewController`).
/// Pairs directly by scanning Antigravity Desktop's official Remote Control QR code (`https://antigravity.google.com/r/<id>`)
/// over Google Cloud Relay across Wi-Fi & 5G.
public struct RemotePairingViewController: View {
    private enum PairingModalSheet: String, Identifiable {
        case qrScanner
        case googleSignIn

        var id: String { rawValue }
    }

    private struct PendingCloudSignInPayload {
        let targetRelayURL: String
        let cookieHeader: String
        let finalURL: String?
        let authUser: String?
        let relayApiKey: String?
    }

    @Bindable public var store: AntigravitySessionStore
    public var externalScannerTrigger: Binding<Bool>?
    public var onConnected: (() -> Void)?
    public var onBack: (() -> Void)?
    public var onDismiss: (() -> Void)?
    public var onModalPresentationChanged: ((Bool) -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var pendingCloudSignInPayload: PendingCloudSignInPayload? = nil
    @State private var activeModalSheet: PairingModalSheet? = nil
    @State private var selectedPermissionsScopeRemote: Bool = false
    @State private var isDiagnosticsExpanded: Bool = false
    @State private var didCopyDiagnostics: Bool = false

    public init(
        store: AntigravitySessionStore,
        externalScannerTrigger: Binding<Bool>? = nil,
        onConnected: (() -> Void)? = nil,
        onBack: (() -> Void)? = nil,
        onDismiss: (() -> Void)? = nil,
        onModalPresentationChanged: ((Bool) -> Void)? = nil
    ) {
        self.store = store
        self.externalScannerTrigger = externalScannerTrigger
        self.onConnected = onConnected
        self.onBack = onBack
        self.onDismiss = onDismiss
        self.onModalPresentationChanged = onModalPresentationChanged
    }

    private var displayedHosts: [RelayInstanceInfo] {
        if !store.availableRelayInstances.isEmpty {
            return store.availableRelayInstances
        }
        if store.isVerificationMode {
            return [
                RelayInstanceInfo(
                    uuid: "macbook-pro-local",
                    name: "MacBook Pro",
                    version: "2.33.1",
                    supportsChunking: true,
                    status: .connected
                ),
                RelayInstanceInfo(
                    uuid: "office-imac-local",
                    name: "Office iMac",
                    version: "2.32.0",
                    supportsChunking: true,
                    status: .disconnected
                )
            ]
        }
        return []
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    public var body: some View {
        let isDemoMode = store.isInteractiveDemoMode
        let isNoInternet = !isDemoMode && store.hasPairedBackend && !store.isDeviceNetworkReachable
        let isOnlineConnected = (!isDemoMode && store.isVerificationMode)
            || (!isDemoMode && store.isDeviceNetworkReachable && store.isLiveBackendConnected && store.activeHost.isOnline)
        let isCloudOnlyOnline = !store.isVerificationMode && !isOnlineConnected && store.isCloudOnlyConnected
        let isOfflinePaired = !store.isVerificationMode && store.hasPairedBackend && !isOnlineConnected && !isCloudOnlyOnline
        let isGoogleAuthExpired = !store.isConnectingToBackend
            && !store.isSwitchingHost
            && store.connectionLifecyclePhase != .connecting
            && store.activeHost.channel == .cloudRelay
            && (store.isCloudReauthRequired
                || store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false))

        let isUnpaired = !store.isVerificationMode
            && !isDemoMode
            && !store.hasPairedBackend
            && !isOnlineConnected
            && !isCloudOnlyOnline
            && !isOfflinePaired
        let heroTint: Color = {
            if isDemoMode || isUnpaired || isCloudOnlyOnline || store.isConnectingToBackend || store.isSwitchingHost {
                return AntigravityTheme.accentPeriwinkle
            }
            if isOnlineConnected {
                return AntigravityTheme.statusDone
            }
            if isGoogleAuthExpired {
                return AntigravityTheme.statusWaiting
            }
            return AntigravityTheme.statusError
        }()

        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: 14) {
                Text(lang.t("Settings", "设置"))
                    .font(.system(size: 32, weight: .bold))
                    .tracking(-0.5)
                    .foregroundStyle(AntigravityTheme.textPrimary)

                // 1. Unified Compact Horizontal Connection Hero Card (iOS & Android parity)
                VStack(alignment: .leading, spacing: 14) {
                    HStack(alignment: .center, spacing: 14) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(heroTint.opacity(0.14))
                                .frame(width: 44, height: 44)

                            if store.isConnectingToBackend || store.isSwitchingHost {
                                ProgressView()
                                    .controlSize(.small)
                                    .tint(AntigravityTheme.accentPeriwinkle)
                            } else {
                                Image(
                                    systemName: isDemoMode
                                        ? "play.circle.fill"
                                        : (isOnlineConnected
                                            ? "laptopcomputer"
                                            : (isCloudOnlyOnline
                                                ? "checkmark.icloud"
                                                : (isOfflinePaired
                                                    ? (isGoogleAuthExpired ? "person.crop.circle.badge.exclamationmark" : "wifi.slash")
                                                    : "qrcode")))
                                )
                                .font(.system(size: 20, weight: .semibold))
                                .foregroundStyle(heroTint)
                            }
                        }

                        VStack(alignment: .leading, spacing: 3) {
                            Text(
                                store.isSwitchingHost
                                    ? lang.t("Switching Host...", "正在切换主机...")
                                    : (store.isConnectingToBackend
                                        ? lang.t("Connecting to Antigravity...", "正在连接 Antigravity...")
                                        : (isDemoMode
                                            ? lang.t("Offline Demo Mode", "离线演示模式")
                                            : (isOnlineConnected
                                                ? lang.t("Connected: \(store.activeHost.hostname)", "已连接：\(store.activeHost.hostname)")
                                                : (isCloudOnlyOnline
                                                    ? lang.t("Connected: Antigravity Cloud", "已连接：Antigravity Cloud")
                                                    : (isNoInternet
                                                        ? lang.t("No Internet Connection", "无网络连接")
                                                        : (isOfflinePaired
                                                            ? (isGoogleAuthExpired
                                                                ? lang.t("Google Sign-In Expired", "Google 登录已过期")
                                                                : lang.t("Host Offline: \(store.activeHost.hostname)", "主机离线：\(store.activeHost.hostname)"))
                                                            : lang.t("Not Connected", "未连接")))))))
                            )
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .lineLimit(1)

                            if store.isConnectingToBackend || store.isSwitchingHost {
                                Text(AppLocalizationFormatter.localizeConnectionStatus(store.connectionStatusText, language: lang))
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .lineLimit(2)
                            } else {
                                let visibleSessionCount = store.isVerificationMode
                                    ? 12
                                    : store.summaries.filter {
                                        !store.isUnsentLocalNewConversation($0.cascadeId)
                                            && store.summaryMatchesHostScope($0)
                                    }.count
                                let channelLabel = store.activeHost.channel == .directHost
                                    ? lang.t("Direct LAN", "局域网直连")
                                    : lang.t("Cloud Relay", "云端中继")
                                let latencyMs = store.isVerificationMode ? 42 : (store.lastPingLatencyMs ?? store.activeHost.latencyMs)
                                if !store.isVerificationMode && isOfflinePaired && !isGoogleAuthExpired {
                                    TimelineView(.periodic(from: .now, by: 1.0)) { context in
                                        let isZh = (lang == .zhHans)
                                        let reason = ConnectionPowerPolicy.formatConciseOfflineReason(
                                            isDeviceNetworkReachable: store.isDeviceNetworkReachable,
                                            requiresCloudSignIn: store.isCloudReauthRequired,
                                            errorText: store.connectionErrorText,
                                            isChinese: isZh
                                        )
                                        let remainingSec: Int? = {
                                            if let nextAt = store.nextReconnectAt {
                                                return max(0, Int(ceil(nextAt.timeIntervalSince(context.date))))
                                            }
                                            if case .offlineBackoff(_, let nextRetrySeconds) = store.connectionLifecyclePhase {
                                                return max(0, Int(ceil(nextRetrySeconds)))
                                            }
                                            return nil
                                        }()
                                        let subtitleText: String = {
                                            if let remainingSec {
                                                let retryLabel = ConnectionPowerPolicy.formatRetryCountdownLabel(
                                                    remainingSeconds: remainingSec,
                                                    isChinese: isZh
                                                )
                                                return "\(reason) · \(retryLabel)"
                                            }
                                            return lang.t(
                                                "\(reason) · Tap below to retry or scan QR",
                                                "\(reason) · 点击下方重试或重新扫码"
                                            )
                                        }()
                                        Text(subtitleText)
                                            .font(.system(size: 13, weight: .regular))
                                            .foregroundStyle(AntigravityTheme.textSecondary)
                                            .lineLimit(2)
                                    }
                                } else {
                                    Text(
                                        isDemoMode
                                            ? lang.t("Sample workspace · Zero network activity", "本地示例工作区 · 零网络请求")
                                            : (isOnlineConnected
                                                ? (store.isUsingShortPollingFallback
                                                    ? lang.t(
                                                        "\(channelLabel) · \(latencyMs)ms · HTTP Polling Fallback",
                                                        "\(channelLabel) · \(latencyMs)ms · HTTP 短链轮询兜底"
                                                    )
                                                    : lang.t(
                                                        "\(channelLabel) · \(latencyMs)ms · \(visibleSessionCount) sessions",
                                                        "\(channelLabel) · \(latencyMs)ms · \(visibleSessionCount) 个会话"
                                                    ))
                                                : (isCloudOnlyOnline
                                                    ? lang.t(
                                                        "Antigravity Cloud · Local hosts offline · \(visibleSessionCount) sessions",
                                                        "Antigravity Cloud · 本地主机离线 · \(visibleSessionCount) 个会话"
                                                    )
                                                    : (isNoInternet
                                                        ? lang.t(
                                                            "Paused while iPhone is offline · Auto-resumes when network returns",
                                                            "iPhone 离线时已暂停 · 网络恢复后自动继续"
                                                        )
                                                        : (isOfflinePaired
                                                            ? (isGoogleAuthExpired
                                                                ? lang.t(
                                                                    "Sign in with Google again to restore sync",
                                                                    "请重新登录 Google 以恢复同步"
                                                                )
                                                                : lang.t(
                                                                    "Power-saving backoff reconnect · Tap below to retry",
                                                                    "节能退避重连中 · 点击下方重试"
                                                                ))
                                                            : lang.t(
                                                                "Open Antigravity → Remote Control",
                                                                "打开电脑端 Antigravity → 远程控制"
                                                            )))))
                                    )
                                    .font(.system(size: 13, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .lineLimit(2)
                                }
                            }
                        }

                        Spacer(minLength: 0)
                    }

                    // Pure Capsule CTA Row inside Connection Card
                    if store.isConnectingToBackend || store.isSwitchingHost {
                        Button {
                            store.cancelPendingConnectionAttempt()
                        } label: {
                            Text(lang.t("Cancel", "取消"))
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(Capsule().fill(AntigravityTheme.surfaceElevated))
                                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-cancel-connecting")
                    } else if isDemoMode {
                        HStack(spacing: 10) {
                            Button {
                                Task {
                                    await store.exitInteractiveDemoMode()
                                }
                            } label: {
                                Text(lang.t("Exit Demo & Pair", "退出演示并配对"))
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-settings-exit-demo")

                            Button {
                                presentModalSheet(.qrScanner)
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: "qrcode")
                                        .font(.system(size: 13.5, weight: .semibold))
                                    Text(lang.t("Scan QR", "扫描二维码"))
                                        .font(.system(size: 14, weight: .semibold))
                                }
                                .foregroundStyle(AntigravityTheme.textPrimary)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(Capsule().fill(AntigravityTheme.surfaceElevated))
                                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-scan-new-qr")
                        }
                    } else if isOfflinePaired || isCloudOnlyOnline {
                        HStack(spacing: 10) {
                            if isOfflinePaired && isGoogleAuthExpired {
                                Button {
                                    let targetURL = store.lastScannedRelayURL.isEmpty
                                        ? store.activeHost.endpointURL.absoluteString
                                        : store.lastScannedRelayURL
                                    pendingRelayURL = targetURL
                                    presentModalSheet(.googleSignIn)
                                } label: {
                                    HStack(spacing: 6) {
                                        Image(systemName: "person.crop.circle.badge.checkmark")
                                            .font(.system(size: 13.5, weight: .semibold))
                                        Text(lang.t("Sign in with Google", "使用 Google 登录"))
                                            .font(.system(size: 13.5, weight: .semibold))
                                            .lineLimit(1)
                                    }
                                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("btn-settings-google-reauth")
                            } else {
                                Button {
                                    Task {
                                        await store.reconnectNow(userInitiated: true)
                                    }
                                } label: {
                                    HStack(spacing: 6) {
                                        Image(systemName: "arrow.clockwise")
                                            .font(.system(size: 13, weight: .semibold))
                                        Text(isCloudOnlyOnline
                                            ? lang.t("Reconnect Local", "重连本地主机")
                                            : lang.t("Reconnect", "立即重连"))
                                            .font(.system(size: 13.5, weight: .semibold))
                                            .lineLimit(1)
                                    }
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .background(Capsule().fill(AntigravityTheme.accentPeriwinkle.opacity(0.14)))
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("btn-retry-connection")
                            }

                            Button {
                                presentModalSheet(.qrScanner)
                            } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: "qrcode")
                                        .font(.system(size: 13.5, weight: .semibold))
                                    Text(lang.t("Scan QR", "扫描二维码"))
                                        .font(.system(size: 13.5, weight: .semibold))
                                        .lineLimit(1)
                                }
                                .foregroundStyle(AntigravityTheme.textPrimary)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(Capsule().fill(AntigravityTheme.surfaceElevated))
                                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-scan-new-qr")
                        }
                    } else if isUnpaired {
                        Button {
                            presentModalSheet(.qrScanner)
                        } label: {
                            HStack(spacing: 8) {
                                Image(systemName: "qrcode")
                                    .font(.system(size: 15, weight: .semibold))
                                Text(lang.t("Pair via QR Code", "扫描二维码配对"))
                                    .font(.system(size: 15, weight: .semibold))
                            }
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .frame(maxWidth: .infinity, minHeight: 46)
                            .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-scan-new-qr")
                    } else {
                        Button {
                            presentModalSheet(.qrScanner)
                        } label: {
                            HStack(spacing: 7) {
                                Image(systemName: "qrcode")
                                    .font(.system(size: 14, weight: .semibold))
                                Text(lang.t("Scan New QR", "扫描新二维码"))
                                    .font(.system(size: 14.5, weight: .semibold))
                            }
                            .foregroundStyle(AntigravityTheme.textPrimary)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(Capsule().fill(AntigravityTheme.surfaceElevated))
                            .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-scan-new-qr")
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: 22, style: .continuous)
                        .fill(AntigravityTheme.surfaceCard)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 22, style: .continuous)
                        .strokeBorder(
                            (isOnlineConnected || isUnpaired)
                                ? AntigravityTheme.cardBorder
                                : heroTint.opacity(0.45),
                            lineWidth: 1
                        )
                )
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("qr-viewfinder")

                if let errorText = store.connectionErrorText, !errorText.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundStyle(AntigravityTheme.statusError)
                        Text(errorText)
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusError)
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.statusError.opacity(0.12))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if store.hasPairedBackend && !store.isVerificationMode && !isDemoMode {
                    VStack(alignment: .leading, spacing: 10) {
                        Button {
                            withAnimation(reduceMotion ? nil : .spring(duration: 0.28, bounce: 0.0)) {
                                isDiagnosticsExpanded.toggle()
                            }
                        } label: {
                            HStack(spacing: 8) {
                                Image(systemName: "waveform.path.ecg")
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                Text(lang.t("Connection Diagnostics", "连接诊断"))
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                if store.isUsingShortPollingFallback {
                                    Text(lang.t("HTTP Fallback", "HTTP 短链兜底"))
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.statusWaiting)
                                        .padding(.horizontal, 7)
                                        .padding(.vertical, 2)
                                        .background(Capsule().fill(AntigravityTheme.statusWaiting.opacity(0.16)))
                                }
                                Spacer(minLength: 0)
                                Image(systemName: isDiagnosticsExpanded ? "chevron.up" : "chevron.down")
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-connection-diagnostics-toggle")

                        if isDiagnosticsExpanded {
                            let report = store.connectionDiagnosticsReport()
                            Text(report.isEmpty ? lang.t("No recent connection events.", "暂无近期连接事件。") : report)
                                .font(.system(size: 11.5, weight: .regular, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.textSecondary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(AntigravityTheme.surfaceElevated)
                                )
                                .accessibilityIdentifier("connection-diagnostics-report")

                            HStack {
                                Spacer(minLength: 0)
                                Button {
                                    #if canImport(UIKit)
                                    UIPasteboard.general.string = report
                                    #endif
                                    didCopyDiagnostics = true
                                    Task {
                                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                                        didCopyDiagnostics = false
                                    }
                                } label: {
                                    Label(
                                        didCopyDiagnostics ? lang.t("Copied", "已复制") : lang.t("Copy Report", "复制诊断报告"),
                                        systemImage: didCopyDiagnostics ? "checkmark" : "doc.on.doc"
                                    )
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(Capsule().fill(AntigravityTheme.accentPeriwinkle.opacity(0.14)))
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("btn-copy-connection-diagnostics")
                            }
                        }
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                }

                // 2. AVAILABLE HOSTS (`ios-settings.png`)
                if !displayedHosts.isEmpty {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text(lang.t("AVAILABLE HOSTS", "可用主机"))
                                .font(.system(size: 11.5, weight: .semibold))
                                .tracking(0.8)
                                .foregroundStyle(AntigravityTheme.textMuted)
                            Spacer()
                            Button {
                                Task {
                                    await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    if store.isRefreshingRelayHosts {
                                        ProgressView()
                                            .controlSize(.mini)
                                            .tint(AntigravityTheme.accentPeriwinkle)
                                        Text(lang.t("Probing...", "探测中..."))
                                    } else {
                                        Image(systemName: "arrow.clockwise")
                                            .font(.system(size: 11.5, weight: .semibold))
                                        Text(lang.t("Refresh", "刷新"))
                                    }
                                }
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            }
                            .buttonStyle(.plain)
                            .disabled(store.isRefreshingRelayHosts)
                            .accessibilityIdentifier("btn-refresh-hosts")
                        }

                        ForEach(displayedHosts) { inst in
                            let isSelected: Bool = {
                                if case let .localHost(filterId, _) = store.selectedHostScope {
                                    return filterId == inst.uuid
                                }
                                return store.activeHost.instanceId == inst.uuid
                            }()
                            let isInstOnline = (store.isVerificationMode || store.isDeviceNetworkReachable) && inst.status.isReachable
                            let isRefreshingThisHost = store.isRefreshingHost(instanceId: inst.uuid, hostname: inst.name)
                            let statusBadge = isInstOnline ? lang.t("Online", "在线") : lang.t("Offline", "离线")
                            let versionBadge = RemoteHostInstance.formatHostVersionBadge(inst.version, language: lang)
                            let versionA11y = RemoteHostInstance.formatHostVersionAccessibilityLabel(inst.version, language: lang)
                            Button {
                                AntigravityHaptics.selection()
                                if store.isVerificationMode {
                                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                        store.selectHostScope(.localHost(id: inst.uuid, name: inst.name))
                                    }
                                } else {
                                    Task {
                                        let connected = await store.switchToRelayInstance(inst)
                                        if connected || (store.hasPairedBackend && store.activeHost.instanceId == inst.uuid) {
                                            onConnected?()
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 12) {
                                    ZStack(alignment: .topTrailing) {
                                        Image(systemName: inst.name.lowercased().contains("imac") ? "desktopcomputer" : "laptopcomputer")
                                            .font(.system(size: 17, weight: .regular))
                                            .foregroundStyle(isInstOnline ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                                            .frame(width: 26, height: 22)
                                        ZStack {
                                            Circle()
                                                .fill(AntigravityTheme.surfaceCard)
                                                .frame(width: 11, height: 11)
                                            if isInstOnline {
                                                Circle()
                                                    .fill(AntigravityTheme.statusDone)
                                                    .frame(width: 7.5, height: 7.5)
                                            } else {
                                                Circle()
                                                    .strokeBorder(AntigravityTheme.statusError, lineWidth: 1.7)
                                                    .frame(width: 7.5, height: 7.5)
                                            }
                                        }
                                        .offset(x: 3, y: -3)
                                    }
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(inst.name)
                                            .font(.system(size: 15.5, weight: .semibold))
                                            .foregroundStyle(isInstOnline ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                                            .lineLimit(1)
                                            .truncationMode(.tail)
                                        HStack(spacing: 6) {
                                            Text(statusBadge)
                                                .font(.system(size: 12.5, weight: .medium))
                                                .foregroundStyle(isInstOnline ? AntigravityTheme.statusDone : AntigravityTheme.statusError)
                                                .lineLimit(1)
                                            if let versionBadge {
                                                HStack(spacing: 3.5) {
                                                    Image(systemName: "tag")
                                                        .font(.system(size: 9.5, weight: .semibold))
                                                        .foregroundStyle(AntigravityTheme.textMuted)
                                                        .accessibilityHidden(true)
                                                    Text(versionBadge)
                                                        .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                                                        .foregroundStyle(AntigravityTheme.textSecondary)
                                                        .lineLimit(1)
                                                }
                                                .padding(.horizontal, 6.5)
                                                .padding(.vertical, 2)
                                                .background(
                                                    Capsule()
                                                        .fill(AntigravityTheme.surfaceElevated)
                                                )
                                                .overlay(
                                                    Capsule()
                                                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                                                )
                                                .accessibilityElement(children: .ignore)
                                                .accessibilityLabel(versionA11y ?? versionBadge)
                                                .accessibilityIdentifier("settings-host-version-\(inst.uuid)")
                                            }
                                        }
                                    }
                                    Spacer(minLength: 8)
                                    if isRefreshingThisHost {
                                        ProgressView()
                                            .controlSize(.small)
                                            .tint(AntigravityTheme.accentPeriwinkle)
                                    } else if isSelected {
                                        Image(systemName: "checkmark.circle.fill")
                                            .font(.system(size: 19))
                                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    }
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 10.5)
                                .background(AntigravityTheme.surfaceCard)
                                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                                        .strokeBorder(
                                            isSelected ? AntigravityTheme.accentPeriwinkle.opacity(0.65) : AntigravityTheme.cardBorder,
                                            lineWidth: 1
                                        )
                                )
                                .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                                .animation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion), value: isSelected)
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.98))
                            .accessibilityIdentifier("settings-host-\(inst.uuid)")
                            .accessibilityAddTraits(isSelected ? [.isSelected] : [])
                            .accessibilityLabel(
                                [inst.name, statusBadge, versionA11y]
                                    .compactMap { $0 }
                                    .joined(separator: ", ")
                            )
                        }
                    }
                }

                // 3. GENERAL (`Appearance` + `Theme` + `Language`, `ios-settings.png`)
                VStack(alignment: .leading, spacing: 10) {
                    Text(lang.t("GENERAL", "通用"))
                        .font(.system(size: 11.5, weight: .semibold))
                        .tracking(0.8)
                        .foregroundStyle(AntigravityTheme.textMuted)

                    appearanceModeCard
                    languageCard
                }

                // 4. Permissions, Notifications, Mid-Turn Delivery, Disconnect & About (`ios-settings-more.png`)
                defaultPermissionsCard
                notificationsCard
                midTurnMessagesCard

                if store.hasPairedBackend || store.isLiveBackendConnected || store.isVerificationMode {
                    Button {
                        Task {
                            if store.isInteractiveDemoMode {
                                await store.exitInteractiveDemoMode()
                            } else {
                                await CloudRelayCookieExtractor.clearGoogleCookies()
                                await store.disconnectBackendAndClearKeychain()
                            }
                        }
                    } label: {
                        Text(store.isInteractiveDemoMode
                            ? lang.t("Exit Offline Demo Mode", "退出离线演示模式")
                            : lang.t("Sign Out & Disconnect Host", "退出登录并断开主机"))
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.statusError.opacity(0.12))
                            )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-disconnect-host")
                }

                aboutAndCopyrightCard
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .padding(.bottom, 28)
            .antigravityPullToRefreshStyle()
        }
        .antigravityRefreshable {
            if store.hasPairedBackend && !store.isVerificationMode {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
            }
            await store.reconnectNow(userInitiated: true)
            await store.refreshPermissionSettings()
        }
        .antigravitySoftTopScrollEdge()
        .safeAreaInset(edge: .top, spacing: 0) {
            AntigravityFloatingBackBar(
                backAccessibilityLabel: lang.t("Back", "返回"),
                backAccessibilityIdentifier: "btn-settings-back",
                onBack: {
                    if let onBack {
                        onBack()
                    } else if let onDismiss {
                        onDismiss()
                    } else {
                        store.activeRoute = .tabRoot
                    }
                }
            )
        }
        .toolbar {
            if duoLayout.usesVerticalSystemBar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        presentModalSheet(.qrScanner)
                    } label: {
                        Label(lang.t("Scan QR", "扫描二维码"), systemImage: "qrcode.viewfinder")
                    }
                    .accessibilityIdentifier("toolbar-settings-scan-qr")
                }
                .antigravityDuoToolbarVisibilityPriority(.high)

                if store.hasPairedBackend && !store.isVerificationMode {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            Task {
                                await store.refreshAvailableRelayHosts(verifyEndToEnd: true)
                                await store.refreshPermissionSettings()
                            }
                        } label: {
                            Label(lang.t("Refresh", "刷新"), systemImage: "arrow.clockwise")
                        }
                        .disabled(store.isRefreshingRelayHosts)
                        .accessibilityIdentifier("toolbar-settings-refresh-hosts")
                    }
                    .antigravityDuoToolbarVisibilityPriority(.automatic)
                }

                if store.hasPairedBackend || store.isLiveBackendConnected || store.isVerificationMode {
                    #if ANTIGRAVITY_IOS27_SDK && os(iOS)
                    if #available(iOS 27.0, *) {
                        ToolbarOverflowMenu {
                            settingsOverflowMenuActions
                        }
                    } else {
                        ToolbarItem(placement: .primaryAction) {
                            Menu {
                                settingsOverflowMenuActions
                            } label: {
                                Label(lang.t("More", "更多"), systemImage: "ellipsis")
                            }
                        }
                    }
                    #else
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            settingsOverflowMenuActions
                        } label: {
                            Label(lang.t("More", "更多"), systemImage: "ellipsis")
                        }
                    }
                    #endif
                }
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .task {
            if store.hasPairedBackend
                && !store.isVerificationMode
                && !store.isConnectingToBackend
                && store.activeHost.channel == .cloudRelay {
                await store.refreshAvailableRelayHosts(verifyEndToEnd: false)
            }
            if !store.isVerificationMode && (store.hasPairedBackend || store.isLiveBackendConnected) {
                await store.refreshPermissionSettings()
            }
        }
        .onChange(of: externalScannerTrigger?.wrappedValue ?? false) { _, triggered in
            if triggered {
                presentModalSheet(.qrScanner)
                externalScannerTrigger?.wrappedValue = false
            }
        }
        .onDisappear {
            onModalPresentationChanged?(false)
        }
        .sheet(
            item: $activeModalSheet,
            onDismiss: {
                handleModalSheetDismissed()
            }
        ) { sheet in
            switch sheet {
            case .qrScanner:
                RemoteControlQRScannerSheet(
                    onScannedQR: { scannedValue in
                        pendingScannedQRCode = scannedValue
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingScannedQRCode = nil
                        activeModalSheet = nil
                    }
                )
            case .googleSignIn:
                let targetRelayURL = pendingRelayURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : pendingRelayURL
                CloudRelaySignInSheet(
                    targetRelayURLString: targetRelayURL,
                    clearExistingSession: store.shouldClearCookiesOnNextCloudReauth,
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        // Defer connect + root/navigation transition until `onDismiss` fires so
                        // UIKit completes sheet teardown cleanly before the presenter can unmount.
                        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                            scannedInput: targetRelayURL,
                            webViewFinalURL: finalURL
                        )
                        store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                        pendingCloudSignInPayload = PendingCloudSignInPayload(
                            targetRelayURL: pendingRelayURL,
                            cookieHeader: cookieHeader,
                            finalURL: finalURL,
                            authUser: detectedAuthUser,
                            relayApiKey: detectedRelayApiKey
                        )
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingCloudSignInPayload = nil
                        activeModalSheet = nil
                    }
                )
            }
        }
    }

    @ViewBuilder
    private var settingsOverflowMenuActions: some View {
        if store.hasPairedBackend && !store.isVerificationMode && !store.isInteractiveDemoMode {
            Button {
                let report = store.connectionDiagnosticsReport()
                #if canImport(UIKit)
                UIPasteboard.general.string = report
                #endif
                didCopyDiagnostics = true
                Task {
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    didCopyDiagnostics = false
                }
            } label: {
                Label(
                    lang.t("Copy Diagnostics", "复制诊断报告"),
                    systemImage: "doc.on.doc"
                )
            }
            .accessibilityIdentifier("toolbar-settings-copy-diagnostics")
        }

        Button(role: .destructive) {
            Task {
                if store.isInteractiveDemoMode {
                    await store.exitInteractiveDemoMode()
                } else {
                    await CloudRelayCookieExtractor.clearGoogleCookies()
                    await store.disconnectBackendAndClearKeychain()
                }
            }
        } label: {
            Label(
                store.isInteractiveDemoMode
                    ? lang.t("Exit Demo Mode", "退出演示模式")
                    : lang.t("Sign Out & Disconnect", "退出登录并断开"),
                systemImage: "rectangle.portrait.and.arrow.right"
            )
        }
        .accessibilityIdentifier("toolbar-settings-disconnect")
    }

    private var appearanceModeCard: some View {
        let currentMode = store.appearancePreferences.appearanceMode
        return VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                Image(systemName: "circle.lefthalf.filled")
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .frame(width: 24)

                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Appearance", "外观"))
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text(lang.t("Follow iOS or lock Dark / Light mode", "跟随系统或锁定深色 / 浅色模式"))
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                }

                Spacer(minLength: 8)
            }

            HStack(spacing: 10) {
                ForEach(AppAppearanceMode.allCases) { mode in
                    let isSelected = (currentMode == mode)
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            store.setAppearanceMode(mode)
                        }
                    } label: {
                        VStack(spacing: 8) {
                            appearancePreviewThumbnail(for: mode)
                            Text(mode.localizedTitle(for: lang))
                                .font(.system(size: 13.5, weight: isSelected ? .semibold : .medium))
                                .foregroundStyle(isSelected ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .background(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .fill(isSelected ? AntigravityTheme.surfaceSelectionTint : AntigravityTheme.surfaceObsidian)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .strokeBorder(
                                    isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.cardBorder,
                                    lineWidth: isSelected ? 1.5 : 1
                                )
                        )
                        .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                    .accessibilityIdentifier(appearanceModeAccessibilityId(for: mode))
                    .accessibilityAddTraits(isSelected ? [.isSelected] : [])
                    .accessibilityValue(isSelected ? "selected" : "unselected")
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-appearance-mode")
    }

    @ViewBuilder
    private func appearancePreviewThumbnail(for mode: AppAppearanceMode) -> some View {
        switch mode {
        case .system:
            HStack(spacing: 0) {
                Color(red: 0.94, green: 0.95, blue: 0.96)
                Color(red: 0.06, green: 0.06, blue: 0.08)
            }
            .frame(width: 48, height: 28)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
        case .dark:
            ZStack(alignment: .bottomLeading) {
                Color(red: 0.08, green: 0.08, blue: 0.10)
                Capsule()
                    .fill(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 22, height: 4)
                    .padding(6)
            }
            .frame(width: 48, height: 28)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
        case .light:
            ZStack(alignment: .bottomLeading) {
                Color.white
                Capsule()
                    .fill(Color(red: 0.23, green: 0.45, blue: 0.92))
                    .frame(width: 22, height: 4)
                    .padding(6)
            }
            .frame(width: 48, height: 28)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
        }
    }

    private var languageCard: some View {
        let currentLang = store.appearancePreferences.language
        return HStack(spacing: 10) {
            Image(systemName: "globe")
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(AntigravityTheme.textPrimary)
                .frame(width: 24)

            Text(lang.t("Language", "语言"))
                .font(.system(size: 15.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.textPrimary)

            Spacer(minLength: 8)

            AntigravitySegmentedPill(
                options: AppLanguage.allCases,
                selected: currentLang,
                minItemHeight: 34,
                trackBackground: AntigravityTheme.surfaceSubtleBox,
                cornerRadius: 12,
                label: { $0.displayLabel },
                accessibilityId: { "btn-lang-\($0.rawValue)" },
                onSelect: { store.setAppLanguage($0) }
            )
            .frame(maxWidth: 164)
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-settings-language")
    }

    private func appearanceModeAccessibilityId(for mode: AppAppearanceMode) -> String {
        switch mode {
        case .system: return "appearance-mode-system"
        case .dark:   return "appearance-mode-dark"
        case .light:  return "appearance-mode-light"
        }
    }

    private var defaultPermissionsCard: some View {
        let isRemoteTab = selectedPermissionsScopeRemote
        let selected = store.permissionPreset(isRemote: isRemoteTab)
        let isLivePaired = !store.isVerificationMode && !store.isInteractiveDemoMode && (store.hasPairedBackend || store.isLiveBackendConnected)
        let onlineDesktop = store.resolveOnlineDesktopTargetForPermissions()
        let isHostOnlineForSync = !isLivePaired || onlineDesktop != nil
        let isSynced = isRemoteTab ? store.remotePermissionSyncedFromHost : store.localPermissionSyncedFromHost
        let isUpdating = store.isSyncingPermissions || (isRemoteTab ? store.isUpdatingRemotePermission : store.isUpdatingLocalPermission)
        let syncedHostName = store.syncedPermissionHostName ?? onlineDesktop?.hostName ?? store.activeHost.hostname
        let badgeAccent: Color = (selected == .turbo) ? AntigravityTheme.statusWaiting : AntigravityTheme.accentPeriwinkle

        let subtitleText: String = {
            if !isLivePaired {
                return lang.t("Synced policy for local & remote agents", "本地与云端代理的同步审批策略")
            }
            if !isHostOnlineForSync {
                return lang.t("Paired Mac/PC offline · Connect to sync", "配对电脑离线 · 连接后可同步")
            }
            if isUpdating {
                return lang.t("Syncing with \(syncedHostName)…", "正在与 \(syncedHostName) 同步…")
            }
            if isSynced {
                return lang.t("Synced with \(syncedHostName)", "已与 \(syncedHostName) 同步")
            }
            return lang.t("Default policy for commands & tools", "命令与工具的默认审批策略")
        }()

        let footerText: String = {
            if isLivePaired && !isHostOnlineForSync {
                return lang.t(
                    "Your paired Mac/PC is offline. Connect it to sync permission settings.",
                    "已配对的 Mac/PC 当前离线，连接后即可同步权限设置。"
                )
            }
            if isRemoteTab {
                return lang.t(
                    "Synced with Antigravity Remote Settings. Fine-grained rules are managed in Antigravity Desktop.",
                    "与 Antigravity 云端权限设置实时同步。更细粒度的规则请在 Antigravity 桌面端中管理。"
                )
            }
            return lang.t(
                "Synced with Antigravity Desktop. Fine-grained tool & network rules are managed in Desktop Settings.",
                "与 Antigravity 桌面端实时同步。更细粒度的工具与网络规则请在桌面端设置中管理。"
            )
        }()

        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: "shield.lefthalf.filled")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 34, height: 34)
                    .background(
                        AntigravityTheme.accentPeriwinkle.opacity(0.14),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )

                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Permissions", "权限"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text(subtitleText)
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(isLivePaired && !isHostOnlineForSync ? AntigravityTheme.statusWaiting : AntigravityTheme.textSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 8)

                HStack(spacing: 5) {
                    if isUpdating {
                        ProgressView()
                            .controlSize(.mini)
                            .tint(badgeAccent)
                    }
                    Text(selected.localizedTitle(for: lang))
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(badgeAccent)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(
                    Capsule()
                        .fill(selected == .turbo ? AntigravityTheme.surfaceAmberTint : AntigravityTheme.surfaceSelectionTint)
                )
                .overlay(
                    Capsule()
                        .strokeBorder(badgeAccent.opacity(0.28), lineWidth: 1)
                )
            }

            // Runtime scope segmented bar (`This Computer` vs `Remote`, matching Antigravity Web Settings)
            HStack(spacing: 6) {
                permissionsScopeTabButton(
                    title: lang.t("This Computer", "本机电脑"),
                    icon: "desktopcomputer",
                    isSelected: !isRemoteTab,
                    accessibilityId: "settings-permissions-scope-local"
                ) {
                    withAnimation(.snappy(duration: 0.18)) {
                        selectedPermissionsScopeRemote = false
                    }
                }
                permissionsScopeTabButton(
                    title: lang.t("Remote", "云端 Remote"),
                    icon: "cloud",
                    isSelected: isRemoteTab,
                    accessibilityId: "settings-permissions-scope-remote"
                ) {
                    withAnimation(.snappy(duration: 0.18)) {
                        selectedPermissionsScopeRemote = true
                    }
                }
            }
            .padding(3)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AntigravityTheme.surfaceElevated)
            )

            PermissionsPresetListCard(
                store: store,
                isRemoteOverride: isRemoteTab,
                isGlobalSettings: true,
                accessibilityIdPrefix: isRemoteTab ? "settings-remote-permission" : "settings-permission",
                footerTextOverride: footerText
            )
            .opacity(isLivePaired && !isHostOnlineForSync ? 0.62 : 1.0)

            if let syncError = store.permissionSyncError, !syncError.isEmpty {
                HStack(alignment: .center, spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(syncError)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 4)
                    if isHostOnlineForSync {
                        Button {
                            Task {
                                await store.refreshPermissionSettings()
                            }
                        } label: {
                            Text(lang.t("Retry", "重试"))
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(AntigravityTheme.surfaceAmberTint)
                )
                .accessibilityIdentifier("settings-permissions-sync-error")
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-default-permissions")
    }

    private func permissionsScopeTabButton(
        title: String,
        icon: String,
        isSelected: Bool,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.system(size: 12, weight: .semibold))
                Text(title)
                    .font(.system(size: 13, weight: isSelected ? .semibold : .medium))
                    .lineLimit(1)
            }
            .foregroundStyle(isSelected ? AntigravityTheme.textPrimary : AntigravityTheme.textSecondary)
            .frame(maxWidth: .infinity, minHeight: 32)
            .background(
                RoundedRectangle(cornerRadius: 9.5, style: .continuous)
                    .fill(isSelected ? AntigravityTheme.surfaceCard : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
    }

    private var notificationsCard: some View {
        let alertsEnabled = store.appearancePreferences.notificationsEnabled
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: alertsEnabled ? "bell.badge.fill" : "bell.slash.fill")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(alertsEnabled ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted)
                    .frame(width: 34, height: 34)
                    .background(
                        (alertsEnabled ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted).opacity(0.14),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )

                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Notifications", "通知"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text(lang.t("Local alerts while agents run in background", "代理在后台运行时的本地提醒"))
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                }

                Spacer(minLength: 8)
            }

            VStack(spacing: 0) {
                Toggle(isOn: $store.appearancePreferences.notificationsEnabled) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(lang.t("Approval & Completion Alerts", "审批与完成提醒"))
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                        Text(lang.t("Notify on waiting approval, run complete, or error", "在等待审批、运行完成或发生错误时提醒"))
                            .font(.system(size: 12, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .tint(AntigravityTheme.accentPeriwinkle)
                .padding(.horizontal, 12)
                .padding(.vertical, 11)
                .accessibilityIdentifier("toggle-notifications-enabled")
                .onChange(of: store.appearancePreferences.notificationsEnabled) { _, _ in
                    store.saveAppearancePreferences()
                    NotificationCoordinator.shared.requestAuthorizationIfNeeded(preferences: store.appearancePreferences)
                }

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)
                    .padding(.leading, 12)

                Toggle(isOn: $store.appearancePreferences.suppressManualStopNotification) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(lang.t("Quiet on Manual Stop", "手动停止时静默"))
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                        Text(lang.t("Skip alert when you stop a run yourself", "当你主动停止运行时跳过通知"))
                            .font(.system(size: 12, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .tint(AntigravityTheme.accentPeriwinkle)
                .disabled(!alertsEnabled)
                .opacity(alertsEnabled ? 1.0 : 0.45)
                .padding(.horizontal, 12)
                .padding(.vertical, 11)
                .accessibilityIdentifier("toggle-notifications-suppress-manual-stop")
                .onChange(of: store.appearancePreferences.suppressManualStopNotification) { _, _ in
                    store.saveAppearancePreferences()
                }
            }
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSubtleBox)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-notifications-preferences")
    }

    private var midTurnMessagesCard: some View {
        let selected = store.appearancePreferences.queuedMessageDeliveryStrategy
        let options: [(MessageDeliveryStrategy, String)] = [
            (.whenIdle, "clock.arrow.circlepath"),
            (.nextInvocation, "bolt.fill")
        ]
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: selected.isSteer ? "bolt.fill" : "clock.arrow.circlepath")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(width: 34, height: 34)
                    .background(
                        AntigravityTheme.accentPeriwinkle.opacity(0.14),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )

                VStack(alignment: .leading, spacing: 2) {
                    Text(lang.t("Mid-Turn Messages", "运行中消息策略"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text(lang.t("Default action when sending while agent is running", "代理执行过程中发送追问时的默认行为"))
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                }

                Spacer(minLength: 8)
            }

            VStack(spacing: 0) {
                ForEach(Array(options.enumerated()), id: \.element.0) { idx, entry in
                    let strategy = entry.0
                    let iconName = entry.1
                    let isSelected = (selected == strategy)
                    Button {
                        AntigravityHaptics.selection()
                        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                            store.appearancePreferences.queuedMessageDeliveryStrategy = strategy
                            store.saveAppearancePreferences()
                        }
                    } label: {
                        HStack(alignment: .top, spacing: 10) {
                            Image(systemName: iconName)
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted)
                                .frame(width: 20)
                                .padding(.top, 2)

                            VStack(alignment: .leading, spacing: 2) {
                                Text(strategy.localizedTitle(for: lang))
                                    .font(.system(size: 14, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                Text(strategy.localizedDescription(for: lang))
                                    .font(.system(size: 12, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }

                            Spacer(minLength: 8)

                            Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                .font(.system(size: 18))
                                .foregroundStyle(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted.opacity(0.6))
                                .padding(.top, 1)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 11)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("option-midturn-\(strategy == .nextInvocation ? "steer" : "queue")")

                    if idx == 0 {
                        Divider()
                            .overlay(AntigravityTheme.subtleDivider)
                            .padding(.leading, 42)
                    }
                }
            }
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(AntigravityTheme.surfaceSubtleBox)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-midturn-messages-preferences")
    }

    private var appVersionLabel: String {
        let info = Bundle.main.infoDictionary
        let version = (info?["CFBundleShortVersionString"] as? String) ?? "0.0.1"
        let build = (info?["CFBundleVersion"] as? String) ?? "1"
        return "v\(version) (\(build))"
    }

    private var aboutAndCopyrightCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(lang.t("ABOUT & COPYRIGHT · 版权与商标声明", "关于与版权 · 版权与商标声明"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 12) {
                    AntigravityBrandAppIconView(size: 48, cornerRadius: 11)
                        .overlay(
                            RoundedRectangle(cornerRadius: 11, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )

                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            HStack(alignment: .center, spacing: 0.5) {
                                Text("Pocket")
                                    .font(.system(size: 15.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                                Canvas { context, size in
                                    let barH = max(1.6, size.height * 0.145)
                                    let stemW = max(1.8, size.width * 0.27)
                                    let barW = size.width * 0.88
                                    let barX = (size.width - barW) / 2
                                    let stemX = (size.width - stemW) / 2
                                    let topRect = CGRect(x: barX, y: 0, width: barW, height: barH)
                                    let stemRect = CGRect(x: stemX, y: 0, width: stemW, height: size.height)
                                    let bottomRect = CGRect(x: barX, y: size.height - barH, width: barW, height: barH)
                                    let ink = GraphicsContext.Shading.color(AntigravityTheme.textPrimary)
                                    context.fill(Path(roundedRect: topRect, cornerRadius: 0.5), with: ink)
                                    context.fill(Path(stemRect), with: ink)
                                    context.fill(Path(roundedRect: bottomRect, cornerRadius: 0.5), with: ink)
                                }
                                .frame(width: 7.5, height: 11.4)
                                .padding(.horizontal, 0.6)
                                .offset(y: 0.2)
                                Text("on")
                                    .font(.system(size: 15.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textPrimary)
                            }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel("PocketIon")
                            Text(appVersionLabel)
                                .font(.system(size: 12, weight: .medium, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        Text(lang.t("Companion for Antigravity", "Antigravity 移动伴侣"))
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                    }
                }

                if let privacyURL = URL(string: "https://github.com/venciallee/PocketIon/blob/main/PRIVACY.md") {
                    Link(destination: privacyURL) {
                        HStack(spacing: 8) {
                            Text(lang.t("Privacy Policy", "隐私政策"))
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            Spacer()
                            Image(systemName: "arrow.up.right.square")
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .padding(.vertical, 4)
                        .contentShape(Rectangle())
                    }
                    .accessibilityIdentifier("btn-privacy-policy")
                }

                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)

                VStack(alignment: .leading, spacing: 6) {
                    Text(lang.t(
                        "Original App Icon & Client Code © 2026 PocketIon Contributors.",
                        "原创应用图标与客户端代码 © 2026 PocketIon Contributors。"
                    ))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)

                    Text("PocketIon is an independent, unofficial third-party companion client and is not affiliated with, endorsed by, or sponsored by Google LLC. \"Google\" and \"Antigravity\" are trademarks of Google LLC, referenced solely to describe compatibility with user-hosted Antigravity Desktop and Cloud instances.")
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)

                    Text("原创 7 段轨道应用图标与客户端代码版权归 © 2026 PocketIon Contributors 所有（不含任何第三方官方品牌图形资产）。“Google” 与 “Antigravity” 为 Google LLC 的商标，仅用于说明伴侣客户端兼容性，与 Google LLC 无隶属或官方背书关系。")
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("card-about-copyright")
        }
        .padding(.top, 4)
    }

    private func presentModalSheet(_ sheet: PairingModalSheet) {
        onModalPresentationChanged?(true)
        activeModalSheet = sheet
    }

    private func handleModalSheetDismissed() {
        if activeModalSheet == nil {
            onModalPresentationChanged?(false)
        }
        if let scanned = pendingScannedQRCode {
            pendingScannedQRCode = nil
            handleScannedQRValue(scanned)
            return
        }
        if let auth = pendingCloudSignInPayload {
            pendingCloudSignInPayload = nil
            completeCloudRelayAuthentication(auth)
        }
    }

    private func completeCloudRelayAuthentication(_ payload: PendingCloudSignInPayload) {
        let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput: payload.targetRelayURL,
            webViewFinalURL: payload.finalURL
        )
        let activeStore = store
        let onConnectedCallback = onConnected
        Task {
            let ok = await activeStore.connectCloudRelay(
                relayURLString: effectiveURL,
                sessionCookie: payload.cookieHeader,
                authUser: payload.authUser,
                relayApiKey: payload.relayApiKey,
                ignoreCachedRelayApiKey: true
            )
            if ok {
                onConnectedCallback?()
            }
        }
    }
    private func handleScannedQRValue(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            Task {
                let ok = await store.connectWithPairingURI(trimmed, fallbackCookie: "")
                if ok {
                    onConnected?()
                }
            }
            return
        }
        pendingRelayURL = trimmed
        Task {
            await initiateCloudRelayConnection(targetInput: trimmed)
        }
    }

    private func initiateCloudRelayConnection(targetInput: String) async {
        let target = targetInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveURL = target.isEmpty ? SAPISIDHashGenerator.defaultOrigin : target

        let alreadyExpired = store.connectionStatusText.contains("Expired")
            || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false)
        if alreadyExpired {
            presentModalSheet(.googleSignIn)
            return
        }

        // 1. Reuse existing saved Keychain Google session cookie if already signed in and not expired
        if let cached = await store.loadSavedSessionCookie(), !cached.cookie.isEmpty {
            let ok = await store.connectCloudRelay(
                relayURLString: effectiveURL,
                sessionCookie: cached.cookie,
                authUser: cached.authUser
            )
            if ok {
                onConnected?()
                return
            }
            // If cached Google session expired (401/403), automatically present Google Sign-In
            if store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false) {
                presentModalSheet(.googleSignIn)
            }
            return
        }

        // 2. First-time pairing -> automatically present Google Sign-In sheet (`WKWebView`)
        presentModalSheet(.googleSignIn)
    }
}
