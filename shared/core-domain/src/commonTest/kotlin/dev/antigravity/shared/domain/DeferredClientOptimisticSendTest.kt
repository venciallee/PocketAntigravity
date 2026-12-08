package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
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
}
