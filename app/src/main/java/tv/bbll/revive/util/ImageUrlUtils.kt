package tv.bbll.revive.util

import android.content.Context
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import tv.bbll.revive.data.prefs.AppPreferences

object ImageUrlUtils {

    data class SizedUrl(val url: String, val width: Int, val height: Int)

    fun normalizeHttps(rawUrl: String?): String {
        val raw = rawUrl.orEmpty().trim()
        return when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://") -> raw.replaceFirst("http://", "https://")
            else -> raw
        }
    }

    /** Strips Bilibili CDN `@...` resize/crop suffix to recover the original full-res URL. */
    fun stripBiliResizeSuffix(rawUrl: String): String {
        val norm = normalizeHttps(rawUrl)
        return if (norm.contains("hdslb.com") && norm.contains("@")) {
            norm.substringBefore("@")
        } else {
            norm
        }
    }

    /** Wraps an image URL in a [GlideUrl] with Bilibili Referer & User-Agent headers. */
    fun biliGlideUrl(rawUrl: String, userAgent: String): Any = GlideUrl(
        normalizeHttps(rawUrl),
        LazyHeaders.Builder()
            .addHeader("Referer", "https://www.bilibili.com")
            .addHeader("User-Agent", userAgent)
            .build()
    )

    /**
     * Resolves Bilibili WebP thumbnail sizing for 16:9 landscape video cards respecting imageQualityLevel.
     */
    fun videoThumb(context: Context, rawUrl: String?): SizedUrl {
        val level = AppPreferences(context).imageQualityLevel
        return videoThumb(rawUrl, level, largeUi = context.resources.displayMetrics.widthPixels >= 3200)
    }

    fun videoThumb(rawUrl: String?, qualityLevel: Int, largeUi: Boolean = false): SizedUrl {
        val norm = normalizeHttps(rawUrl)
        if (norm.contains("hdslb.com") && !norm.contains("@")) {
            return when (qualityLevel) {
                0 -> SizedUrl("${norm}@384w_240h_1c.webp", 384, 240)
                1 -> if (largeUi) SizedUrl("${norm}@832w_468h_1c.webp", 832, 468)
                    else SizedUrl("${norm}@672w_378h_1c.webp", 672, 378)
                else -> SizedUrl(norm, 960, 540)
            }
        }
        return SizedUrl(norm, 672, 378)
    }

    /**
     * Resolves Bilibili WebP thumbnail sizing for 3:4 vertical poster cards respecting imageQualityLevel.
     */
    fun posterThumb(context: Context, rawUrl: String?): SizedUrl {
        val level = AppPreferences(context).imageQualityLevel
        return posterThumb(rawUrl, level)
    }

    fun posterThumb(rawUrl: String?, qualityLevel: Int): SizedUrl {
        val norm = normalizeHttps(rawUrl)
        if (norm.contains("hdslb.com") && !norm.contains("@")) {
            return when (qualityLevel) {
                0 -> SizedUrl("${norm}@240w_320h_1c.webp", 240, 320)
                1 -> SizedUrl("${norm}@360w_480h_1c.webp", 360, 480)
                else -> SizedUrl(norm, 540, 720)
            }
        }
        return SizedUrl(norm, 360, 480)
    }
}
