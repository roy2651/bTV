package tv.bbll.revive.ui.player

import android.os.SystemClock
import tv.bbll.revive.AppState
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse

/**
 * Throttles and dispatches Bilibili playback heartbeat / watch-history reports
 * for [VideoPlayerFragment].
 */
internal class PlayerHeartbeatReporter(
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val isLiveProvider: () -> Boolean,
    private val mediaProvider: () -> MediaSnapshot
) {
    data class MediaSnapshot(
        val aid: Long,
        val bvid: String,
        val cid: Long,
        val epId: Long,
        val seasonId: Long,
        val title: String
    )

    private var playStartTsSec: Long = System.currentTimeMillis() / 1000L
    private var initialHistoryReportedForCid: Long = 0L
    private var lastHeartbeatElapsedMs: Long = 0L

    fun reportInitialIfNeeded(cid: Long, positionSec: Long) {
        if (isLiveProvider() || cid <= 0L) return
        if (initialHistoryReportedForCid != cid) {
            initialHistoryReportedForCid = cid
            playStartTsSec = System.currentTimeMillis() / 1000L
            reportProgress(positionSec, force = true)
        }
    }

    fun reportProgress(seconds: Long, force: Boolean = false) {
        if (isLiveProvider() || !appState.isLogin) return
        val media = mediaProvider()
        if ((media.aid <= 0L && media.bvid.isEmpty()) || media.cid <= 0L) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastHeartbeatElapsedMs < MIN_INTERVAL_MS) return
        lastHeartbeatElapsedMs = now

        val vm = VideoModel().apply {
            aid = media.aid
            bvid = media.bvid
            cid = media.cid
            epid = media.epId
            sid = media.seasonId
            title = media.title
        }
        val posSec = seconds.coerceAtLeast(0L)
        networkManager.playHeartbeat(
            vm,
            appState.userMid,
            posSec,
            0,
            playStartTsSec,
            0,
            object : NetResultCallback<BaseResponse<String>> {
                override fun onResponse(response: BaseResponse<String>?) {}
                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    companion object {
        private const val MIN_INTERVAL_MS = 2500L
    }
}
