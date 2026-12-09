package dev.antigravity.android.ui.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.AntigravityBrandIconBadge
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLocalizationFormatter
import kotlin.math.roundToInt

/**
 * Minimalist Material 3 Welcome & Onboarding Screen aligned 1:1 with iOS `AntigravityWelcomeView`:
 * - Clean centered hero with PocketIon icon, concise two-sentence introduction, and a single
 *   compact `Get Started` pill CTA.
 * - Floating bottom `Connect to Remote Host` rounded card (`Pair via QR Code` + subtle
 *   `Try Offline Demo`, zero manual host setup clutter).
 * - Bottom-left floating circular Settings button so theme & language can be configured before pairing.
 */
@Composable
fun WelcomeAndPairingScreen(
    onScanQr: () -> Unit = {},
    onCloudRelaySignIn: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onContinueDemo: () -> Unit = {},
    isConnecting: Boolean = false,
    statusText: String? = null,
    errorText: String? = null,
    isSessionExpired: Boolean = false,
    onCancelConnecting: () -> Unit = {},
    onRetryConnection: (() -> Unit)? = null,
    initialShowConnectSheet: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    var showConnectSheet by rememberSaveable(initialShowConnectSheet) { mutableStateOf(initialShowConnectSheet) }
    var isErrorExpanded by rememberSaveable { mutableStateOf(false) }
    var sheetDragOffsetPx by remember { mutableFloatStateOf(0f) }

    val resolvedExpired = isSessionExpired ||
        (statusText?.contains("Expired", ignoreCase = true) == true) ||
        (errorText?.contains("unauthorized", ignoreCase = true) == true) ||
        (errorText?.contains("expired", ignoreCase = true) == true)

    LaunchedEffect(isConnecting) {
        if (isConnecting && showConnectSheet) {
            showConnectSheet = false
            sheetDragOffsetPx = 0f
        }
    }

    BackHandler(enabled = showConnectSheet) {
        showConnectSheet = false
        sheetDragOffsetPx = 0f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .testTag("welcome-pairing-screen"),
    ) {
        // Centered Hero Stack (optical balance slightly above vertical midpoint)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(0.92f))

            // PocketIon App Icon Badge (SSOT from assets/brand/)
            AntigravityBrandIconBadge(
                iconResId = R.drawable.ic_brand_badge,
                size = 84.dp,
                cornerRadius = 22.dp,
                surfaceColor = colors.surfaceCard,
                borderColor = colors.accentPeriwinkle.copy(alpha = 0.24f),
                shadowElevation = if (colors.isDark) 10.dp else 12.dp,
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Sentence 1: Clear product identity
            Text(
                text = tr(
                    "Your Personal Dev Agent with Antigravity.",
                    "使用 Antigravity 成为你的个人开发助理。",
                ),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                ),
                color = colors.inkReading,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 304.dp),
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Sentence 2: Clear action guidance
            Text(
                text = tr(
                    "Connect to Antigravity on your Mac or PC to continue your sessions.",
                    "连接电脑端的 Antigravity，随时继续你的会话。",
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                ),
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 292.dp),
            )

            Spacer(modifier = Modifier.height(28.dp))

            // Action Area: Connecting / Expired Pill / Compact "Get Started" Capsule
            if (isConnecting) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.testTag("welcome-connecting-card"),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.2.dp,
                                color = colors.accentPeriwinkle,
                            )
                            Text(
                                text = statusText?.takeIf { it.isNotBlank() }
                                    ?.let { AppLocalizationFormatter.localizeConnectionStatus(it, lang) }
                                    ?: tr("Connecting to Antigravity...", "正在连接 Antigravity…"),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    TextButton(
                        onClick = onCancelConnecting,
                        modifier = Modifier.testTag("btn-welcome-cancel-connecting"),
                    ) {
                        Text(
                            text = tr("Cancel", "取消"),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.inkSecondary,
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (resolvedExpired) {
                        Surface(
                            onClick = {
                                sheetDragOffsetPx = 0f
                                showConnectSheet = true
                            },
                            shape = CircleShape,
                            color = colors.surfaceAmberTint,
                            border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.34f)),
                            modifier = Modifier.testTag("badge-welcome-session-expired"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.statusWaiting,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = tr("Session expired", "登录已过期"),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.statusWaiting,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else if (!errorText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceErrorCardTint,
                            border = BorderStroke(1.dp, colors.borderErrorCard),
                            modifier = Modifier
                                .widthIn(max = 312.dp)
                                .testTag("welcome-error-banner"),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { isErrorExpanded = !isErrorExpanded },
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = colors.statusError,
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(16.dp),
                                    )
                                    Text(
                                        text = errorText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = colors.statusError,
                                        maxLines = if (isErrorExpanded) Int.MAX_VALUE else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (isErrorExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = colors.statusError.copy(alpha = 0.72f),
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(16.dp),
                                    )
                                }

                                if (onRetryConnection != null) {
                                    Surface(
                                        onClick = {
                                            isErrorExpanded = false
                                            onRetryConnection()
                                        },
                                        shape = CircleShape,
                                        color = colors.surfaceCard,
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        modifier = Modifier.testTag("btn-welcome-retry-connection"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                tint = colors.inkReading,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = tr("Retry Connection", "重试连接"),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = colors.inkReading,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            sheetDragOffsetPx = 0f
                            showConnectSheet = true
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 34.dp, vertical = 14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPeriwinkle,
                            contentColor = colors.inkOnPrimaryCta,
                        ),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = if (colors.isDark) 4.dp else 6.dp,
                            pressedElevation = 2.dp,
                        ),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 176.dp, minHeight = 52.dp)
                            .testTag("btn-welcome-get-started"),
                    ) {
                        Text(
                            text = tr("Get Started", "开始使用"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1.18f))
        }

        // Bottom-Left Floating Circular Settings Button
        Surface(
            onClick = onOpenSettings,
            shape = CircleShape,
            color = colors.surfaceCard,
            border = BorderStroke(1.dp, colors.cardBorder),
            shadowElevation = if (colors.isDark) 6.dp else 4.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 20.dp, bottom = 16.dp)
                .size(48.dp)
                .testTag("btn-welcome-settings"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = tr("Settings", "设置"),
                    tint = colors.inkReading,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        // Dimmed Scrim Overlay
        AnimatedVisibility(
            visible = showConnectSheet,
            enter = fadeIn(animationSpec = tween(durationMillis = 220)),
            exit = fadeOut(animationSpec = tween(durationMillis = 180)),
        ) {
            val scrimAlpha = if (colors.isDark) 0.58f else 0.30f
            val scrimInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = {
                            showConnectSheet = false
                            sheetDragOffsetPx = 0f
                        },
                    )
                    .testTag("welcome-connect-scrim"),
            )
        }

        // Floating "Connect to Remote Host" Card Sheet
        AnimatedVisibility(
            visible = showConnectSheet,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = slideOutVertically(
                animationSpec = spring(
                    dampingRatio = 0.92f,
                    stiffness = Spring.StiffnessMedium,
                ),
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = tween(durationMillis = 150)),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = colors.surfaceSheet,
                border = BorderStroke(1.dp, colors.cardBorder),
                shadowElevation = if (colors.isDark) 16.dp else 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, sheetDragOffsetPx.coerceAtLeast(0f).roundToInt()) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                sheetDragOffsetPx = (sheetDragOffsetPx + dragAmount).coerceAtLeast(0f)
                            },
                            onDragEnd = {
                                if (sheetDragOffsetPx > 140f) {
                                    showConnectSheet = false
                                }
                                sheetDragOffsetPx = 0f
                            },
                            onDragCancel = {
                                sheetDragOffsetPx = 0f
                            },
                        )
                    }
                    .testTag("sheet-connect-remote-host"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                        .padding(top = 14.dp, bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Subtle Material 3 drag handle
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.sheetHandle),
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = tr("Connect to Remote Host", "连接远程主机"),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                        ),
                        color = colors.inkReading,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (resolvedExpired) {
                            tr(
                                "Sign in with Google again, or scan a new QR code.",
                                "请重新登录 Google，或扫描新的配对二维码。",
                            )
                        } else {
                            tr(
                                "Open Antigravity → Remote Control on your computer and scan its QR code.",
                                "在电脑上打开 Antigravity → 远程控制，扫描配对二维码。",
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        ),
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    if (resolvedExpired) {
                        Button(
                            onClick = {
                                showConnectSheet = false
                                sheetDragOffsetPx = 0f
                                onCloudRelaySignIn()
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.inkOnPrimaryCta,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .testTag("btn-welcome-google-signin"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("Sign in with Google", "使用 Google 登录"),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = {
                                showConnectSheet = false
                                sheetDragOffsetPx = 0f
                                onScanQr()
                            },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.surfaceCard,
                                contentColor = colors.inkReading,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 50.dp)
                                .testTag("btn-welcome-scan-qr"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("Pair via QR Code", "扫描二维码配对"),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                showConnectSheet = false
                                sheetDragOffsetPx = 0f
                                onScanQr()
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPeriwinkle,
                                contentColor = colors.inkOnPrimaryCta,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .testTag("btn-welcome-scan-qr"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("Pair via QR Code", "扫描二维码配对"),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    TextButton(
                        onClick = {
                            showConnectSheet = false
                            sheetDragOffsetPx = 0f
                            onContinueDemo()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("btn-welcome-demo"),
                    ) {
                        Text(
                            text = tr("Try Offline Demo", "体验离线演示模式"),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}
