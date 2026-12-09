import Foundation

/// Immutable snapshot of a WebView navigation `NSError` so localized banners can re-render
/// cleanly if the in-app `AppLanguage` changes while an error banner is visible.
public struct CloudRelaySignInErrorSnapshot: Sendable, Equatable {
    public let domain: String
    public let code: Int
    public let rawDescription: String

    public init(domain: String, code: Int, rawDescription: String) {
        self.domain = domain
        self.code = code
        self.rawDescription = rawDescription
    }
}

/// Pure Swift 6 UX, localization, and auto-retry policy for `CloudRelaySignInSheet`.
///
/// Kept free of `UIKit` / `WebKit` imports so it compiles cleanly across all targets and
/// deterministic `AntigravityDataTests` unit tests.
public enum CloudRelaySignInUXPolicy {
    public static let maxAutoRetriesPerFailure: Int = 3
    public static let minAutoRetryIntervalSeconds: TimeInterval = 1.5
    public static let autoRetrySettleDelayNanoseconds: UInt64 = 350_000_000

    /// WebView capture grace deadlines tuned for high-latency mobile VPNs (~2.5-3.5s RTT) while
    /// still completing immediately the instant `apiServiceVerified` (HTTP 2xx) is observed.
    public static let apiKeyVerifyGraceNanoseconds: UInt64 = 2_000_000_000
    public static let domKeyVerifyGraceNanoseconds: UInt64 = 3_800_000_000
    public static let postLoadGraceNanoseconds: UInt64 = 4_000_000_000
    public static let loadingCeilingNanoseconds: UInt64 = 8_000_000_000

    /// Bounded DOM / JS key re-inspection retry cadence while waiting inside a grace window.
    public static let keyInspectRetryIntervalNanoseconds: UInt64 = 900_000_000
    public static let maxKeyInspectRetries: Int = 3

    /// Shows a one-tap direct "Retry" action on the Welcome error card when a Cloud Relay QR/login
    /// handshake failed with a transient error (e.g. 504 timeout / network blip) while Google cookies
    /// are still valid, avoiding an unnecessary re-scan or interactive re-sign-in.
    public static func shouldShowDirectRetryOnWelcome(
        hasLastScannedRelayURL: Bool,
        isSessionExpired: Bool,
        errorText: String?
    ) -> Bool {
        guard hasLastScannedRelayURL, !isSessionExpired else { return false }
        let trimmed = errorText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return !trimmed.isEmpty
    }

    /// Benign navigation interruption codes emitted during OAuth redirects that should never
    /// surface a failure banner.
    public static func shouldIgnoreNavigationError(domain: String, code: Int) -> Bool {
        if code == NSURLErrorCancelled {
            return true
        }
        if domain == "WebKitErrorDomain" && (code == 102 || code == 204) {
            return true
        }
        return false
    }

    /// Formats WebKit / `NSURLErrorDomain` navigation failures into actionable bilingual guidance.
    public static func localizedLoadErrorMessage(
        error: CloudRelaySignInErrorSnapshot,
        language: AppLanguage
    ) -> String {
        localizedLoadErrorMessage(
            domain: error.domain,
            code: error.code,
            rawDescription: error.rawDescription,
            language: language
        )
    }

