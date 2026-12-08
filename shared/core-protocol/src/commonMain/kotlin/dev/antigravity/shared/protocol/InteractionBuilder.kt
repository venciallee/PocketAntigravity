package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PersistSuggestionType
import dev.antigravity.shared.model.RequestedInteraction

/**
 * Policy helper for mobile Safe Auto-Accept of read-only workspace operations.
 */
public object SafeAutoAcceptPolicy {
    private val safeGitSubcommands = setOf("status", "diff", "log", "branch", "show", "rev-parse")
    private val safeExecutables = setOf("ls", "pwd", "cat", "head", "tail", "wc", "which", "rg", "grep", "find")
    private val shellChainTokens = listOf("&&", "||", ";", "|", ">", "<", "\$(", "`")

    public fun isSafeReadOnlyCommand(commandLine: String): Boolean {
        val trimmed = commandLine.trim()
        if (trimmed.isEmpty()) return false
        if (shellChainTokens.any { trimmed.contains(it) }) return false
        val parts = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val binary = parts.firstOrNull() ?: return false
        if (binary == "git") {
            return parts.size >= 2 && parts[1] in safeGitSubcommands
        }
        if (binary == "find" && ("-delete" in parts || "-exec" in parts)) {
            return false
        }
        return binary in safeExecutables
    }

    public fun canAutoAccept(step: CascadeStep, allowedWorkspaceRoots: List<String>): Boolean =
        InteractionBuilder.canSafeAutoAccept(step, allowedWorkspaceRoots)
}

/**
 * Builds authoritative `HandleCascadeUserInteraction` request payloads matching
 * the exact oneof member declared in `step.requestedInteraction`.
 */
public object InteractionBuilder {
    private val readOnlyVerbs = setOf(
        "read", "list", "view", "search", "stat", "glob", "grep", "find", "fetch", "get",
    )

    private fun nonEmptyCommand(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        return trimmed.takeIf { it.isNotEmpty() }
    }

    private fun resolveProposedCommandLine(
        step: CascadeStep,
        requested: RequestedInteraction,
    ): String {
        val stepProposed = nonEmptyCommand(step.runCommand?.proposedCommandLine)
        val stepCmd = nonEmptyCommand(step.runCommand?.commandLine)
        val reqProposed = nonEmptyCommand(requested.runCommand?.proposedCommandLine)
        // Prefer the actual command line from `step.runCommand` (or a real command on `requested`),
        // never letting a synthetic `"/workspace"` cwd placeholder shadow the real command.
        return listOf(stepProposed, stepCmd, reqProposed)
            .firstOrNull { it != null && it != "/workspace" && it != "~" }
            ?: stepProposed
            ?: stepCmd
            ?: reqProposed
            ?: ""
    }

