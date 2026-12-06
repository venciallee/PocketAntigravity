// Auto-generated from assets/brand/app-icon-monochrome.svg & assets/brand/icon-spec.json
// by scripts/render-brand-icons.py. Do not edit manually.

import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Single-Source-of-Truth Brand Icon Primitives (iOS, Live Activity, Share, Watch & Complications)

/// Pure-vector monochrome Pocket AGY brand mark derived directly from `assets/brand/app-icon-monochrome.svg`.
/// Safe for all Apple targets (iOS App, WidgetKit Live Activity, Share Extension, watchOS App & Complications)
/// with zero raster memory overhead and zero `UIApplication.shared` usage.
public struct AntigravityBrandMonochromeMark: View {
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {
        self.tint = tint
        self.size = size
    }

    public var body: some View {
        ZStack {
            Path { path in
                path.move(to: CGPoint(x: size * 0.87571, y: size * 0.72615))
                path.addCurve(
                    to: CGPoint(x: size * 0.33996, y: size * 0.87473),
                    control1: CGPoint(x: size * 0.75798, y: size * 0.90070),
                    control2: CGPoint(x: size * 0.53078, y: size * 0.96370)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.10941, y: size * 0.36882),
                    control1: CGPoint(x: size * 0.14914, y: size * 0.78575),
                    control2: CGPoint(x: size * 0.05137, y: size * 0.57121)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.57302, y: size * 0.06195),
                    control1: CGPoint(x: size * 0.16744, y: size * 0.16643),
                    control2: CGPoint(x: size * 0.36404, y: size * 0.03630)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.94863, y: size * 0.47186),
                    control1: CGPoint(x: size * 0.78200, y: size * 0.08761),
                    control2: CGPoint(x: size * 0.94128, y: size * 0.26144)
                )
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.07259),
                    lineCap: .round,
                    lineJoin: .miter
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.37067, y: size * 0.38918))
                path.addLine(to: CGPoint(x: size * 0.48081, y: size * 0.48430))
                path.addLine(to: CGPoint(x: size * 0.37067, y: size * 0.57941))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.05507),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.52587, y: size * 0.58192))
                path.addLine(to: CGPoint(x: size * 0.67605, y: size * 0.58192))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.04756),
                    lineCap: .round,
                    lineJoin: .miter
                )
            )
        }
        .frame(width: size, height: size)
    }
}

/// Ultra-compact inner core glyph (`data-role="core"` in `assets/brand/app-icon-monochrome.svg`)
/// for tiny 9–14pt slots such as inside Dynamic Island's determinate progress ring.
public struct AntigravityBrandCoreGlyph: View {
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {
        self.tint = tint
        self.size = size
    }

    public var body: some View {
        ZStack {
            Path { path in
                path.move(to: CGPoint(x: size * 0.07719, y: size * 0.23333))
                path.addLine(to: CGPoint(x: size * 0.38596, y: size * 0.50000))
                path.addLine(to: CGPoint(x: size * 0.07719, y: size * 0.76667))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.15439),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.51228, y: size * 0.77368))
                path.addLine(to: CGPoint(x: size * 0.93333, y: size * 0.77368))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.13333),
                    lineCap: .round,
                    lineJoin: .miter
                )
            )
        }
        .frame(width: size, height: size)
    }
}

/// Self-contained vector brand icon tile using the canonical `assets/brand/icon-spec.json` palette.
/// Works seamlessly inside extensions (Share, Watch, Complications) without duplicating PNG catalogs.
public struct AntigravityBrandVectorBadge: View {
    public let size: CGFloat
    public let cornerRadius: CGFloat

    private static let bgTop = Color(red: 0.0941, green: 0.1451, blue: 0.2588)
    private static let bgBottom = Color(red: 0.0353, green: 0.0510, blue: 0.0941)
    private static let accent = Color(red: 0.5569, green: 0.7059, blue: 1.0000)

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }

    public var body: some View {
        ZStack {
            LinearGradient(
                colors: [Self.bgTop, Self.bgBottom],
                startPoint: .top,
                endPoint: .bottom
            )
            RadialGradient(
                colors: [Self.accent.opacity(0.24), Color.clear],
                center: .center,
                startRadius: 0,
                endRadius: size * 0.56
            )
            AntigravityBrandMonochromeMark(tint: Color.white.opacity(0.96), size: size * 0.68)
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .strokeBorder(Self.accent.opacity(0.26), lineWidth: max(0.75, size * 0.015))
        )
    }
}

/// Unified in-app Pocket AGY icon badge (Welcome hero, Settings About card, etc.).
/// Loads the rendered `AntigravityAppIconPreview` asset when present in the main app bundle,
/// and falls back cleanly to `AntigravityBrandVectorBadge` in extensions or previews.
public struct AntigravityBrandAppIconView: View {
    public let size: CGFloat
    public let cornerRadius: CGFloat

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }

    public var body: some View {
        #if canImport(UIKit) && !os(watchOS)
        if let uiImage = UIImage(named: "AntigravityAppIconPreview") {
            Image(uiImage: uiImage)
                .resizable()
                .interpolation(.high)
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        } else {
            AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        }
        #else
        AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        #endif
    }
}
