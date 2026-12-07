import SwiftUI

/// Edge where iOS 27 presents vertical navigation, toolbar, and tab controls on iPhone Duo.
public enum AntigravityVerticalBarEdge: String, Sendable, Equatable {
    case none
    case leading
    case trailing
}

/// Preferred sheet placement on iPhone Duo's inner display (iOS 27+).
public enum AntigravityDuoSheetPlacement: String, Sendable, Equatable {
    case automatic
    case centered
    case leading
    case trailing
}

/// Live layout and hardware-pose profile injected into SwiftUI `Environment` so feature screens
/// adapt seamlessly across standard iPhones, iPhone Duo (outer/inner/folded/Split View), and
/// resizable windows without scattering `#available` or device-idiom checks.
///
/// Safe for inclusion in WidgetKit and Share extensions (zero `UIApplication.shared` usage).
public struct AntigravityDuoLayoutProfile: Sendable, Equatable {
    public let isRegularHorizontal: Bool
    public let isRegularVertical: Bool
    public let verticalBarEdge: AntigravityVerticalBarEdge
    public let hasActiveFoldDivision: Bool

    public init(
        isRegularHorizontal: Bool = false,
        isRegularVertical: Bool = true,
        verticalBarEdge: AntigravityVerticalBarEdge = .none,
        hasActiveFoldDivision: Bool = false
    ) {
        self.isRegularHorizontal = isRegularHorizontal
        self.isRegularVertical = isRegularVertical
        self.verticalBarEdge = verticalBarEdge
        self.hasActiveFoldDivision = hasActiveFoldDivision
    }

    public init(
        horizontalSizeClass: UserInterfaceSizeClass?,
        verticalSizeClass: UserInterfaceSizeClass?,
        verticalBarEdge: AntigravityVerticalBarEdge = .none,
        hasActiveFoldDivision: Bool = false
    ) {
        self.init(
            isRegularHorizontal: horizontalSizeClass == .regular,
            isRegularVertical: verticalSizeClass == .regular,
            verticalBarEdge: verticalBarEdge,
            hasActiveFoldDivision: hasActiveFoldDivision
        )
    }

    /// `true` on iPhone Duo's unfolded 7.6" inner display (`Regular × Regular`) and wide windows
    /// where a persistent sidebar + optional trailing inspector workbench is appropriate.
    public var isExpandedWorkbench: Bool {
        isRegularHorizontal
    }

    /// `true` when iOS 27 places navigation, toolbar, and tab controls vertically along a side edge
    /// (iPhone Duo outer display, unfolded landscape, and Split View multitasking).
    public var usesVerticalSystemBar: Bool {
        verticalBarEdge != .none
    }

    /// `true` when the folding hinge actively divides the inner display into two regions.
    public var isPartiallyFolded: Bool {
        hasActiveFoldDivision
    }

    /// Maximum readable width for chat transcripts, approval cards, and the docked composer on
    /// wide unfolded displays; unbounded on compact screens so standard iPhones stay full-bleed.
    public var readableContentMaxWidth: CGFloat {
        isExpandedWorkbench ? 720.0 : .infinity
    }

    /// Sidebar column width bounds when docked persistently in `NavigationSplitView`.
    public var sidebarMinWidth: CGFloat { 220.0 }
    public var sidebarIdealWidth: CGFloat { 248.0 }
    public var sidebarMaxWidth: CGFloat { 276.0 }

    /// Trailing Inspector column width bounds (Implementation Plan / Turn Diff).
    public var inspectorMinWidth: CGFloat { 260.0 }
    public var inspectorIdealWidth: CGFloat { 300.0 }
    public var inspectorMaxWidth: CGFloat { 340.0 }
}

private struct AntigravityDuoLayoutProfileKey: EnvironmentKey {
    static let defaultValue = AntigravityDuoLayoutProfile()
}