    public fun buildPayload(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String? = null,
        summaryTrajectoryId: String? = null,
    ): CascadeUserInteractionPayload? {
        val requested = step.effectiveRequestedInteraction ?: return null
        if (requested.isUnrecognizedWireMember) return null

        val targetCascadeId = step.effectiveApprovalTargetCascadeId
        val resolvedTrajectoryId = step.sourceTrajectoryId?.trim()?.takeIf { it.isNotEmpty() }
            ?: summaryTrajectoryId?.trim()?.takeIf { it.isNotEmpty() }
            ?: targetCascadeId
        val resolvedStepIndex = step.sourceStepIndex ?: step.stepIndex

        if (decision == InteractionDecision.Reject) {
            return when (requested.kind) {
                RequestedInteraction.MemberKind.PERMISSION -> CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = RequestedInteraction.MemberKind.PERMISSION,
                    workspaceUri = workspaceUri,
                    permission = CascadeUserInteractionPayload.PermissionAnswer(
                        allow = false,
                        scope = "PERMISSION_SCOPE_UNSPECIFIED",
                    ),
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
                RequestedInteraction.MemberKind.FILE_PERMISSION -> CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                    workspaceUri = workspaceUri,
                    filePermission = CascadeUserInteractionPayload.FilePermissionAnswer(
                        allow = false,
                        scope = "PERMISSION_SCOPE_UNSPECIFIED",
                        absolutePathUri = requested.filePermission?.absolutePathUri,
                    ),
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
                RequestedInteraction.MemberKind.RUN_COMMAND -> {
                    val proposed = resolveProposedCommandLine(step, requested)
                    CascadeUserInteractionPayload(
                        cascadeId = targetCascadeId,
                        stepIndex = resolvedStepIndex,
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        workspaceUri = workspaceUri,
                        runCommand = CascadeUserInteractionPayload.RunCommandAnswer(
                            confirm = false,
                            proposedCommandLine = proposed,
                            submittedCommandLine = proposed,
                            biometricVerified = false,
                        ),
                        rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                        trajectoryId = resolvedTrajectoryId,
                    )
                }
                else -> CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = requested.kind,
                    workspaceUri = workspaceUri,
                    genericConfirm = false,
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
            }
        }

        // Exact `exa.cortex_pb.PermissionScope` enum values verified from Antigravity 2.38.0 cortex.proto:
        // ONCE (1), CONVERSATION (2), WORKSPACE (3), GLOBAL (4), PROJECT (5).
        val resolvedScope = when (decision) {
            InteractionDecision.AllowInConversation,
            InteractionDecision.AlwaysAllowInTurn -> "PERMISSION_SCOPE_CONVERSATION"
            InteractionDecision.AlwaysAllow -> "PERMISSION_SCOPE_GLOBAL"
            else -> "PERMISSION_SCOPE_ONCE"
        }

        return when (requested.kind) {
            RequestedInteraction.MemberKind.PERMISSION -> {
                val spec = requested.permission
                val shouldGrant = decision == InteractionDecision.AlwaysAllowInTurn ||
                    decision == InteractionDecision.AllowInConversation ||
                    decision == InteractionDecision.AlwaysAllow
                val grants = if (spec != null && shouldGrant && spec.persistSuggestionType != PersistSuggestionType.BLOCKED) {
                    val rawPattern = spec.suggestedPersistPattern?.trim()?.takeIf { it.isNotEmpty() }
                        ?: spec.target.trim()
                    if (rawPattern.isNotEmpty()) {
                        val formatted = if (rawPattern.startsWith("${spec.action}(") && rawPattern.endsWith(")")) {
                            rawPattern
                        } else {
                            "${spec.action}($rawPattern)"
                        }
                        listOf(formatted)
                    } else {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = RequestedInteraction.MemberKind.PERMISSION,
                    workspaceUri = workspaceUri,
                    permission = CascadeUserInteractionPayload.PermissionAnswer(
                        allow = true,
                        grantPatterns = grants,
                        scope = resolvedScope,
                    ),
                    approvalScope = resolvedScope,
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
            }
            RequestedInteraction.MemberKind.FILE_PERMISSION -> CascadeUserInteractionPayload(
                cascadeId = targetCascadeId,
                stepIndex = resolvedStepIndex,
                kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                workspaceUri = workspaceUri,
                filePermission = CascadeUserInteractionPayload.FilePermissionAnswer(
                    allow = true,
                    scope = resolvedScope,
                    absolutePathUri = requested.filePermission?.absolutePathUri,
                ),
                approvalScope = resolvedScope,
                rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                trajectoryId = resolvedTrajectoryId,
            )
            RequestedInteraction.MemberKind.RUN_COMMAND -> {
                val proposed = resolveProposedCommandLine(step, requested)
                val submitted = (decision as? InteractionDecision.AllowWithModifiedCommand)?.commandLine ?: proposed
                CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    workspaceUri = workspaceUri,
                    runCommand = CascadeUserInteractionPayload.RunCommandAnswer(
                        confirm = true,
                        proposedCommandLine = proposed,
                        submittedCommandLine = submitted,
                        biometricVerified = decision == InteractionDecision.AllowWithBiometric,
                    ),
                    approvalScope = resolvedScope,
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
            }
            RequestedInteraction.MemberKind.ASK_QUESTION,
            RequestedInteraction.MemberKind.ELICITATION -> {
                val answer = decision as? InteractionDecision.AnswerQuestion ?: return null
                val idMap = requested.askQuestion?.optionIdByLabel.orEmpty()
                val resolvedOptionIds = answer.selectedOptions.map { label -> idMap[label] ?: label }
                CascadeUserInteractionPayload(
                    cascadeId = targetCascadeId,
                    stepIndex = resolvedStepIndex,
                    kind = requested.kind,
                    workspaceUri = workspaceUri,
                    askQuestion = CascadeUserInteractionPayload.AskQuestionAnswer(
                        selectedOptions = resolvedOptionIds,
                        customResponse = answer.customWriteIn?.takeIf { it.isNotEmpty() },
                    ),
                    rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                    trajectoryId = resolvedTrajectoryId,
                )
            }
            RequestedInteraction.MemberKind.BROWSER_UPLOAD,
            RequestedInteraction.MemberKind.WORKFLOW_SCRIPT -> CascadeUserInteractionPayload(
                cascadeId = targetCascadeId,
                stepIndex = resolvedStepIndex,
                kind = requested.kind,
                workspaceUri = workspaceUri,
                genericConfirm = true,
                approvalScope = "PERMISSION_SCOPE_ONCE",
                rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                trajectoryId = resolvedTrajectoryId,
            )
            else -> CascadeUserInteractionPayload(
                cascadeId = targetCascadeId,
                stepIndex = resolvedStepIndex,
                kind = requested.kind,
                workspaceUri = workspaceUri,
                genericConfirm = true,
                approvalScope = resolvedScope,
                rawMemberKey = requested.rawMemberKey ?: requested.kind.wireKey,
                trajectoryId = resolvedTrajectoryId,
            )
        }
    }

    public fun canSafeAutoAccept(step: CascadeStep, allowedWorkspaceRoots: List<String>): Boolean {
        if (step.status != CortexStepStatus.WAITING) return false
        val requested = step.requestedInteraction ?: return false
        return when (requested.kind) {
            RequestedInteraction.MemberKind.PERMISSION -> {
                val action = requested.permission?.action?.lowercase() ?: return false
                action in readOnlyVerbs
            }
            RequestedInteraction.MemberKind.FILE_PERMISSION -> {
                val uri = requested.filePermission?.absolutePathUri ?: return false
                allowedWorkspaceRoots.any { uri.startsWith(it) }
            }
            else -> false
        }
    }
}
