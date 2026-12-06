package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Lifecycle state of the backend connectivity state machine.
 */
public sealed interface ConnectionLifecyclePhase {
    public data object Disconnected : ConnectionLifecyclePhase
    public data object Suspended : ConnectionLifecyclePhase
    public data object NoNetwork : ConnectionLifecyclePhase
    public data object Connecting : ConnectionLifecyclePhase
    public data object OnlineIdle : ConnectionLifecyclePhase
    public data object OnlineStreaming : ConnectionLifecyclePhase
    public data class OfflineBackoff(
        public val attempt: Int,
        public val nextRetrySeconds: Double,
    ) : ConnectionLifecyclePhase

    public val isOfflineBackoff: Boolean
        get() = this is OfflineBackoff
}

/**
 * Centralized, power-aware scheduling policy for mobile heartbeat, step streaming,
 * offline detection debounce, and exponential reconnect backoff.
 */
public object ConnectionPowerPolicy {
    public val offlineBackoffScheduleSeconds: List<Double> = listOf(2.0, 4.0, 8.0, 16.0, 32.0, 60.0)
    public const val MAX_OFFLINE_BACKOFF_SECONDS: Double = 60.0
    public const val MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS: Double = 120.0
    public const val MIN_STREAM_REOPEN_SPACING_SECONDS: Double = 3.0
    public const val NETWORK_UNSATISFIED_DEBOUNCE_MS: Long = 1_500L
    public const val NETWORK_HANDOFF_SETTLE_MS: Long = 500L
    public const val SHORT_BACKGROUND_GRACE_MS: Long = 12_000L
    public const val SOFT_OFFLINE_RECHECK_DELAY_MS: Long = 2_500L
    public const val STREAM_SHORT_POLL_DEGRADATION_THRESHOLD: Int = 3
    public const val STREAM_SHORT_POLL_DEGRADED_RETRY_MS: Long = 60_000L

