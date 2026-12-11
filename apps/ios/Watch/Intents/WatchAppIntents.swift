import Foundation
import AppIntents
import AntigravityData

/// Coordinates cold- and warm-launch deep-link routes triggered by Apple Watch Complications,
/// Smart Stack widgets, Siri Shortcuts, and the Apple Watch Ultra Action Button (`AppIntents`).
@MainActor
public final class WatchLaunchRouteCoordinator {
    public static let shared = WatchLaunchRouteCoordinator()

    private var pendingRoute: WatchDeepLinkRoute?
    private weak var attachedStore: WatchAppStore?

    private init() {}

    public func attach(store: WatchAppStore) {
        self.attachedStore = store
        if let route = pendingRoute {
            pendingRoute = nil
            store.handleDeepLinkRoute(route)
        }
    }

    public func enqueue(_ route: WatchDeepLinkRoute) {
        if let store = attachedStore {
            store.handleDeepLinkRoute(route)
        } else {
            pendingRoute = route
        }
    }
}

/// Bindable to the Apple Watch Ultra Action Button and Siri Shortcuts to jump straight into
/// `W07_VOICE_INPUT` (`To: New task`) in launch-to-listen mode with zero extra taps.
public struct StartWatchVoiceTaskIntent: AppIntent {
    public static let title: LocalizedStringResource = "Start Voice Task"
    // App Store Connect rejects App Intent descriptions containing "Apple" (ITMS-90626).
    public static let description = IntentDescription(
        "Opens PocketIon on your watch directly into live voice input to start a new agent task."
    )
    public static let openAppWhenRun: Bool = true

    public init() {}

    @MainActor
    public func perform() async throws -> some IntentResult {
        WatchLaunchRouteCoordinator.shared.enqueue(.newVoiceTask)
        return .result()
    }
}

/// Opens PocketIon on Apple Watch directly to the active pending approval (`W08`) or Agents Home (`W01`).
public struct OpenWatchPendingApprovalIntent: AppIntent {
    public static let title: LocalizedStringResource = "Review Pending Approval"
    public static let description = IntentDescription(
        "Opens PocketIon on your watch to review and approve the latest waiting agent command."
    )
    public static let openAppWhenRun: Bool = true

    public init() {}

    @MainActor
    public func perform() async throws -> some IntentResult {
        WatchLaunchRouteCoordinator.shared.enqueue(.approval(cascadeId: nil))
        return .result()
    }
}

/// Registers system-discoverable Siri & Action Button shortcuts for `PocketIonWatch`.
public struct PocketIonWatchShortcuts: AppShortcutsProvider {
    public static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StartWatchVoiceTaskIntent(),
            phrases: [
                "Ask \(.applicationName)",
                "Start voice task in \(.applicationName)",
                "New agent task in \(.applicationName)"
            ],
            shortTitle: "Ask PocketIon",
            systemImageName: "mic.fill"
        )
        AppShortcut(
            intent: OpenWatchPendingApprovalIntent(),
            phrases: [
                "Check approvals in \(.applicationName)",
                "Review agent approval in \(.applicationName)"
            ],
            shortTitle: "Review Approval",
            systemImageName: "hand.tap.fill"
        )
    }
}
