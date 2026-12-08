import Foundation

/// Embed & artifact resolution, Implementation Plan & Turn Diff review, Git VCS, customizations, preferences, and extension bridges.
extension AntigravitySessionStore {
    // MARK: - Embed & Artifact Resource Resolution (`<agent-embed>`, `file:///` Images & HTML Widgets)

    public func harvestEmbedResources(from steps: [CascadeStep]) {
        guard !steps.isEmpty else { return }
        if !isVerificationMode && steps.count > 40 {
            let snapshot = steps
            Task { [weak self] in
                let extracted = await Task.detached(priority: .utility) {
                    SessionProjectionEngine.extractEmbedResources(from: snapshot)
                }.value
                guard !extracted.isEmpty else { return }
                await MainActor.run {
                    guard let self else { return }
                    for res in extracted {
                        if self.resolvedEmbedCache[res.normalizedPath]?.textContent != res.textContent {
                            self.storeResolvedEmbedInCache(res)
                        }
                    }
                }
            }
            return
        }
        for step in steps {
            if let ca = step.codeAction, let content = ca.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(ca.targetFileUri)
                if resolvedEmbedCache[norm]?.textContent != content {
                    let res = ResolvedEmbedResource(
                        uri: ca.targetFileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: ca.targetFileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                    storeResolvedEmbedInCache(res)
                }
            }
            if let vf = step.viewFile, let content = vf.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(vf.fileUri)
                if resolvedEmbedCache[norm]?.textContent != content {
                    let res = ResolvedEmbedResource(
                        uri: vf.fileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: vf.fileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                    storeResolvedEmbedInCache(res)
                }
            }
        }
    }

