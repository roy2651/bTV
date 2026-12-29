package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.koin.android.ext.android.inject
import tv.bbll.revive.R
import tv.bbll.revive.model.lane.LaneInfoModel
import tv.bbll.revive.model.series.SeriesTypeEnum
import tv.bbll.revive.model.series.timeline.SeriesTimeLineModel
import tv.bbll.revive.model.series.timeline.TimeLineADayModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetLaneWrapper
import tv.bbll.revive.network.response.GetTimeLineWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay
import java.util.regex.Pattern

/**
 * Vertical 3:4 poster lane browser for 番剧 (seriesType=1) and 影视 (seriesType=2),
 * faithful to original BBLL:
 *  - Uses only `getLane` (avoiding duplicate "我的追剧"/"番剧推荐" rows)
 *  - Focusable/clickable category headers (`番剧推荐 >`, `国创推荐 >`, `电影 >`, etc.) opening AllSeriesFragment
 *  - Ensures scrolling back up to row 0 always reveals the top category header
 *  - Inserts interactive 「新番更新表」 day-selector timeline row in 番剧 tab
 */
class SeriesLaneFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var laneAdapter: SeriesLaneAdapter

    private var seriesType: Int = 1 // 1=番剧, 2=影视
    private var nextCursor: Long = 0L
    private var hasNext: Boolean = true
    private var loading: Boolean = false
    private var timelineInserted: Boolean = false
    private var pendingTimelineDays: List<TimeLineADayModel>? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = FrameLayout(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        inflater.inflate(R.layout.fragment_base_list, root, true)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        seriesType = arguments?.getInt(ARG_SERIES_TYPE, 1) ?: 1

        recyclerView = view.findViewById(R.id.recyclerView)
        val lm = LinearLayoutManager(requireContext())
        recyclerView.layoutManager = lm
        recyclerView.setItemViewCacheSize(8)

        laneAdapter = SeriesLaneAdapter(
            onCardClick = { card -> openSeriesCard(card) },
            onMoreClick = { type -> (activity as? MainActivity)?.openAllSeries(type) },
            onFirstLaneFocused = {
                // Guarantee row 0's category header is never clipped off-screen when navigating back up
                recyclerView.smoothScrollToPosition(0)
            }
        )
        recyclerView.adapter = laneAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasNext && nextCursor > 0L) {
                    val last = lm.findLastVisibleItemPosition()
                    if (last >= laneAdapter.itemCount - 2) {
                        loadLanes(append = true)
                    }
                }
            }
        })

        RefreshSpinnerOverlay.show(view)
        loadInitial()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    fun refresh() {
        if (!isAdded || !::recyclerView.isInitialized) return
        nextCursor = 0L
        hasNext = true
        timelineInserted = false
        pendingTimelineDays = null
        RefreshSpinnerOverlay.show(view)
        recyclerView.scrollToPosition(0)
        loadInitial()
    }

    private fun loadInitial() {
        nextCursor = 0L
        hasNext = true
        timelineInserted = false
        pendingTimelineDays = null
        laneAdapter.clear()
        loadLanes(append = false)
        if (seriesType == 1) {
            loadBangumiTimeline()
        }
    }

    private fun loadBangumiTimeline() {
        networkManager.getSeriesTimeLine(object : NetResultCallback<GetTimeLineWrapper> {
            override fun onResponse(response: GetTimeLineWrapper?) {
                if (!isAdded) return
                val rawDays = response?.result.orEmpty()
                if (rawDays.isEmpty()) return

                // Build 8-slot list: [最近更新, 周一, 周二, 周三, 周四, 周五, 周六, 周日]
                val recentEpisodes = mutableListOf<SeriesTimeLineModel>()
                val byWeekday = arrayOfNulls<TimeLineADayModel>(8)
                for (day in rawDays) {
                    val dow = day.day_of_week
                    val eps = day.episodes.orEmpty()
                    for (ep in eps) {
                        ep.dayOfWeek = dow
                        if (ep.published == 1) {
                            recentEpisodes.add(ep)
                        }
                    }
                    if (dow in 1..7) {
                        // Prefer today / latest week entry if multiple weeks exist
                        if (byWeekday[dow] == null || day.is_today() == 1 || day.date_ts > (byWeekday[dow]?.date_ts ?: 0L)) {
                            byWeekday[dow] = day
                        }
                    }
                }
                recentEpisodes.sortByDescending { it.pub_ts }
                val recentDay = TimeLineADayModel().apply {
                    day_of_week = 0
                    episodes = recentEpisodes.take(20)
                }
                val ordered = mutableListOf(recentDay)
                for (d in 1..7) {
                    ordered.add(byWeekday[d] ?: TimeLineADayModel().apply {
                        day_of_week = d
                        episodes = emptyList()
                    })
                }
                pendingTimelineDays = ordered
                maybeInsertTimeline()
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    private fun maybeInsertTimeline() {
        if (timelineInserted) return
        val days = pendingTimelineDays ?: return
        if (laneAdapter.itemCount >= 1) {
            timelineInserted = true
            laneAdapter.insertAt(1, SeriesLaneEntry.TimelineLane(days))
        }
    }

    private fun parseMoreSeriesType(mod: LaneInfoModel): Int {
        val header = mod.headers?.firstOrNull() ?: return 0
        val url = header.url.orEmpty()
        if (!url.contains("index_type")) return 0
        var type = 0
        val m = INDEX_TYPE_PATTERN.matcher(url)
        while (m.find()) {
            type = m.group().toIntOrNull() ?: type
        }
        if (type == SeriesTypeEnum.Anime.type) {
            val am = AREA_PATTERN.matcher(url)
            while (am.find()) {
                if (am.group() == "1,6,7") {
                    type = SeriesTypeEnum.ChinaAnime.type
                }
            }
        }
        return type
    }

    private fun loadLanes(append: Boolean) {
        loading = true
        networkManager.getLane(
            seriesType,
            if (append) 1 else 0,
            nextCursor,
            object : NetResultCallback<BaseResponse<GetLaneWrapper>> {
                override fun onResponse(response: BaseResponse<GetLaneWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val data = response?.data
                    hasNext = (data?.has_next ?: 0) == 1
                    nextCursor = data?.next_cursor ?: 0L
                    val lanes = data?.modules.orEmpty().mapNotNull { mod ->
                        val items = mod.items.orEmpty()
                            .filter { !it.title.isNullOrBlank() && !it.cover.isNullOrBlank() }
                            .map {
                                SeriesPosterCard(
                                    title = it.title.orEmpty(),
                                    subtitle = it.subTitle.orEmpty()
                                        .ifEmpty { it.desc.orEmpty() }
                                        .ifEmpty { it.new_ep?.index_show.orEmpty() },
                                    coverUrl = it.cover.orEmpty(),
                                    badgeText = it.badge_info?.text.orEmpty(),
                                    badgeColorHex = it.badge_info?.bg_color.orEmpty(),
                                    seasonId = it.season_id,
                                    aid = it.oid
                                )
                            }
                        val title = mod.title.orEmpty().trim()
                        if (items.isEmpty() || title.isEmpty()) null
                        else SeriesLaneEntry.NormalLane(
                            moduleId = mod.module_id,
                            title = title,
                            moreSeriesType = parseMoreSeriesType(mod),
                            items = items
                        )
                    }
                    laneAdapter.appendLanes(lanes)
                    if (!append) {
                        RefreshSpinnerOverlay.hide(view)
                        maybeInsertTimeline()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
                    Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun openSeriesCard(card: SeriesPosterCard) {
        PgcEpisodeLauncher.openSeasonOrAid(
            fragment = this,
            networkManager = networkManager,
            seasonId = card.seasonId,
            fallbackAid = card.aid,
            title = card.title
        )
    }

    companion object {
        private const val ARG_SERIES_TYPE = "series_type"
        private val INDEX_TYPE_PATTERN = Pattern.compile("(?<=index_type=).*?(?=&|$)")
        private val AREA_PATTERN = Pattern.compile("(?<=area=).*?(?=&|$)")

        fun newInstance(seriesType: Int): SeriesLaneFragment = SeriesLaneFragment().apply {
            arguments = Bundle().apply { putInt(ARG_SERIES_TYPE, seriesType) }
        }
    }
}
