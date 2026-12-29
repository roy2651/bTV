package tv.bbll.revive.model.video.quality

/**
 * Computes Bilibili DASH `fnval` / `fourk` flags for the requested [VideoQuality].
 */
object FnvalGenerator {

    fun getFnval(vq: VideoQuality): Int = when (vq) {
        VideoQuality.Q4K,
        VideoQuality.HDR,
        VideoQuality.Dolby,
        VideoQuality.Q8K -> 4048
        else -> 16
    }

    fun getFourk(vq: VideoQuality): Int = if (vq.code >= 120) 1 else 0
}
