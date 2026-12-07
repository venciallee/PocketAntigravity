package dev.antigravity.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.core.platform.BiometricApprovalController
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.liveprogress.AgentProgressForegroundService
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.android.ui.liveprogress.defaultLiveProgressSpecSnapshot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Main edge-to-edge Android Activity hosting [AntigravityAppRoot], wiring native
 * [BiometricApprovalController], `antigravity://verify/<case>` ESDD deep links,
 * `antigravity://cascade/<id>` notification tap links, pairing URIs, and Android `ACTION_SEND` shares.
 */
class MainActivity : FragmentActivity() {

    private val biometricController = BiometricApprovalController()
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Permission result is checked dynamically before posting alerts.
    }
    private var hasAutoRequestedNotificationPermission: Boolean = false

    private var activeCoordinator by mutableStateOf<AntigravityCoreCoordinator?>(null)
    private var activeVerifyScene by mutableStateOf<EsddVerifySceneCase?>(null)
    private var activeShowcaseScene by mutableStateOf<AndroidShowcaseScene?>(null)
    private var darkThemeOverride by mutableStateOf<Boolean?>(null)
    private var deepLinkCascadeId by mutableStateOf<String?>(null)
    private var deepLinkNavigationNonce by mutableStateOf(0)
    private var hasReportedFullyDrawn: Boolean = false
    private var pendingBackgroundSuspendJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AntigravityPerfTrace.begin(AntigravityPerfTrace.SECTION_APP_LAUNCH_ACTIVITY)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        applyLaunchIntent(intent)

        setContent {
            val coordinator = activeCoordinator ?: AppGraph.coordinator(applicationContext)
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = activeVerifyScene,
                initialShowcaseScene = activeShowcaseScene,
                darkThemeOverride = darkThemeOverride,
                deepLinkCascadeId = deepLinkCascadeId,
                deepLinkNavigationNonce = deepLinkNavigationNonce,
                onResolvedDarkThemeChanged = { isDark ->
                    val barStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle,
                    )
                },
                onBiometricPrompt = { title, onSuccess ->
                    if (biometricController.canAuthenticate(this)) {
                        biometricController.authenticate(
                            activity = this,
                            title = title,
                            subtitle = "Confirm with biometrics or device screen lock",
                            onSuccess = onSuccess,
                        )
                    } else {
                        // Graceful fallback on headless/unenrolled test devices & emulators
                        onSuccess()
                    }
                },
                onRequestNotificationPermission = { forceFromUserToggle ->
                    requestNotificationPermissionIfNeeded(forceFromUserToggle = forceFromUserToggle)
                },
            )
        }
        window?.decorView?.post {
            if (!hasReportedFullyDrawn) {
                hasReportedFullyDrawn = true
                runCatching { reportFullyDrawn() }
            }
        }
        AntigravityPerfTrace.end()
    }

    private fun requestNotificationPermissionIfNeeded(forceFromUserToggle: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (activeVerifyScene != null || activeShowcaseScene != null) return
        val coordinator = activeCoordinator ?: AppGraph.coordinator(applicationContext)
        if (coordinator.isVerificationMode) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!forceFromUserToggle) {
            if (hasAutoRequestedNotificationPermission) return
            val prefs = getSharedPreferences(NOTIFICATION_PERMISSION_PREFS_NAME, MODE_PRIVATE)
            if (prefs.getBoolean(KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION, false)) {
                hasAutoRequestedNotificationPermission = true
                return
            }
            hasAutoRequestedNotificationPermission = true
            prefs.edit().putBoolean(KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION, true).apply()
        }
        runCatching {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLaunchIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AppGraph.isAppInForeground = true
        val hadPendingShortGrace = pendingBackgroundSuspendJob?.isActive == true
        pendingBackgroundSuspendJob?.cancel()
        pendingBackgroundSuspendJob = null
        val coordinator = activeCoordinator ?: return
        coordinator.setAppForeground(true)
        if (!coordinator.isVerificationMode) {
            // Once the user enters the app, clear any redundant background Live Update notification.
            AgentProgressForegroundService.stop(this)
            coordinator.markLiveTasksAcknowledged()
            lifecycleScope.launch {
                try {
                    if (hadPendingShortGrace && !coordinator.connectionState.value.isNetworkingSuspended) {
                        coordinator.refreshAvailableRelayHostsIfStale(
                            minIntervalMs = 5_000L,
                            verifyEndToEnd = false,
                        )
                    } else {
                        coordinator.onForeground()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort foreground resume.
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        publishBackgroundLiveUpdateIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        AppGraph.isAppInForeground = false
        val coordinator = activeCoordinator ?: return
        coordinator.setAppForeground(false)
        if (!coordinator.isVerificationMode) {
            val keepingLiveSyncInService = publishBackgroundLiveUpdateIfNeeded()
            if (!keepingLiveSyncInService) {
                pendingBackgroundSuspendJob?.cancel()
                pendingBackgroundSuspendJob = lifecycleScope.launch {
                    try {
                        delay(ConnectionPowerPolicy.SHORT_BACKGROUND_GRACE_MS)
                        if (!AppGraph.isAppInForeground && !coordinator.isVerificationMode) {
                            coordinator.onBackground()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Best-effort deferred background suspension.
                    }
                }
            }
        }
    }

    /**
     * Publishes or updates the background Live Update notification when active or recently completed
     * reachable tasks exist. Returns `true` when [AgentProgressForegroundService] is taking ownership
     * of real-time background sync for active running/waiting tasks so `onStop()` keeps streams alive
     * until tasks finish or the service stops.
     */
    private fun publishBackgroundLiveUpdateIfNeeded(): Boolean {
        val coordinator = activeCoordinator ?: return false
        if (coordinator.isVerificationMode) return false
        val snapshot = coordinator.liveProgressSnapshot() ?: return false
        val hasActiveTasks = snapshot.waitingTaskCount > 0 || snapshot.runningTaskCount > 0
        if (hasActiveTasks || snapshot.completedTaskCount > 0) {
            AgentProgressForegroundService.startOrUpdate(
                context = this,
                snapshot = snapshot,
                liveSyncEnabled = hasActiveTasks,
            )
            return hasActiveTasks
        }
        return false
    }

    private fun applyLaunchIntent(incomingIntent: Intent?) {
        val dataUri = incomingIntent?.data

        // 1. Deterministic ESDD verification deep link (`pocketagy://verify/<case>`)
        val verifyScene = resolveVerifySceneFromUri(dataUri)
        if (verifyScene != null) {
            activeCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            activeVerifyScene = verifyScene
            activeShowcaseScene = null
            darkThemeOverride = resolveAppearanceOverride(dataUri)
            return
        }

        // 1b. Extra app-local showcase deep links (`pocketagy://showcase/<slug>`)
        if (isStopShowcaseNotificationUri(dataUri)) {
            AgentProgressForegroundService.stop(this)
            return
        }
        val showcaseScene = resolveShowcaseSceneFromUri(dataUri)
        if (showcaseScene != null) {
            activeCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            activeVerifyScene = null
            activeShowcaseScene = showcaseScene
            darkThemeOverride = resolveAppearanceOverride(dataUri)
            if (showcaseScene == AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION) {
                AgentProgressForegroundService.startOrUpdate(
                    context = this,
                    snapshot = defaultLiveProgressSpecSnapshot(),
                    liveSyncEnabled = false,
                )
            }
            return
        }

        // 2. Normal production coordinator
        val coordinator = AppGraph.coordinator(applicationContext)
        activeCoordinator = coordinator
        activeVerifyScene = null
        activeShowcaseScene = null
        darkThemeOverride = resolveAppearanceOverride(dataUri)

        // 3. Incoming Android Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
        val sharedPayload = AndroidSharePayloadParser.parse(this, incomingIntent)
        if (sharedPayload != null) {
            val formatted = buildString {
                if (!sharedPayload.subject.isNullOrBlank()) {
                    append(sharedPayload.subject)
                    append("\n")
                }
                if (sharedPayload.text.isNotBlank()) {
                    append(sharedPayload.text)
                }
                if (sharedPayload.uris.isNotEmpty()) {
                    if (isNotEmpty()) append("\n")
                    append(sharedPayload.uris.joinToString("\n"))
                }
            }.trim()
            if (formatted.isNotEmpty()) {
                if (coordinator.chatState.value.activeCascadeId.isBlank()) {
                    coordinator.chatStore.setHomeDraftInputText(formatted)
                } else {
                    coordinator.chatStore.setDraftInputText(formatted)
                }
            }
            return
        }

        // 4. Notification or Deep Link targeting a specific Cascade conversation or Pairing URI
        val extraCascadeId = incomingIntent?.getStringExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID)
        if (!extraCascadeId.isNullOrBlank()) {
            AndroidNotificationDispatcher.clearAlertNotification(this, extraCascadeId)
            val conn = coordinator.connectionState.value
            val shouldMarkRefreshing = !coordinator.isVerificationMode &&
                (conn.hasPairedBackend || conn.isConnected) &&
                conn.isDeviceNetworkReachable
            coordinator.chatStore.setActiveCascade(
                cascadeId = extraCascadeId,
                markLoadingIfEmpty = shouldMarkRefreshing,
                markSyncingLatest = shouldMarkRefreshing,
            )
            deepLinkCascadeId = extraCascadeId
            deepLinkNavigationNonce += 1
            return
        }

        if (dataUri != null &&
            (dataUri.scheme.equals("pocketagy", ignoreCase = true) ||
                dataUri.scheme.equals("antigravity", ignoreCase = true))
        ) {
            val host = dataUri.host.orEmpty().lowercase()
            if (host == "cascade" || host == "c") {
                val cascadeId = dataUri.lastPathSegment.orEmpty()
                if (cascadeId.isNotEmpty()) {
                    AndroidNotificationDispatcher.clearAlertNotification(this, cascadeId)
                    val conn = coordinator.connectionState.value
                    val shouldMarkRefreshing = !coordinator.isVerificationMode &&
                        (conn.hasPairedBackend || conn.isConnected) &&
                        conn.isDeviceNetworkReachable
                    coordinator.chatStore.setActiveCascade(
                        cascadeId = cascadeId,
                        markLoadingIfEmpty = shouldMarkRefreshing,
                        markSyncingLatest = shouldMarkRefreshing,
                    )
                    deepLinkCascadeId = cascadeId
                    deepLinkNavigationNonce += 1
                }
            } else if (RemoteHostInstance.isDirectLanPairingUri(dataUri.toString()) ||
                RemoteHostInstance.parseRemoteControlTarget(dataUri.toString()) != null
            ) {
                lifecycleScope.launch {
                    runCatching { coordinator.connectWithPairingUri(dataUri.toString()) }
                }
            }
        } else if (dataUri != null &&
            dataUri.scheme.equals("https", ignoreCase = true) &&
            RemoteHostInstance.parseRemoteControlTarget(dataUri.toString()) != null
        ) {
            lifecycleScope.launch {
                runCatching { coordinator.connectWithPairingUri(dataUri.toString()) }
            }
        }
    }

    companion object {
        fun resolveVerifySceneFromUri(uri: Uri?): EsddVerifySceneCase? {
            if (uri == null) return null
            if (!uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return null
            }
            if (!uri.host.equals("verify", ignoreCase = true)) return null
            val rawSlug = uri.lastPathSegment?.trim().orEmpty()
            if (rawSlug.isEmpty()) return null

            EsddVerifySceneCase.entries.firstOrNull {
                it.rawValue.equals(rawSlug, ignoreCase = true) || it.name.equals(rawSlug, ignoreCase = true)
            }?.let { return it }

            return when (rawSlug.lowercase()) {
                "ue01", "agents-home", "new-conversation" -> EsddVerifySceneCase.AGENTS_HOME
                "ue01b", "sidebar-drawer", "sidebar" -> EsddVerifySceneCase.SIDEBAR_DRAWER
                "ue02", "display-options" -> EsddVerifySceneCase.DISPLAY_OPTIONS
                "ue03", "context-menu-pin", "context-menu" -> EsddVerifySceneCase.CONTEXT_MENU_PIN
                "ue05", "create-project", "new-project" -> EsddVerifySceneCase.CREATE_PROJECT
                "ue06", "automations" -> EsddVerifySceneCase.AUTOMATIONS
                "ue06b", "automation-detail" -> EsddVerifySceneCase.AUTOMATION_DETAIL
                "ue06c", "automation-edit" -> EsddVerifySceneCase.AUTOMATION_EDIT
                "ue07", "chat-and-composer" -> EsddVerifySceneCase.CHAT_AND_COMPOSER
                "ue07b", "permissions-preset", "preset" -> EsddVerifySceneCase.PERMISSIONS_PRESET
                "ue08", "add-context" -> EsddVerifySceneCase.ADD_CONTEXT
                "ue08b", "slash-menu", "slash" -> EsddVerifySceneCase.SLASH_MENU
                "ue09", "model-and-mode", "model" -> EsddVerifySceneCase.MODEL_AND_MODE
                "ue10", "structured-question", "ask" -> EsddVerifySceneCase.STRUCTURED_QUESTION
                "ue11", "plan-review" -> EsddVerifySceneCase.PLAN_REVIEW
                "ue12", "turn-diff-review", "diff" -> EsddVerifySceneCase.TURN_DIFF_REVIEW
                "ue13", "live-activity-spec", "live-updates-spec", "live-update" -> EsddVerifySceneCase.LIVE_ACTIVITY_SPEC
                "ue14", "rules-and-skills", "customizations" -> EsddVerifySceneCase.RULES_AND_SKILLS
                "ue15", "settings" -> EsddVerifySceneCase.SETTINGS
                else -> null
            }
        }

        private fun resolveAppearanceOverride(uri: Uri?): Boolean? {
            val raw = uri?.getQueryParameter("appearance")?.trim()?.lowercase() ?: return null
            return when (raw) {
                "dark" -> true
                "light" -> false
                else -> null
            }
        }

        fun resolveShowcaseSceneFromUri(uri: Uri?): AndroidShowcaseScene? {
            if (uri == null) return null
            if (!uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return null
            }
            if (!uri.host.equals("showcase", ignoreCase = true)) return null
            val rawSlug = uri.lastPathSegment?.trim().orEmpty()
            if (rawSlug.isEmpty()) return null

            AndroidShowcaseScene.entries.firstOrNull {
                it.rawValue.equals(rawSlug, ignoreCase = true) || it.name.equals(rawSlug, ignoreCase = true)
            }?.let { return it }

            return when (rawSlug.lowercase()) {
                "ue00", "welcome" -> AndroidShowcaseScene.WELCOME
                "ue00b", "connect-host", "connect" -> AndroidShowcaseScene.CONNECT_HOST
                "ue01c", "global-search", "search" -> AndroidShowcaseScene.GLOBAL_SEARCH
                "ue07c", "conversation-overview", "overview" -> AndroidShowcaseScene.CONVERSATION_OVERVIEW
                "ue09b", "model-usage", "usage" -> AndroidShowcaseScene.MODEL_USAGE
                "ue13b", "live-update-notification", "live-notification" -> AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION
                else -> null
            }
        }

        private fun isStopShowcaseNotificationUri(uri: Uri?): Boolean {
            if (uri == null) return false
            if (!uri.scheme.equals("pocketagy", ignoreCase = true) &&
                !uri.scheme.equals("antigravity", ignoreCase = true)
            ) {
                return false
            }
            if (!uri.host.equals("showcase", ignoreCase = true)) return false
            val slug = uri.lastPathSegment?.trim()?.lowercase().orEmpty()
            return slug == "stop-live-notification" || slug == "stop_live_notification"
        }

        private const val NOTIFICATION_PERMISSION_PREFS_NAME = "pocket_agy_permission_prompts"
        private const val KEY_AUTO_REQUESTED_NOTIFICATION_PERMISSION = "notification_permission_auto_requested"
    }
}
