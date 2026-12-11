import Foundation

/// Derived UI projections, navigation, display options, conversation context menu, search, and @mentions.
extension AntigravitySessionStore {
    // MARK: - Computed Properties for Agents Home & Project Hub (`UE01`, `UE02`, `UE04`)

    public var currentWorkspace: WorkspaceInfo? {
        workspaces.first(where: { $0.workspaceUri == selectedWorkspaceUri }) ?? workspaces.first
    }

    public var selectedProject: ProjectWorkspace? {
        if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
            return nil
        }
        return projects.first(where: { $0.id == selectedProjectId }) ?? projects.first
    }

    public var availableWorktrees: [String] {
        selectedProject?.worktrees ?? currentWorkspace?.worktrees ?? ["main"]
    }

    /// Distinct paired local Mac/PC hosts (excluding Cloud placeholders and unpaired default).
    public var pairedLocalHosts: [RemoteHostInstance] {
        var seen = Set<String>()
        var result: [RemoteHostInstance] = []
        for host in hosts where host.instanceId != "unpaired"
            && host.instanceId != "antigravity-cloud"
            && host.hostname.lowercased() != "cloud" {
            if seen.insert(host.instanceId).inserted {
                result.append(host)
            }
        }
        if result.isEmpty && hasPairedBackend && activeHost.instanceId != "unpaired" && activeHost.instanceId != "antigravity-cloud" {
            result.append(activeHost)
        }
        return result
    }

    /// Online paired desktop hosts for New Project creation, with authoritative live names.
    public func onlineLocalHostsForProjectCreation() -> [NewProjectOnlineHost] {
        if !hasPairedBackend {
            if isVerificationMode,
               activeHost.instanceId != "unpaired",
               activeHost.instanceId != "antigravity-cloud",
               activeHost.hostname.lowercased() != "cloud" {
                let name = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return [
                    NewProjectOnlineHost(
                        instanceId: activeHost.instanceId,
                        displayName: name.isEmpty ? "Desktop" : name
                    )
                ]
            }
            return []
        }
        guard isDeviceNetworkReachable else { return [] }

        if activeHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            var seen = Set<String>()
            return availableRelayInstances.compactMap { inst -> NewProjectOnlineHost? in
                guard inst.status.isReachable else { return nil }
                let uuid = inst.uuid.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !uuid.isEmpty, seen.insert(uuid).inserted else { return nil }
                let rawName = inst.name.trimmingCharacters(in: .whitespacesAndNewlines)
                let fallback = hosts.first(where: { $0.instanceId == uuid })?.hostname.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let resolved = rawName.isEmpty ? fallback : rawName
                guard !resolved.isEmpty else { return nil }
                return NewProjectOnlineHost(instanceId: uuid, displayName: resolved)
            }
        }

        return pairedLocalHosts.compactMap { host -> NewProjectOnlineHost? in
            guard isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname) else { return nil }
            let resolved = resolvedHostName(forInstanceUuid: host.instanceId, fallback: host.hostname)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return NewProjectOnlineHost(
                instanceId: host.instanceId,
                displayName: resolved.isEmpty ? "Desktop" : resolved
            )
        }
    }

    /// Resolves available targets and default selection for `CreateProjectSheetView`:
    /// - 0 online devices -> Cloud only (if online), never a fake "MacBook Pro"
    /// - 1 online device  -> Selected by default (unless scoped to Cloud), showing real device name
    /// - N online devices -> Default one selected (honoring active scope), switchable among online devices & Cloud
    public func resolveNewProjectTargets() -> NewProjectTargetResolution {
        let onlineHosts = onlineLocalHostsForProjectCreation()
        let cloudAvailable: Bool = {
            if !hasPairedBackend { return isVerificationMode }
            guard isDeviceNetworkReachable else { return false }
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }()
        return NewProjectTargetResolver.resolve(
            onlineHosts: onlineHosts,
            isCloudAvailable: cloudAvailable,
            preferredHostScope: selectedHostScope
        )
    }

    /// Resolves the currently reachable Cloud Relay instance backing `(instanceId, hostname)`,
    /// including Desktop restart / Cloud Relay UUID+suffix rotation (`sameHostFamily`) while
    /// preserving strict per-UUID isolation for separate devices sharing a plain display name.
    public func resolveReachableRelayInstance(instanceId: String?, hostname: String?) -> RelayInstanceInfo? {
        guard isDeviceNetworkReachable else { return nil }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return nil
        }
        guard !availableRelayInstances.isEmpty else { return nil }
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        if !trimmedId.isEmpty,
           let exact = availableRelayInstances.first(where: { $0.uuid == trimmedId }) {
            if exact.status.isReachable {
                return exact
            }
            // Same physical machine after Desktop restart / Cloud Relay UUID+suffix rotation:
            // Require a rotated name (`!= exactName`) so duplicate plain display names preserve strict per-UUID status.
            let exactName = exact.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let exactNameLower = exactName.lowercased()
            if !exactName.isEmpty,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable
                       && $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != exactNameLower
                       && $0.sameHostFamily(as: exactName)
               }) {
                return rotated
            }
            let trimmedNameLower = trimmedName.lowercased()
            if !trimmedName.isEmpty && trimmedNameLower != exactNameLower,
               let rotated = availableRelayInstances.first(where: {
                   $0.uuid != exact.uuid && $0.status.isReachable
                       && $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != trimmedNameLower
                       && $0.sameHostFamily(as: trimmedName)
               }) {
                return rotated
            }
            return nil
        }
        if !trimmedName.isEmpty {
            if let byName = availableRelayInstances.first(where: { $0.name == trimmedName && $0.status.isReachable }) {
                return byName
            }
            if let byFamily = availableRelayInstances.first(where: { $0.status.isReachable && $0.sameHostFamily(as: trimmedName) }) {
                return byFamily
            }
        }
        if !trimmedId.isEmpty || !trimmedName.isEmpty {
            return nil
        }
        return availableRelayInstances.first(where: { $0.uuid == activeHost.instanceId && $0.status.isReachable })
    }

    /// Evaluates whether a specific local host (by `instanceId` and/or `hostname`) is currently online,
    /// without falsely falling back to a different device's status.
    public func isLocalHostOnline(instanceId: String?, hostname: String?) -> Bool {
        guard isDeviceNetworkReachable else { return false }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return false
        }
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let trimmedName = hostname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        if activeHost.channel == .cloudRelay && !availableRelayInstances.isEmpty {
            return resolveReachableRelayInstance(instanceId: trimmedId, hostname: trimmedName) != nil
        }

        if !trimmedId.isEmpty,
           let matched = hosts.first(where: { $0.instanceId == trimmedId }) {
            return matched.isOnline && (matched.channel == .cloudRelay || isLiveBackendConnected)
        }
        if !trimmedName.isEmpty {
            let nameMatches = hosts.filter { $0.hostname == trimmedName }
            if !nameMatches.isEmpty {
                return nameMatches.contains { $0.isOnline && ($0.channel == .cloudRelay || isLiveBackendConnected) }
            }
        }
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// Evaluates whether the host backing a specific conversation summary is currently online.
    public func isSummaryHostOnline(_ summary: CascadeSummary?) -> Bool {
        guard hasPairedBackend else { return true }
        guard isDeviceNetworkReachable else { return false }
        if let summary, isSummaryCloudRuntime(summary) {
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: summary?.originInstanceUuid,
            hostname: summary?.originHostName
        )
    }

    /// Evaluates whether queued Outbox turns for `summary` (defaults to `activeSummary`) can be
    /// replayed right now. Resolves the specific conversation's target host (Cloud vs local Desktop
    /// instance) rather than only checking `activeHost.isOnline`, so an offline local PC behind an
    /// online Cloud Relay never falsely displays "Queued · Retrying…" / "Send now", while Antigravity
    /// Cloud outbox turns still replay when all local Macs are offline.
    public func canReplayQueuedMessageNow(for summary: CascadeSummary? = nil) -> Bool {
        guard hasPairedBackend, isDeviceNetworkReachable else {
            return false
        }
        let resolvedSummary = summary ?? activeSummary
        if let resolvedSummary {
            if isSummaryCloudRuntime(resolvedSummary) {
                return isSummaryHostOnline(resolvedSummary)
            }
            return isLiveBackendConnected && isSummaryHostOnline(resolvedSummary)
        }
        if isActiveSessionCloud {
            if activeHost.channel == .cloudRelay {
                return (isCloudOnline || hasAnyOnlineLocalHost) && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLiveBackendConnected && isLocalHostOnline(
            instanceId: selectedProject?.originInstanceUuid,
            hostname: selectedProject?.hostName
        )
    }

    /// Returns `true` when `cascadeId` was newly created locally in this session and has not synced server steps yet.
    public func isLocallyCreatedEmptyCascade(_ cascadeId: String) -> Bool {
        locallyCreatedEmptyCascadeIds.contains(cascadeId)
    }

    /// Matches client-side optimistic draft IDs (`cascade-new-*` or 12-char `cas-<8hex>`).
    /// Never matches real server UUIDs or ESDD fixture IDs like `cas-rate-limiter`.
    internal static func isOptimisticLocalDraftId(_ cascadeId: String) -> Bool {
        if cascadeId.hasPrefix("cascade-new-") { return true }
        guard cascadeId.count == 12, cascadeId.hasPrefix("cas-") else { return false }
        let suffix = cascadeId.dropFirst(4)
        return suffix.allSatisfy { $0.isHexDigit }
    }

    /// Returns `true` for a persisted summary that represents an unsent empty local draft
    /// (zero steps and not actively running/pending/failed).
    internal static func isUnsentPersistedLocalDraft(_ summary: CascadeSummary) -> Bool {
        guard isOptimisticLocalDraftId(summary.cascadeId) else { return false }
        return summary.stepCount <= 0
            && summary.status != .inProgress
            && summary.status != .pending
            && summary.status != .error
    }

    /// Returns `true` ONLY for an unsent brand-new conversation created on this device
    /// (empty draft ID, optimistic `cas-*`/`cascade-new-*` ID, or tracked in `locallyCreatedEmptyCascadeIds`
    /// with no sent messages or optimistic send in flight).
    /// Unlike `isBrandNewEmptyCascade(_:)`, this never matches unhydrated historical server conversations
    /// whose `stepCount == 0` before `GetConversation` completes.
    public func isUnsentLocalNewConversation(_ cascadeId: String) -> Bool {
        if cascadeId.isEmpty {
            return true
        }
        // Fast-path before touching `@Observable` step caches so rendering synced conversations
        // in the drawer never registers a spurious observation dependency on `stepsByCascadeId`.
        let isLocalDraftCandidate =
            (cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId))
            || cascadeId.hasPrefix("cascade-new-")
            || locallyCreatedEmptyCascadeIds.contains(cascadeId)
        guard isLocalDraftCandidate else {
            return false
        }
        if lastFailedSendByCascadeId[cascadeId] != nil || retryingOutboxByCascadeId[cascadeId] != nil {
            return false
        }
        let withinOptimisticSend = optimisticActiveUntilByCascadeId[cascadeId].map { $0 > Date() } ?? false
        if withinOptimisticSend {
            return false
        }
        guard (stepsByCascadeId[cascadeId] ?? []).isEmpty else {
            return false
        }
        if let summary = summaries.first(where: { $0.cascadeId == cascadeId }),
           summary.stepCount > 0 || summary.status == .inProgress || summary.status == .pending || summary.status == .error {
            return false
        }
        return true
    }

    /// Cancels any active conversation step polling task and clears stale loading/error indicators.
    internal func cancelActiveStepSyncAndResetLoading() {
        stepPollingTask?.cancel()
        stepPollingTask = nil
        activeStepSyncCascadeId = nil
        activeStepSyncPollsUntilIdle = false
        isSleepingBetweenStepPolls = false
        pendingStreamResyncCascadeId = nil
        stepSyncGeneration &+= 1
        isLoadingSteps = false
        isSyncingLatestSteps = false
        if let failed = lastFailedSendByCascadeId[activeCascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        } else {
            stepLoadErrorText = nil
        }
    }

    /// Returns `true` when `cascadeId` is a brand-new local/unsynced empty conversation (rather than an
    /// existing historical conversation whose steps failed or returned empty).
    public func isBrandNewEmptyCascade(_ cascadeId: String) -> Bool {
        if cascadeId.isEmpty {
            return true
        }
        if cascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(cascadeId) {
            return true
        }
        if locallyCreatedEmptyCascadeIds.contains(cascadeId) {
            return true
        }
        let stepsEmpty = (stepsByCascadeId[cascadeId] ?? []).isEmpty
        if let summary = summaries.first(where: { $0.cascadeId == cascadeId }) {
            return summary.stepCount == 0 && summary.needsTitleHydration && stepsEmpty
        }
        return stepsEmpty
    }

    /// True while a scoped conversation/workspace refresh is in flight for the currently selected host scope.
    public var isRefreshingSelectedHost: Bool {
        if refreshingHostScopeKeys.contains(selectedHostScope.id) {
            return true
        }
        if case .localHost = selectedHostScope,
           refreshingHostScopeKeys.contains(AgentsHostFilterScope.allHosts.id) {
            return true
        }
        return false
    }

    /// Unified drawer-level syncing flag covering initial handshake, host switching,
    /// background/foreground full sync, and scoped drawer refresh.
    public var isDrawerSyncing: Bool {
        guard !isVerificationMode, hasPairedBackend else { return false }
        return isConnectingToBackend
            || isSwitchingHost
            || isRefreshingSummaries
            || isRefreshingSelectedHost
    }

    /// True while a scoped refresh is in flight for the specified local host.
    public func isRefreshingHost(instanceId: String?, hostname: String?) -> Bool {
        let trimmedId = instanceId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !trimmedId.isEmpty {
            let scopeKey = AgentsHostFilterScope.localHost(id: trimmedId, name: hostname ?? trimmedId).id
            if refreshingHostScopeKeys.contains(scopeKey) {
                return true
            }
        }
        return refreshingHostScopeKeys.contains(AgentsHostFilterScope.allHosts.id)
    }

    /// Evaluates whether a conversation summary belongs to `scope` (defaults to `selectedHostScope`).
    public func summaryMatchesHostScope(
        _ s: CascadeSummary,
        scope: AgentsHostFilterScope? = nil
    ) -> Bool {
        let activeScope = scope ?? selectedHostScope
        switch activeScope {
        case .allHosts:
            return true
        case .antigravityCloud:
            return s.isCloud
        case .localHost(let id, let name):
            guard !s.isCloud else { return false }
            let localHosts = pairedLocalHosts
            if localHosts.count <= 1 {
                if let originId = s.originInstanceUuid, !originId.isEmpty {
                    return originId == id || originId == activeHost.instanceId || s.originHostName == name
                }
                return true
            }
            if let originId = s.originInstanceUuid, !originId.isEmpty {
                if originId == id { return true }
                if let originHost = s.originHostName, !originHost.isEmpty, originHost == name {
                    return true
                }
                return false
            }
            if let originHost = s.originHostName, !originHost.isEmpty {
                return originHost == name
            }
            return activeHost.instanceId == id || activeHost.hostname == name
        }
    }

    /// Evaluates whether a project workspace card belongs to `scope` (defaults to `selectedHostScope`).
    public func projectMatchesHostScope(
        _ proj: ProjectWorkspace,
        scope: AgentsHostFilterScope? = nil
    ) -> Bool {
        let activeScope = scope ?? selectedHostScope
        switch activeScope {
        case .allHosts:
            return true
        case .antigravityCloud:
            return proj.runtime == .cloud
        case .localHost(let id, let name):
            guard proj.runtime != .cloud else { return false }
            let localHosts = pairedLocalHosts
            if localHosts.count <= 1 {
                if let originId = proj.originInstanceUuid, !originId.isEmpty {
                    return originId == id || originId == activeHost.instanceId || proj.hostName == name
                }
                return true
            }
            if let originId = proj.originInstanceUuid, !originId.isEmpty {
                if originId == id { return true }
                if !proj.hostName.isEmpty && proj.hostName == name {
                    return true
                }
                return false
            }
            if !proj.hostName.isEmpty {
                return proj.hostName == name
            }
            return activeHost.instanceId == id || activeHost.hostname == name
        }
    }

    /// Ensures `selectedProjectId` and `selectedWorkspaceUri` point to a repository belonging to
    /// `selectedHostScope` so switching devices immediately updates the composer's selected repository,
    /// while preserving explicit user selections (including "No Project") across refreshes, host switches,
    /// cold launches, and Cloud Relay reconnects.
    public func reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: Bool = false) {
        if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
            selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
            selectedWorkspaceUri = ""
            selectedProjectIsFallback = false
            return
        }
        let isCloudOnlyAllHosts = (selectedHostScope == .allHosts) && isCloudOnlyConnected
        let scopedNonEmpty = projects.filter { projectMatchesHostScope($0) && !$0.isNoProject }

        func findMatchingProject(_ rawId: String) -> ProjectWorkspace? {
            let trimmed = rawId.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty, !AntigravityCloudDetector.isNoProjectSlug(trimmed) else { return nil }
            if let exact = scopedNonEmpty.first(where: { $0.id == trimmed }) {
                return exact
            }
            let lower = trimmed.lowercased()
            let wantCloud = lower.hasPrefix("cloud:")
            let stripped = AntigravityCloudDetector.stripProjectScopePrefix(trimmed)
            guard !stripped.isEmpty else { return nil }
            let runtimeMatches = scopedNonEmpty.filter {
                ($0.runtime == .cloud) == wantCloud
                    && $0.name.caseInsensitiveCompare(stripped) == .orderedSame
            }
            if runtimeMatches.count == 1 {
                return runtimeMatches[0]
            }
            if !lower.hasPrefix("host:") && !wantCloud {
                let nameMatches = scopedNonEmpty.filter {
                    $0.name.caseInsensitiveCompare(stripped) == .orderedSame
                }
                if nameMatches.count == 1 {
                    return nameMatches[0]
                }
            }
            return nil
        }

        let currentMatched = findMatchingProject(selectedProjectId)
        let currentUsableInScope: Bool = {
            guard let currentMatched else { return false }
            if isCloudOnlyAllHosts && currentMatched.runtime != .cloud {
                return !selectedProjectIsFallback && !isHostScopeSwitch
            }
            return true
        }()
        if !isHostScopeSwitch && !selectedProjectIsFallback, currentUsableInScope, let currentMatched {
            if selectedProjectId != currentMatched.id {
                selectedProjectId = currentMatched.id
            }
            if selectedWorkspaceUri != currentMatched.workspaceUri {
                selectedWorkspaceUri = currentMatched.workspaceUri
            }
            return
        }

        if let persistedId = loadPersistedSelectedProjectId(for: selectedHostScope) {
            if AntigravityCloudDetector.isExplicitNoProjectSelection(persistedId) {
                selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
                selectedWorkspaceUri = ""
                selectedProjectIsFallback = false
                return
            }
            if let persistedMatched = findMatchingProject(persistedId),
               (!isCloudOnlyAllHosts || persistedMatched.runtime == .cloud) {
                selectedProjectId = persistedMatched.id
                selectedWorkspaceUri = persistedMatched.workspaceUri
                selectedProjectIsFallback = false
                return
            }
        }

        if currentUsableInScope, let currentMatched {
            if selectedProjectId != currentMatched.id {
                selectedProjectId = currentMatched.id
            }
            if selectedWorkspaceUri != currentMatched.workspaceUri {
                selectedWorkspaceUri = currentMatched.workspaceUri
            }
            return
        }

        let preferred: ProjectWorkspace? = isCloudOnlyAllHosts
            ? scopedNonEmpty.first(where: { $0.runtime == .cloud })
            : scopedNonEmpty.first
        if let preferred {
            selectedProjectId = preferred.id
            selectedWorkspaceUri = preferred.workspaceUri
            selectedProjectIsFallback = true
            return
        }
        if hasPairedBackend || isLiveBackendConnected {
            selectedProjectId = ""
            selectedWorkspaceUri = ""
            selectedProjectIsFallback = true
        }
    }

    /// Evaluates whether the backing runtime/host for `summary` is currently reachable.
    /// Returns `true` when unpaired (fixtures / standalone unit tests) and checks Cloud vs local host
    /// reachability individually when paired so offline cached host shards never spoof live runs.
    public func isHostOnline(for summary: CascadeSummary) -> Bool {
        guard hasPairedBackend else { return true }
        guard isDeviceNetworkReachable else { return false }
        if summary.isCloud {
            if activeHost.channel == .cloudRelay {
                return isCloudOnline && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: summary.originInstanceUuid,
            hostname: summary.originHostName
        )
    }

    /// True when at least one non-archived conversation on a currently reachable host
    /// (or any conversation in offline ESDD verification mode) is actively running or awaiting approval.
    public var hasActiveLiveTasks: Bool {
        summaries.contains { summary in
            !summary.isArchived
                && (isVerificationMode || isHostOnline(for: summary))
                && (summary.status == .waiting
                    || summary.status == .blocked
                    || summary.status == .inProgress
                    || summary.status == .pending)
        }
    }

    internal var hasActiveCloudLiveTasks: Bool {
        summaries.contains { summary in
            !summary.isArchived
                && summary.isCloud
                && (isVerificationMode || isHostOnline(for: summary))
                && (summary.status == .waiting
                    || summary.status == .blocked
                    || summary.status == .inProgress
                    || summary.status == .pending)
        }
    }

    /// Returns true when active live tasks require full local+cloud polling at `activeLiveSyncInterval`
    /// (Direct LAN, unhealthy summary push stream, or multi-host Cloud Relay exceeding the 2-stream cap).
    /// When Cloud Relay has a healthy `JetboxSubscribeToSummaries` push stream covering all reachable local hosts,
    /// active local runs receive real-time push deltas without firing heavy 10s `GetAllCascadeTrajectories` snapshots.
    internal func needsActiveLocalFullSyncPolling(
        isRelay: Bool,
        streamHealthy: Bool,
        reachableLocalCount: Int
    ) -> Bool {
        guard hasActiveLiveTasks else { return false }
        guard isRelay else { return true }
        return !streamHealthy || reachableLocalCount > 2
    }

    public func runningCount(for scope: AgentsHostFilterScope) -> Int {
        summaries.filter {
            !$0.isArchived && summaryMatchesHostScope($0, scope: scope) && ($0.status == .inProgress || $0.status == .pending)
        }.count
    }

    public func needsYouCount(for scope: AgentsHostFilterScope) -> Int {
        summaries.filter {
            !$0.isArchived && summaryMatchesHostScope($0, scope: scope) && ($0.status == .waiting || $0.status == .blocked)
        }.count
    }

    public func unreadCount(for scope: AgentsHostFilterScope) -> Int {
        summaries.filter {
            !$0.isArchived && summaryMatchesHostScope($0, scope: scope) && $0.isUnread
        }.count
    }

    public var runningCount: Int {
        runningCount(for: selectedHostScope)
    }

    public var runningCascadeCount: Int { runningCount }

    public var needsYouCount: Int {
        needsYouCount(for: selectedHostScope)
    }

    public var waitingApprovalCount: Int { needsYouCount }

    public var unreadCount: Int {
        unreadCount(for: selectedHostScope)
    }

    internal static func projectScopePersistenceKey(for scope: AgentsHostFilterScope) -> String {
        switch scope {
        case .allHosts:
            return "all"
        case .antigravityCloud:
            return "cloud"
        case .localHost(let id, let name):
            let normName = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let normId = id.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return "local:\(normName.isEmpty ? normId : normName)"
        }
    }

    internal func loadPersistedSelectedProjectMap() -> [String: String] {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.selectedProjectByScopeDefaultsKey),
              let decoded = try? JSONDecoder().decode([String: String].self, from: Data(raw.utf8)) else {
            return [:]
        }
        return decoded
    }

    internal func persistSelectedProjectForCurrentScope(_ projectId: String) {
        guard !isVerificationMode else { return }
        let trimmed = projectId.trimmingCharacters(in: .whitespacesAndNewlines)
        var map = loadPersistedSelectedProjectMap()
        let key = Self.projectScopePersistenceKey(for: selectedHostScope)
        if trimmed.isEmpty {
            map.removeValue(forKey: key)
        } else {
            map[key] = trimmed
            map["__last__"] = trimmed
        }
        if let data = try? JSONEncoder().encode(map),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.selectedProjectByScopeDefaultsKey)
        }
    }

    internal func loadPersistedSelectedProjectId(for scope: AgentsHostFilterScope? = nil) -> String? {
        guard !isVerificationMode else { return nil }
        let target = scope ?? selectedHostScope
        let map = loadPersistedSelectedProjectMap()
        let key = Self.projectScopePersistenceKey(for: target)
        if let exact = map[key], !exact.isEmpty {
            return exact
        }
        if target == .allHosts, let last = map["__last__"], !last.isEmpty {
            return last
        }
        return nil
    }

    internal func clearPersistedSelectedProjects() {
        guard !isVerificationMode else { return }
        preferencesStore.set(nil, forKey: Self.selectedProjectByScopeDefaultsKey)
    }

    internal func persistSelectedHostScope() {
        guard !isVerificationMode else { return }
        if let data = try? JSONEncoder().encode(selectedHostScope),
           let json = String(data: data, encoding: .utf8) {
            preferencesStore.set(json, forKey: Self.selectedHostScopeDefaultsKey)
        }
    }

    internal func loadPersistedSelectedHostScope() -> AgentsHostFilterScope? {
        guard !isVerificationMode,
              let raw = preferencesStore.string(forKey: Self.selectedHostScopeDefaultsKey),
              let decoded = try? JSONDecoder().decode(AgentsHostFilterScope.self, from: Data(raw.utf8)) else {
            return nil
        }
        return decoded
    }

    internal func reconcileSelectedHostScopeWithHosts() {
        guard case .localHost(let selectedId, let selectedName) = selectedHostScope else { return }
        let selectedNameTrimmed = selectedName.trimmingCharacters(in: .whitespacesAndNewlines)
        let selectedNameLower = selectedNameTrimmed.lowercased()

        func rotatedOnlineFamilyReplacement(for referenceName: String, excludingUuid: String) -> RelayInstanceInfo? {
            let refTrimmed = referenceName.trimmingCharacters(in: .whitespacesAndNewlines)
            let refLower = refTrimmed.lowercased()
            guard !refTrimmed.isEmpty else { return nil }
            return availableRelayInstances.first(where: { inst in
                inst.uuid != excludingUuid
                    && inst.status.isReachable
                    && inst.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != refLower
                    && inst.sameHostFamily(as: refTrimmed)
            })
        }

        if let exact = hosts.first(where: { $0.instanceId == selectedId }) {
            let exactOnline = exact.isOnline
                && (availableRelayInstances.isEmpty
                    || availableRelayInstances.contains(where: { $0.uuid == exact.instanceId && $0.status.isReachable }))
            if !exactOnline {
                if let rotated = rotatedOnlineFamilyReplacement(for: exact.hostname, excludingUuid: exact.instanceId)
                    ?? rotatedOnlineFamilyReplacement(for: selectedNameTrimmed, excludingUuid: exact.instanceId) {
                    selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                    persistSelectedHostScope()
                    return
                }
            }
            if exact.hostname != selectedName {
                selectedHostScope = .localHost(id: exact.instanceId, name: exact.hostname)
            }
            return
        }
        if let byName = hosts.first(where: { $0.hostname == selectedName }) {
            let byNameOnline = byName.isOnline
                && (availableRelayInstances.isEmpty
                    || availableRelayInstances.contains(where: { $0.uuid == byName.instanceId && $0.status.isReachable }))
            if !byNameOnline,
               let rotated = rotatedOnlineFamilyReplacement(for: byName.hostname, excludingUuid: byName.instanceId) {
                selectedHostScope = .localHost(id: rotated.uuid, name: rotated.name)
                persistSelectedHostScope()
                return
            }
            selectedHostScope = .localHost(id: byName.instanceId, name: byName.hostname)
            return
        }
        if !selectedNameLower.isEmpty,
           let familyOnline = availableRelayInstances.first(where: {
               $0.status.isReachable && $0.sameHostFamily(as: selectedNameTrimmed)
           }) {
            selectedHostScope = .localHost(id: familyOnline.uuid, name: familyOnline.name)
            persistSelectedHostScope()
        }
    }

    /// Filtered and sorted conversation summaries driven by `quickFilter`, `displayOptions`, and `searchQuery`.
    public var filteredSummaries: [CascadeSummary] {
        summaries
            .filter { summary in
                if displayOptions.archivedOnly {
                    if !summary.isArchived { return false }
                } else {
                    if summary.isArchived { return false }
                }
                if let branch = selectedWorktreeFilter, !branch.isEmpty, summary.branchName != branch {
                    return false
                }
                switch quickFilter {
                case .all:
                    break
                case .running:
                    if summary.status != .inProgress && summary.status != .pending { return false }
                case .needsYou:
                    if summary.status != .waiting && summary.status != .blocked { return false }
                case .unread:
                    if !summary.isUnread { return false }
                }
                switch selectedFilterCategory {
                case .all:
                    break
                case .waitingApproval:
                    if summary.status != .waiting && summary.status != .blocked { return false }
                case .running:
                    if summary.status != .inProgress && summary.status != .pending { return false }
                case .pinned:
                    if !summary.isPinned { return false }
                case .done:
                    if summary.status != .done { return false }
                }
                let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if !q.isEmpty {
                    let matchesTitle = summary.title.lowercased().contains(q)
                    let matchesProject = summary.projectSlug.lowercased().contains(q)
                    let matchesSubtitle = summary.statusSubtitle.lowercased().contains(q)
                    let matchesBranch = summary.branchName.lowercased().contains(q)
                    let matchesPreview = (summary.lastMessagePreview ?? "").lowercased().contains(q)
                    return matchesTitle || matchesProject || matchesSubtitle || matchesBranch || matchesPreview
                }
                return true
            }
            .sorted { lhs, rhs in
                switch displayOptions.sortBy {
                case .title:
                    let cmp = lhs.title.localizedCaseInsensitiveCompare(rhs.title)
                    return displayOptions.newestFirst ? (cmp == .orderedAscending) : (cmp == .orderedDescending)
                case .lastUpdated, .dateCreated:
                    return displayOptions.newestFirst ? (lhs.updatedAt > rhs.updatedAt) : (lhs.updatedAt < rhs.updatedAt)
                }
            }
    }

    public var pinnedSummaries: [CascadeSummary] {
        filteredSummaries.filter { $0.isPinned }
    }

    public var unpinnedSummaries: [CascadeSummary] {
        filteredSummaries.filter { !$0.isPinned }
    }

    public func unpinnedSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        unpinnedSummaries.filter { $0.projectSlug == projectSlug }
    }

    public func activeSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        summaries.filter { $0.projectSlug == projectSlug && !$0.isArchived }
    }

    public func archivedSummaries(forProject projectSlug: String) -> [CascadeSummary] {
        summaries.filter { $0.projectSlug == projectSlug && $0.isArchived }
    }

    public func totalConversationCount(forProject projectSlug: String) -> Int {
        summaries.filter { $0.projectSlug == projectSlug }.count
    }

    public func automations(forProject projectSlug: String) -> [AutomationItem] {
        automations.filter { $0.projectSlug == projectSlug }
    }

    public var filteredGitHubRepos: [GitHubRepoItem] {
        let q = newProjectDraft.repoSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return availableGitHubRepos }
        return availableGitHubRepos.filter {
            $0.fullName.lowercased().contains(q) || $0.visibilityLabel.lowercased().contains(q)
        }
    }

    // MARK: - Computed Properties for Automations & Context (`UE06`, `UE08`)

    public var scheduledAutomations: [AutomationItem] {
        automations.filter { $0.section == .scheduled }
    }

    public var alwaysOnAutomations: [AutomationItem] {
        automations.filter { $0.section == .alwaysOn }
    }

    public var pausedAutomations: [AutomationItem] {
        automations.filter { $0.section == .paused }
    }

    public var filteredContextCandidates: [ContextCandidateItem] {
        let q = contextSearchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return contextCandidates.filter { item in
            if let cat = selectedContextCategoryFilter, item.category != cat {
                return false
            }
            if !q.isEmpty {
                return item.title.lowercased().contains(q) || item.subtitle.lowercased().contains(q)
            }
            return true
        }
    }

    public var selectedContextCount: Int {
        contextCandidates.filter { $0.isSelected }.count
    }

    // MARK: - Computed Properties for Active Chat, Question, Plan & Diff (`UE07`, `UE10`, `UE11`, `UE12`)

    internal static func resolveSummary(
        for cascadeId: String,
        in summaries: [CascadeSummary]
    ) -> CascadeSummary? {
        guard !cascadeId.isEmpty else { return nil }
        return summaries.first(where: { $0.cascadeId == cascadeId })
            ?? summaries.first(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId) })
    }

    internal func refreshCachedActiveSummary() {
        let resolved = Self.resolveSummary(for: activeCascadeId, in: summaries)
        if cachedActiveSummary != resolved {
            cachedActiveSummary = resolved
        }
    }

    public var activeSummary: CascadeSummary? {
        cachedActiveSummary
    }

    public var contextMenuTargetSummary: CascadeSummary? {
        summaries.first(where: { $0.cascadeId == contextMenuTargetCascadeId }) ?? summaries.first
    }

    public var activeSteps: [CascadeStep] {
        get { stepsByCascadeId[activeCascadeId] ?? [] }
        set { stepsByCascadeId[activeCascadeId] = newValue }
    }

    public var displayItems: [CascadeDisplayItem] {
        let cid = activeCascadeId
        _ = displayItemsRevisionByCascadeId[cid]
        if let cached = displayItemsCacheByCascadeId[cid] {
            return cached
        }
        let steps = stepsByCascadeId[cid] ?? []
        guard !steps.isEmpty else { return [] }
        if !isVerificationMode && steps.count > 40 {
            if activeDisplayProjectionTasks[cid] == nil {
                scheduleOffMainChatProjection(
                    cascadeId: cid,
                    steps: steps,
                    includeEmbedHarvest: true,
                    applyStepsToStore: false
                )
            }
            return []
        }
        let built = CascadeDisplayItem.buildDisplayItems(from: CascadeStep.canonicalizeSteps(steps))
        displayItemsCacheByCascadeId[cid] = built
        return built
    }

    public var activeTaskBoundary: TaskBoundaryPayload? {
        activeSteps.last(where: { $0.type == .taskBoundary })?.taskBoundary
    }

    public func syncSubagentWaitingStepsFromSummaries(_ updatedSummaries: [CascadeSummary]) {
        guard !updatedSummaries.isEmpty else { return }
        var next = pendingSubagentWaitingStepsByCascadeId
        var changed = false
        for summary in updatedSummaries where !summary.cascadeId.isEmpty {
            let cid = summary.cascadeId
            let mainKeys = Set((stepsByCascadeId[cid] ?? []).filter(\.isWaitingForUser).map(\.waitingInteractionKey))
            var deduped: [CascadeStep] = []
            var seenKeys = Set<String>()
            for ws in summary.pendingWaitingSteps where ws.isWaitingForUser {
                guard ws.isSubagentWaitingStep || !mainKeys.contains(ws.waitingInteractionKey) else { continue }
                if seenKeys.insert(ws.waitingInteractionKey).inserted {
                    deduped.append(ws)
                }
            }
            let existing = next[cid] ?? []
            if !deduped.isEmpty {
                if existing != deduped {
                    next[cid] = deduped
                    changed = true
                }
            } else if !existing.isEmpty && summary.status != .waiting && summary.status != .blocked {
                next.removeValue(forKey: cid)
                changed = true
            }
        }
        if changed {
            pendingSubagentWaitingStepsByCascadeId = next
        }
    }

    public func pendingSubagentWaitingSteps(for cascadeId: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        let mainKeys = Set((stepsByCascadeId[cascadeId] ?? []).filter(\.isWaitingForUser).map(\.waitingInteractionKey))
        var out: [CascadeStep] = []
        var seen = Set<String>()
        let fromMap = pendingSubagentWaitingStepsByCascadeId[cascadeId] ?? []
        let fromSummary: [CascadeStep]
        if cascadeId == activeCascadeId {
            fromSummary = cachedActiveSummary?.pendingWaitingSteps ?? []
        } else {
            fromSummary = summaries.first(where: {
                $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
            })?.pendingWaitingSteps ?? []
        }
        for ws in (fromMap + fromSummary) where ws.isWaitingForUser {
            guard ws.isSubagentWaitingStep || !mainKeys.contains(ws.waitingInteractionKey) else { continue }
            if seen.insert(ws.waitingInteractionKey).inserted {
                out.append(ws)
            }
        }
        return out
    }

    public var activeSubagentWaitingSteps: [CascadeStep] {
        pendingSubagentWaitingSteps(for: activeCascadeId)
    }

    public func pendingWaitingSteps(for cascadeId: String) -> [CascadeStep] {
        var out: [CascadeStep] = []
        var seen = Set<String>()
        let ignoredOptimisticIndices = unconfirmedOptimisticStepIndices(for: cascadeId)
        for step in CascadeStep.activeMainWaitingSteps(
            in: stepsByCascadeId[cascadeId] ?? [],
            ignoringStepIndices: ignoredOptimisticIndices
        ) {
            if seen.insert(step.waitingInteractionKey).inserted {
                out.append(step)
            }
        }
        for step in pendingSubagentWaitingSteps(for: cascadeId) {
            if seen.insert(step.waitingInteractionKey).inserted {
                out.append(step)
            }
        }
        return out
    }

    public var pendingWaitingStep: CascadeStep? {
        pendingWaitingSteps(for: activeCascadeId).last
    }

    public func waitingStep(at stepIndex: Int?) -> CascadeStep? {
        if let stepIndex {
            if let matched = activeSteps.first(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) {
                return matched
            }
            if let matchedSub = activeSubagentWaitingSteps.first(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) {
                return matchedSub
            }
        }
        return pendingWaitingStep
    }

    public var isCascadeStreaming: Bool {
        let hasQueuedOutbox = activeSteps.contains(where: \.isQueuedInOutbox)
        let terminalTurnStatus = CascadeStep.latestTurnTerminalStatus(in: activeSteps)
        if terminalTurnStatus == .error || terminalTurnStatus == .cancelled {
            return false
        }
        if let summary = activeSummary {
            if summary.status == .error || summary.status == .cancelled || summary.status == .waiting || summary.status == .blocked {
                return false
            }
        }
        let now = Date()
        let withinOptimistic = (optimisticActiveUntilByCascadeId[activeCascadeId].map { $0 > now } ?? false)
            && !activeSteps.isEmpty
            && !hasQueuedOutbox
            && lastFailedSendByCascadeId[activeCascadeId] == nil
            && !CascadeStep.hasTerminalTurnOutcome(in: activeSteps)
        let summarySettledIdle = activeSummary?.status == .done || activeSummary?.status == .unspecified
        let hasActiveTrailing: Bool = {
            if summarySettledIdle && !withinOptimistic {
                return CascadeStep.hasFreshActiveTrailingStep(in: activeSteps, now: now)
            }
            return CascadeStep.hasActiveTrailingStep(in: activeSteps)
        }()
        if hasActiveTrailing {
            return true
        }
        if let summary = activeSummary {
            if summary.status == .pending {
                if !isSummaryHostOnline(summary)
                    || activeSteps.isEmpty
                    || hasQueuedOutbox {
                    return false
                }
                return true
            }
            if summary.status == .inProgress {
                if hasPairedBackend && !isSummaryHostOnline(summary) {
                    return false
                }
                return !activeSteps.isEmpty && !hasQueuedOutbox
            }
        }
        return withinOptimistic
    }

    /// `true` when the active conversation is actively running model/tool execution (and NOT paused
    /// at a waiting approval/question gate), so mid-turn Steer vs Queue composer controls apply.
    public var isMidTurnStreamingForComposer: Bool {
        isCascadeStreaming && pendingWaitingStep == nil
    }

    public var currentQuestionStep: StructuredQuestionStepItem? {
        guard questionSteps.indices.contains(activeQuestionStepIndex) else { return questionSteps.first }
        return questionSteps[activeQuestionStepIndex]
    }

    public var currentDiffFile: FilePatchDiff? {
        guard !activeTurnDiffs.isEmpty else { return nil }
        let clamped = min(max(0, selectedDiffFileIndex), activeTurnDiffs.count - 1)
        return activeTurnDiffs[clamped]
    }

    public var selectedDiffFilePath: String {
        get {
            currentDiffFile?.filePath
                ?? pendingSelectedDiffFilePath
                ?? (isVerificationMode ? "middleware/ratelimit.go" : "")
        }
        set {
            pendingSelectedDiffFilePath = newValue.isEmpty ? nil : newValue
            if let idx = activeTurnDiffs.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, newValue) }) {
                selectedDiffFileIndex = idx
            }
        }
    }

    public var totalDiffAdditions: Int {
        let sum = activeTurnDiffs.reduce(0) { $0 + $1.additions }
        if sum > 0 { return sum }
        let stepSum = activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.additions }
        if stepSum > 0 { return stepSum }
        if isLiveBackendConnected {
            return activeSummary?.totalAdditions ?? 0
        }
        return activeSummary?.totalAdditions ?? 128
    }

    public var totalDiffDeletions: Int {
        let sum = activeTurnDiffs.reduce(0) { $0 + $1.deletions }
        if sum > 0 { return sum }
        let stepSum = activeSteps.compactMap(\.codeAction).reduce(0) { $0 + $1.deletions }
        if stepSum > 0 { return stepSum }
        if isLiveBackendConnected {
            return activeSummary?.totalDeletions ?? 0
        }
        return activeSummary?.totalDeletions ?? 14
    }

    // MARK: - Composer Suggestions (`UE07`)

    /// Custom workspace/global/plugin skills eligible for the `/` slash command menu.
    /// In live paired mode, suppresses offline ESDD fixture skills until real host skills are hydrated.
    public var effectiveCustomSkillsForSlashMenu: [SkillSummary] {
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) && !hasLiveCustomizationsCatalog {
            return []
        }
        return customizations.skills
    }

    public var activeSlashCommandSuggestions: [SlashCommandItem] {
        guard !isSlashPopupDismissedManually else { return [] }
        return filteredSlashCommands(for: composerDraftText)
    }

    public var activeFileMentionSuggestions: [String] {
        guard let lastWord = composerDraftText.split(separator: " ").last,
              lastWord.hasPrefix("@") else {
            return []
        }
        let query = String(lastWord.dropFirst()).lowercased()
        let files = currentWorkspace?.indexedFiles ?? [
            "internal/middleware/ratelimit.go",
            "internal/router/transfers.go",
            "internal/settlement/batch.go",
            "internal/settlement/settlement_test.go",
            "load/transfers.txt"
        ]
        if query.isEmpty { return Array(files.prefix(5)) }
        return files.filter { $0.lowercased().contains(query) }
    }

    public var canSendCurrentDraft: Bool {
        if pendingDraftConversation != nil && activeCascadeId.isEmpty && !isPendingDraftTargetHostOnline {
            return false
        }
        return !composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || !composerAttachments.isEmpty
            || !(composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }


    // MARK: - Navigation & Display Options Actions (`UE01`, `UE02`)

    /// Lightweight, throttled Cloud Relay `ListInstances` refresh for UI entry points
    /// (sidebar open, `.inactive` -> `.active` foreground return, host switcher) so peer online/offline
    /// states stay fresh without issuing duplicate probes during rapid navigation.
    public func refreshAvailableRelayHostsIfStale(
        minIntervalSeconds: TimeInterval = 5.0,
        verifyEndToEnd: Bool = false
    ) async {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard hasPairedBackend, !isConnectingToBackend, !isSwitchingHost, !isRefreshingRelayHosts else { return }
        guard activeHost.channel == .cloudRelay, (kmpEngine != nil || rpcClient != nil) else { return }
        if Date().timeIntervalSince(lastRelayTopologyProbeAt) < minIntervalSeconds {
            return
        }
        await refreshAvailableRelayHosts(verifyEndToEnd: verifyEndToEnd)
    }

    /// Refreshes the Cloud Relay host roster (`AVAILABLE HOSTS`) and optionally probes every reported-online
    /// instance end-to-end via `GetWorkspaceInfos` (`allowCrossHostFailover: false`) so stale/zombie Relay entries
    /// (such as a Mac that recently closed or slept) are truthfully marked Offline.
    public func refreshAvailableRelayHosts(verifyEndToEnd: Bool = true) async {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return }
        guard activeHost.channel == .cloudRelay, (kmpEngine != nil || rpcClient != nil) else { return }
        guard !isRefreshingRelayHosts else { return }

        isRefreshingRelayHosts = true
        defer { isRefreshingRelayHosts = false }

        let generation = hostSwitchGeneration
        let allowCrossHostFallback = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
        let wasOfflineBeforeProbe = !isLiveBackendConnected || !activeHost.isOnline
        let wasActiveChatHostOnline = isSummaryHostOnline(activeSummary)
        do {
            let shouldDeferSoftOffline = !verifyEndToEnd
                && !wasOfflineBeforeProbe
                && activeHost.channel == .cloudRelay
                && isDeviceNetworkReachable
            var probe: HostReachabilityProbeResult
            if let kmpEngine {
                probe = try await kmpEngine.probeHostReachability(
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: verifyEndToEnd,
                    deferOfflineTransition: shouldDeferSoftOffline
                )
            } else if let client = rpcClient {
                probe = try await client.probeHostReachability(
                    timeoutInterval: 10.0,
                    allowCrossHostFallback: allowCrossHostFallback,
                    verifyEndToEnd: verifyEndToEnd
                )
            } else {
                return
            }
            if !probe.isSelectedHostOnline && shouldDeferSoftOffline {
                recordConnectionDiagnostic(
                    code: "soft-offline-pending",
                    detail: "Passive host refresh reported offline; rechecking before UI flip"
                )
                let confirmDelay = softOfflineConfirmDelaySeconds
                if confirmDelay > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(confirmDelay * 1_000_000_000))
                }
                guard !Task.isCancelled,
                      generation == hostSwitchGeneration,
                      !isNetworkingSuspended,
                      isDeviceNetworkReachable else {
                    return
                }
                if let kmpEngine {
                    probe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: false,
                        deferOfflineTransition: false
                    )
                } else if let client = rpcClient {
                    probe = try await client.probeHostReachability(
                        timeoutInterval: 10.0,
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: false
                    )
                }
                if probe.isSelectedHostOnline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-absorbed",
                        detail: "Transient passive host refresh DISCONNECTED blip absorbed on recheck"
                    )
                }
            }
            if generation != hostSwitchGeneration {
                if !probe.availableRelayInstances.isEmpty {
                    syncRelayInstancesToHosts(
                        probe.availableRelayInstances,
                        latencyMs: probe.latencyMs,
                        preferredActiveInstance: nil
                    )
                }
                return
            }
            let currentAllowCrossHost = (selectedHostScope == .allHosts || selectedHostScope == .antigravityCloud)
            applyRelayProbeMetadata(probe, allowCrossHostFallback: currentAllowCrossHost)
            let isActiveChatHostOnlineNow = isSummaryHostOnline(activeSummary)
            if probe.isSelectedHostOnline && activeHost.isOnline {
                consecutiveSyncFailures = 0
                if wasOfflineBeforeProbe {
                    markBackendReconnected(forceReconnectedActions: true)
                } else if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                    if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                        if lastFailedSendByCascadeId[cid] == nil {
                            stepLoadErrorText = nil
                        }
                        syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
                    }
                    flushNextQueuedMessageIfIdle()
                }
            } else {
                let hasReachablePeers = probe.availableRelayInstances.contains(where: \.status.isReachable)
                markBackendOffline(
                    error: AntigravityRPCError.httpError(
                        statusCode: 503,
                        body: "\(activeHost.hostname) is offline"
                    ),
                    preservePeerOnlineStates: hasReachablePeers,
                    preserveCloudOnline: probe.isCloudReachable
                )
                if !wasActiveChatHostOnline && isActiveChatHostOnlineNow {
                    if case .cascadeChat(let cid) = activeRoute, !cid.isEmpty {
                        if lastFailedSendByCascadeId[cid] == nil {
                            stepLoadErrorText = nil
                        }
                        syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
                    }
                    flushNextQueuedMessageIfIdle()
                }
            }
            let localHostsSnapshot = pairedLocalHosts
            if !localHostsSnapshot.isEmpty {
                await projectionStore.saveKnownHosts(localHostsSnapshot)
            }
        } catch {
            guard generation == hostSwitchGeneration else { return }
            if Self.isBackendOfflineError(error) {
                let isDefiniteOffline: Bool = {
                    if case AntigravityRPCError.unauthorized = error { return true }
                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) { return true }
                    if case AntigravityRPCError.httpError(let code, let body) = error,
                       code == 503 && body.lowercased().contains("no reachable") {
                        return true
                    }
                    return false
                }()
                let shouldMarkOffline: Bool
                if isDefiniteOffline || wasOfflineBeforeProbe || activeHost.channel != .cloudRelay {
                    shouldMarkOffline = true
                } else {
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: error
                    )
                    shouldMarkOffline = consecutiveSyncFailures >= threshold
                }
                if shouldMarkOffline {
                    if kmpEngine == nil, let client = rpcClient {
                        let latestInstances = await client.currentCachedRelayInstances()
                        if !latestInstances.isEmpty {
                            let downgraded = latestInstances.map { $0.withStatus(.disconnected) }
                            syncRelayInstancesToHosts(downgraded, latencyMs: nil)
                        }
                    }
                    markBackendOffline(error: error)
                }
            }
        }
    }

    @discardableResult
    internal func ensureInFlightHostRefreshTask(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool = false
    ) -> Task<Bool, Never> {
        let key = scope.id
        if let existingTask = inFlightHostRefreshTasks[key] {
            return existingTask
        }

        refreshingHostScopeKeys.insert(key)
        let task = Task<Bool, Never> { [weak self] in
            guard let self else { return false }
            let ok = await self.executeScopedHostRefresh(scope, forceFullSync: forceFullSync)
            self.inFlightHostRefreshTasks.removeValue(forKey: key)
            self.refreshingHostScopeKeys.remove(key)
            return ok
        }
        inFlightHostRefreshTasks[key] = task
        return task
    }

    /// Triggers a scoped conversation & workspace refresh for `scope`, coalescing concurrent requests targeting
    /// the exact same device/scope (`scope.id`) into a single in-flight network request while allowing independent
    /// devices to finish cleanly without cancelling each other or overwriting offline hosts' cached projections.
    @discardableResult
    public func refreshConversationsForHostScope(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool = false
    ) async -> Bool {
        let task = ensureInFlightHostRefreshTask(scope, forceFullSync: forceFullSync)
        return await task.value
    }

    /// Refreshes the sidebar conversation list on drawer open when the previous sync was incomplete,
    /// no conversations are loaded yet, or the last complete sync is older than `minIntervalSeconds`.
    @discardableResult
    public func refreshConversationsForDrawerIfNeeded(
        minIntervalSeconds: TimeInterval = 8.0
    ) async -> Bool {
        guard !isVerificationMode, !isNetworkingSuspended, isDeviceNetworkReachable else { return false }
        guard hasPairedBackend, !isConnectingToBackend, !isSwitchingHost, !isRefreshingSummaries, !isRefreshingSelectedHost else {
            return false
        }
        guard hostRefreshExecutorOverrideForTesting != nil || kmpEngine != nil || rpcClient != nil else { return false }
        let isStale = Date().timeIntervalSince(lastFullSyncAt) >= minIntervalSeconds
        if !hasIncompleteSummarySync && !summaries.isEmpty && !isStale {
            return false
        }
        return await refreshConversationsForHostScope(
            selectedHostScope,
            forceFullSync: hasIncompleteSummarySync || summaries.isEmpty
        )
    }

    internal func executeScopedHostRefresh(
        _ scope: AgentsHostFilterScope,
        forceFullSync: Bool
    ) async -> Bool {
        guard !isNetworkingSuspended else { return false }
        guard hostRefreshExecutorOverrideForTesting != nil || isDeviceNetworkReachable else { return false }

        do {
            let result: ScopedWorkspaceSyncResult
            if let override = hostRefreshExecutorOverrideForTesting {
                result = try await override(scope)
            } else if let kmpEngine {
                let kmpSync = try await kmpEngine.refreshWorkspacesAndSummaries(
                    hostScope: scope,
                    skipRelayListRefresh: false
                )
                let succeededUuids = Set(kmpSync.succeededInstanceUuids)
                let authoritativeUuids = Set(kmpSync.effectiveAuthoritativeSummaryInstanceUuids)
                let authoritativeWorkspaceUuids = Set(kmpSync.effectiveAuthoritativeWorkspaceInstanceUuids)
                var refreshedNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { succeededUuids.contains($0.uuid) }
                        .map(\.name)
                )
                var authoritativeNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { authoritativeUuids.contains($0.uuid) }
                        .map(\.name)
                )
                var authoritativeWorkspaceNames = Set(
                    kmpSync.availableRelayInstances
                        .filter { authoritativeWorkspaceUuids.contains($0.uuid) }
                        .map(\.name)
                )
                if case .localHost(let targetId, let targetName) = scope {
                    if succeededUuids.contains(targetId) {
                        refreshedNames.insert(targetName)
                    }
                    if authoritativeUuids.contains(targetId) {
                        authoritativeNames.insert(targetName)
                    }
                    if authoritativeWorkspaceUuids.contains(targetId) {
                        authoritativeWorkspaceNames.insert(targetName)
                    }
                }
                let targetReachable: Bool = {
                    switch scope {
                    case .localHost:
                        return !succeededUuids.isEmpty
                    case .antigravityCloud:
                        return kmpSync.cloudSucceeded || !kmpSync.cloudProjects.isEmpty
                    case .allHosts:
                        return (activeHost.channel != .cloudRelay)
                            || !succeededUuids.isEmpty
                            || kmpSync.cloudSucceeded
                    }
                }()
                let normalizedWorkspaces: [WorkspaceInfo] = kmpSync.workspaces.map { ws in
                    guard !ws.isCloud else { return ws }
                    if ws.originInstanceUuid?.isEmpty == false { return ws }
                    if case .localHost(let targetId, let targetName) = scope {
                        return WorkspaceInfo(
                            workspaceUri: ws.workspaceUri,
                            displayName: ws.displayName,
                            activeBranch: ws.activeBranch,
                            worktrees: ws.worktrees,
                            activeCascadeCount: ws.activeCascadeCount,
                            indexedFiles: ws.indexedFiles,
                            isCloud: false,
                            originInstanceUuid: targetId,
                            originHostName: (ws.originHostName?.isEmpty == false) ? ws.originHostName : targetName
                        )
                    }
                    return ws
                }
                result = ScopedWorkspaceSyncResult(
                    workspaces: normalizedWorkspaces,
                    summaries: kmpSync.summaries,
                    cloudProjects: kmpSync.cloudProjects,
                    cloudWarmingUp: kmpSync.cloudWarmingUp,
                    relayInstances: kmpSync.availableRelayInstances,
                    refreshedLocalHostUuids: succeededUuids,
                    refreshedLocalHostNames: refreshedNames,
                    refreshedCloud: kmpSync.cloudSucceeded,
                    targetReachable: targetReachable,
                    latencyMs: kmpSync.latencyMs,
                    hasMoreCloudPages: kmpSync.hasMoreCloudPages,
                    authoritativeSummaryLocalHostUuids: authoritativeUuids,
                    authoritativeSummaryLocalHostNames: authoritativeNames,
                    authoritativeWorkspaceLocalHostUuids: authoritativeWorkspaceUuids,
                    authoritativeWorkspaceLocalHostNames: authoritativeWorkspaceNames
                )
            } else {
                guard let client = rpcClient else { return false }
                let isRelay = (activeHost.channel == .cloudRelay)
                let syncTimeout: TimeInterval = isRelay ? 14.0 : 4.0
                result = try await client.fetchScopedWorkspacesAndSummaries(
                    target: scope,
                    timeoutInterval: syncTimeout,
                    lightweightPoll: !forceFullSync && isRelay && isSummaryStreamHealthy,
                    skipRelayListRefresh: false
                )
            }

            guard !isNetworkingSuspended else { return false }
            await applyScopedHostRefreshResult(result, for: scope)
            return result.targetReachable
        } catch {
            if Self.isBackendOfflineError(error) {
                if case .localHost(let id, let name) = scope {
                    let isUnauthorized: Bool = {
                        if case AntigravityRPCError.unauthorized = error { return true }
                        return false
                    }()
                    let isDefinite = isUnauthorized || ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)
                    let shouldMarkOffline: Bool
                    if activeHost.channel != .cloudRelay || isDefinite || !isLocalHostOnline(instanceId: id, hostname: name) {
                        shouldMarkOffline = true
                    } else {
                        consecutiveSyncFailures += 1
                        let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                            channel: activeHost.channel,
                            error: error
                        )
                        shouldMarkOffline = consecutiveSyncFailures >= threshold
                    }
                    if shouldMarkOffline {
                        if let idx = hosts.firstIndex(where: { $0.instanceId == id || $0.hostname == name }) {
                            hosts[idx].isOnline = false
                        }
                        if activeHost.instanceId == id || activeHost.hostname == name {
                            activeHost.isOnline = false
                            isLiveBackendConnected = false
                            connectionStatusText = "Offline · \(activeHost.hostname)"
                            connectionErrorText = "\(name) is currently offline."
                        }
                    }
                }
            }
            return false
        }
    }

    internal func applyScopedHostRefreshResult(
        _ result: ScopedWorkspaceSyncResult,
        for scope: AgentsHostFilterScope
    ) async {
        if !result.relayInstances.isEmpty {
            syncRelayInstancesToHosts(
                result.relayInstances,
                latencyMs: result.latencyMs > 0 ? result.latencyMs : lastPingLatencyMs
            )
        }
        if result.latencyMs > 0 {
            lastPingLatencyMs = result.latencyMs
        }
        cloudAgentWarmingUp = result.cloudWarmingUp

        if case .localHost(let targetId, let targetName) = scope, !result.targetReachable {
            let listReportsReachable: Bool = {
                if !result.relayInstances.isEmpty {
                    return result.relayInstances.contains { inst in
                        (inst.uuid == targetId || inst.name == targetName) && inst.status.isReachable
                    }
                }
                return availableRelayInstances.contains { inst in
                    (inst.uuid == targetId || inst.name == targetName) && inst.status.isReachable
                }
            }()
            if activeHost.channel == .cloudRelay && listReportsReachable {
                consecutiveSyncFailures += 1
                let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: AntigravityRPCError.httpError(
                        statusCode: 504,
                        body: "\(targetName) sync timed out"
                    )
                )
                if consecutiveSyncFailures < threshold {
                    return
                }
            }
            if let idx = hosts.firstIndex(where: { $0.instanceId == targetId || $0.hostname == targetName }) {
                hosts[idx].isOnline = false
            }
            if let rIdx = availableRelayInstances.firstIndex(where: { $0.uuid == targetId || $0.name == targetName }) {
                availableRelayInstances[rIdx] = availableRelayInstances[rIdx].withStatus(.disconnected)
            }
            if activeHost.instanceId == targetId || activeHost.hostname == targetName {
                var offlineActive = activeHost
                offlineActive.isOnline = false
                activeHost = offlineActive
                isLiveBackendConnected = false
                connectionStatusText = "Offline · \(activeHost.hostname)"
                connectionErrorText = "\(targetName) is currently offline."
                let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                    attempt: reconnectAttemptCount,
                    isLowPowerMode: isLowPowerModeEnabled
                )
                connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
            }
            return
        }

        consecutiveSyncFailures = 0
        lastBackendActivityAt = Date()

        var replacedLocalUuids = result.refreshedLocalHostUuids
        var replacedLocalHostNames = result.refreshedLocalHostNames
        if case .localHost(let targetId, let targetName) = scope, result.targetReachable {
            replacedLocalUuids.insert(targetId)
            replacedLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where replacedLocalUuids.contains(inst.uuid) {
            replacedLocalHostNames.insert(inst.name)
        }
        for h in hosts where replacedLocalUuids.contains(h.instanceId) {
            replacedLocalHostNames.insert(h.hostname)
        }

        func isReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
            if let uuid = originUuid, !uuid.isEmpty {
                return replacedLocalUuids.contains(uuid)
            }
            if let host = originHostName, !host.isEmpty {
                return replacedLocalHostNames.contains(host)
            }
            return replacedLocalUuids.contains(activeHost.instanceId)
        }

        var authoritativeLocalUuids = result.effectiveAuthoritativeSummaryLocalHostUuids
        var authoritativeLocalHostNames = result.effectiveAuthoritativeSummaryLocalHostNames
        if case .localHost(let targetId, let targetName) = scope,
           !authoritativeLocalUuids.isEmpty {
            authoritativeLocalUuids.insert(targetId)
            authoritativeLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where authoritativeLocalUuids.contains(inst.uuid) {
            authoritativeLocalHostNames.insert(inst.name)
        }
        for h in hosts where authoritativeLocalUuids.contains(h.instanceId) {
            authoritativeLocalHostNames.insert(h.hostname)
        }

        func isAuthoritativeReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
            if let uuid = originUuid, !uuid.isEmpty {
                return authoritativeLocalUuids.contains(uuid)
            }
            if let host = originHostName, !host.isEmpty {
                return authoritativeLocalHostNames.contains(host)
            }
            return authoritativeLocalUuids.contains(activeHost.instanceId)
        }

        var authoritativeWorkspaceLocalUuids = result.effectiveAuthoritativeWorkspaceLocalHostUuids
        var authoritativeWorkspaceLocalHostNames = result.effectiveAuthoritativeWorkspaceLocalHostNames
        if case .localHost(let targetId, let targetName) = scope,
           !authoritativeWorkspaceLocalUuids.isEmpty {
            authoritativeWorkspaceLocalUuids.insert(targetId)
            authoritativeWorkspaceLocalHostNames.insert(targetName)
        }
        for inst in result.relayInstances where authoritativeWorkspaceLocalUuids.contains(inst.uuid) {
            authoritativeWorkspaceLocalHostNames.insert(inst.name)
        }
        for h in hosts where authoritativeWorkspaceLocalUuids.contains(h.instanceId) {
            authoritativeWorkspaceLocalHostNames.insert(h.hostname)
        }

        func isAuthoritativeWorkspaceReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
            if let uuid = originUuid, !uuid.isEmpty {
                return authoritativeWorkspaceLocalUuids.contains(uuid)
            }
            if let host = originHostName, !host.isEmpty {
                return authoritativeWorkspaceLocalHostNames.contains(host)
            }
            return authoritativeWorkspaceLocalUuids.contains(activeHost.instanceId)
        }

        let isRelayChannel = activeHost.channel == .cloudRelay
        let missingLocalSummaries: Bool = {
            guard isRelayChannel else { return false }
            switch scope {
            case .antigravityCloud:
                return false
            case .localHost(let targetId, _):
                return result.targetReachable && !authoritativeLocalUuids.contains(targetId)
            case .allHosts:
                let reachableRelays = result.relayInstances.isEmpty ? availableRelayInstances : result.relayInstances
                return replacedLocalUuids.contains(where: { !authoritativeLocalUuids.contains($0) })
                    || reachableRelays.contains(where: { $0.status.isReachable && !authoritativeLocalUuids.contains($0.uuid) })
            }
        }()
        let missingCloudSummaries = isRelayChannel
            && (scope == .allHosts || scope == .antigravityCloud)
            && !result.refreshedCloud
            && !result.cloudWarmingUp
        hasIncompleteSummarySync = missingLocalSummaries || missingCloudSummaries
        if !hasIncompleteSummarySync {
            lastFullSyncAt = Date()
        }

        let incomingWsKeys = Set(result.workspaces.map { ws in
            "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri)"
        })
        var keptWorkspaces = workspaces.filter { ws in
            let key = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri)"
            if incomingWsKeys.contains(key) { return false }
            if ws.isCloud {
                return !result.refreshedCloud
            }
            return !isAuthoritativeWorkspaceReplacedLocal(originUuid: ws.originInstanceUuid, originHostName: ws.originHostName)
        }
        keptWorkspaces.append(contentsOf: result.workspaces)

        // Ensure untouched local hosts' 0-conversation projects stay represented in `workspaces` across reconciliation
        let keptWsKeySet = Set(keptWorkspaces.map { ws in
            "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? ws.originHostName ?? "local"))|\(ws.workspaceUri.lowercased())"
        })
        for existingProj in projects where existingProj.runtime != .cloud
            && !existingProj.isNoProject
            && !existingProj.workspaceUri.isEmpty
            && !Self.esddFixtureProjectIds.contains(existingProj.id) {
            guard !isAuthoritativeWorkspaceReplacedLocal(
                originUuid: existingProj.originInstanceUuid,
                originHostName: existingProj.hostName
            ) else { continue }
            let key = "\(existingProj.originInstanceUuid ?? existingProj.hostName)|\(existingProj.workspaceUri.lowercased())"
            if !keptWsKeySet.contains(key) {
                keptWorkspaces.append(
                    WorkspaceInfo(
                        workspaceUri: existingProj.workspaceUri,
                        displayName: existingProj.name,
                        activeBranch: existingProj.activeBranch,
                        worktrees: existingProj.worktrees,
                        isCloud: false,
                        originInstanceUuid: existingProj.originInstanceUuid,
                        originHostName: existingProj.hostName
                    )
                )
            }
        }
        if keptWorkspaces != workspaces {
            workspaces = keptWorkspaces
        }

        let existingById = Dictionary(
            summaries.map { ($0.cascadeId, $0) },
            uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
        )
        let now = Date()
        var shouldResyncActiveCascade = false
        var matchedExistingIds = Set<String>()

        var mergedList: [CascadeSummary] = result.summaries.map { remote in
            var copy = remote
            let matchedExisting = existingById[remote.cascadeId]
                ?? (remote.isCloud
                    ? summaries.first(where: {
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
                let hasNewActivity = remote.stepCount > existing.stepCount
                    || remote.updatedAt.timeIntervalSince(existing.updatedAt) > 0.5
                if existing.hasResolvedTitle && !copy.hasResolvedTitle {
                    copy.title = existing.title
                    copy.hasResolvedTitle = true
                } else if copy.hasResolvedTitle {
                    hydratingCascadeIds.remove(copy.cascadeId)
                    settledEmptyTitleCascadeIds.remove(copy.cascadeId)
                }
                let existingWasMisclassifiedLocal = Self.isMisclassifiedLocalSummary(existing, comparedTo: remote)
                if existing.isCloud && !copy.isCloud && !existingWasMisclassifiedLocal {
                    copy.isCloud = true
                    copy.originHostName = "Antigravity"
                }
                copy.isPinned = resolveMergedPinState(
                    cascadeId: copy.cascadeId,
                    existingPinned: existing.isPinned,
                    incoming: remote,
                    now: now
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
                copy.totalSteps = max(1, copy.stepCount)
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
                if let optimisticExpiry = optimisticActiveUntilByCascadeId[copy.cascadeId],
                   optimisticExpiry > now,
                   copy.status != .waiting && copy.status != .blocked && copy.status != .error {
                    copy.status = .inProgress
                }
                if hasNewActivity {
                    if activeRoute != .cascadeChat(copy.cascadeId) {
                        copy.isUnread = (copy.status != .inProgress && copy.status != .pending)
                        locallyViewedAtByCascadeId.removeValue(forKey: copy.cascadeId)
                    } else {
                        copy.isUnread = false
                        locallyViewedAtByCascadeId[copy.cascadeId] = now
                    }
                } else if copy.status == .inProgress || copy.status == .pending {
                    copy.isUnread = false
                } else if remote.lastUserViewTime == nil && existing.isUnread {
                    copy.isUnread = true
                }
                if copy.cascadeId == activeCascadeId && (
                    hasNewActivity
                        || remote.status != existing.status
                        || copy.status == .inProgress
                        || copy.status == .pending
                ) {
                    shouldResyncActiveCascade = true
                }
            } else if copy.cascadeId == activeCascadeId {
                shouldResyncActiveCascade = true
            }
            if let viewedAt = locallyViewedAtByCascadeId[copy.cascadeId],
               copy.updatedAt <= viewedAt {
                copy.isUnread = false
            }
            copy.isUnread = resolveMergedUnreadState(
                cascadeId: copy.cascadeId,
                fallbackUnread: copy.isUnread,
                incoming: remote,
                now: now
            )
            if copy.isUnread != remote.isUnread
                || copy.status != remote.status
                || copy.stepCount != remote.stepCount {
                copy.statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: copy.status,
                    stepCount: copy.stepCount,
                    isUnread: copy.isUnread
                )
            }
            return copy
        }

        let remoteIds = Set(mergedList.map(\.cascadeId))
        let oldestReturnedCloudDate = (result.refreshedCloud && result.hasMoreCloudPages)
            ? mergedList.filter(\.isCloud).map(\.updatedAt).min()
            : nil

        // Preserve optimistic iOS sessions (`cas-*`), recently created/migrated/active chats,
        // older paged Cloud conversations beyond page 0, and ALL cached conversations belonging to untouched/offline hosts.
        let scopeRefreshNow = Date()
        for cid in remoteIds.union(matchedExistingIds) {
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
        }
        for existing in summaries where !remoteIds.contains(existing.cascadeId)
            && !matchedExistingIds.contains(existing.cascadeId)
            && !Self.esddFixtureCascadeIds.contains(existing.cascadeId) {
            if shouldPreserveLocalSummaryDuringRefresh(existing, now: scopeRefreshNow) {
                mergedList.insert(existing, at: 0)
            } else if existing.isCloud {
                if !result.refreshedCloud {
                    mergedList.append(existing)
                } else if let oldestReturnedCloudDate, existing.updatedAt <= oldestReturnedCloudDate {
                    mergedList.append(existing)
                }
            } else if !isAuthoritativeReplacedLocal(
                originUuid: existing.originInstanceUuid,
                originHostName: existing.originHostName
            ) {
                mergedList.append(existing)
            }
        }

        mergedList.sort { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }

        let effectiveCloudProjects: [ProjectWorkspace] = result.refreshedCloud
            ? result.cloudProjects.filter { !$0.isNoProject }
            : projects.filter { $0.runtime == .cloud && !$0.isNoProject && $0.cloudProjectId != nil }
        let reconcileDefaultHostName: String = {
            if case .localHost(_, let targetName) = scope, !targetName.isEmpty {
                return targetName
            }
            return activeHost.hostname
        }()
        let reconciledProjects = Self.reconcileLiveProjects(
            workspaces: workspaces,
            summaries: &mergedList,
            existingProjects: projects,
            hostName: reconcileDefaultHostName,
            cloudProjects: effectiveCloudProjects
        )
        if reconciledProjects != projects {
            projects = reconciledProjects
        }
        if mergedList != summaries {
            summaries = mergedList
        }

        reconcileSelectedProjectForCurrentHostScope()

        var activeHostResponded = replacedLocalUuids.contains(activeHost.instanceId)
            || replacedLocalHostNames.contains(activeHost.hostname)
        if !activeHostResponded && scope == .allHosts && activeHost.channel == .cloudRelay,
           let onlinePeerUuid = replacedLocalUuids.first,
           let onlinePeerInst = availableRelayInstances.first(where: { $0.uuid == onlinePeerUuid && $0.status.isReachable }) {
            syncRelayInstancesToHosts(
                availableRelayInstances,
                latencyMs: lastPingLatencyMs,
                preferredActiveInstance: onlinePeerInst,
                persistKeychainIfChanged: false
            )
            activeHostResponded = true
        }
        if activeHostResponded {
            if hasPairedBackend && (!isLiveBackendConnected || !activeHost.isOnline) {
                markBackendReconnected()
            } else if isLiveBackendConnected && activeHost.isOnline {
                connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                let latencySuffix = lastPingLatencyMs.map { " · \($0)ms" } ?? ""
                connectionStatusText = "Connected · \(activeHost.hostname)\(latencySuffix)"
            }
        }

        if shouldResyncActiveCascade && !activeCascadeId.isEmpty {
            syncStepsForCascade(
                activeCascadeId,
                pollUntilIdle: activeRoute == .cascadeChat(activeCascadeId)
            )
        }

        var refreshedHostKeys = Set<String>()
        for uuid in replacedLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
            refreshedHostKeys.insert("host:\(uuid)")
        }
        if refreshedHostKeys.isEmpty {
            for hostName in replacedLocalHostNames where !hostName.isEmpty {
                refreshedHostKeys.insert("host:\(hostName)")
            }
        }
        if result.refreshedCloud {
            refreshedHostKeys.insert("cloud")
            lastCloudActiveSyncAt = Date()
        }
        if !refreshedHostKeys.isEmpty {
            await persistHostProjections(refreshedHostKeys: refreshedHostKeys)
        }
        settledEmptyTitleCascadeIds.removeAll()
        preloadAttemptedAtByCascadeId.removeAll()
        scheduleConversationPreload()
    }

    /// Switches the active host scope (`All Hosts`, `Antigravity Cloud`, or a specific local Mac/PC),
    /// persists the selection, rebinds `activeHost` + `rpcClient` + push streams when a local device is chosen,
    /// and triggers a coalesced scoped refresh so rapid repeated switches to the same host never duplicate RPCs.
    public func selectHostScope(_ scope: AgentsHostFilterScope) {
        let didChangeScope = (selectedHostScope != scope)
        selectedHostScope = scope
        persistSelectedHostScope()

        guard !isVerificationMode, hasPairedBackend || isLiveBackendConnected else {
            if case .localHost(let id, let name) = scope,
               let matched = hosts.first(where: { $0.instanceId == id || $0.hostname == name }) {
                activeHost = matched
            }
            reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: didChangeScope)
            return
        }

        reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: didChangeScope)

        switch scope {
        case .localHost(let id, let name):
            let targetHost: RemoteHostInstance = {
                if let existing = hosts.first(where: { $0.instanceId == id }) {
                    return existing
                }
                if let byName = hosts.first(where: { $0.hostname == name }) {
                    return byName
                }
                let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                if let inst = availableRelayInstances.first(where: { $0.uuid == id || $0.name == name }) {
                    let nextURL = URL(string: "\(originPrefix)/r/\(inst.uuid)") ?? activeHost.endpointURL
                    return RemoteHostInstance(
                        instanceId: inst.uuid,
                        hostname: inst.name,
                        version: inst.version,
                        channel: .cloudRelay,
                        endpointURL: nextURL,
                        isOnline: inst.status.isReachable,
                        latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
                    )
                }
                let fallbackURL = URL(string: "\(originPrefix)/r/\(id)") ?? activeHost.endpointURL
                return RemoteHostInstance(
                    instanceId: id,
                    hostname: name,
                    version: activeHost.version,
                    channel: activeHost.channel,
                    endpointURL: fallbackURL,
                    isOnline: isLocalHostOnline(instanceId: id, hostname: name),
                    latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
                )
            }()
            if rpcClient != nil || kmpEngine != nil || hostRefreshExecutorOverrideForTesting != nil {
                _ = ensureInFlightHostRefreshTask(
                    .localHost(id: targetHost.instanceId, name: targetHost.hostname),
                    forceFullSync: true
                )
            }
            hostSwitchTask?.cancel()
            hostSwitchTask = Task { [weak self] in
                _ = await self?.switchActiveHost(targetHost)
            }

        case .antigravityCloud, .allHosts:
            if rpcClient != nil || kmpEngine != nil || hostRefreshExecutorOverrideForTesting != nil {
                _ = ensureInFlightHostRefreshTask(scope, forceFullSync: true)
            }
            hostSwitchTask?.cancel()
            hostSwitchGeneration &+= 1
            let generation = hostSwitchGeneration
            isSwitchingHost = false
            cancelAllSummaryStreams()
            summaryPollingTask?.cancel()
            summaryPollingTask = nil
            hostSwitchTask = Task { [weak self] in
                guard let self else { return }
                if scope == .antigravityCloud && self.activeHost.channel == .cloudRelay {
                    await self.clearDirectCloudNegativeCacheAndResetClient()
                }
                _ = await self.refreshConversationsForHostScope(scope, forceFullSync: true)
                guard self.hostSwitchGeneration == generation else { return }
                await self.refreshModelCatalog()
                guard self.hostSwitchGeneration == generation else { return }
                if self.selectedTab == .automations {
                    await self.refreshAutomations()
                }
                self.startSummarySubscriptionStream()
            }
        }
    }

    /// Rebinds `activeHost`, `rpcClient`, Keychain target, and live summary streams to `host`
    /// without allowing cross-host failover to silently hijack a different machine if `host` is offline.
    @discardableResult
    public func switchActiveHost(_ host: RemoteHostInstance) async -> Bool {
        let previousChannel = activeHost.channel
        let existingRelayClient = (previousChannel == .cloudRelay) ? rpcClient : nil

        hostSwitchGeneration &+= 1
        let generation = hostSwitchGeneration
        cancelAllSummaryStreams()
        summaryPollingTask?.cancel()
        summaryPollingTask = nil
        stepPollingTask?.cancel()
        stepPollingTask = nil

        let previousScope = selectedHostScope
        selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        persistSelectedHostScope()

        activeHost = host
        if let idx = hosts.firstIndex(where: { $0.instanceId == host.instanceId }) {
            hosts[idx] = host
        } else {
            hosts.insert(host, at: 0)
        }
        reconcileSelectedProjectForCurrentHostScope(isHostScopeSwitch: previousScope != selectedHostScope)

        isSwitchingHost = true
        consecutiveSyncFailures = 0
        reconnectAttemptCount = 0
        nextReconnectAt = nil
        connectionErrorText = nil
        connectionStatusText = host.isOnline
            ? "Switching to \(host.hostname)..."
            : "Offline · \(host.hostname)"
        defer {
            if self.hostSwitchGeneration == generation {
                self.isSwitchingHost = false
            }
        }

        if host.channel == .cloudRelay {
            if let client = existingRelayClient {
                await client.setTargetRelayInstance(uuid: host.instanceId, name: host.hostname)
                if let engine = kmpEngine {
                    let targetInst = availableRelayInstances.first(where: { $0.uuid == host.instanceId })
                        ?? RelayInstanceInfo(
                            uuid: host.instanceId,
                            name: host.hostname,
                            version: host.version,
                            status: host.isOnline ? .connected : .disconnected
                        )
                    await engine.switchToRelayInstance(targetInst)
                }
                if let savedCreds = await secretStore.loadCredentials(),
                   savedCreds.channel == .cloudRelay {
                    let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(host.endpointURL.absoluteString)
                    let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                    let relayURL = URL(string: "\(originPrefix)/r/\(host.instanceId)") ?? host.endpointURL
                    await secretStore.saveCredentials(
                        SavedBackendCredentials(
                            endpointURLString: relayURL.absoluteString,
                            channel: .cloudRelay,
                            hostname: host.hostname,
                            sessionCookie: savedCreds.sessionCookie,
                            authUser: savedCreds.authUser ?? activeAuthUser,
                            resolvedInstanceUuid: host.instanceId,
                            relayApiKey: savedCreds.relayApiKey
                        ).sanitizedForCloudRelayStorage(stripSessionCookie: false)
                    )
                }
                guard self.hostSwitchGeneration == generation else { return false }

                _ = await refreshConversationsForHostScope(
                    .localHost(id: host.instanceId, name: host.hostname),
                    forceFullSync: true
                )
                guard self.hostSwitchGeneration == generation else { return false }

                if activeHost.instanceId != host.instanceId,
                   let savedCreds = await secretStore.loadCredentials(),
                   savedCreds.channel == .cloudRelay {
                    let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                    let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                    let relayURL = URL(string: "\(originPrefix)/r/\(activeHost.instanceId)") ?? activeHost.endpointURL
                    await secretStore.saveCredentials(
                        SavedBackendCredentials(
                            endpointURLString: relayURL.absoluteString,
                            channel: .cloudRelay,
                            hostname: activeHost.hostname,
                            sessionCookie: savedCreds.sessionCookie,
                            authUser: savedCreds.authUser ?? activeAuthUser,
                            resolvedInstanceUuid: activeHost.instanceId,
                            relayApiKey: savedCreds.relayApiKey
                        ).sanitizedForCloudRelayStorage(stripSessionCookie: false)
                    )
                }

                startSummarySubscriptionStream()
                if isLiveBackendConnected && activeHost.isOnline {
                    Task { [weak self] in
                        await self?.refreshModelCatalog()
                        if self?.selectedTab == .automations {
                            await self?.refreshAutomations()
                        }
                    }
                }
                return isLiveBackendConnected && activeHost.isOnline
            }

            guard let cached = await loadSavedSessionCookie() else {
                isLiveBackendConnected = false
                connectionErrorText = "Google Sign-In required to switch to \(host.hostname)."
                connectionStatusText = "Sign in with Google"
                return false
            }
            guard self.hostSwitchGeneration == generation else { return false }
            return await connectCloudRelay(
                relayURLString: host.endpointURL.absoluteString,
                sessionCookie: cached.cookie,
                authUser: cached.authUser ?? activeAuthUser,
                resolvedInstanceUuid: host.instanceId,
                hostName: host.hostname,
                strictTargetMatch: true
            )
        }

        rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "csrf-antigravity-ios-session-token"
        )
        _ = await refreshConversationsForHostScope(
            .localHost(id: host.instanceId, name: host.hostname),
            forceFullSync: true
        )
        guard self.hostSwitchGeneration == generation else { return false }
        markPermissionsHostDisconnected()
        if isLiveBackendConnected && activeHost.isOnline {
            Task { [weak self] in
                await self?.refreshPermissionSettings(instanceUuidOverride: host.instanceId)
            }
        }
        startSummarySubscriptionStream()
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// Convenience wrapper for Settings / Remote Pairing host selection.
    @discardableResult
    public func switchToRelayInstance(_ inst: RelayInstanceInfo) async -> Bool {
        await kmpEngine?.switchToRelayInstance(inst)
        let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
        let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
        let relayURL = URL(string: "\(originPrefix)/r/\(inst.uuid)")
            ?? URL(string: "\(SAPISIDHashGenerator.defaultOrigin)/r/\(inst.uuid)")!
        let targetHost = RemoteHostInstance(
            instanceId: inst.uuid,
            hostname: inst.name,
            version: inst.version,
            channel: .cloudRelay,
            endpointURL: relayURL,
            isOnline: inst.status.isReachable,
            latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
        )
        return await switchActiveHost(targetHost)
    }

    public func selectHost(_ host: RemoteHostInstance) {
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) {
            selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
            persistSelectedHostScope()
            hostSwitchTask?.cancel()
            hostSwitchTask = Task { [weak self] in
                _ = await self?.switchActiveHost(host)
            }
            return
        }
        activeHost = host
        selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        rpcClient = AntigravityRPCClient(
            host: host,
            csrfToken: "csrf-antigravity-ios-session-token"
        )
    }

    /// Explicitly selects the active Home composer project (or `No Project`) and persists it for
    /// the current host scope without navigating away from the current screen.
    public func selectHomeProject(_ projectSlug: String, workspaceUri: String? = nil) {
        let trimmed = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        selectedProjectIsFallback = false
        if AntigravityCloudDetector.isExplicitNoProjectSelection(trimmed) {
            selectedProjectId = AntigravityCloudDetector.noProjectDisplayName
            selectedWorkspaceUri = ""
            persistSelectedProjectForCurrentScope(AntigravityCloudDetector.noProjectDisplayName)
        } else if let project = projects.first(where: { !$0.isNoProject && $0.id == trimmed })
            ?? projects.first(where: { !$0.isNoProject && projectMatchesHostScope($0) && $0.name == trimmed })
            ?? projects.first(where: { !$0.isNoProject && $0.name == trimmed }) {
            selectedProjectId = project.id
            selectedWorkspaceUri = workspaceUri ?? project.workspaceUri
            persistSelectedProjectForCurrentScope(project.id)
        } else {
            selectedProjectId = trimmed
            if let workspaceUri {
                selectedWorkspaceUri = workspaceUri
            }
            if !trimmed.isEmpty {
                persistSelectedProjectForCurrentScope(trimmed)
            }
        }
    }

    public func selectProject(_ projectSlug: String) {
        discardPendingDraftConversation()
        discardUnsentEmptyLocalDrafts()
        selectHomeProject(projectSlug)
        selectedTab = .agents
        activeRoute = .tabRoot
    }

    public func toggleProjectExpandedInHome(_ projectSlug: String) {
        guard let idx = projects.firstIndex(where: { $0.id == projectSlug }) else { return }
        projects[idx].isExpandedInHome.toggle()
    }

    public func selectWorkspace(_ workspaceUri: String) {
        selectedWorkspaceUri = workspaceUri
        selectedWorktreeFilter = nil
        if let firstCascade = summaries.first(where: { $0.workspaceUri == workspaceUri && !$0.isArchived }) {
            selectCascade(firstCascade.cascadeId)
        }
    }

    public func selectCascade(_ rawCascadeId: String, prioritizeLatestRefresh: Bool = false) {
        discardPendingDraftConversation()
        let matchedIdx = summaries.firstIndex(where: { $0.cascadeId == rawCascadeId })
            ?? summaries.firstIndex(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, rawCascadeId) })
        let cascadeId = matchedIdx.map { summaries[$0].cascadeId } ?? rawCascadeId
        discardUnsentEmptyLocalDrafts(excluding: cascadeId)
        let resolvedIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId })
        if cascadeId != rawCascadeId,
           let aliasSteps = stepsByCascadeId.removeValue(forKey: rawCascadeId),
           stepsByCascadeId[cascadeId] == nil {
            stepsByCascadeId[cascadeId] = aliasSteps
        }
        let didChangeCascade = cascadeId != activeCascadeId
        if didChangeCascade && !prioritizeLatestRefresh {
            pendingPrioritizedRefreshCascadeId = nil
        }
        if didChangeCascade && !activeCascadeId.isEmpty {
            flushPendingStepsPersistence(for: activeCascadeId)
        }
        activeCascadeId = cascadeId
        if (stepsByCascadeId[cascadeId] ?? []).isEmpty,
           let peekedSteps = projectionStore.peekCachedSteps(cascadeId: cascadeId),
           !peekedSteps.isEmpty {
            if !isVerificationMode && peekedSteps.count > 40 {
                scheduleOffMainChatProjection(
                    cascadeId: cascadeId,
                    steps: peekedSteps,
                    includeEmbedHarvest: true,
                    applyStepsToStore: true
                )
            } else {
                stepsByCascadeId[cascadeId] = peekedSteps
            }
        }
        if didChangeCascade && !isVerificationMode {
            activeArtifacts = []
            selectedArtifactPath = ""
            planComments = []
            conversationOverview = ConversationOverviewSnapshot()
            activeTurnDiffs = []
            turnDiffLoadFailure = nil
            selectedDiffFileIndex = 0
            selectedDiffTurn = 0
            pendingSelectedDiffFilePath = nil
            if !isUnsentLocalNewConversation(cascadeId) {
                composerAttachments = []
                isSlashPopupDismissedManually = false
            }
        }
        isSyncingLatestSteps = false
        let viewedNow = Date()
        locallyViewedAtByCascadeId[cascadeId] = viewedNow
        var shouldSyncViewedAnnotation = false
        var originUuidForViewSync: String? = nil
        if let idx = resolvedIdx {
            shouldSyncViewedAnnotation = summaries[idx].isUnread
            originUuidForViewSync = summaries[idx].originInstanceUuid
            summaries[idx].isUnread = false
            summaries[idx].lastUserViewTime = viewedNow
            if hasPairedBackend || isLiveBackendConnected {
                summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: summaries[idx].status,
                    stepCount: summaries[idx].stepCount,
                    isUnread: false
                )
            }
        }
        if let cachedSteps = stepsByCascadeId[cascadeId], !cachedSteps.isEmpty {
            if !isVerificationMode && cachedSteps.count > 40 {
                if displayItemsCacheByCascadeId[cascadeId] == nil {
                    scheduleOffMainChatProjection(
                        cascadeId: cascadeId,
                        steps: cachedSteps,
                        includeEmbedHarvest: true,
                        applyStepsToStore: false
                    )
                }
            } else {
                harvestEmbedResources(from: cachedSteps)
            }
            if let latestCfgStep = cachedSteps.last(where: {
                $0.type == .userInput && ($0.recordedExecutionMode != nil || $0.recordedModelId != nil)
            }) {
                applyRecordedConversationConfig(from: latestCfgStep)
            }
        }
        activeRoute = .cascadeChat(cascadeId)
        unreadStreamingStepCount = 0
        isAutoScrollPinnedToBottom = true
        if let failed = lastFailedSendByCascadeId[cascadeId] {
            stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
        }
        if hasPairedBackend || isLiveBackendConnected {
            if isUnsentLocalNewConversation(cascadeId) {
                cancelActiveStepSyncAndResetLoading()
                if Self.isOptimisticLocalDraftId(cascadeId), (stepsByCascadeId[cascadeId] ?? []).isEmpty {
                    let storeRef = projectionStore
                    Task { [weak self] in
                        let cached = await storeRef.loadProjectedSteps(cascadeId: cascadeId)
                        guard !cached.isEmpty, let self else { return }
                        if (self.stepsByCascadeId[cascadeId] ?? []).isEmpty {
                            self.stepsByCascadeId[cascadeId] = cached
                            self.harvestEmbedResources(from: cached)
                        }
                    }
                }
                return
            }
            let selectedSummary = summaries.first(where: { $0.cascadeId == cascadeId })
            if shouldSyncViewedAnnotation,
               !isVerificationMode,
               isSummaryHostOnline(selectedSummary),
               !cascadeId.hasPrefix("cas-") || Self.esddFixtureCascadeIds.contains(cascadeId),
               activeHost.channel == .cloudRelay,
               let clientRef = rpcClient {
                let targetUuid = originUuidForViewSync
                Task { [weak self] in
                    do {
                        try await clientRef.markCascadeViewed(
                            cascadeId: cascadeId,
                            viewedAt: viewedNow,
                            instanceUuidOverride: targetUuid
                        )
                    } catch {
                        await self?.refreshHostCapabilitiesFromClient()
                    }
                }
            }
            if prioritizeLatestRefresh && !isVerificationMode {
                let isCloudTarget = resolveEffectiveCloudRuntime(for: cascadeId, summary: selectedSummary)
                let isActivelyConnecting = !isLiveBackendConnected
                    && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
                let isConfirmedOfflineLocal = hasPairedBackend
                    && !isActivelyConnecting
                    && !isCloudTarget
                    && !isSummaryHostOnline(selectedSummary)
                if !isConfirmedOfflineLocal {
                    pendingPrioritizedRefreshCascadeId = cascadeId
                }
                if isDeviceNetworkReachable && !isConfirmedOfflineLocal {
                    isSyncingLatestSteps = true
                }
                syncStepsForCascade(
                    cascadeId,
                    pollUntilIdle: true,
                    forceRefresh: !isConfirmedOfflineLocal,
                    showLatestSyncIndicator: isSyncingLatestSteps
                )
            } else {
                syncStepsForCascade(cascadeId, pollUntilIdle: true)
            }
        } else {
            cancelActiveStepSyncAndResetLoading()
        }
    }


    // MARK: - Conversation Context Menu & Swipe Actions (`UE03`)

    public func togglePinCascade(_ cascadeId: String) {
        guard let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousPinned = summaries[idx].isPinned
        summaries[idx].isPinned.toggle()
        summaries[idx].hasAuthoritativeAnnotations = true
        let isPinned = summaries[idx].isPinned
        recordPendingPinOverride(cascadeId: cascadeId, isPinned: isPinned)
        let originUuid = summaries[idx].originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.pinConversation(
                        cascadeId: cascadeId,
                        isPinned: isPinned,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.pinCascade(
                        cascadeId: cascadeId,
                        isPinned: isPinned,
                        instanceUuidOverride: originUuid
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                }
            } catch {
                guard let self, isLive else { return }
                self.clearPendingPinOverride(cascadeId: cascadeId)
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].isPinned = previousPinned
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: isPinned ? "Pinning conversation" : "Unpinning conversation"
                )
            }
        }
    }

    public func toggleUnreadCascade(_ cascadeId: String) {
        guard let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousSummary = summaries[idx]
        let previousViewedLocal = locallyViewedAtByCascadeId[cascadeId]
        summaries[idx].isUnread.toggle()
        let now = Date()
        let nowUnread = summaries[idx].isUnread
        let updatedAt = summaries[idx].updatedAt
        let originUuid = summaries[idx].originInstanceUuid
        recordPendingUnreadOverride(cascadeId: cascadeId, isUnread: nowUnread)
        if nowUnread {
            locallyViewedAtByCascadeId.removeValue(forKey: cascadeId)
            let shifted = max(946_685_000.0, updatedAt.timeIntervalSince1970 - 60.0)
            summaries[idx].lastUserViewTime = Date(timeIntervalSince1970: shifted)
        } else {
            let viewedAt = max(now, updatedAt)
            locallyViewedAtByCascadeId[cascadeId] = viewedAt
            summaries[idx].lastUserViewTime = viewedAt
        }
        if hasPairedBackend || isLiveBackendConnected {
            summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: summaries[idx].status,
                stepCount: summaries[idx].stepCount,
                isUnread: nowUnread
            )
        }
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify, !cascadeId.hasPrefix("cas-") else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.setConversationUnread(
                        cascadeId: cascadeId,
                        isUnread: nowUnread,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.setCascadeUnread(
                        cascadeId: cascadeId,
                        isUnread: nowUnread,
                        updatedAt: updatedAt,
                        instanceUuidOverride: originUuid
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                }
            } catch {
                guard let self, isLive else { return }
                self.clearPendingUnreadOverride(cascadeId: cascadeId)
                if let previousViewedLocal {
                    self.locallyViewedAtByCascadeId[cascadeId] = previousViewedLocal
                } else {
                    self.locallyViewedAtByCascadeId.removeValue(forKey: cascadeId)
                }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx] = previousSummary
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: nowUnread ? "Marking conversation unread" : "Marking conversation read"
                )
            }
        }
    }

    public func renameCascade(_ cascadeId: String, newTitle: String) {
        let trimmed = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousTitle = summaries[idx].title
        let previousHasResolvedTitle = summaries[idx].hasResolvedTitle
        summaries[idx].title = trimmed
        summaries[idx].hasResolvedTitle = true
        let originUuid = summaries[idx].originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.renameConversation(
                        cascadeId: cascadeId,
                        newTitle: trimmed,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.renameCascade(cascadeId: cascadeId, newTitle: trimmed, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                }
            } catch {
                guard let self, isLive else { return }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].title = previousTitle
                    self.summaries[rIdx].hasResolvedTitle = previousHasResolvedTitle
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: "Renaming conversation"
                )
            }
        }
    }

    public func moveCascade(_ cascadeId: String, toProject projectSlug: String) {
        guard let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousSlug = summaries[idx].projectSlug
        let previousUri = summaries[idx].workspaceUri
        summaries[idx].projectSlug = projectSlug
        let targetUri = projects.first(where: { $0.id == projectSlug })?.workspaceUri ?? summaries[idx].workspaceUri
        summaries[idx].workspaceUri = targetUri
        let originUuid = summaries[idx].originInstanceUuid
        let snapshot = summaries
        let storeRef = projectionStore
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard let clientRef else { return }
            do {
                try await clientRef.moveCascadeToWorkspace(cascadeId: cascadeId, workspaceUri: targetUri, instanceUuidOverride: originUuid)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].projectSlug = previousSlug
                    self.summaries[rIdx].workspaceUri = previousUri
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: "Moving conversation"
                )
            }
        }
    }

    public func setCascadeArchived(_ cascadeId: String, isArchived: Bool) {
        guard let idx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let previousArchived = summaries[idx].isArchived
        let previousPinned = summaries[idx].isPinned
        summaries[idx].isArchived = isArchived
        if isArchived {
            summaries[idx].isPinned = false
            clearPendingPinOverride(cascadeId: cascadeId)
        }
        summaries[idx].hasAuthoritativeAnnotations = true
        let originUuid = summaries[idx].originInstanceUuid
        if isArchived, activeCascadeId == cascadeId, let next = filteredSummaries.first {
            activeCascadeId = next.cascadeId
        }
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.setConversationArchived(
                        cascadeId: cascadeId,
                        isArchived: isArchived,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.archiveCascade(cascadeId: cascadeId, isArchived: isArchived, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                }
            } catch {
                guard let self, isLive else { return }
                if let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
                    self.summaries[rIdx].isArchived = previousArchived
                    self.summaries[rIdx].isPinned = previousPinned
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: isArchived ? "Archiving conversation" : "Unarchiving conversation"
                )
            }
        }
    }

    public func archiveCascade(_ cascadeId: String) {
        setCascadeArchived(cascadeId, isArchived: true)
    }

    public func deleteCascade(_ cascadeId: String) {
        guard let removedIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) else { return }
        let removedSummary = summaries.remove(at: removedIdx)
        let removedSteps = stepsByCascadeId.removeValue(forKey: cascadeId)
        clearPendingPinOverride(cascadeId: cascadeId)
        clearPendingUnreadOverride(cascadeId: cascadeId)
        removeDraft(forCascadeId: cascadeId)
        let originUuid = removedSummary.originInstanceUuid
        if activeCascadeId == cascadeId, let next = filteredSummaries.first {
            activeCascadeId = next.cascadeId
        }
        let snapshot = summaries
        let storeRef = projectionStore
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            guard !isVerify else { return }
            do {
                if let engineRef, engineRef.supportsNativePinSync {
                    try await engineRef.deleteConversation(
                        cascadeId: cascadeId,
                        instanceUuidOverride: originUuid
                    )
                } else if let activeClient = self?.rpcClient ?? clientRef {
                    try await activeClient.deleteCascade(cascadeId: cascadeId, instanceUuidOverride: originUuid)
                    await self?.refreshHostCapabilitiesFromClient()
                }
            } catch {
                guard let self, isLive else { return }
                if !self.summaries.contains(where: { $0.cascadeId == cascadeId }) {
                    let insertIdx = min(removedIdx, self.summaries.count)
                    self.summaries.insert(removedSummary, at: insertIdx)
                    if let removedSteps {
                        self.stepsByCascadeId[cascadeId] = removedSteps
                    }
                    await storeRef.saveProjectedSummaries(self.summaries)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: "Deleting conversation"
                )
            }
        }
    }


    // MARK: - Full-Text Search, Slash Commands & Typo-Tolerant @Mentions

    public func runFullTextConversationSearch(_ query: String) async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            remoteSearchResults = []
            isSearchingAllConversations = false
            return
        }
        isSearchingAllConversations = true
        defer { isSearchingAllConversations = false }

        if let client = rpcClient, (hasPairedBackend || isLiveBackendConnected),
           let remote = try? await client.searchAllConversations(query: trimmed),
           !remote.isEmpty {
            remoteSearchResults = remote
            return
        }

        // Offline/local full-text fallback across titles, previews, and loaded step contents
        let q = trimmed.lowercased()
        remoteSearchResults = summaries.filter { summary in
            if summary.title.lowercased().contains(q)
                || summary.projectSlug.lowercased().contains(q)
                || summary.statusSubtitle.lowercased().contains(q)
                || (summary.lastMessagePreview?.lowercased().contains(q) ?? false) {
                return true
            }
            if let steps = stepsByCascadeId[summary.cascadeId] {
                return steps.contains { step in
                    (step.userInput?.lowercased().contains(q) ?? false)
                        || (step.plannerResponse?.response.lowercased().contains(q) ?? false)
                }
            }
            return false
        }
    }

    public func filteredSlashCommands(
        for draft: String,
        isRemoteOverride: Bool? = nil,
        isNewConversation: Bool = false
    ) -> [SlashCommandItem] {
        let isRemote = isRemoteOverride ?? (activeSummary?.isCloud ?? false)
        return SlashCommandItem.filterForDraft(
            draft,
            isRemoteAgent: isRemote,
            customSkills: effectiveCustomSkillsForSlashMenu,
            isNewConversation: isNewConversation,
            liveCommands: (isRemote || isVerificationMode) ? nil : liveSlashCommands
        )
    }

    public func filteredMentionCandidates(for query: String) -> [ContextCandidateItem] {
        filteredMentionCandidates(
            for: query,
            isCloudSession: isActiveSessionCloud,
            workspaceUri: selectedWorkspaceUri,
            hostSearchFiles: [],
            browseFilter: nil
        )
    }

    public func filteredMentionCandidates(
        for query: String,
        isCloudSession: Bool,
        workspaceUri: String,
        hostSearchFiles: [WorkspaceFileSearchItem] = [],
        browseFilter: MentionBrowseCategory? = nil,
        activeCascadeId activeCascadeIdOverride: String? = nil
    ) -> [ContextCandidateItem] {
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let liveRules = (isLive && !hasLiveCustomizationsCatalog) ? [] : customizations.rules
        let livePlugins = (isLive && !hasLiveCustomizationsCatalog) ? [] : customizations.plugins
        let indexedFiles: [String] = {
            if isCloudSession { return [] }
            let trimmedWs = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
            let matching = trimmedWs.isEmpty
                ? workspaces
                : workspaces.filter { $0.workspaceUri.caseInsensitiveCompare(trimmedWs) == .orderedSame }
            return (matching.isEmpty ? workspaces : matching).flatMap(\.indexedFiles)
        }()
        let fixtures = isVerificationMode ? contextCandidates : []
        return MentionAutocompleteEngine.buildCandidates(
            query: query,
            isCloudSession: isCloudSession,
            hostSearchFiles: hostSearchFiles,
            workspaceIndexedFiles: indexedFiles,
            workspaceUri: workspaceUri,
            rules: liveRules,
            conversations: summaries.filter { !isUnsentLocalNewConversation($0.cascadeId) },
            plugins: livePlugins,
            fixtureCandidates: fixtures,
            activeCascadeId: activeCascadeIdOverride ?? activeCascadeId,
            browseFilter: browseFilter
        )
    }

    public func searchWorkspaceFilesForMention(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String? = nil,
        limit: Int = 20
    ) async -> WorkspaceFileSearchResult {
        guard !isVerificationMode, !isCloudSession else { return .empty }
        let cleanedWs = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedWs.hasPrefix("cloud://") { return .empty }
        if let engine = kmpEngine {
            do {
                return try await engine.searchWorkspaceFiles(
                    query: query,
                    workspaceUri: cleanedWs.isEmpty ? nil : cleanedWs,
                    isCloudSession: isCloudSession,
                    instanceUuidOverride: instanceUuidOverride,
                    limit: limit
                )
            } catch {
                return WorkspaceFileSearchResult(
                    files: [],
                    isHostUnsupported: false,
                    unsupportedMessage: nil,
                    errorMessage: ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
                )
            }
        }
        guard let client = rpcClient else { return .empty }
        return await client.searchWorkspaceFiles(
            query: query,
            workspaceUri: cleanedWs.isEmpty ? nil : cleanedWs,
            limit: limit,
            instanceUuidOverride: instanceUuidOverride
        )
    }
}
