package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatAndImageUrlUtilsTest {

    @Test
    fun formatUtils_formatsCountsDurationsAndSizes() {
        assertEquals("999", FormatUtils.formatCount(999))
        assertEquals("1.5万", FormatUtils.formatCount(15_000))
        assertEquals("2.3亿", FormatUtils.formatCount(230_000_000))

        assertEquals("", FormatUtils.formatDuration(0))
        assertEquals("03:05", FormatUtils.formatDuration(185))
        assertEquals("1:01:01", FormatUtils.formatDuration(3661))

        assertEquals("512B", FormatUtils.formatByteSize(512))
        assertEquals("2.0K", FormatUtils.formatByteSize(2048))
        assertEquals("1.50M", FormatUtils.formatByteSize(1572864))
    }

    @Test
    fun formatPublishTime_omitsYearForCurrentYearAndIncludesYearForPastYears() {
        val calNow = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 27, 15, 0, 0) }
        val sameYear = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.MARCH, 2, 17, 20, 0) }
        val pastYear = java.util.Calendar.getInstance().apply { set(2023, java.util.Calendar.MARCH, 2, 17, 20, 0) }

        assertEquals("3月2日 17:20", FormatUtils.formatPublishTime(sameYear.timeInMillis / 1000L, calNow.timeInMillis))
        assertEquals("2023年3月2日 17:20", FormatUtils.formatPublishTime(pastYear.timeInMillis / 1000L, calNow.timeInMillis))
        assertEquals("", FormatUtils.formatPublishTime(0L, calNow.timeInMillis))
    }

    @Test
    fun imageUrlUtils_normalizesAndSizesBiliUrls() {
        assertEquals("https://i0.hdslb.com/a.jpg", ImageUrlUtils.normalizeHttps("//i0.hdslb.com/a.jpg"))
        assertEquals("https://i0.hdslb.com/a.jpg", ImageUrlUtils.normalizeHttps("http://i0.hdslb.com/a.jpg"))
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/abc.jpg",
            ImageUrlUtils.stripBiliResizeSuffix("http://i0.hdslb.com/bfs/archive/abc.jpg@672w_378h_1c.webp")
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/abc.jpg@384w_240h_1c.webp",
            ImageUrlUtils.videoThumb("http://i0.hdslb.com/bfs/archive/abc.jpg", qualityLevel = 0).url
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/abc.jpg@360w_480h_1c.webp",
            ImageUrlUtils.posterThumb("//i0.hdslb.com/bfs/archive/abc.jpg", qualityLevel = 1).url
        )
    }
}