    public static func localizedLoadErrorMessage(
        domain: String,
        code: Int,
        rawDescription: String,
        language: AppLanguage
    ) -> String {
        switch code {
        case NSURLErrorNotConnectedToInternet,
             NSURLErrorDataNotAllowed,
             NSURLErrorInternationalRoamingOff,
             NSURLErrorCallIsActive:
            return language.t(
                "Network unavailable (\(code)). Check Wireless Data permission for PocketIon in iOS Settings and your VPN/proxy connection.",
                "当前无法联网（\(code)）。请检查系统设置中 PocketIon 的「无线数据」联网权限及 VPN / 代理连接。"
            )

        case NSURLErrorTimedOut,
             NSURLErrorCannotFindHost,
             NSURLErrorCannotConnectToHost,
             NSURLErrorNetworkConnectionLost,
             NSURLErrorDNSLookupFailed:
            return language.t(
                "Cannot reach Google Sign-In (\(code)). Check your VPN/proxy route and tap Retry.",
                "无法连接 Google 登录服务（\(code)）。请检查 VPN / 代理线路是否可达后点击重试。"
            )

        case NSURLErrorSecureConnectionFailed,
             NSURLErrorServerCertificateHasBadDate,
             NSURLErrorServerCertificateUntrusted,
             NSURLErrorServerCertificateHasUnknownRoot,
             NSURLErrorServerCertificateNotYetValid,
             NSURLErrorClientCertificateRejected,
             NSURLErrorClientCertificateRequired:
            return language.t(
                "Secure connection to Google failed (\(code)). Check VPN/proxy TLS settings or system time.",
                "Google 安全连接验证失败（\(code)）。请检查 VPN / 代理证书设置或系统时间。"
            )

        default:
            let cleaned = rawDescription.trimmingCharacters(in: .whitespacesAndNewlines)
            let fallbackDetail = cleaned.isEmpty ? language.t("Network error", "网络错误") : cleaned
            return language.t(
                "Failed to load sign-in page (\(code)): \(fallbackDetail)",
                "登录页面加载失败（\(code)）：\(fallbackDetail)"
            )
        }
    }

    /// Controls visibility of the bottom spinning status bar.
    ///
    /// Suppresses the bottom progress spinner whenever navigation has stopped with an active
    /// load error banner so the sheet never displays a contradictory "still loading" spinner
    /// beneath an offline/failure warning.
    public static func shouldShowStatusProgressBar(
        isLoading: Bool,
        loadErrorText: String?,
        statusHintText: String?
    ) -> Bool {
        guard let hint = statusHintText?.trimmingCharacters(in: .whitespacesAndNewlines),
              !hint.isEmpty else {
            return false
        }
        if !isLoading,
           let err = loadErrorText?.trimmingCharacters(in: .whitespacesAndNewlines),
           !err.isEmpty {
            return false
        }
        return true
    }

    /// Computes the localized transient status hint for `evaluateSessionReadiness`, returning `nil`
    /// when a load error is active and no Google session cookies exist (preventing async cookie-store
    /// callbacks from overwriting the error state with a misleading "Complete Google Sign-In..." spinner).
    public static func resolveReadinessStatusHint(
        isLoading: Bool,
        hasCookies: Bool,
        isOnRelayHost: Bool,
        didObserveApiServiceSuccess: Bool,
        loadErrorText: String?,
        language: AppLanguage
    ) -> String? {
        if !isLoading && !hasCookies,
           let err = loadErrorText?.trimmingCharacters(in: .whitespacesAndNewlines),
           !err.isEmpty {
            return nil
        }
        if !hasCookies {
            return isOnRelayHost
                ? language.t(
                    "Sign in with your Google account to pair Remote Control.",
                    "请登录 Google 账号以完成远程控制配对。"
                )
                : language.t(
                    "Complete Google Sign-In — you will return to PocketIon automatically.",
                    "请完成 Google 登录 — 完成后将自动返回 PocketIon。"
                )
        }
        if !isOnRelayHost {
            return language.t(
                "Finishing Google Sign-In redirect...",
                "正在完成 Google 登录跳转…"
            )
        }
        if didObserveApiServiceSuccess {
            return language.t(
                "Google session verified — pairing host...",
                "Google 登录态已验证 — 正在配对主机…"
            )
        }
        return isLoading
            ? language.t(
                "Loading Remote Control & verifying session...",
                "正在加载远程控制并验证会话…"
            )
            : language.t(
                "Google session detected — capturing Cloud Relay API key...",
                "已检测到 Google 登录态 — 正在获取配对密钥…"
            )
    }

