package tv.bbll.revive.model.video.quality

/**
 * Computes Bilibili DASH `fnval` / `fourk` flags for the requested [VideoQuality].
 */
object FnvalGenerator {
    // Ask for the full DASH catalog independently of the startup quality preference.
    const val ALL_DASH_FORMATS = 4048

    fun getFnval(vq: VideoQuality): Int = when (vq) {
        VideoQuality.Q4K,
        VideoQuality.HDR,
        VideoQuality.Dolby,
        VideoQuality.Q8K -> ALL_DASH_FORMATS
        else -> 16
    }

    fun getFourk(vq: VideoQuality): Int = if (vq.code >= 120) 1 else 0
}
