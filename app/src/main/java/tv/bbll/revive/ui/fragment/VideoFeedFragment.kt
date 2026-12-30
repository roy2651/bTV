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
import tv.bbll.revive.R
import tv.bbll.revive.model.series.FollowSeriesResult
import tv.bbll.revive.model.video.VideoModel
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
        RECOMMEND, HOT, BANGUMI, CINEMA, RANKING, HISTORY, FAVORITE, FOLLOWING_BANGUMI, FOLLOWING_CINEMA, LATER_WATCH
    }

    private val networkManager: NetworkManager by inject()
    private val pgcLauncher by lazy { PgcEpisodeLauncher(this, networkManager) }
    private val extApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private lateinit var recyclerView: GridFocusRecyclerView
    private lateinit var paging: GridPaging
    private lateinit var adapter: VideoGridAdapter

    private var feedType: FeedType = FeedType.RECOMMEND
    private var zoneRid: Int = 0
    private val pages = PageRequests()
    private var historyViewAt = 0L
    private val seenHistoryKeys = HashSet<FeedEntryId>()
    private var removals = FeedRemovals()
    private var displayedMid = 0L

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
        paging = GridPaging(recyclerView) { loadData(append = true) }
        if (feedType == FeedType.RECOMMEND && parentFragment is HomeFragment) {
            paging.showBrowseHint()
            recyclerView.onTopEdgeEscape = {
                parentFragment?.view?.findViewById<View>(R.id.change_batch)?.requestFocus()
            }
        }

        val supportsDelete = feedType == FeedType.HISTORY ||
            feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI ||
            feedType == FeedType.FOLLOWING_CINEMA ||
            feedType == FeedType.LATER_WATCH

        adapter = VideoGridAdapter(
            onLongClick = if (supportsDelete) { item ->
                showDeleteConfirmDialog(item)
                true
            } else null
        ) { item -> openMediaCard(item, pgcLauncher) }
        recyclerView.adapter = adapter

        loadData(append = false)
    }

    override fun onDestroyView() {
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
        feedType == FeedType.RECOMMEND || feedType == FeedType.HOT ||
            feedType == FeedType.BANGUMI || feedType == FeedType.CINEMA ||
            feedType == FeedType.HISTORY || feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA

    private fun loadData(append: Boolean) {
        val recommendations = feedType == FeedType.RECOMMEND
        val request = pages.begin(append, advanceOnRefresh = recommendations) ?: return
        val page = request.page
        paging.loading(append)
        if (!append) {
            removals.onRefreshStarted()
            historyViewAt = 0L
            seenHistoryKeys.clear()
            RefreshSpinnerOverlay.show(view)
        }
        var hasMore = supportsPagination()
        val ownerMid = appState.userMid
        fun onLoaded(cards: List<MediaCardItem>, doAppend: Boolean) {
            val more = hasMore && (cards.isNotEmpty() || feedType == FeedType.HISTORY)
            if (!pages.accept(request, more) || view == null) return
            if (!doAppend) displayedMid = ownerMid
            adapter.submitList(removals.visibleItems(cards), doAppend)
            paging.completed(more)
            if (!append) RefreshSpinnerOverlay.hide(view)
        }
        fun onFailed() {
            if (!pages.fail(request) || view == null) return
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

            FeedType.RANKING -> networkManager.getRanking(zoneRid, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    if (response?.code != 0 || response.data == null) return onFailed()
                    onLoaded(response.data.list.orEmpty().map { it.toCard() }, false)
                }

                override fun onFailure(th: Throwable?) = onFailed()
            })

            FeedType.HISTORY -> {
                val requestViewAt = if (append) historyViewAt else 0L
                if (!append) seenHistoryKeys.clear()
                networkManager.getHistory(requestViewAt, 30, object : NetResultCallback<BaseResponse<HistoryListResponse>> {
                    override fun onResponse(response: BaseResponse<HistoryListResponse>?) {
                        if (response?.code != 0 || response.data == null) return onFailed()
                        if (!pages.isCurrent(request)) return
                        val data = response.data
                        val rawList = data.list.orEmpty()
                        val nextViewAt = data.cursor?.view_at ?: 0L
                        hasMore = rawList.isNotEmpty() && nextViewAt > 0L && (!append || nextViewAt < requestViewAt)
                        if (nextViewAt > 0L) {
                            historyViewAt = nextViewAt
                        }
                        val cards = rawList.map { MediaCardMapper.fromHistory(it) }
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
                            if (!pages.isCurrent(request) || appState.userMid != ownerMid) return
                            val medias = detailResp.data.medias.orEmpty()
                            hasMore = detailResp.data.has_more == true
                            onLoaded(medias.map { MediaCardMapper.fromFavorite(it, folderId) }, append)
                        }

                        override fun onFailure(th: Throwable?) = onFailed()
                    })
                }
                val cachedFolderId = appState.defaultFavoriteId
                if (append && cachedFolderId > 0L) {
                    loadFavoritePage(cachedFolderId)
                } else {
                    networkManager.getFavoriteFolders(ownerMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                        override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                            if (response?.code != 0 || response.data == null) return onFailed()
                            if (appState.userMid != ownerMid) return
                            if (!pages.isCurrent(request)) return
                            if (!isAdded) return
                            val firstFolder = response.data.list?.firstOrNull()
                            if (firstFolder == null) {
                                hasMore = false
                                onLoaded(emptyList(), false)
                                return
                            }
                            appState.defaultFavoriteId = firstFolder.id
                            loadFavoritePage(firstFolder.id)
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
