import SwiftUI

/// Tactile press-feedback style for pre-iOS 26 frosted-glass controls while letting native iOS 26
/// `.glassEffect(.regular.interactive(), in:)` drive fluid lensing and highlight motion natively.
private struct AntigravityLiquidGlassPressButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func makeBody(configuration: Configuration) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            configuration.label
        } else {
            fallbackStyledLabel(configuration)
        }
        #else
        fallbackStyledLabel(configuration)
        #endif
    }

    private func fallbackStyledLabel(_ configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.94 : 1.0)
            .opacity(configuration.isPressed ? 0.84 : 1.0)
            .animation(.spring(response: 0.22, dampingFraction: 0.78), value: configuration.isPressed)
    }
}

/// Reusable iOS Liquid Glass back navigation button for pushed secondary screens.
///
/// - **Default (`title == nil`)**: Renders a native iOS 26 circular Liquid Glass button (`40×40pt`
///   glass surface inside a `44×44pt` minimum touch target) with an optically centered RTL-aware
///   `chevron.left` glyph.
/// - **Titled (`title != nil`)**: Renders a matching Liquid Glass `Capsule` pill containing
///   `chevron.left` and the provided short label.
/// - Automatically uses native `.glassEffect(.regular.interactive(), in:)` on iOS 26+, an adaptive
///   specular frosted-glass fallback on iOS 18–25, and an accessible solid surface when Reduce
///   Transparency is enabled.
public struct AntigravityBackButton: View {
    @Environment(\.layoutDirection) private var layoutDirection

    public var title: String?
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        title: String? = nil,
        diameter: CGFloat = 40,
        iconSize: CGFloat = 16.5,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        accessibilityLabel: String = "Back",
        accessibilityIdentifier: String = "btn-back",
        action: @escaping () -> Void
    ) {
        self.title = title
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.iconTint = iconTint
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    private var trimmedTitle: String? {
        guard let raw = title?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        return raw
    }

    public var body: some View {
        Button(action: action) {
            Group {
                if let labelText = trimmedTitle {
                    HStack(spacing: 4) {
                        Image(systemName: "chevron.left")
                            .font(.system(size: max(13, iconSize - 1.0), weight: iconWeight))
                            .flipsForRightToLeftLayoutDirection(true)
                        Text(labelText)
                            .font(.system(size: 15.5, weight: .medium))
                            .lineLimit(1)
                    }
                    .foregroundStyle(iconTint)
                    .padding(.leading, 11)
                    .padding(.trailing, 14)
                    .frame(minHeight: diameter)
                    .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
                } else {
                    Image(systemName: "chevron.left")
                        .font(.system(size: iconSize, weight: iconWeight))
                        .flipsForRightToLeftLayoutDirection(true)
                        .offset(x: layoutDirection == .rightToLeft ? 0.5 : -0.5)
                        .foregroundStyle(iconTint)
                        .frame(width: diameter, height: diameter)
                        .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                }
            }
            .frame(
                minWidth: AntigravityTheme.minTouchTargetPt,
                minHeight: AntigravityTheme.minTouchTargetPt,
                alignment: .leading
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityLiquidGlassPressButtonStyle())
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Reusable floating top navigation bar for large-title scrolling secondary screens.
///
/// Mount inside `.safeAreaInset(edge: .top, spacing: 0)` on a `ScrollView` so initial content sits
/// cleanly below the bar at rest while scrolling content glides underneath the Liquid Glass controls.
public struct AntigravityFloatingBackBar<Trailing: View>: View {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    public var backTitle: String?
    public var backAccessibilityLabel: String
    public var backAccessibilityIdentifier: String
    public var horizontalPadding: CGFloat
    public var onBack: () -> Void
    private let trailing: Trailing

    public init(
        backTitle: String? = nil,
        backAccessibilityLabel: String = "Back",
        backAccessibilityIdentifier: String = "btn-back",
        horizontalPadding: CGFloat = 16,
        onBack: @escaping () -> Void,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.backTitle = backTitle
        self.backAccessibilityLabel = backAccessibilityLabel
        self.backAccessibilityIdentifier = backAccessibilityIdentifier
        self.horizontalPadding = horizontalPadding
        self.onBack = onBack
        self.trailing = trailing()
    }

    public var body: some View {
        if !duoLayout.usesVerticalSystemBar {
            HStack(spacing: 12) {
                AntigravityBackButton(
                    title: backTitle,
                    accessibilityLabel: backAccessibilityLabel,
                    accessibilityIdentifier: backAccessibilityIdentifier,
                    action: onBack
                )

                Spacer(minLength: 8)

                trailing
            }
            .padding(.horizontal, horizontalPadding)
            .padding(.top, 4)
            .padding(.bottom, 6)
            .background {
                topLegibilityScrim
                    .ignoresSafeArea(edges: .top)
                    .allowsHitTesting(false)
            }
        }
    }

    @ViewBuilder
    private var topLegibilityScrim: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            // Subtle status-bar fade while allowing scrolling content to refract through Liquid Glass.
            LinearGradient(
                stops: [
                    .init(color: AntigravityTheme.canvasObsidian.opacity(0.65), location: 0.0),
                    .init(color: AntigravityTheme.canvasObsidian.opacity(0.0), location: 1.0)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        } else {
            legacyTopScrim
        }
        #else
        legacyTopScrim
        #endif
    }

    private var legacyTopScrim: some View {
        LinearGradient(
            stops: [
                .init(color: AntigravityTheme.canvasObsidian.opacity(0.94), location: 0.0),
                .init(color: AntigravityTheme.canvasObsidian.opacity(0.72), location: 0.65),
                .init(color: AntigravityTheme.canvasObsidian.opacity(0.0), location: 1.0)
            ],
            startPoint: .top,
            endPoint: .bottom
        )
    }
}

public extension AntigravityFloatingBackBar where Trailing == EmptyView {
    init(
        backTitle: String? = nil,
        backAccessibilityLabel: String = "Back",
        backAccessibilityIdentifier: String = "btn-back",
        horizontalPadding: CGFloat = 16,
        onBack: @escaping () -> Void
    ) {
        self.init(
            backTitle: backTitle,
            backAccessibilityLabel: backAccessibilityLabel,
            backAccessibilityIdentifier: backAccessibilityIdentifier,
            horizontalPadding: horizontalPadding,
            onBack: onBack,
            trailing: { EmptyView() }
        )
    }
}

public extension View {
    /// Applies native iOS 26 soft top scroll-edge blur beneath floating Liquid Glass chrome,
    /// leaving iOS 18–25 scroll views unchanged.
    @ViewBuilder
    func antigravitySoftTopScrollEdge() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.scrollEdgeEffectStyle(.soft, for: .top)
        } else {
            self
        }
        #else
        self
        #endif
    }
}
