package dev.antigravity.android

import dev.antigravity.android.ui.chat.expandOlderChatTailWindow
import dev.antigravity.android.ui.chat.resolveChatTailWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTailWindowPolicyTest {

    @Test
    fun initialOpenSlicesLastPageAndAppendsNeverEvictTopItem() {
        val initialIds = (0 until 80).map { "item-$it" }
        val initial = resolveChatTailWindow(
            itemIds = initialIds,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(20, initial.hiddenPrefixCount)
        assertEquals("item-20", initial.nextAnchoredTopItemId)
        assertEquals(20, initial.nextAnchoredHiddenPrefixCount)
        assertFalse(initial.didBackfillHistoryPrepend)

        val afterSendIds = (0 until 96).map { "item-$it" }
        val afterSend = resolveChatTailWindow(
            itemIds = afterSendIds,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = initialIds.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(20, afterSend.hiddenPrefixCount)
        assertEquals("item-20", afterSend.nextAnchoredTopItemId)
        assertEquals(20, afterSend.nextAnchoredHiddenPrefixCount)
        assertFalse(afterSend.didBackfillHistoryPrepend)
    }

    @Test
    fun historyBackfillPrependReanchorsToTailAndFlagsBackfill() {
        val optimisticOnly = listOf("cas-1-80-user")
        val initial = resolveChatTailWindow(
            itemIds = optimisticOnly,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, initial.hiddenPrefixCount)
        assertEquals("cas-1-80-user", initial.nextAnchoredTopItemId)
        assertFalse(initial.didBackfillHistoryPrepend)

        val hydrated = (0 until 80).map { "cas-1-$it-assistant" } + "cas-1-80-user"
        val afterBackfill = resolveChatTailWindow(
            itemIds = hydrated,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = optimisticOnly.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertTrue(afterBackfill.didBackfillHistoryPrepend)
        assertEquals(21, afterBackfill.hiddenPrefixCount)
        assertEquals("cas-1-21-assistant", afterBackfill.nextAnchoredTopItemId)
    }

    @Test
    fun expandOlderPagePullsAnchorEarlierAndSurvivesTailAppends() {
        val ids = (0 until 140).map { "item-$it" }
        val (hidden1, anchor1) = expandOlderChatTailWindow(
            itemIds = ids,
            currentHiddenPrefixCount = 80,
            pageSize = 60,
        )
        assertEquals(20, hidden1)
        assertEquals("item-20", anchor1)

        val (hidden2, anchor2) = expandOlderChatTailWindow(
            itemIds = ids,
            currentHiddenPrefixCount = hidden1,
            pageSize = 60,
        )
        assertEquals(0, hidden2)
        assertEquals("item-0", anchor2)

        val afterAppend = resolveChatTailWindow(
            itemIds = ids + listOf("item-140", "item-141"),
            anchoredTopItemId = anchor2,
            anchoredHiddenPrefixCount = hidden2,
            previousTotalCount = ids.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, afterAppend.hiddenPrefixCount)
        assertEquals("item-0", afterAppend.nextAnchoredTopItemId)
    }

    @Test
    fun revertShrinkingListReanchorsGracefully() {
        val fullIds = (0 until 90).map { "item-$it" }
        val revertedIds = (0 until 25).map { "item-$it" }
        val resolved = resolveChatTailWindow(
            itemIds = revertedIds,
            anchoredTopItemId = "item-30",
            anchoredHiddenPrefixCount = 30,
            previousTotalCount = fullIds.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, resolved.hiddenPrefixCount)
        assertEquals("item-0", resolved.nextAnchoredTopItemId)
        assertFalse(resolved.didBackfillHistoryPrepend)
    }

    @Test
    fun historyBackfillAbovePopulatedViewportPreservesAnchorWithoutJump() {
        val partialTail = (40 until 80).map { "item-$it" }
        val initial = resolveChatTailWindow(
            itemIds = partialTail,
            anchoredTopItemId = null,
            anchoredHiddenPrefixCount = 0,
            previousTotalCount = 0,
            pageSize = 60,
            disableWindowing = false,
        )
        assertEquals(0, initial.hiddenPrefixCount)
        assertEquals("item-40", initial.nextAnchoredTopItemId)

        val fullHistory = (0 until 80).map { "item-$it" }
        val afterBackfill = resolveChatTailWindow(
            itemIds = fullHistory,
            anchoredTopItemId = initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount = initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount = partialTail.size,
            pageSize = 60,
            disableWindowing = false,
        )
        assertFalse(afterBackfill.didBackfillHistoryPrepend)
        assertEquals(40, afterBackfill.hiddenPrefixCount)
        assertEquals("item-40", afterBackfill.nextAnchoredTopItemId)
    }
}
