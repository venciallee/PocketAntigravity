package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteFolderPickerProtocolTest {

    private val testHost = RemoteHostInstance(
        instanceId = "host-demo-1",
        hostname = "dev-workstation",
        endpointUrl = "http://127.0.0.1:42100",
        channel = RemoteConnectionChannel.DIRECT_HOST,
    )

    @Test
    fun pathUtilsNormalizesPosixWindowsAndEncodedUris() {
        assertEquals("file:///Users/dev/my%20app", RemoteFolderPathUtils.pathToFileUri("/Users/dev/my app"))
        assertEquals("/Users/dev/my app", RemoteFolderPathUtils.fileUriToPath("file:///Users/dev/my%20app"))

        assertEquals("file:///C:/Users/dev/repo", RemoteFolderPathUtils.pathToFileUri("C:\\Users\\dev\\repo"))
        assertEquals("C:\\Users\\dev\\repo", RemoteFolderPathUtils.fileUriToPath("file:///C:/Users/dev/repo"))

        assertEquals("/Users", RemoteFolderPathUtils.parentPath("/Users/dev"))
        assertEquals("/", RemoteFolderPathUtils.parentPath("/Users"))
        assertNull(RemoteFolderPathUtils.parentPath("/"))
        assertEquals("C:\\Users", RemoteFolderPathUtils.parentPath("C:\\Users\\dev"))
        assertEquals("C:\\", RemoteFolderPathUtils.parentPath("C:\\Users"))
        assertNull(RemoteFolderPathUtils.parentPath("C:\\"))

        assertEquals("/Users/dev/new-proj", RemoteFolderPathUtils.joinChildPath("/Users/dev", "new-proj"))
        assertEquals("/new-proj", RemoteFolderPathUtils.joinChildPath("/", "new-proj"))
        assertEquals("C:\\Users\\new-proj", RemoteFolderPathUtils.joinChildPath("C:\\Users", "new-proj"))

        assertNull(RemoteFolderPathUtils.validateFolderName("sample-svc"))
        assertNotNull(RemoteFolderPathUtils.validateFolderName(""))
        assertNotNull(RemoteFolderPathUtils.validateFolderName(".."))
        assertNotNull(RemoteFolderPathUtils.validateFolderName("a/b"))
        assertNotNull(RemoteFolderPathUtils.validateFolderName("a\\b"))

        val crumbs = RemoteFolderPathUtils.breadcrumbs("/Users/dev/workspace")
        assertEquals(listOf("/", "Users", "dev", "workspace"), crumbs.map { it.label })
        assertEquals(listOf("/", "/Users", "/Users/dev", "/Users/dev/workspace"), crumbs.map { it.path })
    }

    @Test
    fun directoryBrowserRpcsListFilterStatAndCreateFolders() = runTest {
        val seenMethods = mutableListOf<String>()
        val engine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast("/")
            seenMethods += method
            val reqJson = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
            when (method) {
                "GetLocalUserInfo" -> respond(
                    content = """{"username":"dev","homeDirUri":"file:///Users/dev","machineType":"darwin"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "ReadDir" -> {
                    assertEquals("file:///Users/dev", reqJson["uri"]?.jsonPrimitive?.content)
                    respond(
                        content = """
                        {
                          "entries": [
                            {"uri":"file:///Users/dev/.config","fileType":"FILE_TYPE_DIRECTORY"},
                            {"uri":"file:///Users/dev/README.md","fileType":"FILE_TYPE_FILE"},
                            {"uri":"file:///Users/dev/workspace","fileType":2},
                            {"uri":"file:///Users/dev/Desktop","fileType":"FILE_TYPE_DIRECTORY"},
                            {"uri":"file:///Users/dev","fileType":"FILE_TYPE_DIRECTORY"}
                          ]
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                "StatUri" -> {
                    val uri = reqJson["uri"]?.jsonPrimitive?.content.orEmpty()
                    if (uri.endsWith("/missing")) {
                        respond(
                            content = """{"code":"not_found","message":"no such file or directory"}""",
                            status = HttpStatusCode.NotFound,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        respond(
                            content = """{"fileType":"FILE_TYPE_DIRECTORY","normalizedUri":"$uri"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                "CreateDirectory" -> {
                    assertEquals("file:///Users/dev/workspace/new-app", reqJson["uri"]?.jsonPrimitive?.content)
                    respond(
                        content = """{}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> respond(
                    content = """{"code":"unimplemented","message":"unknown method"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val client = AntigravityKmpRpcClient(host = testHost, httpClientOverride = HttpClient(engine))
        val home = client.fetchRemoteHomeDirectory()
        assertEquals("/Users/dev", home)

        val entries = client.readRemoteDirectory("/Users/dev")
        // Non-hidden sorted first (Desktop, workspace), then hidden (.config); files & self excluded
        assertEquals(listOf("Desktop", "workspace", ".config"), entries.map { it.name })
        assertFalse(entries[0].isHidden)
        assertTrue(entries[2].isHidden)

        val existing = client.resolveRemotePathStat("/Users/dev/workspace")
        assertTrue(existing.exists)
        assertTrue(existing.isDirectory)

        val missing = client.resolveRemotePathStat("/Users/dev/missing")
        assertFalse(missing.exists)
        assertFalse(missing.isDirectory)
        // Missing path 404 (not_found) must NOT negative-cache StatUri as unimplemented
        val existingAgain = client.resolveRemotePathStat("/Users/dev/workspace")
        assertTrue(existingAgain.exists)

        val created = client.createRemoteDirectory("/Users/dev/workspace/new-app")
        assertEquals("/Users/dev/workspace/new-app", created)
        assertEquals(
            listOf("GetLocalUserInfo", "ReadDir", "StatUri", "StatUri", "StatUri", "CreateDirectory"),
            seenMethods,
        )
    }

    @Test
    fun desktopCreateProjectUsesUpstreamCreateProjectAndFallsBackOnUnimplemented() = runTest {
        var capturedCreateProjectBody: String? = null
        val upstreamEngine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast("/")
            val bodyStr = request.body.toByteArray().decodeToString()
            if (method == "CreateProject") {
                capturedCreateProjectBody = bodyStr
                respond(
                    content = """{"project":{"id":"proj-local-42","name":"sample-svc"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = """{"code":"unimplemented"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val upstreamClient = AntigravityKmpRpcClient(host = testHost, httpClientOverride = HttpClient(upstreamEngine))
        val created = upstreamClient.createProjectWorkspace(
            NewProjectDraft(
                runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO,
                projectName = "sample-svc",
                targetHostId = "host-demo-1",
                targetHostName = "dev-workstation",
                localFolderPath = "/Users/dev/workspace/sample-svc",
            ),
        )
        assertEquals("proj-local-42", created.id)
        assertEquals("proj-local-42", created.localProjectId)
        assertEquals("file:///Users/dev/workspace/sample-svc", created.workspaceUri)
        val parsed = Json.parseToJsonElement(assertNotNull(capturedCreateProjectBody)).jsonObject
        assertEquals("BACKEND_TYPE_LOCAL", parsed["backend"]?.jsonPrimitive?.content)
        val resources = parsed["project"]?.jsonObject?.get("projectResources")?.jsonObject?.get("resources")?.jsonArray
        assertEquals("file:///Users/dev/workspace/sample-svc", resources?.firstOrNull()?.jsonObject?.get("folderUri")?.jsonPrimitive?.content)

        // Legacy Companion Bridge fallback when CreateProject returns 501
        val calledMethods = mutableListOf<String>()
        val legacyEngine = MockEngine { request ->
            val method = request.url.encodedPath.substringAfterLast("/")
            calledMethods += method
            when (method) {
                "CreateProject" -> respond(
                    content = """{"code":"unimplemented","message":"not implemented"}""",
                    status = HttpStatusCode.NotImplemented,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "CreateProjectWorkspace" -> respond(
                    content = """{"ok":true,"workspaceUri":"file:///Users/dev/workspace/legacy-app","name":"legacy-app"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val legacyClient = AntigravityKmpRpcClient(host = testHost, httpClientOverride = HttpClient(legacyEngine))
        val legacyCreated = legacyClient.createProjectWorkspace(
            NewProjectDraft(
                runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO,
                projectName = "legacy-app",
                targetHostName = "dev-workstation",
                localFolderPath = "/Users/dev/workspace/legacy-app",
            ),
        )
        assertEquals("file:///Users/dev/workspace/legacy-app", legacyCreated.workspaceUri)
        assertEquals(listOf("CreateProject", "CreateProjectWorkspace"), calledMethods)
    }
}
