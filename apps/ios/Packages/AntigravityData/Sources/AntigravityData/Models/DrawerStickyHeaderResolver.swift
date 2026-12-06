import Foundation

/// Top-level collapsible/sticky sections rendered inside the sidebar drawer.
public enum DrawerStickySectionKind: String, Sendable, Hashable, CaseIterable {
    case pinned
    case projects
    case recents
}

/// Vertical bounds of a drawer section or project container in scroll-viewport coordinates.
public struct DrawerStickyBounds: Sendable, Equatable {
    public let minY: Double
    public let maxY: Double

    public init(minY: Double, maxY: Double) {
        self.minY = minY
        self.maxY = maxY
    }
}

/// Layout metrics for a project group inside either the `Pinned` or `Projects` section.
public struct DrawerStickyProjectMetrics: Sendable, Equatable {
    public let id: String
    public let section: DrawerStickySectionKind
    public let bounds: DrawerStickyBounds
    public let headerHeight: Double
    public let isStickyEligible: Bool

    public init(
        id: String,
        section: DrawerStickySectionKind,
        bounds: DrawerStickyBounds,
        headerHeight: Double,
        isStickyEligible: Bool
    ) {
        self.id = id
        self.section = section
        self.bounds = bounds
        self.headerHeight = headerHeight
        self.isStickyEligible = isStickyEligible
    }
}

/// Index range of a top-level sticky section (header row through its last row) in the drawer's flat list.
public struct DrawerStickySectionRange: Sendable, Equatable {
    public let kind: DrawerStickySectionKind
    public let headerIndex: Int
    public let endIndexInclusive: Int

    public init(kind: DrawerStickySectionKind, headerIndex: Int, endIndexInclusive: Int) {
        self.kind = kind
        self.headerIndex = headerIndex
        self.endIndexInclusive = endIndexInclusive
    }
}

/// Index range of an expanded, non-empty project group (header row through its last conversation) in the flat list.
public struct DrawerStickyProjectRange: Sendable, Equatable {
    public let projectId: String
    public let section: DrawerStickySectionKind
    public let headerIndex: Int
    public let endIndexInclusive: Int

    public init(projectId: String, section: DrawerStickySectionKind, headerIndex: Int, endIndexInclusive: Int) {
        self.projectId = projectId
        self.section = section
        self.headerIndex = headerIndex
        self.endIndexInclusive = endIndexInclusive
    }
}

/// Sticky layout of the drawer's single flat list: ordered row ids plus section/project index ranges
/// (parity with Android `DrawerStickyIndexMap`).
public struct DrawerStickyIndexMap: Sendable, Equatable {
    public let entryIds: [String]
    public let sections: [DrawerStickySectionRange]
    public let projects: [DrawerStickyProjectRange]

    public init(
        entryIds: [String] = [],
        sections: [DrawerStickySectionRange] = [],
        projects: [DrawerStickyProjectRange] = []
    ) {
        self.entryIds = entryIds
        self.sections = sections
        self.projects = projects
    }

    public static let empty = DrawerStickyIndexMap()

    /// Entry IDs that sit on a section or project boundary (`headerIndex` or `endIndexInclusive`).
    /// Only these rows need static content-space geometry measurement for 2-tier sticky headers.
    public var boundaryEntryIds: Set<String> {
        var ids: Set<String> = []
        ids.reserveCapacity((sections.count + projects.count) * 2)
        for range in sections {
            if entryIds.indices.contains(range.headerIndex) {
                ids.insert(entryIds[range.headerIndex])
            }
            if entryIds.indices.contains(range.endIndexInclusive) {
                ids.insert(entryIds[range.endIndexInclusive])
            }
        }
        for range in projects {
            if entryIds.indices.contains(range.headerIndex) {
                ids.insert(entryIds[range.headerIndex])
            }
            if entryIds.indices.contains(range.endIndexInclusive) {
                ids.insert(entryIds[range.endIndexInclusive])
            }
        }
        return ids
    }
}

/// Resolved 2-tier sticky header presentation state for the sidebar drawer.
///
/// - Tier 1 pins the active section header (`Pinned`, `Projects`/`Conversations`, or `Recents`).
/// - Tier 2 pins the active expanded project header directly below Tier 1 while scrolling its conversations.
public struct DrawerStickySnapshot: Sendable, Equatable {
    public let activeSection: DrawerStickySectionKind?
    public let tier1Height: Double
    public let tier1OffsetY: Double
    public let activeProjectId: String?
    public let tier2Height: Double
    public let tier2OffsetY: Double

    public init(
        activeSection: DrawerStickySectionKind?,
        tier1Height: Double,
        tier1OffsetY: Double,
        activeProjectId: String?,
        tier2Height: Double,
        tier2OffsetY: Double
    ) {
        self.activeSection = activeSection
        self.tier1Height = tier1Height
        self.tier1OffsetY = tier1OffsetY
        self.activeProjectId = activeProjectId
        self.tier2Height = tier2Height
        self.tier2OffsetY = tier2OffsetY
    }

