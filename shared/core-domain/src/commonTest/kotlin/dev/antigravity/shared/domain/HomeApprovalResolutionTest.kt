package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CortexStepStatus
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeApprovalResolutionTest {

    @Test
    fun resolvesSingleApprovalAndDenialWithoutSwitchingActiveCascade() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            coordinator.chatStore.setActiveCascade("cas-rate-limiter")

            val flakySummary = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-flaky-settlement" }
            assertFalse(coordinator.isWaitingConversationQuestionOnly(flakySummary))
            assertNotNull(coordinator.waitingApprovalPreview(flakySummary))

            val denied = coordinator.resolveHomeApproval(cascadeId = "cas-flaky-settlement", allow = false)
            assertTrue(denied)
            assertEquals("cas-rate-limiter", coordinator.chatState.value.activeCascadeId)

            val updatedFlaky = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-flaky-settlement" }
            assertEquals(CortexStepStatus.CANCELLED, updatedFlaky.status)
            assertNull(updatedFlaky.pendingInteractionTitle)

            val approved = coordinator.resolveHomeApproval(cascadeId = "cas-rate-limiter", allow = true)
            assertTrue(approved)

            val updatedRate = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }
            assertEquals(CortexStepStatus.DONE, updatedRate.status)
            assertNull(updatedRate.pendingInteractionTitle)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun skipsAskQuestionOnlyConversationOnDirectApprove() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val auditSummary = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-audit-log-admin" }
            assertTrue(coordinator.isWaitingConversationQuestionOnly(auditSummary))
            val resolved = coordinator.resolveHomeApproval(cascadeId = "cas-audit-log-admin", allow = true)
            assertFalse(resolved)
        } finally {
            coordinator.close()
        }
    }
}
