import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Clean first-launch Welcome screen (`AntigravityWelcomeView`) displayed when no host is paired yet.
/// Shows zero mock/demo data and provides a single action to scan Antigravity Desktop's Remote Control QR code.
public struct AntigravityWelcomeView: View {
    @Bindable public var store: AntigravitySessionStore
    public var onConnected: (() -> Void)?

    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var isShowingQRScanner: Bool = false
    @State private var isShowingGoogleSignIn: Bool = false
    @State private var shouldClearGoogleCookiesOnSignIn: Bool = false

    public init(
        store: AntigravitySessionStore,
        onConnected: (() -> Void)? = nil
    ) {
        self.store = store
        self.onConnected = onConnected
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    public var body: some View {
        VStack(spacing: 0) {
            Spacer()

            VStack(spacing: 18) {
                welcomeIconBadge
                    .frame(width: 80, height: 80)
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.28), lineWidth: 1)
                    )
                    .shadow(color: AntigravityTheme.accentPeriwinkle.opacity(0.18), radius: 24, x: 0, y: 8)

                VStack(spacing: 8) {
                    Text("Pocket AGY")
                        .font(.system(size: 32, weight: .bold))
                        .tracking(-0.6)
                        .foregroundStyle(AntigravityTheme.inkReading)

                    Text(lang.t("Companion for Antigravity", "Antigravity 移动伴侣"))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)

                    Text(lang.t(
                        "Scan the Remote Control QR code in Antigravity Desktop to sync your conversations over Wi-Fi or 5G.",
                        "扫描 Antigravity 桌面端中的远程控制二维码，即可通过 Wi-Fi 或 5G 同步您的对话。"
                    ))
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .multilineTextAlignment(.center)
                        .lineSpacing(3)
                        .padding(.horizontal, 20)
                }
            }

            Spacer()

            VStack(spacing: 14) {
                if !store.isInitialSessionCheckComplete || store.isConnectingToBackend {
                    VStack(spacing: 10) {
                        ProgressView()
                            .controlSize(.regular)
                            .tint(AntigravityTheme.accentPeriwinkle)

                        Text(
                            store.isConnectingToBackend
                                ? AppLocalizationFormatter.localizeConnectionStatus(store.connectionStatusText, language: lang)
                                : lang.t("Checking saved connection...", "正在检查已保存的连接...")
                        )
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)

                        if store.isConnectingToBackend {
                            Button {
                                store.cancelPendingConnectionAttempt()
                            } label: {
                                Text(lang.t("Cancel", "取消"))
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.textSecondary)
                                    .padding(.horizontal, 16)
                                    .frame(minHeight: 34)
                                    .background(Capsule().fill(AntigravityTheme.surfacePill))
                                    .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-welcome-cancel-connecting")
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 64)
                } else {
                    let hasRelayRetryAction = !store.lastScannedRelayURL.isEmpty && (
                        store.connectionStatusText.contains("Expired")
                            || !(store.connectionErrorText ?? "").isEmpty
                    )

                    if let errorText = store.connectionErrorText, !errorText.isEmpty {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundStyle(AntigravityTheme.statusError)
                                .padding(.top, 2)
                            Text(errorText)
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.statusError)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.statusError.opacity(0.12))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }

                    if hasRelayRetryAction {
                        Button {
                            pendingRelayURL = store.lastScannedRelayURL
                            shouldClearGoogleCookiesOnSignIn = store.connectionStatusText.contains("Expired")
                            isShowingGoogleSignIn = true
                        } label: {
                            HStack(spacing: 9) {
                                Image(systemName: "person.crop.circle.badge.checkmark")
                                    .font(.system(size: 17, weight: .semibold))
                                Text(lang.t("Sign in with Google", "使用 Google 登录"))
                                    .font(.system(size: 16.5, weight: .semibold))
                            }
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .frame(maxWidth: .infinity, minHeight: 54)
                            .background(
                                Capsule()
                                    .fill(AntigravityTheme.accentPeriwinkle)
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-welcome-google-signin")
                    }

                    Button {
                        isShowingQRScanner = true
                    } label: {
                        HStack(spacing: 9) {
                            Image(systemName: "qrcode.viewfinder")
                                .font(.system(size: 17, weight: .semibold))
                            Text(lang.t("Scan Remote Control QR", "扫描远程控制二维码"))
                                .font(.system(size: 16.5, weight: .semibold))
                        }
                        .foregroundStyle(
                            hasRelayRetryAction
                                ? AntigravityTheme.textPrimary
                                : AntigravityTheme.inkOnPrimaryCTA
                        )
                        .frame(maxWidth: .infinity, minHeight: 54)
                        .background(
                            Capsule()
                                .fill(
                                    hasRelayRetryAction
                                        ? AntigravityTheme.surfacePill
                                        : AntigravityTheme.accentPeriwinkle
                                )
                        )
                        .overlay(
                            Capsule()
                                .strokeBorder(
                                    hasRelayRetryAction
                                        ? AntigravityTheme.cardBorder
                                        : Color.clear,
                                    lineWidth: 1
                                )
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-welcome-scan-qr")

                    Button {
                        store.enterInteractiveDemoMode()
                        onConnected?()
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "play.circle")
                                .font(.system(size: 16, weight: .semibold))
                            Text(lang.t("Try Offline Demo", "离线体验演示模式"))
                                .font(.system(size: 15.5, weight: .semibold))
                        }
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(maxWidth: .infinity, minHeight: 50)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.surfaceCard)
                        )
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.45), lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-welcome-demo")

                    VStack(spacing: 4) {
                        Text(lang.t(
                            "Open Antigravity on Mac / PC → Remote Control",
                            "在 Mac / PC 上打开 Antigravity → 远程控制"
                        ))
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textMuted)

                        Text(lang.t(
                            "Independent third-party companion · Not affiliated with Google LLC",
                            "独立第三方伴侣客户端 · 与 Google LLC 无隶属关系"
                        ))
                            .font(.system(size: 11, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textMuted.opacity(0.8))
                            .multilineTextAlignment(.center)
                    }
                }
            }
            .padding(.horizontal, 24)
            .padding(.bottom, 32)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityIdentifier("welcome-screen")
        .onChange(of: store.connectionStatusText) { _, newStatus in
            if newStatus.contains("Expired"),
               !store.hasPairedBackend,
               !store.lastScannedRelayURL.isEmpty,
               !isShowingGoogleSignIn {
                pendingRelayURL = store.lastScannedRelayURL
                shouldClearGoogleCookiesOnSignIn = true
                isShowingGoogleSignIn = true
            }
        }
        .sheet(
            isPresented: $isShowingQRScanner,
            onDismiss: {
                if let scanned = pendingScannedQRCode {
                    pendingScannedQRCode = nil
                    handleScannedQRValue(scanned)
                }
            }
        ) {
            RemoteControlQRScannerSheet(
                onScannedQR: { scannedValue in
                    pendingScannedQRCode = scannedValue
                    isShowingQRScanner = false
                },
                onDismiss: {
                    pendingScannedQRCode = nil
                    isShowingQRScanner = false
                }
            )
        }
        .sheet(isPresented: $isShowingGoogleSignIn) {
            CloudRelaySignInSheet(
                targetRelayURLString: pendingRelayURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : pendingRelayURL,
                clearExistingSession: shouldClearGoogleCookiesOnSignIn,
                onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                    isShowingGoogleSignIn = false
                    shouldClearGoogleCookiesOnSignIn = false
                    let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                        scannedInput: pendingRelayURL,
                        webViewFinalURL: finalURL
                    )
                    let activeStore = store
                    let onConnectedCallback = onConnected
                    let parsed = RemoteHostInstance.parseRemoteControlTarget(effectiveURL)
                    let displayHost = parsed?.instanceId.isEmpty == false ? parsed!.instanceId : "Antigravity Desktop"
                    activeStore.beginOptimisticConnectingSession(
                        hostName: displayHost,
                        channel: .cloudRelay,
                        endpointURLString: effectiveURL,
                        instanceId: parsed?.instanceId,
                        deepLinkedConversationId: parsed?.conversationId
                    )
                    onConnectedCallback?()
                    Task {
                        let ok = await activeStore.connectCloudRelay(
                            relayURLString: effectiveURL,
                            sessionCookie: cookieHeader,
                            authUser: detectedAuthUser,
                            relayApiKey: detectedRelayApiKey,
                            ignoreCachedRelayApiKey: true
                        )
                        if ok {
                            onConnectedCallback?()
                        }
                    }
                },
                onDismiss: {
                    isShowingGoogleSignIn = false
                    shouldClearGoogleCookiesOnSignIn = false
                }
            )
        }
    }

    @ViewBuilder
    private var welcomeIconBadge: some View {
        #if canImport(UIKit)
        if let uiImage = UIImage(named: "AntigravityAppIconPreview") {
            Image(uiImage: uiImage)
                .resizable()
                .interpolation(.high)
                .scaledToFill()
        } else {
            fallbackWelcomeBadge
        }
        #else
        fallbackWelcomeBadge
        #endif
    }

    private var fallbackWelcomeBadge: some View {
        ZStack {
            AntigravityTheme.surfaceCard
            Image(systemName: "terminal")
                .font(.system(size: 32, weight: .semibold))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
        }
    }

    private func handleScannedQRValue(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            let activeStore = store
            let onConnectedCallback = onConnected
            if let comps = URLComponents(string: trimmed),
               let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
                let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "MacBook Pro"
                activeStore.beginOptimisticConnectingSession(
                    hostName: name,
                    channel: .directHost,
                    endpointURLString: targetURL
                )
                onConnectedCallback?()
            }
            Task {
                let ok = await activeStore.connectWithPairingURI(trimmed, fallbackCookie: "")
                if ok {
                    onConnectedCallback?()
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
            if store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false) {
                shouldClearGoogleCookiesOnSignIn = true
                isShowingGoogleSignIn = true
            }
            return
        }

        shouldClearGoogleCookiesOnSignIn = false
        isShowingGoogleSignIn = true
    }
}
