import SwiftUI

/// Supported iOS design language tiers resolved at runtime.
/// Adding future OS generations (e.g. `ios27...`) only requires adding a case here and
/// updating `AntigravityDesignProfile` / `AntigravitySurfaceModifier`, without editing feature screens.
public enum AntigravityIOSDesignLanguage: String, Sendable, Equatable {
    case ios27LiquidGlassDuo
    case ios26LiquidGlass
    case ios18Standard
}

/// Version- and accessibility-adaptive UI capability profile injected into SwiftUI `Environment`.
public struct AntigravityDesignProfile: Sendable, Equatable {
    public let designLanguage: AntigravityIOSDesignLanguage
    public let reduceMotion: Bool
    public let reduceTransparency: Bool

    public init(
        designLanguage: AntigravityIOSDesignLanguage,
        reduceMotion: Bool = false,
        reduceTransparency: Bool = false
    ) {
        self.designLanguage = designLanguage
        self.reduceMotion = reduceMotion
        self.reduceTransparency = reduceTransparency
    }

    /// Resolves the active iOS design language for the current runtime OS and accessibility settings.
    public static func current(
        reduceMotion: Bool = false,
        reduceTransparency: Bool = false
    ) -> AntigravityDesignProfile {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if #available(iOS 27.0, *) {
            return AntigravityDesignProfile(
                designLanguage: .ios27LiquidGlassDuo,
                reduceMotion: reduceMotion,
                reduceTransparency: reduceTransparency
            )
        }
        #endif
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            return AntigravityDesignProfile(
                designLanguage: .ios26LiquidGlass,
                reduceMotion: reduceMotion,
                reduceTransparency: reduceTransparency
            )
        }
        #endif
        return AntigravityDesignProfile(
            designLanguage: .ios18Standard,
            reduceMotion: reduceMotion,
            reduceTransparency: reduceTransparency
        )
    }

    /// Whether floating chrome and navigation controls should render native iOS 26+ Liquid Glass.
    public var usesLiquidGlass: Bool {
        (designLanguage == .ios26LiquidGlass || designLanguage == .ios27LiquidGlassDuo) && !reduceTransparency
    }

    /// Whether partial-detent modal sheets should let iOS 26 apply its native floating Liquid Glass
    /// backdrop instead of overriding `.presentationBackground(...)` with a solid color.
    public var usesNativeGlassSheetBackdrop: Bool {
        usesLiquidGlass
    }

    public var sheetCornerRadius: CGFloat {
        AntigravityTheme.sheetCornerRadiusPt
    }

    /// Full-height edge-to-edge straight trailing edge (`0pt`) per iPhone HIG sidebar conventions,
    /// avoiding safe-area clipping gaps below the Status Bar / Dynamic Island and above the Home Indicator.
    public var drawerTrailingCornerRadius: CGFloat {
        0.0
    }

    /// Adaptive drawer dimming scrim opacity (`0.24` light / `0.54` dark) keeping Light Mode airy
    /// and status-bar legibility crisp while preserving clear depth separation in Dark Mode.
    public func drawerScrimOpacity(for colorScheme: ColorScheme) -> Double {
        colorScheme == .dark ? 0.54 : 0.24
    }

    /// Adaptive directional shadow opacity cast along the full-height sidebar drawer trailing edge.
    public func drawerShadowOpacity(for colorScheme: ColorScheme) -> Double {
        colorScheme == .dark ? 0.44 : 0.14
    }

    public var drawerBackgroundParallaxPt: CGFloat {
        reduceMotion ? 0.0 : 20.0
    }
}

private struct AntigravityDesignProfileKey: EnvironmentKey {
    static let defaultValue: AntigravityDesignProfile = .current()
}

public extension EnvironmentValues {
    var antigravityDesignProfile: AntigravityDesignProfile {
        get { self[AntigravityDesignProfileKey.self] }
        set { self[AntigravityDesignProfileKey.self] = newValue }
    }
}

