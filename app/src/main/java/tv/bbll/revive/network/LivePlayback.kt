package tv.bbll.revive.network

import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optBool
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optLong
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optStr

/** Only keep these short-lived, server-issued URLs in the active player. */
internal class LiveSource(val url: String, val hls: Boolean, val quality: Int)

internal class LivePlayback(
    val roomId: Long,
    val sources: List<LiveSource> = emptyList(),
    val message: String = "",
    val canTryLegacy: Boolean = false,
    val availableQualities: Set<Int> = emptySet(),
    val retryable: Boolean = false
)

internal object LivePlaybackParser {
    fun parse(body: String, requestedRoom: Long, preferredQuality: Int? = null): LivePlayback {
        val root = JsonParser.parseString(body).asJsonObject
        val code = root.optInt("code", -1)
        if (code != 0) {
            val message = when (code) {
                -101 -> "请先登录后再观看"
                -352, -412 -> "请求受限，请稍后重试"
                1, 60004 -> "直播间不存在，请检查房间号"
                else -> root.optStr("message").take(60).ifBlank { "无法打开直播间（$code）" }
            }
            return LivePlayback(requestedRoom, message = message, retryable = code in -599..-500)
        }
        val data = root.optObj("data") ?: return LivePlayback(requestedRoom, message = "没有直播信息", retryable = true)
        val room = data.optLong("room_id").takeIf { it > 0 } ?: requestedRoom
        if (data.optBool("is_hidden") || data.optBool("is_locked") ||
            (data.optBool("encrypted") && !data.optBool("pwd_verified"))) {
            return LivePlayback(room, message = "当前账号无权观看该直播间")
        }
        when (data.optInt("live_status", 1)) {
            0 -> return LivePlayback(room, message = "主播还未开播")
            2 -> return LivePlayback(room, message = "当前为轮播，主播暂未开播")
        }
        val ranked = mutableListOf<Pair<Int, LiveSource>>()
        val advertised = mutableSetOf<Int>()
        val streams = data.optObj("playurl_info")?.optObj("playurl")?.optArr("stream")
        streams?.forEach { stream ->
            if (!stream.isJsonObject) return@forEach
            stream.asJsonObject.optArr("format")?.forEach format@{ item ->
                if (!item.isJsonObject) return@format
                val format = item.asJsonObject
                val order = when (format.optStr("format_name")) {
                    "ts" -> 0
                    "flv" -> 1
                    "fmp4" -> 2
                    else -> return@format
                }
                format.optArr("codec")?.forEach codec@{ entry ->
                    if (!entry.isJsonObject) return@codec
                    val codec = entry.asJsonObject
                    val penalty = when (codec.optStr("codec_name")) {
                        "avc" -> 0
                        "hevc" -> if (order != 1) 100 else return@codec
                        else -> return@codec
                    }
                    val path = codec.optStr("base_url")
                    if (!path.startsWith("/") || path.startsWith("//")) return@codec
                    val before = ranked.size
                    val quality = codec.optInt("current_qn")
                    codec.optArr("url_info")?.forEachIndexed line@{ index, endpoint ->
                        if (!endpoint.isJsonObject) return@line
                        val info = endpoint.asJsonObject
                        val url = info.optStr("host").trimEnd('/') + path + info.optStr("extra")
                        if (url.toHttpUrlOrNull()?.isHttps != true) return@line
                        // Prefer a different container before repeating a failed one on another CDN.
                        ranked += (penalty + order + index * 3) to LiveSource(url, order != 1, quality)
                    }
                    // The global quality dictionary also lists tiers this room does not offer.
                    if (ranked.size > before) {
                        codec.optArr("accept_qn")?.forEach { qn ->
                            if (qn.isJsonPrimitive) qn.asString.toIntOrNull()?.takeIf { it > 0 }?.let(advertised::add)
                        }
                    }
                }
            }
        }
        val ordered = ranked.sortedBy { it.first }.map { it.second }.distinctBy { it.url }
        if (advertised.isNotEmpty()) {
            ordered.map { it.quality }.filterTo(advertised) { it > 0 }
        }
        // Some rooms provide a selected tier only over HEVC. Keep the best fallback
        // even when the requested tier has enough CDNs to fill the retry budget.
        val sources = if (preferredQuality == null) ordered.take(6) else {
            val (matches, fallback) = ordered.partition { it.quality == preferredQuality }
            (matches.take(if (fallback.isEmpty()) 6 else 5) + fallback).take(6)
        }
        return if (sources.isEmpty()) {
            LivePlayback(room, message = "当前没有可播放的直播线路", canTryLegacy = true, retryable = true)
        } else LivePlayback(room, sources, availableQualities = advertised)
    }

    fun parseLegacy(body: String, room: Long): LivePlayback {
        val root = JsonParser.parseString(body).asJsonObject
        val data = root.optObj("data")
        if (root.optInt("code", -1) != 0 || data == null) return parse(body, room)
        val sources = data.optArr("durl")?.toList().orEmpty().mapNotNull {
            if (!it.isJsonObject) return@mapNotNull null
            val url = it.asJsonObject.optStr("url")
            val parsed = url.toHttpUrlOrNull()?.takeIf { u -> u.isHttps } ?: return@mapNotNull null
            LiveSource(url, parsed.encodedPath.endsWith(".m3u8", true), data.optInt("current_qn"))
        }.distinctBy { it.url }.take(3)
        return LivePlayback(room, sources, if (sources.isEmpty()) "未获取到直播地址" else "", retryable = sources.isEmpty())
    }
}
