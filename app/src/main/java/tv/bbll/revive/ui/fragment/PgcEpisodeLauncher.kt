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
        item.kind == MediaKind.PGC -> {
            val progress = item.progressEntry(act.library.history())
            val resume = when {
                item.resumeSec < 0 -> -1L
                item.feedId is tv.bbll.revive.ui.adapter.FeedEntryId.History && item.epId > 0 ->
                    (progress?.resume ?: item.resumeSec).takeIf { it > 0 } ?: -1L
                else -> item.resumeSec
            }
            launcher.open(item.seasonId, item.title, if (item.seasonCard) 0 else item.epId, resume, item.aid, item.cid)
        }
        item.kind == MediaKind.LIVE && item.roomId > 0 ->
            act.openLivePlayer(item.roomId, item.title, item.upName, item.upMid)
        item.kind == MediaKind.USER && (item.upMid.toLongOrNull() ?: 0L) > 0 ->
            act.openUpSpace(item.upMid, item.title)
        item.kind == MediaKind.VIDEO && (item.bvid.isNotBlank() || item.aid > 0) -> {
                val history = item.feedId is tv.bbll.revive.ui.adapter.FeedEntryId.History
                val mark = item.progressEntry(act.library.history())
                val cid = mark?.cid?.takeIf { it > 0 && item.resumeSec >= 0 } ?: item.cid
                val resume = when {
                    item.resumeSec < 0 -> -1L
                    mark != null -> mark.resume.takeIf { it > 0 } ?: -1L
                    history && item.watched -> -1L
                    else -> item.resumeSec
                }
                act.openVideoPlayer(item.bvid, item.aid, cid, item.title, item.upName, resume,
                    bypassDetail = item.feedId == null && item.resumeSec != 0L, preferLatestPart = false)
            }
        else -> Toast.makeText(act, "暂时无法打开此内容", Toast.LENGTH_SHORT).show()
    }
}

/** Open a validated detail page. A deliberate resume skips the extra step. */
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
        if (fragment.view == null) return
        val owner = fragment.viewLifecycleOwner
        val mid = act.library.owner
        val stack = act.supportFragmentManager.backStackEntryCount
        fun active() = request == generation &&
            owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            mid == act.library.owner && stack == act.supportFragmentManager.backStackEntryCount &&
            !act.supportFragmentManager.isStateSaved

        if (!active()) return
        if (epId > 0 && resumeSec != 0L) {
            act.openPgcPlayer(epId, seasonId, cid, aid, title, resumeSec)
            return
        }
        if (seasonId <= 0 && epId <= 0) {
            Toast.makeText(act, "缺少剧集信息，暂时无法播放", Toast.LENGTH_SHORT).show()
            return
        }
        networkManager.getVideoEpisodes(seasonId.takeIf { it > 0 }, epId.takeIf { seasonId <= 0 }, object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
            override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                if (!active()) return
                val season = response?.takeIf { it.code == 0 }?.result
                if (season != null && (season.season_id <= 0 || (seasonId > 0 && season.season_id != seasonId))) {
                    Toast.makeText(act, "返回的剧集与所选作品不符，请刷新后重试", Toast.LENGTH_SHORT).show()
                    return
                }
                if (season == null) {
                    fragment.notice(response?.message.orEmpty().ifBlank { "获取剧集详情失败" })
                    return
                }
                fragment.showSeason(act, season, epId, title)
            }

            override fun onFailure(th: Throwable?) {
                if (active()) Toast.makeText(act, "获取剧集详情失败，请稍后重试", Toast.LENGTH_SHORT).show()
            }
        })
    }
}
