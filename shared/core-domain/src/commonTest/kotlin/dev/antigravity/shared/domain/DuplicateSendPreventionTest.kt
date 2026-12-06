package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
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
    fun retryLastFailedSendReusesExactOriginalClientMessageIdOverCloudRelay() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "demo-cid-retry-id"
            val sentClientIds = mutableListOf<String?>()
            var failFirst = true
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
                        if (failFirst) {
                            failFirst = false
                            respond(
                                content = "Gateway Timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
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
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            chatStore.setActiveCascade(cid)

            val firstOutcome = chatStore.sendMessage(
                client = client,
                cascadeId = cid,
                message = "retryable cloud prompt",
                isDeviceNetworkReachable = true,
                clientMessageId = "msg-stable-retry-1",
            )
            assertFalse(firstOutcome.dispatchedLive)
            assertFalse(firstOutcome.queuedInOutbox)
            assertEquals("msg-stable-retry-1", chatStore.state.value.lastFailedSendByCascadeId[cid]?.clientMessageId)

            val retryOutcome = chatStore.retryLastFailedSend(
                client = client,
                cascadeId = cid,
                isDeviceNetworkReachable = true,
            )
            assertNotNull(retryOutcome)
            assertTrue(retryOutcome.dispatchedLive)
            assertEquals(listOf<String?>("msg-stable-retry-1", "msg-stable-retry-1"), sentClientIds)
        }
    }

    @Test
    fun offlineOutboxMarksWasDispatchedOnlineOnRetryFailureAndProbesBeforeSecondRetry() = runTest {
        withContext(Dispatchers.Default) {
            val apiKey = "AI" + "zaSyDEDUPEVERIFY000000000000000000000"
            val uuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cid = "demo-cid-outbox-retry"
            val sentClientIds = mutableListOf<String?>()
            var serverHasCommittedStep = false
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
                        // Simulate server accepting turn right before transport fails with 503
                        serverHasCommittedStep = true
                        respond(
                            content = "Service Unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetCascadeTrajectorySteps" -> {
                        val rawWire = req.body.toByteArray().decodeToString()
                        if (rawWire.contains("application/proto")) {
                            // Force JSON fallback to verify non-protobuf hosts are also probed cleanly
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else if (serverHasCommittedStep) {
                            val stepsJson = """{"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE"},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"queued while offline"}}]}"""
                            respond(
                                content = okProxyCommandResponse(stepsJson),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = okProxyCommandResponse("""{"steps":[]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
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
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(storage)
            chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                    )
                ),
            )
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-offline-1",
                    cascadeId = cid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "queued while offline",
                    stepIndex = 1,
                    clientMessageId = "msg-offline-stable-1",
                    baselineMaxStepIndex = 0,
                    wasDispatchedOnline = false,
                )
            )

            // Retry #1: dispatches once, server accepts step 1 before 503 -> entry stays queued with wasDispatchedOnline = true
            val firstReplay = chatStore.replayPendingOutbox(client = client)
            assertEquals(0, firstReplay)
            assertEquals(listOf<String?>("msg-offline-stable-1"), sentClientIds)
            val persistedAfterFirst = storage.loadPendingOutbox()
            assertEquals(1, persistedAfterFirst.size)
            assertTrue(persistedAfterFirst[0].wasDispatchedOnline, "Failed replay must mark wasDispatchedOnline=true")
            assertEquals("msg-offline-stable-1", persistedAfterFirst[0].clientMessageId)

            // Retry #2: falls back to JSON server probe, sees step 1 already committed, removes outbox without duplicate send!
            val secondReplay = chatStore.replayPendingOutbox(client = client)
            assertEquals(1, secondReplay)
            assertEquals(listOf<String?>("msg-offline-stable-1"), sentClientIds, "Retry #2 must NOT send a duplicate once server has step 1")
            assertTrue(storage.loadPendingOutbox().isEmpty())
        }
    }
}
