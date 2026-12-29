package tv.bbll.revive.ui.adapter

import org.junit.Assert.*
import org.junit.Test

class FeedRemovalsTest {
    private val a = FeedEntryId.History("live_1")
    private val b = FeedEntryId.History("archive_1")
    private val c = FeedEntryId.History("archive_2")
    private fun page() = listOf(a, b, c).map { MediaCardItem("同名", "", "", feedId = it) }

    @Test fun responsesInEitherOrderRemoveOnlyTheirOriginalBusinessIds() {
        for (order in listOf(listOf(a, b), listOf(b, a))) {
            val items = page().toMutableList()
            val operations = FeedRemovals()
            assertTrue(operations.begin(a))
            assertTrue(operations.begin(b))
            assertFalse(operations.begin(a))
            for (id in order) {
                operations.finish(id, success = true)
                assertTrue(items.removeById(id) >= 0)
                assertEquals(-1, items.removeById(id))
            }
            assertEquals(c, items.single().feedId)
        }
    }

    @Test fun refreshBetweenRemovalRequestsAndResponsesCannotRestoreRemovedItems() {
        val operations = FeedRemovals()
        operations.begin(a)
        operations.begin(b)
        operations.onRefreshStarted()
        assertFalse(operations.begin(a))
        operations.finish(a, success = true)
        operations.onRefreshStarted()
        val refreshed = operations.visibleItems(page().reversed()).toMutableList()
        operations.finish(b, success = true)
        assertEquals(1, refreshed.removeById(b))
        assertEquals(c, refreshed.single().feedId)
        assertEquals(c, operations.visibleItems(page()).single().feedId)
    }

    @Test fun failedOperationCanRetryAndOtherFoldersAreUnaffected() {
        val operations = FeedRemovals()
        val id = FeedEntryId.Favorite(10L, 100L, 2)
        operations.begin(id)
        operations.finish(id, success = false)
        assertTrue(operations.begin(id))
        operations.finish(id, success = true)
        val different = MediaCardItem("新收藏夹", "", "", feedId = id.copy(folderId = 11L))
        assertEquals(different, operations.visibleItems(listOf(different)).single())
    }
}
