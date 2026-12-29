package tv.bbll.revive.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryStoreTest {

    @Test
    fun parseSerializeAndRecord_preserveOrderAndLimit() {
        val history = SearchHistoryStore.parse("""["  kotlin ","android",""]""")
        assertEquals(listOf("kotlin", "android"), history)

        assertFalse(SearchHistoryStore.record(history, "   "))
        assertTrue(SearchHistoryStore.record(history, "android"))
        assertEquals(listOf("android", "kotlin"), history)

        for (i in 1..25) {
            SearchHistoryStore.record(history, "kw$i")
        }
        assertEquals(SearchHistoryStore.MAX_HISTORY_SIZE, history.size)
        assertEquals("kw25", history.first())

        val json = SearchHistoryStore.serialize(history)
        assertEquals(history, SearchHistoryStore.parse(json))
    }

    @Test
    fun parse_handlesMalformedJsonGracefully() {
        assertTrue(SearchHistoryStore.parse("not-json").isEmpty())
        assertTrue(SearchHistoryStore.parse("{}").isEmpty())
        assertTrue(SearchHistoryStore.parse("").isEmpty())
    }
}
