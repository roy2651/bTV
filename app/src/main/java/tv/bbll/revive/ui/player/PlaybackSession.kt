package tv.bbll.revive.ui.player

import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.detail.VideoDetailModel

internal data class PlaybackMedia(
    val aid: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    val epId: Long = 0L,
    val seasonId: Long = 0L,
    val title: String = ""
)

/** Each selection, including retries of the same episode, has its own callback identity. */
internal class PlaybackSession {
    class Request(var media: PlaybackMedia, val resumeMs: Long) {
        var videoDetail: VideoDetailModel? = null
        var pgcDetail: EpisodesDetailModel? = null
    }

    var active: Request? = null
        private set
    private var latest: Request? = null
    var failed: Request? = null
        private set
    val pending get() = latest?.takeUnless { it === active || it === failed }
    val displayed get() = active ?: latest

    fun begin(media: PlaybackMedia, resumeMs: Long = 0L): Request {
        failed = null
        return Request(media, resumeMs).also { latest = it }
    }

    fun accepts(request: Request) = request === latest

    // Move the heartbeat identity only when ExoPlayer actually receives the new source.
    fun activate(request: Request, replaceSource: () -> Unit): Boolean {
        if (request !== pending) return false
        replaceSource()
        active = request
        return true
    }

    fun fail(request: Request): Boolean {
        if (request !== pending) return false
        failed = request
        return true
    }

    fun clear() {
        latest = null
        active = null
        failed = null
    }
}
