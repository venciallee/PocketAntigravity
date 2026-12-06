import XCTest
@testable import AntigravityData

final class DrawerStickyHeaderResolverTests: XCTestCase {
    func testNoStickyHeadersAtInitialRestPosition() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects, .recents],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: 140, maxY: 460),
                .projects: DrawerStickyBounds(minY: 472, maxY: 1400),
                .recents: DrawerStickyBounds(minY: 1412, maxY: 1800)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 514, maxY: 960),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot, .none)
        XCTAssertFalse(snapshot.isVisible)
    }

    func testPinnedSectionSticksAloneWhileScrollingPinnedConversations() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -120, maxY: 360),
                .projects: DrawerStickyBounds(minY: 372, maxY: 1200)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "pinned-lib",
                    section: .pinned,
                    bounds: DrawerStickyBounds(minY: 180, maxY: 360),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1Height, 30)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertNil(snapshot.activeProjectId)
    }

    func testPinnedSectionAndPinnedProjectStickTogetherAsTwoTiers() {
        let snapshot = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -340, maxY: 280),
                .projects: DrawerStickyBounds(minY: 292, maxY: 1200)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "pinned-lib",
                    section: .pinned,
                    bounds: DrawerStickyBounds(minY: -20, maxY: 280),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertEqual(snapshot.activeProjectId, "pinned-lib")
        XCTAssertEqual(snapshot.tier2Height, 42)
        XCTAssertEqual(snapshot.tier2OffsetY, 0)
    }

    func testProjectsAndActiveProjectStickAndPushOutSmoothlyOnTransition() {
        // Deep inside demo-app -> both Projects (Tier 1) and demo-app (Tier 2) are pinned cleanly.
        let insideFirst = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.pinned, .projects, .recents],
            sectionBounds: [
                .pinned: DrawerStickyBounds(minY: -900, maxY: -400),
                .projects: DrawerStickyBounds(minY: -220, maxY: 1100),
                .recents: DrawerStickyBounds(minY: 1112, maxY: 1500)
            ],
            sectionHeaderHeights: [.pinned: 30, .projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: -178, maxY: 420),
                    headerHeight: 42,
                    isStickyEligible: true
                ),
                DrawerStickyProjectMetrics(
                    id: "sample-svc",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 422, maxY: 1100),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )
        XCTAssertEqual(insideFirst.activeSection, .projects)
        XCTAssertEqual(insideFirst.tier1OffsetY, 0)
        XCTAssertEqual(insideFirst.activeProjectId, "demo-app")
        XCTAssertEqual(insideFirst.tier2OffsetY, 0)

        // Near bottom of demo-app (maxY = 64 < 42 + 42 = 84) -> Tier 2 pushes up by -20pt while Tier 1 stays pinned.
        let pushingOut = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -576, maxY: 744),
                .recents: DrawerStickyBounds(minY: 756, maxY: 1150)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "demo-app",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: -534, maxY: 64),
                    headerHeight: 42,
                    isStickyEligible: true
                ),
                DrawerStickyProjectMetrics(
                    id: "sample-svc",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 66, maxY: 744),
                    headerHeight: 42,
                    isStickyEligible: true
                )
            ]
        )
        XCTAssertEqual(pushingOut.activeSection, .projects)
        XCTAssertEqual(pushingOut.tier1OffsetY, 0)
        XCTAssertEqual(pushingOut.activeProjectId, "demo-app")
        XCTAssertEqual(pushingOut.tier2OffsetY, -20)

        // Collapsed project is skipped for Tier 2 while Projects remains sticky at Tier 1.
        let collapsedSkipped = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects],
            sectionBounds: [.projects: DrawerStickyBounds(minY: -120, maxY: 400)],
            sectionHeaderHeights: [.projects: 42],
            projects: [
                DrawerStickyProjectMetrics(
                    id: "collapsed-repo",
                    section: .projects,
                    bounds: DrawerStickyBounds(minY: 10, maxY: 52),
                    headerHeight: 42,
                    isStickyEligible: false
                )
            ]
        )
        XCTAssertEqual(collapsedSkipped.activeSection, .projects)
        XCTAssertNil(collapsedSkipped.activeProjectId)
    }

    func testRecentsPushesOutProjectsAndSticksAtTier1() {
        let projectsEnding = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -980, maxY: 20),
                .recents: DrawerStickyBounds(minY: 28, maxY: 420)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: []
        )
        XCTAssertEqual(projectsEnding.activeSection, .projects)
        XCTAssertEqual(projectsEnding.tier1OffsetY, -22)

        let insideRecents = DrawerStickyHeaderResolver.resolve(
            sectionOrder: [.projects, .recents],
            sectionBounds: [
                .projects: DrawerStickyBounds(minY: -1120, maxY: -120),
                .recents: DrawerStickyBounds(minY: -112, maxY: 280)
            ],
            sectionHeaderHeights: [.projects: 42, .recents: 42],
            projects: []
        )
        XCTAssertEqual(insideRecents.activeSection, .recents)
        XCTAssertEqual(insideRecents.tier1OffsetY, 0)
        XCTAssertNil(insideRecents.activeProjectId)
    }
}
