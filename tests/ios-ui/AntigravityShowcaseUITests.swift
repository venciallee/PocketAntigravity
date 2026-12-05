import XCTest

/// Opt-in UI test used exclusively by `ios-simulator-runner.py --mode full` to capture
/// the real iOS System Dynamic Island (Compact & Expanded) on SpringBoard Home Screen.
final class AntigravityShowcaseUITests: XCTestCase {
    @MainActor
    func testShowcaseSystemDynamicIsland() throws {
        let env = ProcessInfo.processInfo.environment
        try XCTSkipUnless(
            env["ANTIGRAVITY_CAPTURE_LIVE_DI"] == "1",
            "Opt-in real Dynamic Island showcase capture only"
        )

        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE13B_LIVE_ACTIVITY_LIVE", "--ui-appearance", "dark"]
        app.launch()
        RunLoop.current.run(until: Date().addingTimeInterval(2.5))

        // Transition to real iOS Home Screen so ActivityKit surfaces the Compact Dynamic Island pill.
        XCUIDevice.shared.press(.home)
        RunLoop.current.run(until: Date().addingTimeInterval(1.8))

        let outDir = env["ANTIGRAVITY_DI_OUT_DIR"]
        let compactShot = XCUIScreen.main.screenshot()
        let compactAttachment = XCTAttachment(screenshot: compactShot)
        compactAttachment.name = "UE13B_DYNAMIC_ISLAND_COMPACT"
        compactAttachment.lifetime = .keepAlways
        add(compactAttachment)
        if let outDir, !outDir.isEmpty {
            let url = URL(fileURLWithPath: outDir).appendingPathComponent("UE13B_DYNAMIC_ISLAND_COMPACT.png")
            try? compactShot.pngRepresentation.write(to: url, options: .atomic)
        }

        // Press-and-hold the real top Dynamic Island capsule on SpringBoard to expand it.
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.032)).press(forDuration: 0.9)
        RunLoop.current.run(until: Date().addingTimeInterval(1.4))

        let expandedShot = XCUIScreen.main.screenshot()
        let expandedAttachment = XCTAttachment(screenshot: expandedShot)
        expandedAttachment.name = "UE13C_DYNAMIC_ISLAND_EXPANDED"
        expandedAttachment.lifetime = .keepAlways
        add(expandedAttachment)
        if let outDir, !outDir.isEmpty {
            let url = URL(fileURLWithPath: outDir).appendingPathComponent("UE13C_DYNAMIC_ISLAND_EXPANDED.png")
            try? expandedShot.pngRepresentation.write(to: url, options: .atomic)
        }

        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65)).tap()
    }
}
