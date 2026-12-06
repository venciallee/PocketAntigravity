import SwiftUI
import AntigravityData
#if canImport(PDFKit)
import PDFKit
#endif
#if canImport(WebKit)
import WebKit
#endif
#if canImport(UIKit)
import UIKit
#endif

/// Rich native viewer for PDF documents (`PDFKit`), Jupyter Notebooks (`.ipynb` Preview/Raw + Cell Comment),
/// Fullscreen Images (drag-to-select region comments), Video assets, and Generative UI / URL HTML artifacts (`WKWebView`).
public struct RichArtifactViewerSheet: View {
    @Bindable private var store: AntigravitySessionStore
    private let artifactPath: String
    @State private var showRawNotebook: Bool = false
    @State private var commentDraft: String = ""
    @State private var selectedRegion: CGRect? = nil
    @State private var dragStart: CGPoint? = nil
    @State private var resolvedResource: ResolvedEmbedResource? = nil
    @State private var isLoadingResource: Bool = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    public init(store: AntigravitySessionStore, artifactPath: String) {
        self.store = store
        self.artifactPath = artifactPath
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var artifact: ArtifactSnapshot? {
        store.activeArtifacts.first(where: { $0.artifactPath == artifactPath })
            ?? store.conversationOverview.artifacts.first(where: { $0.artifactPath == artifactPath })
    }

    public var body: some View {
        NavigationStack {
            Group {
                if let art = artifact {
                    switch art.kind {
                    case .pdfDocument:
                        pdfArtifactView(art)
                    case .jupyterNotebook:
                        jupyterArtifactView(art)
                    case .imageAsset:
                        imageAnnotationArtifactView(art)
                    case .videoAsset:
                        videoArtifactView(art)
                    case .generativeUIHTML, .urlBookmark:
                        webArtifactView(art)
                    case .unsupportedAsset:
                        unsupportedArtifactView(art)
                    default:
                        markdownFallbackView(art)
                    }
                } else {
                    Text(lang.t("Artifact not found: \(artifactPath)", "未找到产物：\(artifactPath)"))
                        .font(.system(size: 14))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .navigationTitle(artifact?.title ?? lang.t("Artifact Viewer", "产物查看器"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(lang.t("Done", "完成")) {
                        store.presentedSheet = nil
                        dismiss()
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
        }
        .accessibilityIdentifier("sheet_rich_artifact_viewer")
        .task(id: artifactPath) {
            guard let art = artifact else { return }
            let needsRemote = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                || art.kind == .imageAsset
                || art.kind == .videoAsset
                || art.kind == .pdfDocument
            guard needsRemote else { return }
            isLoadingResource = true
            defer { isLoadingResource = false }
            resolvedResource = await store.resolveEmbedResource(uri: art.artifactPath)
        }
    }

    // MARK: - PDF Viewer (`PDFKit`)

    private func pdfArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: 12) {
            #if canImport(PDFKit) && canImport(UIKit)
            if let resolvedData = resolvedResource?.binaryData, !resolvedData.isEmpty {
                SandboxedPDFPreviewView(data: resolvedData)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
            } else if !art.content.isEmpty {
                PDFKitDocumentContainer(base64OrPath: art.content, fallbackTitle: art.title)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
            } else if isLoadingResource {
                ProgressView()
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                Text(lang.t("PDF preview unavailable: \(art.title)", "暂无法预览 PDF：\(art.title)"))
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            #else
            Text(lang.t("PDF preview: \(art.title)", "PDF 预览：\(art.title)"))
                .foregroundStyle(AntigravityTheme.inkReading)
            #endif

            HStack(spacing: 10) {
                TextField(lang.t("Comment or quote PDF passage...", "评论或引用 PDF 段落…"), text: $commentDraft)
                    .font(.system(size: 14))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(10)
                    .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 12))
                Button(lang.t("Quote", "引用")) {
                    let quote = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    store.quoteDiffLinesToComposer(
                        filePath: art.artifactPath,
                        startLine: 1,
                        endLine: 1,
                        snippet: quote.isEmpty ? art.title : quote
                    )
                    commentDraft = ""
                    store.presentedSheet = nil
                    dismiss()
                }
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .padding(.horizontal, 14)
                .frame(minHeight: 40)
                .background(AntigravityTheme.accentPeriwinkle, in: RoundedRectangle(cornerRadius: 12))
            }
        }
        .padding(16)
    }

    // MARK: - Jupyter Notebook (`.ipynb`) Viewer

    private func jupyterArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: 12) {
            Picker(lang.t("Mode", "模式"), selection: $showRawNotebook) {
                Text(lang.t("Preview", "预览")).tag(false)
                Text(lang.t("Raw JSON", "原始 JSON")).tag(true)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16)
            .padding(.top, 8)

            if showRawNotebook {
                ScrollView {
                    Text(art.content)
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                }
            } else if let doc = JupyterNotebookDocument.parse(jsonString: art.content) {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Label(lang.t("Kernel: \(doc.kernelName)", "内核：\(doc.kernelName)"), systemImage: "cpu")
                                .font(.system(size: 12, weight: .semibold, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            Spacer()
                            Text(lang.t("\(doc.cells.count) cells", "\(doc.cells.count) 个单元格"))
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        ForEach(Array(doc.cells.enumerated()), id: \.element.id) { idx, cell in
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Text(cell.cellType == .code ? "In [\(cell.executionCount.map(String.init) ?? " ")]:" : "Markdown #\(idx + 1)")
                                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                    Spacer()
                                    Button(lang.t("Comment", "评论")) {
                                        store.quoteDiffLinesToComposer(
                                            filePath: art.artifactPath,
                                            startLine: idx + 1,
                                            endLine: idx + 1,
                                            snippet: String(cell.source.prefix(240))
                                        )
                                        store.presentedSheet = nil
                                        dismiss()
                                    }
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                }
                                Text(cell.source)
                                    .font(cell.cellType == .code ? .system(size: 12, design: .monospaced) : .system(size: 14))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(10)
                                    .background(AntigravityTheme.surfaceObsidian, in: RoundedRectangle(cornerRadius: 10))
                                ForEach(cell.outputs) { out in
                                    if let errVal = out.errorValue {
                                        Text("\(out.errorName ?? lang.t("Error", "错误")): \(errVal)")
                                            .font(.system(size: 12, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.statusError)
                                    } else if let txt = out.text, !txt.isEmpty {
                                        Text(txt)
                                            .font(.system(size: 12, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.statusDone)
                                    }
                                }
                            }
                            .padding(12)
                            .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
                        }
                    }
                    .padding(16)
                }
            } else {
                Text(lang.t("Unable to parse Jupyter Notebook JSON.", "无法解析 Jupyter Notebook JSON。"))
                    .font(.system(size: 14))
                    .foregroundStyle(AntigravityTheme.statusError)
                    .padding()
            }
        }
    }

    // MARK: - Fullscreen Image + Drag-to-Select Region Commenting

    private func imageAnnotationArtifactView(_ art: ArtifactSnapshot) -> some View {
        let existingComments = store.imageRegionComments.filter { $0.artifactPath == art.artifactPath }
        let decodedImage: UIImage? = {
            #if canImport(UIKit)
            if let data = resolvedResource?.binaryData, let img = UIImage(data: data) {
                return img
            }
            let trimmed = art.content.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty,
               let data = Data(base64Encoded: trimmed, options: .ignoreUnknownCharacters),
               let img = UIImage(data: data) {
                return img
            }
            return nil
            #else
            return nil
            #endif
        }()
        return VStack(spacing: 12) {
            GeometryReader { geo in
                ZStack(alignment: .topLeading) {
                    RoundedRectangle(cornerRadius: 16)
                        .fill(AntigravityTheme.surfaceCard)
                        .overlay(
                            Group {
                                #if canImport(UIKit)
                                if let decodedImage {
                                    Image(uiImage: decodedImage)
                                        .resizable()
                                        .scaledToFit()
                                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                                        .clipShape(RoundedRectangle(cornerRadius: 16))
                                } else if isLoadingResource {
                                    ProgressView().tint(AntigravityTheme.accentPeriwinkle)
                                } else {
                                    VStack(spacing: 8) {
                                        Image(systemName: "photo.artframe")
                                            .font(.system(size: 40))
                                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                        Text(art.title)
                                            .font(.system(size: 14, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                        Text(lang.t("Drag across image to annotate a specific region", "在图片上拖动以标注特定区域"))
                                            .font(.system(size: 12))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                    }
                                }
                                #else
                                Text(art.title)
                                #endif
                            }
                        )

                    ForEach(existingComments) { item in
                        Rectangle()
                            .stroke(AntigravityTheme.statusWaiting, lineWidth: 2)
                            .background(AntigravityTheme.statusWaiting.opacity(0.16))
                            .frame(
                                width: item.normalizedWidth * geo.size.width,
                                height: item.normalizedHeight * geo.size.height
                            )
                            .offset(
                                x: item.normalizedX * geo.size.width,
                                y: item.normalizedY * geo.size.height
                            )
                    }

                    if let rect = selectedRegion {
                        Rectangle()
                            .stroke(AntigravityTheme.accentPeriwinkle, lineWidth: 2)
                            .background(AntigravityTheme.accentPeriwinkle.opacity(0.18))
                            .frame(width: rect.width, height: rect.height)
                            .offset(x: rect.minX, y: rect.minY)
                    }
                }
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 8)
                        .onChanged { value in
                            if dragStart == nil { dragStart = value.startLocation }
                            let start = dragStart ?? value.startLocation
                            let x = min(start.x, value.location.x)
                            let y = min(start.y, value.location.y)
                            let w = abs(value.location.x - start.x)
                            let h = abs(value.location.y - start.y)
                            selectedRegion = CGRect(x: x, y: y, width: max(12, w), height: max(12, h))
                        }
                        .onEnded { _ in
                            dragStart = nil
                        }
                )
            }
            .frame(height: 300)

            HStack(spacing: 10) {
                TextField(lang.t("Comment on selected region...", "评论所选区域…"), text: $commentDraft)
                    .font(.system(size: 14))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(10)
                    .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 12))
                Button(lang.t("Add", "添加")) {
                    let body = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !body.isEmpty else { return }
                    let rect = selectedRegion ?? CGRect(x: 40, y: 40, width: 120, height: 80)
                    store.addImageRegionComment(
                        ImageRegionComment(
                            artifactPath: art.artifactPath,
                            normalizedX: Double(rect.minX / 360.0),
                            normalizedY: Double(rect.minY / 300.0),
                            normalizedWidth: Double(rect.width / 360.0),
                            normalizedHeight: Double(rect.height / 300.0),
                            body: body
                        )
                    )
                    commentDraft = ""
                    selectedRegion = nil
                }
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                .padding(.horizontal, 14)
                .frame(minHeight: 40)
                .background(AntigravityTheme.accentPeriwinkle, in: RoundedRectangle(cornerRadius: 12))
            }

            if !existingComments.isEmpty {
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        ForEach(existingComments) { item in
                            Text(lang.t(
                                "Region (\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%): \(item.body)",
                                "区域（\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%）：\(item.body)"
                            ))
                                .font(.system(size: 13))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 10))
                        }
                    }
                }
            }
        }
        .padding(16)
    }

    // MARK: - Video Artifact Player (`AVKit`)

    private func videoArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: 12) {
            #if canImport(AVKit) && canImport(UIKit)
            if let data = resolvedResource?.binaryData, !data.isEmpty {
                SandboxedVideoPlayerView(
                    binaryData: data,
                    remoteURL: nil,
                    fileNameHint: art.title.isEmpty ? art.artifactPath : art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: 14))
            } else if let remoteURL = URL(string: art.content),
                      (art.content.lowercased().hasPrefix("http://") || art.content.lowercased().hasPrefix("https://")) {
                SandboxedVideoPlayerView(
                    binaryData: nil,
                    remoteURL: remoteURL,
                    fileNameHint: art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: 14))
            } else if isLoadingResource {
                ProgressView()
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                Text(lang.t("Video preview unavailable: \(art.title)", "暂无法预览视频：\(art.title)"))
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            #else
            Text(lang.t("Video preview is available on iOS.", "视频预览仅在 iOS 上可用。"))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            #endif
        }
        .padding(16)
    }

    // MARK: - Generative UI / URL Artifact Sandboxed WebView

    private func webArtifactView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = !art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? art.content
            : (resolvedResource?.textContent ?? "")
        return Group {
            if effectiveContent.isEmpty && isLoadingResource {
                ProgressView()
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                #if canImport(WebKit) && canImport(UIKit)
                SandboxedArtifactWebView(htmlOrUrl: effectiveContent, isDarkMode: colorScheme == .dark)
                    .ignoresSafeArea(edges: .bottom)
                #else
                ScrollView {
                    Text(effectiveContent)
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(16)
                }
                #endif
            }
        }
    }

    private func unsupportedArtifactView(_ art: ArtifactSnapshot) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 10) {
                    Image(systemName: "doc.questionmark")
                        .font(.system(size: 22, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(art.title)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        if let rawKind = art.rawKindName, !rawKind.isEmpty {
                            Text(lang.t("Format: \(rawKind)", "格式：\(rawKind)"))
                                .font(.system(size: 12, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                    }
                    Spacer()
                }
                if !art.summary.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(art.summary)
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                Text(art.artifactPath)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 10))
                Text(lang.t(
                    "This artifact format isn't natively previewable in this iOS build yet. Open it in Antigravity Desktop or update the iOS app.",
                    "当前 iOS 版本暂不支持原生预览此产物格式。请在 Antigravity 桌面端打开，或更新 iOS 客户端。"
                ))
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                #if canImport(UIKit)
                Button {
                    UIPasteboard.general.string = art.artifactPath
                } label: {
                    Label(lang.t("Copy Artifact Path", "复制产物路径"), systemImage: "doc.on.doc")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .frame(maxWidth: .infinity, minHeight: 42)
                        .background(AntigravityTheme.accentPeriwinkle, in: RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(.plain)
                #endif
            }
            .padding(16)
        }
    }

    private func markdownFallbackView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (resolvedResource?.textContent ?? "")
            : art.content
        return Group {
            if effectiveContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && isLoadingResource {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Loading artifact…", "正在加载产物内容…"))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if effectiveContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: "doc.text")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Text(lang.t("Content unavailable", "暂无法加载内容"))
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(FilePatchDiff.cleanDisplayFilePath(art.artifactPath))
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    AntigravityMarkdownView(markdown: effectiveContent, variant: .assistant)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(16)
                }
            }
        }
    }
}

