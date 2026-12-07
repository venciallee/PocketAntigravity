import SwiftUI

/// Pure geometry helpers determining whether scrollable content extends below the unobscured
/// bottom edge of its viewport (for example, covered by a bottom input bar / composer).
public enum AntigravityScrollOcclusionMetrics {
    /// Default distance (in pt) past the bottom edge before surfacing the scroll-to-bottom button.
    /// Absorbs typical bottom content padding (e.g. 8pt) and sub-pixel rounding while reacting
    /// immediately once real content slides beneath the input box.
    public static let defaultOcclusionThreshold: CGFloat = 16

    /// Distance (in pt) from the unobscured bottom viewport edge to the bottom of the scroll content.
    /// Positive values indicate content extending below the bottom edge (covered by the input bar).
    public static func distanceFromBottom(
        contentOffsetY: CGFloat,
        contentHeight: CGFloat,
        containerHeight: CGFloat,
        bottomInset: CGFloat = 0
    ) -> CGFloat {
        let unobscuredBottomY = contentOffsetY + containerHeight - bottomInset
        return contentHeight - unobscuredBottomY
    }

    /// Returns `true` when content overflows the unobscured viewport and at least `threshold`
    /// points remain below the unobscured bottom edge (covered by the bottom composer/input box).
    public static func isContentOccludedBelow(
        contentOffsetY: CGFloat,
        contentHeight: CGFloat,
        containerHeight: CGFloat,
        topInset: CGFloat = 0,
        bottomInset: CGFloat = 0,
        threshold: CGFloat = defaultOcclusionThreshold
    ) -> Bool {
        guard containerHeight > 0, contentHeight > 0 else { return false }
        let unobscuredViewportHeight = max(0, containerHeight - topInset - bottomInset)
        guard contentHeight > unobscuredViewportHeight + 1 else { return false }
        let remainingBelow = distanceFromBottom(
            contentOffsetY: contentOffsetY,
            contentHeight: contentHeight,
            containerHeight: containerHeight,
            bottomInset: bottomInset
        )
        return remainingBelow > threshold
    }

    /// Convenience overload reading directly from SwiftUI `ScrollGeometry` (iOS 18+).
    public static func isContentOccludedBelow(
        _ geometry: ScrollGeometry,
        threshold: CGFloat = defaultOcclusionThreshold
    ) -> Bool {
        isContentOccludedBelow(
            contentOffsetY: geometry.contentOffset.y,
            contentHeight: geometry.contentSize.height,
            containerHeight: geometry.containerSize.height,
            topInset: geometry.contentInsets.top,
            bottomInset: geometry.contentInsets.bottom,
            threshold: threshold
        )
    }
}

