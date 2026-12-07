import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified Image Preview Model & Cache

public struct ImagePreviewItem: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let mimeType: String
    public let inlineBase64Data: String?
    public let thumbnailBase64Data: String?
    public let binaryData: Data?
    public let remoteURL: URL?
    public let hostResourceURI: String?

    public init(
        id: String,
        title: String,
        mimeType: String = "image/jpeg",
        inlineBase64Data: String? = nil,
        thumbnailBase64Data: String? = nil,
        binaryData: Data? = nil,
        remoteURL: URL? = nil,
        hostResourceURI: String? = nil
    ) {
        self.id = id
        self.title = title
        self.mimeType = mimeType
        self.inlineBase64Data = inlineBase64Data
        self.thumbnailBase64Data = thumbnailBase64Data
        self.binaryData = binaryData
        self.remoteURL = remoteURL
        self.hostResourceURI = hostResourceURI
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip) -> ImagePreviewItem {
        let lower = chip.targetUri.lowercased()
        let remote: URL? = (lower.hasPrefix("https://") || lower.hasPrefix("http://"))
            ? URL(string: chip.targetUri)
            : nil
        let hostUri: String? = (remote == nil && (lower.hasPrefix("file://") || lower.hasPrefix("data:")))
            ? chip.targetUri
            : nil
        return ImagePreviewItem(
            id: chip.id,
            title: chip.label,
            mimeType: chip.mimeType ?? "image/jpeg",
            inlineBase64Data: chip.inlineBase64Data,
            thumbnailBase64Data: nil,
            binaryData: nil,
            remoteURL: remote,
            hostResourceURI: hostUri
        )
    }

    public static func fromStepMedia(_ media: StepMediaAttachment) -> ImagePreviewItem {
        let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = (rawUri ?? "").lowercased()
        let remote: URL? = (lower.hasPrefix("https://") || lower.hasPrefix("http://"))
            ? rawUri.flatMap(URL.init(string:))
            : nil
        let hostUri: String? = (remote == nil && rawUri?.isEmpty == false) ? rawUri : nil
        return ImagePreviewItem(
            id: media.id,
            title: media.label,
            mimeType: media.mimeType,
            inlineBase64Data: media.inlineBase64Data,
            thumbnailBase64Data: media.thumbnailBase64Data,
            binaryData: nil,
            remoteURL: remote,
            hostResourceURI: hostUri
        )
    }
}

public struct ImagePreviewPresentation: Identifiable, Hashable, Sendable {
    public let id: String
    public let items: [ImagePreviewItem]
    public let initialIndex: Int

    public init(items: [ImagePreviewItem], initialIndex: Int = 0) {
        self.items = items
        self.initialIndex = max(0, min(initialIndex, max(0, items.count - 1)))
        self.id = "\(items.map(\.id).joined(separator: "|"))#\(self.initialIndex)"
    }
}

