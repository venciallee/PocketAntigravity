import Foundation

/// Project workspace creation, scoped conversations, and Antigravity 2.0 native Automations sidecars.
extension AntigravitySessionStore {
    // MARK: - Project Creation & Scoped Conversation Actions (`UE05`)

    @discardableResult
    public func createNewProject(
        name: String? = nil,
        runtime: ProjectRuntimeTarget? = nil,
        source: ProjectSourceKind? = nil,
        selectedRepo: GitHubRepoItem? = nil,
        branchWorktree: String? = nil,
        targetHostId: String? = nil,
        targetHostName: String? = nil,
        localFolderPath: String? = nil,
        driveResourceLinks: [String]? = nil
    ) -> ProjectWorkspace {
        var draft = newProjectDraft
        if let runtime { draft.runsOn = runtime }
        if let source { draft.source = source }
        if let selectedRepo { draft.selectedRepo = selectedRepo }
        if let branchWorktree { draft.branchWorktree = branchWorktree }
        if let targetHostId { draft.targetHostId = targetHostId }
        if let targetHostName { draft.targetHostName = targetHostName }
        if let localFolderPath { draft.localFolderPath = localFolderPath }
        if let driveResourceLinks { draft.driveResourceLinks = driveResourceLinks }
        if let name, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            draft.projectName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if draft.runsOn != .cloud {
            draft.source = .noResource
            draft.selectedRepo = nil
            draft.driveResourceLinks = []
            draft.envSetupScript = ""
        } else if draft.source == .noResource {
            draft.selectedRepo = nil
            draft.driveResourceLinks = []
        } else if draft.source == .driveFolder {
            draft.selectedRepo = nil
        }

        let isCloud = draft.runsOn == .cloud
        let slug = draft.resolvedProjectName()
        let effectiveRepo = (isCloud && draft.source == .githubRepo) ? draft.selectedRepo : nil
        let repoPath = effectiveRepo?.fullName ?? slug
        let pathDisplay = isCloud ? "cloud://\(repoPath)" : draft.resolvedLocalPathDisplay(slug: slug)
        let workspaceUri = isCloud ? "cloud://\(repoPath)" : draft.resolvedLocalWorkspaceURI(slug: slug)
        let branch = effectiveRepo?.defaultBranch ?? "main"
        let resolvedHostName: String = {
            if isCloud { return "Antigravity" }
            let explicit = draft.targetHostName.trimmingCharacters(in: .whitespacesAndNewlines)
            if !explicit.isEmpty { return explicit }
            let active = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
            return active.isEmpty ? "Desktop" : active
        }()
        let resolvedOriginUuid: String? = {
            if isCloud { return nil }
            if let explicit = draft.targetHostId?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return activeHost.instanceId == "unpaired" ? nil : activeHost.instanceId
        }()

        let created = ProjectWorkspace(
            id: slug,
            name: slug,
            pathDisplay: pathDisplay,
            workspaceUri: workspaceUri,
            runtime: draft.runsOn,
            hostName: resolvedHostName,
            activeBranch: branch,
            worktrees: [branch],
            isExpandedInHome: true,
            rulesAndSkillsCount: 4,
            originInstanceUuid: resolvedOriginUuid
        )
        let previousProjects = projects
        let previousSelectedProjectId = selectedProjectId
        let previousSelectedWorkspaceUri = selectedWorkspaceUri
        let previousSelectedProjectIsFallback = selectedProjectIsFallback
        if let existingIdx = projects.firstIndex(where: { $0.id == slug }) {
            projects[existingIdx] = created
        } else {
            projects.append(created)
        }
        selectedProjectId = created.id
        selectedWorkspaceUri = created.workspaceUri
        selectedProjectIsFallback = false
        persistSelectedProjectForCurrentScope(created.id)
        presentedSheet = nil
        selectedTab = .agents
        activeRoute = .tabRoot

        let projectsSnapshot = projects
        let storeRef = projectionStore
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            await storeRef.saveProjects(projectsSnapshot)
            guard let clientRef else { return }
            do {
                let remoteCreated = try await clientRef.createProjectWorkspace(draft: draft)
                await self?.refreshHostCapabilitiesFromClient()
                if let self,
                   let idx = self.projects.firstIndex(where: { $0.id == slug }) {
                    self.projects[idx].id = remoteCreated.id
                    self.projects[idx].name = remoteCreated.name
                    self.projects[idx].pathDisplay = remoteCreated.pathDisplay
                    self.projects[idx].workspaceUri = remoteCreated.workspaceUri
                    self.projects[idx].hostName = remoteCreated.hostName
                    self.projects[idx].cloudProjectId = remoteCreated.cloudProjectId ?? self.projects[idx].cloudProjectId
                    self.projects[idx].originInstanceUuid = remoteCreated.originInstanceUuid ?? self.projects[idx].originInstanceUuid
                    if self.selectedProjectId == slug {
                        self.selectedProjectId = remoteCreated.id
                        self.selectedWorkspaceUri = remoteCreated.workspaceUri
                        self.selectedProjectIsFallback = false
                        self.persistSelectedProjectForCurrentScope(remoteCreated.id)
                    }
                    await storeRef.saveProjects(self.projects)
                }
            } catch {
                guard let self, isLive else { return }
                self.projects = previousProjects
                self.selectedProjectId = previousSelectedProjectId
                self.selectedWorkspaceUri = previousSelectedWorkspaceUri
                self.selectedProjectIsFallback = previousSelectedProjectIsFallback
                if !previousSelectedProjectIsFallback && !previousSelectedProjectId.isEmpty {
                    self.persistSelectedProjectForCurrentScope(previousSelectedProjectId)
                }
                await storeRef.saveProjects(previousProjects)
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: "Creating project workspace"
                )
            }
        }
        return created
    }

    // MARK: - Remote Directory Browser Helpers (`UE05` Folder Picker)

    private static let verificationSeedDirectories: Set<String> = [
        "/",
        "/Users",
        "/Users/dev",
        "/Users/dev/workspace",
        "/Users/dev/workspace/ledger-svc",
        "/Users/dev/workspace/web-console",
        "/Users/dev/workspace/design-tokens",
        "/Users/dev/Documents",
        "/Users/dev/Desktop",
        "/Users/dev/.config"
    ]

    private var allVerificationDirectories: Set<String> {
        Self.verificationSeedDirectories.union(verificationCreatedDirectories)
    }

    /// Resolves the initial directory to open in the remote folder picker for the selected desktop host.
    public func fetchRemoteHomeDirectory(targetHostId: String? = nil) async throws -> String {
        if isVerificationMode || rpcClient == nil {
            return "/Users/dev"
        }
        guard let client = rpcClient else { return "/" }
        if let home = try await client.fetchRemoteHomeDirectory(instanceUuidOverride: targetHostId),
           !home.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return home
        }
        return "/"
    }

    /// Lists subdirectories of `path` on the selected desktop host (`ReadDir`).
    public func readRemoteDirectory(
        path: String,
        targetHostId: String? = nil
    ) async throws -> [RemoteDirectoryEntry] {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if isVerificationMode || rpcClient == nil {
            let dirs = allVerificationDirectories
            let children = dirs.compactMap { candidate -> RemoteDirectoryEntry? in
                guard candidate != normalized else { return nil }
                guard RemoteFolderPathUtils.parentPath(of: candidate) == normalized else { return nil }
                return RemoteDirectoryEntry(
                    uri: RemoteFolderPathUtils.pathToFileUri(candidate),
                    path: candidate,
                    name: RemoteFolderPathUtils.basename(of: candidate),
                    isDirectory: true
                )
            }
            return children.sorted { lhs, rhs in
                if lhs.isHidden != rhs.isHidden { return !lhs.isHidden }
                return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
            }
        }
        guard let client = rpcClient else { return [] }
        return try await client.readRemoteDirectory(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    /// Validates whether `path` exists and is a directory on the selected desktop host (`StatUri`).
    public func resolveRemotePathStat(
        path: String,
        targetHostId: String? = nil
    ) async throws -> RemotePathStat {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        let uri = RemoteFolderPathUtils.pathToFileUri(normalized)
        if isVerificationMode || rpcClient == nil {
            let exists = allVerificationDirectories.contains(normalized)
            return RemotePathStat(exists: exists, isDirectory: exists, normalizedUri: uri, path: normalized)
        }
        guard let client = rpcClient else {
            return RemotePathStat(exists: false, isDirectory: false, normalizedUri: uri, path: normalized)
        }
        return try await client.resolveRemotePathStat(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    /// Creates a new folder on the selected desktop host (`CreateDirectory`).
    /// Never swallows live RPC errors — propagates them to the folder picker for explicit user feedback.
    @discardableResult
    public func createRemoteDirectory(
        path: String,
        targetHostId: String? = nil
    ) async throws -> String {
        let normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        if isVerificationMode || rpcClient == nil {
            var cursor: String? = normalized
            while let current = cursor {
                verificationCreatedDirectories.insert(current)
                cursor = RemoteFolderPathUtils.parentPath(of: current)
            }
            return normalized
        }
        guard let client = rpcClient else { return normalized }
        return try await client.createRemoteDirectory(pathOrUri: normalized, instanceUuidOverride: targetHostId)
    }

    internal var activeLocalOriginInstanceUuid: String? {
        let trimmed = activeHost.instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed != "unpaired", trimmed != "auto" else { return nil }
        return trimmed
    }

    internal static func localProjectMatchesHost(
        _ project: ProjectWorkspace,
        targetInstanceUuid: String?,
        targetHostName: String?
    ) -> Bool {
        guard project.runtime != .cloud else { return false }
        let projUuid = project.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let reqUuid = targetInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !projUuid.isEmpty && !reqUuid.isEmpty {
            return projUuid == reqUuid
        }
        let projHost = project.hostName.trimmingCharacters(in: .whitespacesAndNewlines)
        let reqHost = targetHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !projHost.isEmpty && !reqHost.isEmpty && projHost != "Cloud" {
            return projHost == reqHost
        }
        return projUuid.isEmpty
    }

    /// Resolves a `ProjectWorkspace` for a draft or new conversation without letting an unscoped
    /// `"Recents"` / `"No Project"` slug (or same-name repo) borrow another host's or runtime's project.
    internal func resolveTargetProject(
        for rawSlug: String,
        isCloudOverride: Bool? = nil,
        preferredOriginUuid: String? = nil,
        preferredHostName: String? = nil,
        allowUnassignedMatch: Bool = true
    ) -> ProjectWorkspace? {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let lower = trimmed.lowercased()
        let isExplicitHostScoped = lower.hasPrefix("host:")
        let isExplicitCloudScoped = lower.hasPrefix("cloud:")
        let isNoProjSlug = AntigravityCloudDetector.isNoProjectSlug(trimmed)

        let targetLocalUuid: String? = {
            if let preferred = preferredOriginUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !preferred.isEmpty, preferred != "unpaired", preferred != "auto" {
                return preferred
            }
            if case .localHost(let scopeId, _) = selectedHostScope,
               !scopeId.isEmpty, scopeId != "unpaired", scopeId != "auto" {
                return scopeId
            }
            return activeLocalOriginInstanceUuid
        }()
        let targetLocalHostName: String = {
            if let preferred = preferredHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !preferred.isEmpty, preferred != "Cloud" {
                return preferred
            }
            if case .localHost(_, let scopeName) = selectedHostScope, !scopeName.isEmpty {
                return scopeName
            }
            return activeHost.hostname
        }()

        if isExplicitHostScoped || isExplicitCloudScoped {
            if isNoProjSlug && !allowUnassignedMatch { return nil }
            return projects.first(where: { $0.id == trimmed })
        }

        if isNoProjSlug {
            guard allowUnassignedMatch else { return nil }
            let wantCloud = isCloudOverride ?? (selectedHostScope == .antigravityCloud)
            if wantCloud {
                return projects.first(where: { $0.isNoProject && $0.runtime == .cloud })
            }
            return projects.first(where: {
                $0.isNoProject && Self.localProjectMatchesHost(
                    $0,
                    targetInstanceUuid: targetLocalUuid,
                    targetHostName: targetLocalHostName
                )
            })
        }

        let nonNoProjCandidates = projects.filter { !$0.isNoProject }
        let runtimeFiltered: [ProjectWorkspace] = {
            if let isCloudOverride {
                return nonNoProjCandidates.filter { ($0.runtime == .cloud) == isCloudOverride }
            }
            return nonNoProjCandidates
        }()

        let preferScopedLocal: Bool = {
            if isCloudOverride == false { return true }
            if isCloudOverride == true { return false }
            if case .localHost = selectedHostScope { return true }
            return preferredOriginUuid != nil
        }()
        if preferScopedLocal {
            if let scopedLocal = runtimeFiltered.first(where: {
                ($0.id == trimmed || $0.name == trimmed)
                    && Self.localProjectMatchesHost(
                        $0,
                        targetInstanceUuid: targetLocalUuid,
                        targetHostName: targetLocalHostName
                    )
            }) {
                return scopedLocal
            }
        }

        if isCloudOverride == true || (isCloudOverride == nil && selectedHostScope == .antigravityCloud) {
            if let cloudMatch = runtimeFiltered.first(where: {
                $0.runtime == .cloud && ($0.id == trimmed || $0.name == trimmed)
            }) {
                return cloudMatch
            }
        }

        if let exact = runtimeFiltered.first(where: { $0.id == trimmed }) {
            return exact
        }
        if let activeHostNameMatch = runtimeFiltered.first(where: {
            $0.name == trimmed && Self.localProjectMatchesHost(
                $0,
                targetInstanceUuid: targetLocalUuid,
                targetHostName: targetLocalHostName
            )
        }) {
            return activeHostNameMatch
        }
        return runtimeFiltered.first(where: { $0.name == trimmed })
    }

    @discardableResult
    public func createConversationInProject(
        _ projectSlug: String,
        title: String = "New Conversation",
        initialPrompt: String? = nil,
        initialAttachments: [ComposerAttachmentChip] = [],
        isCloudOverride: Bool? = nil
    ) -> String {
        discardPendingDraftConversation()
        discardUnsentEmptyLocalDrafts()
        let hasInitialPayload = (initialPrompt?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            || !initialAttachments.isEmpty
        if !initialAttachments.isEmpty {
            // Clear immediately so the newly opened chat composer does not display stale pre-send chips
            composerAttachments.removeAll()
        }
        let optimisticId = "cas-\(UUID().uuidString.prefix(8).lowercased())"
        let trimmedSlug = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let project = resolveTargetProject(
            for: trimmedSlug,
            isCloudOverride: isCloudOverride
        )
        let isUnassigned = (project?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(trimmedSlug)
        let isCloudProj = isCloudOverride
            ?? ((project?.runtime == .cloud)
                || trimmedSlug.lowercased().hasPrefix("cloud:")
                || (project == nil && selectedHostScope == .antigravityCloud))
        let effectiveSlug: String = {
            if let project { return project.id }
            if isUnassigned {
                let hasLocalNoProj = projects.contains(where: { $0.isNoProject && $0.runtime != .cloud })
                if isCloudProj && hasLocalNoProj {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            return trimmedSlug
        }()
        let cloudProjId = isUnassigned ? nil : project?.cloudProjectId
        let localProjId = (isUnassigned || isCloudProj) ? nil : project?.localProjectId
        let originUuid: String? = {
            if isCloudProj { return project?.originInstanceUuid }
            if let projUuid = project?.originInstanceUuid, !projUuid.isEmpty {
                return projUuid
            }
            if case .localHost(let scopeId, _) = selectedHostScope,
               !scopeId.isEmpty, scopeId != "unpaired", scopeId != "auto" {
                return scopeId
            }
            return activeLocalOriginInstanceUuid
        }()
        let resolvedOriginHostName: String = {
            if isCloudProj { return "Antigravity" }
            if let projHost = project?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                return projHost
            }
            if case .localHost(_, let scopeName) = selectedHostScope, !scopeName.isEmpty {
                return scopeName
            }
            return activeHost.hostname
        }()
        let workspaceUri: String = {
            if isUnassigned { return "" }
            if let existingUri = project?.workspaceUri, !existingUri.isEmpty {
                return existingUri
            }
            if hasPairedBackend || isLiveBackendConnected {
                return ""
            }
            return isCloudProj ? "cloud://\(trimmedSlug)" : "file:///Users/dev/code/\(trimmedSlug)"
        }()
        let branch = isUnassigned ? "" : (project?.activeBranch ?? "main")

        let initialPreviewText: String = {
            if let p = initialPrompt?.trimmingCharacters(in: .whitespacesAndNewlines), !p.isEmpty {
                return p
            }
            if !initialAttachments.isEmpty {
                return "Attached: \(initialAttachments.map(\.label).joined(separator: ", "))"
            }
            return "Ready for instructions..."
        }()
        let newSummary = CascadeSummary(
            cascadeId: optimisticId,
            title: title,
            projectSlug: effectiveSlug,
            workspaceUri: workspaceUri,
            branchName: branch,
            status: .done,
            stepCount: 0,
            currentStepIndex: 1,
            totalSteps: 1,
            updatedAt: Date(),
            relativeTimeLabel: "now",
            statusSubtitle: hasInitialPayload ? "Sending..." : "Ready for instructions",
            isPinned: displayOptions.autoPinOnMessage,
            isArchived: false,
            isUnread: false,
            modelLabel: selectedModelConfig.displayName,
            lastMessagePreview: initialPreviewText,
            isCloud: isCloudProj,
            cloudProjectId: cloudProjId,
            localProjectId: localProjId,
            originInstanceUuid: originUuid,
            originHostName: resolvedOriginHostName,
            hasResolvedTitle: true,
            hasAuthoritativeAnnotations: displayOptions.autoPinOnMessage
        )
        if displayOptions.autoPinOnMessage {
            recordPendingPinOverride(cascadeId: optimisticId, isPinned: true)
        }
        summaries.removeAll { $0.cascadeId == newSummary.cascadeId }
        summaries.insert(newSummary, at: 0)
        if (hasPairedBackend || isLiveBackendConnected) && project == nil {
            let existingCloudProjects = projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
            var nextSummaries = summaries
            projects = Self.reconcileLiveProjects(
                workspaces: workspaces,
                summaries: &nextSummaries,
                existingProjects: projects,
                hostName: activeHost.hostname,
                cloudProjects: existingCloudProjects
            )
            summaries = nextSummaries
        }
        cancelActiveStepSyncAndResetLoading()
        stepsByCascadeId[optimisticId] = []
        recentlyCreatedCascadeExpiryById[optimisticId] = Date().addingTimeInterval(120)
        if isCloudProj {
            knownCloudCascadeIds.insert(optimisticId)
        }
        if !hasInitialPayload {
            locallyCreatedEmptyCascadeIds.insert(optimisticId)
        }
        activeCascadeId = optimisticId
        let resolvedProjectSlug = summaries.first(where: { $0.cascadeId == optimisticId })?.projectSlug ?? effectiveSlug
        selectHomeProject(resolvedProjectSlug, workspaceUri: workspaceUri)
        activeRoute = .cascadeChat(optimisticId)

        // When launched with an initial prompt or attachment (e.g. Home composer send), dispatch
        // synchronously through a single `sendCurrentDraft` transaction so the user message bubble
        // appears immediately (never flashing an empty `Ready for Prompt` / `Host Offline` card with
        // a Stop button) and `StartCascade` + `SendUserCascadeMessage` execute exactly once.
        if hasInitialPayload {
            withSuppressedDraftPersistence {
                composerDraftText = initialPrompt ?? ""
            }
            composerAttachments = initialAttachments
            sendCurrentDraft(bypassStreamingQueue: true, skipUpgradeWait: true)
            return optimisticId
        }

        // Keep empty drafts lazy (`cas-*`) for both Local and Cloud projects until the user submits
        // their first prompt/attachment, matching Android `createLocalDraftConversation` so opening
        // a blank chat never creates orphan `Untitled Conversation` entries on Antigravity Desktop
        // and the first Send dispatches `StartCascade` + `SendUserCascadeMessage` once cleanly.
        return optimisticId
    }

    public func createNewCascade(
        title: String = "New Agentic Session",
        branchName: String? = nil,
        initialPrompt: String? = nil
    ) {
        let slug: String = {
            if AntigravityCloudDetector.isExplicitNoProjectSelection(selectedProjectId) {
                if selectedHostScope == .antigravityCloud {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            if let selected = selectedProject,
               !selected.id.isEmpty,
               projectMatchesHostScope(selected) {
                return selected.id
            }
            if hasPairedBackend || isLiveBackendConnected {
                if let scopedProject = projects.first(where: { projectMatchesHostScope($0) && !$0.isNoProject })
                    ?? projects.first(where: { projectMatchesHostScope($0) }) {
                    return scopedProject.id
                }
                if selectedHostScope == .antigravityCloud {
                    return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                }
                return AntigravityCloudDetector.noProjectDisplayName
            }
            if let selected = selectedProject?.id, !selected.isEmpty {
                return selected
            }
            return "ledger-svc"
        }()
        let newId = createConversationInProject(slug, title: title, initialPrompt: nil)
        if let branchName, let idx = summaries.firstIndex(where: { $0.cascadeId == newId }) {
            summaries[idx].branchName = branchName
        }
        if let initialPrompt, !initialPrompt.isEmpty {
            composerDraftText = initialPrompt
            sendCurrentDraft(bypassStreamingQueue: true)
        }
    }

    public func revealProjectInFinder(_ projectSlug: String) {
        guard let project = projects.first(where: { $0.id == projectSlug || $0.name == projectSlug }),
              project.runtime != .cloud,
              !project.isNoProject,
              !project.workspaceUri.isEmpty else { return }
        let uri = project.workspaceUri
        let clientRef = rpcClient
        let isLive = isLiveBackendActive
        Task { [weak self] in
            guard let clientRef else { return }
            do {
                try await clientRef.openWorkspaceInFinder(workspaceUri: uri)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .conversationAnnotations,
                    fallbackActionLabel: "Opening workspace in Finder"
                )
            }
        }
    }

    public func refreshWorkspacesAndSummaries(
        forceFullSync: Bool = false,
        includeAutomations: Bool = false,
        skipRelayMetadataProbe: Bool = false,
        verifyRelayEndToEnd: Bool = false,
        targetScope: AgentsHostFilterScope? = nil,
        expectedGeneration: UInt64? = nil
    ) async {
        guard !isNetworkingSuspended else { return }
        let generation = expectedGeneration ?? hostSwitchGeneration
        activeRefreshCount += 1
        isRefreshingSummaries = true
        defer {
            activeRefreshCount = max(0, activeRefreshCount - 1)
            isRefreshingSummaries = (activeRefreshCount > 0)
        }
        guard let client = rpcClient else { return }

        backgroundPollCounter += 1
        let isRelay = (activeHost.channel == .cloudRelay)
        let effectiveScope = targetScope ?? selectedHostScope
        if isRelay && forceFullSync && effectiveScope == .antigravityCloud {
            await clearDirectCloudNegativeCacheAndResetClient()
        }
        let syncTimeout: TimeInterval = isRelay ? 14.0 : 3.5
        let useLightweight = !forceFullSync && isRelay && (backgroundPollCounter % 4 != 1) && isSummaryStreamHealthy
        let allowCrossHostFallback = (effectiveScope == .allHosts || effectiveScope == .antigravityCloud)

        var didRefreshRelayList = skipRelayMetadataProbe
        if isRelay && !skipRelayMetadataProbe {
            do {
                let wasOnlineBeforeProbe = isLiveBackendConnected && activeHost.isOnline
                let shouldDeferSoftOffline = !verifyRelayEndToEnd && wasOnlineBeforeProbe && isDeviceNetworkReachable
                var probe: HostReachabilityProbeResult
                if let kmpEngine {
                    probe = try await kmpEngine.probeHostReachability(
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: verifyRelayEndToEnd,
                        deferOfflineTransition: shouldDeferSoftOffline
                    )
                } else {
                    probe = try await client.probeHostReachability(
                        timeoutInterval: min(syncTimeout, 10.0),
                        allowCrossHostFallback: allowCrossHostFallback,
                        verifyEndToEnd: verifyRelayEndToEnd
                    )
                }
                guard self.hostSwitchGeneration == generation, !self.isNetworkingSuspended else { return }
                if !probe.isSelectedHostOnline && shouldDeferSoftOffline {
                    recordConnectionDiagnostic(
                        code: "soft-offline-pending",
                        detail: "Sync probe reported offline; rechecking before UI flip"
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
                        probe = try await kmpEngine.probeHostReachability(
                            allowCrossHostFallback: allowCrossHostFallback,
                            verifyEndToEnd: false,
                            deferOfflineTransition: false
                        )
                    } else {
                        probe = try await client.probeHostReachability(
                            timeoutInterval: min(syncTimeout, 10.0),
                            allowCrossHostFallback: allowCrossHostFallback,
                            verifyEndToEnd: false
                        )
                    }
                    guard self.hostSwitchGeneration == generation, !self.isNetworkingSuspended else { return }
                    if probe.isSelectedHostOnline {
                        recordConnectionDiagnostic(
                            code: "soft-offline-absorbed",
                            detail: "Transient sync probe DISCONNECTED blip absorbed on recheck"
                        )
                    }
                }
                applyRelayProbeMetadata(probe, allowCrossHostFallback: allowCrossHostFallback)
                didRefreshRelayList = true
            } catch is CancellationError {
                return
            } catch let authErr as AntigravityRPCError {
                guard self.hostSwitchGeneration == generation, !self.isNetworkingSuspended else { return }
                if case .unauthorized = authErr {
                    isCloudReauthRequired = true
                    shouldClearCookiesOnNextCloudReauth = false
                    markBackendOffline(error: authErr)
                    connectionStatusText = "Google Sign-In Expired"
                    return
                }
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(authErr) {
                    markLocalHostOffline(
                        instanceUuid: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        error: authErr
                    )
                    return
                }
                if Self.isBackendOfflineError(authErr) {
                    // Avoid double-counting a single 5GA/transport blip across probe + sync in the same call.
                    recordConnectionDiagnostic(code: "probe-transient-error", detail: authErr.localizedDescription)
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: authErr
                    )
                    if consecutiveSyncFailures >= threshold {
                        markBackendOffline(error: authErr)
                    } else if connectionLifecyclePhase == .connecting && isLiveBackendConnected && activeHost.isOnline {
                        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    }
                    return
                }
            } catch {
                guard self.hostSwitchGeneration == generation, !self.isNetworkingSuspended else { return }
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    markLocalHostOffline(
                        instanceUuid: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        error: error
                    )
                    return
                }
                if Self.isBackendOfflineError(error) {
                    // Avoid double-counting a single 5GA/transport blip across probe + sync in the same call.
                    recordConnectionDiagnostic(code: "probe-transient-error", detail: error.localizedDescription)
                    consecutiveSyncFailures += 1
                    let threshold = ConnectionPowerPolicy.offlineFailureThreshold(
                        channel: activeHost.channel,
                        error: error
                    )
                    if consecutiveSyncFailures >= threshold {
                        markBackendOffline(error: error)
                    } else if connectionLifecyclePhase == .connecting && isLiveBackendConnected && activeHost.isOnline {
                        connectionLifecyclePhase = isCascadeStreaming ? .onlineStreaming : .onlineIdle
                    }
                    return
                }
            }
        }

        let targetInstanceUuid: String?
        let includeLocal: Bool
        let includeCloud: Bool
        if isRelay {
            switch effectiveScope {
            case .localHost(let id, _):
                targetInstanceUuid = id
                includeLocal = true
                includeCloud = false
            case .antigravityCloud:
                targetInstanceUuid = nil
                includeLocal = false
                includeCloud = true
            case .allHosts:
                targetInstanceUuid = nil
                includeLocal = true
                includeCloud = true
            }
        } else {
            targetInstanceUuid = nil
            includeLocal = true
            includeCloud = true
        }

        do {
            let federated: (
                workspaces: [WorkspaceInfo],
                summaries: [CascadeSummary],
                cloudProjects: [ProjectWorkspace],
                cloudWarmingUp: Bool,
                availableRelayInstances: [RelayInstanceInfo],
                succeededInstanceUuids: Set<String>,
                authoritativeSummaryInstanceUuids: Set<String>,
                authoritativeWorkspaceInstanceUuids: Set<String>,
                cloudSucceeded: Bool,
                hasMoreCloudPages: Bool
            )
            if let kmpEngine {
                let kmpSync = try await kmpEngine.refreshWorkspacesAndSummaries(
                    hostScope: effectiveScope,
                    skipRelayListRefresh: didRefreshRelayList
                )
                federated = (
                    workspaces: kmpSync.workspaces,
                    summaries: kmpSync.summaries,
                    cloudProjects: kmpSync.cloudProjects,
                    cloudWarmingUp: kmpSync.cloudWarmingUp,
                    availableRelayInstances: kmpSync.availableRelayInstances,
                    succeededInstanceUuids: Set(kmpSync.succeededInstanceUuids),
                    authoritativeSummaryInstanceUuids: Set(kmpSync.effectiveAuthoritativeSummaryInstanceUuids),
                    authoritativeWorkspaceInstanceUuids: Set(kmpSync.effectiveAuthoritativeWorkspaceInstanceUuids),
                    cloudSucceeded: kmpSync.cloudSucceeded,
                    hasMoreCloudPages: kmpSync.hasMoreCloudPages
                )
            } else {
                let raw = try await client.fetchFederatedWorkspacesAndSummaries(
                    timeoutInterval: syncTimeout,
                    lightweightPoll: useLightweight,
                    skipRelayListRefresh: didRefreshRelayList,
                    targetInstanceUuid: targetInstanceUuid,
                    includeLocal: includeLocal,
                    includeCloud: includeCloud
                )
                let hasMoreCloudPages: Bool
                if includeCloud && raw.cloudSucceeded {
                    hasMoreCloudPages = await client.hasPendingCloudConversationsPage()
                } else {
                    hasMoreCloudPages = false
                }
                federated = (
                    workspaces: raw.workspaces,
                    summaries: raw.summaries,
                    cloudProjects: raw.cloudProjects,
                    cloudWarmingUp: raw.cloudWarmingUp,
                    availableRelayInstances: raw.availableRelayInstances,
                    succeededInstanceUuids: raw.succeededInstanceUuids,
                    authoritativeSummaryInstanceUuids: raw.authoritativeSummaryInstanceUuids,
                    authoritativeWorkspaceInstanceUuids: raw.succeededInstanceUuids,
                    cloudSucceeded: raw.cloudSucceeded,
                    hasMoreCloudPages: hasMoreCloudPages
                )
            }
            guard self.hostSwitchGeneration == generation, !self.isNetworkingSuspended else { return }

            if isRelay {
                await recordDirectCloudNegativeCacheIfObserved(from: client)
            }

            if isRelay && !federated.availableRelayInstances.isEmpty {
                syncRelayInstancesToHosts(
                    federated.availableRelayInstances,
                    latencyMs: lastPingLatencyMs
                )
            }

            if isRelay, case .localHost(let targetId, let targetName) = effectiveScope {
                if federated.succeededInstanceUuids.isEmpty {
                    let listReportsReachable = federated.availableRelayInstances.contains { inst in
                        (inst.uuid == targetId || inst.name == targetName) && inst.status.isReachable
                    }
                    if listReportsReachable {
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
                    var offlineHost = activeHost
                    offlineHost.isOnline = false
                    activeHost = offlineHost
                    if let idx = hosts.firstIndex(where: { $0.instanceId == offlineHost.instanceId || $0.instanceId == targetId }) {
                        hosts[idx].isOnline = false
                    }
                    isLiveBackendConnected = false
                    connectionStatusText = "Offline · \(activeHost.hostname)"
                    connectionErrorText = "\(targetName) is currently offline."
                    let nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelay(
                        attempt: reconnectAttemptCount,
                        isLowPowerMode: isLowPowerModeEnabled
                    )
                    connectionLifecyclePhase = .offlineBackoff(attempt: reconnectAttemptCount, nextRetrySeconds: nextDelay)
                    return
                }
                if let liveUuid = federated.succeededInstanceUuids.first,
                   liveUuid != activeHost.instanceId,
                   let liveInst = federated.availableRelayInstances.first(where: { $0.uuid == liveUuid }) {
                    let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
                    let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
                    let nextURL = URL(string: "\(originPrefix)/r/\(liveInst.uuid)") ?? activeHost.endpointURL
                    let refreshedHost = RemoteHostInstance(
                        instanceId: liveInst.uuid,
                        hostname: liveInst.name,
                        version: liveInst.version,
                        channel: .cloudRelay,
                        endpointURL: nextURL,
                        isOnline: true,
                        latencyMs: lastPingLatencyMs ?? activeHost.latencyMs
                    )
                    activeHost = refreshedHost
                    if let idx = hosts.firstIndex(where: { $0.instanceId == refreshedHost.instanceId }) {
                        hosts[idx] = refreshedHost
                    } else {
                        hosts.insert(refreshedHost, at: 0)
                    }
                    if case .localHost = selectedHostScope {
                        selectedHostScope = .localHost(id: refreshedHost.instanceId, name: refreshedHost.hostname)
                        persistSelectedHostScope()
                    }
                }
            } else if isRelay && federated.succeededInstanceUuids.isEmpty && !federated.cloudSucceeded {
                if effectiveScope == .antigravityCloud || (!federated.cloudWarmingUp && isDeviceNetworkReachable) {
                    connectionErrorText = "Antigravity Cloud state sync failed after retrying. Pull to refresh to retry."
                }
                if effectiveScope != .antigravityCloud,
                   !federated.availableRelayInstances.isEmpty,
                   federated.availableRelayInstances.allSatisfy({ !$0.status.isReachable }) {
                    markBackendOffline(
                        error: AntigravityRPCError.httpError(
                            statusCode: 503,
                            body: "No reachable Antigravity Desktop instances online"
                        )
                    )
                }
                return
            }

            consecutiveSyncFailures = 0
            let syncCompletedAt = Date()
            lastBackendActivityAt = syncCompletedAt
            cloudAgentWarmingUp = federated.cloudWarmingUp
            let missingTargetedLocalSummaries: Bool = {
                guard isRelay && includeLocal else { return false }
                if let targetInstanceUuid {
                    let reachable = federated.availableRelayInstances.contains(where: { $0.uuid == targetInstanceUuid && $0.status.isReachable })
                        || federated.succeededInstanceUuids.contains(targetInstanceUuid)
                    return reachable && !federated.authoritativeSummaryInstanceUuids.contains(targetInstanceUuid)
                }
                return federated.succeededInstanceUuids.contains(where: { !federated.authoritativeSummaryInstanceUuids.contains($0) })
                    || federated.availableRelayInstances.contains(where: { $0.status.isReachable && !federated.authoritativeSummaryInstanceUuids.contains($0.uuid) })
            }()
            let cloudExpected = !includeLocal
                || !federated.cloudProjects.isEmpty
                || isCloudOnline
                || summaries.contains(where: { $0.isCloud })
            let missingCloudSummaries = isRelay && includeCloud && cloudExpected && !isCloudReauthRequired && !federated.cloudSucceeded && !federated.cloudWarmingUp
            hasIncompleteSummarySync = missingTargetedLocalSummaries || missingCloudSummaries
            if !hasIncompleteSummarySync {
                if effectiveScope == .antigravityCloud {
                    lastCloudActiveSyncAt = syncCompletedAt
                } else {
                    lastFullSyncAt = syncCompletedAt
                }
            }
            if isRelay && federated.cloudSucceeded {
                isCloudOnline = !isCloudReauthRequired
                if isCloudOnlyConnected {
                    connectionErrorText = nil
                    connectionStatusText = "Cloud Online · Local hosts offline"
                } else if connectionErrorText == "Antigravity Cloud state sync failed after retrying. Pull to refresh to retry." {
                    connectionErrorText = nil
                }
            }

            if kmpEngine == nil && isRelay && !didRefreshRelayList && federated.availableRelayInstances.isEmpty {
                let latestInstances = await client.currentCachedRelayInstances()
                if !latestInstances.isEmpty {
                    syncRelayInstancesToHosts(latestInstances)
                }
            }

            var replacedLocalUuids = federated.succeededInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.succeededInstanceUuids.isEmpty {
                replacedLocalUuids.insert(targetId)
            }
            var replacedLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where replacedLocalUuids.contains(inst.uuid) {
                replacedLocalHostNames.insert(inst.name)
            }
            for h in hosts where replacedLocalUuids.contains(h.instanceId) {
                replacedLocalHostNames.insert(h.hostname)
            }
            if replacedLocalUuids.contains(activeHost.instanceId) {
                replacedLocalHostNames.insert(activeHost.hostname)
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

            var authoritativeSummaryLocalUuids = federated.authoritativeSummaryInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.authoritativeSummaryInstanceUuids.isEmpty {
                authoritativeSummaryLocalUuids.insert(targetId)
            }
            var authoritativeSummaryLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where authoritativeSummaryLocalUuids.contains(inst.uuid) {
                authoritativeSummaryLocalHostNames.insert(inst.name)
            }
            for h in hosts where authoritativeSummaryLocalUuids.contains(h.instanceId) {
                authoritativeSummaryLocalHostNames.insert(h.hostname)
            }
            if authoritativeSummaryLocalUuids.contains(activeHost.instanceId) {
                authoritativeSummaryLocalHostNames.insert(activeHost.hostname)
            }

            func isAuthoritativeReplacedLocal(originUuid: String?, originHostName: String?) -> Bool {
                if let uuid = originUuid, !uuid.isEmpty {
                    return authoritativeSummaryLocalUuids.contains(uuid)
                }
                if let host = originHostName, !host.isEmpty {
                    return authoritativeSummaryLocalHostNames.contains(host)
                }
                return authoritativeSummaryLocalUuids.contains(activeHost.instanceId)
            }

            var authoritativeWorkspaceLocalUuids = federated.authoritativeWorkspaceInstanceUuids
            if isRelay, case .localHost(let targetId, _) = effectiveScope, !federated.authoritativeWorkspaceInstanceUuids.isEmpty {
                authoritativeWorkspaceLocalUuids.insert(targetId)
            }
            var authoritativeWorkspaceLocalHostNames = Set<String>()
            for inst in federated.availableRelayInstances where authoritativeWorkspaceLocalUuids.contains(inst.uuid) {
                authoritativeWorkspaceLocalHostNames.insert(inst.name)
            }
            for h in hosts where authoritativeWorkspaceLocalUuids.contains(h.instanceId) {
                authoritativeWorkspaceLocalHostNames.insert(h.hostname)
            }
            if authoritativeWorkspaceLocalUuids.contains(activeHost.instanceId) {
                authoritativeWorkspaceLocalHostNames.insert(activeHost.hostname)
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

            let remoteSummaries = federated.summaries
            if isRelay {
                let incomingWsKeys = Set(federated.workspaces.map { ws in
                    "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? "local"))|\(ws.workspaceUri)"
                })
                var keptWorkspaces = workspaces.filter { ws in
                    let key = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? "local"))|\(ws.workspaceUri)"
                    if incomingWsKeys.contains(key) { return false }
                    if ws.isCloud {
                        return !federated.cloudSucceeded
                    }
                    return !isAuthoritativeWorkspaceReplacedLocal(originUuid: ws.originInstanceUuid, originHostName: ws.originHostName)
                }
                keptWorkspaces.append(contentsOf: federated.workspaces)
                workspaces = keptWorkspaces
            } else if !federated.workspaces.isEmpty {
                workspaces = federated.workspaces
            }

            var activeHostResponded = !isRelay || federated.succeededInstanceUuids.contains(activeHost.instanceId)
            if !activeHostResponded && isRelay && effectiveScope == .allHosts,
               let onlinePeerUuid = federated.succeededInstanceUuids.first,
               let onlinePeerInst = availableRelayInstances.first(where: { $0.uuid == onlinePeerUuid && $0.status.isReachable }) {
                // Promote activeHost to the responding online peer in All Hosts mode rather than
                // falsely marking the offline previous activeHost back to online.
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
                    if case .localHost = effectiveScope {
                        let latencySuffix = lastPingLatencyMs.map { " · \($0)ms" } ?? ""
                        connectionStatusText = "Connected · \(activeHost.hostname)\(latencySuffix)"
                    }
                }
            }

            let existingById = Dictionary(
                summaries.map { ($0.cascadeId, $0) },
                uniquingKeysWith: { lhs, rhs in rhs.updatedAt >= lhs.updatedAt ? rhs : lhs }
            )
            let hadPriorSummaries = !existingById.isEmpty
            var pendingNotificationTransitions: [(previous: CascadeSummary?, updated: CascadeSummary)] = []
            var shouldResyncActiveCascade = false
            let now = Date()
            var matchedExistingIds = Set<String>()

            var mergedList: [CascadeSummary] = remoteSummaries.map { remote in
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
                    let isWaitingConfirmedBySteps = (existing.status == .waiting || existing.status == .blocked)
                        && copy.status == .unspecified
                        && !hasNewActivity
                        && (stepConfirmedWaitingCascadeIds.contains(copy.cascadeId)
                            || stepConfirmedWaitingCascadeIds.contains(existing.cascadeId))
                    if isWaitingConfirmedBySteps {
                        copy.status = existing.status
                    } else if hasNewActivity || (copy.status != .waiting && copy.status != .blocked) {
                        stepConfirmedWaitingCascadeIds.remove(copy.cascadeId)
                        stepConfirmedWaitingCascadeIds.remove(existing.cascadeId)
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
                    if copy.status == .waiting || copy.status == .blocked {
                        copy.pendingInteractionTitle = remote.pendingInteractionTitle ?? existing.pendingInteractionTitle
                    } else {
                        copy.pendingInteractionTitle = nil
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
                if let existing = matchedExisting {
                    if existing.status != copy.status {
                        pendingNotificationTransitions.append((previous: existing, updated: copy))
                    }
                } else if hadPriorSummaries && (copy.status == .waiting || copy.status == .blocked) {
                    pendingNotificationTransitions.append((previous: nil, updated: copy))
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
            // Only preserve older cached Cloud summaries beyond the returned page boundary when
            // `ListConversations` actually has a non-empty `nextPageToken` (`hasMoreCloudPages`).
            // Otherwise, deleted Cloud conversations/automations would linger in cache indefinitely.
            let oldestReturnedCloudDate = (federated.cloudSucceeded && federated.hasMoreCloudPages)
                ? mergedList.filter(\.isCloud).map(\.updatedAt).min()
                : nil

            // Preserve in-flight optimistic iOS sessions (`cas-*`) AND recently created/migrated/active
            // conversations not yet indexed by `GetAllCascadeTrajectories` (e.g. brand-new Cloud chats).
            let refreshNow = Date()
            var preservedIds = Set<String>()
            for local in summaries where !remoteIds.contains(local.cascadeId)
                && !matchedExistingIds.contains(local.cascadeId)
                && (hasPairedBackend || isLiveBackendConnected)
                && shouldPreserveLocalSummaryDuringRefresh(local, now: refreshNow) {
                preservedIds.insert(local.cascadeId)
                mergedList.insert(local, at: 0)
            }
            for cid in remoteIds.union(matchedExistingIds) {
                recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            }

            // On Cloud Relay, scoped syncs only replace the hosts/cloud partition that actually succeeded;
            // cached conversations from other hosts or Cloud stay intact so switching back is instantaneous.
            if isRelay {
                for existing in summaries where !remoteIds.contains(existing.cascadeId)
                    && !matchedExistingIds.contains(existing.cascadeId)
                    && !preservedIds.contains(existing.cascadeId)
                    && !existing.cascadeId.hasPrefix("cas-")
                    && !Self.esddFixtureCascadeIds.contains(existing.cascadeId) {
                    if existing.isCloud {
                        if !federated.cloudSucceeded {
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
            }

            mergedList.sort { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt {
                    return lhs.updatedAt > rhs.updatedAt
                }
                return lhs.cascadeId < rhs.cascadeId
            }

            if hasPairedBackend || isLiveBackendConnected {
                let effectiveCloudProjects: [ProjectWorkspace] = {
                    if !federated.cloudProjects.isEmpty {
                        return federated.cloudProjects
                    }
                    return projects.filter { $0.runtime == .cloud && $0.cloudProjectId != nil }
                }()
                projects = Self.reconcileLiveProjects(
                    workspaces: workspaces,
                    summaries: &mergedList,
                    existingProjects: projects,
                    hostName: activeHost.hostname,
                    cloudProjects: effectiveCloudProjects
                )
                summaries = mergedList
                processSummaryNotificationTransitions(pendingNotificationTransitions)
                reconcileSelectedProjectForCurrentHostScope()
                if shouldResyncActiveCascade && !activeCascadeId.isEmpty {
                    syncStepsForCascade(
                        activeCascadeId,
                        pollUntilIdle: activeRoute == .cascadeChat(activeCascadeId)
                    )
                }
            } else {
                var knownIds = Set(projects.map(\.id))
                for ws in workspaces where !knownIds.contains(ws.displayName) {
                    knownIds.insert(ws.displayName)
                    let isCloud = ws.isCloud || AntigravityCloudDetector.isCloudWorkspaceURI(ws.workspaceUri)
                    projects.insert(
                        ProjectWorkspace(
                            id: ws.displayName,
                            name: ws.displayName,
                            pathDisplay: ws.workspaceUri.replacingOccurrences(of: "file://", with: ""),
                            workspaceUri: ws.workspaceUri,
                            runtime: isCloud ? .cloud : .macBookPro,
                            hostName: isCloud ? "Cloud" : activeHost.hostname,
                            activeBranch: ws.activeBranch,
                            worktrees: ws.worktrees.isEmpty ? [ws.activeBranch] : ws.worktrees,
                            isExpandedInHome: true
                        ),
                        at: 0
                    )
                }
                for remote in mergedList {
                    if let idx = summaries.firstIndex(where: { $0.cascadeId == remote.cascadeId }) {
                        summaries[idx] = remote
                    } else {
                        summaries.append(remote)
                    }
                }
            }
            var refreshedHostKeys = Set<String>()
            if isRelay {
                for uuid in replacedLocalUuids where !uuid.isEmpty && uuid != "unpaired" {
                    refreshedHostKeys.insert("host:\(uuid)")
                }
                if federated.cloudSucceeded {
                    refreshedHostKeys.insert("cloud")
                }
            } else {
                refreshedHostKeys.insert(
                    Self.projectionHostKey(
                        isCloud: false,
                        instanceId: activeHost.instanceId,
                        hostname: activeHost.hostname,
                        fallbackHostId: activeHost.instanceId,
                        fallbackHostName: activeHost.hostname
                    )
                )
                if federated.cloudSucceeded {
                    refreshedHostKeys.insert("cloud")
                }
            }
            if !refreshedHostKeys.isEmpty {
                await persistHostProjections(refreshedHostKeys: refreshedHostKeys)
            }
            settledEmptyTitleCascadeIds.removeAll()
            preloadAttemptedAtByCascadeId.removeAll()
            scheduleConversationPreload()
        } catch {
            guard self.hostSwitchGeneration == generation else { return }
            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                if case .localHost(let targetId, let targetName) = effectiveScope {
                    markLocalHostOffline(instanceUuid: targetId, hostname: targetName, error: error)
                } else {
                    markLocalHostOffline(instanceUuid: activeHost.instanceId, hostname: activeHost.hostname, error: error)
                }
            } else if Self.isBackendOfflineError(error) {
                consecutiveSyncFailures += 1
                let failureThreshold = ConnectionPowerPolicy.offlineFailureThreshold(
                    channel: activeHost.channel,
                    error: error
                )
                if consecutiveSyncFailures >= failureThreshold {
                    let isLocalHostScope: Bool = {
                        if case .localHost = effectiveScope { return true }
                        return false
                    }()
                    markBackendOffline(
                        error: error,
                        preserveCloudOnline: isRelay && isLocalHostScope && isCloudOnline
                    )
                }
            }
            return
        }

        if isLiveBackendConnected && self.hostSwitchGeneration == generation {
            if includeAutomations {
                await refreshAutomations(silent: true)
            } else if !automations.isEmpty {
                automations = Self.reconcileAutomations(automations, with: summaries)
            }
        }
    }

    // MARK: - Automations Actions (`UE06` — Native Antigravity 2.0 Sidecars)

    internal static func formatAutomationError(_ error: Error, isCloudRelay: Bool = true) -> String {
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized:
                if isCloudRelay {
                    return "Google 登录会话已过期，请点击下方重新登录。"
                }
                return "宿主机鉴权失败，请检查配对 Token 或重新配对。"
            case .httpError(let code, let body):
                let cleaned = body.trimmingCharacters(in: .whitespacesAndNewlines)
                if cleaned.isEmpty {
                    return "Host rejected request (HTTP \(code))."
                }
                return "Host error (\(code)): \(String(cleaned.prefix(160)))"
            case .invalidEndpoint:
                return "Host endpoint is unavailable."
            case .decodingError(let msg):
                return "Invalid response from host: \(msg)"
            case .interactionRejected:
                return "Automation action was rejected by host."
            }
        }
        return error.localizedDescription
    }

    internal func recordAutomationError(_ error: Error, silent: Bool = false) {
        let isRelay = (activeHost.channel == .cloudRelay)
        if case AntigravityRPCError.unauthorized = error {
            isAutomationsAuthExpired = true
            if isRelay {
                isCloudReauthRequired = true
                shouldClearCookiesOnNextCloudReauth = false
                markBackendOffline(error: error)
            }
            connectionStatusText = isRelay ? "Google Sign-In Expired" : "Offline · \(activeHost.hostname) (Auth Expired)"
            automationsErrorText = Self.formatAutomationError(error, isCloudRelay: isRelay)
            return
        }
        if !silent || automations.isEmpty {
            automationsErrorText = Self.formatAutomationError(error, isCloudRelay: isRelay)
        }
    }

    /// Reconciles live Cascade summary state (`running`, `waiting`, `error`, `done`) onto Automations
    /// whose latest `GetSidecarEvents` payload references a `lastRunCascadeId`.
    public static func reconcileAutomations(
        _ items: [AutomationItem],
        with summaries: [CascadeSummary]
    ) -> [AutomationItem] {
        guard !items.isEmpty, !summaries.isEmpty else { return items }
        var byCascadeId: [String: CascadeSummary] = [:]
        for summary in summaries {
            byCascadeId[summary.cascadeId] = summary
        }
        return items.map { raw in
            var copy = raw
            guard let cid = copy.lastRunCascadeId, let summary = byCascadeId[cid] else {
                return copy
            }
            switch summary.status {
            case .inProgress, .pending:
                copy.isRunningNow = true
                copy.needsReview = false
                copy.lastRunText = "Running · \(summary.relativeTimeLabel)"
            case .waiting, .blocked:
                copy.isRunningNow = false
                copy.needsReview = true
                copy.lastRunText = "Needs review · \(summary.relativeTimeLabel)"
            case .error:
                copy.isRunningNow = false
                copy.needsReview = true
                let lower = copy.lastRunText.lowercased()
                if !lower.hasPrefix("failed") && !lower.hasPrefix("error") {
                    copy.lastRunText = "Failed · \(summary.relativeTimeLabel)"
                }
            case .done:
                copy.isRunningNow = false
                if copy.lastRunText.lowercased().hasPrefix("running") {
                    copy.lastRunText = "Succeeded · \(summary.relativeTimeLabel)"
                }
            case .unspecified, .cancelled:
                copy.isRunningNow = false
            }
            return copy
        }
    }

    internal func preferredLocalAutomationProjectSlug() -> String {
        let activeUuid = activeLocalOriginInstanceUuid
        let activeName = activeHost.hostname
        if let selected = selectedProject,
           selected.runtime != .cloud,
           !selected.isNoProject,
           Self.localProjectMatchesHost(selected, targetInstanceUuid: activeUuid, targetHostName: activeName) {
            return selected.name
        }
        if let activeHostLocal = projects.first(where: {
            !$0.isNoProject && Self.localProjectMatchesHost($0, targetInstanceUuid: activeUuid, targetHostName: activeName)
        }) {
            return activeHostLocal.name
        }
        if let firstLocal = projects.first(where: { $0.runtime != .cloud && !$0.isNoProject }) {
            return firstLocal.name
        }
        if hasPairedBackend || isLiveBackendConnected {
            return "This Computer"
        }
        return selectedProject?.id ?? "ledger-svc"
    }

    /// Refreshes native Antigravity 2.0 Automations via KMP `listAutomations` (or Swift `rpcClient` fallback),
    /// querying Cloud Direct `ListTriggers` plus local `GetSidecars` + `GetSidecarEvents` across online hosts.
    public func refreshAutomations(silent: Bool = false) async {
        if isVerificationMode && !isLiveBackendConnected {
            return
        }
        guard !isNetworkingSuspended, isDeviceNetworkReachable else {
            return
        }
        guard (kmpEngine != nil || rpcClient != nil), (hasPairedBackend || isLiveBackendConnected) else {
            return
        }
        if !silent {
            isLoadingAutomations = true
        }
        defer {
            if !silent {
                isLoadingAutomations = false
            }
        }
        let includeAllOnlineHosts: Bool = {
            if case .localHost = selectedHostScope { return false }
            return true
        }()
        let engineRef = kmpEngine
        let clientRef = rpcClient
        do {
            async let automationsTask: (items: [AutomationItem], usedClientFallback: Bool)? = {
                if let engineRef,
                   let kmpItems = try await engineRef.listAutomations(includeAllOnlineLocalHosts: includeAllOnlineHosts) {
                    return (kmpItems, false)
                }
                if let clientRef {
                    let swiftItems = try await clientRef.listAutomations(includeAllOnlineLocalHosts: includeAllOnlineHosts)
                    return (swiftItems, true)
                }
                return nil
            }()
            async let optionsTask: CloudTriggerAuthState? = {
                if let engineRef {
                    return await Self.fetchKmpCloudTriggerAuthStateBestEffort(engine: engineRef)
                }
                if let clientRef {
                    return await Self.fetchClientCloudTriggerAuthStateBestEffort(client: clientRef)
                }
                return nil
            }()

            guard let result = try await automationsTask else {
                return
            }
            var fetchedOptions = await optionsTask
            if fetchedOptions == nil, result.usedClientFallback, engineRef != nil, let clientRef {
                fetchedOptions = await Self.fetchClientCloudTriggerAuthStateBestEffort(client: clientRef)
            }
            let reconciled = Self.reconcileAutomations(result.items, with: summaries)
            automations = reconciled
            if let fetchedOptions {
                cloudTriggerAuthState = fetchedOptions
            }
            automationsErrorText = nil
            isAutomationsAuthExpired = false
            lastAutomationsSyncAt = Date()
            await projectionStore.saveAutomations(reconciled)
        } catch {
            recordAutomationError(error, silent: silent)
        }
    }

    private static func fetchKmpCloudTriggerAuthStateBestEffort(
        engine: any AntigravityKmpEnginePort
    ) async -> CloudTriggerAuthState? {
        do {
            return try await engine.listCloudTriggerOptions()
        } catch is CancellationError {
            return nil
        } catch {
            // Best-effort probe: never fail the main Automations list if Cloud Trigger options aren't supported.
            return nil
        }
    }

    private static func fetchClientCloudTriggerAuthStateBestEffort(
        client: AntigravityRPCClient
    ) async -> CloudTriggerAuthState? {
        do {
            return try await client.listCloudTriggerOptions()
        } catch is CancellationError {
            return nil
        } catch {
            // Best-effort probe: never fail the main Automations list if Cloud Trigger options aren't supported.
            return nil
        }
    }

    private func fetchCloudTriggerAuthStateBestEffort() async -> CloudTriggerAuthState? {
        if let engine = kmpEngine {
            if let kmpState = await Self.fetchKmpCloudTriggerAuthStateBestEffort(engine: engine) {
                return kmpState
            }
            if engine.hasActiveBackendClient {
                return nil
            }
        }
        if let client = rpcClient {
            return await Self.fetchClientCloudTriggerAuthStateBestEffort(client: client)
        }
        return nil
    }

    /// Resolves and strictly validates a one-time Google OAuth consent URL (`https://accounts.google.com/...`)
    /// for Cloud Automations, clears the one-time URI from memory immediately, and arms foreground return polling.
    public func beginCloudTriggerOAuthAuthorization(optionId: String? = nil) async -> URL? {
        cloudTriggerOAuthPollTask?.cancel()
        cloudTriggerOAuthPollTask = nil
        isAuthorizingCloudTriggers = true
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
        defer { isAuthorizingCloudTriggers = false }

        var snapshot = cloudTriggerAuthState
        let trimmedOption = optionId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let targetOptionId: String? = {
            if let trimmedOption, !trimmedOption.isEmpty { return trimmedOption }
            return snapshot.isGlobalOAuthConsentRequired ? nil : snapshot.pendingOptionIds(for: automations).first
        }()

        var candidateUri = snapshot.resolveAuthorizeUri(optionId: targetOptionId)
        if candidateUri == nil {
            do {
                if let engine = kmpEngine, let refreshed = try await engine.listCloudTriggerOptions() {
                    snapshot = refreshed
                } else if let client = rpcClient {
                    snapshot = try await client.listCloudTriggerOptions()
                }
                cloudTriggerAuthState = snapshot
            } catch is CancellationError {
                return nil
            } catch {
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                cloudTriggerAuthNotice = "Failed to refresh credentials"
                cloudTriggerAuthNoticeIsError = true
                return nil
            }

            let refreshedTarget: String? = {
                if let trimmedOption, !trimmedOption.isEmpty { return trimmedOption }
                return snapshot.isGlobalOAuthConsentRequired ? nil : snapshot.pendingOptionIds(for: automations).first
            }()
            let stillRequired: Bool = {
                if let refreshedTarget, !snapshot.isGlobalOAuthConsentRequired {
                    return snapshot.options.contains(where: { $0.id == refreshedTarget && $0.oauthConsentRequired })
                }
                return snapshot.needsOAuthConsent(for: automations)
            }()
            if !stillRequired {
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                cloudTriggerAuthNotice = "Refreshed credentials for all automations."
                cloudTriggerAuthNoticeIsError = false
                return nil
            }
            candidateUri = snapshot.resolveAuthorizeUri(optionId: refreshedTarget)
        }

        // Scrub one-time authorize URI from memory immediately before opening browser.
        cloudTriggerAuthState = cloudTriggerAuthState.clearingOneTimeAuthorizeUri(optionId: targetOptionId)

        guard let validatedURL = CloudTriggerOAuthValidator.validateAuthorizeURL(candidateUri) else {
            isAwaitingCloudTriggerOAuthReturn = false
            pendingCloudTriggerOAuthOptionId = nil
            cloudTriggerAuthNotice = "OAuth authorization URL is not available for remote automations."
            cloudTriggerAuthNoticeIsError = true
            return nil
        }

        isAwaitingCloudTriggerOAuthReturn = true
        pendingCloudTriggerOAuthOptionId = targetOptionId
        return validatedURL
    }

    /// Starts cancellable backoff polling (`[2s, 4s, 8s, 16s, 30s]`) when the user returns to the app
    /// from Safari after authorizing Cloud Automations.
    public func handleForegroundReturnForCloudTriggerOAuth(
        backoffDelaysSeconds: [Double] = [2.0, 4.0, 8.0, 16.0, 30.0]
    ) {
        guard isAwaitingCloudTriggerOAuthReturn else { return }
        if let existing = cloudTriggerOAuthPollTask, !existing.isCancelled {
            return
        }
        cloudTriggerOAuthPollTask = Task { @MainActor [weak self] in
            guard let self else { return }
            _ = await self.pollCloudTriggerOAuthCompletion(backoffDelaysSeconds: backoffDelaysSeconds)
            self.cloudTriggerOAuthPollTask = nil
        }
    }

    @discardableResult
    public func pollCloudTriggerOAuthCompletion(
        backoffDelaysSeconds: [Double] = [2.0, 4.0, 8.0, 16.0, 30.0]
    ) async -> Bool {
        guard isAwaitingCloudTriggerOAuthReturn else { return false }
        let targetOptionId = pendingCloudTriggerOAuthOptionId
        isAuthorizingCloudTriggers = true
        defer { isAuthorizingCloudTriggers = false }

        func isStillRequired(_ state: CloudTriggerAuthState) -> Bool {
            if let targetOptionId, !state.isGlobalOAuthConsentRequired {
                return state.options.contains(where: { $0.id == targetOptionId && $0.oauthConsentRequired })
            }
            return state.needsOAuthConsent(for: automations)
        }

        let delays: [Double] = [0.0] + backoffDelaysSeconds
        for waitSec in delays {
            if waitSec > 0 {
                do {
                    try await Task.sleep(nanoseconds: UInt64(waitSec * 1_000_000_000.0))
                } catch {
                    return false
                }
            }
            guard isAwaitingCloudTriggerOAuthReturn else { return false }
            guard let latest = await fetchCloudTriggerAuthStateBestEffort() else { continue }
            cloudTriggerAuthState = latest
            if !isStillRequired(latest) {
                if let targetOptionId {
                    let activeIds = automations
                        .filter { $0.isEnabled && $0.optionId == targetOptionId }
                        .map(\.id)
                    if !activeIds.isEmpty {
                        do {
                            if let engine = kmpEngine,
                               let _ = try await engine.renewCloudTriggerCredentials(triggerIds: activeIds) {
                                // Renewed via KMP engine
                            } else if let client = rpcClient {
                                _ = try await client.renewCloudTriggerCredentials(triggerIds: activeIds)
                            }
                        } catch {
                            await handleLiveCapabilityWriteError(
                                error,
                                capability: .sidecarAutomations,
                                fallbackActionLabel: "Refresh trigger credentials"
                            )
                        }
                    }
                }
                await refreshAutomations(silent: true)
                isAwaitingCloudTriggerOAuthReturn = false
                pendingCloudTriggerOAuthOptionId = nil
                cloudTriggerAuthNotice = "Refreshed credentials for all automations."
                cloudTriggerAuthNoticeIsError = false
                return true
            }
        }

        isAwaitingCloudTriggerOAuthReturn = false
        pendingCloudTriggerOAuthOptionId = nil
        cloudTriggerAuthNotice = "Account connection was not completed."
        cloudTriggerAuthNoticeIsError = false
        return false
    }

    public func renewAllCloudTriggerCredentials() async {
        guard !isRenewingTriggerCredentials else { return }
        guard kmpEngine != nil || rpcClient != nil else { return }
        isRenewingTriggerCredentials = true
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
        defer { isRenewingTriggerCredentials = false }

        do {
            if let engine = kmpEngine,
               let _ = try await engine.renewCloudTriggerCredentials(triggerIds: []) {
                // Renewed via KMP engine
            } else if let client = rpcClient {
                _ = try await client.renewCloudTriggerCredentials(triggerIds: [])
            } else {
                return
            }
            await refreshAutomations(silent: true)
            cloudTriggerAuthNotice = "Refreshed credentials for all automations."
            cloudTriggerAuthNoticeIsError = false
        } catch {
            await handleLiveCapabilityWriteError(
                error,
                capability: .sidecarAutomations,
                fallbackActionLabel: "Refresh trigger credentials"
            )
            cloudTriggerAuthNotice = "Failed to refresh credentials"
            cloudTriggerAuthNoticeIsError = true
        }
    }

    public func clearCloudTriggerAuthNotice() {
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
    }

    public func resetCloudTriggerAuthState() {
        cloudTriggerOAuthPollTask?.cancel()
        cloudTriggerOAuthPollTask = nil
        cloudTriggerAuthState = CloudTriggerAuthState()
        isAuthorizingCloudTriggers = false
        isAwaitingCloudTriggerOAuthReturn = false
        pendingCloudTriggerOAuthOptionId = nil
        isRenewingTriggerCredentials = false
        cloudTriggerAuthNotice = nil
        cloudTriggerAuthNoticeIsError = false
    }

    @discardableResult
    public func createAutomationFromPrompt(_ prompt: String = "") -> AutomationItem? {
        let raw = prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? automationPromptDraft.trimmingCharacters(in: .whitespacesAndNewlines)
            : prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty else { return nil }

        let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(raw)
        let slug = preferredLocalAutomationProjectSlug()
        let optimisticId = parsed.sidecarId
        let item = AutomationItem(
            id: optimisticId,
            title: parsed.displayName,
            projectSlug: slug,
            scheduleSummary: "\(slug) · \(parsed.humanScheduleLabel) · Flash",
            section: .scheduled,
            nextRunText: AutomationScheduleCodec.nextFireDescription(from: parsed.cronExpression),
            lastRunText: (hasPairedBackend || isLiveBackendConnected) ? "Creating..." : "Created just now",
            needsReview: false,
            isRunningNow: false,
            descriptionText: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
            prompt: parsed.prompt,
            cronExpression: parsed.cronExpression,
            projectId: nil,
            allProjects: slug == "All projects",
            modelLabel: "Flash",
            isEnabled: true,
            isScheduleBuiltin: true
        )
        automations.insert(item, at: 0)
        automationPromptDraft = ""
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        if isLive {
            isMutatingAutomation = true
        }

        Task { [weak self] in
            if !isLive {
                await storeRef.saveAutomations(snapshot)
                return
            }
            defer {
                self?.isMutatingAutomation = false
            }
            guard let clientRef else { return }
            do {
                let created = try await clientRef.createAutomation(
                    displayName: parsed.displayName,
                    prompt: parsed.prompt,
                    cronExpression: parsed.cronExpression,
                    projectSlug: slug,
                    projectId: nil,
                    allProjects: slug == "All projects",
                    modelArg: nil,
                    description: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
                    enableImmediately: true
                )
                guard let self else { return }
                if let idx = self.automations.firstIndex(where: { $0.id == optimisticId }) {
                    self.automations[idx] = created
                } else {
                    self.automations.insert(created, at: 0)
                }
                self.automationsErrorText = nil
                await storeRef.saveAutomations(self.automations)
                await self.refreshAutomations(silent: true)
            } catch {
                guard let self else { return }
                self.automations.removeAll { $0.id == optimisticId }
                self.recordAutomationError(error)
                await storeRef.saveAutomations(self.automations)
            }
        }
        return item
    }

    /// Creates a structured scheduled Automation via native `ManageSidecar(SIDECAR_ACTION_CREATE)`.
    @discardableResult
    public func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        enableImmediately: Bool = true
    ) async -> Bool {
        let trimmedName = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPrompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCron = cronExpression.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty, !trimmedPrompt.isEmpty, !trimmedCron.isEmpty else {
            automationsErrorText = "Please enter a name, schedule, and prompt."
            return false
        }

        automationsErrorText = nil
        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        if !isLive {
            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: trimmedCron)
            let modelBadge = AutomationScheduleCodec.formatModelBadge(modelArg ?? "Flash")
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            let localItem = AutomationItem(
                id: AutomationScheduleCodec.makeSidecarId(from: trimmedName),
                title: trimmedName,
                projectSlug: slugLabel,
                scheduleSummary: "\(slugLabel) · \(humanSched) · \(modelBadge)",
                section: enableImmediately ? .scheduled : .paused,
                nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: trimmedCron) : "Paused",
                lastRunText: enableImmediately ? "Created just now" : "Paused · New",
                descriptionText: description,
                prompt: trimmedPrompt,
                cronExpression: trimmedCron,
                projectId: projectId,
                allProjects: allProjects,
                modelLabel: modelBadge,
                isEnabled: enableImmediately,
                isScheduleBuiltin: true
            )
            automations.insert(localItem, at: 0)
            await projectionStore.saveAutomations(automations)
            return true
        }

        guard let client = rpcClient else { return false }
        isMutatingAutomation = true
        defer { isMutatingAutomation = false }

        do {
            let created = try await client.createAutomation(
                displayName: trimmedName,
                prompt: trimmedPrompt,
                cronExpression: trimmedCron,
                projectSlug: projectSlug,
                projectId: projectId,
                allProjects: allProjects,
                modelArg: modelArg,
                description: description,
                enableImmediately: enableImmediately
            )
            automations.removeAll { $0.id == created.id }
            automations.insert(created, at: 0)
            automationsErrorText = nil
            await projectionStore.saveAutomations(automations)
            await refreshAutomations(silent: true)
            return true
        } catch {
            recordAutomationError(error)
            return false
        }
    }

    /// Updates an existing scheduled Automation via `ManageSidecar(SIDECAR_ACTION_UPDATE)`.
    @discardableResult
    public func updateAutomation(
        automationId: String,
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = ""
    ) async -> Bool {
        let trimmedName = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPrompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCron = cronExpression.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty, !trimmedPrompt.isEmpty, !trimmedCron.isEmpty else {
            automationsErrorText = "Please enter a name, schedule, and prompt."
            return false
        }

        automationsErrorText = nil
        let existing = automations.first(where: { $0.id == automationId })
        let originUuid = existing?.originInstanceUuid
        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil

        if isLive, let client = rpcClient {
            isMutatingAutomation = true
            defer { isMutatingAutomation = false }
            do {
                try await client.updateAutomation(
                    automationId: automationId,
                    displayName: trimmedName,
                    prompt: trimmedPrompt,
                    cronExpression: trimmedCron,
                    projectSlug: projectSlug,
                    projectId: projectId,
                    allProjects: allProjects,
                    modelArg: modelArg,
                    description: description,
                    instanceUuidOverride: originUuid
                )
            } catch {
                recordAutomationError(error)
                return false
            }
        }

        if let idx = automations.firstIndex(where: { $0.id == automationId }) {
            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: trimmedCron)
            let modelBadge = AutomationScheduleCodec.formatModelBadge(modelArg ?? automations[idx].modelLabel ?? "Flash")
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            automations[idx].title = trimmedName
            automations[idx].prompt = trimmedPrompt
            automations[idx].cronExpression = trimmedCron
            automations[idx].descriptionText = description
            automations[idx].projectSlug = slugLabel
            automations[idx].projectId = projectId
            automations[idx].allProjects = allProjects
            automations[idx].modelLabel = modelBadge
            automations[idx].scheduleSummary = "\(slugLabel) · \(humanSched) · \(modelBadge)"
            if automations[idx].section == .scheduled {
                automations[idx].nextRunText = AutomationScheduleCodec.nextFireDescription(from: trimmedCron)
            }
        }
        await projectionStore.saveAutomations(automations)
        if isLive {
            await refreshAutomations(silent: true)
        }
        return true
    }

    public func triggerAutomationNow(_ automationId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        notifyUserTaskDispatched()
        let previous = automations[idx]
        automations[idx].isRunningNow = true
        automations[idx].needsReview = false
        automations[idx].lastRunText = "Running now..."
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = previous.originInstanceUuid
        let entry = OutboxEntry(cascadeId: automationId, kind: .automationTrigger, messageText: "ManageSidecar:RUN_NOW")

        Task { [weak self] in
            await storeRef.enqueueOutbox(entry)
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.triggerAutomationNow(
                    automationId: automationId,
                    instanceUuidOverride: originUuid
                )
                await storeRef.removeOutboxEntry(id: entry.id)
                // Follow up briefly so newly spawned conversation links to `lastRunCascadeId`.
                try? await Task.sleep(nanoseconds: 1_800_000_000)
                await self?.refreshAutomations(silent: true)
                await self?.refreshWorkspacesAndSummaries()
                try? await Task.sleep(nanoseconds: 3_500_000_000)
                await self?.refreshAutomations(silent: true)
            } catch {
                guard let self else { return }
                await storeRef.removeOutboxEntry(id: entry.id)
                if let currentIdx = self.automations.firstIndex(where: { $0.id == automationId }) {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(error)
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public func pauseAutomation(_ automationId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        let previous = automations[idx]
        automations[idx].section = .paused
        automations[idx].isEnabled = false
        automations[idx].isRunningNow = false
        automations[idx].nextRunText = "Paused"
        automations[idx].lastRunText = "Paused · just now"
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = previous.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.setAutomationPaused(
                    automationId: automationId,
                    isPaused: true,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshAutomations(silent: true)
            } catch {
                guard let self else { return }
                if let currentIdx = self.automations.firstIndex(where: { $0.id == automationId }) {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(error)
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public func resumeAutomation(_ automationId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        let previous = automations[idx]
        let targetSection: AutomationSectionKind = previous.isScheduleBuiltin ? .scheduled : .alwaysOn
        automations[idx].section = targetSection
        automations[idx].isEnabled = true
        if targetSection == .scheduled {
            automations[idx].nextRunText = previous.cronExpression.isEmpty
                ? "Tomorrow, 08:00"
                : AutomationScheduleCodec.nextFireDescription(from: previous.cronExpression)
        } else {
            automations[idx].nextRunText = "Listening"
        }
        automations[idx].lastRunText = "Resumed · just now"
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = previous.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.setAutomationPaused(
                    automationId: automationId,
                    isPaused: false,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshAutomations(silent: true)
            } catch {
                guard let self else { return }
                if let currentIdx = self.automations.firstIndex(where: { $0.id == automationId }) {
                    self.automations[currentIdx] = previous
                }
                self.recordAutomationError(error)
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public func deleteAutomation(_ automationId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        let removed = automations.remove(at: idx)
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let snapshot = automations
        let storeRef = projectionStore
        let clientRef = rpcClient
        let originUuid = removed.originInstanceUuid

        Task { [weak self] in
            await storeRef.saveAutomations(snapshot)
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.deleteAutomation(
                    automationId: automationId,
                    instanceUuidOverride: originUuid
                )
                let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
                    removed.id,
                    originInstanceUuid: originUuid
                )
                if let self {
                    if isCloudTrigger,
                       let linkedCid = removed.lastRunCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !linkedCid.isEmpty {
                        let matchingIds = self.summaries
                            .filter { AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, linkedCid) }
                            .map(\.cascadeId)
                        if !matchingIds.isEmpty {
                            let matchSet = Set(matchingIds)
                            self.summaries.removeAll { matchSet.contains($0.cascadeId) }
                            for cid in matchSet {
                                self.stepsByCascadeId.removeValue(forKey: cid)
                                self.recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
                            }
                            await storeRef.saveProjectedSummaries(self.summaries)
                        }
                    }
                    await self.refreshAutomations(silent: true)
                    await self.refreshWorkspacesAndSummaries(
                        forceFullSync: true,
                        skipRelayMetadataProbe: true,
                        targetScope: isCloudTrigger ? .antigravityCloud : nil
                    )
                }
            } catch {
                guard let self else { return }
                let insertIdx = min(idx, self.automations.count)
                self.automations.insert(removed, at: insertIdx)
                self.recordAutomationError(error)
                await storeRef.saveAutomations(self.automations)
            }
        }
    }

    public var selectedAutomation: AutomationItem? {
        automations.first(where: { $0.id == selectedAutomationId }) ?? automations.first
    }

    public func openAutomationDetail(_ automationId: String) {
        selectedAutomationId = automationId
        isSidebarPresented = false
        activeRoute = .automationDetail(automationId)
    }

    public func openAutomationEdit(_ automationId: String) {
        selectedAutomationId = automationId
        presentedSheet = .automationEdit(automationId: automationId)
    }

    public func retryAutomationRun(automationId: String, runId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        if let runIdx = automations[idx].recentRuns.firstIndex(where: { $0.id == runId }) {
            automations[idx].recentRuns[runIdx].status = .running
            automations[idx].recentRuns[runIdx].relativeTimeLabel = "now"
            automations[idx].recentRuns[runIdx].summaryText = "Retrying run..."
        }
        triggerAutomationNow(automationId)
    }

    public func restartAutomation(_ automationId: String) {
        guard let idx = automations.firstIndex(where: { $0.id == automationId }) else { return }
        let originUuid = automations[idx].originInstanceUuid
        automations[idx].lastRunText = "Restarting..."
        automationsErrorText = nil

        let isLive = (hasPairedBackend || isLiveBackendConnected) && rpcClient != nil
        let clientRef = rpcClient
        Task { [weak self] in
            guard isLive, let clientRef else { return }
            do {
                try await clientRef.restartAutomation(
                    automationId: automationId,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshAutomations(silent: true)
            } catch {
                self?.recordAutomationError(error)
            }
        }
    }

    /// Opens an unsent draft composer pre-filled with the `/automation` workflow chip and editable guided prompt,
    /// matching Antigravity Desktop's "Create with Prompt" flow.
    /// Purely client-side and synchronous: does NOT wait on Automations RPCs, does NOT call `StartCascade`,
    /// does NOT auto-send, and does NOT add an entry to `summaries` until the user taps Send on an online host.
    public func openAutomationPromptDraft(prompt: String = "", projectSlug: String? = nil) {
        let trimmedRaw = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let strippedBody: String = {
            if trimmedRaw.lowercased() == "/automation" {
                return ""
            }
            if trimmedRaw.lowercased().hasPrefix("/automation ") {
                return String(trimmedRaw.dropFirst("/automation ".count)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            return trimmedRaw
        }()
        let initialBody = strippedBody.isEmpty ? Self.defaultAutomationGuidedPrompt : strippedBody

        let localHosts = pairedLocalHosts
        let defaultHostSelection: (instanceId: String?, hostname: String) = {
            switch selectedHostScope {
            case .localHost(let id, let name):
                if let matched = localHosts.first(where: { $0.instanceId == id || $0.hostname == name }) {
                    return (matched.instanceId, matched.hostname)
                }
                let cleanId = id.trimmingCharacters(in: .whitespacesAndNewlines)
                let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                return (cleanId.isEmpty ? nil : cleanId, cleanName.isEmpty ? activeHost.hostname : cleanName)
            case .allHosts, .antigravityCloud:
                if let activeUuid = activeLocalOriginInstanceUuid,
                   activeHost.instanceId != "antigravity-cloud",
                   isLocalHostOnline(instanceId: activeUuid, hostname: activeHost.hostname) {
                    return (activeUuid, activeHost.hostname)
                }
                if let onlineHost = localHosts.first(where: { isLocalHostOnline(instanceId: $0.instanceId, hostname: $0.hostname) }) {
                    return (onlineHost.instanceId, onlineHost.hostname)
                }
                if let activeUuid = activeLocalOriginInstanceUuid, activeHost.instanceId != "antigravity-cloud" {
                    return (activeUuid, activeHost.hostname)
                }
                if let firstLocal = localHosts.first {
                    return (firstLocal.instanceId, firstLocal.hostname)
                }
                return (nil, activeHost.hostname)
            }
        }()
        let defaultOriginUuid = defaultHostSelection.instanceId
        let defaultOriginHostName = defaultHostSelection.hostname
        let matchedProject: ProjectWorkspace? = {
            guard let explicit = projectSlug?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !explicit.isEmpty,
                  !AntigravityCloudDetector.isNoProjectSlug(explicit) else {
                return nil
            }
            return resolveTargetProject(
                for: explicit,
                isCloudOverride: false,
                preferredOriginUuid: defaultOriginUuid,
                preferredHostName: defaultOriginHostName,
                allowUnassignedMatch: false
            )
        }()
        let targetSlug = matchedProject?.id ?? AntigravityCloudDetector.noProjectDisplayName
        let workspaceUri = matchedProject?.workspaceUri ?? ""
        let draftOriginUuid: String? = {
            if let projUuid = matchedProject?.originInstanceUuid, !projUuid.isEmpty {
                return projUuid
            }
            return defaultOriginUuid
        }()
        let draftOriginHostName: String = {
            if let projHost = matchedProject?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                return projHost
            }
            return defaultOriginHostName
        }()

        cancelActiveStepSyncAndResetLoading()

        pendingDraftConversation = PendingDraftConversation(
            title: "New Automation",
            projectSlug: targetSlug,
            isCloud: false,
            workflowCommand: "/automation",
            defaultGuidedPrompt: Self.defaultAutomationGuidedPrompt,
            originInstanceUuid: draftOriginUuid,
            originHostName: draftOriginHostName
        )
        activeCascadeId = ""
        selectedProjectId = targetSlug
        selectedWorkspaceUri = workspaceUri
        composerWorkflowCommand = "/automation"
        composerDraftText = initialBody
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = true
        activeRoute = .cascadeChat("")
    }

    /// Discards an unsent draft conversation (e.g., tapping Back before sending) without creating any backend session.
    public func discardPendingDraftConversation() {
        guard pendingDraftConversation != nil else { return }
        pendingDraftConversation = nil
        composerWorkflowCommand = nil
        composerDraftText = ""
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = false
    }

    /// Removes unsent local draft conversations (`cas-*` / `cascade-new-*` / `locallyCreatedEmptyCascadeIds`)
    /// that have no sent messages so abandoned blank drafts never linger in memory, drawers, or disk caches.
    public func discardUnsentEmptyLocalDrafts(excluding keepCascadeId: String? = nil) {
        var candidates = Set<String>()
        for summary in summaries {
            let cid = summary.cascadeId
            guard cid != keepCascadeId,
                  !Self.esddFixtureCascadeIds.contains(cid),
                  isUnsentLocalNewConversation(cid) else { continue }
            candidates.insert(cid)
        }
        for cid in locallyCreatedEmptyCascadeIds where cid != keepCascadeId {
            guard !Self.esddFixtureCascadeIds.contains(cid),
                  isUnsentLocalNewConversation(cid) else { continue }
            candidates.insert(cid)
        }
        if !activeCascadeId.isEmpty,
           activeCascadeId != keepCascadeId,
           !Self.esddFixtureCascadeIds.contains(activeCascadeId),
           isUnsentLocalNewConversation(activeCascadeId) {
            candidates.insert(activeCascadeId)
        }
        guard !candidates.isEmpty else { return }
        summaries.removeAll { candidates.contains($0.cascadeId) }
        for cid in candidates {
            stepsByCascadeId.removeValue(forKey: cid)
            locallyCreatedEmptyCascadeIds.remove(cid)
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            knownCloudCascadeIds.remove(cid)
            clearPendingPinOverride(cascadeId: cid)
            conversationPermissionPresets.removeValue(forKey: cid)
            lastFailedSendByCascadeId.removeValue(forKey: cid)
            if activeCascadeId == cid {
                activeCascadeId = ""
            }
        }
    }

    /// Updates the target project for an unsent draft conversation (matching PC's `No Project ⌄` picker).
    public func updatePendingDraftProject(_ projectSlug: String) {
        guard var draft = pendingDraftConversation else { return }
        let trimmed = projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        let nextSlug = trimmed.isEmpty ? AntigravityCloudDetector.noProjectDisplayName : trimmed
        let defaultOriginUuid = draft.originInstanceUuid ?? activeLocalOriginInstanceUuid
        let defaultOriginHostName = draft.originHostName ?? activeHost.hostname

        if AntigravityCloudDetector.isNoProjectSlug(nextSlug) {
            let isCloudNoProj = nextSlug.lowercased().hasPrefix("cloud:")
            draft.projectSlug = isCloudNoProj
                ? "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                : AntigravityCloudDetector.noProjectDisplayName
            draft.isCloud = isCloudNoProj
            draft.originInstanceUuid = isCloudNoProj ? nil : defaultOriginUuid
            draft.originHostName = isCloudNoProj ? "Antigravity" : defaultOriginHostName
            selectedWorkspaceUri = ""
        } else if let proj = resolveTargetProject(
            for: nextSlug,
            isCloudOverride: nextSlug.lowercased().hasPrefix("cloud:") ? true : nil,
            preferredOriginUuid: defaultOriginUuid,
            preferredHostName: defaultOriginHostName,
            allowUnassignedMatch: false
        ), !proj.isNoProject {
            draft.projectSlug = proj.id
            draft.isCloud = (proj.runtime == .cloud)
            draft.originInstanceUuid = draft.isCloud
                ? proj.originInstanceUuid
                : (proj.originInstanceUuid?.isEmpty == false ? proj.originInstanceUuid : activeLocalOriginInstanceUuid)
            draft.originHostName = draft.isCloud
                ? "Antigravity"
                : ((!proj.hostName.isEmpty && proj.hostName != "Cloud") ? proj.hostName : activeHost.hostname)
            selectedWorkspaceUri = proj.workspaceUri
        } else {
            let isCloudSlug = nextSlug.lowercased().hasPrefix("cloud:")
            draft.projectSlug = nextSlug
            draft.isCloud = isCloudSlug
            draft.originInstanceUuid = isCloudSlug ? nil : defaultOriginUuid
            draft.originHostName = isCloudSlug ? "Antigravity" : defaultOriginHostName
            selectedWorkspaceUri = ""
        }
        pendingDraftConversation = draft
        selectedProjectId = draft.projectSlug
    }

    /// Synchronously switches the target desktop host on an unsent draft conversation (zero network wait)
    /// and reconciles the draft's selected project against the newly selected host.
    public func updatePendingDraftHost(instanceId: String, hostname: String) {
        guard var draft = pendingDraftConversation else { return }
        let trimmedId = instanceId.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        draft.originInstanceUuid = trimmedId.isEmpty ? nil : trimmedId
        draft.originHostName = trimmedName.isEmpty ? activeHost.hostname : trimmedName
        draft.isCloud = false

        let newScope = AgentsHostFilterScope.localHost(
            id: draft.originInstanceUuid ?? activeHost.instanceId,
            name: draft.originHostName ?? activeHost.hostname
        )
        if !AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug),
           let existingProj = projects.first(where: { $0.id == draft.projectSlug || $0.name == draft.projectSlug }) {
            let stillMatches = existingProj.runtime != .cloud
                && (pairedLocalHosts.count <= 1 || projectMatchesHostScope(existingProj, scope: newScope))
            if !stillMatches {
                draft.projectSlug = AntigravityCloudDetector.noProjectDisplayName
                selectedProjectId = draft.projectSlug
                selectedWorkspaceUri = ""
            }
        }
        pendingDraftConversation = draft
    }

    /// Whether the target host of the current unsent pending draft is online and ready to send.
    /// Returns `true` when there is no pending draft or in unpaired/ESDD verification mode.
    public var isPendingDraftTargetHostOnline: Bool {
        guard let draft = pendingDraftConversation, activeCascadeId.isEmpty else { return true }
        guard hasPairedBackend || isLiveBackendConnected else { return true }
        guard isDeviceNetworkReachable else { return false }
        if draft.isCloud {
            if activeHost.channel == .cloudRelay {
                return isCloudOnline && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        return isLocalHostOnline(
            instanceId: draft.originInstanceUuid,
            hostname: draft.originHostName ?? activeHost.hostname
        )
    }

    /// Backwards-compatible alias that opens the interactive `/automation` prompt draft without auto-sending.
    public func createAutomationWithAgent(prompt: String = "", projectSlug: String? = nil) {
        openAutomationPromptDraft(prompt: prompt, projectSlug: projectSlug)
    }

}
