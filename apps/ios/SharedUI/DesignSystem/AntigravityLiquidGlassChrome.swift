import SwiftUI

/// Groups sibling Liquid Glass controls inside iOS 26 `GlassEffectContainer` so optical lensing
/// and spacing harmonize natively, falling back transparently on iOS 18–25.
public struct AntigravityGlassEffectGroup<Content: View>: View {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var spacing: CGFloat
    private let content: Content

    public init(spacing: CGFloat = 10, @ViewBuilder content: () -> Content) {
        self.spacing = spacing
        self.content = content()
    }

    public var body: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            GlassEffectContainer(spacing: spacing) {
                content
            }
        } else {
            content
        }
        #else
        content
        #endif
    }
}

/// Applies native iOS 26 Liquid Glass sheet presentation without painting an opaque slab over the
/// system glass sheet, with an adaptive `.ultraThinMaterial` fallback on iOS 18–25 and a solid
/// surface fallback when Reduce Transparency is enabled.
public struct AntigravityLiquidGlassSheetPresentationModifier: ViewModifier {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var detents: Set<PresentationDetent>
    public var dragIndicator: Visibility

    public init(
        detents: Set<PresentationDetent> = [.medium, .large],
        dragIndicator: Visibility = .visible
    ) {
        self.detents = detents
        self.dragIndicator = dragIndicator
    }

    public func body(content: Content) -> some View {
        let base = content
            .presentationDetents(detents)
            .presentationDragIndicator(dragIndicator)

        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            // Leave presentationBackground & corner radius native so iOS 26 renders true
            // Liquid Glass sheet translucency and concentric display-matched bezels.
            base
        } else if reduceTransparency {
            base
                .presentationCornerRadius(AntigravityTheme.sheetCornerRadiusPt)
                .presentationBackground(AntigravityTheme.surfaceSheet)
        } else {
            base
                .presentationCornerRadius(AntigravityTheme.sheetCornerRadiusPt)
                .presentationBackground(.ultraThinMaterial)
        }
        #else
        if reduceTransparency {
            base
                .presentationCornerRadius(AntigravityTheme.sheetCornerRadiusPt)
                .presentationBackground(AntigravityTheme.surfaceSheet)
        } else {
            base
                .presentationCornerRadius(AntigravityTheme.sheetCornerRadiusPt)
                .presentationBackground(.ultraThinMaterial)
        }
        #endif
    }
}

/// Provides a transparent root background inside native Liquid Glass sheets so system glass
/// shines through cleanly, falling back to `AntigravityTheme.surfaceSheet` only when Reduce
/// Transparency is enabled or when rendered outside a native `.sheet`.
public struct AntigravityLiquidGlassSheetSurfaceModifier: ViewModifier {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var isPresentedAsNativeSheet: Bool

    public init(isPresentedAsNativeSheet: Bool = true) {
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
    }

    public func body(content: Content) -> some View {
        if isPresentedAsNativeSheet && !reduceTransparency {
            content
                .background(Color.clear)
        } else {
            content
                .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        }
    }
}

/// Translucent grouped section container designed to sit atop a Liquid Glass sheet without heavy
/// opaque card borders, preserving clear visual hierarchy in both Dark and Light modes.
public struct AntigravityGlassSheetCardModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var cornerRadius: CGFloat

    public init(cornerRadius: CGFloat = 20) {
        self.cornerRadius = cornerRadius
    }

    public func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        if reduceTransparency {
            content
                .background(AntigravityTheme.surfaceSheetGroup, in: shape)
                .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
        } else {
            let fill: Color = colorScheme == .dark
                ? Color.white.opacity(0.075)
                : Color.white.opacity(0.76)
            let hairline: Color = colorScheme == .dark
                ? Color.white.opacity(0.11)
                : Color.black.opacity(0.06)

            content
                .background(fill, in: shape)
                .overlay(shape.strokeBorder(hairline, lineWidth: 0.75))
        }
    }
}