    public static func localizedLoadingHostHint(host: String?, language: AppLanguage) -> String {
        let trimmed = host?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let target = trimmed.isEmpty ? language.t("Google Sign-In", "Google 登录") : trimmed
        return language.t("Loading \(target)...", "正在加载 \(target)…")
    }

    public static func localizedClearingCookiesHint(language: AppLanguage) -> String {
        language.t("Clearing Google cookies...", "正在清除 Google Cookie…")
    }

    /// Bounded, loop-free state machine deciding when `CloudRelaySignInSheet` should automatically
    /// retry a failed page load after network authorization / VPN connection / returning to foreground.
    ///
    /// Guarantees:
    /// - Never reloads an already-loaded sign-in form (`hasActiveError == false`), preserving 2FA entry.
    /// - Skips the initial `NWPathMonitor` snapshot so an existing broken route does not immediately loop.
    /// - Coalesces simultaneous `NWPathMonitor` + `didBecomeActive` notifications via a 1.5s cooldown.
    /// - Caps consecutive automatic retries per failure at `maxAutoRetriesPerFailure` (reset on manual Retry or success).
    public struct AutoRetryGate: Sendable, Equatable {
        public private(set) var consecutiveAutoRetries: Int = 0
        public private(set) var lastAutoRetryAt: Date? = nil
        public private(set) var hasObservedInitialNetworkPath: Bool = false
        public private(set) var lastNetworkSignature: String? = nil
        public private(set) var didResignActiveWhilePresented: Bool = false

        public init() {}

        public mutating func resetAfterManualActionOrSuccess() {
            consecutiveAutoRetries = 0
            lastAutoRetryAt = nil
        }

        public mutating func recordAppWillResignActive() {
            didResignActiveWhilePresented = true
        }

        public mutating func shouldAutoRetryOnNetworkPathUpdate(
            isSatisfied: Bool,
            signature: String,
            hasActiveError: Bool,
            isLoading: Bool,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date = Date()
        ) -> Bool {
            if !hasObservedInitialNetworkPath {
                hasObservedInitialNetworkPath = true
                lastNetworkSignature = signature
                return false
            }
            let previousSignature = lastNetworkSignature
            lastNetworkSignature = signature
            guard isSatisfied, signature != previousSignature else {
                return false
            }
            return tryConsumeAutoRetrySlot(
                hasActiveError: hasActiveError,
                isLoading: isLoading,
                didCompleteCapture: didCompleteCapture,
                isReadyForAutoCapture: isReadyForAutoCapture,
                now: now
            )
        }

        public mutating func shouldAutoRetryOnDidBecomeActive(
            hasActiveError: Bool,
            isLoading: Bool,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date = Date()
        ) -> Bool {
            let wasInactive = didResignActiveWhilePresented
            didResignActiveWhilePresented = false
            guard wasInactive else {
                return false
            }
            return tryConsumeAutoRetrySlot(
                hasActiveError: hasActiveError,
                isLoading: isLoading,
                didCompleteCapture: didCompleteCapture,
                isReadyForAutoCapture: isReadyForAutoCapture,
                now: now
            )
        }

        private mutating func tryConsumeAutoRetrySlot(
            hasActiveError: Bool,
            isLoading: Bool,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date
        ) -> Bool {
            guard hasActiveError,
                  !isLoading,
                  !didCompleteCapture,
                  isReadyForAutoCapture else {
                return false
            }
            guard consecutiveAutoRetries < CloudRelaySignInUXPolicy.maxAutoRetriesPerFailure else {
                return false
            }
            if let last = lastAutoRetryAt,
               now.timeIntervalSince(last) < CloudRelaySignInUXPolicy.minAutoRetryIntervalSeconds {
                return false
            }
            consecutiveAutoRetries += 1
            lastAutoRetryAt = now
            return true
        }
    }
}
