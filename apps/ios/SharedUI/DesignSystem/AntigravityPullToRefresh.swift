import SwiftUI
#if canImport(UIKit) && os(iOS)
import UIKit
#endif

/// Pure geometry and animation metrics for the version-adaptive pull-to-refresh orb.
/// Kept deterministic and side-effect-free for unit testing and zero-jank scroll updates.
public enum AntigravityPullToRefreshMetrics {
    /// Pull distance (in pt) at which the indicator reaches full threshold tension (`progress == 1.0`).
    public static let triggerHeight: CGFloat = 60.0

    /// Maximum rubber-band over-pull normalized progress.
    public static let maxProgress: CGFloat = 1.35

    /// Normalizes a raw pull distance (in pt) into `[0, maxProgress]`.
    public static func progress(forPullDistance distance: CGFloat) -> CGFloat {
        guard distance > 0 else { return 0 }
        return min(max(distance / triggerHeight, 0), maxProgress)
    }

    /// Smooth opacity ramp so the orb emerges gracefully without popping at 1pt overscroll.
    public static func orbOpacity(progress: CGFloat, isRefreshing: Bool) -> Double {
        if isRefreshing { return 1.0 }
        let clamped = min(max((progress - 0.06) / 0.34, 0), 1)
        return Double(clamped)
    }

    /// Elastic scale curve: grows smoothly to `1.0`, pops gently to `1.06` past threshold.
    public static func orbScale(
        progress: CGFloat,
        isRefreshing: Bool,
        reduceMotion: Bool
    ) -> CGFloat {
        if reduceMotion { return 1.0 }
        if isRefreshing { return 1.0 }
        let clamped = min(max(progress, 0), maxProgress)
        if clamped < 1.0 {
            return 0.72 + 0.28 * clamped
        }
        let overPull = min(clamped - 1.0, 0.35) / 0.35
        return 1.0 + 0.06 * overPull
    }

    /// Leading arc sweep fraction (`0...1`) while pulling vs refreshing.
    public static func arcSweep(progress: CGFloat, isRefreshing: Bool) -> CGFloat {
        if isRefreshing { return 0.68 }
        let clamped = min(max(progress, 0), 1.0)
        return 0.10 + 0.68 * clamped
    }

    /// Organic rotation angle (in degrees) driven by pull distance.
    public static func pullRotationDegrees(progress: CGFloat) -> Double {
        -90.0 + Double(min(max(progress, 0), maxProgress)) * 210.0
    }
}