/// Reusable circular Liquid Glass icon action button (`xmark`, `checkmark`, `arrow.clockwise`)
/// matching iOS 26 HIG sheet header and search dismissal controls (`44×44pt` touch target).
public struct AntigravityGlassIconButton: View {
    public var systemImage: String
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var glassTint: Color?
    public var isLoading: Bool
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        systemImage: String,
        diameter: CGFloat = 36,
        iconSize: CGFloat = 14,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        glassTint: Color? = nil,
        isLoading: Bool = false,
        accessibilityLabel: String,
        accessibilityIdentifier: String,
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.iconTint = iconTint
        self.glassTint = glassTint
        self.isLoading = isLoading
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            Group {
                if isLoading {
                    ProgressView()
                        .controlSize(.small)
                        .tint(iconTint)
                } else {
                    Image(systemName: systemImage)
                        .font(.system(size: iconSize, weight: iconWeight))
                        .foregroundStyle(iconTint)
                }
            }
            .frame(width: diameter, height: diameter)
            .antigravityLiquidGlass(in: Circle(), isInteractive: true, tint: glassTint)
            .frame(
                minWidth: AntigravityTheme.minTouchTargetPt,
                minHeight: AntigravityTheme.minTouchTargetPt
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Reusable capsule Liquid Glass action pill button for sheet headers (`Done`, `Reset`, `< Model`)
/// with native iOS 26 Liquid Glass optics and guaranteed `44pt` touch height.
public struct AntigravityGlassCapsuleButton: View {
    public var title: String
    public var leadingSystemImage: String?
    public var foregroundColor: Color
    public var glassTint: Color?
    public var height: CGFloat
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        title: String,
        leadingSystemImage: String? = nil,
        foregroundColor: Color = AntigravityTheme.inkReading,
        glassTint: Color? = nil,
        height: CGFloat = 36,
        accessibilityIdentifier: String,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.leadingSystemImage = leadingSystemImage
        self.foregroundColor = foregroundColor
        self.glassTint = glassTint
        self.height = height
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if let leadingSystemImage {
                    Image(systemName: leadingSystemImage)
                        .font(.system(size: 13.5, weight: .semibold))
                        .flipsForRightToLeftLayoutDirection(true)
                }
                Text(title)
                    .font(.system(size: 15, weight: .semibold))
                    .lineLimit(1)
            }
            .foregroundStyle(foregroundColor)
            .padding(.leading, leadingSystemImage != nil ? 11 : 14)
            .padding(.trailing, 14)
            .frame(height: height)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true, tint: glassTint)
            .frame(minHeight: AntigravityTheme.minTouchTargetPt)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Authentic iOS 26 Capsule Liquid Glass Search Field with clear affordance and optional detached
/// floating circular Liquid Glass dismiss (`xmark`) button inside a unified `GlassEffectContainer`.
public struct AntigravityLiquidGlassSearchField: View {
    @Binding public var text: String
    public var placeholder: String
    public var inputAccessibilityIdentifier: String
    public var clearAccessibilityLabel: String
    public var dismissAccessibilityLabel: String?
    public var dismissAccessibilityIdentifier: String?
    public var onDismiss: (() -> Void)?

    public init(
        text: Binding<String>,
        placeholder: String,
        inputAccessibilityIdentifier: String,
        clearAccessibilityLabel: String = "Clear search",
        dismissAccessibilityLabel: String? = nil,
        dismissAccessibilityIdentifier: String? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self._text = text
        self.placeholder = placeholder
        self.inputAccessibilityIdentifier = inputAccessibilityIdentifier
        self.clearAccessibilityLabel = clearAccessibilityLabel
        self.dismissAccessibilityLabel = dismissAccessibilityLabel
        self.dismissAccessibilityIdentifier = dismissAccessibilityIdentifier
        self.onDismiss = onDismiss
    }

    public var body: some View {
        AntigravityGlassEffectGroup(spacing: 10) {
            HStack(spacing: 10) {
                HStack(spacing: 9) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 15.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(placeholder, text: $text)
                        .font(.system(size: 16))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                        .submitLabel(.search)
                        .accessibilityIdentifier(inputAccessibilityIdentifier)

                    if !text.isEmpty {
                        Button {
                            text = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .frame(width: 28, height: 28)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(clearAccessibilityLabel)
                    }
                }
                .padding(.horizontal, 14)
                .frame(height: 44)
                .antigravityLiquidGlass(in: Capsule(), isInteractive: true)

                if let onDismiss {
                    AntigravityGlassIconButton(
                        systemImage: "xmark",
                        diameter: 40,
                        iconSize: 14.5,
                        iconWeight: .semibold,
                        iconTint: AntigravityTheme.inkReading,
                        accessibilityLabel: dismissAccessibilityLabel ?? "Close",
                        accessibilityIdentifier: dismissAccessibilityIdentifier ?? "btn-dismiss-search",
                        action: onDismiss
                    )
                }
            }
        }
    }
}

public extension View {
    /// Applies native iOS 26 Liquid Glass sheet presentation with iOS 18–25 `.ultraThinMaterial`
    /// fallback and solid fallback when Reduce Transparency is enabled.
    func antigravityLiquidGlassSheet(
        detents: Set<PresentationDetent> = [.medium, .large],
        dragIndicator: Visibility = .visible
    ) -> some View {
        modifier(
            AntigravityLiquidGlassSheetPresentationModifier(
                detents: detents,
                dragIndicator: dragIndicator
            )
        )
    }

    /// Keeps native Liquid Glass sheet backgrounds transparent so system refraction shines through.
    func antigravityLiquidGlassSheetSurface(isNativeSheet: Bool = true) -> some View {
        modifier(AntigravityLiquidGlassSheetSurfaceModifier(isPresentedAsNativeSheet: isNativeSheet))
    }

    /// Translucent grouped section surface harmonized for Liquid Glass sheets.
    func antigravityGlassSheetCard(cornerRadius: CGFloat = 20) -> some View {
        modifier(AntigravityGlassSheetCardModifier(cornerRadius: cornerRadius))
    }

    /// Applies floating Liquid Glass styling for anchored popovers and autocomplete menus.
    func antigravityLiquidGlassPopover(cornerRadius: CGFloat = 24) -> some View {
        antigravityLiquidGlass(
            in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous),
            isInteractive: false
        )
    }

    /// Applies native iOS 26 soft vertical scroll-edge blur beneath floating Liquid Glass headers/footers.
    @ViewBuilder
    func antigravitySoftVerticalScrollEdges() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.scrollEdgeEffectStyle(.soft, for: .vertical)
        } else {
            self
        }
        #else
        self
        #endif
    }
}
