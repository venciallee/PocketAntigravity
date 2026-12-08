package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitFileStatusLetter
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.content.ByteArrayContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurnDiffProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildDiffLinesFromContentsProducesHunksAndCounts() {
        val original = (1..12).joinToString("\n") { "line $it" }
        val modified = buildString {
            for (i in 1..12) {
                when (i) {
                    2 -> appendLine("line 2 updated")
                    11 -> {
                        appendLine("line 11")
                        appendLine("line 11.5 added")
                    }
                    else -> appendLine("line $i")
                }
            }
        }

        val built = FilePatchDiff.buildDiffLinesFromContents(original, modified, contextLines = 2)
        assertEquals(2, built.additions)
        assertEquals(1, built.deletions)
        assertEquals(GitFileStatusLetter.MODIFIED, built.statusLetter)
        assertTrue(built.firstHunkHeader.startsWith("@@ "))
        val hunks = built.lines.filter { it.kind == DiffLine.Kind.HUNK_HEADER }
        assertEquals(2, hunks.size, "Separated edits should produce two hunks")
        assertTrue(built.lines.any { it.kind == DiffLine.Kind.DELETION && it.text == "line 2" })
        assertTrue(built.lines.any { it.kind == DiffLine.Kind.ADDITION && it.text == "line 2 updated" })
        assertTrue(built.lines.any { it.kind == DiffLine.Kind.ADDITION && it.text == "line 11.5 added" })

        val addedFile = FilePatchDiff.buildDiffLinesFromContents("", "a\nb\n")
        assertEquals(GitFileStatusLetter.ADDED, addedFile.statusLetter)
        assertEquals(2, addedFile.additions)
        assertEquals(0, addedFile.deletions)

        val deletedFile = FilePatchDiff.buildDiffLinesFromContents("x\ny\n", "")
        assertEquals(GitFileStatusLetter.DELETED, deletedFile.statusLetter)
        assertEquals(0, deletedFile.additions)
        assertEquals(2, deletedFile.deletions)

        val unchanged = FilePatchDiff.buildDiffLinesFromContents("same\n", "same\n")
        assertTrue(unchanged.lines.isEmpty())
        assertEquals(0, unchanged.additions)
        assertEquals(0, unchanged.deletions)
    }

    @Test
    fun getTurnDiffCallsGetTrajectoryFileDiffsWithConversationIdAndParsesContents() = runTest {
        withContext(Dispatchers.Default) {
            val recordedMethods = mutableListOf<String>()
            val recordedBodies = mutableListOf<JsonObject>()
            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                recordedMethods.add(method)
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                recordedBodies.add(json.parseToJsonElement(bodyText) as JsonObject)
                assertEquals("GetTrajectoryFileDiffs", method)
                respond(
                    content = """
                        {
                          "diffs": [
                            {
                              "uri": "file:///Users/dev/workspace/sample-svc/src/App.kt",
                              "originalContent": "val x = 1\nval y = 2\n",
                              "modifiedContent": "val x = 1\nval y = 3\nval z = 4\n",
                              "isArtifactFile": false,
                              "isKnowledgeFile": false,
                              "isNoop": false
                            },
                            {
                              "uri": "file:///Users/dev/brain/plan.md",
                              "originalContent": "old",
                              "modifiedContent": "new",
                              "isArtifactFile": true
                            },
                            {
                              "uri": "file:///Users/dev/workspace/sample-svc/src/Noop.kt",
                              "originalContent": "same",
                              "modifiedContent": "same",
                              "isNoop": true
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
            val client = makeDirectHostClient(engine)
            val diffs = client.getTurnDiff("cas-1234", mode = DiffCompareMode.TURN)

            assertEquals(listOf("GetTrajectoryFileDiffs"), recordedMethods)
            assertEquals("cas-1234", recordedBodies.first()["conversationId"]?.jsonPrimitive?.content)
            assertFalse(recordedBodies.first().containsKey("cascadeId"))
            assertFalse(recordedBodies.first().containsKey("compareMode"))
            assertFalse(recordedBodies.first().containsKey("turnNumber"))

            assertEquals(1, diffs.size, "Artifact and noop entries must be filtered out")
            assertEquals("file:///Users/dev/workspace/sample-svc/src/App.kt", diffs.first().filePath)
            assertEquals(2, diffs.first().additions)
            assertEquals(1, diffs.first().deletions)
            assertTrue(diffs.first().lines.any { it.kind == DiffLine.Kind.ADDITION && it.text == "val z = 4" })
        }
    }

    @Test
    fun getTurnDiffFallsBackToUpstreamGetTurnDiffFileDiffsMapWhenTrajectoryDiffsUnimplemented() = runTest {
        withContext(Dispatchers.Default) {
            val recordedMethods = mutableListOf<String>()
            val recordedBodies = mutableListOf<JsonObject>()
            val engine = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                recordedMethods.add(method)
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString() ?: "{}"
                recordedBodies.add(json.parseToJsonElement(bodyText) as JsonObject)
                when (method) {
                    "GetTrajectoryFileDiffs" -> respond(
                        content = """{"code":"unimplemented","message":"unknown method GetTrajectoryFileDiffs"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    "GetTurnDiff" -> respond(
                        content = """
                            {
                              "fileDiffs": {
                                "file:///Users/dev/workspace/sample-svc/main.go": {
                                  "additions": 1,
                                  "deletions": 1,
                                  "originalContents": "const v = 1\n",
                                  "modifiedContents": "const v = 2\n",
                                  "isArtifactFile": false
                                },
                                "file:///Users/dev/brain/task.md": {
                                  "additions": 3,
                                  "deletions": 0,
                                  "originalContents": "",
                                  "modifiedContents": "a\nb\nc\n",
                                  "isArtifactFile": true
                                }
                              },
                              "totalAdditions": 1,
                              "totalDeletions": 1
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> respond("unexpected", HttpStatusCode.InternalServerError)
                }
            }
            val client = makeDirectHostClient(engine)
            val diffs = client.getTurnDiff("cas-5678")

            assertEquals(listOf("GetTrajectoryFileDiffs", "GetTurnDiff"), recordedMethods)
            assertEquals("cas-5678", recordedBodies[1]["conversationId"]?.jsonPrimitive?.content)
            assertFalse(recordedBodies[1].containsKey("cascadeId"))
            assertFalse(recordedBodies[1].containsKey("compareMode"))

            assertEquals(1, diffs.size)
            assertEquals("file:///Users/dev/workspace/sample-svc/main.go", diffs.first().filePath)
            assertEquals(1, diffs.first().additions)
            assertEquals(1, diffs.first().deletions)
            assertTrue(diffs.first().lines.any { it.kind == DiffLine.Kind.ADDITION && it.text == "const v = 2" })
            assertTrue(diffs.first().lines.any { it.kind == DiffLine.Kind.DELETION && it.text == "const v = 1" })
        }
    }

    @Test
    fun directOnePlatformGetTurnDiffProtobufRoundTrip() {
        val reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
            conversationId = "conv-cloud-42",
            stepIndex = 7,
            statsOnly = false,
        )
        assertTrue(reqBytes.isNotEmpty())
        assertTrue(reqBytes.decodeToString().contains("conv-cloud-42"))

        // Build a valid GetTurnDiffResponse protobuf:
        // field 1 (map entry): #1 key = "file:///Users/dev/workspace/sample-svc/a.swift",
        //                      #2 value = FileDiffData(#1=2, #2=1, #3="old\n", #4="new1\nnew2\n", #5=false)
        // field 2: total_additions = 2
        // field 3: total_deletions = 1
        // field 5: turn_start_index = 4
        // field 6: turn_end_index_exclusive = 9
        fun varint(v: Int): ByteArray {
            val out = mutableListOf<Byte>()
            var n = v
            while (true) {
                if ((n and 0x7F.inv()) == 0) {
                    out.add(n.toByte())
                    break
                }
                out.add(((n and 0x7F) or 0x80).toByte())
                n = n ushr 7
            }
            return out.toByteArray()
        }
        fun tag(fn: Int, wt: Int): ByteArray = varint((fn shl 3) or wt)
        fun strField(fn: Int, s: String): ByteArray {
            val b = s.encodeToByteArray()
            return tag(fn, 2) + varint(b.size) + b
        }
        fun bytesField(fn: Int, b: ByteArray): ByteArray = tag(fn, 2) + varint(b.size) + b
        fun intField(fn: Int, v: Int): ByteArray = tag(fn, 0) + varint(v)

        val fileDiffData = intField(1, 2) +
            intField(2, 1) +
            strField(3, "old\n") +
            strField(4, "new1\nnew2\n") +
            intField(5, 0)
        val entry = strField(1, "file:///Users/dev/workspace/sample-svc/a.swift") +
            bytesField(2, fileDiffData)
        val respBytes = bytesField(1, entry) +
            intField(2, 2) +
            intField(3, 1) +
            intField(5, 4) +
            intField(6, 9)

        val decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(respBytes)
        assertEquals(2, decoded.totalAdditions)
        assertEquals(1, decoded.totalDeletions)
        assertEquals(4, decoded.turnStartIndex)
        assertEquals(9, decoded.turnEndIndexExclusive)
        assertEquals(1, decoded.fileDiffs.size)
        val file = decoded.fileDiffs.first()
        assertEquals("file:///Users/dev/workspace/sample-svc/a.swift", file.uri)
        assertEquals(2, file.additions)
        assertEquals(1, file.deletions)
        assertEquals("old\n", file.originalContents)
        assertEquals("new1\nnew2\n", file.modifiedContents)
        assertFalse(file.isArtifactFile)
    }

    private fun makeDirectHostClient(engine: MockEngine): AntigravityKmpRpcClient =
        AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
}
