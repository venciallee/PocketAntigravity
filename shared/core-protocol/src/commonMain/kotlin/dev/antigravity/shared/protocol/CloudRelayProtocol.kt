package dev.antigravity.shared.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * Connection lifecycle state reported by `ApiService/ListInstances` (JSPB field 3).
 */
@Serializable
public enum class RelayInstanceStatus(public val rawCode: Int) {
    UNKNOWN(0),
    CONNECTED(1),
    DISCONNECTED(2),
    IDLE(3);

    public val isReachable: Boolean
        get() = this == CONNECTED || this == IDLE

    public val badgeText: String
        get() = when (this) {
            CONNECTED -> "Online"
            IDLE -> "Idle"
            DISCONNECTED -> "Offline"
            UNKNOWN -> "Unknown"
        }

    public companion object {
        public fun fromRawCode(code: Int): RelayInstanceStatus =
            entries.firstOrNull { it.rawCode == code } ?: UNKNOWN
    }
}

/**
 * Metadata for a Desktop or Cloud Antigravity instance registered on Google Cloud Relay.
 */
@Serializable
public data class RelayInstanceInfo(
    public val uuid: String,
    public val name: String,
    public val version: String = "v2.32.0",
    public val supportsChunking: Boolean = true,
    public val status: RelayInstanceStatus = RelayInstanceStatus.CONNECTED,
    public val updatedAtEpochMs: Long? = null,
) {
    public val id: String get() = uuid

    public fun matches(rawIdentifier: String): Boolean {
        val needle = rawIdentifier.trim().lowercase()
        if (needle.isEmpty()) return false
        val uuidLower = uuid.lowercase()
        val nameLower = name.lowercase()
        if (uuidLower == needle || nameLower == needle) return true
        return needle.length >= 8 && (uuidLower.startsWith(needle) || nameLower.startsWith(needle))
    }

    public fun sameHostFamily(rawIdentifier: String): Boolean {
        val needle = rawIdentifier.trim().lowercase()
        val candidate = name.trim().lowercase()
        if (needle.isEmpty() || candidate.isEmpty()) return false
        if (matches(needle)) return true

        val lhsParts = needle.split('-').filter { it.isNotEmpty() }
        val rhsParts = candidate.split('-').filter { it.isNotEmpty() }
        if (lhsParts.isEmpty() || rhsParts.isEmpty()) return false

        val commonSegments = mutableListOf<String>()
        for (i in 0 until minOf(lhsParts.size, rhsParts.size)) {
            if (lhsParts[i] == rhsParts[i]) commonSegments.add(lhsParts[i]) else break
        }
        if (commonSegments.size >= 2 && commonSegments.joinToString("-").length >= 7) {
            return true
        }
        val genericPrefixes = setOf("antigravity", "localhost", "macbook", "desktop", "workspace")
        val first = commonSegments.firstOrNull()
        return commonSegments.size == 1 && first != null && first.length >= 8 && first !in genericPrefixes
    }
}

/**
 * Computes Google `SAPISIDHASH` / `SAPISID1PHASH` / `SAPISID3PHASH` authorization headers
 * and builds required `devtools_jetski_boq_api_proto.ApiService` gRPC-Web / JSPB headers.
 */
public object SapisidHashGenerator {
    public const val DEFAULT_ORIGIN: String = "https://antigravity.google.com"
    public const val API_SERVICE_PREFIX: String = "/\$rpc/devtools_jetski_boq_api_proto.ApiService"
    public const val REMOTE_AGENT_PROXY_SERVICE_PREFIX: String = "/\$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService"
    public const val AICODE_PROD_FIRST_PARTY_ORIGIN: String = "https://aicode.clients6.google.com"
    public const val AICODE_STAGING_FIRST_PARTY_ORIGIN: String = "https://staging-aicode-googleapis.sandbox.google.com"
    public const val AICODE_AUTOPUSH_FIRST_PARTY_ORIGIN: String = "https://autopush-aicode-googleapis.sandbox.google.com"
    public const val RELAY_API_KEY_ENV_VAR_NAME: String = "ANTIGRAVITY_RELAY_API_KEY"
    public const val ANTIGRAVITY_TEST_HEADER_NAME: String = "x-antigravity-test-72e4dd1c-e8ae-4e97-873b-c3d3a01b735d"
    public const val MOBILE_REMOTE_USER_AGENT: String =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    /**
     * Resolves the Google OnePlatform first-party `aicode` origin (`aicode.clients6.google.com`)
     * matching Chrome Remote Control's `AICODE_ORIGINS` mapping for direct Cloud conversation RPCs.
     * Loopback origins return themselves so local mock servers and unit tests can intercept cleanly.
     */
    public fun aicodeFirstPartyOrigin(relayOrigin: String): String? {
        val normalized = normalizeOrigin(relayOrigin)
        if (isLoopbackOrigin(normalized)) {
            return normalized
        }
        val schemeEnd = normalized.indexOf("://")
        val afterScheme = if (schemeEnd >= 0) normalized.substring(schemeEnd + 3) else normalized
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringBefore(':').lowercase()
        if (host.isEmpty()) return null
        if (host.contains("staging")) return AICODE_STAGING_FIRST_PARTY_ORIGIN
        if (host.contains("autopush")) return AICODE_AUTOPUSH_FIRST_PARTY_ORIGIN
        if (host == "antigravity.google.com" || host.endsWith(".antigravity.google.com")) {
            return AICODE_PROD_FIRST_PARTY_ORIGIN
        }
        return null
    }

