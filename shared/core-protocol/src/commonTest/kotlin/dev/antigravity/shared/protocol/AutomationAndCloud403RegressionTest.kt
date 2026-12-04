package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutomationAndCloud403RegressionTest {

    private fun pbVarint(field: Int, value: Long): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) + ProtobufStepCodec.encodeVarint(value.toULong())

    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

    private fun pbStr(field: Int, text: String): ByteArray =
        pbLen(field, text.encodeToByteArray())

    private fun buildCloudConversationEntry(
        id: String,
        title: String,
        updatedEpochSec: Long,
        workspaceUri: String = "",
    ): ByteArray {
        val ts = pbVarint(1, updatedEpochSec)
        var conv = pbStr(1, title) +
            pbVarint(2, 5L) +
            pbLen(3, ts) +
            pbStr(4, id) +
            pbVarint(5, 1L)
        if (workspaceUri.isNotEmpty()) {
            conv += pbLen(9, pbStr(1, workspaceUri))
        }
        return conv
    }

    @Test
    fun testLocalDesktopSummaryWithEmptyWorkspacesAndUuidProjectIdStaysLocalAndFiltersSoftDeleted() {
        val localProjUuid = "11111111-2222-3333-4444-555555555555"
        val payload = buildJsonObject {
            put("summary", "Evening Hydration Reminder")
            put("stepCount", 4)
            put("status", "CASCADE_RUN_STATUS_IDLE")
            put("projectId", localProjUuid)
            put("workspaces", buildJsonArray {})
        }

        val decoded = JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
            cascadeId = "local-auto-run-01",
            value = payload,
            forceCloud = false,
            originInstanceUuid = "mac-dev-01",
            originHostName = "dev-mac",
        )

        assertNotNull(decoded)
        assertFalse(decoded.isCloud, "Local Desktop summary without workspace URI must remain local")
        assertNull(decoded.cloudProjectId, "Local Desktop project UUID must never leak into cloudProjectId")
        assertEquals(localProjUuid, decoded.localProjectId)
        assertEquals("", decoded.workspaceUri, "Must not fabricate cloud://<uuid> URI for local summary")
        assertEquals("Recents", decoded.projectSlug, "Raw project UUID must not leak into projectSlug")
        assertEquals("", decoded.branchName)
        assertFalse(AntigravityCloudDetector.isCloudWorkspaceUri(decoded.workspaceUri))

        // Soft-deleted summaries (`deleted`, `isDeleted`, `is_deleted`) must be excluded
        for (flag in listOf("deleted", "isDeleted", "is_deleted")) {
            val deletedPayload = buildJsonObject {
                put("summary", "Deleted Reminder")
                put("stepCount", 3)
                put("status", "CASCADE_RUN_STATUS_IDLE")
                put(flag, JsonPrimitive(true))
            }
            assertNull(
                JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                    cascadeId = "deleted-$flag",
                    value = deletedPayload,
                    forceCloud = false,
                ),
                "Summary with $flag=true must be hidden",
            )
        }

        // Unmatched ephemeral UUID workspace path in Direct OnePlatform response falls back cleanly to Recents
        val listResp = pbLen(
            1,
            buildCloudConversationEntry(
                id = "projects/demo-proj/locations/global/conversations/cid-ephemeral-1",
                title = "Cloud Reminder",
                updatedEpochSec = 1_740_000_500L,
                workspaceUri = "file:///workspace/$localProjUuid",
            ),
        )
        val page = DirectOnePlatformCodec.decodeListConversationsResponse(listResp)
        assertEquals(1, page.summaries.size)
        assertEquals("Recents", page.summaries[0].projectSlug)
        assertEquals("", page.summaries[0].workspaceUri)
    }

    @Test
    fun testCloudGetConversation403ThrowsHttpErrorNotUnauthorizedWhile401StillThrowsUnauthorized() = runTest {
        withContext(Dispatchers.Default) {
            var getConvStatus = HttpStatusCode.Forbidden
            var listNextPageToken = "page-token-2"
            val cloudCid = "projects/demo-proj/locations/global/conversations/cid-deleted-403"
            val pb403Status = pbVarint(1, 7L) + pbStr(2, "The caller does not have permission")
            val pb401Status = pbVarint(1, 16L) + pbStr(2, "Request had invalid authentication credentials.")

            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                when {
                    request.url.host == "aicode.clients6.google.com" && method == "ListConversations" -> {
                        var body = pbLen(
                            1,
                            buildCloudConversationEntry(
                                id = "projects/demo-proj/locations/global/conversations/cid-healthy-1",
                                title = "Healthy Cloud Chat",
                                updatedEpochSec = 1_740_000_500L,
                            ),
                        )
                        if (listNextPageToken.isNotEmpty()) {
                            body += pbStr(2, listNextPageToken)
                        }
                        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    request.url.host == "aicode.clients6.google.com" &&
                        (method == "GetConversation" || method == "SendUserCascadeMessage") -> {
                        val payload = if (getConvStatus == HttpStatusCode.Unauthorized) pb401Status else pb403Status
                        respond(payload, getConvStatus, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    request.url.host == "aicode.clients6.google.com" -> {
                        respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "mac-dev-01",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/mac-dev-01",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.directCloudRetryBaseDelayMs = 0L

            // 1. Even before session verification, GetConversation 403 throws HttpError(403), NOT Unauthorized
            val err403 = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, isCloud = true)
            }
            assertEquals(403, err403.statusCode)
            val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(err403)
            assertTrue(formatted.contains("no longer accessible"), "Unexpected formatted 403: $formatted")
            assertFalse(formatted.startsWith("HTTP 403:"), "Must not double-prefix already formatted 403 message")
            assertFalse(formatted.contains("Unauthorized"), "Must not mislabel resource 403 as Unauthorized")

            // 2. Federated sync propagates `hasMoreCloudPages` accurately from `nextPageToken`
            val pagedSync = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertTrue(pagedSync.cloudSucceeded)
            assertTrue(pagedSync.hasMoreCloudPages, "Non-empty nextPageToken must report hasMoreCloudPages=true")

            listNextPageToken = ""
            val finalSync = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                includeJetboxSnapshot = false,
            )
            assertTrue(finalSync.cloudSucceeded)
            assertFalse(finalSync.hasMoreCloudPages, "Empty nextPageToken must report hasMoreCloudPages=false")

            // 3. Once session is verified, SendUserCascadeMessage 403 also throws HttpError(403), NOT Unauthorized
            val send403 = assertFailsWith<AntigravityRpcError.HttpError> {
                client.sendUserCascadeMessage(
                    cascadeId = cloudCid,
                    message = "Ping deleted chat",
                    modelId = "MODEL_PLACEHOLDER_M37",
                    isCloud = true,
                )
            }
            assertEquals(403, send403.statusCode)

            // 4. Genuine HTTP 401 UNAUTHENTICATED still throws Unauthorized
            getConvStatus = HttpStatusCode.Unauthorized
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.fetchAllTrajectorySteps(cascadeId = cloudCid, isCloud = true)
            }
        }
    }
}
