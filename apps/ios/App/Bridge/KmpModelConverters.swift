import Foundation
import AntigravityData
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared

/// Lossless bidirectional converters between SKIE-bridged `AntigravityShared` (KMP) models
/// and `AntigravityData` (Swift 6 UI/ViewModel) models.
enum KmpModelConverters {

    // MARK: - Error Mapping (KMP -> Swift)

    static func mapKmpError(_ error: Error) -> Error {
        let nsErr = error as NSError
        if let kotlinThrowable = nsErr.userInfo["KotlinException"] as? KotlinThrowable {
            let tag = KmpBridgeHelpers.shared.errorKindTag(throwable: kotlinThrowable)
            let detail = KmpBridgeHelpers.shared.errorDetailMessage(throwable: kotlinThrowable)
            let msg = detail.isEmpty ? (kotlinThrowable.message ?? nsErr.localizedDescription) : detail
            if tag == "unauthorized" {
                return AntigravityData.AntigravityRPCError.unauthorized(msg)
            }
            if tag == "invalidEndpoint" {
                return AntigravityData.AntigravityRPCError.invalidEndpoint
            }
            if tag.hasPrefix("http:") {
                let code = Int(tag.dropFirst("http:".count)) ?? 500
                let cleanBody = ProtocolCompatibilityEngine.stripRedundantHttpPrefix(from: msg, statusCode: code)
                return AntigravityData.AntigravityRPCError.httpError(statusCode: code, body: cleanBody)
            }
            if tag == "decoding" {
                return AntigravityData.AntigravityRPCError.decodingError(msg)
            }
            if tag == "interactionRejected" {
                return AntigravityData.AntigravityRPCError.interactionRejected
            }
        }
        return error
    }

    // MARK: - Credentials

