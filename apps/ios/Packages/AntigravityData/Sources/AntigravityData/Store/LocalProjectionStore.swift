import Foundation

/// Durable outbox entry persisted before network dispatch so user turns and approvals
/// survive network transitions or backgrounding.
public struct OutboxEntry: Codable, Sendable, Equatable, Identifiable {
    public enum PayloadKind: String, Codable, Sendable {
        case userMessage
        case interactionApproval
        case planComments
        case diffComments
        case automationTrigger
    }

    public var id: UUID
    public var cascadeId: String
    public var kind: PayloadKind
    public var messageText: String?
    public var createdAt: Date
    public var attachments: [ComposerAttachmentChip]
    public var workspaceUri: String?
    public var isCloud: Bool?
    public var cloudProjectId: String?
    public var localProjectId: String?
    public var permissionPresetRaw: String?
    public var instanceUuidOverride: String?
    public var isOptimisticDraft: Bool
    public var deliveryStrategy: MessageDeliveryStrategy
    public var stepIndex: Int?
    public var retryCount: Int
    public var nextRetryAt: Date?
    public var lastErrorMessage: String?
    public var clientMessageId: String?
    public var baselineMaxStepIndex: Int?
    public var wasDispatchedOnline: Bool

    public init(
        id: UUID = UUID(),
        cascadeId: String,
        kind: PayloadKind,
        messageText: String? = nil,
        createdAt: Date = Date(),
        attachments: [ComposerAttachmentChip] = [],
        workspaceUri: String? = nil,
        isCloud: Bool? = nil,
        cloudProjectId: String? = nil,
        localProjectId: String? = nil,
        permissionPresetRaw: String? = nil,
        instanceUuidOverride: String? = nil,
        isOptimisticDraft: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        stepIndex: Int? = nil,
        retryCount: Int = 0,
        nextRetryAt: Date? = nil,
        lastErrorMessage: String? = nil,
        clientMessageId: String? = nil,
        baselineMaxStepIndex: Int? = nil,
        wasDispatchedOnline: Bool = false
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.kind = kind
        self.messageText = messageText
        self.createdAt = createdAt
        self.attachments = attachments
        self.workspaceUri = workspaceUri
        self.isCloud = isCloud
        self.cloudProjectId = cloudProjectId
        self.localProjectId = localProjectId
        self.permissionPresetRaw = permissionPresetRaw
        self.instanceUuidOverride = instanceUuidOverride
        self.isOptimisticDraft = isOptimisticDraft
        self.deliveryStrategy = deliveryStrategy
        self.stepIndex = stepIndex
        self.retryCount = retryCount
        self.nextRetryAt = nextRetryAt
        self.lastErrorMessage = lastErrorMessage
        self.clientMessageId = clientMessageId
        self.baselineMaxStepIndex = baselineMaxStepIndex
        self.wasDispatchedOnline = wasDispatchedOnline
    }

    private enum CodingKeys: String, CodingKey {
        case id, cascadeId, kind, messageText, createdAt
        case attachments, workspaceUri, isCloud, cloudProjectId, localProjectId
        case permissionPresetRaw, instanceUuidOverride, isOptimisticDraft, deliveryStrategy
        case stepIndex, retryCount, nextRetryAt, lastErrorMessage
        case clientMessageId, baselineMaxStepIndex, wasDispatchedOnline
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decode(UUID.self, forKey: .id)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.kind = try c.decode(PayloadKind.self, forKey: .kind)
        self.messageText = try c.decodeIfPresent(String.self, forKey: .messageText)
        self.createdAt = try c.decode(Date.self, forKey: .createdAt)
        self.attachments = try c.decodeIfPresent([ComposerAttachmentChip].self, forKey: .attachments) ?? []
        self.workspaceUri = try c.decodeIfPresent(String.self, forKey: .workspaceUri)
        self.isCloud = try c.decodeIfPresent(Bool.self, forKey: .isCloud)
        self.cloudProjectId = try c.decodeIfPresent(String.self, forKey: .cloudProjectId)
        self.localProjectId = try c.decodeIfPresent(String.self, forKey: .localProjectId)
        self.permissionPresetRaw = try c.decodeIfPresent(String.self, forKey: .permissionPresetRaw)
        self.instanceUuidOverride = try c.decodeIfPresent(String.self, forKey: .instanceUuidOverride)
        self.isOptimisticDraft = try c.decodeIfPresent(Bool.self, forKey: .isOptimisticDraft) ?? false
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.stepIndex = try c.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.retryCount = try c.decodeIfPresent(Int.self, forKey: .retryCount) ?? 0
        self.nextRetryAt = try c.decodeIfPresent(Date.self, forKey: .nextRetryAt)
        self.lastErrorMessage = try c.decodeIfPresent(String.self, forKey: .lastErrorMessage)
        self.clientMessageId = try c.decodeIfPresent(String.self, forKey: .clientMessageId)
        self.baselineMaxStepIndex = try c.decodeIfPresent(Int.self, forKey: .baselineMaxStepIndex)
        self.wasDispatchedOnline = try c.decodeIfPresent(Bool.self, forKey: .wasDispatchedOnline) ?? (self.retryCount > 0)
    }
}

