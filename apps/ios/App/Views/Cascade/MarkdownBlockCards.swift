import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Carousel Card (` ````carousel ... <!-- slide --> ... ```` `)

internal struct MarkdownCarouselCardView: View {
    let slides: [[MarkdownBlock]]
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @State private var activeIndex: Int = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Image(systemName: "rectangle.stack")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                Text(lang.t("Carousel", "轮播卡片"))
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkLabel)
                Spacer()
                Text("\(min(activeIndex + 1, max(1, slides.count))) / \(slides.count)")
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(AntigravityTheme.surfaceSubtleBox)

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            if !slides.isEmpty {
                let safeIdx = min(max(0, activeIndex), slides.count - 1)
                AnyView(AntigravityMarkdownBlocksView(blocks: slides[safeIdx], variant: variant, store: store))
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if slides.count > 1 {
                    HStack(spacing: 12) {
                        Button {
                            withAnimation(.easeInOut(duration: 0.16)) {
                                activeIndex = max(0, activeIndex - 1)
                            }
                        } label: {
                            Image(systemName: "chevron.left")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(activeIndex > 0 ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary.opacity(0.4))
                                .frame(width: 30, height: 28)
                                .background(AntigravityTheme.surfaceElevated)
                                .clipShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .disabled(activeIndex == 0)

                        Spacer()

                        HStack(spacing: 5) {
                            ForEach(0..<slides.count, id: \.self) { idx in
                                Circle()
                                    .fill(idx == activeIndex ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkMuted.opacity(0.45))
                                    .frame(width: idx == activeIndex ? 7 : 5, height: idx == activeIndex ? 7 : 5)
                            }
                        }

                        Spacer()

                        Button {
                            withAnimation(.easeInOut(duration: 0.16)) {
                                activeIndex = min(slides.count - 1, activeIndex + 1)
                            }
                        } label: {
                            Image(systemName: "chevron.right")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(activeIndex + 1 < slides.count ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary.opacity(0.4))
                                .frame(width: 30, height: 28)
                                .background(AntigravityTheme.surfaceElevated)
                                .clipShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .disabled(activeIndex + 1 >= slides.count)
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 10)
                }
            }
        }
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

// MARK: - Collapsible `<details>` Disclosure Card

internal struct MarkdownDetailsCardView: View {
    let summary: [MarkdownInline]
    let innerBlocks: [MarkdownBlock]
    let store: AntigravitySessionStore?
    @State private var isExpanded: Bool

    init(
        summary: [MarkdownInline],
        innerBlocks: [MarkdownBlock],
        isOpenByDefault: Bool,
        store: AntigravitySessionStore?
    ) {
        self.summary = summary
        self.innerBlocks = innerBlocks
        self.store = store
        self._isExpanded = State(initialValue: isOpenByDefault)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) {
                    isExpanded.toggle()
                }
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: isExpanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(width: 14)
                    Text(
                        MarkdownInlineBuilder.build(
                            summary,
                            baseSize: 14.0,
                            baseWeight: .semibold,
                            defaultColor: AntigravityTheme.inkReading
                        )
                    )
                    .multilineTextAlignment(.leading)
                    Spacer()
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isExpanded && !innerBlocks.isEmpty {
                Rectangle()
                    .fill(AntigravityTheme.subtleDivider)
                    .frame(height: 1)

                AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                    .padding(12)
            }
        }
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - `<plugin-card>` Connection Card

internal struct MarkdownPluginCardView: View {
    let catalogId: String
    let explicitTitle: String?
    @Environment(\.appLanguage) private var lang

    private var displayTitle: String {
        if let explicitTitle, !explicitTitle.isEmpty { return explicitTitle }
        return catalogId
            .replacingOccurrences(of: "-", with: " ")
            .replacingOccurrences(of: "_", with: " ")
            .capitalized
    }

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(AntigravityTheme.syntaxKeyword.opacity(0.16))
                    .frame(width: 36, height: 36)
                Image(systemName: "puzzlepiece.extension.fill")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.syntaxKeyword)
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(displayTitle)
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(lang.t("Plugin · Connect in Antigravity Plugins", "插件 · 在 Antigravity 插件中连接"))
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }

            Spacer()
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AntigravityTheme.syntaxKeyword.opacity(0.28), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

