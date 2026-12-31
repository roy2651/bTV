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
    class Request(
        var media: PlaybackMedia,
        val resumeMs: Long,
        val isReload: Boolean = false,
        val switchQuality: Int? = null
    ) {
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

    // A reload replaces the stream only. Keep the original selection alive for late
    // episode metadata, and read the playhead from the player when the URL arrives.
    fun reload(quality: Int? = pending?.switchQuality): Request? {
        val playing = active ?: return null
        if (pending?.isReload == false) return null
        failed = null
        return Request(playing.media, 0L, isReload = true, switchQuality = quality).also { latest = it }
    }

    fun accepts(request: Request) = request === latest || (request === active && pending?.isReload == true)

    fun onPlaybackEnded() {
        if (pending?.isReload == true) latest = active
    }

    // Move the heartbeat identity only when ExoPlayer actually receives the new source.
    fun activate(request: Request, replaceSource: () -> Unit): Boolean {
        if (request !== pending) return false
        replaceSource()
        if (request.isReload) latest = active else active = request
        return true
    }

    fun fail(request: Request): Boolean {
        if (request !== pending) return false
        if (request.isReload) latest = active else failed = request
        return true
    }

    fun clear() {
        latest = null
        active = null
        failed = null
    }
}
