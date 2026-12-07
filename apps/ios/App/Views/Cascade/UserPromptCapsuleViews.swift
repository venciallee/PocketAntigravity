import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified `/` Slash Command & `@` Mention Capsule Styling (iOS)

/// Semantic palette for `/` command and `@` context capsules across user bubbles and composer chips.
internal enum PromptCapsuleColors {
    static let slashFill = AntigravityTheme.dynamicColor(
        dark: .init(0x8DB8FF, alpha: 0.16),
        light: .init(0x2F66E8, alpha: 0.11)
    )
    static let slashBorder = AntigravityTheme.dynamicColor(
        dark: .init(0x8DB8FF, alpha: 0.34),
        light: .init(0x2F66E8, alpha: 0.25)
    )
    static let slashForeground = AntigravityTheme.dynamicColor(
        dark: .init(0x9EC3FF),
        light: .init(0x1E52CC)
    )

    static let mentionFill = AntigravityTheme.dynamicColor(
        dark: .init(white: 1.0, alpha: 0.085),
        light: .init(white: 1.0, alpha: 0.88)
    )
    static let mentionBorder = AntigravityTheme.dynamicColor(
        dark: .init(white: 1.0, alpha: 0.13),
        light: .init(white: 0.0, alpha: 0.09)
    )
    static let mentionForeground = AntigravityTheme.dynamicColor(
        dark: .init(0xE6E9F0),
        light: .init(0x1E222D)
    )

    static func iconColor(for kind: PromptCapsuleKind) -> Color {
        switch kind {
        case .slashCommand, .skill:
            return slashForeground
        case .conversation, .rule, .plugin:
            return AntigravityTheme.accentPeriwinkle
        case .file, .folder, .terminal, .mention:
            return AntigravityTheme.inkSecondary
        }
    }

    #if canImport(UIKit)
    static func resolvedUIColors(for kind: PromptCapsuleKind, isDark: Bool) -> (
        fill: UIColor,
        border: UIColor,
        foreground: UIColor,
        icon: UIColor
    ) {
        if kind.isSlashStyle {
            if isDark {
                return (
                    fill: UIColor(red: 141 / 255, green: 184 / 255, blue: 1.0, alpha: 0.16),
                    border: UIColor(red: 141 / 255, green: 184 / 255, blue: 1.0, alpha: 0.34),
                    foreground: UIColor(red: 158 / 255, green: 195 / 255, blue: 1.0, alpha: 1.0),
                    icon: UIColor(red: 141 / 255, green: 184 / 255, blue: 1.0, alpha: 1.0)
                )
            } else {
                return (
                    fill: UIColor(red: 47 / 255, green: 102 / 255, blue: 232 / 255, alpha: 0.11),
                    border: UIColor(red: 47 / 255, green: 102 / 255, blue: 232 / 255, alpha: 0.25),
                    foreground: UIColor(red: 30 / 255, green: 82 / 255, blue: 204 / 255, alpha: 1.0),
                    icon: UIColor(red: 47 / 255, green: 102 / 255, blue: 232 / 255, alpha: 1.0)
                )
            }
        } else {
            let iconColor: UIColor
            switch kind {
            case .conversation, .rule, .plugin:
                iconColor = isDark
                    ? UIColor(red: 141 / 255, green: 184 / 255, blue: 1.0, alpha: 1.0)
                    : UIColor(red: 47 / 255, green: 102 / 255, blue: 232 / 255, alpha: 1.0)
            default:
                iconColor = isDark
                    ? UIColor(red: 162 / 255, green: 168 / 255, blue: 180 / 255, alpha: 1.0)
                    : UIColor(red: 91 / 255, green: 97 / 255, blue: 112 / 255, alpha: 1.0)
            }
            if isDark {
                return (
                    fill: UIColor(white: 1.0, alpha: 0.085),
                    border: UIColor(white: 1.0, alpha: 0.13),
                    foreground: UIColor(red: 230 / 255, green: 233 / 255, blue: 240 / 255, alpha: 1.0),
                    icon: iconColor
                )
            } else {
                return (
                    fill: UIColor(white: 1.0, alpha: 0.88),
                    border: UIColor(white: 0.0, alpha: 0.09),
                    foreground: UIColor(red: 30 / 255, green: 34 / 255, blue: 45 / 255, alpha: 1.0),
                    icon: iconColor
                )
            }
        }
    }
    #endif
}

