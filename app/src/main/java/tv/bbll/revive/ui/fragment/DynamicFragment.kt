package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.AllDynamicResponse
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.UserDynamicResponse
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.fragment.dynamic.DynamicFeedRequests
import tv.bbll.revive.ui.fragment.dynamic.DynamicUpListAdapter
import tv.bbll.revive.ui.fragment.dynamic.DynamicUpListLoader
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.ui.view.GridPaging
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay
import tv.bbll.revive.ui.view.Refreshable
import tv.bbll.revive.util.UpLatestPubCache
import java.io.File

class DynamicFragment : Fragment(), Refreshable {

    private val networkManager: NetworkManager by inject()
    private val biliExtApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()

    data class UpEntry(
        val uid: String?, // null means "全部投稿"
        val name: String,
        val avatarUrl: String?
    )

    private lateinit var leftRecycler: GridFocusRecyclerView
    private lateinit var rightRecycler: GridFocusRecyclerView
    private lateinit var paging: GridPaging
    private lateinit var upAdapter: DynamicUpListAdapter
    private lateinit var videoAdapter: VideoGridAdapter
    private lateinit var upListLoader: DynamicUpListLoader

    private var selectedUid: String? = null
    private val feedRequests = DynamicFeedRequests()
    private var pendingFocusFollowingList = false
    private var focusGeneration = 0
    private val upLatestPubCache by lazy {
        UpLatestPubCache(File(requireContext().applicationContext.cacheDir, UpLatestPubCache.CACHE_FILE_NAME))
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_dynamic, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        leftRecycler = view.findViewById(R.id.recyclerViewLeft)
        rightRecycler = view.findViewById(R.id.recyclerViewRight)

        val leftLayoutManager = LinearLayoutManager(requireContext())
        leftRecycler.layoutManager = leftLayoutManager
        leftRecycler.apply {
            setItemViewCacheSize(16)
            enableLinearVerticalNavigation = true
            trapTopEdge = true
            onRequestLoadMore = { upListLoader.loadNextFollowingPage() }
            onRightEdgeFocusSearch = {
                pendingFocusFollowingList = false
                focusGeneration++
                rightRecycler.findViewHolderForAdapterPosition(rightRecycler.lastAdapterPos)?.itemView
                    ?: rightRecycler.getChildAt(0) ?: rightRecycler
            }
        }

        upListLoader = DynamicUpListLoader(
            scopeProvider = { viewLifecycleOwner.lifecycleScope },
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            appPrefs = appPrefs,
            upLatestPubCache = upLatestPubCache,
            isHostAlive = { isAdded && this.view === view },
            selectedUidProvider = { selectedUid },
            onSubmitList = { list, keepUid ->
                upAdapter.submitList(list, keepUid, retainMissing = upListLoader.canLoadMore())
            },
            onAppendItems = { more ->
                upAdapter.appendItems(more)
                upAdapter.setSelectedUid(selectedUid)
            },
            onFocusFirstUpIfPending = { hasUps ->
                if (pendingFocusFollowingList) {
                    pendingFocusFollowingList = false
                    if (leftRecycler.hasFocus()) focusLeftItem(if (hasUps && upAdapter.itemCount > 1) 1 else 0)
                }
            }
        )

        upAdapter = DynamicUpListAdapter(
            recyclerView = leftRecycler,
            onNearEnd = { upListLoader.loadNextFollowingPage() },
            onLongSelect = { entry -> handleUpLongPress(entry) }
        ) { entry ->
            if (entry.uid != selectedUid) videoAdapter.submitList(emptyList())
            selectedUid = entry.uid
            rightRecycler.lastAdapterPos = 0
            rightRecycler.scrollToPosition(0)
            if (entry.uid == null) {
                upListLoader.loadAll()
            }
            loadVideos(append = false)
        }
        leftRecycler.adapter = upAdapter
        leftRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && upListLoader.canLoadMore()) {
                    val last = leftLayoutManager.findLastVisibleItemPosition()
                    if (last >= upAdapter.itemCount - 10) {
                        upListLoader.loadNextFollowingPage()
                    }
                }
            }
        })

        val grid = GridLayoutManager(requireContext(), 3)
        rightRecycler.layoutManager = grid
        rightRecycler.setHasFixedSize(true)
        rightRecycler.setItemViewCacheSize(16)
        videoAdapter = VideoGridAdapter(onLongClick = { videoActions(it) }) { item ->
            (activity as? MainActivity)?.openVideoPlayer(
                item.bvid,
                item.aid,
                item.cid,
                item.title,
                item.upName
            )
        }
        rightRecycler.adapter = videoAdapter
        rightRecycler.onLeftEdgeEscape = {
            // The UP list can be re-sorted while browsing videos. Resolve the current row by UID.
            pendingFocusFollowingList = false
            focusGeneration++
            val target = upAdapter.positionForUid(selectedUid)
            leftRecycler.moveFocusToPosition(target, isAlive = { this.view === view && leftRecycler.hasFocus() })
        }

        paging = GridPaging(rightRecycler) { loadVideos(append = true) }

        pendingFocusFollowingList = arguments?.getBoolean(ARG_FOCUS_FOLLOWING_LIST, false) == true
        upAdapter.submitList(listOf(UpEntry(null, DynamicUpListLoader.ALL_UPLOADS_LABEL, null)), selectedUid)
        if (pendingFocusFollowingList) {
            focusLeftItem(0)
        }
        upListLoader.loadAll()
        loadVideos(append = false)
    }

    override fun onDestroyView() {
        feedRequests.invalidate()
        RefreshSpinnerOverlay.hide(view)
        super.onDestroyView()
    }

    override fun refreshCurrentPage() {
        if (!isAdded || view == null || !::rightRecycler.isInitialized) return
        rightRecycler.scrollToPosition(0)
        upListLoader.loadAll()
        loadVideos(append = false)
    }

    fun focusFollowingList() {
        if (!isAdded || view == null || !::leftRecycler.isInitialized) return
        if (upAdapter.itemCount > 1) {
            pendingFocusFollowingList = false
            focusLeftItem(1)
        } else {
            pendingFocusFollowingList = true
            focusLeftItem(0)
        }
    }

    private fun handleUpLongPress(entry: UpEntry): Boolean {
        val uidStr = entry.uid
        val mid = uidStr?.toLongOrNull() ?: 0L
        if (uidStr == null || mid <= 0L) return false
        (activity as? MainActivity)?.showUpProfileDialog(
            mid = mid,
            name = entry.name,
            face = entry.avatarUrl.orEmpty(),
            defaultToDynamics = true,
            onFollowChanged = { isNowFollowing ->
                if (!isAdded) return@showUpProfileDialog
                if (!isNowFollowing) {
                    upListLoader.removeLoadedUid(uidStr)
                    val removedIdx = upAdapter.removeByUid(uidStr)
                    if (selectedUid == uidStr) {
                        selectedUid = null
                        videoAdapter.submitList(emptyList())
                        upAdapter.setSelectedUid(null)
                        rightRecycler.scrollToPosition(0)
                        loadVideos(append = false)
                    }
                    if (removedIdx >= 0) {
                        val nextFocus = removedIdx.coerceAtMost(upAdapter.itemCount - 1).coerceAtLeast(0)
                        focusLeftItem(nextFocus)
                    }
                } else if (!upListLoader.containsUid(uidStr)) {
                    upListLoader.loadAll()
                }
            }
        )
        return true
    }

    private fun loadVideos(append: Boolean) {
        if (!isAdded || view == null) return
        val request = feedRequests.start(selectedUid, append) ?: return
        paging.loading(append)
        if (!request.append) RefreshSpinnerOverlay.show(view)

        fun finish(cards: List<MediaCardItem>, more: Boolean, offset: Long? = null) {
            val hasNext = more && cards.isNotEmpty()
            if (!isAdded || !feedRequests.complete(request, hasNext, offset)) return
            videoAdapter.submitList(cards, request.append)
            paging.completed(hasNext)
            if (!request.append) RefreshSpinnerOverlay.hide(view)
        }

        fun fail() {
            if (!isAdded || !feedRequests.fail(request)) return
            if (!request.append) RefreshSpinnerOverlay.hide(view)
            paging.failed { loadVideos(append) }
        }

        val uid = request.uid
        if (uid == null) {
            networkManager.getAllDynamic(request.page, request.offset, object : NetResultCallback<BaseResponse<AllDynamicResponse>> {
                override fun onResponse(response: BaseResponse<AllDynamicResponse>?) {
                    if (!feedRequests.isCurrent(request)) return
                    val data = response?.takeIf { it.code == 0 }?.data ?: return fail()
                    finish(data.items.orEmpty().map { MediaCardMapper.fromVideo(it) }, data.has_more, data.offset)
                }

                override fun onFailure(th: Throwable?) = fail()
            })
        } else {
            val uidLong = uid.toLongOrNull() ?: 0L
            viewLifecycleOwner.lifecycleScope.launch {
                val res = if (uidLong > 0L) biliExtApi.fetchUserVideos(uidLong, request.page, UP_PAGE_SIZE) else null
                if (!isAdded || !feedRequests.isCurrent(request)) return@launch
                if (res != null && res.ok) {
                    finish(res.entries.map { MediaCardMapper.fromUserVideo(it) }, res.hasMore)
                    return@launch
                }
                networkManager.getUserDynamic(uid, request.page, UP_PAGE_SIZE, object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
                    override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                        if (!feedRequests.isCurrent(request)) return
                        val data = response?.takeIf { it.code == 0 }?.data ?: return fail()
                        finish(data.archives.orEmpty().map { MediaCardMapper.fromVideo(it) }, data.has_more)
                    }

                    override fun onFailure(th: Throwable?) = fail()
                })
            }
        }
    }

    private fun focusLeftItem(targetPos: Int) {
        val root = view ?: return
        val token = ++focusGeneration
        val list = leftRecycler
        list.post {
            if (view !== root || token != focusGeneration || rightRecycler.hasFocus()) return@post
            list.moveFocusToPosition(targetPos, isAlive = {
                view === root && token == focusGeneration && list.hasFocus()
            })
        }
    }

    companion object {
        // Keep page boundaries identical if a later request falls back to the archive API.
        private const val UP_PAGE_SIZE = 30
        private const val ARG_FOCUS_FOLLOWING_LIST = "focus_following_list"

        fun newInstance(focusFollowingList: Boolean = false): DynamicFragment =
            DynamicFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_FOCUS_FOLLOWING_LIST, focusFollowingList)
                }
            }
    }
}
