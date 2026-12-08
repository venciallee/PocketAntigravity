package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.shouldShowHomeCloudReauthBanner
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.SapisidHashGenerator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class CloudRelayReauthBannerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun shouldShowHomeCloudReauthBannerHidesWheneverConnecting() {
        val hostUuid = "inst-demo-mac-1"
        val relayEndpoint = "${SapisidHashGenerator.DEFAULT_ORIGIN}/r/$hostUuid"
        val relayHost = RemoteHostInstance(
            instanceId = hostUuid,
            hostname = "demo-mac-studio",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = relayEndpoint,
            isOnline = false,
        )
        val idleExpired = ConnectionState(
            activeHost = relayHost,
            knownHosts = listOf(relayHost),
            hasPairedBackend = true,
            isConnected = false,
            isConnecting = false,
            requiresCloudSignIn = true,
            statusText = "Google Sign-In Expired",
            lifecyclePhase = ConnectionLifecyclePhase.OfflineBackoff(0, 4.0),
        )
        assertTrue(
            shouldShowHomeCloudReauthBanner(
                isVerificationMode = false,
                connectionState = idleExpired,
                isConnectingToHost = false,
            ),
        )
        assertFalse(
            shouldShowHomeCloudReauthBanner(
                isVerificationMode = false,
                connectionState = idleExpired,
                isConnectingToHost = true,
            ),
        )
        assertFalse(
            shouldShowHomeCloudReauthBanner(
                isVerificationMode = false,
                connectionState = idleExpired.copy(isConnecting = true),
                isConnectingToHost = false,
            ),
        )
        assertFalse(
            shouldShowHomeCloudReauthBanner(
                isVerificationMode = false,
                connectionState = idleExpired.copy(lifecyclePhase = ConnectionLifecyclePhase.Connecting),
                isConnectingToHost = false,
            ),
        )
    }

    @Test
    fun homeReauthBannerDisappearsOnSignInReconnectAndStaysHiddenAfterRelayAuthPasses() {
        val hostUuid = "inst-demo-mac-1"
        val relayEndpoint = "${SapisidHashGenerator.DEFAULT_ORIGIN}/r/$hostUuid"
        val validKey = "AI" + "zaSyANDROIDREAUTHTEST000000000000000"
        var rejectListWith401 = true
        var liveJarCookie: String? = "SAPISID=test; SID=test"

        val secretStore = InMemorySecretStore()
        runBlocking {
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = relayEndpoint,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "demo-mac-studio",
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = validKey,
                ),
            )
        }

        val cookieJar = object : LiveCookieProvider {
            override suspend fun readCookieHeader(targetOrigin: String): String? = liveJarCookie
            override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {}
            override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult? =
                SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
            override suspend fun clearCookies() {
                liveJarCookie = null
            }
        }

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
                    respond(
                        content = "gateway timeout",
                        status = HttpStatusCode.GatewayTimeout,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = AntigravityCoreCoordinator(
            secretStore = secretStore,
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            liveCookieProvider = cookieJar,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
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

        try {
            runBlocking {
                runCatching { coordinator.restoreSavedSession(startSummaryStream = false) }
            }
            assertTrue(coordinator.connectionState.value.requiresCloudSignIn)

            composeRule.setContent {
                AntigravityTheme(darkTheme = false) {
                    AgentsHomeScreen(
                        coordinator = coordinator,
                        onOpenSidebar = {},
                        onOpenConversation = {},
                    )
                }
            }

            composeRule.onNodeWithTag("home-google-reauth-banner").assertIsDisplayed()

            coordinator.beginOptimisticConnectingSession(
                hostName = "demo-mac-studio",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrlString = relayEndpoint,
                instanceId = hostUuid,
                isRestoringSaved = false,
            )
            composeRule.waitForIdle()
            assertFalse(coordinator.connectionState.value.requiresCloudSignIn)
            composeRule.onNodeWithTag("home-google-reauth-banner").assertDoesNotExist()
            composeRule.onNodeWithTag("host-switcher-loading-indicator", useUnmergedTree = true).assertIsDisplayed()

            rejectListWith401 = true
            runBlocking {
                runCatching { coordinator.restoreSavedSession(startSummaryStream = false) }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-google-reauth-banner").assertIsDisplayed()

            rejectListWith401 = false
            coordinator.connectionStore.handshakeHardTimeoutMs = 300L
            runBlocking {
                runCatching { coordinator.restoreSavedSession(startSummaryStream = false) }
            }
            composeRule.waitForIdle()
            assertFalse(coordinator.connectionState.value.requiresCloudSignIn)
            composeRule.onNodeWithTag("home-google-reauth-banner").assertDoesNotExist()
        } finally {
            runBlocking { coordinator.close() }
        }
    }
}
