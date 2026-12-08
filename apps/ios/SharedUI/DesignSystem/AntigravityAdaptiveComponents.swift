import SwiftUI

/// Reusable tactile press-feedback button style replacing flat `.buttonStyle(.plain)` on cards,
/// pills, and primary controls with subtle iOS spring compression and release rebound.
public struct AntigravityTactileButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var pressedScale: CGFloat
    public var pressedOpacity: Double

    public init(pressedScale: CGFloat = 0.97, pressedOpacity: Double = 0.88) {
        self.pressedScale = pressedScale
        self.pressedOpacity = pressedOpacity
    }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? pressedScale : 1.0)
            .opacity(configuration.isPressed ? pressedOpacity : 1.0)
            .animation(
                AntigravityMotion.pressFeedback(reduceMotion: reduceMotion),
                value: configuration.isPressed
            )
    }
}

/// Version-adaptive modal sheet presentation modifier:
/// - **iOS 26+ (`Liquid Glass`)**: Preserves Apple's native floating inset Liquid Glass sheet
///   background at partial detents (which automatically transitions to opaque at `.large`).
/// - **iOS 18–25 / Reduce Transparency**: Applies clean rounded sheet geometry with an adaptive
///   frosted or solid fallback surface.
public struct AntigravityAdaptiveSheetModifier: ViewModifier {
    @Environment(\.antigravityDesignProfile) private var profile

    public var detents: Set<PresentationDetent>
    public var cornerRadius: CGFloat
    public var dragIndicator: Visibility
    public var fallbackBackground: Color
    public var disableDuoVerticalBar: Bool
    public var duoPlacement: AntigravityDuoSheetPlacement

    public init(
        detents: Set<PresentationDetent>,
        cornerRadius: CGFloat = AntigravityTheme.sheetCornerRadiusPt,
        dragIndicator: Visibility = .visible,
        fallbackBackground: Color = AntigravityTheme.surfaceSheet,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) {
        self.detents = detents
        self.cornerRadius = cornerRadius
        self.dragIndicator = dragIndicator
        self.fallbackBackground = fallbackBackground
        self.disableDuoVerticalBar = disableDuoVerticalBar
        self.duoPlacement = duoPlacement
    }

    public func body(content: Content) -> some View {
        let base = content
            .presentationDetents(detents)
            .presentationDragIndicator(dragIndicator)
            .presentationCornerRadius(cornerRadius)
            .antigravityDuoSheetBehavior(
                disableVerticalBar: disableDuoVerticalBar,
                placement: duoPlacement
            )

        if profile.usesNativeGlassSheetBackdrop {
            base
        } else if profile.reduceTransparency {
            base.presentationBackground(fallbackBackground)
        } else {
            base.presentationBackground {
                ZStack {
                    Rectangle().fill(.ultraThinMaterial)
                    fallbackBackground.opacity(0.86)
                }
            }
        }
    }
}

public extension View {
    /// Applies PocketAntigravity's version-adaptive native sheet styling (Liquid Glass on iOS 26+,
    /// frosted translucent sheet on iOS 18–25, solid surface when Reduce Transparency is enabled).
    func antigravityAdaptiveSheet(
        detents: Set<PresentationDetent> = [.medium, .large],
        cornerRadius: CGFloat = AntigravityTheme.sheetCornerRadiusPt,
        dragIndicator: Visibility = .visible,
        fallbackBackground: Color = AntigravityTheme.surfaceSheet,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) -> some View {
        modifier(
            AntigravityAdaptiveSheetModifier(
                detents: detents,
                cornerRadius: cornerRadius,
                dragIndicator: dragIndicator,
                fallbackBackground: fallbackBackground,
                disableDuoVerticalBar: disableDuoVerticalBar,
                duoPlacement: duoPlacement
            )
        )
    }

    /// Adaptive inner background for native modal sheets: stays transparent on iOS 26+ so the
    /// system's Liquid Glass sheet surface shines through, and falls back to `fallbackColor`
    /// on iOS 18–25 or non-sheet preview contexts.
    @ViewBuilder
    func antigravitySheetContentBackground(
        isPresentedAsNativeSheet: Bool,
        fallbackColor: Color = AntigravityTheme.surfaceSheet
    ) -> some View {
        modifier(
            AntigravitySheetContentBackgroundModifier(
                isPresentedAsNativeSheet: isPresentedAsNativeSheet,
                fallbackColor: fallbackColor
            )
        )
    }
}

private struct AntigravitySheetContentBackgroundModifier: ViewModifier {
    @Environment(\.antigravityDesignProfile) private var profile
    var isPresentedAsNativeSheet: Bool
    var fallbackColor: Color

    func body(content: Content) -> some View {
        if isPresentedAsNativeSheet && profile.usesNativeGlassSheetBackdrop {
            content.background(Color.clear)
        } else {
            content.background(fallbackColor.ignoresSafeArea())
        }
    }
}

