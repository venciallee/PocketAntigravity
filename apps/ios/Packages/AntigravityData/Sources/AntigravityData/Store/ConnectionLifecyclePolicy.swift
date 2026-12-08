import Foundation
#if canImport(Network)
import Network
#endif

/// Snapshot of device-level IP connectivity reported by `NWPathMonitor`.
public enum NetworkReachabilityStatus: Sendable, Equatable {
    case satisfied(interfaceFingerprint: String, isExpensive: Bool, isConstrained: Bool)
    case unsatisfied

    public var isSatisfied: Bool {
        if case .satisfied = self {
            return true
        }
        return false
    }

    public var isExpensiveOrConstrained: Bool {
        if case let .satisfied(_, isExpensive, isConstrained) = self {
            return isExpensive || isConstrained
        }
        return false
    }

    public var interfaceFingerprint: String? {
        if case let .satisfied(fingerprint, _, _) = self {
            return fingerprint
        }
        return nil
    }
}

/// Lifecycle state of the backend connectivity state machine.
public enum ConnectionLifecyclePhase: Sendable, Equatable {
    case disconnected
    case suspended
    case noNetwork
    case connecting
    case onlineIdle
    case onlineStreaming
    case offlineBackoff(attempt: Int, nextRetrySeconds: TimeInterval)

    public var isOfflineBackoff: Bool {
        if case .offlineBackoff = self {
            return true
        }
        return false
    }
}

/// Centralized, power-aware scheduling policy for mobile heartbeat, step streaming,
/// offline detection debounce, and exponential reconnect backoff.
public enum ConnectionPowerPolicy: Sendable {
    /// Exponential backoff sequence (in seconds) when the paired host is offline while the app is foregrounded.
    public static let offlineBackoffScheduleSeconds: [TimeInterval] = [2.0, 4.0, 8.0, 16.0, 32.0, 60.0]

    /// Maximum offline backoff delay (in seconds) under normal power conditions.
    public static let maxOfflineBackoffSeconds: TimeInterval = 60.0

    /// Maximum offline backoff delay (in seconds) when iOS Low Power Mode is enabled.
    public static let maxLowPowerOfflineBackoffSeconds: TimeInterval = 120.0

    /// Minimum spacing between automatic push-stream reopen attempts to prevent tight reconnect loops.
    public static let minStreamReopenSpacingSeconds: TimeInterval = 3.0

    /// Debounce before committing an `unsatisfied` network path change (absorbs brief 5GA/VPN flaps).
    public static let networkUnsatisfiedDebounceSeconds: TimeInterval = 3.0

    /// Short settle delay after interface handoff (Wi-Fi <-> 5G / VPN) before probing on fresh sockets.
    public static let networkHandoffSettleSeconds: TimeInterval = 0.5

    /// Grace window before suspending warm HTTP/2 connections when briefly switching apps (< 12s).
    public static let shortBackgroundGraceSeconds: TimeInterval = 12.0

    /// Delay before confirming an unexpected Cloud Relay `DISCONNECTED` heartbeat flip.
    public static let softOfflineRecheckDelaySeconds: TimeInterval = 2.5

    /// Consecutive non-fatal summary stream drops before degrading to unary HTTP short-polling fallback.
    public static let streamShortPollDegradationThreshold: Int = 3

    /// Probe retry interval while running in degraded HTTP short-polling fallback mode.
    public static let streamShortPollDegradedRetrySeconds: TimeInterval = 60.0

