import Foundation

/// Composer actions, message queueing, step expansion, biometric approvals, structured questions, /btw, overview, and voice mode.
extension AntigravitySessionStore {
    // MARK: - Add Context & Composer Actions (`UE07`, `UE08`, `UE09`)

    public func toggleContextCandidate(_ candidateId: String) {
        guard let idx = contextCandidates.firstIndex(where: { $0.id == candidateId }) else { return }
        contextCandidates[idx].isSelected.toggle()
    }

    public func applySelectedContextToComposer() {
        for candidate in contextCandidates where candidate.isSelected {
            if candidate.isActionTrigger {
                if !composerDraftText.hasPrefix(candidate.chipLabel) {
                    composerDraftText = "\(candidate.chipLabel) \(composerDraftText)".trimmingCharacters(in: .whitespaces)
                }
            } else if !composerAttachments.contains(where: { $0.label == candidate.chipLabel }) {
                composerAttachments.append(
                    ComposerAttachmentChip(
                        id: "chip-\(candidate.id)",
                        kind: candidate.attachmentKind,
                        label: candidate.chipLabel,
                        targetUri: "antigravity://context/\(candidate.id)"
                    )
                )
            }
        }
        presentedSheet = nil
    }

    public func applySlashCommand(_ item: SlashCommandItem) {
        if item.executionKind == .clientAction {
            composerDraftText = ""
            isSlashPopupDismissedManually = false
            _ = executeImmediateSlashClientAction(item)
            return
        }
        composerDraftText = SlashCommandItem.applySelection(item, toDraft: composerDraftText)
        isSlashPopupDismissedManually = true
    }

    /// Executes client-side utility slash commands (`/new`, `/clear`, `/model`, `/mode`, `/permissions`).
    /// Returns `true` if handled locally without sending a prompt message to the backend.
    @discardableResult
    public func executeImmediateSlashClientAction(_ item: SlashCommandItem) -> Bool {
        guard item.executionKind == .clientAction else { return false }
        switch item.command.lowercased() {
        case "/model":
            presentedSheet = .modelAndMode
            return true
        case "/permissions":
            presentedSheet = .permissionsPreset
            return true
        case "/new":
            composerAttachments.removeAll()
            let targetProj = selectedProjectId.isEmpty
                ? (projects.first(where: { projectMatchesHostScope($0) && !$0.isNoProject })?.id
                    ?? AntigravityCloudDetector.noProjectDisplayName)
                : selectedProjectId
            _ = createConversationInProject(targetProj)
            return true
        default:
            return false
        }
    }

    public func attachFileMention(_ filePath: String) {
        let fileName = (filePath as NSString).lastPathComponent
        let basePrefix: String = {
            if !isVerificationMode && selectedWorkspaceUri.hasPrefix("file://") {
                return selectedWorkspaceUri.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            }
            return "file:///Users/wl/code/ledger-svc"
        }()
        let chip = ComposerAttachmentChip(
            kind: .fileMention,
            label: "@\(fileName)",
            targetUri: "\(basePrefix)/\(filePath)"
        )
        if !composerAttachments.contains(where: { $0.targetUri == chip.targetUri || $0.label == chip.label }) {
            composerAttachments.append(chip)
        }
        if let lastRange = composerDraftText.range(of: "@[^\\s]*$", options: .regularExpression) {
            composerDraftText.removeSubrange(lastRange)
        }
    }

    public func removeAttachment(_ chipId: String) {
        composerAttachments.removeAll { $0.id == chipId }
    }

    @discardableResult
    public func sendCurrentDraft(
        bypassStreamingQueue: Bool = false,
        skipUpgradeWait: Bool = false,
        deliveryStrategyOverride: MessageDeliveryStrategy? = nil,
        clientMessageIdOverride: String? = nil
    ) -> Bool {
        let trimmed = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let workflowPrefix = composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !trimmed.isEmpty || !composerAttachments.isEmpty || !workflowPrefix.isEmpty else { return false }

        let combinedText: String = {
            if workflowPrefix.isEmpty {
                return trimmed
            }
            if trimmed.isEmpty {
                return workflowPrefix
            }
            if trimmed.lowercased().hasPrefix(workflowPrefix.lowercased()) {
                return trimmed
            }
            return "\(workflowPrefix) \(trimmed)"
        }()

        if workflowPrefix.isEmpty {
            if let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed) {
                composerDraftText = ""
                _ = executeImmediateSlashClientAction(clientCmd)
                return true
            }
        }

        let isActivelyStreamingMidTurn = !activeSteps.isEmpty
            && pendingDraftConversation == nil
            && isMidTurnStreamingForComposer

        var resolvedDeliveryStrategy: MessageDeliveryStrategy = deliveryStrategyOverride ?? .unspecified

        if !bypassStreamingQueue && isActivelyStreamingMidTurn && (hasPairedBackend || isLiveBackendConnected) && !isVerificationMode {
            let effectiveMidTurnStrategy = deliveryStrategyOverride ?? appearancePreferences.queuedMessageDeliveryStrategy
            if effectiveMidTurnStrategy == .whenIdle {
                enqueueFollowUpMessage(combinedText, attachments: composerAttachments)
                composerWorkflowCommand = nil
                composerDraftText = ""
                composerAttachments.removeAll()
                isAutoScrollPinnedToBottom = true
                userScrollToBottomNonce &+= 1
                return true
            }
            resolvedDeliveryStrategy = .nextInvocation
        } else if !bypassStreamingQueue && isActivelyStreamingMidTurn && deliveryStrategyOverride == .whenIdle {
            enqueueFollowUpMessage(combinedText, attachments: composerAttachments)
            composerWorkflowCommand = nil
            composerDraftText = ""
            composerAttachments.removeAll()
            isAutoScrollPinnedToBottom = true
            userScrollToBottomNonce &+= 1
            return true
        } else if resolvedDeliveryStrategy == .whenIdle && bypassStreamingQueue {
            resolvedDeliveryStrategy = .unspecified
        }

        let messageBody = combinedText.isEmpty
            ? "Inspect attached context: \(composerAttachments.map(\.label).joined(separator: ", "))"
            : combinedText
        let mentionLabels = composerAttachments.map(\.label)

        // Materialize an unsent pending draft conversation (e.g. Automations "Create with Prompt") only on Send.
        // If the target device is offline in paired live mode, block send cleanly without wiping user input or creating orphan sessions.
        var materializedDirectly = false
        if let draft = pendingDraftConversation, activeCascadeId.isEmpty {
            guard isPendingDraftTargetHostOnline else {
                let targetHostLabel = draft.isCloud
                    ? "Antigravity Cloud"
                    : resolvedHostName(forInstanceUuid: draft.originInstanceUuid, fallback: draft.originHostName)
                stepLoadErrorText = isDeviceNetworkReachable
                    ? "\(targetHostLabel) is offline. Switch to an online device or wait for it to reconnect."
                    : "No internet connection. Reconnect to send."
                return false
            }
            materializedDirectly = true
            pendingDraftConversation = nil
            let optimisticId = "cas-\(UUID().uuidString.prefix(8).lowercased())"
            let isExplicitCloudDraft = draft.isCloud || draft.projectSlug.lowercased().hasPrefix("cloud:")
            let draftTargetOriginUuid = isExplicitCloudDraft
                ? draft.originInstanceUuid
                : (draft.originInstanceUuid?.isEmpty == false ? draft.originInstanceUuid : activeLocalOriginInstanceUuid)
            let draftTargetOriginHostName = isExplicitCloudDraft
                ? "Antigravity"
                : ((draft.originHostName?.isEmpty == false && draft.originHostName != "Cloud")
                    ? draft.originHostName!
                    : activeHost.hostname)
            let project = resolveTargetProject(
                for: draft.projectSlug,
                isCloudOverride: isExplicitCloudDraft,
                preferredOriginUuid: draftTargetOriginUuid,
                preferredHostName: draftTargetOriginHostName,
                allowUnassignedMatch: true
            )
            let isUnassigned = (project?.isNoProject == true) || AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug)
            let isCloudProj = isExplicitCloudDraft || (!isUnassigned && (project?.runtime == .cloud))
            let effectiveSlug: String = {
                if let project { return project.id }
                if isUnassigned {
                    let hasLocalNoProj = projects.contains(where: { $0.isNoProject && $0.runtime != .cloud })
                    if isCloudProj && hasLocalNoProj {
                        return "cloud:\(AntigravityCloudDetector.noProjectDisplayName)"
                    }
                    return AntigravityCloudDetector.noProjectDisplayName
                }
                return draft.projectSlug
            }()
            let draftWorkspaceUri: String = {
                if isUnassigned { return "" }
                if let existingUri = project?.workspaceUri, !existingUri.isEmpty {
                    return existingUri
                }
                if hasPairedBackend || isLiveBackendConnected {
                    return ""
                }
                return isCloudProj ? "cloud://\(effectiveSlug)" : "file:///Users/wl/code/\(effectiveSlug)"
            }()
            let branch = isUnassigned ? "" : (project?.activeBranch ?? "main")
            let resolvedLocalProjId = (isUnassigned || isCloudProj) ? nil : project?.localProjectId
            let resolvedOriginUuid: String? = {
                if isCloudProj { return project?.originInstanceUuid }
                if !isUnassigned, let projUuid = project?.originInstanceUuid, !projUuid.isEmpty {
                    return projUuid
                }
                if let draftUuid = draftTargetOriginUuid, !draftUuid.isEmpty, draftUuid != "unpaired", draftUuid != "auto" {
                    return draftUuid
                }
                return activeLocalOriginInstanceUuid
            }()
            let resolvedOriginHostName: String = {
                if isCloudProj { return "Antigravity" }
                if !isUnassigned, let projHost = project?.hostName, !projHost.isEmpty, projHost != "Cloud" {
                    return projHost
                }
                if !draftTargetOriginHostName.isEmpty && draftTargetOriginHostName != "Cloud" {
                    return draftTargetOriginHostName
                }
                return resolvedHostName(forInstanceUuid: resolvedOriginUuid, fallback: activeHost.hostname)
            }()
            let effectiveTitle: String = {
                let isDefaultGuided = (trimmed == draft.defaultGuidedPrompt)
                if !trimmed.isEmpty && !isDefaultGuided && draft.title == "New Automation" {
                    return String(trimmed.prefix(48))
                }
                return draft.title
            }()
            let newSummary = CascadeSummary(
                cascadeId: optimisticId,
                title: effectiveTitle,
                projectSlug: effectiveSlug,
                workspaceUri: draftWorkspaceUri,
                branchName: branch,
                status: .inProgress,
                stepCount: 1,
                currentStepIndex: 1,
                totalSteps: 1,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Running · Step 1 of 1",
                isPinned: displayOptions.autoPinOnMessage,
                isArchived: false,
                isUnread: false,
                modelLabel: selectedModelConfig.displayName,
                lastMessagePreview: messageBody,
                isCloud: isCloudProj,
                cloudProjectId: isUnassigned ? nil : project?.cloudProjectId,
                localProjectId: resolvedLocalProjId,
                originInstanceUuid: resolvedOriginUuid,
                originHostName: resolvedOriginHostName
            )
            summaries.removeAll { $0.cascadeId == newSummary.cascadeId }
            summaries.insert(newSummary, at: 0)
            if hasPairedBackend || isLiveBackendConnected {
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
            stepsByCascadeId[optimisticId] = []
            activeCascadeId = optimisticId
            selectedProjectId = summaries.first(where: { $0.cascadeId == optimisticId })?.projectSlug ?? effectiveSlug
            selectedWorkspaceUri = draftWorkspaceUri
            activeRoute = .cascadeChat(optimisticId)
        }
        let skipUpgradeWait = materializedDirectly || skipUpgradeWait
        notifyUserTaskDispatched()

        let isBrandNewOptimisticSession = materializedDirectly
            || locallyCreatedEmptyCascadeIds.contains(activeCascadeId)
            || (activeCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(activeCascadeId))
        let existingSummaryBeforeSend = summaries.first(where: { $0.cascadeId == activeCascadeId })
        let knownStepCountBeforeSend = isBrandNewOptimisticSession ? 0 : (existingSummaryBeforeSend?.stepCount ?? 0)
        var currentSteps = stepsByCascadeId[activeCascadeId] ?? []
        let confirmedSteps = confirmedServerSteps(for: activeCascadeId)
        if !confirmedSteps.isEmpty && confirmedServerStepsByCascadeId[activeCascadeId] == nil {
            confirmedServerStepsByCascadeId[activeCascadeId] = confirmedSteps
        }
        let hasNoPriorServerTurns: Bool = {
            if confirmedSteps.isEmpty {
                return knownStepCountBeforeSend <= 0
            }
            return confirmedSteps.allSatisfy { $0.type == .userInput } && knownStepCountBeforeSend <= confirmedSteps.count
        }()
        let confirmedMaxIndex = confirmedSteps.map(\.stepIndex).max() ?? -1
        let baselineMaxStepIndex: Int = {
            if !confirmedSteps.isEmpty {
                if knownStepCountBeforeSend > currentSteps.count {
                    return max(confirmedMaxIndex, knownStepCountBeforeSend - 1)
                }
                return confirmedMaxIndex
            }
            return max(
                currentSteps.map(\.stepIndex).max() ?? -1,
                knownStepCountBeforeSend - 1
            )
        }()
        let nextIndex = max(
            baselineMaxStepIndex + 1,
            (currentSteps.map(\.stepIndex).max() ?? -1) + 1
        )
        let clientMessageId: String = {
            if let explicit = clientMessageIdOverride?.trimmingCharacters(in: .whitespacesAndNewlines),
               !explicit.isEmpty {
                return explicit
            }
            return "msg-\(UUID().uuidString.lowercased())"
        }()
        let normalizedPrompt = Self.normalizeOptimisticPrompt(messageBody)
        stepLoadErrorText = nil
        lastFailedSendByCascadeId.removeValue(forKey: activeCascadeId)

        let now = Date()
        let optimisticMedia = composerAttachments.enumerated().compactMap { idx, chip in
            StepMediaAttachment.fromComposerChip(chip, index: idx)
        }
        let userStep = CascadeStep(
            cascadeId: activeCascadeId,
            stepIndex: nextIndex,
            type: .userInput,
            status: .done,
            createdAt: now,
            userInput: messageBody,
            attachedMentions: mentionLabels,
            attachedMedia: optimisticMedia,
            isQueuedInOutbox: false,
            deliveryStrategy: resolvedDeliveryStrategy,
            recordedExecutionMode: selectedModelConfig.mode,
            recordedModelId: selectedModelConfig.modelId
        )
        if (hasPairedBackend || isLiveBackendConnected) && !activeCascadeId.isEmpty {
            let expiryInterval: TimeInterval = resolvedDeliveryStrategy.isSteer ? 300 : 90
            let pendingTurn = PendingOptimisticUserTurn(
                id: UUID().uuidString,
                baselineMaxStepIndex: baselineMaxStepIndex,
                normalizedPrompt: normalizedPrompt,
                isBrandNewSession: isBrandNewOptimisticSession,
                step: userStep,
                expiresAt: now.addingTimeInterval(expiryInterval)
            )
            pendingOptimisticTurnsByCascadeId[activeCascadeId, default: []].append(pendingTurn)
        }
        currentSteps.append(userStep)
        if !activeCascadeId.isEmpty {
            syncedConfigCascadeIds.insert(activeCascadeId)
        }

        // Only synthesize ESDD offline mock response when NO backend is paired (`!hasPairedBackend && !isLiveBackendConnected`)
        var optimisticAssistantStep: CascadeStep? = nil
        if !hasPairedBackend && !isLiveBackendConnected {
            let assistantStep = CascadeStep(
                cascadeId: activeCascadeId,
                stepIndex: nextIndex + 1,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: Date(),
                plannerResponse: PlannerResponsePayload(
                    response: "Running in `\(selectedModelConfig.mode.rawValue)` mode with `\(selectedModelConfig.displayName)` (`\(selectedModelConfig.agentPersona)` agent)...",
                    thinking: "Evaluating prompt with \(mentionLabels.count) context chips on branch \(activeSummary?.branchName ?? "main").",
                    thinkingDurationSeconds: 2.0,
                    referencedFiles: composerAttachments.map(\.targetUri)
                )
            )
            optimisticAssistantStep = assistantStep
            currentSteps.append(assistantStep)
        }
        stepsByCascadeId[activeCascadeId] = currentSteps
        if var cachedItems = displayItemsCacheByCascadeId[activeCascadeId] {
            let userDisplayItem = CascadeDisplayItem.single(userStep)
            if cachedItems.last?.id != userDisplayItem.id {
                cachedItems.append(userDisplayItem)
            }
            if let assistantStep = optimisticAssistantStep {
                let assistantDisplayItem = CascadeDisplayItem.single(assistantStep)
                if cachedItems.last?.id != assistantDisplayItem.id {
                    cachedItems.append(assistantDisplayItem)
                }
            }
            displayItemsCacheByCascadeId[activeCascadeId] = cachedItems
            displayItemsRevisionByCascadeId[activeCascadeId] = (displayItemsRevisionByCascadeId[activeCascadeId] ?? 0) &+ 1
        }
        locallyCreatedEmptyCascadeIds.remove(activeCascadeId)

