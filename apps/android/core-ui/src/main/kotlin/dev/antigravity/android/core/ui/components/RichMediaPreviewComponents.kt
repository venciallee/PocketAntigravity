package dev.antigravity.android.core.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownDesktopOnlyLinkKind
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.SemanticIcon
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Injects adaptive Light/Dark Antigravity theme CSS variables and responsive viewport meta
 * into agent-generated HTML/SVG widgets (1:1 parity with iOS `AntigravityEmbedHTMLWrapper`).
 */
object AndroidEmbedHtmlWrapper {
    private const val BRIDGE_MARKER = "data-agy-theme-bridge"

    private fun themeBridgeInjection(isDarkMode: Boolean): String {
        val background = if (isDarkMode) "#090A0D" else "#F4F5F8"
        val card = if (isDarkMode) "#141519" else "#FFFFFF"
        val popover = if (isDarkMode) "#1D1F26" else "#FFFFFF"
        val foreground = if (isDarkMode) "#F5F6F8" else "#111318"
        val primary = if (isDarkMode) "#8EB4FF" else "#2F66E8"
        val primaryForeground = if (isDarkMode) "#0A0E17" else "#FFFFFF"
        val secondary = if (isDarkMode) "#1D1F26" else "#E6E9F2"
        val secondaryForeground = if (isDarkMode) "#DCE6FF" else "#1E46A8"
        val muted = if (isDarkMode) "#1D1F26" else "#EEF0F6"
        val mutedForeground = if (isDarkMode) "#8A909E" else "#5B6170"
        val destructive = if (isDarkMode) "#F07167" else "#CF372E"
        val border = if (isDarkMode) "rgba(255,255,255,0.10)" else "rgba(0,0,0,0.10)"
        val input = if (isDarkMode) "rgba(255,255,255,0.12)" else "rgba(0,0,0,0.12)"
        val colorSchemeCss = if (isDarkMode) "dark" else "light"

        return """
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0">
            <style $BRIDGE_MARKER="$colorSchemeCss">
              :root {
                --background: $background;
                --card: $card;
                --card-foreground: $foreground;
                --popover: $popover;
                --popover-foreground: $foreground;
                --foreground: $foreground;
                --primary: $primary;
                --primary-foreground: $primaryForeground;
                --secondary: $secondary;
                --secondary-foreground: $secondaryForeground;
                --muted: $muted;
                --muted-foreground: $mutedForeground;
                --accent: $secondary;
                --accent-foreground: $foreground;
                --destructive: $destructive;
                --border: $border;
                --input: $input;
                --ring: $primary;
                color-scheme: $colorSchemeCss;
              }
              html, body {
                margin: 0;
                padding: 0;
                background: var(--background);
                color: var(--foreground);
                font-family: -apple-system, BlinkMacSystemFont, Roboto, sans-serif;
                max-width: 100%;
                overflow-x: auto;
              }
              svg, img, canvas { max-width: 100%; height: auto; }
            </style>
        """.trimIndent()
    }

    fun wrapHtml(rawHtml: String, isDarkMode: Boolean): String {
        if (rawHtml.contains(BRIDGE_MARKER)) return rawHtml
        val injection = themeBridgeInjection(isDarkMode)
        val headIdx = rawHtml.indexOf("<head>", ignoreCase = true)
        if (headIdx >= 0) {
            val insertAt = headIdx + "<head>".length
            return rawHtml.substring(0, insertAt) + "\n" + injection + "\n" + rawHtml.substring(insertAt)
        }
        if (rawHtml.contains("<html", ignoreCase = true)) {
            return "$injection\n$rawHtml"
        }
        return "<!doctype html><html><head><meta charset=\"utf-8\">$injection</head><body>$rawHtml</body></html>"
    }

    fun wrapSvg(rawSvg: String, isDarkMode: Boolean): String {
        val injection = themeBridgeInjection(isDarkMode)
        return """
            <!doctype html>
            <html>
            <head><meta charset="utf-8">$injection</head>
            <body style="display:flex;justify-content:center;align-items:center;padding:12px;box-sizing:border-box;">
              $rawSvg
            </body>
            </html>
        """.trimIndent()
    }
}

