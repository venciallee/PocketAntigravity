package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.ProtobufStepCodec
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.platformTransportEngineName
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreDomainStoreTest {

    @Test
    fun testPerHostShardPreservationKeepsOfflineHostConversationsIntact() = runTest {
        val storage = InMemoryProjectionStorage()
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:mac-offline-uuid",
                    instanceId = "mac-offline-uuid",
                    hostname = "Offline-Mac-Studio",
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "cas-offline-only",
                            title = "Cached offline work",
                            projectSlug = "payments-api",
                            workspaceUri = "file:///Users/dev/payments-api",
                            status = CortexStepStatus.DONE,
                            stepCount = 12,
                            updatedAtEpochMs = 1_700_000_000_000L,
                            originInstanceUuid = "mac-offline-uuid",
                            originHostName = "Offline-Mac-Studio",
                        )
                    ),
                    projects = listOf(
                        ProjectWorkspace(
                            id = "payments-api",
                            name = "payments-api",
                            pathDisplay = "~/payments-api",
                            workspaceUri = "file:///Users/dev/payments-api",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = "Offline-Mac-Studio",
                            originInstanceUuid = "mac-offline-uuid",
                        )
                    ),
                )
            )
        )

        val syncStore = ConversationSyncStore(scope = this, projectionStorage = storage)
        syncStore.hydrateFromCache()
        assertEquals(1, syncStore.state.value.summaries.size)
        assertEquals("cas-offline-only", syncStore.state.value.summaries.first().cascadeId)

        // Now apply a fresh handshake from a DIFFERENT online Mac — offline Mac's cached summaries MUST survive!
        val onlineHost = RemoteHostInstance(
            instanceId = "mac-online-uuid",
            hostname = "Online-MacBook-Pro",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mac-online-uuid",
            isOnline = true,
        )
        val handshake = BackendHandshakeResult(
            latencyMs = 24,
            workspaces = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = "cas-online-1",
                    title = "Live rate limiter",
                    projectSlug = "ledger-svc",
                    workspaceUri = "file:///Users/dev/ledger-svc",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 5,
                    updatedAtEpochMs = 1_700_000_100_000L,
                    originInstanceUuid = "mac-online-uuid",
                    originHostName = "Online-MacBook-Pro",
                )
            ),
            availableRelayInstances = listOf(
                RelayInstanceInfo(uuid = "mac-online-uuid", name = "Online-MacBook-Pro", status = RelayInstanceStatus.CONNECTED),
                RelayInstanceInfo(uuid = "mac-offline-uuid", name = "Offline-Mac-Studio", status = RelayInstanceStatus.DISCONNECTED),
            ),
            isSelectedHostOnline = true,
        )

        syncStore.applyHandshake(onlineHost, handshake)
        val allIds = syncStore.state.value.summaries.map { it.cascadeId }.toSet()
        assertTrue("cas-online-1" in allIds, "Online summary should be present")
        assertTrue("cas-offline-only" in allIds, "Offline host cached summary must NOT be wiped")

        val scopedOffline = syncStore.filteredSummaries(
            hostScope = AgentsHostFilterScope.LocalHost("mac-offline-uuid", "Offline-Mac-Studio")
        )
        assertEquals(listOf("cas-offline-only"), scopedOffline.map { it.cascadeId })

        val runningOnly = syncStore.filteredSummaries(quickFilter = AgentsQuickFilter.RUNNING)
        assertEquals(listOf("cas-online-1"), runningOnly.map { it.cascadeId })
    }

    @Test
    fun testOfflineSendQueuesIntoDurableOutboxAndClearsOnInteraction() = runTest {
        val storage = InMemoryProjectionStorage()
        val chatStore = CascadeChatDomainStore(projectionStorage = storage)

        val outcome = chatStore.sendMessage(
            client = null,
            cascadeId = "cas-local-draft",
            message = "Ship Phase 2 KMP",
            isDeviceNetworkReachable = false,
        )
        assertFalse(outcome.dispatchedLive)
        assertTrue(outcome.queuedInOutbox)
        assertEquals(1, chatStore.state.value.pendingOutboxCount)
        assertEquals(1, storage.loadPendingOutbox().size)
        assertTrue(chatStore.state.value.stepsByCascadeId["cas-local-draft"]?.first()?.isQueuedInOutbox == true)

        val waitingStep = CascadeStep(
            cascadeId = "cas-local-draft",
            stepIndex = 1,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "pytest", cwd = "/workspace"),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec("pytest", "/workspace"),
                rawMemberKey = "runCommand",
            ),
        )
        val payload = chatStore.resolveWaitingInteraction(
            client = null,
            cascadeId = "cas-local-draft",
            stepIndex = 1,
            decision = InteractionDecision.AllowWithBiometric,
            stepOverride = waitingStep,
        )
        assertEquals(true, payload.runCommand?.confirm)
        assertEquals(true, payload.runCommand?.biometricVerified)
        assertEquals(payload, chatStore.state.value.lastDispatchedInteraction)
    }

    @Test
    fun testJetboxStreamEventUpdatesAndRemovalsAndLifecycleTransitions() = runTest {
        val coordinator = AntigravityCoreCoordinator(scope = this)
        coordinator.conversationSyncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-stream-1",
                        title = "Streamed task",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.WAITING,
                        stepCount = 4,
                        isUnread = true,
                    )
                )
            )
        )
        assertTrue(coordinator.syncState.value.isStreamHealthy)
        assertEquals(1, coordinator.filteredSummaries(quickFilter = AgentsQuickFilter.NEEDS_YOU).size)

        coordinator.conversationSyncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = emptyList(),
                removedCascadeIds = listOf("cas-stream-1"),
            )
        )
        assertTrue(coordinator.syncState.value.summaries.isEmpty())

        coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        assertFalse(coordinator.connectionState.value.isDeviceNetworkReachable)
        coordinator.connectionStore.onNetworkStatusChanged(
            NetworkReachabilityStatus.Satisfied("wifi0", isExpensive = false, isConstrained = false)
        )
        assertTrue(coordinator.connectionState.value.isDeviceNetworkReachable)
        coordinator.onBackground()
        assertTrue(coordinator.connectionState.value.isNetworkingSuspended)
        assertEquals(ConnectionLifecyclePhase.Disconnected, coordinator.connectionState.value.lifecyclePhase)
    }

    @Test
    fun testCancelPendingConnectionAttemptAndCreateLocalDraftConversation() {
        val coordinator = AntigravityCoreCoordinator()
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = "file:///Users/dev/ledger-svc",
            projectSlug = "ledger-svc",
            title = "Draft check",
        )
        assertTrue(draftId.startsWith("cascade-new-"))
        assertEquals(draftId, coordinator.chatState.value.activeCascadeId)
        assertTrue(coordinator.syncState.value.summaries.any { it.cascadeId == draftId })

        coordinator.cancelPendingConnectionAttempt()
        assertFalse(coordinator.connectionState.value.isConnecting)
        assertEquals(ConnectionLifecyclePhase.Disconnected, coordinator.connectionState.value.lifecyclePhase)
    }

    @Test
    fun testMarkAllReadPreservedAcrossJetboxStreamReplays() = runTest {
        val coordinator = AntigravityCoreCoordinator(scope = this)
        val baseUpdatedMs = 1_700_000_000_000L
        coordinator.conversationSyncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-unread-1",
                        title = "Review API",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.DONE,
                        stepCount = 5,
                        updatedAtEpochMs = baseUpdatedMs,
                        isUnread = true,
                    ),
                ),
            ),
        )
        assertEquals(1, coordinator.syncState.value.summaries.count { it.isUnread })

        coordinator.markAllConversationsRead()
        assertEquals(0, coordinator.syncState.value.summaries.count { it.isUnread })

        // Replaying the same snapshot from JetboxSubscribeToSummaries must NOT flip unread back to true
        coordinator.conversationSyncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-unread-1",
                        title = "Review API",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.DONE,
                        stepCount = 5,
                        updatedAtEpochMs = baseUpdatedMs,
                        isUnread = true,
                    ),
                ),
            ),
        )
        assertEquals(0, coordinator.syncState.value.summaries.count { it.isUnread })

        // Genuinely newer activity (higher stepCount + newer timestamp) marks unread again
        coordinator.conversationSyncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-unread-1",
                        title = "Review API",
                        projectSlug = "ledger-svc",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        status = CortexStepStatus.DONE,
                        stepCount = 7,
                        updatedAtEpochMs = baseUpdatedMs + 60_000L,
                        isUnread = true,
                    ),
                ),
            ),
        )
        assertEquals(1, coordinator.syncState.value.summaries.count { it.isUnread })
    }

    @Test
    fun testCloudRelayTimeoutSurfacesStageDiagnosticBreadcrumb() = runTest {
        withContext(Dispatchers.Default) {
            val hangingEngine = MockEngine { _ ->
                delay(5_000L)
                respond("", HttpStatusCode.OK)
            }
            val coordinator = AntigravityCoreCoordinator(
                scope = this,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(hangingEngine),
                    )
                },
            )
            coordinator.connectionStore.handshakeHardTimeoutMs = 350L

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
                    sessionCookie = "SAPISID=secret_cookie_value; SID=sid_value",
                    relayApiKey = "AI" + "zaSyDIAGTEST0000000000000000000000000",
                    startSummaryStream = false,
                )
            }
            val expectedEngine = "engine=${platformTransportEngineName()}"
            assertEquals(504, err.statusCode)
            assertTrue(err.body.contains(expectedEngine), "Expected engine tag in timeout error: ${err.body}")
            assertTrue(err.body.contains("origin=antigravity.google.com"), "Expected canonical origin in timeout error: ${err.body}")
            assertTrue(err.body.contains("trace="), "Expected stage trace in timeout error: ${err.body}")
            assertFalse(err.body.contains("secret_cookie_value"), "Timeout error must never leak raw cookie values")
            assertTrue(coordinator.lastHandshakeDiagnostic().contains(expectedEngine))
        }
    }

    @Test
    fun testCoordinatorHydratesConversationsInBackgroundWhenInitialHandshakeDefersSync() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val validKey = "AI" + "zaSyDEFERREDSYNC000000000000000000000"
            val countMutex = Mutex()
            var workspaceCalls = 0
            var trajectoryCalls = 0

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
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val jsonPayload = countMutex.withLock {
                            when {
                                bodyText.contains("GetWorkspaceInfos") -> {
                                    workspaceCalls += 1
                                    if (workspaceCalls <= 1) {
                                        """{"workspaces":[]}"""
                                    } else {
                                        """{"workspaces":[{"workspaceUri":"file:///Users/dev/payments","displayName":"payments"}]}"""
                                    }
                                }
                                bodyText.contains("GetAllCascadeTrajectories") -> {
                                    trajectoryCalls += 1
                                    if (trajectoryCalls <= 1) {
                                        // Call 1 is the initial handshake's local Desktop trajectory fetch (Cloud never hits Desktop ProxyCommand)
                                        """{"trajectorySummaries":{}}"""
                                    } else {
                                        """{"trajectorySummaries":{"cas-bg-1":{"summary":"Background Hydrated Chat","stepCount":6,"status":"CORTEX_STEP_STATUS_DONE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/payments"}]}}}"""
                                    }
                                }
                                else -> """{"projects":[]}"""
                            }
                        }
                        val b64 = ByteString.of(*jsonPayload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                scope = this,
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

            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$rawUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertEquals("MacBook Pro", handshake.resolvedHostname)
            assertTrue(handshake.summaries.isEmpty(), "Initial handshake must simulate deferred empty summaries")

            // Wait for the deferred background sync launched by onHandshakeSucceeded to populate summaries.
            var hydrated = false
            for (i in 0 until 80) {
                if (coordinator.syncState.value.summaries.any { it.cascadeId == "cas-bg-1" }) {
                    hydrated = true
                    break
                }
                delay(50L)
            }
            assertTrue(hydrated, "Background hydration must populate summaries when initial handshake returned empty")
        }
    }

    @Test
    fun testLiveUserDisplayNameHydratesFromGetUserStatusAndPersistsAcrossRestart() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            val validKey = "AI" + "zaSyUSERPROFILE0000000000000000000000"
            val prefs = InMemoryPreferencesStore()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["Venciallee","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val jsonPayload = when {
                            bodyText.contains("GetUserStatus") ->
                                """{"userStatus":{"name":"Vencial Lee","email":"venciallee@gmail.com","userTier":{"name":"Google AI Ultra"}}}"""
                            bodyText.contains("GetWorkspaceInfos") ->
                                """{"workspaces":[{"workspaceUri":"file:///Users/dev/demo-agent","displayName":"demo-agent"}]}"""
                            bodyText.contains("GetAllCascadeTrajectories") ->
                                """{"trajectorySummaries":{}}"""
                            else -> """{"projects":[]}"""
                        }
                        val b64 = ByteString.of(*jsonPayload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                scope = this,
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

            // Fresh live coordinator starts with null userDisplayName (never mock "Alex")
            assertEquals(null, coordinator.connectionState.value.userDisplayName)

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$rawUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )

            // Wait for background GetUserStatus hydration launched in onHandshakeSucceeded
            var resolved: String? = null
            for (i in 0 until 60) {
                resolved = coordinator.connectionState.value.userDisplayName
                if (resolved != null) break
                delay(25L)
            }
            assertEquals("Vencial", resolved)

            // Cold-starting a fresh coordinator with the same preferencesStore hydrates cached name immediately
            val restarted = AntigravityCoreCoordinator(preferencesStore = prefs)
            assertEquals("Vencial", restarted.connectionState.value.userDisplayName)

            // Disconnect clears both live state and persisted userDisplayName
            coordinator.disconnectAndClearCredentials()
            assertEquals(null, coordinator.connectionState.value.userDisplayName)
            assertEquals(null, AntigravityCoreCoordinator(preferencesStore = prefs).connectionState.value.userDisplayName)
        }
    }

    @Test
    fun testMultiHostDeviceSwitchUpdatesScopedProjectsAndPreservesCloudRepos() = runTest {
        withContext(Dispatchers.Default) {
            val mbpUuid = "11111111-1111-4111-8111-111111111111-v2"
            val macMiniUuid = "22222222-2222-4222-8222-222222222222-v2"
            val macMiniName = "devstation-mac-mini-local-swift-vapor"
            val validKey = "AI" + "zaSyMULTIHOSTTEST00000000000000000000"

            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())
            val directCloudProjectsResp = pbLen(
                1,
                pbStr(1, "cloud-pocket-1") + pbStr(2, "venciallee/PocketAntigravity"),
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        if (path.endsWith("/ListProjects")) {
                            respond(
                                content = directCloudProjectsResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$mbpUuid",["MacBook Pro","2.33.0",true],1,[1740000000,0]],["$macMiniUuid",["$macMiniName","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val targetsMini = bodyText.contains(macMiniUuid)
                        val jsonPayload = when {
                            bodyText.contains("GetWorkspaceInfos") && targetsMini ->
                                """{"workspaces":[{"workspaceUri":"file:///Users/mini/vapor-backend","displayName":"vapor-backend"},{"workspaceUri":"file:///Users/mini/PocketAntigravity","displayName":"PocketAntigravity"}]}"""
                            bodyText.contains("GetWorkspaceInfos") ->
                                """{"workspaces":[{"workspaceUri":"file:///Users/mbp/ios-app","displayName":"ios-app"},{"workspaceUri":"file:///Users/mbp/PocketAntigravity","displayName":"PocketAntigravity"}]}"""
                            bodyText.contains("GetAllCascadeTrajectories") && targetsMini ->
                                """{"trajectorySummaries":{"cas-mini-1":{"summary":"Mini Vapor Migration","stepCount":3,"status":"CORTEX_STEP_STATUS_DONE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/mini/PocketAntigravity"}]}}}"""
                            bodyText.contains("GetAllCascadeTrajectories") ->
                                """{"trajectorySummaries":{"cas-mbp-1":{"summary":"MBP iOS Build","stepCount":4,"status":"CORTEX_STEP_STATUS_DONE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/mbp/PocketAntigravity"}]}}}"""
                            else -> """{"projects":[]}"""
                        }
                        val b64 = ByteString.of(*jsonPayload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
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
                    relayUrlString = "https://antigravity.google.com/r/$mbpUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = validKey,
                    startSummaryStream = false,
                )

                // Initial handshake targets MacBook Pro (and federates both reachable Macs + Cloud)
                val mbpScope = AgentsHostFilterScope.LocalHost(mbpUuid, "MacBook Pro")
                val miniScope = AgentsHostFilterScope.LocalHost(macMiniUuid, macMiniName)
                val cloudScope = AgentsHostFilterScope.AntigravityCloud

                // Switch to Mac mini -> scoped refresh must fetch vapor-backend & Mac mini PocketAntigravity and reconcile selectedProjectId
                coordinator.selectHostScope(miniScope)
                var miniProjects: List<ProjectWorkspace> = emptyList()
                for (i in 0 until 60) {
                    miniProjects = coordinator.filteredProjects(hostScope = miniScope)
                    if (coordinator.connectionState.value.activeHost?.instanceId == macMiniUuid &&
                        miniProjects.any { it.name == "vapor-backend" } &&
                        coordinator.workspaceStore.state.value.selectedProjectId.let { selId ->
                            miniProjects.any { it.id == selId }
                        }
                    ) {
                        break
                    }
                    delay(25L)
                }
                assertEquals(macMiniUuid, coordinator.connectionState.value.activeHost?.instanceId)
                assertEquals(setOf("vapor-backend", "PocketAntigravity"), miniProjects.map { it.name }.toSet())
                assertFalse(miniProjects.any { it.name == "ios-app" }, "MacBook Pro repo must not leak into Mac mini scope")
                assertFalse(miniProjects.any { it.runtime == ProjectRuntimeTarget.CLOUD }, "Cloud repo must not leak into Mac mini scope")
                val selectedMiniId = coordinator.workspaceStore.state.value.selectedProjectId
                assertTrue(miniProjects.any { it.id == selectedMiniId }, "Selected project must belong to Mac mini after device switch")

                // Mac mini's PocketAntigravity summary must point to Mac mini's reconciled project ID
                val miniSummary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == "cas-mini-1" }
                val miniPocketProj = miniProjects.first { it.name == "PocketAntigravity" }
                assertEquals(miniPocketProj.id, miniSummary?.projectSlug)

                // 0-conversation Cloud project must survive local-host-only refresh
                val cloudProjects = coordinator.filteredProjects(hostScope = cloudScope)
                assertTrue(
                    cloudProjects.any { it.name == "venciallee/PocketAntigravity" },
                    "0-conversation Cloud project must remain available after local host refresh",
                )

                // Switch back to MacBook Pro -> scoped projects must isolate to MacBook Pro repos only
                coordinator.selectHostScope(mbpScope)
                var mbpProjects: List<ProjectWorkspace> = emptyList()
                for (i in 0 until 60) {
                    mbpProjects = coordinator.filteredProjects(hostScope = mbpScope)
                    if (coordinator.connectionState.value.activeHost?.instanceId == mbpUuid &&
                        mbpProjects.any { it.name == "ios-app" } &&
                        coordinator.workspaceStore.state.value.selectedProjectId.let { selId ->
                            mbpProjects.any { it.id == selId }
                        }
                    ) {
                        break
                    }
                    delay(25L)
                }
                assertEquals(mbpUuid, coordinator.connectionState.value.activeHost?.instanceId)
                assertEquals(setOf("ios-app", "PocketAntigravity"), mbpProjects.map { it.name }.toSet())
                assertFalse(mbpProjects.any { it.name == "vapor-backend" }, "Mac mini repo must not leak into MacBook Pro scope")
            } finally {
                coordinator.disconnectAndClearCredentials()
                coordinator.close()
            }
        }
    }

    @Test
    fun testProjectMatchesHostScopeIsolatesMacBookProHostFromSecondMac() = runTest {
        val syncStore = ConversationSyncStore(scope = this, projectionStorage = InMemoryProjectionStorage())
        val mbpHost = RemoteHostInstance(
            instanceId = "uuid-mbp",
            hostname = "MacBook Pro",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-mbp",
            isOnline = true,
        )
        val miniHost = RemoteHostInstance(
            instanceId = "uuid-mini",
            hostname = "devstation-mac-mini-local-swift-vapor",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-mini",
            isOnline = true,
        )
        val knownHosts = listOf(mbpHost, miniHost)

        // Legacy/untagged project with hostName == "MacBook Pro" and null originInstanceUuid
        val legacyMbpProject = ProjectWorkspace(
            id = "legacy-mbp-repo",
            name = "legacy-mbp-repo",
            pathDisplay = "~/legacy-mbp-repo",
            workspaceUri = "file:///Users/dev/legacy-mbp-repo",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook Pro",
            originInstanceUuid = null,
        )
        val miniProject = ProjectWorkspace(
            id = "vapor-svc",
            name = "vapor-svc",
            pathDisplay = "~/vapor-svc",
            workspaceUri = "file:///Users/mini/vapor-svc",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = miniHost.hostname,
            originInstanceUuid = miniHost.instanceId,
        )
        val cloudProject = ProjectWorkspace(
            id = "cloud:venciallee/PocketAntigravity",
            name = "venciallee/PocketAntigravity",
            pathDisplay = "Cloud · venciallee/PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Cloud",
        )

        val mbpScope = AgentsHostFilterScope.LocalHost(mbpHost.instanceId, mbpHost.hostname)
        val miniScope = AgentsHostFilterScope.LocalHost(miniHost.instanceId, miniHost.hostname)

        assertTrue(syncStore.projectMatchesHostScope(legacyMbpProject, mbpScope, knownHosts, activeHost = miniHost))
        assertFalse(
            syncStore.projectMatchesHostScope(legacyMbpProject, miniScope, knownHosts, activeHost = miniHost),
            "Project with hostName='MacBook Pro' must never leak into Mac mini scope when multiple local hosts exist",
        )
        assertTrue(syncStore.projectMatchesHostScope(miniProject, miniScope, knownHosts, activeHost = miniHost))
        assertFalse(syncStore.projectMatchesHostScope(cloudProject, miniScope, knownHosts, activeHost = miniHost))
        assertTrue(syncStore.projectMatchesHostScope(cloudProject, AgentsHostFilterScope.AntigravityCloud, knownHosts, activeHost = miniHost))
    }

    @Test
    fun testConversationPreloadHydratesLoadingTitleCachesStepsAndPersistsProjectCollapse() = runTest {
        withContext(Dispatchers.Default) {
            val prefs = InMemoryPreferencesStore()
            val storage = InMemoryProjectionStorage()
            val rawUuid = "98765432-1111-4000-8000-123456789abc"
            val unhydratedId = "aaaa1111-2222-4000-8000-000000000001"
            val resolvedId = "bbbb1111-2222-4000-8000-000000000002"
            val validKey = "AI" + "zaSyTESTPRELOAD00000000000000000000000"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["MacBook-Pro","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val jsonPayload = when {
                            bodyText.contains("GetWorkspaceInfos") ->
                                """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample_app_ai","displayName":"sample_app_ai"}]}"""
                            bodyText.contains("GetAllCascadeTrajectories") ->
                                """{
                                    "trajectorySummaries": {
                                        "$unhydratedId": {
                                            "stepCount": 2,
                                            "status": "CASCADE_RUN_STATUS_IDLE",
                                            "lastModifiedTime": "2026-04-01T10:00:00Z",
                                            "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai"}]
                                        },
                                        "$resolvedId": {
                                            "summary": "Optimize startup trace",
                                            "stepCount": 2,
                                            "status": "CASCADE_RUN_STATUS_IDLE",
                                            "lastModifiedTime": "2026-04-02T10:00:00Z",
                                            "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai"}]
                                        }
                                    }
                                }"""
                            bodyText.contains("GetCascadeTrajectorySteps") ->
                                """{
                                    "steps": [
                                        {
                                            "stepIndex": 0,
                                            "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                            "status": "CORTEX_STEP_STATUS_DONE",
                                            "userInput": {"userResponse": "Investigate SampleApp cold start regression"}
                                        },
                                        {
                                            "stepIndex": 1,
                                            "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                                            "status": "CORTEX_STEP_STATUS_DONE",
                                            "plannerResponse": {"response": "Cached steps ready for Frame 0."}
                                        }
                                    ]
                                }"""
                            else -> """{}"""
                        }
                        val b64 = ByteString.of(*jsonPayload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            // 1. Before hydration, an unhydrated server summary never displays "New Conversation"
            //    or a stuck "Loading..." spinner (aligned 1:1 with Antigravity Web): it falls back
            //    immediately to "Untitled conversation" even while background hydration runs.
            val previewCoordinator = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                projectionStorage = storage,
                autoPreloadConversations = false,
            )
            val unhydratedSummary = CascadeSummary(
                cascadeId = unhydratedId,
                title = "New Conversation",
                hasResolvedTitle = false,
                projectSlug = "sample_app_ai",
                workspaceUri = "file:///Users/dev/sample_app_ai",
                status = CortexStepStatus.DONE,
                stepCount = 2,
            )
            assertFalse(previewCoordinator.isSummaryTitleLoading(unhydratedSummary))
            assertEquals("Untitled conversation", previewCoordinator.displayTitleForSummary(unhydratedSummary))
            previewCoordinator.conversationSyncStore.markHydrating(unhydratedId)
            assertFalse(previewCoordinator.isSummaryTitleLoading(unhydratedSummary))
            assertEquals("Untitled conversation", previewCoordinator.displayTitleForSummary(unhydratedSummary))

            // Local user-created drafts must still display their draft title without loading spinner
            val localDraftId = previewCoordinator.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/sample_app_ai",
                projectSlug = "sample_app_ai",
                title = "New Conversation",
            )
            val localDraftSummary = previewCoordinator.syncState.value.summaries.first { it.cascadeId == localDraftId }
            assertFalse(previewCoordinator.isSummaryTitleLoading(localDraftSummary))
            assertEquals("New Conversation", previewCoordinator.displayTitleForSummary(localDraftSummary))

            // 2. Live connection schedules background preloader -> hydrates title & caches steps to memory + disk
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                projectionStorage = storage,
                scope = this,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$rawUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )

            var hydratedTitle: String? = null
            for (i in 0 until 80) {
                val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == unhydratedId }
                val cachedSteps = coordinator.chatState.value.stepsByCascadeId[unhydratedId].orEmpty()
                if (summary?.hasResolvedTitle == true && cachedSteps.size == 2) {
                    hydratedTitle = summary.title
                    break
                }
                delay(25L)
            }
            assertEquals("Investigate SampleApp cold start regression", hydratedTitle)
            assertEquals(2, storage.loadSteps(unhydratedId).size)
            assertFalse(coordinator.isSummaryTitleLoading(coordinator.syncState.value.summaries.first { it.cascadeId == unhydratedId }))

            // 3. Cold-start hydration warms persisted titles + steps immediately into memory for Frame 0 entry
            val coldStarted = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                projectionStorage = storage,
                autoPreloadConversations = false,
            )
            coldStarted.hydrateOfflineCache()
            val restoredSummary = coldStarted.syncState.value.summaries.firstOrNull { it.cascadeId == unhydratedId }
            assertEquals("Investigate SampleApp cold start regression", restoredSummary?.title)
            assertTrue(restoredSummary?.hasResolvedTitle == true)
            assertEquals(2, coldStarted.chatState.value.stepsByCascadeId[unhydratedId]?.size)

            // 4. Collapsing a project persists across restarts via KeyValuePreferencesStore
            assertFalse(coordinator.workspaceStore.isProjectCollapsed("sample_app_ai"))
            coordinator.workspaceStore.toggleProjectExpanded("sample_app_ai")
            assertTrue(coordinator.workspaceStore.isProjectCollapsed("sample_app_ai"))

            // 5. Pinned section defaults expanded and persists collapsed state across restarts
            assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
            coordinator.workspaceStore.togglePinnedSectionCollapsed()
            assertTrue(coordinator.workspaceStore.isPinnedSectionCollapsed())

            val restartedAfterCollapse = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                projectionStorage = storage,
                autoPreloadConversations = false,
            )
            assertTrue(restartedAfterCollapse.workspaceStore.isProjectCollapsed("sample_app_ai"))
            assertTrue(restartedAfterCollapse.workspaceStore.isPinnedSectionCollapsed())

            restartedAfterCollapse.workspaceStore.togglePinnedSectionCollapsed()
            assertFalse(restartedAfterCollapse.workspaceStore.isPinnedSectionCollapsed())

            previewCoordinator.close()
            coldStarted.close()
            restartedAfterCollapse.close()
        }
    }

    @Test
    fun testFailedOrDeferredHandshakePreservesCachedProjectsAndSummaries() = runTest {
        val hostUuid = "devstation-mac-mini-local-swift-vapor"
        val storage = InMemoryProjectionStorage()
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:$hostUuid",
                    instanceId = hostUuid,
                    hostname = hostUuid,
                    projects = listOf(
                        ProjectWorkspace(
                            id = "PocketAntigravity",
                            name = "PocketAntigravity",
                            pathDisplay = "Local · $hostUuid",
                            workspaceUri = "file:///Users/mini/PocketAntigravity",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = hostUuid,
                            activeBranch = "main",
                            originInstanceUuid = hostUuid,
                        ),
                    ),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "cas-cached-mini-1",
                            title = "Cached Mini Session",
                            projectSlug = "PocketAntigravity",
                            workspaceUri = "file:///Users/mini/PocketAntigravity",
                            status = CortexStepStatus.DONE,
                            stepCount = 3,
                            originInstanceUuid = hostUuid,
                            originHostName = hostUuid,
                        ),
                    ),
                ),
            ),
        )

        val syncStore = ConversationSyncStore(scope = this, projectionStorage = storage)
        syncStore.hydrateFromCache()
        assertEquals(1, syncStore.state.value.projects.count { !it.isNoProject })
        assertEquals(1, syncStore.state.value.summaries.size)

        val host = RemoteHostInstance(
            instanceId = hostUuid,
            hostname = hostUuid,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = false,
        )
        val failedHandshake = BackendHandshakeResult(
            latencyMs = 180,
            workspaces = emptyList(),
            summaries = emptyList(),
            resolvedHostname = hostUuid,
            resolvedInstanceUuid = hostUuid,
            availableRelayInstances = listOf(
                RelayInstanceInfo(uuid = hostUuid, name = hostUuid, status = RelayInstanceStatus.DISCONNECTED),
            ),
            isSelectedHostOnline = false,
            succeededInstanceUuids = emptyList(),
            initialSyncCompleted = false,
        )
        syncStore.applyHandshake(host, failedHandshake)

        // Cached project & conversation MUST survive failed/deferred handshake in memory and on disk
        assertTrue(syncStore.state.value.projects.any { it.name == "PocketAntigravity" })
        assertTrue(syncStore.state.value.summaries.any { it.cascadeId == "cas-cached-mini-1" })
        val persistedShard = storage.loadAllHostShards().firstOrNull { it.hostKey == "host:$hostUuid" }
        assertEquals(1, persistedShard?.projects?.size)
        assertEquals(1, persistedShard?.summaries?.size)
    }

    @Test
    fun testSendMessageAgainstUnregisteredRelayQueuesOutboxMarksHostOfflineAndStopsStreaming() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySENDUNREG400000000000000000000000"
            val hostUuid = "devstation-mac-mini-local-swift-vapor"
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
            val callMutex = Mutex()
            var startCascadeCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["$hostUuid","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        if (bodyText.contains("StartCascade") || bodyText.contains("SendUserCascadeMessage")) {
                            callMutex.withLock { startCascadeCalls += 1 }
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val payload = if (bodyText.contains("GetWorkspaceInfos")) {
                                """{"workspaces":[{"workspaceUri":"file:///Users/mini/PocketAntigravity","displayName":"PocketAntigravity"}]}"""
                            } else {
                                """{"trajectorySummaries":{}}"""
                            }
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

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertTrue(
                coordinator.connectionState.value.activeHost?.isOnline == true,
                "Expected host online immediately after initial handshake",
            )

            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "",
                projectSlug = "No Project",
                title = "没拉到任何 project 啊",
            )
            val outcome = coordinator.sendMessage(
                cascadeId = draftId,
                message = "没拉到任何 project 啊",
                workspaceUri = "",
                isOptimisticDraft = true,
                instanceUuidOverride = hostUuid,
            )

            assertFalse(outcome.dispatchedLive, "Expected dispatchedLive=false, outcome=$outcome")
            assertTrue(outcome.queuedInOutbox, "Expected queuedInOutbox=true, outcome=$outcome")
            assertTrue(outcome.hostOfflineDetected, "Expected hostOfflineDetected=true, outcome=$outcome")
            val observedCalls = callMutex.withLock { startCascadeCalls }
            // The host was verified moments ago by connectCloudRelay, so the relay client grants exactly one
            // grace retry to absorb Desktop's WebChannel reconnect gap (#249), then marks it dead: never a storm.
            assertEquals(2, observedCalls, "Unregistered host: single grace retry for a just-verified instance, never more")
            assertFalse(coordinator.connectionState.value.activeHost?.isOnline == true, "Active host must flip offline immediately")
            assertFalse(coordinator.isCascadeActivelyStreaming(outcome.resolvedCascadeId), "Queued offline turn must never appear streaming")
            val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == outcome.resolvedCascadeId }
            assertEquals(CortexStepStatus.PENDING, summary?.status, "Expected PENDING summary status, summary=$summary")
            assertFalse((outcome.errorMessage ?: "").contains("type.googleapis.com"), "Raw @type leaked: ${outcome.errorMessage}")
            coordinator.close()
        }
    }

    @Test
    fun testIdleCachedTrajectoryFastPathSkipsRpcAndForceRefreshBypassesCache() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val cid = "cas-idle-fastpath-1"
            storage.saveSteps(
                cid,
                listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Initial question",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Initial answer"),
                    ),
                ),
            )

            val countMutex = Mutex()
            var stepFetchCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/app","displayName":"app"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Idle Cached Chat","stepCount":2,"status":"CORTEX_STEP_STATUS_DONE","lastModifiedTime":"2026-01-01T00:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/app"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val ct = request.body.contentType?.toString()
                            ?: request.headers[HttpHeaders.ContentType].orEmpty()
                        if (ct.contains("application/proto")) {
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            countMutex.withLock { stepFetchCalls += 1 }
                            respond(
                                content = """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Initial question"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Refreshed answer"}}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42100",
                csrfToken = "csrf-idle-test",
                startSummaryStream = false,
            )

            // 1. Entering cached idle DONE conversation -> 0-RTT fast-path, 0 HTTP calls
            val fastSteps = coordinator.syncSteps(cascadeId = cid, knownStepCount = 2)
            assertEquals(2, fastSteps.size)
            assertEquals("Initial answer", fastSteps[1].plannerResponse?.response)
            assertEquals(0, countMutex.withLock { stepFetchCalls }, "Idle cached DONE trajectory must serve in 0 RTT")

            // 2. Explicit forceSyncSteps bypasses idle cache and fetches fresh server steps
            val forcedSteps = coordinator.forceSyncSteps(cascadeId = cid, knownStepCount = 2)
            assertEquals(2, forcedSteps.size)
            assertEquals("Refreshed answer", forcedSteps[1].plannerResponse?.response)
            assertEquals(1, countMutex.withLock { stepFetchCalls }, "forceSyncSteps must bypass idle cache")
            coordinator.close()
        }
    }

    @Test
    fun testConcurrentPreloadAndForegroundSyncCoalesceIntoSingleRpc() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-coalesce-kmp-1"
            val countMutex = Mutex()
            var stepFetchCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val ct = request.body.contentType?.toString()
                            ?: request.headers[HttpHeaders.ContentType].orEmpty()
                        if (ct.contains("application/proto")) {
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            countMutex.withLock { stepFetchCalls += 1 }
                            delay(120L)
                            respond(
                                content = """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Coalesced prompt"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Coalesced reply"}}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "mac-coalesce",
                    hostname = "Coalesce Mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42101",
                    isOnline = true,
                ),
                csrfToken = "csrf-coalesce",
                httpClientOverride = HttpClient(engine),
            )
            val store = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())

            val results = listOf(
                async { store.preloadSteps(client, cid, knownStepCount = 2) },
                async { store.syncSteps(client, cid, knownStepCount = 2) },
            ).awaitAll()

            assertEquals(2, results[0].size)
            assertEquals(2, results[1].size)
            assertEquals("Coalesced reply", results[1][1].plannerResponse?.response)
            assertEquals(1, countMutex.withLock { stepFetchCalls }, "Concurrent preloadSteps + syncSteps must coalesce into 1 RPC")
        }
    }

    @Test
    fun testConnectionStatusAccuracyAcrossSyncDisappearanceNetworkLossAndColdRestore() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyDOMAINSTATUS000000000000000000000"
            val macAUuid = "aaaa-mac-a-v2"
            val macBUuid = "bbbb-mac-b-v2"
            val macCUuid = "cccc-mac-removed-v2"
            var listStep = 0

            val storage = InMemoryProjectionStorage()
            // Pre-populate disk cache with stale isOnline = true for a removed/offline host
            storage.saveKnownHosts(
                listOf(
                    RemoteHostInstance(
                        instanceId = macAUuid,
                        hostname = "MacBook A",
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "https://antigravity.google.com/r/$macAUuid",
                        isOnline = true,
                    ),
                    RemoteHostInstance(
                        instanceId = macCUuid,
                        hostname = "Old iMac",
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "https://antigravity.google.com/r/$macCUuid",
                        isOnline = true,
                    ),
                )
            )
            val secrets = dev.antigravity.shared.platform.InMemorySecretStore()
            secrets.saveCredentials(
                dev.antigravity.shared.platform.SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$macAUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "MacBook A",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = macAUuid,
                    relayApiKey = validKey,
                )
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        val payload = when (listStep) {
                            // Step 0: Handshake — MacBook A & MacBook B both online (Old iMac absent!)
                            0 -> """[[["$macAUuid",["MacBook A","2.34.0",true],1,[1740000000,0]],["$macBUuid",["MacBook B","2.34.0",true],1,[1740000000,0]]],5]"""
                            // Step 1: Refresh — MacBook A went offline (DISCONNECTED), MacBook B stays online
                            else -> """[[["$macAUuid",["MacBook A","2.34.0",true],2,[1740000000,0]],["$macBUuid",["MacBook B","2.34.0",true],1,[1740000000,0]]],5]"""
                        }
                        respond(
                            content = payload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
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

            val coordinator = AntigravityCoreCoordinator(
                secretStore = secrets,
                projectionStorage = storage,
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

            // 1. Handshake marks absent cached Cloud Relay host ("Old iMac") offline immediately
            coordinator.restoreSavedSession(startSummaryStream = false)
            val afterHandshake = coordinator.connectionState.value
            assertTrue(afterHandshake.isConnected)
            assertTrue(afterHandshake.isLocalHostOnline(macAUuid, "MacBook A"))
            assertTrue(afterHandshake.isLocalHostOnline(macBUuid, "MacBook B"))
            assertFalse(
                afterHandshake.isLocalHostOnline(macCUuid, "Old iMac"),
                "Host absent from authoritative ListInstances must be reported offline",
            )
            assertFalse(
                afterHandshake.knownHosts.first { it.instanceId == macCUuid }.isOnline,
                "Absent cached Cloud Relay host in knownHosts must be marked isOnline=false",
            )

            // 2. Refresh in AllHosts mode when activeHost (MacBook A) goes offline & MacBook B stays online:
            //    refreshWorkspacesAndSummaries must sync updated relay states into ConnectionState and
            //    promote activeHost to MacBook B without overwriting MacBook A back to online.
            listStep = 1
            coordinator.refreshWorkspacesAndSummaries(
                hostScope = AgentsHostFilterScope.AllHosts,
                skipRelayListRefresh = false,
            )
            val afterRefresh = coordinator.connectionState.value
            assertFalse(afterRefresh.isLocalHostOnline(macAUuid, "MacBook A"))
            assertTrue(afterRefresh.isLocalHostOnline(macBUuid, "MacBook B"))
            assertEquals(macBUuid, afterRefresh.activeHost?.instanceId)
            assertTrue(afterRefresh.isConnected)
            assertFalse(afterRefresh.knownHosts.first { it.instanceId == macAUuid }.isOnline)
            assertTrue(afterRefresh.knownHosts.first { it.instanceId == macBUuid }.isOnline)

            // 3. Network drop clears isConnected + host online indicators; recovery enters Connecting (not OnlineIdle)
            var recoveryTriggered = false
            coordinator.connectionStore.onNetworkRecovered = { recoveryTriggered = true }
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            val noNet = coordinator.connectionState.value
            assertFalse(noNet.isDeviceNetworkReachable)
            assertFalse(noNet.isConnected)
            assertEquals(ConnectionLifecyclePhase.NoNetwork, noNet.lifecyclePhase)
            assertEquals("No Internet Connection", noNet.statusText)
            assertFalse(noNet.isHostScopeOnline(AgentsHostFilterScope.AllHosts))
            assertFalse(noNet.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud))
            assertTrue(noNet.knownHosts.all { !it.isOnline })

            coordinator.connectionStore.onNetworkStatusChanged(
                NetworkReachabilityStatus.Satisfied("wifi0", isExpensive = false, isConstrained = false)
            )
            val recovering = coordinator.connectionState.value
            assertTrue(recovering.isDeviceNetworkReachable)
            assertEquals(
                ConnectionLifecyclePhase.Connecting,
                recovering.lifecyclePhase,
                "Network recovery must enter Connecting rather than falsely claiming OnlineIdle before probe",
            )
            assertTrue(recoveryTriggered, "Network recovery must notify coordinator to re-probe")
            coordinator.close()
        }
    }

    @Test
    fun testSendMessageAutoRecoversEvictedZeroServerTurnCascadeAndMigratesState() = runTest {
        withContext(Dispatchers.Default) {
            val evictedId = "v1/evicted-zero-turn-chat"
            val freshId = "v1/recovered-fresh-01"
            var startCalls = 0
            val sentToIds = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/StartCascade") -> {
                        startCalls += 1
                        respond(
                            content = """{"cascadeId":"$freshId"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        val cid = Regex("\"cascadeId\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1).orEmpty()
                        sentToIds.add(cid)
                        if (cid == freshId) {
                            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        } else {
                            respond(
                                content = """{"code":"not_found","message":"session not found"}""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/LoadTrajectory") -> respond(
                        content = """{"code":"not_found","message":"session not found"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18991",
                csrfToken = "csrf-ok",
                hostName = "Test Mac",
                startSummaryStream = false,
            )

            // Seed conversation matching user's screenshot: only 1 prior USER_INPUT bubble, 0 assistant/tool steps
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = evictedId,
                    title = "介绍下这个仓库",
                    projectSlug = "sample_app_ai",
                    workspaceUri = "cloud://sample_app_ai",
                    branchName = "feat/support_desktop_sync",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    isCloud = true,
                    cloudProjectId = "cp-sample-app",
                    originHostName = "Antigravity",
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    evictedId to listOf(
                        CascadeStep(
                            cascadeId = evictedId,
                            stepIndex = 0,
                            type = CortexStepType.USER_INPUT,
                            status = CortexStepStatus.DONE,
                            userInput = "介绍下这个仓库",
                        ),
                    ),
                ),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(evictedId)

            val outcome = coordinator.sendMessage(
                cascadeId = evictedId,
                message = "Who is the most violent",
                workspaceUri = "cloud://sample_app_ai",
                isCloud = true,
                cloudProjectId = "cp-sample-app",
                isOptimisticDraft = false,
            )

            assertTrue(outcome.dispatchedLive, "Expected evicted zero-server-turn chat to auto-recover live")
            assertEquals(freshId, outcome.resolvedCascadeId)
            assertEquals(1, startCalls, "Expected exactly 1 recovery StartCascade call")
            assertTrue(freshId in sentToIds)
            assertEquals(freshId, coordinator.chatState.value.activeCascadeId)
            assertEquals(2, coordinator.chatState.value.stepsByCascadeId[freshId]?.size)
            assertTrue(coordinator.syncState.value.summaries.any { it.cascadeId == freshId })
            assertNull(coordinator.chatState.value.stepLoadErrorText)
            coordinator.close()
        }
    }

    @Test
    fun testSendMessageOnMultiTurnConversationDoesNotForkOnNotFoundAndSupportsCleanRetry() = runTest {
        withContext(Dispatchers.Default) {
            val existingId = "v1/multi-turn-chat"
            var startCalls = 0
            var failSend = true

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/StartCascade") -> {
                        startCalls += 1
                        respond("""{"cascadeId":"v1/should-not-fork"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        if (failSend) {
                            respond(
                                content = """{"code":"not_found","message":"session not found"}""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    }
                    path.endsWith("/LoadTrajectory") -> respond(
                        content = """{"code":"not_found","message":"session not found"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18992",
                csrfToken = "csrf-ok",
                hostName = "Test Mac",
                startSummaryStream = false,
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = existingId,
                    title = "Multi-turn thread",
                    projectSlug = "sample_app_ai",
                    workspaceUri = "cloud://sample_app_ai",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    isCloud = true,
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    existingId to listOf(
                        CascadeStep(cascadeId = existingId, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Hi"),
                        CascadeStep(cascadeId = existingId, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE),
                    ),
                ),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(existingId)

            val firstOutcome = coordinator.sendMessage(
                cascadeId = existingId,
                message = "Follow up question",
                workspaceUri = "cloud://sample_app_ai",
                isCloud = true,
            )
            assertFalse(firstOutcome.dispatchedLive)
            assertFalse(firstOutcome.queuedInOutbox)
            assertEquals(0, startCalls, "Must NOT silently fork a multi-turn conversation via StartCascade")
            val errBanner = coordinator.chatState.value.stepLoadErrorText.orEmpty()
            assertTrue(errBanner.contains("This conversation was not found on this host"), "Unexpected banner: $errBanner")
            assertFalse(errBanner.contains("HTTP 500"), "Must not wrap error in HTTP 500: $errBanner")
            assertNotNull(coordinator.chatState.value.lastFailedSendByCascadeId[existingId])

            // Retry once backend accepts send: error clears and user bubble is NOT duplicated
            failSend = false
            val retryOutcome = coordinator.retryLastFailedMessage(existingId)
            assertNotNull(retryOutcome)
            assertTrue(retryOutcome.dispatchedLive)
            assertNull(coordinator.chatState.value.stepLoadErrorText)
            assertNull(coordinator.chatState.value.lastFailedSendByCascadeId[existingId])
            val steps = coordinator.chatState.value.stepsByCascadeId[existingId].orEmpty()
            assertEquals(1, steps.count { it.userInput == "Follow up question" }, "Retry must not duplicate failed user bubble")
            coordinator.close()
        }
    }

    @Test
    fun testCreateLocalDraftConversationPreservesCloudAndProjectMetadata() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(
                ProjectWorkspace(
                    id = "sample_app_ai",
                    name = "sample_app_ai",
                    pathDisplay = "Antigravity Cloud",
                    workspaceUri = "cloud://sample_app_ai",
                    runtime = ProjectRuntimeTarget.CLOUD,
                    hostName = "Antigravity",
                    activeBranch = "feat/support_desktop_sync",
                    cloudProjectId = "cp-sample-app",
                ),
            ),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
        val draftId = coordinator.createLocalDraftConversation(
            projectSlug = "sample_app_ai",
            title = "介绍下这个仓库",
        )
        val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == draftId }
        assertNotNull(summary)
        assertTrue(summary.isCloud)
        assertEquals("cp-sample-app", summary.cloudProjectId)
        assertEquals("Antigravity", summary.originHostName)
        assertEquals("feat/support_desktop_sync", summary.branchName)
        coordinator.close()
    }

    @Test
    fun testActiveChatStepSyncEmptyFallbackAndForegroundRecovery() = runTest {
        val cid = "cas-kmp-recovery"
        val host = RemoteHostInstance(
            instanceId = "mac-test",
            hostname = "MacBook-Pro",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "https://127.0.0.1:42100",
            isOnline = true,
        )
        val engine = MockEngine { request ->
            val ct = request.body.contentType?.toString() ?: request.headers[HttpHeaders.ContentType].orEmpty()
            if (ct.contains("application/proto")) {
                respond(
                    content = ByteArray(0),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            } else {
                respond(
                    content = """{"steps":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )

        // 1. Verify CascadeChatDomainStore sets fallback error when remoteSteps is empty and knownStepCount > 0
        val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())
        chatStore.setActiveCascade(cid)
        val steps = chatStore.syncSteps(
            client = client,
            cascadeId = cid,
            knownStepCount = 4,
            isCloud = false,
        )
        assertTrue(steps.isEmpty())
        assertFalse(chatStore.state.value.isLoadingSteps)
        assertEquals("Could not load trajectory steps. Tap retry to reload.", chatStore.state.value.stepLoadErrorText)

        // 2. Verify coordinator onForeground preserves active cascade state and triggers foreground refresh
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "Xcode签名丢失原因分析",
                projectSlug = "venciallee/PocketAntigravity",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                status = CortexStepStatus.DONE,
                stepCount = 4,
                updatedAtEpochMs = 1000L,
                originHostName = "Antigravity",
                isCloud = true,
            )
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.onForeground()
        assertEquals(cid, coordinator.chatStore.state.value.activeCascadeId)
        coordinator.close()
    }

    @Test
    fun testHistoryLoadingFlagTracksStaleCacheBackfillAndClearsOnConversationSwitch() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(projectionStorage = storage)
        val staleId = "cas-stale-history"
        val cachedId = "cas-cached-history"

        // Seed 1 cached step for staleId (server has 3 steps) and 2 steps for cachedId
        store.seedFixtureSteps(
            stepsByCascade = mapOf(
                staleId to listOf(
                    CascadeStep(cascadeId = staleId, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Old prompt"),
                ),
                cachedId to listOf(
                    CascadeStep(cascadeId = cachedId, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Cached prompt"),
                    CascadeStep(cascadeId = cachedId, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE),
                ),
            ),
            questions = emptyList(),
        )
        store.setActiveCascade(staleId)

        var observedLoadingDuringFetch = false
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            if (path.endsWith("/GetCascadeTrajectorySteps")) {
                observedLoadingDuringFetch = store.state.value.isLoadingSteps
                respond(
                    content = """{
                        "steps": [
                            {"stepIndex": 0, "type": "CORTEX_STEP_TYPE_USER_INPUT", "status": "CORTEX_STEP_STATUS_DONE", "userInput": {"userResponse": "Old prompt"}},
                            {"stepIndex": 1, "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "plannerResponse": {"response": "Answer 1"}},
                            {"stepIndex": 2, "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "plannerResponse": {"response": "Answer 2"}}
                        ]
                    }""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond("""{}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "local-1",
                hostname = "MacBook Pro",
                endpointUrl = "https://127.0.0.1:42069",
                channel = RemoteConnectionChannel.DIRECT_HOST,
            ),
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(engine),
        )

        val fetched = store.syncSteps(
            client = client,
            cascadeId = staleId,
            knownStepCount = 3,
            summaryStatus = CortexStepStatus.DONE,
        )
        assertTrue(observedLoadingDuringFetch, "Expected isLoadingSteps=true while backfilling stale cached historical conversation")
        assertEquals(3, fetched.size)
        assertFalse(store.state.value.isLoadingSteps, "isLoadingSteps must reset to false after history sync completes")

        // Switching to another cached conversation always keeps isLoadingSteps = false
        store.setActiveCascade(cachedId)
        assertFalse(store.state.value.isLoadingSteps)
    }

    @Test
    fun testReconcileLiveRunStatusUpdatesSummaryInRealTime() = runTest {
        val syncStore = ConversationSyncStore(
            scope = this,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val cid = "cas-live-status-1"
        syncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "New Conversation",
                hasResolvedTitle = false,
                workspaceUri = "file:///Users/dev/app",
                projectSlug = "app",
                status = CortexStepStatus.DONE,
                stepCount = 1,
                currentStepIndex = 1,
                totalSteps = 1,
                updatedAtEpochMs = 1_740_000_000_000L,
            )
        )

        val step0 = CascadeStep(
            cascadeId = cid,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Speed up chat history loading",
        )
        val step1Running = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.IN_PROGRESS,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Working on it..."),
        )

        // Frame 1: actively streaming
        val running = syncStore.reconcileLiveRunStatus(cid, listOf(step0, step1Running), runStatus = "CASCADE_RUN_STATUS_RUNNING")
        assertTrue(running)
        val midSummary = syncStore.state.value.summaries.first { it.cascadeId == cid }
        assertEquals(CortexStepStatus.IN_PROGRESS, midSummary.status)
        assertEquals(2, midSummary.stepCount)
        assertTrue(midSummary.hasResolvedTitle)
        assertTrue(midSummary.title.contains("Speed up chat history loading"))

        // Frame 2: completed
        val step1Done = step1Running.copy(status = CortexStepStatus.DONE)
        val stillRunning = syncStore.reconcileLiveRunStatus(cid, listOf(step0, step1Done), runStatus = "CASCADE_RUN_STATUS_IDLE")
        assertFalse(stillRunning)
        val finalSummary = syncStore.state.value.summaries.first { it.cascadeId == cid }
        assertEquals(CortexStepStatus.DONE, finalSummary.status)
        assertEquals(2, finalSummary.stepCount)
    }

    @Test
    fun testStartLiveChatStreamAppliesRealTimeStepsAndRunStatus() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-coordinator-stream-1"
            val frame1 = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Live check"}]}}]}}}}""".encodeToByteArray()
            )
            val frame2 = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Instant reply"}}]}}}}""".encodeToByteArray()
            )
            val endFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                "{}".encodeToByteArray(),
                flags = dev.antigravity.shared.protocol.ConnectEnvelopeFlags.END_STREAM,
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/app","displayName":"app"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Live check","stepCount":1,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/app"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> respond(
                        content = frame1 + frame2 + endFrame,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42421",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )

            coordinator.chatStore.setActiveCascade(cid)
            coordinator.startLiveChatStream(cascadeId = cid)

            var observed = emptyList<CascadeStep>()
            for (i in 0 until 40) {
                observed = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
                if (observed.size == 2) break
                kotlinx.coroutines.delay(50L)
            }
            coordinator.stopLiveChatStream()

            assertEquals(2, observed.size, "Expected live chat stream to deliver both steps")
            assertEquals("Instant reply", observed[1].plannerResponse?.response)
            val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cid }
            assertEquals(CortexStepStatus.DONE, summary?.status)
            assertEquals(2, summary?.stepCount)
            coordinator.close()
        }
    }

    @Test
    fun testConnectionStateIsLocalHostOnlinePrefersOnlineDuplicateAndTransient504DoesNotWipeOnlineHosts() = runTest {
        withContext(Dispatchers.Default) {
            val miniUuid = "1111-dom-mini-v2"
            val vencialleeUuid = "2222-dom-venciallee-v2"
            val validKey = "AI" + "zaSyDOMAIN504000000000000000000000000"
            var failListWith504 = false

            // 1. ConnectionState.isLocalHostOnline must prefer reachable duplicate over stale disconnected entry
            val dupState = ConnectionState(
                activeHost = RemoteHostInstance(
                    instanceId = miniUuid,
                    hostname = "mac-mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$miniUuid",
                    isOnline = true,
                ),
                availableRelayInstances = listOf(
                    RelayInstanceInfo(uuid = miniUuid, name = "mac-mini", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo(uuid = "stale-venciallee", name = "Venciallee", status = RelayInstanceStatus.DISCONNECTED),
                    RelayInstanceInfo(uuid = vencialleeUuid, name = "Venciallee", status = RelayInstanceStatus.CONNECTED),
                ),
                hasPairedBackend = true,
                isConnected = true,
                isDeviceNetworkReachable = true,
            )
            assertTrue(dupState.isLocalHostOnline(instanceId = null, hostname = "Venciallee"))
            assertFalse(dupState.isLocalHostOnline(instanceId = "stale-venciallee", hostname = "Venciallee"))

            // 2. Single transient HTTP 504 in ConnectionDomainStore.probeHostReachability must NOT wipe online Cloud Relay hosts
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (failListWith504) {
                            respond(
                                content = "gateway timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[[["$miniUuid",["mac-mini","2.34.0",true],1,[1740000000,0]],["$vencialleeUuid",["Venciallee","2.34.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = ByteString.of(*"""{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$miniUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertTrue(coordinator.connectionState.value.isConnected)
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(miniUuid, "mac-mini"))
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(vencialleeUuid, "Venciallee"))

            failListWith504 = true
            var threw504 = false
            try {
                coordinator.probeHostReachability(allowCrossHostFallback = true, verifyEndToEnd = true)
            } catch (e: AntigravityRpcError.HttpError) {
                threw504 = (e.statusCode == 504)
            }
            assertTrue(threw504, "Expected transient 504 to throw to caller")
            // Online hosts MUST NOT be wiped on strike 1 by ConnectionDomainStore.probeHostReachability
            assertTrue(coordinator.connectionState.value.isConnected)
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(miniUuid, "mac-mini"))
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(vencialleeUuid, "Venciallee"))
            coordinator.close()
        }
    }

    @Test
    fun testIdleUnspecifiedCachedConversationServesZeroRttAfterColdRestart() = runTest {
        val storage = InMemoryProjectionStorage()
        val cid = "cas-idle-cold-restart"
        val cachedSteps = listOf(
            CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Old prompt"),
            CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE),
        )
        storage.saveSteps(cid, cachedSteps)

        var rpcCalls = 0
        val engine = MockEngine {
            rpcCalls += 1
            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "direct-idle-cache",
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:18994",
                isOnline = true,
            ),
            csrfToken = "csrf-ok",
            httpClientOverride = HttpClient(engine),
        )

        // Fresh store simulates cold app restart (empty in-memory markers)
        val chatStore = CascadeChatDomainStore(projectionStorage = storage)
        chatStore.setActiveCascade(cid)
        val result = chatStore.syncSteps(
            client = client,
            cascadeId = cid,
            knownStepCount = 2,
            summaryStatus = CortexStepStatus.UNSPECIFIED,
            summaryUpdatedAtEpochMs = 1_700_000_000_000L,
        )
        assertEquals(2, result.size)
        assertEquals(0, rpcCalls, "Cold-start IDLE (UNSPECIFIED) cached conversation must render in 0 RTT")
        assertFalse(chatStore.state.value.isLoadingSteps)
    }

    @Test
    fun testCancellingSyncStepsAndSwitchingActiveCascadeClearsLoadingSpinner() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val engine = MockEngine {
                delay(2_000)
                respond("""{"steps":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "direct-cancel-spinner",
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:18995",
                    isOnline = true,
                ),
                csrfToken = "csrf-ok",
                httpClientOverride = HttpClient(engine),
            )
            val chatStore = CascadeChatDomainStore(projectionStorage = storage)
            chatStore.setActiveCascade("cas-slow-1")

            val job = async {
                chatStore.syncSteps(client = client, cascadeId = "cas-slow-1", knownStepCount = 4)
            }
            for (i in 0 until 40) {
                if (chatStore.state.value.isLoadingSteps) break
                delay(15)
            }
            assertTrue(chatStore.state.value.isLoadingSteps, "Expected isLoadingSteps=true while slow RPC is in flight")

            job.cancel()
            runCatching { job.await() }
            assertFalse(chatStore.state.value.isLoadingSteps, "Cancelling syncSteps must clear isLoadingSteps to avoid stuck spinner")

            // Switching active cascade while loading must also clear isLoadingSteps
            val job2 = async {
                chatStore.syncSteps(client = client, cascadeId = "cas-slow-1", knownStepCount = 4)
            }
            for (i in 0 until 40) {
                if (chatStore.state.value.isLoadingSteps) break
                delay(15)
            }
            chatStore.setActiveCascade("cas-other-2")
            assertFalse(chatStore.state.value.isLoadingSteps, "Switching activeCascadeId must immediately reset isLoadingSteps")
            job2.cancel()
        }
    }

    @Test
    fun testForegroundSyncPreemptsCompetingBackgroundPreload() = runTest {
        withContext(Dispatchers.Default) {
            val bgId = "cas-bg-slow"
            val fgId = "cas-fg-target"
            val bgStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
            var bgWasCancelled = false
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                val bodyText = bodyBytes.decodeToString()
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        if (bodyText.contains(bgId)) {
                            bgStarted.complete(Unit)
                            try {
                                delay(5_000)
                                respond("""{"steps":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                bgWasCancelled = true
                                throw e
                            }
                        } else {
                            respond(
                                content = """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Foreground loaded"}}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = true,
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18996",
                csrfToken = "csrf-ok",
                hostName = "Test Mac",
                startSummaryStream = false,
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = bgId,
                    title = "Background heavy chat",
                    projectSlug = "repo",
                    workspaceUri = "file:///repo",
                    status = CortexStepStatus.DONE,
                    stepCount = 20,
                    originInstanceUuid = "direct-127.0.0.1",
                ),
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = fgId,
                    title = "Foreground target chat",
                    projectSlug = "repo",
                    workspaceUri = "file:///repo",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    originInstanceUuid = "direct-127.0.0.1",
                ),
            )

            coordinator.scheduleConversationPreload(priorityCascadeIds = listOf(bgId))
            kotlinx.coroutines.withTimeout(3_000) { bgStarted.await() }

            val fgSteps = coordinator.syncSteps(cascadeId = fgId, knownStepCount = 1)
            assertEquals(1, fgSteps.size)
            assertEquals("Foreground loaded", fgSteps.first().userInput)
            for (i in 0 until 20) {
                if (bgWasCancelled) break
                delay(15)
            }
            assertTrue(bgWasCancelled, "Opening a foreground conversation must immediately preempt competing in-flight background preloads")
            coordinator.close()
        }
    }

    @Test
    fun testSyncStepsWithNullClientPreservesConnectingStateAndSurfacesOfflineErrorWhenDisconnected() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val cloudId = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing"
            val macHost = RemoteHostInstance(
                instanceId = "uuid-offline-mac",
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/uuid-offline-mac",
                isOnline = false,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = cloudId,
                        title = "Xcode签名丢失原因分析",
                        projectSlug = "venciallee/PocketAntigravity",
                        workspaceUri = "cloud://venciallee/PocketAntigravity",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 6,
                        currentStepIndex = 6,
                        totalSteps = 6,
                        updatedAtEpochMs = 1_740_000_000_000L,
                        isCloud = true,
                        originHostName = "Antigravity",
                        hasResolvedTitle = true,
                    )
                ),
            )
            // Paired & offline (`activeClient() == null`, `isConnecting == false`) -> must throw 503 & set stepLoadErrorText
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Offline · MacBook Pro",
            )
            coordinator.connectionStore.markInstanceOffline(
                instanceUuid = macHost.instanceId,
                errorMessage = "MacBook Pro is offline",
            )
            var thrown: Throwable? = null
            try {
                coordinator.syncSteps(cascadeId = cloudId, knownStepCount = 6, isCloud = true)
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull(thrown, "Syncing uncached existing Cloud conversation with null client while offline must throw 503 instead of returning silent empty")
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertNotNull(coordinator.chatState.value.stepLoadErrorText)
            assertTrue(
                coordinator.chatState.value.stepLoadErrorText.orEmpty().contains("offline", ignoreCase = true),
                "Expected clear offline message, got: ${coordinator.chatState.value.stepLoadErrorText}",
            )
            coordinator.close()
        }
    }

    @Test
    fun testNewlyCreatedCloudSummarySurvivesBackgroundSyncLagAndPreservesFailedSendErrorAcrossSyncSteps() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyCLOUDSENDGUARD0000000000000000000"
            val hostUuid = "inst-cloud-send-guard"
            val realCloudCid = "v1/default/jetski_remote_agents_3p_devbox/new-cloud-chat-99"

            fun pbTag(field: Int, wire: Int): ByteArray =
                dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbStr(field: Int, value: String): ByteArray {
                val raw = value.encodeToByteArray()
                return pbTag(field, 2) + dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(raw.size.toULong()) + raw
            }
            fun pbVarint(field: Int, value: Long): ByteArray =
                pbTag(field, 0) + dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(value.toULong())

            val rejectedMediaStatus = pbVarint(1, 3L) + pbStr(2, "media payload rejected")

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "StartCascade" -> respond(
                                content = pbStr(1, realCloudCid),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                            "SendUserCascadeMessage" -> respond(
                                content = rejectedMediaStatus,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                            else -> respond(
                                // ListConversations / ListProjects / GetConversation: realCloudCid not indexed yet
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = ByteString.of(*"""{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )

            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                projectSlug = "venciallee/PocketAntigravity",
                title = "顶部的刘海是53/53是什么",
                isCloud = true,
                cloudProjectId = "proj-pocket-cloud-1",
            )
            // Initial turn creates `realCloudCid` via 1-hop Direct OnePlatform StartCascade
            val initialOutcome = coordinator.sendMessage(
                cascadeId = draftId,
                message = "顶部的刘海是53/53是什么",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                isCloud = true,
                cloudProjectId = "proj-pocket-cloud-1",
                isOptimisticDraft = true,
            )
            assertEquals(realCloudCid, initialOutcome.resolvedCascadeId)
            assertTrue(initialOutcome.dispatchedLive)

            // Follow-up turn on `realCloudCid` fails on Direct OnePlatform `SendUserCascadeMessage` (without Desktop Relay fallback)
            val outcome = coordinator.sendMessage(
                cascadeId = realCloudCid,
                message = "继续看截图",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                isCloud = true,
                cloudProjectId = "proj-pocket-cloud-1",
                isOptimisticDraft = false,
            )

            assertEquals(realCloudCid, outcome.resolvedCascadeId)
            assertFalse(outcome.dispatchedLive)
            assertFalse(outcome.queuedInOutbox)
            assertNotNull(coordinator.chatState.value.stepLoadErrorText, "Failed send must surface an error banner")
            assertNotNull(coordinator.chatState.value.lastFailedSendByCascadeId[realCloudCid])

            // 1. Background summary refresh that omits realCloudCid MUST NOT drop the newly created Cloud summary!
            coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
            val preserved = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == realCloudCid }
            assertNotNull(preserved, "Newly migrated Cloud summary must survive background summary refresh lag")
            assertEquals("顶部的刘海是53/53是什么", preserved.title)
            assertTrue(preserved.isCloud)

            // 2. Subsequent syncSteps triggered on activeCascadeId migration MUST NOT wipe stepLoadErrorText!
            runCatching {
                coordinator.syncSteps(cascadeId = realCloudCid, knownStepCount = 0, isCloud = true)
            }
            assertNotNull(
                coordinator.chatState.value.stepLoadErrorText,
                "syncSteps must NOT wipe an active failed-send error banner when remote steps did not advance",
            )
            assertTrue(coordinator.isSummaryCloudRuntime(realCloudCid, null), "Known Cloud cascade ID must remain Cloud even without summary")
            coordinator.close()
        }
    }

    @Test
    fun testOutboxReplayMaterializesOptimisticCloudDraftWithPhotoAttachments() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyOUTBOXPHOTO0000000000000000000000"
            val hostUuid = "inst-outbox-photo-host"
            val createdCloudCid = "v1/default/jetski_remote_agents_3p_devbox/replayed-photo-1"
            var directStartBytes: ByteArray? = null
            var proxySendHits = 0

            fun pbTag(field: Int, wire: Int): ByteArray =
                dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbStr(field: Int, value: String): ByteArray {
                val raw = value.encodeToByteArray()
                return pbTag(field, 2) + dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(raw.size.toULong()) + raw
            }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = runCatching { request.body.toByteArray() }.getOrDefault(ByteArray(0))
                val bodyText = bodyBytes.decodeToString()
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val rpc = path.substringAfterLast('/')
                        if (rpc == "StartCascade") {
                            directStartBytes = bodyBytes
                            respond(
                                content = pbStr(1, createdCloudCid),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                            )
                        } else {
                            respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        if (bodyText.contains("StartCascade") || bodyText.contains("SendUserCascadeMessage")) {
                            proxySendHits += 1
                        }
                        val b64 = ByteString.of(*"""{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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

            // 1. User sends a Cloud draft with photo BEFORE connection completes (`activeClient() == null`)
            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                projectSlug = "venciallee/PocketAntigravity",
                title = "Inspect photo",
                isCloud = true,
                cloudProjectId = "proj-pocket-cloud-1",
            )
            val photo = dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "photo-queued-1",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-1.jpg",
                targetUri = "attachment://photo/1/photo-1.jpg",
                mimeType = "image/jpeg",
                inlinePayload = "iVBORw0KGgo=",
            )
            val queuedOutcome = coordinator.sendMessage(
                cascadeId = draftId,
                message = "Inspect photo",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                attachments = listOf(photo),
                isCloud = true,
                cloudProjectId = "proj-pocket-cloud-1",
                isOptimisticDraft = true,
            )
            assertTrue(queuedOutcome.queuedInOutbox)
            assertFalse(coordinator.isCascadeActivelyStreaming(draftId), "Queued outbox message must not report active streaming")
            assertEquals(1, storage.loadPendingOutbox().size)

            // 2. Connect & replay outbox -> MUST dispatch atomic 1-hop Direct OnePlatform StartCascade with cloudProjectId + photo bytes!
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            for (i in 0 until 80) {
                if (directStartBytes != null &&
                    storage.loadPendingOutbox().isEmpty() &&
                    coordinator.isCascadeActivelyStreaming(createdCloudCid)
                ) {
                    break
                }
                delay(25L)
            }
            if (directStartBytes == null) {
                coordinator.replayPendingOutbox()
            }

            val capturedStart = directStartBytes
            assertNotNull(capturedStart, "Outbox replay on optimistic Cloud draft must call 1-hop Direct OnePlatform StartCascade")
            val capturedAscii = capturedStart.decodeToString()
            assertTrue(capturedAscii.contains("proj-pocket-cloud-1"), "Direct StartCascade must preserve cloudProjectId")
            assertTrue(capturedAscii.contains("image/jpeg"), "Direct StartCascade must preserve inline photo mimeType")
            val rawPngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            assertTrue(
                capturedStart.indices.any { idx ->
                    idx + rawPngHeader.size <= capturedStart.size &&
                        rawPngHeader.indices.all { k -> capturedStart[idx + k] == rawPngHeader[k] }
                },
                "Direct StartCascade must embed decoded binary photo bytes across outbox replay",
            )
            assertEquals(0, proxySendHits, "Cloud outbox replay must NOT fall back to Desktop ProxyCommand")
            assertEquals(0, storage.loadPendingOutbox().size)
            assertNotNull(
                coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == createdCloudCid },
                "Migrated summary must remain visible after outbox replay",
            )
            assertTrue(coordinator.isCascadeActivelyStreaming(createdCloudCid))
            coordinator.close()
        }
    }

    @Test
    fun testRefreshAvailableRelayHostsPreservesOnlineHostOnTransientTimeout() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyCOORDREFRESH50300000000000000000"
            val darkRayUuid = "33333333-coord-dark-ray-v2"
            val offlineMiniUuid = "44444444-coord-offline-mini-v2"
            var failProxyWith504 = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$offlineMiniUuid",["devstation-mac-mini","2.36.0-2",true],2,[1740000000,0]],["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0-2",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        if (failProxyWith504) {
                            respond(
                                content = "gateway timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val b64 = ByteString.of(*"""{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray()).base64()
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

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$offlineMiniUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertTrue(coordinator.connectionState.value.isConnected)
            assertEquals(darkRayUuid, coordinator.connectionState.value.activeHost?.instanceId)

            // Transient ProxyCommand 504 on Settings refresh must NOT flip dark-ray offline or show a fake 503 banner
            failProxyWith504 = true
            coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            assertTrue(coordinator.connectionState.value.isConnected)
            assertEquals(darkRayUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertNull(coordinator.connectionState.value.errorText)

            coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
            assertTrue(coordinator.connectionState.value.isConnected)
            assertEquals(darkRayUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"))
            assertNull(coordinator.connectionState.value.errorText)
            coordinator.close()
        }
    }

    @Test
    fun testLiveChatWatchdogRecoversDesktopErrorWhenStreamStallsAndSupportsRetry() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "348ad168-272c-4af9-9691-f5b2e84832fb"
            var serverHasErrorStep = false
            var streamOpenCount = 0
            val sentMessages = mutableListOf<String>()

            val initialFrame = ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":1,"indices":[0],"steps":[{"stepIndex":0,"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"消息队列机制还需要优化吗，要怎么优化"}}]}}}}""".encodeToByteArray()
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val contentType = request.headers["Content-Type"] ?: request.body.contentType?.toString().orEmpty()
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample_app_ai"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Sample Tag 链路分析与队列机制","stepCount":1,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample_app_ai"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        streamOpenCount += 1
                        // Simulate a stalled stream (e.g. post-restart or buffered proxy) that emits Frame 1
                        // and then sits open without delivering the subsequent ERROR_MESSAGE step.
                        val stalledChannel = ByteChannel(autoFlush = true)
                        stalledChannel.writeFully(initialFrame)
                        respond(
                            content = stalledChannel,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        if (contentType.contains("application/proto")) {
                            respond("Unsupported media type", HttpStatusCode.UnsupportedMediaType)
                        } else if (serverHasErrorStep) {
                            respond(
                                content = """{"steps":[
                                    {"stepIndex":0,"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"消息队列机制还需要优化吗，要怎么优化"}},
                                    {"stepIndex":1,"type":"CORTEX_STEP_TYPE_SYSTEM_MESSAGE","status":"CORTEX_STEP_STATUS_DONE","systemMessage":{"content":"[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart."}},
                                    {"stepIndex":2,"type":"CORTEX_STEP_TYPE_ERROR_MESSAGE","status":"CORTEX_STEP_STATUS_DONE","errorMessage":{"error":{"userErrorMessage":"Agent execution terminated due to error.","fullError":"HTTP 400 Bad Request: User location is not supported for the API use.","errorCode":"400"}}}
                                ]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """{"steps":[{"stepIndex":0,"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"消息队列机制还需要优化吗，要怎么优化"}}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        val bodyText = (request.body as? io.ktor.http.content.TextContent)?.text
                            ?: (request.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString()
                            ?: ""
                        sentMessages.add(bodyText)
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
            coordinator.liveStreamActiveStallPollMsOverride = 60L
            coordinator.liveStreamInitialFrameTimeoutMsOverride = 300L

            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42429",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )

            coordinator.chatStore.setActiveCascade(cid)
            coordinator.startLiveChatStream(cascadeId = cid)

            // Wait for initial frame, then simulate Desktop writing SYSTEM_MESSAGE + ERROR_MESSAGE
            for (i in 0 until 20) {
                if ((coordinator.chatState.value.stepsByCascadeId[cid]?.size ?: 0) >= 1) break
                delay(25L)
            }
            assertTrue(coordinator.isCascadeActivelyStreaming(cid), "Chat should be streaming right after user turn")

            serverHasErrorStep = true

            // Watchdog must detect the stalled stream, pull step 1+2 via tail catch-up, clear streaming, and mark summary ERROR
            var observedSteps = emptyList<CascadeStep>()
            for (i in 0 until 60) {
                observedSteps = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
                val summaryStatus = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cid }?.status
                if (observedSteps.any { it.isErrorMessageStep } &&
                    !coordinator.isCascadeActivelyStreaming(cid) &&
                    summaryStatus == CortexStepStatus.ERROR
                ) {
                    break
                }
                delay(40L)
            }

            assertEquals(3, observedSteps.size, "Watchdog must pull SYSTEM_MESSAGE + ERROR_MESSAGE when live stream stalls")
            assertEquals(CortexStepType.EPHEMERAL_MESSAGE, observedSteps[1].type, "SYSTEM_MESSAGE must decode as hidden EPHEMERAL_MESSAGE")
            assertFalse(observedSteps[1].hasRenderableChatContent, "SYSTEM_MESSAGE must stay hidden from transcript")
            assertTrue(observedSteps[2].isErrorMessageStep)
            assertEquals("400", observedSteps[2].errorMessage?.errorCode)
            assertFalse(
                coordinator.isCascadeActivelyStreaming(cid),
                "Streaming indicator must stop immediately once ERROR_MESSAGE arrives",
            )
            val summaryAfterErr = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cid }
            assertEquals(CortexStepStatus.ERROR, summaryAfterErr?.status)

            // Tapping Retry on the error turn re-sends the failed user prompt and restarts the live stream cleanly
            val streamCountBeforeRetry = streamOpenCount
            coordinator.chatStore.setDraftInputText("unsent draft note")
            val retryOutcome = coordinator.retryErrorTurn(cascadeId = cid, errorStepIndex = 2)
            assertTrue(retryOutcome.dispatchedLive)
            assertEquals("unsent draft note", coordinator.chatState.value.draftInputText, "Retry must preserve composer draft")
            assertTrue(
                sentMessages.lastOrNull().orEmpty().contains("消息队列机制还需要优化吗，要怎么优化"),
                "Retry must re-send the failed user prompt: ${sentMessages.lastOrNull()}",
            )
            for (i in 0 until 20) {
                if (streamOpenCount > streamCountBeforeRetry) break
                delay(25L)
            }
            assertTrue(
                streamOpenCount > streamCountBeforeRetry,
                "Live sendMessage/retryErrorTurn must force-restart any pre-existing live stream socket",
            )

            coordinator.stopLiveChatStream()
            coordinator.close()
        }
    }

    @Test
    fun testWorkspaceAutomationUpdateAndAtomicDirectCloudSendOfflineMacMini() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            val trigId = "trg-domain-cloud-1"
            val trigProto = pbStr(1, trigId) +
                pbVarint(3, 1L) +
                pbStr(4, "Cloud Triage") +
                pbStr(5, "Check PRs") +
                pbStr(11, "cron") +
                pbStr(13, "Daily at 09:00")
            val createdCid = "v1/default/jetski_remote_agents_3p_devbox/atomic-domain-01"
            val recordMutex = Mutex()
            val directMethods = mutableListOf<String>()
            var relayCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val rpc = path.substringAfterLast('/')
                        recordMutex.withLock { directMethods.add(rpc) }
                        when (rpc) {
                            "ListTriggers" -> respond(pbLen(1, trigProto), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "UpdateTrigger" -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "EnsureEnvironment" -> respond(pbLen(1, pbLen(3, pbStr(1, "vm-domain-1")) + pbVarint(4, 2L)), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "StartCascade" -> respond(pbStr(1, createdCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        recordMutex.withLock { relayCalls += 1 }
                        respond("Mac mini offline", HttpStatusCode.ServiceUnavailable)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )

            // 1. WorkspaceAndAutomationStore refreshAutomations + updateAutomation hit ListTriggers & UpdateTrigger directly
            val workspaceStore = WorkspaceAndAutomationStore()
            val refreshed = workspaceStore.refreshAutomations(client = client, silent = false)
            assertEquals(1, refreshed.size)
            assertEquals(trigId, refreshed.first().id)
            assertEquals("cloud:aicode", refreshed.first().originInstanceUuid)

            workspaceStore.updateAutomation(
                client = client,
                automationId = trigId,
                title = "Updated Cloud Triage",
                prompt = "Inspect critical PRs",
                projectSlug = "Antigravity Cloud",
                section = AutomationSectionKind.PAUSED,
                repeatsLabel = "Daily",
                timeLabel = "09:00",
                modelLabel = "Flash",
            )
            val afterUpdateMethods = recordMutex.withLock { directMethods.toList() }
            assertTrue("ListTriggers" in afterUpdateMethods)
            assertTrue("UpdateTrigger" in afterUpdateMethods)

            // 2. CascadeChatDomainStore sends new Cloud chat atomically in 1 RTT (EnsureEnvironment + StartCascade, 0 SendUserCascadeMessage)
            val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())
            val outcome = chatStore.sendMessage(
                client = client,
                cascadeId = "cas-draft-atomic-1",
                message = "Audit cloud latency",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                isCloud = true,
                cloudProjectId = "proj-cloud-1",
                isOptimisticDraft = true,
            )
            assertTrue(outcome.dispatchedLive)
            assertEquals(createdCid, outcome.resolvedCascadeId)
            val allMethods = recordMutex.withLock { directMethods.toList() }
            assertTrue("EnsureEnvironment" in allMethods)
            assertTrue("StartCascade" in allMethods)
            assertFalse("SendUserCascadeMessage" in allMethods, "Atomic StartCascade must deliver initial prompt without a second SendUserCascadeMessage RTT")
            assertEquals(0, recordMutex.withLock { relayCalls })
        }
    }

    @Test
    fun testCloudScopeAndSummariesStayOnlineWhenAllPairedDesktopMacsAreOffline() = runTest {
        withContext(Dispatchers.Default) {
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
                    ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                    payload

            fun pbVarint(field: Int, value: Long): ByteArray =
                ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) +
                    ProtobufStepCodec.encodeVarint(value.toULong())

            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())

            val cloudProjId = "proj-domain-online-1"
            val hexPage1Id = "5b6ff006d7c7b62eed25f8029806aa01"
            val hexPage2Id = "5b6ff006d7c7b62eed25f8029806aa02"
            val projectProto = pbStr(1, cloudProjId) + pbStr(2, "PocketAntigravity")
            val conv1 = pbStr(1, "Cloud Chat Page 1") +
                pbVarint(2, 8L) +
                pbLen(3, pbVarint(1, 1_740_002_000L)) +
                pbStr(4, hexPage1Id) +
                pbVarint(5, 1L) +
                pbLen(15, pbStr(1, "Cloud Chat Page 1") + pbStr(23, cloudProjId))
            val conv2 = pbStr(1, "Cloud Chat Page 2") +
                pbVarint(2, 4L) +
                pbLen(3, pbVarint(1, 1_740_001_500L)) +
                pbStr(4, hexPage2Id) +
                pbVarint(5, 1L) +
                pbLen(15, pbStr(1, "Cloud Chat Page 2") + pbStr(23, cloudProjId))

            val listCallsMutex = Mutex()
            var listCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        when (path.substringAfterLast('/')) {
                            "ListProjects" -> respond(pbLen(1, projectProto), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            "ListConversations" -> {
                                val callNo = listCallsMutex.withLock {
                                    listCalls += 1
                                    listCalls
                                }
                                val payload = if (bytes.decodeToString().contains("page-2") || callNo >= 2) {
                                    pbLen(1, conv2)
                                } else {
                                    pbLen(1, conv1) + pbStr(2, "page-2")
                                }
                                respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> {
                        val offlineJspb = """[[["offline-mac-1",["Mac Mini","2.34.0",true],2,[1740000000,0]]],3]"""
                        respond(offlineJspb, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    else -> respond("Mac offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val storage = InMemoryProjectionStorage()
            storage.saveHostShards(
                listOf(
                    HostProjectionShard(
                        hostKey = "host:offline-mac-1",
                        instanceId = "offline-mac-1",
                        hostname = "Mac Mini",
                        summaries = listOf(
                            CascadeSummary(
                                cascadeId = "local-mac-chat-1",
                                title = "Offline Mac Work",
                                projectSlug = "mac-repo",
                                workspaceUri = "file:///Users/dev/mac-repo",
                                status = CortexStepStatus.DONE,
                                stepCount = 6,
                                isCloud = false,
                                originInstanceUuid = "offline-mac-1",
                                originHostName = "Mac Mini",
                            )
                        ),
                        projects = emptyList(),
                    )
                )
            )

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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
            coordinator.conversationSyncStore.hydrateFromCache()

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/offline-mac-1",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = "offline-mac-1",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                hostName = "Mac Mini",
                startSummaryStream = false,
            )

            // Wait briefly for post-handshake Page 2 background backfill
            for (i in 0 until 30) {
                if (coordinator.syncState.value.summaries.any { it.cascadeId == hexPage2Id }) break
                delay(25L)
            }

            // 1. AntigravityCloud scope and Cloud summaries MUST report Online even though all Desktop Macs are DISCONNECTED
            assertTrue(
                coordinator.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud),
                "AntigravityCloud scope must stay Online on CLOUD_RELAY when all paired Desktop Macs are offline",
            )
            assertFalse(
                coordinator.isLocalHostOnline("offline-mac-1", "Mac Mini"),
                "Offline Desktop Mac must still accurately report Offline",
            )

            val cloudSummary1 = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == hexPage1Id }
            val cloudSummary2 = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == hexPage2Id }
            val localSummary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == "local-mac-chat-1" }
            assertNotNull(cloudSummary1)
            assertNotNull(cloudSummary2, "Background Page 2 Cloud conversation backfill must merge automatically")
            assertNotNull(localSummary)
            assertTrue(coordinator.isHostOnlineForSummary(cloudSummary1))
            assertTrue(coordinator.isHostOnlineForSummary(cloudSummary2))
            assertFalse(coordinator.isHostOnlineForSummary(localSummary))
        }
    }

    @Test
    fun testLiveCookieProviderMergesRotatesSurvivesColdWebKitAndTriggersReauthWhenMissing() = runTest {
        withContext(Dispatchers.Default) {
            val secretStore = dev.antigravity.shared.platform.InMemorySecretStore()
            val validKey = "AI" + "zaSyLIVECOOKIEKEY00000000000000000000"
            val instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
            var currentJarCookie: String? = "SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=jar_sidcc_v1; _ga=drop_me"
            var silentRenewalResult: dev.antigravity.shared.platform.SilentCookieRenewalResult? = null
            var silentRenewalCalls = 0
            var clearCookiesCallCount = 0

            val fakeJar = object : dev.antigravity.shared.platform.LiveCookieProvider {
                override suspend fun readCookieHeader(targetOrigin: String): String? = currentJarCookie
                override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {
                    currentJarCookie = dev.antigravity.shared.protocol.SapisidHashGenerator.applySetCookieHeaders(
                        currentCookieHeader = currentJarCookie.orEmpty(),
                        setCookieHeaders = setCookieHeaders,
                    )
                }
                override suspend fun renewSessionSilently(
                    originUrl: String,
                    reason: String,
                ): dev.antigravity.shared.platform.SilentCookieRenewalResult? {
                    silentRenewalCalls += 1
                    val res = silentRenewalResult
                    if (res != null && !res.requiresInteractiveSignIn && !res.cookieHeader.isNullOrBlank()) {
                        currentJarCookie = res.cookieHeader
                    }
                    return res
                }
                override suspend fun clearCookies() {
                    clearCookiesCallCount += 1
                    currentJarCookie = null
                }
            }

            val observedCookieHeaders = mutableListOf<String>()
            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        observedCookieHeaders.add(request.headers["Cookie"].orEmpty())
                        respond(
                            content = """[[["$instanceUuid",["Mac Studio","2.33.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf("application/json+protobuf"),
                                HttpHeaders.SetCookie to listOf("SIDCC=jar_sidcc_v2; Path=/; Domain=.google.com; Secure"),
                            ),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = """{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray().let {
                            okio.ByteString.of(*it).base64()
                        }
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val store = ConnectionDomainStore(
                secretStore = secretStore,
                networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
                powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
                preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                liveCookieProvider = fakeJar,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(mockEngine),
                        onSetCookieReceived = { origin, setCookies ->
                            fakeJar.applySetCookieHeaders(origin, setCookies)
                        },
                    )
                },
            )

            // 1. Pairing reads from LiveCookieProvider, strips _ga analytics & csrfToken, keeps browser Cookie Jar
            //    as the single persisted source of truth (`sessionCookie == null` in SecretStore), and applies Set-Cookie rotation.
            store.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$instanceUuid",
                sessionCookie = "",
                relayApiKey = validKey,
                hostName = "Mac Studio",
            )
            val savedAfterPair = secretStore.loadCredentials()
            assertNotNull(savedAfterPair)
            assertEquals(null, savedAfterPair.sessionCookie, "Cloud Relay must never duplicate sessionCookie into Keychain/Keystore")
            assertEquals(null, savedAfterPair.csrfToken)
            assertEquals(validKey, savedAfterPair.relayApiKey)
            assertEquals("SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=jar_sidcc_v2", currentJarCookie)
            assertFalse(store.state.value.requiresCloudSignIn)

            // 2. Live Cookie Jar ALWAYS overrides any legacy Keychain cookie and immediately scrubs it from SecretStore
            secretStore.saveCredentials(
                savedAfterPair.copy(
                    csrfToken = "stale-csrf",
                    sessionCookie = "SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=older_sidcc; _gid=drop_me",
                ),
            )
            store.restoreSavedSession()
            assertEquals(
                "SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=jar_sidcc_v2",
                observedCookieHeaders.last(),
                "Live Cookie Jar must override older legacy Keychain cookie values on restore",
            )
            assertEquals(
                null,
                secretStore.loadCredentials()?.sessionCookie,
                "Legacy sessionCookie in SecretStore must be scrubbed on restore",
            )

            // 3. Cold-launch empty live jar invokes headless browser silent renewal seamlessly without reauth prompt!
            currentJarCookie = null
            silentRenewalResult = dev.antigravity.shared.platform.SilentCookieRenewalResult(
                cookieHeader = "SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=jar_headless_renewed",
                requiresInteractiveSignIn = false,
            )
            store.restoreSavedSession()
            assertEquals(1, silentRenewalCalls)
            assertEquals(
                "SAPISID=jar_sapisid_v1; SID=jar_sid_v1; SIDCC=jar_headless_renewed",
                observedCookieHeaders.last(),
                "Empty live Cookie Jar must recover seamlessly via headless silent renewal",
            )
            assertTrue(store.state.value.isConnected)
            assertFalse(store.state.value.requiresCloudSignIn)
            assertEquals(null, secretStore.loadCredentials()?.sessionCookie)

            // 4. When both live Cookie Jar and headless renewal require interactive sign-in, requiresCloudSignIn=true
            //    and local host reachability immediately reports offline (no green dot + expired banner mismatch!)
            currentJarCookie = null
            silentRenewalResult = dev.antigravity.shared.platform.SilentCookieRenewalResult(
                requiresInteractiveSignIn = true,
                failureReason = "interactive-signin-required",
            )
            var threwUnauthorized = false
            try {
                store.restoreSavedSession()
            } catch (_: dev.antigravity.shared.protocol.AntigravityRpcError.Unauthorized) {
                threwUnauthorized = true
            }
            assertTrue(threwUnauthorized)
            assertTrue(store.state.value.requiresCloudSignIn)
            assertFalse(store.state.value.isConnecting)
            assertFalse(store.state.value.hasAnyOnlineLocalHost)
            assertFalse(store.state.value.isLocalHostOnline(instanceUuid, "Mac Studio"))

            // 5. Disconnect clears both SecretStore credentials and LiveCookieProvider browser cookies
            currentJarCookie = "SAPISID=to_clear; SID=to_clear"
            store.disconnectAndClearCredentials()
            assertEquals(null, secretStore.loadCredentials())
            assertEquals(1, clearCookiesCallCount)
            assertEquals(null, currentJarCookie)
            assertFalse(store.state.value.requiresCloudSignIn)
        }
    }

    @Test
    fun testNewLocalDraftNeverTriggersOrSticksLoadingStepsAcrossSyncAndForeground() = runTest {
        withContext(Dispatchers.Default) {
            val rpcCallPaths = mutableListOf<String>()
            val engine = MockEngine { request ->
                rpcCallPaths += request.url.encodedPath
                respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
            val macHost = EsddVerificationFixtures.macHost
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 18ms",
            )
            coordinator.isVerificationMode = false

            // 1. Simulate a historical conversation currently loading steps
            val histId = "hist-slow-loading-1"
            coordinator.chatStore.setActiveCascade(histId, markLoadingIfEmpty = true)
            assertTrue(coordinator.chatState.value.isLoadingSteps)
            assertFalse(coordinator.isUnsentLocalNewConversation(histId))

            // 2. Creating a new local draft immediately clears isLoadingSteps
            val draftId = coordinator.createLocalDraftConversation(
                projectSlug = "cloud:venciallee/PocketAntigravity",
                isCloud = true,
            )
            assertTrue(coordinator.isUnsentLocalNewConversation(draftId))
            assertFalse(
                coordinator.chatState.value.isLoadingSteps,
                "Creating a new local draft must clear any previous conversation's isLoadingSteps",
            )

            // 3. Explicit setLoadingSteps / setActiveCascade(markLoadingIfEmpty=true) / syncSteps / forceSyncSteps must never turn loading back on
            coordinator.chatStore.setLoadingSteps(draftId, true)
            assertFalse(coordinator.chatState.value.isLoadingSteps)

            coordinator.chatStore.setActiveCascade(draftId, markLoadingIfEmpty = true)
            assertFalse(coordinator.chatState.value.isLoadingSteps)

            val synced = coordinator.syncSteps(draftId, knownStepCount = 0, isCloud = true)
            assertTrue(synced.isEmpty())
            assertFalse(coordinator.chatState.value.isLoadingSteps)

            val forced = coordinator.forceSyncSteps(draftId, knownStepCount = 0, isCloud = true)
            assertTrue(forced.isEmpty())
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertTrue(
                rpcCallPaths.isEmpty(),
                "Syncing an unsent local draft must not issue any network RPCs, got: $rpcCallPaths",
            )

            // 4. Unhydrated historical server conversation (stepCount=0, needsTitleHydration=true) is NOT treated as an unsent local draft
            val unhydratedCloudId = "v1/default/jetski_remote_agents_3p_devbox/unhydrated-hist-1"
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = unhydratedCloudId,
                    title = "New Conversation",
                    projectSlug = "cloud:venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    status = CortexStepStatus.DONE,
                    stepCount = 0,
                    isCloud = true,
                    hasResolvedTitle = false,
                ),
            )
            assertFalse(coordinator.isUnsentLocalNewConversation(unhydratedCloudId))
            coordinator.close()
        }
    }

    @Test
    fun testInFlightForegroundSyncTrackingAndLiveTimestampPreservation() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(projectionStorage = storage)
            val cid = "cas-inflight-1"
            chatStore.setActiveCascade(cid, markLoadingIfEmpty = true)

            // 1. Seed a step with a real server timestamp, then apply a live update with 0L timestamp:
            // applyLiveSteps must preserve the valid timestamp so equality avoids redundant state writes.
            val existingStep = CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = 1_740_000_000_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Done."),
            )
            chatStore.applyLiveSteps(cid, listOf(existingStep))
            val streamEchoNoTs = existingStep.copy(createdAtEpochMs = 0L)
            chatStore.applyLiveSteps(cid, listOf(streamEchoNoTs))
            val stored = chatStore.state.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(1, stored.size)
            assertEquals(
                1_740_000_000_000L,
                stored[0].createdAtEpochMs,
                "applyLiveSteps must preserve existing valid timestamp when a live frame omits createdAtEpochMs",
            )

            // 2. EvidenceGroup duration calculation must guard against 0L timestamps.
            val group = dev.antigravity.shared.model.CascadeDisplayItem.EvidenceGroup(
                id = "g-1",
                steps = listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        createdAtEpochMs = 0L,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(fileUri = "file:///a.kt"),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 2,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        createdAtEpochMs = 1_740_000_005_000L,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(fileUri = "file:///b.kt"),
                    ),
                ),
            )
            assertEquals(1, group.resolveWorkedDurationSeconds(), "Mixed 0L and epoch timestamps must not yield multi-year durations")

            // 3. syncSteps must add cid to inFlightForegroundSyncCascadeIds while executing and clear it on completion.
            val releaseGate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val startedGate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val engine = MockEngine {
                startedGate.complete(Unit)
                releaseGate.await()
                respond(
                    content = """{"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Synced"}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "h-sync",
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42100",
                    isOnline = true,
                ),
                csrfToken = "csrf-1",
                httpClientOverride = HttpClient(engine),
            )
            val syncCid = "cas-inflight-2"
            chatStore.setActiveCascade(syncCid, markLoadingIfEmpty = true)
            val job = async {
                chatStore.syncSteps(client = client, cascadeId = syncCid, knownStepCount = 1)
            }
            startedGate.await()
            assertTrue(
                syncCid in chatStore.state.value.inFlightForegroundSyncCascadeIds,
                "inFlightForegroundSyncCascadeIds must contain cascadeId while syncSteps is executing",
            )
            releaseGate.complete(Unit)
            job.await()
            assertFalse(
                syncCid in chatStore.state.value.inFlightForegroundSyncCascadeIds,
                "inFlightForegroundSyncCascadeIds must clear cascadeId once syncSteps finishes",
            )
        }
    }

    @Test
    fun testHistoryPrefixPreservedOnPartialTailSliceAndCloudZeroStepCountCacheReuse() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "v1/default/jetski_remote_agents_3p_devbox/cloud-cache-test"
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(projectionStorage = storage)
            val initialHistory = listOf(
                CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "First question"),
                CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "First answer")),
                CascadeStep(cascadeId = cid, stepIndex = 2, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Follow-up"),
            )
            storage.saveSteps(cid, initialHistory)
            chatStore.setActiveCascade(cid)
            chatStore.loadCachedSteps(cid)
            assertEquals(3, chatStore.state.value.stepsByCascadeId[cid]?.size)

            // 1. Receiving a tail-only partial slice (starting at stepIndex = 2) MUST preserve cached steps 0..1
            val tailSlice = listOf(
                CascadeStep(cascadeId = cid, stepIndex = 2, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Follow-up"),
                CascadeStep(cascadeId = cid, stepIndex = 3, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Follow-up answer")),
            )
            chatStore.applyLiveSteps(cascadeId = cid, steps = tailSlice)
            val merged = chatStore.state.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(listOf(0, 1, 2, 3), merged.map { it.stepIndex })
            assertEquals("First question", merged[0].userInput)
            assertEquals("Follow-up answer", merged[3].plannerResponse?.response)

            // 2. Persist snapshot with updatedAt marker; subsequent syncSteps with Cloud knownStepCount == 0 hits 0-RTT cache
            val updatedAtMs = 1_740_000_500_000L
            chatStore.persistLiveStepsSnapshot(cid, merged, summaryUpdatedAtEpochMs = updatedAtMs)
            var networkCalls = 0
            val engine = MockEngine {
                networkCalls += 1
                respond("", HttpStatusCode.InternalServerError)
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "host-cache",
                    hostname = "Antigravity",
                    endpointUrl = "https://antigravity.google.com",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                ),
                httpClientOverride = HttpClient(engine),
            )
            val cachedResult = chatStore.syncSteps(
                client = client,
                cascadeId = cid,
                knownStepCount = 0,
                isCloud = true,
                summaryStatus = CortexStepStatus.DONE,
                summaryUpdatedAtEpochMs = updatedAtMs,
                forceRefresh = false,
            )
            assertEquals(0, networkCalls, "Settled Cloud summary with matching updatedAt marker must reuse 0-RTT cache even when stepCount == 0")
            assertEquals(4, cachedResult.size)
            assertFalse(chatStore.state.value.isLoadingSteps)
        }
    }

    @Test
    fun testCloudRelayNeverFallsBackToDesktopRelayRetriesThreeTimesWithBackoffAndAllowsManualUserRetry() = runTest {
        withContext(Dispatchers.Default) {
            fun pbTag(field: Int, wire: Int): ByteArray =
                dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(((field.toULong() shl 3) or (wire.toULong() and 0x07UL)))
            fun pbLen(field: Int, payload: ByteArray): ByteArray =
                pbTag(field, 2) + dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload
            fun pbStr(field: Int, value: String): ByteArray = pbLen(field, value.encodeToByteArray())
            fun pbVarint(field: Int, value: Long): ByteArray =
                pbTag(field, 0) + dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(value.toULong())

            val validKey = "AI" + "zaSyCLOUDRETRYTEST0000000000000000000"
            val hostUuid = "inst-online-mac-never-fallback"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-retry-chat-01"
            val stateLock = kotlinx.coroutines.sync.Mutex()

            var failListConversations = true
            var failSendCascade = true
            var failGetConversation = true
            var listAttempts = 0
            var startAttempts = 0
            var getAttempts = 0
            val desktopProxyCloudHits = mutableListOf<String>()

            val stepUser = pbVarint(1, 14L) + pbVarint(4, 3L) + pbLen(19, pbStr(2, "Retry cloud prompt"))
            val stepReply = pbVarint(1, 15L) + pbVarint(4, 3L) + pbLen(20, pbStr(1, "Cloud recovered after manual retry"))
            val stepsUpdate = pbLen(
                1,
                dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(0UL) +
                    dev.antigravity.shared.protocol.ProtobufStepCodec.encodeVarint(1UL),
            ) + pbLen(2, stepUser) + pbLen(2, stepReply) + pbVarint(3, 2L)
            val agentUpdate = pbStr(1, cloudCid) + pbVarint(3, 1L) + pbLen(7, pbLen(1, stepsUpdate))
            val getConvPayload = pbStr(1, cloudCid) + pbLen(2, agentUpdate)
            val listConvPayload = pbLen(
                1,
                pbStr(1, "Retry cloud prompt") +
                    pbVarint(2, 2L) +
                    pbStr(4, cloudCid) +
                    pbVarint(5, 1L),
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val rpc = path.substringAfterLast('/')
                        when (rpc) {
                            "ListConversations" -> {
                                val shouldFail = stateLock.withLock {
                                    listAttempts += 1
                                    failListConversations
                                }
                                if (shouldFail) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(listConvPayload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "ListProjects" -> {
                                val shouldFail = stateLock.withLock { failListConversations }
                                if (shouldFail) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "StartCascade" -> {
                                val shouldFail = stateLock.withLock {
                                    startAttempts += 1
                                    failSendCascade
                                }
                                if (shouldFail) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(pbStr(1, cloudCid), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            "GetConversation" -> {
                                val shouldFail = stateLock.withLock {
                                    getAttempts += 1
                                    failGetConversation
                                }
                                if (shouldFail) {
                                    respond("unavailable", HttpStatusCode.ServiceUnavailable)
                                } else {
                                    respond(getConvPayload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                                }
                            }
                            else -> respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook Pro","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                        if (bodyText.contains("BACKEND_TYPE_REMOTE_AICODE") ||
                            bodyText.contains("StartCascade") ||
                            bodyText.contains("SendUserCascadeMessage") ||
                            bodyText.contains(cloudCid)
                        ) {
                            stateLock.withLock { desktopProxyCloudHits.add(bodyText.take(120)) }
                        }
                        val b64 = ByteString.of(*"""{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )

            // 1. Cloud state sync (`AntigravityCloud` scope) retries 3 times (4 total attempts),
            //    makes 0 Desktop Relay calls, surfaces sync error text, and recovers on user pull-to-refresh!
            coordinator.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
            // Deterministically join post-connect hydration & selectHostScope's async refresh before measuring isolated pull-to-refresh
            coordinator.awaitBackgroundSyncJobsForTesting()
            stateLock.withLock { listAttempts = 0 }
            coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
            assertEquals(4, stateLock.withLock { listAttempts }, "ListConversations must run 1 initial + 3 retries = 4 attempts")
            assertTrue(
                coordinator.syncState.value.errorText?.contains("Cloud state sync failed") == true,
                "Exhausted Cloud state sync must surface retryable error text, got: ${coordinator.syncState.value.errorText}",
            )

            stateLock.withLock { failListConversations = false }
            coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
            assertEquals(null, coordinator.syncState.value.errorText, "Pull-to-refresh recovery must clear Cloud sync errorText")

            // 2. Cloud send message fails 4 times (1 + 3 retries), NEVER queues in Outbox while phone has network,
            //    NEVER falls back to online Desktop MacBook Pro, surfaces Retry banner, and manual retry succeeds!
            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                projectSlug = "venciallee/PocketAntigravity",
                title = "Retry cloud prompt",
                isCloud = true,
                cloudProjectId = "proj-cloud-1",
            )
            val failedSend = coordinator.sendMessage(
                cascadeId = draftId,
                message = "Retry cloud prompt",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                isCloud = true,
                cloudProjectId = "proj-cloud-1",
                isOptimisticDraft = true,
            )
            assertFalse(failedSend.dispatchedLive)
            assertFalse(failedSend.queuedInOutbox, "Cloud failure with reachable device network must NOT hide in Outbox")
            assertEquals(0, storage.loadPendingOutbox().size)
            assertEquals(4, stateLock.withLock { startAttempts }, "StartCascade must run 1 initial + 3 retries = 4 attempts")
            assertNotNull(coordinator.chatState.value.stepLoadErrorText, "Failed Cloud send must inform user immediately")
            assertNotNull(coordinator.chatState.value.lastFailedSendByCascadeId[draftId])

            stateLock.withLock { failSendCascade = false }
            val retriedSend = coordinator.retryLastFailedMessage(draftId)
            assertNotNull(retriedSend)
            assertTrue(retriedSend.dispatchedLive)
            assertEquals(cloudCid, retriedSend.resolvedCascadeId)
            coordinator.stopAndJoinLiveChatStream()

            // 3. Cloud pull messages (`forceSyncSteps`) fails 4 times (1 + 3 retries), surfaces `stepLoadErrorText`
            //    even though optimistic user bubble exists, makes 0 Desktop Relay calls, and manual re-pull succeeds!
            stateLock.withLock { getAttempts = 0 }
            runCatching {
                coordinator.forceSyncSteps(cascadeId = cloudCid, knownStepCount = 2, isCloud = true)
            }
            assertEquals(4, stateLock.withLock { getAttempts }, "GetConversation must run 1 initial + 3 retries = 4 attempts")
            assertNotNull(
                coordinator.chatState.value.stepLoadErrorText,
                "Failed Cloud message pull must tell user even when optimistic user bubble is present",
            )

            stateLock.withLock { failGetConversation = false }
            val loadedSteps = coordinator.forceSyncSteps(cascadeId = cloudCid, knownStepCount = 2, isCloud = true)
            assertEquals(2, loadedSteps.size)
            assertEquals(null, coordinator.chatState.value.stepLoadErrorText)
            assertEquals(
                emptyList(),
                stateLock.withLock { desktopProxyCloudHits.toList() },
                "Cloud send/pull/sync must NEVER touch Desktop ProxyCommand Relay",
            )
            coordinator.close()
        }
    }

    @Test
    fun testOnlineRequestTimeoutSurfacesRetryAndOutboxAutoReplaysWhileConnected() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyOUTBOXDEADLOCK0000000000000000000"
            val hostUuid = "inst-cloud-outbox-auto"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/sample-photo-turn"
            val localCid = "cas-local-outbox-auto-turn"
            var mode = "timeout"
            var sendCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        val method = path.substringAfterLast('/')
                        if (method == "SendUserCascadeMessage") {
                            sendCalls += 1
                            when (mode) {
                                "timeout" -> throw RuntimeException("The request timed out. Code=-1001")
                                "transient503" -> respond(
                                    content = "Service temporarily unavailable",
                                    status = HttpStatusCode.ServiceUnavailable,
                                )
                                else -> respond(
                                    content = ByteArray(0),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                                )
                            }
                        } else {
                            respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        sendCalls += 1
                        when (mode) {
                            "timeout" -> throw RuntimeException("The request timed out. Code=-1001")
                            "transportDrop" -> throw RuntimeException("Software caused connection abort")
                            "transient503" -> respond("Upstream 503", HttpStatusCode.ServiceUnavailable)
                            else -> respond(
                                content = """[["e30=",[["content-type","application/json"]]],null]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )

            val photos = (1..3).map { idx ->
                dev.antigravity.shared.model.ComposerAttachmentChip(
                    id = "photo-$idx",
                    kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                    label = "photo-$idx.jpg",
                    targetUri = "attachment://photo/$idx/photo-$idx.jpg",
                    mimeType = "image/jpeg",
                    inlinePayload = "iVBORw0KGgo=",
                )
            }

            // 1. Online request timeout (`Code=-1001`) MUST NOT trap turn in Outbox; must surface error + Retry with all 3 photos!
            val timeoutOutcome = coordinator.sendMessage(
                cascadeId = cloudCid,
                message = "为什么移动端会话页要显示这么多细节啊？",
                workspaceUri = "cloud://sample_app_ai",
                attachments = photos,
                isCloud = true,
            )
            assertFalse(timeoutOutcome.dispatchedLive)
            assertFalse(timeoutOutcome.queuedInOutbox, "Online request timeout must NOT silently trap message in Outbox")
            assertEquals(0, storage.loadPendingOutbox().size)
            val failedSnap = coordinator.chatState.value.lastFailedSendByCascadeId[cloudCid]
            assertNotNull(failedSnap, "Failed multi-photo turn must expose one-tap Retry snapshot")
            assertEquals(3, failedSnap.attachments.size, "All 3 photo attachments must be preserved for Retry")
            assertNotNull(coordinator.chatState.value.stepLoadErrorText)

            // 2. Transient 503 on Cloud session while online also surfaces Retry instead of hiding in Outbox (#121 parity)
            mode = "transient503"
            val cloud503Outcome = coordinator.sendMessage(
                cascadeId = cloudCid,
                message = "Transient Cloud 503 turn",
                workspaceUri = "cloud://sample_app_ai",
                attachments = photos,
                isCloud = true,
            )
            assertFalse(cloud503Outcome.dispatchedLive)
            assertFalse(cloud503Outcome.queuedInOutbox)
            assertEquals(0, storage.loadPendingOutbox().size)

            // 3. Transient transport drop on a local Desktop turn while `isConnected == true` queues in Outbox AND auto-replays!
            mode = "transportDrop"
            val queuedLocalOutcome = coordinator.sendMessage(
                cascadeId = localCid,
                message = "Transient local drop turn",
                workspaceUri = "file:///Users/dev/code/sample_app_ai",
                attachments = photos,
                isCloud = false,
            )
            assertTrue(queuedLocalOutcome.queuedInOutbox)
            assertEquals(1, storage.loadPendingOutbox().size)
            assertTrue(coordinator.connectionState.value.isConnected, "Cloud Relay remains connected")

            // Flip backend healthy before the 2.5s auto-replay fires -> must drain Outbox automatically without deadlock!
            mode = "ok"
            for (i in 0 until 80) {
                if (storage.loadPendingOutbox().isEmpty()) break
                delay(50L)
            }
            assertEquals(0, storage.loadPendingOutbox().size, "Auto-replay must flush Outbox without waiting for disconnect/reconnect")
            assertFalse(
                coordinator.chatState.value.stepsByCascadeId[localCid].orEmpty().any { it.isQueuedInOutbox },
                "Replayed step must clear isQueuedInOutbox badge",
            )
            coordinator.close()
        }
    }

    @Test
    fun localProjectIdPropagatesFromSyncThroughDraftToStartCascade() = runTest {
        withContext(Dispatchers.Default) {
            val localProjUuid = "4cacb7b4-08e9-474d-bc42-4f61dee31321"
            val workspaceUri = "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity"
            val startPayloads = mutableListOf<String>()
            val lock = Mutex()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"$workspaceUri","displayName":"PocketAntigravity","activeBranch":"main"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"hist-01":{"summary":"Existing local session","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","trajectoryMetadata":{"projectId":"$localProjUuid","workspaceUris":["$workspaceUri"]}}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StartCascade") -> {
                        lock.withLock { startPayloads.add(bodyText) }
                        respond(
                            content = """{"cascadeId":"cas-local-proj-bound-99"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18789",
                csrfToken = "csrf-local-proj",
                hostName = "MacBook Pro",
                startSummaryStream = false,
            )

            val syncedProj = coordinator.syncState.value.projects.firstOrNull { it.workspaceUri == workspaceUri }
            assertNotNull(syncedProj, "Synced local project must exist")
            assertEquals(localProjUuid, syncedProj.localProjectId, "Synced local ProjectWorkspace must capture observed localProjectId")
            assertNull(syncedProj.cloudProjectId, "Local ProjectWorkspace must keep cloudProjectId null")

            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = workspaceUri,
                projectSlug = syncedProj.id,
                isCloud = false,
            )
            val draftSummary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == draftId }
            assertNotNull(draftSummary)
            assertEquals(localProjUuid, draftSummary.localProjectId)
            assertTrue(lock.withLock { startPayloads.isEmpty() }, "Draft creation must remain lazy without calling StartCascade")

            val outcome = coordinator.sendMessage(
                cascadeId = draftId,
                message = "Keep this inside PocketAntigravity project",
                workspaceUri = workspaceUri,
                isCloud = false,
                isOptimisticDraft = true,
            )
            assertTrue(outcome.dispatchedLive)
            assertEquals("cas-local-proj-bound-99", outcome.resolvedCascadeId)

            val sentStart = lock.withLock { startPayloads.single() }
            assertTrue(sentStart.contains(""""projectId":"$localProjUuid""""), "StartCascade must bind localProjectId via projectEnvConfig: $sentStart")
            assertTrue(sentStart.contains(""""defaultProjectEnvironment":{}"""))
            assertFalse(sentStart.contains("BACKEND_TYPE_REMOTE_AICODE"))
            coordinator.close()
        }
    }

    @Test
    fun midTurnSteerDispatchesNextInvocationPreservesDraftAndPreventsFlicker() = runTest {
        withContext(Dispatchers.Default) {
            val capturedBodies = mutableListOf<String>()
            val cid = "cas-steer-live"
            val engine = MockEngine { request ->
                val url = request.url.toString()
                when {
                    url.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    url.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    url.endsWith("/SendUserCascadeMessage") -> {
                        capturedBodies.add(request.body.toByteArray().decodeToString())
                        respond(
                            content = """{"ok":true}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = """{}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "https://127.0.0.1:43210",
                csrfToken = "csrf-steer",
                startSummaryStream = false,
            )
            coordinator.chatStore.setActiveCascade(cid)
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Run all tests",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.IN_PROGRESS,
                    ),
                ),
            )
            assertTrue(coordinator.isMidTurnStreamingForComposer(cid))

            // 1. Queue a follow-up, type a different draft, then Steer the queued item -> draft MUST be preserved!
            val queued = coordinator.enqueueFollowUpMessage(cid, "Skip integration tests")
            assertNotNull(queued)
            coordinator.chatStore.setDraftInputText("Still typing another note")
            val outcome = coordinator.steerQueuedMessage(queuedId = queued.id, cascadeId = cid)
            assertNotNull(outcome)
            assertTrue(outcome.dispatchedLive)
            assertTrue(coordinator.orchestrationStore.state.value.queuedMessages.isEmpty())
            assertEquals("Still typing another note", coordinator.chatState.value.draftInputText)
            assertEquals(1, capturedBodies.size)
            assertTrue(capturedBodies[0].contains("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION"))

            // 2. Optimistic steered step MUST NOT vanish when an intermediate tool-progress update arrives
            coordinator.chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Run all tests"),
                    CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.IN_PROGRESS),
                ),
            )
            val afterMidPoll = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
            assertTrue(
                afterMidPoll.any {
                    it.type == CortexStepType.USER_INPUT &&
                        it.userInput == "Skip integration tests" &&
                        it.deliveryStrategy == dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION
                },
                "Optimistic steered bubble must stay visible while active tool finishes",
            )

            // 3. Once the server materializes the user step, deliveryStrategy tag transfers cleanly without duplicates
            coordinator.chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = listOf(
                    CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Run all tests"),
                    CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE),
                    CascadeStep(cascadeId = cid, stepIndex = 2, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Skip integration tests"),
                ),
            )
            val afterServerStep = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
            val matchingUserSteps = afterServerStep.filter { it.userInput == "Skip integration tests" }
            assertEquals(1, matchingUserSteps.size, "Server-materialized steer step must deduplicate cleanly")
            assertEquals(
                dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
                matchingUserSteps.single().deliveryStrategy,
            )

            // 4. Repeated short phrase Steer ("好的") survives intermediate live stream polls + tail-sliced tool steps
            //    and stays marked as unconfirmed optimistic (blocking premature Undo) until server materializes it.
            val repeatCid = "cas-steer-repeat-phrase"
            coordinator.chatStore.applyLiveSteps(
                cascadeId = repeatCid,
                steps = listOf(
                    CascadeStep(cascadeId = repeatCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "好的"),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.IN_PROGRESS),
                ),
            )
            val repeatOutcome = coordinator.steerMessage(
                cascadeId = repeatCid,
                message = "好的",
                workspaceUri = "file:///Users/dev/demo-repo",
            )
            assertTrue(repeatOutcome.dispatchedLive)
            val afterRepeatSteer = coordinator.chatState.value.stepsByCascadeId[repeatCid].orEmpty()
            val optimisticSteerStep = afterRepeatSteer.last { it.type == CortexStepType.USER_INPUT }
            assertTrue(
                coordinator.chatState.value.isPendingOptimisticStep(repeatCid, optimisticSteerStep.stepIndex),
                "Unconfirmed optimistic Steer step must be marked pending so Undo cannot send out-of-bounds stepIndex",
            )

            // Intermediate poll with another active tool step at index 2 (past baseline 1) must NOT drop repeated "好的" Steer!
            coordinator.chatStore.applyLiveSteps(
                cascadeId = repeatCid,
                steps = listOf(
                    CascadeStep(cascadeId = repeatCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "好的"),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 2, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.IN_PROGRESS),
                ),
            )
            val duringToolSteps = coordinator.chatState.value.stepsByCascadeId[repeatCid].orEmpty()
            val okUserStepsDuringTool = duringToolSteps.filter { it.type == CortexStepType.USER_INPUT && it.userInput == "好的" }
            assertEquals(2, okUserStepsDuringTool.size, "Repeated short phrase Steer must NOT disappear during intermediate tool progress")
            assertEquals(dev.antigravity.shared.model.MessageDeliveryStrategy.UNSPECIFIED, okUserStepsDuringTool[0].deliveryStrategy)
            assertEquals(dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION, okUserStepsDuringTool[1].deliveryStrategy)
            assertTrue(
                coordinator.chatState.value.isPendingOptimisticStep(repeatCid, okUserStepsDuringTool[1].stepIndex),
                "Re-indexed optimistic Steer must remain pending until server commits it",
            )

            // Once server commits step 3 with "好的", pending optimistic clears and ONLY step 3 gets NEXT_INVOCATION!
            coordinator.chatStore.applyLiveSteps(
                cascadeId = repeatCid,
                steps = listOf(
                    CascadeStep(cascadeId = repeatCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "好的"),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 2, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE),
                    CascadeStep(cascadeId = repeatCid, stepIndex = 3, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "好的"),
                ),
            )
            val afterServerCommit = coordinator.chatState.value.stepsByCascadeId[repeatCid].orEmpty()
            val committedOkSteps = afterServerCommit.filter { it.type == CortexStepType.USER_INPUT && it.userInput == "好的" }
            assertEquals(2, committedOkSteps.size, "Repeated phrase Steer must deduplicate cleanly once server commits")
            assertEquals(dev.antigravity.shared.model.MessageDeliveryStrategy.UNSPECIFIED, committedOkSteps[0].deliveryStrategy)
            assertEquals(dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION, committedOkSteps[1].deliveryStrategy)
            assertFalse(
                coordinator.chatState.value.isPendingOptimisticStep(repeatCid, committedOkSteps[1].stepIndex),
                "Server-confirmed step must no longer be marked pending optimistic",
            )

            // 5. Resilient enum decoding
            assertEquals(
                dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
                dev.antigravity.shared.model.MessageDeliveryStrategy.fromRawOrWire("send-immediately"),
            )
            assertEquals(
                dev.antigravity.shared.model.MessageDeliveryStrategy.UNSPECIFIED,
                dev.antigravity.shared.model.MessageDeliveryStrategy.fromRawOrWire("FUTURE_STRATEGY_V9"),
            )
            coordinator.close()
        }
    }

    @Test
    fun testIdleChatStreamWatchdogCatchesUpPcInitiatedTurnsAndForegroundResumesLiveStream() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cid-pc-continued-turn"
            var serverHasPcTurn2 = false
            var streamOpenCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspace":"file:///Users/dev/PocketAntigravity"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """
                        {
                          "trajectorySummaries": {
                            "$cid": {
                              "summary": "语音输入删除后重试 Bug",
                              "stepCount": ${if (serverHasPcTurn2) 4 else 2},
                              "status": "${if (serverHasPcTurn2) "CASCADE_RUN_STATUS_RUNNING" else "CASCADE_RUN_STATUS_IDLE"}",
                              "lastModifiedTime": "2026-12-01T15:24:00Z",
                              "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/PocketAntigravity"}]
                            }
                          }
                        }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        streamOpenCount += 1
                        // Emit initial Turn 1 snapshot on stream open, then stall silently (simulating half-open Relay HTTP/2)
                        val frameJson = """{"mainTrajectoryUpdate":{"stepsUpdate":{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Turn 1"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Turn 1 reply"}}],"totalLength":2}},"runStatus":"CASCADE_RUN_STATUS_IDLE"}"""
                        val framed = dev.antigravity.shared.protocol.ConnectEnvelope.encode(frameJson.encodeToByteArray())
                        // Hold stream open on attempt 1 so watchdog proves it recovers even while stream hangs
                        if (streamOpenCount == 1) {
                            delay(5_000L)
                        }
                        respond(
                            content = framed,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val ct = request.headers[HttpHeaders.ContentType].orEmpty()
                        if (ct.contains("proto", ignoreCase = true)) {
                            respond("", HttpStatusCode.UnsupportedMediaType)
                        } else {
                            val stepsJson = if (serverHasPcTurn2) {
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Turn 1"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Turn 1 reply"}},{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"好的，一起修"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"thinking":"Working on fix"}}]}"""
                            } else {
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Turn 1"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Turn 1 reply"}}]}"""
                            }
                            respond(
                                content = stepsJson,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.liveStreamActiveStallPollMsOverride = 30L
            coordinator.liveStreamIdleCatchUpPollMsOverride = 60L

            coordinator.connectDirectLan(
                endpointUrlString = "https://127.0.0.1:42100",
                csrfToken = "csrf-test",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = false,
            )

            // 1. Initial sync loads Turn 1 (IDLE) and starts live stream
            val initialSteps = coordinator.syncSteps(cid, knownStepCount = 2)
            assertEquals(2, initialSteps.size)
            coordinator.startLiveChatStream(cid)

            // 2. PC starts Turn 2 while mobile thinks chat is IDLE and stream is hanging silently
            serverHasPcTurn2 = true
            for (i in 0 until 80) {
                if ((coordinator.chatState.value.stepsByCascadeId[cid]?.size ?: 0) >= 4) break
                delay(25L)
            }
            assertEquals(
                4,
                coordinator.chatState.value.stepsByCascadeId[cid]?.size,
                "Idle chat watchdog must catch up PC-initiated turns even on a silent/half-open stream",
            )
            assertTrue(
                coordinator.isCascadeActivelyStreaming(cid),
                "Caught-up IN_PROGRESS PC turn must immediately reflect streaming state on mobile",
            )

            // 3. Backgrounding suspends liveChatStream, and returning to foreground MUST force-sync & resume it
            coordinator.onBackground()
            assertNull(coordinator.activeLiveChatStreamCascadeId)
            coordinator.onForeground()
            assertEquals(
                cid,
                coordinator.activeLiveChatStreamCascadeId,
                "onForeground must resume suspended live chat stream automatically",
            )
            coordinator.close()
        }
    }

    @Test
    fun testSameHostFamilyUuidRotationTreatsHostOnlineInConnectionState() {
        val oldUuid = "uuid-old-mbp01a2b3c-v2"
        val newUuid = "uuid-new-mbp01a2b3c-v2"
        val otherUuid = "uuid-office-imac-v2"
        val activeHost = RemoteHostInstance(
            instanceId = newUuid,
            hostname = "mbp01a2b3c-bright-sky",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$newUuid",
            isOnline = true,
        )
        val state = ConnectionState(
            hasPairedBackend = true,
            isConnected = true,
            activeHost = activeHost,
            availableRelayInstances = listOf(
                RelayInstanceInfo(uuid = oldUuid, name = "mbp01a2b3c-dark-ray", status = RelayInstanceStatus.DISCONNECTED),
                RelayInstanceInfo(uuid = newUuid, name = "mbp01a2b3c-bright-sky", status = RelayInstanceStatus.CONNECTED),
                RelayInstanceInfo(uuid = otherUuid, name = "Office iMac", status = RelayInstanceStatus.DISCONNECTED),
            ),
        )
        assertTrue(
            state.isLocalHostOnline(oldUuid, "mbp01a2b3c-dark-ray"),
            "Rotated Relay UUID on the same host family must report Online",
        )
        assertFalse(
            state.isLocalHostOnline(otherUuid, "Office iMac"),
            "Different offline Mac must stay Offline",
        )
    }

    @Test
    fun testOutsideOfProjectAndLegacyNoProjectSelfHealToRecents() = runTest {
        val storage = InMemoryProjectionStorage()
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "cloud",
                    instanceId = null,
                    hostname = "Antigravity",
                    isCloud = true,
                    projects = listOf(
                        ProjectWorkspace(
                            id = "outside-of-project",
                            name = "outside-of-project",
                            pathDisplay = "cloud://outside-of-project",
                            workspaceUri = "cloud://outside-of-project",
                            runtime = ProjectRuntimeTarget.CLOUD,
                            hostName = "Antigravity",
                            cloudProjectId = "outside-of-project",
                        ),
                        ProjectWorkspace(
                            id = "Conversations",
                            name = "Conversations",
                            pathDisplay = "Antigravity Cloud",
                            workspaceUri = "",
                            runtime = ProjectRuntimeTarget.CLOUD,
                            hostName = "Antigravity",
                        ),
                        ProjectWorkspace(
                            id = "proj-real-cloud",
                            name = "PocketAntigravity",
                            pathDisplay = "cloud://venciallee/PocketAntigravity",
                            workspaceUri = "cloud://venciallee/PocketAntigravity",
                            runtime = ProjectRuntimeTarget.CLOUD,
                            hostName = "Antigravity",
                            cloudProjectId = "proj-real-cloud",
                        ),
                    ),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "v1/default/jetski_remote_agents_3p/out-1",
                            title = "Cloud outside-of-project chat",
                            projectSlug = "outside-of-project",
                            workspaceUri = "cloud://outside-of-project",
                            branchName = "main",
                            status = CortexStepStatus.DONE,
                            stepCount = 4,
                            updatedAtEpochMs = 2000L,
                            isCloud = true,
                            cloudProjectId = "outside-of-project",
                            originHostName = "Antigravity",
                        ),
                        CascadeSummary(
                            cascadeId = "v1/default/jetski_remote_agents_3p/out-2",
                            title = "Cloud legacy No Project chat",
                            projectSlug = "cloud:No Project",
                            workspaceUri = "file:///home/antigravity/out-of-project",
                            branchName = "main",
                            status = CortexStepStatus.DONE,
                            stepCount = 3,
                            updatedAtEpochMs = 1500L,
                            isCloud = true,
                            cloudProjectId = "out-of-project",
                            originHostName = "Antigravity",
                        ),
                        CascadeSummary(
                            cascadeId = "v1/default/jetski_remote_agents_3p/named-1",
                            title = "Named Cloud repo chat",
                            projectSlug = "PocketAntigravity",
                            workspaceUri = "cloud://venciallee/PocketAntigravity",
                            branchName = "main",
                            status = CortexStepStatus.DONE,
                            stepCount = 6,
                            updatedAtEpochMs = 1000L,
                            isCloud = true,
                            cloudProjectId = "proj-real-cloud",
                            originHostName = "Antigravity",
                        ),
                    ),
                ),
                HostProjectionShard(
                    hostKey = "host:mac-1",
                    instanceId = "mac-1",
                    hostname = "MacBook Pro",
                    isCloud = false,
                    projects = listOf(
                        ProjectWorkspace(
                            id = "No Project",
                            name = "No Project",
                            pathDisplay = "Unassigned · MacBook Pro",
                            workspaceUri = "",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = "MacBook Pro",
                            originInstanceUuid = "mac-1",
                        ),
                    ),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "local-no-proj-1",
                            title = "Local scratch chat",
                            projectSlug = "No Project",
                            workspaceUri = "file:///Users/dev/.gemini/antigravity/playground/silver-comet",
                            branchName = "main",
                            status = CortexStepStatus.DONE,
                            stepCount = 2,
                            updatedAtEpochMs = 1800L,
                            isCloud = false,
                            originInstanceUuid = "mac-1",
                            originHostName = "MacBook Pro",
                        ),
                    ),
                ),
            ),
        )

        val syncStore = ConversationSyncStore(this, storage)
        syncStore.hydrateFromCache()

        val state = syncStore.state.value
        assertEquals(
            listOf("PocketAntigravity"),
            state.projects.filter { !it.isNoProject }.map { it.name },
            "Bogus outside-of-project must never survive cache hydration as a named project",
        )
        assertTrue(
            state.projects.filter { it.isNoProject }.all { it.name == "Recents" },
            "All unassigned projects must normalize to Recents: ${state.projects}",
        )
        assertEquals(
            "PocketAntigravity",
            state.projects.first().name,
            "Named projects must be ordered before Recents",
        )
        val out1 = state.summaries.first { it.cascadeId.endsWith("/out-1") }
        val out2 = state.summaries.first { it.cascadeId.endsWith("/out-2") }
        val local1 = state.summaries.first { it.cascadeId == "local-no-proj-1" }
        assertNull(out1.cloudProjectId)
        assertNull(out2.cloudProjectId)
        assertEquals("", out1.workspaceUri)
        assertEquals("", out2.workspaceUri)
        assertEquals("", out1.branchName)
        assertEquals("", out2.branchName)
        assertEquals("", local1.branchName)
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(out1.projectSlug))
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(out2.projectSlug))
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(local1.projectSlug))
        assertEquals("Recents", AntigravityCloudDetector.displayProjectLabel(out1.projectSlug))
        assertEquals("Recents", AntigravityCloudDetector.displayProjectLabel(out2.projectSlug))
        assertEquals("Recents", AntigravityCloudDetector.displayProjectLabel(local1.projectSlug))

        // Verify live handshake also keeps named projects first and unifies standalone sessions under `Recents`
        val host = RemoteHostInstance(
            instanceId = "mac-mini-1",
            hostname = "Mac Mini",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mac-mini-1",
            isOnline = true,
        )
        syncStore.applyHandshake(
            host = host,
            handshake = BackendHandshakeResult(
                latencyMs = 45,
                workspaces = listOf(
                    dev.antigravity.shared.model.WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/PocketAntigravity",
                        displayName = "PocketAntigravity",
                        activeBranch = "main",
                        isCloud = false,
                        originInstanceUuid = "mac-mini-1",
                        originHostName = "Mac Mini",
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-local-standalone",
                        title = "Comparing Agent Workspace Products",
                        projectSlug = "outside-of-project",
                        workspaceUri = "",
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        isCloud = false,
                        originInstanceUuid = "mac-mini-1",
                        originHostName = "Mac Mini",
                    ),
                    CascadeSummary(
                        cascadeId = "v1/default/jetski_remote_agents_3p_devbox/cas-cloud-standalone",
                        title = "AI Providers Connection Issues",
                        projectSlug = "No Project",
                        workspaceUri = "",
                        status = CortexStepStatus.DONE,
                        stepCount = 5,
                        isCloud = true,
                        cloudProjectId = "outside-of-project",
                        originHostName = "Antigravity",
                    ),
                ),
                cloudProjects = listOf(
                    ProjectWorkspace(
                        id = "outside-of-project",
                        name = "outside-of-project",
                        pathDisplay = "cloud://outside-of-project",
                        workspaceUri = "cloud://outside-of-project",
                        runtime = ProjectRuntimeTarget.CLOUD,
                        hostName = "Antigravity",
                        cloudProjectId = "outside-of-project",
                    ),
                ),
                resolvedHostname = "Mac Mini",
                resolvedInstanceUuid = "mac-mini-1",
                isSelectedHostOnline = true,
                succeededInstanceUuids = listOf("mac-mini-1"),
                initialSyncCompleted = true,
            ),
        )

        assertTrue(syncStore.state.value.projects.none { it.name == "outside-of-project" || it.name == "No Project" || it.name == "Conversations" })
        assertTrue(syncStore.state.value.projects.filter { it.isNoProject }.all { it.name == "Recents" })
        val localSummary = syncStore.state.value.summaries.first { it.cascadeId == "cas-local-standalone" }
        val cloudSummary = syncStore.state.value.summaries.first { it.cascadeId.endsWith("/cas-cloud-standalone") }
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(localSummary.projectSlug))
        assertTrue(AntigravityCloudDetector.isNoProjectSlug(cloudSummary.projectSlug))
        assertEquals(null, cloudSummary.cloudProjectId)
    }

    @Test
    fun testHistoricalChatSendPreservesOptimisticUserMessageUntilServerEchoesTurn() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-hist-send-preserve-1"
            var serverCommittedNewTurn = false
            val historicalJson = """{"steps":[
                {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"WebView Log Error Analysis"}]}},
                {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"需要我现在把云端会话回退桌面 Relay 的逻辑彻底移除吗？"}}
            ]}"""
            val updatedJson = """{"steps":[
                {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"WebView Log Error Analysis"}]}},
                {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"需要我现在把云端会话回退桌面 Relay 的逻辑彻底移除吗？"}},
                {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"好的，彻底移除吧"}]}},
                {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"已彻底移除云端会话回退桌面 Relay 的逻辑。"}}
            ]}"""

            val staleStreamFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[
                    {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"WebView Log Error Analysis"}]}},
                    {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"需要我现在把云端会话回退桌面 Relay 的逻辑彻底移除吗？"}}
                ]}}}}""".encodeToByteArray()
            )
            val freshStreamFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1,2,3],"totalLength":4,"steps":[
                    {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"WebView Log Error Analysis"}]}},
                    {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"需要我现在把云端会话回退桌面 Relay 的逻辑彻底移除吗？"}},
                    {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"好的，彻底移除吧"}]}},
                    {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"已彻底移除云端会话回退桌面 Relay 的逻辑。"}}
                ]}}}}""".encodeToByteArray()
            )
            val endFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                "{}".encodeToByteArray(),
                flags = dev.antigravity.shared.protocol.ConnectEnvelopeFlags.END_STREAM,
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/PocketAntigravity","displayName":"PocketAntigravity"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"WebView Log Error Analysis","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/PocketAntigravity"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val accept = request.headers[HttpHeaders.Accept].orEmpty()
                        if (accept.contains("protobuf")) {
                            respond("", HttpStatusCode.NotFound)
                        } else {
                            respond(
                                content = if (serverCommittedNewTurn) updatedJson else historicalJson,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/SendUserCascadeMessage") -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> respond(
                        content = (if (serverCommittedNewTurn) freshStreamFrame else staleStreamFrame) + endFrame,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42429",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )

            // 1. Load existing 2-step historical conversation
            val initialSteps = coordinator.syncSteps(cascadeId = cid, knownStepCount = 2)
            assertEquals(2, initialSteps.size)
            assertFalse(coordinator.isCascadeActivelyStreaming(cid))

            // 2. Send follow-up message in historical chat BEFORE server commits step 2
            val sendOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "好的，彻底移除吧",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
            )
            assertTrue(sendOutcome.dispatchedLive)
            assertEquals(3, coordinator.chatState.value.activeSteps.size)
            assertEquals("好的，彻底移除吧", coordinator.chatState.value.activeSteps.last().userInput)
            assertTrue(coordinator.isCascadeActivelyStreaming(cid))

            // 3. Immediate forceSyncSteps & pre-turn IDLE stream frame MUST NOT wipe out the optimistic user bubble or kill streaming!
            val afterStaleSync = coordinator.forceSyncSteps(cascadeId = cid, knownStepCount = 2)
            assertEquals(3, afterStaleSync.size, "Stale pre-turn sync must preserve optimistic user message")
            assertEquals("好的，彻底移除吧", coordinator.chatState.value.activeSteps.last().userInput)
            assertTrue(
                coordinator.isCascadeActivelyStreaming(cid),
                "Historical IDLE snapshot before server commits new turn must not prematurely terminate streaming",
            )

            // 4. Server commits step 2 + assistant step 3 -> optimistic turn retires cleanly with zero duplicate user bubbles
            serverCommittedNewTurn = true
            val afterServerCommit = coordinator.forceSyncSteps(cascadeId = cid, knownStepCount = 4)
            assertEquals(4, afterServerCommit.size)
            assertEquals(2, afterServerCommit.count { it.type == CortexStepType.USER_INPUT })
            assertEquals("已彻底移除云端会话回退桌面 Relay 的逻辑。", afterServerCommit.last().plannerResponse?.response)
            assertFalse(coordinator.isCascadeActivelyStreaming(cid))

            coordinator.close()
        }
    }

    @Test
    fun testCanReplayQueuedMessageNowRespectsPerConversationHostReachability() = runTest {
        withContext(Dispatchers.Default) {
            val onlineHostUuid = "11111111-2222-3333-4444-555555555555"
            val offlineHostUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
            val validKey = "AI" + "zaSyQUEUEDHOST00000000000000000000000"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$onlineHostUuid",["MacBook Pro","2.36.0",true],1,[1740000000,0]],["$offlineHostUuid",["mbp01a2b3c-pc","2.36.0",true],2,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond(
                        content = """[["e30=",[["content-type","application/json"]]],null]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$onlineHostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertTrue(coordinator.connectionState.value.isConnected)
            assertTrue(coordinator.connectionState.value.activeHost?.isOnline == true)

            val offlineSummary = CascadeSummary(
                cascadeId = "cas-offline-pc",
                title = "Offline PC Task",
                projectSlug = "PocketAntigravity",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                isCloud = false,
                originInstanceUuid = offlineHostUuid,
                originHostName = "mbp01a2b3c-pc",
            )
            val onlineSummary = CascadeSummary(
                cascadeId = "cas-online-mac",
                title = "Online Mac Task",
                projectSlug = "PocketAntigravity",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                isCloud = false,
                originInstanceUuid = onlineHostUuid,
                originHostName = "MacBook Pro",
            )
            val cloudSummary = CascadeSummary(
                cascadeId = "cas-cloud-task",
                title = "Cloud Task",
                projectSlug = "PocketAntigravity",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                isCloud = true,
                originInstanceUuid = "cloud:aicode",
                originHostName = "Antigravity",
            )
            coordinator.conversationSyncStore.upsertSummary(offlineSummary)
            coordinator.conversationSyncStore.upsertSummary(onlineSummary)
            coordinator.conversationSyncStore.upsertSummary(cloudSummary)

            assertFalse(
                coordinator.canReplayQueuedMessageNow(cascadeId = offlineSummary.cascadeId, summary = offlineSummary),
                "Offline local host behind online Cloud Relay must NOT show Retrying / Send now",
            )
            assertTrue(
                coordinator.canReplayQueuedMessageNow(cascadeId = onlineSummary.cascadeId, summary = onlineSummary),
                "Online local host may show Retrying / Send now for queued turns",
            )
            assertTrue(
                coordinator.canReplayQueuedMessageNow(cascadeId = cloudSummary.cascadeId, summary = cloudSummary),
                "Cloud conversation on online Cloud Relay may show Retrying / Send now",
            )
            coordinator.close()
        }
    }

    @Test
    fun testRelayTopologyHeartbeatPolicyAndStaleThrottleAndStreamErrorReconciliationWithoutLoop() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Dedicated Cloud Relay topology heartbeat interval stays above cellular RRC tail-time (~12s)
            //    while keeping multi-host status sync responsive (15s Wi-Fi / 25s expensive, x2 Low Power).
            assertEquals(15.0, dev.antigravity.shared.protocol.ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(isLowPowerMode = false, isExpensiveNetwork = false))
            assertEquals(25.0, dev.antigravity.shared.protocol.ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(isLowPowerMode = false, isExpensiveNetwork = true))
            assertEquals(30.0, dev.antigravity.shared.protocol.ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(isLowPowerMode = true, isExpensiveNetwork = false))
            assertEquals(50.0, dev.antigravity.shared.protocol.ConnectionPowerPolicy.relayTopologyHeartbeatIntervalSeconds(isLowPowerMode = true, isExpensiveNetwork = true))

            val darkRayUuid = "dark-ray-uuid-v2"
            val macMiniUuid = "mac-mini-uuid-v2"
            val vencialUuid = "venciallee-uuid-v2"
            val macMiniCode = MutableStateFlow(1)
            val vencialCode = MutableStateFlow(2)
            val listInstancesCount = MutableStateFlow(0)
            val streamShouldFailUnregistered = MutableStateFlow(false)
            val proxyShouldFailUnregistered = MutableStateFlow(false)
            val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        listInstancesCount.update { it + 1 }
                        respond(
                            content = """[[["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]],["$macMiniUuid",["devstation-mac-mini","2.36.0",true],${macMiniCode.value},[1740000000,0]],["$vencialUuid",["Venciallee","2.36.0",true],${vencialCode.value},[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        if (streamShouldFailUnregistered.value) {
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = "[]",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        if (proxyShouldFailUnregistered.value) {
                            respond(
                                content = boqUnregistered,
                                status = HttpStatusCode.BadRequest,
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

            // Mirror iOS configuration: enableForegroundHeartbeatLoop = false
            val coordinator = AntigravityCoreCoordinator(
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$darkRayUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = darkRayUuid,
                relayApiKey = "AI" + "zaSySTATUSPARITY000000000000000000000",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = false,
            )
            val listCountAfterHandshake = listInstancesCount.value
            assertTrue(coordinator.isLocalHostOnline(macMiniUuid, "devstation-mac-mini"))
            assertFalse(coordinator.isLocalHostOnline(vencialUuid, "Venciallee"))

            // 2. Throttled refreshAvailableRelayHostsIfStale skips redundant probe within minIntervalMs
            val skipped = coordinator.refreshAvailableRelayHostsIfStale(minIntervalMs = 60_000L, verifyEndToEnd = false)
            assertNull(skipped, "Fresh handshake must skip redundant ListInstances within minIntervalMs")
            assertEquals(listCountAfterHandshake, listInstancesCount.value)

            // 3. Once stale (minIntervalMs = 0), refreshAvailableRelayHostsIfStale reflects live server flips immediately
            macMiniCode.value = 2
            vencialCode.value = 1
            val refreshed = coordinator.refreshAvailableRelayHostsIfStale(minIntervalMs = 0L, verifyEndToEnd = false)
            assertNotNull(refreshed)
            assertFalse(
                coordinator.isLocalHostOnline(macMiniUuid, "devstation-mac-mini"),
                "Disconnected peer must flip Offline immediately after stale ListInstances refresh",
            )
            assertTrue(
                coordinator.isLocalHostOnline(vencialUuid, "Venciallee"),
                "Reconnected peer must flip Online immediately after stale ListInstances refresh",
            )

            // 4a. A transient summary stream INSTANCE_NOT_REGISTERED (Desktop 1.2s WebChannel reconnect)
            //     must debounce & probe end-to-end instead of immediately flashing Offline while ProxyCommand is alive.
            coordinator.streamErrorDebounceMs = 40L
            streamShouldFailUnregistered.value = true
            proxyShouldFailUnregistered.value = false
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$darkRayUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = darkRayUuid,
                relayApiKey = "AI" + "zaSySTATUSPARITY000000000000000000000",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = true,
            )
            delay(200L)
            assertTrue(
                coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"),
                "Transient stream INSTANCE_NOT_REGISTERED while ProxyCommand recovers must keep host Online",
            )

            // 4b. When the host is genuinely offline (both StreamProxyCommand and ProxyCommand return INSTANCE_NOT_REGISTERED),
            //     debounce + end-to-end probe marks the host offline even with enableForegroundHeartbeatLoop=false.
            proxyShouldFailUnregistered.value = true
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$darkRayUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = darkRayUuid,
                relayApiKey = "AI" + "zaSySTATUSPARITY000000000000000000000",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = true,
            )
            for (i in 0 until 80) {
                if (!coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray")) break
                delay(25L)
            }
            assertFalse(
                coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"),
                "Stream INSTANCE_NOT_REGISTERED error must mark host offline in connectionState when end-to-end probe also fails",
            )
            coordinator.close()
        }
    }

    @Test
    fun testDecoupledCloudOnlyOnlineStatusOutboxReplayAndReconnectWhenAllMacsOffline() = runTest {
        withContext(Dispatchers.Default) {
            val offlineMacUuid = "offline-mac-decoupled-domain-1"
            val validKey = "AI" + "zaSyCLOUDONLYDOMAIN00000000000000000"
            val cloudCascadeId = "5b6ff006d7c7b62eed25f8029806eef9"
            var directCloudSendCount = 0
            var listConversationsCount = 0

            val engine = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> {
                        respond(
                            content = """[[["$offlineMacUuid",["devstation-mac-mini","2.36.0",true],2,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListProjects") -> {
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/ListConversations") -> {
                        listConversationsCount += 1
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") && url.contains("/SendUserCascadeMessage") -> {
                        directCloudSendCount += 1
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$offlineMacUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = offlineMacUuid,
                relayApiKey = validKey,
                hostName = "devstation-mac-mini",
                startSummaryStream = false,
            )

            val conn = coordinator.connectionState.value
            assertFalse(conn.isConnected, "No local Mac is online so isConnected must stay false")
            assertTrue(conn.isCloudOnline, "Direct OnePlatform Cloud must report isCloudOnline = true")
            assertTrue(conn.isCloudOnlyOnline, "isCloudOnlyOnline must be true when Cloud is online and all Macs are offline")
            assertEquals("Cloud Online · Local hosts offline", conn.statusText)
            assertNull(conn.errorText, "Cloud-only online state must not display a scary offline error banner")
            assertTrue(conn.isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud))
            assertTrue(conn.isHostScopeOnline(AgentsHostFilterScope.AllHosts))
            assertFalse(conn.isLocalHostOnline(offlineMacUuid, "devstation-mac-mini"))

            val cloudSummary = CascadeSummary(
                cascadeId = cloudCascadeId,
                title = "Cloud Task",
                projectSlug = "PocketAntigravity",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                isCloud = true,
                originInstanceUuid = "cloud:aicode",
                originHostName = "Antigravity",
            )
            val localSummary = CascadeSummary(
                cascadeId = "local-offline-mac-chat",
                title = "Local Task",
                projectSlug = "PocketAntigravity",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
                status = CortexStepStatus.PENDING,
                stepCount = 1,
                isCloud = false,
                originInstanceUuid = offlineMacUuid,
                originHostName = "devstation-mac-mini",
            )
            coordinator.conversationSyncStore.upsertSummary(cloudSummary)
            coordinator.conversationSyncStore.upsertSummary(localSummary)

            assertTrue(
                coordinator.canReplayQueuedMessageNow(cascadeId = cloudCascadeId, summary = cloudSummary),
                "Cloud outbox turns must be replayable even while all local Macs are offline",
            )
            assertFalse(
                coordinator.canReplayQueuedMessageNow(cascadeId = localSummary.cascadeId, summary = localSummary),
                "Offline local Mac outbox turns must stay paused while the Mac is offline",
            )

            // Queue a local Mac turn AHEAD of a Cloud turn: replayPendingOutbox must skip the offline Mac entry
            // without starving the Cloud entry!
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-local-1",
                    cascadeId = localSummary.cascadeId,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "Local turn waiting for Mac",
                    workspaceUri = localSummary.workspaceUri,
                    isCloud = false,
                    instanceUuidOverride = offlineMacUuid,
                )
            )
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-cloud-2",
                    cascadeId = cloudCascadeId,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "Cloud turn ready now",
                    workspaceUri = cloudSummary.workspaceUri,
                    isCloud = true,
                )
            )

            val replayResult = coordinator.replayPendingOutbox()
            assertEquals(1, replayResult.replayedCount, "Cloud outbox turn must replay while offline local Mac turn stays queued")
            assertEquals(1, directCloudSendCount)
            assertEquals(listOf("outbox-local-1"), storage.loadPendingOutbox().map { it.id })

            // reconnectNow() in AllHosts must keep Cloud online, refresh Cloud summaries, and return true
            val beforeListConvs = listConversationsCount
            val reconnected = coordinator.reconnectNow()
            assertTrue(reconnected, "reconnectNow() must succeed in AllHosts when Cloud is online")
            assertTrue(listConversationsCount > beforeListConvs, "reconnectNow() must refresh Cloud conversations")
            assertTrue(coordinator.connectionState.value.isCloudOnlyOnline)
            coordinator.close()
        }
    }

    @Test
    fun testCloudRelayBackgroundPreloadWarmsLocalRecentHistoryAndSurvivesOffline() = runTest {
        withContext(Dispatchers.Default) {
            val darkRayUuid = "dark-ray-preload-1"
            val localCid = "local-recent-chat-1"
            val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/cloud-chat-no-preload"
            var localFetchCount = 0
            var cloudFetchCount = 0
            var darkRayStatusCode = 1 // 1 = CONNECTED, 2 = DISCONNECTED

            val engine = MockEngine { request ->
                val url = request.url.toString()
                val body = request.body.toByteArray().decodeToString()
                when {
                    url.contains("aicode.clients6.google.com") -> {
                        if (url.contains("GetConversation")) {
                            cloudFetchCount += 1
                        }
                        respond(
                            content = ByteArray(0),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    url.contains("ApiService/ListInstances") -> respond(
                        content = """[[["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0",true],$darkRayStatusCode,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    url.contains("ApiService/ProxyCommand") -> {
                        val payload = when {
                            body.contains("GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample_app_ai","gitRootUri":"file:///Users/dev/sample_app_ai"}]}"""
                            body.contains("GetAllCascadeTrajectories") -> """{"trajectorySummaries":{"$localCid":{"summary":"Resolving Git Merge Conflicts","stepCount":2,"lastModifiedTime":"2026-12-01T10:00:00Z","status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample_app_ai","branchName":"feat/support_desktop_sync"}]}}}"""
                            body.contains("GetCascadeTrajectorySteps") -> {
                                localFetchCount += 1
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Fix the git merge conflicts"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Resolved both merge conflicts cleanly."}}]}"""
                            }
                            else -> "{}"
                        }
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
                autoPreloadConversations = true,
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$darkRayUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = darkRayUuid,
                relayApiKey = "AI" + "zaSyPRELOADRELAY00000000000000000000",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = false,
            )

            // Seed a Cloud conversation alongside the local Mac conversation and trigger preload on Wi-Fi/normal power.
            coordinator.conversationSyncStore.updateSummaries { current ->
                current + CascadeSummary(
                    cascadeId = cloudCid,
                    title = "Cloud Session",
                    projectSlug = "cloud-repo",
                    workspaceUri = "cloud://cloud-repo",
                    status = CortexStepStatus.DONE,
                    stepCount = 4,
                    isCloud = true,
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                )
            }
            coordinator.scheduleConversationPreload()

            // Wait for background preloader to warm the recent local Mac conversation onto disk.
            for (i in 0 until 80) {
                if (storage.loadSteps(localCid).size >= 2) break
                delay(25L)
            }
            assertEquals(2, storage.loadSteps(localCid).size, "Cloud Relay Wi-Fi preload must cache recent local Mac steps to disk")
            assertEquals(0, cloudFetchCount, "Cloud Relay background preload must never speculatively fetch Cloud conversations")
            assertTrue(localFetchCount >= 1)

            // Now the Mac goes offline -> opening the previously unopened conversation reads disk cache with zero errors!
            darkRayStatusCode = 2
            coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            assertFalse(coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"))

            val fetchCountBeforeOfflineOpen = localFetchCount
            val loadedOffline = coordinator.syncSteps(
                cascadeId = localCid,
                knownStepCount = 2,
                isCloud = false,
                instanceUuidOverride = darkRayUuid,
            )
            assertEquals(2, loadedOffline.size, "Preloaded local history must open offline cleanly")
            assertEquals(fetchCountBeforeOfflineOpen, localFetchCount, "Offline open of cached history must issue 0 dead ProxyCommand calls")
            assertNull(coordinator.chatState.value.stepLoadErrorText)
            coordinator.close()
        }
    }

    @Test
    fun testOfflinePeerSyncStepsProbesListInstancesAndHealsWhenHostReconnects() = runTest {
        withContext(Dispatchers.Default) {
            val onlineMacUuid = "mac-online-peer-1"
            val darkRayUuid = "dark-ray-peer-offline-1"
            val darkRayCid = "dark-ray-uncached-chat-1"
            var darkRayStatusCode = 2 // starts DISCONNECTED
            var listInstancesCalls = 0
            var darkRayProxyStepCalls = 0
            var onlineMacProxyStepCalls = 0

            val engine = MockEngine { request ->
                val url = request.url.toString()
                val body = request.body.toByteArray().decodeToString()
                when {
                    url.contains("aicode.clients6.google.com") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    url.contains("ApiService/ListInstances") -> {
                        listInstancesCalls += 1
                        respond(
                            content = """[[["$onlineMacUuid",["mac-online","2.36.0",true],1,[1740000000,0]],["$darkRayUuid",["mbp01a2b3c-dark-ray","2.36.0",true],$darkRayStatusCode,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("ApiService/ProxyCommand") -> {
                        val payload = when {
                            body.contains("GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/repo","gitRootUri":"file:///Users/dev/repo"}]}"""
                            body.contains("GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                            body.contains("GetCascadeTrajectorySteps") -> {
                                if (body.contains(darkRayUuid)) darkRayProxyStepCalls += 1
                                if (body.contains(onlineMacUuid)) onlineMacProxyStepCalls += 1
                                """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Recovered after reconnect"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded live steps after ListInstances heal."}}]}"""
                            }
                            else -> "{}"
                        }
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$onlineMacUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = onlineMacUuid,
                relayApiKey = "AI" + "zaSyPEERHEAL000000000000000000000000",
                hostName = "mac-online",
                startSummaryStream = false,
            )

            // Seed a cached summary for offline peer dark-ray (uncached steps)
            coordinator.conversationSyncStore.updateSummaries {
                listOf(
                    CascadeSummary(
                        cascadeId = darkRayCid,
                        title = "Resolving Git Merge Conflicts",
                        projectSlug = "sample_app_ai",
                        workspaceUri = "file:///Users/dev/sample_app_ai",
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        isCloud = false,
                        originInstanceUuid = darkRayUuid,
                        originHostName = "mbp01a2b3c-dark-ray",
                        hasResolvedTitle = true,
                    )
                )
            }
            assertFalse(
                coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"),
                "dark-ray must initially be reported offline; instances=${coordinator.connectionState.value.availableRelayInstances}",
            )

            // 1. While dark-ray is still offline, syncSteps short-circuits without sending dead ProxyCommand to dark-ray
            var offlineErr: Throwable? = null
            try {
                coordinator.syncSteps(
                    cascadeId = darkRayCid,
                    knownStepCount = 2,
                    isCloud = false,
                    instanceUuidOverride = darkRayUuid,
                )
            } catch (e: Throwable) {
                offlineErr = e
            }
            assertNotNull(offlineErr, "Uncached offline peer must surface 503 offline status without cross-host failover")
            assertEquals(0, darkRayProxyStepCalls, "Confirmed-offline peer must not receive dead ProxyCommand step calls")
            assertTrue(
                coordinator.chatState.value.stepLoadErrorText.orEmpty().contains("mbp01a2b3c-dark-ray"),
                "Offline guidance should name the offline host; actual=${coordinator.chatState.value.stepLoadErrorText}",
            )

            // 2. dark-ray comes back online -> forceSyncSteps runs live ListInstances probe, heals status, and loads steps!
            darkRayStatusCode = 1
            val listCountBeforeHeal = listInstancesCalls
            val healedSteps = coordinator.forceSyncSteps(
                cascadeId = darkRayCid,
                knownStepCount = 2,
                isCloud = false,
                instanceUuidOverride = darkRayUuid,
            )
            assertTrue(
                listInstancesCalls > listCountBeforeHeal,
                "forceSyncSteps on offline peer must probe live ListInstances (before=$listCountBeforeHeal after=$listInstancesCalls)",
            )
            assertTrue(
                coordinator.isLocalHostOnline(darkRayUuid, "mbp01a2b3c-dark-ray"),
                "dark-ray must flip online after live ListInstances heal; instances=${coordinator.connectionState.value.availableRelayInstances}",
            )
            assertEquals(2, healedSteps.size, "Once ListInstances reports peer online, steps must load seamlessly")
            assertTrue(
                darkRayProxyStepCalls >= 1,
                "Expected ProxyCommand step fetch against reconnected dark-ray (protobuf + JSON fallback), got $darkRayProxyStepCalls",
            )
            assertEquals(0, onlineMacProxyStepCalls, "Peer Mac steps must never fail over to unrelated online Mac")
            assertNull(
                coordinator.chatState.value.stepLoadErrorText,
                "stepLoadErrorText must clear after healed steps load",
            )
            coordinator.close()
        }
    }

    @Test
    fun testProbeHostReachabilityAutoRestoresNilClientAndMigratesSameHostFamilyRotation() = runTest {
        withContext(Dispatchers.Default) {
            val oldUuid = "uuid-rot-old-v2"
            val newUuid = "uuid-rot-new-v2"
            var serverReady = false
            var rotatedToNewSuffix = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (!serverReady) {
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else if (!rotatedToNewSuffix) {
                            respond(
                                content = """[[["$oldUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = """[[["$oldUuid",["devmac01a2-dark-ray","2.36.0",true],2,[1740000000,0]],["$newUuid",["devmac01a2-bright-sky","2.36.0",true],1,[1740000100,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val payload = """{"workspaceInfos":[]}"""
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val secretStore = InMemorySecretStore()
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$oldUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "devmac01a2-dark-ray",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = oldUuid,
                    relayApiKey = "AI" + "zaSyROTATETEST00000000000000000000000",
                )
            )
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secretStore,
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

            // 1. Before any client exists (activeClient() == null), probeHostReachability must auto-restore instead of throwing 503
            assertFalse(coordinator.hasActiveBackendClient())
            serverReady = true
            val restoredProbe = coordinator.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
            )
            assertTrue(restoredProbe.isSelectedHostOnline, "probeHostReachability must auto-restore when activeClient is null")
            assertTrue(coordinator.hasActiveBackendClient(), "activeClient must be populated after auto-restore")
            assertEquals(oldUuid, coordinator.connectionState.value.activeHost?.instanceId)

            // 2. Pin LocalHost scope to oldUuid, then simulate Desktop restart rotating UUID+suffix (dark-ray -> bright-sky)
            coordinator.connectionStore.selectHostScope(
                AgentsHostFilterScope.LocalHost(oldUuid, "devmac01a2-dark-ray")
            )
            rotatedToNewSuffix = true
            val rotatedProbe = coordinator.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
            )
            assertTrue(rotatedProbe.isSelectedHostOnline, "Same-host-family rotation must heal LocalHost scope online")
            assertEquals(newUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertEquals("devmac01a2-bright-sky", coordinator.connectionState.value.activeHost?.hostname)
            assertEquals(
                AgentsHostFilterScope.LocalHost(newUuid, "devmac01a2-bright-sky"),
                coordinator.connectionState.value.selectedHostScope,
                "LocalHost scope must migrate to rotated UUID+hostname",
            )
            assertEquals(
                newUuid,
                secretStore.loadCredentials()?.resolvedInstanceUuid,
                "Saved credentials must persist the rotated UUID",
            )
            coordinator.close()
        }
    }

    @Test
    fun testRestoreSavedSessionStartsForegroundBackoffLoopAfterColdStartFailure() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "uuid-coldfail-v2"
            var failColdStart = true
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (failColdStart) {
                            respond(
                                content = """{"error":{"message":"relay temporarily unavailable"}}""",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val payload = """{"workspaceInfos":[]}"""
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val secretStore = InMemorySecretStore()
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$hostUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "devmac01a2-dark-ray",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = hostUuid,
                    relayApiKey = "AI" + "zaSyCOLDSTART000000000000000000000000",
                )
            )
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secretStore,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = true,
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

            // Cold start fails with HTTP 503 relay outage
            var thrown: Throwable? = null
            try {
                coordinator.restoreSavedSession(startSummaryStream = true)
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull(thrown, "Cold-start failure must propagate")
            failColdStart = false
            val stateAfterFail = coordinator.connectionState.value
            assertTrue(stateAfterFail.hasPairedBackend, "Paired state must be preserved")
            assertTrue(
                stateAfterFail.lifecyclePhase is ConnectionLifecyclePhase.OfflineBackoff,
                "Cold-start failure must enter OfflineBackoff; actual=${stateAfterFail.lifecyclePhase}",
            )
            assertNotNull(
                stateAfterFail.nextReconnectAtEpochMs,
                "OfflineBackoff must publish nextReconnectAtEpochMs for UI countdown",
            )
            coordinator.close()
        }
    }

    @Test
    fun testOfflineLocalHostSkipsGetUserStatusAndModelCatalogProxyCallsAndResetsPoolOnReconnect() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "uuid-offline-meta-guard-v2"
            var userStatusCalls = 0
            var modelConfigCalls = 0
            val createdClients = mutableListOf<AntigravityKmpRpcClient>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val unique = request.url.parameters["\$unique"].orEmpty()
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],2,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") && unique == "GetUserStatus" -> {
                        userStatusCalls += 1
                        respond("", HttpStatusCode.GatewayTimeout)
                    }
                    path.endsWith("/ProxyCommand") && (unique == "GetCascadeModelConfigs" || unique == "GetCascadeModelConfigData" || unique == "GetAvailableModels") -> {
                        modelConfigCalls += 1
                        respond("", HttpStatusCode.GatewayTimeout)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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
                    ).also { createdClients.add(it) }
                },
            )

            // Connect while local Mac is DISCONNECTED (status=2)
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = "AI" + "zaSyMETAGUARD00000000000000000000000",
                hostName = "devmac01a2-dark-ray",
                isRestoringSavedSession = true,
                startSummaryStream = false,
            )
            // Explicit calls while local Mac is offline must skip local ProxyCommand metadata RPCs
            assertNull(coordinator.refreshUserProfile())
            assertNull(coordinator.refreshModelCatalog(forceRefresh = false))
            delay(50)
            assertEquals(0, userStatusCalls, "Offline local host must never fire GetUserStatus ProxyCommand")
            assertEquals(0, modelConfigCalls, "Offline local host must never fire GetCascadeModelConfigs ProxyCommand")

            // Foreground resume and explicit reconnectNow must trigger transport connection pool resets
            val client = createdClients.last()
            val resetsBefore = client.transportPoolResetCount
            coordinator.onForeground()
            assertTrue(
                client.transportPoolResetCount > resetsBefore,
                "onForeground must reset stale HTTP/2 transport connection pool",
            )
            val resetsBeforeReconnect = client.transportPoolResetCount
            coordinator.reconnectNow()
            assertTrue(
                client.transportPoolResetCount > resetsBeforeReconnect,
                "reconnectNow must force-reset stale HTTP/2 transport connection pool",
            )
            coordinator.close()
        }
    }

    @Test
    fun testSubmitStepFeedbackTogglesDispatchesDesktopAndSkipsCloud() = runTest {
        val recordedEvents = mutableListOf<String>()
        val mockEngine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/RecordAnalyticsEvent")) {
                val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                recordedEvents.add(bodyText)
                respond(
                    content = """{}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = """{"ok":true}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "host-feedback-domain",
                hostname = "MacBook Pro",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42123",
            ),
            csrfToken = "csrf-feedback",
            httpClientOverride = HttpClient(mockEngine),
        )
        val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())
        val cid = "cas-feedback-store"
        chatStore.setActiveCascade(cid)
        chatStore.seedCachedSteps(
            cid,
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Explain rate limiting",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Token buckets smooth bursts cleanly.",
                    ),
                ),
            ),
        )

        // 1. Positive click selects POSITIVE and dispatches Desktop RecordAnalyticsEvent
        val r1 = chatStore.submitStepFeedback(
            client = client,
            cascadeId = cid,
            stepIndex = 1,
            feedback = dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            modelName = "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud = false,
        )
        assertEquals(dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE, r1)
        assertEquals(
            dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            chatStore.state.value.feedbackForStep("$cid-1"),
        )
        assertEquals(1, recordedEvents.size)
        assertTrue(recordedEvents[0].contains(""""feedbackKind":"positive""""))

        // 2. Negative click switches selection to NEGATIVE and dispatches updated feedback
        val r2 = chatStore.submitStepFeedback(
            client = client,
            cascadeId = cid,
            stepIndex = 1,
            feedback = dev.antigravity.shared.model.MessageFeedbackKind.NEGATIVE,
            modelName = "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud = false,
        )
        assertEquals(dev.antigravity.shared.model.MessageFeedbackKind.NEGATIVE, r2)
        assertEquals(2, recordedEvents.size)
        assertTrue(recordedEvents[1].contains(""""feedbackKind":"negative""""))

        // 3. Re-clicking NEGATIVE toggles off without sending a redundant RPC
        val r3 = chatStore.submitStepFeedback(
            client = client,
            cascadeId = cid,
            stepIndex = 1,
            feedback = dev.antigravity.shared.model.MessageFeedbackKind.NEGATIVE,
            modelName = "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud = false,
        )
        assertNull(r3)
        assertNull(chatStore.state.value.feedbackForStep("$cid-1"))
        assertEquals(2, recordedEvents.size, "Un-toggling feedback must not dispatch an extra RPC")

        // 4. Cloud conversation updates local state cleanly without sending Desktop-only RPC
        val r4 = chatStore.submitStepFeedback(
            client = client,
            cascadeId = cid,
            stepIndex = 1,
            feedback = dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE,
            isCloud = true,
        )
        assertEquals(dev.antigravity.shared.model.MessageFeedbackKind.POSITIVE, r4)
        assertEquals(2, recordedEvents.size, "Cloud conversations must skip Desktop-only RecordAnalyticsEvent")

        // 5. Reverting before step 1 prunes step 1's stored feedback
        chatStore.revertToStep(client = client, cascadeId = cid, stepIndex = 0)
        assertNull(chatStore.state.value.feedbackForStep("$cid-1"))
    }

    @Test
    fun testNonEmptyNoTitleStepsSettleAndCloudRelaySkipsOversizedPreload() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000099-v2"
            val giantCid = "11111111-2222-4333-8444-555555555674"
            val untitledSmallCid = "11111111-2222-4333-8444-555555555002"
            val validKey = "AI" + "zaSyPRELOADCAP00000000000000000000000"
            val fetchedStepIds = mutableListOf<String>()
            val fetchMutex = Mutex()

            fun extractRequestedCascadeId(rawBody: String): String? {
                if (rawBody.contains(giantCid)) return giantCid
                if (rawBody.contains(untitledSmallCid)) return untitledSmallCid
                val arr = runCatching {
                    kotlinx.serialization.json.Json.parseToJsonElement(rawBody) as? kotlinx.serialization.json.JsonArray
                }.getOrNull() ?: return null
                for (el in arr) {
                    val str = (el as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
                    val decoded = dev.antigravity.shared.protocol.CloudRelayJspbCodec.decodeBase64Flexible(str)
                        ?.decodeToString()
                        .orEmpty()
                    if (decoded.contains(giantCid)) return giantCid
                    if (decoded.contains(untitledSmallCid)) return untitledSmallCid
                }
                return null
            }

            val engine = MockEngine { request ->
                val url = request.url.toString()
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["devstation-mac","2.37.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    url.contains("aicode.clients6.google.com") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val jsonPayload = when {
                            bodyText.contains("GetWorkspaceInfos") ->
                                """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/demo_workspace","displayName":"demo_workspace","activeBranch":"main"}]}"""
                            bodyText.contains("GetAllCascadeTrajectories") ->
                                """{"trajectorySummaries":{
                                    "$giantCid":{"summary":"Large existing conversation","stepCount":674,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-12-03T12:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/demo_workspace"}]},
                                    "$untitledSmallCid":{"stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","lastModifiedTime":"2026-11-15T12:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/demo_workspace"}]}
                                }}"""
                            bodyText.contains("GetCascadeTrajectorySteps") || bodyText.contains("GetCascadeTrajectory") -> {
                                extractRequestedCascadeId(bodyText)?.let { cid ->
                                    fetchMutex.withLock { fetchedStepIds.add(cid) }
                                }
                                // Return non-empty tool-only steps with NO derivable title text to verify settlement
                                """{"steps":[{"stepIndex":0,"type":"CORTEX_STEP_TYPE_VIEW_FILE","status":"CORTEX_STEP_STATUS_DONE","viewFile":{"absolutePathUri":"file:///Users/dev/demo_workspace/README.md"}}]}"""
                            }
                            else -> "{}"
                        }
                        val b64 = ByteString.of(*jsonPayload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = true,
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
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                hostName = "devstation-mac",
                startSummaryStream = false,
            )

            // Wait for the lightweight untitled conversation to be preloaded & settled
            for (i in 0 until 80) {
                if (untitledSmallCid in coordinator.syncState.value.settledEmptyTitleCascadeIds) break
                delay(25L)
            }
            val fetched = fetchMutex.withLock { fetchedStepIds.toList() }
            assertTrue(
                untitledSmallCid in fetched,
                "Lightweight untitled conversation must be preloaded first without waiting behind giant chats",
            )
            assertFalse(
                giantCid in fetched,
                "Oversized 674-step conversation must be skipped by Cloud Relay background preload to avoid head-of-line blocking",
            )
            assertTrue(
                untitledSmallCid in coordinator.syncState.value.settledEmptyTitleCascadeIds,
                "Non-empty steps with no derivable title text must still settle in settledEmptyTitleCascadeIds",
            )
            val settledSummary = coordinator.syncState.value.summaries.first { it.cascadeId == untitledSmallCid }
            assertFalse(coordinator.isSummaryTitleLoading(settledSummary))
            assertEquals("Untitled conversation", coordinator.displayTitleForSummary(settledSummary))

            // Also verify reconcileLiveRunStatus settles non-empty no-title steps directly
            coordinator.conversationSyncStore.resetSettledEmptyTitles()
            assertFalse(untitledSmallCid in coordinator.syncState.value.settledEmptyTitleCascadeIds)
            coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = untitledSmallCid,
                steps = listOf(
                    CascadeStep(
                        cascadeId = untitledSmallCid,
                        stepIndex = 0,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                    ),
                ),
            )
            assertTrue(
                untitledSmallCid in coordinator.syncState.value.settledEmptyTitleCascadeIds,
                "Foreground reconcileLiveRunStatus must settle non-empty no-title idle steps",
            )

            coordinator.close()
        }
    }

    @Test
    fun testAutomationPromptDraftInstantMultiHostSwitchAndOfflineSendBlock() = runTest {
        withContext(Dispatchers.Default) {
            val offlineHostId = "host-mini-offline-01"
            val onlineHostId = "host-mbp-online-02"
            val validKey = "AI" + "zaSyAUTOMATIONDRAFT0000000000000000000"
            var listAutomationsLocalRpcCount = 0

            val mockEngine = MockEngine { request ->
                val url = request.url.toString()
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$offlineHostId",["Mac mini","2.36.0",true],2,[1740000000,0]],["$onlineHostId",["MacBook Pro","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        if (bodyText.contains("GetSidecars") || bodyText.contains("ListProjects")) {
                            listAutomationsLocalRpcCount += 1
                        }
                        val b64 = ByteString.of(*"{}".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("aicode.clients6.google.com") -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val offlineHost = RemoteHostInstance(
                instanceId = offlineHostId,
                hostname = "Mac mini",
                version = "2.36.0",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$offlineHostId",
                isOnline = false,
            )
            val onlineHost = RemoteHostInstance(
                instanceId = onlineHostId,
                hostname = "MacBook Pro",
                version = "2.36.0",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$onlineHostId",
                isOnline = true,
            )
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = offlineHost,
                knownHosts = listOf(offlineHost, onlineHost),
                statusText = "Connected · MacBook Pro",
                isCloudOnline = true,
            )
            coordinator.isVerificationMode = false
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = offlineHostId,
                        name = "Mac mini",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = onlineHostId,
                        name = "MacBook Pro",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                ),
                latencyMs = 24,
                succeededInstanceUuids = listOf(onlineHostId),
                allowCrossHostPromotion = false,
                cloudSucceeded = true,
            )
            coordinator.workspaceStore.seedFixture(
                projects = listOf(
                    ProjectWorkspace(
                        id = "mini-repo",
                        name = "mini-repo",
                        pathDisplay = "~/code/mini-repo",
                        workspaceUri = "file:///Users/dev/code/mini-repo",
                        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                        hostName = "Mac mini",
                        originInstanceUuid = offlineHostId,
                        localProjectId = "lp-mini-1",
                    ),
                    ProjectWorkspace(
                        id = "mbp-repo",
                        name = "mbp-repo",
                        pathDisplay = "~/code/mbp-repo",
                        workspaceUri = "file:///Users/dev/code/mbp-repo",
                        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                        hostName = "MacBook Pro",
                        originInstanceUuid = onlineHostId,
                        localProjectId = "lp-mbp-2",
                    ),
                ),
                automations = emptyList(),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
                selectedProjectId = "mini-repo",
            )

            // 1. In AllHosts scope, opening Create with Prompt prefers the online local host immediately (zero RPCs).
            coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.AllHosts)
            val initialSummaryCount = coordinator.syncState.value.summaries.size
            val autoDraft = coordinator.openAutomationPromptDraft()
            assertEquals(onlineHostId, autoDraft.originInstanceUuid)
            assertEquals("MacBook Pro", autoDraft.originHostName)
            assertEquals("/automation", coordinator.chatState.value.composerWorkflowCommand)
            assertEquals(AntigravityCoreCoordinator.DEFAULT_AUTOMATION_GUIDED_PROMPT, coordinator.chatState.value.draftInputText)
            assertEquals("", coordinator.chatState.value.activeCascadeId)
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertEquals(initialSummaryCount, coordinator.syncState.value.summaries.size)
            assertTrue(coordinator.isPendingDraftTargetHostOnline())

            // 2. Switching draft to offline Mac mini immediately blocks sending without creating orphan summaries.
            coordinator.updatePendingDraftProject("mbp-repo")
            assertEquals("mbp-repo", coordinator.chatState.value.pendingDraftConversation?.projectId)
            coordinator.updatePendingDraftHost(offlineHostId, "Mac mini")
            assertEquals(offlineHostId, coordinator.chatState.value.pendingDraftConversation?.originInstanceUuid)
            assertEquals("Mac mini", coordinator.chatState.value.pendingDraftConversation?.originHostName)
            assertEquals(
                AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                coordinator.chatState.value.pendingDraftConversation?.projectId,
                "Switching target device must reset incompatible project to No Project",
            )
            assertFalse(coordinator.isPendingDraftTargetHostOnline())
            assertNull(
                coordinator.materializePendingDraftForSend("Summarize PRs daily at 9am"),
                "Offline pending draft must refuse to materialize/send",
            )
            assertEquals(initialSummaryCount, coordinator.syncState.value.summaries.size)

            // 3. Switching back to online MacBook Pro immediately re-enables send and binds originInstanceUuid.
            coordinator.updatePendingDraftHost(onlineHostId, "MacBook Pro")
            coordinator.updatePendingDraftProject("mbp-repo")
            assertTrue(coordinator.isPendingDraftTargetHostOnline())
            val materialized = coordinator.materializePendingDraftForSend("Summarize PRs daily at 9am")
            assertNotNull(materialized)
            assertEquals("/automation Summarize PRs daily at 9am", materialized.messageBody)
            assertEquals(onlineHostId, materialized.originInstanceUuid)
            assertEquals("lp-mbp-2", materialized.localProjectId)
            assertNull(coordinator.chatState.value.pendingDraftConversation)
            assertNull(coordinator.chatState.value.composerWorkflowCommand)
            assertEquals(initialSummaryCount + 1, coordinator.syncState.value.summaries.size)

            // 4. Verify listAutomations fast-skips local GetSidecars when Cloud Relay knows the active host is offline.
            val offlineClient = AntigravityKmpRpcClient(
                host = offlineHost,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = offlineHostId,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(mockEngine),
            )
            offlineClient.listRelayInstances()
            listAutomationsLocalRpcCount = 0
            val automations = offlineClient.listAutomations()
            assertTrue(automations.isEmpty())
            assertEquals(
                0,
                listAutomationsLocalRpcCount,
                "listAutomations must skip local GetSidecars/ListProjects when cached relay roster knows host is offline",
            )

            // 5. Verify includeAllOnlineLocalHosts=true queries online peer desktop hosts even when activeHost is offline.
            listAutomationsLocalRpcCount = 0
            offlineClient.listAutomations(includeAllOnlineLocalHosts = true)
            assertTrue(
                listAutomationsLocalRpcCount > 0,
                "listAutomations(includeAllOnlineLocalHosts=true) must query reachable peer desktop hosts",
            )

            coordinator.close()
        }
    }

    @Test
    fun testReplayPendingOutboxMigratesOptimisticAutomationDraftAndTargetsOnlinePeerHost() = runTest {
        withContext(Dispatchers.Default) {
            val offlineHostId = "host-offline-primary"
            val onlinePeerId = "host-online-peer"
            val serverCascadeId = "srv-replayed-auto-1001"
            val validKey = "AI" + "zaSyOUTBOXMIGRATE0000000000000000000"
            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$offlineHostId",["Workstation-A","2.36.0",true],1,[1740000000,0]],["$onlinePeerId",["Workstation-B","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                        val respJson = when {
                            bodyText.contains("StartCascade") -> """{"cascadeId":"$serverCascadeId"}"""
                            bodyText.contains("GetWorkspaceInfos") -> """{"workspaces":[]}"""
                            else -> """{"trajectorySummaries":{}}"""
                        }
                        val b64 = ByteString.of(*respJson.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$offlineHostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            // Primary host goes offline while peer host remains online.
            coordinator.connectionStore.markInstanceOffline(instanceUuid = offlineHostId)
            assertFalse(coordinator.connectionState.value.activeHost?.isOnline == true)
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(onlinePeerId, null))

            // Enqueue an optimistic Create-with-Prompt draft targeted at the online peer host while primary host is offline.
            val optimisticCid = "cas-auto9911"
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-auto-1",
                    cascadeId = optimisticCid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "/automation Summarize daily updates",
                    stepIndex = 0,
                    workspaceUri = "",
                    isCloud = false,
                    instanceUuidOverride = onlinePeerId,
                    isOptimisticDraft = true,
                )
            )
            coordinator.chatStore.setActiveCascade(optimisticCid)

            val replayResult = coordinator.replayPendingOutbox()
            assertEquals(1, replayResult.replayedCount)
            assertEquals(serverCascadeId, replayResult.migratedCascadeIds[optimisticCid])
            assertEquals(serverCascadeId, coordinator.chatState.value.activeCascadeId)

            coordinator.close()
        }
    }

    @Test
    fun testProactiveForegroundCookieRenewalEvery12MinRespectsBackgroundAndNeverWritesSecretStore() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "a1b2c3d4-0001-4000-8000-000000000123-v2"
            val initialKey = "AI" + "zaSyPROACTIVEKEEPALIVE000000000000000"
            val rotatedKey = "AI" + "zaSyPROACTIVEKEEPALIVE999999999999999"
            val observedCookies = mutableListOf<String>()
            var renewalCalls = 0
            var lastRenewalReason: String? = null
            var fakeJarEarliestExpiryMs: Long? = null
            val secretStore = InMemorySecretStore()

            val fakeJar = object : dev.antigravity.shared.platform.LiveCookieProvider {
                override suspend fun readCookieHeader(targetOrigin: String): String =
                    "SAPISID=sap_initial; SID=sid_initial; __Secure-1PSIDTS=ts_initial"

                override suspend fun earliestAuthCookieExpiryEpochMs(targetOrigin: String): Long? =
                    fakeJarEarliestExpiryMs

                override suspend fun renewSessionSilently(
                    originUrl: String,
                    reason: String,
                ): dev.antigravity.shared.platform.SilentCookieRenewalResult {
                    renewalCalls += 1
                    lastRenewalReason = reason
                    val refreshedExpiry = dev.antigravity.shared.protocol.currentTimeMillis() + 24L * 60L * 60_000L
                    fakeJarEarliestExpiryMs = refreshedExpiry
                    return dev.antigravity.shared.platform.SilentCookieRenewalResult(
                        cookieHeader = "SAPISID=sap_initial; SID=sid_initial; __Secure-1PSIDTS=ts_rotated_$renewalCalls",
                        relayApiKey = rotatedKey,
                        authUser = "0",
                        requiresInteractiveSignIn = false,
                        earliestCookieExpiresAtEpochMs = refreshedExpiry,
                    )
                }
            }

            val engine = MockEngine { request ->
                observedCookies += request.headers[HttpHeaders.Cookie].orEmpty()
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["MacBook Pro","2.37.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = ByteString.of(*"{}".encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                secretStore = secretStore,
                liveCookieProvider = fakeJar,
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
            assertEquals(
                AntigravityCoreCoordinator.DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS,
                12L * 60_000L,
                "Default foreground proactive keep-alive interval must be 12 minutes",
            )
            assertEquals(
                AntigravityCoreCoordinator.DEFAULT_COOKIE_EXPIRY_LEAD_TIME_MS,
                60L * 60_000L,
                "Default pre-expiry proactive renewal lead time must be 1 hour",
            )

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=sap_initial; SID=sid_initial; __Secure-1PSIDTS=ts_initial",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = initialKey,
                hostName = "MacBook Pro",
                startSummaryStream = false,
            )
            assertNull(secretStore.loadCredentials()?.sessionCookie, "Initial Cloud Relay save must strip sessionCookie")

            // 1. Immediately after connect (< 12 min), non-forced proactive check is a no-op (0 headless launches)
            val skippedFresh = coordinator.renewCloudSessionIfStale(force = false)
            assertNull(skippedFresh)
            assertEquals(0, renewalCalls)

            // 2. While backgrounded (isNetworkingSuspended == true), even forced proactive renewal MUST be suppressed
            coordinator.onBackground()
            val suppressedBg = coordinator.renewCloudSessionIfStale(force = true)
            assertNull(suppressedBg)
            assertEquals(0, renewalCalls, "Zero background headless WebView activity allowed")

            // 3. Back in foreground: forced renewal updates in-memory client cookie + rotates relayApiKey,
            //    while keeping SecretStore sessionCookie strictly null (browser Cookie Jar single source of truth)
            coordinator.onForeground()
            val renewed = coordinator.renewCloudSessionIfStale(force = true)
            assertNotNull(renewed)
            assertEquals(1, renewalCalls)
            assertEquals("forced-keepalive", lastRenewalReason)
            assertTrue(
                coordinator.connectionStore.activeClient()?.currentSessionCookieHeader()?.contains("__Secure-1PSIDTS=ts_rotated_1") == true,
                "In-memory KMP RPC client must immediately use renewed cookie",
            )
            val persistedAfterRenew = secretStore.loadCredentials()
            assertNotNull(persistedAfterRenew)
            assertNull(persistedAfterRenew.sessionCookie, "Proactive renewal must never persist cookies into SecretStore")
            assertEquals(rotatedKey, persistedAfterRenew.relayApiKey, "Rotated non-cookie relayApiKey should persist")

            // 4. After proactive interval elapses (using 1s test threshold), non-forced call renews proactively
            coordinator.proactiveCookieRenewalIntervalMs = 1_000L
            delay(1_050L)
            val proactive = coordinator.renewCloudSessionIfStale(force = false)
            assertNotNull(proactive)
            assertEquals(2, renewalCalls)
            assertEquals("proactive-keepalive", lastRenewalReason)
            assertTrue(
                coordinator.connectionStore.activeClient()?.currentSessionCookieHeader()?.contains("__Secure-1PSIDTS=ts_rotated_2") == true,
            )
            assertNull(secretStore.loadCredentials()?.sessionCookie)

            // 5. Cookie expiring in > 1h (3h) while fresh (< 12 min) must NOT trigger early renewal
            coordinator.proactiveCookieRenewalIntervalMs = AntigravityCoreCoordinator.DEFAULT_PROACTIVE_COOKIE_RENEWAL_INTERVAL_MS
            coordinator.proactiveExpiryRetryCooldownMs = 1_000L
            delay(1_050L)
            fakeJarEarliestExpiryMs = dev.antigravity.shared.protocol.currentTimeMillis() + 3L * 60L * 60_000L
            assertNull(coordinator.renewCloudSessionIfStale(force = false))
            assertEquals(2, renewalCalls)

            // 6. Cookie expiring within 1 hour (30 min) MUST trigger proactive renewal immediately with reason expiring-within-1h
            fakeJarEarliestExpiryMs = dev.antigravity.shared.protocol.currentTimeMillis() + 30L * 60_000L
            val preExpiry = coordinator.renewCloudSessionIfStale(force = false)
            assertNotNull(preExpiry)
            assertEquals(3, renewalCalls)
            assertEquals("expiring-within-1h", lastRenewalReason)
            assertTrue(
                coordinator.connectionStore.activeClient()?.currentSessionCookieHeader()?.contains("__Secure-1PSIDTS=ts_rotated_3") == true,
            )
            assertNull(secretStore.loadCredentials()?.sessionCookie)

            coordinator.close()
        }
    }

    @Test
    fun createLocalDraftConversationPreservesActiveHostWhenOfflineHostOwnsRecents() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val onlineHost = RemoteHostInstance(
            instanceId = "inst-online-a",
            hostname = "online-mac",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-online-a",
            isOnline = true,
        )
        val offlineHost = RemoteHostInstance(
            instanceId = "inst-offline-b",
            hostname = "offline-mac",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-offline-b",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · online-mac",
        )
        coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.AllHosts)

        val offlineRecents = ProjectWorkspace(
            id = "Recents",
            name = "Recents",
            pathDisplay = "Unassigned · offline-mac",
            workspaceUri = "",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "offline-mac",
            activeBranch = "",
            originInstanceUuid = "inst-offline-b",
        )
        val cloudRecents = ProjectWorkspace(
            id = "cloud:Recents",
            name = "Recents",
            pathDisplay = "Antigravity Cloud · Unassigned",
            workspaceUri = "",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Cloud",
            activeBranch = "",
        )
        val offlineRepo = ProjectWorkspace(
            id = "host:inst-offline-b:sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "offline-mac",
            activeBranch = "main",
            originInstanceUuid = "inst-offline-b",
        )
        val onlineRepo = ProjectWorkspace(
            id = "host:inst-online-a:sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "online-mac",
            activeBranch = "main",
            originInstanceUuid = "inst-online-a",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(offlineRecents, cloudRecents, offlineRepo, onlineRepo),
            summaries = emptyList(),
        )

        // 1. Unscoped "Recents" must NOT resolve to offline-mac's Recents project
        assertNull(coordinator.resolveTargetProjectForDraft(projectSlug = "Recents"))
        val recentsDraftId = coordinator.createLocalDraftConversation(projectSlug = "Recents")
        val recentsDraft = coordinator.syncState.value.summaries.first { it.cascadeId == recentsDraftId }
        assertFalse(recentsDraft.isCloud)
        assertEquals("inst-online-a", recentsDraft.originInstanceUuid)
        assertEquals("online-mac", recentsDraft.originHostName)

        // 2. Same-name repo "sample-svc" resolves to active online-mac, not first-listed offline-mac
        val resolvedSameName = coordinator.resolveTargetProjectForDraft(projectSlug = "sample-svc", isCloud = false)
        assertEquals("host:inst-online-a:sample-svc", resolvedSameName?.id)
        val repoDraftId = coordinator.createLocalDraftConversation(projectSlug = "sample-svc", isCloud = false)
        val repoDraft = coordinator.syncState.value.summaries.first { it.cascadeId == repoDraftId }
        assertEquals("inst-online-a", repoDraft.originInstanceUuid)
        assertEquals("online-mac", repoDraft.originHostName)

        // 3. Blank projectSlug under LocalHost(online-mac) never falls back to offline-mac's project
        coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost("inst-online-a", "online-mac"))
        val blankDraftId = coordinator.createLocalDraftConversation(projectSlug = "")
        val blankDraft = coordinator.syncState.value.summaries.first { it.cascadeId == blankDraftId }
        assertEquals("inst-online-a", blankDraft.originInstanceUuid)
        assertEquals("online-mac", blankDraft.originHostName)

        coordinator.close()
    }

    @Test
    fun testColdStartRestoreDeduplicatesCookieReadAndNegativeCachesRemoteAgentNotAvailable() = runTest {
        withContext(Dispatchers.Default) {
            val secretStore = dev.antigravity.shared.platform.InMemorySecretStore()
            val prefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
            val validKey = "AI" + "zaSyCOLDSTARTCACHEKEY000000000000000"
            val instUuid = "c01d57a7-0001-4000-8000-000000000001-v2"
            secretStore.saveCredentials(
                dev.antigravity.shared.platform.SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/$instUuid",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "MacBook-Dev",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = instUuid,
                    relayApiKey = validKey,
                ),
            )

            var liveCookieReads = 0
            val aicodeCalls = mutableListOf<String>()
            val aicodeMutex = kotlinx.coroutines.sync.Mutex()
            val fakeJar = object : dev.antigravity.shared.platform.LiveCookieProvider {
                override suspend fun readCookieHeader(targetOrigin: String): String? {
                    liveCookieReads += 1
                    return "SAPISID=test_sapisid; SID=test_sid; SIDCC=fresh_sidcc"
                }
                override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) {}
                override suspend fun clearCookies() {}
            }

            // Encode google.rpc.Status { code = 7, message = "remote agents are not available for this account yet [REMOTE_AGENT_NOT_AVAILABLE]" }
            val statusMsgBytes = "remote agents are not available for this account yet [REMOTE_AGENT_NOT_AVAILABLE]".encodeToByteArray()
            val statusProto = byteArrayOf(0x08, 0x07, 0x12, statusMsgBytes.size.toByte()) + statusMsgBytes

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    request.url.host == "aicode.clients6.google.com" -> {
                        aicodeMutex.withLock { aicodeCalls.add(path.substringAfterLast('/')) }
                        respond(
                            content = statusProto,
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                        )
                    }
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instUuid",["MacBook-Dev","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val b64 = """{"workspaces":[],"trajectorySummaries":{}}""".encodeToByteArray().let {
                            okio.ByteString.of(*it).base64()
                        }
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            fun makeStore(): ConnectionDomainStore = ConnectionDomainStore(
                secretStore = secretStore,
                networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
                powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
                preferencesStore = prefs,
                projectionStorage = InMemoryProjectionStorage(),
                liveCookieProvider = fakeJar,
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

            // 1. First cold-start restore reads LiveCookieProvider ONCE (never twice!) and persists 24h negative cache on 403 REMOTE_AGENT_NOT_AVAILABLE
            val store1 = makeStore()
            val hs1 = store1.restoreSavedSession()
            assertNotNull(hs1)
            assertEquals(1, liveCookieReads, "restoreSavedSession must read LiveCookieProvider once instead of double-reading inside connectCloudRelay")
            assertTrue(
                store1.isDirectCloudAccountNegativeCached("https://antigravity.google.com", "0"),
                "Explicit 403 REMOTE_AGENT_NOT_AVAILABLE must persist 24h negative cache even with allowCloudDesktopRelayFallback=false",
            )
            store1.close()

            // 2. Second cold-start restore skips aicode.clients6.google.com completely (0 calls!)
            aicodeMutex.withLock { aicodeCalls.clear() }
            liveCookieReads = 0
            val store2 = makeStore()
            val hs2 = store2.restoreSavedSession()
            assertNotNull(hs2)
            assertEquals(1, liveCookieReads)
            val secondLaunchAicodeCalls = aicodeMutex.withLock { aicodeCalls.toList() }
            assertEquals(
                emptyList(),
                secondLaunchAicodeCalls,
                "Cold-start restore with active REMOTE_AGENT_NOT_AVAILABLE negative cache must skip aicode probes completely",
            )

            // 3. Clearing negative cache (manual Cloud refresh or sign-out) re-enables Cloud probing
            store2.clearDirectCloudNegativeCacheAndResetClient()
            assertFalse(store2.isDirectCloudAccountNegativeCached("https://antigravity.google.com", "0"))
            store2.disconnectAndClearCredentials()
        }
    }

    @Test
    fun testCapabilityNoticeRevisionTracksRepeatedErrorsAndRevertFailureUsesNoticeBanner() = runTest {
        val cid = "cas-revert-notice-test"
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/RevertToCascadeStep")) {
                respond(
                    content = """{"code":"internal","message":"Unknown Error."}""",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val host = RemoteHostInstance(
            instanceId = "host-revert-notice",
            hostname = "devstation-mac",
            version = "2.38.0",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:18799",
            isOnline = true,
        )
        val client = AntigravityKmpRpcClient(
            host = host,
            csrfToken = "test-csrf",
            httpClientOverride = HttpClient(engine),
        )
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val originalSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "First prompt",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "First reply"),
            ),
        )
        coordinator.chatStore.seedFixtureSteps(stepsByCascade = mapOf(cid to originalSteps), questions = emptyList())
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        // 1. Live revert failure rolls back steps and reports via global capabilityNotice (not permanent stepLoadErrorText)
        coordinator.chatStore.revertToStep(client = client, cascadeId = cid, stepIndex = 0)
        assertEquals(2, coordinator.chatState.value.activeSteps.size, "Failed revert must roll back steps")
        assertNull(
            coordinator.chatState.value.stepLoadErrorText,
            "Revert failure should surface via auto-dismissing top notice rather than permanent stepLoadErrorText",
        )
        val firstNotice = assertNotNull(coordinator.capabilityNotice.value)
        assertEquals(firstNotice.message, coordinator.capabilityErrorBanner.value)
        assertTrue(firstNotice.revision > 0L)

        // 2. Posting the exact same error again bumps revision so UI auto-dismiss timer resets cleanly
        coordinator.presentCapabilityNotice(firstNotice.message)
        val secondNotice = assertNotNull(coordinator.capabilityNotice.value)
        assertTrue(secondNotice.revision > firstNotice.revision)

        // 3. Stale auto-dismiss from firstNotice must NOT dismiss secondNotice
        coordinator.dismissCapabilityErrorIfRevision(firstNotice.revision)
        assertEquals(secondNotice, coordinator.capabilityNotice.value)

        // 4. Matching revision auto-dismiss clears both capabilityNotice and capabilityErrorBanner
        coordinator.dismissCapabilityErrorIfRevision(secondNotice.revision)
        assertNull(coordinator.capabilityNotice.value)
        assertNull(coordinator.capabilityErrorBanner.value)

        coordinator.close()
    }

    @Test
    fun testRevertUserMessageRestoresComposerDraftMarksIdleAndRollsBackOnFailure() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-revert-domain-1"
            val recordedRequests = mutableListOf<String>()
            var shouldFail = false
            val mockEngine = MockEngine { req ->
                val path = req.url.encodedPath
                if (path.endsWith("/RevertToCascadeStep")) {
                    recordedRequests.add(req.body.toByteArray().decodeToString())
                    if (shouldFail) {
                        return@MockEngine respond(
                            content = """{"code":"internal","message":"revert failed on host"}""",
                            status = HttpStatusCode.InternalServerError,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                respond(
                    content = """{"metadata":{"revertedUris":[]}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
                secretStore = dev.antigravity.shared.platform.InMemorySecretStore(),
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42424",
                csrfToken = "csrf-test",
                hostName = "MacBook Pro",
                startSummaryStream = false,
            )

            val steps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "First prompt",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "First answer"),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Typo prompt to edit",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 3,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "", thinking = "Searching..."),
                ),
            )
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Revert test",
                    workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = steps.size,
                    projectSlug = "demo",
                ),
            )
            coordinator.chatStore.setActiveCascade(cid)
            coordinator.chatStore.seedCachedSteps(cid, steps)
            coordinator.chatStore.setDraftInputText("unsent draft")

            // 1. Failure rolls back steps, running status, AND restores original draft
            shouldFail = true
            val failOk = coordinator.revertToUserMessage(
                cascadeId = cid,
                userStepIndex = 2,
                conversationOnly = true,
            )
            assertFalse(failOk)
            assertEquals(4, coordinator.chatStore.state.value.stepsByCascadeId[cid]?.size)
            assertEquals("unsent draft", coordinator.chatStore.state.value.draftInputText)
            assertEquals(
                CortexStepStatus.IN_PROGRESS,
                coordinator.syncState.value.summaries.first { it.cascadeId == cid }.status,
            )

            // 2. Success sends stepIndex = 1 (userStepIndex - 1), truncates to 0..1, marks idle, and restores prompt to composer
            shouldFail = false
            val ok = coordinator.revertToUserMessage(
                cascadeId = cid,
                userStepIndex = 2,
                conversationOnly = true,
            )
            assertTrue(ok)
            assertEquals(2, coordinator.chatStore.state.value.stepsByCascadeId[cid]?.size)
            assertEquals(listOf(0, 1), coordinator.chatStore.state.value.stepsByCascadeId[cid]?.map { it.stepIndex })
            assertEquals("Typo prompt to edit", coordinator.chatStore.state.value.draftInputText)
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.syncState.value.summaries.first { it.cascadeId == cid }.status,
            )
            assertTrue(recordedRequests.last().contains("\"stepIndex\":1"))
            assertTrue(recordedRequests.last().contains("\"conversationOnly\":true"))
            coordinator.close()
        }
    }

    @Test
    fun testComposerSlashAndMentionEndToEndWithLiveCustomizationsAndSearchWorkspaceFiles() = runTest {
        withContext(Dispatchers.Default) {
            val capturedSendPayloads = mutableListOf<String>()
            val capturedMutex = Mutex()
            var searchHits = 0
            var returnSearchUnimplemented = false

            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = request.body.toByteArray().decodeToString()
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/ledger-svc","gitBranch":"main"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"cas-prev":{"summary":"Auth Refactor","stepCount":2,"status":"CASCADE_RUN_STATUS_DONE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/ledger-svc","gitBranch":"main"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllPlugins") -> respond(
                        content = """{"code":"unimplemented","message":"not implemented"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCustomizationsCatalog") -> respond(
                        content = """{"skills":[{"name":"go-testing","description":"Table-driven Go tests","scope":"Workspace","isEnabled":true},{"name":"disabled-skill","description":"Should stay hidden","scope":"Workspace","isEnabled":false}],"rules":[{"name":"AGENTS.md","scope":"Workspace","preview":"Simple and safe rules","isActive":true}],"plugins":[{"id":"plugin-github","name":"GitHub","provider":"GitHub","description":"PRs & Issues","isInstalled":true,"isEnabled":true}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SearchFiles") -> respond(
                        content = """{"code":"unimplemented","message":"SearchFiles not supported"}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SearchWorkspaceFiles") -> {
                        searchHits += 1
                        if (returnSearchUnimplemented) {
                            respond(
                                content = """{"code":"unimplemented","message":"SearchWorkspaceFiles not supported"}""",
                                status = HttpStatusCode.NotFound,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """{"recentFiles":[{"path":"middleware/ratelimit.go","displayName":"ratelimit.go","uri":"file:///Users/dev/ledger-svc/middleware/ratelimit.go","isRecent":true}],"files":[{"path":"README.md","displayName":"README.md","uri":"file:///Users/dev/ledger-svc/README.md"}]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/StartCascade") -> respond(
                        content = """{"cascadeId":"cas-live-combo"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SendUserCascadeMessage") -> {
                        capturedMutex.withLock { capturedSendPayloads.add(bodyText) }
                        respond(
                            content = """{"ok":true}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/GetCascadeTrajectorySteps") -> respond(
                        content = """{"steps":[{"stepIndex":0,"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"/plan /grill-me /go-testing Audit auth","items":[{"text":"/plan /grill-me /go-testing Audit auth"},{"item":{"file":{"absoluteUri":"file:///Users/dev/ledger-svc/middleware/ratelimit.go","label":"@ratelimit.go"}}},{"item":{"mention":{"kind":"rule_mention","targetUri":"rule://workspace/AGENTS.md","label":"@rule:AGENTS.md"}}},{"item":{"mention":{"kind":"conversation_mention","targetUri":"cas-prev","label":"@Auth Refactor"}}},{"item":{"mention":{"kind":"plugin_mention","targetUri":"plugin://plugin-github","label":"@GitHub"}}}]}}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = InMemoryPreferencesStore(),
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
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )

            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:8787",
                csrfToken = "csrf-e2e",
                hostName = "MacBook-Pro",
                startSummaryStream = false,
            )
            coordinator.refreshCustomizations()

            // 1. Slash command filtering with live custom skills (enabled shown, disabled excluded, Home vs Chat, Local vs Cloud)
            val homeSlash = coordinator.filteredSlashCommands("/", isRemoteAgent = false, isNewConversation = true)
            assertTrue(homeSlash.any { it.command == "/go-testing" })
            assertFalse(homeSlash.any { it.command == "/disabled-skill" })
            assertFalse(homeSlash.any { it.command == "/compact" })
            assertFalse(homeSlash.any { it.command == "/new" })

            val chatSlash = coordinator.filteredSlashCommands("/", isRemoteAgent = false, isNewConversation = false)
            assertTrue(chatSlash.any { it.command == "/compact" })
            assertTrue(chatSlash.any { it.command == "/new" })

            val cloudSlash = coordinator.filteredSlashCommands("/", isRemoteAgent = true, isNewConversation = false)
            assertFalse(cloudSlash.any { it.command == "/browser" })
            assertTrue(cloudSlash.any { it.command == "/plan" })
            assertTrue(cloudSlash.any { it.command == "/compact" })

            // 2. `@` Mention live host search + candidate building (Local Desktop vs Cloud)
            val hostSearch = coordinator.searchWorkspaceFilesForMention(
                query = "",
                workspaceUri = "file:///Users/dev/ledger-svc",
                isCloudSession = false,
            )
            assertFalse(hostSearch.isHostUnsupported)
            assertEquals(2, hostSearch.files.size)

            val localCandidates = coordinator.filteredMentionCandidates(
                query = "",
                isCloudSession = false,
                workspaceUri = "file:///Users/dev/ledger-svc",
                hostSearchFiles = hostSearch.files,
                activeCascadeId = "",
            )
            val fileCand = localCandidates.first { it.title == "ratelimit.go" }
            val ruleCand = localCandidates.first { it.category == dev.antigravity.shared.model.ContextCandidateCategory.RULES && it.title == "AGENTS.md" }
            val convCand = localCandidates.first { it.category == dev.antigravity.shared.model.ContextCandidateCategory.MENTIONS && it.title == "Auth Refactor" }
            val pluginCand = localCandidates.first { it.category == dev.antigravity.shared.model.ContextCandidateCategory.PLUGINS && it.title == "GitHub" }

            // Cloud session skips SearchWorkspaceFiles and excludes files & plugins
            val hitsBeforeCloud = searchHits
            val cloudSearch = coordinator.searchWorkspaceFilesForMention(
                query = "rate",
                workspaceUri = "cloud://demo/repo",
                isCloudSession = true,
            )
            assertTrue(cloudSearch.files.isEmpty())
            assertEquals(hitsBeforeCloud, searchHits)
            val cloudCandidates = coordinator.filteredMentionCandidates(
                query = "",
                isCloudSession = true,
                workspaceUri = "cloud://demo/repo",
                hostSearchFiles = hostSearch.files,
            )
            assertTrue(cloudCandidates.none { it.category == dev.antigravity.shared.model.ContextCandidateCategory.FILES })
            assertTrue(cloudCandidates.none { it.category == dev.antigravity.shared.model.ContextCandidateCategory.PLUGINS })
            assertTrue(cloudCandidates.any { it.category == dev.antigravity.shared.model.ContextCandidateCategory.RULES })
            assertTrue(cloudCandidates.any { it.category == dev.antigravity.shared.model.ContextCandidateCategory.MENTIONS })

            // 3. Full send + trajectory refresh round-trip with combined `/` chain + all 4 `@` mention chip kinds
            val chips = listOf(fileCand, ruleCand, convCand, pluginCand).map {
                dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(it, "file:///Users/dev/ledger-svc")
            }
            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/ledger-svc",
                projectSlug = "ledger-svc",
                title = "Combo test",
            )
            coordinator.sendMessage(
                cascadeId = draftId,
                message = "/plan /grill-me /go-testing Audit auth",
                workspaceUri = "file:///Users/dev/ledger-svc",
                attachments = chips,
                isOptimisticDraft = true,
            )
            val sentPayload = capturedMutex.withLock { capturedSendPayloads.lastOrNull().orEmpty() }
            assertTrue("/plan /grill-me /go-testing Audit auth" in sentPayload)
            assertTrue("ratelimit.go" in sentPayload)
            assertTrue("\"rule\":{" in sentPayload && "AGENTS.md" in sentPayload, "Expected typed rule mention in payload: $sentPayload")
            assertTrue("\"conversation\":{" in sentPayload && "Auth Refactor" in sentPayload, "Expected typed conversation mention in payload: $sentPayload")
            assertTrue("\"plugin\":{" in sentPayload && "GitHub" in sentPayload, "Expected typed plugin mention in payload: $sentPayload")

            // Sync trajectory steps from backend and verify ALL 4 mention kinds survive JSON decoding
            coordinator.forceSyncSteps("cas-live-combo")
            val syncedSteps = coordinator.chatState.value.stepsByCascadeId["cas-live-combo"].orEmpty()
            assertTrue(syncedSteps.isNotEmpty())
            val syncedMentions = syncedSteps.first().attachedMentions
            assertTrue("@ratelimit.go" in syncedMentions, "Expected @ratelimit.go in $syncedMentions")
            assertTrue("@rule:AGENTS.md" in syncedMentions, "Expected @rule:AGENTS.md in $syncedMentions")
            assertTrue("@Auth Refactor" in syncedMentions, "Expected @Auth Refactor in $syncedMentions")
            assertTrue("@GitHub" in syncedMentions, "Expected @GitHub in $syncedMentions")

            // 4. Unsupported SearchWorkspaceFiles surfaces explicit unsupportedMessage cleanly
            returnSearchUnimplemented = true
            val unsupported = coordinator.searchWorkspaceFilesForMention(
                query = "auth",
                workspaceUri = "file:///Users/dev/ledger-svc",
                isCloudSession = false,
            )
            assertTrue(unsupported.isHostUnsupported)
            assertNotNull(unsupported.unsupportedMessage)

            coordinator.close()
        }
    }

    @Test
    fun testStaleZombieStepsNeverFlipIdleSummaryToRunningAndSparseUpdatesPreserveTail() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val cid = "cas-zombie-idle-regression"
        val nowMs = dev.antigravity.shared.protocol.currentTimeMillis()
        val ninetyFourMinAgoMs = nowMs - 5_653_000L
        val thirtyMinAgoMs = nowMs - 1_800_000L
        val twoMinAgoMs = nowMs - 120_000L

        // 1. Authoritative idle summary with a 94-minute-old zombie IN_PROGRESS thinking step at tail
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Idle chat with zombie step",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.UNSPECIFIED, // CASCADE_RUN_STATUS_IDLE
                stepCount = 2,
                projectSlug = "demo",
            ),
        )
        val zombieSteps = listOf(
            CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = ninetyFourMinAgoMs, userInput = "Fix keyboard"),
            CascadeStep(
                cid,
                1,
                CortexStepType.PLANNER_RESPONSE,
                CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = ninetyFourMinAgoMs,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "", thinking = "Old thought"),
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.seedCachedSteps(cid, zombieSteps)

        val stillRunningWithoutRunStatus = coordinator.conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cid,
            steps = zombieSteps,
            runStatus = null,
            withinOptimisticSendWindow = false,
        )
        assertFalse(stillRunningWithoutRunStatus, "94m-old zombie step must not flip settled IDLE summary to RUNNING")
        assertFalse(coordinator.isCascadeActivelyStreaming(cid), "Chat page must not show Working/Stop for idle summary with stale zombie step")

        // Explicit server CASCADE_RUN_STATUS_IDLE also wins even over a brand-new IN_PROGRESS step
        val freshZombieSteps = listOf(
            CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = nowMs - 5_000L, userInput = "Check"),
            CascadeStep(
                cid,
                1,
                CortexStepType.PLANNER_RESPONSE,
                CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = nowMs - 3_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "", thinking = "Almost done"),
            ),
        )
        val stillRunningOnExplicitIdle = coordinator.conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cid,
            steps = freshZombieSteps,
            runStatus = "CASCADE_RUN_STATUS_IDLE",
            withinOptimisticSendWindow = false,
        )
        assertFalse(stillRunningOnExplicitIdle, "Explicit server CASCADE_RUN_STATUS_IDLE must override lingering IN_PROGRESS step")

        // 2. Buried mid-turn IN_PROGRESS tool step followed by completed DONE replies stays non-streaming
        val fullChat = listOf(
            CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = ninetyFourMinAgoMs, userInput = "Fix bug"),
            CascadeStep(cid, 1, CortexStepType.GENERIC, CortexStepStatus.IN_PROGRESS, createdAtEpochMs = thirtyMinAgoMs, fallbackSummary = "Stuck tool"),
            CascadeStep(cid, 2, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, createdAtEpochMs = twoMinAgoMs, plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload("All green!")),
        )
        coordinator.chatStore.applyLiveSteps(cid, fullChat, isSnapshotComplete = true)
        assertFalse(coordinator.isCascadeActivelyStreaming(cid))

        // 3. Sparse mid-history live update (stepIndex=1 only) MUST preserve existing tail stepIndex=2 (never truncate!)
        val sparseMidUpdate = listOf(
            CascadeStep(cid, 1, CortexStepType.GENERIC, CortexStepStatus.DONE, createdAtEpochMs = thirtyMinAgoMs, fallbackSummary = "Tool finished"),
        )
        coordinator.chatStore.applyLiveSteps(cid, sparseMidUpdate, totalLengthHint = 3, isSnapshotComplete = false)
        val afterSparse = coordinator.chatStore.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(listOf(0, 1, 2), afterSparse.map { it.stepIndex }, "Sparse mid-history update must never drop trailing steps")
        assertEquals("All green!", afterSparse[2].plannerResponse?.response)

        coordinator.close()
    }

    @Test
    fun testSyncStepsResolvesRotatedRelayInstanceUuidByHostFamily() = runTest {
        withContext(Dispatchers.Default) {
            val oldUuid = "inst-rotated-old-uuid"
            val liveUuid = "inst-rotated-live-uuid"
            val cid = "cas-rotated-host-1"
            val mutex = Mutex()
            val requestedTargets = mutableListOf<String>()

            val mockEngine = MockEngine { req ->
                val path = req.url.encodedPath
                val bytes = req.body.toByteArray()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$liveUuid",["mbp01a2b3c-dark-ray","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(bytes.decodeToString()) as kotlinx.serialization.json.JsonArray
                        val targetUuid = (parsed[0] as kotlinx.serialization.json.JsonPrimitive).content
                        val rpcPath = (parsed[1] as kotlinx.serialization.json.JsonPrimitive).content
                        val method = rpcPath.substringAfterLast('/')
                        mutex.withLock { requestedTargets.add("$targetUuid:$method") }
                        if (targetUuid == liveUuid && method == "GetCascadeTrajectorySteps") {
                            val respJson = """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Loaded from rotated live host"}]}}]}"""
                            val b64 = ByteString.of(*respJson.encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val b64 = ByteString.of(*"{}".encodeToByteArray()).base64()
                            respond(
                                content = """["$b64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
                secretStore = dev.antigravity.shared.platform.InMemorySecretStore(),
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$liveUuid",
                sessionCookie = "SAPISID=test-sapisid; __Secure-1PSID=test-sid",
                relayApiKey = "test-relay-api-key",
                startSummaryStream = false,
            )

            // Seed cached summary referencing stale rotated `oldUuid` for the same host family
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Rotated host conversation",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    projectSlug = "sample-svc",
                    isCloud = false,
                    originInstanceUuid = oldUuid,
                    originHostName = "mbp01a2b3c-dark-ray",
                ),
            )

            val loaded = coordinator.syncSteps(
                cascadeId = cid,
                knownStepCount = 1,
                isCloud = false,
                instanceUuidOverride = oldUuid,
            )
            assertEquals(1, loaded.size)
            assertEquals("Loaded from rotated live host", loaded.first().userInput)
            val targets = mutex.withLock { requestedTargets.toList() }
            assertTrue(targets.any { it.startsWith("$liveUuid:") }, "Expected live rotated target $liveUuid, got $targets")
            assertTrue(targets.none { it.startsWith("$oldUuid:") }, "Must NOT route to stale rotated UUID $oldUuid, got $targets")

            coordinator.close()
        }
    }

    @Test
    fun testPhoneSentCascadeMigrationPersistsStepsCleansOrphanAndHydratesSyncOnTap() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val allocatedServerId = "srv-cache-migrated-1"
            val sendStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
            val allowSendFinish = kotlinx.coroutines.CompletableDeferred<Unit>()
            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/StartCascade") -> {
                        respond(
                            content = """{"cascadeId":"$allocatedServerId"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        sendStarted.complete(Unit)
                        allowSendFinish.await()
                        respond(
                            content = "{}",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/GetAllCascadeTrajectories") -> {
                        respond(
                            content = """{"trajectorySummaries":{}}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/GetWorkspaceInfos") -> {
                        respond(
                            content = """{"workspaceInfos":[]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> {
                        respond(
                            content = "{}",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
                powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "tok-cache-test",
                    hostName = "dev-mac",
                    startSummaryStream = false,
                )
                val draftId = coordinator.createLocalDraftConversation(
                    workspaceUri = "file:///Users/dev/sample-svc",
                    projectSlug = "sample-svc",
                    title = "New Conversation",
                )
                val sendJob = launch {
                    coordinator.sendMessage(
                        cascadeId = draftId,
                        message = "Why is chat blank on tap?",
                        workspaceUri = "file:///Users/dev/sample-svc",
                        isOptimisticDraft = true,
                    )
                }
                sendStarted.await()

                // Even BEFORE SendUserCascadeMessage returns, StartCascade allocated the real ID:
                // summary & steps must already be migrated under `allocatedServerId` and orphan removed!
                assertEquals(allocatedServerId, coordinator.chatState.value.activeCascadeId)
                assertTrue(
                    coordinator.syncState.value.summaries.any { it.cascadeId == allocatedServerId },
                    "Summary must migrate to server ID immediately after StartCascade",
                )
                assertTrue(
                    storage.loadSteps(draftId).isEmpty(),
                    "Orphan draft steps must be removed from ProjectionStoragePort",
                )
                val cachedUnderServerId = storage.peekCachedSteps(allocatedServerId)
                assertNotNull(cachedUnderServerId)
                assertEquals("Why is chat blank on tap?", cachedUnderServerId.first().userInput)

                allowSendFinish.complete(Unit)
                sendJob.join()

                // Simulate clearing in-memory chatStore (e.g. after switching/eviction) and tapping back into chat:
                // setActiveCascade must synchronously hydrate from `peekCachedSteps` without flashing isLoadingSteps=true!
                coordinator.chatStore.clear()
                coordinator.chatStore.setActiveCascade(allocatedServerId, markLoadingIfEmpty = true)
                assertFalse(
                    coordinator.chatState.value.isLoadingSteps,
                    "setActiveCascade must not flash loading when ProjectionStoragePort.peekCachedSteps hits",
                )
                assertEquals(
                    "Why is chat blank on tap?",
                    coordinator.chatState.value.activeSteps.firstOrNull()?.userInput,
                )

                // Verify cold-start warmup raises cap to 24 (warming 12 cached conversations cleanly)
                val bulkSummaries = (0 until 12).map { idx ->
                    CascadeSummary(
                        cascadeId = "warm-cid-$idx",
                        title = "Chat $idx",
                        projectSlug = "sample-svc",
                        workspaceUri = "file:///Users/dev/sample-svc",
                        status = CortexStepStatus.DONE,
                        stepCount = 1,
                        updatedAtEpochMs = 1_700_000_000_000L - idx * 1_000L,
                        isPinned = idx == 10,
                        originInstanceUuid = "inst-1",
                        originHostName = "dev-mac",
                    )
                }
                storage.saveHostShards(
                    listOf(
                        HostProjectionShard(
                            hostKey = "host:inst-1",
                            instanceId = "inst-1",
                            hostname = "dev-mac",
                            isCloud = false,
                            summaries = bulkSummaries,
                        )
                    )
                )
                for (idx in 0 until 12) {
                    storage.saveSteps(
                        "warm-cid-$idx",
                        listOf(
                            CascadeStep(
                                cascadeId = "warm-cid-$idx",
                                stepIndex = 0,
                                type = CortexStepType.USER_INPUT,
                                status = CortexStepStatus.DONE,
                                userInput = "Prompt $idx",
                            )
                        ),
                    )
                }
                val coldCoordinator = AntigravityCoreCoordinator(
                    secretStore = InMemorySecretStore(),
                    networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
                    powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
                    preferencesStore = InMemoryPreferencesStore(),
                    projectionStorage = storage,
                    autoPreloadConversations = false,
                    enableForegroundHeartbeatLoop = false,
                )
                try {
                    coldCoordinator.hydrateOfflineCache()
                    assertEquals(
                        "Prompt 10",
                        coldCoordinator.chatState.value.stepsByCascadeId["warm-cid-10"]?.firstOrNull()?.userInput,
                    )
                    assertEquals(
                        "Prompt 11",
                        coldCoordinator.chatState.value.stepsByCascadeId["warm-cid-11"]?.firstOrNull()?.userInput,
                    )
                } finally {
                    coldCoordinator.close()
                }
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testConnectionDomainStorePersistsLearnedStrippedFieldsAcrossColdReconnect() = runTest {
        withContext(Dispatchers.Default) {
            val sharedPrefs = InMemoryPreferencesStore()
            val lock = Mutex()
            var badRequest400Count = 0
            var totalSendCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = ((request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)).decodeToString()
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SendUserCascadeMessage") -> {
                        lock.withLock { totalSendCount += 1 }
                        if ("\"modelConfig\"" in bodyText) {
                            lock.withLock { badRequest400Count += 1 }
                            respond(
                                content = """{"code":"invalid_argument","message":"invalid_argument: unknown field \"modelConfig\""}""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            fun makeCoordinator(): AntigravityCoreCoordinator = AntigravityCoreCoordinator(
                preferencesStore = sharedPrefs,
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

            // Launch 1: learns stripped field and persists it in preferencesStore
            val coord1 = makeCoordinator()
            coord1.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42491",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )
            coord1.sendMessage(
                cascadeId = "cas-persist-strip-1",
                message = "Warm run",
                workspaceUri = "file:///Users/dev/sample-svc",
            )
            assertEquals(1, lock.withLock { badRequest400Count })
            assertEquals(2, lock.withLock { totalSendCount })
            val savedJson = sharedPrefs.getString("antigravity.kmp.strippedFieldsByHost.v1")
            assertNotNull(savedJson)
            assertTrue("modelConfig" in savedJson)
            coord1.close()

            // Launch 2 (fresh coordinator sharing preferencesStore): seeds stripped fields before first send -> 0 HTTP 400s!
            lock.withLock {
                badRequest400Count = 0
                totalSendCount = 0
            }
            val coord2 = makeCoordinator()
            coord2.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42491",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )
            coord2.sendMessage(
                cascadeId = "cas-persist-strip-2",
                message = "Cold relaunch send",
                workspaceUri = "file:///Users/dev/sample-svc",
            )
            assertEquals(0, lock.withLock { badRequest400Count }, "Cold relaunch must skip HTTP 400 retry using persisted stripped fields")
            assertEquals(1, lock.withLock { totalSendCount })
            coord2.close()
        }
    }

    @Test
    fun testLiveStreamPersistenceThrottlesRunningSnapshotsAndPersistsOnIdle() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-stream-throttle-1"
            val backing = InMemoryProjectionStorage()
            val saveLock = Mutex()
            var saveCountForCid = 0
            val countingStorage = object : ProjectionStoragePort by backing {
                override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
                    if (cascadeId == cid) {
                        saveLock.withLock { saveCountForCid += 1 }
                    }
                    backing.saveSteps(cascadeId, steps)
                }
            }

            // 3 rapid RUNNING frames (each with complete step indices) + 1 terminal IDLE frame
            val running1 = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Hello"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"Chunk 1"}}]}}}}""".encodeToByteArray()
            )
            val running2 = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Hello"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"Chunk 1 2"}}]}}}}""".encodeToByteArray()
            )
            val running3 = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Hello"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"Chunk 1 2 3"}}]}}}}""".encodeToByteArray()
            )
            val idleFinal = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Hello"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Final answer"}}]}}}}""".encodeToByteArray()
            )
            val endFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                "{}".encodeToByteArray(),
                flags = dev.antigravity.shared.protocol.ConnectEnvelopeFlags.END_STREAM,
            )

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Throttle check","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> respond(
                        content = running1 + running2 + running3 + idleFinal + endFrame,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = countingStorage,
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42492",
                csrfToken = "test-csrf",
                startSummaryStream = false,
            )

            coordinator.chatStore.setActiveCascade(cid)
            coordinator.startLiveChatStream(cascadeId = cid)

            for (i in 0 until 40) {
                val persisted = backing.loadSteps(cid)
                if (persisted.lastOrNull()?.plannerResponse?.response == "Final answer") break
                delay(50L)
            }
            coordinator.stopLiveChatStream()

            val persistedFinal = backing.loadSteps(cid)
            assertEquals("Final answer", persistedFinal.lastOrNull()?.plannerResponse?.response)
            val totalSaves = saveLock.withLock { saveCountForCid }
            assertTrue(
                totalSaves <= 2,
                "Expected throttled persistence (at most 1 initial + 1 final save) across 4 rapid frames, got $totalSaves",
            )
            coordinator.close()
        }
    }

    @Test
    fun testExplicitNoProjectSelectionPreservedAcrossHostScopeSwitches() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHostA = RemoteHostInstance(
            instanceId = "uuid-host-a",
            hostname = "MacBook-A",
            endpointUrl = "https://antigravity.google.com/r/uuid-host-a",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val localHostB = RemoteHostInstance(
            instanceId = "uuid-host-b",
            hostname = "MacMini-B",
            endpointUrl = "https://antigravity.google.com/r/uuid-host-b",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val repoA = ProjectWorkspace(
            id = "repo-a",
            name = "repo-a",
            pathDisplay = "~/code/repo-a",
            workspaceUri = "file:///Users/dev/code/repo-a",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-A",
            originInstanceUuid = "uuid-host-a",
            activeBranch = "main",
        )
        val repoB = ProjectWorkspace(
            id = "repo-b",
            name = "repo-b",
            pathDisplay = "~/code/repo-b",
            workspaceUri = "file:///Users/dev/code/repo-b",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacMini-B",
            originInstanceUuid = "uuid-host-b",
            activeBranch = "main",
        )
        val cloudRepo = ProjectWorkspace(
            id = "cloud:sample-org/cloud-app",
            name = "sample-org/cloud-app",
            pathDisplay = "Cloud · sample-org/cloud-app",
            workspaceUri = "cloud://sample-org/cloud-app",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            cloudProjectId = "cloud-app-id",
            activeBranch = "main",
        )
        val cloudRecents = ProjectWorkspace(
            id = "cloud:Recents",
            name = "Recents",
            pathDisplay = "Cloud · Recents",
            workspaceUri = "",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "",
        )
        val seededProjects = listOf(repoA, repoB, cloudRepo, cloudRecents)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHostA,
            knownHosts = listOf(localHostA, localHostB),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = seededProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = repoA.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = seededProjects,
            summaries = emptyList(),
        )

        // 1. Named project on Host A switches to Host B's named project when host scope changes
        coordinator.selectHostScope(AgentsHostFilterScope.LocalHost("uuid-host-b", "MacMini-B"))
        assertEquals(repoB.id, coordinator.workspaceStore.state.value.selectedProjectId)

        // 2. Explicit No Project selection survives host scope switches & normalizes cloud:Recents -> Recents
        coordinator.workspaceStore.selectProject("cloud:Recents")
        coordinator.selectHostScope(AgentsHostFilterScope.LocalHost("uuid-host-a", "MacBook-A"))
        assertEquals(
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            coordinator.workspaceStore.state.value.selectedProjectId,
        )
        assertFalse(
            coordinator.isSummaryCloudRuntime(cascadeId = "", summary = null),
            "Explicit No Project under a Local host scope must not be misclassified as Cloud",
        )

        coordinator.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
        assertEquals(
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
            coordinator.workspaceStore.state.value.selectedProjectId,
        )
        assertTrue(
            coordinator.isSummaryCloudRuntime(cascadeId = "", summary = null),
            "Explicit No Project under Antigravity Cloud host scope must route to Cloud",
        )

        // 3. Unset empty selectedProjectId still auto-defaults to a scoped named repo on host switch
        coordinator.workspaceStore.selectProject("")
        coordinator.selectHostScope(AgentsHostFilterScope.LocalHost("uuid-host-a", "MacBook-A"))
        assertEquals(repoA.id, coordinator.workspaceStore.state.value.selectedProjectId)

        coordinator.close()
    }

    @Test
    fun unsentEmptyLocalDraftsAreExcludedFromMentionsCachePersistenceAndDiscardedOnLeave() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val host = RemoteHostInstance(
                instanceId = "inst-draft-clean-1",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/inst-draft-clean-1",
                isOnline = true,
            )
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = host,
                knownHosts = listOf(host),
                statusText = "Connected · dev-mac",
            )
            val persistedSummary = CascadeSummary(
                cascadeId = "server-conv-existing-1",
                title = "Existing Server Session",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/sample-svc",
                branchName = "main",
                status = CortexStepStatus.DONE,
                stepCount = 4,
                isCloud = false,
                originInstanceUuid = "inst-draft-clean-1",
                originHostName = "dev-mac",
                updatedAtEpochMs = 1_700_000_000_000L,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = listOf(
                    ProjectWorkspace(
                        id = "sample-svc",
                        name = "sample-svc",
                        pathDisplay = "/Users/dev/sample-svc",
                        workspaceUri = "file:///Users/dev/sample-svc",
                        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                        hostName = "dev-mac",
                        activeBranch = "main",
                        originInstanceUuid = "inst-draft-clean-1",
                    ),
                ),
                summaries = listOf(persistedSummary),
            )

            // 1. Create an unsent local draft (nothing typed/sent yet)
            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/sample-svc",
                projectSlug = "sample-svc",
                title = "New Conversation",
                isCloud = false,
                originInstanceUuid = "inst-draft-clean-1",
                originHostName = "dev-mac",
            )
            assertTrue(coordinator.isUnsentLocalNewConversation(draftId))

            // 2. Unsent empty draft must NOT appear in @ mention conversation candidates
            val mentionCandidates = coordinator.filteredMentionCandidates(
                query = "",
                isCloudSession = false,
                workspaceUri = "file:///Users/dev/sample-svc",
                activeCascadeId = "",
            )
            assertFalse(
                mentionCandidates.any { it.id == "conv:$draftId" || it.title == "New Conversation" },
                "Unsent empty local draft must not appear in @ mention candidates",
            )
            assertTrue(
                mentionCandidates.any { it.id == "conv:server-conv-existing-1" },
                "Existing server conversation must remain in @ mention candidates",
            )

            // 3. Stale persisted unsent empty local drafts are filtered out on cold cache hydration
            val stalePersistedDraft = CascadeSummary(
                cascadeId = "cascade-new-stale-999",
                title = "New Conversation",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/sample-svc",
                branchName = "main",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 0,
                isCloud = false,
                originInstanceUuid = "inst-draft-clean-1",
                originHostName = "dev-mac",
                updatedAtEpochMs = 1_700_000_005_000L,
            )
            storage.saveHostShards(
                listOf(
                    HostProjectionShard(
                        hostKey = "host:inst-draft-clean-1",
                        instanceId = "inst-draft-clean-1",
                        hostname = "dev-mac",
                        isCloud = false,
                        summaries = listOf(stalePersistedDraft, persistedSummary),
                        projects = emptyList(),
                        updatedAtEpochMs = 1_700_000_005_000L,
                    ),
                ),
            )
            val coldCoordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coldCoordinator.conversationSyncStore.hydrateFromCache()
            assertFalse(
                coldCoordinator.syncState.value.summaries.any { it.cascadeId == "cascade-new-stale-999" },
                "Stale persisted unsent empty local draft must be dropped on hydrateFromCache",
            )
            assertTrue(
                coldCoordinator.syncState.value.summaries.any { it.cascadeId == "server-conv-existing-1" },
            )
            coldCoordinator.close()

            // 4. Discarding abandoned drafts removes unsent draft cleanly while preserving existing summaries
            coordinator.discardUnsentEmptyLocalDrafts()
            assertFalse(
                coordinator.syncState.value.summaries.any { it.cascadeId == draftId },
                "discardUnsentEmptyLocalDrafts must remove abandoned unsent draft summary",
            )
            assertEquals("", coordinator.chatState.value.activeCascadeId)
            assertTrue(
                coordinator.syncState.value.summaries.any { it.cascadeId == "server-conv-existing-1" },
            )

            // 5. Once a draft has a sent user step, it is no longer unsent and survives discardUnsentEmptyLocalDrafts
            val sentDraftId = coordinator.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/sample-svc",
                projectSlug = "sample-svc",
                title = "Fix auth regression",
                isCloud = false,
                originInstanceUuid = "inst-draft-clean-1",
                originHostName = "dev-mac",
            )
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    CascadeStep(
                        cascadeId = sentDraftId,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix auth regression",
                    ),
                ),
            )
            assertFalse(coordinator.isUnsentLocalNewConversation(sentDraftId))
            coordinator.discardUnsentEmptyLocalDrafts()
            assertTrue(
                coordinator.syncState.value.summaries.any { it.cascadeId == sentDraftId },
                "Draft with sent user step must NOT be discarded",
            )

            coordinator.close()
        }
    }

    @Test
    fun testUnansweredUserTurnCacheNeverSkipsZeroRttAndShowsLoadingIndicator() = runTest {
        val cid = "cas-unanswered-cache-1"
        val bareUserStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Investigate layout adaptation",
        )
        val checkpointStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.CHECKPOINT,
            status = CortexStepStatus.DONE,
        )
        val replyStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Here is the adaptation plan."),
        )
        val queuedStep = bareUserStep.copy(isQueuedInOutbox = true)

        assertTrue(CascadeStep.hasUnansweredLatestUserTurn(listOf(bareUserStep)))
        assertTrue(CascadeStep.hasUnansweredLatestUserTurn(listOf(bareUserStep, checkpointStep)))
        assertFalse(CascadeStep.hasUnansweredLatestUserTurn(listOf(bareUserStep, replyStep)))
        assertFalse(CascadeStep.hasUnansweredLatestUserTurn(listOf(queuedStep)))
        assertFalse(CascadeStep.hasUnansweredLatestUserTurn(listOf(bareUserStep.copy(status = CortexStepStatus.CANCELLED))))
        assertTrue(
            CascadeStep.hasUnansweredLatestUserTurn(
                listOf(
                    bareUserStep,
                    replyStep,
                    bareUserStep.copy(stepIndex = 2, userInput = "Follow-up question"),
                ),
            ),
        )

        val storage = InMemoryProjectionStorage()
        storage.saveSteps(cid, listOf(bareUserStep))
        val store = CascadeChatDomainStore(projectionStorage = storage)
        store.setActiveCascade(cid)

        var networkCalls = 0
        var observedLoadingDuringFetch = false
        val engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("/GetCascadeTrajectorySteps")) {
                val ct = req.body.contentType?.toString()
                    ?: req.headers[HttpHeaders.ContentType].orEmpty()
                if (ct.contains("application/proto")) {
                    respond(
                        content = "Unsupported Media Type",
                        status = HttpStatusCode.UnsupportedMediaType,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                } else {
                    networkCalls += 1
                    observedLoadingDuringFetch = store.state.value.isLoadingSteps
                    respond(
                        content = """{
                            "steps": [
                                {"stepIndex": 0, "type": "CORTEX_STEP_TYPE_USER_INPUT", "status": "CORTEX_STEP_STATUS_DONE", "userInput": {"userResponse": "Investigate layout adaptation"}},
                                {"stepIndex": 1, "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "plannerResponse": {"response": "Here is the adaptation plan."}}
                            ]
                        }""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            } else {
                respond("""{}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "local-unanswered-1",
                hostname = "demo-mac",
                endpointUrl = "https://127.0.0.1:42069",
                channel = RemoteConnectionChannel.DIRECT_HOST,
            ),
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(engine),
        )

        // Even when stale summary reports IDLE (UNSPECIFIED) and stepCount == 1 matching the 1-step disk cache,
        // syncSteps must NOT short-circuit via 0-RTT and must keep isLoadingSteps == true while fetching.
        val synced = store.syncSteps(
            client = client,
            cascadeId = cid,
            knownStepCount = 1,
            summaryStatus = CortexStepStatus.UNSPECIFIED,
            forceRefresh = false,
        )
        assertEquals(1, networkCalls, "Unanswered 1-step cache must bypass 0-RTT fast-path and fetch remote steps")
        assertTrue(observedLoadingDuringFetch, "isLoadingSteps must remain true while backfilling unanswered cached user turn")
        assertEquals(2, synced.size)
        assertEquals("Here is the adaptation plan.", synced[1].plannerResponse?.response)
        assertFalse(store.state.value.isLoadingSteps, "isLoadingSteps must reset to false after sync completes")

        // Once the reply is cached, re-entering an idle settled conversation DOES hit 0-RTT with 0 extra calls.
        val cachedHit = store.syncSteps(
            client = client,
            cascadeId = cid,
            knownStepCount = 2,
            summaryStatus = CortexStepStatus.UNSPECIFIED,
            forceRefresh = false,
        )
        assertEquals(1, networkCalls, "Settled answered conversation must still hit 0-RTT cache")
        assertEquals(2, cachedHit.size)
        assertFalse(store.state.value.isLoadingSteps)
    }

    @Test
    fun testSupersededHistoricalInProgressStepDoesNotLockIdleRunIntoWorkingState() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-superseded-bg-step"
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val steps = listOf(
                CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Watch CI"),
                CascadeStep(
                    cid,
                    1,
                    CortexStepType.RUN_COMMAND,
                    CortexStepStatus.IN_PROGRESS,
                    runCommand = RunCommandPayload("cmd-bg", "gh run watch 101", cwd = "~", durationMs = 27_000),
                ),
                CascadeStep(
                    cid,
                    2,
                    CortexStepType.PLANNER_RESPONSE,
                    CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "First CI update."),
                ),
                CascadeStep(
                    cid,
                    3,
                    CortexStepType.PLANNER_RESPONSE,
                    CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Second CI update."),
                ),
            )
            coordinator.chatStore.applyLiveSteps(cid, steps)

            // 1. When server explicitly reports CASCADE_RUN_STATUS_IDLE, superseded historical IN_PROGRESS
            //    must NOT override IDLE into IN_PROGRESS or lock isCascadeActivelyStreaming=true.
            val runningWhenIdle = coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = cid,
                steps = steps,
                runStatus = "CASCADE_RUN_STATUS_IDLE",
            )
            assertFalse(runningWhenIdle)
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.syncState.value.summaries.first { it.cascadeId == cid }.status,
            )
            assertFalse(coordinator.isCascadeActivelyStreaming(cid))

            // 2. When server explicitly reports CASCADE_RUN_STATUS_RUNNING (background task genuinely active),
            //    reconcileLiveRunStatus preserves IN_PROGRESS and isCascadeActivelyStreaming=true.
            val runningWhenActive = coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = cid,
                steps = steps,
                runStatus = "CASCADE_RUN_STATUS_RUNNING",
            )
            assertTrue(runningWhenActive)
            assertEquals(
                CortexStepStatus.IN_PROGRESS,
                coordinator.syncState.value.summaries.first { it.cascadeId == cid }.status,
            )
            assertTrue(coordinator.isCascadeActivelyStreaming(cid))

            coordinator.close()
        }
    }

    @Test
    fun testOutboxAutoBackoffExhaustionPersistsFailedSendAcrossRestartAndRestoresDraftSteps() = runTest {
        withContext(Dispatchers.Default) {
            val diskBlobs = mutableMapOf<String, String>()
            val blobStore = object : SyncFileBlobStore {
                override fun readTextSync(name: String): String? = diskBlobs[name]
                override fun writeTextSync(name: String, content: String) {
                    diskBlobs[name] = content
                }
                override fun deleteSync(name: String) {
                    diskBlobs.remove(name)
                }
                override fun clearAllSync() {
                    diskBlobs.clear()
                }
            }

            var rejectStartCascade = false
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    rejectStartCascade && (path.endsWith("/StartCascade") || path.endsWith("/SendUserCascadeMessage")) ->
                        respond(
                            content = """{"code":"unavailable","message":"host offline"}""",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val storage1 = FileBackedProjectionStorage(blobStore)
            val coordinator1 = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage1,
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
            coordinator1.outboxBackoffDelaysMs = listOf(15L, 15L, 15L, 15L)
            coordinator1.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18992",
                csrfToken = "csrf-backoff-fail",
                hostName = "dev-mac",
                startSummaryStream = false,
            )

            // Simulate host becoming unavailable when user sends a prompt on a fresh optimistic local draft
            rejectStartCascade = true
            val draftId = coordinator1.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/sample-svc",
                projectSlug = "sample-svc",
                title = "New Conversation",
                isCloud = false,
            )
            val outcome = coordinator1.sendMessage(
                cascadeId = draftId,
                message = "Audit offline retry flow",
                workspaceUri = "file:///Users/dev/sample-svc",
                isOptimisticDraft = true,
            )
            assertTrue(outcome.queuedInOutbox, "Transient 503 failure must enqueue in outbox for auto-retry")

            // Wait for 4x exponential-backoff retries to exhaust and promote to persisted Send Failed
            for (i in 0 until 80) {
                if (coordinator1.chatState.value.lastFailedSendByCascadeId[draftId] != null) break
                delay(25L)
            }
            val failed = coordinator1.chatState.value.lastFailedSendByCascadeId[draftId]
            assertNotNull(failed, "Outbox must promote to persisted FailedSendRequest after 4 auto-retries")
            assertEquals(4, failed.attemptCount)
            assertEquals("Audit offline retry flow", failed.message)
            assertTrue(failed.errorMessage.isNotBlank())
            assertTrue(storage1.loadPendingOutbox().isEmpty(), "Exhausted outbox entry must be removed from pending outbox")
            assertTrue(
                storage1.loadFailedSends().any { it.cascadeId == draftId },
                "Failed send must be durably written to disk",
            )
            assertEquals(
                CortexStepStatus.ERROR,
                coordinator1.syncState.value.summaries.firstOrNull { it.cascadeId == draftId }?.status,
            )
            assertFalse(
                coordinator1.isUnsentLocalNewConversation(draftId),
                "Failed local draft must remain visible in drawer with red dot",
            )
            coordinator1.close()

            // Cold restart with fresh RAM & same disk blob store
            val storage2 = FileBackedProjectionStorage(blobStore)
            val coordinator2 = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage2,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coordinator2.hydrateOfflineCache()

            val restoredFailed = coordinator2.chatState.value.lastFailedSendByCascadeId[draftId]
            assertNotNull(restoredFailed, "Persisted FailedSendRequest must survive cold restart")
            assertEquals("Audit offline retry flow", restoredFailed.message)
            assertEquals(4, restoredFailed.attemptCount)

            val restoredSteps = coordinator2.chatState.value.stepsByCascadeId[draftId].orEmpty()
            assertTrue(
                restoredSteps.any { it.type == CortexStepType.USER_INPUT && it.userInput == "Audit offline retry flow" },
                "User bubble for failed local draft must hydrate from disk instead of rendering blank screen",
            )

            // Calling syncSteps for a local cas-* draft must return cached steps rather than emptyList() without network calls
            val failingClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "inst-offline-draft",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:18992",
                    isOnline = false,
                ),
                csrfToken = "csrf-unused",
                httpClientOverride = HttpClient(
                    MockEngine {
                        respond("{}", HttpStatusCode.InternalServerError)
                    },
                ),
            )
            val syncedDraftSteps = coordinator2.chatStore.syncSteps(client = failingClient, cascadeId = draftId)
            failingClient.close()
            assertTrue(
                syncedDraftSteps.any { it.userInput == "Audit offline retry flow" },
                "syncSteps on cas-* draft must load persisted steps from disk",
            )

            // Switching away and returning must keep failed send state & restore stepLoadErrorText
            coordinator2.chatStore.setActiveCascade("other-conv")
            coordinator2.chatStore.setActiveCascade(draftId)
            assertNotNull(coordinator2.chatState.value.lastFailedSendByCascadeId[draftId])
            assertTrue(!coordinator2.chatState.value.stepLoadErrorText.isNullOrBlank())

            // Dismissing/deleting failed send clears red dot, disk record, and orphan local draft
            val removedDraft = coordinator2.dismissFailedSend(draftId)
            assertTrue(removedDraft)
            assertNull(coordinator2.chatState.value.lastFailedSendByCascadeId[draftId])
            assertTrue(storage2.loadFailedSends().isEmpty())
            assertFalse(coordinator2.syncState.value.summaries.any { it.cascadeId == draftId })
            coordinator2.close()
        }
    }

    @Test
    fun testOutboxAutoBackoffRecoversMidRetryAndMigratesDraft() = runTest {
        withContext(Dispatchers.Default) {
            val serverId = "srv-recovered-42"
            val attemptMutex = Mutex()
            var startAttempts = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/StartCascade") -> {
                        val attempt = attemptMutex.withLock {
                            startAttempts += 1
                            startAttempts
                        }
                        if (attempt <= 2) {
                            respond(
                                content = """{"code":"unavailable","message":"temporary network blip"}""",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                content = """{"cascadeId":"$serverId"}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    path.endsWith("/SendUserCascadeMessage") ->
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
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
            coordinator.outboxBackoffDelaysMs = listOf(15L, 15L, 15L, 15L)
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:18993",
                csrfToken = "csrf-backoff-recover",
                hostName = "dev-mac",
                startSummaryStream = false,
            )

            val draftId = coordinator.createLocalDraftConversation(
                workspaceUri = "file:///Users/dev/sample-svc",
                projectSlug = "sample-svc",
                title = "New Conversation",
                isCloud = false,
            )
            val outcome = coordinator.sendMessage(
                cascadeId = draftId,
                message = "Recover during retry",
                workspaceUri = "file:///Users/dev/sample-svc",
                isOptimisticDraft = true,
            )
            assertTrue(outcome.queuedInOutbox)

            for (i in 0 until 80) {
                if (coordinator.chatState.value.lastMigratedCascadeIds[draftId] == serverId) break
                delay(25L)
            }
            assertEquals(serverId, coordinator.chatState.value.lastMigratedCascadeIds[draftId])
            assertEquals(serverId, coordinator.chatState.value.activeCascadeId)
            assertTrue(coordinator.chatState.value.lastFailedSendByCascadeId.isEmpty())
            assertTrue(coordinator.chatState.value.retryingOutboxByCascadeId.isEmpty())
            assertTrue(storage.loadPendingOutbox().isEmpty())
            assertEquals(
                false,
                coordinator.chatState.value.stepsByCascadeId[serverId]?.firstOrNull()?.isQueuedInOutbox,
            )
            coordinator.close()
        }
    }

    @Test
    fun testStaleOutboxEntryPromotedToFailedOnColdStartHydration() = runTest {
        withContext(Dispatchers.Default) {
            val nowMs = 1_750_000_000_000L
            val staleCid = "cas-stale-outbox-1"
            val storage = InMemoryProjectionStorage()
            storage.enqueueOutbox(
                DurableOutboxEntry(
                    id = "outbox-stale-1",
                    cascadeId = staleCid,
                    kind = OutboxPayloadKind.USER_MESSAGE,
                    messageText = "Old offline prompt from hours ago",
                    stepIndex = 0,
                    workspaceUri = "file:///Users/dev/sample-svc",
                    isOptimisticDraft = true,
                    createdAtEpochMs = nowMs - OutboxRetryPolicy.STALE_OUTBOX_TTL_MS - 60_000L,
                    retryCount = 1,
                ),
            )
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coordinator.hydratePersistedDeliveryState(nowMs = nowMs)

            assertTrue(storage.loadPendingOutbox().isEmpty(), "Stale outbox entry must not remain queued for silent replay")
            val failed = coordinator.chatState.value.lastFailedSendByCascadeId[staleCid]
            assertNotNull(failed, "Stale outbox entry must be promoted to explicit failed send on cold restart")
            assertEquals("Old offline prompt from hours ago", failed.message)
            assertTrue(storage.loadFailedSends().any { it.cascadeId == staleCid })
            coordinator.close()
        }
    }

    @Test
    fun testApprovalFailureRollsBackWaitingStepAndPreservesErrorBanner() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-approval-rollback"
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(projectionStorage = storage)
            val waitingStep = CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.WAITING,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-3",
                    commandLine = "git status",
                    proposedCommandLine = "git status",
                    cwd = "/Users/dev/sample-svc",
                ),
                requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                    kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                    permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                        action = "command",
                        target = "git status",
                    ),
                    rawMemberKey = "permission",
                ),
            )
            chatStore.setActiveCascade(cid)
            chatStore.applyLiveSteps(cid, listOf(waitingStep))

            val failingEngine = MockEngine { req ->
                val url = req.url.toString()
                if (url.contains("HandleCascadeUserInteraction")) {
                    respond(
                        content = """{"message":"invalid_argument: trajectory not ready"}""",
                        status = HttpStatusCode.InternalServerError,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"steps":[{"stepIndex":3,"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_WAITING","runCommand":{"commandLine":"git status"}}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "host-rollback",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:42101",
                    isOnline = true,
                ),
                csrfToken = "csrf-1",
                httpClientOverride = HttpClient(failingEngine),
            )

            // 1. Optimistic local flip -> live RPC fails -> step rolls back to WAITING + sets "Approval failed:" banner
            chatStore.resolveWaitingInteractionLocally(cid, stepIndex = 3, approved = true)
            assertEquals(CortexStepStatus.DONE, chatStore.state.value.stepsByCascadeId[cid]?.first()?.status)
            var threw = false
            try {
                chatStore.resolveWaitingInteraction(
                    client = client,
                    cascadeId = cid,
                    stepIndex = 3,
                    decision = dev.antigravity.shared.model.InteractionDecision.AllowOnce,
                    stepOverride = waitingStep,
                )
            } catch (_: Throwable) {
                threw = true
            }
            assertTrue(threw, "Failed approval RPC must propagate error after rollback")
            assertEquals(
                CortexStepStatus.WAITING,
                chatStore.state.value.stepsByCascadeId[cid]?.first()?.status,
                "Failed approval must roll waiting step back to WAITING",
            )
            assertTrue(
                chatStore.state.value.stepLoadErrorText?.startsWith("Approval failed:") == true,
                "Failed approval must surface Approval failed error banner",
            )
            assertFalse(
                chatStore.state.value.isSubmittingApproval(cid, waitingStep),
                "Submitting approval flag must clear after failure",
            )
            assertNotNull(
                chatStore.state.value.approvalFailureMessage(cid, waitingStep),
                "Failed approval must record inline failure message for retry",
            )

            // 2. Subsequent syncSteps while waiting step is still WAITING must NOT wipe the Approval failed banner
            chatStore.syncSteps(client = client, cascadeId = cid, forceRefresh = true)
            assertTrue(
                chatStore.state.value.stepLoadErrorText?.startsWith("Approval failed:") == true,
                "syncSteps must preserve Approval failed banner while step remains WAITING",
            )
            assertNotNull(
                chatStore.state.value.approvalFailureMessage(cid, waitingStep),
                "Inline approval failure message must persist across syncSteps for retry",
            )
            client.close()
        }
    }

    @Test
    fun testSendDuringHistoryLoadingPreservesCachedPrefixAndLoadingIndicator() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "server-conv-loading-send-1"
            // Cold launch: history is on disk but not yet in the synchronous peek cache, so
            // setActiveCascade cannot hydrate it before the user sends.
            val storage = object : ProjectionStoragePort by InMemoryProjectionStorage() {
                override fun peekCachedSteps(cascadeId: String): List<CascadeStep>? = null
            }
            val historicalSteps = listOf(
                CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Initial question"),
                CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "First answer")),
                CascadeStep(cascadeId = cid, stepIndex = 2, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Second question"),
                CascadeStep(cascadeId = cid, stepIndex = 3, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "Second answer")),
            )
            storage.saveSteps(cid, historicalSteps)

            val gate = CompletableDeferred<Unit>()
            val fetchStarted = CompletableDeferred<Unit>()

            val chatStore = CascadeChatDomainStore(projectionStorage = storage)
            chatStore.setActiveCascade(cid, markLoadingIfEmpty = true)

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/SendUserCascadeMessage") -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val ct = request.body.contentType?.toString()
                            ?: request.headers[HttpHeaders.ContentType].orEmpty()
                        if (ct.contains("application/proto")) {
                            respond(
                                content = "Unsupported Media Type",
                                status = HttpStatusCode.UnsupportedMediaType,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        } else {
                            fetchStarted.complete(Unit)
                            gate.await()
                            respond(
                                content = """{"steps":[
                                    {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Initial question"}]}},
                                    {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"First answer"}},
                                    {"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Second question"}]}},
                                    {"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Second answer"}}
                                ]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val host = RemoteHostInstance(
                instanceId = "inst-loading-send",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42100",
                isOnline = true,
            )
            val rpcClient = AntigravityKmpRpcClient(
                host = host,
                csrfToken = "csrf-test",
                httpClientOverride = HttpClient(engine),
            )

            // 1. Send while in-memory steps are empty (loading in progress) for a 4-step conversation
            val outcome = chatStore.sendMessage(
                client = rpcClient,
                cascadeId = cid,
                message = "Follow-up sent during loading",
                knownStepCount = 4,
                isOptimisticDraft = false,
            )
            assertTrue(outcome.dispatchedLive)

            // 2. Persisted disk cache must NOT be clobbered by the single optimistic step
            val persistedAfterSend = storage.loadSteps(cid)
            assertEquals(
                4,
                persistedAfterSend.size,
                "Sending during loading must NOT overwrite disk-cached historical steps with a single optimistic step",
            )
            assertEquals(listOf(4), chatStore.state.value.stepsByCascadeId[cid]?.map { it.stepIndex })

            // 3. Subsequent syncSteps hydrates disk prefix + merges optimistic turn AND keeps isLoadingSteps
            //    accurate while missing history is fetched
            val uncachedStorage = InMemoryProjectionStorage()
            val uncachedStore = CascadeChatDomainStore(projectionStorage = uncachedStorage)
            uncachedStore.setActiveCascade(cid, markLoadingIfEmpty = true)
            uncachedStore.sendMessage(
                client = rpcClient,
                cascadeId = cid,
                message = "Follow-up sent during uncached loading",
                knownStepCount = 4,
                isOptimisticDraft = false,
            )
            val syncJob = launch {
                uncachedStore.syncSteps(
                    client = rpcClient,
                    cascadeId = cid,
                    knownStepCount = 4,
                    summaryStatus = CortexStepStatus.IN_PROGRESS,
                    forceRefresh = true,
                )
            }
            fetchStarted.await()
            assertTrue(
                uncachedStore.state.value.isLoadingSteps,
                "syncSteps must keep isLoadingSteps=true while historical prefix (stepIndex > 0) is still missing",
            )
            gate.complete(Unit)
            syncJob.join()

            val finalSteps = uncachedStore.state.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(5, finalSteps.size, "Historical steps 0..3 and optimistic turn 4 must all be present")
            assertEquals(listOf(0, 1, 2, 3, 4), finalSteps.map { it.stepIndex })
            assertEquals("Follow-up sent during uncached loading", finalSteps.last().userInput)
            assertFalse(uncachedStore.state.value.isLoadingSteps)
            rpcClient.close()
        }
    }

    @Test
    fun persistedProjectSelectionPerScopeRestoresAcrossRestartHostRotationAndDraftCreation() = runTest {
        withContext(Dispatchers.Default) {
            val sharedPrefs = InMemoryPreferencesStore()
            val hostAV1 = RemoteHostInstance(
                instanceId = "uuid-host-a-v1",
                hostname = "MacBook-A",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/uuid-host-a-v1",
                isOnline = true,
            )
            val alphaV1 = ProjectWorkspace(
                id = "alpha-repo",
                name = "alpha-repo",
                pathDisplay = "~/code/alpha-repo",
                workspaceUri = "file:///Users/dev/code/alpha-repo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "MacBook-A",
                activeBranch = "main",
                originInstanceUuid = hostAV1.instanceId,
                localProjectId = "lp-alpha-1",
            )
            val betaV1 = ProjectWorkspace(
                id = "beta-repo",
                name = "beta-repo",
                pathDisplay = "~/code/beta-repo",
                workspaceUri = "file:///Users/dev/code/beta-repo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "MacBook-A",
                activeBranch = "main",
                originInstanceUuid = hostAV1.instanceId,
                localProjectId = "lp-beta-1",
            )
            val cloudApp = ProjectWorkspace(
                id = "cloud:demo/web-app",
                name = "demo/web-app",
                pathDisplay = "Cloud · demo/web-app",
                workspaceUri = "cloud://demo/web-app",
                runtime = ProjectRuntimeTarget.CLOUD,
                hostName = "Antigravity Cloud",
                activeBranch = "main",
                cloudProjectId = "cloud-web-app-id",
            )

            // 1. User explicitly chooses beta-repo on Host A and cloud:demo/web-app on Cloud
            val coord1 = AntigravityCoreCoordinator(
                preferencesStore = sharedPrefs,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coord1.connectionStore.seedVerificationConnection(
                activeHost = hostAV1,
                knownHosts = listOf(hostAV1),
                statusText = "Connected · MacBook-A",
            )
            val scopeAV1 = AgentsHostFilterScope.LocalHost(hostAV1.instanceId, hostAV1.hostname)
            coord1.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = listOf(alphaV1, betaV1, cloudApp),
                summaries = emptyList(),
            )
            coord1.selectHostScope(scopeAV1)
            coord1.selectProjectForCurrentScope(betaV1.id)
            assertEquals(betaV1.id, coord1.workspaceStore.state.value.selectedProjectId)
            assertEquals(betaV1.id, coord1.workspaceStore.persistedProjectIdForScope(scopeAV1))

            coord1.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
            coord1.selectProjectForCurrentScope(cloudApp.id)
            assertEquals(cloudApp.id, coord1.workspaceStore.persistedProjectIdForScope(AgentsHostFilterScope.AntigravityCloud))
            coord1.close()

            // 2. Cold restart: partial cache has only alpha-repo -> temporary fallback must NOT overwrite persisted beta-repo!
            val coord2 = AntigravityCoreCoordinator(
                preferencesStore = sharedPrefs,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val hostAV2 = hostAV1.copy(
                instanceId = "uuid-host-a-v2",
                endpointUrl = "https://antigravity.google.com/r/uuid-host-a-v2",
            )
            val alphaV2 = alphaV1.copy(originInstanceUuid = hostAV2.instanceId)
            val betaV2 = betaV1.copy(originInstanceUuid = hostAV2.instanceId)
            val scopeAV2 = AgentsHostFilterScope.LocalHost(hostAV2.instanceId, hostAV2.hostname)

            coord2.connectionStore.seedVerificationConnection(
                activeHost = hostAV2,
                knownHosts = listOf(hostAV2),
                statusText = "Connected · MacBook-A",
            )
            coord2.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = listOf(alphaV2),
                summaries = emptyList(),
            )
            coord2.selectHostScope(scopeAV2)
            assertEquals(alphaV2.id, coord2.workspaceStore.state.value.selectedProjectId)
            assertTrue(
                coord2.workspaceStore.isUsingFallbackProjectSelection(),
                "Temporary fallback while persisted project is missing must be marked as fallback",
            )
            assertEquals(
                betaV1.id,
                coord2.workspaceStore.persistedProjectIdForScope(scopeAV2),
                "Host UUID rotation with same hostname must still match persisted project without clobbering it",
            )

            // 3. Full live sync arrives with beta-repo -> fallback automatically upgrades back to persisted beta-repo!
            coord2.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = listOf(alphaV2, betaV2, cloudApp),
                summaries = emptyList(),
            )
            coord2.reconcileSelectedProjectForScope(scopeAV2)
            assertEquals(betaV2.id, coord2.workspaceStore.state.value.selectedProjectId)
            assertFalse(coord2.workspaceStore.isUsingFallbackProjectSelection())

            // 4. Switching to Cloud restores persisted cloud:demo/web-app, and back to Host A restores beta-repo
            coord2.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
            assertEquals(cloudApp.id, coord2.workspaceStore.state.value.selectedProjectId)
            coord2.selectHostScope(scopeAV2)
            assertEquals(betaV2.id, coord2.workspaceStore.state.value.selectedProjectId)

            // 5. createLocalDraftConversation(projectSlug = "") honors selectedProjectId (beta-repo, NOT alpha-repo)
            val betaDraftId = coord2.createLocalDraftConversation(workspaceUri = "", projectSlug = "")
            val betaDraft = coord2.syncState.value.summaries.first { it.cascadeId == betaDraftId }
            assertEquals(betaV2.id, betaDraft.projectSlug)
            assertEquals(betaV2.workspaceUri, betaDraft.workspaceUri)
            assertEquals("lp-beta-1", betaDraft.localProjectId)

            // 6. Explicit No Project selection causes blank createLocalDraftConversation to create standalone draft
            coord2.selectProjectForCurrentScope(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
            val noProjDraftId = coord2.createLocalDraftConversation(workspaceUri = "", projectSlug = "")
            val noProjDraft = coord2.syncState.value.summaries.first { it.cascadeId == noProjDraftId }
            assertEquals(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, noProjDraft.projectSlug)
            assertEquals("", noProjDraft.workspaceUri)
            assertNull(noProjDraft.localProjectId)

            coord2.close()
        }
    }

    @Test
    fun testRefreshLatestStepsAndForegroundResumeShowSyncingLatestIndicatorEvenWhileCachedWorking() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "live-activity-resume-1"
            val staleSteps = listOf(
                CascadeStep(
                    stepIndex = 0,
                    cascadeId = cid,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Fix divider styling",
                ),
                CascadeStep(
                    stepIndex = 1,
                    cascadeId = cid,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    plannerResponse = PlannerResponsePayload(
                        thinking = "Inspecting divider...",
                        response = "",
                    ),
                ),
            )
            val freshStepsJson = """
                {
                  "steps": [
                    {
                      "type": "CORTEX_STEP_TYPE_USER_INPUT",
                      "status": "CORTEX_STEP_STATUS_DONE",
                      "userInput": { "items": [{ "text": "Fix divider styling" }] }
                    },
                    {
                      "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                      "status": "CORTEX_STEP_STATUS_DONE",
                      "plannerResponse": { "response": "Fixed the missing divider line." }
                    }
                  ]
                }
            """.trimIndent()

            val gate = CompletableDeferred<Unit>()
            val fetchStarted = CompletableDeferred<Unit>()
            var fetchCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitRootUri":"file:///Users/dev/sample-svc","branchName":"main"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Fix Divider","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        fetchCalls += 1
                        if (!fetchStarted.isCompleted) fetchStarted.complete(Unit)
                        gate.await()
                        respond(
                            content = freshStepsJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = InMemoryPreferencesStore(),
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42100",
                csrfToken = "csrf-tok",
                hostName = "Dev Mac",
                startSummaryStream = false,
            )
            coordinator.chatStore.seedCachedSteps(cid, staleSteps)
            coordinator.chatStore.setActiveCascade(cid)

            // 1. Deep-link / notification tap refresh sets isSyncingLatestSteps=true even while cached steps are IN_PROGRESS
            val refreshJob = launch {
                coordinator.refreshLatestSteps(cascadeId = cid, knownStepCount = 2)
            }
            fetchStarted.await()
            assertTrue(
                coordinator.chatState.value.isSyncingLatestSteps,
                "Expected isSyncingLatestSteps=true while refreshing latest messages on a cached IN_PROGRESS chat",
            )
            assertFalse(
                coordinator.chatState.value.isLoadingSteps,
                "Cached IN_PROGRESS chat must keep isLoadingSteps=false so only the syncing-latest pill displays",
            )

            gate.complete(Unit)
            refreshJob.join()
            assertFalse(
                coordinator.chatState.value.isSyncingLatestSteps,
                "isSyncingLatestSteps must clear promptly once fresh steps land",
            )
            assertEquals(
                "Fixed the missing divider line.",
                coordinator.chatState.value.stepsByCascadeId[cid]?.lastOrNull()?.plannerResponse?.response,
            )
            assertTrue(fetchCalls >= 1)

            // 2. Backgrounding clears any syncing indicator and returning to foreground refreshes cleanly
            coordinator.chatStore.setSyncingLatestSteps(cid, true)
            coordinator.onBackground()
            assertFalse(coordinator.chatState.value.isSyncingLatestSteps)

            coordinator.onForeground()
            assertFalse(
                coordinator.chatState.value.isSyncingLatestSteps,
                "onForeground must leave isSyncingLatestSteps=false after recovery finishes",
            )

            coordinator.close()
        }
    }

    @Test
    fun testComposerDraftsPersistAcrossRestartsAndConversationSwitches() = runTest {
        withContext(Dispatchers.Default) {
            val prefs = InMemoryPreferencesStore()
            val coordinator1 = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = prefs,
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )

            // 1. Home draft & per-conversation drafts are isolated and persisted
            coordinator1.chatStore.setHomeDraftInputText("Investigate checkout timeout ")
            coordinator1.chatStore.setActiveCascade("cas-alpha")
            coordinator1.chatStore.setDraftInputText("Add retry backoff for alpha")
            coordinator1.chatStore.setActiveCascade("v1/6b2f9e0a-1234-5678")
            assertEquals("", coordinator1.chatState.value.draftInputText)
            coordinator1.chatStore.setDraftInputText("Audit cloud job")

            // Switching back restores alpha's exact draft
            coordinator1.chatStore.setActiveCascade("cas-alpha")
            assertEquals("Add retry backoff for alpha", coordinator1.chatState.value.draftInputText)
            coordinator1.close()

            // 2. Cold restart with same KeyValuePreferencesStore restores Home + all conversation drafts
            val coordinator2 = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = prefs,
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            assertEquals("Investigate checkout timeout ", coordinator2.chatState.value.homeDraftInputText)
            coordinator2.chatStore.setActiveCascade("cas-alpha")
            assertEquals("Add retry backoff for alpha", coordinator2.chatState.value.draftInputText)
            // Bare UUID matches persisted `v1/<uuid>` Cloud draft
            coordinator2.chatStore.setActiveCascade("6b2f9e0a-1234-5678")
            assertEquals("Audit cloud job", coordinator2.chatState.value.draftInputText)

            // 3. Sending a message clears that conversation's persisted draft (while preserveDraftInput=true keeps it)
            coordinator2.chatStore.setActiveCascade("cas-alpha")
            coordinator2.chatStore.sendMessage(
                client = null,
                cascadeId = "cas-alpha",
                message = "Background queued send",
                isDeviceNetworkReachable = false,
                preserveDraftInput = true,
            )
            assertEquals("Add retry backoff for alpha", coordinator2.chatState.value.draftInputText)
            coordinator2.chatStore.sendMessage(
                client = null,
                cascadeId = "cas-alpha",
                message = "Add retry backoff for alpha",
                isDeviceNetworkReachable = false,
                preserveDraftInput = false,
            )
            assertEquals("", coordinator2.chatState.value.draftInputText)
            assertEquals("", coordinator2.chatState.value.draftForCascade("cas-alpha"))

            // 4. Deleting a conversation removes its persisted draft
            coordinator2.deleteConversation("v1/6b2f9e0a-1234-5678")
            assertEquals("", coordinator2.chatState.value.draftForCascade("6b2f9e0a-1234-5678"))

            // 5. Verification / demo mode never mutates persisted live drafts
            coordinator2.chatStore.setActiveCascade("cas-keep")
            coordinator2.chatStore.setDraftInputText("Keep before demo")
            coordinator2.enterInteractiveDemoMode()
            coordinator2.chatStore.setHomeDraftInputText("Demo home draft")
            coordinator2.chatStore.setDraftInputText("Demo chat draft")
            coordinator2.close()

            val coordinator3 = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = prefs,
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            assertEquals("Investigate checkout timeout ", coordinator3.chatState.value.homeDraftInputText)
            coordinator3.chatStore.setActiveCascade("cas-keep")
            assertEquals("Keep before demo", coordinator3.chatState.value.draftInputText)

            // 6. LRU cap keeps latest 50 conversations and never evicts Home draft
            for (i in 1..60) {
                coordinator3.chatStore.setActiveCascade("cas-lru-$i")
                coordinator3.chatStore.setDraftInputText("Draft #$i")
            }
            assertEquals(CascadeChatDomainStore.MAX_PERSISTED_CONVERSATION_DRAFTS, coordinator3.chatState.value.draftsByCascadeId.size)
            assertEquals("", coordinator3.chatState.value.draftForCascade("cas-lru-1"))
            assertEquals("Draft #60", coordinator3.chatState.value.draftForCascade("cas-lru-60"))
            assertEquals("Investigate checkout timeout ", coordinator3.chatState.value.homeDraftInputText)

            // 7. Sign-out / disconnect clears persisted drafts cleanly
            coordinator3.disconnectAndClearCredentials()
            assertEquals("", coordinator3.chatState.value.homeDraftInputText)
            assertEquals("", coordinator3.chatState.value.draftInputText)
            assertTrue(coordinator3.chatState.value.draftsByCascadeId.isEmpty())
            assertNull(prefs.getString(CascadeChatDomainStore.KEY_COMPOSER_DRAFTS))
            coordinator3.close()

            // 8. Corrupt JSON payload degrades safely to empty without crashing
            prefs.putString(CascadeChatDomainStore.KEY_COMPOSER_DRAFTS, "{corrupt-json")
            val coordinator4 = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = prefs,
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            assertEquals("", coordinator4.chatState.value.homeDraftInputText)
            assertTrue(coordinator4.chatState.value.draftsByCascadeId.isEmpty())
            coordinator4.close()
        }
    }

    @Test
    fun testComposerDraftPersistenceDebouncesKeystrokesAndFlushesOnSwitchAndClose() = runTest {
        withContext(Dispatchers.Default) {
            var putCalls = 0
            val backing = InMemoryPreferencesStore()
            val countingPrefs = object : dev.antigravity.shared.platform.KeyValuePreferencesStore {
                override fun getString(key: String): String? = backing.getString(key)
                override fun putString(key: String, value: String?) {
                    if (key == CascadeChatDomainStore.KEY_COMPOSER_DRAFTS) {
                        putCalls += 1
                    }
                    backing.putString(key, value)
                }
            }
            val store = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = countingPrefs,
            )
            store.setActiveCascade("cas-typing-lag")
            for (i in 1..10) {
                store.setDraftInputText("Typing fast #$i")
            }
            assertEquals(0, putCalls, "Rapid keystrokes must not synchronously serialize JSON on every character")
            assertEquals("Typing fast #10", store.state.value.draftInputText)

            // Switching conversations flushes the coalesced draft once immediately
            store.setActiveCascade("cas-other")
            assertEquals(1, putCalls, "Switching active cascade must flush pending draft in a single write")

            val reloaded = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = countingPrefs,
            )
            reloaded.setActiveCascade("cas-typing-lag")
            assertEquals("Typing fast #10", reloaded.state.value.draftInputText)

            store.closeDraftPersistence()
            reloaded.closeDraftPersistence()
        }
    }

    @Test
    fun testOptimisticConnectingHidesRawUuidEmitsResolvedHostnameAndHonorsPostConnectHydrationToggle() = runTest {
        withContext(Dispatchers.Default) {
            val rawUuid = "d25a1fd8-86d5-4478-b0aa-112233445566"
            val validKey = "AI" + "zaSyCOORDPERF000000000000000000000000"
            var userStatusCalls = 0
            var observedHostnameDuringConnect: String? = null

            lateinit var coordinator: AntigravityCoreCoordinator
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        respond(
                            content = """[[["$rawUuid",["Studio-Mac","2.36.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val urlStr = request.url.toString()
                        if (urlStr.contains("GetUserStatus")) {
                            userStatusCalls += 1
                        }
                        if (urlStr.contains("GetAllCascadeTrajectories")) {
                            // Capture ConnectionState while handshake is still in-flight after ListInstances
                            observedHostnameDuringConnect = coordinator.connectionState.value.activeHost?.hostname
                        }
                        val payload = """{"workspaces":[],"trajectorySummaries":{}}"""
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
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

            // 1. Optimistic initial pairing must sanitize raw UUID into a clean placeholder
            coordinator.beginOptimisticConnectingSession(
                hostName = rawUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrlString = "https://antigravity.google.com/r/$rawUuid",
                instanceId = rawUuid,
            )
            assertEquals("Antigravity Desktop", coordinator.connectionState.value.activeHost?.hostname)
            assertTrue(coordinator.connectionState.value.hasPairedBackend)
            assertTrue(coordinator.connectionState.value.isConnecting)

            // 2. Cancelling optimistic initial pairing rolls back hasPairedBackend cleanly
            coordinator.cancelPendingConnectionAttempt()
            assertFalse(coordinator.connectionState.value.hasPairedBackend)
            assertFalse(coordinator.connectionState.value.isConnecting)

            // 3. Re-entering optimistic pairing and connecting emits real hostname before ProxyCommand finishes,
            //    and enablePostConnectHydration=false avoids duplicate GetUserStatus RPCs on iOS bridge.
            coordinator.beginOptimisticConnectingSession(
                hostName = rawUuid,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrlString = "https://antigravity.google.com/r/$rawUuid",
                instanceId = rawUuid,
            )
            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$rawUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                startSummaryStream = false,
            )
            assertEquals("Studio-Mac", handshake.resolvedHostname)
            assertEquals("Studio-Mac", observedHostnameDuringConnect, "ConnectionState must resolve real hostname right after ListInstances")
            kotlinx.coroutines.delay(50L)
            assertEquals(0, userStatusCalls, "enablePostConnectHydration=false must not duplicate post-connect metadata RPCs")
            coordinator.close()
        }
    }

    @Test
    fun testHealthyCloudRelayStreamSkips10sLocalFullSyncPollingWhileKeepingCloudAndUnhealthyFallback() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = true
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = "cas-local-running",
                title = "Local build",
                projectSlug = "demo-repo",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 1,
                isCloud = false,
                originInstanceUuid = "dev-workstation-v2",
                originHostName = "dev-workstation",
            ),
        )
        assertTrue(coordinator.hasActiveLiveTasks())
        assertFalse(coordinator.hasActiveCloudLiveTasks())
        assertFalse(
            coordinator.needsActiveLocalFullSyncPolling(
                isRelay = true,
                streamHealthy = true,
                reachableLocalCount = 1,
            ),
            "Healthy Cloud Relay push stream covering <=2 local hosts must not trigger 10s full local GetAllCascadeTrajectories polling",
        )
        assertTrue(
            coordinator.needsActiveLocalFullSyncPolling(
                isRelay = true,
                streamHealthy = false,
                reachableLocalCount = 1,
            ),
            "Unhealthy Cloud Relay stream must fall back to fast active polling",
        )
        assertTrue(
            coordinator.needsActiveLocalFullSyncPolling(
                isRelay = true,
                streamHealthy = true,
                reachableLocalCount = 3,
            ),
            "Multi-host Cloud Relay exceeding the 2-stream cap must keep fast active polling",
        )
        assertTrue(
            coordinator.needsActiveLocalFullSyncPolling(
                isRelay = false,
                streamHealthy = true,
                reachableLocalCount = 1,
            ),
            "Direct LAN host keeps fast active polling",
        )

        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/cas-cloud-running",
                title = "Cloud task",
                projectSlug = "cloud:demo-repo",
                workspaceUri = "cloud://demo-repo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 1,
                isCloud = true,
            ),
        )
        assertTrue(coordinator.hasActiveCloudLiveTasks())
    }

    @Test
    fun testMultiPhotoOptimisticTurnPreservesBothImagesAcrossSyncAndCompactsDiskCache() = runTest {
        val storage = InMemoryProjectionStorage()
        val chatStore = CascadeChatDomainStore(projectionStorage = storage)
        val cid = "cas-photo-persist"
        val p1 = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "p1",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo-1.jpg",
            targetUri = "attachment://photo/p1/photo-1.jpg",
            mimeType = "image/jpeg",
            inlinePayload = "iVBORw0KGgo=",
        )
        val p2 = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "p2",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo-2.jpg",
            targetUri = "attachment://photo/p2/photo-2.jpg",
            mimeType = "image/jpeg",
            inlinePayload = "R0lGODlh",
        )

        chatStore.sendMessage(
            client = null,
            cascadeId = cid,
            message = "Analyze disconnect cause",
            attachments = listOf(p1, p2),
            isDeviceNetworkReachable = false,
            isVerificationMode = false,
        )
        val initialUser = chatStore.state.value.stepsByCascadeId[cid]?.firstOrNull()
        assertNotNull(initialUser)
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg"), initialUser.attachedMedia.map { it.label })

        val remoteTurn1 = listOf(
            CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.CHECKPOINT, status = CortexStepStatus.DONE),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Analyze disconnect cause",
                attachedMentions = emptyList(),
                attachedMedia = emptyList(),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.IN_PROGRESS,
                plannerResponse = PlannerResponsePayload(response = "", thinking = "Investigating..."),
            ),
        )
        chatStore.applyLiveSteps(cid, remoteTurn1)
        val afterFirstSync = chatStore.state.value.stepsByCascadeId[cid].orEmpty().first { it.type == CortexStepType.USER_INPUT }
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg"), afterFirstSync.attachedMedia.map { it.label })
        assertEquals(listOf("iVBORw0KGgo=", "R0lGODlh"), afterFirstSync.attachedMedia.map { it.inlineBase64Data })
        assertTrue("photo-1.jpg" in afterFirstSync.attachedMentions && "photo-2.jpg" in afterFirstSync.attachedMentions)

        // Subsequent remote snapshot after optimistic turn retires still retains both photos
        chatStore.applyLiveSteps(cid, remoteTurn1)
        val afterSecondSync = chatStore.state.value.stepsByCascadeId[cid].orEmpty().first { it.type == CortexStepType.USER_INPUT }
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg"), afterSecondSync.attachedMedia.map { it.label })

        // Persist snapshot compacts huge inline payload on disk ONLY when fetchable remote URI + thumbnail exist
        val hugeInline = "A".repeat(150_000)
        val withRemoteUriAndThumb = listOf(
            CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.CHECKPOINT, status = CortexStepStatus.DONE),
            afterSecondSync.copy(
                attachedMedia = listOf(
                    dev.antigravity.shared.model.StepMediaAttachment(
                        id = "m1",
                        label = "photo-1.jpg",
                        mimeType = "image/jpeg",
                        inlineBase64Data = hugeInline,
                        thumbnailBase64Data = "thumb1=",
                        uri = "file:///Users/dev/.gemini/brain/cas-photo-persist/.user_uploaded/photo-1.jpg",
                    ),
                    dev.antigravity.shared.model.StepMediaAttachment(
                        id = "m2",
                        label = "photo-2.jpg",
                        mimeType = "image/jpeg",
                        inlineBase64Data = "R0lGODlh",
                        thumbnailBase64Data = null,
                        uri = null,
                    ),
                ),
            ),
        )
        chatStore.applyLiveSteps(cid, withRemoteUriAndThumb)
        chatStore.persistLiveStepsSnapshot(cid, withRemoteUriAndThumb)
        val saved = storage.loadSteps(cid).first { it.type == CortexStepType.USER_INPUT }
        assertNull(saved.attachedMedia[0].inlineBase64Data, "Large inline data with remote URI + thumbnail should compact on disk")
        assertEquals("thumb1=", saved.attachedMedia[0].thumbnailBase64Data)
        assertEquals("R0lGODlh", saved.attachedMedia[1].inlineBase64Data, "Attachment without remote URI must keep inline data on disk")
    }

    @Test
    fun testDuplicateMessagePreventionAcross504TimeoutOutboxProbeAndSparseLiveStream() = runTest {
        withContext(Dispatchers.Default) {
            fun varint(v: Int): ByteArray {
                var n = v.toUInt()
                val out = mutableListOf<Byte>()
                while (n > 0x7Fu) {
                    out.add(((n and 0x7Fu) or 0x80u).toByte())
                    n = n shr 7
                }
                out.add((n and 0x7Fu).toByte())
                return out.toByteArray()
            }
            fun lenField(fieldNum: Int, payload: ByteArray): ByteArray =
                varint((fieldNum shl 3) or 2) + varint(payload.size) + payload
            fun varintField(fieldNum: Int, value: Int): ByteArray =
                varint((fieldNum shl 3) or 0) + varint(value)
            fun makeUserStepProto(text: String): ByteArray {
                val uBytes = lenField(1, text.encodeToByteArray())
                return varintField(1, 14) + varintField(4, 3) + lenField(19, uBytes)
            }

            val cid = "srv-dedup-local-1"
            val mutex = Mutex()
            var sendMode = "timeout504"
            val recordedSendBodies = mutableListOf<String>()
            var probeProtoSteps: List<ByteArray> = emptyList()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val payload = mutex.withLock { probeProtoSteps }
                            .fold(ByteArray(0)) { acc, stepBytes -> acc + lenField(1, stepBytes) }
                        respond(
                            content = payload,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        val modeNow = mutex.withLock {
                            recordedSendBodies.add(bodyBytes.decodeToString())
                            sendMode
                        }
                        when (modeNow) {
                            "timeout504" -> respond(
                                content = "ProxyCommand/SendUserCascadeMessage timed out",
                                status = HttpStatusCode.GatewayTimeout,
                            )
                            "transportDrop" -> throw RuntimeException("Software caused connection abort")
                            else -> respond(
                                content = "{}",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayKey, tls ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayKey,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42100",
                csrfToken = "test-csrf",
                hostName = "demo-mac",
                startSummaryStream = false,
            )

            // Seed confirmed server steps [0, 1]
            val step0 = CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Initial question")
            val step1 = CascadeStep(cid, 1, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "Initial reply"))
            coordinator.chatStore.applyLiveSteps(cid, listOf(step0, step1))

            // 1. 504 "ProxyCommand/SendUserCascadeMessage timed out" must NOT queue in Outbox / auto-replay
            val timeoutOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "How to test these features",
                workspaceUri = "file:///Users/dev/sample-svc",
                isCloud = false,
            )
            assertFalse(timeoutOutcome.dispatchedLive)
            assertFalse(timeoutOutcome.queuedInOutbox, "504 ProxyCommand timeout must NOT queue in Outbox for silent auto-replay")
            assertEquals(0, storage.loadPendingOutbox().size)
            assertNotNull(coordinator.chatState.value.lastFailedSendByCascadeId[cid])

            // 2. confirmedServerSteps must exclude unconfirmed optimistic step 2, and sparse PROD_UI
            //    live snapshot [0, 1, 3 (Thought), 4 (real USER_INPUT)] must retire optimistic turn with 0 duplicates
            assertEquals(
                listOf(0, 1),
                coordinator.chatStore.confirmedServerSteps(cid).map { it.stepIndex },
                "confirmedServerSteps must never include unconfirmed local optimistic turns",
            )
            val sparseSnapshot = listOf(
                step0,
                step1,
                CascadeStep(
                    cid,
                    3,
                    CortexStepType.PLANNER_RESPONSE,
                    CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "", thinking = "Evaluating test cases", thinkingDurationSeconds = 16.0),
                ),
                CascadeStep(cid, 4, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "How to test these features"),
            )
            coordinator.chatStore.applyLiveSteps(
                cascadeId = cid,
                steps = sparseSnapshot,
                totalLengthHint = 5,
                isSnapshotComplete = false,
            )
            val stepsAfterSparse = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
            assertEquals(
                1,
                stepsAfterSparse.count { it.type == CortexStepType.USER_INPUT && it.userInput == "How to test these features" },
                "Sparse PROD_UI live update must not leave a duplicate optimistic user bubble",
            )

            // 3. Outbox replay probes server tail for online-dispatched transport drops and skips re-sending
            //    if the prompt already committed past baselineMaxStepIndex
            mutex.withLock {
                recordedSendBodies.clear()
                sendMode = "transportDrop"
            }
            val probeDropOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "Probe dedup prompt",
                workspaceUri = "file:///Users/dev/sample-svc",
                isCloud = false,
            )
            assertTrue(probeDropOutcome.queuedInOutbox)
            assertEquals(1, storage.loadPendingOutbox().size)
            val queuedProbeEntry = storage.loadPendingOutbox().single()
            assertTrue(queuedProbeEntry.wasDispatchedOnline)
            assertEquals(4, queuedProbeEntry.baselineMaxStepIndex)
            assertFalse(queuedProbeEntry.clientMessageId.isNullOrBlank())

            mutex.withLock {
                sendMode = "ok"
                // Server already committed the user prompt at index 5 (baseline + 1)
                probeProtoSteps = listOf(makeUserStepProto("Probe dedup prompt"))
            }
            val replayedDedup = coordinator.replayPendingOutbox()
            assertEquals(1, replayedDedup.replayedCount)
            assertEquals(0, storage.loadPendingOutbox().size)
            assertEquals(
                1,
                mutex.withLock { recordedSendBodies.size },
                "Outbox replay must skip SendUserCascadeMessage when server tail probe confirms prompt already committed",
            )

            // 4. When server probe confirms prompt was NOT committed, replay re-sends using the SAME stable clientMessageId
            mutex.withLock {
                recordedSendBodies.clear()
                probeProtoSteps = emptyList()
                sendMode = "transportDrop"
            }
            val replayDropOutcome = coordinator.sendMessage(
                cascadeId = cid,
                message = "Replay stable id prompt",
                workspaceUri = "file:///Users/dev/sample-svc",
                isCloud = false,
            )
            assertTrue(replayDropOutcome.queuedInOutbox)
            val savedReplayEntry = storage.loadPendingOutbox().single()
            val expectedClientMsgId = savedReplayEntry.clientMessageId
            assertNotNull(expectedClientMsgId)

            mutex.withLock { sendMode = "ok" }
            val replayedReal = coordinator.replayPendingOutbox()
            assertEquals(1, replayedReal.replayedCount)
            assertEquals(0, storage.loadPendingOutbox().size)
            val sentForReplay = mutex.withLock { recordedSendBodies.toList() }
            assertEquals(2, sentForReplay.size, "Initial failed attempt + 1 replay attempt expected")
            assertTrue(
                sentForReplay[0].contains(""""clientMessageId":"$expectedClientMsgId""""),
                "Initial SendUserCascadeMessage payload must carry generated clientMessageId",
            )
            assertTrue(
                sentForReplay[1].contains(""""clientMessageId":"$expectedClientMsgId""""),
                "Outbox replay must reuse the exact persisted clientMessageId for server-side idempotency",
            )

            coordinator.close()
        }
    }

    @Test
    fun testWeakNetworkSummaryStreamDegradesToHttpShortPollingAndSoftOfflineAbsorbsTransientBlip() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "uuid-weak-net-fallback-1"
            val validKey = "AI" + "zaSyWEAKNETFALLBACK000000000000000000"
            val streamShouldFail = MutableStateFlow(true)
            val relayStatusCode = MutableStateFlow(1) // 1 = CONNECTED, 2 = DISCONNECTED
            var streamAttempts = 0
            var proxyWorkspaceCallsAfterConnect = 0
            var connectDone = false

            val engine = MockEngine { request ->
                val url = request.url.toString()
                val body = request.body.toByteArray().decodeToString()
                when {
                    url.contains("ApiService/ListInstances") -> {
                        val code = relayStatusCode.value
                        respond(
                            content = """[[["$hostUuid",["devmac01a2-dark-ray","2.36.0",true],$code,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("ApiService/StreamProxyCommand") -> {
                        streamAttempts += 1
                        if (streamShouldFail.value) {
                            throw IllegalStateException("Simulated weak-network stream drop #$streamAttempts")
                        }
                        val payload = """{"summaries":[]}""".encodeToByteArray()
                        val frame = ByteArray(5 + payload.size)
                        frame[0] = 0
                        frame[1] = ((payload.size ushr 24) and 0xFF).toByte()
                        frame[2] = ((payload.size ushr 16) and 0xFF).toByte()
                        frame[3] = ((payload.size ushr 8) and 0xFF).toByte()
                        frame[4] = (payload.size and 0xFF).toByte()
                        payload.copyInto(frame, destinationOffset = 5)
                        val jspbFrame = """[[1,"$hostUuid",${frame.joinToString(",", "[", "]") { (it.toInt() and 0xFF).toString() }}]]"""
                        respond(
                            content = jspbFrame,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("ApiService/ProxyCommand") -> {
                        if (connectDone && body.contains("GetWorkspaceInfos")) {
                            proxyWorkspaceCallsAfterConnect += 1
                        }
                        val payload = when {
                            body.contains("GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitRootUri":"file:///Users/dev/sample-svc"}]}"""
                            body.contains("GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                            else -> "{}"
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

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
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
            coordinator.streamErrorDebounceMs = 20L
            coordinator.softOfflineConfirmDelayMs = 20L
            coordinator.conversationSyncStore.summaryStreamRetryDelaysMs = longArrayOf(15L, 15L)
            coordinator.conversationSyncStore.summaryStreamDegradedRetryDelayMs = 40L

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                hostName = "devmac01a2-dark-ray",
                startSummaryStream = true,
            )
            connectDone = true
            proxyWorkspaceCallsAfterConnect = 0

            // 1. Repeated non-fatal summary stream drops must degrade to HTTP short-polling fallback
            //    WITHOUT running heavy verifyEndToEnd=true probes or marking the online host offline.
            for (i in 0 until 80) {
                if (coordinator.isUsingShortPollingFallback()) break
                delay(15L)
            }
            assertTrue(
                coordinator.isUsingShortPollingFallback(),
                "3 consecutive non-fatal stream failures must enter HTTP short-polling fallback mode",
            )
            assertTrue(
                coordinator.connectionState.value.isConnected && coordinator.connectionState.value.activeHost?.isOnline == true,
                "Weak-network stream degradation must keep host ONLINE for unary HTTP short-polling",
            )
            assertEquals(
                0,
                proxyWorkspaceCallsAfterConnect,
                "Passive stream drop must NOT trigger heavy verifyEndToEnd GetWorkspaceInfos probes",
            )

            // 2. Soft-offline deferral keeps UI online during a single transient DISCONNECTED blip,
            //    and confirming probe reconciles cleanly.
            relayStatusCode.value = 2
            val deferredProbe = coordinator.probeHostReachabilityInternal(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                deferOfflineTransition = true,
            )
            assertFalse(deferredProbe.isSelectedHostOnline)
            assertTrue(
                coordinator.connectionState.value.isConnected && coordinator.connectionState.value.activeHost?.isOnline == true,
                "Deferred soft-offline probe must NOT flash UI offline before confirmation recheck",
            )

            // Recovery before confirmation keeps host online seamlessly
            relayStatusCode.value = 1
            val recoveredProbe = coordinator.probeHostReachabilityInternal(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                deferOfflineTransition = false,
            )
            assertTrue(recoveredProbe.isSelectedHostOnline)
            assertTrue(coordinator.connectionState.value.isConnected)

            // Confirmed second DISCONNECTED probe commits offline transition cleanly
            relayStatusCode.value = 2
            val confirmedOffline = coordinator.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                deferOfflineTransition = false,
            )
            assertFalse(confirmedOffline.isSelectedHostOnline)
            assertFalse(coordinator.connectionState.value.isConnected)

            // 3. Connection diagnostics report includes transport state & redacts secrets strictly
            coordinator.connectionStore.recordDiagnosticEvent(
                code = "diag-check",
                detail = "SAPISID=secret_val Bearer tok_12345 AI" + "zaSySECRETKEY00000000000000000000000",
            )
            val report = coordinator.connectionDiagnosticsReport()
            assertTrue(report.contains("HTTP Short-Polling Fallback"))
            assertTrue(report.contains("stream-fallback-http-poll"))
            assertFalse(report.contains("secret_val"), "Diagnostics must redact cookies")
            assertFalse(report.contains("tok_12345"), "Diagnostics must redact Bearer tokens")
            assertFalse(report.contains("SECRETKEY"), "Diagnostics must redact API keys")

            // 4. Stopping the summary stream while offline (e.g. iOS mode with enableForegroundHeartbeatLoop=false)
            //    must automatically restart KMP's managed summary stream once the host recovers via probeHostReachability,
            //    and passive refreshAvailableRelayHosts(verifyEndToEnd=false) must absorb a 1-shot DISCONNECTED blip.
            coordinator.stopSummaryStream()
            assertFalse(coordinator.hasActiveSummaryStream())
            relayStatusCode.value = 1
            val recoveredAfterStop = coordinator.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                deferOfflineTransition = false,
            )
            assertTrue(recoveredAfterStop.isSelectedHostOnline)
            assertTrue(
                coordinator.hasActiveSummaryStream(),
                "Recovering online via probeHostReachability must restart a stopped KMP summary stream even when client was retained",
            )

            // Passive refreshAvailableRelayHosts(verifyEndToEnd=false) with soft-offline deferral
            relayStatusCode.value = 2
            val deferredPublicProbe = coordinator.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = false,
                deferOfflineTransition = true,
            )
            assertFalse(deferredPublicProbe.isSelectedHostOnline)
            assertTrue(
                coordinator.connectionState.value.isConnected,
                "Public probeHostReachability(deferOfflineTransition=true) must keep ConnectionState online until confirmation",
            )
            relayStatusCode.value = 1
            val passiveRefresh = coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            assertNotNull(passiveRefresh)
            assertTrue(passiveRefresh.isSelectedHostOnline)
            assertTrue(coordinator.connectionState.value.isConnected)
            assertTrue(coordinator.hasActiveSummaryStream())

            coordinator.close()
        }
    }

    @Test
    fun testPartialSyncWorkspaceOkTrajectoriesTimeoutPreservesCachedSummariesAndDrawerRefreshes() = runTest {
        withContext(Dispatchers.Default) {
        val instanceUuid = "inst-partial-sync-1"
        val hostName = "dev-mac"
        val storage = InMemoryProjectionStorage()
        val cachedSummaries = listOf(
            CascadeSummary(
                cascadeId = "conv-hist-1",
                title = "Historical Architecture Plan",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.DONE,
                stepCount = 12,
                updatedAtEpochMs = 1_740_000_100_000L,
                originInstanceUuid = instanceUuid,
                originHostName = hostName,
            ),
            CascadeSummary(
                cascadeId = "conv-hist-2",
                title = "Historical Bug Fix",
                projectSlug = "other-repo",
                workspaceUri = "file:///Users/dev/other-repo",
                status = CortexStepStatus.DONE,
                stepCount = 8,
                updatedAtEpochMs = 1_740_000_050_000L,
                originInstanceUuid = instanceUuid,
                originHostName = hostName,
            ),
            CascadeSummary(
                cascadeId = "conv-active-3",
                title = "Step Type Design",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 4,
                updatedAtEpochMs = 1_740_000_200_000L,
                originInstanceUuid = instanceUuid,
                originHostName = hostName,
            ),
        )
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:$instanceUuid",
                    instanceId = instanceUuid,
                    hostname = hostName,
                    isCloud = false,
                    summaries = cachedSummaries,
                    projects = listOf(
                        ProjectWorkspace(
                            id = "sample-svc",
                            name = "sample-svc",
                            pathDisplay = "/Users/dev/sample-svc",
                            workspaceUri = "file:///Users/dev/sample-svc",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = hostName,
                            originInstanceUuid = instanceUuid,
                        ),
                        ProjectWorkspace(
                            id = "other-repo",
                            name = "other-repo",
                            pathDisplay = "/Users/dev/other-repo",
                            workspaceUri = "file:///Users/dev/other-repo",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = hostName,
                            originInstanceUuid = instanceUuid,
                        ),
                    ),
                    updatedAtEpochMs = 1_740_000_200_000L,
                ),
            ),
        )

        var failTrajectories = true
        var trajectoriesCallCount = 0
        val mockEngine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$instanceUuid",["$hostName","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val unique = request.url.parameters["\$unique"].orEmpty()
                    val bodyText = request.body.toByteArray().decodeToString()
                    val isTrajectories = unique == "GetAllCascadeTrajectories" || bodyText.contains("GetAllCascadeTrajectories")
                    if (isTrajectories) {
                        trajectoriesCallCount += 1
                        if (failTrajectories) {
                            return@MockEngine respond(
                                content = """[4,"DEADLINE_EXCEEDED"]""",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                        val fullJson = """
                            {
                              "trajectorySummaries": {
                                "conv-hist-1": {"summary":"Historical Architecture Plan","status":"CASCADE_RUN_STATUS_IDLE","stepCount":12,"lastModifiedTime":"2026-04-01T10:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},
                                "conv-hist-2": {"summary":"Historical Bug Fix","status":"CASCADE_RUN_STATUS_IDLE","stepCount":8,"lastModifiedTime":"2026-04-01T09:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/other-repo"}]},
                                "conv-active-3": {"summary":"Step Type Design","status":"CASCADE_RUN_STATUS_RUNNING","stepCount":5,"lastModifiedTime":"2026-04-01T11:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]},
                                "conv-new-4": {"summary":"Freshly Recovered Chat","status":"CASCADE_RUN_STATUS_IDLE","stepCount":2,"lastModifiedTime":"2026-04-01T12:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}
                              }
                            }
                        """.trimIndent()
                        val b64 = okio.ByteString.of(*fullJson.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    } else {
                        val wsJson = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""
                        val b64 = okio.ByteString.of(*wsJson.encodeToByteArray()).base64()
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

        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = storage,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(mockEngine),
                )
            },
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.conversationSyncStore.hydrateFromCache()
        assertEquals(3, coordinator.syncState.value.summaries.size)

        // 1. Handshake when GetWorkspaceInfos succeeds (200) but GetAllCascadeTrajectories times out (504)
        val handshake = coordinator.connectCloudRelay(
            relayUrlString = "https://antigravity.google.com/r/$instanceUuid",
            sessionCookie = "SAPISID=s1; SID=s2",
            relayApiKey = "AI" + "zaSyPartialSyncTestKey012345678901234",
            hostName = hostName,
            startSummaryStream = false,
        )
        assertTrue(handshake.succeededInstanceUuids.contains(instanceUuid), "Host should still be considered reachable via GetWorkspaceInfos")
        assertTrue(
            handshake.effectiveAuthoritativeSummaryInstanceUuids().isEmpty(),
            "Timed-out GetAllCascadeTrajectories must NOT be marked authoritative for summary eviction",
        )
        assertFalse(handshake.initialSyncCompleted, "Incomplete summary fetch must leave initialSyncCompleted=false")

        // Wait for any background postConnectSyncJob launched for initialSyncCompleted=false to finish while still failing
        val settleDeadline = dev.antigravity.shared.protocol.currentTimeMillis() + 5_000L
        while (dev.antigravity.shared.protocol.currentTimeMillis() < settleDeadline &&
            (trajectoriesCallCount < 2 || coordinator.syncState.value.isRefreshing)
        ) {
            delay(20L)
        }

        // All 3 cached historical conversations & disk shard must stay intact (zero wipe!)
        val idsAfterPartial = coordinator.syncState.value.summaries.map { it.cascadeId }.toSet()
        assertEquals(setOf("conv-hist-1", "conv-hist-2", "conv-active-3"), idsAfterPartial)
        assertTrue(coordinator.syncState.value.hasIncompleteSummarySync)
        val shardAfterPartial = storage.loadAllHostShards().first { it.hostKey == "host:$instanceUuid" }
        assertEquals(3, shardAfterPartial.summaries.size, "Disk cache shard must never be overwritten with wiped list")

        // 2. Opening the drawer immediately triggers a refresh (bypassing the 60s idle interval) once trajectories recover
        val callsBeforeDrawer = trajectoriesCallCount
        failTrajectories = false
        val didRefresh = coordinator.refreshConversationsForDrawerIfNeeded(minIntervalMs = 60_000L)
        assertTrue(didRefresh, "Opening drawer with hasIncompleteSummarySync=true must immediately refresh")
        val idsAfterRecovery = coordinator.syncState.value.summaries.map { it.cascadeId }.toSet()
        assertEquals(setOf("conv-hist-1", "conv-hist-2", "conv-active-3", "conv-new-4"), idsAfterRecovery)
        assertFalse(coordinator.syncState.value.hasIncompleteSummarySync)

        // 3. Re-opening drawer immediately after a complete sync is throttled
        val secondRefresh = coordinator.refreshConversationsForDrawerIfNeeded(minIntervalMs = 60_000L)
        assertFalse(secondRefresh, "Freshly synced drawer open within minIntervalMs should be throttled")
        assertTrue(trajectoriesCallCount > callsBeforeDrawer)
        coordinator.close()
        }
    }

    @Test
    fun testForkConversationSeedsPrefixStepsStubSummaryAndSurfacesWarnings() = runTest {
        withContext(Dispatchers.Default) {
            var recordedForkBody: String? = null
            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitBranch":"main"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"cas-orig":{"summary":"API Design","stepCount":4,"status":"CASCADE_RUN_STATUS_DONE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc","gitBranch":"main"}]}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/ForkConversation") -> {
                        recordedForkBody = request.body.toByteArray().decodeToString()
                        respond(
                            content = """{"newCascadeId":"cas-fork-42","newWorkspaceUri":"file:///Users/dev/sample-svc-wt","newWorkspaceName":"sample-svc-wt","forkedAtStepIndex":1,"warnings":["Worktree created from HEAD."]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                secretStore = InMemorySecretStore(),
                preferencesStore = InMemoryPreferencesStore(),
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
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:8788",
                csrfToken = "csrf-fork-domain",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    "cas-orig" to listOf(
                        CascadeStep(cascadeId = "cas-orig", stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Draft schema"),
                        CascadeStep(
                            cascadeId = "cas-orig",
                            stepIndex = 1,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "Here is the schema."),
                        ),
                        CascadeStep(cascadeId = "cas-orig", stepIndex = 2, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Follow-up"),
                        CascadeStep(
                            cascadeId = "cas-orig",
                            stepIndex = 3,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "Later turn."),
                        ),
                    ),
                ),
                questions = emptyList(),
            )

            val result = coordinator.forkConversation(
                cascadeId = "cas-orig",
                forkAtStepIndex = 1,
                target = dev.antigravity.shared.model.ForkConversationTarget.NEW_WORKTREE,
            )
            assertNotNull(result)
            assertEquals("cas-fork-42", result.newCascadeId)
            assertEquals(1, result.forkedAtStepIndex)
            assertTrue(recordedForkBody.orEmpty().contains("\"targetForkWorkspace\":\"FORK_TARGET_NEW_WORKTREE\""))
            assertTrue(recordedForkBody.orEmpty().contains("\"forkAtStepIndex\":1"))

            // Prefix steps up to stepIndex 1 are pre-seeded under newCascadeId
            val seeded = coordinator.chatState.value.stepsByCascadeId["cas-fork-42"].orEmpty()
            assertEquals(listOf(0, 1), seeded.map { it.stepIndex })
            assertTrue(seeded.all { it.cascadeId == "cas-fork-42" })

            // Optimistic summary stub is inserted immediately and warnings surfaced
            val stub = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == "cas-fork-42" }
            assertNotNull(stub)
            assertEquals("sample-svc-wt", stub.projectSlug)
            assertEquals("file:///Users/dev/sample-svc-wt", stub.workspaceUri)
            assertEquals("Worktree created from HEAD.", coordinator.chatState.value.forkWarningText)
            assertFalse(coordinator.chatState.value.isForkingConversation)

            coordinator.dismissForkWarning()
            assertNull(coordinator.chatState.value.forkWarningText)
            coordinator.close()
        }
    }

    @Test
    fun testFileBackedProjectionStorageAndSendMessageOffloadToWorkDispatcher() = runTest {
        var ioDispatchCount = 0
        val recordingIoDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: kotlinx.coroutines.Runnable) {
                ioDispatchCount += 1
                Dispatchers.Default.dispatch(context, block)
            }
        }
        val blobs = linkedMapOf<String, String>()
        val blobStore = object : SyncFileBlobStore {
            override fun readTextSync(name: String): String? = blobs[name]
            override fun writeTextSync(name: String, content: String) {
                blobs[name] = content
            }
            override fun deleteSync(name: String) {
                blobs.remove(name)
            }
            override fun clearAllSync() {
                blobs.clear()
            }
        }

        val storage = FileBackedProjectionStorage(
            blobStore = blobStore,
            ioDispatcher = recordingIoDispatcher,
        )
        val step = CascadeStep(
            cascadeId = "cas-offload-1",
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Hello off main thread",
        )
        storage.saveSteps("cas-offload-1", listOf(step))
        assertTrue(ioDispatchCount >= 1, "saveSteps must dispatch onto ioDispatcher rather than caller thread")
        val beforeLoad = ioDispatchCount
        val loaded = storage.loadSteps("cas-offload-1")
        assertEquals(1, loaded.size)
        assertTrue(ioDispatchCount > beforeLoad, "loadSteps must dispatch onto ioDispatcher")

        var workDispatchCount = 0
        val recordingWorkDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: kotlinx.coroutines.Runnable) {
                workDispatchCount += 1
                Dispatchers.Default.dispatch(context, block)
            }
        }
        val chatStore = CascadeChatDomainStore(
            projectionStorage = storage,
            workDispatcher = recordingWorkDispatcher,
        )
        chatStore.isVerificationMode = true
        val outcome = chatStore.sendMessage(
            client = null,
            cascadeId = "cas-offload-1",
            message = "Follow-up prompt",
            isVerificationMode = true,
        )
        assertEquals("cas-offload-1", outcome.resolvedCascadeId)
        assertTrue(
            workDispatchCount >= 1,
            "sendMessage storage and dispatch path must hop onto workDispatcher off caller thread",
        )
        assertTrue(
            chatStore.state.value.stepsByCascadeId["cas-offload-1"].orEmpty().any { it.userInput == "Follow-up prompt" },
        )
    }

    @Test
    fun testIncrementalChildOnlyJetboxWaitingEmitsParentNotificationAndRoutesApproval() = runTest {
        withContext(Dispatchers.Default) {
            var capturedInteractionBody: String? = null
            val mockEngine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/HandleCascadeUserInteraction") -> {
                        capturedInteractionBody = runCatching { request.body.toByteArray().decodeToString() }.getOrNull()
                        respond(
                            content = "{}",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, auth, uuid, key, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = auth,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(mockEngine),
                    )
                },
            )
            try {
                coordinator.isVerificationMode = false
                coordinator.setAppForeground(false)
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "csrf-subagent-test",
                    hostName = "Demo-Mac",
                    startSummaryStream = false,
                )
                val parentSummary = CascadeSummary(
                    cascadeId = "cas-parent-notif",
                    title = "Optimize chat UI",
                    projectSlug = "demo-app",
                    workspaceUri = "file:///Users/dev/code/demo-app",
                    status = CortexStepStatus.DONE,
                    stepCount = 8,
                    trajectoryId = "traj-parent-notif",
                )
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(parentSummary),
                )

                val notifications = mutableListOf<ConversationNotificationEvent>()
                val notifJob = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    coordinator.notificationEvents.collect { notifications.add(it) }
                }

                // Child-only incremental Jetbox event (parent is NOT included in this frame)
                val childOnlyJson = kotlinx.serialization.json.Json.parseToJsonElement(
                    """
                    {
                      "updates": {
                        "cas-child-browser": {
                          "summary": "Antigravity Browser UI Inspector",
                          "status": "CASCADE_RUN_STATUS_WAITING_FOR_USER",
                          "trajectoryId": "traj-child-browser",
                          "trajectoryMetadata": {
                            "parentConversationId": "cas-parent-notif",
                            "subagentSpec": { "typeName": "browser", "role": "Antigravity Browser UI Inspector" }
                          },
                          "waitingSteps": [
                            {
                              "stepIndex": 2,
                              "step": {
                                "type": "CORTEX_STEP_TYPE_GENERIC",
                                "status": "CORTEX_STEP_STATUS_WAITING",
                                "requestedInteraction": {
                                  "permission": {
                                    "resource": { "action": "execute_url", "target": "https://antigravity.google.com" },
                                    "suggestedPersistPattern": "google.com",
                                    "actionDescription": "Allow executing actions on this URL?"
                                  }
                                }
                              }
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent(),
                ) as kotlinx.serialization.json.JsonObject
                val decodedEvent = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(childOnlyJson)
                assertTrue(decodedEvent.summaries.isEmpty())
                assertEquals(1, decodedEvent.childWaitingUpdates.size)

                coordinator.conversationSyncStore.applyStreamEvent(decodedEvent)
                delay(50)

                // 1. Parent summary is elevated to WAITING & chatStore hydrates subagent waiting step immediately
                val updatedParent = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-parent-notif" }
                assertEquals(CortexStepStatus.WAITING, updatedParent.status)
                assertEquals(1, updatedParent.blockedSubagentCount)
                assertEquals(1, updatedParent.pendingWaitingSteps.size)
                val chatSubWaitings = coordinator.chatStore.state.value.pendingSubagentWaitingStepsByCascadeId["cas-parent-notif"].orEmpty()
                assertEquals(1, chatSubWaitings.size)

                // 2. Notification event fired with approval flag and subagent preview
                assertEquals(1, notifications.size, "Child-only Jetbox waiting delta must emit parent approval notification")
                assertTrue(notifications.first().isApproval)
                assertEquals("cas-parent-notif", notifications.first().cascadeId)
                assertTrue(notifications.first().pendingActionPreview?.contains("Antigravity Browser UI Inspector") == true)

                // 3. Approving routes HandleCascadeUserInteraction to child cascadeId + trajectoryId + stepIndex
                val dispatched = coordinator.resolveWaitingInteraction(
                    cascadeId = "cas-parent-notif",
                    stepIndex = 2,
                    decision = InteractionDecision.AllowInConversation,
                    stepOverride = chatSubWaitings.first(),
                )
                assertEquals("cas-child-browser", dispatched.cascadeId)
                assertEquals("traj-child-browser", dispatched.effectiveTrajectoryId)
                assertEquals(2, dispatched.stepIndex)
                assertTrue(
                    capturedInteractionBody?.contains("\"cascadeId\":\"cas-child-browser\"") == true,
                    "Wire request must target child cascadeId, got: $capturedInteractionBody",
                )
                assertTrue(
                    coordinator.chatStore.state.value.pendingSubagentWaitingStepsByCascadeId["cas-parent-notif"].isNullOrEmpty(),
                    "Resolved subagent waiting step must be cleared from chatStore",
                )
                assertEquals(
                    CortexStepStatus.DONE,
                    coordinator.syncState.value.summaries.first { it.cascadeId == "cas-parent-notif" }.status,
                )

                notifJob.cancel()
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun cloudOnlyAllHostsPrefersCloudProjectAndCrossScopeSwitchRestoresPersistedScopeProject() = runTest {
        withContext(Dispatchers.Default) {
            val prefs = InMemoryPreferencesStore()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = prefs,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            try {
                val offlineMac = RemoteHostInstance(
                    instanceId = "uuid-offline-mac",
                    hostname = "MacBook-Offline",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/uuid-offline-mac",
                    isOnline = false,
                )
                val localRepo = ProjectWorkspace(
                    id = "host:uuid-offline-mac:sample-svc",
                    name = "sample-svc",
                    pathDisplay = "~/code/sample-svc",
                    workspaceUri = "file:///Users/dev/code/sample-svc",
                    runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = "MacBook-Offline",
                    originInstanceUuid = offlineMac.instanceId,
                )
                val cloudRepo = ProjectWorkspace(
                    id = "cloud:demo/cloud-app",
                    name = "demo/cloud-app",
                    pathDisplay = "Cloud · demo/cloud-app",
                    workspaceUri = "cloud://demo/cloud-app",
                    runtime = ProjectRuntimeTarget.CLOUD,
                    hostName = "Antigravity Cloud",
                    cloudProjectId = "cp-demo-cloud-app",
                )
                val localScope = AgentsHostFilterScope.LocalHost(offlineMac.instanceId, offlineMac.hostname)

                coordinator.connectionStore.seedVerificationConnection(
                    activeHost = offlineMac,
                    knownHosts = listOf(offlineMac),
                    statusText = "Cloud Online · Local hosts offline",
                    isCloudOnline = true,
                )
                coordinator.connectionStore.syncRelayInstances(
                    instances = listOf(
                        RelayInstanceInfo(
                            uuid = offlineMac.instanceId,
                            name = offlineMac.hostname,
                            status = RelayInstanceStatus.DISCONNECTED,
                        ),
                    ),
                    latencyMs = 42,
                    cloudSucceeded = true,
                )
                assertTrue(coordinator.connectionState.value.isCloudOnlyOnline)

                // 1. Cloud-only AllHosts with only offline local projects defaults to "" (Cloud No Project), NOT offline localRepo
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = listOf(localRepo),
                    summaries = emptyList(),
                )
                coordinator.selectHostScope(AgentsHostFilterScope.AllHosts)
                assertEquals(
                    "",
                    coordinator.workspaceStore.state.value.selectedProjectId,
                    "Cloud-only AllHosts must not auto-select an offline local Mac project when Cloud has 0 projects",
                )

                // 2. When a Cloud project exists, Cloud-only AllHosts selects the Cloud project over offline localRepo
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = listOf(localRepo, cloudRepo),
                    summaries = emptyList(),
                )
                coordinator.reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)
                assertEquals(cloudRepo.id, coordinator.workspaceStore.state.value.selectedProjectId)

                // 3. Explicit per-scope selections survive switching LocalHost -> AntigravityCloud -> AllHosts
                coordinator.selectHostScope(localScope)
                coordinator.selectProjectForCurrentScope(localRepo.id)
                assertEquals(localRepo.id, coordinator.workspaceStore.state.value.selectedProjectId)

                coordinator.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
                assertEquals(cloudRepo.id, coordinator.workspaceStore.state.value.selectedProjectId)

                coordinator.selectHostScope(localScope)
                assertEquals(localRepo.id, coordinator.workspaceStore.state.value.selectedProjectId)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testTailCachedIdleFastPathAndRefreshLatestIncrementalDeltaAvoidFullZeroReload() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-domain-tail-delta-perf"
            val offsetMutex = Mutex()
            val requestedOffsets = mutableListOf<Int>()
            var serverStepCount = 100

            fun encodeVarintField(fieldNumber: Int, value: Int): ByteArray {
                val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 0).toULong())
                val v = ProtobufStepCodec.encodeVarint(value.toULong())
                return tag + v
            }

            fun encodeLd(fieldNumber: Int, payload: ByteArray): ByteArray {
                val tag = ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong())
                val len = ProtobufStepCodec.encodeVarint(payload.size.toULong())
                return tag + len + payload
            }

            fun decodeOffset(bytes: ByteArray): Int {
                val cursor = intArrayOf(0)
                while (cursor[0] < bytes.size) {
                    val tag = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                    val fn = (tag shr 3).toInt()
                    val wt = (tag and 0x7UL).toInt()
                    when (wt) {
                        0 -> {
                            val v = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                            if (fn == 2) return v.toInt()
                        }
                        2 -> {
                            val ln = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
                            cursor[0] += ln
                        }
                        5 -> cursor[0] += 4
                        1 -> cursor[0] += 8
                        else -> break
                    }
                }
                return 0
            }

            fun buildBinarySteps(range: IntRange): ByteArray {
                val out = ArrayList<Byte>()
                for (i in range) {
                    val stepBytes = if (i == 0) {
                        encodeVarintField(1, 14) +
                            encodeVarintField(4, 3) +
                            encodeLd(19, encodeLd(1, "Start task".encodeToByteArray()))
                    } else {
                        encodeVarintField(1, 15) +
                            encodeVarintField(4, 3) +
                            encodeLd(20, encodeLd(1, "Reply #$i".encodeToByteArray()))
                    }
                    out.addAll(encodeLd(1, stepBytes).toList())
                }
                return out.toByteArray()
            }

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val reqBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val offset = decodeOffset(reqBytes)
                        val total = offsetMutex.withLock {
                            requestedOffsets.add(offset)
                            serverStepCount
                        }
                        respond(
                            content = buildBinarySteps(offset until total),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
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
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "csrf-tail-perf",
                    hostName = "demo-mac",
                    startSummaryStream = false,
                )
                val summary = CascadeSummary(
                    cascadeId = cid,
                    title = "Long Demo Session",
                    projectSlug = "demo",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.DONE,
                    stepCount = 100,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    hasResolvedTitle = true,
                )
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(summary),
                )

                // Seed a contiguous hydrated tail slice (52..99) as persisted by Cloud Relay tail-first open.
                val tailSlice = (52 until 100).map { idx ->
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Reply #$idx"),
                    )
                }
                coordinator.chatStore.seedCachedSteps(cid, tailSlice)
                coordinator.chatStore.setActiveCascade(cid)

                // 1. Re-entering an unchanged idle tail-cached conversation hits 0-RTT cache (0 RPCs).
                val cachedResult = coordinator.syncSteps(cascadeId = cid, knownStepCount = 100)
                assertEquals(48, cachedResult.size)
                assertEquals(emptyList(), offsetMutex.withLock { requestedOffsets.toList() })
                assertFalse(coordinator.chatState.value.isLoadingSteps)

                // 2. Notification tap (`refreshLatestSteps`) bypasses 0-RTT idle cache yet STILL uses
                // incremental binary delta (offset = 99), NEVER downloading from stepOffset = 0!
                offsetMutex.withLock { serverStepCount = 102 }
                val refreshed = coordinator.refreshLatestSteps(cascadeId = cid, knownStepCount = 102)
                assertEquals(50, refreshed.size)
                assertEquals(52, refreshed.first().stepIndex)
                assertEquals(101, refreshed.last().stepIndex)
                assertEquals("Reply #101", refreshed.last().plannerResponse?.response)
                assertEquals(listOf(99), offsetMutex.withLock { requestedOffsets.toList() })
                assertFalse(coordinator.chatState.value.isSyncingLatestSteps)

                // 3. Explicit `loadFullHistory` downloads full 0..101 on demand.
                offsetMutex.withLock { requestedOffsets.clear() }
                val full = coordinator.loadFullHistory(cascadeId = cid, knownStepCount = 102)
                assertEquals(102, full.size)
                assertEquals(0, full.first().stepIndex)
                assertEquals(101, full.last().stepIndex)
                assertTrue(0 in offsetMutex.withLock { requestedOffsets.toList() })

                // 4. Soft-TTL SWR revalidation (e.g. after foreground resume) runs lightweight incremental
                // binary delta (offset = 101) without forcing a stepOffset = 0 full reload.
                offsetMutex.withLock {
                    serverStepCount = 103
                    requestedOffsets.clear()
                }
                coordinator.chatStore.markAllFreshnessStaleForRevalidation()
                val revalidated = coordinator.syncSteps(cascadeId = cid, knownStepCount = 102)
                assertEquals(103, revalidated.size)
                assertEquals("Reply #102", revalidated.last().plannerResponse?.response)
                assertEquals(listOf(101), offsetMutex.withLock { requestedOffsets.toList() })
                assertFalse(coordinator.chatState.value.isLoadingSteps)
            } finally {
                coordinator.close()
            }
        }
    }
}


