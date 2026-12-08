package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.FilePermissionInteractionSpec
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.StaticPowerStateProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreProtocolParityTest {

    @Test
    fun testConnectEnvelopeRoundTripAndIncrementalStreaming() {
        val f1 = ConnectEnvelope.encode("""{"cascadeId":"cas-1","status":"RUNNING"}""".encodeToByteArray())
        val f2 = ConnectEnvelope.encode(
            """{"error":{"code":"ok"}}""".encodeToByteArray(),
            flags = ConnectEnvelopeFlags.END_STREAM,
        )
        val combined = f1 + f2

        val parser = ConnectStreamParser()
        val parsed = mutableListOf<ConnectEnvelopeFrame>()
        // Feed 1 byte at a time to stress fragmentation
        for (b in combined) {
            parser.feedByte(b)?.let { parsed.add(it) }
        }
        assertFalse(parser.hasBufferedBytes)
        assertEquals(2, parsed.size)
        assertFalse(parsed[0].isEndStream)
        assertTrue(parsed[0].payload.decodeToString().contains("cas-1"))
        assertTrue(parsed[1].isEndStream)
    }

    @Test
    fun testProtobufStepCodecEncodesRequestAndDecodes605Steps() {
        val req = ProtobufStepCodec.encodeGetStepsRequest("cas-large", startIndex = 600)
        // field 1 tag 0x0A, len 9, "cas-large", field 2 tag 0x10, varint(600) = [0xD8, 0x04]
        assertEquals(0x0A.toByte(), req[0])
        assertEquals(9.toByte(), req[1])
        assertEquals("cas-large", req.copyOfRange(2, 11).decodeToString())
        assertEquals(0x10.toByte(), req[11])
        assertContentEquals(byteArrayOf(0xD8.toByte(), 0x04), req.copyOfRange(12, req.size))

        // Build synthetic binary GetCascadeTrajectoryStepsResponse with 605 steps
        val responseBytes = ArrayList<Byte>()
        for (i in 0 until 605) {
            val stepMsg = ArrayList<Byte>()
            if (i % 2 == 0) {
                // type = 14 (USER_INPUT), status = 3 (DONE), field 19 user_input (query=1)
                stepMsg.addAll(listOf(0x08, 14, 0x20, 3))
                val query = "Prompt #$i".encodeToByteArray()
                val uiMsg = byteArrayOf(0x0A) + ProtobufStepCodec.encodeVarint(query.size.toULong()) + query
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(((19 shl 3) or 2).toULong()).toList())
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(uiMsg.size.toULong()).toList())
                stepMsg.addAll(uiMsg.toList())
            } else {
                // type = 15 (PLANNER_RESPONSE), status = 3 (DONE), field 20 planner (response=1, thinking=3)
                stepMsg.addAll(listOf(0x08, 15, 0x20, 3))
                val resp = "Answer #$i".encodeToByteArray()
                val think = "Thought #$i".encodeToByteArray()
                val prMsg = byteArrayOf(0x0A) + ProtobufStepCodec.encodeVarint(resp.size.toULong()) + resp +
                    byteArrayOf(0x1A) + ProtobufStepCodec.encodeVarint(think.size.toULong()) + think
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(((20 shl 3) or 2).toULong()).toList())
                stepMsg.addAll(ProtobufStepCodec.encodeVarint(prMsg.size.toULong()).toList())
                stepMsg.addAll(prMsg.toList())
            }
            // field 1 (steps), wire type 2
            responseBytes.add(0x0A)
            responseBytes.addAll(ProtobufStepCodec.encodeVarint(stepMsg.size.toULong()).toList())
            responseBytes.addAll(stepMsg)
        }

        val steps = ProtobufStepCodec.decodeStepsResponse(responseBytes.toByteArray(), cascadeId = "cas-large")
        assertEquals(605, steps.size)
        assertEquals(CortexStepType.USER_INPUT, steps[0].type)
        assertEquals("Prompt #0", steps[0].userInput)
        assertEquals(CortexStepType.PLANNER_RESPONSE, steps[603].type)
        assertEquals("Answer #603", steps[603].plannerResponse?.response)
        assertEquals("Thought #603", steps[603].plannerResponse?.thinking)
        assertEquals("MODEL_GOOGLE_GEMINI_4_HYDROGEN", ProtobufStepCodec.modelEnumName(404))
        assertEquals("MODEL_PLACEHOLDER_M42", ProtobufStepCodec.modelEnumName(1042))
    }

    @Test
    fun testSapisidHashAndCloudRelayJspbCodec() {
        // FIPS 180-4 SHA-1 test vector ("abc")
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", SapisidHashGenerator.sha1Hex("abc"))

        val cookie = "SID=sid_val; SAPISID=sapi_123; __Secure-1PAPISID=p1_456; __Secure-3PAPISID=p3_789"
        assertTrue(SapisidHashGenerator.hasRequiredGoogleAuthCookies(cookie))
        val auth = SapisidHashGenerator.computeAuthorizationHeader(
            cookieHeader = cookie,
            origin = "https://antigravity.google.com/r/mac-1",
            timestampSeconds = 1_700_000_000L,
        )
        assertNotNull(auth)
        assertTrue(auth.contains("SAPISIDHASH 1700000000_"))
        assertTrue(auth.contains("SAPISID1PHASH 1700000000_"))
        assertTrue(auth.contains("SAPISID3PHASH 1700000000_"))

        val headers = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = cookie,
            authUser = "2",
            isStreaming = false,
            timestampSeconds = 1_700_000_000L,
        )
        assertEquals("2", headers["X-Goog-AuthUser"])
        assertEquals(null, headers["X-Goog-Api-Key"])
        assertEquals("base64", headers["X-Goog-Encode-Response-If-Executable"])
        assertEquals("https://antigravity.google.com", headers["Origin"])

        val keyedHeaders = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = cookie,
            authUser = "0",
            apiKey = "runtime-relay-key",
            isStreaming = false,
            timestampSeconds = 1_700_000_000L,
        )
        assertEquals("runtime-relay-key", keyedHeaders["X-Goog-Api-Key"])
        assertEquals("mock-wiz-key-123456", SapisidHashGenerator.extractWebApiKey("""{"SNlM0e":"mock-wiz-key-123456"}"""))
        assertTrue(SapisidHashGenerator.isInvalidApiKeyError(400, "API_KEY_INVALID: API key not valid"))
        assertTrue(!SapisidHashGenerator.isInvalidApiKeyError(401, "UNAUTHENTICATED: session expired"))

        // ListInstances decoding with Google XSSI prefix
        val listJson = ")]}'\n" + """[[["uuid-mac-1",["macbook-pro-main","v2.33.0",true],1,[1700000000,0]]],5]"""
        val instances = CloudRelayJspbCodec.decodeListInstancesResponse(listJson.encodeToByteArray())
        assertEquals(1, instances.size)
        assertEquals("uuid-mac-1", instances[0].uuid)
        assertEquals("macbook-pro-main", instances[0].name)
        assertEquals(RelayInstanceStatus.CONNECTED, instances[0].status)
        assertTrue(instances[0].sameHostFamily("macbook-pro-secondary"))

        // ProxyCommand encode + decode + streaming JSPB parser
        val reqBytes = CloudRelayJspbCodec.encodeProxyCommandRequest(
            targetInstanceUuid = "uuid-mac-1",
            rpcPath = "/exa.language_server_pb.LanguageServerService/GetWorkspaceInfos",
            payload = "{}".encodeToByteArray(),
        )
        assertTrue(reqBytes.decodeToString().contains("uuid-mac-1"))

        val innerB64 = """{"workspaces":[]}""".encodeUtf8().base64()
        val proxyResp = """["$innerB64",[["content-type","application/json"]]]""".encodeToByteArray()
        val decoded = CloudRelayJspbCodec.decodeProxyCommandResponse(proxyResp)
        assertEquals("""{"workspaces":[]}""", decoded.payload.decodeToString())
        assertEquals("application/json", decoded.headers["content-type"])

        // Streaming open outer array parser
        val streamParser = CloudRelayJspbStreamParser()
        val streamData = """[[["$innerB64",[["content-type","application/connect+json"]]]],[null,[14,"host offline"]]]""".encodeToByteArray()
        val emitted = streamParser.feed(streamData)
        assertEquals(1, emitted.size)
        assertEquals("""{"workspaces":[]}""", emitted[0].decodeToString())
        assertEquals("Boq status 14: host offline", streamParser.lastErrorTrailer)
    }

    @Test
    fun testInteractionBuilderAndConnectionPowerPolicy() {
        assertTrue(SafeAutoAcceptPolicy.isSafeReadOnlyCommand("git status"))
        assertFalse(SafeAutoAcceptPolicy.isSafeReadOnlyCommand("git status && rm -rf /"))
        assertFalse(SafeAutoAcceptPolicy.isSafeReadOnlyCommand("find . -delete"))

        val runCmdStep = CascadeStep(
            cascadeId = "cas-7",
            stepIndex = 4,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec("vegeta attack -rate=2000", "/repo"),
            ),
        )
        assertFalse(InteractionBuilder.canSafeAutoAccept(runCmdStep, listOf("file:///repo")))
        val bioPayload = InteractionBuilder.buildPayload(runCmdStep, InteractionDecision.AllowWithBiometric)
        assertNotNull(bioPayload)
        assertTrue(bioPayload.runCommand?.confirm == true)
        assertTrue(bioPayload.runCommand?.biometricVerified == true)

        val readPermStep = CascadeStep(
            cascadeId = "cas-7",
            stepIndex = 5,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.FILE_PERMISSION,
                filePermission = FilePermissionInteractionSpec("file:///repo/main.go"),
            ),
        )
        assertTrue(InteractionBuilder.canSafeAutoAccept(readPermStep, listOf("file:///repo")))

        val questionStep = CascadeStep(
            cascadeId = "cas-7",
            stepIndex = 6,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = AskQuestionInteractionSpec("Retention?", listOf("30d", "90d")),
            ),
        )
        val qPayload = InteractionBuilder.buildPayload(
            questionStep,
            InteractionDecision.AnswerQuestion(listOf("90d"), customWriteIn = "SOC2"),
        )
        assertEquals(listOf("90d"), qPayload?.askQuestion?.selectedOptions)
        assertEquals("SOC2", qPayload?.askQuestion?.customResponse)

        // Power policy checks
        assertEquals(30.0, ConnectionPowerPolicy.onlineHeartbeatIntervalSeconds(RemoteConnectionChannel.CLOUD_RELAY, false, false, true))
        assertEquals(60.0, ConnectionPowerPolicy.onlineHeartbeatIntervalSeconds(RemoteConnectionChannel.CLOUD_RELAY, true, false, true))
        assertNull(ConnectionPowerPolicy.idleChatFallbackStepPollIntervalSeconds(isStreamHealthy = true, isLowPowerMode = false))
        assertEquals(15.0, ConnectionPowerPolicy.idleChatFallbackStepPollIntervalSeconds(isStreamHealthy = false, isLowPowerMode = false))
        assertEquals(
            listOf(2.0, 4.0, 8.0, 16.0, 32.0, 60.0),
            (0..5).map { ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = false) },
        )
        assertEquals(
            listOf(4.0, 8.0, 16.0, 32.0, 64.0, 120.0),
            (0..5).map { ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = true) },
        )
        assertFalse(TlsEngineConfig().isStreaming)
        assertTrue(TlsEngineConfig(isStreaming = true).isStreaming)
        assertEquals(
            1,
            ConnectionPowerPolicy.offlineFailureThreshold(
                RemoteConnectionChannel.CLOUD_RELAY,
                AntigravityRpcError.HttpError(503, "No reachable desktop instance"),
            ),
        )
    }

    @Test
    fun testPlatformPortsInMemoryDoubles() = runTest {
        val secrets = InMemorySecretStore()
        val creds = SavedBackendCredentials(
            endpointUrlString = "https://antigravity.google.com/r/mac-1",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            hostname = "MacBook Pro",
        )
        secrets.saveCredentials(creds)
        assertEquals(creds, secrets.loadCredentials())
        secrets.clearCredentials()
        assertNull(secrets.loadCredentials())

        val prefs = InMemoryPreferencesStore()
        prefs.putString("mode", CascadeExecutionMode.PLANNING.name)
        assertEquals("PLANNING", prefs.getString("mode"))
        assertTrue(StaticPowerStateProvider(isLowPowerModeEnabled = true).isLowPowerModeEnabled)
    }

    @Test
    fun testCloudRelaySanitizerPreservesTopLevelMediaAndStepDecoderReadsMedia() {
        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "relay-media-test",
            hostname = "Antigravity Cloud",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/relay-media-test",
            isOnline = true,
        )
        val client = AntigravityKmpRpcClient(host = host, sessionCookie = "SAPISID=test")
        val rawBody = kotlinx.serialization.json.buildJsonObject {
            put("cascadeId", kotlinx.serialization.json.JsonPrimitive("cas-media"))
            put("items", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("text", kotlinx.serialization.json.JsonPrimitive("Check this screenshot"))
                })
            })
            put("media", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("mimeType", kotlinx.serialization.json.JsonPrimitive("image/jpeg"))
                    put("inlineData", kotlinx.serialization.json.JsonPrimitive("iVBORw0KGgo="))
                    put("description", kotlinx.serialization.json.JsonPrimitive("photo-1.jpg"))
                    put("uri", kotlinx.serialization.json.JsonPrimitive("file:///private/var/mobile/photo-1.jpg"))
                })
            })
        }
        val sanitized = client.sanitizeCloudRelayPayload("SendUserCascadeMessage", rawBody)
        val mediaArr = sanitized["media"] as? kotlinx.serialization.json.JsonArray
        assertNotNull(mediaArr)
        assertEquals(1, mediaArr.size)
        val mediaObj = mediaArr[0] as kotlinx.serialization.json.JsonObject
        assertEquals("image/jpeg", (mediaObj["mimeType"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("iVBORw0KGgo=", (mediaObj["inlineData"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("photo-1.jpg", (mediaObj["description"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertNull(mediaObj["uri"], "Device-local file:// URI must not leak to Cloud Relay media entry")

        // Verify JSON step decoder extracts userInput.media labels into attachedMentions & attachedMedia
        val stepJson = kotlinx.serialization.json.buildJsonObject {
            put("stepIndex", kotlinx.serialization.json.JsonPrimitive(0))
            put("type", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_TYPE_USER_INPUT"))
            put("status", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_STATUS_DONE"))
            put("userInput", kotlinx.serialization.json.buildJsonObject {
                put("userResponse", kotlinx.serialization.json.JsonPrimitive("Check this screenshot"))
                put("media", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("mimeType", kotlinx.serialization.json.JsonPrimitive("image/jpeg"))
                        put("inlineData", kotlinx.serialization.json.JsonPrimitive("iVBORw0KGgo="))
                        put("description", kotlinx.serialization.json.JsonPrimitive("photo-1.jpg"))
                    })
                })
            })
        }
        val decoded = JsonStepAndSummaryDecoder.decodeJsonStep(stepJson, "cas-media", 0)
        assertNotNull(decoded)
        assertTrue("photo-1.jpg" in decoded.attachedMentions)
        assertEquals(1, decoded.attachedMedia.size)
        assertEquals("photo-1.jpg", decoded.attachedMedia.first().label)
        assertEquals("image/jpeg", decoded.attachedMedia.first().mimeType)
        assertEquals("iVBORw0KGgo=", decoded.attachedMedia.first().inlineBase64Data)
        assertTrue(decoded.attachedMedia.first().isImage)

        // Verify Protobuf step decoder extracts CortexStepUserInput field 6 media with inline bytes
        fun pbTag(field: Int, wire: Int): ByteArray =
            ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or wire.toULong()))
        fun pbVarint(field: Int, value: ULong): ByteArray =
            pbTag(field, 0) + ProtobufStepCodec.encodeVarint(value)
        fun pbLd(field: Int, payload: ByteArray): ByteArray =
            pbTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val mediaMsg = pbLd(1, "image/png".encodeToByteArray()) +
            pbLd(2, pngBytes) +
            pbLd(4, "proto-shot.png".encodeToByteArray())
        val userInputMsg = pbLd(2, "Inspect proto shot".encodeToByteArray()) +
            pbLd(6, mediaMsg)
        val protoStepBytes = pbVarint(1, 14UL) +
            pbVarint(4, 3UL) +
            pbLd(19, userInputMsg)
        val decodedProto = ProtobufStepCodec.decodeStepsResponse(
            pbLd(1, protoStepBytes),
            cascadeId = "cas-proto-media",
        )
        assertEquals(1, decodedProto.size)
        assertEquals("proto-shot.png", decodedProto.first().attachedMedia.firstOrNull()?.label)
        assertEquals("image/png", decodedProto.first().attachedMedia.firstOrNull()?.mimeType)
        assertEquals("iVBORw0KGgo=", decodedProto.first().attachedMedia.firstOrNull()?.inlineBase64Data)
        assertTrue("proto-shot.png" in decodedProto.first().attachedMentions)

        // Verify preserveLocalMediaAcrossSync retains inline image bytes when remote strips inlineData
        val remoteStripped = decoded.copy(
            attachedMedia = listOf(
                dev.antigravity.shared.model.StepMediaAttachment(
                    id = "remote-0",
                    label = "photo-1.jpg",
                    mimeType = "image/jpeg",
                    inlineBase64Data = null,
                )
            )
        )
        val preserved = dev.antigravity.shared.model.StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous = listOf(decoded),
            incoming = listOf(remoteStripped),
        )
        assertEquals("iVBORw0KGgo=", preserved.first().attachedMedia.first().inlineBase64Data)

        // Verify upstream CortexStepUserInput field 9 Media (`5 = uri`, `6 = thumbnail`, `9 = display_name`)
        val upstreamMediaMsg = pbLd(1, "image/jpeg".encodeToByteArray()) +
            pbLd(3, pbLd(1, "blob-123".encodeToByteArray())) +
            pbLd(5, "file:///Users/dev/brain/uploaded_media.jpg".encodeToByteArray()) +
            pbLd(6, pngBytes) +
            pbLd(9, "model-picker.jpg".encodeToByteArray())
        val upstreamUiMsg = pbLd(2, "Check attachment".encodeToByteArray()) +
            pbLd(9, upstreamMediaMsg)
        val upstreamStepBytes = pbVarint(1, 14UL) +
            pbVarint(4, 3UL) +
            pbLd(19, upstreamUiMsg)
        val decodedUpstream = ProtobufStepCodec.decodeStepsResponse(
            pbLd(1, upstreamStepBytes),
            cascadeId = "cas-upstream-media",
        )
        assertEquals(1, decodedUpstream.size)
        val upstreamMedia = decodedUpstream.first().attachedMedia.firstOrNull()
        assertNotNull(upstreamMedia)
        assertEquals("model-picker.jpg", upstreamMedia.label)
        assertEquals("file:///Users/dev/brain/uploaded_media.jpg", upstreamMedia.uri)
        assertEquals("iVBORw0KGgo=", upstreamMedia.thumbnailBase64Data)

        // Verify ReadFile protobuf codec & GetArtifactSnapshots `artifactAbsoluteUri` parsing
        val encodedReadReq = DirectOnePlatformCodec.encodeReadFileRequest(
            uri = "file:///Users/dev/brain/model_picker_redesign.html",
            conversationId = "cas-html-1",
            userInitiated = true,
            offset = 1024L,
        )
        assertTrue(encodedReadReq.isNotEmpty())
        val htmlBytes = "<html><body><h1>Model Picker</h1></body></html>".encodeToByteArray()
        val encodedReadResp = pbLd(1, htmlBytes) + pbVarint(3, 1UL)
        val decodedReadResp = DirectOnePlatformCodec.decodeReadFileResponse(encodedReadResp)
        assertEquals("<html><body><h1>Model Picker</h1></body></html>", decodedReadResp.content.decodeToString())
        assertTrue(decodedReadResp.truncated)

        val snapJson = kotlinx.serialization.json.buildJsonObject {
            put("artifactSnapshots", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("artifactName", kotlinx.serialization.json.JsonPrimitive("model_picker_redesign.html"))
                    put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/brain/model_picker_redesign.html"))
                    put("content", kotlinx.serialization.json.JsonPrimitive("<html><body>OK</body></html>"))
                })
            })
        }
        val parsedSnaps = V233RpcPayloadCodec.parseArtifactSnapshots(snapJson)
        assertEquals(1, parsedSnaps.size)
        assertEquals("file:///Users/dev/brain/model_picker_redesign.html", parsedSnaps.first().artifactPath)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.GENERATIVE_UI_HTML, parsedSnaps.first().kind)
        assertTrue(dev.antigravity.shared.model.ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/demo.mp4"))
        assertTrue(dev.antigravity.shared.model.ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/spec.pdf"))
        assertEquals("video/mp4", dev.antigravity.shared.model.ResolvedEmbedResource.inferredMimeType("/Users/dev/demo.mp4"))
        assertEquals("application/pdf", dev.antigravity.shared.model.ResolvedEmbedResource.inferredMimeType("/Users/dev/spec.pdf"))
        assertEquals(
            "file:///Users/dev/brain/model_picker_redesign.html",
            dev.antigravity.shared.model.ResolvedEmbedResource.toFileUriIfLocalPath("/Users/dev/brain/model_picker_redesign.html"),
        )
    }

    @Test
    fun testSummaryDecoderTracksHasResolvedTitleAndExtractsNestedTitleCandidates() {
        val unresolvedJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(5))
            put("status", kotlinx.serialization.json.JsonPrimitive("CASCADE_RUN_STATUS_IDLE"))
        }
        val unresolved = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "uuid-old-missing-summary",
            value = unresolvedJson,
        )
        assertNotNull(unresolved)
        assertFalse(unresolved.hasResolvedTitle)
        assertTrue(unresolved.needsTitleHydration)

        val placeholderJson = kotlinx.serialization.json.buildJsonObject {
            put("summary", kotlinx.serialization.json.JsonPrimitive("New Conversation"))
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(3))
        }
        val placeholder = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "uuid-old-placeholder",
            value = placeholderJson,
        )
        assertNotNull(placeholder)
        assertFalse(placeholder.hasResolvedTitle)
        assertTrue(placeholder.needsTitleHydration)

        val nestedPromptJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(4))
            put("firstUserInputStep", kotlinx.serialization.json.buildJsonObject {
                put("step", kotlinx.serialization.json.buildJsonObject {
                    put("userInput", kotlinx.serialization.json.buildJsonObject {
                        put("userResponse", kotlinx.serialization.json.JsonPrimitive("Fix cold start memory spike\nwith caching"))
                    })
                })
            })
        }
        val nestedPrompt = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "uuid-nested-prompt",
            value = nestedPromptJson,
        )
        assertNotNull(nestedPrompt)
        assertTrue(nestedPrompt.hasResolvedTitle)
        assertFalse(nestedPrompt.needsTitleHydration)
        assertEquals("Fix cold start memory spike with caching", nestedPrompt.title)

        val derivedFromSteps = dev.antigravity.shared.model.CascadeSummaryTitleResolver.deriveTitleFromSteps(
            listOf(
                CascadeStep(
                    cascadeId = "uuid-old-missing-summary",
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Audit iOS sidebar preloading",
                ),
            ),
        )
        assertEquals("Audit iOS sidebar preloading", derivedFromSteps)
    }

    @Test
    fun testSummaryDecoderFiltersHiddenInternalConversationsAndMapsCoordinatorTitle() {
        val parentChildJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(12))
            put("parentConversationId", kotlinx.serialization.json.JsonPrimitive("parent-uuid-001"))
        }
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "child-subagent-1",
                value = parentChildJson,
            ),
            "Subagent/child trajectories with parentConversationId must be excluded",
        )

        val battleForkJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(8))
            put("isBattleModeFork", kotlinx.serialization.json.JsonPrimitive(true))
        }
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "battle-fork-1",
                value = battleForkJson,
            ),
            "Battle mode forks must be excluded",
        )

        val hiddenSourceMetaJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(4))
            put("sourceMetadata", kotlinx.serialization.json.buildJsonObject {
                put("hideFromConversationList", kotlinx.serialization.json.JsonPrimitive(true))
            })
        }
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "hidden-system-1",
                value = hiddenSourceMetaJson,
            ),
            "Summaries with sourceMetadata.hideFromConversationList=true must be excluded",
        )

        val sideQuestionJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(2))
            put("source", kotlinx.serialization.json.JsonPrimitive("CASCADE_SOURCE_SIDE_QUESTION"))
        }
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "side-question-1",
                value = sideQuestionJson,
            ),
            "SIDE_QUESTION conversations must be excluded",
        )

        val commitGenJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(2))
            put("sourceMetadata", kotlinx.serialization.json.buildJsonObject {
                put("conversationSource", kotlinx.serialization.json.JsonPrimitive("COMMIT_MESSAGE_GENERATION"))
            })
        }
        assertNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "commit-gen-1",
                value = commitGenJson,
            ),
            "COMMIT_MESSAGE_GENERATION conversations must be excluded",
        )

        val coordinatorJson = kotlinx.serialization.json.buildJsonObject {
            put("stepCount", kotlinx.serialization.json.JsonPrimitive(5))
            put("annotations", kotlinx.serialization.json.buildJsonObject {
                put("coordinator", kotlinx.serialization.json.JsonPrimitive(true))
            })
        }
        val coordinatorSummary = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "coordinator-1",
            value = coordinatorJson,
        )
        assertNotNull(coordinatorSummary)
        assertEquals("Coordinator", coordinatorSummary.title)
        assertTrue(coordinatorSummary.hasResolvedTitle)
    }

    @Test
    fun testPermissionPresetToolConfigEncodesAutoDistinctly() {
        val autoCfg = AntigravityKmpRpcClient.buildToolConfigForPermissionPreset(
            dev.antigravity.shared.model.AgentPermissionPreset.AUTO,
        )
        val autoRunCmd = autoCfg["runCommand"] as? kotlinx.serialization.json.JsonObject
        val autoCmdCfg = autoRunCmd?.get("autoCommandConfig") as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "CASCADE_COMMANDS_AUTO_EXECUTION_AUTO",
            (autoCmdCfg?.get("autoExecutionPolicy") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )
        val autoNotify = autoCfg["notifyUser"] as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "ARTIFACT_REVIEW_MODE_AUTO",
            (autoNotify?.get("artifactReviewMode") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )

        val defaultCfg = AntigravityKmpRpcClient.buildToolConfigForPermissionPreset(
            dev.antigravity.shared.model.AgentPermissionPreset.DEFAULT_POLICY,
        )
        assertNull(defaultCfg["runCommand"])
        val defaultNotify = defaultCfg["notifyUser"] as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "ARTIFACT_REVIEW_MODE_AUTO",
            (defaultNotify?.get("artifactReviewMode") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )

        val reviewCfg = AntigravityKmpRpcClient.buildToolConfigForPermissionPreset(
            dev.antigravity.shared.model.AgentPermissionPreset.REQUEST_REVIEW,
        )
        val reviewCmdCfg = (reviewCfg["runCommand"] as? kotlinx.serialization.json.JsonObject)
            ?.get("autoCommandConfig") as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "CASCADE_COMMANDS_AUTO_EXECUTION_OFF",
            (reviewCmdCfg?.get("autoExecutionPolicy") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )

        val turboCfg = AntigravityKmpRpcClient.buildToolConfigForPermissionPreset(
            dev.antigravity.shared.model.AgentPermissionPreset.TURBO,
        )
        val turboCmdCfg = (turboCfg["runCommand"] as? kotlinx.serialization.json.JsonObject)
            ?.get("autoCommandConfig") as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "CASCADE_COMMANDS_AUTO_EXECUTION_EAGER",
            (turboCmdCfg?.get("autoExecutionPolicy") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )
    }

    @Test
    fun testPermissionSettingsProtoDecodingAndJetboxWriteStatePayloads() {
        // 1. AgentPermissionPreset protojson int + prefixed/unprefixed string decoding
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.DEFAULT_POLICY,
            dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawInt = 1),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.REQUEST_REVIEW,
            dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawString = "AGENT_PERMISSION_PRESET_REQUEST_REVIEW"),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.TURBO,
            dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawString = "PERMISSION_PRESET_TURBO"),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.AUTO,
            dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawInt = 6),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.AUTO,
            dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawString = "AGENT_PERMISSION_PRESET_VETTED"),
        )
        assertNull(dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawInt = 0))
        assertNull(dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawString = "AGENT_PERMISSION_PRESET_UNSPECIFIED"))
        assertNull(dev.antigravity.shared.model.AgentPermissionPreset.fromProtoValue(rawInt = 5))

        // 2. JetboxReadUserConfig / JetboxSubscribeToState decoding (explicit permissionPreset + autoExecutionPolicy fallback)
        val explicitAutoJson = Json.parseToJsonElement(
            """{"userConfig":{"userSettings":{"permissionPreset":"AGENT_PERMISSION_PRESET_AUTO","autoExecutionPolicy":1}}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.AUTO,
            JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(explicitAutoJson),
        )
        val fallbackReviewJson = Json.parseToJsonElement(
            """{"userConfig":{"userSettings":{"enableTerminalSandbox":false,"autoExecutionPolicy":"CASCADE_COMMANDS_AUTO_EXECUTION_OFF"}}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.REQUEST_REVIEW,
            JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(fallbackReviewJson),
        )
        val fallbackDefaultJson = Json.parseToJsonElement(
            """{"userConfig":{"userSettings":{"enableTerminalSandbox":true,"autoExecutionPolicy":4}}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.DEFAULT_POLICY,
            JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(fallbackDefaultJson),
        )
        val fallbackTurboJson = Json.parseToJsonElement(
            """{"state":{"userConfig":{"userSettings":{"autoExecutionPolicy":"CASCADE_COMMANDS_AUTO_EXECUTION_EAGER"}}}}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.TURBO,
            JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(fallbackTurboJson),
        )

        // 3. GetPermissionSettings (Remote) decoding (mirrors Antigravity Web Dec)
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.REQUEST_REVIEW,
            JsonStepAndSummaryDecoder.decodeRemotePermissionPresetFromSettings(
                Json.parseToJsonElement("""{"globalPreset":2}""") as kotlinx.serialization.json.JsonObject,
            ),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.DEFAULT_POLICY,
            JsonStepAndSummaryDecoder.decodeRemotePermissionPresetFromSettings(
                Json.parseToJsonElement("""{"globalPreset":"AGENT_PERMISSION_PRESET_AUTO"}""") as kotlinx.serialization.json.JsonObject,
            ),
        )
        assertEquals(
            dev.antigravity.shared.model.AgentPermissionPreset.TURBO,
            JsonStepAndSummaryDecoder.decodeRemotePermissionPresetFromSettings(
                Json.parseToJsonElement("""{}""") as kotlinx.serialization.json.JsonObject,
            ),
        )

        // 4. JetboxWriteState sequential single-field payloads match Antigravity Web WN[preset].prefValues
        val autoPayloads = AntigravityKmpRpcClient.buildJetboxUserSettingsPayloads(
            dev.antigravity.shared.model.AgentPermissionPreset.AUTO,
        )
        assertEquals(
            listOf("enableTerminalSandbox", "autoExecutionPolicy", "nonWorkspaceFileAccessPolicy", "permissionPreset"),
            autoPayloads.map { it.first },
        )
        val autoPresetNode = ((autoPayloads[3].second["userConfig"] as kotlinx.serialization.json.JsonObject)["userSettings"] as kotlinx.serialization.json.JsonObject)["permissionPreset"] as kotlinx.serialization.json.JsonPrimitive
        assertEquals("6", autoPresetNode.content)
        val defaultPayloads = AntigravityKmpRpcClient.buildJetboxUserSettingsPayloads(
            dev.antigravity.shared.model.AgentPermissionPreset.DEFAULT_POLICY,
        )
        val defaultExecNode = ((defaultPayloads[1].second["userConfig"] as kotlinx.serialization.json.JsonObject)["userSettings"] as kotlinx.serialization.json.JsonObject)["autoExecutionPolicy"] as kotlinx.serialization.json.JsonPrimitive
        assertEquals("4", defaultExecNode.content)

        // 5. CascadeSummary decodes annotations.permissionPreset
        val summaryJson = Json.parseToJsonElement(
            """{"summary":"Synced Perms Chat","stepCount":3,"status":"CASCADE_RUN_STATUS_IDLE","annotations":{"pinned":true,"permissionPreset":2}}""",
        ) as kotlinx.serialization.json.JsonObject
        val decodedSummary = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "cid-perm-1",
            value = summaryJson,
        )
        assertEquals(dev.antigravity.shared.model.AgentPermissionPreset.REQUEST_REVIEW, decodedSummary?.permissionPreset)
    }

    @Test
    fun testUpstreamField133NestedSubmessageDecodesCleanBrowserStepWithoutMcpWireCorruption() {
        fun protoTag(field: Int, wire: Int): ByteArray =
            ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or wire.toULong()))

        fun encodeString(field: Int, value: String): ByteArray {
            val payload = value.encodeToByteArray()
            return protoTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload
        }

        fun encodeMsg(field: Int, payload: ByteArray): ByteArray =
            protoTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

        fun encodeVarint(field: Int, value: Int): ByteArray =
            protoTag(field, 0) + ProtobufStepCodec.encodeVarint(value.toULong())

        // Exact upstream field 133 binary wire layout observed on iPhone screenshot:
        // field 133 -> field 2 (nested submessage) -> { field 1: { 1: "execute_url", 2: "github.com" }, 5: "execute_url", 6: "github.com" }
        val permKey = encodeString(1, "execute_url") + encodeString(2, "github.com")
        val field2Submessage = encodeMsg(1, permKey) +
            encodeString(5, "execute_url") +
            encodeString(6, "github.com")
        val field133Payload = encodeVarint(1, 1) + encodeMsg(2, field2Submessage)

        val browserStepBytes = encodeVarint(1, 120) +
            encodeVarint(4, 3) + // DONE
            encodeMsg(133, field133Payload)

        // Non-browser upstream field 133 submessage must also never fabricate fake `mcp · ... {}`
        val nonBrowserInner = encodeString(1, "write_file") + encodeString(2, "/etc/hosts")
        val nonBrowserStepBytes = encodeVarint(1, 133) +
            encodeVarint(4, 3) +
            encodeMsg(133, encodeMsg(2, nonBrowserInner))

        // Valid synthetic v2.33 MCP tool call on field 133 still decodes as MCP_TOOL_CALL
        val validMcpPayload = encodeString(1, "github") +
            encodeString(2, "create_pull_request") +
            encodeString(3, """{"title":"fix"}""") +
            encodeString(5, "GitHub")
        val validMcpStepBytes = encodeVarint(4, 3) + encodeMsg(133, validMcpPayload)

        // Upstream field 130 nested submessage without string subagentId+role must not fabricate fake SubagentPayload
        val nonSubagent130Bytes = encodeVarint(1, 130) +
            encodeVarint(4, 3) +
            encodeMsg(130, encodeMsg(2, encodeString(1, "audit_check")))

        val response = encodeMsg(1, browserStepBytes) +
            encodeMsg(1, nonBrowserStepBytes) +
            encodeMsg(1, validMcpStepBytes) +
            encodeMsg(1, nonSubagent130Bytes)

        val decoded = ProtobufStepCodec.decodeStepsResponse(response, cascadeId = "cas-field133")
        assertEquals(4, decoded.size)

        // Step 0: Browser execute_url step decoded cleanly — never misclassified as MCP with raw wire bytes
        assertEquals(CortexStepType.BROWSER_SUBAGENT, decoded[0].type)
        assertNull(decoded[0].mcpToolCall)
        assertEquals("execute_url · github.com", decoded[0].plannerResponse?.response)
        assertFalse(decoded[0].plannerResponse?.response.orEmpty().contains("*execute_url2"))

        // Step 1: Non-browser field 133 falls back cleanly without fake MCP card
        assertEquals(CortexStepType.UNSPECIFIED, decoded[1].type)
        assertNull(decoded[1].mcpToolCall)
        assertEquals("STEP_TYPE_133", decoded[1].rawTypeName)
        assertEquals("write_file · /etc/hosts", decoded[1].fallbackSummary)

        // Step 2: Genuine v2.33 MCP tool call keeps working
        assertEquals(CortexStepType.MCP_TOOL_CALL, decoded[2].type)
        assertEquals("github", decoded[2].mcpToolCall?.serverName)
        assertEquals("create_pull_request", decoded[2].mcpToolCall?.toolName)
        assertEquals("GitHub", decoded[2].mcpToolCall?.pluginName)

        // Step 3: Non-subagent field 130 does not fabricate a synthetic SubagentPayload
        assertEquals(CortexStepType.UNSPECIFIED, decoded[3].type)
        assertNull(decoded[3].subagent)
        assertEquals("audit_check", decoded[3].fallbackSummary)

        // Legacy disk-cached corrupted MCP step self-heals immediately via sanitizingLegacyCorruptedMcpStep + buildDisplayItems
        val legacyCorrupted = CascadeStep(
            cascadeId = "cas-field133",
            stepIndex = 9,
            type = CortexStepType.MCP_TOOL_CALL,
            status = CortexStepStatus.DONE,
            mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                serverName = "mcp",
                toolName = field2Submessage.decodeToString(),
                argumentsPreview = "{}",
            ),
        )
        val healed = legacyCorrupted.sanitizingLegacyCorruptedMcpStep()
        assertEquals(CortexStepType.BROWSER_SUBAGENT, healed.type)
        assertNull(healed.mcpToolCall)
        assertEquals("execute_url · github.com", healed.plannerResponse?.response)

        val displayItems = dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(listOf(legacyCorrupted))
        assertEquals(1, displayItems.size)
        val single = displayItems.first() as dev.antigravity.shared.model.CascadeDisplayItem.Single
        assertEquals(CortexStepType.BROWSER_SUBAGENT, single.step.type)
        assertEquals("execute_url · github.com", single.step.plannerResponse?.response)

        // JSON decoder parity for browserSubagent & executeUrl steps
        val executeUrlJson = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_TYPE_EXECUTE_URL"))
            put("status", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_STATUS_DONE"))
            put("executeUrl", kotlinx.serialization.json.buildJsonObject {
                put("domain", kotlinx.serialization.json.JsonPrimitive("github.com"))
            })
        }
        val decodedJson = JsonStepAndSummaryDecoder.decodeJsonStep(executeUrlJson, "cas-field133", 10)
        assertNotNull(decodedJson)
        assertEquals(CortexStepType.BROWSER_SUBAGENT, decodedJson.type)
        assertEquals("execute_url · github.com", decodedJson.plannerResponse?.response)

        // Legacy disk-cached synthetic placeholder `mcp · call {}` step is stripped and hidden from chat display
        val legacyPlaceholderMcp = CascadeStep(
            cascadeId = "cas-field133",
            stepIndex = 11,
            type = CortexStepType.MCP_TOOL_CALL,
            status = CortexStepStatus.DONE,
            mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                serverName = "mcp",
                toolName = "call",
                argumentsPreview = "{}",
            ),
        )
        val healedPlaceholder = legacyPlaceholderMcp.sanitizingLegacyCorruptedMcpStep()
        assertEquals(CortexStepType.UNSPECIFIED, healedPlaceholder.type)
        assertNull(healedPlaceholder.mcpToolCall)
        assertFalse(healedPlaceholder.hasRenderableChatContent)
        assertTrue(dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(listOf(legacyPlaceholderMcp)).isEmpty())

        // Empty JSON `mcp: {}` wrapper must not fabricate a synthetic `mcp · tool {}` card
        val emptyMcpJson = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_TYPE_MCP_TOOL_CALL"))
            put("status", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_STATUS_DONE"))
            put("mcp", kotlinx.serialization.json.buildJsonObject {})
        }
        val decodedEmptyMcp = JsonStepAndSummaryDecoder.decodeJsonStep(emptyMcpJson, "cas-field133", 12)
        assertNotNull(decodedEmptyMcp)
        assertNull(decodedEmptyMcp.mcpToolCall)
        assertFalse(decodedEmptyMcp.hasRenderableChatContent)
    }

    @Test
    fun testComposerMentionJsonAndProtobufRoundTripAndSearchWorkspaceFilesCompat() = runTest {
        // 1. JSON step decoder extracts file, folder, rule/conversation/plugin mention, and codeQuote chips
        val stepJson = kotlinx.serialization.json.buildJsonObject {
            put("stepIndex", kotlinx.serialization.json.JsonPrimitive(0))
            put("type", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_TYPE_USER_INPUT"))
            put("status", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_STATUS_DONE"))
            put("userInput", kotlinx.serialization.json.buildJsonObject {
                put("userResponse", kotlinx.serialization.json.JsonPrimitive("/plan /grill-me Audit auth"))
                put("items", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("text", kotlinx.serialization.json.JsonPrimitive("/plan /grill-me Audit auth"))
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("item", kotlinx.serialization.json.buildJsonObject {
                            put("file", kotlinx.serialization.json.buildJsonObject {
                                put("absoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/app/README.md"))
                                put("label", kotlinx.serialization.json.JsonPrimitive("@README.md"))
                            })
                        })
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("item", kotlinx.serialization.json.buildJsonObject {
                            put("mention", kotlinx.serialization.json.buildJsonObject {
                                put("kind", kotlinx.serialization.json.JsonPrimitive("rule_mention"))
                                put("targetUri", kotlinx.serialization.json.JsonPrimitive("rule://workspace/AGENTS.md"))
                                put("label", kotlinx.serialization.json.JsonPrimitive("@rule:AGENTS.md"))
                            })
                        })
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("item", kotlinx.serialization.json.buildJsonObject {
                            put("mention", kotlinx.serialization.json.buildJsonObject {
                                put("kind", kotlinx.serialization.json.JsonPrimitive("conversation_mention"))
                                put("targetUri", kotlinx.serialization.json.JsonPrimitive("cas-prev-1"))
                                put("label", kotlinx.serialization.json.JsonPrimitive("@Auth Refactor"))
                            })
                        })
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("item", kotlinx.serialization.json.buildJsonObject {
                            put("mention", kotlinx.serialization.json.buildJsonObject {
                                put("kind", kotlinx.serialization.json.JsonPrimitive("plugin_mention"))
                                put("targetUri", kotlinx.serialization.json.JsonPrimitive("plugin://github"))
                                put("label", kotlinx.serialization.json.JsonPrimitive("@GitHub"))
                            })
                        })
                    })
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("item", kotlinx.serialization.json.buildJsonObject {
                            put("codeQuote", kotlinx.serialization.json.buildJsonObject {
                                put("uri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/app/auth.go#L12"))
                                put("label", kotlinx.serialization.json.JsonPrimitive("auth.go:12"))
                            })
                        })
                    })
                })
            })
        }
        val decodedJson = JsonStepAndSummaryDecoder.decodeJsonStep(stepJson, "cas-mention-rt", 0)
        assertNotNull(decodedJson)
        assertEquals("/plan /grill-me Audit auth", decodedJson.userInput)
        assertTrue("@README.md" in decodedJson.attachedMentions)
        assertTrue("@rule:AGENTS.md" in decodedJson.attachedMentions)
        assertTrue("@Auth Refactor" in decodedJson.attachedMentions)
        assertTrue("@GitHub" in decodedJson.attachedMentions)
        assertTrue("auth.go:12" in decodedJson.attachedMentions)

        // 2. DirectOnePlatformCodec encodes file, folder, conversation, and typed rule/plugin mentions,
        //    and ProtobufStepCodec decodes file (field 5), folder (field 2), diff quote (field 10), and conversation (field 23).
        val chips = listOf(
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "m-file",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@README.md",
                targetUri = "file:///Users/dev/app/README.md",
            ),
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "m-dir",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FOLDER,
                label = "@src/",
                targetUri = "file:///Users/dev/app/src/",
            ),
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "m-conv",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.CONVERSATION_MENTION,
                label = "@Auth Refactor",
                targetUri = "cas-prev-1",
            ),
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "m-rule",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.RULE_MENTION,
                label = "@rule:AGENTS.md",
                targetUri = "rule://workspace/AGENTS.md",
            ),
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "m-quote",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.DIFF_QUOTE,
                label = "auth.go:12",
                targetUri = "auth.go:12",
            ),
        )
        val cloudReqBytes = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-cloud-1",
            messageText = "/plan Review cloud context",
            attachments = chips,
        )
        val cloudReqText = cloudReqBytes.decodeToString()
        assertTrue("[Attached rule: @rule:AGENTS.md]" in cloudReqText)
        assertFalse("rule://workspace/AGENTS.md" in cloudReqText, "Rule mention must not be encoded as a file URI on Cloud")

        fun protoBytes(fieldNum: Int, payload: ByteArray): ByteArray {
            val tag = (fieldNum shl 3) or 2
            val lenBytes = mutableListOf<Byte>()
            var n = payload.size
            while (n >= 0x80) {
                lenBytes.add(((n and 0x7F) or 0x80).toByte())
                n = n ushr 7
            }
            lenBytes.add(n.toByte())
            return byteArrayOf(tag.toByte()) + lenBytes.toByteArray() + payload
        }
        fun protoTagVarint(fieldNum: Int, v: Int): ByteArray =
            byteArrayOf(((fieldNum shl 3) or 0).toByte(), v.toByte())
        fun protoField(fieldNum: Int, payload: ByteArray): ByteArray {
            val header = mutableListOf<Byte>()
            var tag = (fieldNum shl 3) or 2
            while (tag >= 0x80) {
                header.add(((tag and 0x7F) or 0x80).toByte())
                tag = tag ushr 7
            }
            header.add(tag.toByte())
            var n = payload.size
            while (n >= 0x80) {
                header.add(((n and 0x7F) or 0x80).toByte())
                n = n ushr 7
            }
            header.add(n.toByte())
            return header.toByteArray() + payload
        }
        val fileScopeItem = protoField(2, protoField(1, protoField(5, "file:///Users/dev/app/README.md".encodeToByteArray())))
        val dirScopeItem = protoField(2, protoField(2, protoField(5, "file:///Users/dev/app/src/".encodeToByteArray())))
        val quoteScopeItem = protoField(2, protoField(10, protoField(1, "auth.go:12".encodeToByteArray())))
        val convScopeItem = protoField(
            2,
            protoField(
                23,
                protoField(1, "cas-prev-1".encodeToByteArray()) + protoField(2, "@Auth Refactor".encodeToByteArray()),
            ),
        )
        val userInputMsg = protoField(2, "/plan Review cloud context".encodeToByteArray()) +
            protoField(3, fileScopeItem) +
            protoField(3, dirScopeItem) +
            protoField(3, quoteScopeItem) +
            protoField(3, convScopeItem)
        val stepMsg = protoTagVarint(1, 14) + protoTagVarint(4, 3) + protoField(19, userInputMsg)
        val stepsResp = protoBytes(1, stepMsg)
        val decodedProtoSteps = ProtobufStepCodec.decodeStepsResponse(stepsResp, cascadeId = "cas-cloud-1")
        assertEquals(1, decodedProtoSteps.size)
        val protoMentions = decodedProtoSteps.first().attachedMentions
        assertTrue("@README.md" in protoMentions, "Expected @README.md in $protoMentions")
        assertTrue("@src/" in protoMentions, "Expected @src/ in $protoMentions")
        assertTrue("auth.go:12" in protoMentions, "Expected auth.go:12 in $protoMentions")
        assertTrue("@Auth Refactor" in protoMentions, "Expected @Auth Refactor in $protoMentions")

        // 3. AntigravityKmpRpcClient.searchWorkspaceFiles: live success + Cloud skip + 404/UNIMPLEMENTED negative cache
        var searchHitCount = 0
        var returnUnimplemented = false
        val mockEngine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/SearchFiles")) {
                return@MockEngine respond(
                    content = """{"code":"unimplemented","message":"Method SearchFiles is not implemented"}""",
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            if (request.url.encodedPath.endsWith("/SearchWorkspaceFiles")) {
                searchHitCount += 1
                if (returnUnimplemented) {
                    return@MockEngine respond(
                        content = """{"code":"unimplemented","message":"Method SearchWorkspaceFiles is not implemented"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                return@MockEngine respond(
                    content = """{"recentFiles":[{"path":"README.md","displayName":"README.md","uri":"file:///Users/dev/app/README.md","isRecent":true}],"files":[{"path":"src/","displayName":"src/","uri":"file:///Users/dev/app/src/","isDirectory":true}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            respond("{}", HttpStatusCode.OK)
        }
        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-mention-e2e",
            hostname = "Dev-Mac",
            endpointUrl = "http://127.0.0.1:8787",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(mockEngine),
        )
        // Cloud workspace short-circuits with 0 RPC calls
        val cloudRes = client.searchWorkspaceFiles(query = "read", workspaceUri = "cloud://demo/repo")
        assertTrue(cloudRes.files.isEmpty())
        assertEquals(0, searchHitCount)

        // Local workspace fetches recentFiles + folders
        val localRes = client.searchWorkspaceFiles(query = "", workspaceUri = "file:///Users/dev/app")
        assertFalse(localRes.isHostUnsupported)
        assertEquals(2, localRes.files.size)
        assertTrue(localRes.files.any { it.displayName == "README.md" && it.isRecent })
        assertTrue(localRes.files.any { it.displayName == "src/" && it.isDirectory })
        assertEquals(1, searchHitCount)

        // Legacy host returning 404/UNIMPLEMENTED returns explicit unsupported banner & negative-caches subsequent calls
        returnUnimplemented = true
        val unsupportedFirst = client.searchWorkspaceFiles(query = "auth", workspaceUri = "file:///Users/dev/app")
        assertTrue(unsupportedFirst.isHostUnsupported)
        assertNotNull(unsupportedFirst.unsupportedMessage)
        val callsAfterUnsupported = searchHitCount
        val unsupportedCached = client.searchWorkspaceFiles(query = "auth2", workspaceUri = "file:///Users/dev/app")
        assertTrue(unsupportedCached.isHostUnsupported)
        assertEquals(callsAfterUnsupported, searchHitCount, "Negative-cached SearchWorkspaceFiles must not re-hit unsupported host")
        client.close()
    }

    @Test
    fun testProtobufCodeActionDeepUriDiffDecodingAndTargetedJsonRepair() = runTest {
        fun pbVarint(v: Long): ByteArray {
            val out = mutableListOf<Byte>()
            var n = v.toULong()
            while (n >= 0x80UL) {
                out.add(((n and 0x7FUL) or 0x80UL).toByte())
                n = n shr 7
            }
            out.add(n.toByte())
            return out.toByteArray()
        }
        fun pbLd(field: Int, bytes: ByteArray): ByteArray =
            pbVarint(((field shl 3) or 2).toLong()) + pbVarint(bytes.size.toLong()) + bytes
        fun pbStr(field: Int, text: String): ByteArray = pbLd(field, text.encodeToByteArray())
        fun pbVar(field: Int, value: Long): ByteArray =
            pbVarint((field shl 3).toLong()) + pbVarint(value)

        // 1. Nested 4-level CortexStepCodeAction (`actionSpec -> editFile -> path -> absoluteUri`) + unified diff
        val pathMsg = pbStr(1, "file:///Users/dev/workspace/PocketAntigravity/apps/ios/App/Router.swift")
        val editFileMsg = pbLd(1, pathMsg)
        val actionSpecMsg = pbLd(3, editFileMsg)
        val diffStr = "@@ -10,2 +10,3 @@ func route()\n-    let old = 1\n+    let next = 2\n+    log(next)"
        val actionResultMsg = pbLd(1, pbLd(2, pbStr(1, diffStr)))
        val codeActionMsg = pbLd(1, actionSpecMsg) + pbLd(2, actionResultMsg)
        val nestedStep = pbVar(1, 5) + pbVar(4, 3) + pbLd(10, codeActionMsg)

        // 2. Opaque CODE_ACTION without URI/diff (must produce empty URI, NEVER "workspace/file" or "Modified file")
        val opaqueCodeAction = pbVar(1, 5) + pbVar(4, 3) + pbLd(10, pbVar(3, 1))

        // 3. Unknown future step carrying field 23 with non-file text (must NOT be misclassified as CODE_ACTION)
        val nonFileField23 = pbVar(1, 149) + pbVar(4, 3) + pbLd(23, pbStr(1, "telemetry ping"))

        val protoResp = pbLd(1, nestedStep) + pbLd(1, opaqueCodeAction) + pbLd(1, nonFileField23)
        val decoded = ProtobufStepCodec.decodeStepsResponse(protoResp, cascadeId = "cas-ca-proto")
        assertEquals(3, decoded.size)

        val ca0 = assertNotNull(decoded[0].codeAction)
        assertEquals(CortexStepType.CODE_ACTION, decoded[0].type)
        assertEquals("file:///Users/dev/workspace/PocketAntigravity/apps/ios/App/Router.swift", ca0.targetFileUri)
        assertEquals("Router.swift", ca0.fileName)
        assertEquals(2, ca0.additions)
        assertEquals(1, ca0.deletions)
        assertEquals(4, ca0.diffPreviewLines.size)

        val ca1 = assertNotNull(decoded[1].codeAction)
        assertEquals(CortexStepType.CODE_ACTION, decoded[1].type)
        assertFalse(ca1.hasResolvedFilePath, "Opaque codeAction must never synthesize workspace/file")
        assertEquals("", ca1.targetFileUri)
        assertEquals("", ca1.description)

        assertEquals(CortexStepType.UNSPECIFIED, decoded[2].type)
        assertNull(decoded[2].codeAction)

        // 4. fetchTrajectoryStepsProtobuf repairs opaque tail CODE_ACTION via targeted JSON probe & fetchSingleStepDetailJson works on demand
        var jsonCalls = 0
        val repairedJsonBody = """
            {
              "steps": [
                {
                  "stepIndex": 1,
                  "type": "CORTEX_STEP_TYPE_CODE_ACTION",
                  "status": "CORTEX_STEP_STATUS_DONE",
                  "codeAction": {
                    "targetFileUri": "file:///Users/dev/workspace/PocketAntigravity/apps/android/Main.kt",
                    "description": "Wire navigation state",
                    "actionResult": {
                      "edit": {
                        "diff": {
                          "unifiedDiff": {
                            "lines": [
                              {"text": "@@ -4,1 +4,2 @@", "type": "UNIFIED_DIFF_LINE_TYPE_HUNK_HEADER"},
                              {"text": "val a = 1", "type": "UNIFIED_DIFF_LINE_TYPE_DELETE"},
                              {"text": "val a = 2", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"},
                              {"text": "val b = 3", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"}
                            ]
                          }
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val repairProtoResp = pbLd(1, nestedStep) + pbLd(1, opaqueCodeAction)
        val mockEngine = MockEngine { req ->
            val ct = req.headers[HttpHeaders.ContentType] ?: req.body.contentType?.toString().orEmpty()
            if (ct.contains("application/proto")) {
                respond(
                    content = repairProtoResp,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                jsonCalls += 1
                respond(
                    content = repairedJsonBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "ca-repair-host",
            hostname = "Repair Mac",
            endpointUrl = "http://127.0.0.1:18791",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(mockEngine),
        )
        val repairedSteps = client.fetchTrajectoryStepsProtobuf(cascadeId = "cas-ca-repair", startIndex = 0, endIndex = 2)
        assertEquals(2, repairedSteps.size)
        assertEquals(1, jsonCalls)
        val repairedCa1 = assertNotNull(repairedSteps[1].codeAction)
        assertEquals("file:///Users/dev/workspace/PocketAntigravity/apps/android/Main.kt", repairedCa1.targetFileUri)
        assertEquals("Main.kt", repairedCa1.fileName)
        assertEquals("Wire navigation state", repairedCa1.description)
        assertEquals(2, repairedCa1.additions)
        assertEquals(1, repairedCa1.deletions)
        assertEquals(4, repairedCa1.diffPreviewLines.size)

        // Cached on-demand single-step fetch reuses repairedStepCache without another RPC
        val cachedSingle = client.fetchSingleStepDetailJson(cascadeId = "cas-ca-repair", stepIndex = 1)
        assertEquals("Main.kt", cachedSingle?.codeAction?.fileName)
        assertEquals(1, jsonCalls)
        client.close()
    }

    @Test
    fun testUpstream238ApprovalSyncWireFormatAndProtobufDecode() = runTest {
        fun pbVarint(v: Long): ByteArray = ProtobufStepCodec.encodeVarint(v.toULong())
        fun pbLd(field: Int, bytes: ByteArray): ByteArray =
            pbVarint(((field shl 3) or 2).toLong()) + pbVarint(bytes.size.toLong()) + bytes
        fun pbStr(field: Int, text: String): ByteArray = pbLd(field, text.encodeToByteArray())
        fun pbVar(field: Int, value: Long): ByteArray =
            pbVarint((field shl 3).toLong()) + pbVarint(value)

        // 1. Upstream 2.38.0 binary PermissionInteractionSpec (1: PermissionResource{1:action, 2:target})
        //    + CortexStepMetadata field 20 SourceTrajectoryStepInfo {1: trajectory_id, 2: step_index}
        val resourceMsg = pbStr(1, "unsandboxed") + pbStr(2, "git status -sb")
        val permSpec = pbLd(1, resourceMsg) +
            pbStr(2, "git *") +
            pbVar(3, 1) +
            pbStr(4, "Needs git index lock access") +
            pbStr(5, "Run unsandboxed command") +
            pbStr(7, "zsh")
        val srcInfo = pbStr(1, "traj-real-99") + pbVar(2, 42)
        val permStep = pbVar(1, 21) + pbVar(4, 9) + pbLd(5, pbLd(20, srcInfo)) + pbLd(56, pbLd(21, permSpec))

        // 2. Empty CascadeRunCommandInteractionSpec (field 3 = {}) reconciled with CortexStepRunCommand (field 28)
        val rcPayload = pbStr(2, "/Users/dev/sample-svc") + pbStr(23, "gradle test") + pbStr(25, "gradle test")
        val rcStep = pbVar(1, 21) + pbVar(4, 9) + pbLd(56, pbLd(3, ByteArray(0))) + pbLd(28, rcPayload)

        val decoded = ProtobufStepCodec.decodeStepsResponse(pbLd(1, permStep) + pbLd(1, rcStep), cascadeId = "cas-238-kmp")
        assertEquals(2, decoded.size)
        assertEquals("traj-real-99", decoded[0].sourceTrajectoryId)
        assertEquals(42, decoded[0].sourceStepIndex)
        assertEquals("unsandboxed", decoded[0].requestedInteraction?.permission?.action)
        assertEquals("git status -sb", decoded[0].requestedInteraction?.permission?.target)
        assertEquals("Run unsandboxed command", decoded[0].requestedInteraction?.permission?.actionDescription)
        assertEquals("zsh", decoded[0].requestedInteraction?.permission?.shellName)
        assertEquals("gradle test", decoded[1].requestedInteraction?.runCommand?.proposedCommandLine)
        assertNotEquals("/workspace", decoded[1].requestedInteraction?.runCommand?.proposedCommandLine)

        // 3. InteractionBuilder resolves real trajectoryId + stepIndex + PERMISSION_SCOPE_GLOBAL
        val permPayload = assertNotNull(
            InteractionBuilder.buildPayload(
                step = decoded[0],
                decision = InteractionDecision.AlwaysAllow,
                summaryTrajectoryId = "traj-sum-88",
            ),
        )
        assertEquals("cas-238-kmp", permPayload.cascadeId)
        assertEquals("traj-real-99", permPayload.effectiveTrajectoryId)
        assertEquals(42, permPayload.stepIndex)
        assertEquals("PERMISSION_SCOPE_GLOBAL", permPayload.permission?.scope)

        val rcPayloadBuilt = assertNotNull(
            InteractionBuilder.buildPayload(
                step = decoded[1],
                decision = InteractionDecision.AllowOnce,
                summaryTrajectoryId = "traj-sum-88",
            ),
        )
        assertEquals("traj-sum-88", rcPayloadBuilt.effectiveTrajectoryId)
        assertEquals("gradle test", rcPayloadBuilt.runCommand?.submittedCommandLine)

        // 4. handleCascadeUserInteraction sends top-level cascadeId, persistGrants (never turnGrants),
        //    and omits faceIdVerified on Cloud Relay without throwing Unauthorized.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val capturedInner = mutableListOf<String>()
            val mockEngine = MockEngine { req ->
                val path = req.url.encodedPath
                val rawBody = (req.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString()
                    ?: (req.body as? io.ktor.http.content.TextContent)?.text.orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["inst-kmp-approval",["dev-mac","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = Json.parseToJsonElement(rawBody).jsonArray
                        val b64 = arr[2].jsonPrimitive.content
                        val inner = requireNotNull(b64.decodeBase64()).utf8()
                        capturedInner.add(inner)
                        respond(
                            content = """["e30=",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val relayHost = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "inst-kmp-approval",
                hostname = "dev-mac",
                endpointUrl = "https://antigravity.google.com/r/inst-kmp-approval",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                isOnline = true,
            )
            val client = AntigravityKmpRpcClient(
                host = relayHost,
                sessionCookie = "SAPISID=test; SID=test",
                resolvedInstanceUuid = "inst-kmp-approval",
                relayApiKey = "AI" + "zaSyTESTKMPAPPROVALSYNC000000000000",
                httpClientOverride = HttpClient(mockEngine),
            )
            client.handleCascadeUserInteraction(permPayload)
            client.handleCascadeUserInteraction(rcPayloadBuilt)

            assertEquals(2, capturedInner.size)
            val permWire = capturedInner[0]
            assertTrue(permWire.contains("\"cascadeId\":\"cas-238-kmp\""), permWire)
            assertTrue(permWire.contains("\"trajectoryId\":\"traj-real-99\""), permWire)
            assertTrue(permWire.contains("\"stepIndex\":42"), permWire)
            assertTrue(permWire.contains("\"persistGrants\""), permWire)
            assertFalse(permWire.contains("\"turnGrants\""), permWire)
            assertTrue(permWire.contains("PERMISSION_SCOPE_GLOBAL"), permWire)

            val rcWire = capturedInner[1]
            assertTrue(rcWire.contains("\"cascadeId\":\"cas-238-kmp\""), rcWire)
            assertTrue(rcWire.contains("\"trajectoryId\":\"traj-sum-88\""), rcWire)
            assertTrue(rcWire.contains("\"submittedCommandLine\":\"gradle test\""), rcWire)
            assertFalse(rcWire.contains("faceIdVerified"), rcWire)
            client.close()
        }
    }

    @Test
    fun testSummaryWaitingFlagsOverrideRunningStatusAndExtractPendingInteractionTitle() {
        val runningButWaitingJson = Json.parseToJsonElement(
            """
            {
              "cascadeId": "cas-wait-override-1",
              "summary": "Merge release branch",
              "status": "CASCADE_RUN_STATUS_RUNNING",
              "waitingForUser": true,
              "stepCount": 9,
              "requestedInteraction": {
                "runCommand": {
                  "proposedCommandLine": "git push origin feature-branch",
                  "cwd": "/Users/dev/sample-svc"
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val waitingSummary = assertNotNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "cas-wait-override-1",
                value = runningButWaitingJson,
            )
        )
        assertEquals(CortexStepStatus.WAITING, waitingSummary.status)
        assertEquals("git push origin feature-branch", waitingSummary.pendingInteractionTitle)

        // waitingForUserInput flag also promotes RUNNING -> WAITING
        val waitingInputJson = Json.parseToJsonElement(
            """
            {
              "cascadeId": "cas-wait-override-2",
              "summary": "Confirm schema migration",
              "status": "CASCADE_RUN_STATUS_RUNNING",
              "waitingForUserInput": true,
              "pendingCommand": "sqlx migrate run",
              "stepCount": 4
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val waitingInputSummary = assertNotNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "cas-wait-override-2",
                value = waitingInputJson,
            )
        )
        assertEquals(CortexStepStatus.WAITING, waitingInputSummary.status)
        assertEquals("sqlx migrate run", waitingInputSummary.pendingInteractionTitle)

        // Terminal ERROR or CANCELLED must NOT be downgraded back to WAITING by stale flags
        val errorWithStaleFlagJson = Json.parseToJsonElement(
            """
            {
              "cascadeId": "cas-err-stale-3",
              "summary": "Failed run",
              "status": "CORTEX_STEP_STATUS_ERROR",
              "waitingForUser": true,
              "stepCount": 3
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val errSummary = assertNotNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "cas-err-stale-3",
                value = errorWithStaleFlagJson,
            )
        )
        assertEquals(CortexStepStatus.ERROR, errSummary.status)

        // waitingSteps (proto field 8 in JSON) promotes IDLE/RUNNING summary to WAITING and extracts nested requestedInteraction title
        val waitingStepsJson = Json.parseToJsonElement(
            """
            {
              "cascadeId": "cas-sidecar-wait-4",
              "summary": "Daily water reminder",
              "status": "CASCADE_RUN_STATUS_IDLE",
              "stepCount": 6,
              "waitingSteps": [
                {
                  "stepIndex": 5,
                  "requestedInteraction": {
                    "permission": {
                      "action": "write_file",
                      "target": "/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json"
                    }
                  }
                }
              ]
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val waitingStepsSummary = assertNotNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "cas-sidecar-wait-4",
                value = waitingStepsJson,
            )
        )
        assertEquals(CortexStepStatus.WAITING, waitingStepsSummary.status)
        assertEquals(
            "write_file(/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json)",
            waitingStepsSummary.pendingInteractionTitle,
        )

        // needsInput boolean flag promotes IDLE summary to WAITING
        val needsInputJson = Json.parseToJsonElement(
            """
            {
              "cascadeId": "cas-needs-input-5",
              "summary": "Schedule task",
              "status": "CASCADE_RUN_STATUS_IDLE",
              "needsInput": true,
              "stepCount": 4
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val needsInputSummary = assertNotNull(
            JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                cascadeId = "cas-needs-input-5",
                value = needsInputJson,
            )
        )
        assertEquals(CortexStepStatus.WAITING, needsInputSummary.status)
    }

    @Test
    fun testArtifactKindInferenceUsesSharedFileTypeTable() {
        val snapJson = kotlinx.serialization.json.buildJsonObject {
            put("artifactSnapshots", kotlinx.serialization.json.buildJsonArray {
                for (path in listOf("favicon.ico", "demo.webm", "spec.pdf", "widget.htm", "notes.md")) {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/brain/$path"))
                        put("content", kotlinx.serialization.json.JsonPrimitive("x"))
                    })
                }
            })
        }
        val kinds = V233RpcPayloadCodec.parseArtifactSnapshots(snapJson).map { it.kind }
        assertEquals(
            listOf(
                dev.antigravity.shared.model.ArtifactKind.IMAGE_ASSET,
                dev.antigravity.shared.model.ArtifactKind.VIDEO_ASSET,
                dev.antigravity.shared.model.ArtifactKind.PDF_DOCUMENT,
                dev.antigravity.shared.model.ArtifactKind.GENERATIVE_UI_HTML,
                dev.antigravity.shared.model.ArtifactKind.IMPLEMENTATION_PLAN,
            ),
            kinds,
        )
    }

    @Test
    fun testUserInputMediaResilienceAndStrictOneToOneSyncPreservation() {
        // 1. JSON decoder: userInput.media (displayName + sourceUri + omitted mimeType) AND userInput.images
        val stepJson = kotlinx.serialization.json.buildJsonObject {
            put("stepIndex", kotlinx.serialization.json.JsonPrimitive(0))
            put("type", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_TYPE_USER_INPUT"))
            put("status", kotlinx.serialization.json.JsonPrimitive("CORTEX_STEP_STATUS_DONE"))
            put("userInput", kotlinx.serialization.json.buildJsonObject {
                put("userResponse", kotlinx.serialization.json.JsonPrimitive("Inspect screenshots"))
                put("media", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("inlineData", kotlinx.serialization.json.JsonPrimitive("iVBORw0KGgo="))
                        put("displayName", kotlinx.serialization.json.JsonPrimitive("photo-1.png"))
                        put("sourceUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/.gemini/brain/cas-media/.user_uploaded/photo-1.png"))
                    })
                })
                put("images", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("base64Data", kotlinx.serialization.json.JsonPrimitive("R0lGODlh"))
                        put("caption", kotlinx.serialization.json.JsonPrimitive("photo-2.gif"))
                    })
                })
            })
        }
        val decodedJson = JsonStepAndSummaryDecoder.decodeJsonStep(stepJson, "cas-media", 0)
        assertNotNull(decodedJson)
        assertEquals(2, decodedJson.attachedMedia.size)
        assertEquals("photo-1.png", decodedJson.attachedMedia[0].label)
        assertEquals("image/png", decodedJson.attachedMedia[0].mimeType)
        assertEquals("file:///Users/dev/.gemini/brain/cas-media/.user_uploaded/photo-1.png", decodedJson.attachedMedia[0].uri)
        assertEquals("photo-2.gif", decodedJson.attachedMedia[1].label)
        assertEquals("image/gif", decodedJson.attachedMedia[1].mimeType)
        assertEquals("R0lGODlh", decodedJson.attachedMedia[1].inlineBase64Data)

        // 2. Protobuf decoder: field 5 ImageData (omitted mime), field 6 Media (>40 ext + URI-inferred mime), field 9 Media (PNG magic bytes)
        fun pbTag(field: Int, wire: Int): ByteArray =
            ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or wire.toULong()))
        fun pbVarint(field: Int, value: ULong): ByteArray =
            pbTag(field, 0) + ProtobufStepCodec.encodeVarint(value)
        fun pbLd(field: Int, payload: ByteArray): ByteArray =
            pbTag(field, 2) + ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val imageField5NoMime = pbLd(1, "iVBORw0KGgo=".encodeToByteArray()) +
            pbLd(3, "photo-1.png".encodeToByteArray()) +
            pbVarint(45, 1UL)
        val mediaField6ExtAndUriOnly = pbLd(5, "file:///Users/dev/.gemini/brain/cas-proto/.user_uploaded/photo-2.png".encodeToByteArray()) +
            pbLd(9, "photo-2.png".encodeToByteArray()) +
            pbVarint(55, 1UL)
        val mediaField9BinaryMagicNoMime = pbLd(2, pngBytes) +
            pbLd(4, "photo-3.png".encodeToByteArray())
        val userInputMsg = pbLd(2, "Inspect proto shots".encodeToByteArray()) +
            pbLd(5, imageField5NoMime) +
            pbLd(6, mediaField6ExtAndUriOnly) +
            pbLd(9, mediaField9BinaryMagicNoMime)
        val protoStepBytes = pbVarint(1, 14UL) + pbVarint(4, 3UL) + pbLd(19, userInputMsg)
        val decodedProto = ProtobufStepCodec.decodeStepsResponse(pbLd(1, protoStepBytes), cascadeId = "cas-proto-media")
        assertEquals(1, decodedProto.size)
        val protoMedia = decodedProto.first().attachedMedia
        assertEquals(3, protoMedia.size)
        assertEquals(listOf("photo-1.png", "photo-2.png", "photo-3.png"), protoMedia.map { it.label })
        assertEquals(listOf("image/png", "image/png", "image/png"), protoMedia.map { it.mimeType })
        assertEquals("iVBORw0KGgo=", protoMedia[2].inlineBase64Data)

        // 3. Strict 1-to-1 sync preservation:
        //    (a) survives shifted stepIndex + partial server media (restoring nice label & keeping 2nd photo),
        //    (b) does NOT bleed Turn 1's photos onto Turn 2 with identical text ("Check again").
        val localTurn1 = CascadeStep(
            cascadeId = "cas-sync",
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Check again",
            attachedMentions = listOf("photo-1.jpg", "photo-2.jpg"),
            attachedMedia = listOf(
                dev.antigravity.shared.model.StepMediaAttachment("p1", "photo-1.jpg", "image/jpeg", inlineBase64Data = "AAA="),
                dev.antigravity.shared.model.StepMediaAttachment("p2", "photo-2.jpg", "image/jpeg", inlineBase64Data = "BBB="),
            ),
        )
        val localTurn2NoPhotos = CascadeStep(
            cascadeId = "cas-sync",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Check again",
        )
        val remoteShifted = listOf(
            CascadeStep(cascadeId = "cas-sync", stepIndex = 0, type = CortexStepType.CHECKPOINT, status = CortexStepStatus.DONE),
            CascadeStep(
                cascadeId = "cas-sync",
                stepIndex = 1,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check again",
                attachedMedia = listOf(
                    dev.antigravity.shared.model.StepMediaAttachment(
                        id = "srv-1",
                        label = "image-1",
                        mimeType = "image/jpeg",
                        uri = "file:///Users/dev/.gemini/brain/cas-sync/media_1.jpg",
                    ),
                ),
            ),
            CascadeStep(
                cascadeId = "cas-sync",
                stepIndex = 3,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check again",
                attachedMedia = emptyList(),
            ),
        )
        val preserved = dev.antigravity.shared.model.StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous = listOf(localTurn1, localTurn2NoPhotos),
            incoming = remoteShifted,
        )
        assertEquals(2, preserved[1].attachedMedia.size, "Turn 1 must retain both photos even when server returned 1 partial generic item")
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg"), preserved[1].attachedMedia.map { it.label })
        assertEquals("file:///Users/dev/.gemini/brain/cas-sync/media_1.jpg", preserved[1].attachedMedia[0].uri)
        assertEquals(listOf("AAA=", "BBB="), preserved[1].attachedMedia.map { it.inlineBase64Data })
        assertTrue(preserved[2].attachedMedia.isEmpty(), "Turn 2 with identical text must NOT inherit Turn 1's photos")
    }

    @Test
    fun testSubagentWaitingStepsRollUpAndInteractionRouting() {
        val responseJson = Json.parseToJsonElement(
            """
            {
              "trajectorySummaries": {
                "cas-parent-ui": {
                  "summary": "Optimize mobile chat UI",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 14,
                  "trajectoryId": "traj-parent-ui",
                  "workspaces": [{ "workspaceFolderAbsoluteUri": "file:///Users/dev/code/demo-app" }]
                },
                "cas-sub-browser-1": {
                  "summary": "Antigravity Web UI Inspector",
                  "status": "CASCADE_RUN_STATUS_WAITING_FOR_USER",
                  "stepCount": 3,
                  "trajectoryId": "traj-sub-browser-1",
                  "trajectoryMetadata": {
                    "parentConversationId": "cas-parent-ui",
                    "rootConversationId": "cas-parent-ui",
                    "subagentSpec": {
                      "typeName": "browser",
                      "role": "Antigravity Web UI Inspector"
                    }
                  },
                  "waitingSteps": [
                    {
                      "stepIndex": 2,
                      "step": {
                        "type": "CORTEX_STEP_TYPE_GENERIC",
                        "status": "CORTEX_STEP_STATUS_WAITING",
                        "requestedInteraction": {
                          "permission": {
                            "resource": {
                              "action": "execute_url",
                              "target": "https://antigravity.google.com"
                            },
                            "suggestedPersistPattern": "google.com",
                            "persistSuggestionType": "PERSIST_SUGGESTION_TYPE_SUGGESTED",
                            "reason": "Inspect web UI DOM layout",
                            "actionDescription": "Allow executing actions on this URL?"
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val (summaries, childUpdates) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(responseJson)
        assertEquals(1, summaries.size, "Child subagent must remain hidden from top-level sidebar list")
        assertEquals(1, childUpdates.size)
        val parent = summaries.first()
        assertEquals("cas-parent-ui", parent.cascadeId)
        assertEquals(CortexStepStatus.WAITING, parent.status, "Blocked child subagent must elevate parent status to WAITING")
        assertEquals(1, parent.blockedSubagentCount)
        assertEquals(1, parent.pendingWaitingSteps.size)
        assertTrue(
            parent.pendingInteractionTitle?.contains("Antigravity Web UI Inspector") == true &&
                parent.pendingInteractionTitle?.contains("google.com") == true,
            "Unexpected pendingInteractionTitle: ${parent.pendingInteractionTitle}",
        )

        val waitingSubStep = parent.pendingWaitingSteps.first()
        assertEquals("cas-sub-browser-1", waitingSubStep.sourceCascadeId)
        assertEquals("traj-sub-browser-1", waitingSubStep.sourceTrajectoryId)
        assertEquals(2, waitingSubStep.sourceStepIndex)
        assertEquals("Antigravity Web UI Inspector", waitingSubStep.subagentRole)
        assertEquals("browser", waitingSubStep.subagentTypeName)
        assertTrue(waitingSubStep.isSubagentWaitingStep)

        val payload = assertNotNull(
            InteractionBuilder.buildPayload(
                step = waitingSubStep,
                decision = InteractionDecision.AllowInConversation,
                summaryTrajectoryId = parent.trajectoryId,
            )
        )
        assertEquals("cas-sub-browser-1", payload.cascadeId, "Must route HandleCascadeUserInteraction to child cascadeId")
        assertEquals("traj-sub-browser-1", payload.effectiveTrajectoryId)
        assertEquals(2, payload.stepIndex)
        assertEquals(listOf("execute_url(google.com)"), payload.permission?.grantPatterns)
        assertEquals("PERMISSION_SCOPE_CONVERSATION", payload.permission?.scope)
    }

    @Test
    fun testStreamAgentStateUpdatesDecodesSubtrajectoryWaitingStepsJsonAndProtobuf() {
        // 1. JSON subtrajectoryUpdates decoding (waiting + cleared on killed)
        val jsonFrame = Json.parseToJsonElement(
            """
            {
              "update": {
                "conversationId": "cas-parent-stream",
                "status": "CASCADE_RUN_STATUS_IDLE",
                "subtrajectoryUpdates": {
                  "cas-sub-2": {
                    "metadata": {
                      "parentConversationId": "cas-parent-stream",
                      "subagentSpec": { "typeName": "browser", "role": "Browser UI Inspector" }
                    },
                    "waitingSteps": [
                      {
                        "stepIndex": 4,
                        "step": {
                          "type": "CORTEX_STEP_TYPE_GENERIC",
                          "status": "CORTEX_STEP_STATUS_WAITING",
                          "requestedInteraction": {
                            "permission": {
                              "resource": { "action": "execute_url", "target": "https://example.com" },
                              "suggestedPersistPattern": "example.com",
                              "actionDescription": "Allow executing actions on this URL?"
                            }
                          }
                        }
                      }
                    ]
                  }
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val decodedJson = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(jsonFrame, "cas-parent-stream")
        assertTrue(decodedJson.hasSubtrajectoryUpdates)
        val subWaitings = decodedJson.subtrajectoryWaitingStepsByKey["cas-sub-2"].orEmpty()
        assertEquals(1, subWaitings.size)
        assertEquals("cas-sub-2", subWaitings.first().sourceCascadeId)
        assertEquals("Browser UI Inspector", subWaitings.first().subagentRole)
        assertEquals("execute_url", subWaitings.first().requestedInteraction?.permission?.action)

        val clearedFrame = Json.parseToJsonElement(
            """
            {
              "update": {
                "conversationId": "cas-parent-stream",
                "subtrajectoryUpdates": {
                  "cas-sub-2": { "killed": true }
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val decodedCleared = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(clearedFrame, "cas-parent-stream")
        assertTrue(decodedCleared.hasSubtrajectoryUpdates)
        assertEquals(emptyList<CascadeStep>(), decodedCleared.subtrajectoryWaitingStepsByKey["cas-sub-2"])

        // 2. Binary Protobuf AgentStateUpdate field 8 (subtrajectory_updates) + field 9 (waiting_steps) + SourceTrajectoryStepInfo field 4
        fun pbVarint(field: Int, value: Int): ByteArray =
            ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) + ProtobufStepCodec.encodeVarint(value.toULong())
        fun pbBytes(field: Int, body: ByteArray): ByteArray =
            ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                ProtobufStepCodec.encodeVarint(body.size.toULong()) + body
        fun pbStr(field: Int, text: String): ByteArray = pbBytes(field, text.encodeToByteArray())

        val permResource = pbStr(1, "execute_url") + pbStr(2, "https://example.com")
        val permSpec = pbBytes(1, permResource) + pbStr(2, "example.com") + pbVarint(3, 1) + pbStr(5, "Allow executing actions on this URL?")
        val reqInt = pbBytes(21, permSpec)
        val srcInfo = pbStr(1, "traj-sub-pb") + pbVarint(2, 5) + pbStr(4, "cas-sub-pb")
        val stepMeta = pbBytes(20, srcInfo)
        val waitingStepBytes = pbVarint(1, 132) + pbVarint(4, 9) + pbBytes(5, stepMeta) + pbBytes(56, reqInt)
        val stepWithIdx = pbBytes(1, waitingStepBytes) + pbVarint(2, 5)
        val subSpec = pbStr(1, "browser") + pbStr(2, "PB Browser Inspector")
        val trajMeta = pbStr(5, "cas-parent-pb") + pbBytes(8, subSpec)
        val subTrajUpdate = pbBytes(5, trajMeta) + pbBytes(9, stepWithIdx)
        val mapEntry = pbStr(1, "cas-sub-pb") + pbBytes(2, subTrajUpdate)
        val agentStateUpdate = pbStr(1, "cas-parent-pb") + pbBytes(8, mapEntry)

        val decodedPb = ProtobufStepCodec.decodeAgentStateUpdate(agentStateUpdate, "cas-parent-pb")
        assertTrue(decodedPb.hasSubtrajectoryUpdates)
        val pbSubWaitings = decodedPb.subtrajectoryWaitingStepsByKey["cas-sub-pb"].orEmpty()
        assertEquals(1, pbSubWaitings.size)
        assertEquals("cas-sub-pb", pbSubWaitings.first().sourceCascadeId)
        assertEquals("traj-sub-pb", pbSubWaitings.first().sourceTrajectoryId)
        assertEquals(5, pbSubWaitings.first().sourceStepIndex)
        assertEquals("PB Browser Inspector", pbSubWaitings.first().subagentRole)
        assertEquals("execute_url", pbSubWaitings.first().requestedInteraction?.permission?.action)
    }

    @Test
    fun testUploadedMediaAndExtensionlessFilesNeverMisclassifiedAsImplementationPlan() {
        val snapJson = kotlinx.serialization.json.buildJsonObject {
            put("artifactSnapshots", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("artifactName", kotlinx.serialization.json.JsonPrimitive("uploaded_media_0_1796574724655"))
                    put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/.gemini/antigravity/brain/cas-1/.user_uploaded/uploaded_media_0_1796574724655"))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("artifactName", kotlinx.serialization.json.JsonPrimitive("uploaded_media_1_1796574724655"))
                    put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/.gemini/antigravity/brain/cas-1/uploaded_media_1_1796574724655"))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/.gemini/antigravity/brain/cas-1/scratch/temp_blob"))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("artifactName", kotlinx.serialization.json.JsonPrimitive("implementation_plan.md"))
                    put("artifactAbsoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///Users/dev/.gemini/antigravity/brain/cas-1/implementation_plan.md"))
                    put("content", kotlinx.serialization.json.JsonPrimitive("# Real Plan"))
                })
            })
        }

        val parsed = V233RpcPayloadCodec.parseArtifactSnapshots(snapJson)
        assertEquals(4, parsed.size)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.UNKNOWN, parsed[0].kind)
        assertFalse(parsed[0].isUserVisibleArtifact)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.UNKNOWN, parsed[1].kind)
        assertFalse(parsed[1].isUserVisibleArtifact)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.UNKNOWN, parsed[2].kind)
        assertFalse(parsed[2].isUserVisibleArtifact)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.IMPLEMENTATION_PLAN, parsed[3].kind)
        assertTrue(parsed[3].isUserVisibleArtifact)

        val merged = dev.antigravity.shared.model.ArtifactSnapshot.mergeUserVisible(
            remote = parsed,
            steps = emptyList(),
        )
        assertEquals(listOf("file:///Users/dev/.gemini/antigravity/brain/cas-1/implementation_plan.md"), merged.map { it.artifactPath })
    }

    @Test
    fun parseAndMergeLiveSlashCommandsExcludesDisabledWorkflowsAndUnverifiedHardcodedEntries() {
        val slashResp = kotlinx.serialization.json.buildJsonObject {
            put("commands", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("info", kotlinx.serialization.json.buildJsonObject {
                        put("name", kotlinx.serialization.json.JsonPrimitive("plan"))
                        put("type", kotlinx.serialization.json.JsonPrimitive("SLASH_COMMAND_TYPE_SYSTEM"))
                        put("displayName", kotlinx.serialization.json.JsonPrimitive("Implementation Plan"))
                    })
                    put("description", kotlinx.serialization.json.JsonPrimitive("Server plan description"))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("info", kotlinx.serialization.json.buildJsonObject {
                        put("name", kotlinx.serialization.json.JsonPrimitive("custom-lint"))
                        put("type", kotlinx.serialization.json.JsonPrimitive("SLASH_COMMAND_TYPE_SKILL"))
                        put("definitionPath", kotlinx.serialization.json.JsonPrimitive("/workspace/.agents/skills/custom-lint/SKILL.md"))
                    })
                    put("description", kotlinx.serialization.json.JsonPrimitive("Run custom linter"))
                })
            })
        }
        val workflowsResp = kotlinx.serialization.json.buildJsonObject {
            put("workflows", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("name", kotlinx.serialization.json.JsonPrimitive("deploy-check"))
                    put("description", kotlinx.serialization.json.JsonPrimitive("Verify release checklist"))
                    put("disableSlashCommand", kotlinx.serialization.json.JsonPrimitive(false))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("name", kotlinx.serialization.json.JsonPrimitive("hidden-workflow"))
                    put("description", kotlinx.serialization.json.JsonPrimitive("Should not appear"))
                    put("disableSlashCommand", kotlinx.serialization.json.JsonPrimitive(true))
                })
            })
        }
        val mcpResp = kotlinx.serialization.json.buildJsonObject {
            put("prompts", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("serverName", kotlinx.serialization.json.JsonPrimitive("github"))
                    put("name", kotlinx.serialization.json.JsonPrimitive("pr-summary"))
                    put("title", kotlinx.serialization.json.JsonPrimitive("PR Summary"))
                    put("description", kotlinx.serialization.json.JsonPrimitive("Summarize open PR"))
                })
            })
        }

        val liveMerged = V233RpcPayloadCodec.mergeLiveSlashCommands(
            slashCommands = V233RpcPayloadCodec.parseGetSlashCommandsResponse(slashResp),
            workflows = V233RpcPayloadCodec.parseGetAllWorkflowsResponse(workflowsResp),
            mcpPrompts = V233RpcPayloadCodec.parseListMcpPromptsResponse(mcpResp),
        )
        assertEquals(
            listOf("/plan", "/custom-lint", "/deploy-check", "/pr-summary"),
            liveMerged.map { it.command },
        )

        val filtered = dev.antigravity.shared.model.SlashCommandItem.filterForDraft(
            draft = "/",
            isRemoteAgent = false,
            customSkills = emptyList(),
            isNewConversation = false,
            liveCommands = liveMerged,
        )
        val commands = filtered.map { it.command }
        assertTrue("/plan" in commands)
        assertTrue("/custom-lint" in commands)
        assertTrue("/deploy-check" in commands)
        assertTrue("/pr-summary" in commands)
        assertTrue("/new" in commands)
        assertTrue("/model" in commands)
        assertTrue("/permissions" in commands)
        // Unverified hardcoded commands must NOT be injected when live Desktop commands are hydrated.
        assertFalse("/boost" in commands)
        assertFalse("/swarm" in commands)
        assertFalse("/teamwork" in commands)
    }

    @Test
    fun parseUpstreamSearchFilesPathScopeItemAndSearchConversationsResults() {
        val searchFilesResp = kotlinx.serialization.json.buildJsonObject {
            put("results", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("absoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///workspace/app/src/Main.kt"))
                    put("workspaceUrisToRelativePaths", kotlinx.serialization.json.buildJsonObject {
                        put("file:///workspace/app", kotlinx.serialization.json.JsonPrimitive("src/Main.kt"))
                    })
                    put("numFiles", kotlinx.serialization.json.JsonPrimitive(0))
                })
                add(kotlinx.serialization.json.buildJsonObject {
                    put("absoluteUri", kotlinx.serialization.json.JsonPrimitive("file:///workspace/app/src/ui"))
                    put("workspaceUrisToRelativePaths", kotlinx.serialization.json.buildJsonObject {
                        put("file:///workspace/app", kotlinx.serialization.json.JsonPrimitive("src/ui"))
                    })
                    put("numFiles", kotlinx.serialization.json.JsonPrimitive(4))
                })
            })
        }
        val files = V233RpcPayloadCodec.parseSearchWorkspaceFilesResponse(
            resp = searchFilesResp,
            workspaceUri = "file:///workspace/app",
        )
        assertEquals(2, files.size)
        assertEquals("src/Main.kt", files[0].path)
        assertFalse(files[0].isDirectory)
        assertEquals("src/ui", files[1].path)
        assertTrue(files[1].isDirectory)

        val searchConvResp = kotlinx.serialization.json.buildJsonObject {
            put("results", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.buildJsonObject {
                    put("cascadeId", kotlinx.serialization.json.JsonPrimitive("cas-search-1"))
                    put("title", kotlinx.serialization.json.JsonPrimitive("Fix RPC alignment"))
                    put("workspaceName", kotlinx.serialization.json.JsonPrimitive("PocketAntigravity"))
                    put("snippet", kotlinx.serialization.json.JsonPrimitive("Aligned SearchConversations"))
                    put("archived", kotlinx.serialization.json.JsonPrimitive(true))
                })
            })
        }
        val convs = V233RpcPayloadCodec.parseSearchConversations(searchConvResp)
        assertEquals(1, convs.size)
        assertEquals("PocketAntigravity", convs[0].projectSlug)
        assertTrue(convs[0].isArchived)
    }

    @Test
    fun testFetchRemoteArtifactResourcePaginatesByOffsetWithUtf8BoundaryAlignment() = runTest {
        val fullText = "line1-你好世界\nline2-结束"
        val fullBytes = fullText.encodeToByteArray()
        // Split deliberately inside the 3-byte UTF-8 character '好' (after 1 byte of '好')
        val firstSplitEnd = "line1-你".encodeToByteArray().size + 1
        val observedOffsets = mutableListOf<Long>()

        val mockEngine = MockEngine { request ->
            val bodyStr = (request.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            val offsetMatch = Regex(""""offset"\s*:\s*(\d+)""").find(bodyStr)
            val reqOffset = offsetMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            observedOffsets.add(reqOffset)
            if (reqOffset == 0L) {
                val slice = fullBytes.copyOfRange(0, firstSplitEnd)
                val b64 = okio.ByteString.of(*slice).base64()
                respond(
                    content = """{"content":"$b64","truncated":true}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                val slice = fullBytes.copyOfRange(reqOffset.toInt(), fullBytes.size)
                val b64 = okio.ByteString.of(*slice).base64()
                respond(
                    content = """{"content":"$b64","truncated":false}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-readfile-offset",
            hostname = "Dev-Mac",
            endpointUrl = "http://127.0.0.1:8787",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(mockEngine),
        )

        val page1 = client.fetchRemoteArtifactResource(
            uri = "file:///Users/dev/big.py",
            cascadeId = "cas-big",
            startOffset = 0L,
            maxBytesOverride = firstSplitEnd,
        )
        assertNotNull(page1)
        assertTrue(page1.isTruncated)
        assertTrue(page1.hasMoreRemoteBytes)
        assertEquals("line1-你", page1.textContent)
        val expectedNextOffset = "line1-你".encodeToByteArray().size.toLong()
        assertEquals(expectedNextOffset, page1.nextByteOffset)

        val page2 = client.fetchRemoteArtifactResource(
            uri = "file:///Users/dev/big.py",
            cascadeId = "cas-big",
            startOffset = page1.nextByteOffset!!,
            maxBytesOverride = 1024,
        )
        assertNotNull(page2)
        assertFalse(page2.isTruncated)
        assertFalse(page2.hasMoreRemoteBytes)
        assertNull(page2.nextByteOffset)
        assertEquals(fullText, page1.textContent + page2.textContent)
        assertEquals(listOf(0L, expectedNextOffset), observedOffsets)
        client.close()
    }
}
