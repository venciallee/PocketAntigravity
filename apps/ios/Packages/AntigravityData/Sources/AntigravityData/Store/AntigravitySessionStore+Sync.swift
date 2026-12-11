import Foundation

/// Pure policy governing pull-to-refresh eligibility on the conversation detail screen.
/// Disables pull-to-refresh while initial loading, foreground sync, older-message pagination,
/// streaming, or host reconnect is in progress so state and trajectory data never race.
public struct ChatPullToRefreshPolicy: Equatable, Sendable {
    public let canSupportPullToRefresh: Bool
    public let isBusy: Bool
    public let canStartRefresh: Bool
    public let isRefreshControlEnabled: Bool

    public init(
        canSupportPullToRefresh: Bool,
        isBusy: Bool,
        canStartRefresh: Bool,
        isRefreshControlEnabled: Bool
    ) {
        self.canSupportPullToRefresh = canSupportPullToRefresh
        self.isBusy = isBusy
        self.canStartRefresh = canStartRefresh
        self.isRefreshControlEnabled = isRefreshControlEnabled
    }

    public static func evaluate(
        isVerificationOrFixture: Bool,
        hasPendingDraft: Bool,
        activeCascadeId: String,
        isUnsentLocalNewConversation: Bool,
        hasPairedOrConnectedBackend: Bool,
        isLoadingSteps: Bool,
        hasInFlightStepSync: Bool,
        isLoadingOlderMessages: Bool,
        hiddenPrefixCount: Int,
        isCascadeStreaming: Bool,
        isConnectingToBackend: Bool,
        isRefreshingRelayHosts: Bool,
        isPullRefreshing: Bool
    ) -> ChatPullToRefreshPolicy {
        let canSupport = !isVerificationOrFixture
            && !hasPendingDraft
            && !activeCascadeId.isEmpty
            && !isUnsentLocalNewConversation
            && hasPairedOrConnectedBackend
        let busy = isLoadingSteps
            || hasInFlightStepSync
            || isLoadingOlderMessages
            || hiddenPrefixCount > 0
            || isCascadeStreaming
            || isConnectingToBackend
            || isRefreshingRelayHosts
        let canStart = canSupport && !busy && !isPullRefreshing
        // Keep the native refresh control attached while an active pull-to-refresh is in flight
        // so SwiftUI does not tear down UIRefreshControl when `isLoadingSteps` flips to true mid-refresh.
        let controlEnabled = canSupport && (isPullRefreshing || !busy)
        return ChatPullToRefreshPolicy(
            canSupportPullToRefresh: canSupport,
            isBusy: busy,
            canStartRefresh: canStart,
            isRefreshControlEnabled: controlEnabled
        )
    }
}

/// Pure tail-window resolution policy for long chat timelines.
///
/// Anchors the top boundary of the rendered slice by `anchoredTopItemId` instead of taking a
/// sliding `suffix(visibleTailLimit)` on every render, so appending new user messages or streaming
/// steps at the tail NEVER evicts items from the top of `LazyVStack` / `LazyColumn` (preventing
/// top-shift blank viewports and scroll jumps), while still re-anchoring cleanly when a historical
/// prefix backfills above an optimistic message or when the user explicitly pages older messages.
public struct ChatTailWindowResolution: Equatable, Sendable {
    public let hiddenPrefixCount: Int
    public let nextAnchoredTopItemId: String?
    public let nextAnchoredHiddenPrefixCount: Int
    public let didBackfillHistoryPrepend: Bool

    public init(
        hiddenPrefixCount: Int,
        nextAnchoredTopItemId: String?,
        nextAnchoredHiddenPrefixCount: Int,
        didBackfillHistoryPrepend: Bool
    ) {
        self.hiddenPrefixCount = hiddenPrefixCount
        self.nextAnchoredTopItemId = nextAnchoredTopItemId
        self.nextAnchoredHiddenPrefixCount = nextAnchoredHiddenPrefixCount
        self.didBackfillHistoryPrepend = didBackfillHistoryPrepend
    }
}

public enum ChatTailWindowPolicy {
    public static let defaultPageSize: Int = 60

    public static func resolve(
        itemIds: [String],
        anchoredTopItemId: String?,
        anchoredHiddenPrefixCount: Int,
        previousTotalCount: Int,
        pageSize: Int = defaultPageSize,
        disableWindowing: Bool = false
    ) -> ChatTailWindowResolution {
        let safePageSize = max(1, pageSize)
        guard !itemIds.isEmpty else {
            return ChatTailWindowResolution(
                hiddenPrefixCount: 0,
                nextAnchoredTopItemId: nil,
                nextAnchoredHiddenPrefixCount: 0,
                didBackfillHistoryPrepend: false
            )
        }
        if disableWindowing {
            return ChatTailWindowResolution(
                hiddenPrefixCount: 0,
                nextAnchoredTopItemId: itemIds[0],
                nextAnchoredHiddenPrefixCount: 0,
                didBackfillHistoryPrepend: false
            )
        }

        if let anchorId = anchoredTopItemId {
            if let foundIdx = itemIds.firstIndex(of: anchorId) {
                let prependedAboveAnchor = foundIdx - anchoredHiddenPrefixCount
                let previousVisibleCount = max(0, previousTotalCount - anchoredHiddenPrefixCount)
                if prependedAboveAnchor >= 3 && previousVisibleCount < min(safePageSize, 10) {
                    // Historical messages backfilled above a sparse/optimistic viewport (e.g. sent while loading).
                    let startIdx = max(0, itemIds.count - safePageSize)
                    return ChatTailWindowResolution(
                        hiddenPrefixCount: startIdx,
                        nextAnchoredTopItemId: itemIds[startIdx],
                        nextAnchoredHiddenPrefixCount: startIdx,
                        didBackfillHistoryPrepend: true
                    )
                }
                // Keep the top boundary pinned so tail appends never evict the oldest rendered row.
                // Only pull the top boundary back if a large revert shrank the visible slice drastically.
                let remainingVisible = itemIds.count - foundIdx
                if foundIdx > 0 && remainingVisible < min(safePageSize, 15) && itemIds.count < previousTotalCount {
                    let startIdx = max(0, itemIds.count - safePageSize)
                    return ChatTailWindowResolution(
                        hiddenPrefixCount: startIdx,
                        nextAnchoredTopItemId: itemIds[startIdx],
                        nextAnchoredHiddenPrefixCount: startIdx,
                        didBackfillHistoryPrepend: false
                    )
                }
                return ChatTailWindowResolution(
                    hiddenPrefixCount: foundIdx,
                    nextAnchoredTopItemId: anchorId,
                    nextAnchoredHiddenPrefixCount: foundIdx,
                    didBackfillHistoryPrepend: false
                )
            }

            // Anchor item is gone (e.g. optimistic step re-indexed during history backfill or reverted).
            let startIdx = max(0, itemIds.count - safePageSize)
            let didPrepend = (itemIds.count - previousTotalCount >= 3) && (itemIds[0] != anchorId)
            return ChatTailWindowResolution(
                hiddenPrefixCount: startIdx,
                nextAnchoredTopItemId: itemIds[startIdx],
                nextAnchoredHiddenPrefixCount: startIdx,
                didBackfillHistoryPrepend: didPrepend
            )
        }

        let startIdx = max(0, itemIds.count - safePageSize)
        return ChatTailWindowResolution(
            hiddenPrefixCount: startIdx,
            nextAnchoredTopItemId: itemIds[startIdx],
            nextAnchoredHiddenPrefixCount: startIdx,
            didBackfillHistoryPrepend: false
        )
    }

    public static func expandOlderPage(
        itemIds: [String],
        currentHiddenPrefixCount: Int,
        pageSize: Int = defaultPageSize
    ) -> (hiddenPrefixCount: Int, anchoredTopItemId: String?) {
        guard !itemIds.isEmpty else { return (0, nil) }
        let clampedCurrent = min(max(0, currentHiddenPrefixCount), itemIds.count - 1)
        let nextStartIdx = max(0, clampedCurrent - max(1, pageSize))
        return (nextStartIdx, itemIds[nextStartIdx])
    }

    /// Resolves the topmost visible content row ID to keep anchored across a timeline update
    /// when older items are prepended above the viewport.
    ///
    /// Inspects ONLY the topmost visible content row (comparing content-only indices so removing a
    /// top load-earlier sentinel does not mask a single-row prepend). If that row's content index
    /// did not increase, any insertions occurred inside or below the viewport (for example,
    /// expanding a `Worked for` evidence group) and MUST return `nil` so the scroll view never
    /// jumps down to chase rows pushed below the expanded header.
    public static func resolveTopPrependAnchorId(
        previousContentIds: [String],
        newContentIds: [String],
        visibleOrderedContentIds: [String],
        isAutoScrollPinnedToBottom: Bool
    ) -> String? {
        guard !isAutoScrollPinnedToBottom,
              let topVisibleId = visibleOrderedContentIds.first else {
            return nil
        }
        guard let oldContentIdx = previousContentIds.firstIndex(of: topVisibleId),
              let newContentIdx = newContentIds.firstIndex(of: topVisibleId),
              newContentIdx > oldContentIdx else {
            return nil
        }
        return topVisibleId
    }
}

