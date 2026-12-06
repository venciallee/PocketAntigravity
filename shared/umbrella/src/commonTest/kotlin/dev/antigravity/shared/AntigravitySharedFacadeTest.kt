package dev.antigravity.shared

import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityRpcError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AntigravitySharedFacadeTest {
    @Test
    fun testUmbrellaFacadeExportsAllCoreModulesAndCoordinator() = runTest {
        assertEquals("2.33.0-kmp-phase2", AntigravitySharedFacade.CORE_VERSION)
        assertEquals("binary-first-adaptive-json", AntigravitySharedFacade.TRAJECTORY_SYNC_STRATEGY)
        assertTrue(AntigravitySharedFacade.parseMarkdown("# Hello KMP Phase 2").isNotEmpty())
        assertEquals(5 + 2, AntigravitySharedFacade.encodeConnectFrame("{}".encodeToByteArray()).size)
        assertNotNull(
            AntigravitySharedFacade.computeSapisidAuthHeader(
                cookieHeader = "SAPISID=test123",
                timestampSeconds = 1_700_000_000L,
            )
        )

        val coordinator = AntigravitySharedFacade.createCoordinator()
        assertFalse(coordinator.connectionState.value.isConnected)
        assertTrue(coordinator.parseMarkdown("Use `Ktor` + **SKIE**").isNotEmpty())
        coordinator.close()
    }

    @Test
    fun testKmpBridgeHelpersErrorDetailMessageReturnsRawHttpBodyWithoutPrefix() {
        val rawBody = """[5,"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)"]"""
        val err = AntigravityRpcError.HttpError(404, rawBody)
        assertEquals("http:404", KmpBridgeHelpers.errorKindTag(err))
        assertEquals(rawBody, KmpBridgeHelpers.errorDetailMessage(err))
        assertFalse(KmpBridgeHelpers.errorDetailMessage(err).startsWith("HTTP 404:"))
    }

    @Test
    fun testSyncSecretStoreAdapterOffloadsKeychainCallsToIoDispatcher() = runTest {
        var dispatchCount = 0
        val recordingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchCount += 1
                Dispatchers.Default.dispatch(context, block)
            }
        }
        val secrets = linkedMapOf<String, String>()
        var savedCreds: SavedBackendCredentials? = null
        val syncStore = object : SyncSecretStore {
            override fun storeSecretSync(value: String, key: String) {
                secrets[key] = value
            }
            override fun readSecretSync(key: String): String? = secrets[key]
            override fun removeSecretSync(key: String) {
                secrets.remove(key)
            }
            override fun saveCredentialsSync(credentials: SavedBackendCredentials) {
                savedCreds = credentials
            }
            override fun loadCredentialsSync(): SavedBackendCredentials? = savedCreds
            override fun clearCredentialsSync() {
                savedCreds = null
            }
        }
        val adapter = SyncSecretStoreAdapter(
            delegate = syncStore,
            ioDispatcher = recordingDispatcher,
        )
        adapter.storeSecret("tok-1", "k1")
        assertEquals("tok-1", adapter.readSecret("k1"))
        adapter.removeSecret("k1")
        assertEquals(null, adapter.readSecret("k1"))
        assertTrue(dispatchCount >= 4, "All SyncSecretStoreAdapter calls must dispatch onto ioDispatcher")
    }
}