    public static let none = DrawerStickySnapshot(
        activeSection: nil,
        tier1Height: 0,
        tier1OffsetY: 0,
        activeProjectId: nil,
        tier2Height: 0,
        tier2OffsetY: 0
    )

    public var isVisible: Bool {
        activeSection != nil
    }
}

/// Pure geometric resolver for 2-tier sticky drawer headers (`Pinned` / `Projects` / `Recents` + active project).
public enum DrawerStickyHeaderResolver {
    private static let activationEpsilon: Double = 0.5

    public static func resolve(
        sectionOrder: [DrawerStickySectionKind],
        sectionBounds: [DrawerStickySectionKind: DrawerStickyBounds],
        sectionHeaderHeights: [DrawerStickySectionKind: Double],
        projects: [DrawerStickyProjectMetrics]
    ) -> DrawerStickySnapshot {
        var resolvedSection: DrawerStickySectionKind?
        var resolvedSectionBounds: DrawerStickyBounds?

        for kind in sectionOrder {
            guard let bounds = sectionBounds[kind] else { continue }
            if bounds.minY < -activationEpsilon && bounds.maxY > activationEpsilon {
                resolvedSection = kind
                resolvedSectionBounds = bounds
            }
        }

        guard let activeSection = resolvedSection,
              let activeBounds = resolvedSectionBounds else {
            return .none
        }

        let tier1Height = max(0, sectionHeaderHeights[activeSection] ?? 0)
        let rawTier1Offset: Double
        if tier1Height > 0 && activeBounds.maxY < tier1Height {
            rawTier1Offset = max(-tier1Height, activeBounds.maxY - tier1Height)
        } else {
            rawTier1Offset = 0
        }
        let tier1OffsetY = quantizeHalfPoint(rawTier1Offset)

        var activeProjectId: String?
        var tier2Height: Double = 0
        var tier2OffsetY: Double = 0

        if activeSection == .pinned || activeSection == .projects {
            for project in projects where project.section == activeSection && project.isStickyEligible {
                if project.bounds.minY < (tier1Height - activationEpsilon)
                    && project.bounds.maxY > (tier1Height + activationEpsilon) {
                    activeProjectId = project.id
                    let resolvedHeight = max(0, project.headerHeight)
                    tier2Height = resolvedHeight
                    let pushThreshold = tier1Height + resolvedHeight
                    if resolvedHeight > 0 && project.bounds.maxY < pushThreshold {
                        tier2OffsetY = quantizeHalfPoint(max(-resolvedHeight, project.bounds.maxY - pushThreshold))
                    } else {
                        tier2OffsetY = 0
                    }
                    break
                }
            }
        }

        return DrawerStickySnapshot(
            activeSection: activeSection,
            tier1Height: tier1Height,
            tier1OffsetY: tier1OffsetY,
            activeProjectId: activeProjectId,
            tier2Height: tier2Height,
            tier2OffsetY: tier2OffsetY
        )
    }

    /// Stand-in edge for a range whose header or last row lies outside the lazily rendered window.
    static let offscreenExtent: Double = 1_000_000

    /// Resolves sticky headers for a single flat lazy list from the frames of the rows it has rendered.
    ///
    /// `framesByIndex` holds viewport-space frames of rendered rows only, keyed by flat-list index. Rendered rows form
    /// one contiguous window, so a range edge that is not rendered lies above the window when its index precedes the
    /// first visible row and below it otherwise (same index-range model as Android `resolveDrawerStickyState`).
    public static func resolveFlatList(
        indexMap: DrawerStickyIndexMap,
        framesByIndex: [Int: DrawerStickyBounds],
        sectionHeaderHeights: [DrawerStickySectionKind: Double],
        projectHeaderHeights: [String: Double]
    ) -> DrawerStickySnapshot {
        var firstVisibleCandidate: Int?
        for (index, frame) in framesByIndex where frame.maxY > activationEpsilon {
            if let current = firstVisibleCandidate, current <= index { continue }
            firstVisibleCandidate = index
        }
        guard let firstVisibleIndex = firstVisibleCandidate else { return .none }

        func rangeBounds(headerIndex: Int, endIndexInclusive: Int) -> DrawerStickyBounds? {
            guard endIndexInclusive >= headerIndex else { return nil }
            let minY: Double
            if let header = framesByIndex[headerIndex] {
                minY = header.minY
            } else if headerIndex < firstVisibleIndex {
                minY = -offscreenExtent
            } else {
                return nil
            }
            let maxY: Double
            if let last = framesByIndex[endIndexInclusive] {
                maxY = last.maxY
            } else if endIndexInclusive >= firstVisibleIndex {
                maxY = offscreenExtent
            } else {
                return nil
            }
            return DrawerStickyBounds(minY: minY, maxY: maxY)
        }

        func renderedHeight(at index: Int) -> Double? {
            framesByIndex[index].map { max(0, $0.maxY - $0.minY) }
        }

        var sectionBounds: [DrawerStickySectionKind: DrawerStickyBounds] = [:]
        var resolvedSectionHeaderHeights = sectionHeaderHeights
        for range in indexMap.sections {
            guard let bounds = rangeBounds(headerIndex: range.headerIndex, endIndexInclusive: range.endIndexInclusive) else {
                continue
            }
            sectionBounds[range.kind] = bounds
            if resolvedSectionHeaderHeights[range.kind] == nil, let height = renderedHeight(at: range.headerIndex) {
                resolvedSectionHeaderHeights[range.kind] = height
            }
        }

        var projects: [DrawerStickyProjectMetrics] = []
        for range in indexMap.projects {
            guard let bounds = rangeBounds(headerIndex: range.headerIndex, endIndexInclusive: range.endIndexInclusive) else {
                continue
            }
            projects.append(
                DrawerStickyProjectMetrics(
                    id: range.projectId,
                    section: range.section,
                    bounds: bounds,
                    headerHeight: projectHeaderHeights[range.projectId] ?? renderedHeight(at: range.headerIndex) ?? 0,
                    isStickyEligible: true
                )
            )
        }

        return resolve(
            sectionOrder: indexMap.sections.map(\.kind),
            sectionBounds: sectionBounds,
            sectionHeaderHeights: resolvedSectionHeaderHeights,
            projects: projects
        )
    }

