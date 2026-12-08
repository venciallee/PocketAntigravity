package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeferredClientOptimisticSendTest {

    @OptIn(ExperimentalEncodingApi::class)
    private fun okProxyCommandResponse(jsonBody: String = "{}"): String {
        val b64 = Base64.encode(jsonBody.encodeToByteArray())
        return """["$b64",[["content-type","application/json"]]]"""
    }

    @Test
    fun optimisticUserStepPublishesImmediatelyWhileClientResolutionSuspends() = runTest {
        withContext(Dispatchers.Default) {
            val chatStore = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                workDispatcher = Dispatchers.Default,
            )
            val cid = "deferred-client-send-1"
            chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

            val clientGate = CompletableDeferred<AntigravityKmpRpcClient?>()
            var rpcSendCount = 0
            val apiKey = "AI" + "zaSyDEFERREDCLIENTTEST000000000000000"
            val uuid = "a1b2c3d4-0002-4000-8000-000000000002-v2"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuid",["demo-mac-main","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        rpcSendCount += 1
                        respond(
                            content = okProxyCommandResponse(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val resolvedClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            val sendDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                chatStore.sendMessageWithDeferredClient(
                    client = null,
                    cascadeId = cid,
                    message = "Send immediately while reconnecting",
                    isVerificationMode = false,
                    isDeviceNetworkReachable = true,
                    resolveClient = { clientGate.await() },
                )
            }

            // Optimistic USER_INPUT step must already be published in chatState before clientGate resolves.
            val immediateSteps = chatStore.state.value.activeSteps
            assertEquals(1, immediateSteps.size)
            assertEquals(CortexStepType.USER_INPUT, immediateSteps.last().type)
            assertEquals("Send immediately while reconnecting", immediateSteps.last().userInput)
            assertFalse(
                immediateSteps.last().isQueuedInOutbox,
                "Optimistic step should not flash queued-offline while client resolution is still connecting",
            )
            assertEquals(0, rpcSendCount)

            clientGate.complete(resolvedClient)
            val outcome = sendDeferred.await()

            assertTrue(outcome.dispatchedLive)
            assertFalse(outcome.queuedInOutbox)
            assertEquals(1, rpcSendCount)
            assertFalse(chatStore.state.value.activeSteps.last().isQueuedInOutbox)
        }
    }

    @Test
    fun deferredClientReturningNullTransitionsOptimisticStepToQueuedOutbox() = runTest {
        withContext(Dispatchers.Default) {
            val chatStore = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                workDispatcher = Dispatchers.Default,
            )
            val cid = "deferred-client-offline-1"
            chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

            val clientGate = CompletableDeferred<AntigravityKmpRpcClient?>()
            val sendDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                chatStore.sendMessageWithDeferredClient(
                    client = null,
                    cascadeId = cid,
                    message = "Queue cleanly if reconnect times out",
                    isVerificationMode = false,
                    isDeviceNetworkReachable = true,
                    resolveClient = { clientGate.await() },
                )
            }

            // Optimistic step is published synchronously while client resolution is suspended.
            val immediateStep = chatStore.state.value.activeSteps.single()
            assertEquals(CortexStepType.USER_INPUT, immediateStep.type)
            assertEquals("Queue cleanly if reconnect times out", immediateStep.userInput)
            assertFalse(immediateStep.isQueuedInOutbox)

            // Reconnect fails / times out -> returns null.
            clientGate.complete(null)
            val outcome = sendDeferred.await()

            assertFalse(outcome.dispatchedLive)
            assertTrue(outcome.queuedInOutbox)
            assertTrue(outcome.hostOfflineDetected)
            assertTrue(
                chatStore.state.value.activeSteps.single().isQueuedInOutbox,
                "Optimistic step must flip to isQueuedInOutbox=true when deferred client resolves null",
            )
            assertEquals(1, chatStore.state.value.pendingOutboxCount)
        }
    }

    @Test
    fun protocolEngineDetectsAndFormatsExecutorBusyError() {
        val rawBody = "executor has not processed the previous input yet (error ID: 079af79c46f242b9a58ebbc852f1b9fb)"
        val error = AntigravityRpcError.HttpError(500, rawBody)

        assertTrue(ProtocolCompatibilityEngine.isExecutorBusyResponse(rawBody))
        assertTrue(ProtocolCompatibilityEngine.isExecutorBusyError(error))

        val formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(error)
        assertEquals(
            "Previous message is still being processed. Wait a moment and tap Retry.",
            formatted,
        )
        assertFalse(formatted.contains("HTTP 500"))
        assertFalse(formatted.contains("error ID"))
        assertTrue(ProtocolCompatibilityEngine.isAlreadyFormattedUserFacingMessage(formatted))
    }

    @Test
    fun executorBusyAutoDefersToFollowUpQueueOnceThenFallsBackToFriendlyError() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "executor-busy-conv-1"
            var sendAttempts = 0
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/Heartbeat") -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SendUserCascadeMessage") -> {
                        sendAttempts += 1
                        respond(
                            content = """{"code":"internal","message":"executor has not processed the previous input yet (error ID: 079af79c46f242b9a58ebbc852f1b9fb)"}""",
                            status = HttpStatusCode.InternalServerError,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18787",
                csrfToken = "csrf-verify",
                hostName = "demo-mac",
                startSummaryStream = false,
            )

            val confirmedSteps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "First prompt",
                ),
            )
            coordinator.seedCachedSteps(cid, confirmedSteps)
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Executor Busy Test",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                ),
            )

            val firstOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "Follow up while executor is busy",
                workspaceUri = "file:///Users/dev/sample-svc",
            )
            assertFalse(firstOutcome.dispatchedLive)
            assertFalse(firstOutcome.queuedInOutbox)
            assertTrue(firstOutcome.deferredToFollowUpQueue)
            assertNull(firstOutcome.errorMessage)
            assertEquals(1, sendAttempts)
            assertNull(coordinator.chatState.value.lastFailedSendByCascadeId[cid])
            assertNull(coordinator.chatState.value.stepLoadErrorText)
            assertEquals(1, coordinator.chatState.value.stepsByCascadeId[cid]?.size)
            assertEquals(
                listOf("Follow up while executor is busy"),
                coordinator.orchestrationStore.state.value.queuedMessages.map { it.text },
            )
            val summaryAfterFirst = coordinator.syncState.value.summaries.first { it.cascadeId == cid }
            assertEquals(CortexStepStatus.IN_PROGRESS, summaryAfterFirst.status)
            assertTrue(coordinator.isCascadeActivelyStreaming(cid))

            val secondOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "Follow up while executor is busy",
                workspaceUri = "file:///Users/dev/sample-svc",
            )
            assertFalse(secondOutcome.dispatchedLive)
            assertFalse(secondOutcome.deferredToFollowUpQueue)
            assertEquals(
                "Previous message is still being processed. Wait a moment and tap Retry.",
                secondOutcome.errorMessage,
            )
            assertEquals(2, sendAttempts)
            assertNotNull(coordinator.chatState.value.lastFailedSendByCascadeId[cid])
            val summaryAfterSecond = coordinator.syncState.value.summaries.first { it.cascadeId == cid }
            assertEquals(CortexStepStatus.ERROR, summaryAfterSecond.status)
        }
    }

    @Test
    fun flushNextQueuedMessageIfIdleSkipsWhenWaitingApprovalGateIsPending() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "waiting-gate-flush-1"
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
            )
            coordinator.isVerificationMode = true
            coordinator.seedCachedSteps(
                cid,
                listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Run tests",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.WAITING,
                        requestedInteraction = RequestedInteraction(
                            kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                            rawSummary = "Confirm choice?",
                        ),
                    ),
                ),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid,
                    title = "Waiting Gate Test",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    status = CortexStepStatus.WAITING,
                    stepCount = 2,
                ),
            )
            coordinator.enqueueFollowUpMessage(cid, "Queued after question")
            assertEquals(1, coordinator.orchestrationStore.state.value.queuedMessages.size)

            val flushed = coordinator.flushNextQueuedMessageIfIdle(cascadeId = cid)
            assertNull(flushed)
            assertEquals(
                1,
                coordinator.orchestrationStore.state.value.queuedMessages.size,
                "Queued follow-up must remain queued while a WAITING interaction gate is pending",
            )
        }
    }
}