/// Reusable iOS 26 Liquid Glass surface modifier with a frosted translucent specular fallback
/// on iOS 18–25 and an accessible solid surface when Reduce Transparency is enabled.
public struct AntigravityLiquidGlassSurfaceModifier<GlassShape: InsettableShape>: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    public var shape: GlassShape
    public var isInteractive: Bool
    public var tint: Color?

    public init(shape: GlassShape, isInteractive: Bool = true, tint: Color? = nil) {
        self.shape = shape
        self.isInteractive = isInteractive
        self.tint = tint
    }

    public func body(content: Content) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            // In Dark Mode, anchor untinted Liquid Glass controls with a smoked obsidian tint so
            // floating buttons & search pills stay crisp instead of lifting to chalky bright gray.
            let resolvedTint: Color? = tint ?? (
                colorScheme == .dark
                    ? Color(red: 0.10, green: 0.10, blue: 0.12, opacity: 0.56)
                    : nil
            )
            if let resolvedTint {
                content
                    .glassEffect(
                        isInteractive ? .regular.tint(resolvedTint).interactive() : .regular.tint(resolvedTint),
                        in: shape
                    )
            } else {
                content
                    .glassEffect(isInteractive ? .regular.interactive() : .regular, in: shape)
            }
        } else {
            fallbackGlassSurface(content)
        }
        #else
        fallbackGlassSurface(content)
        #endif
    }

    @ViewBuilder
    private func fallbackGlassSurface(_ content: Content) -> some View {
        if reduceTransparency {
            content
                .background(
                    shape.fill(AntigravityTheme.surfacePopover)
                        .overlay {
                            if let tint {
                                shape.fill(tint)
                            }
                        }
                )
                .overlay(shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
                .shadow(
                    color: AntigravityTheme.glassShadow,
                    radius: colorScheme == .dark ? 10 : 8,
                    x: 0,
                    y: colorScheme == .dark ? 4 : 3
                )
        } else {
            let tintOverlay: Color = {
                if let tint {
                    return tint
                }
                return colorScheme == .dark
                    ? AntigravityTheme.surfaceElevated.opacity(0.72)
                    : Color.white.opacity(0.46)
            }()
            let topSpecular = colorScheme == .dark
                ? Color.white.opacity(0.16)
                : Color.white.opacity(0.88)
            let bottomRim = colorScheme == .dark
                ? Color.white.opacity(0.06)
                : Color.black.opacity(0.10)

            content
                .background(
                    shape
                        .fill(.ultraThinMaterial)
                        .overlay(shape.fill(tintOverlay))
                )
                .overlay(
                    shape.strokeBorder(
                        LinearGradient(
                            colors: [topSpecular, bottomRim],
                            startPoint: .top,
                            endPoint: .bottom
                        ),
                        lineWidth: 1
                    )
                )
                .shadow(
                    color: colorScheme == .dark
                        ? Color.black.opacity(0.42)
                        : Color.black.opacity(0.12),
                    radius: colorScheme == .dark ? 12 : 10,
                    x: 0,
                    y: colorScheme == .dark ? 4 : 3
                )
        }
    }
}

public extension View {
    /// Applies native iOS 26 Liquid Glass (`glassEffect`) with an adaptive frosted-glass fallback
    /// for iOS 18–25 and Reduce Transparency accessibility mode.
    func antigravityLiquidGlass<S: InsettableShape>(
        in shape: S,
        isInteractive: Bool = true,
        tint: Color? = nil
    ) -> some View {
        modifier(AntigravityLiquidGlassSurfaceModifier(shape: shape, isInteractive: isInteractive, tint: tint))
    }
}

/// Reusable Codex-inspired circular Liquid Glass scroll-to-bottom button (`↓`).
/// Designed to float horizontally centered directly above a bottom composer / input box
/// whenever scrolled-up content is occluded beneath the input area.
public struct AntigravityScrollToBottomButton: View {
    public var systemImage: String
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        systemImage: String = "arrow.down",
        diameter: CGFloat = 40,
        iconSize: CGFloat = 16,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        accessibilityLabel: String = "Scroll to bottom",
        accessibilityIdentifier: String = "btn-scroll-to-bottom",
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.iconTint = iconTint
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: iconSize, weight: iconWeight))
                .foregroundStyle(iconTint)
                .frame(width: diameter, height: diameter)
                .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                .frame(
                    minWidth: AntigravityTheme.minTouchTargetPt,
                    minHeight: AntigravityTheme.minTouchTargetPt
                )
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Tracks scroll geometry and scroll phase on a `ScrollView` to report whether content extends
/// below the unobscured bottom edge (covered by a bottom input bar) without per-frame state churn.
public struct AntigravityBottomOcclusionTrackerModifier: ViewModifier {
    @MainActor
    private final class ScrollPhaseBox {
        var isUserDrivingScroll: Bool = false
    }

    public var threshold: CGFloat
    @Binding public var isOccluded: Bool
    public var isUserScrolling: Binding<Bool>?
    public var onUserScrollPinChange: ((Bool) -> Void)?

    @State private var phaseBox = ScrollPhaseBox()

    public init(
        threshold: CGFloat = AntigravityScrollOcclusionMetrics.defaultOcclusionThreshold,
        isOccluded: Binding<Bool>,
        isUserScrolling: Binding<Bool>? = nil,
        onUserScrollPinChange: ((Bool) -> Void)? = nil
    ) {
        self.threshold = threshold
        self._isOccluded = isOccluded
        self.isUserScrolling = isUserScrolling
        self.onUserScrollPinChange = onUserScrollPinChange
    }

