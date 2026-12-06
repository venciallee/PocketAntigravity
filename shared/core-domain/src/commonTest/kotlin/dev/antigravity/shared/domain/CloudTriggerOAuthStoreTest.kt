package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudTriggerOAuthStoreTest {

    private fun pbVarint(v: Long): ByteArray = ProtobufStepCodec.encodeVarint(v.toULong())
    private fun pbTag(field: Int, wire: Int): ByteArray = pbVarint(((field shl 3) or wire).toLong())
    private fun pbStr(field: Int, value: String): ByteArray {
        val b = value.encodeToByteArray()
        return pbTag(field, 2) + pbVarint(b.size.toLong()) + b
    }
    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        pbTag(field, 2) + pbVarint(payload.size.toLong()) + payload
    private fun pbInt(field: Int, value: Long): ByteArray = pbTag(field, 0) + pbVarint(value)
    private fun pbBool(field: Int, value: Boolean): ByteArray = pbTag(field, 0) + byteArrayOf(if (value) 1 else 0)

    private fun buildOptionsResponse(consentRequired: Boolean, authorizeUri: String?): ByteArray {
        var bytes = pbLen(1, pbStr(1, "cron") + pbStr(2, "Schedule") + pbInt(4, 1)) +
            pbBool(2, consentRequired)
        if (!authorizeUri.isNullOrEmpty()) {
            bytes += pbStr(3, authorizeUri)
        }
        return bytes
    }

    @Test
    fun testOAuthConnectScrubsOneTimeUriPollsToCompletionAndRenewCredentials() = runTest {
        withContext(Dispatchers.Default) {
            var consentRequired = true
            var authorizeUri: String? = "https://accounts.google.com/o/oauth2/v2/auth?client_id=demo&state=s1"
            var listOptionsCalls = 0
            var renewCalls = 0
            var failRenew = false

            val engine = MockEngine { req ->
                val url = req.url.toString()
                val method = req.url.encodedPath.substringAfterLast('/')
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = """[[["mac-dev-01",["dev-mac","2.38.0",true],2,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && method == "ListTriggerOptions" -> {
                        listOptionsCalls += 1
                        respond(
                            content = buildOptionsResponse(consentRequired, authorizeUri),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    req.url.host == "aicode.clients6.google.com" && method == "ListTriggers" -> {
                        val trig = pbStr(1, "trig-daily") + pbInt(3, 1) + pbStr(4, "Daily Review") + pbStr(5, "Review bugs") + pbStr(11, "cron")
                        respond(
                            content = pbLen(1, trig),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    req.url.host == "aicode.clients6.google.com" && method == "RenewTriggerCredentials" -> {
                        renewCalls += 1
                        if (failRenew) {
                            respond("Internal error", HttpStatusCode.InternalServerError)
                        } else {
                            respond(
                                content = pbInt(1, 1) + pbInt(2, 1),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    req.url.host == "aicode.clients6.google.com" -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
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
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/mac-dev-01",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    startSummaryStream = false,
                )

                // 1. Refresh loads both automations and OAuth consent state
                coordinator.refreshAutomations(silent = false)
                val initialState = coordinator.workspaceStore.state.value
                assertEquals(1, initialState.automations.size)
                assertTrue(initialState.cloudTriggerAuthState.needsOAuthConsent(initialState.automations))

                // 2. Begin OAuth returns validated URL and immediately scrubs one-time URI from memory
                val launchUrl = coordinator.beginCloudTriggerOAuthAuthorization()
                assertEquals("https://accounts.google.com/o/oauth2/v2/auth?client_id=demo&state=s1", launchUrl)
                val afterBegin = coordinator.workspaceStore.state.value
                assertNull(afterBegin.cloudTriggerAuthState.oauthAuthorizeUri, "One-time OAuth URI must be scrubbed immediately")
                assertTrue(afterBegin.isAwaitingCloudTriggerOAuthReturn)

                // 3. Simulate user completing consent in browser and returning to app -> poll clears banner
                consentRequired = false
                authorizeUri = null
                val completed = coordinator.workspaceStore.pollCloudTriggerOAuthCompletion(
                    client = coordinator.connectionStore.activeClient(),
                    backoffDelaysMs = listOf(1L, 1L),
                )
                assertTrue(completed)
                val afterPoll = coordinator.workspaceStore.state.value
                assertFalse(afterPoll.cloudTriggerAuthState.needsOAuthConsent(afterPoll.automations))
                assertFalse(afterPoll.isAwaitingCloudTriggerOAuthReturn)
                assertEquals("Refreshed credentials for all automations.", afterPoll.cloudTriggerAuthNotice)
                assertFalse(afterPoll.cloudTriggerAuthNoticeIsError)

                // 4. Reject spoofed non-accounts.google.com URI safely
                consentRequired = true
                authorizeUri = "https://evil.example.com/phish?state=bad"
                coordinator.refreshAutomations(silent = true)
                val rejectedUrl = coordinator.beginCloudTriggerOAuthAuthorization()
                assertNull(rejectedUrl, "Non-accounts.google.com OAuth URL must be rejected")
                assertTrue(coordinator.workspaceStore.state.value.cloudTriggerAuthNoticeIsError)
                assertFalse(coordinator.workspaceStore.state.value.isAwaitingCloudTriggerOAuthReturn)

                // 5. Renew credentials succeeds and surfaces error cleanly on failure (zero silent swallow)
                val renewOk = coordinator.renewAllCloudTriggerCredentials()
                assertNotNull(renewOk)
                assertEquals(1, renewOk.renewedCount)
                assertEquals(1, renewCalls)
                assertEquals("Refreshed credentials for all automations.", coordinator.workspaceStore.state.value.cloudTriggerAuthNotice)

                failRenew = true
                coordinator.renewAllCloudTriggerCredentials()
                assertTrue(coordinator.workspaceStore.state.value.cloudTriggerAuthNoticeIsError)
                assertEquals("Failed to refresh credentials", coordinator.workspaceStore.state.value.cloudTriggerAuthNotice)

                // 6. Disconnect clears cloud trigger OAuth state cleanly
                coordinator.disconnectAndClearCredentials()
                assertFalse(coordinator.workspaceStore.state.value.cloudTriggerAuthState.oauthConsentRequired)
                assertNull(coordinator.workspaceStore.state.value.cloudTriggerAuthNotice)
                assertTrue(listOptionsCalls >= 3)
            } finally {
                coordinator.close()
            }
        }
    }
}