// MARK: - Standalone Image Block (`![alt](url)` & `<img src="..." />`)

internal struct MarkdownImageBlockView: View {
    let alt: String
    let src: String
    let title: String?
    let store: AntigravitySessionStore?

    @Environment(\.appLanguage) private var lang
    @State private var resolved: ResolvedEmbedResource?
    @State private var isLoading: Bool
    @State private var showFullScreen: Bool = false

    init(
        alt: String,
        src: String,
        title: String?,
        store: AntigravitySessionStore?
    ) {
        self.alt = alt
        self.src = src
        self.title = title
        self.store = store

        let trimmed = src.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = trimmed.lowercased()
        let isHttp = lower.hasPrefix("https://") || lower.hasPrefix("http://")
        let initialResolved: ResolvedEmbedResource? = {
            guard !isHttp, !trimmed.isEmpty else { return nil }
            if let cached = store?.cachedEmbedResource(for: trimmed) {
                return cached
            }
            if lower.hasPrefix("data:") {
                return ResolvedEmbedResource.decodeDataURI(trimmed)
            }
            return nil
        }()
        self._resolved = State(initialValue: initialResolved)
        self._isLoading = State(initialValue: !isHttp && !trimmed.isEmpty && initialResolved == nil)
    }

    private var captionText: String {
        let primary = !alt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? alt
            : (title ?? MarkdownLinkFormatting.shortFileBadge(src))
        return primary.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        let lower = src.lowercased()
        VStack(alignment: .leading, spacing: 6) {
            if lower.hasPrefix("https://") || lower.hasPrefix("http://"), let url = URL(string: src) {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .success(let image):
                        image
                            .resizable()
                            .scaledToFit()
                            .frame(maxWidth: .infinity, maxHeight: 360)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .onTapGesture {
                                AntigravityHaptics.selection()
                                showFullScreen = true
                            }
                            .accessibilityAddTraits(.isButton)
                            .accessibilityLabel(lang.t("Preview image \(captionText)", "预览图片 \(captionText)"))
                    case .failure:
                        fallbackImageCard
                    case .empty:
                        HStack(spacing: 8) {
                            ProgressView().tint(AntigravityTheme.accentPeriwinkle)
                            Text(lang.t("Loading image…", "正在加载图片…"))
                                .font(.system(size: 12.5))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .frame(maxWidth: .infinity, minHeight: 80)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    @unknown default:
                        fallbackImageCard
                    }
                }
            } else if let res = resolved, res.isSVG, res.textContent != nil {
                MarkdownAgentEmbedCardView(
                    src: src,
                    explicitTitle: captionText,
                    kind: .svg,
                    isStreamingIncomplete: false,
                    store: store
                )
            } else if let data = resolved?.binaryData {
                #if canImport(UIKit)
                if let uiImg = AntigravityImageCache.thumbnail(
                    cacheKey: "md-img:\(src):\(data.count)",
                    binaryData: data,
                    maxPixelSide: 960
                ) {
                    Image(uiImage: uiImg)
                        .resizable()
                        .scaledToFit()
                        .frame(maxWidth: .infinity, maxHeight: 360)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .onTapGesture { showFullScreen = true }
                } else {
                    fallbackImageCard
                }
                #else
                fallbackImageCard
                #endif
            } else if isLoading {
                HStack(spacing: 8) {
                    ProgressView().tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Loading \(MarkdownLinkFormatting.shortFileBadge(src))…", "正在加载 \(MarkdownLinkFormatting.shortFileBadge(src))…"))
                        .font(.system(size: 12.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(12)
                .frame(maxWidth: .infinity, minHeight: 80, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            } else {
                fallbackImageCard
            }

            if !captionText.isEmpty {
                Text(captionText)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .task(id: src) {
            guard !lower.hasPrefix("https://") && !lower.hasPrefix("http://") else {
                isLoading = false
                return
            }
            if let cached = store?.cachedEmbedResource(for: src) {
                resolved = cached
                isLoading = false
                return
            }
            if resolved != nil {
                isLoading = false
                return
            }
            isLoading = true
            defer { isLoading = false }
            if let store {
                resolved = await store.resolveEmbedResource(uri: src)
            } else if lower.hasPrefix("data:") {
                resolved = ResolvedEmbedResource.decodeDataURI(src)
            }
        }
        #if os(iOS)
        .fullScreenCover(isPresented: $showFullScreen) {
            let isHttp = lower.hasPrefix("https://") || lower.hasPrefix("http://")
            FullScreenImagePreviewSheet(
                items: [
                    ImagePreviewItem(
                        id: "md-img-\(src)",
                        title: captionText.isEmpty ? lang.t("Image", "图片") : captionText,
                        mimeType: resolved?.mimeType ?? ResolvedEmbedResource.inferredMimeType(for: src),
                        binaryData: resolved?.binaryData,
                        remoteURL: isHttp ? URL(string: src) : nil,
                        hostResourceURI: isHttp ? nil : src
                    )
                ],
                initialIndex: 0,
                store: store
            )
        }
        #else
        .sheet(isPresented: $showFullScreen) {
            EmbedFullScreenModalView(title: captionText.isEmpty ? lang.t("Image", "图片") : captionText, src: src, resolved: resolved)
        }
        #endif
    }

    private var fallbackImageCard: some View {
        HStack(spacing: 10) {
            Image(systemName: "photo")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            VStack(alignment: .leading, spacing: 2) {
                Text(captionText.isEmpty ? lang.t("Host Image", "主机图片") : captionText)
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(MarkdownLinkFormatting.shortFileBadge(src))
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }
            Spacer()
            Button(lang.t("Copy", "复制")) {
                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(src))
            }
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            .buttonStyle(.plain)
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - Footnote Section View

internal struct MarkdownFootnoteSectionView: View {
    let items: [MarkdownFootnoteItem]

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)
                .padding(.vertical, 2)

            ForEach(items) { item in
                HStack(alignment: .top, spacing: 6) {
                    Text("[\(item.label)]")
                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .padding(.top, 2)
                        .fixedSize()
                        .layoutPriority(1)
                    RichMarkdownInlineBlockView(
                        inlines: item.inlines,
                        baseSize: 12.5,
                        baseWeight: .regular,
                        defaultColor: AntigravityTheme.inkSecondary,
                        lineSpacing: 2.0
                    )
                }
            }
        }
    }
}

// MARK: - Fenced Code Block Card (Syntax Highlighting + Wrap Toggle + Copy + Diff Coloring)

internal struct MarkdownCodeBlockCardView: View {
    let language: String?
    let code: String
    @Environment(\.appLanguage) private var lang
    @State private var didCopy: Bool = false
    @State private var wrapLines: Bool = false

    private var normalizedLanguage: String {
        let trimmed = (language ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "code" : trimmed.lowercased()
    }

    private var isDiffBlock: Bool {
        normalizedLanguage == "diff" || normalizedLanguage == "patch"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Text(normalizedLanguage)
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                Spacer()

                Button {
                    withAnimation(.easeInOut(duration: 0.14)) {
                        wrapLines.toggle()
                    }
                } label: {
                    Text(wrapLines ? lang.t("Scroll", "滚动") : lang.t("Wrap", "换行"))
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    MarkdownClipboardHelper.copyText(code)
                    withAnimation(.easeInOut(duration: 0.15)) {
                        didCopy = true
                    }
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.6))
                        withAnimation(.easeInOut(duration: 0.15)) {
                            didCopy = false
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 10.5, weight: .semibold))
                        Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                            .font(.system(size: 11.5, weight: .semibold))
                    }
                    .foregroundStyle(didCopy ? AntigravityTheme.statusDone : AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(AntigravityTheme.surfaceSubtleBox)

            Rectangle()
                .fill(AntigravityTheme.subtleDivider)
                .frame(height: 1)

            if wrapLines {
                codeBodyView
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    codeBodyView
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCodeBlock)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder
    private var codeBodyView: some View {
        if isDiffBlock {
            diffColoredCodeBody
                .padding(12)
        } else {
            Text(MarkdownSyntaxHighlighter.highlight(code: code.isEmpty ? " " : code, language: normalizedLanguage))
                .lineSpacing(2.5)
                .textSelection(.enabled)
                .padding(12)
        }
    }

    private var diffColoredCodeBody: some View {
        let lines = code.components(separatedBy: "\n")
        return VStack(alignment: .leading, spacing: 2) {
            ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                Text(line.isEmpty ? " " : line)
                    .font(.system(size: 12.5, weight: .regular, design: .monospaced))
                    .foregroundStyle(diffLineColor(line))
                    .padding(.horizontal, 4)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(diffLineBackground(line))
                    .textSelection(.enabled)
            }
        }
    }

    private func diffLineColor(_ line: String) -> Color {
        if line.hasPrefix("+++") || line.hasPrefix("---") {
            return AntigravityTheme.inkSecondary
        } else if line.hasPrefix("+") {
            return AntigravityTheme.statusDone
        } else if line.hasPrefix("-") {
            return AntigravityTheme.statusError
        } else if line.hasPrefix("@@") {
            return AntigravityTheme.accentPeriwinkle
        }
        return AntigravityTheme.inkReading
    }

    private func diffLineBackground(_ line: String) -> Color {
        if line.hasPrefix("+++") || line.hasPrefix("---") {
            return Color.clear
        } else if line.hasPrefix("+") {
            return AntigravityTheme.surfaceDiffAdd
        } else if line.hasPrefix("-") {
            return AntigravityTheme.surfaceDiffRemove
        }
        return Color.clear
    }
}

/// Zero-dependency adaptive Light/Dark single-pass syntax highlighter for common languages.
internal enum MarkdownSyntaxHighlighter {
    private static let monoFont = Font.system(size: 12.5, weight: .regular, design: .monospaced)

    private static let commonKeywords: Set<String> = [
        "func", "let", "var", "struct", "class", "enum", "actor", "protocol", "extension",
        "import", "public", "private", "internal", "fileprivate", "static", "final", "override",
        "async", "await", "throws", "throw", "try", "catch", "return", "guard", "if", "else",
        "switch", "case", "default", "for", "while", "in", "where", "do", "break", "continue",
        "defer", "init", "self", "Self", "nil", "true", "false", "some", "any", "nonisolated",
        "package", "type", "interface", "go", "chan", "select", "range", "map", "make", "new",
        "const", "function", "export", "from", "as", "typeof", "keyof", "readonly", "void",
        "def", "lambda", "with", "yield", "pass", "None", "True", "False", "and", "or", "not",
        "fn", "mut", "pub", "impl", "trait", "match", "use", "mod", "crate", "ref",
        "SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "DELETE", "CREATE", "TABLE",
        "JOIN", "LEFT", "INNER", "ON", "GROUP", "ORDER", "BY", "LIMIT", "AS", "AND", "OR", "NOT"
    ]

    private struct HighlightCacheKey: Hashable {
        let language: String
        let code: String
    }

    @MainActor
    private static var highlightCache: [HighlightCacheKey: AttributedString] = [:]
    @MainActor
    private static var highlightCacheOrder: [HighlightCacheKey] = []
    private static let highlightCacheCapacity: Int = 128

    @MainActor
    static func highlight(code: String, language: String) -> AttributedString {
        guard code.count <= 12_000 else {
            var plain = AttributedString(code)
            plain.swiftUI.font = monoFont
            plain.swiftUI.foregroundColor = AntigravityTheme.syntaxPlain
            return plain
        }

        let cacheKey = HighlightCacheKey(language: language, code: code)
        if let hit = highlightCache[cacheKey] {
            return hit
        }

        let hashComments = ["python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "toml"].contains(language)
        let slashComments = !hashComments && language != "sql"
        let dashComments = (language == "sql")

        let chars = Array(code)
        var out = AttributedString()
        var i = 0

        func appendToken(_ str: String, color: Color, italic: Bool = false) {
            var seg = AttributedString(str)
            seg.swiftUI.font = italic ? monoFont.italic() : monoFont
            seg.swiftUI.foregroundColor = color
            out.append(seg)
        }

        while i < chars.count {
            let ch = chars[i]

            // Line comments (`//`, `#`, `--`)
            if (slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "/")
                || (hashComments && ch == "#")
                || (dashComments && ch == "-" && i + 1 < chars.count && chars[i + 1] == "-") {
                let start = i
                while i < chars.count && chars[i] != "\n" { i += 1 }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment, italic: true)
                continue
            }

            // Block comment (`/* ... */`)
            if slashComments && ch == "/" && i + 1 < chars.count && chars[i + 1] == "*" {
                let start = i
                i += 2
                while i + 1 < chars.count && !(chars[i] == "*" && chars[i + 1] == "/") { i += 1 }
                i = min(chars.count, i + 2)
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxComment, italic: true)
                continue
            }

            // String literal (`"..."` or `'...'`)
            if ch == "\"" || ch == "'" {
                let quote = ch
                let start = i
                i += 1
                while i < chars.count && chars[i] != "\n" {
                    if chars[i] == "\\" && i + 1 < chars.count {
                        i += 2
                        continue
                    }
                    if chars[i] == quote {
                        i += 1
                        break
                    }
                    i += 1
                }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxString)
                continue
            }

            // Decorator / Swift attribute (`@MainActor`, `@Observable`, `@testable`)
            if ch == "@" && i + 1 < chars.count && chars[i + 1].isLetter {
                let start = i
                i += 1
                while i < chars.count && (chars[i].isLetter || chars[i].isNumber || chars[i] == "_") { i += 1 }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxProperty)
                continue
            }

            // Number literal
            if ch.isASCII && ch.isNumber {
                let start = i
                while i < chars.count && (chars[i].isHexDigit || chars[i] == "." || chars[i] == "_" || chars[i] == "x" || chars[i] == "X") {
                    i += 1
                }
                appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxNumber)
                continue
            }

            // Identifier / Keyword / PascalCase Type / Function / Property
            if ch.isLetter || ch == "_" {
                let start = i
                while i < chars.count && (chars[i].isLetter || chars[i].isNumber || chars[i] == "_") { i += 1 }
                let word = String(chars[start..<i])
                let isFollowedByParen = i < chars.count && chars[i] == "("
                let isPrecededByDot = start > 0 && chars[start - 1] == "."
                if commonKeywords.contains(word) || (language == "sql" && commonKeywords.contains(word.uppercased())) {
                    appendToken(word, color: AntigravityTheme.syntaxKeyword)
                } else if let first = word.first, first.isASCII && first.isUppercase && word.count >= 2 {
                    appendToken(word, color: AntigravityTheme.syntaxType)
                } else if isFollowedByParen {
                    appendToken(word, color: AntigravityTheme.syntaxFunction)
                } else if isPrecededByDot {
                    appendToken(word, color: AntigravityTheme.syntaxProperty)
                } else {
                    appendToken(word, color: AntigravityTheme.syntaxPlain)
                }
                continue
            }

            // Batch plain punctuation / whitespace
            let start = i
            i += 1
            while i < chars.count {
                let c = chars[i]
                if c.isLetter || c == "_" || (c.isASCII && c.isNumber) || c == "\"" || c == "'" || c == "/" || c == "#" || c == "@" || (dashComments && c == "-") {
                    break
                }
                i += 1
            }
            appendToken(String(chars[start..<i]), color: AntigravityTheme.syntaxPlain)
        }