#if canImport(UIKit)
@MainActor
internal enum AntigravityImageCache {
    private static let thumbnailCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 96
        return cache
    }()

    /// Indexes already-decoded thumbnails by stable `itemId` or normalized URI so
    /// `FullScreenImagePreviewSheet` can display the exact thumbnail on Frame 0 while
    /// fetching the full-resolution asset.
    private static let thumbnailByIdentityCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 128
        return cache
    }()

    private static let fullImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 24
        return cache
    }()

    private static let remoteFullImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 24
        return cache
    }()

    static func decodeBase64Data(_ raw: String?) -> Data? {
        guard var trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        if trimmed.lowercased().hasPrefix("data:"),
           let commaRange = trimmed.range(of: ",") {
            trimmed = String(trimmed[commaRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        guard !trimmed.isEmpty else { return nil }
        return Data(base64Encoded: trimmed, options: .ignoreUnknownCharacters)
    }

    static func decodeImage(from data: Data?) -> UIImage? {
        guard let data, !data.isEmpty,
              let image = UIImage(data: data),
              image.size.width > 0 && image.size.height > 0 else {
            return nil
        }
        return image
    }

    private static func normalizedIdentityURI(_ uri: String?) -> String? {
        guard let raw = uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") || lower.hasPrefix("data:") {
            return raw
        }
        let normalized = ResolvedEmbedResource.normalizePath(raw)
        return normalized.isEmpty ? raw : normalized
    }

    static func cacheThumbnail(_ image: UIImage, itemId: String?, uri: String?) {
        guard image.size.width > 0 && image.size.height > 0 else { return }
        let thumb = downsampled(image, maxPixelSide: 420)
        if let id = itemId?.trimmingCharacters(in: .whitespacesAndNewlines), !id.isEmpty {
            thumbnailByIdentityCache.setObject(thumb, forKey: "id:\(id)" as NSString)
        }
        if let normUri = normalizedIdentityURI(uri) {
            thumbnailByIdentityCache.setObject(thumb, forKey: "uri:\(normUri)" as NSString)
        }
    }

    static func cachedThumbnail(itemId: String, uri: String?) -> UIImage? {
        let trimmedId = itemId.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedId.isEmpty,
           let byId = thumbnailByIdentityCache.object(forKey: "id:\(trimmedId)" as NSString) {
            return byId
        }
        if let normUri = normalizedIdentityURI(uri),
           let byUri = thumbnailByIdentityCache.object(forKey: "uri:\(normUri)" as NSString) {
            return byUri
        }
        return nil
    }

    static func cachedRemoteImage(for url: URL) -> UIImage? {
        let key = url.absoluteString as NSString
        if let cached = remoteFullImageCache.object(forKey: key) {
            return cached
        }
        let request = URLRequest(url: url, cachePolicy: .returnCacheDataElseLoad, timeoutInterval: 15)
        if let cachedResp = URLCache.shared.cachedResponse(for: request),
           let image = decodeImage(from: cachedResp.data) {
            remoteFullImageCache.setObject(image, forKey: key)
            cacheThumbnail(image, itemId: nil, uri: url.absoluteString)
            return image
        }
        return nil
    }

    static func fetchRemoteImage(url: URL, timeoutInterval: TimeInterval = 15) async throws -> UIImage? {
        if let cached = cachedRemoteImage(for: url) {
            return cached
        }
        let request = URLRequest(url: url, cachePolicy: .returnCacheDataElseLoad, timeoutInterval: timeoutInterval)
        let (data, response) = try await URLSession.shared.data(for: request)
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            return nil
        }
        guard let image = decodeImage(from: data) else {
            return nil
        }
        remoteFullImageCache.setObject(image, forKey: url.absoluteString as NSString)
        cacheThumbnail(image, itemId: nil, uri: url.absoluteString)
        return image
    }

    static func thumbnail(
        cacheKey: String,
        binaryData: Data?,
        maxPixelSide: CGFloat = 360
    ) -> UIImage? {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        if let cached = thumbnailCache.object(forKey: nsKey) {
            return cached
        }
        guard let fullImage = decodeImage(from: binaryData) else {
            return nil
        }
        let thumb = downsampled(fullImage, maxPixelSide: maxPixelSide)
        thumbnailCache.setObject(thumb, forKey: nsKey)
        return thumb
    }

    static func thumbnail(
        cacheKey: String,
        base64Data: String?,
        maxPixelSide: CGFloat = 360
    ) -> UIImage? {
        let nsKey = "\(cacheKey):\(Int(maxPixelSide))" as NSString
        if let cached = thumbnailCache.object(forKey: nsKey) {
            return cached
        }
        guard let data = decodeBase64Data(base64Data),
              let fullImage = decodeImage(from: data) else {
            return nil
        }
        let thumb = downsampled(fullImage, maxPixelSide: maxPixelSide)
        thumbnailCache.setObject(thumb, forKey: nsKey)
        return thumb
    }

    static func fullImage(
        cacheKey: String,
        binaryData: Data? = nil,
        base64Data: String? = nil
    ) -> UIImage? {
        let nsKey = cacheKey as NSString
        if let cached = fullImageCache.object(forKey: nsKey) {
            return cached
        }
        let resolvedData: Data?
        if let binaryData, !binaryData.isEmpty {
            resolvedData = binaryData
        } else {
            resolvedData = decodeBase64Data(base64Data)
        }
        guard let image = decodeImage(from: resolvedData) else {
            return nil
        }
        fullImageCache.setObject(image, forKey: nsKey)
        return image
    }

    private static func downsampled(_ image: UIImage, maxPixelSide: CGFloat) -> UIImage {
        let pixelW = image.size.width * image.scale
        let pixelH = image.size.height * image.scale
        let largest = max(pixelW, pixelH)
        guard largest > maxPixelSide && largest > 0 else { return image }
        let ratio = maxPixelSide / largest
        let target = CGSize(
            width: max(1, (pixelW * ratio).rounded()),
            height: max(1, (pixelH * ratio).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        return UIGraphicsImageRenderer(size: target, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: target))
        }
    }
}
#endif

// MARK: - Conversation Media Thumbnail Tile

internal struct StepMediaThumbnailView: View {
    let media: StepMediaAttachment
    let store: AntigravitySessionStore?
    let width: CGFloat
    let height: CGFloat
    let cornerRadius: CGFloat
    let onTap: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var resolved: ResolvedEmbedResource?
    #if canImport(UIKit)
    @State private var remoteImage: UIImage?
    #endif
    @State private var isLoading: Bool

