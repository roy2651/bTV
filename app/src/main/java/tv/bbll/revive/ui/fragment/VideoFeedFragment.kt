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
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.series.FollowSeriesResult
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.*
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import org.koin.android.ext.android.inject

class VideoFeedFragment : Fragment() {

    enum class FeedType {
        RECOMMEND, HOT, BANGUMI, CINEMA, RANKING, HISTORY, FAVORITE, FOLLOWING_BANGUMI, FOLLOWING_CINEMA, LATER_WATCH
    }

    private val networkManager: NetworkManager by inject()
    private val extApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: VideoGridAdapter

    private var feedType: FeedType = FeedType.RECOMMEND
    private var zoneRid: Int = 0
    private var page = 1
    private var historyViewAt = 0L
    private var hasMore = true
    private var loading = false
    private var loadGeneration = 0
    private val seenHistoryKeys = HashSet<String>()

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

        recyclerView = view.findViewById(R.id.recyclerView)
        val grid = GridLayoutManager(requireContext(), 4)
        recyclerView.layoutManager = grid
        recyclerView.setHasFixedSize(true)
        recyclerView.setItemViewCacheSize(16)
        (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.onRequestLoadMore = {
            if (!loading && hasMore && supportsPagination()) {
                page++
                loadData(append = true)
            }
        }

        val supportsDelete = feedType == FeedType.HISTORY ||
            feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI ||
            feedType == FeedType.FOLLOWING_CINEMA ||
            feedType == FeedType.LATER_WATCH

        adapter = VideoGridAdapter(
            onLongClick = if (supportsDelete) { item, pos ->
                showDeleteConfirmDialog(item, pos)
                true
            } else null
        ) { item ->
            val act = activity as? MainActivity ?: return@VideoGridAdapter
            if (item.isLive) {
                act.openLivePlayer(item.roomId, item.title, item.upName)
            } else {
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, item.resumeSec)
            }
        }
        recyclerView.adapter = adapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 8 && supportsPagination()) {
                        page++
                        loadData(append = true)
                    }
                }
            }
        })

        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        loadData(append = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
    }

    fun refresh() {
        if (!isAdded) return
        loadGeneration++
        loading = false
        page = 1
        historyViewAt = 0L
        hasMore = true
        seenHistoryKeys.clear()
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.lastAdapterPos = 0
        recyclerView.scrollToPosition(0)
        loadData(append = false)
    }

    private fun animateListIn(append: Boolean) {
        if (!append && isAdded) {
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
        }
    }

    private fun supportsPagination(): Boolean =
        feedType == FeedType.RECOMMEND || feedType == FeedType.HOT ||
            feedType == FeedType.BANGUMI || feedType == FeedType.CINEMA ||
            feedType == FeedType.HISTORY || feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA

    private fun loadData(append: Boolean) {
        loading = true
        val gen = loadGeneration
        fun onLoaded(cards: List<MediaCardItem>, doAppend: Boolean) {
            if (gen != loadGeneration) return
            loading = false
            if (!isAdded) return
            adapter.submitList(cards, doAppend)
            animateListIn(doAppend)
        }
        fun onFailed(th: Throwable?) {
            if (gen != loadGeneration) return
            loading = false
            showError(th)
        }
        when (feedType) {
            FeedType.RECOMMEND -> networkManager.getRecommendVideos(page, 20, object : NetResultCallback<BaseResponse<RecommendListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<RecommendListDataModel<VideoModel>>?) {
                    val list = response?.data?.item.orEmpty()
                        .filter { v ->
                            !v.title.isNullOrBlank() &&
                                (!v.bvid.isNullOrBlank() || v.aid > 0L || v.id > 0L) &&
                                (!v.pic.isNullOrBlank() || !v.cover.isNullOrBlank())
                        }
                        .map { it.toCard() }
                    onLoaded(list, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.HOT -> networkManager.getHotVideos(page, 20, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    onLoaded(response?.data?.list.orEmpty().map { it.toCard() }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.BANGUMI -> networkManager.getAllSeries(1, page, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    onLoaded(response?.data?.list.orEmpty().map { MediaCardMapper.fromLaneItem(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.CINEMA -> networkManager.getAllSeries(2, page, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    onLoaded(response?.data?.list.orEmpty().map { MediaCardMapper.fromLaneItem(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.RANKING -> networkManager.getRanking(zoneRid, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    onLoaded(response?.data?.list.orEmpty().map { it.toCard() }, false)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.HISTORY -> {
                val requestViewAt = if (append) historyViewAt else 0L
                if (!append) seenHistoryKeys.clear()
                networkManager.getHistory(requestViewAt, 30, object : NetResultCallback<BaseResponse<HistoryListResponse>> {
                    override fun onResponse(response: BaseResponse<HistoryListResponse>?) {
                        if (gen != loadGeneration) return
                        val data = response?.data
                        val rawList = data?.list.orEmpty()
                        val nextViewAt = data?.cursor?.view_at ?: 0L
                        hasMore = rawList.isNotEmpty() && nextViewAt > 0L && (!append || nextViewAt < requestViewAt)
                        if (nextViewAt > 0L) {
                            historyViewAt = nextViewAt
                        }
                        val cards = rawList.map { MediaCardMapper.fromHistory(it) }
                            .filter { card ->
                                val key = card.extraId.ifEmpty { card.bvid.ifEmpty { "aid:${card.aid}:${card.roomId}" } }
                                seenHistoryKeys.add(key)
                            }
                        onLoaded(cards, append)
                    }

                    override fun onFailure(th: Throwable?) = onFailed(th)
                })
            }

            FeedType.FAVORITE -> {
                if (appState.userMid <= 0L) {
                    loading = false
                    return
                }
                fun loadFavoritePage(folderId: Long) {
                    networkManager.getFavoriteFolderDetail(folderId, page, 20, object : NetResultCallback<BaseResponse<FavoriteFolderDetailWrapper>> {
                        override fun onResponse(detailResp: BaseResponse<FavoriteFolderDetailWrapper>?) {
                            val medias = detailResp?.data?.medias.orEmpty()
                            hasMore = medias.size >= 20
                            onLoaded(medias.map { MediaCardMapper.fromFavorite(it) }, append)
                        }

                        override fun onFailure(th: Throwable?) = onFailed(th)
                    })
                }
                val cachedFolderId = appState.defaultFavoriteId
                if (append && cachedFolderId > 0L) {
                    loadFavoritePage(cachedFolderId)
                } else {
                    val ownerMid = appState.userMid
                    networkManager.getFavoriteFolders(ownerMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                        override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                            if (appState.userMid != ownerMid) return
                            if (gen != loadGeneration) return
                            if (!isAdded) { loading = false; return }
                            val firstFolder = response?.data?.list?.firstOrNull()
                            if (firstFolder == null) {
                                hasMore = false
                                onLoaded(emptyList(), false)
                                return
                            }
                            appState.defaultFavoriteId = firstFolder.id
                            loadFavoritePage(firstFolder.id)
                        }

                        override fun onFailure(th: Throwable?) = onFailed(th)
                    })
                }
            }

            FeedType.FOLLOWING_BANGUMI -> networkManager.getMyFollowingSeries(1, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    onLoaded(response?.data?.list.orEmpty().map { MediaCardMapper.fromFollowingSeries(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.FOLLOWING_CINEMA -> networkManager.getMyFollowingSeries(2, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    onLoaded(response?.data?.list.orEmpty().map { MediaCardMapper.fromFollowingSeries(it) }, append)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })

            FeedType.LATER_WATCH -> networkManager.getLaterWatch(object : NetResultCallback<BaseResponse<LaterWatchWrapper>> {
                override fun onResponse(response: BaseResponse<LaterWatchWrapper>?) {
                    onLoaded(response?.data?.list.orEmpty().map { it.toCard() }, false)
                }

                override fun onFailure(th: Throwable?) = onFailed(th)
            })
        }
    }

    private fun VideoModel.toCard(): MediaCardItem = MediaCardMapper.fromVideo(this)

    private fun showDeleteConfirmDialog(item: MediaCardItem, position: Int) {
        val ctx = context ?: return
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
            executeDeleteItem(item, position, actionLabel)
        }
    }

    private fun executeDeleteItem(item: MediaCardItem, position: Int, actionLabel: String) {
        fun onSuccess() {
            if (!isAdded) return
            adapter.removeItemAt(position)
            Toast.makeText(requireContext(), "已$actionLabel", Toast.LENGTH_SHORT).show()
            if (adapter.itemCount > 0) {
                val targetPos = position.coerceIn(0, adapter.itemCount - 1)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        ?: recyclerView.getChildAt(0)?.requestFocus()
                }
            }
        }

        if (feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA) {
            if (item.seasonId <= 0L) return
            networkManager.cancelFollowSeries(item.seasonId, object : NetResultCallback<Base2Response<FollowSeriesResult>> {
                override fun onResponse(response: Base2Response<FollowSeriesResult>?) {
                    if (!isAdded) return
                    if (response != null && response.code == 0) {
                        onSuccess()
                    } else {
                        Toast.makeText(requireContext(), response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isAdded) Toast.makeText(requireContext(), "操作失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val result = when (feedType) {
                FeedType.HISTORY -> extApi.deleteHistory(item.extraId)
                FeedType.FAVORITE -> extApi.deleteFavorite(item.aid, appState.defaultFavoriteId)
                FeedType.LATER_WATCH -> extApi.deleteLaterWatch(item.aid)
                else -> return@launch
            }
            if (!isAdded) return@launch
            if (result.ok) {
                onSuccess()
            } else {
                Toast.makeText(requireContext(), result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showError(th: Throwable?) {
        if (!isAdded) return
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
        Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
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
