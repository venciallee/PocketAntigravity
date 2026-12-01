package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.GitHubPullRequestInfo
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.Throws

/**
 * Shared KMP live GitHub Pull Request status resolver used by both iOS and Android.
 *
 * Queries GitHub's REST API (`GET /repos/{owner}/{repo}/pulls/{number}`) so PR pills and
 * Conversation Overview show live `OPEN` / `DRAFT` / `MERGED` / `CLOSED` state instead of a
 * stale hardcoded `OPEN` placeholder.
 *
 * - Deduplicates concurrent in-flight lookups per canonical `owner/repo#number`.
 * - Uses short TTL for mutable (`OPEN` / `DRAFT`) PRs and longer TTL for terminal (`MERGED` / `CLOSED`) PRs.
 * - Gracefully handles private repos (`404`) and API rate limits (`403` / `429`) without
 *   fabricating a false `OPEN` status.
 */
public class GitHubPullRequestStatusClient(
    private val httpClientOverride: HttpClient? = null,
    private val nowMs: () -> Long = ::currentTimeMillis,
    private val baseApiUrl: String = "https://api.github.com",
    private val requestTimeoutMs: Long = 8_000L,
) {
    private data class CacheEntry(
        val info: GitHubPullRequestInfo?,
        val fetchedAtMs: Long,
        val ttlMs: Long,
    ) {
        fun isFresh(now: Long): Boolean = (now - fetchedAtMs) < ttlMs
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<GitHubPullRequestInfo?>>()
    private var rateLimitedUntilMs: Long = 0L

    private val lazyClient: HttpClient by lazy {
        httpClientOverride ?: createPlatformHttpClient(
            endpointHost = "api.github.com",
            config = TlsEngineConfig(
                allowLocalSelfSignedTofu = false,
                bypassProxyForLocalHosts = false,
                requestTimeoutMs = requestTimeoutMs,
                connectTimeoutMs = 5_000L,
            ),
        )
    }

    public fun cachedStatus(pr: GitHubPullRequestInfo): GitHubPullRequestInfo? {
        return cache[pr.canonicalKey]?.info
    }

    /**
     * Invalidates cached entries that may have changed state (e.g., `OPEN`, `DRAFT`, `UNKNOWN`,
     * negative cache entries, or explicitly marked keys after the user opened a PR in browser).
     */
    public suspend fun invalidateMutableEntries(extraKeys: Set<String> = emptySet()) {
        mutex.withLock {
            val normalizedExtras = extraKeys.map { it.lowercase() }.toSet()
            val keysToRemove = cache.entries.mapNotNull { (key, entry) ->
                val state = entry.info?.normalizedState
                val isMutable = state == null || state == "OPEN" || state == "DRAFT" || state == "UNKNOWN"
                if (isMutable || key in normalizedExtras) key else null
            }
            keysToRemove.forEach { cache.remove(it) }
        }
    }

    @Throws(Throwable::class)
    public suspend fun resolveAll(
        pullRequests: List<GitHubPullRequestInfo>,
        forceRefresh: Boolean = false,
    ): List<GitHubPullRequestInfo> {
        if (pullRequests.isEmpty()) return emptyList()
        return coroutineScope {
            pullRequests.map { pr ->
                async {
                    resolveSingle(pr, forceRefresh = forceRefresh) ?: pr
                }
            }.awaitAll()
        }
    }

    @Throws(Throwable::class)
    public suspend fun resolveSingle(
        pr: GitHubPullRequestInfo,
        forceRefresh: Boolean = false,
    ): GitHubPullRequestInfo? {
        val ownerRepo = pr.resolvedOwnerRepo
        if (ownerRepo.isBlank() || !ownerRepo.contains('/') || pr.number <= 0) {
            return null
        }
        val key = pr.canonicalKey
        val now = nowMs()

        var waiter: CompletableDeferred<GitHubPullRequestInfo?>? = null
        var ownedDeferred: CompletableDeferred<GitHubPullRequestInfo?>? = null

        mutex.withLock {
            if (!forceRefresh) {
                cache[key]?.let { entry ->
                    if (entry.isFresh(now)) {
                        return entry.info
                    }
                }
            }
            if (now < rateLimitedUntilMs) {
                return cache[key]?.info
            }
            val existing = inFlight[key]
            if (existing != null) {
                waiter = existing
            } else {
                val created = CompletableDeferred<GitHubPullRequestInfo?>()
                inFlight[key] = created
                ownedDeferred = created
            }
        }

        if (waiter != null) {
            return waiter!!.await()
        }

        val deferred = ownedDeferred ?: return null
        val result: GitHubPullRequestInfo? = try {
            fetchFromGitHubApi(ownerRepo = ownerRepo, fallback = pr)
        } catch (c: CancellationException) {
            mutex.withLock { inFlight.remove(key) }
            deferred.cancel(c)
            throw c
        } catch (_: Throwable) {
            null
        }

        val completedAt = nowMs()
        mutex.withLock {
            inFlight.remove(key)
            if (result != null) {
                val ttl = ttlForState(result.normalizedState)
                cache[key] = CacheEntry(info = result, fetchedAtMs = completedAt, ttlMs = ttl)
            } else if (completedAt >= rateLimitedUntilMs) {
                // Keep any previously known real state if transient fetch failed; otherwise negative-cache briefly.
                val existingKnown = cache[key]?.info
                cache[key] = CacheEntry(
                    info = existingKnown,
                    fetchedAtMs = completedAt,
                    ttlMs = NEGATIVE_CACHE_TTL_MS,
                )
            }
        }
        deferred.complete(result ?: cache[key]?.info)
        return result ?: cache[key]?.info
    }

    private suspend fun fetchFromGitHubApi(
        ownerRepo: String,
        fallback: GitHubPullRequestInfo,
    ): GitHubPullRequestInfo? = withContext(Dispatchers.Default) {
        val base = baseApiUrl.trimEnd('/')
        val endpoint = "$base/repos/$ownerRepo/pulls/${fallback.number}"
        val response = withTimeoutOrNull(requestTimeoutMs) {
            lazyClient.get(endpoint) {
                header("Accept", "application/vnd.github+json")
                header("User-Agent", "PocketAntigravity")
                header("X-GitHub-Api-Version", "2022-11-28")
            }
        } ?: return@withContext null

        val statusCode = response.status.value
        if (statusCode == 403 || statusCode == 429) {
            val remaining = response.headers["X-RateLimit-Remaining"]?.trim()
            if (statusCode == 429 || remaining == "0") {
                val resetSec = response.headers["X-RateLimit-Reset"]?.trim()?.toLongOrNull()
                val resetMs = if (resetSec != null && resetSec > 0L) {
                    resetSec * 1_000L
                } else {
                    nowMs() + RATE_LIMIT_FALLBACK_BACKOFF_MS
                }
                mutex.withLock {
                    rateLimitedUntilMs = maxOf(rateLimitedUntilMs, resetMs)
                }
            }
            return@withContext null
        }

        if (statusCode !in 200..299) {
            return@withContext null
        }

        val body = withTimeoutOrNull(requestTimeoutMs) { response.bodyAsText() } ?: return@withContext null
        parseGitHubPullRequestResponse(
            body = body,
            ownerRepo = ownerRepo,
            fallback = fallback,
        )
    }

    internal fun parseGitHubPullRequestResponse(
        body: String,
        ownerRepo: String,
        fallback: GitHubPullRequestInfo,
    ): GitHubPullRequestInfo? {
        val obj = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Throwable) {
            null
        } ?: return null

        val rawState = (obj["state"] as? JsonPrimitive)?.contentOrNull
        val mergedFlag = (obj["merged"] as? JsonPrimitive)?.booleanOrNull == true
        val mergedAt = (obj["merged_at"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val draftFlag = (obj["draft"] as? JsonPrimitive)?.booleanOrNull == true
        val normalizedState = GitHubPullRequestInfo.normalizeState(
            rawState = rawState,
            merged = mergedFlag || mergedAt != null,
            draft = draftFlag,
        )

        val title = (obj["title"] as? JsonPrimitive)?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallback.title
        val htmlUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallback.url
        val additions = (obj["additions"] as? JsonPrimitive)?.intOrNull ?: fallback.additions
        val deletions = (obj["deletions"] as? JsonPrimitive)?.intOrNull ?: fallback.deletions

        return GitHubPullRequestInfo(
            number = fallback.number,
            title = title,
            url = htmlUrl,
            state = normalizedState,
            checksStatus = fallback.checksStatus,
            ownerRepo = ownerRepo,
            additions = additions,
            deletions = deletions,
        )
    }

    public fun close() {
        if (httpClientOverride == null) {
            runCatching { lazyClient.close() }
        }
    }

    public companion object {
        public const val MUTABLE_STATE_TTL_MS: Long = 30_000L
        public const val TERMINAL_STATE_TTL_MS: Long = 600_000L
        public const val NEGATIVE_CACHE_TTL_MS: Long = 180_000L
        public const val RATE_LIMIT_FALLBACK_BACKOFF_MS: Long = 300_000L

        internal fun ttlForState(normalizedState: String): Long = when (normalizedState) {
            "MERGED", "CLOSED" -> TERMINAL_STATE_TTL_MS
            else -> MUTABLE_STATE_TTL_MS
        }
    }
}
