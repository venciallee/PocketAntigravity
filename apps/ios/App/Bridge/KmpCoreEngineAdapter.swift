import Foundation
import AntigravityData
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared
#endif

/// Main-app bridge connecting `AntigravitySessionStore` to the Kotlin Multiplatform
/// `AntigravityShared.xcframework` (`Ktor Darwin` + `SKIE` + `AntigravityCoreCoordinator`).
///
/// Only compiled into the `Antigravity` iOS application target (never into WidgetKit or Share Extensions).
public final class KmpCoreEngineAdapter: AntigravityKmpEnginePort, @unchecked Sendable {

    #if canImport(AntigravityShared)
    private let coordinator: AntigravityShared.AntigravityCoreCoordinator

    public init(coordinator: AntigravityShared.AntigravityCoreCoordinator) {
        self.coordinator = coordinator
    }

    public static func makeDefault() -> (any AntigravityKmpEnginePort)? {
        // Swift `AntigravitySessionStore.networkMonitor` is the single authoritative `NWPathMonitor`
        // on iOS (since `createCoordinatorWithSyncPorts` runs with `enableForegroundHeartbeatLoop = false`).
        // Passing `NoopNetworkReachabilityMonitor()` eliminates dual-monitor races and prevents a second
        // monitor from emitting stale `isConnected = false` snapshots right after Swift recovers.
        let coordinator = AntigravitySharedFacade.shared.createCoordinatorWithSyncPorts(
            secretStore: KmpKeychainSecretStore(),
            networkMonitor: AntigravityShared.NoopNetworkReachabilityMonitor(),
            powerStateProvider: KmpPowerStateAdapter(),
            preferencesStore: KmpUserDefaultsPreferencesAdapter(),
            liveCookieProvider: KmpWebKitCookieProvider(),
            fileBlobStore: KmpDiskFileBlobStore()
        )
        return KmpCoreEngineAdapter(coordinator: coordinator)
    }

    public var engineName: String {
        "KMP-Ktor-Darwin-SKIE (\(AntigravitySharedFacade.shared.CORE_VERSION))"
    }

