package dev.antigravity.android.core.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.NotificationTransitionPolicy

/**
 * Pure Kotlin presentation model describing an Android status-transition alert notification
 * (approval gate, natural completion, or error).
 */
data class StatusAlertNotificationSpec(
    val notificationId: Int,
    val channelId: String,
    val cascadeId: String,
    val title: String,
    val body: String,
    val isApproval: Boolean,
    val requiresBiometricApprovalAction: Boolean,
    val hasDenyAction: Boolean,
    val priority: Int,
)

/**
 * Pure Kotlin presentation model describing an Android 16 Live Update notification.
 * Verifies promotion invariants deterministically in JVM unit tests without custom RemoteViews
 * or colorized backgrounds (both forbidden for Android 16 promoted ongoing notifications).
 */
data class LiveUpdateRenderSpec(
    val cascadeId: String,
    val title: String,
    val subtitle: String,
    val shortCriticalText: String,
    val totalSegments: Int,
    val completedSegments: Int,
    val requestPromotedOngoing: Boolean,
    val usesCustomRemoteViews: Boolean,
    val isColorized: Boolean,
    val requiresBiometricApprovalAction: Boolean,
    val hasDenyAction: Boolean,
    val hasStopAction: Boolean,
    val isStale: Boolean = false,
)

/**
 * Tracks per-cascade user notification dismissals so subsequent streaming updates for the same
 * turn do not repost a notification the user explicitly swiped away until the next step begins.
 */
class LiveUpdateDismissTracker {
    private val lock = Any()
    private val dismissedStepByCascade = mutableMapOf<String, Int>()

    fun markUserDismissed(cascadeId: String, stepIndex: Int) {
        synchronized(lock) {
            dismissedStepByCascade[cascadeId] = stepIndex
        }
    }

    fun isSuppressed(cascadeId: String, stepIndex: Int): Boolean = synchronized(lock) {
        val dismissedStep = dismissedStepByCascade[cascadeId] ?: return false
        stepIndex <= dismissedStep
    }

    fun clear(cascadeId: String) {
        synchronized(lock) {
            dismissedStepByCascade.remove(cascadeId)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            dismissedStepByCascade.clear()
        }
    }
}

/**
 * Builds Android 16+ promoted Live Update notifications (`NotificationCompat.ProgressStyle` +
 * `setRequestPromotedOngoing(true)` + `setShortCriticalText`) with graceful fallback to standard
 * progress + `BigTextStyle` notifications on Android 10–15 (`API 29–35`).
 */
object AndroidLiveUpdateBuilder {
    const val CHANNEL_LIVE_PROGRESS: String = "antigravity_live_progress"
    const val CHANNEL_WAITING_ALERTS: String = "antigravity_waiting_alerts"
    const val CHANNEL_STATUS_ALERTS: String = "antigravity_status_alerts"
    const val GROUP_STATUS_ALERTS: String = "com.thousandtimes.pocketion.group.STATUS_ALERTS"

    const val ACTION_APPROVE_BIOMETRIC: String = "com.thousandtimes.pocketion.action.APPROVE_BIOMETRIC"
    const val ACTION_DENY: String = "com.thousandtimes.pocketion.action.DENY"
    const val ACTION_STOP: String = "com.thousandtimes.pocketion.action.STOP"
    const val ACTION_DISMISSED: String = "com.thousandtimes.pocketion.action.LIVE_UPDATE_DISMISSED"

    const val EXTRA_CASCADE_ID: String = "com.thousandtimes.pocketion.extra.CASCADE_ID"
    const val EXTRA_STEP_INDEX: String = "com.thousandtimes.pocketion.extra.STEP_INDEX"

    private const val SEGMENT_UNIT: Int = 10
    private const val COLOR_RUNNING: Int = 0xFF7DA7FF.toInt()
    private const val COLOR_WAITING: Int = 0xFFEBB365.toInt()
    private const val COLOR_DONE: Int = 0xFF57C88A.toInt()
    private const val COLOR_STALE: Int = 0xFF94A3B8.toInt()
    private const val COLOR_ERROR: Int = 0xFFF07167.toInt()
    private const val COLOR_TRACK: Int = 0xFF2A3142.toInt()

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // Promoted ongoing notifications must not use IMPORTANCE_MIN.
        val progressChannel = NotificationChannel(
            CHANNEL_LIVE_PROGRESS,
            "Agent Live Progress",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Real-time agent execution progress and Android 16 Live Updates"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val waitingChannel = NotificationChannel(
            CHANNEL_WAITING_ALERTS,
            "Biometric Approval Gates",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "High-priority alerts when an agent pauses for command or plan approval"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS_ALERTS,
            "Agent Run Status",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when an agent task completes or encounters an error"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(waitingChannel)
        manager.createNotificationChannel(statusChannel)
    }

