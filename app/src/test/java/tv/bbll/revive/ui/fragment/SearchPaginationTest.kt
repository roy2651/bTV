package tv.bbll.revive.ui.fragment

import org.junit.Assert.*
import org.junit.Test

class SearchPaginationTest {
    @Test fun explicitBatchChangeSupersedesPrefetchAndIgnoresItsLateCallbacks() {
        val pages = PageRequests()
        val first = pages.begin(append = false, advanceOnRefresh = true)!!
        pages.accept(first, hasMore = true)
        val prefetch = pages.begin(append = true)!!
        val replacement = pages.begin(append = false, advanceOnRefresh = true)!!
        assertEquals(2, replacement.page)
        assertFalse(pages.accept(prefetch, hasMore = true))
        assertFalse(pages.fail(prefetch))
        assertTrue(pages.accept(replacement, hasMore = true))
        assertEquals(3, pages.begin(append = true)?.page)
    }

    @Test fun failedRefreshAfterLastPageDoesNotEnableAnImpossibleAppend() {
        val pages = PageRequests()
        pages.accept(pages.begin(append = false)!!, hasMore = false)
        val failed = pages.begin(append = false, advanceOnRefresh = true)!!
        pages.fail(failed)
        assertFalse(pages.canAppend)
        assertNull(pages.begin(append = true))
    }

    @Test fun recommendationRefreshAdvancesAfterScrollingAndRetriesTheFailedBatch() {
        val pages = PageRequests()
        fun changeBatch() = pages.begin(append = false, advanceOnRefresh = true)
        val first = changeBatch()!!
        assertEquals(1, first.page)
        assertNull(changeBatch())
        pages.accept(first, hasMore = true)
        val next = pages.begin(append = true)!!
        assertEquals(2, next.page)
        pages.accept(next, hasMore = true)
        val batch = changeBatch()!!
        assertEquals(3, batch.page)
        assertNull(changeBatch())
        pages.fail(batch)
        val retry = changeBatch()!!
        assertEquals(3, retry.page)
        pages.accept(retry, hasMore = true)
        assertEquals(4, pages.begin(append = true)?.page)
        pages.reset()
        assertEquals(1, changeBatch()?.page)
    }

    @Test fun failedCategoryChangeBlocksAppendUntilNewFirstPageSucceeds() {
        val pages = PageRequests()
        pages.accept(pages.begin(false)!!, hasMore = true)
        val oldAppend = pages.begin(true)!!
        val newCategory = pages.begin(false)!!
        assertFalse(pages.accept(oldAppend, hasMore = true))
        assertNull(pages.begin(true))
        assertTrue(pages.fail(newCategory))
        assertNull(pages.begin(true))
        val retry = pages.begin(false)!!
        assertEquals(1, retry.page)
        assertTrue(pages.accept(retry, hasMore = true))
        assertEquals(2, pages.begin(true)?.page)
    }

    @Test fun appendFailureRetriesSamePageAndLeavingSearchInvalidatesCallbacks() {
        val pages = PageRequests()
        pages.accept(pages.begin(false)!!, hasMore = true)
        val second = pages.begin(true)!!
        assertNull(pages.begin(true))
        pages.fail(second)
        val retry = pages.begin(true)!!
        assertEquals(2, retry.page)
        pages.reset()
        assertFalse(pages.accept(retry, hasMore = true))
        assertNull(pages.begin(true))
    }
}