public extension EnvironmentValues {
    var antigravityDuoLayoutProfile: AntigravityDuoLayoutProfile {
        get { self[AntigravityDuoLayoutProfileKey.self] }
        set { self[AntigravityDuoLayoutProfileKey.self] = newValue }
    }
}

/// Automatically populates `EnvironmentValues.antigravityDuoLayoutProfile` from SwiftUI size classes
/// and (when built with the iOS 27 SDK) the system `toolbarVerticalEdge` environment value.
public struct AntigravityDuoLayoutProfileProviderModifier: ViewModifier {
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.verticalSizeClass) private var verticalSizeClass

    public init() {}

    public func body(content: Content) -> some View {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if #available(iOS 27.1, *) {
            content.modifier(
                AntigravityDuoIOS27LayoutProfileProviderModifier(
                    horizontalSizeClass: horizontalSizeClass,
                    verticalSizeClass: verticalSizeClass
                )
            )
        } else {
            content.environment(
                \.antigravityDuoLayoutProfile,
                AntigravityDuoLayoutProfile(
                    horizontalSizeClass: horizontalSizeClass,
                    verticalSizeClass: verticalSizeClass,
                    verticalBarEdge: .none
                )
            )
        }
        #else
        content.environment(
            \.antigravityDuoLayoutProfile,
            AntigravityDuoLayoutProfile(
                horizontalSizeClass: horizontalSizeClass,
                verticalSizeClass: verticalSizeClass,
                verticalBarEdge: .none
            )
        )
        #endif
    }
}

#if ANTIGRAVITY_IOS27_SDK && os(iOS)
@available(iOS 27.1, *)
private struct AntigravityDuoIOS27LayoutProfileProviderModifier: ViewModifier {
    let horizontalSizeClass: UserInterfaceSizeClass?
    let verticalSizeClass: UserInterfaceSizeClass?
    @Environment(\.toolbarVerticalEdge) private var systemToolbarVerticalEdge
    @State private var isHingePartiallyOpen: Bool = false

    private var resolvedVerticalBarEdge: AntigravityVerticalBarEdge {
        guard let edge = systemToolbarVerticalEdge else { return .none }
        switch edge {
        case .leading:
            return .leading
        case .trailing:
            return .trailing
        }
    }

    func body(content: Content) -> some View {
        content
            .environment(
                \.antigravityDuoLayoutProfile,
                AntigravityDuoLayoutProfile(
                    horizontalSizeClass: horizontalSizeClass,
                    verticalSizeClass: verticalSizeClass,
                    verticalBarEdge: resolvedVerticalBarEdge,
                    hasActiveFoldDivision: isHingePartiallyOpen && horizontalSizeClass == .regular
                )
            )
            .onHingeChange { _, newContext in
                let partiallyOpen = (newContext.hinge?.status == .partiallyOpen)
                if isHingePartiallyOpen != partiallyOpen {
                    isHingePartiallyOpen = partiallyOpen
                }
            }
    }
}
#endif

/// Constrains wide unfolded content to a comfortable reading measure while remaining completely
/// transparent (zero layout change) on compact iPhone screens.
public struct AntigravityReadableContentWidthModifier: ViewModifier {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    public var maxWidth: CGFloat

    public init(maxWidth: CGFloat = 720.0) {
        self.maxWidth = maxWidth
    }

    public func body(content: Content) -> some View {
        if duoLayout.isExpandedWorkbench {
            content
                .frame(maxWidth: maxWidth)
                .frame(maxWidth: .infinity, alignment: .center)
        } else {
            content
        }
    }
}

/// Applies iOS 27 iPhone Duo sheet presentation controls (`toolbarVerticalBehavior` and
/// `presentationPlacement`) when compiled with the iOS 27 SDK, while remaining a clean no-op
/// on iOS 18–26 and Xcode 16/26 toolchains.
public struct AntigravityDuoSheetBehaviorModifier: ViewModifier {
    public var disableVerticalBar: Bool
    public var placement: AntigravityDuoSheetPlacement

