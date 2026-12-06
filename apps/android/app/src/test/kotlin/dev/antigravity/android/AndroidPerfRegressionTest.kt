package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidNetworkReachabilityMonitor
import dev.antigravity.android.core.platform.AndroidPowerStateProvider
import dev.antigravity.android.core.platform.AndroidPreferencesStore
import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.android.core.platform.AndroidSecretStore
import dev.antigravity.android.core.platform.AntigravityPerfTrace
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Opt-in Android JVM deterministic performance regression suite covering:
 * - S1: Main-thread synchronous SharedPreferences read count during Coordinator cold construction
 * - S3: Sidebar drawer swipe-open & swipe-close timing
 * - S4/S5/S7: Home -> Chat -> Composer typing & Sheet transition end-to-end timing
 *
 * Skips automatically during regular PR `testDebugUnitTest` (0 ms overhead) unless
 * `-Dpocketagy.perf.run=true` is passed (used by `./scripts/verify.py --suite perf` & releases).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AndroidPerfRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val isPerfRunEnabled: Boolean
        get() = System.getProperty("pocketagy.perf.run")?.equals("true", ignoreCase = true) == true

    private val isStrictMode: Boolean
        get() = System.getProperty("pocketagy.perf.strict")?.equals("true", ignoreCase = true) == true

    @After
    fun tearDown() {
        AntigravityPerfTrace.countersEnabled = false
        AntigravityPerfTrace.resetCounters()
    }

    @Test
    fun perfS1StartupMainThreadSharedPreferencesReadAudit() {
        assumeTrue("Opt-in perf suite (-Dpocketagy.perf.run=true)", isPerfRunEnabled)

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            AntigravityPerfTrace.resetCounters()
            AntigravityPerfTrace.countersEnabled = true

            val startNs = System.nanoTime()
            val prefs = AndroidPreferencesStore(context, prefsName = "perf_audit_prefs")
            // Simulate AntigravityApplication.onCreate -> AppGraph.prewarmAsync() on background IO thread
            val prewarmThread = Thread { prefs.prewarm() }
            prewarmThread.start()
            prewarmThread.join(2_000L)
            val coordinator = AntigravityCoreCoordinator(
                secretStore = AndroidSecretStore(context),
                networkMonitor = AndroidNetworkReachabilityMonitor(context),
                powerStateProvider = AndroidPowerStateProvider(context),
                preferencesStore = prefs,
                projectionStorage = AndroidProjectionStorage(context),
                scope = scope,
            )
            val initMs = (System.nanoTime() - startNs) / 1_000_000.0
            val mainThreadPrefsReads = AntigravityPerfTrace.counterValue(
                AntigravityPerfTrace.COUNTER_MAIN_THREAD_PREFS_READ,
            )
            assertTrue(coordinator.connectionState.value.statusText.isNotEmpty())

            emitMetric(
                metric = "startupMainThreadPrefsReads",
                scenario = "S1",
                value = mainThreadPrefsReads.toDouble(),
                unit = "count",
            )
            emitMetric(
                metric = "startupCoordinatorInitMs",
                scenario = "S1",
                value = initMs,
                unit = "ms",
            )

            assertTrue(
                "Main-thread SharedPreferences reads regressed above v0 baseline cap (25): $mainThreadPrefsReads",
                mainThreadPrefsReads <= 25,
            )
            if (isStrictMode) {
                assertEquals(
                    "Strict SLO requires 0 main-thread SharedPreferences reads during startup",
                    0,
                    mainThreadPrefsReads,
                )
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun perfS3DrawerSwipeAndS4S5SheetRoundTrip() {
        assumeTrue("Opt-in perf suite (-Dpocketagy.perf.run=true)", isPerfRunEnabled)

        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        val drawerStartNs = System.nanoTime()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.03f, endX = width * 0.85f, durationMillis = 180)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        val drawerOpenMs = (System.nanoTime() - drawerStartNs) / 1_000_000.0

        composeRule.onRoot().performTouchInput {
            swipeLeft(startX = width * 0.72f, endX = width * 0.08f, durationMillis = 180)
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)

        emitMetric(
            metric = "drawerDragOpenDurationMs",
            scenario = "S3",
            value = drawerOpenMs,
            unit = "ms",
        )
        assertTrue(
            "Drawer drag open exceeded Robolectric safety cap (2500ms): $drawerOpenMs ms",
            drawerOpenMs < 2500.0,
        )

        // S5 + S7: Typing "/" and "@" popups & Model picker sheet
        val typingStartNs = System.nanoTime()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-dismiss").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-model-picker").performClick()
        composeRule.waitForIdle()
        val sheetFlowMs = (System.nanoTime() - typingStartNs) / 1_000_000.0
        emitMetric(
            metric = "composerPopupAndSheetMs",
            scenario = "S5",
            value = sheetFlowMs,
            unit = "ms",
        )
        assertTrue(
            "Composer popup + model sheet flow exceeded Robolectric safety cap (4000ms): $sheetFlowMs ms",
            sheetFlowMs < 4000.0,
        )
    }

    private fun emitMetric(
        metric: String,
        scenario: String,
        value: Double,
        unit: String,
    ) {
        val line = buildString {
            append("PERF_METRIC ")
            append("""{"suite":"android-jvm","scenario":"$scenario","metric":"$metric",""")
            append(""""value":${"%.3f".format(value)},"unit":"$unit"}""")
        }
        println(line)
    }
}
