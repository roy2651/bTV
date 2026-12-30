package tv.bbll.revive.update

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.gson.JsonParser
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.bbll.revive.BuildConfig
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optStr
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import java.util.concurrent.TimeUnit

/** A user-initiated check. Never send Bilibili cookies or account headers to GitHub. */
class AppUpdater {
    private var pending: Job? = null

    internal data class Release(val tag: String, val notes: String) {
        val page get() = "https://github.com/roy2651/bTV/releases/tag/$tag"
    }

    fun checkForUpdate(context: Context, scope: CoroutineScope, isHostAlive: () -> Boolean) {
        if (pending?.isActive == true) return
        Toast.makeText(context, "正在检查 bTV 新版本…", Toast.LENGTH_SHORT).show()
        pending = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder()
                        .url("https://api.github.com/repos/roy2651/bTV/releases/latest")
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "bTV/${BuildConfig.VERSION_NAME}")
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (response.code == 404) error("暂无正式版本")
                        if (!response.isSuccessful) error("GitHub 暂时不可用")
                        parseRelease(response.body?.string().orEmpty())
                    }
                }
            }
            if (!isHostAlive()) return@launch
            val release = result.getOrNull()
            when {
                release == null -> Toast.makeText(context, "未能获取正式版，请稍后重试", Toast.LENGTH_LONG).show()
                isRemoteVersionNewer(release.tag, BuildConfig.VERSION_NAME) -> showRelease(context, release)
                else -> Toast.makeText(context, "当前已是最新版本 · ${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // A QR code works even on Android TV firmware without a browser or installer permission.
    private fun showRelease(ctx: Context, release: Release) {
        val dialog = TvDialogs.createDialog(ctx)
        val panel = TvDialogs.createPanel(ctx)
        panel.addView(TextView(ctx).apply {
            text = "bTV ${release.tag}  ·  扫码下载正式版"
            textSize = 21f
            setTextColor(Color.WHITE)
        })
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.dp(16f), 0, ctx.dp(16f))
        }
        val qr = QRCodeWriter().encode(release.page, BarcodeFormat.QR_CODE, 400, 400)
        val pixels = IntArray(qr.width * qr.height) {
            if (qr[it % qr.width, it / qr.width]) Color.BLACK else Color.WHITE
        }
        row.addView(ImageView(ctx).apply {
            contentDescription = release.page
            setImageBitmap(Bitmap.createBitmap(pixels, qr.width, qr.height, Bitmap.Config.RGB_565))
        }, ctx.dp(168f), ctx.dp(168f))
        val scroll = ScrollView(ctx).apply {
            isFocusable = false
            addView(TextView(ctx).apply {
                text = release.notes.replace("## ", "").ifBlank { "在手机上打开 GitHub 下载页，查看更新说明。" }
                setTextColor(ThemePalette.textSecondaryColor)
                textSize = 16f
                setPadding(ctx.dp(20f), 0, 0, 0)
            })
        }
        row.addView(scroll, LinearLayout.LayoutParams(0, ctx.dp(185f), 1f))
        panel.addView(row)
        val close = TvDialogs.makeActionButton(ctx, "知道了") { dialog.dismiss() }
        panel.addView(close)
        TvDialogs.attachDpadScroll(dialog, scroll)
        TvDialogs.showWithWidthRatio(dialog, panel, 0.72f)
        close.requestFocus()
    }

    companion object {
        private val client by lazy { OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build() }

        internal fun parseRelease(body: String): Release {
            val json = JsonParser.parseString(body).asJsonObject
            val tag = json.optStr("tag_name")
            require(Regex("""v[0-9]+[.][0-9]+[.][0-9]+""").matches(tag))
            require(json.get("prerelease")?.asBoolean != true && json.get("draft")?.asBoolean != true)
            require(json.optArr("assets")?.any {
                it.isJsonObject && it.asJsonObject.optStr("name") == "bTV-$tag.apk"
            } == true)
            return Release(tag, formatReleaseNotes(json.optStr("body")))
        }

        fun isRemoteVersionNewer(remoteTag: String, localVersion: String): Boolean {
            val remoteNums = Regex("\\d+").findAll(remoteTag).map { it.value.toIntOrNull() ?: 0 }.toList()
            val localNums = Regex("\\d+").findAll(localVersion).map { it.value.toIntOrNull() ?: 0 }.toList()
            val maxLen = maxOf(remoteNums.size, localNums.size)
            for (i in 0 until maxLen) {
                val r = remoteNums.getOrElse(i) { 0 }
                val l = localNums.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            return false
        }

        fun shouldPromptUpdate(
            remoteTag: String,
            localVersion: String,
            silent: Boolean,
            ignoredTag: String
        ): Boolean {
            if (remoteTag.isBlank()) return false
            if (!isRemoteVersionNewer(remoteTag, localVersion)) return false
            if (silent && ignoredTag.isNotBlank() && remoteTag.trim().equals(ignoredTag.trim(), ignoreCase = true)) {
                return false
            }
            return true
        }

        fun formatReleaseNotes(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace("\r\n", "\n")
                .lines()
                .map { line ->
                    var s = line.trim()
                    s = when {
                        s.startsWith("## ") -> s
                        Regex("""^#{1,6}\s+""").containsMatchIn(s) -> "## " + s.replace(Regex("""^#{1,6}\s+"""), "")
                        s.startsWith("• ") -> "  $s"
                        Regex("""^[-*]\s+""").containsMatchIn(s) -> "  • " + s.replace(Regex("""^[-*]\s+"""), "")
                        else -> s
                    }
                    s = s.replace("**", "")
                    s = s.replace("`", "")
                    s
                }
                .joinToString("\n")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }
    }
}