    /// Interval between lightweight reachability heartbeats while online in the foreground.
    /// Deliberately stays well above cellular RRC tail-time (~12s) on Cloud Relay so the 5G modem can sleep.
    public static func onlineHeartbeatInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool,
        isExpensiveNetwork: Bool,
        isStreamHealthy: Bool
    ) -> TimeInterval {
        let base: TimeInterval
        switch channel {
        case .cloudRelay:
            if isStreamHealthy {
                base = isExpensiveNetwork ? 45.0 : 30.0
            } else {
                // Stream not connected: still avoid cellular tail-time lock while recovering reasonably fast
                base = isExpensiveNetwork ? 20.0 : 15.0
            }
        case .directHost:
            base = isStreamHealthy ? 15.0 : 8.0
        }
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Lightweight foreground Cloud Relay `ListInstances` topology refresh interval.
    /// Runs independently of single-host stream activity so peer hosts going online/offline
    /// stay accurate within ~15s (matching web Remote Control) while staying above cellular RRC tail-time (~12s).
    public static func relayTopologyHeartbeatInterval(
        isLowPowerMode: Bool,
        isExpensiveNetwork: Bool
    ) -> TimeInterval {
        let base: TimeInterval = isExpensiveNetwork ? 25.0 : 15.0
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Interval between full federated workspace/summary reconciliations while online and push-stream healthy.
    public static func onlineFullSyncInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let base: TimeInterval = (channel == .cloudRelay) ? 60.0 : 30.0
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Faster reconciliation interval used ONLY while at least one reachable task is actively
    /// running or awaiting approval (covers Direct OnePlatform Cloud, which has no push summary
    /// stream, and multi-host Relay accounts beyond the 2-stream cap). Reverts immediately to
    /// `onlineFullSyncInterval` once all active tasks finish.
    public static func activeLiveSyncInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let base: TimeInterval = (channel == .cloudRelay) ? 10.0 : 5.0
        return isLowPowerMode ? base * 2.0 : base
    }

    /// Step polling interval while an active agent turn is streaming (`stillActive == true`).
    public static func activeStreamingStepPollInterval(
        channel: RemoteConnectionChannel,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        switch channel {
        case .cloudRelay:
            return isLowPowerMode ? 1.5 : 1.0
        case .directHost:
            return isLowPowerMode ? 1.0 : 0.5
        }
    }

    /// Fallback step polling interval when viewing an idle chat ONLY if the push stream is unavailable.
    /// When the push stream is healthy, idle chats do NOT poll steps at all (`nil`).
    public static func idleChatFallbackStepPollInterval(
        isStreamHealthy: Bool,
        isLowPowerMode: Bool
    ) -> TimeInterval? {
        guard !isStreamHealthy else { return nil }
        return isLowPowerMode ? 30.0 : 15.0
    }

    /// Deterministic exponential backoff delay (seconds) for offline reconnect attempt `attempt` (0-indexed).
    public static func offlineBackoffBaseDelay(
        attempt: Int,
        isLowPowerMode: Bool
    ) -> TimeInterval {
        let clampedIndex = max(0, min(attempt, offlineBackoffScheduleSeconds.count - 1))
        let base = offlineBackoffScheduleSeconds[clampedIndex]
        if isLowPowerMode {
            return min(base * 2.0, maxLowPowerOfflineBackoffSeconds)
        }
        return min(base, maxOfflineBackoffSeconds)
    }

    /// Exponential backoff delay with optional ±15% jitter (`jitterFactor` in `0.85 ... 1.15`).
    public static func offlineBackoffDelay(
        attempt: Int,
        isLowPowerMode: Bool,
        applyJitter: Bool = true,
        jitterFactor: Double? = nil
    ) -> TimeInterval {
        let base = offlineBackoffBaseDelay(attempt: attempt, isLowPowerMode: isLowPowerMode)
        guard applyJitter else { return base }
        let factor = jitterFactor ?? Double.random(in: 0.85...1.15)
        let cap = isLowPowerMode ? maxLowPowerOfflineBackoffSeconds : maxOfflineBackoffSeconds
        return max(1.0, min(base * factor, cap))
    }

    /// Consecutive sync/probe failure threshold before flipping a paired host to `Host Offline`.
    public static func offlineFailureThreshold(
        channel: RemoteConnectionChannel,
        error: Error
    ) -> Int {
        if let rpcErr = error as? AntigravityRPCError {
            switch rpcErr {
            case .unauthorized, .invalidEndpoint:
                return 1
            case .httpError(let statusCode, let body):
                // Explicit Relay `ListInstances` confirmation that 0 desktop instances are reachable
                if statusCode == 503 && body.localizedCaseInsensitiveContains("no reachable") {
                    return 1
                }
                return (channel == .cloudRelay) ? 2 : 1
            case .decodingError, .interactionRejected:
                return Int.max
            }
        }
        if let urlErr = error as? URLError {
            switch urlErr.code {
            case .notConnectedToInternet:
                return 1
            case .cannotConnectToHost, .cannotFindHost, .dnsLookupFailed:
                return (channel == .cloudRelay) ? 2 : 1
            default:
                return (channel == .cloudRelay) ? 2 : 1
            }
        }
        return (channel == .cloudRelay) ? 2 : 1
    }

    /// Classifies a raw connection/RPC error string into a concise, human-readable offline reason
    /// matching KMP `ConnectionPowerPolicy.formatConciseOfflineReason` (EN / ZH).
    public static func formatConciseOfflineReason(
        isDeviceNetworkReachable: Bool,
        requiresCloudSignIn: Bool,
        errorText: String?,
        isChinese: Bool = false
    ) -> String {
        if !isDeviceNetworkReachable {
            return isChinese ? "手机未连接网络" : "No internet connection"
        }
        if requiresCloudSignIn {
            return isChinese ? "Google 登录已过期，需重新登录" : "Google Sign-In expired"
        }
        let lower = errorText?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        if lower.isEmpty {
            return isChinese ? "桌面端远程隧道未在线" : "Desktop tunnel offline"
        }
        if lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") || lower.contains("sign in") || lower.contains("sign-in") {
            return isChinese ? "登录态已失效，请重新登录" : "Session expired · Sign in again"
        }
        if lower.contains("not registered") || lower.contains("tunnel") || lower.contains("unregistered") || lower.contains("no online antigravity desktop") || lower.contains("no reachable") {
            return isChinese ? "桌面端未在线或远程隧道已断开" : "Desktop offline or tunnel disconnected"
        }
        if lower.contains("timed out") || lower.contains("timeout") || lower.contains("504") {
            return isChinese ? "连接超时，正在等待网络恢复" : "Connection timed out"
        }
        if lower.contains("502") || lower.contains("503") {
            return isChinese ? "中继服务暂时不可用" : "Relay temporarily unavailable"
        }
        if lower.contains("offline") {
            return isChinese ? "桌面端当前离线" : "Desktop host is offline"
        }
        return isChinese ? "连接已断开，正在自动重试" : "Connection interrupted"
    }

    /// Formats remaining backoff seconds into a compact retry countdown label (EN / ZH).
    public static func formatRetryCountdownLabel(
        remainingSeconds: Int,
        isChinese: Bool = false
    ) -> String {
        let clamped = max(0, remainingSeconds)
        if clamped <= 0 {
            return isChinese ? "即将自动重连…" : "Retrying now…"
        }
        return isChinese ? "\(clamped) 秒后自动重连" : "Auto-retrying in \(clamped)s"
    }
}