/// Reusable sliding-pill segmented control driven by `matchedGeometryEffect` and
/// `AntigravityMotion.selectionPill`, with automatic haptic selection feedback.
public struct AntigravitySegmentedPill<Option: Hashable>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var pillNamespace

    public let options: [Option]
    public let selected: Option
    public let minItemHeight: CGFloat
    public let trackBackground: Color
    public let cornerRadius: CGFloat
    public let label: (Option) -> String
    public let accessibilityId: (Option) -> String
    public let onSelect: (Option) -> Void

    public init(
        options: [Option],
        selected: Option,
        minItemHeight: CGFloat = 34,
        trackBackground: Color = AntigravityTheme.surfaceObsidian,
        cornerRadius: CGFloat = 13,
        label: @escaping (Option) -> String,
        accessibilityId: @escaping (Option) -> String,
        onSelect: @escaping (Option) -> Void
    ) {
        self.options = options
        self.selected = selected
        self.minItemHeight = minItemHeight
        self.trackBackground = trackBackground
        self.cornerRadius = cornerRadius
        self.label = label
        self.accessibilityId = accessibilityId
        self.onSelect = onSelect
    }

    public var body: some View {
        HStack(spacing: 4) {
            ForEach(options, id: \.self) { option in
                let isSelected = (option == selected)
                Button {
                    guard option != selected else { return }
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        onSelect(option)
                    }
                } label: {
                    Text(label(option))
                        .font(.system(size: 13.5, weight: isSelected ? .semibold : .regular))
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(maxWidth: .infinity, minHeight: minItemHeight)
                        .background {
                            if isSelected {
                                RoundedRectangle(cornerRadius: max(8, cornerRadius - 3), style: .continuous)
                                    .fill(AntigravityTheme.surfaceActiveTabSlot)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: max(8, cornerRadius - 3), style: .continuous)
                                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                    )
                                    .matchedGeometryEffect(id: "activeSegmentPill", in: pillNamespace)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(accessibilityId(option))
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .padding(4)
        .background(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(trackBackground)
        )
    }
}

/// Auto-dismissing floating notice toast positioned cleanly below top navigation bars so page
/// titles, back buttons, and header actions remain unobstructed.
///
/// - Uses version-adaptive floating chrome (iOS 26 Liquid Glass, iOS 18–25 frosted material, solid
///   accessible surface when Reduce Transparency is enabled).
/// - Stays visible long enough to read multi-line error/compatibility notices (`6.0s` by default),
///   then auto-dismisses cleanly while still supporting immediate tap-to-close or upward swipe.
public struct AntigravityTopNoticeBanner: View {
    public static let defaultAutoDismissSeconds: Double = 6.0
    public static let defaultTopBarClearancePt: CGFloat = 60.0

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dragOffsetY: CGFloat = 0

    public var message: String
    public var revision: UInt64
    public var autoDismissSeconds: Double
    public var dismissAccessibilityLabel: String
    public var onDismiss: () -> Void
    public var onAutoDismiss: (UInt64) -> Void

    public init(
        message: String,
        revision: UInt64,
        autoDismissSeconds: Double = AntigravityTopNoticeBanner.defaultAutoDismissSeconds,
        dismissAccessibilityLabel: String = "Dismiss",
        onDismiss: @escaping () -> Void,
        onAutoDismiss: ((UInt64) -> Void)? = nil
    ) {
        self.message = message
        self.revision = revision
        self.autoDismissSeconds = autoDismissSeconds
        self.dismissAccessibilityLabel = dismissAccessibilityLabel
        self.onDismiss = onDismiss
        self.onAutoDismiss = onAutoDismiss ?? { _ in onDismiss() }
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: 16, style: .continuous)
        let borderOpacity: Double = colorScheme == .dark ? 0.42 : 0.48

        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(AntigravityTheme.statusWaiting)
                .padding(.top, 1)
                .accessibilityHidden(true)

            Text(message)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)

            Spacer(minLength: 4)

            Button {
                AntigravityHaptics.softImpact()
                onDismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 28, height: 28)
                    .contentShape(Circle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.90, pressedOpacity: 0.78))
            .accessibilityLabel(dismissAccessibilityLabel)
            .accessibilityIdentifier("btn-dismiss-compat-notice")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .antigravitySurface(.floatingChrome, in: shape)
        .overlay(
            shape
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(borderOpacity), lineWidth: 1)
        )
        .offset(y: dragOffsetY)
        .gesture(
            DragGesture(minimumDistance: 8)
                .onChanged { value in
                    let dy = value.translation.height
                    if dy < 0 {
                        dragOffsetY = dy
                    } else {
                        dragOffsetY = min(12, dy * 0.25)
                    }
                }
                .onEnded { value in
                    let shouldDismiss = value.translation.height < -24
                        || value.predictedEndTranslation.height < -48
                    if shouldDismiss {
                        AntigravityHaptics.softImpact()
                        onDismiss()
                    } else {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            dragOffsetY = 0
                        }
                    }
                }
        )
        .onChange(of: revision) { _, _ in
            dragOffsetY = 0
        }
        .task(id: revision) {
            let targetRevision = revision
            guard autoDismissSeconds > 0 else { return }
            try? await Task.sleep(for: .seconds(autoDismissSeconds))
            guard !Task.isCancelled else { return }
            onAutoDismiss(targetRevision)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-compatibility-notice")
    }
}