/// Persisted record of a user message whose send failed (either immediately or after exhausting
/// exponential-backoff auto-retries), surviving app restarts so the drawer red dot and inline
/// Retry / Delete controls remain intact until the user resolves it.
public struct PersistedFailedSendRecord: Codable, Sendable, Equatable {
    public let cascadeId: String
    public let stepIndex: Int
    public let message: String
    public let attachments: [ComposerAttachmentChip]
    public let deliveryStrategy: MessageDeliveryStrategy
    public let errorMessage: String
    public let attemptCount: Int
    public let failedAt: Date
    public let clientMessageId: String?

    public init(
        cascadeId: String,
        stepIndex: Int,
        message: String,
        attachments: [ComposerAttachmentChip] = [],
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        errorMessage: String = "Failed to send message",
        attemptCount: Int = 0,
        failedAt: Date = Date(),
        clientMessageId: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.message = message
        self.attachments = attachments
        self.deliveryStrategy = deliveryStrategy
        self.errorMessage = errorMessage
        self.attemptCount = attemptCount
        self.failedAt = failedAt
        self.clientMessageId = clientMessageId
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId, stepIndex, message, attachments, deliveryStrategy
        case errorMessage, attemptCount, failedAt, clientMessageId
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.stepIndex = try c.decode(Int.self, forKey: .stepIndex)
        self.message = try c.decode(String.self, forKey: .message)
        self.attachments = try c.decodeIfPresent([ComposerAttachmentChip].self, forKey: .attachments) ?? []
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.errorMessage = try c.decodeIfPresent(String.self, forKey: .errorMessage) ?? "Failed to send message"
        self.attemptCount = try c.decodeIfPresent(Int.self, forKey: .attemptCount) ?? 0
        self.failedAt = try c.decodeIfPresent(Date.self, forKey: .failedAt) ?? Date()
        self.clientMessageId = try c.decodeIfPresent(String.self, forKey: .clientMessageId)
    }
}

/// Per-host cached projection shard persisted under `AntigravityProjections/hosts/host_<key>.json`
/// so refreshing online Macs never overwrites or discards offline Macs' cached conversation lists or projects.
public struct HostProjectionSnapshot: Codable, Sendable, Equatable {
    public var hostKey: String
    public var instanceId: String?
    public var hostname: String
    public var isCloud: Bool
    public var summaries: [CascadeSummary]
    public var projects: [ProjectWorkspace]
    public var updatedAt: Date

    public init(
        hostKey: String,
        instanceId: String? = nil,
        hostname: String,
        isCloud: Bool = false,
        summaries: [CascadeSummary] = [],
        projects: [ProjectWorkspace] = [],
        updatedAt: Date = Date()
    ) {
        self.hostKey = hostKey
        self.instanceId = instanceId
        self.hostname = hostname
        self.isCloud = isCloud
        self.summaries = summaries
        self.projects = projects
        self.updatedAt = updatedAt
    }
}

