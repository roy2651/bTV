package tv.bbll.revive.ui.player

import androidx.media3.common.Player
import tv.bbll.revive.cast.CastPlaybackState

/**
 * Maintains the thread-safe [CastPlaybackState] snapshot queried by background DLNA/BiliLink
 * cast threads while the player runs on the main thread.
 */
internal class PlayerCastStateController {

    @Volatile
    private var cachedState: CastPlaybackState = CastPlaybackState(status = CastPlaybackState.STATUS_LOADING)

    fun getState(): CastPlaybackState = cachedState

    fun markStopped() {
        cachedState = CastPlaybackState(status = CastPlaybackState.STATUS_STOPPED)
    }

    fun refresh(
        player: Player?,
        speed: Float,
        danmakuEnabled: Boolean,
        aid: Long,
        bvid: String,
        cid: Long,
        epId: Long,
        title: String
    ) {
        val status = when {
            player == null -> CastPlaybackState.STATUS_STOPPED
            player.playbackState == Player.STATE_ENDED -> CastPlaybackState.STATUS_ENDED
            player.playbackState == Player.STATE_BUFFERING -> CastPlaybackState.STATUS_LOADING
            player.isPlaying -> CastPlaybackState.STATUS_PLAYING
            player.playbackState == Player.STATE_READY -> CastPlaybackState.STATUS_PAUSED
            else -> CastPlaybackState.STATUS_LOADING
        }
        cachedState = CastPlaybackState(
            status = status,
            positionMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L,
            durationMs = player?.duration?.coerceAtLeast(0L) ?: 0L,
            speed = speed,
            danmakuEnabled = danmakuEnabled,
            aid = aid,
            bvid = bvid,
            cid = cid,
            epId = epId,
            title = title
        )
    }
}
