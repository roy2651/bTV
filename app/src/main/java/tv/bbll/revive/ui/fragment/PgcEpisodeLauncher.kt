package tv.bbll.revive.ui.fragment

import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.Base2Response
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaKind

/** The visible card carries its own type even when the selected search tab changes. */
internal fun Fragment.openMediaCard(item: MediaCardItem, launcher: PgcEpisodeLauncher) {
    val act = activity as? MainActivity ?: return
    if (act.supportFragmentManager.isStateSaved) return
    launcher.cancelPending()
    when {
        item.kind == MediaKind.PGC -> launcher.open(item.seasonId, item.title, item.epId, item.resumeSec, item.aid, item.cid)
        item.kind == MediaKind.LIVE && item.roomId > 0 ->
            act.openLivePlayer(item.roomId, item.title, item.upName, item.upMid)
        item.kind == MediaKind.USER && (item.upMid.toLongOrNull() ?: 0L) > 0 ->
            act.openUpSpace(item.upMid, item.title)
        item.kind == MediaKind.VIDEO && (item.bvid.isNotBlank() || item.aid > 0) ->
            act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, item.resumeSec)
        else -> Toast.makeText(act, "暂时无法打开此内容", Toast.LENGTH_SHORT).show()
    }
}

/** Resolve a season only if an episode was not already supplied by the card. */
internal class PgcEpisodeLauncher(
    private val fragment: Fragment,
    private val networkManager: NetworkManager
) {
    private var generation = 0

    fun cancelPending() {
        generation++
    }

    fun open(
        seasonId: Long,
        title: String,
        epId: Long = 0,
        resumeSec: Long = 0,
        aid: Long = 0,
        cid: Long = 0
    ) {
        val act = fragment.activity as? MainActivity ?: return
        val request = ++generation
        val owner = fragment.viewLifecycleOwner
        fun active() = request == generation &&
            owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !act.supportFragmentManager.isStateSaved

        if (!active()) return
        if (epId > 0) {
            act.openPgcPlayer(epId, seasonId, cid, aid, title, resumeSec)
            return
        }
        if (seasonId <= 0) {
            Toast.makeText(act, "缺少剧集信息，暂时无法播放", Toast.LENGTH_SHORT).show()
            return
        }
        networkManager.getVideoEpisodes(seasonId, null, object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
            override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                if (!active()) return
                val season = response?.takeIf { it.code == 0 }?.result
                if (season != null && season.season_id != seasonId) {
                    Toast.makeText(act, "返回的剧集与所选作品不符，请刷新后重试", Toast.LENGTH_SHORT).show()
                    return
                }
                val first = season?.episodes?.firstOrNull { it != null && it.id > 0L }
                if (first == null) {
                    val reason = response?.takeIf { it.code != 0 }?.message.orEmpty()
                    Toast.makeText(act, reason.ifBlank { "暂无可播放剧集" }, Toast.LENGTH_SHORT).show()
                    return
                }
                val label = first.long_title.orEmpty().ifBlank { first.title.orEmpty() }
                act.openPgcPlayer(first.id, seasonId, first.cid, first.aid, "$title $label".trim())
            }

            override fun onFailure(th: Throwable?) {
                if (active()) Toast.makeText(act, "获取剧集详情失败，请稍后重试", Toast.LENGTH_SHORT).show()
            }
        })
    }
}
