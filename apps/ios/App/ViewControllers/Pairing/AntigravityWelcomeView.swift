import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Clean first-launch Welcome screen (`AntigravityWelcomeView`) displayed when no host is paired yet.
/// Shows a two-sentence introduction, a single centered `Get Started` CTA that springs open a floating
/// `Connect to Remote Host` card (QR pairing + subtle offline demo entry, no manual setup clutter),
/// and a bottom-left floating Settings button so appearance and language can be configured before pairing.
public struct AntigravityWelcomeView: View {
    private enum WelcomeModalSheet: String, Identifiable {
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
    public var onConnected: (() -> Void)?
    public var onModalPresentationChanged: ((Bool) -> Void)?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pendingRelayURL: String = ""
    @State private var pendingScannedQRCode: String? = nil
    @State private var pendingCloudSignInPayload: PendingCloudSignInPayload? = nil
    @State private var isShowingConnectSheet: Bool = false
    @State private var connectSheetDragOffset: CGFloat = 0
    @State private var isShowingSettingsSheet: Bool = false
    @State private var activeModalSheet: WelcomeModalSheet? = nil
    @State private var shouldClearGoogleCookiesOnSignIn: Bool = false
    @State private var isErrorBannerExpanded: Bool = false
    #if canImport(UIKit)
    @State private var popGestureHandler = InteractivePopGestureHandler()
    #endif

    public init(
        store: AntigravitySessionStore,
        initialShowConnectSheet: Bool = false,
        onConnected: (() -> Void)? = nil,
        onModalPresentationChanged: ((Bool) -> Void)? = nil
    ) {
        self.store = store
        self._isShowingConnectSheet = State(initialValue: initialShowConnectSheet)
        self.onConnected = onConnected
        self.onModalPresentationChanged = onModalPresentationChanged
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var isCheckingOrConnecting: Bool {
        !store.isInitialSessionCheckComplete || store.isConnectingToBackend
    }

    private var hasRelayRetryAction: Bool {
        !store.lastScannedRelayURL.isEmpty && (
            store.connectionStatusText.contains("Expired")
                || !(store.connectionErrorText ?? "").isEmpty
        )
    }

    private var isSessionExpired: Bool {
        !store.isConnectingToBackend
            && store.connectionLifecyclePhase != .connecting
            && (store.isCloudReauthRequired
                || store.connectionStatusText.contains("Expired")
                || (store.connectionErrorText?.lowercased().contains("unauthorized") ?? false)
                || (store.connectionErrorText?.lowercased().contains("expired") ?? false))
    }

    public var body: some View {
        NavigationStack {
            withInteractivePopGesture(
                welcomeRootContent
                    .toolbar(.hidden, for: .navigationBar)
            )
            .navigationDestination(isPresented: $isShowingSettingsSheet) {
                withInteractivePopGesture(
                    RemotePairingViewController(
                        store: store,
                        onConnected: {
                            isShowingSettingsSheet = false
                            onConnected?()
                        },
                        onBack: {
                            isShowingSettingsSheet = false
                        },
                        onModalPresentationChanged: onModalPresentationChanged
                    )
                    .toolbar(.hidden, for: .navigationBar)
                    .navigationBarBackButtonHidden(true)
                )
            }
        }
    }

    @ViewBuilder
    private func withInteractivePopGesture<Content: View>(_ content: Content) -> some View {
        #if canImport(UIKit)
        content.antigravityInteractivePopGesture(
            handler: popGestureHandler,
            stackDepth: isShowingSettingsSheet ? 1 : 0,
            allowsInteractivePop: isShowingSettingsSheet,
            onPopFallback: {
                withAnimation(AntigravityMotion.navigationPop(reduceMotion: reduceMotion)) {
                    isShowingSettingsSheet = false
                }
            }
        )
        #else
        content
        #endif
    }

    private var welcomeRootContent: some View {
        ZStack {
            AntigravityTheme.canvasObsidian.ignoresSafeArea()

            // Centered Hero Stack (optical balance slightly above vertical midpoint)
            VStack(spacing: 0) {
                Spacer(minLength: 32)

                VStack(spacing: 0) {
                    AntigravityBrandAppIconView(size: 84, cornerRadius: 22)
                        .overlay(
                            RoundedRectangle(cornerRadius: 22, style: .continuous)
                                .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.24), lineWidth: 1)
                        )
                        .shadow(
                            color: colorScheme == .dark
                                ? AntigravityTheme.accentPeriwinkle.opacity(0.16)
                                : Color.black.opacity(0.16),
                            radius: 22,
                            x: 0,
                            y: 10
                        )

                    Text(lang.t(
                        "Your Personal Dev Agent with Antigravity.",
                        "使用 Antigravity 成为你的个人开发助理。"
                    ))
                    .font(.system(size: 25, weight: .bold))
                    .tracking(-0.5)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.center)
                    .lineSpacing(3)
                    .frame(maxWidth: 304)
                    .padding(.top, 24)

                    Text(lang.t(
                        "Connect to Antigravity on your Mac or PC to continue your sessions.",
                        "连接电脑端的 Antigravity，随时继续你的会话。"
                    ))
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .multilineTextAlignment(.center)
                    .lineSpacing(3.5)
                    .frame(maxWidth: 292)
                    .padding(.top, 10)

                    heroActionArea
                        .padding(.top, 28)
                }
                .padding(.horizontal, 24)

                Spacer(minLength: 68)
            }

