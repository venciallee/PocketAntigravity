import Foundation
import AntigravityData
#if canImport(Security)
import Security
#endif
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared

/// Bridges KMP `SyncSecretStore` directly to iOS Hardware Keychain (`Security.framework`),
/// sharing the exact service & account namespace with `AntigravityData.KeychainStore`.
final class KmpKeychainSecretStore: NSObject, AntigravityShared.SyncSecretStore, @unchecked Sendable {
    private static let serviceIdentifier = AntigravityData.KeychainStore.serviceIdentifier
    private static let legacyServiceIdentifier = AntigravityData.KeychainStore.legacyServiceIdentifier
    private static let activeCredentialsAccount = "active_backend_credentials_v2"
    private let lock = NSLock()
    private var memoryFallback: [String: String] = [:]

    func storeSecretSync(value: String, key: String) {
        lock.lock()
        memoryFallback[key] = value
        lock.unlock()

        #if canImport(Security)
        guard let secretData = value.data(using: .utf8) else { return }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.serviceIdentifier,
            kSecAttrAccount as String: key
        ]
        SecItemDelete(query as CFDictionary)
        var attributes = query
        attributes[kSecValueData as String] = secretData
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        _ = SecItemAdd(attributes as CFDictionary, nil)
        #endif
    }

    func readSecretSync(key: String) -> String? {
        #if canImport(Security)
        for service in [Self.serviceIdentifier, Self.legacyServiceIdentifier] {
            let query: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: service,
                kSecAttrAccount as String: key,
                kSecReturnData as String: true,
                kSecMatchLimit as String: kSecMatchLimitOne
            ]
            var result: AnyObject?
            let status = SecItemCopyMatching(query as CFDictionary, &result)
            if status == errSecSuccess,
               let data = result as? Data,
               let decoded = String(data: data, encoding: .utf8) {
                return decoded
            }
        }
        #endif
        lock.lock()
        defer { lock.unlock() }
        return memoryFallback[key]
    }

    func removeSecretSync(key: String) {
        lock.lock()
        memoryFallback.removeValue(forKey: key)
        lock.unlock()

        #if canImport(Security)
        for service in [Self.serviceIdentifier, Self.legacyServiceIdentifier] {
            let query: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: service,
                kSecAttrAccount as String: key
            ]
            SecItemDelete(query as CFDictionary)
        }
        #endif
    }

    func saveCredentialsSync(credentials: AntigravityShared.SavedBackendCredentials) {
        let swiftCreds = KmpModelConverters.toSwiftCredentials(credentials)
            .sanitizedForCloudRelayStorage(stripSessionCookie: true)
        guard let encoded = try? JSONEncoder().encode(swiftCreds),
              let json = String(data: encoded, encoding: .utf8) else { return }
        storeSecretSync(value: json, key: Self.activeCredentialsAccount)
    }

    func loadCredentialsSync() -> AntigravityShared.SavedBackendCredentials? {
        guard let json = readSecretSync(key: Self.activeCredentialsAccount),
              let data = json.data(using: .utf8),
              var swiftCreds = try? JSONDecoder().decode(AntigravityData.SavedBackendCredentials.self, from: data) else {
            return nil
        }
        if swiftCreds.channel == .cloudRelay {
            // Preserve any legacy cookie transiently so restoreSavedSessionInternal can migrate once
            // if WebKit is empty, then immediately strip it from Keychain on save.
            swiftCreds = swiftCreds.sanitizedForCloudRelayStorage(stripSessionCookie: false)
        }
        return KmpModelConverters.toKmpCredentials(swiftCreds)
    }

    func clearCredentialsSync() {
        removeSecretSync(key: Self.activeCredentialsAccount)
    }
}

/// Bridges `WKWebsiteDataStore.default().httpCookieStore` (`CloudRelayCookieExtractor`) to KMP's
/// non-blocking `SyncLiveCookieProvider` so `AntigravityKmpRpcClient` propagates rolling `Set-Cookie`
/// rotations (`SIDCC`, `__Secure-1PSIDTS`) and clears WebKit cookies on sign-out.
final class KmpWebKitCookieProvider: NSObject, AntigravityShared.SyncLiveCookieProvider, @unchecked Sendable {
    func readCookieHeaderSync(targetOrigin: String) -> String? {
        CloudRelayLiveCookieCache.shared.currentHeader()
    }

    func earliestAuthCookieExpiryEpochMsSync(targetOrigin: String) -> KotlinLong? {
        CloudRelayLiveCookieCache.shared.currentEarliestExpiryEpochMs().map { KotlinLong(value: $0) }
    }

    func applySetCookieHeadersSync(originUrl: String, setCookieHeaders: [String]) {
        guard !setCookieHeaders.isEmpty else { return }
        CloudRelayLiveCookieCache.shared.applySetCookies(setCookieHeaders)
        Task { @MainActor in
            await CloudRelayCookieExtractor.applySetCookieHeaders(
                originURLString: originUrl,
                setCookieHeaders: setCookieHeaders
            )
        }
    }

    func clearCookiesSync() {
        CloudRelayLiveCookieCache.shared.clear()
        Task { @MainActor in
            await CloudRelayCookieExtractor.clearGoogleCookies()
        }
    }

