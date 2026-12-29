package tv.bbll.revive.ui.player

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import tv.bbll.revive.model.video.DescV2Item

/**
 * Pure-JVM parser for Bilibili `desc_v2` rich-text video descriptions and `@UP` mentions,
 * paired with a thin Android Spannable builder for TV UI rendering.
 */
object DescV2Parser {

    data class Segment(
        val text: String,
        val isMention: Boolean = false
    )

    data class ParsedDesc(
        val segments: List<Segment>,
        val mentions: List<Pair<String, String>>,
        val plainText: String,
        val compactText: String,
        val summaryLabel: String
    ) {
        val isDisplayable: Boolean get() = compactText.isNotEmpty() && compactText != "-"
    }

    fun parse(descV2: List<DescV2Item>?, rawDesc: String?): ParsedDesc {
        val segments = mutableListOf<Segment>()
        val mentions = mutableListOf<Pair<String, String>>()
        val seenMids = hashSetOf<String>()
        val plainSb = StringBuilder()

        val items = descV2.orEmpty()
        if (items.isNotEmpty()) {
            items.forEach { seg ->
                val raw = seg.raw_text.orEmpty().replace("\r", "")
                if (seg.type == 2 && seg.biz_id > 0L) {
                    val cleanName = raw.trim().removePrefix("@").ifEmpty { "UID ${seg.biz_id}" }
                    val midStr = seg.biz_id.toString()
                    if (seenMids.add(midStr)) {
                        mentions.add(midStr to cleanName)
                    }
                    segments.add(Segment("@$cleanName", isMention = true))
                    segments.add(Segment(" ", isMention = false))
                    plainSb.append("@").append(cleanName).append(" ")
                } else if (raw.isNotEmpty()) {
                    segments.add(Segment(raw, isMention = false))
                    plainSb.append(raw)
                }
            }
        } else {
            val fallback = rawDesc.orEmpty().replace("\r", "").trim()
            if (fallback.isNotEmpty()) {
                segments.add(Segment(fallback, isMention = false))
                plainSb.append(fallback)
            }
        }

        val plainText = plainSb.toString().trim()
        val compactText = plainText.replace(Regex("\\s*\n+\\s*"), "  ").trim()
        val isLong = plainText.length > 55 || plainText.contains('\n')
        val summaryLabel = when {
            compactText.isEmpty() || compactText == "-" -> ""
            mentions.isNotEmpty() -> "简介 (点击展开 / @${mentions.first().second}): $compactText"
            isLong -> "简介 (点击查看完整): $compactText"
            else -> "简介: $compactText"
        }

        return ParsedDesc(
            segments = segments,
            mentions = mentions,
            plainText = plainText,
            compactText = compactText,
            summaryLabel = summaryLabel
        )
    }

    fun buildSpannable(parsed: ParsedDesc, accentColor: Int): CharSequence {
        if (parsed.mentions.isEmpty()) return parsed.plainText
        val ssb = SpannableStringBuilder()
        parsed.segments.forEach { seg ->
            val start = ssb.length
            ssb.append(seg.text)
            if (seg.isMention) {
                val end = ssb.length
                ssb.setSpan(ForegroundColorSpan(accentColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return ssb.trim()
    }
}