/// Platform-native circular pull-to-refresh orb matching PocketAntigravity's floating chrome language
/// (`AntigravityBackButton` & `AntigravityScrollToBottomButton`):
/// - **iOS 26+**: Native Liquid Glass (`glassEffect(.regular.tint(...), in: Circle())`) with smoked
///   obsidian dark-mode anchoring and airy light-mode refraction.
/// - **iOS 18–25**: Frosted `.ultraThinMaterial` orb with specular top-to-bottom hairline rim and soft shadow.
/// - **Reduce Transparency / Reduce Motion**: Clean solid elevated surface and static arc fallback.
public struct AntigravityPullToRefreshOrbView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var progress: CGFloat
    public var isRefreshing: Bool
    public var isAnimated: Bool
    public var diameter: CGFloat

    public init(
        progress: CGFloat,
        isRefreshing: Bool,
        isAnimated: Bool = true,
        diameter: CGFloat = 40
    ) {
        self.progress = progress
        self.isRefreshing = isRefreshing
        self.isAnimated = isAnimated
        self.diameter = diameter
    }

    private var isThresholdReached: Bool {
        isRefreshing || progress >= 0.92
    }

    private var activeStrokeColor: Color {
        isThresholdReached ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary
    }

    public var body: some View {
        let opacity = AntigravityPullToRefreshMetrics.orbOpacity(
            progress: progress,
            isRefreshing: isRefreshing
        )
        let scale = AntigravityPullToRefreshMetrics.orbScale(
            progress: progress,
            isRefreshing: isRefreshing,
            reduceMotion: reduceMotion
        )

        ZStack {
            if isRefreshing {
                refreshingArc
            } else {
                pullingArc
            }
        }
        .frame(width: diameter, height: diameter)
        .antigravityLiquidGlass(in: Circle(), isInteractive: false)
        .scaleEffect(scale)
        .opacity(opacity)
        .animation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion), value: isRefreshing)
        .animation(AntigravityMotion.stateTint(reduceMotion: reduceMotion), value: isThresholdReached)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(isRefreshing ? "Refreshing" : "Pull to refresh")
        .accessibilityIdentifier("antigravity-pull-refresh-orb")
    }

    private var pullingArc: some View {
        let sweep = AntigravityPullToRefreshMetrics.arcSweep(progress: progress, isRefreshing: false)
        let angle = AntigravityPullToRefreshMetrics.pullRotationDegrees(progress: progress)
        return ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: 2.0)
                .frame(width: 18, height: 18)

            Circle()
                .trim(from: 0.0, to: sweep)
                .stroke(
                    activeStrokeColor,
                    style: StrokeStyle(lineWidth: 2.1, lineCap: .round)
                )
                .frame(width: 18, height: 18)
                .rotationEffect(.degrees(angle))
        }
    }

    @ViewBuilder
    private var refreshingArc: some View {
        if isAnimated && !reduceMotion {
            AntigravitySpinningRefreshArcView()
        } else {
            ZStack {
                Circle()
                    .stroke(AntigravityTheme.ringTrack, lineWidth: 2.0)
                    .frame(width: 18, height: 18)

                Circle()
                    .trim(from: 0.0, to: 0.68)
                    .stroke(
                        AntigravityTheme.accentPeriwinkle,
                        style: StrokeStyle(lineWidth: 2.1, lineCap: .round)
                    )
                    .frame(width: 18, height: 18)
                    .rotationEffect(.degrees(-90.0))
            }
        }
    }
}

/// GPU-driven repeating rotation arc for the pull-to-refresh orb.
/// Avoids 60Hz `TimelineView` SwiftUI graph & Liquid Glass relayout churn on the Main Thread.
private struct AntigravitySpinningRefreshArcView: View {
    @State private var isSpinning: Bool = false

    var body: some View {
        ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: 2.0)
                .frame(width: 18, height: 18)

            Circle()
                .trim(from: 0.0, to: 0.62)
                .stroke(
                    AntigravityTheme.accentPeriwinkle,
                    style: StrokeStyle(lineWidth: 2.1, lineCap: .round)
                )
                .frame(width: 18, height: 18)
                .rotationEffect(.degrees(isSpinning ? 270.0 : -90.0))
                .animation(
                    .linear(duration: 0.95).repeatForever(autoreverses: false),
                    value: isSpinning
                )
        }
        .onAppear {
            isSpinning = true
        }
    }
}

#if canImport(UIKit) && os(iOS)
@MainActor
@Observable
private final class AntigravityRefreshVisualState {
    var progress: CGFloat = 0
    var isRefreshing: Bool = false
    var isVisible: Bool = false
}

private struct AntigravityPullToRefreshOrbHostView: View {
    var state: AntigravityRefreshVisualState

    var body: some View {
        if state.isVisible || state.isRefreshing {
            AntigravityPullToRefreshOrbView(
                progress: state.progress,
                isRefreshing: state.isRefreshing
            )
        } else {
            Color.clear
                .frame(width: 40, height: 40)
        }
    }
}

/// Drop-in `UIRefreshControl` subclass that preserves 100% of UIKit's native scroll rubber-banding,
/// contentInset pinning, and collapse physics while replacing the legacy system spinner with
/// `AntigravityPullToRefreshOrbView` (Liquid Glass on iOS 26+, frosted material on iOS 18–25).
@MainActor
public final class AntigravityRefreshControl: UIRefreshControl {
    private let visualState = AntigravityRefreshVisualState()
    private var hostingController: UIHostingController<AntigravityPullToRefreshOrbHostView>?
    private var hasTriggeredThresholdHaptic: Bool = false

