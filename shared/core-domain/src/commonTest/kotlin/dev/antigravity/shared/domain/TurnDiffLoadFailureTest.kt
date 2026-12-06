package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnDiffLoadFailureTest {

    @Test
    fun classifiesAuthUnsupportedAndOtherFailures() {
        val unsupported = "This host does not support Turn Diff"
        assertEquals(
            DiffLoadFailure.Kind.AUTH,
            DiffLoadFailure.from(AntigravityRpcError.Unauthorized(), unsupported).kind,
        )
        assertEquals(
            DiffLoadFailure.Kind.AUTH,
            DiffLoadFailure.from(AntigravityRpcError.HttpError(403, "forbidden"), unsupported).kind,
        )
        val unimplemented = DiffLoadFailure.from(
            AntigravityRpcError.HttpError(404, """{"code":"unimplemented","message":"GetTurnDiff is not implemented"}"""),
            unsupported,
        )
        assertEquals(DiffLoadFailure.Kind.UNSUPPORTED, unimplemented.kind)
        assertEquals("This host does not support Turn Diff", unimplemented.detail)
        val other = DiffLoadFailure.from(AntigravityRpcError.HttpError(504, "deadline exceeded"), unsupported)
        assertEquals(DiffLoadFailure.Kind.OTHER, other.kind)
        assertTrue(other.detail.contains("504"))
    }

    @Test
    fun failedRefreshKeepsStepFallbackButReportsTheFailure() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshTurnDiff(
                client = clientResponding(HttpStatusCode.GatewayTimeout),
                cascadeId = "cas-diff-fail",
                fallbackSteps = listOf(editStep()),
            )

            val state = store.state.value
            assertEquals(1, state.diffs.size, "Step fallback must still be shown")
            val failure = assertNotNull(state.turnDiffLoadFailure, "A failed refresh must never be silent")
            assertEquals(DiffLoadFailure.Kind.OTHER, failure.kind)
            assertFalse(state.isLoadingTurnDiff)
        }
    }

    @Test
    fun failedRefreshWithoutFallbackIsNotAnEmptyState() = runTest {
        withContext(Dispatchers.Default) {
            val store = ReviewAndVcsStore()
            store.refreshTurnDiff(
                client = clientResponding(HttpStatusCode.Unauthorized),
                cascadeId = "cas-diff-auth",
            )

            val state = store.state.value
            assertTrue(state.diffs.isEmpty())
            assertEquals(DiffLoadFailure.Kind.AUTH, state.turnDiffLoadFailure?.kind)
            assertFalse(state.isLoadingTurnDiff)

            store.resetForConversation()
            assertNull(store.state.value.turnDiffLoadFailure)
        }
    }

    private fun clientResponding(status: HttpStatusCode): AntigravityKmpRpcClient {
        val engine = MockEngine { respond("host error", status) }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
    }

    private fun editStep() = CascadeStep(
        cascadeId = "cas-diff-fail",
        stepIndex = 1,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.DONE,
        codeAction = CodeActionPayload(
            targetFileUri = "file:///Users/dev/workspace/sample-svc/middleware/ratelimit.go",
            description = "Add per-tenant bucket",
            additions = 1,
            deletions = 0,
            diffPreviewLines = listOf("@@ -18,2 +18,3 @@", " type bucket struct {", "+    mu sync.Mutex", " }"),
        ),
    )
}
