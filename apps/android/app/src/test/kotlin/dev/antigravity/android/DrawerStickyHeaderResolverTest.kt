package dev.antigravity.android

import dev.antigravity.android.ui.home.DrawerStickyIndexMap
import dev.antigravity.android.ui.home.DrawerStickyProjectRange
import dev.antigravity.android.ui.home.DrawerStickySectionKind
import dev.antigravity.android.ui.home.DrawerStickySectionRange
import dev.antigravity.android.ui.home.DrawerStickyState
import dev.antigravity.android.ui.home.DrawerVisibleItemMetric
import dev.antigravity.android.ui.home.resolveDrawerStickyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerStickyHeaderResolverTest {

    private val sampleMap = DrawerStickyIndexMap(
        sections = listOf(
            DrawerStickySectionRange(DrawerStickySectionKind.PINNED, headerIndex = 0, endIndexInclusive = 10),
            DrawerStickySectionRange(DrawerStickySectionKind.PROJECTS, headerIndex = 11, endIndexInclusive = 30),
            DrawerStickySectionRange(DrawerStickySectionKind.RECENTS, headerIndex = 31, endIndexInclusive = 40),
        ),
        projects = listOf(
            DrawerStickyProjectRange(
                projectId = "pinned-lib",
                section = DrawerStickySectionKind.PINNED,
                isPinnedGroup = true,
                nestedUnderRuntime = false,
                headerIndex = 5,
                endIndexInclusive = 9,
            ),
            DrawerStickyProjectRange(
                projectId = "demo-app",
                section = DrawerStickySectionKind.PROJECTS,
                isPinnedGroup = false,
                nestedUnderRuntime = false,
                headerIndex = 12,
                endIndexInclusive = 20,
            ),
            DrawerStickyProjectRange(
                projectId = "sample-svc",
                section = DrawerStickySectionKind.PROJECTS,
                isPinnedGroup = false,
                nestedUnderRuntime = false,
                headerIndex = 21,
                endIndexInclusive = 29,
            ),
        ),
    )

    @Test
    fun returnsNoneAtRestPositionZero() {
        val state = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 0,
            firstVisibleScrollOffset = 0,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 0, offset = 0, size = 80),
                DrawerVisibleItemMetric(index = 1, offset = 80, size = 100),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PINNED to 80),
            cachedProjectHeaderHeightsPx = emptyMap(),
        )
        assertEquals(DrawerStickyState.None, state)
        assertFalse(state.isVisible)
    }

    @Test
    fun pinsPinnedSectionAndPinnedProjectInTwoTiers() {
        val pinnedOnly = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 2,
            firstVisibleScrollOffset = 20,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 2, offset = -20, size = 100),
                DrawerVisibleItemMetric(index = 5, offset = 280, size = 90),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PINNED to 80),
            cachedProjectHeaderHeightsPx = mapOf("pinned-lib" to 90),
        )
        assertEquals(DrawerStickySectionKind.PINNED, pinnedOnly.activeSection)
        assertEquals(0, pinnedOnly.tier1OffsetYPx)
        assertNull(pinnedOnly.activeProject)

        val pinnedWithProject = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 6,
            firstVisibleScrollOffset = 10,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 6, offset = -10, size = 100),
                DrawerVisibleItemMetric(index = 9, offset = 290, size = 100),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PINNED to 80),
            cachedProjectHeaderHeightsPx = mapOf("pinned-lib" to 90),
        )
        assertEquals(DrawerStickySectionKind.PINNED, pinnedWithProject.activeSection)
        assertEquals("pinned-lib", pinnedWithProject.activeProject?.projectId)
        assertEquals(0, pinnedWithProject.tier2OffsetYPx)
    }

    @Test
    fun pinsProjectsAndActiveProjectWithSmoothPushOut() {
        // Inside demo-app -> Projects + demo-app both pinned
        val insideDemo = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 15,
            firstVisibleScrollOffset = 0,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 15, offset = 0, size = 100),
                DrawerVisibleItemMetric(index = 20, offset = 500, size = 100),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PROJECTS to 100),
            cachedProjectHeaderHeightsPx = mapOf("demo-app" to 90),
        )
        assertEquals(DrawerStickySectionKind.PROJECTS, insideDemo.activeSection)
        assertEquals(0, insideDemo.tier1OffsetYPx)
        assertEquals("demo-app", insideDemo.activeProject?.projectId)
        assertEquals(0, insideDemo.tier2OffsetYPx)

        // End of demo-app (last item bottom = 150 < 100 + 90 = 190) -> pushes Tier 2 up by -40px
        val pushingDemoOut = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 20,
            firstVisibleScrollOffset = 0,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 20, offset = 50, size = 100),
                DrawerVisibleItemMetric(index = 21, offset = 150, size = 90),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PROJECTS to 100),
            cachedProjectHeaderHeightsPx = mapOf("demo-app" to 90, "sample-svc" to 90),
        )
        assertEquals(DrawerStickySectionKind.PROJECTS, pushingDemoOut.activeSection)
        assertEquals(0, pushingDemoOut.tier1OffsetYPx)
        assertEquals("demo-app", pushingDemoOut.activeProject?.projectId)
        assertEquals(-40, pushingDemoOut.tier2OffsetYPx)

        // Recents pushes Projects up when next section header enters [0, tier1HeightPx)
        val pushingProjectsOut = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 30,
            firstVisibleScrollOffset = 0,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 30, offset = 0, size = 60),
                DrawerVisibleItemMetric(index = 31, offset = 60, size = 90),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.PROJECTS to 100, DrawerStickySectionKind.RECENTS to 90),
            cachedProjectHeaderHeightsPx = emptyMap(),
        )
        assertEquals(DrawerStickySectionKind.PROJECTS, pushingProjectsOut.activeSection)
        assertEquals(-40, pushingProjectsOut.tier1OffsetYPx)
        assertNull(pushingProjectsOut.activeProject)
    }

    @Test
    fun pinsRecentsOnceScrolledPastRecentsHeader() {
        val insideRecents = resolveDrawerStickyState(
            indexMap = sampleMap,
            firstVisibleIndex = 33,
            firstVisibleScrollOffset = 12,
            visibleItems = listOf(
                DrawerVisibleItemMetric(index = 33, offset = -12, size = 100),
                DrawerVisibleItemMetric(index = 34, offset = 88, size = 100),
            ),
            cachedSectionHeaderHeightsPx = mapOf(DrawerStickySectionKind.RECENTS to 90),
            cachedProjectHeaderHeightsPx = emptyMap(),
        )
        assertEquals(DrawerStickySectionKind.RECENTS, insideRecents.activeSection)
        assertEquals(0, insideRecents.tier1OffsetYPx)
        assertNull(insideRecents.activeProject)
    }
}
