package dev.antigravity.android.core.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.StepMediaAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.max

/**
 * Provides optional host-artifact / embed resolution (`file://`, `data:`, `https://`)
 * to Markdown blocks, conversation media thumbnails, and full-screen image previews.
 */
val LocalEmbedResourceResolver = compositionLocalOf<(suspend (String) -> ResolvedEmbedResource?)?> { null }

/** Active conversation's workspace URI, so embed headers can show workspace-relative paths. */
val LocalEmbedWorkspaceUri = compositionLocalOf<String?> { null }

data class ImagePreviewItem(
    val id: String,
    val title: String,
    val mimeType: String = "image/jpeg",
    val inlineBase64Data: String? = null,
    val thumbnailBase64Data: String? = null,
    val binaryData: ByteArray? = null,
    val uri: String? = null,
) {
    companion object {
        fun fromComposerChip(chip: ComposerAttachmentChip): ImagePreviewItem = ImagePreviewItem(
            id = chip.id,
            title = chip.label,
            mimeType = chip.mimeType ?: "image/jpeg",
            inlineBase64Data = chip.inlinePayload,
            uri = chip.targetUri?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("data:", ignoreCase = true)
            },
        )

        fun fromStepMedia(media: StepMediaAttachment): ImagePreviewItem = ImagePreviewItem(
            id = media.id,
            title = media.label,
            mimeType = media.mimeType,
            inlineBase64Data = media.inlineBase64Data,
            thumbnailBase64Data = media.thumbnailBase64Data,
            uri = media.uri,
        )
    }
}

object AntigravityAndroidImageCache {
    private const val MAX_REMOTE_IMAGE_BYTES = 8 * 1024 * 1024

    private val thumbnailCache = LruCache<String, ImageBitmap>(64)
    private val fullCache = LruCache<String, ImageBitmap>(16)

    fun decodeBase64Sync(
        cacheKey: String,
        base64Data: String?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        if (base64Data.isNullOrBlank()) return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        val key = "$cacheKey:$maxSidePx"
        cache.get(key)?.let { return it }
        val bytes = runCatching { Base64.decode(base64Data, Base64.DEFAULT) }.getOrNull() ?: return null
        return decodeBytesSync(cacheKey = key, bytes = bytes, isThumbnail = isThumbnail, maxSidePx = maxSidePx)
    }

    fun peekCachedUri(
        rawUri: String?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        return cache.get("uri:$trimmed:$maxSidePx")
    }

    fun decodeBytesSync(
        cacheKey: String,
        bytes: ByteArray?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        cache.get(cacheKey)?.let { return it }
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            if (largest > maxSidePx && maxSidePx > 0) {
                while (largest / (sampleSize * 2) >= maxSidePx) {
                    sampleSize *= 2
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            (BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size))?.asImageBitmap()
        }.getOrNull() ?: return null
        cache.put(cacheKey, bitmap)
        return bitmap
    }

    suspend fun loadImageBitmap(
        item: ImagePreviewItem,
        isThumbnail: Boolean,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
    ): ImageBitmap? {
        val maxSide = if (isThumbnail) 420 else 2048
        val preferredB64 = if (isThumbnail) {
            item.thumbnailBase64Data?.takeIf { it.isNotBlank() } ?: item.inlineBase64Data?.takeIf { it.isNotBlank() }
        } else {
            item.inlineBase64Data?.takeIf { it.isNotBlank() } ?: item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
        }
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            return withContext(Dispatchers.Default) {
                decodeBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}:$maxSide",
                    bytes = item.binaryData,
                    isThumbnail = isThumbnail,
                    maxSidePx = maxSide,
                )
            }
        }
        if (preferredB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBase64Sync(
                    cacheKey = "b64:${item.id}:${preferredB64.length}",
                    base64Data = preferredB64,
                    isThumbnail = isThumbnail,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) return decoded
        }
        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        val uriKey = "uri:$rawUri:$maxSide"
        cache.get(uriKey)?.let { return it }

        val lower = rawUri.lowercase()
        if (lower.startsWith("data:")) {
            val decoded = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = decoded, isThumbnail = isThumbnail, maxSidePx = maxSide)
            }
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val bytes = fetchHttpImageBytes(rawUri) ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = bytes, isThumbnail = isThumbnail, maxSidePx = maxSide)
            }
        }

        val resolved = resolveEmbedResource?.invoke(rawUri) ?: return null
        val resolvedBytes = resolved.binaryData ?: return null
        return withContext(Dispatchers.Default) {
            decodeBytesSync(cacheKey = uriKey, bytes = resolvedBytes, isThumbnail = isThumbnail, maxSidePx = maxSide)
        }
    }

    private suspend fun fetchHttpImageBytes(urlString: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlString).openConnection() as? HttpURLConnection) ?: return@runCatching null
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.useCaches = true
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_REMOTE_IMAGE_BYTES) return@runCatching null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

