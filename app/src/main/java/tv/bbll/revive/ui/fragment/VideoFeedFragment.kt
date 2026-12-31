package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.data.card
import tv.bbll.revive.data.entry
import tv.bbll.revive.ui.player.specs
import tv.bbll.revive.ui.player.PlayerStreamLoader
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.R
import tv.bbll.revive.model.series.FollowSeriesResult
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.*
import tv.bbll.revive.ui.adapter.FeedEntryId
import tv.bbll.revive.ui.adapter.FeedRemovals
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.ui.view.GridPaging
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay

class VideoFeedFragment : Fragment() {

    enum class FeedType {
        UHD, RECOMMEND, INTEREST, HOT, BANGUMI, CINEMA, RANKING, HISTORY, FAVORITE, FOLLOWING_BANGUMI, FOLLOWING_CINEMA, LATER_WATCH
    }

    private val networkManager: NetworkManager by inject()
    private val pgcLauncher by lazy { PgcEpisodeLauncher(this, networkManager) }
    private val extApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val library: tv.bbll.revive.data.WatchLibrary by inject()
    private var strip: FeedStrip? = null
    private var interests: InterestStrip? = null
    private var usePopular = false
    private var popularPage: PageRequests.Request? = null
    private lateinit var recyclerView: GridFocusRecyclerView
    private lateinit var paging: GridPaging
    private lateinit var adapter: VideoGridAdapter

    private var feedType: FeedType = FeedType.RECOMMEND
    private var zoneRid: Int = 0
    private val pages = PageRequests()
    private var localHistory = false
    private var historyViewAt = 0L
    private val seenHistoryKeys = HashSet<FeedEntryId>()
    private var removals = FeedRemovals()
    private var displayedMid = 0L
    private var selectedFolder = 0L
    private var days = 0
    private var keyword = ""
    private var clearing = false
    private val specs = listOf("全部", "4K", "8K", "HDR", "杜比视界", "60帧", "Hi-Res")
    private var spec = "全部"
    private var verifiedOnly = false
    private var verifying = 0
    private var feedInitialized = false
    private var filteredPages = 0
    private val loadNextPage: () -> Unit = { loadData(append = true) }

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
        feedType = FeedType.valueOf(arguments?.getString(ARG_TYPE) ?: FeedType.RECOMMEND.name)
        zoneRid = arguments?.getInt(ARG_RID, 0) ?: 0
        removals = FeedRemovals()
        historyViewAt = 0L
        seenHistoryKeys.clear()

        recyclerView = view.findViewById(R.id.recyclerView)
        val grid = GridLayoutManager(requireContext(), 4)
        recyclerView.layoutManager = grid
        recyclerView.setHasFixedSize(true)
        recyclerView.setItemViewCacheSize(16)
        paging = GridPaging(recyclerView, loadNextPage)
        if (feedType == FeedType.RECOMMEND && parentFragment is HomeFragment) {
            paging.showBrowseHint()
            recyclerView.onTopEdgeEscape = {
                parentFragment?.view?.findViewById<View>(R.id.change_batch)?.requestFocus()
                Unit
            }
        }

        val supportsDelete = feedType == FeedType.HISTORY ||
            feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI ||
            feedType == FeedType.FOLLOWING_CINEMA ||
            feedType == FeedType.LATER_WATCH

