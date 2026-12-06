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

    // MARK: - Flat list (single LazyVStack) index-range resolution

    /// Pinned header 0, pinned rows 1...9, spacer 10 | Projects header 11, project header 12, rows 13...20.
    private func flatIndexMap() -> DrawerStickyIndexMap {
        var ids = ["section-pinned"]
        ids += (1...9).map { "pinned-conv-\($0)" }
        ids += ["spacer-before-projects", "section-projects", "proj-header-demo-app"]
        ids += (13...20).map { "proj-conv-demo-app-\($0)" }
        return DrawerStickyIndexMap(
            entryIds: ids,
            sections: [
                DrawerStickySectionRange(kind: .pinned, headerIndex: 0, endIndexInclusive: 10),
                DrawerStickySectionRange(kind: .projects, headerIndex: 11, endIndexInclusive: 20)
            ],
            projects: [
                DrawerStickyProjectRange(projectId: "demo-app", section: .projects, headerIndex: 12, endIndexInclusive: 20)
            ]
        )
    }

    func testFlatListHasNoStickyHeaderAtRestPosition() {
        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: [
                0: DrawerStickyBounds(minY: 140, maxY: 174),
                1: DrawerStickyBounds(minY: 176, maxY: 220),
                2: DrawerStickyBounds(minY: 222, maxY: 266)
            ],
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )

        XCTAssertEqual(snapshot, .none)
    }

    func testFlatListPinsSectionWhoseHeaderScrolledOutOfTheRenderedWindow() {
        var frames: [Int: DrawerStickyBounds] = [4: DrawerStickyBounds(minY: -30, maxY: 14)]
        for index in 5...9 {
            let top = 16 + Double(index - 5) * 46
            frames[index] = DrawerStickyBounds(minY: top, maxY: top + 44)
        }
        frames[10] = DrawerStickyBounds(minY: 244, maxY: 262)
        frames[11] = DrawerStickyBounds(minY: 262, maxY: 304)

        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: frames,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: [:]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1Height, 34)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertNil(snapshot.activeProjectId)
    }

    func testFlatListNextSectionHeaderPushesStickyHeaderOut() {
        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: [
                8: DrawerStickyBounds(minY: -70, maxY: -26),
                9: DrawerStickyBounds(minY: -24, maxY: 2),
                10: DrawerStickyBounds(minY: 2, maxY: 20),
                11: DrawerStickyBounds(minY: 20, maxY: 62),
                12: DrawerStickyBounds(minY: 64, maxY: 102)
            ],
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: [:]
        )

        XCTAssertEqual(snapshot.activeSection, .pinned)
        XCTAssertEqual(snapshot.tier1OffsetY, -14)
    }

    func testFlatListPinsProjectAsSecondTierWhenBothEdgesAreOutsideTheRenderedWindow() {
        var frames: [Int: DrawerStickyBounds] = [:]
        for index in 13...18 {
            let top = -20 + Double(index - 13) * 46
            frames[index] = DrawerStickyBounds(minY: top, maxY: top + 44)
        }

        let snapshot = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: flatIndexMap(),
            framesByIndex: frames,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )

        XCTAssertEqual(snapshot.activeSection, .projects)
        XCTAssertEqual(snapshot.tier1Height, 42)
        XCTAssertEqual(snapshot.tier1OffsetY, 0)
        XCTAssertEqual(snapshot.activeProjectId, "demo-app")
        XCTAssertEqual(snapshot.tier2Height, 38)
        XCTAssertEqual(snapshot.tier2OffsetY, 0)
    }

    // MARK: - Content-space boundary frames + single scroll offset resolution

    func testBoundaryEntryIdsOnlyTracksSectionAndProjectEdges() {
        let indexMap = flatIndexMap()
        let boundaries = indexMap.boundaryEntryIds
        XCTAssertEqual(
            boundaries,
            Set([
                "section-pinned",
                "spacer-before-projects",
                "section-projects",
                "proj-header-demo-app",
                "proj-conv-demo-app-20"
            ])
        )
        // Middle conversation rows do not need per-row geometry observation
        XCTAssertFalse(boundaries.contains("pinned-conv-4"))
        XCTAssertFalse(boundaries.contains("proj-conv-demo-app-15"))
    }

    func testContentFramesResolveZeroWorkAtRestPinnedAndTier2PushOut() {
        let indexMap = flatIndexMap()
        // Static content-space bounds of ONLY the 5 boundary rows
        let contentFrames: [Int: DrawerStickyBounds] = [
            0: DrawerStickyBounds(minY: 140, maxY: 174),   // Pinned header (34pt)
            10: DrawerStickyBounds(minY: 588, maxY: 606),  // Pinned trailing spacer
            11: DrawerStickyBounds(minY: 606, maxY: 648),  // Projects header (42pt)
            12: DrawerStickyBounds(minY: 650, maxY: 688),  // demo-app header (38pt)
            20: DrawerStickyBounds(minY: 1056, maxY: 1100) // demo-app last row
        ]

        // 1. At rest (scrollOffsetY = 0) -> no sticky header
        let atRest = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 0,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(atRest, .none)

        // 2. Scrolled into Pinned (scrollOffsetY = 260) -> Pinned sticks at 0
        let inPinned = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 260,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(inPinned.activeSection, .pinned)
        XCTAssertEqual(inPinned.tier1OffsetY, 0)
        XCTAssertNil(inPinned.activeProjectId)

        // 3. Approaching Projects section (scrollOffsetY = 586 -> Pinned maxY = 20 < 34) -> pushes up by -14pt
        let pushingProjects = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 586,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(pushingProjects.activeSection, .pinned)
        XCTAssertEqual(pushingProjects.tier1OffsetY, -14)

        // 4. Deep inside demo-app (scrollOffsetY = 760) -> Projects (Tier 1) + demo-app (Tier 2) pinned
        let inProject = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 760,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(inProject.activeSection, .projects)
        XCTAssertEqual(inProject.tier1OffsetY, 0)
        XCTAssertEqual(inProject.activeProjectId, "demo-app")
        XCTAssertEqual(inProject.tier2OffsetY, 0)

        // 5. Near end of demo-app (scrollOffsetY = 1040 -> maxY = 60 < 42 + 38 = 80) -> Tier 2 pushes up -20pt
        let pushingTier2 = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFrames,
            scrollOffsetY: 1040,
            sectionHeaderHeights: [.pinned: 34, .projects: 42],
            projectHeaderHeights: ["demo-app": 38]
        )
        XCTAssertEqual(pushingTier2.activeSection, .projects)
        XCTAssertEqual(pushingTier2.tier1OffsetY, 0)
        XCTAssertEqual(pushingTier2.activeProjectId, "demo-app")
        XCTAssertEqual(pushingTier2.tier2OffsetY, -20)
    }
}