@Composable
fun StepMediaThumbnailTile(
    media: StepMediaAttachment,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val resolveEmbed = LocalEmbedResourceResolver.current
    val previewItem = remember(media) { ImagePreviewItem.fromStepMedia(media) }
    val syncBitmap = remember(media.id, media.thumbnailBase64Data, media.inlineBase64Data, media.uri) {
        val b64 = media.thumbnailBase64Data?.takeIf { it.isNotBlank() } ?: media.inlineBase64Data
        AntigravityAndroidImageCache.decodeBase64Sync(
            cacheKey = "b64:${media.id}:${b64?.length ?: 0}",
            base64Data = b64,
            isThumbnail = true,
        ) ?: AntigravityAndroidImageCache.peekCachedUri(
            rawUri = media.uri,
            isThumbnail = true,
        )
    }
    var loadedBitmap by remember(media.id, media.uri, media.inlineBase64Data) { mutableStateOf(syncBitmap) }
    var isLoading by remember(media.id, media.uri) { mutableStateOf(syncBitmap == null && !media.uri.isNullOrBlank()) }

    LaunchedEffect(media.id, media.uri, media.inlineBase64Data, media.thumbnailBase64Data) {
        if (loadedBitmap == null) {
            isLoading = true
            loadedBitmap = AntigravityAndroidImageCache.loadImageBitmap(
                item = previewItem,
                isThumbnail = true,
                resolveEmbedResource = resolveEmbed,
            )
            isLoading = false
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .width(width)
            .height(height)
            .antigravityTactilePress(interactionSource = interactionSource, pressedScale = 0.96f)
            .testTag("step-media-thumb-${media.id}"),
        shape = RoundedCornerShape(cornerRadius),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = loadedBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = tr("Preview image ${media.label}", "预览图片 ${media.label}"),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isLoading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = media.label,
                        tint = colors.accentPeriwinkle,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = media.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MarkdownInlineImageCard(
    id: String,
    src: String,
    caption: String,
    onFallbackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val resolveEmbed = LocalEmbedResourceResolver.current
    val previewItem = remember(id, src, caption) {
        ImagePreviewItem(
            id = id,
            title = caption,
            mimeType = ResolvedEmbedResource.inferredMimeType(src),
            uri = src,
        )
    }
    var loadedBitmap by remember(src) {
        val initial = AntigravityAndroidImageCache.peekCachedUri(
            rawUri = src,
            isThumbnail = true,
        ) ?: if (src.startsWith("data:", ignoreCase = true)) {
            ResolvedEmbedResource.decodeDataUri(src)?.binaryData?.let { bytes ->
                AntigravityAndroidImageCache.decodeBytesSync(
                    cacheKey = "uri:$src:420",
                    bytes = bytes,
                    isThumbnail = true,
                )
            }
        } else {
            null
        }
        mutableStateOf(initial)
    }
    var isLoading by remember(src) { mutableStateOf(loadedBitmap == null && src.isNotBlank()) }
    var showFullScreen by remember(id) { mutableStateOf(false) }

    LaunchedEffect(src, resolveEmbed) {
        if (loadedBitmap == null && src.isNotBlank()) {
            isLoading = true
            loadedBitmap = AntigravityAndroidImageCache.loadImageBitmap(
                item = previewItem,
                isThumbnail = true,
                resolveEmbedResource = resolveEmbed,
            )
            isLoading = false
        }
    }

    if (showFullScreen) {
        FullScreenImagePreviewDialog(
            items = listOf(previewItem),
            initialIndex = 0,
            onDismiss = { showFullScreen = false },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val bmp = loadedBitmap
        when {
            bmp != null -> {
                val interactionSource = remember { MutableInteractionSource() }
                Surface(
                    onClick = { showFullScreen = true },
                    interactionSource = interactionSource,
                    modifier = Modifier
                        .fillMaxWidth()
                        .antigravityTactilePress(interactionSource = interactionSource, pressedScale = 0.98f)
                        .testTag("markdown-image-thumb-$id"),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = tr("Preview image $caption", "预览图片 $caption"),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                    )
                }
            }
            isLoading -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = tr("Loading image…", "正在加载图片…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
            else -> {
                AntigravitySurfaceCard(
                    containerColor = colors.surfaceSubtleBox,
                    cornerRadius = 14.dp,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    onClick = onFallbackClick,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = tr("Image", "图片"),
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = caption,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = src,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (bmp != null && caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun FullScreenImagePreviewDialog(
    items: List<ImagePreviewItem>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val resolveEmbed = LocalEmbedResourceResolver.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        CompositionLocalProvider(LocalEmbedResourceResolver provides resolveEmbed) {
            val pagerState = rememberPagerState(initialPage = safeInitial) { items.size }
            val activeItem = items.getOrNull(pagerState.currentPage) ?: items.first()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("image-preview-lightbox"),
            ) {
                if (items.size > 1) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("image-preview-pager"),
                    ) { page ->
                        ZoomableImagePreviewPage(
                            item = items[page],
                            isActivePage = pagerState.currentPage == page,
                        )
                    }
                } else {
                    ZoomableImagePreviewPage(
                        item = items.first(),
                        isActivePage = true,
                    )
                }

                // Floating Top Chrome
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color(0xCC18181B),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = activeItem.title.ifBlank { tr("Image Preview", "图片预览") },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("image-preview-title"),
                            )
                            if (items.size > 1) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${items.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.testTag("image-preview-counter"),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    val closeInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onDismiss,
                        interactionSource = closeInteraction,
                        modifier = Modifier
                            .size(38.dp)
                            .antigravityTactilePress(interactionSource = closeInteraction, pressedScale = 0.92f)
                            .testTag("image-preview-close"),
                        shape = CircleShape,
                        color = Color(0xCC18181B),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.2f)),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr("Close preview", "关闭预览"),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImagePreviewPage(
    item: ImagePreviewItem,
    isActivePage: Boolean = true,
) {
    val resolveEmbed = LocalEmbedResourceResolver.current
    val designProfile = LocalAntigravityDesignProfile.current
    val syncBitmap = remember(item.id, item.inlineBase64Data, item.thumbnailBase64Data, item.binaryData) {
        when {
            item.binaryData != null && item.binaryData.isNotEmpty() ->
                AntigravityAndroidImageCache.decodeBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}:2048",
                    bytes = item.binaryData,
                    isThumbnail = false,
                )
            !item.inlineBase64Data.isNullOrBlank() ->
                AntigravityAndroidImageCache.decodeBase64Sync(
                    cacheKey = "b64:${item.id}:${item.inlineBase64Data.length}",
                    base64Data = item.inlineBase64Data,
                    isThumbnail = false,
                )
            else -> null
        }
    }
    var bitmap by remember(item.id, item.uri, item.inlineBase64Data) { mutableStateOf(syncBitmap) }
    var isLoading by remember(item.id, item.uri) { mutableStateOf(syncBitmap == null) }

    LaunchedEffect(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        if (bitmap == null) {
            isLoading = true
            bitmap = AntigravityAndroidImageCache.loadImageBitmap(
                item = item,
                isThumbnail = false,
                resolveEmbedResource = resolveEmbed,
            )
            isLoading = false
        }
    }

    var targetScale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            targetScale = 1f
            offset = Offset.Zero
        }
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = AntigravityMotion.pressScaleSpring(designProfile),
        label = "imagePreviewZoomScale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (targetScale > 1.05f) {
                            targetScale = 1f
                            offset = Offset.Zero
                        } else {
                            targetScale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        val isMultiTouchPinch = pressedCount >= 2 && zoomChange != 1f
                        if (isMultiTouchPinch || (pressedCount >= 2 && targetScale > 1.02f)) {
                            val nextScale = (targetScale * zoomChange).coerceIn(1f, 4f)
                            targetScale = nextScale
                            if (nextScale <= 1.02f) {
                                offset = Offset.Zero
                            } else {
                                val maxX = max(0f, (containerSize.width * (nextScale - 1f)) / 2f)
                                val maxY = max(0f, (containerSize.height * (nextScale - 1f)) / 2f)
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else if (targetScale > 1.02f && panChange != Offset.Zero) {
                            val maxX = max(0f, (containerSize.width * (targetScale - 1f)) / 2f)
                            val maxY = max(0f, (containerSize.height * (targetScale - 1f)) / 2f)
                            val atLeftEdgeSwipingPrev = offset.x >= maxX - 1f && panChange.x > 0f
                            val atRightEdgeSwipingNext = offset.x <= -maxX + 1f && panChange.x < 0f
                            val mostlyHorizontal = abs(panChange.x) > abs(panChange.y)
                            if (!((atLeftEdgeSwipingPrev || atRightEdgeSwipingNext) && mostlyHorizontal)) {
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                        // At 1x zoom with 1 finger, do not consume pointer events so HorizontalPager
                        // receives horizontal swipes directly and switches images seamlessly.
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        when {
            loaded != null -> {
                Image(
                    bitmap = loaded,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 56.dp)
                        .graphicsLayer {
                            scaleX = animatedScale
                            scaleY = animatedScale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            }
            isLoading -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    Text(
                        text = tr("Loading image…", "正在加载图片…"),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
            }
            else -> {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = tr("Unable to load full-resolution image", "无法加载原图"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                    if (item.title.isNotBlank()) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color.White.copy(alpha = 0.55f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
