package tv.bbll.revive.ui.fragment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.series.SeriesTypeEnum

class SeriesFilterCatalogTest {

    @Test
    fun buildYearOptions_generatesDynamicYearsFromCurrentYear() {
        val opts = SeriesFilterCatalog.buildYearOptions(2027)
        assertEquals("全部年份", opts.first().title)
        assertEquals("2027", opts[1].title)
        assertEquals("[2027,2028)", opts[1].value)
        assertEquals("2026", opts[2].title)
        assertEquals("[2026,2027)", opts[2].value)
        assertTrue(opts.any { it.title == "2015" && it.value == "[2015,2016)" })
        assertEquals("更早", opts.last().title)
    }

    @Test
    fun buildReleaseDateOptions_generatesDynamicTimestampsFromCurrentYear() {
        val opts = SeriesFilterCatalog.buildReleaseDateOptions(2028)
        assertEquals("全部年份", opts.first().title)
        assertEquals("2028", opts[1].title)
        assertEquals("[2028-01-01 00:00:00,2029-01-01 00:00:00)", opts[1].value)
        assertTrue(opts.any { it.title == "2016" })
        assertEquals("更早", opts.last().title)
    }

    @Test
    fun buildFiltersForType_includesExpectedFilterKeys() {
        val anime = SeriesFilterCatalog.buildFiltersForType(
            type = SeriesTypeEnum.Anime.type,
            resolveString = { "res_$it" },
            currentYear = 2027
        )
        assertEquals(
            listOf("order", "season_version", "spoken_language_type", "area", "is_finish", "season_status", "season_month", "year", "style_id"),
            anime.map { it.key }
        )

        val movie = SeriesFilterCatalog.buildFiltersForType(
            type = SeriesTypeEnum.Movie.type,
            resolveString = { "res_$it" },
            currentYear = 2027
        )
        assertEquals(
            listOf("order", "area", "style_id", "release_date", "season_status"),
            movie.map { it.key }
        )
    }
}