    public func body(content: Content) -> some View {
        content
            .onScrollPhaseChange { _, newPhase in
                let userDriven = newPhase == .tracking
                    || newPhase == .interacting
                    || newPhase == .decelerating
                let activeFingerTouch = newPhase == .tracking || newPhase == .interacting
                phaseBox.isUserDrivingScroll = userDriven
                if let isUserScrolling, isUserScrolling.wrappedValue != activeFingerTouch {
                    isUserScrolling.wrappedValue = activeFingerTouch
                }
                if userDriven && isOccluded {
                    onUserScrollPinChange?(false)
                }
            }
            .onScrollGeometryChange(for: Bool.self) { geometry in
                AntigravityScrollOcclusionMetrics.isContentOccludedBelow(
                    geometry,
                    threshold: threshold
                )
            } action: { _, newlyOccluded in
                if isOccluded != newlyOccluded {
                    isOccluded = newlyOccluded
                }
                if !newlyOccluded {
                    onUserScrollPinChange?(true)
                } else if phaseBox.isUserDrivingScroll {
                    onUserScrollPinChange?(false)
                }
            }
    }
}

/// Overlays a horizontally centered `AntigravityScrollToBottomButton` at the bottom edge of a
/// scrollable container with spring appearance/disappearance motion.
public struct AntigravityScrollToBottomOverlayModifier: ViewModifier {
    public var isVisible: Bool
    public var bottomPadding: CGFloat
    public var systemImage: String
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var isAnimated: Bool
    public var onScrollToBottom: () -> Void

    public init(
        isVisible: Bool,
        bottomPadding: CGFloat = 12,
        systemImage: String = "arrow.down",
        accessibilityLabel: String = "Scroll to bottom",
        accessibilityIdentifier: String = "btn-scroll-to-bottom",
        isAnimated: Bool = true,
        onScrollToBottom: @escaping () -> Void
    ) {
        self.isVisible = isVisible
        self.bottomPadding = bottomPadding
        self.systemImage = systemImage
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.isAnimated = isAnimated
        self.onScrollToBottom = onScrollToBottom
    }

    public func body(content: Content) -> some View {
        content
            .overlay(alignment: .bottom) {
                if isVisible {
                    AntigravityScrollToBottomButton(
                        systemImage: systemImage,
                        accessibilityLabel: accessibilityLabel,
                        accessibilityIdentifier: accessibilityIdentifier,
                        action: onScrollToBottom
                    )
                    .padding(.bottom, bottomPadding)
                    .transition(
                        .scale(scale: 0.82)
                            .combined(with: .opacity)
                            .combined(with: .offset(y: 8))
                    )
                }
            }
            .animation(
                isAnimated ? .spring(response: 0.28, dampingFraction: 0.82) : nil,
                value: isVisible
            )
    }
}

/// Stateful overlay modifier bound to a `ScrollViewProxy` + concrete bottom anchor ID inside a
/// `ScrollView` / `LazyVStack`.
///
/// Using view-identity scrolling (`scrollProxy.scrollTo(bottomAnchorId, anchor: .bottom)`) instead of
/// `ScrollPosition.scrollTo(edge: .bottom)` guarantees SwiftUI materializes the bottom anchor and
/// surrounding `LazyVStack` cells — preventing the iOS 18+ blank/white-viewport virtualization bug
/// where edge-based scrolling overshoots estimated `LazyVStack` heights when jumping across history.
private struct AntigravityScrollProxyToBottomOverlayModifier<AnchorID: Hashable>: ViewModifier {
    var isVisible: Bool
    var scrollProxy: ScrollViewProxy
    var bottomAnchorId: AnchorID
    var tailItemId: AnchorID? = nil
    var isUserScrolling: Bool
    var isUserScrollingProvider: (() -> Bool)? = nil
    var bottomPadding: CGFloat
    var systemImage: String
    var accessibilityLabel: String
    var accessibilityIdentifier: String
    var isAnimated: Bool
    var onBeforeScrollToBottom: (() -> Void)?

    @State private var settleTask: Task<Void, Never>?
    @State private var liveIsVisible: Bool = false