    init(
        media: StepMediaAttachment,
        store: AntigravitySessionStore?,
        width: CGFloat,
        height: CGFloat,
        cornerRadius: CGFloat,
        onTap: @escaping () -> Void
    ) {
        self.media = media
        self.store = store
        self.width = width
        self.height = height
        self.cornerRadius = cornerRadius
        self.onTap = onTap

        let hasInlineB64 = !(media.thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            || !(media.inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let lowerUri = rawUri.lowercased()
        let isHttpUri = lowerUri.hasPrefix("https://") || lowerUri.hasPrefix("http://")
        let initialResolved: ResolvedEmbedResource? = {
            guard !hasInlineB64, !isHttpUri, !rawUri.isEmpty else { return nil }
            if let cached = store?.cachedEmbedResource(for: rawUri) {
                return cached
            }
            if lowerUri.hasPrefix("data:") {
                return ResolvedEmbedResource.decodeDataURI(rawUri)
            }
            return nil
        }()
        #if canImport(UIKit)
        let initialRemoteImage: UIImage? = {
            guard !hasInlineB64, isHttpUri, let url = URL(string: rawUri) else { return nil }
            return AntigravityImageCache.cachedRemoteImage(for: url)
                ?? AntigravityImageCache.cachedThumbnail(itemId: media.id, uri: rawUri)
        }()
        self._remoteImage = State(initialValue: initialRemoteImage)
        let needsRemoteFetch = !hasInlineB64 && isHttpUri && initialRemoteImage == nil
        #else
        let needsRemoteFetch = false
        #endif
        self._resolved = State(initialValue: initialResolved)
        self._isLoading = State(initialValue: (!hasInlineB64 && !isHttpUri && !rawUri.isEmpty && initialResolved == nil) || needsRemoteFetch)
    }

    private var inlineBase64Candidate: String? {
        if let thumb = media.thumbnailBase64Data, !thumb.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return thumb
        }
        if let inline = media.inlineBase64Data, !inline.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return inline
        }
        return nil
    }

    private var remoteURL: URL? {
        guard let raw = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let lower = raw.lowercased()
        guard lower.hasPrefix("https://") || lower.hasPrefix("http://") else { return nil }
        return URL(string: raw)
    }

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onTap()
        } label: {
            thumbnailBody
                .frame(width: width, height: height)
                .background(AntigravityTheme.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.92))
        .accessibilityLabel(lang.t("Preview image \(media.label)", "预览图片 \(media.label)"))
        .accessibilityIdentifier("step-media-thumb-\(media.id)")
        .task(id: "\(media.id):\(media.uri ?? "")") {
            let hasDecodableInline: Bool = {
                #if canImport(UIKit)
                guard let b64 = inlineBase64Candidate else { return false }
                if let thumb = AntigravityImageCache.thumbnail(
                    cacheKey: "\(media.id):\(b64.count)",
                    base64Data: b64,
                    maxPixelSide: max(width, height) * 2.5
                ) {
                    AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: media.uri)
                    return true
                }
                return false
                #else
                return inlineBase64Candidate != nil
                #endif
            }()
            guard !hasDecodableInline else {
                isLoading = false
                return
            }
            if let remoteURL {
                #if canImport(UIKit)
                if let cached = AntigravityImageCache.cachedRemoteImage(for: remoteURL) {
                    remoteImage = cached
                    AntigravityImageCache.cacheThumbnail(cached, itemId: media.id, uri: remoteURL.absoluteString)
                    isLoading = false
                    return
                }
                isLoading = true
                defer { isLoading = false }
                if let fetched = try? await AntigravityImageCache.fetchRemoteImage(url: remoteURL) {
                    remoteImage = fetched
                    AntigravityImageCache.cacheThumbnail(fetched, itemId: media.id, uri: remoteURL.absoluteString)
                }
                #else
                isLoading = false
                #endif
                return
            }
            guard let rawUri = media.uri?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUri.isEmpty else {
                isLoading = false
                return
            }
            if let cached = store?.cachedEmbedResource(for: rawUri) {
                resolved = cached
                #if canImport(UIKit)
                if let data = cached.binaryData,
                   let thumb = AntigravityImageCache.thumbnail(
                       cacheKey: "res:\(media.id):\(data.count)",
                       binaryData: data,
                       maxPixelSide: max(width, height) * 2.5
                   ) {
                    AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                }
                #endif
                isLoading = false
                return
            }
            if resolved?.binaryData != nil {
                isLoading = false
                return
            }
            isLoading = true
            defer { isLoading = false }
            if let store {
                let fetched = await store.resolveEmbedResource(uri: rawUri)
                resolved = fetched
                #if canImport(UIKit)
                if let data = fetched?.binaryData,
                   let thumb = AntigravityImageCache.thumbnail(
                       cacheKey: "res:\(media.id):\(data.count)",
                       binaryData: data,
                       maxPixelSide: max(width, height) * 2.5
                   ) {
                    AntigravityImageCache.cacheThumbnail(thumb, itemId: media.id, uri: rawUri)
                }
                #endif
            } else if rawUri.lowercased().hasPrefix("data:") {
                resolved = ResolvedEmbedResource.decodeDataURI(rawUri)
            }
        }
    }

    @ViewBuilder
    private var thumbnailBody: some View {
        #if canImport(UIKit)
        if let b64 = inlineBase64Candidate,
           let uiImg = AntigravityImageCache.thumbnail(
               cacheKey: "\(media.id):\(b64.count)",
               base64Data: b64,
               maxPixelSide: max(width, height) * 2.5
           ) {
            Image(uiImage: uiImg)
                .resizable()
                .scaledToFill()
        } else if let data = resolved?.binaryData,
                  let uiImg = AntigravityImageCache.thumbnail(
                      cacheKey: "res:\(media.id):\(data.count)",
                      binaryData: data,
                      maxPixelSide: max(width, height) * 2.5
                  ) {
            Image(uiImage: uiImg)
                .resizable()
                .scaledToFill()
        } else if let remoteImage {
            Image(uiImage: remoteImage)
                .resizable()
                .scaledToFill()
        } else if isLoading {
            ProgressView()
                .tint(AntigravityTheme.accentPeriwinkle)
        } else {
            fallbackPlaceholder
        }
        #else
        fallbackPlaceholder
        #endif
    }

    private var fallbackPlaceholder: some View {
        VStack(spacing: 4) {
            Image(systemName: "photo")
                .font(.system(size: 18, weight: .medium))
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
            Text(media.label)
                .font(.system(size: 10.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)
                .padding(.horizontal, 6)
        }
    }
}

