package tv.bbll.revive.ui.fragment

import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.model.mergedProgress
import tv.bbll.revive.ui.adapter.MediaCardItem

class LibraryTest {
    private val p = WatchEntry(11, "BV123", 77, position = 51, duration = 100, time = 22)

    @Test fun progressAndCompletionAreDifferent() {
        assertEquals(51, p.percent)
        assertEquals(0L, p.copy(position = -1).resume)
        assertEquals(100, p.copy(position = 95).percent)
        assertFalse(p.copy(position = 1, duration = 5).finished)
    }

    @Test fun newerCloudProgressCanRewindWithoutOverwritingAnotherPart() {
        val part = p.copy(cid = 90, time = 24)
        val merged = mergedProgress(listOf(p, part), listOf(p.copy(position = 5, time = 25)))
        assertEquals(listOf(5L, 51L), merged.map { it.resume })
        assertEquals(part, merged.last())
        assertEquals(merged, mergedProgress(merged, listOf(p)))
    }

    @Test fun unknownCidDoesNotReplaceKnownPart() {
        assertFalse(p.samePart(p.copy(cid = 0)))
        assertTrue(p.matches(0, "BV123"))
        assertFalse(p.matches(11, "BV123", cid = 88))
    }

    @Test fun seasonAndEpisodeIdsAreIndependent() {
        val ep = p.copy(ep = 44, season = 55)
        assertFalse(ep.matches(11, "BV123"))
        assertFalse(ep.matches(0, "", ep = 55))
        assertTrue(ep.matches(0, "", season = 55))
        assertEquals(2, mergedProgress(listOf(ep), listOf(ep.copy(ep = 45))).size)
    }

    @Test fun historyIsBoundedAndRejectsMissingIdentifiers() {
        val result = mergedProgress(emptyList(), (1L..260L).map { WatchEntry(aid = it, time = it) } + WatchEntry(time = 500))
        assertEquals(240, result.size)
        assertEquals(260L, result.first().aid)
    }

    @Test fun explicitEpisodeTakesPrecedenceAndNeverFallsBackToWrongShow() {
        val ids = listOf(10L, 11L, 12L)
        assertEquals(0, episodeIndex(ids, 10, 11, true))
        assertEquals(-1, episodeIndex(ids, 888, 11, false))
        assertEquals(1, episodeIndex(ids, 0, 11, false))
        assertEquals(2, episodeIndex(ids, 0, 11, true))
        assertEquals(2, episodeIndex(ids, 0, 12, true))
        assertEquals(-1, episodeIndex(emptyList(), 0, 0, false))
    }

    @Test fun localFiltersUseTheAuthorIdAndCaseInsensitiveTitle() {
        val a = MediaCardItem("Btv", "", "甲", bvid = "BV1", upMid = "8")
        val b = a.copy(title = "b", upMid = "9", bvid = "BV2")
        val cards = listOf(a, b)
        assertEquals(listOf(b), cards.personalized(setOf("词/BTv")))
        assertEquals(listOf(b), cards.personalized(setOf("屏蔽/8|旧名字")))
        assertEquals(listOf(a), cards.personalized(setOf("视频/BV2|b")))
        assertEquals(cards, cards.personalized(emptySet()))
    }
}
