import Foundation

/// Queued command submitted by a Live Activity `AppIntent` (Approve / Deny / Stop)
/// when direct background RPC dispatch requires main-app reconciliation.
public struct PendingLiveActivityAction: Codable, Sendable, Equatable, Identifiable {
    public enum ActionKind: String, Codable, Sendable {
        case approveWithFaceID
        case deny
        case stopTurn
    }

    public var id: String
    public var cascadeId: String
    public var stepIndex: Int
    public var kind: ActionKind
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString,
        cascadeId: String,
        stepIndex: Int = 0,
        kind: ActionKind,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.kind = kind
        self.createdAt = createdAt
    }
}

/// Payload persisted by `PocketAGYShare` Extension and consumed by `AntigravityApp` via `pocketagy://share/<id>`.
public struct PendingSharePayload: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var text: String
    public var urlString: String?
    public var fileName: String?
    public var createdAt: Date

    public init(
        id: String = UUID().uuidString.lowercased(),
        text: String,
        urlString: String? = nil,
        fileName: String? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.text = text
        self.urlString = urlString
        self.fileName = fileName
        self.createdAt = createdAt
    }
}

/// Credential-free shared queue bridging `PocketAGYLiveActivity`, `PocketAGYShare`, and the main app.
/// Uses the App Group suite when provisioned and gracefully falls back to a local file store in tests/simulator.
public actor SharedAppGroupBridge {
    public static let shared = SharedAppGroupBridge()
    public static let appGroupSuiteName = "group.com.thousandtimes.pocketagy.shared"

    private static let actionsKey = "antigravity.pending_live_activity_actions.v1"
    private static let sharesKey = "antigravity.pending_share_payloads.v1"

    private let storageDirectory: URL
    private let suiteName: String
    private let shouldReadAppGroupDefaults: Bool
    private var didEnsureStorageDirectory: Bool = false

    public init(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil
    ) {
        self.suiteName = suiteName
        if let storageDirectory {
            self.storageDirectory = storageDirectory
            self.shouldReadAppGroupDefaults = (suiteName != Self.appGroupSuiteName)
        } else if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            self.storageDirectory = groupURL.appendingPathComponent("SharedBridge", isDirectory: true)
            self.shouldReadAppGroupDefaults = true
        } else {
            let fallback = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            self.storageDirectory = fallback.appendingPathComponent("AntigravitySharedBridge", isDirectory: true)
            self.shouldReadAppGroupDefaults = false
        }
    }

    private func ensureStorageDirectory() {
        guard !didEnsureStorageDirectory else { return }
        didEnsureStorageDirectory = true
        try? FileManager.default.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
    }

    private func fileURL(for key: String) -> URL {
        storageDirectory.appendingPathComponent("\(key).json")
    }

    private func loadArray<T: Decodable>(key: String, as type: [T].Type) -> [T] {
        let url = fileURL(for: key)
        if let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode(type, from: data) {
            return decoded
        }
        if shouldReadAppGroupDefaults,
           let defaults = UserDefaults(suiteName: suiteName),
           let data = defaults.data(forKey: key),
           let decoded = try? JSONDecoder().decode(type, from: data) {
            return decoded
        }
        return []
    }

    private func saveArray<T: Encodable>(_ items: [T], key: String) {
        guard let data = try? JSONEncoder().encode(items) else { return }
        ensureStorageDirectory()
        let url = fileURL(for: key)
        try? data.write(to: url, options: .atomic)
        if shouldReadAppGroupDefaults, let defaults = UserDefaults(suiteName: suiteName) {
            defaults.set(data, forKey: key)
        }
    }

    public func enqueueLiveActivityAction(_ action: PendingLiveActivityAction) {
        var existing = loadArray(key: Self.actionsKey, as: [PendingLiveActivityAction].self)
        if !existing.contains(where: { $0.id == action.id }) {
            existing.append(action)
            saveArray(existing, key: Self.actionsKey)
        }
    }

    public func drainLiveActivityActions() -> [PendingLiveActivityAction] {
        let existing = loadArray(key: Self.actionsKey, as: [PendingLiveActivityAction].self)
        if !existing.isEmpty {
            saveArray([PendingLiveActivityAction](), key: Self.actionsKey)
        }
        return existing
    }

    public func saveSharePayload(_ payload: PendingSharePayload) {
        var existing = loadArray(key: Self.sharesKey, as: [PendingSharePayload].self)
        existing.removeAll { $0.id == payload.id }
        existing.append(payload)
        saveArray(existing, key: Self.sharesKey)
    }

    public func consumeSharePayload(id: String? = nil) -> PendingSharePayload? {
        var existing = loadArray(key: Self.sharesKey, as: [PendingSharePayload].self)
        guard !existing.isEmpty else { return nil }
        let chosen: PendingSharePayload?
        if let id, !id.isEmpty, let idx = existing.firstIndex(where: { $0.id == id }) {
            chosen = existing.remove(at: idx)
        } else {
            chosen = existing.removeLast()
        }
        saveArray(existing, key: Self.sharesKey)
        return chosen
    }
}

/// Synchronous, credential-free snapshot mirror shared between `PocketAGYWatch` and `PocketAGYWatchWidgets`
/// complications / Smart Stack cards. Uses the App Group suite when provisioned and gracefully falls back
/// to `UserDefaults.standard` + local cache file in unprovisioned personal-team or simulator builds.
public enum WatchComplicationSnapshotStore {
    public static let snapshotDefaultsKey = "pocketagy.watch.complication_snapshot.v1"

    public static func save(
        _ snapshot: WatchCompanionSnapshot,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        guard let data = WatchConnectivityCodec.encodeSnapshot(snapshot) else { return }
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotDefaultsKey).json")
            try? data.write(to: fileURL, options: .atomic)
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(data, forKey: snapshotDefaultsKey)
        }
        UserDefaults.standard.set(data, forKey: snapshotDefaultsKey)
    }

    public static func load(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> WatchCompanionSnapshot? {
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotDefaultsKey).json")
            if let data = try? Data(contentsOf: fileURL),
               let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
                return decoded
            }
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let data = suiteDefaults.data(forKey: snapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        if let data = UserDefaults.standard.data(forKey: snapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        return nil
    }
}

/// Lightweight cross-process language mirror shared between the main app, Live Activity widget
/// extension, and Watch complications so system surfaces follow the user's in-app language setting
/// instead of diverging onto the device's OS locale.
public enum SharedAppGroupLanguageStore {
    public static let languageDefaultsKey = "antigravity.shared.app_language.v1"

    public static func save(
        _ language: AppLanguage,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        let raw = language.rawValue
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(raw, forKey: languageDefaultsKey)
        }
        UserDefaults.standard.set(raw, forKey: languageDefaultsKey)
    }

    public static func loadLanguageTag(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> String? {
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let raw = suiteDefaults.string(forKey: languageDefaultsKey) {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return trimmed
            }
        }
        if let raw = UserDefaults.standard.string(forKey: languageDefaultsKey) {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return trimmed
            }
        }
        return nil
    }

    public static func resolveIsChinese(
        explicitLanguageTag: String? = nil,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        systemPreferredLanguages: [String] = Locale.preferredLanguages
    ) -> Bool {
        if let explicit = explicitLanguageTag?.trimmingCharacters(in: .whitespacesAndNewlines),
           !explicit.isEmpty {
            return AppLanguage.fromTag(explicit).isChinese
        }
        if let stored = loadLanguageTag(suiteName: suiteName) {
            return AppLanguage.fromTag(stored).isChinese
        }
        return systemPreferredLanguages.first?.lowercased().hasPrefix("zh") == true
    }
}
