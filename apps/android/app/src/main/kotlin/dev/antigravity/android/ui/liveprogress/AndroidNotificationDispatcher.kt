package dev.antigravity.android.ui.liveprogress

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import dev.antigravity.android.AppGraph
import dev.antigravity.android.MainActivity
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ConversationNotificationEvent
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Observes KMP [AntigravityCoreCoordinator.notificationEvents] across both foreground and
 * background execution and posts standalone high-priority approval / completion / error
 * notifications with surgical per-conversation cleanup.
 */
object AndroidNotificationDispatcher {
    private val lock = Any()
    private var observerJob: Job? = null

    fun startObserving(context: Context, coordinator: AntigravityCoreCoordinator) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (observerJob?.isActive == true) return
            observerJob = AppGraph.appScope.launch {
                try {
                    coordinator.notificationEvents.collect { event ->
                        if (coordinator.isVerificationMode) return@collect
                        postStatusAlert(appContext, event)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort observer; never crash the process on notification collector failure.
                }
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun postStatusAlert(context: Context, event: ConversationNotificationEvent) {
        if (event.cascadeId.isBlank()) return
        if (!hasNotificationPermission(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = AndroidLiveUpdateBuilder.alertNotificationId(event.cascadeId)
        val isChinese = Locale.getDefault().language.lowercase(Locale.ROOT).startsWith("zh")

        val contentIntent = buildOpenCascadeIntent(context, event.cascadeId, requestCode = notificationId)
        val approveIntent = if (event.isApproval) {
            buildApproveIntent(context, event, requestCode = notificationId + 1)
        } else {
            null
        }
        val denyIntent = if (event.isApproval) {
            buildDenyIntent(context, event, requestCode = notificationId + 2)
        } else {
            null
        }

        val notification = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = event,
            contentIntent = contentIntent,
            approveIntent = approveIntent,
            denyIntent = denyIntent,
            isChinese = isChinese,
        )
        runCatching {
            manager.notify(notificationId, notification)
        }
    }

    fun clearAlertNotification(context: Context, cascadeId: String) {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.cancel(AndroidLiveUpdateBuilder.alertNotificationId(trimmed))
        }
    }

    private fun buildOpenCascadeIntent(
        context: Context,
        cascadeId: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("pocketagy://cascade/$cascadeId"),
            context,
            MainActivity::class.java,
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, cascadeId)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildApproveIntent(
        context: Context,
        event: ConversationNotificationEvent,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, BiometricApprovalTrampolineActivity::class.java).apply {
            action = AndroidLiveUpdateBuilder.ACTION_APPROVE_BIOMETRIC
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, event.cascadeId)
            putExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, event.stepIndex)
            putExtra(
                AgentProgressForegroundService.EXTRA_COMMAND_PREVIEW,
                event.pendingActionPreview ?: event.title,
            )
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildDenyIntent(
        context: Context,
        event: ConversationNotificationEvent,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, LiveProgressActionReceiver::class.java).apply {
            action = AndroidLiveUpdateBuilder.ACTION_DENY
            putExtra(AndroidLiveUpdateBuilder.EXTRA_CASCADE_ID, event.cascadeId)
            putExtra(AndroidLiveUpdateBuilder.EXTRA_STEP_INDEX, event.stepIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
