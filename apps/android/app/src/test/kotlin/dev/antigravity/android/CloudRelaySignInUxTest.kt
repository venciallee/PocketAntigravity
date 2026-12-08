package dev.antigravity.android

import android.webkit.WebViewClient
import dev.antigravity.android.ui.pairing.CloudRelayAndroidAutoRetryGate
import dev.antigravity.android.ui.pairing.formatCloudRelayWebViewError
import dev.antigravity.android.ui.pairing.shouldShowCloudRelayTransientStatus
import dev.antigravity.shared.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudRelaySignInUxTest {

    @Test
    fun formatWebViewErrorsIntoActionableBilingualGuidance() {
        val offlineEn = formatCloudRelayWebViewError(
            errorCode = WebViewClient.ERROR_HOST_LOOKUP,
            rawDescription = "net::ERR_INTERNET_DISCONNECTED",
            lang = AppLanguage.ENGLISH,
        )
        assertTrue(offlineEn.contains("Network unavailable"))
        assertTrue(offlineEn.contains("VPN"))

        val offlineZh = formatCloudRelayWebViewError(
            errorCode = WebViewClient.ERROR_HOST_LOOKUP,
            rawDescription = "net::ERR_INTERNET_DISCONNECTED",
            lang = AppLanguage.ZH_HANS,
        )
        assertTrue(offlineZh.contains("当前无法联网"))
        assertTrue(offlineZh.contains("VPN"))

        val timeoutZh = formatCloudRelayWebViewError(
            errorCode = WebViewClient.ERROR_TIMEOUT,
            rawDescription = "net::ERR_TIMED_OUT",
            lang = AppLanguage.ZH_HANS,
        )
        assertTrue(timeoutZh.contains("无法连接 Google 登录服务"))

        val tlsEn = formatCloudRelayWebViewError(
            errorCode = WebViewClient.ERROR_FAILED_SSL_HANDSHAKE,
            rawDescription = "net::ERR_SSL_PROTOCOL_ERROR",
            lang = AppLanguage.ENGLISH,
        )
        assertTrue(tlsEn.contains("Secure connection"))
    }

    @Test
    fun transientStatusStripHidesWhenLoadFailsAndNotLoading() {
        assertTrue(
            shouldShowCloudRelayTransientStatus(
                isLoading = true,
                loadErrorText = null,
                statusHintText = "Google session detected...",
            ),
        )
        assertFalse(
            shouldShowCloudRelayTransientStatus(
                isLoading = false,
                loadErrorText = "当前无法联网（-2）",
                statusHintText = "Google session detected...",
            ),
        )
        assertFalse(
            shouldShowCloudRelayTransientStatus(
                isLoading = false,
                loadErrorText = null,
                statusHintText = "",
            ),
        )
    }

    @Test
    fun androidAutoRetryGateCoalescesRecoveryAndCapsRetries() {
        val gate = CloudRelayAndroidAutoRetryGate()
        val t0 = 1_700_000_000_000L

        // Initial network snapshot is recorded without triggering an immediate duplicate retry
        assertFalse(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = false,
                signature = "net0:false:false:false:false",
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0,
            ),
        )

        // Network recovery + immediate ON_RESUME within cooldown coalesces into 1 retry
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnNetworkSignature(
                isSatisfied = true,
                signature = "net1:true:true:true:false",
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 400L,
            ),
        )
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 500L,
            ),
        )
        assertEquals(1, gate.consecutiveAutoRetries)

        // When no error is active (e.g. returning from 2FA Authenticator), never auto-reload
        gate.recordOnPause()
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = false,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 4_000L,
            ),
        )

        // Caps at 3 consecutive automatic retries until manual Retry resets the budget
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 6_000L,
            ),
        )
        gate.recordOnPause()
        assertTrue(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 8_000L,
            ),
        )
        assertEquals(3, gate.consecutiveAutoRetries)

        gate.recordOnPause()
        assertFalse(
            gate.shouldAutoRetryOnResume(
                hasActiveError = true,
                isLoading = false,
                didCompleteCapture = false,
                nowMs = t0 + 10_000L,
            ),
        )

        gate.resetAfterManualActionOrSuccess()
        assertEquals(0, gate.consecutiveAutoRetries)
    }
}
