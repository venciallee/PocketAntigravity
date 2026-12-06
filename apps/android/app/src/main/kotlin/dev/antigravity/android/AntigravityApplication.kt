package dev.antigravity.android

import android.app.Application
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher

/**
 * Android [Application] entrypoint kicking off off-main-thread [AppGraph] prewarming,
 * notification observers, notification channel setup, and offline projection hydration
 * with zero Frame 0 blocking.
 */
class AntigravityApplication : Application() {

    override fun onCreate() {
        AntigravityPerfTrace.trace(AntigravityPerfTrace.SECTION_APP_LAUNCH_INIT) {
            super.onCreate()
            AppGraph.prewarmAsync(this) { coordinator ->
                AndroidNotificationDispatcher.startObserving(this, coordinator)
            }
        }
    }
}
