import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - TextKit Rounded Inline Code Pill Renderer (`RichMarkdownInlineBlockView`)
// Eliminates U+200A hair-space line-wrap orphan boxes, renders crisp rounded pills with
// subtle borders, supports true iOS range selection & clean copy, and routes link taps via `openURL`.

internal struct RichMarkdownInlineBlockView: View {
    let inlines: [MarkdownInline]
    let baseSize: CGFloat
    let baseWeight: Font.Weight
    let defaultColor: Color
    let lineSpacing: CGFloat
    let textAlignment: TextAlignment
    let expandsToProposedWidth: Bool
    let maxLayoutWidth: CGFloat?

    @Environment(\.colorScheme) private var colorScheme

    init(
        inlines: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment = .leading,
        expandsToProposedWidth: Bool = true,
        maxLayoutWidth: CGFloat? = nil
    ) {
        self.inlines = inlines
        self.baseSize = baseSize
        self.baseWeight = baseWeight
        self.defaultColor = defaultColor
        self.lineSpacing = lineSpacing
        self.textAlignment = textAlignment
        self.expandsToProposedWidth = expandsToProposedWidth
        self.maxLayoutWidth = maxLayoutWidth
    }

    private var frameAlignment: Alignment {
        switch textAlignment {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    var body: some View {
        #if canImport(UIKit)
        if MarkdownInline.requiresPillLayoutManager(inlines) {
            RichMarkdownTextViewRepresentable(
                inlines: inlines,
                baseSize: baseSize,
                baseWeight: baseWeight,
                defaultColor: defaultColor,
                lineSpacing: lineSpacing,
                textAlignment: textAlignment,
                expandsToProposedWidth: expandsToProposedWidth,
                maxLayoutWidth: maxLayoutWidth,
                colorScheme: colorScheme
            )
            .equatable()
        } else {
            Text(
                MarkdownInlineBuilder.buildCached(
                    inlines,
                    baseSize: baseSize,
                    baseWeight: baseWeight,
                    defaultColor: defaultColor
                )
            )
            .multilineTextAlignment(textAlignment)
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .frame(
                maxWidth: maxLayoutWidth ?? (expandsToProposedWidth ? .infinity : nil),
                alignment: frameAlignment
            )
            .textSelection(.enabled)
        }
        #else
        Text(
            MarkdownInlineBuilder.buildCached(
                inlines,
                baseSize: baseSize,
                baseWeight: baseWeight,
                defaultColor: defaultColor
            )
        )
        .multilineTextAlignment(textAlignment)
        .lineSpacing(lineSpacing)
        .fixedSize(horizontal: false, vertical: true)
        .frame(
            maxWidth: maxLayoutWidth ?? (expandsToProposedWidth ? .infinity : nil),
            alignment: frameAlignment
        )
        .textSelection(.enabled)
        #endif
    }
}

#if canImport(UIKit)
private extension NSAttributedString.Key {
    static let agyInlinePillStyle = NSAttributedString.Key("com.thousandtimes.pocketagy.inlinePillStyle")
    static let agyTrailingPillKern = NSAttributedString.Key("com.thousandtimes.pocketagy.trailingPillKern")
}

internal final class InlinePillVisualStyle: NSObject, @unchecked Sendable {
    let fillColor: UIColor
    let borderColor: UIColor
    let cornerRadius: CGFloat
    let leftOutset: CGFloat
    let rightOutset: CGFloat
    let verticalOutset: CGFloat
    let borderWidth: CGFloat

    init(
        fillColor: UIColor,
        borderColor: UIColor,
        cornerRadius: CGFloat = 5.0,
        leftOutset: CGFloat = 2.6,
        rightOutset: CGFloat = 2.6,
        verticalOutset: CGFloat = 1.2,
        borderWidth: CGFloat = 0.75
    ) {
        self.fillColor = fillColor
        self.borderColor = borderColor
        self.cornerRadius = cornerRadius
        self.leftOutset = leftOutset
        self.rightOutset = rightOutset
        self.verticalOutset = verticalOutset
        self.borderWidth = borderWidth
        super.init()
    }
}

/// Custom `NSLayoutManager` that draws crisp rounded-pill backgrounds strictly around visible
/// non-whitespace glyphs of inline code, `<kbd>` keys, and `<mark>` highlights — per line fragment
/// with baseline-anchored vertical bounds so wrapped pills never stretch across empty line margins
/// and non-last lines never inflate with `paragraphStyle.lineSpacing`.
internal final class InlineCodePillLayoutManager: NSLayoutManager {
    override func drawBackground(forGlyphRange glyphsToShow: NSRange, at origin: CGPoint) {
        super.drawBackground(forGlyphRange: glyphsToShow, at: origin)
        guard let storage = textStorage, let container = textContainers.first else { return }

        let visibleCharRange = characterRange(forGlyphRange: glyphsToShow, actualGlyphRange: nil)
        guard visibleCharRange.location != NSNotFound, visibleCharRange.length > 0 else { return }

        let fullString = storage.string as NSString
        let wsSet = CharacterSet.whitespacesAndNewlines

        storage.enumerateAttribute(.agyInlinePillStyle, in: visibleCharRange, options: []) { value, attrRange, _ in
            guard let pillStyle = value as? InlinePillVisualStyle, attrRange.length > 0 else { return }

            // Trim any leading/trailing whitespace or newlines in the run so wrapped spaces never paint orphan boxes
            var start = attrRange.location
            var end = attrRange.location + attrRange.length
            while start < end, let scalar = UnicodeScalar(fullString.character(at: start)), wsSet.contains(scalar) {
                start += 1
            }
            while end > start, let scalar = UnicodeScalar(fullString.character(at: end - 1)), wsSet.contains(scalar) {
                end -= 1
            }
            guard end > start else { return }

            let trimmedCharRange = NSRange(location: start, length: end - start)
            let pillGlyphRange = glyphRange(forCharacterRange: trimmedCharRange, actualCharacterRange: nil)
            guard pillGlyphRange.length > 0 else { return }

            enumerateLineFragments(forGlyphRange: pillGlyphRange) { lineRect, usedRect, _, lineGlyphRange, _ in
                let segmentGlyphRange = NSIntersectionRange(lineGlyphRange, pillGlyphRange)
                guard segmentGlyphRange.length > 0 else { return }

                let segmentCharRange = self.characterRange(forGlyphRange: segmentGlyphRange, actualGlyphRange: nil)
                guard segmentCharRange.location != NSNotFound, segmentCharRange.length > 0 else { return }

                // Trim whitespace/newlines on this specific line segment (e.g. wrap at space inside inline code)
                var segStart = segmentCharRange.location
                var segEnd = segmentCharRange.location + segmentCharRange.length
                while segStart < segEnd,
                      let scalar = UnicodeScalar(fullString.character(at: segStart)),
                      wsSet.contains(scalar) {
                    segStart += 1
                }
                while segEnd > segStart,
                      let scalar = UnicodeScalar(fullString.character(at: segEnd - 1)),
                      wsSet.contains(scalar) {
                    segEnd -= 1
                }
                guard segEnd > segStart else { return }

                let trimmedSegCharRange = NSRange(location: segStart, length: segEnd - segStart)
                let trimmedSegGlyphRange = self.glyphRange(forCharacterRange: trimmedSegCharRange, actualCharacterRange: nil)
                guard trimmedSegGlyphRange.length > 0 else { return }

                let glyphBounds = self.boundingRect(forGlyphRange: trimmedSegGlyphRange, in: container)
                guard glyphBounds.width > 0.5, glyphBounds.height > 0.5 else { return }

                // Clamp horizontal bounds to the line's actual used glyphs so multi-line runs never
                // stretch into empty trailing margin space.
                let clampedMinX = max(glyphBounds.minX, usedRect.minX)
                var clampedMaxX = min(glyphBounds.maxX, usedRect.maxX)

                // If we applied synthetic trailing spacing kern on the last character of this pill,
                // subtract that kern so the pill hugs the text symmetrically both mid-line and at wrapped
                // line ends (TextKit includes trailing `.kern` in `boundingRect` even at line end).
                let lastCharIdx = segEnd - 1
                if segEnd == end,
                   let trailingKern = storage.attribute(.agyTrailingPillKern, at: lastCharIdx, effectiveRange: nil) as? CGFloat,
                   trailingKern > 0,
                   (clampedMaxX - clampedMinX) > trailingKern + 1.5 {
                    clampedMaxX -= trailingKern
                }

                let visualWidth = clampedMaxX - clampedMinX
                guard visualWidth > 0.5 else { return }

                // Anchor vertical pill height strictly to the line's baseline + pill font metrics so
                // non-last lines never absorb `paragraphStyle.lineSpacing` into an oversized box.
                let firstGlyphLoc = self.location(forGlyphAt: trimmedSegGlyphRange.location)
                let baselineOffset = (storage.attribute(.baselineOffset, at: segStart, effectiveRange: nil) as? CGFloat) ?? 0
                let baselineY = lineRect.minY + firstGlyphLoc.y - baselineOffset
                let pillFont = (storage.attribute(.font, at: segStart, effectiveRange: nil) as? UIFont)
                    ?? UIFont.monospacedSystemFont(ofSize: 13.5, weight: .medium)

                let pillTop = origin.y + baselineY - pillFont.ascender - pillStyle.verticalOutset
                let pillBottom = origin.y + baselineY - pillFont.descender + pillStyle.verticalOutset
                guard pillBottom > pillTop + 1.0 else { return }

                let minX = origin.x + clampedMinX - pillStyle.leftOutset
                let maxX = origin.x + clampedMaxX + pillStyle.rightOutset
                let pillRect = CGRect(
                    x: minX,
                    y: pillTop,
                    width: max(1.0, maxX - minX),
                    height: pillBottom - pillTop
                )
                let path = UIBezierPath(roundedRect: pillRect, cornerRadius: pillStyle.cornerRadius)
                pillStyle.fillColor.setFill()
                path.fill()
                if pillStyle.borderWidth > 0 {
                    pillStyle.borderColor.setStroke()
                    path.lineWidth = pillStyle.borderWidth
                    path.stroke()
                }
            }
        }
    }
}

internal final class RichMarkdownUITextView: UITextView {
    let pillLayoutManager: InlineCodePillLayoutManager
    private var layoutGeneration: Int = 0
    private var lastMeasuredGeneration: Int = -1
    private var lastMeasuredWidthBucket: Int = -1
    private var lastMeasuredSize: CGSize = .zero

    init() {
        let storage = NSTextStorage()
        let layoutMgr = InlineCodePillLayoutManager()
        let container = NSTextContainer(size: CGSize(width: 0, height: CGFloat.greatestFiniteMagnitude))
        container.widthTracksTextView = false
        container.lineFragmentPadding = 0
        layoutMgr.addTextContainer(container)
        storage.addLayoutManager(layoutMgr)
        self.pillLayoutManager = layoutMgr

        super.init(frame: .zero, textContainer: container)

        backgroundColor = .clear
        isOpaque = false
        isEditable = false
        isSelectable = true
        isScrollEnabled = false
        clipsToBounds = false
        textContainerInset = UIEdgeInsets(top: 1, left: 0, bottom: 1, right: 0)
        dataDetectorTypes = []
        adjustsFontForContentSizeCategory = false
        linkTextAttributes = [
            .foregroundColor: AntigravityTheme.accentPeriwinkleUIColor
        ]
        setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        setContentHuggingPriority(.required, for: .vertical)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func markAttributedTextChanged() {
        layoutGeneration &+= 1
        lastMeasuredWidthBucket = -1
    }

    func syncTextContainerWidthIfNeeded() {
        let horizontalInset = textContainerInset.left + textContainerInset.right
        guard bounds.width > horizontalInset + 1 else { return }
        let targetWidth = max(1.0, bounds.width - horizontalInset)
        if abs(textContainer.size.width - targetWidth) > 0.5 {
            textContainer.size = CGSize(width: targetWidth, height: CGFloat.greatestFiniteMagnitude)
            pillLayoutManager.ensureLayout(for: textContainer)
            setNeedsDisplay()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        syncTextContainerWidthIfNeeded()
    }

    override func sizeThatFits(_ size: CGSize) -> CGSize {
        let horizontalInset = textContainerInset.left + textContainerInset.right
        let verticalInset = textContainerInset.top + textContainerInset.bottom
        let availableWidth: CGFloat
        if size.width.isFinite && size.width > horizontalInset {
            availableWidth = size.width - horizontalInset
        } else {
            availableWidth = CGFloat.greatestFiniteMagnitude
        }
        let widthBucket = availableWidth.isFinite
            ? Int((availableWidth * 2.0).rounded())
            : Int.max
        if lastMeasuredGeneration == layoutGeneration && lastMeasuredWidthBucket == widthBucket {
            return lastMeasuredSize
        }
        if abs(textContainer.size.width - availableWidth) > 0.5 {
            textContainer.size = CGSize(width: availableWidth, height: CGFloat.greatestFiniteMagnitude)
        }
        pillLayoutManager.ensureLayout(for: textContainer)
        let usedRect = pillLayoutManager.usedRect(for: textContainer)
        let finalWidth = min(availableWidth, ceil(usedRect.width)) + horizontalInset
        let finalHeight = ceil(max(usedRect.height, usedRect.maxY)) + verticalInset
        let measured = CGSize(width: max(1.0, finalWidth), height: max(1.0, finalHeight))
        lastMeasuredGeneration = layoutGeneration
        lastMeasuredWidthBucket = widthBucket
        lastMeasuredSize = measured
        return measured
    }
}

internal struct RichMarkdownTextViewRepresentable: UIViewRepresentable, Equatable {
    let inlines: [MarkdownInline]
    let baseSize: CGFloat
    let baseWeight: Font.Weight
    let defaultColor: Color
    let lineSpacing: CGFloat
    let textAlignment: TextAlignment
    let expandsToProposedWidth: Bool
    let maxLayoutWidth: CGFloat?
    let colorScheme: ColorScheme

    @Environment(\.openURL) private var openURL

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.inlines == rhs.inlines
            && lhs.baseSize == rhs.baseSize
            && lhs.baseWeight == rhs.baseWeight
            && lhs.defaultColor == rhs.defaultColor
            && lhs.lineSpacing == rhs.lineSpacing
            && lhs.textAlignment == rhs.textAlignment
            && lhs.expandsToProposedWidth == rhs.expandsToProposedWidth
            && lhs.maxLayoutWidth == rhs.maxLayoutWidth
            && lhs.colorScheme == rhs.colorScheme
    }

    struct RenderKey: Equatable, Hashable {
        let inlines: [MarkdownInline]
        let baseSizeTenths: Int
        let weightTag: Int
        let colorHex: UInt32
        let lineSpacingTenths: Int
        let alignmentTag: Int
        let isDarkMode: Bool
    }

    private var resolvedTraitCollection: UITraitCollection {
        UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
    }

    private var currentRenderKey: RenderKey {
        let traits = resolvedTraitCollection
        return RenderKey(
            inlines: inlines,
            baseSizeTenths: Int((baseSize * 10.0).rounded()),
            weightTag: UIKitInlineAttributedBuilder.weightTag(baseWeight),
            colorHex: UIKitInlineAttributedBuilder.colorSignature(defaultColor, traitCollection: traits),
            lineSpacingTenths: Int((lineSpacing * 10.0).rounded()),
            alignmentTag: UIKitInlineAttributedBuilder.alignmentTag(textAlignment),
            isDarkMode: colorScheme == .dark
        )
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(onOpenURL: { url in
            openURL(url)
        })
    }

    func makeUIView(context: Context) -> RichMarkdownUITextView {
        let textView = RichMarkdownUITextView()
        textView.delegate = context.coordinator
        let traits = resolvedTraitCollection
        let key = currentRenderKey
        textView.overrideUserInterfaceStyle = colorScheme == .dark ? .dark : .light
        textView.linkTextAttributes = [
            .foregroundColor: AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
        ]
        let attributed = UIKitInlineAttributedBuilder.buildCached(
            key: key,
            inlines: inlines,
            baseSize: baseSize,
            baseWeight: baseWeight,
            defaultColor: defaultColor,
            lineSpacing: lineSpacing,
            textAlignment: textAlignment,
            traitCollection: traits
        )
        textView.attributedText = attributed
        textView.markAttributedTextChanged()
        context.coordinator.lastRenderKey = key
        return textView
    }

    func updateUIView(_ uiView: RichMarkdownUITextView, context: Context) {
        context.coordinator.onOpenURL = { url in
            openURL(url)
        }
        let key = currentRenderKey
        if context.coordinator.lastRenderKey != key {
            let traits = resolvedTraitCollection
            uiView.overrideUserInterfaceStyle = colorScheme == .dark ? .dark : .light
            uiView.linkTextAttributes = [
                .foregroundColor: AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
            ]
            uiView.attributedText = UIKitInlineAttributedBuilder.buildCached(
                key: key,
                inlines: inlines,
                baseSize: baseSize,
                baseWeight: baseWeight,
                defaultColor: defaultColor,
                lineSpacing: lineSpacing,
                textAlignment: textAlignment,
                traitCollection: traits
            )
            uiView.markAttributedTextChanged()
            context.coordinator.lastRenderKey = key
            uiView.syncTextContainerWidthIfNeeded()
            uiView.invalidateIntrinsicContentSize()
            uiView.setNeedsDisplay()
        }
    }

    func sizeThatFits(
        _ proposal: ProposedViewSize,
        uiView: RichMarkdownUITextView,
        context: Context
    ) -> CGSize? {
        if let proposedW = proposal.width {
            if proposedW <= 0 {
                // Report zero minimum width for SwiftUI `HStack` flexibility probes (`ProposedViewSize.zero`)
                // so wrapping paragraphs always have `flexibility > 0` and receive full remaining row width.
                let minHeight = ceil(baseSize * 1.38 + uiView.textContainerInset.top + uiView.textContainerInset.bottom)
                return CGSize(width: 0, height: minHeight)
            }
            if proposedW.isFinite {
                let effectiveW = maxLayoutWidth.map { min(proposedW, $0) } ?? proposedW
                let measured = uiView.sizeThatFits(CGSize(width: effectiveW, height: CGFloat.greatestFiniteMagnitude))
                let finalW = expandsToProposedWidth ? effectiveW : min(effectiveW, ceil(measured.width))
                return CGSize(width: finalW, height: ceil(measured.height))
            }
        }
        let unconstrainedW = maxLayoutWidth ?? CGFloat.greatestFiniteMagnitude
        let measured = uiView.sizeThatFits(CGSize(width: unconstrainedW, height: CGFloat.greatestFiniteMagnitude))
        let finalW = maxLayoutWidth.map { min($0, ceil(measured.width)) } ?? ceil(measured.width)
        return CGSize(width: finalW, height: ceil(measured.height))
    }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        var onOpenURL: @MainActor (URL) -> Void
        var lastRenderKey: RenderKey?

        init(onOpenURL: @escaping @MainActor (URL) -> Void) {
            self.onOpenURL = onOpenURL
        }

        func textView(
            _ textView: UITextView,
            primaryActionFor textItem: UITextItem,
            defaultAction: UIAction
        ) -> UIAction? {
            if case .link(let url) = textItem.content {
                return UIAction { [weak self] _ in
                    self?.onOpenURL(url)
                }
            }
            return defaultAction
        }
    }
}

internal enum UIKitInlineAttributedBuilder {
    private struct StyleState {
        var isBold: Bool = false
        var isItalic: Bool = false
        var isStrikethrough: Bool = false
        var isUnderline: Bool = false
        var isHighlight: Bool = false
        var isCode: Bool = false
        var isKeyboardKey: Bool = false
        var isMath: Bool = false
        var isSuperscript: Bool = false
        var isSubscript: Bool = false
        var baseWeight: UIFont.Weight = .regular
        var linkDestination: String? = nil
        var linkLabel: String? = nil

        func resolvedFont(baseSize: CGFloat) -> UIFont {
            if isKeyboardKey {
                return UIFont.monospacedSystemFont(ofSize: max(11.0, baseSize - 2.5), weight: .semibold)
            }
            if isCode {
                let codeSize = max(11.5, baseSize - 1.7)
                let codeWeight: UIFont.Weight = isBold ? .semibold : .medium
                return UIFont.monospacedSystemFont(ofSize: codeSize, weight: codeWeight)
            }
            if isSuperscript || isSubscript {
                return UIFont.systemFont(ofSize: max(10.0, baseSize * 0.72), weight: isBold ? .semibold : .medium)
            }
            if isMath {
                let mathSize = max(12.5, baseSize - 0.5)
                let base = UIFont.systemFont(ofSize: mathSize, weight: isBold ? .semibold : .regular)
                if let serifDesc = base.fontDescriptor.withDesign(.serif),
                   let italicDesc = serifDesc.withSymbolicTraits(.traitItalic) {
                    return UIFont(descriptor: italicDesc, size: mathSize)
                }
                return UIFont.italicSystemFont(ofSize: mathSize)
            }
            let weight: UIFont.Weight = isBold ? .semibold : baseWeight
            let base = UIFont.systemFont(ofSize: baseSize, weight: weight)
            if isItalic {
                var traits = base.fontDescriptor.symbolicTraits
                traits.insert(.traitItalic)
                if let italicDesc = base.fontDescriptor.withSymbolicTraits(traits) {
                    return UIFont(descriptor: italicDesc, size: baseSize)
                }
                return UIFont.italicSystemFont(ofSize: baseSize)
            }
            return base
        }

        func resolvedForeground(defaultUI: UIColor, traits: UITraitCollection) -> UIColor {
            if linkDestination != nil {
                return AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
            }
            if isKeyboardKey {
                return AntigravityTheme.inkKbdUIColor.resolvedColor(with: traits)
            }
            if isCode || isMath {
                return AntigravityTheme.inkInlineCodeUIColor.resolvedColor(with: traits)
            }
            if isHighlight {
                return AntigravityTheme.inkMarkHighlightUIColor.resolvedColor(with: traits)
            }
            return defaultUI
        }

        func resolvedPillStyle(baseSize: CGFloat, tightLeading: Bool, tightTrailing: Bool, traits: UITraitCollection) -> InlinePillVisualStyle? {
            let compactVertical = baseSize <= 13.5
            if isKeyboardKey {
                return InlinePillVisualStyle(
                    fillColor: AntigravityTheme.surfaceKbdUIColor.resolvedColor(with: traits),
                    borderColor: AntigravityTheme.subtleBorderUIColor.resolvedColor(with: traits),
                    cornerRadius: 5.5,
                    leftOutset: tightLeading ? 3.2 : 3.6,
                    rightOutset: tightTrailing ? 3.2 : 3.6,
                    verticalOutset: compactVertical ? 0.6 : 0.85,
                    borderWidth: 0.75
                )
            }
            if isCode {
                if linkDestination != nil {
                    let accent = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
                    return InlinePillVisualStyle(
                        fillColor: accent.withAlphaComponent(0.14),
                        borderColor: accent.withAlphaComponent(0.22),
                        cornerRadius: 5.5,
                        leftOutset: 3.2,
                        rightOutset: 3.2,
                        verticalOutset: compactVertical ? 0.55 : 0.75,
                        borderWidth: 0.5
                    )
                }
                return InlinePillVisualStyle(
                    fillColor: AntigravityTheme.surfaceInlineCodeUIColor.resolvedColor(with: traits),
                    borderColor: AntigravityTheme.borderInlineCodeUIColor.resolvedColor(with: traits),
                    cornerRadius: 5.5,
                    leftOutset: 3.2,
                    rightOutset: 3.2,
                    verticalOutset: compactVertical ? 0.55 : 0.75,
                    borderWidth: 0.5
                )
            }
            if isHighlight {
                return InlinePillVisualStyle(
                    fillColor: AntigravityTheme.surfaceMarkHighlightUIColor.resolvedColor(with: traits),
                    borderColor: AntigravityTheme.statusWaitingUIColor.resolvedColor(with: traits).withAlphaComponent(0.32),
                    cornerRadius: 4.5,
                    leftOutset: 2.0,
                    rightOutset: 2.0,
                    verticalOutset: 0.6,
                    borderWidth: 0.0
                )
            }
            return nil
        }
    }

    @MainActor
    private static var attributedCache: [RichMarkdownTextViewRepresentable.RenderKey: NSAttributedString] = [:]
    @MainActor
    private static var attributedCacheOrder: [RichMarkdownTextViewRepresentable.RenderKey] = []
    private static let attributedCacheCapacity: Int = 256

    @MainActor
    private static var widthCache: [RichMarkdownTextViewRepresentable.RenderKey: CGFloat] = [:]
    @MainActor
    private static var widthCacheOrder: [RichMarkdownTextViewRepresentable.RenderKey] = []
    private static let widthCacheCapacity: Int = 512

    @MainActor
    static func buildCached(
        key: RichMarkdownTextViewRepresentable.RenderKey,
        inlines: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment,
        traitCollection: UITraitCollection
    ) -> NSAttributedString {
        if let hit = attributedCache[key] {
            return hit
        }
        let built = build(
            inlines,
            baseSize: baseSize,
            baseWeight: baseWeight,
            defaultColor: defaultColor,
            lineSpacing: lineSpacing,
            textAlignment: textAlignment,
            traitCollection: traitCollection
        )
        attributedCache[key] = built
        attributedCacheOrder.append(key)
        if attributedCacheOrder.count > attributedCacheCapacity {
            let evicted = attributedCacheOrder.removeFirst()
            attributedCache.removeValue(forKey: evicted)
        }
        return built
    }

    @MainActor
    static func measureSingleLineWidth(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment,
        traitCollection: UITraitCollection
    ) -> CGFloat {
        guard !nodes.isEmpty else { return 0 }
        let key = RichMarkdownTextViewRepresentable.RenderKey(
            inlines: nodes,
            baseSizeTenths: Int((baseSize * 10.0).rounded()),
            weightTag: weightTag(baseWeight),
            colorHex: colorSignature(defaultColor, traitCollection: traitCollection),
            lineSpacingTenths: Int((lineSpacing * 10.0).rounded()),
            alignmentTag: alignmentTag(textAlignment),
            isDarkMode: traitCollection.userInterfaceStyle == .dark
        )
        if let hit = widthCache[key] {
            return hit
        }
        let attributed = buildCached(
            key: key,
            inlines: nodes,
            baseSize: baseSize,
            baseWeight: baseWeight,
            defaultColor: defaultColor,
            lineSpacing: lineSpacing,
            textAlignment: textAlignment,
            traitCollection: traitCollection
        )
        guard attributed.length > 0 else { return 0 }
        let rect = attributed.boundingRect(
            with: CGSize(width: 10_000, height: 10_000),
            options: [.usesLineFragmentOrigin, .usesFontLeading],
            context: nil
        )
        // Include breathing room for rounded inline code pill outsets (`leftOutset + rightOutset`) + rounding.
        let width = ceil(rect.width) + 7.5
        widthCache[key] = width
        widthCacheOrder.append(key)
        if widthCacheOrder.count > widthCacheCapacity {
            let evicted = widthCacheOrder.removeFirst()
            widthCache.removeValue(forKey: evicted)
        }
        return width
    }

    static func build(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment,
        traitCollection: UITraitCollection
    ) -> NSAttributedString {
        let output = NSMutableAttributedString()
        let defaultUI = UIColor(defaultColor).resolvedColor(with: traitCollection)
        let initial = StyleState(baseWeight: uiFontWeight(baseWeight))
        appendNodes(
            nodes,
            style: initial,
            baseSize: baseSize,
            defaultUI: defaultUI,
            traits: traitCollection,
            into: output
        )

        // Apply subtle kerning before tight inline code/kbd pills so adjacent CJK/Latin never collides with pill outset
        applyTightPillSpacingKerns(on: output)

        let paragraphStyle = NSMutableParagraphStyle()
        paragraphStyle.lineSpacing = lineSpacing
        paragraphStyle.minimumLineHeight = ceil(baseSize * 1.36)
        paragraphStyle.lineBreakMode = .byWordWrapping
        paragraphStyle.alignment = nsAlignment(textAlignment)
        if output.length > 0 {
            output.addAttribute(.paragraphStyle, value: paragraphStyle, range: NSRange(location: 0, length: output.length))
        }
        return output
    }

    private static func appendNodes(
        _ nodes: [MarkdownInline],
        style: StyleState,
        baseSize: CGFloat,
        defaultUI: UIColor,
        traits: UITraitCollection,
        into output: NSMutableAttributedString
    ) {
        for (idx, node) in nodes.enumerated() {
            switch node {
            case .text(let s):
                output.append(makeSegment(s, style: style, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .softBreak:
                output.append(makeSegment("\n", style: style, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .code(let codeText):
                guard !codeText.isEmpty else { continue }
                var codeStyle = style
                codeStyle.isCode = true
                let prevChar = lastCharacter(of: output)
                let nextChar = firstCharacter(of: idx + 1 < nodes.count ? nodes[idx + 1] : nil)
                let tightLead = prevChar.map { !$0.isWhitespace } ?? false
                let tightTrail = nextChar.map { !$0.isWhitespace } ?? false
                // Pure code text — ZERO injected U+200A padding spaces!
                output.append(makeSegment(codeText, style: codeStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: tightLead, tightTrailing: tightTrail))

            case .keyboardKey(let keyText):
                guard !keyText.isEmpty else { continue }
                var kbdStyle = style
                kbdStyle.isKeyboardKey = true
                let prevChar = lastCharacter(of: output)
                let nextChar = firstCharacter(of: idx + 1 < nodes.count ? nodes[idx + 1] : nil)
                let tightLead = prevChar.map { !$0.isWhitespace } ?? false
                let tightTrail = nextChar.map { !$0.isWhitespace } ?? false
                output.append(makeSegment(keyText, style: kbdStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: tightLead, tightTrailing: tightTrail))

            case .strong(let children):
                var boldStyle = style
                boldStyle.isBold = true
                appendNodes(children, style: boldStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .emphasis(let children):
                var italicStyle = style
                italicStyle.isItalic = true
                appendNodes(children, style: italicStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .strikethrough(let children):
                var strikeStyle = style
                strikeStyle.isStrikethrough = true
                appendNodes(children, style: strikeStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .underline(let children):
                var underStyle = style
                underStyle.isUnderline = true
                appendNodes(children, style: underStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .highlight(let children):
                var hiStyle = style
                hiStyle.isHighlight = true
                appendNodes(children, style: hiStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .superscript(let text):
                var supStyle = style
                supStyle.isSuperscript = true
                output.append(makeSegment(text, style: supStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .subscriptText(let text):
                var subStyle = style
                subStyle.isSubscript = true
                output.append(makeSegment(text, style: subStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .link(let labelNodes, let destination):
                var linkStyle = style
                linkStyle.linkDestination = destination
                linkStyle.linkLabel = labelNodes.map(\.plainText).joined()
                appendNodes(labelNodes, style: linkStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, into: output)

            case .inlineMath(let latex):
                var mathStyle = style
                mathStyle.isMath = true
                let rendered = MarkdownMathNormalizer.prettify(latex)
                output.append(makeSegment(rendered, style: mathStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .inlineImage(let alt, let src):
                var linkStyle = style
                linkStyle.linkDestination = src
                linkStyle.isCode = true
                let label = alt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? MarkdownLinkFormatting.shortFileBadge(src)
                    : alt
                output.append(makeSegment("🖼 \(label)", style: linkStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false))

            case .footnoteRef(let label):
                var fnStyle = style
                fnStyle.isSuperscript = true
                var attrs = makeAttributes(style: fnStyle, baseSize: baseSize, defaultUI: defaultUI, traits: traits, tightLeading: false, tightTrailing: false)
                attrs[.foregroundColor] = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
                output.append(NSAttributedString(string: "[\(label)]", attributes: attrs))
            }
        }
    }

    private static func makeSegment(
        _ string: String,
        style: StyleState,
        baseSize: CGFloat,
        defaultUI: UIColor,
        traits: UITraitCollection,
        tightLeading: Bool,
        tightTrailing: Bool
    ) -> NSAttributedString {
        let attrs = makeAttributes(
            style: style,
            baseSize: baseSize,
            defaultUI: defaultUI,
            traits: traits,
            tightLeading: tightLeading,
            tightTrailing: tightTrailing
        )
        return NSAttributedString(string: string, attributes: attrs)
    }

    private static func makeAttributes(
        style: StyleState,
        baseSize: CGFloat,
        defaultUI: UIColor,
        traits: UITraitCollection,
        tightLeading: Bool,
        tightTrailing: Bool
    ) -> [NSAttributedString.Key: Any] {
        var attrs: [NSAttributedString.Key: Any] = [
            .font: style.resolvedFont(baseSize: baseSize),
            .foregroundColor: style.resolvedForeground(defaultUI: defaultUI, traits: traits)
        ]
        if style.isStrikethrough {
            attrs[.strikethroughStyle] = NSUnderlineStyle.single.rawValue
        }
        if style.isUnderline {
            attrs[.underlineStyle] = NSUnderlineStyle.single.rawValue
        }
        if style.isSuperscript {
            attrs[.baselineOffset] = baseSize * 0.28
        } else if style.isSubscript {
            attrs[.baselineOffset] = -(baseSize * 0.16)
        }
        if let pill = style.resolvedPillStyle(baseSize: baseSize, tightLeading: tightLeading, tightTrailing: tightTrailing, traits: traits) {
            attrs[.agyInlinePillStyle] = pill
        }
        if let dest = style.linkDestination,
           let url = MarkdownLinkFormatting.resolvedActionURL(for: dest, label: style.linkLabel) {
            attrs[.link] = url
        }
        return attrs
    }

    /// Full-width CJK punctuation whose glyph already carries trailing whitespace on its right half
    /// (adding extra kerning before a following pill would create an awkward visual chasm).
    private static let cjkTrailingSpacedPunctuation = CharacterSet(charactersIn: "：，。、；！？）】」』》〉”’")

    /// Full-width CJK opening punctuation whose glyph already carries leading whitespace on its left half.
    private static let cjkLeadingSpacedPunctuation = CharacterSet(charactersIn: "（【「『《〈“‘")

    /// Adds symmetric non-breaking `.kern` breathing space immediately before AND after tight pills
    /// (zero extra characters inserted into text storage -> clipboard stays 100% pure).
    private static func applyTightPillSpacingKerns(on attributed: NSMutableAttributedString) {
        let nsStr = attributed.string as NSString
        guard nsStr.length > 1 else { return }
        let fullRange = NSRange(location: 0, length: nsStr.length)
        let wsSet = CharacterSet.whitespacesAndNewlines
        let breathingKern: CGFloat = 4.4

        attributed.enumerateAttribute(.agyInlinePillStyle, in: fullRange, options: []) { value, range, _ in
            guard value is InlinePillVisualStyle, range.length > 0 else { return }

            // Leading spacing: kern the character immediately before the pill if non-whitespace,
            // non-pill, and not full-width CJK punctuation that already has built-in trailing space.
            if range.location > 0 {
                let prevRange = nsStr.rangeOfComposedCharacterSequence(at: range.location - 1)
                let prevText = nsStr.substring(with: prevRange)
                let prevAlreadySpaced = prevText.unicodeScalars.allSatisfy {
                    wsSet.contains($0) || cjkTrailingSpacedPunctuation.contains($0)
                }
                if !prevAlreadySpaced {
                    let existingPill = attributed.attribute(.agyInlinePillStyle, at: prevRange.location, effectiveRange: nil)
                    if existingPill == nil {
                        attributed.addAttribute(.kern, value: breathingKern, range: prevRange)
                    }
                }
            }

            // Trailing spacing: kern the last character of the pill if followed by any non-whitespace character
            // without built-in leading space (including closing punctuation like `。`, `，`, `)` or an adjacent pill).
            // Record `.agyTrailingPillKern` so `InlineCodePillLayoutManager` subtracts this synthetic advance
            // before painting the pill right edge.
            let nextIdx = NSMaxRange(range)
            if nextIdx < nsStr.length {
                let nextRange = nsStr.rangeOfComposedCharacterSequence(at: nextIdx)
                let nextText = nsStr.substring(with: nextRange)
                let nextAlreadySpaced = nextText.unicodeScalars.allSatisfy {
                    wsSet.contains($0) || cjkLeadingSpacedPunctuation.contains($0)
                }
                if !nextAlreadySpaced {
                    let nextHasPill = attributed.attribute(.agyInlinePillStyle, at: nextRange.location, effectiveRange: nil) != nil
                    let trailingSpacing: CGFloat = nextHasPill ? 7.6 : breathingKern
                    let lastRange = nsStr.rangeOfComposedCharacterSequence(at: nextIdx - 1)
                    let clampedLastRange = NSIntersectionRange(lastRange, range)
                    if clampedLastRange.length > 0 {
                        attributed.addAttribute(.kern, value: trailingSpacing, range: clampedLastRange)
                        attributed.addAttribute(.agyTrailingPillKern, value: trailingSpacing, range: clampedLastRange)
                    }
                }
            }
        }
    }

    private static func lastCharacter(of attributed: NSMutableAttributedString) -> Character? {
        attributed.string.last
    }

    private static func firstCharacter(of node: MarkdownInline?) -> Character? {
        guard let node else { return nil }
        return node.plainText.first
    }

    static func uiFontWeight(_ weight: Font.Weight) -> UIFont.Weight {
        switch weight {
        case .ultraLight: return .ultraLight
        case .thin: return .thin
        case .light: return .light
        case .medium: return .medium
        case .semibold: return .semibold
        case .bold: return .bold
        case .heavy: return .heavy
        case .black: return .black
        default: return .regular
        }
    }

    static func weightTag(_ weight: Font.Weight) -> Int {
        switch weight {
        case .ultraLight: return 1
        case .thin: return 2
        case .light: return 3
        case .medium: return 5
        case .semibold: return 6
        case .bold: return 7
        case .heavy: return 8
        case .black: return 9
        default: return 4
        }
    }

    static func nsAlignment(_ alignment: TextAlignment) -> NSTextAlignment {
        switch alignment {
        case .leading: return .left
        case .center: return .center
        case .trailing: return .right
        }
    }

    static func alignmentTag(_ alignment: TextAlignment) -> Int {
        switch alignment {
        case .leading: return 0
        case .center: return 1
        case .trailing: return 2
        }
    }

    static func colorSignature(_ color: Color, traitCollection: UITraitCollection) -> UInt32 {
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0
        UIColor(color).resolvedColor(with: traitCollection).getRed(&r, green: &g, blue: &b, alpha: &a)
        let ri = UInt32(max(0, min(255, Int(r * 255))))
        let gi = UInt32(max(0, min(255, Int(g * 255))))
        let bi = UInt32(max(0, min(255, Int(b * 255))))
        let ai = UInt32(max(0, min(255, Int(a * 255))))
        return (ri << 24) | (gi << 16) | (bi << 8) | ai
    }
}
#endif
