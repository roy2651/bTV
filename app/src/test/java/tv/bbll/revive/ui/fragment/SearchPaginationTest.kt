package tv.bbll.revive.ui.fragment

import org.junit.Assert.*
import org.junit.Test

class SearchPaginationTest {
    @Test fun failedCategoryChangeBlocksAppendUntilNewFirstPageSucceeds() {
        val pages = SearchPagination()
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
        val pages = SearchPagination()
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