/**
 * Sandboxed Android `WebView` for interactive HTML/SVG widgets and remote URL previews.
 * Disables local file/content URI access and routes top-level external links to the system browser.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SandboxedHtmlWidgetWebView(
    htmlContent: String?,
    remoteUrl: String?,
    isDarkMode: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val signature = remember(htmlContent, remoteUrl, isDarkMode) {
        "$isDarkMode|${htmlContent.orEmpty().hashCode()}|${remoteUrl.orEmpty()}"
    }
    var lastLoadedSignature by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    builtInZoomControls = true
                    displayZoomControls = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return false
                        val lower = url.lowercase()
                        if (lower.startsWith("https://antigravity.local") || lower == "about:blank") {
                            return false
                        }
                        if (remoteUrl != null && url == remoteUrl) {
                            return false
                        }
                        if (lower.startsWith("https://") || lower.startsWith("http://")) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            return true
                        }
                        return true
                    }
                }
                webViewRef = this
            }
        },
        update = { wv ->
            if (lastLoadedSignature != signature) {
                lastLoadedSignature = signature
                when {
                    !htmlContent.isNullOrEmpty() -> {
                        wv.loadDataWithBaseURL(
                            "https://antigravity.local/",
                            htmlContent,
                            "text/html",
                            "utf-8",
                            null,
                        )
                    }
                    !remoteUrl.isNullOrEmpty() -> {
                        wv.loadUrl(remoteUrl)
                    }
                }
            }
        },
    )
}

/**
 * Native Android `VideoView` player backed by scoped cache file for binary video bytes or direct URL.
 */
@Composable
fun SandboxedVideoPreviewPlayer(
    binaryData: ByteArray?,
    remoteUrl: String?,
    fileNameHint: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var playableUri by remember(binaryData, remoteUrl) { mutableStateOf<Uri?>(null) }
    var tempFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(binaryData, remoteUrl, fileNameHint) {
        tempFile?.delete()
        tempFile = null
        if (!remoteUrl.isNullOrBlank()) {
            playableUri = Uri.parse(remoteUrl)
            return@LaunchedEffect
        }
        val bytes = binaryData
        if (bytes == null || bytes.isEmpty()) {
            playableUri = null
            return@LaunchedEffect
        }
        val file = withContext(Dispatchers.IO) {
            val ext = fileNameHint.substringAfterLast('.', "mp4").lowercase()
            val safeExt = if (ext in setOf("mp4", "mov", "m4v", "webm", "mp3", "wav", "m4a", "aac", "ogg")) ext else "mp4"
            val f = File(context.cacheDir, "agy-video-${UUID.randomUUID()}.$safeExt")
            f.writeBytes(bytes)
            f
        }
        tempFile = file
        playableUri = Uri.fromFile(file)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { tempFile?.delete() }
            tempFile = null
        }
    }

    val uri = playableUri
    if (uri == null) {
        Box(
            modifier = modifier.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = LocalAntigravityColors.current.accentPeriwinkle,
            )
        }
    } else {
        AndroidView(
            modifier = modifier.background(Color.Black),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setVideoURI(uri)
                    setOnPreparedListener { mp ->
                        mp.isLooping = false
                        start()
                    }
                }
            },
            update = { vv ->
                if (vv.tag != uri.toString()) {
                    vv.tag = uri.toString()
                    vv.setVideoURI(uri)
                }
            },
        )
    }
}

/**
 * Native Android `PdfRenderer` page viewer for binary PDF bytes.
 */