/// Standalone SwiftUI pill view used for remaining (non-inline) bubble context chips and composer chips.
internal struct PromptCapsulePillView: View {
    let capsule: PromptCapsule
    var showRemoveIcon: Bool = false

    var body: some View {
        let isSlash = capsule.kind.isSlashStyle
        HStack(spacing: 5) {
            if let symbol = capsule.kind.sfSymbolName {
                Image(systemName: symbol)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(PromptCapsuleColors.iconColor(for: capsule.kind))
            }
            Text(capsule.label)
                .font(.system(size: 12.5, weight: isSlash ? .semibold : .medium))
                .foregroundStyle(isSlash ? PromptCapsuleColors.slashForeground : PromptCapsuleColors.mentionForeground)
                .lineLimit(1)
            if showRemoveIcon {
                Image(systemName: "xmark")
                    .font(.system(size: 9.5, weight: .semibold))
                    .foregroundStyle(
                        isSlash
                            ? PromptCapsuleColors.slashForeground.opacity(0.75)
                            : AntigravityTheme.inkSecondary
                    )
            }
        }
        .padding(.leading, capsule.kind.sfSymbolName != nil ? 8 : 10)
        .padding(.trailing, showRemoveIcon ? 9 : 10)
        .frame(height: showRemoveIcon ? 30 : 25)
        .background(isSlash ? PromptCapsuleColors.slashFill : PromptCapsuleColors.mentionFill)
        .overlay(
            Capsule()
                .strokeBorder(
                    isSlash ? PromptCapsuleColors.slashBorder : PromptCapsuleColors.mentionBorder,
                    lineWidth: 0.9
                )
        )
        .clipShape(Capsule())
    }
}

#if canImport(UIKit)
/// Thread-safe cache of crisp CoreGraphics-rendered inline capsule images for SwiftUI `Text` embedding.
private final class InlinePromptCapsuleImageCache: @unchecked Sendable {
    static let shared = InlinePromptCapsuleImageCache()

    struct RenderedCapsule {
        let image: UIImage
        let baselineOffset: CGFloat
    }

    private let cache = NSCache<NSString, CacheEntry>()

    private final class CacheEntry: NSObject {
        let rendered: RenderedCapsule
        init(_ rendered: RenderedCapsule) {
            self.rendered = rendered
        }
    }

    init() {
        cache.countLimit = 256
    }

