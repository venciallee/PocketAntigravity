import Foundation

/// Pure Swift physics and gesture math for the interactive Left Sidebar Drawer.
/// Shared by `AntigravityMotion` and `AntigravityShellController` and directly unit-tested
/// in `AntigravityDataTests` without UIKit/SwiftUI dependencies.
public enum SidebarDrawerGestureMath: Sendable {
    /// Computes the clamped `0...1` drawer progress relative to the translation observed
    /// when the pan gesture transitioned to `.began`, avoiding any first-frame threshold jump.
    public static func dragProgress(
        startProgress: Double,
        translationX: Double,
        startTranslationX: Double,
        drawerWidth: Double
    ) -> Double {
        let clampedStart = min(max(startProgress, 0.0), 1.0)
        let safeWidth = max(drawerWidth, 1.0)
        let effectiveDx = translationX - startTranslationX
        return min(max(clampedStart + (effectiveDx / safeWidth), 0.0), 1.0)
    }

    /// Determines whether the drawer should settle open (`true`) or closed (`false`)
    /// after releasing an interactive drag gesture. Uses total translation since touch-down
    /// for quick-flick detection so short, fast swipes remain effortless even after
    /// subtracting the initial gesture-recognition threshold from visual drag progress.
    public static func shouldOpenAfterRelease(
        startProgress: Double,
        currentProgress: Double,
        totalTranslationX: Double,
        velocityX: Double
    ) -> Bool {
        if startProgress < 0.5 {
            return (currentProgress >= 0.28) || (velocityX >= 320.0 && totalTranslationX >= 18.0)
        } else {
            let shouldClose = (currentProgress <= 0.72) || (velocityX <= -320.0 && totalTranslationX <= -18.0)
            return !shouldClose
        }
    }

    /// Converts a raw horizontal gesture velocity (`horizontalVelocityPtPerSec`, positive toward open)
    /// into a SwiftUI `.interpolatingSpring(duration:bounce:initialVelocity:)` velocity normalized
    /// by remaining travel distance (`targetProgress - currentProgress`).
    ///
    /// Positive values always point TOWARD `targetProgress` (both swipe-right-to-open and
    /// swipe-left-to-close); negative values point away from `targetProgress`.
    public static func normalizedSpringVelocity(
        horizontalVelocityPtPerSec: Double,
        drawerWidthPt: Double,
        currentProgress: Double,
        targetProgress: Double,
        maxMagnitude: Double = 14.0
    ) -> Double {
        guard drawerWidthPt > 0.0 else { return 0.0 }
        let remainingDelta = targetProgress - currentProgress
        guard abs(remainingDelta) > 0.01 else { return 0.0 }
        let progressVelocity = horizontalVelocityPtPerSec / drawerWidthPt
        let relativeVelocity = progressVelocity / remainingDelta
        let limit = abs(maxMagnitude)
        return min(max(relativeVelocity, -limit), limit)
    }
}
