package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.NewProjectOnlineHost
import dev.antigravity.shared.model.NewProjectTargetResolution
import dev.antigravity.shared.model.NewProjectTargetResolver
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.NetworkReachabilityMonitoring
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.HostReachabilityProbeResult
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.RelayResolutionResult
import dev.antigravity.shared.protocol.SapisidHashGenerator
import dev.antigravity.shared.protocol.TlsEngineConfig
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.Throws

public data class ConnectionDiagnosticEvent(
    public val timestampEpochMs: Long,
    public val code: String,
    public val detail: String,
)

public data class ConnectionState(
    public val hasPairedBackend: Boolean = false,
    public val isConnected: Boolean = false,
    public val isConnecting: Boolean = false,
    public val lifecyclePhase: ConnectionLifecyclePhase = ConnectionLifecyclePhase.Disconnected,
    public val statusText: String = "Not Connected",
    public val errorText: String? = null,
    public val activeHost: RemoteHostInstance? = null,
    public val knownHosts: List<RemoteHostInstance> = emptyList(),
    public val availableRelayInstances: List<RelayInstanceInfo> = emptyList(),
    public val activeAuthUser: String = "0",
    public val userDisplayName: String? = null,
    public val lastPingLatencyMs: Int? = null,
    public val isDeviceNetworkReachable: Boolean = true,
    public val isNetworkExpensiveOrConstrained: Boolean = false,
    public val isNetworkingSuspended: Boolean = false,
    public val selectedHostScope: AgentsHostFilterScope = AgentsHostFilterScope.AllHosts,
    public val isRefreshingRelayHosts: Boolean = false,
    public val requiresCloudSignIn: Boolean = false,
    public val isCloudOnline: Boolean = false,
    public val nextReconnectAtEpochMs: Long? = null,
    public val isDemoMode: Boolean = false,
    public val recentDiagnosticEvents: List<ConnectionDiagnosticEvent> = emptyList(),
) {
    /**
     * `true` when at least one paired local Desktop host (Mac/PC) is currently reachable.
     */
    public val hasAnyOnlineLocalHost: Boolean
        get() {
            if (!hasPairedBackend) return true
            if (!isDeviceNetworkReachable) return false
            if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return false
            if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
                return availableRelayInstances.any { it.status.isReachable }
            }
            val localHosts = knownHosts.filter {
                it.instanceId != "unpaired" &&
                    it.instanceId != "antigravity-cloud" &&
                    !it.hostname.equals("cloud", ignoreCase = true)
            }
            if (localHosts.isNotEmpty()) {
                return localHosts.any { it.isOnline && (it.channel == RemoteConnectionChannel.CLOUD_RELAY || isConnected) }
            }
            return isConnected && (activeHost?.isOnline == true)
        }

    /**
     * `true` when Antigravity Cloud (Direct OnePlatform `aicode`) is online while all local Macs/PCs are offline.
     */
    public val isCloudOnlyOnline: Boolean
        get() = hasPairedBackend &&
            isDeviceNetworkReachable &&
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudOnline &&
            !requiresCloudSignIn &&
            !hasAnyOnlineLocalHost

    /**
     * Resolves the currently reachable Cloud Relay instance backing `(instanceId, hostname)`,
     * including Desktop restart / Cloud Relay UUID+suffix rotation (`sameHostFamily`) while
     * preserving strict per-UUID isolation for separate devices sharing a plain display name.
     */
    public fun resolveReachableRelayInstance(
        instanceId: String?,
        hostname: String?,
    ): RelayInstanceInfo? {
        if (!isDeviceNetworkReachable) return null
        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return null
        if (availableRelayInstances.isEmpty()) return null
        val trimmedId = instanceId?.trim().orEmpty()
        val trimmedName = hostname?.trim().orEmpty()

        if (trimmedId.isNotEmpty()) {
            val exact = availableRelayInstances.firstOrNull { it.uuid == trimmedId }
            if (exact != null) {
                if (exact.status.isReachable) return exact
                // Same physical machine after Desktop restart / Cloud Relay UUID+suffix rotation
                // (e.g. `mbp01a2b3c-dark-ray` -> `mbp01a2b3c-bright-sky`):
                // ListInstances retains the old DISCONNECTED UUID alongside the new CONNECTED instance.
                // Deliberately require a rotated hostname (`!equals(..., ignoreCase = true)`) so
                // two separate devices sharing an identical plain display name keep strict per-UUID status.
                val exactName = exact.name.trim()
                if (exactName.isNotEmpty()) {
                    availableRelayInstances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            !it.name.trim().equals(exactName, ignoreCase = true) &&
                            it.sameHostFamily(exactName)
                    }?.let { return it }
                }
                if (trimmedName.isNotEmpty() && !trimmedName.equals(exactName, ignoreCase = true)) {
                    availableRelayInstances.firstOrNull {
                        it.uuid != exact.uuid && it.status.isReachable &&
                            !it.name.trim().equals(trimmedName, ignoreCase = true) &&
                            it.sameHostFamily(trimmedName)
                    }?.let { return it }
                }
                return null
            }
        }
        if (trimmedName.isNotEmpty()) {
            availableRelayInstances.firstOrNull { it.name == trimmedName && it.status.isReachable }
                ?.let { return it }
            availableRelayInstances.firstOrNull { it.status.isReachable && it.sameHostFamily(trimmedName) }
                ?.let { return it }
        }
        if (trimmedId.isNotEmpty() || trimmedName.isNotEmpty()) {
            return null
        }
        val activeId = activeHost?.instanceId.orEmpty()
        if (activeId.isNotEmpty()) {
            availableRelayInstances.firstOrNull { it.uuid == activeId && it.status.isReachable }
                ?.let { return it }
        }
        return null
    }

    /**
     * Authoritative per-host online evaluation aligned with iOS (`isLocalHostOnline`):
     * - Returns `false` immediately when the mobile device has no network connectivity.
     * - On Cloud Relay with a non-empty authoritative `availableRelayInstances` snapshot, resolves
     *   exact UUID/name reachability and treats absent devices as offline (never falling back to
     *   another online peer or stale `isConnecting` state).
     * - On Direct LAN or pre-handshake/verification states with empty `availableRelayInstances`,
     *   requires both `matched.isOnline` and `isConnected`.
     */
    public fun isLocalHostOnline(instanceId: String?, hostname: String?): Boolean {
        if (!hasPairedBackend) return true
        if (!isDeviceNetworkReachable) return false
        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn) return false
        val trimmedId = instanceId?.trim().orEmpty()
        val trimmedName = hostname?.trim().orEmpty()

        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
            return resolveReachableRelayInstance(trimmedId, trimmedName) != null
        }

        if (trimmedId.isNotEmpty()) {
            knownHosts.firstOrNull { it.instanceId == trimmedId }?.let {
                return it.isOnline && isConnected
            }
        }
        if (trimmedName.isNotEmpty()) {
            val hostNameMatches = knownHosts.filter { it.hostname == trimmedName }
            if (hostNameMatches.isNotEmpty()) {
                return isConnected && hostNameMatches.any { it.isOnline }
            }
        }
        return isConnected && (activeHost?.isOnline == true)
    }

    /**
     * Computes a compact signature representing the effective Desktop host reachability for the
     * Plugins / Customizations screen so UI observers automatically reload when the target host
     * finishes connecting, comes online, rotates UUID, or switches scope — without churning on
     * unrelated peer updates.
     */
    public fun customizationsConnectivityKey(
        scopeKey: String,
        explicitInstanceUuid: String? = null,
    ): String {
        val cleanedExplicit = explicitInstanceUuid?.trim().orEmpty()
        val activeIsSyntheticCloud = activeHost?.instanceId?.startsWith("cloud-") == true
        val targetSummary = when {
            !hasPairedBackend -> "unpaired"
            !isDeviceNetworkReachable -> "no-network"
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && requiresCloudSignIn -> "reauth"
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY -> {
                if (cleanedExplicit.isNotEmpty()) {
                    val reachable = resolveReachableRelayInstance(cleanedExplicit, null)
                    if (reachable != null) {
                        "online:${reachable.uuid}"
                    } else if (availableRelayInstances.isEmpty() && isLocalHostOnline(cleanedExplicit, null)) {
                        "online:$cleanedExplicit"
                    } else if (isConnecting) {
                        "connecting:$cleanedExplicit"
                    } else {
                        "offline:$cleanedExplicit"
                    }
                } else {
                    when (val scope = selectedHostScope) {
                        is AgentsHostFilterScope.LocalHost -> {
                            val reachable = resolveReachableRelayInstance(scope.id, scope.name)
                            if (reachable != null) {
                                "online:${reachable.uuid}"
                            } else if (availableRelayInstances.isEmpty() && isLocalHostOnline(scope.id, scope.name) && !activeIsSyntheticCloud) {
                                "online:${scope.id}"
                            } else if (isConnecting) {
                                "connecting:${scope.id}"
                            } else {
                                "offline:${scope.id}"
                            }
                        }
                        else -> {
                            val preferred = resolveReachableRelayInstance(
                                activeHost?.instanceId?.takeIf { !activeIsSyntheticCloud },
                                activeHost?.hostname?.takeIf { !activeIsSyntheticCloud },
                            ) ?: availableRelayInstances.firstOrNull { it.status.isReachable }
                            if (preferred != null) {
                                "online:${preferred.uuid}"
                            } else if (hasAnyOnlineLocalHost && !activeIsSyntheticCloud) {
                                "online:${activeHost?.instanceId.orEmpty()}"
                            } else if (isConnecting) {
                                "connecting:all"
                            } else {
                                "offline:all"
                            }
                        }
                    }
                }
            }
            else -> {
                if (isConnected && activeHost?.isOnline == true) {
                    "online:${activeHost.instanceId}"
                } else if (isConnecting) {
                    "connecting:${activeHost?.instanceId.orEmpty()}"
                } else {
                    "offline:${activeHost?.instanceId.orEmpty()}"
                }
            }
        }
        return "$scopeKey|$targetSummary"
    }

    /**
     * Authoritative host-scope reachability evaluation for Home header pills, Cloud mode, and All Hosts.
     */
    public fun isHostScopeOnline(scope: AgentsHostFilterScope = selectedHostScope): Boolean {
        if (!hasPairedBackend) return true
        if (!isDeviceNetworkReachable) return false
        return when (scope) {
            is AgentsHostFilterScope.LocalHost -> isLocalHostOnline(scope.id, scope.name)
            AgentsHostFilterScope.AntigravityCloud -> {
                if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    (isCloudOnline || hasAnyOnlineLocalHost) && !requiresCloudSignIn
                } else {
                    isConnected && (activeHost?.isOnline == true)
                }
            }
            AgentsHostFilterScope.AllHosts -> {
                if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    hasAnyOnlineLocalHost || (isCloudOnline && !requiresCloudSignIn)
                } else {
                    hasAnyOnlineLocalHost
                }
            }
        }
    }

    /**
     * Online paired desktop hosts (excluding Cloud placeholders and unpaired entries),
     * resolved with their authoritative live display names from `availableRelayInstances` when present.
     */
    public fun onlineLocalHostsForProjectCreation(isVerificationMode: Boolean = false): List<NewProjectOnlineHost> {
        if (!hasPairedBackend) {
            if (isVerificationMode) {
                val fixtureHost = activeHost?.takeIf {
                    it.instanceId != "unpaired" &&
                        it.instanceId != "antigravity-cloud" &&
                        !it.hostname.equals("cloud", ignoreCase = true)
                }
                if (fixtureHost != null) {
                    return listOf(
                        NewProjectOnlineHost(
                            instanceId = fixtureHost.instanceId,
                            displayName = fixtureHost.hostname.trim().ifBlank { "Desktop" },
                        )
                    )
                }
            }
            return emptyList()
        }
        if (!isDeviceNetworkReachable) return emptyList()

        if (activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY && availableRelayInstances.isNotEmpty()) {
            return availableRelayInstances
                .filter { it.status.isReachable }
                .mapNotNull { inst ->
                    val resolvedName = inst.name.trim().ifEmpty {
                        knownHosts.firstOrNull { it.instanceId == inst.uuid }?.hostname?.trim().orEmpty()
                    }
                    if (inst.uuid.isBlank() || resolvedName.isBlank()) {
                        null
                    } else {
                        NewProjectOnlineHost(instanceId = inst.uuid, displayName = resolvedName)
                    }
                }
                .distinctBy { it.instanceId }
        }

        val localHosts = knownHosts.filter {
            it.instanceId != "unpaired" &&
                it.instanceId != "antigravity-cloud" &&
                !it.hostname.equals("cloud", ignoreCase = true)
        }.distinctBy { it.instanceId }

        return localHosts
            .filter { isLocalHostOnline(it.instanceId, it.hostname) }
            .map { host ->
                NewProjectOnlineHost(
                    instanceId = host.instanceId,
                    displayName = host.hostname.trim().ifBlank { "Desktop" },
                )
            }
    }

    /**
     * Resolves available run targets and default selection for New Project:
     * - 0 online devices -> Cloud only (if available), never a fake "MacBook Pro"
     * - 1 online device  -> Selected by default (unless scoped to Cloud), showing real device name
     * - N online devices -> Default one selected (honoring active scope), switchable among online devices & Cloud
     */
    public fun resolveNewProjectTargets(isVerificationMode: Boolean = false): NewProjectTargetResolution {
        val onlineHosts = onlineLocalHostsForProjectCreation(isVerificationMode = isVerificationMode)
        val cloudAvailable = if (!hasPairedBackend) {
            isVerificationMode
        } else {
            isHostScopeOnline(AgentsHostFilterScope.AntigravityCloud)
        }
        return NewProjectTargetResolver.resolve(
            onlineHosts = onlineHosts,
            isCloudAvailable = cloudAvailable,
            preferredHostScope = selectedHostScope,
        )
    }
}