    private val configServiceApiKeyRegex = Regex(
        """ConfigService\.API_KEY\s*=\s*["'](AIza[0-9A-Za-z_-]{35})["']""",
        RegexOption.IGNORE_CASE,
    )
    private val contextualApiKeyRegex = Regex(
        """(?:x-goog-api-key|WIu0Nc|QrtxK|P10xbc|apiKey|api_key|webApiKey)["']?\s*[:=]\s*["'](AIza[0-9A-Za-z_-]{35})["']""",
        RegexOption.IGNORE_CASE,
    )
    private val googleWebApiKeyRegex = Regex("""(?<![0-9A-Za-z_-])(AIza[0-9A-Za-z_-]{35})(?![0-9A-Za-z_-])""")
    private val metaNameFirstRegex = Regex(
        """<meta\b[^>]*\bname\s*=\s*["']antigravity-relay-api-key["'][^>]*\bcontent\s*=\s*["']([A-Za-z0-9_.\-]{8,128})["']""",
        RegexOption.IGNORE_CASE,
    )
    private val metaContentFirstRegex = Regex(
        """<meta\b[^>]*\bcontent\s*=\s*["']([A-Za-z0-9_.\-]{8,128})["'][^>]*\bname\s*=\s*["']antigravity-relay-api-key["']""",
        RegexOption.IGNORE_CASE,
    )
    private val explicitHeaderJsonRegex = Regex(
        """["']x-goog-api-key["']\s*[:=]\s*["']([A-Za-z0-9_.\-]{8,128})["']""",
        RegexOption.IGNORE_CASE,
    )
    private val explicitConfigKeyRegex = Regex(
        """(?:"apiKey"|'apiKey'|apiKey|"x-goog-api-key"|'x-goog-api-key'|"SNlM0e"|'SNlM0e')\s*[:=]\s*["']([^"'\s]{16,128})["']""",
        RegexOption.IGNORE_CASE,
    )
    private val scriptSrcRegex = Regex(
        """<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val modulePreloadHrefRegex = Regex(
        """<link\b[^>]*\brel\s*=\s*["'](?:modulepreload|preload)["'][^>]*\bhref\s*=\s*["']([^"']+\.m?js(?:\?[^"']*)?)["']""",
        RegexOption.IGNORE_CASE,
    )
    private val modulePreloadHrefFirstRegex = Regex(
        """<link\b[^>]*\bhref\s*=\s*["']([^"']+\.m?js(?:\?[^"']*)?)["'][^>]*\brel\s*=\s*["'](?:modulepreload|preload)["']""",
        RegexOption.IGNORE_CASE,
    )

    public fun isLoopbackOrigin(rawOrigin: String): Boolean {
        val normalized = normalizeOrigin(rawOrigin)
        val authority = normalized.substringAfter("://", "")
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']').lowercase() + "]"
        } else {
            authority.substringBefore(':').lowercase()
        }
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }

    private fun isNonRelayThirdPartyKeyContext(sourceText: String, matchStart: Int, matchEnd: Int): Boolean {
        val prefixStart = (matchStart - 48).coerceAtLeast(0)
        val prefix = sourceText.substring(prefixStart, matchStart).lowercase()
        if (prefix.contains("configservice.api_key")) return false
        if (prefix.contains("feedback_oneplatform_api_key") ||
            prefix.contains("feedback_api_key") ||
            prefix.contains("firebase")
        ) {
            return true
        }
        val suffixEnd = (matchEnd + 140).coerceAtMost(sourceText.length)
        val suffix = sourceText.substring(matchEnd, suffixEnd).lowercase()
        return suffix.contains("authdomain") ||
            suffix.contains("messagingsenderid") ||
            suffix.contains("firebaseapp.com")
    }

    public fun extractAllWebApiKeys(sourceText: String): List<String> {
        if (sourceText.isBlank()) return emptyList()
        val ordered = linkedSetOf<String>()
        val excludedNonRelayKeys = mutableSetOf<String>()

        fun collect(regex: Regex, filterThirdParty: Boolean) {
            for (match in regex.findAll(sourceText)) {
                val group = match.groups[1] ?: continue
                val value = group.value.trim()
                if (value.isEmpty()) continue
                if (filterThirdParty && isNonRelayThirdPartyKeyContext(sourceText, group.range.first, group.range.last + 1)) {
                    excludedNonRelayKeys.add(value)
                    continue
                }
                if (value !in excludedNonRelayKeys) {
                    ordered.add(value)
                }
            }
        }

        // 0. Exact Antigravity Angular `ConfigService.API_KEY` (highest priority)
        collect(configServiceApiKeyRegex, filterThirdParty = false)
        // 1. Contextual Google Boq/Wiz config keys (excluding Feedback & Firebase SDK keys)
        collect(contextualApiKeyRegex, filterThirdParty = true)
        // 2. Standalone 39-char Google web API keys (excluding Feedback & Firebase SDK keys)
        collect(googleWebApiKeyRegex, filterThirdParty = true)
        // 3. Explicit relay metadata tags & test/mock config keys
        collect(metaNameFirstRegex, filterThirdParty = false)
        collect(metaContentFirstRegex, filterThirdParty = false)
        collect(explicitHeaderJsonRegex, filterThirdParty = false)
        collect(explicitConfigKeyRegex, filterThirdParty = true)
        return ordered.toList()
    }

    public fun extractWebApiKey(sourceText: String): String? =
        extractAllWebApiKeys(sourceText).firstOrNull()

    public fun extractBootstrapScriptUrls(
        html: String,
        baseUrl: String,
        limit: Int = 12,
    ): List<String> {
        if (html.isBlank() || limit <= 0) return emptyList()
        val normalizedBase = baseUrl.trim()
        val baseOrigin = normalizeOrigin(normalizedBase)
        val baseScheme = baseOrigin.substringBefore("://", "https")
        val baseAuthority = baseOrigin.substringAfter("://", "")
        val baseHost = baseAuthority.substringBefore(':').lowercase()
        val basePathDir = run {
            val afterOrigin = normalizedBase.removePrefix(baseOrigin)
            val pathOnly = afterOrigin.substringBefore('?').substringBefore('#')
            if (pathOnly.isEmpty() || pathOnly == "/") "/" else pathOnly.substringBeforeLast('/') + "/"
        }

        val seen = linkedSetOf<String>()
        val prioritized = mutableListOf<String>()
        val secondary = mutableListOf<String>()

        val allMatches = sequence {
            yieldAll(scriptSrcRegex.findAll(html))
            yieldAll(modulePreloadHrefRegex.findAll(html))
            yieldAll(modulePreloadHrefFirstRegex.findAll(html))
        }

        for (match in allMatches) {
            val rawSrc = match.groupValues.getOrNull(1)?.trim()?.replace("&amp;", "&").orEmpty()
            if (rawSrc.isEmpty()) continue
            val resolved = when {
                rawSrc.startsWith("https://", ignoreCase = true) || rawSrc.startsWith("http://", ignoreCase = true) -> rawSrc
                rawSrc.startsWith("//") -> "$baseScheme:$rawSrc"
                rawSrc.startsWith("/") -> "$baseOrigin$rawSrc"
                else -> "$baseOrigin$basePathDir$rawSrc"
            }
            val resolvedOrigin = normalizeOrigin(resolved)
            val host = resolvedOrigin.substringAfter("://", "").substringBefore(':').lowercase()
            val isTrustedHost = (baseHost.isNotEmpty() && host == baseHost) ||
                host == "google.com" ||
                host.endsWith(".google.com") ||
                host == "gstatic.com" ||
                host.endsWith(".gstatic.com") ||
                host.endsWith(".googleusercontent.com")
            if (!isTrustedHost) continue
            if (!seen.add(resolved)) continue

            val lowerPathAndQuery = resolved.removePrefix(resolvedOrigin).lowercase()
            val isPriorityBundle = lowerPathAndQuery.contains("antigravity") ||
                lowerPathAndQuery.contains("jetski") ||
                lowerPathAndQuery.contains("boq") ||
                lowerPathAndQuery.contains("/_/") ||
                lowerPathAndQuery.contains("main") ||
                lowerPathAndQuery.contains("app") ||
                lowerPathAndQuery.contains("bundle") ||
                lowerPathAndQuery.contains("chunk") ||
                lowerPathAndQuery.contains("bootstrap")
            if (isPriorityBundle) {
                prioritized.add(resolved)
            } else {
                secondary.add(resolved)
            }
        }
        return (prioritized + secondary).take(limit)
    }

    public fun isInvalidApiKeyError(statusCode: Int, responseBody: String): Boolean {
        if (statusCode != 400 && statusCode != 403) return false
        val lower = responseBody.lowercase()
        return lower.contains("api_key_invalid") ||
            lower.contains("api_key_service_blocked") ||
            lower.contains("api_key_http_referrer_blocked") ||
            lower.contains("api key not valid") ||
            lower.contains("api key expired") ||
            lower.contains("invalid api key") ||
            lower.contains("missing a valid api key") ||
            lower.contains("unregistered callers") ||
            lower.contains("x-goog-api-key") ||
            lower.contains("requests to this api") ||
            lower.contains("are blocked") ||
            lower.contains("keyinvalid")
    }

    /**
     * Safe, non-secret diagnostic summary of which Google auth cookie names are present (never exposes values).
     */
    public fun summarizeCookieNames(rawCookieHeader: String): String {
        val trimmed = rawCookieHeader.trim()
        if (trimmed.isEmpty()) return "none"
        if (trimmed.lowercase().startsWith("bearer ") || trimmed.startsWith("ya29.")) return "bearer"
        val cookies = parseCookies(trimmed)
        val interesting = listOf(
            "SAPISID",
            "__Secure-1PAPISID",
            "__Secure-3PAPISID",
            "SID",
            "__Secure-1PSID",
            "__Secure-3PSID",
            "OSID",
            "__Secure-OSID",
            "SIDCC",
            "__Secure-1PSIDCC",
            "__Secure-1PSIDTS",
        )
        val present = interesting.filter { cookies.containsKey(it) }
            .map { it.removePrefix("__Secure-") }
        return "n=${cookies.size}[${present.joinToString(",")}]"
    }

    public fun parseCookies(rawCookieHeader: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var cleaned = rawCookieHeader.trim()
        if (cleaned.lowercase().startsWith("cookie:")) {
            cleaned = cleaned.drop("cookie:".length).trim()
        }
        for (part in cleaned.split(';')) {
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) continue
            val key = trimmed.substring(0, eqIdx).trim()
            val value = trimmed.substring(eqIdx + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    /**
     * Strict first-party Google session & continuity cookie allowlist matching Chrome Remote Control.
     * Drops unrelated analytics/ad cookies (`_ga`, `_gid`, `OTZ`, `NID`, `AEC`, `SOCS`) and rejects
     * OAuth `Bearer` / `ya29.` / `1//` tokens so only standard browser session cookies are transmitted.
     */
    public val GOOGLE_AUTH_COOKIE_ALLOWLIST: Set<String> = setOf(
        "SID",
        "HSID",
        "SSID",
        "APISID",
        "SAPISID",
        "__Secure-1PSID",
        "__Secure-3PSID",
        "__Secure-1PAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PSIDTS",
        "__Secure-3PSIDTS",
        "__Secure-1PSIDCC",
        "__Secure-3PSIDCC",
        "SIDCC",
        "OSID",
        "__Secure-OSID",
        "LSID",
        "__Host-GAPS",
        "__Host-1PLSID",
        "__Host-3PLSID",
    )

    public fun sanitizeGoogleRelayCookieHeader(rawCookieHeader: String): String {
        val trimmed = rawCookieHeader.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        if (lower.startsWith("bearer ") || trimmed.startsWith("ya29.") || trimmed.startsWith("1//")) {
            return ""
        }
        val parsed = parseCookies(trimmed)
        if (parsed.isEmpty()) return ""
        val filtered = parsed.entries.filter { (name, value) ->
            name in GOOGLE_AUTH_COOKIE_ALLOWLIST &&
                value.isNotEmpty() &&
                !value.startsWith("ya29.") &&
                !value.startsWith("1//")
        }
        return filtered.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /**
     * Merges a hardware-encrypted fallback cookie header with the live browser Cookie Jar header
     * (`WKWebsiteDataStore` / `CookieManager`), strictly enforcing `GOOGLE_AUTH_COOKIE_ALLOWLIST`
     * and giving precedence to `liveCookieHeader` so rotated `SIDCC` / `__Secure-1PSIDTS` values win
     * while preserving allowlisted session cookies across OS / WebKit process restarts.
     */
    public fun mergeRelayCookieHeaders(
        fallbackCookieHeader: String,
        liveCookieHeader: String,
    ): String {
        val sanitizedFallback = sanitizeGoogleRelayCookieHeader(fallbackCookieHeader)
        val sanitizedLive = sanitizeGoogleRelayCookieHeader(liveCookieHeader)
        if (sanitizedFallback.isEmpty()) return sanitizedLive
        if (sanitizedLive.isEmpty()) return sanitizedFallback
        val merged = linkedMapOf<String, String>()
        for ((k, v) in parseCookies(sanitizedFallback)) {
            if (k in GOOGLE_AUTH_COOKIE_ALLOWLIST && v.isNotEmpty()) {
                merged[k] = v
            }
        }
        for ((k, v) in parseCookies(sanitizedLive)) {
            if (k in GOOGLE_AUTH_COOKIE_ALLOWLIST && v.isNotEmpty()) {
                merged[k] = v
            }
        }
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    private val setCookieAttributeNames: Set<String> = setOf(
        "expires",
        "max-age",
        "domain",
        "path",
        "samesite",
        "priority",
    )

    private fun isValidCookieNameToken(candidate: String): Boolean {
        if (candidate.isEmpty()) return false
        for (ch in candidate) {
            val isTokenChar = ch in 'A'..'Z' ||
                ch in 'a'..'z' ||
                ch in '0'..'9' ||
                ch in "!#$%&'*+-.^_`|~"
            if (!isTokenChar) return false
        }
        return candidate.lowercase() !in setCookieAttributeNames
    }

    /**
     * Splits a single or comma-folded HTTP `Set-Cookie` header (such as Apple Foundation / Ktor Darwin
     * `NSHTTPURLResponse.allHeaderFields` joining multiple `Set-Cookie` headers with `, `) into individual
     * `Set-Cookie` directives without splitting on commas inside `Expires=Wed, 21-Oct-2026 ...` dates.
     */
    public fun splitFoldedSetCookieHeader(rawHeader: String): List<String> {
        val trimmed = rawHeader.trim()
        if (trimmed.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var segmentStart = 0
        var i = 0
        val len = trimmed.length
        while (i < len) {
            if (trimmed[i] == ',') {
                var nextStart = i + 1
                while (nextStart < len && trimmed[nextStart] == ' ') {
                    nextStart += 1
                }
                val semiIdx = trimmed.indexOf(';', startIndex = nextStart).let { if (it < 0) len else it }
                val nextCommaIdx = trimmed.indexOf(',', startIndex = nextStart).let { if (it < 0) len else it }
                val bound = minOf(semiIdx, nextCommaIdx)
                val eqIdx = trimmed.indexOf('=', startIndex = nextStart)
                val looksLikeNewCookie = eqIdx in (nextStart + 1) until bound &&
                    isValidCookieNameToken(trimmed.substring(nextStart, eqIdx).trim())
                if (looksLikeNewCookie) {
                    val piece = trimmed.substring(segmentStart, i).trim()
                    if (piece.isNotEmpty()) {
                        result.add(piece)
                    }
                    segmentStart = nextStart
                    i = nextStart
                    continue
                }
            }
            i += 1
        }
        val tail = trimmed.substring(segmentStart).trim()
        if (tail.isNotEmpty()) {
            result.add(tail)
        }
        return result
    }

    private val httpDateMonthMap: Map<String, Int> = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4,
        "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private val httpCookieDateRegex = Regex(
        """(?i)(?:[a-z]{3,9},?\s+)?(\d{1,2})[\s-]+([a-z]{3})[\s-]+(\d{2,4})\s+(\d{1,2}):(\d{2}):(\d{2})\s*(?:GMT|UTC)?""",
    )

    /**
     * Parses RFC 6265 / RFC 1123 / RFC 850 HTTP cookie `Expires=` UTC dates
     * (e.g. `Sat, 04-Dec-2027 08:00:00 GMT` or `Sat, 04 Dec 2027 08:00:00 GMT`)
     * into Unix epoch milliseconds without platform locale/timezone dependencies.
     */
    public fun parseHttpCookieDateEpochMs(rawDate: String): Long? {
        val m = httpCookieDateRegex.find(rawDate.trim()) ?: return null
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = httpDateMonthMap[m.groupValues[2].lowercase()] ?: return null
        val rawYear = m.groupValues[3].toIntOrNull() ?: return null
        val year = when {
            rawYear in 0..69 -> 2000 + rawYear
            rawYear in 70..99 -> 1900 + rawYear
            rawYear >= 1970 -> rawYear
            else -> return null
        }
        val hour = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        val second = m.groupValues[6].toIntOrNull() ?: return null
        if (day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null

        // Howard Hinnant days_from_civil algorithm (exact UTC Gregorian calendar -> Unix epoch days).
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val doy = (153L * (month + if (month > 2) -3 else 9) + 2L) / 5L + day - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        val daysSinceEpoch = era * 146097L + doe - 719468L
        val epochSeconds = daysSinceEpoch * 86_400L + hour * 3_600L + minute * 60L + second
        return epochSeconds * 1_000L
    }

    /**
     * Extracts the earliest future expiry timestamp (epoch ms) across allowlisted Google auth cookies
     * carried in `Set-Cookie` headers (handling comma-folded headers, RFC 6265 `Max-Age` precedence,
     * and ignoring deletion directives). Returns `null` when no auth cookie specifies an expiry.
     */
    public fun earliestAuthCookieExpiryEpochMs(
        setCookieHeaders: List<String>,
        nowEpochMs: Long = currentTimeMillis(),
    ): Long? {
        if (setCookieHeaders.isEmpty()) return null
        var earliest: Long? = null
        val expandedHeaders = setCookieHeaders.flatMap(::splitFoldedSetCookieHeader)
        for (rawSetCookie in expandedHeaders) {
            val segments = rawSetCookie.split(';')
            val nameVal = segments.firstOrNull()?.trim().orEmpty()
            val eqIdx = nameVal.indexOf('=')
            if (eqIdx <= 0) continue
            val name = nameVal.substring(0, eqIdx).trim()
            val value = nameVal.substring(eqIdx + 1).trim()
            if (name !in GOOGLE_AUTH_COOKIE_ALLOWLIST) continue
            if (value.isEmpty() || value.equals("deleted", ignoreCase = true)) continue

            var maxAgeSeconds: Long? = null
            var expiresEpochMs: Long? = null
            for (attr in segments.drop(1)) {
                val trimmedAttr = attr.trim()
                val attrEq = trimmedAttr.indexOf('=')
                if (attrEq <= 0) continue
                val attrName = trimmedAttr.substring(0, attrEq).trim().lowercase()
                val attrVal = trimmedAttr.substring(attrEq + 1).trim()
                when (attrName) {
                    "max-age" -> maxAgeSeconds = attrVal.toLongOrNull()
                    "expires" -> expiresEpochMs = parseHttpCookieDateEpochMs(attrVal)
                }
            }
            val effectiveExpiry = when {
                maxAgeSeconds != null -> if (maxAgeSeconds <= 0L) null else nowEpochMs + maxAgeSeconds * 1_000L
                expiresEpochMs != null -> if (expiresEpochMs <= nowEpochMs) null else expiresEpochMs
                else -> null
            }
            if (effectiveExpiry != null && (earliest == null || effectiveExpiry < earliest)) {
                earliest = effectiveExpiry
            }
        }
        return earliest
    }

    /**
     * Applies `Set-Cookie` rotation headers returned by `antigravity.google.com` or `aicode.clients6.google.com`
     * (such as rolling `SIDCC`, `__Secure-1PSIDCC`, `__Secure-3PSIDCC`, `__Secure-1PSIDTS`, `__Secure-3PSIDTS`),
     * handling both unfolded lists and Ktor Darwin comma-folded `Set-Cookie` strings.
     */
    public fun applySetCookieHeaders(
        currentCookieHeader: String,
        setCookieHeaders: List<String>,
    ): String {
        if (setCookieHeaders.isEmpty()) return sanitizeGoogleRelayCookieHeader(currentCookieHeader)
        val merged = linkedMapOf<String, String>()
        for ((k, v) in parseCookies(currentCookieHeader)) {
            if (k in GOOGLE_AUTH_COOKIE_ALLOWLIST) merged[k] = v
        }
        val expandedHeaders = setCookieHeaders.flatMap(::splitFoldedSetCookieHeader)
        for (rawSetCookie in expandedHeaders) {
            val segments = rawSetCookie.split(';')
            val nameVal = segments.firstOrNull()?.trim().orEmpty()
            val eqIdx = nameVal.indexOf('=')
            if (eqIdx <= 0) continue
            val name = nameVal.substring(0, eqIdx).trim()
            val value = nameVal.substring(eqIdx + 1).trim()
            if (name !in GOOGLE_AUTH_COOKIE_ALLOWLIST) continue
            val isDeletion = value.isEmpty() ||
                value.equals("deleted", ignoreCase = true) ||
                segments.drop(1).any { attr ->
                    val cleanAttr = attr.trim().lowercase()
                    cleanAttr.startsWith("max-age=0") || cleanAttr.startsWith("max-age=-")
                }
            if (isDeletion) {
                merged.remove(name)
            } else {
                merged[name] = value
            }
        }
        return merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    public fun hasRequiredGoogleAuthCookies(rawCookieOrToken: String): Boolean {
        val trimmed = rawCookieOrToken.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.lowercase().startsWith("bearer ") || trimmed.startsWith("ya29.") || trimmed.startsWith("1//")) {
            return false
        }
        val cookies = parseCookies(trimmed)
        val hasApiSid = cookies.containsKey("SAPISID") ||
            cookies.containsKey("__Secure-1PAPISID") ||
            cookies.containsKey("__Secure-3PAPISID")
        val hasSid = cookies.containsKey("SID") ||
            cookies.containsKey("__Secure-1PSID") ||
            cookies.containsKey("__Secure-3PSID")
        return hasApiSid && (hasSid || cookies.isNotEmpty())
    }

    public fun computeAuthorizationHeader(
        cookieHeader: String,
        origin: String = DEFAULT_ORIGIN,
        timestampSeconds: Long,
    ): String? {
        val trimmed = cookieHeader.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.lowercase().startsWith("bearer ") || trimmed.startsWith("ya29.") || trimmed.startsWith("1//")) {
            return null
        }

        val normalizedOrigin = normalizeOrigin(origin)
        val cookies = parseCookies(trimmed)
        val schemes = mutableListOf<String>()

        cookies["SAPISID"]?.takeIf { it.isNotEmpty() }?.let { sapisid ->
            val digest = sha1Hex("$timestampSeconds $sapisid $normalizedOrigin")
            schemes.add("SAPISIDHASH ${timestampSeconds}_$digest")
        }
        cookies["__Secure-1PAPISID"]?.takeIf { it.isNotEmpty() }?.let { p1 ->
            val digest = sha1Hex("$timestampSeconds $p1 $normalizedOrigin")
            schemes.add("SAPISID1PHASH ${timestampSeconds}_$digest")
        }
        cookies["__Secure-3PAPISID"]?.takeIf { it.isNotEmpty() }?.let { p3 ->
            val digest = sha1Hex("$timestampSeconds $p3 $normalizedOrigin")
            schemes.add("SAPISID3PHASH ${timestampSeconds}_$digest")
        }
        return if (schemes.isEmpty()) null else schemes.joinToString(" ")
    }

    public fun buildApiServiceHeaders(
        cookieHeader: String,
        origin: String = DEFAULT_ORIGIN,
        authUser: String = "0",
        apiKey: String? = null,
        isStreaming: Boolean? = null,
        timestampSeconds: Long,
        userAgent: String = PlatformRelayUserAgentRegistry.effectiveUserAgent(MOBILE_REMOTE_USER_AGENT),
    ): Map<String, String> {
        val normalizedOrigin = normalizeOrigin(origin)
        val headers = linkedMapOf(
            "Content-Type" to "application/json+protobuf",
            "Accept" to "*/*",
            "User-Agent" to userAgent,
            "X-User-Agent" to "grpc-web-javascript/0.1",
            "X-Goog-AuthUser" to authUser.ifEmpty { "0" },
            "Origin" to normalizedOrigin,
            "X-Origin" to normalizedOrigin,
            "X-Referer" to normalizedOrigin,
            "Referer" to "$normalizedOrigin/",
            ANTIGRAVITY_TEST_HEADER_NAME to "true",
        )
        apiKey?.trim()?.takeIf { it.isNotEmpty() }?.let { resolvedKey ->
            headers["X-Goog-Api-Key"] = resolvedKey
        }
        if (isStreaming != true) {
            headers["X-Goog-Encode-Response-If-Executable"] = "base64"
        }
        if (isStreaming != null) {
            headers["x-is-streaming"] = if (isStreaming) "true" else "false"
        }
        val cleanedCookie = sanitizeGoogleRelayCookieHeader(cookieHeader)
        if (cleanedCookie.isNotEmpty()) {
            headers["Cookie"] = cleanedCookie
        }
        computeAuthorizationHeader(cleanedCookie, normalizedOrigin, timestampSeconds)?.let {
            headers["Authorization"] = it
        }
        return headers
    }

    /**
     * Builds Google OnePlatform first-party auth headers for direct
     * `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/<Method>`
     * binary Protobuf calls (`Content-Type: application/x-protobuf`), matching Chrome Remote Control's
     * `GrpcClientService.aicodeAuthOptions`.
     */
    public fun buildRemoteAgentOnePlatformHeaders(
        cookieHeader: String,
        origin: String = DEFAULT_ORIGIN,
        authUser: String = "0",
        apiKey: String? = null,
        timestampSeconds: Long,
        userAgent: String = PlatformRelayUserAgentRegistry.effectiveUserAgent(MOBILE_REMOTE_USER_AGENT),
    ): Map<String, String> {
        val normalizedOrigin = normalizeOrigin(origin)
        val headers = linkedMapOf(
            "Content-Type" to "application/x-protobuf",
            "Accept" to "*/*",
            "User-Agent" to userAgent,
            "X-User-Agent" to "grpc-web-javascript/0.1",
            "X-Goog-AuthUser" to authUser.ifEmpty { "0" },
            // Mandatory for binary `application/x-protobuf` + SAPISIDHASH on trusted `*.clients6.google.com`
            // domains (matches Google's own `OPClientBase.maybeRequestResponseSafetyEncoding`). Without it,
            // Google ESF rejects every call with HTTP 400 `Request unsafe for trusted domain: aicode.clients6.google.com`.
            "X-Goog-Encode-Response-If-Executable" to "base64",
            "Origin" to normalizedOrigin,
            "Referer" to "$normalizedOrigin/",
        )
        apiKey?.trim()?.takeIf { it.isNotEmpty() }?.let { resolvedKey ->
            headers["X-Goog-Api-Key"] = resolvedKey
        }
        val cleanedCookie = sanitizeGoogleRelayCookieHeader(cookieHeader)
        if (cleanedCookie.isNotEmpty()) {
            headers["Cookie"] = cleanedCookie
        }
        computeAuthorizationHeader(cleanedCookie, normalizedOrigin, timestampSeconds)?.let {
            headers["Authorization"] = it
        }
        return headers
    }

    public fun normalizeOrigin(rawOrigin: String): String {
        val trimmed = rawOrigin.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return DEFAULT_ORIGIN
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        val afterScheme = trimmed.substring(schemeEnd + 3)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        if (authority.isEmpty()) return DEFAULT_ORIGIN
        val hostPart = if (authority.startsWith("[")) authority else authority.substringBefore(':')
        val portSuffix = if (!authority.startsWith("[") && authority.contains(':')) {
            ":" + authority.substringAfter(':')
        } else {
            ""
        }
        val canonicalHost = when {
            hostPart == "antigravity.google" || hostPart == "www.antigravity.google" -> "antigravity.google.com"
            hostPart.endsWith(".antigravity.google") -> hostPart.removeSuffix(".antigravity.google") + ".antigravity.google.com"
            else -> hostPart
        }
        return "$scheme://$canonicalHost$portSuffix"
    }

    public fun sha1Hex(input: String): String =
        input.encodeUtf8().sha1().hex()
}

public data class DecodedProxyCommandResponse(
    public val payload: ByteArray,
    public val headers: Map<String, String>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedProxyCommandResponse) return false
        return payload.contentEquals(other.payload) && headers == other.headers
    }

    override fun hashCode(): Int = 31 * payload.contentHashCode() + headers.hashCode()
}

/**
 * Encodes and decodes Google JSPB (`application/json+protobuf`) arrays for
 * `ListInstances`, `ProxyCommand`, and `StreamProxyCommand`.
 */
public object CloudRelayJspbCodec {
    private val json = Json { ignoreUnknownKeys = true }

    public fun decodeBase64Flexible(raw: String): ByteArray? =
        decodeBase64CharSequence(raw)

    public fun isPlausibleBase64Payload(raw: String): Boolean {
        val len = raw.length
        var count = 0
        for (i in 0 until len) {
            val code = raw[i].code
            if (code >= 128) return false
            val v = B64_DECODE_TABLE[code]
            when {
                v >= 0 || code == '='.code -> count += 1
                code == '\r'.code || code == '\n'.code || code == ' '.code || code == '\t'.code -> continue
                else -> return false
            }
        }
        return count >= 2 && (count % 4) != 1
    }

    public fun unwrapGoogleRpcBody(
        rawData: ByteArray,
        responseHeaders: Map<String, String> = emptyMap(),
    ): ByteArray {
        var data = rawData
        var start = skipAsciiWhitespace(data, 0, data.size)
        var end = trimTrailingAsciiWhitespace(data, start, data.size)
        if (start >= end) return ByteArray(0)

        val firstByte = data[start].toInt() and 0xFF
        if (firstByte != '['.code && firstByte != '{'.code && firstByte != ')'.code) {
            val isBase64Header = responseHeaders.any { (k, v) ->
                val lk = k.lowercase()
                (lk == "x-goog-safety-encoding" || lk == "content-transfer-encoding") &&
                    v.lowercase().contains("base64")
            }
            val decoded = decodeBase64Bytes(data, start, end)
            if (decoded != null) {
                val dStart = skipAsciiWhitespace(decoded, 0, decoded.size)
                val dFirst = if (dStart < decoded.size) decoded[dStart].toInt() and 0xFF else -1
                if (isBase64Header || dFirst == '['.code || startsWithXssiPrefix(decoded, dStart)) {
                    data = decoded
                    start = dStart
                    end = trimTrailingAsciiWhitespace(decoded, dStart, decoded.size)
                }
            }
        }

        if (startsWithXssiPrefix(data, start)) {
            start = skipAsciiWhitespace(data, start + 4, end)
        }
        if (start == 0 && end == data.size) return data
        if (start >= end) return ByteArray(0)
        return data.copyOfRange(start, end)
    }

    public fun encodeListInstancesRequest(): ByteArray = "[]".encodeToByteArray()

    public fun decodeListInstancesResponse(
        rawData: ByteArray,
        responseHeaders: Map<String, String> = emptyMap(),
    ): List<RelayInstanceInfo> {
        val unwrapped = unwrapGoogleRpcBody(rawData, responseHeaders)
        if (unwrapped.isEmpty()) return emptyList()
        val rootElement = runCatching { json.parseToJsonElement(unwrapped.decodeToString()) }.getOrElse {
            throw AntigravityRpcError.DecodingError("Invalid JSON in ListInstancesResponse: ${it.message}")
        }
        val rawInstances: JsonArray = when (rootElement) {
            is JsonArray -> rootElement.firstOrNull() as? JsonArray ?: return emptyList()
            is JsonObject -> rootElement["instances"] as? JsonArray ?: return emptyList()
            else -> throw AntigravityRpcError.DecodingError("Expected JSPB array from ListInstances")
        }

        val preferredNameKeys = listOf(
            "deviceName", "device_name",
            "displayName", "display_name",
            "customName", "custom_name",
            "nickname", "hostname", "name",
        )
        val versionKeys = listOf("version", "appVersion", "app_version")

        fun firstNonEmptyString(obj: JsonObject?, keys: List<String>): String? {
            if (obj == null) return null
            for (k in keys) {
                val value = (obj[k] as? JsonPrimitive)?.contentOrNull?.trim()
                if (!value.isNullOrEmpty()) return value
            }
            return null
        }

        fun decodeStatus(el: JsonElement?): RelayInstanceStatus {
            val prim = el as? JsonPrimitive ?: return RelayInstanceStatus.UNKNOWN
            prim.intOrNull?.let { return RelayInstanceStatus.fromRawCode(it) }
            val upper = prim.contentOrNull?.uppercase().orEmpty()
            return when {
                upper.contains("DISCONNECTED") || upper.contains("OFFLINE") -> RelayInstanceStatus.DISCONNECTED
                upper.contains("IDLE") -> RelayInstanceStatus.IDLE
                upper.contains("CONNECTED") ||
                    upper.contains("ONLINE") ||
                    upper.contains("ACTIVE") ||
                    upper.contains("READY") ||
                    upper.contains("RUNNING") ||
                    upper.contains("BUSY") -> RelayInstanceStatus.CONNECTED
                else -> RelayInstanceStatus.UNKNOWN
            }
        }

        fun decodeTimestampEpochMs(el: JsonElement?): Long? {
            when (el) {
                is JsonArray -> {
                    val secs = (el.getOrNull(0) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
                    val nanos = (el.getOrNull(1) as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: 0.0
                    if (secs != null && secs > 0.0) {
                        return ((secs * 1000.0) + (nanos / 1_000_000.0)).toLong()
                    }
                }
                is JsonObject -> {
                    val secs = (el["seconds"] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
                    val nanos = (el["nanos"] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: 0.0
                    if (secs != null && secs > 0.0) {
                        return ((secs * 1000.0) + (nanos / 1_000_000.0)).toLong()
                    }
                }
                else -> Unit
            }
            return null
        }

        return rawInstances.mapNotNull { item ->
            when (item) {
                is JsonArray -> {
                    val uuid = (item.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        ?: return@mapNotNull null
                    val metadataVal = item.getOrNull(1)
                    val metadataArr = metadataVal as? JsonArray
                    val metadataObj = metadataVal as? JsonObject
                    val metadataStr = (metadataVal as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()

                    val arrName = (metadataArr?.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.trim()
                    val objName = firstNonEmptyString(metadataObj, preferredNameKeys)
                    val name = (objName ?: arrName ?: metadataStr)?.takeIf { it.isNotEmpty() } ?: uuid

                    val arrVersion = (metadataArr?.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim()
                    val objVersion = firstNonEmptyString(metadataObj, versionKeys)
                    val trailingVersion = if (metadataStr != null) {
                        (item.getOrNull(4) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    } else null
                    val version = objVersion ?: arrVersion ?: trailingVersion ?: ""

                    val supportsChunking = when {
                        (metadataObj?.get("supportsChunking") as? JsonPrimitive)?.booleanOrNull != null ->
                            (metadataObj["supportsChunking"] as JsonPrimitive).booleanOrNull!!
                        (metadataObj?.get("supports_chunking") as? JsonPrimitive)?.booleanOrNull != null ->
                            (metadataObj["supports_chunking"] as JsonPrimitive).booleanOrNull!!
                        else -> when (val chunkEl = metadataArr?.getOrNull(2) as? JsonPrimitive) {
                            null -> true
                            else -> chunkEl.booleanOrNull ?: ((chunkEl.intOrNull ?: 1) != 0)
                        }
                    }

                    val status = if (item.size > 2) decodeStatus(item[2]) else RelayInstanceStatus.UNKNOWN
                    val updatedAtEpochMs = if (item.size > 3) decodeTimestampEpochMs(item[3]) else null

                    RelayInstanceInfo(
                        uuid = uuid,
                        name = name,
                        version = version,
                        supportsChunking = supportsChunking,
                        status = status,
                        updatedAtEpochMs = updatedAtEpochMs,
                    )
                }
                is JsonObject -> {
                    val uuid = firstNonEmptyString(item, listOf("uuid", "instanceId", "instance_id", "id"))
                        ?: return@mapNotNull null
                    val metadataObj = item["metadata"] as? JsonObject
                    val metadataArr = item["metadata"] as? JsonArray

                    val topName = firstNonEmptyString(item, preferredNameKeys)
                    val metaName = firstNonEmptyString(metadataObj, preferredNameKeys)
                    val arrName = (metadataArr?.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.trim()
                    val name = (topName ?: metaName ?: arrName)?.takeIf { it.isNotEmpty() } ?: uuid

                    val version = firstNonEmptyString(item, versionKeys)
                        ?: firstNonEmptyString(metadataObj, versionKeys)
                        ?: (metadataArr?.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim()
                        ?: ""

                    val supportsChunking = (item["supportsChunking"] as? JsonPrimitive)?.booleanOrNull
                        ?: (item["supports_chunking"] as? JsonPrimitive)?.booleanOrNull
                        ?: (metadataObj?.get("supportsChunking") as? JsonPrimitive)?.booleanOrNull
                        ?: (metadataObj?.get("supports_chunking") as? JsonPrimitive)?.booleanOrNull
                        ?: true

                    val rawStatus = item["status"] ?: item["connectionStatus"] ?: item["connection_status"]
                    val status = if (rawStatus != null) decodeStatus(rawStatus) else RelayInstanceStatus.CONNECTED
                    val updatedAtEpochMs = decodeTimestampEpochMs(item["updatedAt"] ?: item["updated_at"])

                    RelayInstanceInfo(
                        uuid = uuid,
                        name = name,
                        version = version,
                        supportsChunking = supportsChunking,
                        status = status,
                        updatedAtEpochMs = updatedAtEpochMs,
                    )
                }
                else -> null
            }
        }
    }

    public fun encodeProxyCommandRequest(
        targetInstanceUuid: String,
        rpcPath: String,
        payload: ByteArray,
        contentType: String = "application/json",
        isStreaming: Boolean = false,
        remoteUserAgent: String = PlatformRelayUserAgentRegistry.effectiveUserAgent(
            SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT
        ),
    ): ByteArray {
        val base64Payload = if (payload.isEmpty()) "" else payload.toByteString().base64()
        val headerPairs = buildList {
            add(listOf("x-is-streaming", if (isStreaming) "true" else "false"))
            add(listOf("x-jetski-remote-control-user-agent", remoteUserAgent))
            add(listOf("content-type", contentType))
            add(listOf("connect-protocol-version", "1"))
            if (!isStreaming) {
                add(listOf("accept-encoding", "gzip"))
            } else {
                add(listOf("connect-accept-encoding", "gzip"))
            }
            if (contentType.equals("application/proto", ignoreCase = true)) {
                add(listOf("accept", "application/proto"))
            }
        }
        val jspb = JsonArray(
            listOf(
                JsonPrimitive(targetInstanceUuid),
                JsonPrimitive(rpcPath),
                JsonPrimitive(base64Payload),
                JsonArray(headerPairs.map { pair -> JsonArray(pair.map { JsonPrimitive(it) }) }),
            )
        )
        return jspb.toString().encodeToByteArray()
    }

    public fun decompressPayloadIfNeeded(data: ByteArray): ByteArray {
        // 1. RFC 1952 GZIP (`0x1f 0x8b 0x08`)
        if (data.size >= 18 &&
            (data[0].toInt() and 0xFF) == 0x1F &&
            (data[1].toInt() and 0xFF) == 0x8B &&
            (data[2].toInt() and 0xFF) == 0x08
        ) {
            val flags = data[3].toInt() and 0xFF
            var headerEnd = 10
            val payloadLimit = data.size - 8
            if ((flags and 0x04) != 0) {
                if (headerEnd + 2 > payloadLimit) return data
                val xlen = (data[headerEnd].toInt() and 0xFF) or ((data[headerEnd + 1].toInt() and 0xFF) shl 8)
                headerEnd += 2 + xlen
            }
            if ((flags and 0x08) != 0) {
                while (headerEnd < payloadLimit && data[headerEnd].toInt() != 0) headerEnd += 1
                headerEnd += 1
            }
            if ((flags and 0x10) != 0) {
                while (headerEnd < payloadLimit && data[headerEnd].toInt() != 0) headerEnd += 1
                headerEnd += 1
            }
            if ((flags and 0x02) != 0) {
                headerEnd += 2
            }
            if (headerEnd <= payloadLimit) {
                decompressRawDeflate(data.copyOfRange(headerEnd, payloadLimit))?.let { return it }
            }
            return data
        }

        // 2. RFC 1950 ZLIB (`CM == 8`, `(CMF*256 + FLG) % 31 == 0`)
        if (data.size >= 6) {
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            if ((b0 and 0x0F) == 0x08 && (b0 ushr 4) <= 7 && (((b0 shl 8) or b1) % 31) == 0) {
                val headerEnd = if ((b1 and 0x20) != 0) 6 else 2
                val payloadLimit = data.size - 4
                if (headerEnd <= payloadLimit) {
                    decompressRawDeflate(data.copyOfRange(headerEnd, payloadLimit))?.let { return it }
                }
            }
        }
        return data
    }

    public fun decodeProxyCommandResponse(
        rawData: ByteArray,
        responseHeaders: Map<String, String> = emptyMap(),
    ): DecodedProxyCommandResponse {
        val unwrapped = unwrapGoogleRpcBody(rawData, responseHeaders)
        if (unwrapped.isEmpty()) return DecodedProxyCommandResponse(ByteArray(0), emptyMap())

        val parsedRoot = runCatching { json.parseToJsonElement(unwrapped.decodeToString()) }.getOrNull()
        if (parsedRoot != null) {
            val rootArray = parsedRoot as? JsonArray
                ?: throw AntigravityRpcError.DecodingError("Expected JSPB array in ProxyCommandResponse")
            if (rootArray.firstOrNull() is JsonNull && rootArray.size >= 2) {
                val second = rootArray[1]
                val hasTrailingNonNull = rootArray.drop(2).any { it !is JsonNull }
                if (!hasTrailingNonNull && isInnerHeaderPairList(second)) {
                    return DecodedProxyCommandResponse(ByteArray(0), parseInnerHeaderPairs(second))
                }
                throw AntigravityRpcError.HttpError(502, unwrapped.decodeToString())
            }
            val firstString = (rootArray.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (firstString != null) {
                val decoded = decodeBase64Flexible(firstString)
                    ?: throw AntigravityRpcError.DecodingError("Invalid base64 payload in ProxyCommandResponse")
                val innerHeaders = parseInnerHeaderPairs(rootArray.getOrNull(1))
                return DecodedProxyCommandResponse(decompressPayloadIfNeeded(decoded), innerHeaders)
            }

            val nestedFirst = rootArray.firstOrNull() as? JsonArray
            val innerHeaders = parseInnerHeaderPairs(nestedFirst?.getOrNull(1))
            val chunks = extractPayloadsFromJspbArray(rootArray)
            return DecodedProxyCommandResponse(decompressPayloadIfNeeded(concatChunks(chunks)), innerHeaders)
        }

        val streamParser = CloudRelayJspbStreamParser()
        val streamedChunks = streamParser.feed(unwrapped)
        if (streamedChunks.isEmpty()) {
            throw AntigravityRpcError.DecodingError("Expected JSPB array in ProxyCommandResponse")
        }
        return DecodedProxyCommandResponse(decompressPayloadIfNeeded(concatChunks(streamedChunks)), emptyMap())
    }

    public fun extractStreamProxyPayloads(rawText: String): List<ByteArray> {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return emptyList()
        val stripped = if (cleaned.startsWith(")]}'")) cleaned.drop(4).trim() else cleaned
        val parsed = runCatching { json.parseToJsonElement(stripped) }.getOrNull()
        if (parsed is JsonArray) {
            return extractPayloadsFromJspbArray(parsed)
        }
        val decodedB64 = decodeBase64Flexible(stripped)
        if (decodedB64 != null) {
            val text = decodedB64.decodeToString()
            if (text != stripped) return extractStreamProxyPayloads(text)
        }
        return emptyList()
    }

    private fun isInnerHeaderPairList(element: JsonElement?): Boolean {
        val pairs = element as? JsonArray ?: return false
        return pairs.all { pairEl ->
            val pair = pairEl as? JsonArray ?: return@all false
            pair.size >= 2 &&
                (pair[0] as? JsonPrimitive)?.isString == true &&
                (pair[1] as? JsonPrimitive)?.isString == true
        }
    }

    private fun parseInnerHeaderPairs(element: JsonElement?): Map<String, String> {
        val pairs = element as? JsonArray ?: return emptyMap()
        val headers = linkedMapOf<String, String>()
        for (pairEl in pairs) {
            val pair = pairEl as? JsonArray ?: continue
            val k = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.lowercase()
            val v = (pair.getOrNull(1) as? JsonPrimitive)?.contentOrNull
            if (k != null && v != null) headers[k] = v
        }
        return headers
    }

    private fun extractPayloadsFromJspbArray(arr: JsonArray): List<ByteArray> {
        val payloads = mutableListOf<ByteArray>()
        fun walk(node: JsonArray) {
            val firstStr = (node.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (firstStr != null && node.size <= 3 &&
                (node.size == 1 || node[1] is JsonArray || node[1] is JsonNull)
            ) {
                if (firstStr.isNotEmpty()) {
                    val bytes = decodeBase64Flexible(firstStr)
                    if (bytes != null && bytes.isNotEmpty()) payloads.add(bytes)
                }
                return
            }
            for (child in node) {
                if (child is JsonArray) walk(child)
            }
        }
        walk(arr)
        return payloads
    }

    private fun concatChunks(chunks: List<ByteArray>): ByteArray {
        val total = chunks.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (chunk in chunks) {
            chunk.copyInto(out, pos)
            pos += chunk.size
        }
        return out
    }
}

/**
 * Incremental zero-boxing Base64 / Base64URL byte decoder for streaming Google Boq responses.
 */
public class StreamingBase64Decoder {
    private val quartet = IntArray(4)
    private var quartetSize = 0

    public fun feedByte(byte: Byte): ByteArray? {
        val c = byte.toInt() and 0xFF
        val v = if (c < 128) B64_DECODE_TABLE[c] else -1
        val code = when {
            v >= 0 -> v
            c == '='.code -> -2
            else -> return null
        }
        quartet[quartetSize++] = code
        if (quartetSize < 4) return null
        quartetSize = 0
        val c0 = quartet[0]
        val c1 = quartet[1]
        val c2 = quartet[2]
        val c3 = quartet[3]
        if (c0 < 0 || c1 < 0) return null
        return when {
            c2 < 0 -> byteArrayOf(((c0 shl 2) or (c1 ushr 4)).toByte())
            c3 < 0 -> byteArrayOf(
                ((c0 shl 2) or (c1 ushr 4)).toByte(),
                (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte(),
            )
            else -> byteArrayOf(
                ((c0 shl 2) or (c1 ushr 4)).toByte(),
                (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte(),
                (((c2 and 0x03) shl 6) or c3).toByte(),
            )
        }
    }

    public fun feed(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return ByteArray(0)
        val out = ByteArray(((bytes.size + quartetSize) / 4) * 3 + 3)
        var outIdx = 0
        var qSize = quartetSize
        val q = quartet
        for (i in bytes.indices) {
            val c = bytes[i].toInt() and 0xFF
            val v = if (c < 128) B64_DECODE_TABLE[c] else -1
            val code = when {
                v >= 0 -> v
                c == '='.code -> -2
                else -> continue
            }
            q[qSize++] = code
            if (qSize == 4) {
                qSize = 0
                val c0 = q[0]
                val c1 = q[1]
                val c2 = q[2]
                val c3 = q[3]
                if (c0 < 0 || c1 < 0) continue
                out[outIdx++] = ((c0 shl 2) or (c1 ushr 4)).toByte()
                if (c2 >= 0) {
                    out[outIdx++] = (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte()
                    if (c3 >= 0) {
                        out[outIdx++] = (((c2 and 0x03) shl 6) or c3).toByte()
                    }
                }
            }
        }
        quartetSize = qSize
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    public fun flush(): ByteArray {
        if (quartetSize < 2) {
            quartetSize = 0
            return ByteArray(0)
        }
        val c0 = quartet[0]
        val c1 = quartet[1]
        val c2 = if (quartetSize >= 3) quartet[2] else -2
        quartetSize = 0
        if (c0 < 0 || c1 < 0) return ByteArray(0)
        return if (c2 >= 0) {
            byteArrayOf(
                ((c0 shl 2) or (c1 ushr 4)).toByte(),
                (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte(),
            )
        } else {
            byteArrayOf(((c0 shl 2) or (c1 ushr 4)).toByte())
        }
    }
}

/**
 * Reusable primitive ByteArray buffer avoiding boxed `ArrayList<Byte>` overhead on Kotlin/Native & JVM.
 */
private class PrimitiveByteBuffer(initialCapacity: Int = 256) {
    var data = ByteArray(initialCapacity)
    var size = 0

    fun add(b: Byte) {
        if (size == data.size) {
            data = data.copyOf(data.size shl 1)
        }
        data[size++] = b
    }

    fun clear() {
        size = 0
        if (data.size > 262_144) {
            data = ByteArray(256)
        }
    }

    fun copyToByteArray(start: Int = 0, end: Int = size): ByteArray =
        if (end <= start) ByteArray(0) else data.copyOfRange(start, end)

    fun decodeToString(start: Int = 0, end: Int = size): String =
        if (end <= start) "" else data.decodeToString(startIndex = start, endIndex = end)
}

/**
 * Incremental zero-boxing O(N) byte-level parser for Google Boq `StreamProxyCommand` JSPB streams.
 */
public class CloudRelayJspbStreamParser {
    private enum class ElementKind { STRING, ARRAY, NULL, OTHER }

    private class ArrayFrame {
        var elementCount: Int = 0
        var firstElement: ElementKind? = null
        var secondElement: ElementKind? = null
        var firstRawBytes: ByteArray? = null
        var firstString: String? = null
        var firstInt: Int? = null
        var secondString: String? = null

        fun append(
            kind: ElementKind,
            rawBytes: ByteArray? = null,
            stringValue: String? = null,
            intValue: Int? = null,
        ) {
            if (elementCount == 0) {
                firstElement = kind
                firstRawBytes = rawBytes
                firstString = stringValue
                firstInt = intValue
            } else if (elementCount == 1) {
                secondElement = kind
                secondString = stringValue
            }
            elementCount += 1
        }
    }

    private val stack = ArrayList<ArrayFrame>()
    private var objectDepth = 0
    private var inString = false
    private var isEscaped = false
    private var stringHasEscape = false
    private var captureCurrentString = false
    private val stringBytes = PrimitiveByteBuffer(1024)
    private val tokenBytes = PrimitiveByteBuffer(32)

    public var lastErrorTrailer: String? = null
        private set
    public var lastInnerHttpStatus: Int? = null
        private set
    public var lastInnerGrpcStatus: Int? = null
        private set
    public var lastInnerGrpcMessage: String? = null
        private set

    public fun lastInnerHeaderError(): AntigravityRpcError? {
        val grpcCode = lastInnerGrpcStatus
        if (grpcCode != null && grpcCode != 0) {
            val message = lastInnerGrpcMessage?.takeIf { it.isNotBlank() } ?: "gRPC status $grpcCode"
            return mapGrpcStatusCodeToError(grpcCode, message)
        }
        val httpCode = lastInnerHttpStatus
        if (httpCode != null && httpCode !in 200..299) {
            val detail = lastInnerGrpcMessage?.takeIf { it.isNotBlank() }
                ?: "Inner StreamProxyCommand HTTP $httpCode"
            return if (httpCode == 401 || httpCode == 403) {
                AntigravityRpcError.Unauthorized(detail)
            } else {
                AntigravityRpcError.HttpError(httpCode, detail)
            }
        }
        return null
    }

    private fun recordInnerHeaderPair(rawKey: String?, rawValue: String?) {
        val key = rawKey?.trim()?.lowercase() ?: return
        val value = rawValue?.trim() ?: return
        if (value.isEmpty()) return
        when (key) {
            ":status", "x-http-status", "http-status" -> {
                value.toIntOrNull()?.let { lastInnerHttpStatus = it }
            }
            "grpc-status" -> {
                value.toIntOrNull()?.let { lastInnerGrpcStatus = it }
            }
            "grpc-message" -> {
                lastInnerGrpcMessage = percentDecodeGrpcMessage(value)
            }
        }
    }

    public fun feed(bytes: ByteArray): List<ByteArray> {
        var emitted: MutableList<ByteArray>? = null
        for (i in bytes.indices) {
            val chunk = feedByteInternal(bytes[i])
            if (chunk != null) {
                if (emitted == null) emitted = mutableListOf()
                emitted.add(chunk)
            }
        }
        return emitted ?: emptyList()
    }

    private fun flushPendingToken() {
        if (tokenBytes.size == 0) return
        val token = tokenBytes.decodeToString()
        tokenBytes.clear()
        val top = stack.lastOrNull() ?: return
        when {
            token == "null" -> top.append(ElementKind.NULL)
            token.toIntOrNull() != null -> top.append(ElementKind.OTHER, intValue = token.toInt())
            else -> top.append(ElementKind.OTHER)
        }
    }

    public fun feedByte(byte: Byte): List<ByteArray>? {
        val chunk = feedByteInternal(byte) ?: return null
        return listOf(chunk)
    }

    private fun feedByteInternal(byte: Byte): ByteArray? {
        val c = byte.toInt() and 0xFF
        if (inString) {
            if (captureCurrentString) stringBytes.add(byte)
            if (isEscaped) {
                isEscaped = false
            } else if (c == '\\'.code) {
                isEscaped = true
                if (captureCurrentString) stringHasEscape = true
            } else if (c == '"'.code) {
                inString = false
                if (objectDepth == 0 && stack.isNotEmpty()) {
                    val top = stack.last()
                    var rawBytes: ByteArray? = null
                    var decodedStr: String? = null
                    if (captureCurrentString && stringBytes.size >= 2) {
                        if (!stringHasEscape && top.elementCount == 0) {
                            // Fast path: keep raw inner bytes (excluding quotes) and decode Base64 directly without UTF-8 String allocation
                            rawBytes = stringBytes.copyToByteArray(1, stringBytes.size - 1)
                        } else if (!stringHasEscape) {
                            decodedStr = stringBytes.decodeToString(1, stringBytes.size - 1)
                        } else {
                            val rawJson = stringBytes.decodeToString(0, stringBytes.size)
                            decodedStr = runCatching { Json.decodeFromString<String>(rawJson) }
                                .getOrElse { rawJson.substring(1, rawJson.length - 1) }
                        }
                    }
                    stringBytes.clear()
                    stringHasEscape = false
                    captureCurrentString = false
                    top.append(ElementKind.STRING, rawBytes = rawBytes, stringValue = decodedStr)
                }
            }
            return null
        }

        if (objectDepth > 0) {
            when (c) {
                '"'.code -> {
                    inString = true
                    isEscaped = false
                    captureCurrentString = false
                }
                '{'.code -> objectDepth += 1
                '}'.code -> {
                    objectDepth -= 1
                    if (objectDepth == 0 && stack.isNotEmpty()) {
                        stack.last().append(ElementKind.OTHER)
                    }
                }
            }
            return null
        }

        if (stack.isEmpty()) {
            if (c == '['.code) {
                stack.add(ArrayFrame())
                tokenBytes.clear()
            }
            return null
        }

        return when (c) {
            '"'.code -> {
                flushPendingToken()
                inString = true
                isEscaped = false
                stringHasEscape = false
                captureCurrentString = stack.last().elementCount <= 1
                stringBytes.clear()
                if (captureCurrentString) stringBytes.add(byte)
                null
            }
            '{'.code -> {
                flushPendingToken()
                objectDepth = 1
                null
            }
            '['.code -> {
                flushPendingToken()
                stack.add(ArrayFrame())
                null
            }
            ','.code, ' '.code, '\t'.code, '\n'.code, '\r'.code -> {
                flushPendingToken()
                null
            }
            ']'.code -> {
                flushPendingToken()
                val closed = stack.removeAt(stack.lastIndex)
                val insideErrorTrailer = stack.any { it.firstElement == ElementKind.NULL || it.firstElement == ElementKind.OTHER }
                if (stack.isNotEmpty()) {
                    stack.last().append(ElementKind.ARRAY)
                }
                if (closed.elementCount == 2 &&
                    closed.firstElement == ElementKind.STRING &&
                    closed.secondElement == ElementKind.STRING
                ) {
                    val keyLen = closed.firstString?.length ?: closed.firstRawBytes?.size ?: 0
                    if (keyLen in 2..32) {
                        val keyStr = closed.firstString ?: closed.firstRawBytes?.decodeToString()
                        recordInnerHeaderPair(keyStr, closed.secondString)
                    }
                    return null
                }
                if (insideErrorTrailer) {
                    val code = closed.firstInt
                    val msg = closed.secondString
                    if (code != null && code != 0 && !msg.isNullOrEmpty()) {
                        lastErrorTrailer = "Boq status $code: $msg"
                    }
                    return null
                }
                if (closed.firstElement == ElementKind.STRING &&
                    closed.elementCount in 1..4 &&
                    (closed.elementCount == 1 || closed.secondElement == ElementKind.ARRAY || closed.secondElement == ElementKind.NULL)
                ) {
                    val rawBytes = closed.firstRawBytes
                    if (rawBytes != null && rawBytes.size >= 2) {
                        val decoded = decodeBase64Bytes(rawBytes, 0, rawBytes.size)
                        if (decoded != null && decoded.isNotEmpty()) return decoded
                    } else {
                        val b64 = closed.firstString
                        if (b64 != null && b64.length >= 2) {
                            val decoded = decodeBase64CharSequence(b64)
                            if (decoded != null && decoded.isNotEmpty()) return decoded
                        }
                    }
                }
                null
            }
            else -> {
                tokenBytes.add(byte)
                null
            }
        }
    }
}

internal fun mapGrpcStatusCodeToError(grpcCode: Int, message: String): AntigravityRpcError {
    val cleanMsg = message.trim().ifEmpty { "gRPC status $grpcCode" }
    return when (grpcCode) {
        16, 7 -> AntigravityRpcError.Unauthorized(cleanMsg)
        12 -> AntigravityRpcError.HttpError(501, cleanMsg)
        5 -> AntigravityRpcError.HttpError(404, cleanMsg)
        3 -> AntigravityRpcError.HttpError(400, cleanMsg)
        4 -> AntigravityRpcError.HttpError(504, cleanMsg)
        8 -> AntigravityRpcError.HttpError(429, cleanMsg)
        14 -> AntigravityRpcError.HttpError(503, cleanMsg)
        else -> AntigravityRpcError.HttpError(500, cleanMsg)
    }
}

internal fun percentDecodeGrpcMessage(raw: String): String {
    if (!raw.contains('%')) return raw
    val out = ArrayList<Byte>(raw.length)
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '%' && i + 2 < raw.length) {
            val hex = raw.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                out.add(hex.toByte())
                i += 3
                continue
            }
        }
        val bytes = ch.toString().encodeToByteArray()
        for (b in bytes) out.add(b)
        i += 1
    }
    return out.toByteArray().decodeToString()
}

private val B64_DECODE_TABLE: IntArray = IntArray(128) { -1 }.apply {
    for (c in 'A'..'Z') this[c.code] = c - 'A'
    for (c in 'a'..'z') this[c.code] = c - 'a' + 26
    for (c in '0'..'9') this[c.code] = c - '0' + 52
    this['+'.code] = 62
    this['/'.code] = 63
    this['-'.code] = 62
    this['_'.code] = 63
}

private fun skipAsciiWhitespace(data: ByteArray, start: Int, end: Int): Int {
    var i = start
    while (i < end) {
        val c = data[i].toInt() and 0xFF
        if (c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code) {
            i += 1
        } else {
            break
        }
    }
    return i
}

private fun trimTrailingAsciiWhitespace(data: ByteArray, start: Int, end: Int): Int {
    var i = end
    while (i > start) {
        val c = data[i - 1].toInt() and 0xFF
        if (c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code) {
            i -= 1
        } else {
            break
        }
    }
    return i
}

private fun startsWithXssiPrefix(data: ByteArray, offset: Int): Boolean =
    offset + 4 <= data.size &&
        data[offset] == ')'.code.toByte() &&
        data[offset + 1] == ']'.code.toByte() &&
        data[offset + 2] == '}'.code.toByte() &&
        data[offset + 3] == '\''.code.toByte()

private fun decodeBase64CharSequence(raw: CharSequence): ByteArray? {
    val len = raw.length
    if (len == 0) return ByteArray(0)
    val out = ByteArray((len / 4) * 3 + 3)
    var outIdx = 0
    var q0 = 0
    var q1 = 0
    var q2 = 0
    var qSize = 0
    var sawPadding = false
    for (i in 0 until len) {
        val ch = raw[i]
        val code = ch.code
        if (code == '\r'.code || code == '\n'.code || code == ' '.code || code == '\t'.code) continue
        if (code == '='.code) {
            sawPadding = true
            continue
        }
        if (sawPadding || code >= 128) return null
        val v = B64_DECODE_TABLE[code]
        if (v < 0) return null
        when (qSize) {
            0 -> { q0 = v; qSize = 1 }
            1 -> { q1 = v; qSize = 2 }
            2 -> { q2 = v; qSize = 3 }
            else -> {
                out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
                out[outIdx++] = (((q1 and 0x0F) shl 4) or (q2 ushr 2)).toByte()
                out[outIdx++] = (((q2 and 0x03) shl 6) or v).toByte()
                qSize = 0
            }
        }
    }
    return when (qSize) {
        0 -> if (outIdx == out.size) out else out.copyOf(outIdx)
        1 -> null
        2 -> {
            out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
            if (outIdx == out.size) out else out.copyOf(outIdx)
        }
        3 -> {
            out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
            out[outIdx++] = (((q1 and 0x0F) shl 4) or (q2 ushr 2)).toByte()
            if (outIdx == out.size) out else out.copyOf(outIdx)
        }
        else -> null
    }
}

private fun decodeBase64Bytes(data: ByteArray, start: Int, end: Int): ByteArray? {
    val len = end - start
    if (len <= 0) return ByteArray(0)
    val out = ByteArray((len / 4) * 3 + 3)
    var outIdx = 0
    var q0 = 0
    var q1 = 0
    var q2 = 0
    var qSize = 0
    var sawPadding = false
    for (i in start until end) {
        val code = data[i].toInt() and 0xFF
        if (code == '\r'.code || code == '\n'.code || code == ' '.code || code == '\t'.code) continue
        if (code == '='.code) {
            sawPadding = true
            continue
        }
        if (sawPadding || code >= 128) return null
        val v = B64_DECODE_TABLE[code]
        if (v < 0) return null
        when (qSize) {
            0 -> { q0 = v; qSize = 1 }
            1 -> { q1 = v; qSize = 2 }
            2 -> { q2 = v; qSize = 3 }
            else -> {
                out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
                out[outIdx++] = (((q1 and 0x0F) shl 4) or (q2 ushr 2)).toByte()
                out[outIdx++] = (((q2 and 0x03) shl 6) or v).toByte()
                qSize = 0
            }
        }
    }
    return when (qSize) {
        0 -> if (outIdx == out.size) out else out.copyOf(outIdx)
        1 -> null
        2 -> {
            out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
            if (outIdx == out.size) out else out.copyOf(outIdx)
        }
        3 -> {
            out[outIdx++] = ((q0 shl 2) or (q1 ushr 4)).toByte()
            out[outIdx++] = (((q1 and 0x0F) shl 4) or (q2 ushr 2)).toByte()
            if (outIdx == out.size) out else out.copyOf(outIdx)
        }
        else -> null
    }
}
