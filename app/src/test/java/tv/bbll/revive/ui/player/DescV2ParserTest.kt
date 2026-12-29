package tv.bbll.revive.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.video.DescV2Item

class DescV2ParserTest {

    private fun item(type: Int, bizId: Long, text: String): DescV2Item = DescV2Item().apply {
        this.type = type
        this.biz_id = bizId
        this.raw_text = text
    }

    @Test
    fun parse_extractsAndDeduplicatesMentions() {
        val parsed = DescV2Parser.parse(
            descV2 = listOf(
                item(1, 0L, "合作视频 "),
                item(2, 12345L, "@Alice"),
                item(1, 0L, " 和 "),
                item(2, 67890L, "Bob"),
                item(1, 0L, " 再次感谢 "),
                item(2, 12345L, "Alice")
            ),
            rawDesc = "ignored fallback"
        )
        assertTrue(parsed.isDisplayable)
        assertEquals(listOf("12345" to "Alice", "67890" to "Bob"), parsed.mentions)
        assertTrue(parsed.summaryLabel.startsWith("简介 (点击展开 / @Alice): "))
        assertTrue(parsed.plainText.contains("@Alice"))
        assertTrue(parsed.plainText.contains("@Bob"))
    }

    @Test
    fun parse_fallsBackToRawDescAndFiltersBlankOrDash() {
        assertFalse(DescV2Parser.parse(null, "-").isDisplayable)
        assertFalse(DescV2Parser.parse(emptyList(), "   ").isDisplayable)

        val shortDesc = DescV2Parser.parse(null, "简短介绍")
        assertTrue(shortDesc.isDisplayable)
        assertEquals("简介: 简短介绍", shortDesc.summaryLabel)

        val multiline = DescV2Parser.parse(null, "第一行\r\n第二行")
        assertTrue(multiline.isDisplayable)
        assertEquals("简介 (点击查看完整): 第一行  第二行", multiline.summaryLabel)
    }
}
