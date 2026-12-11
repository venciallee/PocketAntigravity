package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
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

    @Test
    fun steeredOrUnconfirmedOptimisticUserTurnNeverSupersedesWaitingRunCommand() = runTest {
        val cid = "cas-waiting-cmd-steer"
        val waitingCmd = CascadeStep(
            cascadeId = cid,
            stepIndex = 10,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(
                commandId = "cmd-10",
                commandLine = "git merge --squash feature/sample",
                proposedCommandLine = "git merge --squash feature/sample",
                cwd = "/Users/dev/sample-repo",
            ),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = "git merge --squash feature/sample",
                    cwd = "/Users/dev/sample-repo",
                ),
                rawMemberKey = "runCommand",
            ),
        )
        val steeredUser = CascadeStep(
            cascadeId = cid,
            stepIndex = 11,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "What happened?",
            deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
        )
        val unconfirmedOptimisticUser = CascadeStep(
            cascadeId = cid,
            stepIndex = 12,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Check this too",
            deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        )

        assertFalse(
            CascadeStep.isSupersededWaitingStep(waitingCmd, listOf(waitingCmd, steeredUser)),
            "Mid-turn steered user message must never supersede an active WAITING runCommand gate",
        )
        assertEquals(
            listOf(waitingCmd),
            CascadeStep.activeMainWaitingSteps(listOf(waitingCmd, steeredUser)),
        )
        assertFalse(
            CascadeStep.isSupersededWaitingStep(
                waitingCmd,
                listOf(waitingCmd, unconfirmedOptimisticUser),
                ignoringStepIndices = setOf(12),
            ),
            "Unconfirmed optimistic user step must never supersede an active WAITING runCommand gate",
        )
        assertTrue(
            CascadeStep.isSupersededWaitingStep(waitingCmd, listOf(waitingCmd, unconfirmedOptimisticUser)),
            "Server-confirmed non-steered user step still supersedes stale waiting step",
        )
    }

    @Test
    fun queuedFollowUpDoesNotAutoFlushWhileWaitingForApproval() = runTest {
        val cid = "cas-queued-while-waiting"
        val waitingCmd = CascadeStep(
            cascadeId = cid,
            stepIndex = 5,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(
                commandId = "cmd-5",
                commandLine = "git push origin sample-branch",
                proposedCommandLine = "git push origin sample-branch",
                cwd = "/Users/dev/sample-repo",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        coordinator.isVerificationMode = false
        try {
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Sample Waiting Run",
                        workspaceUri = "file:///Users/dev/sample-repo",
                        status = CortexStepStatus.WAITING,
                        stepCount = 6,
                    )
                ),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.applyLiveSteps(cid, listOf(waitingCmd))
            coordinator.orchestrationStore.enqueueFollowUp(
                text = "Follow-up after approval",
                cascadeId = cid,
            )

            val outcome = coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid)
            assertEquals(null, outcome, "Queued message must stay queued while waiting for approval")
            assertEquals(1, coordinator.orchestrationStore.state.value.queuedMessages.size)
            assertEquals(1, coordinator.chatStore.state.value.pendingWaitingStepsFor(cid).size)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun failedSyncOverCachedUnfinishedConversationSurfacesRetryErrorWithoutForceRefresh() = runTest {
        val cid = "cas-unfinished-load-fail"
        val cachedSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Run release check",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Checking status..."),
            ),
        )
        val mockHttp = HttpClient(
            MockEngine { _ ->
                respond(
                    content = """{"error":"gateway timeout"}""",
                    status = HttpStatusCode.GatewayTimeout,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        )
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "host-timeout",
                hostname = "demo-host",
                endpointUrl = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                isOnline = true,
            ),
            httpClientOverride = mockHttp,
        )
        try {
            val chatStore = CascadeChatDomainStore(InMemoryProjectionStorage())
            chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            chatStore.applyLiveSteps(cid, cachedSteps)

            val result = runCatching {
                chatStore.syncSteps(
                    client = client,
                    cascadeId = cid,
                    knownStepCount = 4,
                    isCloud = false,
                    summaryStatus = CortexStepStatus.WAITING,
                    forceRefresh = false,
                    showLatestSyncIndicator = true,
                )
            }
            assertTrue(result.isFailure)
            assertFalse(chatStore.state.value.isLoadingSteps)
            assertFalse(chatStore.state.value.isSyncingLatestSteps)
            assertNotNull(
                chatStore.state.value.stepLoadErrorText,
                "Transient sync failure on an unfinished/waiting cached chat must surface stepLoadErrorText for Retry UI",
            )
            assertTrue(chatStore.state.value.stepLoadErrorText!!.contains("504"))
        } finally {
            client.close()
        }
    }
}
