package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.InteractionBuilder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AskQuestionAndStaleWaitingTest {
    @Test
    fun supersededWaitingStepExcludedAndInputNotRegisteredSettlesCleanly() = runTest {
        val cid = "cas-stale-ask-question"
        val waitingAsk = CascadeStep(
            cascadeId = cid,
            stepIndex = 4,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = AskQuestionInteractionSpec(
                    question = "How often should the 8 AM alarm repeat?",
                    options = listOf("Every day", "Weekdays"),
                    isMultiSelect = false,
                    optionIdByLabel = mapOf("Every day" to "opt_daily", "Weekdays" to "opt_weekdays"),
                ),
                rawMemberKey = "askQuestion",
            ),
        )
        val followUpPlanner = CascadeStep(
            cascadeId = cid,
            stepIndex = 5,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "Did not receive your selection, please reply directly."),
        )

        val payload = InteractionBuilder.buildPayload(
            step = waitingAsk,
            decision = InteractionDecision.AnswerQuestion(selectedOptions = listOf("Every day")),
        )
        assertNotNull(payload)
        assertEquals(listOf("opt_daily"), payload.askQuestion?.selectedOptions)

        assertTrue(CascadeStep.isSupersededWaitingStep(waitingAsk, listOf(waitingAsk, followUpPlanner)))
        assertFalse(CascadeStep.isSupersededWaitingStep(waitingAsk, listOf(waitingAsk)))

        val chatStore = CascadeChatDomainStore(InMemoryProjectionStorage())
        chatStore.setActiveCascade(cid)
        chatStore.applyLiveSteps(cid, listOf(waitingAsk, followUpPlanner))
        assertTrue(chatStore.state.value.pendingWaitingStepsFor(cid).isEmpty())

        val mockHttp = HttpClient(
            MockEngine { req ->
                if (req.url.encodedPath.endsWith("/HandleCascadeUserInteraction")) {
                    respond(
                        content = """[2,"input not registered for step 4 (error ID: err-stale-step-4)"]""",
                        status = HttpStatusCode.InternalServerError,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(content = "{}", status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
        )
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "host-stale-q",
                hostname = "demo-host",
                endpointUrl = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                isOnline = true,
            ),
            httpClientOverride = mockHttp,
        )
        val staleStore = CascadeChatDomainStore(InMemoryProjectionStorage())
        staleStore.setActiveCascade(cid)
        staleStore.applyLiveSteps(cid, listOf(waitingAsk))
        val settledPayload = staleStore.resolveWaitingInteraction(
            client = client,
            cascadeId = cid,
            stepIndex = 4,
            decision = InteractionDecision.AnswerQuestion(selectedOptions = listOf("Every day")),
        )
        assertEquals(4, settledPayload.stepIndex)
        assertEquals(CortexStepStatus.DONE, staleStore.state.value.activeSteps.first { it.stepIndex == 4 }.status)
        assertEquals(null, staleStore.state.value.stepLoadErrorText)
        mockHttp.close()
    }
}
