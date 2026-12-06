package dev.antigravity.android.ui.liveprogress

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Foreground Service (`dataSync`) owning Android 16+ promoted Live Update notifications
 * (`NotificationCompat.ProgressStyle`) and Android 10–15 progress notification fallback.
 *
 * While tracking live active tasks in the background, observes KMP `syncState` / `connectionState`
 * and runs a lightweight active-task reconciliation tick so status transitions (running -> waiting
 * approval -> completed, or host offline) update the notification in real time and automatically
 * detach + suspend networking as soon as all tasks settle.
 */
class AgentProgressForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var staleRunnable: Runnable? = null

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, _ ->
        // Never allow background Live Update sync failures to crash the service process.
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + serviceExceptionHandler)
    private var syncObserverJob: Job? = null
    private var connectionObserverJob: Job? = null
    private var activePollingJob: Job? = null
    private var liveSyncOwnershipActive: Boolean = false
    private var lastPostedRenderKey: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
        cancelPendingStaleTransition()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun cancelPendingStaleTransition() {
        staleRunnable?.let { mainHandler.removeCallbacks(it) }
        staleRunnable = null
    }

    private fun stopBackgroundLiveSync(suspendCoordinatorIfBackground: Boolean) {
        syncObserverJob?.cancel()
        syncObserverJob = null
        connectionObserverJob?.cancel()
        connectionObserverJob = null
        activePollingJob?.cancel()
        activePollingJob = null
        val ownedSync = liveSyncOwnershipActive
        liveSyncOwnershipActive = false
        if (suspendCoordinatorIfBackground && ownedSync && !AppGraph.isAppInForeground) {
            runCatching { AppGraph.coordinator(applicationContext).onBackground() }
        }
    }

    private fun scheduleStaleTransition(snapshot: LiveProgressSnapshot) {
        cancelPendingStaleTransition()
        if (snapshot.phase == LiveProgressPhase.COMPLETED || snapshot.isStale) return
        val runnable = Runnable {
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            val staleSnapshot = snapshot.copy(isStale = true)
            val notification = AndroidLiveUpdateBuilder.buildNotification(
                context = this,
                snapshot = staleSnapshot,
                contentIntent = buildContentPendingIntent(staleSnapshot),
                dismissIntent = buildActionBroadcastPendingIntent(
                    action = AndroidLiveUpdateBuilder.ACTION_DISMISSED,
                    snapshot = staleSnapshot,
                    requestCode = REQUEST_CODE_DISMISS,
                ),
                isChineseOverride = resolvePreferredIsChinese(),
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
        staleRunnable = runnable
        mainHandler.postDelayed(runnable, LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        cancelPendingStaleTransition()
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val rawSnapshot = intent?.getStringExtra(EXTRA_SNAPSHOT_JSON)
        val snapshot = rawSnapshot?.let { raw ->
            runCatching { ServiceJson.decodeFromString<LiveProgressSnapshot>(raw) }.getOrNull()
        } ?: defaultLiveProgressSpecSnapshot()
        val liveSyncEnabled = intent?.getBooleanExtra(EXTRA_LIVE_SYNC_ENABLED, false) ?: false

        if (AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)) {
            if (snapshot.phase == LiveProgressPhase.COMPLETED) {
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val notification = buildNotificationFor(snapshot)
        lastPostedRenderKey = renderKeyFor(snapshot)

        if (snapshot.phase == LiveProgressPhase.COMPLETED || snapshot.isStale) {
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        } else {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            scheduleStaleTransition(snapshot)
            if (liveSyncEnabled) {
                startBackgroundLiveSyncIfNeeded()
            } else {
                stopBackgroundLiveSync(suspendCoordinatorIfBackground = false)
            }
        }

        return START_NOT_STICKY
    }

    private fun startBackgroundLiveSyncIfNeeded() {
        val coordinator = runCatching { AppGraph.coordinator(applicationContext) }.getOrNull() ?: return
        if (coordinator.isVerificationMode) return
        liveSyncOwnershipActive = true

        if (syncObserverJob?.isActive != true) {
            syncObserverJob = serviceScope.launch {
                try {
                    coordinator.syncState.collect {
                        if (AppGraph.isAppInForeground) return@collect
                        applyObservedSnapshot(coordinator.liveProgressSnapshot())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort observer.
                }
            }
        }

        if (connectionObserverJob?.isActive != true) {
            connectionObserverJob = serviceScope.launch {
                try {
                    coordinator.connectionState.collect {
                        if (AppGraph.isAppInForeground) return@collect
                        applyObservedSnapshot(coordinator.liveProgressSnapshot())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort observer.
                }
            }
        }

        if (activePollingJob?.isActive != true) {
            activePollingJob = serviceScope.launch(Dispatchers.IO) {
                try {
                    while (isActive && liveSyncOwnershipActive && !AppGraph.isAppInForeground) {
                        val channel = coordinator.connectionState.value.activeHost?.channel
                            ?: RemoteConnectionChannel.CLOUD_RELAY
                        val isPowerSave = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                        val intervalSec = ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                            channel = channel,
                            isLowPowerMode = isPowerSave,
                        )
                        delay((intervalSec * 1_000.0).toLong())
                        if (!isActive || !liveSyncOwnershipActive || AppGraph.isAppInForeground) break
                        val refreshed = coordinator.refreshActiveLiveProgressIfNeeded()
                        mainHandler.post {
                            if (liveSyncOwnershipActive && !AppGraph.isAppInForeground) {
                                applyObservedSnapshot(refreshed)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort polling loop; stale timer handles prolonged disconnects.
                }
            }
        }
    }

    private fun applyObservedSnapshot(snapshot: LiveProgressSnapshot?) {
        if (AppGraph.isAppInForeground) return
        if (snapshot == null) {
            cancelPendingStaleTransition()
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val hasActive = snapshot.waitingTaskCount > 0 || snapshot.runningTaskCount > 0
        if (!hasActive) {
            cancelPendingStaleTransition()
            stopBackgroundLiveSync(suspendCoordinatorIfBackground = true)
            if (snapshot.completedTaskCount > 0 &&
                !AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)
            ) {
                val manager = getSystemService(NotificationManager::class.java)
                manager?.notify(NOTIFICATION_ID, buildNotificationFor(snapshot))
                stopForeground(STOP_FOREGROUND_DETACH)
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
            return
        }

        if (AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)) {
            return
        }

        val key = renderKeyFor(snapshot)
        if (key != lastPostedRenderKey) {
            lastPostedRenderKey = key
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotificationFor(snapshot))
        }
        scheduleStaleTransition(snapshot)
    }

    private fun resolvePreferredIsChinese(): Boolean? =
        runCatching {
            AppGraph.coordinator(applicationContext).settingsStore.state.value.appearance.language.isChinese
        }.getOrNull()

    private fun renderKeyFor(snapshot: LiveProgressSnapshot): String =
        listOf(
            snapshot.cascadeId,
            snapshot.phase.name,
            snapshot.runningTaskCount,
            snapshot.waitingTaskCount,
            snapshot.completedTaskCount,
            snapshot.currentStepIndex,
            snapshot.totalSteps,
            snapshot.activeToolAction,
            snapshot.pendingApprovalCommand.orEmpty(),
            snapshot.isStale,
            resolvePreferredIsChinese(),
        ).joinToString("|")

    private fun buildNotificationFor(snapshot: LiveProgressSnapshot) =
        AndroidLiveUpdateBuilder.buildNotification(
            context = this,
            snapshot = snapshot,
            contentIntent = buildContentPendingIntent(snapshot),
            approveIntent = buildApprovePendingIntent(snapshot),
            denyIntent = buildActionBroadcastPendingIntent(
                action = AndroidLiveUpdateBuilder.ACTION_DENY,
                snapshot = snapshot,
                requestCode = REQUEST_CODE_DENY,
            ),
            stopIntent = buildActionBroadcastPendingIntent(
                action = AndroidLiveUpdateBuilder.ACTION_STOP,
                snapshot = snapshot,
                requestCode = REQUEST_CODE_STOP,
            ),
            dismissIntent = buildActionBroadcastPendingIntent(
                action = AndroidLiveUpdateBuilder.ACTION_DISMISSED,
                snapshot = snapshot,
                requestCode = REQUEST_CODE_DISMISS,
            ),
            isChineseOverride = resolvePreferredIsChinese(),
        )

    private fun buildContentPendingIntent(snapshot: LiveProgressSnapshot): PendingIntent {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("pocketagy://cascade/${snapshot.cascadeId}"),
            this,
            MainActivity::class.java,
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, snapshot.cascadeId)
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildApprovePendingIntent(snapshot: LiveProgressSnapshot): PendingIntent {
        val intent = Intent(this, BiometricApprovalTrampolineActivity::class.java).apply {
            action = AndroidLiveUpdateBuilder.ACTION_APPROVE_BIOMETRIC
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, snapshot.cascadeId)
            putExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, snapshot.currentStepIndex + 1)
            putExtra(EXTRA_COMMAND_PREVIEW, snapshot.pendingApprovalCommand ?: snapshot.activeToolAction)
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_CODE_APPROVE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildActionBroadcastPendingIntent(
        action: String,
        snapshot: LiveProgressSnapshot,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(this, LiveProgressActionReceiver::class.java).apply {
            this.action = action
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, snapshot.cascadeId)
            putExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, snapshot.currentStepIndex)
        }
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val NOTIFICATION_ID: Int = 4091
        const val ACTION_START_OR_UPDATE: String = "com.thousandtimes.pocketagy.action.START_OR_UPDATE_LIVE_PROGRESS"
        const val ACTION_STOP_SERVICE: String = "com.thousandtimes.pocketagy.action.STOP_LIVE_PROGRESS_SERVICE"
        const val EXTRA_SNAPSHOT_JSON: String = "com.thousandtimes.pocketagy.extra.SNAPSHOT_JSON"
        const val EXTRA_COMMAND_PREVIEW: String = "com.thousandtimes.pocketagy.extra.COMMAND_PREVIEW"
        const val EXTRA_LIVE_SYNC_ENABLED: String = "com.thousandtimes.pocketagy.extra.LIVE_SYNC_ENABLED"

        private const val REQUEST_CODE_OPEN = 1001
        private const val REQUEST_CODE_APPROVE = 1002
        private const val REQUEST_CODE_DENY = 1003
        private const val REQUEST_CODE_STOP = 1004
        private const val REQUEST_CODE_DISMISS = 1005

        private val ServiceJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun startOrUpdate(
            context: Context,
            snapshot: LiveProgressSnapshot,
            liveSyncEnabled: Boolean = true,
        ) {
            if (AppGraph.dismissTracker.isSuppressed(snapshot.cascadeId, snapshot.currentStepIndex)) {
                return
            }
            val intent = Intent(context, AgentProgressForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SNAPSHOT_JSON, ServiceJson.encodeToString(snapshot))
                putExtra(EXTRA_LIVE_SYNC_ENABLED, liveSyncEnabled)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AgentProgressForegroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            runCatching { context.stopService(intent) }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.cancel(NOTIFICATION_ID)
        }
    }
}