/// Manages local display projections for `<10ms` instant cold start and offline browsing,
/// including per-host sharded conversation/project caches (`hosts/host_<key>.json`),
/// paired host roster (`hosts_projection.json`), per-cascade step caches (`steps_<id>.json`),
/// `AgentDisplayOptions`, `AutomationItem` records, and the Durable Outbox queue.
public actor LocalProjectionStore {
    public static let defaultMaxInMemoryStepCascades = 48
    public static let defaultMaxPersistedStepFiles = 80
    public static let defaultMaxPersistedStepsBytes = 40 * 1024 * 1024
    public static let defaultMaxStepCacheAgeSeconds: TimeInterval = 7 * 24 * 3600

    private final class StepCacheReadMirror: @unchecked Sendable {
        private let lock = NSLock()
        private var cache: [String: [CascadeStep]] = [:]

        func get(_ cascadeId: String) -> [CascadeStep]? {
            guard !cascadeId.isEmpty else { return nil }
            lock.lock()
            defer { lock.unlock() }
            guard let steps = cache[cascadeId], !steps.isEmpty else { return nil }
            return steps
        }

        func set(_ steps: [CascadeStep], for cascadeId: String) {
            guard !cascadeId.isEmpty else { return }
            lock.lock()
            cache[cascadeId] = steps
            lock.unlock()
        }

        func remove(_ cascadeId: String) {
            guard !cascadeId.isEmpty else { return }
            lock.lock()
            cache.removeValue(forKey: cascadeId)
            lock.unlock()
        }

        func removeAll() {
            lock.lock()
            cache.removeAll()
            lock.unlock()
        }
    }

    private let storageDirectory: URL
    private let hostsDirectory: URL
    private let legacyMigrationSourceDirectory: URL?
    private let maxInMemoryStepCascades: Int
    private let maxPersistedStepFiles: Int
    private let maxPersistedStepsBytes: Int
    private let maxStepCacheAgeSeconds: TimeInterval
    private let stepReadMirror = StepCacheReadMirror()
    private var cachedSummaries: [CascadeSummary] = []
    private var cachedStepsByCascade: [String: [CascadeStep]] = [:]
    private var cachedStepsAccessOrder: [String] = []
    private var persistedStepFileBytesByName: [String: Int]? = nil
    private var cachedProjects: [ProjectWorkspace] = []
    private var cachedHostProjections: [String: HostProjectionSnapshot] = [:]
    private var hasLoadedHostProjectionsFromDisk: Bool = false
    private var cachedKnownHosts: [RemoteHostInstance] = []
    private var hasLoadedKnownHostsFromDisk: Bool = false
    private var cachedAutomations: [AutomationItem] = []
    private var cachedDisplayOptions: AgentDisplayOptions?
    private var cachedAppearancePreferences: AppAppearancePreferences?
    private var cachedUsageQuota: ModelUsageQuota?
    private var cachedModelCatalog: AntigravityRPCClient.LiveModelCatalogResult?
    private var cachedCustomizations: CustomizationsCatalog?
    private var outboxQueue: [OutboxEntry] = []
    private var hasLoadedOutboxFromDisk: Bool = false
    private var failedSendsByCascade: [String: PersistedFailedSendRecord] = [:]
    private var hasLoadedFailedSendsFromDisk: Bool = false

    private var didEnsureStorageDirectories: Bool = false
    private var didAttemptLegacyMigration: Bool = false

    public init(
        storageDirectory: URL? = nil,
        legacyMigrationSourceDirectory: URL? = nil,
        maxInMemoryStepCascades: Int = LocalProjectionStore.defaultMaxInMemoryStepCascades,
        maxPersistedStepFiles: Int = LocalProjectionStore.defaultMaxPersistedStepFiles,
        maxPersistedStepsBytes: Int = LocalProjectionStore.defaultMaxPersistedStepsBytes,
        maxStepCacheAgeSeconds: TimeInterval = LocalProjectionStore.defaultMaxStepCacheAgeSeconds
    ) {
        let fm = FileManager.default
        if let storageDirectory {
            self.storageDirectory = storageDirectory.appendingPathComponent("AntigravityProjections", isDirectory: true)
            self.legacyMigrationSourceDirectory = legacyMigrationSourceDirectory?.appendingPathComponent("AntigravityProjections", isDirectory: true)
        } else {
            let appSupportBase = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? fm.urls(for: .cachesDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            self.storageDirectory = appSupportBase.appendingPathComponent("AntigravityProjections", isDirectory: true)
            if let explicitLegacy = legacyMigrationSourceDirectory {
                self.legacyMigrationSourceDirectory = explicitLegacy.appendingPathComponent("AntigravityProjections", isDirectory: true)
            } else if let cachesBase = fm.urls(for: .cachesDirectory, in: .userDomainMask).first {
                let legacyDir = cachesBase.appendingPathComponent("AntigravityProjections", isDirectory: true)
                self.legacyMigrationSourceDirectory = (legacyDir.standardizedFileURL != self.storageDirectory.standardizedFileURL)
                    ? legacyDir
                    : nil
            } else {
                self.legacyMigrationSourceDirectory = nil
            }
        }
        self.hostsDirectory = self.storageDirectory.appendingPathComponent("hosts", isDirectory: true)
        self.maxInMemoryStepCascades = max(4, maxInMemoryStepCascades)
        self.maxPersistedStepFiles = max(4, maxPersistedStepFiles)
        self.maxPersistedStepsBytes = max(64 * 1024, maxPersistedStepsBytes)
        self.maxStepCacheAgeSeconds = max(0, maxStepCacheAgeSeconds)
    }

    private func migrateFromLegacyCachesIfNeeded() {
        guard !didAttemptLegacyMigration else { return }
        didAttemptLegacyMigration = true
        guard let legacyDir = legacyMigrationSourceDirectory else { return }
        let fm = FileManager.default
        let markerFile = storageDirectory.appendingPathComponent(".migrated_from_caches")
        if fm.fileExists(atPath: markerFile.path) {
            return
        }
        var isLegacyDir: ObjCBool = false
        guard fm.fileExists(atPath: legacyDir.path, isDirectory: &isLegacyDir), isLegacyDir.boolValue else {
            return
        }
        var isNewDir: ObjCBool = false
        let newDirExists = fm.fileExists(atPath: storageDirectory.path, isDirectory: &isNewDir) && isNewDir.boolValue
        let existingItems = (try? fm.contentsOfDirectory(atPath: storageDirectory.path)) ?? []
        let meaningfulExisting = existingItems.filter { $0 != ".DS_Store" && $0 != "hosts" && $0 != ".migrated_from_caches" }
        let existingHostItems = (try? fm.contentsOfDirectory(atPath: hostsDirectory.path)) ?? []
        guard !newDirExists || (meaningfulExisting.isEmpty && existingHostItems.isEmpty) else {
            try? Data().write(to: markerFile, options: .atomic)
            return
        }
        do {
            try fm.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
            try fm.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        } catch {
            return
        }
        excludeFromBackup(storageDirectory)

        if let topEntries = try? fm.contentsOfDirectory(at: legacyDir, includingPropertiesForKeys: nil) {
            for src in topEntries {
                let name = src.lastPathComponent
                if name == "hosts" {
                    if let hostFiles = try? fm.contentsOfDirectory(at: src, includingPropertiesForKeys: nil) {
                        for hostSrc in hostFiles {
                            let hostDst = hostsDirectory.appendingPathComponent(hostSrc.lastPathComponent)
                            if !fm.fileExists(atPath: hostDst.path) {
                                try? fm.copyItem(at: hostSrc, to: hostDst)
                            }
                        }
                    }
                } else {
                    let dst = storageDirectory.appendingPathComponent(name)
                    if !fm.fileExists(atPath: dst.path) {
                        try? fm.copyItem(at: src, to: dst)
                    }
                }
            }
        }
        try? Data().write(to: markerFile, options: .atomic)
    }

    private func excludeFromBackup(_ url: URL) {
        var mutableUrl = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? mutableUrl.setResourceValues(values)
    }

    private func ensureStorageDirectories() {
        migrateFromLegacyCachesIfNeeded()
        guard !didEnsureStorageDirectories else { return }
        didEnsureStorageDirectories = true
        try? FileManager.default.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        excludeFromBackup(storageDirectory)
    }

    private func writeAtomically(_ data: Data, to file: URL) {
        ensureStorageDirectories()
        try? data.write(to: file, options: .atomic)
    }

    public static func sanitizedHostFileKey(for hostKey: String) -> String {
        let trimmed = hostKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "default" }
        return trimmed
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: ":", with: "_")
            .replacingOccurrences(of: " ", with: "_")
            .replacingOccurrences(of: "..", with: "_")
    }

    private func ensureHostProjectionsLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedHostProjectionsFromDisk else { return }
        hasLoadedHostProjectionsFromDisk = true

        let fm = FileManager.default
        if let contents = try? fm.contentsOfDirectory(at: hostsDirectory, includingPropertiesForKeys: nil) {
            for url in contents where url.lastPathComponent.hasPrefix("host_") && url.pathExtension == "json" {
                if let data = try? Data(contentsOf: url),
                   let decoded = try? JSONDecoder().decode(HostProjectionSnapshot.self, from: data) {
                    cachedHostProjections[decoded.hostKey] = decoded
                }
            }
        }

        // Seamless migration from legacy single-file global projections when no per-host shards exist yet
        if cachedHostProjections.isEmpty {
            let legacySummaries = loadProjectedSummaries()
            let legacyProjects = loadProjects()
            if !legacySummaries.isEmpty || !legacyProjects.isEmpty {
                var summariesByKey: [String: [CascadeSummary]] = [:]
                var projectsByKey: [String: [ProjectWorkspace]] = [:]
                var metaByKey: [String: (instanceId: String?, hostname: String, isCloud: Bool)] = [:]

                for s in legacySummaries {
                    let key: String
                    if s.isCloud {
                        key = "cloud"
                        metaByKey[key] = (nil, "Antigravity", true)
                    } else if let uuid = s.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                        key = "host:\(uuid)"
                        metaByKey[key] = (uuid, s.originHostName ?? uuid, false)
                    } else if let host = s.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines), !host.isEmpty {
                        key = "host:\(host)"
                        metaByKey[key] = (nil, host, false)
                    } else {
                        key = "host:default"
                        metaByKey[key] = (nil, "Local Mac", false)
                    }
                    summariesByKey[key, default: []].append(s)
                }

                for p in legacyProjects {
                    let key: String
                    if p.runtime == .cloud {
                        key = "cloud"
                        metaByKey[key] = (nil, "Antigravity", true)
                    } else if let uuid = p.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                        key = "host:\(uuid)"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (uuid, p.hostName.isEmpty ? uuid : p.hostName, false)
                        }
                    } else if !p.hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        key = "host:\(p.hostName)"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (nil, p.hostName, false)
                        }
                    } else {
                        key = "host:default"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (nil, "Local Mac", false)
                        }
                    }
                    projectsByKey[key, default: []].append(p)
                }

                let allKeys = Set(summariesByKey.keys).union(projectsByKey.keys)
                for key in allKeys {
                    let meta = metaByKey[key] ?? (nil, key, key == "cloud")
                    let snapshot = HostProjectionSnapshot(
                        hostKey: key,
                        instanceId: meta.instanceId,
                        hostname: meta.hostname,
                        isCloud: meta.isCloud,
                        summaries: summariesByKey[key] ?? [],
                        projects: projectsByKey[key] ?? [],
                        updatedAt: Date()
                    )
                    cachedHostProjections[key] = snapshot
                }
            }
        }
    }

    public func loadAllHostProjections() -> [HostProjectionSnapshot] {
        ensureHostProjectionsLoaded()
        return cachedHostProjections.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.hostKey < rhs.hostKey
        }
    }

    public func loadHostProjection(hostKey: String) -> HostProjectionSnapshot? {
        ensureHostProjectionsLoaded()
        return cachedHostProjections[hostKey]
    }

    public func saveHostProjection(_ snapshot: HostProjectionSnapshot) {
        ensureHostProjectionsLoaded()
        cachedHostProjections[snapshot.hostKey] = snapshot
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        let safeKey = Self.sanitizedHostFileKey(for: snapshot.hostKey)
        let file = hostsDirectory.appendingPathComponent("host_\(safeKey).json")
        if let data = try? JSONEncoder().encode(snapshot) {
            try? data.write(to: file, options: .atomic)
        }
    }

    public func saveHostProjections(_ snapshots: [HostProjectionSnapshot]) {
        guard !snapshots.isEmpty else { return }
        ensureHostProjectionsLoaded()
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        for snapshot in snapshots {
            cachedHostProjections[snapshot.hostKey] = snapshot
            let safeKey = Self.sanitizedHostFileKey(for: snapshot.hostKey)
            let file = hostsDirectory.appendingPathComponent("host_\(safeKey).json")
            if let data = try? JSONEncoder().encode(snapshot) {
                try? data.write(to: file, options: .atomic)
            }
        }
    }

    public func loadKnownHosts() -> [RemoteHostInstance] {
        migrateFromLegacyCachesIfNeeded()
        if hasLoadedKnownHostsFromDisk {
            return cachedKnownHosts
        }
        hasLoadedKnownHostsFromDisk = true
        let file = storageDirectory.appendingPathComponent("hosts_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([RemoteHostInstance].self, from: data) else {
            return []
        }
        cachedKnownHosts = decoded
        return decoded
    }

    public func saveKnownHosts(_ hosts: [RemoteHostInstance]) {
        hasLoadedKnownHostsFromDisk = true
        cachedKnownHosts = hosts
        let file = storageDirectory.appendingPathComponent("hosts_projection.json")
        if let data = try? JSONEncoder().encode(hosts) {
            writeAtomically(data, to: file)
        }
    }

    public func loadProjectedSummaries() -> [CascadeSummary] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedSummaries.isEmpty { return cachedSummaries }
        let file = storageDirectory.appendingPathComponent("summaries_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([CascadeSummary].self, from: data) else {
            return []
        }
        cachedSummaries = decoded
        return decoded
    }

    public func saveProjectedSummaries(_ summaries: [CascadeSummary]) {
        cachedSummaries = summaries
        let file = storageDirectory.appendingPathComponent("summaries_projection.json")
        if let data = try? JSONEncoder().encode(summaries) {
            writeAtomically(data, to: file)
        }
    }

    private static func sanitizedFileKey(for cascadeId: String) -> String {
        cascadeId
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: ":", with: "_")
    }

    private func recordInMemoryStepCache(_ steps: [CascadeStep], for cascadeId: String) {
        cachedStepsByCascade[cascadeId] = steps
        stepReadMirror.set(steps, for: cascadeId)
        cachedStepsAccessOrder.removeAll { $0 == cascadeId }
        cachedStepsAccessOrder.append(cascadeId)
        while cachedStepsAccessOrder.count > maxInMemoryStepCascades {
            let evicted = cachedStepsAccessOrder.removeFirst()
            cachedStepsByCascade.removeValue(forKey: evicted)
            stepReadMirror.remove(evicted)
        }
    }

    /// Lock-protected, zero-disk-I/O synchronous lookup for steps already warmed or saved in memory.
    /// Safe to call from the main thread on Frame 0 before entering a conversation.
    nonisolated public func peekCachedSteps(cascadeId: String) -> [CascadeStep]? {
        stepReadMirror.get(cascadeId)
    }

    private func ensurePersistedStepFileIndexLoaded() -> [String: Int] {
        if let existing = persistedStepFileBytesByName {
            return existing
        }
        let fm = FileManager.default
        let keys: Set<URLResourceKey> = [.fileSizeKey]
        var index: [String: Int] = [:]
        if let urls = try? fm.contentsOfDirectory(
            at: storageDirectory,
            includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles]
        ) {
            for url in urls {
                let name = url.lastPathComponent
                guard name.hasPrefix("steps_") && url.pathExtension == "json" else { continue }
                let size = (try? url.resourceValues(forKeys: keys))?.fileSize ?? 0
                index[name] = size
            }
        }
        persistedStepFileBytesByName = index
        return index
    }

    private func prunePersistedStepFilesIfNeeded(protectingFileName: String, writtenByteSize: Int? = nil) {
        var index = ensurePersistedStepFileIndexLoaded()
        if let writtenByteSize {
            index[protectingFileName] = writtenByteSize
            persistedStepFileBytesByName = index
        }
        let trackedBytes = index.values.reduce(0, +)
        guard index.count > maxPersistedStepFiles || trackedBytes > maxPersistedStepsBytes else {
            return
        }
        let fm = FileManager.default
        let keys: Set<URLResourceKey> = [.contentModificationDateKey, .fileSizeKey]
        guard let urls = try? fm.contentsOfDirectory(
            at: storageDirectory,
            includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles]
        ) else {
            return
        }
        struct StepFileEntry {
            let url: URL
            let name: String
            let modifiedAt: Date
            let byteSize: Int
        }
        var entries: [StepFileEntry] = []
        var totalBytes = 0
        var freshIndex: [String: Int] = [:]
        let now = Date()
        for url in urls {
            let name = url.lastPathComponent
            guard name.hasPrefix("steps_") && url.pathExtension == "json" else { continue }
            let vals = try? url.resourceValues(forKeys: keys)
            let size = vals?.fileSize ?? 0
            let mod = vals?.contentModificationDate ?? .distantPast
            if maxStepCacheAgeSeconds > 0,
               name != protectingFileName,
               now.timeIntervalSince(mod) > maxStepCacheAgeSeconds,
               (try? fm.removeItem(at: url)) != nil {
                continue
            }
            totalBytes += size
            freshIndex[name] = size
            entries.append(StepFileEntry(url: url, name: name, modifiedAt: mod, byteSize: size))
        }
        persistedStepFileBytesByName = freshIndex
        guard entries.count > maxPersistedStepFiles || totalBytes > maxPersistedStepsBytes else {
            return
        }
        entries.sort { lhs, rhs in
            if lhs.modifiedAt != rhs.modifiedAt {
                return lhs.modifiedAt < rhs.modifiedAt
            }
            return lhs.name < rhs.name
        }
        var remainingCount = entries.count
        var remainingBytes = totalBytes
        for entry in entries {
            if remainingCount <= maxPersistedStepFiles && remainingBytes <= maxPersistedStepsBytes {
                break
            }
            if entry.name == protectingFileName {
                continue
            }
            if (try? fm.removeItem(at: entry.url)) != nil {
                remainingCount -= 1
                remainingBytes = max(0, remainingBytes - entry.byteSize)
                freshIndex.removeValue(forKey: entry.name)
            }
        }
        persistedStepFileBytesByName = freshIndex
    }

    public func loadProjectedSteps(cascadeId: String) -> [CascadeStep] {
        migrateFromLegacyCachesIfNeeded()
        if let cached = cachedStepsByCascade[cascadeId] {
            recordInMemoryStepCache(cached, for: cascadeId)
            return cached
        }
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        if maxStepCacheAgeSeconds > 0,
           let vals = try? file.resourceValues(forKeys: [.contentModificationDateKey]),
           let modDate = vals.contentModificationDate,
           Date().timeIntervalSince(modDate) > maxStepCacheAgeSeconds {
            try? FileManager.default.removeItem(at: file)
            persistedStepFileBytesByName?.removeValue(forKey: fileName)
            return []
        }
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([CascadeStep].self, from: data) else {
            return []
        }
        let sanitized = CascadeStep.canonicalizeSteps(decoded.map { $0.sanitizingLegacyCorruptedMcpStep() })
        recordInMemoryStepCache(sanitized, for: cascadeId)
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        return sanitized
    }

    public func saveProjectedSteps(_ steps: [CascadeStep], for cascadeId: String) {
        recordInMemoryStepCache(steps, for: cascadeId)
        let diskSteps: [CascadeStep] = steps.map { step in
            guard !step.isQueuedInOutbox, !step.attachedMedia.isEmpty else { return step }
            let compacted = step.attachedMedia.map { $0.compactedForDiskCache() }
            if compacted == step.attachedMedia { return step }
            var copy = step
            copy.attachedMedia = compacted
            return copy
        }
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        if let data = try? JSONEncoder().encode(diskSteps) {
            writeAtomically(data, to: file)
            prunePersistedStepFilesIfNeeded(protectingFileName: fileName, writtenByteSize: data.count)
        }
    }

    public func removeProjectedSteps(for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        cachedStepsByCascade.removeValue(forKey: cascadeId)
        cachedStepsAccessOrder.removeAll { $0 == cascadeId }
        stepReadMirror.remove(cascadeId)
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        try? FileManager.default.removeItem(at: file)
        persistedStepFileBytesByName?.removeValue(forKey: fileName)
    }

    public func loadProjectedStepsBatch(cascadeIds: [String]) -> [String: [CascadeStep]] {
        var result: [String: [CascadeStep]] = [:]
        for cid in cascadeIds where !cid.isEmpty {
            let steps = loadProjectedSteps(cascadeId: cid)
            if !steps.isEmpty {
                result[cid] = steps
            }
        }
        return result
    }

    public func loadDisplayOptions() -> AgentDisplayOptions? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedDisplayOptions { return cachedDisplayOptions }
        let file = storageDirectory.appendingPathComponent("display_options.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(AgentDisplayOptions.self, from: data) else {
            return nil
        }
        cachedDisplayOptions = decoded
        return decoded
    }

    public func saveDisplayOptions(_ options: AgentDisplayOptions) {
        cachedDisplayOptions = options
        let file = storageDirectory.appendingPathComponent("display_options.json")
        if let data = try? JSONEncoder().encode(options) {
            writeAtomically(data, to: file)
        }
    }

    public func loadAppearancePreferences() -> AppAppearancePreferences? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedAppearancePreferences { return cachedAppearancePreferences }
        let file = storageDirectory.appendingPathComponent("appearance_prefs.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(AppAppearancePreferences.self, from: data) else {
            return nil
        }
        cachedAppearancePreferences = decoded
        return decoded
    }

    public func saveAppearancePreferences(_ preferences: AppAppearancePreferences) {
        cachedAppearancePreferences = preferences
        let file = storageDirectory.appendingPathComponent("appearance_prefs.json")
        if let data = try? JSONEncoder().encode(preferences) {
            writeAtomically(data, to: file)
        }
    }

    public func loadUsageQuota() -> ModelUsageQuota? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedUsageQuota { return cachedUsageQuota }
        let file = storageDirectory.appendingPathComponent("usage_quota.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(ModelUsageQuota.self, from: data) else {
            return nil
        }
        cachedUsageQuota = decoded
        return decoded
    }

    public func saveUsageQuota(_ quota: ModelUsageQuota) {
        cachedUsageQuota = quota
        let file = storageDirectory.appendingPathComponent("usage_quota.json")
        if let data = try? JSONEncoder().encode(quota) {
            writeAtomically(data, to: file)
        }
    }

    public func loadModelCatalog() -> AntigravityRPCClient.LiveModelCatalogResult? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedModelCatalog { return cachedModelCatalog }
        let file = storageDirectory.appendingPathComponent("model_catalog.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(AntigravityRPCClient.LiveModelCatalogResult.self, from: data),
              decoded.isFromLiveServer,
              !decoded.models.isEmpty else {
            return nil
        }
        cachedModelCatalog = decoded
        return decoded
    }

    public func saveModelCatalog(_ catalog: AntigravityRPCClient.LiveModelCatalogResult) {
        guard catalog.isFromLiveServer, !catalog.models.isEmpty else { return }
        cachedModelCatalog = catalog
        let file = storageDirectory.appendingPathComponent("model_catalog.json")
        if let data = try? JSONEncoder().encode(catalog) {
            writeAtomically(data, to: file)
        }
    }

    public func loadCustomizations() -> CustomizationsCatalog? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedCustomizations { return cachedCustomizations }
        let file = storageDirectory.appendingPathComponent("customizations_catalog.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(CustomizationsCatalog.self, from: data) else {
            return nil
        }
        cachedCustomizations = decoded
        return decoded
    }

    public func saveCustomizations(_ catalog: CustomizationsCatalog) {
        cachedCustomizations = catalog
        let file = storageDirectory.appendingPathComponent("customizations_catalog.json")
        if let data = try? JSONEncoder().encode(catalog) {
            writeAtomically(data, to: file)
        }
    }

    public func loadProjects() -> [ProjectWorkspace] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedProjects.isEmpty { return cachedProjects }
        let file = storageDirectory.appendingPathComponent("projects_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([ProjectWorkspace].self, from: data) else {
            return []
        }
        cachedProjects = decoded
        return decoded
    }

    public func saveProjects(_ projects: [ProjectWorkspace]) {
        cachedProjects = projects
        let file = storageDirectory.appendingPathComponent("projects_projection.json")
        if let data = try? JSONEncoder().encode(projects) {
            writeAtomically(data, to: file)
        }
    }

    public func loadAutomations() -> [AutomationItem] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedAutomations.isEmpty { return cachedAutomations }
        let file = storageDirectory.appendingPathComponent("automations_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([AutomationItem].self, from: data) else {
            return []
        }
        cachedAutomations = decoded
        return decoded
    }

    public func saveAutomations(_ automations: [AutomationItem]) {
        cachedAutomations = automations
        let file = storageDirectory.appendingPathComponent("automations_projection.json")
        if let data = try? JSONEncoder().encode(automations) {
            writeAtomically(data, to: file)
        }
    }

    private func ensureOutboxLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedOutboxFromDisk else { return }
        hasLoadedOutboxFromDisk = true
        let file = storageDirectory.appendingPathComponent("outbox_queue.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([OutboxEntry].self, from: data) else {
            return
        }
        outboxQueue = decoded
    }

    private func persistOutbox() {
        let file = storageDirectory.appendingPathComponent("outbox_queue.json")
        if outboxQueue.isEmpty {
            try? FileManager.default.removeItem(at: file)
        } else if let data = try? JSONEncoder().encode(outboxQueue) {
            writeAtomically(data, to: file)
        }
    }

    public func loadPendingOutbox() -> [OutboxEntry] {
        ensureOutboxLoaded()
        return outboxQueue
    }

    public func enqueueOutbox(_ entry: OutboxEntry) {
        ensureOutboxLoaded()
        if !outboxQueue.contains(where: { $0.id == entry.id }) {
            outboxQueue.append(entry)
            persistOutbox()
        }
    }

    public func updateOutboxEntry(_ entry: OutboxEntry) {
        ensureOutboxLoaded()
        if let idx = outboxQueue.firstIndex(where: { $0.id == entry.id }) {
            outboxQueue[idx] = entry
        } else {
            outboxQueue.append(entry)
        }
        persistOutbox()
    }

    public func removeOutboxEntry(id: UUID) {
        ensureOutboxLoaded()
        let before = outboxQueue.count
        outboxQueue.removeAll { $0.id == id }
        if outboxQueue.count != before {
            persistOutbox()
        }
    }

    public func drainOutbox() -> [OutboxEntry] {
        ensureOutboxLoaded()
        let items = outboxQueue
        outboxQueue.removeAll()
        persistOutbox()
        return items
    }

    private func ensureFailedSendsLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedFailedSendsFromDisk else { return }
        hasLoadedFailedSendsFromDisk = true
        let file = storageDirectory.appendingPathComponent("failed_sends.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([PersistedFailedSendRecord].self, from: data) else {
            return
        }
        var map: [String: PersistedFailedSendRecord] = [:]
        for item in decoded where !item.cascadeId.isEmpty {
            map[item.cascadeId] = item
        }
        failedSendsByCascade = map
    }

    private func persistFailedSends() {
        let file = storageDirectory.appendingPathComponent("failed_sends.json")
        if failedSendsByCascade.isEmpty {
            try? FileManager.default.removeItem(at: file)
        } else if let data = try? JSONEncoder().encode(Array(failedSendsByCascade.values)) {
            writeAtomically(data, to: file)
        }
    }

    public func loadFailedSends() -> [PersistedFailedSendRecord] {
        ensureFailedSendsLoaded()
        return Array(failedSendsByCascade.values)
    }

    public func saveFailedSend(_ record: PersistedFailedSendRecord) {
        guard !record.cascadeId.isEmpty else { return }
        ensureFailedSendsLoaded()
        failedSendsByCascade[record.cascadeId] = record
        persistFailedSends()
    }

    public func removeFailedSend(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        ensureFailedSendsLoaded()
        if failedSendsByCascade.removeValue(forKey: cascadeId) != nil {
            persistFailedSends()
        }
    }

    /// Clears persisted conversation summaries, per-host shards, paired host roster, projects,
    /// automations, and per-cascade step caches on explicit sign-out / disconnect.
    public func clearCachedProjections() {
        cachedSummaries.removeAll()
        cachedProjects.removeAll()
        cachedHostProjections.removeAll()
        hasLoadedHostProjectionsFromDisk = false
        cachedKnownHosts.removeAll()
        hasLoadedKnownHostsFromDisk = false
        cachedAutomations.removeAll()
        cachedStepsByCascade.removeAll()
        cachedStepsAccessOrder.removeAll()
        stepReadMirror.removeAll()
        persistedStepFileBytesByName = nil
        cachedModelCatalog = nil
        cachedUsageQuota = nil
        failedSendsByCascade.removeAll()
        hasLoadedFailedSendsFromDisk = true

        let fm = FileManager.default
        let fixedFiles = [
            "summaries_projection.json",
            "projects_projection.json",
            "hosts_projection.json",
            "automations_projection.json",
            "model_catalog.json",
            "usage_quota.json",
            "failed_sends.json"
        ]
        for name in fixedFiles {
            try? fm.removeItem(at: storageDirectory.appendingPathComponent(name))
        }
        if let contents = try? fm.contentsOfDirectory(at: storageDirectory, includingPropertiesForKeys: nil) {
            for url in contents where url.lastPathComponent.hasPrefix("steps_") && url.pathExtension == "json" {
                try? fm.removeItem(at: url)
            }
        }
        if let hostFiles = try? fm.contentsOfDirectory(at: hostsDirectory, includingPropertiesForKeys: nil) {
            for url in hostFiles where url.pathExtension == "json" {
                try? fm.removeItem(at: url)
            }
        }
    }
}