    public fun onlineHeartbeatIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
        isExpensiveNetwork: Boolean,
        isStreamHealthy: Boolean,
    ): Double {
        val base = when (channel) {
            RemoteConnectionChannel.CLOUD_RELAY ->
                if (isStreamHealthy) {
                    if (isExpensiveNetwork) 45.0 else 30.0
                } else {
                    if (isExpensiveNetwork) 20.0 else 15.0
                }
            RemoteConnectionChannel.DIRECT_HOST ->
                if (isStreamHealthy) 15.0 else 8.0
        }
        return if (isLowPowerMode) base * 2.0 else base
    }

    public fun relayTopologyHeartbeatIntervalSeconds(
        isLowPowerMode: Boolean,
        isExpensiveNetwork: Boolean,
    ): Double {
        val base = if (isExpensiveNetwork) 25.0 else 15.0
        return if (isLowPowerMode) base * 2.0 else base
    }

    public fun onlineFullSyncIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double {
        val base = if (channel == RemoteConnectionChannel.CLOUD_RELAY) 60.0 else 30.0
        return if (isLowPowerMode) base * 2.0 else base
    }

    /**
     * Faster reconciliation interval used ONLY while at least one reachable task is actively
     * running or awaiting approval (covers Direct OnePlatform Cloud, which has no push summary
     * stream, and multi-host Relay accounts beyond the 2-stream cap). Reverts to
     * [onlineFullSyncIntervalSeconds] immediately once all active tasks finish.
     */
    public fun activeLiveSyncIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double {
        val base = if (channel == RemoteConnectionChannel.CLOUD_RELAY) 10.0 else 5.0
        return if (isLowPowerMode) base * 2.0 else base
    }

    public fun activeStreamingStepPollIntervalSeconds(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Boolean,
    ): Double = when (channel) {
        RemoteConnectionChannel.CLOUD_RELAY -> if (isLowPowerMode) 1.5 else 1.0
        RemoteConnectionChannel.DIRECT_HOST -> if (isLowPowerMode) 1.0 else 0.5
    }

    public fun idleChatFallbackStepPollIntervalSeconds(
        isStreamHealthy: Boolean,
        isLowPowerMode: Boolean,
    ): Double? {
        if (isStreamHealthy) return null
        return if (isLowPowerMode) 30.0 else 15.0
    }

    public fun offlineBackoffBaseDelaySeconds(
        attempt: Int,
        isLowPowerMode: Boolean,
    ): Double {
        val clamped = attempt.coerceIn(0, offlineBackoffScheduleSeconds.lastIndex)
        val base = offlineBackoffScheduleSeconds[clamped]
        return if (isLowPowerMode) {
            min(base * 2.0, MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS)
        } else {
            min(base, MAX_OFFLINE_BACKOFF_SECONDS)
        }
    }

    public fun offlineBackoffDelaySeconds(
        attempt: Int,
        isLowPowerMode: Boolean,
        applyJitter: Boolean = true,
        jitterFactor: Double? = null,
    ): Double {
        val base = offlineBackoffBaseDelaySeconds(attempt, isLowPowerMode)
        if (!applyJitter) return base
        val factor = jitterFactor ?: Random.nextDouble(0.85, 1.15)
        val cap = if (isLowPowerMode) MAX_LOW_POWER_OFFLINE_BACKOFF_SECONDS else MAX_OFFLINE_BACKOFF_SECONDS
        return max(1.0, min(base * factor, cap))
    }

    public fun offlineFailureThreshold(
        channel: RemoteConnectionChannel,
        error: Throwable,
    ): Int {
        if (error is AntigravityRpcError) {
            return when (error) {
                is AntigravityRpcError.Unauthorized,
                is AntigravityRpcError.InvalidEndpoint -> 1
                is AntigravityRpcError.HttpError -> {
                    if (error.statusCode == 503 && error.body.contains("no reachable", ignoreCase = true)) {
                        1
                    } else if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
                        2
                    } else {
                        1
                    }
                }
                is AntigravityRpcError.DecodingError,
                is AntigravityRpcError.InteractionRejected -> Int.MAX_VALUE
            }
        }
        return if (channel == RemoteConnectionChannel.CLOUD_RELAY) 2 else 1
    }

    /**
     * Classifies a raw connection/RPC error string into a concise, human-readable offline reason
     * suitable for compact host-switcher menus and offline status cards (EN / ZH).
     */
    public fun formatConciseOfflineReason(
        isDeviceNetworkReachable: Boolean,
        requiresCloudSignIn: Boolean,
        errorText: String?,
        isChinese: Boolean = false,
    ): String {
        if (!isDeviceNetworkReachable) {
            return if (isChinese) "手机未连接网络" else "No internet connection"
        }
        if (requiresCloudSignIn) {
            return if (isChinese) "Google 登录已过期，需重新登录" else "Google Sign-In expired"
        }
        val lower = errorText?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) {
            return if (isChinese) "桌面端远程隧道未在线" else "Desktop tunnel offline"
        }
        return when {
            lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") || lower.contains("sign in") || lower.contains("sign-in") ->
                if (isChinese) "登录态已失效，请重新登录" else "Session expired · Sign in again"
            lower.contains("not registered") || lower.contains("tunnel") || lower.contains("unregistered") || lower.contains("no online antigravity desktop") || lower.contains("no reachable") ->
                if (isChinese) "桌面端未在线或远程隧道已断开" else "Desktop offline or tunnel disconnected"
            lower.contains("timed out") || lower.contains("timeout") || lower.contains("504") ->
                if (isChinese) "连接超时，正在等待网络恢复" else "Connection timed out"
            lower.contains("502") || lower.contains("503") ->
                if (isChinese) "中继服务暂时不可用" else "Relay temporarily unavailable"
            lower.contains("offline") ->
                if (isChinese) "桌面端当前离线" else "Desktop host is offline"
            else ->
                if (isChinese) "连接已断开，正在自动重试" else "Connection interrupted"
        }
    }

    /**
     * Formats remaining backoff seconds into a compact retry countdown label (EN / ZH).
     */
    public fun formatRetryCountdownLabel(
        remainingSeconds: Int,
        isChinese: Boolean = false,
    ): String {
        val clamped = remainingSeconds.coerceAtLeast(0)
        return if (clamped <= 0) {
            if (isChinese) "即将自动重连…" else "Retrying now…"
        } else {
            if (isChinese) "${clamped} 秒后自动重连" else "Auto-retrying in ${clamped}s"
        }
    }
}