        highlightCache[cacheKey] = out
        highlightCacheOrder.append(cacheKey)
        if highlightCacheOrder.count > highlightCacheCapacity {
            let evicted = highlightCacheOrder.removeFirst()
            highlightCache.removeValue(forKey: evicted)
        }
        return out
    }
}

// MARK: - Blockquote & GitHub Alert Callout Card (`[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`)

internal struct MarkdownBlockquoteCardView: View {
    let alert: MarkdownAlertKind?
    let innerBlocks: [MarkdownBlock]
    let store: AntigravitySessionStore?

    var body: some View {
        if let alert {
            let accent = alertAccent(for: alert)
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 6) {
                    Image(systemName: alert.semanticIcon.sfSymbolName)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(accent)
                    Text(alert.displayTitle)
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(accent)
                }

                if !innerBlocks.isEmpty {
                    AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(accent.opacity(0.08))
            .overlay(alignment: .leading) {
                Rectangle()
                    .fill(accent)
                    .frame(width: 3)
            }
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(accent.opacity(0.24), lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        } else {
            AnyView(AntigravityMarkdownBlocksView(blocks: innerBlocks, variant: .blockquote, store: store))
                .padding(.leading, 13)
                .padding(.vertical, 2)
                .frame(maxWidth: .infinity, alignment: .leading)
                .overlay(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 1.5, style: .continuous)
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(0.45))
                        .frame(width: 3)
                        .padding(.vertical, 2)
                }
        }
    }

    private func alertAccent(for kind: MarkdownAlertKind) -> Color {
        switch kind {
        case .note: return AntigravityTheme.accentPeriwinkle
        case .tip: return AntigravityTheme.statusDone
        case .important: return AntigravityTheme.syntaxKeyword
        case .warning: return AntigravityTheme.statusWaiting
        case .caution: return AntigravityTheme.statusError
        }
    }
}