    static func toSwiftCredentials(
        _ creds: AntigravityShared.SavedBackendCredentials
    ) -> AntigravityData.SavedBackendCredentials {
        let isRelay = KmpBridgeHelpers.shared.isCloudRelayChannel(channel: creds.channel)
        return AntigravityData.SavedBackendCredentials(
            endpointURLString: creds.endpointUrlString,
            channel: isRelay ? .cloudRelay : .directHost,
            hostname: creds.hostname,
            csrfToken: creds.csrfToken,
            sessionCookie: creds.sessionCookie,
            authUser: creds.authUser,
            resolvedInstanceUuid: creds.resolvedInstanceUuid,
            relayApiKey: creds.relayApiKey,
            certFingerprintSHA256: creds.certFingerprintSha256,
            pairedAt: creds.pairedAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(creds.pairedAtEpochMs) / 1000.0)
                : Date()
        )
    }

    static func toKmpCredentials(
        _ creds: AntigravityData.SavedBackendCredentials
    ) -> AntigravityShared.SavedBackendCredentials {
        KmpBridgeHelpers.shared.makeSavedCredentials(
            endpointUrlString: creds.endpointURLString,
            isCloudRelay: creds.channel == .cloudRelay,
            hostname: creds.hostname,
            csrfToken: creds.csrfToken,
            sessionCookie: creds.sessionCookie,
            authUser: creds.authUser,
            resolvedInstanceUuid: creds.resolvedInstanceUuid,
            relayApiKey: creds.relayApiKey,
            certFingerprintSha256: creds.certFingerprintSHA256,
            pairedAtEpochMs: Int64(creds.pairedAt.timeIntervalSince1970 * 1000.0)
        )
    }

    // MARK: - Relay & Workspace & Project (KMP -> Swift)

    static func toSwiftRelayInstance(_ kmp: AntigravityShared.RelayInstanceInfo) -> AntigravityData.RelayInstanceInfo {
        AntigravityData.RelayInstanceInfo(
            uuid: kmp.uuid,
            name: kmp.name,
            version: kmp.version,
            supportsChunking: kmp.supportsChunking,
            status: AntigravityData.RelayInstanceStatus(rawStatusCode: Int(kmp.status.rawCode)),
            updatedAt: kmp.updatedAtEpochMs.map { Date(timeIntervalSince1970: Double($0.int64Value) / 1000.0) }
        )
    }

    static func toKmpRelayInstance(_ swift: AntigravityData.RelayInstanceInfo) -> AntigravityShared.RelayInstanceInfo {
        KmpBridgeHelpers.shared.makeRelayInstanceInfo(
            uuid: swift.uuid,
            name: swift.name,
            version: swift.version,
            supportsChunking: swift.supportsChunking,
            statusRawCode: Int32(swift.status.rawValue),
            updatedAtEpochMs: swift.updatedAt.map { KotlinLong(value: Int64($0.timeIntervalSince1970 * 1000.0)) }
        )
    }

    static func toSwiftWorkspace(_ kmp: AntigravityShared.WorkspaceInfo) -> AntigravityData.WorkspaceInfo {
        AntigravityData.WorkspaceInfo(
            workspaceUri: kmp.workspaceUri,
            displayName: kmp.displayName,
            activeBranch: kmp.activeBranch,
            worktrees: kmp.worktrees,
            activeCascadeCount: Int(kmp.activeCascadeCount),
            indexedFiles: kmp.indexedFiles,
            isCloud: kmp.isCloud,
            localProjectId: kmp.localProjectId,
            originInstanceUuid: kmp.originInstanceUuid,
            originHostName: kmp.originHostName
        )
    }

    static func toSwiftProject(_ kmp: AntigravityShared.ProjectWorkspace) -> AntigravityData.ProjectWorkspace {
        let isCloud = KmpBridgeHelpers.shared.isCloudProjectRuntime(runtime: kmp.runtime)
        return AntigravityData.ProjectWorkspace(
            id: kmp.id,
            name: kmp.name,
            pathDisplay: kmp.pathDisplay,
            workspaceUri: kmp.workspaceUri,
            runtime: isCloud ? .cloud : .macBookPro,
            hostName: kmp.hostName,
            activeBranch: kmp.activeBranch,
            worktrees: kmp.worktrees,
            isExpandedInHome: kmp.isExpandedInHome,
            rulesAndSkillsCount: Int(kmp.rulesAndSkillsCount),
            cloudProjectId: kmp.cloudProjectId,
            localProjectId: kmp.localProjectId,
            originInstanceUuid: kmp.originInstanceUuid
        )
    }

    static func toSwiftPermissionSettingsSnapshot(
        _ kmp: AntigravityShared.SyncedPermissionSettingsSnapshot
    ) -> AntigravityData.SyncedPermissionSettingsSnapshot {
        AntigravityData.SyncedPermissionSettingsSnapshot(
            localPreset: kmp.localPreset.flatMap { AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue) },
            remotePreset: kmp.remotePreset.flatMap { AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue) },
            localSyncedFromHost: kmp.localSyncedFromHost,
            remoteSyncedFromHost: kmp.remoteSyncedFromHost,
            hostInstanceId: kmp.hostInstanceId,
            hostName: kmp.hostName
        )
    }

    static func toSwiftSummary(_ kmp: AntigravityShared.CascadeSummary) -> AntigravityData.CascadeSummary {
        let status = AntigravityData.CortexStepStatus(rawValue: Int(kmp.status.rawValue)) ?? .unspecified
        let updatedDate = kmp.updatedAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.updatedAtEpochMs) / 1000.0)
            : Date()
        let lastViewed = kmp.lastUserViewTimeEpochMs.map {
            Date(timeIntervalSince1970: Double($0.int64Value) / 1000.0)
        }
        return AntigravityData.CascadeSummary(
            cascadeId: kmp.cascadeId,
            title: kmp.title,
            projectSlug: kmp.projectSlug,
            workspaceUri: kmp.workspaceUri,
            branchName: kmp.branchName,
            status: status,
            stepCount: Int(kmp.stepCount),
            currentStepIndex: Int(kmp.currentStepIndex),
            totalSteps: Int(kmp.totalSteps),
            updatedAt: updatedDate,
            relativeTimeLabel: kmp.relativeTimeLabel,
            statusSubtitle: kmp.statusSubtitle,
            isPinned: kmp.isPinned,
            isArchived: kmp.isArchived,
            isUnread: kmp.isUnread,
            modelLabel: kmp.modelLabel,
            pendingInteractionTitle: kmp.pendingInteractionTitle,
            lastMessagePreview: kmp.lastMessagePreview,
            totalAdditions: Int(kmp.totalAdditions),
            totalDeletions: Int(kmp.totalDeletions),
            isCloud: kmp.isCloud,
            cloudProjectId: kmp.cloudProjectId,
            localProjectId: kmp.localProjectId,
            originInstanceUuid: kmp.originInstanceUuid,
            originHostName: kmp.originHostName,
            lastUserViewTime: lastViewed,
            permissionPreset: kmp.permissionPreset.flatMap {
                AntigravityData.AgentPermissionPreset(rawValue: $0.rawValue)
            },
            hasResolvedTitle: kmp.hasResolvedTitle,
            trajectoryId: kmp.trajectoryId,
            pendingWaitingSteps: kmp.pendingWaitingSteps.map(toSwiftStep),
            blockedSubagentCount: Int(kmp.blockedSubagentCount),
            hasAuthoritativeAnnotations: kmp.hasAuthoritativeAnnotations
        )
    }

    static func toSwiftHandshake(
        _ kmp: AntigravityShared.BackendHandshakeResult
    ) -> AntigravityData.BackendHandshakeResult {
        AntigravityData.BackendHandshakeResult(
            latencyMs: Int(kmp.latencyMs),
            workspaces: kmp.workspaces.map(toSwiftWorkspace),
            summaries: kmp.summaries.map(toSwiftSummary),
            cloudProjects: kmp.cloudProjects.map(toSwiftProject),
            serverVersion: kmp.serverVersion,
            resolvedHostname: kmp.resolvedHostname,
            resolvedInstanceUuid: kmp.resolvedInstanceUuid,
            resolvedAuthUser: kmp.resolvedAuthUser,
            resolvedRelayApiKey: kmp.resolvedRelayApiKey,
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            isSelectedHostOnline: kmp.isSelectedHostOnline,
            isCloudReachable: kmp.isCloudReachable,
            succeededInstanceUuids: Array(kmp.succeededInstanceUuids).sorted(),
            initialSyncCompleted: kmp.initialSyncCompleted,
            hasMoreCloudPages: kmp.hasMoreCloudPages,
            authoritativeSummaryInstanceUuids: kmp.authoritativeSummaryInstanceUuids.map { Array($0).sorted() },
            cloudSummariesSucceeded: kmp.cloudSummariesSucceeded?.boolValue,
            authoritativeWorkspaceInstanceUuids: kmp.authoritativeWorkspaceInstanceUuids.map { Array($0).sorted() }
        )
    }

    static func toSwiftProbeResult(
        _ kmp: AntigravityShared.HostReachabilityProbeResult
    ) -> AntigravityData.HostReachabilityProbeResult {
        AntigravityData.HostReachabilityProbeResult(
            latencyMs: Int(kmp.latencyMs),
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            activeRelayInstance: kmp.activeRelayInstance.map(toSwiftRelayInstance),
            relayTopologyChanged: kmp.relayTopologyChanged,
            relayMetadataChanged: kmp.relayMetadataChanged,
            isSelectedHostOnline: kmp.isSelectedHostOnline,
            isCloudReachable: kmp.isCloudReachable
        )
    }

    static func toSwiftFederatedSync(
        _ kmp: AntigravityShared.FederatedWorkspaceSyncResult
    ) -> AntigravityData.KmpFederatedSyncResult {
        AntigravityData.KmpFederatedSyncResult(
            workspaces: kmp.workspaces.map(toSwiftWorkspace),
            summaries: kmp.summaries.map(toSwiftSummary),
            cloudProjects: kmp.cloudProjects.map(toSwiftProject),
            cloudWarmingUp: kmp.cloudWarmingUp,
            availableRelayInstances: kmp.availableRelayInstances.map(toSwiftRelayInstance),
            succeededInstanceUuids: kmp.succeededInstanceUuids,
            cloudSucceeded: kmp.cloudSucceeded,
            latencyMs: Int(kmp.latencyMs),
            hasMoreCloudPages: kmp.hasMoreCloudPages,
            authoritativeSummaryInstanceUuids: kmp.authoritativeSummaryInstanceUuids,
            authoritativeWorkspaceInstanceUuids: kmp.authoritativeWorkspaceInstanceUuids
        )
    }

    // MARK: - CascadeStep & RequestedInteraction (KMP -> Swift)

    static func toSwiftStep(_ kmp: AntigravityShared.CascadeStep) -> AntigravityData.CascadeStep {
        let stepType = AntigravityData.CortexStepType(rawValue: Int(kmp.type.rawValue)) ?? .unspecified
        let stepStatus = AntigravityData.CortexStepStatus(rawValue: Int(kmp.status.rawValue)) ?? .unspecified
        let createdDate = kmp.createdAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.createdAtEpochMs) / 1000.0)
            : Date(timeIntervalSince1970: 0)

        let planner = kmp.plannerResponse.map { pr in
            AntigravityData.PlannerResponsePayload(
                response: pr.response,
                thinking: pr.thinking,
                thinkingDurationSeconds: pr.thinkingDurationSeconds?.doubleValue,
                messageId: pr.messageId,
                referencedFiles: pr.referencedFiles
            )
        }

        let taskBoundary = kmp.taskBoundary.map { tb in
            let items = tb.checklist.map { item -> AntigravityData.TaskChecklistItem in
                let raw = KmpBridgeHelpers.shared.taskChecklistStatusRaw(status: item.status)
                let st = AntigravityData.TaskChecklistStatus(rawValue: raw) ?? .pending
                return AntigravityData.TaskChecklistItem(
                    id: item.id,
                    title: item.title,
                    status: st,
                    trailingBadge: item.trailingBadge
                )
            }
            return AntigravityData.TaskBoundaryPayload(
                taskName: tb.taskName,
                taskStatus: tb.taskStatus,
                taskSummary: tb.taskSummary,
                completedCount: Int(tb.completedCount),
                totalCount: Int(tb.totalCount),
                elapsedLabel: tb.elapsedLabel,
                checklist: items
            )
        }

        let runCommand = kmp.runCommand.map { rc in
            AntigravityData.RunCommandPayload(
                commandId: rc.commandId,
                commandLine: rc.commandLine,
                proposedCommandLine: rc.proposedCommandLine,
                cwd: rc.cwd,
                exitCode: rc.exitCode.map { Int($0.int32Value) },
                outputPreview: rc.outputPreview,
                durationMs: rc.durationMs.map { Int($0.int32Value) }
            )
        }

        let codeAction = kmp.codeAction.map { ca in
            AntigravityData.CodeActionPayload(
                targetFileUri: ca.targetFileUri,
                description: ca.description_,
                additions: Int(ca.additions),
                deletions: Int(ca.deletions),
                isArtifactFile: ca.isArtifactFile,
                startLine: ca.startLine.map { Int($0.int32Value) },
                endLine: ca.endLine.map { Int($0.int32Value) },
                diffPreviewLines: ca.diffPreviewLines,
                fileContent: ca.fileContent
            )
        }

        let viewFile = kmp.viewFile.map { vf in
            AntigravityData.ViewFilePayload(
                fileUri: vf.fileUri,
                startLine: Int(vf.startLine),
                endLine: Int(vf.endLine),
                totalLines: Int(vf.totalLines),
                fileContent: vf.fileContent
            )
        }

        let search = kmp.search.map { sc in
            AntigravityData.SearchPayload(
                query: sc.query,
                scopeDirectory: sc.scopeDirectory,
                matchCount: Int(sc.matchCount)
            )
        }

        let errorMessage = kmp.errorMessage.map { err in
            AntigravityData.ErrorMessagePayload(
                message: err.message,
                detail: err.detail,
                errorCode: err.errorCode
            )
        }

        let requestedInteraction = kmp.requestedInteraction.map(toSwiftRequestedInteraction)
        let recordedMode: AntigravityData.CascadeExecutionMode? = kmp.recordedExecutionMode.map {
            KmpBridgeHelpers.shared.isPlanningMode(mode: $0) ? .planning : .fast
        }

        let subagent = kmp.subagent.map { sub in
            AntigravityData.SubagentPayload(
                subagentId: sub.subagentId,
                role: sub.role,
                typeName: sub.typeName,
                modelLabel: sub.modelLabel,
                status: AntigravityData.CortexStepStatus(rawValue: Int(sub.status.rawValue)) ?? .inProgress,
                summary: sub.summary,
                waitingApprovalTitle: sub.waitingApprovalTitle
            )
        }

        let dynamicWorkflow = kmp.dynamicWorkflow.map { wf in
            AntigravityData.DynamicWorkflowPayload(
                workflowId: wf.workflowId,
                description: wf.description_,
                pythonScript: wf.pythonScript,
                currentPhase: wf.currentPhase,
                completedAgents: Int(wf.completedAgents),
                totalAgents: Int(wf.totalAgents),
                phases: wf.phases.map { p in
                    AntigravityData.WorkflowPhaseItem(id: p.id, name: p.name, isCompleted: p.isCompleted)
                }
            )
        }

        let swarmBoard = kmp.swarmBoard.map { sw in
            AntigravityData.SwarmBoardPayload(
                swarmId: sw.swarmId,
                title: sw.title,
                status: stepStatus,
                members: sw.members.map { m in
                    AntigravityData.SwarmMemberItem(
                        name: m.name,
                        role: m.role,
                        status: AntigravityData.CortexStepStatus(rawValue: Int(m.status.rawValue)) ?? .inProgress
                    )
                },
                posts: sw.posts.map { p in
                    AntigravityData.SwarmBoardPost(id: p.id, authorName: p.author, bodyMarkdown: p.body)
                }
            )
        }

        let mcpToolCall = kmp.mcpToolCall.map { mcp in
            AntigravityData.McpToolCallPayload(
                serverName: mcp.serverName,
                toolName: mcp.toolName,
                pluginName: mcp.pluginName,
                argumentsPreview: mcp.argumentsPreview,
                resultPreview: mcp.resultPreview,
                isError: mcp.isError
            )
        }

        let stepPlan = kmp.stepPlan.map { plan in
            AntigravityData.StepPlanPayload(
                steps: plan.steps.map { item in
                    let raw = KmpBridgeHelpers.shared.stepPlanStatusRaw(status: item.status)
                    return AntigravityData.StepPlanItem(
                        title: item.title,
                        status: AntigravityData.StepPlanStatus.fromWireValue(raw)
                    )
                }
            )
        }

        return AntigravityData.CascadeStep(
            cascadeId: kmp.cascadeId,
            stepIndex: Int(kmp.stepIndex),
            type: stepType,
            status: stepStatus,
            createdAt: createdDate,
            userInput: kmp.userInput,
            attachedMentions: kmp.attachedMentions,
            attachedMedia: kmp.attachedMedia.map { m in
                AntigravityData.StepMediaAttachment(
                    id: m.id,
                    label: m.label,
                    mimeType: m.mimeType,
                    inlineBase64Data: m.inlineBase64Data,
                    thumbnailBase64Data: m.thumbnailBase64Data,
                    uri: m.uri
                )
            },
            isQueuedInOutbox: kmp.isQueuedInOutbox,
            deliveryStrategy: AntigravityData.MessageDeliveryStrategy.fromRawOrWire(kmp.deliveryStrategy.protoWireName),
            plannerResponse: planner,
            taskBoundary: taskBoundary,
            runCommand: runCommand,
            codeAction: codeAction,
            viewFile: viewFile,
            search: search,
            errorMessage: errorMessage,
            requestedInteraction: requestedInteraction,
            recordedExecutionMode: recordedMode,
            recordedModelId: kmp.recordedModelId,
            subagent: subagent,
            dynamicWorkflow: dynamicWorkflow,
            swarmBoard: swarmBoard,
            mcpToolCall: mcpToolCall,
            rawTypeName: kmp.rawTypeName,
            fallbackSummary: kmp.fallbackSummary,
            sourceTrajectoryId: kmp.sourceTrajectoryId,
            sourceStepIndex: kmp.sourceStepIndex.map { Int($0.int32Value) },
            sourceCascadeId: kmp.sourceCascadeId,
            subagentRole: kmp.subagentRole,
            subagentTypeName: kmp.subagentTypeName,
            focusUpdate: kmp.focusUpdate,
            stepPlan: stepPlan
        )
    }

    static func toSwiftResolvedEmbedResource(
        _ kmp: AntigravityShared.ResolvedEmbedResource
    ) -> AntigravityData.ResolvedEmbedResource {
        let sourceName = KmpBridgeHelpers.shared.embedResourceSourceName(source: kmp.source)
        let source: AntigravityData.EmbedResourceSource = {
            switch sourceName {
            case "TRAJECTORY_STEP": return .trajectoryStep
            case "ARTIFACT_SNAPSHOT": return .artifactSnapshot
            case "DIRECT_NETWORK": return .directNetwork
            case "INLINE_DATA_URI": return .inlineDataURI
            default: return .remoteHost
            }
        }()
        // Avoid expensive Base64 round-trips for large text/code files that already carry decoded `textContent`.
        let binaryData: Data? = if kmp.textContent != nil, !kmp.isImage, !kmp.isVideo, !kmp.isAudio, !kmp.isPdf, !kmp.isDocument {
            nil
        } else {
            KmpBridgeHelpers.shared
                .encodeBytesToBase64(bytes: kmp.binaryData)
                .flatMap { Data(base64Encoded: $0) }
        }
        return AntigravityData.ResolvedEmbedResource(
            uri: kmp.uri,
            normalizedPath: kmp.normalizedPath,
            mimeType: kmp.mimeType,
            textContent: kmp.textContent,
            binaryData: binaryData,
            source: source,
            isTruncated: kmp.isTruncated,
            nextByteOffset: kmp.nextByteOffset?.int64Value
        )
    }

    static func toSwiftRequestedInteraction(
        _ kmp: AntigravityShared.RequestedInteraction
    ) -> AntigravityData.RequestedInteraction {
        let kind = AntigravityData.RequestedInteraction.MemberKind(rawValue: kmp.kind.wireKey) ?? .approvalInteraction
        return AntigravityData.RequestedInteraction(
            kind: kind,
            permission: kmp.permission.map { p in
                AntigravityData.PermissionInteractionSpec(
                    action: p.action,
                    target: p.target,
                    suggestedPersistPattern: p.suggestedPersistPattern,
                    persistSuggestionType: AntigravityData.PersistSuggestionType(rawValue: Int(p.persistSuggestionType.rawValue)) ?? .suggested,
                    reason: p.reason,
                    pluginName: p.pluginName,
                    toolIconName: p.toolIconName,
                    actionDescription: p.actionDescription,
                    shellName: p.shellName
                )
            },
            filePermission: kmp.filePermission.map { fp in
                AntigravityData.FilePermissionInteractionSpec(
                    absolutePathUri: fp.absolutePathUri,
                    isDirectory: fp.isDirectory,
                    blockReason: fp.blockReason
                )
            },
            runCommand: kmp.runCommand.map { rc in
                AntigravityData.RunCommandInteractionSpec(
                    proposedCommandLine: rc.proposedCommandLine,
                    cwd: rc.cwd,
                    isDaemon: rc.isDaemon
                )
            },
            askQuestion: kmp.askQuestion.map { qa in
                AntigravityData.AskQuestionInteractionSpec(
                    question: qa.question,
                    options: qa.options,
                    isMultiSelect: qa.isMultiSelect,
                    optionIdByLabel: qa.optionIdByLabel
                )
            },
            executeUrl: kmp.executeUrl.map { eu in
                AntigravityData.ExecuteUrlInteractionSpec(url: eu.url, domain: eu.domain, isRedirect: eu.isRedirect)
            },
            downloadUrl: kmp.downloadUrl.map { du in
                AntigravityData.DownloadUrlInteractionSpec(
                    url: du.url,
                    origin: du.origin,
                    fileName: du.fileName,
                    mimeType: du.mimeType,
                    destinationFolder: du.destinationFolder
                )
            },
            browserUpload: kmp.browserUpload.map { bu in
                AntigravityData.BrowserUploadInteractionSpec(origin: bu.origin, fileNames: bu.fileNames)
            },
            workflowScript: kmp.workflowScript.map { ws in
                AntigravityData.WorkflowScriptInteractionSpec(
                    title: ws.title,
                    pythonScript: ws.pythonScript,
                    phaseNames: ws.phaseNames
                )
            },
            mcpServerName: kmp.mcpServerName,
            mcpToolName: kmp.mcpToolName,
            pluginName: kmp.pluginName,
            rawMemberKey: kmp.rawMemberKey,
            rawSummary: kmp.rawSummary,
            isUnrecognizedWireMember: kmp.isUnrecognizedWireMember,
            rawWireFieldNumber: kmp.rawWireFieldNumber.map { Int($0.int32Value) }
        )
    }

    static func toSwiftInteractionPayload(
        _ kmp: AntigravityShared.CascadeUserInteractionPayload
    ) -> AntigravityData.CascadeUserInteractionPayload {
        let kind = AntigravityData.RequestedInteraction.MemberKind(rawValue: kmp.kind.wireKey) ?? .approvalInteraction
        return AntigravityData.CascadeUserInteractionPayload(
            cascadeId: kmp.cascadeId,
            stepIndex: Int(kmp.stepIndex),
            kind: kind,
            workspaceUri: kmp.workspaceUri,
            runCommand: kmp.runCommand.map { rc in
                AntigravityData.CascadeUserInteractionPayload.RunCommandAnswer(
                    confirm: rc.confirm,
                    proposedCommandLine: rc.proposedCommandLine,
                    submittedCommandLine: rc.submittedCommandLine,
                    faceIdVerified: rc.biometricVerified
                )
            },
            permission: kmp.permission.map { p in
                AntigravityData.CascadeUserInteractionPayload.PermissionAnswer(
                    allow: p.allow,
                    grantPatterns: p.grantPatterns,
                    scope: p.scope
                )
            },
            filePermission: kmp.filePermission.map { fp in
                AntigravityData.CascadeUserInteractionPayload.FilePermissionAnswer(
                    allow: fp.allow,
                    scope: fp.scope,
                    absolutePathUri: fp.absolutePathUri
                )
            },
            askQuestion: kmp.askQuestion.map { qa in
                AntigravityData.CascadeUserInteractionPayload.AskQuestionAnswer(
                    selectedOptions: qa.selectedOptions,
                    customResponse: qa.customResponse
                )
            },
            genericConfirm: kmp.genericConfirm?.boolValue,
            approvalScope: kmp.approvalScope,
            rawMemberKey: kmp.rawMemberKey,
            trajectoryId: kmp.trajectoryId
        )
    }

    // MARK: - Swift -> KMP Converters

    static func toKmpHostScope(_ scope: AntigravityData.AgentsHostFilterScope) -> AntigravityShared.AgentsHostFilterScope {
        switch scope {
        case .allHosts:
            return KmpBridgeHelpers.shared.scopeAllHosts()
        case .antigravityCloud:
            return KmpBridgeHelpers.shared.scopeAntigravityCloud()
        case .localHost(let id, let name):
            return KmpBridgeHelpers.shared.scopeLocalHost(id: id, name: name)
        }
    }

    static func toKmpAttachment(_ chip: AntigravityData.ComposerAttachmentChip) -> AntigravityShared.ComposerAttachmentChip {
        let kindName: String
        switch chip.kind {
        case .fileMention, .genericFile, .archiveZip: kindName = "FILE_MENTION"
        case .folder: kindName = "FOLDER"
        case .conversationMention: kindName = "CONVERSATION_MENTION"
        case .ruleMention: kindName = "RULE_MENTION"
        case .pluginMention: kindName = "PLUGIN_MENTION"
        case .imageScreenshot: kindName = "IMAGE_SCREENSHOT"
        case .terminalLog: kindName = "TERMINAL_LOG"
        case .skill: kindName = "SKILL"
        case .action: kindName = "WORKFLOW"
        case .audioRecording: kindName = "AUDIO_CLIP"
        case .pdfDocument: kindName = "PDF_DOCUMENT"
        case .videoClip: kindName = "VIDEO_CLIP"
        case .codeQuote: kindName = "DIFF_QUOTE"
        }
        return KmpBridgeHelpers.shared.makeAttachmentChip(
            id: chip.id,
            kindName: kindName,
            label: chip.label,
            targetUri: chip.targetUri,
            mimeType: chip.mimeType,
            inlinePayload: chip.inlineBase64Data
        )
    }

    static func toSwiftAttachment(_ chip: AntigravityShared.ComposerAttachmentChip) -> AntigravityData.ComposerAttachmentChip {
        let kindName = KmpBridgeHelpers.shared.attachmentKindName(kind: chip.kind).uppercased()
        let kind: AntigravityData.ComposerAttachmentChip.Kind
        switch kindName {
        case "FILE_MENTION": kind = .fileMention
        case "FOLDER": kind = .folder
        case "CONVERSATION_MENTION": kind = .conversationMention
        case "RULE_MENTION": kind = .ruleMention
        case "PLUGIN_MENTION": kind = .pluginMention
        case "IMAGE_SCREENSHOT": kind = .imageScreenshot
        case "TERMINAL_LOG": kind = .terminalLog
        case "SKILL": kind = .skill
        case "WORKFLOW": kind = .action
        case "AUDIO_CLIP": kind = .audioRecording
        case "PDF_DOCUMENT": kind = .pdfDocument
        case "VIDEO_CLIP": kind = .videoClip
        case "DIFF_QUOTE": kind = .codeQuote
        default: kind = .fileMention
        }
        return AntigravityData.ComposerAttachmentChip(
            id: chip.id,
            kind: kind,
            label: chip.label,
            targetUri: chip.targetUri ?? chip.label,
            mimeType: chip.mimeType,
            inlineBase64Data: chip.inlinePayload
        )
    }

    static func toSwiftFailedSend(_ req: AntigravityShared.FailedSendRequest) -> AntigravityData.PersistedFailedSendRecord {
        AntigravityData.PersistedFailedSendRecord(
            cascadeId: req.cascadeId,
            stepIndex: Int(req.stepIndex),
            message: req.message,
            attachments: req.attachments.map(toSwiftAttachment),
            deliveryStrategy: AntigravityData.MessageDeliveryStrategy.fromRawOrWire(req.deliveryStrategy.protoWireName),
            errorMessage: req.errorMessage,
            attemptCount: Int(req.attemptCount),
            failedAt: req.failedAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(req.failedAtEpochMs) / 1000.0)
                : Date(),
            clientMessageId: req.clientMessageId
        )
    }

    static func toSwiftOutboxRetry(_ status: AntigravityShared.OutboxRetryStatus) -> AntigravityData.KmpOutboxRetryInfo {
        AntigravityData.KmpOutboxRetryInfo(
            cascadeId: status.cascadeId,
            stepIndex: Int(status.stepIndex),
            attemptCount: Int(status.attemptCount),
            maxAttempts: Int(status.maxAttempts),
            nextRetryAt: status.nextRetryAtEpochMs > 0
                ? Date(timeIntervalSince1970: Double(status.nextRetryAtEpochMs) / 1000.0)
                : nil,
            isRetryingNow: status.isRetryingNow,
            lastErrorMessage: status.lastErrorMessage
        )
    }

    static func toKmpDecision(_ decision: AntigravityData.InteractionDecision) -> AntigravityShared.InteractionDecision {
        switch decision {
        case .allowOnce:
            return KmpBridgeHelpers.shared.decisionAllowOnce()
        case .allowWithFaceID:
            return KmpBridgeHelpers.shared.decisionAllowWithBiometric()
        case .alwaysAllowInTurn:
            return KmpBridgeHelpers.shared.decisionAlwaysAllowInTurn()
        case .allowInConversation:
            return KmpBridgeHelpers.shared.decisionAllowInConversation()
        case .alwaysAllow:
            return KmpBridgeHelpers.shared.decisionAlwaysAllow()
        case .allowWithModifiedCommand(let cmd):
            return KmpBridgeHelpers.shared.decisionAllowWithModifiedCommand(commandLine: cmd)
        case .answerQuestion(let options, let writeIn):
            return KmpBridgeHelpers.shared.decisionAnswerQuestion(
                selectedOptions: options,
                customWriteIn: writeIn
            )
        case .reject:
            return KmpBridgeHelpers.shared.decisionReject()
        }
    }

    static func toKmpStepForInteraction(_ step: AntigravityData.CascadeStep) -> AntigravityShared.CascadeStep {
        let req = step.effectiveRequestedInteraction
        return KmpBridgeHelpers.shared.makeCascadeStepForInteraction(
            cascadeId: step.cascadeId,
            stepIndex: Int32(step.stepIndex),
            stepTypeRaw: Int32(step.type.rawValue),
            stepStatusRaw: Int32(step.status.rawValue),
            runCommandId: step.runCommand?.commandId,
            runCommandLine: step.runCommand?.commandLine,
            runCommandProposed: req?.runCommand?.proposedCommandLine ?? step.runCommand?.proposedCommandLine,
            runCommandCwd: req?.runCommand?.cwd ?? step.runCommand?.cwd,
            interactionKindWireKey: req?.kind.rawValue,
            interactionRawMemberKey: req?.rawMemberKey,
            permAction: req?.permission?.action,
            permTarget: req?.permission?.target,
            permSuggestedPattern: req?.permission?.suggestedPersistPattern,
            permPersistTypeRaw: Int32(req?.permission?.persistSuggestionType.rawValue ?? 1),
            permReason: req?.permission?.reason,
            permPluginName: req?.permission?.pluginName ?? req?.pluginName,
            filePermUri: req?.filePermission?.absolutePathUri,
            filePermIsDirectory: req?.filePermission?.isDirectory ?? false,
            filePermBlockReason: req?.filePermission?.blockReason,
            askQuestionText: req?.askQuestion?.question,
            askQuestionOptions: req?.askQuestion?.options ?? [],
            askQuestionMultiSelect: req?.askQuestion?.isMultiSelect ?? false,
            executeUrl: req?.executeUrl?.url,
            executeUrlDomain: req?.executeUrl?.domain,
            executeUrlIsRedirect: req?.executeUrl?.isRedirect ?? false,
            downloadUrl: req?.downloadUrl?.url,
            downloadOrigin: req?.downloadUrl?.origin,
            downloadFileName: req?.downloadUrl?.fileName,
            downloadMimeType: req?.downloadUrl?.mimeType,
            downloadDestFolder: req?.downloadUrl?.destinationFolder,
            browserUploadOrigin: req?.browserUpload?.origin,
            browserUploadFiles: req?.browserUpload?.fileNames ?? [],
            workflowTitle: req?.workflowScript?.title,
            workflowScript: req?.workflowScript?.pythonScript,
            workflowPhases: req?.workflowScript?.phaseNames ?? [],
            mcpServerName: req?.mcpServerName,
            mcpToolName: req?.mcpToolName,
            sourceTrajectoryId: step.sourceTrajectoryId,
            sourceStepIndex: step.sourceStepIndex.map { KotlinInt(value: Int32($0)) },
            permActionDescription: req?.permission?.actionDescription,
            permShellName: req?.permission?.shellName,
            sourceCascadeId: step.sourceCascadeId,
            subagentRole: step.subagentRole,
            subagentTypeName: step.subagentTypeName,
            askQuestionOptionIdByLabel: req?.askQuestion?.optionIdByLabel ?? [:]
        )
    }

    // MARK: - GitHub Pull Request Info

    static func toKmpPullRequest(
        _ swift: AntigravityData.GitHubPullRequestInfo
    ) -> AntigravityShared.GitHubPullRequestInfo {
        KmpBridgeHelpers.shared.makeGitHubPullRequestInfo(
            ownerRepo: swift.ownerRepo,
            number: Int32(swift.number),
            title: swift.title,
            url: swift.url,
            state: swift.state.rawValue.uppercased(),
            checksStatus: swift.checksSummary,
            additions: Int32(swift.additions),
            deletions: Int32(swift.deletions)
        )
    }

    static func toSwiftPullRequest(
        _ kmp: AntigravityShared.GitHubPullRequestInfo
    ) -> AntigravityData.GitHubPullRequestInfo {
        AntigravityData.GitHubPullRequestInfo(
            ownerRepo: kmp.resolvedOwnerRepo,
            number: Int(kmp.number),
            title: kmp.title,
            state: AntigravityData.GitHubPullRequestInfo.PRState.normalized(rawState: kmp.normalizedState),
            checksSummary: kmp.checksStatus,
            url: kmp.url,
            additions: Int(kmp.additions),
            deletions: Int(kmp.deletions)
        )
    }

    // MARK: - Customizations Catalog

    static func toSwiftCustomizationsCatalog(
        _ kmp: AntigravityShared.CustomizationsCatalog
    ) -> AntigravityData.CustomizationsCatalog {
        let skills = kmp.skills.map { item in
            AntigravityData.SkillSummary(
                name: item.name,
                description: item.description_,
                scope: item.scope,
                isEnabled: item.isEnabled
            )
        }
        let rules = kmp.rules.map { item in
            AntigravityData.RuleSummary(
                name: item.name,
                scope: item.scope,
                preview: item.preview,
                isActive: item.isActive
            )
        }
        let mcpServers = kmp.mcpServers.map { item in
            let state: AntigravityData.McpServerStatusItem.ConnectionState
            if item.errorMessage != nil && !item.errorMessage!.isEmpty {
                state = .error
            } else if item.isConnected {
                state = .connected
            } else {
                state = .stopped
            }
            return AntigravityData.McpServerStatusItem(
                name: item.name,
                transport: item.transport,
                state: state,
                toolCount: Int(item.toolCount),
                errorMessage: item.errorMessage,
                missingCommandHint: item.missingCommandHint,
                oauthConnected: item.oauthConnected
            )
        }
        let plugins = kmp.plugins.map { item in
            AntigravityData.PluginCatalogItem(
                id: item.id,
                name: item.name,
                provider: item.provider,
                description: item.summary,
                scope: item.scope,
                isInstalled: item.isInstalled,
                isEnabled: item.isEnabled,
                isFeaturedPartner: item.isFeaturedPartner,
                accountSignedIn: item.accountSignedIn,
                mcpStartupError: item.mcpStartupError,
                suggestedPrompts: item.suggestedPrompts,
                directoryName: item.directoryName,
                isBuiltIn: item.isBuiltIn,
                skillCount: Int(item.skillCount),
                ruleCount: Int(item.ruleCount),
                agentCount: Int(item.agentCount),
                mcpServerCount: Int(item.mcpServerCount),
                hasHooks: item.hasHooks
            )
        }
        let hooks = kmp.hooks.map { item in
            AntigravityData.LifecycleHookItem(
                id: item.id,
                eventName: item.event,
                matcher: item.matcher,
                command: item.command,
                timeoutSeconds: Int(item.timeoutSeconds),
                isValid: item.isEnabled
            )
        }
        return AntigravityData.CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: kmp.customAgents,
            mcpServers: mcpServers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: kmp.loadedTokensLabel,
            supportsPluginToggle: kmp.supportsPluginToggle
        )
    }

    // MARK: - Model Catalog & Usage Quota (KMP -> Swift)

    static func toSwiftThinkingEffort(
        _ kmp: AntigravityShared.ThinkingEffortLevel
    ) -> AntigravityData.ThinkingEffortLevel {
        AntigravityData.CascadeModelConfig.parseEffortToken(kmp.cliValue) ?? .high
    }

    static func toSwiftModelConfig(
        _ kmp: AntigravityShared.CascadeModelConfig
    ) -> AntigravityData.CascadeModelConfig {
        let mode: AntigravityData.CascadeExecutionMode = KmpBridgeHelpers.shared.isPlanningMode(mode: kmp.mode)
            ? .planning
            : .fast
        let efforts = kmp.supportedEfforts.map(toSwiftThinkingEffort)
        var variantAliases: [String: Bool] = [:]
        for (k, v) in kmp.effortVariantAliases {
            variantAliases[k] = v.boolValue
        }
        return AntigravityData.CascadeModelConfig(
            modelId: kmp.modelId,
            displayName: kmp.displayName,
            subtitle: kmp.subtitle,
            hasThinkingBadge: kmp.supportsThinking,
            requiresUpgradeNote: kmp.requiresUpgradeNote,
            mode: mode,
            agentPersona: kmp.agentPersona,
            effort: toSwiftThinkingEffort(kmp.thinkingEffort),
            isModelAlias: kmp.isModelAlias,
            badgeTitle: kmp.badgeTag,
            isOrchestrator: kmp.isOrchestrator,
            plannerModelName: kmp.plannerModelName,
            executorModelName: kmp.executorModelName,
            supportedEfforts: efforts,
            isNewBadge: kmp.isNewBadge,
            effortVariantModelIds: kmp.effortVariantModelIds,
            effortVariantAliases: variantAliases,
            isDisabled: kmp.isDisabled,
            disabledReason: kmp.disabledReason,
            requiresPaidPlan: kmp.requiresPaidPlan
        )
    }

    static func toSwiftUsageQuota(
        _ kmp: AntigravityShared.ModelUsageQuota
    ) -> AntigravityData.ModelUsageQuota {
        let updatedDate = kmp.updatedAtEpochMs > 0
            ? Date(timeIntervalSince1970: Double(kmp.updatedAtEpochMs) / 1000.0)
            : Date()
        return AntigravityData.ModelUsageQuota(
            geminiWeeklyRemaining: kmp.geminiWeeklyRemaining,
            geminiFiveHourRemaining: kmp.geminiFiveHourRemaining,
            partnerWeeklyRemaining: kmp.partnerWeeklyRemaining,
            partnerFiveHourRemaining: kmp.partnerFiveHourRemaining,
            aiCreditOveragesEnabled: kmp.aiCreditOveragesEnabled,
            planDisplayName: kmp.planTierLabel,
            updatedAt: updatedDate,
            geminiWeeklyResetLabel: kmp.geminiWeeklyResetLabel,
            geminiFiveHourResetLabel: kmp.geminiFiveHourResetLabel.isEmpty ? kmp.refreshCountdownLabel : kmp.geminiFiveHourResetLabel,
            partnerWeeklyResetLabel: kmp.partnerWeeklyResetLabel,
            partnerFiveHourResetLabel: kmp.partnerFiveHourResetLabel
        )
    }

    static func toSwiftAutomation(_ kmp: AntigravityShared.AutomationItem) -> AntigravityData.AutomationItem {
        let section = AntigravityData.AutomationSectionKind(rawValue: kmp.section.displayTitle) ?? .scheduled
        let runs = kmp.recentRuns.map { run in
            AntigravityData.AutomationRunRecord(
                id: run.id,
                status: AntigravityData.AutomationRunStatus(rawValue: run.status.displayTitle) ?? .succeeded,
                relativeTimeLabel: run.timestampLabel,
                summaryText: run.summary
            )
        }
        return AntigravityData.AutomationItem(
            id: kmp.id,
            title: kmp.title,
            projectSlug: kmp.projectSlug,
            scheduleSummary: kmp.scheduleSummary,
            section: section,
            nextRunText: kmp.nextRunText,
            lastRunText: kmp.lastRunText,
            needsReview: kmp.needsReview,
            isRunningNow: kmp.isRunningNow,
            descriptionText: kmp.descriptionText,
            prompt: kmp.prompt,
            cronExpression: kmp.cronExpression,
            projectId: kmp.projectId,
            allProjects: kmp.allProjects,
            modelLabel: kmp.modelLabel,
            lastRunCascadeId: kmp.lastRunCascadeId,
            lastError: kmp.lastError,
            isEnabled: kmp.isEnabled,
            isScheduleBuiltin: kmp.isScheduleBuiltin,
            originInstanceUuid: kmp.originInstanceUuid,
            repeatsLabel: kmp.repeatsLabel,
            timeLabel: kmp.timeLabel,
            timezoneLabel: kmp.timezoneLabel,
            recentRuns: runs,
            optionId: kmp.optionId,
            credentialExpirationTimeEpochMs: kmp.credentialExpirationTimeEpochMs?.int64Value
        )
    }

    static func toSwiftCloudTriggerAuthState(
        _ kmp: AntigravityShared.CloudTriggerAuthState
    ) -> AntigravityData.CloudTriggerAuthState {
        AntigravityData.CloudTriggerAuthState(
            options: kmp.options.map { opt in
                AntigravityData.CloudTriggerOption(
                    id: opt.id,
                    displayName: opt.displayName,
                    description: opt.description_,
                    category: Int(opt.category),
                    oauthConsentRequired: opt.oauthConsentRequired,
                    oauthAuthorizeUri: opt.oauthAuthorizeUri
                )
            },
            oauthConsentRequired: kmp.oauthConsentRequired,
            oauthAuthorizeUri: kmp.oauthAuthorizeUri
        )
    }

    static func toSwiftCloudTriggerRenewResult(
        _ kmp: AntigravityShared.CloudTriggerRenewCredentialsResult
    ) -> AntigravityData.CloudTriggerRenewCredentialsResult {
        AntigravityData.CloudTriggerRenewCredentialsResult(
            renewedCount: Int(kmp.renewedCount),
            triggerCount: Int(kmp.triggerCount),
            agentCredentialExpireTimeEpochMs: kmp.agentCredentialExpireTimeEpochMs?.int64Value,
            agentCredentialRefreshRequired: kmp.agentCredentialRefreshRequired
        )
    }

    static func toSwiftModelCatalog(
        _ kmp: AntigravityShared.LiveModelCatalogResult
    ) -> AntigravityData.AntigravityRPCClient.LiveModelCatalogResult {
        AntigravityData.AntigravityRPCClient.LiveModelCatalogResult(
            models: kmp.models.map(toSwiftModelConfig),
            defaultModelId: kmp.defaultModelId,
            agents: kmp.customAgents.isEmpty ? ["Default"] : kmp.customAgents,
            usageQuota: kmp.quota.map(toSwiftUsageQuota),
            isFromLiveServer: kmp.isFromLiveServer,
            accountPlanDisplayName: kmp.accountPlanDisplayName,
            isStarterOrFreeTier: kmp.isStarterOrFreeTier,
            upgradeSubscriptionUri: kmp.upgradeSubscriptionUri
        )
    }
}
#endif
