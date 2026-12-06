package dev.antigravity.android.ui.home

import androidx.compose.runtime.Immutable

/**
 * Top-level sections in the Android sidebar drawer that support sticky headers while scrolling.
 */
enum class DrawerStickySectionKind {
    PINNED,
    PROJECTS,
    RECENTS,
}

@Immutable
data class DrawerStickySectionRange(
    val kind: DrawerStickySectionKind,
    val headerIndex: Int,
    val endIndexInclusive: Int,
)

@Immutable
data class DrawerStickyProjectRange(
    val projectId: String,
    val section: DrawerStickySectionKind,
    val isPinnedGroup: Boolean,
    val nestedUnderRuntime: Boolean,
    val headerIndex: Int,
    val endIndexInclusive: Int,
)

@Immutable
data class DrawerStickyIndexMap(
    val sections: List<DrawerStickySectionRange>,
    val projects: List<DrawerStickyProjectRange>,
)

@Immutable
data class DrawerVisibleItemMetric(
    val index: Int,
    val offset: Int,
    val size: Int,
)

@Immutable
data class DrawerStickyState(
    val activeSection: DrawerStickySectionKind?,
    val tier1HeightPx: Int,
    val tier1OffsetYPx: Int,
    val activeProject: DrawerStickyProjectRange?,
    val tier2HeightPx: Int,
    val tier2OffsetYPx: Int,
) {
    val isVisible: Boolean
        get() = activeSection != null

    companion object {
        val None = DrawerStickyState(
            activeSection = null,
            tier1HeightPx = 0,
            tier1OffsetYPx = 0,
            activeProject = null,
            tier2HeightPx = 0,
            tier2OffsetYPx = 0,
        )
    }
}

/**
 * Pure geometric resolver for Android 2-tier sticky sidebar drawer headers:
 * - Tier 1: `Pinned`, `Projects` / `Conversations`, or `Recents`
 * - Tier 2: Active expanded project header nested below Tier 1 while scrolling its conversations
 */
fun resolveDrawerStickyState(
    indexMap: DrawerStickyIndexMap,
    firstVisibleIndex: Int,
    firstVisibleScrollOffset: Int,
    visibleItems: List<DrawerVisibleItemMetric>,
    cachedSectionHeaderHeightsPx: Map<DrawerStickySectionKind, Int>,
    cachedProjectHeaderHeightsPx: Map<String, Int>,
): DrawerStickyState {
    if (indexMap.sections.isEmpty() || visibleItems.isEmpty()) {
        return DrawerStickyState.None
    }

    val visibleByIndex = visibleItems.associateBy { it.index }

    val activeSection = indexMap.sections.lastOrNull { section ->
        val started = firstVisibleIndex > section.headerIndex ||
            (firstVisibleIndex == section.headerIndex && firstVisibleScrollOffset > 0)
        started && firstVisibleIndex <= section.endIndexInclusive
    } ?: return DrawerStickyState.None

    val tier1HeightPx = (
        cachedSectionHeaderHeightsPx[activeSection.kind]
            ?: visibleByIndex[activeSection.headerIndex]?.size
            ?: 0
        ).coerceAtLeast(0)

    val nextSection = indexMap.sections.firstOrNull { it.headerIndex > activeSection.headerIndex }
    val nextSectionMetric = nextSection?.let { visibleByIndex[it.headerIndex] }
    val tier1OffsetYPx = if (
        nextSectionMetric != null &&
        tier1HeightPx > 0 &&
        nextSectionMetric.offset < tier1HeightPx
    ) {
        (nextSectionMetric.offset - tier1HeightPx).coerceIn(-tier1HeightPx, 0)
    } else {
        0
    }

    var activeProject: DrawerStickyProjectRange? = null
    var tier2HeightPx = 0
    var tier2OffsetYPx = 0

    if (activeSection.kind == DrawerStickySectionKind.PINNED ||
        activeSection.kind == DrawerStickySectionKind.PROJECTS
    ) {
        val matchedProject = indexMap.projects.firstOrNull { project ->
            if (project.section != activeSection.kind) return@firstOrNull false
            val headerMetric = visibleByIndex[project.headerIndex]
            val headerCrossed = project.headerIndex < firstVisibleIndex ||
                (headerMetric != null && headerMetric.offset < tier1HeightPx)
            if (!headerCrossed) return@firstOrNull false

            val lastMetric = visibleByIndex[project.endIndexInclusive]
            if (lastMetric != null) {
                (lastMetric.offset + lastMetric.size) > tier1HeightPx
            } else {
                project.endIndexInclusive >= firstVisibleIndex
            }
        }

        if (matchedProject != null) {
            activeProject = matchedProject
            val headerMetric = visibleByIndex[matchedProject.headerIndex]
            tier2HeightPx = (
                cachedProjectHeaderHeightsPx[matchedProject.projectId]
                    ?: headerMetric?.size
                    ?: 0
                ).coerceAtLeast(0)
            val lastMetric = visibleByIndex[matchedProject.endIndexInclusive]
            if (lastMetric != null && tier2HeightPx > 0) {
                val projectBottomY = lastMetric.offset + lastMetric.size
                val pushThreshold = tier1HeightPx + tier2HeightPx
                tier2OffsetYPx = if (projectBottomY < pushThreshold) {
                    (projectBottomY - pushThreshold).coerceIn(-tier2HeightPx, 0)
                } else {
                    0
                }
            }
        }
    }

    return DrawerStickyState(
        activeSection = activeSection.kind,
        tier1HeightPx = tier1HeightPx,
        tier1OffsetYPx = tier1OffsetYPx,
        activeProject = activeProject,
        tier2HeightPx = tier2HeightPx,
        tier2OffsetYPx = tier2OffsetYPx,
    )
}