    func body(content: Content) -> some View {
        content
            .antigravityScrollToBottomOverlay(
                isVisible: isVisible,
                bottomPadding: bottomPadding,
                systemImage: systemImage,
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                isAnimated: isAnimated
            ) {
                triggerScrollToBottom()
            }
            .onAppear {
                liveIsVisible = isVisible
            }
            .onChange(of: isVisible) { _, visible in
                liveIsVisible = visible
            }
            .onChange(of: isUserScrolling) { _, userDriving in
                if userDriving {
                    settleTask?.cancel()
                    settleTask = nil
                }
            }
            .onDisappear {
                settleTask?.cancel()
                settleTask = nil
            }
    }

    @MainActor
    private func scrollToAnchor(animated: Bool, duration: Double, preferBottomAnchor: Bool = true) {
        let targetId: AnchorID = preferBottomAnchor ? bottomAnchorId : (tailItemId ?? bottomAnchorId)
        if animated {
            withAnimation(.easeOut(duration: duration)) {
                scrollProxy.scrollTo(targetId, anchor: .bottom)
            }
        } else {
            var transaction = Transaction()
            transaction.disablesAnimations = true
            withTransaction(transaction) {
                scrollProxy.scrollTo(targetId, anchor: .bottom)
            }
        }
    }

    @MainActor
    private func triggerScrollToBottom() {
        onBeforeScrollToBottom?()
        liveIsVisible = isVisible
        settleTask?.cancel()
        settleTask = Task { @MainActor in
            // Always target the 1pt bottom anchor rather than a potentially multi-screen tall
            // `tailItemId` cell, because SwiftUI `ScrollViewProxy.scrollTo(tallCell, anchor: .bottom)`
            // can bounce back or fail to reach the bottom when the tall cell already intersects
            // the viewport.
            scrollToAnchor(animated: false, duration: 0.0, preferBottomAnchor: true)

            // If variable-height LazyVStack rows materialize or expand mid-scroll, run bounded
            // non-animated settle passes while cancelling immediately if the user touches the list.
            let delaysMs = [40, 120, 240]
            for (attempt, delayMs) in delaysMs.enumerated() {
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled, isUserScrollingProvider?() != true else {
                    return
                }
                if attempt > 0 && !liveIsVisible {
                    return
                }
                scrollToAnchor(animated: false, duration: 0.0, preferBottomAnchor: true)
            }
        }
    }
}

/// Stateful overlay modifier bound to an iOS 18+ `ScrollPosition` (best suited for non-lazy stacks or `List`).
private struct AntigravityScrollPositionToBottomOverlayModifier: ViewModifier {
    var isVisible: Bool
    @Binding var scrollPosition: ScrollPosition
    var bottomPadding: CGFloat
    var systemImage: String
    var accessibilityLabel: String
    var accessibilityIdentifier: String
    var isAnimated: Bool
    var onBeforeScrollToBottom: (() -> Void)?

    @State private var settleTask: Task<Void, Never>?

    func body(content: Content) -> some View {
        content
            .antigravityScrollToBottomOverlay(
                isVisible: isVisible,
                bottomPadding: bottomPadding,
                systemImage: systemImage,
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                isAnimated: isAnimated
            ) {
                triggerScrollToBottom()
            }
            .onChange(of: isVisible) { _, visible in
                if !visible {
                    settleTask?.cancel()
                    settleTask = nil
                }
            }
            .onChange(of: scrollPosition.isPositionedByUser) { _, userDriven in
                if userDriven {
                    settleTask?.cancel()
                    settleTask = nil
                }
            }
            .onDisappear {
                settleTask?.cancel()
                settleTask = nil
            }
    }

    @MainActor
    private func triggerScrollToBottom() {
        onBeforeScrollToBottom?()
        settleTask?.cancel()
        settleTask = Task { @MainActor in
            if isAnimated {
                withAnimation(.easeOut(duration: 0.25)) {
                    scrollPosition.scrollTo(edge: .bottom)
                }
            } else {
                scrollPosition.scrollTo(edge: .bottom)
            }

            for attempt in 0..<2 {
                let delayMs: Int = attempt == 0 ? 280 : 180
                try? await Task.sleep(for: .milliseconds(delayMs))
                guard !Task.isCancelled, isVisible, !scrollPosition.isPositionedByUser else {
                    return
                }
                if isAnimated && attempt == 0 {
                    withAnimation(.easeOut(duration: 0.16)) {
                        scrollPosition.scrollTo(edge: .bottom)
                    }
                } else {
                    scrollPosition.scrollTo(edge: .bottom)
                }
            }
        }
    }
}