    /// Resolves sticky headers in O(S + P) from static scroll-content-space boundary frames
    /// and a single `scrollOffsetY` (`contentOffset.y + contentInsets.top`).
    ///
    /// Because content-space frames stay constant while scrolling, SwiftUI fires zero per-row
    /// geometry updates during vertical scrolling; only one `onScrollGeometryChange` update runs per frame.
    public static func resolveFromContentFrames(
        indexMap: DrawerStickyIndexMap,
        contentFramesByIndex: [Int: DrawerStickyBounds],
        scrollOffsetY: Double,
        sectionHeaderHeights: [DrawerStickySectionKind: Double],
        projectHeaderHeights: [String: Double]
    ) -> DrawerStickySnapshot {
        guard !indexMap.sections.isEmpty, !contentFramesByIndex.isEmpty else {
            return .none
        }

        func viewportBounds(headerIndex: Int, endIndexInclusive: Int) -> DrawerStickyBounds? {
            guard endIndexInclusive >= headerIndex else { return nil }
            let headerFrame = contentFramesByIndex[headerIndex]
            let endFrame = contentFramesByIndex[endIndexInclusive]

            let minY: Double
            if let headerFrame {
                minY = headerFrame.minY - scrollOffsetY
            } else if let endFrame, (endFrame.maxY - scrollOffsetY) > activationEpsilon {
                minY = -offscreenExtent
            } else {
                return nil
            }

            let maxY: Double
            if let endFrame {
                maxY = endFrame.maxY - scrollOffsetY
            } else if minY < -activationEpsilon {
                maxY = offscreenExtent
            } else {
                return nil
            }

            return DrawerStickyBounds(minY: minY, maxY: maxY)
        }

        func renderedHeight(at index: Int) -> Double? {
            contentFramesByIndex[index].map { max(0, $0.maxY - $0.minY) }
        }

        var sectionBounds: [DrawerStickySectionKind: DrawerStickyBounds] = [:]
        sectionBounds.reserveCapacity(indexMap.sections.count)
        var resolvedSectionHeaderHeights = sectionHeaderHeights
        for range in indexMap.sections {
            guard let bounds = viewportBounds(headerIndex: range.headerIndex, endIndexInclusive: range.endIndexInclusive) else {
                continue
            }
            sectionBounds[range.kind] = bounds
            if resolvedSectionHeaderHeights[range.kind] == nil, let height = renderedHeight(at: range.headerIndex) {
                resolvedSectionHeaderHeights[range.kind] = height
            }
        }

        var projects: [DrawerStickyProjectMetrics] = []
        projects.reserveCapacity(indexMap.projects.count)
        for range in indexMap.projects {
            guard let bounds = viewportBounds(headerIndex: range.headerIndex, endIndexInclusive: range.endIndexInclusive) else {
                continue
            }
            projects.append(
                DrawerStickyProjectMetrics(
                    id: range.projectId,
                    section: range.section,
                    bounds: bounds,
                    headerHeight: projectHeaderHeights[range.projectId] ?? renderedHeight(at: range.headerIndex) ?? 0,
                    isStickyEligible: true
                )
            )
        }

        return resolve(
            sectionOrder: indexMap.sections.map(\.kind),
            sectionBounds: sectionBounds,
            sectionHeaderHeights: resolvedSectionHeaderHeights,
            projects: projects
        )
    }

    private static func quantizeHalfPoint(_ value: Double) -> Double {
        (value * 2.0).rounded() / 2.0
    }
}
