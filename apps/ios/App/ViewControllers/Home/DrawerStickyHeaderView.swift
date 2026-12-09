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
    @ObservationIgnored private var contentFramesById: [String: DrawerStickyBounds] = [:]
    @ObservationIgnored private var contentFramesByIndex: [Int: DrawerStickyBounds] = [:]
    @ObservationIgnored private var scrollOffsetY: Double = 0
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
        let boundaryIds = map.boundaryEntryIds
        contentFramesById = contentFramesById.filter { boundaryIds.contains($0.key) }
        rebuildContentFramesByIndex()
        recompute()
    }

    /// Updates a boundary row's static frame in scroll-content space (never fires while scrolling).
    func updateContentFrame(id: String, bounds: DrawerStickyBounds) {
        if let existing = contentFramesById[id],
           abs(existing.minY - bounds.minY) < 0.5,
           abs(existing.maxY - bounds.maxY) < 0.5 {
            return
        }
        contentFramesById[id] = bounds
        if let index = indexById[id] {
            contentFramesByIndex[index] = bounds
            recompute()
        }
    }

    /// Single per-frame scroll offset update from `ScrollView.onScrollGeometryChange`.
    func updateScrollOffset(_ rawOffsetY: Double) {
        let quantized = (rawOffsetY * 2.0).rounded() / 2.0
        if abs(scrollOffsetY - quantized) < 0.25 { return }
        scrollOffsetY = quantized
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

    /// Hides the sticky overlay until fresh scroll/geometry arrives.
    func reset() {
        scrollOffsetY = 0
        if snapshot != .none {
            snapshot = .none
        }
    }

    private func rebuildContentFramesByIndex() {
        var mapped: [Int: DrawerStickyBounds] = [:]
        mapped.reserveCapacity(contentFramesById.count)
        for (id, bounds) in contentFramesById {
            if let index = indexById[id] {
                mapped[index] = bounds
            }
        }
        contentFramesByIndex = mapped
    }

    private func recompute() {
        let next = DrawerStickyHeaderResolver.resolveFromContentFrames(
            indexMap: indexMap,
            contentFramesByIndex: contentFramesByIndex,
            scrollOffsetY: scrollOffsetY,
            sectionHeaderHeights: sectionHeaderHeights,
            projectHeaderHeights: projectHeaderHeights
        )
        if next != snapshot {
            snapshot = next
        }
    }
}

/// Non-`@Observable` coalescer that defers visible conversation preload requests while the
/// drawer `ScrollView` is actively dragging/decelerating OR while the drawer slide-in spring
/// is settling, avoiding `@MainActor` store storms and `body` re-evaluations during open/scroll.
@MainActor
final class DrawerScrollPreloadCoalescer {
    private var isScrolling: Bool = false
    private var isPresentationSettling: Bool = false
    private var queuedIds: [String] = []
    private var queuedSet: Set<String> = []
    private let maxQueuedCount: Int = 16

    func handleVisible(id: String, immediatePreload: (String) -> Void) {
        if !isScrolling && !isPresentationSettling {
            immediatePreload(id)
            return
        }
        if queuedSet.insert(id).inserted {
            queuedIds.append(id)
            if queuedIds.count > maxQueuedCount {
                let evicted = queuedIds.removeFirst()
                queuedSet.remove(evicted)
            }
        }
    }

    func setScrolling(_ scrolling: Bool, flush: ([String]) -> Void) {
        isScrolling = scrolling
        flushIfReady(flush)
    }

    func setPresentationSettling(_ settling: Bool, flush: ([String]) -> Void) {
        isPresentationSettling = settling
        flushIfReady(flush)
    }

    func reset() {
        isScrolling = false
        isPresentationSettling = false
        queuedIds.removeAll(keepingCapacity: true)
        queuedSet.removeAll(keepingCapacity: true)
    }

    private func flushIfReady(_ flush: ([String]) -> Void) {
        guard !isScrolling, !isPresentationSettling, !queuedIds.isEmpty else { return }
        let ids = queuedIds
        queuedIds.removeAll(keepingCapacity: true)
        queuedSet.removeAll(keepingCapacity: true)
        flush(ids)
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

/// Uniform row modifier that measures static scroll-content bounds ONLY for sticky boundary rows
/// without branching inside `LazyVStack` `ForEach` (`_ConditionalContent`), preventing SwiftUI
/// structural identity flips and blank viewports when project/section boundaries shift mid-scroll.
struct DrawerStickyBoundaryGeometryModifier: ViewModifier {
    let entryId: String
    let isBoundary: Bool
    let coordinateSpaceName: String
    let tracker: DrawerStickyTracker

    func body(content: Content) -> some View {
        content.onGeometryChange(for: DrawerStickyBounds?.self) { proxy in
            guard isBoundary else { return nil }
            let frame = proxy.frame(in: .named(coordinateSpaceName))
            return DrawerStickyBounds(minY: Double(frame.minY), maxY: Double(frame.maxY))
        } action: { bounds in
            if let bounds {
                tracker.updateContentFrame(id: entryId, bounds: bounds)
            }
        }
    }
}