    public func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> AntigravityData.BackendHandshakeResult {
        do {
            let result = try await coordinator.connectDirectLan(
                endpointUrlString: endpointURLString,
                csrfToken: csrfToken,
                certSha256: certSHA256,
                hostName: hostName,
                isRestoringSavedSession: isRestoringSavedSession,
                startSummaryStream: true
            )
            return KmpModelConverters.toSwiftHandshake(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> AntigravityData.BackendHandshakeResult {
        if !sessionCookie.isEmpty {
            CloudRelayLiveCookieCache.shared.update(sessionCookie)
        }
        do {
            let result = try await coordinator.connectCloudRelay(
                relayUrlString: relayURLString,
                sessionCookie: sessionCookie,
                authUser: authUser,
                resolvedInstanceUuid: resolvedInstanceUuid,
                relayApiKey: relayApiKey,
                hostName: hostName,
                isRestoringSavedSession: isRestoringSavedSession,
                strictTargetMatch: strictTargetMatch,
                startSummaryStream: true
            )
            return KmpModelConverters.toSwiftHandshake(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: false
        )
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        try await probeHostReachability(
            allowCrossHostFallback: allowCrossHostFallback,
            verifyEndToEnd: verifyEndToEnd,
            deferOfflineTransition: false
        )
    }

    public func probeHostReachability(
        allowCrossHostFallback: Bool,
        verifyEndToEnd: Bool,
        deferOfflineTransition: Bool
    ) async throws -> AntigravityData.HostReachabilityProbeResult {
        do {
            let result = try await coordinator.probeHostReachability(
                allowCrossHostFallback: allowCrossHostFallback,
                verifyEndToEnd: verifyEndToEnd,
                deferOfflineTransition: deferOfflineTransition
            )
            return KmpModelConverters.toSwiftProbeResult(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func refreshWorkspacesAndSummaries(
        hostScope: AntigravityData.AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> AntigravityData.KmpFederatedSyncResult {
        do {
            let kmpScope = KmpModelConverters.toKmpHostScope(hostScope)
            let result = try await coordinator.refreshWorkspacesAndSummaries(
                hostScope: kmpScope,
                skipRelayListRefresh: skipRelayListRefresh
            )
            return KmpModelConverters.toSwiftFederatedSync(result)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.syncSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func forceSyncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.forceSyncSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchBinaryStepDelta(
        cascadeId: String,
        startIndex: Int,
        knownStepCount: Int,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.fetchBinaryStepDelta(
                cascadeId: cascadeId,
                startIndex: Int32(startIndex),
                knownStepCount: Int32(knownStepCount),
                instanceUuidOverride: instanceUuidOverride
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func preloadSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?,
        requireRemoteRefresh: Bool
    ) async throws -> [AntigravityData.CascadeStep] {
        do {
            let steps = try await coordinator.preloadSteps(
                cascadeId: cascadeId,
                knownStepCount: Int32(knownStepCount),
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride,
                requireRemoteRefresh: requireRemoteRefresh
            )
            return steps.map(KmpModelConverters.toSwiftStep)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var supportsNativeLiveChatStream: Bool { true }

    public func startLiveChatStream(
        cascadeId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) {
        coordinator.startLiveChatStream(
            cascadeId: cascadeId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func stopLiveChatStream() {
        coordinator.stopLiveChatStream()
    }

    public func liveChatUpdatesStream() -> AsyncStream<AntigravityData.KmpLiveChatUpdate> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                for await update in self.coordinator.liveChatUpdates {
                    if Task.isCancelled { break }
                    let mappedSteps = update.steps.map(KmpModelConverters.toSwiftStep)
                    let mappedWaiting = update.pendingWaitingSteps.map(KmpModelConverters.toSwiftStep)
                    continuation.yield(
                        AntigravityData.KmpLiveChatUpdate(
                            cascadeId: update.cascadeId,
                            steps: mappedSteps,
                            totalLength: update.totalLength.map { Int($0.int32Value) },
                            runStatus: update.runStatus,
                            isSnapshotComplete: update.isSnapshotComplete,
                            pendingWaitingSteps: mappedWaiting,
                            hasWaitingStepsUpdate: update.hasWaitingStepsUpdate
                        )
                    )
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        try await startConversation(
            workspaceUri: workspaceUri,
            initialPrompt: initialPrompt,
            modelId: modelId,
            cloudProjectId: cloudProjectId,
            isCloud: isCloud,
            instanceUuidOverride: instanceUuidOverride,
            localProjectId: nil
        )
    }

    public func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?,
        localProjectId: String?
    ) async throws -> String {
        do {
            return try await coordinator.startConversation(
                workspaceUri: workspaceUri,
                initialPrompt: initialPrompt,
                modelId: modelId,
                cloudProjectId: cloudProjectId,
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride,
                localProjectId: localProjectId
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> AntigravityData.KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: nil,
            deliveryStrategy: .unspecified
        )
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy
    ) async throws -> AntigravityData.KmpSendMessageResult {
        try await sendMessage(
            cascadeId: cascadeId,
            message: message,
            workspaceUri: workspaceUri,
            attachments: attachments,
            modelId: modelId,
            effort: effort,
            mode: mode,
            agentPersona: agentPersona,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            permissionPreset: permissionPreset,
            instanceUuidOverride: instanceUuidOverride,
            isOptimisticDraft: isOptimisticDraft,
            localProjectId: localProjectId,
            deliveryStrategy: deliveryStrategy,
            clientMessageId: nil
        )
    }

    public func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [AntigravityData.ComposerAttachmentChip],
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AntigravityData.AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool,
        localProjectId: String?,
        deliveryStrategy: AntigravityData.MessageDeliveryStrategy,
        clientMessageId: String?
    ) async throws -> AntigravityData.KmpSendMessageResult {
        do {
            let kmpAttachments = attachments.map(KmpModelConverters.toKmpAttachment)
            let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
            let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
            let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: permissionPreset?.rawValue)
            let kmpDelivery = KmpBridgeHelpers.shared.messageDeliveryStrategyFromRaw(rawValue: deliveryStrategy.protoWireName)

            let outcome = try await coordinator.sendMessage(
                cascadeId: cascadeId,
                message: message,
                workspaceUri: workspaceUri,
                attachments: kmpAttachments,
                modelId: modelId,
                effort: kmpEffort,
                mode: kmpMode,
                agentPersona: agentPersona,
                isCloud: isCloud,
                cloudProjectId: cloudProjectId,
                permissionPreset: kmpPreset,
                instanceUuidOverride: instanceUuidOverride,
                isOptimisticDraft: isOptimisticDraft,
                localProjectId: localProjectId,
                deliveryStrategy: kmpDelivery,
                preserveDraftInput: false,
                clientMessageId: clientMessageId
            )
            return AntigravityData.KmpSendMessageResult(
                resolvedCascadeId: outcome.resolvedCascadeId,
                dispatchedLive: outcome.dispatchedLive,
                queuedInOutbox: outcome.queuedInOutbox,
                errorMessage: outcome.errorMessage,
                hostOfflineDetected: outcome.hostOfflineDetected,
                deferredToFollowUpQueue: outcome.deferredToFollowUpQueue
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func resolveWaitingInteraction(
        step: AntigravityData.CascadeStep,
        decision: AntigravityData.InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.CascadeUserInteractionPayload {
        do {
            let kmpStep = KmpModelConverters.toKmpStepForInteraction(step)
            let kmpDecision = KmpModelConverters.toKmpDecision(decision)
            let payload = try await coordinator.resolveWaitingInteraction(
                cascadeId: step.cascadeId,
                stepIndex: Int32(step.stepIndex),
                decision: kmpDecision,
                workspaceUri: workspaceUri,
                instanceUuidOverride: instanceUuidOverride,
                stepOverride: kmpStep
            )
            return KmpModelConverters.toSwiftInteractionPayload(payload)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func cancelActiveTurn(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.cancelActiveTurn(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func replayPendingOutbox(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> Int {
        let outcome = await replayPendingOutboxWithMigrations(modelId: modelId, effort: effort, mode: mode)
        return outcome.replayedCount
    }

    public func replayPendingOutboxWithMigrations(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> AntigravityData.KmpOutboxReplayResult {
        let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
        let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
        let result = try? await coordinator.replayPendingOutbox(
            modelId: modelId,
            effort: kmpEffort,
            mode: kmpMode
        )
        let migrated: [String: String] = result?.migratedCascadeIds ?? [:]
        return AntigravityData.KmpOutboxReplayResult(
            replayedCount: Int(result?.replayedCount ?? 0),
            migratedCascadeIds: migrated
        )
    }

    public func replayPendingOutboxNow(
        modelId: String,
        effort: AntigravityData.ThinkingEffortLevel,
        mode: AntigravityData.CascadeExecutionMode
    ) async -> AntigravityData.KmpOutboxReplayResult {
        let kmpEffort = KmpBridgeHelpers.shared.thinkingEffortFromCli(cliValue: effort.cliValue)
        let kmpMode = KmpBridgeHelpers.shared.executionModeFromIsPlanning(isPlanning: mode == .planning)
        let result = try? await coordinator.replayPendingOutboxNow(
            modelId: modelId,
            effort: kmpEffort,
            mode: kmpMode
        )
        let migrated: [String: String] = result?.migratedCascadeIds ?? [:]
        return AntigravityData.KmpOutboxReplayResult(
            replayedCount: Int(result?.replayedCount ?? 0),
            migratedCascadeIds: migrated
        )
    }

    public func dismissFailedSend(cascadeId: String) async -> Bool {
        let removed = try? await coordinator.dismissFailedSend(cascadeId: cascadeId)
        return removed?.boolValue ?? false
    }

    public func hydratePersistedDeliveryState() async -> Bool {
        let hasPending = try? await coordinator.hydratePersistedDeliveryState()
        return hasPending?.boolValue ?? false
    }

    public func chatDeliveryStateUpdatesStream() -> AsyncStream<AntigravityData.KmpChatDeliveryStateSnapshot> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYielded: AntigravityData.KmpChatDeliveryStateSnapshot? = nil
                for await chatState in self.coordinator.chatState {
                    if Task.isCancelled { break }
                    var failedMap: [String: AntigravityData.PersistedFailedSendRecord] = [:]
                    for (cid, req) in chatState.lastFailedSendByCascadeId {
                        failedMap[cid] = KmpModelConverters.toSwiftFailedSend(req)
                    }
                    var retryingMap: [String: AntigravityData.KmpOutboxRetryInfo] = [:]
                    for (cid, status) in chatState.retryingOutboxByCascadeId {
                        retryingMap[cid] = KmpModelConverters.toSwiftOutboxRetry(status)
                    }
                    let snapshot = AntigravityData.KmpChatDeliveryStateSnapshot(
                        pendingOutboxCount: Int(chatState.pendingOutboxCount),
                        failedSendsByCascadeId: failedMap,
                        retryingByCascadeId: retryingMap,
                        migratedCascadeIds: chatState.lastMigratedCascadeIds
                    )
                    if snapshot != lastYielded {
                        lastYielded = snapshot
                        continuation.yield(snapshot)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AntigravityData.AutomationItem]? {
        do {
            guard let kmpItems = try await coordinator.listAutomations(
                includeAllOnlineLocalHosts: includeAllOnlineLocalHosts
            ) else {
                return nil
            }
            return kmpItems.map(KmpModelConverters.toSwiftAutomation)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func listCloudTriggerOptions() async throws -> AntigravityData.CloudTriggerAuthState? {
        do {
            guard let kmpState = try await coordinator.listCloudTriggerOptions() else {
                return nil
            }
            return KmpModelConverters.toSwiftCloudTriggerAuthState(kmpState)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func renewCloudTriggerCredentials(
        triggerIds: [String]
    ) async throws -> AntigravityData.CloudTriggerRenewCredentialsResult? {
        do {
            guard let kmpResult = try await coordinator.renewCloudTriggerCredentials(triggerIds: triggerIds) else {
                return nil
            }
            return KmpModelConverters.toSwiftCloudTriggerRenewResult(kmpResult)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func switchToRelayInstance(_ instance: AntigravityData.RelayInstanceInfo) async {
        let kmpInst = KmpModelConverters.toKmpRelayInstance(instance)
        try? await coordinator.switchToRelayInstance(instance: kmpInst)
    }

    public func summaryUpdatesStream() -> AsyncStream<[AntigravityData.CascadeSummary]> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                for await syncState in self.coordinator.syncState {
                    if Task.isCancelled { break }
                    let mapped = syncState.summaries.map(KmpModelConverters.toSwiftSummary)
                    if !mapped.isEmpty {
                        continuation.yield(mapped)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public func connectionStateUpdatesStream() -> AsyncStream<AntigravityData.KmpConnectionStateSnapshot> {
        return AsyncStream { continuation in
            let task = Task.detached(priority: .userInitiated) { [self] in
                var lastYielded: AntigravityData.KmpConnectionStateSnapshot? = nil
                for await connState in self.coordinator.connectionState {
                    if Task.isCancelled { break }
                    let activeHost = connState.activeHost
                    let isRelay = activeHost.map {
                        KmpBridgeHelpers.shared.isCloudRelayChannel(channel: $0.channel)
                    } ?? false
                    let snapshot = AntigravityData.KmpConnectionStateSnapshot(
                        hasPairedBackend: connState.hasPairedBackend,
                        isConnected: connState.isConnected,
                        isCloudOnline: connState.isCloudOnline,
                        isConnecting: connState.isConnecting,
                        requiresCloudSignIn: connState.requiresCloudSignIn,
                        statusText: connState.statusText,
                        errorText: connState.errorText,
                        activeHostInstanceId: activeHost?.instanceId,
                        activeHostName: activeHost?.hostname,
                        activeHostIsOnline: activeHost?.isOnline ?? false,
                        isCloudRelay: isRelay,
                        availableRelayInstances: connState.availableRelayInstances.map(KmpModelConverters.toSwiftRelayInstance),
                        lastPingLatencyMs: connState.lastPingLatencyMs.map { Int($0.int32Value) }
                    )
                    if snapshot != lastYielded {
                        lastYielded = snapshot
                        continuation.yield(snapshot)
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    public var isSummaryStreamHealthy: Bool {
        coordinator.isSummaryStreamHealthy()
    }

    public var isUsingShortPollingFallback: Bool {
        coordinator.isUsingShortPollingFallback()
    }

    public var connectionDiagnosticsReport: String {
        coordinator.connectionDiagnosticsReport()
    }

    public var hasActiveBackendClient: Bool {
        coordinator.hasActiveBackendClient()
    }

    public func onBackground() {
        coordinator.onBackground()
    }

    public func onForeground() async {
        try? await coordinator.onForeground()
    }

    public func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool {
        let active = try? await coordinator.ensureSummaryStreamRunning(forceRestart: forceRestart)
        return active?.boolValue ?? false
    }

    public func stopSummaryStream() {
        coordinator.stopSummaryStream()
    }

    public func resetTransportConnectionPool(reason: String, force: Bool) async {
        try? await coordinator.resetTransportConnectionPool(reason: reason, force: force)
    }

    public func renewCloudSessionIfStale(force: Bool) async -> Bool {
        let outcome = try? await coordinator.renewCloudSessionIfStale(force: force)
        return outcome?.cookieHeader != nil
    }

    public func disconnectAndClearCredentials() async {
        try? await coordinator.disconnectAndClearCredentials()
    }

    public func fetchUserDisplayName() async -> String? {
        do {
            return try await coordinator.refreshUserProfile()
        } catch {
            return nil
        }
    }

    public func fetchModelCatalog(
        forceRefresh: Bool
    ) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? {
        await fetchModelCatalog(forceRefresh: forceRefresh, preferCloud: false)
    }

    public func fetchModelCatalog(
        forceRefresh: Bool,
        preferCloud: Bool
    ) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? {
        do {
            guard let kmpResult = try await coordinator.refreshModelCatalog(
                forceRefresh: forceRefresh,
                preferCloudOverride: KotlinBoolean(bool: preferCloud)
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftModelCatalog(kmpResult)
        } catch {
            return nil
        }
    }

    public func resolveGitHubPullRequests(
        _ pullRequests: [AntigravityData.GitHubPullRequestInfo],
        forceRefresh: Bool
    ) async -> [AntigravityData.GitHubPullRequestInfo] {
        guard !pullRequests.isEmpty else { return [] }
        do {
            let kmpList = pullRequests.map(KmpModelConverters.toKmpPullRequest)
            let resolved = try await coordinator.resolveGitHubPullRequests(
                pullRequests: kmpList,
                forceRefresh: forceRefresh
            )
            return resolved.map(KmpModelConverters.toSwiftPullRequest)
        } catch {
            return []
        }
    }

    public func markPullRequestOpenedExternally(_ pullRequest: AntigravityData.GitHubPullRequestInfo) {
        coordinator.markPullRequestOpenedExternally(pr: KmpModelConverters.toKmpPullRequest(pullRequest))
    }

    public var supportsNativePinSync: Bool { true }

    public func setAutoPinOnMessage(_ enabled: Bool) {
        coordinator.setAutoPinOnMessage(enabled: enabled)
    }

    public func pinConversation(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationPinned(
                cascadeId: cascadeId,
                isPinned: isPinned,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func renameConversation(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.renameConversationRemote(
                cascadeId: cascadeId,
                newTitle: newTitle,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setConversationUnread(
        cascadeId: String,
        isUnread: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationUnread(
                cascadeId: cascadeId,
                isUnread: isUnread,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func setConversationArchived(
        cascadeId: String,
        isArchived: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.setConversationArchivedRemote(
                cascadeId: cascadeId,
                isArchived: isArchived,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func deleteConversation(
        cascadeId: String,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.deleteConversationRemote(
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var supportsNativeCustomizations: Bool { true }

    public func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.CustomizationsCatalog {
        do {
            let catalog = try await coordinator.fetchCustomizationsCatalog(
                workspaceUris: workspaceUris,
                instanceUuidOverride: instanceUuidOverride
            )
            return KmpModelConverters.toSwiftCustomizationsCatalog(catalog)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [AntigravityData.SlashCommandItem]? {
        do {
            let items = try await coordinator.refreshSlashCommands(
                workspaceUris: workspaceUris,
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride,
                force: true
            )
            guard let items else { return nil }
            let knownByLower = Dictionary(
                uniqueKeysWithValues: AntigravityData.SlashCommandItem.allCommands.map { ($0.command.lowercased(), $0) }
            )
            return items.map { item in
                let lower = item.command.lowercased()
                let known = knownByLower[lower]
                let category: AntigravityData.SlashCommandCategory = {
                    switch item.category {
                    case .featured: return .featured
                    case .appOnly: return .appOnly
                    case .customSkill: return .customSkill
                    default: return .appAndCLI
                    }
                }()
                let execKind: AntigravityData.SlashCommandExecutionKind = (item.executionKind == .clientAction)
                    ? .clientAction
                    : .promptPrefix
                let icon: AntigravityData.SemanticIcon = known?.icon
                    ?? (category == .customSkill ? .commandCustomSkill : .commandWorkflow)
                return AntigravityData.SlashCommandItem(
                    command: item.command,
                    title: item.title,
                    summary: item.summary,
                    icon: icon,
                    category: category,
                    availableInRemoteAgent: item.availableInRemoteAgent,
                    requiresPaidPlan: item.requiresPaidPlan,
                    aliases: item.aliases,
                    executionKind: execKind,
                    availableInNewConversation: item.availableInNewConversation,
                    scopeLabel: item.scopeLabel,
                    isBuiltInSkill: item.isBuiltInSkill
                )
            }
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func searchWorkspaceFiles(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int
    ) async throws -> AntigravityData.WorkspaceFileSearchResult {
        do {
            let result = try await coordinator.searchWorkspaceFilesForMention(
                query: query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                limit: Int32(limit)
            )
            let files = result.files.map { item in
                AntigravityData.WorkspaceFileSearchItem(
                    path: item.path,
                    displayName: item.displayName,
                    uri: item.uri,
                    isDirectory: item.isDirectory,
                    isRecent: item.isRecent
                )
            }
            return AntigravityData.WorkspaceFileSearchResult(
                files: files,
                isHostUnsupported: result.isHostUnsupported,
                unsupportedMessage: result.unsupportedMessage,
                errorMessage: result.errorMessage
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            try await coordinator.togglePlugin(
                pluginId: pluginId,
                isEnabled: isEnabled,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func submitStepFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: AntigravityData.MessageFeedbackKind?,
        modelName: String,
        executionId: String,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws {
        do {
            let kmpFeedback = feedback.map {
                KmpBridgeHelpers.shared.messageFeedbackKindFromWire(rawValue: $0.rawValue)
            }
            try await coordinator.setStepFeedback(
                cascadeId: cascadeId,
                stepIndex: Int32(stepIndex),
                feedback: kmpFeedback,
                modelName: modelName,
                executionId: executionId,
                isCloud: isCloud,
                instanceUuidOverride: instanceUuidOverride
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func forkConversation(
        cascadeId: String,
        forkAtStepIndex: Int,
        target: AntigravityData.ForkConversationTarget,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.ForkConversationResult? {
        do {
            let kmpTarget = KmpBridgeHelpers.shared.forkConversationTargetFromWire(rawValue: target.rawValue)
            guard let res = try await coordinator.forkConversation(
                cascadeId: cascadeId,
                forkAtStepIndex: Int32(forkAtStepIndex),
                target: kmpTarget,
                isCloudOverride: KotlinBoolean(bool: isCloud),
                instanceUuidOverride: instanceUuidOverride
            ) else {
                if let errText = coordinator.chatState.value.stepLoadErrorText,
                   !errText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    throw AntigravityRPCError.httpError(statusCode: 500, body: errText)
                }
                return nil
            }
            return AntigravityData.ForkConversationResult(
                newCascadeId: res.newCascadeId,
                newWorkspaceUri: res.newWorkspaceUri,
                newWorkspaceName: res.newWorkspaceName,
                forkedAtStepIndex: Int(res.forkedAtStepIndex),
                newProjectId: res.newProjectId,
                newEnvironmentId: res.newEnvironmentId,
                warnings: res.warnings
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public var supportsNativePermissionSync: Bool { true }

    public func fetchSyncedPermissionSettings(
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.SyncedPermissionSettingsSnapshot? {
        do {
            guard let snapshot = try await coordinator.refreshPermissionSettings(
                instanceUuidOverride: instanceUuidOverride
            ) else {
                return nil
            }
            return KmpModelConverters.toSwiftPermissionSettingsSnapshot(snapshot)
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func updateGlobalPermissionPreset(
        _ preset: AntigravityData.AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.PermissionPresetWriteResult {
        do {
            guard let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: preset.rawValue) else {
                return AntigravityData.PermissionPresetWriteResult(succeeded: false)
            }
            let res = try await coordinator.updateGlobalPermissionPreset(
                preset: kmpPreset,
                isRemote: isRemote,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.PermissionPresetWriteResult(
                succeeded: res.succeeded,
                errorMessage: res.errorMessage
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func updateConversationPermissionPreset(
        cascadeId: String?,
        preset: AntigravityData.AgentPermissionPreset,
        isRemote: Bool,
        instanceUuidOverride: String?
    ) async throws -> AntigravityData.PermissionPresetWriteResult {
        do {
            guard let kmpPreset = KmpBridgeHelpers.shared.permissionPresetFromRaw(rawValue: preset.rawValue) else {
                return AntigravityData.PermissionPresetWriteResult(succeeded: false)
            }
            let res = try await coordinator.updateConversationPermissionPreset(
                cascadeId: cascadeId,
                preset: kmpPreset,
                isRemote: isRemote,
                instanceUuidOverride: instanceUuidOverride
            )
            return AntigravityData.PermissionPresetWriteResult(
                succeeded: res.succeeded,
                errorMessage: res.errorMessage
            )
        } catch {
            throw KmpModelConverters.mapKmpError(error)
        }
    }

    public func resolveEmbedResource(
        uri: String,
        cascadeId: String?
    ) async -> AntigravityData.ResolvedEmbedResource? {
        guard let kmp = try? await coordinator.resolveEmbedResource(
            uri: uri,
            cascadeId: cascadeId
        ) else {
            return nil
        }
        return KmpModelConverters.toSwiftResolvedEmbedResource(kmp)
    }

    public func fetchEmbedResourceChunk(
        uri: String,
        offset: Int64,
        cascadeId: String?
    ) async -> AntigravityData.ResolvedEmbedResource? {
        guard let kmp = try? await coordinator.fetchEmbedResourceChunk(
            uri: uri,
            offset: offset,
            cascadeId: cascadeId
        ) else {
            return nil
        }
        return KmpModelConverters.toSwiftResolvedEmbedResource(kmp)
    }

    public var lastHandshakeDiagnostic: String {
        coordinator.lastHandshakeDiagnostic()
    }
    #else
    public static func makeDefault() -> (any AntigravityKmpEnginePort)? { nil }
    public var engineName: String { "Unavailable" }
    public var isSummaryStreamHealthy: Bool { false }
    public var isUsingShortPollingFallback: Bool { false }
    public var connectionDiagnosticsReport: String { "" }
    public var hasActiveBackendClient: Bool { false }
    public func resolveEmbedResource(uri: String, cascadeId: String?) async -> AntigravityData.ResolvedEmbedResource? { nil }
    public func fetchEmbedResourceChunk(uri: String, offset: Int64, cascadeId: String?) async -> AntigravityData.ResolvedEmbedResource? { nil }
    public var lastHandshakeDiagnostic: String { "" }
    public func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> AntigravityData.BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    public func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> AntigravityData.BackendHandshakeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func probeHostReachability(allowCrossHostFallback: Bool, verifyEndToEnd: Bool, deferOfflineTransition: Bool) async throws -> AntigravityData.HostReachabilityProbeResult { throw AntigravityRPCError.invalidEndpoint }
    public func refreshWorkspacesAndSummaries(hostScope: AntigravityData.AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> AntigravityData.KmpFederatedSyncResult { throw AntigravityRPCError.invalidEndpoint }
    public func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [AntigravityData.CascadeStep] { [] }
    public func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [AntigravityData.CascadeStep] { [] }
    public func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    public func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [AntigravityData.ComposerAttachmentChip], modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AntigravityData.AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> AntigravityData.KmpSendMessageResult { KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: false, queuedInOutbox: false) }
    public func resolveWaitingInteraction(step: AntigravityData.CascadeStep, decision: AntigravityData.InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> AntigravityData.CascadeUserInteractionPayload { throw AntigravityRPCError.interactionRejected }
    public func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    public func replayPendingOutbox(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> Int { 0 }
    public func replayPendingOutboxWithMigrations(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> AntigravityData.KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
    public func replayPendingOutboxNow(modelId: String, effort: AntigravityData.ThinkingEffortLevel, mode: AntigravityData.CascadeExecutionMode) async -> AntigravityData.KmpOutboxReplayResult { KmpOutboxReplayResult(replayedCount: 0) }
    public func dismissFailedSend(cascadeId: String) async -> Bool { false }
    public func hydratePersistedDeliveryState() async -> Bool { false }
    public func chatDeliveryStateUpdatesStream() -> AsyncStream<AntigravityData.KmpChatDeliveryStateSnapshot> { AsyncStream { $0.finish() } }
    public func listAutomations(includeAllOnlineLocalHosts: Bool) async throws -> [AntigravityData.AutomationItem]? { nil }
    public func listCloudTriggerOptions() async throws -> AntigravityData.CloudTriggerAuthState? { nil }
    public func renewCloudTriggerCredentials(triggerIds: [String]) async throws -> AntigravityData.CloudTriggerRenewCredentialsResult? { nil }
    public func switchToRelayInstance(_ instance: AntigravityData.RelayInstanceInfo) async {}
    public func summaryUpdatesStream() -> AsyncStream<[AntigravityData.CascadeSummary]> { AsyncStream { $0.finish() } }
    public func onBackground() {}
    public func onForeground() async {}
    public func ensureSummaryStreamRunning(forceRestart: Bool) async -> Bool { false }
    public func stopSummaryStream() {}
    public func resetTransportConnectionPool(reason: String, force: Bool) async {}
    public func renewCloudSessionIfStale(force: Bool) async -> Bool { false }
    public func disconnectAndClearCredentials() async {}
    public func fetchUserDisplayName() async -> String? { nil }
    public func fetchModelCatalog(forceRefresh: Bool) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? { nil }
    public func fetchModelCatalog(forceRefresh: Bool, preferCloud: Bool) async -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult? { nil }
    public func resolveGitHubPullRequests(_ pullRequests: [AntigravityData.GitHubPullRequestInfo], forceRefresh: Bool) async -> [AntigravityData.GitHubPullRequestInfo] { [] }
    public func markPullRequestOpenedExternally(_ pullRequest: AntigravityData.GitHubPullRequestInfo) {}
    #endif
}
