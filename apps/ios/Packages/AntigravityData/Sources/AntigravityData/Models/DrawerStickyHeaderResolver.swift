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

    private static func quantizeHalfPoint(_ value: Double) -> Double {
        (value * 2.0).rounded() / 2.0
    }
}