            // Bottom-Left Floating Settings Gear Button
            VStack {
                Spacer()
                HStack {
                    Button {
                        triggerLightHaptic()
                        isShowingSettingsSheet = true
                    } label: {
                        Image(systemName: "gearshape")
                            .font(.system(size: 19, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                            .background(
                                Circle()
                                    .fill(AntigravityTheme.surfaceCard)
                            )
                            .overlay(
                                Circle()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                            )
                            .shadow(
                                color: AntigravityTheme.glassShadow,
                                radius: 10,
                                x: 0,
                                y: 4
                            )
                    }
                    .buttonStyle(WelcomeTactileButtonStyle())
                    .accessibilityLabel(lang.t("Settings", "设置"))
                    .accessibilityIdentifier("btn-welcome-settings")

                    Spacer()
                }
                .padding(.leading, 20)
                .padding(.bottom, 16)
            }

            // Floating "Connect to Remote Host" Overlay Card
            if isShowingConnectSheet {
                AntigravityTheme.scrimOverlay
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture {
                        dismissConnectSheet()
                    }
                    .transition(.opacity)
                    .accessibilityIdentifier("welcome-connect-scrim")
                    .zIndex(10)

                VStack {
                    Spacer()
                    connectRemoteHostCard
                        .offset(y: max(0, connectSheetDragOffset))
                        .gesture(
                            DragGesture(minimumDistance: 8, coordinateSpace: .local)
                                .onChanged { value in
                                    if value.translation.height > 0 {
                                        connectSheetDragOffset = value.translation.height
                                    }
                                }
                                .onEnded { value in
                                    if value.translation.height > 60 || value.predictedEndTranslation.height > 140 {
                                        dismissConnectSheet()
                                    } else {
                                        withAnimation(.spring(response: 0.30, dampingFraction: 0.84)) {
                                            connectSheetDragOffset = 0
                                        }
                                    }
                                }
                        )
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 10)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .zIndex(11)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("welcome-screen")
        .onChange(of: store.isConnectingToBackend) { _, connecting in
            if connecting && isShowingConnectSheet {
                dismissConnectSheet()
            }
        }
        .onChange(of: store.connectionStatusText) { _, newStatus in
            if newStatus.contains("Expired"),
               !store.hasPairedBackend,
               !store.lastScannedRelayURL.isEmpty,
               activeModalSheet == nil {
                dismissConnectSheet()
                pendingRelayURL = store.lastScannedRelayURL
                shouldClearGoogleCookiesOnSignIn = false
                presentModalSheet(.googleSignIn)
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
                    clearExistingSession: shouldClearGoogleCookiesOnSignIn,
                    onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                        // Defer flipping `store.hasPairedBackend = true` until `onDismiss` fires so
                        // `AntigravityRootContainerView` never destroys this presenting view while
                        // UIKit is still dismissing the sheet (which can orphan a touch-blocking modal layer).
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
                        shouldClearGoogleCookiesOnSignIn = false
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        pendingCloudSignInPayload = nil
                        shouldClearGoogleCookiesOnSignIn = false
                        activeModalSheet = nil
                    }
                )
            }
        }
    }

    // MARK: - Hero Action Area