    /**
     * Deterministic per-cascade notification ID (distinct from `AgentProgressForegroundService.NOTIFICATION_ID`)
     * so multiple conversations waiting for approval display independently and clear surgically per conversation.
     */
    fun alertNotificationId(cascadeId: String): Int {
        val hash = cascadeId.trim().hashCode() and 0x0FFF_FFFF
        return 50_000 + (hash % 100_000)
    }

    fun buildStatusAlertSpec(
        event: ConversationNotificationEvent,
        isChinese: Boolean = false,
    ): StatusAlertNotificationSpec {
        val preview = event.pendingActionPreview?.trim()?.takeIf { it.isNotEmpty() }
        val isApproval = event.isApproval ||
            event.newStatus == CortexStepStatus.WAITING ||
            event.newStatus == CortexStepStatus.BLOCKED
        val title = event.title.trim().ifEmpty { if (isChinese) "代理任务" else "Agent task" }
        val body = when {
            isApproval && preview != null ->
                if (isChinese) "需要你确认：$preview" else "Confirmation required: $preview"
            isApproval ->
                if (isChinese) "$title 需要你确认后继续" else "Approval or input required in $title"
            event.newStatus == CortexStepStatus.ERROR ->
                if (isChinese) "$title 执行出错" else "Run encountered an error in $title"
            else ->
                if (isChinese) "$title 已完成" else "Agent finished working on $title"
        }
        val highPriority = isApproval || event.newStatus == CortexStepStatus.ERROR
        return StatusAlertNotificationSpec(
            notificationId = alertNotificationId(event.cascadeId),
            channelId = if (highPriority) CHANNEL_WAITING_ALERTS else CHANNEL_STATUS_ALERTS,
            cascadeId = event.cascadeId,
            title = title,
            body = body,
            isApproval = isApproval,
            requiresBiometricApprovalAction = isApproval,
            hasDenyAction = isApproval,
            priority = if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
        )
    }

