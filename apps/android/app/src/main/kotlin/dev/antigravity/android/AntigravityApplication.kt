package dev.antigravity.android

import android.app.Application
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Android [Application] entrypoint initializing [AppGraph], Android 16 notification channels,
 * and offline projection cache hydration.
 */
class AntigravityApplication : Application() {

    override fun onCreate() {
        AntigravityPerfTrace.trace(AntigravityPerfTrace.SECTION_APP_LAUNCH_INIT) {
            super.onCreate()
            AppGraph.init(this)
            val coordinator = AppGraph.coordinator(this)
            AndroidNotificationDispatcher.startObserving(this, coordinator)
            AppGraph.appScope.launch(Dispatchers.Default) {
                try {
                    AndroidLiveUpdateBuilder.ensureChannels(this@AntigravityApplication)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort notification channel setup off the main startup thread.
                }
            }
            AppGraph.appScope.launch {
                try {
                    coordinator.hydrateOfflineCache()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort offline cache hydration.
                }
                if (!coordinator.isVerificationMode) {
                    try {
                        coordinator.restoreSavedSession()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Handshake failure is reflected in ConnectionState; never crash startup.
                    }
                }
            }
        }
    }
}
