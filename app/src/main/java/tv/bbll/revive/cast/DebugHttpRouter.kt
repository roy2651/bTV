package tv.bbll.revive.cast

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import tv.bbll.revive.util.AppLog
import java.net.URLDecoder

/**
 * Pure-JVM, reflection-free Gson HTTP router for the LAN debug & AppLog console endpoints
 * (`/debug`, `/logs`, `/debug.json`, `/logs.json`, `/logs.txt`, `/logs/logcat`, `/logs/crash`, etc.).
 */
class DebugHttpRouter(
    private val debugHtmlProvider: () -> String
) {

    data class HttpReply(
        val contentType: String,
        val body: String
    )

    fun route(pathOnly: String, queryParams: Map<String, String>): HttpReply? = when (pathOnly) {
        "/debug", "/logs", "/" -> HttpReply("text/html; charset=utf-8", debugHtmlProvider())
        "/debug.json" -> HttpReply("application/json; charset=utf-8", buildDebugJson())
        "/debug/clear" -> {
            CastDebugLog.clear()
            HttpReply("application/json; charset=utf-8", """{"ok":true}""")
        }
        "/logs.json" -> HttpReply("application/json; charset=utf-8", buildAppLogsJson(queryParams))
        "/logs.txt" -> {
            val level = AppLog.Level.fromString(queryParams["level"])
            val q = queryParams["q"].orEmpty()
            val text = AppLog.snapshot(minLevel = level, query = q)
                .joinToString("\n") { it.formatted() }
            HttpReply("text/plain; charset=utf-8", text)
        }
        "/logs/clear" -> {
            AppLog.clear()
            HttpReply("application/json; charset=utf-8", """{"ok":true}""")
        }
        "/logs/logcat" -> {
            val lines = queryParams["lines"]?.toIntOrNull() ?: 800
            HttpReply("text/plain; charset=utf-8", AppLog.captureProcessLogcat(lines))
        }
        "/logs/crash" -> {
            val crash = AppLog.readLastCrash().ifBlank { "(暂无未捕获崩溃日志)" }
            HttpReply("text/plain; charset=utf-8", crash)
        }
        "/logs/crash/clear" -> {
            AppLog.clearLastCrash()
            HttpReply("application/json; charset=utf-8", """{"ok":true}""")
        }
        else -> null
    }

    fun buildAppLogsJson(params: Map<String, String>): String {
        val since = params["since"]?.toLongOrNull() ?: 0L
        val level = AppLog.Level.fromString(params["level"])
        val q = params["q"].orEmpty()
        val items = AppLog.snapshot(sinceSeq = since, minLevel = level, query = q)
        val root = JsonObject().apply {
            addProperty("lastSeq", AppLog.lastSeq())
            addProperty("count", items.size)
            addProperty("hasCrash", AppLog.hasLastCrash())
            val arr = JsonArray()
            items.forEach { arr.add(it.formatted()) }
            add("logs", arr)
        }
        return root.toString()
    }

    fun buildDebugJson(): String {
        val root = JsonObject().apply {
            addProperty("running", CastDebugLog.isRunning)
            addProperty("deviceName", CastDebugLog.deviceName)
            addProperty("uuid", CastDebugLog.deviceUuid)
            addProperty("ip", CastDebugLog.listenIp)
            addProperty("port", CastDebugLog.listenPort)
            addProperty("ssdpCount", CastDebugLog.ssdpSearchCount.get())
            addProperty("httpCount", CastDebugLog.httpRequestCount.get())
            addProperty("nvaSessions", CastDebugLog.nvaSessionCount.get())
            addProperty("nvaFrames", CastDebugLog.nvaFrameCount.get())
            addProperty("lastClientIp", CastDebugLog.lastClientIp)
            addProperty("lastCommand", CastDebugLog.lastCommand)
            addProperty("lastError", CastDebugLog.lastError)
            val arr = JsonArray()
            CastDebugLog.snapshot().forEach { arr.add(it.formatted()) }
            add("logs", arr)
        }
        return root.toString()
    }

    companion object {
        fun parseQueryParams(query: String): Map<String, String> {
            if (query.isEmpty()) return emptyMap()
            val map = LinkedHashMap<String, String>()
            query.split('&').forEach { pair ->
                if (pair.isEmpty()) return@forEach
                val idx = pair.indexOf('=')
                val k = runCatching {
                    URLDecoder.decode(if (idx >= 0) pair.substring(0, idx) else pair, "UTF-8")
                }.getOrDefault("")
                val v = if (idx >= 0) {
                    runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                } else {
                    ""
                }
                if (k.isNotEmpty()) map[k] = v
            }
            return map
        }
    }
}
