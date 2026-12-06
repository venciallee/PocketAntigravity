import XCTest
@testable import AntigravityData

final class SidebarDrawerGestureMathTests: XCTestCase {
    func testDragProgressSubtractsInitialThresholdWithoutFirstFrameJump() {
        // When UIKit pan transitions to `.began`, translationX is already around -14pt.
        // Subtracting startTranslationX ensures the drawer starts smoothly at 1.0 with zero jump.
        let beganProgress = SidebarDrawerGestureMath.dragProgress(
            startProgress: 1.0,
            translationX: -14.0,
            startTranslationX: -14.0,
            drawerWidth: 334.0
        )
        XCTAssertEqual(beganProgress, 1.0, accuracy: 0.0001)

        // Subsequent leftward drag tracks 1:1 from startTranslationX.
        let midProgress = SidebarDrawerGestureMath.dragProgress(
            startProgress: 1.0,
            translationX: -181.0,
            startTranslationX: -14.0,
            drawerWidth: 334.0
        )
        XCTAssertEqual(midProgress, 0.5, accuracy: 0.0001)

        // Clamps safely to [0, 1].
        XCTAssertEqual(
            SidebarDrawerGestureMath.dragProgress(
                startProgress: 1.0,
                translationX: -600.0,
                startTranslationX: -14.0,
                drawerWidth: 334.0
            ),
            0.0,
            accuracy: 0.0001
        )
        XCTAssertEqual(
            SidebarDrawerGestureMath.dragProgress(
                startProgress: 0.0,
                translationX: 500.0,
                startTranslationX: 12.0,
                drawerWidth: 334.0
            ),
            1.0,
            accuracy: 0.0001
        )
    }

    func testShouldOpenAfterReleaseHonorsQuickLeftFlickAndSlowRebound() {
        // Fast left flick with small effective progress still closes cleanly.
        XCTAssertFalse(
            SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: 1.0,
                currentProgress: 0.94,
                totalTranslationX: -28.0,
                velocityX: -680.0
            )
        )

        // Small slow leftward nudge rebounds open.
        XCTAssertTrue(
            SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: 1.0,
                currentProgress: 0.85,
                totalTranslationX: -50.0,
                velocityX: -120.0
            )
        )

        // Dragging past 28% closed (progress <= 0.72) closes even at zero velocity.
        XCTAssertFalse(
            SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: 1.0,
                currentProgress: 0.70,
                totalTranslationX: -100.0,
                velocityX: 0.0
            )
        )

        // Fast right flick from closed opens cleanly.
        XCTAssertTrue(
            SidebarDrawerGestureMath.shouldOpenAfterRelease(
                startProgress: 0.0,
                currentProgress: 0.08,
                totalTranslationX: 30.0,
                velocityX: 600.0
            )
        )
    }

    func testNormalizedSpringVelocityPointsTowardTargetForBothCloseAndOpen() {
        // Left swipe closing: vx < 0, remainingDelta = 0.0 - 0.7 = -0.7 -> POSITIVE toward target!
        let closeVelocity = SidebarDrawerGestureMath.normalizedSpringVelocity(
            horizontalVelocityPtPerSec: -1002.0,
            drawerWidthPt: 334.0,
            currentProgress: 0.7,
            targetProgress: 0.0
        )
        XCTAssertGreaterThan(closeVelocity, 0.0)
        XCTAssertEqual(closeVelocity, 3.0 / 0.7, accuracy: 0.01)

        // Right swipe opening: vx > 0, remainingDelta = 1.0 - 0.3 = +0.7 -> POSITIVE toward target!
        let openVelocity = SidebarDrawerGestureMath.normalizedSpringVelocity(
            horizontalVelocityPtPerSec: 1002.0,
            drawerWidthPt: 334.0,
            currentProgress: 0.3,
            targetProgress: 1.0
        )
        XCTAssertGreaterThan(openVelocity, 0.0)
        XCTAssertEqual(openVelocity, 3.0 / 0.7, accuracy: 0.01)

        // Opposing velocity (rebounding back open while still moving slightly left) -> NEGATIVE.
        let opposingVelocity = SidebarDrawerGestureMath.normalizedSpringVelocity(
            horizontalVelocityPtPerSec: -167.0,
            drawerWidthPt: 334.0,
            currentProgress: 0.8,
            targetProgress: 1.0
        )
        XCTAssertLessThan(opposingVelocity, 0.0)
        XCTAssertEqual(opposingVelocity, -2.5, accuracy: 0.01)

        // Extreme flick velocity is clamped safely to maxMagnitude.
        let clampedVelocity = SidebarDrawerGestureMath.normalizedSpringVelocity(
            horizontalVelocityPtPerSec: -9000.0,
            drawerWidthPt: 334.0,
            currentProgress: 0.95,
            targetProgress: 0.0,
            maxMagnitude: 14.0
        )
        XCTAssertEqual(clampedVelocity, 14.0, accuracy: 0.0001)

        // Near-zero remaining distance or invalid width returns 0 safely.
        XCTAssertEqual(
            SidebarDrawerGestureMath.normalizedSpringVelocity(
                horizontalVelocityPtPerSec: -1200.0,
                drawerWidthPt: 334.0,
                currentProgress: 0.005,
                targetProgress: 0.0
            ),
            0.0,
            accuracy: 0.0001
        )
        XCTAssertEqual(
            SidebarDrawerGestureMath.normalizedSpringVelocity(
                horizontalVelocityPtPerSec: -1200.0,
                drawerWidthPt: 0.0,
                currentProgress: 0.5,
                targetProgress: 0.0
            ),
            0.0,
            accuracy: 0.0001
        )
    }
}