// MARK: - Full-Screen Interactive Lightbox

public struct FullScreenImagePreviewSheet: View {
    public let items: [ImagePreviewItem]
    public let initialIndex: Int
    public let store: AntigravitySessionStore?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var currentIndex: Int
    @State private var dismissDragY: CGFloat = 0

    public init(
        items: [ImagePreviewItem],
        initialIndex: Int = 0,
        store: AntigravitySessionStore? = nil
    ) {
        self.items = items
        self.initialIndex = max(0, min(initialIndex, max(0, items.count - 1)))
        self.store = store
        self._currentIndex = State(initialValue: max(0, min(initialIndex, max(0, items.count - 1))))
    }

    private var activeItem: ImagePreviewItem? {
        guard currentIndex >= 0 && currentIndex < items.count else { return items.first }
        return items[currentIndex]
    }

    private var backdropOpacity: Double {
        let progress = min(1.0, abs(Double(dismissDragY)) / 240.0)
        return max(0.35, 1.0 - progress * 0.65)
    }

    public var body: some View {
        ZStack(alignment: .top) {
            Color.black
                .opacity(backdropOpacity)
                .ignoresSafeArea()

            if items.count > 1 {
                TabView(selection: $currentIndex) {
                    ForEach(Array(items.enumerated()), id: \.offset) { idx, item in
                        ZoomableImagePageView(
                            item: item,
                            isActivePage: currentIndex == idx,
                            isNearbyPage: abs(currentIndex - idx) <= 1,
                            store: store,
                            dismissDragY: $dismissDragY,
                            onDismissRequest: { dismiss() }
                        )
                        .tag(idx)
                    }
                }
                #if os(iOS)
                .tabViewStyle(.page(indexDisplayMode: .automatic))
                #endif
                .accessibilityIdentifier("image-preview-pager")
            } else if let item = items.first {
                ZoomableImagePageView(
                    item: item,
                    isActivePage: true,
                    isNearbyPage: true,
                    store: store,
                    dismissDragY: $dismissDragY,
                    onDismissRequest: { dismiss() }
                )
            }

            // Floating Top Chrome
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(activeItem?.title.isEmpty == false ? (activeItem?.title ?? "") : lang.t("Image Preview", "图片预览"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .lineLimit(1)
                        .truncationMode(.middle)
                        .accessibilityIdentifier("image-preview-title")
                    if items.count > 1 {
                        Text("\(currentIndex + 1) / \(items.count)")
                            .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                            .foregroundStyle(Color.white.opacity(0.72))
                            .accessibilityIdentifier("image-preview-counter")
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(.ultraThinMaterial, in: Capsule())
                .environment(\.colorScheme, .dark)

                Spacer(minLength: 8)

                Button {
                    AntigravityHaptics.selection()
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(Color.white)
                        .frame(width: 36, height: 36)
                        .background(.ultraThinMaterial, in: Circle())
                        .overlay(
                            Circle()
                                .strokeBorder(Color.white.opacity(0.18), lineWidth: 0.75)
                        )
                        .environment(\.colorScheme, .dark)
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92, pressedOpacity: 0.85))
                .accessibilityLabel(lang.t("Close preview", "关闭预览"))
                .accessibilityIdentifier("image-preview-close")
            }
            .padding(.horizontal, 16)
            .padding(.top, 14)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("image-preview-lightbox")
        .preferredColorScheme(.dark)
    }
}

private enum ImagePreviewLoadPhase: Equatable {
    case loading
    case loaded
    case failed
}

private struct ZoomableImagePageView: View {
    let item: ImagePreviewItem
    let isActivePage: Bool
    let isNearbyPage: Bool
    let store: AntigravitySessionStore?
    @Binding var dismissDragY: CGFloat
    let onDismissRequest: () -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    #if canImport(UIKit)
    @State private var fullImage: UIImage?
    @State private var thumbnailImage: UIImage?
    #endif
    @State private var loadPhase: ImagePreviewLoadPhase
    @State private var activeLoadTask: Task<Void, Never>? = nil
    @State private var loadGeneration: Int = 0

    private var fetchableURI: String? {
        if let remote = item.remoteURL {
            return remote.absoluteString
        }
        let trimmed = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? nil : trimmed
    }

    private var hasFetchableSource: Bool {
        fetchableURI != nil
    }

    init(
        item: ImagePreviewItem,
        isActivePage: Bool,
        isNearbyPage: Bool,
        store: AntigravitySessionStore?,
        dismissDragY: Binding<CGFloat>,
        onDismissRequest: @escaping () -> Void
    ) {
        self.item = item
        self.isActivePage = isActivePage
        self.isNearbyPage = isNearbyPage
        self.store = store
        self._dismissDragY = dismissDragY
        self.onDismissRequest = onDismissRequest

        let trimmedHostURI = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let canFetch = item.remoteURL != nil || !trimmedHostURI.isEmpty

        #if canImport(UIKit)
        let seededFull = Self.resolveCachedFullImage(item: item, store: store)
        let seededThumb = seededFull == nil
            ? Self.resolveCachedThumbnailImage(item: item)
            : nil
        self._fullImage = State(initialValue: seededFull)
        self._thumbnailImage = State(initialValue: seededThumb)
        if seededFull != nil {
            self._loadPhase = State(initialValue: .loaded)
        } else if canFetch {
            self._loadPhase = State(initialValue: .loading)
        } else if seededThumb != nil {
            self._loadPhase = State(initialValue: .loaded)
        } else {
            self._loadPhase = State(initialValue: .failed)
        }
        #else
        self._loadPhase = State(initialValue: canFetch ? .loading : .failed)
        #endif
    }

    #if canImport(UIKit)
    @MainActor
    private static func resolveCachedFullImage(
        item: ImagePreviewItem,
        store: AntigravitySessionStore?
    ) -> UIImage? {
        if let data = item.binaryData, !data.isEmpty,
           let img = AntigravityImageCache.fullImage(
               cacheKey: "full:\(item.id):bin:\(data.count)",
               binaryData: data
           ) {
            return img
        }
        if let b64 = item.inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines), !b64.isEmpty,
           let img = AntigravityImageCache.fullImage(
               cacheKey: "full:\(item.id):b64:\(b64.count)",
               base64Data: b64
           ) {
            return img
        }
        if let remoteURL = item.remoteURL,
           let cached = AntigravityImageCache.cachedRemoteImage(for: remoteURL) {
            return cached
        }
        if let rawUri = item.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUri.isEmpty {
            let lower = rawUri.lowercased()
            if (lower.hasPrefix("https://") || lower.hasPrefix("http://")),
               let url = URL(string: rawUri),
               let cached = AntigravityImageCache.cachedRemoteImage(for: url) {
                return cached
            }
            if let cachedRes = store?.cachedEmbedResource(for: rawUri),
               let data = cachedRes.binaryData, !data.isEmpty,
               let img = AntigravityImageCache.fullImage(
                   cacheKey: "full:\(item.id):res:\(data.count)",
                   binaryData: data
               ) {
                return img
            }
            if lower.hasPrefix("data:"),
               let decoded = ResolvedEmbedResource.decodeDataURI(rawUri)?.binaryData,
               let img = AntigravityImageCache.fullImage(
                   cacheKey: "full:\(item.id):data:\(decoded.count)",
                   binaryData: decoded
               ) {
                return img
            }
        }
        return nil
    }

    @MainActor
    private static func resolveCachedThumbnailImage(item: ImagePreviewItem) -> UIImage? {
        if let b64 = item.thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines), !b64.isEmpty,
           let thumb = AntigravityImageCache.thumbnail(
               cacheKey: "thumb-preview:\(item.id):\(b64.count)",
               base64Data: b64,
               maxPixelSide: 640
           ) {
            AntigravityImageCache.cacheThumbnail(
                thumb,
                itemId: item.id,
                uri: item.remoteURL?.absoluteString ?? item.hostResourceURI
            )
            return thumb
        }
        return AntigravityImageCache.cachedThumbnail(
            itemId: item.id,
            uri: item.remoteURL?.absoluteString ?? item.hostResourceURI
        )
    }
    #endif

