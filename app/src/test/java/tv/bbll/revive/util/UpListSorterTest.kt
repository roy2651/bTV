package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Test

class UpListSorterTest {

    @Test
    fun mergeAndSortByUpdateTime_keepsLatestTimestampPerUpAndSortsDescending() {
        val input = listOf(
            UpListSorter.SortableUp("2", "UP-B", "https://b.jpg", latestUpdateSec = 100L),
            UpListSorter.SortableUp("1", "UP-A", "https://a1.jpg", latestUpdateSec = 200L),
            UpListSorter.SortableUp("2", "UP-B", "https://b2.jpg", latestUpdateSec = 300L),
            UpListSorter.SortableUp("1", "UP-A", "https://a2.jpg", latestUpdateSec = 150L),
            UpListSorter.SortableUp("3", "UP-C", "https://c.jpg", latestUpdateSec = 200L),
            UpListSorter.SortableUp("", "无效", null, latestUpdateSec = 999L)
        )
        val sorted = UpListSorter.mergeAndSortByUpdateTime(input)
        assertEquals(listOf("2", "1", "3"), sorted.map { it.uid })
        assertEquals(300L, sorted[0].latestUpdateSec)
        assertEquals("https://b2.jpg", sorted[0].avatarUrl)
        assertEquals(200L, sorted[1].latestUpdateSec)
        assertEquals("https://a1.jpg", sorted[1].avatarUrl)
    }

    @Test
    fun sortByName_deduplicatesAndSortsAlphabeticallyAndByPinyin() {
        val input = listOf(
            UpListSorter.SortableUp("3", "张大仙", null),
            UpListSorter.SortableUp("1", "B站老番茄", null),
            UpListSorter.SortableUp("2", "影视飓风", null),
            UpListSorter.SortableUp("4", "alpha", null),
            UpListSorter.SortableUp("2", "影视飓风重复", null),
            UpListSorter.SortableUp("5", "阿B", null)
        )
        val sorted = UpListSorter.sortByName(input)
        assertEquals(5, sorted.size)
        // English comes before Chinese in Locale.CHINA Collator; Chinese sorted by Pinyin: 阿(a) < 影(y) < 张(z)
        assertEquals(listOf("4", "1", "5", "2", "3"), sorted.map { it.uid })
    }

    @Test
    fun sortAllByUpdateTime_sortsInactiveFollowedUpsGloballyUsingKnownTimestamps() {
        val recent = listOf(
            UpListSorter.SortableUp("10", "今日更新", null, latestUpdateSec = 1_800_000_000L)
        )
        val followed = listOf(
            // Followed more recently, but last updated in 2023
            UpListSorter.SortableUp("20", "假美食po主", null, followTimeSec = 1_750_000_000L),
            // Followed long ago, but last updated in Nov 2026
            UpListSorter.SortableUp("30", "手工耿", null, followTimeSec = 1_500_000_000L),
            // No uploads ever
            UpListSorter.SortableUp("40", "零投稿UP", null, followTimeSec = 1_790_000_000L),
            // Already in recent feed
            UpListSorter.SortableUp("10", "今日更新", null, followTimeSec = 1_600_000_000L)
        )
        val cache = mapOf(
            "20" to 1_700_524_800L, // 2023-11-21
            "30" to 1_794_182_400L, // 2026-11-09
            "40" to 0L
        )
        val sorted = UpListSorter.sortAllByUpdateTime(recent, followed, cache)
        assertEquals(listOf("10", "30", "20", "40"), sorted.map { it.uid })
    }
}