    public init(
        disableVerticalBar: Bool = true,
        placement: AntigravityDuoSheetPlacement = .automatic
    ) {
        self.disableVerticalBar = disableVerticalBar
        self.placement = placement
    }

    public func body(content: Content) -> some View {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        content
            .modifier(AntigravityDuoSheetVerticalBarModifier(disableVerticalBar: disableVerticalBar))
            .modifier(AntigravityDuoSheetPlacementModifier(placement: placement))
        #else
        content
        #endif
    }
}

#if ANTIGRAVITY_IOS27_SDK && os(iOS)
private struct AntigravityDuoSheetVerticalBarModifier: ViewModifier {
    let disableVerticalBar: Bool

    func body(content: Content) -> some View {
        if disableVerticalBar, #available(iOS 27.1, *) {
            content.toolbarVerticalBehavior(.disabled)
        } else {
            content
        }
    }
}

private struct AntigravityDuoSheetPlacementModifier: ViewModifier {
    let placement: AntigravityDuoSheetPlacement

    func body(content: Content) -> some View {
        if #available(iOS 27.0, *) {
            switch placement {
            case .automatic:
                content
            case .centered:
                content.presentationPlacement(.center)
            case .leading:
                content.presentationPlacement(.leading)
            case .trailing:
                content.presentationPlacement(.trailing)
            }
        } else {
            content
        }
    }
}
#endif

public extension View {
    /// Installs the live `AntigravityDuoLayoutProfile` into the SwiftUI environment.
    func antigravityDuoLayoutProfileAuto() -> some View {
        modifier(AntigravityDuoLayoutProfileProviderModifier())
    }

    /// Centers wide unfolded content within a readable measure (`720pt` default) while leaving
    /// compact iPhone layouts untouched.
    func antigravityReadableContentWidth(maxWidth: CGFloat = 720.0) -> some View {
        modifier(AntigravityReadableContentWidthModifier(maxWidth: maxWidth))
    }

    /// Configures iPhone Duo sheet bar orientation and placement on iOS 27+, no-op on iOS 18–26.
    func antigravityDuoSheetBehavior(
        disableVerticalBar: Bool = true,
        placement: AntigravityDuoSheetPlacement = .automatic
    ) -> some View {
        modifier(
            AntigravityDuoSheetBehaviorModifier(
                disableVerticalBar: disableVerticalBar,
                placement: placement
            )
        )
    }

    /// Extends hero/background surfaces cleanly under iOS 27 vertical side bars when available.
    @ViewBuilder
    func antigravityDuoBackgroundExtension() -> some View {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if #available(iOS 27.0, *) {
            self.backgroundExtensionEffect()
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Keeps the system `NavigationBar` hidden on standard iPhones (iOS 18–26) and unfolded
    /// portrait Duo screens, while releasing it (`.visible`) when iOS 27's vertical control bar
    /// takes over navigation and toolbar items along the side edge.
    func antigravityDuoNavigationBarVisibility(
        hidesBackButtonWhenHorizontal: Bool = false
    ) -> some View {
        modifier(
            AntigravityDuoNavigationBarVisibilityModifier(
                hidesBackButtonWhenHorizontal: hidesBackButtonWhenHorizontal
            )
        )
    }
}

/// Priority for keeping an item visible on iPhone Duo's compact vertical toolbar (iOS 27+).
public enum AntigravityDuoToolbarPriority: String, Sendable, Equatable {
    case high
    case automatic
    case low
}

#if ANTIGRAVITY_IOS27_SDK && os(iOS)
@available(iOS 27.0, *)
private extension AntigravityDuoToolbarPriority {
    var systemVisibilityPriority: ToolbarItemVisibilityPriority {
        switch self {
        case .high: return .high
        case .automatic: return .automatic
        case .low: return .low
        }
    }
}
#endif

public extension ToolbarContent {
    /// Assigns an iOS 27 vertical toolbar compression priority (`visibilityPriority`) when built
    /// with the iOS 27 SDK, while remaining a clean no-op on Xcode 16/26 and iOS 18–26.
    @ToolbarContentBuilder
    func antigravityDuoToolbarVisibilityPriority(
        _ priority: AntigravityDuoToolbarPriority
    ) -> some ToolbarContent {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if #available(iOS 27.0, *) {
            self.visibilityPriority(priority.systemVisibilityPriority)
        } else {
            self
        }
        #else
        self
        #endif
    }
}

