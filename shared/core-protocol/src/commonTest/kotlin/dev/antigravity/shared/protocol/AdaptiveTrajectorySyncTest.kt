package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.ThinkingEffortLevel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptiveTrajectorySyncTest {

    private data class RecordedRequest(
        val path: String,
        val contentType: String,
        val bodyBytes: ByteArray,
    ) {
        val bodyText: String get() = bodyBytes.decodeToString()
        val isProto: Boolean get() = contentType.contains("application/proto", ignoreCase = true)
        val isJson: Boolean get() = contentType.contains("application/json", ignoreCase = true)
    }

    private fun testHost(instanceId: String = "mac-local-1"): RemoteHostInstance = RemoteHostInstance(
        instanceId = instanceId,
        hostname = "MacBook-Pro-Test",
        channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "https://127.0.0.1:42100",
        isOnline = true,
    )

    private fun encodeLd(fieldNumber: Int, payload: ByteArray): ByteArray {
        val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong())
        val len = ProtobufStepCodec.encodeVarint(payload.size.toULong())
        return tag + len + payload
    }

    private fun encodeVarintField(fieldNumber: Int, value: Int): ByteArray {
        val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 0).toULong())
        val v = ProtobufStepCodec.encodeVarint(value.toULong())
        return tag + v
    }

    private fun buildBinaryPlannerSteps(count: Int): ByteArray {
        val out = ArrayList<Byte>()
        for (i in 0 until count) {
            val stepBytes = if (i % 2 == 0) {
                encodeVarintField(1, 14) + // USER_INPUT
                    encodeVarintField(4, 3) + // DONE
                    encodeLd(19, encodeLd(1, "User prompt #$i".encodeToByteArray()))
            } else {
                encodeVarintField(1, 15) + // PLANNER_RESPONSE
                    encodeVarintField(4, 3) + // DONE
                    encodeLd(20, encodeLd(1, "Planner answer #$i".encodeToByteArray()))
            }
            out.addAll(encodeLd(1, stepBytes).toList())
        }
        return out.toByteArray()
    }

    private fun buildJsonStepsPayload(
        indices: IntRange,
        truncatedAt: Int? = null,
    ): String = buildJsonObject {
        put(
            "steps",
            buildJsonArray {
                for (i in indices) {
                    add(
                        buildJsonObject {
                            put("stepIndex", i)
                            put("type", "CORTEX_STEP_TYPE_PLANNER_RESPONSE")
                            put("status", "CORTEX_STEP_STATUS_DONE")
                            put("plannerResponse", buildJsonObject { put("response", "JSON step #$i") })
                        }
                    )
                }
            },
        )
        if (truncatedAt != null) {
            put("truncatedAt", truncatedAt)
        }
    }.toString()

    @Test
    fun testLocalDirectHostDefaultsToBinaryProtobufWithZeroJsonCalls() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val protoPayload = buildBinaryPlannerSteps(count = 4)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            assertTrue(ct.contains("application/proto"), "Local direct host must default to application/proto, got $ct")
            respond(
                content = protoPayload,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/proto"),
            )
        }

        val client = AntigravityKmpRpcClient(
            host = testHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val steps = client.fetchAllTrajectorySteps(cascadeId = "cas-local-1", knownStepCount = 4)
        assertEquals(4, steps.size)
        assertEquals(CortexStepType.USER_INPUT, steps[0].type)
        assertEquals("User prompt #0", steps[0].userInput)
        assertEquals(CortexStepType.PLANNER_RESPONSE, steps[3].type)
        assertEquals("Planner answer #3", steps[3].plannerResponse?.response)

        assertEquals(1, recorded.count { it.isProto })
        assertEquals(0, recorded.count { it.isJson })
    }

    @Test
    fun testBinaryProtobufUnknownWireInteractionAndUnknownStepTypeTriggerTargetedJsonRepair() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val json = Json { ignoreUnknownKeys = true }

        val step0 = encodeVarintField(1, 14) +
            encodeVarintField(4, 3) +
            encodeLd(19, encodeLd(1, "Render topology & deploy".encodeToByteArray()))
        val step1UnknownType = encodeVarintField(1, 199) +
            encodeVarintField(4, 3) +
            encodeLd(199, encodeLd(1, "Wire canvas preview".encodeToByteArray()))
        val step2UnknownWaitingInteraction = encodeVarintField(1, 15) +
            encodeVarintField(4, 9) + // WAITING
            encodeLd(20, encodeLd(1, "Cluster deploy awaiting approval".encodeToByteArray())) +
            encodeLd(56, encodeLd(99, encodeLd(1, "Approve canary rollout".encodeToByteArray())))

        val protoPayload = encodeLd(1, step0) + encodeLd(1, step1UnknownType) + encodeLd(1, step2UnknownWaitingInteraction)

        // Sanity-check raw binary decoding before repair
        val rawDecoded = ProtobufStepCodec.decodeStepsResponse(protoPayload, cascadeId = "cas-forward")
        assertEquals(3, rawDecoded.size)
        assertEquals(CortexStepType.UNSPECIFIED, rawDecoded[1].type)
        assertEquals("STEP_TYPE_199", rawDecoded[1].rawTypeName)
        assertEquals("Wire canvas preview", rawDecoded[1].fallbackSummary)
        assertTrue(rawDecoded[1].isUnrecognizedForwardStep)
        assertTrue(rawDecoded[1].hasRenderableChatContent)
        assertEquals(99, rawDecoded[2].requestedInteraction?.rawWireFieldNumber)
        assertTrue(rawDecoded[2].requestedInteraction?.isUnrecognizedWireMember == true)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                respond(
                    content = protoPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                val reqObj = json.parseToJsonElement(bytes.decodeToString()) as JsonObject
                val offset = (reqObj["stepOffset"] as? JsonPrimitive)?.intOrNull
                val jsonBody = when (offset) {
                    1 -> """
                        {
                          "steps": [
                            {
                              "stepIndex": 1,
                              "type": "CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER",
                              "status": "CORTEX_STEP_STATUS_DONE",
                              "futureCanvasRender": {
                                "title": "Interactive 3D architecture canvas"
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                    2 -> """
                        {
                          "steps": [
                            {
                              "stepIndex": 2,
                              "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                              "status": "CORTEX_STEP_STATUS_WAITING",
                              "plannerResponse": { "response": "Cluster deploy awaiting approval" },
                              "requestedInteraction": {
                                "futureClusterDeploy": {
                                  "summary": "Deploy canary cluster to us-west1"
                                }
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                    else -> """{"steps":[]}"""
                }
                respond(
                    content = jsonBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost(),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val repaired = client.fetchAllTrajectorySteps(cascadeId = "cas-forward", knownStepCount = 3)
        assertEquals(3, repaired.size)

        // Verify exactly 1 binary fetch + 2 targeted stepOffset JSON repairs (offsets 1 and 2)
        assertEquals(1, recorded.count { it.isProto })
        val jsonRequests = recorded.filter { it.isJson }
        assertEquals(2, jsonRequests.size)
        val requestedOffsets = jsonRequests.map { req ->
            val obj = json.parseToJsonElement(req.bodyText) as JsonObject
            (obj["stepOffset"] as? JsonPrimitive)?.intOrNull
        }
        assertEquals(listOf(1, 2), requestedOffsets)

        // Step 1 recovered real step type name + summary
        assertEquals(CortexStepType.UNSPECIFIED, repaired[1].type)
        assertEquals("CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER", repaired[1].rawTypeName)
        assertEquals("Interactive 3D architecture canvas", repaired[1].fallbackSummary)
        assertTrue(repaired[1].isUnrecognizedForwardStep)
        assertTrue(repaired[1].hasRenderableChatContent)

        // Step 2 recovered exact rawMemberKey + cleared rawWireFieldNumber
        val interaction = repaired[2].requestedInteraction
        assertNotNull(interaction)
        assertEquals(RequestedInteraction.MemberKind.APPROVAL_INTERACTION, interaction.kind)
        assertEquals("futureClusterDeploy", interaction.rawMemberKey)
        assertEquals("Deploy canary cluster to us-west1", interaction.rawSummary)
        assertNull(interaction.rawWireFieldNumber)
        assertFalse(interaction.isUnrecognizedWireMember)
    }

    @Test
    fun testHttp415FallsBackToJsonCachesUnsupportedAndVersionUpgradeResetsCapabilities() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        var rejectProtobuf = true

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                if (rejectProtobuf) {
                    respond(
                        content = "Unsupported Media Type: application/proto",
                        status = HttpStatusCode.UnsupportedMediaType,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                } else {
                    respond(
                        content = buildBinaryPlannerSteps(count = 2),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                    )
                }
            } else {
                respond(
                    content = buildJsonStepsPayload(0 until 2, truncatedAt = 80),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("mac-legacy-415"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        client.updateReportedHostVersion("2.33.0")

        // Fetch 1: tries application/proto -> HTTP 415 -> falls back to JSON + learns ceiling 80
        val firstSteps = client.fetchAllTrajectorySteps(cascadeId = "cas-legacy", knownStepCount = 2)
        assertEquals(2, firstSteps.size)
        assertTrue(client.isBinaryProtobufStepsUnsupported())
        assertEquals(80, client.learnedJsonStepCeiling())
        assertEquals(1, recorded.count { it.isProto })
        assertEquals(1, recorded.count { it.isJson })

        // Same version must NOT reset cached capabilities
        client.updateReportedHostVersion("2.33.0")
        assertTrue(client.isBinaryProtobufStepsUnsupported())
        assertEquals(80, client.learnedJsonStepCeiling())

        // Fetch 2: makes 0 application/proto requests
        recorded.clear()
        val secondSteps = client.fetchAllTrajectorySteps(cascadeId = "cas-legacy", knownStepCount = 2)
        assertEquals(2, secondSteps.size)
        assertEquals(0, recorded.count { it.isProto })
        assertEquals(1, recorded.count { it.isJson })

        // Host upgrade to 2.35.0 resets BOTH binaryProtobufStepsUnsupported and learnedJsonStepCeiling
        client.updateReportedHostVersion("2.35.0")
        assertFalse(client.isBinaryProtobufStepsUnsupported())
        assertNull(client.learnedJsonStepCeiling())

        // Fetch 3 after upgrade re-probes binary Protobuf cleanly
        rejectProtobuf = false
        recorded.clear()
        val upgradedSteps = client.fetchAllTrajectorySteps(cascadeId = "cas-legacy", knownStepCount = 2)
        assertEquals(2, upgradedSteps.size)
        assertEquals(1, recorded.count { it.isProto })
        assertEquals(0, recorded.count { it.isJson })
    }

    @Test
    fun testCloudArbitraryTruncatedAtLearnsCeilingAndAppliesLearnedFastPath() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val json = Json { ignoreUnknownKeys = true }
        val proto260 = buildBinaryPlannerSteps(count = 260)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                return@MockEngine respond(
                    content = """{"code":"unimplemented","message":"unknown method StreamAgentStateUpdates"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                respond(
                    content = proto260,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                val reqObj = json.parseToJsonElement(bytes.decodeToString()) as JsonObject
                val cid = (reqObj["cascadeId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val body = if (cid == "v1/cas-cloud-240") {
                    buildJsonStepsPayload(0 until 10, truncatedAt = 240)
                } else {
                    buildJsonStepsPayload(0 until 100)
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("cloud-proxy-1"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        // Fetch 1: Cloud session hits truncatedAt=240 -> learns ceiling 240 & upgrades to Protobuf
        val firstSteps = client.fetchAllTrajectorySteps(cascadeId = "v1/cas-cloud-240", knownStepCount = 0)
        assertEquals(260, firstSteps.size)
        assertEquals(240, client.learnedJsonStepCeiling())
        assertEquals(1, recorded.count { it.isJson })
        assertEquals(1, recorded.count { it.isProto })

        // Fetch 2: knownStepCount=250 (>= 240) skips JSON completely and goes straight to Protobuf
        recorded.clear()
        val largeSteps = client.fetchAllTrajectorySteps(cascadeId = "v1/cas-cloud-240", knownStepCount = 250)
        assertEquals(260, largeSteps.size)
        assertEquals(0, recorded.count { it.isJson })
        assertEquals(1, recorded.count { it.isProto })

        // Fetch 3: knownStepCount=100 (< 240) stays on JSON with 0 Protobuf calls
        recorded.clear()
        val smallSteps = client.fetchAllTrajectorySteps(cascadeId = "v1/cas-cloud-small", knownStepCount = 100)
        assertEquals(100, smallSteps.size)
        assertEquals(1, recorded.count { it.isJson })
        assertEquals(0, recorded.count { it.isProto })
    }

    @Test
    fun testCloudSilentPaginationStallLearnsCeilingAndUpgradesToProtobuf() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val json = Json { ignoreUnknownKeys = true }
        val proto12 = buildBinaryPlannerSteps(count = 12)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                return@MockEngine respond(
                    content = """{"code":"unimplemented","message":"unknown method StreamAgentStateUpdates"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                respond(
                    content = proto12,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                val reqObj = json.parseToJsonElement(bytes.decodeToString()) as JsonObject
                val offset = (reqObj["stepOffset"] as? JsonPrimitive)?.intOrNull ?: 0
                val body = if (offset == 0) {
                    buildJsonStepsPayload(0 until 5)
                } else {
                    """{"steps":[]}"""
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("cloud-stall-host"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val steps = client.fetchAllTrajectorySteps(cascadeId = "v1/cas-stall", knownStepCount = 12)
        assertEquals(12, steps.size)
        assertEquals(5, client.learnedJsonStepCeiling())
        assertEquals(2, recorded.count { it.isJson }) // offset=0 (5 steps) + offset=5 ([])
        assertEquals(1, recorded.count { it.isProto })
    }

    @Test
    fun testHttp413PayloadTooLargeOnJsonUpgradesToProtobufAndLearnsCeiling() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val proto150 = buildBinaryPlannerSteps(count = 150)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                return@MockEngine respond(
                    content = """{"code":"unimplemented","message":"unknown method StreamAgentStateUpdates"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                respond(
                    content = proto150,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                respond(
                    content = "Payload Too Large: JSON response exceeds server limit",
                    status = HttpStatusCode.PayloadTooLarge,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("cloud-413-host"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val steps = client.fetchAllTrajectorySteps(cascadeId = "v1/cas-413", knownStepCount = 150)
        assertEquals(150, steps.size)
        assertEquals(150, client.learnedJsonStepCeiling())
        assertEquals(1, recorded.count { it.isJson })
        assertEquals(1, recorded.count { it.isProto })
    }

    private fun encodeJspbProxyResponse(jsonPayload: String): String {
        val b64 = jsonPayload.encodeToByteArray().toByteString().base64()
        return """["$b64",[["content-type","application/json"]]]"""
    }

    private fun decodeProxyCommandInner(bodyText: String): Triple<String, String, String> {
        val arr = Json.parseToJsonElement(bodyText) as kotlinx.serialization.json.JsonArray
        val targetUuid = (arr[0] as JsonPrimitive).content
        val rpcPath = (arr[1] as JsonPrimitive).content
        val b64Payload = (arr[2] as JsonPrimitive).content
        val payloadText = CloudRelayJspbCodec.decodeBase64Flexible(b64Payload)?.decodeToString().orEmpty()
        return Triple(targetUuid, rpcPath, payloadText)
    }

    @Test
    fun testCloudRelayDormantHistoricalCloudTrajectoryWakesViaBareLoadTrajectoryAndSkipsExtraListInstances() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val wokenIds = mutableSetOf<String>()
            var listInstancesCalls = 0
            val loadPayloads = mutableListOf<JsonObject>()
            val json = Json { ignoreUnknownKeys = true }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> {
                        listInstancesCalls += 1
                        respond(
                            content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val (_, rpcPath, payloadText) = decodeProxyCommandInner(bytes.decodeToString())
                        val method = rpcPath.substringAfterLast('/')
                        val reqObj = json.parseToJsonElement(payloadText) as JsonObject
                        val cid = (reqObj["cascadeId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        when (method) {
                            "LoadTrajectory" -> {
                                loadPayloads.add(reqObj)
                                when {
                                    "backend" in reqObj -> respond(
                                        content = """[3,"invalid_argument: unknown field \"backend\""]""",
                                        status = HttpStatusCode.BadRequest,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    "backendType" in reqObj -> respond(
                                        content = """[3,"invalid_argument: unknown field \"backendType\""]""",
                                        status = HttpStatusCode.BadRequest,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    else -> {
                                        wokenIds.add(cid)
                                        respond(
                                            content = encodeJspbProxyResponse("{}"),
                                            status = HttpStatusCode.OK,
                                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                        )
                                    }
                                }
                            }
                            "GetCascadeTrajectorySteps" -> {
                                if (cid in wokenIds) {
                                    respond(
                                        content = encodeJspbProxyResponse(buildJsonStepsPayload(0 until 3)),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = """[5,"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)"]""",
                                        status = HttpStatusCode.NotFound,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val cloudRelayHost = RemoteHostInstance(
                instanceId = instanceUuid,
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                isOnline = true,
            )
            val client = AntigravityKmpRpcClient(
                host = cloudRelayHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps1 = client.fetchAllTrajectorySteps(
                cascadeId = "v1/sync-mobile-concept",
                knownStepCount = 3,
                isCloud = true,
            )
            assertEquals(3, steps1.size)
            assertEquals(1, listInstancesCalls, "Trajectory-level 404 must not trigger extra ListInstances RTTs")
            assertEquals(3, loadPayloads.size, "First dormant Cloud wake probes backend -> backendType -> bare {cascadeId}")
            assertFalse("backend" in loadPayloads.last())
            assertFalse("backendType" in loadPayloads.last())

            // Second dormant Cloud chat reuses cached bare `{cascadeId}` variant on the very first LoadTrajectory call
            loadPayloads.clear()
            val steps2 = client.fetchAllTrajectorySteps(
                cascadeId = "v1/sync-mobile-concept-2",
                knownStepCount = 3,
                isCloud = true,
            )
            assertEquals(3, steps2.size)
            assertEquals(1, loadPayloads.size, "Subsequent dormant Cloud wakes must reuse learned bare {cascadeId} in 1 RTT")
            assertEquals(1, listInstancesCalls)
        }
    }

    @Test
    fun testCloudRelayFallbackToGetCascadeTrajectoryWhenStepsReturns404() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val json = Json { ignoreUnknownKeys = true }
            var getTrajectoryCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val (_, rpcPath, payloadText) = decodeProxyCommandInner(bytes.decodeToString())
                        val method = rpcPath.substringAfterLast('/')
                        val reqObj = runCatching { json.parseToJsonElement(payloadText) as? JsonObject }.getOrNull()
                        when (method) {
                            "GetCascadeTrajectorySteps" -> respond(
                                content = """[5,"not_found: trajectory not found (error ID: abc123)"]""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "LoadTrajectory" -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "GetCascadeTrajectory" -> {
                                getTrajectoryCalls += 1
                                if (reqObj != null && "backend" in reqObj) {
                                    respond(
                                        content = """[3,"invalid_argument: unknown field \"backend\""]""",
                                        status = HttpStatusCode.BadRequest,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    val wrapped = """{"trajectory":${buildJsonStepsPayload(0 until 2)}}"""
                                    respond(
                                        content = encodeJspbProxyResponse(wrapped),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = "v1/fallback-traj",
                knownStepCount = 2,
                isCloud = true,
            )
            assertEquals(2, steps.size)
            assertTrue(getTrajectoryCalls >= 2, "Should self-heal unknown backend and recover via GetCascadeTrajectory")
        }
    }

    @Test
    fun testLocalDormantTrajectoryWakesOnBinaryProtobuf404NotFound() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        var woken = false
        val protoPayload = buildBinaryPlannerSteps(count = 4)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            when {
                request.url.encodedPath.endsWith("/LoadTrajectory") -> {
                    woken = true
                    respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                request.url.encodedPath.endsWith("/GetCascadeTrajectorySteps") && ct.contains("application/proto") -> {
                    if (woken) {
                        respond(
                            content = protoPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                        )
                    } else {
                        respond(
                            content = """{"code":"not_found","message":"trajectory not found"}""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                else -> respond("""{"steps":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("mac-dormant-local"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        val steps = client.fetchAllTrajectorySteps(cascadeId = "cas-dormant-local", knownStepCount = 4)
        assertEquals(4, steps.size)
        assertEquals(2, recorded.count { it.isProto }, "Should retry Binary Protobuf directly after waking")
        assertEquals(1, recorded.count { it.path.endsWith("/LoadTrajectory") })
        assertEquals(0, recorded.count { it.path.endsWith("/GetCascadeTrajectorySteps") && it.isJson })
    }

    @Test
    fun testCloudJetboxSummariesPreserveCloudFlagForUuidSessionsAndFilterLocalFileUris() {
        val event = buildJsonObject {
            put(
                "updates",
                buildJsonObject {
                    put(
                        "9f2b14a1-4c22-4a91-9e12-1234567890ab",
                        buildJsonObject {
                            put("summary", "Sync Antigravity Mobile Concept")
                            put("status", "CASCADE_RUN_STATUS_IDLE")
                            put("stepCount", 42)
                        },
                    )
                    put(
                        "local-echoed-chat",
                        buildJsonObject {
                            put("summary", "Local workspace chat")
                            put("status", "CASCADE_RUN_STATUS_IDLE")
                            put("stepCount", 5)
                            put(
                                "workspaces",
                                buildJsonArray {
                                    add(buildJsonObject { put("workspaceFolderAbsoluteUri", "file:///Users/dev/local-repo") })
                                },
                            )
                        },
                    )
                },
            )
        }

        val decoded = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
            obj = event,
            nowEpochMs = 1_750_000_000_000L,
            forceCloud = true,
            originInstanceUuid = "inst-1",
            originHostName = "Antigravity",
        )
        assertEquals(1, decoded.summaries.size)
        val cloudItem = decoded.summaries.first()
        assertEquals("9f2b14a1-4c22-4a91-9e12-1234567890ab", cloudItem.cascadeId)
        assertTrue(cloudItem.isCloud)
        assertEquals("Antigravity", cloudItem.originHostName)
    }

    @Test
    fun testProtocolCompatibilityEngineBoqParsingTrajectory404AndUserFacingError() {
        val boqUnknownBackend = """[3,"invalid_argument: unknown field \"backend\""]"""
        assertEquals("backend", ProtocolCompatibilityEngine.extractUnknownProtoFieldName(boqUnknownBackend))

        val boqNotFound = """[5,"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)"]"""
        assertTrue(ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(404, boqNotFound))
        assertFalse(
            ProtocolCompatibilityEngine.isMethodUnimplementedResponse(404, boqNotFound),
            "Trajectory-level 404 must never be classified as method-unimplemented",
        )
        assertTrue(
            ProtocolCompatibilityEngine.isMethodUnimplementedResponse(
                404,
                """{"code":"unimplemented","message":"unknown method SendSideQuestion"}""",
            )
        )

        val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRpcError.HttpError(404, boqNotFound)
        )
        assertFalse(formatted.contains("HTTP 404: HTTP 404:"), "Must never double HTTP status prefix")
        assertFalse(formatted.contains("[5,"), "Must unwrap Boq JSPB array envelope")
        assertTrue(formatted.contains("not_found: trajectory not found"))
    }

    @Test
    fun testCloudStreamAgentStateUpdatesLoadsActiveCloudTrajectoryWhenLegacyStepsReturns404() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/356aa3f9-503f-447a-8319-3e1baae4c634"
            var streamCalls = 0
            var proxyCommandCalls = 0

            val metaFrameJson = """{"update":{"conversationId":"$cloudCascadeId","status":"CASCADE_RUN_STATUS_RUNNING"}}"""
            val stepsFrameJson = """{"update":{"conversationId":"$cloudCascadeId","status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"聊天记录加载优化建议"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"正在分析聊天记录加载路径..."}}]}}}}"""
            val connectStreamBytes = ConnectEnvelope.encode(metaFrameJson.encodeToByteArray()) +
                ConnectEnvelope.encode(stepsFrameJson.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val boqChunk = """["${connectStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamCalls += 1
                        respond(
                            content = boqChunk,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyCommandCalls += 1
                        respond(
                            content = """[5,"not_found: trajectory not found (error ID: 356aa3f9503f447a83193e1baae4c634)"]""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cloudCascadeId,
                knownStepCount = 2,
                isCloud = true,
            )
            assertEquals(2, steps.size)
            assertEquals(0, steps[0].stepIndex)
            assertEquals("聊天记录加载优化建议", steps[0].userInput)
            assertEquals(1, steps[1].stepIndex)
            assertEquals("正在分析聊天记录加载路径...", steps[1].plannerResponse?.response)
            assertEquals(1, streamCalls)
            assertEquals(0, proxyCommandCalls, "Cloud StreamAgentStateUpdates primary path must succeed without calling legacy ProxyCommand")
        }
    }

    @Test
    fun testLocalTrajectoryFallsBackToStreamAgentStateUpdatesWhenLegacyStepsReturns404() = runTest {
        withContext(Dispatchers.Default) {
            val localCid = "cas-local-sqlite-234"
            val frame1Json = """{"update":{"conversationId":"$localCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Inspect live turn"}}]}}}}"""
            val frame2Json = """{"update":{"conversationId":"$localCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Recovered via StreamAgentStateUpdates"}}]}}}}"""
            val streamBytes = ConnectEnvelope.encode(frame1Json.encodeToByteArray()) +
                ConnectEnvelope.encode(frame2Json.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)

            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                    respond(
                        content = streamBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                } else {
                    respond(
                        content = """{"code":"not_found","message":"trajectory not found"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val client = AntigravityKmpRpcClient(
                host = testHost("mac-local-stream-fallback"),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = localCid,
                knownStepCount = 2,
                isCloud = false,
            )
            assertEquals(2, steps.size)
            assertEquals(0, steps[0].stepIndex)
            assertEquals("Inspect live turn", steps[0].userInput)
            assertEquals(1, steps[1].stepIndex)
            assertEquals("Recovered via StreamAgentStateUpdates", steps[1].plannerResponse?.response)
        }
    }

    @Test
    fun testDecodeAgentStateStepsUpdateHandlesSparseIndicesAndSnakeCase() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = json.parseToJsonElement(
            """
            {
              "update": {
                "status": "CASCADE_RUN_STATUS_RUNNING",
                "main_trajectory_update": {
                  "steps_update": {
                    "indices": [2, 5],
                    "total_length": 6,
                    "steps": [
                      {"type": "CORTEX_STEP_TYPE_USER_INPUT", "status": "CORTEX_STEP_STATUS_DONE", "userInput": {"text": "Second turn"}},
                      {"type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "plannerResponse": {"response": "Fifth step answer"}}
                    ]
                  }
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(raw, cascadeId = "v1/sparse")
        assertTrue(decoded.hasMainTrajectoryUpdate)
        assertEquals(6, decoded.totalLength)
        assertEquals(2, decoded.steps.size)
        assertEquals(2, decoded.steps[0].stepIndex)
        assertEquals("Second turn", decoded.steps[0].userInput)
        assertEquals(5, decoded.steps[1].stepIndex)
        assertEquals("Fifth step answer", decoded.steps[1].plannerResponse?.response)
    }

    @Test
    fun testSendUserCascadeMessageWakesDormantTrajectoryOnSessionNotFound() = runTest {
        withContext(Dispatchers.Default) {
            val wokenIds = mutableSetOf<String>()
            var sendAttempts = 0
            var loadCalls = 0
            val json = Json { ignoreUnknownKeys = true }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                val reqObj = runCatching { json.parseToJsonElement(bytes.decodeToString()) as JsonObject }.getOrNull()
                val cid = (reqObj?.get("cascadeId") as? JsonPrimitive)?.contentOrNull.orEmpty()
                when {
                    path.endsWith("/LoadTrajectory") -> {
                        loadCalls += 1
                        wokenIds.add(cid)
                        respond(
                            content = "{}",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        sendAttempts += 1
                        if (cid in wokenIds) {
                            respond(
                                content = "{}",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """{"code":"not_found","message":"session not found"}""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = testHost("mac-wake-send"),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )

            client.sendUserCascadeMessage(
                cascadeId = "cas-dormant-send",
                message = "Who is the most violent",
            )
            assertEquals(1, loadCalls, "Expected LoadTrajectory wake call on session not found")
            assertEquals(2, sendAttempts, "Expected retry after LoadTrajectory wake")
        }
    }

    @Test
    fun testSendUserCascadeMessageOverCloudRelayProbesPeerInstanceAndPinsTarget() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "inst-primary-aaaa"
            val peerUuid = "inst-peer-bbbb"
            val cloudCascadeId = "v1/cloud-peer-pinned"
            val wokenOnPeer = mutableSetOf<String>()
            val sendTargets = mutableListOf<String>()
            val cancelTargets = mutableListOf<String>()
            val json = Json { ignoreUnknownKeys = true }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$primaryUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]],["$peerUuid",["Studio Cloud Relay","2.34.0",true],1,[1740000001,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val (targetUuid, rpcPath, payloadText) = decodeProxyCommandInner(bytes.decodeToString())
                        val method = rpcPath.substringAfterLast('/')
                        val reqObj = json.parseToJsonElement(payloadText) as JsonObject
                        val cid = (reqObj["cascadeId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        when (method) {
                            "LoadTrajectory" -> {
                                if (targetUuid == peerUuid) {
                                    wokenOnPeer.add(cid)
                                    respond(
                                        content = encodeJspbProxyResponse("{}"),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = """[5,"not_found: session not found"]""",
                                        status = HttpStatusCode.NotFound,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            "SendUserCascadeMessage" -> {
                                sendTargets.add(targetUuid)
                                if (targetUuid == peerUuid && cid in wokenOnPeer) {
                                    respond(
                                        content = encodeJspbProxyResponse("{}"),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = """[5,"not_found: trajectory not found"]""",
                                        status = HttpStatusCode.NotFound,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            "CancelCascadeInvocation" -> {
                                cancelTargets.add(targetUuid)
                                respond(
                                    content = encodeJspbProxyResponse("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = primaryUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            // First send hits primary -> not_found -> wakes/probes peer -> succeeds & pins peerUuid
            client.sendUserCascadeMessage(
                cascadeId = cloudCascadeId,
                message = "First message",
                isCloud = true,
            )
            assertTrue(peerUuid in sendTargets, "Expected peer relay instance to handle Cloud send")

            // Subsequent send & cancel should route directly to pinned peerUuid without hitting primary
            sendTargets.clear()
            client.sendUserCascadeMessage(
                cascadeId = cloudCascadeId,
                message = "Second message",
                isCloud = true,
            )
            client.cancelCascadeInvocation(cloudCascadeId)
            assertEquals(listOf(peerUuid), sendTargets, "Subsequent send must use pinned peer instance directly")
            assertEquals(listOf(peerUuid), cancelTargets, "Cancel must use pinned peer instance directly")
        }
    }

    @Test
    fun testStartCascadeOverCloudRelayOmitsClientIdAndNegotiatesBackendType() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-start-01"
            val startPayloads = mutableListOf<JsonObject>()
            val json = Json { ignoreUnknownKeys = true }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val (_, rpcPath, payloadText) = decodeProxyCommandInner(bytes.decodeToString())
                        val method = rpcPath.substringAfterLast('/')
                        val reqObj = json.parseToJsonElement(payloadText) as JsonObject
                        if (method == "StartCascade") {
                            startPayloads.add(reqObj)
                            if ("backend" in reqObj) {
                                respond(
                                    content = """[3,"invalid_argument: unknown field \"backend\""]""",
                                    status = HttpStatusCode.BadRequest,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            } else {
                                respond(
                                    content = encodeJspbProxyResponse("""{"cascadeId":"v1/cloud-minted-99"}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        } else {
                            respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val minted = client.startCascade(
                workspaceUri = "cloud://sample_app_ai",
                isCloud = true,
                cloudProjectId = "cp-sample-app",
            )
            assertEquals("v1/cloud-minted-99", minted)
            assertTrue(startPayloads.isNotEmpty())
            assertTrue(startPayloads.none { "cascadeId" in it }, "Cloud Relay StartCascade must not send client-invented cascadeId")
            assertEquals("BACKEND_TYPE_REMOTE_AICODE", (startPayloads.last()["backendType"] as? JsonPrimitive)?.contentOrNull)
        }
    }

    @Test
    fun testSendErrorFormattingRecognizesSessionNotFoundAndIsIdempotent() {
        assertTrue(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                404,
                """{"code":"not_found","message":"session not found"}""",
            ),
        )
        assertTrue(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                404,
                "agent state for cas-123 not found",
            ),
        )
        assertFalse(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                401,
                "Google sign-in session not found",
            ),
        )

        val err = AntigravityRpcError.HttpError(
            statusCode = 404,
            body = """[5,"not_found: session not found"]""",
        )
        val formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(err)
        assertTrue(formatted.contains("This conversation was not found on this host"))
        assertTrue(formatted.contains("session not found"))
        assertTrue(formatted.contains("Tap Retry or start a new chat."))

        // Re-formatting an already formatted user-facing message must NOT add "HTTP 500:" prefix
        val reWrapped = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRpcError.HttpError(500, formatted),
        )
        assertEquals(formatted, reWrapped)
        assertFalse(reWrapped.contains("HTTP 500"))
    }

    @Test
    fun testSingleSliceJsonRepairReusesTailStepsAndCachesRepairedSteps() = runTest {
        val recorded = mutableListOf<RecordedRequest>()
        val json = Json { ignoreUnknownKeys = true }

        val step0 = encodeVarintField(1, 14) +
            encodeVarintField(4, 3) +
            encodeLd(19, encodeLd(1, "Open dashboard".encodeToByteArray()))
        val step1Unknown = encodeVarintField(1, 991) +
            encodeVarintField(4, 3) +
            encodeLd(91, "future-canvas-1".encodeToByteArray())
        val step2Unknown = encodeVarintField(1, 992) +
            encodeVarintField(4, 3) +
            encodeLd(92, "future-canvas-2".encodeToByteArray())
        val binaryPayload = encodeLd(1, step0) + encodeLd(1, step1Unknown) + encodeLd(1, step2Unknown)

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            recorded.add(RecordedRequest(request.url.encodedPath, ct, bytes))

            if (ct.contains("application/proto")) {
                respond(
                    content = binaryPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                val reqObj = json.parseToJsonElement(bytes.decodeToString()) as JsonObject
                val offset = (reqObj["stepOffset"] as? JsonPrimitive)?.intOrNull ?: 0
                val tailSteps = buildJsonArray {
                    if (offset <= 1) {
                        add(
                            buildJsonObject {
                                put("type", "CORTEX_STEP_TYPE_FUTURE_WIDGET_A")
                                put("status", "CORTEX_STEP_STATUS_DONE")
                                put("futureWidgetA", buildJsonObject { put("summary", "Widget A repaired") })
                            },
                        )
                    }
                    if (offset <= 2) {
                        add(
                            buildJsonObject {
                                put("type", "CORTEX_STEP_TYPE_FUTURE_WIDGET_B")
                                put("status", "CORTEX_STEP_STATUS_DONE")
                                put("futureWidgetB", buildJsonObject { put("summary", "Widget B repaired") })
                            },
                        )
                    }
                }
                respond(
                    content = buildJsonObject { put("steps", tailSteps) }.toString(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("mac-repair-reuse"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        // First fetch: 1 binary RPC + ONLY 1 JSON repair RPC (offset 1 returns [step1, step2] reused for step 2!)
        val first = client.fetchAllTrajectorySteps(cascadeId = "cas-reuse", knownStepCount = 3)
        assertEquals(3, first.size)
        assertEquals("CORTEX_STEP_TYPE_FUTURE_WIDGET_A", first[1].rawTypeName)
        assertEquals("Widget A repaired", first[1].fallbackSummary)
        assertEquals("CORTEX_STEP_TYPE_FUTURE_WIDGET_B", first[2].rawTypeName)
        assertEquals("Widget B repaired", first[2].fallbackSummary)
        assertEquals(1, recorded.count { it.isProto })
        assertEquals(1, recorded.count { it.isJson }, "Tail slice from offset=1 must satisfy both step 1 and step 2 in 1 RTT")

        // Second fetch: repaired steps are cached -> 0 JSON repair RPCs
        recorded.clear()
        val second = client.fetchAllTrajectorySteps(cascadeId = "cas-reuse", knownStepCount = 3)
        assertEquals(3, second.size)
        assertEquals("Widget A repaired", second[1].fallbackSummary)
        assertEquals("Widget B repaired", second[2].fallbackSummary)
        assertEquals(1, recorded.count { it.isProto })
        assertEquals(0, recorded.count { it.isJson }, "Cached repaired steps must require 0 JSON repair RPCs")
    }

    @Test
    fun testIncrementalBinaryDeltaSyncAndIgnoredOffsetDetection() = runTest {
        fun decodeProtoStepOffset(bytes: ByteArray): Int {
            val offsetRef = intArrayOf(0)
            while (offsetRef[0] < bytes.size) {
                val tag = ProtobufStepCodec.readVarint(bytes, offsetRef) ?: break
                val fieldNum = (tag shr 3).toInt()
                val wireType = (tag and 0x07UL).toInt()
                when (wireType) {
                    0 -> {
                        val v = ProtobufStepCodec.readVarint(bytes, offsetRef) ?: break
                        if (fieldNum == 2) return v.toInt()
                    }
                    2 -> {
                        val len = ProtobufStepCodec.readVarint(bytes, offsetRef) ?: break
                        offsetRef[0] += len.toInt()
                    }
                    else -> break
                }
            }
            return 0
        }

        fun buildSliceBinarySteps(indices: IntRange): ByteArray {
            val out = ArrayList<Byte>()
            for (i in indices) {
                val stepBytes = if (i % 2 == 0) {
                    encodeVarintField(1, 14) +
                        encodeVarintField(4, 3) +
                        encodeLd(19, encodeLd(1, "User prompt #$i".encodeToByteArray()))
                } else {
                    encodeVarintField(1, 15) +
                        encodeVarintField(4, 3) +
                        encodeLd(20, encodeLd(1, "Planner answer #$i".encodeToByteArray()))
                }
                out.addAll(encodeLd(1, stepBytes).toList())
            }
            return out.toByteArray()
        }

        // Case 1: Host honors step_offset -> incremental delta fetch from offset = existing.size - 1
        val offsetsHonored = mutableListOf<Int>()
        val honoringEngine = MockEngine { request ->
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            val offset = decodeProtoStepOffset(bytes)
            offsetsHonored.add(offset)
            val slice = buildSliceBinarySteps(offset until 6)
            respond(
                content = slice,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/proto"),
            )
        }
        val honoringClient = AntigravityKmpRpcClient(
            host = testHost("mac-delta-ok"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(honoringEngine),
        )
        val initialFour = ProtobufStepCodec.decodeStepsResponse(buildSliceBinarySteps(0 until 4), "cas-delta")
        assertEquals(4, initialFour.size)

        val merged = honoringClient.fetchAllTrajectorySteps(
            cascadeId = "cas-delta",
            knownStepCount = 6,
            existingSteps = initialFour,
        )
        assertEquals(6, merged.size)
        assertEquals(listOf(3), offsetsHonored, "Incremental delta must request stepOffset = existing.size - 1 (anchor)")
        assertEquals("User prompt #0", merged[0].userInput)
        assertEquals("Planner answer #3", merged[3].plannerResponse?.response)
        assertEquals("User prompt #4", merged[4].userInput)
        assertEquals("Planner answer #5", merged[5].plannerResponse?.response)

        // Case 2: Host ignores step_offset (returns full 0..5 even when offset=3) -> merges cleanly & caches ignore flag
        val offsetsIgnored = mutableListOf<Int>()
        val ignoringEngine = MockEngine { request ->
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            offsetsIgnored.add(decodeProtoStepOffset(bytes))
            respond(
                content = buildSliceBinarySteps(0 until 6),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/proto"),
            )
        }
        val ignoringClient = AntigravityKmpRpcClient(
            host = testHost("mac-delta-ignored"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(ignoringEngine),
        )
        val fullFirst = ignoringClient.fetchAllTrajectorySteps(
            cascadeId = "cas-delta-ign",
            knownStepCount = 6,
            existingSteps = initialFour,
        )
        assertEquals(6, fullFirst.size)
        assertEquals(listOf(3), offsetsIgnored)

        // Next incremental call skips step_offset probe and goes straight to offset=0
        offsetsIgnored.clear()
        val fullSecond = ignoringClient.fetchAllTrajectorySteps(
            cascadeId = "cas-delta-ign",
            knownStepCount = 6,
            existingSteps = initialFour,
        )
        assertEquals(6, fullSecond.size)
        assertEquals(listOf(0), offsetsIgnored, "Hosts known to ignore binary stepOffset should skip delta probes")
    }

    @Test
    fun testCloudRelayProxyRequestIncludesGzipAndProtoAcceptHeaders() {
        val protoBody = CloudRelayJspbCodec.encodeProxyCommandRequest(
            targetInstanceUuid = "uuid-test",
            rpcPath = "/exa.language_server_pb.LanguageServerService/GetCascadeTrajectorySteps",
            payload = byteArrayOf(0x0A, 0x01, 0x61),
            contentType = "application/proto",
        ).decodeToString()
        assertTrue(protoBody.contains("""["accept-encoding","gzip"]"""), "Expected gzip accept-encoding in unary proxy request: $protoBody")
        assertTrue(protoBody.contains("""["accept","application/proto"]"""), "Expected application/proto accept header: $protoBody")

        val streamBody = CloudRelayJspbCodec.encodeProxyCommandRequest(
            targetInstanceUuid = "uuid-test",
            rpcPath = "/exa.language_server_pb.LanguageServerService/StreamAgentStateUpdates",
            payload = ConnectEnvelope.encode("""{"conversationId":"v1/c"}""".encodeToByteArray()),
            contentType = "application/connect+json",
            isStreaming = true,
        ).decodeToString()
        assertFalse(streamBody.contains("""["accept-encoding","gzip"]"""), "Streaming StreamProxyCommand must NOT send accept-encoding:gzip: $streamBody")
    }

    @Test
    fun testCloudRelayBinaryProtoJsonErrorInside200OkFallsBackAndCachesUnsupported() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-relay-proto-415"
            var protoCalls = 0
            var jsonCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = bytes.decodeToString()
                        val isProto = bodyText.contains(""""content-type","application/proto"""")
                        if (isProto) {
                            protoCalls += 1
                            // Cloud Relay returns outer HTTP 200 wrapping inner Connect JSON 415 error
                            respond(
                                content = encodeJspbProxyResponse("""{"code":"invalid_argument","message":"unsupported media type application/proto"}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            jsonCalls += 1
                            respond(
                                content = encodeJspbProxyResponse(buildJsonStepsPayload(0 until 3)),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            val first = client.fetchAllTrajectorySteps(cascadeId = "cas-relay-proto-1", knownStepCount = 3, isCloud = false)
            assertEquals(3, first.size)
            assertEquals(1, protoCalls)
            assertEquals(1, jsonCalls)

            // Second fetch must remember binary protobuf is unsupported and go directly to JSON
            protoCalls = 0
            jsonCalls = 0
            val second = client.fetchAllTrajectorySteps(cascadeId = "cas-relay-proto-2", knownStepCount = 3, isCloud = false)
            assertEquals(3, second.size)
            assertEquals(0, protoCalls, "Unsupported binary protobuf over Cloud Relay must be cached per host")
            assertEquals(1, jsonCalls)
        }
    }

    @Test
    fun testLargeHistoricalBinaryTrajectorySkipsFullTailJsonRepairAndCachesHousekeepingType() = runTest {
        fun buildTrajectoryWithUnknown(totalSteps: Int, unknownIdx: Int, unknownWireType: Int): ByteArray {
            val out = ArrayList<Byte>()
            for (i in 0 until totalSteps) {
                val stepBytes = when (i) {
                    unknownIdx -> encodeVarintField(1, unknownWireType) +
                        encodeVarintField(4, 3) +
                        encodeLd(95, "housekeeping-$i".encodeToByteArray())
                    else -> if (i % 2 == 0) {
                        encodeVarintField(1, 14) +
                            encodeVarintField(4, 3) +
                            encodeLd(19, encodeLd(1, "User #$i".encodeToByteArray()))
                    } else {
                        encodeVarintField(1, 15) +
                            encodeVarintField(4, 3) +
                            encodeLd(20, encodeLd(1, "Answer #$i".encodeToByteArray()))
                    }
                }
                out.addAll(encodeLd(1, stepBytes).toList())
            }
            return out.toByteArray()
        }

        val large40Binary = buildTrajectoryWithUnknown(totalSteps = 40, unknownIdx = 2, unknownWireType = 995)
        val small5Binary = buildTrajectoryWithUnknown(totalSteps = 5, unknownIdx = 3, unknownWireType = 996)
        var protoCalls = 0
        var jsonCalls = 0
        var serveSmall = false

        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString()
                ?: request.headers[HttpHeaders.ContentType].orEmpty()
            if (ct.contains("application/proto")) {
                protoCalls += 1
                respond(
                    content = if (serveSmall) small5Binary else large40Binary,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                jsonCalls += 1
                respond(
                    content = """{"steps":[{"type":"CORTEX_STEP_TYPE_CONVERSATION_HISTORY","status":"CORTEX_STEP_STATUS_DONE"},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"User #4"}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("mac-bounded-repair"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        // 1. 40-step trajectory with unknown non-waiting step at index 2 (tailSpan=38 > 24) -> 0 JSON repair RPCs
        val largeSteps = client.fetchAllTrajectorySteps(cascadeId = "cas-large-40", knownStepCount = 40)
        assertEquals(40, largeSteps.size)
        assertEquals(1, protoCalls)
        assertEquals(0, jsonCalls, "Large historical trajectory must not download multi-MB full-tail JSON for non-waiting unknown wire types")

        // 2. Small trajectory (tailSpan <= 24) probes once, learns STEP_TYPE_996 is housekeeping, and skips on subsequent chats
        serveSmall = true
        protoCalls = 0
        jsonCalls = 0
        val smallFirst = client.fetchAllTrajectorySteps(cascadeId = "cas-small-hk-1", knownStepCount = 5)
        assertEquals(5, smallFirst.size)
        assertEquals(1, protoCalls)
        assertEquals(1, jsonCalls)

        protoCalls = 0
        jsonCalls = 0
        val smallSecond = client.fetchAllTrajectorySteps(cascadeId = "cas-small-hk-2", knownStepCount = 5)
        assertEquals(5, smallSecond.size)
        assertEquals(1, protoCalls)
        assertEquals(0, jsonCalls, "Learned housekeeping wire type must skip JSON repair on subsequent trajectories")
    }

    @Test
    fun testLocal2xDormantTrajectoryShortCircuitsToStreamWithoutDuplicateWakeOrJsonProbes() = runTest {
        withContext(Dispatchers.Default) {
            val localCid = "cas-local-2x-fast-stream"
            val frame1 = """{"update":{"conversationId":"$localCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Open history fast"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded in 1 stream RTT"}}]}}}}"""
            val streamPayload = ConnectEnvelope.encode(frame1.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)

            var loadTrajectoryCalls = 0
            var jsonStepsCalls = 0
            var protoStepsCalls = 0
            var streamCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val ct = request.body.contentType?.toString()
                    ?: request.headers[HttpHeaders.ContentType].orEmpty()
                when {
                    path.endsWith("/LoadTrajectory") -> {
                        loadTrajectoryCalls += 1
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        if (ct.contains("application/proto")) {
                            protoStepsCalls += 1
                        } else {
                            jsonStepsCalls += 1
                        }
                        respond(
                            content = """{"code":"not_found","message":"trajectory not found"}""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        streamCalls += 1
                        respond(
                            content = streamPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    else -> respond(
                        content = """{"code":"not_found","message":"not found"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val client = AntigravityKmpRpcClient(
                host = testHost("mac-2x-shortcircuit"),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )

            val steps = client.fetchAllTrajectorySteps(cascadeId = localCid, knownStepCount = 2, isCloud = false)
            assertEquals(2, steps.size)
            assertEquals("Loaded in 1 stream RTT", steps[1].plannerResponse?.response)
            assertEquals(1, loadTrajectoryCalls, "Must not call LoadTrajectory twice across Path 1 and Path 2")
            assertEquals(0, jsonStepsCalls, "Must skip doomed JSON GetCascadeTrajectorySteps probes when proto already confirmed 404 after wake")
            assertEquals(2, protoStepsCalls, "Expected initial proto attempt + single post-wake retry")
            assertEquals(1, streamCalls, "Must jump directly to StreamAgentStateUpdates")
        }
    }

    @Test
    fun testCloudStreamAuthoritativeEmptySkipsLegacyFallbackRpcs() = runTest {
        withContext(Dispatchers.Default) {
            val cloudCid = "v1/cloud-authoritative-empty"
            val emptyFrame = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[],"totalLength":0,"steps":[]}}}}"""
            val streamPayload = ConnectEnvelope.encode(emptyFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)

            var streamCalls = 0
            var legacyCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                if (path.endsWith("/StreamAgentStateUpdates")) {
                    streamCalls += 1
                    respond(
                        content = streamPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                } else {
                    legacyCalls += 1
                    respond("""{"code":"not_found"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = testHost("cloud-empty-fast"),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )

            val steps = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 0, isCloud = true)
            assertTrue(steps.isEmpty())
            assertEquals(2, streamCalls, "Cloud empty stub on Variant #1 probes Variant #2 backend before settling authoritative empty")
            assertEquals(0, legacyCalls, "Authoritative empty Cloud snapshot must NOT fall through to legacy GetCascadeTrajectorySteps/LoadTrajectory probes")
        }
    }

    @Test
    fun testCloudRelayMultiWindowPeerProbeRunsInParallel() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "inst-par-primary"
            val peer1 = "inst-par-peer-1"
            val peer2 = "inst-par-peer-2"
            val peer3 = "inst-par-peer-3"
            val cloudCid = "v1/cloud-par-peer"
            val winnerFrame = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":1,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Found on peer 3 in parallel"}}]}}}}"""
            val winnerStream = ConnectEnvelope.encode(winnerFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val winnerB64 = winnerStream.toByteString().base64()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$primaryUuid",["Primary","2.34.0",true],1,[1740000000,0]],["$peer1",["Window 1","2.34.0",true],1,[1740000001,0]],["$peer2",["Window 2","2.34.0",true],1,[1740000002,0]],["$peer3",["Window 3","2.34.0",true],1,[1740000003,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val (targetUuid, _, _) = decodeProxyCommandInner(bytes.decodeToString())
                        when (targetUuid) {
                            peer3 -> respond(
                                content = """[["$winnerB64",[["content-type","application/connect+json"]]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            peer1, peer2 -> {
                                kotlinx.coroutines.delay(150)
                                respond("""[5,"not_found: trajectory not found"]""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            else -> respond("""[5,"not_found: trajectory not found"]""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                        }
                    }
                    else -> respond("""[5,"not_found: trajectory not found"]""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = primaryUuid,
                    hostname = "Primary",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 1, isCloud = true)
            assertEquals(1, steps.size)
            assertEquals("Found on peer 3 in parallel", steps.first().userInput)
        }
    }

    @Test
    fun testCloudStreamAgentStateUpdatesDoesNotAbortOnEmptyZeroStubAndTriesBackendVariant() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-stub-1"
            val cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing-analysis"
            var streamAttempt = 0
            val seenBackends = mutableListOf<String?>()
            val json = Json { ignoreUnknownKeys = true }

            val emptyStubFrame = """{"update":{"conversationId":"$cloudCascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":0}}}}"""
            val emptyStreamBytes = ConnectEnvelope.encode(emptyStubFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val emptyBoqChunk = """["${emptyStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val realStepsFrame = """{"update":{"conversationId":"$cloudCascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Xcode签名丢失原因分析"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"根因是 xcodegen 重新生成覆盖了自动签名配置。"}}]}}}}"""
            val realStreamBytes = ConnectEnvelope.encode(realStepsFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val realBoqChunk = """["${realStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamAttempt += 1
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val b64Inner = (jspbArr[2] as JsonPrimitive).content
                        val framed = CloudRelayJspbCodec.decodeBase64Flexible(b64Inner) ?: ByteArray(0)
                        val innerJsonStr = if (framed.size > 5) framed.copyOfRange(5, framed.size).decodeToString() else "{}"
                        val innerObj = json.parseToJsonElement(innerJsonStr) as JsonObject
                        val backendVal = (innerObj["backend"] as? JsonPrimitive)?.contentOrNull
                        seenBackends.add(backendVal)
                        val respChunk = if (backendVal == "BACKEND_TYPE_REMOTE_AICODE") realBoqChunk else emptyBoqChunk
                        respond(
                            content = respChunk,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cloudCascadeId,
                knownStepCount = 2,
                isCloud = true,
            )
            assertEquals(2, steps.size)
            assertEquals("Xcode签名丢失原因分析", steps[0].userInput)
            assertTrue(steps[1].plannerResponse?.response?.contains("自动签名配置") == true)
            assertEquals(listOf(null, "BACKEND_TYPE_REMOTE_AICODE"), seenBackends)
        }
    }

    @Test
    fun testDormantCloudTrajectoryRetriesStreamAgentStateUpdatesAfterLoadTrajectoryWake() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-dormant-wake"
            val cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/dormant-cloud-wake"
            var isWoken = false
            var loadCalls = 0
            var streamCalls = 0
            val json = Json { ignoreUnknownKeys = true }

            val emptyStreamBytes = ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val emptyBoqChunk = """["${emptyStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val wokeFrame = """{"update":{"conversationId":"$cloudCascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"唤醒历史云端对话"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"已成功从云端恢复历史轨迹。"}}]}}}}"""
            val wokeStreamBytes = ConnectEnvelope.encode(wokeFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val wokeBoqChunk = """["${wokeStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamCalls += 1
                        respond(
                            content = if (isWoken) wokeBoqChunk else emptyBoqChunk,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        if (rpcPath.endsWith("/LoadTrajectory")) {
                            loadCalls += 1
                            isWoken = true
                            val okB64 = "{}".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$okB64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            // Legacy GetCascadeTrajectorySteps / GetCascadeTrajectory return 404 on Antigravity 2.x Cloud
                            respond(
                                content = """[5,"not_found: trajectory not found"]""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cloudCascadeId,
                knownStepCount = 2,
                isCloud = true,
            )
            assertTrue(loadCalls >= 1, "Expected LoadTrajectory wake call")
            assertTrue(streamCalls >= 2, "Expected StreamAgentStateUpdates retry after LoadTrajectory wake")
            assertEquals(2, steps.size)
            assertEquals("唤醒历史云端对话", steps[0].userInput)
            assertEquals("已成功从云端恢复历史轨迹。", steps[1].plannerResponse?.response)
        }
    }

    @Test
    fun testDecodeAgentStateStepsUpdateHandlesAlternativeWrappersAndSnakeCaseSteps() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = json.parseToJsonElement(
            """
            {
              "agentStateUpdate": {
                "mainTrajectory": {
                  "trajectory": {
                    "total_length": 4,
                    "steps": [
                      {"type": "CORTEX_STEP_TYPE_USER_INPUT", "status": "CORTEX_STEP_STATUS_DONE", "user_input": {"items": [{"item": {"text": "为什么进来显示空白"}}]}},
                      {"type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "planner_response": {"modified_response": "已定位根因并修复"}}
                    ]
                  }
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(raw, cascadeId = "v1/alt")
        assertTrue(decoded.hasMainTrajectoryUpdate)
        assertEquals(4, decoded.totalLength)
        assertEquals(2, decoded.steps.size)
        assertEquals("为什么进来显示空白", decoded.steps[0].userInput)
        assertEquals("已定位根因并修复", decoded.steps[1].plannerResponse?.response)
    }

    @Test
    fun testTailFirstFastPaintEmitsRecentSliceBeforeFullBackfillAndCachesOffsetIgnoringHost() = runTest {
        fun encodeVarint(value: Int): ByteArray {
            var v = value
            val out = mutableListOf<Byte>()
            while (v > 0x7F) {
                out.add(((v and 0x7F) or 0x80).toByte())
                v = v ushr 7
            }
            out.add((v and 0x7F).toByte())
            return out.toByteArray()
        }

        fun encodeTagLen(tag: Int, payload: ByteArray): ByteArray =
            encodeVarint(tag) + encodeVarint(payload.size) + payload

        fun buildSliceBinarySteps(indices: IntRange): ByteArray {
            val out = mutableListOf<Byte>()
            for (idx in indices) {
                val inner = if (idx % 2 == 0) {
                    val text = "User #$idx".encodeToByteArray()
                    val ui = encodeTagLen(0x0A, text)
                    byteArrayOf(0x08, 0x05, 0x10, 0x03) + encodeTagLen(0x2A, ui)
                } else {
                    val text = "Reply #$idx".encodeToByteArray()
                    val pr = encodeTagLen(0x0A, text)
                    byteArrayOf(0x08, 0x0A, 0x10, 0x03) + encodeTagLen(0x7A, pr)
                }
                for (b in encodeTagLen(0x0A, inner)) out.add(b)
            }
            return out.toByteArray()
        }

        fun decodeProtoStepOffset(req: ByteArray): Int {
            var pos = 0
            while (pos < req.size) {
                val tag = req[pos++].toInt() and 0xFF
                val fieldNum = tag ushr 3
                val wireType = tag and 0x07
                if (wireType == 2) {
                    var len = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        len = len or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    pos += len
                } else if (wireType == 0) {
                    var v = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        v = v or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    if (fieldNum == 2) return v
                }
            }
            return 0
        }

        // Case 1: Host honors stepOffset -> first partial emit delivers 48-step tail (52..99), second fills 0..99
        val requestedOffsets = mutableListOf<Int>()
        val partialSnapshots = mutableListOf<List<CascadeStep>>()
        val engine = MockEngine { request ->
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            val offset = decodeProtoStepOffset(bytes)
            requestedOffsets.add(offset)
            respond(
                content = buildSliceBinarySteps(offset until 100),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/proto"),
            )
        }
        val client = AntigravityKmpRpcClient(
            host = testHost("mac-tail-fast"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        val full = client.fetchAllTrajectorySteps(
            cascadeId = "cas-long-100",
            knownStepCount = 100,
            onPartialSteps = { partialSnapshots.add(it) },
        )
        assertEquals(100, full.size)
        assertEquals(listOf(52, 0), requestedOffsets, "Long uncached chat must fetch tail 52..99 first, then backfill 0..99")
        assertTrue(partialSnapshots.isNotEmpty(), "Expected immediate partial paint callback")
        assertEquals(48, partialSnapshots.first().size, "First partial paint must contain the 48 tail steps")
        assertEquals(52, partialSnapshots.first().first().stepIndex)
        assertEquals(99, partialSnapshots.first().last().stepIndex)

        // Case 2: Host ignores stepOffset -> returns all 100 steps in 1 RTT without wasting a second request
        val ignoredOffsets = mutableListOf<Int>()
        val ignoredEngine = MockEngine { request ->
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            ignoredOffsets.add(decodeProtoStepOffset(bytes))
            respond(
                content = buildSliceBinarySteps(0 until 100),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/proto"),
            )
        }
        val ignoredClient = AntigravityKmpRpcClient(
            host = testHost("mac-tail-ignored"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(ignoredEngine),
        )
        val ignoredPartials = mutableListOf<List<CascadeStep>>()
        val fullSingleRtt = ignoredClient.fetchAllTrajectorySteps(
            cascadeId = "cas-long-ignored",
            knownStepCount = 100,
            onPartialSteps = { ignoredPartials.add(it) },
        )
        assertEquals(100, fullSingleRtt.size)
        assertEquals(listOf(52), ignoredOffsets, "Host ignoring stepOffset must finish in 1 RTT without a redundant second fetch")
        assertEquals(0, fullSingleRtt.first().stepIndex)
        assertEquals(99, fullSingleRtt.last().stepIndex)
    }

    @Test
    fun testStreamAgentStateUpdatesEmitsRealTimeFramesWithStatusAndMergesSparseIndices() = runTest {
        val cid = "cas-live-stream-1"
        val frame1 = ConnectEnvelope.encode(
            """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Optimize loading"}]}}]}}}}""".encodeToByteArray()
        )
        val frame2 = ConnectEnvelope.encode(
            """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Done streaming!"}}]}}}}""".encodeToByteArray()
        )
        val endFrame = ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
        val combined = frame1 + frame2 + endFrame

        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                respond(
                    content = combined,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                )
            } else {
                respond("", HttpStatusCode.NotFound)
            }
        }

        val client = AntigravityKmpRpcClient(
            host = testHost("mac-live-stream"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        val updates = mutableListOf<AgentStateLiveUpdate>()
        client.streamAgentStateUpdates(cascadeId = cid).collect { updates.add(it) }

        assertEquals(2, updates.size, "Expected 2 real-time frames emitted progressively")
        assertEquals("CASCADE_RUN_STATUS_RUNNING", updates[0].runStatus)
        assertEquals(1, updates[0].steps.size)
        assertFalse(updates[0].isSnapshotComplete)

        assertEquals("CASCADE_RUN_STATUS_IDLE", updates[1].runStatus)
        assertEquals(2, updates[1].steps.size)
        assertTrue(updates[1].isSnapshotComplete)
        assertEquals("Optimize loading", updates[1].steps[0].userInput)
        assertEquals("Done streaming!", updates[1].steps[1].plannerResponse?.response)
    }

    @Test
    fun testZeroBoxingConnectAndCloudRelayStreamParsersHandleChunkedMultiFramePayloads() {
        val payloadA = """{"step":1,"msg":"${"A".repeat(4096)}"}""".encodeToByteArray()
        val payloadB = """{"step":2,"msg":"${"B".repeat(2048)}"}""".encodeToByteArray()
        val framed = ConnectEnvelope.encode(payloadA) + ConnectEnvelope.encode(payloadB)

        // Feed in tiny 73-byte slices to stress cursor compaction & buffer growth
        val connectParser = ConnectStreamParser()
        val parsedFrames = mutableListOf<ConnectEnvelopeFrame>()
        var offset = 0
        while (offset < framed.size) {
            val end = minOf(framed.size, offset + 73)
            parsedFrames.addAll(connectParser.feed(framed.copyOfRange(offset, end)))
            offset = end
        }
        assertEquals(2, parsedFrames.size)
        assertEquals(payloadA.decodeToString(), parsedFrames[0].payload.decodeToString())
        assertEquals(payloadB.decodeToString(), parsedFrames[1].payload.decodeToString())
        assertFalse(connectParser.hasBufferedBytes)

        // Stress StreamingBase64Decoder + CloudRelayJspbStreamParser in small chunks
        val innerB64 = okio.ByteString.of(*framed).base64()
        val jspbStream = ")]}'\n[[[\"$innerB64\",[]]]]".encodeToByteArray()
        val outerB64 = okio.ByteString.of(*jspbStream).base64().encodeToByteArray()
        val b64Decoder = StreamingBase64Decoder()
        val jspbParser = CloudRelayJspbStreamParser()
        val chunks = mutableListOf<ByteArray>()
        var pos = 0
        while (pos < outerB64.size) {
            val end = minOf(outerB64.size, pos + 137)
            val decoded = b64Decoder.feed(outerB64.copyOfRange(pos, end))
            chunks.addAll(jspbParser.feed(decoded))
            pos = end
        }
        chunks.addAll(jspbParser.feed(b64Decoder.flush()))
        assertEquals(1, chunks.size)
        assertEquals(framed.size, chunks[0].size)
        assertTrue(framed.contentEquals(chunks[0]))
    }

    @Test
    fun testCloudStreamAgentStateUpdatesUsesProdUiEmptyMetadataAndTailFirstPageUpdateBackfill() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-prod-ui-paging"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/app-bug-report-100"
            val json = Json { ignoreUnknownKeys = true }

            val observedStreamRequest = CompletableDeferred<JsonObject>()
            val observedProxyHeaders = CompletableDeferred<String>()
            val observedPageUpdateReq = CompletableDeferred<JsonObject>()
            val streamChannel = ByteChannel(autoFlush = true)

            fun buildStepJsonRange(indices: IntRange): String = indices.joinToString(",") { idx ->
                if (idx % 2 == 0) {
                    """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Cloud prompt #$idx"}}"""
                } else {
                    """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Cloud answer #$idx"}}"""
                }
            }

            // Frame 1 uses `pageBounds.startIndex = 50` (omitting `indices`) to verify decoder `pageBounds` fallback
            val tailFrameJson = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"pageBounds":{"startIndex":50},"totalLength":100,"steps":[${buildStepJsonRange(50..99)}]}}}}"""
            val tailFramed = ConnectEnvelope.encode(tailFrameJson.encodeToByteArray())
            val tailBoqPrefix = """[["${tailFramed.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val headFrameJson = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"pageBounds":{"startIndex":0,"endIndexExclusive":50},"totalLength":100,"steps":[${buildStepJsonRange(0..49)}]}}}}"""
            val headFramed = ConnectEnvelope.encode(headFrameJson.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val headBoqSuffix = """,["${headFramed.toByteString().base64()}"]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        observedProxyHeaders.complete(bodyText)
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val framed = CloudRelayJspbCodec.decodeBase64Flexible((jspbArr[2] as JsonPrimitive).content) ?: ByteArray(0)
                        val innerJson = if (framed.size > 5) framed.copyOfRange(5, framed.size).decodeToString() else "{}"
                        observedStreamRequest.complete(json.parseToJsonElement(innerJson) as JsonObject)
                        // Write tail Frame 1 immediately and leave stream open for RequestAgentStatePageUpdate backfill
                        streamChannel.writeFully(tailBoqPrefix.encodeToByteArray())
                        respond(
                            content = streamChannel,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        if (rpcPath.endsWith("/RequestAgentStatePageUpdate")) {
                            val decoded = CloudRelayJspbCodec.decodeBase64Flexible((jspbArr[2] as JsonPrimitive).content)
                                ?.decodeToString()
                                .orEmpty()
                            observedPageUpdateReq.complete(json.parseToJsonElement(decoded) as JsonObject)
                            // Emit Frame 2 (steps 0..49) + EndStream over the open StreamAgentStateUpdates channel
                            launch {
                                streamChannel.writeFully(headBoqSuffix.encodeToByteArray())
                                streamChannel.flushAndClose()
                            }
                            val okB64 = "{}".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$okB64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond("""[5,"not_found: trajectory not found"]""", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val partialPaints = mutableListOf<List<CascadeStep>>()
            val allSteps = client.fetchAllTrajectorySteps(
                cascadeId = cloudCid,
                knownStepCount = 100,
                isCloud = true,
                onPartialSteps = { partialPaints.add(it) },
            )

            val streamReq = observedStreamRequest.await()
            val rawProxyReq = observedProxyHeaders.await()
            assertTrue(
                rawProxyReq.contains("""["connect-accept-encoding","gzip"]"""),
                "Streaming StreamProxyCommand should advertise connect-accept-encoding:gzip: $rawProxyReq",
            )
            assertFalse(
                rawProxyReq.contains("""["accept-encoding","gzip"]"""),
                "Streaming StreamProxyCommand must NOT send HTTP accept-encoding:gzip",
            )
            assertEquals("CLIENT_TRAJECTORY_VERBOSITY_PROD_UI", (streamReq["trajectoryVerbosity"] as? JsonPrimitive)?.contentOrNull)
            assertEquals(0, ((streamReq["initialGeneratorMetadatasPageBounds"] as? JsonObject)?.get("endIndexExclusive") as? JsonPrimitive)?.intOrNull)
            assertEquals(0, ((streamReq["initialExecutorMetadatasPageBounds"] as? JsonObject)?.get("endIndexExclusive") as? JsonPrimitive)?.intOrNull)
            assertEquals(50, ((streamReq["initialStepsPageBounds"] as? JsonObject)?.get("startIndex") as? JsonPrimitive)?.intOrNull)

            val pageUpdate = observedPageUpdateReq.await()
            assertEquals(cloudCid, (pageUpdate["conversationId"] as? JsonPrimitive)?.contentOrNull)
            assertEquals(
                (streamReq["subscriberId"] as? JsonPrimitive)?.contentOrNull,
                (pageUpdate["subscriberId"] as? JsonPrimitive)?.contentOrNull,
            )
            assertEquals(0, ((pageUpdate["stepPageBounds"] as? JsonObject)?.get("startIndex") as? JsonPrimitive)?.intOrNull)

            assertTrue(partialPaints.isNotEmpty(), "Expected immediate Frame 1 tail fast-paint callback")
            assertEquals(50, partialPaints.first().size, "First paint must deliver the 50 tail steps (50..99)")
            assertEquals(50, partialPaints.first().first().stepIndex)
            assertEquals(99, partialPaints.first().last().stepIndex)

            assertEquals(100, allSteps.size, "Backfill over open stream must complete all 100 steps")
            assertEquals(0, allSteps.first().stepIndex)
            assertEquals("Cloud prompt #0", allSteps.first().userInput)
            assertEquals(99, allSteps.last().stepIndex)
            assertEquals("Cloud answer #99", allSteps.last().plannerResponse?.response)
        }
    }

    @Test
    fun testCloudStreamAgentStateUpdatesSelfHealsUnknownOptionalFieldsAndCachesStripped() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-older-schema"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/older-desktop-stream"
            val json = Json { ignoreUnknownKeys = true }
            var streamAttempts = 0

            val successFrame = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":1,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Self-healed older host"}}]}}}}"""
            val successFramed = ConnectEnvelope.encode(successFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val successBoq = """["${successFramed.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["Older Mac","2.26.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamAttempts += 1
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val framed = CloudRelayJspbCodec.decodeBase64Flexible((jspbArr[2] as JsonPrimitive).content) ?: ByteArray(0)
                        val innerObj = json.parseToJsonElement(framed.copyOfRange(5, framed.size).decodeToString()) as JsonObject
                        // Simulate direct non-enveloped Connect JSON error inside StreamProxyCommand for unknown fields
                        val rejectedField = listOf(
                            "initialGeneratorMetadatasPageBounds",
                            "initialExecutorMetadatasPageBounds",
                            "trajectoryVerbosity",
                        ).firstOrNull { innerObj.containsKey(it) }
                        if (rejectedField != null) {
                            val directErr = """{"code":"invalid_argument","message":"unknown field \"$rejectedField\""}"""
                            val errB64 = directErr.encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$errB64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = successBoq,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "Older Mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 1, isCloud = true)
            assertEquals(1, steps.size)
            assertEquals("Self-healed older host", steps.first().userInput)
            assertEquals(4, streamAttempts, "Should strip 3 unknown optional fields and succeed on 4th canonical attempt")

            // Second fetch must reuse cached stripped fields and succeed in 1 RTT
            streamAttempts = 0
            val cachedSteps = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 1, isCloud = true)
            assertEquals(1, cachedSteps.size)
            assertEquals(1, streamAttempts, "Cached stripped fields must make subsequent calls succeed in 1 RTT")
        }
    }

    @Test
    fun testCloudStreamAgentStateUpdatesWaitsPast1500msHydrationStubWithoutPrematureCancel() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-hydration-2s"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/app-bug-report-slow-hydrate"
            var streamCalls = 0

            val stubFrame = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":0}}}}"""
            val stubFramed = ConnectEnvelope.encode(stubFrame.encodeToByteArray())
            val stubBoqPrefix = """[["${stubFramed.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val hydratedFrame = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Cold Cloud hydration after 1.8s"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded without premature 1.5s cancellation!"}}]}}}}"""
            val hydratedFramed = ConnectEnvelope.encode(hydratedFrame.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val hydratedBoqSuffix = """,["${hydratedFramed.toByteString().base64()}"]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamCalls += 1
                        val ch = ByteChannel(autoFlush = true)
                        ch.writeFully(stubBoqPrefix.encodeToByteArray())
                        launch {
                            delay(1_800L) // > old 1,500ms premature kill window
                            ch.writeFully(hydratedBoqSuffix.encodeToByteArray())
                            ch.flushAndClose()
                        }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("""[5,"not_found: trajectory not found"]""", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true

            val steps = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 2, isCloud = true)
            assertEquals(1, streamCalls, "Must keep single open stream alive past 1.5s stub instead of cancelling and retrying")
            assertEquals(2, steps.size)
            assertEquals("Cold Cloud hydration after 1.8s", steps[0].userInput)
            assertEquals("Loaded without premature 1.5s cancellation!", steps[1].plannerResponse?.response)
        }
    }

    @Test
    fun testStreamProxyCommandDecodesGrpcWeb80TrailersInnerHeadersAndPreservesCloudDiagnostics() = runTest {
        withContext(Dispatchers.Default) {
            // 1. CloudRelayJspbStreamParser captures inner HTTP & gRPC error headers even inside `[null, headers]`
            val headerParser = CloudRelayJspbStreamParser()
            val innerHeaderErrPayload = """[[null,[[":status","503"],["grpc-status","14"],["grpc-message","relay%20overloaded"]]]]""".encodeToByteArray()
            assertTrue(headerParser.feed(innerHeaderErrPayload).isEmpty())
            val headerErr = assertNotNull(headerParser.lastInnerHeaderError() as? AntigravityRpcError.HttpError)
            assertEquals(503, headerErr.statusCode)
            assertEquals("relay overloaded", headerErr.body)

            // 2. gRPC-Web 0x80 trailer frame inside StreamProxyCommand throws true error AND preserves it over local 404 fallback
            val instanceUuid = "inst-cloud-grpc-trailer"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/grpc-error-diag"
            val json = Json { ignoreUnknownKeys = true }
            var listInstancesCalls = 0
            var protoCalls = 0
            var getCascadeTrajectoryCalls = 0

            val grpcTrailerBytes = ConnectEnvelope.encode(
                payload = "grpc-status: 13\r\ngrpc-message: remote%20agent%20proxy%20failed\r\n".encodeToByteArray(),
                flags = ConnectEnvelopeFlags.GRPC_WEB_TRAILER,
            )
            val grpcTrailerBoq = """["${grpcTrailerBytes.toByteString().base64()}",[["content-type","application/grpc-web+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> {
                        listInstancesCalls += 1
                        respond(
                            content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> respond(
                        content = grpcTrailerBoq,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        if (bodyText.contains("application/proto")) protoCalls += 1
                        if (rpcPath.endsWith("/GetCascadeTrajectory")) getCascadeTrajectoryCalls += 1
                        respond(
                            content = """[5,"not_found: trajectory not found"]""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true
            // Pre-populate cached instances + resolved UUID (1 initial ListInstances call)
            client.resolveCloudRelayInstance()
            assertEquals(1, listInstancesCalls)

            val thrown = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 10, isCloud = true)
            }
            assertEquals(500, thrown.statusCode, "Must preserve gRPC-Web 0x80 internal error (500) instead of local 404")
            assertTrue(thrown.body.contains("remote agent proxy failed"), "Unexpected error body: ${thrown.body}")
            assertEquals(0, protoCalls, "Cloud fallback must NOT waste a Binary Protobuf Fallback B RPC")
            assertEquals(0, getCascadeTrajectoryCalls, "Cloud fallback must short-circuit GetCascadeTrajectory after LoadTrajectory 404")
            assertEquals(1, listInstancesCalls, "Must NOT waste an extra ListInstances refresh on Cloud trajectory 404/500")
        }
    }

    @Test
    fun testCloudPath2ShortCircuitsTransportTimeoutWithoutCascadingLoadOrTrajectoryRetries() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-timeout-short"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/timeout-cascade"
            val json = Json { ignoreUnknownKeys = true }
            var stepsCalls = 0
            var loadCalls = 0
            var getTrajCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> respond(
                        content = """[null,[501,"unimplemented"]]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        when {
                            rpcPath.endsWith("/GetCascadeTrajectorySteps") -> {
                                stepsCalls += 1
                                respond(
                                    content = "Gateway Timeout",
                                    status = HttpStatusCode.GatewayTimeout,
                                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                                )
                            }
                            rpcPath.endsWith("/LoadTrajectory") -> {
                                loadCalls += 1
                                respond(
                                    content = """[5,"not_found"]""",
                                    status = HttpStatusCode.NotFound,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            rpcPath.endsWith("/GetCascadeTrajectory") -> {
                                getTrajCalls += 1
                                respond(
                                    content = """[5,"not_found"]""",
                                    status = HttpStatusCode.NotFound,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true
            client.resolveCloudRelayInstance()

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 20, isCloud = true)
            }
            assertEquals(504, err.statusCode)
            assertEquals(1, stepsCalls, "Cloud Path 2 timeout must NOT retry GetCascadeTrajectorySteps multiple times")
            assertEquals(0, loadCalls, "Cloud Path 2 timeout must NOT cascade into LoadTrajectory")
            assertEquals(0, getTrajCalls, "Cloud Path 2 timeout must NOT cascade into GetCascadeTrajectory")
        }
    }

    @Test
    fun testLocalCloudRelayPreservesTailStepsWhenFullFetchTimesOutAndFallsBackToStream() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-local-relay-tail"
            val localCid = "local-big-relay-chat"
            val json = Json { ignoreUnknownKeys = true }
            var streamFallbackCalls = 0
            var jsonFallbackCalls = 0
            val knownStepCount = 60
            var requestedTailStart = -1

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamFallbackCalls += 1
                        respond(
                            content = """[null,[["grpc-status","12"],["grpc-message","unimplemented"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val innerB64 = (jspbArr[2] as JsonPrimitive).content
                        val innerBytes = CloudRelayJspbCodec.decodeBase64Flexible(innerB64) ?: ByteArray(0)
                        if (bodyText.contains("application/proto")) {
                            // Decode startIndex (field 2 varint) from GetCascadeTrajectoryStepsRequest
                            var startIdx = 0
                            val off = IntArray(1)
                            while (off[0] < innerBytes.size) {
                                val tag = ProtobufStepCodec.readVarint(innerBytes, off) ?: break
                                val fn = (tag shr 3).toInt()
                                val wt = (tag and 0x07UL).toInt()
                                when (wt) {
                                    0 -> {
                                        val v = ProtobufStepCodec.readVarint(innerBytes, off) ?: break
                                        if (fn == 2) startIdx = v.toInt()
                                    }
                                    2 -> {
                                        val len = ProtobufStepCodec.readVarint(innerBytes, off)?.toInt() ?: break
                                        off[0] += len
                                    }
                                    else -> break
                                }
                            }
                            if (startIdx >= 20) {
                                // Honor the requested offset like a real server: return steps startIdx..<knownStepCount.
                                requestedTailStart = startIdx
                                val tailB64 = buildBinaryPlannerSteps(knownStepCount - startIdx).toByteString().base64()
                                respond(
                                    content = """["$tailB64",[["content-type","application/proto"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            } else {
                                // Simulate full 0..60 unary ProxyCommand timing out (504)
                                respond(
                                    content = "Gateway Timeout",
                                    status = HttpStatusCode.GatewayTimeout,
                                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                                )
                            }
                        } else {
                            jsonFallbackCalls += 1
                            respond("", HttpStatusCode.NotFound)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance()

            val partialSnapshots = mutableListOf<List<CascadeStep>>()
            val result = client.fetchAllTrajectorySteps(
                cascadeId = localCid,
                knownStepCount = knownStepCount,
                isCloud = false,
                onPartialSteps = { partialSnapshots.add(it) },
            )

            assertTrue(requestedTailStart > 0, "Long Cloud Relay local chat must request a tail slice first")
            assertEquals(1, partialSnapshots.size, "Cloud Relay local chat must paint the tail window first")
            assertEquals(
                knownStepCount - requestedTailStart,
                result.size,
                "Must preserve painted tail steps when full 0..60 unary ProxyCommand times out",
            )
            assertEquals(1, streamFallbackCalls, "Must fast-try StreamAgentStateUpdates before falling back to preserved tail")
            assertEquals(0, jsonFallbackCalls, "Must NOT discard tail steps and burn Path 2 JSON fallbacks")
        }
    }

    @Test
    fun testLogProtocolDiagnosticHandlesFormatSpecifiersSafely() {
        // Directly exercises the platform actual implementation on both JVM and KMP iOS Simulator
        // (`iosSimulatorArm64Test`) to ensure format specifiers (`%@`, `%s`, `%n`, `%24`) never crash.
        logProtocolDiagnostic("StepSync diagnostic probe %@ %s %d %n https://antigravity.google.com/%24rpc")
    }

    @Test
    fun testTunnelUnavailableMarksInstanceDeadAndAbortsWithoutRetryingVariant2OrPath2() = runTest {
        withContext(Dispatchers.Default) {
            val boqTunnelNotFound = """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""
            assertTrue(
                ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(400, boqTunnelNotFound),
                "TUNNEL_UNAVAILABLE / tunnel not found must be classified as dead/unregistered instance",
            )

            val deadUuid = "a1b2c3d4-dead-4000-8000-000000000001"
            val healthyUuid = "d25a1fd8-good-4000-8000-000000000002"
            val cloudCid = "e996e1b8-59ba-4636-a766-87ad00000001"
            val json = Json { ignoreUnknownKeys = true }

            var deadStreamCalls = 0
            var deadProxyCalls = 0
            var healthyStreamCalls = 0

            val okFrameJson = """{"update":{"conversationId":"$cloudCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Load quickly"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded from healthy peer"}}]}}}}"""
            val okStreamBytes = ConnectEnvelope.encode(okFrameJson.encodeToByteArray()) +
                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
            val okBoq = """["${okStreamBytes.toByteString().base64()}",[["content-type","application/connect+json"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        // Stale ListInstances still reports both deadUuid and healthyUuid as CONNECTED (1)
                        content = """[[["$deadUuid",["Dead Mac","2.34.0",true],1,[1740000000,0]],["$healthyUuid",["Healthy Mac","2.34.0",true],1,[1740000001,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val target = (jspbArr[0] as JsonPrimitive).content
                        if (target == deadUuid) {
                            deadStreamCalls += 1
                            respond(
                                content = boqTunnelNotFound,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            healthyStreamCalls += 1
                            respond(
                                content = okBoq,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val target = (jspbArr[0] as JsonPrimitive).content
                        if (target == deadUuid) {
                            deadProxyCalls += 1
                            respond(
                                content = boqTunnelNotFound,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = encodeJspbProxyResponse("""{"workspaceInfos":[]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = deadUuid,
                    hostname = "Dead Mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$deadUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true
            client.resolveCloudRelayInstance()

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cloudCid,
                knownStepCount = 2,
                isCloud = true,
            )
            assertEquals(2, steps.size, "Must fail over cleanly to healthy peer and return Cloud steps")
            assertEquals("Loaded from healthy peer", steps[1].plannerResponse?.response)
            assertEquals(1, deadStreamCalls, "Dead tunnel HTTP 400 TUNNEL_UNAVAILABLE must NOT retry Variant #2")
            assertEquals(0, deadProxyCalls, "Dead tunnel must abort immediately and NEVER fall through to Path 2 ProxyCommand")
            assertEquals(1, healthyStreamCalls)

            // Subsequent federated refresh with stale ListInstances must NOT resurrect deadUuid during cooldown
            deadProxyCalls = 0
            client.fetchFederatedWorkspacesAndSummaries(includeCloud = false, includeJetboxSnapshot = false)
            assertEquals(0, deadProxyCalls, "Stale ListInstances must NOT resurrect dead tunnel inside cooldown window")
        }
    }

    @Test
    fun testCloudUnknownStepCountUsesDirectOnePlatformGetConversationAndSingleRttRelayFallback() = runTest {
        withContext(Dispatchers.Default) {
            fun pbFieldLen(fieldNum: Int, payload: ByteArray): ByteArray {
                val tag = ProtobufStepCodec.encodeVarint(((fieldNum shl 3) or 2).toULong())
                val len = ProtobufStepCodec.encodeVarint(payload.size.toULong())
                return tag + len + payload
            }
            fun pbFieldVarint(fieldNum: Int, value: Int): ByteArray {
                val tag = ProtobufStepCodec.encodeVarint(((fieldNum shl 3) or 0).toULong())
                val v = ProtobufStepCodec.encodeVarint(maxOf(0, value).toULong())
                return tag + v
            }
            fun makePlannerStep(text: String): ByteArray {
                val planner = pbFieldLen(1, text.encodeToByteArray())
                return pbFieldVarint(1, 15) + pbFieldVarint(4, 3) + pbFieldLen(20, planner)
            }
            fun makeGetConversationResponse(
                conversationId: String,
                indices: List<Int>,
                stepTexts: List<String>,
                totalLength: Int,
                nextPageToken: String = "",
            ): ByteArray {
                var packedIndices = ByteArray(0)
                for (idx in indices) {
                    packedIndices += ProtobufStepCodec.encodeVarint(idx.toULong())
                }
                var stepsUpdate = pbFieldLen(1, packedIndices)
                for (text in stepTexts) {
                    stepsUpdate += pbFieldLen(2, makePlannerStep(text))
                }
                stepsUpdate += pbFieldVarint(3, totalLength)
                val mainTraj = pbFieldLen(1, stepsUpdate)
                val agentUpdate = pbFieldLen(7, mainTraj)
                var resp = pbFieldLen(1, conversationId.encodeToByteArray()) + pbFieldLen(2, agentUpdate)
                if (nextPageToken.isNotEmpty()) {
                    resp += pbFieldLen(3, nextPageToken.encodeToByteArray())
                }
                resp += pbFieldLen(4, "resume-kmp-1".encodeToByteArray())
                return resp
            }
            fun decodeReq(bytes: ByteArray): Pair<String, String> {
                val off = intArrayOf(0)
                var cid = ""
                var token = ""
                while (off[0] < bytes.size) {
                    val tag = ProtobufStepCodec.readVarint(bytes, off) ?: break
                    val field = (tag shr 3).toInt()
                    val wire = (tag and 0x07UL).toInt()
                    if (wire == 2) {
                        val len = (ProtobufStepCodec.readVarint(bytes, off) ?: break).toInt()
                        if (off[0] + len > bytes.size) break
                        val s = bytes.copyOfRange(off[0], off[0] + len).decodeToString()
                        off[0] += len
                        if (field == 1) cid = s
                        if (field == 2) token = s
                    } else if (wire == 0) {
                        ProtobufStepCodec.readVarint(bytes, off) ?: break
                    } else {
                        break
                    }
                }
                return cid to token
            }

            // Part 1: Direct Google OnePlatform `aicode.clients6.google.com/GetConversation` fast-path
            // (bare UUID qualification + Page 0 instant paint + Page 1 backfill, even when Mac mini is offline).
            val bareCid = "47c64272-a9c9-4550-bff8-eedc26f4e897"
            val qualifiedCid = "v1/default/jetski_remote_agents_3p_devbox/$bareCid"
            val seenHosts = mutableListOf<String>()
            val seenConvIds = mutableListOf<String>()
            val seenTokens = mutableListOf<String>()
            val partialPaintCounts = mutableListOf<Int>()
            var relayStreamHits = 0

            val page0Bytes = makeGetConversationResponse(
                conversationId = qualifiedCid,
                indices = listOf(2, 3),
                stepTexts = listOf("Latest step 2", "Latest step 3"),
                totalLength = 4,
                nextPageToken = "page-older-1",
            )
            val page1Bytes = makeGetConversationResponse(
                conversationId = qualifiedCid,
                indices = listOf(0, 1),
                stepTexts = listOf("Older step 0", "Older step 1"),
                totalLength = 4,
                nextPageToken = "",
            )

            val directEngine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetConversation") -> {
                        val (reqCid, reqToken) = decodeReq(bytes)
                        seenHosts.add(request.url.host)
                        seenConvIds.add(reqCid)
                        seenTokens.add(reqToken)
                        if (reqCid == bareCid) {
                            respond(
                                content = "Interaction not found",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = if (reqToken == "page-older-1") page1Bytes else page0Bytes,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        relayStreamHits += 1
                        respond("", HttpStatusCode.ServiceUnavailable)
                    }
                    else -> respond("", HttpStatusCode.ServiceUnavailable)
                }
            }

            val directClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(directEngine),
            )

            val directSteps = directClient.fetchAllTrajectorySteps(
                cascadeId = bareCid,
                knownStepCount = 0,
                isCloud = true,
                onPartialSteps = { partial -> partialPaintCounts.add(partial.size) },
            )
            assertTrue(seenHosts.all { it == "aicode.clients6.google.com" }, "Must route directly to aicode.clients6.google.com")
            assertEquals(listOf(qualifiedCid, qualifiedCid), seenConvIds)
            assertEquals(listOf("", "page-older-1"), seenTokens)
            assertEquals(listOf(2), partialPaintCounts)
            assertEquals(listOf(0, 1, 2, 3), directSteps.map { it.stepIndex })
            assertEquals("Latest step 3", directSteps.last().plannerResponse?.response)
            assertEquals(0, relayStreamHits, "Direct OnePlatform Cloud path must bypass Mac mini Relay completely")

            // Verify HTTP 400 with binary `google.rpc.Status` on devbox prefix falls through to `3p/` prefix cleanly.
            val bareCid2 = "cd4cb8a2-4e28-485b-a2f9-3a2500000001"
            val altQualifiedCid = "v1/default/jetski_remote_agents_3p/$bareCid2"
            val page400Recovery = makeGetConversationResponse(
                conversationId = altQualifiedCid,
                indices = listOf(0),
                stepTexts = listOf("Recovered after HTTP 400"),
                totalLength = 1,
            )
            val rpcStatus400 = pbFieldVarint(1, 3) + pbFieldLen(2, "invalid conversation_id prefix".encodeToByteArray())
            assertEquals("invalid conversation_id prefix", ProtobufStepCodec.extractGoogleRpcStatusMessage(rpcStatus400))
            val seen400Ids = mutableListOf<String>()
            val engine400 = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                if (path.endsWith("/GetConversation")) {
                    val (reqCid, _) = decodeReq(bytes)
                    seen400Ids.add(reqCid)
                    if (reqCid.contains("3p_devbox")) {
                        respond(
                            content = rpcStatus400,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    } else {
                        respond(
                            content = page400Recovery,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                } else {
                    respond("", HttpStatusCode.ServiceUnavailable)
                }
            }
            val client400 = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine400),
            )
            val recovered400 = client400.fetchAllTrajectorySteps(cascadeId = bareCid2, isCloud = true)
            assertEquals(1, recovered400.size)
            assertEquals("Recovered after HTTP 400", recovered400[0].plannerResponse?.response)
            assertEquals(listOf("v1/default/jetski_remote_agents_3p_devbox/$bareCid2", altQualifiedCid), seen400Ids)

            // Part 2: When direct OnePlatform returns 403, Relay fallback for knownStepCount=0 must
            // fetch in a SINGLE RTT without sending a 2-RTT [0, 1) metadata probe.
            val instanceUuid = "inst-cloud-fallback-1rtt"
            val json = Json { ignoreUnknownKeys = true }
            val observedStreamReq = CompletableDeferred<JsonObject>()
            val fullFrame = """{"update":{"conversationId":"$bareCid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Prompt"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Single RTT fallback"}}]}}}}"""
            val fullBoq = """[["${ConnectEnvelope.encode(fullFrame.encodeToByteArray()).toByteString().base64()}",[["content-type","application/connect+json"]]]]"""

            val fallbackEngine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["Mac Mini","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/GetConversation") -> respond(
                        content = "permission_denied",
                        status = HttpStatusCode.Forbidden,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val jspbArr = json.parseToJsonElement(bodyText) as JsonArray
                        val framed = CloudRelayJspbCodec.decodeBase64Flexible((jspbArr[2] as JsonPrimitive).content) ?: ByteArray(0)
                        val innerJson = if (framed.size > 5) framed.copyOfRange(5, framed.size).decodeToString() else "{}"
                        if (!observedStreamReq.isCompleted) {
                            observedStreamReq.complete(json.parseToJsonElement(innerJson) as JsonObject)
                        }
                        respond(
                            content = fullBoq,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val fallbackClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(fallbackEngine),
            )
            fallbackClient.allowCloudDesktopRelayFallback = true
            fallbackClient.resolveCloudRelayInstance()

            val fallbackSteps = fallbackClient.fetchAllTrajectorySteps(
                cascadeId = bareCid,
                knownStepCount = 0,
                isCloud = true,
                onPartialSteps = { _ -> },
            )
            val streamReq = observedStreamReq.await()
            assertEquals(null, streamReq["initialStepsPageBounds"], "Relay fallback for knownStepCount=0 must NOT send [0, 1) probe")
            assertEquals(2, fallbackSteps.size)
            assertEquals("Single RTT fallback", fallbackSteps[1].plannerResponse?.response)
        }
    }

    @Test
    fun testCloudSendUserCascadeMessageVariantRetrySelfHealsUnknownFieldAndPreservesBackend() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-cloud-send-variant-heal"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/photo-send-test"
            val observedSendPayloads = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bodyText) as JsonArray
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        val innerB64 = (jspbArr[2] as JsonPrimitive).content
                        val innerJson = CloudRelayJspbCodec.decodeBase64Flexible(innerB64)?.decodeToString().orEmpty()
                        when {
                            rpcPath.endsWith("/LoadTrajectory") -> respond(
                                content = encodeJspbProxyResponse("""{}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            rpcPath.endsWith("/SendUserCascadeMessage") -> {
                                observedSendPayloads.add(innerJson)
                                val hasBackend = innerJson.contains(""""backend":"BACKEND_TYPE_REMOTE_AICODE"""")
                                val hasThinkingEffort = innerJson.contains(""""thinkingEffort"""")
                                when {
                                    !hasBackend -> respond(
                                        content = encodeJspbProxyResponse("""{"code":"not_found","message":"trajectory not found"}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    hasThinkingEffort -> respond(
                                        content = encodeJspbProxyResponse("""{"code":"invalid_argument","message":"unknown field \"thinkingEffort\""}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    else -> respond(
                                        content = encodeJspbProxyResponse("""{}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("""{}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true
            client.resolveCloudRelayInstance()

            val photo = dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "photo-1",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-1.jpg",
                targetUri = "attachment://photo/1/photo-1.jpg",
                mimeType = "image/jpeg",
                inlinePayload = "iVBORw0KGgo=",
            )
            client.sendUserCascadeMessage(
                cascadeId = cloudCid,
                message = "Check screenshot",
                attachments = listOf(photo),
                isCloud = true,
            )

            val lastPayload = observedSendPayloads.last()
            assertTrue(lastPayload.contains(""""backend":"BACKEND_TYPE_REMOTE_AICODE""""), "Must keep Cloud backend field after self-healing: $lastPayload")
            assertFalse(lastPayload.contains(""""thinkingEffort""""), "Must strip unknown thinkingEffort on same Cloud backend variant: $lastPayload")
            assertTrue(lastPayload.contains(""""inlineData":"iVBORw0KGgo=""""), "Must preserve photo media payload across retry: $lastPayload")
        }
    }

    @Test
    fun testSendUserCascadeMessageTimeoutDoesNotBlacklistOnlineRelayHost() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-slow-photo-host"
            var workspaceCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        if (bodyText.contains("SendUserCascadeMessage")) {
                            respond(
                                content = "Gateway Timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            workspaceCalls += 1
                            respond(
                                content = encodeJspbProxyResponse("""{"workspaceInfos":[]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance()

            var thrown: Throwable? = null
            try {
                client.sendUserCascadeMessage(
                    cascadeId = "cas-slow-send",
                    message = "Upload photo",
                    isCloud = true,
                )
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull(thrown)

            // Host must remain reachable for subsequent workspace calls (NOT put in 45s dead cooldown)
            val workspaces = client.getWorkspaceInfos(instanceUuidOverride = instanceUuid)
            assertEquals(0, workspaces.size)
            assertEquals(1, workspaceCalls, "Slow SendUserCascadeMessage 504 must NOT blacklist online Relay host")
        }
    }

    @Test
    fun testDirectOnePlatformCloudAllOpsOfflineMacMini() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            val cloudProjId = "proj-pocket-ag"
            val bareCid = "aa11bb22-cc33-44dd-ee55-ff6677889900"
            val qualifiedCid = "v1/default/jetski_remote_agents_3p_devbox/$bareCid"
            val triggerId = "trg-nightly-1"

            val listProjectsResp = pbLen(
                1,
                pbLen(1, cloudProjId.encodeToByteArray()) +
                    pbLen(2, "PocketAntigravity".encodeToByteArray()),
            )
            val tsMsg = pbVarint(1, 1_740_000_100L)
            val wsMsg = pbLen(1, "cloud://venciallee/PocketAntigravity".encodeToByteArray()) +
                pbLen(4, "main".encodeToByteArray())
            val convMsg = pbLen(1, "App Bug Report and Feedback".encodeToByteArray()) +
                pbVarint(2, 42L) +
                pbLen(3, tsMsg) +
                pbLen(4, qualifiedCid.encodeToByteArray()) +
                pbVarint(5, 1L) +
                pbLen(9, wsMsg)
            val listConvsResp = pbLen(1, convMsg)

            val trigMsg = pbLen(1, triggerId.encodeToByteArray()) +
                pbVarint(3, 1L) +
                pbLen(4, "Nightly Triage".encodeToByteArray()) +
                pbLen(5, "Review open issues".encodeToByteArray()) +
                pbLen(13, "Daily at 09:00".encodeToByteArray()) +
                pbLen(15, cloudProjId.encodeToByteArray())
            val listTriggersResp = pbLen(1, trigMsg)
            val startResp = pbLen(1, qualifiedCid.encodeToByteArray())
            val sendResp = pbLen(1, qualifiedCid.encodeToByteArray())
            val listProjectsSafetyBase64 = listProjectsResp.toByteString().base64().encodeToByteArray()
            val unsafeTrustedDomainStatus = pbVarint(1, 3L) +
                pbLen(2, "Request unsafe for trusted domain: aicode.clients6.google.com".encodeToByteArray())
            val badOriginStatus = pbVarint(1, 3L) +
                pbLen(2, "Bad request: Origin doesn't match Host for XD3.".encodeToByteArray())

            val seenMethods = mutableListOf<String>()
            val seenMutex = Mutex()
            var sendBodySize = 0
            var relayCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                if (request.url.host == "aicode.clients6.google.com") {
                    // Simulate real Google ESF trusted-domain security rules:
                    // 1) Binary `application/x-protobuf` + SAPISIDHASH MUST send `X-Goog-Encode-Response-If-Executable: base64`
                    // 2) Sending `X-Origin` to `aicode.clients6.google.com` fails XD3 origin check.
                    if (!request.headers["X-Goog-Encode-Response-If-Executable"].equals("base64", ignoreCase = true)) {
                        return@MockEngine respond(
                            content = unsafeTrustedDomainStatus,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    if (request.headers["X-Origin"] != null) {
                        return@MockEngine respond(
                            content = badOriginStatus,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    val rpc = path.substringAfterLast('/')
                    seenMutex.withLock {
                        seenMethods.add(rpc)
                        if (rpc == "SendUserCascadeMessage") sendBodySize = bodyBytes.size
                    }
                    if (rpc == "ListProjects") {
                        // Return safety-encoded base64 to verify ESF `X-Goog-Safety-Encoding: base64` unwrapping.
                        return@MockEngine respond(
                            content = listProjectsSafetyBase64,
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf("text/plain"),
                                "X-Goog-Safety-Encoding" to listOf("base64"),
                                "X-Goog-Safety-Content-Type" to listOf("application/x-protobuf"),
                            ),
                        )
                    }
                    val respBytes = when (rpc) {
                        "ListConversations" -> listConvsResp
                        "ListTriggers" -> listTriggersResp
                        "RunTrigger", "DeleteTrigger", "CancelCascade" -> ByteArray(0)
                        "StartCascade" -> startResp
                        "SendUserCascadeMessage" -> sendResp
                        else -> ByteArray(0)
                    }
                    respond(
                        content = respBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                } else {
                    if (path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand")) {
                        seenMutex.withLock { relayCalls += 1 }
                    }
                    respond("Mac mini offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            val federated = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
            )
            assertTrue(federated.cloudSucceeded)
            assertEquals(listOf(cloudProjId), federated.cloudProjects.map { it.id })
            assertEquals(listOf(qualifiedCid), federated.summaries.map { it.cascadeId })
            assertEquals("App Bug Report and Feedback", federated.summaries.first().title)
            assertEquals(42, federated.summaries.first().stepCount)

            val automations = client.listAutomations()
            assertEquals(1, automations.size)
            assertEquals(triggerId, automations[0].id)
            assertEquals("cloud:aicode", automations[0].originInstanceUuid)

            client.triggerAutomationNow(automationId = triggerId, instanceUuidOverride = "cloud:aicode")
            client.deleteAutomation(automationId = triggerId, instanceUuidOverride = "cloud:aicode")

            val startedId = client.startCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                initialPrompt = "Hello Cloud",
                modelId = "MODEL_PLACEHOLDER_M37",
                cloudProjectId = cloudProjId,
                isCloud = true,
            )
            assertEquals(qualifiedCid, startedId)

            val photo = dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "img-1",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "bug.png",
                targetUri = "attachment://img-1",
                mimeType = "image/png",
                inlinePayload = "iVBORw0KGgo=",
            )
            client.sendUserCascadeMessage(
                cascadeId = bareCid,
                message = "Inspect screenshot",
                attachments = listOf(photo),
                modelId = "MODEL_PLACEHOLDER_M37",
                isCloud = true,
            )
            client.cancelCascadeInvocation(cascadeId = bareCid)

            assertTrue("ListProjects" in seenMethods)
            assertTrue("ListConversations" in seenMethods)
            assertTrue("ListTriggers" in seenMethods)
            assertTrue("RunTrigger" in seenMethods)
            assertTrue("DeleteTrigger" in seenMethods)
            assertTrue("StartCascade" in seenMethods)
            assertTrue("SendUserCascadeMessage" in seenMethods)
            assertTrue("CancelCascade" in seenMethods)
            assertTrue(sendBodySize > 20, "Must encode prompt + photo media + model override")
            assertEquals(0, relayCalls, "All Cloud ops must bypass Mac mini Relay completely")
        }
    }

    @Test
    fun testCloudRelay404FastPeerFailoverAndBareUuidCloudRecovery() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            fun makePlannerStep(text: String): ByteArray =
                pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbLen(1, text.encodeToByteArray()))

            val localStepsProto = pbLen(1, makePlannerStep("Loaded from peer window"))
            val bareCloudCid = "8b6832f4-c9e9-41c2-9a1b-9aee00000001"
            val qualifiedCloudCid = "v1/default/jetski_remote_agents_3p_devbox/$bareCloudCid"
            val stepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(0UL)) +
                pbLen(2, makePlannerStep("Recovered via Direct Cloud")) +
                pbVarint(3, 1L)
            val cloudResp = pbLen(1, qualifiedCloudCid.encodeToByteArray()) +
                pbLen(2, pbLen(7, pbLen(1, stepsUpdate)))

            val instWrong = "inst-wrong-window"
            val instRight = "inst-right-window"
            val localCid = "local-on-right-window"

            val wrongWindowCalls = mutableListOf<String>()
            var streamProxyCalls = 0
            var directCloudCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instWrong",["MacMini-local","2.34.0",true],1,[1740000000,0]],["$instRight",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamProxyCalls += 1
                        respond("", HttpStatusCode.InternalServerError)
                    }
                    path.endsWith("/GetConversation") -> {
                        directCloudCalls += 1
                        respond(
                            content = cloudResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bodyText) as JsonArray
                        val targetUuid = (jspbArr[0] as JsonPrimitive).content
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        val innerB64 = (jspbArr[2] as JsonPrimitive).content
                        val headersArr = jspbArr[3] as JsonArray
                        val isProto = headersArr.any { entry ->
                            val pair = entry as? JsonArray ?: return@any false
                            (pair.getOrNull(0) as? JsonPrimitive)?.content?.equals("content-type", ignoreCase = true) == true &&
                                (pair.getOrNull(1) as? JsonPrimitive)?.content?.contains("application/proto", ignoreCase = true) == true
                        }
                        val innerStr = CloudRelayJspbCodec.decodeBase64Flexible(innerB64)?.decodeToString().orEmpty()
                        val method = rpcPath.substringAfterLast('/')
                        when {
                            targetUuid == instWrong -> {
                                wrongWindowCalls.add("$method:${if (isProto) "proto" else "json"}")
                                val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$errB64",[["content-type","application/json"]],404]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            targetUuid == instRight && method == "GetCascadeTrajectorySteps" && innerStr.contains(localCid) -> {
                                val okB64 = localStepsProto.toByteString().base64()
                                respond(
                                    content = """["$okB64",[["content-type","application/proto"]],200]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> {
                                val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                                respond(
                                    content = """["$errB64",[["content-type","application/json"]],404]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instWrong,
                    hostname = "MacMini-local",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instWrong",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance()

            val localSteps = client.fetchAllTrajectorySteps(
                cascadeId = localCid,
                isCloud = false,
                instanceUuidOverride = instWrong,
            )
            assertEquals("Loaded from peer window", localSteps.firstOrNull()?.plannerResponse?.response)
            assertEquals(listOf("GetCascadeTrajectorySteps:proto", "LoadTrajectory:json"), wrongWindowCalls)
            assertEquals(0, streamProxyCalls, "Must NOT waste 3.5s on StreamAgentStateUpdates after confirmed 404")

            val recoveredCloud = client.fetchAllTrajectorySteps(
                cascadeId = bareCloudCid,
                isCloud = false,
                instanceUuidOverride = instWrong,
            )
            assertEquals("Recovered via Direct Cloud", recoveredCloud.firstOrNull()?.plannerResponse?.response)
            assertEquals(0, streamProxyCalls)
            assertEquals(1, directCloudCalls)
        }
    }

    @Test
    fun testDirectOnePlatformCloud403FallbackAndStructuredFileAttachmentDirectOnePlatform() = runTest {
        withContext(Dispatchers.Default) {
            val instUuid = "inst-relay-fallback-1"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/11223344-5566-7788-99aa-bbccddeeff00"

            // Part 1: 403 from aicode.clients6.google.com falls back to Mac mini Relay and caches unsupported
            val aicodeCalls1 = mutableListOf<String>()
            val relayMethods1 = mutableListOf<String>()
            val engine1 = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        aicodeCalls1.add(path.substringAfterLast('/'))
                        respond(
                            content = "permission_denied",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instUuid",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bodyText) as JsonArray
                        val method = (jspbArr[1] as JsonPrimitive).content.substringAfterLast('/')
                        relayMethods1.add(method)
                        val okJson = if (method == "GetAllCascadeTrajectories") {
                            """{"trajectorySummaries":{"$cloudCid":{"summary":"Relay Fallback Cloud Chat","status":"CASCADE_RUN_STATUS_IDLE","stepCount":2}}}"""
                        } else {
                            "{}"
                        }
                        respond(
                            content = encodeJspbProxyResponse(okJson),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client1 = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instUuid,
                    hostname = "MacMini-local",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine1),
            )
            client1.resolveCloudRelayInstance()
            // Default policy (`allowCloudDesktopRelayFallback == false`): 403 never falls back to Desktop Relay!
            val fedDefault = client1.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertFalse(fedDefault.cloudSucceeded)
            assertEquals(emptyList(), relayMethods1, "Default Cloud policy must NEVER call Desktop ProxyCommand on 403")
            kotlin.test.assertFailsWith<AntigravityRpcError.Unauthorized> {
                client1.sendUserCascadeMessage(
                    cascadeId = cloudCid,
                    message = "Follow-up after 403 without fallback",
                    modelId = "MODEL_PLACEHOLDER_M37",
                    isCloud = true,
                )
            }
            assertEquals(emptyList(), relayMethods1, "Default Cloud send must NEVER call Desktop ProxyCommand on 403")

            // Explicit future manual opt-in (`allowCloudDesktopRelayFallback = true`):
            aicodeCalls1.clear()
            client1.allowCloudDesktopRelayFallback = true
            val fed = client1.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertTrue(fed.cloudSucceeded)
            assertEquals(listOf(cloudCid), fed.summaries.map { it.cascadeId })

            client1.sendUserCascadeMessage(
                cascadeId = cloudCid,
                message = "Follow-up after 403",
                modelId = "MODEL_PLACEHOLDER_M37",
                isCloud = true,
            )
            assertFalse("SendUserCascadeMessage" in aicodeCalls1, "Opt-in fallback caches directOnePlatformCloudUnsupported after 403")
            assertTrue("SendUserCascadeMessage" in relayMethods1)

            // Part 2: Structured `@file` attachment on Cloud now encodes TextOrScopeItem directly via 1-hop OnePlatform
            val aicodeCalls2 = mutableListOf<String>()
            val relayMethods2 = mutableListOf<String>()
            var lastDirectSendBytes = ByteArray(0)
            val engine2 = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val method = path.substringAfterLast('/')
                        aicodeCalls2.add(method)
                        if (method == "SendUserCascadeMessage") {
                            lastDirectSendBytes = bodyBytes
                        }
                        respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instUuid",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bodyBytes.decodeToString()) as JsonArray
                        relayMethods2.add((jspbArr[1] as JsonPrimitive).content.substringAfterLast('/'))
                        respond(
                            content = encodeJspbProxyResponse("{}"),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client2 = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instUuid,
                    hostname = "MacMini-local",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine2),
            )
            client2.resolveCloudRelayInstance()
            val fileChip = dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "file-1",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "ProtobufStepCodec.kt",
                targetUri = "file:///workspace/ProtobufStepCodec.kt",
            )
            client2.sendUserCascadeMessage(
                cascadeId = cloudCid,
                message = "Review this file",
                attachments = listOf(fileChip),
                modelId = "MODEL_PLACEHOLDER_M37",
                isCloud = true,
            )
            assertEquals(listOf("SendUserCascadeMessage"), aicodeCalls2, "Structured @file attachment must send 1-hop via Direct OnePlatform")
            assertEquals(emptyList(), relayMethods2, "Structured @file attachment must NOT loop through Mac mini Relay")
            assertTrue(lastDirectSendBytes.decodeToString().contains("ProtobufStepCodec.kt"))
        }
    }

    @Test
    fun testDirectOnePlatformProtobufCodecEdgeCases() {
        fun pbLen(field: Int, payload: ByteArray): ByteArray =
            ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                payload

        fun pbVarint(field: Int, value: Long): ByteArray =
            ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                ProtobufStepCodec.encodeVarint(value.toULong())

        // 1. google.rpc.Status extraction (binary, JSON/JSPB, empty)
        val binStatus = pbVarint(1, 3L) + pbLen(2, "conversation_id must start with v1/".encodeToByteArray())
        assertEquals("conversation_id must start with v1/", ProtobufStepCodec.extractGoogleRpcStatusMessage(binStatus))
        assertEquals(
            """[3,"invalid argument"]""",
            ProtobufStepCodec.extractGoogleRpcStatusMessage("""[3,"invalid argument"]""".encodeToByteArray()),
        )
        assertEquals("", ProtobufStepCodec.extractGoogleRpcStatusMessage(ByteArray(0)))

        // 2. ListProjects filters archived=true and sentinel outside-of-project / out-of-project entries
        val activeProj = pbLen(1, "proj-active".encodeToByteArray()) + pbLen(2, "Active Project".encodeToByteArray())
        val archivedProj = pbLen(1, "proj-old".encodeToByteArray()) + pbLen(2, "Archived".encodeToByteArray()) + pbVarint(4, 1L)
        val outsideProj = pbLen(1, "outside-of-project".encodeToByteArray()) + pbLen(2, "outside-of-project".encodeToByteArray())
        val outOfProj = pbLen(1, "out-of-project".encodeToByteArray()) + pbLen(2, "out-of-project".encodeToByteArray())
        val decodedProjects = ProtobufStepCodec.decodeListProjectsResponse(
            pbLen(1, activeProj) + pbLen(1, archivedProj) + pbLen(1, outsideProj) + pbLen(1, outOfProj),
        )
        assertEquals(listOf("proj-active"), decodedProjects.map { it.id })
        assertEquals("Active Project", decodedProjects.first().name)

        // 3. ListConversations handles Recents (outside-of-project / out-of-project / No Project), RUNNING, WAITING, and nextPageToken
        val waitingConv = pbLen(1, "Needs Approval".encodeToByteArray()) +
            pbLen(4, "v1/default/jetski_remote_agents_3p_devbox/wait-1".encodeToByteArray()) +
            pbVarint(5, 2L) +
            pbLen(8, pbVarint(1, 0L)) +
            pbLen(15, pbLen(23, "outside-of-project".encodeToByteArray()))
        val runningConv = pbLen(1, "Running Turn".encodeToByteArray()) +
            pbLen(4, "v1/default/jetski_remote_agents_3p_devbox/run-1".encodeToByteArray()) +
            pbVarint(5, 2L) +
            pbLen(17, pbLen(7, "file:///home/antigravity/out-of-project".encodeToByteArray()) + pbLen(18, "out-of-project".encodeToByteArray()))
        val (decodedConvs, nextToken) = ProtobufStepCodec.decodeListConversationsResponse(
            pbLen(1, waitingConv) + pbLen(1, runningConv) + pbLen(2, "next-tok-2".encodeToByteArray()),
        )
        assertEquals("next-tok-2", nextToken)
        assertEquals(2, decodedConvs.size)
        assertEquals(CortexStepStatus.WAITING, decodedConvs[0].status)
        assertEquals("Recents", decodedConvs[0].projectSlug)
        assertEquals(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, decodedConvs[0].projectSlug)
        assertNull(decodedConvs[0].cloudProjectId)
        assertEquals("", decodedConvs[0].workspaceUri)
        assertEquals("", decodedConvs[0].branchName)
        assertEquals(CortexStepStatus.IN_PROGRESS, decodedConvs[1].status)
        assertEquals("Recents", decodedConvs[1].projectSlug)
        assertNull(decodedConvs[1].cloudProjectId)
        assertEquals("", decodedConvs[1].workspaceUri)

        // Ensure StartCascade translates Recents/No Project back to wire sentinel "outside-of-project",
        // while EnsureEnvironment omits projectId for standalone chats
        val startPayload = DirectOnePlatformCodec.encodeStartCascadeRequest(
            initialPrompt = "hello",
            projectId = "Recents",
        ).decodeToString()
        assertTrue(startPayload.contains("outside-of-project"), "Standalone StartCascade must send outside-of-project wire ID")
        assertFalse(startPayload.contains("Recents"), "Standalone StartCascade must not send UI label Recents as projectId")
        val envPayload = DirectOnePlatformCodec.encodeEnsureEnvironmentAceRequest(projectId = "Recents").decodeToString()
        assertFalse(envPayload.contains("Recents"), "EnsureEnvironment must omit sentinel projectId")

        // 4. ListTriggers maps PAUSED and ERROR states and resolves projectId via projectNameById
        val pausedTrig = pbLen(1, "trg-paused".encodeToByteArray()) +
            pbVarint(3, 2L) +
            pbLen(4, "Paused Job".encodeToByteArray()) +
            pbLen(15, "proj-active".encodeToByteArray())
        val erroredTrig = pbLen(1, "trg-err".encodeToByteArray()) +
            pbVarint(3, 5L) +
            pbLen(4, "Broken Job".encodeToByteArray()) +
            pbVarint(23, 13L)
        val triggers = ProtobufStepCodec.decodeListTriggersResponse(
            pbLen(1, pausedTrig) + pbLen(1, erroredTrig),
            projectNameById = mapOf("proj-active" to "Active Project"),
        )
        assertEquals(2, triggers.size)
        assertEquals(dev.antigravity.shared.model.AutomationSectionKind.PAUSED, triggers[0].section)
        assertEquals("Active Project", triggers[0].projectSlug)
        assertTrue(triggers[1].needsReview)
        assertEquals("cloud:aicode", triggers[1].originInstanceUuid)
    }

    @Test
    fun testDirectOnePlatformExtendedCloudOpsStreamingAnnotationsAndTriggers() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            val cloudProjId = "proj-ext-1"
            val bareCid = "cc33dd44-ee55-44ff-9988-776655443322"
            val cloudConvId = "v1/default/jetski_remote_agents_3p_devbox/$bareCid"
            val createdConvId = "v1/default/jetski_remote_agents_3p_devbox/new-atomic-99"
            val trigId = "trig-nightly-ext-1"
            val createdTrigId = "trig-created-ext-2"

            // Project with field 5 GitHub resource + default branch (field 13)
            val repoResMsg = pbStr(1, "github") + pbStr(2, "venciallee/PocketAntigravity") + pbStr(3, "venciallee/PocketAntigravity") + pbStr(13, "develop")
            val projectProto = pbStr(1, cloudProjId) + pbStr(2, "PocketAntigravity") + pbLen(5, repoResMsg)
            val listProjectsResp = pbLen(1, projectProto)
            val createProjectResp = pbLen(1, projectProto)
            val listResourcesResp = pbLen(1, repoResMsg)

            // Conversation with annotations (field 15: title=1, archived=4, markedAsUnread=8, pinned=12, projectId=23) + stepCount (field 2)
            val annotationsProto = pbStr(1, "Pinned Cloud Spec Review") +
                pbVarint(4, 0L) +
                pbVarint(8, 1L) +
                pbVarint(12, 1L) +
                pbStr(23, cloudProjId)
            val convProto = pbStr(1, "Raw summary") +
                pbVarint(2, 12L) +
                pbLen(3, pbVarint(1, 1_740_000_500L)) +
                pbStr(4, cloudConvId) +
                pbVarint(5, 1L) +
                pbLen(15, annotationsProto)
            val listConvsResp = pbLen(1, convProto)

            // Trigger with cron fields (field 12 map<string, StringList>) + projectId (field 15)
            val cronEntry = pbStr(1, "expression") + pbLen(2, pbStr(1, "0 9 * * 1-5"))
            val trigProto = pbStr(1, trigId) +
                pbVarint(3, 1L) +
                pbStr(4, "Weekday Security Audit") +
                pbStr(5, "Audit dependencies") +
                pbStr(11, "cron") +
                pbLen(12, cronEntry) +
                pbStr(13, "Weekdays at 09:00") +
                pbStr(15, cloudProjId)
            val createdTrigProto = pbStr(1, createdTrigId) +
                pbVarint(3, 1L) +
                pbStr(4, "Created Cloud Trigger") +
                pbStr(5, "Run nightly checks") +
                pbStr(11, "cron") +
                pbStr(15, cloudProjId)

            val ensureEnvResp = pbLen(1, pbLen(3, pbStr(1, "vm-3p-ext-01")) + pbVarint(4, 2L))

            // PbStream frame for StreamAgentStateUpdates (outer field 1 = StreamAgentStateUpdatesResponse)
            val stepBytes = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Streamed 1-hop directly from OnePlatform"))
            val stepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(0UL)) + pbLen(2, stepBytes) + pbVarint(3, 1L)
            val agentUpdate = pbStr(1, cloudConvId) + pbVarint(3, 1L) + pbLen(7, pbLen(1, stepsUpdate))
            val streamRespMsg = pbLen(1, agentUpdate) + pbStr(2, "resume-tok-1")
            val pbStreamBytes = pbLen(1, streamRespMsg) + pbLen(2, pbVarint(1, 0L))

            val directMethodsHit = mutableListOf<String>()
            val directMethodsMutex = Mutex()
            var lastStartCascadeBytes = ByteArray(0)
            var lastSendBytes = ByteArray(0)
            var relayHits = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        if (!request.headers["X-Goog-Encode-Response-If-Executable"].equals("base64", ignoreCase = true) ||
                            request.headers["X-Origin"] != null
                        ) {
                            respond("Unsafe trusted domain headers", HttpStatusCode.BadRequest)
                        } else {
                            val rpc = path.substringAfterLast('/')
                            directMethodsMutex.withLock { directMethodsHit.add(rpc) }
                            when (rpc) {
                                "ListProjects" -> respond(listProjectsResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "CreateProject" -> respond(createProjectResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "ListAvailableResources" -> respond(listResourcesResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "ListConversations" -> respond(listConvsResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "ListTriggers" -> respond(pbLen(1, trigProto), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "CreateTrigger" -> respond(pbLen(1, createdTrigProto), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "UpdateTrigger", "RunTrigger", "DeleteTrigger", "HandleCascadeUserInteraction", "CancelCascade", "UpsertConversationConfig", "DeleteConversation" ->
                                    respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "EnsureEnvironment" -> respond(ensureEnvResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                "StartCascade" -> {
                                    lastStartCascadeBytes = bytes
                                    respond(pbStr(1, createdConvId), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                                "SendUserCascadeMessage" -> {
                                    lastSendBytes = bytes
                                    respond(pbStr(1, cloudConvId), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                                "StreamAgentStateUpdates" ->
                                    respond(
                                        content = pbStreamBytes.toByteString().base64().encodeToByteArray(),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(
                                            HttpHeaders.ContentType to listOf("text/plain"),
                                            "X-Goog-Safety-Encoding" to listOf("base64"),
                                            "X-Goog-Safety-Content-Type" to listOf("application/x-protobuf"),
                                        ),
                                    )
                                else -> respond("", HttpStatusCode.NotFound)
                            }
                        }
                    }
                    path.endsWith("/ListInstances") ->
                        respond("""[[],5]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        relayHits += 1
                        respond("Mac mini offline", HttpStatusCode.ServiceUnavailable)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 1. Rich Cloud Projects + Conversations + Repos + CreateProject
            val federated = client.fetchFederatedWorkspacesAndSummaries(includeLocal = false, includeCloud = true)
            assertTrue(federated.cloudSucceeded)
            assertEquals("develop", federated.cloudProjects.first().activeBranch)
            assertEquals("cloud://venciallee/PocketAntigravity", federated.cloudProjects.first().workspaceUri)
            val summary = federated.summaries.first()
            assertEquals("Pinned Cloud Spec Review", summary.title)
            assertEquals(12, summary.stepCount)
            assertTrue(summary.isPinned)
            assertTrue(summary.isUnread)
            assertEquals("PocketAntigravity", summary.projectSlug)

            val repos = client.listAvailableResources()
            assertEquals(listOf("venciallee/PocketAntigravity"), repos.map { it.fullName })
            val createdProj = client.createProjectWorkspace(
                dev.antigravity.shared.model.NewProjectDraft(
                    projectName = "PocketAntigravity",
                    runsOn = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
                    selectedRepo = repos.first(),
                )
            )
            assertEquals(cloudProjId, createdProj.id)

            // 2. Cloud Automations CRUD (ListTriggers, CreateTrigger, UpdateTrigger edit + pause/resume)
            val automations = client.listAutomations()
            assertEquals(1, automations.size)
            assertEquals(trigId, automations.first().id)
            assertEquals("cloud:aicode", automations.first().originInstanceUuid)
            assertEquals("0 9 * * 1-5", automations.first().cronExpression)
            assertEquals("PocketAntigravity", automations.first().projectSlug)

            val createdAuto = client.createAutomation(prompt = "Every weekday at 9, run nightly checks", projectSlug = "PocketAntigravity")
            assertEquals(createdTrigId, createdAuto.id)
            assertEquals("cloud:aicode", createdAuto.originInstanceUuid)
            client.updateAutomation(
                automationId = trigId,
                displayName = "Renamed",
                prompt = "New prompt",
                paused = true,
                instanceUuidOverride = "cloud:aicode",
            )
            client.setAutomationPaused(automationId = trigId, paused = false, instanceUuidOverride = "cloud:aicode")

            // 3. Atomic EnsureEnvironment + StartCascade, @file attachment SendUserCascadeMessage, interaction, config, delete
            val fileChip = dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "file-1",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "DirectOnePlatformCodec.kt",
                targetUri = "file:///workspace/DirectOnePlatformCodec.kt",
            )
            val atomicId = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                message = "Fix latency",
                attachments = listOf(fileChip),
                cloudProjectId = cloudProjId,
            )
            assertEquals(createdConvId, atomicId)
            assertTrue(lastStartCascadeBytes.decodeToString().contains("vm-3p-ext-01"))
            assertTrue(lastStartCascadeBytes.decodeToString().contains("DirectOnePlatformCodec.kt"))

            client.sendUserCascadeMessage(
                cascadeId = bareCid,
                message = "Check attached file",
                attachments = listOf(fileChip),
                isCloud = true,
            )
            assertTrue(lastSendBytes.decodeToString().contains("DirectOnePlatformCodec.kt"))

            client.handleCascadeUserInteraction(
                dev.antigravity.shared.model.CascadeUserInteractionPayload(
                    cascadeId = cloudConvId,
                    stepIndex = 2,
                    kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = dev.antigravity.shared.model.CascadeUserInteractionPayload.RunCommandAnswer(
                        confirm = true,
                        proposedCommandLine = "git status",
                        submittedCommandLine = "git status",
                    ),
                )
            )
            client.pinCascade(cloudConvId, isPinned = true)
            client.renameCascade(cloudConvId, newTitle = "Updated Title")
            client.archiveCascade(cloudConvId, isArchived = true)
            client.deleteCascade(cloudConvId)

            // 4. Direct 1-hop streaming (`StreamAgentStateUpdates`)
            val streamedUpdates = mutableListOf<AgentStateLiveUpdate>()
            client.streamAgentStateUpdates(cascadeId = cloudConvId, isCloud = true).collect { upd ->
                streamedUpdates.add(upd)
            }
            assertTrue(streamedUpdates.isNotEmpty(), "Direct 1-hop StreamAgentStateUpdates must emit live updates")
            assertEquals("Streamed 1-hop directly from OnePlatform", streamedUpdates.last().steps.first().plannerResponse?.response)

            assertEquals(0, relayHits, "All extended Cloud ops must bypass Mac mini Relay completely")
            assertTrue(
                directMethodsHit.containsAll(
                    listOf(
                        "ListProjects",
                        "CreateProject",
                        "ListAvailableResources",
                        "ListConversations",
                        "ListTriggers",
                        "CreateTrigger",
                        "UpdateTrigger",
                        "EnsureEnvironment",
                        "StartCascade",
                        "SendUserCascadeMessage",
                        "HandleCascadeUserInteraction",
                        "UpsertConversationConfig",
                        "DeleteConversation",
                        "StreamAgentStateUpdates",
                    )
                )
            )
        }
    }

    @Test
    fun testDirectOnePlatformPbStreamFrameParserAndModelEnumRoundTrip() {
        assertEquals(1000, ProtobufStepCodec.modelEnumNumber("MODEL_PLACEHOLDER_M0"))
        assertEquals("MODEL_PLACEHOLDER_M0", ProtobufStepCodec.modelEnumName(1000))
        assertEquals(246, ProtobufStepCodec.modelEnumNumber("MODEL_GOOGLE_GEMINI_2_5_PRO"))
        assertEquals("MODEL_GOOGLE_GEMINI_2_5_PRO", ProtobufStepCodec.modelEnumName(246))
        assertEquals(1037, ProtobufStepCodec.modelEnumNumber("MODEL_PLACEHOLDER_M37"))
        assertEquals("MODEL_PLACEHOLDER_M37", ProtobufStepCodec.modelEnumName(1037))

        val payload1 = "hello-oneplatform".encodeToByteArray()
        val statusPayload = byteArrayOf(0x08, 0x05, 0x12, 0x03) + "404".encodeToByteArray()
        val combined = byteArrayOf(0x7A, 0x01, 0x20) +
            byteArrayOf(0x0A, payload1.size.toByte()) + payload1 +
            byteArrayOf(0x12, statusPayload.size.toByte()) + statusPayload
        val parser = DirectOnePlatformCodec.PbStreamFrameParser()
        val frames = mutableListOf<DirectOnePlatformCodec.PbStreamFrameParser.Frame>()
        for (b in combined) {
            frames.addAll(parser.feed(byteArrayOf(b)))
        }
        assertFalse(parser.isInvalid)
        assertEquals(2, frames.size)
        val msg = frames[0] as DirectOnePlatformCodec.PbStreamFrameParser.Frame.Message
        assertEquals("hello-oneplatform", msg.payload.decodeToString())
        val status = frames[1] as DirectOnePlatformCodec.PbStreamFrameParser.Frame.Status
        assertEquals(5, status.status.code)
        assertEquals("404", status.status.message)
    }

    @Test
    fun testChromeRemoteControlCloudParityAuthoritativeHexIdTailFirstRetryAndSinglePageBackfill() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            val cloudProjId = "proj-chrome-parity-1"
            val qualifiedId = "v1/default/jetski_remote_agents_3p_devbox/47c64272-a9c9-4550-bff8-eedc26f4e897"
            val hexId1 = "5b6ff006d7c7b62eed25f8029806eef1"
            val hexId2 = "5b6ff006d7c7b62eed25f8029806eef2"

            val repoResMsg = pbStr(1, "github") +
                pbStr(2, "venciallee/PocketAntigravity") +
                pbStr(3, "venciallee/PocketAntigravity") +
                pbStr(13, "main")
            val projectProto = pbStr(1, cloudProjId) + pbStr(2, "PocketAntigravity") + pbLen(5, repoResMsg)
            val listProjectsResp = pbLen(1, projectProto)

            val convQualified = pbStr(1, "Qualified Cloud Chat") +
                pbVarint(2, 18L) +
                pbLen(3, pbVarint(1, 1_740_001_000L)) +
                pbStr(4, qualifiedId) +
                pbVarint(5, 1L) +
                pbLen(15, pbStr(1, "Qualified Cloud Chat") + pbStr(23, cloudProjId))
            val convHex1 = pbStr(1, "Slashless Hex Cloud Chat 1") +
                pbVarint(2, 95L) +
                pbLen(3, pbVarint(1, 1_740_000_900L)) +
                pbStr(4, hexId1) +
                pbVarint(5, 1L) +
                pbLen(15, pbStr(1, "Slashless Hex Cloud Chat 1") + pbStr(23, cloudProjId))
            val convHex2 = pbStr(1, "Slashless Hex Cloud Chat 2") +
                pbVarint(2, 14L) +
                pbLen(3, pbVarint(1, 1_740_000_800L)) +
                pbStr(4, hexId2) +
                pbVarint(5, 1L) +
                pbLen(15, pbStr(1, "Slashless Hex Cloud Chat 2") + pbStr(23, cloudProjId))

            val listPage1Resp = pbLen(1, convQualified) + pbLen(1, convHex1) + pbStr(2, "page-2")
            val listPage2Resp = pbLen(1, convHex2)

            val stepBytes = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Hydrated via Tail-First Page 0"))
            val stepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(0UL)) + pbLen(2, stepBytes) + pbVarint(3, 1L)
            val agentUpdate = pbStr(1, hexId1) + pbVarint(3, 1L) + pbLen(7, pbLen(1, stepsUpdate))
            val getConvHex1Resp = pbStr(1, hexId1) + pbLen(2, agentUpdate)

            val mutex = kotlinx.coroutines.sync.Mutex()
            var listConvCalls = 0
            val getConvBodies = mutableListOf<ByteArray>()
            val sendBodies = mutableListOf<ByteArray>()
            val cancelBodies = mutableListOf<ByteArray>()
            var hex1GetAttempts = 0
            var hex2GetAttempts = 0
            var relayTunnelHits = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val rpc = path.substringAfterLast('/')
                        when (rpc) {
                            "ListProjects" ->
                                respond(listProjectsResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "ListConversations" -> {
                                val callIndex = mutex.withLock {
                                    listConvCalls += 1
                                    listConvCalls
                                }
                                val bodyStr = bytes.decodeToString()
                                val payload = if (bodyStr.contains("page-2") || callIndex >= 2) listPage2Resp else listPage1Resp
                                respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "GetConversation" -> {
                                val bodyStr = bytes.decodeToString()
                                mutex.withLock { getConvBodies.add(bytes) }
                                if (bodyStr.contains(hexId1)) {
                                    val attempt = mutex.withLock {
                                        hex1GetAttempts += 1
                                        hex1GetAttempts
                                    }
                                    if (attempt == 1) {
                                        throw IllegalStateException("The request timed out. (-1001)")
                                    }
                                    respond(getConvHex1Resp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else if (bodyStr.contains(hexId2)) {
                                    mutex.withLock { hex2GetAttempts += 1 }
                                    throw IllegalStateException("The request timed out. (-1001)")
                                } else {
                                    respond("", HttpStatusCode.NotFound)
                                }
                            }
                            "SendUserCascadeMessage" -> {
                                mutex.withLock { sendBodies.add(bytes) }
                                respond(pbStr(1, hexId1), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "CancelCascade" -> {
                                mutex.withLock { cancelBodies.add(bytes) }
                                respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        val allOfflineJspb = """[[["offline-1",["Mac Mini","2.34.0",true],2,[1740000000,0]],["offline-2",["MacBook Pro","2.34.0",true],2,[1740000000,0]],["offline-3",["Mac Studio","2.34.0",true],2,[1740000000,0]]],3]"""
                        respond(allOfflineJspb, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        mutex.withLock { relayTunnelHits += 1 }
                        respond("Mac offline", HttpStatusCode.ServiceUnavailable)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-1",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-1",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 1. Cold-start verifyConnection fetches ONLY Page 1 of ListConversations concurrently with ListInstances
            val handshake = client.verifyConnection()
            assertFalse(handshake.isSelectedHostOnline, "All 3 paired Desktop Macs are DISCONNECTED")
            assertEquals(1, listConvCalls, "Cold-start handshake must fetch only Page 1 of ListConversations")
            assertEquals(2, handshake.summaries.size)
            assertTrue(client.hasPendingCloudConversationsPage(), "Page 2 token must be preserved for background backfill")

            // 2. Background backfill fetches Page 2 and registers hexId2 as authoritative
            val page2 = client.fetchNextCloudConversationsPageIfAvailable()
            assertEquals(1, page2.size)
            assertEquals(hexId2, page2.first().cascadeId)
            assertFalse(client.hasPendingCloudConversationsPage())
            assertEquals(2, listConvCalls)

            // 3. Slash-less hexId1 sends verbatim in 1 candidate (0 fake v1/default/... 404 probes),
            // passes Tail-First pageSize=60 (0x18, 0x3C), retries 1x on timeout, and succeeds on Attempt 2!
            val steps = client.fetchAllTrajectorySteps(
                cascadeId = hexId1,
                knownStepCount = 95,
                isCloud = true,
            )
            assertEquals(1, steps.size)
            assertEquals("Hydrated via Tail-First Page 0", steps.first().plannerResponse?.response)
            assertEquals(2, hex1GetAttempts, "Page 0 timeout must automatically retry 1x and recover")
            for (reqBody in getConvBodies) {
                val decodedStr = reqBody.decodeToString()
                assertFalse(decodedStr.contains("jetski_remote_agents_3p"), "Authoritative hex Cloud ID must NEVER be wrapped in fake v1/default/... prefixes")
                // Verify Tail-First pageSize = 60 (tag 0x18, varint 60 = 0x3C)
                val hasPageSize60 = (0 until reqBody.size - 1).any { idx ->
                    reqBody[idx] == 0x18.toByte() && reqBody[idx + 1] == 0x3C.toByte()
                }
                assertTrue(hasPageSize60, "Cold Page 0 GetConversation must request Tail-First pageSize = 60")
            }

            // 4. SendUserCascadeMessage and CancelCascade on authoritative hexId1 also dispatch verbatim in 1 RPC
            client.sendUserCascadeMessage(
                cascadeId = hexId1,
                message = "Continue fix",
                isCloud = true,
            )
            client.cancelCascadeInvocation(cascadeId = hexId1)
            assertEquals(1, sendBodies.size)
            assertFalse(sendBodies.single().decodeToString().contains("jetski_remote_agents_3p"))
            assertEquals(1, cancelBodies.size)
            assertFalse(cancelBodies.single().decodeToString().contains("jetski_remote_agents_3p"))

            // 5. Double timeout on hexId2 when all Desktop Macs are offline fast-fails with HTTP 504 Cloud timeout (0 dead Mac Relay calls)
            val err = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(
                    cascadeId = hexId2,
                    knownStepCount = 14,
                    isCloud = true,
                )
            }
            assertEquals(504, err.statusCode)
            assertTrue(err.body.contains("Antigravity Cloud timed out"))
            assertEquals(4, hex2GetAttempts)
            assertEquals(0, relayTunnelHits, "Offline Mac Relay tunnel must NEVER be called for Cloud conversations")
        }
    }

    @Test
    fun testDirectCloudIsolatesOnlineDesktopRelayFromPoisoningUnpagedRecoveryAndReauth() = runTest {
        withContext(Dispatchers.Default) {
            fun pbTag(field: Int, wire: Int): ByteArray =
                ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                pbTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())
            fun pbVarint(field: Int, value: Long): ByteArray =
                pbTag(field, 0) + ProtobufStepCodec.encodeVarint(value.toULong())

            val cloudGitId = "v1/default/jetski_remote_agents_3p_devbox/git-simplify-cold-001"
            val cloudUnpagedId = "v1/default/jetski_remote_agents_3p_devbox/unpaged-hydrate-002"
            val cloudTimeoutId = "v1/default/jetski_remote_agents_3p_devbox/cold-timeout-003"
            val cloudAuthId = "v1/default/jetski_remote_agents_3p_devbox/expired-cookie-004"

            val convGit = pbStr(1, "Git命令显示简化设置") +
                pbVarint(2, 12L) +
                pbLen(3, pbVarint(1, 1_740_002_000L)) +
                pbStr(4, cloudGitId) +
                pbVarint(5, 1L)
            val listResp = pbLen(1, convGit)

            val gitStep = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Loaded directly from aicode without Desktop 504"))
            val gitStepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(0UL)) + pbLen(2, gitStep) + pbVarint(3, 1L)
            val gitAgentUpdate = pbStr(1, cloudGitId) + pbVarint(3, 1L) + pbLen(7, pbLen(1, gitStepsUpdate))
            val gitGetResp = pbStr(1, cloudGitId) + pbLen(2, gitAgentUpdate)

            val emptyGetResp = pbStr(1, cloudUnpagedId)
            val unpagedStep = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Recovered via unpaged GetConversation"))
            val unpagedStepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(0UL)) + pbLen(2, unpagedStep) + pbVarint(3, 1L)
            val unpagedAgentUpdate = pbStr(1, cloudUnpagedId) + pbVarint(3, 1L) + pbLen(7, pbLen(1, unpagedStepsUpdate))
            val unpagedGetResp = pbStr(1, cloudUnpagedId) + pbLen(2, unpagedAgentUpdate)

            val mutex = kotlinx.coroutines.sync.Mutex()
            var desktopStreamProxyHits = 0
            var unpagedCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "ListProjects" ->
                                respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "ListConversations" ->
                                respond(listResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "StreamAgentStateUpdates" ->
                                respond("permission_denied", HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "GetConversation" -> {
                                val bodyStr = bytes.decodeToString()
                                val hasPageSizeTag = (0 until bytes.size - 1).any { idx -> bytes[idx] == 0x18.toByte() }
                                when {
                                    bodyStr.contains(cloudGitId) ->
                                        respond(gitGetResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                    bodyStr.contains(cloudUnpagedId) -> {
                                        if (hasPageSizeTag) {
                                            respond(emptyGetResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                        } else {
                                            mutex.withLock { unpagedCalls += 1 }
                                            respond(unpagedGetResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                        }
                                    }
                                    bodyStr.contains(cloudTimeoutId) ->
                                        throw IllegalStateException("The request timed out. (-1001)")
                                    bodyStr.contains(cloudAuthId) ->
                                        respond("unauthenticated", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                    else -> respond("", HttpStatusCode.NotFound)
                                }
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        // Online Desktop Mac (`status = 1` CONNECTED) MUST NOT hijack pure Cloud conversations!
                        val onlineJspb = """[[["online-mac-1",["devstation-mac-mini","2.34.0",true],1,[1740000000,0]]],5]"""
                        respond(onlineJspb, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond("""["e30=",[["content-type","application/json"]],200]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        mutex.withLock { desktopStreamProxyHits += 1 }
                        throw IllegalStateException("The request timed out. (-1001)")
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "online-mac-1",
                    hostname = "devstation-mac-mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/online-mac-1",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.verifyConnection()

            // 1. Even if Direct StreamAgentStateUpdates returns 403, Direct GetConversation stays enabled!
            val gitSteps = client.fetchAllTrajectorySteps(cascadeId = cloudGitId, knownStepCount = 12, isCloud = true)
            assertEquals(1, gitSteps.size)
            assertEquals("Loaded directly from aicode without Desktop 504", gitSteps.first().plannerResponse?.response)

            // 2. Empty page0 on knownStepCount > 0 recovers via unpaged GetConversation(pageSize = null)
            val unpagedSteps = client.fetchAllTrajectorySteps(cascadeId = cloudUnpagedId, knownStepCount = 4, isCloud = true)
            assertEquals(1, unpagedSteps.size)
            assertEquals("Recovered via unpaged GetConversation", unpagedSteps.first().plannerResponse?.response)
            assertEquals(1, unpagedCalls)

            // 3. Timeout on Cloud conversation even with an ONLINE Desktop Mac throws Cloud 504 directly (0 StreamProxyCommand hits, never "waiting for Antigravity Desktop")
            val timeoutErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = cloudTimeoutId, knownStepCount = 8, isCloud = true)
            }
            assertEquals(504, timeoutErr.statusCode)
            assertTrue(timeoutErr.body.contains("Antigravity Cloud timed out"))
            assertFalse(timeoutErr.body.contains("Antigravity Desktop"))

            // 4. HTTP 401 on GetConversation throws Unauthorized immediately to trigger Google Re-Sign-In
            kotlin.test.assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.fetchAllTrajectorySteps(cascadeId = cloudAuthId, knownStepCount = 5, isCloud = true)
            }
            assertEquals(0, desktopStreamProxyHits, "Online Desktop Mac StreamProxyCommand must NEVER be hit for authoritative Cloud conversations")
        }
    }

    @Test
    fun testDirectCloudPartialListTimeoutPreservesCloudFailedAndBareUuidRelaySeedProbesDevboxPrefix() = runTest {
        withContext(Dispatchers.Default) {
            fun pbTag(field: Int, wire: Int): ByteArray =
                ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                pbTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())
            fun pbVarint(field: Int, value: Long): ByteArray =
                pbTag(field, 0) + ProtobufStepCodec.encodeVarint(value.toULong())

            val bareUuid = "47c64272-a9c9-4550-bff8-eedc26f4e897"
            val qualifiedDevboxId = "v1/default/jetski_remote_agents_3p_devbox/$bareUuid"
            assertTrue(dev.antigravity.shared.model.AntigravityCloudDetector.matchesCascadeIdentifier(bareUuid, qualifiedDevboxId))
            assertEquals(
                qualifiedDevboxId,
                dev.antigravity.shared.model.AntigravityCloudDetector.preferCanonicalCascadeId(bareUuid, qualifiedDevboxId),
            )

            val listProjectsResp = pbLen(
                1,
                pbStr(1, "proj-pocket-ag") + pbStr(2, "venciallee/PocketAntigravity"),
            )
            // Page 0: active IN_PROGRESS run (`field 3 = 2` on AgentStateUpdate) + step #599 planner response
            val tailStep = pbVarint(1, 15L) + pbVarint(4, 2L) + pbLen(20, pbStr(1, "Viewing KMP authoritativeCloudId"))
            val stepsUpdate = pbLen(1, ProtobufStepCodec.encodeVarint(599UL)) + pbLen(2, tailStep) + pbVarint(3, 600L)
            val agentUpdate = pbStr(1, qualifiedDevboxId) + pbVarint(3, 2L) + pbLen(7, pbLen(1, stepsUpdate))
            val page0Resp = pbStr(1, qualifiedDevboxId) + pbLen(2, agentUpdate)

            val mutex = kotlinx.coroutines.sync.Mutex()
            val seenGetCandidates = mutableListOf<String>()
            var streamProxyHits = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "ListProjects" ->
                                respond(listProjectsResp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "ListConversations" ->
                                throw IllegalStateException("The request timed out. (-1001)")
                            "GetConversation" -> {
                                val bodyStr = bytes.decodeToString()
                                mutex.withLock { seenGetCandidates += bodyStr }
                                if (bodyStr.contains(qualifiedDevboxId)) {
                                    respond(page0Resp, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else {
                                    respond("", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        val offlineJspb = """[[["offline-mac-1",["MacBook Pro","2.34.0",false],2,[1740000000,0]]],5]"""
                        respond(offlineJspb, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") ->
                        throw IllegalStateException("The request timed out. (-1001)")
                    path.endsWith("/StreamProxyCommand") -> {
                        mutex.withLock { streamProxyHits += 1 }
                        throw IllegalStateException("The request timed out. (-1001)")
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-1",
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-1",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 1. Seed a bare 36-char UUID from offline projection / Mac Relay (`fromDirectCloud = false`)
            client.seedRelayState(
                resolvedInstanceUuid = null,
                authUser = null,
                relayApiKey = null,
                relayInstances = emptyList(),
                cloudConversationIds = listOf(bareUuid),
            )

            // 2. ListProjects succeeds (`venciallee/PocketAntigravity`) while ListConversations times out ->
            //    `cloudSucceeded` MUST remain FALSE so cached Cloud summaries & activeSummary are NEVER wiped!
            val refresh = client.fetchFederatedWorkspacesAndSummaries(
                includeLocal = false,
                includeCloud = true,
            )
            assertEquals(1, refresh.cloudProjects.size)
            assertFalse(refresh.cloudSucceeded, "ListProjects succeeding while ListConversations timed out must NOT mark cloudSucceeded = true")

            // 3. Bare UUID still probes `v1/default/jetski_remote_agents_3p_devbox/<uuid>` on GetConversation
            //    and forwards Page 0 `runStatus == IN_PROGRESS` via `onPartialStatus`!
            var observedRunStatus: dev.antigravity.shared.model.CortexStepStatus? = null
            var observedTotalLength: Int? = null
            val loadedSteps = client.fetchAllTrajectorySteps(
                cascadeId = bareUuid,
                knownStepCount = 24,
                isCloud = false, // Even if caller passed isCloud=false, seeded hint routes to Direct Cloud!
                onPartialStatus = { status, total ->
                    observedRunStatus = status
                    observedTotalLength = total
                },
            )
            assertEquals(1, loadedSteps.size)
            assertEquals("Viewing KMP authoritativeCloudId", loadedSteps.first().plannerResponse?.response)
            assertEquals(dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS, observedRunStatus)
            assertEquals(600, observedTotalLength)
            assertTrue(seenGetCandidates.any { it.contains(qualifiedDevboxId) })
            assertEquals(0, streamProxyHits)
        }
    }

    @Test
    fun testMessageSendLatencyGuardrailsDirectCloudSelfHealNegativeCacheAndProto3EmptyStream() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload
            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            // 1. DirectOnePlatformCodec strips synthetic `cloud://` / `https://` URIs from field 4 and omits synthetic 401..413 model enums
            val encodedStart = DirectOnePlatformCodec.encodeStartCascadeRequest(
                initialPrompt = "这么多 Git 命令要显示吗",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                projectId = "a1b2c3d4-0002-4000-8000-000000000002-v2",
                workspaceUris = listOf("cloud://venciallee/PocketAntigravity", "https://github.com/venciallee/PocketAntigravity"),
            )
            val encodedStartStr = encodedStart.decodeToString()
            assertFalse(encodedStartStr.contains("cloud://"), "Synthetic cloud:// URI must never be emitted into workspace_uris")
            assertFalse(encodedStartStr.contains("github.com"), "GitHub repo URL must never be emitted into workspace_uris")
            assertEquals(401, ProtobufStepCodec.modelEnumInt("MODEL_GOOGLE_GEMINI_4_NEON"))
            assertFalse(ProtobufStepCodec.isValidDirectOnePlatformModelEnum(401))
            assertTrue(ProtobufStepCodec.isValidDirectOnePlatformModelEnum(1037))

            val localPathStart = DirectOnePlatformCodec.encodeStartCascadeRequest(
                initialPrompt = "Check local path",
                modelId = "MODEL_PLACEHOLDER_M37",
                workspaceUris = listOf("file:///workspace/app"),
            )
            assertTrue(localPathStart.decodeToString().contains("/workspace/app"))

            val bareRelayUuid = "d2f5d693-52a0-48fb-8c68-9e083044fbcf"
            val bareStartedUuid = "bb9e1273-4f12-4090-9f16-112233445566"
            val createdDirectId = "v1/default/jetski_remote_agents_3p_devbox/99aa88bb-77cc-44dd-88ee-001122334455"
            val invalidArgStatus = pbVarint(1, 3L) + pbStr(2, "Request contains an invalid argument.")

            val mutex = kotlinx.coroutines.sync.Mutex()
            var ensureEnvCalls = 0
            var directStartCalls = 0
            var directGetCalls = 0
            var directSendCalls = 0
            var relaySendCalls = 0
            var relayStreamCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "EnsureEnvironment" -> {
                                val pollNo = mutex.withLock {
                                    ensureEnvCalls += 1
                                    ensureEnvCalls
                                }
                                val ace = pbStr(1, "vm-fast-01") + pbVarint(2, if (pollNo == 1) 1L else 3L)
                                val connState = if (pollNo >= 2) 2L else 1L // STARTING -> CONNECTED
                                val env = pbLen(3, ace) + pbVarint(4, connState)
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "StartCascade" -> {
                                val callNo = mutex.withLock {
                                    directStartCalls += 1
                                    directStartCalls
                                }
                                if (callNo == 1) {
                                    // Simulate server rejecting configOverrides on attempt 1 -> client must self-heal without configOverrides
                                    respond(invalidArgStatus, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else {
                                    respond(pbStr(1, createdDirectId), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "GetConversation" -> {
                                mutex.withLock { directGetCalls += 1 }
                                respond(pbVarint(1, 5L) + pbStr(2, "Conversation not found"), HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "SendUserCascadeMessage" -> {
                                mutex.withLock { directSendCalls += 1 }
                                respond(pbVarint(1, 5L) + pbStr(2, "Conversation not found"), HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        val onlineJspb = """[[["mac-mini-1",["Mac Mini","2.34.0",true],1,[1740000000,0]]],1]"""
                        respond(onlineJspb, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val reqText = bytes.decodeToString()
                        when {
                            reqText.contains("StartCascade") -> {
                                val respJson = """{"cascadeId":"$bareStartedUuid"}"""
                                val b64 = respJson.encodeToByteArray().toByteString().base64()
                                respond("""[["$b64",[["content-type","application/json"]]],null]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            reqText.contains("SendUserCascadeMessage") -> {
                                mutex.withLock { relaySendCalls += 1 }
                                val b64 = "{}".encodeToByteArray().toByteString().base64()
                                respond("""[["$b64",[["content-type","application/json"]]],null]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                            else -> {
                                val b64 = "{}".encodeToByteArray().toByteString().base64()
                                respond("""[["$b64",[["content-type","application/json"]]],null]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                            }
                        }
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        mutex.withLock { relayStreamCalls += 1 }
                        // Proto3 JSON omits `totalLength: 0` on brand-new conversations (`{"update":{"mainTrajectoryUpdate":{}}}`)
                        val proto3EmptyJson = """{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{}}}}""".encodeToByteArray()
                        val connectFrame = ByteArray(5 + proto3EmptyJson.size).also { buf ->
                            buf[0] = 0
                            val len = proto3EmptyJson.size
                            buf[1] = ((len ushr 24) and 0xFF).toByte()
                            buf[2] = ((len ushr 16) and 0xFF).toByte()
                            buf[3] = ((len ushr 8) and 0xFF).toByte()
                            buf[4] = (len and 0xFF).toByte()
                            proto3EmptyJson.copyInto(buf, 5)
                        }
                        val b64 = connectFrame.toByteString().base64()
                        respond(
                            """[["$b64",[["content-type","application/connect+json"]]],null]""",
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "mac-mini-1",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/mac-mini-1",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 2. Atomic 1-hop StartCascade polls EnsureEnvironment until CONNECTED and self-heals HTTP 400 configOverrides
            val created = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                message = "Fix slow send",
                modelId = "MODEL_PLACEHOLDER_M99",
                permissionPreset = AgentPermissionPreset.DEFAULT_POLICY,
                cloudProjectId = "a1b2c3d4-0002-4000-8000-000000000002-v2",
            )
            assertEquals(createdDirectId, created)
            assertEquals(2, mutex.withLock { ensureEnvCalls }, "EnsureEnvironment must poll STARTING -> CONNECTED before StartCascade")
            assertEquals(2, directStartCalls, "HTTP 400 on configOverrides must self-heal via immediate 1x retry without configOverrides")

            // 3. Sending 2 inline photos to an unmapped Mac-Relay bare UUID probes tiny GetConversation(pageSize=1)
            //    WITHOUT uploading multi-MB photo payloads to 404 endpoints, then negative-caches the UUID for 0ms subsequent operations!
            val photo1 = ComposerAttachmentChip(
                id = "p1",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-1.jpg",
                targetUri = "attachment://photo/p1/photo-1.jpg",
                mimeType = "image/jpeg",
                inlinePayload = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo=",
            )
            val photo2 = photo1.copy(id = "p2", label = "photo-2.jpg")
            val missingSendErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(
                    cascadeId = bareRelayUuid,
                    message = "简化 Git 命令显示",
                    attachments = listOf(photo1, photo2),
                    modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                    isCloud = true,
                )
            }
            assertEquals(404, missingSendErr.statusCode)
            assertEquals(0, directSendCalls, "Multi-photo payload must NEVER be uploaded to 404 OnePlatform endpoints")
            assertEquals(3, directGetCalls, "Lightweight GetConversation(pageSize=1) probes run once to detect missing bare UUID")
            assertEquals(0, relaySendCalls, "Default Cloud policy must NOT fall back to Desktop Relay")

            val missingSyncErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(
                    cascadeId = bareRelayUuid,
                    knownStepCount = 0,
                    isCloud = true,
                )
            }
            assertEquals(404, missingSyncErr.statusCode)
            assertEquals(3, directGetCalls, "Negative-cached bare UUID must make 0 additional Direct OnePlatform GetConversation calls")
            assertEquals(0, relayStreamCalls, "Default Cloud policy must NOT open Desktop StreamProxyCommand")

            val emptyPromptErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.startCascade(
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    initialPrompt = "",
                    modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                    cloudProjectId = "a1b2c3d4-0002-4000-8000-000000000002-v2",
                    isCloud = true,
                )
            }
            assertEquals(400, emptyPromptErr.statusCode)

            // Explicit future manual Desktop Relay opt-in (`allowCloudDesktopRelayFallback = true`):
            // verifies proto3 omitted-totalLength stream fast settle and bare-UUID negative cache preservation.
            client.allowCloudDesktopRelayFallback = true
            client.sendUserCascadeMessage(
                cascadeId = bareRelayUuid,
                message = "简化 Git 命令显示",
                attachments = listOf(photo1, photo2),
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                isCloud = true,
            )
            assertEquals(1, relaySendCalls)

            val syncStartMs = currentTimeMillis()
            val emptySteps = client.fetchAllTrajectorySteps(
                cascadeId = bareRelayUuid,
                knownStepCount = 0,
                isCloud = true,
            )
            val syncElapsedMs = currentTimeMillis() - syncStartMs
            assertTrue(emptySteps.isEmpty())
            assertEquals(3, directGetCalls)
            assertEquals(2, relayStreamCalls)
            assertTrue(syncElapsedMs < 2_500L, "Proto3 omitted totalLength=0 stream must settle in <2.5s (took ${syncElapsedMs}ms)")

            val emptyStartedId = client.startCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                initialPrompt = "",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                cloudProjectId = "a1b2c3d4-0002-4000-8000-000000000002-v2",
                isCloud = true,
            )
            assertEquals(bareStartedUuid, emptyStartedId)
            assertEquals(2, directStartCalls)
            client.sendUserCascadeMessage(
                cascadeId = emptyStartedId,
                message = "First message on Relay-started chat",
                isCloud = true,
            )
            assertEquals(3, directGetCalls)
            assertEquals(0, directSendCalls)
            assertEquals(2, relaySendCalls)
        }
    }

    @Test
    fun testFirstOpenHistoryLoadMinimizesPartialRefreshesAndStabilizesTimestamps() = runTest {
        withContext(Dispatchers.Default) {
            fun encodeVarint(v: ULong): ByteArray {
                val out = mutableListOf<Byte>()
                var x = v
                while (x >= 0x80UL) {
                    out.add(((x and 0x7FUL) or 0x80UL).toByte())
                    x = x shr 7
                }
                out.add(x.toByte())
                return out.toByteArray()
            }
            fun pbVarint(field: Int, v: ULong) = encodeVarint((field.toULong() shl 3) or 0UL) + encodeVarint(v)
            fun pbLen(field: Int, b: ByteArray) = encodeVarint((field.toULong() shl 3) or 2UL) + encodeVarint(b.size.toULong()) + b
            fun makePage(convId: String, indices: List<Int>, texts: List<String>, total: Int, nextToken: String): ByteArray {
                var packedIndices = ByteArray(0)
                for (idx in indices) packedIndices += encodeVarint(idx.toULong())
                var stepsUpdate = pbLen(1, packedIndices)
                for (text in texts) {
                    val planner = pbLen(1, text.encodeToByteArray())
                    val step = pbVarint(1, 15UL) + pbVarint(4, 3UL) + pbLen(20, planner)
                    stepsUpdate += pbLen(2, step)
                }
                stepsUpdate += pbVarint(3, total.toULong())
                val mainTraj = pbLen(1, stepsUpdate)
                val agentUpdate = pbLen(7, mainTraj)
                var resp = pbLen(1, convId.encodeToByteArray()) + pbLen(2, agentUpdate)
                if (nextToken.isNotEmpty()) resp += pbLen(3, nextToken.encodeToByteArray())
                return resp
            }
            fun extractToken(bytes: ByteArray): String {
                val off = intArrayOf(0)
                while (off[0] < bytes.size) {
                    val tag = ProtobufStepCodec.readVarint(bytes, off) ?: break
                    val field = (tag shr 3).toInt()
                    val wire = (tag and 0x07UL).toInt()
                    if (wire == 2) {
                        val len = (ProtobufStepCodec.readVarint(bytes, off) ?: break).toInt()
                        val str = bytes.copyOfRange(off[0], off[0] + len).decodeToString()
                        off[0] += len
                        if (field == 2) return str
                    } else if (wire == 0) {
                        ProtobufStepCodec.readVarint(bytes, off) ?: break
                    } else break
                }
                return ""
            }

            // 1. 3-page Direct OnePlatform Cloud history load must emit onPartialSteps ONLY ONCE (Page 0),
            // never firing intermediate refreshes on Page 1 before returning all 3 pages cleanly.
            val qualifiedCid = "v1/default/jetski_remote_agents_3p_devbox/11111111-2222-3333-4444-555555555555"
            val p0 = makePage(qualifiedCid, listOf(4, 5), listOf("Reply 4", "Reply 5"), total = 6, nextToken = "tok-p1")
            val p1 = makePage(qualifiedCid, listOf(2, 3), listOf("Reply 2", "Reply 3"), total = 6, nextToken = "tok-p2")
            val p2 = makePage(qualifiedCid, listOf(0, 1), listOf("Reply 0", "Reply 1"), total = 6, nextToken = "")
            val engine = MockEngine { req ->
                val bodyBytes = (req.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    req.url.encodedPath.endsWith("/GetConversation") -> {
                        val tok = extractToken(bodyBytes)
                        val payload = when (tok) {
                            "" -> p0
                            "tok-p1" -> p1
                            else -> p2
                        }
                        respond(
                            content = payload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-host",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-host",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            val partialSizes = mutableListOf<Int>()
            val allSteps = client.fetchAllTrajectorySteps(
                cascadeId = qualifiedCid,
                knownStepCount = 6,
                isCloud = true,
                onPartialSteps = { partial -> partialSizes.add(partial.size) },
            )
            assertEquals(listOf(2), partialSizes, "3-page Direct Cloud load must emit at most 1 partial paint (Page 0) and accumulate older pages silently")
            assertEquals(listOf(0, 1, 2, 3, 4, 5), allSteps.map { it.stepIndex })

            // 2. Clean Binary Protobuf load with 0 steps needing wire repair must skip redundant onDecodedBeforeRepair callback.
            val cleanStep = pbVarint(1, 15UL) + pbVarint(4, 3UL) + pbLen(20, pbLen(1, "All good".encodeToByteArray()))
            val cleanProtoResp = pbLen(1, cleanStep)
            val lanEngine = MockEngine {
                respond(
                    content = cleanProtoResp,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            }
            val lanClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "local-1",
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42100",
                    isOnline = true,
                ),
                csrfToken = "csrf-1",
                httpClientOverride = HttpClient(lanEngine),
            )
            var beforeRepairCalls = 0
            val protoSteps = lanClient.fetchTrajectoryStepsProtobuf(
                cascadeId = "cas-clean-proto",
                onDecodedBeforeRepair = { beforeRepairCalls += 1 },
            )
            assertEquals(1, protoSteps.size)
            assertEquals(0, beforeRepairCalls, "Clean protobuf response with 0 steps needing repair must not fire duplicate onDecodedBeforeRepair")

            // 3. JSON step decoding without a wire timestamp must deterministically default to 0L (equality-stable across decodes).
            val rawJson = kotlinx.serialization.json.Json.parseToJsonElement(
                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Stable"}}"""
            ) as kotlinx.serialization.json.JsonObject
            val decodedA = requireNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(rawJson, cascadeId = "cas-stable", fallbackIndex = 0, nowEpochMs = 1_700_000_001L))
            val decodedB = requireNotNull(JsonStepAndSummaryDecoder.decodeJsonStep(rawJson, cascadeId = "cas-stable", fallbackIndex = 0, nowEpochMs = 1_700_099_999L))
            assertEquals(0L, decodedA.createdAtEpochMs)
            assertEquals(decodedA, decodedB, "Steps without wire timestamps must decode identically regardless of wall-clock time")
        }
    }

    @Test
    fun testCloudRelayNoDesktopFallbackByDefaultAndThreeRetriesWithExponentialBackoff() = runTest {
        withContext(Dispatchers.Default) {
            fun pbTag(field: Int, wire: Int): ByteArray =
                ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                pbTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())
            fun pbVarint(field: Int, value: Long): ByteArray =
                pbTag(field, 0) + ProtobufStepCodec.encodeVarint(value.toULong())

            // Verify production client defaults: 500ms base exponential backoff (`0.5s -> 1s -> 2s`) & no Desktop fallback
            val prodClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "prod-mac-1",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/prod-mac-1",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            )
            assertFalse(prodClient.allowCloudDesktopRelayFallback)
            assertFalse(prodClient.shouldFallbackCloudToDesktopRelay())
            assertEquals(500L, prodClient.directCloudRetryBaseDelayMs)

            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/backoff-cloud-chat-01"
            val stepUser = pbVarint(1, 14L) + pbVarint(4, 3L) + pbLen(19, pbStr(2, "Hello Cloud"))
            val stepReply = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Recovered on retry"))
            val stepsUpdate = pbLen(
                1,
                ProtobufStepCodec.encodeVarint(0UL) + ProtobufStepCodec.encodeVarint(1UL),
            ) + pbLen(2, stepUser) + pbLen(2, stepReply) + pbVarint(3, 2L)
            val agentUpdate = pbStr(1, cloudCid) + pbVarint(3, 1L) + pbLen(7, pbLen(1, stepsUpdate))
            val getConvPayload = pbStr(1, cloudCid) + pbLen(2, agentUpdate)
            val streamMsg = pbLen(1, agentUpdate)
            val pbStreamBytes = pbLen(1, streamMsg) + pbLen(2, pbVarint(1, 0L))

            val lock = kotlinx.coroutines.sync.Mutex()
            var startCalls = 0
            var sendCalls = 0
            var getCalls = 0
            var streamCalls = 0
            var listCalls = 0
            var relayTunnelHits = 0
            var forceSendExhaustion = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "StartCascade" -> {
                                val attempt = lock.withLock { ++startCalls }
                                if (attempt <= 2) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(pbStr(1, cloudCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "SendUserCascadeMessage" -> {
                                val (attempt, exhaust) = lock.withLock { (++sendCalls) to forceSendExhaustion }
                                if (exhaust || attempt <= 2) {
                                    respond("bad_gateway", HttpStatusCode.BadGateway)
                                } else {
                                    respond(pbStr(1, cloudCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "GetConversation" -> {
                                val attempt = lock.withLock { ++getCalls }
                                if (attempt <= 3) {
                                    respond("gateway_timeout", HttpStatusCode.GatewayTimeout)
                                } else {
                                    respond(getConvPayload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "StreamAgentStateUpdates" -> {
                                val attempt = lock.withLock { ++streamCalls }
                                if (attempt <= 2) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(
                                        content = pbStreamBytes.toByteString().base64().encodeToByteArray(),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(
                                            HttpHeaders.ContentType to listOf("text/plain"),
                                            "X-Goog-Safety-Encoding" to listOf("base64"),
                                            "X-Goog-Safety-Content-Type" to listOf("application/x-protobuf"),
                                        ),
                                    )
                                }
                            }
                            "ListConversations" -> {
                                lock.withLock { ++listCalls }
                                respond("unavailable", HttpStatusCode.ServiceUnavailable)
                            }
                            "ListProjects" -> respond("unavailable", HttpStatusCode.ServiceUnavailable)
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["online-mac-1",["Mac Mini","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        lock.withLock { relayTunnelHits += 1 }
                        respond(encodeJspbProxyResponse("{}"), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "online-mac-1",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/online-mac-1",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 35L
            client.resolveCloudRelayInstance()

            // 1. Atomic Cloud send recovers on attempt 3 (`503 -> 503 -> 200`) with exponential backoff
            val createdId = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                message = "Hello Cloud",
                cloudProjectId = "proj-1",
            )
            assertEquals(cloudCid, createdId)
            assertEquals(3, lock.withLock { startCalls })

            // 2. Follow-up Cloud send recovers on attempt 3 (`502 -> 502 -> 200`), and when all 4 attempts fail,
            //    waits exponential backoff (`35 + 70 + 140 = 245ms`) and throws without touching Desktop Relay!
            client.sendUserCascadeMessage(cascadeId = cloudCid, message = "Turn 2", isCloud = true)
            assertEquals(3, lock.withLock { sendCalls })

            lock.withLock {
                sendCalls = 0
                forceSendExhaustion = true
            }
            val backoffStartMs = currentTimeMillis()
            val exhaustedSendErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(cascadeId = cloudCid, message = "Turn 3 fails", isCloud = true)
            }
            val backoffElapsedMs = currentTimeMillis() - backoffStartMs
            assertEquals(502, exhaustedSendErr.statusCode)
            assertEquals(4, lock.withLock { sendCalls }, "Exhausted Cloud send must run 1 initial + 3 retries = 4 attempts")
            assertTrue(backoffElapsedMs >= 210L, "3 retries with 35ms base exponential backoff (35+70+140=245ms) took only ${backoffElapsedMs}ms")

            // 3. Cloud pull (`fetchAllTrajectorySteps`) recovers on attempt 4 (`504 -> 504 -> 504 -> 200`)
            val pulled = client.fetchAllTrajectorySteps(cascadeId = cloudCid, knownStepCount = 2, isCloud = true)
            assertEquals(2, pulled.size)
            assertEquals(4, lock.withLock { getCalls })

            // 4. Cloud live state stream (`streamAgentStateUpdates`) recovers on attempt 3 (`503 -> 503 -> 200`)
            val streamedUpdates = mutableListOf<AgentStateLiveUpdate>()
            client.streamAgentStateUpdates(cascadeId = cloudCid, isCloud = true).collect { streamedUpdates.add(it) }
            assertEquals(1, streamedUpdates.size)
            assertEquals(2, streamedUpdates.single().steps.size)
            assertEquals(3, lock.withLock { streamCalls })

            // 5. Cloud state sync (`fetchFederatedWorkspacesAndSummaries`) runs 4 attempts on `ListConversations` and reports `cloudSucceeded = false` with 0 Desktop Relay hits
            val syncRes = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertFalse(syncRes.cloudSucceeded)
            assertEquals(4, lock.withLock { listCalls })
            assertEquals(0, lock.withLock { relayTunnelHits }, "Online Desktop Mac Relay must NEVER be called for any Cloud operation")
        }
    }

    @Test
    fun testRelayStartedCloudCascadeSendsFirstMultiPhotoTurnWithLearnedBackendFieldInOneRpc() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "d25a1fd8-86d5-4478-b0c1-2155382cd6c7-v2"
            val peerUuid = "a1b2c3d4-0002-4000-8000-000000000002-v2"
            val mintedBareUuid = "d2f5d693-b602-40bb-b27e-539e00000001"
            val mutex = kotlinx.coroutines.sync.Mutex()
            var loadTrajectoryCalls = 0
            val sendPayloads = mutableListOf<String>()
            val sendTargets = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        // Simulate geo-IP 403 ("Detected location: CN") with explicit opt-in Desktop Cloud Relay fallback
                        val status403 = byteArrayOf(0x08, 0x07) + "Your location is not eligible. Detected location: CN.".let { msg ->
                            val b = msg.encodeToByteArray()
                            byteArrayOf(0x12, b.size.toByte()) + b
                        }
                        respond(status403, HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["$peerUuid",["mac-mini-peer","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val targetInst = (jspbArr[0] as JsonPrimitive).content
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        val innerB64 = (jspbArr[2] as JsonPrimitive).content
                        val innerJson = CloudRelayJspbCodec.decodeBase64Flexible(innerB64)?.decodeToString().orEmpty()
                        when {
                            rpcPath.endsWith("/StartCascade") -> {
                                if (!innerJson.contains(""""backend":"BACKEND_TYPE_REMOTE_AICODE"""")) {
                                    respond(
                                        content = encodeJspbProxyResponse("""{"code":"invalid_argument","message":"missing backend"}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = encodeJspbProxyResponse("""{"cascadeId":"$mintedBareUuid"}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            rpcPath.endsWith("/LoadTrajectory") -> {
                                mutex.withLock { loadTrajectoryCalls += 1 }
                                respond(
                                    content = encodeJspbProxyResponse("""{}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            rpcPath.endsWith("/SendUserCascadeMessage") -> {
                                mutex.withLock {
                                    sendPayloads.add(innerJson)
                                    sendTargets.add(targetInst)
                                }
                                if (targetInst != hostUuid || !innerJson.contains(""""backend":"BACKEND_TYPE_REMOTE_AICODE"""")) {
                                    respond(
                                        content = encodeJspbProxyResponse("""{"code":"not_found","message":"trajectory not found"}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = encodeJspbProxyResponse("""{}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("""{}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "mbp01a2b3c-dark-ray",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = true
            client.resolveCloudRelayInstance()

            val startedId = client.startCascade(
                workspaceUri = "cloud://sample_app_ai",
                initialPrompt = "Test geo fallback",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                cloudProjectId = "proj-sample-cloud",
                isCloud = true,
            )
            assertEquals(mintedBareUuid, startedId)

            val photos = (1..3).map { i ->
                ComposerAttachmentChip(
                    id = "p-$i",
                    kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                    label = "photo-$i.jpg",
                    targetUri = "attachment://photo/$i/photo-$i.jpg",
                    mimeType = "image/jpeg",
                    inlinePayload = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo=",
                )
            }
            client.sendUserCascadeMessage(
                cascadeId = startedId,
                message = "为什么移动端会话页要显示这么多细节啊？",
                attachments = photos,
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                isCloud = true,
            )

            val (observedLoads, observedPayloads, observedTargets) = mutex.withLock {
                Triple(loadTrajectoryCalls, sendPayloads.toList(), sendTargets.toList())
            }
            assertEquals(0, observedLoads, "First send on Relay-started Cloud cascade must NOT trigger LoadTrajectory")
            assertEquals(1, observedPayloads.size, "Multi-photo Cloud turn must succeed on Attempt 1 without 3x re-uploads")
            assertEquals(listOf(hostUuid), observedTargets, "SendUserCascadeMessage must hit pinned StartCascade instance")
            assertTrue(observedPayloads.single().contains(""""backend":"BACKEND_TYPE_REMOTE_AICODE""""))
        }
    }

    @Test
    fun localProjectIdResolutionStartCascadeBindingAndSelfHealingFallback() = runTest {
        withContext(Dispatchers.Default) {
            fun encodeProxyError(payload: String, statusCode: Int): String {
                val b64 = payload.encodeToByteArray().toByteString().base64()
                return """[["$b64",[["content-type","application/json"],["x-http-status","$statusCode"]]],null]"""
            }

            // 1. Decoder separates localProjectId from cloudProjectId and treats `outside-of-project` as unassigned
            val localSummaryJson = Json.parseToJsonElement(
                """
                {
                  "summary": "Fix local project grouping",
                  "stepCount": 4,
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "trajectoryMetadata": {
                    "projectId": "4cacb7b4-08e9-474d-bc42-4f61dee31321",
                    "workspaceUris": ["file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity"]
                  }
                }
                """.trimIndent(),
            )
            val decodedLocal = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "local-bound-01",
                value = localSummaryJson,
            )
            assertNotNull(decodedLocal)
            assertFalse(decodedLocal.isCloud)
            assertNull(decodedLocal.cloudProjectId, "Local file:// conversation must NOT leak projectId into cloudProjectId")
            assertEquals("4cacb7b4-08e9-474d-bc42-4f61dee31321", decodedLocal.localProjectId)

            val outsideJson = Json.parseToJsonElement(
                """
                {
                  "summary": "AI Providers Connection Issues",
                  "stepCount": 2,
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "trajectoryMetadata": {
                    "projectId": "outside-of-project"
                  }
                }
                """.trimIndent(),
            )
            val decodedOutside = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "outside-01",
                value = outsideJson,
            )
            assertNotNull(decodedOutside)
            assertNull(decodedOutside.cloudProjectId)
            assertNull(decodedOutside.localProjectId)
            assertEquals(dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, decodedOutside.projectSlug)

            // 2. Local StartCascade resolves exact projectId via ListProjects + ReadProject (disambiguating nested same-name folders)
            val hostUuid = "mac-local-proj-01"
            val outerProjId = "ea8a771d-809c-4ea5-9306-ff49b5b3a76d"
            val innerProjId = "4cacb7b4-08e9-474d-bc42-4f61dee31321"
            val validKey = "AI" + "zaSyVALIDKEY0000000000000000000000000"
            val mutex = Mutex()
            val startPayloads = mutableListOf<String>()
            var listProjectsCalls = 0
            var startBehavior = "ok"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook Pro","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val parsed = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val rpcPath = (parsed[1] as JsonPrimitive).content
                        val innerJson = CloudRelayJspbCodec.decodeBase64Flexible((parsed[2] as JsonPrimitive).content)?.decodeToString().orEmpty()
                        val method = rpcPath.substringAfterLast('/')
                        when (method) {
                            "ListProjects" -> {
                                mutex.withLock { listProjectsCalls += 1 }
                                respond(
                                    content = encodeJspbProxyResponse("""{"projectIds":["$outerProjId","$innerProjId"]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "ReadProject" -> {
                                val reqObj = Json.parseToJsonElement(innerJson) as JsonObject
                                val pid = (reqObj["id"] as JsonPrimitive).content
                                val folderUri = if (pid == innerProjId) {
                                    "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity"
                                } else {
                                    "file:///Users/dev/workspace/PocketAntigravity"
                                }
                                respond(
                                    content = encodeJspbProxyResponse(
                                        """{"project":{"id":"$pid","name":"PocketAntigravity","projectResources":{"resources":[{"gitFolder":{"folderUri":"$folderUri","gitBranch":"main"}}]}}}""",
                                    ),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "StartCascade" -> {
                                mutex.withLock { startPayloads.add(innerJson) }
                                when (startBehavior) {
                                    "ok" -> respond(
                                        content = encodeJspbProxyResponse("""{"cascadeId":"cas-local-bound-ok"}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    "unknownProjectEnv" -> {
                                        if (innerJson.contains("projectEnvConfig")) {
                                            respond(
                                                content = encodeProxyError("""{"code":"invalid_argument","message":"unknown field \"projectEnvConfig\""}""", statusCode = 400),
                                                status = HttpStatusCode.OK,
                                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                            )
                                        } else {
                                            respond(
                                                content = encodeJspbProxyResponse("""{"cascadeId":"cas-local-fallback-ws"}"""),
                                                status = HttpStatusCode.OK,
                                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                            )
                                        }
                                    }
                                    "staleProject" -> {
                                        if (innerJson.contains("projectEnvConfig")) {
                                            respond(
                                                content = encodeProxyError("""{"code":"not_found","message":"project not found"}""", statusCode = 404),
                                                status = HttpStatusCode.OK,
                                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                            )
                                        } else {
                                            respond(
                                                content = encodeJspbProxyResponse("""{"cascadeId":"cas-local-stale-fallback"}"""),
                                                status = HttpStatusCode.OK,
                                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                            )
                                        }
                                    }
                                    "offline" -> respond(
                                        content = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]""",
                                        status = HttpStatusCode.BadRequest,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    else -> respond(encodeJspbProxyResponse("{}"), HttpStatusCode.OK)
                                }
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            fun makeRelayClient() = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val client = makeRelayClient()
            client.resolveCloudRelayInstance()

            // 2a. Resolves inner nested folder -> innerProjId (NOT outerProjId!) and sends projectEnvConfig without Cloud backend
            val cid1 = client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                isCloud = false,
                instanceUuidOverride = hostUuid,
            )
            assertEquals("cas-local-bound-ok", cid1)
            val firstStart = mutex.withLock { startPayloads.last() }
            assertTrue(firstStart.contains(""""projectId":"$innerProjId""""), "Expected exact inner localProjectId, got: $firstStart")
            assertTrue(firstStart.contains(""""defaultProjectEnvironment":{}"""))
            assertFalse(firstStart.contains("BACKEND_TYPE_REMOTE_AICODE"), "Local project StartCascade must never set Cloud backend")
            assertEquals(1, mutex.withLock { listProjectsCalls })

            // 2b. Second call for outer folder uses cached ReadProject index with 0 extra ListProjects calls
            val cid2 = client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
                isCloud = false,
                instanceUuidOverride = hostUuid,
            )
            assertEquals("cas-local-bound-ok", cid2)
            val secondStart = mutex.withLock { startPayloads.last() }
            assertTrue(secondStart.contains(""""projectId":"$outerProjId""""), "Expected exact outer localProjectId, got: $secondStart")
            assertEquals(1, mutex.withLock { listProjectsCalls }, "Local project index should remain cached within 30s TTL")

            // 2c. Stale project (HTTP 404) evicts cached projectId and retries cleanly with workspaceUris
            startBehavior = "staleProject"
            val cidStale = client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity",
                isCloud = false,
                instanceUuidOverride = hostUuid,
            )
            assertEquals("cas-local-stale-fallback", cidStale)
            val staleFallbackPayload = mutex.withLock { startPayloads.last() }
            assertTrue(staleFallbackPayload.contains(""""workspaceUris":["file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity"]"""))
            assertFalse(staleFallbackPayload.contains("projectEnvConfig"))

            // 2d. Older Desktop rejecting unknown field `projectEnvConfig` falls back to workspaceUris AND remembers stripped field
            startBehavior = "unknownProjectEnv"
            val countBeforeCompat = mutex.withLock { startPayloads.size }
            val cidCompat = client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                isCloud = false,
                instanceUuidOverride = hostUuid,
                localProjectId = outerProjId,
            )
            assertEquals("cas-local-fallback-ws", cidCompat)
            assertEquals(countBeforeCompat + 2, mutex.withLock { startPayloads.size }, "First compat failure probes projectEnvConfig then retries workspaceUris")
            val cidCompat2 = client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                isCloud = false,
                instanceUuidOverride = hostUuid,
                localProjectId = outerProjId,
            )
            assertEquals("cas-local-fallback-ws", cidCompat2)
            assertEquals(countBeforeCompat + 3, mutex.withLock { startPayloads.size }, "Subsequent call skips unsupported projectEnvConfig in 1 RTT")

            // 2e. Offline host (INSTANCE_NOT_REGISTERED) fails fast in 1 attempt without workspaceUris retry
            startBehavior = "offline"
            val offlineClient = makeRelayClient()
            offlineClient.resolveCloudRelayInstance()
            val countBeforeOffline = mutex.withLock { startPayloads.size }
            val offlineErr = assertFailsWith<AntigravityRpcError.HttpError> {
                offlineClient.startCascade(
                    workspaceUri = "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity",
                    isCloud = false,
                    instanceUuidOverride = hostUuid,
                    localProjectId = innerProjId,
                )
            }
            assertEquals(400, offlineErr.statusCode)
            assertEquals(countBeforeOffline + 1, mutex.withLock { startPayloads.size }, "Offline host must not retry StartCascade")
        }
    }

    @Test
    fun steerDeliveryStrategyEncodesOnDirectCloudAndSelfHealsOnLegacyDesktopHost() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Direct OnePlatform Cloud binary Protobuf encodes field 5 = 1 (NEXT_INVOCATION) & field 13 (clientMessageId)
            val protoBytes = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
                cascadeId = "projects/p/conversations/c-steer",
                messageText = "Skip slow benchmarks",
                deliveryStrategy = dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION.protoInt,
                clientMessageId = "msg-steer-001",
                includeConfigOverrides = true,
            )
            // Tag (5 << 3) | 0 = 0x28, value = 0x01
            var foundField5 = false
            for (i in 0 until protoBytes.size - 1) {
                if (protoBytes[i] == 0x28.toByte() && protoBytes[i + 1] == 0x01.toByte()) {
                    foundField5 = true
                    break
                }
            }
            assertTrue(foundField5, "DirectOnePlatform SendUserCascadeMessageRequest must encode deliveryStrategy=1 in field 5")
            assertTrue(protoBytes.decodeToString().contains("msg-steer-001"))

            // 2. Desktop Connect-RPC JSON sends deliveryStrategy + clientMessageId and self-heals on older Desktop host
            val recordedBodies = mutableListOf<String>()
            val mockEngine = MockEngine { request ->
                val bodyStr = (request.body as? io.ktor.http.content.TextContent)?.text
                    ?: (request.body as? ByteArrayContent)?.bytes()?.decodeToString()
                    ?: ""
                recordedBodies.add(bodyStr)
                if (bodyStr.contains("\"deliveryStrategy\"")) {
                    respond(
                        content = """{"code":"invalid_argument","message":"unknown field \"deliveryStrategy\""}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"ok":true}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val client = AntigravityKmpRpcClient(
                host = testHost(),
                csrfToken = "csrf-steer",
                httpClientOverride = HttpClient(mockEngine),
            )
            client.sendUserCascadeMessage(
                cascadeId = "cas-steer-desktop",
                message = "Focus only on middleware",
                deliveryStrategy = dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
                clientMessageId = "msg-steer-002",
            )
            assertEquals(2, recordedBodies.size, "Legacy Desktop rejecting deliveryStrategy must self-heal in 1 retry")
            assertTrue(recordedBodies[0].contains("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"))
            assertTrue(recordedBodies[0].contains("msg-steer-002"))
            assertFalse(recordedBodies[1].contains("\"deliveryStrategy\""))
        }
    }

    @Test
    fun testDirectCloudEnsureEnvironmentPollsUntilConnectedPreconditionRecoveryAndErrorDetails() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload
            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            // 1. google.rpc.Status ErrorInfo & PreconditionFailure detail extraction
            val errInfoAny = pbStr(1, "type.googleapis.com/google.rpc.ErrorInfo") +
                pbLen(2, pbStr(1, "VM_NOT_READY") + pbStr(2, "aicode.googleapis.com"))
            val preconditionStatusWithInfo = pbVarint(1, 9L) +
                pbStr(2, "Precondition check failed.") +
                pbLen(3, errInfoAny)
            assertEquals(
                "Precondition check failed. [VM_NOT_READY]",
                ProtobufStepCodec.extractGoogleRpcStatusMessage(preconditionStatusWithInfo),
            )
            val precondFailureAny = pbStr(1, "type.googleapis.com/google.rpc.PreconditionFailure") +
                pbLen(2, pbLen(1, pbStr(1, "VM") + pbStr(3, "3P microVM is still starting")))
            val precondStatusWithViolation = pbVarint(1, 9L) +
                pbStr(2, "Precondition check failed.") +
                pbLen(3, precondFailureAny)
            assertEquals(
                "Precondition check failed. [3P microVM is still starting]",
                ProtobufStepCodec.extractGoogleRpcStatusMessage(precondStatusWithViolation),
            )

            // 2. Cold 3P VM (`STARTING -> STARTING -> CONNECTED`) + Standalone ("No Project") + Unready VM timeout
            //    + StartCascade FAILED_PRECONDITION recovery + dormant SendUserCascadeMessage VM wake
            val lock = kotlinx.coroutines.sync.Mutex()
            var mode = "cold-project"
            var ensurePolls = 0
            val ensureBodies = mutableListOf<String>()
            val startBodies = mutableListOf<String>()
            val cancelBodies = mutableListOf<String>()
            var sendAttempts = 0
            var vmReady = false

            val createdCid = "v1/default/jetski_remote_agents_3p_devbox/connected-vm-chat-01"
            val standaloneCid = "v1/default/jetski_remote_agents_3p_devbox/standalone-vm-chat-02"
            val recoveredCid = "v1/default/jetski_remote_agents_3p_devbox/precond-recovered-03"
            val plainPreconditionStatus = pbVarint(1, 9L) + pbStr(2, "Precondition check failed.")

            val engine = MockEngine { request ->
                val rpc = request.url.encodedPath.substringAfterLast('/')
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                val bodyText = bytes.decodeToString()
                when (rpc) {
                    "EnsureEnvironment" -> {
                        val (curMode, pollNo) = lock.withLock {
                            ensurePolls += 1
                            ensureBodies.add(bodyText)
                            mode to ensurePolls
                        }
                        when (curMode) {
                            "cold-project" -> {
                                val connected = pollNo >= 3
                                if (connected) lock.withLock { vmReady = true }
                                val ace = pbStr(1, "ace-vm-project-01") + pbVarint(2, if (connected) 4L else pollNo.toLong())
                                val env = pbLen(3, ace) + pbVarint(4, if (connected) 2L else 1L)
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "standalone" -> {
                                val connected = pollNo >= 2
                                if (connected) lock.withLock { vmReady = true }
                                val ace = pbStr(1, "ace-vm-standalone-02") + pbVarint(2, 2L)
                                val env = pbLen(3, ace) + pbVarint(4, if (connected) 2L else 1L)
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "never-connects" -> {
                                val ace = pbStr(1, "ace-vm-stuck-03") + pbVarint(2, 1L)
                                val env = pbLen(3, ace) + pbVarint(4, 1L) // always STARTING
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "precond-strip-vm" -> {
                                val ace = pbStr(1, "ace-vm-rejected-04") + pbVarint(2, 4L)
                                val env = pbLen(3, ace) + pbVarint(4, 2L)
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            "wake-send" -> {
                                val connected = pollNo >= 2
                                if (connected) lock.withLock { vmReady = true }
                                val ace = pbStr(1, "ace-vm-awake-05") + pbVarint(2, 4L)
                                val env = pbLen(3, ace) + pbVarint(4, if (connected) 2L else 1L)
                                respond(pbLen(1, env), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    "StartCascade" -> {
                        val (curMode, ready) = lock.withLock {
                            startBodies.add(bodyText)
                            mode to vmReady
                        }
                        when (curMode) {
                            "cold-project" -> {
                                if (!ready) {
                                    respond(plainPreconditionStatus, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else {
                                    respond(pbStr(1, createdCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "standalone" -> {
                                if (!ready || !bodyText.contains("ace-vm-standalone-02")) {
                                    respond(plainPreconditionStatus, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else {
                                    respond(pbStr(1, standaloneCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "precond-strip-vm" -> {
                                // Reject explicit ace_vm_id with FAILED_PRECONDITION; succeed once client cleans up VM & retries without ace_vm_id
                                if (bodyText.contains("ace-vm-rejected-04")) {
                                    respond(preconditionStatusWithInfo, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                } else {
                                    respond(pbStr(1, recoveredCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            else -> respond(plainPreconditionStatus, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    "SendUserCascadeMessage" -> {
                        val (attempt, ready) = lock.withLock {
                            sendAttempts += 1
                            sendAttempts to vmReady
                        }
                        if (attempt == 1 || !ready) {
                            respond(preconditionStatusWithInfo, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        } else {
                            respond(pbStr(1, createdCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    "CancelCascade" -> {
                        lock.withLock { cancelBodies.add(bodyText) }
                        respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudEnsureEnvPollIntervalMs = 10L
            client.directCloudEnsureEnvMaxWaitMs = 600L

            // Scenario A: Cold 3P project VM (STARTING -> STARTING -> CONNECTED) succeeds on StartCascade attempt 1
            val created = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                message = "首次打开后，加载完消息还是没置底啊",
                cloudProjectId = "proj-pocket-antigravity",
            )
            assertEquals(createdCid, created)
            assertEquals(3, lock.withLock { ensurePolls })
            assertEquals(1, lock.withLock { startBodies.size }, "StartCascade must only fire after EnsureEnvironment reaches CONNECTED")
            assertTrue(lock.withLock { ensureBodies[1].contains("ace-vm-project-01") }, "Poll #2 must pass vm_id back to EnsureEnvironment")
            assertTrue(lock.withLock { startBodies[0].contains("ace-vm-project-01") })

            // Scenario B: Standalone ("No Project") Cloud chat STILL runs EnsureEnvironment(ace = {}) until CONNECTED
            lock.withLock {
                mode = "standalone"
                ensurePolls = 0
                ensureBodies.clear()
                startBodies.clear()
                vmReady = false
            }
            val standalone = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "",
                message = "Quick standalone cloud question",
                cloudProjectId = null,
            )
            assertEquals(standaloneCid, standalone)
            assertEquals(2, lock.withLock { ensurePolls })
            assertEquals(1, lock.withLock { startBodies.size })

            // Scenario C: Stuck STARTING VM times out cleanly with HTTP 504 + CancelCascade(ace_vm_id), NEVER hitting StartCascade
            lock.withLock {
                mode = "never-connects"
                ensurePolls = 0
                startBodies.clear()
                cancelBodies.clear()
                vmReady = false
            }
            val timeoutErr = kotlin.test.assertFailsWith<AntigravityRpcError.HttpError> {
                client.tryStartAndSendDirectCloudCascade(
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    message = "Stuck VM",
                    cloudProjectId = "proj-pocket-antigravity",
                )
            }
            assertEquals(504, timeoutErr.statusCode)
            assertEquals(0, lock.withLock { startBodies.size }, "Unready STARTING VM must NEVER be sent to StartCascade")
            assertTrue(lock.withLock { cancelBodies.any { it.contains("ace-vm-stuck-03") } }, "Timed-out microVM must be cleaned up via CancelCascade(ace_vm_id)")

            // Scenario D: StartCascade rejecting connected ace_vm_id with FAILED_PRECONDITION cleans up VM & self-heals without ace_vm_id
            lock.withLock {
                mode = "precond-strip-vm"
                ensurePolls = 0
                startBodies.clear()
                cancelBodies.clear()
                vmReady = true
            }
            val recovered = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                message = "Recover rejected vmId",
                cloudProjectId = "proj-pocket-antigravity",
            )
            assertEquals(recoveredCid, recovered)
            assertTrue(lock.withLock { cancelBodies.any { it.contains("ace-vm-rejected-04") } })
            assertFalse(lock.withLock { startBodies.last().contains("ace-vm-rejected-04") })

            // Scenario E: Existing Cloud chat SendUserCascadeMessage hitting FAILED_PRECONDITION wakes VM via EnsureEnvironment(cascadeId) and succeeds
            lock.withLock {
                mode = "wake-send"
                ensurePolls = 0
                ensureBodies.clear()
                sendAttempts = 0
                vmReady = false
            }
            client.sendUserCascadeMessage(
                cascadeId = createdCid,
                message = "Follow-up after VM sleep",
                isCloud = true,
            )
            assertEquals(2, lock.withLock { sendAttempts })
            assertEquals(2, lock.withLock { ensurePolls })
            assertTrue(lock.withLock { ensureBodies.first().contains(createdCid) })
        }
    }

    @Test
    fun localSidecarDecodingAvoidsRawUuidProjectIdAndFormatsCronTzSummary() = runTest {
        withContext(Dispatchers.Default) {
            assertEquals("Daily 21:00", DirectOnePlatformCodec.humanCronSummary("CRON_TZ=UTC 0 21 * * *"))
            assertEquals("Hourly", DirectOnePlatformCodec.humanCronSummary("CRON_TZ=UTC 0 * * * *"))
            assertEquals("Weekdays 09:30", DirectOnePlatformCodec.humanCronSummary("30 9 * * 1-5"))

            val sidecarsJson = """
                {
                  "sidecars": [
                    {
                      "sidecarId": "hydration-reminder",
                      "status": "SIDECAR_STATUS_RUNNING",
                      "config": {
                        "builtin": "schedule",
                        "displayName": "Hydration Reminder",
                        "args": ["CRON_TZ=UTC 0 21 * * *", "agentapi", "new-conversation", "--", "Remind me to drink water"]
                      },
                      "userConfig": {
                        "enabled": true,
                        "projectId": "11111111-2222-3333-4444-555555555555"
                      }
                    }
                  ]
                }
            """.trimIndent()
            val engine = MockEngine { req ->
                if (req.url.encodedPath.endsWith("/GetSidecars")) {
                    respond(sidecarsJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "local-dev",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42100",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(engine),
            )

            val automations = client.listAutomations()
            val item = assertNotNull(automations.firstOrNull { it.id == "hydration-reminder" })
            assertEquals("This Computer", item.projectSlug)
            assertFalse(item.scheduleSummary.contains("11111111-2222"))
            assertEquals("This Computer · Daily 21:00 · Flash", item.scheduleSummary)
        }
    }

    @Test
    fun testCloudRelayTail404SkipsDuplicateFullFetchAndUsesLoadTrajectoryWake() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0099-4000-8000-000000000099-v2"
            val lock = Mutex()
            var stepsCalls = 0
            var loadCalls = 0
            var woken = false
            val protoBytes = buildBinaryPlannerSteps(count = 4)
            val protoB64 = protoBytes.toByteString().base64()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val (_, rpcPath, _) = decodeProxyCommandInner(bytes.decodeToString())
                        when (rpcPath.substringAfterLast('/')) {
                            "LoadTrajectory" -> {
                                lock.withLock {
                                    loadCalls += 1
                                    woken = true
                                }
                                respond(
                                    content = encodeJspbProxyResponse("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                val isWoken = lock.withLock {
                                    stepsCalls += 1
                                    woken
                                }
                                if (isWoken) {
                                    respond(
                                        content = """["$protoB64",[["content-type","application/proto"]]]""",
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    respond(
                                        content = """[5,"not_found: trajectory not found"]""",
                                        status = HttpStatusCode.NotFound,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // knownStepCount = 35 (>= 30) triggers tail-first fetch; on tail 404 it must jump
            // straight to LoadTrajectory wake instead of issuing a doomed pre-wake startIndex=0 call.
            val steps = client.fetchAllTrajectorySteps(
                cascadeId = "cas-tail-wake-35",
                knownStepCount = 35,
                isCloud = false,
            )
            assertEquals(4, steps.size)
            assertEquals(1, lock.withLock { loadCalls }, "Dormant trajectory must wake via LoadTrajectory once")
            assertEquals(
                2,
                lock.withLock { stepsCalls },
                "Expected exactly 2 GetCascadeTrajectorySteps calls (1 tail 404 + 1 post-wake full fetch), never a redundant pre-wake full fetch",
            )
        }
    }

    @Test
    fun testLocalSendSkipsSecondRetryWhenLoadTrajectoryConfirmsNotFound() = runTest {
        withContext(Dispatchers.Default) {
            val lock = Mutex()
            var sendCalls = 0
            var loadCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/SendUserCascadeMessage") -> {
                        lock.withLock { sendCalls += 1 }
                        respond(
                            content = """{"code":"not_found","message":"trajectory not found"}""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/LoadTrajectory") -> {
                        lock.withLock { loadCalls += 1 }
                        respond(
                            content = """{"code":"not_found","message":"trajectory not found"}""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = AntigravityKmpRpcClient(
                host = testHost("demo-mac-send-404"),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<Throwable> {
                client.sendUserCascadeMessage(
                    cascadeId = "cas-missing-on-host",
                    message = "Large attachment follow-up",
                    isCloud = false,
                )
            }
            assertEquals(1, lock.withLock { loadCalls })
            assertEquals(
                1,
                lock.withLock { sendCalls },
                "When LoadTrajectory confirms 404, local send must not re-upload the full payload a second time",
            )
        }
    }

    @Test
    fun testSeedStrippedFieldsEliminatesColdLaunch400RetryAndNotifiesCallback() = runTest {
        withContext(Dispatchers.Default) {
            val lock = Mutex()
            val learned = mutableListOf<Triple<String, String, String>>()
            var badRequestCount = 0
            var sendCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                if (path.endsWith("/SendUserCascadeMessage")) {
                    lock.withLock { sendCount += 1 }
                    if ("\"modelConfig\"" in bodyText) {
                        lock.withLock { badRequestCount += 1 }
                        respond(
                            content = """{"code":"invalid_argument","message":"invalid_argument: unknown field \"modelConfig\""}""",
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val host = testHost("demo-mac-strip-seed")
            val client1 = AntigravityKmpRpcClient(
                host = host,
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )
            client1.setOnStrippedFieldLearned { hostKey, method, field ->
                learned.add(Triple(hostKey, method, field))
            }

            client1.sendUserCascadeMessage(cascadeId = "cas-strip-1", message = "First send", isCloud = false)
            assertEquals(1, lock.withLock { badRequestCount })
            assertEquals(2, lock.withLock { sendCount })
            val firstLearned = assertNotNull(learned.firstOrNull { it.second == "SendUserCascadeMessage" && it.third == "modelConfig" })

            // Cold-launch Client #2 seeded with persisted stripped fields succeeds on attempt #1 with 0 HTTP 400s
            lock.withLock {
                badRequestCount = 0
                sendCount = 0
            }
            val client2 = AntigravityKmpRpcClient(
                host = host,
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(engine),
            )
            client2.seedStrippedFieldsByHost(
                mapOf(firstLearned.first to mapOf("SendUserCascadeMessage" to setOf("modelConfig")))
            )
            client2.sendUserCascadeMessage(cascadeId = "cas-strip-2", message = "Cold-launch send", isCloud = false)
            assertEquals(0, lock.withLock { badRequestCount }, "Seeded client must strip unknown field proactively with 0 HTTP 400 retries")
            assertEquals(1, lock.withLock { sendCount })
        }
    }

    @Test
    fun testDecodeAgentStateStepsUpdateRespectsRequestedStartIndexWhenIndicesOmitted() {
        // Server returns 16 tail steps for a 100-step chat after `initialStepsPageBounds.startIndex = 84`,
        // omitting `indices` and `pageBounds` in the response. Must assign 84..99, NEVER overwrite 0..15!
        val tailJson = buildString {
            append("""{"update":{"conversationId":"cas-tail-offset","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":100,"steps":[""")
            for (i in 0 until 16) {
                if (i > 0) append(",")
                append("""{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Tail $i"}}""")
            }
            append("]}}}}")
        }
        val obj = Json.parseToJsonElement(tailJson) as JsonObject
        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(
            obj = obj,
            cascadeId = "cas-tail-offset",
            requestedStartIndex = 84,
        )
        assertEquals(16, decoded.steps.size)
        assertEquals((84..99).toList(), decoded.steps.map { it.stepIndex })

        // If server ignored pageBounds and returned all 100 steps (rawSteps.size == totalLength), anchor at 0..99
        val fullJson = buildString {
            append("""{"update":{"conversationId":"cas-tail-offset","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":100,"steps":[""")
            for (i in 0 until 100) {
                if (i > 0) append(",")
                append("""{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Step $i"}}""")
            }
            append("]}}}}")
        }
        val fullObj = Json.parseToJsonElement(fullJson) as JsonObject
        val fullDecoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(
            obj = fullObj,
            cascadeId = "cas-tail-offset",
            requestedStartIndex = 84,
        )
        assertEquals(100, fullDecoded.steps.size)
        assertEquals(0, fullDecoded.steps.first().stepIndex)
        assertEquals(99, fullDecoded.steps.last().stepIndex)
    }

    @Test
    fun testTailProtoDetectsIgnoredStepOffsetEvenWhenServerReturnsFewerThanKnownStepCount() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-ignored-offset-short"
            // Summary advertises knownStepCount = 100, but server ignores step_offset and returns 95 steps starting at 0
            // (which is < knownStepCount=100, yet > tailWindow+4=52). Must re-index at 0..94, NOT 52..146!
            fun varint(v: Int): ByteArray {
                var n = v.toUInt()
                val out = mutableListOf<Byte>()
                while (n > 0x7Fu) {
                    out.add(((n and 0x7Fu) or 0x80u).toByte())
                    n = n shr 7
                }
                out.add((n and 0x7Fu).toByte())
                return out.toByteArray()
            }
            fun lenField(fieldNum: Int, payload: ByteArray): ByteArray =
                varint((fieldNum shl 3) or 2) + varint(payload.size) + payload
            fun varintField(fieldNum: Int, value: Int): ByteArray =
                varint((fieldNum shl 3) or 0) + varint(value)
            val serverStepsBytes = (0 until 95).fold(ByteArray(0)) { acc, idx ->
                val stepBytes = if (idx == 0) {
                    varintField(1, 14) + varintField(4, 3) + lenField(19, lenField(1, "Start $idx".encodeToByteArray()))
                } else {
                    varintField(1, 15) + varintField(4, 3) + lenField(20, lenField(1, "Reply $idx".encodeToByteArray()))
                }
                acc + lenField(1, stepBytes)
            }
            val engine = MockEngine { req ->
                if (req.url.encodedPath.endsWith("/GetCascadeTrajectorySteps")) {
                    respond(
                        content = serverStepsBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                    )
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "local-dev",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42100",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(engine),
            )
            val partialEmissions = mutableListOf<List<CascadeStep>>()
            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 100,
                isCloud = false,
                onPartialSteps = { partialEmissions.add(it) },
            )
            assertEquals(95, steps.size)
            assertEquals((0 until 95).toList(), steps.map { it.stepIndex })
            assertTrue(partialEmissions.isNotEmpty())
            assertEquals(0, partialEmissions.first().first().stepIndex, "Must not mis-stamp step 0 with tailOffset=52")
        }
    }

    @Test
    fun testIncrementalBinaryDeltaBacktracksToEarlierInProgressStepToRefreshTerminalStatus() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-backtrack-delta-1"
            val requestedOffsets = mutableListOf<Int>()

            fun varint(v: Int): ByteArray {
                var n = v.toUInt()
                val out = mutableListOf<Byte>()
                while (n > 0x7Fu) {
                    out.add(((n and 0x7Fu) or 0x80u).toByte())
                    n = n shr 7
                }
                out.add((n and 0x7Fu).toByte())
                return out.toByteArray()
            }
            fun lenField(fieldNum: Int, payload: ByteArray): ByteArray =
                varint((fieldNum shl 3) or 2) + varint(payload.size) + payload
            fun varintField(fieldNum: Int, value: Int): ByteArray =
                varint((fieldNum shl 3) or 0) + varint(value)
            fun makeRunCmdStep(statusRaw: Int, cmd: String): ByteArray {
                val cmdBytes = lenField(1, cmd.encodeToByteArray())
                return varintField(1, 21) + varintField(4, statusRaw) + lenField(28, cmdBytes)
            }
            fun makePlannerStep(statusRaw: Int, text: String): ByteArray {
                val prBytes = lenField(1, text.encodeToByteArray())
                return varintField(1, 15) + varintField(4, statusRaw) + lenField(20, prBytes)
            }
            fun makeUserStep(text: String): ByteArray {
                val uBytes = lenField(1, text.encodeToByteArray())
                return varintField(1, 14) + varintField(4, 3) + lenField(19, uBytes)
            }

            val allServerSteps = listOf(
                makeUserStep("Watch CI"),
                makeRunCmdStep(3, "gh run watch 101"), // DONE on server (was IN_PROGRESS locally!)
                makePlannerStep(3, "First status update"),
                makePlannerStep(3, "Second status update"),
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val body = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                if (path.endsWith("/GetCascadeTrajectorySteps")) {
                    // Parse field 2 (step_offset) from protobuf request
                    var offset = 0
                    var i = 0
                    while (i < body.size) {
                        val tag = body[i++].toInt() and 0xFF
                        val fieldNum = tag shr 3
                        val wire = tag and 0x07
                        if (wire == 2) {
                            val len = body[i++].toInt() and 0xFF
                            i += len
                        } else if (wire == 0) {
                            var v = 0
                            var shift = 0
                            while (i < body.size) {
                                val b = body[i++].toInt() and 0xFF
                                v = v or ((b and 0x7F) shl shift)
                                if ((b and 0x80) == 0) break
                                shift += 7
                            }
                            if (fieldNum == 2) offset = v
                        }
                    }
                    requestedOffsets.add(offset)
                    val respPayload = allServerSteps
                        .drop(offset.coerceIn(0, allServerSteps.size))
                        .fold(ByteArray(0)) { acc, stepBytes -> acc + lenField(1, stepBytes) }
                    respond(
                        content = respPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                    )
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "local-dev",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42100",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(engine),
            )

            val existingSteps = listOf(
                CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Watch CI"),
                CascadeStep(
                    cid,
                    1,
                    CortexStepType.RUN_COMMAND,
                    CortexStepStatus.IN_PROGRESS,
                    runCommand = RunCommandPayload("cmd-1", "gh run watch 101", cwd = "~"),
                ),
                CascadeStep(
                    cid,
                    2,
                    CortexStepType.PLANNER_RESPONSE,
                    CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "First status update"),
                ),
                CascadeStep(
                    cid,
                    3,
                    CortexStepType.PLANNER_RESPONSE,
                    CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Second status update"),
                ),
            )

            val refreshed = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 4,
                isCloud = false,
                existingSteps = existingSteps,
            )
            assertEquals(listOf(1), requestedOffsets, "Incremental delta must backtrack startIndex to earliest IN_PROGRESS step (index 1)")
            assertEquals(4, refreshed.size)
            assertEquals(
                CortexStepStatus.DONE,
                refreshed[1].status,
                "Earlier IN_PROGRESS step must be refreshed to DONE on incremental binary delta sync",
            )
        }
    }

    @Test
    fun localProjectIdResolutionHealsPoisonedCacheRetriesTransientListFailureAndHonorsExplicitIdWithEmptyUri() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "mac-proj-heal-01"
            val alphaProjId = "11111111-aaaa-4000-8000-000000000001"
            val betaProjId = "22222222-bbbb-4000-8000-000000000002"
            val validKey = "AI" + "zaSyHEALPROJ0000000000000000000000000"
            val mutex = Mutex()
            val startPayloads = mutableListOf<String>()
            var listProjectsAttempts = 0
            var failFirstListProjects = true

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook-A","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val parsed = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val rpcPath = (parsed[1] as JsonPrimitive).content
                        val innerJson = CloudRelayJspbCodec.decodeBase64Flexible((parsed[2] as JsonPrimitive).content)?.decodeToString().orEmpty()
                        when (rpcPath.substringAfterLast('/')) {
                            "GetAllCascadeTrajectories" -> {
                                // Simulate a stale/cross-project summary tagging alpha-repo URI with betaProjId
                                respond(
                                    content = encodeJspbProxyResponse(
                                        """
                                        {
                                          "trajectorySummaries": {
                                            "cas-poison-1": {
                                              "summary": "Poisoned summary",
                                              "stepCount": 2,
                                              "status": "CASCADE_RUN_STATUS_IDLE",
                                              "lastModifiedTime": "2026-04-12T10:00:00Z",
                                              "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/workspace/alpha-repo"}],
                                              "trajectoryMetadata": {"projectId": "$betaProjId"}
                                            }
                                          }
                                        }
                                        """.trimIndent(),
                                    ),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetWorkspaceInfos" -> respond(
                                content = encodeJspbProxyResponse(
                                    """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/workspace/alpha-repo","displayName":"alpha-repo"},{"workspaceUri":"file:///Users/dev/workspace/beta-repo","displayName":"beta-repo"}]}""",
                                ),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "ListProjects" -> {
                                val shouldFail = mutex.withLock {
                                    listProjectsAttempts += 1
                                    failFirstListProjects && listProjectsAttempts == 1
                                }
                                if (shouldFail) {
                                    respond(
                                        content = """{"code":"unavailable","message":"transient timeout"}""",
                                        status = HttpStatusCode.ServiceUnavailable,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                    )
                                } else {
                                    respond(
                                        content = encodeJspbProxyResponse("""{"projectIds":["$alphaProjId","$betaProjId"]}"""),
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            "ReadProject" -> {
                                val reqObj = Json.parseToJsonElement(innerJson) as JsonObject
                                val pid = (reqObj["id"] as JsonPrimitive).content
                                val folderUri = if (pid == alphaProjId) {
                                    "file:///Users/dev/workspace/alpha-repo"
                                } else {
                                    "file:///Users/dev/workspace/beta-repo"
                                }
                                val name = if (pid == alphaProjId) "alpha-repo" else "beta-repo"
                                respond(
                                    content = encodeJspbProxyResponse(
                                        """{"project":{"id":"$pid","name":"$name","projectResources":{"resources":[{"gitFolder":{"folderUri":"$folderUri","gitBranch":"main"}}]}}}""",
                                    ),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "StartCascade" -> {
                                mutex.withLock { startPayloads.add(innerJson) }
                                respond(
                                    content = encodeJspbProxyResponse("""{"cascadeId":"cas-healed-ok"}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "MacBook-A",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance()

            // 1. Transient ListProjects 503 during initial StartCascade must NOT negative-cache for 30s;
            //    the very next StartCascade retries ListProjects and resolves the exact alphaProjId.
            client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/alpha-repo",
                isCloud = false,
                instanceUuidOverride = hostUuid,
            )
            assertEquals(1, mutex.withLock { listProjectsAttempts })
            assertTrue(
                mutex.withLock { startPayloads.last() }.contains(""""workspaceUris":["file:///Users/dev/workspace/alpha-repo"]"""),
                "First call after transient ListProjects 503 falls back cleanly to workspaceUris",
            )

            // 2. Poison observed cache via GetAllCascadeTrajectories (alpha-repo URI tagged with betaProjId),
            //    then startCascade must retry ListProjects + ReadProject, detect betaProjId belongs to beta-repo,
            //    and heal alpha-repo -> alphaProjId!
            client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                targetInstanceUuid = hostUuid,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = false,
            )
            client.startCascade(
                workspaceUri = "file:///Users/dev/workspace/alpha-repo",
                isCloud = false,
                instanceUuidOverride = hostUuid,
            )
            assertEquals(2, mutex.withLock { listProjectsAttempts }, "Transient 503 must not write 30s negative cache")
            val healedStart = mutex.withLock { startPayloads.last() }
            assertTrue(
                healedStart.contains(""""projectId":"$alphaProjId""""),
                "Authoritative ReadProject URI mapping must heal cross-project poisoned observation, got: $healedStart",
            )
            assertFalse(healedStart.contains(betaProjId), "Must never route alpha-repo to betaProjId")

            // 3. Explicit localProjectId with empty workspaceUri must still bind projectEnvConfig.projectId
            client.startCascade(
                workspaceUri = "",
                isCloud = false,
                localProjectId = alphaProjId,
                instanceUuidOverride = hostUuid,
            )
            val explicitOnlyStart = mutex.withLock { startPayloads.last() }
            assertTrue(
                explicitOnlyStart.contains(""""projectId":"$alphaProjId""""),
                "Explicit localProjectId must survive empty workspaceUri, got: $explicitOnlyStart",
            )
        }
    }

    @Test
    fun testLocalZeroStepCountFallsBackToGetCascadeTrajectoryAndStreamAgentStateUpdates() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-local-zero-known-1"
            val mutex = Mutex()
            val calledMethods = mutableListOf<String>()
            var returnFromGetTrajectory = true

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val method = path.substringAfterLast('/')
                mutex.withLock { calledMethods.add(method) }
                when (method) {
                    "GetCascadeTrajectorySteps" -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "LoadTrajectory" -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "GetCascadeTrajectory" -> {
                        if (returnFromGetTrajectory) {
                            respond(
                                content = """{"trajectory":{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Recovered via GetCascadeTrajectory"}]}}]}}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = "{}",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    "StreamAgentStateUpdates" -> {
                        fun connectFrame(text: String, flags: Byte = 0x00): ByteArray {
                            val b = text.encodeToByteArray()
                            val n = b.size
                            return byteArrayOf(
                                flags,
                                ((n ushr 24) and 0xFF).toByte(),
                                ((n ushr 16) and 0xFF).toByte(),
                                ((n ushr 8) and 0xFF).toByte(),
                                (n and 0xFF).toByte(),
                            ) + b
                        }
                        // Frame 1: empty stub (`totalLength: 0`), Frame 2: hydrated steps
                        val frame1 = """{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":0}}}}"""
                        val frame2 = """{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":1,"indices":[0],"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Recovered via StreamAgentStateUpdates"}]}}]}}}}"""
                        val payload = connectFrame(frame1) + connectFrame(frame2) + connectFrame("{}", flags = 0x02)
                        respond(
                            content = payload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "local-dev",
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42101",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(engine),
            )

            // 1. Even with knownStepCount == 0 and empty 200 `{}` from GetCascadeTrajectorySteps, must try GetCascadeTrajectory
            val viaTraj = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = 0, isCloud = false)
            assertEquals(1, viaTraj.size)
            assertEquals("Recovered via GetCascadeTrajectory", viaTraj.first().userInput)

            // 2. When GetCascadeTrajectory ALSO returns empty `{}`, must fall back to StreamAgentStateUpdates and survive Frame-1 empty stub
            returnFromGetTrajectory = false
            val viaStream = client.fetchAllTrajectorySteps(cascadeId = "$cid-stream", knownStepCount = 0, isCloud = false)
            assertEquals(1, viaStream.size)
            assertEquals("Recovered via StreamAgentStateUpdates", viaStream.first().userInput)
            val methodsSnapshot = mutex.withLock { calledMethods.toList() }
            assertTrue("GetCascadeTrajectory" in methodsSnapshot)
            assertTrue("StreamAgentStateUpdates" in methodsSnapshot)
        }
    }

    @Test
    fun testMultiWindowEmptyResponseDoesNotPinWrongWindowAndRefreshesInstances() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-multi-win-empty-1"
            val winA = "inst-win-a-empty"
            val winB = "inst-win-b-owner"
            val mutex = Mutex()
            var listCalls = 0
            val targetsByCall = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> {
                        val callNum = mutex.withLock { listCalls += 1; listCalls }
                        val body = if (callNum == 1) {
                            """[[["$winA",["demo-mac-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"""
                        } else {
                            """[[["$winA",["demo-mac-dark-ray","2.36.0",true],1,[1740000000,0]],["$winB",["demo-mac-dark-ray","2.36.0",true],1,[1740000001,0]]],5]"""
                        }
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val parsed = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val targetUuid = (parsed[0] as JsonPrimitive).content
                        val rpcPath = (parsed[1] as JsonPrimitive).content
                        val method = rpcPath.substringAfterLast('/')
                        mutex.withLock { targetsByCall.add("$targetUuid:$method") }
                        if (targetUuid == winB && method == "GetCascadeTrajectorySteps") {
                            respond(
                                content = encodeJspbProxyResponse(
                                    """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Found on Window B"}]}}]}""",
                                ),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            // Window A returns empty 200 `{}` (NOT 404)
                            respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        respond(
                            content = "[]",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = winA,
                    hostname = "demo-mac-dark-ray",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$winA",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test-sapisid; __Secure-1PSID=test-sid",
                relayApiKey = "test-relay-api-key",
                httpClientOverride = HttpClient(engine),
            )
            // Seed initial single-window cache (`winA` only)
            client.listRelayInstances()
            assertEquals(1, mutex.withLock { listCalls })

            val steps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 0,
                isCloud = false,
                instanceUuidOverride = winA,
            )
            assertEquals(1, steps.size)
            assertEquals("Found on Window B", steps.first().userInput)
            assertTrue(mutex.withLock { listCalls } >= 2, "Must refresh ListInstances when cached window returns empty 200")

            // Follow-up sync must stay pinned to Window B (NOT Window A!)
            mutex.withLock { targetsByCall.clear() }
            val secondSteps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 1,
                isCloud = false,
                instanceUuidOverride = winA,
            )
            assertEquals(1, secondSteps.size)
            val firstTarget = mutex.withLock { targetsByCall.firstOrNull().orEmpty() }
            assertTrue(firstTarget.startsWith("$winB:"), "Expected follow-up fetch pinned to $winB, got $firstTarget")
        }
    }

    @Test
    fun testStreamAgentStateUpdatesPrunesSparseProdUiGapsFromInitialSteps() = runTest {
        val cid = "cas-sparse-prod-ui-prune"
        // Frame 1 (initial PROD_UI snapshot): index 2 was filtered by PROD_UI, index 3 is planner thought,
        // index 4 is the real user input. Stale/phantom index 2 from initialSteps must be pruned!
        val frame1 = ConnectEnvelope.encode(
            """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1,3,4],"totalLength":5,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"First prompt"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"First reply"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"thinking":"Background thought","thinkingDuration":"16s","response":""}},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"How to test these changes"}]}}]}}}}""".encodeToByteArray(),
        )
        // Frame 2 (incremental delta): appends step 5 without pruning earlier indices 0, 1, 3, 4.
        val frame2 = ConnectEnvelope.encode(
            """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[5],"totalLength":6,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Here is the test plan."}}]}}}}""".encodeToByteArray(),
        )
        val endFrame = ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
        val combined = frame1 + frame2 + endFrame

        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) {
                respond(
                    content = combined,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                )
            } else {
                respond("", HttpStatusCode.NotFound)
            }
        }
        val client = AntigravityKmpRpcClient(
            host = testHost("mac-sparse-prune"),
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        val initialWithPhantom = listOf(
            CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "First prompt"),
            CascadeStep(cid, 1, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "First reply")),
            CascadeStep(cid, 2, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "How to test these changes"),
        )

        val updates = mutableListOf<AgentStateLiveUpdate>()
        client.streamAgentStateUpdates(cascadeId = cid, initialSteps = initialWithPhantom).collect { updates.add(it) }

        assertEquals(2, updates.size)
        assertEquals(listOf(0, 1, 3, 4), updates[0].steps.map { it.stepIndex })
        assertEquals(
            1,
            updates[0].steps.count { it.type == CortexStepType.USER_INPUT && it.userInput == "How to test these changes" },
            "Stale phantom step at sparse PROD_UI gap index 2 must be pruned so user message never duplicates",
        )
        assertEquals(listOf(0, 1, 3, 4, 5), updates[1].steps.map { it.stepIndex })
    }

    @Test
    fun testCloudRelayHeavyWriteDoesNotFailoverOn504TimeoutButStillFailsOverUnregistered() = runTest {
        withContext(Dispatchers.Default) {
            val winA = "inst-win-a-uuid"
            val winB = "inst-win-b-uuid"
            val cid = "cas-heavy-write-failover"
            val mutex = Mutex()
            val observedTargets = mutableListOf<String>()
            var failMode = "timeout504"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$winA",["demo-mac-win1","2.36.0",true],1,[1740000000,0]],["$winB",["demo-mac-win2","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val jspbArr = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val targetInst = (jspbArr[0] as JsonPrimitive).content
                        val rpcPath = (jspbArr[1] as JsonPrimitive).content
                        if (rpcPath.endsWith("/SendUserCascadeMessage")) {
                            mutex.withLock { observedTargets.add(targetInst) }
                            when {
                                targetInst == winA && failMode == "timeout504" -> respond(
                                    content = "ProxyCommand/SendUserCascadeMessage timed out",
                                    status = HttpStatusCode.GatewayTimeout,
                                )
                                targetInst == winA && failMode == "unregistered" -> respond(
                                    content = "instance not registered",
                                    status = HttpStatusCode.BadRequest,
                                )
                                else -> respond(
                                    content = """[["e30=",[["content-type","application/json"]]],null]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        } else {
                            respond(
                                content = """[["e30=",[["content-type","application/json"]]],null]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = winA,
                    hostname = "demo-mac-win1",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$winA",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance()

            // 1. Ambiguous 504 timeout on SendUserCascadeMessage must NOT fail over to sibling window winB
            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(
                    cascadeId = cid,
                    message = "Test heavy write no failover",
                    isCloud = false,
                    instanceUuidOverride = winA,
                )
            }
            assertEquals(504, err.statusCode)
            assertEquals(
                listOf(winA),
                mutex.withLock { observedTargets.toList() },
                "SendUserCascadeMessage must never cross-window failover on ambiguous 504 timeout",
            )

            // 2. Explicit `instance unregistered` error DOES fail over safely to sibling window winB
            mutex.withLock { observedTargets.clear() }
            failMode = "unregistered"
            client.sendUserCascadeMessage(
                cascadeId = cid,
                message = "Test unregistered failover",
                isCloud = false,
                instanceUuidOverride = winA,
            )
            assertEquals(
                listOf(winA, winB),
                mutex.withLock { observedTargets.toList() },
                "Explicit instance unregistered rejection must still fail over to healthy sibling window",
            )
        }
    }

    @Test
    fun directOnePlatformListAvailableModelsDecodesGroupedModelsAndResolvesDesktopModelForCloudSend() = runTest {
        withContext(Dispatchers.Default) {
            fun encodeVarint(value: ULong): ByteArray = ProtobufStepCodec.encodeVarint(value)
            fun pbVarintField(field: Int, value: Int): ByteArray =
                encodeVarint(((field shl 3) or 0).toULong()) + encodeVarint(value.toULong())
            fun pbStringField(field: Int, value: String): ByteArray {
                val bytes = value.encodeToByteArray()
                return encodeVarint(((field shl 3) or 2).toULong()) + encodeVarint(bytes.size.toULong()) + bytes
            }
            fun pbBytesField(field: Int, payload: ByteArray): ByteArray =
                encodeVarint(((field shl 3) or 2).toULong()) + encodeVarint(payload.size.toULong()) + payload
            fun encodeModelOption(modelEnum: Int, displayName: String, isDefault: Boolean = false): ByteArray =
                pbVarintField(1, modelEnum) +
                    pbStringField(2, displayName) +
                    pbStringField(3, "Cloud hosted model") +
                    (if (isDefault) pbVarintField(4, 1) else ByteArray(0))

            // Use MODEL_PLACEHOLDER_M250 (1250), M249 (1249), and M260 (1260) to verify > M200 support too!
            val listModelsPayload = pbBytesField(1, encodeModelOption(1250, "Gemini 4 Neon (High)")) +
                pbBytesField(1, encodeModelOption(1249, "Gemini 4 Neon (Medium)")) +
                pbBytesField(1, encodeModelOption(1260, "Gemini 4 Hydrogen (High)", isDefault = true))

            assertEquals("MODEL_PLACEHOLDER_M250", ProtobufStepCodec.modelEnumName(1250))
            assertEquals(1250, ProtobufStepCodec.modelEnumInt("MODEL_PLACEHOLDER_M250"))

            val decoded = DirectOnePlatformCodec.decodeListAvailableModelsResponse(listModelsPayload)
            assertEquals(setOf("MODEL_PLACEHOLDER_M250", "MODEL_PLACEHOLDER_M249", "MODEL_PLACEHOLDER_M260"), decoded.validModelIds)
            assertEquals("MODEL_PLACEHOLDER_M260", decoded.defaultModelId)
            assertEquals(2, decoded.groupedModels.size)
            val neonGroup = decoded.groupedModels.first { it.displayName == "Gemini 4 Neon" }
            assertEquals("MODEL_PLACEHOLDER_M250", neonGroup.resolvedModelId(ThinkingEffortLevel.HIGH))
            assertEquals("MODEL_PLACEHOLDER_M249", neonGroup.resolvedModelId(ThinkingEffortLevel.MEDIUM))

            var listModelsCalls = 0
            val observedStartModelEnums = mutableListOf<Int>()
            fun extractConfigOverrideModelEnum(startPayload: ByteArray): Int? {
                var i = 0
                val off = IntArray(1)
                while (off[0] < startPayload.size) {
                    val tag = ProtobufStepCodec.readVarint(startPayload, off) ?: break
                    val field = (tag shr 3).toInt()
                    val wire = (tag and 0x07UL).toInt()
                    if (field == 6 && wire == 2) {
                        val len = ProtobufStepCodec.readVarint(startPayload, off)?.toInt() ?: break
                        val cfg = startPayload.copyOfRange(off[0], off[0] + len)
                        off[0] += len
                        val cOff = IntArray(1)
                        while (cOff[0] < cfg.size) {
                            val cTag = ProtobufStepCodec.readVarint(cfg, cOff) ?: break
                            val cField = (cTag shr 3).toInt()
                            val cWire = (cTag and 0x07UL).toInt()
                            if (cField == 1 && cWire == 0) {
                                return ProtobufStepCodec.readVarint(cfg, cOff)?.toInt()
                            } else if (cWire == 0) {
                                ProtobufStepCodec.readVarint(cfg, cOff)
                            } else if (cWire == 2) {
                                val subLen = ProtobufStepCodec.readVarint(cfg, cOff)?.toInt() ?: break
                                cOff[0] += subLen
                            }
                        }
                    } else if (wire == 0) {
                        ProtobufStepCodec.readVarint(startPayload, off)
                    } else if (wire == 2) {
                        val len = ProtobufStepCodec.readVarint(startPayload, off)?.toInt() ?: break
                        off[0] += len
                    }
                    i += 1
                    if (i > 128) break
                }
                return null
            }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListAvailableModels") -> {
                        listModelsCalls += 1
                        respond(
                            content = listModelsPayload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/EnsureEnvironment") -> {
                        val ace = pbStringField(1, "vm-cloud-1") + pbVarintField(2, 4)
                        val env = pbBytesField(3, ace) + pbVarintField(4, 2)
                        val envResp = pbBytesField(1, env)
                        respond(
                            content = envResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/StartCascade") -> {
                        val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                        extractConfigOverrideModelEnum(bodyBytes)?.let { observedStartModelEnums.add(it) }
                        val startResp = pbStringField(1, "3p:cloud-session-model-ok")
                        respond(
                            content = startResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-1",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-1",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 1. fetchModelCatalog(preferCloud = true) fetches Cloud's real models via ListAvailableModels
            val catalog = client.fetchModelCatalog(forceRefresh = false, preferCloud = true)
            assertTrue(catalog.isFromLiveServer)
            assertEquals("MODEL_PLACEHOLDER_M260", catalog.defaultModelId)
            assertEquals(1, listModelsCalls)

            // 2. Sending with synthetic MODEL_GOOGLE_GEMINI_4_NEON resolves to Cloud's Gemini 4 Neon (M250 = 1250)
            val created1 = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "",
                message = "Cloud Only test 1",
                modelId = "MODEL_GOOGLE_GEMINI_4_NEON",
            )
            assertEquals("3p:cloud-session-model-ok", created1)
            assertEquals(listOf(1250), observedStartModelEnums)

            // 3. Sending with a stale/unsupported Desktop enum (MODEL_PLACEHOLDER_M41) falls back to Cloud default (M260 = 1260)
            val created2 = client.tryStartAndSendDirectCloudCascade(
                workspaceUri = "",
                message = "Cloud Only test 2",
                modelId = "MODEL_PLACEHOLDER_M41",
            )
            assertEquals("3p:cloud-session-model-ok", created2)
            assertEquals(listOf(1250, 1260), observedStartModelEnums)
            assertEquals(1, listModelsCalls, "Cloud model catalog should reuse 5-minute TTL cache")
        }
    }

    @Test
    fun testListAutomationsPropagatesLocalGetSidecarsFailureWhenCloudTriggersEmpty() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0077-4000-8000-000000000077"
            var listTriggersCalls = 0
            var getSidecarsCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ListTriggers") -> {
                        listTriggersCalls += 1
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val (_, rpcPath, _) = decodeProxyCommandInner(bytes.decodeToString())
                        if (rpcPath.endsWith("/GetSidecars")) {
                            getSidecarsCalls += 1
                            respond(
                                content = "internal server error",
                                status = HttpStatusCode.InternalServerError,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = instanceUuid,
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.listRelayInstances()

            var caught: Throwable? = null
            try {
                client.listAutomations(includeAllOnlineLocalHosts = true)
            } catch (e: Throwable) {
                caught = e
            }

            assertNotNull(
                caught,
                "listAutomations must propagate local GetSidecars failure instead of swallowing it into emptyList() when Cloud ListTriggers returns 0 items",
            )
            assertEquals(1, listTriggersCalls)
            assertEquals(1, getSidecarsCalls)
        }
    }

    @Test
    fun testCloudRelayPreferTailOnlySkipsFullZeroDownloadAndSupportsContiguousTailDelta() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "a1b2c3d4-0001-4000-8000-000000000099-v2"
            val cid = "cas-relay-tail-first-perf"
            val mutex = Mutex()
            val requestedOffsets = mutableListOf<Int>()
            var serverStepCount = 120

            fun decodeStepOffsetFromProto(bytes: ByteArray): Int {
                val cursor = intArrayOf(0)
                while (cursor[0] < bytes.size) {
                    val tag = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                    val fn = (tag shr 3).toInt()
                    val wt = (tag and 0x7UL).toInt()
                    when (wt) {
                        0 -> {
                            val v = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                            if (fn == 2) return v.toInt()
                        }
                        2 -> {
                            val ln = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
                            cursor[0] += ln
                        }
                        5 -> cursor[0] += 4
                        1 -> cursor[0] += 8
                        else -> break
                    }
                }
                return 0
            }

            fun buildPlannerRangeBytes(indices: IntRange): ByteArray {
                val out = ArrayList<Byte>()
                for (i in indices) {
                    // Use plannerResponse steps across the tail so even a tail with 0 USER_INPUT steps
                    // is proven renderable and self-sufficient on initial open.
                    val stepBytes = if (i == 0) {
                        encodeVarintField(1, 14) +
                            encodeVarintField(4, 3) +
                            encodeLd(19, encodeLd(1, "Initial prompt".encodeToByteArray()))
                    } else {
                        encodeVarintField(1, 15) +
                            encodeVarintField(4, 3) +
                            encodeLd(20, encodeLd(1, "Assistant step #$i".encodeToByteArray()))
                    }
                    out.addAll(encodeLd(1, stepBytes).toList())
                }
                return out.toByteArray()
            }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$instanceUuid","demo-mac",1,null,null,null,"2.36.0"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = Json.parseToJsonElement(bodyText) as kotlinx.serialization.json.JsonArray
                        val rpcPath = (arr[1] as JsonPrimitive).content
                        val b64Payload = (arr[2] as JsonPrimitive).content
                        val rawReq = CloudRelayJspbCodec.decodeBase64Flexible(b64Payload) ?: ByteArray(0)
                        if (rpcPath.endsWith("/GetCascadeTrajectorySteps")) {
                            val offset = decodeStepOffsetFromProto(rawReq)
                            val total = mutex.withLock {
                                requestedOffsets.add(offset)
                                serverStepCount
                            }
                            val sliceBytes = buildPlannerRangeBytes(offset until total)
                            val b64Resp = sliceBytes.toByteString().base64()
                            respond(
                                content = """["$b64Resp",[["content-type","application/proto"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = encodeJspbProxyResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = instanceUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = instanceUuid,
                relayApiKey = "AI" + "zaSyTAILFIRST000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.listRelayInstances()

            // 1. Initial open with preferTailOnly = true must issue ONLY the 48-step tail request (offset = 72)
            // and MUST NOT issue a blocking stepOffset = 0 full-history download.
            val initialSteps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 120,
                isCloud = false,
                instanceUuidOverride = instanceUuid,
                preferTailOnly = true,
            )
            assertEquals(48, initialSteps.size)
            assertEquals(72, initialSteps.first().stepIndex)
            assertEquals(119, initialSteps.last().stepIndex)
            assertEquals(listOf(72), mutex.withLock { requestedOffsets.toList() })
            assertTrue(CascadeStep.isHydratedTailSlice(initialSteps))

            // 2. Subsequent update when 3 new steps arrive must use incremental binary delta (offset = 119),
            // never re-downloading from stepOffset = 0.
            mutex.withLock {
                serverStepCount = 123
                requestedOffsets.clear()
            }
            val updatedSteps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 123,
                isCloud = false,
                instanceUuidOverride = instanceUuid,
                existingSteps = initialSteps,
                preferTailOnly = true,
            )
            assertEquals(51, updatedSteps.size)
            assertEquals(72, updatedSteps.first().stepIndex)
            assertEquals(122, updatedSteps.last().stepIndex)
            assertEquals("Assistant step #122", updatedSteps.last().plannerResponse?.response)
            assertEquals(listOf(119), mutex.withLock { requestedOffsets.toList() })

            // 3. Explicit full history load (preferTailOnly = false, existingSteps = empty) fetches from 0..122.
            mutex.withLock { requestedOffsets.clear() }
            val fullSteps = client.fetchAllTrajectorySteps(
                cascadeId = cid,
                knownStepCount = 123,
                isCloud = false,
                instanceUuidOverride = instanceUuid,
                existingSteps = emptyList(),
                preferTailOnly = false,
            )
            assertEquals(123, fullSteps.size)
            assertEquals(0, fullSteps.first().stepIndex)
            assertEquals(122, fullSteps.last().stepIndex)
            assertTrue(0 in mutex.withLock { requestedOffsets.toList() })
        }
    }
}