    func render(
        capsule: PromptCapsule,
        bodyFontSize: CGFloat,
        isDark: Bool,
        displayScale: CGFloat,
        maxPillWidth: CGFloat = 236
    ) -> RenderedCapsule {
        let scale = max(displayScale, 2.0)
        let key = "\(capsule.kind.rawValue)|\(capsule.label)|\(Int(bodyFontSize * 10))|\(isDark ? 1 : 0)|\(Int(scale))|\(Int(maxPillWidth))" as NSString
        if let hit = cache.object(forKey: key) {
            return hit.rendered
        }

        let palette = PromptCapsuleColors.resolvedUIColors(for: capsule.kind, isDark: isDark)
        let pillFontSize = max(11.5, bodyFontSize - 2.0)
        let pillFont = UIFont.systemFont(
            ofSize: pillFontSize,
            weight: capsule.kind.isSlashStyle ? .semibold : .medium
        )
        let attrs: [NSAttributedString.Key: Any] = [
            .font: pillFont,
            .foregroundColor: palette.foreground,
        ]

        let symbolImage: UIImage? = capsule.kind.sfSymbolName.flatMap { name in
            let cfg = UIImage.SymbolConfiguration(pointSize: max(10.5, pillFontSize - 1.5), weight: .semibold)
            return UIImage(systemName: name, withConfiguration: cfg)?.withTintColor(palette.icon, renderingMode: .alwaysOriginal)
        }

        let leftPad: CGFloat = symbolImage != nil ? 7.0 : 8.5
        let rightPad: CGFloat = 8.5
        let iconGap: CGFloat = symbolImage != nil ? 4.5 : 0.0
        let outerHorizontalInset: CGFloat = 2.0
        let outerVerticalInset: CGFloat = 1.5
        let iconSize = symbolImage?.size ?? .zero
        let maxTextWidth = max(44.0, maxPillWidth - leftPad - rightPad - iconSize.width - iconGap)

        let rawTextSize = (capsule.label as NSString).size(withAttributes: attrs)
        let textWidth = min(ceil(rawTextSize.width), maxTextWidth)
        let pillHeight = ceil(max(pillFont.lineHeight + 5.5, iconSize.height + 6.5))
        let pillWidth = ceil(leftPad + iconSize.width + iconGap + textWidth + rightPad)
        let canvasSize = CGSize(
            width: pillWidth + outerHorizontalInset * 2.0,
            height: pillHeight + outerVerticalInset * 2.0
        )

        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false

        let image = UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            let strokeInset: CGFloat = 0.5
            let pillRect = CGRect(
                x: outerHorizontalInset + strokeInset,
                y: outerVerticalInset + strokeInset,
                width: pillWidth - strokeInset * 2.0,
                height: pillHeight - strokeInset * 2.0
            )
            let path = UIBezierPath(roundedRect: pillRect, cornerRadius: pillRect.height / 2.0)

            palette.fill.setFill()
            path.fill()

            palette.border.setStroke()
            path.lineWidth = 0.85
            path.stroke()

            var cursorX = outerHorizontalInset + leftPad
            if let symbolImage {
                let iconY = outerVerticalInset + (pillHeight - iconSize.height) / 2.0
                symbolImage.draw(in: CGRect(x: cursorX, y: iconY, width: iconSize.width, height: iconSize.height))
                cursorX += iconSize.width + iconGap
            }

            let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
            let textRect = CGRect(x: cursorX, y: textY, width: textWidth, height: pillFont.lineHeight)
            let paragraph = NSMutableParagraphStyle()
            paragraph.lineBreakMode = .byTruncatingTail
            var drawAttrs = attrs
            drawAttrs[.paragraphStyle] = paragraph
            (capsule.label as NSString).draw(
                with: textRect,
                options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine],
                attributes: drawAttrs,
                context: nil
            )
        }

        // Align the pill text's baseline exactly with the surrounding body text baseline.
        let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
        let baselineFromTop = textY + pillFont.ascender
        let baselineFromBottom = canvasSize.height - baselineFromTop
        let rendered = RenderedCapsule(image: image, baselineOffset: -baselineFromBottom)
        cache.setObject(CacheEntry(rendered), forKey: key)
        return rendered
    }
}
#endif

/// Renders a user prompt containing inline `/` slash command and `@` mention capsules seamlessly
/// inside wrapping multi-line SwiftUI `Text`.
internal struct UserPromptInlineTextView: View {
    let parsed: ParsedUserPrompt
    var fontSize: CGFloat = 15.0
    var lineSpacing: CGFloat = 5.5

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        composedText
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .textSelection(.enabled)
            .accessibilityLabel(parsed.accessibilityText)
    }

    private var composedText: Text {
        let isDark = colorScheme == .dark
        var combined = Text("")
        for segment in parsed.segments {
            switch segment {
            case .text(let value):
                combined = combined + Text(value)
                    .font(.system(size: fontSize))
                    .foregroundStyle(AntigravityTheme.inkReading)
            case .capsule(let capsule):
                #if canImport(UIKit)
                let rendered = InlinePromptCapsuleImageCache.shared.render(
                    capsule: capsule,
                    bodyFontSize: fontSize,
                    isDark: isDark,
                    displayScale: displayScale
                )
                combined = combined + Text(Image(uiImage: rendered.image))
                    .baselineOffset(rendered.baselineOffset)
                #else
                combined = combined + Text(capsule.kind == .slashCommand ? capsule.label : "@\(capsule.label)")
                    .font(.system(size: fontSize - 1, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                #endif
            }
        }
        return combined
    }
}
