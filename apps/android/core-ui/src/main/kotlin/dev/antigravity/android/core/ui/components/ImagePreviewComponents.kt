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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.mutableIntStateOf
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
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.StepMediaAttachment
import kotlin.coroutines.cancellation.CancellationException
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

/** Loads the next 2 MB byte chunk for a truncated remote text/code resource by byte offset. */
val LocalEmbedResourceMoreLoader = compositionLocalOf<(suspend (ResolvedEmbedResource) -> ResolvedEmbedResource?)?> { null }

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
    private val thumbnailByIdentityCache = LruCache<String, ImageBitmap>(128)
    private val fullCache = LruCache<String, ImageBitmap>(16)

    private fun normalizedIdentityUri(rawUri: String?): String? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("data:")) {
            return trimmed
        }
        return ResolvedEmbedResource.normalizePath(trimmed).ifEmpty { trimmed }
    }

    private fun stripDataUriBase64Prefix(raw: String?): String? {
        var trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val commaIdx = trimmed.indexOf(',')
            if (commaIdx >= 0) {
                trimmed = trimmed.substring(commaIdx + 1).trim()
            }
        }
        return trimmed.takeIf { it.isNotEmpty() }
    }

    fun cacheThumbnailIdentity(bitmap: ImageBitmap, itemId: String?, rawUri: String?) {
        itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
            thumbnailByIdentityCache.put("id:$id", bitmap)
        }
        normalizedIdentityUri(rawUri)?.let { norm ->
            thumbnailByIdentityCache.put("uri:$norm", bitmap)
        }
    }

    fun peekBestThumbnail(item: ImagePreviewItem): ImageBitmap? {
        item.id.trim().takeIf { it.isNotEmpty() }?.let { id ->
            thumbnailByIdentityCache.get("id:$id")?.let { return it }
        }
        normalizedIdentityUri(item.uri)?.let { norm ->
            thumbnailByIdentityCache.get("uri:$norm")?.let { return it }
        }
        peekCachedUri(rawUri = item.uri, isThumbnail = true)?.let { return it }
        val thumbB64 = item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
        if (thumbB64 != null) {
            decodeBase64Sync(
                cacheKey = "thumb-preview:${item.id}:${thumbB64.length}",
                base64Data = thumbB64,
                isThumbnail = true,
                maxSidePx = 640,
            )?.let { decoded ->
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        return null
    }

    fun peekFullImage(item: ImagePreviewItem): ImageBitmap? {
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            decodeBytesSync(
                cacheKey = "bin:${item.id}:${item.binaryData.size}:2048",
                bytes = item.binaryData,
                isThumbnail = false,
            )?.let { return it }
        }
        if (!item.inlineBase64Data.isNullOrBlank()) {
            decodeBase64Sync(
                cacheKey = "b64:${item.id}:${item.inlineBase64Data.length}",
                base64Data = item.inlineBase64Data,
                isThumbnail = false,
            )?.let { return it }
        }
        peekCachedUri(rawUri = item.uri, isThumbnail = false)?.let { return it }
        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (rawUri.startsWith("data:", ignoreCase = true)) {
            val decoded = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return null
            return decodeBytesSync(
                cacheKey = "uri:$rawUri:2048",
                bytes = decoded,
                isThumbnail = false,
                maxSidePx = 2048,
            )
        }
        return null
    }

    fun decodeBase64Sync(
        cacheKey: String,
        base64Data: String?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        val cleaned = stripDataUriBase64Prefix(base64Data) ?: return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        val key = "$cacheKey:$maxSidePx"
        cache.get(key)?.let { return it }
        val bytes = runCatching { Base64.decode(cleaned, Base64.DEFAULT) }.getOrNull() ?: return null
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
        }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        cache.put(cacheKey, bitmap)
        return bitmap
    }

    /**
     * Loads the full-resolution image for [FullScreenImagePreviewDialog] without short-circuiting
     * on `thumbnailBase64Data` when a remote/host `uri` is present.
     */
    suspend fun loadFullImageBitmap(
        item: ImagePreviewItem,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
    ): ImageBitmap? {
        val maxSide = 2048
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}:$maxSide",
                    bytes = item.binaryData,
                    isThumbnail = false,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        val inlineB64 = item.inlineBase64Data?.takeIf { it.isNotBlank() }
        if (inlineB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBase64Sync(
                    cacheKey = "b64:${item.id}:${inlineB64.length}",
                    base64Data = inlineB64,
                    isThumbnail = false,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }

        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uriKey = "uri:$rawUri:$maxSide"
        fullCache.get(uriKey)?.let { return it }

        val lower = rawUri.lowercase()
        if (lower.startsWith("data:")) {
            val decodedBytes = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = decodedBytes, isThumbnail = false, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val bytes = fetchHttpImageBytes(rawUri) ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = bytes, isThumbnail = false, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        val resolved = try {
            resolveEmbedResource?.invoke(rawUri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null

        val resolvedBytes = resolved.binaryData ?: run {
            if (resolved.source == EmbedResourceSource.DIRECT_NETWORK &&
                (lower.startsWith("https://") || lower.startsWith("http://"))
            ) {
                fetchHttpImageBytes(rawUri)
            } else {
                null
            }
        } ?: return null

        return withContext(Dispatchers.Default) {
            decodeBytesSync(cacheKey = uriKey, bytes = resolvedBytes, isThumbnail = false, maxSidePx = maxSide)
        }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
    }

    suspend fun loadImageBitmap(
        item: ImagePreviewItem,
        isThumbnail: Boolean,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
    ): ImageBitmap? {
        if (!isThumbnail) {
            loadFullImageBitmap(item = item, resolveEmbedResource = resolveEmbedResource)?.let { return it }
            if (item.uri.isNullOrBlank()) {
                val thumbB64 = item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
                if (thumbB64 != null) {
                    return withContext(Dispatchers.Default) {
                        decodeBase64Sync(
                            cacheKey = "b64:${item.id}:${thumbB64.length}",
                            base64Data = thumbB64,
                            isThumbnail = false,
                            maxSidePx = 2048,
                        )
                    }
                }
            }
            return null
        }

        val maxSide = 420
        val preferredB64 = item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
            ?: item.inlineBase64Data?.takeIf { it.isNotBlank() }
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            return withContext(Dispatchers.Default) {
                decodeBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}:$maxSide",
                    bytes = item.binaryData,
                    isThumbnail = true,
                    maxSidePx = maxSide,
                )
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = item.uri) }
        }
        if (preferredB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBase64Sync(
                    cacheKey = "b64:${item.id}:${preferredB64.length}",
                    base64Data = preferredB64,
                    isThumbnail = true,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uriKey = "uri:$rawUri:$maxSide"
        thumbnailCache.get(uriKey)?.let {
            cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri)
            return it
        }

        val lower = rawUri.lowercase()
        if (lower.startsWith("data:")) {
            val decoded = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = decoded, isThumbnail = true, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val bytes = fetchHttpImageBytes(rawUri) ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = bytes, isThumbnail = true, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        val resolved = try {
            resolveEmbedResource?.invoke(rawUri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        val resolvedBytes = resolved.binaryData ?: return null
        return withContext(Dispatchers.Default) {
            decodeBytesSync(cacheKey = uriKey, bytes = resolvedBytes, isThumbnail = true, maxSidePx = maxSide)
        }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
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
        (AntigravityAndroidImageCache.decodeBase64Sync(
            cacheKey = "b64:${media.id}:${b64?.length ?: 0}",
            base64Data = b64,
            isThumbnail = true,
        ) ?: AntigravityAndroidImageCache.peekCachedUri(
            rawUri = media.uri,
            isThumbnail = true,
        ))?.also { bmp ->
            AntigravityAndroidImageCache.cacheThumbnailIdentity(bmp, itemId = media.id, rawUri = media.uri)
        }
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

private enum class ImagePreviewLoadPhase {
    LOADING,
    LOADED,
    FAILED,
}

@Composable
private fun ZoomableImagePreviewPage(
    item: ImagePreviewItem,
    isActivePage: Boolean = true,
) {
    val resolveEmbed = LocalEmbedResourceResolver.current
    val designProfile = LocalAntigravityDesignProfile.current
    val hasFetchableSource = !item.uri.isNullOrBlank()

    val syncFullBitmap = remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        AntigravityAndroidImageCache.peekFullImage(item)
    }
    val syncThumbBitmap = remember(item.id, item.uri, item.thumbnailBase64Data, syncFullBitmap) {
        if (syncFullBitmap == null) AntigravityAndroidImageCache.peekBestThumbnail(item) else null
    }

    var fullBitmap by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableStateOf(syncFullBitmap)
    }
    var thumbnailBitmap by remember(item.id, item.uri, item.thumbnailBase64Data) {
        mutableStateOf(syncThumbBitmap)
    }
    var loadPhase by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableStateOf(
            when {
                syncFullBitmap != null -> ImagePreviewLoadPhase.LOADED
                hasFetchableSource -> ImagePreviewLoadPhase.LOADING
                syncThumbBitmap != null -> ImagePreviewLoadPhase.LOADED
                else -> ImagePreviewLoadPhase.FAILED
            },
        )
    }
    var reloadNonce by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableIntStateOf(0)
    }

    // When the user swipes onto a page whose full-resolution image is not loaded yet
    // (e.g. a previous prefetch failed transiently), automatically re-seed from cache
    // or trigger a fresh load.
    LaunchedEffect(isActivePage) {
        if (!isActivePage) return@LaunchedEffect
        if (fullBitmap == null) {
            AntigravityAndroidImageCache.peekFullImage(item)?.let { cached ->
                fullBitmap = cached
                loadPhase = ImagePreviewLoadPhase.LOADED
                return@LaunchedEffect
            }
            if (thumbnailBitmap == null) {
                thumbnailBitmap = AntigravityAndroidImageCache.peekBestThumbnail(item)
            }
            if (hasFetchableSource && loadPhase == ImagePreviewLoadPhase.FAILED) {
                loadPhase = ImagePreviewLoadPhase.LOADING
                reloadNonce += 1
            }
        }
    }

    LaunchedEffect(item.id, item.uri, item.inlineBase64Data, item.binaryData, reloadNonce, resolveEmbed) {
        if (fullBitmap != null) {
            loadPhase = ImagePreviewLoadPhase.LOADED
            return@LaunchedEffect
        }
        AntigravityAndroidImageCache.peekFullImage(item)?.let { cached ->
            fullBitmap = cached
            loadPhase = ImagePreviewLoadPhase.LOADED
            return@LaunchedEffect
        }
        if (thumbnailBitmap == null) {
            thumbnailBitmap = AntigravityAndroidImageCache.peekBestThumbnail(item)
        }
        if (!hasFetchableSource) {
            loadPhase = if (thumbnailBitmap != null) ImagePreviewLoadPhase.LOADED else ImagePreviewLoadPhase.FAILED
            return@LaunchedEffect
        }

        loadPhase = ImagePreviewLoadPhase.LOADING
        val fetched = AntigravityAndroidImageCache.loadFullImageBitmap(
            item = item,
            resolveEmbedResource = resolveEmbed,
        )
        if (fetched != null) {
            fullBitmap = fetched
            loadPhase = ImagePreviewLoadPhase.LOADED
        } else {
            loadPhase = ImagePreviewLoadPhase.FAILED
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
        val displayBitmap = fullBitmap ?: thumbnailBitmap
        val isShowingThumbnailOnly = fullBitmap == null && thumbnailBitmap != null
        when {
            displayBitmap != null -> {
                Image(
                    bitmap = displayBitmap,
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
                        }
                        .testTag(if (isShowingThumbnailOnly) "image-preview-thumbnail" else "image-preview-full"),
                )

                if (isShowingThumbnailOnly && loadPhase == ImagePreviewLoadPhase.LOADING) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color(0xCC18181B),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 42.dp)
                            .testTag("image-preview-loading"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = tr("Loading full image…", "正在加载原图…"),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                    }
                } else if (isShowingThumbnailOnly && loadPhase == ImagePreviewLoadPhase.FAILED && hasFetchableSource) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color(0xCC18181B),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 42.dp)
                            .testTag("image-preview-error"),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = tr("Full image unavailable", "原图加载失败"),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                            Surface(
                                onClick = {
                                    loadPhase = ImagePreviewLoadPhase.LOADING
                                    reloadNonce += 1
                                },
                                shape = RoundedCornerShape(100.dp),
                                color = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier.testTag("image-preview-retry"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = tr("Retry", "重试"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            loadPhase == ImagePreviewLoadPhase.LOADING -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xCC18181B),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.testTag("image-preview-loading"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp),
                        )
                        Text(
                            text = tr("Loading image…", "正在加载图片…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .testTag("image-preview-error"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = tr("Failed to load image", "图片加载失败"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = TextAlign.Center,
                    )
                    if (item.title.isNotBlank()) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color.White.copy(alpha = 0.6f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        text = if (hasFetchableSource) {
                            tr("Check host or network connection and try again.", "请检查主机或网络连接后重试。")
                        } else {
                            tr("Image data is unavailable.", "图片数据不可用。")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.58f),
                        textAlign = TextAlign.Center,
                    )
                    if (hasFetchableSource) {
                        val retryInteraction = remember { MutableInteractionSource() }
                        Surface(
                            onClick = {
                                loadPhase = ImagePreviewLoadPhase.LOADING
                                reloadNonce += 1
                            },
                            interactionSource = retryInteraction,
                            shape = RoundedCornerShape(100.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.24f)),
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .antigravityTactilePress(interactionSource = retryInteraction, pressedScale = 0.94f)
                                .testTag("image-preview-retry"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = tr("Retry", "重试"),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
