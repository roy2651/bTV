package tv.bbll.revive.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveQualityMenuTest {
    @Test fun onlyRoomTiersAndActualQualityAreOffered() {
        val options = LiveQualityMenu.options(setOf(250, 400, 10000), 250)
        assertEquals(listOf("原画", "蓝光", "超清"), options.map(LiveQualityMenu::label))
        assertEquals(listOf(250, 80), LiveQualityMenu.options(setOf(250), 80))
    }

    @Test fun failureOrLegacyResponseStillOffersRetryAndLowerQualities() {
        assertEquals(listOf(10000, 400, 250, 150), LiveQualityMenu.options(emptySet(), 250))
    }
}