    public override init() {
        super.init()
        configureVisualHost()
    }

    public required init?(coder: NSCoder) {
        super.init(coder: coder)
        configureVisualHost()
    }

    private func configureVisualHost() {
        tintColor = .clear
        backgroundColor = .clear
        clipsToBounds = false

        let host = UIHostingController(rootView: AntigravityPullToRefreshOrbHostView(state: visualState))
        host.view.backgroundColor = .clear
        host.view.isOpaque = false
        host.view.isUserInteractionEnabled = false
        host.view.clipsToBounds = false
        host.safeAreaRegions = []
        addSubview(host.view)
        hostingController = host

        addTarget(self, action: #selector(handleNativeValueChanged), for: .valueChanged)
    }

    private func suppressLegacySpinnerSubviews() {
        let hostView = hostingController?.view
        for subview in subviews where subview !== hostView {
            if !subview.isHidden {
                subview.isHidden = true
            }
            if subview.alpha != 0 {
                subview.alpha = 0
            }
            if subview.layer.opacity != 0 {
                subview.layer.opacity = 0
            }
        }
    }

    public override func didAddSubview(_ subview: UIView) {
        super.didAddSubview(subview)
        suppressLegacySpinnerSubviews()
        if let hostView = hostingController?.view, subview !== hostView {
            bringSubviewToFront(hostView)
        }
    }

    public override func didMoveToWindow() {
        super.didMoveToWindow()
        suppressLegacySpinnerSubviews()
    }

    @objc private func handleNativeValueChanged() {
        suppressLegacySpinnerSubviews()
        visualState.isRefreshing = true
        visualState.isVisible = true
        visualState.progress = 1.0
    }

    public override func beginRefreshing() {
        super.beginRefreshing()
        suppressLegacySpinnerSubviews()
        visualState.isRefreshing = true
        visualState.isVisible = true
        visualState.progress = 1.0
    }

    public override func endRefreshing() {
        super.endRefreshing()
        suppressLegacySpinnerSubviews()
        visualState.isRefreshing = false
        hasTriggeredThresholdHaptic = false
    }

    public override func layoutSubviews() {
        super.layoutSubviews()

        // Suppress UIKit's legacy daisy-wheel spinner subviews while keeping our hosted orb visible.
        suppressLegacySpinnerSubviews()
        let hostView = hostingController?.view

        if let hostView {
            let orbCanvasSize: CGFloat = 56
            let centerY = max(bounds.midY, orbCanvasSize * 0.5)
            hostView.frame = CGRect(
                x: bounds.midX - orbCanvasSize * 0.5,
                y: centerY - orbCanvasSize * 0.5,
                width: orbCanvasSize,
                height: orbCanvasSize
            )
            bringSubviewToFront(hostView)
        }

        let pullDistance = max(0, max(bounds.height, -frame.origin.y))
        let nextProgress = AntigravityPullToRefreshMetrics.progress(forPullDistance: pullDistance)
        let activeRefreshing = isRefreshing
        let nextVisible = activeRefreshing || pullDistance > 2.0

        if !activeRefreshing && nextProgress >= 1.0 && !hasTriggeredThresholdHaptic {
            hasTriggeredThresholdHaptic = true
            AntigravityHaptics.lightImpact()
        } else if !activeRefreshing && pullDistance <= 4.0 {
            hasTriggeredThresholdHaptic = false
        }

        if visualState.isRefreshing != activeRefreshing {
            visualState.isRefreshing = activeRefreshing
        }
        if visualState.isVisible != nextVisible {
            visualState.isVisible = nextVisible
        }
        if abs(visualState.progress - nextProgress) > 0.005 {
            visualState.progress = nextProgress
        }
    }
}

/// Skins SwiftUI's native `.refreshable` `UIRefreshControl` on the enclosing `UIScrollView` with
/// `AntigravityPullToRefreshOrbView` without replacing `scrollView.refreshControl` (which iOS 18–26
/// `HostingScrollView` resets whenever SwiftUI updates `ScrollView` configuration).
private struct AntigravityScrollViewRefreshSkinBridge: UIViewRepresentable {
    let isEnabled: Bool

