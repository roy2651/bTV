package tv.bbll.revive.ui.player

import tv.bbll.revive.model.player.PlayInfoModel

/** A format offered by the source may still require a different account or display. */
internal fun PlayInfoModel.specs(): List<String> {
    val videos = playableVideos()
    val codes = accept_quality.orEmpty().filterNotNull() + support_formats.orEmpty().filterNotNull().map { it.quality } +
        videos.map { it.id } + quality
    return buildList {
        if (127 in codes) add("8K")
        if (120 in codes) add("4K")
        if (125 in codes) add("HDR")
        if (126 in codes) add("杜比视界")
        if (videos.any {
            val rate = it.frame_rate.orEmpty().split("/")
            val denominator = rate.getOrNull(1)?.toDoubleOrNull() ?: 1.0
            denominator > 0 && (rate[0].toDoubleOrNull() ?: 0.0) / denominator >= 59
        }) add("60帧")
        if (dash?.flac?.audio?.playableURLs()?.isNotEmpty() == true) add("Hi-Res")
    }
}
