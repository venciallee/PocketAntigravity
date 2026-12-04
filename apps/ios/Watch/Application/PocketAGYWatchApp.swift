import SwiftUI
import AntigravityData

@main
public struct PocketAGYWatchApp: App {
    @State private var store = WatchAppStore()

    public init() {}

    public var body: some Scene {
        WindowGroup {
            WatchRootContainerView(store: store)
                .preferredColorScheme(.dark)
                .onAppear {
                    WatchLaunchRouteCoordinator.shared.attach(store: store)
                }
                .onOpenURL { url in
                    store.handleDeepLinkURL(url)
                }
        }

        #if os(watchOS)
        WKNotificationScene(
            controller: WatchApprovalNotificationController.self,
            category: WatchConnectivityCodec.approvalNotificationCategory
        )
        #endif
    }
}

/// Root navigation & sheet router hosting all 8 Apple Watch companion screens (`W01`..`W08`).
public struct WatchRootContainerView: View {
    @Bindable public var store: WatchAppStore

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let approval = store.activeApprovalSheet {
                let alwaysAllowAction: (@MainActor () -> Void)? = approval.allowsAlwaysAllow
                    ? { @MainActor in store.approveCommand(approval, scope: .always) }
                    : nil
                let voiceConfirmAction: (@MainActor () -> Void)? = approval.allowsVoiceConfirmation
                    ? { @MainActor in
                        if store.isApprovalVoiceListening {
                            store.stopApprovalVoiceConfirmation()
                        } else {
                            store.startApprovalVoiceConfirmation(for: approval)
                        }
                    }
                    : nil
                WatchApprovalNotificationView(
                    approval: approval,
                    isVoiceConfirmListening: store.isApprovalVoiceListening,
                    voiceConfirmCountdownSeconds: store.voiceApprovalCountdownSecondsRemaining,
                    onAllow: { store.approveCommand(approval, scope: .once) },
                    onAlwaysAllow: alwaysAllowAction,
                    onDeny: { store.denyCommand(approval) },
                    onReplyByVoice: { store.replyByVoice(for: approval) },
                    onStartVoiceConfirm: voiceConfirmAction,
                    onCancelVoiceCountdown: { store.cancelVoiceApprovalCountdown() }
                )
            } else if store.isVoiceSheetPresented {
                WatchVoiceInputView(store: store) {
                    store.dismissVoiceInput()
                }
            } else {
                NavigationStack(path: $store.navigationPath) {
                    WatchSessionsListView(store: store)
                        .navigationDestination(for: WatchNavigationDestination.self) { destination in
                            switch destination {
                            case .devices:
                                WatchDevicesView(store: store) {
                                    popNavigation()
                                }
                            case .chat(let cascadeId):
                                WatchChatStreamView(store: store, cascadeId: cascadeId) {
                                    popNavigation()
                                }
                            case .artifact(let cascadeId):
                                WatchArtifactSummaryView(store: store, cascadeId: cascadeId) {
                                    popNavigation()
                                }
                            case .changes(let cascadeId):
                                WatchChangedFilesView(store: store, cascadeId: cascadeId) {
                                    popNavigation()
                                }
                            }
                        }
                }
            }

            if let toast = store.statusToastMessage {
                Text(toast)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(WatchTheme.inkPrimary)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .minimumScaleFactor(0.85)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .fill(WatchTheme.elevatedButton.opacity(0.95))
                    )
                    .padding(.horizontal, 10)
                    .padding(.bottom, 10)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
                    .accessibilityIdentifier("watch.toast.banner")
            }
        }
        .background(WatchTheme.canvas.ignoresSafeArea())
        .animation(.easeInOut(duration: 0.2), value: store.statusToastMessage)
    }

    private func popNavigation() {
        if !store.navigationPath.isEmpty {
            store.navigationPath.removeLast()
        }
    }
}
