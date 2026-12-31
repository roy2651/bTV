package tv.bbll.revive.network

import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optStr
import tv.bbll.revive.util.ImageUrlUtils

private fun asset(value: String): String? {
    val url = ImageUrlUtils.normalizeHttps(value).toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.toString().takeIf { listOf(".hdslb.com", ".bilibili.com", ".bilivideo.com", ".bilivideo.cn").any(url.host::endsWith) }
}

internal class SubtitleTrack(val name: String, val language: String, val url: String)

internal fun subtitleTracks(json: String): List<SubtitleTrack> {
    val rows = JsonParser.parseString(json).asJsonObject.optObj("data")?.optObj("subtitle")?.optArr("subtitles")
    return rows?.mapNotNull { row ->
        val obj = row.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val url = asset(obj.optStr("subtitle_url")) ?: return@mapNotNull null
        val lang = obj.optStr("lan")
        SubtitleTrack(obj.optStr("lan_doc").ifBlank { lang.ifBlank { "字幕" } }, lang, url)
    }.orEmpty().sortedByDescending { it.language.startsWith("zh") }
}

internal class SeekSheet(val urls: List<String>, val columns: Int, val rows: Int, val ticks: List<Int>) {
    data class Frame(val page: Int, val x: Int, val y: Int)
    fun frame(ms: Long): Frame? {
        val second = (ms.coerceAtLeast(0) / 1000).toInt()
        val pos = ticks.binarySearch(second)
        val index = if (pos < 0) -pos - 2 else pos
        if (index < 0 || columns < 1 || rows < 1) return null
        val page = index / (columns * rows)
        if (page !in urls.indices) return null
        return Frame(page, index % columns, (index / columns) % rows)
    }

    companion object {
        fun parse(json: String): SeekSheet? {
            val data = JsonParser.parseString(json).asJsonObject.optObj("data") ?: return null
            val urls = data.optArr("image")?.map { asset(it.asString) ?: return null } ?: return null
            val x = data.optInt("img_x_len")
            val y = data.optInt("img_y_len")
            if (x !in 1..50 || y !in 1..50 || urls.isEmpty()) return null
            val times = data.optArr("index")?.map { it.asInt } ?: return null
            // The first zero in the videoshot index can be a header.
            val ticks = if (times.take(2) == listOf(0, 0)) times.drop(1) else times
            if (ticks.isEmpty() || ticks.zipWithNext().any { it.second < it.first }) return null
            return SeekSheet(urls, x, y, ticks)
        }
    }
}
