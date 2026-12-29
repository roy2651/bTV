package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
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
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.fragment.dynamic.DynamicUpListAdapter
import tv.bbll.revive.ui.fragment.dynamic.DynamicUpListLoader
import tv.bbll.revive.ui.view.GridFocusRecyclerView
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

    private lateinit var leftRecycler: RecyclerView
    private lateinit var rightRecycler: RecyclerView
    private lateinit var upAdapter: DynamicUpListAdapter
    private lateinit var videoAdapter: VideoGridAdapter
    private lateinit var upListLoader: DynamicUpListLoader

    private var selectedUid: String? = null
    private var currentPage = 1
    private var currentOffset: Long? = null
    private var hasMore = true
    private var loading = false
    private var pendingFocusFollowingList = false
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
        (leftRecycler as? GridFocusRecyclerView)?.apply {
            setItemViewCacheSize(16)
            enableLinearVerticalNavigation = true
            trapTopEdge = true
            onRequestLoadMore = { upListLoader.loadNextFollowingPage() }
            onRightEdgeFocusSearch = { rightRecycler.getChildAt(0) ?: rightRecycler }
        }

        upListLoader = DynamicUpListLoader(
            scopeProvider = { viewLifecycleOwner.lifecycleScope },
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            appPrefs = appPrefs,
            upLatestPubCache = upLatestPubCache,
            isHostAlive = { isAdded },
            selectedUidProvider = { selectedUid },
            onSubmitList = { list, keepUid -> upAdapter.submitList(list, keepUid) },
            onAppendItems = { more -> upAdapter.appendItems(more) },
            onFocusFirstUpIfPending = { hasUps ->
                if (pendingFocusFollowingList) {
                    pendingFocusFollowingList = false
                    focusLeftItem(if (hasUps && upAdapter.itemCount > 1) 1 else 0)
                }
            }
        )

        upAdapter = DynamicUpListAdapter(
            recyclerView = leftRecycler,
            onNearEnd = { upListLoader.loadNextFollowingPage() },
            onLongSelect = { entry -> handleUpLongPress(entry) }
        ) { entry ->
            selectedUid = entry.uid
            currentPage = 1
            currentOffset = null
            hasMore = true
            RefreshSpinnerOverlay.show(view)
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
        videoAdapter = VideoGridAdapter { item ->
            (activity as? MainActivity)?.openVideoPlayer(
                item.bvid,
                item.aid,
                item.cid,
                item.title,
                item.upName
            )
        }
        rightRecycler.adapter = videoAdapter

        rightRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= videoAdapter.itemCount - 6) {
                        currentPage++
                        loadVideos(append = true)
                    }
                }
            }
        })
        (rightRecycler as? GridFocusRecyclerView)?.onRequestLoadMore = {
            if (!loading && hasMore) {
                currentPage++
                loadVideos(append = true)
            }
        }

        pendingFocusFollowingList = arguments?.getBoolean(ARG_FOCUS_FOLLOWING_LIST, false) == true
        upAdapter.submitList(listOf(UpEntry(null, DynamicUpListLoader.ALL_UPLOADS_LABEL, null)), selectedUid)
        if (pendingFocusFollowingList) {
            focusLeftItem(0)
        }
        RefreshSpinnerOverlay.show(view)
        upListLoader.loadAll()
        loadVideos(append = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::rightRecycler.isInitialized) return
        currentPage = 1
        currentOffset = null
        hasMore = true
        RefreshSpinnerOverlay.show(view)
        rightRecycler.scrollToPosition(0)
        upListLoader.loadAll()
        loadVideos(append = false)
    }

    fun focusFollowingList() {
        if (!isAdded || !::leftRecycler.isInitialized) return
        if (upAdapter.itemCount > 1) {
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
                        currentPage = 1
                        currentOffset = null
                        hasMore = true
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
        loading = true
        val uid = selectedUid
        if (uid == null) {
            networkManager.getAllDynamic(currentPage, currentOffset, object : NetResultCallback<BaseResponse<AllDynamicResponse>> {
                override fun onResponse(response: BaseResponse<AllDynamicResponse>?) {
                    loading = false
                    if (!isAdded) return
                    val data = response?.data
                    if (data != null) {
                        hasMore = data.has_more
                        if (data.offset > 0L) {
                            currentOffset = data.offset
                        }
                        val cards = data.items.orEmpty().map { MediaCardMapper.fromVideo(it) }
                        videoAdapter.submitList(cards, append)
                    } else if (!append) {
                        videoAdapter.submitList(emptyList(), false)
                    }
                    if (!append) RefreshSpinnerOverlay.hide(view)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (isAdded) {
                        rightRecycler.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                        Toast.makeText(requireContext(), "加载动态失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        } else {
            val uidLong = uid.toLongOrNull() ?: 0L
            viewLifecycleOwner.lifecycleScope.launch {
                val res = if (uidLong > 0L) biliExtApi.fetchUserVideos(uidLong, currentPage, 30) else null
                if (!isAdded || selectedUid != uid) {
                    loading = false
                    return@launch
                }
                if (res != null && res.ok) {
                    loading = false
                    hasMore = res.hasMore
                    val cards = res.entries.map { MediaCardMapper.fromUserVideo(it) }
                    videoAdapter.submitList(cards, append)
                    if (!append) RefreshSpinnerOverlay.hide(view)
                    return@launch
                }
                networkManager.getUserDynamic(uid, currentPage, 20, object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
                    override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                        loading = false
                        if (!isAdded) return
                        val data = response?.data
                        if (data != null) {
                            hasMore = data.has_more
                            val cards = data.archives.orEmpty().map { MediaCardMapper.fromVideo(it) }
                            videoAdapter.submitList(cards, append)
                        } else if (!append) {
                            videoAdapter.submitList(emptyList(), false)
                        }
                        if (!append) RefreshSpinnerOverlay.hide(view)
                    }

                    override fun onFailure(th: Throwable?) {
                        loading = false
                        if (isAdded) {
                            rightRecycler.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                            Toast.makeText(requireContext(), "加载 UP 动态失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                })
            }
        }
    }

    private fun focusLeftItem(targetPos: Int) {
        if (!::leftRecycler.isInitialized) return
        leftRecycler.scrollToPosition(targetPos)
        leftRecycler.post {
            if (!isAdded) return@post
            leftRecycler.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                ?: leftRecycler.getChildAt(0)?.requestFocus()
        }
    }

    companion object {
        private const val ARG_FOCUS_FOLLOWING_LIST = "focus_following_list"

        fun newInstance(focusFollowingList: Boolean = false): DynamicFragment =
            DynamicFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_FOCUS_FOLLOWING_LIST, focusFollowingList)
                }
            }
    }
}
