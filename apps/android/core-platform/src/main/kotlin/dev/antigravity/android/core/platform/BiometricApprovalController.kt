package dev.antigravity.android.core.platform

import dev.antigravity.shared.model.RequestedInteraction

/**
 * Policy classifying which [RequestedInteraction.MemberKind] gates execute privileged host actions.
 */
object BiometricApprovalPolicy {
    private val highRiskKinds: Set<RequestedInteraction.MemberKind> = setOf(
        RequestedInteraction.MemberKind.RUN_COMMAND,
        RequestedInteraction.MemberKind.WORKFLOW_SCRIPT,
        RequestedInteraction.MemberKind.DEPLOY,
        RequestedInteraction.MemberKind.RUN_EXTENSION_CODE,
        RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
        RequestedInteraction.MemberKind.PERMISSION,
        RequestedInteraction.MemberKind.FILE_PERMISSION,
        RequestedInteraction.MemberKind.MCP,
        RequestedInteraction.MemberKind.EXECUTE_URL,
        RequestedInteraction.MemberKind.DOWNLOAD_URL,
        RequestedInteraction.MemberKind.BROWSER_UPLOAD,
    )

    fun requiresBiometric(kind: RequestedInteraction.MemberKind): Boolean = kind in highRiskKinds
}