        if materializedDirectly && displayOptions.autoPinOnMessage {
            recordPendingPinOverride(cascadeId: activeCascadeId, isPinned: true)
        }
        let currentSummary = summaries.first(where: { $0.cascadeId == activeCascadeId })
        let currentSummaryIsCloud = currentSummary.map { isSummaryCloudRuntime($0) }
        let currentProj = resolveTargetProject(
            for: currentSummary?.projectSlug ?? selectedProjectId,
            isCloudOverride: currentSummaryIsCloud,
            preferredOriginUuid: currentSummary?.originInstanceUuid,
            preferredHostName: currentSummary?.originHostName
        )
        let summaryIsCloud = currentSummaryIsCloud ?? (currentProj?.runtime == .cloud)
        let summaryCloudProjId = currentSummary?.cloudProjectId ?? currentProj?.cloudProjectId
        let summaryLocalProjId = summaryIsCloud ? nil : (currentSummary?.localProjectId ?? currentProj?.localProjectId)
        let summaryOriginUuid = currentSummary?.originInstanceUuid ?? currentProj?.originInstanceUuid
        let shouldAutoPin = displayOptions.autoPinOnMessage
        let isOptimisticCid = activeCascadeId.isEmpty
            || (activeCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(activeCascadeId))
        let previousPinned = (materializedDirectly || isOptimisticCid) ? false : (currentSummary?.isPinned ?? false)

        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
            summaries[sumIdx].stepCount = max(summaries[sumIdx].stepCount, max(currentSteps.count, nextIndex + 1))
            summaries[sumIdx].status = .inProgress
            summaries[sumIdx].lastMessagePreview = messageBody
            summaries[sumIdx].relativeTimeLabel = "now"
            summaries[sumIdx].updatedAt = now
            if summaries[sumIdx].needsTitleHydration {
                if let clean = CascadeSummaryTitleResolver.cleanSingleLine(messageBody) {
                    summaries[sumIdx].title = CascadeSummaryTitleResolver.truncateTitle(clean, maxLength: 64)
                    summaries[sumIdx].hasResolvedTitle = true
                    hydratingCascadeIds.remove(activeCascadeId)
                    settledEmptyTitleCascadeIds.remove(activeCascadeId)
                }
            }
            if shouldAutoPin {
                summaries[sumIdx].isPinned = true
                summaries[sumIdx].hasAuthoritativeAnnotations = true
                recordPendingPinOverride(cascadeId: activeCascadeId, isPinned: true)
            }
        }

        let attachmentsSnapshot = composerAttachments
        composerWorkflowCommand = nil
        composerDraftText = ""
        composerAttachments.removeAll()
        isSlashPopupDismissedManually = false
        isAutoScrollPinnedToBottom = true
        userScrollToBottomNonce &+= 1

        let cid = activeCascadeId
        let cfg = selectedModelConfig
        let effectivePreset = effectivePermissionPreset(for: cid, isRemoteOverride: summaryIsCloud)
        let pendingDraftPermissionOverride: AgentPermissionPreset? = {
            guard isOptimisticCid || cid.isEmpty else { return nil }
            let globalPreset = permissionPreset(isRemote: summaryIsCloud)
            let candidate = (summaryIsCloud ? draftRemotePermissionOverride : draftLocalPermissionOverride)
                ?? conversationPermissionPresets[cid]
            let resolved = candidate?.resolvedForRuntime(isRemote: summaryIsCloud)
            return (resolved != nil && resolved != globalPreset) ? resolved : nil
        }()
        if pendingDraftPermissionOverride != nil {
            if summaryIsCloud {
                draftRemotePermissionOverride = nil
            } else {
                draftLocalPermissionOverride = nil
            }
        }
        let storeRef = projectionStore
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let shouldSendLive = (hasPairedBackend || isLiveBackendConnected)
        let isUnassignedSession = (currentProj?.isNoProject == true)
            || (currentSummary.map {
                AntigravityCloudDetector.isNoProjectSlug($0.projectSlug) && ($0.cloudProjectId ?? "").isEmpty
            } ?? false)
        let workspaceUri: String = {
            if isUnassignedSession {
                if let scratch = currentSummary?.workspaceUri, AntigravityCloudDetector.isPlaygroundScratchURI(scratch) {
                    return scratch
                }
                return ""
            }
            if let sumUri = currentSummary?.workspaceUri, !sumUri.isEmpty {
                return sumUri
            }
            if let projUri = currentProj?.workspaceUri, !projUri.isEmpty {
                return projUri
            }
            if !selectedWorkspaceUri.isEmpty {
                return selectedWorkspaceUri
            }
            return isVerificationMode ? "file:///Users/wl/code/ledger-svc" : ""
        }()

        if shouldSendLive && !cid.isEmpty {
            let expiryWindow: TimeInterval = summaryIsCloud ? 180 : 120
            let optimisticWindow: TimeInterval = summaryIsCloud ? 150 : 60
            recentlyCreatedCascadeExpiryById[cid] = Date().addingTimeInterval(expiryWindow)
            optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(optimisticWindow)
            if summaryIsCloud {
                knownCloudCascadeIds.insert(cid)
            }
        }

        let attemptingOnlineNow = shouldSendLive && isDeviceNetworkReachable && (engineRef != nil || clientRef != nil)
        let outboxEntry = OutboxEntry(
            cascadeId: cid,
            kind: .userMessage,
            messageText: messageBody,
            attachments: attachmentsSnapshot,
            workspaceUri: workspaceUri,
            isCloud: summaryIsCloud,
            cloudProjectId: summaryCloudProjId,
            localProjectId: summaryLocalProjId,
            permissionPresetRaw: effectivePreset.rawValue,
            instanceUuidOverride: summaryOriginUuid,
            isOptimisticDraft: isOptimisticCid,
            deliveryStrategy: resolvedDeliveryStrategy,
            stepIndex: nextIndex,
            retryCount: 0,
            nextRetryAt: Date().addingTimeInterval(Self.defaultOutboxBackoffDelaysSeconds.first ?? 2.0),
            clientMessageId: clientMessageId,
            baselineMaxStepIndex: baselineMaxStepIndex,
            wasDispatchedOnline: attemptingOnlineNow
        )
        retryingOutboxByCascadeId.removeValue(forKey: cid)

        let hasMissingHistoricalPrefix = !isBrandNewOptimisticSession
            && knownStepCountBeforeSend > 0
            && (currentSteps.first?.stepIndex ?? 0) > 0
        Task { [weak self] in
            // Every branch below persists `currentSteps` for `cid` (concurrently with dispatch on the
            // live path), so record the checkpoint up front without waiting on disk I/O.
            // When history is still loading (`hasMissingHistoricalPrefix`), the optimistic-only list is
            // deliberately not written so it cannot overwrite the disk-cached historical prefix.
            if let self {
                self.markStepsPersistedToDisk(currentSteps, for: cid)
                if !isOptimisticCid, let sum = self.summaries.first(where: { $0.cascadeId == cid }) {
                    self.scheduleDebouncedHostProjectionPersist(for: sum)
                }
            }

            guard shouldSendLive, (engineRef != nil || clientRef != nil) else {
                await storeRef.removeFailedSend(cascadeId: cid)
                if !hasMissingHistoricalPrefix {
                    await storeRef.saveProjectedSteps(currentSteps, for: cid)
                }
                return
            }

            if let self, !self.isDeviceNetworkReachable {
                await storeRef.removeFailedSend(cascadeId: cid)
                await storeRef.enqueueOutbox(outboxEntry)
                self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
                self.markStepQueuedInOutbox(cascadeId: cid, stepIndex: nextIndex)
                let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                let firstRetryAt = Date().addingTimeInterval(delays.first ?? 2.0)
                var offlineEntry = outboxEntry
                offlineEntry.lastErrorMessage = "No internet connection"
                offlineEntry.nextRetryAt = firstRetryAt
                await storeRef.updateOutboxEntry(offlineEntry)
                self.retryingOutboxByCascadeId[cid] = KmpOutboxRetryInfo(
                    cascadeId: cid,
                    stepIndex: nextIndex,
                    attemptCount: 0,
                    maxAttempts: delays.count,
                    nextRetryAt: firstRetryAt,
                    isRetryingNow: false,
                    lastErrorMessage: "No internet connection"
                )
                let swiftOutboxCount = await storeRef.loadPendingOutbox().count
                self.pendingOutboxCount = max(swiftOutboxCount, self.kmpPendingOutboxCount)
                if let updated = self.stepsByCascadeId[cid] {
                    await storeRef.saveProjectedSteps(updated, for: cid)
                }
                if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    self.summaries[sumIdx].status = .pending
                    self.summaries[sumIdx].statusSubtitle = "Queued · Waiting for network"
                    self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                }
                self.schedulePendingOutboxAutoReplay()
                return
            }

            // When KMP `engineRef` is active online, KMP's `CascadeChatDomainStore` is the single durable
            // outbox owner (with its own `inFlightOutboxIds` mutex). Avoid writing a duplicate shadow
            // entry into Swift `outbox_queue.json`, which would otherwise race with concurrent
            // `replayPendingOutbox()` triggers and double-dispatch the message.
            let usesSwiftOutboxForInFlightSend = (engineRef == nil)
            if usesSwiftOutboxForInFlightSend {
                self?.inFlightSwiftOutboxIds.insert(outboxEntry.id)
            }
            defer {
                if usesSwiftOutboxForInFlightSend {
                    self?.inFlightSwiftOutboxIds.remove(outboxEntry.id)
                }
            }
            // Persist outbox (pure-Swift path only) + optimistic step concurrently so network dispatch starts with 0ms disk wait.
            let preSendPersistTask = Task {
                await storeRef.removeFailedSend(cascadeId: cid)
                if usesSwiftOutboxForInFlightSend {
                    await storeRef.enqueueOutbox(outboxEntry)
                }
                if !hasMissingHistoricalPrefix {
                    await storeRef.saveProjectedSteps(currentSteps, for: cid)
                }
            }

            var targetCascadeId = cid
            if !skipUpgradeWait && targetCascadeId.hasPrefix("cas-"),
               let upgraded = self?.migratedCascadeIdByDraftId[targetCascadeId],
               !upgraded.isEmpty, !upgraded.hasPrefix("cas-") {
                targetCascadeId = upgraded
            }

            do {
                if let engineRef {
                    let isOptimistic = targetCascadeId.isEmpty
                        || (targetCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(targetCascadeId))
                    let outcome = try await engineRef.sendMessage(
                        cascadeId: targetCascadeId,
                        message: messageBody,
                        workspaceUri: workspaceUri,
                        attachments: attachmentsSnapshot,
                        modelId: cfg.modelId,
                        effort: cfg.effort,
                        mode: cfg.mode,
                        agentPersona: cfg.agentPersona,
                        isCloud: summaryIsCloud,
                        cloudProjectId: summaryCloudProjId,
                        permissionPreset: effectivePreset,
                        instanceUuidOverride: summaryOriginUuid,
                        isOptimisticDraft: isOptimistic,
                        localProjectId: summaryLocalProjId,
                        deliveryStrategy: resolvedDeliveryStrategy,
                        clientMessageId: outboxEntry.clientMessageId
                    )
                    let resolvedId = outcome.resolvedCascadeId
                    if let self, !resolvedId.isEmpty && resolvedId != targetCascadeId {
                        // Migration deletes the draft's step file; let the concurrent pre-send save land first
                        // so it cannot resurrect an orphan `steps_<draftId>.json` afterwards.
                        await preSendPersistTask.value
                        self.migrateCascadeSession(from: targetCascadeId, to: resolvedId, fallbackSteps: currentSteps)
                        targetCascadeId = resolvedId
                    }
                    if !outcome.dispatchedLive {
                        await preSendPersistTask.value
                        if outcome.deferredToFollowUpQueue {
                            await storeRef.removeOutboxEntry(id: outboxEntry.id)
                            if let self {
                                await self.deferOptimisticMessageToFollowUpQueue(
                                    cascadeId: targetCascadeId,
                                    stepIndex: nextIndex,
                                    message: messageBody,
                                    attachments: attachmentsSnapshot,
                                    storeRef: storeRef
                                )
                            }
                            return
                        }
                        if outcome.queuedInOutbox && !(summaryIsCloud && (self?.isDeviceNetworkReachable ?? true)) {
                            // KMP CascadeChatDomainStore already persisted the full DurableOutboxEntry
                            // to disk (`KmpDiskFileBlobStore`); remove the duplicate Swift entry so
                            // reconnect never dispatches the same turn twice.
                            await storeRef.removeOutboxEntry(id: outboxEntry.id)
                            if let self {
                                self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                                self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                                if let updated = self.stepsByCascadeId[targetCascadeId] {
                                    await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                                }
                                let detail = outcome.errorMessage ?? "Host is offline"
                                let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                                if self.retryingOutboxByCascadeId[targetCascadeId] == nil {
                                    self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                                        cascadeId: targetCascadeId,
                                        stepIndex: nextIndex,
                                        attemptCount: 0,
                                        maxAttempts: delays.count,
                                        nextRetryAt: Date().addingTimeInterval(delays.first ?? 2.0),
                                        isRetryingNow: false,
                                        lastErrorMessage: detail
                                    )
                                }
                                self.kmpPendingOutboxCount = max(1, self.kmpPendingOutboxCount)
                                self.pendingOutboxCount = max(self.kmpPendingOutboxCount, await storeRef.loadPendingOutbox().count)
                                if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    self.summaries[sumIdx].status = .pending
                                    self.summaries[sumIdx].statusSubtitle = "Queued · Retrying…"
                                    self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                                }
                                let shouldMarkOffline = outcome.hostOfflineDetected
                                    || ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: 400, body: detail)
                                if !summaryIsCloud && shouldMarkOffline {
                                    self.markLocalHostOffline(
                                        instanceUuid: summaryOriginUuid,
                                        hostname: currentSummary?.originHostName,
                                        error: AntigravityRPCError.httpError(statusCode: 503, body: detail)
                                    )
                                }
                            }
                            return
                        }
                        await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        if let self {
                            self.retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                            let swiftCount = await storeRef.loadPendingOutbox().count
                            self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                            self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                            let rawDetail = (outcome.errorMessage ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            let formatted = rawDetail.isEmpty ? "Message dispatch failed" : rawDetail
                            self.stepLoadErrorText = Self.formatSendBannerMessage(formatted)
                            let failedRecord = FailedSendSnapshot(
                                cascadeId: targetCascadeId,
                                stepIndex: nextIndex,
                                message: messageBody,
                                attachments: attachmentsSnapshot,
                                deliveryStrategy: resolvedDeliveryStrategy,
                                errorMessage: formatted,
                                attemptCount: 0,
                                failedAt: Date(),
                                clientMessageId: clientMessageId
                            )
                            self.lastFailedSendByCascadeId[targetCascadeId] = failedRecord
                            await storeRef.saveFailedSend(failedRecord)
                            if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                self.summaries[sumIdx].status = .error
                                self.summaries[sumIdx].statusSubtitle = "Send failed · Tap to retry"
                                self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                            }
                        }
                        return
                    }
                    if let self, !targetCascadeId.isEmpty {
                        self.lastFailedSendByCascadeId.removeValue(forKey: targetCascadeId)
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        self.recentlyCreatedCascadeExpiryById[targetCascadeId] = Date().addingTimeInterval(120)
                        self.optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(60)
                        if summaryIsCloud {
                            self.knownCloudCascadeIds.insert(targetCascadeId)
                        }
                    }
                } else if let clientRef {
                    var didStartCascade = false
                    var directCloudAtomicSent = false
                    if targetCascadeId.isEmpty || targetCascadeId.hasPrefix("cas-") {
                        didStartCascade = true
                        let atomicCreatedId: String? = summaryIsCloud
                            ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                workspaceUri: workspaceUri,
                                message: messageBody,
                                attachments: attachmentsSnapshot,
                                modelId: cfg.modelId,
                                permissionPreset: effectivePreset,
                                cloudProjectId: summaryCloudProjId,
                                isModelAlias: cfg.isModelAlias
                            )
                            : nil
                        let createdId: String
                        if let atomicCreatedId, !atomicCreatedId.isEmpty {
                            directCloudAtomicSent = true
                            createdId = atomicCreatedId
                        } else {
                            createdId = try await clientRef.startCascade(
                                workspaceUri: workspaceUri,
                                initialPrompt: "",
                                modelId: cfg.modelId,
                                cloudProjectId: summaryCloudProjId,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                localProjectId: summaryLocalProjId
                            )
                        }
                        if let self, !createdId.isEmpty && createdId != targetCascadeId {
                            await preSendPersistTask.value
                            self.migrateCascadeSession(from: targetCascadeId, to: createdId, fallbackSteps: currentSteps)
                            targetCascadeId = createdId
                        }
                        if let self,
                           let draftOverride = pendingDraftPermissionOverride,
                           !targetCascadeId.isEmpty,
                           !targetCascadeId.hasPrefix("cas-"),
                           !directCloudAtomicSent {
                            self.conversationPermissionPresets[targetCascadeId] = draftOverride
                            if let idx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                self.summaries[idx].permissionPreset = draftOverride
                                self.summaries[idx].hasAuthoritativeAnnotations = true
                            }
                            do {
                                try await clientRef.setConversationPermissionPresetAnnotation(
                                    cascadeId: targetCascadeId,
                                    preset: draftOverride,
                                    instanceUuidOverride: summaryOriginUuid
                                )
                            } catch is CancellationError {
                                throw CancellationError()
                            } catch {
                                self.conversationPermissionPresets.removeValue(forKey: targetCascadeId)
                                if let idx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                                    self.summaries[idx].permissionPreset = nil
                                }
                                await self.handleLiveCapabilityWriteError(
                                    error,
                                    capability: .conversationAnnotations,
                                    fallbackActionLabel: "Syncing conversation permission preset"
                                )
                            }
                        }
                    }

                    if let self, !targetCascadeId.isEmpty {
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        self.optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(45)
                    }

                    if !directCloudAtomicSent {
                        let readyCascadeId = targetCascadeId
                        let delayedInFlightSyncTask: Task<Void, Never>? = (!readyCascadeId.isEmpty && !readyCascadeId.hasPrefix("cas-"))
                            ? Task { @MainActor [weak self] in
                                try? await Task.sleep(nanoseconds: 1_200_000_000)
                                guard !Task.isCancelled, let self else { return }
                                self.syncStepsForCascade(
                                    readyCascadeId,
                                    pollUntilIdle: true,
                                    forceRefresh: true,
                                    cancelInFlight: false
                                )
                            }
                            : nil
                        defer {
                            delayedInFlightSyncTask?.cancel()
                        }
                        do {
                            try await clientRef.sendUserCascadeMessage(
                                cascadeId: targetCascadeId,
                                message: messageBody,
                                attachments: attachmentsSnapshot,
                                modelId: cfg.modelId,
                                effort: cfg.effort,
                                mode: cfg.mode,
                                agentPersona: cfg.agentPersona,
                                isModelAlias: cfg.isModelAlias,
                                isCloud: summaryIsCloud,
                                permissionPreset: effectivePreset,
                                instanceUuidOverride: summaryOriginUuid,
                                deliveryStrategy: resolvedDeliveryStrategy,
                                clientMessageId: outboxEntry.clientMessageId
                            )
                        } catch {
                            guard ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) else {
                                throw error
                            }
                            if didStartCascade {
                                // Brief settle delay in case the newly allocated cascade executor is still registering
                                try await Task.sleep(nanoseconds: 350_000_000)
                                try await clientRef.sendUserCascadeMessage(
                                    cascadeId: targetCascadeId,
                                    message: messageBody,
                                    attachments: attachmentsSnapshot,
                                    modelId: cfg.modelId,
                                    effort: cfg.effort,
                                    mode: cfg.mode,
                                    agentPersona: cfg.agentPersona,
                                    isModelAlias: cfg.isModelAlias,
                                    isCloud: summaryIsCloud,
                                    permissionPreset: effectivePreset,
                                    instanceUuidOverride: summaryOriginUuid,
                                    deliveryStrategy: resolvedDeliveryStrategy,
                                    clientMessageId: outboxEntry.clientMessageId
                                )
                            } else if hasNoPriorServerTurns {
                                // Conversation had 0 prior server-persisted assistant/tool turns (evicted empty draft or prior
                                // first-send failure): transparently allocate a fresh server cascade and send the message.
                                let atomicFreshId: String? = summaryIsCloud
                                    ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                        workspaceUri: workspaceUri,
                                        message: messageBody,
                                        attachments: attachmentsSnapshot,
                                        modelId: cfg.modelId,
                                        permissionPreset: effectivePreset,
                                        cloudProjectId: summaryCloudProjId,
                                        isModelAlias: cfg.isModelAlias
                                    )
                                    : nil
                                let freshId: String
                                if let atomicFreshId, !atomicFreshId.isEmpty {
                                    directCloudAtomicSent = true
                                    freshId = atomicFreshId
                                } else {
                                    freshId = try await clientRef.startCascade(
                                        workspaceUri: workspaceUri,
                                        initialPrompt: "",
                                        modelId: cfg.modelId,
                                        cloudProjectId: summaryCloudProjId,
                                        isCloud: summaryIsCloud,
                                        instanceUuidOverride: summaryOriginUuid,
                                        localProjectId: summaryLocalProjId
                                    )
                                }
                                if let self, !freshId.isEmpty && freshId != targetCascadeId {
                                    await preSendPersistTask.value
                                    self.migrateCascadeSession(from: targetCascadeId, to: freshId, fallbackSteps: currentSteps)
                                    targetCascadeId = freshId
                                }
                                if !directCloudAtomicSent {
                                    try await clientRef.sendUserCascadeMessage(
                                        cascadeId: targetCascadeId,
                                        message: messageBody,
                                        attachments: attachmentsSnapshot,
                                        modelId: cfg.modelId,
                                        effort: cfg.effort,
                                        mode: cfg.mode,
                                        agentPersona: cfg.agentPersona,
                                        isModelAlias: cfg.isModelAlias,
                                        isCloud: summaryIsCloud,
                                        permissionPreset: effectivePreset,
                                        instanceUuidOverride: summaryOriginUuid,
                                        deliveryStrategy: resolvedDeliveryStrategy,
                                        clientMessageId: outboxEntry.clientMessageId
                                    )
                                }
                            } else {
                                throw error
                            }
                        }
                    }
                }
                let wasAlreadyServerPinned = !isOptimisticCid && previousPinned
                // Kick off step streaming / incremental delta immediately without blocking behind
                // disk outbox removal or auto-pin summary persistence.
                if let self {
                    self.lastBackendActivityAt = Date()
                    self.lastFailedSendByCascadeId.removeValue(forKey: targetCascadeId)
                    self.executorBusyDeferStepCountByCascadeId.removeValue(forKey: targetCascadeId)
                    if self.activeCascadeId == targetCascadeId {
                        self.stepLoadErrorText = nil
                    }
                    if self.hasPairedBackend && (!self.isLiveBackendConnected || !self.activeHost.isOnline) {
                        self.markBackendReconnected()
                    }
                    if !targetCascadeId.isEmpty {
                        self.syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                        // When KMP engine is active, prefer incremental binary delta + native live stream
                        // (`forceRefresh: false`) instead of discarding 0..N cached history. Never force a
                        // full refresh for a mid-turn Steer, which would drop the optimistic steered message.
                        // Never cancel an in-flight history load (sending while the conversation is loading).
                        self.syncStepsForCascade(
                            targetCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: engineRef == nil && !resolvedDeliveryStrategy.isSteer,
                            cancelInFlight: false
                        )
                    }
                    if shouldAutoPin && !wasAlreadyServerPinned && !targetCascadeId.isEmpty {
                        let pinCascadeId = targetCascadeId
                        let nativePinHandled = engineRef?.supportsNativePinSync == true
                        Task { [weak self] in
                            await self?.syncAutoPinToBackend(
                                cascadeId: pinCascadeId,
                                instanceUuidOverride: summaryOriginUuid,
                                previousPinned: previousPinned,
                                handledByNativeEngine: nativePinHandled
                            )
                        }
                    }
                }
                await preSendPersistTask.value
                await storeRef.removeOutboxEntry(id: outboxEntry.id)
                if let self {
                    self.pendingOutboxCount = await storeRef.loadPendingOutbox().count
                }
            } catch {
                await preSendPersistTask.value
                if let self {
                    let stepsAdvanced = (self.stepsByCascadeId[targetCascadeId]?.count ?? 0) > currentSteps.count
                    let confirmedMatchingUser = !isOptimisticCid
                        && !targetCascadeId.isEmpty
                        && !targetCascadeId.hasPrefix("cas-")
                        && self.hasConfirmedMatchingUserInput(
                            cascadeId: targetCascadeId,
                            baselineMaxStepIndex: baselineMaxStepIndex,
                            normalizedPrompt: normalizedPrompt
                        )
                    if (stepsAdvanced || confirmedMatchingUser) && !targetCascadeId.isEmpty {
                        await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        self.pendingOutboxCount = await storeRef.loadPendingOutbox().count
                        self.lastFailedSendByCascadeId.removeValue(forKey: targetCascadeId)
                        // Turn already started streaming on backend despite unary HTTP timeout; keep polling steps
                        self.syncStepsForCascade(
                            targetCascadeId,
                            pollUntilIdle: true,
                            forceRefresh: !resolvedDeliveryStrategy.isSteer,
                            cancelInFlight: false
                        )
                    } else if ProtocolCompatibilityEngine.isExecutorBusyError(error)
                        && !isOptimisticCid
                        && !targetCascadeId.isEmpty
                        && !targetCascadeId.hasPrefix("cas-")
                        && self.executorBusyDeferStepCountByCascadeId[targetCascadeId] != self.confirmedServerSteps(for: targetCascadeId).count {
                        let confirmedCount = self.confirmedServerSteps(for: targetCascadeId).count
                        self.executorBusyDeferStepCountByCascadeId[targetCascadeId] = confirmedCount
                        await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        await self.deferOptimisticMessageToFollowUpQueue(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            message: messageBody,
                            attachments: attachmentsSnapshot,
                            storeRef: storeRef
                        )
                    } else if !(summaryIsCloud && self.isDeviceNetworkReachable)
                        && Self.shouldQueueSendFailureInOutbox(
                            error,
                            isDeviceNetworkReachable: self.isDeviceNetworkReachable
                        ) {
                        if !usesSwiftOutboxForInFlightSend {
                            await storeRef.enqueueOutbox(outboxEntry)
                        }
                        // Keep entry persisted in Durable Outbox so it automatically retries with exponential backoff
                        self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                        self.markStepQueuedInOutbox(cascadeId: targetCascadeId, stepIndex: nextIndex)
                        if let updated = self.stepsByCascadeId[targetCascadeId] {
                            await storeRef.saveProjectedSteps(updated, for: targetCascadeId)
                        }
                        let formattedReason = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                        let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
                        let nextRetryAt = Date().addingTimeInterval(delays.first ?? 2.0)
                        var updatedEntry = outboxEntry
                        updatedEntry.cascadeId = targetCascadeId
                        updatedEntry.isOptimisticDraft = targetCascadeId.isEmpty || Self.isOptimisticLocalDraftId(targetCascadeId)
                        updatedEntry.lastErrorMessage = formattedReason
                        updatedEntry.nextRetryAt = nextRetryAt
                        await storeRef.updateOutboxEntry(updatedEntry)
                        self.retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            attemptCount: 0,
                            maxAttempts: delays.count,
                            nextRetryAt: nextRetryAt,
                            isRetryingNow: false,
                            lastErrorMessage: formattedReason
                        )
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                            self.summaries[sumIdx].status = .pending
                            self.summaries[sumIdx].statusSubtitle = "Queued · Retrying…"
                            self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                        }
                        if self.activeHost.channel != .cloudRelay {
                            self.markBackendOffline(error: error)
                        } else if !summaryIsCloud {
                            self.markLocalHostOffline(
                                instanceUuid: summaryOriginUuid,
                                hostname: currentSummary?.originHostName,
                                error: error
                            )
                        }
                        self.schedulePendingOutboxAutoReplay()
                    } else {
                        await storeRef.removeOutboxEntry(id: outboxEntry.id)
                        self.retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                        let swiftCount = await storeRef.loadPendingOutbox().count
                        self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
                        self.optimisticActiveUntilByCascadeId.removeValue(forKey: targetCascadeId)
                        let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                        self.stepLoadErrorText = Self.formatSendBannerMessage(formatted)
                        let failedRecord = FailedSendSnapshot(
                            cascadeId: targetCascadeId,
                            stepIndex: nextIndex,
                            message: messageBody,
                            attachments: attachmentsSnapshot,
                            deliveryStrategy: resolvedDeliveryStrategy,
                            errorMessage: formatted,
                            attemptCount: 0,
                            failedAt: Date(),
                            clientMessageId: clientMessageId
                        )
                        self.lastFailedSendByCascadeId[targetCascadeId] = failedRecord
                        await storeRef.saveFailedSend(failedRecord)
                        if let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                            self.summaries[sumIdx].status = .error
                            self.summaries[sumIdx].statusSubtitle = "Send failed · Tap to retry"
                            self.scheduleDebouncedHostProjectionPersist(for: self.summaries[sumIdx])
                        }
                    }
                }
            }
        }
        return true
    }

    /// Retries the most recent failed live message send for `cascadeId` without duplicating its user bubble
    /// and without discarding any new draft text the user has typed into the composer.
    public func retryLastFailedSend(for cascadeId: String? = nil) {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : activeCascadeId)
        guard !cid.isEmpty, let failed = lastFailedSendByCascadeId.removeValue(forKey: cid) else {
            if !cid.isEmpty {
                stepLoadErrorText = nil
                syncStepsForCascade(cid, pollUntilIdle: true, forceRefresh: true)
            }
            return
        }
        kmpTrackedFailedSendCascadeIds.remove(cid)
        retryingOutboxByCascadeId.removeValue(forKey: cid)
        let storeRef = projectionStore
        Task {
            await storeRef.removeFailedSend(cascadeId: cid)
        }
        let normalizedFailedPrompt = Self.normalizeOptimisticPrompt(failed.message)
        if var existingPending = pendingOptimisticTurnsByCascadeId[cid],
           let pendingIdx = existingPending.lastIndex(where: {
               $0.step.stepIndex == failed.stepIndex || $0.normalizedPrompt == normalizedFailedPrompt
           }) {
            existingPending.remove(at: pendingIdx)
            if existingPending.isEmpty {
                pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
            } else {
                pendingOptimisticTurnsByCascadeId[cid] = existingPending
            }
        }
        if var existing = stepsByCascadeId[cid],
           let removeIdx = existing.lastIndex(where: {
               $0.type == .userInput && ($0.stepIndex == failed.stepIndex || $0.userInput == failed.message)
           }) {
            existing.remove(at: removeIdx)
            stepsByCascadeId[cid] = existing
        }
        let preservedDraft = composerDraftText
        let preservedAttachments = composerAttachments
        let preservedWorkflow = composerWorkflowCommand
        withSuppressedDraftPersistence {
            if activeCascadeId != cid {
                activeCascadeId = cid
            }
            stepLoadErrorText = nil
            composerWorkflowCommand = nil
            composerDraftText = failed.message
            composerAttachments = failed.attachments
            sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: true,
                deliveryStrategyOverride: failed.deliveryStrategy == .unspecified ? nil : failed.deliveryStrategy,
                clientMessageIdOverride: failed.clientMessageId
            )
            composerDraftText = preservedDraft
            composerAttachments = preservedAttachments
            composerWorkflowCommand = preservedWorkflow
        }
    }

    /// Permanently dismisses/deletes a failed unsent message for `cascadeId`, clearing the drawer
    /// red dot, persisted failure record, and unsent user bubble. Removes orphan empty local drafts.
    public func dismissFailedSend(for cascadeId: String? = nil) {
        let cid = (cascadeId?.isEmpty == false ? cascadeId! : activeCascadeId)
        guard !cid.isEmpty else { return }
        let failed = lastFailedSendByCascadeId.removeValue(forKey: cid)
        kmpTrackedFailedSendCascadeIds.remove(cid)
        retryingOutboxByCascadeId.removeValue(forKey: cid)
        if activeCascadeId == cid {
            stepLoadErrorText = nil
        }

        if let failed {
            let normalizedFailedPrompt = Self.normalizeOptimisticPrompt(failed.message)
            if var existingPending = pendingOptimisticTurnsByCascadeId[cid] {
                existingPending.removeAll {
                    $0.step.stepIndex == failed.stepIndex || $0.normalizedPrompt == normalizedFailedPrompt
                }
                if existingPending.isEmpty {
                    pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
                } else {
                    pendingOptimisticTurnsByCascadeId[cid] = existingPending
                }
            }
            if var existing = stepsByCascadeId[cid],
               let removeIdx = existing.lastIndex(where: {
                   $0.type == .userInput && ($0.stepIndex == failed.stepIndex || $0.userInput == failed.message)
               }) {
                existing.remove(at: removeIdx)
                stepsByCascadeId[cid] = existing
            }
        }

        let remainingSteps = stepsByCascadeId[cid] ?? []
        let shouldRemoveDraft = Self.isOptimisticLocalDraftId(cid) && remainingSteps.isEmpty
        if shouldRemoveDraft {
            let removedSummary = summaries.first(where: { $0.cascadeId == cid })
            summaries.removeAll { $0.cascadeId == cid }
            stepsByCascadeId.removeValue(forKey: cid)
            locallyCreatedEmptyCascadeIds.remove(cid)
            recentlyCreatedCascadeExpiryById.removeValue(forKey: cid)
            optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
            knownCloudCascadeIds.remove(cid)
            if activeCascadeId == cid {
                activeCascadeId = ""
                if case .cascadeChat = activeRoute {
                    activeRoute = .tabRoot
                }
            }
            if let removedSummary {
                scheduleDebouncedHostProjectionPersist(for: removedSummary)
            }
        } else if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }),
                  summaries[sumIdx].status == .error {
            summaries[sumIdx].status = .done
            summaries[sumIdx].statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
                status: .unspecified,
                stepCount: summaries[sumIdx].stepCount,
                isUnread: summaries[sumIdx].isUnread
            )
            scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
        }

        let storeRef = projectionStore
        let engineRef = kmpEngine
        let updatedSteps = stepsByCascadeId[cid] ?? []
        Task { [weak self] in
            await storeRef.removeFailedSend(cascadeId: cid)
            let pending = await storeRef.loadPendingOutbox()
            for entry in pending where entry.cascadeId == cid {
                await storeRef.removeOutboxEntry(id: entry.id)
            }
            await storeRef.saveProjectedSteps(updatedSteps, for: cid)
            _ = await engineRef?.dismissFailedSend(cascadeId: cid)
            if let self {
                let swiftCount = await storeRef.loadPendingOutbox().count
                self.pendingOutboxCount = max(swiftCount, self.kmpPendingOutboxCount)
            }
        }
    }

    /// Retries a turn that terminated with a Desktop `CORTEX_STEP_TYPE_ERROR_MESSAGE` step,
    /// preserving any draft text or attachments currently typed in the composer.
    public func retryErrorTurn(forErrorStepIndex errorStepIndex: Int? = nil) {
        let cid = activeCascadeId
        guard !cid.isEmpty, !isCascadeStreaming else { return }
        let steps = stepsByCascadeId[cid] ?? []
        let resolvedIndex: Int = errorStepIndex
            ?? steps.last(where: { $0.isErrorMessageStep || $0.status == .error })?.stepIndex
            ?? (steps.last?.stepIndex ?? 0)
        let retryPrompt = CascadeStep.resolveErrorTurnRetryPrompt(in: steps, errorStepIndex: resolvedIndex)

        let preservedDraft = composerDraftText
        let preservedAttachments = composerAttachments
        let preservedWorkflow = composerWorkflowCommand
        withSuppressedDraftPersistence {
            stepLoadErrorText = nil
            composerWorkflowCommand = nil
            composerAttachments = []
            composerDraftText = retryPrompt
            sendCurrentDraft(bypassStreamingQueue: true, skipUpgradeWait: true)
            composerDraftText = preservedDraft
            composerAttachments = preservedAttachments
            composerWorkflowCommand = preservedWorkflow
        }
    }

    internal static func formatSendBannerMessage(_ detail: String) -> String {
        let trimmed = detail.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "Failed to send message." }
        if trimmed.lowercased().hasPrefix("failed to send message:") {
            return trimmed
        }
        return "Failed to send message: \(trimmed)"
    }

    internal func migrateCascadeSession(from oldId: String, to newId: String, fallbackSteps: [CascadeStep]? = nil) {
        guard !newId.isEmpty, oldId != newId else { return }
        if oldId.hasPrefix("cas-") && !newId.hasPrefix("cas-") {
            migratedCascadeIdByDraftId[oldId] = newId
        }
        migratePendingPinOverride(from: oldId, to: newId)
        if let migratedPreset = conversationPermissionPresets.removeValue(forKey: oldId) {
            conversationPermissionPresets[newId] = migratedPreset
        }
        locallyCreatedEmptyCascadeIds.remove(oldId)
        locallyCreatedEmptyCascadeIds.remove(newId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: oldId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: newId)
        recentlyCreatedCascadeExpiryById.removeValue(forKey: oldId)
        recentlyCreatedCascadeExpiryById[newId] = Date().addingTimeInterval(120)
        if let activeUntil = optimisticActiveUntilByCascadeId.removeValue(forKey: oldId) {
            optimisticActiveUntilByCascadeId[newId] = activeUntil
        }
        if let migratedTurns = pendingOptimisticTurnsByCascadeId.removeValue(forKey: oldId), !migratedTurns.isEmpty {
            let updatedTurns = migratedTurns.map { turn in
                var copy = turn
                copy.isBrandNewSession = true
                copy.step.cascadeId = newId
                return copy
            }
            pendingOptimisticTurnsByCascadeId[newId, default: []].append(contentsOf: updatedTurns)
        }
        if knownCloudCascadeIds.remove(oldId) != nil {
            knownCloudCascadeIds.insert(newId)
        }
        liveStepPersistDebounceTasks.removeValue(forKey: oldId)?.cancel()
        lastStepsPersistedAtByCascadeId.removeValue(forKey: oldId)
        lastPersistedStepCountByCascadeId.removeValue(forKey: oldId)

        if let migratedConfirmed = confirmedServerStepsByCascadeId.removeValue(forKey: oldId) {
            confirmedServerStepsByCascadeId[newId] = migratedConfirmed.map { step in
                var copy = step
                copy.cascadeId = newId
                return copy
            }
        }
        let oldMigratedSteps = (stepsByCascadeId.removeValue(forKey: oldId) ?? fallbackSteps)?.map { step in
            var copy = step
            copy.cascadeId = newId
            return copy
        }
        let finalMigratedSteps: [CascadeStep]?
        if let existingNew = stepsByCascadeId[newId], !existingNew.isEmpty {
            let merged = mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: newId,
                remoteSteps: existingNew
            )
            stepsByCascadeId[newId] = merged
            finalMigratedSteps = merged
        } else if let oldMigratedSteps {
            stepsByCascadeId[newId] = oldMigratedSteps
            finalMigratedSteps = oldMigratedSteps
        } else {
            finalMigratedSteps = nil
        }
        if let failed = lastFailedSendByCascadeId.removeValue(forKey: oldId) {
            let migratedFailed = FailedSendSnapshot(
                cascadeId: newId,
                stepIndex: failed.stepIndex,
                message: failed.message,
                attachments: failed.attachments,
                deliveryStrategy: failed.deliveryStrategy,
                errorMessage: failed.errorMessage,
                attemptCount: failed.attemptCount,
                failedAt: failed.failedAt,
                clientMessageId: failed.clientMessageId
            )
            lastFailedSendByCascadeId[newId] = migratedFailed
            let storeRef = projectionStore
            Task {
                await storeRef.removeFailedSend(cascadeId: oldId)
                await storeRef.saveFailedSend(migratedFailed)
            }
        }
        if kmpTrackedFailedSendCascadeIds.remove(oldId) != nil {
            kmpTrackedFailedSendCascadeIds.insert(newId)
        }
        if let retry = retryingOutboxByCascadeId.removeValue(forKey: oldId) {
            retryingOutboxByCascadeId[newId] = KmpOutboxRetryInfo(
                cascadeId: newId,
                stepIndex: retry.stepIndex,
                attemptCount: retry.attemptCount,
                maxAttempts: retry.maxAttempts,
                nextRetryAt: retry.nextRetryAt,
                isRetryingNow: retry.isRetryingNow,
                lastErrorMessage: retry.lastErrorMessage
            )
        }
        for idx in queuedMessages.indices where queuedMessages[idx].cascadeId == oldId {
            queuedMessages[idx].cascadeId = newId
        }
        syncedConfigCascadeIds.insert(newId)
        var summaryToPersist: CascadeSummary? = nil
        if let oldIdx = summaries.firstIndex(where: { $0.cascadeId == oldId }) {
            if let existingNewIdx = summaries.firstIndex(where: {
                $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
            }), existingNewIdx != oldIdx {
                let oldSummary = summaries[oldIdx]
                if summaries[existingNewIdx].lastMessagePreview == nil {
                    summaries[existingNewIdx].lastMessagePreview = oldSummary.lastMessagePreview
                }
                if oldSummary.isPinned && !summaries[existingNewIdx].hasAuthoritativeAnnotations {
                    summaries[existingNewIdx].isPinned = true
                }
                if summaries[existingNewIdx].isCloud || oldSummary.isCloud {
                    knownCloudCascadeIds.insert(summaries[existingNewIdx].cascadeId)
                }
                summaryToPersist = summaries[existingNewIdx]
                summaries.remove(at: oldIdx)
            } else {
                summaries[oldIdx].cascadeId = newId
                if summaries[oldIdx].isCloud {
                    knownCloudCascadeIds.insert(newId)
                }
                summaryToPersist = summaries[oldIdx]
            }
        } else if let existingNew = summaries.first(where: {
            $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
        }) {
            summaryToPersist = existingNew
        }
        migrateDraft(from: oldId, to: newId)
        if activeCascadeId == oldId || activeCascadeId.isEmpty {
            activeCascadeId = newId
            if case .cascadeChat = activeRoute {
                activeRoute = .cascadeChat(newId)
            }
        }
        if !isVerificationMode {
            let storeRef = projectionStore
            let stepsSnapshot = finalMigratedSteps
            if let stepsSnapshot, !stepsSnapshot.isEmpty {
                markStepsPersistedToDisk(stepsSnapshot, for: newId)
            }
            Task {
                if let stepsSnapshot, !stepsSnapshot.isEmpty {
                    await storeRef.saveProjectedSteps(stepsSnapshot, for: newId)
                }
                await storeRef.removeProjectedSteps(for: oldId)
            }
            if let summaryToPersist {
                scheduleDebouncedHostProjectionPersist(for: summaryToPersist)
            }
        }
    }

    internal func markStepQueuedInOutbox(cascadeId: String, stepIndex: Int) {
        if var pendingTurns = pendingOptimisticTurnsByCascadeId[cascadeId] {
            for idx in pendingTurns.indices where pendingTurns[idx].step.stepIndex == stepIndex {
                pendingTurns[idx].step.isQueuedInOutbox = true
            }
            pendingOptimisticTurnsByCascadeId[cascadeId] = pendingTurns
        }
        guard var steps = stepsByCascadeId[cascadeId],
              let idx = steps.lastIndex(where: { $0.stepIndex == stepIndex && $0.type == .userInput }) else {
            return
        }
        steps[idx].isQueuedInOutbox = true
        stepsByCascadeId[cascadeId] = steps
    }

    internal func schedulePendingOutboxAutoReplay() {
        guard !isVerificationMode, outboxAutoReplayTask == nil else { return }
        outboxAutoReplayTask = Task { @MainActor [weak self] in
            defer { self?.outboxAutoReplayTask = nil }
            guard let self else { return }
            let delays = self.outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
            let maxRetries = max(1, delays.count)
            let maxTicks = maxRetries * 4 + 4
            for _ in 0..<maxTicks {
                let pendingBefore = await self.projectionStore.loadPendingOutbox()
                    .filter { $0.kind == .userMessage }
                if pendingBefore.isEmpty {
                    break
                }
                let earliestAttempt = pendingBefore.map(\.retryCount).min() ?? 0
                let delaySec = delays[min(earliestAttempt, delays.count - 1)]
                try? await Task.sleep(nanoseconds: UInt64(max(0.01, delaySec) * 1_000_000_000))
                guard !Task.isCancelled, !self.isNetworkingSuspended else { return }

                let pendingNow = await self.projectionStore.loadPendingOutbox()
                    .filter { $0.kind == .userMessage }
                if pendingNow.isEmpty {
                    break
                }

                if self.isDeviceNetworkReachable && (!self.isLiveBackendConnected || !self.activeHost.isOnline) {
                    _ = await self.performOfflineRecoveryProbe()
                }
                guard !Task.isCancelled, !self.isNetworkingSuspended else { return }

                await self.replayPendingOutboxInternal(
                    promotePersistentFailureToRetry: false,
                    incrementRetryOnSkippedUnreachable: true
                )
                let after = await self.projectionStore.loadPendingOutbox()
                    .filter { $0.kind == .userMessage }
                if after.isEmpty {
                    break
                }
            }
        }
    }

    /// Replays persisted offline Durable Outbox user messages in FIFO order once the paired host reconnects.
    public func replayPendingOutbox() async {
        await replayPendingOutboxInternal(
            promotePersistentFailureToRetry: false,
            incrementRetryOnSkippedUnreachable: false
        )
    }

    /// Immediately attempts to flush queued Outbox turns (invoked from the inline "Retry now" badge while connected),
    /// promoting any persistent online failure into `lastFailedSendByCascadeId` + error banner so it never stays stuck.
    public func replayPendingOutboxNow() async {
        outboxAutoReplayTask?.cancel()
        outboxAutoReplayTask = nil
        await replayPendingOutboxInternal(
            promotePersistentFailureToRetry: true,
            incrementRetryOnSkippedUnreachable: true
        )
    }

    internal func replayPendingOutboxInternal(
        promotePersistentFailureToRetry: Bool,
        incrementRetryOnSkippedUnreachable: Bool = false
    ) async {
        let canReachAnyBackend = (isLiveBackendConnected && activeHost.isOnline)
            || (isCloudOnline && !isCloudReauthRequired)
            || hasAnyOnlineLocalHost
        guard !isReplayingOutbox,
              !isVerificationMode,
              !isNetworkingSuspended,
              (kmpEngine != nil || rpcClient != nil || incrementRetryOnSkippedUnreachable || promotePersistentFailureToRetry) else {
            return
        }
        if (!isDeviceNetworkReachable || !canReachAnyBackend) && !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry {
            return
        }

        isReplayingOutbox = true
        defer { isReplayingOutbox = false }

        let cfg = selectedModelConfig
        if let engine = kmpEngine, (isDeviceNetworkReachable && canReachAnyBackend) || promotePersistentFailureToRetry {
            let kmpReplay = promotePersistentFailureToRetry
                ? await engine.replayPendingOutboxNow(
                    modelId: cfg.modelId,
                    effort: cfg.effort,
                    mode: cfg.mode
                )
                : await engine.replayPendingOutboxWithMigrations(
                    modelId: cfg.modelId,
                    effort: cfg.effort,
                    mode: cfg.mode
                )
            for (oldId, newId) in kmpReplay.migratedCascadeIds where !oldId.isEmpty && !newId.isEmpty && oldId != newId {
                migrateCascadeSession(from: oldId, to: newId)
            }
            if kmpReplay.replayedCount > 0 {
                lastBackendActivityAt = Date()
                let refreshedExpiry = Date().addingTimeInterval(90)
                for cid in Array(pendingOptimisticTurnsByCascadeId.keys) {
                    if var pendingTurns = pendingOptimisticTurnsByCascadeId[cid] {
                        for idx in pendingTurns.indices where pendingTurns[idx].step.isQueuedInOutbox {
                            pendingTurns[idx].step.isQueuedInOutbox = false
                            pendingTurns[idx].expiresAt = refreshedExpiry
                        }
                        pendingOptimisticTurnsByCascadeId[cid] = pendingTurns
                    }
                }
                for cid in Array(stepsByCascadeId.keys) {
                    if var steps = stepsByCascadeId[cid], steps.contains(where: \.isQueuedInOutbox) {
                        for idx in steps.indices where steps[idx].isQueuedInOutbox {
                            steps[idx].isQueuedInOutbox = false
                        }
                        stepsByCascadeId[cid] = steps
                        await projectionStore.saveProjectedSteps(steps, for: cid)
                    }
                }
                if !activeCascadeId.isEmpty && !activeCascadeId.hasPrefix("cas-") {
                    syncedStepsMarkerByCascadeId.removeValue(forKey: activeCascadeId)
                    optimisticActiveUntilByCascadeId[activeCascadeId] = Date().addingTimeInterval(60)
                    syncStepsForCascade(activeCascadeId, pollUntilIdle: true, forceRefresh: true)
                }
            }
        }

        let pending = await projectionStore.loadPendingOutbox()
        if pending.isEmpty {
            pendingOutboxCount = kmpPendingOutboxCount
            return
        }

        let delays = outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
        let maxRetries = max(1, delays.count)

        func promoteSwiftOutboxEntryToFailed(
            _ entry: OutboxEntry,
            targetCascadeId: String,
            messageBody: String,
            reason: String,
            attempts: Int,
            clientMessageId: String? = nil
        ) async {
            await projectionStore.removeOutboxEntry(id: entry.id)
            let queuedStepIdx = stepsByCascadeId[targetCascadeId]?
                .lastIndex(where: {
                    $0.type == .userInput && ($0.isQueuedInOutbox || $0.stepIndex == entry.stepIndex || $0.userInput == messageBody)
                })
            if var steps = stepsByCascadeId[targetCascadeId], let idx = queuedStepIdx {
                steps[idx].isQueuedInOutbox = false
                stepsByCascadeId[targetCascadeId] = steps
                await projectionStore.saveProjectedSteps(steps, for: targetCascadeId)
            }
            let stepIndex = queuedStepIdx.flatMap { stepsByCascadeId[targetCascadeId]?[$0].stepIndex } ?? (entry.stepIndex ?? 0)
            let failedRecord = FailedSendSnapshot(
                cascadeId: targetCascadeId,
                stepIndex: stepIndex,
                message: messageBody,
                attachments: entry.attachments,
                deliveryStrategy: entry.deliveryStrategy,
                errorMessage: reason,
                attemptCount: attempts,
                failedAt: Date(),
                clientMessageId: clientMessageId ?? entry.clientMessageId
            )
            await projectionStore.saveFailedSend(failedRecord)
            let remainingCount = await projectionStore.loadPendingOutbox().count
            retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
            retryingOutboxByCascadeId.removeValue(forKey: entry.cascadeId)
            pendingOutboxCount = max(remainingCount, kmpPendingOutboxCount)
            lastFailedSendByCascadeId[targetCascadeId] = failedRecord
            if activeCascadeId == targetCascadeId {
                stepLoadErrorText = Self.formatSendBannerMessage(reason)
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                summaries[sumIdx].status = .error
                summaries[sumIdx].statusSubtitle = "Send failed · Tap to retry"
                scheduleDebouncedHostProjectionPersist(for: summaries[sumIdx])
            }
        }

        for entry in pending {
            guard !inFlightSwiftOutboxIds.contains(entry.id) else { continue }
            guard !isNetworkingSuspended else { break }
            guard entry.kind == .userMessage,
                  let messageBody = entry.messageText?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !messageBody.isEmpty else {
                await projectionStore.removeOutboxEntry(id: entry.id)
                continue
            }

            inFlightSwiftOutboxIds.insert(entry.id)
            defer { inFlightSwiftOutboxIds.remove(entry.id) }

            var targetCascadeId = entry.cascadeId
            let currentSummary = summaries.first(where: { $0.cascadeId == targetCascadeId })
            let currentSummaryIsCloud = entry.isCloud ?? currentSummary.map { isSummaryCloudRuntime($0) }
            let currentProj = resolveTargetProject(
                for: currentSummary?.projectSlug ?? selectedProjectId,
                isCloudOverride: currentSummaryIsCloud,
                preferredOriginUuid: entry.instanceUuidOverride ?? currentSummary?.originInstanceUuid,
                preferredHostName: currentSummary?.originHostName
            )
            let summaryIsCloud = currentSummaryIsCloud ?? (currentProj?.runtime == .cloud)
            let targetReachable: Bool = {
                guard isDeviceNetworkReachable, (kmpEngine != nil || rpcClient != nil) else { return false }
                if summaryIsCloud {
                    return (activeHost.channel == .cloudRelay)
                        ? (isCloudOnline && !isCloudReauthRequired)
                        : (isLiveBackendConnected && activeHost.isOnline)
                }
                if let uuid = entry.instanceUuidOverride, !uuid.isEmpty {
                    return isLocalHostOnline(instanceId: uuid, hostname: currentSummary?.originHostName)
                }
                return isLiveBackendConnected && activeHost.isOnline
            }()
            if !targetReachable {
                if !incrementRetryOnSkippedUnreachable && !promotePersistentFailureToRetry {
                    continue
                }
                let nextAttempt = entry.retryCount + 1
                let reason: String = {
                    if !isDeviceNetworkReachable { return "No internet connection" }
                    if summaryIsCloud { return "Antigravity Cloud is unreachable" }
                    let hostName = resolvedHostName(forInstanceUuid: entry.instanceUuidOverride, fallback: currentSummary?.originHostName)
                    return "\(hostName) is offline"
                }()
                if promotePersistentFailureToRetry || nextAttempt >= maxRetries {
                    await promoteSwiftOutboxEntryToFailed(
                        entry,
                        targetCascadeId: targetCascadeId,
                        messageBody: messageBody,
                        reason: reason,
                        attempts: nextAttempt
                    )
                } else {
                    let nextDelay = delays[min(nextAttempt, delays.count - 1)]
                    let nextRetryAt = Date().addingTimeInterval(nextDelay)
                    var updated = entry
                    updated.retryCount = nextAttempt
                    updated.nextRetryAt = nextRetryAt
                    updated.lastErrorMessage = reason
                    await projectionStore.updateOutboxEntry(updated)
                    retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                        cascadeId: targetCascadeId,
                        stepIndex: entry.stepIndex ?? 0,
                        attemptCount: nextAttempt,
                        maxAttempts: maxRetries,
                        nextRetryAt: nextRetryAt,
                        isRetryingNow: false,
                        lastErrorMessage: reason
                    )
                }
                continue
            }
            retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                cascadeId: targetCascadeId,
                stepIndex: entry.stepIndex ?? 0,
                attemptCount: entry.retryCount,
                maxAttempts: maxRetries,
                nextRetryAt: entry.nextRetryAt,
                isRetryingNow: true,
                lastErrorMessage: entry.lastErrorMessage
            )
            let summaryCloudProjId = entry.cloudProjectId ?? currentSummary?.cloudProjectId ?? currentProj?.cloudProjectId
            let summaryLocalProjId = summaryIsCloud
                ? nil
                : (entry.localProjectId ?? currentSummary?.localProjectId ?? currentProj?.localProjectId)
            let summaryOriginUuid = entry.instanceUuidOverride ?? currentSummary?.originInstanceUuid ?? currentProj?.originInstanceUuid
            let workspaceUri = entry.workspaceUri ?? currentSummary?.workspaceUri ?? currentProj?.workspaceUri ?? selectedWorkspaceUri
            let replayPreset: AgentPermissionPreset = {
                if let raw = entry.permissionPresetRaw, let parsed = AgentPermissionPreset(rawValue: raw) {
                    return parsed
                }
                return effectivePermissionPreset(for: targetCascadeId, isRemoteOverride: summaryIsCloud)
            }()
            let entryAttachments = entry.attachments

            let stableReplayClientMessageId: String = {
                if let explicit = entry.clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !explicit.isEmpty {
                    return explicit
                }
                return "msg-\(entry.id.uuidString.lowercased())"
            }()
            let isOptimistic = entry.isOptimisticDraft
                || targetCascadeId.isEmpty
                || (targetCascadeId.hasPrefix("cas-") && !Self.esddFixtureCascadeIds.contains(targetCascadeId))
            let entryBaseline = entry.baselineMaxStepIndex
            let entryPromptNorm = Self.normalizeOptimisticPrompt(messageBody)
            var alreadyCommittedOnServer = !isOptimistic
                && entryBaseline != nil
                && !targetCascadeId.isEmpty
                && !targetCascadeId.hasPrefix("cas-")
                && hasConfirmedMatchingUserInput(
                    cascadeId: targetCascadeId,
                    baselineMaxStepIndex: entryBaseline!,
                    normalizedPrompt: entryPromptNorm
                )
            if !alreadyCommittedOnServer,
               !isOptimistic,
               entry.wasDispatchedOnline,
               let baseline = entryBaseline,
               !targetCascadeId.isEmpty,
               !targetCascadeId.hasPrefix("cas-") {
                let probeSteps: [CascadeStep]
                if let engine = kmpEngine {
                    let knownCount = max(baseline + 1, confirmedServerSteps(for: targetCascadeId).count)
                    probeSteps = (try? await engine.forceSyncSteps(
                        cascadeId: targetCascadeId,
                        knownStepCount: knownCount,
                        isCloud: summaryIsCloud,
                        instanceUuidOverride: summaryOriginUuid
                    )) ?? []
                } else if let clientRef = rpcClient {
                    if !summaryIsCloud {
                        do {
                            probeSteps = try await clientRef.fetchTrajectoryStepsProtobuf(
                                cascadeId: targetCascadeId,
                                startIndex: max(0, baseline + 1),
                                endIndex: baseline + 16,
                                instanceUuidOverride: summaryOriginUuid,
                                allowCrossHostFailover: false,
                                allowNonCriticalRepair: false,
                                repairUnknownSteps: false
                            )
                        } catch {
                            let existingConfirmed = confirmedServerSteps(for: targetCascadeId)
                            probeSteps = (try? await clientRef.fetchAllTrajectorySteps(
                                cascadeId: targetCascadeId,
                                knownStepCount: max(baseline + 1, existingConfirmed.count),
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                existingSteps: existingConfirmed
                            )) ?? []
                        }
                    } else {
                        let existingConfirmed = confirmedServerSteps(for: targetCascadeId)
                        probeSteps = (try? await clientRef.fetchAllTrajectorySteps(
                            cascadeId: targetCascadeId,
                            knownStepCount: max(baseline + 1, existingConfirmed.count),
                            isCloud: summaryIsCloud,
                            instanceUuidOverride: summaryOriginUuid,
                            existingSteps: existingConfirmed
                        )) ?? []
                    }
                } else {
                    probeSteps = []
                }
                if probeSteps.contains(where: { step in
                    step.stepIndex > baseline
                        && step.type == .userInput
                        && Self.optimisticPromptMatchesRemote(step.userInput, normalizedOptimistic: entryPromptNorm)
                }) {
                    alreadyCommittedOnServer = true
                }
            }

            do {
                if alreadyCommittedOnServer {
                    // Server already committed this turn (e.g., original send succeeded before response dropped);
                    // drop the outbox entry without re-dispatching a duplicate turn.
                } else if let engine = kmpEngine {
                    let outcome = try await engine.sendMessage(
                        cascadeId: targetCascadeId,
                        message: messageBody,
                        workspaceUri: workspaceUri,
                        attachments: entryAttachments,
                        modelId: cfg.modelId,
                        effort: cfg.effort,
                        mode: cfg.mode,
                        agentPersona: cfg.agentPersona,
                        isCloud: summaryIsCloud,
                        cloudProjectId: summaryCloudProjId,
                        permissionPreset: replayPreset,
                        instanceUuidOverride: summaryOriginUuid,
                        isOptimisticDraft: isOptimistic,
                        localProjectId: summaryLocalProjId,
                        deliveryStrategy: entry.deliveryStrategy,
                        clientMessageId: stableReplayClientMessageId
                    )
                    let resolvedId = outcome.resolvedCascadeId
                    if !resolvedId.isEmpty && resolvedId != targetCascadeId {
                        migrateCascadeSession(from: targetCascadeId, to: resolvedId)
                        targetCascadeId = resolvedId
                    }
                    if !outcome.dispatchedLive {
                        if outcome.queuedInOutbox || outcome.deferredToFollowUpQueue {
                            throw AntigravityRPCError.httpError(
                                statusCode: outcome.deferredToFollowUpQueue ? 500 : 503,
                                body: outcome.errorMessage ?? (outcome.deferredToFollowUpQueue ? "executor has not processed the previous input yet" : "Host is offline")
                            )
                        }
                        let rawDetail = (outcome.errorMessage ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                        let formatted = rawDetail.isEmpty ? "Message dispatch failed" : rawDetail
                        await promoteSwiftOutboxEntryToFailed(
                            entry,
                            targetCascadeId: targetCascadeId,
                            messageBody: messageBody,
                            reason: formatted,
                            attempts: entry.retryCount + 1,
                            clientMessageId: stableReplayClientMessageId
                        )
                        continue
                    }
                } else if let clientRef = rpcClient {
                    var directCloudAtomicSent = false
                    if entry.isOptimisticDraft || targetCascadeId.isEmpty || targetCascadeId.hasPrefix("cas-") {
                        let atomicCreatedId: String? = summaryIsCloud
                            ? try await clientRef.tryStartAndSendDirectCloudCascade(
                                workspaceUri: workspaceUri,
                                message: messageBody,
                                attachments: entryAttachments,
                                modelId: cfg.modelId,
                                permissionPreset: replayPreset,
                                cloudProjectId: summaryCloudProjId,
                                isModelAlias: cfg.isModelAlias
                            )
                            : nil
                        let createdId: String
                        if let atomicCreatedId, !atomicCreatedId.isEmpty {
                            directCloudAtomicSent = true
                            createdId = atomicCreatedId
                        } else {
                            createdId = try await clientRef.startCascade(
                                workspaceUri: workspaceUri,
                                initialPrompt: "",
                                modelId: cfg.modelId,
                                cloudProjectId: summaryCloudProjId,
                                isCloud: summaryIsCloud,
                                instanceUuidOverride: summaryOriginUuid,
                                localProjectId: summaryLocalProjId
                            )
                        }
                        if !createdId.isEmpty && createdId != targetCascadeId {
                            migrateCascadeSession(from: targetCascadeId, to: createdId)
                            targetCascadeId = createdId
                        }
                    }

                    if !directCloudAtomicSent {
                        try await clientRef.sendUserCascadeMessage(
                            cascadeId: targetCascadeId,
                            message: messageBody,
                            attachments: entryAttachments,
                            modelId: cfg.modelId,
                            effort: cfg.effort,
                            mode: cfg.mode,
                            agentPersona: cfg.agentPersona,
                            isModelAlias: cfg.isModelAlias,
                            isCloud: summaryIsCloud,
                            permissionPreset: replayPreset,
                            instanceUuidOverride: summaryOriginUuid,
                            deliveryStrategy: entry.deliveryStrategy,
                            clientMessageId: stableReplayClientMessageId
                        )
                    }
                }

                await projectionStore.removeOutboxEntry(id: entry.id)
                await projectionStore.removeFailedSend(cascadeId: targetCascadeId)
                retryingOutboxByCascadeId.removeValue(forKey: targetCascadeId)
                retryingOutboxByCascadeId.removeValue(forKey: entry.cascadeId)
                lastFailedSendByCascadeId.removeValue(forKey: targetCascadeId)
                lastBackendActivityAt = Date()

                if var steps = stepsByCascadeId[targetCascadeId] {
                    for i in steps.indices where steps[i].isQueuedInOutbox && steps[i].userInput == messageBody {
                        steps[i].isQueuedInOutbox = false
                    }
                    stepsByCascadeId[targetCascadeId] = steps
                    await projectionStore.saveProjectedSteps(steps, for: targetCascadeId)
                }
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == targetCascadeId }) {
                    summaries[sumIdx].status = .inProgress
                    summaries[sumIdx].statusSubtitle = "Running"
                }
                let shouldPinReplayed = displayOptions.autoPinOnMessage
                    || (entry.isOptimisticDraft && currentSummary?.isPinned == true)
                if shouldPinReplayed && !targetCascadeId.isEmpty {
                    await syncAutoPinToBackend(
                        cascadeId: targetCascadeId,
                        instanceUuidOverride: summaryOriginUuid,
                        previousPinned: currentSummary?.isPinned ?? false,
                        handledByNativeEngine: kmpEngine?.supportsNativePinSync == true
                    )
                }
                if !targetCascadeId.isEmpty {
                    syncedStepsMarkerByCascadeId.removeValue(forKey: targetCascadeId)
                    recentlyCreatedCascadeExpiryById[targetCascadeId] = Date().addingTimeInterval(120)
                    optimisticActiveUntilByCascadeId[targetCascadeId] = Date().addingTimeInterval(60)
                    if summaryIsCloud {
                        knownCloudCascadeIds.insert(targetCascadeId)
                    }
                    syncStepsForCascade(targetCascadeId, pollUntilIdle: true, forceRefresh: true)
                }
            } catch {
                let nextAttempt = entry.retryCount + 1
                let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
                let shouldKeepQueued = !promotePersistentFailureToRetry
                    && nextAttempt < maxRetries
                    && (Self.shouldQueueSendFailureInOutbox(error, isDeviceNetworkReachable: isDeviceNetworkReachable)
                        || ProtocolCompatibilityEngine.isExecutorBusyError(error))
                if shouldKeepQueued {
                    let nextDelay = delays[min(nextAttempt, delays.count - 1)]
                    let nextRetryAt = Date().addingTimeInterval(nextDelay)
                    var updated = entry
                    updated.cascadeId = targetCascadeId
                    updated.isOptimisticDraft = targetCascadeId.isEmpty || Self.isOptimisticLocalDraftId(targetCascadeId)
                    updated.retryCount = nextAttempt
                    updated.nextRetryAt = nextRetryAt
                    updated.lastErrorMessage = formatted
                    updated.clientMessageId = stableReplayClientMessageId
                    updated.wasDispatchedOnline = true
                    await projectionStore.updateOutboxEntry(updated)
                    retryingOutboxByCascadeId[targetCascadeId] = KmpOutboxRetryInfo(
                        cascadeId: targetCascadeId,
                        stepIndex: entry.stepIndex ?? 0,
                        attemptCount: nextAttempt,
                        maxAttempts: maxRetries,
                        nextRetryAt: nextRetryAt,
                        isRetryingNow: false,
                        lastErrorMessage: formatted
                    )
                } else {
                    await promoteSwiftOutboxEntryToFailed(
                        entry,
                        targetCascadeId: targetCascadeId,
                        messageBody: messageBody,
                        reason: formatted,
                        attempts: nextAttempt,
                        clientMessageId: stableReplayClientMessageId
                    )
                }
            }
        }

        let remainingSwiftCount = await projectionStore.loadPendingOutbox().count
        pendingOutboxCount = max(remainingSwiftCount, kmpPendingOutboxCount)
    }

    /// Hydrates persisted failed-send records and pending outbox entries from Swift `LocalProjectionStore`
    /// and KMP `FileBackedProjectionStorage` on cold start or foreground resume. Promotes stale (`>2m`)
    /// or exhausted (`>=4` retries) outbox entries into persisted failed sends so stale prompts never fire silently.
    internal func hydratePersistedDeliveryState(now: Date = Date()) async {
        guard !isVerificationMode else { return }

        let persistedFailed = await projectionStore.loadFailedSends()
        var failedMap: [String: FailedSendSnapshot] = [:]
        for record in persistedFailed where !record.cascadeId.isEmpty {
            failedMap[record.cascadeId] = record
        }

        let delays = outboxBackoffDelaysSecondsForTesting ?? Self.defaultOutboxBackoffDelaysSeconds
        let maxRetries = max(1, delays.count)
        let pending = await projectionStore.loadPendingOutbox()
        var freshRetrying: [String: KmpOutboxRetryInfo] = [:]
        var freshSwiftCount = 0

        for entry in pending {
            guard entry.kind == .userMessage,
                  let messageBody = entry.messageText?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !messageBody.isEmpty else {
                await projectionStore.removeOutboxEntry(id: entry.id)
                continue
            }
            let isExhausted = entry.retryCount >= maxRetries
            let isStale = now.timeIntervalSince(entry.createdAt) > Self.staleOutboxTTLSeconds
            if isExhausted || isStale {
                await projectionStore.removeOutboxEntry(id: entry.id)
                let reason = entry.lastErrorMessage?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
                    ? entry.lastErrorMessage!
                    : (isStale ? "Send timed out while app was closed" : "Host offline (failed after \(maxRetries) retries)")
                let promoted = FailedSendSnapshot(
                    cascadeId: entry.cascadeId,
                    stepIndex: entry.stepIndex ?? 0,
                    message: messageBody,
                    attachments: entry.attachments,
                    deliveryStrategy: entry.deliveryStrategy,
                    errorMessage: reason,
                    attemptCount: max(entry.retryCount, maxRetries),
                    failedAt: now,
                    clientMessageId: entry.clientMessageId
                )
                await projectionStore.saveFailedSend(promoted)
                failedMap[entry.cascadeId] = promoted
                if var steps = stepsByCascadeId[entry.cascadeId] {
                    var changed = false
                    for idx in steps.indices where steps[idx].isQueuedInOutbox {
                        steps[idx].isQueuedInOutbox = false
                        changed = true
                    }
                    if changed {
                        stepsByCascadeId[entry.cascadeId] = steps
                        await projectionStore.saveProjectedSteps(steps, for: entry.cascadeId)
                    }
                }
            } else {
                freshSwiftCount += 1
                freshRetrying[entry.cascadeId] = KmpOutboxRetryInfo(
                    cascadeId: entry.cascadeId,
                    stepIndex: entry.stepIndex ?? 0,
                    attemptCount: entry.retryCount,
                    maxAttempts: maxRetries,
                    nextRetryAt: entry.nextRetryAt,
                    isRetryingNow: false,
                    lastErrorMessage: entry.lastErrorMessage
                )
            }
        }

        let cidsToWarm = Set(failedMap.keys).union(freshRetrying.keys)
        for cid in cidsToWarm {
            var steps = stepsByCascadeId[cid] ?? []
            if steps.isEmpty {
                let diskSteps = await projectionStore.loadProjectedSteps(cascadeId: cid)
                if !diskSteps.isEmpty {
                    steps = diskSteps
                    stepsByCascadeId[cid] = diskSteps
                    harvestEmbedResources(from: diskSteps)
                }
            }
            if let failed = failedMap[cid] {
                let hasUserBubble = steps.contains(where: {
                    $0.type == .userInput && ($0.stepIndex == failed.stepIndex || $0.userInput == failed.message)
                })
                let preservedStep: CascadeStep
                if let existing = steps.last(where: {
                    $0.type == .userInput && ($0.stepIndex == failed.stepIndex || $0.userInput == failed.message)
                }) {
                    preservedStep = existing
                } else {
                    preservedStep = CascadeStep(
                        cascadeId: cid,
                        stepIndex: max(failed.stepIndex, (steps.map(\.stepIndex).max() ?? -1) + 1),
                        type: .userInput,
                        status: .done,
                        createdAt: failed.failedAt,
                        userInput: failed.message,
                        attachedMentions: failed.attachments.map(\.label),
                        isQueuedInOutbox: false,
                        deliveryStrategy: failed.deliveryStrategy
                    )
                }
                if !hasUserBubble {
                    steps.append(preservedStep)
                    stepsByCascadeId[cid] = steps
                    await projectionStore.saveProjectedSteps(steps, for: cid)
                }
                if !(pendingOptimisticTurnsByCascadeId[cid]?.contains(where: { $0.step.stepIndex == preservedStep.stepIndex }) ?? false) {
                    pendingOptimisticTurnsByCascadeId[cid, default: []].append(
                        PendingOptimisticUserTurn(
                            id: "hydrated-fail-\(cid)-\(preservedStep.stepIndex)",
                            baselineMaxStepIndex: max(-1, preservedStep.stepIndex - 1),
                            normalizedPrompt: Self.normalizeOptimisticPrompt(failed.message),
                            isBrandNewSession: Self.isOptimisticLocalDraftId(cid),
                            step: preservedStep,
                            expiresAt: now.addingTimeInterval(60)
                        )
                    )
                }
                lastFailedSendByCascadeId[cid] = failed
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    summaries[sumIdx].status = .error
                    summaries[sumIdx].statusSubtitle = "Send failed · Tap to retry"
                }
                if activeCascadeId == cid && (stepLoadErrorText == nil || stepLoadErrorText?.isEmpty == true) {
                    stepLoadErrorText = Self.formatSendBannerMessage(failed.errorMessage)
                }
            }
        }

        for (cid, info) in freshRetrying {
            retryingOutboxByCascadeId[cid] = info
        }
        pendingOutboxCount = max(freshSwiftCount, kmpPendingOutboxCount)

        if freshSwiftCount > 0 {
            schedulePendingOutboxAutoReplay()
        }

        if let engine = kmpEngine {
            startKmpChatDeliveryStateSubscriptionIfNeeded()
            _ = await engine.hydratePersistedDeliveryState()
        }
    }

    public func stopActiveCascadeStreaming() {
        stopCascadeStreaming(activeCascadeId)
    }

    /// Stops any active/running/waiting conversation by ID (used by both the chat Stop button
    /// and the sidebar conversation context menu).
    public func stopCascadeStreaming(_ cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        optimisticActiveUntilByCascadeId.removeValue(forKey: cascadeId)
        syncedStepsMarkerByCascadeId.removeValue(forKey: cascadeId)
        manuallyCancelledCascadeIds.insert(cascadeId)
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: cascadeId)
        if var currentSteps = stepsByCascadeId[cascadeId] {
            for i in currentSteps.indices where currentSteps[i].status == .inProgress || currentSteps[i].status == .pending || currentSteps[i].status == .waiting {
                currentSteps[i].status = .cancelled
            }
            stepsByCascadeId[cascadeId] = currentSteps
        }
        let previousSummary = summaries.first(where: { $0.cascadeId == cascadeId })
        let originUuid = previousSummary?.originInstanceUuid
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
            summaries[sumIdx].status = .cancelled
            summaries[sumIdx].statusSubtitle = "Stopped"
        }
        let cid = cascadeId
        let clientRef = rpcClient
        let engineRef = kmpEngine
        let isLive = isLiveBackendActive
        let isVerify = isVerificationMode
        Task { [weak self] in
            guard !isVerify else { return }
            do {
                if let engineRef {
                    try await engineRef.cancelActiveTurn(cascadeId: cid, instanceUuidOverride: originUuid)
                } else if let clientRef {
                    try await clientRef.cancelCascadeInvocation(cascadeId: cid, instanceUuidOverride: originUuid)
                } else {
                    return
                }
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let previousSummary,
                   let rIdx = self.summaries.firstIndex(where: { $0.cascadeId == cid }) {
                    self.summaries[rIdx] = previousSummary
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    fallbackActionLabel: "Stopping agent"
                )
            }
        }
    }

    // MARK: - Step Expansion & Face ID Command Approval Actions (`UE07`, `UE13`)

    public func toggleThinkingExpanded(stepId: String) {
        if expandedThinkingStepIds.contains(stepId) {
            expandedThinkingStepIds.remove(stepId)
        } else {
            expandedThinkingStepIds.insert(stepId)
        }
        timelineInteractionRevision &+= 1
    }

    public func toggleEvidenceGroupExpanded(groupId: String) {
        if expandedEvidenceGroupIds.contains(groupId) {
            expandedEvidenceGroupIds.remove(groupId)
        } else {
            expandedEvidenceGroupIds.insert(groupId)
        }
        timelineInteractionRevision &+= 1
    }

    public func toggleStepPlanExpanded(groupId: String) {
        if expandedStepPlanGroupIds.contains(groupId) {
            expandedStepPlanGroupIds.remove(groupId)
        } else {
            expandedStepPlanGroupIds.insert(groupId)
        }
        timelineInteractionRevision &+= 1
    }

    public func toggleTerminalOutputExpanded(stepId: String) {
        if expandedTerminalStepIds.contains(stepId) {
            expandedTerminalStepIds.remove(stepId)
        } else {
            expandedTerminalStepIds.insert(stepId)
        }
        timelineInteractionRevision &+= 1
    }

    public func approveWaitingCommandWithFaceID(stepIndex: Int? = nil) {
        let targetIdx = stepIndex ?? pendingWaitingStep?.stepIndex
        guard let resolvedStepIndex = targetIdx else { return }
        resolveWaitingStep(stepIndex: resolvedStepIndex, decision: .allowWithFaceID)
    }

    public func denyWaitingCommand(stepIndex: Int? = nil) {
        let targetIdx = stepIndex ?? pendingWaitingStep?.stepIndex
        guard let resolvedStepIndex = targetIdx else { return }
        resolveWaitingStep(stepIndex: resolvedStepIndex, decision: .reject)
    }

    /// Resolves a notification quick action (`Allow` / `Deny`) even when steps for `cascadeId`
    /// have not yet been loaded into memory, falling back to opening the conversation if still unavailable.
    public func resolveNotificationApprovalAction(
        cascadeId: String,
        stepIndex: Int?,
        allow: Bool
    ) async {
        let targetCid = cascadeId.isEmpty ? activeCascadeId : cascadeId
        guard !targetCid.isEmpty else { return }
        if activeCascadeId != targetCid {
            selectCascade(targetCid)
        }
        let findTargetStepIndex: () -> Int? = { [weak self] in
            guard let self else { return nil }
            let loaded = self.stepsByCascadeId[targetCid] ?? []
            if let stepIndex, loaded.contains(where: { $0.stepIndex == stepIndex && ($0.status == .waiting || $0.status == .blocked) }) {
                return stepIndex
            }
            if let waiting = loaded.last(where: { ($0.status == .waiting || $0.status == .blocked) && $0.effectiveRequestedInteraction != nil }) {
                return waiting.stepIndex
            }
            if let stepIndex, loaded.contains(where: { $0.stepIndex == stepIndex }) {
                return stepIndex
            }
            return self.pendingWaitingStep?.stepIndex
        }
        if let resolved = findTargetStepIndex() {
            if allow {
                approveWaitingCommandWithFaceID(stepIndex: resolved)
            } else {
                denyWaitingCommand(stepIndex: resolved)
            }
            return
        }
        // Steps were not loaded yet (background conversation) — fetch once and retry.
        if let engine = kmpEngine {
            let summary = summaries.first(where: { $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid) })
            let isCloud = resolveEffectiveCloudRuntime(for: targetCid, summary: summary)
            if let fetched = try? await engine.forceSyncSteps(
                cascadeId: targetCid,
                knownStepCount: summary?.stepCount ?? 0,
                isCloud: isCloud,
                instanceUuidOverride: summary?.originInstanceUuid
            ), !fetched.isEmpty {
                stepsByCascadeId[targetCid] = fetched
                if activeCascadeId == targetCid {
                    activeSteps = fetched
                }
            }
        } else if let client = rpcClient {
            let summary = summaries.first(where: { $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid) })
            let isCloud = resolveEffectiveCloudRuntime(for: targetCid, summary: summary)
            if let fetched = try? await client.fetchAllTrajectorySteps(
                cascadeId: targetCid,
                isCloud: isCloud,
                instanceUuidOverride: summary?.originInstanceUuid
            ), !fetched.isEmpty {
                stepsByCascadeId[targetCid] = fetched
                if activeCascadeId == targetCid {
                    activeSteps = fetched
                }
            }
        }
        if let resolved = findTargetStepIndex() {
            if allow {
                approveWaitingCommandWithFaceID(stepIndex: resolved)
            } else {
                denyWaitingCommand(stepIndex: resolved)
            }
        } else {
            activeRoute = .cascadeChat(targetCid)
        }
    }

    /// Returns the most relevant pending waiting step for `cascadeId` from in-memory caches or
    /// summary metadata without switching `activeCascadeId`.
    public func waitingStep(forCascadeId cascadeId: String) -> CascadeStep? {
        if let sub = pendingSubagentWaitingSteps(for: cascadeId).last(where: \.isWaitingForUser) {
            return sub
        }
        if let loaded = stepsByCascadeId[cascadeId]?.last(where: {
            $0.isWaitingForUser && $0.effectiveRequestedInteraction != nil
        }) {
            return loaded
        }
        if let loadedFallback = stepsByCascadeId[cascadeId]?.last(where: \.isWaitingForUser) {
            return loadedFallback
        }
        if let summary = summaries.first(where: {
            $0.cascadeId == cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cascadeId)
        }) {
            if let fromSummary = summary.pendingWaitingSteps.last(where: \.isWaitingForUser) {
                return fromSummary
            }
        }
        return nil
    }

    /// Returns `true` when the pending waiting interaction for `summary` is a structured question
    /// (`askQuestion` / `elicitation`) that requires opening the conversation to reply rather than
    /// a binary Approve/Deny action.
    public func isWaitingConversationQuestionOnly(_ summary: CascadeSummary) -> Bool {
        guard let step = waitingStep(forCascadeId: summary.cascadeId),
              let kind = step.effectiveRequestedInteraction?.kind else {
            return false
        }
        return kind == .askQuestion || kind == .elicitation
    }

    /// Concise human-readable preview of the pending approval action for a summary card.
    public func waitingApprovalPreview(for summary: CascadeSummary) -> String? {
        if let step = waitingStep(forCascadeId: summary.cascadeId),
           let formatted = WaitingInteractionPreviewFormatter.formatPreview(step: step),
           !formatted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return formatted
        }
        if let title = summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines),
           !title.isEmpty {
            return title
        }
        return nil
    }

    /// Resolves a waiting approval for `cascadeId` directly from the Home screen without navigating
    /// into the conversation. Returns `true` if the approval/denial was dispatched, or `false` if
    /// the interaction requires manual reply (e.g. `askQuestion`) or could not be located.
    @discardableResult
    public func resolveWaitingApprovalForConversation(
        _ cascadeId: String,
        allow: Bool
    ) async -> Bool {
        let targetCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !targetCid.isEmpty else { return false }

        let summary = summaries.first(where: {
            $0.cascadeId == targetCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, targetCid)
        })
        let resolvedCid = summary?.cascadeId ?? targetCid

        var targetStep = waitingStep(forCascadeId: resolvedCid)
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        if targetStep == nil && isLive {
            let isCloud = resolveEffectiveCloudRuntime(for: resolvedCid, summary: summary)
            if let engine = kmpEngine {
                if let fetched = try? await engine.forceSyncSteps(
                    cascadeId: resolvedCid,
                    knownStepCount: summary?.stepCount ?? 0,
                    isCloud: isCloud,
                    instanceUuidOverride: summary?.originInstanceUuid
                ), !fetched.isEmpty {
                    stepsByCascadeId[resolvedCid] = fetched
                    targetStep = waitingStep(forCascadeId: resolvedCid)
                }
            } else if let client = rpcClient {
                if let fetched = try? await client.fetchAllTrajectorySteps(
                    cascadeId: resolvedCid,
                    isCloud: isCloud,
                    instanceUuidOverride: summary?.originInstanceUuid
                ), !fetched.isEmpty {
                    stepsByCascadeId[resolvedCid] = fetched
                    targetStep = waitingStep(forCascadeId: resolvedCid)
                }
            }
        }

        if let step = targetStep {
            let kind = step.effectiveRequestedInteraction?.kind
            if kind == .askQuestion || kind == .elicitation {
                return false
            }
            if step.effectiveRequestedInteraction?.isUnrecognizedWireMember == true,
               (step.effectiveRequestedInteraction?.rawMemberKey?.isEmpty != false),
               isLive {
                presentCompatibilityNotice("This approval type uses a newer Antigravity Desktop schema. Approve or deny it directly in Antigravity Desktop, then refresh.")
                return false
            }
        } else if isLive {
            return false
        }

        let decision: InteractionDecision = allow ? .allowOnce : .reject
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: resolvedCid)
        stepConfirmedWaitingCascadeIds.remove(resolvedCid)

        let previousSummary = summary
        let currentSubagentWaitings = pendingSubagentWaitingSteps(for: resolvedCid)
        let isSubagentTarget = targetStep?.isSubagentWaitingStep == true

        if !isLive {
            if var steps = stepsByCascadeId[resolvedCid], let step = targetStep,
               let idx = steps.firstIndex(where: { $0.stepIndex == step.stepIndex }) {
                steps[idx].status = allow ? .done : .cancelled
                stepsByCascadeId[resolvedCid] = steps
            }
            pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: resolvedCid)
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == resolvedCid }) {
                summaries[sumIdx].status = allow ? .done : .cancelled
                summaries[sumIdx].statusSubtitle = allow ? "Approved" : "Denied · Awaiting instructions"
                summaries[sumIdx].pendingInteractionTitle = nil
                summaries[sumIdx].pendingWaitingSteps = []
                summaries[sumIdx].blockedSubagentCount = 0
                summaries[sumIdx].updatedAt = Date()
            }
            return true
        }

        guard let step = targetStep else { return false }
        let workspaceUri = summary?.workspaceUri ?? selectedWorkspaceUri
        let payload = InteractionBuilder.buildPayload(
            step: step,
            decision: decision,
            workspaceUri: workspaceUri,
            summaryTrajectoryId: isSubagentTarget ? nil : summary?.trajectoryId
        )
        guard let payload else { return false }
        lastDispatchedInteraction = payload

        // Optimistically update local state so the sheet updates immediately
        if isSubagentTarget {
            let remaining = currentSubagentWaitings.filter { $0.waitingInteractionKey != step.waitingInteractionKey }
            if remaining.isEmpty {
                pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: resolvedCid)
            } else {
                pendingSubagentWaitingStepsByCascadeId[resolvedCid] = remaining
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == resolvedCid }) {
                summaries[sumIdx].pendingWaitingSteps = remaining
                summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                if remaining.isEmpty {
                    summaries[sumIdx].status = allow ? .inProgress : .done
                    summaries[sumIdx].statusSubtitle = allow ? "Running · Approved action" : "Denied · Awaiting instructions"
                    summaries[sumIdx].pendingInteractionTitle = nil
                } else {
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                }
                summaries[sumIdx].updatedAt = Date()
            }
        } else {
            if var steps = stepsByCascadeId[resolvedCid],
               let idx = steps.firstIndex(where: { $0.stepIndex == step.stepIndex }) {
                steps[idx].status = allow ? .done : .cancelled
                stepsByCascadeId[resolvedCid] = steps
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == resolvedCid }) {
                summaries[sumIdx].status = allow ? .inProgress : .cancelled
                summaries[sumIdx].statusSubtitle = allow ? "Running · Approved action" : "Denied · Awaiting instructions"
                summaries[sumIdx].pendingInteractionTitle = nil
                summaries[sumIdx].pendingWaitingSteps = []
                summaries[sumIdx].blockedSubagentCount = 0
                summaries[sumIdx].updatedAt = Date()
            }
        }

        let originUuid = summary?.originInstanceUuid
        do {
            if let engineRef = kmpEngine {
                var bridgedStep = step
                if !isSubagentTarget,
                   (bridgedStep.sourceTrajectoryId?.isEmpty ?? true),
                   let sumTid = summary?.trajectoryId, !sumTid.isEmpty {
                    bridgedStep.sourceTrajectoryId = sumTid
                }
                _ = try await engineRef.resolveWaitingInteraction(
                    step: bridgedStep,
                    decision: decision,
                    workspaceUri: workspaceUri,
                    instanceUuidOverride: originUuid
                )
            } else if let clientRef = rpcClient {
                try await clientRef.handleCascadeUserInteraction(payload, instanceUuidOverride: originUuid)
            }
            if allow {
                optimisticActiveUntilByCascadeId[resolvedCid] = Date().addingTimeInterval(6.0)
            }
            syncedStepsMarkerByCascadeId.removeValue(forKey: resolvedCid)
            return true
        } catch {
            if ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(error) {
                syncedStepsMarkerByCascadeId.removeValue(forKey: resolvedCid)
                syncStepsForCascade(resolvedCid, pollUntilIdle: false, forceRefresh: true)
                return true
            }
            // Rollback optimistic update on live RPC failure
            if isSubagentTarget {
                var existingSubs = pendingSubagentWaitingStepsByCascadeId[resolvedCid] ?? []
                if !existingSubs.contains(where: { $0.waitingInteractionKey == step.waitingInteractionKey }) {
                    existingSubs.append(step)
                    pendingSubagentWaitingStepsByCascadeId[resolvedCid] = existingSubs
                }
            } else if var currentSteps = stepsByCascadeId[resolvedCid],
                      let rollbackIdx = currentSteps.firstIndex(where: { $0.stepIndex == step.stepIndex }) {
                currentSteps[rollbackIdx].status = step.status
                stepsByCascadeId[resolvedCid] = currentSteps
            }
            if let prev = previousSummary,
               let sumIdx = summaries.firstIndex(where: { $0.cascadeId == resolvedCid }) {
                summaries[sumIdx] = prev
            }
            presentCompatibilityNotice("Approval failed: \(error.localizedDescription)")
            return false
        }
    }

    public func resolveWaitingStep(
        stepIndex: Int,
        decision: InteractionDecision,
        stepOverride: CascadeStep? = nil,
        denialFeedback: String? = nil
    ) {
        let trimmedFeedback = (decision == .reject)
            ? (denialFeedback?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : ""
        lastNotifiedAlertSignatureByCascadeId.removeValue(forKey: activeCascadeId)
        stepConfirmedWaitingCascadeIds.remove(activeCascadeId)
        let currentSubagentWaitings = pendingSubagentWaitingSteps(for: activeCascadeId)
        let matchedSubagentStep: CascadeStep? = {
            if let override = stepOverride, override.isSubagentWaitingStep {
                return override
            }
            if let override = stepOverride,
               let byKey = currentSubagentWaitings.first(where: { $0.waitingInteractionKey == override.waitingInteractionKey }) {
                return byKey
            }
            if stepOverride == nil,
               !(stepsByCascadeId[activeCascadeId]?.contains(where: { $0.stepIndex == stepIndex && $0.isWaitingForUser }) ?? false),
               let byIdx = currentSubagentWaitings.first(where: { $0.stepIndex == stepIndex }) ?? currentSubagentWaitings.last {
                return byIdx
            }
            return nil
        }()

        let isSubagentTarget = matchedSubagentStep != nil
        var steps = stepsByCascadeId[activeCascadeId] ?? []
        let mainStepIdx = isSubagentTarget ? nil : steps.firstIndex(where: { $0.stepIndex == stepIndex })
        let targetStep: CascadeStep
        if let sub = matchedSubagentStep {
            targetStep = sub
        } else if let mainStepIdx {
            targetStep = stepOverride ?? steps[mainStepIdx]
        } else if let override = stepOverride {
            targetStep = override
        } else {
            return
        }

        let previousSummary = summaries.first(where: { $0.cascadeId == activeCascadeId })
        let payload = InteractionBuilder.buildPayload(
            step: targetStep,
            decision: decision,
            workspaceUri: selectedWorkspaceUri,
            summaryTrajectoryId: isSubagentTarget ? nil : previousSummary?.trajectoryId
        )
        if payload == nil,
           targetStep.effectiveRequestedInteraction?.isUnrecognizedWireMember == true,
           (hasPairedBackend || isLiveBackendConnected) {
            presentCompatibilityNotice("This approval type uses a newer Antigravity Desktop schema. Approve or deny it directly in Antigravity Desktop, then refresh.")
            return
        }
        lastDispatchedInteraction = payload
        stepLoadErrorText = nil

        if isSubagentTarget {
            let remaining = currentSubagentWaitings.filter { $0.waitingInteractionKey != targetStep.waitingInteractionKey }
            if remaining.isEmpty {
                pendingSubagentWaitingStepsByCascadeId.removeValue(forKey: activeCascadeId)
            } else {
                pendingSubagentWaitingStepsByCascadeId[activeCascadeId] = remaining
            }
            if (decision == .alwaysAllowInTurn || decision == .allowInConversation || decision == .alwaysAllow),
               let pattern = targetStep.requestedInteraction?.permission?.suggestedPersistPattern {
                activeTurnGrants.insert(pattern)
                if decision == .alwaysAllow, let spec = targetStep.requestedInteraction?.permission {
                    let ruleAction = PermissionRuleAction(rawValue: spec.action.lowercased()) ?? .command
                    addPermissionRule(PermissionRuleEntry(list: .allow, action: ruleAction, target: pattern))
                }
            }
            if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
                summaries[sumIdx].pendingWaitingSteps = remaining
                summaries[sumIdx].blockedSubagentCount = remaining.filter(\.isSubagentWaitingStep).count
                if remaining.isEmpty {
                    summaries[sumIdx].status = (decision == .reject) ? .done : .inProgress
                    summaries[sumIdx].statusSubtitle = (decision == .reject)
                        ? "Denied · Awaiting instructions"
                        : "Running · Approved action"
                    summaries[sumIdx].pendingInteractionTitle = nil
                } else {
                    summaries[sumIdx].pendingInteractionTitle = remaining.last.flatMap {
                        WaitingInteractionPreviewFormatter.formatPreview(step: $0)
                    }
                }
                summaries[sumIdx].updatedAt = Date()
            }
        } else if let idx = mainStepIdx {
            switch decision {
            case .reject:
                steps[idx].status = .cancelled
                if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
                    summaries[sumIdx].status = .cancelled
                    summaries[sumIdx].statusSubtitle = "Denied · Awaiting instructions"
                    summaries[sumIdx].pendingInteractionTitle = nil
                }
            case .allowOnce, .allowWithFaceID, .alwaysAllowInTurn, .allowInConversation, .alwaysAllow, .allowWithModifiedCommand, .answerQuestion:
                if (decision == .alwaysAllowInTurn || decision == .allowInConversation || decision == .alwaysAllow),
                   let pattern = targetStep.requestedInteraction?.permission?.suggestedPersistPattern {
                    activeTurnGrants.insert(pattern)
                    if decision == .alwaysAllow, let spec = targetStep.requestedInteraction?.permission {
                        let ruleAction = PermissionRuleAction(rawValue: spec.action.lowercased()) ?? .command
                        addPermissionRule(PermissionRuleEntry(list: .allow, action: ruleAction, target: pattern))
                    }
                }
                steps[idx].status = .done

                // Advance 7-segment task checklist if present
                if let tbIdx = steps.lastIndex(where: { $0.type == .taskBoundary }),
                   var boundary = steps[tbIdx].taskBoundary {
                    boundary.completedCount = min(boundary.totalCount, boundary.completedCount + 1)
                    boundary.taskName = "Task · \(boundary.completedCount) of \(boundary.totalCount) done"
                    for cIdx in boundary.checklist.indices where boundary.checklist[cIdx].status == .waiting {
                        boundary.checklist[cIdx].status = .done
                        boundary.checklist[cIdx].trailingBadge = "p99 4.2ms"
                    }
                    steps[tbIdx].taskBoundary = boundary
                }

                if !hasPairedBackend && !isLiveBackendConnected {
                    let nextStepIndex = (steps.map(\.stepIndex).max() ?? stepIndex) + 1
                    let followUp = CascadeStep(
                        cascadeId: activeCascadeId,
                        stepIndex: nextStepIndex,
                        type: .plannerResponse,
                        status: .done,
                        plannerResponse: PlannerResponsePayload(
                            response: "Face ID verified — executed `\(targetStep.runCommand?.commandLine ?? "approved action")`. Load test sustained 2,000 req/s with 0 drops.",
                            thinking: "Received signed HandleCascadeUserInteraction approval on step \(stepIndex).",
                            thinkingDurationSeconds: 1.4
                        )
                    )
                    steps.append(followUp)

                    if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
                        summaries[sumIdx].status = .done
                        summaries[sumIdx].stepCount = steps.count
                        summaries[sumIdx].currentStepIndex = min(summaries[sumIdx].totalSteps, summaries[sumIdx].currentStepIndex + 1)
                        summaries[sumIdx].statusSubtitle = "Done · Load test passed"
                        summaries[sumIdx].pendingInteractionTitle = nil
                        summaries[sumIdx].updatedAt = Date()
                    }
                } else if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == activeCascadeId }) {
                    summaries[sumIdx].status = .inProgress
                    summaries[sumIdx].statusSubtitle = "Running · Approved action"
                    summaries[sumIdx].pendingInteractionTitle = nil
                    summaries[sumIdx].updatedAt = Date()
                }
            }
            stepsByCascadeId[activeCascadeId] = steps
        }
        presentedSheet = nil

        if let payload, (kmpEngine != nil || rpcClient != nil) {
            let storeRef = projectionStore
            let clientRef = rpcClient
            let engineRef = kmpEngine
            let workspaceUriRef = selectedWorkspaceUri
            let cid = activeCascadeId
            let originUuid = previousSummary?.originInstanceUuid
            let shouldSyncLive = (hasPairedBackend || isLiveBackendConnected)
            let isRejection = (decision == .reject)
            let entry = OutboxEntry(cascadeId: cid, kind: .interactionApproval, messageText: "\(payload.stepIndex)")
            Task { [weak self] in
                await storeRef.enqueueOutbox(entry)
                var interactionError: String? = nil
                var interactionExpiredOnHost = false
                do {
                    if let engineRef {
                        var bridgedStep = targetStep
                        if !isSubagentTarget,
                           (bridgedStep.sourceTrajectoryId?.isEmpty ?? true),
                           let sumTid = previousSummary?.trajectoryId, !sumTid.isEmpty {
                            bridgedStep.sourceTrajectoryId = sumTid
                        }
                        _ = try await engineRef.resolveWaitingInteraction(
                            step: bridgedStep,
                            decision: decision,
                            workspaceUri: workspaceUriRef,
                            instanceUuidOverride: originUuid
                        )
                    } else if let clientRef {
                        try await clientRef.handleCascadeUserInteraction(payload, instanceUuidOverride: originUuid)
                    }
                } catch {
                    if shouldSyncLive {
                        if ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(error) {
                            interactionExpiredOnHost = true
                        } else {
                            interactionError = error.localizedDescription
                        }
                    }
                }
                await storeRef.removeOutboxEntry(id: entry.id)
                guard let self else { return }
                if let interactionError {
                    if isSubagentTarget {
                        var existingSubs = self.pendingSubagentWaitingStepsByCascadeId[cid] ?? []
                        if !existingSubs.contains(where: { $0.waitingInteractionKey == targetStep.waitingInteractionKey }) {
                            existingSubs.append(targetStep)
                            self.pendingSubagentWaitingStepsByCascadeId[cid] = existingSubs
                        }
                    } else if var currentSteps = self.stepsByCascadeId[cid],
                              let rollbackIdx = currentSteps.firstIndex(where: { $0.stepIndex == targetStep.stepIndex }) {
                        currentSteps[rollbackIdx].status = targetStep.status
                        self.stepsByCascadeId[cid] = currentSteps
                    }
                    if let prev = previousSummary,
                       let sumIdx = self.summaries.firstIndex(where: { $0.cascadeId == cid }) {
                        self.summaries[sumIdx].status = prev.status
                        self.summaries[sumIdx].statusSubtitle = prev.statusSubtitle
                        self.summaries[sumIdx].pendingInteractionTitle = prev.pendingInteractionTitle
                        self.summaries[sumIdx].pendingWaitingSteps = prev.pendingWaitingSteps
                        self.summaries[sumIdx].blockedSubagentCount = prev.blockedSubagentCount
                    }
                    self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
                    self.stepLoadErrorText = "Approval failed: \(interactionError)"
                } else if interactionExpiredOnHost {
                    self.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
                    if self.stepLoadErrorText?.hasPrefix("Approval failed:") == true {
                        self.stepLoadErrorText = nil
                    }
                } else if shouldSyncLive && !isRejection {
                    self.optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(6.0)
                }
                if shouldSyncLive && interactionError == nil && !cid.isEmpty {
                    self.syncedStepsMarkerByCascadeId.removeValue(forKey: cid)
                    self.syncStepsForCascade(cid, pollUntilIdle: !isRejection && !interactionExpiredOnHost, forceRefresh: true)
                }
                if interactionError == nil && isRejection && !trimmedFeedback.isEmpty && self.activeCascadeId == cid {
                    self.sendApprovalRejectionFeedback(trimmedFeedback)
                }
            }
        } else if decision == .reject && !trimmedFeedback.isEmpty {
            sendApprovalRejectionFeedback(trimmedFeedback)
        }
    }

    private func sendApprovalRejectionFeedback(_ feedback: String) {
        let savedDraft = composerDraftText
        let savedAttachments = composerAttachments
        let savedWorkflow = composerWorkflowCommand
        composerDraftText = feedback
        composerAttachments = []
        composerWorkflowCommand = nil
        _ = sendCurrentDraft(bypassStreamingQueue: true)
        if !savedDraft.isEmpty {
            composerDraftText = savedDraft
        }
        if !savedAttachments.isEmpty {
            composerAttachments = savedAttachments
        }
        if let savedWorkflow, !savedWorkflow.isEmpty {
            composerWorkflowCommand = savedWorkflow
        }
    }

    // MARK: - Structured Multi-Step Question Actions (`UE10`)

    public func toggleQuestionOption(_ option: String, stepIndex: Int? = nil) {
        let idx = stepIndex ?? activeQuestionStepIndex
        guard questionSteps.indices.contains(idx) else { return }
        if questionSteps[idx].selectedOptions.contains(option) {
            questionSteps[idx].selectedOptions.remove(option)
        } else {
            if !questionSteps[idx].isMultiSelect {
                questionSteps[idx].selectedOptions.removeAll()
            }
            questionSteps[idx].selectedOptions.insert(option)
        }
    }

    public func advanceQuestionStep() {
        guard questionSteps.indices.contains(activeQuestionStepIndex) else { return }
        questionSteps[activeQuestionStepIndex].isCompleted = true
        if activeQuestionStepIndex + 1 < questionSteps.count {
            activeQuestionStepIndex += 1
        } else if let waiting = pendingWaitingStep {
            let combinedOptions = questionSteps.flatMap { Array($0.selectedOptions).sorted() }
            let custom = questionSteps
                .map(\.customWriteIn)
                .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                .joined(separator: "; ")
            resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(
                    selectedOptions: combinedOptions,
                    customWriteIn: custom.isEmpty ? nil : custom
                )
            )
        }
    }

    public func previousQuestionStep() {
        guard activeQuestionStepIndex > 0 else { return }
        activeQuestionStepIndex -= 1
    }

    public func submitFreeformQuestionReply(_ text: String? = nil) {
        let body = (text ?? questionFreeformReplyDraft).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty else { return }
        questionFreeformReplyDraft = ""
        if let waiting = pendingWaitingStep {
            resolveWaitingStep(
                stepIndex: waiting.stepIndex,
                decision: .answerQuestion(selectedOptions: [], customWriteIn: body)
            )
        } else {
            composerDraftText = body
            sendCurrentDraft()
        }
    }


    // MARK: - Conversation Overview, Live GitHub PR Status, Subagents & Background Tasks

    public func resolvedPullRequest(_ pr: GitHubPullRequestInfo) -> GitHubPullRequestInfo {
        if let live = resolvedPullRequestsByKey[pr.canonicalKey], live.state != .unknown {
            return live
        }
        if let fromOverview = conversationOverview.pullRequests.first(where: { $0.canonicalKey == pr.canonicalKey }),
           fromOverview.state != .unknown {
            return fromOverview
        }
        return pr
    }

    public func markPullRequestOpenedExternally(_ pr: GitHubPullRequestInfo) {
        externallyOpenedPullRequestKeys.insert(pr.canonicalKey)
        kmpEngine?.markPullRequestOpenedExternally(pr)
    }

    public func resolveGitHubPullRequests(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool = false
    ) {
        guard !isVerificationMode, !pullRequests.isEmpty else { return }
        let engine = kmpEngine
        Task { [weak self] in
            let resolved: [GitHubPullRequestInfo]
            if let engine {
                let kmpResolved = await engine.resolveGitHubPullRequests(pullRequests, forceRefresh: forceRefresh)
                if !kmpResolved.isEmpty {
                    resolved = kmpResolved
                } else {
                    resolved = await GitHubPullRequestStatusResolver.shared.resolve(pullRequests, forceRefresh: forceRefresh)
                }
            } else {
                resolved = await GitHubPullRequestStatusResolver.shared.resolve(pullRequests, forceRefresh: forceRefresh)
            }
            guard let self else { return }
            self.applyResolvedPullRequests(resolved)
        }
    }

    public func applyResolvedPullRequests(_ resolved: [GitHubPullRequestInfo]) {
        var didChange = false
        for pr in resolved where pr.state != .unknown {
            if resolvedPullRequestsByKey[pr.canonicalKey] != pr {
                resolvedPullRequestsByKey[pr.canonicalKey] = pr
                didChange = true
            }
        }
        guard didChange else { return }
        if !conversationOverview.pullRequests.isEmpty {
            conversationOverview.pullRequests = conversationOverview.pullRequests.map { existing in
                resolvedPullRequestsByKey[existing.canonicalKey] ?? existing
            }
        }
    }

    public func refreshTrackedPullRequestStatuses(forceRefresh: Bool = false) {
        guard !isVerificationMode else { return }
        let openedKeys = externallyOpenedPullRequestKeys
        externallyOpenedPullRequestKeys.removeAll()

        var seen: Set<String> = []
        var tracked: [GitHubPullRequestInfo] = []
        func appendUnique(_ pr: GitHubPullRequestInfo) {
            if seen.insert(pr.canonicalKey).inserted {
                tracked.append(pr)
            }
        }

        for pr in resolvedPullRequestsByKey.values {
            appendUnique(pr)
        }
        for pr in conversationOverview.pullRequests {
            appendUnique(pr)
        }
        for step in activeSteps {
            if let resp = step.plannerResponse?.response {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: resp) {
                    appendUnique(resolvedPullRequest(pr))
                }
            }
        }

        let candidates: [GitHubPullRequestInfo]
        if forceRefresh {
            candidates = tracked
        } else {
            candidates = tracked.filter { pr in
                pr.state == .open || pr.state == .draft || pr.state == .unknown || openedKeys.contains(pr.canonicalKey)
            }
        }
        guard !candidates.isEmpty else { return }

        let shouldForce = forceRefresh || !openedKeys.isEmpty
        Task { [weak self] in
            await GitHubPullRequestStatusResolver.shared.invalidateMutableEntries(extraKeys: openedKeys)
            self?.resolveGitHubPullRequests(candidates, forceRefresh: shouldForce)
        }
    }

    public func refreshConversationOverview() async {
        guard !isVerificationMode else { return }
        let cid = activeCascadeId
        if !cid.isEmpty {
            await loadLiveArtifactsAndDiffs(for: cid)
        }
        let steps = cid.isEmpty ? activeSteps : (stepsByCascadeId[cid] ?? activeSteps)
        let diffs = effectiveLiveTurnDiffs
        let visibleArtifacts = ArtifactSnapshot.mergeUserVisible(remote: activeArtifacts, steps: steps)
        activeArtifacts = visibleArtifacts
        harvestEmbedResources(from: visibleArtifacts)

        var extractedPRs: [GitHubPullRequestInfo] = []
        var seenPrKeys: Set<String> = []
        for step in steps {
            if let resp = step.plannerResponse?.response {
                for pr in AntigravityMarkdownParser.extractGitHubPRLinks(from: resp) where seenPrKeys.insert(pr.canonicalKey).inserted {
                    extractedPRs.append(resolvedPullRequest(pr))
                }
            }
        }

        conversationOverview = ConversationOverviewSnapshot(
            reviewAdditions: diffs.reduce(0) { $0 + max(0, $1.additions) },
            reviewDeletions: diffs.reduce(0) { $0 + max(0, $1.deletions) },
            modifiedFiles: diffs.map(\.filePath),
            subagents: [],
            backgroundTasks: [],
            goals: [],
            artifacts: visibleArtifacts,
            documentLinks: [],
            pullRequests: extractedPRs
        )
        resolveGitHubPullRequests(extractedPRs, forceRefresh: true)
    }

    public func cancelBackgroundTask(_ taskId: String) {
        let previousTask = conversationOverview.backgroundTasks.first(where: { $0.id == taskId })
        if let idx = conversationOverview.backgroundTasks.firstIndex(where: { $0.id == taskId }) {
            conversationOverview.backgroundTasks[idx].status = .cancelled
            conversationOverview.backgroundTasks[idx].canCancel = false
        }
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.cancelBackgroundTask(cascadeId: cid, taskId: taskId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousTask,
                   let idx = self.conversationOverview.backgroundTasks.firstIndex(where: { $0.id == taskId }) {
                    self.conversationOverview.backgroundTasks[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    fallbackActionLabel: "Cancelling background task"
                )
            }
        }
    }

    public func stopSubagent(_ subagentId: String) {
        let previousSubagent = conversationOverview.subagents.first(where: { $0.subagentId == subagentId })
        if let idx = conversationOverview.subagents.firstIndex(where: { $0.subagentId == subagentId }) {
            conversationOverview.subagents[idx].status = .cancelled
        }
        let cid = activeCascadeId
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard let clientRef = rpcClient else { return }
        Task { [weak self] in
            do {
                try await clientRef.stopSubagent(cascadeId: cid, subagentId: subagentId)
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let prev = previousSubagent,
                   let idx = self.conversationOverview.subagents.firstIndex(where: { $0.subagentId == subagentId }) {
                    self.conversationOverview.subagents[idx] = prev
                }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .backgroundTaskControl,
                    fallbackActionLabel: "Stopping subagent"
                )
            }
        }
    }

    // MARK: - Multi-Turn /btw Side Questions

    public func openSideQuestion(initialPrompt: String? = nil) {
        if sideQuestionThread.parentCascadeId != activeCascadeId {
            sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
        }
        presentedSheet = .sideQuestion
        if let initialPrompt, !initialPrompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            sendSideQuestion(initialPrompt)
        }
    }

    public func sendSideQuestion(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if sideQuestionThread.parentCascadeId != activeCascadeId {
            sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
        }
        sideQuestionThread.messages.append(SideQuestionMessage(isUser: true, text: trimmed))
        sideQuestionThread.isStreaming = true

        let cid = activeCascadeId
        let threadId = sideQuestionThread.threadId
        let clientRef = rpcClient
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)

        Task { [weak self] in
            let reply: SideQuestionMessage
            if isLive, let clientRef, !cid.isEmpty {
                do {
                    reply = try await clientRef.sendSideQuestion(cascadeId: cid, question: trimmed, threadId: threadId)
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    if let self {
                        await self.handleLiveCapabilityWriteError(
                            error,
                            capability: .sideQuestion,
                            fallbackActionLabel: "/btw side question"
                        )
                        let honestText = self.compatibilityNoticeText
                            ?? self.activeHostCapabilities.userFacingUnsupportedMessage(for: .sideQuestion)
                        reply = SideQuestionMessage(isUser: false, text: "⚠️ \(honestText)")
                    } else {
                        reply = SideQuestionMessage(isUser: false, text: "⚠️ Side question failed: \(error.localizedDescription)")
                    }
                }
            } else {
                reply = SideQuestionMessage(
                    isUser: false,
                    text: "Read-only side analysis (does not mutate main context): `\(trimmed)` — checked current branch `\(self?.activeSummary?.branchName ?? "main")` and \(self?.activeSteps.count ?? 0) conversation steps."
                )
            }
            self?.sideQuestionThread.messages.append(reply)
            self?.sideQuestionThread.isStreaming = false
        }
    }

    public func insertSideQuestionAnswerIntoMain() {
        guard let answer = sideQuestionThread.latestAssistantAnswer, !answer.isEmpty else { return }
        let prefix = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "" : "\n\n"
        composerDraftText += "\(prefix)From /btw side note:\n> \(answer)"
        presentedSheet = nil
    }

    public func resetSideQuestionThread() {
        sideQuestionThread = SideQuestionThread(parentCascadeId: activeCascadeId)
    }

    // MARK: - Message Queueing, Mid-Turn Steer, Conversation Navigator & Revert to Step

    public func enqueueFollowUpMessage(_ text: String, attachments: [ComposerAttachmentChip] = []) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || !attachments.isEmpty else { return }
        queuedMessages.append(
            QueuedMessageItem(cascadeId: activeCascadeId, text: trimmed, attachments: attachments)
        )
        notifyUserTaskDispatched()
    }

    /// Immediately dispatches the current composer draft using step-boundary steering
    /// (`MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION`), bypassing the client-side streaming queue.
    public func steerCurrentDraft() {
        sendCurrentDraft(bypassStreamingQueue: true, deliveryStrategyOverride: .nextInvocation)
    }

    /// Explicitly queues the current composer draft to run after the active turn finishes,
    /// even when the user's default mid-turn preference is Steer.
    public func queueCurrentDraft() {
        sendCurrentDraft(bypassStreamingQueue: false, deliveryStrategyOverride: .whenIdle)
    }

    public func updateQueuedMessage(id: String, newText: String) {
        if let idx = queuedMessages.firstIndex(where: { $0.id == id }) {
            queuedMessages[idx].text = newText
        }
    }

    public func removeQueuedMessage(id: String) {
        queuedMessages.removeAll { $0.id == id }
    }

    /// Moves a queued follow-up back into the composer for editing when the composer is empty
    /// (or appends on a new line if the user already has draft text, never silently discarding input).
    public func restoreQueuedMessageToComposer(id: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let item = queuedMessages.remove(at: idx)
        let existingTrimmed = composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if existingTrimmed.isEmpty {
            composerDraftText = item.text
        } else if !item.text.isEmpty {
            composerDraftText = "\(composerDraftText)\n\(item.text)"
        }
        for att in item.attachments where !composerAttachments.contains(where: { $0.id == att.id }) {
            composerAttachments.append(att)
        }
    }

    /// Promotes a specific queued follow-up out of the local queue and dispatches it right away:
    /// uses `MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION` (Steer) if the conversation is streaming,
    /// or standard immediate delivery if the conversation is already idle.
    /// Preserves any in-progress draft currently typed in the composer.
    public func steerOrSendQueuedMessage(id: String) {
        guard let idx = queuedMessages.firstIndex(where: { $0.id == id }) else { return }
        let next = queuedMessages.remove(at: idx)
        let targetCid = next.cascadeId.isEmpty ? activeCascadeId : next.cascadeId
        let stepsCountBefore = (stepsByCascadeId[targetCid] ?? []).count
        let preservedDraft = composerDraftText
        let preservedAttachments = composerAttachments
        let preservedWorkflow = composerWorkflowCommand
        let strategy: MessageDeliveryStrategy = isCascadeStreaming ? .nextInvocation : .unspecified
        withSuppressedDraftPersistence {
            composerWorkflowCommand = nil
            composerDraftText = next.text
            composerAttachments = next.attachments
            sendCurrentDraft(
                bypassStreamingQueue: true,
                skipUpgradeWait: true,
                deliveryStrategyOverride: strategy
            )
            composerDraftText = preservedDraft
            composerAttachments = preservedAttachments
            composerWorkflowCommand = preservedWorkflow
        }
        let stepsCountAfter = (stepsByCascadeId[targetCid] ?? []).count
        if stepsCountAfter <= stepsCountBefore && !queuedMessages.contains(where: { $0.id == next.id }) {
            queuedMessages.insert(next, at: min(idx, queuedMessages.count))
        }
    }

    internal func deferOptimisticMessageToFollowUpQueue(
        cascadeId: String,
        stepIndex: Int,
        message: String,
        attachments: [ComposerAttachmentChip],
        storeRef: LocalProjectionStore
    ) async {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalizedPrompt = Self.normalizeOptimisticPrompt(message)
        if var existingPending = pendingOptimisticTurnsByCascadeId[cascadeId] {
            existingPending.removeAll {
                $0.step.stepIndex == stepIndex || $0.normalizedPrompt == normalizedPrompt
            }
            if existingPending.isEmpty {
                pendingOptimisticTurnsByCascadeId.removeValue(forKey: cascadeId)
            } else {
                pendingOptimisticTurnsByCascadeId[cascadeId] = existingPending
            }
        }
        if var existingSteps = stepsByCascadeId[cascadeId],
           let removeIdx = existingSteps.lastIndex(where: {
               $0.type == .userInput && ($0.stepIndex == stepIndex || $0.userInput == message)
           }) {
            existingSteps.remove(at: removeIdx)
            stepsByCascadeId[cascadeId] = existingSteps
            await storeRef.saveProjectedSteps(existingSteps, for: cascadeId)
        }
        lastFailedSendByCascadeId.removeValue(forKey: cascadeId)
        retryingOutboxByCascadeId.removeValue(forKey: cascadeId)
        if activeCascadeId == cascadeId {
            stepLoadErrorText = nil
        }
        await storeRef.removeFailedSend(cascadeId: cascadeId)
        let swiftCount = await storeRef.loadPendingOutbox().count
        pendingOutboxCount = max(swiftCount, kmpPendingOutboxCount)

        optimisticActiveUntilByCascadeId[cascadeId] = Date().addingTimeInterval(15)
        if let sumIdx = summaries.firstIndex(where: { $0.cascadeId == cascadeId }) {
            summaries[sumIdx].status = .inProgress
            summaries[sumIdx].statusSubtitle = "Running..."
            summaries[sumIdx].updatedAt = Date()
        }
        if !trimmed.isEmpty || !attachments.isEmpty {
            let alreadyQueuedAtTail = queuedMessages
                .filter { $0.cascadeId == cascadeId }
                .last
                .map {
                    $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == trimmed
                        && $0.attachments == attachments
                } ?? false
            if !alreadyQueuedAtTail {
                queuedMessages.append(
                    QueuedMessageItem(cascadeId: cascadeId, text: trimmed, attachments: attachments)
                )
                notifyUserTaskDispatched()
            }
        }
        syncedStepsMarkerByCascadeId.removeValue(forKey: cascadeId)
        syncStepsForCascade(cascadeId, pollUntilIdle: true, forceRefresh: true)
    }

    public func flushNextQueuedMessageIfIdle() {
        guard !activeCascadeId.isEmpty,
              !isCascadeStreaming,
              pendingWaitingStep == nil,
              activeSummary?.status != .waiting,
              activeSummary?.status != .blocked,
              !isNetworkingSuspended,
              isDeviceNetworkReachable,
              (!hasPairedBackend || isSummaryHostOnline(activeSummary)),
              let idx = queuedMessages.firstIndex(where: { $0.cascadeId == activeCascadeId }) else {
            return
        }
        let next = queuedMessages.remove(at: idx)
        let preservedDraft = composerDraftText
        let preservedAttachments = composerAttachments
        let preservedWorkflow = composerWorkflowCommand
        withSuppressedDraftPersistence {
            composerWorkflowCommand = nil
            composerDraftText = next.text
            composerAttachments = next.attachments
            sendCurrentDraft(bypassStreamingQueue: true, skipUpgradeWait: true)
            composerDraftText = preservedDraft
            composerAttachments = preservedAttachments
            composerWorkflowCommand = preservedWorkflow
        }
    }

    public var conversationTurns: [ConversationTurnSummary] {
        var turnNumber = 0
        return activeSteps.compactMap { step in
            guard step.type == .userInput, let text = step.userInput, !text.isEmpty else { return nil }
            turnNumber += 1
            return ConversationTurnSummary(
                turnNumber: turnNumber,
                stepIndex: step.stepIndex,
                promptPreview: String(text.prefix(72)),
                timestamp: step.createdAt
            )
        }
    }

    /// Fetches the affected-file preview for undoing a user message at `userStepIndex`
    /// (rewinding the trajectory to `userStepIndex - 1`, matching Antigravity Browser).
    public func fetchRevertPreview(forUserStepIndex userStepIndex: Int) async -> RevertPreviewResult {
        let cid = activeCascadeId
        let cachedSteps = stepsByCascadeId[cid] ?? []
        let targetStepIndex = userStepIndex - 1
        let summary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        guard isLive, let clientRef = rpcClient else {
            return RevertPreviewResult(
                files: RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: targetStepIndex),
                supportsConversationOnly: true,
                isDerivedLocally: true
            )
        }
        return await clientRef.getRevertPreview(
            cascadeId: cid,
            stepIndex: targetStepIndex,
            cachedSteps: cachedSteps,
            isCloud: isCloud,
            instanceUuidOverride: originUuid
        )
    }

    /// Undoes a delivered user message (`stepIndex - 1`), restores its prompt text into the composer
    /// for edit-and-resend, and rolls back cleanly if the host rejects the revert RPC.
    public func revertUserMessage(
        _ step: CascadeStep,
        conversationOnly: Bool = false
    ) {
        let targetStepIndex = step.stepIndex - 1
        let restoredText = step.userInput
        revertConversationToStep(
            targetStepIndex,
            conversationOnly: conversationOnly,
            restoredDraftText: restoredText
        )
    }

    public func revertConversationToStep(
        _ stepIndex: Int,
        conversationOnly: Bool = false,
        restoredDraftText: String? = nil
    ) {
        guard let previousSteps = stepsByCascadeId[activeCascadeId] else { return }
        let cid = activeCascadeId
        let previousPending = pendingOptimisticTurnsByCascadeId.removeValue(forKey: cid)
        let previousConfirmed = confirmedServerStepsByCascadeId[cid]
        let previousFeedback = stepFeedbackByStepId
        let previousDraft = composerDraftText
        let summaryIdx = summaries.firstIndex(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let summary = summaryIdx.map { summaries[$0] }
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let previousSummaryStatus = summary?.status
        let shouldMarkIdle = previousSummaryStatus == .inProgress || previousSummaryStatus == .pending

        syncedStepsMarkerByCascadeId.removeValue(forKey: cid)
        let removedStepIds = Set(previousSteps.filter { $0.stepIndex > stepIndex }.map(\.id))
        for removedId in removedStepIds {
            stepFeedbackByStepId.removeValue(forKey: removedId)
        }
        var steps = previousSteps
        steps.removeAll { $0.stepIndex > stepIndex }
        stepsByCascadeId[cid] = steps
        if let previousConfirmed {
            confirmedServerStepsByCascadeId[cid] = previousConfirmed.filter { $0.stepIndex <= stepIndex }
        }
        if let restoredDraftText {
            composerDraftText = restoredDraftText
        }
        if shouldMarkIdle, let idx = summaryIdx, summaries.indices.contains(idx) {
            summaries[idx].status = .done
        }

        let clientRef = rpcClient
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        Task { [weak self] in
            await storeRef.saveProjectedSteps(steps, for: cid)
            guard let clientRef else { return }
            do {
                try await clientRef.revertConversationToStep(
                    cascadeId: cid,
                    stepIndex: stepIndex,
                    conversationOnly: conversationOnly,
                    isCloud: isCloud,
                    instanceUuidOverride: originUuid
                )
                await self?.refreshHostCapabilitiesFromClient()
            } catch {
                guard let self, isLive else { return }
                if let previousPending, !previousPending.isEmpty {
                    self.pendingOptimisticTurnsByCascadeId[cid] = previousPending
                }
                if let previousConfirmed {
                    self.confirmedServerStepsByCascadeId[cid] = previousConfirmed
                }
                self.stepFeedbackByStepId = previousFeedback
                self.stepsByCascadeId[cid] = previousSteps
                if let restoredDraftText, self.composerDraftText == restoredDraftText {
                    self.composerDraftText = previousDraft
                }
                if shouldMarkIdle,
                   let prevStatus = previousSummaryStatus,
                   let idx = self.summaries.firstIndex(where: {
                       $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
                   }) {
                    self.summaries[idx].status = prevStatus
                }
                await storeRef.saveProjectedSteps(previousSteps, for: cid)
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .revertToStep,
                    fallbackActionLabel: "Reverting conversation"
                )
            }
        }
    }

    /// Forks the active conversation from `step` into a new independent conversation
    /// (`LanguageServerService/ForkConversation` on Desktop/Relay or
    /// `JetskiRemoteAgentProxyService/ForkConversation` on Cloud Direct), matching Antigravity
    /// Browser 2.38.0 (`Yhd`).
    ///
    /// On success, pre-seeds the forked prefix steps and summary stub immediately, switches
    /// the active conversation to `result.newCascadeId`, surfaces any non-empty `warnings`, and
    /// triggers a background summary refresh.
    public func forkConversation(
        fromStep step: CascadeStep,
        target: ForkConversationTarget = .currentWorkspace
    ) {
        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        let trimmedCid = cid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCid.isEmpty, !isForkingConversation else { return }

        let forkStepIndex = step.stepIndex
        let summary = summaries.first(where: {
            $0.cascadeId == trimmedCid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, trimmedCid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: trimmedCid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let sourceWorkspaceUris: [String] = {
            guard let uri = summary?.workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty else {
                return []
            }
            return [uri]
        }()

        isForkingConversation = true
        forkProgressTarget = target
        forkWarningBannerText = nil
        stepLoadErrorText = nil

        let engineRef = kmpEngine
        let clientRef = rpcClient
        let storeRef = projectionStore
        let isLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let sourceStepsSnapshot = stepsByCascadeId[trimmedCid] ?? []

        Task { [weak self] in
            defer {
                if let self {
                    self.isForkingConversation = false
                    self.forkProgressTarget = nil
                }
            }
            do {
                let result: ForkConversationResult?
                if !isLive {
                    result = ForkConversationResult(
                        newCascadeId: "cas-fork-\(Int(Date().timeIntervalSince1970 * 1000))",
                        newWorkspaceUri: sourceWorkspaceUris.first ?? "",
                        newWorkspaceName: summary?.projectSlug ?? "",
                        forkedAtStepIndex: max(0, forkStepIndex)
                    )
                } else if let engineRef {
                    result = try await engineRef.forkConversation(
                        cascadeId: trimmedCid,
                        forkAtStepIndex: forkStepIndex,
                        target: target,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } else if let clientRef {
                    result = try await clientRef.forkConversation(
                        sourceCascadeId: trimmedCid,
                        forkAtStepIndex: forkStepIndex,
                        target: target,
                        sourceWorkspaceUris: sourceWorkspaceUris,
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } else {
                    throw AntigravityRPCError.httpError(statusCode: 503, body: "No active backend connection.")
                }

                guard let self else { return }
                await self.refreshHostCapabilitiesFromClient()
                guard let forkResult = result else { return }
                let newId = forkResult.newCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !newId.isEmpty else {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "The server returned no conversation to fork into."
                    )
                }

                let effectiveStepIdx = forkResult.forkedAtStepIndex >= 0 ? forkResult.forkedAtStepIndex : forkStepIndex
                let seededSteps: [CascadeStep] = sourceStepsSnapshot
                    .filter { (effectiveStepIdx < 0 || $0.stepIndex <= effectiveStepIdx) && !$0.isQueuedInOutbox }
                    .map { s in
                        var copy = s
                        copy.cascadeId = newId
                        return copy
                    }
                if !seededSteps.isEmpty {
                    self.stepsByCascadeId[newId] = seededSteps
                    await storeRef.saveProjectedSteps(seededSteps, for: newId)
                }

                let resolvedWorkspaceUri = forkResult.newWorkspaceUri.isEmpty
                    ? (summary?.workspaceUri ?? "")
                    : forkResult.newWorkspaceUri
                let resolvedProjectSlug: String = {
                    if !forkResult.newWorkspaceName.isEmpty { return forkResult.newWorkspaceName }
                    if let slug = summary?.projectSlug, !slug.isEmpty { return slug }
                    let last = resolvedWorkspaceUri.split(separator: "/").last.map(String.init) ?? ""
                    return last.isEmpty ? "Workspace" : last
                }()
                let baseTitle = (summary?.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
                    ? (summary?.title ?? "Forked Conversation")
                    : "Forked Conversation"
                let now = Date()
                if !self.summaries.contains(where: {
                    $0.cascadeId == newId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, newId)
                }) {
                    let stub = CascadeSummary(
                        cascadeId: newId,
                        title: baseTitle,
                        projectSlug: resolvedProjectSlug,
                        workspaceUri: resolvedWorkspaceUri,
                        branchName: summary?.branchName ?? "main",
                        status: .done,
                        stepCount: max(1, (effectiveStepIdx >= 0 ? effectiveStepIdx + 1 : seededSteps.count)),
                        updatedAt: now,
                        relativeTimeLabel: "now",
                        statusSubtitle: "Forked conversation",
                        isUnread: false,
                        modelLabel: summary?.modelLabel ?? self.selectedModelConfig.displayName,
                        isCloud: isCloud,
                        cloudProjectId: isCloud
                            ? (forkResult.newProjectId.isEmpty ? summary?.cloudProjectId : forkResult.newProjectId)
                            : summary?.cloudProjectId,
                        localProjectId: !isCloud
                            ? (forkResult.newProjectId.isEmpty ? summary?.localProjectId : forkResult.newProjectId)
                            : summary?.localProjectId,
                        originInstanceUuid: originUuid,
                        originHostName: summary?.originHostName,
                        lastUserViewTime: now,
                        permissionPreset: summary?.permissionPreset
                    )
                    self.summaries.insert(stub, at: 0)
                }

                if !forkResult.warnings.isEmpty {
                    self.forkWarningBannerText = forkResult.warnings.joined(separator: "\n")
                }

                self.selectCascade(newId, prioritizeLatestRefresh: true)

                if isLive {
                    Task { [weak self] in
                        await self?.refreshWorkspacesAndSummaries(forceFullSync: false)
                    }
                }
            } catch {
                guard let self else { return }
                await self.handleLiveCapabilityWriteError(
                    error,
                    capability: .forkConversation,
                    fallbackActionLabel: "Forking conversation"
                )
            }
        }
    }

    /// Toggles thumbs-up / thumbs-down feedback on a completed assistant response step
    /// (`nil -> kind`, `kind -> nil`, or `other -> kind`), matching Antigravity Browser's
    /// `useTurnFeedback` hook. Dispatches best-effort `RecordAnalyticsEvent` on live Desktop hosts.
    @discardableResult
    public func toggleStepFeedback(
        for step: CascadeStep,
        kind: MessageFeedbackKind
    ) -> MessageFeedbackKind? {
        let stepId = step.id
        let resulting: MessageFeedbackKind?
        if stepFeedbackByStepId[stepId] == kind {
            stepFeedbackByStepId.removeValue(forKey: stepId)
            resulting = nil
        } else {
            stepFeedbackByStepId[stepId] = kind
            resulting = kind
        }
        timelineInteractionRevision &+= 1

        let cid = step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId
        let stepIndex = step.stepIndex
        let summary = summaries.first(where: {
            $0.cascadeId == cid || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, cid)
        })
        let isCloud = resolveEffectiveCloudRuntime(for: cid, summary: summary)
        let originUuid = summary?.originInstanceUuid
        let modelName = step.recordedModelId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? (step.recordedModelId ?? "")
            : selectedModelConfig.modelId
        let shouldDispatchLive = !isVerificationMode && (hasPairedBackend || isLiveBackendConnected)
        let engineRef = kmpEngine
        let clientRef = rpcClient

        guard shouldDispatchLive else {
            return resulting
        }

        Task { [weak self] in
            if let engineRef {
                do {
                    try await engineRef.submitStepFeedback(
                        cascadeId: cid,
                        stepIndex: stepIndex,
                        feedback: resulting,
                        modelName: modelName,
                        executionId: "",
                        isCloud: isCloud,
                        instanceUuidOverride: originUuid
                    )
                } catch {
                    // Best-effort telemetry; matches Antigravity Browser `fireEvent`.
                }
            } else if let rating = resulting, !isCloud, let clientRef {
                do {
                    try await clientRef.recordResponseFeedback(
                        cascadeId: cid,
                        stepIndex: stepIndex,
                        feedback: rating,
                        modelName: modelName,
                        executionId: "",
                        instanceUuidOverride: originUuid
                    )
                    await self?.refreshHostCapabilitiesFromClient()
                } catch {
                    // Non-fatal best-effort analytics telemetry; per-host 404/501 negative caching
                    // is automatically recorded inside `callUnaryJSON`.
                    await self?.refreshHostCapabilitiesFromClient()
                }
            }
        }
        return resulting
    }


    // MARK: - Live Structured Question Hydration (`UE10`)

    public func syncActiveLiveQuestionFromSteps(stepIndex: Int? = nil) {
        guard !isVerificationMode else { return }
        guard let waiting = waitingStep(at: stepIndex),
              let ask = waiting.effectiveRequestedInteraction?.askQuestion else {
            return
        }
        let stepId = "live-q-\(waiting.stepIndex)"
        if questionSteps.first?.id != stepId {
            questionSteps = [
                StructuredQuestionStepItem(
                    id: stepId,
                    stepNumber: 1,
                    shortTabTitle: "Question",
                    questionTitle: ask.question,
                    options: ask.options,
                    selectedOptions: [],
                    customWriteIn: "",
                    isCompleted: false,
                    isMultiSelect: ask.isMultiSelect
                )
            ]
            activeQuestionStepIndex = 0
        }
    }

}