/**
 * Shared KMP connection & authentication state machine (`StateFlow<ConnectionState>`).
 *
 * Manages Direct LAN (`x-codeium-csrf-token` + SHA-256 pinning/TOFU), Google Cloud Relay
 * (`SAPISIDHASH` + `ListInstances` + multi-host scoping), Keychain/Keystore credential persistence,
 * network reachability monitoring, and low-power lifecycle suspension.
 */
public class ConnectionDomainStore(
    private val secretStore: SecretStore,
    private val networkMonitor: NetworkReachabilityMonitoring,
    private val powerStateProvider: PowerStateProviding,
    private val preferencesStore: KeyValuePreferencesStore,
    private val projectionStorage: ProjectionStoragePort,
    private val liveCookieProvider: LiveCookieProvider? = null,
    private val clientFactory: (
        host: RemoteHostInstance,
        csrfToken: String?,
        sessionCookie: String?,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        tlsConfig: TlsEngineConfig,
    ) -> AntigravityKmpRpcClient = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
        AntigravityKmpRpcClient(
            host = host,
            csrfToken = csrf,
            sessionCookie = cookie,
            authUser = authUser,
            resolvedInstanceUuid = resolvedUuid,
            relayApiKey = relayApiKey,
            tlsConfig = tlsConfig,
            onSetCookieReceived = { originUrl, setCookies ->
                liveCookieProvider?.applySetCookieHeaders(originUrl, setCookies)
            },
            onSilentSessionRenew = { originUrl, reason ->
                liveCookieProvider?.renewSessionSilently(originUrl, reason)
            },
        )
    },
) {
    private val clientMutex = Mutex()
    @kotlin.concurrent.Volatile
    private var currentClient: AntigravityKmpRpcClient? = null
    @kotlin.concurrent.Volatile
    private var hasActiveClientFlag: Boolean = false
    private var reconnectAttempt: Int = 0
    private var isMonitoringNetwork: Boolean = false
    private var previousNetworkStatus: NetworkReachabilityStatus? = null
    private var connectGeneration: Long = 0L
    private var isOptimisticInitialPairing: Boolean = false
    public var handshakeHardTimeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS
    internal var onNetworkRecovered: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    private var activeHandshakeClient: AntigravityKmpRpcClient? = null

    @kotlin.concurrent.Volatile
    public var lastHandshakeDiagnostic: String = ""
        private set

    public fun currentHandshakeDiagnostic(): String =
        activeHandshakeClient?.currentHandshakeDiagnostic()?.takeIf { it.isNotBlank() }
            ?: lastHandshakeDiagnostic

    private val _state = MutableStateFlow(
        ConnectionState(
            userDisplayName = UserGreetingFormatter.formatGreetingName(
                preferencesStore.getString(KEY_USER_DISPLAY_NAME),
            ),
        ),
    )
    public val state: StateFlow<ConnectionState> = _state.asStateFlow()

    public suspend fun activeClient(): AntigravityKmpRpcClient? = clientMutex.withLock { currentClient }

    public fun hasActiveBackendClient(): Boolean = hasActiveClientFlag

    internal fun currentReconnectAttempt(): Int = reconnectAttempt

    internal fun resetReconnectAttempt() {
        reconnectAttempt = 0
    }

    internal fun incrementReconnectAttempt(): Int {
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(ConnectionPowerPolicy.offlineBackoffScheduleSeconds.size)
        return reconnectAttempt
    }

    internal fun recordScheduledOfflineRetry(attempt: Int, delaySeconds: Double) {
        val nextAtMs = currentTimeMillis() + (delaySeconds * 1_000.0).toLong().coerceAtLeast(1_000L)
        _state.update { prev ->
            if (prev.isNetworkingSuspended || !prev.isDeviceNetworkReachable || !prev.hasPairedBackend) {
                prev
            } else if (prev.isConnected && prev.activeHost?.isOnline == true) {
                prev
            } else {
                prev.copy(
                    lifecyclePhase = ConnectionLifecyclePhase.OfflineBackoff(
                        attempt = attempt,
                        nextRetrySeconds = delaySeconds,
                    ),
                    nextReconnectAtEpochMs = nextAtMs,
                )
            }
        }
    }

    internal fun setRefreshingRelayHosts(refreshing: Boolean) {
        _state.update { it.copy(isRefreshingRelayHosts = refreshing) }
    }

    public fun recordDiagnosticEvent(code: String, detail: String) {
        val sanitizedDetail = sanitizeDiagnosticDetail(detail)
        val event = ConnectionDiagnosticEvent(
            timestampEpochMs = currentTimeMillis(),
            code = code.trim().take(40).ifEmpty { "event" },
            detail = sanitizedDetail,
        )
        _state.update { prev ->
            val updated = (prev.recentDiagnosticEvents + event).takeLast(MAX_DIAGNOSTIC_EVENTS)
            prev.copy(recentDiagnosticEvents = updated)
        }
    }

    public fun formatDiagnosticsReport(
        isStreamHealthy: Boolean = false,
        isUsingShortPollingFallback: Boolean = false,
    ): String {
        val snapshot = _state.value
        val client = currentClient
        val nowMs = currentTimeMillis()
        val channelLabel = when (snapshot.activeHost?.channel) {
            RemoteConnectionChannel.CLOUD_RELAY -> "Cloud Relay"
            RemoteConnectionChannel.DIRECT_HOST -> "Direct LAN"
            null -> "Unpaired"
        }
        val transportLabel = when {
            isUsingShortPollingFallback -> "HTTP Short-Polling Fallback"
            isStreamHealthy -> "Push Stream Active"
            snapshot.isConnected -> "Unary HTTP / Reconnecting Stream"
            else -> "Idle"
        }
        val networkLabel = when {
            !snapshot.isDeviceNetworkReachable -> "Unavailable"
            snapshot.isNetworkExpensiveOrConstrained -> "Cellular / Constrained"
            else -> "Reachable"
        }
        return buildString {
            appendLine("Channel: $channelLabel")
            appendLine("Phase: ${snapshot.lifecyclePhase::class.simpleName} (${snapshot.statusText})")
            appendLine("Transport: $transportLabel")
            appendLine("Network: $networkLabel | Suspended: ${snapshot.isNetworkingSuspended}")
            if (client != null) {
                appendLine(
                    "Pool Resets: total=${client.transportPoolResetCount} " +
                        "(unary=${client.unaryPoolResetCount}, stream=${client.streamingPoolResetCount})",
                )
            }
            val events = snapshot.recentDiagnosticEvents
            if (events.isNotEmpty()) {
                appendLine("Recent Events (${events.size}):")
                for (ev in events.asReversed()) {
                    val ageSec = ((nowMs - ev.timestampEpochMs).coerceAtLeast(0L)) / 1_000L
                    appendLine("  [-${ageSec}s] ${ev.code}: ${ev.detail}")
                }
            }
        }.trimEnd()
    }

    public fun startNetworkMonitoring() {
        if (isMonitoringNetwork) return
        isMonitoringNetwork = true
        networkMonitor.start { status ->
            onNetworkStatusChanged(status)
        }
    }

    public fun stopNetworkMonitoring() {
        if (!isMonitoringNetwork) return
        isMonitoringNetwork = false
        networkMonitor.stop()
    }

    public fun onNetworkStatusChanged(status: NetworkReachabilityStatus) {
        val prevStatus = previousNetworkStatus
        previousNetworkStatus = status
        var shouldNotifyRecovery = false
        var diagnosticEvent: Pair<String, String>? = null
        _state.update { prev ->
            if (!status.isSatisfied) {
                if (prev.isDeviceNetworkReachable) {
                    diagnosticEvent = "network-lost" to "Device network path unsatisfied"
                }
                val nextPhase = when {
                    prev.isNetworkingSuspended -> prev.lifecyclePhase
                    prev.hasPairedBackend -> ConnectionLifecyclePhase.NoNetwork
                    else -> prev.lifecyclePhase
                }
                prev.copy(
                    isDeviceNetworkReachable = false,
                    isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained,
                    isConnected = false,
                    isCloudOnline = false,
                    lastPingLatencyMs = null,
                    activeHost = prev.activeHost?.copy(isOnline = false),
                    knownHosts = prev.knownHosts.map { it.copy(isOnline = false) },
                    availableRelayInstances = prev.availableRelayInstances.map {
                        it.copy(status = RelayInstanceStatus.DISCONNECTED)
                    },
                    statusText = if (prev.hasPairedBackend) "No Internet Connection" else prev.statusText,
                    lifecyclePhase = nextPhase,
                    nextReconnectAtEpochMs = null,
                )
            } else {
                val recoveredFromNoNetwork = (prevStatus != null && !prevStatus.isSatisfied) ||
                    prev.lifecyclePhase is ConnectionLifecyclePhase.NoNetwork
                val prevFp = (prevStatus as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
                val nextFp = (status as? NetworkReachabilityStatus.Satisfied)?.interfaceFingerprint
                val interfaceSwitched = prevFp != null && nextFp != null && prevFp != nextFp
                if (recoveredFromNoNetwork) {
                    diagnosticEvent = "network-recovered" to "Path restored (expensive=${status.isExpensiveOrConstrained})"
                } else if (interfaceSwitched) {
                    diagnosticEvent = "network-handoff" to "Interface changed (expensive=${status.isExpensiveOrConstrained})"
                }
                if ((recoveredFromNoNetwork || interfaceSwitched) &&
                    prev.hasPairedBackend &&
                    !prev.isNetworkingSuspended
                ) {
                    shouldNotifyRecovery = true
                }
                val nextPhase = when {
                    prev.isNetworkingSuspended -> prev.lifecyclePhase
                    recoveredFromNoNetwork && prev.hasPairedBackend -> ConnectionLifecyclePhase.Connecting
                    else -> prev.lifecyclePhase
                }
                prev.copy(
                    isDeviceNetworkReachable = true,
                    isNetworkExpensiveOrConstrained = status.isExpensiveOrConstrained,
                    lifecyclePhase = nextPhase,
                )
            }
        }
        diagnosticEvent?.let { (code, detail) -> recordDiagnosticEvent(code, detail) }
        if (shouldNotifyRecovery) {
            onNetworkRecovered?.invoke()
        }
    }

    public fun onBackground() {
        stopNetworkMonitoring()
        recordDiagnosticEvent("bg-suspend", "Networking suspended for background")
        _state.update { prev ->
            prev.copy(
                isNetworkingSuspended = true,
                lifecyclePhase = if (prev.hasPairedBackend || prev.isConnected) {
                    ConnectionLifecyclePhase.Suspended
                } else {
                    prev.lifecyclePhase
                },
                nextReconnectAtEpochMs = null,
            )
        }
    }

    public fun onForeground() {
        startNetworkMonitoring()
        recordDiagnosticEvent("fg-resume", "Networking resumed for foreground")
        _state.update { prev ->
            val resumedPhase = if (prev.lifecyclePhase is ConnectionLifecyclePhase.Suspended) {
                when {
                    !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                    prev.isConnected -> ConnectionLifecyclePhase.OnlineIdle
                    else -> ConnectionLifecyclePhase.Connecting
                }
            } else {
                prev.lifecyclePhase
            }
            prev.copy(
                isNetworkingSuspended = false,
                lifecyclePhase = resumedPhase,
            )
        }
    }

    /**
     * Immediately transitions connection state into a non-blocking connecting shell (with a clean
     * human-friendly placeholder instead of a raw UUID) so first-time QR pairing enters Home right
     * away and updates to the authoritative hostname as soon as `ListInstances` completes (~1 RTT).
     */
    public fun beginOptimisticConnectingSession(
        hostName: String,
        channel: RemoteConnectionChannel,
        endpointUrlString: String,
        instanceId: String? = null,
        isRestoringSaved: Boolean = false,
    ) {
        val trimmedUrl = endpointUrlString.trim()
        val parsed = RemoteHostInstance.parseRemoteControlTarget(trimmedUrl)
        val displayHost = friendlyPlaceholderHostName(hostName, channel)
        val resolvedId = instanceId?.trim()?.takeIf { it.isNotEmpty() && it != "unpaired" }
            ?: parsed?.instanceId?.takeIf { it.isNotEmpty() }
            ?: if (channel == RemoteConnectionChannel.DIRECT_HOST) {
                val hostPart = trimmedUrl.substringAfter("://").substringBefore('/').substringBefore(':')
                "direct-${hostPart.ifEmpty { "mac" }}"
            } else {
                displayHost
            }
        val placeholderHost = RemoteHostInstance(
            instanceId = resolvedId,
            hostname = displayHost,
            channel = channel,
            endpointUrl = trimmedUrl.ifEmpty { SapisidHashGenerator.DEFAULT_ORIGIN },
            isOnline = false,
        )
        val alreadyVerified = _state.value.hasPairedBackend && !isOptimisticInitialPairing
        isOptimisticInitialPairing = !isRestoringSaved && !alreadyVerified
        _state.update { prev ->
            val updatedHosts = mergeHostList(
                existing = prev.knownHosts.filterNot { it.instanceId == "unpaired" },
                incoming = listOf(placeholderHost),
            )
            val nextActive = if (prev.activeHost == null ||
                prev.activeHost.instanceId == "unpaired" ||
                prev.activeHost.instanceId == placeholderHost.instanceId ||
                !prev.hasPairedBackend
            ) {
                placeholderHost
            } else {
                prev.activeHost
            }
            prev.copy(
                hasPairedBackend = true,
                isConnected = false,
                isConnecting = true,
                requiresCloudSignIn = if (!isRestoringSaved) false else prev.requiresCloudSignIn,
                errorText = null,
                statusText = "Connecting · $displayHost...",
                lifecyclePhase = ConnectionLifecyclePhase.Connecting,
                activeHost = nextActive,
                knownHosts = updatedHosts,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectDirectLan(
        endpointUrlString: String,
        csrfToken: String,
        certSha256: String? = null,
        hostName: String = "Desktop",
        isRestoringSavedSession: Boolean = false,
    ): BackendHandshakeResult {
        val wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        val trimmed = endpointUrlString.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                it.copy(
                    hasPairedBackend = if (wasOptimisticInitial) false else it.hasPairedBackend,
                    errorText = "Invalid endpoint URL: $endpointUrlString",
                    isConnecting = false,
                    lifecyclePhase = if (wasOptimisticInitial) ConnectionLifecyclePhase.Disconnected else it.lifecyclePhase,
                )
            }
            throw AntigravityRpcError.InvalidEndpoint(endpointUrlString)
        }

        val hostPart = trimmed.substringAfter("://").substringBefore('/').substringBefore(':')
        val hostInstance = RemoteHostInstance(
            instanceId = "direct-${hostPart.ifEmpty { "mac" }}",
            hostname = hostName,
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = trimmed,
            isOnline = true,
            certificateFingerprintSha256 = certSha256 ?: "TOFU-LOCAL-TLS",
        )

        val generation = ++connectGeneration
        _state.update {
            it.copy(
                isConnecting = true,
                errorText = null,
                statusText = "Handshaking with ${hostPart.ifEmpty { trimmed }}...",
                lifecyclePhase = ConnectionLifecyclePhase.Connecting,
            )
        }

        val tlsConfig = TlsEngineConfig(
            pinnedFingerprintSha256 = certSha256,
            allowLocalSelfSignedTofu = true,
            bypassProxyForLocalHosts = true,
        )
        val candidate = clientFactory(hostInstance, csrfToken, null, null, null, null, tlsConfig)
        attachPersistedCapabilities(candidate)

        return try {
            val handshake = awaitHandshakeWithHardTimeout(candidate, allowCrossHostFallback = true)
            if (connectGeneration != generation) {
                candidate.close()
                throw CancellationException("Connection superseded or cancelled")
            }
            val verifiedHost = hostInstance.copy(
                hostname = handshake.resolvedHostname?.takeIf { it.isNotBlank() } ?: hostName,
                version = handshake.serverVersion,
                isOnline = handshake.isSelectedHostOnline,
                latencyMs = handshake.latencyMs,
            )
            replaceClient(candidate)
            reconnectAttempt = 0
            isOptimisticInitialPairing = false
            startNetworkMonitoring()

            val updatedHosts = mergeHostList(_state.value.knownHosts, listOf(verifiedHost))
            projectionStorage.saveKnownHosts(updatedHosts)
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = trimmed,
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    hostname = verifiedHost.hostname,
                    csrfToken = csrfToken,
                    certFingerprintSha256 = certSha256,
                    pairedAtEpochMs = currentTimeMillis(),
                )
            )
            _state.update {
                it.copy(
                    hasPairedBackend = true,
                    isConnected = handshake.isSelectedHostOnline,
                    isCloudOnline = handshake.isSelectedHostOnline,
                    isConnecting = false,
                    isDemoMode = false,
                    requiresCloudSignIn = false,
                    lifecyclePhase = ConnectionLifecyclePhase.OnlineIdle,
                    nextReconnectAtEpochMs = null,
                    statusText = "Connected · ${verifiedHost.hostname} · ${handshake.latencyMs}ms",
                    errorText = null,
                    activeHost = verifiedHost,
                    knownHosts = updatedHosts,
                    lastPingLatencyMs = handshake.latencyMs,
                )
            }
            handshake
        } catch (e: Throwable) {
            candidate.close()
            if (connectGeneration == generation) {
                handleConnectFailure(hostInstance, e, isRestoringSavedSession, wasOptimisticInitial)
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectCloudRelay(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
    ): BackendHandshakeResult = connectCloudRelayInternal(
        relayUrlString = relayUrlString,
        sessionCookie = sessionCookie,
        authUser = authUser,
        resolvedInstanceUuid = resolvedInstanceUuid,
        relayApiKey = relayApiKey,
        hostName = hostName,
        isRestoringSavedSession = isRestoringSavedSession,
        strictTargetMatch = strictTargetMatch,
        skipLiveCookieRead = false,
    )

    internal suspend fun connectCloudRelayInternal(
        relayUrlString: String,
        sessionCookie: String,
        authUser: String? = null,
        resolvedInstanceUuid: String? = null,
        relayApiKey: String? = null,
        hostName: String = "Antigravity Desktop",
        isRestoringSavedSession: Boolean = false,
        strictTargetMatch: Boolean = false,
        skipLiveCookieRead: Boolean = false,
    ): BackendHandshakeResult {
        val wasOptimisticInitial = isOptimisticInitialPairing && !isRestoringSavedSession
        val trimmedInput = relayUrlString.trim()
        val parsed = RemoteHostInstance.parseRemoteControlTarget(
            trimmedInput.ifEmpty { SapisidHashGenerator.DEFAULT_ORIGIN }
        )
        val canonicalUrl = parsed?.canonicalRelayUrlString ?: trimmedInput
        if (!canonicalUrl.startsWith("http://", ignoreCase = true) && !canonicalUrl.startsWith("https://", ignoreCase = true)) {
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                it.copy(
                    hasPairedBackend = if (wasOptimisticInitial) false else it.hasPairedBackend,
                    errorText = "Invalid Remote Control link: $relayUrlString",
                    isConnecting = false,
                    lifecyclePhase = if (wasOptimisticInitial) ConnectionLifecyclePhase.Disconnected else it.lifecyclePhase,
                )
            }
            throw AntigravityRpcError.InvalidEndpoint(relayUrlString)
        }
        val originPrefix = parsed?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
        val hasFreshExplicitAuthCookies = !isRestoringSavedSession &&
            SapisidHashGenerator.hasRequiredGoogleAuthCookies(sessionCookie)
        val liveCookie = if (skipLiveCookieRead || hasFreshExplicitAuthCookies) {
            ""
        } else {
            liveCookieProvider?.readCookieHeader(originPrefix)?.trim().orEmpty()
        }
        var trimmedCookie = if (isRestoringSavedSession) {
            SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = sessionCookie,
                liveCookieHeader = liveCookie,
            )
        } else {
            SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = liveCookie,
                liveCookieHeader = sessionCookie,
            )
        }
        var silentRenewedApiKey: String? = null
        var silentRenewedAuthUser: String? = null
        if (trimmedCookie.isEmpty()) {
            val silentOutcome = try {
                liveCookieProvider?.renewSessionSilently(
                    originUrl = originPrefix,
                    reason = if (isRestoringSavedSession) "cold-start-missing-cookie" else "connect-missing-cookie",
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            val silentCookieHeader = silentOutcome?.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (silentOutcome != null &&
                !silentOutcome.requiresInteractiveSignIn &&
                silentCookieHeader != null
            ) {
                val sanitizedSilent = SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(silentCookieHeader)
                if (SapisidHashGenerator.hasRequiredGoogleAuthCookies(sanitizedSilent)) {
                    trimmedCookie = sanitizedSilent
                    silentRenewedApiKey = silentOutcome.relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
                    silentRenewedAuthUser = silentOutcome.authUser?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
        }
        if (trimmedCookie.isEmpty()) {
            val backoffDelay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                0,
                powerStateProvider.isLowPowerModeEnabled,
            )
            if (wasOptimisticInitial) {
                isOptimisticInitialPairing = false
            }
            _state.update {
                val keepPaired = it.hasPairedBackend && !wasOptimisticInitial
                it.copy(
                    hasPairedBackend = keepPaired,
                    isConnected = false,
                    isConnecting = false,
                    requiresCloudSignIn = true,
                    lifecyclePhase = if (keepPaired) {
                        ConnectionLifecyclePhase.OfflineBackoff(attempt = 0, nextRetrySeconds = backoffDelay)
                    } else {
                        ConnectionLifecyclePhase.Disconnected
                    },
                    errorText = "Google Sign-In required to pair via Cloud Relay.",
                    statusText = "Google Sign-In Expired",
                )
            }
            throw AntigravityRpcError.Unauthorized("Missing Google session cookie")
        }

        val effectiveAuth = authUser ?: silentRenewedAuthUser ?: parsed?.authUser
        val initialId = parsed?.instanceId?.takeIf { it.isNotEmpty() } ?: "auto"
        val cleanInitialHostName = friendlyPlaceholderHostName(hostName, RemoteConnectionChannel.CLOUD_RELAY)
        val hostInstance = RemoteHostInstance(
            instanceId = resolvedInstanceUuid ?: initialId,
            hostname = cleanInitialHostName,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = canonicalUrl,
            isOnline = true,
        )

        val generation = ++connectGeneration
        _state.update {
            it.copy(
                isConnecting = true,
                requiresCloudSignIn = if (hasFreshExplicitAuthCookies) false else it.requiresCloudSignIn,
                errorText = null,
                statusText = "Connecting · $cleanInitialHostName...",
                lifecyclePhase = ConnectionLifecyclePhase.Connecting,
            )
        }

        val tlsConfig = TlsEngineConfig(
            pinnedFingerprintSha256 = null,
            allowLocalSelfSignedTofu = false,
            bypassProxyForLocalHosts = true,
        )
        val effectiveApiKey = relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: silentRenewedApiKey
            ?: if (isRestoringSavedSession) {
                secretStore.loadCredentials()?.relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        val candidate = clientFactory(hostInstance, null, trimmedCookie, effectiveAuth, resolvedInstanceUuid, effectiveApiKey, tlsConfig)
        attachPersistedCapabilities(candidate)
        if (isRestoringSavedSession) {
            if (isDirectCloudAccountNegativeCached(originPrefix, effectiveAuth)) {
                candidate.seedDirectCloudAccountUnavailable(true)
            }
        } else {
            clearDirectCloudAccountNegativeCache(originPrefix, effectiveAuth)
            if (hasFreshExplicitAuthCookies) {
                candidate.setSuppressSilentRenewalDuringHandshake(true)
            }
        }

        return try {
            val handshake = awaitHandshakeWithHardTimeout(
                candidate = candidate,
                allowCrossHostFallback = !strictTargetMatch,
                onRelayResolved = { resolution ->
                    if (connectGeneration != generation) return@awaitHandshakeWithHardTimeout
                    val resolvedName = resolution.selected.name.trim().ifBlank { cleanInitialHostName }
                    val resolvedUuid = resolution.selected.uuid.trim().ifBlank { hostInstance.instanceId }
                    val resolvedRelayUrl = "${originPrefix.trimEnd('/')}/r/$resolvedUuid"
                    val resolvedHost = RemoteHostInstance(
                        instanceId = resolvedUuid,
                        hostname = resolvedName,
                        version = resolution.selected.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = resolvedRelayUrl,
                        isOnline = resolution.selected.status.isReachable,
                    )
                    val resolvedPeers = resolution.allInstances.map { inst ->
                        RemoteHostInstance(
                            instanceId = inst.uuid,
                            hostname = inst.name,
                            version = inst.version,
                            channel = RemoteConnectionChannel.CLOUD_RELAY,
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                            isOnline = inst.status.isReachable,
                        )
                    }
                    _state.update { prev ->
                        if (connectGeneration != generation) return@update prev
                        prev.copy(
                            requiresCloudSignIn = false,
                            errorText = null,
                            activeHost = resolvedHost,
                            knownHosts = mergeHostList(
                                existing = prev.knownHosts.filterNot { it.instanceId == "unpaired" },
                                incoming = listOf(resolvedHost) + resolvedPeers,
                                markAbsentCloudRelayOffline = resolvedPeers.isNotEmpty(),
                            ),
                            availableRelayInstances = resolution.allInstances,
                            activeAuthUser = resolution.matchedAuthUser.ifBlank { prev.activeAuthUser },
                            statusText = "Syncing · $resolvedName...",
                        )
                    }
                },
            )
            if (connectGeneration != generation) {
                candidate.close()
                throw CancellationException("Connection superseded or cancelled")
            }
            val finalHostName = handshake.resolvedHostname?.takeIf { it.isNotBlank() } ?: cleanInitialHostName
            val finalUuid = handshake.resolvedInstanceUuid?.takeIf { it.isNotBlank() } ?: hostInstance.instanceId
            val finalAuthUser = handshake.resolvedAuthUser ?: effectiveAuth ?: "0"
            if (candidate.hasObservedDirectCloudAccountUnavailable()) {
                recordDirectCloudAccountUnavailable(originPrefix, finalAuthUser)
                if (effectiveAuth != null && effectiveAuth != finalAuthUser) {
                    recordDirectCloudAccountUnavailable(originPrefix, effectiveAuth)
                }
            } else if (handshake.isCloudReachable) {
                clearDirectCloudAccountNegativeCache(originPrefix, finalAuthUser)
            }
            val finalApiKey = candidate.currentRelayApiKey() ?: handshake.resolvedRelayApiKey ?: effectiveApiKey
            val finalRelayUrl = "${originPrefix.trimEnd('/')}/r/$finalUuid"

            val verifiedHost = RemoteHostInstance(
                instanceId = finalUuid,
                hostname = finalHostName,
                version = handshake.serverVersion,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = finalRelayUrl,
                isOnline = handshake.isSelectedHostOnline,
                latencyMs = handshake.latencyMs,
            )

            replaceClient(candidate)
            reconnectAttempt = 0
            isOptimisticInitialPairing = false
            startNetworkMonitoring()

            val relayHosts = handshake.availableRelayInstances.map { inst ->
                RemoteHostInstance(
                    instanceId = inst.uuid,
                    hostname = inst.name,
                    version = inst.version,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                    isOnline = inst.status.isReachable,
                    latencyMs = handshake.latencyMs,
                )
            }
            val updatedHosts = mergeHostList(
                existing = _state.value.knownHosts,
                incoming = listOf(verifiedHost) + relayHosts,
                markAbsentCloudRelayOffline = handshake.availableRelayInstances.isNotEmpty(),
            )
            projectionStorage.saveKnownHosts(updatedHosts)
            secretStore.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = finalRelayUrl,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = finalHostName,
                    sessionCookie = null,
                    authUser = finalAuthUser,
                    resolvedInstanceUuid = finalUuid,
                    relayApiKey = finalApiKey,
                    pairedAtEpochMs = currentTimeMillis(),
                ).sanitizedForCloudRelayStorage(stripSessionCookie = true)
            )

            val cloudOnline = handshake.isCloudReachable || handshake.isSelectedHostOnline
            val offlineDelaySec = if (handshake.isSelectedHostOnline) {
                null
            } else {
                ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(0, powerStateProvider.isLowPowerModeEnabled)
            }
            val phase = if (handshake.isSelectedHostOnline) {
                ConnectionLifecyclePhase.OnlineIdle
            } else {
                ConnectionLifecyclePhase.OfflineBackoff(attempt = 0, nextRetrySeconds = offlineDelaySec!!)
            }
            val nextRetryAt = offlineDelaySec?.let { currentTimeMillis() + (it * 1_000.0).toLong() }
            _state.update {
                it.copy(
                    hasPairedBackend = true,
                    isConnected = handshake.isSelectedHostOnline,
                    isCloudOnline = cloudOnline,
                    isConnecting = false,
                    isDemoMode = false,
                    requiresCloudSignIn = false,
                    lifecyclePhase = phase,
                    nextReconnectAtEpochMs = nextRetryAt,
                    statusText = when {
                        handshake.isSelectedHostOnline -> "Connected · $finalHostName · ${handshake.latencyMs}ms"
                        cloudOnline -> "Cloud Online · Local hosts offline"
                        else -> "Offline · $finalHostName"
                    },
                    errorText = when {
                        handshake.isSelectedHostOnline -> null
                        cloudOnline -> null
                        else -> "$finalHostName is currently offline."
                    },
                    activeHost = verifiedHost,
                    knownHosts = updatedHosts,
                    availableRelayInstances = handshake.availableRelayInstances,
                    activeAuthUser = finalAuthUser,
                    lastPingLatencyMs = handshake.latencyMs,
                )
            }
            handshake.copy(resolvedRelayApiKey = finalApiKey)
        } catch (e: Throwable) {
            val keepClientForDirectCloud = e !is CancellationException &&
                e !is AntigravityRpcError.Unauthorized &&
                (isRestoringSavedSession || (_state.value.hasPairedBackend && !wasOptimisticInitial)) &&
                connectGeneration == generation &&
                activeClient() == null
            if (keepClientForDirectCloud) {
                val prevState = _state.value
                val offlineRelayInstances = if (prevState.availableRelayInstances.isNotEmpty()) {
                    prevState.availableRelayInstances.map { it.copy(status = RelayInstanceStatus.DISCONNECTED) }
                } else {
                    prevState.knownHosts
                        .filter { it.channel == RemoteConnectionChannel.CLOUD_RELAY && it.instanceId != "unpaired" }
                        .map {
                            RelayInstanceInfo(
                                uuid = it.instanceId,
                                name = it.hostname,
                                version = it.version,
                                status = RelayInstanceStatus.DISCONNECTED,
                            )
                        }
                }
                candidate.seedRelayState(
                    resolvedInstanceUuid = resolvedInstanceUuid,
                    authUser = effectiveAuth,
                    relayApiKey = effectiveApiKey,
                    relayInstances = offlineRelayInstances,
                )
                replaceClient(candidate)
            } else {
                candidate.close()
            }
            if (connectGeneration == generation) {
                handleConnectFailure(hostInstance, e, isRestoringSavedSession, wasOptimisticInitial)
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun connectWithPairingUri(
        rawUri: String,
        fallbackCookie: String = "",
    ): BackendHandshakeResult {
        val trimmed = rawUri.trim()
        if (RemoteHostInstance.isDirectLanPairingUri(trimmed)) {
            val queryStr = trimmed.substringAfter('?', "")
            val params = parseSimpleQuery(queryStr)
            val targetUrl = params["url"] ?: throw AntigravityRpcError.InvalidEndpoint(trimmed)
            val csrf = params["csrf"].orEmpty()
            val sha256 = params["sha256"]
            val name = params["name"]?.takeIf { it.isNotBlank() } ?: "Desktop"
            return connectDirectLan(
                endpointUrlString = targetUrl,
                csrfToken = csrf,
                certSha256 = sha256,
                hostName = name,
            )
        }
        val parsed = RemoteHostInstance.parseRemoteControlTarget(trimmed)
        if (parsed != null) {
            val savedCreds = secretStore.loadCredentials()
            val liveCookie = liveCookieProvider?.readCookieHeader(parsed.relayOrigin)?.trim().orEmpty()
            val mergedSavedOrLive = SapisidHashGenerator.mergeRelayCookieHeaders(
                fallbackCookieHeader = savedCreds?.sessionCookie.orEmpty(),
                liveCookieHeader = liveCookie,
            )
            val cookie = fallbackCookie.trim().ifEmpty { mergedSavedOrLive }
            val authUser = parsed.authUser ?: savedCreds?.authUser
            return connectCloudRelay(
                relayUrlString = trimmed,
                sessionCookie = cookie,
                authUser = authUser,
                relayApiKey = savedCreds?.relayApiKey,
                hostName = parsed.instanceId.ifEmpty { "Antigravity Desktop" },
            )
        }
        return connectDirectLan(endpointUrlString = trimmed, csrfToken = fallbackCookie)
    }

    @Throws(Throwable::class)
    public suspend fun restoreSavedSession(): BackendHandshakeResult? =
        restoreSavedSessionInternal(strictTargetMatchOverride = null)

    internal suspend fun restoreSavedSessionInternal(
        strictTargetMatchOverride: Boolean? = null,
    ): BackendHandshakeResult? {
        val saved = secretStore.loadCredentials() ?: return null
        // Always hydrate cached knownHosts as offline until the live handshake confirms reachability,
        // preventing stale disk cache from falsely showing a sleeping/powered-off host as online.
        val cachedHosts = projectionStorage.loadKnownHosts().map { it.copy(isOnline = false) }
        if (cachedHosts.isNotEmpty()) {
            val cachedActive = cachedHosts.firstOrNull {
                it.instanceId == saved.resolvedInstanceUuid || it.hostname == saved.hostname
            } ?: cachedHosts.first()
            _state.update {
                it.copy(
                    knownHosts = cachedHosts,
                    activeHost = it.activeHost ?: cachedActive,
                    hasPairedBackend = true,
                )
            }
        }
        return when (saved.channel) {
            RemoteConnectionChannel.DIRECT_HOST -> connectDirectLan(
                endpointUrlString = saved.endpointUrlString,
                csrfToken = saved.csrfToken.orEmpty(),
                certSha256 = saved.certFingerprintSha256,
                hostName = saved.hostname,
                isRestoringSavedSession = true,
            )
            RemoteConnectionChannel.CLOUD_RELAY -> {
                val legacyCookie = saved.sessionCookie
                    ?.let(SapisidHashGenerator::sanitizeGoogleRelayCookieHeader)
                    .orEmpty()
                val originPrefix = RemoteHostInstance.parseRemoteControlTarget(saved.endpointUrlString)?.relayOrigin
                    ?: SapisidHashGenerator.DEFAULT_ORIGIN
                val liveCookie = liveCookieProvider?.readCookieHeader(originPrefix)?.trim().orEmpty()
                val sanitizedSaved = saved.sanitizedForCloudRelayStorage(stripSessionCookie = true)
                if (liveCookie.isEmpty() && legacyCookie.isNotEmpty() && liveCookieProvider != null) {
                    // One-time upgrade migration into native browser Cookie Jar before scrubbing secretStore.
                    val seedHeaders = legacyCookie.split(';')
                        .map { it.trim() }
                        .filter { '=' in it }
                        .map { "$it; Domain=.google.com; Path=/; Secure" }
                    if (seedHeaders.isNotEmpty()) {
                        liveCookieProvider.applySetCookieHeaders(
                            originUrl = originPrefix,
                            setCookieHeaders = seedHeaders,
                        )
                    }
                }
                if (sanitizedSaved != saved && (liveCookie.isNotEmpty() || liveCookieProvider != null)) {
                    secretStore.saveCredentials(sanitizedSaved)
                }
                val effectiveCookie = if (liveCookie.isNotEmpty()) liveCookie else legacyCookie
                connectCloudRelayInternal(
                    relayUrlString = sanitizedSaved.endpointUrlString,
                    sessionCookie = effectiveCookie,
                    authUser = sanitizedSaved.authUser,
                    resolvedInstanceUuid = sanitizedSaved.resolvedInstanceUuid,
                    relayApiKey = sanitizedSaved.relayApiKey,
                    hostName = sanitizedSaved.hostname,
                    isRestoringSavedSession = true,
                    strictTargetMatch = strictTargetMatchOverride ?: false,
                    skipLiveCookieRead = true,
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult = probeHostReachabilityInternal(
        allowCrossHostFallback = allowCrossHostFallback,
        verifyEndToEnd = verifyEndToEnd,
        deferOfflineTransition = false,
    )

    internal suspend fun probeHostReachabilityInternal(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
        deferOfflineTransition: Boolean = false,
    ): HostReachabilityProbeResult {
        val existingClient = activeClient()
        if (existingClient == null) {
            // Self-heal when an earlier cold-start handshake timed out or was cancelled before a KMP
            // client could be retained: restore from persisted credentials instead of failing forever
            // with `503 No active backend client` inside offline backoff probes.
            val restored = restoreSavedSessionInternal(
                strictTargetMatchOverride = !allowCrossHostFallback,
            ) ?: throw AntigravityRpcError.HttpError(503, "No active backend client")
            val matchedActive = restored.availableRelayInstances.firstOrNull {
                it.uuid == restored.resolvedInstanceUuid
            }
            return HostReachabilityProbeResult(
                latencyMs = restored.latencyMs,
                availableRelayInstances = restored.availableRelayInstances,
                activeRelayInstance = matchedActive,
                relayTopologyChanged = true,
                relayMetadataChanged = true,
                isSelectedHostOnline = restored.isSelectedHostOnline,
                isCloudReachable = restored.isCloudReachable,
            )
        }
        val client = existingClient
        val stateAtStart = _state.value
        val probeStartedHostId = stateAtStart.activeHost?.instanceId
        val result = try {
            client.probeHostReachability(
                allowCrossHostFallback = allowCrossHostFallback,
                verifyEndToEnd = verifyEndToEnd,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            recordDiagnosticEvent("probe-error", e.message ?: e::class.simpleName ?: "probe failed")
            if (isBackendOfflineError(e)) {
                val isDefiniteOffline = e is AntigravityRpcError.Unauthorized ||
                    ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e) ||
                    (e is AntigravityRpcError.HttpError && e.statusCode == 503 && e.body.contains("no reachable", ignoreCase = true))
                val isCloudRelayCurrentlyOnline = stateAtStart.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    (stateAtStart.isConnected || stateAtStart.isCloudOnline || stateAtStart.availableRelayInstances.any { it.status.isReachable })
                if (isDefiniteOffline || !isCloudRelayCurrentlyOnline) {
                    markAllChannelHostsOffline(
                        error = e,
                        preserveCloudOnline = stateAtStart.isCloudOnline && e !is AntigravityRpcError.Unauthorized && !isDefiniteOffline,
                    )
                }
            }
            throw e
        }

        // Soft-offline protection: during automatic foreground heartbeats on an already-online
        // Cloud Relay host, defer committing an unexpected `!isSelectedHostOnline` flip so the
        // coordinator can run one confirmation probe after a brief settle window without flashing
        // a spurious red `Offline` pill on transient 2-3s Mac tunnel reconnects.
        val shouldDeferOfflineCommit = deferOfflineTransition &&
            !result.isSelectedHostOnline &&
            stateAtStart.isConnected &&
            stateAtStart.activeHost?.isOnline == true &&
            stateAtStart.activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            stateAtStart.isDeviceNetworkReachable
        if (shouldDeferOfflineCommit) {
            recordDiagnosticEvent("soft-offline-pending", "Relay reported host offline; rechecking before UI flip")
            return result
        }

        val wasOnline = stateAtStart.isConnected && stateAtStart.activeHost?.isOnline == true
        if (result.isSelectedHostOnline) {
            reconnectAttempt = 0
            if (!wasOnline) {
                recordDiagnosticEvent("probe-recovered", "Host reachable (${result.latencyMs}ms)")
            }
        } else if (wasOnline) {
            recordDiagnosticEvent("probe-offline", "Host offline (e2e=$verifyEndToEnd)")
        }
        var hostsToPersist: List<RemoteHostInstance>? = null
        var rotatedHostToPersist: Pair<RelayInstanceInfo, String>? = null
        var rotatedScopeToPersist: AgentsHostFilterScope.LocalHost? = null
        _state.update { prev ->
            val hasFreshRelaySnapshot = result.availableRelayInstances.isNotEmpty()
            val nextRelayInstances = if (hasFreshRelaySnapshot) {
                result.availableRelayInstances
            } else {
                prev.availableRelayInstances
            }
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                prev.activeHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN

            val activeHostSwitched = probeStartedHostId != null &&
                prev.activeHost?.instanceId != probeStartedHostId
            val allowActiveReplacement = !activeHostSwitched &&
                (allowCrossHostFallback && prev.selectedHostScope !is AgentsHostFilterScope.LocalHost)

            val prevHost = prev.activeHost
            val localScope = prev.selectedHostScope as? AgentsHostFilterScope.LocalHost
            val incomingActive = result.activeRelayInstance
            val isSameHostRotation = !activeHostSwitched &&
                prevHost != null &&
                incomingActive != null &&
                incomingActive.status.isReachable &&
                incomingActive.uuid != prevHost.instanceId &&
                nextRelayInstances.none { it.uuid == prevHost.instanceId && it.status.isReachable } &&
                (
                    (prevHost.hostname.isNotBlank() &&
                        !incomingActive.name.trim().equals(prevHost.hostname.trim(), ignoreCase = true) &&
                        incomingActive.sameHostFamily(prevHost.hostname)) ||
                    (localScope != null && localScope.name.isNotBlank() &&
                        !incomingActive.name.trim().equals(localScope.name.trim(), ignoreCase = true) &&
                        incomingActive.sameHostFamily(localScope.name))
                )

            val candidateInst = incomingActive?.takeIf { inst ->
                !activeHostSwitched && (
                    allowActiveReplacement ||
                        isSameHostRotation ||
                        prevHost == null ||
                        inst.uuid == prevHost.instanceId
                    )
            }
            if (isSameHostRotation && candidateInst != null) {
                rotatedHostToPersist = candidateInst to originPrefix
                if (localScope != null) {
                    rotatedScopeToPersist = AgentsHostFilterScope.LocalHost(candidateInst.uuid, candidateInst.name)
                }
            }
            val nextActiveHost = candidateInst?.let { inst ->
                val base = prevHost
                if (base != null) {
                    base.copy(
                        instanceId = inst.uuid,
                        hostname = inst.name.ifBlank { base.hostname },
                        version = inst.version.ifBlank { base.version },
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = result.isSelectedHostOnline,
                        latencyMs = result.latencyMs,
                    )
                } else {
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = result.isSelectedHostOnline,
                        latencyMs = result.latencyMs,
                    )
                }
            } ?: prevHost?.let { active ->
                if (activeHostSwitched) {
                    if (hasFreshRelaySnapshot && active.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                        val matched = nextRelayInstances.firstOrNull { it.uuid == active.instanceId }
                        active.copy(
                            hostname = matched?.name?.takeIf { it.isNotBlank() } ?: active.hostname,
                            version = matched?.version?.takeIf { it.isNotBlank() } ?: active.version,
                            isOnline = matched?.status?.isReachable == true,
                        )
                    } else {
                        active
                    }
                } else {
                    val activeStillPresent = !hasFreshRelaySnapshot ||
                        active.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                        nextRelayInstances.any { it.uuid == active.instanceId && it.status.isReachable }
                    active.copy(
                        isOnline = result.isSelectedHostOnline && activeStillPresent,
                        latencyMs = result.latencyMs,
                    )
                }
            }

            val nextKnownHosts = if (hasFreshRelaySnapshot) {
                val incomingRelayHosts = nextRelayInstances.map { inst ->
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = inst.status.isReachable,
                        latencyMs = result.latencyMs,
                    )
                }
                val merged = mergeHostList(
                    existing = prev.knownHosts,
                    incoming = incomingRelayHosts,
                    markAbsentCloudRelayOffline = true,
                )
                if (merged != prev.knownHosts) {
                    hostsToPersist = merged
                }
                merged
            } else if (nextActiveHost != null) {
                prev.knownHosts.map { host ->
                    if (host.instanceId == nextActiveHost.instanceId) nextActiveHost else host
                }
            } else {
                prev.knownHosts
            }

            val isOnlineNow = if (activeHostSwitched) {
                nextActiveHost?.isOnline == true
            } else {
                result.isSelectedHostOnline && (nextActiveHost?.isOnline != false)
            }
            val cloudOnlineNow = if (!prev.isDeviceNetworkReachable) {
                false
            } else if (nextActiveHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                result.isCloudReachable || isOnlineNow || nextRelayInstances.any { it.status.isReachable }
            } else {
                isOnlineNow
            }
            val displayHostName = nextActiveHost?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val nextScope = rotatedScopeToPersist ?: prev.selectedHostScope
            val nextPhase = if (isOnlineNow) {
                ConnectionLifecyclePhase.OnlineIdle
            } else if (!prev.isDeviceNetworkReachable) {
                ConnectionLifecyclePhase.NoNetwork
            } else {
                val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                    reconnectAttempt,
                    powerStateProvider.isLowPowerModeEnabled,
                )
                ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
            }
            prev.copy(
                isConnected = isOnlineNow,
                isCloudOnline = cloudOnlineNow,
                requiresCloudSignIn = if (cloudOnlineNow || isOnlineNow) false else prev.requiresCloudSignIn,
                lastPingLatencyMs = if (isOnlineNow || cloudOnlineNow) {
                    if (activeHostSwitched) prev.lastPingLatencyMs else result.latencyMs
                } else {
                    null
                },
                activeHost = nextActiveHost,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                selectedHostScope = nextScope,
                errorText = if (isOnlineNow || cloudOnlineNow) null else prev.errorText,
                statusText = when {
                    isOnlineNow -> if (activeHostSwitched) "Connected · $displayHostName" else "Connected · $displayHostName · ${result.latencyMs}ms"
                    cloudOnlineNow -> "Cloud Online · Local hosts offline"
                    else -> "Offline · $displayHostName"
                },
                lifecyclePhase = nextPhase,
                nextReconnectAtEpochMs = if (isOnlineNow || !prev.isDeviceNetworkReachable) null else prev.nextReconnectAtEpochMs,
            )
        }
        rotatedScopeToPersist?.let { scope ->
            preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, "local:${scope.id}|${scope.name}")
        }
        rotatedHostToPersist?.let { (inst, originPrefix) ->
            try {
                client.setTargetRelayInstance(inst.uuid, inst.name)
                val saved = secretStore.loadCredentials()
                if (saved != null && saved.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    val nextUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}"
                    secretStore.saveCredentials(
                        saved.copy(
                            endpointUrlString = nextUrl,
                            hostname = inst.name.ifBlank { saved.hostname },
                            resolvedInstanceUuid = inst.uuid,
                        ).sanitizedForCloudRelayStorage(stripSessionCookie = true),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort rotated host persistence.
            }
        }
        hostsToPersist?.let { updated ->
            try {
                projectionStorage.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
        return result
    }

    /**
     * Propagates an authoritative Cloud Relay `ListInstances` snapshot (from federated workspace sync
     * or deferred handshake hydration) back into [ConnectionState] so `availableRelayInstances`,
     * `knownHosts[*].isOnline`, `activeHost.isOnline`, and `isConnected` never go stale.
     */
    @Throws(Throwable::class)
    public suspend fun syncRelayInstances(
        instances: List<RelayInstanceInfo>,
        latencyMs: Int? = null,
        succeededInstanceUuids: Collection<String> = emptyList(),
        allowCrossHostPromotion: Boolean = false,
        cloudSucceeded: Boolean? = null,
    ) {
        if (instances.isEmpty() && cloudSucceeded != true) return
        val succeededSet = succeededInstanceUuids.filter { it.isNotBlank() }.toSet()
        var hostsToPersist: List<RemoteHostInstance>? = null
        var promotedRelayInstance: RelayInstanceInfo? = null

        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable) {
                return@update prev
            }
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                prev.activeHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
            val effectiveLatency = latencyMs?.takeIf { it > 0 } ?: prev.lastPingLatencyMs ?: prev.activeHost?.latencyMs ?: 0

            val hasInstanceList = instances.isNotEmpty()
            val nextKnownHosts = if (hasInstanceList) {
                val incomingRelayHosts = instances.map { inst ->
                    RemoteHostInstance(
                        instanceId = inst.uuid,
                        hostname = inst.name,
                        version = inst.version,
                        channel = RemoteConnectionChannel.CLOUD_RELAY,
                        endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                        isOnline = inst.status.isReachable,
                        latencyMs = effectiveLatency,
                    )
                }
                val merged = mergeHostList(
                    existing = prev.knownHosts,
                    incoming = incomingRelayHosts,
                    markAbsentCloudRelayOffline = true,
                )
                if (merged != prev.knownHosts) {
                    hostsToPersist = merged
                }
                merged
            } else {
                prev.knownHosts
            }

            val currentActive = prev.activeHost
            val matchedActive = if (hasInstanceList) {
                currentActive?.let { active ->
                    instances.firstOrNull { it.uuid == active.instanceId }
                }
            } else {
                null
            }
            val nextActive: RemoteHostInstance? = when {
                !hasInstanceList -> currentActive
                currentActive == null -> {
                    val chosen = instances.firstOrNull { it.uuid in succeededSet && it.status.isReachable }
                        ?: instances.firstOrNull { it.status.isReachable }
                        ?: instances.firstOrNull()
                    chosen?.let { inst ->
                        RemoteHostInstance(
                            instanceId = inst.uuid,
                            hostname = inst.name,
                            version = inst.version,
                            channel = RemoteConnectionChannel.CLOUD_RELAY,
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${inst.uuid}",
                            isOnline = inst.status.isReachable,
                            latencyMs = effectiveLatency,
                        )
                    }
                }
                currentActive.channel != RemoteConnectionChannel.CLOUD_RELAY -> currentActive
                matchedActive != null && matchedActive.status.isReachable -> currentActive.copy(
                    hostname = matchedActive.name.ifBlank { currentActive.hostname },
                    version = matchedActive.version.ifBlank { currentActive.version },
                    isOnline = true,
                    latencyMs = effectiveLatency,
                )
                allowCrossHostPromotion -> {
                    val onlinePeer = instances.firstOrNull { it.uuid in succeededSet && it.status.isReachable }
                        ?: instances.firstOrNull { it.status.isReachable }
                    if (onlinePeer != null) {
                        promotedRelayInstance = onlinePeer
                        currentActive.copy(
                            instanceId = onlinePeer.uuid,
                            hostname = onlinePeer.name.ifBlank { currentActive.hostname },
                            version = onlinePeer.version.ifBlank { currentActive.version },
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${onlinePeer.uuid}",
                            isOnline = true,
                            latencyMs = effectiveLatency,
                        )
                    } else {
                        currentActive.copy(
                            hostname = matchedActive?.name?.takeIf { it.isNotBlank() } ?: currentActive.hostname,
                            version = matchedActive?.version?.takeIf { it.isNotBlank() } ?: currentActive.version,
                            isOnline = false,
                        )
                    }
                }
                else -> {
                    val sameFamilyOnline = instances.firstOrNull { inst ->
                        inst.uuid != currentActive.instanceId &&
                            inst.status.isReachable &&
                            currentActive.hostname.isNotBlank() &&
                            !inst.name.trim().equals(currentActive.hostname.trim(), ignoreCase = true) &&
                            inst.sameHostFamily(currentActive.hostname)
                    }
                    if (sameFamilyOnline != null) {
                        promotedRelayInstance = sameFamilyOnline
                        currentActive.copy(
                            instanceId = sameFamilyOnline.uuid,
                            hostname = sameFamilyOnline.name.ifBlank { currentActive.hostname },
                            version = sameFamilyOnline.version.ifBlank { currentActive.version },
                            endpointUrl = "${originPrefix.trimEnd('/')}/r/${sameFamilyOnline.uuid}",
                            isOnline = true,
                            latencyMs = effectiveLatency,
                        )
                    } else {
                        currentActive.copy(
                            hostname = matchedActive?.name?.takeIf { it.isNotBlank() } ?: currentActive.hostname,
                            version = matchedActive?.version?.takeIf { it.isNotBlank() } ?: currentActive.version,
                            isOnline = false,
                        )
                    }
                }
            }

            val activeIsOnline = nextActive?.isOnline == true
            if (activeIsOnline) {
                reconnectAttempt = 0
            }
            val nextCloudOnline = when {
                cloudSucceeded == true -> true
                activeIsOnline || instances.any { it.status.isReachable } -> true
                else -> prev.isCloudOnline
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val nextStatusText = when {
                activeIsOnline && effectiveLatency > 0 -> "Connected · $displayName · ${effectiveLatency}ms"
                activeIsOnline -> "Connected · $displayName"
                nextCloudOnline -> "Cloud Online · Local hosts offline"
                else -> "Offline · $displayName"
            }
            val nextPhase = when {
                prev.isNetworkingSuspended -> prev.lifecyclePhase
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                activeIsOnline -> ConnectionLifecyclePhase.OnlineIdle
                else -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
            }
            val nextScope = if (promotedRelayInstance != null && prev.selectedHostScope is AgentsHostFilterScope.LocalHost) {
                val promoted = promotedRelayInstance!!
                AgentsHostFilterScope.LocalHost(promoted.uuid, promoted.name)
            } else {
                prev.selectedHostScope
            }
            prev.copy(
                isConnected = activeIsOnline,
                isCloudOnline = nextCloudOnline,
                requiresCloudSignIn = if (nextCloudOnline || activeIsOnline) false else prev.requiresCloudSignIn,
                lastPingLatencyMs = if ((activeIsOnline || nextCloudOnline) && effectiveLatency > 0) effectiveLatency else prev.lastPingLatencyMs,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                availableRelayInstances = if (hasInstanceList) instances else prev.availableRelayInstances,
                selectedHostScope = nextScope,
                errorText = if (activeIsOnline || nextCloudOnline) null else prev.errorText,
                statusText = nextStatusText,
                lifecyclePhase = nextPhase,
                nextReconnectAtEpochMs = if (activeIsOnline) null else prev.nextReconnectAtEpochMs,
            )
        }
        promotedRelayInstance?.let { inst ->
            activeClient()?.setTargetRelayInstance(inst.uuid, inst.name)
            if (_state.value.selectedHostScope is AgentsHostFilterScope.LocalHost) {
                preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, "local:${inst.uuid}|${inst.name}")
            }
        }
        hostsToPersist?.let { updated ->
            try {
                projectionStorage.saveKnownHosts(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort knownHosts cache persistence.
            }
        }
    }

    public fun markBackendConnected(latencyMs: Int? = null) {
        reconnectAttempt = 0
        _state.update { prev ->
            if (!prev.isDeviceNetworkReachable) return@update prev
            val effectiveLatency = latencyMs?.takeIf { it > 0 } ?: prev.lastPingLatencyMs ?: prev.activeHost?.latencyMs ?: 0
            val nextActive = prev.activeHost?.copy(isOnline = true, latencyMs = effectiveLatency)
            val nextKnownHosts = if (nextActive != null) {
                prev.knownHosts.map { host ->
                    if (host.instanceId == nextActive.instanceId) nextActive else host
                }
            } else {
                prev.knownHosts
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            prev.copy(
                isConnected = true,
                isCloudOnline = true,
                requiresCloudSignIn = false,
                lastPingLatencyMs = if (effectiveLatency > 0) effectiveLatency else prev.lastPingLatencyMs,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                errorText = null,
                statusText = if (effectiveLatency > 0) "Connected · $displayName · ${effectiveLatency}ms" else "Connected · $displayName",
                lifecyclePhase = if (prev.isNetworkingSuspended) prev.lifecyclePhase else ConnectionLifecyclePhase.OnlineIdle,
                nextReconnectAtEpochMs = null,
            )
        }
    }

    public fun markAllChannelHostsOffline(
        error: Throwable? = null,
        errorMessage: String? = null,
        preserveCloudOnline: Boolean = false,
    ) {
        val isAuthError = error is AntigravityRpcError.Unauthorized
        val resolvedMsg = errorMessage ?: when (error) {
            is AntigravityRpcError.Unauthorized -> error.detail.ifBlank { "Google session unauthorized: please sign in again." }
            is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            else -> error?.message
        }
        recordDiagnosticEvent(
            code = if (isAuthError) "auth-expired" else "hosts-offline",
            detail = resolvedMsg ?: "Hosts marked offline",
        )
        _state.update { prev ->
            val channel = prev.activeHost?.channel
            val nextCloudOnline = preserveCloudOnline &&
                prev.isDeviceNetworkReachable &&
                !isAuthError &&
                channel == RemoteConnectionChannel.CLOUD_RELAY &&
                prev.isCloudOnline
            val nextActive = prev.activeHost?.copy(isOnline = false)
            val nextKnownHosts = prev.knownHosts.map { h ->
                if (channel == null || h.channel == channel || !prev.isDeviceNetworkReachable) {
                    h.copy(isOnline = false)
                } else {
                    h
                }
            }
            val nextRelayInstances = prev.availableRelayInstances.map { inst ->
                inst.copy(status = RelayInstanceStatus.DISCONNECTED)
            }
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val statusText = when {
                !prev.isDeviceNetworkReachable -> "No Internet Connection"
                isAuthError && channel == RemoteConnectionChannel.CLOUD_RELAY -> "Google Sign-In Expired"
                isAuthError -> "Auth Expired · $displayName"
                nextCloudOnline -> "Cloud Online · Local hosts offline"
                else -> "Offline · $displayName"
            }
            val phase = when {
                prev.isNetworkingSuspended -> ConnectionLifecyclePhase.Suspended
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                prev.hasPairedBackend -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
                else -> ConnectionLifecyclePhase.Disconnected
            }
            prev.copy(
                isConnected = false,
                isCloudOnline = nextCloudOnline,
                requiresCloudSignIn = if (isAuthError && channel == RemoteConnectionChannel.CLOUD_RELAY) true else prev.requiresCloudSignIn,
                lastPingLatencyMs = if (nextCloudOnline) prev.lastPingLatencyMs else null,
                activeHost = nextActive,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                statusText = statusText,
                errorText = if (nextCloudOnline) null else (resolvedMsg ?: prev.errorText),
                lifecyclePhase = phase,
                nextReconnectAtEpochMs = when (phase) {
                    is ConnectionLifecyclePhase.OfflineBackoff -> {
                        val now = currentTimeMillis()
                        prev.nextReconnectAtEpochMs?.takeIf { it > now }
                            ?: (now + (phase.nextRetrySeconds * 1_000.0).toLong())
                    }
                    else -> null
                },
            )
        }
    }

    public fun markInstanceOffline(
        instanceUuid: String? = null,
        errorMessage: String? = null,
    ) {
        recordDiagnosticEvent(
            code = "instance-offline",
            detail = errorMessage ?: "Instance marked offline",
        )
        _state.update { prev ->
            val targetId = instanceUuid?.takeIf { it.isNotBlank() } ?: prev.activeHost?.instanceId
            val nextRelayInstances = prev.availableRelayInstances.map { inst ->
                if (targetId == null || inst.uuid == targetId) {
                    inst.copy(status = RelayInstanceStatus.DISCONNECTED)
                } else {
                    inst
                }
            }
            val nextKnownHosts = prev.knownHosts.map { h ->
                if (targetId == null || h.instanceId == targetId) h.copy(isOnline = false) else h
            }
            val activeMatches = targetId == null || prev.activeHost?.instanceId == targetId
            val nextActive = if (activeMatches) prev.activeHost?.copy(isOnline = false) else prev.activeHost
            val displayName = nextActive?.hostname?.takeIf { it.isNotBlank() } ?: "Desktop"
            val cloudStillOnline = prev.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                prev.isCloudOnline &&
                !prev.requiresCloudSignIn &&
                prev.isDeviceNetworkReachable
            val anyOtherLocalOnline = nextRelayInstances.any { it.status.isReachable }
            val keepCloudOnlySummary = cloudStillOnline &&
                !anyOtherLocalOnline &&
                prev.selectedHostScope !is AgentsHostFilterScope.LocalHost
            if (activeMatches) {
                val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                    reconnectAttempt,
                    powerStateProvider.isLowPowerModeEnabled,
                )
                prev.copy(
                    isConnected = false,
                    isCloudOnline = if (prev.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY) prev.isCloudOnline else false,
                    activeHost = nextActive,
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                    statusText = if (keepCloudOnlySummary) "Cloud Online · Local hosts offline" else "Offline · $displayName",
                    errorText = if (keepCloudOnlySummary) null else (errorMessage ?: prev.errorText),
                    lifecyclePhase = if (prev.hasPairedBackend) {
                        ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                    } else {
                        prev.lifecyclePhase
                    },
                    nextReconnectAtEpochMs = if (prev.hasPairedBackend && prev.isDeviceNetworkReachable) {
                        val now = currentTimeMillis()
                        prev.nextReconnectAtEpochMs?.takeIf { it > now }
                            ?: (now + (delay * 1_000.0).toLong())
                    } else {
                        null
                    },
                )
            } else {
                prev.copy(
                    knownHosts = nextKnownHosts,
                    availableRelayInstances = nextRelayInstances,
                )
            }
        }
    }

    public fun selectHostScope(scope: AgentsHostFilterScope) {
        _state.update { it.copy(selectedHostScope = scope) }
        val encoded = when (scope) {
            AgentsHostFilterScope.AllHosts -> "all"
            AgentsHostFilterScope.AntigravityCloud -> "cloud"
            is AgentsHostFilterScope.LocalHost -> "local:${scope.id}|${scope.name}"
        }
        preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, encoded)
    }

    @Throws(Throwable::class)
    public suspend fun switchToRelayInstance(instance: RelayInstanceInfo) {
        val client = activeClient() ?: return
        client.setTargetRelayInstance(instance.uuid, instance.name)
        _state.update { prev ->
            val currentHost = prev.activeHost
            val originPrefix = RemoteHostInstance.parseRemoteControlTarget(
                currentHost?.endpointUrl.orEmpty()
            )?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
            val nextHost = currentHost?.copy(
                instanceId = instance.uuid,
                hostname = instance.name,
                version = instance.version.ifBlank { currentHost.version },
                endpointUrl = "${originPrefix.trimEnd('/')}/r/${instance.uuid}",
                isOnline = instance.status.isReachable,
            )
            val isOnline = prev.isDeviceNetworkReachable && instance.status.isReachable
            val nextKnownHosts = if (nextHost != null) {
                val updated = prev.knownHosts.map { host ->
                    if (host.instanceId == nextHost.instanceId) nextHost else host
                }
                if (updated.any { it.instanceId == nextHost.instanceId }) updated else listOf(nextHost) + updated
            } else {
                prev.knownHosts
            }
            val nextPhase = when {
                prev.isNetworkingSuspended -> prev.lifecyclePhase
                !prev.isDeviceNetworkReachable -> ConnectionLifecyclePhase.NoNetwork
                isOnline -> ConnectionLifecyclePhase.OnlineIdle
                else -> {
                    val delay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                        reconnectAttempt,
                        powerStateProvider.isLowPowerModeEnabled,
                    )
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, delay)
                }
            }
            prev.copy(
                activeHost = nextHost,
                knownHosts = nextKnownHosts,
                isConnected = isOnline,
                errorText = if (isOnline) null else prev.errorText,
                statusText = if (isOnline) "Connected · ${instance.name}" else "Offline · ${instance.name}",
                lifecyclePhase = nextPhase,
                selectedHostScope = AgentsHostFilterScope.LocalHost(instance.uuid, instance.name),
            )
        }
    }

    public fun setUserDisplayName(
        rawName: String?,
        persist: Boolean = true,
    ) {
        val clean = UserGreetingFormatter.formatGreetingName(rawName)
        _state.update { it.copy(userDisplayName = clean) }
        if (persist) {
            preferencesStore.putString(KEY_USER_DISPLAY_NAME, clean)
        }
    }

    public fun seedVerificationConnection(
        activeHost: RemoteHostInstance,
        knownHosts: List<RemoteHostInstance>,
        statusText: String = "Demo Sandbox · Offline ESDD Fixtures",
        userDisplayName: String? = "Alex",
        isCloudOnline: Boolean = activeHost.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !activeHost.endpointUrl.contains("127.0.0.1"),
        isDemoMode: Boolean = false,
        isConnecting: Boolean = false,
    ) {
        _state.update {
            it.copy(
                hasPairedBackend = true,
                isConnected = !isConnecting,
                isCloudOnline = isCloudOnline,
                isConnecting = isConnecting,
                isDemoMode = isDemoMode,
                lifecyclePhase = if (isConnecting) {
                    ConnectionLifecyclePhase.Connecting
                } else {
                    ConnectionLifecyclePhase.OnlineIdle
                },
                statusText = statusText,
                errorText = null,
                activeHost = activeHost,
                knownHosts = knownHosts,
                userDisplayName = UserGreetingFormatter.formatGreetingName(userDisplayName),
                lastPingLatencyMs = activeHost.latencyMs,
            )
        }
    }

    public fun clearDemoState() {
        _state.value = ConnectionState()
    }

    public fun cancelPendingConnectionAttempt() {
        connectGeneration += 1
        val rollbackOptimistic = isOptimisticInitialPairing && !_state.value.isConnected
        if (rollbackOptimistic) {
            isOptimisticInitialPairing = false
        }
        _state.update { prev ->
            if (!prev.isConnecting && prev.lifecyclePhase !is ConnectionLifecyclePhase.Connecting) {
                prev
            } else {
                val keepPaired = prev.hasPairedBackend && !rollbackOptimistic
                prev.copy(
                    hasPairedBackend = keepPaired,
                    isConnecting = false,
                    lifecyclePhase = if (keepPaired) {
                        ConnectionLifecyclePhase.OfflineBackoff(
                            attempt = reconnectAttempt,
                            nextRetrySeconds = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
                                reconnectAttempt,
                                powerStateProvider.isLowPowerModeEnabled,
                            ),
                        )
                    } else {
                        ConnectionLifecyclePhase.Disconnected
                    },
                    statusText = if (keepPaired) {
                        "Offline · ${prev.activeHost?.hostname ?: "Desktop"}"
                    } else {
                        "Connection cancelled"
                    },
                )
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun disconnectAndClearCredentials() {
        val activeOrigin = _state.value.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        val prevAuthUser = _state.value.activeAuthUser
        connectGeneration += 1
        isOptimisticInitialPairing = false
        stopNetworkMonitoring()
        replaceClient(null)
        reconnectAttempt = 0
        preferencesStore.putString(KEY_SELECTED_HOST_SCOPE, null)
        preferencesStore.putString(KEY_USER_DISPLAY_NAME, null)
        clearDirectCloudAccountNegativeCache(activeOrigin, prevAuthUser)
        clearDirectCloudAccountNegativeCache(activeOrigin, "0")
        secretStore.clearCredentials()
        try {
            liveCookieProvider?.clearCookies()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort browser cookie cleanup.
        }
        projectionStorage.clearAll()
        _state.value = ConnectionState()
    }

    @Throws(Throwable::class)
    public suspend fun close() {
        connectGeneration += 1
        isOptimisticInitialPairing = false
        stopNetworkMonitoring()
        replaceClient(null)
    }

    private suspend fun awaitHandshakeWithHardTimeout(
        candidate: AntigravityKmpRpcClient,
        allowCrossHostFallback: Boolean,
        onRelayResolved: (suspend (RelayResolutionResult) -> Unit)? = null,
    ): BackendHandshakeResult {
        activeHandshakeClient = candidate
        val result = try {
            withTimeoutOrNull(handshakeHardTimeoutMs) {
                candidate.verifyConnection(
                    allowCrossHostFallback = allowCrossHostFallback,
                    onRelayResolved = onRelayResolved,
                )
            }
        } catch (e: CancellationException) {
            lastHandshakeDiagnostic = candidate.currentHandshakeDiagnostic()
            if (!currentCoroutineContext().isActive) throw e
            null
        } finally {
            lastHandshakeDiagnostic = candidate.currentHandshakeDiagnostic()
            if (activeHandshakeClient === candidate) {
                activeHandshakeClient = null
            }
        }
        if (result != null) return result
        val diag = lastHandshakeDiagnostic.ifBlank { candidate.currentHandshakeDiagnostic() }
        throw AntigravityRpcError.HttpError(
            504,
            "Cloud Relay handshake timed out after ${handshakeHardTimeoutMs / 1000}s. Check Google / VPN reachability or tap Sign in with Google. [$diag]",
        )
    }

    private suspend fun replaceClient(next: AntigravityKmpRpcClient?) {
        val previous = clientMutex.withLock {
            val prev = currentClient
            currentClient = next
            hasActiveClientFlag = (next != null)
            prev
        }
        previous?.close()
    }

    private fun handleConnectFailure(
        host: RemoteHostInstance,
        error: Throwable,
        isRestoringSavedSession: Boolean,
        wasOptimisticInitial: Boolean = false,
    ) {
        if (wasOptimisticInitial) {
            isOptimisticInitialPairing = false
        }
        val isAuthError = error is AntigravityRpcError.Unauthorized
        val errMsg = when (error) {
            is AntigravityRpcError.Unauthorized -> error.detail.ifBlank { "Authentication rejected (401/403). Please re-authenticate." }
            is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            else -> error.message ?: "Connection failed"
        }
        val nextDelay = ConnectionPowerPolicy.offlineBackoffBaseDelaySeconds(
            reconnectAttempt,
            powerStateProvider.isLowPowerModeEnabled,
        )
        reconnectAttempt += 1
        _state.update { prev ->
            val keepPaired = isRestoringSavedSession || (prev.hasPairedBackend && !wasOptimisticInitial)
            val resolvedHost = if (keepPaired) {
                val prevHost = prev.activeHost
                val incomingIsPlaceholder = host.hostname.isBlank() ||
                    host.hostname == host.instanceId ||
                    host.hostname == "Antigravity Desktop"
                if (prevHost != null && incomingIsPlaceholder && prevHost.hostname.isNotBlank()) {
                    prevHost.copy(isOnline = false)
                } else {
                    host.copy(isOnline = false)
                }
            } else {
                prev.activeHost
            }
            val nextKnownHosts = prev.knownHosts.map { known ->
                if (known.channel == host.channel || known.instanceId == resolvedHost?.instanceId) {
                    known.copy(isOnline = false)
                } else {
                    known
                }
            }
            val nextRelayInstances = if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                prev.availableRelayInstances.map { it.copy(status = RelayInstanceStatus.DISCONNECTED) }
            } else {
                prev.availableRelayInstances
            }
            val displayHostName = resolvedHost?.hostname?.takeIf { it.isNotBlank() } ?: host.hostname
            val statusText = when {
                !prev.isDeviceNetworkReachable -> "No Internet Connection"
                isAuthError && host.channel == RemoteConnectionChannel.CLOUD_RELAY -> "Google Sign-In Expired"
                isAuthError -> "Auth Expired · $displayHostName"
                else -> "Offline · $displayHostName"
            }
            prev.copy(
                hasPairedBackend = keepPaired,
                isConnected = false,
                isCloudOnline = false,
                isConnecting = false,
                requiresCloudSignIn = isAuthError && host.channel == RemoteConnectionChannel.CLOUD_RELAY,
                lastPingLatencyMs = null,
                activeHost = resolvedHost,
                knownHosts = nextKnownHosts,
                availableRelayInstances = nextRelayInstances,
                errorText = errMsg,
                statusText = statusText,
                lifecyclePhase = if (!prev.isDeviceNetworkReachable && keepPaired) {
                    ConnectionLifecyclePhase.NoNetwork
                } else if (keepPaired) {
                    ConnectionLifecyclePhase.OfflineBackoff(reconnectAttempt, nextDelay)
                } else {
                    ConnectionLifecyclePhase.Disconnected
                },
                nextReconnectAtEpochMs = if (prev.isDeviceNetworkReachable && keepPaired) {
                    currentTimeMillis() + (nextDelay * 1_000.0).toLong()
                } else {
                    null
                },
            )
        }
    }

    private fun mergeHostList(
        existing: List<RemoteHostInstance>,
        incoming: List<RemoteHostInstance>,
        markAbsentCloudRelayOffline: Boolean = false,
    ): List<RemoteHostInstance> {
        val map = linkedMapOf<String, RemoteHostInstance>()
        for (h in incoming) map[h.instanceId] = h
        for (h in existing) {
            if (!map.containsKey(h.instanceId)) {
                map[h.instanceId] = if (markAbsentCloudRelayOffline && h.channel == RemoteConnectionChannel.CLOUD_RELAY) {
                    h.copy(isOnline = false)
                } else {
                    h
                }
            }
        }
        return map.values.toList()
    }

    private fun parseSimpleQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = pair.substring(0, idx)
            val v = pair.substring(idx + 1).replace("+", " ")
                .replace("%3A", ":", ignoreCase = true)
                .replace("%2F", "/", ignoreCase = true)
                .replace("%20", " ", ignoreCase = true)
            out[k] = v
        }
        return out
    }

    private fun directCloudUnavailablePrefKey(originUrl: String, authUser: String?): String {
        val normalizedOrigin = SapisidHashGenerator.normalizeOrigin(originUrl)
        val normalizedAuth = authUser?.trim().orEmpty().ifEmpty { "0" }
        return "$KEY_DIRECT_CLOUD_UNAVAILABLE_PREFIX$normalizedOrigin::$normalizedAuth"
    }

    internal fun isDirectCloudAccountNegativeCached(
        originUrl: String,
        authUser: String?,
        nowMs: Long = currentTimeMillis(),
    ): Boolean {
        val key = directCloudUnavailablePrefKey(originUrl, authUser)
        val expiryMs = preferencesStore.getString(key)?.trim()?.toLongOrNull() ?: return false
        if (expiryMs > nowMs) {
            return true
        }
        preferencesStore.putString(key, null)
        return false
    }

    internal fun recordDirectCloudAccountUnavailable(
        originUrl: String,
        authUser: String?,
        nowMs: Long = currentTimeMillis(),
    ) {
        val key = directCloudUnavailablePrefKey(originUrl, authUser)
        preferencesStore.putString(key, (nowMs + DIRECT_CLOUD_UNAVAILABLE_TTL_MS).toString())
    }

    internal fun clearDirectCloudAccountNegativeCache(
        originUrl: String,
        authUser: String?,
    ) {
        preferencesStore.putString(directCloudUnavailablePrefKey(originUrl, authUser), null)
    }

    internal suspend fun clearDirectCloudNegativeCacheAndResetClient() {
        val stateSnapshot = _state.value
        val activeOrigin = stateSnapshot.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        clearDirectCloudAccountNegativeCache(activeOrigin, stateSnapshot.activeAuthUser)
        activeClient()?.clearDirectCloudAccountUnavailable()
    }

    internal fun recordDirectCloudNegativeCacheIfObserved(client: AntigravityKmpRpcClient) {
        if (!client.hasObservedDirectCloudAccountUnavailable()) return
        val stateSnapshot = _state.value
        val activeOrigin = stateSnapshot.activeHost?.endpointUrl?.let {
            RemoteHostInstance.parseRemoteControlTarget(it)?.relayOrigin
        } ?: SapisidHashGenerator.DEFAULT_ORIGIN
        recordDirectCloudAccountUnavailable(activeOrigin, stateSnapshot.activeAuthUser)
    }

    private suspend fun attachPersistedCapabilities(client: AntigravityKmpRpcClient) {
        val persisted = loadPersistedStrippedFieldsByHost()
        if (persisted.isNotEmpty()) {
            client.seedStrippedFieldsByHost(persisted)
        }
        client.setOnStrippedFieldLearned { hostKey, method, field ->
            recordPersistedStrippedField(hostKey, method, field)
        }
    }

    internal fun loadPersistedStrippedFieldsByHost(): Map<String, Map<String, Set<String>>> {
        val raw = preferencesStore.getString(KEY_STRIPPED_FIELDS_BY_HOST)?.trim()
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val decoded = strippedFieldsJson.decodeFromString<Map<String, Map<String, List<String>>>>(raw)
            decoded.mapValues { (_, methods) ->
                methods.mapValues { (_, fields) -> fields.toSet() }
            }
        }.getOrDefault(emptyMap())
    }

    internal fun recordPersistedStrippedField(hostKey: String, method: String, field: String) {
        val cleanHost = hostKey.trim()
        val cleanMethod = method.trim()
        val cleanField = field.trim()
        if (cleanHost.isEmpty() || cleanMethod.isEmpty() || cleanField.isEmpty()) return
        val current = loadPersistedStrippedFieldsByHost().mapValues { (_, methods) ->
            methods.mapValues { (_, fields) -> fields.toMutableSet() }.toMutableMap()
        }.toMutableMap()
        val methodsMap = current.getOrPut(cleanHost) { linkedMapOf() }
        val fieldsSet = methodsMap.getOrPut(cleanMethod) { linkedSetOf() }
        if (!fieldsSet.add(cleanField)) return
        // Bound persisted cache size to keep preferences compact (< 2 KB).
        while (current.size > MAX_PERSISTED_CAPABILITY_HOSTS) {
            val oldestHost = current.keys.firstOrNull { it != cleanHost } ?: break
            current.remove(oldestHost)
        }
        while (methodsMap.size > MAX_PERSISTED_CAPABILITY_METHODS_PER_HOST) {
            val oldestMethod = methodsMap.keys.firstOrNull { it != cleanMethod } ?: break
            methodsMap.remove(oldestMethod)
        }
        while (fieldsSet.size > MAX_PERSISTED_CAPABILITY_FIELDS_PER_METHOD) {
            val oldestField = fieldsSet.firstOrNull { it != cleanField } ?: break
            fieldsSet.remove(oldestField)
        }
        val encoded = runCatching {
            val serializable = current.mapValues { (_, methods) ->
                methods.mapValues { (_, fields) -> fields.sorted() }
            }
            strippedFieldsJson.encodeToString(serializable)
        }.getOrNull() ?: return
        preferencesStore.putString(KEY_STRIPPED_FIELDS_BY_HOST, encoded)
    }

    internal companion object {
        private val strippedFieldsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        private const val KEY_SELECTED_HOST_SCOPE = "antigravity.kmp.selectedHostScope.v1"
        private const val KEY_USER_DISPLAY_NAME = "antigravity.userDisplayName.v1"
        internal const val KEY_STRIPPED_FIELDS_BY_HOST = "antigravity.kmp.strippedFieldsByHost.v1"
        private const val MAX_PERSISTED_CAPABILITY_HOSTS = 16
        private const val MAX_PERSISTED_CAPABILITY_METHODS_PER_HOST = 16
        private const val MAX_PERSISTED_CAPABILITY_FIELDS_PER_METHOD = 16
        internal const val KEY_DIRECT_CLOUD_UNAVAILABLE_PREFIX = "antigravity.cloud.remoteAgentUnavailableUntilMs.v1::"
        internal const val DIRECT_CLOUD_UNAVAILABLE_TTL_MS = 24L * 60L * 60L * 1_000L
        private const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 22_000L
        internal const val MAX_DIAGNOSTIC_EVENTS = 25

        internal fun sanitizeDiagnosticDetail(raw: String): String {
            val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
            val redacted = singleLine
                .replace(Regex("(?i)(cookie|authorization|x-codeium-csrf-token|sapisidhash)\\s*[:=]\\s*[^,;\\s]+"), "$1=[redacted]")
                .replace(Regex("(?i)(SAPISID|SID|HSID|SSID|APISID|SIDCC|__Secure-[^=\\s]+)=[^;\\s]+"), "$1=[redacted]")
                .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "[api-key-redacted]")
                .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._\\-]+"), "Bearer [redacted]")
            return redacted.take(140)
        }

        internal fun isRawUuidPlaceholder(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return true
            if (AntigravityCloudDetector.isStandardHyphenatedUuid(trimmed)) return true
            val withoutV2 = if (trimmed.endsWith("-v2", ignoreCase = true)) {
                trimmed.dropLast(3)
            } else {
                trimmed
            }
            return AntigravityCloudDetector.isStandardHyphenatedUuid(withoutV2)
        }

        internal fun friendlyPlaceholderHostName(
            raw: String?,
            channel: RemoteConnectionChannel,
        ): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() ||
                trimmed.equals("auto", ignoreCase = true) ||
                trimmed.equals("unpaired", ignoreCase = true) ||
                isRawUuidPlaceholder(trimmed)
            ) {
                return if (channel == RemoteConnectionChannel.CLOUD_RELAY) "Antigravity Desktop" else "Desktop"
            }
            return trimmed
        }

        internal fun isBackendOfflineError(error: Throwable): Boolean {
            if (error is CancellationException) return false
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error)) return true
            return when (error) {
                is AntigravityRpcError.Unauthorized,
                is AntigravityRpcError.InvalidEndpoint,
                -> true
                is AntigravityRpcError.HttpError ->
                    error.statusCode == -1 || error.statusCode in setOf(502, 503, 504)
                is AntigravityRpcError.DecodingError,
                is AntigravityRpcError.InteractionRejected,
                -> false
                else -> true
            }
        }
    }
}