#if canImport(PDFKit) && canImport(UIKit)
private struct PDFKitDocumentContainer: UIViewRepresentable {
    let base64OrPath: String
    let fallbackTitle: String

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.backgroundColor = AntigravityTheme.dynamicUIColor(
            dark: AntigravityTheme.RGB(0x0F1014),
            light: AntigravityTheme.RGB(0xECEEF4)
        )
        if let data = Data(base64Encoded: base64OrPath), let doc = PDFDocument(data: data) {
            view.document = doc
        } else if let url = URL(string: base64OrPath), url.isFileURL, let doc = PDFDocument(url: url) {
            view.document = doc
        }
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {}
}
#endif

#if canImport(WebKit) && canImport(UIKit)
private struct SandboxedArtifactWebView: UIViewRepresentable {
    let htmlOrUrl: String
    let isDarkMode: Bool

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = .clear
        loadContent(into: webView, coordinator: context.coordinator)
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        loadContent(into: uiView, coordinator: context.coordinator)
    }

    private func loadContent(into webView: WKWebView, coordinator: Coordinator) {
        let signature = "\(isDarkMode)|\(htmlOrUrl)"
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.lastLoadedSignature = signature
        let trimmed = htmlOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("http"), let url = URL(string: trimmed) {
            webView.load(URLRequest(url: url))
        } else {
            let wrapped = AntigravityEmbedHTMLWrapper.wrapHTML(htmlOrUrl, isDarkMode: isDarkMode)
            webView.loadHTMLString(wrapped, baseURL: nil)
        }
    }

    @MainActor
    final class Coordinator {
        var lastLoadedSignature: String = ""
    }
}
#endif
