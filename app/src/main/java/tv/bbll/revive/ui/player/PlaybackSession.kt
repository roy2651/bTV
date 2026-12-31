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

/** A null field means automatic selection for that track in this episode. */
internal data class SourceChoice(val quality: Int? = null, val audioId: Int? = null)

/** Each selection, including retries of the same episode, has its own callback identity. */
internal class PlaybackSession {
    class Request(
        var media: PlaybackMedia,
        val resumeMs: Long,
        val isReload: Boolean = false,
        var choice: SourceChoice = SourceChoice()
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

    val currentChoice get() = (pending ?: active ?: failed)?.choice ?: SourceChoice()

    fun begin(media: PlaybackMedia, resumeMs: Long = 0L, choice: SourceChoice = SourceChoice()): Request {
        failed = null
        return Request(media, resumeMs, choice = choice).also { latest = it }
    }

    // A reload replaces the stream only. Keep the original selection alive for late
    // episode metadata, and read the playhead from the player when the URL arrives.
    fun reload(choice: SourceChoice = currentChoice): Request? {
        val playing = active ?: return null
        if (pending?.isReload == false) return null
        failed = null
        return Request(playing.media, 0L, isReload = true, choice = choice).also { latest = it }
    }

    fun accepts(request: Request) = request === latest || (request === active && pending?.isReload == true)

    fun onPlaybackEnded() {
        if (pending?.isReload == true) latest = active
    }

    // Move the heartbeat identity only when ExoPlayer actually receives the new source.
    fun activate(request: Request, replaceSource: () -> Unit): Boolean {
        if (request !== pending) return false
        replaceSource()
        if (request.isReload) {
            active?.choice = request.choice
            latest = active
        } else active = request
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
