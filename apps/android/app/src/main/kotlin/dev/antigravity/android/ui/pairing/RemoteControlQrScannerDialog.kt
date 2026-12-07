package dev.antigravity.android.ui.pairing

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.RemoteHostInstance
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Native CameraX + ML Kit QR scanner dialog with continuous autofocus, tap-to-focus/expose,
 * pinch-to-zoom, 1x/2x zoom toggle, flashlight toggle, gallery QR decoding, clipboard paste,
 * and manual link fallback — maintaining 1:1 UX parity with iOS `RemoteControlQRScannerSheet`.
 */
@Composable
fun RemoteControlQrScannerDialog(
    initialValue: String = "",
    onSubmitLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isChinese = LocalAppLanguage.current.isChinese

    var linkText by rememberSaveable { mutableStateOf(initialValue) }
    var scannerErrorMessage by remember { mutableStateOf<String?>(null) }

    val hasCameraFeature = remember(context) {
        runCatching {
            context.packageManager?.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) == true
        }.getOrDefault(false)
    }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            hasCameraFeature && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraUnavailableReason by remember { mutableStateOf<String?>(null) }
    var didRequestCameraPermission by remember { mutableStateOf(false) }

    var currentZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(2f) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var isTorchEnabled by remember { mutableStateOf(false) }
    var requestedZoomRatio by remember { mutableStateOf<Float?>(null) }
    var requestedZoomNonce by remember { mutableIntStateOf(0) }
    var requestedRefocusNonce by remember { mutableIntStateOf(0) }

    var lastRejectedValue by remember { mutableStateOf<String?>(null) }
    var lastRejectedAtMs by remember { mutableLongStateOf(0L) }
    var didEmitQr by remember { mutableStateOf(false) }

    fun handleDetectedQr(rawValue: String): Boolean {
        if (didEmitQr) return true
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return false
        val now = System.currentTimeMillis()
        if (lastRejectedValue == trimmed && now - lastRejectedAtMs < 1500L) {
            return false
        }
        return if (isRecognizedAntigravityQrPayload(trimmed)) {
            didEmitQr = true
            scannerErrorMessage = null
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onSubmitLink(trimmed)
            true
        } else {
            lastRejectedValue = trimmed
            lastRejectedAtMs = now
            val singleLine = trimmed.replace('\n', ' ')
            val preview = if (singleLine.length <= 44) singleLine else "${singleLine.take(41)}..."
            scannerErrorMessage = if (isChinese) {
                "无法识别二维码内容（\"$preview\"）。请对准 Antigravity 桌面端的远程控制二维码或粘贴链接。"
            } else {
                "Unrecognized QR content (\"$preview\"). Point at Antigravity Desktop's Remote Control QR or paste the link."
            }
            false
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionGranted = granted
        if (!granted) {
            cameraUnavailableReason = if (isChinese) {
                "未授予相机权限，请从相册选择二维码截图或粘贴链接。"
            } else {
                "Camera permission denied. Choose a QR screenshot from Photos or paste the link below."
            }
        } else {
            cameraUnavailableReason = null
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        decodeQrFromGalleryUri(
            context = context,
            uri = uri,
            onDecoded = { payloads ->
                val matching = payloads.firstOrNull(::isRecognizedAntigravityQrPayload)
                val target = matching ?: payloads.firstOrNull()
                if (target != null) {
                    handleDetectedQr(target)
                } else {
                    scannerErrorMessage = if (isChinese) {
                        "所选图片中未检测到二维码。"
                    } else {
                        "No QR code found in the selected image."
                    }
                }
            },
            onError = {
                scannerErrorMessage = if (isChinese) {
                    "无法读取所选图片中的二维码。"
                } else {
                    "Could not decode QR code from the selected image."
                }
            },
        )
    }

    LaunchedEffect(hasCameraFeature, cameraPermissionGranted) {
        if (hasCameraFeature && !cameraPermissionGranted && !didRequestCameraPermission) {
            didRequestCameraPermission = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val isCameraActive = hasCameraFeature && cameraPermissionGranted && cameraUnavailableReason == null

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (colors.isDark) 0.62f else 0.34f))
                .clickable(onClick = onDismiss),
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .pointerInput(Unit) { detectTapGestures {} }
                .testTag("dialog-remote-control-link"),
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceSheet,
            border = BorderStroke(1.dp, colors.cardBorder),
            shadowElevation = if (colors.isDark) 16.dp else 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Drag indicator handle
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.sheetHandle),
                )

                // Header Row: Circular Close · Concise Title · Capsule Paste
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr("Cancel", "取消"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Text(
                        text = tr("Scan QR Code", "扫描二维码"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.inkReading,
                    )

                    Surface(
                        onClick = {
                            val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val pasted = mgr?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (pasted.isNotEmpty()) {
                                linkText = pasted
                                handleDetectedQr(pasted)
                            } else {
                                scannerErrorMessage = if (isChinese) "剪贴板为空。" else "Clipboard is empty."
                            }
                        },
                        shape = CircleShape,
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("btn-paste-remote-link"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = tr("Paste", "粘贴"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.accentPeriwinkle,
                            )
                        }
                    }
                }

                // Viewfinder Card (Live CameraX with Autofocus OR Clean Fallback)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isCameraActive) 340.dp else 190.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(colors.canvasObsidian)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(24.dp))
                        .testTag("qr-camera-viewfinder"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCameraActive) {
                        CameraXQrPreviewView(
                            isTorchEnabled = isTorchEnabled,
                            requestedZoomRatio = requestedZoomRatio,
                            requestedZoomNonce = requestedZoomNonce,
                            requestedRefocusNonce = requestedRefocusNonce,
                            onQrDetected = { raw -> handleDetectedQr(raw) },
                            onCameraUnavailable = { reason ->
                                cameraUnavailableReason = reason
                                isTorchEnabled = false
                                hasFlashUnit = false
                            },
                            onCapabilitiesChanged = { zoom, maxZoom, flashAvailable ->
                                currentZoomRatio = zoom
                                maxZoomRatio = maxZoom
                                hasFlashUnit = flashAvailable
                            },
                            modifier = Modifier.fillMaxSize(),
                        )

                        // Modern 4-Corner Periwinkle Viewfinder Brackets
                        val reticleColor = colors.accentPeriwinkle.copy(alpha = 0.92f)
                        Canvas(modifier = Modifier.size(200.dp)) {
                            val len = 28.dp.toPx()
                            val r = 16.dp.toPx()
                            val w = size.width
                            val h = size.height
                            val stroke = Stroke(
                                width = 3.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            )
                            val cornersPath = Path().apply {
                                // Top-left
                                moveTo(0f, len)
                                lineTo(0f, r)
                                arcTo(Rect(0f, 0f, r * 2f, r * 2f), 180f, 90f, false)
                                lineTo(len, 0f)
                                // Top-right
                                moveTo(w - len, 0f)
                                lineTo(w - r, 0f)
                                arcTo(Rect(w - r * 2f, 0f, w, r * 2f), 270f, 90f, false)
                                lineTo(w, len)
                                // Bottom-right
                                moveTo(w, h - len)
                                lineTo(w, h - r)
                                arcTo(Rect(w - r * 2f, h - r * 2f, w, h), 0f, 90f, false)
                                lineTo(w - len, h)
                                // Bottom-left
                                moveTo(len, h)
                                lineTo(r, h)
                                arcTo(Rect(0f, h - r * 2f, r * 2f, h), 90f, 90f, false)
                                lineTo(0f, h - len)
                            }
                            drawPath(path = cornersPath, color = reticleColor, style = stroke)
                        }

                        // Floating Bottom Controls: Zoom · AF Refocus · Torch
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (maxZoomRatio > 1.15f) {
                                Surface(
                                    onClick = {
                                        requestedZoomRatio = nextQuickZoomRatio(currentZoomRatio, maxZoomRatio)
                                        requestedZoomNonce += 1
                                    },
                                    shape = RoundedCornerShape(100.dp),
                                    color = Color.Black.copy(alpha = 0.58f),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier.testTag("btn-qr-zoom-toggle"),
                                ) {
                                    Text(
                                        text = formatQrZoomLabel(currentZoomRatio),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.5.sp,
                                        ),
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    onClick = { requestedRefocusNonce += 1 },
                                    shape = RoundedCornerShape(100.dp),
                                    color = Color.Black.copy(alpha = 0.58f),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier.testTag("btn-qr-refocus"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CenterFocusStrong,
                                            contentDescription = tr("Refocus camera", "重新对焦"),
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = tr("AF", "对焦"),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.sp,
                                            ),
                                            color = Color.White,
                                        )
                                    }
                                }

                                if (hasFlashUnit) {
                                    Surface(
                                        onClick = { isTorchEnabled = !isTorchEnabled },
                                        shape = CircleShape,
                                        color = if (isTorchEnabled) colors.accentPeriwinkle else Color.Black.copy(alpha = 0.58f),
                                        border = if (isTorchEnabled) null else BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
                                        modifier = Modifier
                                            .size(34.dp)
                                            .testTag("btn-qr-torch-toggle"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isTorchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                                                contentDescription = tr("Toggle flashlight", "开关手电筒"),
                                                tint = if (isTorchEnabled) colors.inkOnPrimaryCta else Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = tr("Camera Preview Unavailable", "相机预览不可用"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                            Text(
                                text = cameraUnavailableReason ?: tr(
                                    "Grant camera access to scan directly, pick a QR screenshot from Photos, or paste the link below.",
                                    "授予相机权限即可直接扫码，或从相册选择二维码截图、在下方粘贴链接。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                            if (hasCameraFeature && !cameraPermissionGranted) {
                                TextButton(
                                    onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                    modifier = Modifier.testTag("btn-enable-qr-camera"),
                                ) {
                                    Text(tr("Enable Camera", "启用相机"), color = colors.accentPeriwinkle)
                                }
                            }
                        }
                    }
                }

                Text(
                    text = tr(
                        "Antigravity → Remote Control",
                        "电脑端 Antigravity → 远程控制",
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )

                val displayError = scannerErrorMessage
                if (!displayError.isNullOrBlank()) {
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.statusWaiting,
                        textAlign = TextAlign.Center,
                    )
                }

                // Pure Capsule CTA: Choose from Photos
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("btn-qr-pick-photo"),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.surfaceCard,
                        contentColor = colors.inkReading,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("Choose from Photos", "从相册选择"),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                // Fallback Link Input (only when camera isn't live; hidden when camera is active)
                if (!isCameraActive) {
                    OutlinedTextField(
                        value = linkText,
                        onValueChange = { linkText = it },
                        label = { Text(tr("Remote Control URL or Pairing URI", "远程控制 URL 或配对链接")) },
                        placeholder = { Text("https://antigravity.google.com/r/...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-remote-control-link"),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            color = colors.inkReading,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceInput,
                            unfocusedContainerColor = colors.surfaceInput,
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                        ),
                    )

                    Button(
                        onClick = { onSubmitLink(linkText.trim()) },
                        enabled = linkText.trim().isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn-submit-remote-link"),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPeriwinkle,
                            contentColor = colors.inkOnPrimaryCta,
                        ),
                    ) {
                        Text(
                            text = tr("Connect", "连接"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraXQrPreviewView(
    isTorchEnabled: Boolean,
    requestedZoomRatio: Float?,
    requestedZoomNonce: Int,
    requestedRefocusNonce: Int,
    onQrDetected: (String) -> Boolean,
    onCameraUnavailable: (String) -> Unit,
    onCapabilitiesChanged: (currentZoom: Float, maxZoom: Float, hasFlashUnit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var currentZoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(2f) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var focusRingCenter by remember { mutableStateOf<Offset?>(null) }
    var focusRingPulseNonce by remember { mutableIntStateOf(0) }
    val userManuallyAdjustedZoom = remember { AtomicBoolean(false) }

    val latestOnQrDetected by rememberUpdatedState(onQrDetected)
    val latestOnCameraUnavailable by rememberUpdatedState(onCameraUnavailable)
    val latestOnCapabilitiesChanged by rememberUpdatedState(onCapabilitiesChanged)

    fun triggerFocusAndExposure(x: Float, y: Float, showRing: Boolean) {
        val camera = boundCamera ?: return
        if (previewView.width <= 0 || previewView.height <= 0) return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        )
            .setAutoCancelDuration(1500, TimeUnit.MILLISECONDS)
            .build()
        runCatching { camera.cameraControl.startFocusAndMetering(action) }
        if (showRing) {
            focusRingCenter = Offset(x, y)
            focusRingPulseNonce += 1
        }
    }

    fun applyZoom(targetZoom: Float, isUserInitiated: Boolean = true) {
        val camera = boundCamera ?: return
        if (isUserInitiated) {
            userManuallyAdjustedZoom.set(true)
        }
        val clamped = targetZoom.coerceIn(minZoomRatio, maxZoomRatio)
        currentZoomRatio = clamped
        runCatching { camera.cameraControl.setZoomRatio(clamped) }
        latestOnCapabilitiesChanged(clamped, maxZoomRatio, camera.cameraInfo.hasFlashUnit())
    }

    // Bind CameraX Preview + 1920x1080 ImageAnalysis + ML Kit QR Scanner with Auto-Zoom
    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val isDisposed = AtomicBoolean(false)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val zoomSuggestionOptions = ZoomSuggestionOptions.Builder { suggestedRatio ->
            if (isDisposed.get() || userManuallyAdjustedZoom.get()) {
                false
            } else {
                val target = computeSuggestedQrZoomRatio(
                    suggestedZoom = suggestedRatio,
                    currentZoom = currentZoomRatio,
                    minZoom = minZoomRatio,
                    maxZoom = maxZoomRatio,
                )
                if (target != null) {
                    mainExecutor.execute {
                        if (!isDisposed.get() && !userManuallyAdjustedZoom.get()) {
                            applyZoom(target, isUserInitiated = false)
                        }
                    }
                    true
                } else {
                    false
                }
            }
        }
            .setMaxSupportedZoomRatio(2.5f)
            .build()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .setZoomSuggestionOptions(zoomSuggestionOptions)
                .build(),
        )
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null

        cameraProviderFuture.addListener(
            {
                if (isDisposed.get()) return@addListener
                runCatching {
                    val provider = cameraProviderFuture.get()
                    boundProvider = provider
                    if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        latestOnCameraUnavailable("No back camera available on this device.")
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1920, 1080),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(executor) { imageProxy ->
                        if (isDisposed.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees,
                        )
                        scanner.process(inputImage)
                            .addOnSuccessListener(mainExecutor) { barcodes ->
                                if (isDisposed.get()) return@addOnSuccessListener
                                for (barcode in barcodes) {
                                    val raw = barcode.rawValue?.trim().orEmpty()
                                    if (raw.isNotEmpty() && latestOnQrDetected(raw)) {
                                        break
                                    }
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }

                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    boundCamera = camera

                    val zoomState = camera.cameraInfo.zoomState.value
                    val hardwareMin = zoomState?.minZoomRatio ?: 1f
                    val hardwareMax = zoomState?.maxZoomRatio ?: 2f
                    minZoomRatio = maxOf(1f, hardwareMin)
                    maxZoomRatio = minOf(4f, maxOf(minZoomRatio, hardwareMax))
                    currentZoomRatio = (zoomState?.zoomRatio ?: 1f).coerceIn(minZoomRatio, maxZoomRatio)
                    runCatching { camera.cameraControl.setZoomRatio(currentZoomRatio) }
                    latestOnCapabilitiesChanged(
                        currentZoomRatio,
                        maxZoomRatio,
                        camera.cameraInfo.hasFlashUnit(),
                    )
                }.onFailure { err ->
                    latestOnCameraUnavailable(err.message ?: "Unable to start camera preview.")
                }
            },
            mainExecutor,
        )

        onDispose {
            isDisposed.set(true)
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            boundCamera = null
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    // Sync torch state
    LaunchedEffect(boundCamera, isTorchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (camera.cameraInfo.hasFlashUnit()) {
            runCatching { camera.cameraControl.enableTorch(isTorchEnabled) }
        }
    }

    // Apply programmatic zoom pill taps
    LaunchedEffect(requestedZoomNonce) {
        if (requestedZoomNonce > 0) {
            val target = requestedZoomRatio ?: return@LaunchedEffect
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            applyZoom(target, isUserInitiated = true)
        }
    }

    // Apply programmatic AF button taps
    LaunchedEffect(requestedRefocusNonce) {
        if (requestedRefocusNonce > 0 && viewSize.width > 0 && viewSize.height > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            triggerFocusAndExposure(
                x = viewSize.width / 2f,
                y = viewSize.height / 2f,
                showRing = true,
            )
        }
    }

    // Focus ring scale + fade animation
    val ringScale = remember { Animatable(1.35f) }
    val ringAlpha = remember { Animatable(0f) }
    LaunchedEffect(focusRingPulseNonce) {
        if (focusRingPulseNonce > 0 && focusRingCenter != null) {
            ringScale.snapTo(1.35f)
            ringAlpha.snapTo(1f)
            ringScale.animateTo(1f, animationSpec = tween(durationMillis = 220))
            delay(650L)
            ringAlpha.animateTo(0f, animationSpec = tween(durationMillis = 320))
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { viewSize = it }
            .pointerInput(boundCamera) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                applyZoom(currentZoomRatio * zoomChange)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(boundCamera) {
                detectTapGestures { offset ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    triggerFocusAndExposure(offset.x, offset.y, showRing = true)
                }
            },
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        val center = focusRingCenter
        if (center != null && ringAlpha.value > 0.01f) {
            val ringSizePx = with(density) { 64.dp.toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (center.x - ringSizePx / 2f).roundToInt(),
                            y = (center.y - ringSizePx / 2f).roundToInt(),
                        )
                    }
                    .size(64.dp)
                    .graphicsLayer {
                        scaleX = ringScale.value
                        scaleY = ringScale.value
                        alpha = ringAlpha.value
                    }
                    .border(
                        width = 2.dp,
                        color = colors.accentPeriwinkle,
                        shape = RoundedCornerShape(14.dp),
                    ),
            )
        }
    }
}

private fun decodeQrFromGalleryUri(
    context: Context,
    uri: Uri,
    onDecoded: (List<String>) -> Unit,
    onError: () -> Unit,
) {
    val inputImage = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
    if (inputImage == null) {
        onError()
        return
    }
    val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build(),
    )
    scanner.process(inputImage)
        .addOnSuccessListener { barcodes ->
            val payloads = barcodes.mapNotNull { it.rawValue?.trim() }.filter { it.isNotEmpty() }
            onDecoded(payloads)
        }
        .addOnFailureListener {
            onError()
        }
        .addOnCompleteListener {
            runCatching { scanner.close() }
        }
}

internal fun isRecognizedAntigravityQrPayload(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return false
    return RemoteHostInstance.parseRemoteControlTarget(trimmed) != null ||
        RemoteHostInstance.isDirectLanPairingUri(trimmed)
}

internal fun computeSuggestedQrZoomRatio(
    suggestedZoom: Float,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
): Float? {
    val upperBound = minOf(2.5f, maxOf(minZoom, maxZoom))
    val clamped = suggestedZoom.coerceIn(minZoom, upperBound)
    return if (clamped - currentZoom >= 0.12f) clamped else null
}

internal fun nextQuickZoomRatio(currentZoom: Float, maxZoom: Float): Float {
    val safeMax = maxOf(1f, maxZoom)
    return if (currentZoom < 1.75f) minOf(2f, safeMax) else 1f
}

internal fun formatQrZoomLabel(zoom: Float): String {
    val rounded = (zoom * 10f).roundToInt() / 10f
    val nearestInt = rounded.roundToInt()
    return if (abs(rounded - nearestInt.toFloat()) < 0.05f) {
        "${nearestInt}x"
    } else {
        String.format(Locale.US, "%.1fx", rounded)
    }
}