        if (feedType == FeedType.UHD) {
            strip = FeedStrip(recyclerView) { focusParentTab() }
            uhdActions()
        }
        if (feedType == FeedType.INTEREST) {
            val row = FeedStrip(recyclerView) { focusParentTab() }
            interests = InterestStrip(this, row, library) {
                adapter.submitList(emptyList())
                refresh()
            }.also { it.show() }
        }
        if (supportsDelete) strip = FeedStrip(recyclerView) { focusParentTab() }
        if (feedType == FeedType.HISTORY) {
            localHistory = library.owner == 0L
            historyActions()
        }
        if (feedType == FeedType.LATER_WATCH) laterActions()
        if (feedType == FeedType.FOLLOWING_CINEMA) {
            strip?.show("", listOf("本机收藏的影视" to { showSavedSeries(pgcLauncher) }))
        }
        adapter = VideoGridAdapter(onLongClick = { item ->
            if (feedType == FeedType.HISTORY && localHistory) localHistoryActions(item)
            else videoActions(item, if (feedType == FeedType.RECOMMEND || interests != null) ::refresh else null,
                if (supportsDelete) ({ showDeleteConfirmDialog(item) }) else null,
                if (feedType == FeedType.UHD) ({ verifySource(item) }) else null,
                foldersChanged = if (feedType == FeedType.FAVORITE) ::refresh else ({}))
        }) { item -> openMediaCard(item, pgcLauncher) }
        recyclerView.adapter = adapter
        if (feedType == FeedType.HISTORY) library.changes.observe(viewLifecycleOwner) {
            if (localHistory) loadData(false)
        }

