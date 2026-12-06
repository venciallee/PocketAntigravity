package dev.antigravity.android

import android.content.Context
import android.webkit.WebSettings
import dev.antigravity.android.core.platform.AndroidLiveCookieProvider
import dev.antigravity.android.core.platform.AndroidNetworkReachabilityMonitor
import dev.antigravity.android.core.platform.AndroidPowerStateProvider
import dev.antigravity.android.core.platform.AndroidPreferencesStore
import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.android.core.platform.AndroidSecretStore
import dev.antigravity.android.core.platform.BiometricApprovalController
import dev.antigravity.android.core.platform.CloudRelayCookieBridge
import dev.antigravity.android.core.platform.LiveUpdateDismissTracker
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.protocol.PlatformRelayUserAgentRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pure Kotlin application dependency graph wiring `:shared:core-domain` ([AntigravityCoreCoordinator])
 * to native Android platform ports in `:apps:android:core-platform`.
 */
object AppGraph {
    private val lock = Any()

    private val appExceptionHandler = CoroutineExceptionHandler { _, _ ->
        // Prevent uncaught background coroutine failures from terminating the Android process.
    }

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + appExceptionHandler)
    val dismissTracker: LiveUpdateDismissTracker = LiveUpdateDismissTracker()
    val biometricController: BiometricApprovalController = BiometricApprovalController()

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var coordinatorInstance: AntigravityCoreCoordinator? = null

    @Volatile
    private var secretStoreInstance: AndroidSecretStore? = null

    @Volatile
    private var preferencesStoreInstance: AndroidPreferencesStore? = null

    @Volatile
    private var projectionStorageInstance: AndroidProjectionStorage? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext != null && coordinatorInstance != null) return
        synchronized(lock) {
            if (appContext == null) {
                appContext = ctx
            }
            if (PlatformRelayUserAgentRegistry.overrideUserAgent.isNullOrBlank()) {
                PlatformRelayUserAgentRegistry.overrideUserAgent =
                    CloudRelayCookieBridge.defaultAndroidChromeUserAgent()
                appScope.launch(Dispatchers.IO) {
                    try {
                        // Defer Chromium WebView classloading past Frame 0 Compose inflation;
                        // defaultAndroidChromeUserAgent() already serves initial requests cleanly.
                        delay(1_500L)
                        val nativeUa = WebSettings.getDefaultUserAgent(ctx)
                        if (!nativeUa.isNullOrBlank()) {
                            PlatformRelayUserAgentRegistry.overrideUserAgent =
                                CloudRelayCookieBridge.sanitizeUserAgentForGoogleOAuth(nativeUa)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Keep non-blocking Android Chrome fallback User-Agent.
                    }
                }
            }
            if (coordinatorInstance == null) {
                val secrets = AndroidSecretStore(ctx).also { secretStoreInstance = it }
                val prefs = AndroidPreferencesStore(ctx).also { preferencesStoreInstance = it }
                val storage = AndroidProjectionStorage(ctx).also { projectionStorageInstance = it }
                val network = AndroidNetworkReachabilityMonitor(ctx)
                val power = AndroidPowerStateProvider(ctx)
                val liveCookies = AndroidLiveCookieProvider(ctx)

                coordinatorInstance = AntigravityCoreCoordinator(
                    secretStore = secrets,
                    networkMonitor = network,
                    powerStateProvider = power,
                    preferencesStore = prefs,
                    projectionStorage = storage,
                    scope = appScope,
                    liveCookieProvider = liveCookies,
                )
            }
        }
    }

    fun coordinator(context: Context): AntigravityCoreCoordinator {
        coordinatorInstance?.let { return it }
        init(context)
        return requireNotNull(coordinatorInstance)
    }

    fun secretStore(context: Context): AndroidSecretStore {
        secretStoreInstance?.let { return it }
        init(context)
        return requireNotNull(secretStoreInstance)
    }

    fun preferencesStore(context: Context): AndroidPreferencesStore {
        preferencesStoreInstance?.let { return it }
        init(context)
        return requireNotNull(preferencesStoreInstance)
    }

    fun projectionStorage(context: Context): AndroidProjectionStorage {
        projectionStorageInstance?.let { return it }
        init(context)
        return requireNotNull(projectionStorageInstance)
    }
}
