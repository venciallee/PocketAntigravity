import SwiftUI
#if canImport(UIKit)
import UIKit

/// Dedicated `UIGestureRecognizerDelegate` that preserves native iOS interactive swipe-back
/// (`interactivePopGestureRecognizer` from the leading edge and iOS 26+
/// `interactiveContentPopGestureRecognizer` across the content area) when SwiftUI hides the
/// system navigation bar in favor of custom floating back chrome, while safely disabling
/// swipe-back at stack root, behind active modal presentations, or inside interactive horizontal
/// controls and scrolled horizontal scroll views.
@MainActor
final class InteractivePopGestureHandler: NSObject, UIGestureRecognizerDelegate {
    private static let leadingEdgeBandPt: CGFloat = 36.0

    private weak var navigationController: UINavigationController?
    private weak var observedInteractivePopGesture: UIGestureRecognizer?
    private weak var observedContentPopGesture: UIGestureRecognizer?
    private var gestureStartStackCount: Int = 0
    private var gestureStartedInLeadingEdge: Bool = false
    private var gestureMaxAbsDy: CGFloat = 0.0
    private var nativeInteractivePopObservedInCurrentGesture: Bool = false

    private lazy var swipePopFallbackRecognizer: UIPanGestureRecognizer = {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(handleSwipePopFallback(_:)))
        pan.maximumNumberOfTouches = 1
        pan.cancelsTouchesInView = false
        pan.delegate = self
        return pan
    }()

    var allowsInteractivePop: Bool = false
    var onPopFallback: (@MainActor () -> Void)?

    override init() {
        super.init()
    }

    private func contentPopGesture(for navController: UINavigationController) -> UIGestureRecognizer? {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            return navController.interactiveContentPopGestureRecognizer
        }
        #endif
        return nil
    }

    func attach(to navController: UINavigationController) {
        if self.navigationController !== navController {
            if let previousView = swipePopFallbackRecognizer.view {
                previousView.removeGestureRecognizer(swipePopFallbackRecognizer)
            }
            observedInteractivePopGesture?.removeTarget(self, action: #selector(handleInteractivePopGesture(_:)))
            observedInteractivePopGesture = nil
            observedContentPopGesture?.removeTarget(self, action: #selector(handleInteractivePopGesture(_:)))
            observedContentPopGesture = nil
            self.navigationController = navController
            navController.view.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        }
        if swipePopFallbackRecognizer.view !== navController.view {
            navController.view.addGestureRecognizer(swipePopFallbackRecognizer)
        }
        if let popGesture = navController.interactivePopGestureRecognizer {
            configureNativePopGesture(popGesture)
            if observedInteractivePopGesture !== popGesture {
                observedInteractivePopGesture?.removeTarget(self, action: #selector(handleInteractivePopGesture(_:)))
                popGesture.addTarget(self, action: #selector(handleInteractivePopGesture(_:)))
                observedInteractivePopGesture = popGesture
            }
        }
        if let contentPop = contentPopGesture(for: navController) {
            configureNativePopGesture(contentPop)
            if observedContentPopGesture !== contentPop {
                observedContentPopGesture?.removeTarget(self, action: #selector(handleInteractivePopGesture(_:)))
                contentPop.addTarget(self, action: #selector(handleInteractivePopGesture(_:)))
                observedContentPopGesture = contentPop
            }
        }
    }

    @objc
    private func handleInteractivePopGesture(_ gesture: UIGestureRecognizer) {
        guard let nav = navigationController else { return }

        switch gesture.state {
        case .began:
            _ = nav.view.endEditing(true)
            dismissActiveKeyboard(in: nav.view.window)
            if let coordinator = nav.transitionCoordinator {
                coordinator.notifyWhenInteractionChanges { [weak nav] context in
                    guard !context.isCancelled, let nav else { return }
                    _ = nav.view.endEditing(true)
                    dismissActiveKeyboard(in: nav.view.window)
                }
                coordinator.animate(alongsideTransition: nil) { [weak nav] context in
                    guard !context.isCancelled, let nav else { return }
                    _ = nav.view.endEditing(true)
                    dismissActiveKeyboard(in: nav.view.window)
                }
            }

        case .ended:
            if nav.transitionCoordinator == nil {
                _ = nav.view.endEditing(true)
                dismissActiveKeyboard(in: nav.view.window)
            }

        default:
            break
        }
    }

    private func configureNativePopGesture(_ gesture: UIGestureRecognizer) {
        if gesture.delegate !== self {
            gesture.delegate = self
        }
        if !gesture.isEnabled {
            gesture.isEnabled = true
        }
        if gesture.requiresExclusiveTouchType {
            gesture.requiresExclusiveTouchType = false
        }
    }

    private func resetFallbackGestureState() {
        gestureStartStackCount = 0
        gestureStartedInLeadingEdge = false
        gestureMaxAbsDy = 0.0
        nativeInteractivePopObservedInCurrentGesture = false
    }

    @objc
    private func handleSwipePopFallback(_ pan: UIPanGestureRecognizer) {
        guard allowsInteractivePop, let nav = navigationController else { return }

        switch pan.state {
        case .began:
            let viewBounds = nav.view.bounds
            let location = pan.location(in: nav.view)
            let translation = pan.translation(in: nav.view)
            let isRTL = nav.view.effectiveUserInterfaceLayoutDirection == .rightToLeft
            let startX = location.x - translation.x
            let leadingStartX = isRTL ? (viewBounds.width - startX) : startX
            gestureStartStackCount = nav.viewControllers.count
            gestureStartedInLeadingEdge = leadingStartX <= Self.leadingEdgeBandPt
            gestureMaxAbsDy = abs(translation.y)
            nativeInteractivePopObservedInCurrentGesture = (nav.transitionCoordinator != nil)
            if !nativeInteractivePopObservedInCurrentGesture && nav.viewControllers.count > 1 && gestureStartedInLeadingEdge {
                _ = nav.view.endEditing(true)
                dismissActiveKeyboard(in: nav.view.window)
            }
            return

        case .changed:
            let translation = pan.translation(in: nav.view)
            gestureMaxAbsDy = max(gestureMaxAbsDy, abs(translation.y))
            if nav.transitionCoordinator != nil || nav.viewControllers.count != gestureStartStackCount {
                nativeInteractivePopObservedInCurrentGesture = true
            }
            return

        case .ended:
            let startedInEdge = gestureStartedInLeadingEdge
            let maxAbsDy = gestureMaxAbsDy
            let startStackCount = gestureStartStackCount
            let observedNative = nativeInteractivePopObservedInCurrentGesture
            defer {
                resetFallbackGestureState()
            }
            guard !observedNative,
                  nav.transitionCoordinator == nil,
                  nav.presentedViewController == nil,
                  !hasActiveModalPresentation(in: nav.view),
                  nav.viewControllers.count > 1,
                  nav.viewControllers.count == startStackCount else {
                return
            }

            let translation = pan.translation(in: nav.view)
            let velocity = pan.velocity(in: nav.view)
            let isRTL = nav.view.effectiveUserInterfaceLayoutDirection == .rightToLeft
            let dx = isRTL ? -translation.x : translation.x
            let vx = isRTL ? -velocity.x : velocity.x
            let dy = abs(translation.y)

            let passedThreshold: Bool
            if startedInEdge {
                passedThreshold = ((dx >= 60.0) || (dx >= 28.0 && vx >= 280.0)) && (dx > dy * 1.15)
            } else {
                passedThreshold = ((dx >= 72.0) || (dx >= 40.0 && vx >= 360.0))
                    && (dx > dy * 1.35)
                    && (maxAbsDy < max(dx * 0.75, 44.0))
            }
            guard passedThreshold else { return }

            _ = nav.view.endEditing(true)
            dismissActiveKeyboard(in: nav.view.window)
            if let onPopFallback {
                onPopFallback()
            } else {
                _ = nav.popViewController(animated: true)
            }

        default:
            resetFallbackGestureState()
        }
    }

    func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        guard allowsInteractivePop else { return false }
        guard let nav = navigationController else { return false }
        guard nav.viewControllers.count > 1 else { return false }
        guard nav.presentedViewController == nil else { return false }
        guard nav.transitionCoordinator == nil else { return false }
        guard !hasActiveModalPresentation(in: nav.view) else { return false }

        let isFallback = (gestureRecognizer === swipePopFallbackRecognizer)
        let isContentPop = (contentPopGesture(for: nav) === gestureRecognizer)

        if isFallback || isContentPop {
            let viewBounds = nav.view.bounds
            guard viewBounds.width > 0 else { return false }
            let isRTL = nav.view.effectiveUserInterfaceLayoutDirection == .rightToLeft

            if let pan = gestureRecognizer as? UIPanGestureRecognizer {
                let location = pan.location(in: nav.view)
                let translation = pan.translation(in: nav.view)
                let velocity = pan.velocity(in: nav.view)
                let startPoint = CGPoint(x: location.x - translation.x, y: location.y - translation.y)
                let leadingStartX = isRTL ? (viewBounds.width - startPoint.x) : startPoint.x
                let startedInEdge = leadingStartX <= Self.leadingEdgeBandPt

                let dx = isRTL ? -translation.x : translation.x
                let vx = isRTL ? -velocity.x : velocity.x
                let dy = abs(translation.y)
                let vy = abs(velocity.y)

                if startedInEdge {
                    if dx < -4.0 || vx < -20.0 {
                        return false
                    }
                    if vy > max(abs(vx) * 1.25, 45.0) {
                        return false
                    }
                } else {
                    guard dx > 2.0 || vx > 25.0 else { return false }
                    if dx < -2.0 || vx < -15.0 { return false }
                    if vy > max(abs(vx) * 0.85, 35.0) { return false }
                    if dy > max(abs(dx) * 0.85, 12.0) { return false }
                    if touchesInteractiveHorizontalControlOrText(in: nav.view, at: startPoint) {
                        return false
                    }
                    if touchesScrollableHorizontalScrollView(in: nav.view, at: startPoint, isRTL: isRTL) {
                        return false
                    }
                }
            } else if isContentPop {
                let startPoint = gestureRecognizer.location(in: nav.view)
                let leadingStartX = isRTL ? (viewBounds.width - startPoint.x) : startPoint.x
                if leadingStartX > Self.leadingEdgeBandPt {
                    if touchesInteractiveHorizontalControlOrText(in: nav.view, at: startPoint) {
                        return false
                    }
                    if touchesScrollableHorizontalScrollView(in: nav.view, at: startPoint, isRTL: isRTL) {
                        return false
                    }
                }
            } else {
                return false
            }

            return true
        }

        // Native leading-edge `interactivePopGestureRecognizer`
        if let pan = gestureRecognizer as? UIPanGestureRecognizer {
            let velocity = pan.velocity(in: nav.view)
            let isRTL = nav.view.effectiveUserInterfaceLayoutDirection == .rightToLeft
            let horizontalVelocity = isRTL ? -velocity.x : velocity.x
            if horizontalVelocity < -10.0 {
                return false
            }
            if abs(velocity.y) > abs(velocity.x) * 1.5 && abs(velocity.y) > 40 {
                return false
            }
        }

        return true
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard allowsInteractivePop else { return false }
        if gestureRecognizer === swipePopFallbackRecognizer || otherGestureRecognizer === swipePopFallbackRecognizer {
            return true
        }
        return false
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldBeRequiredToFailBy otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard allowsInteractivePop else { return false }
        guard let nav = navigationController else { return false }
        guard nav.viewControllers.count > 1 else { return false }
        guard nav.presentedViewController == nil else { return false }
        guard !hasActiveModalPresentation(in: nav.view) else { return false }

        if gestureRecognizer === swipePopFallbackRecognizer || otherGestureRecognizer === swipePopFallbackRecognizer {
            return false
        }

        let edgePop = nav.interactivePopGestureRecognizer
        let contentPop = contentPopGesture(for: nav)

        if gestureRecognizer === edgePop {
            if otherGestureRecognizer === edgePop {
                return false
            }
            if otherGestureRecognizer === contentPop {
                return true
            }
            return otherGestureRecognizer is UIPanGestureRecognizer
        }

        if gestureRecognizer === contentPop {
            if otherGestureRecognizer === edgePop || otherGestureRecognizer === contentPop {
                return false
            }
            guard let otherPan = otherGestureRecognizer as? UIPanGestureRecognizer,
                  let scrollView = otherPan.view as? UIScrollView else {
                return false
            }
            let viewBounds = nav.view.bounds
            let isRTL = nav.view.effectiveUserInterfaceLayoutDirection == .rightToLeft
            if let contentPop, contentPop.numberOfTouches > 0, viewBounds.width > 0 {
                let startPoint = contentPop.location(in: nav.view)
                if touchesInteractiveHorizontalControlOrText(in: nav.view, at: startPoint) {
                    return false
                }
            }
            let canScrollHorizontally = scrollView.contentSize.width > scrollView.bounds.width + 1.0
            if canScrollHorizontally {
                let atLeadingEdge = isRTL
                    ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                    : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
                if !atLeadingEdge {
                    return false
                }
            }
            return true
        }

        return false
    }

    private func hasActiveModalPresentation(in view: UIView) -> Bool {
        guard let rootVC = view.window?.rootViewController else { return false }
        return hasPresentedViewController(in: rootVC)
    }

    private func hasPresentedViewController(in vc: UIViewController) -> Bool {
        if vc.presentedViewController != nil {
            return true
        }
        for child in vc.children {
            if hasPresentedViewController(in: child) {
                return true
            }
        }
        return false
    }

    private func touchesInteractiveHorizontalControlOrText(in containerView: UIView, at point: CGPoint) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if view is UISlider || view is UISwitch || view is UITextField || view is UITextView {
                return true
            }
            current = view.superview
        }
        return false
    }

    private func touchesScrollableHorizontalScrollView(
        in containerView: UIView,
        at point: CGPoint,
        isRTL: Bool
    ) -> Bool {
        var current = containerView.hitTest(point, with: nil)
        while let view = current, view !== containerView {
            if let scrollView = view as? UIScrollView,
               scrollView.isScrollEnabled,
               scrollView.contentSize.width > scrollView.bounds.width + 1.0 {
                let atLeadingEdge = isRTL
                    ? (scrollView.contentOffset.x >= (scrollView.contentSize.width - scrollView.bounds.width + scrollView.adjustedContentInset.right - 1.0))
                    : (scrollView.contentOffset.x <= (-scrollView.adjustedContentInset.left + 1.0))
                if !atLeadingEdge {
                    return true
                }
            }
            current = view.superview
        }
        return false
    }
}

struct InteractivePopGestureEnabler: UIViewControllerRepresentable {
    let handler: InteractivePopGestureHandler
    let stackDepth: Int
    let allowsInteractivePop: Bool
    let onPopFallback: @MainActor () -> Void

    func makeUIViewController(context: Context) -> InteractivePopGestureAnchorViewController {
        handler.allowsInteractivePop = allowsInteractivePop
        handler.onPopFallback = onPopFallback
        return InteractivePopGestureAnchorViewController(handler: handler)
    }

    func updateUIViewController(_ uiViewController: InteractivePopGestureAnchorViewController, context: Context) {
        handler.allowsInteractivePop = allowsInteractivePop
        handler.onPopFallback = onPopFallback
        uiViewController.handler = handler
        uiViewController.configureNavigationController()
    }
}

@MainActor
final class InteractivePopGestureAnchorViewController: UIViewController {
    var handler: InteractivePopGestureHandler

    init(handler: InteractivePopGestureHandler) {
        self.handler = handler
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func loadView() {
        let anchorView = UIView(frame: .zero)
        anchorView.backgroundColor = .clear
        anchorView.isUserInteractionEnabled = false
        anchorView.isAccessibilityElement = false
        anchorView.accessibilityElementsHidden = true
        self.view = anchorView
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        configureNavigationController()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        configureNavigationController()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        configureNavigationController()
        Task { @MainActor [weak self] in
            self?.configureNavigationController()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        guard isMovingFromParent || (parent?.isMovingFromParent ?? false) else { return }
        dismissActiveKeyboard(in: view.window)
        if let coordinator = resolveNavigationController()?.transitionCoordinator {
            coordinator.notifyWhenInteractionChanges { [weak self] context in
                guard !context.isCancelled, let self else { return }
                dismissActiveKeyboard(in: self.view.window)
            }
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        configureNavigationController()
    }

    func configureNavigationController() {
        guard let navController = resolveNavigationController() else { return }
        handler.attach(to: navController)
    }

    private func resolveNavigationController() -> UINavigationController? {
        if let nav = self.navigationController {
            return nav
        }
        var currentParent = self.parent
        while let parentVC = currentParent {
            if let nav = parentVC as? UINavigationController {
                return nav
            }
            if let nav = parentVC.navigationController {
                return nav
            }
            currentParent = parentVC.parent
        }
        var responder: UIResponder? = self.view
        while let current = responder {
            if let nav = current as? UINavigationController {
                return nav
            }
            responder = current.next
        }
        return nil
    }
}

extension View {
    func antigravityInteractivePopGesture(
        handler: InteractivePopGestureHandler,
        stackDepth: Int,
        allowsInteractivePop: Bool,
        onPopFallback: @escaping @MainActor () -> Void
    ) -> some View {
        background {
            InteractivePopGestureEnabler(
                handler: handler,
                stackDepth: stackDepth,
                allowsInteractivePop: allowsInteractivePop,
                onPopFallback: onPopFallback
            )
            .frame(width: 0, height: 0)
        }
    }
}
#endif