    func renewSessionSilentlyAsync(
        originUrl: String,
        reason: String,
        completion: @escaping (AntigravityShared.SilentCookieRenewalResult?) -> Void
    ) {
        let callbackBox = UncheckedCallbackBox(completion)
        Task { @MainActor in
            let outcome = await CloudRelayHeadlessSessionRenewer.shared.renewSession(
                originURLString: originUrl,
                reason: reason
            )
            let kmpResult = KmpBridgeHelpers.shared.makeSilentCookieRenewalResult(
                cookieHeader: outcome.cookieHeader,
                relayApiKey: outcome.relayApiKey,
                authUser: outcome.authUser,
                requiresInteractiveSignIn: outcome.requiresInteractiveSignIn,
                failureReason: outcome.failureReason,
                earliestCookieExpiresAtEpochMs: outcome.earliestCookieExpiresAtEpochMs.map { KotlinLong(value: $0) }
            )
            callbackBox.invoke(kmpResult)
        }
    }
}

/// Bridges iOS `NWPathMonitor` (`AntigravityData.NetworkPathObserver`) to KMP `NetworkReachabilityMonitoring`.
final class KmpNetworkPathMonitorAdapter: NSObject, AntigravityShared.NetworkReachabilityMonitoring, @unchecked Sendable {
    private let observer = AntigravityData.NetworkPathObserver()

    func start(onChange: @escaping (AntigravityShared.NetworkReachabilityStatus) -> Void) {
        let callbackBox = UncheckedCallbackBox(onChange)
        observer.start { status in
            switch status {
            case .satisfied(let fingerprint, let isExpensive, let isConstrained):
                callbackBox.invoke(
                    KmpBridgeHelpers.shared.networkSatisfied(
                        interfaceFingerprint: fingerprint,
                        isExpensive: isExpensive,
                        isConstrained: isConstrained
                    )
                )
            case .unsatisfied:
                callbackBox.invoke(KmpBridgeHelpers.shared.networkUnsatisfied())
            }
        }
    }

    func stop() {
        observer.stop()
    }
}

private final class UncheckedCallbackBox<T>: @unchecked Sendable {
    private let closure: (T) -> Void
    init(_ closure: @escaping (T) -> Void) {
        self.closure = closure
    }
    func invoke(_ value: T) {
        closure(value)
    }
}

/// Bridges `ProcessInfo.processInfo.isLowPowerModeEnabled` to KMP `PowerStateProviding`.
final class KmpPowerStateAdapter: NSObject, AntigravityShared.PowerStateProviding, @unchecked Sendable {
    var isLowPowerModeEnabled: Bool {
        #if os(iOS) || os(macOS)
        return ProcessInfo.processInfo.isLowPowerModeEnabled
        #else
        return false
        #endif
    }
}

/// Bridges `UserDefaults.standard` to KMP `KeyValuePreferencesStore`.
final class KmpUserDefaultsPreferencesAdapter: NSObject, AntigravityShared.KeyValuePreferencesStore, @unchecked Sendable {
    func getString(key: String) -> String? {
        UserDefaults.standard.string(forKey: key)
    }

    func putString(key: String, value: String?) {
        if let value {
            UserDefaults.standard.set(value, forKey: key)
        } else {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }
}

/// Bridges atomic UTF-8 file persistence in Application Support (`AntigravityProjections/kmp_storage`)
/// into KMP `SyncFileBlobStore` so KMP's Durable Outbox (`kmp_pending_outbox.json`), failed-send
/// records (`kmp_failed_sends.json`), and local draft steps survive iOS background kills and restarts.
final class KmpDiskFileBlobStore: NSObject, AntigravityShared.SyncFileBlobStore, @unchecked Sendable {
    private let lock = NSLock()
    private let directory: URL
    private var didEnsureDirectory = false

    override init() {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSTemporaryDirectory())
        self.directory = base
            .appendingPathComponent("AntigravityProjections", isDirectory: true)
            .appendingPathComponent("kmp_storage", isDirectory: true)
        super.init()
    }

    private func ensureDirectoryLocked() {
        guard !didEnsureDirectory else { return }
        didEnsureDirectory = true
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var mutableDir = directory
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? mutableDir.setResourceValues(values)
    }

    private func fileURL(for name: String) -> URL {
        let safe = name
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
            .replacingOccurrences(of: "..", with: "_")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return directory.appendingPathComponent(safe.isEmpty ? "unnamed.json" : safe)
    }

    func readTextSync(name: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        let url = fileURL(for: name)
        guard let data = try? Data(contentsOf: url) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func writeTextSync(name: String, content: String) {
        lock.lock()
        defer { lock.unlock() }
        ensureDirectoryLocked()
        let url = fileURL(for: name)
        if let data = content.data(using: .utf8) {
            try? data.write(to: url, options: .atomic)
        }
    }

    func deleteSync(name: String) {
        lock.lock()
        defer { lock.unlock() }
        let url = fileURL(for: name)
        try? FileManager.default.removeItem(at: url)
    }

    func clearAllSync() {
        lock.lock()
        defer { lock.unlock() }
        let fm = FileManager.default
        if let contents = try? fm.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil) {
            for url in contents {
                try? fm.removeItem(at: url)
            }
        }
    }
}
#endif
