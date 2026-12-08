package dev.antigravity.android.ui.pairing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.BuildConfig
import dev.antigravity.android.R
import dev.antigravity.android.core.ui.components.AntigravityBrandIconBadge
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PRIVACY_POLICY_URL: String =
    "https://github.com/venciallee/PocketIon/blob/main/PRIVACY.md"

/**
 * Flattened Material 3 Mobile Settings screen (`UE15_SETTINGS`) aligned with
 * `docs/ue/android/and-settings.png` and `docs/ue/android/and-settings-more.png`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndCustomizationsScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenPairing: () -> Unit,
    onScanNewQr: () -> Unit = onOpenPairing,
    onExitDemoMode: () -> Unit = onOpenPairing,
    onBack: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showMoreSubpage by rememberSaveable { mutableStateOf(false) }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    var selectedHostId by rememberSaveable(connectionState.activeHost?.instanceId) {
        mutableStateOf(connectionState.activeHost?.instanceId ?: "macbook-pro-local")
    }
    var didRefreshHosts by remember { mutableStateOf(false) }
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }
    var didCopyDiagnostics by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    val appearance = settingsState.appearance
    val activeHost = connectionState.activeHost
    val isDemoMode = connectionState.isDemoMode
    val isNoInternet = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        !connectionState.isDeviceNetworkReachable
    val isConnectingHero = !coordinator.isVerificationMode &&
        connectionState.isDeviceNetworkReachable &&
        (connectionState.isConnecting || connectionState.lifecyclePhase is ConnectionLifecyclePhase.Connecting)
    val isOnlineConnected = (coordinator.isVerificationMode && !isDemoMode) ||
        (!isDemoMode && connectionState.isDeviceNetworkReachable && connectionState.isConnected && (activeHost?.isOnline == true))
    val isCloudOnlyOnline = !coordinator.isVerificationMode &&
        !isOnlineConnected &&
        connectionState.isCloudOnlyOnline
    val isGoogleAuthExpired = !coordinator.isVerificationMode &&
        !isConnectingHero &&
        activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
        (connectionState.requiresCloudSignIn ||
            connectionState.statusText.contains("Expired", ignoreCase = true) ||
            connectionState.errorText?.contains("unauthorized", ignoreCase = true) == true)

    LaunchedEffect(connectionState.hasPairedBackend, activeHost?.channel) {
        if (!coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            !connectionState.isConnecting &&
            activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        ) {
            try {
                coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live host liveness check on Settings entry.
            }
        }
    }

    val displayHosts = remember(
        connectionState.knownHosts,
        connectionState.availableRelayInstances,
        connectionState.isDeviceNetworkReachable,
        coordinator.isVerificationMode,
    ) {
        if (coordinator.isVerificationMode) {
            connectionState.knownHosts.filterNot { host ->
                host.instanceId == "cloud-vm-us-central1"
            }
        } else if (connectionState.availableRelayInstances.isNotEmpty()) {
            val fromRelay = connectionState.availableRelayInstances.map { inst ->
                val existing = connectionState.knownHosts.firstOrNull { it.instanceId == inst.uuid }
                RemoteHostInstance(
                    instanceId = inst.uuid,
                    hostname = inst.name,
                    version = inst.version.ifBlank { existing?.version.orEmpty() },
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = existing?.endpointUrl ?: "https://antigravity.google.com/r/${inst.uuid}",
                    isOnline = connectionState.isDeviceNetworkReachable && inst.status.isReachable,
                    latencyMs = existing?.latencyMs ?: 0,
                )
            }
            val relayIds = fromRelay.map { it.instanceId }.toSet()
            val remainingKnown = connectionState.knownHosts
                .filterNot {
                    it.instanceId == "unpaired" ||
                        it.instanceId == "antigravity-cloud" ||
                        it.hostname.equals("cloud", ignoreCase = true) ||
                        it.instanceId in relayIds
                }
                .map { host ->
                    host.copy(isOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname))
                }
            fromRelay + remainingKnown
        } else {
            connectionState.knownHosts
                .filterNot {
                    it.instanceId == "unpaired" ||
                        it.instanceId == "antigravity-cloud" ||
                        it.hostname.equals("cloud", ignoreCase = true)
                }
                .map { host ->
                    host.copy(isOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname))
                }
        }
    }

    BackHandler(enabled = showMoreSubpage) {
        showMoreSubpage = false
    }

    if (showMoreSubpage) {
        SettingsMoreSubpage(
            coordinator = coordinator,
            appearance = appearance,
            settingsState = settingsState,
            connectionState = connectionState,
            isDemoMode = isDemoMode,
            showDisconnectAction = connectionState.hasPairedBackend || isDemoMode || coordinator.isVerificationMode,
            onBack = { showMoreSubpage = false },
            onRequestNotificationPermission = onRequestNotificationPermission,
            onDisconnect = {
                if (isDemoMode) {
                    onExitDemoMode()
                } else {
                    scope.launch {
                        runCatching { coordinator.disconnectAndClearCredentials() }
                        onOpenPairing()
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("settings-customizations-screen"),
        containerColor = colors.canvasObsidian,
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = tr("Settings", "设置"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-settings-back"),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.canvasObsidian,
                    scrolledContainerColor = colors.surfaceObsidian,
                    navigationIconContentColor = colors.inkReading,
                    titleContentColor = colors.inkReading,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 32.dp),
        ) {

        // 1. Connected Host Hero Card
        val isUnpaired = !coordinator.isVerificationMode &&
            !connectionState.hasPairedBackend &&
            !isDemoMode &&
            !isConnectingHero
        val heroTint = when {
            isDemoMode -> colors.accentPeriwinkle
            isUnpaired -> colors.accentPeriwinkle
            isOnlineConnected -> colors.statusDone
            isCloudOnlyOnline -> colors.accentPeriwinkle
            isConnectingHero -> colors.accentPeriwinkle
            isGoogleAuthExpired -> colors.statusWaiting
            else -> colors.statusError
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card-host-capability-profile"),
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceCard,
            border = BorderStroke(
                1.dp,
                if (isOnlineConnected || isUnpaired) colors.cardBorder else heroTint.copy(alpha = 0.45f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(heroTint.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isConnectingHero) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                imageVector = when {
                                    isDemoMode -> Icons.Rounded.PlayArrow
                                    isUnpaired -> Icons.Rounded.QrCodeScanner
                                    isOnlineConnected -> Icons.Rounded.LaptopMac
                                    isCloudOnlyOnline -> Icons.Rounded.CloudDone
                                    isGoogleAuthExpired -> Icons.Rounded.Warning
                                    else -> Icons.Rounded.WifiOff
                                },
                                contentDescription = null,
                                tint = heroTint,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val hostDisplayName = activeHost?.hostname?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面设备")
                        val heroTitle = when {
                            isDemoMode -> tr("Offline Demo Mode", "离线演示模式")
                            isOnlineConnected -> tr("Connected: $hostDisplayName", "已连接：$hostDisplayName")
                            isCloudOnlyOnline -> tr("Connected: Antigravity Cloud", "已连接：Antigravity Cloud")
                            isConnectingHero -> tr("Connecting: $hostDisplayName", "正在连接：$hostDisplayName")
                            isNoInternet -> tr("No Internet Connection", "无网络连接")
                            isGoogleAuthExpired -> tr("Google Sign-In Expired", "Google 登录已过期")
                            connectionState.hasPairedBackend -> tr("Host Offline: $hostDisplayName", "主机离线：$hostDisplayName")
                            else -> tr("Not Connected", "未连接")
                        }
                        Text(
                            text = heroTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val channelLabel = when (activeHost?.channel) {
                            RemoteConnectionChannel.DIRECT_HOST -> tr("Direct LAN", "局域网直连")
                            else -> tr("Cloud Relay", "云中继")
                        }
                        val latencyMs = connectionState.lastPingLatencyMs ?: activeHost?.latencyMs ?: 42
                        val sessionCount = if (coordinator.isVerificationMode) {
                            12
                        } else {
                            syncState.summaries.count { !coordinator.isUnsentLocalNewConversation(it.cascadeId) }
                        }
                        var countdownRemainingSec by remember(connectionState.nextReconnectAtEpochMs, isOnlineConnected) {
                            mutableStateOf(
                                connectionState.nextReconnectAtEpochMs?.let { nextAt ->
                                    ceil((nextAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                },
                            )
                        }
                        LaunchedEffect(
                            coordinator.isVerificationMode,
                            connectionState.nextReconnectAtEpochMs,
                            isOnlineConnected,
                        ) {
                            if (coordinator.isVerificationMode || isOnlineConnected) return@LaunchedEffect
                            val targetAt = connectionState.nextReconnectAtEpochMs ?: return@LaunchedEffect
                            var rem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                            countdownRemainingSec = rem
                            while (rem > 0) {
                                delay(1_000L)
                                val wallRem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                rem = minOf(rem - 1, wallRem).coerceAtLeast(0)
                                countdownRemainingSec = rem
                            }
                        }
                        val heroSubtitle = when {
                            isDemoMode -> tr(
                                "Sample workspace · Zero network activity",
                                "本地示例工作区 · 零网络请求",
                            )
                            isUnpaired -> tr(
                                "Open Antigravity on Mac/PC → Remote Control",
                                "在 Mac/PC 上打开 Antigravity → 远程控制",
                            )
                            isOnlineConnected -> if (syncState.isUsingShortPollingFallback) {
                                tr(
                                    "$channelLabel · ${latencyMs}ms · HTTP Polling Fallback",
                                    "$channelLabel · ${latencyMs}ms · HTTP 短链轮询兜底",
                                )
                            } else {
                                tr(
                                    "$channelLabel · ${latencyMs}ms · $sessionCount sessions",
                                    "$channelLabel · ${latencyMs}ms · $sessionCount 个会话",
                                )
                            }
                            isCloudOnlyOnline -> tr(
                                "Antigravity Cloud · Local hosts offline · $sessionCount sessions",
                                "Antigravity Cloud · 本地主机离线 · $sessionCount 个会话",
                            )
                            isConnectingHero -> connectionState.statusText.ifBlank {
                                tr("Checking host reachability...", "正在检查主机连通性...")
                            }
                            isNoInternet -> tr(
                                "Paused while offline · Auto-resumes when network returns",
                                "离线时已暂停 · 网络恢复后自动继续",
                            )
                            isGoogleAuthExpired -> tr(
                                "Sign in with Google again to restore sync",
                                "请重新登录 Google 以恢复同步",
                            )
                            else -> {
                                val isZh = (lang == AppLanguage.ZH_HANS)
                                val reason = ConnectionPowerPolicy.formatConciseOfflineReason(
                                    isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
                                    requiresCloudSignIn = connectionState.requiresCloudSignIn,
                                    errorText = connectionState.errorText,
                                    isChinese = isZh,
                                )
                                val remSec = if (!coordinator.isVerificationMode) {
                                    countdownRemainingSec
                                        ?: (connectionState.lifecyclePhase as? ConnectionLifecyclePhase.OfflineBackoff)?.let { phase ->
                                            ceil(phase.nextRetrySeconds).toInt()
                                        }
                                } else {
                                    null
                                }
                                if (remSec != null) {
                                    "$reason · ${ConnectionPowerPolicy.formatRetryCountdownLabel(remSec, isChinese = isZh)}"
                                } else {
                                    tr(
                                        "$reason · Tap Reconnect or scan QR",
                                        "$reason · 点击重连或重新扫码",
                                    )
                                }
                            }
                        }
                        Text(
                            text = heroSubtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = colors.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isDemoMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onExitDemoMode,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("btn-settings-exit-demo"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.accentPeriwinkle.copy(alpha = 0.18f),
                                contentColor = colors.accentPeriwinkle,
                            ),
                        ) {
                            Text(
                                text = tr("Exit Demo & Pair", "退出演示并配对"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FilledTonalButton(
                            onClick = onScanNewQr,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("btn-scan-new-qr"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.surfaceSelectionTint,
                                contentColor = colors.inkReading,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = null,
                                tint = colors.inkReading,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr("Scan QR", "扫描二维码"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                } else if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isOnlineConnected && !isConnectingHero && !isNoInternet) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        coordinator.reconnectNow()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Status reflected in connectionState.
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("btn-reconnect-host"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.accentPeriwinkle.copy(alpha = 0.18f),
                                contentColor = colors.accentPeriwinkle,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isCloudOnlyOnline) {
                                    tr("Reconnect Local", "重连本地主机")
                                } else {
                                    tr("Reconnect", "重新连接")
                                },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                        FilledTonalButton(
                            onClick = onScanNewQr,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("btn-scan-new-qr"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.surfaceSelectionTint,
                                contentColor = colors.inkReading,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = null,
                                tint = colors.inkReading,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tr("Scan New QR", "扫描新二维码"),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                } else {
                    FilledTonalButton(
                        onClick = onScanNewQr,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isUnpaired) 46.dp else 44.dp)
                            .testTag("btn-scan-new-qr"),
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isUnpaired) colors.accentPeriwinkle else colors.surfaceSelectionTint,
                            contentColor = if (isUnpaired) colors.inkOnPrimaryCta else colors.inkReading,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = if (isUnpaired) colors.inkOnPrimaryCta else colors.inkReading,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isUnpaired) {
                                tr("Pair via QR Code", "扫描二维码配对")
                            } else {
                                tr("Scan New QR", "扫描新二维码")
                            },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }

        if (connectionState.hasPairedBackend && !coordinator.isVerificationMode && !isDemoMode) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card-connection-diagnostics"),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.subtleDivider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                            .padding(vertical = 2.dp)
                            .testTag("btn-connection-diagnostics-toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MonitorHeart,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr("Connection Diagnostics", "连接诊断"),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                        if (syncState.isUsingShortPollingFallback) {
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = colors.statusWaiting.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = tr("HTTP Fallback", "HTTP 短链兜底"),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.statusWaiting,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Icon(
                            imageVector = if (diagnosticsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (diagnosticsExpanded) {
                        val report = remember(
                            connectionState.recentDiagnosticEvents,
                            connectionState.lifecyclePhase,
                            connectionState.statusText,
                            syncState.isStreamHealthy,
                            syncState.isUsingShortPollingFallback,
                        ) {
                            coordinator.connectionDiagnosticsReport()
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("connection-diagnostics-report"),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceElevated,
                        ) {
                            Text(
                                text = report.ifBlank { tr("No recent connection events.", "暂无近期连接事件。") },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(report))
                                    didCopyDiagnostics = true
                                    scope.launch {
                                        try {
                                            delay(1_500L)
                                            didCopyDiagnostics = false
                                        } catch (e: CancellationException) {
                                            throw e
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .height(34.dp)
                                    .testTag("btn-copy-connection-diagnostics"),
                                shape = RoundedCornerShape(100.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.accentPeriwinkle.copy(alpha = 0.14f),
                                    contentColor = colors.accentPeriwinkle,
                                ),
                            ) {
                                Icon(
                                    imageVector = if (didCopyDiagnostics) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (didCopyDiagnostics) tr("Copied", "已复制") else tr("Copy Report", "复制诊断报告"),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // 2. Available Hosts
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("Available hosts", "可用主机"),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.accentPeriwinkle,
            )
            val refreshLabel = when {
                connectionState.isRefreshingRelayHosts -> tr("Probing...", "探测中...")
                didRefreshHosts -> tr("Refreshed", "已刷新")
                else -> tr("Refresh", "刷新")
            }
            Text(
                text = refreshLabel,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.accentPeriwinkle,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !connectionState.isRefreshingRelayHosts) {
                        didRefreshHosts = true
                        scope.launch {
                            try {
                                coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
                                coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // ConnectionState reflects offline/error outcome cleanly.
                            }
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .testTag("btn-refresh-hosts"),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        displayHosts.forEach { host ->
            val isSelected = selectedHostId == host.instanceId
            val hostOnline = connectionState.isLocalHostOnline(host.instanceId, host.hostname)
            val onlineText = if (hostOnline) tr("Online", "在线") else tr("Offline", "离线")
            val versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, lang)
            val versionA11y = RemoteHostInstance.formatHostVersionAccessibilityLabel(host.version, lang)
            val rowInteractionSource = remember(host.instanceId) { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .antigravityTactilePress(rowInteractionSource, pressedScale = 0.98f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = rowInteractionSource,
                        indication = LocalIndication.current,
                    ) {
                        selectedHostId = host.instanceId
                        coordinator.selectHostScope(
                            AgentsHostFilterScope.LocalHost(id = host.instanceId, name = host.hostname),
                        )
                    }
                    .padding(vertical = 8.dp)
                    .testTag("settings-host-${host.instanceId}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) colors.accentPeriwinkle else colors.inkMuted,
                    modifier = Modifier.size(22.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = host.hostname,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = onlineText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = if (hostOnline) colors.statusDone else colors.statusError,
                            maxLines = 1,
                        )
                        if (versionBadge != null) {
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = colors.surfaceElevated,
                                border = BorderStroke(0.75.dp, colors.cardBorder),
                                modifier = Modifier
                                    .testTag("settings-host-version-${host.instanceId}")
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = versionA11y ?: versionBadge
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Sell,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = versionBadge,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // 3. Appearance
        Text(
            text = tr("Appearance", "外观"),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = colors.accentPeriwinkle,
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Material 3 Segmented Button (System | Dark | Light)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(100.dp))
                .border(1.dp, colors.cardBorder, RoundedCornerShape(100.dp)),
        ) {
            val modes = listOf(
                AppAppearanceMode.SYSTEM,
                AppAppearanceMode.DARK,
                AppAppearanceMode.LIGHT,
            )
            modes.forEachIndexed { index, mode ->
                val selected = appearance.appearanceMode == mode
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(colors.cardBorder),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (selected) colors.surfaceSelectionTint else Color.Transparent)
                        .clickable {
                            coordinator.settingsStore.updateAppearance { it.copy(appearanceMode = mode) }
                        }
                        .testTag("appearance-mode-${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.inkReading,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = mode.localizedTitle(lang),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkReading,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Dynamic Color Switch Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clickable {
                    coordinator.settingsStore.updateAppearance {
                        it.copy(useDynamicColor = !it.useDynamicColor)
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = tr("Dynamic color", "动态取色"),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                    color = colors.inkReading,
                )
                Text(
                    text = tr(
                        "Material You from wallpaper · status colors stay fixed",
                        "跟随壁纸自动适配 Material You · 状态色保持固定",
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = colors.inkSecondary,
                )
            }
            Switch(
                checked = appearance.useDynamicColor,
                onCheckedChange = { enabled ->
                    coordinator.settingsStore.updateAppearance {
                        it.copy(useDynamicColor = enabled)
                    }
                },
                modifier = Modifier.testTag("switch-dynamic-color"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.inkOnPrimaryCta,
                    checkedTrackColor = colors.accentPeriwinkle,
                    uncheckedThumbColor = colors.inkSecondary,
                    uncheckedTrackColor = colors.surfaceElevated,
                    uncheckedBorderColor = colors.inkMuted,
                ),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 4. Language Row
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { languageMenuExpanded = true }
                    .padding(vertical = 6.dp)
                    .testTag("row-settings-language"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = tr("Language", "语言"),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        color = colors.inkReading,
                    )
                    Text(
                        text = "English · 简体中文",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = appearance.language.displayTitle,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.accentPeriwinkle,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = tr("Select language", "选择语言"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            DropdownMenu(
                expanded = languageMenuExpanded,
                onDismissRequest = { languageMenuExpanded = false },
                containerColor = colors.surfacePopover,
            ) {
                AppLanguage.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.displayTitle,
                                color = if (appearance.language == option) colors.accentPeriwinkle else colors.inkReading,
                            )
                        },
                        onClick = {
                            coordinator.settingsStore.setAppLanguage(option)
                            languageMenuExpanded = false
                        },
                        modifier = Modifier.testTag("language-option-${option.name.lowercase()}"),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = colors.subtleDivider)
        Spacer(modifier = Modifier.height(6.dp))

        // 5. Permissions, notifications & about drill-down row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { showMoreSubpage = true }
                .padding(vertical = 8.dp)
                .testTag("row-settings-more"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = tr("Permissions, notifications & about", "权限、通知与关于"),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsMoreSubpage(
    coordinator: AntigravityCoreCoordinator,
    appearance: dev.antigravity.shared.model.AppAppearancePreferences,
    settingsState: dev.antigravity.shared.domain.SettingsState,
    connectionState: dev.antigravity.shared.domain.ConnectionState,
    isDemoMode: Boolean = false,
    showDisconnectAction: Boolean = true,
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit = {},
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val lang = LocalAppLanguage.current
    val uriHandler = LocalUriHandler.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()
    var isRemoteScope by rememberSaveable { mutableStateOf(false) }

    val isLivePaired = !coordinator.isVerificationMode && !isDemoMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected)
    val isDesktopOnlineForSync = !isLivePaired ||
        (connectionState.activeHost?.channel != RemoteConnectionChannel.CLOUD_RELAY && (connectionState.isConnected || connectionState.activeHost?.isOnline == true)) ||
        connectionState.hasAnyOnlineLocalHost ||
        (connectionState.isConnected && connectionState.activeHost?.isOnline == true)
    val activePermissionPreset = settingsState.permissionPresetFor(isRemote = isRemoteScope)
    val isSynced = if (isRemoteScope) settingsState.remotePermissionSyncedFromHost else settingsState.localPermissionSyncedFromHost
    val isUpdating = settingsState.isSyncingPermissions ||
        (if (isRemoteScope) settingsState.isUpdatingRemotePermission else settingsState.isUpdatingLocalPermission)
    val syncedHostName = settingsState.syncedPermissionHostName
        ?: connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() }
        ?: "Mac/PC"

    LaunchedEffect(isLivePaired, isDesktopOnlineForSync) {
        if (isLivePaired && isDesktopOnlineForSync) {
            try {
                coordinator.refreshPermissionSettings()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via settingsState.permissionSyncError
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("settings-more-subpage"),
        containerColor = colors.canvasObsidian,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = tr("Settings", "设置"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    AntigravityBackButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("btn-settings-more-back"),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.canvasObsidian,
                    scrolledContainerColor = colors.surfaceObsidian,
                    navigationIconContentColor = colors.inkReading,
                    titleContentColor = colors.inkReading,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 32.dp),
        ) {

        // Permissions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("Permissions", "权限"),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.accentPeriwinkle,
            )
            if (isUpdating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.accentPeriwinkle,
                )
            }
        }
        val permissionsSubtitle = when {
            !isLivePaired -> tr("Synced policy for local & remote agents", "本地与云端代理的同步权限策略")
            !isDesktopOnlineForSync -> tr("Paired Mac/PC offline · Connect to sync", "配对电脑离线 · 连接后可同步")
            isUpdating -> tr("Syncing with $syncedHostName…", "正在与 $syncedHostName 同步…")
            isSynced -> tr("Synced with $syncedHostName", "已与 $syncedHostName 同步")
            else -> tr("Default policy for commands & tools", "命令与工具的默认权限策略")
        }
        Text(
            text = permissionsSubtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = if (isLivePaired && !isDesktopOnlineForSync) colors.statusWaiting else colors.inkSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )

        // Scope toggle: This Computer vs Remote (1:1 with Antigravity Web Settings)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceElevated,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tabs = listOf(
                    Triple(false, tr("This Computer", "本机电脑"), "settings-permissions-scope-local"),
                    Triple(true, tr("Remote", "云端 Remote"), "settings-permissions-scope-remote"),
                )
                tabs.forEach { (remoteFlag, label, tag) ->
                    val tabSelected = isRemoteScope == remoteFlag
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { isRemoteScope = remoteFlag }
                            .testTag(tag),
                        shape = RoundedCornerShape(9.dp),
                        color = if (tabSelected) colors.surfaceCard else Color.Transparent,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (remoteFlag) Icons.Rounded.CloudDone else Icons.Rounded.LaptopMac,
                                contentDescription = null,
                                tint = if (tabSelected) colors.inkReading else colors.inkSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = if (tabSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (tabSelected) colors.inkReading else colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        val presets = AgentPermissionPreset.availablePresets(isRemote = isRemoteScope).map { preset ->
            preset to when (preset) {
                AgentPermissionPreset.REQUEST_REVIEW -> tr("Every command requires approval", "每条命令都需要审批")
                AgentPermissionPreset.DEFAULT_POLICY -> tr("Ask before sensitive operations", "敏感操作前先征求确认")
                AgentPermissionPreset.AUTO -> tr("Automatically decide if commands run", "自动判断是否直接执行命令")
                AgentPermissionPreset.TURBO -> tr("Run all commands without restrictions", "无限制自动执行所有命令")
                AgentPermissionPreset.INHERIT_GLOBAL -> tr("Follow global setting", "跟随全局设置")
            }
        }
        val presetTagPrefix = if (isRemoteScope) "permission-preset-remote-" else "permission-preset-"
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isLivePaired && !isDesktopOnlineForSync) 0.62f else 1f),
        ) {
            presets.forEach { (preset, desc) ->
                val selected = activePermissionPreset == preset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            scope.launch {
                                try {
                                    coordinator.updateGlobalPermissionPreset(
                                        preset = preset,
                                        isRemote = isRemoteScope,
                                    )
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Rolled back & surfaced in settingsState.permissionSyncError
                                }
                            }
                        }
                        .padding(vertical = 8.dp)
                        .testTag("$presetTagPrefix${preset.rawValue}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (selected) colors.accentPeriwinkle else colors.inkMuted,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = preset.localizedTitle(lang),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                            color = colors.inkReading,
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }

        settingsState.permissionSyncError?.takeIf { it.isNotBlank() }?.let { syncErr ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .testTag("settings-permissions-sync-error"),
                shape = RoundedCornerShape(10.dp),
                color = colors.statusWaiting.copy(alpha = 0.14f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.statusWaiting,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = syncErr,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = colors.statusWaiting,
                        modifier = Modifier.weight(1f),
                    )
                    if (isDesktopOnlineForSync) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        coordinator.refreshPermissionSettings()
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Surfaced in settingsState.permissionSyncError
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = tr("Retry", "重试"),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentPeriwinkle,
                            )
                        }
                    }
                }
            }
        }

        val permissionsFooterText = when {
            isLivePaired && !isDesktopOnlineForSync -> tr(
                "Your paired Mac/PC is offline. Connect it to sync permission settings.",
                "已配对的 Mac/PC 当前离线，连接后即可同步权限设置。",
            )
            isRemoteScope -> tr(
                "Synced with Antigravity Remote Settings. Fine-grained rules are managed in Antigravity Desktop.",
                "与 Antigravity 云端权限设置实时同步。精细化规则请在 Antigravity Desktop 中管理。",
            )
            else -> tr(
                "Synced with Antigravity Desktop. Fine-grained tool & network rules are managed in Desktop Settings.",
                "与 Antigravity 桌面端实时同步。更细粒度的工具与网络规则请在桌面端设置中管理。",
            )
        }
        Text(
            text = permissionsFooterText,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 8.dp, bottom = 22.dp),
        )

        // Notifications
        Text(
            text = tr("Notifications", "通知"),
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
            color = colors.accentPeriwinkle,
        )
        Text(
            text = tr("Alerts while agents run in the background", "代理在后台运行时的提醒"),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )

        NotificationSwitchRow(
            title = tr("Approval & Completion Alerts", "审批与完成提醒"),
            subtitle = tr("Notify on waiting approval, run complete, or error", "在等待审批、任务完成或出错时推送通知"),
            checked = appearance.notificationsEnabled,
            onCheckedChange = { enabled ->
                coordinator.settingsStore.updateAppearance { it.copy(notificationsEnabled = enabled) }
                if (enabled) {
                    onRequestNotificationPermission()
                }
            },
            testTag = "switch-notif-approval",
        )
        NotificationSwitchRow(
            title = tr("Quiet on Manual Stop", "手动停止时静音"),
            subtitle = tr("Skip the alert when you stop a run yourself", "由你主动停止运行时不发送提醒"),
            checked = appearance.suppressManualStopNotification,
            onCheckedChange = { enabled ->
                coordinator.settingsStore.updateAppearance { it.copy(suppressManualStopNotification = enabled) }
            },
            testTag = "switch-notif-quiet-stop",
        )
        NotificationSwitchRow(
            title = tr("Live updates", "实时进度通知"),
            subtitle = tr("Show run progress as a live notification", "在状态栏与锁屏中实时显示运行进度"),
            checked = appearance.liveUpdatesEnabled,
            onCheckedChange = { enabled ->
                coordinator.settingsStore.updateAppearance { it.copy(liveUpdatesEnabled = enabled) }
                if (enabled) {
                    onRequestNotificationPermission()
                }
            },
            testTag = "switch-notif-live-updates",
        )

        Spacer(modifier = Modifier.height(18.dp))

        // Mid-Turn Messages (Queue vs Steer)
        Text(
            text = tr("Mid-Turn Messages", "运行中消息策略"),
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
            color = colors.accentPeriwinkle,
        )
        Text(
            text = tr(
                "Default action when sending while agent is running",
                "代理执行过程中发送追问时的默认行为",
            ),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        val deliveryOptions = listOf(
            MessageDeliveryStrategy.WHEN_IDLE,
            MessageDeliveryStrategy.NEXT_INVOCATION,
        )
        deliveryOptions.forEach { strategy ->
            val selected = appearance.queuedMessageDeliveryStrategy == strategy
            val optionTag = if (strategy == MessageDeliveryStrategy.NEXT_INVOCATION) "steer" else "queue"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        coordinator.settingsStore.updateAppearance {
                            it.copy(queuedMessageDeliveryStrategy = strategy)
                        }
                    }
                    .padding(vertical = 8.dp)
                    .testTag("option-midturn-$optionTag"),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) colors.accentPeriwinkle else colors.inkMuted,
                    modifier = Modifier.size(22.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strategy.localizedTitle(lang),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        color = colors.inkReading,
                    )
                    Text(
                        text = strategy.localizedDescription(lang),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                    )
                }
            }
        }

        if (showDisconnectAction) {
            Spacer(modifier = Modifier.height(18.dp))

            FilledTonalButton(
                onClick = onDisconnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("btn-sign-out-disconnect"),
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.statusError.copy(alpha = 0.16f),
                    contentColor = colors.statusError,
                ),
            ) {
                Text(
                    text = if (isDemoMode) {
                        tr("Exit Offline Demo Mode", "退出离线演示模式")
                    } else {
                        tr("Sign out & disconnect host", "退出登录并断开主机")
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // About (App Store / Play Compliance)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card-about-copyright"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr("About", "关于"),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.accentPeriwinkle,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AntigravityBrandIconBadge(
                    iconResId = R.drawable.ic_brand_badge,
                    size = 44.dp,
                    cornerRadius = 11.dp,
                    surfaceColor = colors.surfaceCard,
                    borderColor = colors.cardBorder,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clearAndSetSemantics {
                            text = AnnotatedString("PocketIon")
                        },
                    ) {
                        Text(
                            text = "Pocket",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier
                                .padding(horizontal = 0.8.dp)
                                .size(width = 7.5.dp, height = 11.5.dp),
                        ) {
                            val barH = (size.height * 0.145f).coerceAtLeast(1.6f)
                            val stemW = (size.width * 0.27f).coerceAtLeast(1.8f)
                            val barW = size.width * 0.88f
                            val barX = (size.width - barW) / 2f
                            val stemX = (size.width - stemW) / 2f
                            drawRoundRect(
                                color = colors.inkReading,
                                topLeft = androidx.compose.ui.geometry.Offset(barX, 0f),
                                size = androidx.compose.ui.geometry.Size(barW, barH),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f, 1f),
                            )
                            drawRect(
                                color = colors.inkReading,
                                topLeft = androidx.compose.ui.geometry.Offset(stemX, 0f),
                                size = androidx.compose.ui.geometry.Size(stemW, size.height),
                            )
                            drawRoundRect(
                                color = colors.inkReading,
                                topLeft = androidx.compose.ui.geometry.Offset(barX, size.height - barH),
                                size = androidx.compose.ui.geometry.Size(barW, barH),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f, 1f),
                            )
                        }
                        Text(
                            text = "on",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.inkReading,
                        )
                    }
                    Text(
                        text = tr("Companion for Antigravity", "Antigravity 移动伴侣客户端"),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                    )
                }
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.inkSecondary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { runCatching { uriHandler.openUri(PRIVACY_POLICY_URL) } }
                    .padding(vertical = 8.dp)
                    .testTag("btn-privacy-policy"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr("Privacy Policy", "隐私政策"),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.accentPeriwinkle,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = tr(
                    "Independent third-party client, not affiliated with Google LLC.",
                    "独立第三方客户端，与 Google LLC 无隶属或官方关联关系。",
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = colors.inkMuted,
            )
        }
        }
    }
}

@Composable
private fun NotificationSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = colors.inkReading,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = colors.inkSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.inkOnPrimaryCta,
                checkedTrackColor = colors.accentPeriwinkle,
                uncheckedThumbColor = colors.inkSecondary,
                uncheckedTrackColor = colors.surfaceElevated,
                uncheckedBorderColor = colors.inkMuted,
            ),
        )
    }
}
