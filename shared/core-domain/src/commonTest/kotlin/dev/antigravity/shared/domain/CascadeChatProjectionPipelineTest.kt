package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CascadeChatProjectionPipelineTest {
    private fun makeSteps(cascadeId: String, count: Int): List<CascadeStep> =
        (0 until count).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Prompt $idx",
                )
            } else {
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Reply $idx"),
                )
            }
        }

    @Test
    fun applyLiveStepsMonotonicallyIncrementsTimelineRevision() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            workDispatcher = Dispatchers.Unconfined,
        ).apply {
            isVerificationMode = true
        }
        val cid = "cas-rev-1"
        store.setActiveCascade(cid)
        assertEquals(0L, store.state.value.activeTimelineRevision)

        store.applyLiveSteps(cid, makeSteps(cid, 4))
        val rev1 = store.state.value.activeTimelineRevision
        assertTrue(rev1 >= 1L)
        assertEquals(rev1, store.state.value.timelineRevisionByCascadeId[cid])

        store.applyLiveSteps(cid, makeSteps(cid, 6))
        val rev2 = store.state.value.activeTimelineRevision
        assertTrue(rev2 > rev1)
        assertEquals(rev2, store.state.value.timelineRevisionByCascadeId[cid])
    }

    @Test
    fun setActiveCascadeLargeCachedHistoryProjectsOffMainWithoutDroppingItems() = runBlocking {
        val storage = InMemoryProjectionStorage()
        val cid = "cas-large-1"
        val steps = makeSteps(cid, 60)
        storage.saveSteps(cid, steps)

        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            workDispatcher = Dispatchers.Unconfined,
        ).apply {
            isVerificationMode = false
        }
        store.setActiveCascade(cid)

        assertEquals(cid, store.state.value.activeCascadeId)
        assertEquals(60, store.state.value.activeSteps.size)
        assertTrue(store.state.value.activeDisplayItems.isNotEmpty())
        assertTrue(store.state.value.activeTimelineRevision >= 1L)
    }
}
