package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.evaluateChatPullToRefreshPolicy
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatPullToRefreshE2eTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun chatPullToRefreshPolicyDisablesDuringLoadingOlderMessagesAndStreaming() {
        val idle = evaluateChatPullToRefreshPolicy(
            isVerificationMode = false,
            hasPendingDraft = false,
            activeCascadeId = "cascade-live-1",
            isUnsentLocalNewConversation = false,
            hasPairedOrConnectedBackend = true,
            isLoadingSteps = false,
            hasInFlightStepSync = false,
            isLoadingOlderMessages = false,
            hiddenPrefixCount = 0,
            isCascadeStreaming = false,
            isConnectingToBackend = false,
            isRefreshingRelayHosts = false,
            isPullRefreshing = false,
        )
        assertTrue(idle.canSupportPullToRefresh)
        assertFalse(idle.isBusy)
        assertTrue(idle.canStartRefresh)
        assertTrue(idle.isRefreshControlEnabled)

        val busyVariants = listOf(
            evaluateChatPullToRefreshPolicy(
                isVerificationMode = false, hasPendingDraft = false, activeCascadeId = "cascade-live-1",
                isUnsentLocalNewConversation = false, hasPairedOrConnectedBackend = true,
                isLoadingSteps = true, hasInFlightStepSync = false, isLoadingOlderMessages = false,
                hiddenPrefixCount = 0, isCascadeStreaming = false, isConnectingToBackend = false,
                isRefreshingRelayHosts = false, isPullRefreshing = false,
            ),
            evaluateChatPullToRefreshPolicy(
                isVerificationMode = false, hasPendingDraft = false, activeCascadeId = "cascade-live-1",
                isUnsentLocalNewConversation = false, hasPairedOrConnectedBackend = true,
                isLoadingSteps = false, hasInFlightStepSync = true, isLoadingOlderMessages = false,
                hiddenPrefixCount = 0, isCascadeStreaming = false, isConnectingToBackend = false,
                isRefreshingRelayHosts = false, isPullRefreshing = false,
            ),
            evaluateChatPullToRefreshPolicy(
                isVerificationMode = false, hasPendingDraft = false, activeCascadeId = "cascade-live-1",
                isUnsentLocalNewConversation = false, hasPairedOrConnectedBackend = true,
                isLoadingSteps = false, hasInFlightStepSync = false, isLoadingOlderMessages = true,
                hiddenPrefixCount = 0, isCascadeStreaming = false, isConnectingToBackend = false,
                isRefreshingRelayHosts = false, isPullRefreshing = false,
            ),
            evaluateChatPullToRefreshPolicy(
                isVerificationMode = false, hasPendingDraft = false, activeCascadeId = "cascade-live-1",
                isUnsentLocalNewConversation = false, hasPairedOrConnectedBackend = true,
                isLoadingSteps = false, hasInFlightStepSync = false, isLoadingOlderMessages = false,
                hiddenPrefixCount = 12, isCascadeStreaming = false, isConnectingToBackend = false,
                isRefreshingRelayHosts = false, isPullRefreshing = false,
            ),
            evaluateChatPullToRefreshPolicy(
                isVerificationMode = false, hasPendingDraft = false, activeCascadeId = "cascade-live-1",
                isUnsentLocalNewConversation = false, hasPairedOrConnectedBackend = true,
                isLoadingSteps = false, hasInFlightStepSync = false, isLoadingOlderMessages = false,
                hiddenPrefixCount = 0, isCascadeStreaming = true, isConnectingToBackend = false,
                isRefreshingRelayHosts = false, isPullRefreshing = false,
            ),
        )
        busyVariants.forEach { policy ->
            assertTrue(policy.isBusy)
            assertFalse(policy.canStartRefresh)
            assertFalse(policy.isRefreshControlEnabled)
        }

        val activePull = evaluateChatPullToRefreshPolicy(
            isVerificationMode = false,
            hasPendingDraft = false,
            activeCascadeId = "cascade-live-1",
            isUnsentLocalNewConversation = false,
            hasPairedOrConnectedBackend = true,
            isLoadingSteps = true,
            hasInFlightStepSync = true,
            isLoadingOlderMessages = false,
            hiddenPrefixCount = 0,
            isCascadeStreaming = false,
            isConnectingToBackend = false,
            isRefreshingRelayHosts = false,
            isPullRefreshing = true,
        )
        assertTrue(activePull.isRefreshControlEnabled)
        assertFalse(activePull.canStartRefresh)
    }

    @Test
    fun chatPullToRefreshSyncsFreshStepsWhenIdleAndBlocksWhileLoading() {
        val getStepsCalls = AtomicInteger(0)
        val returnUpdatedReply = AtomicBoolean(false)
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val serverRunning = AtomicBoolean(true)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            val input = BufferedInputStream(conn.getInputStream())
                            val headerBuf = StringBuilder()
                            var prev = -1
                            var crlfCount = 0
                            while (true) {
                                val ch = input.read()
                                if (ch == -1) break
                                headerBuf.append(ch.toChar())
                                if (prev == '\r'.code && ch == '\n'.code) {
                                    crlfCount += 1
                                    if (crlfCount == 2) break
                                } else if (ch != '\r'.code) {
                                    crlfCount = 0
                                }
                                prev = ch
                            }
                            val headerLines = headerBuf.toString().split("\r\n")
                            val requestLine = headerLines.firstOrNull().orEmpty()
                            val path = requestLine.split(" ").getOrNull(1).orEmpty()
                            val contentType = headerLines
                                .firstOrNull { it.startsWith("Content-Type:", ignoreCase = true) }
                                ?.substringAfter(":")
                                ?.trim()
                                .orEmpty()
                            val contentLength = headerLines
                                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                                ?.substringAfter(":")
                                ?.trim()
                                ?.toIntOrNull()
                                ?: 0
                            if (contentLength > 0) {
                                val sink = ByteArray(contentLength)
                                var readTotal = 0
                                while (readTotal < contentLength) {
                                    val n = input.read(sink, readTotal, contentLength - readTotal)
                                    if (n <= 0) break
                                    readTotal += n
                                }
                            }
                            if (path.endsWith("/GetCascadeTrajectorySteps") &&
                                contentType.contains("application/proto", ignoreCase = true)
                            ) {
                                val errBytes = """{"code":"unimplemented","message":"json only"}""".toByteArray(Charsets.UTF_8)
                                val errHeaders = (
                                    "HTTP/1.1 415 Unsupported Media Type\r\n" +
                                        "Content-Type: application/json\r\n" +
                                        "Content-Length: ${errBytes.size}\r\n" +
                                        "Connection: close\r\n\r\n"
                                    ).toByteArray(Charsets.UTF_8)
                                val out = conn.getOutputStream()
                                out.write(errHeaders)
                                out.write(errBytes)
                                out.flush()
                                return@use
                            }
                            val bodyText = when {
                                path.endsWith("/GetCascadeTrajectorySteps") -> {
                                    getStepsCalls.incrementAndGet()
                                    if (returnUpdatedReply.get()) {
                                        """
                                        {
                                          "steps": [
                                            {
                                              "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                              "status": "CORTEX_STEP_STATUS_DONE",
                                              "userInput": { "userResponse": "Check deployment status" }
                                            },
                                            {
                                              "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                                              "status": "CORTEX_STEP_STATUS_DONE",
                                              "plannerResponse": { "response": "Deployment is healthy after pull refresh." }
                                            }
                                          ]
                                        }
                                        """.trimIndent()
                                    } else {
                                        """
                                        {
                                          "steps": [
                                            {
                                              "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                              "status": "CORTEX_STEP_STATUS_DONE",
                                              "userInput": { "userResponse": "Check deployment status" }
                                            }
                                          ]
                                        }
                                        """.trimIndent()
                                    }
                                }
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore teardown close
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)

            val cascadeId = "cascade-pull-refresh-1"
            coordinator.chatStore.setActiveCascade(cascadeId)
            coordinator.chatStore.setLoadingSteps(cascadeId, true)
            assertTrue(coordinator.chatState.value.isLoadingSteps)

            composeRule.setContent {
                AntigravityTheme {
                    CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, ok -> ok() },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. While initial loading is active (`isLoadingSteps = true`), pull-to-refresh is disabled and fires 0 RPCs
            val callsWhileLoading = getStepsCalls.get()
            composeRule.onNodeWithTag("chat-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.25f, endY = height * 0.85f, durationMillis = 300L)
            }
            composeRule.waitForIdle()
            assertEquals(callsWhileLoading, getStepsCalls.get())

            // 2. While a turn is actively streaming (`IN_PROGRESS`), pull-to-refresh is disabled and fires 0 RPCs
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    CascadeStep(
                        cascadeId = cascadeId,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Check deployment status",
                    ),
                    CascadeStep(
                        cascadeId = cascadeId,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.IN_PROGRESS,
                        plannerResponse = PlannerResponsePayload(
                            response = "Checking cluster health...",
                        ),
                    ),
                ),
            )
            coordinator.chatStore.setLoadingSteps(cascadeId, false)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Check deployment status").assertIsDisplayed()

            val callsWhileStreaming = getStepsCalls.get()
            composeRule.onNodeWithTag("chat-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.25f, endY = height * 0.85f, durationMillis = 300L)
            }
            composeRule.waitForIdle()
            assertEquals(callsWhileStreaming, getStepsCalls.get())

            // 3. Once idle, pull-to-refresh fetches fresh steps and renders the new assistant message
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    CascadeStep(
                        cascadeId = cascadeId,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Check deployment status",
                    ),
                    CascadeStep(
                        cascadeId = cascadeId,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(
                            response = "Initial status checked.",
                        ),
                    ),
                ),
            )
            returnUpdatedReply.set(true)
            composeRule.waitForIdle()
            assertFalse(coordinator.isCascadeActivelyStreaming(cascadeId))
            assertFalse(coordinator.chatState.value.isLoadingSteps)

            val callsBeforePull = getStepsCalls.get()
            composeRule.onNodeWithTag("chat-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.25f, endY = height * 0.85f, durationMillis = 300L)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                getStepsCalls.get() > callsBeforePull &&
                    coordinator.chatState.value.activeSteps.any {
                        it.plannerResponse?.response?.contains("Deployment is healthy after pull refresh.") == true
                    }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Deployment is healthy after pull refresh.", substring = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }
}
