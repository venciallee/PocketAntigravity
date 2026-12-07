package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostCapabilityRegistryAndCompatTest {

    @Test
    fun semVerParsesAndOrdersCorrectly() {
        val v231 = assertNotNull(AntigravitySemVer.parse("v2.31.0"))
        val v233Rc = assertNotNull(AntigravitySemVer.parse("2.33.0-rc.1"))
        val v233 = assertNotNull(AntigravitySemVer.parse("Antigravity v2.33.0"))
        val v300 = assertNotNull(AntigravitySemVer.parse("3.0"))

        assertTrue(v231 < v233Rc)
        assertTrue(v233Rc < v233)
        assertTrue(v233 < v300)
        assertEquals("v3.0.0", v300.toString())
        assertNull(AntigravitySemVer.parse("unknown"))
        assertNull(AntigravitySemVer.parse("   "))
        assertNull(AntigravitySemVer.parse(null))
    }

    @Test
    fun hostCapabilityRegistryCoversCoreAndOptionalMethods() {
        assertEquals(22, HostCapability.entries.size)
        assertEquals(HostCapability.TURN_DIFF, HostCapability.capabilityForMethod("GetTurnDiff"))
        assertEquals(HostCapability.GIT_VCS, HostCapability.capabilityForMethod("GitCommit"))
        assertEquals(HostCapability.GIT_VCS, HostCapability.capabilityForMethod("GitStage"))
        assertEquals(HostCapability.SIDE_QUESTION, HostCapability.capabilityForMethod("SendSideQuestion"))
        assertEquals(HostCapability.CUSTOMIZATIONS_CATALOG, HostCapability.capabilityForMethod("RefreshMcpServers"))
        assertEquals(HostCapability.CUSTOMIZATIONS_CATALOG, HostCapability.capabilityForMethod("RestartMcpServer"))
        assertEquals(HostCapability.AGENT_STATE_PAGING, HostCapability.capabilityForMethod("RequestAgentStatePageUpdate"))
        assertEquals(HostCapability.ANALYTICS_FEEDBACK, HostCapability.capabilityForMethod("RecordAnalyticsEvent"))
        assertEquals(HostCapability.WORKSPACE_FILE_SEARCH, HostCapability.capabilityForMethod("SearchFiles"))
        assertEquals(HostCapability.WORKSPACE_FILE_SEARCH, HostCapability.capabilityForMethod("SearchWorkspaceFiles"))
        assertEquals(HostCapability.REMOTE_DIRECTORY_BROWSER, HostCapability.capabilityForMethod("GetLocalUserInfo"))
        assertEquals(HostCapability.REMOTE_DIRECTORY_BROWSER, HostCapability.capabilityForMethod("ReadDir"))
        assertEquals(HostCapability.REMOTE_DIRECTORY_BROWSER, HostCapability.capabilityForMethod("StatUri"))
        assertEquals(HostCapability.REMOTE_DIRECTORY_BROWSER, HostCapability.capabilityForMethod("CreateDirectory"))
        assertEquals(HostCapability.FORK_CONVERSATION, HostCapability.capabilityForMethod("ForkConversation"))
        assertEquals(HostCapability.SLASH_COMMANDS, HostCapability.capabilityForMethod("GetSlashCommands"))
        assertEquals(HostCapability.SLASH_COMMANDS, HostCapability.capabilityForMethod("GetAllWorkflows"))
        assertEquals(HostCapability.SLASH_COMMANDS, HostCapability.capabilityForMethod("ListMcpPrompts"))

        // Core baseline methods must NEVER be permanently negative-cached
        assertFalse(HostCapability.shouldNegativeCacheOnUnimplemented("SendUserCascadeMessage"))
        assertFalse(HostCapability.shouldNegativeCacheOnUnimplemented("GetCascadeTrajectorySteps"))
        assertFalse(HostCapability.shouldNegativeCacheOnUnimplemented("HandleCascadeUserInteraction"))

        // Non-core & future optional RPCs MUST be negative-cached on 404/501
        assertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("GetTurnDiff"))
        assertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("RequestAgentStatePageUpdate"))
        assertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("FutureV3ExperimentalRpc"))
        assertTrue(HostCapability.allRegisteredMethods.containsAll(HostCapability.coreBaselineMethods))
        assertTrue(HostCapability.allRegisteredMethods.containsAll(HostCapability.legacyAliasMethods))
    }

    @Test
    fun capabilityProfileInvalidatesCachesOnVersionUpgradeAndHonorsBridgeOverride() {
        var profile = HostCapabilityProfile(hostKey = "mac-1", reportedVersion = "v2.31.0")
        profile = profile.recordMethodUnsupported("GetTurnDiff")
            .recordStrippedField("thinkingEffort", forMethod = "SendUserCascadeMessage")
            .recordDowngradedEnum("XHIGH", "HIGH", forMethod = "SendUserCascadeMessage")
            .recordJsonStepCeiling(600)

        assertEquals(CapabilitySupportState.UNSUPPORTED, profile.supportState(HostCapability.TURN_DIFF))
        assertTrue(profile.isMethodKnownUnsupported("GetTurnDiff"))
        assertTrue(profile.shouldPreferBinaryProtobufSteps(605))
        assertFalse(profile.shouldPreferBinaryProtobufSteps(120))
        assertTrue(profile.userFacingUnsupportedMessage(HostCapability.TURN_DIFF).contains("v2.31.0"))

        // Companion Bridge polyfill supersedes negative cache
        val bridged = profile.recordBridgeCapabilities(setOf("GetTurnDiff"))
        assertEquals(CapabilitySupportState.SUPPORTED, bridged.supportState(HostCapability.TURN_DIFF))
        assertFalse(bridged.isMethodKnownUnsupported("GetTurnDiff"))

        // Upgrading Desktop version clears stale negative caches and learned ceilings
        val upgraded = profile.updateReportedVersion("v2.33.0")
        assertEquals("v2.33.0", upgraded.reportedVersion)
        assertFalse(upgraded.isMethodKnownUnsupported("GetTurnDiff"))
        assertNull(upgraded.learnedJsonStepCeiling)
        assertTrue(upgraded.strippedFieldsByMethod.isEmpty())
        assertTrue(upgraded.downgradedEnumsByMethod.isEmpty())
    }

    @Test
    fun protocolCompatibilityEngineExtractsErrorsAndStripsFieldsWithRichItemFolding() {
        assertTrue(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(404, ""))
        assertTrue(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(501, "not implemented"))
        assertTrue(
            ProtocolCompatibilityEngine.isMethodUnimplementedResponse(
                400,
                """{"code":"unimplemented","message":"unknown method GetTurnDiff"}"""
            )
        )
        assertFalse(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(500, "internal error"))

        assertEquals(
            "thinkingEffort",
            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(
                """{"code":"invalid_argument","message":"unknown field \"thinkingEffort\""}"""
            )
        )
        assertEquals(
            "XHIGH",
            ProtocolCompatibilityEngine.extractInvalidEnumValue(
                """{"code":"invalid_argument","message":"invalid value for enum type ThinkingEffort: \"XHIGH\""}"""
            )
        )

        val payload = buildJsonObject {
            put("cascadeId", "cas-1")
            put("thinkingEffort", "XHIGH")
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "codeQuote",
                                buildJsonObject {
                                    put("label", "middleware/ratelimit.go#L29")
                                    put("snippet", "now := time.Now()")
                                }
                            )
                        }
                    )
                    add(buildJsonObject { put("text", "Please refactor") })
                }
            )
        }

        val (afterFieldStrip, removed) = ProtocolCompatibilityEngine.recursivelyRemoveField("codeQuote", payload)
        assertTrue(removed)
        val firstItemText = afterFieldStrip["items"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(firstItemText.contains("middleware/ratelimit.go#L29"))
        assertTrue(firstItemText.contains("now := time.Now()"))

        val replacement = assertNotNull(ProtocolCompatibilityEngine.downgradedEnumReplacement("XHIGH"))
        assertEquals("HIGH", replacement)
        val (afterDowngrade, replaced) = ProtocolCompatibilityEngine.recursivelyReplaceEnumValue(
            "XHIGH",
            replacement,
            afterFieldStrip
        )
        assertTrue(replaced)
        assertEquals("HIGH", afterDowngrade["thinkingEffort"]?.jsonPrimitive?.contentOrNull)

        // Unknown future enum not in map falls back to stripping the holding key
        val futurePayload = buildJsonObject {
            put("cascadeId", "cas-1")
            put("futureMode", "FUTURE_SUPER_TURBO_V9")
        }
        val (strippedFuture, removedKeys) = ProtocolCompatibilityEngine.recursivelyRemoveKeysWithValue(
            "FUTURE_SUPER_TURBO_V9",
            futurePayload
        )
        assertEquals(setOf("futureMode"), removedKeys)
        assertNull(strippedFuture["futureMode"])
        assertEquals("cas-1", strippedFuture["cascadeId"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun forwardCompatibleUnknownStepAndUnknownInteractionDecodeSafely() {
        val futureStepJson = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_FUTURE_QUANTUM_PLANNER")
            put("status", "CORTEX_STEP_STATUS_WAITING")
            put(
                "futureQuantumPlanner",
                buildJsonObject {
                    put("summary", "Validating cross-repo deployment graph")
                }
            )
            put(
                "requestedInteraction",
                buildJsonObject {
                    put(
                        "futureDeployApproval",
                        buildJsonObject {
                            put("target", "prod-us-central1")
                            put("reason", "Requires biometric sign-off")
                        }
                    )
                }
            )
        }

        val step = JsonStepAndSummaryDecoder.decodeSingleStepJson(
            raw = futureStepJson,
            cascadeId = "cas-future",
            stepIndex = 42,
        )
        assertNotNull(step)
        assertEquals(CortexStepType.UNSPECIFIED, step.type)
        assertEquals(CortexStepStatus.WAITING, step.status)
        assertTrue(step.isUnrecognizedForwardStep)
        assertTrue(step.rawTypeName?.contains("FUTURE_QUANTUM_PLANNER") == true)
        assertNotNull(step.requestedInteraction)
        assertEquals("futureDeployApproval", step.requestedInteraction?.rawMemberKey)
        assertEquals(RequestedInteraction.MemberKind.APPROVAL_INTERACTION, step.requestedInteraction?.kind)
    }

    @Test
    fun errorMessageStepDecodesNestedJsonEmptyJsonAndProtobufWithoutUnknownFallback() {
        // 1. Standard upstream JSON with nested errorMessage.error.{userErrorMessage, shortError, fullError, httpStatusCode}
        //    and upstream status CORTEX_STEP_STATUS_DONE
        val nestedJson = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_ERROR_MESSAGE")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "errorMessage",
                buildJsonObject {
                    put("shouldShowModel", true)
                    put(
                        "error",
                        buildJsonObject {
                            put("userErrorMessage", "Model quota reached for Gemini 4 Neon.")
                            put("shortError", "RESOURCE_EXHAUSTED")
                            put("fullError", "rpc error: code = ResourceExhausted desc = quota exhausted")
                            put("httpStatusCode", 429)
                        }
                    )
                }
            )
        }
        val decodedNested = assertNotNull(
            JsonStepAndSummaryDecoder.decodeSingleStepJson(
                raw = nestedJson,
                cascadeId = "cas-err",
                stepIndex = 1,
            )
        )
        assertEquals(CortexStepType.ERROR_MESSAGE, decodedNested.type)
        assertEquals(CortexStepStatus.ERROR, decodedNested.status)
        assertTrue(decodedNested.isErrorMessageStep)
        assertFalse(decodedNested.isUnrecognizedForwardStep)
        assertTrue(decodedNested.hasRenderableChatContent)
        assertEquals("Model quota reached for Gemini 4 Neon.", decodedNested.errorMessage?.message)
        assertEquals("rpc error: code = ResourceExhausted desc = quota exhausted", decodedNested.errorMessage?.detail)
        assertEquals("HTTP 429", decodedNested.errorMessage?.errorCode)

        // 2. Empty errorMessage object still decodes as ERROR_MESSAGE + ERROR (never falls back to UnknownStepFallbackCard)
        val emptyErrJson = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_ERROR_MESSAGE")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put("errorMessage", buildJsonObject {})
        }
        val decodedEmpty = assertNotNull(
            JsonStepAndSummaryDecoder.decodeSingleStepJson(
                raw = emptyErrJson,
                cascadeId = "cas-err",
                stepIndex = 2,
            )
        )
        assertEquals(CortexStepType.ERROR_MESSAGE, decodedEmpty.type)
        assertEquals(CortexStepStatus.ERROR, decodedEmpty.status)
        assertTrue(decodedEmpty.isErrorMessageStep)
        assertFalse(decodedEmpty.isUnrecognizedForwardStep)
        assertTrue(decodedEmpty.hasRenderableChatContent)
        assertNotNull(decodedEmpty.errorMessage)

        // 3. Binary Protobuf field 24 (CortexStepErrorMessage) with nested CortexErrorDetails submessage at field 1
        fun encodeLenField(fieldNumber: Int, payload: ByteArray): ByteArray {
            val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong())
            val len = ProtobufStepCodec.encodeVarint(payload.size.toULong())
            return tag + len + payload
        }
        fun encodeVarField(fieldNumber: Int, value: Int): ByteArray {
            val tag = ProtobufStepCodec.encodeVarint((fieldNumber shl 3).toULong())
            val v = ProtobufStepCodec.encodeVarint(value.toULong())
            return tag + v
        }
        val innerDetails = encodeLenField(1, "Upstream model timed out".encodeToByteArray()) +
            encodeLenField(2, "DEADLINE_EXCEEDED after 60s".encodeToByteArray())
        val errMsgSub = encodeLenField(1, innerDetails)
        val stepBytes = encodeVarField(1, 17) + // upstream CORTEX_STEP_TYPE_ERROR_MESSAGE = 17
            encodeVarField(4, 3) + // DONE
            encodeLenField(24, errMsgSub)
        val protoSteps = ProtobufStepCodec.decodeStepsResponse(
            encodeLenField(1, stepBytes),
            cascadeId = "cas-err",
            startingIndex = 3,
        )
        assertEquals(1, protoSteps.size)
        val protoErr = protoSteps[0]
        assertEquals(CortexStepType.ERROR_MESSAGE, protoErr.type)
        assertEquals(CortexStepStatus.ERROR, protoErr.status)
        assertTrue(protoErr.isErrorMessageStep)
        assertFalse(protoErr.isUnrecognizedForwardStep)
        assertEquals("Upstream model timed out", protoErr.errorMessage?.message)
        assertEquals("DEADLINE_EXCEEDED after 60s", protoErr.errorMessage?.detail)

        // 4. Deeply nested Protobuf CortexStepErrorMessage (nested submessage / field > 12) keeps concise
        //    primary message and preserves FULL untruncated diagnostic details without " · " joining or 240-char slicing
        val longHeadersTail = "HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"; ma=2592000\"],\"X-Request-Id\":\"req-demo-0001\",\"Content-Type\":\"application/json\"}"
        val deepErrorLeaf = encodeLenField(1, "Agent execution terminated due to error.".encodeToByteArray()) +
            encodeLenField(14, "FAILED_PRECONDITION (code 400): User location is not supported for the API use.".encodeToByteArray()) +
            encodeLenField(15, longHeadersTail.encodeToByteArray())
        val wrappedErrMsgSub = encodeLenField(1, encodeLenField(2, deepErrorLeaf))
        val deepStepBytes = encodeVarField(1, 17) +
            encodeVarField(4, 3) +
            encodeLenField(24, wrappedErrMsgSub)
        val deepProtoSteps = ProtobufStepCodec.decodeStepsResponse(
            encodeLenField(1, deepStepBytes),
            cascadeId = "a1b2c3d4-0001-4000-8000-000000000001",
            startingIndex = 9,
        )
        assertEquals(1, deepProtoSteps.size)
        val deepProtoErr = deepProtoSteps[0]
        assertEquals("Agent execution terminated due to error.", deepProtoErr.errorMessage?.message)
        val deepDetail = assertNotNull(deepProtoErr.errorMessage?.detail)
        assertTrue(deepDetail.contains("FAILED_PRECONDITION (code 400): User location is not supported for the API use."))
        assertTrue(deepDetail.contains("\"Content-Type\":\"application/json\""), "Full diagnostic tail must not be truncated at 240 chars")

        val deepPresentation = deepProtoErr.resolveErrorPresentation()
        assertEquals("Agent execution terminated due to error.", deepPresentation.headline)
        assertEquals("User location is not supported for the API use.", deepPresentation.shortReason)
        assertEquals("HTTP 400", deepPresentation.errorCode)
        assertEquals("a1b2c3d4-0001-4000-8000-000000000001-9", deepPresentation.errorId)
        assertTrue(deepPresentation.hasExpandableContent)

        // 5. Legacy cached step whose message was previously flattened with " · " still resolves cleanly
        val legacyFlattenedStep = CascadeStep(
            cascadeId = "a1b2c3d4-0001-4000-8000-000000000001",
            stepIndex = 10,
            type = CortexStepType.ERROR_MESSAGE,
            status = CortexStepStatus.ERROR,
            errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                message = "Agent execution terminated due to error. · FAILED_PRECONDITION (code 400): User location is not supported for the API use. · HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"]}",
            ),
        )
        val legacyPresentation = legacyFlattenedStep.resolveErrorPresentation()
        assertEquals("Agent execution terminated due to error.", legacyPresentation.headline)
        assertEquals("User location is not supported for the API use.", legacyPresentation.shortReason)
        assertEquals("HTTP 400", legacyPresentation.errorCode)
        assertTrue(legacyPresentation.detail.orEmpty().contains("Sherlog:"))
        assertTrue(legacyPresentation.detail.orEmpty().contains("TraceID: 0x0000000000000001"))
    }

    @Test
    fun unknownForwardStepExtractsDeepNestedSummary() {
        val nestedFutureJson = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_FUTURE_DEEP_TOOL")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "futureDeepTool",
                buildJsonObject {
                    put("enabled", true)
                    put(
                        "payload",
                        buildJsonObject {
                            put("message", "Deep nested tool completed cleanly")
                        }
                    )
                }
            )
        }
        val decoded = assertNotNull(
            JsonStepAndSummaryDecoder.decodeSingleStepJson(
                raw = nestedFutureJson,
                cascadeId = "cas-nested",
                stepIndex = 7,
            )
        )
        assertEquals(CortexStepType.UNSPECIFIED, decoded.type)
        assertTrue(decoded.isUnrecognizedForwardStep)
        assertEquals("Deep nested tool completed cleanly", decoded.fallbackSummary)
    }

    @Test
    fun systemMessageAndCachedSystemEnvelopeAreHiddenFromChatTranscript() {
        val sysMsgJson = buildJsonObject {
            put("stepIndex", 525)
            put("type", "CORTEX_STEP_TYPE_SYSTEM_MESSAGE")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "systemMessage",
                buildJsonObject {
                    put(
                        "content",
                        "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] All your subagents and background tasks have been stopped due to server restart."
                    )
                }
            )
        }
        val decoded = assertNotNull(
            JsonStepAndSummaryDecoder.decodeSingleStepJson(
                raw = sysMsgJson,
                cascadeId = "348ad168-272c-4af9-9691-f5b2e84832fb",
                stepIndex = 525,
            )
        )
        assertEquals(CortexStepType.EPHEMERAL_MESSAGE, decoded.type)
        assertTrue(decoded.isInternalHousekeepingStep)
        assertFalse(decoded.isUnrecognizedForwardStep)
        assertFalse(decoded.hasRenderableChatContent)

        // Legacy offline-cached step from older build with rawTypeName = CORTEX_STEP_TYPE_SYSTEM_MESSAGE
        val cachedByRawType = CascadeStep(
            cascadeId = "348ad168-272c-4af9-9691-f5b2e84832fb",
            stepIndex = 525,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            fallbackSummary = "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart.",
        )
        assertTrue(cachedByRawType.isInternalHousekeepingStep)
        assertFalse(cachedByRawType.isUnrecognizedForwardStep)
        assertFalse(cachedByRawType.hasRenderableChatContent)

        // Legacy binary-cached step with STEP_TYPE_119 + [Message] sender=system envelope
        val cachedByEnvelope = CascadeStep(
            cascadeId = "348ad168-272c-4af9-9691-f5b2e84832fb",
            stepIndex = 525,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "STEP_TYPE_119",
            fallbackSummary = "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart.",
        )
        assertTrue(cachedByEnvelope.isInternalHousekeepingStep)
        assertFalse(cachedByEnvelope.hasRenderableChatContent)

        val userStep = CascadeStep(
            cascadeId = "348ad168-272c-4af9-9691-f5b2e84832fb",
            stepIndex = 524,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "消息队列机制还需要优化吗，要怎么优化",
        )
        val errStep = CascadeStep(
            cascadeId = "348ad168-272c-4af9-9691-f5b2e84832fb",
            stepIndex = 526,
            type = CortexStepType.ERROR_MESSAGE,
            status = CortexStepStatus.ERROR,
            errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                message = "Agent execution terminated due to error.",
                detail = "User location is not supported for the API use.",
                errorCode = "400",
            ),
        )
        val displayItems = dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(
            listOf(userStep, decoded, cachedByRawType, cachedByEnvelope, errStep)
        )
        assertEquals(2, displayItems.size, "Only USER_INPUT and ERROR_MESSAGE should render")
    }

    @Test
    fun errorTurnTerminalStatusAndRetryPromptResolution() {
        val cid = "348ad168-272c-4af9-9691-f5b2e84832fb"
        val userStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 524,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "消息队列机制还需要优化吗，要怎么优化",
        )
        val sysStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 525,
            type = CortexStepType.EPHEMERAL_MESSAGE,
            status = CortexStepStatus.DONE,
        )
        val errStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 526,
            type = CortexStepType.ERROR_MESSAGE,
            status = CortexStepStatus.ERROR,
            errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                message = "Agent execution terminated due to error.",
                detail = "HTTP 400 Bad Request: User location is not supported for the API use.",
                errorCode = "400",
            ),
        )
        val trailingCheckpoint = CascadeStep(
            cascadeId = cid,
            stepIndex = 527,
            type = CortexStepType.CHECKPOINT,
            status = CortexStepStatus.DONE,
        )

        val stepsWithTrailingCheckpoint = listOf(userStep, sysStep, errStep, trailingCheckpoint)
        assertEquals(CortexStepStatus.ERROR, CascadeStep.latestTurnTerminalStatus(stepsWithTrailingCheckpoint))
        assertTrue(CascadeStep.hasTerminalTurnOutcome(stepsWithTrailingCheckpoint))
        assertTrue(CascadeStep.isTerminalErrorStep(stepsWithTrailingCheckpoint, 526))
        assertTrue(CascadeStep.canRetryErrorStep(stepsWithTrailingCheckpoint, 526))
        assertEquals(
            "消息队列机制还需要优化吗，要怎么优化",
            CascadeStep.resolveErrorTurnRetryPrompt(stepsWithTrailingCheckpoint, 526),
        )

        // Same-turn auto-retry: transient API error (attempt 1) followed by active streaming Thinking step
        // is NOT a terminal error (collapses to subtle gray disclosure row instead of red card).
        val autoRetryThinking = CascadeStep(
            cascadeId = cid,
            stepIndex = 527,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.IN_PROGRESS,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                response = "",
                thinking = "Retrying stream after TCP reset...",
                thinkingDurationSeconds = 12.0,
            ),
        )
        val autoRetriedSteps = listOf(userStep, errStep, autoRetryThinking)
        assertFalse(CascadeStep.isTerminalErrorStep(autoRetriedSteps, 526))
        assertFalse(CascadeStep.canRetryErrorStep(autoRetriedSteps, 526))

        val debugInfo = errStep.formatErrorDebugInfo()
        assertTrue(debugInfo.contains("Trajectory ID: $cid"))
        assertTrue(debugInfo.contains("Error ID: $cid-526"))
        assertTrue(debugInfo.contains("Error Code: 400"))
        assertTrue(debugInfo.contains("User location is not supported for the API use."))

        // Mid-turn error after tool progress -> resolves to "Continue"
        val midTurnTool = CascadeStep(
            cascadeId = cid,
            stepIndex = 525,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.DONE,
            viewFile = dev.antigravity.shared.model.ViewFilePayload(fileUri = "file:///repo/mq.go"),
        )
        assertEquals(
            "Continue",
            CascadeStep.resolveErrorTurnRetryPrompt(listOf(userStep, midTurnTool, errStep), 526),
        )

        // Superseded historical error is no longer retryable
        val nextUser = CascadeStep(
            cascadeId = cid,
            stepIndex = 528,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Try again",
        )
        val nextReply = CascadeStep(
            cascadeId = cid,
            stepIndex = 529,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "All good now."),
        )
        val recoveredSteps = listOf(userStep, errStep, nextUser, nextReply)
        assertFalse(CascadeStep.isTerminalErrorStep(recoveredSteps, 526))
        assertFalse(CascadeStep.canRetryErrorStep(recoveredSteps, 526))
        assertEquals(CortexStepStatus.DONE, CascadeStep.latestTurnTerminalStatus(recoveredSteps))
    }

    @Test
    fun testMessageFeedbackKindResilientSerializationAndRecordAnalyticsEventRpc() = kotlinx.coroutines.test.runTest {
        // 1. Registered capability & non-core negative-cache eligibility
        assertEquals(
            HostCapability.ANALYTICS_FEEDBACK,
            HostCapability.capabilityForMethod("RecordAnalyticsEvent"),
        )
        assertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("RecordAnalyticsEvent"))

        // 2. Resilient deserialization for known and future enum values
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertEquals(
            dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            json.decodeFromString(dev.antigravity.shared.model.MessageFeedbackKind.serializer(), "\"positive\""),
        )
        assertEquals(
            dev.antigravity.shared.model.MessageFeedbackKind.NEGATIVE,
            json.decodeFromString(dev.antigravity.shared.model.MessageFeedbackKind.serializer(), "\"negative\""),
        )
        assertEquals(
            dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            json.decodeFromString(dev.antigravity.shared.model.MessageFeedbackKind.serializer(), "\"future_rating_v9\""),
        )

        // 3. Wire payload parity with Antigravity Browser `agent_response_feedback_submitted`
        val capturedBodies = mutableListOf<kotlinx.serialization.json.JsonObject>()
        var failNextWith404 = false
        val mockEngine = MockEngine { req ->
            val path = req.url.encodedPath
            if (path.endsWith("/RecordAnalyticsEvent")) {
                if (failNextWith404) {
                    return@MockEngine respond(
                        content = """{"code":"unimplemented","message":"unknown method"}""",
                        status = io.ktor.http.HttpStatusCode.NotFound,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                    )
                }
                val text = req.body.toByteArray().decodeToString()
                capturedBodies.add(json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject)
                return@MockEngine respond(
                    content = """{}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
            respond(
                content = """{}""",
                status = io.ktor.http.HttpStatusCode.OK,
                headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "host-feedback-proto",
                hostname = "MacBook Pro",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42424",
            ),
            csrfToken = "test-csrf",
            httpClientOverride = io.ktor.client.HttpClient(mockEngine),
        )
        client.recordResponseFeedback(
            cascadeId = "cas-feedback-1",
            stepIndex = 3,
            feedback = dev.antigravity.shared.model.MessageFeedbackKind.NEGATIVE,
            modelName = "MODEL_GOOGLE_GEMINI_4_NEON",
            executionId = "exec-42",
        )
        assertEquals(1, capturedBodies.size)
        val payload = capturedBodies.first()
        assertEquals(
            "agent_response_feedback_submitted",
            (payload["eventName"] as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )
        val meta = payload["metadata"] as? kotlinx.serialization.json.JsonObject
        assertEquals(
            "antigravity",
            (meta?.get("ideName") as? kotlinx.serialization.json.JsonPrimitive)?.content,
        )
        val extra = payload["extra"] as? kotlinx.serialization.json.JsonObject
        assertEquals("negative", (extra?.get("feedbackKind") as? kotlinx.serialization.json.JsonPrimitive)?.content)
        assertEquals("cas-feedback-1", (extra?.get("trajectoryId") as? kotlinx.serialization.json.JsonPrimitive)?.content)
        assertEquals("3", (extra?.get("stepIndex") as? kotlinx.serialization.json.JsonPrimitive)?.content)
        assertEquals("MODEL_GOOGLE_GEMINI_4_NEON", (extra?.get("modelName") as? kotlinx.serialization.json.JsonPrimitive)?.content)
        assertEquals("exec-42", (extra?.get("executionId") as? kotlinx.serialization.json.JsonPrimitive)?.content)

        // 4. Older host returning 404 negative-caches RecordAnalyticsEvent cleanly
        failNextWith404 = true
        var threw = false
        try {
            client.recordResponseFeedback(
                cascadeId = "cas-feedback-1",
                stepIndex = 3,
                feedback = dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            )
        } catch (_: Throwable) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(
            "RecordAnalyticsEvent" in client.capabilityProfile().unsupportedMethods,
            "404 on RecordAnalyticsEvent must negative-cache capability on older hosts",
        )
    }

    @Test
    fun genericToolStepsAndWebSearchGroupIntoCollapsedEvidenceWithoutUnknownFallback() = kotlinx.coroutines.test.runTest {
        val cid = "cas-generic-tools"

        // 1. Two consecutive Antigravity 2.0 CORTEX_STEP_TYPE_GENERIC tool calls (RUNNING + QUEUED)
        val genericRunningJson = buildJsonObject {
            put("stepIndex", 2)
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_RUNNING")
            put(
                "generic",
                buildJsonObject {
                    put("query", "Kotlin multiplatform coroutine cancellation guide")
                }
            )
        }
        val genericQueuedJson = buildJsonObject {
            put("stepIndex", 3)
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_QUEUED")
            put(
                "generic",
                buildJsonObject {
                    put("query", "Swift 6 structured concurrency best practices")
                }
            )
        }
        val step2 = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(genericRunningJson, cid, 2))
        val step3 = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(genericQueuedJson, cid, 3))

        assertEquals(CortexStepType.GENERIC, step2.type)
        assertEquals(CortexStepStatus.IN_PROGRESS, step2.status)
        assertTrue(step2.isGenericToolStep)
        assertFalse(step2.isUnrecognizedForwardStep)
        assertNull(step2.rawTypeName)
        assertEquals("Kotlin multiplatform coroutine cancellation guide", step2.fallbackSummary)
        assertTrue(step2.hasRenderableChatContent)

        assertEquals(CortexStepType.GENERIC, step3.type)
        assertEquals(CortexStepStatus.PENDING, step3.status)
        assertTrue(step3.isGenericToolStep)
        assertFalse(step3.isUnrecognizedForwardStep)
        assertEquals("Swift 6 structured concurrency best practices", step3.fallbackSummary)

        // 2. CORTEX_STEP_TYPE_GENERIC carrying explicit search_web tool metadata upgrades cleanly to SEARCH
        val genericWebSearchJson = buildJsonObject {
            put("stepIndex", 4)
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "generic",
                buildJsonObject {
                    put("toolName", "search_web")
                    put(
                        "args",
                        buildJsonObject {
                            put("query", "Connect-RPC streaming framing spec")
                        }
                    )
                }
            )
        }
        val step4 = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(genericWebSearchJson, cid, 4))
        assertEquals(CortexStepType.SEARCH, step4.type)
        assertEquals("Connect-RPC streaming framing spec", step4.search?.query)
        assertEquals("web", step4.search?.scopeDirectory)
        assertFalse(step4.isUnrecognizedForwardStep)

        // 3. Top-level searchWeb step decodes into SearchPayload cleanly
        val directWebSearchJson = buildJsonObject {
            put("stepIndex", 5)
            put("type", "CORTEX_STEP_TYPE_SEARCH_WEB")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "searchWeb",
                buildJsonObject {
                    put("query", "Material 3 expressive sheet specs")
                }
            )
        }
        val step5 = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(directWebSearchJson, cid, 5))
        assertEquals(CortexStepType.SEARCH, step5.type)
        assertEquals("Material 3 expressive sheet specs", step5.search?.query)
        assertEquals("web", step5.search?.scopeDirectory)

        // 4. Legacy offline-cached UNSPECIFIED + rawTypeName = CORTEX_STEP_TYPE_GENERIC self-heals & groups
        val legacyCachedGeneric = CascadeStep(
            cascadeId = cid,
            stepIndex = 6,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "CORTEX_STEP_TYPE_GENERIC",
            fallbackSummary = "Cached tool search query",
        )
        assertTrue(legacyCachedGeneric.isGenericToolStep)
        assertFalse(legacyCachedGeneric.isUnrecognizedForwardStep)
        assertTrue(legacyCachedGeneric.hasRenderableChatContent)

        // 5. All 5 consecutive non-waiting generic/search tool steps collapse into ONE EvidenceGroup
        val userStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Compare concurrency guides",
        )
        val thoughtStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                response = "",
                thinking = "Searching documentation in parallel.",
                thinkingDurationSeconds = 6.0,
            ),
        )
        val displayItems = dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(
            listOf(userStep, thoughtStep, step2, step3, step4, step5, legacyCachedGeneric)
        )
        assertEquals(2, displayItems.size, "Expected USER_INPUT and ONE collapsed EvidenceGroup (absorbing intermediate thought)")
        val group = displayItems[1] as? dev.antigravity.shared.model.CascadeDisplayItem.EvidenceGroup
        assertNotNull(group)
        assertEquals(5, group.steps.size)
        assertEquals(6, group.absorbedThinkingSeconds)

        // 6. A WAITING generic tool step stays standalone (never swallowed into EvidenceGroup)
        val waitingGeneric = CascadeStep(
            cascadeId = cid,
            stepIndex = 7,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            fallbackSummary = "Approve external network call",
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                rawMemberKey = "permission",
                rawSummary = "Allow sample API call",
            ),
        )
        val withWaiting = dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(
            listOf(userStep, step2, step3, waitingGeneric)
        )
        assertEquals(3, withWaiting.size)
        assertTrue(withWaiting[1] is dev.antigravity.shared.model.CascadeDisplayItem.EvidenceGroup)
        val standaloneWaiting = withWaiting[2] as? dev.antigravity.shared.model.CascadeDisplayItem.Single
        assertNotNull(standaloneWaiting)
        assertEquals(7, standaloneWaiting.step.stepIndex)

        // 7. Binary wire repair learns GENERIC wire type from tail probe and heals earlier steps with 0 extra RPCs
        var repairCalls = 0
        val mockEngine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("/GetCascadeTrajectorySteps")) {
                repairCalls += 1
                respond(
                    content = """{"steps":[{"stepIndex":30,"type":"CORTEX_STEP_TYPE_GENERIC","status":"CORTEX_STEP_STATUS_DONE","generic":{"query":"tail tool call"}}]}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = """{}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "host-generic-wire",
                hostname = "Dev Mac",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42425",
            ),
            csrfToken = "test-csrf",
            httpClientOverride = io.ktor.client.HttpClient(mockEngine),
        )
        val longHistory = mutableListOf<CascadeStep>()
        longHistory.add(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.UNSPECIFIED,
                status = CortexStepStatus.DONE,
                rawTypeName = "STEP_TYPE_142",
                fallbackSummary = "earlier binary generic tool",
            )
        )
        for (i in 1..29) {
            longHistory.add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = i,
                    type = CortexStepType.CHECKPOINT,
                    status = CortexStepStatus.DONE,
                )
            )
        }
        longHistory.add(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 30,
                type = CortexStepType.UNSPECIFIED,
                status = CortexStepStatus.DONE,
                rawTypeName = "STEP_TYPE_142",
                fallbackSummary = "tail binary generic tool",
            )
        )
        val repaired = client.repairUnrecognizedWireStepsIfNeeded(longHistory, cascadeId = cid)
        assertEquals(1, repairCalls, "Only a single tail JSON probe should be required to learn GENERIC wire type")
        assertEquals(CortexStepType.GENERIC, repaired[30].type)
        assertNull(repaired[30].rawTypeName)
        assertEquals(CortexStepType.GENERIC, repaired[0].type, "Earlier step >24 from tail should also heal via learned GENERIC wire type with 0 extra RPCs")
        assertNull(repaired[0].rawTypeName)
        assertEquals("earlier binary generic tool", repaired[0].fallbackSummary)
    }

    @Test
    fun wireType132UiControlToolsHideAndGenericOrUnknownToolsCollapseCleanly() {
        fun encodeLenField(fieldNumber: Int, payload: ByteArray): ByteArray {
            val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong())
            val len = ProtobufStepCodec.encodeVarint(payload.size.toULong())
            return tag + len + payload
        }
        fun encodeVarField(fieldNumber: Int, value: Int): ByteArray {
            val tag = ProtobufStepCodec.encodeVarint((fieldNumber shl 3).toULong())
            val v = ProtobufStepCodec.encodeVarint(value.toULong())
            return tag + v
        }
        fun encodeMapEntry(key: String, value: String): ByteArray =
            encodeLenField(1, key.encodeToByteArray()) + encodeLenField(2, value.encodeToByteArray())

        val cid = "cas-wire-132-parity"

        // 1. Binary Protobuf wire type 132: update_steps -> hidden housekeeping (never raw JSON card)
        val stepsEntry = encodeMapEntry(
            "steps",
            """[{"status":"done","title":"Add shared helpers"},{"status":"in_progress","title":"Run tests"}]""",
        )
        val updateStepsPayload = encodeLenField(1, stepsEntry) +
            encodeLenField(2, "Created At: 2026-12-06T11:45:13+08:00\nCompleted At: 2026-12-06T11:45:16+08:00\nOK".encodeToByteArray())
        val step0Bytes = encodeVarField(1, 132) + encodeVarField(4, 3) + encodeLenField(145, updateStepsPayload)

        // 2. Binary Protobuf wire type 132: update_focus -> hidden housekeeping (never raw focus card)
        val focusEntry = encodeMapEntry("focus", "Committing branch and opening PR for CI verification")
        val updateFocusPayload = encodeLenField(1, focusEntry) +
            encodeLenField(2, "Created At: 2026-12-06T11:45:13+08:00\nCompleted At: 2026-12-06T11:45:16+08:00\nOK".encodeToByteArray())
        val step1Bytes = encodeVarField(1, 132) + encodeVarField(4, 3) + encodeLenField(145, updateFocusPayload)

        // 3. Binary Protobuf wire type 132: run_command with WaitMsBeforeAsync + toolSummary + CommandLine
        val runCmdPayload = encodeLenField(1, encodeMapEntry("WaitMsBeforeAsync", "10000")) +
            encodeLenField(1, encodeMapEntry("toolSummary", "Run KMP unit tests")) +
            encodeLenField(1, encodeMapEntry("CommandLine", "./gradlew :shared:core-protocol:jvmTest"))
        val step2Bytes = encodeVarField(1, 132) + encodeVarField(4, 3) + encodeLenField(145, runCmdPayload)

        // 4. Binary Protobuf wire type 132: generic tool with WaitMsBeforeAsync + toolSummary only (no CommandLine)
        val summaryOnlyPayload = encodeLenField(1, encodeMapEntry("WaitMsBeforeAsync", "10000")) +
            encodeLenField(1, encodeMapEntry("toolSummary", "Sync Xcode project"))
        val step3Bytes = encodeVarField(1, 132) + encodeVarField(4, 3) + encodeLenField(145, summaryOnlyPayload)

        val protoResp = encodeLenField(1, step0Bytes) +
            encodeLenField(1, step1Bytes) +
            encodeLenField(1, step2Bytes) +
            encodeLenField(1, step3Bytes)

        val decoded = ProtobufStepCodec.decodeStepsResponse(protoResp, cascadeId = cid)
        assertEquals(4, decoded.size)

        assertEquals(CortexStepType.EPHEMERAL_MESSAGE, decoded[0].type)
        assertTrue(decoded[0].isInternalHousekeepingStep)
        assertFalse(decoded[0].hasRenderableChatContent)
        assertEquals(2, decoded[0].stepPlan?.totalCount)
        assertEquals(1, decoded[0].stepPlan?.completedCount)
        assertEquals("Add shared helpers", decoded[0].stepPlan?.steps?.get(0)?.title)
        assertEquals(dev.antigravity.shared.model.StepPlanStatus.DONE, decoded[0].stepPlan?.steps?.get(0)?.status)
        assertEquals(dev.antigravity.shared.model.StepPlanStatus.IN_PROGRESS, decoded[0].stepPlan?.steps?.get(1)?.status)

        assertEquals(CortexStepType.EPHEMERAL_MESSAGE, decoded[1].type)
        assertTrue(decoded[1].isInternalHousekeepingStep)
        assertFalse(decoded[1].hasRenderableChatContent)
        assertEquals("Committing branch and opening PR for CI verification", decoded[1].focusUpdate)

        assertEquals(CortexStepType.RUN_COMMAND, decoded[2].type)
        assertNull(decoded[2].rawTypeName)
        assertEquals("./gradlew :shared:core-protocol:jvmTest", decoded[2].runCommand?.commandLine)

        assertEquals(CortexStepType.GENERIC, decoded[3].type)
        assertNull(decoded[3].rawTypeName)
        assertEquals("Sync Xcode project", decoded[3].displayToolSummary)
        assertFalse(decoded[3].displayToolSummary.orEmpty().contains("WaitMsBeforeAsync"))

        // 5. JSON parity for update_steps, update_focus, and generic run_command
        val jsonUpdateFocus = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "generic",
                buildJsonObject {
                    put("toolName", "update_focus")
                    put("args", buildJsonObject { put("focus", "Verifying build") })
                }
            )
        }
        val decodedJsonFocus = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(jsonUpdateFocus, cid, 10))
        assertEquals(CortexStepType.EPHEMERAL_MESSAGE, decodedJsonFocus.type)
        assertFalse(decodedJsonFocus.hasRenderableChatContent)
        assertEquals("Verifying build", decodedJsonFocus.focusUpdate)

        val jsonUpdateSteps = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "generic",
                buildJsonObject {
                    put("toolName", "update_steps")
                    put("args", buildJsonObject { put("steps", """[{"status":"done","title":"Build"}]""") })
                }
            )
        }
        val decodedJsonSteps = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(jsonUpdateSteps, cid, 11))
        assertEquals(CortexStepType.EPHEMERAL_MESSAGE, decodedJsonSteps.type)
        assertFalse(decodedJsonSteps.hasRenderableChatContent)
        assertEquals(1, decodedJsonSteps.stepPlan?.totalCount)
        assertEquals("Build", decodedJsonSteps.stepPlan?.steps?.firstOrNull()?.title)
        assertEquals(dev.antigravity.shared.model.StepPlanStatus.DONE, decodedJsonSteps.stepPlan?.steps?.firstOrNull()?.status)

        val jsonGenericRunCmd = buildJsonObject {
            put("type", "CORTEX_STEP_TYPE_GENERIC")
            put("status", "CORTEX_STEP_STATUS_DONE")
            put(
                "generic",
                buildJsonObject {
                    put("toolCallId", "call_internal_999")
                    put(
                        "args",
                        buildJsonObject {
                            put("WaitMsBeforeAsync", "10000")
                            put("toolSummary", "Check git status")
                            put("CommandLine", "git status --short")
                        }
                    )
                }
            )
        }
        val decodedJsonCmd = assertNotNull(JsonStepAndSummaryDecoder.decodeSingleStepJson(jsonGenericRunCmd, cid, 12))
        assertEquals(CortexStepType.RUN_COMMAND, decodedJsonCmd.type)
        assertEquals("git status --short", decodedJsonCmd.runCommand?.commandLine)

        // 6. Legacy disk-cached STEP_TYPE_132 steps self-heal immediately without standalone fallback cards
        val legacyCachedSteps = CascadeStep(
            cascadeId = cid,
            stepIndex = 20,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "STEP_TYPE_132",
            fallbackSummary = """steps · [{"status":"done","title":"Unify iOS"}]""",
        )
        val legacyCachedFocus = CascadeStep(
            cascadeId = cid,
            stepIndex = 21,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "STEP_TYPE_132",
            fallbackSummary = "focus · Committing branch · Created At: 2026-12-06T11:45:13+08:00 Completed At: 2026-12-06T11:45:16+08:00 OK",
        )
        val legacyCachedParamNoise = CascadeStep(
            cascadeId = cid,
            stepIndex = 22,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "STEP_TYPE_132",
            fallbackSummary = "WaitMsBeforeAsync · 10000 · toolSummary",
        )
        val unknownFutureTool = CascadeStep(
            cascadeId = cid,
            stepIndex = 23,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "CORTEX_STEP_TYPE_FUTURE_AUDIT",
            fallbackSummary = "Completed static audit",
        )
        val emptyOpaqueStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 24,
            type = CortexStepType.UNSPECIFIED,
            status = CortexStepStatus.DONE,
            rawTypeName = "STEP_TYPE_199",
            fallbackSummary = null,
        )

        assertTrue(legacyCachedSteps.isInternalHousekeepingStep)
        assertFalse(legacyCachedSteps.hasRenderableChatContent)
        assertTrue(legacyCachedFocus.isInternalHousekeepingStep)
        assertFalse(legacyCachedFocus.hasRenderableChatContent)
        assertEquals("Ran command", legacyCachedParamNoise.displayToolSummary)
        assertFalse(emptyOpaqueStep.hasRenderableChatContent)

        val displayItems = dev.antigravity.shared.model.CascadeDisplayItem.buildDisplayItems(
            listOf(
                decoded[0], decoded[1], decoded[2], decoded[3],
                legacyCachedSteps, legacyCachedFocus, legacyCachedParamNoise, unknownFutureTool, emptyOpaqueStep,
            )
        )
        assertEquals(1, displayItems.size, "All non-waiting tool & unrecognized steps must collapse into ONE EvidenceGroup")
        val group = displayItems[0] as? dev.antigravity.shared.model.CascadeDisplayItem.EvidenceGroup
        assertNotNull(group)
        assertEquals(4, group.steps.size)
    }

    @Test
    fun testRevertToCascadeStepDesktopPreviewConversationOnlySafetyAndCloudDirectProto() = kotlinx.coroutines.test.runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        // 1. Capability registry tracks verified upstream methods (never legacy RevertConversationToStep)
        assertEquals(HostCapability.REVERT_TO_STEP, HostCapability.capabilityForMethod("RevertToCascadeStep"))
        assertEquals(HostCapability.REVERT_TO_STEP, HostCapability.capabilityForMethod("GetRevertPreview"))
        assertNull(HostCapability.capabilityForMethod("RevertConversationToStep"))

        // 2. Resilient enum decoding for RevertCodeActionType
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertEquals(
            dev.antigravity.shared.model.RevertCodeActionType.DELETE,
            json.decodeFromString(
                dev.antigravity.shared.model.RevertCodeActionType.serializer(),
                "\"CODE_REVERT_ACTION_TYPE_DELETE\"",
            ),
        )
        assertEquals(
            dev.antigravity.shared.model.RevertCodeActionType.UNSPECIFIED,
            json.decodeFromString(
                dev.antigravity.shared.model.RevertCodeActionType.serializer(),
                "\"CODE_REVERT_ACTION_TYPE_FUTURE_V99\"",
            ),
        )

        // 3. Eligibility parity (canRevertUserStep)
        val deliveredUser = dev.antigravity.shared.model.CascadeStep(
            cascadeId = "cas-1",
            stepIndex = 0,
            type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            userInput = "Fix auth bug",
        )
        assertTrue(dev.antigravity.shared.model.canRevertUserStep(deliveredUser, isCloudConversation = false))
        assertTrue(dev.antigravity.shared.model.canRevertUserStep(deliveredUser, isCloudConversation = true))
        assertFalse(
            dev.antigravity.shared.model.canRevertUserStep(
                deliveredUser.copy(isQueuedInOutbox = true),
                isCloudConversation = false,
            ),
        )
        assertFalse(
            dev.antigravity.shared.model.canRevertUserStep(
                deliveredUser.copy(status = dev.antigravity.shared.model.CortexStepStatus.ERROR),
                isCloudConversation = false,
            ),
        )
        val steerStep = deliveredUser.copy(
            deliveryStrategy = dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
        )
        assertTrue(dev.antigravity.shared.model.canRevertUserStep(steerStep, isCloudConversation = false))
        assertFalse(
            dev.antigravity.shared.model.canRevertUserStep(steerStep, isCloudConversation = true),
            "Cloud sessions must disable revert on interrupting steer steps (Antigravity Browser parity)",
        )

        // 4. Desktop GetRevertPreview + RevertToCascadeStep + safety guard against stripping conversationOnly
        val recordedDesktopBodies = mutableListOf<Pair<String, kotlinx.serialization.json.JsonObject>>()
        var rejectConversationOnlyField = false
        val desktopEngine = MockEngine { req ->
            val path = req.url.encodedPath
            val bodyObj = json.parseToJsonElement(req.body.toByteArray().decodeToString()) as kotlinx.serialization.json.JsonObject
            when {
                path.endsWith("/GetRevertPreview") -> {
                    recordedDesktopBodies.add("GetRevertPreview" to bodyObj)
                    respond(
                        content = """{"codeEditPreviews":[{"fileUri":"file:///Users/dev/app/Auth.kt","actionType":"CODE_REVERT_ACTION_TYPE_MODIFY","diff":{"lines":[{"type":"DIFF_LINE_TYPE_INSERT","text":"+ok"},{"type":"DIFF_LINE_TYPE_DELETE","text":"-bad"}]}}]}""",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/RevertToCascadeStep") -> {
                    recordedDesktopBodies.add("RevertToCascadeStep" to bodyObj)
                    if (rejectConversationOnlyField && bodyObj.containsKey("conversationOnly")) {
                        return@MockEngine respond(
                            content = """{"code":"invalid_argument","message":"unknown field \"conversationOnly\" in RevertToCascadeStepRequest"}""",
                            status = io.ktor.http.HttpStatusCode.BadRequest,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    respond(
                        content = """{"metadata":{"revertedUris":["file:///Users/dev/app/Auth.kt"]}}""",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> respond(
                    content = """{}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val desktopClient = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "host-revert-desktop",
                hostname = "MacBook Pro",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42424",
            ),
            csrfToken = "test-csrf",
            httpClientOverride = io.ktor.client.HttpClient(desktopEngine),
        )

        val preview = desktopClient.getRevertPreview(cascadeId = "cas-desktop-1", stepIndex = 1)
        assertEquals(1, preview.files.size)
        assertEquals("Auth.kt", preview.files.first().displayPath)
        assertEquals(1, preview.files.first().additions)
        assertEquals(1, preview.files.first().deletions)
        assertEquals(dev.antigravity.shared.model.RevertCodeActionType.MODIFY, preview.files.first().actionType)

        // Out-of-bounds GetRevertPreview HTTP 500 produces a clean friendly message (no raw HTTP 500 or error ID)
        val oobEngine = MockEngine { _ ->
            respond(
                content = """{"code":"internal","message":"failed to get revert preview: step_index out of bounds: 44 (error ID: 504a12f7a3bc464da15cdfb20306d42f)"}""",
                status = io.ktor.http.HttpStatusCode.InternalServerError,
                headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
            )
        }
        val oobClient = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "host-revert-oob",
                hostname = "MacBook Pro",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42425",
            ),
            csrfToken = "test-csrf",
            httpClientOverride = io.ktor.client.HttpClient(oobEngine),
        )
        val oobPreview = oobClient.getRevertPreview(cascadeId = "cas-desktop-oob", stepIndex = 44)
        assertNotNull(oobPreview.errorMessage)
        assertFalse(oobPreview.errorMessage!!.contains("HTTP 500"), "Raw HTTP 500 must not leak into Confirm Undo sheet")
        assertFalse(oobPreview.errorMessage!!.contains("error ID"), "Raw internal error ID must not leak into Confirm Undo sheet")
        assertFalse(oobPreview.errorMessage!!.contains("step_index out of bounds"), "Raw backend index error must be humanized")

        // Default conversationOnly=false omits conversationOnly field for backward compat
        desktopClient.revertConversationToStep(cascadeId = "cas-desktop-1", stepIndex = -1, conversationOnly = false)
        val firstRevertBody = recordedDesktopBodies.last().second
        assertEquals("-1", (firstRevertBody["stepIndex"] as? kotlinx.serialization.json.JsonPrimitive)?.content)
        assertFalse(firstRevertBody.containsKey("conversationOnly"))

        // Safety: when conversationOnly=true is rejected as unknown field by an older host,
        // NEVER silently strip conversationOnly and retry (would unexpectedly revert workspace files!)
        rejectConversationOnlyField = true
        val countBeforeSafeFail = recordedDesktopBodies.size
        var safeErr: AntigravityRpcError.HttpError? = null
        try {
            desktopClient.revertConversationToStep(cascadeId = "cas-desktop-1", stepIndex = 1, conversationOnly = true)
        } catch (e: AntigravityRpcError.HttpError) {
            safeErr = e
        }
        assertNotNull(safeErr)
        assertEquals(
            countBeforeSafeFail + 1,
            recordedDesktopBodies.size,
            "Must NOT retry after stripping conversationOnly=true",
        )
        assertTrue(safeErr.body.contains("conversation-only", ignoreCase = true))

        // 5. Direct Cloud OnePlatform RevertCascadeToStep binary protobuf encoding & routing + local preview
        val encodedCloudReq = DirectOnePlatformCodec.encodeRevertCascadeToStepRequest(
            conversationId = "v1/default/conversations/cas-cloud-1",
            stepIndex = -1,
            conversationOnly = true,
            requestId = "req-123",
        )
        assertTrue(encodedCloudReq.isNotEmpty())
        val offsetRef = intArrayOf(0)
        var decodedConvId: String? = null
        var decodedStepIndex: Int? = null
        var decodedConvOnly: Boolean? = null
        var decodedReqId: String? = null
        while (offsetRef[0] < encodedCloudReq.size) {
            val tag = ProtobufStepCodec.readVarint(encodedCloudReq, offsetRef) ?: break
            val fieldNum = (tag shr 3).toInt()
            val wireType = (tag and 0x07UL).toInt()
            when (wireType) {
                0 -> {
                    val value = ProtobufStepCodec.readVarint(encodedCloudReq, offsetRef) ?: break
                    if (fieldNum == 2) decodedStepIndex = value.toLong().toInt()
                    if (fieldNum == 3) decodedConvOnly = (value != 0UL)
                }
                2 -> {
                    val len = (ProtobufStepCodec.readVarint(encodedCloudReq, offsetRef) ?: break).toInt()
                    val str = encodedCloudReq.decodeToString(offsetRef[0], offsetRef[0] + len)
                    offsetRef[0] += len
                    if (fieldNum == 1) decodedConvId = str
                    if (fieldNum == 4) decodedReqId = str
                }
                else -> break
            }
        }
        assertEquals("v1/default/conversations/cas-cloud-1", decodedConvId)
        assertEquals(-1, decodedStepIndex)
        assertEquals(true, decodedConvOnly)
        assertEquals("req-123", decodedReqId)

        val cloudMethodsCalled = mutableListOf<String>()
        val cloudEngine = MockEngine { req ->
            val url = req.url.toString()
            if (url.contains("aicode.clients6.google.com") && url.endsWith("/RevertCascadeToStep")) {
                cloudMethodsCalled.add("RevertCascadeToStep")
                return@MockEngine respond(
                    content = ByteArray(0),
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/x-protobuf"),
                )
            }
            respond(
                content = """{}""",
                status = io.ktor.http.HttpStatusCode.OK,
                headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
            )
        }
        val cloudClient = AntigravityKmpRpcClient(
            host = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "cloud:aicode",
                hostname = "Antigravity",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com",
            ),
            sessionCookie = "SAPISID=test_sapisid_value; SID=test_sid",
            relayApiKey = "AI" + "zaSyTESTREVERTCLOUD000000000000000000",
            httpClientOverride = io.ktor.client.HttpClient(cloudEngine),
        )
        val cachedCloudSteps = listOf(
            deliveredUser,
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = "cas-cloud-1",
                stepIndex = 1,
                type = dev.antigravity.shared.model.CortexStepType.CODE_ACTION,
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                codeAction = dev.antigravity.shared.model.CodeActionPayload(
                    targetFileUri = "file:///workspace/src/Limiter.kt",
                    description = "Edit Limiter.kt",
                    additions = 12,
                    deletions = 4,
                ),
            ),
        )
        val cloudPreview = cloudClient.getRevertPreview(
            cascadeId = "cas-cloud-1",
            stepIndex = -1,
            cachedSteps = cachedCloudSteps,
            isCloud = true,
        )
        assertTrue(cloudPreview.isDerivedLocally)
        assertEquals(1, cloudPreview.files.size)
        assertEquals("Limiter.kt", cloudPreview.files.first().displayPath)
        assertEquals(12, cloudPreview.files.first().additions)
        assertEquals(4, cloudPreview.files.first().deletions)

        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            cloudClient.revertConversationToStep(
                cascadeId = "cas-cloud-1",
                stepIndex = -1,
                conversationOnly = true,
                isCloud = true,
            )
        }
        assertEquals(listOf("RevertCascadeToStep"), cloudMethodsCalled)
        }
    }

    @Test
    fun testForkConversationDesktopAndCloudDirectProtoAndEligibilityParity() = kotlinx.coroutines.test.runTest {
        // 1. Capability registration + resilient enum parsing
        assertEquals(HostCapability.FORK_CONVERSATION, HostCapability.capabilityForMethod("ForkConversation"))
        assertTrue(HostCapability.allRegisteredMethods.contains("ForkConversation"))
        assertEquals(
            dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE,
            dev.antigravity.shared.model.ForkConversationTarget.fromRawOrWire("FORK_TARGET_CURRENT_WORKSPACE"),
        )
        assertEquals(
            dev.antigravity.shared.model.ForkConversationTarget.NEW_WORKTREE,
            dev.antigravity.shared.model.ForkConversationTarget.fromRawOrWire("2"),
        )
        assertEquals(
            dev.antigravity.shared.model.ForkConversationTarget.UNSPECIFIED,
            dev.antigravity.shared.model.ForkConversationTarget.fromRawOrWire("FORK_TARGET_FUTURE_V99"),
        )

        // 2. Step eligibility & target options (matching Antigravity Browser 2.38.0)
        val completedAssistant = dev.antigravity.shared.model.CascadeStep(
            cascadeId = "cas-src-1",
            stepIndex = 2,
            type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "All tests passed."),
        )
        val streamingAssistant = completedAssistant.copy(status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS)
        val userStep = dev.antigravity.shared.model.CascadeStep(
            cascadeId = "cas-src-1",
            stepIndex = 0,
            type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            userInput = "Run tests",
        )
        assertTrue(dev.antigravity.shared.model.canForkAssistantStep(completedAssistant, isCloudConversation = false))
        assertFalse(dev.antigravity.shared.model.canForkAssistantStep(completedAssistant, isCloudConversation = true))
        assertFalse(dev.antigravity.shared.model.canForkAssistantStep(completedAssistant, isCloudConversation = false, isStepActivelyStreaming = true))
        assertFalse(dev.antigravity.shared.model.canForkAssistantStep(streamingAssistant, isCloudConversation = false))
        assertFalse(dev.antigravity.shared.model.canForkAssistantStep(userStep, isCloudConversation = false))
        assertEquals(
            listOf(
                dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE,
                dev.antigravity.shared.model.ForkConversationTarget.NEW_WORKTREE,
            ),
            dev.antigravity.shared.model.availableForkTargets(hasWorkspace = true),
        )
        assertEquals(
            listOf(dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE),
            dev.antigravity.shared.model.availableForkTargets(hasWorkspace = false),
        )

        // 3. Desktop Connect-RPC ForkConversation JSON payload + response + safety against stripping unknown fields
        val recordedDesktopBodies = mutableListOf<JsonObject>()
        var desktopCallCount = 0
        val desktopEngine = MockEngine { request ->
            val path = request.url.encodedPath
            val bodyObj = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            if (path.endsWith("/ForkConversation")) {
                recordedDesktopBodies.add(bodyObj)
                desktopCallCount += 1
                when (desktopCallCount) {
                    1 -> respond(
                        content = """{"newCascadeId":"cas-forked-wt","newWorkspaceUri":"file:///Users/dev/sample-svc-wt","newWorkspaceName":"sample-svc-wt","forkedAtStepIndex":2,"warnings":["Uncommitted changes were not copied."]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    2 -> respond(
                        content = """{"code":"invalid_argument","message":"unknown field \"targetForkWorkspace\" in ForkConversationRequest"}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = """{"code":"unimplemented","message":"ForkConversation not implemented"}""",
                        status = HttpStatusCode.NotImplemented,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            } else {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val desktopHost = RemoteHostInstance(
            instanceId = "demo-mac-fork",
            hostname = "demo-mac",
            version = "2.38.0",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42108",
            isOnline = true,
        )
        val desktopClient = AntigravityKmpRpcClient(
            host = desktopHost,
            csrfToken = "csrf-fork",
            httpClientOverride = HttpClient(desktopEngine),
        )

        val forked = desktopClient.forkConversation(
            sourceCascadeId = "cas-src-1",
            forkAtStepIndex = 2,
            target = dev.antigravity.shared.model.ForkConversationTarget.NEW_WORKTREE,
            sourceWorkspaceUris = listOf("file:///Users/dev/sample-svc"),
        )
        assertEquals("cas-forked-wt", forked.newCascadeId)
        assertEquals("file:///Users/dev/sample-svc-wt", forked.newWorkspaceUri)
        assertEquals("sample-svc-wt", forked.newWorkspaceName)
        assertEquals(2, forked.forkedAtStepIndex)
        assertEquals(listOf("Uncommitted changes were not copied."), forked.warnings)
        assertEquals("cas-src-1", recordedDesktopBodies[0]["sourceCascadeId"]?.jsonPrimitive?.content)
        assertEquals(2, recordedDesktopBodies[0]["forkAtStepIndex"]?.jsonPrimitive?.int)
        assertEquals("FORK_TARGET_NEW_WORKTREE", recordedDesktopBodies[0]["targetForkWorkspace"]?.jsonPrimitive?.content)

        // Unknown-field safety: must NOT strip targetForkWorkspace and retry
        val unknownFieldErr = runCatching {
            desktopClient.forkConversation(
                sourceCascadeId = "cas-src-1",
                forkAtStepIndex = 2,
                target = dev.antigravity.shared.model.ForkConversationTarget.NEW_WORKTREE,
            )
        }.exceptionOrNull()
        assertNotNull(unknownFieldErr)
        assertEquals(2, recordedDesktopBodies.size, "Must NOT strip targetForkWorkspace and issue a second request")

        // 501 UNIMPLEMENTED must record negative capability cache on the host profile
        val unimplErr = runCatching {
            desktopClient.forkConversation(
                sourceCascadeId = "cas-src-1",
                forkAtStepIndex = 2,
                target = dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE,
            )
        }.exceptionOrNull()
        assertNotNull(unimplErr)
        assertTrue(desktopClient.capabilityProfile().isMethodKnownUnsupported("ForkConversation"))

        // 4. Direct Cloud OnePlatform ForkConversation binary protobuf encoding & decoding
        val cloudReqBytes = DirectOnePlatformCodec.encodeForkConversationRequest(
            sourceConversationId = "cas-cloud-1",
            target = dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE,
            forkStepIndex = 4,
        )
        assertTrue(cloudReqBytes.isNotEmpty())
        val cloudRespBytes = DirectOnePlatformCodec.ProtoWriter().apply {
            writeStringField(1, "cas-cloud-forked-9")
            writeStringField(2, "cloud://project/demo")
            writeStringField(3, "demo-project")
            writeInt32Field(4, 4, writeIfZero = true)
            writeStringField(5, "proj-42")
            writeStringField(6, "env-7")
            writeStringField(7, "Cloned latest workspace state.")
        }.toByteArray()
        val decodedCloud = DirectOnePlatformCodec.decodeForkConversationResponse(cloudRespBytes)
        assertEquals("cas-cloud-forked-9", decodedCloud.newCascadeId)
        assertEquals("cloud://project/demo", decodedCloud.newWorkspaceUri)
        assertEquals("demo-project", decodedCloud.newWorkspaceName)
        assertEquals(4, decodedCloud.forkedAtStepIndex)
        assertEquals("proj-42", decodedCloud.newProjectId)
        assertEquals("env-7", decodedCloud.newEnvironmentId)
        assertEquals(listOf("Cloned latest workspace state."), decodedCloud.warnings)

        val cloudMethodsCalled = mutableListOf<String>()
        val cloudEngine = MockEngine { request ->
            val url = request.url.toString()
            if (url.contains("aicode.clients6.google.com") && url.endsWith("/ForkConversation")) {
                cloudMethodsCalled.add("ForkConversation")
                respond(
                    content = cloudRespBytes,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                )
            } else {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val cloudHost = RemoteHostInstance(
            instanceId = "cloud-relay",
            hostname = "Antigravity Cloud",
            version = "2.38.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com",
            isOnline = true,
        )
        val cloudClient = AntigravityKmpRpcClient(
            host = cloudHost,
            csrfToken = "csrf-cloud",
            sessionCookie = "SAPISID=test_sapisid_value; __Secure-1PAPISID=test_sapisid_value",
            relayApiKey = "test-relay-key",
            httpClientOverride = HttpClient(cloudEngine),
        )
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val cloudResult = cloudClient.forkConversation(
                sourceCascadeId = "cas-cloud-1",
                forkAtStepIndex = 4,
                target = dev.antigravity.shared.model.ForkConversationTarget.CURRENT_WORKSPACE,
                isCloud = true,
            )
            assertEquals("cas-cloud-forked-9", cloudResult.newCascadeId)
            assertEquals(4, cloudResult.forkedAtStepIndex)
        }
        assertEquals(listOf("ForkConversation"), cloudMethodsCalled)
    }
}
