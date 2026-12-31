package tv.bbll.revive.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Direct search never feeds a user URL to the authenticated API client. */
internal data class ShareTarget(val kind: String, val id: String) {
    companion object {
        private val direct = Regex("""(?i)^(BV)([a-z0-9]{10})$|^(av|uid|ep|ss)[:： ]*([1-9]\d{0,17})$""")
        private val link = Regex("""(?i)https?://[^\s，。】）<>"]+""")
        private val number = Regex("[1-9][0-9]{0,17}")
        private val shortId = Regex("[a-zA-Z0-9_-]{2,40}")
        private val shortClient by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .callTimeout(6, TimeUnit.SECONDS).build()
        }

        fun hasLink(text: String) = link.containsMatchIn(text)
        private fun identifier(value: String): ShareTarget? {
            val g = direct.matchEntire(value.trim())?.groupValues ?: return null
            return if (g[1].isNotBlank()) ShareTarget("bv", "BV" + g[2]) else ShareTarget(g[3].lowercase(), g[4])
        }

        fun parse(input: String): ShareTarget? {
            identifier(input)?.let { return it }
            val url = link.find(input)?.value?.toHttpUrlOrNull() ?: return null
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port != if (url.isHttps) 443 else 80) return null
            val path = url.pathSegments
            val first = path.firstOrNull() ?: return null
            return when (url.host) {
                "b23.tv", "www.b23.tv" -> first.takeIf { shortId.matches(it) }?.let { ShareTarget("short", it) }
                "www.bilibili.com", "bilibili.com", "m.bilibili.com" -> when (first) {
                    "video" -> identifier(path.getOrNull(1) ?: "")?.takeIf { it.kind in listOf("bv", "av") }
                    "bangumi" -> if (path.getOrNull(1) == "play") identifier(path.getOrNull(2) ?: "")
                        ?.takeIf { it.kind in listOf("ep", "ss") } else null
                    else -> null
                }
                "space.bilibili.com" -> first.takeIf(number::matches)?.let { ShareTarget("uid", it) }
                "live.bilibili.com" -> first.takeIf(number::matches)?.let { ShareTarget("live", it) }
                else -> null
            }
        }

        suspend fun resolve(target: ShareTarget): ShareTarget? = withContext(Dispatchers.IO) {
            if (target.kind != "short") return@withContext target
            if (!shortId.matches(target.id)) return@withContext null
            val req = Request.Builder().url("https://b23.tv/${target.id}").build()
            try {
                shortClient.newCall(req).execute().use { response ->
                    if (!response.isRedirect) null else response.header("Location")?.let { location ->
                        if (!location.startsWith("https://") && !location.startsWith("http://")) null
                        else parse(location)?.takeUnless { it.kind == "short" }
                    }
                }
            } catch (_: IOException) { null }
        }
    }
}
