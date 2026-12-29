package tv.bbll.revive.ui

import android.content.Context
import android.widget.Toast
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
    private val context: Context,
    private val isHostAlive: () -> Boolean,
    private val currentPlayerFragment: () -> VideoPlayerFragment?,
    private val popPlayerImmediate: () -> Unit,
    private val popPlayer: () -> Unit,
    private val postDelayed: (Long, () -> Unit) -> Unit,
    private val openLivePlayer: (roomId: Long, title: String) -> Unit,
    private val openPgcPlayer: (epId: Long, seasonId: Long, cid: Long, aid: Long, title: String, resumeSec: Long) -> Unit,
    private val openVideoPlayer: (bvid: String, aid: Long, cid: Long, title: String, resumeSec: Long) -> Unit
) : CastPlayerBridge {

    override fun onCastPlay(request: CastPlayRequest) {
        if (!isHostAlive()) return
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
        Toast.makeText(context, "收到投屏: $label", Toast.LENGTH_SHORT).show()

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
            postDelayed(400L) { currentPlayerFragment()?.castSetDanmaku(dm) }
        }
    }

    override fun onCastPause() {
        CastDebugLog.log("PLAYER", "投屏指令: 暂停")
        currentPlayerFragment()?.castPause()
    }

    override fun onCastResume() {
        CastDebugLog.log("PLAYER", "投屏指令: 继续播放")
        currentPlayerFragment()?.castResume()
    }

    override fun onCastSeek(positionMs: Long) {
        CastDebugLog.log("PLAYER", "投屏指令: Seek -> ${positionMs}ms")
        currentPlayerFragment()?.castSeekTo(positionMs)
    }

    override fun onCastStop() {
        CastDebugLog.log("PLAYER", "投屏指令: 停止并退出播放器")
        if (currentPlayerFragment() != null && isHostAlive()) {
            popPlayer()
        }
    }

    override fun onCastSetSpeed(speed: Float) {
        CastDebugLog.log("PLAYER", "投屏指令: 倍速 -> ${speed}x")
        currentPlayerFragment()?.castSetSpeed(speed)
    }

    override fun onCastSetDanmaku(enabled: Boolean) {
        CastDebugLog.log("PLAYER", "投屏指令: 弹幕 -> $enabled")
        currentPlayerFragment()?.castSetDanmaku(enabled)
    }

    override fun onCastSetQuality(qn: Int) {
        CastDebugLog.log("PLAYER", "投屏指令: 清晰度 -> qn=$qn")
        currentPlayerFragment()?.castSetQuality(qn)
    }

    override fun getCastPlaybackState(): CastPlaybackState {
        return currentPlayerFragment()?.getCastPlaybackState() ?: CastPlaybackState()
    }
}