    private func seedFromCacheIfAvailable() {
        #if canImport(UIKit)
        if fullImage == nil, let cachedFull = Self.resolveCachedFullImage(item: item, store: store) {
            fullImage = cachedFull
            loadPhase = .loaded
            return
        }
        if fullImage == nil, thumbnailImage == nil,
           let cachedThumb = Self.resolveCachedThumbnailImage(item: item) {
            thumbnailImage = cachedThumb
        }
        #endif
    }

    private func triggerLoadIfNeeded(force: Bool) {
        seedFromCacheIfAvailable()
        #if canImport(UIKit)
        if fullImage != nil {
            loadPhase = .loaded
            return
        }
        guard hasFetchableSource else {
            loadPhase = (thumbnailImage != nil) ? .loaded : .failed
            return
        }
        if activeLoadTask != nil {
            guard force else { return }
            activeLoadTask?.cancel()
            activeLoadTask = nil
        }
        loadGeneration += 1
        let expectedGeneration = loadGeneration
        loadPhase = .loading

        let currentItem = item
        let currentStore = store
        activeLoadTask = Task { @MainActor in
            defer {
                if loadGeneration == expectedGeneration {
                    activeLoadTask = nil
                }
            }

            var loadedImage: UIImage? = nil
            do {
                if let remoteURL = currentItem.remoteURL {
                    loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: remoteURL)
                } else if let uri = currentItem.hostResourceURI?.trimmingCharacters(in: .whitespacesAndNewlines), !uri.isEmpty {
                    let lower = uri.lowercased()
                    if (lower.hasPrefix("https://") || lower.hasPrefix("http://")),
                       let url = URL(string: uri) {
                        loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: url)
                    } else if lower.hasPrefix("data:") {
                        if let data = ResolvedEmbedResource.decodeDataURI(uri)?.binaryData {
                            loadedImage = AntigravityImageCache.fullImage(
                                cacheKey: "full:\(currentItem.id):data:\(data.count)",
                                binaryData: data
                            )
                        }
                    } else if let currentStore {
                        let resolved = await currentStore.resolveEmbedResource(uri: uri)
                        if Task.isCancelled || loadGeneration != expectedGeneration { return }
                        if let data = resolved?.binaryData, !data.isEmpty {
                            loadedImage = AntigravityImageCache.fullImage(
                                cacheKey: "full:\(currentItem.id):res:\(data.count)",
                                binaryData: data
                            )
                        } else if resolved?.source == .directNetwork,
                                  let url = URL(string: uri) {
                            loadedImage = try await AntigravityImageCache.fetchRemoteImage(url: url)
                        }
                    }
                }
            } catch is CancellationError {
                return
            } catch let urlError as URLError where urlError.code == .cancelled {
                return
            } catch {
                loadedImage = nil
            }

