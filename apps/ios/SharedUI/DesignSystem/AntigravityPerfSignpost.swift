import Foundation
import os

/// Extension-safe, Swift 6 `OSSignposter` facade for end-to-end performance tracing
/// across startup, voice animations, drawer sliding, navigation, sheets, and streaming.
///
/// Uses unified interval names shared with Android `AntigravityPerfTrace` and Instruments /
/// `XCTOSSignpostMetric` so both Simulator CI and real-device Release traces align 1:1.
public enum AntigravityPerfSignpost {
    public typealias IntervalState = OSSignpostIntervalState

    public static let subsystem = "com.thousandtimes.pocketion.perf"
    public static let category = "E2E"

    public static let signposter = OSSignposter(
        subsystem: subsystem,
        category: category
    )

    public static let appLaunchInit: StaticString = "app.launch.init"
    public static let appLaunchTTFD: StaticString = "app.launch.ttfd"
    public static let voiceMicStart: StaticString = "voice.mic.start"
    public static let voiceMorph: StaticString = "voice.morph.transition"
    public static let drawerDragSession: StaticString = "drawer.drag.session"
    public static let drawerOpen: StaticString = "drawer.open"
    public static let navTransition: StaticString = "nav.transition"
    public static let sheetPresent: StaticString = "sheet.present"
    public static let chatStreamFrame: StaticString = "chat.stream.frame"
    public static let markdownParse: StaticString = "markdown.parse"
    public static let kmpBridgeMap: StaticString = "kmp.bridge.map"

    @inline(__always)
    public static func begin(_ name: StaticString) -> OSSignpostIntervalState {
        let id = signposter.makeSignpostID()
        return signposter.beginInterval(name, id: id)
    }

    @inline(__always)
    public static func end(_ name: StaticString, _ state: OSSignpostIntervalState) {
        signposter.endInterval(name, state)
    }

    @inline(__always)
    public static func event(_ name: StaticString) {
        signposter.emitEvent(name)
    }
}
