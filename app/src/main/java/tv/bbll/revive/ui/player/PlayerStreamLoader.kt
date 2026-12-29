package tv.bbll.revive.ui.player

import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.player.WatchingTotalNumberModel
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.model.video.quality.FnvalGenerator
import tv.bbll.revive.model.video.quality.VideoQuality
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.Base2Response
import tv.bbll.revive.network.response.BaseResponse

/**
 * Encapsulates VOD, PGC, video detail, and live watching-count network calls
 * for [VideoPlayerFragment], keeping lifecycle guards and error formatting in one place.
 */
internal class PlayerStreamLoader(
    private val networkManager: NetworkManager,
    private val isHostAlive: () -> Boolean
) {
    companion object {
        internal fun deliverDetail(
            response: BaseResponse<VideoDetailModel>?,
            onDetail: (VideoDetailModel) -> Unit,
            onError: (String) -> Unit
        ) {
            val detail = response?.data
            if (response?.code == 0 && detail?.view != null) {
                onDetail(detail)
            } else {
                val reason = response?.message.orEmpty().ifBlank {
                    if (response == null) "空响应" else "无可用视频信息（${response.code}）"
                }
                onError("获取视频详情失败：$reason")
            }
        }
    }

    fun loadVideoDetail(
        aid: Long?,
        bvid: String?,
        onDetail: (VideoDetailModel) -> Unit,
        onError: (String) -> Unit
    ) {
        networkManager.getVideoDetail(
            aid,
            bvid,
            object : NetResultCallback<BaseResponse<VideoDetailModel>> {
                override fun onResponse(response: BaseResponse<VideoDetailModel>?) {
                    if (!isHostAlive()) return
                    deliverDetail(response, onDetail, onError)
                }

                override fun onFailure(th: Throwable?) {
                    if (!isHostAlive()) return
                    onError("获取视频详情失败: ${th?.message}")
                }
            }
        )
    }

    fun fetchWatchingNumber(
        aid: Long?,
        bvid: String?,
        cid: Long,
        onTotal: (String) -> Unit
    ) {
        if (cid <= 0L) return
        networkManager.getWatchingNumber(
            aid,
            bvid,
            cid,
            object : NetResultCallback<BaseResponse<WatchingTotalNumberModel>> {
                override fun onResponse(response: BaseResponse<WatchingTotalNumberModel>?) {
                    if (!isHostAlive()) return
                    val total = response?.data?.total.orEmpty()
                    if (total.isNotEmpty()) {
                        onTotal(total)
                    }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    fun loadVodPlayInfo(
        aid: Long?,
        bvid: String?,
        cid: Long,
        selectedQuality: Int,
        onSuccess: (PlayInfoModel) -> Unit,
        onError: (String) -> Unit
    ) {
        val vq = VideoQuality.entries.firstOrNull { it.code == selectedQuality } ?: VideoQuality.Q1080P
        val fnval = FnvalGenerator.getFnval(vq)
        networkManager.getVideoPlayInfo(
            aid,
            bvid,
            cid,
            selectedQuality,
            fnval,
            1,
            object : NetResultCallback<BaseResponse<PlayInfoModel>> {
                override fun onResponse(response: BaseResponse<PlayInfoModel>?) {
                    if (!isHostAlive()) return
                    val info = response?.data
                    if (info == null) {
                        onError("获取播放地址失败: ${response?.message ?: "空响应"}")
                        return
                    }
                    onSuccess(info)
                }

                override fun onFailure(th: Throwable?) {
                    if (!isHostAlive()) return
                    onError("获取播放地址失败: ${th?.message}")
                }
            }
        )
    }

    fun loadPgcPlayInfo(
        epId: Long,
        seasonId: Long?,
        cid: Long?,
        aid: Long?,
        bvid: String?,
        selectedQuality: Int,
        onPlayInfo: (PlayInfoModel) -> Unit,
        onEpisodesDetail: (EpisodesDetailModel) -> Unit,
        onError: (String) -> Unit
    ) {
        val vq = VideoQuality.entries.firstOrNull { it.code == selectedQuality } ?: VideoQuality.Q1080P
        val fnval = FnvalGenerator.getFnval(vq)
        networkManager.getVideoPlayPgcInfo(
            aid,
            bvid,
            epId,
            cid,
            selectedQuality,
            fnval,
            1,
            object : NetResultCallback<Base2Response<PlayInfoModel>> {
                override fun onResponse(response: Base2Response<PlayInfoModel>?) {
                    if (!isHostAlive()) return
                    val info = response?.result
                    if (info == null) {
                        onError("获取番剧播放地址失败: ${response?.message ?: "空响应"}")
                        return
                    }
                    onPlayInfo(info)
                }

                override fun onFailure(th: Throwable?) {
                    if (!isHostAlive()) return
                    onError("获取番剧播放地址失败: ${th?.message}")
                }
            }
        )

        // Fetch episode metadata in background to fill title / cid if missing
        networkManager.getVideoEpisodes(
            seasonId,
            epId,
            object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
                override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                    if (!isHostAlive()) return
                    val detail = response?.result ?: return
                    onEpisodesDetail(detail)
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }
}
