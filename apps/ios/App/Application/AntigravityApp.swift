import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

@main
public struct AntigravityApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store: AntigravitySessionStore
    @State private var activeVerifyCase: ESDDVerifySceneCase?
    @State private var activeShowcaseCase: ShowcaseSceneCase?
    @State private var launchAppearanceOverride: AppAppearanceMode?

    public init() {
        let initSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.appLaunchInit)
        defer { AntigravityPerfSignpost.end(AntigravityPerfSignpost.appLaunchInit, initSignpost) }
        let launchCase = DebugSceneFactory.launchVerifyCase()
        let showcaseCase = DebugSceneFactory.launchShowcaseCase()
        let isSettingsVerify = DebugSceneFactory.isVerifySettingsLaunch()
        let appearanceOverride = DebugSceneFactory.launchAppearanceOverride()
        let initialStore: AntigravitySessionStore
        if let launchCase {
            initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            initialStore.configureForVerifyScene(launchCase)
        } else if let showcaseCase {
            initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            initialStore.isInitialSessionCheckComplete = true
            if showcaseCase == .conversationOverview || showcaseCase == .liveActivityLive {
                initialStore.configureForVerifyScene(.chatAndComposer)
            }
        } else if isSettingsVerify {
            initialStore = AntigravitySessionStore.makeESDDVerificationStore()
            initialStore.selectedTab = .agents
            initialStore.activeRoute = .pairingSettings
            initialStore.isInitialSessionCheckComplete = true
        } else {
            if ProcessInfo.processInfo.environment["ANTIGRAVITY_UITEST_RESET_STATE"] == "1" {
                let defaults = UserDefaults.standard
                defaults.removeObject(forKey: "antigravity.ios.composerDrafts.v1")
                defaults.removeObject(forKey: "antigravity.ios.selectedProjectByScope.v1")
                defaults.removeObject(forKey: "antigravity.kmp.composerDrafts.v1")
            }
            initialStore = AntigravitySessionStore.makeLiveStore()
            Self.attachLiveWebKitCookieBridge(to: initialStore)
            initialStore.prepareFastLaunchSessionState()
        }
        if let appearanceOverride {
            initialStore.appearancePreferences.appearanceMode = appearanceOverride
        }
        self._store = State(initialValue: initialStore)
        self._activeVerifyCase = State(initialValue: launchCase)
        self._activeShowcaseCase = State(initialValue: showcaseCase)
        self._launchAppearanceOverride = State(initialValue: appearanceOverride)
    }

    @MainActor
    private static func attachLiveWebKitCookieBridge(to targetStore: AntigravitySessionStore) {
        targetStore.liveCookieReader = { targetOrigin in
            let host = URL(string: targetOrigin)?.host ?? "antigravity.google.com"
            return await CloudRelayCookieExtractor.readGoogleCookieHeader(
                forHost: host,
                allowColdWebKitWakeup: false
            )
        }
        targetStore.liveCookieSetter = { originURLString, setCookieHeaders in
            CloudRelayLiveCookieCache.shared.applySetCookies(setCookieHeaders)
            Task(priority: .utility) { @MainActor in
                guard CloudRelayCookieExtractor.hasActiveWebKitSession else { return }
                await CloudRelayCookieExtractor.applySetCookieHeaders(
                    originURLString: originURLString,
                    setCookieHeaders: setCookieHeaders
                )
            }
        }
        targetStore.liveCookieSeeder = { originURLString, cookieHeader in
            CloudRelayLiveCookieCache.shared.update(cookieHeader)
            Task(priority: .utility) { @MainActor in
                guard CloudRelayCookieExtractor.hasActiveWebKitSession else { return }
                await CloudRelayCookieExtractor.seedCookieHeader(
                    originURLString: originURLString,
                    cookieHeader: cookieHeader
                )
            }
        }
        targetStore.liveCookieCleaner = {
            await CloudRelayCookieExtractor.clearGoogleCookies()
        }
        targetStore.liveSessionRenewer = { originURLString, reason in
            await CloudRelayHeadlessSessionRenewer.shared.renewSession(
                originURLString: originURLString,
                reason: reason
            )
        }
    }

    public var body: some Scene {
        WindowGroup {
            AntigravityRootContainerView(
                store: store,
                activeVerifyCase: $activeVerifyCase,
                activeShowcaseCase: activeShowcaseCase
            )
                .environment(\.appLanguage, store.appearancePreferences.language)
                .environment(\.locale, Locale(identifier: store.appearancePreferences.language.localeIdentifier))
                .preferredColorScheme(resolvedColorScheme)
                .onAppear {
                    applyUIKitWindowInterfaceStyle(resolvedColorScheme)
                }
                .onChange(of: resolvedColorScheme) { _, newScheme in
                    applyUIKitWindowInterfaceStyle(newScheme)
                }
                .task {
                    await performInitialLaunchTask()
                }
                .modifier(WatchCompanionSyncModifier(store: store, isVerifyMode: activeVerifyCase != nil || activeShowcaseCase != nil))
                .modifier(WatchHostConnectivitySyncModifier(store: store, isVerifyMode: activeVerifyCase != nil || activeShowcaseCase != nil))
                .onChange(of: scenePhase) { oldPhase, newPhase in
                    handleScenePhaseChange(from: oldPhase, to: newPhase)
                }
                #if canImport(UIKit)
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataWillBecomeUnavailableNotification)) { _ in
                    guard activeVerifyCase == nil && activeShowcaseCase == nil else { return }
                    ShortBackgroundGraceCoordinator.shared.cancel(store: store)
                    LiveActivityCoordinator.shared.stopBackgroundLiveSync(
                        markPaused: true,
                        invokeSuspend: true,
                        fallbackSuspend: { store.suspendNetworkingForBackground() }
                    )
                }
                #endif
                .onOpenURL { url in
                    handleOpenURL(url)
                }
        }
    }

    @MainActor
    private func performInitialLaunchTask() async {
        let ttfdSignpost = AntigravityPerfSignpost.begin(AntigravityPerfSignpost.appLaunchTTFD)
        defer { AntigravityPerfSignpost.end(AntigravityPerfSignpost.appLaunchTTFD, ttfdSignpost) }
        guard activeVerifyCase == nil && activeShowcaseCase == nil && !store.isVerificationMode else {
            store.isInitialSessionCheckComplete = true
            return
        }
        defer {
            store.isInitialSessionCheckComplete = true
        }
        let env = ProcessInfo.processInfo.environment
        let hasEnvEndpoint = !(env["ANTIGRAVITY_RELAY_URL"] ?? "").isEmpty
            || !(env["ANTIGRAVITY_BACKEND_URL"] ?? "").isEmpty
        // Prioritize KMP bring-up at `.userInitiated` only when restoring a paired host or env target;
        // on fresh unpaired installs, run at `.utility` so Kotlin/Native GC init never contends with Frame 0 layout.
        let kmpBootPriority: TaskPriority = (store.hasPairedBackend || hasEnvEndpoint) ? .userInitiated : .utility
        let kmpInitTask: Task<(any AntigravityKmpEnginePort)?, Never>? = (store.kmpEngine == nil)
            ? Task.detached(priority: kmpBootPriority) {
                KmpCoreEngineAdapter.makeDefault()
            }
            : nil

        // Load non-critical preferences concurrently; defer App Group & Companion XPC
        // services slightly past Frame 0 so they never contend with initial launch or handshake start.
        let activeStore = store
        let appearanceOverride = launchAppearanceOverride
        #if canImport(UIKit)
        let isForegroundAtLaunch = (UIApplication.shared.applicationState != .background)
        #else
        let isForegroundAtLaunch = (scenePhase != .background)
        #endif
        // Set foreground flag synchronously BEFORE disk hydration / network handshake fires
        // `.onChange` bursts, while yielding Frame 0 before querying ActivityKit XPC (`Activity.activities`).
        activeStore.isAppInForeground = isForegroundAtLaunch
        await Task.yield()
        LiveActivityCoordinator.shared.setAppForeground(isForegroundAtLaunch, store: activeStore)
        Task(priority: .utility) {
            await activeStore.loadPersistedV233Preferences()
            if let appearanceOverride {
                activeStore.appearancePreferences.appearanceMode = appearanceOverride
            }
            try? await Task.sleep(for: .milliseconds(400))
            await activeStore.consumePendingLiveActivityActions()
            NotificationCoordinator.shared.attach(store: activeStore)
            WatchConnectivityBridge.shared.attach(store: activeStore)
        }
        if let relayURL = env["ANTIGRAVITY_RELAY_URL"], !relayURL.isEmpty {
            let cookie = env["ANTIGRAVITY_RELAY_COOKIE"] ?? ""
            let authUser = env["ANTIGRAVITY_AUTHUSER"]
            let relayApiKey = env[SAPISIDHashGenerator.relayApiKeyEnvVarName]
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            _ = await store.connectCloudRelay(
                relayURLString: relayURL,
                sessionCookie: cookie,
                authUser: authUser,
                relayApiKey: relayApiKey,
                hostName: env["ANTIGRAVITY_HOST_NAME"] ?? "Antigravity Desktop"
            )
        } else if let backendURL = env["ANTIGRAVITY_BACKEND_URL"], !backendURL.isEmpty {
            let csrf = env["ANTIGRAVITY_CSRF_TOKEN"] ?? ""
            let sha256 = env["ANTIGRAVITY_CERT_SHA256"]
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            _ = await store.connectDirectLAN(
                endpointURLString: backendURL,
                csrfToken: csrf,
                certSHA256: sha256,
                hostName: env["ANTIGRAVITY_HOST_NAME"] ?? "Desktop"
            )
        } else if let saved = await store.hydrateSavedSessionFromDisk(deferStepWarmup: true) {
            if saved.channel == .cloudRelay,
               let savedCookie = saved.sessionCookie,
               SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(savedCookie) {
                CloudRelayLiveCookieCache.shared.update(savedCookie)
            }
            if store.kmpEngine == nil, let kmpInitTask {
                store.kmpEngine = await kmpInitTask.value
            }
            let connected = await store.connectSavedCredentials(saved)
            // Safety fallback: if Keychain cookie hit 401 before WebKit was woken, check WKWebsiteDataStore once.
            if !connected,
               saved.channel == .cloudRelay,
               store.isCloudReauthRequired,
               !CloudRelayCookieExtractor.hasActiveWebKitSession {
                let targetHost = RemoteHostInstance.parseRemoteControlTarget(saved.endpointURLString)
                    .flatMap { URL(string: $0.relayOrigin)?.host } ?? "antigravity.google.com"
                if let webKitCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader(
                    forHost: targetHost,
                    allowColdWebKitWakeup: true,
                    allowEmptyCookieWarmup: true
                ),
                   SAPISIDHashGenerator.hasRequiredGoogleAuthCookies(webKitCookie),
                   webKitCookie != saved.sessionCookie {
                    var refreshed = saved
                    refreshed.sessionCookie = webKitCookie
                    _ = await store.connectSavedCredentials(refreshed)
                }
            }
        } else if store.kmpEngine == nil, let kmpInitTask {
            Task(priority: .utility) {
                if activeStore.kmpEngine == nil {
                    activeStore.kmpEngine = await kmpInitTask.value
                }
            }
        }
    }

    @MainActor
    private func handleScenePhaseChange(from oldPhase: ScenePhase, to newPhase: ScenePhase) {
        guard activeVerifyCase == nil && activeShowcaseCase == nil else { return }
        switch newPhase {
        case .inactive:
            // Transitioning out of active foreground (Home swipe / app switch / screen lock):
            // request the Dynamic Island Live Activity while SpringBoard still allows foreground requests.
            if oldPhase == .active {
                store.isAppInForeground = false
                LiveActivityCoordinator.shared.setAppForeground(false, store: store)
            }
        case .background:
            store.isAppInForeground = false
            LiveActivityCoordinator.shared.setAppForeground(false, store: store)
            WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            LiveActivityCoordinator.shared.beginBackgroundLiveSyncIfNeeded(store: store) {
                ShortBackgroundGraceCoordinator.shared.schedule(store: store)
            }
        case .active:
            // User entered/returned to the app: cancel any pending short-background suspension
            // so quick app switches (<12s) keep warm HTTP/2 connections & streams alive.
            ShortBackgroundGraceCoordinator.shared.cancel(store: store)
            store.isAppInForeground = true
            LiveActivityCoordinator.shared.setAppForeground(true, store: store)
            applyUIKitWindowInterfaceStyle(resolvedColorScheme)
            if case .cascadeChat(let cid) = store.activeRoute, !cid.isEmpty {
                if store.isUnsentLocalNewConversation(cid) {
                    store.isLoadingSteps = false
                    store.isSyncingLatestSteps = false
                } else {
                    let isEmpty = (store.stepsByCascadeId[cid] ?? []).isEmpty
                    if isEmpty {
                        store.isLoadingSteps = true
                    }
                    let returnedFromBackground = oldPhase == .background
                        || store.isNetworkingSuspended
                        || !store.isLiveBackendConnected
                    if returnedFromBackground
                        && (store.hasPairedBackend || store.isLiveBackendConnected)
                        && store.isDeviceNetworkReachable {
                        store.isSyncingLatestSteps = true
                    }
                    // While networking is suspended, `resumeNetworkingFromForeground()` below performs the
                    // single post-restore sync, so never fire a doomed duplicate sync here.
                    if !store.isNetworkingSuspended
                        && (!store.hasActiveStepSync(for: cid) || returnedFromBackground || store.isSyncingLatestSteps) {
                        store.syncStepsForCascade(
                            cid,
                            pollUntilIdle: true,
                            forceRefresh: isEmpty,
                            showLatestSyncIndicator: store.isSyncingLatestSteps || returnedFromBackground
                        )
                    }
                }
            }
            guard store.isNetworkingSuspended
                    || (store.isInitialSessionCheckComplete && !store.isConnectingToBackend && store.hasPairedBackend && !store.isLiveBackendConnected) else {
                if oldPhase == .inactive
                    && store.isInitialSessionCheckComplete
                    && !store.isConnectingToBackend
                    && store.hasPairedBackend
                    && store.activeHost.channel == .cloudRelay {
                    let activeStore = store
                    Task {
                        await activeStore.refreshAvailableRelayHostsIfStale(
                            minIntervalSeconds: 5.0,
                            verifyEndToEnd: false
                        )
                    }
                }
                return
            }
            let activeStore = store
            Task {
                await activeStore.consumePendingLiveActivityActions()
                await activeStore.resumeNetworkingFromForeground()
                LiveActivityCoordinator.shared.setAppForeground(true, store: activeStore)
                WatchConnectivityBridge.shared.sync(with: activeStore, immediate: true)
            }
        @unknown default:
            break
        }
    }

    @MainActor
    private func handleOpenURL(_ url: URL) {
        if let sceneCase = DebugSceneFactory.resolveDeepLink(url) {
            let deepLinkAppearance = DebugSceneFactory.resolveDeepLinkAppearance(url)
            if !store.isVerificationMode {
                let verifyStore = AntigravitySessionStore.makeESDDVerificationStore()
                verifyStore.configureForVerifyScene(sceneCase)
                if let deepLinkAppearance {
                    verifyStore.appearancePreferences.appearanceMode = deepLinkAppearance
                }
                store = verifyStore
            } else {
                store.configureForVerifyScene(sceneCase)
                if let deepLinkAppearance {
                    store.appearancePreferences.appearanceMode = deepLinkAppearance
                }
            }
            launchAppearanceOverride = deepLinkAppearance
            activeVerifyCase = sceneCase
            return
        }
        if let scheme = url.scheme?.lowercased(),
           (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity"),
           let host = url.host?.lowercased() {
            let pathId = url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            switch host {
            case "share":
                let activeStore = store
                Task {
                    _ = await activeStore.consumePendingSharePayload(id: pathId.isEmpty ? nil : pathId)
                }
                return
            case "cascade", "c":
                LiveActivityCoordinator.shared.setAppForeground(true, store: store)
                if !pathId.isEmpty {
                    NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: pathId)
                    store.selectCascade(pathId, prioritizeLatestRefresh: true)
                }
                return
            case "changes", "diff":
                if !pathId.isEmpty {
                    store.selectCascade(pathId)
                }
                store.activeRoute = .turnDiffReview
                return
            case "artifact", "plan":
                if !pathId.isEmpty {
                    store.selectCascade(pathId)
                }
                store.activeRoute = .planReview
                return
            default:
                break
            }
        }
        let rawURL = url.absoluteString
        if RemoteHostInstance.isDirectLANPairingURI(rawURL)
            || RemoteHostInstance.parseRemoteControlTarget(rawURL) != nil {
            activeVerifyCase = nil
            launchAppearanceOverride = nil
            if store.isVerificationMode {
                let liveStore = AntigravitySessionStore.makeLiveStore()
                Self.attachLiveWebKitCookieBridge(to: liveStore)
                liveStore.isInitialSessionCheckComplete = true
                store = liveStore
            }
            let activeStore = store
            if RemoteHostInstance.isDirectLANPairingURI(rawURL),
               let comps = URLComponents(string: rawURL),
               let targetURL = comps.queryItems?.first(where: { $0.name == "url" })?.value {
                let name = comps.queryItems?.first(where: { $0.name == "name" })?.value ?? "Desktop"
                activeStore.beginOptimisticConnectingSession(
                    hostName: name,
                    channel: .directHost,
                    endpointURLString: targetURL
                )
            } else if let target = RemoteHostInstance.parseRemoteControlTarget(rawURL) {
                let displayHost = RemoteHostInstance.friendlyPlaceholderHostName(
                    from: target.instanceId,
                    channel: .cloudRelay
                )
                activeStore.beginOptimisticConnectingSession(
                    hostName: displayHost,
                    channel: .cloudRelay,
                    endpointURLString: target.canonicalRelayURLString,
                    instanceId: target.instanceId,
                    deepLinkedConversationId: target.conversationId
                )
            }
            Task {
                if activeStore.kmpEngine == nil {
                    activeStore.kmpEngine = await Task.detached(priority: .userInitiated) {
                        KmpCoreEngineAdapter.makeDefault()
                    }.value
                }
                let webCookie = await CloudRelayCookieExtractor.readGoogleCookieHeader() ?? ""
                let ok = await activeStore.connectWithPairingURI(rawURL, fallbackCookie: webCookie)
                if ok {
                    if case .cascadeChat = activeStore.activeRoute {
                        // Keep deep-linked conversation open (`?p=c%2F<cascadeId>`)
                    } else {
                        activeStore.activeRoute = .tabRoot
                    }
                } else if activeStore.hasPairedBackend {
                    activeStore.activeRoute = .pairingSettings
                }
            }
        }
    }

    private var resolvedColorScheme: ColorScheme? {
        if let activeVerifyCase {
            if let overrideMode = launchAppearanceOverride {
                return colorScheme(for: overrideMode)
            }
            return activeVerifyCase == .liveActivitySpec ? .light : .dark
        }
        return colorScheme(for: store.appearancePreferences.appearanceMode)
    }

    private func colorScheme(for mode: AppAppearanceMode) -> ColorScheme? {
        switch mode {
        case .system:
            return nil
        case .dark:
            return .dark
        case .light:
            return .light
        }
    }

    private func applyUIKitWindowInterfaceStyle(_ scheme: ColorScheme?) {
        #if canImport(UIKit)
        let style: UIUserInterfaceStyle
        switch scheme {
        case .dark:
            style = .dark
        case .light:
            style = .light
        case nil:
            style = .unspecified
        @unknown default:
            style = .unspecified
        }
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for window in windowScene.windows where window.overrideUserInterfaceStyle != style {
                window.overrideUserInterfaceStyle = style
            }
        }
        #endif
    }
}