            guard !Task.isCancelled && loadGeneration == expectedGeneration else { return }

            if let loadedImage {
                fullImage = loadedImage
                AntigravityImageCache.cacheThumbnail(
                    loadedImage,
                    itemId: currentItem.id,
                    uri: currentItem.remoteURL?.absoluteString ?? currentItem.hostResourceURI
                )
                loadPhase = .loaded
            } else {
                loadPhase = .failed
            }
        }
        #else
        loadPhase = .failed
        #endif
    }

    var body: some View {
        ZStack {
            Color.clear
            imageContent
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onAppear {
            seedFromCacheIfAvailable()
            if isActivePage || isNearbyPage {
                triggerLoadIfNeeded(force: false)
            }
        }
        .onChange(of: isActivePage) { _, active in
            guard active else { return }
            seedFromCacheIfAvailable()
            #if canImport(UIKit)
            if fullImage == nil {
                // Auto-load or auto-retry whenever the user switches onto a page that
                // isn't loaded yet (e.g. cancelled prefetch or transient failure).
                if activeLoadTask == nil {
                    triggerLoadIfNeeded(force: true)
                }
            }
            #endif
        }
        .onChange(of: isNearbyPage) { _, nearby in
            guard nearby else { return }
            seedFromCacheIfAvailable()
            #if canImport(UIKit)
            if fullImage == nil && activeLoadTask == nil && loadPhase != .failed {
                triggerLoadIfNeeded(force: false)
            }
            #endif
        }
        .onDisappear {
            activeLoadTask?.cancel()
            activeLoadTask = nil
            #if canImport(UIKit)
            if fullImage == nil && hasFetchableSource && loadPhase == .loading {
                // Keep .loading state cleanly while offscreen so re-entering never flashes error.
                loadPhase = .loading
            }
            #endif
        }
    }

    @ViewBuilder
    private var imageContent: some View {
        #if canImport(UIKit)
        let displayImage = fullImage ?? thumbnailImage
        let isShowingThumbnailOnly = (fullImage == nil && thumbnailImage != nil)

        if let uiImg = displayImage {
            ZStack(alignment: .bottom) {
                ZoomableUIKitImageView(
                    image: uiImg,
                    isActivePage: isActivePage,
                    reduceMotion: reduceMotion,
                    onDismissDragChanged: { dragY in
                        dismissDragY = dragY
                    },
                    onDismissDragEnded: { shouldDismiss in
                        if shouldDismiss {
                            dismissDragY = 0
                            onDismissRequest()
                        } else {
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                dismissDragY = 0
                            }
                        }
                    }
                )
                .ignoresSafeArea()

                if isShowingThumbnailOnly && loadPhase == .loading {
                    HStack(spacing: 8) {
                        ProgressView()
                            .controlSize(.small)
                            .tint(.white)
                        Text(lang.t("Loading full image…", "正在加载原图…"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.92))
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(.ultraThinMaterial, in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
                    )
                    .environment(\.colorScheme, .dark)
                    .padding(.bottom, 54)
                    .accessibilityIdentifier("image-preview-loading")
                } else if isShowingThumbnailOnly && loadPhase == .failed && hasFetchableSource {
                    HStack(spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(Color.orange)
                        Text(lang.t("Full image unavailable", "原图加载失败"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(Color.white.opacity(0.9))
                        Button {
                            AntigravityHaptics.selection()
                            triggerLoadIfNeeded(force: true)
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "arrow.clockwise")
                                    .font(.system(size: 11, weight: .semibold))
                                Text(lang.t("Retry", "重试"))
                                    .font(.system(size: 12, weight: .semibold))
                            }
                            .foregroundStyle(Color.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Color.white.opacity(0.18), in: Capsule())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.85))
                        .accessibilityIdentifier("image-preview-retry")
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(.ultraThinMaterial, in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
                    )
                    .environment(\.colorScheme, .dark)
                    .padding(.bottom, 54)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("image-preview-error")
                }
            }
        } else if loadPhase == .loading {
            VStack(spacing: 12) {
                ProgressView()
                    .controlSize(.regular)
                    .tint(.white)
                Text(lang.t("Loading image…", "正在加载图片…"))
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(Color.white.opacity(0.78))
            }
            .padding(.horizontal, 22)
            .padding(.vertical, 16)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .environment(\.colorScheme, .dark)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("image-preview-loading")
        } else {
            unavailableState
        }
        #else
        unavailableState
        #endif
    }

    private var unavailableState: some View {
        VStack(spacing: 12) {
            Image(systemName: "photo.badge.exclamationmark")
                .font(.system(size: 34, weight: .light))
                .foregroundStyle(Color.white.opacity(0.72))
            Text(lang.t("Failed to load image", "图片加载失败"))
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Color.white.opacity(0.92))
            if !item.title.isEmpty {
                Text(item.title)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(Color.white.opacity(0.6))
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
            }
            Text(
                hasFetchableSource
                    ? lang.t("Check host or network connection and try again.", "请检查主机或网络连接后重试。")
                    : lang.t("Image data is unavailable.", "图片数据不可用。")
            )
            .font(.system(size: 12.5))
            .foregroundStyle(Color.white.opacity(0.58))
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)

            if hasFetchableSource {
                Button {
                    AntigravityHaptics.selection()
                    triggerLoadIfNeeded(force: true)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 13, weight: .semibold))
                        Text(lang.t("Retry", "重试"))
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundStyle(Color.white)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 9)
                    .background(Color.white.opacity(0.16), in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(Color.white.opacity(0.24), lineWidth: 0.75)
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.85))
                .padding(.top, 4)
                .accessibilityIdentifier("image-preview-retry")
            }
        }
        .padding(.horizontal, 24)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("image-preview-error")
    }
}

