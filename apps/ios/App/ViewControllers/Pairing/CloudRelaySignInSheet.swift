import SwiftUI
import AntigravityData
#if canImport(WebKit) && canImport(UIKit)
import WebKit
import UIKit
#endif
#if canImport(Network)
import Network
#endif
#if canImport(os)
import os
#endif

/// Thread-safe in-memory mirror of the latest `WKWebsiteDataStore` Google cookie header so KMP's
/// synchronous `SyncLiveCookieProvider` port can read rotated cookies without blocking `@MainActor`.
public final class CloudRelayLiveCookieCache: @unchecked Sendable {
    public static let shared = CloudRelayLiveCookieCache()
    private let lock = NSLock()
    private var latestHeader: String?
    private var earliestExpiryEpochMs: Int64?

    private init() {}

    public func currentHeader() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return latestHeader
    }

    public func currentEarliestExpiryEpochMs() -> Int64? {
        lock.lock()
        defer { lock.unlock() }
        return earliestExpiryEpochMs
    }

    public func update(_ header: String?, earliestExpiryEpochMs: Int64? = nil) {
        let sanitized = header.map { SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader($0) }
        let normalized = (sanitized?.isEmpty == false) ? sanitized : nil
        lock.lock()
        latestHeader = normalized
        if let earliestExpiryEpochMs {
            self.earliestExpiryEpochMs = earliestExpiryEpochMs
        } else if normalized == nil {
            self.earliestExpiryEpochMs = nil
        }
        lock.unlock()
    }

    public func applySetCookies(_ setCookieHeaders: [String]) {
        guard !setCookieHeaders.isEmpty else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let observedExpiry = SAPISIDHashGenerator.earliestAuthCookieExpiryEpochMs(
            from: setCookieHeaders,
            nowEpochMs: nowMs
        )
        lock.lock()
        let updated = SAPISIDHashGenerator.applySetCookieHeaders(
            currentCookieHeader: latestHeader ?? "",
            setCookieHeaders: setCookieHeaders
        )
        if !updated.isEmpty {
            latestHeader = updated
        }
        if let observedExpiry {
            if let existing = earliestExpiryEpochMs, existing > nowMs {
                earliestExpiryEpochMs = min(existing, observedExpiry)
            } else {
                earliestExpiryEpochMs = observedExpiry
            }
        }
        lock.unlock()
    }

    public func clear() {
        lock.lock()
        latestHeader = nil
        earliestExpiryEpochMs = nil
        lock.unlock()
    }
}

/// Extracts, updates, or clears Google Cloud Relay session cookies (`SAPISID`, `__Secure-1PAPISID`, `__Secure-3PAPISID`, `SIDCC`, etc.)
/// from `WKWebsiteDataStore.default()`, strictly scoped to `antigravity.google.com` per RFC 6265.
@MainActor
public enum CloudRelayCookieExtractor {
    /// Tracks whether `WKWebView` / `WKWebsiteDataStore` has already been woken in this process.
    /// Cold-start restores with valid Keychain `SAPISID` cookies skip waking `com.apple.WebKit.Networking` XPC.
    public private(set) static var hasActiveWebKitSession: Bool = false

    public static func markWebKitSessionActive() {
        hasActiveWebKitSession = true
    }

    public static func readGoogleCookieHeader(
        forHost targetHost: String = "antigravity.google.com",
        allowColdWebKitWakeup: Bool = true,
        allowEmptyCookieWarmup: Bool = false
    ) async -> String? {
        if !allowColdWebKitWakeup && !hasActiveWebKitSession,
           let cached = CloudRelayLiveCookieCache.shared.currentHeader(),
           SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(cached) {
            return cached
        }
        let wasColdWebKit = !hasActiveWebKitSession
        hasActiveWebKitSession = true
        #if canImport(WebKit) && canImport(UIKit)
        let dataStore = WKWebsiteDataStore.default()
        let store = dataStore.httpCookieStore
        let normalizedTargetHost = RemoteHostInstance.canonicalRelayHost(targetHost)
        let effectiveHost = normalizedTargetHost.isEmpty ? "antigravity.google.com" : normalizedTargetHost

        func buildSnapshot(from cookies: [HTTPCookie]) -> (header: String, earliestExpiryMs: Int64?)? {
            let descriptors = cookies.map { cookie in
                SAPISIDHashGenerator.RelayCookieDescriptor(
                    name: cookie.name,
                    value: cookie.value,
                    domain: cookie.domain,
                    path: cookie.path,
                    expiresDate: cookie.expiresDate
                )
            }
            guard let header = SAPISIDHashGenerator.buildCookieHeader(from: descriptors, forHost: effectiveHost) else {
                return nil
            }
            let earliestExpiry = SAPISIDHashGenerator.earliestAuthCookieExpiryDate(
                from: descriptors,
                forHost: effectiveHost
            )
            let earliestMs = earliestExpiry.map { Int64($0.timeIntervalSince1970 * 1000) }
            return (header, earliestMs)
        }

        var allCookies = await store.allCookies()
        var snapshot = buildSnapshot(from: allCookies)
        if snapshot == nil && allowEmptyCookieWarmup && wasColdWebKit {
            // Cold-launch WebKit XPC warmup ONLY for returning paired sessions whose WebKit networking
            // process has not yet mounted its persistent SQLite cookie store. Unpaired first-time QR
            // scans and interactive Sign-In `cookiesDidChange` observers skip this 600ms sleep loop.
            let warmupDelaysNs: [UInt64] = [120_000_000, 200_000_000, 280_000_000]
            for delayNs in warmupDelaysNs {
                _ = await dataStore.dataRecords(ofTypes: [WKWebsiteDataTypeCookies])
                try? await Task.sleep(nanoseconds: delayNs)
                allCookies = await store.allCookies()
                snapshot = buildSnapshot(from: allCookies)
                if snapshot != nil {
                    break
                }
            }
        }
        if let snapshot {
            CloudRelayLiveCookieCache.shared.update(
                snapshot.header,
                earliestExpiryEpochMs: snapshot.earliestExpiryMs
            )
            return snapshot.header
        }
        return CloudRelayLiveCookieCache.shared.currentHeader()
        #else
        return CloudRelayLiveCookieCache.shared.currentHeader()
        #endif
    }

    public static func seedCookieHeader(originURLString: String, cookieHeader: String) async {
        let sanitized = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(cookieHeader)
        guard !sanitized.isEmpty else { return }
        CloudRelayLiveCookieCache.shared.update(sanitized)
        #if canImport(WebKit) && canImport(UIKit)
        let store = WKWebsiteDataStore.default().httpCookieStore
        let persistentExpiry = Date().addingTimeInterval(180 * 24 * 3600)
        for (name, value) in SAPISIDHashGenerator.parseCookies(sanitized)
            where SAPISIDHashGenerator.googleAuthCookieAllowlist.contains(name) && !value.isEmpty {
            let domain = name.hasPrefix("__Host-") ? "antigravity.google.com" : ".google.com"
            let props: [HTTPCookiePropertyKey: Any] = [
                .name: name,
                .value: value,
                .domain: domain,
                .path: "/",
                .secure: "TRUE",
                .expires: persistentExpiry
            ]
            if let cookie = HTTPCookie(properties: props) {
                await store.setCookie(cookie)
            }
        }
        #endif
    }