    fun buildStatusAlertNotification(
        context: Context,
        event: ConversationNotificationEvent,
        contentIntent: PendingIntent,
        approveIntent: PendingIntent? = null,
        denyIntent: PendingIntent? = null,
        isChinese: Boolean = false,
    ): Notification {
        ensureChannels(context)
        val spec = buildStatusAlertSpec(event = event, isChinese = isChinese)
        val accentColor = when {
            spec.isApproval -> COLOR_WAITING
            event.newStatus == CortexStepStatus.ERROR -> COLOR_ERROR
            else -> COLOR_DONE
        }
        val builder = NotificationCompat.Builder(context, spec.channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(spec.title)
                    .bigText(spec.body),
            )
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(spec.priority)
            .setCategory(
                if (spec.isApproval) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS,
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setGroup(GROUP_STATUS_ALERTS)

        if (spec.requiresBiometricApprovalAction && approveIntent != null) {
            builder.addAction(
                android.R.drawable.ic_lock_lock,
                if (isChinese) "允许" else "Allow",
                approveIntent,
            )
        }
        if (spec.hasDenyAction && denyIntent != null) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isChinese) "拒绝" else "Deny",
                denyIntent,
            )
        }
        return builder.build()
    }

    fun canPostPromotedNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
    }

    private const val MAX_PROGRESS_SEGMENTS: Int = 12
    private const val INDETERMINATE_SEGMENTS: Int = 7

    fun buildRenderSpec(
        snapshot: LiveProgressSnapshot,
        isChinese: Boolean = false,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): LiveUpdateRenderSpec {
        val isStale = snapshot.isStaleAt(nowEpochMs)
        val waitingCount = snapshot.waitingTaskCount.coerceAtLeast(
            if (snapshot.phase == LiveProgressPhase.WAITING_APPROVAL) 1 else 0
        )
        val runningCount = snapshot.runningTaskCount.coerceAtLeast(
            if (snapshot.phase == LiveProgressPhase.RUNNING) 1 else 0
        )
        val completedCount = snapshot.completedTaskCount.coerceAtLeast(
            if (snapshot.phase == LiveProgressPhase.COMPLETED) 1 else 0
        )
        val hasBatchMix = completedCount > 0 && (runningCount > 0 || waitingCount > 0)
        val hasDeterminateTotal = snapshot.totalSteps > 0 &&
            !(snapshot.phase == LiveProgressPhase.RUNNING &&
                snapshot.currentStepIndex >= snapshot.totalSteps &&
                snapshot.totalSteps > MAX_PROGRESS_SEGMENTS)

        val totalSegments = when {
            hasBatchMix -> (completedCount + runningCount + waitingCount).coerceIn(2, MAX_PROGRESS_SEGMENTS)
            hasDeterminateTotal -> snapshot.totalSteps.coerceIn(1, MAX_PROGRESS_SEGMENTS)
            else -> INDETERMINATE_SEGMENTS
        }
        val completedSegments = when {
            snapshot.phase == LiveProgressPhase.COMPLETED -> totalSegments
            hasBatchMix -> {
                val batchTotal = (completedCount + runningCount + waitingCount).coerceAtLeast(1)
                if (batchTotal <= MAX_PROGRESS_SEGMENTS) {
                    completedCount.coerceIn(0, totalSegments)
                } else {
                    ((completedCount.toDouble() / batchTotal.toDouble()) * totalSegments).toInt().coerceIn(1, totalSegments)
                }
            }
            hasDeterminateTotal -> {
                if (snapshot.totalSteps <= MAX_PROGRESS_SEGMENTS) {
                    snapshot.currentStepIndex.coerceIn(0, totalSegments)
                } else {
                    val ratio = snapshot.currentStepIndex.toDouble() / snapshot.totalSteps.toDouble()
                    (ratio * totalSegments).toInt().coerceIn(1, totalSegments)
                }
            }
            else -> 2
        }

        val portfolioSummary = buildPortfolioSummary(
            waitingCount = waitingCount,
            runningCount = runningCount,
            completedCount = completedCount,
            isChinese = isChinese,
        )

        val title = snapshot.cascadeTitle.ifBlank {
            snapshot.workspaceName.ifBlank { "Antigravity Agent" }
        }

        val localizedAction = localizeToolAction(
            rawAction = snapshot.activeToolAction,
            phase = snapshot.phase,
            isChinese = isChinese,
        )

        val staleTaskCount = (waitingCount + runningCount).coerceAtLeast(1)

        val subtitle = when {
            isStale -> if (isChinese) "后台未实时同步 · 点击查看最新进度" else "Not live in background · Tap to check"
            !snapshot.actionFeedback.isNullOrBlank() -> snapshot.actionFeedback!!
            snapshot.phase == LiveProgressPhase.RUNNING -> {
                val action = localizedAction.ifBlank { "${snapshot.workspaceName} · ${snapshot.hostName}" }
                if (portfolioSummary != null) "$portfolioSummary · $action" else action
            }

            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> {
                val prompt = snapshot.pendingApprovalCommand?.takeIf { it.isNotBlank() }
                    ?: localizedAction.ifBlank {
                        if (isChinese) "等待你的确认 · ${snapshot.workspaceName}" else "Approval required · ${snapshot.workspaceName}"
                    }
                if (portfolioSummary != null && (waitingCount > 1 || runningCount > 0 || completedCount > 0)) {
                    "$portfolioSummary · $prompt"
                } else {
                    prompt
                }
            }

            else ->
                if (completedCount > 1) {
                    if (isChinese) "已完成 $completedCount 项任务 · ${snapshot.hostName}" else "$completedCount tasks done on ${snapshot.hostName}"
                } else if (snapshot.additions == 0 && snapshot.deletions == 0) {
                    if (isChinese) "已完成 · ${snapshot.hostName}" else "Completed on ${snapshot.hostName}"
                } else {
                    if (isChinese) {
                        "已完成 · ${snapshot.hostName} · +${snapshot.additions} -${snapshot.deletions}"
                    } else {
                        "Completed on ${snapshot.hostName} · +${snapshot.additions} -${snapshot.deletions}"
                    }
                }
        }

        val shortCriticalText = when {
            isStale -> if (isChinese) {
                "$staleTaskCount 任务"
            } else if (staleTaskCount == 1) {
                "1 task"
            } else {
                "$staleTaskCount tasks"
            }
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL ->
                if (waitingCount > 1) {
                    if (isChinese) "待确认 $waitingCount" else "$waitingCount Approve"
                } else {
                    if (isChinese) "待确认" else "Approve"
                }

            snapshot.phase == LiveProgressPhase.RUNNING -> when {
                completedCount > 0 -> {
                    val batchTotal = completedCount + runningCount
                    if (isChinese) "完成 $completedCount/$batchTotal" else "$completedCount/$batchTotal done"
                }
                hasDeterminateTotal -> "${snapshot.currentStepIndex}/${snapshot.totalSteps}"
                runningCount > 1 -> if (isChinese) "运行 $runningCount" else "$runningCount running"
                else -> if (isChinese) "运行中" else "Running"
            }

            else -> when {
                completedCount > 1 -> if (isChinese) "完成 $completedCount" else "$completedCount done"
                snapshot.additions == 0 && snapshot.deletions == 0 -> if (isChinese) "已完成" else "Done"
                else -> "+${snapshot.additions} -${snapshot.deletions}"
            }
        }

        return LiveUpdateRenderSpec(
            cascadeId = snapshot.cascadeId,
            title = title,
            subtitle = subtitle,
            shortCriticalText = shortCriticalText,
            totalSegments = totalSegments,
            completedSegments = completedSegments,
            requestPromotedOngoing = !isStale,
            usesCustomRemoteViews = false,
            isColorized = false,
            requiresBiometricApprovalAction = !isStale && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL,
            hasDenyAction = !isStale && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL,
            hasStopAction = !isStale && snapshot.phase == LiveProgressPhase.RUNNING,
            isStale = isStale,
        )
    }

    private fun localizeToolAction(
        rawAction: String,
        phase: LiveProgressPhase,
        isChinese: Boolean,
    ): String {
        val trimmed = rawAction.trim()
        if (!isChinese) return trimmed
        val lower = trimmed.lowercase()
        if (trimmed.isEmpty() || lower == "running" || lower == "working..." || lower == "in progress") {
            return when (phase) {
                LiveProgressPhase.WAITING_APPROVAL -> "等待你的确认"
                LiveProgressPhase.COMPLETED -> "任务已完成"
                LiveProgressPhase.RUNNING -> "任务执行中..."
            }
        }
        return when (lower) {
            "needs your confirmation", "waiting for approval", "waiting for your confirmation" -> "等待你的确认"
            "completed", "done" -> "任务已完成"
            "idle" -> "空闲"
            else -> trimmed
        }
    }

    private fun buildPortfolioSummary(
        waitingCount: Int,
        runningCount: Int,
        completedCount: Int,
        isChinese: Boolean,
    ): String? {
        val parts = mutableListOf<String>()
        if (waitingCount > 0) parts += if (isChinese) "待确认 $waitingCount" else "$waitingCount waiting"
        if (runningCount > 0) parts += if (isChinese) "进行中 $runningCount" else "$runningCount running"
        if (completedCount > 0) parts += if (isChinese) "已完成 $completedCount" else "$completedCount done"
        val total = waitingCount + runningCount + completedCount
        if (total <= 1 && completedCount == 0) return null
        return parts.joinToString(" · ").ifEmpty { null }
    }

    fun buildNotification(
        context: Context,
        snapshot: LiveProgressSnapshot,
        contentIntent: PendingIntent? = null,
        approveIntent: PendingIntent? = null,
        denyIntent: PendingIntent? = null,
        stopIntent: PendingIntent? = null,
        dismissIntent: PendingIntent? = null,
        isChineseOverride: Boolean? = null,
    ): Notification {
        runCatching { ensureChannels(context) }

        val isChinese = isChineseOverride ?: java.util.Locale.getDefault().language.lowercase().startsWith("zh")
        val spec = buildRenderSpec(snapshot, isChinese = isChinese)
        val channelId = if (!spec.isStale && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL) {
            CHANNEL_WAITING_ALERTS
        } else {
            CHANNEL_LIVE_PROGRESS
        }

        val accentColor = when {
            spec.isStale -> COLOR_STALE
            snapshot.phase == LiveProgressPhase.WAITING_APPROVAL -> COLOR_WAITING
            snapshot.phase == LiveProgressPhase.COMPLETED -> COLOR_DONE
            else -> COLOR_RUNNING
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_brand)
            .setColor(accentColor)
            .setContentTitle(spec.title)
            .setContentText(spec.subtitle)
            .setSubText("${snapshot.workspaceName} · ${snapshot.hostName}")
            .setOngoing(!spec.isStale && snapshot.phase != LiveProgressPhase.COMPLETED)
            .setOnlyAlertOnce(spec.isStale || snapshot.phase != LiveProgressPhase.WAITING_APPROVAL)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColorized(false)
            .setRequestPromotedOngoing(spec.requestPromotedOngoing)
            .setShortCriticalText(spec.shortCriticalText)

        if (!spec.isStale && snapshot.phase == LiveProgressPhase.RUNNING && snapshot.startedAtEpochMs > 0L) {
            builder.setWhen(snapshot.startedAtEpochMs)
            builder.setUsesChronometer(true)
        } else {
            builder.setUsesChronometer(false)
        }

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        if (dismissIntent != null) {
            builder.setDeleteIntent(dismissIntent)
        }

        if (Build.VERSION.SDK_INT >= 36) {
            val segments = (0 until spec.totalSegments).map { index ->
                val segmentColor = when {
                    snapshot.phase == LiveProgressPhase.COMPLETED -> COLOR_DONE
                    index < spec.completedSegments ->
                        if (snapshot.completedTaskCount > 0 && snapshot.phase == LiveProgressPhase.RUNNING) {
                            COLOR_DONE
                        } else {
                            COLOR_RUNNING
                        }
                    index == spec.completedSegments && snapshot.phase == LiveProgressPhase.WAITING_APPROVAL ->
                        COLOR_WAITING
                    else -> COLOR_TRACK
                }
                NotificationCompat.ProgressStyle.Segment(SEGMENT_UNIT)
                    .setColor(segmentColor)
            }
            val progressStyle = NotificationCompat.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressSegments(segments)
                .setProgress(spec.completedSegments * SEGMENT_UNIT)
            builder.setStyle(progressStyle)
        } else {
            val isIndeterminate = snapshot.phase == LiveProgressPhase.RUNNING &&
                snapshot.totalSteps <= 0 &&
                snapshot.completedTaskCount == 0
            if (isIndeterminate) {
                builder.setProgress(0, 0, true)
            } else {
                builder.setProgress(spec.totalSegments, spec.completedSegments, false)
            }
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(spec.title)
                    .bigText(spec.subtitle),
            )
        }

        if (spec.requiresBiometricApprovalAction && approveIntent != null) {
            builder.addAction(
                android.R.drawable.ic_lock_lock,
                if (isChinese) "确认" else "Allow",
                approveIntent,
            )
        }
        if (spec.hasDenyAction && denyIntent != null) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isChinese) "拒绝" else "Deny",
                denyIntent,
            )
        }
        if (spec.hasStopAction && stopIntent != null) {
            builder.addAction(
                android.R.drawable.ic_media_pause,
                if (isChinese) "停止" else "Stop",
                stopIntent,
            )
        }

        return builder.build()
    }

    /**
     * Suppresses completion/cancellation alerts whenever a turn was manually cancelled by the user
     * (matching Desktop v2.22+ and iOS behavior), while alerting on waiting approval gates, errors,
     * and natural completion transitions.
     */
    fun shouldNotifyOnStatusTransition(
        previousStatus: CortexStepStatus,
        nextStatus: CortexStepStatus,
        wasManuallyCancelled: Boolean,
        notificationsEnabled: Boolean = true,
        suppressManualStopNotification: Boolean = true,
    ): Boolean = NotificationTransitionPolicy.shouldNotify(
        previousStatus = previousStatus,
        newStatus = nextStatus,
        wasManuallyCancelled = wasManuallyCancelled,
        notificationsEnabled = notificationsEnabled,
        suppressManualStopNotification = suppressManualStopNotification,
    )
}
