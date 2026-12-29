package tv.bbll.revive.ui.fragment

import android.widget.Toast
import androidx.fragment.app.Fragment
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.Base2Response
import tv.bbll.revive.ui.MainActivity

/**
 * Shared season-to-first-episode launcher used by [SeriesLaneFragment] and [AllSeriesFragment]
 * to resolve a PGC season ID into a playable episode (with optional fallback AID).
 */
internal object PgcEpisodeLauncher {

    fun openSeasonOrAid(
        fragment: Fragment,
        networkManager: NetworkManager,
        seasonId: Long,
        fallbackAid: Long,
        title: String
    ) {
        val act = fragment.activity as? MainActivity ?: return
        if (seasonId > 0L) {
            networkManager.getVideoEpisodes(
                seasonId,
                null,
                object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
                    override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                        if (!fragment.isAdded) return
                        val firstEp = response?.result?.episodes?.firstOrNull()
                        if (firstEp != null) {
                            act.openVideoPlayer(
                                firstEp.bvid.orEmpty(),
                                firstEp.aid,
                                firstEp.cid,
                                "$title ${firstEp.long_title.orEmpty()}".trim(),
                                title
                            )
                        } else if (fallbackAid > 0L) {
                            act.openVideoPlayer("", fallbackAid, 0L, title, "")
                        } else {
                            Toast.makeText(fragment.requireContext(), "暂无可播放剧集", Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun onFailure(th: Throwable?) {
                        if (!fragment.isAdded) return
                        if (fallbackAid > 0L) {
                            act.openVideoPlayer("", fallbackAid, 0L, title, "")
                        } else {
                            Toast.makeText(fragment.requireContext(), "获取剧集详情失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        } else if (fallbackAid > 0L) {
            act.openVideoPlayer("", fallbackAid, 0L, title, "")
        }
    }
}
