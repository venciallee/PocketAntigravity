package dev.antigravity.android

import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityPullToRefreshMetricsTest {

    @Test
    fun indicatorAlpha_isZeroBelowDeadZone_andFullWhenRefreshingOrPastRamp() {
        assertEquals(0f, AntigravityPullToRefreshMetrics.indicatorAlpha(0f, isRefreshing = false), 1e-4f)
        assertEquals(0f, AntigravityPullToRefreshMetrics.indicatorAlpha(0.08f, isRefreshing = false), 1e-4f)
        val mid = AntigravityPullToRefreshMetrics.indicatorAlpha(0.25f, isRefreshing = false)
        assertTrue("Expected intermediate alpha in (0, 1), got $mid", mid > 0f && mid < 1f)
        assertEquals(1f, AntigravityPullToRefreshMetrics.indicatorAlpha(0.5f, isRefreshing = false), 1e-4f)
        assertEquals(1f, AntigravityPullToRefreshMetrics.indicatorAlpha(0f, isRefreshing = true), 1e-4f)
    }

    @Test
    fun indicatorScale_rampsToOneAtThreshold_andExpressiveBoostsMoreOnOverPull() {
        assertEquals(0.72f, AntigravityPullToRefreshMetrics.indicatorScale(0f, isRefreshing = false, isExpressive = false), 1e-4f)
        assertEquals(1f, AntigravityPullToRefreshMetrics.indicatorScale(1f, isRefreshing = false, isExpressive = true), 1e-4f)
        assertEquals(1f, AntigravityPullToRefreshMetrics.indicatorScale(1f, isRefreshing = false, isExpressive = false), 1e-4f)

        val expressivePeak = AntigravityPullToRefreshMetrics.indicatorScale(1.35f, isRefreshing = false, isExpressive = true)
        val standardPeak = AntigravityPullToRefreshMetrics.indicatorScale(1.35f, isRefreshing = false, isExpressive = false)
        assertEquals(1.09f, expressivePeak, 1e-4f)
        assertEquals(1.04f, standardPeak, 1e-4f)
        assertTrue(expressivePeak > standardPeak)

        // While actively refreshing, scale settles back to 1.0 regardless of over-pull distance.
        assertEquals(1f, AntigravityPullToRefreshMetrics.indicatorScale(1.35f, isRefreshing = true, isExpressive = true), 1e-4f)
    }

    @Test
    fun pullArcSweepAndStartAngle_clampCleanly() {
        assertEquals(36f, AntigravityPullToRefreshMetrics.pullArcSweepDegrees(-0.2f), 1e-4f)
        assertEquals(280f, AntigravityPullToRefreshMetrics.pullArcSweepDegrees(1.5f), 1e-4f)

        assertEquals(-90f, AntigravityPullToRefreshMetrics.pullStartAngleDegrees(0f), 1e-4f)
        val atThreshold = AntigravityPullToRefreshMetrics.pullStartAngleDegrees(1f)
        assertEquals(120f, atThreshold, 1e-4f)
        val clampedOverPull = AntigravityPullToRefreshMetrics.pullStartAngleDegrees(2.0f)
        assertEquals(-90f + 1.35f * 210f, clampedOverPull, 1e-4f)
    }
}
