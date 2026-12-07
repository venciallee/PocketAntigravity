import Foundation
import AntigravityData
#if canImport(UserNotifications)
import UserNotifications
#endif

/// Manages iOS & mirrored Apple Watch notifications for waiting approvals (`W08`), run completions, and errors
/// while respecting `AppAppearancePreferences` and routing Watch/iOS quick actions (`Allow`, `Deny`, `Reply by voice`)
/// directly back into `AntigravitySessionStore`.
@MainActor
public final class NotificationCoordinator: NSObject {
    public static let shared = NotificationCoordinator()

    private var deliveredEventIds: Set<String> = []
    private weak var attachedStore: AntigravitySessionStore?
    private var categoriesRegistered: Bool = false
    private var hasAttemptedContextualAuthorization: Bool = false

    private override init() {
        super.init()
    }

    public func attach(store: AntigravitySessionStore) {
        self.attachedStore = store
        store.onLocalNotificationEvent = { [weak self, weak store] event in
            guard let self else { return }
            self.deliverIfNeeded(event: event, store: store)
            if let store {
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
        }
        store.onUserTaskDispatched = { [weak self, weak store] in
            guard let self, let store else { return }
            self.requestAuthorizationIfNeeded(preferences: store.appearancePreferences, force: false)
        }
        registerApprovalCategoryIfNeeded()
    }

    public func registerApprovalCategoryIfNeeded() {
        guard !categoriesRegistered else { return }
        categoriesRegistered = true
        #if canImport(UserNotifications) && os(iOS)
        let allowAction = UNNotificationAction(
            identifier: WatchConnectivityCodec.allowActionIdentifier,
            title: "Allow",
            options: [.authenticationRequired]
        )
        let denyAction = UNNotificationAction(
            identifier: WatchConnectivityCodec.denyActionIdentifier,
            title: "Deny",
            options: [.destructive]
        )
        let replyVoiceAction = UNTextInputNotificationAction(
            identifier: WatchConnectivityCodec.replyVoiceActionIdentifier,
            title: "Reply by voice",
            options: [],
            textInputButtonTitle: "Send",
            textInputPlaceholder: "Speak instruction…"
        )
        let approvalCategory = UNNotificationCategory(
            identifier: WatchConnectivityCodec.approvalNotificationCategory,
            actions: [allowAction, denyAction, replyVoiceAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        center.setNotificationCategories([approvalCategory])
        #endif
    }

    public func requestAuthorizationIfNeeded(
        preferences: AppAppearancePreferences,
        force: Bool = true
    ) {
        guard preferences.notificationsEnabled else { return }
        let env = ProcessInfo.processInfo.environment
        if env["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] == "1"
            || env["XCTestConfigurationFilePath"] != nil {
            return
        }
        if !force {
            guard !hasAttemptedContextualAuthorization else { return }
            hasAttemptedContextualAuthorization = true
        }
        registerApprovalCategoryIfNeeded()
        #if canImport(UserNotifications) && os(iOS)
        let center = UNUserNotificationCenter.current()
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .notDetermined else { return }
            center.requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
        }
        #endif
    }

    public func deliverIfNeeded(
        event: LocalNotificationEvent,
        store: AntigravitySessionStore? = nil
    ) {
        guard !deliveredEventIds.contains(event.id) else { return }
        deliveredEventIds.insert(event.id)
        registerApprovalCategoryIfNeeded()

        #if canImport(UserNotifications) && os(iOS)
        let activeStore = store ?? attachedStore
        let summary = activeStore?.summaries.first(where: {
            $0.cascadeId == event.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, event.cascadeId)
        })
        let waitingStep = activeStore?.pendingWaitingSteps(for: event.cascadeId).last
            ?? summary?.pendingWaitingSteps.last(where: \.isWaitingForUser)
        let isApproval = event.isApproval
            || summary?.status == .waiting
            || summary?.status == .blocked
            || waitingStep != nil
            || event.title.localizedCaseInsensitiveContains("approv")
            || event.title.localizedCaseInsensitiveContains("command")

        let content = UNMutableNotificationContent()
        content.title = event.title
        content.body = event.body
        content.sound = .default
        if !event.cascadeId.isEmpty {
            content.threadIdentifier = event.cascadeId
        }

        var info: [String: Any] = ["cascadeId": event.cascadeId]
        if isApproval {
            let isZh = Locale.preferredLanguages.first?.lowercased().hasPrefix("zh") == true
            content.categoryIdentifier = WatchConnectivityCodec.approvalNotificationCategory
            info["cascadeTitle"] = summary?.title ?? event.title
            info["stepIndex"] = waitingStep?.stepIndex ?? max(1, event.stepIndex)
            info["totalSteps"] = max(event.totalSteps, summary?.totalSteps ?? 1, waitingStep?.stepIndex ?? 1)
            let permSpec = waitingStep?.effectiveRequestedInteraction?.permission
            let lowerPermAction = permSpec?.action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
            let dynamicPromptTitle: String = {
                if let desc = permSpec?.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines), !desc.isEmpty {
                    return desc
                }
                if lowerPermAction == "execute_url" {
                    return isZh ? "允许在此网址执行操作？" : "Allow executing actions on this URL?"
                }
                if waitingStep?.runCommand != nil || lowerPermAction == "command" || lowerPermAction == "unsandboxed" {
                    return isZh ? "确认执行命令？" : "Run this command?"
                }
                return isZh ? "需要你的审批" : "Approval required"
            }()
            info["promptTitle"] = dynamicPromptTitle
            info["commandLine"] = waitingStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) }
                ?? event.pendingActionPreview
                ?? summary?.pendingInteractionTitle
                ?? event.body
            if let cwd = waitingStep?.runCommand?.cwd.trimmingCharacters(in: .whitespacesAndNewlines), !cwd.isEmpty {
                info["workingDirectory"] = cwd
            }
            if let detail = (waitingStep?.effectiveRequestedInteraction?.rawSummary ?? event.pendingActionPreview)?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !detail.isEmpty {
                info["detailSummary"] = detail
            }
        }
        content.userInfo = info

        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: 0.5, repeats: false)
        let request = UNNotificationRequest(identifier: event.id, content: content, trigger: trigger)
        UNUserNotificationCenter.current().add(request)
        #endif
    }

    public func deliverIfNeeded(
        event: (id: String, title: String, body: String, cascadeId: String)?,
        store: AntigravitySessionStore? = nil
    ) {
        guard let event else { return }
        let activeStore = store ?? attachedStore
        let summary = activeStore?.summaries.first(where: {
            $0.cascadeId == event.cascadeId || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, event.cascadeId)
        })
        let isApproval = (summary?.status == .waiting || summary?.status == .blocked)
            || event.title.localizedCaseInsensitiveContains("approv")
            || event.title.localizedCaseInsensitiveContains("command")
        let structured = LocalNotificationEvent(
            id: event.id,
            cascadeId: event.cascadeId,
            title: event.title,
            body: event.body,
            newStatus: isApproval ? .waiting : (summary?.status ?? .done),
            isApproval: isApproval,
            stepIndex: max(1, summary?.currentStepIndex ?? 1),
            totalSteps: max(1, summary?.totalSteps ?? 1),
            pendingActionPreview: summary?.pendingInteractionTitle
        )
        deliverIfNeeded(event: structured, store: store)
    }

    /// Surgically removes ONLY delivered notifications belonging to `cascadeId`, preserving
    /// notifications for all other conversations in Notification Center and on Apple Watch.
    public func clearDeliveredNotifications(forCascadeId cascadeId: String) {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UserNotifications) && os(iOS)
        let center = UNUserNotificationCenter.current()
        center.getDeliveredNotifications { notifications in
            let meta = notifications.map { item in
                NotificationPolicy.DeliveredNotificationMeta(
                    identifier: item.request.identifier,
                    threadIdentifier: item.request.content.threadIdentifier,
                    userInfoCascadeId: item.request.content.userInfo["cascadeId"] as? String
                )
            }
            let matching = NotificationPolicy.matchingIdentifiersToClear(
                forCascadeId: trimmed,
                delivered: meta
            )
            if !matching.isEmpty {
                center.removeDeliveredNotifications(withIdentifiers: matching)
            }
        }
        #endif
    }

    fileprivate func handleNotificationAction(
        actionIdentifier: String,
        cascadeId: String,
        stepIndex: Int?,
        userText: String?
    ) {
        if !cascadeId.isEmpty {
            clearDeliveredNotifications(forCascadeId: cascadeId)
        }
        guard let store = attachedStore else { return }
        if !cascadeId.isEmpty, store.activeCascadeId != cascadeId {
            store.selectCascade(cascadeId)
        }
        switch actionIdentifier {
        case WatchConnectivityCodec.allowActionIdentifier:
            Task { @MainActor in
                await store.resolveNotificationApprovalAction(
                    cascadeId: cascadeId,
                    stepIndex: stepIndex,
                    allow: true
                )
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            return
        case WatchConnectivityCodec.denyActionIdentifier:
            Task { @MainActor in
                await store.resolveNotificationApprovalAction(
                    cascadeId: cascadeId,
                    stepIndex: stepIndex,
                    allow: false
                )
                WatchConnectivityBridge.shared.sync(with: store, immediate: true)
            }
            return
        case WatchConnectivityCodec.replyVoiceActionIdentifier:
            if let text = userText?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
                store.composerDraftText = text
                store.sendCurrentDraft()
            }
        case UNNotificationDefaultActionIdentifier:
            if !cascadeId.isEmpty {
                store.selectCascade(cascadeId, prioritizeLatestRefresh: true)
            }
        default:
            break
        }
        WatchConnectivityBridge.shared.sync(with: store, immediate: true)
    }
}

#if canImport(UserNotifications) && os(iOS)
extension NotificationCoordinator: UNUserNotificationCenterDelegate {
    public nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .list])
    }

    public nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let actionId = response.actionIdentifier
        let userInfo = response.notification.request.content.userInfo
        let cascadeId = (userInfo["cascadeId"] as? String) ?? ""
        let stepIndex = userInfo["stepIndex"] as? Int
        let userText = (response as? UNTextInputNotificationResponse)?.userText
        Task { @MainActor in
            NotificationCoordinator.shared.handleNotificationAction(
                actionIdentifier: actionId,
                cascadeId: cascadeId,
                stepIndex: stepIndex,
                userText: userText
            )
        }
        completionHandler()
    }
}
#endif
