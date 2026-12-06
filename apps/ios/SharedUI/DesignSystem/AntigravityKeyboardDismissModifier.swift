import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

public extension View {
    /// Dismisses the active software keyboard on a single tap anywhere within this view's bounds
    /// without blocking scrolling, nested buttons, links, text selection, or context menus.
    func antigravityDismissKeyboardOnTap(isEnabled: Bool = true) -> some View {
        #if canImport(UIKit) && os(iOS)
        background(AntigravityKeyboardDismissTapProbe(isEnabled: isEnabled))
        #else
        self
        #endif
    }
}

#if canImport(UIKit) && os(iOS)
private struct AntigravityKeyboardDismissTapProbe: UIViewRepresentable {
    let isEnabled: Bool

    func makeUIView(context: Context) -> AntigravityKeyboardDismissProbeView {
        let view = AntigravityKeyboardDismissProbeView()
        view.isDismissEnabled = isEnabled
        return view
    }

    func updateUIView(_ uiView: AntigravityKeyboardDismissProbeView, context: Context) {
        uiView.isDismissEnabled = isEnabled
        uiView.attachRecognizerIfNeeded()
    }

    static func dismantleUIView(_ uiView: AntigravityKeyboardDismissProbeView, coordinator: ()) {
        uiView.detachRecognizer()
    }
}

@MainActor
private final class AntigravityKeyboardDismissProbeView: UIView {
    var isDismissEnabled: Bool = true

    private weak var attachedHostView: UIView?
    private var tapRecognizer: UITapGestureRecognizer?
    private let recognizerDelegate = TapRecognizerDelegate()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isUserInteractionEnabled = false
        recognizerDelegate.probeView = self
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func willMove(toWindow newWindow: UIWindow?) {
        super.willMove(toWindow: newWindow)
        if newWindow == nil {
            detachRecognizer()
        }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            attachRecognizerIfNeeded()
        } else {
            detachRecognizer()
        }
    }

    func attachRecognizerIfNeeded() {
        guard window != nil else { return }
        guard let hostView = resolveHostView() else { return }
        if attachedHostView === hostView, tapRecognizer != nil {
            return
        }
        detachRecognizer()

        let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap(_:)))
        tap.cancelsTouchesInView = false
        tap.delaysTouchesBegan = false
        tap.delaysTouchesEnded = false
        tap.delegate = recognizerDelegate
        hostView.addGestureRecognizer(tap)

        attachedHostView = hostView
        tapRecognizer = tap
    }

    func detachRecognizer() {
        if let tap = tapRecognizer, let host = attachedHostView {
            host.removeGestureRecognizer(tap)
        }
        tapRecognizer = nil
        attachedHostView = nil
    }

    private func resolveHostView() -> UIView? {
        var responder: UIResponder? = next
        while let current = responder {
            if let viewController = current as? UIViewController {
                return viewController.view
            }
            responder = current.next
        }
        return window
    }

    @objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
        guard recognizer.state == .ended, isDismissEnabled else { return }
        window?.endEditing(true)
    }

    fileprivate static func isInsideEditableTextInput(_ view: UIView?) -> Bool {
        var current = view
        while let node = current {
            if node is UITextField {
                return true
            }
            if let textView = node as? UITextView, textView.isEditable {
                return true
            }
            current = node.superview
        }
        return false
    }

    private final class TapRecognizerDelegate: NSObject, UIGestureRecognizerDelegate {
        weak var probeView: AntigravityKeyboardDismissProbeView?

        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            guard let probeView,
                  probeView.isDismissEnabled,
                  probeView.window != nil,
                  !probeView.isHidden,
                  probeView.alpha > 0.01,
                  !probeView.bounds.isEmpty else {
                return false
            }
            if AntigravityKeyboardDismissProbeView.isInsideEditableTextInput(touch.view) {
                return false
            }
            let location = touch.location(in: probeView)
            return probeView.bounds.contains(location)
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
        ) -> Bool {
            true
        }
    }
}
#endif