/// Pure Swift 6 `NWPathMonitor` wrapper (zero `UIKit` dependency) for detecting iPhone network loss
/// and Wi-Fi ↔ 5G interface handoffs.
public final class NetworkPathObserver: NetworkReachabilityMonitoring, @unchecked Sendable {
    #if canImport(Network)
    private let queue = DispatchQueue(label: "com.thousandtimes.pocketion.network-path-observer", qos: .utility)
    private var monitor: NWPathMonitor?
    private var lastStatus: NetworkReachabilityStatus?
    private var pendingUnsatisfiedWorkItem: DispatchWorkItem?
    #endif
    private let unsatisfiedDebounceSeconds: TimeInterval

    public init(unsatisfiedDebounceSeconds: TimeInterval = ConnectionPowerPolicy.networkUnsatisfiedDebounceSeconds) {
        self.unsatisfiedDebounceSeconds = max(0.0, unsatisfiedDebounceSeconds)
    }

    public func start(onChange: @escaping @Sendable (NetworkReachabilityStatus) -> Void) {
        #if canImport(Network)
        queue.async { [weak self] in
            guard let self else { return }
            guard self.monitor == nil else { return }
            let newMonitor = NWPathMonitor()
            newMonitor.pathUpdateHandler = { [weak self] path in
                guard let self else { return }
                let mapped = Self.mapPath(path)
                if mapped.isSatisfied {
                    self.pendingUnsatisfiedWorkItem?.cancel()
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.lastStatus != mapped else { return }
                    self.lastStatus = mapped
                    onChange(mapped)
                    return
                }

                // Emit initial offline state immediately on startup; debounce transient
                // satisfied -> unsatisfied flaps (5GA cell handoff / VPN renegotiation).
                if self.lastStatus == nil || self.unsatisfiedDebounceSeconds <= 0 {
                    self.pendingUnsatisfiedWorkItem?.cancel()
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.lastStatus != mapped else { return }
                    self.lastStatus = mapped
                    onChange(mapped)
                    return
                }
                guard self.lastStatus != .unsatisfied else { return }
                guard self.pendingUnsatisfiedWorkItem == nil else { return }
                let work = DispatchWorkItem { [weak self] in
                    guard let self else { return }
                    self.pendingUnsatisfiedWorkItem = nil
                    guard self.monitor != nil else { return }
                    guard self.lastStatus != .unsatisfied else { return }
                    self.lastStatus = .unsatisfied
                    onChange(.unsatisfied)
                }
                self.pendingUnsatisfiedWorkItem = work
                self.queue.asyncAfter(deadline: .now() + self.unsatisfiedDebounceSeconds, execute: work)
            }
            self.monitor = newMonitor
            newMonitor.start(queue: self.queue)
        }
        #endif
    }

    public func stop() {
        #if canImport(Network)
        queue.async { [weak self] in
            guard let self else { return }
            self.pendingUnsatisfiedWorkItem?.cancel()
            self.pendingUnsatisfiedWorkItem = nil
            self.monitor?.cancel()
            self.monitor = nil
            self.lastStatus = nil
        }
        #endif
    }

    deinit {
        #if canImport(Network)
        pendingUnsatisfiedWorkItem?.cancel()
        monitor?.cancel()
        #endif
    }

    #if canImport(Network)
    private static func mapPath(_ path: NWPath) -> NetworkReachabilityStatus {
        guard path.status == .satisfied else {
            return .unsatisfied
        }
        var interfaces: [String] = []
        if path.usesInterfaceType(.wifi) { interfaces.append("wifi") }
        if path.usesInterfaceType(.cellular) { interfaces.append("cellular") }
        if path.usesInterfaceType(.wiredEthernet) { interfaces.append("wired") }
        if path.usesInterfaceType(.loopback) { interfaces.append("loopback") }
        if interfaces.isEmpty { interfaces.append("other") }
        return .satisfied(
            interfaceFingerprint: interfaces.joined(separator: "+"),
            isExpensive: path.isExpensive,
            isConstrained: path.isConstrained
        )
    }
    #endif
}
