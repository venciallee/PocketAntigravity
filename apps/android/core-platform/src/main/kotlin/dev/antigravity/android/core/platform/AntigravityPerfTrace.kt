package dev.antigravity.android.core.platform

import android.os.Looper
import android.os.Trace
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight Android performance trace & test-only counter facade aligned with iOS
 * `AntigravityPerfSignpost` for Perfetto, Macrobenchmark, and deterministic JVM regression tests.
 *
 * Production overhead is bounded to a single `@Volatile` boolean check when [countersEnabled] is false.
 */
object AntigravityPerfTrace {
    const val SECTION_APP_LAUNCH_INIT = "app.launch.init"
    const val SECTION_APP_LAUNCH_ACTIVITY = "app.launch.activity"
    const val SECTION_APP_LAUNCH_TTFD = "app.launch.ttfd"
    const val SECTION_VOICE_MIC_START = "voice.mic.start"
    const val SECTION_DRAWER_DRAG = "drawer.drag.session"
    const val SECTION_NAV_TRANSITION = "nav.transition"
    const val SECTION_SHEET_PRESENT = "sheet.present"
    const val SECTION_CHAT_STREAM_FRAME = "chat.stream.frame"

    const val COUNTER_MAIN_THREAD_PREFS_READ = "startup.sharedprefs.main_thread_read"

    @Volatile
    var countersEnabled: Boolean = false

    private val counters = ConcurrentHashMap<String, AtomicInteger>()

    inline fun <T> trace(sectionName: String, block: () -> T): T {
        begin(sectionName)
        return try {
            block()
        } finally {
            end()
        }
    }

    fun begin(sectionName: String) {
        runCatching { Trace.beginSection(sectionName.take(127)) }
    }

    fun end() {
        runCatching { Trace.endSection() }
    }

    fun resetCounters() {
        counters.clear()
    }

    fun incrementCounter(name: String) {
        if (!countersEnabled) return
        counters.computeIfAbsent(name) { AtomicInteger(0) }.incrementAndGet()
    }

    fun counterValue(name: String): Int = counters[name]?.get() ?: 0

    fun snapshotCounters(): Map<String, Int> =
        counters.entries.associate { (k, v) -> k to v.get() }

    fun recordPreferencesReadIfMainThread() {
        if (!countersEnabled) return
        val onMainThread = runCatching {
            Looper.getMainLooper()?.thread === Thread.currentThread()
        }.getOrDefault(false)
        if (onMainThread) {
            incrementCounter(COUNTER_MAIN_THREAD_PREFS_READ)
        }
    }
}
