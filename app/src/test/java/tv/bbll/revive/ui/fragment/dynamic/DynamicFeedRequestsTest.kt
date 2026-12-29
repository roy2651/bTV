package tv.bbll.revive.ui.fragment.dynamic

import org.junit.Assert.*
import org.junit.Test

class DynamicFeedRequestsTest {
    @Test fun lateAllFeedAppendDoesNotChangeSelectedUsersResultsOrCursor() {
        val requests = DynamicFeedRequests()
        val all = requests.start(null, false)!!
        assertTrue(requests.complete(all, true, 100))
        val append = requests.start(null, true)!!
        assertEquals(2, append.page)
        assertEquals(100L, append.offset)
        val user = requests.start("42", false)!!
        assertTrue(requests.complete(user, true))
        assertFalse(requests.complete(append, false, 200))
        val more = requests.start("42", true)!!
        assertEquals(2, more.page)
        assertNull(more.offset)
    }

    @Test fun staleFallbackAndFailureCannotEndNewRefreshEvenWithSameUid() {
        val requests = DynamicFeedRequests()
        val old = requests.start("42", false)!!
        val refresh = requests.start("42", false)!!
        assertFalse(requests.fail(old))
        assertFalse(requests.complete(old, true))
        assertTrue(requests.isCurrent(refresh))
        assertNull(requests.start("42", true))
        assertTrue(requests.fail(refresh))
        assertFalse(requests.isCurrent(refresh))
        assertNull(requests.start("42", true))
    }

    @Test fun failedAppendRetriesSamePageAndDestroyedViewRejectsCallbacks() {
        val requests = DynamicFeedRequests()
        assertTrue(requests.complete(requests.start(null, false)!!, true, 100))
        assertTrue(requests.fail(requests.start(null, true)!!))
        val retry = requests.start(null, true)!!
        assertEquals(2, retry.page)
        assertEquals(100L, retry.offset)
        requests.invalidate()
        assertFalse(requests.complete(retry, true, 200))
        assertFalse(requests.fail(retry))
    }
}
