package tv.bbll.revive.ui.adapter

import org.junit.Assert.assertEquals
import org.junit.Test

class CardCountTest {
    @Test fun retainsUnitsInLargeAndFractionalCounts() {
        assertEquals("2281万", compactCardCount("2281.9万"))
        assertEquals("153万", compactCardCount("153.0万"))
        assertEquals("1.2亿", compactCardCount("1.2亿"))
        assertEquals("8.5万", compactCardCount("8.5万"))
        assertEquals("9999", compactCardCount("9999"))
        assertEquals("", compactCardCount(""))
    }
}