/// Conditionally reveals the system `NavigationBar` (and system Back button on pushed routes)
/// only when iOS 27's vertical control bar is active on iPhone Duo.
public struct AntigravityDuoNavigationBarVisibilityModifier: ViewModifier {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    public var hidesBackButtonWhenHorizontal: Bool

    public init(hidesBackButtonWhenHorizontal: Bool = false) {
        self.hidesBackButtonWhenHorizontal = hidesBackButtonWhenHorizontal
    }

    public func body(content: Content) -> some View {
        let showSystemBar = duoLayout.usesVerticalSystemBar
        if hidesBackButtonWhenHorizontal {
            content
                .toolbar(showSystemBar ? .visible : .hidden, for: .navigationBar)
                .navigationBarBackButtonHidden(!showSystemBar)
        } else {
            content
                .toolbar(showSystemBar ? .visible : .hidden, for: .navigationBar)
        }
    }
}

/// Half-folded layout container for chat transcript + bottom-docked composer/approval bar.
///
/// On all flat displays (standard iPhone, iPhone Duo outer display, and fully open inner display),
/// renders a standard `VStack(spacing: 0)` so the bottom-docked composer never overlaps the message
/// list. Only when iPhone Duo is actively half-folded (`duoLayout.isPartiallyFolded == true`) does
/// it hand off to SwiftUI's `ArrangementView(.split)` so the hinge cleanly separates transcript and
/// interactive controls.
public struct AntigravityDuoFoldedOverlayContainer<Primary: View, Overlay: View>: View {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    private let primary: () -> Primary
    private let overlay: () -> Overlay

    public init(
        @ViewBuilder primary: @escaping () -> Primary,
        @ViewBuilder overlay: @escaping () -> Overlay
    ) {
        self.primary = primary
        self.overlay = overlay
    }

    public var body: some View {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if duoLayout.isPartiallyFolded, #available(iOS 27.1, *) {
            ArrangementView {
                primary()
            } secondary: {
                overlay()
            }
            .arrangementViewStyle(.split)
        } else {
            VStack(spacing: 0) {
                primary()
                overlay()
            }
        }
        #else
        VStack(spacing: 0) {
            primary()
            overlay()
        }
        #endif
    }
}

/// Half-folded `.split` layout container for iPhone Duo (iOS 27.1+).
///
/// Places `primary` (read-only context, prompt, or code diff) on the upper side of the folding
/// hinge and `secondary` (interactive response / comment controls) on the lower side **only**
/// when the device is actively partially folded (`duoLayout.isPartiallyFolded`). On all flat
/// displays (standard iPhone, outer display, fully open inner display), renders `VStack(spacing: 0)`
/// so tall cards are never clipped into a 50/50 split.
public struct AntigravityDuoFoldedSplitContainer<Primary: View, Secondary: View>: View {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    private let primary: () -> Primary
    private let secondary: () -> Secondary

    public init(
        @ViewBuilder primary: @escaping () -> Primary,
        @ViewBuilder secondary: @escaping () -> Secondary
    ) {
        self.primary = primary
        self.secondary = secondary
    }

    public var body: some View {
        #if ANTIGRAVITY_IOS27_SDK && os(iOS)
        if duoLayout.isPartiallyFolded, #available(iOS 27.1, *) {
            ArrangementView {
                primary()
            } secondary: {
                secondary()
            }
            .arrangementViewStyle(.split)
        } else {
            VStack(spacing: 0) {
                primary()
                secondary()
            }
        }
        #else
        VStack(spacing: 0) {
            primary()
            secondary()
        }
        #endif
    }
}
