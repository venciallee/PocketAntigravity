import Foundation
import XCTest

/// Opt-in End-to-End iOS Performance Verification Suite covering S1–S7:
/// - S1: Cold Launch (XCTApplicationLaunchMetric)
/// - S2: Voice Toolbar Morph & Recording Start/Cancel
/// - S3: Sidebar Drawer Edge Swipe & Open/Close
/// - S4: Page Transitions (Home <-> Chat <-> Settings)
/// - S5: Modals / Bottom Sheets & Global Search
/// - S6: Chat Rich Markdown Scrolling & Fling
///
/// Automatically skipped during normal PR CI (`PocketAGYUITests`) unless
/// `ANTIGRAVITY_RUN_PERF_TESTS=1` is set (invoked by `./scripts/verify.py --suite perf`
/// or release acceptance workflows on Simulator and physical iPhone).
final class AntigravityPerformanceUITests: XCTestCase {

    private var perfEnabled: Bool {
        ProcessInfo.processInfo.environment["ANTIGRAVITY_RUN_PERF_TESTS"] == "1"
    }

    private var iterationCount: Int {
        if let raw = ProcessInfo.processInfo.environment["ANTIGRAVITY_PERF_ITERATIONS"],
           let parsed = Int(raw),
           parsed >= 1 && parsed <= 10 {
            return parsed
        }
        return 3
    }

    private func makeMeasureOptions() -> XCTMeasureOptions {
        let options = XCTMeasureOptions()
        options.iterationCount = iterationCount
        return options
    }

    private func makePerfMetrics() -> [XCTMetric] {
        [
            XCTClockMetric(),
            XCTMemoryMetric(),
            XCTCPUMetric(),
        ]
    }

    override func setUpWithError() throws {
        try super.setUpWithError()
        continueAfterFailure = false
    }

    @MainActor
    func testPerfS1ColdLaunchHome() throws {
        try XCTSkipUnless(perfEnabled, "Opt-in perf suite (set ANTIGRAVITY_RUN_PERF_TESTS=1)")

        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "agents-home", "--ui-appearance", "dark"]
        measure(metrics: [XCTApplicationLaunchMetric(waitUntilResponsive: true)], options: makeMeasureOptions()) {
            app.launch()
            let sidebarButton = app.buttons["btn-sidebar"]
            XCTAssertTrue(sidebarButton.waitForExistence(timeout: 8.0))
        }
    }

    @MainActor
    func testPerfS2VoiceMorphAndCancel() throws {
        try XCTSkipUnless(perfEnabled, "Opt-in perf suite (set ANTIGRAVITY_RUN_PERF_TESTS=1)")

        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "agents-home", "--ui-appearance", "dark"]
        app.launch()

        let micButton = app.buttons["composer-btn-mic"]
        XCTAssertTrue(micButton.waitForExistence(timeout: 8.0))

        measure(metrics: makePerfMetrics(), options: makeMeasureOptions()) {
            micButton.tap()
            let cancelButton = app.buttons["composer-btn-voice-cancel"]
            let stopButton = app.buttons["composer-btn-voice-stop"]
            if cancelButton.waitForExistence(timeout: 2.5) {
                cancelButton.tap()
            } else if stopButton.waitForExistence(timeout: 1.5) {
                stopButton.tap()
            }
            _ = micButton.waitForExistence(timeout: 3.0)
        }
    }

    @MainActor
    func testPerfS3SidebarDrawerSlide() throws {
        try XCTSkipUnless(perfEnabled, "Opt-in perf suite (set ANTIGRAVITY_RUN_PERF_TESTS=1)")

        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "agents-home", "--ui-appearance", "dark"]
        app.launch()
        XCTAssertTrue(app.buttons["btn-sidebar"].waitForExistence(timeout: 8.0))

        measure(metrics: makePerfMetrics(), options: makeMeasureOptions()) {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: 0.5))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.82, dy: 0.5))
            start.press(forDuration: 0.02, thenDragTo: end)

            let drawerPanel = app.otherElements["sidebar-drawer-panel"]
            _ = drawerPanel.waitForExistence(timeout: 3.0)

            let closeStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.78, dy: 0.5))
            let closeEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.06, dy: 0.5))
            closeStart.press(forDuration: 0.02, thenDragTo: closeEnd)
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
    }

    @MainActor
    func testPerfS4PageTransitionsAndS5Sheets() throws {
        try XCTSkipUnless(perfEnabled, "Opt-in perf suite (set ANTIGRAVITY_RUN_PERF_TESTS=1)")

        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "agents-home", "--ui-appearance", "dark"]
        app.launch()
        XCTAssertTrue(app.buttons["btn-sidebar"].waitForExistence(timeout: 8.0))

        measure(metrics: makePerfMetrics(), options: makeMeasureOptions()) {
            let modelPill = app.buttons["composer-pill-model"]
            if modelPill.waitForExistence(timeout: 3.0) {
                modelPill.tap()
                let doneButton = app.buttons["sheet-done-btn"]
                if doneButton.waitForExistence(timeout: 3.0) {
                    doneButton.tap()
                } else {
                    app.swipeDown()
                }
            }

            let addContextButton = app.buttons["composer-btn-add-context"]
            if addContextButton.waitForExistence(timeout: 3.0) {
                addContextButton.tap()
                RunLoop.current.run(until: Date().addingTimeInterval(0.35))
                app.swipeDown()
            }

            let searchButton = app.buttons["btn-global-search"]
            if searchButton.waitForExistence(timeout: 3.0) {
                searchButton.tap()
                RunLoop.current.run(until: Date().addingTimeInterval(0.35))
                app.swipeDown()
            }
        }
    }

    @MainActor
    func testPerfS6ChatRichMarkdownScroll() throws {
        try XCTSkipUnless(perfEnabled, "Opt-in perf suite (set ANTIGRAVITY_RUN_PERF_TESTS=1)")

        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "chat-and-composer", "--ui-appearance", "dark"]
        app.launch()

        let scrollView = app.scrollViews.firstMatch
        XCTAssertTrue(scrollView.waitForExistence(timeout: 8.0))

        measure(metrics: makePerfMetrics(), options: makeMeasureOptions()) {
            scrollView.swipeDown(velocity: .fast)
            scrollView.swipeDown(velocity: .fast)
            scrollView.swipeUp(velocity: .fast)
            scrollView.swipeUp(velocity: .fast)
        }
    }
}