    public func harvestEmbedResources(from artifacts: [ArtifactSnapshot]) {
        for artifact in artifacts where !artifact.content.isEmpty {
            let norm = ResolvedEmbedResource.normalizePath(artifact.artifactPath)
            let res = ResolvedEmbedResource(
                uri: artifact.artifactPath,
                normalizedPath: norm,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: artifact.artifactPath),
                textContent: artifact.content,
                binaryData: Data(artifact.content.utf8),
                source: .artifactSnapshot
            )
            storeResolvedEmbedInCache(res)
        }
    }

    internal func storeResolvedEmbedInCache(_ resource: ResolvedEmbedResource) {
        if resolvedEmbedCache.count >= 64, resolvedEmbedCache[resource.normalizedPath] == nil {
            if let firstKey = resolvedEmbedCache.keys.first {
                resolvedEmbedCache.removeValue(forKey: firstKey)
            }
        }
        resolvedEmbedCache[resource.normalizedPath] = resource
    }

    public func cachedEmbedResource(for uri: String) -> ResolvedEmbedResource? {
        let norm = ResolvedEmbedResource.normalizePath(uri)
        if let exact = resolvedEmbedCache[norm] {
            return exact
        }
        let targetBase = (norm as NSString).lastPathComponent.lowercased()
        guard !targetBase.isEmpty else { return nil }
        let byBaseMatches = resolvedEmbedCache.values.filter {
            ($0.normalizedPath as NSString).lastPathComponent.lowercased() == targetBase
        }
        // Match `/brain/<id>/<filename>` across host home directory prefixes, or unique basename / suffix match
        if norm.contains("/brain/") || norm.contains("/.gemini/") {
            if let first = byBaseMatches.first {
                return first
            }
        }
        if byBaseMatches.count == 1 {
            return byBaseMatches.first
        }
        if !norm.hasPrefix("/") {
            if let suffixHit = byBaseMatches.first(where: { $0.normalizedPath.hasSuffix("/\(norm)") }) {
                return suffixHit
            }
        }
        return nil
    }

    /// 4-tier resolver for `<agent-embed src="...">` HTML widgets, SVGs, and `file:///` images:
    /// 1. In-memory trajectory & artifact snapshot cache (works offline & over Cloud Relay)
    /// 2. Inline `data:` URI decoding
    /// 3. Direct `http://`/`https://` URL pass-through
    /// 4. Remote host / Companion Bridge / Desktop `GetArtifactSnapshots` / `GetRevisionArtifact` RPC
    public func resolveEmbedResource(
        uri: String,
        cascadeId: String? = nil
    ) async -> ResolvedEmbedResource? {
        let trimmed = uri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        // Tier 1: Local trajectory & artifact cache
        if let cached = cachedEmbedResource(for: trimmed) {
            return cached
        }

        // Tier 2: Inline `data:` URI
        if trimmed.lowercased().hasPrefix("data:"),
           let decoded = ResolvedEmbedResource.decodeDataURI(trimmed) {
            storeResolvedEmbedInCache(decoded)
            return decoded
        }

        // Tier 3: Direct HTTP(S) URL
        let lower = trimmed.lowercased()
        if lower.hasPrefix("https://") || lower.hasPrefix("http://") {
            let direct = ResolvedEmbedResource(
                uri: trimmed,
                normalizedPath: trimmed,
                mimeType: ResolvedEmbedResource.inferredMimeType(for: trimmed),
                textContent: nil,
                binaryData: nil,
                source: .directNetwork
            )
            return direct
        }

        // Tier 4: Live backend RPC fetch (prefer KMP engine for fresh Cloud Relay cookies & Direct Cloud ReadFile, then Swift fallback)
        guard (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended else {
            return nil
        }

        let effectiveCascadeId = cascadeId ?? activeCascadeId
        if let engine = kmpEngine,
           let kmpFetched = await engine.resolveEmbedResource(
               uri: trimmed,
               cascadeId: effectiveCascadeId
           ) {
            storeResolvedEmbedInCache(kmpFetched)
            return kmpFetched
        }

        guard let client = rpcClient else {
            return nil
        }
        let originUuid = summaries.first(where: { $0.cascadeId == effectiveCascadeId })?.originInstanceUuid
        if let fetched = await client.fetchRemoteArtifactResource(
            uri: trimmed,
            cascadeId: effectiveCascadeId,
            instanceUuidOverride: originUuid
        ) {
            storeResolvedEmbedInCache(fetched)
            return fetched
        }
        return nil
    }

    /// Fetches the next 2 MB byte chunk for a truncated remote text/code resource using
    /// `current.nextByteOffset`, merges text off the main thread, and updates the in-memory cache.
    public func loadMoreEmbedResource(
        for current: ResolvedEmbedResource,
        cascadeId: String? = nil
    ) async -> ResolvedEmbedResource? {
        guard current.hasMoreRemoteBytes,
              let nextOffset = current.nextByteOffset,
              nextOffset > 0 else {
            return nil
        }
        guard (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended else {
            return nil
        }
        let effectiveCascadeId = cascadeId ?? activeCascadeId
        let engineRef = kmpEngine
        let clientRef = rpcClient
        let originUuid = summaries.first(where: { $0.cascadeId == effectiveCascadeId })?.originInstanceUuid
        let targetUri = current.uri

        let chunk: ResolvedEmbedResource? = await Task.detached(priority: .userInitiated) {
            if let engineRef,
               let kmpChunk = await engineRef.fetchEmbedResourceChunk(
                   uri: targetUri,
                   offset: nextOffset,
                   cascadeId: effectiveCascadeId
               ) {
                return kmpChunk
            }
            if let clientRef {
                return await clientRef.fetchRemoteArtifactResource(
                    uri: targetUri,
                    cascadeId: effectiveCascadeId,
                    instanceUuidOverride: originUuid,
                    startOffset: nextOffset,
                    maxBytesOverride: ResolvedEmbedResource.textPreviewChunkBytes
                )
            }
            return nil
        }.value

        guard let chunk else { return nil }
        let merged = await Task.detached(priority: .userInitiated) {
            let combinedText: String? = {
                switch (current.textContent, chunk.textContent) {
                case let (a?, b?): return a + b
                case let (nil, b?): return b
                case let (a?, nil): return a
                case (nil, nil): return nil
                }
            }()
            return ResolvedEmbedResource(
                uri: current.uri,
                normalizedPath: current.normalizedPath,
                mimeType: current.mimeType,
                textContent: combinedText,
                binaryData: nil,
                source: current.source,
                isTruncated: chunk.isTruncated,
                nextByteOffset: chunk.nextByteOffset
            )
        }.value
        storeResolvedEmbedInCache(merged)
        return merged
    }

    public func updateDisplayOptions(_ transform: (inout AgentDisplayOptions) -> Void) {
        var updated = displayOptions
        transform(&updated)
        guard updated != displayOptions else { return }
        displayOptions = updated
        kmpEngine?.setAutoPinOnMessage(updated.autoPinOnMessage)
        hasModifiedDisplayOptionsInSession = true
        guard !isVerificationMode else { return }
        let opts = displayOptions
        let storeRef = projectionStore
        Task {
            await storeRef.saveDisplayOptions(opts)
        }
    }

    public func resetDisplayOptions() {
        displayOptions = AgentDisplayOptions()
        kmpEngine?.setAutoPinOnMessage(displayOptions.autoPinOnMessage)
        hasModifiedDisplayOptionsInSession = true
        guard !isVerificationMode else { return }
        let opts = displayOptions
        let storeRef = projectionStore
        Task {
            await storeRef.saveDisplayOptions(opts)
        }
    }

    public func markAllConversationsAsRead() {
        let now = Date()
        var targetsToSync: [(cascadeId: String, originUuid: String?)] = []
        for idx in summaries.indices {
            if summaries[idx].isUnread {
                targetsToSync.append((summaries[idx].cascadeId, summaries[idx].originInstanceUuid))
            }
            let viewedAt = max(now, summaries[idx].updatedAt)
            summaries[idx].isUnread = false
            summaries[idx].lastUserViewTime = viewedAt
            if hasPairedBackend || isLiveBackendConnected {
                summaries[idx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                    status: summaries[idx].status,
                    stepCount: summaries[idx].stepCount,
                    isUnread: false
                )
            }
            locallyViewedAtByCascadeId[summaries[idx].cascadeId] = viewedAt
        }
        pendingUnreadOverrideByCascadeId.removeAll()
        let snapshot = summaries
        let storeRef = projectionStore
        let shouldSyncRemote = !isVerificationMode
            && (hasPairedBackend || isLiveBackendConnected)
            && activeHost.channel == .cloudRelay
        let clientRef = shouldSyncRemote ? rpcClient : nil
        Task { [weak self] in
            await storeRef.saveProjectedSummaries(snapshot)
            if let clientRef {
                for item in targetsToSync where !item.cascadeId.hasPrefix("cas-") {
                    do {
                        try await clientRef.markCascadeViewed(
                            cascadeId: item.cascadeId,
                            viewedAt: now,
                            instanceUuidOverride: item.originUuid
                        )
                    } catch {
                        await self?.refreshHostCapabilitiesFromClient()
                    }
                }
            }
        }
    }


    // MARK: - Implementation Plan Review Actions (`UE11`)

    @discardableResult
    public func addPlanComment(
        targetFilePath: String = "settlement/settlement_test.go",
        quotedSpan: String = "remove the package-level clk variable",
        body: String
    ) -> PlanInlineComment? {
        let trimmed = body.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let comment = PlanInlineComment(
            authorInitials: "WL",
            authorName: "You",
            statusLabel: "Pending",
            targetFilePath: targetFilePath,
            quotedSpan: quotedSpan,
            body: trimmed
        )
        planComments.append(comment)
        return comment
    }

    public func sendPlanCommentsToAgent() {
        guard !planComments.isEmpty else { return }
        notifyUserTaskDispatched()
        for idx in planComments.indices {
            planComments[idx].statusLabel = "Sent"
        }
        let commentsSnapshot = planComments
        let cid = activeCascadeId
        if let idx = summaries.firstIndex(where: { $0.cascadeId == "cas-flaky-settlement" }) {
            summaries[idx].status = .inProgress
            summaries[idx].statusSubtitle = "Running · Addressing \(commentsSnapshot.count) plan comments"
            summaries[idx].isUnread = false
        }
        activeRoute = .cascadeChat(cid)

        let storeRef = projectionStore
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        let entry = OutboxEntry(
            cascadeId: cid,
            kind: .planComments,
            messageText: "Sent \(commentsSnapshot.count) plan review comments"
        )
        Task { [weak self] in
            await storeRef.enqueueOutbox(entry)
            if let clientRef {
                do {
                    try await clientRef.sendPlanReviewComments(cascadeId: cid, comments: commentsSnapshot)
                    await self?.refreshHostCapabilitiesFromClient()
                    await storeRef.removeOutboxEntry(id: entry.id)
                } catch {
                    if !isLive {
                        await storeRef.removeOutboxEntry(id: entry.id)
                        return
                    }
                    await self?.handleLiveCapabilityWriteError(
                        error,
                        capability: .turnDiff,
                        fallbackActionLabel: "Sending plan review comments"
                    )
                }
            } else {
                await storeRef.removeOutboxEntry(id: entry.id)
            }
        }
    }

    public func approveArtifactPlan(artifactPath: String = "/brain/implementation_plan.md") {
        if let idx = activeArtifacts.firstIndex(where: { $0.artifactPath == artifactPath }) {
            activeArtifacts[idx].requestFeedback = false
            activeArtifacts[idx].summary = "Approved · \(planComments.count) comments addressed"
        }
        if let waiting = pendingWaitingStep {
            resolveWaitingStep(stepIndex: waiting.stepIndex, decision: .allowOnce)
        }
        activeRoute = .cascadeChat(activeCascadeId)
    }

    // MARK: - Turn Diff Line-Level Review Actions (`UE12`)

    public func selectNextDiffFile() {
        guard !activeTurnDiffs.isEmpty else { return }
        selectedDiffFileIndex = (selectedDiffFileIndex + 1) % activeTurnDiffs.count
    }

    public func selectPreviousDiffFile() {
        guard !activeTurnDiffs.isEmpty else { return }
        selectedDiffFileIndex = (selectedDiffFileIndex - 1 + activeTurnDiffs.count) % activeTurnDiffs.count
    }

    public func addDiffComment(filePath: String, lineNumber: Int, text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        diffComments.append(
            DiffLineComment(filePath: filePath, lineNumber: lineNumber, body: trimmed, sentToAgent: false)
        )
    }

    public func submitDiffLineComment(sendImmediately: Bool) {
        let trimmed = activeLineCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let path = currentDiffFile?.filePath ?? "middleware/ratelimit.go"
        let line = selectedDiffLineNumber ?? 29
        let comment = DiffLineComment(
            filePath: path,
            lineNumber: line,
            body: trimmed,
            sentToAgent: sendImmediately
        )
        diffComments.append(comment)
        activeLineCommentDraft = ""

        if sendImmediately {
            let cid = activeCascadeId
            let clientRef = rpcClient
            let storeRef = projectionStore
            let isLive = isLiveBackendActive
            let entry = OutboxEntry(cascadeId: cid, kind: .diffComments, messageText: comment.body)
            Task { [weak self] in
                await storeRef.enqueueOutbox(entry)
                if let clientRef {
                    do {
                        try await clientRef.sendDiffReviewComments(cascadeId: cid, comments: [comment])
                        await self?.refreshHostCapabilitiesFromClient()
                        await storeRef.removeOutboxEntry(id: entry.id)
                    } catch {
                        if !isLive {
                            await storeRef.removeOutboxEntry(id: entry.id)
                            return
                        }
                        await self?.handleLiveCapabilityWriteError(
                            error,
                            capability: .turnDiff,
                            fallbackActionLabel: "Sending diff review comment"
                        )
                    }
                } else {
                    await storeRef.removeOutboxEntry(id: entry.id)
                }
            }
        }
    }

    public func toggleDiffFileViewed() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        activeTurnDiffs[selectedDiffFileIndex].isReviewed.toggle()
    }

    public func acceptCurrentDiffFile() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        activeTurnDiffs.remove(at: selectedDiffFileIndex)
        if activeTurnDiffs.isEmpty {
            selectedDiffFileIndex = 0
            activeRoute = .cascadeChat(activeCascadeId)
        } else {
            selectedDiffFileIndex = min(selectedDiffFileIndex, activeTurnDiffs.count - 1)
        }
    }

    public func acceptPatchFile(_ filePath: String) {
        if let idx = activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) {
            selectedDiffFileIndex = idx
            acceptCurrentDiffFile()
        }
    }

    public func revertCurrentDiffHunk() {
        guard let current = currentDiffFile else { return }
        let cid = activeCascadeId
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.revertDiffHunk(
                    cascadeId: cid,
                    filePath: current.filePath,
                    hunkHeader: current.hunkHeader
                )
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .turnDiff,
                    fallbackActionLabel: "Reverting diff hunk"
                )
            }
        }
    }

    public func revertCurrentDiffFile() {
        guard activeTurnDiffs.indices.contains(selectedDiffFileIndex) else { return }
        let removedIdx = selectedDiffFileIndex
        let removed = activeTurnDiffs.remove(at: removedIdx)
        let previousRoute = activeRoute
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
            summaries[sumIdx].totalAdditions = max(0, summaries[sumIdx].totalAdditions - removed.additions)
            summaries[sumIdx].totalDeletions = max(0, summaries[sumIdx].totalDeletions - removed.deletions)
        }
        if activeTurnDiffs.isEmpty {
            selectedDiffFileIndex = 0
            activeRoute = .cascadeChat(activeCascadeId)
        } else {
            selectedDiffFileIndex = min(selectedDiffFileIndex, activeTurnDiffs.count - 1)
        }
        let cid = activeCascadeId
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.revertDiffHunk(cascadeId: cid, filePath: removed.filePath, hunkHeader: nil)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if !self.activeTurnDiffs.contains(where: { $0.filePath == removed.filePath }) {
                    let restoreIdx = min(removedIdx, self.activeTurnDiffs.count)
                    self.activeTurnDiffs.insert(removed, at: restoreIdx)
                    self.selectedDiffFileIndex = restoreIdx
                    if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == cid }) {
                        self.summaries[sumIdx].totalAdditions += removed.additions
                        self.summaries[sumIdx].totalDeletions += removed.deletions
                    }
                    self.activeRoute = previousRoute
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .turnDiff,
                    fallbackActionLabel: "Reverting diff file"
                )
            }
        }
    }

    public func acceptAllTurnDiffs() {
        activeTurnDiffs.removeAll()
        selectedDiffFileIndex = 0
        activeRoute = .cascadeChat(activeCascadeId)
    }

    // MARK: - Antigravity 2.0 (v2.33) Capabilities (P0 - P2) & Live Permissions Sync

    /// Returns the effective permission preset for a conversation or new-conversation draft:
    /// 1. Explicit per-conversation override (`conversationPermissionPresets[cid]` or `summary.permissionPreset`),
    /// 2. Explicit new-conversation draft override (`draftLocalPermissionOverride` / `draftRemotePermissionOverride`),
    /// 3. Synced global preset (`permissionPreset(isRemote:)`).
    public func effectivePermissionPreset(
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) -> AgentPermissionPreset {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let isDraftCid = cid.isEmpty || cid.hasPrefix("cas-") || cid.hasPrefix("cascade-new-")
        if !cid.isEmpty {
            let summaryOverride = summaries.first(where: {
                $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
            })?.permissionPreset
            if let explicit = conversationPermissionPresets[cid] ?? summaryOverride,
               explicit != .inheritGlobal {
                return explicit.resolvedForRuntime(isRemote: isRemote)
            }
        }
        if isDraftCid {
            let draft = isRemote ? draftRemotePermissionOverride : draftLocalPermissionOverride
            if let draft, draft != .inheritGlobal {
                return draft.resolvedForRuntime(isRemote: isRemote)
            }
        }
        return permissionPreset(isRemote: isRemote)
    }

    /// Returns `true` when the active conversation or draft explicitly overrides its global Settings preset.
    public func hasConversationPermissionOverride(
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) -> Bool {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let globalPreset = permissionPreset(isRemote: isRemote)
        let explicit: AgentPermissionPreset?
        if !cid.isEmpty {
            let summaryOverride = summaries.first(where: {
                $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
            })?.permissionPreset
            explicit = conversationPermissionPresets[cid] ?? summaryOverride
        } else {
            explicit = isRemote ? draftRemotePermissionOverride : draftLocalPermissionOverride
        }
        guard let explicit, explicit != .inheritGlobal else { return false }
        return explicit.resolvedForRuntime(isRemote: isRemote) != globalPreset
    }

    /// Ingests authoritative `annotations.permissionPreset` values from live summary updates.
    public func syncConversationPermissionPresetsFromSummaries(_ items: [CascadeSummary]) {
        for summary in items {
            guard summary.hasAuthoritativeAnnotations || summary.permissionPreset != nil else { continue }
            if let incoming = summary.permissionPreset, incoming != .inheritGlobal {
                conversationPermissionPresets[summary.cascadeId] = incoming
            } else if summary.hasAuthoritativeAnnotations {
                conversationPermissionPresets.removeValue(forKey: summary.cascadeId)
            }
        }
    }

    public func markPermissionsHostDisconnected() {
        isSyncingPermissions = false
        localPermissionSyncedFromHost = false
        remotePermissionSyncedFromHost = false
    }

    public func resolveOnlineDesktopTargetForPermissions(
        instanceUuidOverride: String? = nil
    ) -> (instanceUuid: String?, hostName: String)? {
        if activeHost.channel != .cloudRelay {
            guard isLiveBackendConnected || activeHost.isOnline else { return nil }
            let uuid = instanceUuidOverride
                ?? ((activeHost.instanceId.isEmpty || activeHost.instanceId == "unpaired") ? nil : activeHost.instanceId)
            return (uuid, activeHost.hostname)
        }
        let reachable = availableRelayInstances.filter(\.status.isReachable)
        if let override = instanceUuidOverride, !override.isEmpty,
           let matched = reachable.first(where: { $0.uuid == override }) {
            return (matched.uuid, matched.name)
        }
        if case .localHost(let selectedId, let selectedName) = selectedHostScope {
            if let matched = reachable.first(where: {
                $0.uuid == selectedId || $0.name == selectedName || $0.sameHostFamily(as: selectedName)
            }) {
                return (matched.uuid, matched.name)
            }
            if activeHost.isOnline && activeHost.instanceId == selectedId {
                return (activeHost.instanceId, activeHost.hostname)
            }
            return nil
        }
        if let activeMatch = reachable.first(where: { $0.uuid == activeHost.instanceId }) ?? reachable.first {
            return (activeMatch.uuid, activeMatch.name)
        }
        if isLiveBackendConnected && activeHost.isOnline && !activeHost.instanceId.isEmpty && activeHost.instanceId != "unpaired" {
            return (activeHost.instanceId, activeHost.hostname)
        }
        return nil
    }

    /// Applies a fetched `SyncedPermissionSettingsSnapshot` into store state and persists last-known local cache.
    public func applySyncedPermissionSnapshot(_ snapshot: SyncedPermissionSettingsSnapshot) {
        if snapshot.localSyncedFromHost, let rawLocal = snapshot.localPreset {
            let resolvedLocal = rawLocal.resolvedForRuntime(isRemote: false)
            localPermissionPreset = resolvedLocal
            appearancePreferences.globalPermissionPreset = resolvedLocal
            appearancePreferences.terminalSandboxEnabled = resolvedLocal.usesTerminalSandbox
            if !isVerificationMode {
                preferencesStore.set(resolvedLocal.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
            localPermissionSyncedFromHost = true
        }
        if snapshot.remoteSyncedFromHost, let rawRemote = snapshot.remotePreset {
            let resolvedRemote = rawRemote.resolvedForRuntime(isRemote: true)
            remotePermissionPreset = resolvedRemote
            if !isVerificationMode {
                preferencesStore.set(resolvedRemote.rawValue, forKey: Self.remotePermissionDefaultsKey)
            }
            remotePermissionSyncedFromHost = true
        }
        if let name = snapshot.hostName, !name.isEmpty {
            syncedPermissionHostName = name
        }
        if snapshot.localSyncedFromHost || snapshot.remoteSyncedFromHost {
            permissionSyncError = nil
        }
        isSyncingPermissions = false
    }

    /// Pulls synced global `This Computer` (`JetboxReadUserConfig`/`JetboxSubscribeToState`) and
    /// `Remote` (`GetPermissionSettings`) presets from the paired Desktop host.
    public func refreshPermissionSettings(instanceUuidOverride: String? = nil) async {
        guard !isVerificationMode || hasPairedBackend || isLiveBackendConnected else { return }
        guard let target = resolveOnlineDesktopTargetForPermissions(instanceUuidOverride: instanceUuidOverride) else {
            markPermissionsHostDisconnected()
            return
        }
        guard kmpEngine != nil || rpcClient != nil else {
            markPermissionsHostDisconnected()
            return
        }
        isSyncingPermissions = true
        permissionSyncError = nil
        do {
            let snapshot: SyncedPermissionSettingsSnapshot?
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                snapshot = try await engine.fetchSyncedPermissionSettings(instanceUuidOverride: target.instanceUuid)
            } else if let client = rpcClient {
                snapshot = try await client.fetchSyncedPermissionSettings(
                    instanceUuidOverride: target.instanceUuid,
                    originHostName: target.hostName
                )
            } else {
                snapshot = nil
            }
            if let snapshot {
                applySyncedPermissionSnapshot(snapshot)
            } else {
                isSyncingPermissions = false
            }
        } catch is CancellationError {
            isSyncingPermissions = false
        } catch {
            isSyncingPermissions = false
            permissionSyncError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        }
    }

    /// Updates global `This Computer` (`isRemote = false`) or `Remote` (`isRemote = true`) permission preset.
    /// In live mode, syncs to the paired Desktop host (`JetboxWriteState` / `UpdatePermissionSettings`) and
    /// rolls back with a transparent inline error if the paired PC is offline or rejects the write.
    @discardableResult
    public func updateGlobalPermissionPreset(
        _ preset: AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String? = nil
    ) async -> Bool {
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        if !isLive {
            setActivePermissionPreset(resolved, isRemoteOverride: isRemote)
            permissionSyncError = nil
            return true
        }
        guard let target = resolveOnlineDesktopTargetForPermissions(instanceUuidOverride: instanceUuidOverride),
              (kmpEngine != nil || rpcClient != nil) else {
            let offlineMsg = appearancePreferences.language.t(
                "Paired Mac/PC is offline. Connect it to sync permission settings.",
                "已配对的 Mac/PC 当前离线，连接后才能同步修改权限设置。"
            )
            permissionSyncError = offlineMsg
            presentCompatibilityNotice(offlineMsg)
            return false
        }

        let previousLocal = localPermissionPreset
        let previousRemote = remotePermissionPreset
        let previousAppearance = appearancePreferences

        permissionSyncError = nil
        if isRemote {
            remotePermissionPreset = resolved
            isUpdatingRemotePermission = true
        } else {
            localPermissionPreset = resolved
            appearancePreferences.globalPermissionPreset = resolved
            appearancePreferences.terminalSandboxEnabled = resolved.usesTerminalSandbox
            isUpdatingLocalPermission = true
        }

        do {
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                let res = try await engine.updateGlobalPermissionPreset(
                    resolved,
                    isRemote: isRemote,
                    instanceUuidOverride: target.instanceUuid
                )
                if !res.succeeded {
                    let msg = res.errorMessage ?? appearancePreferences.language.t(
                        "Failed to sync permission settings with Mac/PC.",
                        "同步权限设置到 Mac/PC 失败。"
                    )
                    if isRemote {
                        remotePermissionPreset = previousRemote
                        isUpdatingRemotePermission = false
                    } else {
                        localPermissionPreset = previousLocal
                        appearancePreferences = previousAppearance
                        isUpdatingLocalPermission = false
                    }
                    permissionSyncError = msg
                    presentCompatibilityNotice(msg)
                    return false
                }
            } else if let client = rpcClient {
                if isRemote {
                    try await client.writeRemotePermissionPreset(resolved, instanceUuidOverride: target.instanceUuid)
                } else {
                    try await client.writeLocalPermissionPreset(resolved, instanceUuidOverride: target.instanceUuid)
                }
                await refreshHostCapabilitiesFromClient()
            }

            if isRemote {
                isUpdatingRemotePermission = false
                remotePermissionSyncedFromHost = true
                preferencesStore.set(resolved.rawValue, forKey: Self.remotePermissionDefaultsKey)
            } else {
                isUpdatingLocalPermission = false
                localPermissionSyncedFromHost = true
                preferencesStore.set(resolved.rawValue, forKey: Self.localPermissionDefaultsKey)
                saveAppearancePreferences()
            }
            syncedPermissionHostName = target.hostName
            permissionSyncError = nil
            return true
        } catch is CancellationError {
            if isRemote {
                remotePermissionPreset = previousRemote
                isUpdatingRemotePermission = false
            } else {
                localPermissionPreset = previousLocal
                appearancePreferences = previousAppearance
                isUpdatingLocalPermission = false
            }
            return false
        } catch {
            if isRemote {
                remotePermissionPreset = previousRemote
                isUpdatingRemotePermission = false
            } else {
                localPermissionPreset = previousLocal
                appearancePreferences = previousAppearance
                isUpdatingLocalPermission = false
            }
            let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            permissionSyncError = formatted
            await handleLiveCapabilityWriteError(
                error,
                capability: .permissionPreset,
                fallbackActionLabel: "Syncing permission settings"
            )
            return false
        }
    }

    /// Selects a per-conversation permission preset (or new-conversation draft override) without mutating global Settings.
    /// Existing conversations write `UpdateConversationAnnotations(annotations.permissionPreset)` with rollback on error.
    @discardableResult
    public func updateConversationPermissionPreset(
        _ preset: AgentPermissionPreset,
        for cascadeId: String? = nil,
        isRemoteOverride: Bool? = nil
    ) async -> Bool {
        let isRemote = isRemoteOverride ?? isActiveSessionCloud
        let resolved = preset.resolvedForRuntime(isRemote: isRemote)
        let cid = (cascadeId ?? activeCascadeId).trimmingCharacters(in: .whitespacesAndNewlines)
        let globalPreset = permissionPreset(isRemote: isRemote)
        let nextOverride: AgentPermissionPreset? = (resolved == globalPreset) ? nil : resolved

        let isDraft = cid.isEmpty || cid.hasPrefix("cas-") || cid.hasPrefix("cascade-new-")
        if isDraft {
            if isRemote {
                draftRemotePermissionOverride = nextOverride
            } else {
                draftLocalPermissionOverride = nextOverride
            }
            if !cid.isEmpty {
                if let nextOverride {
                    conversationPermissionPresets[cid] = nextOverride
                } else {
                    conversationPermissionPresets.removeValue(forKey: cid)
                }
                if let idx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[idx].permissionPreset = nextOverride
                }
            }
            permissionSyncError = nil
            return true
        }

        let previousOverride = conversationPermissionPresets[cid]
        let summaryIdx = summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let previousSummaryPreset = summaryIdx.map { summaries[$0].permissionPreset } ?? nil
        let targetOriginUuid = summaryIdx.flatMap { summaries[$0].originInstanceUuid }

        if let nextOverride {
            conversationPermissionPresets[cid] = nextOverride
        } else {
            conversationPermissionPresets.removeValue(forKey: cid)
        }
        if let summaryIdx {
            summaries[summaryIdx].permissionPreset = nextOverride
            summaries[summaryIdx].hasAuthoritativeAnnotations = true
        }

        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard isLive, (kmpEngine != nil || rpcClient != nil) else {
            return true
        }

        do {
            if let engine = kmpEngine, engine.supportsNativePermissionSync {
                let res = try await engine.updateConversationPermissionPreset(
                    cascadeId: cid,
                    preset: resolved,
                    isRemote: isRemote,
                    instanceUuidOverride: targetOriginUuid
                )
                if !res.succeeded {
                    if let previousOverride {
                        conversationPermissionPresets[cid] = previousOverride
                    } else {
                        conversationPermissionPresets.removeValue(forKey: cid)
                    }
                    if let summaryIdx {
                        summaries[summaryIdx].permissionPreset = previousSummaryPreset
                    }
                    let msg = res.errorMessage ?? appearancePreferences.language.t(
                        "Failed to update conversation permission preset.",
                        "更新当前对话权限失败。"
                    )
                    permissionSyncError = msg
                    presentCompatibilityNotice(msg)
                    return false
                }
            } else if let client = rpcClient {
                try await client.setConversationPermissionPresetAnnotation(
                    cascadeId: cid,
                    preset: nextOverride,
                    instanceUuidOverride: targetOriginUuid
                )
                await refreshHostCapabilitiesFromClient()
            }
            permissionSyncError = nil
            return true
        } catch is CancellationError {
            if let previousOverride {
                conversationPermissionPresets[cid] = previousOverride
            } else {
                conversationPermissionPresets.removeValue(forKey: cid)
            }
            if let summaryIdx {
                summaries[summaryIdx].permissionPreset = previousSummaryPreset
            }
            return false
        } catch {
            if let previousOverride {
                conversationPermissionPresets[cid] = previousOverride
            } else {
                conversationPermissionPresets.removeValue(forKey: cid)
            }
            if let summaryIdx {
                summaries[summaryIdx].permissionPreset = previousSummaryPreset
            }
            permissionSyncError = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            await handleLiveCapabilityWriteError(
                error,
                capability: .conversationAnnotations,
                fallbackActionLabel: "Updating conversation permission preset"
            )
            return false
        }
    }

    public func setConversationPermissionPreset(_ preset: AgentPermissionPreset, for cascadeId: String? = nil) {
        let cid = cascadeId ?? activeCascadeId
        let previousPreset = conversationPermissionPresets[cid]
        if preset == .inheritGlobal {
            conversationPermissionPresets.removeValue(forKey: cid)
        } else {
            conversationPermissionPresets[cid] = preset
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let clientRef = rpcClient
        if !cid.isEmpty, let clientRef {
            Task { [weak self] in
                do {
                    try await clientRef.setConversationPermissionPreset(cascadeId: cid, preset: preset)
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    guard let self, isLive else { return }
                    if let previousPreset {
                        self.conversationPermissionPresets[cid] = previousPreset
                    } else {
                        self.conversationPermissionPresets.removeValue(forKey: cid)
                    }
                    await self.handleLiveCapabilityWriteError(
                        error,
                        capability: .permissionPreset,
                        fallbackActionLabel: "Updating permission preset"
                    )
                }
            }
        }
    }

    public func addPermissionRule(_ rule: PermissionRuleEntry) {
        if !permissionRules.contains(where: { $0.formattedRule == rule.formattedRule && $0.list == rule.list }) {
            permissionRules.append(rule)
        }
    }

    public func removePermissionRule(id: String) {
        permissionRules.removeAll { $0.id == id }
    }

    // MARK: - Persistent Sidebar Collapse & Appearance Preferences

    public static let pinnedSectionCollapseId: String = "__pinned__"

    public var isPinnedSectionCollapsed: Bool {
        isProjectCollapsed(Self.pinnedSectionCollapseId)
    }

    public func togglePinnedSectionCollapsedPersisted() {
        toggleProjectCollapsedPersisted(Self.pinnedSectionCollapseId)
    }

    public func isProjectCollapsed(_ projectId: String) -> Bool {
        appearancePreferences.collapsedProjectIds.contains(projectId)
    }

    public func toggleProjectCollapsedPersisted(_ projectId: String) {
        if appearancePreferences.collapsedProjectIds.contains(projectId) {
            appearancePreferences.collapsedProjectIds.remove(projectId)
        } else {
            appearancePreferences.collapsedProjectIds.insert(projectId)
        }
        if let idx = projects.firstIndex(where: { $0.id == projectId }) {
            projects[idx].isExpandedInHome = !appearancePreferences.collapsedProjectIds.contains(projectId)
        }
        if !isVerificationMode {
            saveAppearancePreferences()
        }
    }

    public func isProjectPinned(_ projectId: String) -> Bool {
        appearancePreferences.pinnedProjectIds.contains(projectId)
    }

    public func toggleProjectPinnedPersisted(_ projectId: String) {
        guard !projectId.isEmpty else { return }
        if appearancePreferences.pinnedProjectIds.contains(projectId) {
            appearancePreferences.pinnedProjectIds.remove(projectId)
        } else {
            appearancePreferences.pinnedProjectIds.insert(projectId)
        }
        if !isVerificationMode {
            saveAppearancePreferences()
        }
    }

    public func setAppearanceMode(_ mode: AppAppearanceMode) {
        hasModifiedAppearanceModeInSession = true
        appearancePreferences.appearanceMode = mode
        preferencesStore.set(mode.rawValue, forKey: Self.appearanceModeDefaultsKey)
        saveAppearancePreferences()
    }

    public func setAppLanguage(_ language: AppLanguage) {
        hasModifiedLanguageInSession = true
        appearancePreferences.language = language
        if !isVerificationMode {
            preferencesStore.set(language.rawValue, forKey: Self.appLanguageDefaultsKey)
            saveAppearancePreferences()
            Task.detached(priority: .utility) {
                SharedAppGroupLanguageStore.save(language)
            }
        }
    }

    public func saveAppearancePreferences() {
        let snapshot = appearancePreferences
        preferencesStore.set(snapshot.appearanceMode.rawValue, forKey: Self.appearanceModeDefaultsKey)
        preferencesStore.set(snapshot.language.rawValue, forKey: Self.appLanguageDefaultsKey)
        let storeRef = projectionStore
        let isVerify = isVerificationMode
        Task {
            await storeRef.saveAppearancePreferences(snapshot)
            if !isVerify {
                SharedAppGroupLanguageStore.save(snapshot.language)
            }
        }
    }

    public func loadPersistedV233Preferences() async {
        if var prefs = await projectionStore.loadAppearancePreferences() {
            if isVerificationMode {
                prefs.collapsedProjectIds = []
                prefs.pinnedProjectIds = []
            }
            if hasModifiedAppearanceModeInSession {
                prefs.appearanceMode = appearancePreferences.appearanceMode
            } else {
                preferencesStore.set(prefs.appearanceMode.rawValue, forKey: Self.appearanceModeDefaultsKey)
            }
            if hasModifiedLanguageInSession {
                prefs.language = appearancePreferences.language
            } else if let savedLangRaw = preferencesStore.string(forKey: Self.appLanguageDefaultsKey) {
                prefs.language = AppLanguage.fromTag(savedLangRaw)
            } else {
                preferencesStore.set(prefs.language.rawValue, forKey: Self.appLanguageDefaultsKey)
            }
            if preferencesStore.string(forKey: Self.localPermissionDefaultsKey) != nil {
                prefs.globalPermissionPreset = localPermissionPreset
                prefs.terminalSandboxEnabled = localPermissionPreset.usesTerminalSandbox
            } else if prefs.globalPermissionPreset != .inheritGlobal {
                localPermissionPreset = prefs.globalPermissionPreset
                preferencesStore.set(localPermissionPreset.rawValue, forKey: Self.localPermissionDefaultsKey)
            }
            appearancePreferences = prefs
            if !isVerificationMode {
                let syncedLanguage = prefs.language
                Task.detached(priority: .utility) {
                    SharedAppGroupLanguageStore.save(syncedLanguage)
                }
            }
            for idx in projects.indices {
                projects[idx].isExpandedInHome = !prefs.collapsedProjectIds.contains(projects[idx].id)
            }
        }
        if !isVerificationMode, !hasModifiedDisplayOptionsInSession,
           let savedDisplayOptions = await projectionStore.loadDisplayOptions() {
            displayOptions = savedDisplayOptions
            kmpEngine?.setAutoPinOnMessage(savedDisplayOptions.autoPinOnMessage)
        }
        if !isVerificationMode, let cachedCatalog = await projectionStore.loadModelCatalog(), !hasLiveModelCatalog {
            applyModelCatalogResult(cachedCatalog)
        }
        if let quota = await projectionStore.loadUsageQuota() {
            usageQuota = quota
        }
    }


    // MARK: - Live Artifacts, Diff Hydration & Git VCS (Stage / Unstage / Discard / Commit / Push / Quote)

    public func repairStepDetailIfNeeded(
        stepIndex: Int,
        cascadeId: String? = nil
    ) async -> CascadeStep? {
        guard !isVerificationMode, stepIndex >= 0 else { return nil }
        let cid = cascadeId ?? activeCascadeId
        guard !cid.isEmpty,
              (hasPairedBackend || isLiveBackendConnected),
              isDeviceNetworkReachable,
              !isNetworkingSuspended,
              let client = rpcClient else {
            return nil
        }
        let summary = summaries.first(where: { $0.cascadeId == cid })
        guard let repaired = await client.fetchSingleStepDetailJSON(
            cascadeId: cid,
            stepIndex: stepIndex,
            instanceUuidOverride: summary?.originInstanceUuid,
            allowCrossHostFailover: summary?.isCloud == true
        ) else {
            return nil
        }
        var current = stepsByCascadeId[cid] ?? activeSteps
        if let idx = current.firstIndex(where: { $0.stepIndex == stepIndex }) {
            current[idx] = repaired
            stepsByCascadeId[cid] = current
            if !isVerificationMode && current.count > 40 && displayItemsCacheByCascadeId[cid] != nil {
                scheduleOffMainChatProjection(
                    cascadeId: cid,
                    steps: current,
                    includeEmbedHarvest: false,
                    applyStepsToStore: false
                )
            } else {
                displayItemsCacheByCascadeId[cid] = nil
                displayItemsRevisionByCascadeId[cid] = (displayItemsRevisionByCascadeId[cid] ?? 0) &+ 1
            }
        }
        return repaired
    }

    public var effectiveLiveTurnDiffs: [FilePatchDiff] {
        if !activeTurnDiffs.isEmpty {
            return activeTurnDiffs
        }
        guard !isVerificationMode else { return [] }
        return FilePatchDiff.synthesizeFromSteps(activeSteps)
    }

    public func hydrateLiveTurnDiffsFromStepsIfEmpty(for cascadeId: String? = nil) {
        guard !isVerificationMode, activeTurnDiffs.isEmpty else { return }
        let cid = cascadeId ?? activeCascadeId
        let steps = cid.isEmpty ? activeSteps : (stepsByCascadeId[cid] ?? activeSteps)
        let synthesized = FilePatchDiff.synthesizeFromSteps(steps)
        guard !synthesized.isEmpty else { return }
        activeTurnDiffs = synthesized
        applyPendingSelectedDiffFileSelection()
    }

    private func applyPendingSelectedDiffFileSelection() {
        if let requested = pendingSelectedDiffFilePath,
           let matched = activeTurnDiffs.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, requested) }) {
            selectedDiffFileIndex = matched
            pendingSelectedDiffFilePath = nil
        } else {
            selectedDiffFileIndex = min(max(0, selectedDiffFileIndex), max(0, activeTurnDiffs.count - 1))
        }
    }

    public func loadLiveArtifactsAndDiffs(for cascadeId: String? = nil) async {
        guard !isVerificationMode else { return }
        let cid = cascadeId ?? activeCascadeId
        guard !cid.isEmpty else { return }
        let fallbackSteps = stepsByCascadeId[cid] ?? activeSteps
        guard let client = rpcClient else {
            let synthesizedArtifacts = ArtifactSnapshot.mergeUserVisible(remote: [], steps: fallbackSteps)
            activeArtifacts = synthesizedArtifacts
            harvestEmbedResources(from: synthesizedArtifacts)
            if !synthesizedArtifacts.contains(where: { $0.artifactPath == selectedArtifactPath }) {
                selectedArtifactPath = synthesizedArtifacts.first?.artifactPath ?? ""
            }
            hydrateLiveTurnDiffsFromStepsIfEmpty(for: cid)
            return
        }

        isLoadingTurnDiffs = true
        turnDiffLoadFailure = nil
        defer { isLoadingTurnDiffs = false }

        let remoteSnapshots = (try? await client.getArtifactSnapshots(cascadeId: cid)) ?? []
        let mergedArtifacts = ArtifactSnapshot.mergeUserVisible(remote: remoteSnapshots, steps: fallbackSteps)
        activeArtifacts = mergedArtifacts
        harvestEmbedResources(from: mergedArtifacts)
        if !mergedArtifacts.contains(where: { $0.artifactPath == selectedArtifactPath }) {
            selectedArtifactPath = mergedArtifacts.first?.artifactPath ?? ""
        }
        let matchedSummary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        }) ?? activeSummary
        let isCloudConversation = matchedSummary?.isCloud == true
        let cloudLatestTurnStepIndex: Int? = isCloudConversation
            ? fallbackSteps.last(where: { $0.type == .userInput })?.stepIndex
            : nil
        do {
            let diffs = try await client.getTurnDiff(
                cascadeId: cid,
                turnNumber: diffCompareMode == .turn && selectedDiffTurn > 0 ? selectedDiffTurn : nil,
                compareMode: diffCompareMode,
                instanceUuidOverride: matchedSummary?.originInstanceUuid,
                stepIndex: cloudLatestTurnStepIndex,
                isCloudHint: isCloudConversation
            )
            if !diffs.isEmpty {
                activeTurnDiffs = diffs
            } else {
                let synthesized = FilePatchDiff.synthesizeFromSteps(fallbackSteps)
                if !synthesized.isEmpty || (hasPairedBackend || isLiveBackendConnected) {
                    activeTurnDiffs = synthesized
                }
            }
            applyPendingSelectedDiffFileSelection()
            await refreshHostCapabilitiesFromClient()
        } catch {
            turnDiffLoadFailure = DiffLoadFailure.from(
                error,
                unsupportedMessage: activeHostCapabilities.userFacingUnsupportedMessage(for: .turnDiff)
            )
            if activeTurnDiffs.isEmpty {
                let synthesized = FilePatchDiff.synthesizeFromSteps(fallbackSteps)
                if !synthesized.isEmpty {
                    activeTurnDiffs = synthesized
                }
            }
            applyPendingSelectedDiffFileSelection()
            await refreshHostCapabilitiesFromClient()
        }
    }

    public func setDiffCompareMode(_ mode: DiffCompareMode) {
        diffCompareMode = mode
        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) {
            Task { [weak self] in
                await self?.loadLiveArtifactsAndDiffs()
            }
        }
    }

    public func toggleStageDiffFile(at index: Int? = nil) {
        let idx = index ?? selectedDiffFileIndex
        guard activeTurnDiffs.indices.contains(idx) else { return }
        let previousStaged = activeTurnDiffs[idx].isStaged
        activeTurnDiffs[idx].isStaged.toggle()
        let filePath = activeTurnDiffs[idx].filePath
        let nowStaged = activeTurnDiffs[idx].isStaged
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                if nowStaged {
                    try await clientRef.gitStageFile(cascadeId: cid, filePath: filePath)
                } else {
                    try await clientRef.gitUnstageFile(cascadeId: cid, filePath: filePath)
                }
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let revertIdx = self.activeTurnDiffs.firstIndex(where: { $0.filePath == filePath }) {
                    self.activeTurnDiffs[revertIdx].isStaged = previousStaged
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .gitVcs,
                    fallbackActionLabel: nowStaged ? "Staging file" : "Unstaging file"
                )
            }
        }
    }

    public func discardDiffFile(at index: Int? = nil) {
        let idx = index ?? selectedDiffFileIndex
        guard activeTurnDiffs.indices.contains(idx) else { return }
        let removed = activeTurnDiffs.remove(at: idx)
        let previousSelected = selectedDiffFileIndex
        selectedDiffFileIndex = min(selectedDiffFileIndex, max(0, activeTurnDiffs.count - 1))
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.gitDiscardFile(cascadeId: cid, filePath: removed.filePath)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if !self.activeTurnDiffs.contains(where: { $0.filePath == removed.filePath }) {
                    let restoreIdx = min(idx, self.activeTurnDiffs.count)
                    self.activeTurnDiffs.insert(removed, at: restoreIdx)
                    self.selectedDiffFileIndex = min(previousSelected, max(0, self.activeTurnDiffs.count - 1))
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .gitVcs,
                    fallbackActionLabel: "Discarding file changes"
                )
            }
        }
    }

    public func commitDiffChanges() async -> GitCommitResult? {
        let message = gitCommitDraft.message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !message.isEmpty else { return nil }
        let draft = gitCommitDraft
        let cid = activeCascadeId
        let branch = activeSummary?.branchName ?? "main"
        return await performLiveCapabilityWrite(
            capability: .gitVcs,
            actionLabel: "Git commit",
            offlineResult: {
                GitCommitResult(
                    commitSha: String(UUID().uuidString.prefix(7)).lowercased(),
                    commitMessage: message,
                    branchName: branch,
                    pushed: false
                )
            },
            remote: { client in
                try await client.gitCommitChanges(cascadeId: cid, draft: draft)
            },
            onSuccess: { result in
                self.lastCommitResult = result
                self.gitCommitDraft.message = ""
                if draft.includeUnstaged {
                    self.activeTurnDiffs.removeAll()
                } else {
                    self.activeTurnDiffs.removeAll(where: \.isStaged)
                }
                self.selectedDiffFileIndex = 0
            }
        )
    }

    public func pushCurrentDiffBranch() async -> Bool {
        let cid = activeCascadeId
        let branch = activeSummary?.branchName ?? "main"
        return await performLiveCapabilityWrite(
            capability: .gitVcs,
            actionLabel: "Git push",
            offlineResult: { true },
            remote: { client in
                try await client.gitPushBranch(cascadeId: cid, branchName: branch)
            },
            onSuccess: { pushed in
                if pushed, var last = self.lastCommitResult {
                    last.pushed = true
                    self.lastCommitResult = last
                }
            }
        ) ?? false
    }

    public func quoteDiffLinesToComposer(filePath: String, startLine: Int, endLine: Int, snippet: String) {
        let fileName = (filePath as NSString).lastPathComponent
        let rangeLabel = startLine == endLine ? "L\(startLine)" : "L\(startLine)-L\(endLine)"
        let chip = ComposerAttachmentChip(
            kind: .codeQuote,
            label: "\(fileName):\(rangeLabel)",
            targetUri: "\(filePath)#\(rangeLabel)"
        )
        if !composerAttachments.contains(where: { $0.targetUri == chip.targetUri }) {
            composerAttachments.append(chip)
        }
        let cleanSnippet = snippet.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanSnippet.isEmpty {
            let prefix = composerDraftText.isEmpty ? "" : "\n"
            composerDraftText += "\(prefix)Regarding `\(fileName):\(rangeLabel)`:\n```\n\(cleanSnippet)\n```\n"
        }
        activeRoute = .cascadeChat(activeCascadeId)
    }

    public func addImageRegionComment(_ comment: ImageRegionComment) {
        imageRegionComments.append(comment)
    }


    // MARK: - Customizations Hub (Lightweight Remote Plugins & Project Rules/Skills)

    public func openGlobalCustomizations() {
        customizationsPresentationScope = .global
        activeRoute = .rulesAndSkills
    }

    public func openProjectCustomizations(projectId: String) {
        selectProject(projectId)
        let project = projects.first(where: { $0.id == projectId || $0.name == projectId })
            ?? selectedProject
        let isCloud = project?.runtime == .cloud
            || (project.map { AntigravityCloudDetector.isCloudWorkspaceURI($0.workspaceUri) } ?? false)
        customizationsPresentationScope = .project(
            projectId: project?.id ?? projectId,
            projectName: project?.name ?? projectId,
            workspaceUri: project?.workspaceUri,
            originInstanceUuid: project?.originInstanceUuid,
            isCloud: isCloud
        )
        activeRoute = .rulesAndSkills
    }

    private enum CustomizationsDesktopTarget {
        case online(instanceUuid: String?, hostName: String)
        case connecting(hostName: String?)
        case offline(hostName: String?, message: String, canProbe: Bool)
    }

    private var isCustomizationsBackendConnecting: Bool {
        if isConnectingToBackend {
            return true
        }
        if case .connecting = connectionLifecyclePhase {
            return true
        }
        return false
    }

    private func resolveCustomizationsDesktopTarget(
        explicitInstanceUuid: String?
    ) -> CustomizationsDesktopTarget {
        let hasEngine = (kmpEngine?.supportsNativeCustomizations == true)
        guard hasPairedBackend || isLiveBackendConnected else {
            return .offline(
                hostName: nil,
                message: "Connect to Antigravity Desktop to view installed plugins.",
                canProbe: false
            )
        }
        guard isDeviceNetworkReachable else {
            return .offline(
                hostName: nil,
                message: "No internet connection. Reconnect to view installed plugins.",
                canProbe: false
            )
        }
        if activeHost.channel == .cloudRelay && isCloudReauthRequired {
            return .offline(
                hostName: nil,
                message: "Google sign-in expired. Sign in again to view installed plugins.",
                canProbe: false
            )
        }
        if !hasEngine && rpcClient == nil {
            if isCustomizationsBackendConnecting {
                let name = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return .connecting(hostName: name.isEmpty ? nil : name)
            }
            return .offline(
                hostName: nil,
                message: "Connect to Antigravity Desktop to view installed plugins.",
                canProbe: hasPairedBackend
            )
        }

        let fallbackHostName = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        if activeHost.channel != .cloudRelay {
            if isLiveBackendConnected && activeHost.isOnline {
                return .online(
                    instanceUuid: explicitInstanceUuid,
                    hostName: fallbackHostName.isEmpty ? activeHost.hostname : fallbackHostName
                )
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: fallbackHostName.isEmpty ? nil : fallbackHostName)
            }
            let display = fallbackHostName.isEmpty ? "Antigravity Desktop" : fallbackHostName
            return .offline(
                hostName: fallbackHostName.isEmpty ? nil : fallbackHostName,
                message: "\(display) is currently offline. Bring Antigravity Desktop online to view installed plugins.",
                canProbe: true
            )
        }

        let allInstances = availableRelayInstances
        let activeIsSyntheticCloud = activeHost.instanceId.hasPrefix("cloud-")

        if let explicitId = explicitInstanceUuid {
            let matchedById = allInstances.first(where: { $0.uuid == explicitId })
            let knownName: String = {
                if let name = matchedById?.name.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty {
                    return name
                }
                if let hostName = hosts.first(where: { $0.instanceId == explicitId })?.hostname.trimmingCharacters(in: .whitespacesAndNewlines),
                   !hostName.isEmpty {
                    return hostName
                }
                return fallbackHostName
            }()
            if let reachable = resolveReachableRelayInstance(instanceId: explicitId, hostname: knownName) {
                return .online(
                    instanceUuid: reachable.uuid,
                    hostName: reachable.name.isEmpty ? knownName : reachable.name
                )
            }
            if allInstances.isEmpty && isLocalHostOnline(instanceId: explicitId, hostname: knownName) {
                return .online(instanceUuid: explicitId, hostName: knownName)
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: knownName.isEmpty ? nil : knownName)
            }
            let display = knownName.isEmpty ? "Antigravity Desktop" : knownName
            return .offline(
                hostName: knownName.isEmpty ? nil : knownName,
                message: "\(display) is currently offline. Bring Antigravity Desktop online to inspect installed plugins.",
                canProbe: true
            )
        }

        switch selectedHostScope {
        case .localHost(let id, let name):
            let matchedById = allInstances.first(where: { $0.uuid == id })
            let displayName = (matchedById?.name.isEmpty == false) ? matchedById!.name : name
            if let reachable = resolveReachableRelayInstance(instanceId: id, hostname: displayName) {
                return .online(
                    instanceUuid: reachable.uuid,
                    hostName: reachable.name.isEmpty ? displayName : reachable.name
                )
            }
            if allInstances.isEmpty && isLocalHostOnline(instanceId: id, hostname: displayName) && !activeIsSyntheticCloud {
                return .online(instanceUuid: id, hostName: displayName)
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: displayName)
            }
            return .offline(
                hostName: displayName,
                message: "\(displayName) is currently offline. Bring Antigravity Desktop online to inspect installed plugins.",
                canProbe: true
            )

        case .allHosts, .antigravityCloud:
            let preferredReachable = resolveReachableRelayInstance(
                instanceId: activeIsSyntheticCloud ? nil : activeHost.instanceId,
                hostname: activeIsSyntheticCloud ? nil : activeHost.hostname
            ) ?? allInstances.first(where: \.status.isReachable)
            if let preferredReachable {
                return .online(
                    instanceUuid: preferredReachable.uuid,
                    hostName: preferredReachable.name.isEmpty ? fallbackHostName : preferredReachable.name
                )
            }
            if hasAnyOnlineLocalHost && !activeIsSyntheticCloud {
                let onlineHost: RemoteHostInstance? = {
                    if activeHost.isOnline && activeHost.instanceId != "unpaired" && !activeHost.instanceId.hasPrefix("cloud-") {
                        return activeHost
                    }
                    return hosts.first(where: {
                        $0.isOnline && $0.instanceId != "unpaired"
                            && $0.instanceId != "antigravity-cloud"
                            && !$0.instanceId.hasPrefix("cloud-")
                    })
                }()
                let resolvedId = onlineHost?.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
                let resolvedName = onlineHost?.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                return .online(
                    instanceUuid: (resolvedId?.isEmpty == false) ? resolvedId : nil,
                    hostName: (resolvedName?.isEmpty == false) ? resolvedName! : fallbackHostName
                )
            }
            if isCustomizationsBackendConnecting {
                return .connecting(hostName: activeIsSyntheticCloud ? nil : (fallbackHostName.isEmpty ? nil : fallbackHostName))
            }
            return .offline(
                hostName: nil,
                message: "No reachable Antigravity Desktop host is online. Bring Antigravity Desktop online to view installed plugins.",
                canProbe: true
            )
        }
    }

    /// Compact signature representing the effective Desktop host reachability for `scope`.
    /// Used by `CustomizationsSettingsView` so the Plugins page automatically reloads whenever
    /// the target Desktop host finishes connecting, comes online, rotates UUID, or changes scope.
    public func customizationsConnectivityKey(for scope: CustomizationsPresentationScope) -> String {
        let scopeKey = scope.scopeKey
        if case .project(_, _, let wsUri, _, let isCloud) = scope,
           isCloud || (wsUri.map { AntigravityCloudDetector.isCloudWorkspaceURI($0) } ?? false) {
            return "\(scopeKey)|cloud"
        }
        var explicitInstanceUuid: String? = nil
        if case .project(_, _, _, let originUuid, _) = scope {
            let cleaned = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !cleaned.isEmpty {
                explicitInstanceUuid = cleaned
            }
        }
        let targetState: String
        switch resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid) {
        case .online(let instanceUuid, let hostName):
            targetState = "online:\(instanceUuid ?? hostName)"
        case .connecting(let hostName):
            targetState = "connecting:\(hostName ?? "")"
        case .offline(let hostName, _, _):
            targetState = "offline:\(hostName ?? "")"
        }
        return "\(scopeKey)|\(targetState)"
    }

    public func refreshCustomizations(
        scope: CustomizationsPresentationScope? = nil,
        probeIfOffline: Bool = false
    ) async {
        let effectiveScope = scope ?? customizationsPresentationScope
        let scopeKey = effectiveScope.scopeKey

        if isVerificationMode && !hasPairedBackend {
            customizationsLoadPhase = .loaded
            isRefreshingCustomizations = false
            return
        }

        if case .project(_, _, let wsUri, _, let isCloud) = effectiveScope,
           isCloud || (wsUri.map { AntigravityCloudDetector.isCloudWorkspaceURI($0) } ?? false) {
            customizations = .empty
            customizationsLoadPhase = .disconnected
            customizationsHostName = "Cloud"
            customizationsScopeKey = scopeKey
            customizationsErrorMessage = "Cloud workspaces do not expose local Desktop plugin inventory. Manage plugins in Antigravity Desktop → Plugins."
            isRefreshingCustomizations = false
            return
        }

        var explicitInstanceUuid: String?
        var workspaceUris: [String] = []
        if case .project(_, _, let wsUri, let originUuid, _) = effectiveScope {
            if let cleanedUri = wsUri?.trimmingCharacters(in: .whitespacesAndNewlines),
               !cleanedUri.isEmpty,
               !AntigravityCloudDetector.isCloudWorkspaceURI(cleanedUri) {
                workspaceUris = [cleanedUri]
            }
            if let cleanedOrigin = originUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !cleanedOrigin.isEmpty {
                explicitInstanceUuid = cleanedOrigin
            }
        }

        var target = resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid)
        if case .offline(let offlineHostName, _, let canProbe) = target,
           canProbe,
           probeIfOffline {
            customizationsLoadPhase = .loading
            customizationsErrorMessage = nil
            if let offlineHostName, !offlineHostName.isEmpty {
                customizationsHostName = offlineHostName
            }
            customizationsScopeKey = scopeKey
            isRefreshingCustomizations = true
            await reconnectNow(userInitiated: true)
            target = resolveCustomizationsDesktopTarget(explicitInstanceUuid: explicitInstanceUuid)
        }

        let targetInstanceUuid: String?
        let targetHostName: String
        switch target {
        case .connecting(let pendingHostName):
            let scopeOrHostChanged = customizationsScopeKey != scopeKey
                || (pendingHostName != nil && customizationsHostName != pendingHostName)
            if scopeOrHostChanged {
                customizations = .empty
            }
            customizationsLoadPhase = .loading
            customizationsErrorMessage = nil
            if let pendingHostName, !pendingHostName.isEmpty {
                customizationsHostName = pendingHostName
            }
            customizationsScopeKey = scopeKey
            isRefreshingCustomizations = true
            return

        case .offline(let offlineHostName, let message, _):
            customizations = .empty
            customizationsLoadPhase = .disconnected
            customizationsHostName = offlineHostName
            customizationsScopeKey = scopeKey
            customizationsErrorMessage = message
            isRefreshingCustomizations = false
            return

        case .online(let resolvedUuid, let resolvedHostName):
            targetInstanceUuid = resolvedUuid
            targetHostName = resolvedHostName
        }

        let scopeOrHostChanged = customizationsScopeKey != scopeKey || customizationsHostName != targetHostName
        if scopeOrHostChanged {
            customizations = .empty
        }
        customizationsLoadPhase = .loading
        customizationsErrorMessage = nil
        customizationsHostName = targetHostName
        customizationsScopeKey = scopeKey
        isRefreshingCustomizations = true

        do {
            let fetched: CustomizationsCatalog
            if let engine = kmpEngine, engine.supportsNativeCustomizations {
                fetched = try await engine.fetchCustomizationsCatalog(
                    workspaceUris: workspaceUris,
                    instanceUuidOverride: targetInstanceUuid
                )
            } else if let client = rpcClient {
                fetched = try await client.fetchCustomizationsCatalog(
                    workspaceUris: workspaceUris,
                    instanceUuidOverride: targetInstanceUuid
                )
            } else {
                fetched = .empty
            }
            customizations = fetched
            customizationsLoadPhase = .loaded
            customizationsErrorMessage = nil
            isRefreshingCustomizations = false
            hasLiveCustomizationsCatalog = true
            await refreshHostCapabilitiesFromClient()
        } catch is CancellationError {
            isRefreshingCustomizations = false
        } catch {
            let isUnimplemented = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
            customizations = .empty
            customizationsLoadPhase = isUnimplemented ? .unsupported : .error
            customizationsErrorMessage = isUnimplemented
                ? "Remote plugin inventory is not supported by \(targetHostName)."
                : ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            isRefreshingCustomizations = false
            await refreshHostCapabilitiesFromClient()
        }
    }

    /// Refreshes live Desktop slash commands from upstream `GetSlashCommands`, `GetAllWorkflows`,
    /// and `ListMcpPrompts` (throttled per host/workspace unless `force == true`).
    public func refreshSlashCommands(
        workspaceUris: [String] = [],
        cascadeId: String? = nil,
        instanceUuidOverride: String? = nil,
        force: Bool = false
    ) async {
        guard !isVerificationMode else { return }
        let cleanedUris: [String] = {
            let explicit = workspaceUris
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
            if !explicit.isEmpty { return explicit }
            return workspaces
                .map { $0.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
                .prefix(4)
                .map { $0 }
        }()
        let hostKey = instanceUuidOverride ?? activeHost.instanceId
        let scopeKey = "\(hostKey)|\(cleanedUris.joined(separator: ","))"
        if !force,
           lastSlashCommandsScopeKey == scopeKey,
           let lastDate = lastSlashCommandsFetchDate,
           Date().timeIntervalSince(lastDate) < 60.0 {
            return
        }
        do {
            let fetched: [SlashCommandItem]?
            if let engine = kmpEngine, engine.supportsNativeCustomizations {
                fetched = try await engine.fetchSlashCommands(
                    workspaceUris: cleanedUris,
                    cascadeId: cascadeId,
                    instanceUuidOverride: instanceUuidOverride
                )
            } else if let client = rpcClient {
                fetched = try await client.fetchSlashCommands(
                    workspaceUris: cleanedUris,
                    cascadeId: cascadeId,
                    instanceUuidOverride: instanceUuidOverride
                )
            } else {
                fetched = nil
            }
            lastSlashCommandsScopeKey = scopeKey
            lastSlashCommandsFetchDate = Date()
            if let fetched {
                liveSlashCommands = fetched
            }
        } catch is CancellationError {
            return
        } catch {
            // Best-effort read; keep fallback commands cleanly.
        }
    }

    public func restartMcpServer(_ serverName: String) {
        let previousServer = customizations.mcpServers.first(where: { $0.name == serverName })
        if let idx = customizations.mcpServers.firstIndex(where: { $0.name == serverName }) {
            customizations.mcpServers[idx].state = .connected
            customizations.mcpServers[idx].errorMessage = nil
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.restartMcpServer(serverName: serverName)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousServer,
                   let idx = self.customizations.mcpServers.firstIndex(where: { $0.name == serverName }) {
                    self.customizations.mcpServers[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    fallbackActionLabel: "Restarting MCP server"
                )
            }
        }
    }

    public func togglePlugin(_ pluginId: String, isEnabled: Bool) {
        let previousPlugin = customizations.plugins.first(where: { $0.id == pluginId })
        if let idx = customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
            customizations.plugins[idx].isEnabled = isEnabled
        }
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let engineRef = (kmpEngine?.supportsNativeCustomizations == true) ? kmpEngine : nil
        let clientRef = rpcClient
        guard engineRef != nil || clientRef != nil else { return }
        Task { [weak self] in
            do {
                if let engineRef {
                    try await engineRef.togglePlugin(
                        pluginId: pluginId,
                        isEnabled: isEnabled,
                        instanceUuidOverride: nil
                    )
                } else if let clientRef {
                    try await clientRef.togglePlugin(
                        pluginId: pluginId,
                        isEnabled: isEnabled,
                        instanceUuidOverride: nil
                    )
                }
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousPlugin,
                   let idx = self.customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
                    self.customizations.plugins[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    fallbackActionLabel: "Updating plugin"
                )
            }
        }
    }

    public func installPlugin(_ pluginId: String) {
        let previousPlugin = customizations.plugins.first(where: { $0.id == pluginId })
        if let idx = customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
            customizations.plugins[idx].isInstalled = true
            customizations.plugins[idx].isEnabled = true
        }
        let snapshot = customizations
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let clientRef = rpcClient
        Task { [weak self] in
            await storeRef.saveCustomizations(snapshot)
            guard let clientRef else { return }
            do {
                try await clientRef.installMarketplacePlugin(pluginId: pluginId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousPlugin,
                   let idx = self.customizations.plugins.firstIndex(where: { $0.id == pluginId }) {
                    self.customizations.plugins[idx] = prev
                    await storeRef.saveCustomizations(self.customizations)
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .customizationsCatalog,
                    fallbackActionLabel: "Installing plugin"
                )
            }
        }
    }


    // MARK: - Live Activity & Share Extension Shared Bridge Reconciliation

    public func consumePendingLiveActivityActions() async {
        let actions = await SharedAppGroupBridge.shared.drainLiveActivityActions()
        guard !actions.isEmpty else { return }
        for action in actions {
            if !action.cascadeId.isEmpty {
                activeCascadeId = action.cascadeId
            }
            switch action.kind {
            case .approveWithFaceID:
                approveWaitingCommandWithFaceID(stepIndex: action.stepIndex > 0 ? action.stepIndex : nil)
            case .deny:
                denyWaitingCommand(stepIndex: action.stepIndex > 0 ? action.stepIndex : nil)
            case .stopTurn:
                stopActiveCascadeStreaming()
            }
        }
    }

    public func consumePendingSharePayload(id: String? = nil) async -> Bool {
        guard let payload = await SharedAppGroupBridge.shared.consumeSharePayload(id: id) else {
            return false
        }
        var parts: [String] = []
        if !payload.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            parts.append(payload.text.trimmingCharacters(in: .whitespacesAndNewlines))
        }
        if let urlStr = payload.urlString, !urlStr.isEmpty {
            parts.append(urlStr)
            composerAttachments.append(
                ComposerAttachmentChip(kind: .genericFile, label: urlStr, targetUri: urlStr)
            )
        }
        if let fname = payload.fileName, !fname.isEmpty {
            composerAttachments.append(
                ComposerAttachmentChip(kind: .genericFile, label: fname, targetUri: "share://\(fname)")
            )
        }
        let joined = parts.joined(separator: "\n")
        if !joined.isEmpty {
            composerDraftText = composerDraftText.isEmpty ? joined : "\(composerDraftText)\n\(joined)"
        }
        if activeCascadeId.isEmpty, let first = summaries.first {
            activeCascadeId = first.cascadeId
        }
        if !activeCascadeId.isEmpty {
            activeRoute = .cascadeChat(activeCascadeId)
        }
        return true
    }

    /// Evaluates NotificationPolicy on a status transition and emits a local notification payload when eligible.
    public func evaluateNotificationTransition(
        cascadeId: String,
        title: String,
        previousStatus: CortexStepStatus,
        newStatus: CortexStepStatus,
        stepCount: Int = 1,
        pendingActionPreview: String? = nil
    ) {
        guard !isVerificationMode else { return }
        let wasManualStop = manuallyCancelledCascadeIds.contains(cascadeId)
            || manuallyCancelledCascadeIds.contains(where: { AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId) })
        if wasManualStop && (newStatus == .cancelled || newStatus == .done || newStatus == .unspecified) {
            manuallyCancelledCascadeIds = manuallyCancelledCascadeIds.filter {
                $0 != cascadeId && !AntigravityCloudDetector.matchesCascadeIdentifier($0, cascadeId)
            }
        }
        guard NotificationPolicy.shouldNotify(
            previousStatus: previousStatus,
            newStatus: newStatus,
            wasManuallyCancelled: wasManualStop,
            preferences: appearancePreferences
        ) else {
            if newStatus != .waiting && newStatus != .blocked {
                lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cascadeId)
            }
            return
        }

        let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        })
        let waitingStep = stepsByCascadeId[cascadeId]?.last(where: {
            $0.status == .waiting || $0.status == .blocked
        })
        let resolvedPreview: String? = [
            pendingActionPreview,
            waitingStep?.runCommand?.proposedCommandLine,
            waitingStep?.runCommand?.commandLine,
            waitingStep?.effectiveRequestedInteraction?.runCommand?.proposedCommandLine,
            waitingStep?.effectiveRequestedInteraction?.askQuestion?.question,
            waitingStep?.effectiveRequestedInteraction?.permission.map { "\($0.action)(\($0.target))" },
            waitingStep?.effectiveRequestedInteraction?.rawSummary,
            summary?.pendingInteractionTitle
        ]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty })

        let signature = "\(newStatus.jsonName)|\(stepCount)|\(resolvedPreview ?? "")"
        if lastNotifiedAlertSignatureByCascadeId[cascadeId] == signature {
            return
        }
        lastNotifiedAlertSignatureByCascadeId[cascadeId] = signature

        let isZh = Locale.preferredLanguages.first?.lowercased().hasPrefix("zh") == true
        let isApproval = (newStatus == .waiting || newStatus == .blocked)
        let body: String
        switch newStatus {
        case .waiting, .blocked:
            if let resolvedPreview, !resolvedPreview.isEmpty {
                body = isZh ? "需要你确认：\(resolvedPreview)" : "Confirmation required: \(resolvedPreview)"
            } else {
                body = isZh ? "\(title) 需要你确认后继续" : "Approval or input required in \(title)"
            }
        case .done, .unspecified:
            body = isZh ? "\(title) 已完成" : "Agent finished working on \(title)"
        case .error:
            body = isZh ? "\(title) 执行出错" : "Run encountered an error in \(title)"
        default:
            body = isZh ? "\(title) 状态已更新" : "Status updated in \(title)"
        }
        let eventId = UUID().uuidString
        let resolvedStepIndex = waitingStep?.stepIndex ?? max(1, summary?.currentStepIndex ?? stepCount)
        let resolvedTotalSteps = max(summary?.totalSteps ?? 1, resolvedStepIndex)
        let structuredEvent = LocalNotificationEvent(
            id: eventId,
            cascadeId: cascadeId,
            title: title,
            body: body,
            newStatus: newStatus,
            isApproval: isApproval,
            stepIndex: resolvedStepIndex,
            totalSteps: resolvedTotalSteps,
            pendingActionPreview: resolvedPreview
        )
        lastNotificationEvent = (id: eventId, title: title, body: body, cascadeId: cascadeId)
        onLocalNotificationEvent?(structuredEvent)
    }

    internal func isActivelyViewingCascadeInForeground(_ cascadeId: String) -> Bool {
        guard isAppInForeground else { return false }
        if case .cascadeChat(let openId) = activeRoute, !openId.isEmpty {
            return openId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier(openId, cascadeId)
        }
        return false
    }

    internal func processSummaryNotificationTransitions(
        _ transitions: [(previous: CascadeSummary?, updated: CascadeSummary)]
    ) {
        guard !isVerificationMode, !transitions.isEmpty else { return }
        for item in transitions {
            let updated = item.updated
            guard !updated.isArchived else { continue }
            let cid = updated.cascadeId
            guard !cid.isEmpty else { continue }
            let prevStatus: CortexStepStatus
            if let previous = item.previous {
                guard previous.status != updated.status else { continue }
                prevStatus = previous.status
            } else {
                guard updated.status == .waiting || updated.status == .blocked else { continue }
                prevStatus = .inProgress
            }
            if isActivelyViewingCascadeInForeground(cid) {
                continue
            }
            evaluateNotificationTransition(
                cascadeId: cid,
                title: updated.title,
                previousStatus: prevStatus,
                newStatus: updated.status,
                stepCount: updated.stepCount,
                pendingActionPreview: updated.pendingInteractionTitle
            )
        }
    }

}
