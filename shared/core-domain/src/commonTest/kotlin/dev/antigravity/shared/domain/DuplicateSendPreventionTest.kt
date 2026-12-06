package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DuplicateSendPreventionTest {

    @OptIn(ExperimentalEncodingApi::class)
    private fun extractInnerProxyJson(rawJspbBody: ByteArray): JsonObject {
        val outer = Json.parseToJsonElement(rawJspbBody.decodeToString()) as JsonArray
        val b64Payload = (outer[2] as JsonPrimitive).content
        val decoded = Base64.decode(b64Payload).decodeToString()
        return Json.parseToJsonElement(decoded) as JsonObject
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun okProxyCommandResponse(jsonBody: String = "{}"): String {
        val b64 = Base64.encode(jsonBody.encodeToByteArray())
        return """["$b64",[["content-type","application/json"]]]"""
    }

    @Test
    fun cloudRelaySanitizerPreservesClientMessageIdAndDeliveryStrategyAndEmitsStableId() = runTest {
        withContext(Dispatchers.Default) {
            val capturedPayloads = mutableListOf<JsonObject>()
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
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
                        capturedPayloads.add(extractInnerProxyJson(req.body.toByteArray()))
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
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Mid-turn Steer preserves both deliveryStrategy and clientMessageId over Cloud Relay
            client.sendUserCascadeMessage(
                cascadeId = "demo-cid-1",
                message = "steer follow-up",
                deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
                clientMessageId = "msg-idemp-kmp-1",
            )
            // 2. Standard turn (UNSPECIFIED) still emits a non-empty clientMessageId and omits UNSPECIFIED strategy
            client.sendUserCascadeMessage(
                cascadeId = "demo-cid-1",
                message = "regular follow-up",
                deliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
            )

            assertEquals(2, capturedPayloads.size)
            assertEquals("msg-idemp-kmp-1", (capturedPayloads[0]["clientMessageId"] as? JsonPrimitive)?.contentOrNull)
            assertEquals(
                "MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION",
                (capturedPayloads[0]["deliveryStrategy"] as? JsonPrimitive)?.contentOrNull,
            )
            val autoClientMsgId = (capturedPayloads[1]["clientMessageId"] as? JsonPrimitive)?.contentOrNull
            assertNotNull(autoClientMsgId, "Standard SendUserCascadeMessage must always include clientMessageId")
            assertTrue(autoClientMsgId.isNotBlank())
            assertNull(capturedPayloads[1]["deliveryStrategy"])
        }
    }

    @Test
    fun proxyCommand504DoesNotQueueInOutboxOrFailoverNonIdempotentSend() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)

            // 1. 504 ProxyCommand timeout & Gateway Timeout must NOT queue into Outbox while online
            assertFalse(
                chatStore.shouldQueueSendFailureInOutbox(
                    AntigravityRpcError.HttpError(504, "ProxyCommand/SendUserCascadeMessage timed out"),
                    isDeviceNetworkReachable = true,
                )
            )
            assertFalse(
                chatStore.shouldQueueSendFailureInOutbox(
                    AntigravityRpcError.HttpError(504, "504 Gateway Timeout"),
                    isDeviceNetworkReachable = true,
                )
            )
            assertTrue(
                chatStore.shouldQueueSendFailureInOutbox(
                    AntigravityRpcError.HttpError(503, "Desktop offline"),
                    isDeviceNetworkReachable = true,
                )
            )

            // 2. SendUserCascadeMessage must NOT blindly fail over to peer window on 504
            val hitTargets = mutableListOf<String>()
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuidA = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val uuidB = "a1b2c3d4-0002-4000-8000-000000000002-v2"
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val unique = req.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$uuidA",["demo-host-win1","2.38.0",true],1,[1740000000,0]],["$uuidB",["demo-host-win2","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") && unique == "SendUserCascadeMessage" -> {
                        val outer = Json.parseToJsonElement(req.body.toByteArray().decodeToString()) as JsonArray
                        hitTargets.add((outer[0] as JsonPrimitive).contentOrNull.orEmpty())
                        respond(
                            content = "Gateway Timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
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
                instanceId = uuidA,
                hostname = "demo-host-win1",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuidA",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(
                    cascadeId = "demo-cid-no-failover",
                    message = "single attempt only",
                )
            }
            assertEquals(listOf(uuidA), hitTargets, "Non-idempotent SendUserCascadeMessage must not fail over on 504")
        }
    }

    @Test
    fun sendFailureAfterLiveConfirmationAndOutboxReplayDeduplicateUsingServerStepsAndStableId() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "demo-cid-dedupe"
            val sentClientIds = mutableListOf<String?>()
            var mode = "dropAfterServerAccept"
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            chatStore.setActiveCascade(cid)
            chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 9,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                    )
                ),
            )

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
                        val inner = extractInnerProxyJson(req.body.toByteArray())
                        sentClientIds.add((inner["clientMessageId"] as? JsonPrimitive)?.contentOrNull)
                        when (mode) {
                            "dropAfterServerAccept" -> {
                                // Simulate server accepting step 10 and streaming it while unary response drops
                                chatStore.applyLiveSteps(
                                    cascadeId = cid,
                                    steps = listOf(
                                        CascadeStep(
                                            cascadeId = cid,
                                            stepIndex = 10,
                                            type = CortexStepType.USER_INPUT,
                                            status = CortexStepStatus.DONE,
                                            userInput = "how to test these requirements",
                                        )
                                    ),
                                )
                                throw RuntimeException("Software caused connection abort")
                            }
                            "dropBeforeServerAccept" -> throw RuntimeException("Software caused connection abort")
                            else -> respond(
                                content = okProxyCommandResponse(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetCascadeTrajectorySteps" -> {
                        val stepsJson = """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"already confirmed on server"}}]}"""
                        respond(
                            content = okProxyCommandResponse(stepsJson),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = okProxyCommandResponse(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val host = RemoteHostInstance(
                instanceId = uuid,
                hostname = "demo-mac-main",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$uuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=demo_sapisid; SID=demo_sid",
                relayApiKey = apiKey,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Live stream already confirmed step 10 before transport drop -> treated as delivered, NOT queued!
            val confirmedOutcome = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "how to test these requirements",
                isDeviceNetworkReachable = true,
                deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
            )
            assertTrue(confirmedOutcome.dispatchedLive)
            assertFalse(confirmedOutcome.queuedInOutbox)
            assertEquals(0, storage.loadPendingOutbox().size)
            assertEquals(1, sentClientIds.size)

            // 2. Genuine drop BEFORE server accepted -> queues in Outbox and replays with the SAME clientMessageId
            mode = "dropBeforeServerAccept"
            val queuedOutcome = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "genuine drop turn",
                isDeviceNetworkReachable = true,
                clientMessageId = "msg-stable-retry-1",
            )
            assertTrue(queuedOutcome.queuedInOutbox)
            assertEquals(1, storage.loadPendingOutbox().size)
            assertEquals("msg-stable-retry-1", sentClientIds.last())

            mode = "ok"
            val replayedCount = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, replayedCount)
            assertEquals(0, storage.loadPendingOutbox().size)
            assertEquals("msg-stable-retry-1", sentClientIds.last(), "Outbox replay must reuse the exact same clientMessageId")

            // 3. Orphaned outbox entry whose step IS already confirmed in server steps -> skipped with 0 sends!
            val sendsBeforeOrphan = sentClientIds.size
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-orphan-1",
                    cascadeId = cid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "how to test these requirements",
                    baselineMaxStepIndex = 9,
                    hasAttemptedLiveDispatch = true,
                    clientMessageId = "msg-orphan-1",
                )
            )
            val orphanReplayed = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, orphanReplayed)
            assertEquals(0, storage.loadPendingOutbox().size)
            assertEquals(sendsBeforeOrphan, sentClientIds.size, "Orphaned entry already on server must not send duplicate RPC")
        }
    }
}