#if canImport(UIKit)
/// Native `UIScrollView`-backed zoomable photo view modeled after Apple Photos.
///
/// Key gesture-arbitration invariants:
/// - At `1x` zoom, `scrollView.panGestureRecognizer` is disabled so horizontal swipes pass
///   directly to the enclosing `TabView(.page)` pager with zero gesture conflict.
/// - Pinch-to-zoom (`1x–4x`) and double-tap zoom (`1x ↔ 2.5x`) work natively via `UIScrollView`
///   and dynamically re-enable panning whenever `zoomScale > 1.01`.
/// - Vertical swipe-to-dismiss only begins when `zoomScale <= 1.01` and velocity is strictly
///   vertical (`|vy| > |vx| * 1.4`), never intercepting horizontal page swipes.
private struct ZoomableUIKitImageView: UIViewRepresentable {
    let image: UIImage
    let isActivePage: Bool
    let reduceMotion: Bool
    let onDismissDragChanged: (CGFloat) -> Void
    let onDismissDragEnded: (Bool) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> ZoomableImageContainerView {
        let container = ZoomableImageContainerView()
        let scrollView = container.scrollView
        scrollView.delegate = context.coordinator
        scrollView.panGestureRecognizer.isEnabled = false

        let doubleTap = UITapGestureRecognizer(
            target: context.coordinator,
            action: #selector(Coordinator.handleDoubleTap(_:))
        )
        doubleTap.numberOfTapsRequired = 2
        scrollView.addGestureRecognizer(doubleTap)

        let verticalDismissPan = UIPanGestureRecognizer(
            target: context.coordinator,
            action: #selector(Coordinator.handleVerticalDismissPan(_:))
        )
        verticalDismissPan.delegate = context.coordinator
        container.addGestureRecognizer(verticalDismissPan)

        context.coordinator.containerView = container
        container.setImage(image)
        return container
    }

    func updateUIView(_ uiView: ZoomableImageContainerView, context: Context) {
        context.coordinator.parent = self
        uiView.setImage(image)
        if !isActivePage && uiView.scrollView.zoomScale > 1.01 {
            uiView.scrollView.setZoomScale(1.0, animated: false)
            uiView.scrollView.panGestureRecognizer.isEnabled = false
            uiView.centerImageView()
        }
    }

    @MainActor
    final class Coordinator: NSObject, UIScrollViewDelegate, UIGestureRecognizerDelegate {
        var parent: ZoomableUIKitImageView
        weak var containerView: ZoomableImageContainerView?

        init(parent: ZoomableUIKitImageView) {
            self.parent = parent
        }

        func viewForZooming(in scrollView: UIScrollView) -> UIView? {
            containerView?.imageView
        }

        func scrollViewDidZoom(_ scrollView: UIScrollView) {
            containerView?.centerImageView()
            scrollView.panGestureRecognizer.isEnabled = scrollView.zoomScale > 1.01
        }

        func scrollViewDidEndZooming(_ scrollView: UIScrollView, with view: UIView?, atScale scale: CGFloat) {
            if scale <= 1.05 {
                scrollView.setZoomScale(1.0, animated: !parent.reduceMotion)
                scrollView.panGestureRecognizer.isEnabled = false
            } else {
                scrollView.panGestureRecognizer.isEnabled = true
            }
            containerView?.centerImageView()
        }

