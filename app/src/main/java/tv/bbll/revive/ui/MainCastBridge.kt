package tv.bbll.revive.ui

import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastPlayRequest
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.cast.CastPlayerBridge
import tv.bbll.revive.ui.player.VideoPlayerFragment

/**
 * Bridges incoming DLNA/LAN cast commands from [tv.bbll.revive.cast.CastManager]
 * into [MainActivity]'s player navigation and active [VideoPlayerFragment].
 *
 * Host must keep a strong reference to this instance because CastManager holds a WeakReference.
 */
internal class MainCastBridge(
    private val canNavigate: () -> Boolean,
    private val notifyPlay: (String) -> Unit,
    private val currentPlayerFragment: () -> VideoPlayerFragment?,
    private val popPlayerImmediate: () -> Unit,
    private val popPlayer: () -> Unit,
    private val postDelayed: (Long, () -> Unit) -> Unit,
    private val openLivePlayer: (roomId: Long, title: String) -> Unit,
    private val openPgcPlayer: (epId: Long, seasonId: Long, cid: Long, aid: Long, title: String, resumeSec: Long) -> Unit,
    private val openVideoPlayer: (bvid: String, aid: Long, cid: Long, title: String, resumeSec: Long) -> Unit
) : CastPlayerBridge {

    // CastManager dispatches commands on the main thread. Keep just the last
    // navigation command while FragmentManager cannot accept transactions.
    private var pendingNavigation: (() -> Unit)? = null
    private var playbackGeneration = 0L

    fun onHostResumed() {
        if (!canNavigate()) return
        val action = pendingNavigation ?: return
        pendingNavigation = null
        action()
    }

    override fun onCastPlay(request: CastPlayRequest) {
        val generation = ++playbackGeneration
        pendingNavigation = { play(request, generation) }
        onHostResumed()
    }

    private fun play(request: CastPlayRequest, generation: Long) {
        if (currentPlayerFragment() != null) {
            popPlayerImmediate()
        }
        val label = request.title.ifEmpty {
            when {
                request.roomId > 0L -> "直播间 ${request.roomId}"
                request.epId > 0L -> "番剧 ep${request.epId}"
                request.bvid.isNotEmpty() -> request.bvid
                else -> "av${request.aid}"
            }
        }
        CastDebugLog.log("PLAYER", "启动投屏播放: $label")
        notifyPlay(label)

        when {
            request.isLive && request.roomId > 0L -> {
                openLivePlayer(request.roomId, request.title)
            }
            request.isPgc && request.epId > 0L -> {
                openPgcPlayer(
                    request.epId,
                    request.seasonId,
                    request.cid,
                    request.aid,
                    request.title,
                    request.startPosSec
                )
            }
            else -> {
                openVideoPlayer(
                    request.bvid,
                    request.aid,
                    request.cid,
                    request.title,
                    request.startPosSec
                )
            }
        }
        request.danmaku?.let { dm ->
            postDelayed(400L) {
                if (generation == playbackGeneration && canNavigate()) currentPlayerFragment()?.castSetDanmaku(dm)
            }
        }
    }

    override fun onCastPause() {
        if (!canNavigate()) {
            pendingNavigation = null
            return
        }
        CastDebugLog.log("PLAYER", "投屏指令: 暂停")
        currentPlayerFragment()?.castPause()
    }

    override fun onCastResume() {
        if (!canNavigate()) return
        CastDebugLog.log("PLAYER", "投屏指令: 继续播放")
        currentPlayerFragment()?.castResume()
    }

    override fun onCastSeek(positionMs: Long) {
        if (!canNavigate()) return
        CastDebugLog.log("PLAYER", "投屏指令: Seek -> ${positionMs}ms")
        currentPlayerFragment()?.castSeekTo(positionMs)
    }

    override fun onCastStop() {
        CastDebugLog.log("PLAYER", "投屏指令: 停止并退出播放器")
        playbackGeneration++
        pendingNavigation = {
            if (currentPlayerFragment() != null) popPlayer()
        }
        onHostResumed()
    }

    override fun onCastSetSpeed(speed: Float) {
        if (!canNavigate()) return
        CastDebugLog.log("PLAYER", "投屏指令: 倍速 -> ${speed}x")
        currentPlayerFragment()?.castSetSpeed(speed)
    }

    override fun onCastSetDanmaku(enabled: Boolean) {
        if (!canNavigate()) return
        CastDebugLog.log("PLAYER", "投屏指令: 弹幕 -> $enabled")
        currentPlayerFragment()?.castSetDanmaku(enabled)
    }

    override fun onCastSetQuality(qn: Int) {
        if (!canNavigate()) return
        CastDebugLog.log("PLAYER", "投屏指令: 清晰度 -> qn=$qn")
        currentPlayerFragment()?.castSetQuality(qn)
    }

    override fun getCastPlaybackState(): CastPlaybackState {
        return currentPlayerFragment()?.getCastPlaybackState() ?: CastPlaybackState()
    }
}