/// Automatically binds `EnvironmentValues.antigravityDesignProfile` to live accessibility preferences.
public struct AntigravityDesignProfileProviderModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    public init() {}

    public func body(content: Content) -> some View {
        content.environment(
            \.antigravityDesignProfile,
            .current(
                reduceMotion: reduceMotion,
                reduceTransparency: reduceTransparency
            )
        )
    }
}

/// Semantic surface roles separating the floating functional/navigation layer (eligible for
/// Liquid Glass on iOS 26+) from the content layer (kept legible on solid grouped surfaces).
public enum AntigravitySurfaceRole: Sendable, Equatable {
    /// Floating toolbars, back buttons, pill controls, and detached chrome above content.
    case floatingChrome
    /// Modal sheet or drawer container surface.
    case sheetContainer
    /// Standard grouped content cards (messages, settings sections, model groups).
    case contentCard
    /// Elevated inner controls such as search inputs or secondary pills.
    case elevatedControl
    /// Active segmented control slot or highlighted selection pill.
    case selectionSlot
}

public struct AntigravityAdaptiveSurfaceModifier<SurfaceShape: InsettableShape>: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.antigravityDesignProfile) private var profile

    public var role: AntigravitySurfaceRole
    public var shape: SurfaceShape
    public var isInteractive: Bool
    public var isHighlighted: Bool

    public init(
        role: AntigravitySurfaceRole,
        shape: SurfaceShape,
        isInteractive: Bool = false,
        isHighlighted: Bool = false
    ) {
        self.role = role
        self.shape = shape
        self.isInteractive = isInteractive
        self.isHighlighted = isHighlighted
    }

    public func body(content: Content) -> some View {
        switch role {
        case .floatingChrome:
            content.antigravityLiquidGlass(in: shape, isInteractive: isInteractive)

        case .sheetContainer:
            if profile.usesLiquidGlass {
                content
                    .background(
                        shape.fill(.regularMaterial)
                            .overlay(shape.fill(AntigravityTheme.surfaceSheet.opacity(colorScheme == .dark ? 0.68 : 0.76)))
                    )
                    .overlay(shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
            } else if profile.reduceTransparency {
                content
                    .background(shape.fill(AntigravityTheme.surfaceSheet))
                    .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
            } else {
                content
                    .background(
                        shape.fill(.ultraThinMaterial)
                            .overlay(shape.fill(AntigravityTheme.surfaceSheet.opacity(colorScheme == .dark ? 0.88 : 0.90)))
                    )
                    .overlay(shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
            }

        case .contentCard:
            let borderColor = isHighlighted
                ? AntigravityTheme.accentPeriwinkle.opacity(colorScheme == .dark ? 0.55 : 0.65)
                : AntigravityTheme.cardBorder
            content
                .background(shape.fill(AntigravityTheme.surfaceCard))
                .overlay(shape.strokeBorder(borderColor, lineWidth: isHighlighted ? 1.5 : 1))

        case .elevatedControl:
            content
                .background(shape.fill(AntigravityTheme.surfaceElevated))
                .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))

        case .selectionSlot:
            content
                .background(shape.fill(AntigravityTheme.surfaceActiveTabSlot))
                .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                .shadow(
                    color: colorScheme == .light ? Color.black.opacity(0.08) : Color.clear,
                    radius: colorScheme == .light ? 4 : 0,
                    x: 0,
                    y: colorScheme == .light ? 1 : 0
                )
        }
    }
}

public extension View {
    /// Installs the live version- and accessibility-adaptive `AntigravityDesignProfile` in the environment.
    func antigravityDesignProfileAuto() -> some View {
        modifier(AntigravityDesignProfileProviderModifier())
    }

    /// Applies a semantic surface role adapted to the active OS design language and accessibility mode.
    func antigravitySurface<S: InsettableShape>(
        _ role: AntigravitySurfaceRole,
        in shape: S,
        isInteractive: Bool = false,
        isHighlighted: Bool = false
    ) -> some View {
        modifier(
            AntigravityAdaptiveSurfaceModifier(
                role: role,
                shape: shape,
                isInteractive: isInteractive,
                isHighlighted: isHighlighted
            )
        )
    }
}