public extension View {
    /// Tracks whether a `ScrollView`'s content is occluded below its unobscured bottom edge
    /// (for example, covered by a bottom input bar / composer).
    func antigravityTrackBottomOcclusion(
        threshold: CGFloat = AntigravityScrollOcclusionMetrics.defaultOcclusionThreshold,
        isOccluded: Binding<Bool>,
        isUserScrolling: Binding<Bool>? = nil,
        onUserScrollPinChange: ((Bool) -> Void)? = nil
    ) -> some View {
        modifier(
            AntigravityBottomOcclusionTrackerModifier(
                threshold: threshold,
                isOccluded: isOccluded,
                isUserScrolling: isUserScrolling,
                onUserScrollPinChange: onUserScrollPinChange
            )
        )
    }

    /// Overlays a reusable circular Liquid Glass scroll-to-bottom button centered above a bottom
    /// composer whenever `isVisible` is `true`.
    func antigravityScrollToBottomOverlay(
        isVisible: Bool,
        bottomPadding: CGFloat = 12,
        systemImage: String = "arrow.down",
        accessibilityLabel: String = "Scroll to bottom",
        accessibilityIdentifier: String = "btn-scroll-to-bottom",
        isAnimated: Bool = true,
        onScrollToBottom: @escaping () -> Void
    ) -> some View {
        modifier(
            AntigravityScrollToBottomOverlayModifier(
                isVisible: isVisible,
                bottomPadding: bottomPadding,
                systemImage: systemImage,
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                isAnimated: isAnimated,
                onScrollToBottom: onScrollToBottom
            )
        )
    }

    /// Preferred overload for `ScrollViewReader` + `LazyVStack` chat timelines.
    /// Scrolls to a concrete bottom anchor view inside the stack so `LazyVStack` always materializes
    /// tail rows without overshooting into a blank viewport.
    func antigravityScrollToBottomOverlay<AnchorID: Hashable & Sendable>(
        isVisible: Bool,
        scrollProxy: ScrollViewProxy,
        bottomAnchorId: AnchorID,
        tailItemId: AnchorID? = nil,
        isUserScrolling: Bool = false,
        isUserScrollingProvider: (() -> Bool)? = nil,
        bottomPadding: CGFloat = 12,
        systemImage: String = "arrow.down",
        accessibilityLabel: String = "Scroll to bottom",
        accessibilityIdentifier: String = "btn-scroll-to-bottom",
        isAnimated: Bool = true,
        onBeforeScrollToBottom: (() -> Void)? = nil
    ) -> some View {
        modifier(
            AntigravityScrollProxyToBottomOverlayModifier(
                isVisible: isVisible,
                scrollProxy: scrollProxy,
                bottomAnchorId: bottomAnchorId,
                tailItemId: tailItemId,
                isUserScrolling: isUserScrolling,
                isUserScrollingProvider: isUserScrollingProvider,
                bottomPadding: bottomPadding,
                systemImage: systemImage,
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                isAnimated: isAnimated,
                onBeforeScrollToBottom: onBeforeScrollToBottom
            )
        )
    }

    /// Convenience overload bound directly to an iOS 18+ `ScrollPosition` (for non-lazy stacks or `List`).
    func antigravityScrollToBottomOverlay(
        isVisible: Bool,
        scrollPosition: Binding<ScrollPosition>,
        bottomPadding: CGFloat = 12,
        systemImage: String = "arrow.down",
        accessibilityLabel: String = "Scroll to bottom",
        accessibilityIdentifier: String = "btn-scroll-to-bottom",
        isAnimated: Bool = true,
        onBeforeScrollToBottom: (() -> Void)? = nil
    ) -> some View {
        modifier(
            AntigravityScrollPositionToBottomOverlayModifier(
                isVisible: isVisible,
                scrollPosition: scrollPosition,
                bottomPadding: bottomPadding,
                systemImage: systemImage,
                accessibilityLabel: accessibilityLabel,
                accessibilityIdentifier: accessibilityIdentifier,
                isAnimated: isAnimated,
                onBeforeScrollToBottom: onBeforeScrollToBottom
            )
        )
    }
}
