import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Semantic, physics-driven SwiftUI motion tokens calibrated to Apple HIG.
///
/// Separates **Spatial** motion (interruptible springs for position, scale, and layout changes)
/// from **Effect** motion (critically damped / ease curves for opacity and tint without overshoot),
/// and degrades cleanly when Reduce Motion is enabled.
public enum AntigravityMotion {
    // MARK: - Spatial Springs (Position / Layout / Morph)

    /// Opening transition for the left sidebar drawer.
    public static func drawerOpen(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.18)
            : .spring(response: 0.36, dampingFraction: 0.88)
    }

    /// Closing transition when dismissing the drawer by tap or button.
    public static func drawerClose(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.16)
            : .spring(response: 0.30, dampingFraction: 0.92)
    }

    /// Velocity-preserving spring settle when releasing an interactive drawer drag gesture.
    /// `initialVelocity` is normalized relative to remaining travel distance toward the target
    /// progress (positive = moving toward target; compute via `normalizedDrawerSpringVelocity`).
    public static func drawerSettle(
        initialVelocity: CGFloat = 0.0,
        isClosing: Bool = false,
        reduceMotion: Bool = false
    ) -> Animation {
        if reduceMotion {
            return .easeOut(duration: isClosing ? 0.16 : 0.18)
        }
        let clampedVelocity = Double(min(max(initialVelocity, -14.0), 14.0))
        return .interpolatingSpring(
            duration: isClosing ? 0.28 : 0.34,
            bounce: isClosing ? 0.0 : 0.02,
            initialVelocity: clampedVelocity
        )
    }

    /// Converts a raw horizontal gesture velocity (`vx` in pt/s, positive toward open)
    /// into a SwiftUI spring `initialVelocity` normalized toward `targetProgress`.
    public static func normalizedDrawerSpringVelocity(
        horizontalVelocityPtPerSec: CGFloat,
        drawerWidthPt: CGFloat,
        currentProgress: CGFloat,
        targetProgress: CGFloat
    ) -> CGFloat {
        CGFloat(
            SidebarDrawerGestureMath.normalizedSpringVelocity(
                horizontalVelocityPtPerSec: Double(horizontalVelocityPtPerSec),
                drawerWidthPt: Double(drawerWidthPt),
                currentProgress: Double(currentProgress),
                targetProgress: Double(targetProgress)
            )
        )
    }

    /// In-sheet sub-page push/pop (e.g. Model <-> Usage).
    public static func sheetSubpage(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.16)
            : .spring(response: 0.34, dampingFraction: 0.86)
    }

    /// Sliding pill / segmented control indicator & selection toggles.
    public static func selectionPill(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.14)
            : .spring(response: 0.28, dampingFraction: 0.80)
    }

    /// Expanding or collapsing sections, filters, search bars, and inline panels.
    public static func disclosure(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.15)
            : .spring(response: 0.30, dampingFraction: 0.84)
    }

    /// Tactile micro-spring for button press scale / release rebound.
    public static func pressFeedback(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.10)
            : .spring(response: 0.22, dampingFraction: 0.76)
    }

    /// Interactive navigation pop fallback.
    public static func navigationPop(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.18)
            : .spring(response: 0.32, dampingFraction: 0.90)
    }

    // MARK: - Effect Curves (Opacity / Tint / Color — Zero Overshoot)

    /// Dimmed scrim opacity transitions.
    public static func scrimFade(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? 0.14 : 0.22)
    }

    /// Subtle tint / border / copy-state confirmation transitions.
    public static func stateTint(reduceMotion: Bool = false) -> Animation {
        .easeInOut(duration: reduceMotion ? 0.12 : 0.18)
    }

    /// Lightweight crossfade for filtered lists and live status indicators.
    public static func contentCrossfade(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? 0.12 : 0.18)
    }
}

/// Extension-safe tactile haptic helpers for iOS controls (never references `UIApplication.shared`).
@MainActor
public enum AntigravityHaptics {
    public static func selection() {
        #if canImport(UIKit) && os(iOS)
        let generator = UISelectionFeedbackGenerator()
        generator.selectionChanged()
        #endif
    }

    public static func lightImpact() {
        #if canImport(UIKit) && os(iOS)
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.impactOccurred()
        #endif
    }

    public static func softImpact() {
        #if canImport(UIKit) && os(iOS)
        let generator = UIImpactFeedbackGenerator(style: .soft)
        generator.impactOccurred()
        #endif
    }
}