    final class ProbeView: UIView {
        var onHierarchyChanged: (() -> Void)?

        override func didMoveToSuperview() {
            super.didMoveToSuperview()
            onHierarchyChanged?()
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            onHierarchyChanged?()
        }
    }

    @MainActor
    final class Coordinator: NSObject {
        var isEnabled: Bool
        private let visualState = AntigravityRefreshVisualState()
        private var hostingController: UIHostingController<AntigravityPullToRefreshOrbHostView>?
        private weak var observedScrollView: UIScrollView?
        private weak var skinnedRefreshControl: UIRefreshControl?
        private var scrollViewRefreshControlObs: NSKeyValueObservation?
        private var refreshControlBoundsObs: NSKeyValueObservation?
        private var hasTriggeredThresholdHaptic: Bool = false

        init(isEnabled: Bool) {
            self.isEnabled = isEnabled
            super.init()
        }

        func sync(from probeView: UIView) {
            if let resolvedScrollView = findEnclosingScrollView(from: probeView),
               observedScrollView !== resolvedScrollView {
                scrollViewRefreshControlObs?.invalidate()
                scrollViewRefreshControlObs = nil
                detachSkinFromRefreshControl()
                observedScrollView = resolvedScrollView
                scrollViewRefreshControlObs = resolvedScrollView.observe(\.refreshControl, options: [.initial, .new]) { [weak self] scrollView, _ in
                    Task { @MainActor [weak self, weak scrollView] in
                        guard let self, let scrollView else { return }
                        self.attachSkin(to: scrollView.refreshControl)
                    }
                }
            }
            if let scrollView = observedScrollView {
                attachSkin(to: scrollView.refreshControl)
            }
        }

        func detach() {
            scrollViewRefreshControlObs?.invalidate()
            scrollViewRefreshControlObs = nil
            observedScrollView = nil
            detachSkinFromRefreshControl()
        }

        private func detachSkinFromRefreshControl() {
            refreshControlBoundsObs?.invalidate()
            refreshControlBoundsObs = nil
            if let current = skinnedRefreshControl {
                current.removeTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
            }
            hostingController?.view.removeFromSuperview()
            hostingController = nil
            skinnedRefreshControl = nil
            visualState.isRefreshing = false
            visualState.isVisible = false
            visualState.progress = 0
            hasTriggeredThresholdHaptic = false
        }

        private func attachSkin(to refreshControl: UIRefreshControl?) {
            guard isEnabled, let refreshControl else {
                detachSkinFromRefreshControl()
                return
            }
            if refreshControl is AntigravityRefreshControl {
                return
            }
            if skinnedRefreshControl !== refreshControl {
                detachSkinFromRefreshControl()
                skinnedRefreshControl = refreshControl
                refreshControl.tintColor = .clear
                refreshControl.backgroundColor = .clear
                refreshControl.clipsToBounds = false

                let host = UIHostingController(rootView: AntigravityPullToRefreshOrbHostView(state: visualState))
                host.view.backgroundColor = .clear
                host.view.isOpaque = false
                host.view.isUserInteractionEnabled = false
                host.view.clipsToBounds = false
                host.safeAreaRegions = []
                refreshControl.addSubview(host.view)
                hostingController = host

                refreshControl.addTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
                refreshControlBoundsObs = refreshControl.observe(\.bounds, options: [.initial, .new]) { [weak self] _, _ in
                    Task { @MainActor [weak self] in
                        self?.updateSkinMetrics()
                    }
                }
            }
            updateSkinMetrics()
        }

        @objc private func handleValueChanged() {
            visualState.isRefreshing = true
            visualState.isVisible = true
            visualState.progress = 1.0
            updateSkinMetrics()
        }