private struct WatchCompanionSyncModifier: ViewModifier {
    let store: AntigravitySessionStore
    let isVerifyMode: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: store.summaries) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeHost) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.selectedHostScope) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeTurnDiffs.count) { _, _ in
                guard !isVerifyMode else { return }
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.activeRoute) { _, newRoute in
                guard !isVerifyMode else { return }
                if case .cascadeChat(let cid) = newRoute, !cid.isEmpty {
                    NotificationCoordinator.shared.clearDeliveredNotifications(forCascadeId: cid)
                }
            }
            .onChange(of: store.lastNotificationEvent?.id) { _, _ in
                guard !isVerifyMode else { return }
                NotificationCoordinator.shared.deliverIfNeeded(event: store.lastNotificationEvent, store: store)
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            .onContinueUserActivity(WatchConnectivityCodec.handoffActivityType) { activity in
                guard !isVerifyMode else { return }
                if let userInfo = activity.userInfo {
                    WatchConnectivityBridge.shared.handleHandoffUserInfo(userInfo, in: store)
                }
            }
    }
}

/// Keeps Apple Watch updated in real time whenever any paired host, Cloud Relay peer,
/// pairing status, or iPhone network reachability changes (split into its own `ViewModifier`
/// to keep Swift 6 type-checking fast).
private struct WatchHostConnectivitySyncModifier: ViewModifier {
    let store: AntigravitySessionStore
    let isVerifyMode: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: store.hosts) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.availableRelayInstances) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isLiveBackendConnected) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isCloudOnline) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isCloudReauthRequired) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.isDeviceNetworkReachable) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
            .onChange(of: store.hasPairedBackend) { _, _ in
                guard !isVerifyMode else { return }
                LiveActivityCoordinator.shared.sync(with: store)
                WatchConnectivityBridge.shared.sync(with: store)
            }
    }
}

