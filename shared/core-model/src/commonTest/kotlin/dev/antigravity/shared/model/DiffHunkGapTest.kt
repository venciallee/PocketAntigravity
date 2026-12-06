package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DiffHunkGapTest {

    @Test
    fun firstHunkHidesLinesAboveIt() {
        assertEquals(17, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -18,9 +18,27 @@ Allow", previousHeader = null))
        assertEquals(0, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -1,4 +1,6 @@", previousHeader = null))
        assertEquals(0, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -0,0 +1,5 @@", previousHeader = null), "New file")
        assertEquals(0, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -1,5 +0,0 @@", previousHeader = null), "Deleted file")
    }

    @Test
    fun gapBetweenHunksUsesTheNewFileRanges() {
        assertEquals(31, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -58,6 +76,9 @@ bucketFor", "@@ -18,9 +18,27 @@ Allow"))
        // Pure insertion (`+6,2` after old line 5) and omitted counts (`-10 +12`).
        assertEquals(4, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -10 +12 @@", "@@ -5,0 +6,2 @@"))
        // Pure deletion: the new side is empty and sits after line 4.
        assertEquals(3, FilePatchDiff.hiddenLineCountBeforeHunk("@@ -10,1 +8,1 @@", "@@ -5,2 +4,0 @@"))
    }

    @Test
    fun unparseableOrOutOfOrderHunksFallBackToRawHeader() {
        assertNull(FilePatchDiff.hiddenLineCountBeforeHunk("@@ Allow", previousHeader = null))
        assertNull(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -5,2 +5,2 @@", "not a header"))
        assertNull(FilePatchDiff.hiddenLineCountBeforeHunk("@@ -5,2 +5,2 @@", "@@ -40,3 +40,3 @@"), "Out of order")
    }

    @Test
    fun countsAreKeyedByHunkLineId() {
        val lines = FilePatchDiff.parseUnifiedDiffLines(
            listOf(
                "@@ -18,3 +18,4 @@ Allow",
                " type bucket struct {",
                "+    mu sync.Mutex",
                " }",
                " ",
                "@@ -30,2 +31,2 @@",
                "-const ttl = 5",
                "+const ttl = cfg.TTL",
                "@@ broken",
            ),
        )
        val counts = FilePatchDiff.hiddenLineCountsByHunkLineId(lines)
        assertEquals(mapOf(0 to 17, 5 to 9), counts)
    }
}