/// Summary push streams, federated host/workspace synchronization, heartbeat, offline backoff, and step polling.
extension AntigravitySessionStore {
    internal func ensureSummaryEnvelopeStreamRunning() {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard let client = rpcClient else { return }

        if localSummaryStreamTasks.isEmpty && cloudSummaryStreamTask == nil {
            let sinceLastOpen = Date().timeIntervalSince(lastStreamReopenAttemptAt)
            guard sinceLastOpen >= ConnectionPowerPolicy.minStreamReopenSpacingSeconds else { return }
            lastStreamReopenAttemptAt = Date()
        }

        let localTargets: [(key: String, uuid: String?, hostName: String)] = {
            if activeHost.channel == .cloudRelay {
                let reachable = availableRelayInstances.filter(\.status.isReachable)
                if case .localHost(let selectedId, _) = selectedHostScope {
                    if let exact = reachable.first(where: { $0.uuid == selectedId }) {
                        return [(exact.uuid, exact.uuid, exact.name)]
                    }
                    if activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
                        return [(activeHost.instanceId, activeHost.instanceId, activeHost.hostname)]
                    }
                    return []
                }
                if !reachable.isEmpty {
                    // Cap permanent Cloud Relay summary streams to at most 2 hosts (active host first)
                    // so multi-instance accounts never exhaust per-host HTTP/2 or proxy connection limits.
                    let activeUuid = activeHost.instanceId
                    let ordered = reachable.sorted { lhs, rhs in
                        if lhs.uuid == activeUuid && rhs.uuid != activeUuid { return true }
                        if rhs.uuid == activeUuid && lhs.uuid != activeUuid { return false }
                        return lhs.uuid < rhs.uuid
                    }
                    return ordered.prefix(2).map { ($0.uuid, $0.uuid, $0.name) }
                }
                if activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
                    return [(activeHost.instanceId, activeHost.instanceId, activeHost.hostname)]
                }
                return []
            }
            return [("direct", nil, activeHost.hostname)]
        }()

        // Cancel local streams for instances that are no longer reachable or out of scope
        let activeTargetKeys = Set(localTargets.map(\.key))
        for (existingKey, existingTask) in localSummaryStreamTasks where !activeTargetKeys.contains(existingKey) {
            existingTask.cancel()
            localSummaryStreamTasks.removeValue(forKey: existingKey)
        }
        if localSummaryStreamTasks.isEmpty {
            hasReceivedLocalStreamEvent = false
        }

        let generation = self.summaryStreamGeneration
        let boundHostGen = self.hostSwitchGeneration

        let initialFallbackOriginUuid = activeHost.instanceId
        let initialCloudProjectsById: [String: ProjectWorkspace] = Dictionary(
            projects.filter { $0.runtime == .cloud }.map { cp in (cp.cloudProjectId ?? cp.id, cp) },
            uniquingKeysWith: { first, _ in first }
        )

        for target in localTargets where localSummaryStreamTasks[target.key] == nil {
            let targetKey = target.key
            let targetUuid = target.uuid
            let targetHostName = target.hostName
            let effectiveOriginUuid = targetUuid ?? initialFallbackOriginUuid
            localSummaryStreamTasks[targetKey] = Task.detached(priority: .utility) { [weak self] in
                guard let stream = try? await client.subscribeEnvelopeStream(
                    method: "JetboxSubscribeToSummaries",
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: false
                ) else {
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                            if self.localSummaryStreamTasks.isEmpty {
                                self.hasReceivedLocalStreamEvent = false
                            }
                        }
                    }
                    return
                }
                do {
                    for try await event in stream {
                        guard !Task.isCancelled else { break }
                        // Decode push envelopes completely off `@MainActor` so rapid summary frames
                        // never stall UI scrolling, drawer gestures, or keyboard typing.
                        let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
                            event,
                            forceCloud: false,
                            originInstanceUuid: effectiveOriginUuid,
                            originHostName: targetHostName,
                            cloudProjectsById: initialCloudProjectsById
                        )
                        let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
                        let shouldContinue = await MainActor.run { () -> Bool in
                            guard let self,
                                  !Task.isCancelled,
                                  self.summaryStreamGeneration == generation,
                                  self.hostSwitchGeneration == boundHostGen else { return false }
                            if !self.hasReceivedLocalStreamEvent {
                                self.hasReceivedLocalStreamEvent = true
                            }
                            if self.consecutiveSwiftSummaryStreamErrors != 0 {
                                self.consecutiveSwiftSummaryStreamErrors = 0
                            }
                            if self.isSwiftSummaryStreamInShortPollingFallback {
                                self.isSwiftSummaryStreamInShortPollingFallback = false
                                self.nextSwiftSummaryStreamRetryAt = .distantPast
                                self.recordConnectionDiagnostic(
                                    code: "stream-recovered",
                                    detail: "Summary push stream recovered from HTTP short-polling fallback"
                                )
                            }
                            self.lastBackendActivityAt = Date()
                            self.applyDecodedJetboxSummaryBatch(
                                upserts: decodedBatch.upserts,
                                deletes: decodedBatch.deletes,
                                singleEvent: singleEvent,
                                forceCloud: false,
                                originInstanceUuid: targetUuid,
                                originHostName: targetHostName
                            )
                            return true
                        }
                        if !shouldContinue { break }
                    }
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                            if self.localSummaryStreamTasks.isEmpty {
                                self.hasReceivedLocalStreamEvent = false
                            }
                        }
                    }
                } catch {
                    let isAuthError: Bool = {
                        if case AntigravityRPCError.unauthorized = error { return true }
                        return false
                    }()
                    let droppedAt = Date()
                    let isUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                    let shouldSleepAndProbe = await MainActor.run { () -> Bool in
                        guard let self,
                              self.summaryStreamGeneration == generation,
                              self.hostSwitchGeneration == boundHostGen else { return false }
                        self.localSummaryStreamTasks.removeValue(forKey: targetKey)
                        if self.localSummaryStreamTasks.isEmpty {
                            self.hasReceivedLocalStreamEvent = false
                        }
                        guard !Task.isCancelled,
                              !self.isNetworkingSuspended,
                              self.isDeviceNetworkReachable,
                              self.isLiveBackendConnected else { return false }
                        if !isAuthError && !isUnregistered {
                            self.consecutiveSwiftSummaryStreamErrors += 1
                            if self.consecutiveSwiftSummaryStreamErrors >= ConnectionPowerPolicy.streamShortPollDegradationThreshold {
                                if !self.isSwiftSummaryStreamInShortPollingFallback {
                                    self.isSwiftSummaryStreamInShortPollingFallback = true
                                    self.recordConnectionDiagnostic(
                                        code: "stream-fallback-http-poll",
                                        detail: "Summary push stream degraded; using unary HTTP short-polling fallback"
                                    )
                                }
                                self.nextSwiftSummaryStreamRetryAt = Date().addingTimeInterval(
                                    ConnectionPowerPolicy.streamShortPollDegradedRetrySeconds
                                )
                                return false
                            }
                        }
                        return true
                    }
                    guard shouldSleepAndProbe else { return }
                    if !isAuthError {
                        // Always settle briefly (including on INSTANCE_NOT_REGISTERED / tunnel drops)
                        // so Desktop's ~1.2-1.5s WebChannel drain/reconnect cycle does not flash red Offline.
                        try? await Task.sleep(nanoseconds: 2_000_000_000)
                    }
                    await MainActor.run {
                        guard let self,
                              !Task.isCancelled,
                              self.summaryStreamGeneration == generation,
                              self.hostSwitchGeneration == boundHostGen,
                              !self.isNetworkingSuspended,
                              self.isDeviceNetworkReachable,
                              self.isLiveBackendConnected else { return }
                        if !isAuthError && (self.lastBackendActivityAt > droppedAt || self.hasReceivedLocalStreamEvent) {
                            return
                        }
                        Task { [weak self] in
                            await self?.performLightweightHeartbeatTick(allowFullReconciliation: false)
                        }
                    }
                }
            }
        }

        if cloudSummaryStreamTask == nil {
            let isRelayChannel = activeHost.channel == .cloudRelay
            let hasReachableRelayMac = availableRelayInstances.contains(where: \.status.isReachable)
            let cloudTargetUuid: String? = isRelayChannel ? activeHost.instanceId : nil
            // Chrome Remote Control parity: when Direct OnePlatform Cloud (`aicode.clients6.google.com`)
            // is active or all Desktop Macs are offline, NEVER open `JetboxSubscribeToSummaries(REMOTE_AICODE)`
            // through a Desktop Relay `StreamProxyCommand` tunnel.
            if !isRelayChannel || hasReachableRelayMac {
                cloudSummaryStreamTask = Task.detached(priority: .utility) { [weak self] in
                    if isRelayChannel {
                        let shouldFallback = await client.shouldFallbackCloudToDesktopRelay()
                        let canUseDirectCloud = await client.canUseDirectOnePlatformCloud()
                        if !shouldFallback || canUseDirectCloud {
                            await MainActor.run {
                                if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                                    self.cloudSummaryStreamTask = nil
                                }
                            }
                            return
                        }
                    }
                    let resolvedCloudTarget: String?
                    if cloudTargetUuid != nil {
                        resolvedCloudTarget = await client.currentPreferredCloudInstanceUuid() ?? cloudTargetUuid
                    } else {
                        resolvedCloudTarget = nil
                    }
                    let effectiveOriginUuid = resolvedCloudTarget ?? initialFallbackOriginUuid

                    let payloads: [[String: JSONValue]] = [
                        ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
                        ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")]
                    ]
                    for (idx, payload) in payloads.enumerated() {
                        guard !Task.isCancelled else { break }
                        guard let stream = try? await client.subscribeEnvelopeStream(
                            method: "JetboxSubscribeToSummaries",
                            requestPayload: payload,
                            instanceUuidOverride: resolvedCloudTarget,
                            allowCrossHostFailover: true
                        ) else {
                            break
                        }
                        do {
                            for try await event in stream {
                                guard !Task.isCancelled else { break }
                                let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
                                    event,
                                    forceCloud: true,
                                    originInstanceUuid: effectiveOriginUuid,
                                    originHostName: "Antigravity",
                                    cloudProjectsById: initialCloudProjectsById
                                )
                                let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
                                let shouldContinue = await MainActor.run { () -> Bool in
                                    guard let self,
                                          !Task.isCancelled,
                                          self.summaryStreamGeneration == generation,
                                          self.hostSwitchGeneration == boundHostGen else { return false }
                                    if !self.hasReceivedCloudStreamEvent {
                                        self.hasReceivedCloudStreamEvent = true
                                    }
                                    self.lastBackendActivityAt = Date()
                                    self.applyDecodedJetboxSummaryBatch(
                                        upserts: decodedBatch.upserts,
                                        deletes: decodedBatch.deletes,
                                        singleEvent: singleEvent,
                                        forceCloud: true,
                                        originInstanceUuid: resolvedCloudTarget,
                                        originHostName: "Antigravity"
                                    )
                                    return true
                                }
                                if !shouldContinue { break }
                            }
                            break
                        } catch let AntigravityRPCError.httpError(_, body)
                            where idx == 0 && ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)?.lowercased() == "backend" {
                            continue
                        } catch {
                            break
                        }
                    }
                    await MainActor.run {
                        if let self, self.summaryStreamGeneration == generation && self.hostSwitchGeneration == boundHostGen {
                            self.cloudSummaryStreamTask = nil
                            self.hasReceivedCloudStreamEvent = false
                        }
                    }
                }
            }
        }
    }

    /// Non-blocking background pagination (`boq-jetski` `backfillWalk`) that merges older pages of
    /// Direct OnePlatform Cloud conversations after initial handshake completes.
    internal func backfillNextCloudConversationsPageIfNeeded() async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              activeHost.channel == .cloudRelay,
              kmpEngine == nil,
              let client = rpcClient else {
            return
        }
        let boundGen = hostSwitchGeneration
        for _ in 0..<2 {
            guard !Task.isCancelled,
                  hostSwitchGeneration == boundGen,
                  !isNetworkingSuspended,
                  await client.hasPendingCloudConversationsPage() else {
                break
            }
            let extraPage = await client.fetchNextCloudConversationsPageIfAvailable(pageSize: 100)
            guard !Task.isCancelled, hostSwitchGeneration == boundGen, !extraPage.isEmpty else { break }

            var existingById = Dictionary(
                summaries.map { ($0.cascadeId, $0) },
                uniquingKeysWith: { first, _ in first }
            )
            var addedAny = false
            for incoming in extraPage where existingById[incoming.cascadeId] == nil {
                existingById[incoming.cascadeId] = incoming
                addedAny = true
            }
            guard addedAny else { continue }
            var merged = existingById.values.sorted { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                return lhs.cascadeId < rhs.cascadeId
            }
            let existingCloudProjects = projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
            projects = Self.reconcileLiveProjects(
                workspaces: workspaces,
                summaries: &merged,
                existingProjects: projects,
                hostName: activeHost.hostname,
                cloudProjects: existingCloudProjects
            )
            summaries = merged
            await persistHostProjections(refreshedHostKeys: ["cloud"])
        }
    }

    /// Subscribes to Connect-RPC 5-byte framed `JetboxSubscribeToSummaries` stream (Local & Cloud)
    /// AND runs a power-aware foreground scheduler:
    /// - Screen off / background (`isNetworkingSuspended`): zero streams, zero timers, zero radio wakeups.
    /// - iPhone no network (`!isDeviceNetworkReachable`): zero requests until `NWPathMonitor` reports recovery.
    /// - Online idle: relies on push stream + lightweight single-RPC heartbeat (`30s–60s` Relay / `15s–30s` LAN).
    /// - Host offline: exponential backoff with jitter (`3s → 6s → 12s → 24s → 45s → 60s`, ×2 in Low Power Mode).
    public func startSummarySubscriptionStream(preserveKmpStream: Bool = false) {
        if !preserveKmpStream || kmpEngine == nil {
            cancelAllSummaryStreams()
        }
        summaryPollingTask?.cancel()
        summaryPollingTask = nil

        guard !isVerificationMode, !isNetworkingSuspended else { return }
        guard rpcClient != nil else { return }

        startNetworkPathMonitoringIfNeeded()
        guard isDeviceNetworkReachable else {
            connectionLifecyclePhase = .noNetwork
            connectionStatusText = "No Internet Connection"
            return
        }

        if isLiveBackendConnected && activeHost.isOnline {
            lastStreamReopenAttemptAt = .distantPast
            ensureActiveSummaryStreamRunning()
            connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
        }

        let boundGeneration = hostSwitchGeneration
        summaryPollingTask = Task { [weak self] in
            while !Task.isCancelled {
                let sleepSeconds: TimeInterval? = {
                    guard let self,
                          self.hostSwitchGeneration == boundGeneration,
                          !self.isNetworkingSuspended,
                          self.isDeviceNetworkReachable,
                          (self.hasPairedBackend || self.isLiveBackendConnected) else {
                        return nil
                    }
                    let isLowPower = self.isLowPowerModeEnabled
                    let hasActiveTasks = self.hasActiveLiveTasks
                    if self.isLiveBackendConnected && self.activeHost.isOnline {
                        let isRelay = (self.activeHost.channel == .cloudRelay)
                        let streamHealthy = self.isSummaryStreamHealthy
                        let reachableLocalCount = self.availableRelayInstances.filter(\.status.isReachable).count
                        let needsFastLocalSync = self.needsActiveLocalFullSyncPolling(
                            isRelay: isRelay,
                            streamHealthy: streamHealthy,
                            reachableLocalCount: reachableLocalCount
                        )
                        let needsFastCloudSync = isRelay
                            && self.isCloudOnline
                            && !self.isCloudReauthRequired
                            && self.hasActiveCloudLiveTasks
                        let needsFastActivePoll = needsFastLocalSync || needsFastCloudSync
                        let baseHeartbeat = isRelay
                            ? ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                                isLowPowerMode: isLowPower,
                                isExpensiveNetwork: self.isNetworkExpensiveOrConstrained
                            )
                            : ConnectionPowerPolicy.onlineHeartbeatInterval(
                                channel: self.activeHost.channel,
                                isLowPowerMode: isLowPower,
                                isExpensiveNetwork: self.isNetworkExpensiveOrConstrained,
                                isStreamHealthy: streamHealthy
                            )
                        let activeSync = ConnectionPowerPolicy.activeLiveSyncInterval(
                            channel: self.activeHost.channel,
                            isLowPowerMode: isLowPower
                        )
                        let heartbeatInterval = needsFastActivePoll ? min(baseHeartbeat, activeSync) : baseHeartbeat
                        let referenceActivity: Date = {
                            if needsFastLocalSync { return self.lastFullSyncAt }
                            if needsFastCloudSync { return max(self.lastFullSyncAt, self.lastCloudActiveSyncAt) }
                            return isRelay ? self.lastRelayTopologyProbeAt : self.lastBackendActivityAt
                        }()
                        let elapsedSinceActivity = Date().timeIntervalSince(referenceActivity)
                        return max(2.0, heartbeatInterval - elapsedSinceActivity)
                    } else {
                        let attempt = self.reconnectAttemptCount
                        let baseDelay = ConnectionPowerPolicy.offlineBackoffDelay(
                            attempt: attempt,
                            isLowPowerMode: isLowPower,
                            applyJitter: true
                        )
                        let hasActiveCloudTasks = self.isCloudOnline && !self.isCloudReauthRequired && hasActiveTasks
                        let delaySeconds = hasActiveCloudTasks
                            ? min(
                                baseDelay,
                                ConnectionPowerPolicy.activeLiveSyncInterval(
                                    channel: self.activeHost.channel,
                                    isLowPowerMode: isLowPower
                                )
                            )
                            : baseDelay
                        self.nextReconnectAt = Date().addingTimeInterval(delaySeconds)
                        self.connectionLifecyclePhase = .offlineBackoff(
                            attempt: attempt,
                            nextRetrySeconds: delaySeconds
                        )
                        return delaySeconds
                    }
                }()
                guard let sleepSeconds else { break }

                try? await Task.sleep(nanoseconds: UInt64(sleepSeconds * 1_000_000_000))
                guard let self,
                      !Task.isCancelled,
                      self.hostSwitchGeneration == boundGeneration,
                      !self.isNetworkingSuspended,
                      self.isDeviceNetworkReachable,
                      (self.hasPairedBackend || self.isLiveBackendConnected) else {
                    break
                }

                if self.isLiveBackendConnected && self.activeHost.isOnline {
                    let streamHealthy = self.isSummaryStreamHealthy
                    let isRelay = (self.activeHost.channel == .cloudRelay)
                    let reachableLocalCount = self.availableRelayInstances.filter(\.status.isReachable).count
                    let nowNeedsFastLocalSync = self.needsActiveLocalFullSyncPolling(
                        isRelay: isRelay,
                        streamHealthy: streamHealthy,
                        reachableLocalCount: reachableLocalCount
                    )
                    let nowNeedsFastCloudSync = isRelay
                        && self.isCloudOnline
                        && !self.isCloudReauthRequired
                        && self.hasActiveCloudLiveTasks
                    let nowNeedsFastPoll = nowNeedsFastLocalSync || nowNeedsFastCloudSync
                    let baseHeartbeat = isRelay
                        ? ConnectionPowerPolicy.relayTopologyHeartbeatInterval(
                            isLowPowerMode: self.isLowPowerModeEnabled,
                            isExpensiveNetwork: self.isNetworkExpensiveOrConstrained
                        )
                        : ConnectionPowerPolicy.onlineHeartbeatInterval(
                            channel: self.activeHost.channel,
                            isLowPowerMode: self.isLowPowerModeEnabled,
                            isExpensiveNetwork: self.isNetworkExpensiveOrConstrained,
                            isStreamHealthy: streamHealthy
                        )
                    let activeSyncInterval = ConnectionPowerPolicy.activeLiveSyncInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    let onlineFullSyncInterval = ConnectionPowerPolicy.onlineFullSyncInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    let heartbeatInterval = nowNeedsFastPoll ? min(baseHeartbeat, activeSyncInterval) : baseHeartbeat
                    let localFullSyncInterval = nowNeedsFastLocalSync ? activeSyncInterval : onlineFullSyncInterval
                    let needsFullSync = Date().timeIntervalSince(self.lastFullSyncAt) >= localFullSyncInterval
                        || !streamHealthy
                        || self.hasIncompleteSummarySync
                    let needsCloudOnlySync = !needsFullSync
                        && nowNeedsFastCloudSync
                        && Date().timeIntervalSince(max(self.lastFullSyncAt, self.lastCloudActiveSyncAt)) >= activeSyncInterval
                    let referenceActivity: Date = {
                        if nowNeedsFastLocalSync { return self.lastFullSyncAt }
                        if nowNeedsFastCloudSync { return max(self.lastFullSyncAt, self.lastCloudActiveSyncAt) }
                        return isRelay ? self.lastRelayTopologyProbeAt : self.lastBackendActivityAt
                    }()
                    let refreshedElapsed = Date().timeIntervalSince(referenceActivity)

                    // Skip redundant heartbeat if topology probe (Relay) or push/RPC activity (LAN) already proved freshness recently
                    if refreshedElapsed < heartbeatInterval * 0.8 && !needsFullSync && !needsCloudOnlySync {
                        continue
                    }

                    await self.performLightweightHeartbeatTick(
                        allowFullReconciliation: needsFullSync,
                        cloudOnlyReconciliation: needsCloudOnlySync
                    )
                } else {
                    let recovered = await self.performOfflineRecoveryProbe()
                    if !recovered {
                        self.reconnectAttemptCount = min(
                            self.reconnectAttemptCount + 1,
                            ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count
                        )
                    }
                }
            }
        }
    }

    /// Resolves the freshest known display name for a local host UUID from `availableRelayInstances` / `hosts`,
    /// falling back cleanly to `fallback` or `activeHost.hostname`.
    public func resolvedHostName(forInstanceUuid instanceUuid: String?, fallback: String? = nil) -> String {
        if let uuid = instanceUuid, !uuid.isEmpty {
            if let inst = availableRelayInstances.first(where: { $0.uuid == uuid }) {
                return inst.name
            }
            if let host = hosts.first(where: { $0.instanceId == uuid }) {
                return host.hostname
            }
            if activeHost.instanceId == uuid {
                return activeHost.hostname
            }
        }
        if let fallback, !fallback.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return fallback
        }
        return activeHost.hostname
    }

    /// Returns live online status for a specific host UUID (consistent with per-device Relay reachability).
    public func isHostOnline(forInstanceUuid instanceUuid: String?) -> Bool {
        guard hasPairedBackend else { return true }
        return isLocalHostOnline(instanceId: instanceUuid, hostname: nil)
    }

    internal func syncRelayInstancesToHosts(
        _ relayInstances: [RelayInstanceInfo],
        latencyMs: Int? = nil,
        preferredActiveInstance: RelayInstanceInfo? = nil,
        persistKeychainIfChanged: Bool = true
    ) {
        guard !relayInstances.isEmpty else { return }
        lastRelayTopologyProbeAt = Date()
        let previousActiveId = activeHost.instanceId
        let previousActiveHostname = activeHost.hostname
        if availableRelayInstances != relayInstances {
            availableRelayInstances = relayInstances
        }

        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let effectiveLatency = latencyMs ?? lastPingLatencyMs ?? activeHost.latencyMs
        let seenIds = Set(relayInstances.map(\.uuid))

        // Batch all `hosts` mutations in a local array and commit at most once so heartbeat ticks
        // never fire per-instance `@Observable` invalidation storms on Home/Drawer views.
        var updatedHosts = hosts
        updatedHosts.removeAll { $0.instanceId == "unpaired" }

        for inst in relayInstances {
            let instURL = URL(string: "\(originPrefix)/r/\(inst.uuid)") ?? activeHost.endpointURL
            let peerHost = RemoteHostInstance(
                instanceId: inst.uuid,
                hostname: inst.name,
                version: inst.version,
                channel: .cloudRelay,
                endpointURL: instURL,
                isOnline: inst.status.isReachable,
                latencyMs: effectiveLatency
            )
            if let idx = updatedHosts.firstIndex(where: { $0.instanceId == inst.uuid }) {
                updatedHosts[idx] = peerHost
                updatedHosts.removeAll {
                    $0.channel == .cloudRelay && $0.instanceId != inst.uuid && $0.instanceId == inst.name
                }
            } else if let slugIdx = updatedHosts.firstIndex(where: { $0.channel == .cloudRelay && $0.instanceId == inst.name }) {
                updatedHosts[slugIdx] = peerHost
            } else {
                updatedHosts.append(peerHost)
            }
        }

        // Any previously cached Cloud Relay device absent from the latest ListInstances snapshot is no longer online
        for idx in updatedHosts.indices where updatedHosts[idx].channel == .cloudRelay && !seenIds.contains(updatedHosts[idx].instanceId) {
            updatedHosts[idx].isOnline = false
        }

        var nextActiveHost = activeHost
        if let activeInst = preferredActiveInstance {
            let nextURL = URL(string: "\(originPrefix)/r/\(activeInst.uuid)") ?? activeHost.endpointURL
            let refreshedHost = RemoteHostInstance(
                instanceId: activeInst.uuid,
                hostname: activeInst.name,
                version: activeInst.version,
                channel: .cloudRelay,
                endpointURL: nextURL,
                isOnline: activeInst.status.isReachable,
                latencyMs: effectiveLatency
            )
            nextActiveHost = refreshedHost
            if let idx = updatedHosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                updatedHosts[idx] = refreshedHost
            } else {
                updatedHosts.insert(refreshedHost, at: 0)
            }
        } else if nextActiveHost.channel == .cloudRelay {
            if let matchedActive = relayInstances.first(where: { $0.uuid == nextActiveHost.instanceId }) {
                nextActiveHost.hostname = matchedActive.name
                nextActiveHost.version = matchedActive.version
                nextActiveHost.isOnline = matchedActive.status.isReachable
                nextActiveHost.latencyMs = effectiveLatency
            } else if nextActiveHost.instanceId != "unpaired" && !nextActiveHost.instanceId.isEmpty {
                // Active Cloud Relay device disappeared from authoritative ListInstances roster -> mark offline cleanly.
                nextActiveHost.isOnline = false
            }
        }

        if updatedHosts != hosts {
            hosts = updatedHosts
        }
        if nextActiveHost != activeHost {
            activeHost = nextActiveHost
        }
        if activeHost.channel == .cloudRelay && !activeHost.isOnline && isLiveBackendConnected {
            isLiveBackendConnected = false
        }
        if isLiveBackendConnected && activeHost.isOnline {
            let nextStatusText: String
            if let pingMs = latencyMs ?? lastPingLatencyMs {
                nextStatusText = "Connected · \(activeHost.hostname) · \(pingMs)ms"
            } else {
                nextStatusText = "Connected · \(activeHost.hostname)"
            }
            if connectionStatusText != nextStatusText {
                connectionStatusText = nextStatusText
            }
        } else if hasPairedBackend && !activeHost.isOnline {
            let nextStatusText = "Offline · \(activeHost.hostname)"
            if connectionStatusText != nextStatusText {
                connectionStatusText = nextStatusText
            }
        }

        var newNameByUuid: [String: String] = [:]
        var reachableReplacementByOfflineUuid: [String: RelayInstanceInfo] = [:]
        let reachableRelays = relayInstances.filter(\.status.isReachable)
        for inst in relayInstances {
            newNameByUuid[inst.uuid] = inst.name
            if !inst.status.isReachable {
                let instNameLower = inst.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if let replacement = reachableRelays.first(where: {
                    $0.uuid != inst.uuid
                        && $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != instNameLower
                        && $0.sameHostFamily(as: inst.name)
                }) {
                    reachableReplacementByOfflineUuid[inst.uuid] = replacement
                }
            }
        }
        newNameByUuid[activeHost.instanceId] = activeHost.hostname

        let prevInstInList = relayInstances.first(where: { $0.uuid == previousActiveId })
        let activeUuidRotated = previousActiveId != activeHost.instanceId
            && previousActiveId != "unpaired"
            && previousActiveId != "auto"
            && !previousActiveId.isEmpty
            && (prevInstInList == nil || (!prevInstInList!.status.isReachable && activeHost.isOnline && (prevInstInList!.name == activeHost.hostname || prevInstInList!.sameHostFamily(as: activeHost.hostname))))
        let activeNameChanged = previousActiveHostname != activeHost.hostname
        let previousNameStillPresent = newNameByUuid.values.contains(previousActiveHostname)

        var updatedWorkspaces = workspaces
        var workspacesChanged = false
        for idx in updatedWorkspaces.indices where !updatedWorkspaces[idx].isCloud {
            if let u = updatedWorkspaces[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    if updatedWorkspaces[idx].originInstanceUuid != replacement.uuid || updatedWorkspaces[idx].originHostName != replacement.name {
                        updatedWorkspaces[idx].originInstanceUuid = replacement.uuid
                        updatedWorkspaces[idx].originHostName = replacement.name
                        workspacesChanged = true
                    }
                } else if activeUuidRotated && u == previousActiveId {
                    if updatedWorkspaces[idx].originInstanceUuid != activeHost.instanceId || updatedWorkspaces[idx].originHostName != activeHost.hostname {
                        updatedWorkspaces[idx].originInstanceUuid = activeHost.instanceId
                        updatedWorkspaces[idx].originHostName = activeHost.hostname
                        workspacesChanged = true
                    }
                } else if let freshName = newNameByUuid[u], updatedWorkspaces[idx].originHostName != freshName {
                    updatedWorkspaces[idx].originHostName = freshName
                    workspacesChanged = true
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedWorkspaces[idx].originHostName == previousActiveHostname {
                updatedWorkspaces[idx].originHostName = activeHost.hostname
                workspacesChanged = true
            }
        }
        if workspacesChanged {
            workspaces = updatedWorkspaces
        }

        var updatedSummaries = summaries
        var summariesChanged = false
        for idx in updatedSummaries.indices where !updatedSummaries[idx].isCloud {
            if let u = updatedSummaries[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    updatedSummaries[idx].originInstanceUuid = replacement.uuid
                    updatedSummaries[idx].originHostName = replacement.name
                    summariesChanged = true
                } else if activeUuidRotated && u == previousActiveId {
                    updatedSummaries[idx].originInstanceUuid = activeHost.instanceId
                    updatedSummaries[idx].originHostName = activeHost.hostname
                    summariesChanged = true
                } else if let freshName = newNameByUuid[u] {
                    if updatedSummaries[idx].originHostName != freshName {
                        updatedSummaries[idx].originHostName = freshName
                        summariesChanged = true
                    }
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedSummaries[idx].originHostName == previousActiveHostname {
                updatedSummaries[idx].originHostName = activeHost.hostname
                summariesChanged = true
            }
        }
        if summariesChanged {
            summaries = updatedSummaries
        }

        var updatedProjects = projects
        var projectsChanged = false
        for idx in updatedProjects.indices where updatedProjects[idx].runtime != .cloud {
            if let u = updatedProjects[idx].originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    updatedProjects[idx].originInstanceUuid = replacement.uuid
                    updatedProjects[idx].hostName = replacement.name
                    if updatedProjects[idx].isNoProject {
                        updatedProjects[idx].pathDisplay = "Unassigned · \(replacement.name)"
                    }
                    projectsChanged = true
                } else if activeUuidRotated && u == previousActiveId {
                    updatedProjects[idx].originInstanceUuid = activeHost.instanceId
                    updatedProjects[idx].hostName = activeHost.hostname
                    if updatedProjects[idx].isNoProject {
                        updatedProjects[idx].pathDisplay = "Unassigned · \(activeHost.hostname)"
                    }
                    projectsChanged = true
                } else if let freshName = newNameByUuid[u] {
                    if updatedProjects[idx].hostName != freshName {
                        updatedProjects[idx].hostName = freshName
                        if updatedProjects[idx].isNoProject {
                            updatedProjects[idx].pathDisplay = "Unassigned · \(freshName)"
                        }
                        projectsChanged = true
                    }
                }
            } else if activeNameChanged && !previousNameStillPresent && updatedProjects[idx].hostName == previousActiveHostname {
                updatedProjects[idx].hostName = activeHost.hostname
                if updatedProjects[idx].isNoProject {
                    updatedProjects[idx].pathDisplay = "Unassigned · \(activeHost.hostname)"
                }
                projectsChanged = true
            }
        }
        if projectsChanged {
            projects = updatedProjects
        }

        // Reconcile any active unsent pending draft's target host UUID/name when a host rotates after restart.
        if var draft = pendingDraftConversation, !draft.isCloud {
            if let u = draft.originInstanceUuid {
                if let replacement = reachableReplacementByOfflineUuid[u] {
                    draft.originInstanceUuid = replacement.uuid
                    draft.originHostName = replacement.name
                    pendingDraftConversation = draft
                } else if activeUuidRotated && u == previousActiveId {
                    draft.originInstanceUuid = activeHost.instanceId
                    draft.originHostName = activeHost.hostname
                    pendingDraftConversation = draft
                } else if let freshName = newNameByUuid[u], draft.originHostName != freshName {
                    draft.originHostName = freshName
                    pendingDraftConversation = draft
                }
            }
        }

        // Keep Swift `rpcClient` relay topology in sync with KMP/store updates so Swift-backed
        // RPCs (e.g. Automations fallback, ManageSidecar) never read a stale offline roster.
        if activeHost.channel == .cloudRelay, let client = rpcClient {
            let syncUuid = activeHost.instanceId
            let syncAuthUser = activeAuthUser
            let syncInstances = relayInstances
            Task {
                await client.seedRelayState(
                    resolvedInstanceUuid: syncUuid,
                    authUser: syncAuthUser,
                    relayApiKey: nil,
                    relayInstances: syncInstances
                )
            }
        }

        if !isVerificationMode && (projectsChanged || summariesChanged) {
            let localHostsSnapshot = pairedLocalHosts
            let storeRef = projectionStore
            Task { [weak self] in
                await self?.persistHostProjections()
                if !localHostsSnapshot.isEmpty {
                    await storeRef.saveKnownHosts(localHostsSnapshot)
                }
            }
        } else if !isVerificationMode && !pairedLocalHosts.isEmpty {
            let localHostsSnapshot = pairedLocalHosts
            let storeRef = projectionStore
            Task {
                await storeRef.saveKnownHosts(localHostsSnapshot)
            }
        }

        if persistKeychainIfChanged
            && !isVerificationMode
            && hasPairedBackend
            && activeHost.channel == .cloudRelay
            && (activeNameChanged || previousActiveId != activeHost.instanceId) {
            let updatedHostname = activeHost.hostname
            let updatedUuid = activeHost.instanceId
            let updatedEndpoint = activeHost.endpointURL.absoluteString
            let updatedAuthUser = activeAuthUser
            persistPairedHostLaunchHint(
                PairedHostLaunchHint(
                    instanceId: updatedUuid,
                    hostname: updatedHostname,
                    channel: .cloudRelay,
                    endpointURLString: updatedEndpoint
                )
            )
            let secretStoreRef = secretStore
            Task {
                if var saved = await secretStoreRef.loadCredentials(),
                   saved.channel == .cloudRelay {
                    var changed = false
                    if saved.hostname != updatedHostname {
                        saved.hostname = updatedHostname
                        changed = true
                    }
                    if saved.resolvedInstanceUuid != updatedUuid {
                        saved.resolvedInstanceUuid = updatedUuid
                        changed = true
                    }
                    if saved.endpointURLString != updatedEndpoint {
                        saved.endpointURLString = updatedEndpoint
                        changed = true
                    }
                    if !updatedAuthUser.isEmpty && saved.authUser != updatedAuthUser {
                        saved.authUser = updatedAuthUser
                        changed = true
                    }
                    if changed {
                        await secretStoreRef.saveCredentials(saved)
                    }
                }
            }
        }
        reconcileSelectedHostScopeWithHosts()
    }

    internal func applyRelayProbeMetadata(
        _ probe: HostReachabilityProbeResult,
        allowCrossHostFallback: Bool
    ) {
        lastPingLatencyMs = probe.latencyMs
        let approvedActiveInst: RelayInstanceInfo? = {
            guard let activeInst = probe.activeRelayInstance else { return nil }
            let matchesCurrentOrFamily = activeInst.uuid == activeHost.instanceId
                || activeInst.matches(identifier: activeHost.hostname)
                || activeInst.sameHostFamily(as: activeHost.hostname)
            return (allowCrossHostFallback || matchesCurrentOrFamily) ? activeInst : nil
        }()
        let rotatedLocalScopeTarget: RelayInstanceInfo? = {
            guard case .localHost(let scopeId, let scopeName) = selectedHostScope,
                  let activeInst = approvedActiveInst,
                  activeInst.status.isReachable,
                  activeInst.uuid != scopeId,
                  !probe.availableRelayInstances.contains(where: { $0.uuid == scopeId && $0.status.isReachable }),
                  activeInst.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != scopeName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
                  activeInst.sameHostFamily(as: scopeName) else {
                return nil
            }
            return activeInst
        }()

        if !probe.availableRelayInstances.isEmpty {
            syncRelayInstancesToHosts(
                probe.availableRelayInstances,
                latencyMs: probe.latencyMs,
                preferredActiveInstance: approvedActiveInst
            )
            if let rotated = rotatedLocalScopeTarget {
                selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                persistSelectedHostScope()
            }
        } else if let activeInst = approvedActiveInst {
            if probe.isSelectedHostOnline {
                syncRelayInstancesToHosts(
                    [activeInst],
                    latencyMs: probe.latencyMs,
                    preferredActiveInstance: activeInst
                )
            } else {
                let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                let nextURL = URL(string: "\(originPrefix)/r/\(activeInst.uuid)") ?? activeHost.endpointURL
                let refreshedHost = RemoteHostInstance(
                    instanceId: activeInst.uuid,
                    hostname: activeInst.name,
                    version: activeInst.version,
                    channel: .cloudRelay,
                    endpointURL: nextURL,
                    isOnline: false,
                    latencyMs: probe.latencyMs
                )
                activeHost = refreshedHost
                if let idx = hosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                    hosts[idx] = refreshedHost
                } else {
                    hosts.insert(refreshedHost, at: 0)
                }
                reconcileSelectedHostScopeWithHosts()
            }
        } else {
            var updatedHost = activeHost
            updatedHost.latencyMs = probe.latencyMs
            updatedHost.isOnline = probe.isSelectedHostOnline
            activeHost = updatedHost
            if let idx = hosts.firstIndex(where: { $0.instanceId == updatedHost.instanceId }) {
                hosts[idx] = updatedHost
            }
        }
        let isOnlineNow = probe.isSelectedHostOnline && activeHost.isOnline
        if isOnlineNow || (activeHost.channel == .cloudRelay && probe.isCloudReachable) {
            isCloudReauthRequired = false
            isAutomationsAuthExpired = false
            shouldClearCookiesOnNextCloudReauth = false
        }
        let cloudOnlineNow = (activeHost.channel == .cloudRelay)
            ? ((probe.isCloudReachable || isOnlineNow) && !isCloudReauthRequired)
            : isOnlineNow
        let isLocalHostScope: Bool = {
            if case .localHost = selectedHostScope { return true }
            return false
        }()
        isLiveBackendConnected = isOnlineNow
        isCloudOnline = cloudOnlineNow
        if isOnlineNow {
            connectionErrorText = nil
            connectionStatusText = "Connected · \(activeHost.hostname) · \(probe.latencyMs)ms"
            connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
        } else {
            if cloudOnlineNow && activeHost.channel == .cloudRelay && !isLocalHostScope {
                connectionErrorText = nil
                connectionStatusText = "Cloud Online · Local hosts offline"
            } else {
                connectionStatusText = "Offline · \(activeHost.hostname)"
            }
            if !isNetworkingSuspended && isDeviceNetworkReachable && hasPairedBackend {
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            }
        }
    }

    /// Lightweight summary reconciliation used by iOS Dynamic Island's background grace window
    /// while active runs are in flight. Never runs when offline or suspended.
    public func refreshActiveLiveProgressOnce() async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              hasPairedBackend,
              (kmpEngine != nil || rpcClient != nil) else {
            return
        }
        if isLiveBackendConnected && activeHost.isOnline {
            await refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true
            )
        } else if isCloudOnline && !isCloudReauthRequired {
            await refreshWorkspacesAndSummaries(
                forceFullSync: false,
                includeAutomations: false,
                skipRelayMetadataProbe: true,
                targetScope: .antigravityCloud
            )
        }
    }

    internal func performLightweightHeartbeatTick(
        allowFullReconciliation: Bool,
        cloudOnlyReconciliation: Bool = false
    ) async {
        guard !isNetworkingSuspended, isDeviceNetworkReachable, (kmpEngine != nil || rpcClient != nil) else { return }
        let generation = hostSwitchGeneration
        let isRelay = (activeHost.channel == .cloudRelay)
        let probeTimeout: TimeInterval = isRelay ? 10.0 : 3.0
        let allowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)

        do {
            let wasOfflineBeforeProbe = !isLiveBackendConnected || !activeHost.isOnline
            let shouldDeferKmpOffline = isRelay && !wasOfflineBeforeProbe && isDeviceNetworkReachable
            let probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: false,
                    deferOfflineTransition: shouldDeferKmpOffline
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: probeTimeout,
                    allowCrossHostFallback: allowCrossHost
                )
            } else {
                return
            }
            guard self.hostSwitchGeneration == generation else { return }
            var effectiveProbe = probe

            // Soft-offline protection: absorb single transient Cloud Relay DISCONNECTED blips
            // on an already-online host via one confirmation recheck before flipping the UI offline.
            if !effectiveProbe.isSelectedHostOnline && !wasOfflineBeforeProbe && isRelay && isDeviceNetworkReachable {
                recordConnectionDiagnostic(
                    code: "soft-offline-pending",
                    detail: "Heartbeat reported host offline; rechecking before UI flip"
                )
                let confirmDelay = softOfflineConfirmDelaySeconds
                if confirmDelay > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(confirmDelay * 1_000_000_000))
                }
                guard !Task.isCancelled,
                      self.hostSwitchGeneration == generation,
                      !self.isNetworkingSuspended,
                      self.isDeviceNetworkReachable else {
                    return
                }
                if let kmpEngine {
                    effectiveProbe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHost,
                        verifyEndToEnd: false,
                        deferOfflineTransition: false
                    )
                } else if let client = rpcClient {
                    effectiveProbe = try await client.probeHostReachability(
                        timeoutInterval: probeTimeout,
                        allowCrossHostFallback: allowCrossHost
                    )
                }
                guard self.hostSwitchGeneration == generation else { return }
                if effectiveProbe.isSelectedHostOnline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-absorbed",
                        detail: "Transient heartbeat DISCONNECTED blip absorbed on recheck"
                    )
                } else {
                    recordConnectionDiagnostic(
                        code: "host-offline-confirmed",
                        detail: "Host confirmed offline on heartbeat recheck"
                    )
                }
            }

            applyRelayProbeMetadata(effectiveProbe, allowCrossHostFallback: allowCrossHost)

            if !effectiveProbe.isSelectedHostOnline {
                let hasReachablePeers = effectiveProbe.availableRelayInstances.contains(where: \.status.isReachable)
                markBackendOffline(
                    error: AntigravityRPCError.httpError(
                        statusCode: 503,
                        body: "\(activeHost.hostname) is offline"
                    ),
                    preservePeerOnlineStates: hasReachablePeers,
                    preserveCloudOnline: effectiveProbe.isCloudReachable
                )
                return
            }

            consecutiveSyncFailures = 0
            reconnectAttemptCount = 0
            nextReconnectAt = nil
            lastBackendActivityAt = Date()

            if wasOfflineBeforeProbe {
                markBackendReconnected(forceReconnectedActions: true)
            } else {
                connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
            }

            if effectiveProbe.relayTopologyChanged {
                cancelAllSummaryStreams()
                lastStreamReopenAttemptAt = .distantPast
                ensureActiveSummaryStreamRunning()
                await refreshWorkspacesAndSummaries(
                    forceFullSync: true,
                    includeAutomations: false,
                    skipRelayMetadataProbe: true
                )
            } else {
                if let engine = kmpEngine {
                    if kmpSummaryStreamTask == nil {
                        startKmpSummarySubscriptionIfNeeded()
                    } else if kmpConnectionStateTask == nil {
                        startKmpConnectionStateSubscriptionIfNeeded()
                    }
                    if !engine.isSummaryStreamHealthy && !engine.isUsingShortPollingFallback {
                        _ = await engine.ensureSummaryStreamRunning(forceRestart: false)
                    }
                } else {
                    let missingLocalStream: Bool = {
                        if isRelay, case .localHost(let selectedId, _) = selectedHostScope {
                            return localSummaryStreamTasks[selectedId] == nil
                        }
                        return localSummaryStreamTasks.isEmpty
                            || (isRelay && availableRelayInstances.contains { $0.status.isReachable && localSummaryStreamTasks[$0.uuid] == nil })
                    }()
                    let missingCloudStream = (cloudSummaryStreamTask == nil)
                    let allowStreamReopen = !isSwiftSummaryStreamInShortPollingFallback || Date() >= nextSwiftSummaryStreamRetryAt
                    if allowStreamReopen && (missingLocalStream || missingCloudStream) {
                        ensureSummaryEnvelopeStreamRunning()
                    }
                }
                if allowFullReconciliation || isUsingShortPollingFallback {
                    await refreshWorkspacesAndSummaries(
                        forceFullSync: false,
                        includeAutomations: false,
                        skipRelayMetadataProbe: true
                    )
                } else if cloudOnlyReconciliation {
                    await refreshWorkspacesAndSummaries(
                        forceFullSync: false,
                        includeAutomations: false,
                        skipRelayMetadataProbe: true,
                        targetScope: .antigravityCloud
                    )
                }
            }
            if isRelay && !isCloudReauthRequired {
                Task { [weak self] in
                    await self?.triggerProactiveCloudSessionRenewalIfStale()
                }
            }
        } catch {
            guard self.hostSwitchGeneration == generation else { return }
            if Self.isBackendOfflineError(error) {
                consecutiveSyncFailures += 1
                let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: error
                )
                if consecutiveSyncFailures >= threshold {
                    markBackendOffline(error: error)
                }
            }
        }
    }

    /// Triggers foreground-only proactive headless browser renewal when rotating Google Cloud Relay
    /// cookies (`__Secure-1PSIDTS`, `SIDCC`) are older than 12 minutes. Zero background activity.
    public func triggerProactiveCloudSessionRenewalIfStale(force: Bool = false) async {
        guard !isVerificationMode,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              hasPairedBackend,
              activeHost.channel == .cloudRelay,
              !isCloudReauthRequired else {
            return
        }
        if let kmpEngine {
            _ = await kmpEngine.renewCloudSessionIfStale(force: force)
            return
        }
        guard let client = rpcClient, let renewer = liveSessionRenewer else { return }
        let intervalSeconds: TimeInterval = 12 * 60
        let expiryLeadSeconds: TimeInterval = 60 * 60
        let expiryRetryCooldownSeconds: TimeInterval = 5 * 60
        let now = Date()
        let freshAt = await client.lastCookieFreshDate()
        let earliestExpiry = await client.earliestCookieExpiryDate()
        let elapsedSinceAttempt = now.timeIntervalSince(lastProactiveCloudRenewalCheckAt)
        let dueByExpiryLead = earliestExpiry.map { $0.timeIntervalSince(now) <= expiryLeadSeconds } == true
            && elapsedSinceAttempt >= expiryRetryCooldownSeconds
        let dueByRotationKeepAlive = now.timeIntervalSince(freshAt) >= intervalSeconds
            && elapsedSinceAttempt >= intervalSeconds
        if !force && !dueByExpiryLead && !dueByRotationKeepAlive {
            return
        }
        let renewalReason: String = force
            ? "forced-keepalive"
            : (dueByExpiryLead ? "expiring-within-1h" : "proactive-keepalive")
        lastProactiveCloudRenewalCheckAt = now
        let originPrefix = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)?.relayOrigin
            ?? SAPISIDHashGenerator.defaultOrigin
        guard let outcome = await renewer(originPrefix, renewalReason),
              !outcome.requiresInteractiveSignIn,
              let freshCookie = outcome.cookieHeader,
              !freshCookie.isEmpty else {
            return
        }
        let applied = await client.applyRenewedSession(
            cookieHeader: freshCookie,
            relayApiKey: outcome.relayApiKey,
            authUser: outcome.authUser,
            earliestCookieExpiresAtEpochMs: outcome.earliestCookieExpiresAtEpochMs
        )
        if applied,
           let newKey = outcome.relayApiKey?.trimmingCharacters(in: .whitespacesAndNewlines),
           !newKey.isEmpty,
           !SAPISIDHashGenerator.isLoopbackOrigin(originPrefix) {
            await secretStore.saveRelayWebApiKey(newKey, forOrigin: originPrefix)
        }
    }

    internal func ensureActiveSummaryStreamRunning() {
        if let engine = kmpEngine {
            if kmpSummaryStreamTask == nil {
                startKmpSummarySubscriptionIfNeeded()
            }
            Task {
                _ = await engine.ensureSummaryStreamRunning(forceRestart: false)
            }
        } else {
            ensureSummaryEnvelopeStreamRunning()
        }
    }

    internal func performOfflineRecoveryProbe() async -> Bool {
        guard !isNetworkingSuspended, isDeviceNetworkReachable, (kmpEngine != nil || rpcClient != nil) else { return false }
        let generation = hostSwitchGeneration
        let isRelay = (activeHost.channel == .cloudRelay)
        let probeTimeout: TimeInterval = isRelay ? 10.0 : 3.0
        let allowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)

        do {
            let probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: true
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: probeTimeout,
                    allowCrossHostFallback: allowCrossHost,
                    verifyEndToEnd: true
                )
            } else {
                return false
            }
            guard self.hostSwitchGeneration == generation else { return false }
            applyRelayProbeMetadata(probe, allowCrossHostFallback: allowCrossHost)
            guard probe.isSelectedHostOnline else {
                isLiveBackendConnected = false
                if isRelay && probe.isCloudReachable && !isCloudReauthRequired {
                    isCloudOnline = true
                    if allowCrossHost {
                        connectionErrorText = nil
                        connectionStatusText = "Cloud Online · Local hosts offline"
                    }
                    let cloudSyncInterval = self.hasActiveLiveTasks
                        ? ConnectionPowerPolicy.activeLiveSyncInterval(
                            channel: activeHost.channel,
                            isLowPowerMode: isLowPowerModeEnabled
                        )
                        : ConnectionPowerPolicy.onlineFullSyncInterval(
                            channel: activeHost.channel,
                            isLowPowerMode: isLowPowerModeEnabled
                        )
                    if Date().timeIntervalSince(lastFullSyncAt) >= cloudSyncInterval {
                        await refreshWorkspacesAndSummaries(
                            forceFullSync: false,
                            includeAutomations: false,
                            skipRelayMetadataProbe: true,
                            targetScope: .antigravityCloud
                        )
                    }
                    await replayPendingOutbox()
                } else {
                    isCloudOnline = false
                    connectionStatusText = "Offline · \(activeHost.hostname)"
                }
                return false
            }
            markBackendReconnected(forceReconnectedActions: true)
            await refreshWorkspacesAndSummaries(
                forceFullSync: true,
                includeAutomations: selectedTab == .automations,
                skipRelayMetadataProbe: true
            )
            return true
        } catch {
            guard self.hostSwitchGeneration == generation else { return false }
            let needsKmpClientRestore: Bool = {
                guard let kmpEngine else { return false }
                if !kmpEngine.hasActiveBackendClient { return true }
                if case let AntigravityRPCError.httpError(code, body) = error,
                   code == 503 && body.localizedCaseInsensitiveContains("no active backend client") {
                    return true
                }
                return false
            }()
            if needsKmpClientRestore {
                let priorAttempt = reconnectAttemptCount
                _ = await restoreSavedBackendSession()
                if isLiveBackendConnected && activeHost.isOnline {
                    return true
                }
                // Preserve exponential backoff progression across restore retries instead of resetting to 3s.
                let nextAttempt = min(priorAttempt + 1, ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count)
                reconnectAttemptCount = nextAttempt
                if !isNetworkingSuspended && isDeviceNetworkReachable && hasPairedBackend {
                    let delaySec = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                        attempt: nextAttempt,
                        isLowPowerMode: isLowPowerModeEnabled
                    )
                    nextReconnectAt = Date().addingTimeInterval(delaySec)
                    connectionLifecyclePhase = .offlineBackoff(attempt: nextAttempt, nextRetrySeconds: delaySec)
                }
                return false
            }
            if Self.isBackendOfflineError(error) {
                connectionErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                if case AntigravityRPCError.unauthorized = error {
                    // Auth expired requires user re-sign-in; immediately cap backoff to avoid noisy 401 retries
                    if isRelay {
                        isCloudReauthRequired = true
                        shouldClearCookiesOnNextCloudReauth = false
                    }
                    isCloudOnline = false
                    reconnectAttemptCount = ConnectionPowerPolicy.offlineBackoffScheduleSeconds.count
                    connectionStatusText = isRelay ? "Google Sign-In Expired" : "Offline · \(activeHost.hostname) (Auth Expired)"
                } else {
                    if !isRelay {
                        isCloudOnline = false
                    }
                    connectionStatusText = "Offline · \(activeHost.hostname)"
                }
            }
            return false
        }
    }

    /// Handles both Antigravity 2.0.11+ `{"updates": {"<cascadeId>": {...}}, "deletes": [...]}` frames
    /// and single-cascade `{"cascadeId": "...", "status": "..."}` frames.
    internal struct DecodedSingleCascadeSummaryEvent: Sendable {
        let cascadeId: String
        let statusRaw: String
        let stepCount: Int?
        let title: String?
        let explicitSubtitle: String?
    }

    nonisolated internal static func extractSingleCascadeSummaryEvent(
        from event: [String: JSONValue]
    ) -> DecodedSingleCascadeSummaryEvent? {
        guard let cid = event["cascadeId"]?.stringValue else { return nil }
        return DecodedSingleCascadeSummaryEvent(
            cascadeId: cid,
            statusRaw: event["status"]?.stringValue ?? "CORTEX_STEP_STATUS_IN_PROGRESS",
            stepCount: event["stepCount"]?.intValue,
            title: event["title"]?.stringValue,
            explicitSubtitle: event["summary"]?.stringValue
        )
    }

    internal func applyJetboxSummaryEvent(
        _ event: [String: JSONValue],
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        let existingCloudProjects = projects.filter { $0.runtime == .cloud }
        let cloudProjById: [String: ProjectWorkspace] = Dictionary(
            existingCloudProjects.map { cp in (cp.cloudProjectId ?? cp.id, cp) },
            uniquingKeysWith: { first, _ in first }
        )
        let effectiveOriginUuid = originInstanceUuid ?? activeHost.instanceId
        let effectiveOriginHost = forceCloud ? "Antigravity" : (originHostName ?? activeHost.hostname)
        let decodedBatch = AntigravityRPCClient.decodeJetboxSummariesEvent(
            event,
            forceCloud: forceCloud,
            originInstanceUuid: effectiveOriginUuid,
            originHostName: effectiveOriginHost,
            cloudProjectsById: cloudProjById
        )
        let singleEvent = Self.extractSingleCascadeSummaryEvent(from: event)
        applyDecodedJetboxSummaryBatch(
            upserts: decodedBatch.upserts,
            deletes: decodedBatch.deletes,
            singleEvent: singleEvent,
            forceCloud: forceCloud,
            originInstanceUuid: originInstanceUuid,
            originHostName: originHostName
        )
    }

    internal func applyDecodedJetboxSummaryBatch(
        upserts: [CascadeSummary],
        deletes: [String],
        singleEvent: DecodedSingleCascadeSummaryEvent?,
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil
    ) {
        var didMutateSummaries = false
        var activeChatNeedsStepSync = false
        let existingCloudProjects = projects.filter { $0.runtime == .cloud }
        let effectiveOriginUuid = originInstanceUuid ?? activeHost.instanceId
        let effectiveOriginHost = forceCloud ? "Antigravity" : (originHostName ?? activeHost.hostname)

        if !upserts.isEmpty {
            let now = Date()
            let hadPriorSummaries = !summaries.isEmpty
            var workingSummaries = summaries
            var indexById: [String: Int] = [:]
            indexById.reserveCapacity(workingSummaries.count + upserts.count)
            for (i, s) in workingSummaries.enumerated() where indexById[s.cascadeId] == nil {
                indexById[s.cascadeId] = i
            }
            var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
            var newlyInserted: [CascadeSummary] = []

            for decoded in upserts {
                let cid = decoded.cascadeId
                if let idx = indexById[cid] {
                    let existing = workingSummaries[idx]
                    let prevStepCount = existing.stepCount
                    var merged = decoded
                    if existing.hasResolvedTitle && !merged.hasResolvedTitle {
                        merged.title = existing.title
                        merged.hasResolvedTitle = true
                    } else if merged.hasResolvedTitle {
                        hydratingCascadeIds.remove(cid)
                        settledEmptyTitleCascadeIds.remove(cid)
                    }
                    if existing.isCloud && !merged.isCloud {
                        merged.isCloud = true
                        merged.originHostName = "Antigravity"
                    }
                    merged.isPinned = resolveMergedPinState(
                        cascadeId: cid,
                        existingPinned: existing.isPinned,
                        incoming: decoded,
                        now: now
                    )
                    merged.isArchived = resolveMergedArchiveState(
                        existingArchived: existing.isArchived,
                        incoming: decoded
                    )
                    merged.permissionPreset = resolveMergedPermissionPreset(
                        existingPreset: existing.permissionPreset,
                        incoming: decoded
                    )
                    merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || decoded.hasAuthoritativeAnnotations
                    merged.stepCount = max(prevStepCount, decoded.stepCount)
                    merged.currentStepIndex = max(1, merged.stepCount)
                    merged.totalSteps = max(1, merged.stepCount)
                    merged.cloudProjectId = decoded.cloudProjectId ?? existing.cloudProjectId
                    merged.localProjectId = merged.isCloud ? nil : (decoded.localProjectId ?? existing.localProjectId)

                    // Prevent a different peer window's stale IDLE snapshot from clobbering an active run at equal stepCount
                    let sameOrigin = (decoded.originInstanceUuid == nil)
                        || (existing.originInstanceUuid == nil)
                        || (decoded.originInstanceUuid == existing.originInstanceUuid)
                    if !sameOrigin
                        && decoded.stepCount <= prevStepCount
                        && (existing.status == .inProgress || existing.status == .pending || existing.status == .waiting || existing.status == .blocked)
                        && (merged.status == .unspecified || merged.status == .done) {
                        merged.status = existing.status
                        merged.originInstanceUuid = existing.originInstanceUuid
                        merged.originHostName = existing.originHostName
                    }

                    let stepCountAdvanced = merged.stepCount > prevStepCount
                    let timestampAdvanced = decoded.updatedAt.timeIntervalSince(existing.updatedAt) > 0.5
                    let isWaitingConfirmedBySteps = (existing.status == .waiting || existing.status == .blocked)
                        && merged.status == .unspecified
                        && !stepCountAdvanced
                        && !timestampAdvanced
                        && stepConfirmedWaitingCascadeIds.contains(cid)
                    if isWaitingConfirmedBySteps {
                        merged.status = existing.status
                    } else if stepCountAdvanced || timestampAdvanced || (merged.status != .waiting && merged.status != .blocked) {
                        stepConfirmedWaitingCascadeIds.remove(cid)
                    }

                    let rawDecodedStatus = merged.status
                    if let optimisticExpiry = optimisticActiveUntilByCascadeId[cid],
                       optimisticExpiry > now,
                       merged.status != .waiting && merged.status != .blocked && merged.status != .error && merged.status != .cancelled {
                        merged.status = .inProgress
                    }

                    let latestViewed = [existing.lastUserViewTime, decoded.lastUserViewTime].compactMap { $0 }.max()
                    merged.lastUserViewTime = latestViewed

                    let rawLeftActiveRun = (existing.status == .inProgress || existing.status == .pending)
                        && rawDecodedStatus != .inProgress
                        && rawDecodedStatus != .pending
                    let statusChanged = merged.status != existing.status
                        || rawDecodedStatus == .error
                        || rawDecodedStatus == .cancelled
                        || rawLeftActiveRun
                    let isActivelyRunningOrWaiting = merged.status == .inProgress
                        || merged.status == .pending
                        || merged.status == .waiting
                        || merged.status == .blocked
                    let hasNewActivity = stepCountAdvanced || timestampAdvanced
                    if hasNewActivity {
                        if activeRoute != .cascadeChat(cid) {
                            merged.isUnread = (merged.status != .inProgress && merged.status != .pending)
                            locallyViewedAtByCascadeId.removeValue(forKey: cid)
                        } else {
                            merged.isUnread = false
                            locallyViewedAtByCascadeId[cid] = now
                        }
                    } else if merged.status == .inProgress || merged.status == .pending {
                        merged.isUnread = false
                    } else if let latestViewed {
                        merged.isUnread = merged.updatedAt.timeIntervalSince(latestViewed) > 0.5
                            || merged.status == .waiting
                            || merged.status == .blocked
                    } else {
                        merged.isUnread = decoded.isUnread || existing.isUnread
                    }

                    if let localViewed = locallyViewedAtByCascadeId[cid], merged.updatedAt <= localViewed {
                        merged.isUnread = false
                    }
                    merged.isUnread = resolveMergedUnreadState(
                        cascadeId: cid,
                        fallbackUnread: merged.isUnread,
                        incoming: decoded,
                        now: now
                    )

                    if merged.status == .waiting || merged.status == .blocked {
                        merged.pendingInteractionTitle = decoded.pendingInteractionTitle ?? existing.pendingInteractionTitle
                    } else {
                        merged.pendingInteractionTitle = nil
                    }
                    merged.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                        status: merged.status,
                        stepCount: merged.stepCount,
                        isUnread: merged.isUnread
                    )
                    if merged != existing {
                        workingSummaries[idx] = merged
                        didMutateSummaries = true
                    }
                    if existing.status != merged.status {
                        pendingNotificationTransitions.append((previous: existing, updated: merged))
                    }
                    let existingLoadedCount = stepsByCascadeId[cid]?.count ?? 0
                    let hasUnfetchedSteps = merged.stepCount > existingLoadedCount
                    if cid == activeCascadeId && (stepCountAdvanced || hasUnfetchedSteps || statusChanged || (timestampAdvanced && isActivelyRunningOrWaiting)) {
                        activeChatNeedsStepSync = true
                    }
                } else {
                    var fresh = decoded
                    if let localViewed = locallyViewedAtByCascadeId[cid], fresh.updatedAt <= localViewed {
                        fresh.isUnread = false
                        fresh.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                            status: fresh.status,
                            stepCount: fresh.stepCount,
                            isUnread: false
                        )
                    }
                    newlyInserted.append(fresh)
                    indexById[cid] = -1
                    didMutateSummaries = true
                    if hadPriorSummaries && (fresh.status == .waiting || fresh.status == .blocked) {
                        pendingNotificationTransitions.append((previous: nil, updated: fresh))
                    }
                    if cid == activeCascadeId {
                        activeChatNeedsStepSync = true
                    }
                }
            }

            if didMutateSummaries {
                if !newlyInserted.isEmpty {
                    workingSummaries.insert(contentsOf: newlyInserted.reversed(), at: 0)
                }
                var byIdMap: [String: CascadeSummary] = Dictionary(
                    workingSummaries.map { ($0.cascadeId, $0) },
                    uniquingKeysWith: { first, _ in first }
                )
                AntigravityRPCClient.reconcileBatchUnreadStates(&byIdMap, now: now)
                for idx in workingSummaries.indices {
                    if let reconciled = byIdMap[workingSummaries[idx].cascadeId] {
                        if let localViewed = locallyViewedAtByCascadeId[reconciled.cascadeId],
                           reconciled.updatedAt <= localViewed {
                            continue
                        }
                        workingSummaries[idx] = reconciled
                    }
                }

                workingSummaries.sort { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt {
                        return lhs.updatedAt > rhs.updatedAt
                    }
                    return lhs.cascadeId < rhs.cascadeId
                }
                let reconciledProjects = Self.reconcileLiveProjects(
                    workspaces: workspaces,
                    summaries: &workingSummaries,
                    existingProjects: projects,
                    hostName: activeHost.hostname,
                    cloudProjects: existingCloudProjects
                )
                if reconciledProjects != projects {
                    projects = reconciledProjects
                }
                if workingSummaries != summaries {
                    summaries = workingSummaries
                } else {
                    didMutateSummaries = false
                }
            }
            if !pendingNotificationTransitions.isEmpty {
                processSummaryNotificationTransitions(pendingNotificationTransitions)
            }
        }

        var didDeleteAny = false
        if !deletes.isEmpty {
            let deletedIds = Set(deletes)
            let beforeCount = summaries.count
            var filtered = summaries
            filtered.removeAll { deletedIds.contains($0.cascadeId) }
            if filtered.count != beforeCount {
                summaries = filtered
                didDeleteAny = true
            }
        }

        if let single = singleEvent {
            let cid = single.cascadeId
            if cid == activeCascadeId {
                activeChatNeedsStepSync = true
            }
            let newStatus = CortexStepStatus.from(jsonName: single.statusRaw)
            if let idx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                var updated = summaries[idx]
                updated.status = newStatus
                if let stepCount = single.stepCount { updated.stepCount = stepCount }
                if let title = single.title, !CascadeSummaryTitleResolver.isPlaceholderTitle(title) {
                    updated.title = title
                    updated.hasResolvedTitle = true
                    hydratingCascadeIds.remove(cid)
                    settledEmptyTitleCascadeIds.remove(cid)
                }
                updated.updatedAt = Date()
                updated.relativeTimeLabel = "now"
                updated.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: newStatus,
                    stepCount: updated.stepCount,
                    isUnread: updated.isUnread,
                    explicitSubtitle: single.explicitSubtitle
                )
                summaries[idx] = updated
                didMutateSummaries = true
            }
        }

        if isLiveBackendConnected && activeHost.isOnline {
            let nextPhase: ConnectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
            if connectionLifecyclePhase != nextPhase {
                connectionLifecyclePhase = nextPhase
            }
        }

        if !activeCascadeId.isEmpty
            && activeRoute == .cascadeChat(activeCascadeId)
            && activeChatNeedsStepSync {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: true,
                forceRefresh: false,
                bypassIdleCache: true,
                cancelInFlight: false
            )
        }

        if !isVerificationMode && (didMutateSummaries || didDeleteAny) {
            let touchedHostKey = Self.projectionHostKey(
                isCloud: forceCloud,
                instanceId: forceCloud ? nil : effectiveOriginUuid,
                hostname: forceCloud ? "Antigravity" : effectiveOriginHost,
                fallbackHostId: activeHost.instanceId,
                fallbackHostName: activeHost.hostname
            )
            scheduleDebouncedHostProjectionPersist(forHostKey: touchedHostKey)
        }
    }

    /// Reconciles summary streaming state from fetched trajectory steps without prematurely flipping
    /// an active turn to `.done` while the agent is preparing its first step or thinking between tool calls,
    /// while refusing to let buried or stale zombie `IN_PROGRESS` steps override an authoritative idle/done status.
    public static func reconcileSummaryStreamingStatus(
        currentStatus: CortexStepStatus,
        remoteSteps: [CascadeStep],
        withinOptimisticSendWindow: Bool,
        explicitServerRunStatus: CortexStepStatus? = nil,
        now: Date = Date(),
        ignoringOptimisticStepIndices: Set<Int> = []
    ) -> (status: CortexStepStatus, stillActive: Bool) {
        let terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(in: remoteSteps)
        if terminalTurnStatus == .error {
            return (.error, false)
        }
        if terminalTurnStatus == .cancelled {
            return (.cancelled, false)
        }
        let turnTail: ArraySlice<CascadeStep> = {
            if let lastUserIdx = remoteSteps.lastIndex(where: { $0.type == .userInput }) {
                return remoteSteps[(lastUserIdx + 1)...]
            }
            return remoteSteps[...]
        }()
        if !CascadeStep.activeMainWaitingSteps(
            in: remoteSteps,
            ignoringStepIndices: ignoringOptimisticStepIndices
        ).isEmpty {
            return (.waiting, false)
        }
        let hasCompletedAssistantReply = (terminalTurnStatus == .done)
        if let explicitServerRunStatus {
            if explicitServerRunStatus == .error || explicitServerRunStatus == .cancelled {
                return (explicitServerRunStatus, false)
            }
            if explicitServerRunStatus == .done || explicitServerRunStatus == .unspecified {
                if withinOptimisticSendWindow && !hasCompletedAssistantReply {
                    return (.inProgress, true)
                }
                return (explicitServerRunStatus, false)
            }
        }
        let currentIsSettledIdle = currentStatus == .done
            || currentStatus == .unspecified
            || currentStatus == .error
            || currentStatus == .cancelled
        if CascadeStep.hasActiveTrailingStep(in: remoteSteps) {
            if !currentIsSettledIdle
                || withinOptimisticSendWindow
                || CascadeStep.hasFreshActiveTrailingStep(in: remoteSteps, now: now) {
                return (.inProgress, true)
            }
            return (currentStatus, false)
        }
        if let lastStep = remoteSteps.last, (lastStep.status == .error || lastStep.status == .cancelled) {
            return (lastStep.status, false)
        }

        let lastVisible = remoteSteps.last(where: { $0.hasRenderableChatContent }) ?? remoteSteps.last
        let endsMidTurn: Bool = {
            guard let lastVisible else { return remoteSteps.isEmpty }
            if lastVisible.isErrorMessageStep || lastVisible.status == .error || lastVisible.status == .cancelled {
                return false
            }
            switch lastVisible.type {
            case .userInput, .taskBoundary, .viewFile, .viewContentChunk, .search, .listDirectory, .codeAction, .generic:
                return true
            case .runCommand:
                return lastVisible.runCommand?.exitCode == nil || !hasCompletedAssistantReply
            default:
                return lastVisible.isGenericToolStep || lastVisible.isUnrecognizedForwardStep
            }
        }()

        if withinOptimisticSendWindow && !hasCompletedAssistantReply {
            return (.inProgress, true)
        }
        if currentStatus == .inProgress || currentStatus == .pending {
            let hasBackgroundInProgress = turnTail.contains(where: {
                !$0.isInternalHousekeepingStep
                    && ($0.status == .inProgress || ($0.status == .pending && !$0.isQueuedInOutbox))
            })
            if hasCompletedAssistantReply && !endsMidTurn && !hasBackgroundInProgress {
                return (.done, false)
            }
            if remoteSteps.isEmpty || endsMidTurn || !hasCompletedAssistantReply || hasBackgroundInProgress {
                return (.inProgress, true)
            }
            return (.done, false)
        }
        return (currentStatus, false)
    }

    /// Returns `true` when an in-flight foreground step synchronization task is already running for `cascadeId`.
    public func hasActiveStepSync(for cascadeId: String) -> Bool {
        !cascadeId.isEmpty && stepPollingTask != nil && activeStepSyncCascadeId == cascadeId
    }

    /// Runs a single forced step synchronization pass for `cascadeId` and awaits its completion.
    /// Used by pull-to-refresh so the native refresh indicator stays active for the actual sync duration,
    /// then automatically resumes live polling if the conversation is still streaming.
    public func refreshStepsForCascade(_ cascadeId: String) async {
        guard !cascadeId.isEmpty else { return }
        syncStepsForCascade(cascadeId, pollUntilIdle: false, forceRefresh: true, cancelInFlight: true)
        let activeTask = stepPollingTask
        await activeTask?.value
        guard !Task.isCancelled, activeCascadeId == cascadeId else { return }
        if isCascadeStreaming, !hasActiveStepSync(for: cascadeId) {
            syncStepsForCascade(cascadeId, pollUntilIdle: true, forceRefresh: false, cancelInFlight: false)
        }
    }

    nonisolated internal static func mergeIncomingStepsPreservingCachedPrefix(
        existing: [CascadeStep],
        incoming: [CascadeStep],
        preserveUnmatchedRecentSteers: Bool = true,
        totalLengthHint: Int? = nil,
        isSnapshotComplete: Bool = true,
        steerSourceSteps: [CascadeStep]? = nil
    ) -> [CascadeStep] {
        guard !incoming.isEmpty else { return existing }
        let canonicalIncoming = CascadeStep.canonicalizeSteps(incoming)
        guard !existing.isEmpty else { return canonicalIncoming }
        let canonicalExisting = CascadeStep.canonicalizeSteps(existing)
        let baseMerged: [CascadeStep] = {
            guard let firstIncomingIdx = canonicalIncoming.first?.stepIndex,
                  let firstExistingIdx = canonicalExisting.first?.stepIndex else {
                return canonicalIncoming
            }
            let isSparseOrPartialUpdate = firstIncomingIdx > 0
                || (!isSnapshotComplete && totalLengthHint != nil && canonicalIncoming.count < (totalLengthHint ?? 0))
            guard isSparseOrPartialUpdate && firstExistingIdx <= firstIncomingIdx else {
                return canonicalIncoming
            }
            var byIdx: [Int: CascadeStep] = [:]
            byIdx.reserveCapacity(canonicalExisting.count + canonicalIncoming.count)
            for step in canonicalExisting {
                if let total = totalLengthHint, total >= 0, step.stepIndex >= total { continue }
                byIdx[step.stepIndex] = step
            }
            for step in canonicalIncoming {
                if let total = totalLengthHint, total >= 0, step.stepIndex >= total { continue }
                byIdx[step.stepIndex] = step
            }
            return byIdx.values.sorted { $0.stepIndex < $1.stepIndex }
        }()

        let steerSource = steerSourceSteps ?? existing
        let steeredExisting = steerSource.filter {
            $0.type == .userInput
                && $0.deliveryStrategy == .nextInvocation
                && !($0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        guard !steeredExisting.isEmpty else { return baseMerged }

        // Match each steered message by occurrence count (`priorCount` of identical normalized user
        // messages strictly before it) rather than a global text Set so repeated short phrases like
        // "ok" / "continue" never collide with earlier turns and get dropped.
        var mergedUserPositionsByNorm: [String: [Int]] = [:]
        for (pos, step) in baseMerged.enumerated() where step.type == .userInput {
            let norm = Self.normalizeOptimisticPrompt(step.userInput)
            if !norm.isEmpty {
                mergedUserPositionsByNorm[norm, default: []].append(pos)
            }
        }
        var positionsToTag = Set<Int>()
        var unmatchedSteers: [CascadeStep] = []
        for localSteer in steeredExisting {
            let norm = Self.normalizeOptimisticPrompt(localSteer.userInput)
            guard !norm.isEmpty else { continue }
            let priorCount = steerSource.reduce(into: 0) { count, step in
                if step.type == .userInput
                    && step.stepIndex < localSteer.stepIndex
                    && Self.normalizeOptimisticPrompt(step.userInput) == norm {
                    count += 1
                }
            }
            let matchesInMerged = mergedUserPositionsByNorm[norm] ?? []
            if matchesInMerged.count > priorCount {
                positionsToTag.insert(matchesInMerged[priorCount])
            } else {
                unmatchedSteers.append(localSteer)
            }
        }

        let tagged: [CascadeStep] = positionsToTag.isEmpty
            ? baseMerged
            : baseMerged.enumerated().map { pos, step in
                guard positionsToTag.contains(pos), step.deliveryStrategy == .unspecified else {
                    return step
                }
                var copy = step
                copy.deliveryStrategy = .nextInvocation
                return copy
            }

        guard preserveUnmatchedRecentSteers, !unmatchedSteers.isEmpty else { return tagged }

        let now = Date()
        let isActivelyStreaming = Self.hasActiveOrPendingSteps(tagged)
        let maxKeepAge: TimeInterval = isActivelyStreaming ? 600.0 : 300.0
        let missingRecentSteers = unmatchedSteers.filter { localSteer in
            let age = now.timeIntervalSince(localSteer.createdAt)
            return age >= 0 && age <= maxKeepAge
        }
        guard !missingRecentSteers.isEmpty else { return tagged }
        var tailIdx = (tagged.map(\.stepIndex).max() ?? -1) + 1
        var result = tagged
        for steerStep in missingRecentSteers {
            var adjusted = steerStep
            adjusted.stepIndex = tailIdx
            tailIdx += 1
            result.append(adjusted)
        }
        return result
    }

    internal func isIdleCachedTrajectoryFresh(
        cascadeId: String,
        cachedSteps: [CascadeStep],
        summary: CascadeSummary?
    ) -> Bool {
        guard !cachedSteps.isEmpty, let summary else { return false }
        let hasOriginOrHydratedTail = (cachedSteps.first?.stepIndex ?? 0) == 0
            || CascadeStep.isHydratedTailSlice(in: cachedSteps)
        guard !CascadeStep.hasSuspiciousStepOrdering(in: cachedSteps),
              hasOriginOrHydratedTail else {
            return false
        }
        guard !hasPendingOptimisticUserTurn(for: cascadeId) else { return false }
        guard !summary.needsTitleHydration else { return false }
        guard !CascadeStep.hasUnansweredLatestUserTurn(in: cachedSteps) else { return false }
        let knownCount = summary.stepCount
        let cachedExtent = CascadeStep.coveredStepExtent(in: cachedSteps)
        let marker = syncedStepsMarkerByCascadeId[cascadeId]
        let satisfiesKnownCountOrSyncedMarker =
            (knownCount > 0 && cachedExtent >= knownCount)
            || (knownCount == 0 && marker != nil && marker!.updatedAt >= summary.updatedAt)
        guard satisfiesKnownCountOrSyncedMarker else { return false }
        let hasActiveSteps = CascadeStep.hasActiveTrailingStep(in: cachedSteps)
            || cachedSteps.contains {
                $0.status == .waiting
                    || $0.status == .blocked
                    || $0.isQueuedInOutbox
            }
        guard !hasActiveSteps else { return false }

        // Completed Desktop conversations frequently report `CASCADE_RUN_STATUS_IDLE` (decoded as `.unspecified`).
        // Allow any non-active settled summary (`.done`, `.error`, `.cancelled`, `.unspecified`) to hit the 0-RTT
        // cache fast-path on cold start as well as warm switches when `cachedSteps.count >= summary.stepCount`.
        let isActiveSummary = summary.status == .inProgress
            || summary.status == .pending
            || summary.status == .waiting
            || summary.status == .blocked
        guard !isActiveSummary else { return false }
        if let validatedAt = stepCacheValidatedAtByCascadeId[cascadeId],
           stepCacheSoftTtlSeconds > 0,
           Date().timeIntervalSince(validatedAt) >= stepCacheSoftTtlSeconds {
            return false
        }
        if let marker {
            return marker.updatedAt >= summary.updatedAt && marker.stepCount >= knownCount
        }
        return true
    }

    /// Marks all in-session step caches stale for Stale-While-Revalidate (SWR) without discarding
    /// cached transcripts, so the next entry into any cached conversation paints in 0ms while
    /// silently running a lightweight incremental delta check against the server.
    internal func markAllStepCachesStaleForRevalidation() {
        for cid in syncedStepsMarkerByCascadeId.keys {
            stepCacheValidatedAtByCascadeId[cid] = .distantPast
        }
        for cid in stepsByCascadeId.keys where !(stepsByCascadeId[cid]?.isEmpty ?? true) {
            stepCacheValidatedAtByCascadeId[cid] = .distantPast
        }
    }

    /// Resolves a possibly rotated Cloud Relay instance UUID from cached summaries to the currently
    /// reachable instance UUID in the same Mac host family (matching KMP `AntigravityCoreCoordinator`).
    internal func resolveLiveRelayTargetUuid(
        rawUuid: String?,
        hintHostName: String?
    ) -> String? {
        guard activeHost.channel == .cloudRelay, !availableRelayInstances.isEmpty else {
            return rawUuid
        }
        let trimmedUuid = rawUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedHint = hintHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !trimmedUuid.isEmpty,
           let exact = availableRelayInstances.first(where: { $0.uuid == trimmedUuid }) {
            if exact.status.isReachable { return exact.uuid }
            let exactName = exact.name.trimmingCharacters(in: .whitespacesAndNewlines)
            if !exactName.isEmpty,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable && $0.sameHostFamily(as: exactName)
               }) {
                return rotated.uuid
            }
            if !trimmedHint.isEmpty,
               let rotatedByHint = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable && $0.sameHostFamily(as: trimmedHint)
               }) {
                return rotatedByHint.uuid
            }
            return exact.uuid
        }
        if !trimmedHint.isEmpty,
           let byName = availableRelayInstances.first(where: {
               $0.status.isReachable && ($0.name == trimmedHint || $0.sameHostFamily(as: trimmedHint))
           }) {
            return byName.uuid
        }
        return rawUuid
    }

    /// Synchronizes `GetCascadeTrajectorySteps` (local-default Binary Protobuf + targeted JSON repair + runtime JSON ceiling learning) for `cascadeId`.
    /// Polls adaptively ONLY while an agent turn is actively streaming (`500ms` LAN / `1.0s` Relay; slowed in Low Power Mode).
    /// When the conversation is idle and the push stream is healthy, stops polling completely (0 idle RPCs) and relies
    /// on `JetboxSubscribeToSummaries` to wake step sync on demand.
    public func syncStepsForCascade(
        _ cascadeId: String,
        pollUntilIdle: Bool = true,
        forceRefresh: Bool = false,
        bypassIdleCache: Bool = false,
        cancelInFlight: Bool = true,
        showLatestSyncIndicator: Bool = false
    ) {
        let hasPendingPrioritizedRefresh: Bool = {
            guard !cascadeId.isEmpty, let pendingCid = pendingPrioritizedRefreshCascadeId, !pendingCid.isEmpty else {
                return false
            }
            return pendingCid == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(pendingCid, cascadeId)
        }()
        let forceRefresh = forceRefresh || hasPendingPrioritizedRefresh
        let showLatestSyncIndicator = showLatestSyncIndicator || hasPendingPrioritizedRefresh
        let existingStepsAtEntry = stepsByCascadeId[cascadeId] ?? []
        let isLocallyEmptyOrUnanswered = existingStepsAtEntry.isEmpty
            || CascadeStep.hasUnansweredLatestUserTurn(in: existingStepsAtEntry)
        let knownCountForSync = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })?.stepCount ?? 0
        let existingExtentAtEntry = CascadeStep.coveredStepExtent(in: existingStepsAtEntry)
        let hasMissingPrefixInMemory = !existingStepsAtEntry.isEmpty
            && !CascadeStep.isHydratedTailSlice(in: existingStepsAtEntry)
            && (
                (existingStepsAtEntry.first?.stepIndex ?? 0) > 0
                    || (knownCountForSync > existingExtentAtEntry
                        && existingStepsAtEntry.allSatisfy { $0.type == .userInput })
            )
        if !cascadeId.isEmpty,
           stepPollingTask != nil,
           activeStepSyncCascadeId == cascadeId {
            if !forceRefresh && !bypassIdleCache {
                if (isLocallyEmptyOrUnanswered || hasMissingPrefixInMemory) && !isUnsentLocalNewConversation(cascadeId) {
                    isLoadingSteps = true
                }
                if showLatestSyncIndicator && !isUnsentLocalNewConversation(cascadeId) {
                    isSyncingLatestSteps = true
                }
                if pollUntilIdle {
                    activeStepSyncPollsUntilIdle = true
                }
                return
            }
            if !cancelInFlight && !isSleepingBetweenStepPolls {
                // Never cancel an active foreground step sync (disk cache read, preload coalescing,
                // live RPC fetch, or projection persist) because a push summary arrived mid-flight
                // (e.g. KMP `applyHydratedStepsMetadata` emitting right before returning steps).
                // Record a deferred re-check once the active iteration finishes.
                pendingStreamResyncCascadeId = cascadeId
                if (isLocallyEmptyOrUnanswered || hasMissingPrefixInMemory) && !isUnsentLocalNewConversation(cascadeId) {
                    isLoadingSteps = true
                }
                if showLatestSyncIndicator && !isUnsentLocalNewConversation(cascadeId) {
                    isSyncingLatestSteps = true
                }
                if pollUntilIdle {
                    activeStepSyncPollsUntilIdle = true
                }
                return
            }
        }

        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        inFlightStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        stepSyncGeneration &+= 1
        let generation = stepSyncGeneration
        guard !isNetworkingSuspended else {
            isLoadingSteps = false
            if !showLatestSyncIndicator {
                isSyncingLatestSteps = false
            }
            return
        }
        guard (hasPairedBackend || isLiveBackendConnected), !cascadeId.isEmpty else {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            return
        }

        let keepApprovalFailure = (stepLoadErrorText?.hasPrefix("Approval failed:") == true)
            && (stepsByCascadeId[cascadeId]?.contains(where: \.isWaitingForUser) == true)
        if let failed = lastFailedSendByCascadeId[cascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        } else if !keepApprovalFailure {
            stepLoadErrorText = nil
        }

        // Local optimistic IDs (`cas-<8hex>` / `cascade-new-*`) have not been materialized on the server
        // via `StartCascade` yet. Still load any disk-persisted steps (e.g. failed or queued offline messages)
        // so returning to the chat never renders a blank screen.
        if (cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId))
            || cascadeId.hasPrefix("cascade-new-") {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                let storeRef = projectionStore
                Task { [weak self] in
                    let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                    guard !cached.isEmpty, let self else { return }
                    if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                        self.stepsByCascadeId[cascadeId] = cached
                        self.harvestEmbedResources(from: cached)
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: cached, persist: false)
                    }
                }
            }
            return
        }

        let initialSummary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let initialSummaryIsCloud = resolveEffectiveCloudRuntime(for: cascadeId, summary: initialSummary)
        let withinInitialOptimisticSend = (optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
        let isBrandNewEmptySession = isUnsentLocalNewConversation(cascadeId)
        let summaryHostOnline = isSummaryHostOnline(initialSummary)
        let isKnownOfflineLocal = hasPairedBackend
            && !summaryHostOnline
            && !initialSummaryIsCloud
        let isKnownOfflineCloud = hasPairedBackend
            && !summaryHostOnline
            && initialSummaryIsCloud
        let isKnownOfflineTarget = isKnownOfflineLocal || isKnownOfflineCloud
        let isConfirmedOfflinePeerHost = isKnownOfflineLocal && isLiveBackendConnected
        let isActivelyConnectingNow = !isConfirmedOfflinePeerHost
            && !isLiveBackendConnected
            && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
        let isConfirmedOfflineLocal = isKnownOfflineLocal && !isActivelyConnectingNow
        // Before the initial handshake finishes (`rpcClient == nil && !isLiveBackendConnected`),
        // `kmpEngine` may already be instantiated while its internal `activeClient()` is still `null`.
        // Treat pre-handshake cold starts as connecting/cached-only so we never clear `isLoadingSteps`
        // with a fake empty `[]` return before the network connection finishes.
        let canReachCloudViaKmp = kmpEngine != nil
            && activeHost.channel == .cloudRelay
            && initialSummaryIsCloud
            && hasPairedBackend
            && !isActivelyConnectingNow
        let canReachOnlinePeerViaKmp = kmpEngine != nil
            && (kmpEngine?.hasActiveBackendClient == true)
            && activeHost.channel == .cloudRelay
            && !initialSummaryIsCloud
            && summaryHostOnline
            && hasPairedBackend
            && !isActivelyConnectingNow
        let hasReadyRemoteClient = rpcClient != nil
            || (kmpEngine != nil && isLiveBackendConnected)
            || canReachCloudViaKmp
            || canReachOnlinePeerViaKmp
        let storeRef = projectionStore

        if isBrandNewEmptySession {
            isLoadingSteps = false
            isSyncingLatestSteps = false
            if isKnownOfflineTarget || !forceRefresh {
                return
            }
        }

        // Confirmed-offline local Mac (whether all local hosts are offline or a peer Mac is offline),
        // iPhone no-network, or pre-handshake cold start: serve persisted/cached steps immediately
        // without issuing doomed live RPCs that surface HTTP 503 banners over cached transcripts.
        guard isDeviceNetworkReachable, !isConfirmedOfflineLocal, hasReadyRemoteClient else {
            let offlineHostLabel = initialSummary?.originHostName ?? activeHost.hostname
            let shouldNoteUncachedOffline = (!isDeviceNetworkReachable || isKnownOfflineTarget)
                && !isBrandNewEmptySession
                && !isActivelyConnectingNow
            let keepSyncingWhileConnecting = isActivelyConnectingNow
                && showLatestSyncIndicator
                && !isBrandNewEmptySession
                && isDeviceNetworkReachable
                && !isConfirmedOfflineLocal
            if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                isLoadingSteps = isActivelyConnectingNow && !isBrandNewEmptySession
                isSyncingLatestSteps = keepSyncingWhileConnecting
                activeStepSyncCascadeId = cascadeId
                inFlightStepSyncCascadeId = cascadeId
                activeStepSyncPollsUntilIdle = pollUntilIdle
                stepPollingTask = Task { [weak self] in
                    defer {
                        if let self, self.stepSyncGeneration == generation {
                            self.stepPollingTask = nil
                            self.activeStepSyncCascadeId = nil
                            if self.inFlightStepSyncCascadeId == cascadeId {
                                self.inFlightStepSyncCascadeId = nil
                            }
                            self.activeStepSyncPollsUntilIdle = false
                        }
                    }
                    let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                    guard let self, !Task.isCancelled, self.stepSyncGeneration == generation else { return }
                    let matchesActive = self.activeCascadeId == cascadeId
                        || AntigravityCloudDetector.matchesCascadeIdentifier(self.activeCascadeId, cascadeId)
                    if !cached.isEmpty {
                        if self.confirmedServerStepsByCascadeId[cascadeId] == nil {
                            self.confirmedServerStepsByCascadeId[cascadeId] = cached.filter { !$0.isQueuedInOutbox }
                        }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                            self.stepsByCascadeId[cascadeId] = cached
                            self.harvestEmbedResources(from: cached)
                        }
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: cached, persist: false)
                        if matchesActive {
                            let stillConnectingForUnanswered = isActivelyConnectingNow
                                && !isBrandNewEmptySession
                                && CascadeStep.hasUnansweredLatestUserTurn(in: cached)
                            self.isLoadingSteps = stillConnectingForUnanswered
                            let stillConnecting = !self.isLiveBackendConnected
                                && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                            if !stillConnecting {
                                self.isSyncingLatestSteps = false
                            }
                            self.stepLoadErrorText = nil
                        }
                    } else if shouldNoteUncachedOffline && matchesActive {
                        self.isLoadingSteps = false
                        self.isSyncingLatestSteps = false
                        if !self.isDeviceNetworkReachable {
                            self.stepLoadErrorText = "No internet connection and this conversation has not been cached on this device yet."
                        } else if isKnownOfflineCloud {
                            self.stepLoadErrorText = "All paired Antigravity Desktop hosts are currently offline and this conversation has not been cached on this device yet."
                        } else {
                            self.stepLoadErrorText = "\(offlineHostLabel) is currently offline and this conversation has not been cached on this device yet."
                            // When a peer Mac is marked offline behind an online Cloud Relay (or on explicit retry),
                            // run a lightweight `ListInstances` check so a recently woken/reconnected Mac heals automatically.
                            if (isConfirmedOfflinePeerHost || forceRefresh)
                                && self.activeHost.channel == .cloudRelay
                                && !self.isVerificationMode {
                                let probeInterval: TimeInterval = forceRefresh ? 0.0 : 5.0
                                Task { [weak self] in
                                    await self?.refreshAvailableRelayHostsIfStale(
                                        minIntervalSeconds: probeInterval,
                                        verifyEndToEnd: false
                                    )
                                }
                            }
                        }
                    } else {
                        let stillConnecting = !self.isLiveBackendConnected
                            && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                        if !stillConnecting && matchesActive {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                        }
                    }
                }
            } else {
                let existingCached = stepsByCascadeId[cascadeId] ?? []
                isLoadingSteps = isActivelyConnectingNow
                    && !isBrandNewEmptySession
                    && CascadeStep.hasUnansweredLatestUserTurn(in: existingCached)
                isSyncingLatestSteps = keepSyncingWhileConnecting
            }
            return
        }

        if hasPendingPrioritizedRefresh {
            pendingPrioritizedRefreshCascadeId = nil
        }

        let initialInMemorySteps = stepsByCascadeId[cascadeId] ?? []
        let initialKnownCount = initialSummary?.stepCount ?? 0
        let initialInMemoryExtent = CascadeStep.coveredStepExtent(in: initialInMemorySteps)
        let isActiveRunSummary = initialSummary?.status == .inProgress
            || initialSummary?.status == .pending
            || initialSummary?.status == .waiting
            || initialSummary?.status == .blocked
        let hasInitialOptimisticTurn = withinInitialOptimisticSend || hasPendingOptimisticUserTurn(for: cascadeId)
        let hasMissingHistoryPrefix = !initialInMemorySteps.isEmpty
            && !isBrandNewEmptySession
            && !CascadeStep.isHydratedTailSlice(in: initialInMemorySteps)
            && (
                (initialInMemorySteps.first?.stepIndex ?? 0) > 0
                    || (initialKnownCount > initialInMemoryExtent
                        && initialInMemorySteps.allSatisfy { $0.type == .userInput })
            )
        let hasInitialUnansweredUserTurn = CascadeStep.hasUnansweredLatestUserTurn(in: initialInMemorySteps)
        let needsHistoryBackfill = !isBrandNewEmptySession && (
            hasMissingHistoryPrefix
                || (forceRefresh && !showLatestSyncIndicator && (initialInMemorySteps.isEmpty || (!isActiveRunSummary && !hasInitialOptimisticTurn)))
                || (!initialInMemorySteps.isEmpty
                    && (initialKnownCount > initialInMemoryExtent || hasInitialUnansweredUserTurn)
                    && !isActiveRunSummary
                    && !hasInitialOptimisticTurn)
        )
        if (initialInMemorySteps.isEmpty && !isBrandNewEmptySession) || needsHistoryBackfill {
            isLoadingSteps = true
        } else {
            isLoadingSteps = false
        }
        if showLatestSyncIndicator && !isBrandNewEmptySession {
            isSyncingLatestSteps = true
        }

        let clientRef = rpcClient
        let countsAsForeground = pollUntilIdle || activeRoute == .cascadeChat(cascadeId)
        activeStepSyncCascadeId = cascadeId
        inFlightStepSyncCascadeId = cascadeId
        activeStepSyncPollsUntilIdle = pollUntilIdle
        if countsAsForeground {
            activeForegroundStepSyncCount += 1
            let shouldPreemptTargetPreload = initialSummaryIsCloud || initialKnownCount >= 50
            preemptNonTargetPreloads(
                keeping: shouldPreemptTargetPreload ? nil : cascadeId,
                targetCascadeId: cascadeId
            )
        }
        if pollUntilIdle, let engine = kmpEngine, engine.supportsNativeLiveChatStream {
            startKmpLiveChatSubscriptionIfNeeded()
        }
        stepPollingTask = Task { [weak self] in
            defer {
                if let self {
                    if countsAsForeground {
                        self.activeForegroundStepSyncCount = max(0, self.activeForegroundStepSyncCount - 1)
                    }
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        if self.pendingStreamResyncCascadeId == cascadeId {
                            self.pendingStreamResyncCascadeId = nil
                        }
                        if self.activeCascadeId == cascadeId
                            || AntigravityCloudDetector.matchesCascadeIdentifier(self.activeCascadeId, cascadeId) {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                        }
                        self.stepPollingTask = nil
                        self.activeStepSyncCascadeId = nil
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                        self.activeStepSyncPollsUntilIdle = false
                    }
                }
            }
            let currentForDisk = self?.stepsByCascadeId[cascadeId] ?? []
            let needsDiskHydration = currentForDisk.isEmpty
                || ((currentForDisk.first?.stepIndex ?? 0) > 0
                    && !CascadeStep.isHydratedTailSlice(in: currentForDisk)
                    && initialKnownCount > currentForDisk.count)
            if needsDiskHydration {
                let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                if !cached.isEmpty, let self {
                    let latestNow = self.stepsByCascadeId[cascadeId] ?? []
                    let cachedCoversMore = cached.count > latestNow.count
                        || ((cached.first?.stepIndex ?? Int.max) < (latestNow.first?.stepIndex ?? Int.max))
                    if latestNow.isEmpty || cachedCoversMore {
                        if self.confirmedServerStepsByCascadeId[cascadeId] == nil {
                            self.confirmedServerStepsByCascadeId[cascadeId] = cached.filter { !$0.isQueuedInOutbox }
                        }
                        let mergedCached = self.mergeRemoteStepsPreservingOptimisticTurn(
                            cascadeId: cascadeId,
                            remoteSteps: cached
                        )
                        self.stepsByCascadeId[cascadeId] = mergedCached
                        self.harvestEmbedResources(from: mergedCached)
                        self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: mergedCached, persist: false)
                        let mergedCachedExtent = CascadeStep.coveredStepExtent(in: mergedCached)
                        let cachedNeedsMore = (forceRefresh && !showLatestSyncIndicator && !hasInitialOptimisticTurn)
                            || ((initialKnownCount > mergedCachedExtent || CascadeStep.hasUnansweredLatestUserTurn(in: mergedCached))
                                && !isActiveRunSummary
                                && !hasInitialOptimisticTurn)
                        if !cachedNeedsMore && self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                            self.isLoadingSteps = false
                        }
                    }
                }
            }

            // 0-RTT idle cached fast-path: if cached steps already match a settled terminal summary
            // with no active/pending/waiting/queued steps and are within the soft SWR TTL, render
            // immediately with zero network RTTs.
            if let self, !forceRefresh, !bypassIdleCache {
                let cachedNow = self.stepsByCascadeId[cascadeId] ?? []
                let currentSummary = self.summaries.first(where: {
                    $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                })
                let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                if !withinOptimistic,
                   self.isIdleCachedTrajectoryFresh(
                       cascadeId: cascadeId,
                       cachedSteps: cachedNow,
                       summary: currentSummary
                   ) {
                    if let currentSummary {
                        self.syncedStepsMarkerByCascadeId[cascadeId] = (
                            stepCount: max(currentSummary.stepCount, CascadeStep.coveredStepExtent(in: cachedNow)),
                            updatedAt: currentSummary.updatedAt
                        )
                    }
                    if self.stepCacheValidatedAtByCascadeId[cascadeId] == nil {
                        self.stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                    }
                    if self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                        self.isLoadingSteps = false
                        self.isSyncingLatestSteps = false
                        if self.lastFailedSendByCascadeId[cascadeId] == nil {
                            self.stepLoadErrorText = nil
                        }
                    }
                    if self.activeStepSyncPollsUntilIdle,
                       let engine = self.kmpEngine,
                       engine.supportsNativeLiveChatStream {
                        let isCloudChat = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: currentSummary)
                        engine.startLiveChatStream(
                            cascadeId: cascadeId,
                            isCloud: isCloudChat,
                            instanceUuidOverride: currentSummary?.originInstanceUuid
                        )
                    }
                    return
                }
            }

            // Coalesce onto an already in-flight background preload for the same conversation instead of firing a duplicate RPC.
            if let self, (!forceRefresh || !cancelInFlight), let inFlightPreload = self.inFlightPreloadTasksByCascadeId[cascadeId] {
                let rawPreloadedSteps = await inFlightPreload.value
                guard !Task.isCancelled, self.stepSyncGeneration == generation else { return }
                if !rawPreloadedSteps.isEmpty {
                    let hadPendingOptimistic = self.hasPendingOptimisticUserTurn(for: cascadeId)
                    let currentCached = self.stepsByCascadeId[cascadeId] ?? []
                    let confirmedBase = self.confirmedServerSteps(for: cascadeId)
                    let confirmedPreloaded = Self.mergeConfirmedServerPrefix(
                        existingConfirmed: confirmedBase,
                        incoming: rawPreloadedSteps
                    )
                    self.confirmedServerStepsByCascadeId[cascadeId] = confirmedPreloaded
                    let prefixMergedPreload = Self.mergeIncomingStepsPreservingCachedPrefix(
                        existing: confirmedBase,
                        incoming: confirmedPreloaded,
                        preserveUnmatchedRecentSteers: !hadPendingOptimistic,
                        steerSourceSteps: currentCached
                    )
                    let preloadedSteps = self.mergeRemoteStepsPreservingOptimisticTurn(
                        cascadeId: cascadeId,
                        remoteSteps: prefixMergedPreload
                    )
                    let prevCount = self.stepsByCascadeId[cascadeId]?.count ?? 0
                    if (self.stepsByCascadeId[cascadeId] ?? []) != preloadedSteps {
                        self.stepsByCascadeId[cascadeId] = preloadedSteps
                        self.harvestEmbedResources(from: preloadedSteps)
                    }
                    self.applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: preloadedSteps, persist: false)
                    let refreshedSummary = self.summaries.first(where: {
                        $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                    })
                    let withinOptimistic = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                    let preloadIsFreshIdle = !withinOptimistic
                        && self.isIdleCachedTrajectoryFresh(
                            cascadeId: cascadeId,
                            cachedSteps: preloadedSteps,
                            summary: refreshedSummary
                        )
                    if self.activeCascadeId == cascadeId {
                        let preloadStillNeedsReply = !preloadIsFreshIdle
                            && CascadeStep.hasUnansweredLatestUserTurn(in: preloadedSteps)
                            && !withinOptimistic
                            && !self.hasPendingOptimisticUserTurn(for: cascadeId)
                        if !preloadStillNeedsReply {
                            self.isLoadingSteps = false
                        }
                        let advanced = preloadedSteps.count > prevCount
                            || (hadPendingOptimistic && !self.hasPendingOptimisticUserTurn(for: cascadeId))
                        if advanced {
                            self.lastFailedSendByCascadeId.removeValue(forKey: cascadeId)
                            self.stepLoadErrorText = nil
                        } else if self.lastFailedSendByCascadeId[cascadeId] == nil {
                            self.stepLoadErrorText = nil
                        }
                    }
                    if preloadIsFreshIdle {
                        if self.pendingStreamResyncCascadeId == cascadeId {
                            self.pendingStreamResyncCascadeId = nil
                        }
                        if let refreshedSummary {
                            self.syncedStepsMarkerByCascadeId[cascadeId] = (
                                stepCount: max(refreshedSummary.stepCount, CascadeStep.coveredStepExtent(in: preloadedSteps)),
                                updatedAt: refreshedSummary.updatedAt
                            )
                        }
                        if self.activeStepSyncPollsUntilIdle,
                           let engine = self.kmpEngine,
                           engine.supportsNativeLiveChatStream {
                            let isCloudChat = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: refreshedSummary)
                            engine.startLiveChatStream(
                                cascadeId: cascadeId,
                                isCloud: isCloudChat,
                                instanceUuidOverride: refreshedSummary?.originInstanceUuid
                            )
                        }
                        return
                    }
                }
            }

            var attempts = 0
            while !Task.isCancelled && attempts < 10_000 {
                guard let self, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { break }
                attempts += 1
                let summaryMeta = self.summaries.first(where: {
                    $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                })
                let summaryIsCloud = self.resolveEffectiveCloudRuntime(for: cascadeId, summary: summaryMeta)
                if let summaryMeta,
                   !summaryIsCloud,
                   self.hasPairedBackend,
                   !(self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting),
                   !self.isSummaryHostOnline(summaryMeta) {
                    break
                }
                let knownCount = summaryMeta?.stepCount ?? 0
                let originUuid: String? = summaryIsCloud
                    ? summaryMeta?.originInstanceUuid
                    : self.resolveLiveRelayTargetUuid(
                        rawUuid: summaryMeta?.originInstanceUuid,
                        hintHostName: summaryMeta?.originHostName
                    )
                let isEmptyNewSessionNow = self.locallyCreatedEmptyCascadeIds.contains(cascadeId)
                    && !(self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                let existingStepsSnapshot = self.stepsByCascadeId[cascadeId] ?? []
                let confirmedStepsSnapshot = self.confirmedServerSteps(for: cascadeId)
                let useForceOnThisAttempt = forceRefresh && attempts == 1
                var stillActive = false
                var didFailFetch = false
                do {
                    let remoteSteps: [CascadeStep]
                    let allowIncrementalDelta = !useForceOnThisAttempt || showLatestSyncIndicator || bypassIdleCache
                    if let engine = self.kmpEngine {
                        if allowIncrementalDelta,
                           !summaryIsCloud,
                           let deltaMerged = try await self.tryFetchKmpIncrementalBinaryDelta(
                               engine: engine,
                               cascadeId: cascadeId,
                               existingSteps: confirmedStepsSnapshot,
                               knownStepCount: knownCount,
                               instanceUuidOverride: originUuid
                           ) {
                            remoteSteps = deltaMerged
                        } else if useForceOnThisAttempt || (bypassIdleCache && attempts == 1) {
                            remoteSteps = try await engine.forceSyncSteps(
                                cascadeId: cascadeId,
                                knownStepCount: knownCount,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: originUuid
                            )
                        } else {
                            remoteSteps = try await engine.syncSteps(
                                cascadeId: cascadeId,
                                knownStepCount: knownCount,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: originUuid
                            )
                        }
                    } else if let clientRef {
                        remoteSteps = try await clientRef.fetchAllTrajectorySteps(
                            cascadeId: cascadeId,
                            knownStepCount: knownCount,
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: originUuid,
                            existingSteps: (useForceOnThisAttempt && !showLatestSyncIndicator) ? [] : confirmedStepsSnapshot,
                            preferTailOnly: !useForceOnThisAttempt || showLatestSyncIndicator,
                            onPartialSteps: { [weak self] partial in
                                await MainActor.run {
                                    guard let self, self.stepSyncGeneration == generation else { return }
                                    self.applyKmpLiveChatUpdate(
                                        KmpLiveChatUpdate(
                                            cascadeId: cascadeId,
                                            steps: partial,
                                            totalLength: max(knownCount, partial.count),
                                            isSnapshotComplete: false
                                        )
                                    )
                                }
                            },
                            onPartialStatus: { [weak self] runStatus, totalLength in
                                await MainActor.run {
                                    guard let self, self.stepSyncGeneration == generation else { return }
                                    self.applyKmpLiveChatUpdate(
                                        KmpLiveChatUpdate(
                                            cascadeId: cascadeId,
                                            steps: [],
                                            totalLength: totalLength ?? max(knownCount, (self.stepsByCascadeId[cascadeId] ?? []).count),
                                            runStatus: runStatus?.jsonName,
                                            isSnapshotComplete: false
                                        )
                                    )
                                }
                            }
                        )
                    } else {
                        break
                    }
                    let liveRelaySnapshot: (instances: [RelayInstanceInfo], active: RelayInstanceInfo?)? =
                        (self.kmpEngine == nil && self.activeHost.channel == .cloudRelay && clientRef != nil)
                            ? await clientRef?.currentRelayInstancesSnapshot()
                            : nil
                    guard !Task.isCancelled, !self.isNetworkingSuspended else { return }

                    self.lastBackendActivityAt = Date()

                    if let liveRelaySnapshot, !liveRelaySnapshot.instances.isEmpty {
                        if liveRelaySnapshot.instances != self.availableRelayInstances {
                            self.syncRelayInstancesToHosts(liveRelaySnapshot.instances)
                        }
                        if !summaryIsCloud,
                           let sumIdx = self.summaries.firstIndex(where: {
                               $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                           }),
                           let existingUuid = self.summaries[sumIdx].originInstanceUuid,
                           let matchedPeer = liveRelaySnapshot.instances.first(where: { $0.uuid == existingUuid }) {
                            self.summaries[sumIdx].originHostName = matchedPeer.name
                        }
                    }

                    let belongsToActiveHost = !summaryIsCloud && (
                        originUuid == nil
                            || originUuid?.isEmpty == true
                            || originUuid == self.activeHost.instanceId
                    )
                    if belongsToActiveHost
                        && self.hasPairedBackend
                        && (!remoteSteps.isEmpty || self.rpcClient != nil)
                        && (!self.isLiveBackendConnected || !self.activeHost.isOnline) {
                        self.markBackendReconnected()
                    }
                    let hadPendingOptimistic = self.hasPendingOptimisticUserTurn(for: cascadeId)
                    let currentCached = self.stepsByCascadeId[cascadeId] ?? []
                    let effectiveRemoteSteps: [CascadeStep]
                    let stepsChanged: Bool
                    if remoteSteps.isEmpty {
                        effectiveRemoteSteps = []
                        stepsChanged = false
                    } else {
                        let confirmedBase = self.confirmedServerSteps(for: cascadeId)
                        let shouldOffloadMerge = !self.isVerificationMode && (remoteSteps.count > 40 || confirmedBase.count > 40 || currentCached.count > 40)
                        let confirmedMerged: [CascadeStep]
                        let prefixMerged: [CascadeStep]
                        if shouldOffloadMerge {
                            let preserveSteers = !hadPendingOptimistic
                            let mergeResult = await Task.detached(priority: .userInitiated) {
                                let mergedConfirmed = AntigravitySessionStore.mergeConfirmedServerPrefix(
                                    existingConfirmed: confirmedBase,
                                    incoming: remoteSteps
                                )
                                let mergedPrefix = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
                                    existing: confirmedBase,
                                    incoming: mergedConfirmed,
                                    preserveUnmatchedRecentSteers: preserveSteers,
                                    steerSourceSteps: currentCached
                                )
                                return (mergedConfirmed, mergedPrefix)
                            }.value
                            guard !Task.isCancelled, !self.isNetworkingSuspended, self.stepSyncGeneration == generation else { return }
                            confirmedMerged = mergeResult.0
                            prefixMerged = mergeResult.1
                        } else {
                            confirmedMerged = Self.mergeConfirmedServerPrefix(
                                existingConfirmed: confirmedBase,
                                incoming: remoteSteps
                            )
                            prefixMerged = Self.mergeIncomingStepsPreservingCachedPrefix(
                                existing: confirmedBase,
                                incoming: confirmedMerged,
                                preserveUnmatchedRecentSteers: !hadPendingOptimistic,
                                steerSourceSteps: currentCached
                            )
                        }
                        self.confirmedServerStepsByCascadeId[cascadeId] = confirmedMerged
                        effectiveRemoteSteps = self.mergeRemoteStepsPreservingOptimisticTurn(
                            cascadeId: cascadeId,
                            remoteSteps: prefixMerged
                        )
                        if shouldOffloadMerge {
                            stepsChanged = await Task.detached(priority: .userInitiated) {
                                currentCached != effectiveRemoteSteps
                            }.value
                            guard !Task.isCancelled, !self.isNetworkingSuspended, self.stepSyncGeneration == generation else { return }
                        } else {
                            stepsChanged = currentCached != effectiveRemoteSteps
                        }
                    }
                    let remoteAdvanced = effectiveRemoteSteps.count > existingStepsSnapshot.count
                        || (hadPendingOptimistic && !self.hasPendingOptimisticUserTurn(for: cascadeId))
                    if remoteAdvanced {
                        self.lastFailedSendByCascadeId.removeValue(forKey: cascadeId)
                        self.stepLoadErrorText = nil
                    } else if self.lastFailedSendByCascadeId[cascadeId] == nil {
                        self.stepLoadErrorText = nil
                    }
                    let withinOptimisticWindow = (self.optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false)
                    var stepsToPersist: [CascadeStep]? = nil
                    if !effectiveRemoteSteps.isEmpty {
                        self.locallyCreatedEmptyCascadeIds.remove(cascadeId)
                        if stepsChanged {
                            if !self.isVerificationMode && effectiveRemoteSteps.count > 40 {
                                // Offload canonicalize + `buildDisplayItems` + embed harvest to `SessionProjectionEngine`
                                // so receiving a 2000+ step history never stalls `@MainActor` during scrolling/typing.
                                self.scheduleOffMainChatProjection(
                                    cascadeId: cascadeId,
                                    steps: effectiveRemoteSteps,
                                    includeEmbedHarvest: true,
                                    applyStepsToStore: true
                                )
                            } else {
                                self.stepsByCascadeId[cascadeId] = effectiveRemoteSteps
                                self.harvestEmbedResources(from: effectiveRemoteSteps)
                            }
                            if (effectiveRemoteSteps.first?.stepIndex ?? 0) == 0 {
                                stepsToPersist = effectiveRemoteSteps
                            }
                        }
                        if !self.syncedConfigCascadeIds.contains(cascadeId),
                           let latestCfgStep = effectiveRemoteSteps.last(where: {
                               $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
                           }) {
                            self.syncedConfigCascadeIds.insert(cascadeId)
                            if self.activeCascadeId == cascadeId {
                                self.applyRecordedConversationConfig(from: latestCfgStep)
                            }
                        }
                        if let sumIdx = self.summaries.firstIndex(where: {
                            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
                        }) {
                            var summaryDidMutate = false
                            let prevStepCount = self.summaries[sumIdx].stepCount
                            let nextStepCount = max(prevStepCount, effectiveRemoteSteps.count)
                            if nextStepCount != prevStepCount {
                                self.summaries[sumIdx].stepCount = nextStepCount
                                self.summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
                                self.summaries[sumIdx].totalSteps = max(self.summaries[sumIdx].totalSteps, nextStepCount)
                                summaryDidMutate = true
                            }
                            let unconfirmedOptimisticIndices = self.unconfirmedOptimisticStepIndices(for: cascadeId)
                            let reconciled = Self.reconcileSummaryStreamingStatus(
                                currentStatus: self.summaries[sumIdx].status,
                                remoteSteps: effectiveRemoteSteps,
                                withinOptimisticSendWindow: withinOptimisticWindow,
                                ignoringOptimisticStepIndices: unconfirmedOptimisticIndices
                            )
                            if self.summaries[sumIdx].needsTitleHydration {
                                if let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: effectiveRemoteSteps) {
                                    self.summaries[sumIdx].title = derivedTitle
                                    self.summaries[sumIdx].hasResolvedTitle = true
                                    self.hydratingCascadeIds.remove(cascadeId)
                                    self.settledEmptyTitleCascadeIds.remove(cascadeId)
                                    summaryDidMutate = true
                                } else if !reconciled.stillActive {
                                    self.hydratingCascadeIds.remove(cascadeId)
                                    self.settledEmptyTitleCascadeIds.insert(cascadeId)
                                }
                            }
                            self.summaries[sumIdx].status = reconciled.status
                            if reconciled.status == .waiting || reconciled.status == .blocked {
                                self.stepConfirmedWaitingCascadeIds.insert(cascadeId)
                                if let waitingStep = Self.latestWaitingStepInLatestTurn(
                                    in: effectiveRemoteSteps,
                                    ignoringOptimisticStepIndices: unconfirmedOptimisticIndices
                                ),
                                   let title = Self.extractPendingInteractionTitle(from: waitingStep) {
                                    self.summaries[sumIdx].pendingInteractionTitle = title
                                }
                            } else {
                                self.stepConfirmedWaitingCascadeIds.remove(cascadeId)
                            }
                            stillActive = reconciled.stillActive
                            if !reconciled.stillActive {
                                self.optimisticActiveUntilByCascadeId.removeValue(forKey: cascadeId)
                            }
                            self.summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                                status: self.summaries[sumIdx].status,
                                stepCount: self.summaries[sumIdx].stepCount,
                                isUnread: self.summaries[sumIdx].isUnread
                            )
                            if !self.hasPendingOptimisticUserTurn(for: cascadeId) {
                                self.syncedStepsMarkerByCascadeId[cascadeId] = (
                                    stepCount: self.summaries[sumIdx].stepCount,
                                    updatedAt: self.summaries[sumIdx].updatedAt
                                )
                                self.stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                            }
                            if summaryDidMutate {
                                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                            }
                        } else {
                            let reconciled = Self.reconcileSummaryStreamingStatus(
                                currentStatus: .done,
                                remoteSteps: effectiveRemoteSteps,
                                withinOptimisticSendWindow: withinOptimisticWindow,
                                ignoringOptimisticStepIndices: self.unconfirmedOptimisticStepIndices(for: cascadeId)
                            )
                            stillActive = reconciled.stillActive
                            let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: effectiveRemoteSteps)
                            let fallbackProj = self.selectedProject
                            let synth = CascadeSummary(
                                cascadeId: cascadeId,
                                title: derivedTitle ?? CascadeSummaryTitleResolver.placeholderTitle,
                                projectSlug: fallbackProj?.id ?? AntigravityCloudDetector.noProjectDisplayName,
                                workspaceUri: fallbackProj?.workspaceUri ?? self.selectedWorkspaceUri,
                                branchName: fallbackProj?.activeBranch ?? "main",
                                status: reconciled.status,
                                stepCount: effectiveRemoteSteps.count,
                                currentStepIndex: max(1, effectiveRemoteSteps.count),
                                totalSteps: max(1, effectiveRemoteSteps.count),
                                updatedAt: effectiveRemoteSteps.last(where: { $0.createdAt.timeIntervalSince1970 > 1.0 })?.createdAt ?? Date(),
                                relativeTimeLabel: "now",
                                statusSubtitle: AntigravityRPCClient.buildLiveStatusSubtitle(
                                    status: reconciled.status,
                                    stepCount: effectiveRemoteSteps.count,
                                    isUnread: false
                                ),
                                isCloud: summaryIsCloud,
                                cloudProjectId: summaryIsCloud ? fallbackProj?.cloudProjectId : nil,
                                originInstanceUuid: summaryIsCloud ? nil : self.activeHost.instanceId,
                                originHostName: summaryIsCloud ? "Antigravity" : self.activeHost.hostname,
                                hasResolvedTitle: derivedTitle != nil
                            )
                            self.summaries.insert(synth, at: 0)
                            self.scheduleDebouncedHostProjectionPersist(for: synth)
                        }
                    } else {
                        stillActive = withinOptimisticWindow
                            || summaryMeta?.status == .inProgress
                            || summaryMeta?.status == .pending
                        if !stillActive && !isEmptyNewSessionNow && summaryMeta?.needsTitleHydration == true {
                            self.hydratingCascadeIds.remove(cascadeId)
                            self.settledEmptyTitleCascadeIds.insert(cascadeId)
                        }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty
                            && knownCount > 0
                            && !isEmptyNewSessionNow
                            && !stillActive {
                            self.stepLoadErrorText = "Could not load trajectory steps. Tap Retry to reload."
                        }
                    }
                    let stillConnectingToBackend = !self.isLiveBackendConnected
                        && (self.isConnectingToBackend || self.connectionLifecyclePhase == .connecting)
                    if self.stepSyncGeneration == generation
                        && self.activeCascadeId == cascadeId
                        && (!effectiveRemoteSteps.isEmpty || !stillConnectingToBackend) {
                        let storedNow = self.stepsByCascadeId[cascadeId] ?? []
                        let hasRenderableNow = storedNow.contains(where: \.hasRenderableChatContent)
                        let waitingForFirstVisibleStep = !hasRenderableNow && stillActive
                        self.isLoadingSteps = waitingForFirstVisibleStep
                        self.isSyncingLatestSteps = false
                    }
                    if belongsToActiveHost {
                        self.connectionLifecyclePhase = stillActive ? .onlineStreaming : .onlineIdle
                    }
                    if !stillActive && cascadeId == self.activeCascadeId {
                        self.flushNextQueuedMessageIfIdle()
                    }
                    if let stepsToPersist {
                        self.markStepsPersistedToDisk(stepsToPersist, for: cascadeId)
                        await storeRef.saveProjectedSteps(stepsToPersist, for: cascadeId)
                    }
                } catch {
                    didFailFetch = true
                    if !Task.isCancelled {
                        if case let AntigravityRPCError.unauthorized(reason) = error,
                           self.activeHost.channel == .cloudRelay {
                            self.isCloudReauthRequired = true
                            self.shouldClearCookiesOnNextCloudReauth = false
                            self.markBackendOffline(error: error)
                            self.connectionStatusText = "Google Sign-In Expired"
                            self.connectionErrorText = "Google session unauthorized: please sign in again. (\(reason))"
                            if !self.isVerificationMode && self.hasPairedBackend {
                                self.isPresentingCloudReauthSheet = true
                            }
                        } else if !summaryIsCloud && Self.isLocalHostOfflineSyncError(error) {
                            self.markLocalHostOffline(
                                instanceUuid: originUuid ?? self.activeHost.instanceId,
                                hostname: summaryMeta?.originHostName,
                                error: error
                            )
                        } else if Self.isBackendOfflineError(error) && self.activeHost.channel != .cloudRelay {
                            self.markBackendOffline(error: error)
                        }
                        if self.stepSyncGeneration == generation && self.activeCascadeId == cascadeId {
                            self.isLoadingSteps = false
                            self.isSyncingLatestSteps = false
                            let currentSteps = self.stepsByCascadeId[cascadeId] ?? []
                            let hasServerSteps = currentSteps.contains(where: { $0.type != .userInput })
                            let isLocalHostOfflineError = !summaryIsCloud && Self.isLocalHostOfflineSyncError(error)
                            let summaryExpectsUpdates = summaryMeta?.status == .inProgress
                                || summaryMeta?.status == .pending
                                || summaryMeta?.status == .waiting
                                || summaryMeta?.status == .blocked
                                || knownCount > CascadeStep.coveredStepExtent(in: currentSteps)
                            let stepsExpectUpdates = CascadeStep.hasUnansweredLatestUserTurn(in: currentSteps)
                                || CascadeStep.hasActiveTrailingStep(in: currentSteps)
                                || !CascadeStep.activeMainWaitingSteps(
                                    in: currentSteps,
                                    ignoringStepIndices: self.unconfirmedOptimisticStepIndices(for: cascadeId)
                                ).isEmpty
                            let shouldSurfaceLoadError = forceRefresh
                                || showLatestSyncIndicator
                                || !hasServerSteps
                                || summaryExpectsUpdates
                                || stepsExpectUpdates
                            if self.lastFailedSendByCascadeId[cascadeId] == nil
                                && shouldSurfaceLoadError
                                && !(hasServerSteps && isLocalHostOfflineError)
                                && !isEmptyNewSessionNow {
                                self.stepLoadErrorText = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                            }
                        }
                    }
                    if didFailFetch && summaryIsCloud && self.activeHost.channel == .cloudRelay {
                        break
                    }
                    if !self.activeStepSyncPollsUntilIdle { break }
                }

                guard !Task.isCancelled, !self.isNetworkingSuspended, self.isDeviceNetworkReachable else { break }
                if self.pendingStreamResyncCascadeId == cascadeId {
                    self.pendingStreamResyncCascadeId = nil
                    let latestSummary = self.summaries.first(where: { $0.cascadeId == cascadeId })
                    let loadedCount = self.stepsByCascadeId[cascadeId]?.count ?? 0
                    let summaryNeedsFollowUp = (latestSummary?.stepCount ?? 0) > loadedCount
                        || latestSummary?.status == .inProgress
                        || latestSummary?.status == .pending
                        || latestSummary?.status == .waiting
                        || latestSummary?.status == .blocked
                    if summaryNeedsFollowUp {
                        continue
                    }
                }
                if !self.activeStepSyncPollsUntilIdle {
                    break
                }
                let isViewingThisChat = (self.activeRoute == .cascadeChat(cascadeId) && self.activeCascadeId == cascadeId)
                let isTargetHostOffline: Bool = {
                    if summaryIsCloud {
                        if self.activeHost.channel == .cloudRelay {
                            return !self.isDeviceNetworkReachable
                        }
                        return !self.isLiveBackendConnected || !self.activeHost.isOnline
                    }
                    if let originUuid, !originUuid.isEmpty {
                        return !self.isLocalHostOnline(instanceId: originUuid, hostname: summaryMeta?.originHostName)
                    }
                    return !self.isLiveBackendConnected || !self.activeHost.isOnline
                }()

                if isTargetHostOffline {
                    // Central exponential-backoff reconnect scheduler owns host recovery; do not spin here
                    break
                }

                // When running on the real KMP engine, hand off continuous real-time updates to
                // `StreamAgentStateUpdates` (with built-in legacy delta fallback) instead of running a duplicate Swift polling loop.
                if let engine = self.kmpEngine, engine.supportsNativeLiveChatStream {
                    if isViewingThisChat || stillActive {
                        engine.startLiveChatStream(
                            cascadeId: cascadeId,
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: originUuid
                        )
                    }
                    break
                }

                // `Swift-URLSession` parity (local Xcode builds without prebuilt XCFramework):
                // stream active Cloud turns directly over 1-hop `JetskiRemoteAgentProxyService/StreamAgentStateUpdates`
                // before falling back to lightweight Tail-First `GetConversation` polling.
                if summaryIsCloud,
                   stillActive,
                   isViewingThisChat,
                   self.activeHost.channel == .cloudRelay,
                   let clientRef = self.rpcClient {
                    let seedSteps = self.confirmedServerSteps(for: cascadeId)
                    let streamedDirect: Bool
                    do {
                        streamedDirect = try await clientRef.subscribeAgentStateStreamDirectCloud(
                            cascadeId: cascadeId,
                            initialSteps: seedSteps
                        ) { [weak self] update in
                            await MainActor.run {
                                self?.applyKmpLiveChatUpdate(update)
                            }
                        }
                    } catch {
                        if Task.isCancelled { break }
                        streamedDirect = false
                    }
                    if streamedDirect {
                        try? await Task.sleep(nanoseconds: 350_000_000)
                        continue
                    }
                }

                if stillActive {
                    let interval = ConnectionPowerPolicy.activeStreamingStepPollInterval(
                        channel: self.activeHost.channel,
                        isLowPowerMode: self.isLowPowerModeEnabled
                    )
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = true
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                    }
                    try? await Task.sleep(nanoseconds: UInt64(interval * 1_000_000_000))
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        self.inFlightStepSyncCascadeId = cascadeId
                    }
                } else {
                    let streamCoversTarget: Bool = {
                        if summaryIsCloud {
                            return self.cloudSummaryStreamTask != nil && self.hasReceivedCloudStreamEvent
                        }
                        if self.activeHost.channel == .cloudRelay, let originUuid, !originUuid.isEmpty {
                            return self.localSummaryStreamTasks[originUuid] != nil && self.hasReceivedLocalStreamEvent
                        }
                        return self.isSummaryStreamHealthy
                    }()
                    guard isViewingThisChat,
                          let fallbackInterval = ConnectionPowerPolicy.idleChatFallbackStepPollInterval(
                              isStreamHealthy: streamCoversTarget,
                              isLowPowerMode: self.isLowPowerModeEnabled
                          ) else {
                        // Idle chat with healthy push stream -> stop polling completely (0 idle RPCs)
                        break
                    }
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = true
                        if self.inFlightStepSyncCascadeId == cascadeId {
                            self.inFlightStepSyncCascadeId = nil
                        }
                    }
                    try? await Task.sleep(nanoseconds: UInt64(fallbackInterval * 1_000_000_000))
                    if self.stepSyncGeneration == generation {
                        self.isSleepingBetweenStepPolls = false
                        self.inFlightStepSyncCascadeId = cascadeId
                    }
                }
            }
        }
    }

    /// Identifies RPC errors indicating the target local Desktop host is offline or unregistered
    /// (e.g. Cloud Relay HTTP 503 `Selected Antigravity Desktop host is offline` or `INSTANCE_NOT_REGISTERED`).
    internal static func isLocalHostOfflineSyncError(_ error: Error) -> Bool {
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
            return true
        }
        if case let AntigravityRPCError.httpError(code, body) = error, code == 503 {
            let lower = body.lowercased()
            return lower.contains("desktop host is offline")
                || lower.contains("host is offline")
                || lower.contains("no reachable")
                || lower.contains("is currently offline")
                || lower.contains("no active backend")
        }
        return false
    }

    /// Cancels in-flight background preload tasks for other conversations so foreground chat opens
    /// immediately get full Relay/LAN bandwidth and Desktop server capacity.
    internal func preemptNonTargetPreloads(
        keeping cascadeId: String?,
        targetCascadeId: String? = nil
    ) {
        let keysToCancel = inFlightPreloadTasksByCascadeId.keys.filter { $0 != cascadeId }
        for cid in keysToCancel {
            inFlightPreloadTasksByCascadeId.removeValue(forKey: cid)?.cancel()
            preloadAttemptedAtByCascadeId.removeValue(forKey: cid)
            if cid != targetCascadeId {
                conversationPreloadQueue.removeAll { $0 == cid }
                conversationPreloadQueue.insert(cid, at: 0)
            }
        }
    }

    /// Explicitly loads full conversation history (`stepOffset = 0`) for a tail-hydrated
    /// conversation when the user taps "Load earlier messages".
    public func loadFullHistoryForCascade(_ cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        syncStepsForCascade(
            cascadeId,
            pollUntilIdle: true,
            forceRefresh: true,
            cancelInFlight: true,
            showLatestSyncIndicator: false
        )
    }

    /// Fetches only newly added tail steps via KMP `fetchBinaryStepDelta` when Swift already has
    /// contiguous disk/memory-cached steps (full `0..N` or hydrated tail slice `base..N`),
    /// eliminating cold-start and notification-tap full-history re-downloads.
    internal func tryFetchKmpIncrementalBinaryDelta(
        engine: any AntigravityKmpEnginePort,
        cascadeId: String,
        existingSteps: [CascadeStep],
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep]? {
        guard CascadeStep.hasContiguousStepRange(in: existingSteps),
              let baseIndex = existingSteps.first?.stepIndex,
              let lastIndex = existingSteps.last?.stepIndex else {
            return nil
        }
        if knownStepCount > 0 && knownStepCount < lastIndex + 1 { return nil }
        let hostKey = instanceUuidOverride?.isEmpty == false ? instanceUuidOverride! : activeHost.instanceId
        guard !kmpDeltaOffsetIgnoredHosts.contains(hostKey) else { return nil }

        let earliestNonTerminalPos = CascadeStep.earliestNonTerminalStepIndex(in: existingSteps)
        let anchorPos = min(existingSteps.count - 1, earliestNonTerminalPos ?? (existingSteps.count - 1))
        let deltaOffset = baseIndex + anchorPos
        let deltaSteps: [CascadeStep]
        do {
            deltaSteps = try await engine.fetchBinaryStepDelta(
                cascadeId: cascadeId,
                startIndex: deltaOffset,
                knownStepCount: knownStepCount,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            return nil
        }
        guard let firstDelta = deltaSteps.first else { return nil }

        let anchorStep = existingSteps[anchorPos]
        let matchesAnchor = Self.isStepAnchorMatch(cached: anchorStep, remote: firstDelta)
        let looksLikeFullUnfiltered = deltaOffset > 0 && (
            (baseIndex == 0
                && deltaSteps.count >= existingSteps.count
                && Self.isStepAnchorMatch(cached: existingSteps[0], remote: firstDelta)
                && (!matchesAnchor || (knownStepCount > 0 && deltaOffset + deltaSteps.count > knownStepCount + 1)))
            || (baseIndex > 0
                && deltaSteps.count >= lastIndex + 1
                && !matchesAnchor)
        )

        if looksLikeFullUnfiltered {
            kmpDeltaOffsetIgnoredHosts.insert(hostKey)
            return deltaSteps.enumerated().map { idx, step in
                if step.stepIndex == idx { return step }
                var copy = step
                copy.stepIndex = idx
                return copy
            }
        }
        guard matchesAnchor else { return nil }
        if deltaSteps.count >= 2,
           anchorPos > 0,
           existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 + 60.0 < existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 {
            return nil
        }

        var merged = Array(existingSteps[0..<anchorPos])
        merged.reserveCapacity(anchorPos + deltaSteps.count)
        merged.append(contentsOf: deltaSteps)
        return CascadeStep.canonicalizeSteps(merged)
    }

    internal static func isStepAnchorMatch(cached: CascadeStep, remote: CascadeStep) -> Bool {
        let typeMatches = cached.type == remote.type
            || (cached.isGenericToolStep && remote.isGenericToolStep)
            || (cached.type == .unspecified && cached.rawTypeName != nil && cached.rawTypeName == remote.rawTypeName)
        guard typeMatches else { return false }
        if cached.createdAt.timeIntervalSince1970 > 1.0 && remote.createdAt.timeIntervalSince1970 > 1.0 {
            return abs(cached.createdAt.timeIntervalSince(remote.createdAt)) <= 2.0
        }
        switch cached.type {
        case .userInput:
            return !(cached.userInput?.isEmpty ?? true) && cached.userInput == remote.userInput
        case .viewFile, .listDirectory, .viewContentChunk:
            return !(cached.viewFile?.fileUri.isEmpty ?? true) && cached.viewFile?.fileUri == remote.viewFile?.fileUri
        case .codeAction:
            return !(cached.codeAction?.targetFileUri.isEmpty ?? true) && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
        case .runCommand:
            return !(cached.runCommand?.commandLine.isEmpty ?? true) && cached.runCommand?.commandLine == remote.runCommand?.commandLine
        case .search:
            return !(cached.search?.query.isEmpty ?? true) && cached.search?.query == remote.search?.query
        case .taskBoundary:
            return !(cached.taskBoundary?.taskName.isEmpty ?? true) && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
        case .plannerResponse, .notifyUser:
            let cachedResp = cached.plannerResponse?.response ?? ""
            let remoteResp = remote.plannerResponse?.response ?? ""
            if !cachedResp.isEmpty {
                return remoteResp.hasPrefix(String(cachedResp.prefix(24)))
            }
            let cachedThinking = cached.plannerResponse?.thinking ?? ""
            let remoteThinking = remote.plannerResponse?.thinking ?? ""
            return !cachedThinking.isEmpty && remoteThinking.hasPrefix(String(cachedThinking.prefix(24)))
        default:
            let cachedSummary = (cached.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteSummary = (remote.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !cachedSummary.isEmpty && cachedSummary == remoteSummary
        }
    }

    // MARK: - Conversation Title Loading State & Smart Background Preloader

    internal static let maxCloudRelayPreloadStepCount: Int = 120

    /// Aligned 1:1 with Antigravity Web Remote Control: sidebar, search, and chat header titles
    /// never render a per-row `"Loading..."` spinner when a summary lacks a server title.
    /// Untitled server conversations immediately display `"Untitled conversation"` and upgrade
    /// silently whenever a summary push, foreground open, or background preload resolves a title.
    public func isSummaryTitleLoading(_ summary: CascadeSummary) -> Bool {
        false
    }

    /// Returns the user-facing display title for `summary`, replacing placeholder `"New Conversation"`
    /// on unloaded server conversations immediately with `"Untitled conversation"` (matching
    /// Antigravity Web) while preserving `"New Conversation"` for unsent local drafts.
    public func displayTitle(for summary: CascadeSummary) -> String {
        if locallyCreatedEmptyCascadeIds.contains(summary.cascadeId)
            || (summary.cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(summary.cascadeId)) {
            return summary.title.isEmpty ? CascadeSummaryTitleResolver.placeholderTitle : summary.title
        }
        if summary.needsTitleHydration {
            return CascadeSummaryTitleResolver.untitledFallback
        }
        return summary.title
    }

    internal static func latestWaitingStepInLatestTurn(
        in steps: [CascadeStep],
        ignoringOptimisticStepIndices: Set<Int> = []
    ) -> CascadeStep? {
        let terminal = CascadeStep.latestTurnTerminalStatus(in: steps)
        guard terminal != .error && terminal != .cancelled else { return nil }
        return CascadeStep.activeMainWaitingSteps(
            in: steps,
            ignoringStepIndices: ignoringOptimisticStepIndices
        ).last
    }

    internal static func extractPendingInteractionTitle(from step: CascadeStep) -> String? {
        let req = step.effectiveRequestedInteraction
        if let cmd = req?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines), !cmd.isEmpty {
            return cmd
        }
        if let q = req?.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !q.isEmpty {
            return q
        }
        if let perm = req?.permission {
            if let desc = perm.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines), !desc.isEmpty {
                return desc
            }
            return "\(perm.action)(\(perm.target))"
        }
        if let uri = req?.filePermission?.absolutePathUri.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty {
            return uri
        }
        if let mcp = req?.mcpToolName?.trimmingCharacters(in: .whitespacesAndNewlines), !mcp.isEmpty {
            return mcp
        }
        if let raw = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty {
            return raw
        }
        if let cmd = step.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines), !cmd.isEmpty {
            return cmd
        }
        return nil
    }

    /// Applies hydrated title/stepCount/waiting-approval metadata from locally cached or remotely fetched steps.
    internal func applyHydratedMetadataIfNeeded(
        cascadeId: String,
        steps: [CascadeStep],
        persist: Bool
    ) {
        guard let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        var changed = false
        let nextStepCount = max(summaries[sumIdx].stepCount, CascadeStep.coveredStepExtent(in: steps))
        if nextStepCount != summaries[sumIdx].stepCount {
            summaries[sumIdx].stepCount = nextStepCount
            summaries[sumIdx].currentStepIndex = max(1, nextStepCount)
            summaries[sumIdx].totalSteps = max(summaries[sumIdx].totalSteps, nextStepCount)
            changed = true
        }
        if summaries[sumIdx].needsTitleHydration,
           (steps.first?.stepIndex ?? 0) == 0,
           let derivedTitle = CascadeSummaryTitleResolver.deriveTitle(from: steps) {
            summaries[sumIdx].title = derivedTitle
            summaries[sumIdx].hasResolvedTitle = true
            hydratingCascadeIds.remove(cascadeId)
            settledEmptyTitleCascadeIds.remove(cascadeId)
            changed = true
        }
        if let waitingStep = Self.latestWaitingStepInLatestTurn(
            in: steps,
            ignoringOptimisticStepIndices: unconfirmedOptimisticStepIndices(for: cascadeId)
        ) {
            stepConfirmedWaitingCascadeIds.insert(cascadeId)
            if summaries[sumIdx].status != .waiting && summaries[sumIdx].status != .blocked {
                summaries[sumIdx].status = .waiting
                changed = true
            }
            if activeRoute != .cascadeChat(cascadeId) && !summaries[sumIdx].isUnread {
                summaries[sumIdx].isUnread = true
                changed = true
            }
            if let pendingTitle = Self.extractPendingInteractionTitle(from: waitingStep),
               summaries[sumIdx].pendingInteractionTitle != pendingTitle {
                summaries[sumIdx].pendingInteractionTitle = pendingTitle
                changed = true
            }
        } else if !steps.isEmpty {
            stepConfirmedWaitingCascadeIds.remove(cascadeId)
            let terminal = CascadeStep.latestTurnTerminalStatus(in: steps)
            if (summaries[sumIdx].status == .waiting || summaries[sumIdx].status == .blocked),
               (terminal == .done || terminal == .error || terminal == .cancelled),
               let settled = terminal {
                summaries[sumIdx].status = settled
                summaries[sumIdx].pendingInteractionTitle = nil
                changed = true
            }
        }
        if changed {
            summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: summaries[sumIdx].status,
                stepCount: summaries[sumIdx].stepCount,
                isUnread: summaries[sumIdx].isUnread
            )
            if persist && !isVerificationMode {
                scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
            }
        }
    }

    internal func scheduleDebouncedHostProjectionPersist(for summary: CascadeSummary) {
        guard !isVerificationMode else { return }
        let key = Self.projectionHostKey(
            isCloud: summary.isCloud,
            instanceId: summary.originInstanceUuid,
            hostname: summary.originHostName,
            fallbackHostId: activeHost.instanceId,
            fallbackHostName: activeHost.hostname
        )
        scheduleDebouncedHostProjectionPersist(forHostKey: key)
    }

    internal func scheduleDebouncedHostProjectionPersist(forHostKey key: String) {
        guard !isVerificationMode, !key.isEmpty else { return }
        pendingPersistHostKeys.insert(key)
        preloadPersistDebounceTask?.cancel()
        preloadPersistDebounceTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard let self, !Task.isCancelled else { return }
            let keys = self.pendingPersistHostKeys
            self.pendingPersistHostKeys.removeAll()
            guard !keys.isEmpty else { return }
            await self.persistHostProjections(refreshedHostKeys: keys)
        }
    }

    /// Cancels any active background conversation preload worker without clearing cached disk data.
    public func cancelConversationPreload() {
        conversationPreloadTask?.cancel()
        conversationPreloadTask = nil
        conversationPreloadQueue.removeAll()
        hydratingCascadeIds.removeAll()
        for task in inFlightPreloadTasksByCascadeId.values {
            task.cancel()
        }
        inFlightPreloadTasksByCascadeId.removeAll()
    }

    /// Prioritizes preloading a conversation as soon as its row scrolls into view in the sidebar or project list.
    public func requestPreloadForVisibleConversation(_ cascadeId: String) {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard hasPairedBackend || isLiveBackendConnected else { return }
        guard !cascadeId.isEmpty, !locallyCreatedEmptyCascadeIds.contains(cascadeId) else { return }
        guard !(cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId)) else { return }
        guard let summary = summaries.first(where: { $0.cascadeId == cascadeId }) else { return }
        if activeHost.channel == .cloudRelay {
            guard !isSummaryCloudRuntime(summary), isSummaryHostOnline(summary) else { return }
            guard summary.stepCount <= Self.maxCloudRelayPreloadStepCount else { return }
            let canWarmRelayLocalSteps = !isLowPowerModeEnabled && !isNetworkExpensiveOrConstrained
            let isActiveHostLocal = summary.originInstanceUuid == nil || summary.originInstanceUuid == activeHost.instanceId
            if !canWarmRelayLocalSteps && (!summary.needsTitleHydration || !isActiveHostLocal) {
                return
            }
        }
        let hasCachedSteps = !(stepsByCascadeId[cascadeId] ?? []).isEmpty
        if (!summary.needsTitleHydration || settledEmptyTitleCascadeIds.contains(cascadeId)) && hasCachedSteps {
            return
        }
        scheduleConversationPreload(priorityCascadeIds: [cascadeId])
    }

    /// Schedules bounded-concurrency background preloading of top recent conversations' steps and
    /// unhydrated conversation titles so opening recent chats is instant and local histories remain
    /// readable offline without head-of-line blocking Cloud Relay on giant trajectories.
    public func scheduleConversationPreload(priorityCascadeIds: [String] = []) {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard isLiveBackendConnected || (hasPairedBackend && activeHost.isOnline) else { return }
        guard kmpEngine != nil || rpcClient != nil else { return }

        let isCloudRelay = (activeHost.channel == .cloudRelay)
        let activeHostUuid = activeHost.instanceId
        let canWarmRelayLocalSteps = !isLowPowerModeEnabled && !isNetworkExpensiveOrConstrained
        let maxBackgroundHydrateCount = isCloudRelay ? 4 : 32
        let maxRecentStepPreloadCount = isCloudRelay ? (canWarmRelayLocalSteps ? 12 : 0) : 8
        let collapsedIds = appearancePreferences.collapsedProjectIds
        var candidates: [String] = []
        var seen = Set<String>()

        func isRelayPreloadEligible(_ s: CascadeSummary) -> Bool {
            guard isCloudRelay else { return true }
            // Never open speculative background Cloud streams (`StreamAgentStateUpdates`): Cloud
            // conversations hydrate directly via 1-hop `aicode.clients6.google.com/GetConversation`
            // even when all paired Desktop Macs are offline.
            guard !isSummaryCloudRuntime(s), isSummaryHostOnline(s) else { return false }
            // Never block the single-concurrency Cloud Relay background worker with oversized
            // trajectories (e.g. 500+ steps); large histories load via tail-first fast-paint on tap.
            guard s.stepCount <= Self.maxCloudRelayPreloadStepCount else { return false }
            if canWarmRelayLocalSteps {
                return true
            }
            guard s.needsTitleHydration else { return false }
            return s.originInstanceUuid == nil || s.originInstanceUuid == activeHostUuid
        }

        func appendCandidate(_ cid: String) {
            guard !cid.isEmpty,
                  !locallyCreatedEmptyCascadeIds.contains(cid),
                  !(cid.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cid)),
                  seen.insert(cid).inserted else {
                return
            }
            if isCloudRelay {
                guard let summary = summaries.first(where: { $0.cascadeId == cid }),
                      isRelayPreloadEligible(summary) else {
                    return
                }
            }
            candidates.append(cid)
        }

        for cid in priorityCascadeIds {
            appendCandidate(cid)
        }

        // 1. Prioritize lightweight unhydrated titles in expanded projects BEFORE bulk offline
        //    step warming so small untitled chats never wait behind large histories.
        let unresolvedExpanded = summaries.filter { s in
            !s.isArchived && s.needsTitleHydration
                && !settledEmptyTitleCascadeIds.contains(s.cascadeId)
                && !collapsedIds.contains(s.projectSlug)
                && isSummaryHostOnline(s)
                && isRelayPreloadEligible(s)
        }
        for s in unresolvedExpanded.prefix(maxBackgroundHydrateCount) {
            appendCandidate(s.cascadeId)
        }

        // 2. Preload recent local Desktop conversations on Direct LAN and on Cloud Relay (Wi-Fi + normal power)
        //    so recent local histories remain readable offline if the paired Mac sleeps or disconnects later.
        if maxRecentStepPreloadCount > 0 {
            let recentExpanded = summaries.filter { s in
                !s.isArchived
                    && !collapsedIds.contains(s.projectSlug)
                    && (stepsByCascadeId[s.cascadeId] ?? []).isEmpty
                    && isSummaryHostOnline(s)
                    && isRelayPreloadEligible(s)
            }.sorted { $0.updatedAt > $1.updatedAt }
            for s in recentExpanded.prefix(maxRecentStepPreloadCount) {
                appendCandidate(s.cascadeId)
            }
            if isCloudRelay && recentExpanded.count < maxRecentStepPreloadCount {
                let remaining = maxRecentStepPreloadCount - recentExpanded.count
                let recentCollapsed = summaries.filter { s in
                    !s.isArchived
                        && collapsedIds.contains(s.projectSlug)
                        && (stepsByCascadeId[s.cascadeId] ?? []).isEmpty
                        && isSummaryHostOnline(s)
                        && isRelayPreloadEligible(s)
                }.sorted { $0.updatedAt > $1.updatedAt }
                for s in recentCollapsed.prefix(remaining) {
                    appendCandidate(s.cascadeId)
                }
            }
        }

        // 3. Hydrate unhydrated titles in collapsed projects last (Direct LAN only)
        if !isCloudRelay {
            let unresolvedCollapsed = summaries.filter { s in
                !s.isArchived && s.needsTitleHydration
                    && !settledEmptyTitleCascadeIds.contains(s.cascadeId)
                    && collapsedIds.contains(s.projectSlug)
                    && isSummaryHostOnline(s)
            }
            for s in unresolvedCollapsed.prefix(maxBackgroundHydrateCount) {
                appendCandidate(s.cascadeId)
            }
        }

        guard !candidates.isEmpty else { return }

        // Place explicit priority IDs at the very front of the queue
        for cid in priorityCascadeIds.reversed() where seen.contains(cid) {
            conversationPreloadQueue.removeAll { $0 == cid }
            conversationPreloadQueue.insert(cid, at: 0)
        }
        for cid in candidates where !conversationPreloadQueue.contains(cid) {
            conversationPreloadQueue.append(cid)
        }

        guard conversationPreloadTask == nil else { return }
        let maxConcurrency = (isLowPowerModeEnabled || isNetworkExpensiveOrConstrained || activeHost.channel == .cloudRelay) ? 1 : 2
        let generation = hostSwitchGeneration

        conversationPreloadTask = Task { [weak self] in
            defer {
                if let self, self.hostSwitchGeneration == generation {
                    self.conversationPreloadTask = nil
                }
            }
            await withTaskGroup(of: Void.self) { group in
                for _ in 0..<maxConcurrency {
                    group.addTask { [weak self] in
                        while !Task.isCancelled {
                            // Yield immediately whenever foreground conversation loading is active so
                            // background preload RPCs never contend with user-initiated chat opens.
                            var isForegroundBusy = await MainActor.run {
                                (self?.activeForegroundStepSyncCount ?? 0) > 0
                            }
                            while isForegroundBusy && !Task.isCancelled {
                                try? await Task.sleep(nanoseconds: 120_000_000)
                                isForegroundBusy = await MainActor.run {
                                    (self?.activeForegroundStepSyncCount ?? 0) > 0
                                }
                            }
                            if Task.isCancelled { break }

                            let nextId: String? = await MainActor.run {
                                guard let self,
                                      self.hostSwitchGeneration == generation,
                                      !self.isNetworkingSuspended,
                                      self.isDeviceNetworkReachable,
                                      !self.conversationPreloadQueue.isEmpty else {
                                    return nil
                                }
                                return self.conversationPreloadQueue.removeFirst()
                            }
                            guard let nextId else { break }
                            await self?.preloadSingleConversation(nextId, expectedGeneration: generation)
                        }
                    }
                }
                await group.waitForAll()
            }
        }
    }

    internal func preloadSingleConversation(_ cascadeId: String, expectedGeneration: UInt64) async {
        guard hostSwitchGeneration == expectedGeneration,
              !isNetworkingSuspended,
              isDeviceNetworkReachable else {
            return
        }
        guard let summary = summaries.first(where: { $0.cascadeId == cascadeId }) else { return }
        guard isSummaryHostOnline(summary) else { return }

        let now = Date()
        if let prevAttempt = preloadAttemptedAtByCascadeId[cascadeId],
           now.timeIntervalSince(prevAttempt) < 30.0 {
            return
        }
        preloadAttemptedAtByCascadeId[cascadeId] = now

        // 1. Check in-memory & disk cache first (zero network RPCs when already cached)
        let storeRef = projectionStore
        let existingInMem = stepsByCascadeId[cascadeId] ?? []
        if !existingInMem.isEmpty {
            applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: existingInMem, persist: true)
            let updatedNeed = summaries.first(where: { $0.cascadeId == cascadeId })?.needsTitleHydration ?? false
            if !updatedNeed && (summary.stepCount <= 0 || existingInMem.count >= summary.stepCount) {
                return
            }
        } else {
            let diskCached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
            guard !Task.isCancelled, hostSwitchGeneration == expectedGeneration else { return }
            if !diskCached.isEmpty {
                if confirmedServerStepsByCascadeId[cascadeId] == nil {
                    confirmedServerStepsByCascadeId[cascadeId] = diskCached.filter { !$0.isQueuedInOutbox }
                }
                if (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    stepsByCascadeId[cascadeId] = diskCached
                    harvestEmbedResources(from: diskCached)
                }
                applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: diskCached, persist: true)
                let updatedNeed = summaries.first(where: { $0.cascadeId == cascadeId })?.needsTitleHydration ?? false
                if !updatedNeed && (summary.stepCount <= 0 || diskCached.count >= summary.stepCount) {
                    return
                }
            }
        }

        // Yield back to the front of the queue if a foreground chat open started while reading disk cache.
        if activeForegroundStepSyncCount > 0 && activeStepSyncCascadeId != cascadeId {
            preloadAttemptedAtByCascadeId.removeValue(forKey: cascadeId)
            conversationPreloadQueue.removeAll { $0 == cascadeId }
            conversationPreloadQueue.insert(cascadeId, at: 0)
            return
        }

        // 2. Fetch remotely with non-intrusive preload path (never touches activeCascadeId / isLoadingSteps)
        let latestSummary = summaries.first(where: { $0.cascadeId == cascadeId }) ?? summary
        let shouldMarkHydrating = latestSummary.needsTitleHydration
        if shouldMarkHydrating {
            hydratingCascadeIds.insert(cascadeId)
        }
        defer {
            hydratingCascadeIds.remove(cascadeId)
        }

        let summaryIsCloud: Bool = {
            if latestSummary.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(latestSummary.workspaceUri, cascadeId: cascadeId) {
                return true
            }
            if let matchedProj = projects.first(where: { $0.id == latestSummary.projectSlug || $0.name == latestSummary.projectSlug }),
               matchedProj.runtime == .cloud {
                return true
            }
            return false
        }()

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let knownStepCount = latestSummary.stepCount
        let originUuid = latestSummary.originInstanceUuid
        let baselineSteps = confirmedServerSteps(for: cascadeId)

        let fetchTask = Task<[CascadeStep], Never> {
            do {
                if let engineRef {
                    return try await engineRef.preloadSteps(
                        cascadeId: cascadeId,
                        knownStepCount: knownStepCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: originUuid,
                        requireRemoteRefresh: shouldMarkHydrating
                    )
                } else if let clientRef {
                    return try await clientRef.fetchAllTrajectorySteps(
                        cascadeId: cascadeId,
                        knownStepCount: knownStepCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: originUuid,
                        existingSteps: shouldMarkHydrating ? [] : baselineSteps,
                        isBackgroundPreload: true,
                        preferTailOnly: true
                    )
                }
            } catch {
                return []
            }
            return []
        }
        inFlightPreloadTasksByCascadeId[cascadeId] = fetchTask
        let remoteSteps = await fetchTask.value
        let wasPreempted = (inFlightPreloadTasksByCascadeId[cascadeId] != fetchTask)
        if !wasPreempted {
            inFlightPreloadTasksByCascadeId.removeValue(forKey: cascadeId)
        }
        if Task.isCancelled || wasPreempted || hostSwitchGeneration != expectedGeneration || isNetworkingSuspended {
            preloadAttemptedAtByCascadeId.removeValue(forKey: cascadeId)
            return
        }

        if !remoteSteps.isEmpty {
            let currentCached = stepsByCascadeId[cascadeId] ?? []
            let confirmedBase = confirmedServerSteps(for: cascadeId)
            let confirmedRemote = Self.mergeConfirmedServerPrefix(
                existingConfirmed: confirmedBase,
                incoming: remoteSteps
            )
            confirmedServerStepsByCascadeId[cascadeId] = confirmedRemote
            let prefixMerged = Self.mergeIncomingStepsPreservingCachedPrefix(
                existing: confirmedBase,
                incoming: confirmedRemote,
                preserveUnmatchedRecentSteers: !hasPendingOptimisticUserTurn(for: cascadeId),
                steerSourceSteps: currentCached
            )
            let mergedRemote = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: cascadeId,
                remoteSteps: prefixMerged
            )
            locallyCreatedEmptyCascadeIds.remove(cascadeId)
            if (stepsByCascadeId[cascadeId] ?? []) != mergedRemote {
                stepsByCascadeId[cascadeId] = mergedRemote
                harvestEmbedResources(from: mergedRemote)
                await storeRef.saveProjectedSteps(mergedRemote, for: cascadeId)
            }
            applyHydratedMetadataIfNeeded(cascadeId: cascadeId, steps: mergedRemote, persist: true)
            if let updatedSummary = summaries.first(where: { $0.cascadeId == cascadeId }) {
                if !hasPendingOptimisticUserTurn(for: cascadeId) {
                    syncedStepsMarkerByCascadeId[cascadeId] = (
                        stepCount: max(updatedSummary.stepCount, CascadeStep.coveredStepExtent(in: mergedRemote)),
                        updatedAt: updatedSummary.updatedAt
                    )
                    stepCacheValidatedAtByCascadeId[cascadeId] = Date()
                }
                if updatedSummary.needsTitleHydration {
                    settledEmptyTitleCascadeIds.insert(cascadeId)
                }
            }
        } else if shouldMarkHydrating {
            settledEmptyTitleCascadeIds.insert(cascadeId)
        }
    }
}