    public static func applySetCookieHeaders(originURLString: String, setCookieHeaders: [String]) async {
        guard !setCookieHeaders.isEmpty else { return }
        let expandedHeaders = setCookieHeaders.flatMap { SAPISIDHashGenerator.splitFoldedSetCookieHeader($0) }
        guard !expandedHeaders.isEmpty else { return }
        CloudRelayLiveCookieCache.shared.applySetCookies(expandedHeaders)
        #if canImport(WebKit) && canImport(UIKit)
        let store = WKWebsiteDataStore.default().httpCookieStore
        let originURL = URL(string: originURLString) ?? URL(string: SAPISIDHashGenerator.defaultOrigin)!
        let now = Date()
        for rawHeader in expandedHeaders where !rawHeader.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let parsed = HTTPCookie.cookies(withResponseHeaderFields: ["Set-Cookie": rawHeader], for: originURL)
            if !parsed.isEmpty {
                for cookie in parsed where SAPISIDHashGenerator.googleAuthCookieAllowlist.contains(cookie.name) {
                    let isExpired = (cookie.expiresDate.map { $0 <= now } ?? false)
                        || cookie.value.isEmpty
                        || cookie.value.caseInsensitiveCompare("deleted") == .orderedSame
                    if isExpired {
                        await store.deleteCookie(cookie)
                    } else {
                        await store.setCookie(cookie)
                    }
                }
            } else {
                let firstSeg = rawHeader.split(separator: ";", maxSplits: 1, omittingEmptySubsequences: false).first
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
                guard let eqIdx = firstSeg.firstIndex(of: "=") else { continue }
                let name = String(firstSeg[..<eqIdx]).trimmingCharacters(in: .whitespacesAndNewlines)
                let value = String(firstSeg[firstSeg.index(after: eqIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
                guard SAPISIDHashGenerator.googleAuthCookieAllowlist.contains(name), !value.isEmpty else { continue }
                let props: [HTTPCookiePropertyKey: Any] = [
                    .name: name,
                    .value: value,
                    .domain: ".google.com",
                    .path: "/",
                    .secure: "TRUE"
                ]
                if let synthesized = HTTPCookie(properties: props) {
                    await store.setCookie(synthesized)
                }
            }
        }
        #endif
    }

    public static func clearGoogleCookies() async {
        CloudRelayLiveCookieCache.shared.clear()
        #if canImport(WebKit) && canImport(UIKit)
        let store = WKWebsiteDataStore.default().httpCookieStore
        let allCookies = await store.allCookies()
        for cookie in allCookies {
            let domain = cookie.domain.lowercased()
            let cleanDomain = domain.trimmingCharacters(in: CharacterSet(charactersIn: "."))
            if domain.hasSuffix("google.com")
                || RemoteHostInstance.isAntigravityRelayHost(cleanDomain) {
                await store.deleteCookie(cookie)
            }
        }
        #endif
    }
}

/// Interactive Google Sign-In sheet (`WKWebView`) opening `https://antigravity.google.com/r/<id>`,
/// automatically capturing the authenticated Google cookies and frontend `X-Goog-Api-Key`
/// to establish native Connect-RPC over `devtools_jetski_boq_api_proto.ApiService`.
public struct CloudRelaySignInSheet: View {
    public let targetRelayURLString: String
    public let clearExistingSession: Bool
    public var onAuthenticated: (
        _ cookieHeader: String,
        _ finalURLString: String?,
        _ authUser: String?,
        _ relayApiKey: String?
    ) -> Void
    public var onDismiss: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var currentURLDisplay: String = "antigravity.google.com"
    @State private var latestFullURLString: String? = nil
    @State private var isLoadingPage: Bool = true
    @State private var detectedCookiesReady: Bool = false
    @State private var detectedRelayApiKey: String? = nil
    @State private var loadErrorText: String? = nil
    @State private var statusHintText: String? = nil
    @State private var reloadTrigger: Int = 0
    @State private var resetCookiesTrigger: Int = 0

    public init(
        targetRelayURLString: String,
        clearExistingSession: Bool = false,
        onAuthenticated: @escaping (
            _ cookieHeader: String,
            _ finalURLString: String?,
            _ authUser: String?,
            _ relayApiKey: String?
        ) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.targetRelayURLString = targetRelayURLString
        self.clearExistingSession = clearExistingSession
        self.onAuthenticated = onAuthenticated
        self.onDismiss = onDismiss
    }

    private var initialURL: URL {
        let trimmed = targetRelayURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        if let parsed = RemoteHostInstance.parseRemoteControlTarget(trimmed) {
            if parsed.requiresRedirectResolution,
               let orig = parsed.originalURLString,
               let origURL = URL(string: orig),
               let scheme = origURL.scheme?.lowercased(),
               (scheme == "https" || scheme == "http") {
                return origURL
            }
            if let canonicalURL = URL(string: parsed.canonicalRelayURLString) {
                return canonicalURL
            }
        }
        return URL(string: SAPISIDHashGenerator.defaultOrigin)!
    }

    public var body: some View {
        VStack(spacing: 0) {
            // Minimal Browser-Sheet Top Bar: Circular Close · Title + Verified Host · Overflow Menu / Continue
            HStack(spacing: 10) {
                Button {
                    onDismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: 34, height: 34)
                        .background(Circle().fill(AntigravityTheme.surfaceElevated))
                        .overlay(Circle().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt, alignment: .leading)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Cancel", "取消"))

                Spacer(minLength: 4)

                VStack(spacing: 2) {
                    Text(lang.t("Sign in with Google", "登录 Google"))
                        .font(.system(size: 15, weight: .bold))
                        .tracking(-0.2)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    HStack(spacing: 4) {
                        Image(systemName: "lock.fill")
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusDone)
                        Text(currentURLDisplay)
                            .font(.system(size: 11.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.textSecondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                }

                Spacer(minLength: 4)

                if detectedCookiesReady {
                    Button {
                        Task {
                            let liveHost = latestFullURLString.flatMap { URL(string: $0)?.host }
                            let targetHost = liveHost ?? initialURL.host ?? "antigravity.google.com"
                            if let cookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: targetHost) {
                                let parsed = latestFullURLString.flatMap {
                                    RemoteHostInstance.parseRemoteControlTarget($0)
                                }
                                onAuthenticated(cookie, latestFullURLString, parsed?.authUser, detectedRelayApiKey)
                            }
                        }
                    } label: {
                        Text(lang.t("Continue", "继续"))
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 34)
                            .background(Capsule().fill(AntigravityTheme.accentPeriwinkle))
                            .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    }
                    .buttonStyle(.plain)
                } else {
                    Menu {
                        Button {
                            self.loadErrorText = nil
                            self.isLoadingPage = true
                            self.reloadTrigger &+= 1
                        } label: {
                            Label(lang.t("Reload Page", "刷新页面"), systemImage: "arrow.clockwise")
                        }

                        Button(role: .destructive) {
                            self.loadErrorText = nil
                            self.isLoadingPage = true
                            self.resetCookiesTrigger &+= 1
                        } label: {
                            Label(lang.t("Reset Cookies", "重置 Cookie"), systemImage: "trash")
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(width: 34, height: 34)
                            .background(Circle().fill(AntigravityTheme.surfaceElevated))
                            .overlay(Circle().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                            .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt, alignment: .trailing)
                    }
                    .accessibilityLabel(lang.t("More options", "更多选项"))
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
            .background(AntigravityTheme.surfaceCard)
            .overlay(alignment: .bottom) {
                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)
            }

            if isLoadingPage {
                ProgressView()
                    .progressViewStyle(.linear)
                    .tint(AntigravityTheme.accentPeriwinkle)
            }

            if let loadErrorText, !loadErrorText.isEmpty {
                HStack(alignment: .center, spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                    Text(loadErrorText)
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 4)
                    Button(lang.t("Retry", "重试")) {
                        self.loadErrorText = nil
                        self.isLoadingPage = true
                        self.reloadTrigger &+= 1
                    }
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(AntigravityTheme.statusWaiting.opacity(0.14))
                .overlay(alignment: .bottom) {
                    Rectangle()
                        .fill(AntigravityTheme.statusWaiting.opacity(0.32))
                        .frame(height: 1)
                }
            }

            #if canImport(WebKit) && canImport(UIKit)
            CloudRelayWebViewRepresentable(
                initialURL: initialURL,
                clearExistingSession: clearExistingSession,
                appLanguage: lang,
                reloadTrigger: reloadTrigger,
                resetCookiesTrigger: resetCookiesTrigger,
                onStateChange: { hostStr, fullURLStr, loading, cookiesReady, apiKey, errorText, statusHint in
                    if let hostStr {
                        currentURLDisplay = hostStr
                    }
                    if let fullURLStr {
                        latestFullURLString = fullURLStr
                    }
                    isLoadingPage = loading
                    detectedCookiesReady = cookiesReady
                    if let apiKey, !apiKey.isEmpty {
                        detectedRelayApiKey = apiKey
                    }
                    loadErrorText = errorText
                    statusHintText = (statusHint?.isEmpty == false) ? statusHint : nil
                },
                onAutoCapturedSession: { cookieHeader, finalURL, authUser, apiKey in
                    onAuthenticated(cookieHeader, finalURL, authUser, apiKey)
                }
            )
            #else
            VStack(spacing: 12) {
                Spacer()
                Text(lang.t("WebKit Sign-In is available on iOS.", "WebKit 登录仅在 iOS 上可用。"))
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(AntigravityTheme.textSecondary)
                Spacer()
            }
            #endif

            // Transient status pill only when actively loading/capturing without an active load failure
            if CloudRelaySignInUXPolicy.shouldShowStatusProgressBar(
                isLoading: isLoadingPage,
                loadErrorText: loadErrorText,
                statusHintText: statusHintText
            ), let statusHintText {
                HStack(spacing: 8) {
                    ProgressView()
                        .controlSize(.mini)
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(statusHintText)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 9)
                .background(AntigravityTheme.surfaceCard)
                .overlay(alignment: .top) {
                    Rectangle()
                        .fill(AntigravityTheme.subtleDivider)
                        .frame(height: 1)
                }
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .presentationDragIndicator(.visible)
        .presentationCornerRadius(30)
        .onAppear {
            CloudRelayCookieExtractor.markWebKitSessionActive()
        }
    }
}

#if canImport(WebKit) && canImport(UIKit)
private struct CloudRelayWebViewRepresentable: UIViewControllerRepresentable {
    let initialURL: URL
    let clearExistingSession: Bool
    let appLanguage: AppLanguage
    let reloadTrigger: Int
    let resetCookiesTrigger: Int
    let onStateChange: (String?, String?, Bool, Bool, String?, String?, String?) -> Void
    let onAutoCapturedSession: (String, String?, String?, String?) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(
            appLanguage: appLanguage,
            reloadTrigger: reloadTrigger,
            resetCookiesTrigger: resetCookiesTrigger
        )
    }

    func makeUIViewController(context: Context) -> CloudRelayWebAuthViewController {
        let vc = CloudRelayWebAuthViewController(
            initialURL: initialURL,
            clearExistingSession: clearExistingSession,
            appLanguage: appLanguage
        )
        vc.onStateChange = onStateChange
        vc.onAutoCapturedSession = onAutoCapturedSession
        return vc
    }

    func updateUIViewController(_ uiViewController: CloudRelayWebAuthViewController, context: Context) {
        if context.coordinator.appLanguage != appLanguage {
            context.coordinator.appLanguage = appLanguage
            uiViewController.updateAppLanguage(appLanguage)
        }
        if context.coordinator.reloadTrigger != reloadTrigger {
            context.coordinator.reloadTrigger = reloadTrigger
            uiViewController.reloadCurrentOrInitialPage()
        }
        if context.coordinator.resetCookiesTrigger != resetCookiesTrigger {
            context.coordinator.resetCookiesTrigger = resetCookiesTrigger
            uiViewController.clearCookiesAndReload()
        }
    }

    final class Coordinator {
        var appLanguage: AppLanguage
        var reloadTrigger: Int
        var resetCookiesTrigger: Int

        init(appLanguage: AppLanguage, reloadTrigger: Int, resetCookiesTrigger: Int) {
            self.appLanguage = appLanguage
            self.reloadTrigger = reloadTrigger
            self.resetCookiesTrigger = resetCookiesTrigger
        }
    }
}

@MainActor
private final class WeakRelayScriptMessageHandler: NSObject, WKScriptMessageHandler {
    weak var owner: CloudRelayWebAuthViewController?

    init(owner: CloudRelayWebAuthViewController) {
        self.owner = owner
    }

    func userContentController(
        _ userContentController: WKUserContentController,
        didReceive message: WKScriptMessage
    ) {
        if let dict = message.body as? [String: Any] {
            let kind = (dict["kind"] as? String) ?? "fallbackKey"
            let apiKey = dict["apiKey"] as? String
            let authUser = dict["authUser"] as? String
            owner?.recordInterceptedRelaySignal(kind: kind, apiKey: apiKey, authUser: authUser)
        } else if let rawKey = message.body as? String {
            owner?.recordInterceptedRelaySignal(kind: "fallbackKey", apiKey: rawKey, authUser: nil)
        }
    }
}

@MainActor
private final class CloudRelayWebAuthViewController: UIViewController, WKNavigationDelegate, WKHTTPCookieStoreObserver {
    #if canImport(os)
    private static let logger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "CloudRelaySignIn"
    )
    #endif

    private static func log(_ message: String) {
        #if canImport(os)
        logger.notice("\(message, privacy: .public)")
        #endif
    }

    private enum FallbackTimerMode {
        case none
        case loadingCeiling
        case postLoadGrace
        case domKeyVerifyGrace
        case apiKeyVerifyGrace
    }
    fileprivate static let apiKeyMessageHandlerName = "antigravityRelayApiKey"
    fileprivate static let apiKeyCaptureUserScriptSource = """
    (function() {
      var initialHost = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
      var onRelayOrigin = initialHost === 'antigravity.google.com'
        || initialHost === 'antigravity.google'
        || initialHost.endsWith('.antigravity.google.com')
        || initialHost.endsWith('.antigravity.google')
        || initialHost === '127.0.0.1'
        || initialHost === 'localhost';
      if (!onRelayOrigin) { return; }
      if (window.__agRelayApiKeyHookInstalled) { return; }
      window.__agRelayApiKeyHookInstalled = true;
      function isRelayHost() {
        var host = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
        return host === 'antigravity.google.com'
          || host === 'antigravity.google'
          || host.endsWith('.antigravity.google.com')
          || host.endsWith('.antigravity.google')
          || host === '127.0.0.1'
          || host === 'localhost';
      }
      function isApiServiceUrl(rawUrl) {
        if (!rawUrl || typeof rawUrl !== 'string') { return false; }
        var lower = rawUrl.toLowerCase();
        return lower.indexOf('/$rpc/') !== -1
          || lower.indexOf('/%24rpc/') !== -1
          || lower.indexOf('devtools_jetski_boq_api_proto') !== -1
          || lower.indexOf('apiservice/listinstances') !== -1
          || lower.indexOf('apiservice/proxycommand') !== -1
          || lower.indexOf('jetskiremoteagentproxyservice') !== -1;
      }
      function extractQueryKey(rawUrl) {
        if (!rawUrl || typeof rawUrl !== 'string') { return ''; }
        var m = rawUrl.match(/[?&]key=([A-Za-z0-9_.-]{16,128})/i);
        return m && m[1] ? m[1] : '';
      }
      function isAllowedRelayFallbackUrl(rawUrl) {
        if (!rawUrl || typeof rawUrl !== 'string') { return false; }
        var lower = rawUrl.toLowerCase();
        if (lower.indexOf('firebase') !== -1
          || lower.indexOf('fcmregistrations') !== -1
          || lower.indexOf('feedback-pa') !== -1
          || lower.indexOf('play.google.com') !== -1
          || lower.indexOf('ogs.google.com') !== -1
          || lower.indexOf('ogads-pa') !== -1
          || lower.indexOf('waa-pa') !== -1
          || lower.indexOf('people-pa') !== -1
          || lower.indexOf('accounts.google.com') !== -1
          || lower.indexOf('apis.google.com') !== -1
          || lower.indexOf('csp.withgoogle.com') !== -1) {
          return false;
        }
        try {
          var parsed = new URL(rawUrl, window.location.href);
          var host = (parsed.hostname || '').toLowerCase();
          return host === 'antigravity.google.com'
            || host === 'antigravity.google'
            || host.endsWith('.antigravity.google.com')
            || host.endsWith('.antigravity.google')
            || host === 'aicode.clients6.google.com'
            || host === 'aicode.googleapis.com'
            || host === 'staging-aicode-googleapis.sandbox.google.com'
            || host === 'autopush-aicode-googleapis.sandbox.google.com'
            || host === '127.0.0.1'
            || host === 'localhost';
        } catch (_) {
          return rawUrl.charAt(0) === '/';
        }
      }
      function postSignal(kind, apiKey, authUser) {
        if (!isRelayHost()) { return; }
        var cleanKey = (typeof apiKey === 'string') ? apiKey.trim() : '';
        var cleanUser = (typeof authUser === 'string') ? authUser.trim() : '';
        if (kind === 'apiServiceKey' || kind === 'apiServiceVerified') {
          if (cleanKey.length >= 8 && cleanKey.length <= 128) {
            window.__agApiServiceKey = cleanKey;
            window.__agCapturedRelayApiKey = cleanKey;
          }
          if (cleanUser.length > 0) {
            window.__agApiServiceAuthUser = cleanUser;
          }
        } else if (cleanKey.length >= 8 && cleanKey.length <= 128 && !window.__agApiServiceKey) {
          window.__agCapturedRelayApiKey = cleanKey;
        }
        try {
          if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.\(apiKeyMessageHandlerName)) {
            window.webkit.messageHandlers.\(apiKeyMessageHandlerName).postMessage({
              kind: kind,
              apiKey: cleanKey,
              authUser: cleanUser
            });
          }
        } catch (_) {}
      }
      function extractHeader(headers, targetLower) {
        if (!headers) { return ''; }
        try {
          if (typeof headers.get === 'function') {
            var direct = headers.get(targetLower);
            if (direct) { return String(direct); }
          }
          if (Array.isArray(headers)) {
            for (var i = 0; i < headers.length; i++) {
              var pair = headers[i];
              if (Array.isArray(pair) && pair.length >= 2 && String(pair[0]).toLowerCase() === targetLower) {
                return String(pair[1]);
              }
            }
          } else if (typeof headers === 'object') {
            var keys = Object.keys(headers);
            for (var j = 0; j < keys.length; j++) {
              if (keys[j].toLowerCase() === targetLower) {
                return String(headers[keys[j]]);
              }
            }
          }
        } catch (_) {}
        return '';
      }
      var origOpen = XMLHttpRequest.prototype.open;
      if (typeof origOpen === 'function') {
        XMLHttpRequest.prototype.open = function(method, url) {
          try {
            this.__agReqUrl = (typeof url === 'string') ? url : String(url || '');
            this.__agReqHeaders = {};
          } catch (_) {}
          return origOpen.apply(this, arguments);
        };
      }
      var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
      if (typeof origSetHeader === 'function') {
        XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
          try {
            if (typeof name === 'string') {
              var lowerName = name.toLowerCase();
              if (!this.__agReqHeaders) { this.__agReqHeaders = {}; }
              this.__agReqHeaders[lowerName] = String(value);
              if (lowerName === 'x-goog-api-key') {
                var reqUrl = this.__agReqUrl || '';
                if (isApiServiceUrl(reqUrl)) {
                  postSignal('apiServiceKey', String(value), this.__agReqHeaders['x-goog-authuser'] || '');
                } else if (isAllowedRelayFallbackUrl(reqUrl)) {
                  postSignal('fallbackKey', String(value), this.__agReqHeaders['x-goog-authuser'] || '');
                }
              }
            }
          } catch (_) {}
          return origSetHeader.apply(this, arguments);
        };
      }
      var origSend = XMLHttpRequest.prototype.send;
      if (typeof origSend === 'function') {
        XMLHttpRequest.prototype.send = function() {
          try {
            var reqUrl = this.__agReqUrl || '';
            if (isApiServiceUrl(reqUrl)) {
              var hdrs = this.__agReqHeaders || {};
              var xhrKey = hdrs['x-goog-api-key'] || extractQueryKey(reqUrl);
              if (xhrKey) {
                postSignal('apiServiceKey', xhrKey, hdrs['x-goog-authuser'] || '');
              }
              this.addEventListener('load', function() {
                if (this.status >= 200 && this.status < 300) {
                  var h = this.__agReqHeaders || {};
                  var verifiedKey = h['x-goog-api-key'] || extractQueryKey(this.__agReqUrl || '') || window.__agApiServiceKey || '';
                  postSignal('apiServiceVerified', verifiedKey, h['x-goog-authuser'] || window.__agApiServiceAuthUser || '');
                }
              });
            }
          } catch (_) {}
          return origSend.apply(this, arguments);
        };
      }
      if (typeof window.fetch === 'function') {
        var origFetch = window.fetch;
        window.fetch = function(input, init) {
          var reqUrl = '';
          var apiKey = '';
          var authUser = '';
          try {
            reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? String(input.url) : '');
            if (init && init.headers) {
              apiKey = extractHeader(init.headers, 'x-goog-api-key');
              authUser = extractHeader(init.headers, 'x-goog-authuser');
            }
            if (!apiKey && input && typeof input === 'object' && input.headers) {
              apiKey = extractHeader(input.headers, 'x-goog-api-key');
              if (!authUser) { authUser = extractHeader(input.headers, 'x-goog-authuser'); }
            }
            if (!apiKey && isApiServiceUrl(reqUrl)) {
              apiKey = extractQueryKey(reqUrl);
            }
            if (apiKey) {
              if (isApiServiceUrl(reqUrl)) {
                postSignal('apiServiceKey', apiKey, authUser);
              } else if (isAllowedRelayFallbackUrl(reqUrl)) {
                postSignal('fallbackKey', apiKey, authUser);
              }
            }
          } catch (_) {}
          var promise = origFetch.apply(this, arguments);
          if (isApiServiceUrl(reqUrl) && promise && typeof promise.then === 'function') {
            promise.then(function(resp) {
              if (resp && resp.status >= 200 && resp.status < 300) {
                postSignal('apiServiceVerified', apiKey || window.__agApiServiceKey || '', authUser || window.__agApiServiceAuthUser || '');
              }
            }, function() {});
          }
          return promise;
        };
      }
    })();
    """

    fileprivate static let apiKeyInspectScriptSource = #"""
    (function() {
      try {
        if (typeof window.__agApiServiceKey === 'string' && window.__agApiServiceKey.length >= 8) {
          return window.__agApiServiceKey;
        }
        var meta = document.querySelector('meta[name="antigravity-relay-api-key"]');
        if (meta && meta.getAttribute('content')) {
          return meta.getAttribute('content');
        }
        var keyPattern = new RegExp("^AI" + "za[0-9A-Za-z_-]{35}$");
        var wiz = window.WIZ_global_data;
        if (wiz && typeof wiz === 'object') {
          var priorityKeys = ['WIu0Nc', 'QrtxK', 'P10xbc', 'apiKey', 'api_key', 'webApiKey'];
          for (var i = 0; i < priorityKeys.length; i++) {
            var val = wiz[priorityKeys[i]];
            if (typeof val === 'string' && keyPattern.test(val.trim())) {
              return val.trim();
            }
          }
          var allKeys = Object.keys(wiz);
          for (var j = 0; j < allKeys.length; j++) {
            var wizKeyName = String(allKeys[j] || '').toLowerCase();
            if (wizKeyName.indexOf('feedback') !== -1
              || wizKeyName.indexOf('firebase') !== -1
              || wizKeyName.indexOf('analytics') !== -1
              || wizKeyName.indexOf('messaging') !== -1
              || wizKeyName.indexOf('recaptcha') !== -1
              || wizKeyName.indexOf('maps') !== -1) {
              continue;
            }
            var candidate = wiz[allKeys[j]];
            if (typeof candidate === 'string' && keyPattern.test(candidate.trim())) {
              return candidate.trim();
            }
          }
        }
        if (typeof window.__agCapturedRelayApiKey === 'string' && window.__agCapturedRelayApiKey.length >= 8) {
          return window.__agCapturedRelayApiKey;
        }
        var configServicePattern = new RegExp("ConfigService\\.API_KEY\\s*=\\s*[\"'](AI" + "za[0-9A-Za-z_-]{35})[\"']", "i");
        var inlinePattern = new RegExp("(?:x-goog-api-key|WIu0Nc|QrtxK|P10xbc|apiKey)[\"']?\\s*[:=]\\s*[\"'](AI" + "za[0-9A-Za-z_-]{35})[\"']", "i");
        var scripts = document.scripts || [];
        for (var s = 0; s < scripts.length && s < 24; s++) {
          var text = scripts[s] && scripts[s].textContent ? scripts[s].textContent : '';
          if (text.length > 0 && text.length < 250000) {
            var cm = text.match(configServicePattern);
            if (cm && cm[1]) {
              return cm[1];
            }
            var m = text.match(inlinePattern);
            if (m && m[1]) {
              var idx = m.index || 0;
              var ctx = text.slice(Math.max(0, idx - 48), Math.min(text.length, idx + m[0].length + 140)).toLowerCase();
              if (ctx.indexOf('feedback_oneplatform_api_key') === -1
                && ctx.indexOf('authdomain') === -1
                && ctx.indexOf('messagingsenderid') === -1) {
                return m[1];
              }
            }
          }
        }
      } catch (_) {}
      return '';
    })();
    """#

    private let initialURL: URL
    private let clearExistingSession: Bool
    private var appLanguage: AppLanguage
    var onStateChange: ((String?, String?, Bool, Bool, String?, String?, String?) -> Void)?
    var onAutoCapturedSession: ((String, String?, String?, String?) -> Void)?

    private var webView: WKWebView!
    private var didCompleteCapture = false
    private var isObservingCookieStore = false
    private var isObservingAppLifecycle = false
    private var isReadyForAutoCapture = false
    private var verifiedApiServiceKey: String?
    private var fallbackRelayApiKey: String?
    private var capturedApiServiceAuthUser: String?
    private var didObserveApiServiceSuccess = false
    private var lastLoadErrorSnapshot: CloudRelaySignInErrorSnapshot?
    private var lastLoadErrorText: String?
    private var autoRetryGate = CloudRelaySignInUXPolicy.AutoRetryGate()
    private var pendingAutoRetryTask: Task<Void, Never>?
    private var pendingCompletionFallbackTask: Task<Void, Never>?
    private var pendingKeyInspectRetryTask: Task<Void, Never>?
    private var pendingCookieEvaluationTask: Task<Void, Never>?
    private var pendingFallbackMode: FallbackTimerMode = .none
    #if canImport(Network)
    private var networkPathMonitor: NWPathMonitor?
    #endif

    private var bestCapturedRelayApiKey: String? {
        verifiedApiServiceKey ?? fallbackRelayApiKey
    }

    init(initialURL: URL, clearExistingSession: Bool = false, appLanguage: AppLanguage = .english) {
        self.initialURL = initialURL
        self.clearExistingSession = clearExistingSession
        self.appLanguage = appLanguage
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        let userContentController = WKUserContentController()
        userContentController.addUserScript(
            WKUserScript(
                source: Self.apiKeyCaptureUserScriptSource,
                injectionTime: .atDocumentStart,
                forMainFrameOnly: true
            )
        )
        userContentController.add(
            WeakRelayScriptMessageHandler(owner: self),
            name: Self.apiKeyMessageHandlerName
        )
        config.userContentController = userContentController

        let wv = WKWebView(frame: view.bounds, configuration: config)
        wv.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        wv.navigationDelegate = self
        wv.customUserAgent =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
        view.addSubview(wv)
        self.webView = wv

        Self.log("SignIn sheet open host=\(initialURL.host ?? "unknown") clearCookies=\(clearExistingSession)")
        if clearExistingSession {
            isReadyForAutoCapture = false
            Task { @MainActor [weak self] in
                await CloudRelayCookieExtractor.clearGoogleCookies()
                guard let self else { return }
                self.isReadyForAutoCapture = true
                self.webView.load(URLRequest(url: self.initialURL))
            }
        } else {
            isReadyForAutoCapture = true
            wv.load(URLRequest(url: initialURL))
        }
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        if !isObservingCookieStore {
            webView.configuration.websiteDataStore.httpCookieStore.add(self)
            isObservingCookieStore = true
        }
        startNetworkAndLifecycleObservers()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        stopNetworkAndLifecycleObservers()
        cancelPendingFallbackTimer()
        pendingCookieEvaluationTask?.cancel()
        pendingCookieEvaluationTask = nil
        if isObservingCookieStore {
            webView.configuration.websiteDataStore.httpCookieStore.remove(self)
            isObservingCookieStore = false
        }
    }

    func updateAppLanguage(_ newLanguage: AppLanguage) {
        guard appLanguage != newLanguage else { return }
        appLanguage = newLanguage
        if let snapshot = lastLoadErrorSnapshot {
            lastLoadErrorText = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
                error: snapshot,
                language: newLanguage
            )
            onStateChange?(
                webView?.url?.host ?? initialURL.host,
                webView?.url?.absoluteString,
                webView?.isLoading ?? false,
                false,
                bestCapturedRelayApiKey,
                lastLoadErrorText,
                nil
            )
        } else if webView != nil {
            Task { @MainActor [weak self] in
                await self?.evaluateSessionReadiness(autoFinishIfOnRelayHost: false)
            }
        }
    }

    func reloadCurrentOrInitialPage() {
        autoRetryGate.resetAfterManualActionOrSuccess()
        performReload()
    }

    private func performReload() {
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        lastLoadErrorSnapshot = nil
        lastLoadErrorText = nil
        cancelPendingFallbackTimer()
        if let current = webView?.url,
           let scheme = current.scheme?.lowercased(),
           (scheme == "https" || scheme == "http") {
            webView.load(URLRequest(url: current))
        } else {
            webView?.load(URLRequest(url: initialURL))
        }
    }

    func clearCookiesAndReload() {
        autoRetryGate.resetAfterManualActionOrSuccess()
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        lastLoadErrorSnapshot = nil
        lastLoadErrorText = nil
        didCompleteCapture = false
        verifiedApiServiceKey = nil
        fallbackRelayApiKey = nil
        capturedApiServiceAuthUser = nil
        didObserveApiServiceSuccess = false
        cancelPendingFallbackTimer()
        isReadyForAutoCapture = false
        onStateChange?(
            initialURL.host,
            initialURL.absoluteString,
            true,
            false,
            nil,
            nil,
            CloudRelaySignInUXPolicy.localizedClearingCookiesHint(language: appLanguage)
        )
        Task { @MainActor [weak self] in
            await CloudRelayCookieExtractor.clearGoogleCookies()
            guard let self else { return }
            Self.log("Cleared Google cookies for fresh sign-in")
            self.isReadyForAutoCapture = true
            self.webView.load(URLRequest(url: self.initialURL))
        }
    }

    private func startNetworkAndLifecycleObservers() {
        if !isObservingAppLifecycle {
            NotificationCenter.default.addObserver(
                self,
                selector: #selector(handleAppWillResignActive),
                name: UIApplication.willResignActiveNotification,
                object: nil
            )
            NotificationCenter.default.addObserver(
                self,
                selector: #selector(handleAppDidBecomeActive),
                name: UIApplication.didBecomeActiveNotification,
                object: nil
            )
            isObservingAppLifecycle = true
        }
        #if canImport(Network)
        if networkPathMonitor == nil {
            let monitor = NWPathMonitor()
            monitor.pathUpdateHandler = { [weak self] path in
                let isSatisfied = (path.status == .satisfied)
                let ifaceNames = path.availableInterfaces.map(\.name).sorted().joined(separator: ",")
                let signature = "\(isSatisfied):\(ifaceNames)"
                Task { @MainActor [weak self] in
                    self?.handleNetworkPathUpdate(isSatisfied: isSatisfied, signature: signature)
                }
            }
            monitor.start(queue: DispatchQueue.main)
            networkPathMonitor = monitor
        }
        #endif
    }

    private func stopNetworkAndLifecycleObservers() {
        if isObservingAppLifecycle {
            NotificationCenter.default.removeObserver(
                self,
                name: UIApplication.willResignActiveNotification,
                object: nil
            )
            NotificationCenter.default.removeObserver(
                self,
                name: UIApplication.didBecomeActiveNotification,
                object: nil
            )
            isObservingAppLifecycle = false
        }
        #if canImport(Network)
        networkPathMonitor?.cancel()
        networkPathMonitor = nil
        #endif
    }

    @objc private func handleAppWillResignActive() {
        autoRetryGate.recordAppWillResignActive()
    }

    @objc private func handleAppDidBecomeActive() {
        guard webView != nil else { return }
        if autoRetryGate.shouldAutoRetryOnDidBecomeActive(
            hasActiveError: lastLoadErrorText != nil,
            isLoading: webView.isLoading,
            didCompleteCapture: didCompleteCapture,
            isReadyForAutoCapture: isReadyForAutoCapture
        ) {
            scheduleCoalescedAutoRetry(reason: "app-active")
        }
    }

    private func handleNetworkPathUpdate(isSatisfied: Bool, signature: String) {
        guard webView != nil else { return }
        if autoRetryGate.shouldAutoRetryOnNetworkPathUpdate(
            isSatisfied: isSatisfied,
            signature: signature,
            hasActiveError: lastLoadErrorText != nil,
            isLoading: webView.isLoading,
            didCompleteCapture: didCompleteCapture,
            isReadyForAutoCapture: isReadyForAutoCapture
        ) {
            scheduleCoalescedAutoRetry(reason: "network-path-\(signature)")
        }
    }

    private func scheduleCoalescedAutoRetry(reason: String) {
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: CloudRelaySignInUXPolicy.autoRetrySettleDelayNanoseconds)
            guard let self,
                  !Task.isCancelled,
                  !self.didCompleteCapture,
                  self.isReadyForAutoCapture,
                  self.lastLoadErrorText != nil,
                  !(self.webView?.isLoading ?? false) else {
                return
            }
            self.pendingAutoRetryTask = nil
            Self.log("Auto-retrying WebView load after recovery (\(reason))")
            self.performReload()
        }
    }

    private func cancelPendingFallbackTimer() {
        pendingCompletionFallbackTask?.cancel()
        pendingCompletionFallbackTask = nil
        pendingKeyInspectRetryTask?.cancel()
        pendingKeyInspectRetryTask = nil
        pendingFallbackMode = .none
    }

    private func scheduleBoundedKeyInspectRetriesIfNeeded() {
        guard !didCompleteCapture, verifiedApiServiceKey == nil, pendingKeyInspectRetryTask == nil else {
            return
        }
        pendingKeyInspectRetryTask = Task { @MainActor [weak self] in
            for _ in 0..<CloudRelaySignInUXPolicy.maxKeyInspectRetries {
                try? await Task.sleep(nanoseconds: CloudRelaySignInUXPolicy.keyInspectRetryIntervalNanoseconds)
                guard let self, !Task.isCancelled, !self.didCompleteCapture else { return }
                if self.didObserveApiServiceSuccess || self.verifiedApiServiceKey != nil {
                    self.pendingKeyInspectRetryTask = nil
                    return
                }
                let liveHost = self.webView.url?.host?.lowercased() ?? ""
                guard RemoteHostInstance.isAntigravityRelayHost(liveHost) else {
                    self.pendingKeyInspectRetryTask = nil
                    return
                }
                _ = await self.extractWebApiKeyFromWebView()
            }
            self?.pendingKeyInspectRetryTask = nil
        }
    }

    nonisolated func cookiesDidChange(in cookieStore: WKHTTPCookieStore) {
        Task { @MainActor [weak self] in
            self?.scheduleCoalescedCookieReadinessEvaluation()
        }
    }

    private func scheduleCoalescedCookieReadinessEvaluation() {
        guard !didCompleteCapture, isReadyForAutoCapture else { return }
        pendingCookieEvaluationTask?.cancel()
        pendingCookieEvaluationTask = Task { @MainActor [weak self] in
            // Coalesce rapid bursts of Google SSO Set-Cookie writes into a single check.
            try? await Task.sleep(nanoseconds: 40_000_000)
            guard let self, !Task.isCancelled, !self.didCompleteCapture else { return }
            self.pendingCookieEvaluationTask = nil
            await self.evaluateSessionReadiness(autoFinishIfOnRelayHost: true)
        }
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        cancelPendingFallbackTimer()
        lastLoadErrorSnapshot = nil
        lastLoadErrorText = nil
        let host = webView.url?.host ?? initialURL.host
        Self.log("WebView navigation started host=\(host ?? "unknown")")
        onStateChange?(
            host,
            webView.url?.absoluteString,
            true,
            false,
            bestCapturedRelayApiKey,
            nil,
            CloudRelaySignInUXPolicy.localizedLoadingHostHint(host: host, language: appLanguage)
        )
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        autoRetryGate.resetAfterManualActionOrSuccess()
        lastLoadErrorSnapshot = nil
        lastLoadErrorText = nil
        Self.log("WebView didFinish host=\(webView.url?.host ?? "unknown")")
        Task { @MainActor [weak self] in
            guard let self else { return }
            let liveHost = self.webView.url?.host?.lowercased() ?? ""
            if RemoteHostInstance.isAntigravityRelayHost(liveHost) {
                _ = await self.extractWebApiKeyFromWebView()
            }
            await self.evaluateSessionReadiness(autoFinishIfOnRelayHost: true)
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        handleNavigationFailure(error)
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        handleNavigationFailure(error)
    }

    private func handleNavigationFailure(_ error: Error) {
        let nsError = error as NSError
        if CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(domain: nsError.domain, code: nsError.code) {
            return
        }
        cancelPendingFallbackTimer()
        pendingCookieEvaluationTask?.cancel()
        pendingCookieEvaluationTask = nil
        Self.log("WebView navigation error domain=\(nsError.domain) code=\(nsError.code) host=\(webView.url?.host ?? initialURL.host ?? "unknown")")
        let snapshot = CloudRelaySignInErrorSnapshot(
            domain: nsError.domain,
            code: nsError.code,
            rawDescription: nsError.localizedDescription
        )
        lastLoadErrorSnapshot = snapshot
        lastLoadErrorText = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
            error: snapshot,
            language: appLanguage
        )
        onStateChange?(
            webView.url?.host ?? initialURL.host,
            webView.url?.absoluteString,
            false,
            false,
            bestCapturedRelayApiKey,
            lastLoadErrorText,
            nil
        )
    }

    func recordInterceptedRelaySignal(kind: String, apiKey: String?, authUser: String?) {
        if let authUser {
            let cleanUser = authUser.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleanUser.isEmpty {
                capturedApiServiceAuthUser = cleanUser
            }
        }
        if let apiKey {
            let trimmed = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.count >= 8, trimmed.count <= 128 {
                let normalized = SAPISIDHashGenerator.extractWebApiKey(from: trimmed) ?? trimmed
                if kind == "apiServiceKey" || kind == "apiServiceVerified" {
                    verifiedApiServiceKey = normalized
                } else if fallbackRelayApiKey == nil {
                    fallbackRelayApiKey = normalized
                }
            }
        }
        Self.log(
            "Intercepted JS signal kind=\(kind) keyLen=\(bestCapturedRelayApiKey?.count ?? 0) authUser=\(capturedApiServiceAuthUser ?? "none")"
        )
        if kind == "apiServiceVerified" {
            didObserveApiServiceSuccess = true
            cancelPendingFallbackTimer()
            Task { @MainActor [weak self] in
                // Allow WKHTTPCookieStore a brief tick to flush Set-Cookie from the verified response
                try? await Task.sleep(nanoseconds: 50_000_000)
                await self?.evaluateSessionReadiness(autoFinishIfOnRelayHost: true)
            }
        } else if kind == "apiServiceKey" {
            // Wait up to 2.0s for the companion `apiServiceVerified` 2xx response before finishing
            scheduleFallbackTimer(
                mode: .apiKeyVerifyGrace,
                delayNanoseconds: CloudRelaySignInUXPolicy.apiKeyVerifyGraceNanoseconds
            )
        }
    }

    private func extractWebApiKeyFromWebView() async -> String? {
        if let existing = verifiedApiServiceKey, !existing.isEmpty {
            return existing
        }
        guard let raw = (try? await webView.evaluateJavaScript(Self.apiKeyInspectScriptSource)) as? String else {
            return fallbackRelayApiKey
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return fallbackRelayApiKey }
        let extracted = SAPISIDHashGenerator.extractWebApiKey(from: trimmed) ?? trimmed
        if fallbackRelayApiKey == nil {
            fallbackRelayApiKey = extracted
            Self.log("Extracted DOM fallback API key len=\(extracted.count)")
        }
        return verifiedApiServiceKey ?? extracted
    }

    private func completeCapture(cookieHeader: String, currentURL: URL?, reason: String) {
        guard !didCompleteCapture else { return }
        didCompleteCapture = true
        pendingAutoRetryTask?.cancel()
        pendingAutoRetryTask = nil
        cancelPendingFallbackTimer()
        let finalURLStr = currentURL?.absoluteString
        let parsed = finalURLStr.flatMap { RemoteHostInstance.parseRemoteControlTarget($0) }
        let resolvedAuthUser = capturedApiServiceAuthUser ?? parsed?.authUser
        let ckSummary = SAPISIDHashGenerator.summarizeCookieNames(cookieHeader)
        let keySource = verifiedApiServiceKey != nil ? "verified" : (fallbackRelayApiKey != nil ? "dom-fallback" : "none")
        Self.log(
            "Completing WebView capture reason=\(reason) host=\(currentURL?.host ?? "unknown") authUser=\(resolvedAuthUser ?? "auto") key=\(keySource)(\(bestCapturedRelayApiKey?.count ?? 0)) ck=\(ckSummary)"
        )
        onAutoCapturedSession?(cookieHeader, finalURLStr, resolvedAuthUser, bestCapturedRelayApiKey)
    }

    private func scheduleFallbackTimer(mode: FallbackTimerMode, delayNanoseconds: UInt64) {
        if pendingFallbackMode == mode && pendingCompletionFallbackTask != nil {
            return
        }
        cancelPendingFallbackTimer()
        pendingFallbackMode = mode
        pendingCompletionFallbackTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: delayNanoseconds)
            guard let self, !Task.isCancelled, !self.didCompleteCapture else { return }
            let liveURL = self.webView.url
            let liveHost = liveURL?.host?.lowercased() ?? ""
            guard RemoteHostInstance.isAntigravityRelayHost(liveHost) else {
                self.cancelPendingFallbackTimer()
                return
            }
            _ = await self.extractWebApiKeyFromWebView()
            guard let latestCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: liveHost) else {
                self.cancelPendingFallbackTimer()
                return
            }
            self.completeCapture(
                cookieHeader: latestCookie,
                currentURL: liveURL,
                reason: "timer-\(mode)"
            )
        }
    }

    private func evaluateSessionReadiness(autoFinishIfOnRelayHost: Bool) async {
        guard !didCompleteCapture, isReadyForAutoCapture else { return }
        let currentURL = webView.url
        let host = currentURL?.host?.lowercased() ?? ""
        let isOnAntigravityRelay = RemoteHostInstance.isAntigravityRelayHost(host)

        let targetHost = host.isEmpty ? (initialURL.host ?? "antigravity.google.com") : host
        let cookieHeader = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: targetHost)
        let hasCookies = (cookieHeader != nil)
        let hint = CloudRelaySignInUXPolicy.resolveReadinessStatusHint(
            isLoading: webView.isLoading,
            hasCookies: hasCookies,
            isOnRelayHost: isOnAntigravityRelay,
            didObserveApiServiceSuccess: didObserveApiServiceSuccess,
            loadErrorText: lastLoadErrorText,
            language: appLanguage
        )
        onStateChange?(
            currentURL?.host ?? initialURL.host,
            currentURL?.absoluteString,
            webView.isLoading,
            hasCookies,
            bestCapturedRelayApiKey,
            lastLoadErrorText,
            hint
        )

        guard autoFinishIfOnRelayHost && isOnAntigravityRelay, let cookieHeader else {
            return
        }

        // Fast verified path: antigravity.google.com itself received a 2xx ApiService RPC response.
        if didObserveApiServiceSuccess {
            completeCapture(cookieHeader: cookieHeader, currentURL: currentURL, reason: "apiServiceVerified")
            return
        }

        if verifiedApiServiceKey != nil {
            scheduleFallbackTimer(
                mode: .apiKeyVerifyGrace,
                delayNanoseconds: CloudRelaySignInUXPolicy.apiKeyVerifyGraceNanoseconds
            )
            return
        }

        if fallbackRelayApiKey == nil {
            _ = await extractWebApiKeyFromWebView()
            guard !didCompleteCapture else { return }
        }
        if fallbackRelayApiKey != nil {
            // We already have both valid Google auth cookies and a DOM-extracted Relay API key
            // (`WIZ_global_data` / `ConfigService.API_KEY`); allow a VPN-safe 3.8s grace window
            // (with bounded re-inspection retries) for the SPA to fire an `apiServiceVerified` RPC
            // before falling back to the DOM key. Fast networks still complete immediately on 2xx.
            if pendingFallbackMode != .domKeyVerifyGrace && pendingFallbackMode != .apiKeyVerifyGrace {
                scheduleFallbackTimer(
                    mode: .domKeyVerifyGrace,
                    delayNanoseconds: CloudRelaySignInUXPolicy.domKeyVerifyGraceNanoseconds
                )
            }
            scheduleBoundedKeyInspectRetriesIfNeeded()
            return
        }

        if webView.isLoading {
            // While the relay page / boq-jetski JS bundle is actively loading over VPN, keep an
            // 8s safety ceiling so slow non-critical subresources never stall sign-in capture.
            if pendingFallbackMode == .none {
                scheduleFallbackTimer(
                    mode: .loadingCeiling,
                    delayNanoseconds: CloudRelaySignInUXPolicy.loadingCeilingNanoseconds
                )
            }
        } else {
            // Page finished loading on the relay host without an API key yet: allow 4.0s (with
            // bounded DOM/JS re-inspection retries) for SPA bootstrap to fire ApiService/ListInstances.
            if pendingFallbackMode != .postLoadGrace {
                scheduleFallbackTimer(
                    mode: .postLoadGrace,
                    delayNanoseconds: CloudRelaySignInUXPolicy.postLoadGraceNanoseconds
                )
            }
            scheduleBoundedKeyInspectRetriesIfNeeded()
        }
    }
}

/// On-demand, zero-idle-memory headless `WKWebView` session renewer.
///
/// Shares `WKWebsiteDataStore.default()` (including Google's `accounts.google.com` SSO cookies) with
/// `CloudRelaySignInSheet`. When rotating cookies (`__Secure-1PSIDTS`, `SIDCC`, etc.) expire or reach
/// the 12-minute foreground keep-alive interval, it silently loads `antigravity.google.com` in a hidden
/// `1x1` offscreen `WKWebView` so Google's native `accounts.google.com/RotateCookies` flow mints fresh
/// cookies into memory & WebKit Cookie Jar, then immediately tears down the `WKWebView`.
@MainActor
public final class CloudRelayHeadlessSessionRenewer {
    public static let shared = CloudRelayHeadlessSessionRenewer()

    #if canImport(os)
    private static let logger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "CloudRelayHeadlessRenew"
    )
    #endif

    private static func log(_ message: String) {
        #if canImport(os)
        logger.notice("\(message, privacy: .public)")
        #endif
    }

    private var inFlightTask: Task<CloudRelaySilentRenewalOutcome, Never>?

    private init() {}

    public func renewSession(
        originURLString: String,
        reason: String
    ) async -> CloudRelaySilentRenewalOutcome {
        if let existing = inFlightTask {
            return await existing.value
        }
        let normalizedOrigin = SAPISIDHashGenerator.normalizeOrigin(originURLString)
        let targetURL = URL(string: "\(normalizedOrigin)/") ?? URL(string: "\(SAPISIDHashGenerator.defaultOrigin)/")!
        let task = Task<CloudRelaySilentRenewalOutcome, Never> { @MainActor in
            Self.log("Starting headless WKWebView renewal reason=\(reason) host=\(targetURL.host ?? "antigravity.google.com")")
            let runner = HeadlessWebRenewalSession(targetURL: targetURL, reason: reason)
            let outcome = await runner.run()
            Self.log(
                "Finished headless WKWebView renewal reason=\(reason) ok=\(outcome.cookieHeader != nil) interactive=\(outcome.requiresInteractiveSignIn) err=\(outcome.failureReason ?? "none")"
            )
            return outcome
        }
        inFlightTask = task
        let outcome = await task.value
        if inFlightTask == task {
            inFlightTask = nil
        }
        return outcome
    }
}

@MainActor
private final class WeakHeadlessRelayScriptHandler: NSObject, WKScriptMessageHandler {
    weak var owner: HeadlessWebRenewalSession?

    init(owner: HeadlessWebRenewalSession) {
        self.owner = owner
    }

    func userContentController(
        _ userContentController: WKUserContentController,
        didReceive message: WKScriptMessage
    ) {
        if let dict = message.body as? [String: Any] {
            let kind = (dict["kind"] as? String) ?? "fallbackKey"
            let apiKey = dict["apiKey"] as? String
            let authUser = dict["authUser"] as? String
            owner?.recordSignal(kind: kind, apiKey: apiKey, authUser: authUser)
        } else if let rawKey = message.body as? String {
            owner?.recordSignal(kind: "fallbackKey", apiKey: rawKey, authUser: nil)
        }
    }
}

@MainActor
private final class HeadlessWebRenewalSession: NSObject, WKNavigationDelegate, WKHTTPCookieStoreObserver {
    private let targetURL: URL
    private let reason: String
    private var webView: WKWebView?
    private var continuation: CheckedContinuation<CloudRelaySilentRenewalOutcome, Never>?
    private var didFinish = false
    private var isObservingCookies = false
    private var verifiedApiKey: String?
    private var fallbackApiKey: String?
    private var capturedAuthUser: String?
    private var baselineCookieHeader: String?
    private var hardTimeoutTask: Task<Void, Never>?
    private var postLoadGraceTask: Task<Void, Never>?
    private var interactiveRedirectTask: Task<Void, Never>?

    init(targetURL: URL, reason: String) {
        self.targetURL = targetURL
        self.reason = reason
    }

    func run() async -> CloudRelaySilentRenewalOutcome {
        let host = targetURL.host ?? "antigravity.google.com"
        baselineCookieHeader = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: host)
        return await withCheckedContinuation { cont in
            self.continuation = cont
            self.startWebView()
        }
    }

    private func startWebView() {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        let ucc = WKUserContentController()
        ucc.addUserScript(
            WKUserScript(
                source: CloudRelayWebAuthViewController.apiKeyCaptureUserScriptSource,
                injectionTime: .atDocumentStart,
                forMainFrameOnly: true
            )
        )
        ucc.add(
            WeakHeadlessRelayScriptHandler(owner: self),
            name: CloudRelayWebAuthViewController.apiKeyMessageHandlerName
        )
        config.userContentController = ucc

        let wv = WKWebView(frame: CGRect(x: 0, y: 0, width: 1, height: 1), configuration: config)
        wv.navigationDelegate = self
        wv.alpha = 0.0
        wv.isUserInteractionEnabled = false
        wv.isAccessibilityElement = false
        wv.accessibilityElementsHidden = true
        wv.customUserAgent = SAPISIDHashGenerator.mobileRemoteUserAgent
        if let keyWindow = activeForegroundKeyWindow() {
            keyWindow.addSubview(wv)
        }
        config.websiteDataStore.httpCookieStore.add(self)
        self.isObservingCookies = true
        self.webView = wv

        hardTimeoutTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 12_000_000_000)
            guard let self, !Task.isCancelled, !self.didFinish else { return }
            let liveHost = self.webView?.url?.host?.lowercased() ?? ""
            if RemoteHostInstance.isAntigravityRelayHost(liveHost),
               let freshCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: liveHost) {
                let apiKey = await self.resolveApiKey()
                self.finish(
                    CloudRelaySilentRenewalOutcome(
                        cookieHeader: freshCookie,
                        relayApiKey: apiKey,
                        authUser: self.capturedAuthUser,
                        requiresInteractiveSignIn: false,
                        earliestCookieExpiresAtEpochMs: CloudRelayLiveCookieCache.shared.currentEarliestExpiryEpochMs()
                    )
                )
            } else if Self.isInteractiveGoogleSignInURL(self.webView?.url) {
                self.finish(
                    CloudRelaySilentRenewalOutcome(
                        requiresInteractiveSignIn: true,
                        failureReason: "interactive-signin-timeout"
                    )
                )
            } else {
                self.finish(
                    CloudRelaySilentRenewalOutcome(
                        requiresInteractiveSignIn: false,
                        failureReason: "timeout"
                    )
                )
            }
        }

        wv.load(URLRequest(url: targetURL))
    }

    private func activeForegroundKeyWindow() -> UIWindow? {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene,
                  windowScene.activationState == .foregroundActive || windowScene.activationState == .foregroundInactive else {
                continue
            }
            if let key = windowScene.windows.first(where: \.isKeyWindow) {
                return key
            }
            if let first = windowScene.windows.first {
                return first
            }
        }
        return nil
    }

    func recordSignal(kind: String, apiKey: String?, authUser: String?) {
        guard !didFinish else { return }
        if let authUser {
            let clean = authUser.trimmingCharacters(in: .whitespacesAndNewlines)
            if !clean.isEmpty {
                capturedAuthUser = clean
            }
        }
        if let apiKey {
            let trimmed = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.count >= 8, trimmed.count <= 128 {
                let normalized = SAPISIDHashGenerator.extractWebApiKey(from: trimmed) ?? trimmed
                if kind == "apiServiceKey" || kind == "apiServiceVerified" {
                    verifiedApiKey = normalized
                } else if fallbackApiKey == nil {
                    fallbackApiKey = normalized
                }
            }
        }
        if kind == "apiServiceVerified" {
            postLoadGraceTask?.cancel()
            interactiveRedirectTask?.cancel()
            Task { @MainActor [weak self] in
                // Allow WKHTTPCookieStore a brief tick to commit Set-Cookie from the verified 2xx RPC.
                try? await Task.sleep(nanoseconds: 150_000_000)
                guard let self, !self.didFinish else { return }
                let host = self.webView?.url?.host ?? self.targetURL.host ?? "antigravity.google.com"
                if let freshCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: host) {
                    let parsed = self.webView?.url.flatMap { RemoteHostInstance.parseRemoteControlTarget($0.absoluteString) }
                    self.finish(
                        CloudRelaySilentRenewalOutcome(
                            cookieHeader: freshCookie,
                            relayApiKey: self.verifiedApiKey ?? self.fallbackApiKey,
                            authUser: self.capturedAuthUser ?? parsed?.authUser,
                            requiresInteractiveSignIn: false,
                            earliestCookieExpiresAtEpochMs: CloudRelayLiveCookieCache.shared.currentEarliestExpiryEpochMs()
                        )
                    )
                }
            }
        }
    }

    nonisolated func cookiesDidChange(in cookieStore: WKHTTPCookieStore) {
        Task { @MainActor [weak self] in
            guard let self, !self.didFinish else { return }
            let liveHost = self.webView?.url?.host?.lowercased() ?? ""
            guard RemoteHostInstance.isAntigravityRelayHost(liveHost) else { return }
            if let updated = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: liveHost),
               updated != self.baselineCookieHeader {
                // Cookies rotated while on relay host — allow a short 400ms coalesce for companion Set-Cookie headers.
                self.schedulePostLoadGrace(delayNanoseconds: 400_000_000)
            }
        }
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        guard !didFinish else { return }
        let host = webView.url?.host?.lowercased() ?? ""
        if RemoteHostInstance.isAntigravityRelayHost(host) {
            interactiveRedirectTask?.cancel()
            interactiveRedirectTask = nil
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        guard !didFinish else { return }
        let currentURL = webView.url
        let host = currentURL?.host?.lowercased() ?? ""
        if RemoteHostInstance.isAntigravityRelayHost(host) {
            interactiveRedirectTask?.cancel()
            interactiveRedirectTask = nil
            // Allow up to 3.5s for Google's SPA / RotateCookiesPage iframe to refresh __Secure-1PSIDTS
            // and fire a verified 2xx ApiService RPC.
            schedulePostLoadGrace(delayNanoseconds: 3_500_000_000)
        } else if Self.isInteractiveGoogleSignInURL(currentURL) {
            postLoadGraceTask?.cancel()
            postLoadGraceTask = nil
            // Give passive Google redirects (CheckCookie / PassiveLogin) 1.8s to bounce back to
            // antigravity.google.com before concluding interactive sign-in is truly required.
            interactiveRedirectTask?.cancel()
            interactiveRedirectTask = Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: 1_800_000_000)
                guard let self, !Task.isCancelled, !self.didFinish else { return }
                let settledHost = self.webView?.url?.host?.lowercased() ?? ""
                if !RemoteHostInstance.isAntigravityRelayHost(settledHost) {
                    self.finish(
                        CloudRelaySilentRenewalOutcome(
                            requiresInteractiveSignIn: true,
                            failureReason: "interactive-signin-required"
                        )
                    )
                }
            }
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        handleFailure(error)
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        handleFailure(error)
    }

    private func handleFailure(_ error: Error) {
        guard !didFinish else { return }
        let nsError = error as NSError
        if CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(domain: nsError.domain, code: nsError.code) {
            return
        }
        finish(
            CloudRelaySilentRenewalOutcome(
                requiresInteractiveSignIn: false,
                failureReason: "nav-error-\(nsError.code)"
            )
        )
    }

    private func schedulePostLoadGrace(delayNanoseconds: UInt64) {
        postLoadGraceTask?.cancel()
        postLoadGraceTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: delayNanoseconds)
            guard let self, !Task.isCancelled, !self.didFinish else { return }
            let liveURL = self.webView?.url
            let liveHost = liveURL?.host?.lowercased() ?? ""
            guard RemoteHostInstance.isAntigravityRelayHost(liveHost) else { return }
            let apiKey = await self.resolveApiKey()
            if let freshCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(forHost: liveHost) {
                let parsed = liveURL.flatMap { RemoteHostInstance.parseRemoteControlTarget($0.absoluteString) }
                self.finish(
                    CloudRelaySilentRenewalOutcome(
                        cookieHeader: freshCookie,
                        relayApiKey: apiKey,
                        authUser: self.capturedAuthUser ?? parsed?.authUser,
                        requiresInteractiveSignIn: false,
                        earliestCookieExpiresAtEpochMs: CloudRelayLiveCookieCache.shared.currentEarliestExpiryEpochMs()
                    )
                )
            } else {
                self.finish(
                    CloudRelaySilentRenewalOutcome(
                        requiresInteractiveSignIn: true,
                        failureReason: "no-cookies-after-load"
                    )
                )
            }
        }
    }

    private func resolveApiKey() async -> String? {
        if let verifiedApiKey, !verifiedApiKey.isEmpty {
            return verifiedApiKey
        }
        guard let wv = webView,
              let raw = (try? await wv.evaluateJavaScript(CloudRelayWebAuthViewController.apiKeyInspectScriptSource)) as? String else {
            return fallbackApiKey
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return fallbackApiKey }
        return SAPISIDHashGenerator.extractWebApiKey(from: trimmed) ?? fallbackApiKey
    }

    private static func isInteractiveGoogleSignInURL(_ url: URL?) -> Bool {
        guard let url, let host = url.host?.lowercased() else { return false }
        guard host == "accounts.google.com" || host.hasSuffix(".accounts.google.com") else {
            return false
        }
        let path = url.path.lowercased()
        // Passive cookie bounces (`CheckCookie`, `RotateCookiesPage`) are not interactive login prompts.
        if path.contains("checkcookie") || path.contains("rotatecookies") {
            return false
        }
        return true
    }

    private func finish(_ outcome: CloudRelaySilentRenewalOutcome) {
        guard !didFinish else { return }
        didFinish = true
        hardTimeoutTask?.cancel()
        hardTimeoutTask = nil
        postLoadGraceTask?.cancel()
        postLoadGraceTask = nil
        interactiveRedirectTask?.cancel()
        interactiveRedirectTask = nil
        if let wv = webView {
            if isObservingCookies {
                wv.configuration.websiteDataStore.httpCookieStore.remove(self)
                isObservingCookies = false
            }
            wv.configuration.userContentController.removeScriptMessageHandler(
                forName: CloudRelayWebAuthViewController.apiKeyMessageHandlerName
            )
            wv.navigationDelegate = nil
            wv.stopLoading()
            wv.removeFromSuperview()
            webView = nil
        }
        let cont = continuation
        continuation = nil
        cont?.resume(returning: outcome)
    }
}
#else
@MainActor
public final class CloudRelayHeadlessSessionRenewer {
    public static let shared = CloudRelayHeadlessSessionRenewer()
    private init() {}
    public func renewSession(originURLString: String, reason: String) async -> CloudRelaySilentRenewalOutcome {
        CloudRelaySilentRenewalOutcome(requiresInteractiveSignIn: false, failureReason: "webkit-unavailable")
    }
}
#endif