// MARK: - GFM Pipe & HTML Table Card (Adaptive Column Widths + Multi-Line Safe Rows + Horizontal Scroll)

internal struct MarkdownTableCardView: View {
    let headers: [[MarkdownInline]]
    let alignments: [MarkdownTableAlignment]
    let rows: [[[MarkdownInline]]]

    @Environment(\.colorScheme) private var colorScheme
    @State private var cardWidth: CGFloat = 0

    private static let cellHorizontalPadding: CGFloat = 12
    private static let minColumnContentWidth: CGFloat = 36
    private static let maxColumnContentWidth: CGFloat = 260

    private var columnCount: Int {
        max(headers.count, rows.map(\.count).max() ?? 0)
    }

    var body: some View {
        let cols = columnCount
        if cols > 0 {
            let contentWidths = resolvedColumnContentWidths(columnCount: cols, availableCardWidth: cardWidth)
            let horizontalPadPerCol = Self.cellHorizontalPadding * 2
            let totalTableWidth = contentWidths.reduce(0) { $0 + $1 + horizontalPadPerCol }
            let isScrollable = cardWidth > 1 && totalTableWidth > cardWidth + 1

            ScrollView(.horizontal, showsIndicators: isScrollable) {
                VStack(alignment: .leading, spacing: 0) {
                    if !headers.isEmpty {
                        HStack(alignment: .top, spacing: 0) {
                            ForEach(0..<cols, id: \.self) { colIdx in
                                let headerInlines: [MarkdownInline] = colIdx < headers.count ? headers[colIdx] : []
                                let colContentWidth = contentWidths[colIdx]
                                RichMarkdownInlineBlockView(
                                    inlines: headerInlines,
                                    baseSize: 13.0,
                                    baseWeight: .semibold,
                                    defaultColor: AntigravityTheme.inkReading,
                                    lineSpacing: 3.0,
                                    textAlignment: textAlignment(for: colIdx),
                                    expandsToProposedWidth: true,
                                    maxLayoutWidth: colContentWidth
                                )
                                .frame(width: colContentWidth, alignment: frameAlignment(for: colIdx))
                                .frame(minHeight: 18, alignment: .top)
                                .padding(.horizontal, Self.cellHorizontalPadding)
                                .padding(.vertical, 9)
                            }
                        }
                        .frame(width: totalTableWidth, alignment: .leading)
                        .background(AntigravityTheme.surfaceSubtleBox)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("markdown-table-header")

                        if !rows.isEmpty {
                            Rectangle()
                                .fill(AntigravityTheme.subtleDivider)
                                .frame(width: totalTableWidth, height: 1)
                        }
                    }

                    ForEach(0..<rows.count, id: \.self) { rowIdx in
                        HStack(alignment: .top, spacing: 0) {
                            ForEach(0..<cols, id: \.self) { colIdx in
                                let cellInlines: [MarkdownInline] = colIdx < rows[rowIdx].count ? rows[rowIdx][colIdx] : []
                                let colContentWidth = contentWidths[colIdx]
                                RichMarkdownInlineBlockView(
                                    inlines: cellInlines,
                                    baseSize: 13.0,
                                    baseWeight: .regular,
                                    defaultColor: AntigravityTheme.inkLabel,
                                    lineSpacing: 3.5,
                                    textAlignment: textAlignment(for: colIdx),
                                    expandsToProposedWidth: true,
                                    maxLayoutWidth: colContentWidth
                                )
                                .frame(width: colContentWidth, alignment: frameAlignment(for: colIdx))
                                .frame(minHeight: 18, alignment: .top)
                                .padding(.horizontal, Self.cellHorizontalPadding)
                                .padding(.vertical, 8)
                            }
                        }
                        .frame(width: totalTableWidth, alignment: .leading)
                        .background(rowIdx.isMultiple(of: 2) ? Color.clear : AntigravityTheme.surfaceSubtleBox.opacity(0.5))
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("markdown-table-row-\(rowIdx)")

                        if rowIdx + 1 < rows.count {
                            Rectangle()
                                .fill(AntigravityTheme.subtleDivider)
                                .frame(width: totalTableWidth, height: 1)
                        }
                    }
                }
                .frame(width: totalTableWidth, alignment: .leading)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { proxy in
                floor(proxy.size.width)
            } action: { newWidth in
                if newWidth > 0 && abs(cardWidth - newWidth) > 0.5 {
                    cardWidth = newWidth
                }
            }
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("markdown-table-card")
        }
    }

    private func resolvedColumnContentWidths(columnCount cols: Int, availableCardWidth: CGFloat) -> [CGFloat] {
        guard cols > 0 else { return [] }
        let sampleRows = rows.prefix(40)
        var widths: [CGFloat] = []
        widths.reserveCapacity(cols)

        for colIdx in 0..<cols {
            var naturalWidth = Self.minColumnContentWidth
            if colIdx < headers.count {
                naturalWidth = max(
                    naturalWidth,
                    measureCellNaturalWidth(
                        inlines: headers[colIdx],
                        isHeader: true,
                        alignment: textAlignment(for: colIdx)
                    )
                )
            }
            for row in sampleRows where colIdx < row.count {
                naturalWidth = max(
                    naturalWidth,
                    measureCellNaturalWidth(
                        inlines: row[colIdx],
                        isHeader: false,
                        alignment: textAlignment(for: colIdx)
                    )
                )
            }
            widths.append(min(Self.maxColumnContentWidth, max(Self.minColumnContentWidth, ceil(naturalWidth))))
        }

        // Expand narrow tables proportionally to fill the card cleanly without trailing dead space.
        let totalHorizontalPadding = CGFloat(cols) * (Self.cellHorizontalPadding * 2)
        let contentSum = widths.reduce(0, +)
        let naturalTotal = contentSum + totalHorizontalPadding
        if availableCardWidth > 40, naturalTotal < availableCardWidth, contentSum > 0 {
            let extra = availableCardWidth - naturalTotal
            var distributed: CGFloat = 0
            for idx in 0..<cols {
                let share: CGFloat
                if idx + 1 == cols {
                    share = max(0, extra - distributed)
                } else {
                    share = floor(extra * (widths[idx] / contentSum))
                    distributed += share
                }
                widths[idx] += share
            }
        }
        return widths
    }

    private func measureCellNaturalWidth(
        inlines: [MarkdownInline],
        isHeader: Bool,
        alignment: TextAlignment
    ) -> CGFloat {
        guard !inlines.isEmpty else { return 0 }
        #if canImport(UIKit)
        let traits = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        return UIKitInlineAttributedBuilder.measureSingleLineWidth(
            inlines,
            baseSize: 13.0,
            baseWeight: isHeader ? .semibold : .regular,
            defaultColor: isHeader ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
            lineSpacing: isHeader ? 3.0 : 3.5,
            textAlignment: alignment,
            traitCollection: traits
        )
        #else
        let text = inlines.map(\.plainText).joined()
        let longestLine = text.split(separator: "\n").map(\.count).max() ?? text.count
        return CGFloat(longestLine) * 8.5 + 8.0
        #endif
    }

    private func textAlignment(for colIdx: Int) -> TextAlignment {
        guard colIdx < alignments.count else { return .leading }
        switch alignments[colIdx] {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    private func frameAlignment(for colIdx: Int) -> Alignment {
        guard colIdx < alignments.count else { return .topLeading }
        switch alignments[colIdx] {
        case .leading: return .topLeading
        case .center: return .top
        case .trailing: return .topTrailing
        }
    }
}

// MARK: - Display Math Block Card (`$$ ... $$` / `\[ ... \]`)

internal struct MarkdownMathBlockCardView: View {
    let latex: String

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            Text(MarkdownMathNormalizer.prettify(latex))
                .font(.system(size: 13.5, weight: .regular, design: .serif).italic())
                .foregroundStyle(AntigravityTheme.inkInlineCode)
                .textSelection(.enabled)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCodeBlock)
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}
