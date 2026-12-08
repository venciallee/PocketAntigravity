package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineCachedChatBannerRegressionTest {

    @Test
    fun classifiesLocalHostOfflineSyncErrorsAccurately() {
        assertTrue(
            CascadeChatDomainStore.isLocalHostOfflineSyncError(
                AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
            )
        )
        assertTrue(
            CascadeChatDomainStore.isLocalHostOfflineSyncError(
                AntigravityRpcError.HttpError(
                    400,
                    """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED"]]]"""
                )
            )
        )
        assertFalse(
            CascadeChatDomainStore.isLocalHostOfflineSyncError(
                AntigravityRpcError.HttpError(500, "Internal Server Error")
            )
        )
        assertFalse(
            CascadeChatDomainStore.isLocalHostOfflineSyncError(
                AntigravityRpcError.Unauthorized("Session expired")
            )
        )
    }

    @Test
    fun forceRefresh503OfflineErrorOverCachedLocalStepsSuppressesBanner() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-cached-offline-kmp-1"
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(projectionStorage = storage)
            val cachedSteps = listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Check rendering",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Cached assistant reply"),
                ),
            )
            storage.saveSteps(cid, cachedSteps)
            store.setActiveCascade(cid)
            store.loadCachedSteps(cid)

            val offline503Client = clientResponding(
                status = HttpStatusCode.ServiceUnavailable,
                body = "Selected Antigravity Desktop host is offline",
            )
            val result = runCatching {
                store.syncSteps(
                    client = offline503Client,
                    cascadeId = cid,
                    isCloud = false,
                    forceRefresh = true,
                )
            }
            assertTrue(result.isFailure)
            assertNull(
                store.state.value.stepLoadErrorText,
                "HTTP 503 offline-host error over cached server steps must not surface an inline error banner",
            )
            assertFalse(store.state.value.isLoadingSteps)
            assertFalse(store.state.value.isSyncingLatestSteps)

            // Non-offline 500 error on forceRefresh still surfaces the banner
            val server500Client = clientResponding(
                status = HttpStatusCode.InternalServerError,
                body = "Internal Server Error",
            )
            runCatching {
                store.syncSteps(
                    client = server500Client,
                    cascadeId = cid,
                    isCloud = false,
                    forceRefresh = true,
                )
            }
            assertNotNull(store.state.value.stepLoadErrorText)
            assertTrue(store.state.value.stepLoadErrorText!!.contains("500"))
        }
    }

    @Test
    fun uncachedLocalChatStillSurfaces503Error() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-uncached-offline-kmp-1"
            val store = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage())
            store.setActiveCascade(cid)

            val offline503Client = clientResponding(
                status = HttpStatusCode.ServiceUnavailable,
                body = "Selected Antigravity Desktop host is offline",
            )
            val result = runCatching {
                store.syncSteps(
                    client = offline503Client,
                    cascadeId = cid,
                    isCloud = false,
                    forceRefresh = true,
                )
            }
            assertTrue(result.isFailure)
            assertNotNull(
                store.state.value.stepLoadErrorText,
                "Uncached conversation with no server steps must still surface error state",
            )
        }
    }

    private fun clientResponding(status: HttpStatusCode, body: String): AntigravityKmpRpcClient {
        val engine = MockEngine { respond(body, status) }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
    }
}