        if (feedType != FeedType.UHD && interests == null) loadData(append = false)
    }

    override fun onResume() {
        super.onResume()
        if ((feedType == FeedType.UHD || interests != null) && !feedInitialized) {
            feedInitialized = true
            refresh()
        }
    }

    private fun uhdActions() {
        val choices = specs.map { type ->
            type to { spec = type; uhdActions(); refresh() }
        }
        val toggle = (if (verifiedOnly) "仅已核实" else "含搜索结果") to {
            verifiedOnly = !verifiedOnly
            uhdActions()
            refresh()
        }
        strip?.show("片源", if (spec in listOf("全部", "4K")) choices else choices + toggle, specs.indexOf(spec))
    }

    private fun verifySource(item: MediaCardItem) {
        val owner = library.owner
        val token = ++verifying
        val loader = PlayerStreamLoader(networkManager) { token == verifying && isResumed && view != null && owner == library.owner }
        val aid = item.aid.takeIf { it > 0 }
        val bv = item.bvid.takeIf { it.isNotBlank() }
        if (bv == null && aid == null) return
        notice("正在核实首个分 P 的片源…")
        loader.loadVideoDetail(aid, bv, { detail ->
            val cid = tv.bbll.revive.ui.player.VideoCidResolver.resolve(0, detail.view).cid
            if (cid <= 0) return@loadVideoDetail notice("未获取到分 P 信息")
            loader.loadVodPlayInfo(aid, bv, cid, 127, { info ->
                val tags = info.specs()
                notice(if (tags.isEmpty()) "平台未返回超高清规格" else "片源提供 ${tags.joinToString(" · ")}，可播放档位以账号与设备为准")
                if (tags.isNotEmpty()) {
                    library.remember("specs", item.entry().copy(cid = cid, specs = tags), 120)
                    adapter.submitList(adapter.snapshot().map { if (it == item) it.copy(badge = tags.joinToString(" · ")) else it })
                }
            }, { notice("暂时无法核实片源") })
        }, { notice("暂时无法获取视频详情") })
    }

    private fun focusParentTab() {
        val tabs = parentFragment?.view?.findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabLayout) ?: return
        (tabs.getChildAt(0) as? ViewGroup)?.getChildAt(tabs.selectedTabPosition)?.requestFocus()
    }

    private fun historyActions() {
        fun update() { historyActions(); refresh() }
        val source = if (library.owner == 0L) "登录同步历史" else if (localHistory) "查看云端" else "查看本机"
        strip?.show(if (localHistory) "本机" else "云端", listOf(
            source to {
                if (library.owner == 0L) (activity as? tv.bbll.revive.ui.MainActivity)?.openSignIn()
                else {
                    localHistory = !localHistory
                    adapter.submitList(emptyList())
                    update()
                }
                Unit
            },
            (if (days == 0) "全部日期" else "近 $days 天") to {
                val choices = listOf(0, 1, 7, 30, 90)
                TvDialogs.showOptionList(requireContext(), "观看时间", choices.map { if (it == 0) "不限" else "近 $it 天" },
                    choices.indexOf(days)) { days = choices[it]; update() }
            },
            keyword.ifBlank { "搜索标题或 UP 主" } to {
                TvDialogs.input(requireContext(), "搜索历史", keyword) { keyword = it; update() }
            },
            "重置" to { days = 0; keyword = ""; update() }
        ) + if (localHistory) emptyList() else listOf(
            "继续查找" to { if (pages.canAppend) loadNextPage() else notice("没有更多记录") }
        ))
    }

    private fun laterActions() {
        strip?.show("", listOf("顺序播放" to {
            val queue = adapter.snapshot().filter { it.kind == tv.bbll.revive.ui.adapter.MediaKind.VIDEO && it.aid > 0 }
            val first = queue.firstOrNull()
            if (first == null) notice("暂无可播放视频") else {
                val mark = library.find(first.aid, first.bvid)
                (activity as? tv.bbll.revive.ui.MainActivity)?.openVideoPlayer(first.bvid, first.aid, mark?.cid ?: first.cid,
                    first.title, first.upName, mark?.resume ?: first.resumeSec, true, queue.drop(1))
            }
        }, "清理已看完" to { clearFinished() }))
    }

    private fun clearFinished() {
        if (clearing) return notice("正在清理")
        val owner = displayedMid
        val client = networkManager.httpClient
        if (owner <= 0 || owner != library.owner) return notice("请重新登录")
        val watched = adapter.snapshot().filter { it.canClearFromLater(library.history()) }.mapNotNull { it.feedId as? FeedEntryId.WatchLater }.distinct()
        if (watched.isEmpty()) return notice("没有可清理的单分 P 完播视频")
        TvDialogs.showConfirm(requireContext(), "清理已看完", "从稍后观看移除 ${watched.size} 个已看完的视频？多分 P 和进度不明的视频会保留。", isDanger = true) {
            if (!isResumed || clearing || owner != library.owner || client !== networkManager.httpClient) return@showConfirm
            viewLifecycleOwner.lifecycleScope.launch {
                clearing = true
                var removed = 0
                try {
                    for (id in watched) {
                        if (!isResumed || owner != library.owner || client !== networkManager.httpClient) return@launch
                        if (adapter.snapshot().none { it.feedId == id && it.canClearFromLater(library.history()) }) continue
                        val result = extApi.deleteLaterWatch(id.aid)
                        if (owner != library.owner || client !== networkManager.httpClient) return@launch
                        if (!result.ok) {
                            notice(result.message.ifBlank { "清理失败，已停止" })
                            break
                        }
                        adapter.removeItem(id)
                        removed++
                        kotlinx.coroutines.delay(300)
                    }
                    notice("已清理 $removed / ${watched.size} 个视频")
                    refresh()
                } finally { clearing = false }
            }
        }
    }

    private fun localHistoryActions(card: MediaCardItem): Boolean {
        val remove = if (card.seasonId > 0) "移除本机整季记录" else "移除本机该视频记录"
        actions(card.title, listOf(
            "从头播放" to { openMediaCard(card.copy(resumeSec = -1), pgcLauncher) },
            remove to { library.forget(card) }
        ))
        return true
    }

    override fun onDestroyView() {
        verifying++
        feedInitialized = false
        interests = null
        popularPage = null
        strip = null
        pages.reset()
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    fun enter() = view != null && paging.enter()

    fun refresh() {
        if (view == null) return
        recyclerView.lastAdapterPos = 0
        recyclerView.scrollToPosition(0)
        loadData(append = false)
    }

    private fun supportsPagination(): Boolean =
        interests != null || feedType == FeedType.UHD || feedType == FeedType.RECOMMEND || feedType == FeedType.HOT ||
            feedType == FeedType.BANGUMI || feedType == FeedType.CINEMA ||
            feedType == FeedType.HISTORY || feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA

    private fun loadRanking(zone: Int, success: (List<MediaCardItem>) -> Unit, failed: () -> Unit) {
        networkManager.getRanking(zone, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
            override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                if (response?.code != 0 || response.data == null) return failed()
                success(response.data.list.orEmpty().map { it.toCard() })
            }
            override fun onFailure(th: Throwable?) = failed()
        })
    }

    private fun loadData(append: Boolean) {
        val recommendations = feedType == FeedType.RECOMMEND
        val request = pages.begin(append, advanceOnRefresh = recommendations) ?: return
        val page = request.page
        paging.loading(append)
        if (!append) {
            removals.onRefreshStarted()
            historyViewAt = 0L
            filteredPages = 0
            seenHistoryKeys.clear()
            RefreshSpinnerOverlay.show(view)
        }
        var hasMore = supportsPagination()
        val ownerMid = appState.userMid
        val client = networkManager.httpClient
        fun current() = view != null && pages.isCurrent(request) && ownerMid == appState.userMid && client === networkManager.httpClient
        fun onLoaded(cards: List<MediaCardItem>, doAppend: Boolean) {
            if (!current()) return
            val more = hasMore && (cards.isNotEmpty() || feedType == FeedType.HISTORY || feedType == FeedType.UHD || usePopular)
            if (!pages.accept(request, more) || view == null) return
            if (!doAppend) displayedMid = ownerMid
            val visible = if (recommendations || interests != null) cards.personalized(library.rules()) else cards
            val incoming = if (usePopular && doAppend) {
                val previous = adapter.snapshot().map { it.bvid.ifBlank { it.aid.toString() } }.toSet()
                visible.filterNot { it.bvid.ifBlank { it.aid.toString() } in previous }
            } else visible
            adapter.submitList(removals.visibleItems(incoming), doAppend)
            if (incoming.isEmpty() && more && ++filteredPages <= 3) {
                if (!append) RefreshSpinnerOverlay.hide(view)
                loadNextPage()
                return
            }
            if (incoming.isNotEmpty()) filteredPages = 0
            if (interests != null && more && incoming.isEmpty()) {
                paging.failed("暂时没有匹配内容，按确定继续查找", loadNextPage)
            } else if ((recommendations || interests != null) && adapter.itemCount == 0 && library.rules().isNotEmpty()) {
                paging.failed("当前推荐均已过滤，按确定键管理规则") { ruleSettings(::refresh) }
            } else if (feedType == FeedType.UHD && more && adapter.itemCount == 0) {
                paging.failed("暂无匹配片源，按确定继续查找", loadNextPage)
            } else paging.completed(more, when {
                more -> "本页没有匹配项，可继续查找"
                feedType == FeedType.UHD && verifiedOnly -> "暂无已核实的片源，可切换为含搜索结果"
                feedType == FeedType.UHD -> "平台未返回该类片源，已播放或核实的片源会在这里显示"
                else -> "暂无内容"
            })
            if (!append) RefreshSpinnerOverlay.hide(view)
            if (usePopular && more && page < 4 && adapter.itemCount < 8 && incoming.isNotEmpty()) {
                recyclerView.post {
                    if (view != null && popularPage === request && pages.canAppend &&
                        ownerMid == library.owner && client === networkManager.httpClient) loadNextPage()
                }
            }
        }
        fun onFailed() {
            if (!current() || !pages.fail(request)) return
            RefreshSpinnerOverlay.hide(view)
            if (recommendations && !append && adapter.itemCount > 0) {
                // Keep the previous batch usable, including Down to load the page that failed.
                paging.completed(more = pages.canAppend)
                Toast.makeText(requireContext(), R.string.home_next_batch_failed, Toast.LENGTH_SHORT).show()
                return
            }
            paging.failed { loadData(append) }
        }
        when (feedType) {
            FeedType.UHD -> {
                val demo = tv.bbll.revive.model.WatchEntry(114317232047576L, "BV1VDdmY6EXf", 29579937692L,
                    title = "点击体验杜比视界与杜比全景声呈现的风景盛宴，沉浸自然回响！",
                    cover = "https://i1.hdslb.com/bfs/archive/026d51c7316e5007502cef27c16ab943a6897b47.jpg",
                    owner = "杜比Dolby", specs = listOf("4K", "杜比视界"))
                val known = (library.list("specs") + demo).distinctBy { it.bvid.ifBlank { it.aid.toString() } }.filter { !it.specs.isNullOrEmpty() && (spec == "全部" || spec in it.specs) }
                    .map {
                        val mark = library.find(it.aid, it.bvid)
                        it.card().copy(badge = it.specs.orEmpty().joinToString(" · "),
                            upName = it.owner.ifBlank { mark?.owner.orEmpty() },
                            coverUrl = it.cover.ifBlank { mark?.cover.orEmpty() })
                    }
                val first = if (append) emptyList() else known
                if (spec == "全部" || spec == "4K") {
                    networkManager.getHotVideos(page, 50, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                        override fun onFailure(th: Throwable?) {
                            if (first.isEmpty()) return onFailed()
                            hasMore = false
                            onLoaded(first, false)
                        }
                        override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                            if (response?.code != 0 || response.data == null) return onFailure(null)
                            if (!current()) return
                            hasMore = !response.data.no_more && !response.data.list.isNullOrEmpty()
                            val list = response.data.list.orEmpty().mapNotNull { v ->
                                val size = v.dimension ?: return@mapNotNull null
                                val w = size.optInt("width")
                                val h = size.optInt("height")
                                if (w <= 0 || h <= 0 || known.any { it.bvid == v.bvid || it.aid == v.aid }) return@mapNotNull null
                                val long = maxOf(w, h)
                                val short = minOf(w, h)
                                val tag = when {
                                    long >= 7680 && short >= 4320 && spec == "全部" -> "8K 原片"
                                    long >= 3840 && short >= 2160 -> "4K 原片"
                                    else -> return@mapNotNull null
                                }
                                v.toCard().copy(badge = tag)
                            }
                            onLoaded(first + list, append)
                        }
                    })
                    return
                }
                if (verifiedOnly) {
                    hasMore = false
                    return onLoaded(first, false)
                }
                val query = "$spec 演示"
                fun fallback() {
                    if (first.isEmpty()) return onFailed()
                    hasMore = false
                    onLoaded(first, false)
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    extApi.ensureBuvidCookies()
                    if (!current()) return@launch
                    networkManager.searchByTypeWbi(SearchType.Video, query, page, "totalrank", 0, 0, 0,
                    object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
                        override fun onFailure(th: Throwable?) = fallback()
                        override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                            if (!current()) return
                            if (response?.code != 0 || response.data == null) return fallback()
                            if (response.data.needsVerification()) {
                                notice("平台要求搜索验证，暂时仅显示已核实的片源")
                                hasMore = false
                                return onLoaded(first, append)
                            }
                            val raw = response.data.result.orEmpty()
                            hasMore = if (response.data.numPages > 0) page < response.data.numPages else raw.size >= 15
                            val list = raw.map { s ->
                                val name = androidx.core.text.HtmlCompat.fromHtml(s.title.orEmpty(), 0).toString()
                                MediaCardMapper.fromSearchItem(s, SearchType.Video, name).copy(badge = "待核实")
                            }.filter { c -> known.none { it.aid > 0 && it.aid == c.aid || it.bvid.isNotBlank() && it.bvid == c.bvid } }
                            onLoaded(first + list, append)
                        }
                    })
                }
            }
            FeedType.RECOMMEND -> networkManager.getRecommendVideos(page, 20, object : NetResultCallback<BaseResponse<RecommendListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<RecommendListDataModel<VideoModel>>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    val list = response.data.item.orEmpty()
                        .filter { v ->
                            !v.title.isNullOrBlank() &&
                                (!v.bvid.isNullOrBlank() || v.aid > 0L || v.id > 0L) &&
                                (!v.pic.isNullOrBlank() || !v.cover.isNullOrBlank())
                        }
                        .map { it.toCard() }
                    if (!append && list.isEmpty() && adapter.itemCount > 0) return onFailed()
                    onLoaded(list, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.HOT -> networkManager.getHotVideos(page, 20, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    hasMore = !response.data.no_more
                    onLoaded(response.data.list.orEmpty().map { it.toCard() }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.BANGUMI -> networkManager.getAllSeries(page, 1, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    onLoaded(response.data.list.orEmpty().map { MediaCardMapper.fromLaneItem(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.CINEMA -> networkManager.getAllSeries(page, 2, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    onLoaded(response.data.list.orEmpty().map { MediaCardMapper.fromLaneItem(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.INTEREST, FeedType.RANKING -> {
                popularPage = request
                if (!append) usePopular = false
                val author = interests?.author
                if (author != null) {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val result = extApi.fetchUserVideos(author.mid.toLong(), page, 20)
                        if (!current()) return@launch
                        if (!result.ok) return@launch onFailed()
                        hasMore = result.hasMore
                        onLoaded(result.entries.map {
                            MediaCardMapper.fromUserVideo(it, author.owner).copy(upMid = author.mid)
                        }, append)
                    }
                    return
                }
                val interest = interests
                if (interest != null) {
                    val zone = interest.zone
                    val term = Interests.zones.first { it.second == zone }.first
                    // Guests can receive a verification response instead of search results.
                    // Keep paging within one source and use the older ranking only as a last resort.
                    fun popular() {
                        usePopular = true
                        networkManager.getHotVideos(page, 50, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                            override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                                if (!current()) return
                                if (response?.code != 0 || response.data == null) return onFailure(null)
                                val all = response.data.list.orEmpty()
                                val cards = all.filter { Interests.matches(zone, it.category, it.subcategory) }.map { it.toCard() }
                                if (!append && cards.isEmpty()) return onFailure(null)
                                hasMore = !response.data.no_more && all.isNotEmpty()
                                onLoaded(cards, append)
                            }
                            override fun onFailure(th: Throwable?) {
                                if (!current()) return
                                if (append) return onFailed()
                                hasMore = false
                                loadRanking(zone, { cards ->
                                    if (current()) notice("近期内容不可用，已显示分区榜单")
                                    onLoaded(cards, false)
                                }, ::onFailed)
                            }
                        })
                    }
                    if (usePopular || ownerMid == 0L) return popular()
                    viewLifecycleOwner.lifecycleScope.launch {
                        extApi.ensureBuvidCookies()
                        if (!current()) return@launch
                        networkManager.searchByTypeWbi(SearchType.Video, term, page, "totalrank", 0, 0, 30,
                            object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
                                override fun onFailure(th: Throwable?) = fallback()
                                override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                                    if (!current()) return
                                    val data = response?.data
                                    if (response?.code != 0 || data == null || data.needsVerification()) return fallback()
                                    val raw = data.result.orEmpty()
                                    if (raw.isEmpty() && !append) return fallback()
                                    hasMore = if (data.numPages > 0) page < data.numPages else raw.size >= 15
                                    onLoaded(raw.map { s ->
                                        val title = androidx.core.text.HtmlCompat.fromHtml(s.title.orEmpty(), 0).toString()
                                        MediaCardMapper.fromSearchItem(s, SearchType.Video, title)
                                    }, append)
                                }
                                private fun fallback() {
                                    if (!current()) return
                                    if (append) return onFailed()
                                    popular()
                                }
                            })
                    }
                    return
                }
                loadRanking(zoneRid, { onLoaded(it, false) }, ::onFailed)
            }

            FeedType.HISTORY -> {
                if (localHistory) {
                    hasMore = false
                    val cutoff = if (days == 0) 0L else System.currentTimeMillis() / 1000 - days * 86400L
                    val entries = library.history().distinctBy { it.group }.filter {
                        it.time >= cutoff && (it.title.contains(keyword, true) || it.owner.contains(keyword, true))
                    }.map { entry ->
                        val duration = tv.bbll.revive.util.FormatUtils.formatDuration(entry.duration.coerceAtLeast(0))
                        entry.card().copy(durationText = if (entry.duration > 0) duration else "",
                            pubTimeText = tv.bbll.revive.util.FormatUtils.formatRelativeTime(entry.time))
                    }
                    return onLoaded(entries, false)
                }
                val requestViewAt = if (append) historyViewAt else 0L
                if (!append) seenHistoryKeys.clear()
                networkManager.getHistory(requestViewAt, 30, object : NetResultCallback<BaseResponse<HistoryListResponse>> {
                    override fun onResponse(response: BaseResponse<HistoryListResponse>?) {
                        if (response?.code != 0 || response.data == null) return onFailed()
                        if (!current()) return
                        val data = response.data
                        val rawList = data.list.orEmpty()
                        val nextViewAt = data.cursor?.view_at ?: 0L
                        hasMore = rawList.isNotEmpty() && nextViewAt > 0L && (!append || nextViewAt < requestViewAt)
                        if (nextViewAt > 0L) {
                            historyViewAt = nextViewAt
                        }
                        val cutoff = if (days == 0) 0L else System.currentTimeMillis() / 1000 - days * 86400L
                        if (nextViewAt < cutoff) hasMore = false
                        val cards = rawList.filter { it.view_at >= cutoff &&
                            (it.title.orEmpty().contains(keyword, true) || it.author_name.orEmpty().contains(keyword, true))
                        }.map { MediaCardMapper.fromHistory(it) }
                            .filter { card -> card.feedId == null || seenHistoryKeys.add(card.feedId) }
                        onLoaded(cards, append)
                    }

                    override fun onFailure(th: Throwable?) = onFailed()
                })
            }

            FeedType.FAVORITE -> {
                if (appState.userMid <= 0L) {
                    return onFailed()
                }
                fun loadFavoritePage(folderId: Long) {
                    networkManager.getFavoriteFolderDetail(folderId, page, 20, object : NetResultCallback<BaseResponse<FavoriteFolderDetailWrapper>> {
                        override fun onResponse(detailResp: BaseResponse<FavoriteFolderDetailWrapper>?) {
                            if (detailResp?.code != 0 || detailResp.data == null) return onFailed()
                            if (!current()) return
                            val medias = detailResp.data.medias.orEmpty()
                            hasMore = detailResp.data.has_more == true
                            onLoaded(medias.map { MediaCardMapper.fromFavorite(it, folderId) }, append)
                        }

                        override fun onFailure(th: Throwable?) = onFailed()
                    })
                }
                val cachedFolderId = selectedFolder
                if (append && cachedFolderId > 0L) {
                    loadFavoritePage(cachedFolderId)
                } else {
                    networkManager.getFavoriteFolders(ownerMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                        override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                            if (response?.code != 0 || response.data == null) return onFailed()
                            if (appState.userMid != ownerMid) return
                            if (!current()) return
                            if (!isAdded) return
                            val folders = response.data.list.orEmpty().filter { it.id > 0 }
                            fun selectFolder(id: Long) {
                                if (selectedFolder != id) {
                                    selectedFolder = id
                                    adapter.submitList(emptyList())
                                }
                            }
                            if (folders.none { it.id == selectedFolder }) selectFolder(folders.firstOrNull()?.id ?: 0)
                            val choices = folders.map { folder ->
                                "${folder.title}  ${folder.media_count}" to { selectFolder(folder.id); refresh() }
                            } + ("＋ 新建收藏夹" to { newFolder(::refresh) })
                            strip?.show("收藏夹", choices, folders.indexOfFirst { it.id == selectedFolder })
                            val firstFolder = folders.firstOrNull()
                            if (firstFolder == null) {
                                hasMore = false
                                onLoaded(emptyList(), false)
                                return
                            }
                            appState.defaultFavoriteId = firstFolder.id
                            loadFavoritePage(selectedFolder)
                        }

                        override fun onFailure(th: Throwable?) = onFailed()
                    })
                }
            }

            FeedType.FOLLOWING_BANGUMI -> networkManager.getMyFollowingSeries(1, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    hasMore = if (response.data.total > 0) page * 20 < response.data.total else response.data.list.orEmpty().size >= 20
                    onLoaded(response.data.list.orEmpty().map { MediaCardMapper.fromFollowingSeries(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.FOLLOWING_CINEMA -> networkManager.getMyFollowingSeries(2, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    hasMore = if (response.data.total > 0) page * 20 < response.data.total else response.data.list.orEmpty().size >= 20
                    onLoaded(response.data.list.orEmpty().map { MediaCardMapper.fromFollowingSeries(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.LATER_WATCH -> networkManager.getLaterWatch(object : NetResultCallback<BaseResponse<LaterWatchWrapper>> {
                override fun onResponse(response: BaseResponse<LaterWatchWrapper>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    onLoaded(response.data.list.orEmpty().map(MediaCardMapper::fromWatchLater), false)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })
        }
    }

    private fun VideoModel.toCard(): MediaCardItem = MediaCardMapper.fromVideo(this)

    private fun showDeleteConfirmDialog(item: MediaCardItem) {
        val ctx = context ?: return
        val id = item.feedId
        if (id == null) {
            Toast.makeText(ctx, "缺少有效的条目标识，无法移除", Toast.LENGTH_SHORT).show()
            return
        }
        val ownerMid = displayedMid
        val actionLabel = when (feedType) {
            FeedType.HISTORY -> "删除历史记录"
            FeedType.FAVORITE -> "移出收藏夹"
            FeedType.FOLLOWING_BANGUMI -> "取消追番"
            FeedType.FOLLOWING_CINEMA -> "取消追剧"
            FeedType.LATER_WATCH -> "移出稍后观看"
            else -> return
        }
        TvDialogs.showConfirm(
            context = ctx,
            title = actionLabel,
            message = "确定要将「${item.title}」$actionLabel 吗？",
            confirmLabel = "确定",
            cancelLabel = "取消",
            isDanger = true
        ) {
            if (isResumed && (id !is FeedEntryId.Favorite || id.folderId == selectedFolder))
                executeDeleteItem(id, ownerMid, actionLabel)
        }
    }

    private fun executeDeleteItem(id: FeedEntryId, ownerMid: Long, actionLabel: String) {
        if (view == null || ownerMid <= 0 || ownerMid != appState.userMid) return
        val tracker = removals
        if (!tracker.begin(id)) {
            Toast.makeText(requireContext(), "该条目正在移除", Toast.LENGTH_SHORT).show()
            return
        }

        fun finish(success: Boolean, message: String?) {
            tracker.finish(id, success)
            if (view == null || tracker !== removals || ownerMid != appState.userMid) return
            if (!success) {
                Toast.makeText(requireContext(), message.orEmpty().ifBlank { "操作失败" }, Toast.LENGTH_SHORT).show()
                return
            }
            if (id is FeedEntryId.History) adapter.snapshot().find { it.feedId == id }?.let(library::forget)
            val position = adapter.removeItem(id)
            Toast.makeText(requireContext(), "已$actionLabel", Toast.LENGTH_SHORT).show()
            if (position >= 0 && adapter.itemCount > 0) {
                val targetPos = position.coerceIn(0, adapter.itemCount - 1)
                recyclerView.post {
                    if (view == null || tracker !== removals) return@post
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        ?: recyclerView.getChildAt(0)?.requestFocus()
                }
            }
        }

        if (id is FeedEntryId.Following) {
            networkManager.cancelFollowSeries(id.seasonId, object : NetResultCallback<Base2Response<FollowSeriesResult>> {
                override fun onResponse(response: Base2Response<FollowSeriesResult>?) {
                    finish(response?.code == 0, response?.message)
                }

                override fun onFailure(th: Throwable?) {
                    finish(false, th?.message)
                }
            })
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val result = when (id) {
                is FeedEntryId.History -> extApi.deleteHistory(id.key)
                is FeedEntryId.Favorite -> extApi.deleteFavorite(id.resourceId, id.type, id.folderId)
                is FeedEntryId.WatchLater -> extApi.deleteLaterWatch(id.aid)
                is FeedEntryId.Following -> return@launch
            }
            finish(result.ok, result.message)
        }
    }

    companion object {
        private const val ARG_TYPE = "feed_type"
        private const val ARG_RID = "zone_rid"
        fun newInstance(type: FeedType, rid: Int = 0): VideoFeedFragment = VideoFeedFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_TYPE, type.name)
                putInt(ARG_RID, rid)
            }
        }
    }
}