@Composable
fun SandboxedPdfPreviewView(
    pdfBytes: ByteArray,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalAntigravityColors.current
    var renderedPages by remember(pdfBytes) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var isRendering by remember(pdfBytes) { mutableStateOf(true) }
    var totalPages by remember(pdfBytes) { mutableIntStateOf(0) }

    LaunchedEffect(pdfBytes) {
        isRendering = true
        val (pages, count) = withContext(Dispatchers.IO) {
            var tempFile: File? = null
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                tempFile = File(context.cacheDir, "agy-pdf-${UUID.randomUUID()}.pdf").apply {
                    writeBytes(pdfBytes)
                }
                pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val pageCount = renderer.pageCount
                val limit = pageCount.coerceAtMost(20)
                val out = ArrayList<ImageBitmap>(limit)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val scale = (1080f / page.width.coerceAtLeast(1)).coerceIn(1f, 2f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.add(bmp.asImageBitmap())
                    }
                }
                out to pageCount
            } catch (_: Throwable) {
                emptyList<ImageBitmap>() to 0
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                runCatching { tempFile?.delete() }
            }
        }
        renderedPages = pages
        totalPages = count
        isRendering = false
    }

    when {
        isRendering -> {
            Box(
                modifier = modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = colors.accentPeriwinkle,
                )
            }
        }
        renderedPages.isEmpty() -> {
            Box(
                modifier = modifier.fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr("Unable to render PDF document.", "无法渲染 PDF 文档。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
        }
        else -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (totalPages > renderedPages.size) {
                    Text(
                        text = tr(
                            "Showing first ${renderedPages.size} of $totalPages pages",
                            "显示前 ${renderedPages.size} / $totalPages 页",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                renderedPages.forEachIndexed { idx, bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = tr("PDF page ${idx + 1}", "PDF 第 ${idx + 1} 页"),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

/**
 * Hands an Office / iWork document to another app through a read-only, single-file
 * [ArtifactPreviewFileProvider] grant. Android has no built-in Office renderer, so the user explicitly
 * picks the viewer in the system chooser (parity with iOS `QuickLookDocumentLauncher`).
 */
@Composable
fun DocumentOpenWithCard(
    documentBytes: ByteArray,
    fileName: String,
    mimeType: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalAntigravityColors.current
    val scope = rememberCoroutineScope()
    var errorText by remember(documentBytes) { mutableStateOf<String?>(null) }
    val chooserTitle = tr("Open with", "打开方式")
    val noAppText = tr("No installed app can open this document.", "没有可打开此文档的已安装应用。")
    val failedText = tr("Couldn't prepare the document.", "无法准备该文档。")
    val sizeLabel = remember(documentBytes.size) { Formatter.formatShortFileSize(context, documentBytes.size.toLong()) }

    Column(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = SemanticIcon.EMBED_DOCUMENT.toMaterialIcon(),
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sizeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkSecondary,
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                modifier = Modifier
                    .testTag("button-open-document-with")
                    .clickable {
                        scope.launch {
                            errorText = try {
                                val file = withContext(Dispatchers.IO) {
                                    ArtifactPreviewFileProvider.writeShareableFile(context, fileName, documentBytes)
                                }
                                val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
                                val viewIntent = Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(uri, mimeType)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                val chooser = Intent.createChooser(viewIntent, chooserTitle)
                                val activity = context.findActivity()
                                if (activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                (activity ?: context).startActivity(chooser)
                                null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: ActivityNotFoundException) {
                                noAppText
                            } catch (_: Exception) {
                                failedText
                            }
                        }
                    },
            ) {
                Text(
                    text = tr("Open with…", "用其他应用打开…"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        errorText?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Interactive `<agent-embed>` & host-artifact preview card supporting HTML/SVG widgets,
 * images, videos, PDFs, Markdown, and source-code inspection.
 */
@Composable
fun MarkdownAgentEmbedCard(
    src: String,
    explicitTitle: String?,
    kind: MarkdownEmbedKind,
    isStreamingIncomplete: Boolean,
    allowFullScreenButton: Boolean = true,
    expandedHeightMode: Boolean = false,
    initialResolved: ResolvedEmbedResource? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val clipboard = LocalClipboardManager.current
    val resolver = LocalEmbedResourceResolver.current
    val moreLoader = LocalEmbedResourceMoreLoader.current
    val isDark = isSystemInDarkTheme()

    val displayTitle = remember(src, explicitTitle) {
        AntigravityMarkdownParser.humanReadableEmbedTitle(src, explicitTitle)
    }
    val shortName = remember(src) {
        ResolvedEmbedResource.normalizePath(src).trimEnd('/').substringAfterLast('/')
    }
    val workspaceUri = LocalEmbedWorkspaceUri.current
    val displayPath = remember(src, workspaceUri) { ResolvedEmbedResource.displayPath(src, workspaceUri) }
    var didCopyPath by remember(src) { mutableStateOf(false) }
    LaunchedEffect(didCopyPath) {
        if (didCopyPath) {
            delay(1_500)
            didCopyPath = false
        }
    }
    val copyPathLabel = tr("Copy Path", "复制路径")
    val copyFullPath = {
        clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
        didCopyPath = true
    }

    var resolved by remember(src, initialResolved) { mutableStateOf(initialResolved) }
    var isLoading by remember(src) { mutableStateOf(false) }
    var reloadNonce by remember(src) { mutableIntStateOf(0) }
    var showSourceCode by remember(src) { mutableStateOf(false) }
    var showFullScreen by remember(src) { mutableStateOf(false) }
    var showImageLightbox by remember(src) { mutableStateOf(false) }

    LaunchedEffect(src, isStreamingIncomplete, reloadNonce) {
        if (isStreamingIncomplete || src.isBlank()) return@LaunchedEffect
        if (reloadNonce == 0 && resolved != null) return@LaunchedEffect
        isLoading = true
        resolved = try {
            val lower = src.trim().lowercase()
            when {
                resolver != null -> resolver(src)
                lower.startsWith("data:") -> ResolvedEmbedResource.decodeDataUri(src)
                lower.startsWith("https://") || lower.startsWith("http://") -> ResolvedEmbedResource(
                    uri = src,
                    normalizedPath = src,
                    mimeType = ResolvedEmbedResource.inferredMimeType(src),
                    textContent = null,
                    binaryData = null,
                    source = EmbedResourceSource.DIRECT_NETWORK,
                )
                else -> null
            }
        } finally {
            isLoading = false
        }
    }

    val res = resolved
    val canExpand = res != null && (
        (!res.textContent.isNullOrEmpty() && (res.isHtml || res.isSvg)) ||
            res.source == EmbedResourceSource.DIRECT_NETWORK ||
            (res.isImage && res.binaryData != null) ||
            (res.isVideo && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK)) ||
            (res.isPdf && res.binaryData != null) ||
            !res.textContent.isNullOrEmpty()
        )

    if (showFullScreen) {
        RemoteArtifactPreviewDialog(
            uri = src,
            explicitTitle = explicitTitle,
            initialResolved = res,
            onDismiss = { showFullScreen = false },
        )
    }

    if (showImageLightbox && res != null && res.isImage && res.binaryData != null) {
        FullScreenImagePreviewDialog(
            items = listOf(
                ImagePreviewItem(
                    id = "embed-img-$src",
                    title = displayTitle,
                    mimeType = res.mimeType,
                    binaryData = res.binaryData,
                    uri = src,
                ),
            ),
            initialIndex = 0,
            onDismiss = { showImageLightbox = false },
        )
    }

    val fillsDialogHeight = expandedHeightMode && ResolvedEmbedResource.fileCategory(src) == EmbedFileCategory.TEXT

    Surface(
        modifier = if (fillsDialogHeight) modifier.fillMaxSize() else modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.24f)),
    ) {
        Column(modifier = if (fillsDialogHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            // Card Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSubtleBox)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.accentPeriwinkle.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = kind.semanticIcon.toMaterialIcon(),
                        contentDescription = kind.displayBadge,
                        tint = colors.accentPeriwinkle,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (displayPath.isEmpty()) {
                                Modifier
                            } else {
                                Modifier
                                    .pointerInput(src) { detectTapGestures(onLongPress = { copyFullPath() }) }
                                    .semantics { onLongClick(label = copyPathLabel) { copyFullPath(); true } }
                            },
                        ),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row {
                        val subtitleStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        Text(
                            text = if (didCopyPath) tr("Path Copied", "已复制路径") else kind.displayBadge,
                            style = subtitleStyle,
                            color = if (didCopyPath) colors.statusDone else colors.inkSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (displayPath.isNotEmpty() && !didCopyPath) {
                            Text(
                                text = " · $displayPath",
                                style = subtitleStyle,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.testTag("embed-display-path"),
                            )
                        }
                    }
                }

                if (res != null && !res.textContent.isNullOrEmpty() && (res.isHtml || res.isSvg)) {
                    IconButton(
                        onClick = { showSourceCode = !showSourceCode },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = if (showSourceCode) Icons.Rounded.Visibility else Icons.Rounded.Code,
                            contentDescription = tr("Toggle source", "切换源码"),
                            tint = colors.inkLabel,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                if (allowFullScreenButton && canExpand) {
                    IconButton(
                        onClick = {
                            if (res?.isImage == true && res.binaryData != null) {
                                showImageLightbox = true
                            } else {
                                showFullScreen = true
                            }
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = tr("Expand preview", "全屏预览"),
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            // Body
            when {
                isStreamingIncomplete -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentPeriwinkle,
                        )
                        Text(
                            text = tr("Streaming interactive embed…", "正在流式接收交互式组件…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }

                isLoading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentPeriwinkle,
                        )
                        Text(
                            text = tr(
                                "Loading ${shortName.ifEmpty { "artifact" }}…",
                                "正在加载 ${shortName.ifEmpty { "产物" }}…",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }

                showSourceCode && res?.textContent != null -> {
                    val rawSource = res.textContent.orEmpty()
                    ProgressiveCodePreviewBox(
                        text = rawSource,
                        hasMoreRemoteBytes = res.hasMoreRemoteBytes,
                        loadedByteCount = res.nextByteOffset ?: rawSource.encodeToByteArray().size.toLong(),
                        initialLineLimit = if (expandedHeightMode) 300 else 160,
                        fillsAvailableHeight = fillsDialogHeight,
                        onLoadMoreRemote = if (moreLoader != null && res.hasMoreRemoteBytes) {
                            {
                                val updated = moreLoader(res)
                                if (updated != null) {
                                    resolved = updated
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            null
                        },
                        modifier = if (fillsDialogHeight) {
                            Modifier.fillMaxWidth().weight(1f)
                        } else {
                            Modifier.fillMaxWidth().heightIn(max = if (expandedHeightMode) 520.dp else 280.dp)
                        },
                    )
                }

                res != null && (res.isHtml || res.isSvg) && !res.textContent.isNullOrEmpty() -> {
                    val docHtml = remember(res.textContent, res.isSvg, isDark) {
                        if (res.isSvg) {
                            AndroidEmbedHtmlWrapper.wrapSvg(res.textContent!!, isDark)
                        } else {
                            AndroidEmbedHtmlWrapper.wrapHtml(res.textContent!!, isDark)
                        }
                    }
                    SandboxedHtmlWidgetWebView(
                        htmlContent = docHtml,
                        remoteUrl = null,
                        isDarkMode = isDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (expandedHeightMode) 560.dp else 320.dp)
                            .background(colors.canvasObsidian),
                    )
                }

                res != null && res.source == EmbedResourceSource.DIRECT_NETWORK && !res.isVideo && !res.isAudio -> {
                    SandboxedHtmlWidgetWebView(
                        htmlContent = null,
                        remoteUrl = res.uri,
                        isDarkMode = isDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (expandedHeightMode) 560.dp else 320.dp)
                            .background(colors.canvasObsidian),
                    )
                }

                res != null && res.isImage && res.binaryData != null -> {
                    val bitmap = remember(res.binaryData) {
                        AntigravityAndroidImageCache.decodeBytesSync(
                            cacheKey = "embed:${src}:${res.binaryData?.size ?: 0}",
                            bytes = res.binaryData,
                            isThumbnail = false,
                        )
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = if (expandedHeightMode) 520.dp else 340.dp)
                                .background(colors.surfaceCodeBlock)
                                .clickable { showImageLightbox = true },
                        )
                    } else {
                        EmbedUnavailableFooter(
                            src = src,
                            reason = tr("Could not decode image data.", "无法解码图片数据。"),
                            canRetry = resolver != null,
                            onRetry = { reloadNonce += 1 },
                            onCopyPath = {
                                clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
                            },
                        )
                    }
                }

                res != null && res.isVideo && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK) -> {
                    SandboxedVideoPreviewPlayer(
                        binaryData = res.binaryData,
                        remoteUrl = if (res.source == EmbedResourceSource.DIRECT_NETWORK) res.uri else null,
                        fileNameHint = shortName.ifEmpty { "video.mp4" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (expandedHeightMode) 420.dp else 240.dp),
                    )
                }

                res != null && res.isAudio && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK) -> {
                    SandboxedVideoPreviewPlayer(
                        binaryData = res.binaryData,
                        remoteUrl = if (res.source == EmbedResourceSource.DIRECT_NETWORK) res.uri else null,
                        fileNameHint = shortName.ifEmpty { "audio.m4a" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                    )
                }

                res != null && res.isPdf && res.binaryData != null -> {
                    SandboxedPdfPreviewView(
                        pdfBytes = res.binaryData!!,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                    )
                }

                res != null && !res.textContent.isNullOrEmpty() && res.isMermaid -> {
                    MarkdownContentView(
                        markdown = "```mermaid\n${res.textContent}\n```",
                        modifier = Modifier.padding(12.dp),
                    )
                }

                res != null && !res.textContent.isNullOrEmpty() && kind == MarkdownEmbedKind.MARKDOWN -> {
                    MarkdownContentView(
                        markdown = res.textContent!!,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                res != null && !res.textContent.isNullOrEmpty() -> {
                    val rawText = res.textContent.orEmpty()
                    ProgressiveCodePreviewBox(
                        text = rawText,
                        hasMoreRemoteBytes = res.hasMoreRemoteBytes,
                        loadedByteCount = res.nextByteOffset ?: rawText.encodeToByteArray().size.toLong(),
                        initialLineLimit = if (expandedHeightMode) 300 else 180,
                        fillsAvailableHeight = fillsDialogHeight,
                        onLoadMoreRemote = if (moreLoader != null && res.hasMoreRemoteBytes) {
                            {
                                val updated = moreLoader(res)
                                if (updated != null) {
                                    resolved = updated
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            null
                        },
                        modifier = if (fillsDialogHeight) {
                            Modifier.fillMaxWidth().weight(1f)
                        } else {
                            Modifier.fillMaxWidth().heightIn(max = if (expandedHeightMode) 640.dp else 320.dp)
                        },
                    )
                }

                res != null && res.isDocument && res.binaryData?.isNotEmpty() == true -> {
                    DocumentOpenWithCard(
                        documentBytes = res.binaryData!!,
                        fileName = shortName.ifEmpty { "document" },
                        mimeType = res.mimeType,
                    )
                }

                // Fetched successfully, but no in-app renderer for this format: say so instead of a misleading retry.
                res?.binaryData?.isNotEmpty() == true -> {
                    EmbedUnavailableFooter(
                        src = src,
                        reason = tr(
                            "Preview isn't available for this file type. Copy the path to open it on your computer.",
                            "暂不支持预览此文件类型。可复制路径后在电脑上打开。",
                        ),
                        canRetry = false,
                        onRetry = {},
                        onCopyPath = {
                            clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
                        },
                    )
                }

                else -> {
                    val desktopKind = MarkdownDesktopOnlyLinkKind.detect(src, explicitTitle)
                    val isDesktopOnlyPanel = kind == MarkdownEmbedKind.SIDECAR || desktopKind != null
                    EmbedUnavailableFooter(
                        src = src,
                        reason = if (isDesktopOnlyPanel) {
                            (desktopKind ?: MarkdownDesktopOnlyLinkKind.DESKTOP_PANEL).alertMessage(LocalAppLanguage.current)
                        } else {
                            null
                        },
                        canRetry = resolver != null && !isDesktopOnlyPanel,
                        onRetry = { reloadNonce += 1 },
                        onCopyPath = {
                            clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmbedUnavailableFooter(
    src: String,
    reason: String?,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onCopyPath: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val isLocalPath = src.lowercase().startsWith("file://") || src.trim().startsWith("/")
    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = reason ?: if (isLocalPath) {
                tr(
                    "Host-local artifact on your paired machine. Tap Retry when Desktop or Cloud host is online, or copy the file path.",
                    "此产物位于已配对主机本地。请在桌面端或云端宿主在线时点击重试，或复制文件路径。",
                )
            } else {
                tr("Interactive embed preview unavailable.", "暂无法预览交互式嵌入内容。")
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canRetry) {
                Surface(
                    shape = CircleShape,
                    color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                    modifier = Modifier.clickable(onClick = onRetry),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr("Retry", "重试"),
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = tr("Retry", "重试"),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accentPeriwinkle,
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceElevated,
                modifier = Modifier.clickable(onClick = onCopyPath),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = tr("Copy Path", "复制路径"),
                        tint = colors.inkLabel,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = tr("Copy Path", "复制路径"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkLabel,
                    )
                }
            }
        }
    }
}

private const val CODE_PREVIEW_LINES_PER_BLOCK = 60
private const val CODE_PREVIEW_PAGE_STEP_LINES = 400

private fun buildCodePreviewChunks(
    rawText: String,
    linesPerBlock: Int = CODE_PREVIEW_LINES_PER_BLOCK,
): Pair<List<String>, Int> {
    if (rawText.isEmpty()) return emptyList<String>() to 0
    val lines = rawText.split('\n')
    val total = lines.size
    val blocks = ArrayList<String>((total + linesPerBlock - 1) / linesPerBlock)
    var start = 0
    while (start < total) {
        val end = minOf(total, start + linesPerBlock)
        blocks.add(lines.subList(start, end).joinToString("\n"))
        start = end
    }
    return blocks to total
}

/**
 * Off-main-thread chunked code/text preview backed by a virtualized [LazyColumn] of 60-line blocks,
 * horizontal scrolling, progressive local "Load more" / "Show all", and 2 MB offset-based remote
 * continuation (1:1 parity with iOS `ProgressiveCodePreviewView`).
 */
@Composable
private fun ProgressiveCodePreviewBox(
    text: String,
    hasMoreRemoteBytes: Boolean,
    loadedByteCount: Long,
    initialLineLimit: Int = 300,
    fillsAvailableHeight: Boolean = false,
    onLoadMoreRemote: (suspend () -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val horizontalScrollState = rememberScrollState()

    var blocks by remember { mutableStateOf<List<String>>(emptyList()) }
    var totalLines by remember { mutableIntStateOf(0) }
    var isPreparingChunks by remember { mutableStateOf(true) }
    var visibleLineLimit by remember(initialLineLimit) { mutableIntStateOf(initialLineLimit) }
    var isLoadingRemoteMore by remember { mutableStateOf(false) }
    var remoteLoadFailed by remember { mutableStateOf(false) }

    LaunchedEffect(text.length, text.hashCode()) {
        if (blocks.isEmpty()) isPreparingChunks = true
        val (builtBlocks, count) = withContext(Dispatchers.Default) {
            buildCodePreviewChunks(text)
        }
        blocks = builtBlocks
        totalLines = count
        isPreparingChunks = false
    }

    val visibleBlockCount = if (blocks.isEmpty()) {
        0
    } else {
        val needed = (visibleLineLimit + CODE_PREVIEW_LINES_PER_BLOCK - 1) / CODE_PREVIEW_LINES_PER_BLOCK
        minOf(blocks.size, maxOf(1, needed))
    }
    val displayedLineCount = minOf(totalLines, visibleBlockCount * CODE_PREVIEW_LINES_PER_BLOCK)
    val hasMoreLocalLines = displayedLineCount < totalLines
    val shouldShowFooter = !isPreparingChunks && (hasMoreLocalLines || hasMoreRemoteBytes || isLoadingRemoteMore || remoteLoadFailed)
    val formattedSize = remember(loadedByteCount) {
        Formatter.formatShortFileSize(context, loadedByteCount.coerceAtLeast(0L))
    }

    Column(
        modifier = modifier.background(colors.surfaceCodeBlock),
    ) {
        if (isPreparingChunks && blocks.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillsAvailableHeight) Modifier.weight(1f) else Modifier)
                    .padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp,
                    color = colors.accentPeriwinkle,
                )
                Text(
                    text = tr("Preparing code preview…", "正在准备代码预览…"),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
        } else {
            val visibleBlocks = remember(blocks, visibleBlockCount) {
                blocks.take(visibleBlockCount)
            }
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillsAvailableHeight) Modifier.weight(1f) else Modifier.weight(1f, fill = false)),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    itemsIndexed(
                        items = visibleBlocks,
                        key = { index, _ -> index },
                    ) { _, block ->
                        Text(
                            text = block,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = if (fillsAvailableHeight) 12.sp else 11.5.sp,
                            ),
                            color = colors.inkLabel,
                            softWrap = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(horizontalScrollState),
                        )
                    }
                }
            }
        }

        if (shouldShowFooter) {
            HorizontalDivider(color = colors.subtleDivider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSubtleBox)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (hasMoreRemoteBytes) {
                            tr(
                                "$displayedLineCount / $totalLines+ lines · $formattedSize",
                                "已显示 $displayedLineCount / $totalLines+ 行 · $formattedSize",
                            )
                        } else {
                            tr(
                                "$displayedLineCount / $totalLines lines",
                                "已显示 $displayedLineCount / $totalLines 行",
                            )
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (hasMoreLocalLines) {
                        Surface(
                            shape = CircleShape,
                            color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                            modifier = Modifier
                                .testTag("button-code-load-more")
                                .clickable { visibleLineLimit += CODE_PREVIEW_PAGE_STEP_LINES },
                        ) {
                            Text(
                                text = tr("Load more", "加载更多"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (totalLines - displayedLineCount > CODE_PREVIEW_PAGE_STEP_LINES) {
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceElevated,
                                modifier = Modifier
                                    .testTag("button-code-show-all")
                                    .clickable { visibleLineLimit = totalLines },
                            ) {
                                Text(
                                    text = tr("Show all", "显示全部"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = colors.inkLabel,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }
                    } else if (hasMoreRemoteBytes && onLoadMoreRemote != null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.accentPeriwinkle.copy(alpha = 0.14f),
                            modifier = Modifier
                                .testTag("button-code-load-more-remote")
                                .clickable(enabled = !isLoadingRemoteMore) {
                                    isLoadingRemoteMore = true
                                    remoteLoadFailed = false
                                    scope.launch {
                                        val ok = try {
                                            onLoadMoreRemote()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            false
                                        }
                                        isLoadingRemoteMore = false
                                        if (ok) {
                                            visibleLineLimit += CODE_PREVIEW_PAGE_STEP_LINES
                                        } else {
                                            remoteLoadFailed = true
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isLoadingRemoteMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.6.dp,
                                        color = colors.accentPeriwinkle,
                                    )
                                }
                                Text(
                                    text = if (isLoadingRemoteMore) {
                                        tr("Loading…", "加载中…")
                                    } else {
                                        tr("Load more (+2 MB)", "加载更多 (+2 MB)")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accentPeriwinkle,
                                )
                            }
                        }
                    }
                }
                if (remoteLoadFailed) {
                    Text(
                        text = tr(
                            "Failed to load next chunk. Tap Load more to retry.",
                            "加载下一分块失败，请点击“加载更多”重试。",
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusError,
                    )
                }
            }
        }
    }
}

/**
 * Full-screen Material 3 artifact preview dialog (parity with iOS `RemoteArtifactPreviewSheet`).
 */
@Composable
fun RemoteArtifactPreviewDialog(
    uri: String,
    explicitTitle: String? = null,
    initialResolved: ResolvedEmbedResource? = null,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val title = remember(uri, explicitTitle) {
        AntigravityMarkdownParser.humanReadableEmbedTitle(uri, explicitTitle)
    }
    val kind = remember(uri) { MarkdownEmbedKind.detect(uri) }
    val isFullHeightTextFile = remember(uri) {
        ResolvedEmbedResource.fileCategory(uri) == EmbedFileCategory.TEXT
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dialog-remote-artifact-preview"),
            color = colors.canvasObsidian,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(tr("Done", "完成"), color = colors.accentPeriwinkle)
                    }
                }
                HorizontalDivider(color = colors.subtleDivider)
                if (isFullHeightTextFile) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(14.dp),
                    ) {
                        MarkdownAgentEmbedCard(
                            src = uri,
                            explicitTitle = explicitTitle,
                            kind = kind,
                            isStreamingIncomplete = false,
                            allowFullScreenButton = false,
                            expandedHeightMode = true,
                            initialResolved = initialResolved,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    ) {
                        MarkdownAgentEmbedCard(
                            src = uri,
                            explicitTitle = explicitTitle,
                            kind = kind,
                            isStreamingIncomplete = false,
                            allowFullScreenButton = false,
                            expandedHeightMode = true,
                            initialResolved = initialResolved,
                        )
                    }
                }
            }
        }
    }
}