    @ViewBuilder
    private var heroActionArea: some View {
        if isCheckingOrConnecting {
            VStack(spacing: 12) {
                HStack(spacing: 10) {
                    ProgressView()
                        .controlSize(.small)
                        .tint(AntigravityTheme.accentPeriwinkle)

                    Text(
                        store.isConnectingToBackend
                            ? AppLocalizationFormatter.localizeConnectionStatus(store.connectionStatusText, language: lang)
                            : lang.t("Checking saved connection...", "正在检查已保存的连接...")
                    )
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                    .lineLimit(1)
                }
                .padding(.horizontal, 18)
                .frame(minHeight: 44)
                .background(Capsule().fill(AntigravityTheme.surfaceCard))
                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))

                if store.isConnectingToBackend {
                    Button {
                        store.cancelPendingConnectionAttempt()
                    } label: {
                        Text(lang.t("Cancel", "取消"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .padding(.horizontal, 18)
                            .frame(minHeight: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-welcome-cancel-connecting")
                }
            }
            .frame(minHeight: 52)
        } else {
            VStack(spacing: 14) {
                if hasRelayRetryAction && isSessionExpired {
                    Button {
                        presentConnectSheet()
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "exclamationmark.circle.fill")
                                .font(.system(size: 13, weight: .semibold))
                            Text(lang.t("Session expired", "登录已过期"))
                                .font(.system(size: 13, weight: .medium))
                                .lineLimit(1)
                        }
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 32)
                        .background(Capsule().fill(AntigravityTheme.surfaceAmberTint))
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.32), lineWidth: 1)
                        )
                    }
                    .buttonStyle(WelcomeTactileButtonStyle())
                    .accessibilityIdentifier("badge-welcome-session-expired")
                } else if let errorText = store.connectionErrorText, !errorText.isEmpty {
                    let canDirectRetry = CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                        hasLastScannedRelayURL: !store.lastScannedRelayURL.isEmpty,
                        isSessionExpired: isSessionExpired,
                        errorText: errorText
                    )
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .font(.system(size: 13.5))
                                .foregroundStyle(AntigravityTheme.statusError)
                                .padding(.top, 1.5)
                            Text(errorText)
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.statusError)
                                .multilineTextAlignment(.leading)
                                .lineLimit(isErrorBannerExpanded ? nil : 2)
                                .fixedSize(horizontal: false, vertical: true)
                            Spacer(minLength: 4)
                            Image(systemName: isErrorBannerExpanded ? "chevron.up" : "chevron.down")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.statusError.opacity(0.72))
                                .padding(.top, 3)
                        }
                        .contentShape(Rectangle())
                        .onTapGesture {
                            withAnimation(.easeInOut(duration: 0.18)) {
                                isErrorBannerExpanded.toggle()
                            }
                        }

                        if canDirectRetry {
                            Button {
                                triggerLightHaptic()
                                isErrorBannerExpanded = false
                                let retryTarget = store.lastScannedRelayURL
                                Task {
                                    await initiateCloudRelayConnection(targetInput: retryTarget)
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Image(systemName: "arrow.clockwise")
                                        .font(.system(size: 11.5, weight: .semibold))
                                    Text(lang.t("Retry Connection", "重试连接"))
                                        .font(.system(size: 12.5, weight: .semibold))
                                }
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .padding(.horizontal, 12)
                                .frame(minHeight: 30)
                                .background(Capsule().fill(AntigravityTheme.surfaceCard))
                                .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-welcome-retry-connection")
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .frame(maxWidth: 312, alignment: .leading)
                    .background(AntigravityTheme.surfaceErrorCardTint)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .strokeBorder(AntigravityTheme.borderErrorCard, lineWidth: 1)
                    )
                    .accessibilityIdentifier("welcome-error-banner")
                }

                Button {
                    presentConnectSheet()
                } label: {
                    Text(lang.t("Get Started", "开始使用"))
                        .font(.system(size: 16.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 34)
                        .frame(minWidth: 176, minHeight: 52)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.accentPeriwinkle)
                        )
                        .shadow(
                            color: AntigravityTheme.accentPeriwinkle.opacity(colorScheme == .dark ? 0.22 : 0.30),
                            radius: 16,
                            x: 0,
                            y: 6
                        )
                }
                .buttonStyle(WelcomeTactileButtonStyle())
                .accessibilityIdentifier("btn-welcome-get-started")
            }
        }
    }

    // MARK: - Floating "Connect to Remote Host" Card

    private var connectRemoteHostCard: some View {
        let showGoogleSignInFirst = hasRelayRetryAction

        return VStack(spacing: 0) {
            Text(lang.t("Connect to Remote Host", "连接远程主机"))
                .font(.system(size: 21, weight: .bold))
                .tracking(-0.3)
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.center)

            Text(
                showGoogleSignInFirst
                    ? lang.t(
                        "Sign in with Google again, or scan a new QR code.",
                        "请重新登录 Google，或扫描新的配对二维码。"
                    )
                    : lang.t(
                        "Open Antigravity → Remote Control on your computer and scan its QR code.",
                        "在电脑上打开 Antigravity → 远程控制，扫描配对二维码。"
                    )
            )
            .font(.system(size: 14.5, weight: .regular))
            .foregroundStyle(AntigravityTheme.textSecondary)
            .multilineTextAlignment(.center)
            .lineSpacing(3)
            .padding(.horizontal, 10)
            .padding(.top, 10)

            VStack(spacing: 10) {
                if showGoogleSignInFirst {
                    Button {
                        dismissConnectSheet()
                        pendingRelayURL = store.lastScannedRelayURL
                        shouldClearGoogleCookiesOnSignIn = false
                        presentModalSheet(.googleSignIn)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "person.crop.circle.badge.checkmark")
                                .font(.system(size: 17, weight: .semibold))
                            Text(lang.t("Sign in with Google", "使用 Google 登录"))
                                .font(.system(size: 16, weight: .semibold))
                        }
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
                    }
                    .buttonStyle(WelcomeTactileButtonStyle())
                    .accessibilityIdentifier("btn-welcome-google-signin")
                }

                Button {
                    dismissConnectSheet()
                    presentModalSheet(.qrScanner)
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "qrcode")
                            .font(.system(size: 17, weight: .semibold))
                        Text(lang.t("Pair via QR Code", "扫描二维码配对"))
                            .font(.system(size: 16, weight: .semibold))
                    }
                    .foregroundStyle(
                        showGoogleSignInFirst
                            ? AntigravityTheme.inkReading
                            : AntigravityTheme.inkOnPrimaryCTA
                    )
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(
                        Capsule()
                            .fill(
                                showGoogleSignInFirst
                                    ? AntigravityTheme.surfaceCard
                                    : AntigravityTheme.accentPeriwinkle
                            )
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(
                                showGoogleSignInFirst ? AntigravityTheme.cardBorder : Color.clear,
                                lineWidth: 1
                            )
                    )
                }
                .buttonStyle(WelcomeTactileButtonStyle())
                .accessibilityIdentifier("btn-welcome-scan-qr")

                Button {
                    dismissConnectSheet()
                    store.enterInteractiveDemoMode()
                    onConnected?()
                } label: {
                    Text(lang.t("Try Offline Demo", "体验离线演示模式"))
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .frame(maxWidth: .infinity, minHeight: 40)
                }
                .buttonStyle(WelcomeTactileButtonStyle())
                .accessibilityIdentifier("btn-welcome-demo")
            }
            .padding(.top, 22)
        }
        .padding(.horizontal, 22)
        .padding(.top, 26)
        .padding(.bottom, 16)
        .frame(maxWidth: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 32, style: .continuous)
                .fill(AntigravityTheme.surfaceSheet)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 32, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .shadow(
            color: Color.black.opacity(colorScheme == .dark ? 0.56 : 0.16),
            radius: 28,
            x: 0,
            y: 12
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-connect-remote-host")
    }

    // MARK: - Helpers

    private func presentConnectSheet() {
        triggerLightHaptic()
        connectSheetDragOffset = 0
        withAnimation(.spring(response: 0.36, dampingFraction: 0.86)) {
            isShowingConnectSheet = true
        }
    }

    private func dismissConnectSheet() {
        withAnimation(.spring(response: 0.28, dampingFraction: 0.90)) {
            isShowingConnectSheet = false
            connectSheetDragOffset = 0
        }
    }

    private func triggerLightHaptic() {
        #if canImport(UIKit)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        #endif
    }

    private func presentModalSheet(_ sheet: WelcomeModalSheet) {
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
        let parsed = RemoteHostInstance.parseRemoteControlTarget(effectiveURL)
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: parsed?.instanceId,
            channel: .cloudRelay
        )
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
            let activeStore = store
            let onConnectedCallback = onConnected
            if let comps = URLComponents(string: trimmed),
               let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
                let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "Desktop"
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
                shouldClearGoogleCookiesOnSignIn = false
                presentModalSheet(.googleSignIn)
            }
            return
        }

        shouldClearGoogleCookiesOnSignIn = false
        presentModalSheet(.googleSignIn)
    }
}

private struct WelcomeTactileButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.965 : 1.0)
            .opacity(configuration.isPressed ? 0.90 : 1.0)
            .animation(.easeOut(duration: 0.14), value: configuration.isPressed)
    }
}
