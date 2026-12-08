package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudRelayReauthStateTest {

    @Test
    fun signInCallbackOptimisticAndExplicitConnectImmediatelyClearRequiresCloudSignIn() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-studio-uuid-v2"
            val validKey = "AI" + "zaSyREAUTHSTATETEST00000000000000000"
            val secretStore = InMemorySecretStore()
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$hostUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "demo-mac-studio",
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = validKey,
                ),
            )

            var rejectListWith401 = true
            var holdListGate: CompletableDeferred<Unit>? = null

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        holdListGate?.await()
                        if (rejectListWith401) {
                            respond(
                                content = "unauthorized",
                                status = HttpStatusCode.Unauthorized,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[[["$hostUuid",["demo-mac-studio","2.38.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        respond(
                            content = """["e30=",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            var liveJarCookie: String? = "SAPISID=expired_sapisid; SID=expired_sid"
            val cookieJar = object : LiveCookieProvider {
                override suspend fun readCookieHeader(targetOrigin: String): String? = liveJarCookie
                override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {}
                override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult? =
                    SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
                override suspend fun clearCookies() {
                    liveJarCookie = null
                }
            }

            val store = ConnectionDomainStore(
                secretStore = secretStore,
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                liveCookieProvider = cookieJar,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            // 1. Simulate expired session on restore
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                store.restoreSavedSession()
            }
            assertTrue(store.state.value.requiresCloudSignIn)
            assertEquals("Google Sign-In Expired", store.state.value.statusText)

            // 2. User completes interactive Google Sign-In -> beginOptimisticConnectingSession(isRestoringSaved = false)
            //    must immediately clear requiresCloudSignIn + errorText on frame 0 before async RPC finishes
            store.beginOptimisticConnectingSession(
                hostName = "demo-mac-studio",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrlString = "https://antigravity.google.com/r/$hostUuid",
                instanceId = hostUuid,
                isRestoringSaved = false,
            )
            assertFalse(store.state.value.requiresCloudSignIn, "Optimistic sign-in reconnect must clear requiresCloudSignIn")
            assertTrue(store.state.value.isConnecting)
            assertNull(store.state.value.errorText)
            assertEquals(ConnectionLifecyclePhase.Connecting, store.state.value.lifecyclePhase)

            // 3. Also verify direct connectCloudRelay with fresh explicit cookies clears requiresCloudSignIn immediately
            //    at handshake start even before ListInstances responds
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                store.restoreSavedSession()
            }
            assertTrue(store.state.value.requiresCloudSignIn)

            rejectListWith401 = false
            val gate = CompletableDeferred<Unit>()
            holdListGate = gate
            val connectJob = async {
                store.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=fresh_sapisid; SID=fresh_sid",
                    relayApiKey = validKey,
                    hostName = "demo-mac-studio",
                )
            }
            for (i in 0 until 40) {
                if (store.state.value.isConnecting && !store.state.value.requiresCloudSignIn) break
                delay(15L)
            }
            assertTrue(store.state.value.isConnecting)
            assertFalse(
                store.state.value.requiresCloudSignIn,
                "Fresh explicit cookie reconnect must clear requiresCloudSignIn before ListInstances returns",
            )
            gate.complete(Unit)
            connectJob.await()
            assertTrue(store.state.value.isConnected)
            assertFalse(store.state.value.requiresCloudSignIn)
        }
    }

    @Test
    fun onRelayResolvedClearsExpiredFlagMidHandshakeAndPreservesNonExpiredOnDownstreamTimeout() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-studio-uuid-v2"
            val validKey = "AI" + "zaSyONRELAYRESOLVED00000000000000000"
            val secretStore = InMemorySecretStore()
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$hostUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "Antigravity Desktop",
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = validKey,
                ),
            )

            var rejectListWith401 = true
            val proxyEntered = CompletableDeferred<Unit>()
            val releaseProxy = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (rejectListWith401) {
                            respond(
                                content = "unauthorized",
                                status = HttpStatusCode.Unauthorized,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[[["$hostUuid",["demo-mac-studio","2.38.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        proxyEntered.complete(Unit)
                        releaseProxy.await()
                        respond(
                            content = "gateway timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            var liveJarCookie: String? = "SAPISID=expired_sapisid; SID=expired_sid"
            val cookieJar = object : LiveCookieProvider {
                override suspend fun readCookieHeader(targetOrigin: String): String? = liveJarCookie
                override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {}
                override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult? =
                    SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
                override suspend fun clearCookies() {
                    liveJarCookie = null
                }
            }

            val store = ConnectionDomainStore(
                secretStore = secretStore,
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                liveCookieProvider = cookieJar,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            // 1. Seed expired state
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                store.restoreSavedSession()
            }
            assertTrue(store.state.value.requiresCloudSignIn)

            // 2. Now live cookie jar has valid cookies; restoreSavedSession runs ListInstances (200 OK) -> onRelayResolved,
            //    then stalls on ProxyCommand before timing out with 504
            liveJarCookie = "SAPISID=valid_sapisid; SID=valid_sid"
            rejectListWith401 = false
            store.handshakeHardTimeoutMs = 400L

            val restoreJob = async {
                runCatching { store.restoreSavedSession() }
            }
            proxyEntered.await()
            for (i in 0 until 40) {
                if (store.state.value.activeHost?.hostname == "fvtj1w3x2h-dark-ray") break
                delay(10L)
            }
            // Mid-handshake right after onRelayResolved: requiresCloudSignIn MUST already be false!
            assertTrue(store.state.value.isConnecting)
            assertFalse(
                store.state.value.requiresCloudSignIn,
                "onRelayResolved (ListInstances 200 OK) must immediately clear requiresCloudSignIn mid-handshake",
            )
            assertNull(store.state.value.errorText)
            assertEquals("Syncing · fvtj1w3x2h-dark-ray...", store.state.value.statusText)

            // Let handshake time out with 504 -> requiresCloudSignIn MUST remain false (host offline/timeout, NOT auth expired)
            val result = restoreJob.await()
            releaseProxy.complete(Unit)
            assertTrue(result.isFailure)
            assertFalse(store.state.value.isConnecting)
            assertFalse(
                store.state.value.requiresCloudSignIn,
                "Post-onRelayResolved 504 timeout must never resurrect requiresCloudSignIn",
            )
            assertEquals("Offline · fvtj1w3x2h-dark-ray", store.state.value.statusText)
        }
    }
}
