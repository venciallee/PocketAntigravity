import Foundation
#if canImport(os)
import os
#endif

/// Backend login, pairing, Cloud Relay / Direct LAN auth, lifecycle suspension, and network path handling.
extension AntigravitySessionStore {
    #if canImport(os)
    private static let cloudRelayLogger = Logger(
        subsystem: "com.thousandtimes.pocketion",
        category: "CloudRelay"
    )
    #endif

    internal static func logCloudRelayDiagnostic(_ message: String) {
        #if canImport(os)
        cloudRelayLogger.notice("\(message, privacy: .public)")
        #endif
        print("[CloudRelay] \(message)")
    }

    // MARK: - Live Backend Login, Pairing & Streaming Actions

    /// Computes the canonical shard key (`"cloud"` or `"host:<uuid|hostname>"`) for per-host disk caching.
    internal static func projectionHostKey(
        isCloud: Bool,
        instanceId: String?,
        hostname: String?,
        fallbackHostId: String,
        fallbackHostName: String
    ) -> String {
        if isCloud {
            return "cloud"
        }
        if let uuid = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
           !uuid.isEmpty, uuid != "unpaired" {
            return "host:\(uuid)"
        }
        if let name = hostname?.trimmingCharacters(in: .whitespacesAndNewlines),
           !name.isEmpty {
            return "host:\(name)"
        }
        let trimmedFallbackId = fallbackHostId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedFallbackId.isEmpty && trimmedFallbackId != "unpaired" {
            return "host:\(trimmedFallbackId)"
        }
        let trimmedFallbackName = fallbackHostName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedFallbackName.isEmpty {
            return "host:\(trimmedFallbackName)"
        }
        return "host:default"
    }

    /// Persists per-host sharded projections (`hosts/host_<key>.json`), paired host roster (`hosts_projection.json`),
    /// and backward-compatible global projections. When `refreshedHostKeys` is provided, only those refreshed shards
    /// are rewritten on disk so offline hosts' cached shards are never overwritten or touched.
    internal func persistHostProjections(refreshedHostKeys: Set<String>? = nil) async {
        let nonFixtureSummaries = summaries.filter {
            !Self.esddFixtureCascadeIds.contains($0.cascadeId)
                && !isUnsentLocalNewConversation($0.cascadeId)
        }
        let nonFixtureProjects = projects.filter { !Self.esddFixtureProjectIds.contains($0.id) }
        let fallbackId = activeHost.instanceId
        let fallbackName = activeHost.hostname

        var summariesByKey: [String: [CascadeSummary]] = [:]
        var projectsByKey: [String: [ProjectWorkspace]] = [:]
        var metaByKey: [String: (instanceId: String?, hostname: String, isCloud: Bool)] = [:]

        for s in nonFixtureSummaries {
            let key = Self.projectionHostKey(
                isCloud: s.isCloud,
                instanceId: s.originInstanceUuid,
                hostname: s.originHostName,
                fallbackHostId: fallbackId,
                fallbackHostName: fallbackName
            )
            summariesByKey[key, default: []].append(s)
            if metaByKey[key] == nil {
                metaByKey[key] = s.isCloud
                    ? (nil, "Antigravity", true)
                    : (s.originInstanceUuid, s.originHostName ?? fallbackName, false)
            }
        }

        for p in nonFixtureProjects {
            let isCloud = (p.runtime == .cloud)
            let key = Self.projectionHostKey(
                isCloud: isCloud,
                instanceId: p.originInstanceUuid,
                hostname: p.hostName,
                fallbackHostId: fallbackId,
                fallbackHostName: fallbackName
            )
            projectsByKey[key, default: []].append(p)
            if metaByKey[key] == nil {
                metaByKey[key] = isCloud
                    ? (nil, "Antigravity", true)
                    : (p.originInstanceUuid, p.hostName.isEmpty ? fallbackName : p.hostName, false)
            }
        }

        let keysToWrite: Set<String> = {
            if let refreshedHostKeys, !refreshedHostKeys.isEmpty {
                return refreshedHostKeys
            }
            return Set(summariesByKey.keys).union(projectsByKey.keys)
        }()

        let now = Date()
        var shardsToSave: [HostProjectionSnapshot] = []
        for key in keysToWrite {
            let meta: (instanceId: String?, hostname: String, isCloud: Bool) = {
                if let existing = metaByKey[key] {
                    return existing
                }
                if key == "cloud" {
                    return (nil, "Antigravity", true)
                }
                let rawId = key.hasPrefix("host:") ? String(key.dropFirst("host:".count)) : key
                let matchedHost = hosts.first(where: { $0.instanceId == rawId || $0.hostname == rawId })
                return (matchedHost?.instanceId ?? rawId, matchedHost?.hostname ?? rawId, false)
            }()
            shardsToSave.append(
                HostProjectionSnapshot(
                    hostKey: key,
                    instanceId: meta.instanceId,
                    hostname: meta.hostname,
                    isCloud: meta.isCloud,
                    summaries: summariesByKey[key] ?? [],
                    projects: projectsByKey[key] ?? [],
                    updatedAt: now
                )
            )
        }

        let localHostsSnapshot = pairedLocalHosts
        let projectsSnapshot = nonFixtureProjects
        let summariesSnapshot = nonFixtureSummaries
        let storeRef = projectionStore
        await storeRef.saveHostProjections(shardsToSave)
        if !localHostsSnapshot.isEmpty {
            await storeRef.saveKnownHosts(localHostsSnapshot)
        }
        await storeRef.saveProjects(projectsSnapshot)
        await storeRef.saveProjectedSummaries(summariesSnapshot)
    }

    /// Instantly hydrates cached per-host conversations, projects, and paired host roster from disk (`<10ms`)
    /// BEFORE waiting on the live network handshake so cold launches show all online/offline hosts immediately.
    public func hydratePersistedHostProjectionsIfNeeded(
        savedCredentials: SavedBackendCredentials? = nil,
        deferStepWarmup: Bool = false
    ) async {
        guard !isVerificationMode else { return }

        let shards = await projectionStore.loadAllHostProjections()
        let savedKnownHosts = await projectionStore.loadKnownHosts()

        var hydratedHosts: [RemoteHostInstance] = []
        var seenHostIds = Set<String>()

        func appendOfflineHostIfNeeded(_ host: RemoteHostInstance) {
            guard host.instanceId != "unpaired", !host.instanceId.isEmpty else { return }
            if seenHostIds.insert(host.instanceId).inserted {
                var offlineCopy = host
                offlineCopy.isOnline = false
                hydratedHosts.append(offlineCopy)
            }
        }

        for savedHost in savedKnownHosts {
            appendOfflineHostIfNeeded(savedHost)
        }

        var primaryOfflineHost: RemoteHostInstance? = nil
        if let saved = savedCredentials {
            let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)
            let credId: String = {
                if let resolved = saved.resolvedInstanceUuid, !resolved.isEmpty {
                    return resolved
                }
                if let parsedId = parsedTarget?.instanceId, !parsedId.isEmpty {
                    return parsedId
                }
                if saved.channel == .directHost, let host = URL(string: saved.endpointURLString)?.host {
                    return "direct-\(host)"
                }
                return saved.hostname
            }()
            let credURL = URL(string: saved.endpointURLString)
                ?? URL(string: SAPISIDHashGenerator.defaultOrigin)!
            let credHost = RemoteHostInstance(
                instanceId: credId,
                hostname: saved.hostname,
                channel: saved.channel,
                endpointURL: credURL,
                isOnline: false,
                certificateFingerprintSHA256: saved.certFingerprintSHA256 ?? ""
            )
            if let existing = hydratedHosts.first(where: { $0.instanceId == credId || $0.hostname == saved.hostname }) {
                primaryOfflineHost = existing
            } else {
                appendOfflineHostIfNeeded(credHost)
                primaryOfflineHost = credHost
            }
        }

        // Also surface any offline local host discovered in cached shards even if `hosts_projection.json` wasn't saved yet
        let defaultChannel: RemoteConnectionChannel = savedCredentials?.channel ?? activeHost.channel
        for shard in shards where !shard.isCloud {
            let shardId = (shard.instanceId?.isEmpty == false)
                ? shard.instanceId!
                : (shard.hostKey.hasPrefix("host:") ? String(shard.hostKey.dropFirst("host:".count)) : shard.hostKey)
            guard !shardId.isEmpty, shardId != "default", shardId != "unpaired" else { continue }
            if !hydratedHosts.contains(where: { $0.instanceId == shardId || $0.hostname == shard.hostname }) {
                let fallbackURL = URL(string: "\(SAPISIDHashGenerator.defaultOrigin)/r/\(shardId)")
                    ?? activeHost.endpointURL
                appendOfflineHostIfNeeded(
                    RemoteHostInstance(
                        instanceId: shardId,
                        hostname: shard.hostname.isEmpty ? shardId : shard.hostname,
                        channel: defaultChannel,
                        endpointURL: fallbackURL,
                        isOnline: false
                    )
                )
            }
        }

        var mergedSummariesById: [String: CascadeSummary] = [:]
        var cachedProjects: [ProjectWorkspace] = []
        var cachedCloudProjects: [ProjectWorkspace] = []
        var cachedWorkspaces: [WorkspaceInfo] = []
        var seenWorkspaceKeys = Set<String>()

