package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.GitHubPullRequestInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GitHubPullRequestStatusClientTest {

    @Test
    fun resolvesMergedDraftClosedAndOpenStatesFromGitHubApi() = runTest {
        var now = 1_000_000L
        var requestCount = 0
        val engine = MockEngine { request ->
            requestCount += 1
            val path = request.url.encodedPath
            when {
                path.endsWith("/repos/venciallee/PocketAntigravity/pulls/111") -> respond(
                    content = """{"state":"closed","merged":true,"merged_at":"2026-11-30T16:06:11Z","draft":false,"title":"fix(voice): remove bar","html_url":"https://github.com/venciallee/PocketAntigravity/pull/111","additions":12,"deletions":34}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/repos/venciallee/PocketAntigravity/pulls/112") -> respond(
                    content = """{"state":"open","merged":false,"draft":true,"title":"wip draft","html_url":"https://github.com/venciallee/PocketAntigravity/pull/112"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/repos/venciallee/PocketAntigravity/pulls/113") -> respond(
                    content = """{"state":"closed","merged":false,"merged_at":null,"draft":false,"title":"closed without merge","html_url":"https://github.com/venciallee/PocketAntigravity/pull/113"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/repos/private/repo/pulls/9") -> respond(
                    content = """{"message":"Not Found"}""",
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond(
                    content = """{"state":"open","merged":false,"draft":false,"title":"open pr"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = GitHubPullRequestStatusClient(
            httpClientOverride = HttpClient(engine),
            nowMs = { now },
        )

        val merged = client.resolveSingle(
            GitHubPullRequestInfo(
                number = 111,
                title = "Pull Request #111",
                url = "https://github.com/venciallee/PocketAntigravity/pull/111",
                state = "UNKNOWN",
                checksStatus = "",
                ownerRepo = "venciallee/PocketAntigravity",
            ),
        )
        assertNotNull(merged)
        assertEquals("MERGED", merged.state)
        assertEquals("fix(voice): remove bar", merged.title)
        assertEquals(12, merged.additions)
        assertEquals(34, merged.deletions)

        val draft = client.resolveSingle(
            GitHubPullRequestInfo(
                number = 112,
                title = "Pull Request #112",
                url = "https://github.com/venciallee/PocketAntigravity/pull/112",
                state = "UNKNOWN",
                ownerRepo = "venciallee/PocketAntigravity",
            ),
        )
        assertNotNull(draft)
        assertEquals("DRAFT", draft.state)

        val closed = client.resolveSingle(
            GitHubPullRequestInfo(
                number = 113,
                title = "Pull Request #113",
                url = "https://github.com/venciallee/PocketAntigravity/pull/113",
                state = "UNKNOWN",
                ownerRepo = "venciallee/PocketAntigravity",
            ),
        )
        assertNotNull(closed)
        assertEquals("CLOSED", closed.state)

        // Private repo 404 must not fabricate OPEN
        val privatePr = client.resolveSingle(
            GitHubPullRequestInfo(
                number = 9,
                title = "Pull Request #9",
                url = "https://github.com/private/repo/pull/9",
                state = "UNKNOWN",
                ownerRepo = "private/repo",
            ),
        )
        assertNull(privatePr)
        assertEquals(4, requestCount)
    }

    @Test
    fun refreshesOpenPrToMergedAfterTtlOrForegroundInvalidation() = runTest {
        var now = 2_000_000L
        var isMergedOnServer = false
        var calls = 0
        val engine = MockEngine {
            calls += 1
            val body = if (isMergedOnServer) {
                """{"state":"closed","merged":true,"merged_at":"2026-11-30T16:10:00Z","title":"PR #111"}"""
            } else {
                """{"state":"open","merged":false,"draft":false,"title":"PR #111"}"""
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = GitHubPullRequestStatusClient(
            httpClientOverride = HttpClient(engine),
            nowMs = { now },
        )
        val input = GitHubPullRequestInfo(
            number = 111,
            title = "Pull Request #111",
            url = "https://github.com/venciallee/PocketAntigravity/pull/111",
            state = "UNKNOWN",
            ownerRepo = "venciallee/PocketAntigravity",
        )

        val first = client.resolveSingle(input)
        assertEquals("OPEN", first?.state)
        assertEquals(1, calls)

        // Cached within TTL
        now += 10_000L
        val cached = client.resolveSingle(input)
        assertEquals("OPEN", cached?.state)
        assertEquals(1, calls)

        // User merges PR in browser and returns to foreground -> invalidateMutableEntries clears OPEN cache
        isMergedOnServer = true
        client.invalidateMutableEntries(extraKeys = setOf(input.canonicalKey))
        val afterForeground = client.resolveSingle(input)
        assertEquals("MERGED", afterForeground?.state)
        assertEquals(2, calls)
    }

    @Test
    fun respectsGitHubRateLimitHeaderWithoutSpammingRequests() = runTest {
        var now = 3_000_000L
        var calls = 0
        val engine = MockEngine {
            calls += 1
            respond(
                content = """{"message":"API rate limit exceeded"}""",
                status = HttpStatusCode.Forbidden,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    "X-RateLimit-Remaining" to listOf("0"),
                    "X-RateLimit-Reset" to listOf(((now + 60_000L) / 1000L).toString()),
                ),
            )
        }
        val client = GitHubPullRequestStatusClient(
            httpClientOverride = HttpClient(engine),
            nowMs = { now },
        )
        val input = GitHubPullRequestInfo(
            number = 42,
            title = "Pull Request #42",
            url = "https://github.com/venciallee/PocketAntigravity/pull/42",
            state = "UNKNOWN",
            ownerRepo = "venciallee/PocketAntigravity",
        )

        assertNull(client.resolveSingle(input))
        assertEquals(1, calls)

        // Subsequent request during backoff window does not hit network
        now += 10_000L
        assertNull(client.resolveSingle(input, forceRefresh = true))
        assertEquals(1, calls)
    }
}