        @objc func handleDoubleTap(_ gesture: UITapGestureRecognizer) {
            guard let container = containerView else { return }
            let scrollView = container.scrollView
            let animated = !parent.reduceMotion
            AntigravityHaptics.selection()
            if scrollView.zoomScale > 1.05 {
                scrollView.setZoomScale(1.0, animated: animated)
                scrollView.panGestureRecognizer.isEnabled = false
            } else {
                let targetScale: CGFloat = 2.5
                let tapPoint = gesture.location(in: container.imageView)
                let width = scrollView.bounds.width / targetScale
                let height = scrollView.bounds.height / targetScale
                let zoomRect = CGRect(
                    x: tapPoint.x - width / 2,
                    y: tapPoint.y - height / 2,
                    width: width,
                    height: height
                )
                scrollView.panGestureRecognizer.isEnabled = true
                scrollView.zoom(to: zoomRect, animated: animated)
            }
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer,
                  let container = containerView else {
                return false
            }
            guard container.scrollView.zoomScale <= 1.01 else { return false }
            let velocity = pan.velocity(in: container)
            // Strictly vertical swipes only — never intercept horizontal page swipes.
            return abs(velocity.y) > abs(velocity.x) * 1.4 && abs(velocity.y) > 40
        }

        @objc func handleVerticalDismissPan(_ pan: UIPanGestureRecognizer) {
            guard let container = containerView else { return }
            let translation = pan.translation(in: container)
            let velocity = pan.velocity(in: container)
            switch pan.state {
            case .began, .changed:
                container.scrollView.transform = CGAffineTransform(translationX: 0, y: translation.y)
                parent.onDismissDragChanged(translation.y)
            case .ended, .cancelled, .failed:
                let shouldDismiss = pan.state == .ended
                    && (abs(translation.y) > 110 || abs(velocity.y) > 700)
                if shouldDismiss {
                    parent.onDismissDragEnded(true)
                } else {
                    if parent.reduceMotion {
                        container.scrollView.transform = .identity
                    } else {
                        UIView.animate(
                            withDuration: 0.28,
                            delay: 0,
                            usingSpringWithDamping: 0.88,
                            initialSpringVelocity: 0.5,
                            options: [.allowUserInteraction, .beginFromCurrentState]
                        ) {
                            container.scrollView.transform = .identity
                        }
                    }
                    parent.onDismissDragEnded(false)
                }
            default:
                break
            }
        }
    }
}

@MainActor
private final class ZoomableImageContainerView: UIView {
    let scrollView = UIScrollView()
    let imageView = UIImageView()
    private var lastLayoutSize: CGSize = .zero

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear

        scrollView.backgroundColor = .clear
        scrollView.minimumZoomScale = 1.0
        scrollView.maximumZoomScale = 4.0
        scrollView.bouncesZoom = true
        scrollView.alwaysBounceHorizontal = false
        scrollView.alwaysBounceVertical = false
        scrollView.showsHorizontalScrollIndicator = false
        scrollView.showsVerticalScrollIndicator = false
        scrollView.contentInsetAdjustmentBehavior = .never
        scrollView.decelerationRate = .fast
        addSubview(scrollView)

        imageView.contentMode = .scaleAspectFit
        imageView.clipsToBounds = true
        imageView.isUserInteractionEnabled = true
        scrollView.addSubview(imageView)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func setImage(_ image: UIImage) {
        guard image.size.width > 0 && image.size.height > 0 else { return }
        if imageView.image === image { return }
        imageView.image = image
        scrollView.transform = .identity
        lastLayoutSize = .zero
        setNeedsLayout()
        layoutIfNeeded()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size.width > 0 && bounds.size.height > 0 else { return }
        if lastLayoutSize == bounds.size { return }
        lastLayoutSize = bounds.size

        scrollView.transform = .identity
        scrollView.frame = bounds
        scrollView.zoomScale = 1.0
        scrollView.panGestureRecognizer.isEnabled = false

        let fittedSize = aspectFitSize(for: imageView.image?.size ?? bounds.size, in: bounds.size)
        imageView.frame = CGRect(origin: .zero, size: fittedSize)
        scrollView.contentSize = fittedSize
        centerImageView()
    }

    func centerImageView() {
        let boundsSize = scrollView.bounds.size
        var frameToCenter = imageView.frame
        if frameToCenter.size.width < boundsSize.width {
            frameToCenter.origin.x = (boundsSize.width - frameToCenter.size.width) / 2.0
        } else {
            frameToCenter.origin.x = 0
        }
        if frameToCenter.size.height < boundsSize.height {
            frameToCenter.origin.y = (boundsSize.height - frameToCenter.size.height) / 2.0
        } else {
            frameToCenter.origin.y = 0
        }
        imageView.frame = frameToCenter
    }

    private func aspectFitSize(for imageSize: CGSize, in containerSize: CGSize) -> CGSize {
        guard imageSize.width > 0 && imageSize.height > 0 else { return containerSize }
        let horizontalInset: CGFloat = 0
        let verticalInset: CGFloat = 96
        let availW = max(1, containerSize.width - horizontalInset)
        let availH = max(1, containerSize.height - verticalInset)
        let widthRatio = availW / imageSize.width
        let heightRatio = availH / imageSize.height
        let scale = min(widthRatio, heightRatio)
        return CGSize(
            width: max(1, (imageSize.width * scale).rounded()),
            height: max(1, (imageSize.height * scale).rounded())
        )
    }
}
#endif
