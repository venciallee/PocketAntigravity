import Observation
import SwiftUI
import AntigravityData

/// Scroll-frame tracker for 2-tier sticky drawer headers (`Pinned` / `Projects` / `Recents` + active project).
///
/// Kept as a separate `@Observable` object so scroll geometry writes inside `ScrollView` never force
/// `AgentsSidebarDrawerView.body` to recompute its conversation lists; only `DrawerStickyOverlayView`
/// observes `snapshot` and re-renders when the active sticky header or push-out offset actually changes.
@MainActor
@Observable
final class DrawerStickyTracker {
    @ObservationIgnored private var sectionBounds: [DrawerStickySectionKind: DrawerStickyBounds] = [:]
    @ObservationIgnored private var sectionHeaderHeights: [DrawerStickySectionKind: Double] = [:]
    @ObservationIgnored private var projectEntries: [String: DrawerStickyProjectMetrics] = [:]
    @ObservationIgnored private var projectHeaderHeights: [String: Double] = [:]

    private(set) var snapshot: DrawerStickySnapshot = .none

    func updateSectionBounds(_ kind: DrawerStickySectionKind, bounds: DrawerStickyBounds) {
        if sectionBounds[kind] == bounds { return }
        sectionBounds[kind] = bounds
        recompute()
    }

    func updateSectionHeaderHeight(_ kind: DrawerStickySectionKind, height: Double) {
        let clamped = max(0, height)
        if let existing = sectionHeaderHeights[kind], abs(existing - clamped) < 0.25 { return }
        sectionHeaderHeights[kind] = clamped
        recompute()
    }

    func removeSection(_ kind: DrawerStickySectionKind) {
        guard sectionBounds.removeValue(forKey: kind) != nil else { return }
        recompute()
    }

    func updateProjectBounds(
        id: String,
        section: DrawerStickySectionKind,
        isStickyEligible: Bool,
        bounds: DrawerStickyBounds
    ) {
        let headerHeight = projectHeaderHeights[id] ?? 0
        let entry = DrawerStickyProjectMetrics(
            id: id,
            section: section,
            bounds: bounds,
            headerHeight: headerHeight,
            isStickyEligible: isStickyEligible
        )
        if projectEntries[id] == entry { return }
        projectEntries[id] = entry
        recompute()
    }

    func updateProjectHeaderHeight(id: String, height: Double) {
        let clamped = max(0, height)
        if let existing = projectHeaderHeights[id], abs(existing - clamped) < 0.25 { return }
        projectHeaderHeights[id] = clamped
        if let current = projectEntries[id] {
            projectEntries[id] = DrawerStickyProjectMetrics(
                id: current.id,
                section: current.section,
                bounds: current.bounds,
                headerHeight: clamped,
                isStickyEligible: current.isStickyEligible
            )
            recompute()
        }
    }

    func updateProjectEligibility(id: String, isStickyEligible: Bool) {
        guard let current = projectEntries[id], current.isStickyEligible != isStickyEligible else { return }
        projectEntries[id] = DrawerStickyProjectMetrics(
            id: current.id,
            section: current.section,
            bounds: current.bounds,
            headerHeight: current.headerHeight,
            isStickyEligible: isStickyEligible
        )
        recompute()
    }

    func removeProject(id: String) {
        guard projectEntries.removeValue(forKey: id) != nil else { return }
        recompute()
    }

    func reset() {
        sectionBounds.removeAll()
        projectEntries.removeAll()
        if snapshot != .none {
            snapshot = .none
        }
    }

    private func recompute() {
        let orderedProjects = projectEntries.values.sorted { lhs, rhs in
            if lhs.bounds.minY != rhs.bounds.minY {
                return lhs.bounds.minY < rhs.bounds.minY
            }
            return lhs.id < rhs.id
        }
        let next = DrawerStickyHeaderResolver.resolve(
            sectionOrder: DrawerStickySectionKind.allCases,
            sectionBounds: sectionBounds,
            sectionHeaderHeights: sectionHeaderHeights,
            projects: orderedProjects
        )
        if next != snapshot {
            snapshot = next
        }
    }
}

/// Top-pinned 2-tier sticky header overlay rendered inside the sidebar drawer `ScrollView`.
struct DrawerStickyOverlayView<Tier1Content: View, Tier2Content: View>: View {
    let tracker: DrawerStickyTracker
    let validSections: Set<DrawerStickySectionKind>
    let eligibleProjectIds: Set<String>
    let hairlineHeight: CGFloat
    @ViewBuilder let tier1Content: (DrawerStickySectionKind) -> Tier1Content
    @ViewBuilder let tier2Content: (String, DrawerStickySectionKind) -> Tier2Content

    var body: some View {
        let snap = tracker.snapshot
        if let activeSection = snap.activeSection, validSections.contains(activeSection) {
            let showTier2: Bool = {
                guard let projectId = snap.activeProjectId else { return false }
                return eligibleProjectIds.contains(projectId)
            }()
            let tier1Height = CGFloat(snap.tier1Height)
            let tier1Offset = CGFloat(snap.tier1OffsetY)
            let tier2Offset = CGFloat(snap.tier2OffsetY)

            ZStack(alignment: .topLeading) {
                if showTier2, let projectId = snap.activeProjectId {
                    VStack(spacing: 0) {
                        tier2Content(projectId, activeSection)
                        Rectangle()
                            .fill(AntigravityTheme.subtleDivider)
                            .frame(height: hairlineHeight)
                    }
                    .background {
                        AntigravityTheme.surfaceSheet
                            .contentShape(Rectangle())
                            .onTapGesture {}
                    }
                    .offset(y: tier2Offset)
                    .padding(.top, max(0, tier1Height + tier1Offset))
                    .zIndex(0)
                }

                VStack(spacing: 0) {
                    tier1Content(activeSection)
                    if !showTier2 {
                        Rectangle()
                            .fill(AntigravityTheme.subtleDivider)
                            .frame(height: hairlineHeight)
                    }
                }
                .background {
                    AntigravityTheme.surfaceSheet
                        .contentShape(Rectangle())
                        .onTapGesture {}
                }
                .offset(y: tier1Offset)
                .zIndex(1)
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .clipped()
        }
    }
}
