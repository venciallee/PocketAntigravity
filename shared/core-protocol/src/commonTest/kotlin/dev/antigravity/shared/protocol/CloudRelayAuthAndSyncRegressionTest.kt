package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudRelayAuthAndSyncRegressionTest {

    @Test
    fun testDiscoverRelayApiKeyFromBootstrapScriptAndRetryOnInvalidKey() = runTest {
        withContext(Dispatchers.Default) {
            val discoveredKey = "AI" + "zaSyA1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q"
            val staleKey = "AI" + "zaSySTALEKEY0000000000000000000000000"
            var listInstancesCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" -> {
                        respond(
                            content = """<html><head><script src="/_/boq/antigravity_main.js"></script></head></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/antigravity_main.js" -> {
                        respond(
                            content = """window.__cfg = {"apiKey": "$discoveredKey"};""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        listInstancesCalls += 1
                        val sentKey = request.headers["X-Goog-Api-Key"]
                        if (sentKey != discoveredKey) {
                            respond(
                                content = """{"error":{"message":"API_KEY_INVALID: x-goog-api-key rejected"}}""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """[[["a1b2c3d4-0001-4000-8000-000000000001-v2",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            // Seed a stale key to verify 403 API_KEY_INVALID triggers bootstrap JS rediscovery + automatic retry.
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = staleKey,
                httpClientOverride = HttpClient(engine),
            )

            val instances = client.listRelayInstances(authUserOverride = "0")
            assertEquals(2, listInstancesCalls, "ListInstances must retry once after refreshing invalid API key")
            assertEquals(1, instances.size)
            assertEquals("MacBook Pro", instances.first().name)
            assertEquals(discoveredKey, client.currentRelayApiKey())
        }
    }

    @Test
    fun testResolveCloudRelayInstanceThrowsUnauthorizedInsteadOfFabricatingUuidHost() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """{"error":{"code":401,"message":"Google session expired"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond("<html></html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = rawUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=expired_cookie; SID=expired_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.resolveCloudRelayInstance(preferredIdentifier = rawUuid, allowCrossHostFallback = true)
            }
        }
    }

    @Test
    fun testFetchFederatedPropagatesUnauthorizedInsteadOfReturningEmpty() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        respond(
                            content = """{"error":{"code":401,"message":"Session expired"}}""",
                            status = HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("", HttpStatusCode.OK)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=expired_cookie; SID=expired_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.fetchFederatedWorkspacesAndSummaries(skipRelayListRefresh = false)
            }
        }
    }

    @Test
    fun testDecodeListInstancesSupportsProtojsonObjectAndDeviceNameKeys() {
        val protojson = """
            {
              "instances": [
                {
                  "uuid": "uuid-mac-studio-v2",
                  "metadata": {
                    "deviceName": "Mac Studio M4",
                    "appVersion": "2.33.0",
                    "supportsChunking": true
                  },
                  "status": "CONNECTED"
                }
              ]
            }
        """.trimIndent().encodeToByteArray()

        val decoded = CloudRelayJspbCodec.decodeListInstancesResponse(protojson)
        assertEquals(1, decoded.size)
        assertEquals("uuid-mac-studio-v2", decoded[0].uuid)
        assertEquals("Mac Studio M4", decoded[0].name)
        assertEquals("2.33.0", decoded[0].version)
        assertEquals(RelayInstanceStatus.CONNECTED, decoded[0].status)
        assertTrue(decoded[0].supportsChunking)
    }

    @Test
    fun testRotatesPastBlockedOneGoogleApiKeyToModulePreloadApiServiceKey() = runTest {
        withContext(Dispatchers.Default) {
            val blockedOgsKey = "AI" + "zaSyOGSBLOCKED00000000000000000000000"
            val validApiServiceKey = "AI" + "zaSyREALAPISERVICE1111111111111111111"
            val attemptedKeys = mutableListOf<String?>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" -> {
                        respond(
                            content = """
                                <html><head>
                                <script>window.WIZ_global_data = {"ogsKey":"$blockedOgsKey"};</script>
                                <link rel="modulepreload" href="/_/boq/antigravity_app.mjs">
                                </head></html>
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/antigravity_app.mjs" -> {
                        respond(
                            content = """export const cfg = {"x-goog-api-key": "$validApiServiceKey"};""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        val sentKey = request.headers["X-Goog-Api-Key"]
                        attemptedKeys.add(sentKey)
                        if (sentKey == validApiServiceKey) {
                            respond(
                                content = """[[["a1b2c3d4-0001-4000-8000-000000000001-v2",["Studio Mac","2.33.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[7,"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked."]""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            // Start with no explicit key: HTML returns blockedOgsKey first, then modulepreload JS provides validApiServiceKey.
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = null,
                httpClientOverride = HttpClient(engine),
            )

            val instances = client.listRelayInstances(authUserOverride = "0")
            assertEquals(1, instances.size)
            assertEquals("Studio Mac", instances[0].name)
            assertEquals(validApiServiceKey, client.currentRelayApiKey())
            assertTrue(attemptedKeys.contains(blockedOgsKey))
            assertTrue(attemptedKeys.contains(validApiServiceKey))
        }
    }

    @Test
    fun testUnauthorizedDiagnosticIncludesHttpStatusAndSafeCookieSummaryWithoutLeakingSecretValues() = runTest {
        withContext(Dispatchers.Default) {
            val secretCookieVal = "SUPER_SECRET_COOKIE_VALUE_DO_NOT_LEAK"
            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """{"error":{"code":401,"message":"UNAUTHENTICATED: SAPISIDHASH mismatch"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond("<html></html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookieVal; SID=sid_val; OSID=osid_val",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            assertTrue(err.detail.contains("HTTP 401"), "Expected HTTP 401 in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("SAPISID"), "Expected cookie key name in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("OSID"), "Expected OSID cookie key name in diagnostic: ${err.detail}")
            assertTrue(err.detail.contains("SAPISIDHASH mismatch"), "Expected server error snippet: ${err.detail}")
            assertTrue(!err.detail.contains(secretCookieVal), "Diagnostic must NEVER leak raw cookie values")
        }
    }

    @Test
    fun testOriginApiKeyDiscoveryRunsAtMostOnceAcrossAuthUsers() = runTest {
        withContext(Dispatchers.Default) {
            val badKey1 = "AI" + "zaSyBADKEYONE000000000000000000000000"
            val badKey2 = "AI" + "zaSyBADKEYTWO000000000000000000000000"
            var htmlFetchCount = 0
            var jsFetchCount = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/a1b2c3d4-0001-4000-8000-000000000001-v2" || path == "/" -> {
                        htmlFetchCount += 1
                        respond(
                            content = """<html><script>window.__k="$badKey1";</script><script src="/_/boq/app.js"></script></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    path == "/_/boq/app.js" -> {
                        jsFetchCount += 1
                        respond(
                            content = """const k = "$badKey2";""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """{"error":{"code":403,"message":"API_KEY_SERVICE_BLOCKED: Requests to this API are blocked"}}""",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = null,
                httpClientOverride = HttpClient(engine),
            )

            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.resolveCloudRelayInstance(preferredIdentifier = host.instanceId, allowCrossHostFallback = true)
            }
            assertEquals(1, htmlFetchCount, "Origin HTML must be crawled at most once per client even across 5 authUsers")
            assertEquals(1, jsFetchCount, "Origin bootstrap JS must be crawled at most once per client")
        }
    }

    @Test
    fun testVerifyConnectionSkipsJetboxStreamAndUsesUnencodedRpcPath() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyHANDSHAKEKEY000000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val recordLock = Mutex()
            var streamCalls = 0
            val observedUrls = mutableListOf<String>()
            val engine = MockEngine { request ->
                val fullUrl = request.url.toString()
                recordLock.withLock { observedUrls.add(fullUrl) }
                val path = request.url.encodedPath
                when {
                    path.endsWith("/StreamProxyCommand") -> {
                        recordLock.withLock { streamCalls += 1 }
                        respond("", HttpStatusCode.OK)
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val b64Json = okio.ByteString.Companion.run {
                            """{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray().let { bytes ->
                                okio.ByteString.of(*bytes).base64()
                            }
                        }
                        respond(
                            content = """["$b64Json",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            val (recordedStreams, recordedUrls) = recordLock.withLock { streamCalls to observedUrls.toList() }
            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertEquals(0, recordedStreams, "verifyConnection must not open/cancel StreamProxyCommand during handshake")
            assertTrue(
                recordedUrls.any { it.contains("/\$rpc/devtools_jetski_boq_api_proto.ApiService/ListInstances") },
                "ListInstances must preserve unencoded /\$rpc/ path; saw $recordedUrls",
            )
            assertTrue(
                recordedUrls.any { it.contains("/\$rpc/devtools_jetski_boq_api_proto.ApiService/ProxyCommand?\$unique=") },
                "ProxyCommand must preserve unencoded /\$rpc/ and ?\$unique= query; saw $recordedUrls",
            )
        }
    }

    @Test
    fun testApiServiceHeadersIncludeMobileSafariUserAgentAndNormalizeVanityOrigin() {
        assertEquals(
            "https://antigravity.google.com",
            SapisidHashGenerator.normalizeOrigin("https://antigravity.google/r/abc-123"),
        )
        assertEquals(
            "https://antigravity.google.com",
            SapisidHashGenerator.normalizeOrigin("https://ANTIGRAVITY.GOOGLE"),
        )

        val headers = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = "SAPISID=test_val; SID=test_sid",
            origin = "https://antigravity.google/r/abc-123",
            apiKey = "AI" + "zaSyUAHEADER0000000000000000000000000",
            authUser = "0",
            timestampSeconds = 1_750_000_000L,
        )
        assertEquals(SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT, headers["User-Agent"])
        assertEquals("https://antigravity.google.com", headers["Origin"])
        assertEquals("https://antigravity.google.com/", headers["Referer"])
        assertTrue(headers["Authorization"]?.startsWith("SAPISIDHASH ") == true)
    }

    @Test
    fun testVerifyConnectionDefersSlowInitialTrajectorySyncInsteadOfTimingOut504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFASTHANDSHAKE00000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val secretCookie = "SUPER_SECRET_SAPISID_VALUE_999"
            var observedUserAgent: String? = null

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        observedUserAgent = request.headers["User-Agent"]
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        // Simulate a slow VPN / large trajectory list stalling beyond the initial sync soft cap
                        kotlinx.coroutines.delay(15_000L)
                        respond("", HttpStatusCode.OK)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookie; SID=sid_token",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val startedMs = currentTimeMillis()
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            val elapsedMs = currentTimeMillis() - startedMs

            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertEquals(validKey, handshake.resolvedRelayApiKey)
            assertTrue(handshake.isSelectedHostOnline)
            assertTrue(handshake.summaries.isEmpty(), "Stalled initial sync must be deferred rather than blocking handshake")
            assertTrue(elapsedMs < 12_000L, "Handshake must complete well before 22s hard cap even when initial sync stalls; took ${elapsedMs}ms")
            assertEquals(SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT, observedUserAgent)

            val diag = client.currentHandshakeDiagnostic()
            assertTrue(diag.contains("engine=${platformTransportEngineName()}"), "Expected engine in diagnostic: $diag")
            assertTrue(diag.contains("origin=antigravity.google.com"), "Expected canonical origin in diagnostic: $diag")
            assertTrue(diag.contains("sync:deferred"), "Expected sync:deferred breadcrumb in diagnostic: $diag")
            assertTrue(!diag.contains(secretCookie), "Diagnostic must never leak raw cookie values: $diag")
            assertTrue(!diag.contains(validKey), "Diagnostic must never leak full API key: $diag")
        }
    }

    @Test
    fun testResolveCloudRelayInstanceFailsFastOnPrimary504WithoutProbingFallbackAuthUsers() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAILFAST5040000000000000000000000"
            val secretCookie = "SECRET_SAPISID_SHOULD_NOT_LEAK_504"
            val probedAuthUsers = mutableListOf<String?>()

            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    probedAuthUsers.add(request.headers["X-Goog-AuthUser"])
                    respond(
                        content = "Gateway Timeout",
                        status = HttpStatusCode.GatewayTimeout,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                } else {
                    respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "mac09x8y7z-golden-star",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/mac09x8y7z-golden-star",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=$secretCookie; SID=sid_504",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.resolveCloudRelayInstance(allowCrossHostFallback = true)
            }
            assertEquals(504, err.statusCode)
            assertEquals(
                listOf<String?>("0"),
                probedAuthUsers,
                "Primary HTTP 504 must fail fast instead of burning timeout probing authUser=1..4",
            )
            val diag = client.currentHandshakeDiagnostic()
            assertTrue(diag.contains("resolve:failFast"), "Expected resolve:failFast trace in diagnostic: $diag")
            assertTrue(!diag.contains(secretCookie), "Diagnostic must never leak secret cookie value: $diag")
            assertTrue(!diag.contains(validKey), "Diagnostic must never leak API key value: $diag")
        }
    }

    @Test
    fun testResolveCloudRelayInstanceThrows404NotUnauthorizedWhenHttp200ReturnsEmptyInstances() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyEMPTY200KEY0000000000000000000000"

            val engine = MockEngine { request ->
                if (request.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = ")]}'\n[[],5]",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = "golden-star",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/golden-star",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.resolveCloudRelayInstance(allowCrossHostFallback = true)
            }
            assertEquals(
                404,
                err.statusCode,
                "Empty HTTP 200 ListInstances must throw actionable 404 instead of Unauthorized login loop",
            )
        }
    }

    @Test
    fun testVerifyConnectionCompletesEvenWhenInitialProxyCommandFailsWith504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyPROXY504OK00000000000000000000000"
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = "Gateway Timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = rawUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$rawUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertEquals(rawUuid, handshake.resolvedInstanceUuid)
            assertTrue(handshake.isSelectedHostOnline)
            assertFalse(handshake.initialSyncCompleted)
            assertTrue(handshake.succeededInstanceUuids.isEmpty())
            assertTrue(handshake.summaries.isEmpty())
        }
    }

    @Test
    fun testInstanceNotRegisteredBoq400ClassificationAndUserFacingFormat() {
        val boqBody = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
        assertTrue(ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(400, boqBody))
        assertFalse(ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, boqBody))
        assertTrue(ProtocolCompatibilityEngine.isInstanceNotRegisteredError(AntigravityRpcError.HttpError(400, boqBody)))

        val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRpcError.HttpError(400, boqBody),
        )
        assertTrue(formatted.contains("offline", ignoreCase = true), "Expected clean offline guidance, got: $formatted")
        assertFalse(formatted.contains("type.googleapis.com"), "Raw protobuf @type must not leak: $formatted")
        assertFalse(formatted.contains("[9,"), "Raw Boq JSON must not leak: $formatted")
    }

    @Test
    fun testCloudRelayFailoverOnHttp400InstanceNotRegisteredToSameMacSiblingWindow() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAILOVER4000000000000000000000000"
            val deadUuid = "devstation-mac-mini-local-swift-vapor"
            val liveUuid = "devstation-mac-mini-local-game-loop"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        // Relay still reports both windows as status=1 CONNECTED even though swift-vapor died
                        respond(
                            content = """[[["$deadUuid",["$deadUuid","2.33.0",true],1,[1740000000,0]],["$liveUuid",["$liveUuid","2.33.0",true],1,[1740000005,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        if (bodyText.contains(deadUuid)) {
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = """{"workspaces":[{"workspaceUri":"file:///Users/mini/PocketAntigravity","displayName":"PocketAntigravity"}]}"""
                            val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = deadUuid,
                hostname = deadUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$deadUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val workspaces = client.getWorkspaceInfos()
            assertEquals(1, workspaces.size)
            assertEquals("PocketAntigravity", workspaces.first().displayName)
            assertEquals(liveUuid, client.currentResolvedInstanceUuid())
            val deadInstance = client.currentCachedRelayInstances().firstOrNull { it.uuid == deadUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, deadInstance?.status)
        }
    }

    @Test
    fun testVerifyConnectionDirectUuidFallbackProbesLivenessAndMarksUnregisteredOffline() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyDIRECTUUID00000000000000000000000"
            val deadUuid = "devstation-mac-mini-local-swift-vapor"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = "[]",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = deadUuid,
                hostname = deadUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$deadUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val handshake = client.verifyConnection(allowCrossHostFallback = false)
            assertFalse(handshake.isSelectedHostOnline, "Unregistered 39-char UUID must NOT be fabricated as online")
            assertFalse(handshake.initialSyncCompleted)
            assertTrue(handshake.succeededInstanceUuids.isEmpty())
            val reported = handshake.availableRelayInstances.firstOrNull { it.uuid == deadUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, reported?.status)
        }
    }

    @Test
    fun testProbeHostReachabilityVerifyEndToEndDowngradesZombieConnectedInstance() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyZOMBIEPROBE0000000000000000000000"
            val zombieUuid = "devstation-mac-mini-local-swift-vapor"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$zombieUuid",["$zombieUuid","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = boqUnregistered,
                            status = HttpStatusCode.BadRequest,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = zombieUuid,
                hostname = zombieUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$zombieUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )

            val probe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertFalse(probe.isSelectedHostOnline, "End-to-end probe must detect zombie CONNECTED instance returning HTTP 400")
            val reported = probe.availableRelayInstances.firstOrNull { it.uuid == zombieUuid }
            assertEquals(RelayInstanceStatus.DISCONNECTED, reported?.status)
        }
    }

    @Test
    fun testHeartbeatProbeAutoVerifiesUnverifiedZombieAndSkipsFreshVerifiedOnlineHost() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySTALEHEARTBEAT0000000000000000000"
            val liveUuid = "11111111-live-macbook-v2"
            val zombieUuid = "22222222-sleeping-imac-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var liveProxyProbeCount = 0
            var zombieProxyProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$liveUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]],["$zombieUuid",["Office iMac","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        if (bodyText.contains(zombieUuid)) {
                            zombieProxyProbeCount += 1
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            liveProxyProbeCount += 1
                            // Base64 of "{}" is "e30="
                            respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = liveUuid,
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$liveUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = liveUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Even with verifyEndToEnd = false, unverified instances reported CONNECTED in ListInstances
            //    are probed end-to-end so the sleeping zombie iMac is truthfully downgraded to DISCONNECTED.
            val firstProbe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertTrue(firstProbe.isSelectedHostOnline)
            assertEquals(1, liveProxyProbeCount)
            assertEquals(1, zombieProxyProbeCount)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                firstProbe.availableRelayInstances.first { it.uuid == liveUuid }.status,
            )
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                firstProbe.availableRelayInstances.first { it.uuid == zombieUuid }.status,
            )

            // 2. Immediately running a second lightweight heartbeat skips redundant ProxyCommand for the
            //    freshly verified live MacBook while still re-checking the previously disconnected zombie iMac.
            val secondProbe = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertTrue(secondProbe.isSelectedHostOnline)
            assertEquals(1, liveProxyProbeCount, "Freshly verified live host must not incur redundant ProxyCommand probes within freshness window")
            assertEquals(2, zombieProxyProbeCount, "Previously disconnected host reappearing as CONNECTED must still be verified")
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                secondProbe.availableRelayInstances.first { it.uuid == zombieUuid }.status,
            )
        }
    }

    @Test
    fun testEmptyBodyProxyCommandTupleDecodesWithoutFalse502AndListInstancesOnlineAliases() {
        // 1. Valid empty-body JSPB header tuples must decode as empty payload (NOT throw HTTP 502)
        val emptyWithHeaders = ")]}'\n" + """[null,[["content-type","application/json"],["x-test","ok"]]]"""
        val decoded = CloudRelayJspbCodec.decodeProxyCommandResponse(emptyWithHeaders.encodeToByteArray())
        assertTrue(decoded.payload.isEmpty())
        assertEquals("application/json", decoded.headers["content-type"])
        assertEquals("ok", decoded.headers["x-test"])

        val emptyNoHeaders = ")]}'\n[null,[]]"
        val decodedEmpty = CloudRelayJspbCodec.decodeProxyCommandResponse(emptyNoHeaders.encodeToByteArray())
        assertTrue(decodedEmpty.payload.isEmpty())
        assertTrue(decodedEmpty.headers.isEmpty())

        // 2. Genuine Boq error trailer `[null, [9, "instance not registered"]]` must still throw HTTP 502
        val boqError = ")]}'\n" + """[null,[9,"instance not registered"]]"""
        var threw502 = false
        try {
            CloudRelayJspbCodec.decodeProxyCommandResponse(boqError.encodeToByteArray())
        } catch (e: AntigravityRpcError.HttpError) {
            threw502 = (e.statusCode == 502)
        }
        assertTrue(threw502, "Boq error trailer must still throw HTTP 502")

        // 3. Forward-compatible ListInstances online status strings, string-form metadata, and omitted JsonObject status
        val aliasList = ")]}'\n" + """[[["uuid-online","Venciallee","ONLINE",null,"2.34.0"],["uuid-active",["dark-ray","2.34.0",true],"ACTIVE",null],["uuid-offline",["old-mac","2.34.0",true],"OFFLINE",null]],5]"""
        val instances = CloudRelayJspbCodec.decodeListInstancesResponse(aliasList.encodeToByteArray())
        assertEquals(3, instances.size)
        assertEquals("Venciallee", instances[0].name)
        assertEquals("2.34.0", instances[0].version)
        assertEquals(RelayInstanceStatus.CONNECTED, instances[0].status)
        assertEquals(RelayInstanceStatus.CONNECTED, instances[1].status)
        assertEquals(RelayInstanceStatus.DISCONNECTED, instances[2].status)

        val omittedObjStatus = """{"instances":[{"uuid":"uuid-obj-v2","name":"Venciallee"}]}"""
        val objInstances = CloudRelayJspbCodec.decodeListInstancesResponse(omittedObjStatus.encodeToByteArray())
        assertEquals(1, objInstances.size)
        assertEquals(RelayInstanceStatus.CONNECTED, objInstances[0].status)
    }

    @Test
    fun testRelayProbeToleratesTransient504EmptyBodyDesktop501AndPropagates401() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyTRANSIENTPROBE0000000000000000000"
            val miniUuid = "11111111-mac-mini-v2"
            val vencialleeUuid = "22222222-venciallee-v2"
            val darkRayUuid = "33333333-dark-ray-v2"
            var darkRayMode = "504"
            var darkRayAttempts = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$miniUuid",["mac-mini","2.34.0",true],1,[1740000000,0]],["$vencialleeUuid",["Venciallee","2.34.0",true],1,[1740000000,0]],["$darkRayUuid",["dark-ray","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(vencialleeUuid) -> respond(
                                content = """)]}'\n[null,[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(darkRayUuid) -> {
                                darkRayAttempts += 1
                                when {
                                    darkRayMode == "401" -> respond(
                                        content = "UNAUTHENTICATED",
                                        status = HttpStatusCode.Unauthorized,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    darkRayMode == "501" -> respond(
                                        content = "unimplemented",
                                        status = HttpStatusCode.NotImplemented,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    darkRayMode == "flaky-then-ok" && darkRayAttempts % 2 == 0 -> respond(
                                        content = """["e30=",[["content-type","application/json"]]]""",
                                        status = HttpStatusCode.OK,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                    else -> respond(
                                        content = "gateway timeout",
                                        status = HttpStatusCode.GatewayTimeout,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                }
                            }
                            else -> respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = miniUuid,
                hostname = "mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$miniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = miniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Strike 1 lightweight heartbeat: empty-body venciallee is CONNECTED; single 504 dark-ray stays CONNECTED
            val strike1 = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == miniUuid }.status)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == vencialleeUuid }.status)
            assertEquals(RelayInstanceStatus.CONNECTED, strike1.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 2. Strike 2 lightweight heartbeat: 2nd consecutive 504 downgrades silent dark-ray to DISCONNECTED
            val strike2 = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.DISCONNECTED, strike2.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 3. Desktop HTTP 501 proves tunnel liveness and brings dark-ray back to CONNECTED
            darkRayMode = "501"
            val recovered = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
            assertEquals(RelayInstanceStatus.CONNECTED, recovered.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 4. Explicit verifyEndToEnd = true retries once on transient 504 and keeps dark-ray CONNECTED when retry succeeds
            darkRayMode = "flaky-then-ok"
            if (darkRayAttempts % 2 == 1) {
                darkRayAttempts += 1
            }
            val verifiedAfterRetry = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertEquals(RelayInstanceStatus.CONNECTED, verifiedAfterRetry.availableRelayInstances.first { it.uuid == darkRayUuid }.status)

            // 5. HTTP 401 Unauthorized propagates instead of silently downgrading host to DISCONNECTED
            darkRayMode = "401"
            var threwUnauthorized = false
            try {
                client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            } catch (_: AntigravityRpcError.Unauthorized) {
                threwUnauthorized = true
            }
            assertTrue(threwUnauthorized, "HTTP 401 must propagate as AntigravityRpcError.Unauthorized")
        }
    }

    @Test
    fun testFederatedSyncAndVerifyConnectionPreserveOnlinePeerOnTransient504() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFEDTIMEOUT00000000000000000000000"
            val miniUuid = "11111111-fed-mini-v2"
            val slowPeerUuid = "22222222-fed-slow-v2"
            val unregPeerUuid = "33333333-fed-unreg-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$miniUuid",["mac-mini","2.34.0",true],1,[1740000000,0]],["$slowPeerUuid",["Venciallee","2.34.0",true],1,[1740000000,0]],["$unregPeerUuid",["dead-mac","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(slowPeerUuid) -> respond(
                                content = "upstream timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(unregPeerUuid) -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            else -> {
                                val payload = """{"workspaces":[],"trajectorySummaries":{}}"""
                                val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                respond(
                                    content = """["$b64",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = miniUuid,
                hostname = "mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$miniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = miniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // verifyConnection: slow peer timing out stays CONNECTED and triggers deferred hydration (initialSyncCompleted = false),
            // while definitively unregistered peer becomes DISCONNECTED.
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertTrue(handshake.isSelectedHostOnline)
            assertTrue(miniUuid in handshake.succeededInstanceUuids)
            assertFalse(handshake.initialSyncCompleted, "Partial peer timeout must leave initialSyncCompleted=false so deferred sync hydrates slow peer")
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                handshake.availableRelayInstances.first { it.uuid == slowPeerUuid }.status,
            )
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                handshake.availableRelayInstances.first { it.uuid == unregPeerUuid }.status,
            )
        }
    }

    @Test
    fun testTransientExplicitProbeNeverPoisonsCacheOrSnapsBackToStaleOfflineHost() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySETTINGS503FIX0000000000000000000"
            val staleMiniUuid = "11111111-devstation-mini-v2"
            val darkRayUuid = "22222222-demo-mac-studio-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var darkRayStatus = "ok"
            var miniOnlineInList = false
            var allDisconnectedInList = false
            var darkRayProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val miniCode = if (miniOnlineInList && !allDisconnectedInList) 1 else 2
                        val darkRayCode = if (allDisconnectedInList) 2 else 1
                        respond(
                            content = """[[["$staleMiniUuid",["devstation-mac-mini-local-swift-vapor","2.36.0-2",true],$miniCode,[1740000000,0]],["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0-2",true],$darkRayCode,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        when {
                            bodyText.contains(staleMiniUuid) -> respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            bodyText.contains(darkRayUuid) -> {
                                darkRayProbeCount += 1
                                if (darkRayStatus == "504") {
                                    respond(
                                        content = "gateway timeout",
                                        status = HttpStatusCode.GatewayTimeout,
                                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                    )
                                } else {
                                    val payload = """{"workspaces":[],"trajectorySummaries":{}}"""
                                    val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                                    respond(
                                        content = """["$b64",[["content-type","application/json"]]]""",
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

            // Client was originally saved pointing at the now-offline Mac mini, but cross-host handshake promotes dark-ray
            val savedMiniHost = RemoteHostInstance(
                instanceId = staleMiniUuid,
                hostname = "devstation-mac-mini-local-swift-vapor",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$staleMiniUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = savedMiniHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = staleMiniUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Handshake cross-host promotes dark-ray and verifies it live
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertTrue(handshake.isSelectedHostOnline)
            assertEquals(darkRayUuid, handshake.resolvedInstanceUuid)
            val probesAfterHandshake = darkRayProbeCount

            // 2. Passive Settings entry (verifyEndToEnd = false) skips redundant ProxyCommand on freshly verified dark-ray
            darkRayStatus = "504"
            val passiveProbe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = false)
            assertTrue(passiveProbe.isSelectedHostOnline)
            assertEquals(darkRayUuid, passiveProbe.activeRelayInstance?.uuid)
            assertEquals(probesAfterHandshake, darkRayProbeCount, "Passive probe must respect 120s freshness window")

            // 3. Explicit Refresh (verifyEndToEnd = true) hitting transient 504 on freshly verified dark-ray keeps it CONNECTED on strike 1
            val explicitStrike1 = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertTrue(explicitStrike1.isSelectedHostOnline, "Freshly verified host must not flip offline on strike 1 transient 504")
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                explicitStrike1.availableRelayInstances.first { it.uuid == darkRayUuid }.status,
            )

            // 4. Unverified client hitting mixed zombie (DEFINITELY_OFFLINE) + transient 504 on sole live host throws HTTP 504
            //    (NOT fake 503 No reachable) and prunes only the confirmed-dead zombie without poisoning dark-ray in cache.
            miniOnlineInList = true
            val coldClient = AntigravityKmpRpcClient(
                host = savedMiniHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = staleMiniUuid,
                httpClientOverride = HttpClient(engine),
            )
            var thrownError: AntigravityRpcError.HttpError? = null
            try {
                coldClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            } catch (e: AntigravityRpcError.HttpError) {
                thrownError = e
            }
            assertEquals(504, thrownError?.statusCode, "Transient-only probe failure must throw HTTP 504 instead of downgrading all hosts")
            val cachedAfterTransient = coldClient.currentCachedRelayInstances()
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                cachedAfterTransient.first { it.uuid == staleMiniUuid }.status,
                "Confirmed-dead zombie must still be downgraded in cache",
            )
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                cachedAfterTransient.first { it.uuid == darkRayUuid }.status,
                "Transiently timed-out live host must not be poisoned to DISCONNECTED in cache",
            )

            // 5. When all instances genuinely go offline in ListInstances, promoted client stays anchored on dark-ray
            //    instead of snapping back to stale initial targetInstanceIdentifier (staleMiniUuid).
            allDisconnectedInList = true
            val allOfflineProbe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = false)
            assertFalse(allOfflineProbe.isSelectedHostOnline)
            assertEquals(
                darkRayUuid,
                allOfflineProbe.activeRelayInstance?.uuid,
                "probeHostReachability must keep resolved active host instead of snapping back to stale targetInstanceIdentifier",
            )
        }
    }

    @Test
    fun testCookieAllowlistOAuthRejectionSetCookieRotationAndAntiBanNoBruteForce() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Cookie allowlist drops analytics/ad cookies & rejects OAuth Bearer / ya29.* / 1//* tokens
            val mixedRawCookie =
                "_ga=GA1.1.123; SAPISID=sap_val; NID=511=ad_track; __Secure-1PSID=psid_1; SIDCC=sidcc_v1; OTZ=analytics; __Secure-1PSIDTS=ts_v1"
            val sanitized = SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(mixedRawCookie)
            assertEquals(
                "SAPISID=sap_val; __Secure-1PSID=psid_1; SIDCC=sidcc_v1; __Secure-1PSIDTS=ts_v1",
                sanitized,
            )
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("Bearer ya29.a0AfH6SM"))
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("ya29.a0AfH6SM"))
            assertEquals("", SapisidHashGenerator.sanitizeGoogleRelayCookieHeader("1//0gRefreshToken"))
            assertFalse(SapisidHashGenerator.hasRequiredGoogleAuthCookies("Bearer ya29.a0AfH6SM"))
            assertFalse(SapisidHashGenerator.hasRequiredGoogleAuthCookies("ya29.a0AfH6SM"))
            assertEquals(null, SapisidHashGenerator.computeAuthorizationHeader("Bearer ya29.a0AfH6SM", timestampSeconds = 1700000000L))

            // 2. Set-Cookie rotation updates rolling SIDCC / __Secure-1PSIDTS and deletes Max-Age=0 cookies
            val rotated = SapisidHashGenerator.applySetCookieHeaders(
                currentCookieHeader = sanitized,
                setCookieHeaders = listOf(
                    "SIDCC=sidcc_v2; Path=/; Domain=.google.com; Secure; HttpOnly",
                    "__Secure-1PSIDTS=ts_v2; Path=/; Domain=.google.com; Secure; HttpOnly",
                    "NID=ignored_ad_cookie; Path=/; Domain=.google.com",
                    "__Secure-1PSID=deleted; Max-Age=0; Path=/",
                ),
            )
            assertEquals("SAPISID=sap_val; SIDCC=sidcc_v2; __Secure-1PSIDTS=ts_v2", rotated)

            // 3. PlatformRelayUserAgentRegistry overrides User-Agent across ApiService, OnePlatform, and ProxyCommand
            val customAndroidUa =
                "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            try {
                PlatformRelayUserAgentRegistry.overrideUserAgent = customAndroidUa
                val apiHeaders = SapisidHashGenerator.buildApiServiceHeaders(
                    cookieHeader = sanitized,
                    timestampSeconds = 1700000000L,
                )
                val opHeaders = SapisidHashGenerator.buildRemoteAgentOnePlatformHeaders(
                    cookieHeader = sanitized,
                    timestampSeconds = 1700000000L,
                )
                val proxyBody = CloudRelayJspbCodec.encodeProxyCommandRequest(
                    targetInstanceUuid = "inst-1",
                    rpcPath = "/exa.language_server_pb.LanguageServerService/GetWorkspaceInfos",
                    payload = "{}".encodeToByteArray(),
                ).decodeToString()
                assertEquals(customAndroidUa, apiHeaders["User-Agent"])
                assertEquals(customAndroidUa, opHeaders["User-Agent"])
                assertTrue(proxyBody.contains(customAndroidUa))
            } finally {
                PlatformRelayUserAgentRegistry.overrideUserAgent = null
            }

            // 4. Live Set-Cookie rotation in AntigravityKmpRpcClient + ZERO authUser=1..4 brute-force on offline Macs
            val validKey = "AI" + "zaSyANTIBANKEY00000000000000000000000"
            val offlineUuid = "mbp01a2b3c-dark-ray"
            val observedCookies = mutableListOf<String>()
            val observedAuthUsers = mutableListOf<String>()
            val forwardedSetCookies = mutableListOf<Pair<String, List<String>>>()
            var htmlScrapeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/" || path.startsWith("/r/") || path.endsWith(".js") -> {
                        htmlScrapeCount += 1
                        respond("", HttpStatusCode.NotFound)
                    }
                    path.endsWith("/ListInstances") -> {
                        observedCookies.add(request.headers["Cookie"].orEmpty())
                        observedAuthUsers.add(request.headers["X-Goog-AuthUser"].orEmpty())
                        if (observedCookies.size == 1) {
                            // First ListInstances returns an OFFLINE instance (status 2 = DISCONNECTED) + Set-Cookie rotation
                            respond(
                                content = """[[["$offlineUuid",["dark-ray","2.33.0",true],2,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(
                                    HttpHeaders.ContentType to listOf("application/json+protobuf"),
                                    HttpHeaders.SetCookie to listOf(
                                        "SIDCC=rotated_sidcc_live_2; Path=/; Domain=.google.com; Secure; HttpOnly",
                                        "_ga=GA1.1.999999; Path=/",
                                    ),
                                ),
                            )
                        } else {
                            // Second call returns generic 403 PERMISSION_DENIED (NOT an invalid API key!)
                            respond(
                                content = """{"error":{"code":403,"status":"PERMISSION_DENIED","message":"The caller does not have permission"}}""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = offlineUuid,
                hostname = "dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$offlineUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; SIDCC=sidcc_initial; _ga=drop_me",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
                onSetCookieReceived = { origin, hdrs -> forwardedSetCookies.add(origin to hdrs) },
            )

            val resolution = client.resolveCloudRelayInstance(preferredIdentifier = offlineUuid, allowCrossHostFallback = true)
            assertEquals(RelayInstanceStatus.DISCONNECTED, resolution.selected.status)
            assertEquals(
                listOf("0"),
                observedAuthUsers,
                "Offline primary ListInstances must NEVER brute-force authUser=1..4",
            )
            assertEquals(
                "SAPISID=sap_live; SID=sid_live; SIDCC=sidcc_initial",
                observedCookies.first(),
                "Analytics cookies must be stripped from outbound Cookie header",
            )
            assertEquals(1, forwardedSetCookies.size)

            // Subsequent call MUST send the rotated SIDCC=rotated_sidcc_live_2 AND generic 403 must NOT scrape HTML/JS
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            assertEquals(
                "SAPISID=sap_live; SID=sid_live; SIDCC=rotated_sidcc_live_2",
                observedCookies.last(),
                "Subsequent RPCs must use rotated SIDCC from Set-Cookie instead of replaying stale SIDCC",
            )
            assertEquals(
                0,
                htmlScrapeCount,
                "Generic 403 PERMISSION_DENIED must never trigger HTML/JS scraping or API key rotation",
            )
        }
    }

    @Test
    fun testCloudOnlyDecoupledReachabilityWhenAllMacsOfflineOrEmptyAnd401Propagates() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyDECOUPLEDCLOUDKEY00000000000000000"
            val offlineUuid = "offline-mac-decoupled-1"
            var listInstancesMode = "all_offline" // "all_offline", "empty"
            var cloudStatus = HttpStatusCode.OK

            val engine = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> {
                        val body = if (listInstancesMode == "empty") {
                            "[[]]"
                        } else {
                            """[[["$offlineUuid",["devstation-mac-mini","2.36.0",true],2,[1740000000,0]]],5]"""
                        }
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListProjects") -> {
                        if (cloudStatus == HttpStatusCode.Unauthorized) {
                            respond(
                                content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                                status = HttpStatusCode.Unauthorized,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListConversations") -> {
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // 1. All local Macs DISCONNECTED + Direct OnePlatform Cloud 200 OK
            val host = RemoteHostInstance(
                instanceId = offlineUuid,
                hostname = "devstation-mac-mini",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$offlineUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertFalse(handshake.isSelectedHostOnline, "Offline local Mac must remain offline")
            assertTrue(handshake.isCloudReachable, "Direct OnePlatform Cloud must report reachable independently of local Macs")

            val probe = client.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertFalse(probe.isSelectedHostOnline)
            assertTrue(probe.isCloudReachable)

            // 2. Empty ListInstances ([[]]) + Direct OnePlatform Cloud 200 OK -> succeeds in Cloud-only mode
            listInstancesMode = "empty"
            val emptyHost = RemoteHostInstance(
                instanceId = "auto",
                hostname = "Antigravity Cloud",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/auto",
            )
            val emptyClient = AntigravityKmpRpcClient(
                host = emptyHost,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val emptyHandshake = emptyClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("antigravity-cloud", emptyHandshake.resolvedInstanceUuid)
            assertFalse(emptyHandshake.isSelectedHostOnline)
            assertTrue(emptyHandshake.isCloudReachable)
            val emptyProbe = emptyClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            assertFalse(emptyProbe.isSelectedHostOnline)
            assertTrue(emptyProbe.isCloudReachable)

            // 3. Direct OnePlatform HTTP 401 must propagate Unauthorized (never look online)
            cloudStatus = HttpStatusCode.Unauthorized
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                emptyClient.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            }
            client.close()
            emptyClient.close()
        }
    }

    @Test
    fun testExtractAllWebApiKeysPrioritizesConfigServiceAndExcludesFeedbackAndFirebase() {
        val feedbackKey = "AI" + "zaSyFEEDBACKKEY0000000000000000000000"
        val firebaseKey = "AI" + "zaSyFIREBASEKEY1111111111111111111111"
        val configKey = "AI" + "zaSyREALCONFIGKEY22222222222222222222"
        // Place Feedback & Firebase BEFORE ConfigService.API_KEY to verify strict prioritization & exclusion.
        val bundleJs = """
            Kh.FEEDBACK_ONEPLATFORM_API_KEY="$feedbackKey";
            uSb={apiKey:"$firebaseKey",authDomain:"antigravity-2.firebaseapp.com",messagingSenderId:"12345"};
            _.Zg.ConfigService.API_KEY="$configKey";
        """.trimIndent()

        val extracted = SapisidHashGenerator.extractAllWebApiKeys(bundleJs)
        assertEquals(listOf(configKey), extracted, "Must pick ConfigService.API_KEY and exclude Feedback/Firebase keys")

        val headers = SapisidHashGenerator.buildApiServiceHeaders(
            cookieHeader = "SAPISID=sap_hdr; SID=sid_hdr",
            origin = "https://antigravity.google.com",
            authUser = "0",
            apiKey = configKey,
            timestampSeconds = 1_740_000_000L,
        )
        assertEquals("https://antigravity.google.com", headers["X-Origin"])
        assertEquals("https://antigravity.google.com", headers["X-Referer"])
        assertEquals("https://antigravity.google.com/", headers["Referer"])
    }

    @Test
    fun testVerifyConnectionWithBlockedFirebaseKeyCoalescesSingleDiscoveryRotatesAndInvalidatesPrewarm() = runTest {
        withContext(Dispatchers.Default) {
            val firebaseKey = "AI" + "zaSyFIREBASEKEY1111111111111111111111"
            val feedbackKey = "AI" + "zaSyFEEDBACKKEY0000000000000000000000"
            val realKey = "AI" + "zaSyREALCONFIGKEY22222222222222222222"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            var htmlFetchCount = 0
            var jsFetchCount = 0
            var cloudProjectsSuccessCount = 0

            val engine = MockEngine { request ->
                val urlStr = request.url.toString()
                val path = request.url.encodedPath
                val sentKey = request.headers["X-Goog-Api-Key"]
                when {
                    path == "/r/$hostUuid" -> {
                        htmlFetchCount += 1
                        respond(
                            content = """
                                <html><head>
                                <script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/k=boq-jetski.GoogleAntigravity/m=_b"></script>
                                </head></html>
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    urlStr.contains("boq-jetski") -> {
                        jsFetchCount += 1
                        delay(40)
                        respond(
                            content = """
                                Kh.FEEDBACK_ONEPLATFORM_API_KEY="$feedbackKey";
                                uSb={apiKey:"$firebaseKey",authDomain:"antigravity.firebaseapp.com"};
                                _.Zg.ConfigService.API_KEY="$realKey";
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
                        )
                    }
                    path.endsWith("/ListInstances") -> {
                        if (sentKey == realKey) {
                            respond(
                                content = """[[["$hostUuid",["Studio Mac","2.33.0",true],2,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[7,"Requests to this API cloudcode-pa.googleapis.com method devtools_jetski_boq_api_proto.ApiService.ListInstances are blocked."]""",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ListProjects") -> {
                        if (sentKey == realKey) {
                            cloudProjectsSuccessCount += 1
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = "Requests to this API aicode.googleapis.com method ListProjects are blocked.",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    }
                    path.endsWith("/ListConversations") -> {
                        if (sentKey == realKey) {
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = "Requests to this API aicode.googleapis.com method ListConversations are blocked.",
                                status = HttpStatusCode.Forbidden,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Studio Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = firebaseKey,
                httpClientOverride = HttpClient(engine),
            )
            val handshake = client.verifyConnection(allowCrossHostFallback = true)
            assertEquals(1, htmlFetchCount, "HTML must be fetched exactly once (no prewarm/concurrent discovery storm)")
            assertEquals(1, jsFetchCount, "boq-jetski JS bundle must be fetched exactly once")
            assertEquals(realKey, handshake.resolvedRelayApiKey)
            assertEquals(realKey, client.currentRelayApiKey())
            assertTrue(handshake.isCloudReachable, "Fresh Cloud sync after key rotation must succeed")
            assertTrue(cloudProjectsSuccessCount >= 1, "Prewarm failed with bad key must be cancelled and re-run with rotated key")
            client.close()
        }
    }

    @Test
    fun testDiscoveryWallClockTimeoutBoundsSlowJsBundleAndFailsFastWith403() = runTest {
        withContext(Dispatchers.Default) {
            val badKey = "AI" + "zaSySTALEBADKEY0000000000000000000000"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path == "/r/$hostUuid" -> {
                        respond(
                            content = """<html><head><script src="https://www.gstatic.com/_/mss/boq-jetski/_/js/m=_b"></script></head></html>""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "text/html"),
                        )
                    }
                    request.url.toString().contains("boq-jetski") -> {
                        delay(5_000L)
                        respond("/* too slow */", HttpStatusCode.OK)
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[7,"Requests to this API devtools_jetski_boq_api_proto.ApiService method ListInstances are blocked."]""",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = badKey,
                httpClientOverride = HttpClient(engine),
            )
            client.apiKeyDiscoveryTimeoutMs = 350L
            val startedMs = currentTimeMillis()
            val err = assertFailsWith<AntigravityRpcError.Unauthorized> {
                client.listRelayInstances(authUserOverride = "0")
            }
            val elapsedMs = currentTimeMillis() - startedMs
            assertTrue(elapsedMs < 2_500L, "Wall-clock timeout must abort stalled JS bundle quickly, took ${elapsedMs}ms")
            assertTrue(err.detail.contains("HTTP 403"), "Must surface real HTTP 403 instead of hanging into 504: ${err.detail}")
            client.close()
        }
    }

    @Test
    fun testProgressiveDeadCooldownFreshTimestampBypassAndExplicitVerifyRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyCOOLDOWNTEST000000000000000000000"
            val hostUuid = "mbp01a2b3c-dark-ray"
            var instanceUpdatedSec = 1740000000L
            var proxyAlive = false
            var proxyProbeCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[$instanceUpdatedSec,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyProbeCount += 1
                        if (proxyAlive) {
                            val payload = """{"workspaceInfos":[]}"""
                            val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[9,"instance not registered"]""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "mbp01a2b3c-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = false

            // 1. Seed initial ListInstances + mark disconnected (enters strike-1 8s cooldown with observed ts)
            val initial = client.resolveCloudRelayInstance(preferredIdentifier = hostUuid, allowCrossHostFallback = false)
            assertEquals(RelayInstanceStatus.CONNECTED, initial.selected.status)
            client.markRelayInstancesDisconnected(setOf(hostUuid))
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                client.currentCachedRelayInstances().first().status,
            )

            // 2. Desktop tunnel re-registers with a NEWER updatedAt timestamp -> federated sync must NOT suppress it!
            instanceUpdatedSec = 1740000120L
            proxyAlive = true
            val synced = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = false,
                targetInstanceUuid = null,
                includeLocal = true,
                includeCloud = false,
            )
            assertTrue(
                synced.succeededInstanceUuids.contains(hostUuid),
                "Newer ListInstances updatedAt must bypass stale dead cooldown immediately; succeeded=${synced.succeededInstanceUuids}",
            )

            // 3. Even if updatedAt stays identical, explicit verifyEndToEnd=true probe must bypass dead cooldown & heal!
            client.markRelayInstancesDisconnected(setOf(hostUuid))
            val probeCallsBefore = proxyProbeCount
            val verifiedProbe = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
            )
            assertTrue(verifiedProbe.isSelectedHostOnline, "Explicit verifyEndToEnd probe must re-test & recover host")
            assertTrue(proxyProbeCount > probeCallsBefore, "Explicit probe must issue live ProxyCommand check")
            client.close()
        }
    }

    @Test
    fun testSetTargetRelayInstanceUpdatesMutableHostNameForSameHostFamilyRotation() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyFAMILYROTATE000000000000000000000"
            val oldUuid = "uuid-devmac-old-v2"
            val newUuid = "uuid-devmac-new-v2"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$oldUuid",["devmac01a2-dark-ray","2.36.0",true],2,[1740000000,0]],["$newUuid",["devmac01a2-bright-sky","2.36.0",true],1,[1740000090,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // Initial host had a generic placeholder hostname ("Antigravity Desktop")
            val host = RemoteHostInstance(
                instanceId = "auto",
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/auto",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.setTargetRelayInstance(oldUuid, "devmac01a2-dark-ray")
            val resolved = client.resolveCloudRelayInstance(
                preferredIdentifier = oldUuid,
                allowCrossHostFallback = false,
            )
            assertEquals(newUuid, resolved.selected.uuid, "Must resolve rotated same-host-family online UUID")
            assertEquals("devmac01a2-bright-sky", resolved.selected.name)
            assertEquals(RelayInstanceStatus.CONNECTED, resolved.selected.status)
            client.close()
        }
    }

    @Test
    fun testConciseOfflineReasonAndRetryCountdownFormatting() {
        assertEquals(
            "No internet connection",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = false,
                requiresCloudSignIn = false,
                errorText = null,
                isChinese = false,
            ),
        )
        assertEquals(
            "Google 登录已过期，需重新登录",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = true,
                errorText = "HTTP 401",
                isChinese = true,
            ),
        )
        assertEquals(
            "Desktop offline or tunnel disconnected",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = false,
                errorText = "HTTP 400: instance not registered",
                isChinese = false,
            ),
        )
        assertEquals(
            "Connection timed out",
            ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = true,
                requiresCloudSignIn = false,
                errorText = "Cloud Relay handshake timed out after 28s",
                isChinese = false,
            ),
        )
        assertEquals("Auto-retrying in 12s", ConnectionPowerPolicy.formatRetryCountdownLabel(12, isChinese = false))
        assertEquals("12 秒后自动重连", ConnectionPowerPolicy.formatRetryCountdownLabel(12, isChinese = true))
        assertEquals("Retrying now…", ConnectionPowerPolicy.formatRetryCountdownLabel(0, isChinese = false))
    }

    @Test
    fun testNonCriticalMetadataRpcTimeoutDoesNotPoisonOnlineHostAndPoolResetDebounces() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyMETATIMEOUT000000000000000000000"
            val hostUuid = "uuid-meta-timeout-v2"
            var userStatusTimeouts = 0
            var workspaceSuccesses = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val unique = request.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetUserStatus" -> {
                        userStatusTimeouts += 1
                        respond(
                            content = """{"error":{"message":"Gateway timeout"}}""",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        workspaceSuccesses += 1
                        val payload = if (unique == "GetAllCascadeTrajectories") {
                            """{"trajectorySummaries":{}}"""
                        } else {
                            """{"workspaceInfos":[]}"""
                        }
                        val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "devmac01a2-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            client.allowCloudDesktopRelayFallback = false

            // 1. Seed online host via ListInstances
            val resolved = client.resolveCloudRelayInstance(preferredIdentifier = hostUuid, allowCrossHostFallback = false)
            assertEquals(RelayInstanceStatus.CONNECTED, resolved.selected.status)

            // 2. Repeated GetUserStatus 504 timeouts must NOT poison the online host into DISCONNECTED / cooldown
            repeat(3) {
                assertNull(client.fetchUserProfile(instanceUuidOverride = hostUuid))
            }
            assertEquals(3, userStatusTimeouts)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().first().status,
                "Non-critical GetUserStatus timeout must never downgrade online host to DISCONNECTED",
            )

            // 3. Subsequent core sync must succeed immediately without being suppressed by timeout cooldown
            val synced = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = false,
                targetInstanceUuid = null,
                includeLocal = true,
                includeCloud = false,
            )
            assertTrue(
                synced.succeededInstanceUuids.contains(hostUuid),
                "Online host must stay reachable after GetUserStatus timeouts; succeeded=${synced.succeededInstanceUuids}",
            )
            assertTrue(workspaceSuccesses > 0)

            // 4. Transport connection pool reset debounces rapid non-forced calls and honors force=true
            assertEquals(0, client.transportPoolResetCount)
            client.resetTransportConnectionPool(reason = "foreground", force = false)
            assertEquals(1, client.transportPoolResetCount)
            client.resetTransportConnectionPool(reason = "duplicate_within_3s", force = false)
            assertEquals(1, client.transportPoolResetCount, "Non-forced pool reset within 3s must debounce")
            client.resetTransportConnectionPool(reason = "reconnectNow", force = true)
            assertEquals(2, client.transportPoolResetCount, "Forced pool reset must execute immediately")
            client.close()
        }
    }

    @Test
    fun testFoldedDarwinSetCookieSplittingAndSingleFlightSilentHeadlessRenewalOn401() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Comma-folded Set-Cookie header from Ktor Darwin / NSHTTPURLResponse.allHeaderFields
            //    must split cleanly without breaking on `Expires=Sat, 04-Dec-2027 08:00:00 GMT`.
            val foldedHeader =
                "SIDCC=sidcc_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; priority=high, " +
                    "__Secure-1PSIDCC=psidcc1_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; Secure; HttpOnly, " +
                    "__Secure-3PSIDCC=psidcc3_v2; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/; domain=.google.com; Secure; HttpOnly; SameSite=none, " +
                    "__Secure-1PSIDTS=; Max-Age=0; path=/"
            val split = SapisidHashGenerator.splitFoldedSetCookieHeader(foldedHeader)
            assertEquals(4, split.size, "Folded header must split into 4 individual Set-Cookie directives: $split")

            val rotated = SapisidHashGenerator.applySetCookieHeaders(
                currentCookieHeader = "SAPISID=sap_1; SID=sid_1; SIDCC=sidcc_v1; __Secure-1PSIDCC=psidcc1_v1; __Secure-1PSIDTS=old_ts",
                setCookieHeaders = listOf(foldedHeader),
            )
            assertEquals(
                "SAPISID=sap_1; SID=sid_1; SIDCC=sidcc_v2; __Secure-1PSIDCC=psidcc1_v2; __Secure-3PSIDCC=psidcc3_v2",
                rotated,
                "All folded rotating cookies must update and Max-Age=0 deletions must apply",
            )

            // 2. Reactive 401 on ListInstances triggers single-flight silent headless renewal & retries cleanly
            val validKey = "AI" + "zaSySILENTRENEW000000000000000000000"
            val refreshedKey = "AI" + "zaSySILENTRENEWNEWKEY000000000000000"
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000009-v2"
            var renewCalls = 0
            val observedCookies = mutableListOf<String>()

            val engine = MockEngine { request ->
                val cookie = request.headers["Cookie"].orEmpty()
                observedCookies.add(cookie)
                if (cookie.contains("psidts_fresh")) {
                    respond(
                        content = """[[["$hostUuid",["Mac Studio","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json+protobuf"),
                            HttpHeaders.SetCookie to listOf(
                                "SIDCC=sidcc_post_renew; expires=Sat, 04-Dec-2027 08:00:00 GMT; path=/, __Secure-1PSIDCC=p1_post_renew; path=/",
                            ),
                        ),
                    )
                } else {
                    respond(
                        content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Mac Studio",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val forwardedSetCookies = mutableListOf<String>()
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_stale",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
                onSetCookieReceived = { _, hdrs -> forwardedSetCookies.addAll(hdrs) },
                onSilentSessionRenew = { _, _ ->
                    renewCalls += 1
                    delay(40)
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_fresh; SIDCC=sidcc_fresh",
                        relayApiKey = refreshedKey,
                        requiresInteractiveSignIn = false,
                    )
                },
            )

            // Two concurrent ListInstances hitting 401 must coalesce into ONE headless WebView renewal
            val (firstRes, secondRes) = coroutineScope {
                val a = async { client.listRelayInstances() }
                val b = async { client.listRelayInstances() }
                a.await() to b.await()
            }
            assertEquals(1, firstRes.size)
            assertEquals(1, secondRes.size)
            assertEquals(1, renewCalls, "Concurrent 401s must coalesce into a single headless renewal call")
            assertEquals(refreshedKey, client.currentRelayApiKey())
            assertTrue(
                client.currentSessionCookieHeader().orEmpty().contains("__Secure-1PSIDCC=p1_post_renew"),
                "Folded Set-Cookie response after retry must update both SIDCC and __Secure-1PSIDCC",
            )
            assertTrue(
                forwardedSetCookies.any { it.startsWith("__Secure-1PSIDCC=p1_post_renew") },
                "Expanded individual Set-Cookie directives must be forwarded to live cookie store",
            )
            client.close()

            // 3. When headless renewal reports requiresInteractiveSignIn=true, 401 propagates cleanly
            val interactiveEngine = MockEngine {
                respond(
                    content = """{"error":{"code":401,"message":"UNAUTHENTICATED"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val interactiveClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_dead; SID=sid_dead",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(interactiveEngine),
                onSilentSessionRenew = { _, _ ->
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        requiresInteractiveSignIn = true,
                        failureReason = "interactive-signin-required",
                    )
                },
            )
            var threwUnauthorized = false
            try {
                interactiveClient.listRelayInstances()
            } catch (_: AntigravityRpcError.Unauthorized) {
                threwUnauthorized = true
            }
            assertTrue(threwUnauthorized, "Interactive sign-in requirement must propagate AntigravityRpcError.Unauthorized")
            interactiveClient.close()

            // 4. RFC 6265 cookie expiry parsing (Expires + Max-Age precedence + deletion skip) & HTTP 403 silent renewal
            assertEquals(
                1_827_907_200_000L,
                SapisidHashGenerator.parseHttpCookieDateEpochMs("Sat, 04-Dec-2027 08:00:00 GMT"),
            )
            val refNowMs = 1_764_800_000_000L
            assertEquals(
                refNowMs + 1_800_000L,
                SapisidHashGenerator.earliestAuthCookieExpiryEpochMs(
                    setCookieHeaders = listOf(
                        "SIDCC=v1; Max-Age=7200; path=/, __Secure-1PSIDTS=v2; Max-Age=1800; path=/, __Secure-3PSIDTS=; Max-Age=0; path=/",
                    ),
                    nowEpochMs = refNowMs,
                ),
            )

            var forbiddenRenewCalls = 0
            val forbiddenEngine = MockEngine { request ->
                val cookie = request.headers[HttpHeaders.Cookie].orEmpty()
                if (cookie.contains("psidts_after_403")) {
                    respond(
                        content = """[[["$hostUuid",["Mac Studio","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond(
                        content = """{"error":{"code":403,"message":"PERMISSION_DENIED"}}""",
                        status = HttpStatusCode.Forbidden,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val forbiddenClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_expired_403",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(forbiddenEngine),
                onSilentSessionRenew = { _, _ ->
                    forbiddenRenewCalls += 1
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_live; SID=sid_live; __Secure-1PSIDTS=psidts_after_403",
                        requiresInteractiveSignIn = false,
                    )
                },
            )
            val recoveredAfter403 = forbiddenClient.listRelayInstances()
            assertEquals(1, recoveredAfter403.size)
            assertEquals(1, forbiddenRenewCalls, "HTTP 403 must also trigger headless silent renewal and retry once")
            forbiddenClient.close()
        }
    }

    @Test
    fun testVerifyConnectionEmitsResolvedHostImmediatelyPreservesPrimaryOnSlowPeerAndSkipsDuplicateEmptyCloudProjects() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyPERFHANDSHAKE00000000000000000000"
            val primaryUuid = "11111111-1111-4111-8111-111111111111"
            val slowPeerUuid = "22222222-2222-4222-8222-222222222222"
            var listProjectsCalls = 0
            var listConversationsCalls = 0
            var resolvedCallbackHost: String? = null

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$primaryUuid",["Studio-Mac","2.36.0",true],1,[1740000000,0]],["$slowPeerUuid",["Sleeping-Mini","2.36.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ListProjects") -> {
                        listProjectsCalls += 1
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ListConversations") -> {
                        listConversationsCalls += 1
                        respond(
                            content = "service unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = request.body.toByteArray().decodeToString()
                        if (bodyText.contains(slowPeerUuid)) {
                            // Simulate a sleeping secondary peer stalling past the secondary handshake cap
                            kotlinx.coroutines.delay(6_000L)
                            respond("gateway timeout", HttpStatusCode.GatewayTimeout)
                        } else if (request.url.toString().contains("GetWorkspaceInfos")) {
                            val payload = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc","activeBranch":"main"}]}"""
                            val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = """{"trajectorySummaries":{"cas-fast-1":{"summary":"Fast primary chat","stepCount":4,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                            val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = primaryUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val startMs = currentTimeMillis()
            val handshake = client.verifyConnection(
                allowCrossHostFallback = true,
                onRelayResolved = { resolution ->
                    resolvedCallbackHost = resolution.selected.name
                },
            )
            val elapsedMs = currentTimeMillis() - startMs

            assertEquals("Studio-Mac", resolvedCallbackHost, "onRelayResolved must emit resolved hostname before federated sync")
            assertEquals("Studio-Mac", handshake.resolvedHostname)
            assertTrue(primaryUuid in handshake.succeededInstanceUuids, "Fast primary Mac must remain succeeded despite slow peer")
            assertTrue(
                handshake.workspaces.any { it.workspaceUri == "file:///Users/dev/sample-svc" },
                "Primary Mac workspace must NOT be discarded when secondary peer times out",
            )
            assertTrue(
                handshake.summaries.any { it.cascadeId == "cas-fast-1" },
                "Primary Mac summary must NOT be discarded when secondary peer times out",
            )
            assertFalse(handshake.initialSyncCompleted, "Timed-out secondary peer must still schedule deferred background hydration")
            assertEquals(1, listProjectsCalls, "Empty 200 Direct Cloud ListProjects must not be called redundantly a second time")
            assertEquals(1, listConversationsCalls, "Direct Cloud ListConversations must fail fast with maxRetries=0 during initial handshake")
            assertTrue(elapsedMs < 5_000L, "Secondary peer stall must be capped well under 5s, got ${elapsedMs}ms")
            client.close()
        }
    }

    @Test
    fun testTransientWebChannelReconnectAbsorbedForRecentlyVerifiedHostWithoutOfflineFlap() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyTRANSIENTTUNNEL00000000000000000"
            val hostUuid = "dev-workstation-v2"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            var failNextProxyOnce = false
            var proxyCallCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["dev-workstation","2.38.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyCallCount += 1
                        if (failNextProxyOnce) {
                            failNextProxyOnce = false
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-repo","displayName":"demo-repo"}]}"""
                            val b64 = ByteString.of(*payload.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "dev-workstation",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = hostUuid,
                httpClientOverride = HttpClient(engine),
            )

            // 1. Prime liveness verification so host is known recently online
            val initialWorkspaces = client.getWorkspaceInfos()
            assertEquals(1, initialWorkspaces.size)
            assertEquals(1, proxyCallCount)

            // 2. Simulate Desktop's ~1.2s WebChannel drain/reconnect returning a 1-shot INSTANCE_NOT_REGISTERED
            failNextProxyOnce = true
            val workspacesAfterBlip = client.getWorkspaceInfos()
            assertEquals(1, workspacesAfterBlip.size)
            assertEquals(3, proxyCallCount, "Recently-verified host must absorb 1-shot INSTANCE_NOT_REGISTERED via single grace retry")
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }?.status,
                "Recovered host must never be poisoned to DISCONNECTED",
            )

            // 3. Simulate 1-shot INSTANCE_NOT_REGISTERED during explicit probeHostReachability(verifyEndToEnd = true)
            failNextProxyOnce = true
            val probeAfterBlip = client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
            assertTrue(probeAfterBlip.isSelectedHostOnline, "End-to-end probe must absorb 1-shot WebChannel reconnect blip")
            assertEquals(5, proxyCallCount)
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                probeAfterBlip.availableRelayInstances.first { it.uuid == hostUuid }.status,
            )
            client.close()
        }
    }

    @Test
    fun testListRelayInstancesSelfHealsHalfOpenSocketAndUnaryPoolResetPreservesStream() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "uuid-half-open-retry-1"
            val validKey = "AI" + "zaSyHALFOPENRETRY00000000000000000000"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "devmac01a2-dark-ray",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            )

            // 1. Client-side transport drop on first ListInstances attempt resets ONLY unary pool
            //    and succeeds on the single fresh-TCP retry without touching streaming pool.
            var transportAttempts = 0
            val transportDropEngine = MockEngine { _ ->
                transportAttempts += 1
                if (transportAttempts == 1) {
                    throw IllegalStateException("Connection reset by peer")
                }
                respond(
                    content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
            val retryClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(transportDropEngine),
            )
            val instances = retryClient.listRelayInstances()
            assertEquals(1, instances.size)
            assertEquals(hostUuid, instances.first().uuid)
            assertEquals(2, transportAttempts, "Client transport drop must retry once on fresh TCP socket")
            assertEquals(1, retryClient.unaryPoolResetCount, "Retry must reset unary pool once")
            assertEquals(0, retryClient.streamingPoolResetCount, "Unary transport retry must never kill streaming pool")

            // 2. Explicit includeStreaming=false vs includeStreaming=true counters
            retryClient.resetTransportConnectionPool(reason = "unary_only", force = true, includeStreaming = false)
            assertEquals(2, retryClient.unaryPoolResetCount)
            assertEquals(0, retryClient.streamingPoolResetCount)
            retryClient.resetTransportConnectionPool(reason = "full_reset", force = true, includeStreaming = true)
            assertEquals(3, retryClient.unaryPoolResetCount)
            assertEquals(1, retryClient.streamingPoolResetCount)
            retryClient.close()

            // 3. Server-returned HTTP 504 response must NOT trigger transport retry (fail fast)
            var server504Calls = 0
            val server504Engine = MockEngine { _ ->
                server504Calls += 1
                respond(
                    content = "Gateway Timeout",
                    status = HttpStatusCode.GatewayTimeout,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
            val failFastClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(server504Engine),
            )
            var caught504: Throwable? = null
            try {
                failFastClient.listRelayInstances()
            } catch (e: Throwable) {
                caught504 = e
            }
            assertTrue(caught504 is AntigravityRpcError.HttpError && caught504.statusCode == 504)
            assertEquals(1, server504Calls, "Server-returned HTTP 504 must fail fast without retrying")
            assertEquals(0, failFastClient.unaryPoolResetCount)
            failFastClient.close()

            // 4. Client-side timeout on idempotent read ProxyCommand (e.g. GetWorkspaceInfos on a
            //    half-open 5G/VPN HTTP/2 socket) must reset ONLY the unary pool and recover on retry.
            var proxyAttempts = 0
            val proxyTimeoutEngine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        proxyAttempts += 1
                        if (proxyAttempts == 1) {
                            delay(200L)
                        }
                        val payloadB64 = ByteString.of(*"""{"workspaceInfos":[]}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$payloadB64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val proxyRetryClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=sap_live; SID=sid_live",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(proxyTimeoutEngine),
            )
            proxyRetryClient.seedRelayState(
                resolvedInstanceUuid = hostUuid,
                authUser = "0",
                relayApiKey = validKey,
                relayInstances = listOf(
                    RelayInstanceInfo(
                        uuid = hostUuid,
                        name = "devmac01a2-dark-ray",
                        version = "2.36.0",
                        status = RelayInstanceStatus.CONNECTED,
                    )
                ),
            )
            val workspaces = proxyRetryClient.getWorkspaceInfos(perCallTimeoutMs = 60L)
            assertEquals(0, workspaces.size)
            assertEquals(2, proxyAttempts, "Client-side timeout on GetWorkspaceInfos must retry once on a fresh unary socket")
            assertEquals(1, proxyRetryClient.unaryPoolResetCount, "Timeout retry must reset unary pool once")
            assertEquals(0, proxyRetryClient.streamingPoolResetCount, "Unary timeout retry must never reset streaming pool")
            proxyRetryClient.close()
        }
    }

    @Test
    fun testFreshSignInSkipsSilentRenewalAndHandshakeRespectsSharedDeadlineBudget() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-2222-3333-4444-555555555555-v2"
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "Antigravity Desktop",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val validKey = "AI" + "zaSyKMPFRESHINTERACTIVE00000000000000"

            // 1. Fresh interactive sign-in hitting 403 on ListInstances must skip headless silent renewal
            //    and record `skipRenewFresh`, then clear suppression in finally so mid-session calls still renew.
            val renewMutex = Mutex()
            var silentRenewCalls = 0
            val forbiddenEngine = MockEngine { _ ->
                respond(
                    content = "PERMISSION_DENIED",
                    status = HttpStatusCode.Forbidden,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                )
            }
            val freshClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=fresh_sap; __Secure-1PAPISID=fresh_1p; SID=fresh_sid; __Secure-1PSID=fresh_1psid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(forbiddenEngine),
                onSilentSessionRenew = { _, _ ->
                    renewMutex.withLock { silentRenewCalls += 1 }
                    dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=renewed_sap; SID=renewed_sid",
                        requiresInteractiveSignIn = false,
                    )
                },
            )
            freshClient.setSuppressSilentRenewalDuringHandshake(true)
            var thrownAuth: Throwable? = null
            try {
                freshClient.verifyConnection(allowCrossHostFallback = true)
            } catch (e: Throwable) {
                thrownAuth = e
            }
            assertTrue(thrownAuth is AntigravityRpcError.Unauthorized, "Fresh 403 must fail fast with Unauthorized, got: $thrownAuth")
            assertEquals(0, renewMutex.withLock { silentRenewCalls }, "Fresh interactive handshake must skip headless silent renewal on 403")
            assertTrue(
                freshClient.currentHandshakeDiagnostic().contains("skipRenewFresh"),
                "Diagnostic must record skipRenewFresh, got: ${freshClient.currentHandshakeDiagnostic()}",
            )

            // Suppression must be cleared after verifyConnection so later mid-session 403 still renews.
            runCatching { freshClient.listRelayInstances(authUserOverride = "0") }
            assertEquals(1, renewMutex.withLock { silentRenewCalls }, "Mid-session ListInstances 403 after handshake must trigger silent renewal")
            freshClient.close()

            // 2. Tight handshake budget must defer initial federated sync cleanly (`sync:skipBudget`)
            //    so the resolved host returns instead of stalling into a 504 timeout.
            val okRelayEngine = MockEngine { req ->
                if (req.url.encodedPath.endsWith("/ListInstances")) {
                    respond(
                        content = """[[["$hostUuid",["dev-workstation-alpha","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                } else {
                    respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val budgetClient = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=fresh_sap; SID=fresh_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(okRelayEngine),
            )
            budgetClient.handshakeBudgetMs = 1_000L
            val handshake = budgetClient.verifyConnection(allowCrossHostFallback = true)
            assertEquals("dev-workstation-alpha", handshake.resolvedHostname)
            assertFalse(handshake.initialSyncCompleted, "Tight handshake budget must defer initial sync")
            assertTrue(
                budgetClient.currentHandshakeDiagnostic().contains("sync:skipBudget"),
                "Diagnostic must record sync:skipBudget, got: ${budgetClient.currentHandshakeDiagnostic()}",
            )
            budgetClient.close()
        }
    }

    @Test
    fun testMultiFrameJetboxSnapshotRecoversAllPinnedConversationsAcrossCloudRelayAndDirectHost() = runTest {
        withContext(Dispatchers.Default) {
            fun buildUpdatesJson(startIdx: Int, count: Int, pinnedCount: Int): String {
                val entries = (0 until count).joinToString(",") { offset ->
                    val idx = startIdx + offset
                    val pinned = offset < pinnedCount
                    """"conv-$idx":{"summary":"Task $idx","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":$pinned,"title":"Task $idx"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}"""
                }
                return """{"updates":{$entries}}"""
            }

            // Simulate live Antigravity Desktop:
            // - GetAllCascadeTrajectories returns only a partial subset (2 items, 1 pinned).
            // - JetboxSubscribeToSummaries streams 3 frames (100 + 100 + 25 = 225 items, 24 pinned).
            val partialGactJson = """{"trajectorySummaries":{"conv-0":{"summary":"Task 0","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":true,"title":"Task 0"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},"conv-1":{"summary":"Task 1","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-04-01T10:00:00Z","annotations":{"pinned":false,"title":"Task 1"},"workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
            val frame0 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 0, count = 100, pinnedCount = 10).encodeToByteArray())
            val frame1 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 100, count = 100, pinnedCount = 8).encodeToByteArray())
            val frame2 = ConnectEnvelope.encode(buildUpdatesJson(startIdx = 200, count = 25, pinnedCount = 6).encodeToByteArray())
            val endFrame = ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)

            val relayBoqBody = """[["${ByteString.of(*frame0).base64()}",[["content-type","application/connect+json"]]],["${ByteString.of(*frame1).base64()}"],["${ByteString.of(*frame2).base64()}"],["${ByteString.of(*endFrame).base64()}"]]"""
            val hostUuid = "inst-pinned-multi-frame"
            val validKey = "AI" + "zaSyPINNEDMULTIFRAME00000000000000000"
            val modeMutex = Mutex()
            var jetboxMode = "ok"

            val relayEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["dev-workstation-alpha","2.38.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val unique = request.url.parameters["\$unique"].orEmpty()
                        val bodyText = request.body.toByteArray().decodeToString()
                        val isTraj = unique == "GetAllCascadeTrajectories" || bodyText.contains("GetAllCascadeTrajectories")
                        val payloadJson = if (isTraj) {
                            partialGactJson
                        } else {
                            """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""
                        }
                        val b64 = ByteString.of(*payloadJson.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> when (modeMutex.withLock { jetboxMode }) {
                        "ok" -> respond(
                            content = relayBoqBody,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                        "transient503" -> respond(
                            content = "unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                        )
                        else -> respond(
                            content = "not_found",
                            status = HttpStatusCode.NotFound,
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val relayClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "dev-workstation-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(relayEngine),
            )

            // 1. Full Cloud Relay sync collects ALL 3 Jetbox frames (225 conversations, 24 pinned)
            //    and marks the host authoritative.
            val fullRelay = relayClient.fetchFederatedWorkspacesAndSummaries(
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(225, fullRelay.summaries.size, "Must collect all 3 Jetbox snapshot frames instead of stopping at frame 0")
            assertEquals(24, fullRelay.summaries.count { it.isPinned }, "All 24 pinned conversations across all frames must be preserved")
            assertEquals(listOf(hostUuid), fullRelay.effectiveAuthoritativeSummaryInstanceUuids())

            // 2. Handshake / skipped-Jetbox sync returns the partial GetAllCascadeTrajectories subset
            //    but MUST NOT mark the host authoritative (so cached/streamed pinned items are never wiped).
            val skippedJetbox = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = false,
            )
            assertEquals(2, skippedJetbox.summaries.size)
            assertTrue(
                skippedJetbox.effectiveAuthoritativeSummaryInstanceUuids().isEmpty(),
                "Partial GetAllCascadeTrajectories with skipped Jetbox snapshot must NOT authorize pruning",
            )

            // 3. Transient Jetbox stream failure (503) MUST NOT authorize pruning based on partial GACT.
            modeMutex.withLock { jetboxMode = "transient503" }
            val failedJetbox = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(2, failedJetbox.summaries.size)
            assertTrue(
                failedJetbox.effectiveAuthoritativeSummaryInstanceUuids().isEmpty(),
                "Transient Jetbox failure must NOT authorize pruning cached pinned conversations",
            )

            // 4. Legacy host returning 404 (method unsupported) for Jetbox falls back to GACT as authoritative.
            modeMutex.withLock { jetboxMode = "unsupported404" }
            val legacyHost = relayClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(2, legacyHost.summaries.size)
            assertEquals(
                listOf(hostUuid),
                legacyHost.effectiveAuthoritativeSummaryInstanceUuids(),
                "Legacy host without JetboxSubscribeToSummaries (404) must preserve authoritative GACT fallback",
            )
            relayClient.close()

            // 5. Direct Host mode also collects multi-frame JetboxSubscribeToSummaries snapshots.
            val directStreamBytes = frame0 + frame1 + frame2 + endFrame
            val directEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = partialGactJson,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/JetboxSubscribeToSummaries") -> respond(
                        content = directStreamBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val directClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "direct-mac-01",
                    hostname = "dev-workstation-direct",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:41999",
                ),
                csrfToken = "test-csrf",
                httpClientOverride = HttpClient(directEngine),
            )
            val directSync = directClient.fetchFederatedWorkspacesAndSummaries(
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = true,
            )
            assertEquals(225, directSync.summaries.size, "Direct host must merge all Jetbox snapshot frames")
            assertEquals(24, directSync.summaries.count { it.isPinned }, "Direct host must recover all 24 pinned items")
            assertEquals(listOf("direct-mac-01"), directSync.effectiveAuthoritativeSummaryInstanceUuids())
            directClient.close()
        }
    }

    @Test
    fun testLightweightCloudPollWithNextPageTokenPreservesHasMoreCloudPages() = runTest {
        withContext(Dispatchers.Default) {
            fun pbVarint(v: Int): ByteArray {
                val out = mutableListOf<Byte>()
                var n = v
                while (n >= 0x80) {
                    out.add(((n and 0x7F) or 0x80).toByte())
                    n = n ushr 7
                }
                out.add(n.toByte())
                return out.toByteArray()
            }
            fun pbBytes(field: Int, data: ByteArray): ByteArray =
                pbVarint((field shl 3) or 2) + pbVarint(data.size) + data
            fun pbStr(field: Int, s: String): ByteArray = pbBytes(field, s.encodeToByteArray())

            val convMsg = pbStr(1, "Recent cloud chat") + pbStr(4, "v1/default/jetski_remote_agents_3p_devbox/cloud-1")
            val listResp = pbBytes(1, convMsg) + pbStr(2, "next-page-token-2")
            val validKey = "AI" + "zaSyCLOUDLIGHTWEIGHT00000000000000000"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListConversations") -> respond(
                        content = listResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    path.endsWith("/ListProjects") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac",
                    hostname = "dev-workstation-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val pollRes = client.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = true,
                includeLocal = false,
                includeCloud = true,
                lightweightPoll = true,
            )
            assertTrue(pollRes.cloudSucceeded)
            assertEquals(1, pollRes.summaries.size)
            assertTrue(
                pollRes.hasMoreCloudPages,
                "lightweightPoll with non-empty nextPageToken must report hasMoreCloudPages=true so older cached Cloud conversations are preserved",
            )
            assertFalse(
                client.hasPendingCloudConversationsPage(),
                "lightweightPoll must not overwrite backfill pendingCloudNextPageToken",
            )
            client.close()
        }
    }
}
