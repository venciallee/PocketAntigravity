import Observation
import SwiftUI
import AntigravityData

/// Scroll-frame tracker for 2-tier sticky drawer headers (`Pinned` / `Projects` / `Recents` + active project).
///
/// The drawer renders one flat `LazyVStack` (no nested lazy containers), so section and project bounds are derived
/// from the frames of the rows that are currently rendered plus the flat-list index ranges in `DrawerStickyIndexMap`,
/// the same model Android uses for its flat `LazyColumn`.
///
/// Kept as a separate `@Observable` object so scroll geometry writes inside `ScrollView` never force
/// `AgentsSidebarDrawerView.body` to recompute its conversation lists; only `DrawerStickyOverlayView`
/// observes `snapshot` and re-renders when the active sticky header or push-out offset actually changes.
@MainActor
@Observable
final class DrawerStickyTracker {
    @ObservationIgnored private var indexMap: DrawerStickyIndexMap = .empty
    @ObservationIgnored private var indexById: [String: Int] = [:]
    @ObservationIgnored private var entryFrames: [String: DrawerStickyBounds] = [:]
    @ObservationIgnored private var sectionHeaderHeights: [DrawerStickySectionKind: Double] = [:]
    @ObservationIgnored private var projectHeaderHeights: [String: Double] = [:]

    private(set) var snapshot: DrawerStickySnapshot = .none

    func updateIndexMap(_ map: DrawerStickyIndexMap) {
        if indexMap == map { return }
        indexMap = map
        var ids: [String: Int] = [:]
        ids.reserveCapacity(map.entryIds.count)
        for (index, id) in map.entryIds.enumerated() where ids[id] == nil {
            ids[id] = index
        }
        indexById = ids
        recompute()
    }

    func updateEntryFrame(id: String, bounds: DrawerStickyBounds) {
        if entryFrames[id] == bounds { return }
        entryFrames[id] = bounds
        recompute()
    }

    func removeEntryFrame(id: String) {
        guard entryFrames.removeValue(forKey: id) != nil else { return }
        recompute()
    }

    func updateSectionHeaderHeight(_ kind: DrawerStickySectionKind, height: Double) {
        let clamped = max(0, height)
        if let existing = sectionHeaderHeights[kind], abs(existing - clamped) < 0.25 { return }
        sectionHeaderHeights[kind] = clamped
        recompute()
    }

    func updateProjectHeaderHeight(id: String, height: Double) {
        let clamped = max(0, height)
        if let existing = projectHeaderHeights[id], abs(existing - clamped) < 0.25 { return }
        projectHeaderHeights[id] = clamped
        recompute()
    }

    /// Hides the sticky overlay until fresh geometry arrives. Row frames are intentionally kept: rows that stay
    /// in place never re-report geometry, while rows that leave the rendered window are dropped by `removeEntryFrame`.
    func reset() {
        if snapshot != .none {
            snapshot = .none
        }
    }

    private func recompute() {
        var framesByIndex: [Int: DrawerStickyBounds] = [:]
        framesByIndex.reserveCapacity(entryFrames.count)
        for (id, bounds) in entryFrames {
            if let index = indexById[id] {
                framesByIndex[index] = bounds
            }
        }
        let next = DrawerStickyHeaderResolver.resolveFlatList(
            indexMap: indexMap,
            framesByIndex: framesByIndex,
            sectionHeaderHeights: sectionHeaderHeights,
            projectHeaderHeights: projectHeaderHeights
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
