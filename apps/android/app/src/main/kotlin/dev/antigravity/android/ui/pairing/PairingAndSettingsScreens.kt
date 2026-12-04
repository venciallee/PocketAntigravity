package dev.antigravity.android.ui.pairing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.AntigravitySurfaceCard
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLocalizationFormatter

/**
 * Material 3 Onboarding & Pairing Screen supporting Remote Control QR/link pairing,
 * Google Cloud Relay WebView sign-in, Direct LAN / Tailscale manual pairing,
 * live connecting progress with Cancel, clear auth/network error diagnostics,
 * and offline ESDD demo exploration.
 */
@Composable
fun WelcomeAndPairingScreen(
    onScanQr: () -> Unit = {},
    onCloudRelaySignIn: () -> Unit = {},
    onConnectDirectLan: (endpointUrl: String, csrfToken: String) -> Unit = { _, _ -> },
    onContinueDemo: () -> Unit = {},
    isConnecting: Boolean = false,
    statusText: String? = null,
    errorText: String? = null,
    onCancelConnecting: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    var directLanExpanded by rememberSaveable { mutableStateOf(false) }
    var endpointUrl by rememberSaveable { mutableStateOf("https://192.168.1.42:42100") }
    var csrfToken by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .testTag("welcome-pairing-screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        // Brand Identity Badge (Original Pocket AGY Icon)
        Surface(
            modifier = Modifier.size(80.dp),
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceCard,
            border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.35f)),
            tonalElevation = 2.dp,
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_brand_badge),
                contentDescription = "Pocket AGY",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp)),
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Pocket AGY",
                style = MaterialTheme.typography.displaySmall,
                color = colors.inkReading,
            )
            Text(
                text = tr("Companion for Antigravity", "Antigravity 移动伴侣客户端"),
                style = MaterialTheme.typography.labelLarge,
                color = colors.accentPeriwinkle,
            )
            Text(
                text = tr(
                    "Scan the Remote Control QR code in Antigravity Desktop or sign in with Google Cloud Relay to steer your agents over Wi-Fi or 5G.",
                    "扫描 Antigravity Desktop 中的远程控制二维码，或通过 Google 云中继登录，随时随地用 Wi-Fi / 5G 指挥你的代理。",
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                ),
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (isConnecting) {
            AntigravitySurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome-connecting-card"),
                borderColor = colors.accentPeriwinkle.copy(alpha = 0.45f),
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.accentPeriwinkle,
                    )
                    Text(
                        text = statusText?.takeIf { it.isNotBlank() }
                            ?.let { AppLocalizationFormatter.localizeConnectionStatus(it, lang) }
                            ?: tr("Connecting to Antigravity host...", "正在连接 Antigravity 主机…"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkReading,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onCancelConnecting,
                        modifier = Modifier.testTag("btn-welcome-cancel-connecting"),
                    ) {
                        Text(tr("Cancel", "取消"), color = colors.accentPeriwinkle)
                    }
                }
            }
        } else if (!errorText.isNullOrBlank()) {
            AntigravitySurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome-error-banner"),
                containerColor = colors.surfaceAmberTint,
                borderColor = colors.statusWaiting.copy(alpha = 0.45f),
                contentPadding = PaddingValues(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.statusWaiting,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkReading,
                        )
                        if (errorText.contains("401") ||
                            errorText.contains("403") ||
                            errorText.contains("404") ||
                            errorText.contains("504") ||
                            errorText.contains("timed out", ignoreCase = true) ||
                            errorText.contains("cookie", ignoreCase = true) ||
                            errorText.contains("sign", ignoreCase = true) ||
                            errorText.contains("auth", ignoreCase = true)
                        ) {
                            TextButton(
                                onClick = onCloudRelaySignIn,
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                            ) {
                                Text(tr("Sign in with Google again", "重新使用 Google 登录"), color = colors.statusWaiting)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Primary CTA: Scan Remote Control QR
        Button(
            onClick = onScanQr,
            enabled = !isConnecting,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 54.dp)
                .testTag("btn-welcome-scan-qr"),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentPeriwinkle,
                contentColor = colors.inkOnPrimaryCta,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.QrCodeScanner,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = tr("Scan Remote Control QR", "扫描远程控制二维码"),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }

        // Secondary CTA: Google Cloud Relay WebView Sign-In
        FilledTonalButton(
            onClick = onCloudRelaySignIn,
            enabled = !isConnecting,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .testTag("btn-welcome-cloud-relay"),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.surfaceElevated,
                contentColor = colors.inkReading,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.Cloud,
                contentDescription = null,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = tr("Sign in with Google Cloud Relay", "使用 Google 云中继登录"),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            )
        }

        // Collapsible Direct LAN / Tailscale Entry Card
        AntigravitySurfaceCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(0.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable { directLanExpanded = !directLanExpanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("btn-welcome-direct-lan"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Router,
                    contentDescription = null,
                    tint = colors.inkLabel,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("Direct LAN / Tailscale", "局域网 / Tailscale 直连"),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkReading,
                    )
                    Text(
                        text = tr("Manual endpoint URL & CSRF token", "手动填写端点地址与 CSRF 令牌"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                    )
                }
                Icon(
                    imageVector = if (directLanExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (directLanExpanded) {
                HorizontalDivider(color = colors.subtleDivider)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = endpointUrl,
                        onValueChange = { endpointUrl = it },
                        label = { Text(tr("Host Endpoint URL", "主机端点 URL")) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-direct-lan-url"),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            color = colors.inkReading,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceInput,
                            unfocusedContainerColor = colors.surfaceInput,
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                        ),
                    )
                    OutlinedTextField(
                        value = csrfToken,
                        onValueChange = { csrfToken = it },
                        label = { Text(tr("CSRF Token (x-codeium-csrf-token)", "CSRF 令牌（x-codeium-csrf-token）")) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-direct-lan-csrf"),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            color = colors.inkReading,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceInput,
                            unfocusedContainerColor = colors.surfaceInput,
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                        ),
                    )
                    Button(
                        onClick = { onConnectDirectLan(endpointUrl.trim(), csrfToken.trim()) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-submit-direct-lan"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPeriwinkle,
                            contentColor = colors.inkOnPrimaryCta,
                        ),
                    ) {
                        Text(
                            text = tr("Connect Host", "连接主机"),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        // Prominent Offline Interactive Demo Mode Entry (no paired PC required)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onContinueDemo,
                enabled = !isConnecting,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 50.dp)
                    .testTag("btn-welcome-demo"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.surfaceCard.copy(alpha = 0.65f),
                    contentColor = colors.accentPeriwinkle,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = tr("Try Offline Demo", "离线体验演示模式"),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
            Text(
                text = tr(
                    "Explore sample agents, plans & diffs without a paired PC",
                    "无需连接电脑，本地离线体验示例代理、计划审阅与代码 Diff",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                textAlign = TextAlign.Center,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = tr(
                    "Open Antigravity on Mac / PC → Remote Control",
                    "在 Mac / PC 打开 Antigravity → 远程控制",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
            )
            Text(
                text = tr(
                    "Independent third-party companion · Not affiliated with Google LLC",
                    "独立第三方伴侣客户端 · 与 Google LLC 无隶属关系",
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.SansSerif),
                color = colors.inkMuted.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
        }
    }
}