/// Manages the brief background-task grant backing `AntigravitySessionStore.scheduleBackgroundSuspensionWithGrace`
/// so quick app switches (<12s) preserve warm HTTP/2 connections while longer background stays cleanly
/// suspend networking and end the OS background assertion.
@MainActor
private final class ShortBackgroundGraceCoordinator {
    static let shared = ShortBackgroundGraceCoordinator()
    #if canImport(UIKit)
    private var backgroundTaskId: UIBackgroundTaskIdentifier = .invalid
    #endif

    func schedule(store: AntigravitySessionStore) {
        #if canImport(UIKit)
        endTaskIfNeeded()
        let taskId = UIApplication.shared.beginBackgroundTask(withName: "PocketIonShortBackgroundGrace") {
            Task { @MainActor in
                store.suspendNetworkingForBackground()
                ShortBackgroundGraceCoordinator.shared.endTaskIfNeeded()
            }
        }
        guard taskId != .invalid else {
            store.suspendNetworkingForBackground()
            return
        }
        backgroundTaskId = taskId
        store.scheduleBackgroundSuspensionWithGrace {
            ShortBackgroundGraceCoordinator.shared.endTaskIfNeeded()
        }
        #else
        store.suspendNetworkingForBackground()
        #endif
    }

    func cancel(store: AntigravitySessionStore) {
        store.cancelPendingBackgroundSuspension()
        endTaskIfNeeded()
    }

    private func endTaskIfNeeded() {
        #if canImport(UIKit)
        guard backgroundTaskId != .invalid else { return }
        let taskId = backgroundTaskId
        backgroundTaskId = .invalid
        UIApplication.shared.endBackgroundTask(taskId)
        #endif
    }
}