        for shard in shards {
            for rawSummary in shard.summaries where !Self.esddFixtureCascadeIds.contains(rawSummary.cascadeId)
                && !Self.isUnsentPersistedLocalDraft(rawSummary) {
                var s = rawSummary
                // Disk-cached projections capture whatever transient running/pending status existed at
                // last persist time. Demote to idle until an online host confirms a live run on handshake,
                // preventing offline hosts or rotated legacy shards from resurrecting phantom running tasks.
                if s.status == .inProgress || s.status == .pending {
                    s.status = .unspecified
                    s.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: .unspecified,
                        stepCount: s.stepCount,
                        isUnread: s.isUnread
                    )
                }
                if let existing = mergedSummariesById[s.cascadeId] {
                    if s.updatedAt > existing.updatedAt || s.stepCount > existing.stepCount {
                        mergedSummariesById[s.cascadeId] = s
                    }
                } else {
                    mergedSummariesById[s.cascadeId] = s
                }
            }
            for p in shard.projects where !Self.esddFixtureProjectIds.contains(p.id) {
                cachedProjects.append(p)
                if p.runtime == .cloud {
                    if !p.isNoProject {
                        cachedCloudProjects.append(p)
                    }
                } else if !p.isNoProject && !p.workspaceUri.isEmpty {
                    let wsKey = "\(p.originInstanceUuid ?? p.hostName)|\(p.workspaceUri.lowercased())"
                    if seenWorkspaceKeys.insert(wsKey).inserted {
                        cachedWorkspaces.append(
                            WorkspaceInfo(
                                workspaceUri: p.workspaceUri,
                                displayName: p.name,
                                activeBranch: p.activeBranch,
                                worktrees: p.worktrees,
                                isCloud: false,
                                originInstanceUuid: p.originInstanceUuid,
                                originHostName: p.hostName
                            )
                        )
                    }
                }
            }
        }

        var hydratedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }

        guard savedCredentials != nil || !hydratedSummaries.isEmpty || !cachedProjects.isEmpty else {
            return
        }

        if !hydratedHosts.isEmpty {
            hosts = hydratedHosts
            if let primaryOfflineHost {
                activeHost = primaryOfflineHost
            } else if activeHost.instanceId == "unpaired", let first = hydratedHosts.first {
                activeHost = first
            }
            if availableRelayInstances.isEmpty {
                let relayHosts = hydratedHosts.filter { $0.channel == .cloudRelay }
                if !relayHosts.isEmpty {
                    availableRelayInstances = relayHosts.map { host in
                        RelayInstanceInfo(
                            uuid: host.instanceId,
                            name: host.hostname,
                            version: host.version,
                            status: .disconnected
                        )
                    }
                }
            }
        }

        if let savedScope = loadPersistedSelectedHostScope() {
            selectedHostScope = savedScope
            reconcileSelectedHostScopeWithHosts()
        }

        if !hydratedSummaries.isEmpty || !cachedProjects.isEmpty {
            let reconciled = Self.reconcileLiveProjects(
                workspaces: cachedWorkspaces,
                summaries: &hydratedSummaries,
                existingProjects: cachedProjects,
                hostName: activeHost.hostname,
                cloudProjects: cachedCloudProjects
            )
            workspaces = cachedWorkspaces
            projects = reconciled
            summaries = hydratedSummaries
            if selectedProjectId.isEmpty {
                selectedProjectIsFallback = true
            }
            reconcileSelectedProjectForCurrentHostScope()
            if activeCascadeId.isEmpty {
                activeCascadeId = hydratedSummaries.first?.cascadeId ?? ""
            }

            if deferStepWarmup {
                // On cold launch (`deferStepWarmup == true`), warm only the active conversation
                // off-main (instead of a 24-chat main-thread burst) so launch reaches an
                // interactive Home screen immediately with zero main-thread stalls.
                if !activeCascadeId.isEmpty {
                    let targetCid = activeCascadeId
                    let storeRef = projectionStore
                    Task(priority: .utility) { [weak self] in
                        let cachedSteps = await storeRef.loadProjectedSteps(cascadeId: targetCid)
                        guard !cachedSteps.isEmpty, let self else { return }
                        await MainActor.run {
                            if (self.stepsByCascadeId[targetCid] ?? []).isEmpty {
                                self.scheduleOffMainChatProjection(
                                    cascadeId: targetCid,
                                    steps: cachedSteps,
                                    includeEmbedHarvest: true,
                                    applyStepsToStore: true
                                )
                            }
                            self.applyHydratedMetadataIfNeeded(cascadeId: targetCid, steps: cachedSteps, persist: false)
                        }
                    }
                }
            } else {
                // Explicit synchronous warmup (`deferStepWarmup == false`): warm up to 24
                // prioritized conversations immediately.
                let maxWarmCount = 24
                var idsToWarm: [String] = []
                var seenWarm = Set<String>()
                if !activeCascadeId.isEmpty, seenWarm.insert(activeCascadeId).inserted {
                    idsToWarm.append(activeCascadeId)
                }
                for s in hydratedSummaries where !s.isArchived
                    && (s.status == .inProgress || s.status == .pending || s.status == .waiting || s.status == .blocked) {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where !s.isArchived && s.isPinned {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where s.needsTitleHydration {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                for s in hydratedSummaries where !s.isArchived {
                    if seenWarm.insert(s.cascadeId).inserted {
                        idsToWarm.append(s.cascadeId)
                    }
                    if idsToWarm.count >= maxWarmCount { break }
                }
                if !idsToWarm.isEmpty {
                    let warmedBatch = await projectionStore.loadProjectedStepsBatch(cascadeIds: idsToWarm)
                    for (cid, cachedSteps) in warmedBatch where !cachedSteps.isEmpty {
                        if (stepsByCascadeId[cid] ?? []).isEmpty {
                            stepsByCascadeId[cid] = cachedSteps
                            harvestEmbedResources(from: cachedSteps)
                        }
                        applyHydratedMetadataIfNeeded(cascadeId: cid, steps: cachedSteps, persist: false)
                    }
                }
            }
        }

        if deferStepWarmup {
            let storeRef = projectionStore
            Task(priority: .utility) { [weak self] in
                let cachedAutomations = (await storeRef.loadAutomations()).filter {
                    !Self.esddFixtureAutomationIds.contains($0.id)
                }
                await MainActor.run { [weak self] in
                    guard let self else { return }
                    if self.automations.isEmpty && !cachedAutomations.isEmpty {
                        self.automations = cachedAutomations
                    }
                }
                await self?.hydratePersistedDeliveryState()
            }
        } else {
            let cachedAutomations = (await projectionStore.loadAutomations()).filter {
                !Self.esddFixtureAutomationIds.contains($0.id)
            }
            if automations.isEmpty && !cachedAutomations.isEmpty {
                automations = cachedAutomations
            }
            await hydratePersistedDeliveryState()
        }

        if let saved = savedCredentials {
            persistPairedHostLaunchHint(from: saved)
            isOptimisticInitialPairing = false
        }
        hasPairedBackend = true
        isLiveBackendConnected = false
        isInitialSessionCheckComplete = true
        connectionLifecyclePhase = savedCredentials != nil ? .connecting : .offlineBackoff(attempt: 0, nextRetrySeconds: 3)
        connectionStatusText = savedCredentials != nil
            ? "Connecting · \(activeHost.hostname)..."
            : "Offline · \(activeHost.hostname)"
    }

    // MARK: - Fast Frame-0 Launch & Non-Secret Launch Hint

    internal func persistPairedHostLaunchHint(_ hint: PairedHostLaunchHint) {
        guard !isVerificationMode else { return }
        if let data = try? JSONEncoder().encode(hint),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.pairedHostLaunchHintDefaultsKey)
        }
    }

    internal func persistPairedHostLaunchHint(from credentials: SavedBackendCredentials) {
        persistPairedHostLaunchHint(PairedHostLaunchHint(credentials: credentials))
    }

    internal func loadPairedHostLaunchHint() -> PairedHostLaunchHint? {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.pairedHostLaunchHintDefaultsKey),
              let decoded = try? JSONDecoder().decode(PairedHostLaunchHint.self, from: Data(raw.utf8)) else {
            return nil
        }
        return decoded
    }

    internal static let directCloudUnavailableDefaultsPrefix = "antigravity.cloud.remoteAgentUnavailableUntilMs.v1::"
    internal static let directCloudUnavailableTTLMs: Int64 = 24 * 60 * 60 * 1_000

    internal static func directCloudUnavailablePrefKey(originURLString: String, authUser: String?) -> String {
        let normalizedOrigin = SAPISIDHashGenerator.normalizeOrigin(originURLString)
        let normalizedAuth = (authUser?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? authUser!.trimmingCharacters(in: .whitespacesAndNewlines)
            : "0"
        return "\(directCloudUnavailableDefaultsPrefix)\(normalizedOrigin)::\(normalizedAuth)"
    }

    internal func isDirectCloudAccountNegativeCached(
        originURLString: String,
        authUser: String?,
        now: Date = Date()
    ) -> Bool {
        guard !isVerificationMode else { return false }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        guard let raw = preferencesStore.string(forKey: key)?.trimmingCharacters(in: .whitespacesAndNewlines),
              let expiryMs = Int64(raw) else {
            return false
        }
        let nowMs = Int64(now.timeIntervalSince1970 * 1_000.0)
        if expiryMs > nowMs {
            return true
        }
        preferencesStore.set(nil, forKey: key)
        return false
    }

    internal func recordDirectCloudAccountUnavailable(
        originURLString: String,
        authUser: String?,
        now: Date = Date()
    ) {
        guard !isVerificationMode else { return }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        let expiryMs = Int64(now.timeIntervalSince1970 * 1_000.0) + Self.directCloudUnavailableTTLMs
        preferencesStore.set(String(expiryMs), forKey: key)
    }

    internal func clearDirectCloudAccountNegativeCache(
        originURLString: String,
        authUser: String?
    ) {
        guard !isVerificationMode else { return }
        let key = Self.directCloudUnavailablePrefKey(originURLString: originURLString, authUser: authUser)
        preferencesStore.set(nil, forKey: key)
    }

    internal func clearDirectCloudNegativeCacheAndResetClient() async {
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        clearDirectCloudAccountNegativeCache(originURLString: originPrefix, authUser: activeAuthUser)
        await rpcClient?.clearDirectCloudAccountUnavailable()
    }

    internal func recordDirectCloudNegativeCacheIfObserved(from client: AntigravityRPCClient) async {
        guard await client.hasObservedDirectCloudAccountUnavailable() else { return }
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: activeAuthUser)
    }

    internal func clearPairedHostLaunchHint() {
        guard !isVerificationMode else { return }
        preferencesStore.set(nil, forKey: Self.pairedHostLaunchHintDefaultsKey)
    }

    /// Immediately transitions the UI into the Conversations shell (or deep-linked chat) with a non-blocking
    /// loading state before the remote network handshake finishes so the app never stalls on the Welcome screen.
    public func beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointURLString: String,
        instanceId: String? = nil,
        deepLinkedConversationId: String? = nil,
        isRestoringSaved: Bool = false
    ) {
        guard !isVerificationMode else { return }
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: hostName,
            channel: channel
        )
        let fallbackURL = URL(string: SAPISIDHashGenerator.defaultOrigin)!
        let resolvedURL = URL(string: endpointURLString.trimmingCharacters(in: .whitespacesAndNewlines)) ?? fallbackURL
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(endpointURLString)
        let resolvedId: String = {
            if let explicit = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines),
               !explicit.isEmpty, explicit != "unpaired" {
                return explicit
            }
            if let parsedId = parsedTarget?.instanceId, !parsedId.isEmpty {
                return parsedId
            }
            if channel == .directHost, let host = resolvedURL.host, !host.isEmpty {
                return "direct-\(host)"
            }
            return displayHost
        }()

        let placeholderHost = RemoteHostInstance(
            instanceId: resolvedId,
            hostname: displayHost,
            channel: channel,
            endpointURL: resolvedURL,
            isOnline: false
        )
        hosts.removeAll { $0.instanceId == "unpaired" }
        if !hosts.contains(where: { $0.instanceId == placeholderHost.instanceId }) {
            hosts.insert(placeholderHost, at: 0)
        }
        if activeHost.instanceId == "unpaired" || activeHost.instanceId == placeholderHost.instanceId || !hasPairedBackend {
            activeHost = placeholderHost
        }

        let alreadyVerified = hasPairedBackend && !isOptimisticInitialPairing
        if !isRestoringSaved {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        hasPairedBackend = true
        isLiveBackendConnected = false
        isInitialSessionCheckComplete = true
        isConnectingToBackend = true
        isOptimisticInitialPairing = !isRestoringSaved && !alreadyVerified
        connectionErrorText = nil
        connectionLifecyclePhase = .connecting
        connectionStatusText = "Connecting · \(displayHost)..."

        if let cid = deepLinkedConversationId?.trimmingCharacters(in: .whitespacesAndNewlines), !cid.isEmpty {
            activeCascadeId = cid
            activeRoute = .cascadeChat(cid)
        } else if activeRoute == .pairingSettings {
            activeRoute = .tabRoot
        }
    }

    /// Immediately clears expired Google Sign-In flags and transitions into `.connecting` state on the
    /// exact frame `CloudRelaySignInSheet` completes authentication, before sheet teardown or async RPCs finish.
    public func beginCloudRelayReauthReconnect(targetRelayURLString: String = "") {
        guard !isVerificationMode else { return }
        let trimmedTarget = targetRelayURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        let parsed = RemoteHostInstance.parseRemoteControlTarget(trimmedTarget)
        let existingHostName: String = {
            guard activeHost.instanceId != "unpaired",
                  activeHost.hostname != "Antigravity Desktop",
                  !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname) else {
                return ""
            }
            return activeHost.hostname
        }()
        let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
            from: existingHostName.isEmpty ? (parsed?.instanceId ?? "Antigravity Desktop") : existingHostName,
            channel: .cloudRelay
        )
        isCloudReauthRequired = false
        isAutomationsAuthExpired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil
        isConnectingToBackend = true
        connectionLifecyclePhase = .connecting
        connectionStatusText = "Connecting · \(displayHost)..."
    }

    internal func applySwiftRelayResolvedProgress(
        selected: RelayInstanceInfo,
        allInstances: [RelayInstanceInfo],
        matchedAuthUser: String,
        originPrefix: String
    ) {
        isCloudReauthRequired = false
        isAutomationsAuthExpired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil
        if !allInstances.isEmpty {
            availableRelayInstances = allInstances
        }
        let trimmedAuth = matchedAuthUser.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedAuth.isEmpty {
            activeAuthUser = trimmedAuth
        }
        let resolvedName = selected.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !resolvedName.isEmpty,
              resolvedName != "Antigravity Desktop",
              !RemoteHostInstance.isRawUuidPlaceholder(resolvedName) else {
            return
        }
        var updated = activeHost
        let resolvedUuid = selected.uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        if !resolvedUuid.isEmpty && resolvedUuid != "unpaired" {
            updated.instanceId = resolvedUuid
            if let resolvedURL = URL(string: "\(originPrefix)/r/\(resolvedUuid)") {
                updated.endpointURL = resolvedURL
            }
        }
        updated.hostname = resolvedName
        if !selected.version.isEmpty {
            updated.version = selected.version
        }
        updated.isOnline = selected.status.isReachable
        activeHost = updated
        if let idx = hosts.firstIndex(where: {
            $0.instanceId == updated.instanceId
                || RemoteHostInstance.isRawUuidPlaceholder($0.hostname)
                || $0.hostname == "Antigravity Desktop"
        }) {
            hosts[idx] = updated
        }
        connectionStatusText = "Syncing · \(resolvedName)..."
    }

    /// Synchronous (`<1ms`) Frame-0 launch preparation run inside `AntigravityApp.init()`:
    /// - Returning paired users and env-configured launches enter the Conversations screen on Frame 0
    ///   (with inline loading) instead of flashing or blocking on `AntigravityWelcomeView`.
    /// - Brand-new unpaired users immediately resolve `isInitialSessionCheckComplete = true` so
    ///   "Scan Remote Control QR" renders without a "Checking saved connection..." spinner.
    public func prepareFastLaunchSessionState(
        environment: [String: String] = ProcessInfo.processInfo.environment
    ) {
        guard !isVerificationMode else { return }

        if let relayURL = environment["ANTIGRAVITY_RELAY_URL"]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !relayURL.isEmpty {
            let parsed = RemoteHostInstance.parseRemoteControlTarget(relayURL)
            let hostName = environment["ANTIGRAVITY_HOST_NAME"]?.trimmingCharacters(in: .whitespacesAndNewlines)
            let displayHost = (hostName?.isEmpty == false ? hostName! : nil)
                ?? (parsed?.instanceId.isEmpty == false ? parsed!.instanceId : "Antigravity Desktop")
            beginOptimisticConnectingSession(
                hostName: displayHost,
                channel: .cloudRelay,
                endpointURLString: relayURL,
                instanceId: parsed?.instanceId,
                deepLinkedConversationId: parsed?.conversationId,
                isRestoringSaved: false
            )
            return
        }

        if let backendURL = environment["ANTIGRAVITY_BACKEND_URL"]?.trimmingCharacters(in: .whitespacesAndNewlines),
           !backendURL.isEmpty {
            let hostName = environment["ANTIGRAVITY_HOST_NAME"]?.trimmingCharacters(in: .whitespacesAndNewlines)
            beginOptimisticConnectingSession(
                hostName: (hostName?.isEmpty == false ? hostName! : "Desktop"),
                channel: .directHost,
                endpointURLString: backendURL,
                isRestoringSaved: false
            )
            return
        }

        let launchHint = loadPairedHostLaunchHint()

        if let hint = launchHint {
            if let savedScope = loadPersistedSelectedHostScope() {
                selectedHostScope = savedScope
            }
            beginOptimisticConnectingSession(
                hostName: hint.hostname,
                channel: hint.channel,
                endpointURLString: hint.endpointURLString,
                instanceId: hint.instanceId,
                isRestoringSaved: true
            )
        } else {
            hasPairedBackend = false
            isLiveBackendConnected = false
            isConnectingToBackend = false
            isOptimisticInitialPairing = false
            isInitialSessionCheckComplete = true
        }
    }

    /// Loads Keychain credentials and immediately hydrates cached per-host projections from disk (`<10ms`)
    /// so cached conversations appear right away before any KMP runtime or network handshake completes.
    /// If a stale launch hint existed without backing Keychain credentials (e.g. device restore), cleanly resets
    /// back to the unpaired Welcome screen.
    public func hydrateSavedSessionFromDisk(
        deferStepWarmup: Bool = false
    ) async -> SavedBackendCredentials? {
        guard !isVerificationMode else { return nil }
        guard var saved = await secretStore.loadCredentials() else {
            clearPairedHostLaunchHint()
            if hasPairedBackend && !isLiveBackendConnected && !isOptimisticInitialPairing && rpcClient == nil {
                hasPairedBackend = false
                isConnectingToBackend = false
                connectionLifecyclePhase = .disconnected
                connectionStatusText = "Not Connected"
                hosts.removeAll()
                activeRoute = .tabRoot
            }
            isInitialSessionCheckComplete = true
            return nil
        }
        if saved.channel == .cloudRelay {
            // Preserve any legacy Keychain sessionCookie transiently in-memory so `connectSavedCredentials`
            // can perform a one-time migration into `WKWebsiteDataStore` if needed, then strip it on disk.
            let sanitized = saved.sanitizedForCloudRelayStorage(stripSessionCookie: false)
            saved = sanitized
        }
        persistPairedHostLaunchHint(from: saved)
        await hydratePersistedHostProjectionsIfNeeded(
            savedCredentials: saved,
            deferStepWarmup: deferStepWarmup
        )
        return saved
    }

    /// Connects live using already-loaded `SavedBackendCredentials` (preserving offline cache on failure).
    @discardableResult
    public func connectSavedCredentials(_ saved: SavedBackendCredentials) async -> Bool {
        switch saved.channel {
        case .directHost:
            return await connectDirectLAN(
                endpointURLString: saved.endpointURLString,
                csrfToken: saved.csrfToken ?? "",
                certSHA256: saved.certFingerprintSHA256,
                hostName: saved.hostname,
                isRestoringSavedSession: true
            )
        case .cloudRelay:
            let hasExplicitLocalScope: Bool = {
                if case .localHost = loadPersistedSelectedHostScope() {
                    return true
                }
                return false
            }()
            let originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)?.relayOrigin
                ?? SAPISIDHashGenerator.defaultOrigin
            let liveCookie = (await liveCookieReader?(originPrefix))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let legacyCookie = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(saved.sessionCookie ?? "")
            if liveCookie.isEmpty && !legacyCookie.isEmpty {
                // One-time upgrade migration into WebKit Cookie Jar so future launches read strictly from browser storage.
                await liveCookieSeeder?(originPrefix, legacyCookie)
            }
            let strippedForDisk = saved.sanitizedForCloudRelayStorage(stripSessionCookie: true)
            if strippedForDisk != saved && (!liveCookie.isEmpty || liveCookieSeeder != nil) {
                await secretStore.saveCredentials(strippedForDisk)
            }
            let effectiveCookie = !liveCookie.isEmpty ? liveCookie : legacyCookie
            return await connectCloudRelayInternal(
                relayURLString: saved.endpointURLString,
                sessionCookie: effectiveCookie,
                authUser: saved.authUser,
                resolvedInstanceUuid: saved.resolvedInstanceUuid,
                relayApiKey: saved.relayApiKey,
                deepLinkedConversationId: nil,
                hostName: saved.hostname,
                isRestoringSavedSession: true,
                strictTargetMatch: hasExplicitLocalScope,
                ignoreCachedRelayApiKey: false,
                skipLiveCookieRead: true
            )
        }
    }

    /// Restores saved Keychain credentials on launch: instantly hydrates cached per-host projections from disk
    /// (`<10ms`) so both online and offline hosts' conversations appear immediately, then connects live to merge fresh data.
    @discardableResult
    public func restoreSavedBackendSession() async -> Bool {
        guard let saved = await hydrateSavedSessionFromDisk() else {
            return false
        }
        return await connectSavedCredentials(saved)
    }

    /// Reads the active Google Cloud Relay session cookie by merging the live browser Cookie Jar (`WKWebsiteDataStore`)
    /// with Hardware Keychain fallback so scanning a new QR code connects without redundant re-authentication.
    public func loadSavedSessionCookie() async -> (cookie: String, authUser: String?)? {
        let saved = await secretStore.loadCredentials()
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved?.endpointURLString ?? "")?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        let live = (await liveCookieReader?(originPrefix)) ?? ""
        let merged = SAPISIDHashGenerator.mergeRelayCookieHeaders(
            fallbackCookieHeader: saved?.sessionCookie ?? "",
            liveCookieHeader: live
        )
        guard !merged.isEmpty else {
            return nil
        }
        return (merged, saved?.authUser)
    }

    /// Parses and connects via QR / Deep Link URI:
    /// - Official Antigravity Desktop QR: `https://antigravity.google.com/r/<instance-id>?p=c%2F<cascadeId>`
    /// - Optional LAN / Bridge Deep Link: `antigravity://pair?url=https://192.168.1.20:8787&csrf=<token>&sha256=<fp>&name=MacBook%20Pro`
    @discardableResult
    public func connectWithPairingURI(_ rawURI: String, fallbackCookie: String = "") async -> Bool {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        if RemoteHostInstance.isDirectLANPairingURI(trimmed),
           let comps = URLComponents(string: trimmed),
           let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
            let csrf = comps.queryItems?.first(where: { $0.name == "csrf" })?.value ?? ""
            let sha256 = comps.queryItems?.first(where: { $0.name == "sha256" })?.value
            let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "Desktop"
            return await connectDirectLAN(
                endpointURLString: targetURL,
                csrfToken: csrf,
                certSHA256: sha256,
                hostName: name
            )
        }

        if let target = RemoteHostInstance.parseRemoteControlTarget(trimmed) {
            lastScannedRelayURL = target.canonicalRelayURLString
            var effectiveCookie = fallbackCookie.trimmingCharacters(in: .whitespacesAndNewlines)
            var savedAuthUser = target.authUser
            if effectiveCookie.isEmpty, let cached = await loadSavedSessionCookie() {
                effectiveCookie = cached.cookie
                if savedAuthUser == nil {
                    savedAuthUser = cached.authUser
                }
            }
            let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
                from: target.instanceId,
                channel: .cloudRelay
            )
            return await connectCloudRelay(
                relayURLString: trimmed,
                sessionCookie: effectiveCookie,
                authUser: savedAuthUser,
                deepLinkedConversationId: target.conversationId,
                hostName: displayHost
            )
        }

        return await connectDirectLAN(endpointURLString: trimmed, csrfToken: fallbackCookie)
    }

    /// Connects directly to Mac `language_server` or `mac-companion-bridge.py` over LAN / Tailscale
    /// using `x-codeium-csrf-token` + SHA-256 certificate pinning / TOFU.
    @discardableResult
    public func connectDirectLAN(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String? = nil,
        hostName: String = "Desktop",
        isRestoringSavedSession: Bool = false
    ) async -> Bool {
        let wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        if isInteractiveDemoMode {
            isInteractiveDemoMode = false
            isVerificationMode = false
            hasLiveCustomizationsCatalog = false
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
        }
        guard let url = URL(string: endpointURLString.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            isConnectingToBackend = false
            connectionErrorText = "Invalid endpoint URL: \(endpointURLString)"
            return false
        }

        isConnectingToBackend = true
        connectionErrorText = nil
        connectionStatusText = "Handshaking with \(url.host ?? endpointURLString)..."
        defer {
            isConnectingToBackend = false
            if !isLiveBackendConnected && stepPollingTask == nil {
                isLoadingSteps = false
                isSyncingLatestSteps = false
            }
        }

        let hostInstance = RemoteHostInstance(
            instanceId: "direct-\(url.host ?? "mac")",
            hostname: hostName,
            channel: .directHost,
            endpointURL: url,
            isOnline: true,
            certificateFingerprintSHA256: certSHA256 ?? "TOFU-LOCAL-TLS"
        )
        let candidateClient = AntigravityRPCClient(
            host: hostInstance,
            csrfToken: csrfToken,
            pinnedFingerprintSHA256: certSHA256
        )

        do {
            let handshake: BackendHandshakeResult
            if let kmpEngine {
                handshake = try await kmpEngine.connectDirectLan(
                    endpointURLString: url.absoluteString,
                    csrfToken: csrfToken,
                    certSHA256: certSHA256,
                    hostName: hostName,
                    isRestoringSavedSession: isRestoringSavedSession
                )
            } else {
                handshake = try await candidateClient.verifyConnection()
            }
            isCloudReauthRequired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
            applyVerifiedLiveConnection(
                host: hostInstance,
                client: candidateClient,
                handshake: handshake
            )
            Task { [weak self] in
                await self?.refreshCustomizations()
            }
            startKmpSummarySubscriptionIfNeeded()
            let savedCredentials = SavedBackendCredentials(
                endpointURLString: url.absoluteString,
                channel: .directHost,
                hostname: hostName,
                csrfToken: csrfToken,
                certFingerprintSHA256: certSHA256
            )
            persistPairedHostLaunchHint(from: savedCredentials)
            await secretStore.saveCredentials(savedCredentials)
            return true
        } catch let AntigravityRPCError.unauthorized(reason) {
            let errMsg = "Authentication rejected (401/403): check x-codeium-csrf-token. \(reason)"
            let statusMsg = "Auth Failed · Invalid CSRF Token"
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(hostName) (Auth Expired)"
                )
            } else {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = statusMsg
            }
            return false
        } catch {
            let errMsg = "Connection failed: \(error.localizedDescription)"
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(hostName)"
                )
            } else {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Unreachable · \(url.host ?? endpointURLString)"
            }
            return false
        }
    }

    ///Resolves HTTP redirects for official Google shortlinks (`g.co`, `c.gle`, `goo.gl`, `*.page.link`)
    /// using an ephemeral `URLSession` (without attaching session cookies) so the target `/r/<instance-id>` is discovered.
    nonisolated private static func resolveShortlinkRedirectIfNeeded(_ urlString: String) async -> String? {
        guard let url = URL(string: urlString) else { return nil }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 6
        config.timeoutIntervalForResource = 10
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }

        var headReq = URLRequest(url: url)
        headReq.httpMethod = "HEAD"
        if let (_, resp) = try? await session.data(for: headReq),
           let finalStr = resp.url?.absoluteString,
           finalStr != urlString,
           RemoteHostInstance.parseRemoteControlTarget(finalStr) != nil {
            return finalStr
        }

        var getReq = URLRequest(url: url)
        getReq.httpMethod = "GET"
        if let (_, resp) = try? await session.data(for: getReq),
           let finalStr = resp.url?.absoluteString,
           finalStr != urlString,
           RemoteHostInstance.parseRemoteControlTarget(finalStr) != nil {
            return finalStr
        }
        return nil
    }

    /// Connects to official Google Cloud Remote Control Relay (`https://antigravity.google.com/r/<instance-id>`)
    /// via `devtools_jetski_boq_api_proto.ApiService` (`ListInstances` + `ProxyCommand` + `SAPISIDHASH`).
    @discardableResult
    public func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        deepLinkedConversationId: String? = nil,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Bool = false,
        strictTargetMatch: Bool = false,
        ignoreCachedRelayApiKey: Bool = false
    ) async -> Bool {
        await connectCloudRelayInternal(
            relayURLString: relayURLString,
            sessionCookie: sessionCookie,
            authUser: authUser,
            resolvedInstanceUuid: resolvedInstanceUuid,
            relayApiKey: relayApiKey,
            deepLinkedConversationId: deepLinkedConversationId,
            hostName: hostName,
            isRestoringSavedSession: isRestoringSavedSession,
            strictTargetMatch: strictTargetMatch,
            ignoreCachedRelayApiKey: ignoreCachedRelayApiKey,
            skipLiveCookieRead: false
        )
    }

    @discardableResult
    internal func connectCloudRelayInternal(
        relayURLString: String,
        sessionCookie: String,
        authUser: String? = nil,
        resolvedInstanceUuid: String? = nil,
        relayApiKey: String? = nil,
        deepLinkedConversationId: String? = nil,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Bool = false,
        strictTargetMatch: Bool = false,
        ignoreCachedRelayApiKey: Bool = false,
        skipLiveCookieRead: Bool = false
    ) async -> Bool {
        let wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        if isInteractiveDemoMode {
            isInteractiveDemoMode = false
            isVerificationMode = false
            hasLiveCustomizationsCatalog = false
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
        }
        let trimmedInput = relayURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        var parsedTarget = RemoteHostInstance.parseRemoteControlTarget(
            trimmedInput.isEmpty ? SAPISIDHashGenerator.defaultOrigin : trimmedInput
        )
        var canonicalURLString = parsedTarget?.canonicalRelayURLString ?? trimmedInput
        guard URL(string: canonicalURLString)?.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            isConnectingToBackend = false
            connectionErrorText = "Invalid Remote Control QR link: \(relayURLString)"
            return false
        }

        lastScannedRelayURL = canonicalURLString
        let earlyOriginPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let hasFreshExplicitAuthCookies = !isRestoringSavedSession
            && SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(sessionCookie)
        let liveCookieInput: String = (skipLiveCookieRead || hasFreshExplicitAuthCookies)
            ? ""
            : ((await liveCookieReader?(earlyOriginPrefix))?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
        var trimmedCookie: String = {
            if isRestoringSavedSession {
                return SAPISIDHashGenerator.mergeRelayCookieHeaders(
                    fallbackCookieHeader: sessionCookie,
                    liveCookieHeader: liveCookieInput
                )
            }
            return SAPISIDHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader: liveCookieInput,
                liveCookieHeader: sessionCookie
            )
        }()
        var silentRenewedApiKey: String? = nil
        var silentRenewedAuthUser: String? = nil
        if trimmedCookie.isEmpty, let renewer = liveSessionRenewer {
            let reason = isRestoringSavedSession ? "cold-start-missing-cookie" : "connect-missing-cookie"
            if let outcome = await renewer(earlyOriginPrefix, reason),
               !outcome.requiresInteractiveSignIn,
               let renewedRaw = outcome.cookieHeader {
                let sanitizedRenewed = SAPISIDHashGenerator.sanitizeGoogleRelayCookieHeader(renewedRaw)
                if SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(sanitizedRenewed) {
                    trimmedCookie = sanitizedRenewed
                    silentRenewedApiKey = outcome.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
                    silentRenewedAuthUser = outcome.authUser?.trimmingCharacters(in: .whitespacesAndNewlines)
                }
            }
        }
        guard !trimmedCookie.isEmpty else {
            let fallbackName = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : hostName
            Self.logCloudRelayDiagnostic(
                "Handshake auth required: no Google session cookies in WKWebsiteDataStore/Keychain target=\(fallbackName) restore=\(isRestoringSavedSession)"
            )
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
            }
            isConnectingToBackend = false
            isLiveBackendConnected = false
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
            if hasPairedBackend {
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: 0,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
            } else {
                connectionLifecyclePhase = .disconnected
            }
            connectionErrorText = "Google Sign-In required: sign in once to pair with \(fallbackName)."
            connectionStatusText = "Google Sign-In Expired"
            if !isVerificationMode && hasPairedBackend {
                isPresentingCloudReauthSheet = true
            }
            return false
        }

        hostSwitchGeneration &+= 1
        let generation = hostSwitchGeneration
        if !strictTargetMatch {
            hostSwitchTask?.cancel()
            hostSwitchTask = nil
        }
        cancelAllSummaryStreams()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil

        isConnectingToBackend = true
        connectionLifecyclePhase = .connecting
        connectionErrorText = nil
        if hasFreshExplicitAuthCookies || !isRestoringSavedSession {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        defer {
            if self.hostSwitchGeneration == generation {
                self.isConnectingToBackend = false
                self.isSwitchingHost = false
                if !self.isLiveBackendConnected && self.stepPollingTask == nil {
                    self.isLoadingSteps = false
                    self.isSyncingLatestSteps = false
                }
                if !self.isLiveBackendConnected && self.connectionLifecyclePhase == .connecting {
                    self.connectionLifecyclePhase = self.hasPairedBackend
                        ? .offlineBackoff(
                            attempt: 0,
                            nextRetrySeconds: ConnectionPowerPolicy.offlineBackoffBaseDelay(
                                attempt: 0,
                                isLowPowerMode: self.isLowPowerModeEnabled
                            )
                        )
                        : .disconnected
                }
            }
        }

        if parsedTarget?.requiresRedirectResolution == true,
           let origURL = parsedTarget?.originalURLString {
            connectionStatusText = "Resolving Remote Control link..."
            if let resolvedStr = await Self.resolveShortlinkRedirectIfNeeded(origURL),
               let resolvedTarget = RemoteHostInstance.parseRemoteControlTarget(resolvedStr) {
                parsedTarget = resolvedTarget
                canonicalURLString = resolvedTarget.canonicalRelayURLString
                lastScannedRelayURL = canonicalURLString
            }
        }

        guard let url = URL(string: canonicalURLString), url.scheme != nil else {
            if wasOptimisticInitial {
                isOptimisticInitialPairing = false
                hasPairedBackend = false
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
            }
            connectionErrorText = "Invalid Remote Control QR link: \(relayURLString)"
            return false
        }

        let targetBadge = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : "Cloud Relay"
        connectionStatusText = "Pairing with \(targetBadge) via Google Cloud Relay..."

        let effectiveAuthUser = authUser
            ?? (silentRenewedAuthUser?.isEmpty == false ? silentRenewedAuthUser : nil)
            ?? parsedTarget?.authUser
        let initialInstanceId = parsedTarget?.instanceId.isEmpty == false ? parsedTarget!.instanceId : "auto"
        let deepLinkConv = deepLinkedConversationId ?? parsedTarget?.conversationId
        let initialOriginPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let trimmedExplicitKey = relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedSilentKey = silentRenewedApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
        var effectiveRelayApiKey: String? = (trimmedExplicitKey?.isEmpty == false ? trimmedExplicitKey : nil)
            ?? (trimmedSilentKey?.isEmpty == false ? trimmedSilentKey : nil)
        if effectiveRelayApiKey == nil && !ignoreCachedRelayApiKey && !SAPISIDHashGenerator.isLoopbackOrigin(initialOriginPrefix) {
            if let originCachedKey = await secretStore.loadRelayWebApiKey(forOrigin: initialOriginPrefix) {
                effectiveRelayApiKey = originCachedKey
            } else if let savedCredsKey = await secretStore.loadCredentials()?.relayApiKey?
                .trimmingCharacters(in: .whitespacesAndNewlines),
                      !savedCredsKey.isEmpty {
                effectiveRelayApiKey = savedCredsKey
            }
        }

        let hostInstance = RemoteHostInstance(
            instanceId: resolvedInstanceUuid ?? initialInstanceId,
            hostname: hostName,
            channel: .cloudRelay,
            endpointURL: url,
            isOnline: true
        )
        let liveSetter = liveCookieSetter
        let liveRenewer = liveSessionRenewer
        let candidateClient = AntigravityRPCClient(
            host: hostInstance,
            sessionCookie: trimmedCookie,
            authUser: effectiveAuthUser,
            resolvedInstanceUuid: resolvedInstanceUuid,
            relayApiKey: effectiveRelayApiKey,
            onSetCookieReceived: { originURLString, setCookies in
                await liveSetter?(originURLString, setCookies)
            },
            onSilentSessionRenew: liveRenewer
        )

        let handshakeURLString = canonicalURLString
        let handshakeApiKey = effectiveRelayApiKey
        let handshakeCookie = trimmedCookie
        let activeEngine = kmpEngine
        if isRestoringSavedSession {
            if isDirectCloudAccountNegativeCached(originURLString: initialOriginPrefix, authUser: effectiveAuthUser) {
                await candidateClient.seedDirectCloudAccountUnavailable(true)
            }
        } else {
            clearDirectCloudAccountNegativeCache(originURLString: initialOriginPrefix, authUser: effectiveAuthUser)
            if hasFreshExplicitAuthCookies {
                await candidateClient.setSuppressSilentRenewalDuringHandshake(true)
            }
        }
        let engineLabel = activeEngine?.engineName ?? "Swift-URLSession"
        let cookieSummary = SAPISIDHashGenerator.summarizeCookieNames(handshakeCookie)
        let keySummary = handshakeApiKey.map { "len:\($0.count)" } ?? "none"
        Self.logCloudRelayDiagnostic(
            "Handshake start engine=\(engineLabel) origin=\(initialOriginPrefix) target=\(targetBadge) authUser=\(effectiveAuthUser ?? "auto") key=\(keySummary) ck=\(cookieSummary) restore=\(isRestoringSavedSession) strict=\(strictTargetMatch)"
        )
        if activeEngine != nil {
            // Subscribe to KMP connectionState before awaiting handshake so `onRelayResolved`
            // (~1 RTT) immediately updates the top host pill from placeholder to real hostname.
            startKmpConnectionStateSubscriptionIfNeeded()
        }

        do {
            let handshake: BackendHandshakeResult = try await withThrowingTaskGroup(of: BackendHandshakeResult.self) { group in
                group.addTask {
                    if let activeEngine {
                        return try await activeEngine.connectCloudRelay(
                            relayURLString: handshakeURLString,
                            sessionCookie: handshakeCookie,
                            authUser: effectiveAuthUser,
                            resolvedInstanceUuid: resolvedInstanceUuid,
                            relayApiKey: handshakeApiKey,
                            hostName: hostName,
                            isRestoringSavedSession: isRestoringSavedSession,
                            strictTargetMatch: strictTargetMatch
                        )
                    } else {
                        return try await candidateClient.verifyConnection(
                            allowCrossHostFallback: !strictTargetMatch,
                            onRelayResolved: { [weak self] selected, allInstances, matchedAuthUser in
                                await MainActor.run {
                                    guard let self, self.hostSwitchGeneration == generation else { return }
                                    self.applySwiftRelayResolvedProgress(
                                        selected: selected,
                                        allInstances: allInstances,
                                        matchedAuthUser: matchedAuthUser,
                                        originPrefix: initialOriginPrefix
                                    )
                                }
                            }
                        )
                    }
                }
                group.addTask {
                    try await Task.sleep(nanoseconds: 28_000_000_000)
                    let diag: String = {
                        if let activeEngine {
                            let kmpDiag = activeEngine.lastHandshakeDiagnostic
                            if !kmpDiag.isEmpty {
                                return kmpDiag
                            }
                            return "engine=\(activeEngine.engineName) origin=\(initialOriginPrefix) key=\(keySummary) ck=\(cookieSummary) trace=no-kmp-trace"
                        }
                        return candidateClient.currentHandshakeDiagnostic()
                    }()
                    throw AntigravityRPCError.httpError(
                        statusCode: 504,
                        body: "Cloud Relay handshake timed out after 28s. Check Google / VPN reachability or tap Sign in with Google. [\(diag)]"
                    )
                }
                guard let first = try await group.next() else {
                    throw AntigravityRPCError.httpError(statusCode: 504, body: "Cloud Relay handshake cancelled")
                }
                group.cancelAll()
                return first
            }
            guard self.hostSwitchGeneration == generation else { return false }

            let finalHostName = handshake.resolvedHostname ?? hostName
            let finalUuid = handshake.resolvedInstanceUuid ?? hostInstance.instanceId
            let finalAuthUser = handshake.resolvedAuthUser ?? effectiveAuthUser ?? "0"
            let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
            if await candidateClient.hasObservedDirectCloudAccountUnavailable() {
                recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: finalAuthUser)
                if let effectiveAuthUser, effectiveAuthUser != finalAuthUser {
                    recordDirectCloudAccountUnavailable(originURLString: originPrefix, authUser: effectiveAuthUser)
                }
            } else if handshake.isCloudReachable {
                clearDirectCloudAccountNegativeCache(originURLString: originPrefix, authUser: finalAuthUser)
            }
            let finalRelayURL = URL(string: "\(originPrefix)/r/\(finalUuid)") ?? url
            let handshakeApiKey = handshake.resolvedRelayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
            let kmpSavedApiKey: String? = (kmpEngine != nil && (handshakeApiKey?.isEmpty != false))
                ? await secretStore.loadCredentials()?.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines)
                : nil
            let candidateApiKey = await candidateClient.currentRelayApiKey()
            let finalRelayApiKey = (handshakeApiKey?.isEmpty == false ? handshakeApiKey : nil)
                ?? candidateApiKey
                ?? effectiveRelayApiKey
                ?? (kmpSavedApiKey?.isEmpty == false ? kmpSavedApiKey : nil)

            Self.logCloudRelayDiagnostic(
                "Handshake OK engine=\(engineLabel) host=\(finalHostName) online=\(handshake.isSelectedHostOnline) instances=\(handshake.availableRelayInstances.count) workspaces=\(handshake.workspaces.count) summaries=\(handshake.summaries.count) authUser=\(finalAuthUser) latencyMs=\(handshake.latencyMs)"
            )

            if kmpEngine != nil {
                await candidateClient.seedRelayState(
                    resolvedInstanceUuid: finalUuid,
                    authUser: finalAuthUser,
                    relayApiKey: finalRelayApiKey,
                    relayInstances: handshake.availableRelayInstances,
                    cloudConversationIds: handshake.summaries.filter(\.isCloud).map(\.cascadeId)
                )
            }

            let verifiedHost = RemoteHostInstance(
                instanceId: finalUuid,
                hostname: finalHostName,
                version: handshake.serverVersion,
                channel: .cloudRelay,
                endpointURL: finalRelayURL,
                isOnline: handshake.isSelectedHostOnline,
                latencyMs: handshake.latencyMs
            )

            availableRelayInstances = handshake.availableRelayInstances
            activeAuthUser = finalAuthUser
            applyVerifiedLiveConnection(
                host: verifiedHost,
                client: candidateClient,
                handshake: handshake
            )
            startKmpSummarySubscriptionIfNeeded()

            // Sync all Cloud Relay instances (online & offline) into `hosts` so Home reflects per-device reachability
            let activeRelayInst = handshake.availableRelayInstances.first(where: { $0.uuid == finalUuid })
            syncRelayInstancesToHosts(
                handshake.availableRelayInstances,
                latencyMs: handshake.latencyMs,
                preferredActiveInstance: activeRelayInst,
                persistKeychainIfChanged: false
            )

            if let finalRelayApiKey,
               !finalRelayApiKey.isEmpty,
               !SAPISIDHashGenerator.isLoopbackOrigin(originPrefix) {
                await secretStore.saveRelayWebApiKey(finalRelayApiKey, forOrigin: originPrefix)
            }

            let hasMultipleLocalHosts = pairedLocalHosts.count > 1
            if strictTargetMatch {
                selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                persistSelectedHostScope()
            } else if isRestoringSavedSession {
                if let savedScope = loadPersistedSelectedHostScope() {
                    selectedHostScope = savedScope
                    reconcileSelectedHostScopeWithHosts()
                } else if hasMultipleLocalHosts {
                    selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                    persistSelectedHostScope()
                } else {
                    selectedHostScope = .allHosts
                }
            } else if hasMultipleLocalHosts && initialInstanceId != "auto" {
                selectedHostScope = .localHost(id: finalUuid, name: finalHostName)
                persistSelectedHostScope()
            } else {
                selectedHostScope = .allHosts
            }

            if !handshake.isSelectedHostOnline {
                isLiveBackendConnected = false
                isCloudOnline = handshake.isCloudReachable
                var offlineHost = verifiedHost
                offlineHost.isOnline = false
                activeHost = offlineHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
                    hosts[idx] = offlineHost
                }
                let isLocalHostScope: Bool = {
                    if case .localHost = selectedHostScope { return true }
                    return false
                }()
                if handshake.isCloudReachable && !isLocalHostScope {
                    connectionStatusText = "Cloud Online · Local hosts offline"
                    connectionErrorText = nil
                } else {
                    connectionStatusText = "Offline · \(finalHostName)"
                    connectionErrorText = "\(finalHostName) is currently offline. Ensure Remote Control is enabled on that machine."
                }
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: 0,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
            }

            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            isPresentingCloudReauthSheet = false
            shouldClearCookiesOnNextCloudReauth = false

            // Browser Cookie Jar (`WKWebsiteDataStore`) is the single persisted source of truth;
            // never duplicate Google session cookies into Keychain or overwrite live WebKit cookies
            // with the unused pre-handshake Swift `candidateClient` snapshot.
            let savedCredentials = SavedBackendCredentials(
                endpointURLString: finalRelayURL.absoluteString,
                channel: .cloudRelay,
                hostname: finalHostName,
                sessionCookie: nil,
                authUser: finalAuthUser,
                resolvedInstanceUuid: finalUuid,
                relayApiKey: finalRelayApiKey
            ).sanitizedForCloudRelayStorage(stripSessionCookie: true)
            persistPairedHostLaunchHint(from: savedCredentials)
            await secretStore.saveCredentials(savedCredentials)

            if let deepLinkConv, !deepLinkConv.isEmpty {
                selectCascade(deepLinkConv)
            }
            return true
        } catch let AntigravityRPCError.unauthorized(reason) {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake Unauthorized engine=\(engineLabel) reason=\(reason)")
            if !SAPISIDHashGenerator.isLoopbackOrigin(initialOriginPrefix) {
                await secretStore.clearRelayWebApiKey(forOrigin: initialOriginPrefix)
            }
            isCloudReauthRequired = true
            // Preserve `accounts.google.com` SSO cookies in WebKit so re-sign-in is 1-tap or silent
            // (users still have the explicit "Reset Cookies" button inside the sign-in sheet).
            shouldClearCookiesOnNextCloudReauth = false
            let errMsg = "Google session unauthorized: please sign in again. (\(reason))"
            if isRestoringSavedSession {
                await applyOfflinePairedSession(
                    host: hostInstance,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Google Sign-In Expired"
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Google Sign-In Expired"
            }
            if !isVerificationMode && hasPairedBackend {
                isPresentingCloudReauthSheet = true
            }
            return false
        } catch let AntigravityRPCError.httpError(code, body) {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake HTTP error engine=\(engineLabel) status=\(code) detail=\(body)")
            let errMsg = "Cloud Relay error (\(code)): \(body)"
            let offlineHost = (activeHost.channel == .cloudRelay
                && activeHost.instanceId != "unpaired"
                && activeHost.hostname != "Antigravity Desktop"
                && !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname))
                ? activeHost
                : hostInstance
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: offlineHost,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(offlineHost.hostname)"
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Cloud Relay Handshake Failed"
            }
            return false
        } catch {
            guard self.hostSwitchGeneration == generation else { return false }
            Self.logCloudRelayDiagnostic("Handshake failed engine=\(engineLabel) error=\(error.localizedDescription)")
            let errMsg = "Cloud Relay handshake failed: \(error.localizedDescription)"
            let offlineHost = (activeHost.channel == .cloudRelay
                && activeHost.instanceId != "unpaired"
                && activeHost.hostname != "Antigravity Desktop"
                && !RemoteHostInstance.isRawUuidPlaceholder(activeHost.hostname))
                ? activeHost
                : hostInstance
            if isRestoringSavedSession || (hasPairedBackend && !wasOptimisticInitial) {
                await applyOfflinePairedSession(
                    host: offlineHost,
                    client: candidateClient,
                    errorText: errMsg,
                    statusText: "Offline · \(offlineHost.hostname)"
                )
            } else {
                if wasOptimisticInitial {
                    isOptimisticInitialPairing = false
                    hasPairedBackend = false
                }
                isLiveBackendConnected = false
                connectionLifecyclePhase = .disconnected
                connectionErrorText = errMsg
                connectionStatusText = "Cloud Relay Disconnected"
            }
            return false
        }
    }

    /// Immediately aborts any in-flight pairing/reconnect UI spinner so the user can retry or sign in again.
    public func cancelPendingConnectionAttempt() {
        hostSwitchGeneration &+= 1
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        isConnectingToBackend = false
        isSwitchingHost = false
        if stepPollingTask == nil {
            isLoadingSteps = false
            isSyncingLatestSteps = false
        }
        if isOptimisticInitialPairing && !isLiveBackendConnected {
            isOptimisticInitialPairing = false
            hasPairedBackend = false
        }
        if !isLiveBackendConnected && connectionLifecyclePhase == .connecting {
            connectionLifecyclePhase = .disconnected
        }
        if connectionStatusText.hasPrefix("Pairing") || connectionStatusText.hasPrefix("Connecting") || connectionStatusText.hasPrefix("Resolving") {
            connectionStatusText = hasPairedBackend ? "Offline · \(activeHost.hostname)" : "Not Connected"
        }
    }

    /// Enters Offline Interactive Demo Mode populated with rich sample projects, conversations,
    /// structured questions, implementation plan, and turn diffs — zero network activity required.
    public func enterInteractiveDemoMode() {
        let demo = Self.makeESDDVerificationStore()
        hosts = demo.hosts
        activeHost = demo.activeHost
        projects = demo.projects
        workspaces = demo.workspaces
        selectedWorkspaceUri = demo.selectedWorkspaceUri
        selectedProjectId = demo.projects.first?.id ?? ""
        summaries = demo.summaries
        automations = demo.automations
        contextCandidates = demo.contextCandidates
        questionSteps = demo.questionSteps
        activeQuestionStepIndex = demo.activeQuestionStepIndex
        planChanges = demo.planChanges
        planComments = demo.planComments
        activeCascadeId = demo.activeCascadeId
        stepsByCascadeId = demo.stepsByCascadeId
        activeArtifacts = demo.activeArtifacts
        activeTurnDiffs = demo.activeTurnDiffs
        selectedDiffTurn = demo.selectedDiffTurn
        selectedDiffFileIndex = demo.selectedDiffFileIndex
        activeLineCommentDraft = demo.activeLineCommentDraft
        selectedModelConfig = demo.selectedModelConfig
        availableModels = demo.availableModels
        usageQuota = demo.usageQuota
        userDisplayName = demo.userDisplayName
        customizations = demo.customizations
        customizationsLoadPhase = .loaded
        customizationsErrorMessage = nil
        customizationsHostName = demo.activeHost.hostname
        customizationsScopeKey = "global"
        isRefreshingCustomizations = false
        hasLiveCustomizationsCatalog = false
        isVerificationMode = true
        isInteractiveDemoMode = true
        composerAttachments = []
        clearAllComposerDrafts(clearPersisted: false)
        isInitialSessionCheckComplete = true
        hasPairedBackend = true
        isLiveBackendConnected = true
        isCloudOnline = true
        isConnectingToBackend = false
        connectionErrorText = nil
        connectionLifecyclePhase = .onlineIdle
        connectionStatusText = "Offline Demo · Sample Workspace"
        lastPingLatencyMs = demo.activeHost.latencyMs
        selectedHostScope = .allHosts
        selectedTab = .agents
        activeRoute = .tabRoot
    }

    /// Cleanly exits Offline Interactive Demo Mode, clearing sample fixtures and restoring
    /// live networking readiness so the user can pair a real Desktop or Cloud Relay host.
    public func exitInteractiveDemoMode() async {
        await disconnectBackendAndClearKeychain()
    }

    public func disconnectBackendAndClearKeychain() async {
        let prevOrigin = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        let prevAuth = activeAuthUser
        clearDirectCloudAccountNegativeCache(originURLString: prevOrigin, authUser: prevAuth)
        clearDirectCloudAccountNegativeCache(originURLString: prevOrigin, authUser: "0")
        let wasInteractiveDemo = isInteractiveDemoMode
        isInteractiveDemoMode = false
        if wasInteractiveDemo {
            isVerificationMode = false
        }
        hostSwitchGeneration &+= 1
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        kmpConnectionStateTask?.cancel()
        kmpConnectionStateTask = nil
        kmpChatDeliveryStateTask?.cancel()
        kmpChatDeliveryStateTask = nil
        kmpTrackedFailedSendCascadeIds.removeAll()
        kmpPendingOutboxCount = 0
        retryingOutboxByCascadeId.removeAll()
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        cancelAllSummaryStreams()
        cancelConversationPreload()
        preloadPersistDebounceTask?.cancel()
        preloadPersistDebounceTask = nil
        pendingPersistHostKeys.removeAll()
        settledEmptyTitleCascadeIds.removeAll()
        preloadAttemptedAtByCascadeId.removeAll()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        activeForegroundStepSyncCount = 0
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        isLoadingSteps = false
        isSyncingLatestSteps = false
        for task in inFlightPreloadTasksByCascadeId.values {
            task.cancel()
        }
        inFlightPreloadTasksByCascadeId.removeAll()
        syncedStepsMarkerByCascadeId.removeAll()
        pendingOptimisticTurnsByCascadeId.removeAll()
        confirmedServerStepsByCascadeId.removeAll()
        inFlightSwiftOutboxIds.removeAll()
        displayItemsCacheByCascadeId.removeAll()
        migratedCascadeIdByDraftId.removeAll()
        selectedProjectIsFallback = false
        networkMonitor.stop()
        hasPairedBackend = false
        isLiveBackendConnected = false
        isCloudOnline = false
        isConnectingToBackend = false
        isOptimisticInitialPairing = false
        isSwitchingHost = false
        activeRefreshCount = 0
        isRefreshingSummaries = false
        selectedHostScope = .allHosts
        if !isVerificationMode {
            preferencesStore.set(nil, forKey: Self.selectedHostScopeDefaultsKey)
            clearPersistedSelectedProjects()
            clearPairedHostLaunchHint()
        }
        cloudAgentWarmingUp = false
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        backgroundPollCounter = 0
        lastBackendActivityAt = .distantPast
        lastRelayTopologyProbeAt = .distantPast
        lastFullSyncAt = .distantPast
        lastCloudActiveSyncAt = .distantPast
        lastBackgroundedAt = nil
        hasIncompleteSummarySync = false
        lastStreamReopenAttemptAt = .distantPast
        pendingOutboxCount = 0
        connectionLifecyclePhase = .disconnected
        lastAutomationsSyncAt = nil
        isLoadingAutomations = false
        isMutatingAutomation = false
        automationsErrorText = nil
        isAutomationsAuthExpired = false
        resetCloudTriggerAuthState()
        hostCapabilitiesByKey.removeAll()
        compatibilityNoticeText = nil
        isCloudReauthRequired = false
        isPresentingCloudReauthSheet = false
        shouldClearCookiesOnNextCloudReauth = false
        pendingDraftConversation = nil
        composerWorkflowCommand = nil
        optimisticActiveUntilByCascadeId.removeAll()
        syncedConfigCascadeIds.removeAll()
        locallyCreatedEmptyCascadeIds.removeAll()
        rpcClient = nil
        lastPingLatencyMs = nil
        availableRelayInstances = []
        connectionErrorText = nil
        connectionStatusText = "Not Connected"
        for task in inFlightHostRefreshTasks.values {
            task.cancel()
        }
        inFlightHostRefreshTasks.removeAll()
        refreshingHostScopeKeys.removeAll()
        isRefreshingRelayHosts = false
        if !isVerificationMode {
            hasLiveCustomizationsCatalog = false
            hosts = []
            projects = []
            workspaces = []
            summaries = []
            automations = []
            customizations = .empty
            customizationsLoadPhase = .idle
            customizationsErrorMessage = nil
            customizationsHostName = nil
            customizationsScopeKey = nil
            isRefreshingCustomizations = false
            stepsByCascadeId = [:]
            recentlyCreatedCascadeExpiryById.removeAll()
            knownCloudCascadeIds.removeAll()
            optimisticActiveUntilByCascadeId.removeAll()
            lastFailedSendByCascadeId.removeAll()
            activeArtifacts = []
            activeTurnDiffs = []
            turnDiffLoadFailure = nil
            planChanges = []
            planComments = []
            composerAttachments = []
            clearAllComposerDrafts(clearPersisted: !wasInteractiveDemo)
            selectedProjectId = ""
            selectedWorkspaceUri = ""
            activeCascadeId = ""
            activeRoute = .tabRoot
            userDisplayName = nil
            availableModels = CascadeModelConfig.liveDefaultCatalog
            selectedModelConfig = CascadeModelConfig.liveDefaultCatalog[0]
            availableAgents = ["Default"]
            hasLiveModelCatalog = false
            isRefreshingModels = false
            accountPlanDisplayName = nil
            isStarterOrFreeTier = false
            upgradeSubscriptionUri = nil
            conversationPermissionPresets.removeAll()
            draftLocalPermissionOverride = nil
            draftRemotePermissionOverride = nil
            markPermissionsHostDisconnected()
            syncedPermissionHostName = nil
            permissionSyncError = nil
        }
        preferencesStore.set(nil, forKey: Self.userDisplayNameDefaultsKey)
        _ = await projectionStore.drainOutbox()
        await projectionStore.clearCachedProjections()
        await secretStore.clearCredentials()
        await liveCookieCleaner?()
        await kmpEngine?.disconnectAndClearCredentials()
    }

    // MARK: - Connection Diagnostics & Short-Background Grace Window

    public func recordConnectionDiagnostic(code: String, detail: String) {
        let sanitized = Self.sanitizeDiagnosticDetail(detail)
        let event = ConnectionDiagnosticEvent(
            timestamp: Date(),
            code: String(code.trimmingCharacters(in: .whitespacesAndNewlines).prefix(40)),
            detail: sanitized
        )
        recentConnectionDiagnostics.append(event)
        if recentConnectionDiagnostics.count > 25 {
            recentConnectionDiagnostics.removeFirst(recentConnectionDiagnostics.count - 25)
        }
    }

    public func connectionDiagnosticsReport() -> String {
        var lines: [String] = []
        if let kmpReport = kmpEngine?.connectionDiagnosticsReport,
           !kmpReport.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append(kmpReport)
        } else {
            let channelLabel = activeHost.channel == .cloudRelay ? "Cloud Relay" : "Direct LAN"
            let transportLabel: String = {
                if isUsingShortPollingFallback { return "HTTP Short-Polling Fallback" }
                if isSummaryStreamHealthy { return "Push Stream Active" }
                if isLiveBackendConnected { return "Unary HTTP / Reconnecting Stream" }
                return "Idle"
            }()
            let networkLabel = !isDeviceNetworkReachable
                ? "Unavailable"
                : (isNetworkExpensiveOrConstrained ? "Cellular / Constrained" : "Reachable")
            lines.append("Channel: \(channelLabel)")
            lines.append("Status: \(connectionStatusText)")
            lines.append("Transport: \(transportLabel)")
            lines.append("Network: \(networkLabel) | Suspended: \(isNetworkingSuspended)")
        }
        if !recentConnectionDiagnostics.isEmpty {
            let now = Date()
            lines.append("iOS Session Events (\(recentConnectionDiagnostics.count)):")
            for event in recentConnectionDiagnostics.reversed() {
                let ageSec = max(0, Int(now.timeIntervalSince(event.timestamp)))
                lines.append("  [-\(ageSec)s] \(event.code): \(event.detail)")
            }
        }
        return lines.joined(separator: "\n")
    }

    internal static func sanitizeDiagnosticDetail(_ raw: String) -> String {
        var text = raw
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let patterns: [(String, String)] = [
            ("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+", "$1=[redacted]"),
            ("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+", "$1=[redacted]"),
            ("AIza[0-9A-Za-z_\\-]{20,}", "[api-key-redacted]"),
            ("(?i)Bearer\\s+[A-Za-z0-9._\\-]+", "Bearer [redacted]")
        ]
        for (pattern, replacement) in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern) {
                let range = NSRange(text.startIndex..<text.endIndex, in: text)
                text = regex.stringByReplacingMatches(in: text, options: [], range: range, withTemplate: replacement)
            }
        }
        return String(text.prefix(140))
    }

    /// Cancels any pending short-background suspension timer (e.g. user switched back within 12s).
    public func cancelPendingBackgroundSuspension() {
        pendingBackgroundSuspensionTask?.cancel()
        pendingBackgroundSuspensionTask = nil
    }

    /// Defers background networking suspension by `shortBackgroundGraceSeconds` (12s default)
    /// so brief app switches (2FA, messaging, copy-paste) keep warm HTTP/2 connections and push
    /// streams alive without triggering cold reconnects.
    public func scheduleBackgroundSuspensionWithGrace(onSuspended: (@MainActor () -> Void)? = nil) {
        guard !isVerificationMode else {
            onSuspended?()
            return
        }
        guard !isNetworkingSuspended else {
            onSuspended?()
            return
        }
        cancelPendingBackgroundSuspension()
        let grace = shortBackgroundGraceSeconds
        guard grace > 0 else {
            suspendNetworkingForBackground()
            onSuspended?()
            return
        }
        recordConnectionDiagnostic(code: "bg-grace-start", detail: "Holding warm connection for \(Int(grace))s")
        pendingBackgroundSuspensionTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(grace * 1_000_000_000))
            guard let self, !Task.isCancelled else { return }
            self.pendingBackgroundSuspensionTask = nil
            self.suspendNetworkingForBackground()
            onSuspended?()
        }
    }

    /// Triggers a throttled, non-blocking recovery probe when the user interacts with host controls
    /// while the session is sitting in `offlineBackoff`, so they never stare at a stale countdown.
    public func triggerPassiveOfflineRecoveryIfNeeded(minIntervalSeconds: TimeInterval = 3.0) {
        guard !isVerificationMode,
              hasPairedBackend,
              !isNetworkingSuspended,
              !isConnectingToBackend,
              isDeviceNetworkReachable,
              !isCloudReauthRequired,
              connectionLifecyclePhase.isOfflineBackoff else {
            return
        }
        let now = Date()
        guard now.timeIntervalSince(lastPassiveOfflineRecoveryAttemptAt) >= minIntervalSeconds else {
            return
        }
        lastPassiveOfflineRecoveryAttemptAt = now
        recordConnectionDiagnostic(code: "passive-recovery", detail: "User interaction accelerated offline backoff")
        Task { [weak self] in
            await self?.reconnectNow(userInitiated: false)
        }
    }

    // MARK: - Foreground / Screen-Off Lifecycle & Network Path Control

    /// Immediately suspends all streams, heartbeats, backoff timers, step polling, and `NWPathMonitor`
    /// when the device locks, sleeps, or enters the background so battery & radio overhead is zero.
    public func suspendNetworkingForBackground() {
        cancelPendingBackgroundSuspension()
        guard !isVerificationMode else { return }
        guard !isNetworkingSuspended else { return }
        lastBackgroundedAt = Date()
        flushPendingStepsPersistence()
        isNetworkingSuspended = true
        recordConnectionDiagnostic(code: "bg-suspend", detail: "Suspended streams and timers for background")
        hostSwitchTask?.cancel()
        hostSwitchTask = nil
        for task in inFlightHostRefreshTasks.values {
            task.cancel()
        }
        inFlightHostRefreshTasks.removeAll()
        refreshingHostScopeKeys.removeAll()
        kmpConnectionStateTask?.cancel()
        kmpConnectionStateTask = nil
        kmpChatDeliveryStateTask?.cancel()
        kmpChatDeliveryStateTask = nil
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        cancelAllSummaryStreams()
        cancelConversationPreload()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil
        isLoadingSteps = false
        isSyncingLatestSteps = false
        networkMonitor.stop()
        kmpEngine?.onBackground()
        if hasPairedBackend || isLiveBackendConnected {
            connectionLifecyclePhase = .suspended
        }
    }

    /// Resumes connectivity cleanly when the screen unlocks or the app returns to `.active`:
    /// performs a single fresh reconciliation pass and restarts push streams + low-power scheduler.
    public func resumeNetworkingFromForeground() async {
        cancelPendingBackgroundSuspension()
        guard !isVerificationMode else { return }
        let wasSuspended = isNetworkingSuspended
        let backgroundElapsed = lastBackgroundedAt.map { Date().timeIntervalSince($0) } ?? .infinity
        lastBackgroundedAt = nil
        isNetworkingSuspended = false
        if backgroundElapsed >= 15.0 {
            markAllStepCachesStaleForRevalidation()
        }
        recordConnectionDiagnostic(code: "fg-resume", detail: "Resuming foreground networking (wasSuspended=\(wasSuspended))")
        startNetworkPathMonitoringIfNeeded()

        if isPresentingCloudReauthSheet {
            isSyncingLatestSteps = false
            return
        }

        // If user was actively viewing a conversation (or arrived via Dynamic Island / notification),
        // show an immediate syncing indicator on Frame 0, reset any stale post-background HTTP/2
        // transport pool first so the first RPC does not stall on a zombie socket, and kick off step
        // sync in parallel without waiting behind full workspace/summary reconciliation.
        var foregroundChatCascadeId: String? = nil
        if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
            if isUnsentLocalNewConversation(cid) {
                isLoadingSteps = false
                isSyncingLatestSteps = false
            } else {
                foregroundChatCascadeId = cid
                if (stepsByCascadeId[cid] ?? []).isEmpty {
                    isLoadingSteps = true
                }
                if hasPairedBackend && isDeviceNetworkReachable {
                    isSyncingLatestSteps = true
                }
            }
        }

        // A brief (< 25s) resume that was still online keeps the warm pool, unless the user returns
        // straight into a conversation, where the first step sync must not stall on a zombie socket.
        let keepsWarmPoolOnBriefResume = wasSuspended
            && backgroundElapsed < briefBackgroundResumeWindowSeconds
            && isLiveBackendConnected
            && activeHost.isOnline
            && foregroundChatCascadeId == nil
        let didResetPoolEarly = wasSuspended && hasPairedBackend && isDeviceNetworkReachable
            && !keepsWarmPoolOnBriefResume
        if didResetPoolEarly {
            await kmpEngine?.resetTransportConnectionPool(reason: "foreground", force: true)
            await rpcClient?.resetTransportConnectionPool(reason: "foreground", force: true)
        }

        // Only resume step sync here when a live client is already active. When a full session restore
        // is needed, wait for restore to finish (below) so we don't fire a doomed sync only to cancel and
        // restart it immediately.
        let needsSessionRestore = hasPairedBackend
            && !isConnectingToBackend
            && (rpcClient == nil || (kmpEngine?.hasActiveBackendClient == false))
        if let cid = foregroundChatCascadeId, !needsSessionRestore {
            let isEmpty = (stepsByCascadeId[cid] ?? []).isEmpty
            syncStepsForCascade(
                cid,
                pollUntilIdle: true,
                forceRefresh: isEmpty,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        }

        await kmpEngine?.onForeground()
        await hydratePersistedDeliveryState()
        refreshTrackedPullRequestStatuses(forceRefresh: false)
        if kmpEngine != nil && (hasPairedBackend || isLiveBackendConnected) {
            startKmpConnectionStateSubscriptionIfNeeded()
            startKmpSummarySubscriptionIfNeeded()
        }

        guard hasPairedBackend else {
            isSyncingLatestSteps = false
            return
        }
        guard !isConnectingToBackend else { return }

        if rpcClient == nil || (kmpEngine?.hasActiveBackendClient == false) {
            _ = await restoreSavedBackendSession()
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty, !isUnsentLocalNewConversation(cid) {
                let isEmpty = (stepsByCascadeId[cid] ?? []).isEmpty
                syncStepsForCascade(
                    cid,
                    pollUntilIdle: true,
                    forceRefresh: isEmpty,
                    showLatestSyncIndicator: isSyncingLatestSteps
                )
            } else {
                isSyncingLatestSteps = false
            }
            return
        }

        guard isDeviceNetworkReachable else {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            isSyncingLatestSteps = false
            return
        }

        reconnectAttemptCount = 0
        nextReconnectAt = nil
        let isBriefOnlineResume = wasSuspended
            && backgroundElapsed < briefBackgroundResumeWindowSeconds
            && isLiveBackendConnected
            && activeHost.isOnline
            && isDeviceNetworkReachable
        if wasSuspended && !isBriefOnlineResume {
            connectionLifecyclePhase = .connecting
        }
        if !didResetPoolEarly && ((wasSuspended && !isBriefOnlineResume) || !isLiveBackendConnected) {
            await rpcClient?.resetTransportConnectionPool(reason: "foreground", force: wasSuspended)
            await kmpEngine?.resetTransportConnectionPool(reason: "foreground", force: wasSuspended)
        }
        if activeHost.channel == .cloudRelay && !isCloudReauthRequired {
            Task { [weak self] in
                await self?.triggerProactiveCloudSessionRenewalIfStale()
            }
        }

        let shouldBackgroundSyncAutomations: Bool = {
            if selectedTab == .automations { return true }
            guard let lastSync = lastAutomationsSyncAt else { return true }
            return Date().timeIntervalSince(lastSync) >= 120.0
        }()
        let shouldSkipBriefFullSync = isBriefOnlineResume
            && selectedTab != .automations
            && Date().timeIntervalSince(lastFullSyncAt) < briefResumeSkipFullSyncSeconds
        if !shouldSkipBriefFullSync {
            await refreshWorkspacesAndSummaries(
                forceFullSync: !isBriefOnlineResume,
                includeAutomations: shouldBackgroundSyncAutomations,
                verifyRelayEndToEnd: !isBriefOnlineResume && activeHost.channel != .cloudRelay
            )
        }
        if userDisplayName == nil &&
            (activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost) {
            Task { [weak self] in
                await self?.refreshUserProfile()
            }
        }
        if !localPermissionSyncedFromHost &&
            (activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost) {
            Task { [weak self] in
                await self?.refreshPermissionSettings()
            }
        }
        startSummarySubscriptionStream(preserveKmpStream: true)

        if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
            syncStepsForCascade(
                cid,
                pollUntilIdle: true,
                forceRefresh: true,
                cancelInFlight: false,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        }
    }

    /// Immediately resets exponential backoff and attempts a fresh connection + sync.
    /// Used by `Reconnect Now`, pull-to-refresh, `NWPathMonitor` recovery, and chat retry buttons.
    public func reconnectNow(userInitiated: Bool = true, includeAutomations: Bool = false) async {
        guard !isVerificationMode else { return }
        if isNetworkingSuspended {
            isNetworkingSuspended = false
            startNetworkPathMonitoringIfNeeded()
        }
        guard hasPairedBackend else { return }

        if !userInitiated && isConnectingToBackend {
            return
        }

        if !userInitiated && !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            return
        }

        reconnectAttemptCount = 0
        consecutiveSyncFailures = 0
        nextReconnectAt = nil
        lastStreamReopenAttemptAt = .distantPast
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        connectionLifecyclePhase = .connecting

        if rpcClient == nil || isCloudReauthRequired || (kmpEngine?.hasActiveBackendClient == false) {
            let ok = await restoreSavedBackendSession()
            if !ok && userInitiated && isCloudReauthRequired && !isVerificationMode {
                isPresentingCloudReauthSheet = true
            }
            return
        }

        let resetReason = userInitiated ? "user_reconnect" : "auto_reconnect"
        await rpcClient?.resetTransportConnectionPool(reason: resetReason, force: userInitiated)
        await kmpEngine?.resetTransportConnectionPool(reason: resetReason, force: userInitiated)

        await refreshWorkspacesAndSummaries(
            forceFullSync: true,
            includeAutomations: includeAutomations || selectedTab == .automations,
            verifyRelayEndToEnd: true
        )
        startSummarySubscriptionStream()

        if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
            syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
        }
    }

    internal func startNetworkPathMonitoringIfNeeded() {
        guard !isVerificationMode, !isNetworkingSuspended else { return }
        networkMonitor.start { [weak self] status in
            Task { @MainActor [weak self] in
                self?.handleNetworkPathChange(status)
            }
        }
    }

    internal func handleNetworkPathChange(_ status: NetworkReachabilityStatus) {
        let previous = lastNetworkStatus
        lastNetworkStatus = status
        isDeviceNetworkReachable = status.isSatisfied
        isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained

        guard !isVerificationMode, !isNetworkingSuspended, hasPairedBackend else { return }

        if !status.isSatisfied {
            // Device lost IP connectivity (e.g. elevator / Airplane Mode): stop all timers & streams (0 packets)
            recordConnectionDiagnostic(code: "network-lost", detail: "Device network path unsatisfied")
            cancelAllSummaryStreams()
            kmpEngine?.stopSummaryStream()
            summaryPollingTask?.cancel()
            summaryPollingTask = nil
            stepPollingTask?.cancel()
            stepPollingTask = nil
            isLiveBackendConnected = false
            isCloudOnline = false
            lastPingLatencyMs = nil
            nextReconnectAt = nil
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            connectionErrorText = "iPhone is offline. Waiting for Wi-Fi or cellular network..."
            return
        }

        // Network transitioned from unsatisfied -> satisfied, OR switched interfaces (Wi-Fi <-> 5G)
        let recoveredFromNoNetwork = (previous == .unsatisfied)
        let interfaceSwitched: Bool = {
            guard let prevFp = previous?.interfaceFingerprint,
                  let nextFp = status.interfaceFingerprint else {
                return false
            }
            return prevFp != nextFp
        }()

        if recoveredFromNoNetwork || interfaceSwitched {
            recordConnectionDiagnostic(
                code: recoveredFromNoNetwork ? "network-recovered" : "network-handoff",
                detail: "Path \(status.interfaceFingerprint ?? "unknown") (expensive=\(status.isExpensiveOrConstrained))"
            )
            cancelAllSummaryStreams()
            let settleSeconds = interfaceSwitched ? networkHandoffSettleSeconds : 0.0
            Task { [weak self] in
                if settleSeconds > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(settleSeconds * 1_000_000_000))
                }
                guard let self, !Task.isCancelled, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { return }
                await self.reconnectNow(userInitiated: false)
            }
        }
    }

    internal func applyOfflinePairedSession(
        host: RemoteHostInstance,
        client: AntigravityRPCClient,
        errorText: String,
        statusText: String
    ) async {
        var offlineHost = host
        offlineHost.isOnline = false
        activeHost = offlineHost
        if let existingIdx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId }) {
            hosts[existingIdx] = offlineHost
        } else {
            hosts.insert(offlineHost, at: 0)
        }

        let wasInESDDDemoState = !hasPairedBackend
        isOptimisticInitialPairing = false
        isLoadingSteps = false
        isSyncingLatestSteps = false
        hasPairedBackend = true
        isLiveBackendConnected = false
        isCloudOnline = false
        lastPingLatencyMs = nil
        rpcClient = client
        reconnectAttemptCount = 0
        connectionErrorText = errorText
        connectionStatusText = statusText
        pendingOutboxCount = await projectionStore.loadPendingOutbox().count

        if isNetworkingSuspended {
            connectionLifecyclePhase = .suspended
        } else if !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
        } else {
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        }

        if wasInESDDDemoState || (summaries.isEmpty && projects.isEmpty) {
            let shards = await projectionStore.loadAllHostProjections()
            let savedKnownHosts = await projectionStore.loadKnownHosts()
            for savedHost in savedKnownHosts where savedHost.instanceId != "unpaired" && !savedHost.instanceId.isEmpty {
                if !hosts.contains(where: { $0.instanceId == savedHost.instanceId }) {
                    var offlinePeer = savedHost
                    offlinePeer.isOnline = false
                    hosts.append(offlinePeer)
                }
            }
            if availableRelayInstances.isEmpty {
                let relayHosts = hosts.filter { $0.channel == .cloudRelay && $0.instanceId != "unpaired" }
                if !relayHosts.isEmpty {
                    availableRelayInstances = relayHosts.map { h in
                        RelayInstanceInfo(uuid: h.instanceId, name: h.hostname, version: h.version, status: .disconnected)
                    }
                }
            }

            var cachedProjects: [ProjectWorkspace] = []
            var cachedCloudProjects: [ProjectWorkspace] = []
            for shard in shards {
                for proj in shard.projects where !Self.esddFixtureProjectIds.contains(proj.id) {
                    var copy = proj
                    if copy.runtime != .cloud && copy.originInstanceUuid == nil {
                        copy.originInstanceUuid = shard.instanceId ?? offlineHost.instanceId
                        if copy.hostName.isEmpty || copy.hostName == "MacBook Pro" || copy.hostName == "Desktop" {
                            copy.hostName = shard.hostname.isEmpty ? offlineHost.hostname : shard.hostname
                        }
                    }
                    cachedProjects.append(copy)
                    if copy.runtime == .cloud && !copy.isNoProject {
                        cachedCloudProjects.append(copy)
                    }
                }
            }
            var knownCloudProjectIds = Set<String>()
            for cp in cachedCloudProjects {
                if !cp.id.isEmpty { knownCloudProjectIds.insert(cp.id.lowercased()) }
                if let cpid = cp.cloudProjectId, !cpid.isEmpty { knownCloudProjectIds.insert(cpid.lowercased()) }
            }
            var cachedSummariesById: [String: CascadeSummary] = [:]
            for shard in shards {
                for s in shard.summaries where !Self.esddFixtureCascadeIds.contains(s.cascadeId)
                    && !Self.isUnsentPersistedLocalDraft(s) {
                    var copy = shard.isCloud
                        ? s
                        : Self.healCachedLocalShardSummary(s, knownCloudProjectIds: knownCloudProjectIds)
                    if !copy.isCloud && copy.originInstanceUuid == nil {
                        copy.originInstanceUuid = shard.instanceId ?? offlineHost.instanceId
                        copy.originHostName = copy.originHostName ?? (shard.hostname.isEmpty ? offlineHost.hostname : shard.hostname)
                    }
                    if let existing = cachedSummariesById[copy.cascadeId] {
                        if copy.updatedAt > existing.updatedAt || copy.stepCount > existing.stepCount {
                            cachedSummariesById[copy.cascadeId] = copy
                        }
                    } else {
                        cachedSummariesById[copy.cascadeId] = copy
                    }
                }
            }

            var hydratedSummaries = cachedSummariesById.values.sorted { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                return lhs.cascadeId < rhs.cascadeId
            }
            if !cachedProjects.isEmpty || !hydratedSummaries.isEmpty {
                projects = Self.reconcileLiveProjects(
                    workspaces: [],
                    summaries: &hydratedSummaries,
                    existingProjects: cachedProjects,
                    hostName: offlineHost.hostname,
                    cloudProjects: cachedCloudProjects
                )
                summaries = hydratedSummaries
            } else {
                projects = []
                summaries = []
            }
            workspaces = []
            if wasInESDDDemoState {
                stepsByCascadeId = [:]
            }
            automations = (await projectionStore.loadAutomations()).filter {
                !Self.esddFixtureAutomationIds.contains($0.id)
            }
            if let savedScope = loadPersistedSelectedHostScope() {
                selectedHostScope = savedScope
                reconcileSelectedHostScopeWithHosts()
            }
            if wasInESDDDemoState || selectedProjectId.isEmpty {
                selectedProjectId = ""
                selectedWorkspaceUri = ""
                selectedProjectIsFallback = true
            }
            reconcileSelectedProjectForCurrentHostScope()
            activeCascadeId = summaries.first?.cascadeId ?? ""
        } else if let savedScope = loadPersistedSelectedHostScope() {
            selectedHostScope = savedScope
            reconcileSelectedHostScopeWithHosts()
            reconcileSelectedProjectForCurrentHostScope()
        }

        if offlineHost.channel == .cloudRelay {
            let offlineRelayInstances: [RelayInstanceInfo] = {
                if !availableRelayInstances.isEmpty {
                    return availableRelayInstances.map { $0.withStatus(.disconnected) }
                }
                return hosts
                    .filter { $0.channel == .cloudRelay && $0.instanceId != "unpaired" }
                    .map { RelayInstanceInfo(uuid: $0.instanceId, name: $0.hostname, version: $0.version, status: .disconnected) }
            }()
            let cachedCloudIds = summaries.filter(\.isCloud).map(\.cascadeId)
            await client.seedRelayState(
                resolvedInstanceUuid: offlineHost.instanceId,
                authUser: activeAuthUser,
                relayApiKey: nil,
                relayInstances: offlineRelayInstances,
                cloudConversationIds: cachedCloudIds
            )
        }

        startKmpConnectionStateSubscriptionIfNeeded()
        startSummarySubscriptionStream()
    }

    internal static func isBackendOfflineError(_ error: Error) -> Bool {
        if error is CancellationError {
            return false
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint:
                return true
            case .httpError(let statusCode, _):
                return statusCode == -1 || statusCode == 502 || statusCode == 503 || statusCode == 504
            case .decodingError, .interactionRejected:
                return false
            }
        }
        if error is URLError {
            return true
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain || nsErr.domain == NSPOSIXErrorDomain {
            return true
        }
        return false
    }

    /// Distinguishes genuine offline / host-unregistered transport drops (which should queue in Durable Outbox)
    /// from online request timeouts (`URLError.timedOut` / `408` / `504 timed out`), `413` oversized payloads,
    /// and `401/403` auth failures (which must surface an immediate error banner + one-tap Retry CTA).
    internal static func shouldQueueSendFailureInOutbox(
        _ error: Error,
        isDeviceNetworkReachable: Bool
    ) -> Bool {
        if error is CancellationError {
            return false
        }
        if !isDeviceNetworkReachable {
            return true
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint, .decodingError, .interactionRejected:
                return false
            case .httpError(let statusCode, let body):
                if statusCode == 408 || statusCode == 413 {
                    return false
                }
                if statusCode == 504 && Self.isOnlineRequestTimeoutMessage(body) {
                    return false
                }
                return statusCode == -1 || statusCode == 502 || statusCode == 503 || statusCode == 504
            }
        }
        if let urlErr = error as? URLError {
            switch urlErr.code {
            case .timedOut, .cancelled, .badURL, .unsupportedURL:
                return false
            default:
                return true
            }
        }
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain {
            return nsErr.code != NSURLErrorTimedOut && nsErr.code != NSURLErrorCancelled
        }
        if nsErr.domain == NSPOSIXErrorDomain {
            return true
        }
        return false
    }

    private static func isOnlineRequestTimeoutMessage(_ raw: String) -> Bool {
        let lower = raw.lowercased()
        if lower.contains("connect timed out") || lower.contains("connection timed out") {
            return false
        }
        return lower.contains("antigravity cloud timed out")
            || lower.contains("the request timed out")
            || lower.contains("request timeout")
            || lower.contains("deadline exceeded")
            || lower.contains("timed out")
            || lower.contains("timeout")
    }

    /// Marks a specific local Desktop host offline (without clobbering other healthy peer hosts) and
    /// transitions `activeHost` / `isLiveBackendConnected` offline when that host is currently active.
    internal func markLocalHostOffline(
        instanceUuid: String?,
        hostname: String? = nil,
        error: Error
    ) {
        guard hasPairedBackend || isLiveBackendConnected else { return }
        let trimmedUuid = instanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let targetMatchesActive = (trimmedUuid.isEmpty && trimmedName.isEmpty)
            || (!trimmedUuid.isEmpty && activeHost.instanceId == trimmedUuid)
            || (!trimmedName.isEmpty && activeHost.hostname == trimmedName)

        if !trimmedUuid.isEmpty || !trimmedName.isEmpty {
            for idx in hosts.indices {
                if (!trimmedUuid.isEmpty && hosts[idx].instanceId == trimmedUuid)
                    || (!trimmedName.isEmpty && hosts[idx].hostname == trimmedName) {
                    hosts[idx].isOnline = false
                }
            }
            availableRelayInstances = availableRelayInstances.map { inst in
                let matched = (!trimmedUuid.isEmpty && inst.uuid == trimmedUuid)
                    || (!trimmedName.isEmpty && inst.name == trimmedName)
                return matched ? inst.withStatus(.disconnected) : inst
            }
        }

        if targetMatchesActive {
            let hasOtherOnlinePeers = hosts.contains(where: { $0.instanceId != activeHost.instanceId && $0.isOnline })
                || availableRelayInstances.contains(where: { $0.uuid != activeHost.instanceId && $0.status.isReachable })
            markBackendOffline(
                error: error,
                preservePeerOnlineStates: hasOtherOnlinePeers,
                preserveCloudOnline: activeHost.channel == .cloudRelay && isCloudOnline
            )
        }
    }

    internal func markBackendOffline(
        error: Error,
        preservePeerOnlineStates: Bool = false,
        preserveCloudOnline: Bool = false
    ) {
        guard hasPairedBackend || isLiveBackendConnected else { return }
        cancelAllSummaryStreams()
        isLiveBackendConnected = false

        let isAuthError: Bool = {
            if case AntigravityRPCError.unauthorized = error { return true }
            return false
        }()
        if isAuthError && activeHost.channel == .cloudRelay {
            isCloudReauthRequired = true
            shouldClearCookiesOnNextCloudReauth = false
        }
        let nextCloudOnline = preserveCloudOnline
            && isDeviceNetworkReachable
            && !isAuthError
            && activeHost.channel == .cloudRelay
            && isCloudOnline
            && !isCloudReauthRequired
        isCloudOnline = nextCloudOnline
        if !nextCloudOnline {
            lastPingLatencyMs = nil
        }

        var updatedHost = activeHost
        updatedHost.isOnline = false
        activeHost = updatedHost
        if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[idx] = updatedHost
        }
        if !preservePeerOnlineStates && (updatedHost.channel == .cloudRelay || !isDeviceNetworkReachable) {
            for idx in hosts.indices where hosts[idx].channel == updatedHost.channel || !isDeviceNetworkReachable {
                hosts[idx].isOnline = false
            }
            availableRelayInstances = availableRelayInstances.map { inst in
                RelayInstanceInfo(
                    uuid: inst.uuid,
                    name: inst.name,
                    version: inst.version,
                    supportsChunking: inst.supportsChunking,
                    status: .disconnected,
                    updatedAt: inst.updatedAt
                )
            }
        }

        let isLocalHostScope: Bool = {
            if case .localHost = selectedHostScope { return true }
            return false
        }()
        if nextCloudOnline && !isLocalHostScope {
            connectionErrorText = nil
            connectionStatusText = "Cloud Online · Local hosts offline"
        } else if isAuthError && updatedHost.channel == .cloudRelay {
            connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            connectionStatusText = "Google Sign-In Expired"
        } else {
            connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            connectionStatusText = "Offline · \(updatedHost.hostname)"
        }

        if isNetworkingSuspended {
            connectionLifecyclePhase = .suspended
        } else if !isDeviceNetworkReachable {
            connectionLifecyclePhase = .noNetwork
        } else {
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: reconnectAttemptCount,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
        }
    }

    internal func markBackendReconnected(forceReconnectedActions: Bool = false) {
        let wasOffline = forceReconnectedActions || !isLiveBackendConnected || !activeHost.isOnline
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        lastBackendActivityAt = Date()
        isDeviceNetworkReachable = true
        hasPairedBackend = true
        isLiveBackendConnected = true
        isCloudOnline = true
        isCloudReauthRequired = false
        isAutomationsAuthExpired = false
        shouldClearCookiesOnNextCloudReauth = false
        connectionErrorText = nil

        var updatedHost = activeHost
        updatedHost.isOnline = true
        activeHost = updatedHost
        if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[idx] = updatedHost
        }
        if updatedHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            availableRelayInstances = availableRelayInstances.map { inst in
                if inst.uuid == updatedHost.instanceId && !inst.status.isReachable {
                    return inst.withStatus(.connected)
                }
                return inst
            }
        }
        connectionStatusText = "Connected · \(updatedHost.hostname)"
        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle

        if wasOffline && !isNetworkingSuspended {
            lastStreamReopenAttemptAt = .distantPast
            settledEmptyTitleCascadeIds.removeAll()
            preloadAttemptedAtByCascadeId.removeAll()
            ensureActiveSummaryStreamRunning()
            if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
            }
            flushNextQueuedMessageIfIdle()
            scheduleConversationPreload()
            Task { [weak self] in
                await self?.replayPendingOutbox()
                if self?.hasLiveModelCatalog == false {
                    await self?.refreshModelCatalog()
                }
                if self?.userDisplayName == nil {
                    await self?.refreshUserProfile()
                }
                if self?.liveSlashCommands == nil {
                    await self?.refreshSlashCommands()
                }
            }
        }
    }

    internal static func isMisclassifiedLocalSummary(
        _ existing: CascadeSummary,
        comparedTo incoming: CascadeSummary
    ) -> Bool {
        guard !incoming.isCloud else { return false }
        let incomingLocalId = incoming.localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let existingCloudId = existing.cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !incomingLocalId.isEmpty && !existingCloudId.isEmpty
            && incomingLocalId.caseInsensitiveCompare(existingCloudId) == .orderedSame {
            return true
        }
        return !existing.cascadeId.contains("/")
            && existing.originInstanceUuid?.isEmpty == false
            && AntigravityCloudDetector.isSyntheticUuidCloudUri(
                existing.workspaceUri,
                matchingId: existingCloudId.isEmpty ? nil : existingCloudId
            )
    }

    internal static func healCachedLocalShardSummary(
        _ summary: CascadeSummary,
        knownCloudProjectIds: Set<String>
    ) -> CascadeSummary {
        guard !summary.cascadeId.contains("/"),
              let rawCpid = summary.cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawCpid.isEmpty,
              AntigravityCloudDetector.isStandardHyphenatedUuid(rawCpid),
              !knownCloudProjectIds.contains(rawCpid.lowercased()) else {
            return summary
        }
        let hasSyntheticUri = summary.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || AntigravityCloudDetector.isSyntheticUuidCloudUri(summary.workspaceUri, matchingId: rawCpid)
        guard hasSyntheticUri else { return summary }
        var healed = summary
        healed.isCloud = false
        healed.localProjectId = healed.localProjectId ?? rawCpid
        healed.cloudProjectId = nil
        healed.workspaceUri = ""
        healed.projectSlug = AntigravityCloudDetector.noProjectDisplayName
        healed.branchName = ""
        return healed
    }

    internal static func normalizeNoProjectSummary(_ s: inout CascadeSummary) {
        guard !esddFixtureCascadeIds.contains(s.cascadeId) else { return }
        if let cpid = s.cloudProjectId, AntigravityCloudDetector.nonSentinelCloudProjectId(cpid) == nil {
            s.cloudProjectId = nil
        }
        let strippedSlug = AntigravityCloudDetector.stripProjectScopePrefix(s.projectSlug)
        let hasSyntheticUuidSlug = AntigravityCloudDetector.isStandardHyphenatedUuid(strippedSlug)
            && (s.workspaceUri.isEmpty || AntigravityCloudDetector.isSyntheticUuidCloudUri(s.workspaceUri))
        if hasSyntheticUuidSlug {
            let hasCloudPrefix = s.projectSlug.lowercased().hasPrefix("cloud:")
            s.projectSlug = hasCloudPrefix
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            s.workspaceUri = ""
            s.branchName = ""
            return
        }
        guard (s.cloudProjectId ?? "").isEmpty else { return }
        if AntigravityCloudDetector.isGenericContainerURI(s.workspaceUri) {
            s.workspaceUri = ""
        }
        let isScratch = AntigravityCloudDetector.isPlaygroundScratchURI(s.workspaceUri)
        if AntigravityCloudDetector.isNoProjectSlug(s.projectSlug) || isScratch {
            let hasCloudPrefix = s.projectSlug.lowercased().hasPrefix("cloud:")
            s.projectSlug = hasCloudPrefix
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            s.branchName = ""
            if !isScratch && s.workspaceUri.isEmpty == false && AntigravityCloudDetector.isGenericContainerURI(s.workspaceUri) {
                s.workspaceUri = ""
            }
        }
    }

    internal static func reconcileLiveProjects(
        workspaces: [WorkspaceInfo],
        summaries: inout [CascadeSummary],
        existingProjects: [ProjectWorkspace],
        hostName: String,
        cloudProjects: [ProjectWorkspace] = []
    ) -> [ProjectWorkspace] {
        let validCloudProjects = cloudProjects.filter { !$0.isNoProject }
        let nonDemoExisting = existingProjects.filter { existing in
            guard !esddFixtureProjectIds.contains(existing.id) else { return false }
            if existing.isNoProject {
                if AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId) != nil {
                    return true
                }
                return existing.name == AntigravityCloudDetector.noProjectDisplayName
            }
            return true
        }
        var expandedById: [String: Bool] = [:]
        var existingById: [String: ProjectWorkspace] = [:]
        for p in nonDemoExisting {
            expandedById[p.id] = p.isExpandedInHome
            existingById[p.id] = p
        }

        let cloudProjByName = Dictionary(grouping: validCloudProjects, by: \.name)

        func baseSlug(for rawSlug: String) -> String {
            AntigravityCloudDetector.stripProjectScopePrefix(rawSlug)
        }

        func localHostKey(for s: CascadeSummary) -> String {
            if let uuid = s.originInstanceUuid, !uuid.isEmpty { return uuid }
            if let hName = s.originHostName, !hName.isEmpty { return hName }
            return ""
        }

        func partitionLocalIndicesByHost(_ indices: [Int]) -> [(hostKey: String, indices: [Int])] {
            var nonEmptyKeys = Set<String>()
            for idx in indices {
                let key = localHostKey(for: summaries[idx])
                if !key.isEmpty {
                    nonEmptyKeys.insert(key)
                }
            }
            // Keep single-host summaries unified even when mixed with legacy untagged entries
            // (`originInstanceUuid == nil`) so a single Mac never splits into two project sections.
            if nonEmptyKeys.count <= 1 {
                return [(nonEmptyKeys.first ?? "", indices)]
            }
            var order: [String] = []
            var grouped: [String: [Int]] = [:]
            for idx in indices {
                let key = localHostKey(for: summaries[idx])
                if grouped[key] == nil {
                    order.append(key)
                    grouped[key] = [idx]
                } else {
                    grouped[key]?.append(idx)
                }
            }
            return order.map { ($0, grouped[$0] ?? []) }
        }

        // Link Cloud summaries (by projectId, workspaceUri, or owner/repo label) to their canonical Cloud project,
        // resolve local summaries with `localProjectId` (and empty `workspaceUri`) to their local project,
        // and normalize unassigned / legacy `"workspace"` / `"outside-of-project"` / `"No Project"` / scratch playground summaries to `"Recents"`.
        for idx in summaries.indices {
            if let cp = AntigravityRPCClient.matchCloudProject(for: summaries[idx], cloudProjects: validCloudProjects) {
                summaries[idx].isCloud = true
                summaries[idx].cloudProjectId = cp.cloudProjectId ?? cp.id
                summaries[idx].projectSlug = cp.name
                summaries[idx].workspaceUri = cp.workspaceUri
                summaries[idx].originHostName = "Antigravity"
            } else if !summaries[idx].isCloud,
                      summaries[idx].workspaceUri.isEmpty,
                      let lid = summaries[idx].localProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !lid.isEmpty {
                let sOrigin = summaries[idx].originInstanceUuid
                if let matchedWs = workspaces.first(where: { ws in
                    !ws.isCloud
                        && ws.localProjectId?.caseInsensitiveCompare(lid) == .orderedSame
                        && (sOrigin == nil || ws.originInstanceUuid == nil || ws.originInstanceUuid == sOrigin)
                }) {
                    summaries[idx].projectSlug = matchedWs.displayName
                    summaries[idx].workspaceUri = matchedWs.workspaceUri
                    if summaries[idx].branchName.isEmpty {
                        summaries[idx].branchName = matchedWs.activeBranch
                    }
                } else if let matchedProj = nonDemoExisting.first(where: { proj in
                    !proj.isNoProject
                        && proj.runtime != .cloud
                        && proj.localProjectId?.caseInsensitiveCompare(lid) == .orderedSame
                        && (sOrigin == nil || proj.originInstanceUuid == nil || proj.originInstanceUuid == sOrigin)
                }) {
                    summaries[idx].projectSlug = matchedProj.name
                    summaries[idx].workspaceUri = matchedProj.workspaceUri
                    if summaries[idx].branchName.isEmpty {
                        summaries[idx].branchName = matchedProj.activeBranch
                    }
                } else {
                    normalizeNoProjectSummary(&summaries[idx])
                }
            } else {
                normalizeNoProjectSummary(&summaries[idx])
            }
        }

        func preferredCloudUri(_ primary: String?, _ secondary: String) -> String {
            if let p = primary, !p.isEmpty {
                let pHasOwner = AntigravityCloudDetector.extractCloudLocationLabel(p)?.contains("/") == true
                let sHasOwner = AntigravityCloudDetector.extractCloudLocationLabel(secondary)?.contains("/") == true
                if !pHasOwner && sHasOwner {
                    return secondary
                }
                return p
            }
            return secondary
        }

        var orderedBaseSlugs: [String] = []
        var seenBaseSlugs = Set<String>()
        for s in summaries {
            let raw = baseSlug(for: s.projectSlug)
            let b = AntigravityCloudDetector.isNoProjectSlug(raw)
                ? AntigravityCloudDetector.noProjectDisplayName
                : raw
            if !b.isEmpty && seenBaseSlugs.insert(b).inserted {
                orderedBaseSlugs.append(b)
            }
        }

        let wsByName = Dictionary(grouping: workspaces, by: \.displayName)
        var reconciled: [ProjectWorkspace] = []
        var knownIds = Set<String>()

        func appendLocalHostGroups(
            canonicalName: String,
            isNoProj: Bool,
            localIndices: [Int],
            matchingWorkspaces: [WorkspaceInfo],
            cloudWs: WorkspaceInfo?,
            allowCloudOnlyFallback: Bool
        ) {
            let hostGroups = partitionLocalIndicesByHost(localIndices)
            let isMultiHostLocal = hostGroups.count > 1
            let singleLocalWs = matchingWorkspaces.first(where: { !$0.isCloud })

            for (hostKey, groupIndices) in hostGroups {
                guard let firstIdx = groupIndices.first else { continue }
                let firstLocal = summaries[firstIdx]
                let groupOriginHost = groupIndices.compactMap { summaries[$0].originHostName }.first(where: { !$0.isEmpty })
                let groupOriginUuid = groupIndices.compactMap { summaries[$0].originInstanceUuid }.first(where: { !$0.isEmpty })
                let projectId = (isMultiHostLocal && !hostKey.isEmpty)
                    ? "host:\(hostKey):\(canonicalName)"
                    : canonicalName

                for idx in groupIndices {
                    summaries[idx].projectSlug = projectId
                }

                let matchedLocalWs = matchingWorkspaces.first(where: { ws in
                    guard !ws.isCloud else { return false }
                    if let wsUuid = ws.originInstanceUuid, !wsUuid.isEmpty,
                       let sUuid = groupOriginUuid, !sUuid.isEmpty {
                        return wsUuid == sUuid
                    }
                    if let wsHost = ws.originHostName, !wsHost.isEmpty,
                       let sHost = groupOriginHost, !sHost.isEmpty {
                        return wsHost == sHost
                    }
                    return !isMultiHostLocal
                }) ?? (isMultiHostLocal ? nil : singleLocalWs)

                let isWsCloudOnly = allowCloudOnlyFallback
                    && !isMultiHostLocal
                    && !isNoProj
                    && (cloudWs != nil && matchedLocalWs == nil && AntigravityCloudDetector.isCloudWorkspaceURI(firstLocal.workspaceUri))
                let effectiveUri = isNoProj
                    ? ""
                    : ((isWsCloudOnly ? cloudWs?.workspaceUri : matchedLocalWs?.workspaceUri) ?? firstLocal.workspaceUri)
                let effectiveBranch = isNoProj ? "" : (matchedLocalWs?.activeBranch ?? firstLocal.branchName)
                let resolvedLocalHost = groupOriginHost ?? matchedLocalWs?.originHostName ?? hostName
                let resolvedOriginUuid = groupOriginUuid ?? matchedLocalWs?.originInstanceUuid
                let resolvedLocalProjId: String? = (isNoProj || isWsCloudOnly)
                    ? nil
                    : (groupIndices.compactMap { summaries[$0].localProjectId }.first(where: { !$0.isEmpty })
                        ?? matchedLocalWs?.localProjectId
                        ?? existingById[projectId]?.localProjectId
                        ?? existingById[canonicalName]?.localProjectId)
                let pathDisplay = isNoProj
                    ? "Unassigned · \(resolvedLocalHost)"
                    : effectiveUri.replacingOccurrences(of: "file://", with: "")

                if knownIds.insert(projectId).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: projectId,
                            name: canonicalName,
                            pathDisplay: pathDisplay,
                            workspaceUri: effectiveUri,
                            runtime: isWsCloudOnly ? .cloud : .macBookPro,
                            hostName: isWsCloudOnly ? "Cloud" : resolvedLocalHost,
                            activeBranch: effectiveBranch,
                            worktrees: isNoProj ? [] : (matchedLocalWs?.worktrees.isEmpty == false ? matchedLocalWs!.worktrees : [effectiveBranch]),
                            isExpandedInHome: expandedById[projectId] ?? expandedById[canonicalName] ?? true,
                            localProjectId: resolvedLocalProjId,
                            originInstanceUuid: resolvedOriginUuid
                        )
                    )
                }
            }
        }

        for slug in orderedBaseSlugs {
            let isNoProj = AntigravityCloudDetector.isNoProjectSlug(slug)
            let canonicalName = isNoProj ? AntigravityCloudDetector.noProjectDisplayName : slug
            let matchingIndices = summaries.indices.filter {
                let raw = baseSlug(for: summaries[$0].projectSlug)
                return isNoProj ? AntigravityCloudDetector.isNoProjectSlug(raw) : (raw == slug)
            }
            let cloudIndices = matchingIndices.filter { summaries[$0].isCloud }
            let localIndices = matchingIndices.filter { !summaries[$0].isCloud }

            let matchingWorkspaces = isNoProj ? [] : (wsByName[slug] ?? [])
            let cloudWs = matchingWorkspaces.first(where: \.isCloud)
            let matchedCloudProj = isNoProj ? nil : cloudProjByName[slug]?.first

            if !cloudIndices.isEmpty && !localIndices.isEmpty {
                // Both active local Mac chats and active Cloud chats exist for the same group (`slug` or `Conversations`):
                // keep local chats under `canonicalName` (or `host:<uuid>:<canonicalName>` across multiple Macs)
                // and separate Cloud chats under `cloud:<canonicalName>`.
                appendLocalHostGroups(
                    canonicalName: canonicalName,
                    isNoProj: isNoProj,
                    localIndices: localIndices,
                    matchingWorkspaces: matchingWorkspaces,
                    cloudWs: cloudWs,
                    allowCloudOnlyFallback: false
                )

                let cloudId = "cloud:\(canonicalName)"
                for idx in cloudIndices {
                    summaries[idx].projectSlug = cloudId
                }
                let firstCloud = summaries[cloudIndices[0]]
                let cloudUri = isNoProj
                    ? ""
                    : preferredCloudUri(matchedCloudProj?.workspaceUri ?? cloudWs?.workspaceUri, firstCloud.workspaceUri)
                let cloudBranch = isNoProj
                    ? ""
                    : (matchedCloudProj?.activeBranch ?? cloudWs?.activeBranch ?? firstCloud.branchName)
                let cloudPathDisplay = isNoProj ? "Antigravity Cloud · Unassigned" : cloudUri
                if knownIds.insert(cloudId).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: cloudId,
                            name: canonicalName,
                            pathDisplay: cloudPathDisplay,
                            workspaceUri: cloudUri,
                            runtime: .cloud,
                            hostName: "Cloud",
                            activeBranch: cloudBranch,
                            worktrees: isNoProj ? [] : (cloudWs?.worktrees.isEmpty == false ? cloudWs!.worktrees : [cloudBranch]),
                            isExpandedInHome: expandedById[cloudId] ?? true,
                            cloudProjectId: isNoProj ? nil : (matchedCloudProj?.cloudProjectId ?? matchedCloudProj?.id ?? firstCloud.cloudProjectId ?? existingById[cloudId]?.cloudProjectId),
                            originInstanceUuid: matchedCloudProj?.originInstanceUuid ?? firstCloud.originInstanceUuid
                        )
                    )
                }
            } else if !cloudIndices.isEmpty {
                for idx in cloudIndices {
                    summaries[idx].projectSlug = canonicalName
                }
                let firstCloud = summaries[cloudIndices[0]]
                let cloudUri = isNoProj
                    ? ""
                    : preferredCloudUri(matchedCloudProj?.workspaceUri ?? cloudWs?.workspaceUri, firstCloud.workspaceUri)
                let cloudBranch = isNoProj
                    ? ""
                    : (matchedCloudProj?.activeBranch ?? cloudWs?.activeBranch ?? firstCloud.branchName)
                let cloudPathDisplay = isNoProj ? "Antigravity Cloud · Unassigned" : cloudUri
                if knownIds.insert(canonicalName).inserted {
                    reconciled.append(
                        ProjectWorkspace(
                            id: canonicalName,
                            name: canonicalName,
                            pathDisplay: cloudPathDisplay,
                            workspaceUri: cloudUri,
                            runtime: .cloud,
                            hostName: "Cloud",
                            activeBranch: cloudBranch,
                            worktrees: isNoProj ? [] : (cloudWs?.worktrees.isEmpty == false ? cloudWs!.worktrees : [cloudBranch]),
                            isExpandedInHome: expandedById[canonicalName] ?? true,
                            cloudProjectId: isNoProj ? nil : (matchedCloudProj?.cloudProjectId ?? matchedCloudProj?.id ?? firstCloud.cloudProjectId ?? existingById[canonicalName]?.cloudProjectId),
                            originInstanceUuid: matchedCloudProj?.originInstanceUuid ?? firstCloud.originInstanceUuid
                        )
                    )
                }
            } else if !localIndices.isEmpty {
                appendLocalHostGroups(
                    canonicalName: canonicalName,
                    isNoProj: isNoProj,
                    localIndices: localIndices,
                    matchingWorkspaces: matchingWorkspaces,
                    cloudWs: cloudWs,
                    allowCloudOnlyFallback: true
                )
            }
        }

        // Append any open 0-conversation workspaces not yet represented above
        for ws in workspaces {
            let slug = ws.displayName
            guard !AntigravityCloudDetector.isNoProjectSlug(slug),
                  !AntigravityCloudDetector.isGenericContainerURI(ws.workspaceUri),
                  !AntigravityCloudDetector.isPlaygroundScratchURI(ws.workspaceUri) else {
                continue
            }
            let isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(ws.workspaceUri)
            if let existingIdx = reconciled.firstIndex(where: { existing in
                guard !existing.workspaceUri.isEmpty,
                      existing.workspaceUri.caseInsensitiveCompare(ws.workspaceUri) == .orderedSame,
                      (existing.runtime == .cloud) == isCloud else {
                    return false
                }
                if isCloud { return true }
                if let eUuid = existing.originInstanceUuid, !eUuid.isEmpty,
                   let wsUuid = ws.originInstanceUuid, !wsUuid.isEmpty {
                    return eUuid == wsUuid
                }
                if !existing.hostName.isEmpty,
                   let wsHost = ws.originHostName, !wsHost.isEmpty {
                    return existing.hostName == wsHost
                }
                return true
            }) {
                if !isCloud && (reconciled[existingIdx].localProjectId ?? "").isEmpty,
                   let wsLocalId = ws.localProjectId, !wsLocalId.isEmpty {
                    reconciled[existingIdx].localProjectId = wsLocalId
                }
                continue
            }
            let targetId: String
            if knownIds.contains(slug) {
                if isCloud,
                   let idx = reconciled.firstIndex(where: { $0.id == slug }),
                   !summaries.contains(where: { $0.projectSlug == slug && !$0.isCloud }) {
                    let mergedUri = preferredCloudUri(reconciled[idx].workspaceUri, ws.workspaceUri)
                    reconciled[idx].runtime = .cloud
                    reconciled[idx].hostName = "Cloud"
                    reconciled[idx].workspaceUri = mergedUri
                    reconciled[idx].pathDisplay = mergedUri
                    continue
                }
                if !isCloud, let wsKey = (ws.originInstanceUuid?.isEmpty == false ? ws.originInstanceUuid : ws.originHostName), !wsKey.isEmpty {
                    targetId = "host:\(wsKey):\(slug)"
                    guard !knownIds.contains(targetId) else { continue }
                } else {
                    continue
                }
            } else {
                targetId = slug
            }
            knownIds.insert(targetId)
            reconciled.append(
                ProjectWorkspace(
                    id: targetId,
                    name: slug,
                    pathDisplay: ws.workspaceUri.replacingOccurrences(of: "file://", with: ""),
                    workspaceUri: ws.workspaceUri,
                    runtime: isCloud ? .cloud : .macBookPro,
                    hostName: isCloud ? "Cloud" : (ws.originHostName ?? hostName),
                    activeBranch: ws.activeBranch,
                    worktrees: ws.worktrees.isEmpty ? [ws.activeBranch] : ws.worktrees,
                    isExpandedInHome: expandedById[targetId] ?? expandedById[slug] ?? true,
                    localProjectId: isCloud ? nil : (ws.localProjectId ?? existingById[targetId]?.localProjectId ?? existingById[slug]?.localProjectId),
                    originInstanceUuid: ws.originInstanceUuid
                )
            )
        }

        // Append any 0-conversation Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects
        for cp in validCloudProjects {
            let cpid = cp.cloudProjectId ?? cp.id
            if let existingIdx = reconciled.firstIndex(where: {
                $0.cloudProjectId == cpid
                    || ($0.runtime == .cloud && $0.name.caseInsensitiveCompare(cp.name) == .orderedSame)
                    || ($0.runtime == .cloud && !cp.workspaceUri.isEmpty && $0.workspaceUri.caseInsensitiveCompare(cp.workspaceUri) == .orderedSame)
            }) {
                reconciled[existingIdx].cloudProjectId = reconciled[existingIdx].cloudProjectId ?? cpid
                reconciled[existingIdx].originInstanceUuid = reconciled[existingIdx].originInstanceUuid ?? cp.originInstanceUuid
                continue
            }
            let targetId = knownIds.contains(cp.name) ? "cloud:\(cp.name)" : cp.name
            guard knownIds.insert(targetId).inserted else { continue }
            reconciled.append(
                ProjectWorkspace(
                    id: targetId,
                    name: cp.name,
                    pathDisplay: cp.workspaceUri,
                    workspaceUri: cp.workspaceUri,
                    runtime: .cloud,
                    hostName: "Cloud",
                    activeBranch: cp.activeBranch,
                    worktrees: [cp.activeBranch],
                    isExpandedInHome: expandedById[targetId] ?? true,
                    cloudProjectId: cpid,
                    originInstanceUuid: cp.originInstanceUuid
                )
            )
        }

        // Preserve any user-created empty projects from `existingById` if workspaces didn't report them yet
        if reconciled.isEmpty {
            return nonDemoExisting.map { existing in
                var copy = existing
                if copy.runtime == .macBookPro {
                    copy.hostName = hostName
                }
                return copy
            }
        }

        // Keep all named projects first (preserving recency order) and `No Project` sections cleanly at the bottom
        let namedProjects = reconciled.filter { !$0.isNoProject }
        let unassignedProjects = reconciled.filter(\.isNoProject)
        return namedProjects + unassignedProjects
    }

    /// Queries the connected `language_server` / `agy` daemon for live models, disabled/tier-locked models,
    /// dual-pool usage quota, custom agents, and Cloud GitHub repos (KMP-first when attached).
    public func refreshModelCatalog(forceRefresh: Bool = false) async {
        guard kmpEngine != nil || rpcClient != nil else { return }
        let canQueryLocalHost = activeHost.channel != .cloudRelay || isLiveBackendConnected || hasAnyOnlineLocalHost
        let canQueryCloudDirect = activeHost.channel == .cloudRelay
            && isDeviceNetworkReachable
            && isCloudOnline
            && !isCloudReauthRequired
        let preferCloud = (selectedHostScope == .antigravityCloud || isCloudOnlyConnected)
        if canQueryLocalHost || canQueryCloudDirect || forceRefresh {
            let shouldShowSpinner = forceRefresh || !hasLiveModelCatalog
            if shouldShowSpinner && !isRefreshingModels {
                isRefreshingModels = true
            }
            defer {
                if isRefreshingModels {
                    isRefreshingModels = false
                }
            }

            var resolvedResult: AntigravityRPCClient.LiveModelCatalogResult? = nil
            if let engine = kmpEngine {
                resolvedResult = await engine.fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: preferCloud)
            }
            if (resolvedResult == nil || resolvedResult?.isFromLiveServer == false),
               let client = rpcClient {
                let swiftResult = await client.fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: preferCloud)
                if swiftResult.isFromLiveServer || resolvedResult == nil {
                    resolvedResult = swiftResult
                }
            }

            if let result = resolvedResult {
                if let quota = result.usageQuota {
                    if usageQuota != quota {
                        usageQuota = quota
                    }
                    await projectionStore.saveUsageQuota(quota)
                }
                applyModelCatalogResult(result)
                if !isVerificationMode, result.isFromLiveServer, !result.models.isEmpty {
                    await projectionStore.saveModelCatalog(result)
                }
            }
        }

        if let client = rpcClient {
            let cloudRepos = await client.fetchCloudGitHubRepos()
            if !cloudRepos.isEmpty && availableGitHubRepos != cloudRepos {
                availableGitHubRepos = cloudRepos
            }
        }
    }

    public func applyModelCatalogResult(_ result: AntigravityRPCClient.LiveModelCatalogResult) {
        if let quota = result.usageQuota, usageQuota != quota {
            usageQuota = quota
        }
        if !result.isFromLiveServer && hasLiveModelCatalog {
            if !result.agents.isEmpty && availableAgents != result.agents {
                availableAgents = result.agents
            }
            return
        }
        guard !result.models.isEmpty else { return }
        if availableModels != result.models {
            availableModels = result.models
        }
        let nextAgents = result.agents.isEmpty ? ["Default"] : result.agents
        if availableAgents != nextAgents {
            availableAgents = nextAgents
        }
        if result.isFromLiveServer {
            if !hasLiveModelCatalog {
                hasLiveModelCatalog = true
            }
            if isStarterOrFreeTier != result.isStarterOrFreeTier {
                isStarterOrFreeTier = result.isStarterOrFreeTier
            }
        }
        if let planName = result.accountPlanDisplayName, !planName.isEmpty, accountPlanDisplayName != planName {
            accountPlanDisplayName = planName
        }
        if let upgradeUri = result.upgradeSubscriptionUri, !upgradeUri.isEmpty, upgradeSubscriptionUri != upgradeUri {
            upgradeSubscriptionUri = upgradeUri
        }

        let currentMode = selectedModelConfig.mode
        let currentPersona = nextAgents.contains(selectedModelConfig.agentPersona)
            ? selectedModelConfig.agentPersona
            : (nextAgents.first ?? "Default")

        let selectablePool = result.models.filter { !$0.isDisabled }
        let selectionCandidates = selectablePool.isEmpty ? result.models : selectablePool

        let matchedByPrevId = selectionCandidates.first(where: { $0.containsModelId(selectedModelConfig.modelId) })
        let matchedByDefault = result.defaultModelId.flatMap { defId in
            selectionCandidates.first(where: { $0.containsModelId(defId) })
        }
        let prevName = selectedModelConfig.canonicalDisplayName
        let matchedByName = selectionCandidates.first(where: {
            $0.canonicalDisplayName.caseInsensitiveCompare(prevName) == .orderedSame
        })
        let matchedModel = matchedByPrevId ?? matchedByDefault ?? matchedByName ?? selectionCandidates[0]

        let resolvedEffort: ThinkingEffortLevel = {
            if matchedModel.isOrchestrator || matchedModel.supportedEfforts.isEmpty {
                return matchedModel.isOrchestrator ? .high : matchedModel.effort
            }
            if matchedByPrevId != nil {
                if let variantEffort = matchedModel.effort(forVariantModelId: selectedModelConfig.modelId) {
                    return variantEffort
                }
                if matchedModel.supportedEfforts.contains(selectedModelConfig.effort) {
                    return selectedModelConfig.effort
                }
            } else if matchedByDefault != nil, let defId = result.defaultModelId,
                      let defVariantEffort = matchedModel.effort(forVariantModelId: defId) {
                return defVariantEffort
            } else if matchedByName != nil,
                      matchedModel.supportedEfforts.contains(selectedModelConfig.effort) {
                return selectedModelConfig.effort
            }
            return matchedModel.clampedEffort(matchedModel.effort)
        }()

        var nextConfig = matchedModel.selectingEffort(resolvedEffort)
        nextConfig.mode = matchedModel.isOrchestrator ? .planning : currentMode
        nextConfig.agentPersona = currentPersona
        if selectedModelConfig != nextConfig {
            selectedModelConfig = nextConfig
        }
    }

    /// Selects a model family first, resolving its initial effort within `option.supportedEfforts`
    /// and updating `modelId` to the exact upstream effort variant when applicable.
    public func selectModel(_ option: CascadeModelConfig) {
        guard !option.isDisabled else { return }
        let isSameFamily = option.containsModelId(selectedModelConfig.modelId)
        let targetEffort: ThinkingEffortLevel = {
            if option.isOrchestrator || option.supportedEfforts.isEmpty {
                return option.isOrchestrator ? .high : option.effort
            }
            if isSameFamily, option.supportedEfforts.contains(selectedModelConfig.effort) {
                return selectedModelConfig.effort
            }
            return option.clampedEffort(option.effort)
        }()
        var nextConfig = option.selectingEffort(targetEffort)
        nextConfig.mode = option.isOrchestrator ? .planning : selectedModelConfig.mode
        nextConfig.agentPersona = selectedModelConfig.agentPersona
        selectedModelConfig = nextConfig
    }

    /// Selects a thinking effort for the currently selected model family, rejecting efforts
    /// unsupported by that model and updating `modelId` / `isModelAlias` to the matching variant.
    public func selectThinkingEffort(_ effort: ThinkingEffortLevel) {
        guard !selectedModelConfig.isOrchestrator else { return }
        let family = availableModels.first(where: { $0.containsModelId(selectedModelConfig.modelId) }) ?? selectedModelConfig
        if !family.supportedEfforts.isEmpty && !family.supportedEfforts.contains(effort) {
            return
        }
        var nextConfig = family.selectingEffort(effort)
        nextConfig.mode = selectedModelConfig.mode
        nextConfig.agentPersona = selectedModelConfig.agentPersona
        selectedModelConfig = nextConfig
    }

    internal func applyRecordedConversationConfig(from step: CascadeStep) {
        guard step.recordedExecutionMode != nil || step.recordedModelId != nil else { return }
        let nextMode = step.recordedExecutionMode ?? selectedModelConfig.mode
        var matchedModel: CascadeModelConfig? = nil
        var matchedVariantEffort: ThinkingEffortLevel? = nil
        if let rawId = step.recordedModelId, !rawId.isEmpty {
            if let direct = availableModels.first(where: { $0.containsModelId(rawId) }) {
                matchedModel = direct
                matchedVariantEffort = direct.effort(forVariantModelId: rawId)
            } else {
                let normalized = AntigravityRPCClient.normalizeProtoModelEnum(rawId)
                matchedModel = availableModels.first(where: {
                    AntigravityRPCClient.normalizeProtoModelEnum($0.modelId) == normalized
                })
            }
        }
        if let m = matchedModel {
            var nextConfig = matchedVariantEffort.map { m.selectingEffort($0) } ?? m
            nextConfig.mode = m.isOrchestrator ? .planning : nextMode
            nextConfig.agentPersona = selectedModelConfig.agentPersona
            selectedModelConfig = nextConfig
        } else {
            selectedModelConfig.mode = nextMode
        }
    }

    internal func applyVerifiedLiveConnection(
        host: RemoteHostInstance,
        client: AntigravityRPCClient,
        handshake: BackendHandshakeResult
    ) {
        let wasAlreadyPaired = hasPairedBackend
        let hostOnline = handshake.isSelectedHostOnline
        let cloudOnline = (host.channel == .cloudRelay)
            ? (handshake.isCloudReachable || hostOnline)
            : hostOnline
        var updatedHost = host
        updatedHost.latencyMs = handshake.latencyMs
        updatedHost.isOnline = hostOnline
        if !handshake.serverVersion.isEmpty {
            updatedHost.version = handshake.serverVersion
        } else if let reported = handshake.hostCapabilities.reportedVersion, !reported.isEmpty {
            updatedHost.version = reported
        }
        activeHost = updatedHost
        if let existingIdx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
            hosts[existingIdx] = updatedHost
        } else {
            hosts.insert(updatedHost, at: 0)
        }
        rpcClient = client
        hostCapabilitiesByKey[handshake.hostCapabilities.hostKey] = handshake.hostCapabilities
        if !updatedHost.instanceId.isEmpty {
            hostCapabilitiesByKey[updatedHost.instanceId] = handshake.hostCapabilities
        }
        compatibilityNoticeText = nil
        Task { [weak self] in
            await self?.refreshHostCapabilitiesFromClient()
        }
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        lastBackendActivityAt = Date()
        lastStreamReopenAttemptAt = .distantPast
        isDeviceNetworkReachable = true
        isOptimisticInitialPairing = false
        hasPairedBackend = true
        isLiveBackendConnected = hostOnline
        isCloudOnline = cloudOnline
        lastPingLatencyMs = handshake.latencyMs
        connectionErrorText = nil
        if hostOnline {
            connectionStatusText = "Connected · \(updatedHost.hostname) · \(handshake.latencyMs)ms"
            connectionLifecyclePhase = .onlineIdle
        } else if cloudOnline && updatedHost.channel == .cloudRelay {
            connectionStatusText = "Cloud Online · Local hosts offline"
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        } else {
            connectionStatusText = "Offline · \(updatedHost.hostname)"
            let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                attempt: 0,
                isLowPowerMode: isLowPowerModeEnabled
            )
            connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: nextDelay)
        }

        let existingSummariesBeforeConnect = wasAlreadyPaired
            ? summaries.filter { !Self.esddFixtureCascadeIds.contains($0.cascadeId) }
            : []
        let existingProjectsBeforeConnect = wasAlreadyPaired
            ? projects.filter { !Self.esddFixtureProjectIds.contains($0.id) }
            : []
        let existingWorkspacesBeforeConnect = wasAlreadyPaired ? workspaces : []

        let hasExplicitAuthoritative = handshake.authoritativeSummaryInstanceUuids != nil
        let authoritativeLocalUuids = Set(handshake.effectiveAuthoritativeSummaryInstanceUuids)
        let hasExplicitAuthoritativeWorkspace = handshake.authoritativeWorkspaceInstanceUuids != nil
        let authoritativeWorkspaceLocalUuids = Set(handshake.effectiveAuthoritativeWorkspaceInstanceUuids)
        var refreshedSummaryHostKeys = Set<String>()
        var refreshedWorkspaceHostKeys = Set<String>()
        let hasLocalIncomingData = handshake.workspaces.contains(where: { !$0.isCloud })
            || handshake.summaries.contains(where: { !$0.isCloud })
        if handshake.initialSyncCompleted {
            if updatedHost.channel == .cloudRelay {
                if !authoritativeLocalUuids.isEmpty {
                    for uuid in authoritativeLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                        refreshedSummaryHostKeys.insert("host:\(uuid)")
                    }
                } else if !hasExplicitAuthoritative && hasLocalIncomingData {
                    for inst in handshake.availableRelayInstances where inst.status.isReachable {
                        refreshedSummaryHostKeys.insert("host:\(inst.uuid)")
                    }
                    if hostOnline && !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
                        refreshedSummaryHostKeys.insert("host:\(updatedHost.instanceId)")
                    }
                }
                if !authoritativeWorkspaceLocalUuids.isEmpty {
                    for uuid in authoritativeWorkspaceLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                        refreshedWorkspaceHostKeys.insert("host:\(uuid)")
                    }
                } else if !hasExplicitAuthoritativeWorkspace && hasLocalIncomingData {
                    for inst in handshake.availableRelayInstances where inst.status.isReachable {
                        refreshedWorkspaceHostKeys.insert("host:\(inst.uuid)")
                    }
                    if hostOnline && !updatedHost.instanceId.isEmpty && updatedHost.instanceId != "unpaired" {
                        refreshedWorkspaceHostKeys.insert("host:\(updatedHost.instanceId)")
                    }
                }
                if handshake.effectiveCloudSummariesSucceeded {
                    refreshedSummaryHostKeys.insert("cloud")
                    refreshedWorkspaceHostKeys.insert("cloud")
                } else if !handshake.cloudProjects.isEmpty {
                    refreshedWorkspaceHostKeys.insert("cloud")
                }
            } else {
                if hostOnline || !handshake.succeededInstanceUuids.isEmpty || hasLocalIncomingData {
                    let directKey = Self.projectionHostKey(
                        isCloud: false,
                        instanceId: updatedHost.instanceId,
                        hostname: updatedHost.hostname,
                        fallbackHostId: updatedHost.instanceId,
                        fallbackHostName: updatedHost.hostname
                    )
                    refreshedSummaryHostKeys.insert(directKey)
                    refreshedWorkspaceHostKeys.insert(directKey)
                }
                if handshake.effectiveCloudSummariesSucceeded {
                    refreshedSummaryHostKeys.insert("cloud")
                    refreshedWorkspaceHostKeys.insert("cloud")
                }
            }
        }
        let missingReachableSummaryHosts = updatedHost.channel == .cloudRelay && (
            !handshake.initialSyncCompleted
                || handshake.availableRelayInstances.contains(where: { $0.status.isReachable && !authoritativeLocalUuids.contains($0.uuid) })
        )
        hasIncompleteSummarySync = missingReachableSummaryHosts
        if !missingReachableSummaryHosts {
            lastFullSyncAt = Date()
        }

        let existingBeforeConnectById = Dictionary(
            existingSummariesBeforeConnect.map { ($0.cascadeId, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        var matchedExistingIds = Set<String>()
        let mergedIncomingSummaries: [CascadeSummary] = handshake.summaries.map { remote in
            var copy = remote
            let matchedExisting = existingBeforeConnectById[remote.cascadeId]
                ?? (remote.isCloud
                    ? existingSummariesBeforeConnect.first(where: {
                        $0.isCloud && AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, remote.cascadeId)
                    })
                    : nil)
            if let existing = matchedExisting {
                matchedExistingIds.insert(existing.cascadeId)
                if remote.isCloud {
                    let canonicalId = AntigravityCloudDetector.preferCanonicalCascadeId(
                        existingId: existing.cascadeId,
                        incomingId: remote.cascadeId
                    )
                    copy.cascadeId = canonicalId
                    if existing.cascadeId != canonicalId && activeCascadeId == existing.cascadeId {
                        activeCascadeId = canonicalId
                        if case .cascadeChat = activeRoute {
                            activeRoute = .cascadeChat(canonicalId)
                        }
                        if let cachedSteps = stepsByCascadeId.removeValue(forKey: existing.cascadeId),
                           stepsByCascadeId[canonicalId] == nil {
                            stepsByCascadeId[canonicalId] = cachedSteps
                        }
                    }
                }
                if existing.hasResolvedTitle && !copy.hasResolvedTitle {
                    copy.title = existing.title
                    copy.hasResolvedTitle = true
                }
                let existingWasMisclassifiedLocal = Self.isMisclassifiedLocalSummary(existing, comparedTo: remote)
                if existing.isCloud && !copy.isCloud && !existingWasMisclassifiedLocal {
                    copy.isCloud = true
                    copy.originHostName = "Antigravity"
                }
                copy.isPinned = resolveMergedPinState(
                    cascadeId: copy.cascadeId,
                    existingPinned: existing.isPinned,
                    incoming: remote
                )
                copy.isArchived = resolveMergedArchiveState(
                    existingArchived: existing.isArchived,
                    incoming: remote
                )
                copy.permissionPreset = resolveMergedPermissionPreset(
                    existingPreset: existing.permissionPreset,
                    incoming: remote
                )
                copy.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || remote.hasAuthoritativeAnnotations
                copy.stepCount = max(existing.stepCount, remote.stepCount)
                copy.currentStepIndex = max(1, copy.stepCount)
                copy.totalSteps = max(existing.totalSteps, copy.stepCount)
                copy.cloudProjectId = existingWasMisclassifiedLocal
                    ? nil
                    : (AntigravityCloudDetector.nonSentinelCloudProjectId(remote.cloudProjectId)
                        ?? AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId))
                copy.localProjectId = copy.isCloud ? nil : (remote.localProjectId ?? existing.localProjectId)
                copy.lastUserViewTime = [existing.lastUserViewTime, remote.lastUserViewTime].compactMap { $0 }.max()
                if copy.originInstanceUuid == nil {
                    copy.originInstanceUuid = existing.originInstanceUuid
                    copy.originHostName = copy.originHostName ?? existing.originHostName
                }
            }
            return copy
        }
        let incomingSummaryIds = Set(mergedIncomingSummaries.map(\.cascadeId))
        let oldestIncomingCloudDate = handshake.hasMoreCloudPages
            ? mergedIncomingSummaries.filter(\.isCloud).map(\.updatedAt).min()
            : nil
        let now = Date()
        let preservedOfflineSummaries = existingSummariesBeforeConnect.filter { existing in
            if incomingSummaryIds.contains(existing.cascadeId) || matchedExistingIds.contains(existing.cascadeId) {
                recentlyCreatedCascadeExpiryById.removeValue(forKey: existing.cascadeId)
                return false
            }
            if shouldPreserveLocalSummaryDuringRefresh(existing, now: now) {
                return true
            }
            if existing.isCloud, let oldestIncomingCloudDate, existing.updatedAt <= oldestIncomingCloudDate {
                return true
            }
            let key = Self.projectionHostKey(
                isCloud: existing.isCloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.originHostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return !refreshedSummaryHostKeys.contains(key)
        }
        let preservedOfflineProjects = existingProjectsBeforeConnect.filter { existing in
            let key = Self.projectionHostKey(
                isCloud: existing.runtime == .cloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.hostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return !refreshedWorkspaceHostKeys.contains(key)
        }
        let preservedOfflineWorkspaces = existingWorkspacesBeforeConnect.filter { existing in
            let key = Self.projectionHostKey(
                isCloud: existing.isCloud,
                instanceId: existing.originInstanceUuid,
                hostname: existing.originHostName,
                fallbackHostId: updatedHost.instanceId,
                fallbackHostName: updatedHost.hostname
            )
            return !refreshedWorkspaceHostKeys.contains(key)
        }

        let mergedWorkspaces = handshake.workspaces + preservedOfflineWorkspaces
        workspaces = mergedWorkspaces

        var sortedSummaries = (mergedIncomingSummaries + preservedOfflineSummaries).sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }
        let preservedCloudProjects = preservedOfflineProjects.filter { $0.runtime == .cloud && !$0.isNoProject }
        let nextProjects = Self.reconcileLiveProjects(
            workspaces: mergedWorkspaces,
            summaries: &sortedSummaries,
            existingProjects: preservedOfflineProjects,
            hostName: updatedHost.hostname,
            cloudProjects: handshake.cloudProjects.isEmpty ? preservedCloudProjects : handshake.cloudProjects
        )
        summaries = sortedSummaries
        projects = nextProjects
        if !wasAlreadyPaired && Self.esddFixtureProjectIds.contains(selectedProjectId) {
            selectedProjectId = ""
            selectedWorkspaceUri = ""
            selectedProjectIsFallback = true
        } else if selectedProjectId.isEmpty {
            selectedProjectIsFallback = true
        }
        reconcileSelectedProjectForCurrentHostScope()
        let isEditingPendingDraft: Bool = {
            guard wasAlreadyPaired, pendingDraftConversation != nil, activeCascadeId.isEmpty else {
                return false
            }
            if case .cascadeChat(let routeCid) = activeRoute {
                return routeCid.isEmpty
            }
            return false
        }()
        var isViewingActiveChat: Bool = {
            if case .cascadeChat(let routeCid) = activeRoute, !routeCid.isEmpty {
                return routeCid == activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId)
            }
            return false
        }()
        if !isEditingPendingDraft && (activeCascadeId.isEmpty || (!isViewingActiveChat && !sortedSummaries.contains(where: { $0.cascadeId == activeCascadeId }))) {
            activeCascadeId = sortedSummaries.first?.cascadeId ?? ""
            if case .cascadeChat(let routeCid) = activeRoute, !routeCid.isEmpty {
                isViewingActiveChat = routeCid == activeCascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(routeCid, activeCascadeId)
            } else {
                isViewingActiveChat = false
            }
        }

        // Clear offline ESDD demo state when transitioning out of demo mode, while keeping any cached steps read during cold-start
        if !wasAlreadyPaired {
            stepsByCascadeId = [:]
        } else {
            for fixtureId in Self.esddFixtureCascadeIds {
                stepsByCascadeId.removeValue(forKey: fixtureId)
            }
        }
        settledEmptyTitleCascadeIds.removeAll()
        preloadAttemptedAtByCascadeId.removeAll()
        syncedConfigCascadeIds.removeAll()
        activeArtifacts = []
        selectedArtifactPath = ""
        planComments = []
        conversationOverview = ConversationOverviewSnapshot()
        activeTurnDiffs = []
        turnDiffLoadFailure = nil
        if !isEditingPendingDraft {
            pendingDraftConversation = nil
            composerWorkflowCommand = nil
            composerAttachments = []
            if !wasAlreadyPaired {
                hydratePersistedComposerDrafts()
            } else {
                withSuppressedDraftPersistence {
                    composerDraftText = savedDraft(forCascadeId: activeCascadeId)
                }
            }
        }
        if lastFailedSendByCascadeId[activeCascadeId] == nil {
            stepLoadErrorText = nil
        }
        automationsErrorText = nil
        isAutomationsAuthExpired = false
        resetCloudTriggerAuthState()
        lastAutomationsSyncAt = nil
        if !wasAlreadyPaired {
            automations = []
        }

        let keysToPersist = refreshedSummaryHostKeys.union(refreshedWorkspaceHostKeys)
        let isCloudRelay = updatedHost.channel == .cloudRelay
        let shouldRefreshAutomations = (selectedTab == .automations) || !isVerificationMode
        let refreshAutomationsSilently = (selectedTab != .automations)
        let needsDeferredInitialSync = (hostOnline || (isCloudRelay && cloudOnline))
            && (!handshake.initialSyncCompleted || (handshake.summaries.isEmpty && handshake.workspaces.isEmpty))
        Task { [weak self] in
            guard let self else { return }
            await withTaskGroup(of: Void.self) { group in
                if !keysToPersist.isEmpty {
                    group.addTask { [weak self] in
                        await self?.persistHostProjections(refreshedHostKeys: keysToPersist)
                    }
                }
                if isCloudRelay {
                    group.addTask { [weak self] in
                        await self?.backfillNextCloudConversationsPageIfNeeded()
                    }
                }
                if needsDeferredInitialSync {
                    group.addTask { [weak self] in
                        await self?.refreshWorkspacesAndSummaries(
                            forceFullSync: true,
                            includeAutomations: false,
                            targetScope: hostOnline ? nil : .antigravityCloud
                        )
                    }
                }
                if hostOnline {
                    group.addTask { [weak self] in
                        await self?.refreshUserProfile()
                    }
                    group.addTask { [weak self] in
                        await self?.refreshPermissionSettings()
                    }
                    group.addTask { [weak self] in
                        await self?.refreshModelCatalog()
                    }
                    if shouldRefreshAutomations {
                        group.addTask { [weak self] in
                            await self?.refreshAutomations(silent: refreshAutomationsSilently)
                        }
                    }
                    group.addTask { [weak self] in
                        await self?.replayPendingOutbox()
                    }
                } else if isCloudRelay && cloudOnline {
                    group.addTask { [weak self] in
                        await self?.refreshModelCatalog()
                    }
                    if shouldRefreshAutomations {
                        group.addTask { [weak self] in
                            await self?.refreshAutomations(silent: refreshAutomationsSilently)
                        }
                    }
                    group.addTask { [weak self] in
                        await self?.replayPendingOutbox()
                    }
                } else if isCloudRelay && shouldRefreshAutomations {
                    group.addTask { [weak self] in
                        await self?.refreshAutomations(silent: refreshAutomationsSilently)
                    }
                }
            }
        }

        startKmpConnectionStateSubscriptionIfNeeded()
        startSummarySubscriptionStream()
        let canSyncActiveChat = hostOnline
            || (isActiveSessionCloud && isCloudRelay && cloudOnline && isDeviceNetworkReachable)
        if canSyncActiveChat && !activeCascadeId.isEmpty && isViewingActiveChat {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: true,
                forceRefresh: true,
                showLatestSyncIndicator: isSyncingLatestSteps
            )
        } else {
            isLoadingSteps = false
            isSyncingLatestSteps = false
        }
        if hostOnline {
            scheduleConversationPreload()
        }
    }

    /// Queries the connected host via `GetUserStatus` (KMP-first when attached, falling back to
    /// `AntigravityRPCClient`) and caches the real signed-in user's greeting name for instant cold starts.
    public func refreshUserProfile() async {
        guard !isVerificationMode || hasPairedBackend || isLiveBackendConnected else { return }
        let knownLocalCloudHostOffline = activeHost.channel == .cloudRelay
            && !isLiveBackendConnected
            && !hasAnyOnlineLocalHost
            && (!availableRelayInstances.isEmpty || activeHost.instanceId != "unpaired")
        if knownLocalCloudHostOffline {
            return
        }
        var resolvedName: String? = nil
        if let engine = kmpEngine {
            resolvedName = await engine.fetchUserDisplayName()
        }
        if resolvedName == nil, let client = rpcClient {
            resolvedName = await client.fetchUserProfile()?.displayName
        }
        if let clean = UserGreetingFormatter.formatGreetingName(resolvedName) {
            userDisplayName = clean
            if !isVerificationMode {
                preferencesStore.set(clean, forKey: Self.userDisplayNameDefaultsKey)
            }
        }
    }
}