        private func updateSkinMetrics() {
            guard let refreshControl = skinnedRefreshControl,
                  let hostView = hostingController?.view else { return }

            for subview in refreshControl.subviews where subview !== hostView {
                if !subview.isHidden {
                    subview.isHidden = true
                }
                if subview.alpha != 0 {
                    subview.alpha = 0
                }
                if subview.layer.opacity != 0 {
                    subview.layer.opacity = 0
                }
            }

            let orbCanvasSize: CGFloat = 56
            let centerY = max(refreshControl.bounds.midY, orbCanvasSize * 0.5)
            let desiredFrame = CGRect(
                x: refreshControl.bounds.midX - orbCanvasSize * 0.5,
                y: centerY - orbCanvasSize * 0.5,
                width: orbCanvasSize,
                height: orbCanvasSize
            )
            if hostView.frame != desiredFrame {
                hostView.frame = desiredFrame
            }
            refreshControl.bringSubviewToFront(hostView)

            let pullDistance = max(0, max(refreshControl.bounds.height, -refreshControl.frame.origin.y))
            let nextProgress = AntigravityPullToRefreshMetrics.progress(forPullDistance: pullDistance)
            let activeRefreshing = refreshControl.isRefreshing
            let nextVisible = activeRefreshing || pullDistance > 2.0

            if !activeRefreshing && nextProgress >= 1.0 && !hasTriggeredThresholdHaptic {
                hasTriggeredThresholdHaptic = true
                AntigravityHaptics.lightImpact()
            } else if !activeRefreshing && pullDistance <= 4.0 {
                hasTriggeredThresholdHaptic = false
            }

            if visualState.isRefreshing != activeRefreshing {
                visualState.isRefreshing = activeRefreshing
            }
            if visualState.isVisible != nextVisible {
                visualState.isVisible = nextVisible
            }
            if abs(visualState.progress - nextProgress) > 0.005 {
                visualState.progress = nextProgress
            }
        }

        private func findEnclosingScrollView(from view: UIView) -> UIScrollView? {
            var current: UIView? = view.superview
            while let candidate = current {
                if let scrollView = candidate as? UIScrollView {
                    return scrollView
                }
                current = candidate.superview
            }
            return nil
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(isEnabled: isEnabled)
    }

    func makeUIView(context: Context) -> ProbeView {
        let view = ProbeView(frame: .zero)
        view.isHidden = true
        view.isUserInteractionEnabled = false
        let coordinator = context.coordinator
        view.onHierarchyChanged = { [weak view] in
            guard let view else { return }
            coordinator.sync(from: view)
        }
        return view
    }

    func updateUIView(_ uiView: ProbeView, context: Context) {
        context.coordinator.isEnabled = isEnabled
        context.coordinator.sync(from: uiView)
    }

    static func dismantleUIView(_ uiView: ProbeView, coordinator: Coordinator) {
        uiView.onHierarchyChanged = nil
        coordinator.detach()
    }
}
#endif

public extension View {
    /// Applies SwiftUI's native `.refreshable` trigger directly onto a `ScrollView` when `isEnabled`
    /// is true so iOS 18–26 `HostingScrollView` owns the `UIRefreshControl` lifecycle reliably.
    /// Pair with `.antigravityPullToRefreshStyle(isEnabled:)` inside the `ScrollView` content to
    /// skin the native `UIRefreshControl` with `AntigravityPullToRefreshOrbView`.
    @ViewBuilder
    func antigravityRefreshable(
        isEnabled: Bool = true,
        action: @escaping @MainActor () async -> Void
    ) -> some View {
        if isEnabled {
            self.refreshable {
                await action()
            }
        } else {
            self
        }
    }

    /// Skins the enclosing `ScrollView`'s native `.refreshable` `UIRefreshControl` with
    /// `AntigravityPullToRefreshOrbView` (Liquid Glass on iOS 26+, frosted material on iOS 18–25).
    /// Apply inside the `ScrollView`'s content container.
    @ViewBuilder
    func antigravityPullToRefreshStyle(isEnabled: Bool = true) -> some View {
        #if canImport(UIKit) && os(iOS)
        self.background(
            AntigravityScrollViewRefreshSkinBridge(isEnabled: isEnabled)
        )
        #else
        self
        #endif
    }
}
