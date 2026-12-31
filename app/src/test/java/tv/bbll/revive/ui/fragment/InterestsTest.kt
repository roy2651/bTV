package tv.bbll.revive.ui.fragment

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.util.ImageUrlUtils

class InterestsTest {
    @Test fun oneVideoCountsOnceAcrossParts() {
        val recent = WatchEntry(aid = 10, mid = "1", owner = "A")
        val frequent = WatchEntry(aid = 11, mid = "2", owner = "B")
        val rows = listOf(recent, recent.copy(cid = 2), frequent, frequent.copy(aid = 12))
        assertEquals(listOf(frequent, recent), Interests.authors(rows, emptySet()))
        assertEquals(listOf(recent), Interests.authors(rows, setOf("屏蔽/2|B")))
        assertEquals(listOf(frequent), Interests.authors(rows, setOf("屏蔽/A")))
    }

    @Test fun skipInvalidIdsLiveAndSeries() {
        val entry = WatchEntry(aid = 20, mid = "1234", owner = "A")
        val rows = listOf(entry.copy(room = 99), entry.copy(ep = 4), entry.copy(season = 42),
            entry.copy(mid = "null"), entry.copy(mid = "0"), entry.copy(owner = ""))
        assertEquals(emptyList<WatchEntry>(), Interests.authors(rows, emptySet()))
    }

    @Test fun keepSelectionOrderAndIgnoreInvalidZones() {
        assertEquals(listOf(36, 188), Interests.pinned("36,188,36,0,abcd,9999"))
        assertEquals(Interests.defaults, Interests.pinned(null))
        assertEquals(Interests.defaults, Interests.pinned("0,9999"))
    }

    @Test fun matchModernAndLegacyPopularCategories() {
        assertEquals(true, Interests.matches(188, "科技数码", null))
        assertEquals(true, Interests.matches(188, null, "计算机技术"))
        assertEquals(false, Interests.matches(188, "美食", null))
        assertEquals(false, Interests.matches(36, null, null))
    }

    @Test fun uhdThumbnailRespectsExplicitQualityAndExistingResize() {
        val url = "https://i0.hdslb.com/bfs/archive/foo.jpg"
        assertEquals(832, ImageUrlUtils.videoThumb(url, 1, true).width)
        assertEquals(672, ImageUrlUtils.videoThumb(url, 1, false).width)
        assertEquals(384, ImageUrlUtils.videoThumb(url, 0, true).width)
        assertEquals(url, ImageUrlUtils.videoThumb(url, 2, true).url)
        val resized = "$url@672w_378h_1c.webp"
        assertEquals(resized, ImageUrlUtils.videoThumb(resized, 1, true).url)
    }
}
