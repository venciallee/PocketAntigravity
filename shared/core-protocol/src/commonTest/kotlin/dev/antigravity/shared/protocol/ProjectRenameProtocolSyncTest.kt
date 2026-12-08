package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectRenameProtocolSyncTest {

    private fun encodeJspbProxyResponse(jsonPayload: String): String {
        val b64 = jsonPayload.encodeToByteArray().toByteString().base64()
        return """["$b64",[["content-type","application/json"]]]"""
    }

    @Test
    fun federatedSyncReconcilesRenamedLocalProjectViaAuthoritativeReadProject() = runTest {
        withContext(Dispatchers.Default) {
        val hostUuid = "mac-rename-sync-01"
        val projectId = "11111111-2222-4333-8444-555555555555"
        val validKey = "AI" + "zaSyVALIDKEY0000000000000000000000000"

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$hostUuid",["MacBook-Dev","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val parsed = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                    val rpcPath = (parsed[1] as JsonPrimitive).content
                    val innerJson = CloudRelayJspbCodec.decodeBase64Flexible((parsed[2] as JsonPrimitive).content)
                        ?.decodeToString()
                        .orEmpty()
                    when (rpcPath.substringAfterLast('/')) {
                        "GetWorkspaceInfos" -> respond(
                            // Desktop currently has the renamed folder open, without explicit localProjectId
                            content = encodeJspbProxyResponse(
                                """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/workspace/NewApp","displayName":"NewApp","activeBranch":"main"}]}""",
                            ),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                        "GetAllCascadeTrajectories" -> respond(
                            // Historical conversation still stores pre-rename workspaceFolderAbsoluteUri,
                            // while sharing the same stable local projectId.
                            content = encodeJspbProxyResponse(
                                """
                                {
                                  "trajectorySummaries": {
                                    "cas-new-1": {
                                      "summary": "Post-rename conversation",
                                      "stepCount": 3,
                                      "status": "CASCADE_RUN_STATUS_IDLE",
                                      "lastModifiedTime": "2026-04-12T12:00:00Z",
                                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/workspace/NewApp"}],
                                      "trajectoryMetadata": {"projectId": "$projectId"}
                                    },
                                    "cas-old-1": {
                                      "summary": "Pre-rename historical conversation",
                                      "stepCount": 12,
                                      "status": "CASCADE_RUN_STATUS_IDLE",
                                      "lastModifiedTime": "2026-04-11T10:00:00Z",
                                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/workspace/OldApp"}],
                                      "trajectoryMetadata": {"projectId": "$projectId"}
                                    }
                                  }
                                }
                                """.trimIndent(),
                            ),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                        "ListProjects" -> respond(
                            content = encodeJspbProxyResponse("""{"projectIds":["$projectId"]}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                        "ReadProject" -> {
                            val reqObj = Json.parseToJsonElement(innerJson) as JsonObject
                            val pid = (reqObj["id"] as JsonPrimitive).content
                            respond(
                                content = encodeJspbProxyResponse(
                                    """{"project":{"id":"$pid","name":"NewApp","projectResources":{"resources":[{"gitFolder":{"folderUri":"file:///Users/dev/workspace/NewApp","gitBranch":"main"}}]}}}""",
                                ),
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
                hostname = "MacBook-Dev",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = validKey,
            httpClientOverride = HttpClient(engine),
        )
        client.resolveCloudRelayInstance()

        val result = client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh = true,
            targetInstanceUuid = hostUuid,
            includeLocal = true,
            includeCloud = false,
            includeJetboxSnapshot = false,
        )

        assertEquals(1, result.workspaces.size)
        assertEquals("NewApp", result.workspaces.single().displayName)
        assertEquals("file:///Users/dev/workspace/NewApp", result.workspaces.single().workspaceUri)
        assertEquals(projectId, result.workspaces.single().localProjectId)

        val oldConv = result.summaries.first { it.cascadeId == "cas-old-1" }
        val newConv = result.summaries.first { it.cascadeId == "cas-new-1" }
        assertEquals("NewApp", oldConv.projectSlug, "Historical summary must adopt renamed project name")
        assertEquals("file:///Users/dev/workspace/NewApp", oldConv.workspaceUri)
        assertEquals(projectId, oldConv.localProjectId)
        assertEquals("NewApp", newConv.projectSlug)
        assertTrue(result.summaries.none { it.projectSlug == "OldApp" })
        }
    }
}
